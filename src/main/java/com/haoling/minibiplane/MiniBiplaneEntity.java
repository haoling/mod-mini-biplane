package com.haoling.minibiplane;

import immersive_aircraft.entity.AircraftEntity;
import immersive_aircraft.entity.AirplaneEntity;
import immersive_aircraft.entity.misc.TrailDescriptor;
import immersive_aircraft.item.upgrade.VehicleStat;
import net.minecraft.util.Mth;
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
    /** 元の複葉機に対する速さの比。重力と飛行機雲をこの比に合わせる。 */
    private static final float SPEED_RATIO = 0.0111f / 0.0275f;
    /** 元の複葉機の lift と、この機体の lift の比。 */
    private static final float LIFT_RATIO = 0.15f / 0.5f;

    /** 元の計算に対する推力の割合。離陸滑走中と、飛んでいる間。 */
    private static final float TAKEOFF_THRUST = 0.135f;
    public static final float FLIGHT_THRUST = 0.4f;

    /** 着陸後に停止線まで走るときの速さ（ブロック/tick）。負なら使わない。操縦者のクライアントだけが決める。 */
    public double rollSpeed = -1;
    /** 走る速さを合わせるときの、1 tick あたりの変化の上限（加速・減速）。 */
    private static final double ROLL_ACCELERATION = 0.8 / 400, ROLL_BRAKE = 3.0 / 400;

    private boolean rolling() {
        return rollSpeed >= 0 && onGround();
    }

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

    /** 離陸滑走中か。出力が全開でないと、地上ではほとんど進まない。 */
    private boolean takeoffRoll() {
        return onGround() && getEngineTarget() >= 1.0f;
    }

    /** 推力を弱めて、加速をゆっくりにする。元のままだと数ブロック走っただけで浮いてしまう。 */
    @Override
    protected void updateController() {
        Vec3 before = getDeltaMovement();
        super.updateController();
        if (rolling()) {
            // 出力では細かく合わせられないので、前へ進む速さを直接決める
            Vec3 ahead = toVec3d(getForwardDirection()).multiply(1, 0, 1).normalize();
            double v = before.dot(ahead);
            v += Mth.clamp(rollSpeed - v, -ROLL_BRAKE, ROLL_ACCELERATION);
            setDeltaMovement(ahead.x * v, before.y, ahead.z * v);
            return;
        }
        if (movementY < 0) {
            before = before.scale(Mth.lerp(-movementY, 1.0f, getBrakeFactor()));
        }
        if (takeoffRoll() || !onGround()) {
            setDeltaMovement(before.lerp(getDeltaMovement(), onGround() ? TAKEOFF_THRUST : FLIGHT_THRUST));
        }
    }

    /** 加速を弱めた分、地面の抵抗で止まってしまわないようにする。 */
    @Override
    protected float getGroundDecay() {
        return takeoffRoll() || rolling() ? 1.0f : super.getGroundDecay();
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
            super.setInputs(ap.inputX, ap.inputY, ap.inputZ);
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
