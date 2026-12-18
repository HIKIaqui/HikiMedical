package io.github.hiki.medical;

import com.dizzafizza.createbigpharma.pharma.PharmacologyEngine;
import me.xjqsh.lrtactical.api.item.IConsumable;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.effect.MobEffect;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

final class MedicalTooltips {
    private final InjuryConfig injuries;
    private final TreatmentConfig treatments;

    private final FractureConfig fractures;

    private MedicalTooltips(InjuryConfig injuries, TreatmentConfig treatments, FractureConfig fractures) {
        this.injuries = injuries;
        this.treatments = treatments;
        this.fractures = fractures;
    }

    static void register(InjuryConfig injuries, TreatmentConfig treatments, FractureConfig fractures,
                         IEventBus bus) {
        var tooltips = new MedicalTooltips(injuries, treatments, fractures);
        bus.addListener(tooltips::addTooltip);
    }

    private void addTooltip(ItemTooltipEvent event) {
        var stack = event.getItemStack();
        var consumable = IConsumable.of(stack);
        if (consumable == null) {
            return;
        }
        String id = consumable.getId(stack).toString();
        boolean bandage = id.equals(treatments.bandageId());
        boolean antiseptic = id.equals(treatments.antisepticId());
        boolean splint = id.equals(treatments.splintId());
        boolean bagY = id.equals(treatments.bloodBagYId());
        boolean bagZ = id.equals(treatments.bloodBagZId());
        var dose = treatments.dose(id);
        if (!bandage && !antiseptic && !splint && !bagY && !bagZ && dose == null) {
            return;
        }
        boolean details = Screen.hasShiftDown();
        List<Component> lines = event.getToolTip();
        lines.add(Component.empty());
        lines.add(text(dose == null ? "category.treatment" : "category.medicine", ChatFormatting.GOLD));
        if (bandage) {
            lines.add(text("bandage", ChatFormatting.GREEN));
            if (details) {
                lines.add(text("bandage.wound", ChatFormatting.GRAY, number((1 - treatments.bandageHealingFactor()) * 100)));
                lines.add(text("bandage.bleed", ChatFormatting.GRAY, number((1 - treatments.bandageBleedTimeFactor()) * 100)));
                lines.add(text("bandage.loss", ChatFormatting.GRAY, number(injuries.bandagedBleedDivisor())));
                lines.add(text("bandage.protection", ChatFormatting.GRAY));
            }
        } else if (splint) {
            lines.add(text("splint.duration", ChatFormatting.GREEN, number(fractures.splintRecoveryFactor() * 100)));
            lines.add(text("splint.sprint", ChatFormatting.GRAY));
        } else if (antiseptic) {
            lines.add(text("disinfect.both", ChatFormatting.GREEN));
            lines.add(text("disinfect.infection", ChatFormatting.DARK_GRAY));
        } else if (bagY || bagZ) {
            lines.add(text("blood", ChatFormatting.RED, number(treatments.bagBlood()), bagY ? "Y" : "Z"));
            lines.add(text("blood.warning", ChatFormatting.DARK_RED));
        } else {
            addDoseTooltip(event, dose, details);
        }
        if (!details && (bandage || dose != null)) {
            lines.add(text("shift", ChatFormatting.DARK_GRAY));
        }
        lines.add(text("completion", ChatFormatting.DARK_GRAY));
    }

    private static void addDoseTooltip(ItemTooltipEvent event, TreatmentConfig.Dose dose, boolean details) {
        var id = ResourceLocation.parse(dose.compound());
        var player = event.getEntity();
        var compound = player == null ? null : PharmacologyEngine.compoundRegistry(player).get(id);
        var lines = event.getToolTip();
        lines.add(text("dose", ChatFormatting.LIGHT_PURPLE, number(dose.amount()),
                compound == null ? id.getPath() : compound.displayName()));
        if (!details) {
            return;
        }
        lines.add(text("form", ChatFormatting.GRAY, Component.translatable("hiki_medical.tooltip.form.pill")));
        if (compound != null) {
            compound.effects().forEach(spec -> addEffect(lines, "compound.effect", spec.effect().value(), spec.amplifier()));
            compound.sideEffects().forEach(spec -> addEffect(lines, "compound.side", spec.effect().value(), spec.amplifier()));
            compound.crashEffects().forEach(spec -> addEffect(lines, "compound.crash", spec.effect().value(), spec.amplifier()));
        }
        lines.add(text("compound.metabolism", ChatFormatting.DARK_GRAY));
    }

    private static void addEffect(List<Component> lines, String key, MobEffect effect, int amplifier) {
        lines.add(text(key, ChatFormatting.GRAY, Component.translatable(effect.getDescriptionId()), amplifier + 1));
    }

    private static String number(double value) {
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
    }

    private static Component text(String key, ChatFormatting color, Object... arguments) {
        return Component.translatable("hiki_medical.tooltip." + key, arguments).withStyle(color);
    }
}
