package com.haoling.minibiplane;

import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.util.Mth;

/**
 * 設置した VOR 局、または滑走路の ILS。周波数は 10 kHz 単位の整数（11300 = 113.00 MHz）。
 * course は ILS の着陸の向き（マイクラの yaw、0〜359）で、VOR なら -1。slope は ILS の降下角（0.1 度単位）。
 */
public record VorStation(BlockPos pos, String name, int frequency, int course, int slope) {
    public static final int MIN_SLOPE = 30, MAX_SLOPE = 100, DEFAULT_SLOPE = 50;
    /** ILS の電波が届く距離。 */
    public static final double ILS_RANGE = 1000;
    public static final int MIN_FREQUENCY = 10800, MAX_FREQUENCY = 11795, FREQUENCY_STEP = 5;
    public static final int MAX_NAME = 8;

    public static final StreamCodec<FriendlyByteBuf, VorStation> CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC, VorStation::pos,
            ByteBufCodecs.stringUtf8(64), VorStation::name,
            ByteBufCodecs.VAR_INT, VorStation::frequency,
            ByteBufCodecs.VAR_INT, VorStation::course,
            ByteBufCodecs.VAR_INT, VorStation::slope,
            VorStation::new);

    /** 局より高く飛ぶほど遠くまで届く。同じ高さで 500 ブロック、雲の高さ（130 ブロック上）で 2,000 ブロック。 */
    public static double range(double height) {
        return 500 + 1500 * Mth.clamp(height / 130, 0, 1);
    }

    public String frequencyText() {
        return String.format("%d.%02d", frequency / 100, frequency % 100);
    }

    public double distance(double x, double z) {
        return Math.hypot(pos.getX() + 0.5 - x, pos.getZ() + 0.5 - z);
    }

    /** (x, z) から見た局の向き（マイクラの yaw）。 */
    public float yawFrom(double x, double z) {
        return (float) Math.toDegrees(Math.atan2(-(pos.getX() + 0.5 - x), pos.getZ() + 0.5 - z));
    }

    public boolean receivedAt(double x, double y, double z) {
        return distance(x, z) <= (ils() ? ILS_RANGE : range(y - pos.getY()));
    }

    public boolean ils() {
        return course >= 0;
    }

    /** 接地点まで、着陸の向きに沿ってあと何ブロックか。通り過ぎたら負。 */
    public double along(double x, double z) {
        double a = Math.toRadians(course);
        return (x - pos.getX() - 0.5) * Math.sin(a) - (z - pos.getZ() - 0.5) * Math.cos(a);
    }

    /** 進入コースから右に何ブロックずれているか。左なら負。 */
    public double cross(double x, double z) {
        double a = Math.toRadians(course);
        return -(x - pos.getX() - 0.5) * Math.cos(a) - (z - pos.getZ() - 0.5) * Math.sin(a);
    }

    public double slopeTan() {
        return Math.tan(Math.toRadians(slope / 10.0));
    }

    /** 滑走路の番号のように、着陸の方位を 10 度単位の 2 桁で表す。北向きは 36。 */
    public String runway() {
        int n = Math.floorMod(Math.round((course + 180) / 10f), 36);
        return String.format("%02d", n == 0 ? 36 : n);
    }

    public String slopeText() {
        return String.format("%d.%d", slope / 10, slope % 10);
    }
}
