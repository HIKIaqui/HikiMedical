package io.github.hiki.medical;

record FractureConfig(
        double minimumFallDamage,
        int baseRecoverySeconds,
        int extraRecoverySecondsPerHp,
        double movementPenalty,
        float sprintDamage,
        int sprintDamageIntervalTicks,
        double splintRecoveryFactor,
        boolean reinjuryRemovesSplint
) {
    static final MedicalJson.Section<FractureConfig> SECTION =
            new MedicalJson.Section<>("fractures.json", FractureConfig.class, FractureConfig::validate);

    int recoveryTicks(float fallDamage) {
        double extraHp = Math.floor(fallDamage - minimumFallDamage);
        double seconds = baseRecoverySeconds + extraHp * extraRecoverySecondsPerHp;
        return (int) Math.min(Integer.MAX_VALUE, seconds * InjuryState.TICKS_PER_SECOND);
    }

    private FractureConfig validate() {
        require(Double.isFinite(minimumFallDamage) && minimumFallDamage > 0, "minimum_fall_damage must be positive");
        require(baseRecoverySeconds > 0 && extraRecoverySecondsPerHp >= 0, "invalid recovery duration");
        require(movementPenalty >= 0 && movementPenalty <= 1, "movement_penalty must be between 0 and 1");
        require(Float.isFinite(sprintDamage) && sprintDamage >= 0, "sprint_damage must be nonnegative");
        require(sprintDamageIntervalTicks > 0, "sprint_damage_interval_ticks must be positive");
        require(splintRecoveryFactor > 0 && splintRecoveryFactor <= 1,
                "splint_recovery_factor must be greater than 0 and at most 1");
        return this;
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new IllegalArgumentException(message);
        }
    }
}
