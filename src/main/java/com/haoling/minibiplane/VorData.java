package com.haoling.minibiplane;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.neoforge.network.PacketDistributor;

import javax.annotation.Nullable;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.IntStream;

/** ディメンションごとの VOR 局の一覧。チャンクを読み込まなくても受信できるよう、ブロックとは別に保存する。 */
public final class VorData extends SavedData {
    private static final Factory<VorData> FACTORY = new Factory<>(VorData::new, VorData::load);

    private final Map<BlockPos, VorStation> stations = new LinkedHashMap<>();

    public static VorData get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(FACTORY, MiniBiplaneMod.MOD_ID + "_vor");
    }

    private static VorData load(CompoundTag tag, HolderLookup.Provider registries) {
        VorData data = new VorData();
        for (Tag t : tag.getList("stations", Tag.TAG_COMPOUND)) {
            CompoundTag s = (CompoundTag) t;
            BlockPos pos = BlockPos.of(s.getLong("pos"));
            data.stations.put(pos, new VorStation(pos, s.getString("name"), s.getInt("frequency"),
                    s.contains("course") ? s.getInt("course") : -1, s.getInt("slope"), s.getInt("runway"),
                    Arrays.stream(s.getLongArray("star")).mapToObj(BlockPos::of).toList(), s.contains("straight") ? s.getInt("straight") : VorStation.DEFAULT_STRAIGHT,
                    links(s), Arrays.stream(s.getLongArray("sid")).mapToObj(BlockPos::of).toList()));
        }
        return data;
    }

    private static List<VorStation.Link> links(CompoundTag s) {
        long[] to = s.getLongArray("links");
        int[] altitude = s.getIntArray("altitudes");
        return IntStream.range(0, Math.min(to.length, altitude.length)).mapToObj(i -> new VorStation.Link(BlockPos.of(to[i]), altitude[i])).toList();
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        for (VorStation station : stations.values()) {
            CompoundTag s = new CompoundTag();
            s.putLong("pos", station.pos().asLong());
            s.putString("name", station.name());
            s.putInt("frequency", station.frequency());
            if (station.ils()) {
                s.putInt("course", station.course());
                s.putInt("slope", station.slope());
                s.putInt("runway", station.runway());
                s.putLongArray("star", station.star().stream().mapToLong(BlockPos::asLong).toArray());
                s.putInt("straight", station.straight());
                s.putLongArray("sid", station.sid().stream().mapToLong(BlockPos::asLong).toArray());
            } else {
                s.putLongArray("links", station.links().stream().mapToLong(l -> l.to().asLong()).toArray());
                s.putIntArray("altitudes", station.links().stream().mapToInt(VorStation.Link::altitude).toArray());
            }
            list.add(s);
        }
        tag.put("stations", list);
        return tag;
    }

    public List<VorStation> all() {
        return List.copyOf(stations.values());
    }

    /** 空いている名前（VOR は地名のような名前、ILS は番号）と周波数を付けて登録する。course は ILS の着陸の向きで、VOR なら -1。 */
    void add(ServerLevel level, BlockPos pos, int course, int runway) {
        Set<String> names = new HashSet<>();
        Set<Integer> frequencies = new HashSet<>();
        stations.values().forEach(s -> {
            names.add(s.name());
            frequencies.add(s.frequency());
        });
        String name;
        if (course < 0) {
            name = VorNames.create(level.random, names);
        } else {
            int n = 1;
            while (names.contains("ILS" + n)) {
                n++;
            }
            name = "ILS" + n;
        }
        int frequency = course < 0 ? 11300 : 10810;
        for (int i = 0; i < 100 && frequencies.contains(frequency); i++) {
            frequency += 10;
            if (frequency > VorStation.MAX_FREQUENCY) {
                frequency = VorStation.MIN_FREQUENCY;
            }
        }
        put(level, new VorStation(pos.immutable(), name, frequency, course, course < 0 ? 0 : VorStation.DEFAULT_SLOPE, runway));
    }

    void edit(ServerLevel level, BlockPos pos, String name, int frequency, int slope, List<BlockPos> star, int straight, List<VorStation.Link> links, List<BlockPos> sid) {
        VorStation old = stations.get(pos);
        if (old == null) {
            return;
        }
        name = name.strip();
        if (name.isEmpty() || name.length() > VorStation.MAX_NAME) {
            name = old.name();
        }
        if (frequency < VorStation.MIN_FREQUENCY || frequency > VorStation.MAX_FREQUENCY) {
            frequency = old.frequency();
        }
        List<VorStation.Link> linked = old.ils() ? List.of() : links.stream().filter(l -> !l.to().equals(pos) && vor(l.to())
                && stations.get(l.to()).distance(pos.getX() + 0.5, pos.getZ() + 0.5) <= VorStation.MAX_LINK).limit(VorStation.MAX_LINKS).toList();
        if (!old.ils()) {
            // つながりは、相手の局にも同じものを持たせる
            stations.replaceAll((p, s) -> s.ils() || p.equals(pos) ? s
                    : s.withLink(pos, linked.stream().filter(l -> l.to().equals(p)).map(VorStation.Link::altitude).findFirst().orElse(null)));
        }
        put(level, new VorStation(pos, name, frequency / VorStation.FREQUENCY_STEP * VorStation.FREQUENCY_STEP,
                old.course(), old.ils() ? Math.clamp(slope, VorStation.MIN_SLOPE, VorStation.MAX_SLOPE) : 0, old.runway(),
                old.ils() ? way(star) : List.of(),
                Math.clamp(straight, VorStation.MIN_STRAIGHT, VorStation.MAX_STRAIGHT), linked, old.ils() ? way(sid) : List.of()));
    }

    private boolean vor(BlockPos p) {
        return stations.containsKey(p) && !stations.get(p).ils();
    }

    private List<BlockPos> way(List<BlockPos> list) {
        return list.stream().distinct().filter(this::vor).limit(VorStation.MAX_STAR).toList();
    }

    @Nullable
    VorStation at(BlockPos pos) {
        return stations.get(pos);
    }

    @Nullable
    VorStation runwayAt(BlockPos pos) {
        for (VorStation s : stations.values()) {
            if (s.covers(pos)) {
                return s;
            }
        }
        return null;
    }

    private void put(ServerLevel level, VorStation station) {
        stations.put(station.pos(), station);
        changed(level);
    }

    void remove(ServerLevel level, BlockPos pos) {
        if (stations.remove(pos) != null) {
            stations.replaceAll((p, s) -> s.without(pos));
            changed(level);
        }
    }

    private void changed(ServerLevel level) {
        setDirty();
        PacketDistributor.sendToPlayersInDimension(level, new VorNetwork.Stations(all()));
        if (MiniBiplaneMod.BLUEMAP) {
            StationMap.update(level);
        }
    }
}
