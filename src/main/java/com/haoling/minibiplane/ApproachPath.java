package com.haoling.minibiplane;

import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * 接地点までの進入コース。進入経路の VOR を順に通り、滑走路の延長線上の角で最後に曲がって、まっすぐ降りる。
 * 角は丸める。高さは、道のりに沿って一定の降下角で下がる。位置はすべて、接地点までの残りの道のりで表す。
 */
public final class ApproachPath {
    /** 角の丸みの半径。これより小さくなる角は、きつすぎるとみなす。 */
    private static final double RADIUS = 30, TIGHT = 18;
    /** 経路の VOR が無いときの長さ。 */
    public static final int STRAIGHT_LENGTH = 300;

    private final VorStation ils;
    private final BlockPos first;
    /** 残りの道のり 1 ブロックごとの場所と、飛ぶ向き。 */
    private final double[] x, z, dx, dz;
    private final double straight;
    /** 経路の VOR と、そこを通るときの残りの道のり。 */
    private final List<Pass> passes = new ArrayList<>();
    private boolean tight;

    public record Pass(BlockPos vor, double left) {
    }

    private ApproachPath(VorStation ils, List<BlockPos> star) {
        this.ils = ils;
        first = star.isEmpty() ? null : star.getFirst();
        double a = Math.toRadians(ils.course()), tx = ils.pos().getX() + 0.5, tz = ils.pos().getZ() + 0.5;
        double corner = star.isEmpty() ? STRAIGHT_LENGTH : ils.straight();
        List<double[]> corners = new ArrayList<>();
        star.forEach(p -> corners.add(new double[]{p.getX() + 0.5, p.getZ() + 0.5}));
        corners.add(new double[]{tx + Math.sin(a) * corner, tz - Math.cos(a) * corner});
        corners.add(new double[]{tx, tz});

        List<double[]> points = new ArrayList<>();
        points.add(corners.getFirst());
        double cut = 0;
        int[] middle = new int[star.size()];
        for (int i = 1; i < corners.size() - 1; i++) {
            int before = points.size();
            cut = round(points, corners.get(i - 1), corners.get(i), corners.get(i + 1), i == corners.size() - 2);
            if (i < middle.length) {
                middle[i] = Math.min((before + points.size()) / 2, points.size() - 1);
            }
        }
        points.add(corners.getLast());
        straight = corner - cut;

        double total = 0;
        for (int i = 1; i < points.size(); i++) {
            total += distance(points.get(i - 1), points.get(i));
        }
        int n = Math.max(1, (int) total);
        double rest = total;
        for (int i = 0, at = 0; i < middle.length; i++) {
            for (; at < middle[i]; at++) {
                rest -= distance(points.get(at), points.get(at + 1));
            }
            passes.add(new Pass(star.get(i), Math.min(rest, n)));
        }
        x = new double[n + 1];
        z = new double[n + 1];
        dx = new double[n + 1];
        dz = new double[n + 1];
        // 接地点からさかのぼって、1 ブロックごとに拾う
        int k = points.size() - 1;
        double done = 0;
        for (int i = 0; i <= n; i++) {
            while (k > 1 && i > done + distance(points.get(k), points.get(k - 1))) {
                done += distance(points.get(k), points.get(k - 1));
                k--;
            }
            double[] p = points.get(k), q = points.get(k - 1);
            double length = Math.max(1.0E-6, distance(p, q)), t = (i - done) / length;
            x[i] = p[0] + (q[0] - p[0]) * t;
            z[i] = p[1] + (q[1] - p[1]) * t;
            dx[i] = (p[0] - q[0]) / length;
            dz[i] = (p[1] - q[1]) / length;
        }
    }

    /** 壊された VOR は飛ばす。 */
    public static ApproachPath of(VorStation ils, Function<BlockPos, VorStation> stations) {
        return new ApproachPath(ils, ils.star().stream().filter(p -> stations.apply(p) != null).toList());
    }

    /** b の角を丸めて points に足す。角から丸みの端までの長さを返す。 */
    private double round(List<double[]> points, double[] a, double[] b, double[] c, boolean last) {
        double in = distance(a, b), out = distance(b, c);
        if (in < 1 || out < 1) {
            return 0;
        }
        double ux = (b[0] - a[0]) / in, uz = (b[1] - a[1]) / in, vx = (c[0] - b[0]) / out, vz = (c[1] - b[1]) / out;
        double turn = Math.acos(Mth.clamp(ux * vx + uz * vz, -1, 1));
        if (turn < 0.02) {
            points.add(b);
            return 0;
        }
        double half = Math.tan(Math.min(turn, 3.1) / 2);
        // 最後の角のあとは、まっすぐの区間を 50 ブロック残す
        double cut = Math.min(RADIUS * half, Math.min(in * 0.48, last ? out - 50 : out * 0.48)), radius = cut / half;
        tight |= radius < TIGHT;
        double side = Math.signum(ux * vz - uz * vx), sx = b[0] - ux * cut, sz = b[1] - uz * cut;
        int steps = Math.max(2, (int) Math.ceil(radius * turn / 3));
        for (int i = 0; i <= steps; i++) {
            double t = turn * i / steps, forward = radius * Math.sin(t), across = side * radius * (1 - Math.cos(t));
            points.add(new double[]{sx + ux * forward - uz * across, sz + uz * forward + ux * across});
        }
        return cut;
    }

    private static double distance(double[] a, double[] b) {
        return Math.hypot(a[0] - b[0], a[1] - b[1]);
    }

    /** 進入経路の最初の VOR。まっすぐ入るだけなら null。 */
    public BlockPos first() {
        return first;
    }

    public List<Pass> passes() {
        return passes;
    }

    public boolean curved() {
        return first != null;
    }

    /** 曲がりきれそうにない角があるか。 */
    public boolean tight() {
        return tight;
    }

    public int length() {
        return x.length - 1;
    }

    /** 最後の角を曲がり終えてからの、まっすぐな区間の長さ。 */
    public double straight() {
        return straight;
    }

    /** 残り left の所から、右へ side ブロックの場所。 */
    public double x(double left, double side) {
        int i = index(left);
        return x[i] + (i - left) * dx[i] - dz[i] * side;
    }

    public double z(double left, double side) {
        int i = index(left);
        return z[i] + (i - left) * dz[i] + dx[i] * side;
    }

    public double y(double left) {
        return ils.pos().getY() + left * ils.slopeTan();
    }

    public float yaw(double left) {
        int i = index(left);
        return (float) Math.toDegrees(Math.atan2(-dx[i], dz[i]));
    }

    private int index(double left) {
        return Mth.clamp((int) Math.round(left), 0, length());
    }

    /** (px, pz) にいちばん近い所の、残りの道のり。前回の near の近くだけを探すので、コースが交わっていても飛ばない。 */
    public double locate(double px, double pz, double near) {
        int best = index(near);
        double min = Double.MAX_VALUE;
        for (int i = index(near - 20); i <= index(near + 20); i++) {
            double d = Math.hypot(px - x[i], pz - z[i]);
            if (d < min) {
                min = d;
                best = i;
            }
        }
        return best - ((px - x[best]) * dx[best] + (pz - z[best]) * dz[best]);
    }

    /** 残り left の所のコースから、右に何ブロックずれているか。 */
    public double cross(double px, double pz, double left) {
        int i = index(left);
        return -(px - x[i]) * dz[i] + (pz - z[i]) * dx[i];
    }
}
