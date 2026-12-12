package io.github.hiki.medical;

import com.mojang.logging.LogUtils;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.common.NeoForge;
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

    public HikiMedical(IEventBus modBus) {
        EFFECTS.register(modBus);
        modBus.addListener(SilentHealthClamp::register);
        if (FMLEnvironment.dist == Dist.CLIENT) {
            BleedingOverlay.register(modBus);
        }
        var injuries = InjuryConfig.load(FMLPaths.CONFIGDIR.get().resolve(MOD_ID).resolve("injuries.json"));
        var medical = new InjurySystem(injuries);
        var gameBus = NeoForge.EVENT_BUS;
        gameBus.addListener(medical::afterDamage);
        gameBus.addListener(medical::onPlayerTick);
        gameBus.addListener(medical::onLogin);
        gameBus.addListener(medical::onClone);
        gameBus.addListener(medical::onRespawn);
        gameBus.addListener(medical::registerCommands);
    }

    private static final class InjuryEffect extends MobEffect {
        private InjuryEffect() {
            super(MobEffectCategory.HARMFUL, 0xA84336);
        }
    }
}
