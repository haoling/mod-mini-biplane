package com.haoling.minibiplane;

import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.util.Mth;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/**
 * 設置した VOR 局、または滑走路の ILS。周波数は 10 kHz 単位の整数（11300 = 113.00 MHz）。
 * course は ILS の着陸の向き（マイクラの yaw、0〜359）で、VOR なら -1。slope は ILS の降下角（0.1 度単位）。
 * star は ILS の進入経路で、通る順に並べた VOR の場所。空なら、まっすぐ入る。straight は経路の最後の角から接地点までの距離。
 * links は VOR から、まっすぐ飛べる隣の VOR へのつながり（両方の局が互いに持つ）。sid は ILS の滑走路から出発するときに通る VOR で、通る順。
 * runway は滑走路キットで敷いた滑走路の長さで、ILS だけ、または VOR なら 0。
 */
public record VorStation(BlockPos pos, String name, int frequency, int course, int slope, int runway, List<BlockPos> star, int straight, List<Link> links, List<BlockPos> sid) {
    /** 滑走路の片側の幅（中心の列を除く）と、手前の端から接地点までの距離。 */
    public static final int RUNWAY_SIDE = 2, TOUCHDOWN = 12;
    public static final int MIN_SLOPE = 30, MAX_SLOPE = 100, DEFAULT_SLOPE = 50;
    /** ILS の電波が届く距離。 */
    public static final double ILS_RANGE = 1000;
    public static final int MIN_FREQUENCY = 10800, MAX_FREQUENCY = 11795, FREQUENCY_STEP = 5;
    public static final int MAX_NAME = 8;

    public static final int MIN_STRAIGHT = 80, MAX_STRAIGHT = 900, DEFAULT_STRAIGHT = 200, MAX_STAR = 8;
    static final StreamCodec<ByteBuf, List<BlockPos>> STAR_CODEC = BlockPos.STREAM_CODEC.apply(ByteBufCodecs.list(MAX_STAR));

    /** つながりの最大の長さ。これより遠い局は、高く飛んでも届かない。 */
    public static final double MAX_LINK = 2000;
    public static final int MAX_LINKS = 8;
    /** 地形をまだ確かめていない区間の高さ。 */
    public static final int UNCHECKED = Integer.MIN_VALUE;

    /** 隣の VOR と、そこまで地形に当たらずに飛べる高さ（Y）。 */
    public record Link(BlockPos to, int altitude) {
        static final StreamCodec<ByteBuf, List<Link>> CODEC = StreamCodec.composite(BlockPos.STREAM_CODEC, Link::to, ByteBufCodecs.VAR_INT, Link::altitude, Link::new)
                .apply(ByteBufCodecs.list(256));
    }

    public static final StreamCodec<FriendlyByteBuf, VorStation> CODEC = StreamCodec.of((buf, s) -> {
        buf.writeBlockPos(s.pos);
        buf.writeUtf(s.name, 64);
        buf.writeVarInt(s.frequency);
        buf.writeVarInt(s.course);
        buf.writeVarInt(s.slope);
        buf.writeVarInt(s.runway);
        STAR_CODEC.encode(buf, s.star);
        buf.writeVarInt(s.straight);
        Link.CODEC.encode(buf, s.links);
        STAR_CODEC.encode(buf, s.sid);
    }, buf -> new VorStation(buf.readBlockPos(), buf.readUtf(64), buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), STAR_CODEC.decode(buf), buf.readVarInt(),
            Link.CODEC.decode(buf), STAR_CODEC.decode(buf)));

    public VorStation {
        star = List.copyOf(star);
        links = List.copyOf(links);
        sid = List.copyOf(sid);
    }

    /** 進入経路の無い局。 */
    public VorStation(BlockPos pos, String name, int frequency, int course, int slope, int runway) {
        this(pos, name, frequency, course, slope, runway, List.of(), DEFAULT_STRAIGHT, List.of(), List.of());
    }

    /** 降下角と進入経路だけを変えたもの。 */
    public VorStation withApproach(int slope, List<BlockPos> star, int straight) {
        return new VorStation(pos, name, frequency, course, slope, runway, star, straight, links, sid);
    }

    VorStation withLinks(List<Link> links) {
        return new VorStation(pos, name, frequency, course, slope, runway, star, straight, links, sid);
    }

    /** (p) の局とのつながりを、altitude が null なら外し、そうでなければ付け直したもの。 */
    VorStation withLink(BlockPos p, @Nullable Integer altitude) {
        List<Link> list = new ArrayList<>(links);
        list.removeIf(l -> l.to().equals(p));
        if (altitude != null) {
            list.add(new Link(p, altitude));
        }
        return list.equals(links) ? this : withLinks(list);
    }

    @Nullable
    public Link linkTo(BlockPos p) {
        for (Link l : links) {
            if (l.to().equals(p)) {
                return l;
            }
        }
        return null;
    }

    /** 壊された局を、進入・出発の経路とつながりから外す。 */
    VorStation without(BlockPos p) {
        if (!star.contains(p) && !sid.contains(p) && linkTo(p) == null) {
            return this;
        }
        return new VorStation(pos, name, frequency, course, slope, runway, star.stream().filter(q -> !q.equals(p)).toList(), straight,
                links.stream().filter(l -> !l.to().equals(p)).toList(), sid.stream().filter(q -> !q.equals(p)).toList());
    }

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

    /** 滑走路の、手前の端から i 番目、中心から右へ c 列目のブロック。 */
    public BlockPos tile(int i, int c) {
        Direction ahead = Direction.fromYRot(course);
        return pos.relative(ahead, i - TOUCHDOWN).relative(ahead.getClockWise(), c);
    }

    /** この滑走路の p が、手前の端から何番目の列か。 */
    public int row(BlockPos p) {
        Direction ahead = Direction.fromYRot(course);
        BlockPos d = p.subtract(pos);
        return d.getX() * ahead.getStepX() + d.getZ() * ahead.getStepZ() + TOUCHDOWN;
    }

    /** この滑走路の一部か。 */
    public boolean covers(BlockPos p) {
        if (runway == 0 || p.getY() != pos.getY()) {
            return false;
        }
        Direction right = Direction.fromYRot(course).getClockWise();
        BlockPos d = p.subtract(pos);
        int i = row(p), c = d.getX() * right.getStepX() + d.getZ() * right.getStepZ();
        return i >= 0 && i < runway && Math.abs(c) <= RUNWAY_SIDE;
    }

    /** 滑走路（ILS だけならそのブロック）の中で、いちばん近い所。遠い端から設定するときに使う。 */
    public BlockPos nearestPart(BlockPos p) {
        if (runway == 0) {
            return pos;
        }
        BlockPos a = tile(0, -RUNWAY_SIDE), b = tile(runway - 1, RUNWAY_SIDE);
        return new BlockPos(Math.clamp(p.getX(), Math.min(a.getX(), b.getX()), Math.max(a.getX(), b.getX())), pos.getY(),
                Math.clamp(p.getZ(), Math.min(a.getZ(), b.getZ()), Math.max(a.getZ(), b.getZ())));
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
    public String runwayNumber() {
        int n = Math.floorMod(Math.round((course + 180) / 10f), 36);
        return String.format("%02d", n == 0 ? 36 : n);
    }

    public String slopeText() {
        return String.format("%d.%d", slope / 10, slope % 10);
    }
}
