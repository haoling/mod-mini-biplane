package com.haoling.minibiplane;

import com.haoling.minibiplane.client.VorClient;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/** 滑走路キットで敷く薄い板。模様ごとに 1 種類の PART を持つ。どこか 1 枚が無くなると、滑走路全体が片付く。 */
public class RunwayBlock extends Block {
    /** 模様。番号（number_行_列）の中身は、向きから決まる。 */
    public enum Part implements StringRepresentable {
        PLAIN, CENTER, KEYS, AIM, LEFT, RIGHT, LEFT_LIGHT(true), RIGHT_LIGHT(true),
        NUMBER_0_0, NUMBER_0_1, NUMBER_0_2, NUMBER_1_0, NUMBER_1_1, NUMBER_1_2;

        final boolean light;

        Part() {
            this(false);
        }

        Part(boolean light) {
            this.light = light;
        }

        @Override
        public String getSerializedName() {
            return name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    public static final DirectionProperty FACING = HorizontalDirectionalBlock.FACING;
    public static final EnumProperty<Part> PART = EnumProperty.create("part", Part.class);
    /** 停止線が引いてあるか。 */
    public static final BooleanProperty STOP = BooleanProperty.create("stop");
    private static final VoxelShape SHAPE = box(0, 0, 0, 16, 1, 16);

    public RunwayBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(PART, Part.PLAIN).setValue(STOP, false));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, PART, STOP);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    /** 手前の端から i 番目、中心から右へ c 列目の模様。反対の端は、向こうから見た模様にする。 */
    static BlockState tile(Direction ahead, int length, int i, int c) {
        BlockState state = MiniBiplaneMod.RUNWAY.get().defaultBlockState();
        if (i >= length - 5) {
            i = length - 1 - i;
            c = -c;
            ahead = ahead.getOpposite();
        }
        Part part;
        if (i == 0 || i == 1) {
            part = Part.KEYS;
        } else if (Math.abs(c) == VorStation.RUNWAY_SIDE) {
            boolean light = i % 5 == 0;
            part = c < 0 ? light ? Part.LEFT_LIGHT : Part.LEFT : light ? Part.RIGHT_LIGHT : Part.RIGHT;
        } else if (i == 3 || i == 4) {
            // 番号は 2 行 3 列。奥の行が文字の上半分
            part = Part.valueOf("NUMBER_" + (4 - i) + "_" + (c + 1));
        } else if (Math.abs(i - VorStation.TOUCHDOWN) <= 1 && c != 0) {
            part = Part.AIM;
        } else {
            part = c == 0 && i > 5 && i % 4 >= 2 ? Part.CENTER : Part.PLAIN;
        }
        return state.setValue(FACING, ahead).setValue(PART, part);
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moved) {
        if (level instanceof ServerLevel server && !newState.is(this)) {
            VorData data = VorData.get(server);
            VorStation station = data.runwayAt(pos);
            if (station != null) {
                // 先に登録を消して、残りを片付けるときにここへ戻ってこないようにする
                data.remove(server, station.pos());
                for (int i = 0; i < station.runway(); i++) {
                    for (int c = -VorStation.RUNWAY_SIDE; c <= VorStation.RUNWAY_SIDE; c++) {
                        BlockPos p = station.tile(i, c);
                        if (!p.equals(pos) && level.getBlockState(p).is(this)) {
                            level.setBlock(p, Blocks.AIR.defaultBlockState(), UPDATE_CLIENTS);
                        }
                    }
                }
            }
        }
        super.onRemove(state, level, pos, newState, moved);
    }

    /** 壊した人には、キットと、引いてあった停止線を返す。 */
    @Override
    public boolean onDestroyedByPlayer(BlockState state, Level level, BlockPos pos, Player player, boolean willHarvest, FluidState fluid) {
        VorStation station = level instanceof ServerLevel server ? VorData.get(server).runwayAt(pos) : null;
        int lines = 0;
        for (int i = 0; station != null && i < station.runway(); i++) {
            lines += StopLineBlock.isLine(level.getBlockState(station.tile(i, 0))) ? 1 : 0;
        }
        boolean removed = super.onDestroyedByPlayer(state, level, pos, player, willHarvest, fluid);
        if (removed && station != null && !player.isCreative()) {
            popResource(level, pos, RunwayKitItem.withLength(station.runway()));
            if (lines > 0) {
                popResource(level, pos, new ItemStack(MiniBiplaneMod.STOP_LINE_ITEM.get(), lines));
            }
        }
        return removed;
    }

    /** ふつうの右クリックには反応せず、飛行機などをそのまま置けるようにする。設定は、素手でしゃがむか、点検タブレットを持って右クリック。 */
    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!player.isSecondaryUseActive() && !player.getMainHandItem().is(MiniBiplaneMod.NAVAID_TABLET.get())) {
            return InteractionResult.PASS;
        }
        if (level.isClientSide) {
            VorClient.openEditor(pos);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    public ItemStack getCloneItemStack(BlockState state, HitResult target, LevelReader level, BlockPos pos, Player player) {
        return new ItemStack(MiniBiplaneMod.RUNWAY_KIT.get());
    }
}
