package io.github.hiki.medical;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import net.minecraft.commands.Commands;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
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
    private final InjuryConfig config;

    InjurySystem(InjuryConfig config) {
        this.config = config;
    }

    void afterDamage(LivingDamageEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !eligible(player)) {
            return;
        }
        float damage = event.getNewDamage();
        if (damage <= 0 || damage < config.minimumHitDamage()
                || (event.getSource().getEntity() == null && event.getSource().getDirectEntity() == null)) {
            return;
        }
        if (player.getRandom().nextDouble() >= config.woundChance()) {
            return;
        }
        InjuryState state = InjuryState.of(player);
        if (state.covered()) {
            return;
        }
        state.openWound(config.woundDurationTicks());
        if (player.getRandom().nextDouble() < config.bleedChance()) {
            state.startBleeding(config.bleedDurationTicks(), config.bleedLevel(damage));
        }
        sync(player, state);
    }

    void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !eligible(player)
                || !InjuryState.exists(player)) {
            return;
        }
        InjuryState state = InjuryState.of(player);
        if (!state.nextTickStartsPulse()) {
            return;
        }
        if (state.bleedTicks() > 0) {
            double loss = config.bloodLoss(state.bleedLevel());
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
        state.elapseSecond();
        sync(player, state);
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

    private static boolean eligible(ServerPlayer player) {
        return player.isAlive() && !player.isCreative() && !player.isSpectator();
    }

    private static void restore(ServerPlayer player) {
        BuiltInRegistries.MOB_EFFECT.getHolder(LEGACY_OPEN_WOUND).ifPresent(player::removeEffect);
        BuiltInRegistries.MOB_EFFECT.getHolder(LEGACY_BLEEDING).ifPresent(player::removeEffect);
        if (InjuryState.exists(player)) {
            sync(player, InjuryState.of(player));
        } else {
            updateEffect(player, HikiMedical.OPEN_WOUND, 0, 0);
            updateEffect(player, HikiMedical.BLEEDING, 0, 0);
            updateMaxHealth(player, InjuryState.FULL_BLOOD);
        }
    }

    private static void sync(ServerPlayer player, InjuryState state) {
        updateEffect(player, HikiMedical.OPEN_WOUND, state.covered() ? 0 : state.woundTicks(), 0);
        updateEffect(player, HikiMedical.BLEEDING, state.bleedTicks(), state.bleedLevel() - 1);
        updateMaxHealth(player, state.blood());
    }

    private static void updateEffect(ServerPlayer player, Holder<MobEffect> effect, int ticks, int amplifier) {
        MobEffectInstance old = player.getEffect(effect);
        if (ticks <= 0) {
            if (old != null) {
                player.removeEffect(effect);
            }
            return;
        }
        if (old == null || old.getAmplifier() != amplifier || Math.abs((long) old.getDuration() - ticks) > 22) {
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
        AttributeModifier previous = maxHealth.getModifier(BLOOD_MODIFIER);
        if (blood >= InjuryState.FULL_BLOOD) {
            if (previous != null) {
                maxHealth.removeModifier(BLOOD_MODIFIER);
            }
            return;
        }

        double amount = Math.max(0.01, blood / InjuryState.FULL_BLOOD) - 1;
        if (previous == null || previous.amount() != amount
                || previous.operation() != AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL) {
            if (previous != null) {
                maxHealth.removeModifier(BLOOD_MODIFIER);
            }
            maxHealth.addTransientModifier(new AttributeModifier(
                    BLOOD_MODIFIER, amount, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
        }
        float health = player.getHealth();
        float limit = player.getMaxHealth();
        if (health > limit) {
            SilentHealthClamp.send(player, health, limit);
            player.setHealth(limit);
        }
    }

    void registerCommands(RegisterCommandsEvent event) {
        var root = Commands.literal("hmedical").requires(source -> source.hasPermission(2));
        root.then(Commands.literal("status").executes(context -> {
            ServerPlayer player = context.getSource().getPlayerOrException();
            InjuryState state = InjuryState.of(player);
            String description = String.format(Locale.ROOT,
                    "Blood: %.2f/100 | Open wound: %d ticks | Bleeding: %d ticks (level %d)",
                    state.blood(), state.covered() ? 0 : state.woundTicks(),
                    state.bleedTicks(), state.bleedTicks() == 0 ? 0 : state.bleedLevel());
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

        root.then(Commands.literal("apply").then(openWound).then(bleeding.then(duration)));
        event.getDispatcher().register(root);
    }

    private int applyWound(ServerPlayer player, int duration, int bleedLevel) {
        InjuryState state = InjuryState.of(player);
        state.openWound(bleedLevel > 0 ? Math.max(config.woundDurationTicks(), duration) : duration);
        if (bleedLevel > 0) {
            state.startBleeding(duration, bleedLevel);
        }
        sync(player, state);
        return 1;
    }
}
