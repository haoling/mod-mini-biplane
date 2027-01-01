package com.haoling.minibiplane;

import com.haoling.minibiplane.client.VorClient;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

import java.util.List;

/** 局の一覧をクライアントへ送り、名前と周波数の変更をサーバーで受ける。 */
@EventBusSubscriber(modid = MiniBiplaneMod.MOD_ID)
public final class VorNetwork {
    private VorNetwork() {
    }

    public record Stations(List<VorStation> stations) implements CustomPacketPayload {
        static final Type<Stations> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(MiniBiplaneMod.MOD_ID, "vor_stations"));
        static final StreamCodec<FriendlyByteBuf, Stations> CODEC = VorStation.CODEC.apply(ByteBufCodecs.list()).map(Stations::new, Stations::stations);

        @Override
        public Type<Stations> type() {
            return TYPE;
        }
    }

    public record Edit(BlockPos pos, String name, int frequency, int slope, List<BlockPos> star, int straight, List<VorStation.Link> links, List<BlockPos> sid) implements CustomPacketPayload {
        static final Type<Edit> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(MiniBiplaneMod.MOD_ID, "vor_edit"));
        static final StreamCodec<FriendlyByteBuf, Edit> CODEC = StreamCodec.of((buf, e) -> {
            buf.writeBlockPos(e.pos);
            buf.writeUtf(e.name, 64);
            buf.writeVarInt(e.frequency);
            buf.writeVarInt(e.slope);
            VorStation.STAR_CODEC.encode(buf, e.star);
            buf.writeVarInt(e.straight);
            VorStation.Link.CODEC.encode(buf, e.links);
            VorStation.STAR_CODEC.encode(buf, e.sid);
        }, buf -> new Edit(buf.readBlockPos(), buf.readUtf(64), buf.readVarInt(), buf.readVarInt(), VorStation.STAR_CODEC.decode(buf), buf.readVarInt(),
                VorStation.Link.CODEC.decode(buf), VorStation.STAR_CODEC.decode(buf)));

        @Override
        public Type<Edit> type() {
            return TYPE;
        }
    }

    static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("5");
        registrar.playToClient(Stations.TYPE, Stations.CODEC, (payload, context) -> VorClient.receive(payload.stations()));
        registrar.playToServer(Edit.TYPE, Edit.CODEC, (payload, context) -> {
            if (!(context.player() instanceof ServerPlayer player) || !player.mayBuild()) {
                return;
            }
            VorStation station = VorData.get(player.serverLevel()).at(payload.pos());
            if (station != null && player.canInteractWithBlock(station.nearestPart(player.blockPosition()), 4.0)) {
                VorData.get(player.serverLevel()).edit(player.serverLevel(), payload.pos(), payload.name(), payload.frequency(), payload.slope(), payload.star(), payload.straight(),
                        payload.links(), payload.sid());
            }
        });
    }

    private static void sync(Player player) {
        if (player instanceof ServerPlayer p) {
            PacketDistributor.sendToPlayer(p, new Stations(VorData.get(p.serverLevel()).all()));
        }
    }

    @SubscribeEvent
    static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        sync(event.getEntity());
    }

    @SubscribeEvent
    static void onDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        sync(event.getEntity());
    }

    @SubscribeEvent
    static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        sync(event.getEntity());
    }
}
