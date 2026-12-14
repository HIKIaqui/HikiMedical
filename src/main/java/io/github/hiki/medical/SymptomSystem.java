package io.github.hiki.medical;

import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

import java.util.EnumMap;

final class SymptomSystem {
    private final SymptomConfig config;
    private final InfectionConfig infections;

    SymptomSystem(SymptomConfig config, InfectionConfig infections) {
        this.config = config;
        this.infections = infections;
    }

    void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)
                || player.tickCount % InjuryState.TICKS_PER_SECOND != 0) {
            return;
        }

        var state = InjuryState.of(player);
        var levels = InjurySystem.eligible(player) ? activeLevels(player, state)
                : new EnumMap<Symptom, Integer>(Symptom.class);
        for (Symptom symptom : Symptom.values()) {
            int level = levels.getOrDefault(symptom, 0);
            if (symptom == Symptom.NAUSEA) {
                updateNausea(player, state, level);
            } else {
                InjurySystem.updateEffect(player, symptom.effect(), level > 0 ? -1 : 0, level - 1);
            }
        }
    }

    private EnumMap<Symptom, Integer> activeLevels(ServerPlayer player, InjuryState state) {
        var levels = new EnumMap<Symptom, Integer>(Symptom.class);
        double stamina = ParCoolStamina.fraction(player);
        double infectionTimer = state.infected() ? state.infectionTicks() / (double) infections.maxTicks()
                : Double.POSITIVE_INFINITY;

        for (var effect : player.getActiveEffects()) {
            var source = effect.getEffect().unwrapKey().orElse(null);
            if (source == null) {
                continue;
            }
            var rules = config.conditions().get(source.location().toString());
            if (rules == null) {
                continue;
            }
            for (var rule : rules) {
                if (rule.matches(stamina, infectionTimer)) {
                    levels.merge(rule.symptom(), rule.level(), Math::max);
                }
            }
        }
        return levels;
    }

    private void updateNausea(ServerPlayer player, InjuryState state, int level) {
        int seconds = state.nauseaSeconds();
        int cooldown = state.vomitCooldownSeconds();
        if (cooldown > 0) {
            state.setVomitCooldownSeconds(cooldown - 1);
        }
        if (level == 0 || cooldown > 0) {
            seconds = 0;
        } else if (seconds == 0) {
            seconds = config.nauseaStartSeconds();
        } else {
            var antiemetic = player.getEffect(Symptom.ANTIEMETIC_ACTION);
            int antiemeticLevel = antiemetic == null ? 0 : antiemetic.getAmplifier() + 1;
            seconds = config.advanceNausea(seconds, level, antiemeticLevel);
            if (seconds == 0) {
                Vomiting.episode(player, config);
                state.setVomitCooldownSeconds(config.nauseaRepeatDelaySeconds());
            }
        }
        state.setNauseaSeconds(seconds);
        InjurySystem.updateEffect(player, Symptom.NAUSEA.effect(), seconds * InjuryState.TICKS_PER_SECOND,
                level - 1, 2);
    }
}
