package io.github.hiki.medical;

import com.mojang.logging.LogUtils;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.living.EffectParticleModificationEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import org.slf4j.Logger;

@Mod(HikiMedical.MOD_ID)
public final class HikiMedical {
    static final String MOD_ID = "hiki_medical";
    static final Logger LOGGER = LogUtils.getLogger();

    private static final DeferredRegister<MobEffect> EFFECTS =
            DeferredRegister.create(Registries.MOB_EFFECT, MOD_ID);
    static final DeferredHolder<MobEffect, MobEffect> OPEN_WOUND =
            EFFECTS.register("open_wound", InjuryEffect::new);
    static final DeferredHolder<MobEffect, MobEffect> BLEEDING =
            EFFECTS.register("bleeding", InjuryEffect::new);
    static final DeferredHolder<MobEffect, MobEffect> BANDAGED =
            EFFECTS.register("bandaged_wound", InjuryEffect::new);
    static final DeferredHolder<MobEffect, MobEffect> FRACTURE =
            EFFECTS.register("fracture", InjuryEffect::new);
    static final DeferredHolder<MobEffect, MobEffect> IMMOBILIZED_FRACTURE =
            EFFECTS.register("immobilized_fracture", InjuryEffect::new);
    static final DeferredHolder<MobEffect, MobEffect> DIRTY =
            EFFECTS.register("dirty", InjuryEffect::new);
    static final DeferredHolder<MobEffect, MobEffect> DIRTY_WOUND =
            EFFECTS.register("dirty_wound", InjuryEffect::new);
    static final DeferredHolder<MobEffect, MobEffect> TRANSFUSION_REACTION =
            EFFECTS.register("transfusion_reaction", InjuryEffect::new);
    static final DeferredHolder<MobEffect, MobEffect> INFECTION =
            EFFECTS.register("infection", InjuryEffect::new);
    static final DeferredHolder<MobEffect, MobEffect> SEVERE_INFECTION =
            EFFECTS.register("severe_infection", InjuryEffect::new);
    static final DeferredHolder<MobEffect, MobEffect> ANEMIA =
            EFFECTS.register("anemia", InjuryEffect::new);
    static final DeferredHolder<MobEffect, MobEffect> SEVERE_ANEMIA =
            EFFECTS.register("severe_anemia", InjuryEffect::new);
    static final DeferredHolder<MobEffect, MobEffect> RADIATION_SICKNESS =
            EFFECTS.register("radiation_sickness", InjuryEffect::new);
    static final DeferredHolder<MobEffect, MobEffect> CRITICAL_RADIATION_SICKNESS =
            EFFECTS.register("critical_radiation_sickness", InjuryEffect::new);

    public HikiMedical(IEventBus modBus, ModContainer container) {
        EFFECTS.register(modBus);
        Symptom.register(modBus);
        Vomiting.register(modBus);
        MedicalItems.register(modBus);
        modBus.addListener(SilentHealthClamp::register);
        var configDirectory = FMLPaths.CONFIGDIR.get().resolve(MOD_ID);
        var injuries = InjuryConfig.load(configDirectory.resolve("injuries.json"));
        var fractures = FractureConfig.SECTION.load(configDirectory.resolve("fractures.json"));
        var treatments = TreatmentConfig.load(configDirectory.resolve("treatments.json"));
        var infection = InfectionConfig.load(configDirectory.resolve("infection.json"));
        var medical = new InjurySystem(injuries, treatments, new InfectionSystem(infection), fractures);
        var symptoms = new SymptomSystem(SymptomConfig.load(configDirectory.resolve("symptoms.json")), infection, medical);
        var radiation = new RadiationSystem(RadiationConfig.SECTION.load(configDirectory.resolve("radiation.json")));
        var worldRules = MedicalWorldRules.load(configDirectory.resolve("world.json"));
        new PharmaEffects(PharmaConfig.load(configDirectory.resolve("pharma.json")), modBus);
        var gameBus = NeoForge.EVENT_BUS;
        if (FMLEnvironment.dist == Dist.CLIENT) {
            BleedingOverlay.register(modBus);
            var presentation = SymptomPresentation.register(modBus, gameBus,
                    MedicalClientOptions.SECTION.load(configDirectory.resolve("client.json")));
            MedicalConfigScreen.register(container, configDirectory, presentation::setOptions);
            MedicalTooltips.register(injuries, treatments, fractures, gameBus);
            if (worldRules.disableFoodRegenerationByDefault()) {
                MedicalWorldCreation.register(gameBus);
            }
        }
        var items = new MedicalItems(medical, treatments);
        new MedicalAttributes(configDirectory.resolve("attributes.json"), modBus, gameBus);
        gameBus.addListener(worldRules::applyToNewWorld);
        gameBus.addListener(EventPriority.LOWEST, HikiMedical::hideMedicalParticles);
        gameBus.addListener(medical::afterDamage);
        gameBus.addListener(EventPriority.LOWEST, medical::onBlockBreak);
        gameBus.addListener(medical::onPlayerTick);
        gameBus.addListener(EventPriority.LOW, radiation::onPlayerTick);
        gameBus.addListener(EventPriority.LOWEST, symptoms::onPlayerTick);
        gameBus.addListener(symptoms::onSleep);
        gameBus.addListener(medical::onLogin);
        gameBus.addListener(medical::onClone);
        gameBus.addListener(medical::onRespawn);
        gameBus.addListener(items::onStart);
        gameBus.addListener(items::onUseTick);
        gameBus.addListener(items::onRightClick);
        gameBus.addListener(items::onFinished);
        gameBus.addListener(items::onServerReload);
        gameBus.addListener((RegisterCommandsEvent event) -> medical.registerCommands(event, items, radiation));
    }

    private static void hideMedicalParticles(EffectParticleModificationEvent event) {
        var key = event.getEffect().getEffect().unwrapKey().orElse(null);
        if (key != null && MOD_ID.equals(key.location().getNamespace())) {
            event.setVisible(false);
        }
    }

    private static final class InjuryEffect extends MobEffect {
        private InjuryEffect() {
            super(MobEffectCategory.HARMFUL, 0xA84336);
        }
    }
}
