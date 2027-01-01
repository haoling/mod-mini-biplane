package com.haoling.minibiplane.client;

import com.haoling.minibiplane.ApproachPath;
import com.haoling.minibiplane.MiniBiplaneEntity;
import com.haoling.minibiplane.VorStation;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * 画面右下の地図。B787 の航法画面のように、経路と局を線と記号だけで描く。
 * 飛行中は進む向きが上で、次の行き先が入る広さ。操作パネルを開いている間は北が上で、経路全体が入る広さになる。
 */
final class RouteMap {
    private static final int BACK = 0xA0000000, FRAME = 0xFF5A6068, WHITE = 0xFFE8E8E8, ACTIVE = 0xFFFF60FF, STATION = 0xFF50D8F0, DIM = 0xFF8A9098, GREEN = 0xFF40FF70;
    private static final int[] RANGES = {125, 250, 500, 1000, 2000, 4000, 8000, 16000, 32000};

    /** パネルの MAP ボタンで切り替える。 */
    static boolean shown = true;

    private final FlightHud hud;
    private final Autopilot ap;
    private final float left, top, size, unit;
    private final double planeX, planeZ;
    /** 地図の基準点と、その画面上の位置。scale は 1 ブロックあたりのピクセル。 */
    private double baseX, baseZ;
    private float baseU, baseV, turn;
    private double scale;

    private RouteMap(FlightHud hud, Autopilot ap, float left, float top, float size, float unit, double planeX, double planeZ) {
        this.hud = hud;
        this.ap = ap;
        this.left = left;
        this.top = top;
        this.size = size;
        this.unit = unit;
        this.planeX = planeX;
        this.planeZ = planeZ;
    }

    static void draw(FlightHud hud, MiniBiplaneEntity plane, Autopilot ap, float w, float h, float partial, float heading) {
        // 計器の外側に入る大きさにする。横幅の狭い画面では出さない
        float margin = 0.015f * h, size = Math.min(0.36f * h, w / 2 - 0.5f * h - margin);
        if (!shown || size < 0.2f * h) {
            return;
        }
        double x = Mth.lerp(partial, plane.xo, plane.getX()), z = Mth.lerp(partial, plane.zo, plane.getZ());
        new RouteMap(hud, ap, w - margin - size, h - margin - size, size, h, x, z).draw(plane, heading, Minecraft.getInstance().screen instanceof PanelScreen);
    }

    private void draw(MiniBiplaneEntity plane, float heading, boolean plan) {
        hud.fill(left, top, left + size, top + size, BACK);
        List<VorStation> route = new ArrayList<>();
        for (BlockPos p : ap.route) {
            VorStation s = VorClient.at(p);
            if (s != null) {
                route.add(s);
            }
        }
        VorStation ils = ap.ilsStation();
        String label = plan ? layoutPlan(route, ils) : layoutTrack(route, ils, heading);

        if (plan) {
            for (VorStation s : VorClient.nearest(planeX, planeZ)) {
                for (VorStation.Link l : s.links()) {
                    VorStation n = VorClient.at(l.to());
                    if (n != null && s.pos().compareTo(n.pos()) < 0) {
                        segment(s.pos().getX() + 0.5, s.pos().getZ() + 0.5, n.pos().getX() + 0.5, n.pos().getZ() + 0.5, FRAME);
                    }
                }
            }
        }
        for (VorStation s : VorClient.nearest(planeX, planeZ, true)) {
            runway(s, s == ils || s.equals(ils) ? WHITE : DIM);
        }
        // 経路。今の区間は紫、その先は白
        double fromX = planeX, fromZ = planeZ, total = 0;
        for (int i = 0; i < route.size(); i++) {
            VorStation s = route.get(i);
            double x = s.pos().getX() + 0.5, z = s.pos().getZ() + 0.5;
            if (!(i == 0 && ap.holding)) {
                segment(fromX, fromZ, x, z, i == 0 ? ACTIVE : WHITE);
                total += Math.hypot(x - fromX, z - fromZ);
            }
            fromX = x;
            fromZ = z;
        }
        for (VorStation s : VorClient.nearest(planeX, planeZ)) {
            int order = route.indexOf(s);
            station(s, order == 0 ? ACTIVE : order > 0 ? WHITE : STATION);
        }
        plane(plan ? heading : 0);

        hud.line(left, top, left + size, top, FRAME);
        hud.line(left, top + size, left + size, top + size, FRAME);
        hud.line(left, top, left, top + size, FRAME);
        hud.line(left + size, top, left + size, top + size, FRAME);
        float pad = 0.012f * unit, row = 0.017f * unit;
        hud.text(label, left + pad, top + row, GREEN);
        if (!route.isEmpty() && !ap.holding) {
            // 経路の終わりまでの距離と、今の速さでかかる時間
            double speed = plane.getDeltaMovement().horizontalDistance() * 20;
            String time = speed < 2 ? "" : "  " + (int) Math.ceil(total / speed / 60) + "min";
            hud.text("TOTAL " + Math.round(total) + "m" + time, left + pad, top + size - row, GREEN);
        }
    }

    /** 進む向きが上。上の端までの距離を返す。 */
    private String layoutTrack(List<VorStation> route, VorStation ils, float heading) {
        baseX = planeX;
        baseZ = planeZ;
        baseU = left + size / 2;
        baseV = top + size * 0.72f;
        turn = heading;
        List<VorStation> near = VorClient.nearest(planeX, planeZ);
        VorStation target = ap.approach && ils != null && (ap.localizer || !ap.nav) || route.isEmpty() && ils != null ? ils
                : !route.isEmpty() ? route.getFirst() : near.isEmpty() ? null : near.getFirst();
        double distance = target == null ? 0 : target.distance(planeX, planeZ) * 1.15;
        int range = RANGES[RANGES.length - 1];
        for (int r : RANGES) {
            if (r >= distance) {
                range = r;
                break;
            }
        }
        scale = size * 0.62 / range;
        // 半分と全部の距離の弧
        for (int k = 1; k <= 2; k++) {
            float r = size * 0.31f * k;
            for (int a = -60; a < 60; a += 6) {
                double p = Math.toRadians(a), q = Math.toRadians(a + 3);
                clipped(baseU + r * (float) Math.sin(p), baseV - r * (float) Math.cos(p), baseU + r * (float) Math.sin(q), baseV - r * (float) Math.cos(q), DIM);
            }
        }
        return range + "m";
    }

    /** 北が上で、機体と経路と選んだ ILS が全部入る。 */
    private String layoutPlan(List<VorStation> route, VorStation ils) {
        List<VorStation> all = new ArrayList<>(route);
        if (ils != null) {
            all.add(ils);
            ils.star().stream().map(VorClient::at).filter(Objects::nonNull).forEach(all::add);
        }
        if (all.isEmpty()) {
            VorClient.nearest(planeX, planeZ).stream().limit(3).forEach(all::add);
        }
        double x0 = planeX, x1 = planeX, z0 = planeZ, z1 = planeZ;
        for (VorStation s : all) {
            x0 = Math.min(x0, s.pos().getX());
            x1 = Math.max(x1, s.pos().getX());
            z0 = Math.min(z0, s.pos().getZ());
            z1 = Math.max(z1, s.pos().getZ());
        }
        baseX = (x0 + x1) / 2;
        baseZ = (z0 + z1) / 2;
        baseU = left + size / 2;
        baseV = top + size / 2;
        turn = 0;
        scale = size * 0.72 / Math.max(150, Math.max(x1 - x0, z1 - z0));
        return "PLAN  N";
    }

    private float[] at(double x, double z) {
        double a = Math.toRadians(turn), dx = (x - baseX) * scale, dz = (z - baseZ) * scale;
        return new float[]{baseU + (float) (dx * Math.cos(a) + dz * Math.sin(a)), baseV + (float) (-dx * Math.sin(a) + dz * Math.cos(a))};
    }

    private boolean inside(float[] p, float margin) {
        return p[0] > left + margin && p[0] < left + size - margin && p[1] > top + margin && p[1] < top + size - margin;
    }

    private void segment(double x1, double z1, double x2, double z2, int color) {
        float[] a = at(x1, z1), b = at(x2, z2);
        clipped(a[0], a[1], b[0], b[1], color);
    }

    /** 枠の中に入る分だけ描く。 */
    private void clipped(float x1, float y1, float x2, float y2, int color) {
        float dx = x2 - x1, dy = y2 - y1, t0 = 0, t1 = 1;
        float[] p = {-dx, dx, -dy, dy}, q = {x1 - left, left + size - x1, y1 - top, top + size - y1};
        for (int i = 0; i < 4; i++) {
            if (Math.abs(p[i]) < 1.0E-4f) {
                if (q[i] < 0) {
                    return;
                }
            } else if (p[i] < 0) {
                t0 = Math.max(t0, q[i] / p[i]);
            } else {
                t1 = Math.min(t1, q[i] / p[i]);
            }
        }
        if (t0 < t1) {
            hud.line(x1 + t0 * dx, y1 + t0 * dy, x1 + t1 * dx, y1 + t1 * dy, color);
        }
    }

    private void station(VorStation s, int color) {
        float[] p = at(s.pos().getX() + 0.5, s.pos().getZ() + 0.5);
        float r = 0.009f * unit;
        if (!inside(p, r)) {
            return;
        }
        for (int i = 0; i < 6; i++) {
            double a = Math.PI * i / 3, b = Math.PI * (i + 1) / 3;
            hud.line(p[0] + r * (float) Math.cos(a), p[1] + r * (float) Math.sin(a), p[0] + r * (float) Math.cos(b), p[1] + r * (float) Math.sin(b), color);
        }
        name(s.name(), p, r, color);
    }

    /** 記号の右に書く。はみ出すときは左。上下の文字の行には重ねない。 */
    private void name(String text, float[] p, float r, int color) {
        if (p[1] < top + 0.035f * unit || p[1] > top + size - 0.035f * unit) {
            return;
        }
        float w = hud.textWidth(text), gap = r + 0.006f * unit;
        float x = p[0] + gap + w < left + size - 0.005f * unit ? p[0] + gap : p[0] - gap - w;
        if (x > left) {
            hud.text(text, x, p[1], color);
        }
    }

    /** 滑走路と、進入コース。 */
    private void runway(VorStation s, int color) {
        double a = Math.toRadians(s.course()), sin = Math.sin(a), cos = Math.cos(a), x = s.pos().getX() + 0.5, z = s.pos().getZ() + 0.5;
        ApproachPath path = color == WHITE ? ap.path(s) : ApproachPath.of(s, VorClient::at);
        for (int i = 0; i < path.length(); i += 30) {
            // 曲がる所も崩れないよう、15 ブロックの破線を半分に分けて描く
            for (int j = i; j < i + 15 && j < path.length(); j += 5) {
                segment(path.x(j, 0), path.z(j, 0), path.x(j + 5, 0), path.z(j + 5, 0), color);
            }
        }
        // 縮めると見えなくなるので、滑走路は最低限の大きさで描く
        double length = Math.max(s.runway() == 0 ? 40 : s.runway(), 0.03 * unit / scale), side = Math.max(2.5, 0.004 * unit / scale);
        double nx = x + sin * 12, nz = z - cos * 12, fx = nx - sin * length, fz = nz + cos * length;
        segment(nx + cos * side, nz + sin * side, fx + cos * side, fz + sin * side, color);
        segment(nx - cos * side, nz - sin * side, fx - cos * side, fz - sin * side, color);
        float[] p = at(x, z);
        if (color == WHITE && inside(p, 0)) {
            name(s.name(), p, 0.012f * unit, color);
        }
    }

    private void plane(float heading) {
        float[] p = at(planeX, planeZ);
        double a = Math.toRadians(heading);
        float r = 0.013f * unit, sin = (float) Math.sin(a), cos = (float) Math.cos(a);
        float[][] shape = {{0, -r}, {0.7f * r, r}, {-0.7f * r, r}};
        for (int i = 0; i < 3; i++) {
            float[] m = shape[i], n = shape[(i + 1) % 3];
            clipped(p[0] + m[0] * cos - m[1] * sin, p[1] + m[0] * sin + m[1] * cos, p[0] + n[0] * cos - n[1] * sin, p[1] + n[0] * sin + n[1] * cos, WHITE);
        }
    }
}
