package kitchen.mixin;

import kitchen.WokBlockEntity;
import java.util.List;
import java.util.Optional;
import net.minecraft.world.level.Level;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeHolder;
import vectorwing.farmersdelight.common.crafting.CookingPotRecipe;
import vectorwing.farmersdelight.refabricated.inventory.ItemStackHandler;
import vectorwing.farmersdelight.refabricated.inventory.RecipeWrapper;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import com.pockyl.handson_delight.platform.Platform;
import kitchen.cookware.CookwareBlock;
import kitchen.cookware.KitchenwareRecipes;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vectorwing.farmersdelight.common.block.entity.CookingPotBlockEntity;

@Mixin(value = CookingPotBlockEntity.class, remap = false)
public abstract class CookingPotWokMixin {
    @Inject(method = "cookingTick", at = @At("HEAD"), cancellable = true)
    private static void wok_delight$waitForSteps(ServerLevel level, BlockPos pos, BlockState state,
            CookingPotBlockEntity pot, CallbackInfo callback) {
        if (pot instanceof WokBlockEntity wok && wok.mustWaitForSteps()) {
            callback.cancel();
        }
    }

    @org.spongepowered.asm.mixin.Unique
    private CookwareBlock wok_delight$cookwareBlock(){
        return ((CookingPotBlockEntity)(Object)this).getBlockState().getBlock() instanceof CookwareBlock cb
                ? cb : null;
    }

    public List<RecipeHolder<CookingPotRecipe>> handson$recipes(Level level) {
        CookwareBlock cookware = wok_delight$cookwareBlock();
        if (cookware != null) {
            return KitchenwareRecipes.forCookware(level, cookware.spec().kind());
        }
        return Platform.INSTANCE.cookingRecipes(level);
    }

    public Optional<RecipeHolder<CookingPotRecipe>> handson$findRecipe(Level level,List<ItemStack> inputs){
        CookwareBlock cookware = wok_delight$cookwareBlock();
        if (cookware != null) {
            return KitchenwareRecipes.findForKind(handson$recipes(level), inputs);
        }
        return Platform.INSTANCE.findRecipe(level, inputs);
    }

    @Inject(method="getMatchingRecipe",at=@At("RETURN"),cancellable=true)
    private void wok_delight$route(RecipeWrapper input,ServerLevel level,
            CallbackInfoReturnable<Optional<RecipeHolder<CookingPotRecipe>>> result){
        if (wok_delight$cookwareBlock() == null) return;
        var match = KitchenwareRecipes.findForKind(handson$recipes(level), inputsOf(input));
        result.setReturnValue(match);
    }

    @org.spongepowered.asm.mixin.Unique
    private static List<ItemStack> inputsOf(RecipeWrapper input){
        List<ItemStack> list = new java.util.ArrayList<>();
        for (int i = 0; i < Math.min(6, input.size()); i++) list.add(input.getItem(i));
        return list;
    }
}
