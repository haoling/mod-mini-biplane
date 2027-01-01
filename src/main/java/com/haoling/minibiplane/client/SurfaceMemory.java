package com.haoling.minibiplane.client;

import com.haoling.minibiplane.MiniBiplaneMod;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.event.level.ChunkEvent;

/** 一度近くを通った場所の地表の高さ。進入コースは描画距離より長いので、読み込みが外れても覚えておく。 */
@EventBusSubscriber(modid = MiniBiplaneMod.MOD_ID, value = Dist.CLIENT)
final class SurfaceMemory {
    static final int UNKNOWN = Integer.MIN_VALUE;
    private static final int MAX_CHUNKS = 16384;
    private static final Long2ObjectLinkedOpenHashMap<short[]> SEEN = new Long2ObjectLinkedOpenHashMap<>();
    private static ResourceKey<Level> dimension;

    private SurfaceMemory() {
    }

    @SubscribeEvent
    static void onLoad(ChunkEvent.Load event) {
        remember(event);
    }

    @SubscribeEvent
    static void onUnload(ChunkEvent.Unload event) {
        remember(event);
    }

    @SubscribeEvent
    static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        SEEN.clear();
    }

    private static void remember(ChunkEvent event) {
        if (!(event.getLevel() instanceof ClientLevel level)) {
            return;
        }
        if (level.dimension() != dimension) {
            SEEN.clear();
            dimension = level.dimension();
        }
        ChunkAccess chunk = event.getChunk();
        short[] heights = new short[256];
        for (int i = 0; i < 256; i++) {
            heights[i] = (short) (chunk.getHeight(Heightmap.Types.MOTION_BLOCKING, i & 15, i >> 4) + 1);
        }
        SEEN.putAndMoveToLast(chunk.getPos().toLong(), heights);
        if (SEEN.size() > MAX_CHUNKS) {
            SEEN.removeFirst();
        }
    }

    /** 地表（木や水面も含む）の上の高さ。まだ見ていない場所なら UNKNOWN。 */
    static double height(ClientLevel level, int x, int z) {
        LevelChunk chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
        if (chunk != null) {
            // カーペットや雪のような薄い物は、その厚みだけ数える
            int y = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING, x & 15, z & 15);
            BlockPos pos = new BlockPos(x, y, z);
            BlockState state = chunk.getBlockState(pos);
            double thick = state.getFluidState().isEmpty() ? state.getCollisionShape(level, pos).max(Direction.Axis.Y) : 1;
            return y + Math.clamp(thick, 0, 1);
        }
        short[] heights = level.dimension() == dimension ? SEEN.get(ChunkPos.asLong(x >> 4, z >> 4)) : null;
        return heights == null ? UNKNOWN : heights[(z & 15) << 4 | x & 15];
    }
}
