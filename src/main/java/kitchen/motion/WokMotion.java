package kitchen.motion;

import com.pockyl.diegesis.api.state.SlotRef;
import com.pockyl.diegesis.api.station.StationContext;
import com.pockyl.diegesis.api.station.StationLogic;
import com.pockyl.handson_delight.station.CookingPotStation;
import com.pockyl.handson_delight.station.KitchenPot;
import com.pockyl.handson_delight.station.PotLogic;
import kitchen.WokBlockEntity;
import kitchen.WokSteps;
import kitchen.cookware.CookwareBlock;
import kitchen.cookware.CookwareSpec;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;

/** Station logic and shared identifiers for wok-sequence and generic cookware stations. */
public final class WokMotion {
    private WokMotion() {
    }

    static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath("wok_in_motion", path);
    }

    public static final Identifier ID = Identifier.fromNamespaceAndPath("handson_delight", "wok_workshop");
    public static final Identifier TOSS = id("toss");
    public static final String ACTION_TOSS = "wok_toss";
    public static final String MATCHED = "wok_matched";
    public static final String STEP = "wok_step";
    public static final String TOTAL_STEPS = "wok_total_steps";
    public static final String TOSS_AT = "wok_toss_at";

    public static boolean opens(Player player, BlockPos pos, BlockState state) {
        if (player.isSecondaryUseActive()) return false;
        if (!(player.level().getBlockEntity(pos) instanceof KitchenPot pot)) return true;
        return pot.handson$meal().isEmpty() || !pot.handson$isContainerValid(player.getMainHandItem());
    }

    public static final class WokStation implements StationLogic {
        private final PotLogic delegate;
        private java.util.UUID cook;
        private long cookUntil = Long.MIN_VALUE / 2;
        private int lastSentStep = -1;
        private boolean lastSentMatched = false;

        public WokStation(StationContext context) {
            delegate = new PotLogic(context);
        }

        private static CookwareSpec spec(StationContext context) {
            return context.blockState().getBlock() instanceof CookwareBlock block
                    ? block.spec() : CookwareSpec.fallbackWok();
        }

        private static boolean sequence(StationContext context) {
            return spec(context).sequence();
        }

        @Override
        public void onOpen(StationContext context, Player player) {
            delegate.onOpen(context, player);
            lastSentStep = -1;
        }

        @Override
        public void onClose(StationContext context, Player player) {
            delegate.onClose(context, player);
        }

        @Override
        public boolean mayPlace(StationContext context, Player player, SlotRef slot, ItemStack stack) {
            return delegate.mayPlace(context, player, slot, stack);
        }

        @Override
        public boolean mayTake(StationContext context, Player player, SlotRef slot) {
            return delegate.mayTake(context, player, slot);
        }

        @Override
        public void onTaken(StationContext context, Player player, SlotRef slot, ItemStack stack) {
            delegate.onTaken(context, player, slot, stack);
        }

        @Override
        public void onSlotChanged(StationContext context, SlotRef slot) {
            delegate.onSlotChanged(context, slot);
            if (!context.level().isClientSide() && slot.group().equals(CookingPotStation.INGREDIENTS)
                    && context.blockEntity() instanceof WokBlockEntity wok) {
                if (context.blockEntity() instanceof KitchenPot pot) wok.recordIngredients(KitchenPot.ingredients(pot));
                if (sequence(context) && wok.wokSteps().resetProgress()) wok.stepsChanged();
            }
        }

        @Override
        public void tick(StationContext context) {
            delegate.tick(context);
            if (!context.level().isClientSide() && context.blockEntity() instanceof WokBlockEntity wok
                    && context.blockEntity() instanceof KitchenPot pot) {
                wok.recordIngredients(KitchenPot.ingredients(pot));
            }
            if (!sequence(context) || !(context.blockEntity() instanceof WokBlockEntity wok)
                    || !(context.blockEntity() instanceof KitchenPot pot)) return;
            syncRecipe(wok, pot);
            int step = wok.wokSteps().step();
            boolean matched = !wok.wokSteps().recipe().isEmpty();
            if (step != lastSentStep || matched != lastSentMatched) {
                lastSentStep = step;
                lastSentMatched = matched;
                writeProgress(context, step, matched);
            }
        }

        private static void writeProgress(StationContext context, int step, boolean matched) {
            CompoundTag data = context.state().data().copy();
            data.putBoolean(MATCHED, matched);
            data.putInt(STEP, step);
            data.putInt(TOTAL_STEPS, WokSteps.TOTAL);
            data.putInt(TOSS_AT, WokSteps.TOSS_AT);
            context.state().setData(data);
        }

        private static void syncRecipe(WokBlockEntity wok, KitchenPot pot) {
            var ingredients = KitchenPot.ingredients(pot);
            boolean hasIngredients = ingredients.stream().anyMatch(stack -> !stack.isEmpty());
            String recipe = pot.handson$findRecipe(wok.getLevel(), ingredients)
                    .map(holder -> holder.id().identifier().toString()).orElse("");
            if (wok.wokSteps().syncRecipe(recipe, hasIngredients, !pot.handson$meal().isEmpty())) {
                wok.stepsChanged();
            }
        }

        @Override
        public void onCustomAction(StationContext context, Player player, String action, CompoundTag data) {
            if (ACTION_TOSS.equals(action)) {
                if (sequence(context)) toss(context, player, data);
                return;
            }
            if (!CookingPotStation.ACTION_STIR.equals(action)) {
                delegate.onCustomAction(context, player, action, data);
                return;
            }
            if (!sequence(context)) {
                delegate.onCustomAction(context, player, action, data);
                return;
            }
            if (!(context.level() instanceof ServerLevel level) || player.level() != level || player.isSpectator()
                    || !player.isWithinBlockInteractionRange(context.pos(), 1.0)
                    || !(context.blockEntity() instanceof WokBlockEntity wok)
                    || !(context.blockEntity() instanceof KitchenPot pot)) return;
            syncRecipe(wok, pot);
            var ingredients = KitchenPot.ingredients(pot);
            boolean cookable = pot.handson$findRecipe(level, ingredients).isPresent()
                    && pot.handson$meal().isEmpty() && pot.handson$isHeated();
            int expected = data.getIntOr("released_step", -1);
            if (!cookable || !wok.wokSteps().release(expected)) return;
            delegate.onCustomAction(context, player, action, data);
            cook = player.getUUID();
            cookUntil = level.getGameTime() + 10;
            wok.stepsChanged();
            int step = wok.wokSteps().step();
            writeProgress(context, step, !wok.wokSteps().recipe().isEmpty());
            lastSentStep = step;
        }

        private void toss(StationContext context, Player player, CompoundTag data) {
            if (!(context.level() instanceof ServerLevel level) || player.level() != level || player.isSpectator()
                    || !player.isWithinBlockInteractionRange(context.pos(), 1.0)
                    || !(context.blockEntity() instanceof WokBlockEntity wok)
                    || !(context.blockEntity() instanceof KitchenPot pot)) return;
            long now = level.getGameTime();
            if (cook != null && now < cookUntil && !cook.equals(player.getUUID())) return;
            syncRecipe(wok, pot);
            if (!pot.handson$isHeated() || !pot.handson$meal().isEmpty()
                    || pot.handson$findRecipe(level, KitchenPot.ingredients(pot)).isEmpty()
                    || !wok.wokSteps().toss(now)) return;
            cook = player.getUUID();
            cookUntil = now + 10;
            wok.stepsChanged();
            writeProgress(context, wok.wokSteps().step(), !wok.wokSteps().recipe().isEmpty());
            lastSentStep = wok.wokSteps().step();
            CompoundTag result = new CompoundTag();
            result.putFloat("power", MthClamp.power(data.getFloatOr("power", 0.55F)));
            context.effect(TOSS, "pot_motion", result);
        }
    }

    private static final class MthClamp {
        static float power(float value) {
            return Float.isFinite(value) ? Math.clamp(value, 0.15F, 1.0F) : 0.55F;
        }
    }
}
