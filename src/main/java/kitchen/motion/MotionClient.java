package kitchen.motion;

import com.pockyl.diegesis.api.client.DiegesisClient;
import com.pockyl.diegesis.api.client.HandFeel;
import com.pockyl.diegesis.api.client.MenuRefusal;
import com.pockyl.diegesis.api.client.NodeView;
import com.pockyl.diegesis.api.client.StationBehavior;
import com.pockyl.diegesis.api.client.StationView;
import com.pockyl.diegesis.api.event.SceneEvent;
import com.pockyl.diegesis.api.scene.Visual;
import com.pockyl.diegesis.api.state.StationState;
import com.pockyl.handson_delight.client.HandsOnDelightClient;
import com.pockyl.handson_delight.client.PotBehavior;
import com.pockyl.handson_delight.client.WokPalette;
import com.pockyl.handson_delight.station.CookingPotStation;
import kitchen.WokSteps;
import kitchen.cookware.CookwareBlock;
import kitchen.cookware.CookwareRegistry;
import kitchen.cookware.CookwareSpec;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.model.loading.v1.ModelLoadingPlugin;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.renderer.block.dispatch.SingleVariant;
import net.minecraft.client.renderer.block.dispatch.Variant;
import net.minecraft.client.renderer.item.ClientItem;
import net.minecraft.client.renderer.item.CuboidItemModelWrapper;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.joml.Vector3f;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.ArrayList;
import java.util.Optional;

public final class MotionClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        DiegesisClient.registerModel(WokMotion.id("diegesis/wok"));
        DiegesisClient.registerModel(WokMotion.id("diegesis/handle"));
        DiegesisClient.registerModel(WokMotion.id("diegesis/spatula"));

        for (CookwareRegistry.Registered r : CookwareRegistry.all()) {
            DiegesisClient.registerModel(r.spec().sceneModel());
            DiegesisClient.registerBehavior(r.stationId(), WokBehavior::new);
        }

        Map<Identifier, CookwareSpec> customItems = new HashMap<>();
        for (CookwareRegistry.Registered r : CookwareRegistry.all()) {
            if (!r.ownBlockstate()) {
                Block block = r.block();
                Identifier blockModel = r.spec().blockModel();
                BlockStateModel.UnbakedRoot unbaked = new BlockStateModel.SimpleCachedUnbakedRoot(
                        new SingleVariant.Unbaked(new Variant(blockModel)));
                ModelLoadingPlugin.register(context ->
                        context.registerBlockStateResolver(block, ctx -> {
                            for (BlockState state : block.getStateDefinition().getPossibleStates()) {
                                ctx.setModel(state, unbaked);
                            }
                        }));
                customItems.put(r.blockId(), r.spec());
            }
        }
        ModelLoadingPlugin.register(context ->
                context.modifyItemModelOnLoad().register((clientItem, ctx) -> {
                    CookwareSpec s = customItems.get(ctx.itemId());
                    if (s == null) return clientItem;
                    return new ClientItem(new CuboidItemModelWrapper.Unbaked(s.itemModel(), Optional.empty(), List.of()),
                            clientItem.properties());
                }));
    }

    public static final class WokBehavior implements StationBehavior {
        private static final int NO_LIQUID = 0x00FFFFFF;
        private static final float[][] ICON_OFFSETS = {
            {-2.2F, -1.2F}, {2.2F, -1.2F}, {-2.4F, 1.6F}, {0.0F, 1.8F}, {2.4F, 1.6F}, {0.0F, 0.0F}
        };

        private final PotBehavior delegate;
        private final CookwareSpec spec;
        private final RandomSource random = RandomSource.create();
        private NodeView potMotion;
        private NodeView foodMotion;
        private float clock;
        private NodeView wrist, blade;
        private final NodeView[] pushes = new NodeView[6], items = new NodeView[6];
        private final NodeView[] dish = new NodeView[48];
        private final float[] flightStart = new float[6], dx = new float[6], dz = new float[6];
        private ItemStack plated = ItemStack.EMPTY;
        private ItemStack[] cuts = new ItemStack[0];
        private boolean platedFromIngredients = false;
        private final float[] sizeY = new float[6];
        private boolean dragging;
        private float originX, originZ, aimX, aimZ, side, reach, travel;
        private final WokSteps.Sweep gesture = new WokSteps.Sweep();
        private NodeView previewNode;
        private static final float HOME_X = 1.35F, HOME_Z = -3.85F;
        private float startX, startZ;
        private NodeView bowl;
        private float tossAge;
        private float tossPower;
        private float smoke;
        private float heat;
        private float oil;
        private boolean tossing;
        private boolean gripping;
        private final WokPalette pan = new WokPalette();
        private NodeView handle;
        private int mask = -1;
        private float[][] places = {};
        private float pieceSize;
        private float sentToss = -10;
        private int lastStage = -1;
        private float gripAt;
        private float gripY;
        private float lastMoveAt;

        public WokBehavior(StationView view) {
            BlockState state = view.level().getBlockState(view.pos());
            spec = state.getBlock() instanceof CookwareBlock block ? block.spec() : CookwareSpec.fallbackWok();
            delegate = new PotBehavior(view, new PotBehavior.Shape(6, spec.shapeFloor(), spec.shapeDepth(),
                    spec.shapeSpoonEnd(), spec.shapeRim(), spec.shapeLean(), false, spec.shapeLiquid()));
        }

        private boolean isFragments() {
            return CookwareSpec.FRAGMENTS.equals(spec.interior());
        }

        private boolean isIcons() {
            return CookwareSpec.ICONS.equals(spec.interior());
        }

        private boolean isNative() {
            return CookwareSpec.NATIVE.equals(spec.interior());
        }

        private static int stage(StationView view) {
            return view.state().data().getIntOr(WokMotion.STEP, 0);
        }

        private static boolean tossTarget(String id) {
            return "handle".equals(id);
        }

        @Override
        public void onSceneReady(StationView view) {
            delegate.onSceneReady(view);
            previewNode = view.node("preview").orElseThrow();
            previewNode.setPainter((pose, buffers, light) -> {
                var stack = ((kitchen.motion.mixin.PreviewAccess) (Object) delegate).getWokPreview();
                if (stack == null || stack.isEmpty()) return;
                pose.pushPose();
                try {
                    pose.scale(16, 16, 16);
                    com.pockyl.diegesis.impl.client.render.SceneDraw.item(stack,
                            ItemDisplayContext.GUI, 15728880, OverlayTexture.NO_OVERLAY, pose, buffers, view.level(), 0);
                } finally {
                    pose.popPose();
                }
            });
            view.node("wok_oil").ifPresent(node -> node.setVisible(isFragments()));
            if (isFragments()) pan.attach(view.node("wok_oil").orElseThrow());
            handle = view.node("handle").orElseThrow();
            bowl = view.node("pot").orElseThrow();
            if (spec.sceneModel() != null) {
                bowl.setVisual(new Visual(Optional.of(spec.sceneModel()), Optional.empty(), Optional.empty(),
                        Optional.empty(), Optional.empty(), new Vector3f(8, 0, 8), Visual.WHITE,
                        false, false, false, 0.0F, true, false));
            }
            wrist = view.node("wrist").orElseThrow();
            blade = view.node("ladle").orElseThrow();
            for (int i = 0; i < 6; i++) {
                pushes[i] = view.node("push_" + i).orElseThrow();
                items[i] = view.node("item_" + i).orElseThrow();
                items[i].setPainter(null);
                if (isFragments()) items[i].setVisible(false);
            }
            for (int i = 0; i < dish.length; i++) {
                dish[i] = view.node("dish_" + i).orElse(null);
                if (dish[i] != null) dish[i].setVisible(false);
            }
            plated = ItemStack.EMPTY;
            cuts = new ItemStack[0];
            platedFromIngredients = false;
            potMotion = view.node("pot_motion").orElse(null);
            foodMotion = view.node("food_motion").orElse(null);
            mask = -1;
            lastStage = stage(view);
            tossing = false;
            smoke = heat = oil = 0.0F;
            sentToss = -10.0F;
            if (!isNative()) drySurface(view);
            resetTossPose();
            if (isFragments()) {
                updateCuts(view);
                showDish(view);
            }
        }

        @Override
        public void onOpen(StationView view) {
            delegate.onOpen(view);
            gripping = false;
            mask = -1;
            lastStage = stage(view);
        }

        @Override
        public void onClose(StationView view) {
            delegate.onClose(view);
            if (handle != null) handle.setOutlined(false);
            if (blade != null) blade.setOutlined(false);
            dragging = false;
            gripping = false;
            tossing = false;
            resetTossPose();
            if (!isNative()) {
                for (int i = 0; i < 6; i++) {
                    items[i].setVisual(null);
                    items[i].setVisible(false);
                }
            }
            for (NodeView node : dish) if (node != null) node.setVisible(false);
            plated = ItemStack.EMPTY;
            platedFromIngredients = false;
        }

        @Override
        public void tick(StationView view) {
            delegate.tick(view);
            if (isFragments()) updateCuts(view);
        }

        private static boolean hasAnyStack(ItemStack[] arr) {
            for (ItemStack s : arr) if (s != null && !s.isEmpty()) return true;
            return false;
        }

        private boolean restoreCutsFromBlockEntity(StationView view) {
            if (view.level().getBlockEntity(view.pos()) instanceof kitchen.WokBlockEntity wbe) {
                List<ItemStack> saved = wbe.lastIngredients();
                if (!saved.isEmpty()) {
                    cuts = saved.toArray(new ItemStack[0]);
                    for (int i = 0; i < cuts.length; i++) cuts[i] = cuts[i].copy();
                    return true;
                }
            }
            return false;
        }

        private void updateCuts(StationView view) {
            if (view.state().getItem(CookingPotStation.MEAL_SLOT).isEmpty()) {
                var stacks = view.state().getItems(CookingPotStation.INGREDIENTS);
                boolean changed = cuts.length != stacks.length, any = false;
                for (int i = 0; i < stacks.length; i++) {
                    any |= !stacks[i].isEmpty();
                    changed |= i >= cuts.length || !ItemStack.isSameItemSameComponents(stacks[i], cuts[i])
                            || stacks[i].getCount() != cuts[i].getCount();
                }
                if (any && changed) cuts = Arrays.stream(stacks).map(ItemStack::copy).toArray(ItemStack[]::new);
            } else if (!hasAnyStack(cuts)) {
                restoreCutsFromBlockEntity(view);
            }
        }

        @Override
        public boolean holdsBlock(StationView view) {
            return delegate.holdsBlock(view);
        }

        @Override
        public void onStateChanged(StationView view, StationState.Changes changes) {
            delegate.onStateChanged(view, changes);
            if (!isNative()) {
                for (int i = 0; i < 6; i++) {
                    if (items[i] != null && items[i].visual().isPresent()) items[i].setVisual(null);
                }
            }
            if (isFragments()) {
                updateCuts(view);
                showDish(view);
            }
        }

        private void showDish(StationView view) {
            var meal = view.state().getItem(CookingPotStation.MEAL_SLOT);
            if (isFragments()) {
                if (!meal.isEmpty()) view.node("broth").ifPresent(b -> b.setFloating(List.of(), 0));
            } else {
                for (NodeView node : dish) if (node != null) node.setVisible(false);
                return;
            }
            if (!meal.isEmpty() && !hasAnyStack(cuts)) {
                restoreCutsFromBlockEntity(view);
            }
            boolean fromIngredients = hasAnyStack(cuts);
            if (ItemStack.isSameItemSameComponents(meal, plated)
                    && (meal.isEmpty() || fromIngredients == platedFromIngredients)) return;
            plated = meal.copy();
            platedFromIngredients = fromIngredients;
            if (meal.isEmpty()) {
                for (NodeView node : dish) if (node != null) node.setVisible(false);
                cuts = new ItemStack[0];
                platedFromIngredients = false;
            } else {
                com.pockyl.handson_delight.client.WokPalette.plate(dish, cuts, meal);
            }
        }

        @Override
        public void onEvent(StationView view, SceneEvent event) {
            if (event instanceof SceneEvent.Click click && tossTarget(click.node()) && click.button() == 0) {
                if (spec.sequence()) requestToss(view, 0.55F, true);
                return;
            }
            if (event instanceof SceneEvent.Stroke stroke && "handle".equals(stroke.node())) {
                if (!spec.sequence()) {
                    delegate.onEvent(view, event);
                    return;
                }
                switch (stroke.phase()) {
                    case START -> {
                        gripping = true;
                        gripAt = lastMoveAt = clock;
                        gripY = stroke.point().y();
                    }
                    case MOVE -> {
                        if (!gripping) break;
                        float y = stroke.point().y();
                        float dt = clock - lastMoveAt;
                        float rise = y - gripY;
                        if (dt > 0.0F && rise / dt > 12.0F) {
                            requestToss(view, Math.clamp((rise / dt - 12.0F) / 70.0F, 0.25F, 1.0F), false);
                        }
                        gripY = y;
                        lastMoveAt = clock;
                    }
                    case END -> {
                        if (gripping) requestToss(view, 0.55F, true);
                        gripping = false;
                    }
                    default -> { }
                }
                return;
            }
            if (event instanceof SceneEvent.Stroke st && "ladle".equals(st.node())) {
                switch (st.phase()) {
                    case START -> {
                        var p = view.cursorOn(1.5F);
                        if (p.isEmpty() || tossing) return;
                        originX = p.get().x;
                        originZ = p.get().z;
                        startX = aimX = side;
                        startZ = aimZ = reach;
                        travel = 0;
                        gesture.begin(stage(view));
                        dragging = true;
                    }
                    case MOVE -> { if (dragging) target(view); }
                    case END -> {
                        if (!dragging) return;
                        if (view.isFocused() && !tossing) {
                            sweep(view, 1F);
                            if (spec.sequence()) {
                                int expected = gesture.end(stage(view));
                                if (expected >= 0) {
                                    CompoundTag data = new CompoundTag();
                                    data.putFloat("x", side / 4);
                                    data.putFloat("z", reach / 5);
                                    data.putFloat("at", clock * 20);
                                    data.putInt("released_step", expected);
                                    view.sendAction(CookingPotStation.ACTION_STIR, data);
                                    view.feelHand(HandFeel.THUD, .17F);
                                }
                            } else {
                                CompoundTag data = new CompoundTag();
                                data.putFloat(CookingPotStation.STIR_X, side / 4);
                                data.putFloat(CookingPotStation.STIR_Z, reach / 5);
                                data.putFloat(CookingPotStation.STIR_AT, clock * 20);
                                view.sendAction(CookingPotStation.ACTION_STIR, data);
                                view.feelHand(HandFeel.THUD, .12F);
                            }
                        }
                        dragging = false;
                    }
                    default -> dragging = false;
                }
                return;
            }
            delegate.onEvent(view, event);
        }

        private void target(StationView view) {
            var p = view.cursorOn(1.5F);
            if (p.isEmpty()) return;
            aimX = Math.clamp(startX + (p.get().x - originX) * 1.22F, -3.2F, 1.85F);
            aimZ = Math.clamp(startZ + (p.get().z - originZ) * 1.22F, -4.3F, -.15F);
        }

        private void sweep(StationView view, float dt) {
            if (dragging) target(view);
            float k = 1 - (float) Math.exp(-(dragging ? 24 : 10) * dt);
            float sx = ((dragging ? aimX : HOME_X) - side) * k;
            float sz = ((dragging ? aimZ : HOME_Z) - reach) * k;
            float yaw = (32 - 20 * ease((reach - HOME_Z) / 3.5F)) * Mth.DEG_TO_RAD;
            float x = side + 1.8F * Mth.sin(yaw), z = reach + 1.8F * Mth.cos(yaw);
            side += sx;
            reach += sz;
            float length = (float) Math.hypot(sx, sz);
            if (!dragging || tossing || length < .003F) return;
            travel = Math.max(travel, (float) Math.hypot(side - startX, reach - startZ));
            var stacks = view.state().getItems(CookingPotStation.INGREDIENTS);
            boolean hit = false;
            for (int i = 0; i < Math.min(6, stacks.length); i++) {
                if (stacks[i].isEmpty() || !items[i].isVisible()) continue;
                var at = items[i].scenePosition();
                float ax = at.x - 8 - x, az = at.z - 8 - z;
                float along = Math.clamp((ax * sx + az * sz) / (length * length), 0F, 1F);
                if (Math.hypot(ax - sx * along, az - sz * along) > Math.min(4.45F, 1.8F + .37F * pieceSize)
                        || travel < .28F) continue;
                hit = true;
                if (clock - flightStart[i] < .39F) continue;
                flightStart[i] = clock;
                dx[i] = sx / length;
                dz[i] = sz / length;
                sizeY[i] = 1.8F + Math.min(1.2F, length / dt * .05F) + .09F * (i % 3);
            }
            gesture.sample(travel, hit);
        }

        private void requestToss(StationView view, float power, boolean click) {
            if (tossing || clock - sentToss < .18F) return;
            sentToss = clock;
            gripping = false;
            CompoundTag data = new CompoundTag();
            data.putFloat("power", power);
            data.putBoolean("click", click);
            data.putFloat("at", clock * 20.0F);
            view.sendAction(WokMotion.ACTION_TOSS, data);
            view.feelHand(HandFeel.THUD, 0.35F + 0.5F * power);
        }

        @Override
        public boolean onKey(StationView view, int keyCode, int scanCode, int modifiers) {
            return delegate.onKey(view, keyCode, scanCode, modifiers);
        }

        @Override
        public boolean onChar(StationView view, char character, int modifiers) {
            return delegate.onChar(view, character, modifiers);
        }

        @Override
        public boolean onScroll(StationView view, String node, double amount) {
            return delegate.onScroll(view, node, amount);
        }

        @Override
        public boolean onItemClick(StationView view, String node, ItemStack stack, int button, boolean shift) {
            if (button == 0 && tossTarget(node)) {
                if (spec.sequence()) requestToss(view, .55F, true);
                return true;
            }
            return delegate.onItemClick(view, node, stack, button, shift);
        }

        @Override
        public boolean onHandGrip(StationView view, InteractionHand hand, String node) {
            return delegate.onHandGrip(view, hand, node);
        }

        @Override
        public boolean wantsHand(StationView view, InteractionHand hand) {
            return delegate.wantsHand(view, hand);
        }

        @Override
        public boolean onHandLetGo(StationView view, InteractionHand hand, ItemStack stack) {
            return delegate.onHandLetGo(view, hand, stack);
        }

        @Override
        public boolean onInventoryShiftClick(StationView view, int slot, ItemStack stack) {
            return delegate.onInventoryShiftClick(view, slot, stack);
        }

        @Override
        public boolean onInventoryClick(StationView view, int slot, ItemStack stack, int button, boolean shift) {
            return delegate.onInventoryClick(view, slot, stack, button, shift);
        }

        @Override
        public void onEffect(StationView view, Identifier effect, String node, CompoundTag data) {
            if (WokMotion.TOSS.equals(effect) && !tossing) {
                tossAge = 0.0F;
                tossPower = data.getFloatOr("power", 0.55F);
                tossing = true;
                view.playSound(SoundEvents.PLAYER_ATTACK_SWEEP, "pot_motion", 0.34F, 1.35F);
            }
            delegate.onEffect(view, effect, node, data);
        }

        @Override
        public void onMenuOpened(StationView view) {
            delegate.onMenuOpened(view);
        }

        @Override
        public void onMenuRefused(StationView view, MenuRefusal refusal) {
            delegate.onMenuRefused(view, refusal);
        }

        @Override
        public void frame(StationView view, float dt) {
            clock += dt;
            delegate.frame(view, dt);
            if (previewNode != null && previewNode.visual().isPresent()) previewNode.setVisual(null);
            if (bowl != null) bowl.rotateTo(0, 0, 0, 0);
            if (!isNative()) drySurface(view);
            cookingSmoke(view, dt);
            if (wrist == null) return;
            showDish(view);
            layout(view, dt, stage(view));

            int stage = stage(view);
            if (spec.sequence()) {
                if (lastStage == WokSteps.TOSS_AT && stage == WokSteps.TOSS_AT + 1 && !tossing) {
                    tossAge = 0;
                    tossPower = .55F;
                    tossing = true;
                }
                lastStage = stage;
            }

            if (!view.isFocused() || tossing) dragging = false;
            if (!tossing || view.isFocused()) sweep(view, Math.clamp(dt, .001F, .08F));
            if (tossing) tossAge += dt;
            float t = tossing ? Math.min(1, tossAge / 0.76F) : 0;
            float power = 0.72F + 0.42F * tossPower;
            float load = ease(t / 0.16F), snap = ease((t - 0.16F) / 0.19F);
            float catchUp = ease((t - 0.35F) / 0.42F), settle = ease((t - 0.77F) / 0.23F);
            float y = power * (-0.19F * load + 1.62F * snap - 1.58F * catchUp + 0.15F * settle);
            float z = power * (-1.28F * load + 2.14F * snap - 1.07F * catchUp + 0.21F * settle);
            float pitch = power * (-6 * load + 21 * snap - 19 * catchUp + 4 * settle);
            float r = pitch * Mth.DEG_TO_RAD;
            potMotion.moveTo(0, y + 1 - Mth.cos(r) + 8 * Mth.sin(r), z + 8 - 8 * Mth.cos(r) - Mth.sin(r), 0);
            potMotion.rotateTo(pitch, 0, 0, 0);
            foodMotion.moveTo(0, y, z, 0);
            float near = ease((reach - HOME_Z) / 3.5F);
            float yaw = 32 - 20 * near;
            blade.moveTo(side, 1.18F, reach, 0);
            blade.rotateTo(-8 - 17 * near, yaw, 0, 0);
            for (int i = 0; i < 6; i++) {
                float u = Math.clamp((t - .255F - .014F * i) / (.49F + .025F * (i % 3)), 0F, 1F);
                float v = tossing ? 0 : Math.clamp((clock - flightStart[i]) / .36F, 0F, 1F);
                float arc = 4 * u * (1 - u), fly = 4 * v * (1 - v);
                pushes[i].moveTo(dx[i] * fly * .94F + arc * (i % 3 - 1) * .42F,
                        fly * sizeY[i] + arc * power * (4.1F + .48F * ((i * 5) % 4)),
                        dz[i] * fly * .94F + arc * (2.3F * u - 1.65F), 0);
                if (isFragments()) items[i].rotateTo(flipDegrees(0, v, u), (i % 3 - 1) * 8 + fly * 32, 0, 0);
                else if (isIcons()) items[i].rotateTo(0, 0, 0, 0);
            }
            if (t >= 1) {
                tossing = false;
                potMotion.moveTo(0, 0, 0, 0);
                potMotion.rotateTo(0, 0, 0, 0);
                foodMotion.moveTo(0, 0, 0, 0);
            }
        }

        private void layout(StationView view, float dt, int step) {
            if (isNative()) return;
            var stacks = view.state().getItems(CookingPotStation.INGREDIENTS);
            int active = 0;
            for (int i = 0; i < Math.min(6, stacks.length); i++) {
                if (!stacks[i].isEmpty()) active |= 1 << i;
            }
            int count = Integer.bitCount(active);

            if (isFragments()) {
                if (active != mask) {
                    mask = active;
                    pieceSize = count <= 1 ? 9 : count == 2 ? 7.5F : count <= 4 ? 6.5F : 4.65F;
                    places = oilPlaces(count);
                    pan.film(places, pieceSize);
                }
                boolean hot = view.state().getControl(CookingPotStation.HEATED) > .5F;
                boolean cooking = count > 0 && view.state().getItem(CookingPotStation.MEAL_SLOT).isEmpty();
                pan.heat(dt, hot && cooking);
                boolean guide = spec.sequence() && view.isFocused() && cooking && hot && !tossing
                        && view.state().data().getBooleanOr(WokMotion.MATCHED, false);
                int target = guide ? WokSteps.highlight(step) : 0;
                blade.setOutlined(target == 1);
                handle.setOutlined(target == 2);

                for (int i = 0, k = 0; i < 6; i++) {
                    if ((active & (1 << i)) == 0) {
                        items[i].scaleTo(1, 0);
                        items[i].setVisible(false);
                        continue;
                    }
                    float[] pos = places[k++];
                    if (items[i].visual().isPresent()) items[i].setVisual(null);
                    if (!cooking) {
                        items[i].setVisible(false);
                        items[i].scaleTo(1, 0);
                        continue;
                    }
                    items[i].moveTo(pos[0], -6.45F + k * .07F, pos[1], 0);
                    items[i].scaleTo(pieceSize / 3.2F, 0);
                    if (!items[i].isVisible()) items[i].setVisible(true);
                }
            } else if (isIcons()) {
                view.node("broth").ifPresent(b -> b.setFloating(List.of(), 0));
                if (handle != null) handle.setOutlined(false);
                if (blade != null) blade.setOutlined(false);
                boolean meal = !view.state().getItem(CookingPotStation.MEAL_SLOT).isEmpty();
                for (int i = 0; i < 6; i++) {
                    boolean show = i < stacks.length && !stacks[i].isEmpty() && !meal;
                    if (items[i].visual().isPresent()) items[i].setVisual(null);
                    items[i].moveTo(ICON_OFFSETS[i][0], -6.3F, ICON_OFFSETS[i][1], 0);
                    items[i].scaleTo(0.85F, 0);
                    items[i].setVisible(show);
                }
            }
        }

        private static float[][] oilPlaces(int count) {
            return switch (count) {
                case 0 -> new float[0][];
                case 1 -> new float[][]{{0, 0}};
                case 2 -> new float[][]{{2.6F, .4F}, {-2.6F, -.4F}};
                case 3 -> new float[][]{{2.8F, 2.2F}, {-2.8F, 2}, {.2F, -2.8F}};
                case 4 -> new float[][]{{2.9F, 2.9F}, {-2.9F, 2.7F}, {2.7F, -2.9F}, {-2.8F, -2.8F}};
                default -> {
                    float[][] pts = new float[count][2];
                    for (int i = 0; i < count; i++) {
                        double a = i * Math.PI * 2 / count;
                        pts[i][0] = (float) (3.1 * Math.cos(a));
                        pts[i][1] = (float) (3.1 * Math.sin(a));
                    }
                    yield pts;
                }
            };
        }

        static float flipDegrees(int face, float flight, float toss) {
            float phase = flight + toss;
            return phase <= .5F ? 90 * ease(phase * 2) : -90 * (1 - ease(phase * 2 - 1));
        }

        private static float ease(float x) {
            x = Math.clamp(x, 0F, 1F);
            return x * x * (3 - 2 * x);
        }

        private void drySurface(StationView view) {
            view.node("broth").ifPresent(broth -> {
                broth.setLiquidColor(NO_LIQUID);
                broth.setAgitation(0.0F);
                broth.setEdgeBoil(0.0F);
                broth.setWakeLook(0.0F, 0.0F);
                broth.setFloatingWake(0.0F);
            });
        }

        private void cookingSmoke(StationView view, float dt) {
            float step = Math.min(dt, 0.1F);
            boolean hot = view.state().getControl(CookingPotStation.HEATED) > 0.5F;
            boolean meal = !view.state().getItem(CookingPotStation.MEAL_SLOT).isEmpty();
            boolean ingredients = Arrays.stream(view.state().getItems(CookingPotStation.INGREDIENTS))
                    .anyMatch(stack -> !stack.isEmpty());
            if (!hot) {
                smoke = heat = oil = 0.0F;
                return;
            }
            heat += step * (ingredients || meal ? 1.8F : 2.4F);
            while (heat >= 1.0F) {
                heat -= 1.0F;
                view.spawnParticles(HandsOnDelightClient.HEAT,
                        new Vector3f(8.0F + spread(4.0F), 4.5F + random.nextFloat() * 1.5F,
                                8.0F + spread(4.0F)),
                        new Vector3f(0.0F, 3.0F, 0.0F), 0.3F, 1, 0);
            }
            if (!ingredients && !meal) {
                smoke = oil = 0.0F;
                return;
            }
            smoke += step * (meal ? 2.2F : 5.5F);
            while (smoke >= 1.0F) {
                smoke -= 1.0F;
                view.spawnParticles(HandsOnDelightClient.PAN_SMOKE,
                        new Vector3f(8.0F + spread(3.4F), 5.8F, 8.0F + spread(3.4F)),
                        new Vector3f(spread(0.5F), 4.0F, spread(0.5F)), 0.3F, 1, 0);
            }
            if (meal || !isFragments()) return;
            oil += step * 8.0F;
            while (oil >= 1.0F) {
                oil -= 1.0F;
                view.spawnParticles(HandsOnDelightClient.OIL_POP,
                        new Vector3f(8.0F + spread(3.8F), 4.9F, 8.0F + spread(3.8F)),
                        new Vector3f(0.0F, 0.6F, 0.0F), 0.1F, 1, 0);
            }
        }

        private float spread(float radius) {
            return (random.nextFloat() * 2.0F - 1.0F) * radius;
        }

        private void resetTossPose() {
            dragging = false;
            side = HOME_X;
            reach = HOME_Z;
            Arrays.fill(flightStart, -10F);
            if (blade != null) {
                blade.moveTo(side, 1.18F, reach, 0);
                blade.rotateTo(-8, 32, 0, 0);
                for (NodeView push : pushes) if (push != null) push.moveTo(0, 0, 0, 0);
            }
            if (potMotion != null) {
                potMotion.moveTo(0.0F, 0.0F, 0.0F, 0.0F);
                potMotion.rotateTo(0.0F, 0.0F, 0.0F, 0.0F);
            }
            if (foodMotion != null) {
                foodMotion.moveTo(0.0F, 0.0F, 0.0F, 0.0F);
                foodMotion.rotateTo(0.0F, 0.0F, 0.0F, 0.0F);
            }
        }
    }
}
