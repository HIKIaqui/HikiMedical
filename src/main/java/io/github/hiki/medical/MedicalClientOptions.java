package io.github.hiki.medical;

import net.minecraft.resources.ResourceLocation;

import java.util.List;

record MedicalClientOptions(
        int presyncopeBlackoutTicks,
        float painShakeDegrees,
        int painShakeFrequencyHz,
        List<String> hallucinationSounds,
        List<Interval> hallucinationIntervals,
        double hallucinationMinDistance,
        double hallucinationMaxDistance,
        double hallucinationVerticalRange,
        float hallucinationVolume
) {
    record Interval(int minTicks, int maxTicks) {}

    static final MedicalJson.Section<MedicalClientOptions> SECTION =
            new MedicalJson.Section<>("client.json", MedicalClientOptions.class, MedicalClientOptions::validate);

    Interval intervalFor(int level) {
        return hallucinationIntervals.get(Math.clamp(level, 1, hallucinationIntervals.size()) - 1);
    }

    private MedicalClientOptions validate() {
        if (presyncopeBlackoutTicks < 0 || presyncopeBlackoutTicks > 200) {
            throw new IllegalArgumentException("presyncope_blackout_ticks must be between 0 and 200");
        }
        if (!Float.isFinite(painShakeDegrees) || painShakeDegrees < 0 || painShakeDegrees > 5
                || painShakeFrequencyHz < 1 || painShakeFrequencyHz > 120) {
            throw new IllegalArgumentException("Pain shake requires 0–5 degrees and 1–120 Hz");
        }
        if (hallucinationSounds == null || hallucinationSounds.stream().anyMatch(id ->
                id == null || id.isBlank() || ResourceLocation.tryParse(id) == null)) {
            throw new IllegalArgumentException("Invalid hallucination sound ID");
        }
        if (hallucinationIntervals == null || hallucinationIntervals.isEmpty()
                || hallucinationIntervals.stream().anyMatch(interval -> interval == null
                || interval.minTicks < 1 || interval.maxTicks < interval.minTicks)) {
            throw new IllegalArgumentException("Each hallucination interval requires 1 <= min_ticks <= max_ticks");
        }
        if (!(hallucinationMinDistance >= 0 && hallucinationMinDistance <= hallucinationMaxDistance
                && Double.isFinite(hallucinationMaxDistance) && Double.isFinite(hallucinationVerticalRange)
                && hallucinationVerticalRange >= 0 && hallucinationVolume >= 0 && hallucinationVolume <= 1)) {
            throw new IllegalArgumentException("Invalid hallucination distance, vertical range or volume");
        }
        return this;
    }
}
