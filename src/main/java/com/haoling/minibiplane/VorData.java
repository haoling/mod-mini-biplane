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
                    Arrays.stream(s.getLongArray("star")).mapToObj(BlockPos::of).toList(), s.contains("straight") ? s.getInt("straight") : VorStation.DEFAULT_STRAIGHT));
        }
        return data;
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
            }
            list.add(s);
        }
        tag.put("stations", list);
        return tag;
    }

    public List<VorStation> all() {
        return List.copyOf(stations.values());
    }

    /** 空いている番号と周波数を付けて登録する。course は ILS の着陸の向きで、VOR なら -1。 */
    void add(ServerLevel level, BlockPos pos, int course, int runway) {
        String prefix = course < 0 ? "VOR" : "ILS";
        Set<String> names = new HashSet<>();
        Set<Integer> frequencies = new HashSet<>();
        stations.values().forEach(s -> {
            names.add(s.name());
            frequencies.add(s.frequency());
        });
        int n = 1;
        while (names.contains(prefix + n)) {
            n++;
        }
        int frequency = course < 0 ? 11300 : 10810;
        for (int i = 0; i < 100 && frequencies.contains(frequency); i++) {
            frequency += 10;
            if (frequency > VorStation.MAX_FREQUENCY) {
                frequency = VorStation.MIN_FREQUENCY;
            }
        }
        put(level, new VorStation(pos.immutable(), prefix + n, frequency, course, course < 0 ? 0 : VorStation.DEFAULT_SLOPE, runway));
    }

    void edit(ServerLevel level, BlockPos pos, String name, int frequency, int slope, List<BlockPos> star, int straight) {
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
        put(level, new VorStation(pos, name, frequency / VorStation.FREQUENCY_STEP * VorStation.FREQUENCY_STEP,
                old.course(), old.ils() ? Math.clamp(slope, VorStation.MIN_SLOPE, VorStation.MAX_SLOPE) : 0, old.runway(),
                old.ils() ? star.stream().distinct().filter(p -> stations.containsKey(p) && !stations.get(p).ils()).limit(VorStation.MAX_STAR).toList() : List.of(),
                Math.clamp(straight, VorStation.MIN_STRAIGHT, VorStation.MAX_STRAIGHT)));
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
            // 無くなった VOR は、ILS の進入経路からも外す
            stations.replaceAll((p, s) -> s.star().contains(pos) ? s.withApproach(s.slope(), s.star().stream().filter(q -> !q.equals(pos)).toList(), s.straight()) : s);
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
