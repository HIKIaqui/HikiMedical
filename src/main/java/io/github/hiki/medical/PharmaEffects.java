package io.github.hiki.medical;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

final class PharmaEffects {
    private final PharmaConfig config;
    private final DeferredRegister<MobEffect> effects =
            DeferredRegister.create(Registries.MOB_EFFECT, HikiMedical.MOD_ID);
    private final DeferredHolder<MobEffect, MobEffect> lethargy =
            effects.register("lethargy", () -> new SideEffect(0x7278A3));
    private final DeferredHolder<MobEffect, MobEffect> asthenia =
            effects.register("asthenia", () -> new SideEffect(0xA89879));
    private final DeferredHolder<MobEffect, MobEffect> tremors =
            effects.register("tremors", () -> new SideEffect(0xB99A61));

    PharmaEffects(PharmaConfig config, IEventBus modBus) {
        this.config = config;
        effects.register("recovery", () -> new Recovery(config));
        effects.register("impaired_clotting", () -> new SideEffect(0xB43145));
        effects.register(modBus);
        modBus.addListener(this::addAttributeModifiers);
    }

    private void addAttributeModifiers(FMLCommonSetupEvent event) {
        event.enqueueWork(() -> {
            addIfPresent(lethargy.get(), "parcool:stamina_recovery", "lethargy_stamina_recovery",
                    config.lethargyStaminaRecoveryPerLevel(), Operation.ADD_MULTIPLIED_TOTAL);
            addIfPresent(asthenia.get(), "parcool:max_stamina", "asthenia_max_stamina",
                    config.astheniaMaxStaminaPerLevel(), Operation.ADD_VALUE);
            addIfPresent(tremors.get(), "tacz_attributes:horizontal_recoil", "tremors_horizontal_recoil",
                    config.tremorsHorizontalRecoilPerLevel(), Operation.ADD_MULTIPLIED_TOTAL);
            addIfPresent(tremors.get(), "tacz_attributes:vertical_recoil", "tremors_vertical_recoil",
                    config.tremorsVerticalRecoilPerLevel(), Operation.ADD_MULTIPLIED_TOTAL);
            addIfPresent(tremors.get(), "tacz_attributes:hip_fire_accuracy", "tremors_hip_fire_accuracy",
                    config.tremorsHipFireAccuracyPerLevel(), Operation.ADD_MULTIPLIED_TOTAL);
        });
    }

    private static void addIfPresent(MobEffect effect, String attribute, String name, double amount,
                                     Operation operation) {
        BuiltInRegistries.ATTRIBUTE.getHolder(ResourceLocation.parse(attribute)).ifPresent(holder ->
                effect.addAttributeModifier(holder, ResourceLocation.fromNamespaceAndPath(HikiMedical.MOD_ID, name),
                        amount, operation));
    }

    private static final class SideEffect extends MobEffect {
        private SideEffect(int color) {
            super(MobEffectCategory.HARMFUL, color);
        }
    }

    private static final class Recovery extends MobEffect {
        private static final String LAST_TICK = "hiki_recovery_last_tick";
        private static final String ELAPSED = "hiki_recovery_elapsed";
        private final PharmaConfig config;

        private Recovery(PharmaConfig config) {
            super(MobEffectCategory.BENEFICIAL, 0xCD5CAB);
            this.config = config;
        }

        @Override
        public boolean shouldApplyEffectTickThisTick(int duration, int amplifier) {
            return true;
        }

        @Override
        public boolean applyEffectTick(LivingEntity entity, int amplifier) {
            if (entity.level().isClientSide() || !entity.isAlive()) {
                return true;
            }
            var data = entity.getPersistentData();
            int now = entity.tickCount;
            int last = data.getInt(LAST_TICK);
            if (data.contains(LAST_TICK) && last == now) {
                return true;
            }
            int elapsed = last == now - 1 ? data.getInt(ELAPSED) + 1 : 1;
            data.putInt(LAST_TICK, now);
            if (elapsed >= config.recoveryIntervalTicks(amplifier)) {
                data.putInt(ELAPSED, 0);
                if (entity.getHealth() < entity.getMaxHealth()) {
                    entity.heal(config.recoveryHealAmount());
                }
            } else {
                data.putInt(ELAPSED, elapsed);
            }
            return true;
        }
    }
}
