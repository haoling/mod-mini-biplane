package com.haoling.minibiplane;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.common.util.BlockSnapshot;
import net.neoforged.neoforge.event.EventHooks;

import java.util.ArrayList;
import java.util.List;

/** 平らな地面に、滑走路と ILS を一度に敷く道具。しゃがんで右クリックすると長さが変わる。 */
public class RunwayKitItem extends Item {
    private static final int[] LENGTHS = {40, 60, 80, 100};
    private static final String LENGTH = "runway_length";

    public RunwayKitItem(Properties properties) {
        super(properties);
    }

    public static int length(ItemStack stack) {
        int n = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag().getInt(LENGTH);
        for (int l : LENGTHS) {
            if (l == n) {
                return n;
            }
        }
        return LENGTHS[0];
    }

    static ItemStack withLength(int length) {
        ItemStack stack = new ItemStack(MiniBiplaneMod.RUNWAY_KIT.get());
        setLength(stack, length);
        return stack;
    }

    private static void setLength(ItemStack stack, int length) {
        // 初めの長さのものは印を付けず、新品と重ねられるようにする
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> {
            tag.remove(LENGTH);
            if (length != LENGTHS[0]) {
                tag.putInt(LENGTH, length);
            }
        });
    }

    /** 敷く場所。手前の端の中央から、pilot の向きへ伸びる。 */
    public record Plan(BlockPos start, Direction ahead, int length) {
        public BlockPos tile(int i, int c) {
            return start.relative(ahead, i).relative(ahead.getClockWise(), c);
        }

        /** 敷けない場所。空いていて、下が平らで、すぐ上もふさがっていないこと。 */
        public List<BlockPos> problems(Level level) {
            List<BlockPos> list = new ArrayList<>();
            for (int i = 0; i < length; i++) {
                for (int c = -VorStation.RUNWAY_SIDE; c <= VorStation.RUNWAY_SIDE; c++) {
                    BlockPos p = tile(i, c);
                    if (!fits(level, p)) {
                        list.add(p);
                    }
                }
            }
            return list;
        }

        private static boolean fits(Level level, BlockPos p) {
            if (!level.isLoaded(p) || level.isOutsideBuildHeight(p)) {
                return false;
            }
            BlockState state = level.getBlockState(p);
            return state.canBeReplaced() && state.getFluidState().isEmpty()
                    && level.getBlockState(p.below()).isFaceSturdy(level, p.below(), Direction.UP)
                    && level.getBlockState(p.above()).getCollisionShape(level, p.above()).isEmpty();
        }
    }

    public static Plan plan(Level level, BlockPos clicked, Player player, ItemStack stack) {
        BlockState state = level.getBlockState(clicked);
        // 草や雪の上を指したときは、その場所に敷く
        BlockPos start = state.canBeReplaced() ? clicked : clicked.above();
        return new Plan(start.immutable(), player.getDirection(), length(stack));
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Player player = context.getPlayer();
        Level level = context.getLevel();
        if (player == null) {
            return InteractionResult.PASS;
        }
        if (player.isSecondaryUseActive()) {
            nextLength(level, player, context.getItemInHand());
            return InteractionResult.sidedSuccess(level.isClientSide);
        }
        if (!(level instanceof ServerLevel server)) {
            return InteractionResult.SUCCESS;
        }
        ItemStack stack = context.getItemInHand();
        Plan plan = plan(level, context.getClickedPos(), player, stack);
        List<BlockPos> problems = plan.problems(level);
        if (!problems.isEmpty()) {
            BlockPos p = problems.getFirst();
            player.displayClientMessage(Component.translatable("minibiplane.runway.uneven", problems.size(), p.getX(), p.getY(), p.getZ()), true);
            return InteractionResult.FAIL;
        }
        if (!build(server, player, stack, plan)) {
            player.displayClientMessage(Component.translatable("minibiplane.runway.denied"), true);
            return InteractionResult.FAIL;
        }
        stack.consume(1, player);
        level.playSound(null, plan.start(), SoundEvents.STONE_PLACE, SoundSource.BLOCKS, 1.0f, 0.8f);
        player.displayClientMessage(Component.translatable("minibiplane.runway.built"), true);
        return InteractionResult.CONSUME;
    }

    private static boolean build(ServerLevel level, Player player, ItemStack stack, Plan plan) {
        List<BlockSnapshot> before = new ArrayList<>();
        for (int i = 0; i < plan.length(); i++) {
            for (int c = -VorStation.RUNWAY_SIDE; c <= VorStation.RUNWAY_SIDE; c++) {
                BlockPos p = plan.tile(i, c);
                if (!level.mayInteract(player, p) || !player.mayUseItemAt(p, Direction.UP, stack)) {
                    return false;
                }
                before.add(BlockSnapshot.create(level.dimension(), level, p));
            }
        }
        for (int i = 0; i < plan.length(); i++) {
            for (int c = -VorStation.RUNWAY_SIDE; c <= VorStation.RUNWAY_SIDE; c++) {
                // 背の高い草の上半分が残らないよう、先に周りへ知らせながら消す
                BlockPos p = plan.tile(i, c);
                if (!level.getBlockState(p).isAir()) {
                    level.removeBlock(p, false);
                }
                level.setBlock(p, RunwayBlock.tile(plan.ahead(), plan.length(), i, c), Block.UPDATE_CLIENTS);
            }
        }
        // 保護された土地では、ほかの mod がここで止める
        if (EventHooks.onMultiBlockPlace(player, before, Direction.UP)) {
            for (BlockSnapshot s : before) {
                s.restoreToLocation(level, s.getPos(), Block.UPDATE_CLIENTS);
            }
            return false;
        }
        VorData.get(level).add(level, plan.tile(VorStation.TOUCHDOWN, 0), (int) plan.ahead().toYRot(), plan.length());
        return true;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (!player.isSecondaryUseActive()) {
            return InteractionResultHolder.pass(stack);
        }
        nextLength(level, player, stack);
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }

    private static void nextLength(Level level, Player player, ItemStack stack) {
        int now = length(stack), next = LENGTHS[0];
        for (int l : LENGTHS) {
            if (l > now) {
                next = l;
                break;
            }
        }
        if (!level.isClientSide) {
            setLength(stack, next);
            player.displayClientMessage(Component.translatable("minibiplane.runway.length", next), true);
        }
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
        lines.add(Component.translatable("minibiplane.runway.length", length(stack)).withStyle(net.minecraft.ChatFormatting.GRAY));
        lines.add(Component.translatable("minibiplane.runway.help").withStyle(net.minecraft.ChatFormatting.GRAY));
    }
}
