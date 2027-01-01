package com.haoling.minibiplane;

import com.flowpowered.math.vector.Vector2d;
import com.flowpowered.math.vector.Vector3d;
import de.bluecolored.bluemap.api.BlueMapAPI;
import de.bluecolored.bluemap.api.BlueMapMap;
import de.bluecolored.bluemap.api.markers.HtmlMarker;
import de.bluecolored.bluemap.api.markers.LineMarker;
import de.bluecolored.bluemap.api.markers.MarkerSet;
import de.bluecolored.bluemap.api.math.Color;
import de.bluecolored.bluemap.api.markers.ShapeMarker;
import de.bluecolored.bluemap.api.math.Line;
import de.bluecolored.bluemap.api.math.Shape;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

import java.util.ArrayList;
import java.util.List;

/** BlueMap に VOR と ILS を、航空図のような印で出す。BlueMap が入っていないときは読み込まない。 */
final class StationMap {
    /** 地図に描く進入コースの長さ（ブロック）と、端での片側の幅。 */
    private static final double COURSE_LENGTH = 300, COURSE_WIDTH = 12;
    private static final String VOR_COLOR = "#1f5fd0", ILS_COLOR = "#c2208f";

    private StationMap() {
    }

    static void init() {
        // BlueMap は別のスレッドで準備が終わる。再読み込みのたびに呼ばれ、印は毎回入れ直す
        BlueMapAPI.onEnable(api -> {
            MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
            if (server != null) {
                server.execute(() -> updateAll(server));
            }
        });
        NeoForge.EVENT_BUS.addListener(ServerStartedEvent.class, event -> updateAll(event.getServer()));
    }

    private static void updateAll(MinecraftServer server) {
        server.getAllLevels().forEach(StationMap::update);
    }

    static void update(ServerLevel level) {
        BlueMapAPI.getInstance().flatMap(api -> api.getWorld(level)).ifPresent(world -> {
            List<VorStation> stations = VorData.get(level).all();
            for (BlueMapMap map : world.getMaps()) {
                MarkerSet vor = MarkerSet.builder().label("VOR").build(), ils = MarkerSet.builder().label("ILS").build();
                for (VorStation s : stations) {
                    if (s.ils()) {
                        addIls(ils, s, VorData.get(level));
                    } else {
                        vor.put(id(s), symbol(s, VOR_COLOR, "<path d='M8 2h8l6 10-6 10H8L2 12z'/><circle cx='12' cy='12' r='1.5'/>", s.frequencyText()));
                        for (VorStation.Link l : s.links()) {
                            VorStation n = VorData.get(level).at(l.to());
                            if (n != null && s.pos().compareTo(n.pos()) < 0) {
                                double y = l.altitude() == VorStation.UNCHECKED ? Math.max(s.pos().getY(), n.pos().getY()) + 1 : l.altitude();
                                vor.put(id(s) + "_" + id(n), LineMarker.builder().label(escape(s.name()) + " - " + escape(n.name()))
                                        .line(new Line(new Vector3d(s.pos().getX() + 0.5, y, s.pos().getZ() + 0.5), new Vector3d(n.pos().getX() + 0.5, y, n.pos().getZ() + 0.5)))
                                        .lineColor(new Color(0x1F, 0x5F, 0xD0, 0.8f)).lineWidth(2).depthTestEnabled(false).centerPosition().build());
                            }
                        }
                    }
                }
                put(map, MiniBiplaneMod.MOD_ID + "-vor", vor);
                put(map, MiniBiplaneMod.MOD_ID + "-ils", ils);
            }
        });
    }

    private static void put(BlueMapMap map, String id, MarkerSet set) {
        if (set.getMarkers().isEmpty()) {
            map.getMarkerSets().remove(id);
        } else {
            map.getMarkerSets().put(id, set);
        }
    }

    private static String id(VorStation s) {
        return s.pos().getX() + "_" + s.pos().getY() + "_" + s.pos().getZ();
    }

    /** 記号の横に、名前と細かい情報をいつも出しておく。空港に並べて置いても重ならないよう、VOR は右、ILS は下に書く。 */
    private static HtmlMarker symbol(VorStation s, String color, String shape, String info) {
        String place = s.ils() ? "top:25px;left:12px;transform:translateX(-50%);text-align:center" : "top:-2px;left:28px";
        String html = "<div style='position:relative;width:24px;height:24px;pointer-events:none;font:bold 12px/1.2 sans-serif;color:" + color
                + ";text-shadow:0 0 2px #fff,0 0 2px #fff,0 0 3px #fff,0 0 4px #fff'>"
                + "<svg width='24' height='24' viewBox='0 0 24 24' fill='rgba(255,255,255,.75)' stroke='" + color + "' stroke-width='2'>" + shape + "</svg>"
                + "<div style='position:absolute;white-space:nowrap;" + place + "'>" + escape(s.name()) + "<br><span style='font-weight:normal'>" + info + "</span></div></div>";
        return HtmlMarker.builder().label(escape(s.name())).html(html).anchor(12, 12)
                .position(s.pos().getX() + 0.5, s.pos().getY() + 1.0, s.pos().getZ() + 0.5).build();
    }

    private static void addIls(MarkerSet set, VorStation s, VorData data) {
        // 着陸の向きの矢印。北が上の地図での向きに合わせて回す
        int heading = Math.floorMod(s.course() + 180, 360);
        set.put(id(s), symbol(s, ILS_COLOR, "<path transform='rotate(" + heading + " 12 12)' d='M12 2l7 9h-4v11H9V11H5z'/>",
                s.frequencyText() + "<br>RWY " + s.runwayNumber() + "　" + s.slopeText() + "°"));
        if (s.runway() > 0) {
            double near = VorStation.TOUCHDOWN + 0.5, far = near - s.runway(), w = VorStation.RUNWAY_SIDE + 0.5;
            set.put(id(s) + "_runway", ShapeMarker.builder().label(escape(s.name()) + " RWY " + s.runwayNumber())
                    .shape(new Shape(flat(s, near, w), flat(s, far, w), flat(s, far, -w), flat(s, near, -w)), s.pos().getY() + 0.3f)
                    .lineColor(new Color(0xC2, 0x20, 0x8F, 1f)).lineWidth(2).fillColor(new Color(0x30, 0x30, 0x34, 0.8f)).depthTestEnabled(false).centerPosition().build());
        }
        addStar(set, s, data);
        if (!s.star().isEmpty()) {
            return;
        }
        // 進入コース。降下角に沿った高さの、細長い矢羽根
        set.put(id(s) + "_course", LineMarker.builder().label(escape(s.name()) + " RWY " + s.runwayNumber())
                .line(new Line(point(s, 0, 0), point(s, COURSE_LENGTH, COURSE_WIDTH), point(s, COURSE_LENGTH - 15, 0),
                        point(s, COURSE_LENGTH, -COURSE_WIDTH), point(s, 0, 0), point(s, COURSE_LENGTH - 15, 0)))
                .lineColor(new Color(0xC2, 0x20, 0x8F, 0.9f)).lineWidth(3).depthTestEnabled(false).centerPosition().build());
    }

    /** 進入経路を通る ILS の、曲がるコース。 */
    private static void addStar(MarkerSet set, VorStation s, VorData data) {
        ApproachPath path = ApproachPath.of(s, data::at);
        if (!path.curved()) {
            return;
        }
        List<Vector3d> points = new ArrayList<>();
        for (int i = 0; i < path.length(); i += 10) {
            points.add(new Vector3d(path.x(i, 0), path.y(i) + 0.5, path.z(i, 0)));
        }
        points.add(new Vector3d(path.x(path.length(), 0), path.y(path.length()) + 0.5, path.z(path.length(), 0)));
        set.put(id(s) + "_star", LineMarker.builder().label(escape(s.name()) + " STAR").line(new Line(points))
                .lineColor(new Color(0xC2, 0x20, 0x8F, 0.9f)).lineWidth(3).depthTestEnabled(false).centerPosition().build());
    }

    /** 接地点から手前へ along、右へ side の、降下角に沿った点。 */
    private static Vector3d point(VorStation s, double along, double side) {
        double a = Math.toRadians(s.course());
        return new Vector3d(s.pos().getX() + 0.5 + Math.sin(a) * along - Math.cos(a) * side,
                s.pos().getY() + 0.5 + along * s.slopeTan(),
                s.pos().getZ() + 0.5 - Math.cos(a) * along - Math.sin(a) * side);
    }

    private static Vector2d flat(VorStation s, double along, double side) {
        Vector3d p = point(s, along, side);
        return new Vector2d(p.getX(), p.getZ());
    }

    private static String escape(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&#39;");
    }
}
