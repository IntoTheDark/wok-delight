package kitchen.cookware;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemStackTemplate;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.PlacementInfo;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeBookCategories;
import net.minecraft.world.item.crafting.RecipeBookCategory;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.display.RecipeDisplay;
import net.minecraft.world.item.crafting.display.ShapelessCraftingRecipeDisplay;
import net.minecraft.world.item.crafting.display.SlotDisplay;
import net.minecraft.world.level.Level;
import vectorwing.farmersdelight.common.crafting.CookingPotBookCategory;
import vectorwing.farmersdelight.common.crafting.CookingPotRecipe;
import vectorwing.farmersdelight.refabricated.inventory.RecipeWrapper;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public class KitchenwareRecipe extends CookingPotRecipe {
    public static final Optional<ItemStackTemplate> DEFAULT_CONTAINER = Optional.of(new ItemStackTemplate(Items.BOWL, 1));

    private final String cookware;
    private final List<Ingredient> recipeIngredients;
    private final ItemStackTemplate recipeResult;
    private final Optional<ItemStackTemplate> recipeContainer;
    private final int time;
    private final float xp;

    public KitchenwareRecipe(String group, String cookware, CookingPotBookCategory category,
            List<Ingredient> ingredients, ItemStackTemplate result, Optional<ItemStackTemplate> container,
            float experience, int cookingTime) {
        super(group == null ? "" : group, category == null ? CookingPotBookCategory.MEALS : category,
                List.copyOf(ingredients), result, container != null ? container : Optional.empty(),
                experience, Math.max(1, cookingTime));
        this.cookware = cookware == null || cookware.isBlank() ? "wok" : cookware.trim();
        this.recipeIngredients = List.copyOf(ingredients);
        this.recipeResult = result;
        this.recipeContainer = container != null ? container : Optional.empty();
        this.time = Math.max(1, cookingTime);
        this.xp = experience;
    }

    public String cookware() {
        return cookware;
    }

    public boolean matchesCookware(String blockKind) {
        return "*".equals(cookware) || cookware.equals(blockKind);
    }

    @Override
    public List<Ingredient> input() {
        return recipeIngredients;
    }

    @Override
    public ItemStackTemplate result() {
        return recipeResult;
    }

    @Override
    public ItemStackTemplate container() {
        return recipeContainer.orElse(null);
    }

    public Optional<ItemStackTemplate> containerOptional() {
        return recipeContainer;
    }

    @Override
    public int getCookTime() {
        return time;
    }

    @Override
    public float getExperience() {
        return xp;
    }

    @Override
    public RecipeSerializer<? extends Recipe<RecipeWrapper>> getSerializer() {
        return KitchenwareRecipes.SERIALIZER;
    }

    @Override
    public RecipeType<? extends Recipe<RecipeWrapper>> getType() {
        return KitchenwareRecipes.TYPE;
    }

    @Override
    public boolean matches(RecipeWrapper wrapper, Level level) {
        List<ItemStack> slots = new ArrayList<>();
        for (int i = 0; i < Math.min(6, wrapper.size()); i++) {
            slots.add(wrapper.getItem(i));
        }
        return matchesInput(recipeIngredients, slots);
    }

    public boolean matchesInputs(List<ItemStack> slots) {
        return matchesInput(recipeIngredients, slots);
    }

    public static boolean matchesInput(List<Ingredient> ingredients, List<ItemStack> slots) {
        List<ItemStack> present = new ArrayList<>();
        for (ItemStack stack : slots) {
            if (stack != null && !stack.isEmpty()) present.add(stack);
        }
        return matchGeneric(ingredients, present, Ingredient::test);
    }

    public static boolean matchesItems(List<Ingredient> ingredients, List<net.minecraft.world.item.Item> items) {
        return matchGeneric(ingredients, items,
                (ing, item) -> ing.acceptsItem(net.minecraft.core.registries.BuiltInRegistries.ITEM.wrapAsHolder(item)));
    }

    private static <T> boolean matchGeneric(List<Ingredient> ingredients, List<T> present,
            java.util.function.BiPredicate<Ingredient, T> tester) {
        if (ingredients == null || ingredients.isEmpty() || present.size() != ingredients.size()) return false;
        return matchBacktrack(ingredients, present, tester, new boolean[ingredients.size()], 0);
    }

    private static <T> boolean matchBacktrack(List<Ingredient> ingredients, List<T> present,
            java.util.function.BiPredicate<Ingredient, T> tester, boolean[] used, int index) {
        if (index == present.size()) return true;
        T value = present.get(index);
        for (int i = 0; i < ingredients.size(); i++) {
            if (!used[i] && tester.test(ingredients.get(i), value)) {
                used[i] = true;
                if (matchBacktrack(ingredients, present, tester, used, index + 1)) return true;
                used[i] = false;
            }
        }
        return false;
    }

    @Override
    public ItemStack assemble(RecipeWrapper wrapper) {
        return recipeResult.create();
    }

    public ItemStack resultStack() {
        return recipeResult.create();
    }

    @Override
    public PlacementInfo placementInfo() {
        return PlacementInfo.create(recipeIngredients);
    }

    @Override
    public RecipeBookCategory recipeBookCategory() {
        return RecipeBookCategories.FURNACE_FOOD;
    }

    @Override
    public List<RecipeDisplay> display() {
        List<SlotDisplay> slots = new ArrayList<>();
        for (Ingredient ingredient : recipeIngredients) {
            slots.add(ingredient.display());
        }
        return List.of(new ShapelessCraftingRecipeDisplay(slots,
                new SlotDisplay.ItemStackSlotDisplay(recipeResult),
                new SlotDisplay.ItemStackSlotDisplay(KitchenwareRecipes.stationTemplate(cookware))));
    }

    public static final MapCodec<KitchenwareRecipe> MAP_CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
            Codec.STRING.optionalFieldOf("group", "").forGetter(r -> r.group()),
            Codec.STRING.optionalFieldOf("cookware", "wok").forGetter(KitchenwareRecipe::cookware),
            CookingPotBookCategory.CODEC.optionalFieldOf("recipe_book_tab", CookingPotBookCategory.MEALS)
                    .forGetter(r -> r.category()),
            Ingredient.CODEC.listOf(1, 6).fieldOf("ingredients").forGetter(KitchenwareRecipe::input),
            ItemStackTemplate.CODEC.fieldOf("result").forGetter(KitchenwareRecipe::result),
            ItemStackTemplate.CODEC.optionalFieldOf("container")
                    .forGetter(KitchenwareRecipe::containerOptional),
            Codec.FLOAT.optionalFieldOf("experience", 0.0F).forGetter(KitchenwareRecipe::getExperience),
            Codec.INT.optionalFieldOf("cookingtime", 0).forGetter(KitchenwareRecipe::getCookTime),
            Codec.INT.optionalFieldOf("cooking_time", 0).forGetter(r -> 0)
    ).apply(instance, (group, cookware, category, ingredients, result, container, xp, timeCamel, timeSnake) ->
            new KitchenwareRecipe(group, cookware, category, ingredients, result,
                    container != null && container.isPresent() ? container : DEFAULT_CONTAINER, xp,
                    timeCamel > 0 ? timeCamel : timeSnake > 0 ? timeSnake : 140)));

    private static final StreamCodec<RegistryFriendlyByteBuf, List<Ingredient>> INGREDIENTS_CODEC =
            Ingredient.CONTENTS_STREAM_CODEC.apply(ByteBufCodecs.list());

    public static final StreamCodec<RegistryFriendlyByteBuf, KitchenwareRecipe> STREAM_CODEC =
            StreamCodec.<RegistryFriendlyByteBuf, KitchenwareRecipe>of(
                    (buf, r) -> {
                        buf.writeUtf(r.group());
                        buf.writeUtf(r.cookware);
                        CookingPotBookCategory.STREAM_CODEC.encode(buf, r.category());
                        INGREDIENTS_CODEC.encode(buf, r.recipeIngredients);
                        ItemStackTemplate.STREAM_CODEC.encode(buf, r.recipeResult);
                        ByteBufCodecs.<RegistryFriendlyByteBuf, ItemStackTemplate>optional(ItemStackTemplate.STREAM_CODEC)
                                .encode(buf, r.recipeContainer);
                        buf.writeFloat(r.xp);
                        buf.writeVarInt(r.time);
                    },
                    buf -> {
                        String group = buf.readUtf();
                        String cookware = buf.readUtf();
                        CookingPotBookCategory category = CookingPotBookCategory.STREAM_CODEC.decode(buf);
                        List<Ingredient> ingredients = INGREDIENTS_CODEC.decode(buf);
                        ItemStackTemplate result = ItemStackTemplate.STREAM_CODEC.decode(buf);
                        Optional<ItemStackTemplate> container = ByteBufCodecs
                                .<RegistryFriendlyByteBuf, ItemStackTemplate>optional(ItemStackTemplate.STREAM_CODEC)
                                .decode(buf);
                        float xp = buf.readFloat();
                        int time = buf.readVarInt();
                        return new KitchenwareRecipe(group, cookware, category, ingredients, result, container, xp, time);
                    });
}
