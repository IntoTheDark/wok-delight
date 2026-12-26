package kitchen;

import kitchen.cookware.CookwareBlock;
import kitchen.cookware.CookwareRegistry;
import kitchen.cookware.KitchenwareRecipes;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.creativetab.v1.CreativeModeTabEvents;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockBehaviour;

public final class WokDelight implements ModInitializer {
    public static final Identifier ID = Identifier.fromNamespaceAndPath("wok_delight", "wok");
    public static final Identifier TOOL = Identifier.fromNamespaceAndPath("wok_delight", "spatula");
    public static CookwareBlock wok;
    public static Item spatula;

    @Override
    public void onInitialize() {
        KitchenwareRecipes.register();

        var toolKey = ResourceKey.create(Registries.ITEM, TOOL);
        spatula = Registry.register(BuiltInRegistries.ITEM, toolKey,
                new Item(new Item.Properties().setId(toolKey).stacksTo(1)));

        CookwareRegistry.initialize();

        CreativeModeTabEvents.modifyOutputEvent(ResourceKey.create(Registries.CREATIVE_MODE_TAB,
                Identifier.withDefaultNamespace("functional_blocks"))).register(output -> {
            for (CookwareRegistry.Registered r : CookwareRegistry.all()) {
                output.accept(r.block());
            }
            output.accept(spatula);
        });
    }
}
