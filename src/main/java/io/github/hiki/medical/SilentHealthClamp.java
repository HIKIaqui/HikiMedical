package io.github.hiki.medical;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

record SilentHealthClamp(float previousHealth, float healthLimit) implements CustomPacketPayload {
    private static final Type<SilentHealthClamp> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(HikiMedical.MOD_ID, "silent_health_clamp"));
    private static final StreamCodec<ByteBuf, SilentHealthClamp> CODEC = StreamCodec.composite(
            ByteBufCodecs.FLOAT, SilentHealthClamp::previousHealth,
            ByteBufCodecs.FLOAT, SilentHealthClamp::healthLimit,
            SilentHealthClamp::new);

    static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").optional().playToClient(TYPE, CODEC,
                (payload, context) -> payload.apply(context.player()));
    }

    static void send(ServerPlayer player, float previousHealth, float healthLimit) {
        if (player.connection != null && NetworkRegistry.hasChannel(player.connection, TYPE.id())) {
            PacketDistributor.sendToPlayer(player, new SilentHealthClamp(previousHealth, healthLimit));
        }
    }

    private void apply(Player player) {
        float current = player.getHealth();
        float adjusted = adjustClientHealth(current);
        if (adjusted < current) {
            player.setHealth(adjusted);
        }
    }

    float adjustClientHealth(float current) {
        // Leave any pending combat damage for the vanilla health packet to animate.
        float pendingDamage = Math.max(0.0F, current - previousHealth);
        return Math.min(current, healthLimit + pendingDamage);
    }

    @Override
    public Type<SilentHealthClamp> type() {
        return TYPE;
    }
}
