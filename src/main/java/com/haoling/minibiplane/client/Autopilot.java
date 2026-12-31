package com.haoling.minibiplane.client;

import com.haoling.minibiplane.MiniBiplaneEntity;
import immersive_aircraft.client.AircraftInput;
import immersive_aircraft.client.KeyBindings;
import immersive_aircraft.item.upgrade.VehicleStat;
import com.haoling.minibiplane.VorStation;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/** 速度・方位・高度を保つオートパイロットと自動離陸。操縦者のクライアントだけで動く。 */
public final class Autopilot {
    /** 秒速（ブロック）から、実機の大きさに直した時速への換算。1 ブロック = 約 7.7 m（雲の 130 ブロックを 1,000 m とみなす）。 */
    public static final double KMH = 1000.0 / 130.0 * 3.6;
    public static final int MIN_SPEED = 110, MAX_SPEED = 150;
    public static final int MIN_ALTITUDE = -64, MAX_ALTITUDE = 400;

    /** 自動操縦の旋回の強さ。1 が手動の最大。 */
    private static final float MAX_TURN = 0.25f;
    /** 上昇・降下の速さの上限（ブロック/秒）。 */
    private static final double MAX_CLIMB = 1.5;

    /** この距離まで近づいたら、局の上を通ったとみなして次へ向かう。 */
    private static final double PASS_DISTANCE = 12;
    /** 最後の局の周りを回る半径。 */
    private static final double HOLD_RADIUS = 40;

    private static Autopilot current;

    private final MiniBiplaneEntity plane;
    public int speed = MAX_SPEED, heading, altitude = 200;
    public boolean holdSpeed, holdHeading, holdAltitude, takeoff;
    public float inputX, inputZ;

    /** 順に向かう局の場所。先頭が今の行き先。 */
    public final List<BlockPos> route = new ArrayList<>();
    /** nav: 局へ向かって飛ぶ。holding: 最後の局の周りを回っている。 */
    public boolean nav, holding;
    /** 今の区間のコース（yaw）。局を受信できない間は、この向きに飛ぶ。 */
    private float legYaw;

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
        holdHeading = nav || !holdHeading;
        nav = false;
        takeoff = false;
    }

    public void toggleAltitude() {
        holdAltitude = !holdAltitude;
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
        holdSpeed = holdHeading = holdAltitude = takeoff = nav = false;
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
                route.removeFirst();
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
        if (altitude < takeoffY + 15) {
            altitude = Mth.clamp((int) takeoffY + 30, MIN_ALTITUDE, MAX_ALTITUDE);
        }
        trim = 0;
        throttle = 1;
        throttleTrim = 0;
        takeoff = holdSpeed = holdHeading = holdAltitude = true;
    }

    /** x, y, z は手動の入力。操縦桿を動かしたら、その分だけオートパイロットを外す。 */
    public void tick(float x, float y, float z) {
        boolean before = engaged();
        // マウス操縦の入力は無視し、キーとゲームパッドだけを見る
        if (AircraftInput.axis(KeyBindings.left, KeyBindings.right) != 0) {
            holdHeading = takeoff = false;
        }
        if (AircraftInput.axis(KeyBindings.push, KeyBindings.pull) != 0) {
            holdAltitude = takeoff = false;
        }
        if (y != 0) {
            holdSpeed = takeoff = false;
        }
        if (before && !engaged()) {
            Minecraft.getInstance().gui.setOverlayMessage(Component.translatable("minibiplane.ap_off"), false);
        }

        if (takeoff && plane.getY() > takeoffY + 6) {
            takeoff = false;
        }
        if (!holdHeading) {
            nav = false;
        }
        float yaw = heading - 180;
        if (nav && !takeoff) {
            yaw = navigate();
            // NAV を切ったときに今の向きを保てるよう、選んだ方位も合わせておく
            heading = Math.floorMod(Math.round(yaw + 180), 360);
        }
        inputX = holdHeading ? steer(takeoff ? takeoffYaw : yaw) : x;
        inputZ = holdAltitude ? climb() : z;
        if (holdSpeed) {
            driveThrottle();
        }
    }

    private float steer(float yaw) {
        float error = -Mth.wrapDegrees(yaw - plane.getYRot());
        float rate = plane.getProperties().get(VehicleStat.YAW_SPEED);
        return Mth.clamp((error - plane.pressingInterpolatedX.getSmooth() * rate * 8) / 20, -MAX_TURN, MAX_TURN);
    }

    private float climb() {
        if (plane.onGround()) {
            return 0;
        }
        double v = Math.max(1.0, plane.getDeltaMovement().length() * 20);
        double vs = plane.getDeltaMovement().y * 20;
        double error = altitude - plane.getY();
        double wanted = Mth.clamp(error * 0.25, -MAX_CLIMB, MAX_CLIMB);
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
            double balance = Math.sqrt(0.006 * target / 20 / (engine * 1.25 * fade));
            if (Math.abs(error) < 0.6) {
                throttleTrim = Mth.clamp(throttleTrim + error * 0.04, -0.3, 0.7);
            }
            double power = balance + throttleTrim + error * 0.3;
            if (holdAltitude && plane.getDeltaMovement().y * 20 < Mth.clamp((altitude - plane.getY()) * 0.25, -MAX_CLIMB, 0) - 0.3) {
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
