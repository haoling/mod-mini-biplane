package com.haoling.minibiplane.client;

import com.haoling.minibiplane.MiniBiplaneEntity;
import com.haoling.minibiplane.VorStation;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;

/** B787 の操作パネル（MCP）風の画面。開いている間も飛び続ける。 */
public class PanelScreen extends Screen {
    private static final int W = 254, H = 152;
    private static final int PANEL = 0xE03A3F46, EDGE = 0xFF60676F, WINDOW = 0xFF101214, DIGIT = 0xFFF2F2F2, LABEL = 0xFFC8CDD2, LIT = 0xFF40FF70, UNLIT = 0xFF565C63, HOVER = 0xFF6E757D;

    private record Dial(int x, String label, IntSupplier value, IntConsumer change, Runnable sync) {
    }

    private record Key(int x, int y, int w, String label, BooleanSupplier lit, BooleanSupplier enabled, Runnable press) {
    }

    private final MiniBiplaneEntity plane;
    private final Autopilot ap;
    private final List<Dial> dials = new ArrayList<>();
    private final List<Key> keys = new ArrayList<>();
    private int left, top;

    /** 局を選ぶ窓。飛んでいるうちに近い順が入れ替わっても選択が動かないよう、開いたときの順で覚える。 */
    private static final int VOR_X = 8, VOR_Y = 68, VOR_W = 114;
    private static final int ILS_Y = 124;
    private List<VorStation> stations = List.of(), runways = List.of();
    private int index;
    /** 経路を決めた結果。出ている間は、下の説明の代わりに見せる。 */
    private Component notice;

    @Nullable
    private VorStation selected() {
        return stations.isEmpty() ? null : VorClient.at(stations.get(Math.floorMod(index, stations.size())).pos());
    }

    public PanelScreen(MiniBiplaneEntity plane) {
        super(Component.translatable("minibiplane.panel"));
        this.plane = plane;
        ap = Autopilot.of(plane);
        stations = VorClient.nearest(plane.getX(), plane.getZ());
        runways = VorClient.nearest(plane.getX(), plane.getZ(), true);
        dials.add(new Dial(62, "SPEED", () -> ap.speed, d -> ap.speed = Mth.clamp(ap.speed + d, Autopilot.MIN_SPEED, Autopilot.MAX_SPEED), () -> ap.speed = ap.currentSpeed()));
        dials.add(new Dial(126, "HEADING", () -> ap.heading, d -> {
            ap.nav = false;
            ap.heading = Math.floorMod(ap.heading + d, 360);
        }, () -> {
            ap.nav = false;
            ap.heading = ap.currentHeading();
        }));
        dials.add(new Dial(190, "ALTITUDE", () -> ap.altitude, d -> ap.altitude = Mth.clamp(ap.altitude + d, Autopilot.MIN_ALTITUDE, Autopilot.MAX_ALTITUDE), () -> ap.altitude = ap.currentAltitude()));
        keys.add(new Key(8, 20, 44, "A/P", ap::engaged, () -> true, ap::toggleAll));
        keys.add(new Key(62, 44, 56, "A/T", () -> ap.holdSpeed, () -> true, ap::toggleSpeed));
        keys.add(new Key(126, 44, 56, "HDG", () -> ap.holdHeading, () -> true, ap::toggleHeading));
        keys.add(new Key(190, 44, 56, "ALT", () -> ap.holdAltitude, () -> true, ap::toggleAltitude));
        keys.add(new Key(8, 44, 44, "TO", () -> ap.takeoff, ap::canTakeoff, ap::startTakeoff));
        keys.add(new Key(128, 70, 36, "ADD", () -> false, () -> selected() != null, () -> ap.addToRoute(selected())));
        keys.add(new Key(168, 70, 36, "CLR", () -> false, () -> !ap.route.isEmpty(), ap::clearRoute));
        keys.add(new Key(208, 70, 38, "NAV", () -> ap.nav, () -> ap.nav || ap.station() != null, ap::toggleNav));
        keys.add(new Key(128, 89, 76, "AUTO RTE", () -> false, () -> ap.ilsStation() != null || selected() != null, () -> notice = ap.planRoute(selected())));
        keys.add(new Key(208, 89, 38, "MAP", () -> RouteMap.shown, () -> true, () -> RouteMap.shown = !RouteMap.shown));
        keys.add(new Key(208, 126, 38, "APP", () -> ap.approach || ap.armed, () -> ap.approach || ap.armed || ap.ilsStation() != null, ap::toggleApproach));
    }

    /** ILS を選ぶ。「なし」も含めて順に回る。 */
    private void selectIls(int step) {
        if (step == 0 || ap.approach || ap.armed) {
            return;
        }
        int now = 0;
        for (int i = 0; i < runways.size(); i++) {
            if (runways.get(i).pos().equals(ap.ils)) {
                now = i + 1;
            }
        }
        int next = Math.floorMod(now + step, runways.size() + 1);
        ap.ils = next == 0 ? null : runways.get(next - 1).pos();
    }

    @Override
    protected void init() {
        left = (width - W) / 2;
        top = 6;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void tick() {
        if (minecraft.player == null || minecraft.player.getVehicle() != plane) {
            onClose();
        }
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partial) {
        // 外の景色と HUD を見ながら操作するので、暗くもぼかしもしない
    }

    private static final int DIAL_Y = 18, DIAL_W = 56, DIAL_H = 20;

    private boolean over(double mx, double my, int x, int y, int w, int h) {
        return mx >= left + x && mx < left + x + w && my >= top + y && my < top + y + h;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        super.render(g, mouseX, mouseY, partial);
        g.fill(left - 1, top - 1, left + W + 1, top + H + 1, EDGE);
        g.fill(left, top, left + W, top + H, PANEL);
        for (Dial d : dials) {
            boolean hover = over(mouseX, mouseY, d.x, DIAL_Y, DIAL_W, DIAL_H);
            g.drawCenteredString(font, d.label, left + d.x + DIAL_W / 2, top + 6, LABEL);
            g.fill(left + d.x - 1, top + DIAL_Y - 1, left + d.x + DIAL_W + 1, top + DIAL_Y + DIAL_H + 1, hover ? LIT : EDGE);
            g.fill(left + d.x, top + DIAL_Y, left + d.x + DIAL_W, top + DIAL_Y + DIAL_H, WINDOW);
            String value = d.label.equals("HEADING") ? String.format("%03d", d.value.getAsInt()) : Integer.toString(d.value.getAsInt());
            g.drawCenteredString(font, value, left + d.x + DIAL_W / 2, top + DIAL_Y + 6, DIGIT);
            g.drawCenteredString(font, "-", left + d.x + 6, top + DIAL_Y + 6, LABEL);
            g.drawCenteredString(font, "+", left + d.x + DIAL_W - 6, top + DIAL_Y + 6, LABEL);
        }
        for (Key k : keys) {
            boolean enabled = k.enabled.getAsBoolean();
            boolean hover = enabled && over(mouseX, mouseY, k.x, k.y, k.w, 16);
            g.fill(left + k.x, top + k.y, left + k.x + k.w, top + k.y + 16, hover ? HOVER : UNLIT);
            boolean lit = k.lit.getAsBoolean();
            g.fill(left + k.x + 4, top + k.y + 12, left + k.x + k.w - 4, top + k.y + 14, lit ? LIT : WINDOW);
            g.drawCenteredString(font, k.label, left + k.x + k.w / 2, top + k.y + 2, enabled || lit ? DIGIT : 0xFF85898E);
        }
        renderRoute(g, mouseX, mouseY);
        Component line = notice == null ? Component.translatable("minibiplane.panel.help") : notice;
        int half = font.width(line) / 2 + 4;
        g.fill(width / 2 - half, top + H + 2, width / 2 + half, top + H + 16, 0xB0000000);
        g.drawCenteredString(font, line, width / 2, top + H + 5, notice == null ? DIGIT : LIT);
    }

    private void renderRoute(GuiGraphics g, int mouseX, int mouseY) {
        boolean hover = over(mouseX, mouseY, VOR_X, VOR_Y, VOR_W, DIAL_H);
        g.fill(left + VOR_X - 1, top + VOR_Y - 1, left + VOR_X + VOR_W + 1, top + VOR_Y + DIAL_H + 1, hover ? LIT : EDGE);
        g.fill(left + VOR_X, top + VOR_Y, left + VOR_X + VOR_W, top + VOR_Y + DIAL_H, WINDOW);
        VorStation s = selected();
        int middle = left + VOR_X + VOR_W / 2;
        if (s == null) {
            g.drawCenteredString(font, Component.translatable("minibiplane.panel.no_vor"), middle, top + VOR_Y + 6, LABEL);
        } else {
            // 届いていない局は灰色
            String text = s.name() + " " + Math.round(s.distance(plane.getX(), plane.getZ())) + "m";
            g.drawCenteredString(font, text, middle, top + VOR_Y + 6, ap.received(s) ? DIGIT : 0xFF85898E);
            g.drawCenteredString(font, "-", left + VOR_X + 6, top + VOR_Y + 6, LABEL);
            g.drawCenteredString(font, "+", left + VOR_X + VOR_W - 6, top + VOR_Y + 6, LABEL);
        }
        StringBuilder line = new StringBuilder("ROUTE  ");
        for (int i = 0; i < ap.route.size(); i++) {
            VorStation r = VorClient.at(ap.route.get(i));
            line.append(i == 0 ? "" : " > ").append(r == null ? "?" : r.name());
        }
        if (ap.route.isEmpty()) {
            line.append("--");
        }
        g.drawString(font, font.plainSubstrByWidth(line.toString(), W - 16), left + 8, top + 111, ap.nav ? LIT : LABEL);

        // AUTO RTE の行き先。滑走路を選んであればそこ、なければ上の窓の VOR
        VorStation goal = ap.ilsStation() == null ? s : ap.ilsStation();
        g.drawString(font, font.plainSubstrByWidth("TO  " + (goal == null ? "--" : goal.name()), VOR_W), left + 8, top + 95, LABEL);

        hover = over(mouseX, mouseY, VOR_X, ILS_Y, VOR_W, DIAL_H);
        g.fill(left + VOR_X - 1, top + ILS_Y - 1, left + VOR_X + VOR_W + 1, top + ILS_Y + DIAL_H + 1, hover ? LIT : EDGE);
        g.fill(left + VOR_X, top + ILS_Y, left + VOR_X + VOR_W, top + ILS_Y + DIAL_H, WINDOW);
        VorStation r = ap.ilsStation();
        if (r == null) {
            g.drawCenteredString(font, Component.translatable(runways.isEmpty() ? "minibiplane.panel.no_ils" : "minibiplane.panel.choose_ils"), middle, top + ILS_Y + 6, LABEL);
        } else {
            g.drawCenteredString(font, r.name() + " " + Math.round(r.distance(plane.getX(), plane.getZ())) + "m", middle, top + ILS_Y + 6, ap.received(r) ? DIGIT : 0xFF85898E);
            g.drawString(font, "RWY " + r.runwayNumber() + (r.star().isEmpty() ? "" : " STAR"), left + 130, top + ILS_Y + 2, LABEL);
            g.drawString(font, "G/S " + r.slopeText(), left + 130, top + ILS_Y + 12, LABEL);
        }
        if (!runways.isEmpty()) {
            g.drawCenteredString(font, "-", left + VOR_X + 6, top + ILS_Y + 6, LABEL);
            g.drawCenteredString(font, "+", left + VOR_X + VOR_W - 6, top + ILS_Y + 6, LABEL);
        }
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double dx, double dy) {
        if (dy != 0 && over(mx, my, VOR_X, VOR_Y, VOR_W, DIAL_H)) {
            index += dy > 0 ? -1 : 1;
            return true;
        }
        if (dy != 0 && over(mx, my, VOR_X, ILS_Y, VOR_W, DIAL_H)) {
            selectIls(dy > 0 ? -1 : 1);
            return true;
        }
        for (Dial d : dials) {
            if (dy != 0 && over(mx, my, d.x, DIAL_Y, DIAL_W, DIAL_H)) {
                turn(d, dy > 0 ? 1 : -1);
                return true;
            }
        }
        return super.mouseScrolled(mx, my, dx, dy);
    }

    private static void turn(Dial d, int step) {
        d.change.accept(hasShiftDown() ? step * 10 : step);
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (over(mx, my, VOR_X, VOR_Y, VOR_W, DIAL_H)) {
            index += mx < left + VOR_X + 14 ? -1 : mx >= left + VOR_X + VOR_W - 14 ? 1 : 0;
            return true;
        }
        if (over(mx, my, VOR_X, ILS_Y, VOR_W, DIAL_H)) {
            selectIls(mx < left + VOR_X + 14 ? -1 : mx >= left + VOR_X + VOR_W - 14 ? 1 : 0);
            return true;
        }
        for (Dial d : dials) {
            if (over(mx, my, d.x, DIAL_Y, DIAL_W, DIAL_H)) {
                if (button == 1) {
                    d.sync.run();
                } else if (mx < left + d.x + 14) {
                    turn(d, -1);
                } else if (mx >= left + d.x + DIAL_W - 14) {
                    turn(d, 1);
                }
                return true;
            }
        }
        for (Key k : keys) {
            if (button == 0 && over(mx, my, k.x, k.y, k.w, 16)) {
                if (k.enabled.getAsBoolean()) {
                    k.press.run();
                    minecraft.getSoundManager().play(net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(net.minecraft.sounds.SoundEvents.UI_BUTTON_CLICK, 1.0f));
                }
                return true;
            }
        }
        if (button == 1) {
            // 右クリックで開くので、外側の右クリックで閉じる
            onClose();
            return true;
        }
        return super.mouseClicked(mx, my, button);
    }
}
