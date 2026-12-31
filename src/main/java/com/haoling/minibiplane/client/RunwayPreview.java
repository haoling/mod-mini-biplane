package com.haoling.minibiplane.client;

import com.haoling.minibiplane.MiniBiplaneMod;
import com.haoling.minibiplane.RunwayKitItem;
import com.haoling.minibiplane.VorStation;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

import java.util.List;

/** 滑走路キットを持っている間、敷く場所の枠と、敷けない場所を見せる。 */
@EventBusSubscriber(modid = MiniBiplaneMod.MOD_ID, value = Dist.CLIENT)
final class RunwayPreview {
    private static RunwayKitItem.Plan plan;
    private static List<BlockPos> problems = List.of();

    private RunwayPreview() {
    }

    @SubscribeEvent
    static void onTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        plan = null;
        if (mc.player == null || mc.level == null || !(mc.hitResult instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK) {
            return;
        }
        ItemStack stack = mc.player.getMainHandItem();
        if (!stack.is(MiniBiplaneMod.RUNWAY_KIT.get())) {
            stack = mc.player.getOffhandItem();
        }
        if (stack.is(MiniBiplaneMod.RUNWAY_KIT.get()) && !mc.level.getBlockState(hit.getBlockPos()).is(MiniBiplaneMod.RUNWAY.get())) {
            plan = RunwayKitItem.plan(mc.level, hit.getBlockPos(), mc.player, stack);
            problems = plan.problems(mc.level);
        }
    }

    @SubscribeEvent
    static void onRender(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS || plan == null) {
            return;
        }
        PoseStack pose = event.getPoseStack();
        Vec3 camera = event.getCamera().getPosition();
        MultiBufferSource.BufferSource buffers = Minecraft.getInstance().renderBuffers().bufferSource();
        VertexConsumer lines = buffers.getBuffer(RenderType.lines());
        pose.pushPose();
        pose.translate(-camera.x, -camera.y, -camera.z);
        boolean ok = problems.isEmpty();
        float r = ok ? 0.25f : 1.0f, g = ok ? 1.0f : 0.7f, b = ok ? 0.45f : 0.2f;
        int side = VorStation.RUNWAY_SIDE, last = plan.length() - 1;
        box(pose, lines, plan.tile(0, -side), plan.tile(last, side), 0.1, r, g, b);
        // 手前から、入り口と接地点
        box(pose, lines, plan.tile(0, -side), plan.tile(1, side), 0.1, r, g, b);
        box(pose, lines, plan.tile(VorStation.TOUCHDOWN - 1, -1), plan.tile(VorStation.TOUCHDOWN + 1, 1), 0.1, r, g, b);
        for (BlockPos p : problems) {
            box(pose, lines, p, p, 1.0, 1.0f, 0.15f, 0.15f);
        }
        pose.popPose();
        buffers.endBatch(RenderType.lines());
    }

    private static void box(PoseStack pose, VertexConsumer lines, BlockPos a, BlockPos b, double height, float red, float green, float blue) {
        AABB box = AABB.encapsulatingFullBlocks(a, b);
        LevelRenderer.renderLineBox(pose, lines, box.minX, box.minY + 0.02, box.minZ, box.maxX, box.minY + height, box.maxZ, red, green, blue, 1.0f);
    }
}
