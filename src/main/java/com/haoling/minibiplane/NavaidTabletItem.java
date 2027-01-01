package com.haoling.minibiplane;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.LevelReader;

import java.util.List;

/** 手に持っている間、置いてある VOR・ILS と進入コースが見える端末。表示そのものは client の IlsGuide。 */
public class NavaidTabletItem extends Item {
    public NavaidTabletItem(Properties properties) {
        super(properties.stacksTo(1));
    }

    public static boolean heldBy(Player player) {
        return player.getMainHandItem().is(MiniBiplaneMod.NAVAID_TABLET.get()) || player.getOffhandItem().is(MiniBiplaneMod.NAVAID_TABLET.get());
    }

    /** しゃがんでいても、局の設定を開けるようにする。 */
    @Override
    public boolean doesSneakBypassUse(ItemStack stack, LevelReader level, BlockPos pos, Player player) {
        return true;
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
        lines.add(Component.translatable("item.minibiplane.navaid_tablet.description").withStyle(ChatFormatting.GRAY));
    }
}
