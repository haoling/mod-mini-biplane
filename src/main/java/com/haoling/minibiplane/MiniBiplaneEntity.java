package com.haoling.minibiplane;

import immersive_aircraft.entity.AircraftEntity;
import immersive_aircraft.entity.AirplaneEntity;
import immersive_aircraft.entity.misc.TrailDescriptor;
import immersive_aircraft.item.upgrade.VehicleStat;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

import static com.haoling.minibiplane.MiniBiplaneMod.SCALE;

public class MiniBiplaneEntity extends AirplaneEntity {
    /** 元の複葉機に対する速さの比（engineSpeed の比）。 */
    private static final float SPEED_RATIO = 0.0111f / 0.0275f;
    /** 元の複葉機の lift と、この機体の lift の比。 */
    private static final float LIFT_RATIO = 0.15f / 0.5f;

    public MiniBiplaneEntity(EntityType<? extends AircraftEntity> type, Level level) {
        super(type, level, false);
    }

    @Override
    public Item asItem() {
        return MiniBiplaneMod.MINI_BIPLANE_ITEM.get();
    }

    /** 村人や動物が勝手に乗り込まないようにする。 */
    @Override
    protected boolean canAddPassenger(Entity passenger) {
        return passenger instanceof Player && super.canAddPassenger(passenger);
    }

    @Override
    protected void addPassenger(Entity passenger) {
        super.addPassenger(passenger);
        if (!level().isClientSide && passenger instanceof Player player) {
            PilotScale.shrink(player);
        }
    }

    @Override
    public Vec3 getDismountLocationForPassenger(LivingEntity passenger) {
        if (passenger instanceof Player player) {
            Vec3 exit = PilotScale.findExit(this, player);
            if (exit != null) {
                return exit;
            }
        }
        // 元の大きさでは入れない場所。PilotScale が広い所に出るまで小さいままにする
        return position().add(0, getBbHeight(), 0);
    }

    /** 速さを抑えるための機体なので、強化部品で最高速は上がらない。 */
    @Override
    public float getTotalUpgrade(VehicleStat stat) {
        float value = super.getTotalUpgrade(stat);
        return stat == VehicleStat.ENGINE_SPEED ? Math.min(1.0f, value) : value;
    }

    /** 重力も速さと同じ比で弱める。そのままだと推力が負けて、機首を上げてもほとんど上昇できない。 */
    @Override
    protected double getDefaultGravity() {
        return super.getDefaultGravity() * SPEED_RATIO;
    }

    /** lift を上げた分で舵が効きすぎないよう、向きの変わりやすさは元の複葉機に合わせる。 */
    @Override
    protected float getLiftFactor(Vec3 direction) {
        return super.getLiftFactor(direction) * LIFT_RATIO;
    }

    /** 三人称カメラを、バニラの距離からさらに引く分。 */
    @Override
    public double getZoom() {
        return 3.0 * SCALE;
    }

    @Override
    protected float getBaseTrailWidth(Matrix4f transform, int index, TrailDescriptor trail) {
        // 元の複葉機の式を、縮める前の速さと位置に直して使う
        double speed = getDeltaMovement().length() / SPEED_RATIO;
        return (float) (Math.sqrt(speed) * (0.5f - (pressingInterpolatedX.getSmooth() * trail.x() / SCALE) * 0.025f) - 0.25f);
    }

    /** 操縦者のクライアントでだけ、オートパイロットの操作を重ねる。機体の動きは操縦者のクライアントが計算する。 */
    @Override
    public void setInputs(float x, float y, float z) {
        if (level().isClientSide && getControllingPassenger() instanceof Player player && player.isLocalPlayer()) {
            com.haoling.minibiplane.client.Autopilot ap = com.haoling.minibiplane.client.Autopilot.of(this);
            ap.tick(x, y, z);
            super.setInputs(ap.inputX, y, ap.inputZ);
        } else {
            super.setInputs(x, y, z);
        }
    }

    @Override
    public void tick() {
        super.tick();
        // 煙の粒は縮まないので、元の機体より間引く。一人称では目の前をふさぐので出さない
        if (tickCount % 6 == 0 && !(level().isClientSide && immersive_aircraft.Main.firstPersonGetter.isFirstPerson()
                && getControllingPassenger() instanceof Player player && player.isLocalPlayer())) {
            float side = tickCount % 12 == 0 ? -1.0f : 1.0f;
            emitSmokeParticle(0.325f * side * SCALE, 0.5f * SCALE, 0.8f * SCALE, 0.2f * side * SCALE, 0.0f, 0.0f);
        }
    }
}
