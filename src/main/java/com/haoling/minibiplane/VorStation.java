package com.haoling.minibiplane;

import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.util.Mth;

/** 設置した VOR 局。周波数は 10 kHz 単位の整数（11300 = 113.00 MHz）。 */
public record VorStation(BlockPos pos, String name, int frequency) {
    public static final int MIN_FREQUENCY = 10800, MAX_FREQUENCY = 11795, FREQUENCY_STEP = 5;
    public static final int MAX_NAME = 8;

    public static final StreamCodec<FriendlyByteBuf, VorStation> CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC, VorStation::pos,
            ByteBufCodecs.stringUtf8(64), VorStation::name,
            ByteBufCodecs.VAR_INT, VorStation::frequency,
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
        return distance(x, z) <= range(y - pos.getY());
    }
}
