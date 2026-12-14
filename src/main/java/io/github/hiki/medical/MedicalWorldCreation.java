package io.github.hiki.medical;

import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ScreenEvent;

import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

final class MedicalWorldCreation {
    private final Set<CreateWorldScreen> initialized = Collections.newSetFromMap(new WeakHashMap<>());

    static void register(IEventBus gameBus) {
        var defaults = new MedicalWorldCreation();
        gameBus.addListener(defaults::applyDefault);
    }

    private void applyDefault(ScreenEvent.Init.Pre event) {
        if (event.getScreen() instanceof CreateWorldScreen screen && initialized.add(screen)) {
            MedicalWorldRules.disableFoodRegeneration(screen.getUiState().getGameRules());
        }
    }
}
