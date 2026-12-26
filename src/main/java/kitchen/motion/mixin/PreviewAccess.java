package kitchen.motion.mixin;

import com.pockyl.handson_delight.client.PotBehavior;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import net.minecraft.world.item.ItemStack;

@Mixin(value=PotBehavior.class,remap=false)
public interface PreviewAccess {
    @Accessor("preview") ItemStack getWokPreview();
}
