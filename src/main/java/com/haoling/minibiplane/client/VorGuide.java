package com.haoling.minibiplane.client;

import com.haoling.minibiplane.MiniBiplaneMod;
import com.haoling.minibiplane.VorStation;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

import java.util.List;
import java.util.OptionalDouble;

/** VOR を手に持っている間、置こうとしている場所から近くの VOR まで、地形を透かして直線を出す。 */
@EventBusSubscriber(modid = MiniBiplaneMod.MOD_ID, value = Dist.CLIENT)
final class VorGuide {
    private static final int COUNT = 5;
    /** 低空でも届く距離と、高く飛べば届く距離。 */
    private static final double NEAR = VorStation.range(0), FAR = VorStation.range(1000);
    private static final double SHOWN = 3000;
    /** 遠い局への線は、描ける範囲で切る。 */
    private static final double DRAWN = 100;

    /** 手前の地形に隠れない線。 */
    static final class Lines extends RenderType {
        static final RenderType TYPE = create("minibiplane_vor_guide", DefaultVertexFormat.POSITION_COLOR_NORMAL, VertexFormat.Mode.LINES, 1536, false, false,
                CompositeState.builder().setShaderState(RENDERTYPE_LINES_SHADER).setLineState(new RenderStateShard.LineStateShard(OptionalDouble.of(3.0)))
                        .setLayeringState(VIEW_OFFSET_Z_LAYERING).setTransparencyState(TRANSLUCENT_TRANSPARENCY).setDepthTestState(NO_DEPTH_TEST)
                        .setWriteMaskState(COLOR_WRITE).setCullState(NO_CULL).createCompositeState(false));

        private Lines() {
            super("", DefaultVertexFormat.POSITION, VertexFormat.Mode.LINES, 0, false, false, () -> {
            }, () -> {
            });
        }
    }

    private VorGuide() {
    }

    @SubscribeEvent
    static void onRender(RenderLevelStageEvent event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES || player == null || mc.options.hideGui
                || !player.getMainHandItem().is(MiniBiplaneMod.VOR_ITEM.get()) && !player.getOffhandItem().is(MiniBiplaneMod.VOR_ITEM.get())) {
            return;
        }
        Vec3 from = mc.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK
                ? Vec3.atCenterOf(hit.getBlockPos().relative(hit.getDirection())) : player.getPosition(event.getPartialTick().getGameTimeDeltaPartialTick(true)).add(0, 0.5, 0);
        List<VorStation> stations = VorClient.nearest(from.x, from.z).stream().filter(s -> s.distance(from.x, from.z) <= SHOWN).limit(COUNT).toList();
        if (stations.isEmpty()) {
            return;
        }
        Vec3 camera = event.getCamera().getPosition();
        PoseStack pose = event.getPoseStack();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        VertexConsumer lines = buffers.getBuffer(Lines.TYPE);
        for (VorStation s : stations) {
            Vec3 to = Vec3.atCenterOf(s.pos()), way = to.subtract(from), dir = way.normalize();
            Vec3 a = from.subtract(camera), b = a.add(way.length() > DRAWN ? dir.scale(DRAWN) : way);
            int color = color(s.distance(from.x, from.z));
            for (Vec3 p : new Vec3[]{a, b}) {
                lines.addVertex(pose.last(), (float) p.x, (float) p.y, (float) p.z).setColor(color).setNormal(pose.last(), (float) dir.x, (float) dir.y, (float) dir.z);
            }
        }
        buffers.endBatch(Lines.TYPE);
        for (int i = 0; i < stations.size(); i++) {
            VorStation s = stations.get(i);
            label(event, pose, buffers, mc.font, s, from, Vec3.atCenterOf(s.pos()).subtract(from), camera, i);
        }
    }

    /** 緑は低空でも届く、黄は高く飛べば届く、赤は届かない。 */
    private static int color(double distance) {
        return distance <= NEAR ? 0xFF40FF70 : distance <= FAR ? 0xFFFFD040 : 0xFFFF5050;
    }

    /** 線の途中に、名前・方位・距離を書く。近い向きの局どうしで重ならないよう、少しずつ上へずらす。 */
    private static void label(RenderLevelStageEvent event, PoseStack pose, MultiBufferSource.BufferSource buffers, Font font, VorStation s, Vec3 from, Vec3 way, Vec3 camera, int row) {
        double distance = s.distance(from.x, from.z);
        String heading = String.format("%03d", Math.floorMod(Math.round(s.yawFrom(from.x, from.z) + 180), 360));
        Component text = Component.literal(s.name() + "  ").append(Component.translatable("minibiplane.vor.course", heading, Math.round(distance)));
        text(event, pose, buffers, font, text, from.add(way.normalize().scale(Math.min(8, way.length()))).add(0, 0.3, 0).subtract(camera), color(distance), row);
    }

    /** カメラからの位置 at に、地形を透かして、どの距離でも同じ大きさの字を書く。row は上へずらす行数。 */
    static void text(RenderLevelStageEvent event, PoseStack pose, MultiBufferSource.BufferSource buffers, Font font, Component text, Vec3 at, int color, int row) {
        float scale = 0.0035f * (float) Math.max(4, at.length());
        pose.pushPose();
        pose.translate(at.x, at.y + row * 11 * scale, at.z);
        pose.mulPose(event.getCamera().rotation());
        pose.scale(scale, -scale, scale);
        // 黒いふちを先に描き切ってから、文字を重ねる
        float x = -font.width(text) / 2f;
        for (int[] d : new int[][]{{-1, 0}, {1, 0}, {0, -1}, {0, 1}}) {
            font.drawInBatch(text, x + d[0], -4 + d[1], 0xFF000000, false, pose.last().pose(), buffers, Font.DisplayMode.SEE_THROUGH, 0, LightTexture.FULL_BRIGHT);
        }
        buffers.endBatch();
        font.drawInBatch(text, x, -4, color, false, pose.last().pose(), buffers, Font.DisplayMode.SEE_THROUGH, 0, LightTexture.FULL_BRIGHT);
        buffers.endBatch();
        pose.popPose();
    }
}
