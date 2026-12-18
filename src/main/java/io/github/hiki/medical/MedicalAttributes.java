package io.github.hiki.medical;

import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlotGroup;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.RangedAttribute;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.ItemAttributeModifierEvent;
import net.neoforged.neoforge.event.entity.EntityAttributeModificationEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

final class MedicalAttributes {
    private static final DeferredRegister<Attribute> ATTRIBUTES =
            DeferredRegister.create(Registries.ATTRIBUTE, HikiMedical.MOD_ID);
    static final DeferredHolder<Attribute, Attribute> WOUND_RESISTANCE = register("wound_resistance");
    static final DeferredHolder<Attribute, Attribute> BLEED_RESISTANCE = register("bleed_resistance");
    static final DeferredHolder<Attribute, Attribute> WOUND_PENETRATION = register("wound_penetration");
    static final DeferredHolder<Attribute, Attribute> BLEED_PENETRATION = register("bleed_penetration");
    static final DeferredHolder<Attribute, Attribute> RAD_RESISTANCE = register("rad_resistance");
    private static final List<DeferredHolder<Attribute, Attribute>> ALL =
            List.of(WOUND_RESISTANCE, BLEED_RESISTANCE, WOUND_PENETRATION, BLEED_PENETRATION, RAD_RESISTANCE);
    static final MedicalJson.Section<Settings> SECTION =
            new MedicalJson.Section<>("attributes.json", Settings.class, Settings::validate);
    private final Settings settings;

    MedicalAttributes(Path file, IEventBus modBus, IEventBus gameBus) {
        settings = SECTION.load(file);
        ATTRIBUTES.register(modBus);
        modBus.addListener(MedicalAttributes::attachAttributes);
        gameBus.addListener(this::applyGear);
        gameBus.addListener(this::applyMobStats);
    }

    private static DeferredHolder<Attribute, Attribute> register(String name) {
        return ATTRIBUTES.register(name,
                () -> new RangedAttribute("attribute.name.hiki_medical." + name, 0, 0, 100).setSyncable(true));
    }

    private static void attachAttributes(EntityAttributeModificationEvent event) {
        for (var entityType : event.getTypes()) {
            ALL.forEach(attribute -> event.add(entityType, attribute));
        }
    }

    private void applyGear(ItemAttributeModifierEvent event) {
        var stack = event.getItemStack();
        if (stack.isEmpty()) {
            return;
        }
        String itemId = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        for (int i = 0; i < settings.gear().size(); i++) {
            var rule = settings.gear().get(i);
            var selector = rule.selector();
            boolean matches = selector.startsWith("#")
                    ? stack.is(TagKey.create(Registries.ITEM, ResourceLocation.parse(selector.substring(1))))
                    : itemId.equals(selector);
            if (matches) {
                var slot = EquipmentSlotGroup.valueOf(rule.slot().toUpperCase(Locale.ROOT));
                String source = "configured_gear/" + i;
                rule.stats().forEach((attribute, amount) -> event.addModifier(attribute, modifier(source, attribute, amount), slot));
            }
        }
    }

    private void applyMobStats(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide() || !(event.getEntity() instanceof LivingEntity entity)) {
            return;
        }
        var entityType = entity.getType();
        String entityId = BuiltInRegistries.ENTITY_TYPE.getKey(entityType).toString();
        for (var entry : settings.entities().entrySet()) {
            String selector = entry.getKey();
            boolean matches = selector.startsWith("#")
                    ? entityType.is(TagKey.create(Registries.ENTITY_TYPE, ResourceLocation.parse(selector.substring(1))))
                    : entityId.equals(selector);
            if (matches) {
                String source = "configured_entity/" + selector.replace(':', '/').replace("#", "tag/");
                entry.getValue().forEach((attribute, amount) -> {
                    var instance = entity.getAttribute(attribute);
                    if (instance != null) {
                        instance.addOrUpdateTransientModifier(modifier(source, attribute, amount));
                    }
                });
            }
        }
    }

    private static AttributeModifier modifier(String source, DeferredHolder<Attribute, Attribute> attribute, double amount) {
        return new AttributeModifier(ResourceLocation.fromNamespaceAndPath(
                HikiMedical.MOD_ID, source + "/" + attribute.getId().getPath()), amount, AttributeModifier.Operation.ADD_VALUE);
    }

    static double chance(double base, LivingEntity target, Entity attacker,
                         Holder<Attribute> resistance, Holder<Attribute> penetration) {
        double bypass = attacker instanceof LivingEntity living ? living.getAttributeValue(penetration) : 0;
        return chance(base, target.getAttributeValue(resistance), bypass);
    }

    static double chance(double base, double resistance, double penetration) {
        return Math.clamp(base - Math.max(0, resistance - penetration) / 100, 0, 1);
    }

    private record Settings(List<GearRule> gear, Map<String, Stats> entities) {
        private Settings validate() {
            for (var rule : gear) {
                if (rule == null || !validSelector(rule.selector()) || rule.slot() == null
                        || !Set.of("head", "chest", "legs", "feet", "mainhand", "offhand", "body").contains(rule.slot())
                        || rule.stats() == null || !rule.stats().valid()) {
                    throw new IllegalArgumentException("invalid gear attribute rule");
                }
            }
            entities.forEach((selector, stats) -> {
                if (!validSelector(selector) || stats == null || !stats.valid()) {
                    throw new IllegalArgumentException("invalid entity attribute rule " + selector);
                }
            });
            return this;
        }
    }

    private record GearRule(String selector, String slot, Stats stats) {}

    private record Stats(double woundResistance, double bleedResistance, double woundPenetration,
                         double bleedPenetration, double radResistance) {
        private boolean valid() {
            return validPoints(woundResistance) && validPoints(bleedResistance)
                    && validPoints(woundPenetration) && validPoints(bleedPenetration) && validPoints(radResistance);
        }

        private void forEach(java.util.function.BiConsumer<DeferredHolder<Attribute, Attribute>, Double> consumer) {
            if (woundResistance > 0) consumer.accept(WOUND_RESISTANCE, woundResistance);
            if (bleedResistance > 0) consumer.accept(BLEED_RESISTANCE, bleedResistance);
            if (woundPenetration > 0) consumer.accept(WOUND_PENETRATION, woundPenetration);
            if (bleedPenetration > 0) consumer.accept(BLEED_PENETRATION, bleedPenetration);
            if (radResistance > 0) consumer.accept(RAD_RESISTANCE, radResistance);
        }
    }

    private static boolean validSelector(String selector) {
        return selector != null && selector.contains(":")
                && ResourceLocation.tryParse(selector.startsWith("#") ? selector.substring(1) : selector) != null;
    }

    private static boolean validPoints(double value) {
        return value >= 0 && value <= 100;
    }
}
