package com.haoling.minibiplane;

import immersive_aircraft.item.AircraftItem;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

@Mod(MiniBiplaneMod.MOD_ID)
public final class MiniBiplaneMod {
    public static final String MOD_ID = "minibiplane";
    /** BlueMap が入っているときだけ、地図に局を出す。 */
    static final boolean BLUEMAP = net.neoforged.fml.ModList.get().isLoaded("bluemap");

    /** 元の複葉機に対する縮尺。機体データは tools/gen_data.py で同じ値から作る。 */
    public static final float SCALE = 0.19f;

    private static final DeferredRegister<EntityType<?>> ENTITIES = DeferredRegister.create(Registries.ENTITY_TYPE, MOD_ID);
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(MOD_ID);

    public static final DeferredHolder<EntityType<?>, EntityType<MiniBiplaneEntity>> MINI_BIPLANE = ENTITIES.register("mini_biplane",
            () -> EntityType.Builder.<MiniBiplaneEntity>of(MiniBiplaneEntity::new, MobCategory.MISC)
                    .sized(1.75f * SCALE, 0.85f * SCALE)
                    .clientTrackingRange(12)
                    .build(MOD_ID + ":mini_biplane"));

    public static final DeferredItem<Item> MINI_BIPLANE_ITEM = ITEMS.register("mini_biplane",
            () -> new AircraftItem(new Item.Properties().stacksTo(1), level -> new MiniBiplaneEntity(MINI_BIPLANE.get(), level)));

    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(MOD_ID);
    public static final DeferredBlock<VorBlock> VOR = BLOCKS.registerBlock("vor", VorBlock::new,
            BlockBehaviour.Properties.of().mapColor(MapColor.QUARTZ).strength(1.5f, 6.0f).sound(SoundType.METAL).noOcclusion());
    public static final DeferredItem<BlockItem> VOR_ITEM = ITEMS.registerSimpleBlockItem(VOR);
    public static final DeferredBlock<IlsBlock> ILS = BLOCKS.registerBlock("ils", IlsBlock::new,
            BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_GRAY).strength(1.5f, 6.0f).sound(SoundType.METAL).noOcclusion().noCollission()
                    .forceSolidOn().pushReaction(PushReaction.BLOCK));
    public static final DeferredItem<BlockItem> ILS_ITEM = ITEMS.registerSimpleBlockItem(ILS);
    public static final DeferredBlock<RunwayBlock> RUNWAY = BLOCKS.registerBlock("runway", RunwayBlock::new,
            BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_GRAY).strength(1.5f, 1200.0f).sound(SoundType.STONE).noOcclusion().noCollission()
                    .forceSolidOn().pushReaction(PushReaction.BLOCK).noLootTable().lightLevel(state -> state.getValue(RunwayBlock.PART).light ? 10 : 0));
    public static final DeferredItem<RunwayKitItem> RUNWAY_KIT = ITEMS.registerItem("runway_kit", RunwayKitItem::new);
    public static final DeferredItem<NavaidTabletItem> NAVAID_TABLET = ITEMS.registerItem("navaid_tablet", NavaidTabletItem::new);

    public static final DeferredBlock<StopLineBlock> STOP_LINE = BLOCKS.registerBlock("stop_line", StopLineBlock::new,
            BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_YELLOW).strength(0.5f).sound(SoundType.STONE).noOcclusion().noCollission().pushReaction(PushReaction.DESTROY));
    public static final DeferredItem<StopLineItem> STOP_LINE_ITEM = ITEMS.registerItem("stop_line", StopLineItem::new);

    private static final ResourceKey<net.minecraft.world.item.CreativeModeTab> AIRCRAFT_TAB = ResourceKey.create(
            Registries.CREATIVE_MODE_TAB, ResourceLocation.fromNamespaceAndPath("immersive_aircraft", "immersive_aircraft"));

    public MiniBiplaneMod(IEventBus bus) {
        ENTITIES.register(bus);
        BLOCKS.register(bus);
        ITEMS.register(bus);
        bus.addListener(VorNetwork::register);
        if (BLUEMAP) {
            StationMap.init();
        }
        bus.addListener((BuildCreativeModeTabContentsEvent event) -> {
            if (event.getTabKey().equals(AIRCRAFT_TAB)) {
                event.accept(MINI_BIPLANE_ITEM);
                event.accept(VOR_ITEM);
                event.accept(ILS_ITEM);
                event.accept(RUNWAY_KIT);
                event.accept(NAVAID_TABLET);
                event.accept(STOP_LINE_ITEM);
            }
        });
    }
}
