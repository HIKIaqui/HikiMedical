package io.github.hiki.medical;

record RadiationConfig(
        double sicknessThresholdRads,
        double criticalThresholdRads,
        int sicknessLingerSeconds,
        int criticalLingerSeconds,
        float criticalDamage,
        int criticalDamageIntervalSeconds
) {
    static final MedicalJson.Section<RadiationConfig> SECTION =
            new MedicalJson.Section<>("radiation.json", RadiationConfig.class, RadiationConfig::validate);

    private RadiationConfig validate() {
        if (!Double.isFinite(sicknessThresholdRads) || !Double.isFinite(criticalThresholdRads)
                || sicknessThresholdRads <= 0 || criticalThresholdRads <= sicknessThresholdRads) {
            throw new IllegalArgumentException("Radiation thresholds must be positive and increasing.");
        }
        int maxSeconds = Integer.MAX_VALUE / InjuryState.TICKS_PER_SECOND - 1;
        if (sicknessLingerSeconds < 0 || sicknessLingerSeconds > maxSeconds
                || criticalLingerSeconds < 0 || criticalLingerSeconds > maxSeconds) {
            throw new IllegalArgumentException("Radiation linger times are out of range.");
        }
        if (!Float.isFinite(criticalDamage) || criticalDamage < 0 || criticalDamageIntervalSeconds < 1) {
            throw new IllegalArgumentException("Critical radiation requires nonnegative damage and a positive interval.");
        }
        return this;
    }
}
