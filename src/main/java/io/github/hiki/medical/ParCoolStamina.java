package io.github.hiki.medical;

import net.minecraft.world.entity.player.Player;

import java.lang.reflect.Method;

final class ParCoolStamina {
    private record Api(Method get, Method maximum, Method value, Method exhausted) {}
    private static final Api API = findApi();
    private static boolean warned;

    private ParCoolStamina() {}

    static float fraction(Player player) {
        if (API == null) {
            return 1.0F;
        }
        try {
            Object stamina = API.get().invoke(null, player);
            if (stamina == null) {
                return 1.0F;
            }
            if ((boolean) API.exhausted().invoke(stamina)) {
                return 0.0F;
            }
            double maximum = ((Number) API.maximum().invoke(stamina)).doubleValue();
            double value = ((Number) API.value().invoke(stamina)).doubleValue();
            return Double.isFinite(maximum) && Double.isFinite(value) && maximum > 0.0
                    ? (float) Math.clamp(value / maximum, 0.0, 1.0) : 1.0F;
        } catch (ReflectiveOperationException | LinkageError error) {
            if (!warned) {
                warned = true;
                HikiMedical.LOGGER.warn("Could not read ParCool stamina", error);
            }
            return 1.0F;
        }
    }

    private static Api findApi() {
        try {
            return bind("com.alrex.parcool.api.stamina.IReadableStamina", "max", "value");
        } catch (ClassNotFoundException noParCool4) {
            try {
                return bind("com.alrex.parcool.api.Stamina", "getMaxValue", "getValue");
            } catch (ReflectiveOperationException | LinkageError error) {
                HikiMedical.LOGGER.warn("Could not bind the ParCool 3 stamina API", error);
            }
        } catch (ReflectiveOperationException | LinkageError error) {
            HikiMedical.LOGGER.warn("Could not bind the ParCool 4 stamina API", error);
        }
        return null;
    }

    private static Api bind(String name, String maximum, String value) throws ReflectiveOperationException {
        Class<?> type = Class.forName(name, false, ParCoolStamina.class.getClassLoader());
        return new Api(type.getMethod("get", Player.class), type.getMethod(maximum),
                type.getMethod(value), type.getMethod("isExhausted"));
    }
}
