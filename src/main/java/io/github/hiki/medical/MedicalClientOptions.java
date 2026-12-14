package io.github.hiki.medical;

record MedicalClientOptions(int presyncopeBlackoutTicks) {
    static final MedicalJson.Section<MedicalClientOptions> SECTION =
            new MedicalJson.Section<>("client.json", MedicalClientOptions.class, MedicalClientOptions::validate);

    private MedicalClientOptions validate() {
        if (presyncopeBlackoutTicks < 0 || presyncopeBlackoutTicks > 200) {
            throw new IllegalArgumentException("presyncope_blackout_ticks must be between 0 and 200");
        }
        return this;
    }
}
