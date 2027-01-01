package com.vicoleagues.sablehorizon.cockpit;

import com.vicoleagues.sablehorizon.SableHorizon;
import com.vicoleagues.sablehorizon.aero.AirframeBlock;
import com.vicoleagues.sablehorizon.aero.AirframeBlock.Kind;
import java.io.InputStream;
import java.security.MessageDigest;
import java.util.HexFormat;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import org.spongepowered.asm.service.MixinService;

public final class CockpitContent {
    private static final DeferredRegister<Block> BLOCKS = DeferredRegister.create(Registries.BLOCK, SableHorizon.ID);
    private static final DeferredRegister<Item> ITEMS = DeferredRegister.create(Registries.ITEM, SableHorizon.ID);
    private static final DeferredRegister<BlockEntityType<?>> TYPES = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, SableHorizon.ID);
    private static final DeferredRegister<CreativeModeTab> TABS = DeferredRegister.create(Registries.CREATIVE_MODE_TAB, SableHorizon.ID);
    private static final java.util.Map<Kind,DeferredHolder<Block,AirframeBlock>> AIRFRAME = new java.util.EnumMap<>(Kind.class);
    private static final java.util.Map<Kind,DeferredHolder<Block,AirframeBlock>> CLADDING = new java.util.EnumMap<>(Kind.class);
    static {
        for(Kind kind:Kind.values()){
            AIRFRAME.put(kind,registerPart(kind,false));
            if(kind!=Kind.GEAR)CLADDING.put(kind,registerPart(kind,true));
        }
    }
    private static DeferredHolder<Block,AirframeBlock> registerPart(Kind kind,boolean clad){
        String name=(clad?"copycat_":"")+kind.id;
        var holder=BLOCKS.register(name,()->kind==Kind.GEAR?new com.vicoleagues.sablehorizon.aero.LandingGearBlock():new AirframeBlock(kind,clad));
        ITEMS.register(name,()->kind!=Kind.GEAR?new com.vicoleagues.sablehorizon.aero.WingItem(holder.get())
                :new BlockItem(holder.get(),new Item.Properties()));
        return holder;
    }
    public static AirframeBlock part(Kind kind){return AIRFRAME.get(kind).get();}
    public static AirframeBlock copycat(Kind kind){return CLADDING.get(kind).get();}
    public static final DeferredHolder<BlockEntityType<?>,BlockEntityType<AirframeBlock.Marker>> AIRFRAME_ENTITY =
            TYPES.register("airframe",()->BlockEntityType.Builder.of(AirframeBlock.Marker::new,
                    java.util.stream.Stream.concat(AIRFRAME.values().stream(),CLADDING.values().stream())
                            .map(DeferredHolder::get).toArray(Block[]::new)).build(null));
    public static final DeferredHolder<Block, ShaftThruster> THRUSTER = BLOCKS.register("shaft_thruster",
            () -> new ShaftThruster(BlockBehaviour.Properties.of().sound(WorkshopSounds.MOTOR).strength(3.5f).requiresCorrectToolForDrops().noOcclusion()));
    public static final DeferredHolder<Item, BlockItem> THRUSTER_ITEM = ITEMS.register("shaft_thruster",
            () -> new BlockItem(THRUSTER.get(), new Item.Properties()));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<ShaftThruster.Motor>> THRUSTER_ENTITY =
            TYPES.register("shaft_thruster", () -> BlockEntityType.Builder.<ShaftThruster.Motor>of((pos,state) -> flightAvailable() && supportsLimitedAllocation() ? FlightAdapter.motor(pos,state) : new ShaftThruster.Motor(pos,state), THRUSTER.get()).build(null));
    public static final DeferredHolder<Block, CockpitBlock> CAB = BLOCKS.register("blaze_cockpit", () -> new CockpitBlock(BlockBehaviour.Properties.of().sound(WorkshopSounds.CAB).strength(3.5f).requiresCorrectToolForDrops().noOcclusion()));
    public static final DeferredHolder<Item, BlockItem> CAB_ITEM = ITEMS.register("blaze_cockpit", () -> new BlockItem(CAB.get(), new Item.Properties()));
    public static final DeferredHolder<Block, Block> RADAR = BLOCKS.register("radar_scanner", () -> new InformationalBlock(BlockBehaviour.Properties.of().sound(WorkshopSounds.RADAR)
            .isRedstoneConductor((s,w,p)->!w.getBlockState(p.above()).is(CockpitContent.STATION.get())).strength(2.5f).requiresCorrectToolForDrops().noOcclusion()));
    public static final DeferredHolder<Item, BlockItem> RADAR_ITEM = ITEMS.register("radar_scanner", () -> new BlockItem(RADAR.get(), new Item.Properties()));
    public static final DeferredHolder<Block, VehicleStationBlock> STATION = BLOCKS.register("vehicle_station", () -> new VehicleStationBlock(BlockBehaviour.Properties.of().sound(WorkshopSounds.STATION).strength(3.5f).requiresCorrectToolForDrops().noOcclusion()));
    public static final DeferredHolder<Item, BlockItem> STATION_ITEM = ITEMS.register("vehicle_station", () -> new BlockItem(STATION.get(), new Item.Properties()));
    public static final DeferredHolder<Block,LookHereBlock> LOOK_HERE=BLOCKS.register("look_here",()->new LookHereBlock(BlockBehaviour.Properties.of().sound(WorkshopSounds.GAUGE).strength(2.5f).requiresCorrectToolForDrops().noOcclusion()));
    public static final DeferredHolder<Item,BlockItem> LOOK_ITEM=ITEMS.register("look_here",()->new BlockItem(LOOK_HERE.get(),new Item.Properties()));
    public static final DeferredHolder<BlockEntityType<?>,BlockEntityType<LookHereBlockEntity>> LOOK_ENTITY=TYPES.register("look_here",()->BlockEntityType.Builder.of(LookHereBlockEntity::new,LOOK_HERE.get()).build(null));
    public static final DeferredHolder<Block, com.vicoleagues.sablehorizon.control.PilotBlock> PILOT = BLOCKS.register("vehicle_controller",
            () -> new com.vicoleagues.sablehorizon.control.PilotBlock(BlockBehaviour.Properties.of().sound(WorkshopSounds.CONTROLS).strength(2.5f).requiresCorrectToolForDrops().noOcclusion()));
    public static final DeferredHolder<Item, BlockItem> PILOT_ITEM = ITEMS.register("vehicle_controller",
            () -> new BlockItem(PILOT.get(), new Item.Properties()));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<com.vicoleagues.sablehorizon.control.PilotBlockEntity>> PILOT_ENTITY =
            TYPES.register("vehicle_controller", () -> BlockEntityType.Builder.of(
                    com.vicoleagues.sablehorizon.control.PilotBlockEntity::new, PILOT.get()).build(null));
    public static final DeferredHolder<Item, EngineLinker> LINKER = ITEMS.register("engine_linker", EngineLinker::new);
    public static final DeferredHolder<Item, Item> SCHEDULE = ITEMS.register("navigation_schedule", () -> new com.vicoleagues.sablehorizon.navigation.NavigationScheduleItem(new Item.Properties().stacksTo(1)));
    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> TAB = TABS.register("main", () -> CreativeModeTab.builder()
            .title(Component.translatable("itemGroup.sablehorizon"))
            .icon(() -> CAB_ITEM.get().getDefaultInstance())
            .displayItems((parameters, output) -> {
                output.accept(CAB_ITEM.get()); output.accept(THRUSTER_ITEM.get());
                for(Kind kind:Kind.values())output.accept(part(kind));
                for(Kind kind:CLADDING.keySet())output.accept(copycat(kind));
                output.accept(RADAR_ITEM.get());
                output.accept(STATION_ITEM.get()); output.accept(SCHEDULE.get());
                output.accept(LOOK_ITEM.get()); output.accept(PILOT_ITEM.get()); output.accept(LINKER.get());
                output.accept(com.vicoleagues.sablehorizon.crew.Crew.CAPTAIN_EGG.get());
                output.accept(com.vicoleagues.sablehorizon.crew.Crew.FIRST_OFFICER_EGG.get());
            }).build());
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<BlockEntity>> CAB_ENTITY = TYPES.register("blaze_cockpit",
            () -> BlockEntityType.Builder.<BlockEntity>of((pos, state) -> flightAvailable()
                    ? FlightAdapter.create(pos, state)
                    : new com.vicoleagues.sablehorizon.compat.flight.NativeCockpit(pos, state), CAB.get()).build(null));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<MachineInfoBlockEntity>> INFO_ENTITY = TYPES.register("machine_info",
            () -> BlockEntityType.Builder.of(MachineInfoBlockEntity::new, RADAR.get(), STATION.get()).build(null));
    private static Boolean available;
    private static boolean allocationProfile;
    public static boolean supportsLimitedAllocation() { return allocationProfile; }
    public static synchronized boolean flightAvailable() {
        if (available != null) return available;
        available = false;
        if (!FlightAdapter.INCLUDED || !ModList.get().isLoaded("create_flight_control")) return false;
        try (InputStream manifest = MixinService.getService().getResourceAsStream("sablehorizon-flight-abi.properties")) {
            var properties = new java.util.Properties();
            if (manifest == null) throw new IllegalStateException("missing Flight Control ABI manifest");
            properties.load(manifest);
            // Match a complete API set. Mixing individually accepted classes can break linkage.
            var profile = MessageDigest.getInstance("SHA-256");
            var digest = MessageDigest.getInstance("SHA-256");
            for (var name : properties.getProperty("classes", "").split(",")) {
                if (!name.startsWith("ace/flight/")) throw new IllegalStateException("invalid flight manifest");
                try (InputStream input = MixinService.getService().getResourceAsStream(name)) {
                    if (input == null) throw new IllegalStateException("missing " + name);
                    profile.update(digest.digest(input.readAllBytes()));
                }
            }
            String signature = HexFormat.of().formatHex(profile.digest());
            String version = properties.getProperty(signature);
            if (version == null) throw new IllegalStateException("unknown Flight Control API " + signature);
            SableHorizon.LOG.info("Cockpit matched Flight Control {} API", version);
            allocationProfile = "0.6.2".equals(version);
            available = true;
        } catch (Exception failure) { SableHorizon.LOG.warn("Using native cockpit: {}", failure.getMessage()); }
        return available;
    }
    public static void register(IEventBus bus) { BLOCKS.register(bus); ITEMS.register(bus); TYPES.register(bus); TABS.register(bus); }
    private CockpitContent() {}
}
