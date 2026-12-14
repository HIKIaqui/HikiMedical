package io.github.hiki.medical;

import net.minecraft.world.level.GameRules;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;

import java.nio.file.Path;

record MedicalWorldRules(boolean disableFoodRegenerationByDefault) {
    static final MedicalJson.Section<MedicalWorldRules> SECTION =
            new MedicalJson.Section<>("world.json", MedicalWorldRules.class, config -> config);

    static MedicalWorldRules load(Path file) {
        return SECTION.load(file);
    }

    void applyToNewWorld(ServerAboutToStartEvent event) {
        var server = event.getServer();
        if (disableFoodRegenerationByDefault && server.isDedicatedServer()
                && !server.getWorldData().overworldData().isInitialized()) {
            disableFoodRegeneration(server.getWorldData().getGameRules());
        }
    }

    static void disableFoodRegeneration(GameRules rules) {
        rules.getRule(GameRules.RULE_NATURAL_REGENERATION).set(false, null);
    }
}
