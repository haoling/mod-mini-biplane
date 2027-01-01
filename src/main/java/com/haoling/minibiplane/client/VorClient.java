package com.haoling.minibiplane.client;

import com.haoling.minibiplane.VorStation;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;

import javax.annotation.Nullable;
import java.util.Comparator;
import java.util.List;

/** 今いるディメンションの局の一覧（クライアント側の写し）。 */
public final class VorClient {
    private static List<VorStation> stations = List.of();

    private VorClient() {
    }

    public static void receive(List<VorStation> list) {
        stations = List.copyOf(list);
    }

    @Nullable
    public static VorStation at(BlockPos pos) {
        for (VorStation s : stations) {
            if (s.pos().equals(pos)) {
                return s;
            }
        }
        return null;
    }

    public static List<VorStation> nearest(double x, double z) {
        return nearest(x, z, false);
    }

    public static List<VorStation> nearest(double x, double z, boolean ils) {
        return stations.stream().filter(s -> s.ils() == ils).sorted(Comparator.comparingDouble(s -> s.distance(x, z))).toList();
    }

    /** 局のブロック、または滑走路のどこかを右クリックしたとき。 */
    public static void openEditor(BlockPos pos) {
        VorStation station = at(pos);
        for (VorStation s : stations) {
            if (station == null && s.covers(pos)) {
                station = s;
            }
        }
        if (station != null) {
            Minecraft.getInstance().setScreen(station.ils() ? new IlsScreen(station) : new VorScreen(station));
        }
    }
}
