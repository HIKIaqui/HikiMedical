package io.github.hiki.medical;

import com.dizzafizza.createbigpharma.pharma.Compound;
import com.dizzafizza.createbigpharma.pharma.PharmacologyEngine;
import com.dizzafizza.createbigpharma.registry.PharmaAttachments;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

import java.util.function.ToIntFunction;

final class InfectionSystem {
    private static final ResourceLocation ANTIBIOTIC_ACTION =
            ResourceLocation.fromNamespaceAndPath("createbigpharma", "antibiotic_action");
    private final InfectionConfig config;

    InfectionSystem(InfectionConfig config) {
        this.config = config;
    }

    void start(ServerPlayer player, InjuryState state) {
        start(player, state, false);
    }

    void start(ServerPlayer player, InjuryState state, boolean severe) {
        state.setInfection(severe, config.ticksAt(severe ? config.severeFraction() : config.initialFraction()));
        state.setAntibioticProfile(config.rollProfile(player.getRandom()));
    }

    void tick(ServerPlayer player, InjuryState state) {
        if (!state.infected()) {
            return;
        }
        initialize(player, state);
        var profile = state.antibioticProfile();
        var doses = PharmaAttachments.DOSES.get();
        long seconds = 0;
        if (player.hasData(doses)) {
            var plasma = player.getData(doses);
            var physiology = player.getData(PharmaAttachments.PHYSIOLOGY.get());
            var registry = PharmacologyEngine.compoundRegistry(player);
            seconds = activeTreatmentSeconds(profile, compoundId -> {
                var id = ResourceLocation.parse(compoundId);
                var compound = registry.get(id);
                if (compound == null) {
                    return 0;
                }
                float amount = plasma.plasmaOf(id);
                float effective = amount * (1.0F - physiology.toleranceOf(id) * 0.7F);
                return amount >= compound.overdoseThreshold() ? 0 : antibioticLevel(compound, effective);
            });
        }
        advance(state, seconds);
    }

    void initialize(ServerPlayer player, InjuryState state) {
        if (!state.infected()) {
            return;
        }
        if (state.severeInfection() && state.infectionTicks() == 0) {
            state.setInfection(true, config.ticksAt(config.severeFraction()));
        }
        if (state.antibioticProfile() == null) {
            state.setAntibioticProfile(config.rollProfile(player.getRandom()));
        }
    }

    private int antibioticLevel(Compound compound, float effectiveConcentration) {
        int strongest = 0;
        for (Compound.EffectSpec spec : compound.effects()) {
            if (spec.effect().is(ANTIBIOTIC_ACTION) && effectiveConcentration >= spec.minConcentration()) {
                int bonus = config.useConcentrationLevelBonus() && effectiveConcentration >= spec.minConcentration() * 3
                        ? 1 : 0;
                strongest = Math.max(strongest, Math.clamp((long) spec.amplifier() + 1 + bonus, 1, Integer.MAX_VALUE));
            }
        }
        return strongest;
    }

    long activeTreatmentSeconds(InfectionConfig.Profile profile, ToIntFunction<String> levels) {
        long seconds = 0;
        for (String id : config.compounds()) {
            int level = levels.applyAsInt(id);
            if (level > 0) {
                int treatment = config.antibioticSeconds(id, level, profile);
                seconds = config.stackAntibiotics() ? seconds + treatment : Math.max(seconds, treatment);
            }
        }
        return seconds;
    }

    void advance(InjuryState state, long treatmentSeconds) {
        long ticks = state.infectionTicks() + (treatmentSeconds - 1) * InjuryState.TICKS_PER_SECOND;
        if (ticks >= config.maxTicks()) {
            if (state.severeInfection()) {
                state.setInfection(false, config.ticksAt(config.recoveryFraction()));
            } else {
                state.clearInfection();
            }
        } else if (ticks <= 0) {
            state.setInfection(true, config.ticksAt(config.severeFraction()));
        } else {
            state.setInfection(state.severeInfection(), (int) ticks);
        }
    }

    double movementPenalty(InjuryState state) {
        return state.severeInfection() ? config.severeInfectionMovementPenalty()
                : state.infected() ? config.infectionMovementPenalty() : 0;
    }
}
