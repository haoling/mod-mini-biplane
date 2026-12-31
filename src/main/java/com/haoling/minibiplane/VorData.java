package com.haoling.minibiplane;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.neoforge.network.PacketDistributor;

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
            data.stations.put(pos, new VorStation(pos, s.getString("name"), s.getInt("frequency")));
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
            list.add(s);
        }
        tag.put("stations", list);
        return tag;
    }

    public List<VorStation> all() {
        return List.copyOf(stations.values());
    }

    /** 空いている番号と周波数を付けて登録する。 */
    void add(ServerLevel level, BlockPos pos) {
        Set<String> names = new HashSet<>();
        Set<Integer> frequencies = new HashSet<>();
        stations.values().forEach(s -> {
            names.add(s.name());
            frequencies.add(s.frequency());
        });
        int n = 1;
        while (names.contains("VOR" + n)) {
            n++;
        }
        int frequency = 11300;
        for (int i = 0; i < 100 && frequencies.contains(frequency); i++) {
            frequency += 10;
            if (frequency > VorStation.MAX_FREQUENCY) {
                frequency = VorStation.MIN_FREQUENCY;
            }
        }
        put(level, new VorStation(pos.immutable(), "VOR" + n, frequency));
    }

    void edit(ServerLevel level, BlockPos pos, String name, int frequency) {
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
        put(level, new VorStation(pos, name, frequency / VorStation.FREQUENCY_STEP * VorStation.FREQUENCY_STEP));
    }

    private void put(ServerLevel level, VorStation station) {
        stations.put(station.pos(), station);
        changed(level);
    }

    void remove(ServerLevel level, BlockPos pos) {
        if (stations.remove(pos) != null) {
            changed(level);
        }
    }

    private void changed(ServerLevel level) {
        setDirty();
        PacketDistributor.sendToPlayersInDimension(level, new VorNetwork.Stations(all()));
    }
}
