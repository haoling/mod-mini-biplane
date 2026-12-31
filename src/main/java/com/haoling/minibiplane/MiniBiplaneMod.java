package com.haoling.minibiplane;

import immersive_aircraft.item.AircraftItem;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.item.Item;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

@Mod(MiniBiplaneMod.MOD_ID)
public final class MiniBiplaneMod {
    public static final String MOD_ID = "minibiplane";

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

    private static final ResourceKey<net.minecraft.world.item.CreativeModeTab> AIRCRAFT_TAB = ResourceKey.create(
            Registries.CREATIVE_MODE_TAB, ResourceLocation.fromNamespaceAndPath("immersive_aircraft", "immersive_aircraft"));

    public MiniBiplaneMod(IEventBus bus) {
        ENTITIES.register(bus);
        ITEMS.register(bus);
        bus.addListener((BuildCreativeModeTabContentsEvent event) -> {
            if (event.getTabKey().equals(AIRCRAFT_TAB)) {
                event.accept(MINI_BIPLANE_ITEM);
            }
        });
    }
}
