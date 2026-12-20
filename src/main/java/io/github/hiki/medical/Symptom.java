package io.github.hiki.medical;

import com.google.gson.annotations.SerializedName;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.EnumMap;

enum Symptom {
    @SerializedName("fever") FEVER("fever", 0xC25136),
    @SerializedName("chills") CHILLS("chills", 0x739FE3),
    @SerializedName("rapid_heartbeat") RAPID_HEARTBEAT("rapid_heartbeat", 0xC94756),
    @SerializedName("presyncope") PRESYNCOPE("presyncope", 0x585368),
    @SerializedName("organ_failure") ORGAN_FAILURE("organ_failure", 0x962E43),
    @SerializedName("auditory_hallucinations") AUDITORY_HALLUCINATIONS("auditory_hallucinations", 0x966AC6),
    @SerializedName("agonizing_pain") AGONIZING_PAIN("agonizing_pain", 0xEB6332),
    @SerializedName("nausea") NAUSEA("nausea", 0x84974B);

    private static final DeferredRegister<MobEffect> EFFECTS =
            DeferredRegister.create(Registries.MOB_EFFECT, HikiMedical.MOD_ID);
    private static final DeferredRegister<SoundEvent> SOUNDS =
            DeferredRegister.create(Registries.SOUND_EVENT, HikiMedical.MOD_ID);
    static final DeferredHolder<SoundEvent, SoundEvent> HEARTBEAT = SOUNDS.register("heartbeat", Symptom::sound);
    static final DeferredHolder<SoundEvent, SoundEvent> VOMIT_SOUND = SOUNDS.register("vomit", Symptom::sound);
    private static final EnumMap<Symptom, DeferredHolder<MobEffect, MobEffect>> HOLDERS =
            new EnumMap<>(Symptom.class);
    static final DeferredHolder<MobEffect, MobEffect> ANTIEMETIC_ACTION =
            EFFECTS.register("antiemetic_action", () -> new Marker(MobEffectCategory.BENEFICIAL, 0x8BB18B));

    static {
        for (Symptom symptom : values()) {
            HOLDERS.put(symptom, EFFECTS.register(symptom.id,
                    () -> new Marker(MobEffectCategory.HARMFUL, symptom.color)));
        }
    }

    private final String id;
    private final int color;

    Symptom(String id, int color) {
        this.id = id;
        this.color = color;
    }

    Holder<MobEffect> effect() {
        return HOLDERS.get(this);
    }

    static boolean isMarker(String id) {
        for (Symptom symptom : values()) {
            if (id.equals(HikiMedical.MOD_ID + ":" + symptom.id)) {
                return true;
            }
        }
        return false;
    }

    static void register(IEventBus modBus) {
        EFFECTS.register(modBus);
        SOUNDS.register(modBus);
    }

    private static SoundEvent sound(ResourceLocation id) {
        return SoundEvent.createVariableRangeEvent(id);
    }

    private static final class Marker extends MobEffect {
        Marker(MobEffectCategory category, int color) {
            super(category, color);
        }
    }
}
