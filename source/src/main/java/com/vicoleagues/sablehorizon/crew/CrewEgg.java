package com.vicoleagues.sablehorizon.crew;

import java.util.function.Supplier;
import javax.annotation.Nullable;
import net.minecraft.core.dispenser.DispenseItemBehavior;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.common.DeferredSpawnEggItem;

/** Check before the vanilla egg or dispenser spends the item. The join event is the final guard. */
final class CrewEgg extends DeferredSpawnEggItem {
    CrewEgg(Supplier<EntityType<CrewAnimal>> type, int base, int trim, Properties properties) {
        super(type, base, trim, properties);
    }

    private boolean blocked(Level level, ItemStack stack, @Nullable Player player) {
        if (!(level instanceof ServerLevel world)) return false;
        var type = getType(stack);
        if (!CrewRoster.get(world.getServer()).occupied(type)) return false;
        if (player != null) player.displayClientMessage(
                Component.translatable("sablehorizon.crew.occupied", type.getDescription()), true);
        return true;
    }

    @Override public InteractionResult useOn(UseOnContext context) {
        return blocked(context.getLevel(), context.getItemInHand(), context.getPlayer())
                ? InteractionResult.FAIL : super.useOn(context);
    }

    @Override public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        var stack = player.getItemInHand(hand);
        return blocked(level, stack, player) ? InteractionResultHolder.fail(stack) : super.use(level, player, hand);
    }

    @Override protected DispenseItemBehavior createDispenseBehavior() {
        var vanilla = super.createDispenseBehavior();
        return (source, stack) -> blocked(source.level(), stack, null) ? stack : vanilla.dispense(source, stack);
    }
}
