package io.github.hiki.medical;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;

final class SymptomPresentation {
    private static final ResourceLocation LAYER = ResourceLocation.fromNamespaceAndPath(
            HikiMedical.MOD_ID, "symptom_overlay");
    private static final ResourceLocation VIGNETTE = ResourceLocation.fromNamespaceAndPath(
            HikiMedical.MOD_ID, "textures/gui/symptom_vignette.png");

    private LocalPlayer lastPlayer;
    private int now;
    private int nextChill = -1;
    private int nextBlackout = -1;
    private int chillStart = -1000;
    private int blackoutStart = -1000;
    private int heartbeatStart = -1000;
    private float chillStrength;
    private int blackoutDuration;
    private MedicalClientOptions options;
    private float heartbeatStrength;
    private float lastPresyncopeStrength;
    private float presyncopeStrength;

    private SymptomPresentation(MedicalClientOptions options) {
        this.options = options;
    }

    static SymptomPresentation register(IEventBus modBus, IEventBus gameBus, MedicalClientOptions options) {
        var presentation = new SymptomPresentation(options);
        modBus.addListener((RegisterGuiLayersEvent event) -> event.registerAbove(
                BleedingOverlay.LAYER, LAYER, presentation::render));
        gameBus.addListener(presentation::tick);
        return presentation;
    }

    void setOptions(MedicalClientOptions options) {
        this.options = options;
        if (options.presyncopeBlackoutTicks() == 0) {
            blackoutDuration = 0;
            nextBlackout = -1;
        }
    }

    private void tick(ClientTickEvent.Post event) {
        var minecraft = Minecraft.getInstance();
        var player = minecraft.player;
        if (player != lastPlayer) {
            reset(player);
        }
        if (player == null || !player.isAlive() || minecraft.isPaused()) {
            return;
        }
        now++;
        tickChills(player, intensity(player, Symptom.CHILLS));
        tickPresyncope(player, intensity(player, Symptom.PRESYNCOPE));
        tickHeartbeat(minecraft, player, intensity(player, Symptom.RAPID_HEARTBEAT));
    }

    private void reset(LocalPlayer player) {
        lastPlayer = player;
        now = 0;
        nextChill = nextBlackout = -1;
        chillStart = blackoutStart = heartbeatStart = -1000;
        blackoutDuration = 0;
        chillStrength = heartbeatStrength = lastPresyncopeStrength = presyncopeStrength = 0;
    }

    private void tickChills(LocalPlayer player, float intensity) {
        if (intensity == 0.0F) {
            nextChill = -1;
        } else if (nextChill < 0) {
            nextChill = now + 20 + player.getRandom().nextInt(28);
        } else if (now >= nextChill) {
            chillStart = now;
            chillStrength = 0.18F + 0.38F * intensity;
            nextChill = now + Math.round(180 - 85 * intensity) + player.getRandom().nextInt(90);
        }
    }

    private void tickPresyncope(LocalPlayer player, float intensity) {
        lastPresyncopeStrength = presyncopeStrength;
        presyncopeStrength += (intensity - presyncopeStrength) * 0.14F;
        int duration = options.presyncopeBlackoutTicks();
        if (intensity == 0.0F || duration == 0) {
            nextBlackout = -1;
        } else if (nextBlackout < 0) {
            nextBlackout = now + 24 + player.getRandom().nextInt(30);
        } else if (now >= nextBlackout) {
            blackoutStart = now;
            blackoutDuration = duration;
            int interval = Math.round(155 - 90 * intensity) + player.getRandom().nextInt(65);
            nextBlackout = now + Math.max(interval, duration + 28);
        }
    }

    private void tickHeartbeat(Minecraft minecraft, LocalPlayer player, float intensity) {
        if (intensity == 0.0F) {
            return;
        }
        float tiredness = 1.0F - ParCoolStamina.fraction(player);
        tiredness *= tiredness;
        float bpm = 84.0F + 24.0F * intensity + 55.0F * tiredness;
        if (now - heartbeatStart < 1200.0F / bpm) {
            return;
        }
        heartbeatStart = now;
        heartbeatStrength = 0.035F + 0.10F * intensity + 0.11F * tiredness;
        minecraft.getSoundManager().play(SimpleSoundInstance.forUI(Symptom.HEARTBEAT.get(), 1.0F,
                0.13F + 0.22F * intensity + 0.27F * tiredness));
    }

    private static float intensity(LocalPlayer player, Symptom symptom) {
        var effect = player.getEffect(symptom.effect());
        return effect == null ? 0.0F : (float) (1.0 - Math.pow(0.67, effect.getAmplifier() + 1));
    }

    private void render(GuiGraphics graphics, DeltaTracker delta) {
        var minecraft = Minecraft.getInstance();
        if (lastPlayer == null || lastPlayer != minecraft.player || !lastPlayer.isAlive()
                || minecraft.options.hideGui) {
            return;
        }
        float fraction = delta.getGameTimeDeltaPartialTick(false);
        float frame = now + fraction;
        float chills = chillStrength * pulse(frame - chillStart, 3, 16);
        float heartbeat = heartbeatStrength * (pulse(frame - heartbeatStart, 1, 3)
                + 0.58F * pulse(frame - heartbeatStart - 3.5F, 1, 3));
        float darkness = (lastPresyncopeStrength + (presyncopeStrength - lastPresyncopeStrength) * fraction) * 0.85F;
        float blackout = blackoutOpacity(frame - blackoutStart, blackoutDuration);

        if (Math.max(Math.max(chills, heartbeat), Math.max(darkness, blackout)) < 0.004F) {
            return;
        }
        graphics.flush();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        try {
            vignette(graphics, 0.24F, 0.53F, 1.0F, chills);
            vignette(graphics, 0.59F, 0.05F, 0.13F, heartbeat);
            vignette(graphics, 0.0F, 0.0F, 0.0F, darkness);
            if (blackout > 0.0F) {
                graphics.fill(0, 0, graphics.guiWidth(), graphics.guiHeight(), Math.round(255 * blackout) << 24);
                graphics.flush();
            }
        } finally {
            graphics.setColor(1.0F, 1.0F, 1.0F, 1.0F);
            RenderSystem.depthMask(true);
            RenderSystem.enableDepthTest();
            RenderSystem.defaultBlendFunc();
            RenderSystem.disableBlend();
        }
    }

    private static void vignette(GuiGraphics graphics, float red, float green, float blue, float alpha) {
        if (alpha > 0.0F) {
            graphics.setColor(red, green, blue, alpha);
            graphics.blit(VIGNETTE, 0, 0, graphics.guiWidth(), graphics.guiHeight(),
                    0.0F, 0.0F, 64, 64, 64, 64);
            graphics.setColor(1.0F, 1.0F, 1.0F, 1.0F);
        }
    }

    private static float pulse(float age, float rise, float duration) {
        if (age <= 0.0F || age >= duration) {
            return 0.0F;
        }
        return smooth(age < rise ? age / rise : (duration - age) / (duration - rise));
    }

    static float blackoutOpacity(float age, int darkTicks) {
        if (darkTicks <= 0) {
            return 0.0F;
        }
        return smooth(Math.clamp(Math.min(age / 2.0F, (darkTicks + 8.0F - age) / 6.0F), 0.0F, 1.0F));
    }

    private static float smooth(float progress) {
        return progress * progress * (3.0F - 2.0F * progress);
    }
}
