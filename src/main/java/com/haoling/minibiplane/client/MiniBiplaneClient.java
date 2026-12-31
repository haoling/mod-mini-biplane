package com.haoling.minibiplane.client;

import com.haoling.minibiplane.MiniBiplaneMod;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

@Mod(value = MiniBiplaneMod.MOD_ID, dist = Dist.CLIENT)
public final class MiniBiplaneClient {
    public MiniBiplaneClient(IEventBus bus) {
        bus.addListener((EntityRenderersEvent.RegisterRenderers event) ->
                event.registerEntityRenderer(MiniBiplaneMod.MINI_BIPLANE.get(), MiniBiplaneRenderer::new));
    }
}
