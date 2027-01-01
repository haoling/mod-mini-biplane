package com.haoling.minibiplane.client;

import com.haoling.minibiplane.VorNetwork;
import com.haoling.minibiplane.VorStation;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/** ILS の名前・周波数・降下角と、進入経路（STAR）・出発経路（SID）を決める画面。変えるたびに、コースが地形に当たらないかを調べて出す。 */
public class IlsScreen extends Screen {
    private static final int W = 240, NEAR = 8;
    private final VorStation station;
    private final List<BlockPos> star, sid;
    /** VOR のボタンで選ぶのが、出発経路か進入経路か。 */
    private boolean departure;
    private int sidAltitude;
    private final List<VorStation> nearby;
    private EditBox name, frequency, slope, straight;
    private Button done;
    private int left, top;
    private IlsGuide.Approach result;

    public IlsScreen(VorStation station) {
        super(Component.translatable("block.minibiplane.ils"));
        this.station = station;
        star = new ArrayList<>(station.star());
        sid = new ArrayList<>(station.sid());
        // すでに選んである VOR は、遠くても必ず並べる
        List<VorStation> list = VorClient.nearest(station.pos().getX() + 0.5, station.pos().getZ() + 0.5);
        List<VorStation> shown = new ArrayList<>(list.stream().filter(s -> star.contains(s.pos()) || sid.contains(s.pos())).toList());
        list.stream().filter(s -> !star.contains(s.pos()) && !sid.contains(s.pos())).limit(Math.max(0, NEAR - shown.size())).forEach(shown::add);
        nearby = shown;
    }

    @Override
    protected void init() {
        left = (width - W) / 2;
        top = Math.max(2, height / 2 - 118);
        done = Button.builder(CommonComponents.GUI_DONE, b -> save()).bounds(left, top + 212, W / 2 - 2, 20).build();
        name = box(name, 16, "minibiplane.vor.name", VorStation.MAX_NAME, station.name());
        frequency = box(frequency, 38, "minibiplane.vor.frequency", 6, station.frequencyText());
        slope = box(slope, 60, "minibiplane.ils.slope", 4, station.slopeText());
        addRenderableWidget(Button.builder(Component.translatable("minibiplane.ils.star"), b -> departure = false).bounds(left, top + 80, W / 2 - 1, 14).build());
        addRenderableWidget(Button.builder(Component.translatable("minibiplane.ils.sid"), b -> departure = true).bounds(left + W / 2 + 1, top + 80, W / 2 - 1, 14).build());
        for (int i = 0; i < nearby.size(); i++) {
            VorStation s = nearby.get(i);
            addRenderableWidget(Button.builder(Component.literal(s.name()), b -> toggle(s)).bounds(left + i % 4 * 60, top + 106 + i / 4 * 18, 59, 16).build());
        }
        straight = box(straight, 146, "minibiplane.ils.straight", 3, Integer.toString(station.straight()));
        addRenderableWidget(done);
        addRenderableWidget(Button.builder(CommonComponents.GUI_CANCEL, b -> onClose()).bounds(left + W / 2 + 2, top + 212, W / 2 - 2, 20).build());
        setInitialFocus(name);
        validate();
    }

    private EditBox box(EditBox old, int y, String label, int length, String value) {
        EditBox box = new EditBox(font, left + 80, top + y, 70, 18, Component.translatable(label));
        box.setMaxLength(length);
        box.setValue(old == null ? value : old.getValue());
        box.setResponder(s -> validate());
        return addRenderableWidget(box);
    }

    /** 押した順に通る。もう一度押すと外れる。 */
    private void toggle(VorStation s) {
        List<BlockPos> way = departure ? sid : star;
        if (!way.remove(s.pos()) && way.size() < VorStation.MAX_STAR) {
            way.add(s.pos());
        }
        validate();
    }

    /** 降下角（0.1 度単位）。正しくなければ -1。 */
    private int parseSlope() {
        try {
            int s = (int) Math.round(Double.parseDouble(slope.getValue().strip()) * 10);
            return s >= VorStation.MIN_SLOPE && s <= VorStation.MAX_SLOPE ? s : -1;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private int parseStraight() {
        try {
            int s = Integer.parseInt(straight.getValue().strip());
            return s >= VorStation.MIN_STRAIGHT && s <= VorStation.MAX_STRAIGHT ? s : -1;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private void validate() {
        if (straight == null) {
            return;
        }
        boolean frequencyOk = VorScreen.parseFrequency(frequency.getValue()) >= 0, slopeOk = parseSlope() >= 0, straightOk = parseStraight() >= 0;
        frequency.setTextColor(frequencyOk ? 0xE0E0E0 : 0xFF5555);
        slope.setTextColor(slopeOk ? 0xE0E0E0 : 0xFF5555);
        straight.setTextColor(straightOk ? 0xE0E0E0 : 0xFF5555);
        done.active = frequencyOk && slopeOk && straightOk && !name.getValue().isBlank();
        result = slopeOk && straightOk && minecraft.level != null ? IlsGuide.survey(minecraft.level, station.withApproach(parseSlope(), star, parseStraight()), false) : null;
        sidAltitude = -1000;
        VorStation from = station;
        for (BlockPos p : sid) {
            VorStation to = VorClient.at(p);
            if (to != null && minecraft.level != null) {
                int a = RouteFinder.altitude(minecraft.level, from, to);
                sidAltitude = a == VorStation.UNCHECKED || sidAltitude == VorStation.UNCHECKED ? VorStation.UNCHECKED : Math.max(sidAltitude, a);
                from = to;
            }
        }
    }

    private void save() {
        PacketDistributor.sendToServer(new VorNetwork.Edit(station.pos(), name.getValue(), VorScreen.parseFrequency(frequency.getValue()), parseSlope(), star, parseStraight(), List.of(), sid));
        onClose();
    }

    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        if ((key == 257 || key == 335) && done.active && !(getFocused() instanceof Button)) {
            save();
            return true;
        }
        return super.keyPressed(key, scan, modifiers);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        super.render(g, mouseX, mouseY, partial);
        Component course = Component.translatable("minibiplane.ils.course", String.format("%03d", Math.floorMod(station.course() + 180, 360)));
        g.drawCenteredString(font, Component.empty().append(title).append("  ").append(course), width / 2, top + 3, 0xFFFFFF);
        row(g, 16, "minibiplane.vor.name", "");
        row(g, 38, "minibiplane.vor.frequency", "108.00 - 117.95");
        row(g, 60, "minibiplane.ils.slope", "3.0 - 10.0");
        g.renderOutline(departure ? left + W / 2 + 1 : left, top + 80, W / 2 - 1, 14, 0xFF40C8FF);
        List<BlockPos> chosen = departure ? sid : star;
        // 正しく入力できているときは、VOR ごとに通る高さも添える
        Component way = departure ? sid.isEmpty() ? Component.translatable("minibiplane.ils.sid.none") : Component.literal(name.getValue() + " > " + sid.stream().map(VorClient::at)
                .map(s -> s == null ? "?" : s.name()).collect(Collectors.joining(" > "))) : star.isEmpty() ? Component.translatable("minibiplane.ils.star.none") : Component.literal((result == null ? star.stream().map(VorClient::at)
                .map(s -> s == null ? "?" : s.name()) : result.path().passes().stream().map(p -> VorClient.at(p.vor()).name() + " Y" + IlsGuide.altitude(result, p.left())))
                .collect(Collectors.joining(" > ")) + " > " + name.getValue());
        g.drawString(font, font.plainSubstrByWidth(way.getString(), W), left, top + 96, chosen.isEmpty() ? 0x909090 : 0x40C8FF);
        for (int i = 0; i < nearby.size(); i++) {
            // 選んである VOR には、通る順番を付ける
            int order = chosen.indexOf(nearby.get(i).pos());
            if (order >= 0) {
                int x = left + i % 4 * 60, y = top + 106 + i / 4 * 18;
                g.renderOutline(x, y, 59, 16, 0xFF40C8FF);
                g.drawString(font, Integer.toString(order + 1), x + 3, y + 4, 0x40C8FF);
            }
        }
        row(g, 146, "minibiplane.ils.straight", VorStation.MIN_STRAIGHT + " - " + VorStation.MAX_STRAIGHT);
        if (departure) {
            if (!sid.isEmpty()) {
                boolean unchecked = sidAltitude == VorStation.UNCHECKED;
                g.drawCenteredString(font, unchecked ? Component.translatable("minibiplane.vor.unchecked") : Component.translatable("minibiplane.vor.above", sidAltitude), width / 2, top + 174, unchecked ? 0xFFD040 : 0x40FF70);
            }
        } else if (result != null) {
            g.drawCenteredString(font, result.result(), width / 2, top + 174, result.resultColor());
            g.drawCenteredString(font, Component.translatable("minibiplane.ils.total", result.path().length(), Math.round(result.path().y(result.path().length()))), width / 2, top + 187, 0xC0C0C0);
        }
    }

    private void row(GuiGraphics g, int y, String label, String hint) {
        g.drawString(font, Component.translatable(label), left, top + y + 5, 0xC0C0C0);
        g.drawString(font, hint, left + 156, top + y + 5, 0x909090);
    }
}
