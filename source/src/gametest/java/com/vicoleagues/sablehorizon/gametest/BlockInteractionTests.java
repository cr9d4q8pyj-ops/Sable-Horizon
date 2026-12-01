package com.vicoleagues.sablehorizon.gametest;

import com.mojang.authlib.GameProfile;
import com.simibubi.create.AllItems;
import com.simibubi.create.api.equipment.goggles.IHaveGoggleInformation;
import com.vicoleagues.sablehorizon.cockpit.CockpitContent;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("sablehorizon")
@PrefixGameTestTemplate(false)
public final class BlockInteractionTests {
    @GameTest(template="empty", batch="interaction")
    public static void gogglesAndSurvivalWrenchPickup(GameTestHelper helper) {
        List<Block> blocks=List.of(CockpitContent.CAB.get(),CockpitContent.RADAR.get(),CockpitContent.STATION.get());
        for(int i=0;i<blocks.size();i++) {
            BlockPos pos=helper.absolutePos(new BlockPos(1+i,2,1));
            helper.getLevel().setBlockAndUpdate(pos,blocks.get(i).defaultBlockState());
            var entity=helper.getLevel().getBlockEntity(pos);
            helper.assertTrue(entity instanceof IHaveGoggleInformation,"missing goggles interface");
            var tooltip=new ArrayList<Component>();
            helper.assertTrue(((IHaveGoggleInformation)entity).addToGoggleTooltip(tooltip,false)&&!tooltip.isEmpty(),"empty goggles tooltip");
            dismantle(helper,pos);
        }
        helper.succeed();
    }

    /** Uses the real Create wrench item, loot table and survival player inventory. */
    static void dismantle(GameTestHelper helper,BlockPos pos) {
        var level=helper.getLevel();var item=level.getBlockState(pos).getBlock().asItem();
        var player=FakePlayerFactory.get(level,new GameProfile(UUID.randomUUID(),"HorizonWrench"));
        player.setGameMode(GameType.SURVIVAL);player.setShiftKeyDown(true);
        var wrench=AllItems.WRENCH.asStack();player.setItemInHand(InteractionHand.MAIN_HAND,wrench);
        var hit=new BlockHitResult(Vec3.atCenterOf(pos),Direction.UP,pos,false);
        wrench.useOn(new UseOnContext(player,InteractionHand.MAIN_HAND,hit));
        helper.assertTrue(level.getBlockState(pos).isAir(),"wrench did not remove block");
        int count=player.getInventory().items.stream().filter(stack->stack.is(item)).mapToInt(net.minecraft.world.item.ItemStack::getCount).sum();
        helper.assertTrue(count==1,"survival wrench pickup did not return exactly one block: "+count);
    }
}
