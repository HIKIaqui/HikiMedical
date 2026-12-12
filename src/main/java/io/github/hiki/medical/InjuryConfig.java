package io.github.hiki.medical;

import com.google.gson.FieldNamingPolicy;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;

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
        double bandagedBleedDivisor
) {
    private static final Gson GSON = new GsonBuilder()
            .setFieldNamingPolicy(FieldNamingPolicy.LOWER_CASE_WITH_UNDERSCORES)
            .create();

    static InjuryConfig load(Path file) {
        String defaultJson;
        try (InputStream stream = Objects.requireNonNull(
                InjuryConfig.class.getResourceAsStream("/hiki_medical/injuries.json"))) {
            defaultJson = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException error) {
            throw new IllegalStateException("Cannot load Hiki Medical defaults", error);
        }

        JsonObject defaults = JsonParser.parseString(defaultJson).getAsJsonObject();
        try {
            if (Files.notExists(file)) {
                Files.createDirectories(file.getParent());
                Files.writeString(file, defaultJson);
            }
            JsonObject overrides = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
            JsonObject merged = defaults.deepCopy();
            overrides.entrySet().forEach(entry -> {
                if (entry.getValue().isJsonNull()) {
                    throw new IllegalArgumentException(entry.getKey() + " must have a value");
                }
                merged.add(entry.getKey(), entry.getValue());
            });
            return GSON.fromJson(merged, InjuryConfig.class).validate();
        } catch (IOException | JsonParseException | IllegalStateException | IllegalArgumentException error) {
            HikiMedical.LOGGER.error("Could not load {}. Using the bundled injury defaults. {}", file, error.toString());
            return GSON.fromJson(defaults, InjuryConfig.class).validate();
        }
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
