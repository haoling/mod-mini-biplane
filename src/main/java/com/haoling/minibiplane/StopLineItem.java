package com.haoling.minibiplane;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;

/** 停止線。キットの滑走路に使うと、その列の端から端まで線を引く。もう一度使うと消えて、手元に戻る。 */
public class StopLineItem extends BlockItem {
    public StopLineItem(Properties properties) {
        super(MiniBiplaneMod.STOP_LINE.get(), properties);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Level level = context.getLevel();
        BlockPos pos = context.getClickedPos();
        Player player = context.getPlayer();
        BlockState clicked = level.getBlockState(pos);
        if (!clicked.is(MiniBiplaneMod.RUNWAY.get()) || player == null) {
            return super.useOn(context);
        }
        if (!(level instanceof ServerLevel server)) {
            return InteractionResult.SUCCESS;
        }
        ItemStack stack = context.getItemInHand();
        VorStation station = VorData.get(server).runwayAt(pos);
        if (station == null) {
            return InteractionResult.FAIL;
        }
        int row = station.row(pos);
        for (int c = -VorStation.RUNWAY_SIDE; c <= VorStation.RUNWAY_SIDE; c++) {
            BlockPos p = station.tile(row, c);
            if (!level.mayInteract(player, p) || !player.mayUseItemAt(p, Direction.UP, stack)) {
                player.displayClientMessage(Component.translatable("minibiplane.runway.denied"), true);
                return InteractionResult.FAIL;
            }
        }
        boolean draw = !clicked.getValue(RunwayBlock.STOP);
        for (int c = -VorStation.RUNWAY_SIDE; c <= VorStation.RUNWAY_SIDE; c++) {
            BlockPos p = station.tile(row, c);
            BlockState state = level.getBlockState(p);
            if (state.is(MiniBiplaneMod.RUNWAY.get())) {
                level.setBlockAndUpdate(p, state.setValue(RunwayBlock.STOP, draw));
            }
        }
        if (draw) {
            stack.consume(1, player);
        } else if (!player.hasInfiniteMaterials()) {
            player.getInventory().placeItemBackInInventory(new ItemStack(this));
        }
        level.playSound(null, pos, SoundEvents.STONE_PLACE, SoundSource.BLOCKS, 1.0f, draw ? 1.2f : 0.8f);
        // 接地点より手前の線は、着陸のときに使われない
        player.displayClientMessage(Component.translatable(!draw ? "minibiplane.stop.removed" : row <= VorStation.TOUCHDOWN ? "minibiplane.stop.before" : "minibiplane.stop.drawn",
                row - VorStation.TOUCHDOWN), true);
        return InteractionResult.CONSUME;
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
        lines.add(Component.translatable("minibiplane.stop.help").withStyle(ChatFormatting.GRAY));
    }
}
