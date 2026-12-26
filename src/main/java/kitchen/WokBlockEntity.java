package kitchen;

import kitchen.cookware.CookwareBlock;
import kitchen.cookware.CookwareSpec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderGetter;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import vectorwing.farmersdelight.common.block.entity.CookingPotBlockEntity;

import java.util.ArrayList;
import java.util.List;

public final class WokBlockEntity extends CookingPotBlockEntity {
    private static final String LAST_ITEMS_KEY = "WokLastItems";

    private final WokSteps wokSteps = new WokSteps();
    private List<ItemStack> lastIngredients = new ArrayList<>();

    public WokBlockEntity(BlockPos pos, BlockState state) {
        super(pos, state);
    }

    public boolean handson$isOurs() {
        return true;
    }

    public WokSteps wokSteps() {
        return wokSteps;
    }

    public List<ItemStack> lastIngredients() {
        List<ItemStack> copy = new ArrayList<>(lastIngredients.size());
        for (ItemStack s : lastIngredients) copy.add(s.copy());
        return copy;
    }

    /** Called on the server while the pot has non-empty ingredients so the source survives consumption and reloads. */
    public void recordIngredients(List<ItemStack> stacks) {
        List<ItemStack> next = new ArrayList<>();
        for (ItemStack s : stacks) {
            if (s != null && !s.isEmpty()) next.add(s.copy());
        }
        if (next.isEmpty() || sameStacks(next, lastIngredients)) return;
        lastIngredients = next;
        inventoryChanged();
    }

    private static boolean sameStacks(List<ItemStack> a, List<ItemStack> b) {
        if (a.size() != b.size()) return false;
        for (int i = 0; i < a.size(); i++) {
            ItemStack x = a.get(i), y = b.get(i);
            if (x.getCount() != y.getCount() || !ItemStack.isSameItemSameComponents(x, y)) return false;
        }
        return true;
    }

    private String encodeLastItems() {
        StringBuilder sb = new StringBuilder();
        for (ItemStack s : lastIngredients) {
            if (s == null || s.isEmpty()) continue;
            if (sb.length() > 0) sb.append(';');
            Identifier id = BuiltInRegistries.ITEM.getKey(s.getItem());
            sb.append(id.toString()).append('*').append(Math.max(1, s.getCount()));
        }
        return sb.toString();
    }

    private void decodeLastItems(String encoded) {
        List<ItemStack> decoded = new ArrayList<>();
        if (encoded != null && !encoded.isEmpty()) {
            for (String entry : encoded.split(";")) {
                int sep = entry.lastIndexOf('*');
                if (sep <= 0) continue;
                Item item = BuiltInRegistries.ITEM.getValue(Identifier.parse(entry.substring(0, sep)));
                if (item == null) continue;
                int count = 1;
                try {
                    count = Math.clamp(Integer.parseInt(entry.substring(sep + 1)), 1, 99);
                } catch (NumberFormatException ignored) {
                }
                ItemStack stack = new ItemStack(item, count);
                if (!stack.isEmpty()) decoded.add(stack);
            }
        }
        lastIngredients = decoded;
    }

    public CookwareSpec spec() {
        return getBlockState().getBlock() instanceof CookwareBlock block
                ? block.spec() : CookwareSpec.fallbackWok();
    }

    public boolean mustWaitForSteps() {
        int total = cookingPotData.get(1);
        return spec().sequence() && total > 0 && getMeal().isEmpty() && !wokSteps.isComplete()
                && cookingPotData.get(0) >= Math.max(0, total - 2);
    }

    public void stepsChanged() {
        setChanged();
        inventoryChanged();
    }

    @Override
    public net.minecraft.nbt.CompoundTag getUpdateTag(HolderGetter.Provider registries) {
        CompoundTag tag = super.getUpdateTag(registries);
        tag.putString(LAST_ITEMS_KEY, encodeLastItems());
        return tag;
    }

    @Override
    public void saveAdditional(ValueOutput output) {
        super.saveAdditional(output);
        wokSteps.save(output);
        output.putString(LAST_ITEMS_KEY, encodeLastItems());
    }

    @Override
    public void loadAdditional(ValueInput input) {
        super.loadAdditional(input);
        wokSteps.load(input);
        String encoded = input.getStringOr(LAST_ITEMS_KEY, null);
        if (encoded != null) decodeLastItems(encoded);
    }
}
