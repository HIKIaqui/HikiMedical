package io.github.hiki.medical;

import com.google.gson.FieldNamingPolicy;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.google.gson.JsonSyntaxException;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFileAttributeView;
import java.util.Objects;
import java.util.function.UnaryOperator;

final class MedicalJson {
    private static final Gson GSON = new GsonBuilder()
            .setFieldNamingPolicy(FieldNamingPolicy.LOWER_CASE_WITH_UNDERSCORES)
            .setPrettyPrinting()
            .create();
    private static final String DEFAULTS_PATH = "/hiki_medical/defaults.json";
    private static final JsonObject DEFAULTS = readDefaults();

    private MedicalJson() {}

    record Document(String original, JsonObject values, boolean malformed) {}

    record Section<T>(String filename, Class<T> type, UnaryOperator<T> validator) {
        JsonObject defaults() {
            return Objects.requireNonNull(DEFAULTS.getAsJsonObject(filename), "Missing defaults for " + filename)
                    .deepCopy();
        }

        T load(Path file) {
            try {
                String original = readFile(file);
                if (original == null) {
                    JsonObject defaults = defaults();
                    Files.createDirectories(file.getParent());
                    Files.writeString(file, format(defaults) + '\n');
                    return validator.apply(GSON.fromJson(defaults, type));
                }
                return validator.apply(GSON.fromJson(withDefaults(JsonParser.parseString(original).getAsJsonObject()), type));
            } catch (IOException | JsonParseException | IllegalStateException | IllegalArgumentException error) {
                HikiMedical.LOGGER.error("Could not load {}. Using the bundled defaults. {}", file, error.toString());
                return validator.apply(GSON.fromJson(defaults(), type));
            }
        }

        Document open(Path file) throws IOException {
            String original = readFile(file);
            if (original == null) {
                return new Document(null, defaults(), false);
            }
            try {
                return new Document(original, withDefaults(JsonParser.parseString(original).getAsJsonObject()), false);
            } catch (JsonParseException | IllegalStateException | IllegalArgumentException error) {
                return new Document(original, defaults(), true);
            }
        }

        T save(Path file, Document opened, JsonObject values) throws IOException {
            JsonObject merged = withDefaults(values);
            // Reading the text validates integer fields without silently truncating a decimal.
            T config = validator.apply(GSON.fromJson(format(merged), type));
            if (!Objects.equals(opened.original(), readFile(file))) {
                throw new IOException("The configuration file changed on disk. Reopen it before saving.");
            }
            writeFile(file, format(merged) + '\n');
            return config;
        }

        private JsonObject withDefaults(JsonObject overrides) {
            JsonObject values = defaults();
            overrides.entrySet().forEach(entry -> {
                if (entry.getValue().isJsonNull()) {
                    throw new IllegalArgumentException(entry.getKey() + " must have a value");
                }
                values.add(entry.getKey(), entry.getValue());
            });
            if (type == RadiationConfig.class) {
                values.remove("critical_damage");
                values.remove("critical_damage_interval_seconds");
            }
            return values;
        }
    }

    static String format(JsonElement value) {
        return GSON.toJson(value);
    }

    static JsonElement parseValue(String input) {
        try (var reader = new JsonReader(new StringReader(input))) {
            JsonElement value = GSON.getAdapter(JsonElement.class).read(reader);
            if (reader.peek() != JsonToken.END_DOCUMENT) {
                throw new JsonSyntaxException("Expected a single JSON value.");
            }
            return value;
        } catch (IOException | IllegalStateException error) {
            throw new JsonSyntaxException(error.getMessage(), error);
        }
    }

    private static String readFile(Path file) throws IOException {
        try {
            return Files.readString(file);
        } catch (NoSuchFileException missing) {
            return null;
        }
    }

    private static void writeFile(Path file, String contents) throws IOException {
        Files.createDirectories(file.getParent());
        Path temporary = Files.createTempFile(file.getParent(), "hiki-medical-", ".tmp");
        try {
            Files.writeString(temporary, contents);
            var permissions = Files.getFileAttributeView(file, PosixFileAttributeView.class);
            if (permissions != null && Files.exists(file)) {
                Files.setPosixFilePermissions(temporary, permissions.readAttributes().permissions());
            }
            try {
                Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException unsupported) {
                Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    private static JsonObject readDefaults() {
        try (var reader = new InputStreamReader(Objects.requireNonNull(
                MedicalJson.class.getResourceAsStream(DEFAULTS_PATH), DEFAULTS_PATH), StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(reader).getAsJsonObject();
        } catch (IOException error) {
            throw new IllegalStateException("Cannot load Hiki Medical defaults", error);
        }
    }
}
