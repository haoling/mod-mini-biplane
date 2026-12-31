package com.haoling.minibiplane.client;

import com.haoling.minibiplane.MiniBiplaneEntity;
import com.haoling.minibiplane.MiniBiplaneMod;
import immersive_aircraft.client.KeyBindings;
import net.minecraft.client.Minecraft;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;

@EventBusSubscriber(modid = MiniBiplaneMod.MOD_ID, value = Dist.CLIENT)
final class ClientEvents {
    private static MiniBiplaneEntity riding;

    private static MiniBiplaneEntity piloted() {
        Minecraft mc = Minecraft.getInstance();
        return mc.player != null && mc.player.getVehicle() instanceof MiniBiplaneEntity plane && plane.getControllingPassenger() == mc.player ? plane : null;
    }

    /** 操縦中の右クリックで操作パネルを開く。食べ物を持っているときは、そのまま食べられる。 */
    @SubscribeEvent
    static void onUse(InputEvent.InteractionKeyMappingTriggered event) {
        MiniBiplaneEntity plane = piloted();
        if (plane == null || !event.isUseItem() || Minecraft.getInstance().player.getMainHandItem().has(DataComponents.FOOD)) {
            return;
        }
        event.setCanceled(true);
        event.setSwingHand(false);
        Minecraft.getInstance().setScreen(new PanelScreen(plane));
    }

    @SubscribeEvent
    static void onTick(ClientTickEvent.Post event) {
        MiniBiplaneEntity plane = piloted();
        if (plane != riding) {
            riding = plane;
            if (plane == null) {
                Autopilot.reset();
            } else {
                Minecraft.getInstance().gui.setOverlayMessage(Component.translatable("minibiplane.board", KeyBindings.dismount.getTranslatedKeyMessage()), false);
            }
        }
    }

    @SubscribeEvent
    static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        VorClient.receive(java.util.List.of());
    }
}
