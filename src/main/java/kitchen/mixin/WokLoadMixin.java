package kitchen.mixin;

import kitchen.WokBlockEntity;
import kitchen.cookware.CookwareBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import vectorwing.farmersdelight.common.registry.ModBlockEntityTypes;

/** Cookware blocks share FD's block entity save ID; restore WokBlockEntity before vanilla loads NBT. */
@Mixin(BlockEntityType.class)
public abstract class WokLoadMixin {
    @Inject(method="create",at=@At("HEAD"),cancellable=true)
    private void wok_delight$restore(BlockPos pos,BlockState state,CallbackInfoReturnable<BlockEntity> result){
        if(state.getBlock() instanceof CookwareBlock && (Object)this==ModBlockEntityTypes.COOKING_POT.get()){
            result.setReturnValue(new WokBlockEntity(pos,state));
        }
    }
}
