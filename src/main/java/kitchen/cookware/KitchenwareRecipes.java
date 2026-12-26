package kitchen.cookware;

import com.pockyl.handson_delight.KitchenRecipes;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemStackTemplate;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.Level;
import vectorwing.farmersdelight.common.crafting.CookingPotRecipe;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

public final class KitchenwareRecipes {
    public static final Identifier ID = Identifier.fromNamespaceAndPath("wok_delight", "kitchenware");
    public static RecipeType<KitchenwareRecipe> TYPE;
    public static RecipeSerializer<KitchenwareRecipe> SERIALIZER;
    private static boolean registered;

    private KitchenwareRecipes() {
    }

    public static synchronized void register() {
        if (registered) return;
        TYPE = Registry.register(BuiltInRegistries.RECIPE_TYPE, ID, newType());
        SERIALIZER = Registry.register(BuiltInRegistries.RECIPE_SERIALIZER, ID, newSerializer());
        KitchenRecipes.sync(() -> TYPE);
        registered = true;
    }

    public static synchronized void initStandalone() {
        if (TYPE != null) return;
        TYPE = newType();
        SERIALIZER = newSerializer();
        KitchenRecipes.sync(() -> TYPE);
    }

    private static RecipeType<KitchenwareRecipe> newType() {
        return new RecipeType<KitchenwareRecipe>() {
            @Override
            public String toString() {
                return ID.toString();
            }
        };
    }

    private static RecipeSerializer<KitchenwareRecipe> newSerializer() {
        return new RecipeSerializer<>(KitchenwareRecipe.MAP_CODEC, KitchenwareRecipe.STREAM_CODEC);
    }

    public static List<RecipeHolder<CookingPotRecipe>> forCookware(Level level, String kind) {
        if (level == null) return List.of();
        return filterTyped(KitchenRecipes.all(level, TYPE), kind);
    }

    public static List<RecipeHolder<CookingPotRecipe>> filterTyped(Collection<? extends RecipeHolder<?>> holders, String kind) {
        List<RecipeHolder<CookingPotRecipe>> out = new ArrayList<>();
        for (RecipeHolder<?> holder : holders) {
            if (holder.value() instanceof KitchenwareRecipe kr && kr.matchesCookware(kind)) {
                out.add(new RecipeHolder<CookingPotRecipe>(holder.id(), kr));
            }
        }
        out.sort(Comparator.comparing(h -> h.id().identifier().toString()));
        return out;
    }

    public static Optional<RecipeHolder<CookingPotRecipe>> findForKind(
            List<RecipeHolder<CookingPotRecipe>> recipes, List<ItemStack> inputs) {
        for (RecipeHolder<CookingPotRecipe> holder : recipes) {
            if (KitchenwareRecipe.matchesInput(holder.value().input(), inputs)) {
                return Optional.of(holder);
            }
        }
        return Optional.empty();
    }

    public static ItemStackTemplate stationTemplate(String kind) {
        Item item = CookwareRegistry.representativeItem(kind);
        return new ItemStackTemplate(item != null ? item : Items.CAULDRON, 1);
    }
}
