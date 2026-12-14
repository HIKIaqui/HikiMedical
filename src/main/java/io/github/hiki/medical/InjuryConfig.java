package io.github.hiki.medical;

import java.nio.file.Path;

record InjuryConfig(
        int woundDurationTicks,
        int bleedDurationTicks,
        double woundChance,
        double bleedChance,
        double minimumHitDamage,
        double[] bleedExcessDamageThresholds,
        double[] bloodLossPerSecond,
        double minimumBloodLoss,
        double bloodRegenerationPerSecond,
        int regenerateAboveFoodLevel,
        boolean fatalAtZeroBlood,
        double bandagedBleedDivisor,
        double anemiaBelowBlood,
        double severeAnemiaAtOrBelowBlood,
        double anemiaMovementPenalty,
        double severeAnemiaMovementPenalty
) {
    static final MedicalJson.Section<InjuryConfig> SECTION =
            new MedicalJson.Section<>("injuries.json", InjuryConfig.class, InjuryConfig::validate);

    static InjuryConfig load(Path file) {
        return SECTION.load(file);
    }

    private InjuryConfig validate() {
        require(woundDurationTicks > 0, "wound_duration_ticks must be positive");
        require(bleedDurationTicks > 0, "bleed_duration_ticks must be positive");
        require(inRange(woundChance, 0, 1), "wound_chance must be between 0 and 1");
        require(inRange(bleedChance, 0, 1), "bleed_chance must be between 0 and 1");
        require(nonnegative(minimumHitDamage), "minimum_hit_damage must be nonnegative");
        require(bleedExcessDamageThresholds != null
                && bleedExcessDamageThresholds.length == 2
                && nonnegative(bleedExcessDamageThresholds[0])
                && nonnegative(bleedExcessDamageThresholds[1])
                && bleedExcessDamageThresholds[1] > bleedExcessDamageThresholds[0],
                "bleed_excess_damage_thresholds must contain two increasing values");
        require(bloodLossPerSecond != null && bloodLossPerSecond.length == 3
                && nonnegative(bloodLossPerSecond[0]) && nonnegative(bloodLossPerSecond[1])
                && nonnegative(bloodLossPerSecond[2]), "blood_loss_per_second must contain three nonnegative values");
        require(nonnegative(minimumBloodLoss), "minimum_blood_loss must be nonnegative");
        require(nonnegative(bloodRegenerationPerSecond), "blood_regeneration_per_second must be nonnegative");
        require(inRange(regenerateAboveFoodLevel, 0, 20), "regenerate_above_food_level must be between 0 and 20");
        require(Double.isFinite(bandagedBleedDivisor) && bandagedBleedDivisor >= 1,
                "bandaged_bleed_divisor must be at least 1");
        require(inRange(anemiaBelowBlood, 0, InjuryState.FULL_BLOOD)
                        && inRange(severeAnemiaAtOrBelowBlood, 0, anemiaBelowBlood),
                "invalid anemia thresholds");
        require(inRange(anemiaMovementPenalty, 0, 1) && inRange(severeAnemiaMovementPenalty, 0, 1),
                "invalid anemia movement penalties");
        return this;
    }

    int bleedLevel(double damage) {
        double excess = damage - minimumHitDamage;
        if (excess >= bleedExcessDamageThresholds[1]) {
            return 3;
        }
        return excess >= bleedExcessDamageThresholds[0] ? 2 : 1;
    }

    double bloodLoss(int level) {
        return bloodLossPerSecond[level - 1];
    }

    private static boolean inRange(double value, double min, double max) {
        return value >= min && value <= max;
    }

    private static boolean nonnegative(double value) {
        return Double.isFinite(value) && value >= 0;
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new IllegalArgumentException(message);
        }
    }
}
