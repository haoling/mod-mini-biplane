package com.haoling.minibiplane.client;

import com.haoling.minibiplane.VorNames;
import com.haoling.minibiplane.VorNetwork;
import com.haoling.minibiplane.VorStation;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.util.RandomSource;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/** VOR 局の名前と周波数、隣の VOR とのつながりを決める画面。つながりは押したときに、名前と周波数は閉じたときに保存するので、取り消しは無い。隣への方位と距離、地形を越えられる高さも出す。 */
public class VorScreen extends Screen {
    private static final int W = 250, ROW = 15;
    private final VorStation station;
    /** 並べる局と、そこまで越えられる高さ、つないであるか。 */
    private final List<VorStation> others;
    private final int[] altitudes;
    private final boolean[] linked;
    /** 最後にサーバーへ送ったつながり。 */
    private List<VorStation.Link> sent = new ArrayList<>();
    private EditBox name, frequency;
    private int left, top, age;

    public VorScreen(VorStation station) {
        super(Component.translatable("block.minibiplane.vor"));
        this.station = station;
        double x = station.pos().getX() + 0.5, z = station.pos().getZ() + 0.5;
        List<VorStation> all = VorClient.nearest(x, z).stream().filter(s -> !s.pos().equals(station.pos()) && s.distance(x, z) <= VorStation.MAX_LINK).toList();
        // つないである局は、遠くても必ず並べる
        List<VorStation> list = new ArrayList<>(all.stream().filter(s -> station.linkTo(s.pos()) != null).limit(VorStation.MAX_LINKS).toList());
        all.stream().filter(s -> station.linkTo(s.pos()) == null).limit(VorStation.MAX_LINKS - list.size()).forEach(list::add);
        others = list;
        altitudes = new int[list.size()];
        survey();
        linked = new boolean[list.size()];
        for (int i = 0; i < linked.length; i++) {
            VorStation.Link link = station.linkTo(list.get(i).pos());
            linked[i] = link != null;
            if (link != null) {
                sent.add(link);
            }
        }
    }

    private void survey() {
        for (int i = 0; i < altitudes.length; i++) {
            altitudes[i] = RouteFinder.altitude(Minecraft.getInstance().level, station, others.get(i));
        }
    }

    /** 開いている間に地形が分かったら、高さに反映して保存する。 */
    @Override
    public void tick() {
        if (age++ % 20 == 0) {
            survey();
            if (!links().equals(sent)) {
                sendLinks();
            }
        }
    }

    @Override
    protected void init() {
        String oldName = name == null ? station.name() : name.getValue();
        String oldFrequency = frequency == null ? station.frequencyText() : frequency.getValue();
        left = (width - W) / 2;
        top = Math.max(2, height / 2 - 115);
        int buttons = top + 76 + Math.max(1, others.size()) * ROW + 6;
        name = new EditBox(font, left + 80, top + 16, 80, 18, Component.translatable("minibiplane.vor.name"));
        name.setMaxLength(VorStation.MAX_NAME);
        name.setValue(oldName);
        name.setResponder(s -> validate());
        frequency = new EditBox(font, left + 80, top + 38, 80, 18, Component.translatable("minibiplane.vor.frequency"));
        frequency.setMaxLength(6);
        frequency.setValue(oldFrequency);
        frequency.setResponder(s -> validate());
        addRenderableWidget(name);
        addRenderableWidget(frequency);
        addRenderableWidget(Button.builder(Component.translatable("minibiplane.vor.rename"), b -> {
            Set<String> used = VorClient.nearest(0, 0).stream().map(VorStation::name).collect(Collectors.toSet());
            used.add(name.getValue());
            name.setValue(VorNames.create(RandomSource.create(), used));
        }).bounds(left + 166, top + 15, W - 166, 20).build());
        for (int i = 0; i < others.size(); i++) {
            int n = i;
            addRenderableWidget(Button.builder(Component.literal(others.get(i).name()), b -> {
                linked[n] = !linked[n];
                sendLinks();
            }).bounds(left, top + 76 + i * ROW, 60, ROW - 1).build());
        }
        addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, b -> onClose()).bounds(left, buttons, W, 20).build());
        setInitialFocus(name);
        validate();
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
        frequency.setTextColor(parse() >= 0 ? 0xE0E0E0 : 0xFF5555);
    }

    private List<VorStation.Link> links() {
        List<VorStation.Link> links = new ArrayList<>();
        for (int i = 0; i < linked.length; i++) {
            if (linked[i]) {
                links.add(new VorStation.Link(others.get(i).pos(), altitudes[i]));
            }
        }
        return links;
    }

    /** つながりだけを保存する。名前と周波数は、閉じるまで元のまま。 */
    private void sendLinks() {
        sent = links();
        PacketDistributor.sendToServer(new VorNetwork.Edit(station.pos(), station.name(), station.frequency(), 0, List.of(), 0, sent, List.of()));
    }

    /** 正しくない名前や周波数は、サーバーが元の値のままにする。 */
    @Override
    public void onClose() {
        PacketDistributor.sendToServer(new VorNetwork.Edit(station.pos(), name.getValue(), parse(), 0, List.of(), 0, links(), List.of()));
        super.onClose();
    }

    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        if (key == 257 || key == 335) {
            onClose();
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
        g.drawCenteredString(font, title, width / 2, top + 3, 0xFFFFFF);
        g.drawString(font, Component.translatable("minibiplane.vor.name"), left, top + 21, 0xC0C0C0);
        g.drawString(font, Component.translatable("minibiplane.vor.frequency"), left, top + 43, 0xC0C0C0);
        g.drawString(font, "108.00 - 117.95", left + 166, top + 43, 0x909090);
        g.drawString(font, Component.translatable(others.isEmpty() ? "minibiplane.vor.alone" : "minibiplane.vor.links"), left, top + 63, 0xC0C0C0);
        double x = station.pos().getX() + 0.5, z = station.pos().getZ() + 0.5;
        for (int i = 0; i < others.size(); i++) {
            VorStation s = others.get(i);
            int y = top + 76 + i * ROW, color = linked[i] ? 0x40C8FF : 0x909090;
            if (linked[i]) {
                g.renderOutline(left, y, 60, ROW - 1, 0xFF40C8FF);
            }
            g.drawString(font, String.format("%03d", Math.floorMod(Math.round(s.yawFrom(x, z) + 180), 360)), left + 66, y + 3, color);
            g.drawString(font, Math.round(s.distance(x, z)) + "m", left + 92, y + 3, color);
            boolean unchecked = altitudes[i] == VorStation.UNCHECKED;
            g.drawString(font, unchecked ? Component.translatable("minibiplane.vor.unchecked") : Component.translatable("minibiplane.vor.above", altitudes[i]), left + 130, y + 3,
                    unchecked ? 0xFFD040 : color);
        }
    }
}
