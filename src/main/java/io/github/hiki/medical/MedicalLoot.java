package io.github.hiki.medical;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.server.packs.repository.PackSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.predicates.LootItemCondition;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.loot.IGlobalLootModifier;
import net.neoforged.neoforge.common.loot.LootModifier;
import net.neoforged.neoforge.event.AddPackFindersEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;

final class MedicalLoot {
    private static final String PROFILE = "hiki_medical_remnant";
    private static final String PROCESSED = "hiki_medical_remnant_processed";
    private static final String LEGACY_PROFILE = "kjs_remnant_type";
    private static final String LEGACY_PROCESSED = "kjs_remnant_processed";
    static final MedicalJson.Section<Settings> SECTION =
            new MedicalJson.Section<>("loot.json", Settings.class, Settings::validate);
    private final Settings settings;
    private final DeferredHolder<MapCodec<? extends IGlobalLootModifier>, MapCodec<ChestModifier>> chestCodec;

    MedicalLoot(Path file, IEventBus modBus, IEventBus gameBus) {
        settings = SECTION.load(file);
        var modifiers = DeferredRegister.create(NeoForgeRegistries.Keys.GLOBAL_LOOT_MODIFIER_SERIALIZERS, HikiMedical.MOD_ID);
        chestCodec = modifiers.register("chest_supplies", () -> RecordCodecBuilder.mapCodec(
                instance -> ChestModifier.fields(instance).apply(instance, ChestModifier::new)));
        modifiers.register(modBus);
        modBus.addListener(this::addMissingTableFallbacks);
        gameBus.addListener(this::assignRemnant);
        gameBus.addListener(this::dropRemnantSupplies);
    }

    private void addMissingTableFallbacks(AddPackFindersEvent event) {
        if (settings.chestLootEnabled() && event.getPackType() == PackType.SERVER_DATA) {
            event.addPackFinders(ResourceLocation.fromNamespaceAndPath(HikiMedical.MOD_ID, "medical_loot_fallback"),
                    PackType.SERVER_DATA, Component.literal("Hiki Medical Loot Table Fallback"), PackSource.BUILT_IN,
                    true, Pack.Position.BOTTOM);
        }
    }

    private final class ChestModifier extends LootModifier {
        private ChestModifier(LootItemCondition[] conditions) {
            super(conditions);
        }

        private static com.mojang.datafixers.Products.P1<RecordCodecBuilder.Mu<ChestModifier>, LootItemCondition[]> fields(
                RecordCodecBuilder.Instance<ChestModifier> instance) {
            return codecStart(instance);
        }

        @Override
        protected ObjectArrayList<ItemStack> doApply(ObjectArrayList<ItemStack> loot, LootContext context) {
            if (!settings.chestLootEnabled()) {
                return loot;
            }
            var tableId = context.getQueriedLootTableId();
            var uses = tableId == null ? null : settings.tables().get(tableId.toString());
            if (uses == null) {
                return loot;
            }
            RandomSource random = context.getRandom();
            for (PoolUse use : uses) {
                Pool pool = settings.pools().get(use.pool());
                int rolls = count(random, use.min(), use.max());
                for (int i = 0; i < rolls; i++) {
                    Supply supply = pool.draw(random);
                    if (supply != null) {
                        var stack = supply.stack(random);
                        if (!stack.isEmpty()) {
                            loot.add(stack);
                        }
                    }
                }
            }
            return loot;
        }

        @Override
        public MapCodec<? extends IGlobalLootModifier> codec() {
            return chestCodec.get();
        }
    }

    private void assignRemnant(EntityJoinLevelEvent event) {
        if (!settings.remnants().enabled() || event.loadedFromDisk() || event.getLevel().isClientSide()
                || !(event.getEntity() instanceof Zombie zombie) || zombie.getType() != EntityType.ZOMBIE
                || zombie.isBaby()) {
            return;
        }
        var data = zombie.getPersistentData();
        if (data.getBoolean(PROCESSED) || data.getBoolean(LEGACY_PROCESSED)
                || data.contains(LEGACY_PROFILE) || data.contains(PROFILE)) {
            return;
        }
        data.putBoolean(PROCESSED, true);
        var random = zombie.getRandom();
        if (random.nextDouble() >= settings.remnants().rollChance()) {
            return;
        }
        var variants = settings.remnants();
        int pick = random.nextInt(variants.otherWeight() + variants.profiles().values().stream()
                .mapToInt(Variant::weight).sum()) - variants.otherWeight();
        if (pick < 0) {
            return;
        }
        for (var entry : variants.profiles().entrySet()) {
            pick -= entry.getValue().weight();
            if (pick < 0) {
                data.putString(PROFILE, entry.getKey());
                equip(zombie, entry.getValue());
                return;
            }
        }
    }

    private static void equip(Zombie zombie, Variant variant) {
        for (var entry : variant.equipment().entrySet()) {
            ItemStack stack = entry.getValue().stack(zombie.getRandom());
            if (!stack.isEmpty()) {
                EquipmentSlot slot = EquipmentSlot.valueOf(entry.getKey().toUpperCase(Locale.ROOT));
                zombie.setItemSlot(slot, stack);
                zombie.setDropChance(slot, 0);
            }
        }
    }

    private void dropRemnantSupplies(LivingDropsEvent event) {
        if (!settings.remnants().enabled() || !(event.getEntity() instanceof Zombie zombie)
                || zombie.getType() != EntityType.ZOMBIE) {
            return;
        }
        var data = zombie.getPersistentData();
        String profile = data.getString(PROFILE);
        if (profile.isEmpty()) {
            profile = data.getString(LEGACY_PROFILE);
        }
        Variant variant = settings.remnants().profiles().get(profile);
        if (variant == null) {
            return;
        }
        RandomSource random = zombie.getRandom();
        for (var drop : variant.drops()) {
            if (random.nextDouble() < drop.chance()) {
                ItemStack stack = drop.supply().stack(random);
                if (!stack.isEmpty()) {
                    var entity = new ItemEntity(zombie.level(), zombie.getX(), zombie.getY(), zombie.getZ(), stack);
                    entity.setDefaultPickUpDelay();
                    event.getDrops().add(entity);
                }
            }
        }
    }

    private record Settings(boolean chestLootEnabled, Map<String, Pool> pools, Map<String, List<PoolUse>> tables,
                            Remnants remnants) {
        private Settings validate() {
            pools.forEach((name, pool) -> {
                if (pool == null || pool.emptyWeight() < 0
                        || pool.entries() == null
                        || pool.entries().stream().anyMatch(entry -> entry == null || entry.weight() <= 0
                                || entry.supply() == null || !entry.supply().valid())
                        || pool.totalWeight() <= 0 || pool.totalWeight() > Integer.MAX_VALUE) {
                    throw new IllegalArgumentException("invalid medical loot pool " + name);
                }
            });
            tables.forEach((id, uses) -> {
                if (!validId(id) || uses == null || uses.stream().anyMatch(use -> use == null || !pools.containsKey(use.pool())
                        || use.min() < 0 || use.max() < use.min() || use.max() > 64)) {
                    throw new IllegalArgumentException("invalid medical loot table " + id);
                }
            });
            if (remnants == null || !remnants.valid()) {
                throw new IllegalArgumentException("invalid medical remnants");
            }
            return this;
        }
    }

    private record Pool(int emptyWeight, List<WeightedSupply> entries) {
        private long totalWeight() {
            return emptyWeight + entries.stream().mapToLong(WeightedSupply::weight).sum();
        }

        private Supply draw(RandomSource random) {
            int pick = random.nextInt((int) totalWeight()) - emptyWeight;
            if (pick < 0) {
                return null;
            }
            for (WeightedSupply entry : entries) {
                pick -= entry.weight();
                if (pick < 0) {
                    return entry.supply();
                }
            }
            return null;
        }
    }

    private record WeightedSupply(int weight, Supply supply) {}
    private record PoolUse(String pool, int min, int max) {}

    private record Remnants(boolean enabled, double rollChance, int otherWeight, Map<String, Variant> profiles) {
        private boolean valid() {
            return rollChance >= 0 && rollChance <= 1 && otherWeight >= 0 && profiles != null
                    && profiles.values().stream().allMatch(variant -> variant != null && variant.valid())
                    && otherWeight + profiles.values().stream().mapToLong(Variant::weight).sum() > 0
                    && otherWeight + profiles.values().stream().mapToLong(Variant::weight).sum() <= Integer.MAX_VALUE;
        }
    }

    private record Variant(int weight, Map<String, Supply> equipment, List<Drop> drops) {
        private boolean valid() {
            return weight >= 0 && equipment != null && drops != null && equipment.entrySet().stream().allMatch(entry ->
                    EquipmentSlot.byName(entry.getKey()) != null && entry.getValue() != null && entry.getValue().valid())
                    && drops.stream().allMatch(drop -> drop != null && drop.chance() >= 0 && drop.chance() <= 1
                                    && drop.supply() != null && drop.supply().valid());
        }
    }

    private record Drop(double chance, Supply supply) {}

    private record Supply(String item, String consumable, int min, int max) {
        private boolean valid() {
            return ((item == null && validId(consumable)) || (consumable == null && validId(item)))
                    && min >= 1 && max >= min && max <= 64;
        }

        private ItemStack stack(RandomSource random) {
            ItemStack stack = consumable == null
                    ? BuiltInRegistries.ITEM.getOptional(ResourceLocation.parse(item)).map(ItemStack::new).orElse(ItemStack.EMPTY)
                    : MedicalItems.animated(consumable);
            if (!stack.isEmpty()) {
                stack.setCount(Math.min(stack.getMaxStackSize(), count(random, min, max)));
            }
            return stack;
        }
    }

    private static int count(RandomSource random, int min, int max) {
        return min == max ? min : random.nextIntBetweenInclusive(min, max);
    }

    private static boolean validId(String id) {
        return id != null && id.contains(":") && ResourceLocation.tryParse(id) != null;
    }
}
