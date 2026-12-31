package com.haoling.minibiplane.client;

import com.haoling.minibiplane.MiniBiplaneEntity;
import com.haoling.minibiplane.MiniBiplaneMod;
import com.haoling.minibiplane.VorStation;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import org.joml.Matrix4f;
import org.joml.Vector4f;

/**
 * ボーイング 787 の HUD に似せた飛行表示（mod-mekanism-elytra-mode の HUD を移植）。小さな複葉機を操縦している間だけ出す。
 * 水平線、仰角の目盛り、進行方向マークは、実際の景色の方向と重なる位置に描く。
 * 座標は GUI の倍率に関係なく、画面の実ピクセルで扱う。大きさは画面の高さ h に対する割合で決める。
 */
public final class FlightHud {
    private static final int GREEN = 0xF040FF70;
    /** この角度ごとに目盛りの数字を書く。 */
    private static final int PITCH_STEP = 10;

    /** 直前に描いた景色の投影。視野角の変化や歩行の揺れも含む。 */
    private static final Matrix4f VIEW = new Matrix4f();
    private static Vec3 lastVelocity = Vec3.ZERO;
    private static Vec3 velocity = Vec3.ZERO;

    private final GuiGraphics graphics;
    private final Font font;
    private final float w, h, cx, cy, line;
    private final int textScale;

    private FlightHud(GuiGraphics graphics, Font font, float w, float h) {
        this.graphics = graphics;
        this.font = font;
        this.w = w;
        this.h = h;
        this.cx = w / 2;
        this.cy = h / 2;
        this.line = Math.max(1, Math.round(h / 600));
        this.textScale = Math.max(1, Math.round(h * 0.022F / 8));
    }

    private static void render(GuiGraphics graphics, DeltaTracker delta) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.options.hideGui || player.isSpectator() || mc.getCameraEntity() != player
              || mc.options.getCameraType().isMirrored() || mc.getDebugOverlay().showDebugScreen()) {
            return;
        }
        if (!(player.getVehicle() instanceof MiniBiplaneEntity plane) || plane.getControllingPassenger() != player) {
            return;
        }
        float gui = (float) mc.getWindow().getGuiScale();
        PoseStack pose = graphics.pose();
        pose.pushPose();
        pose.scale(1 / gui, 1 / gui, 1);
        FlightHud hud = new FlightHud(graphics, mc.font, mc.getWindow().getWidth(), mc.getWindow().getHeight());
        // まとめて描いて描画回数を減らす
        graphics.drawManaged(() -> hud.draw(plane, delta.getGameTimeDeltaPartialTick(true)));
        pose.popPose();
    }

    private void draw(MiniBiplaneEntity plane, float partial) {
        Autopilot ap = Autopilot.of(plane);
        Vec3 v = lastVelocity.lerp(velocity, partial).scale(20);
        float yaw = plane.getViewYRot(partial), pitch = -plane.getViewXRot(partial);
        float heading = Mth.positiveModulo(yaw + 180, 360);

        annunciators(plane, ap);
        boresight(yaw, pitch, plane.getRoll(partial));
        pitchLadder(yaw, pitch);
        flightPath(v);
        compass(heading, ap.heading, ap.holdHeading);
        VorStation ils = ap.ilsStation();
        // ILS の電波が届いて滑走路へ向かう側にいる間は、VOR の代わりに ILS を出す
        if (ils != null && (ap.onFinal(ils) || ap.localizer || ap.station() == null)) {
            landing(plane, ap, ils, yaw, v);
        } else {
            navigation(plane, ap, heading, partial);
        }
        RouteMap.draw(this, plane, ap, w, h, partial, heading);
        String pitchText = String.format("PITCH %+d", Math.round(pitch));
        text(pitchText, cx - 0.15F * h - textWidth(pitchText), cy + 0.235F * h);

        tape(cx - 0.36F * h, -1, v.length() * Autopilot.KMH, 0, "SPD " + ap.speed, "km/h", ap.speed);
        tape(cx + 0.36F * h, 1, Mth.lerp(partial, plane.yo, plane.getY()), Integer.MIN_VALUE, "ALT " + ap.altitude, String.format("V/S %+.1f", v.y), ap.altitude);
    }

    /** 上段: 速度・方位・高度のうち、いま機械が保っているもの。その下に A/P の状態と警告。 */
    private void annunciators(MiniBiplaneEntity plane, Autopilot ap) {
        float y = cy - 0.33F * h, gap = 0.075F * h;
        centered(ap.holdSpeed ? "SPD" : "--", cx - 2 * gap, y);
        centered(ap.takeoff ? "TO" : ap.rollout ? "ROLL" : ap.localizer ? "LOC" : ap.nav ? ap.holding ? "HOLD" : "VOR" : ap.approach ? "APP" : ap.holdHeading ? "HDG" : "--", cx, y);
        centered(!ap.holdAltitude ? "--" : ap.flare ? "FLARE" : ap.glide ? "G/S" : Math.abs(plane.getY() - ap.altitude) < 1.5 ? "ALT" : "V/S", cx + 2 * gap, y);
        line(cx - gap, y - 0.018F * h, cx - gap, y + 0.018F * h);
        line(cx + gap, y - 0.018F * h, cx + gap, y + 0.018F * h);
        String status = plane.getFuelUtilization() <= 0 ? "NO FUEL" : plane.isFuelLow() ? "FUEL LOW" : ap.engaged() ? "A/P" : "";
        centered(status, cx, y + 0.045F * h);
    }

    /** 選んだ局の名前・距離・コースのずれと、局の方向。受信できない間は名前だけ出す。 */
    private void navigation(MiniBiplaneEntity plane, Autopilot ap, float heading, float partial) {
        VorStation s = ap.station();
        if (s == null) {
            return;
        }
        float x = cx - 0.36F * h, y = cy - 0.3F * h;
        boolean received = ap.received(s);
        side(s.name() + " " + s.frequencyText(), x, y, 1);
        side(received ? "DME " + Math.round(s.distance(plane.getX(), plane.getZ())) + "m" : "NO SIGNAL", x, y + 0.03F * h, 1);
        if (!received) {
            return;
        }
        // 方位盤の上の、局を指す矢印
        float rel = Mth.wrapDegrees(s.yawFrom(plane.getX(), plane.getZ()) + 180 - heading), r = 0.125F * h, y0 = cy + 0.19F * h + r;
        if (Math.abs(rel) <= 62) {
            float sin = Mth.sin(rel * Mth.DEG_TO_RAD), cos = Mth.cos(rel * Mth.DEG_TO_RAD), a = r - 0.055F * h, b = r - 0.085F * h, k = 0.008F * h;
            line(cx + a * sin, y0 - a * cos, cx + b * sin, y0 - b * cos);
            line(cx + a * sin, y0 - a * cos, cx + (a - k) * sin + k * cos, y0 - (a - k) * cos + k * sin);
            line(cx + a * sin, y0 - a * cos, cx + (a - k) * sin - k * cos, y0 - (a - k) * cos - k * sin);
        }
        // 局の場所。景色と重なる位置にひし形を描く
        Vec3 eye = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        Vec3 to = Vec3.atCenterOf(s.pos()).subtract(eye);
        float[] p = to.lengthSqr() < 1 ? null : project(to.normalize());
        if (p != null && Math.abs(p[0] - cx) < 0.34F * h && p[1] > cy - 0.27F * h && p[1] < cy + 0.1F * h) {
            float d = 0.012F * h;
            line(p[0] - d, p[1], p[0], p[1] - d);
            line(p[0], p[1] - d, p[0] + d, p[1]);
            line(p[0] + d, p[1], p[0], p[1] + d);
            line(p[0], p[1] + d, p[0] - d, p[1]);
            centered(s.name(), p[0], p[1] + 0.028F * h);
        }
        // コースのずれ（CDI）。点 1 つが 5 度で、本物と同じく 10 度で振り切る
        if (!ap.holding) {
            float dot = 0.035F * h, yy = cy + 0.125F * h;
            for (int i = -2; i <= 2; i++) {
                float at = cx + i * dot, k = i == 0 ? 0.008F * h : 0.003F * h;
                line(at, yy - k, at, yy + k);
            }
            float at = cx + Mth.clamp(ap.deviation(s) / 5, -2, 2) * dot, k = 0.006F * h;
            line(at - k, yy, at, yy - k);
            line(at, yy - k, at + k, yy);
            line(at + k, yy, at, yy + k);
            line(at, yy + k, at - k, yy);
        }
    }

    /** ILS の案内。滑走路、降下角の線、左右と上下のずれを出す。 */
    private void landing(MiniBiplaneEntity plane, Autopilot ap, VorStation s, float yaw, Vec3 v) {
        float x = cx - 0.36F * h, y = cy - 0.3F * h;
        double along = s.along(plane.getX(), plane.getZ()), height = plane.getY() - s.pos().getY();
        side(s.name() + " " + s.frequencyText(), x, y, 1);
        side(ap.received(s) ? "DME " + Math.round(s.distance(plane.getX(), plane.getZ())) + "m" : "NO SIGNAL", x, y + 0.03F * h, 1);
        if (!ap.received(s)) {
            return;
        }
        // 滑走路。接地点の横線と、そこから先の中心線
        Vec3 eye = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        Vec3 at = Vec3.atBottomCenterOf(s.pos()).subtract(eye);
        Vec3 ahead = Vec3.directionFromRotation(0, s.course()), right = Vec3.directionFromRotation(0, s.course() + 90);
        // 滑走路キットで敷いたものは、実際の端から端まで囲む
        double near = s.runway() == 0 ? 0 : -VorStation.TOUCHDOWN - 0.5, far = s.runway() == 0 ? 30 : near + s.runway();
        Vec3 left = at.add(right.scale(-2.5)), edge = at.add(right.scale(2.5));
        world(left, edge);
        world(left.add(ahead.scale(near)), left.add(ahead.scale(far)));
        world(edge.add(ahead.scale(near)), edge.add(ahead.scale(far)));
        if (s.runway() > 0) {
            world(left.add(ahead.scale(near)), edge.add(ahead.scale(near)));
            world(left.add(ahead.scale(far)), edge.add(ahead.scale(far)));
        }
        if (!ap.onFinal(s)) {
            return;
        }
        // 降下角の線。接地点がこの線に重なる所が、ちょうどよい高さ
        float[] p = project(Vec3.directionFromRotation(s.slope() / 10F, yaw));
        if (p != null && inside(p)) {
            float[] t = tilt(yaw, -s.slope() / 10F);
            for (int k = -1; k <= 1; k += 2) {
                for (int i = 0; i < 4; i++) {
                    float a = k * (0.03F + i * 0.022F) * h, b = a + k * 0.013F * h;
                    line(p[0] + a * t[0], p[1] + a * t[1], p[0] + b * t[0], p[1] + b * t[1]);
                }
            }
            side(s.slopeText(), p[0] + 0.125F * h * t[0], p[1] + 0.125F * h * t[1], 1);
        }
        // 左右のずれ。点 1 つが 1.25 度。ひし形のある側にコースがある
        float dot = 0.035F * h, yy = cy + 0.125F * h;
        for (int i = -2; i <= 2; i++) {
            float k = i == 0 ? 0.008F * h : 0.003F * h;
            line(cx + i * dot, yy - k, cx + i * dot, yy + k);
        }
        diamond(cx - (float) Mth.clamp(ap.localizerAngle(s) / 1.25, -2, 2) * dot, yy);
        // 上下のずれ。点 1 つが降下角の 8 分の 1。ひし形のある側に降下の線がある
        float xx = cx + 0.31F * h;
        for (int i = -2; i <= 2; i++) {
            float k = i == 0 ? 0.008F * h : 0.003F * h;
            line(xx - k, cy + i * dot, xx + k, cy + i * dot);
        }
        diamond(xx, cy + (float) Mth.clamp(ap.glideAngle(s) / (s.slope() / 80.0), -2, 2) * dot);
        // 接地点からの高さと、機首を起こす合図
        float[] f = v.length() < 1 ? null : project(v.normalize());
        if (height < 20 && height > 0.05 && along < 300 && f != null) {
            float fy = Mth.clamp(f[1], cy - 0.27F * h, cy + 0.05F * h) + 0.04F * h;
            centered(height < 2 ? "FLARE" : String.format("%.0f", height), Mth.clamp(f[0], cx - 0.28F * h, cx + 0.28F * h), fy);
        }
    }

    private void diamond(float x, float y) {
        float k = 0.008F * h;
        line(x - k, y, x, y - k);
        line(x, y - k, x + k, y);
        line(x + k, y, x, y + k);
        line(x, y + k, x - k, y);
    }

    /** 視点から見た 2 点を結ぶ線。視点の後ろに回る分と、枠の外に出る分は描かない。 */
    private void world(Vec3 from, Vec3 to) {
        float[] last = null;
        for (int i = 0; i <= 12; i++) {
            Vec3 d = from.lerp(to, i / 12.0);
            float[] p = d.lengthSqr() < 0.01 ? null : project(d.normalize());
            if (p != null && !inside(p)) {
                p = null;
            }
            if (p != null && last != null) {
                line(last[0], last[1], p[0], p[1]);
            }
            last = p;
        }
    }

    /** 機首の向き。中央がへこんだ翼の形。視点を横に向けると一緒に外れていく。 */
    private void boresight(float yaw, float pitch, float roll) {
        float[] c = project(Vec3.directionFromRotation(-pitch, yaw));
        if (c == null) {
            return;
        }
        // 一人称ではカメラも機体と一緒に傾くので、水平線との差から画面上の傾きを求める
        float[] tilt = tilt(yaw, pitch);
        float r = roll * Mth.DEG_TO_RAD, cos = Mth.cos(r), sin = Mth.sin(r);
        float ux = tilt[0] * cos - tilt[1] * sin, uy = tilt[0] * sin + tilt[1] * cos;
        float a = 0.06F * h, b = 0.018F * h, d = 0.012F * h;
        float[][] p = {{-a, d / 2}, {-a, 0}, {-b, 0}, {0, d}, {b, 0}, {a, 0}, {a, d / 2}};
        for (int i = 1; i < p.length; i++) {
            line(c[0] + p[i - 1][0] * ux - p[i - 1][1] * uy, c[1] + p[i - 1][0] * uy + p[i - 1][1] * ux,
                  c[0] + p[i][0] * ux - p[i][1] * uy, c[1] + p[i][0] * uy + p[i][1] * ux);
        }
    }

    /** その仰角で水平な線の、画面上の向き（単位ベクトル）。 */
    private float[] tilt(float yaw, float pitch) {
        float[] l = project(Vec3.directionFromRotation(-pitch, yaw - 2)), r = project(Vec3.directionFromRotation(-pitch, yaw + 2));
        if (l == null || r == null) {
            return new float[]{1, 0};
        }
        float dx = r[0] - l[0], dy = r[1] - l[1], len = Math.max(1.0E-3F, Mth.sqrt(dx * dx + dy * dy));
        return new float[]{dx / len, dy / len};
    }

    private void pitchLadder(float yaw, float pitch) {
        for (int e = -80; e <= 80; e += PITCH_STEP / 2) {
            float[] p = project(Vec3.directionFromRotation(-e, yaw));
            if (p == null || e != 0 && Math.abs(e - pitch) > 17 || !inside(p)) {
                continue;
            }
            float[] t = tilt(yaw, e);
            if (e == 0) {
                horizon(yaw);
                continue;
            }
            boolean labeled = e % PITCH_STEP == 0;
            float in = 0.075F * h, out = labeled ? 0.125F * h : 0.095F * h;
            for (int s = -1; s <= 1; s += 2) {
                float step = (out - in) / 5;
                boolean dashed = e < 0 && labeled;
                for (int i = 0; i < 5; i += dashed ? 2 : 5) {
                    float from = s * (in + i * step), to = s * (dashed ? in + (i + 1) * step : out);
                    line(p[0] + from * t[0], p[1] + from * t[1], p[0] + to * t[0], p[1] + to * t[1]);
                }
                if (labeled) {
                    // 端の折れは水平線の側を向く
                    float x = p[0] + s * out * t[0], y = p[1] + s * out * t[1], k = Integer.signum(e) * 0.01F * h;
                    line(x, y, x - k * t[1], y + k * t[0]);
                    side(Integer.toString(e), x + s * 0.01F * h, y, s);
                }
            }
        }
    }

    private boolean inside(float[] p) {
        return Math.abs(p[0] - cx) < 0.3F * h && p[1] > cy - 0.27F * h && p[1] < cy + 0.1F * h;
    }

    /** 水平線と、その上の方位（10 度単位）。機体の傾きに合わせて傾く。 */
    private void horizon(float yaw) {
        float[] last = null;
        int first = Mth.floor((yaw - 60) / 5) * 5;
        for (int a = first; a <= yaw + 60; a += 5) {
            float[] p = project(Vec3.directionFromRotation(0, a));
            if (p == null || !inside(p)) {
                last = null;
                continue;
            }
            if (last != null) {
                line(last[0], last[1], p[0], p[1]);
            }
            last = p;
            line(p[0], p[1], p[0], p[1] - 0.008F * h);
            if (Math.floorMod(a, 10) == 0) {
                centered(String.format("%02d", Math.floorMod(a + 180, 360) / 10), p[0], p[1] - 0.024F * h);
            }
        }
    }

    /** 進行方向マーク。実際に進んでいる方向に重なる。枠の外に出るときは端で止める。 */
    private void flightPath(Vec3 v) {
        if (v.length() < 1) {
            return;
        }
        float[] p = project(v.normalize());
        if (p == null) {
            return;
        }
        float x = Mth.clamp(p[0], cx - 0.28F * h, cx + 0.28F * h), y = Mth.clamp(p[1], cy - 0.27F * h, cy + 0.13F * h);
        float r = 0.013F * h;
        for (int i = 0; i < 16; i++) {
            double a = Math.PI * i / 8, b = Math.PI * (i + 1) / 8;
            line(x + r * (float) Math.cos(a), y + r * (float) Math.sin(a), x + r * (float) Math.cos(b), y + r * (float) Math.sin(b));
        }
        line(x - 3 * r, y, x - r, y);
        line(x + r, y, x + 3 * r, y);
        line(x, y - r, x, y - 2 * r);
    }

    /** 縦の目盛り。side は数字を書く側（-1 = 左、1 = 右）。 */
    private void tape(float x, int side, double value, int min, String title, String footer, int bug) {
        float half = 0.19F * h, perUnit = half / 50, box = 0.021F * h;
        line(x, cy - half, x, cy + half);
        line(x, cy - half, x + side * 0.05F * h, cy - half);
        line(x, cy + half, x + side * 0.05F * h, cy + half);
        for (int n = Math.max(min, Mth.floor((value - 50) / 10) * 10); n <= value + 50; n += 10) {
            float y = cy + (float) (value - n) * perUnit;
            if (Math.abs(y - cy) > half - 0.012F * h || Math.abs(y - cy) < box + 0.012F * h) {
                continue;
            }
            line(x, y, x + side * 0.01F * h, y);
            if (Math.floorMod(n, 20) == 0) {
                side(Integer.toString(n), x + side * 0.018F * h, y, side);
            }
        }
        // 選んだ値の印。範囲の外なら端に付ける
        float by = Mth.clamp(cy + (float) (value - bug) * perUnit, cy - half, cy + half), bw = 0.012F * h;
        line(x, by, x - side * bw, by - bw);
        line(x - side * bw, by - bw, x - side * bw, by + bw);
        line(x - side * bw, by + bw, x, by);
        // 現在値の箱と、目盛りを指す三角
        float near = x + side * 0.016F * h, far = x + side * 0.085F * h;
        line(near, cy - box, far, cy - box);
        line(near, cy + box, far, cy + box);
        line(far, cy - box, far, cy + box);
        line(near, cy - box, near, cy - box / 2);
        line(near, cy + box, near, cy + box / 2);
        line(near, cy - box / 2, x, cy);
        line(near, cy + box / 2, x, cy);
        centered(Long.toString(Math.round(value)), (near + far) / 2 + side * 0.002F * h, cy);
        side(title, x + side * 0.004F * h, cy - half - 0.02F * h, side);
        side(footer, x + side * 0.004F * h, cy + half + 0.02F * h, side);
    }

    /** 下の方位盤。上が今の向き。 */
    private void compass(float heading, int selected, boolean active) {
        float r = 0.125F * h, top = cy + 0.19F * h, y0 = top + r;
        String label = String.format("%03d", Math.round(heading) % 360);
        float bw = textWidth(label) / 2 + 0.008F * h, by = top - 0.026F * h, bh = 0.016F * h;
        line(cx - bw, by - bh, cx + bw, by - bh);
        line(cx - bw, by - bh, cx - bw, by + bh);
        line(cx + bw, by - bh, cx + bw, by + bh);
        line(cx - bw, by + bh, cx - 0.008F * h, by + bh);
        line(cx + bw, by + bh, cx + 0.008F * h, by + bh);
        line(cx - 0.008F * h, by + bh, cx, top);
        line(cx + 0.008F * h, by + bh, cx, top);
        centered(label, cx, by);
        float bug = Mth.wrapDegrees(selected - heading);
        if (Math.abs(bug) <= 62) {
            float s1 = Mth.sin(bug * Mth.DEG_TO_RAD), c1 = Mth.cos(bug * Mth.DEG_TO_RAD), g = 0.012F * h;
            float px = cx + r * s1, py = y0 - r * c1, qx = cx + (r + g) * s1, qy = y0 - (r + g) * c1;
            line(px, py, qx + g * c1, qy + g * s1);
            line(px, py, qx - g * c1, qy - g * s1);
            line(qx + g * c1, qy + g * s1, qx - g * c1, qy - g * s1);
        }
        text((active ? "HDG " : "SEL ") + String.format("%03d", selected), cx + 0.15F * h, cy + 0.235F * h);
        for (int a = 0; a < 360; a += 10) {
            float rel = Mth.wrapDegrees(a - heading);
            if (Math.abs(rel) > 62) {
                continue;
            }
            float sin = Mth.sin(rel * Mth.DEG_TO_RAD), cos = Mth.cos(rel * Mth.DEG_TO_RAD);
            float in = r - (a % 30 == 0 ? 0.016F : 0.009F) * h;
            line(cx + r * sin, y0 - r * cos, cx + in * sin, y0 - in * cos);
            if (a % 30 == 0) {
                String name = switch (a) {
                    case 0 -> "N";
                    case 90 -> "E";
                    case 180 -> "S";
                    case 270 -> "W";
                    default -> Integer.toString(a / 10);
                };
                float at = r - 0.032F * h;
                centered(name, cx + at * sin, y0 - at * cos);
            }
        }
    }

    /** 方向を画面上の位置にする。後ろ側なら null。 */
    private float[] project(Vec3 direction) {
        Vector4f p = VIEW.transform(new Vector4f((float) direction.x * 100, (float) direction.y * 100, (float) direction.z * 100, 1));
        return p.w <= 0.01F ? null : new float[]{(p.x / p.w + 1) / 2 * w, (1 - p.y / p.w) / 2 * h};
    }

    private void line(float x1, float y1, float x2, float y2) {
        line(x1, y1, x2, y2, GREEN);
    }

    void line(float x1, float y1, float x2, float y2, int color) {
        float dx = x2 - x1, dy = y2 - y1, len = Mth.sqrt(dx * dx + dy * dy);
        if (len < 1.0E-3F) {
            return;
        }
        float ux = dx / len * line / 2, uy = dy / len * line / 2;
        // 角がつながるように、両端を線の太さの半分だけ伸ばす
        x1 -= ux;
        y1 -= uy;
        x2 += ux;
        y2 += uy;
        VertexConsumer buffer = graphics.bufferSource().getBuffer(RenderType.gui());
        Matrix4f m = graphics.pose().last().pose();
        buffer.addVertex(m, x1 + uy, y1 - ux, 0).setColor(color);
        buffer.addVertex(m, x1 - uy, y1 + ux, 0).setColor(color);
        buffer.addVertex(m, x2 - uy, y2 + ux, 0).setColor(color);
        buffer.addVertex(m, x2 + uy, y2 - ux, 0).setColor(color);
    }

    void fill(float x1, float y1, float x2, float y2, int color) {
        VertexConsumer buffer = graphics.bufferSource().getBuffer(RenderType.gui());
        Matrix4f m = graphics.pose().last().pose();
        buffer.addVertex(m, x1, y1, 0).setColor(color);
        buffer.addVertex(m, x1, y2, 0).setColor(color);
        buffer.addVertex(m, x2, y2, 0).setColor(color);
        buffer.addVertex(m, x2, y1, 0).setColor(color);
    }

    float textWidth(String s) {
        return (font.width(s) - 1) * textScale;
    }

    private void centered(String s, float x, float y) {
        text(s, x - textWidth(s) / 2, y);
    }

    private void side(String s, float x, float y, int side) {
        text(s, side < 0 ? x - textWidth(s) : x, y);
    }

    /** x は左端、y は文字の中央。 */
    private void text(String s, float x, float y) {
        text(s, x, y, GREEN);
    }

    void text(String s, float x, float y, int color) {
        PoseStack pose = graphics.pose();
        pose.pushPose();
        pose.translate(Math.round(x), Math.round(y - 3.5F * textScale), 0);
        pose.scale(textScale, textScale, 1);
        graphics.drawString(font, s, 0, 0, color, true);
        pose.popPose();
    }

    @EventBusSubscriber(modid = MiniBiplaneMod.MOD_ID, value = Dist.CLIENT)
    static final class GameEvents {
        @SubscribeEvent
        static void onTick(ClientTickEvent.Post event) {
            LocalPlayer player = Minecraft.getInstance().player;
            lastVelocity = velocity;
            velocity = player == null || !(player.getVehicle() instanceof MiniBiplaneEntity plane) ? Vec3.ZERO
                  : plane.position().subtract(plane.xo, plane.yo, plane.zo);
            if (velocity.lengthSqr() > 400) {
                // テレポート直後の跳ね上がりを出さない
                velocity = lastVelocity = Vec3.ZERO;
            }
        }

        @SubscribeEvent
        static void onRenderLevel(RenderLevelStageEvent event) {
            if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_LEVEL) {
                VIEW.set(event.getProjectionMatrix()).mul(event.getModelViewMatrix());
            }
        }
    }

    @EventBusSubscriber(modid = MiniBiplaneMod.MOD_ID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
    static final class ModEvents {
        @SubscribeEvent
        static void onRegisterLayers(RegisterGuiLayersEvent event) {
            event.registerAbove(VanillaGuiLayers.CROSSHAIR, ResourceLocation.fromNamespaceAndPath(MiniBiplaneMod.MOD_ID, "flight_hud"), FlightHud::render);
        }
    }
}
