package io.github.hiki.medical;

import net.minecraft.resources.ResourceLocation;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

record SymptomConfig(
        Map<String, List<Rule>> conditions,
        Map<String, List<Rule>> radiationConditions,
        int nauseaStartSeconds,
        int nauseaMaximumSeconds,
        int nauseaRepeatDelaySeconds,
        int antiemeticBaseSeconds,
        int antiemeticExtraSecondsPerLevel,
        int vomitFoodLoss,
        int vomitHydrationLoss,
        int vomitPuddleSeconds
) {
    record Rule(Symptom symptom, int level, Double staminaAtMost, Double infectionTimerAtMost) {
        boolean matches(double stamina, double infectionTimer) {
            return (staminaAtMost == null || stamina <= staminaAtMost)
                    && (infectionTimerAtMost == null || infectionTimer <= infectionTimerAtMost);
        }

        boolean valid() {
            return symptom != null && level >= 1 && level <= 256
                    && optionalFraction(staminaAtMost) && optionalFraction(infectionTimerAtMost);
        }

        private static boolean optionalFraction(Double value) {
            return value == null || value >= 0.0 && value <= 1.0;
        }
    }

    static final MedicalJson.Section<SymptomConfig> SECTION =
            new MedicalJson.Section<>("symptoms.json", SymptomConfig.class, SymptomConfig::validate);

    static SymptomConfig load(Path file) {
        return SECTION.load(file);
    }

    private SymptomConfig validate() {
        validateConditions(conditions);
        validateConditions(radiationConditions);
        require(nauseaStartSeconds >= 1 && nauseaStartSeconds <= nauseaMaximumSeconds
                && validSeconds(nauseaMaximumSeconds), "invalid nausea duration");
        require(validSeconds(nauseaRepeatDelaySeconds) && validSeconds(antiemeticBaseSeconds)
                && validSeconds(antiemeticExtraSecondsPerLevel), "invalid repeat delay or antiemetic strength");
        require(vomitFoodLoss >= 0 && vomitFoodLoss <= 20
                && vomitHydrationLoss >= 0 && vomitHydrationLoss <= 20
                && validSeconds(vomitPuddleSeconds), "invalid vomit loss or puddle duration");
        return this;
    }

    List<Rule> rulesFor(String source) {
        return conditions.getOrDefault(source, radiationConditions.getOrDefault(source, List.of()));
    }

    private static void validateConditions(Map<String, List<Rule>> rulesBySource) {
        require(rulesBySource != null, "missing conditions");
        rulesBySource.forEach((id, rules) -> {
            require(id != null && id.contains(":") && ResourceLocation.tryParse(id) != null
                    && !Symptom.isMarker(id), "invalid symptom source " + id);
            require(rules != null && rules.stream().allMatch(rule -> rule != null && rule.valid()),
                    "invalid symptom rule for " + id);
        });
    }

    int advanceNausea(int remaining, int symptomLevel, int antiemeticLevel) {
        long restored = antiemeticLevel > 0
                ? antiemeticBaseSeconds + (long) (antiemeticLevel - 1) * antiemeticExtraSecondsPerLevel
                : 0;
        return Math.clamp((long) remaining + restored - symptomLevel, 0, nauseaMaximumSeconds);
    }

    private static boolean validSeconds(int seconds) {
        return seconds >= 0 && seconds <= Integer.MAX_VALUE / InjuryState.TICKS_PER_SECOND;
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new IllegalArgumentException(message);
        }
    }
}
