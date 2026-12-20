package io.github.hiki.medical;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.event.entity.player.CanPlayerSleepEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

import java.util.EnumMap;
import java.util.List;

final class SymptomSystem {
    private static final ResourceLocation RECOVERY =
            ResourceLocation.fromNamespaceAndPath(HikiMedical.MOD_ID, "recovery");
    private static final ResourceLocation MAX_STAMINA = ResourceLocation.parse("parcool:max_stamina");
    private static final ResourceLocation FEVER_MODIFIER =
            ResourceLocation.fromNamespaceAndPath(HikiMedical.MOD_ID, "fever_max_stamina");
    private final InjurySystem injuries;
    private final SymptomConfig config;
    private final InfectionConfig infections;

    SymptomSystem(SymptomConfig config, InfectionConfig infections, InjurySystem injuries) {
        this.injuries = injuries;
        this.config = config;
        this.infections = infections;
    }

    void onSleep(CanPlayerSleepEvent event) {
        var player = event.getEntity();
        if (config.agonizingPainPreventsSleep() && player.hasEffect(Symptom.AGONIZING_PAIN.effect())) {
            event.setProblem(Player.BedSleepingProblem.OTHER_PROBLEM);
            player.displayClientMessage(Component.translatable("message.hiki_medical.agonizing_pain_sleep"), true);
        }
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
            if (symptom == Symptom.AGONIZING_PAIN && level > 0) {
                int recoveryLevel = BuiltInRegistries.MOB_EFFECT.getHolder(RECOVERY)
                        .map(player::getEffect)
                        .map(effect -> effect.getAmplifier() + 1)
                        .orElse(0);
                level = config.painAfterRecovery(level, recoveryLevel);
            }
            if (symptom == Symptom.NAUSEA) {
                updateNausea(player, state, level);
            } else {
                var active = player.getEffect(symptom.effect());
                // Timed doses and commands own their timer. Condition markers are infinite.
                if (active == null || active.isInfiniteDuration()) {
                    InjurySystem.updateEffect(player, symptom.effect(), level > 0 ? -1 : 0, level - 1);
                }
            }
        }

        int fever = levelOf(player, Symptom.FEVER);
        BuiltInRegistries.ATTRIBUTE.getHolder(MAX_STAMINA).ifPresent(attribute ->
                InjurySystem.updateModifier(player.getAttribute(attribute), FEVER_MODIFIER, -config.feverPenalty(fever)));

        int failure = levelOf(player, Symptom.ORGAN_FAILURE);
        if (failure == 0 || config.organFailureBloodLossPerLevel() == 0) {
            state.resetOrganFailureClock();
        } else if (state.organFailurePulseDue(config.organFailureIntervalSeconds())) {
            injuries.loseBlood(player, state, failure * config.organFailureBloodLossPerLevel());
        }
    }

    private static int levelOf(ServerPlayer player, Symptom symptom) {
        var effect = player.getEffect(symptom.effect());
        return effect != null && InjurySystem.eligible(player) ? effect.getAmplifier() + 1 : 0;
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
            String id = source.location().toString();
            applyRules(levels, config.rulesFor(id), stamina, infectionTimer);
            applyRules(levels, config.additionalConditions().getOrDefault(id, List.of()), stamina, infectionTimer);
        }
        return levels;
    }

    private static void applyRules(EnumMap<Symptom, Integer> levels, List<SymptomConfig.Rule> rules,
                                   double stamina, double infectionTimer) {
        for (var rule : rules) {
            if (rule.matches(stamina, infectionTimer)) {
                levels.merge(rule.symptom(), rule.level(), Math::max);
            }
        }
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
