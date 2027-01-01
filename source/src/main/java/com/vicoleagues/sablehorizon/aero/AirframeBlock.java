package com.vicoleagues.sablehorizon.aero;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.api.contraption.transformable.TransformableBlockEntity;
import com.simibubi.create.api.schematic.nbt.PartialSafeNBT;
import com.simibubi.create.content.contraptions.StructureTransform;
import com.simibubi.create.content.equipment.wrench.IWrenchable;
import com.vicoleagues.sablehorizon.navigation.NavigationData;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.SoundType;
import com.vicoleagues.sablehorizon.cockpit.WorkshopSounds;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.EmptyBlockGetter;
import net.neoforged.neoforge.client.model.data.ModelData;
import net.neoforged.neoforge.client.model.data.ModelProperty;
import com.vicoleagues.sablehorizon.cockpit.CockpitContent;
import com.vicoleagues.sablehorizon.cockpit.NativeEngine;
import com.vicoleagues.sablehorizon.navigation.NavigationAccess;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.*;
import net.minecraft.world.level.block.state.properties.*;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.*;

/** Passive markers. One cockpit integrates the whole airframe. Only free trailing
 * edges on an assembled body publish a moving mesh. No per-block tickers. */
public class AirframeBlock extends Block implements EntityBlock, IWrenchable {
    public enum Kind {
        WING("airfoil"), AILERON("aileron"), ELEVATOR("elevator"), RUDDER("rudder"), GEAR("landing_gear");
        public final String id;
        Kind(String id){this.id=id;}
        public boolean movable(){return this==AILERON || this==ELEVATOR || this==RUDDER;}
        public boolean stackable(){return this==WING || this==AILERON;}
        boolean sharesPlane(Kind other){
            return this!=GEAR && other!=GEAR && (this==RUDDER)==(other==RUDDER);
        }
    }
    public static final DirectionProperty FACING=BlockStateProperties.HORIZONTAL_FACING;
    private static final VoxelShape FLAT=Block.box(0,5,0,16,11,16);
    private static final VoxelShape LOWER=Block.box(0,10,0,16,16,16), UPPER=Block.box(0,0,0,16,6,16);
    private static final VoxelShape FIN_Z=Block.box(5,0,0,11,16,16), FIN_X=Block.box(0,0,5,16,16,11);
    private static final VoxelShape WHEEL_Z=Shapes.or(Block.box(3,0,2,13,9,14),Block.box(2,8,4,14,16,12));
    private static final VoxelShape WHEEL_X=Shapes.or(Block.box(2,0,3,14,9,13),Block.box(4,8,2,12,16,14));
    public final Kind kind;

    public final boolean copycat;
    private static Properties properties(Kind kind){
        var surface=switch(kind){
            case GEAR -> WorkshopSounds.WHEEL;
            case WING -> WorkshopSounds.WING;
            default -> WorkshopSounds.HINGE;
        };
        var base=Properties.of().sound(surface).strength(2.0f).requiresCorrectToolForDrops().noOcclusion();
        return kind.stackable()?base.dynamicShape():base;
    }
    public AirframeBlock(Kind kind,boolean copycat) {
        super(properties(kind));
        this.kind=kind;
        this.copycat=copycat;
        registerDefaultState(defaultBlockState().setValue(FACING,Direction.NORTH));
    }
    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block,BlockState> builder){builder.add(FACING);}
    @Override public BlockState getStateForPlacement(BlockPlaceContext context){
        if(kind.stackable() && overLimit(context.getLevel(),context.getClickedPos())){
            if(context.getPlayer() instanceof ServerPlayer player)
                player.displayClientMessage(Component.translatable("sablehorizon.airframe.stack_limit"),true);
            return null;
        }
        var facing=context.getHorizontalDirection();
        if(kind!=Kind.GEAR && !context.replacingClickedOnBlock()){
            var source=context.getLevel().getBlockState(context.getClickedPos().relative(context.getClickedFace().getOpposite()));
            if(source.getBlock() instanceof AirframeBlock wing && kind.sharesPlane(wing.kind)){
                // Paired panels stay aligned even when sneaking. Rudders and elevators
                // keep vanilla facing on a deliberate, unassisted placement.
                var player=context.getPlayer();
                if(kind.stackable() && wing.kind.stackable() || player!=null && !player.isShiftKeyDown())
                    facing=source.getValue(FACING);
            }
        }
        return defaultBlockState().setValue(FACING,facing);
    }
    private boolean sameKind(BlockState state){
        return state.getBlock() instanceof AirframeBlock b && b.kind==kind;
    }
    // Test the column before placing, including when the player fills a gap
    // between two existing panels. Do not destroy blocks from older worlds.
    boolean overLimit(BlockGetter world,BlockPos pos){
        boolean above=sameKind(world.getBlockState(pos.above()));
        boolean below=sameKind(world.getBlockState(pos.below()));
        return above && below || above && sameKind(world.getBlockState(pos.above(2)))
                || below && sameKind(world.getBlockState(pos.below(2)));
    }
    /** Direction to the other half, +1 for lower, -1 for upper, zero for single.
     * Derived locally so rotation, removal, transfers and schematics cannot leave
     * dangling absolute links. An overlong legacy column stays unjoined. */
    public static int layer(BlockGetter world,BlockPos pos,BlockState state){
        if(world==null || !(state.getBlock() instanceof AirframeBlock block) || !block.kind.stackable())return 0;
        var above=world.getBlockState(pos.above());
        var below=world.getBlockState(pos.below());
        boolean up=block.sameKind(above);
        if(up==block.sameKind(below))return 0;
        int step=up?1:-1;
        var mate=step==1?above:below;
        return mate.getValue(FACING)==state.getValue(FACING) && !block.sameKind(world.getBlockState(pos.above(2*step)))?step:0;
    }
    @Override protected BlockState rotate(BlockState state,Rotation rotation){
        return state.setValue(FACING,rotation.rotate(state.getValue(FACING)));
    }
    @Override protected BlockState mirror(BlockState state,Mirror mirror){
        return state.setValue(FACING,mirror.mirror(state.getValue(FACING)));
    }
    @Override public BlockState getRotatedBlockState(BlockState state,Direction face){
        return rotate(state,Rotation.CLOCKWISE_90);
    }
    // Every wing layer is thinner than a full cube. Avoid calling layer() on the lighting
    // worker: looking up adjacent world blocks there can wait on a chunk during shutdown.
    @Override protected boolean propagatesSkylightDown(BlockState state,BlockGetter level,BlockPos pos){
        return kind.stackable()?state.getFluidState().isEmpty():super.propagatesSkylightDown(state,level,pos);
    }
    @Override protected VoxelShape getShape(BlockState state,BlockGetter level,BlockPos pos,CollisionContext ctx){
        boolean x=state.getValue(FACING).getAxis()==Direction.Axis.X;
        return switch(kind){
            case RUDDER -> x ? FIN_X : FIN_Z;
            case GEAR -> x ? WHEEL_X : WHEEL_Z;
            case ELEVATOR -> FLAT;
            case WING,AILERON -> switch(layer(level,pos,state)){
                case 1 -> LOWER;
                case -1 -> UPPER;
                default -> FLAT;
            };
        };
    }
    @Override public BlockEntity newBlockEntity(BlockPos pos,BlockState state){return new Marker(pos,state);}
    public static boolean joins(BlockState self,BlockState neighbor){
        return self.getBlock() instanceof AirframeBlock a && neighbor.getBlock() instanceof AirframeBlock b
                && a.kind.sharesPlane(b.kind) && self.getValue(FACING)==neighbor.getValue(FACING);
    }
    protected static boolean canEdit(ServerPlayer player,BlockPos pos){
        var level=player.serverLevel();
        if(!player.getAbilities().mayBuild || player.isSpectator() || !level.mayInteract(player,pos)
                || !NavigationAccess.inReach(player,level,pos))return false;
        var sub=NavigationAccess.subAt(level,pos);
        if(sub==null)return true;
        var binding=NavigationData.get(level).bindings.get(sub.getUniqueId());
        return binding==null || binding.owner.equals(player.getUUID()) || player.hasPermissions(2);
    }
    private static boolean supported(BlockState sample){
        if(sample==null || sample.isAir() || sample.getBlock() instanceof AirframeBlock || sample.hasBlockEntity()
                || sample.getRenderShape()!=RenderShape.MODEL || !sample.getFluidState().isEmpty()
                || !(sample.getBlock().asItem() instanceof BlockItem item) || item.getBlock()!=sample.getBlock())return false;
        // Never clone arbitrary block entity data, inventories, fluids or ticking behaviour.
        return sample.isCollisionShapeFullBlock(EmptyBlockGetter.INSTANCE,BlockPos.ZERO);
    }
    @Override protected ItemInteractionResult useItemOn(ItemStack stack,BlockState state,Level level,BlockPos pos,
            Player player,InteractionHand hand,BlockHitResult hit){
        if(hand!=InteractionHand.MAIN_HAND || kind==Kind.GEAR || player.isShiftKeyDown()
                || !(stack.getItem() instanceof BlockItem item))
            return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        boolean upgrade=!copycat && item.getBlock()==AllBlocks.COPYCAT_PANEL.get();
        if(!copycat && !upgrade || item.getBlock() instanceof AirframeBlock)
            return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        if(level.isClientSide)return ItemInteractionResult.SUCCESS;
        if(!(player instanceof ServerPlayer server) || !canEdit(server,pos))return ItemInteractionResult.FAIL;
        if(upgrade){
            var next=CockpitContent.copycat(kind).defaultBlockState().setValue(FACING,state.getValue(FACING));
            if(!level.setBlockAndUpdate(pos,next))return ItemInteractionResult.FAIL;
            stack.consume(1,player);
            server.displayClientMessage(Component.translatable("sablehorizon.airframe.upgraded"),true);
        }else{
            var sample=item.getBlock().defaultBlockState();
            if(!supported(sample) || !(level.getBlockEntity(pos) instanceof Marker marker)){
                server.displayClientMessage(Component.translatable("sablehorizon.airframe.unsupported"),true);
                return ItemInteractionResult.FAIL;
            }
            // A swatch is reusable. A skinned part never creates or drops a material item.
            if(sample.hasProperty(BlockStateProperties.AXIS)){
                var previous=marker.skin();
                sample=previous!=null && previous.is(sample.getBlock())?previous.cycle(BlockStateProperties.AXIS)
                        :sample.setValue(BlockStateProperties.AXIS,hit.getDirection().getAxis());
            }
            marker.paint(sample);
            server.displayClientMessage(Component.translatable("sablehorizon.airframe.painted",sample.getBlock().getName()),true);
        }
        level.playSound(null,pos,SoundEvents.BRUSH_GENERIC,SoundSource.BLOCKS,.6f,1.1f);
        return ItemInteractionResult.CONSUME;
    }
    @Override public SoundType getSoundType(BlockState state,net.minecraft.world.level.LevelReader world,BlockPos pos,Entity entity){
        if(copycat && world.getBlockEntity(pos) instanceof Marker marker){
            var cover=marker.skin();
            if(cover!=null && !(cover.getBlock() instanceof AirframeBlock))
                return cover.getSoundType(world,pos,entity);
        }
        return super.getSoundType(state,world,pos,entity);
    }
    @Override public BlockState getAppearance(BlockState state,BlockAndTintGetter level,BlockPos pos,Direction side,
            BlockState query,BlockPos queryPos){
        if(copycat){
            var look=level.getModelData(pos).get(Marker.LOOK);
            if(look!=null && look.skin!=null)return look.skin;
        }
        return state;
    }
    @Override protected InteractionResult useWithoutItem(BlockState state,Level level,BlockPos pos,Player player,BlockHitResult hit) {
        if(!player.getMainHandItem().isEmpty() || kind!=Kind.GEAR && player.getOffhandItem().getItem() instanceof WingItem)
            return InteractionResult.PASS;
        if(player instanceof ServerPlayer server){
            var marker=level.getBlockEntity(pos) instanceof Marker m?m:null;
            if(copycat && marker!=null && player.isShiftKeyDown() && marker.skin()!=null){
                if(!canEdit(server,pos))return InteractionResult.FAIL;
                marker.paint(null);
                level.playSound(null,pos,SoundEvents.BRUSH_GENERIC,SoundSource.BLOCKS,.6f,.8f);
                server.displayClientMessage(Component.translatable("sablehorizon.airframe.cleared"),true);
            }else{
                var message=Component.translatable("sablehorizon.airframe.facing",
                        getName(),Component.translatable("sablehorizon.direction."+state.getValue(FACING).getName()));
                if(marker!=null && marker.skin()!=null)message.append(" · ").append(marker.skin().getBlock().getName());
                server.displayClientMessage(message,true);
            }
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
    @Override public void appendHoverText(ItemStack stack,Item.TooltipContext context,List<Component> lines,TooltipFlag flag){
        super.appendHoverText(stack,context,lines,flag);
        lines.add(Component.translatable("sablehorizon.airframe."+kind.id).withStyle(ChatFormatting.AQUA));
        lines.add(Component.translatable("sablehorizon.airframe.orient").withStyle(ChatFormatting.GRAY));
        if(kind.stackable())lines.add(Component.translatable("sablehorizon.airframe.stack_hint").withStyle(ChatFormatting.GOLD));
        else if(kind==Kind.RUDDER || kind==Kind.ELEVATOR)
            lines.add(Component.translatable("sablehorizon.airframe."+kind.id+"_hint").withStyle(ChatFormatting.GOLD));
        if(kind!=Kind.GEAR)lines.add(Component.translatable("sablehorizon.airframe."+(copycat?"sample":"upgrade"))
                .withStyle(ChatFormatting.GOLD));
        if(copycat)lines.add(Component.translatable("sablehorizon.airframe.clear_hint").withStyle(ChatFormatting.GRAY));
    }
    @Override public void onRemove(BlockState from,Level level,BlockPos pos,BlockState to,boolean moving){
        super.onRemove(from,level,pos,to,moving);
        if(level instanceof ServerLevel server && from!=to)
            NativeEngine.Layout.invalidate(NavigationAccess.subAt(server,pos));
    }
    @Override public void onPlace(BlockState state,Level level,BlockPos pos,BlockState old,boolean moving){
        super.onPlace(state,level,pos,old,moving);
        if(level instanceof ServerLevel server && old!=state)
            NativeEngine.Layout.invalidate(NavigationAccess.subAt(server,pos));
    }

    public record Section(BlockPos pos,Kind kind,Direction face,boolean paired,GearSize size,ExternalWheels.Contact external){
        public Section(BlockPos pos,Kind kind,Direction face,boolean paired){this(pos,kind,face,paired,GearSize.MEDIUM,null);}
        public static Section offroad(BlockPos pos,ExternalWheels.Contact wheel){
            return new Section(pos,Kind.GEAR,wheel.axle()==Direction.Axis.X?Direction.NORTH:Direction.EAST,false,null,wheel);
        }
        public Section(BlockPos pos,Kind kind,Direction face){this(pos,kind,face,false);}
    }
    /** Mark matching pairs on the mutable layout before it is frozen. Geometry
     * from the loaded body only. No neighbour queries in the physics loop. */
    public static void pairPanels(List<Section> parts){
        Long2IntOpenHashMap index=null;
        for(int i=0;i<parts.size();i++){
            var part=parts.get(i);
            if(!part.kind.stackable())continue;
            if(index==null){
                index=new Long2IntOpenHashMap(parts.size());
                index.defaultReturnValue(-1);
            }
            index.put(part.pos.asLong(),i);
        }
        if(index==null)return;
        for(int i=0;i<parts.size();i++){
            var part=parts.get(i);
            if(!part.kind.stackable())continue;
            long at=part.pos.asLong();
            int above=index.get(BlockPos.offset(at,Direction.UP));
            int below=index.get(BlockPos.offset(at,Direction.DOWN));
            boolean up=above>=0 && parts.get(above).kind==part.kind;
            boolean down=below>=0 && parts.get(below).kind==part.kind;
            boolean paired=up!=down && parts.get(up?above:below).face==part.face;
            if(paired){
                int third=index.get(BlockPos.offset(at,0,up?2:-2,0));
                paired=third<0 || parts.get(third).kind!=part.kind;
            }
            if(paired!=part.paired)parts.set(i,new Section(part.pos,part.kind,part.face,paired));
        }
    }
    // One immutable appearance snapshot per change. The chunk builder publishes
    // a client-only trailing edge through the slot, without retaining a level or BE.
    public interface MovingMesh {}
    public static final class Look {
        public final BlockState skin;
        public final boolean assembled;
        public volatile MovingMesh blade;
        private Look(BlockState skin,boolean assembled){this.skin=skin;this.assembled=assembled;}
    }
    public static final class Marker extends BlockEntity implements PartialSafeNBT, TransformableBlockEntity {
        public static final ModelProperty<Look> LOOK=new ModelProperty<>();
        private BlockState skin;
        private Look look;
        private ModelData data;
        public BlockState skin(){return skin;}
        public MovingMesh blade(){return look==null?null:look.blade;}
        private boolean assembled(){
            var container=level!=null && level.isClientSide?SubLevelContainer.getContainer(level):null;
            return container!=null && container.inBounds(worldPosition);
        }
        @Override public ModelData getModelData(){
            if(data==null){
                var next=new Look(skin,assembled());
                // Keep the old flap visible while the new finish is being compiled.
                if(look!=null && next.assembled && look.assembled)next.blade=look.blade;
                look=next;
                data=ModelData.of(LOOK,look);
            }
            return data;
        }
        @Override public void onLoad(){
            // On live block replacement Sable may have already compiled the wing
            // before NeoForge calls onLoad. Keep the published slot in that case.
            if(look!=null && look.assembled!=assembled())data=null;
            super.onLoad();
            refreshLegacyStack();
            // A plot may be meshed on the render worker before its block entities
            // publish model data. Rebuild the section once on load for stock control
            // surfaces and wheels as well as the painted ones.
            if(level!=null && level.isClientSide && getBlockState().getBlock() instanceof AirframeBlock part
                    && (part.kind.movable() || part.kind==Kind.GEAR) && assembled()){
                var state=getBlockState();
                level.sendBlockUpdated(worldPosition,state,state,Block.UPDATE_CLIENTS);
            }
        }
        @Override public void setRemoved(){
            super.setRemoved();
            refreshLegacyStack();
        }
        // Normal redraws cover a one-block halo. The end of an overlong
        // imported column can also affect a panel two blocks away, in the
        // next section. Do not load a chunk just to invalidate its mesh.
        private void refreshLegacyStack(){
            if(level==null || !level.isClientSide || !(getBlockState().getBlock() instanceof AirframeBlock block)
                    || !block.kind.stackable())return;
            int step=switch(worldPosition.getY()&15){case 1 -> -1; case 14 -> 1; default -> 0;};
            if(step==0 || !level.hasChunkAt(worldPosition))return;
            var pos=worldPosition.above(step);
            var middle=level.getBlockState(pos);
            if(block.sameKind(middle) && block.sameKind(level.getBlockState(pos.above(step))))
                level.sendBlockUpdated(pos,middle,middle,Block.UPDATE_CLIENTS);
        }
        private void refresh(){
            data=null;
            if(level==null || !level.isClientSide)return;
            requestModelDataUpdate();
            var state=getBlockState();
            level.sendBlockUpdated(worldPosition,state,state,Block.UPDATE_CLIENTS);
        }
        private void paint(BlockState sample){
            if(skin==sample)return;
            skin=sample;data=null;setChanged();
            var state=getBlockState();
            level.sendBlockUpdated(worldPosition,state,state,Block.UPDATE_CLIENTS);
        }
        @Override public void writeSafe(CompoundTag tag,HolderLookup.Provider provider){
            if(skin!=null)tag.put("HorizonSkin",NbtUtils.writeBlockState(skin));
        }
        @Override protected void saveAdditional(CompoundTag tag,HolderLookup.Provider provider){
            super.saveAdditional(tag,provider);writeSafe(tag,provider);
        }
        @Override protected void loadAdditional(CompoundTag tag,HolderLookup.Provider provider){
            super.loadAdditional(tag,provider);
            BlockState next=null;
            if(getBlockState().getBlock() instanceof AirframeBlock part && part.copycat && tag.contains("HorizonSkin",10)){
                var sample=NbtUtils.readBlockState(provider.lookupOrThrow(Registries.BLOCK),tag.getCompound("HorizonSkin"));
                if(supported(sample))next=sample;
            }
            if(skin!=next){skin=next;refresh();}
        }
        @Override public CompoundTag getUpdateTag(HolderLookup.Provider provider){
            var tag=new CompoundTag();writeSafe(tag,provider);
            if(skin==null)tag.putBoolean("Bare",true);
            return tag;
        }
        @Override public ClientboundBlockEntityDataPacket getUpdatePacket(){return ClientboundBlockEntityDataPacket.create(this);}
        @Override public void transform(BlockEntity entity,StructureTransform t){
            if(skin!=null){skin=t.apply(skin);setChanged();refresh();}
        }
        private BlockState last;
        private Section section;
        public Marker(BlockPos pos,BlockState state){super(CockpitContent.AIRFRAME_ENTITY.get(),pos,state);}
        public Section section(){
            var state=getBlockState();
            if(state!=last||!section.pos().equals(worldPosition)){
                section=new Section(worldPosition.immutable(),((AirframeBlock)state.getBlock()).kind,state.getValue(FACING),false,
                        state.getBlock() instanceof LandingGearBlock?state.getValue(LandingGearBlock.SIZE):GearSize.MEDIUM,null);
                last=state;
            }
            return section;
        }
    }
}
