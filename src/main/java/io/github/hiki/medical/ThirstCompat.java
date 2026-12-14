package io.github.hiki.medical;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

import java.lang.reflect.Method;

final class ThirstCompat {
    private record Api(Method enabled, Method thirst, Method setThirst, Method quenched,
                       Method setQuenched, Method sync) {}

    private static final ResourceLocation PLAYER_THIRST = ResourceLocation.fromNamespaceAndPath("thirst", "player_thirst");
    private static final Api API = ModList.get().isLoaded("thirst") ? findApi() : null;
    private static boolean warned;

    private ThirstCompat() {}

    static void loseHydration(ServerPlayer player, int amount) {
        if (API == null || amount == 0) {
            return;
        }
        var attachment = NeoForgeRegistries.ATTACHMENT_TYPES.get(PLAYER_THIRST);
        if (attachment == null) {
            warn("Could not find the Thirst Was Taken player attachment", null);
            return;
        }
        try {
            Object stats = player.getData(attachment);
            if (!(boolean) API.enabled().invoke(stats)) {
                return;
            }
            int thirst = Math.max(0, (int) API.thirst().invoke(stats) - amount);
            int quenched = Math.max(0, (int) API.quenched().invoke(stats) - amount);
            API.setThirst().invoke(stats, thirst);
            API.setQuenched().invoke(stats, quenched);
            API.sync().invoke(stats, player);
        } catch (ReflectiveOperationException | IllegalArgumentException | LinkageError error) {
            warn("Could not update Thirst Was Taken hydration", error);
        }
    }

    private static Api findApi() {
        try {
            Class<?> type = Class.forName("dev.ghen.thirst.foundation.common.capability.IThirst",
                    false, ThirstCompat.class.getClassLoader());
            return new Api(type.getMethod("getShouldTickThirst"), type.getMethod("getThirst"),
                    type.getMethod("setThirst", int.class), type.getMethod("getQuenched"),
                    type.getMethod("setQuenched", int.class), type.getMethod("updateThirstData", Player.class));
        } catch (ReflectiveOperationException | LinkageError error) {
            warn("Could not bind the Thirst Was Taken API", error);
            return null;
        }
    }

    private static void warn(String message, Throwable error) {
        if (!warned) {
            warned = true;
            HikiMedical.LOGGER.warn(message, error);
        }
    }
}
