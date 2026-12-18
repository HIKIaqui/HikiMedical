package io.github.hiki.medical;

import com.dizzafizza.createbigpharma.pharma.DoseForm;
import com.dizzafizza.createbigpharma.pharma.PharmacologyEngine;
import me.xjqsh.lrtactical.api.event.ConsumableUseEvent;
import me.xjqsh.lrtactical.api.item.IConsumable;
import me.xjqsh.lrtactical.init.ModItems;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.AddReloadListenerEvent;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

final class MedicalItems {
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(HikiMedical.MOD_ID);
    private static final ResourceLocation LEGACY_SYRINGE = legacy("hm_syringe");
    private static final ResourceLocation LEGACY_EMPTY_BAG = legacy("hm_empty_blood_bag");
    private static final ResourceLocation LEGACY_BAG_Y = legacy("hm_blood_bag_y");
    private static final ResourceLocation LEGACY_BAG_Z = legacy("hm_blood_bag_z");
    private static final DeferredItem<Item> SYRINGE =
            ITEMS.registerSimpleItem("syringe", new Item.Properties().stacksTo(1));
    private static final DeferredItem<Item> EMPTY_BAG = ITEMS.registerSimpleItem("empty_blood_bag");
    private final InjurySystem injuries;
    private final TreatmentConfig config;

    MedicalItems(InjurySystem injuries, TreatmentConfig config) {
        this.injuries = injuries;
        this.config = config;
    }

    static void register(IEventBus modBus) {
        ITEMS.register(modBus);
        modBus.addListener(MedicalItems::addCreativeItems);
    }

    private static void addCreativeItems(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey().equals(ModItems.CONSUMABLE_TAB.getKey())) {
            event.accept(SYRINGE.get());
            event.accept(EMPTY_BAG.get());
        }
    }

    void onServerReload(AddReloadListenerEvent event) {
        if (config.blockedRecipeOutputs().isEmpty()) {
            return;
        }
        var manager = event.getServerResources().getRecipeManager();
        var registries = event.getRegistryAccess();
        ResourceManagerReloadListener filterRecipes = ignored -> {
            var existing = manager.getRecipes();
            var remaining = existing.stream().filter(recipe -> {
                ItemStack output = recipe.value().getResultItem(registries);
                return output.isEmpty()
                        || !config.blockedRecipeOutputs().contains(BuiltInRegistries.ITEM.getKey(output.getItem()).toString());
            }).toList();
            if (remaining.size() != existing.size()) {
                manager.replaceRecipes(remaining);
            }
        };
        event.addListener(filterRecipes);
    }

    void onStart(LivingEntityUseItemEvent.Start event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !InjurySystem.eligible(player)) {
            return;
        }
        ItemStack stack = event.getItem();
        IConsumable consumable = IConsumable.of(stack);
        if (consumable == null) {
            return;
        }
        String id = consumable.getId(stack).toString();
        if (id.equals(config.splintId()) && !InjuryState.of(player).canSplint()) {
            event.setCanceled(true);
            return;
        }
        if (id.equals(config.bandageId()) && !InjuryState.of(player).canBandage()) {
            event.setCanceled(true);
            return;
        }
        if (config.antisepticRequiresDirt() && id.equals(config.antisepticId())) {
            InjuryState state = InjuryState.of(player);
            if (!state.dirty() && state.contaminationTicks() == 0) {
                event.setCanceled(true);
            }
        }
    }

    void onUseTick(LivingEntityUseItemEvent.Tick event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !InjurySystem.eligible(player)) {
            return;
        }
        ItemStack stack = event.getItem();
        IConsumable consumable = IConsumable.of(stack);
        if (consumable != null && config.splintId().equals(consumable.getId(stack).toString())
                && !InjuryState.of(player).canSplint()) {
            event.setCanceled(true);
            player.stopUsingItem();
        }
    }

    void onFinished(ConsumableUseEvent event) {
        if (!(event.getUser() instanceof ServerPlayer player) || !InjurySystem.eligible(player)) {
            return;
        }
        String id = event.getConsumableId().toString();
        if (id.equals(config.splintId())) {
            injuries.applySplint(player);
        } else if (id.equals(config.bandageId())) {
            InjuryState state = InjuryState.of(player);
            if (state.canBandage()) {
                state.bandage(config);
                injuries.sync(player, state);
            }
        } else if (id.equals(config.antisepticId())) {
            InjuryState state = InjuryState.of(player);
            state.disinfect();
            injuries.sync(player, state);
        } else if (id.equals(config.bloodBagYId()) || id.equals(config.bloodBagZId())) {
            InjuryState state = InjuryState.of(player);
            state.receiveBlood(state.bloodType(player), id.equals(config.bloodBagYId()) ? "Y" : "Z", config);
            injuries.sync(player, state);
        } else {
            TreatmentConfig.Dose dose = config.dose(id);
            if (dose != null) {
                PharmacologyEngine.ingest(player, ResourceLocation.parse(dose.compound()), dose.amount(),
                        DoseForm.PILL, dose.purity(), dose.release());
            }
        }
    }

    void onRightClick(PlayerInteractEvent.RightClickItem event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !InjurySystem.eligible(player)
                || event.getHand() != InteractionHand.MAIN_HAND) {
            return;
        }
        ItemStack held = event.getItemStack();
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(held.getItem());
        if (held.is(SYRINGE.get()) || LEGACY_SYRINGE.equals(id)) {
            if (player.isCrouching() && collectBlood(player)) {
                finishInteraction(event);
            }
        } else if (LEGACY_BAG_Y.equals(id) || LEGACY_BAG_Z.equals(id)) {
            String bag = LEGACY_BAG_Y.equals(id) ? config.bloodBagYId() : config.bloodBagZId();
            ItemStack replacement = animated(bag);
            if (!replacement.isEmpty()) {
                held.shrink(1);
                give(player, replacement);
                finishInteraction(event);
            }
        }
    }

    private boolean collectBlood(ServerPlayer player) {
        InjuryState state = InjuryState.of(player);
        if (!state.actionReady() || state.blood() <= config.bagBlood()) {
            return false;
        }
        ItemStack emptyBag = findEmptyBag(player.getInventory());
        if (emptyBag.isEmpty()) {
            return false;
        }
        ItemStack filled = animated(state.bloodType(player).equals("Y") ? config.bloodBagYId() : config.bloodBagZId());
        if (filled.isEmpty()) {
            return false;
        }
        emptyBag.shrink(1);
        give(player, filled);
        state.addBlood(-config.bagBlood());
        state.startCooldown(config);
        injuries.sync(player, state);
        player.displayClientMessage(Component.translatable("message.hiki_medical.blood_collected", state.bloodType(player)), true);
        return true;
    }

    private static ItemStack findEmptyBag(Inventory inventory) {
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            ItemStack stack = inventory.getItem(slot);
            if (stack.is(EMPTY_BAG.get()) || LEGACY_EMPTY_BAG.equals(BuiltInRegistries.ITEM.getKey(stack.getItem()))) {
                return stack;
            }
        }
        return ItemStack.EMPTY;
    }

    void giveKit(ServerPlayer player) {
        give(player, new ItemStack(SYRINGE.get()));
        give(player, new ItemStack(EMPTY_BAG.get(), 4));
        give(player, animated(config.bandageId()));
        give(player, animated(config.splintId()));
        give(player, animated(config.antisepticId()));
        give(player, animated(config.bloodBagYId()));
        give(player, animated(config.bloodBagZId()));
        config.doseIds().forEach(id -> give(player, animated(id)));
    }

    static ItemStack animated(String id) {
        ItemStack stack = new ItemStack(ModItems.CONSUMABLE.get());
        IConsumable consumable = IConsumable.of(stack);
        consumable.setId(stack, ResourceLocation.parse(id));
        return consumable.getConsumableIndex(stack).isPresent() ? stack : ItemStack.EMPTY;
    }

    private static void give(ServerPlayer player, ItemStack stack) {
        if (!stack.isEmpty()) {
            player.getInventory().add(stack);
            if (!stack.isEmpty()) {
                player.drop(stack, false);
            }
        }
    }

    private static void finishInteraction(PlayerInteractEvent.RightClickItem event) {
        event.setCancellationResult(InteractionResult.CONSUME);
        event.setCanceled(true);
    }

    private static ResourceLocation legacy(String path) {
        return ResourceLocation.fromNamespaceAndPath("kubejs", path);
    }
}
