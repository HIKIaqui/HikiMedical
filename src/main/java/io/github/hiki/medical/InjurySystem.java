package io.github.hiki.medical;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import net.minecraft.commands.Commands;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

import java.util.Locale;

final class InjurySystem {
    private static final ResourceLocation BLOOD_MODIFIER =
            ResourceLocation.fromNamespaceAndPath(HikiMedical.MOD_ID, "blood_max_health");
    private static final ResourceLocation LEGACY_BLOOD_MODIFIER =
            ResourceLocation.fromNamespaceAndPath("kubejs", "hm_blood");
    private static final ResourceLocation LEGACY_OPEN_WOUND =
            ResourceLocation.fromNamespaceAndPath("kubejs", "hm_open_wound");
    private static final ResourceLocation LEGACY_BLEEDING =
            ResourceLocation.fromNamespaceAndPath("kubejs", "hm_bleeding");
    private static final ResourceLocation IMPAIRED_CLOTTING =
            ResourceLocation.fromNamespaceAndPath(HikiMedical.MOD_ID, "impaired_clotting");
    private static final ResourceLocation LEGACY_IMPAIRED_CLOTTING =
            ResourceLocation.fromNamespaceAndPath("kubejs", "impaired_clotting");
    private static final ResourceLocation LEGACY_REACTION_MODIFIER =
            ResourceLocation.fromNamespaceAndPath(HikiMedical.MOD_ID, "transfusion_reaction");
    private static final ResourceLocation ILLNESS_MODIFIER =
            ResourceLocation.fromNamespaceAndPath(HikiMedical.MOD_ID, "illness");
    private static final ResourceLocation FRACTURE_MODIFIER =
            ResourceLocation.fromNamespaceAndPath(HikiMedical.MOD_ID, "fracture");
    private static final ResourceKey<DamageType> FRACTURE_DAMAGE = ResourceKey.create(Registries.DAMAGE_TYPE,
            ResourceLocation.fromNamespaceAndPath(HikiMedical.MOD_ID, "fracture"));
    private static final ResourceLocation LEGACY_ILLNESS_MODIFIER =
            ResourceLocation.fromNamespaceAndPath("kubejs", "hm_illness");
    private static final String[] LEGACY_TREATMENT_EFFECTS =
            {"hm_bandaged_wound", "hm_dirty", "hm_dirty_wound", "hm_transfusion_reaction",
                    "hm_infection", "hm_severe_infection", "hm_anemia", "hm_severe_anemia"};
    private final InjuryConfig config;
    private final TreatmentConfig treatments;
    private final InfectionSystem infections;
    private final FractureConfig fractures;

    InjurySystem(InjuryConfig config, TreatmentConfig treatments, InfectionSystem infections,
                 FractureConfig fractures) {
        this.config = config;
        this.treatments = treatments;
        this.infections = infections;
        this.fractures = fractures;
    }

    void afterDamage(LivingDamageEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !eligible(player)) {
            return;
        }
        float damage = event.getNewDamage();
        if (event.getSource().is(DamageTypes.FALL) && damage >= fractures.minimumFallDamage()) {
            InjuryState state = InjuryState.of(player);
            state.fracture(fractures.recoveryTicks(damage), fractures);
            syncFracture(player, state);
        }
        if (damage <= 0
                || (event.getSource().getEntity() == null && event.getSource().getDirectEntity() == null)) {
            return;
        }
        var attacker = event.getSource().getEntity();
        var injurySource = attacker != null ? attacker : event.getSource().getDirectEntity();
        boolean dirtyHit = attacker != null
                && treatments.dirtyEnemyTypes().contains(BuiltInRegistries.ENTITY_TYPE.getKey(attacker.getType()).toString())
                && player.getRandom().nextDouble() < treatments.dirtOnEnemyHitChance();
        boolean woundHit = damage >= config.minimumHitDamage()
                && player.getRandom().nextDouble() < MedicalAttributes.chance(config.woundChance(), player, injurySource,
                        MedicalAttributes.WOUND_RESISTANCE, MedicalAttributes.WOUND_PENETRATION);
        if (!dirtyHit && !woundHit) {
            return;
        }
        InjuryState state = InjuryState.of(player);
        if (dirtyHit) {
            state.markDirty();
        }
        if (woundHit && !state.covered()) {
            state.openWound(config.woundDurationTicks());
            if (player.getRandom().nextDouble() < MedicalAttributes.chance(config.bleedChance(), player, injurySource,
                    MedicalAttributes.BLEED_RESISTANCE, MedicalAttributes.BLEED_PENETRATION)) {
                state.startBleeding(config.bleedDurationTicks(), config.bleedLevel(damage));
            }
            applyClotting(player, state);
        }
        state.contaminateIfExposed(treatments);
        sync(player, state);
    }

    void onBlockBreak(BlockEvent.BreakEvent event) {
        if (event.getPlayer() instanceof ServerPlayer player && eligible(player)
                && player.getRandom().nextDouble() < treatments.dirtOnBlockChance()) {
            InjuryState state = InjuryState.of(player);
            state.markDirty();
            state.contaminateIfExposed(treatments);
            sync(player, state);
        }
    }

    void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !eligible(player)
                || !InjuryState.exists(player)) {
            return;
        }
        InjuryState state = InjuryState.of(player);
        tickFracture(player, state);
        if (!player.isAlive() || !state.nextTickStartsPulse()) {
            return;
        }
        if (state.bleedTicks() > 0) {
            applyClotting(player, state);
            double loss = config.bloodLoss(state.bleedLevel()) * state.clottingLossMultiplier();
            if (state.covered()) {
                loss /= config.bandagedBleedDivisor();
            }
            if (loss >= config.minimumBloodLoss()) {
                state.addBlood(-loss);
            }
        }

        if (state.blood() <= 0 && config.fatalAtZeroBlood()) {
            player.kill();
            return;
        }
        if (state.blood() < InjuryState.FULL_BLOOD
                && player.getFoodData().getFoodLevel() > config.regenerateAboveFoodLevel()) {
            state.addBlood(config.bloodRegenerationPerSecond());
        }
        if (state.elapseSecond() && !state.infected()) {
            infections.start(player, state);
        } else {
            infections.tick(player, state);
        }
        state.wash(player.isInWater(), treatments.washTicks());
        state.contaminateIfExposed(treatments);
        sync(player, state);
    }

    void loseBlood(ServerPlayer player, InjuryState state, double amount) {
        state.addBlood(-amount);
        if (state.blood() <= 0 && config.fatalAtZeroBlood()) {
            player.kill();
        } else {
            sync(player, state);
        }
    }

    private void tickFracture(ServerPlayer player, InjuryState state) {
        if (state.tickFracture()) {
            syncFracture(player, state);
        } else if (state.canSplint() && player.isSprinting() && fractures.sprintDamage() > 0
                && state.fractureSprintDamageDue(fractures.sprintDamageIntervalTicks())) {
            var damageType = player.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE).getHolderOrThrow(FRACTURE_DAMAGE);
            player.hurt(new DamageSource(damageType), fractures.sprintDamage());
        }
    }

    void applySplint(ServerPlayer player) {
        InjuryState state = InjuryState.of(player);
        if (state.applySplint(fractures.splintRecoveryFactor())) {
            syncFracture(player, state);
        }
    }

    private void syncFracture(ServerPlayer player, InjuryState state) {
        int duration = state.fractureTicks();
        boolean splinted = state.splinted();
        updateEffect(player, HikiMedical.FRACTURE, splinted ? 0 : duration, 0, 0);
        updateEffect(player, HikiMedical.IMMOBILIZED_FRACTURE, splinted ? duration : 0, 0, 0);
        updateModifier(player.getAttribute(Attributes.MOVEMENT_SPEED), FRACTURE_MODIFIER,
                duration > 0 ? -fractures.movementPenalty() : 0);
    }

    void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && eligible(player)) {
            restore(player);
        }
    }

    void onClone(PlayerEvent.Clone event) {
        if (!(event.getEntity() instanceof ServerPlayer player)
                || !(event.getOriginal() instanceof ServerPlayer original) || !InjuryState.exists(original)) {
            return;
        }
        if (event.isWasDeath()) {
            if (InjuryState.exists(player)) {
                InjuryState.of(player).reset();
            }
        } else {
            player.getPersistentData().put(InjuryState.SAVE_KEY,
                    original.getPersistentData().getCompound(InjuryState.SAVE_KEY).copy());
        }
    }

    void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && eligible(player)) {
            restore(player);
        }
    }

    static boolean eligible(ServerPlayer player) {
        return player.isAlive() && !player.isCreative() && !player.isSpectator();
    }

    private void restore(ServerPlayer player) {
        BuiltInRegistries.MOB_EFFECT.getHolder(LEGACY_OPEN_WOUND).ifPresent(player::removeEffect);
        BuiltInRegistries.MOB_EFFECT.getHolder(LEGACY_BLEEDING).ifPresent(player::removeEffect);
        for (String legacyEffect : LEGACY_TREATMENT_EFFECTS) {
            BuiltInRegistries.MOB_EFFECT.getHolder(ResourceLocation.fromNamespaceAndPath("kubejs", legacyEffect))
                    .ifPresent(player::removeEffect);
        }
        var movement = player.getAttribute(Attributes.MOVEMENT_SPEED);
        if (movement != null) {
            movement.removeModifier(LEGACY_ILLNESS_MODIFIER);
            movement.removeModifier(LEGACY_REACTION_MODIFIER);
        }
        var state = InjuryState.of(player);
        infections.initialize(player, state);
        sync(player, state);
    }

    private void applyClotting(ServerPlayer player, InjuryState state) {
        MobEffectInstance active = BuiltInRegistries.MOB_EFFECT.getHolder(IMPAIRED_CLOTTING)
                .map(player::getEffect)
                .orElseGet(() -> BuiltInRegistries.MOB_EFFECT.getHolder(LEGACY_IMPAIRED_CLOTTING)
                        .map(player::getEffect).orElse(null));
        if (active != null) {
            state.impairClotting(active.getAmplifier() + 1, treatments);
        }
    }

    void sync(ServerPlayer player, InjuryState state) {
        updateEffect(player, HikiMedical.OPEN_WOUND, state.covered() ? 0 : state.woundTicks(), 0);
        updateEffect(player, HikiMedical.BLEEDING, state.bleedTicks(), state.bleedLevel() - 1);
        updateEffect(player, HikiMedical.BANDAGED, state.covered() ? state.woundTicks() : 0, 0);
        updateEffect(player, HikiMedical.DIRTY, state.dirty() ? -1 : 0, 0);
        updateEffect(player, HikiMedical.DIRTY_WOUND, state.contaminationTicks(), 0);
        updateEffect(player, HikiMedical.TRANSFUSION_REACTION, state.reactionTicks(), 0);
        updateEffect(player, HikiMedical.INFECTION, state.severeInfection() ? 0 : state.infectionTicks(), 0, 2);
        updateEffect(player, HikiMedical.SEVERE_INFECTION, state.severeInfection() ? state.infectionTicks() : 0, 0, 2);
        double blood = state.blood();
        boolean severeAnemia = blood <= config.severeAnemiaAtOrBelowBlood();
        boolean anemia = !severeAnemia && blood < config.anemiaBelowBlood();
        updateEffect(player, HikiMedical.ANEMIA, anemia ? -1 : 0, 0);
        updateEffect(player, HikiMedical.SEVERE_ANEMIA, severeAnemia ? -1 : 0, 0);
        double slow = severeAnemia ? config.severeAnemiaMovementPenalty() : anemia ? config.anemiaMovementPenalty() : 0;
        slow += infections.movementPenalty(state);
        if (state.reactionTicks() > 0) {
            slow += treatments.reactionMovementPenalty();
        }
        updateModifier(player.getAttribute(Attributes.MOVEMENT_SPEED), ILLNESS_MODIFIER, -Math.min(0.75, slow));
        syncFracture(player, state);
        updateMaxHealth(player, blood);
    }

    static void updateEffect(ServerPlayer player, Holder<MobEffect> effect, int ticks, int amplifier) {
        updateEffect(player, effect, ticks, amplifier, 22);
    }

    static void updateEffect(ServerPlayer player, Holder<MobEffect> effect,
                             int ticks, int amplifier, int tolerance) {
        MobEffectInstance old = player.getEffect(effect);
        if (ticks == 0) {
            if (old != null) {
                player.removeEffect(effect);
            }
            return;
        }
        if (old == null || old.getAmplifier() != amplifier
                || old.isInfiniteDuration() != (ticks == -1) || Math.abs((long) old.getDuration() - ticks) > tolerance) {
            if (old != null) {
                player.removeEffect(effect);
            }
            player.addEffect(new MobEffectInstance(effect, ticks, amplifier, false, false, true));
        }
    }

    private static void updateMaxHealth(ServerPlayer player, double blood) {
        AttributeInstance maxHealth = player.getAttribute(Attributes.MAX_HEALTH);
        if (maxHealth == null) {
            return;
        }
        // Older saves can have the KubeJS modifier stored as a permanent modifier.
        maxHealth.removeModifier(LEGACY_BLOOD_MODIFIER);
        updateModifier(maxHealth, BLOOD_MODIFIER, Math.max(0.01, blood / InjuryState.FULL_BLOOD) - 1);
        float health = player.getHealth();
        float limit = player.getMaxHealth();
        if (health > limit) {
            SilentHealthClamp.send(player, health, limit);
            player.setHealth(limit);
        }
    }

    static void updateModifier(AttributeInstance attribute, ResourceLocation id, double amount) {
        if (attribute == null) {
            return;
        }
        AttributeModifier previous = attribute.getModifier(id);
        if (amount == 0) {
            attribute.removeModifier(id);
        } else if (previous == null || previous.amount() != amount
                || previous.operation() != AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL) {
            attribute.removeModifier(id);
            attribute.addTransientModifier(new AttributeModifier(
                    id, amount, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
        }
    }

    void registerCommands(RegisterCommandsEvent event, MedicalItems items, RadiationSystem radiation) {
        var root = Commands.literal("hmedical").requires(source -> source.hasPermission(2));
        root.then(radiation.commands());
        root.then(Commands.literal("kit").executes(context -> {
            items.giveKit(context.getSource().getPlayerOrException());
            return 1;
        }));
        root.then(Commands.literal("blood")
                .then(Commands.argument("amount", IntegerArgumentType.integer(0, 100)).executes(context -> {
                    ServerPlayer player = context.getSource().getPlayerOrException();
                    var state = InjuryState.of(player);
                    state.addBlood(IntegerArgumentType.getInteger(context, "amount") - state.blood());
                    sync(player, state);
                    return 1;
                })));
        root.then(Commands.literal("status").executes(context -> {
            ServerPlayer player = context.getSource().getPlayerOrException();
            InjuryState state = InjuryState.of(player);
            String description = String.format(Locale.ROOT,
                    "Blood: %.2f/100 (%s) | Wound: %d ticks, covered: %s | Bleeding: %d ticks (level %d)"
                            + " | Contaminated: %s | Infection: %s (%d ticks) | Fracture: %d ticks, splinted: %s",
                    state.blood(), state.bloodType(player), state.woundTicks(), state.covered(),
                    state.bleedTicks(), state.bleedTicks() == 0 ? 0 : state.bleedLevel(), state.contaminationTicks() > 0,
                    state.severeInfection() ? "severe" : state.infected() ? "common" : "none", state.infectionTicks(),
                    state.fractureTicks(), state.splinted());
            context.getSource().sendSuccess(() -> Component.literal(description), false);
            return 1;
        }));
        root.then(Commands.literal("reset").executes(context -> {
            ServerPlayer player = context.getSource().getPlayerOrException();
            InjuryState state = InjuryState.of(player);
            state.reset();
            sync(player, state);
            context.getSource().sendSuccess(() -> Component.literal("Injuries cleared and blood restored."), false);
            return 1;
        }));
        var openWound = Commands.literal("open_wound").executes(context ->
                applyWound(context.getSource().getPlayerOrException(), config.woundDurationTicks(), 0));
        openWound.then(Commands.argument("seconds", IntegerArgumentType.integer(1, 86400)).executes(context ->
                applyWound(context.getSource().getPlayerOrException(),
                        IntegerArgumentType.getInteger(context, "seconds") * InjuryState.TICKS_PER_SECOND, 0)));
        var bleeding = Commands.literal("bleeding").executes(context ->
                applyWound(context.getSource().getPlayerOrException(), config.bleedDurationTicks(), 1));
        var duration = Commands.argument("seconds", IntegerArgumentType.integer(1, 86400)).executes(context ->
                applyWound(context.getSource().getPlayerOrException(),
                        IntegerArgumentType.getInteger(context, "seconds") * InjuryState.TICKS_PER_SECOND, 1));
        duration.then(Commands.argument("level", IntegerArgumentType.integer(1, 3)).executes(context ->
                applyWound(context.getSource().getPlayerOrException(),
                        IntegerArgumentType.getInteger(context, "seconds") * InjuryState.TICKS_PER_SECOND,
                        IntegerArgumentType.getInteger(context, "level"))));

        root.then(Commands.literal("apply").then(openWound).then(bleeding.then(duration))
                .then(Commands.literal("infection").executes(context ->
                        applyInfection(context.getSource().getPlayerOrException(), false)))
                .then(Commands.literal("severe_infection").executes(context ->
                        applyInfection(context.getSource().getPlayerOrException(), true))));
        event.getDispatcher().register(root);
    }

    private int applyInfection(ServerPlayer player, boolean severe) {
        var state = InjuryState.of(player);
        infections.start(player, state, severe);
        sync(player, state);
        return 1;
    }

    private int applyWound(ServerPlayer player, int duration, int bleedLevel) {
        InjuryState state = InjuryState.of(player);
        state.openWound(bleedLevel > 0 ? Math.max(config.woundDurationTicks(), duration) : duration);
        if (bleedLevel > 0) {
            state.startBleeding(duration, bleedLevel);
            applyClotting(player, state);
        }
        state.contaminateIfExposed(treatments);
        sync(player, state);
        return 1;
    }
}
