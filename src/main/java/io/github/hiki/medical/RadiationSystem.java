package io.github.hiki.medical;

import com.dizzafizza.createbigpharma.pharma.DoseForm;
import com.dizzafizza.createbigpharma.pharma.PharmaDoses;
import com.dizzafizza.createbigpharma.pharma.PharmacologyEngine;
import com.dizzafizza.createbigpharma.registry.PharmaAttachments;
import com.mojang.brigadier.arguments.FloatArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

import java.util.Locale;

final class RadiationSystem {
    static final ResourceLocation RADS = ResourceLocation.fromNamespaceAndPath("hiki", "rads");
    private static final ResourceKey<DamageType> DAMAGE = ResourceKey.create(Registries.DAMAGE_TYPE,
            ResourceLocation.fromNamespaceAndPath(HikiMedical.MOD_ID, "radiation"));
    private static final DoseForm EXPOSURE_FORM = DoseForm.INHALER;

    private final RadiationConfig config;

    RadiationSystem(RadiationConfig config) {
        this.config = config;
    }

    void onPlayerTick(PlayerTickEvent.Post event) {
        if (event.getEntity() instanceof ServerPlayer player && InjurySystem.eligible(player)
                && player.tickCount % InjuryState.TICKS_PER_SECOND == 0) {
            tick(player);
        }
    }

    void tick(ServerPlayer player) {
        var state = InjuryState.of(player);
        if (updateConditions(player, absorbedRads(player))) {
            if (config.criticalDamage() > 0 && state.radiationDamageDue(config.criticalDamageIntervalSeconds())) {
                var type = player.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE).getHolderOrThrow(DAMAGE);
                player.hurt(new DamageSource(type), config.criticalDamage());
            }
        } else {
            state.resetRadiationDamageClock();
        }
    }

    private boolean updateConditions(ServerPlayer player, float absorbed) {
        if (absorbed >= config.criticalThresholdRads()) {
            player.removeEffect(HikiMedical.RADIATION_SICKNESS);
            keepEffect(player, HikiMedical.CRITICAL_RADIATION_SICKNESS, config.criticalLingerSeconds());
            return true;
        }
        if (!player.hasEffect(HikiMedical.CRITICAL_RADIATION_SICKNESS) && absorbed >= config.sicknessThresholdRads()) {
            keepEffect(player, HikiMedical.RADIATION_SICKNESS, config.sicknessLingerSeconds());
        }
        return false;
    }

    private static void keepEffect(ServerPlayer player, Holder<MobEffect> effect, int lingerSeconds) {
        int duration = (lingerSeconds + 1) * InjuryState.TICKS_PER_SECOND;
        player.addEffect(new MobEffectInstance(effect, duration, 0, false, false, true));
    }

    static float absorbedRads(ServerPlayer player) {
        var attachment = PharmaAttachments.DOSES.get();
        return player.hasData(attachment) ? player.getData(attachment).plasmaOf(RADS) : 0.0F;
    }

    static float expose(ServerPlayer player, float incidentRads) {
        if (!InjurySystem.eligible(player) || !Float.isFinite(incidentRads) || incidentRads <= 0) {
            return 0;
        }
        float unshielded = (float) Math.max(0, incidentRads - player.getAttributeValue(MedicalAttributes.RAD_RESISTANCE));
        if (unshielded == 0) {
            return 0;
        }
        var compound = PharmacologyEngine.compoundRegistry(player).get(RADS);
        if (compound == null) {
            return 0;
        }

        var attachment = PharmaAttachments.DOSES.get();
        var doses = player.getData(attachment);
        float total = 0;
        PharmaDoses.DoseEntry ongoing = null;
        for (var dose : doses.entries()) {
            if (RADS.equals(dose.compound)) {
                total += dose.gut + dose.plasma;
                if (dose.form == EXPOSURE_FORM && dose.purity == 1.0F && dose.release == 1.0F) {
                    ongoing = dose;
                }
            }
        }
        float amount = Math.min(unshielded, Math.max(0, Math.nextDown(compound.overdoseThreshold()) - total));
        if (amount > 0) {
            // Keep repeated environmental exposure in one dose entry.
            if (ongoing == null) {
                doses.add(new PharmaDoses.DoseEntry(RADS, amount, 0, 0, EXPOSURE_FORM));
            } else {
                ongoing.gut += amount;
            }
            player.setData(attachment, doses);
        }
        return amount;
    }

    boolean setAbsorbedRads(ServerPlayer player, float rads) {
        var compound = PharmacologyEngine.compoundRegistry(player).get(RADS);
        if (compound == null || !Float.isFinite(rads) || rads < 0 || rads >= compound.overdoseThreshold()) {
            return false;
        }
        var attachment = PharmaAttachments.DOSES.get();
        var doses = player.getData(attachment);
        doses.entries().removeIf(dose -> RADS.equals(dose.compound));
        if (rads > 0) {
            doses.add(new PharmaDoses.DoseEntry(RADS, 0, rads, rads, EXPOSURE_FORM));
        }
        player.setData(attachment, doses);
        InjuryState.of(player).resetRadiationDamageClock();
        player.removeEffect(HikiMedical.RADIATION_SICKNESS);
        player.removeEffect(HikiMedical.CRITICAL_RADIATION_SICKNESS);
        if (InjurySystem.eligible(player)) {
            updateConditions(player, rads);
        }
        return true;
    }

    LiteralArgumentBuilder<CommandSourceStack> commands() {
        return Commands.literal("radiation")
                .then(Commands.literal("status")
                        .executes(context -> report(context.getSource(), context.getSource().getPlayerOrException()))
                        .then(Commands.argument("player", EntityArgument.player())
                                .executes(context -> report(context.getSource(), EntityArgument.getPlayer(context, "player")))))
                .then(Commands.literal("expose")
                        .then(Commands.argument("players", EntityArgument.players())
                                .then(Commands.argument("rads", FloatArgumentType.floatArg(0))
                                        .executes(context -> {
                                            int count = 0;
                                            for (var player : EntityArgument.getPlayers(context, "players")) {
                                                if (expose(player, FloatArgumentType.getFloat(context, "rads")) > 0) {
                                                    count++;
                                                }
                                            }
                                            return count;
                                        }))))
                .then(Commands.literal("set")
                        .then(Commands.argument("players", EntityArgument.players())
                                .then(Commands.argument("rads", FloatArgumentType.floatArg(0))
                                        .executes(context -> {
                                            int count = 0;
                                            for (var player : EntityArgument.getPlayers(context, "players")) {
                                                if (setAbsorbedRads(player, FloatArgumentType.getFloat(context, "rads"))) {
                                                    report(context.getSource(), player);
                                                    count++;
                                                }
                                            }
                                            if (count == 0) {
                                                context.getSource().sendFailure(Component.translatable("command.hiki_medical.radiation.invalid"));
                                            }
                                            return count;
                                        }))));
    }

    private static int report(CommandSourceStack source, ServerPlayer player) {
        String rads = String.format(Locale.ROOT, "%.2f", absorbedRads(player));
        String resistance = String.format(Locale.ROOT, "%.2f", player.getAttributeValue(MedicalAttributes.RAD_RESISTANCE));
        source.sendSuccess(() -> Component.translatable("command.hiki_medical.radiation.status",
                player.getDisplayName(), rads, resistance), false);
        return 1;
    }
}
