package com.haoling.minibiplane.client;

import com.haoling.minibiplane.VorNetwork;
import com.haoling.minibiplane.VorStation;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.List;

/** VOR 局の名前と周波数を決める画面。近くの局への方位と距離も出す。 */
public class VorScreen extends Screen {
    private final VorStation station;
    private EditBox name, frequency;
    private Button done;
    private int top;

    public VorScreen(VorStation station) {
        super(Component.translatable("block.minibiplane.vor"));
        this.station = station;
    }

    @Override
    protected void init() {
        String oldName = name == null ? station.name() : name.getValue();
        String oldFrequency = frequency == null ? station.frequencyText() : frequency.getValue();
        int left = width / 2 - 100;
        top = Math.max(10, height / 2 - 95);
        done = Button.builder(CommonComponents.GUI_DONE, b -> save()).bounds(left, buttons(), 98, 20).build();
        name = new EditBox(font, left + 80, top + 24, 120, 20, Component.translatable("minibiplane.vor.name"));
        name.setMaxLength(VorStation.MAX_NAME);
        name.setValue(oldName);
        name.setResponder(s -> validate());
        frequency = new EditBox(font, left + 80, top + 50, 120, 20, Component.translatable("minibiplane.vor.frequency"));
        frequency.setMaxLength(6);
        frequency.setValue(oldFrequency);
        frequency.setResponder(s -> validate());
        addRenderableWidget(name);
        addRenderableWidget(frequency);
        addRenderableWidget(done);
        addRenderableWidget(Button.builder(CommonComponents.GUI_CANCEL, b -> onClose()).bounds(left + 102, buttons(), 98, 20).build());
        setInitialFocus(name);
        validate();
    }

    private int buttons() {
        return top + 92;
    }

    /** 正しくなければ -1。 */
    private int parse() {
        return parseFrequency(frequency.getValue());
    }

    /** 正しくなければ -1。 */
    static int parseFrequency(String text) {
        try {
            int f = (int) Math.round(Double.parseDouble(text.strip()) * 100);
            return f >= VorStation.MIN_FREQUENCY && f <= VorStation.MAX_FREQUENCY && f % VorStation.FREQUENCY_STEP == 0 ? f : -1;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private void validate() {
        boolean ok = parse() >= 0;
        frequency.setTextColor(ok ? 0xE0E0E0 : 0xFF5555);
        done.active = ok && !name.getValue().isBlank();
    }

    private void save() {
        PacketDistributor.sendToServer(new VorNetwork.Edit(station.pos(), name.getValue(), parse(), 0, List.of(), 0));
        onClose();
    }

    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        if ((key == 257 || key == 335) && done.active) {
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
        int left = width / 2 - 100;
        g.drawCenteredString(font, title, width / 2, top + 6, 0xFFFFFF);
        g.drawString(font, Component.translatable("minibiplane.vor.name"), left, top + 30, 0xC0C0C0);
        g.drawString(font, Component.translatable("minibiplane.vor.frequency"), left, top + 56, 0xC0C0C0);
        g.drawString(font, "108.00 - 117.95 MHz", left + 80, top + 75, 0x909090);
        double x = station.pos().getX() + 0.5, z = station.pos().getZ() + 0.5;
        List<VorStation> others = VorClient.nearest(x, z).stream().filter(s -> !s.pos().equals(station.pos())).limit(4).toList();
        int y = top + 122;
        g.drawString(font, Component.translatable(others.isEmpty() ? "minibiplane.vor.alone" : "minibiplane.vor.others"), left, y, 0xC0C0C0);
        for (VorStation s : others) {
            y += 12;
            g.drawString(font, s.name(), left + 8, y, 0xFFFFFF);
            g.drawString(font, Component.translatable("minibiplane.vor.course", String.format("%03d", Math.floorMod(Math.round(s.yawFrom(x, z) + 180), 360)), Math.round(s.distance(x, z))), left + 80, y, 0xFFFFFF);
        }
    }
}
