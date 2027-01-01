package com.haoling.minibiplane.client;

import com.haoling.minibiplane.ApproachPath;
import com.haoling.minibiplane.MiniBiplaneEntity;
import immersive_aircraft.client.AircraftInput;
import immersive_aircraft.client.KeyBindings;
import immersive_aircraft.item.upgrade.VehicleStat;
import com.haoling.minibiplane.StopLineBlock;
import com.haoling.minibiplane.VorStation;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 速度・方位・高度を保つオートパイロットと自動離陸。操縦者のクライアントだけで動く。 */
public final class Autopilot {
    /** 秒速（ブロック）から、実機の大きさに直した時速への換算。1 ブロック = 約 7.7 m（雲の 130 ブロックを 1,000 m とみなす）。 */
    public static final double KMH = 1000.0 / 130.0 * 3.6;
    public static final int MIN_SPEED = 110, MAX_SPEED = 150;
    public static final int MIN_ALTITUDE = -64, MAX_ALTITUDE = 400, CRUISE = 120;

    /** 自動操縦の旋回の強さ。1 が手動の最大。 */
    private static final float MAX_TURN = 0.25f;
    /** 上昇・降下の速さの上限（ブロック/秒）。 */
    private static final double MAX_CLIMB = 1.0, MAX_DESCENT = 1.5;

    /** この距離まで近づいたら、局の上を通ったとみなして次へ向かう。 */
    private static final double PASS_DISTANCE = 12;
    /** 最後の局の周りを回る半径。 */
    private static final double HOLD_RADIUS = 40;

    private static Autopilot current;

    private final MiniBiplaneEntity plane;
    public int speed = MAX_SPEED, heading, altitude = CRUISE;
    public boolean holdSpeed, holdHeading, holdAltitude, takeoff;
    public float inputX, inputY, inputZ;

    /** 順に向かう局の場所。先頭が今の行き先。 */
    public final List<BlockPos> route = new ArrayList<>();
    /** nav: 局へ向かって飛ぶ。holding: 最後の局の周りを回っている。 */
    public boolean nav, holding;
    /** 今の区間のコース（yaw）。局を受信できない間は、この向きに飛ぶ。 */
    private float legYaw;
    /** 今の区間の出発点の局。経路の最初の区間なら null。 */
    @Nullable
    private BlockPos passed;
    /** 経路の、局から局への区間ごとの越えられる高さ。経路が変わるまで使い回す。 */
    private final Map<List<BlockPos>, Integer> floors = new HashMap<>();
    /** 地上で APP を入れてある。離陸と同時に進入の待機に入る。 */
    public boolean armed;

    /** 選んだ ILS。HUD の案内は、選ぶだけで出る。 */
    @Nullable
    public BlockPos ils;
    /** approach: ILS へ自動で進入する。localizer / glide: コース・降下角に乗った。rollout: 接地して減速中。 */
    public boolean approach, localizer, glide, flare, rollout;
    /** 進入経路の、曲がるコースの上を飛んでいる。left は接地点までの残りの道のり。 */
    private boolean curving;
    private double left;
    private ApproachPath path;
    private VorStation pathFor;
    /** 進入の速さ。 */
    private static final int APPROACH_SPEED = 120;
    /** 接地点からこれより低くなったら、降下をゆるめる。 */
    private static final double FLARE_HEIGHT = 2;

    /** 着陸後に走っていく停止線の、接地点からの距離。無ければ NaN。 */
    private double stopAt = Double.NaN;
    /** 停止線を探す距離と、線まで走る速さ・減速（ブロック/秒）。 */
    private static final int STOP_SEARCH = 200;
    private static final double ROLL_SPEED = 2.5, ROLL_DECELERATION = 1, MAX_ROLL_DECELERATION = 3;

    private float takeoffYaw;
    private double takeoffY;
    private double trim;
    private float throttle;
    /** 計算した推力と実際に要る推力のずれ。 */
    private double throttleTrim;

    private Autopilot(MiniBiplaneEntity plane) {
        this.plane = plane;
        heading = currentHeading();
    }

    /** 乗り換えたら、選んだ値も含めて初めから。 */
    public static Autopilot of(MiniBiplaneEntity plane) {
        if (current == null || current.plane != plane) {
            current = new Autopilot(plane);
        }
        return current;
    }

    static void reset() {
        current = null;
    }

    public boolean engaged() {
        return holdSpeed || holdHeading || holdAltitude;
    }

    public int currentHeading() {
        return Math.floorMod(Math.round(plane.getYRot() + 180), 360);
    }

    public int currentAltitude() {
        return Mth.clamp((int) Math.round(plane.getY()), MIN_ALTITUDE, MAX_ALTITUDE);
    }

    public int currentSpeed() {
        return Mth.clamp((int) Math.round(plane.getDeltaMovement().length() * 20 * KMH), MIN_SPEED, MAX_SPEED);
    }

    public void toggleSpeed() {
        holdSpeed = !holdSpeed;
        throttle = plane.getEngineTarget();
        throttleTrim = 0;
    }

    public void toggleHeading() {
        // 局へ向かっているときは、今の向きを保つ飛び方に替える
        holdHeading = nav || approach || !holdHeading;
        nav = false;
        cancelApproach();
        takeoff = false;
    }

    public void toggleAltitude() {
        holdAltitude = approach || !holdAltitude;
        cancelApproach();
        takeoff = false;
        trim = 0;
    }

    /** A/P ボタン。入れるときは、今の方位と高度を保つ。 */
    public void toggleAll() {
        if (engaged()) {
            disengage();
            return;
        }
        heading = currentHeading();
        altitude = currentAltitude();
        nav = false;
        holdSpeed = holdHeading = holdAltitude = true;
        throttle = plane.getEngineTarget();
        throttleTrim = 0;
        trim = 0;
    }

    public void disengage() {
        holdSpeed = holdHeading = holdAltitude = takeoff = nav = armed = false;
        cancelApproach();
    }

    private void cancelApproach() {
        approach = localizer = glide = flare = rollout = curving = false;
        stopAt = Double.NaN;
    }

    @Nullable
    public VorStation ilsStation() {
        return ils == null ? null : VorClient.at(ils);
    }

    /** 選んだ ILS の進入コース。局の一覧が届くたびに作り直す。 */
    ApproachPath path(VorStation s) {
        if (pathFor != s) {
            pathFor = s;
            path = ApproachPath.of(s, VorClient::at);
        }
        return path;
    }

    /** 接地点までの道のり。 */
    private double remaining(VorStation s) {
        return curving ? left : s.along(plane.getX(), plane.getZ());
    }

    private double cross(VorStation s) {
        return curving ? path(s).cross(plane.getX(), plane.getZ(), left) : s.cross(plane.getX(), plane.getZ());
    }

    /** 降下の線より何ブロック高いか。 */
    private double above(VorStation s) {
        return plane.getY() - s.pos().getY() - remaining(s) * s.slopeTan();
    }

    /** 進入コースから何度ずれているか。右にいれば正。曲がるコースでは、5 ブロックを計器の点 1 つ分とする。 */
    public double localizerAngle(VorStation s) {
        if (curving) {
            return cross(s) / 4;
        }
        return Math.toDegrees(Math.atan2(s.cross(plane.getX(), plane.getZ()), s.along(plane.getX(), plane.getZ())));
    }

    /** 接地点から見上げた機体の角度と、降下角との差。高すぎれば正。 */
    public double glideAngle(VorStation s) {
        if (curving) {
            return above(s) / 3 * s.slope() / 80.0;
        }
        double along = Math.max(5, s.along(plane.getX(), plane.getZ()));
        return Math.toDegrees(Math.atan2(plane.getY() - s.pos().getY(), along)) - s.slope() / 10.0;
    }

    /** 接地点の手前で、コースの電波が届く扇形（左右 35 度）の中にいるか。 */
    public boolean onFinal(VorStation s) {
        return curving || received(s) && s.along(plane.getX(), plane.getZ()) > 0 && Math.abs(localizerAngle(s)) <= 35;
    }

    /** APP ボタン。経路があれば最後の局まで飛んでから、なければすぐに進入を始める。 */
    public void toggleApproach() {
        if (approach) {
            cancelApproach();
            heading = currentHeading();
            altitude = currentAltitude();
            return;
        }
        VorStation s = ilsStation();
        if (s == null) {
            armed = false;
            return;
        }
        if (plane.onGround() && !takeoff) {
            armed = !armed;
            return;
        }
        armed = false;
        if (!nav && !holdHeading) {
            heading = currentHeading();
        }
        if (!holdAltitude) {
            altitude = currentAltitude();
        }
        altitude = Math.max(altitude, s.pos().getY() + 15);
        if (!holdSpeed) {
            toggleSpeed();
        }
        trim = holdAltitude ? trim : 0;
        approach = holdHeading = holdAltitude = true;
    }

    /** 進入中の向き。コースから離れていれば、まず滑走路の手前の点へ回り込む。まだ始めないときは null。 */
    @Nullable
    private Float approachYaw(VorStation s) {
        double x = plane.getX(), z = plane.getZ();
        ApproachPath p = path(s);
        if (!localizer && p.curved()) {
            VorStation first = VorClient.at(p.first());
            if (first == null || !received(first) || nav && !holding) {
                return null;
            }
            nav = holding = false;
            if (first.distance(x, z) > 15) {
                return first.yawFrom(x, z);
            }
            localizer = curving = true;
            left = p.length();
            speed = Math.min(speed, APPROACH_SPEED);
        }
        if (curving) {
            left = p.locate(x, z, left);
            if (p.curved() && left > p.straight()) {
                // 曲がり始めが遅れないよう、1 秒半ほど先の向きに合わせる
                return p.yaw(left - 7) - (float) Mth.clamp(Math.toDegrees(Math.atan2(cross(s), 15)), -45, 45);
            }
            curving = false;
        }
        if (!localizer) {
            if (!received(s) || nav && !holding) {
                return null;
            }
            nav = holding = false;
            double along = s.along(x, z), cross = s.cross(x, z);
            // 今の高さから降下角に乗れて、向きを合わせる余裕もある距離
            double need = Mth.clamp((plane.getY() - s.pos().getY()) / s.slopeTan() + 60, 120, VorStation.ILS_RANGE - 100);
            double a = Math.toRadians(s.course());
            double dx = s.pos().getX() + 0.5 + Math.sin(a) * need - x, dz = s.pos().getZ() + 0.5 - Math.cos(a) * need - z;
            if (Math.hypot(dx, dz) < 15 || along > need - 20 && Math.abs(cross) < along * 0.5) {
                localizer = true;
            } else {
                return (float) Math.toDegrees(Math.atan2(-dx, dz));
            }
        }
        return s.course() - (float) Mth.clamp(Math.toDegrees(Math.atan2(s.cross(x, z), 20)), -45, 45);
    }

    /** 降下角に乗せる。乗るまでは選んだ高度のまま。ずれが大きいまま近づいたら、やめて上昇する。 */
    private void trackGlide(VorStation s) {
        double along = remaining(s), height = plane.getY() - s.pos().getY(), off = above(s), cross = Math.abs(cross(s));
        if (!glide && localizer && cross < 5 && off > -0.5) {
            glide = true;
            speed = Math.min(speed, APPROACH_SPEED);
        }
        if (glide && height < FLARE_HEIGHT) {
            flare = true;
            speed = MIN_SPEED;
        }
        if (localizer && !curving && !flare && along < 30 && (!glide || Math.abs(off) > 2 || cross > 2)) {
            cancelApproach();
            speed = MAX_SPEED;
            heading = Math.floorMod(s.course() + 180, 360);
            // 進入経路があるのは山の近くなので、選んであった高度まで上がる
            altitude = Mth.clamp(path(s).curved() ? Math.max(altitude, s.pos().getY() + 30) : s.pos().getY() + 30, MIN_ALTITUDE, MAX_ALTITUDE);
            message("minibiplane.go_around");
        }
    }

    private static void message(String key) {
        Minecraft.getInstance().gui.setOverlayMessage(Component.translatable(key), false);
    }

    /** 今の行き先。無ければ null。 */
    @Nullable
    public VorStation station() {
        return route.isEmpty() ? null : VorClient.at(route.getFirst());
    }

    public boolean received(VorStation station) {
        return station.receivedAt(plane.getX(), plane.getY(), plane.getZ());
    }

    /** 今のコースに対して、局が何度ずれて見えるか。右にずれていれば正。 */
    public float deviation(VorStation station) {
        return Mth.wrapDegrees(station.yawFrom(plane.getX(), plane.getZ()) - legYaw);
    }

    public void addToRoute(VorStation station) {
        if (route.isEmpty() || !route.getLast().equals(station.pos())) {
            route.add(station.pos());
            holding = false;
            if (route.size() == 1) {
                legYaw = station.yawFrom(plane.getX(), plane.getZ());
            }
        }
    }

    public void clearRoute() {
        route.clear();
        floors.clear();
        passed = null;
        nav = holding = false;
    }

    /** NAV ボタン。入れたときは、今の場所から最初の局へまっすぐ向かう。 */
    public void toggleNav() {
        if (nav) {
            nav = false;
            return;
        }
        VorStation station = station();
        if (station != null) {
            nav = holdHeading = true;
            holding = false;
            // 受信できないうちは局の方向が分からないので、今の向きのまま飛ぶ
            legYaw = received(station) ? station.yawFrom(plane.getX(), plane.getZ()) : plane.getYRot();
        }
    }

    /** 局へ向かうための向き。通り過ぎたら次の局へ、最後の局ならその周りを回る。 */
    private float navigate() {
        // 壊された局は飛ばす
        while (!route.isEmpty() && station() == null) {
            route.removeFirst();
            holding = false;
        }
        VorStation station = station();
        if (station == null) {
            nav = false;
            return plane.getYRot();
        }
        if (!received(station)) {
            return legYaw;
        }
        double distance = station.distance(plane.getX(), plane.getZ());
        if (!holding && distance < PASS_DISTANCE) {
            if (route.size() > 1) {
                passed = route.removeFirst();
                VorStation next = station();
                if (next != null) {
                    // 次の区間のコースは、地図のように局から局への方位で決まる
                    legYaw = next.yawFrom(station.pos().getX() + 0.5, station.pos().getZ() + 0.5);
                }
                return legYaw;
            }
            holding = true;
        }
        float bearing = station.yawFrom(plane.getX(), plane.getZ());
        if (holding) {
            // 局を右に見て回る。遠ければ内へ、近ければ外へ向きを足す
            return bearing - 90 + (float) Mth.clamp((distance - HOLD_RADIUS) * 3, -60, 60);
        }
        return bearing;
    }

    public boolean canTakeoff() {
        return plane.onGround() && plane.getFuelUtilization() > 0;
    }

    /** 今の向きにまっすぐ走って離陸し、選んだ高度まで上がる。方位は少し上がってから合わせる。 */
    public void startTakeoff() {
        if (!canTakeoff()) {
            return;
        }
        takeoffYaw = plane.getYRot();
        takeoffY = plane.getY();
        if (nav && station() != null && !received(station())) {
            legYaw = takeoffYaw;
        }
        if (altitude < takeoffY + 15) {
            altitude = Mth.clamp((int) takeoffY + 30, MIN_ALTITUDE, MAX_ALTITUDE);
        }
        trim = 0;
        throttle = 1;
        throttleTrim = 0;
        takeoff = holdSpeed = holdHeading = holdAltitude = true;
        if (armed) {
            toggleApproach();
        }
    }

    /** AUTO ボタン。選んだ滑走路（無ければ vor）まで経路を探して、NAV と APP を入れる。地上なら、あとは離陸するだけになる。結果の知らせを返す。 */
    public Component planRoute(@Nullable VorStation vor) {
        ClientLevel level = Minecraft.getInstance().level;
        VorStation s = ilsStation();
        if (level == null || s == null && vor == null) {
            return Component.empty();
        }
        RouteFinder.Plan plan = RouteFinder.find(level, plane.getX(), plane.getZ(), plane.onGround(), s, vor);
        if (plan.route() == null) {
            return Component.translatable("minibiplane.route.none", plan.from().name(), plan.to() == null ? s.name() : plan.to().name());
        }
        clearRoute();
        if (approach) {
            cancelApproach();
        }
        plan.route().stream().map(VorClient::at).forEach(this::addToRoute);
        if (plan.altitude() != VorStation.UNCHECKED) {
            altitude = Mth.clamp(Math.max(altitude, plan.altitude()), MIN_ALTITUDE, MAX_ALTITUDE);
        }
        if (station() != null) {
            toggleNav();
        }
        if (!plane.onGround()) {
            trim = holdAltitude ? trim : 0;
            holdAltitude = true;
            if (!holdSpeed) {
                toggleSpeed();
            }
        }
        if (s != null) {
            armed = false;
            toggleApproach();
        }
        return Component.translatable(plan.unchecked() ? "minibiplane.route.unchecked" : "minibiplane.route.found", altitude);
    }

    /** これから通る区間を全部越えられる高さ。降り始めても、これより下へは行かない。 */
    private int routeFloor() {
        ClientLevel level = Minecraft.getInstance().level;
        int floor = VorStation.UNCHECKED;
        BlockPos from = passed;
        for (BlockPos to : route) {
            VorStation a = from == null ? null : VorClient.at(from), b = VorClient.at(to);
            if (a != null && b != null && level != null) {
                // 地形が未確認の区間は、飛んでいるうちに見えてくるので、1 秒ごとに調べ直す
                List<BlockPos> leg = List.of(from, to);
                if (!floors.containsKey(leg) || floors.get(leg) == VorStation.UNCHECKED && plane.tickCount % 20 == 0) {
                    floors.put(leg, RouteFinder.altitude(level, a, b));
                }
                floor = Math.max(floor, floors.get(leg));
            }
            from = to;
        }
        return floor;
    }

    /** x, y, z は手動の入力。操縦桿を動かしたら、その分だけオートパイロットを外す。 */
    public void tick(float x, float y, float z) {
        boolean before = engaged();
        plane.rollSpeed = -1;
        // マウス操縦の入力は無視し、キーとゲームパッドだけを見る
        boolean roll = AircraftInput.axis(KeyBindings.left, KeyBindings.right) != 0, stick = AircraftInput.axis(KeyBindings.push, KeyBindings.pull) != 0;
        if (approach && (roll || stick || y != 0)) {
            // 進入中に手を出したら、全部手動に渡す
            disengage();
        }
        // 離陸する前の地上では、向きは手で合わせる。合わせても NAV などは外さない
        boolean taxi = plane.onGround() && !takeoff && !approach;
        if (roll && !taxi) {
            holdHeading = takeoff = false;
        }
        if (stick) {
            holdAltitude = takeoff = false;
        }
        if (y != 0) {
            holdSpeed = takeoff = false;
        }
        if (before && !engaged()) {
            message("minibiplane.ap_off");
        }

        if (takeoff && plane.getY() > takeoffY + 6) {
            takeoff = false;
        }
        if (!holdHeading) {
            nav = false;
        }
        VorStation s = ilsStation();
        if (approach && s == null) {
            cancelApproach();
        }
        inputY = y;
        if (approach && glide && (plane.onGround() || rollout)) {
            rollout = true;
            holdSpeed = false;
            inputX = steer(approachYaw(s));
            inputY = -1;
            inputZ = 0;
            double rest = restToStopLine(s);
            if (rest > 0.15) {
                inputY = 0;
                if (plane.getEngineTarget() != 0.2f) {
                    plane.setEngineTarget(0.2f);
                }
                double v = plane.getDeltaMovement().horizontalDistance() * 20;
                // 速いうちはそのまま減速し、遅ければ走る速さまで上げる
                plane.rollSpeed = Math.min(Math.max(ROLL_SPEED, v - 0.5), Math.sqrt(2 * ROLL_DECELERATION * rest)) / 20;
                return;
            }
            if (plane.getDeltaMovement().length() < 0.01 && plane.getEngineTarget() == 0) {
                disengage();
                heading = currentHeading();
                message("minibiplane.landed");
            }
            return;
        }
        float yaw = heading - 180;
        Float approachYaw = approach && !takeoff ? approachYaw(s) : null;
        if (approachYaw != null) {
            yaw = approachYaw;
            heading = Math.floorMod(Math.round(yaw + 180), 360);
            trackGlide(s);
        } else if (nav && !takeoff) {
            yaw = navigate();
            // NAV を切ったときに今の向きを保てるよう、選んだ方位も合わせておく
            heading = Math.floorMod(Math.round(yaw + 180), 360);
        }
        inputX = holdHeading && !taxi ? steer(takeoff ? takeoffYaw : yaw) : x;
        inputZ = holdAltitude ? climb() : z;
        if (holdSpeed) {
            driveThrottle();
        }
    }

    /** 停止線まであと何ブロックか。線が無いか、もう越えていれば 0 以下。 */
    private double restToStopLine(VorStation s) {
        double past = -s.along(plane.getX(), plane.getZ());
        ClientLevel level = Minecraft.getInstance().level;
        if (Double.isNaN(stopAt) && level != null && plane.getDeltaMovement().horizontalDistance() > 0.01) {
            Direction ahead = Direction.fromYRot(s.course()), right = ahead.getClockWise();
            double v = plane.getDeltaMovement().horizontalDistance() * 20;
            // 止まりきれないほど近い線は、越えたものとみなして次を探す
            int first = (int) Math.ceil(past + v * v / 2 / MAX_ROLL_DECELERATION);
            for (int i = first; i < first + STOP_SEARCH && Double.isNaN(stopAt); i++) {
                for (int c = -VorStation.RUNWAY_SIDE; c <= VorStation.RUNWAY_SIDE; c++) {
                    BlockPos p = s.pos().relative(ahead, i).relative(right, c);
                    if (StopLineBlock.isLine(level.getBlockState(p)) || StopLineBlock.isLine(level.getBlockState(p.below())) || StopLineBlock.isLine(level.getBlockState(p.above()))) {
                        stopAt = i;
                    }
                }
            }
        }
        return Double.isNaN(stopAt) ? 0 : stopAt - past;
    }

    private float steer(float yaw) {
        float error = -Mth.wrapDegrees(yaw - plane.getYRot());
        float rate = plane.getProperties().get(VehicleStat.YAW_SPEED);
        return Mth.clamp((error - plane.pressingInterpolatedX.getSmooth() * rate * 8) / 20, -MAX_TURN, MAX_TURN);
    }

    /** 進入経路の最初の VOR に、そこの適正高度で着くための上昇の速さ。まだ降りなくてよい間は大きな値になる。 */
    private double arrivalClimb() {
        VorStation s = ilsStation();
        if (!approach || takeoff || s == null || !path(s).curved()) {
            return Double.MAX_VALUE;
        }
        double rest = curving ? left : path(s).length();
        if (!curving) {
            // NAV の途中なら、残りの局を順に通る道のりで測る
            double x = plane.getX(), z = plane.getZ();
            List<BlockPos> way = new ArrayList<>(nav && !holding ? route : List.of());
            way.add(path(s).first());
            for (BlockPos p : way) {
                rest += Math.hypot(p.getX() + 0.5 - x, p.getZ() + 0.5 - z);
                x = p.getX() + 0.5;
                z = p.getZ() + 0.5;
            }
        }
        int floor = nav && !holding ? routeFloor() : VorStation.UNCHECKED;
        if (floor > s.pos().getY() + rest * s.slopeTan()) {
            return (floor - plane.getY()) * 0.5;
        }
        double off = plane.getY() - s.pos().getY() - rest * s.slopeTan();
        return -plane.getDeltaMovement().horizontalDistance() * 20 * s.slopeTan() - off * 0.5;
    }

    /** 出したい上昇の速さ（ブロック/秒）。 */
    private double wantedClimb() {
        VorStation s = glide ? ilsStation() : null;
        if (s == null) {
            return Mth.clamp(Math.min((altitude - plane.getY()) * 0.25, arrivalClimb()), -MAX_DESCENT, MAX_CLIMB);
        }
        double height = plane.getY() - s.pos().getY();
        double wanted = Mth.clamp(-plane.getDeltaMovement().horizontalDistance() * 20 * s.slopeTan() - above(s) * 0.5, -MAX_DESCENT, 0.3);
        return flare ? -0.15 - Math.max(0, height) * 0.2 : wanted;
    }

    private float climb() {
        if (plane.onGround()) {
            return 0;
        }
        double v = Math.max(1.0, plane.getDeltaMovement().length() * 20);
        double vs = plane.getDeltaMovement().y * 20;
        double wanted = wantedClimb();
        // 遅いときは沈むので、足りない分を少しずつ機首上げで補う。行き過ぎたときは早く戻す
        double diff = wanted - vs;
        trim = Mth.clamp(trim + diff * (diff * trim < 0 ? 0.3 : 0.1), -5, 15);
        double pitch = Math.toDegrees(Math.asin(Mth.clamp(wanted / v, -0.5, 0.5))) + trim;
        float target = (float) -Mth.clamp(pitch, -20, 25);
        float rate = plane.getProperties().get(VehicleStat.PITCH_SPEED);
        return Mth.clamp((target - plane.getXRot() - plane.pressingInterpolatedZ.getSmooth() * rate * 8) / 20, -0.5f, 0.5f);
    }

    private void driveThrottle() {
        if (takeoff) {
            throttle = 1;
        } else if (plane.tickCount % 5 == 0) {
            // 降下の速さで誤魔化されないよう、機首方向に進む速さで見る
            double v = plane.getDeltaMovement().dot(plane.toVec3d(plane.getForwardDirection())) * 20;
            double target = speed / KMH;
            double error = target - v;
            // 空気抵抗とつり合う出力を先に求め、ずれだけを直す（推力は出力の 2 乗、最高速の 75% から先は弱まる）
            double engine = plane.getProperties().get(VehicleStat.ENGINE_SPEED);
            double fade = Mth.clamp((1 - target / (engine * 500)) / 0.25, 0.05, 1);
            double balance = Math.sqrt(0.006 * target / 20 / (engine * 1.25 * MiniBiplaneEntity.FLIGHT_THRUST * fade));
            // 全開や最小で頭打ちのまま、ずれをためこまない
            if (Math.abs(error) < 0.6 && !(error > 0 && throttle >= 1) && !(error < 0 && throttle <= 0.1f)) {
                throttleTrim = Mth.clamp(throttleTrim + error * 0.04, -0.3, 0.7);
            }
            double power = balance + throttleTrim + error * 0.3;
            if (holdAltitude && error > -0.3 && plane.getDeltaMovement().y * 20 < Math.min(wantedClimb(), 0) - 0.3) {
                // 失速ぎみに沈んでいるときは、選んだ速さより高度を優先する
                power = 1;
            }
            throttle = (float) Mth.clamp(power, 0.1, 1);
        }
        // 細かく変えるたびに通信しないよう、5% 刻みにする
        float rounded = Math.round(throttle * 20) / 20f;
        if (Math.abs(rounded - plane.getEngineTarget()) > 0.01f) {
            plane.setEngineTarget(rounded);
        }
    }
}
