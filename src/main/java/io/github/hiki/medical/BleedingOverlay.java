package io.github.hiki.medical;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraft.world.effect.MobEffectInstance;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;

final class BleedingOverlay {
    private static final ResourceLocation LAYER = ResourceLocation.fromNamespaceAndPath(
            HikiMedical.MOD_ID, "bleeding_overlay");
    private static final ResourceLocation BLOOD_TEXTURE = ResourceLocation.fromNamespaceAndPath(
            HikiMedical.MOD_ID, "textures/gui/bleeding_overlay.png");
    private static final ResourceLocation PLACEHOLDER = ResourceLocation.withDefaultNamespace(
            "textures/misc/vignette.png");
    private static boolean hasCustomTexture;

    private BleedingOverlay() {}

    static void register(IEventBus modBus) {
        modBus.addListener(BleedingOverlay::registerLayers);
        modBus.addListener(BleedingOverlay::registerReloadListeners);
    }

    private static void registerLayers(RegisterGuiLayersEvent event) {
        event.registerAbove(VanillaGuiLayers.CAMERA_OVERLAYS, LAYER, BleedingOverlay::render);
    }

    private static void registerReloadListeners(RegisterClientReloadListenersEvent event) {
        ResourceManagerReloadListener findTexture = resources ->
                hasCustomTexture = resources.getResource(BLOOD_TEXTURE).isPresent();
        event.registerReloadListener(findTexture);
    }

    private static void render(GuiGraphics graphics, DeltaTracker deltaTracker) {
        var minecraft = Minecraft.getInstance();
        var player = minecraft.player;
        if (player == null || !player.isAlive() || minecraft.options.hideGui) {
            return;
        }
        MobEffectInstance bleeding = player.getEffect(HikiMedical.BLEEDING);
        if (bleeding == null) {
            return;
        }
        float intensity = 0.35F + 0.20F * Math.clamp(bleeding.getAmplifier(), 0, 2);

        graphics.flush();
        RenderSystem.enableBlend();
        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        try {
            if (hasCustomTexture) {
                RenderSystem.defaultBlendFunc();
                graphics.setColor(1.0F, 1.0F, 1.0F, intensity);
            } else {
                RenderSystem.blendFuncSeparate(GlStateManager.SourceFactor.ZERO,
                        GlStateManager.DestFactor.ONE_MINUS_SRC_COLOR,
                        GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ZERO);
                graphics.setColor(0.0F, intensity * 0.85F, intensity, 1.0F);
            }
            graphics.blit(hasCustomTexture ? BLOOD_TEXTURE : PLACEHOLDER,
                    0, 0, graphics.guiWidth(), graphics.guiHeight(), 0.0F, 0.0F, 1, 1, 1, 1);
        } finally {
            graphics.setColor(1.0F, 1.0F, 1.0F, 1.0F);
            RenderSystem.depthMask(true);
            RenderSystem.enableDepthTest();
            RenderSystem.defaultBlendFunc();
            RenderSystem.disableBlend();
        }
    }
}
