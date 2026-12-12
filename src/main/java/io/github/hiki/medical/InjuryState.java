package io.github.hiki.medical;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;

final class InjuryState {
    static final String SAVE_KEY = "hiki_medical";
    static final int TICKS_PER_SECOND = 20;
    static final double FULL_BLOOD = 100.0;

    private final CompoundTag data;

    private InjuryState(CompoundTag data) {
        this.data = data;
    }

    static boolean exists(ServerPlayer player) {
        return player.getPersistentData().contains(SAVE_KEY, Tag.TAG_COMPOUND);
    }

    static InjuryState of(ServerPlayer player) {
        CompoundTag persistent = player.getPersistentData();
        if (!exists(player)) {
            CompoundTag medical = new CompoundTag();
            medical.putDouble("blood", FULL_BLOOD);
            persistent.put(SAVE_KEY, medical);
        }
        return new InjuryState(persistent.getCompound(SAVE_KEY));
    }

    int woundTicks() {
        return Math.max(0, data.getInt("wound"));
    }

    int bleedTicks() {
        return woundTicks() > 0 ? Math.max(0, data.getInt("bleed")) : 0;
    }

    int bleedLevel() {
        return Math.clamp(data.getInt("bleedLevel"), 1, 3);
    }

    boolean covered() {
        return woundTicks() > 0 && data.getBoolean("bandaged");
    }

    double blood() {
        if (data.contains("blood", Tag.TAG_ANY_NUMERIC)) {
            double value = data.getDouble("blood");
            if (Double.isFinite(value)) {
                return Math.clamp(value, 0, FULL_BLOOD);
            }
        }
        return FULL_BLOOD;
    }

    void addBlood(double amount) {
        data.putDouble("blood", Math.clamp(blood() + amount, 0, FULL_BLOOD));
    }

    void openWound(int duration) {
        data.putInt("wound", Math.max(woundTicks(), duration));
        data.remove("bandaged");
    }

    void startBleeding(int duration, int level) {
        int currentTicks = bleedTicks();
        data.putInt("bleedLevel", currentTicks > 0 ? Math.max(bleedLevel(), level) : level);
        data.putInt("bleed", Math.max(currentTicks, duration));
    }

    boolean nextTickStartsPulse() {
        int next = Math.clamp(data.getInt("clock"), 0, TICKS_PER_SECOND - 1) + 1;
        data.putInt("clock", next % TICKS_PER_SECOND);
        return next == TICKS_PER_SECOND;
    }

    void elapseSecond() {
        int wound = Math.max(0, woundTicks() - TICKS_PER_SECOND);
        int bleed = Math.max(0, bleedTicks() - TICKS_PER_SECOND);
        data.putInt("wound", wound);
        data.putInt("bleed", wound > 0 ? bleed : 0);
        if (wound == 0) {
            data.remove("bandaged");
        }
        if (wound == 0 || bleed == 0) {
            data.remove("bleedLevel");
        }
    }

    void reset() {
        data.remove("wound");
        data.remove("bleed");
        data.remove("bleedLevel");
        data.remove("bandaged");
        data.putDouble("blood", FULL_BLOOD);
        data.remove("clock");
    }
}
