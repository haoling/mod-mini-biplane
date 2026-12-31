package com.haoling.minibiplane;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityMountEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

import javax.annotation.Nullable;

/** 操縦者の縮小と、元の大きさに戻すときの場所の確認。サーバー側だけで動き、大きさはバニラの属性として同期される。 */
@EventBusSubscriber(modid = MiniBiplaneMod.MOD_ID)
public final class PilotScale {
    private static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath(MiniBiplaneMod.MOD_ID, "pilot");
    private static final AttributeModifier MODIFIER = new AttributeModifier(ID, MiniBiplaneMod.SCALE - 1.0, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);

    private PilotScale() {
    }

    static void shrink(Player player) {
        AttributeInstance scale = player.getAttribute(Attributes.SCALE);
        if (scale != null && !scale.hasModifier(ID)) {
            // 保存しない。mod を外しても小さいままにならない
            scale.addTransientModifier(MODIFIER);
            player.refreshDimensions();
        }
    }

    private static boolean isShrunk(Player player) {
        AttributeInstance scale = player.getAttribute(Attributes.SCALE);
        return scale != null && scale.hasModifier(ID);
    }

    /** 元の大きさで pos に入れるか。 */
    private static boolean fits(Player player, Vec3 pos, Pose pose) {
        EntityDimensions size = player.getDimensions(pose);
        if (isShrunk(player)) {
            size = size.scale(1.0f / MiniBiplaneMod.SCALE);
        }
        AABB box = size.makeBoundingBox(pos).deflate(1.0E-5);
        return player.level().noBlockCollision(player, box) && player.level().getWorldBorder().isWithinBounds(box);
    }

    /** 元の大きさで降りられる場所。機体の左右、前後、真上の順に探す。無ければ null。 */
    @Nullable
    static Vec3 findExit(MiniBiplaneEntity plane, Player player) {
        Level level = plane.level();
        for (Pose pose : new Pose[]{Pose.STANDING, Pose.CROUCHING}) {
            for (int angle : new int[]{90, 270, 135, 225, 45, 315, 180, 0}) {
                Vec3 side = Vec3.directionFromRotation(0, plane.getYRot() + angle).scale(0.8);
                for (int dy : new int[]{0, 1, -1}) {
                    BlockPos block = BlockPos.containing(plane.getX() + side.x, plane.getY() + 0.01 + dy, plane.getZ() + side.z);
                    double floor = level.getBlockFloorHeight(block);
                    if (Double.isInfinite(floor) || floor >= 1.0) {
                        continue;
                    }
                    Vec3 pos = new Vec3(plane.getX() + side.x, block.getY() + floor, plane.getZ() + side.z);
                    if (fits(player, pos, pose)) {
                        return pos;
                    }
                }
            }
            Vec3 top = plane.position().add(0, plane.getBbHeight(), 0);
            if (fits(player, top, pose)) {
                return top;
            }
        }
        return null;
    }

    @SubscribeEvent
    static void onDismount(EntityMountEvent event) {
        if (event.isDismounting() && !event.getLevel().isClientSide
                && event.getEntityBeingMounted() instanceof MiniBiplaneEntity plane && plane.isAlive()
                && event.getEntityMounting() instanceof Player player && player.isAlive() && !player.isRemoved()
                && !player.isSpectator() && findExit(plane, player) == null) {
            event.setCanceled(true);
            player.displayClientMessage(Component.translatable("minibiplane.no_room").withStyle(ChatFormatting.RED), true);
        }
    }

    /** 降りたら元の大きさに戻す。機体が壊れるなどして狭い所に出たときは、入れる広さになるまで待つ。 */
    @SubscribeEvent
    static void onTick(PlayerTickEvent.Post event) {
        Player player = event.getEntity();
        if (player.level().isClientSide || !isShrunk(player) || player.getVehicle() instanceof MiniBiplaneEntity) {
            return;
        }
        if (player.isSpectator() || player.noPhysics || fits(player, player.position(), Pose.STANDING) || fits(player, player.position(), Pose.CROUCHING)) {
            player.getAttribute(Attributes.SCALE).removeModifier(ID);
            player.refreshDimensions();
        }
    }
}
