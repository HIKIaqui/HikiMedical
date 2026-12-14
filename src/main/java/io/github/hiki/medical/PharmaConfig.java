package io.github.hiki.medical;

import java.nio.file.Path;

record PharmaConfig(
        float recoveryHealAmount,
        int recoveryBaseIntervalSeconds,
        int recoverySecondsFasterPerLevel,
        int recoveryMinimumIntervalSeconds,
        double lethargyStaminaRecoveryPerLevel,
        double astheniaMaxStaminaPerLevel,
        double tremorsHorizontalRecoilPerLevel,
        double tremorsVerticalRecoilPerLevel,
        double tremorsHipFireAccuracyPerLevel
) {
    static final MedicalJson.Section<PharmaConfig> SECTION =
            new MedicalJson.Section<>("pharma.json", PharmaConfig.class, PharmaConfig::validate);

    static PharmaConfig load(Path file) {
        return SECTION.load(file);
    }

    int recoveryIntervalTicks(int amplifier) {
        long interval = (long) recoveryBaseIntervalSeconds - (long) amplifier * recoverySecondsFasterPerLevel;
        return (int) Math.min(Integer.MAX_VALUE,
                Math.max(interval, recoveryMinimumIntervalSeconds) * InjuryState.TICKS_PER_SECOND);
    }

    private PharmaConfig validate() {
        if (!Float.isFinite(recoveryHealAmount) || recoveryHealAmount < 0
                || recoveryBaseIntervalSeconds <= 0 || recoverySecondsFasterPerLevel < 0
                || recoveryMinimumIntervalSeconds <= 0) {
            throw new IllegalArgumentException("invalid Recovery configuration");
        }
        if (!Double.isFinite(lethargyStaminaRecoveryPerLevel) || !Double.isFinite(astheniaMaxStaminaPerLevel)
                || !Double.isFinite(tremorsHorizontalRecoilPerLevel) || !Double.isFinite(tremorsVerticalRecoilPerLevel)
                || !Double.isFinite(tremorsHipFireAccuracyPerLevel)) {
            throw new IllegalArgumentException("invalid pharmacology modifiers");
        }
        return this;
    }
}
