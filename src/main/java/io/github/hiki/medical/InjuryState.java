package io.github.hiki.medical;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;

import java.util.HashSet;
import java.util.Set;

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

    boolean canBandage() {
        return woundTicks() > 0 && !covered() && actionReady();
    }

    void bandage(TreatmentConfig config) {
        data.putBoolean("bandaged", true);
        data.putInt("wound", Math.max(TICKS_PER_SECOND, (int) (woundTicks() * config.bandageHealingFactor())));
        data.putInt("bleed", (int) (bleedTicks() * config.bandageBleedTimeFactor()));
        startCooldown(config);
    }

    int fractureTicks() {
        return Math.max(0, data.getInt("fractureTicks"));
    }

    boolean splinted() {
        return fractureTicks() > 0 && data.getBoolean("splintedFracture");
    }

    boolean canSplint() {
        return fractureTicks() > 0 && !splinted();
    }

    void fracture(int duration, FractureConfig config) {
        boolean keepSplint = splinted() && !config.reinjuryRemovesSplint();
        if (keepSplint) {
            duration = splintedDuration(duration, config.splintRecoveryFactor());
        } else {
            data.remove("splintedFracture");
        }
        data.putInt("fractureTicks", Math.max(fractureTicks(), duration));
        data.remove("fractureSprintTicks");
    }

    boolean applySplint(double recoveryFactor) {
        if (!canSplint()) {
            return false;
        }
        data.putInt("fractureTicks", splintedDuration(fractureTicks(), recoveryFactor));
        data.putBoolean("splintedFracture", true);
        data.remove("fractureSprintTicks");
        return true;
    }

    private static int splintedDuration(int ticks, double recoveryFactor) {
        return Math.max(1, (int) Math.ceil(ticks * recoveryFactor));
    }

    boolean tickFracture() {
        int ticks = fractureTicks();
        if (ticks == 1) {
            clearFracture();
            return true;
        }
        if (ticks > 1) {
            data.putInt("fractureTicks", ticks - 1);
        }
        return false;
    }

    boolean fractureSprintDamageDue(int intervalTicks) {
        int elapsed = data.getInt("fractureSprintTicks");
        if (elapsed >= intervalTicks - 1) {
            data.remove("fractureSprintTicks");
            return true;
        }
        data.putInt("fractureSprintTicks", elapsed + 1);
        return false;
    }

    private void clearFracture() {
        data.remove("fractureTicks");
        data.remove("splintedFracture");
        data.remove("fractureSprintTicks");
    }

    boolean dirty() {
        return data.getBoolean("dirty");
    }

    int contaminationTicks() {
        return Math.max(0, data.getInt("contamination"));
    }

    boolean infected() {
        return severeInfection() || infectionTicks() > 0;
    }

    boolean severeInfection() {
        return data.getBoolean("severeInfection");
    }

    int infectionTicks() {
        return Math.max(0, data.getInt("infection"));
    }

    void setInfection(boolean severe, int ticks) {
        data.putBoolean("severeInfection", severe);
        data.putInt("infection", ticks);
    }

    InfectionConfig.Profile antibioticProfile() {
        if (!data.contains("resistantAntibiotics", Tag.TAG_LIST)) {
            return null;
        }
        return new InfectionConfig.Profile(readIds("resistantAntibiotics"), readIds("vulnerableAntibiotics"));
    }

    void setAntibioticProfile(InfectionConfig.Profile profile) {
        data.put("resistantAntibiotics", idList(profile.resistant()));
        data.put("vulnerableAntibiotics", idList(profile.vulnerable()));
    }

    private Set<String> readIds(String key) {
        ListTag list = data.getList(key, Tag.TAG_STRING);
        var result = new HashSet<String>();
        for (int i = 0; i < list.size(); i++) {
            result.add(list.getString(i));
        }
        return result;
    }

    private static ListTag idList(Set<String> ids) {
        var list = new ListTag();
        ids.stream().sorted().forEach(id -> list.add(StringTag.valueOf(id)));
        return list;
    }

    void clearInfection() {
        data.remove("infection");
        data.remove("severeInfection");
        data.remove("resistantAntibiotics");
        data.remove("vulnerableAntibiotics");
    }

    int nauseaSeconds() {
        return Math.max(0, data.getInt("nauseaSeconds"));
    }

    void setNauseaSeconds(int seconds) {
        if (seconds > 0) {
            data.putInt("nauseaSeconds", seconds);
        } else {
            data.remove("nauseaSeconds");
        }
    }

    int vomitCooldownSeconds() {
        return Math.max(0, data.getInt("vomitCooldownSeconds"));
    }

    void setVomitCooldownSeconds(int seconds) {
        if (seconds > 0) {
            data.putInt("vomitCooldownSeconds", seconds);
        } else {
            data.remove("vomitCooldownSeconds");
        }
    }

    void markDirty() {
        data.putBoolean("dirty", true);
    }

    void contaminateIfExposed(TreatmentConfig config) {
        if (dirty() && woundTicks() > 0 && !covered() && contaminationTicks() == 0
                && data.getInt("infection") == 0 && !data.getBoolean("severeInfection")) {
            data.putInt("contamination", config.dirtyWoundTicks());
        }
    }

    void disinfect() {
        data.remove("dirty");
        data.remove("contamination");
    }

    void wash(boolean inWater, int washTicks) {
        if (!inWater || washTicks == 0 || !dirty()) {
            data.remove("wash");
            return;
        }
        int elapsed = data.getInt("wash") + TICKS_PER_SECOND;
        if (elapsed >= washTicks) {
            data.remove("dirty");
            data.remove("wash");
        } else {
            data.putInt("wash", elapsed);
        }
    }

    int reactionTicks() {
        return Math.max(0, data.getInt("reaction"));
    }

    String bloodType(ServerPlayer player) {
        String type = data.getString("type");
        if (!type.equals("Y") && !type.equals("Z")) {
            type = (player.getUUID().toString().hashCode() & 1) == 0 ? "Y" : "Z";
            data.putString("type", type);
        }
        return type;
    }

    void receiveBlood(String recipient, String donor, TreatmentConfig config) {
        if (recipient.equals(donor)) {
            addBlood(config.bagBlood());
        } else {
            addBlood(-config.reactionBloodLoss());
            data.putInt("reaction", config.reactionTicks());
        }
    }

    boolean actionReady() {
        return data.getInt("cooldown") <= 0;
    }

    void startCooldown(TreatmentConfig config) {
        data.putInt("cooldown", config.actionCooldownTicks());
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
        if (currentTicks == 0) {
            clearClotting();
        }
        data.putInt("bleedLevel", currentTicks > 0 ? Math.max(bleedLevel(), level) : level);
        data.putInt("bleed", Math.max(currentTicks, duration));
    }

    void impairClotting(int level, TreatmentConfig config) {
        if (bleedTicks() == 0 || data.getBoolean("clottingApplied")) {
            return;
        }
        int duration = (int) Math.ceil(bleedTicks() * (1 + level * config.clottingExtraDurationPerLevel()));
        data.putInt("bleed", duration);
        data.putInt("wound", Math.max(woundTicks(), duration));
        data.putBoolean("clottingApplied", true);
        data.putDouble("clottingLossMultiplier", 1 + level * config.clottingExtraLossPerLevel());
    }

    double clottingLossMultiplier() {
        return data.getBoolean("clottingApplied") ? data.getDouble("clottingLossMultiplier") : 1.0;
    }

    boolean nextTickStartsPulse() {
        if (!actionReady()) {
            data.putInt("cooldown", data.getInt("cooldown") - 1);
        }
        int next = Math.clamp(data.getInt("clock"), 0, TICKS_PER_SECOND - 1) + 1;
        data.putInt("clock", next % TICKS_PER_SECOND);
        return next == TICKS_PER_SECOND;
    }

    boolean elapseSecond() {
        int wound = Math.max(0, woundTicks() - TICKS_PER_SECOND);
        int bleed = Math.max(0, bleedTicks() - TICKS_PER_SECOND);
        data.putInt("wound", wound);
        data.putInt("bleed", wound > 0 ? bleed : 0);
        data.putInt("reaction", Math.max(0, reactionTicks() - TICKS_PER_SECOND));
        int contamination = contaminationTicks();
        if (contamination > 0) {
            data.putInt("contamination", Math.max(0, contamination - TICKS_PER_SECOND));
        }
        if (wound == 0) {
            data.remove("bandaged");
        }
        if (wound == 0 || bleed == 0) {
            data.remove("bleedLevel");
            clearClotting();
        }
        return contamination > 0 && contamination <= TICKS_PER_SECOND;
    }

    boolean radiationDamageDue(int intervalSeconds) {
        int elapsed = data.getInt("radiationDamageSeconds") + 1;
        if (elapsed >= intervalSeconds) {
            resetRadiationDamageClock();
            return true;
        }
        data.putInt("radiationDamageSeconds", elapsed);
        return false;
    }

    void resetRadiationDamageClock() {
        data.remove("radiationDamageSeconds");
    }

    void reset() {
        data.remove("wound");
        data.remove("bleed");
        data.remove("bleedLevel");
        data.remove("bandaged");
        data.putDouble("blood", FULL_BLOOD);
        data.remove("clock");
        data.remove("cooldown");
        data.remove("reaction");
        data.remove("wash");
        setNauseaSeconds(0);
        setVomitCooldownSeconds(0);
        resetRadiationDamageClock();
        clearFracture();
        disinfect();
        clearInfection();
        clearClotting();
    }

    private void clearClotting() {
        data.remove("clottingApplied");
        data.remove("clottingLossMultiplier");
    }
}
