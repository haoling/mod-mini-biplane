package com.haoling.minibiplane.client;

import com.haoling.minibiplane.ApproachPath;
import com.haoling.minibiplane.MiniBiplaneMod;
import com.haoling.minibiplane.RunwayKitItem;
import com.haoling.minibiplane.VorStation;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

import java.util.ArrayList;
import java.util.List;

/** ILS か滑走路キットを手に持っている間、付近の ILS と、いま置いたときの LOC・G/S を、地形との当たり具合と一緒に見せる。 */
@EventBusSubscriber(modid = MiniBiplaneMod.MOD_ID, value = Dist.CLIENT)
final class IlsGuide {
    private static final int COUNT = 4, STEP = 10;
    private static final double SHOWN = 600, KEPT = 64;
    /** LOC の幅。計器のひし形が端まで振れる 2.5 度。 */
    private static final double LOC_TAN = Math.tan(Math.toRadians(2.5));
    private static final double MAX_WIDTH = 13;
    /** 降下の線から障害物まで、これより近いと当たる・注意。 */
    private static final double HIT = 1, CAUTION = 3;
    private static final int UNSEEN = 0xB0B0B0, CLEAR = 0x40FF70, EXISTING = 0x40C8FF, CLOSE = 0xFFD040, BLOCKED = 0xFF4040;

    /** 調べた進入コース。colors と ground は接地点から STEP ブロックごとの区間。 */
    record Approach(VorStation station, ApproachPath path, boolean preview, int[] colors, double[] ground, Component result, int resultColor) {
    }

    private static List<Approach> approaches = List.of(), existing = List.of();
    /** 最後に狙った場所。進入コースは背中側に伸びるので、顔を上げて振り返って見られるよう、次の場所を狙うまで残す。 */
    private static VorStation aimed;

    private IlsGuide() {
    }

    @SubscribeEvent
    static void onTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        approaches = List.of();
        if (player == null || mc.level == null) {
            aimed = null;
            existing = List.of();
            return;
        }
        ItemStack stack = held(player.getMainHandItem()) ? player.getMainHandItem() : player.getOffhandItem();
        if (!held(stack)) {
            aimed = null;
            existing = List.of();
            return;
        }
        List<Approach> list = new ArrayList<>();
        if (mc.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK) {
            aimed = preview(mc.level, player, stack, hit);
        }
        if (aimed != null && aimed.distance(player.getX(), player.getZ()) > KEPT) {
            aimed = null;
        }
        if (aimed != null) {
            list.add(survey(mc.level, aimed, true));
        }
        // 経路が長いと調べる所が多いので、置いてある分は半秒ごとにする
        if (existing.isEmpty() || player.tickCount % 10 == 0) {
            existing = VorClient.nearest(player.getX(), player.getZ(), true).stream().filter(s -> s.distance(player.getX(), player.getZ()) <= SHOWN).limit(COUNT)
                    .map(s -> survey(mc.level, s, false)).toList();
        }
        list.addAll(existing);
        approaches = list;
    }

    private static boolean held(ItemStack stack) {
        return stack.is(MiniBiplaneMod.ILS_ITEM.get()) || stack.is(MiniBiplaneMod.RUNWAY_KIT.get());
    }

    /** いま右クリックしたらできる ILS。すでにある ILS や滑走路を見ているときは無し。 */
    private static VorStation preview(ClientLevel level, LocalPlayer player, ItemStack stack, BlockHitResult hit) {
        BlockState state = level.getBlockState(hit.getBlockPos());
        if (state.is(MiniBiplaneMod.ILS.get()) || state.is(MiniBiplaneMod.RUNWAY.get())) {
            return null;
        }
        Direction ahead = player.getDirection();
        BlockPos pos;
        int runway = 0;
        if (stack.is(MiniBiplaneMod.RUNWAY_KIT.get())) {
            RunwayKitItem.Plan plan = RunwayKitItem.plan(level, hit.getBlockPos(), player, stack);
            pos = plan.tile(VorStation.TOUCHDOWN, 0);
            runway = plan.length();
        } else {
            pos = state.canBeReplaced() ? hit.getBlockPos() : hit.getBlockPos().relative(hit.getDirection());
        }
        return new VorStation(pos, "", 0, (int) ahead.toYRot(), VorStation.DEFAULT_SLOPE, runway);
    }

    /** 降下の線の下を、機体の幅に余裕を足した 5 列ぶん調べる。 */
    static Approach survey(ClientLevel level, VorStation s, boolean preview) {
        ApproachPath path = ApproachPath.of(s, VorClient::at);
        int length = path.length(), sections = (length + STEP - 1) / STEP, y = s.pos().getY(), seen = length, blocked = 0;
        int[] colors = new int[sections];
        double[] ground = new double[sections + 1];
        double needed = 0;
        for (int i = 0; i < sections; i++) {
            int worst = 0;
            for (int left = i * STEP + 1; left <= Math.min(length, (i + 1) * STEP); left++) {
                for (int c = -VorStation.RUNWAY_SIDE; c <= VorStation.RUNWAY_SIDE; c++) {
                    double top = s.runway() > 0 && left <= VorStation.TOUCHDOWN ? y : SurfaceMemory.height(level, Mth.floor(path.x(left, c)), Mth.floor(path.z(left, c)));
                    if (top == SurfaceMemory.UNKNOWN) {
                        worst = Math.max(worst, 1);
                        seen = Math.min(seen, left - 1);
                    } else if (top > y + 0.2) {
                        double room = height(path, s, left) - top;
                        worst = Math.max(worst, room < HIT ? 3 : room < CAUTION ? 2 : 0);
                        // 巡航高度より高い山は、降下角を変えても越えられない
                        needed = Math.max(needed, top + HIT > cruise(s) ? 1 : (top + HIT - y) / left);
                        if (room < HIT && blocked == 0) {
                            blocked = left;
                        }
                    }
                }
            }
            colors[i] = worst == 3 ? BLOCKED : worst == 2 ? CLOSE : worst == 1 ? UNSEEN : preview ? CLEAR : EXISTING;
        }
        for (int i = 0; i <= sections; i++) {
            double left = Math.min(length, i * STEP), top = SurfaceMemory.height(level, Mth.floor(path.x(left, 0)), Mth.floor(path.z(left, 0)));
            ground[i] = top == SurfaceMemory.UNKNOWN ? y : top;
        }
        // 設定画面の 0.5 度きざみに切り上げる
        int slope = (int) Math.ceil(Math.toDegrees(Math.atan(needed)) * 2 - 1e-6) * 5;
        Component result = path.tight() ? Component.translatable("minibiplane.approach.tight") : blocked > 0 && slope > VorStation.MAX_SLOPE ? Component.translatable("minibiplane.approach.hopeless", blocked)
                : blocked > 0 ? Component.translatable("minibiplane.approach.blocked", blocked, String.format("%d.%d", slope / 10, slope % 10))
                : seen < length ? Component.translatable("minibiplane.approach.partly", seen) : Component.translatable("minibiplane.approach.clear");
        return new Approach(s, path, preview, colors, ground, result, 0xFF000000 | (path.tight() || blocked > 0 ? BLOCKED : seen < length ? 0xE0E0E0 : CLEAR));
    }

    /** 降下を始めるまでは巡航高度で飛ぶので、コースもその高さで頭打ちにする。 */
    private static double cruise(VorStation s) {
        return Math.max(Autopilot.CRUISE, s.pos().getY() + 30);
    }

    private static double height(ApproachPath path, VorStation s, double left) {
        return Math.min(path.y(left), cruise(s));
    }

    @SubscribeEvent
    static void onRender(RenderLevelStageEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES || approaches.isEmpty() || mc.options.hideGui) {
            return;
        }
        Vec3 camera = event.getCamera().getPosition();
        PoseStack pose = event.getPoseStack();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        // 遠くまで見えるよう、描く間だけ霧を切る
        float fog = RenderSystem.getShaderFogStart();
        RenderSystem.setShaderFogStart(Float.MAX_VALUE);
        VertexConsumer faces = buffers.getBuffer(RenderType.debugQuads());
        for (Approach a : approaches) {
            faces(a, pose, faces, camera);
        }
        buffers.endBatch(RenderType.debugQuads());
        VertexConsumer lines = buffers.getBuffer(VorGuide.Lines.TYPE);
        for (Approach a : approaches) {
            lines(a, pose, lines, camera);
        }
        buffers.endBatch(VorGuide.Lines.TYPE);
        for (Approach a : approaches) {
            if (a.preview()) {
                continue;
            }
            VorStation s = a.station();
            Vec3 at = point(a, 0, 0).add(0, 1, 0).subtract(camera);
            VorGuide.text(event, pose, buffers, mc.font, Component.literal(s.name() + "  RWY " + s.runwayNumber() + "  " + s.slopeText() + "°"), at, 0xFF000000 | EXISTING, 1);
            VorGuide.text(event, pose, buffers, mc.font, a.result(), at, a.resultColor(), 0);
        }
        RenderSystem.setShaderFogStart(fog);
    }

    /** 置こうとしている場所の結果は、どこを向いていても読めるよう、画面の下寄りに出す。 */
    @SubscribeEvent
    static void onGui(RenderGuiEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.options.hideGui || mc.screen != null) {
            return;
        }
        for (Approach a : approaches) {
            if (a.preview()) {
                int x = event.getGuiGraphics().guiWidth() / 2, y = event.getGuiGraphics().guiHeight() - 104;
                event.getGuiGraphics().drawCenteredString(mc.font, Component.translatable("minibiplane.approach.here", a.station().runwayNumber(), a.station().slopeText()), x, y, 0xFF000000 | CLEAR);
                event.getGuiGraphics().drawCenteredString(mc.font, a.result(), x, y + 11, a.resultColor());
            }
        }
    }

    /** 降下の面の上の点。left は接地点までの道のり、side は 1 が LOC の端。 */
    private static Vec3 point(Approach a, double left, double side) {
        left = Math.min(left, a.path().length());
        double w = side * Math.min(left * LOC_TAN, MAX_WIDTH);
        return new Vec3(a.path().x(left, w), height(a.path(), a.station(), left) + 0.1, a.path().z(left, w));
    }

    /** G/S は LOC の幅を持つ坂の面、LOC は中心線から地面へ下ろした幕。 */
    private static void faces(Approach a, PoseStack pose, VertexConsumer out, Vec3 camera) {
        for (int i = 0; i < a.colors().length; i++) {
            int near = i * STEP, far = near + STEP, color = a.colors()[i];
            quad(pose, out, camera, 0x48000000 | color, point(a, near, -1), point(a, near, 1), point(a, far, 1), point(a, far, -1));
            Vec3 p = point(a, near, 0), q = point(a, far, 0);
            quad(pose, out, camera, 0x30000000 | color, p, q, new Vec3(q.x, Math.min(q.y, a.ground()[i + 1]), q.z), new Vec3(p.x, Math.min(p.y, a.ground()[i]), p.z));
        }
    }

    private static void quad(PoseStack pose, VertexConsumer out, Vec3 camera, int color, Vec3... corners) {
        for (Vec3 c : corners) {
            out.addVertex(pose.last(), (float) (c.x - camera.x), (float) (c.y - camera.y), (float) (c.z - camera.z)).setColor(color);
        }
    }

    /** 中心線と LOC の両端。50 ブロックごとに、地面までの柱と横線を入れる。 */
    private static void lines(Approach a, PoseStack pose, VertexConsumer out, Vec3 camera) {
        for (int i = 0; i < a.colors().length; i++) {
            int near = i * STEP, far = near + STEP, color = a.colors()[i];
            line(pose, out, camera, 0xFF000000 | color, point(a, near, 0), point(a, far, 0));
            line(pose, out, camera, 0x90000000 | color, point(a, near, -1), point(a, far, -1));
            line(pose, out, camera, 0x90000000 | color, point(a, near, 1), point(a, far, 1));
            if (far % 50 == 0) {
                Vec3 p = point(a, far, 0);
                line(pose, out, camera, 0x90000000 | color, point(a, far, -1), point(a, far, 1));
                line(pose, out, camera, 0x90000000 | color, p, new Vec3(p.x, Math.min(p.y - 0.1, a.ground()[i + 1]), p.z));
            }
        }
    }

    private static void line(PoseStack pose, VertexConsumer out, Vec3 camera, int color, Vec3 a, Vec3 b) {
        Vec3 dir = b.subtract(a).normalize();
        for (Vec3 p : new Vec3[]{a, b}) {
            out.addVertex(pose.last(), (float) (p.x - camera.x), (float) (p.y - camera.y), (float) (p.z - camera.z)).setColor(color).setNormal(pose.last(), (float) dir.x, (float) dir.y, (float) dir.z);
        }
    }
}
