package io.github.hiki.medical;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

record InfectionConfig(
        int maximumSeconds,
        double initialFraction,
        double severeFraction,
        double recoveryFraction,
        double infectionMovementPenalty,
        double severeInfectionMovementPenalty,
        int secondsPerAntibioticLevel,
        boolean useConcentrationLevelBonus,
        boolean stackAntibiotics,
        List<String> compounds,
        Set<String> superAntibiotics,
        int guaranteedResistant,
        int guaranteedVulnerable,
        int extraRolls,
        double extraResistanceChance
) {
    static final MedicalJson.Section<InfectionConfig> SECTION =
            new MedicalJson.Section<>("infection.json", InfectionConfig.class, InfectionConfig::validate);

    static InfectionConfig load(Path path) {
        return SECTION.load(path);
    }

    int maxTicks() {
        return maximumSeconds * InjuryState.TICKS_PER_SECOND;
    }

    int ticksAt(double fraction) {
        return Math.clamp(Math.round(maxTicks() * fraction), 1, maxTicks() - 1);
    }

    Profile rollProfile(RandomSource random) {
        var pool = new ArrayList<>(compounds);
        pool.removeAll(superAntibiotics);
        var resistant = new HashSet<String>();
        var vulnerable = new HashSet<String>();
        for (int i = 0; i < guaranteedResistant && !pool.isEmpty(); i++) {
            resistant.add(draw(pool, random));
        }
        for (int i = 0; i < guaranteedVulnerable && !pool.isEmpty(); i++) {
            vulnerable.add(draw(pool, random));
        }
        for (int i = 0; i < extraRolls && !pool.isEmpty(); i++) {
            String compound = draw(pool, random);
            (random.nextDouble() < extraResistanceChance ? resistant : vulnerable).add(compound);
        }
        return new Profile(Set.copyOf(resistant), Set.copyOf(vulnerable));
    }

    int antibioticSeconds(String compound, int level, Profile profile) {
        if (superAntibiotics.contains(compound) || profile.vulnerable().contains(compound)) {
            return Math.clamp(2L * level * secondsPerAntibioticLevel, 1, maximumSeconds);
        }
        return profile.resistant().contains(compound) ? 1
                : Math.clamp((long) level * secondsPerAntibioticLevel, 1, maximumSeconds);
    }

    private InfectionConfig validate() {
        if (maximumSeconds < 1 || maximumSeconds > Integer.MAX_VALUE / InjuryState.TICKS_PER_SECOND
                || secondsPerAntibioticLevel < 1
                || guaranteedResistant < 0 || guaranteedVulnerable < 0 || extraRolls < 0
                || !fraction(initialFraction) || !fraction(severeFraction) || !fraction(recoveryFraction)
                || !(extraResistanceChance >= 0 && extraResistanceChance <= 1)
                || !(infectionMovementPenalty >= 0 && infectionMovementPenalty <= 1)
                || !(severeInfectionMovementPenalty >= 0 && severeInfectionMovementPenalty <= 1)) {
            throw new IllegalArgumentException("invalid infection rules");
        }
        var ids = new HashSet<String>();
        for (String compound : compounds) {
            if (compound == null || !compound.contains(":") || ResourceLocation.tryParse(compound) == null || !ids.add(compound)) {
                throw new IllegalArgumentException("invalid or duplicate antibiotic: " + compound);
            }
        }
        if (!ids.containsAll(superAntibiotics)) {
            throw new IllegalArgumentException("super_antibiotics must be entries of compounds");
        }
        return this;
    }

    private static boolean fraction(double value) {
        return value > 0 && value < 1;
    }

    private static String draw(List<String> pool, RandomSource random) {
        return pool.remove(random.nextInt(pool.size()));
    }

    record Profile(Set<String> resistant, Set<String> vulnerable) {}
}
