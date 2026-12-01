package com.vicoleagues.sablehorizon.navigation;

import com.vicoleagues.sablehorizon.cockpit.CockpitContent;
import com.vicoleagues.sablehorizon.cockpit.MachineInfoBlockEntity;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;

public final class NavigationScheduleItem extends Item {
    public NavigationScheduleItem(Properties properties) { super(properties); }
    @Override public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        if(player instanceof ServerPlayer server) NavigationMenus.openSchedule(server,hand);
        return InteractionResultHolder.sidedSuccess(player.getItemInHand(hand),level.isClientSide);
    }
    @Override public InteractionResult useOn(UseOnContext context) {
        if(context.getLevel().isClientSide)return InteractionResult.SUCCESS;
        if(!(context.getPlayer() instanceof ServerPlayer player)||!(context.getLevel() instanceof ServerLevel level))return InteractionResult.PASS;
        try {
            if(!player.getAbilities().mayBuild||!NavigationAccess.inReach(player,level,context.getClickedPos()))throw new IllegalStateException("不能操作该位置");
            var stack=context.getItemInHand();var entity=NavigationAccess.entity(level,context.getClickedPos());
            if(entity instanceof MachineInfoBlockEntity station&&station.getBlockState().is(CockpitContent.STATION.get())) {
                var record=station.station();var oldRoute=NavigationRoute.fromItem(stack);var stops=new ArrayList<>(oldRoute.stops());
                stops.add(new NavigationRoute.Stop(record.id(),100));NavigationRoute.toItem(stack,oldRoute.withStops(stops));
                player.displayClientMessage(Component.literal("已添加站点："+record.name()),true);return InteractionResult.SUCCESS;
            }
            var sub=NavigationAccess.subAt(level,context.getClickedPos());
            if(sub==null)return use(level,player,context.getHand()).getResult();
            var old=NavigationData.get(level).bindings.get(sub.getUniqueId());
            if(old!=null&&!old.owner.equals(player.getUUID())&&!player.hasPermissions(2))throw new IllegalStateException("只有绑定者或管理员可更改该路线");
            var route=NavigationRoute.fromItem(stack);NavigationRoute.toItem(stack,route);
            NavigationService.bind(level,sub,player.getUUID(),NavigationRoute.itemId(stack),route);
            player.displayClientMessage(Component.literal("已绑定循环导航；只有有效绑定的结构可离线驻留"),false);
            return InteractionResult.SUCCESS;
        } catch(IllegalArgumentException|IllegalStateException failure) {
            player.displayClientMessage(Component.literal(failure.getMessage()),true);return InteractionResult.FAIL;
        }
    }
    @Override public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flags) {
        tooltip.add(Component.translatable("sablehorizon.schedule.stops",NavigationRoute.fromItem(stack).stops().size()));
        tooltip.add(Component.translatable("sablehorizon.schedule.cruise_y",NavigationRoute.fromItem(stack).cruiseHeight()));
        var route=NavigationRoute.fromItem(stack);
        tooltip.add(Component.translatable("sablehorizon.schedule.motion",route.maxSpeed(),route.maxAcceleration()));
        tooltip.add(Component.translatable(route.pid().equals(NavigationPidSettings.DEFAULT)?"sablehorizon.schedule.pid_default":"sablehorizon.schedule.pid_custom"));
        tooltip.add(Component.translatable("sablehorizon.schedule.usage"));
    }
}
