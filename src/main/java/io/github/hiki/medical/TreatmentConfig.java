package io.github.hiki.medical;

import net.minecraft.resources.ResourceLocation;

import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

record TreatmentConfig(
        String bandageId,
        String antisepticId,
        String splintId,
        String bloodBagYId,
        String bloodBagZId,
        double bandageHealingFactor,
        double bandageBleedTimeFactor,
        double clottingExtraDurationPerLevel,
        double clottingExtraLossPerLevel,
        boolean antisepticRequiresDirt,
        double bagBlood,
        double reactionBloodLoss,
        int reactionTicks,
        double reactionMovementPenalty,
        int actionCooldownTicks,
        double dirtOnBlockChance,
        double dirtOnEnemyHitChance,
        Set<String> dirtyEnemyTypes,
        int dirtyWoundTicks,
        int washTicks,
        Set<String> blockedRecipeOutputs,
        Map<String, Dose> doses,
        Map<String, Dose> antibioticDoses,
        Map<String, Dose> supportiveDoses
) {
    record Dose(String compound, float amount, float purity, float release) {
        void validate() {
            validateId(compound);
            require(Float.isFinite(amount) && amount > 0, "dose amount must be positive");
            require(rate(purity), "dose purity must be between 0 and 1");
            require(Float.isFinite(release) && release > 0, "dose release must be positive");
        }
    }

    static final MedicalJson.Section<TreatmentConfig> SECTION =
            new MedicalJson.Section<>("treatments.json", TreatmentConfig.class, TreatmentConfig::validate);

    static TreatmentConfig load(Path path) {
        return SECTION.load(path);
    }

    Dose dose(String id) {
        return doses.getOrDefault(id, antibioticDoses.getOrDefault(id, supportiveDoses.get(id)));
    }

    Stream<String> doseIds() {
        return Stream.of(doses, antibioticDoses, supportiveDoses).flatMap(group -> group.keySet().stream()).distinct();
    }

    private TreatmentConfig validate() {
        validateId(bandageId);
        validateId(antisepticId);
        validateId(bloodBagYId);
        validateId(bloodBagZId);
        validateId(splintId);
        Set<String> treatmentIds = Set.of(bandageId, antisepticId, bloodBagYId, bloodBagZId, splintId);
        require(rate(bandageHealingFactor) && rate(bandageBleedTimeFactor),
                "bandage duration factors must be between 0 and 1");
        require(rate(clottingExtraDurationPerLevel) && rate(clottingExtraLossPerLevel),
                "clotting factors must be between 0 and 1");
        require(Double.isFinite(bagBlood) && bagBlood > 0 && bagBlood < InjuryState.FULL_BLOOD,
                "bag_blood must be greater than 0 and less than 100");
        require(Double.isFinite(reactionBloodLoss) && reactionBloodLoss >= 0, "invalid reaction_blood_loss");
        require(rate(reactionMovementPenalty), "reaction_movement_penalty must be between 0 and 1");
        require(reactionTicks >= 0 && actionCooldownTicks >= 0, "reaction and cooldown must be nonnegative");
        require(rate(dirtOnBlockChance) && rate(dirtOnEnemyHitChance), "dirt chances must be between 0 and 1");
        require(dirtyWoundTicks > 0 && washTicks >= 0, "invalid dirt or wash duration");
        dirtyEnemyTypes.forEach(TreatmentConfig::validateId);
        blockedRecipeOutputs.forEach(TreatmentConfig::validateId);
        validateDoses(doses, treatmentIds);
        validateDoses(antibioticDoses, treatmentIds);
        validateDoses(supportiveDoses, treatmentIds);
        return this;
    }

    private static void validateDoses(Map<String, Dose> doses, Set<String> treatmentIds) {
        require(doses != null, "missing doses");
        doses.forEach((id, dose) -> {
            validateId(id);
            require(!treatmentIds.contains(id) && dose != null, "invalid or duplicate treatment ID " + id);
            dose.validate();
        });
    }

    private static void validateId(String id) {
        require(id != null && id.contains(":") && ResourceLocation.tryParse(id) != null, "invalid ID " + id);
    }

    private static boolean rate(double value) {
        return value >= 0 && value <= 1;
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new IllegalArgumentException(message);
        }
    }
}
