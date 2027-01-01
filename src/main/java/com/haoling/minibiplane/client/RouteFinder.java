package com.haoling.minibiplane.client;

import com.haoling.minibiplane.ApproachPath;
import com.haoling.minibiplane.VorStation;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** VOR のつながりをたどって、行き先までのいちばん短い経路を探す。 */
final class RouteFinder {
    /** 地形のいちばん高い所から、これだけ上を飛ぶ。 */
    private static final int CLEARANCE = 8;
    /** 曲がり角でのふくらみも考えて、コースの左右をこの幅まで調べる。 */
    private static final int SIDE = 6;
    /** 出発する滑走路とみなす、ILS からの距離。 */
    private static final double ORIGIN = 100;

    /** route は通る順の VOR。altitude は全区間を越えられる高さ、unchecked は地形の分からない区間があるか。見つからなければ route は null で、from から to へ行けない。 */
    record Plan(@Nullable List<BlockPos> route, int altitude, boolean unchecked, @Nullable VorStation from, @Nullable VorStation to) {
    }

    private RouteFinder() {
    }

    /** 2 点の間を、まっすぐ飛んで越えられる高さ。まだ見ていない所が残っていれば UNCHECKED。 */
    static int survey(ClientLevel level, double x1, double z1, double x2, double z2) {
        double length = Math.max(1, Math.hypot(x2 - x1, z2 - z1)), dx = (x2 - x1) / length, dz = (z2 - z1) / length, top = -1000;
        for (int i = 0; i <= length; i++) {
            for (int c = -SIDE; c <= SIDE; c += 2) {
                double h = SurfaceMemory.height(level, Mth.floor(x1 + dx * i - dz * c), Mth.floor(z1 + dz * i + dx * c));
                if (h == SurfaceMemory.UNKNOWN) {
                    return VorStation.UNCHECKED;
                }
                top = Math.max(top, h);
            }
        }
        return (int) Math.ceil(top) + CLEARANCE;
    }

    /** 局から局への、越えられる高さ。今の地形が全部分かればそれを、だめなら、つないだときに調べた値を使う。 */
    static int altitude(ClientLevel level, VorStation a, VorStation b) {
        int seen = survey(level, a.pos().getX() + 0.5, a.pos().getZ() + 0.5, b.pos().getX() + 0.5, b.pos().getZ() + 0.5);
        VorStation.Link link = a.linkTo(b.pos());
        return seen != VorStation.UNCHECKED || link == null ? seen : link.altitude();
    }

    /** ils があればその滑走路へ、なければ vor へ。 */
    static Plan find(ClientLevel level, double x, double z, boolean onGround, @Nullable VorStation ils, @Nullable VorStation vor) {
        List<BlockPos> route = new ArrayList<>();
        List<VorStation> runways = VorClient.nearest(x, z, true), near = VorClient.nearest(x, z);
        if (onGround && !runways.isEmpty() && runways.getFirst().distance(x, z) <= ORIGIN) {
            runways.getFirst().sid().stream().filter(p -> VorClient.at(p) != null).forEach(route::add);
        }
        VorStation goal = vor;
        double gx = 0, gz = 0;
        if (ils != null) {
            ApproachPath path = ApproachPath.of(ils, VorClient::at);
            goal = path.curved() ? VorClient.at(path.first()) : null;
            gx = path.x(path.length(), 0);
            gz = path.z(path.length(), 0);
        }
        VorStation start = !route.isEmpty() ? VorClient.at(route.getLast()) : near.isEmpty() ? null : near.getFirst();
        if (start == null) {
            return new Plan(List.of(), VorStation.UNCHECKED, true, null, null);
        }
        Map<BlockPos, Double> cost = new HashMap<>();
        Map<BlockPos, BlockPos> before = new HashMap<>();
        walk(start, cost, before);
        if (goal == null) {
            // 進入経路の無い滑走路へは、進入コースの入口にいちばん近い VOR まで行く
            for (VorStation s : VorClient.nearest(gx, gz)) {
                if (cost.containsKey(s.pos())) {
                    goal = s;
                    break;
                }
            }
        }
        if (goal == null || !cost.containsKey(goal.pos())) {
            return new Plan(null, VorStation.UNCHECKED, true, start, goal);
        }
        List<BlockPos> way = new ArrayList<>();
        for (BlockPos p = goal.pos(); p != null; p = before.get(p)) {
            way.add(p);
        }
        Collections.reverse(way);
        route.addAll(route.isEmpty() ? way : way.subList(1, way.size()));

        VorStation first = VorClient.at(route.getFirst());
        int highest = survey(level, x, z, first.pos().getX() + 0.5, first.pos().getZ() + 0.5);
        boolean unchecked = highest == VorStation.UNCHECKED;
        for (int i = 1; i < route.size(); i++) {
            int a = altitude(level, VorClient.at(route.get(i - 1)), VorClient.at(route.get(i)));
            unchecked |= a == VorStation.UNCHECKED;
            highest = Math.max(highest, a);
        }
        return new Plan(route, highest, unchecked, start, goal);
    }

    /** start から行ける局すべてへの、いちばん短い道のり。 */
    private static void walk(VorStation start, Map<BlockPos, Double> cost, Map<BlockPos, BlockPos> before) {
        Set<BlockPos> done = new HashSet<>();
        cost.put(start.pos(), 0.0);
        while (true) {
            BlockPos at = null;
            for (Map.Entry<BlockPos, Double> e : cost.entrySet()) {
                if (!done.contains(e.getKey()) && (at == null || e.getValue() < cost.get(at))) {
                    at = e.getKey();
                }
            }
            if (at == null) {
                return;
            }
            done.add(at);
            VorStation s = VorClient.at(at);
            for (VorStation.Link l : s.links()) {
                VorStation n = VorClient.at(l.to());
                if (n == null) {
                    continue;
                }
                double c = cost.get(at) + n.distance(s.pos().getX() + 0.5, s.pos().getZ() + 0.5);
                if (c < cost.getOrDefault(l.to(), Double.MAX_VALUE)) {
                    cost.put(l.to(), c);
                    before.put(l.to(), at);
                }
            }
        }
    }
}
