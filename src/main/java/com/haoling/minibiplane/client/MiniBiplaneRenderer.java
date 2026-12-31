package com.haoling.minibiplane.client;

import com.haoling.minibiplane.MiniBiplaneEntity;
import com.haoling.minibiplane.MiniBiplaneMod;
import com.mojang.blaze3d.vertex.PoseStack;
import immersive_aircraft.client.render.entity.renderer.AircraftEntityRenderer;
import immersive_aircraft.client.render.entity.renderer.utils.ModelPartRenderHandler;
import immersive_aircraft.entity.AircraftEntity;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.resources.ResourceLocation;

/** Immersive Aircraft の複葉機のモデルを、そのまま縮めて描く。 */
public class MiniBiplaneRenderer extends AircraftEntityRenderer<MiniBiplaneEntity> {
    private static final ResourceLocation MODEL = ResourceLocation.fromNamespaceAndPath("immersive_aircraft", "biplane");

    private final ModelPartRenderHandler<MiniBiplaneEntity> model = new ModelPartRenderHandler<MiniBiplaneEntity>()
            .add("banners", this::renderBanners);

    public MiniBiplaneRenderer(EntityRendererProvider.Context context) {
        super(context);
        shadowRadius = 0.8f * MiniBiplaneMod.SCALE;
    }

    @Override
    protected ResourceLocation getModelId() {
        return MODEL;
    }

    @Override
    protected ModelPartRenderHandler<MiniBiplaneEntity> getModel(AircraftEntity entity) {
        return model;
    }

    @Override
    public void renderLocal(MiniBiplaneEntity entity, float yaw, float tickDelta, PoseStack poseStack, PoseStack.Pose peek, MultiBufferSource buffers, int light) {
        // 飛行機雲は peek（縮める前の姿勢）で描かれるので影響しない
        poseStack.scale(MiniBiplaneMod.SCALE, MiniBiplaneMod.SCALE, MiniBiplaneMod.SCALE);
        super.renderLocal(entity, yaw, tickDelta, poseStack, peek, buffers, light);
    }
}
