import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import com.pockyl.diegesis.api.scene.SceneDefinition;
import io.netty.buffer.Unpooled;
import kitchen.WokSteps;
import kitchen.cookware.CookwareSpec;
import kitchen.cookware.KitchenwareRecipe;
import kitchen.cookware.KitchenwareRecipes;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;
import java.util.Optional;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class SceneCheck {
    static void check(boolean test, String message) {
        if (!test) throw new AssertionError(message);
    }

    public static void main(String[] args) throws Exception {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
        KitchenwareRecipes.initStandalone();
        testSteps();
        testScene(Path.of("src/main/resources/assets/handson_delight/diegesis/scenes/wok_workshop.json"));
        testScene(Path.of("src/main/resources/assets/wok_delight/diegesis/scenes/cookware.json"));
        testMetadata();
        testDelegation();
        testRecipes();
        testCookwareSpecs();
        System.out.println("All headless checks passed. In-game testing is still required.");
    }

    static void testSteps() {
        WokSteps steps = new WokSteps();
        check(steps.syncRecipe("test:dish", true, false), "recipe starts a sequence");
        check(!steps.toss(100), "toss cannot skip the first round");
        long[] now = {100};
        stirTo(steps, 1, now);
        stirTo(steps, 2, now);
        check(!steps.awaitingToss(), "two stirs are not three");
        stirTo(steps, 3, now);
        check(steps.awaitingToss(), "toss follows exactly three stirring stages");
        check(!steps.release(steps.step()), "spoon cannot replace the toss");
        check(steps.toss(now[0] += 5), "required toss accepted");
        check(steps.step() == 4 && !steps.awaitingToss(), "second round begins after toss");
        check(!steps.toss(now[0] += 5), "second toss rejected");
        stirTo(steps, 7, now);
        check(steps.isComplete(), "three second-round stirs complete the sequence");
        check(!steps.release(steps.step()), "completed sequence cannot overfill");
        check(!steps.syncRecipe("test:dish", true, false), "same batch keeps its completed steps");
        check(steps.syncRecipe("test:dish", true, true) && steps.step() == 0, "served meal resets steps");
        check(steps.syncRecipe("test:other", true, false), "recipe change resets steps");
        check(steps.step() == 0, "new recipe begins at zero");
        var gesture = new WokSteps.Sweep();
        gesture.begin(0); gesture.sample(0, true); check(gesture.end(0) == -1, "click");
        gesture.begin(0); gesture.sample(1, false); check(gesture.end(0) == -1, "miss");
        gesture.begin(0);
        for (int i = 0; i < 80; i++) gesture.sample(2, true);
        check(steps.step() == 0, "no early credit");
        int before = gesture.end(0);
        check(steps.release(before) && !steps.release(before) && gesture.end(1) == -1, "one credit per drag");
        WokSteps edited = new WokSteps();
        edited.syncRecipe("test:dish", true, false);
        long[] editTime = {0};
        stirTo(edited, 2, editTime);
        check(edited.resetProgress() && edited.step() == 0, "taking or editing an ingredient resets progress");
        System.out.println("Wok sequence and Sweep release checks OK");
    }

    static void stirTo(WokSteps steps, int target, long[] now) {
        int guard = 0;
        while (steps.step() < target && guard++ < 20) {
            var drag = new WokSteps.Sweep();
            drag.begin(steps.step()); drag.sample(1, true);
            steps.release(drag.end(steps.step()));
            now[0] += 5;
        }
        check(steps.step() == target, "push and release reached stage " + target);
    }

    static void testScene(Path path) throws Exception {
        String json = Files.readString(path);
        JsonObject root = JsonParser.parseString(json).getAsJsonObject();
        var scene = SceneDefinition.CODEC.parse(JsonOps.INSTANCE, root).getOrThrow();
        check(root.get("idle_visible").getAsBoolean(), "idle scene visibility");
        check(json.contains("\"model\": \"wok_in_motion:diegesis/spatula\""), "wok spatula model kept");
        check(!json.contains("stir_fried_cabbage"), "no custom finished-dish model in scene");
        Set<String> ids = new HashSet<>();
        collectIds(root.getAsJsonArray("nodes"), ids);
        for (int i = 0; i < 48; i++) {
            check(ids.contains("dish_" + i), "food fragment node dish_" + i + " exists");
        }
        for (int s = 0; s < 6; s++) {
            for (int k = 0; k < 4; k++) check(!ids.contains("frag_" + s + "_" + k), "custom speck fragment node removed");
        }
        JsonObject item0 = findById(root.getAsJsonArray("nodes"), "item_0");
        check(item0 != null && item0.getAsJsonObject("slot").get("display").getAsString().equals("flat"),
                "raw ingredient slot icons render in pot before meal is ready");
        check(item0.getAsJsonObject("slot").get("ghost_alpha").getAsFloat() == 0.0F, "no ghost icons in wok");
        Set<String> required = new HashSet<>(List.of("pot_motion", "food_motion", "pot", "handle", "ladle",
                "broth", "mouth", "served", "scoop", "soup", "sunk", "badge", "dial_track", "dial",
                "preview", "book_open", "wok_oil"));
        for (int i = 0; i < 6; i++) {
            required.add("item_" + i);
            required.add("melt_" + i);
            required.add("hand_" + i);
            required.add("spill_" + i);
        }
        check(ids.containsAll(required), "required Hands-On and wok nodes exist");
        check(scene.nodes().size() == 7, "two motion roots and five HUD nodes");
        System.out.println("Scene CODEC, dish_* fragments kept, bowl model gone, raw ingredient slots OK: " + path.getFileName());
    }

    static JsonObject findById(JsonArray nodes, String id) {
        for (JsonElement e : nodes) {
            JsonObject o = e.getAsJsonObject();
            if (id.equals(o.get("id").getAsString())) return o;
            if (o.has("children")) {
                JsonObject r = findById(o.getAsJsonArray("children"), id);
                if (r != null) return r;
            }
        }
        return null;
    }

    static void collectIds(JsonArray nodes, Set<String> ids) {
        for (JsonElement value : nodes) {
            JsonObject node = value.getAsJsonObject();
            ids.add(node.get("id").getAsString());
            if (node.has("children")) collectIds(node.getAsJsonArray("children"), ids);
        }
    }

    static void testMetadata() throws Exception {
        JsonObject mod = JsonParser.parseString(Files.readString(Path.of(
                "src/main/resources/fabric.mod.json"))).getAsJsonObject();
        check(mod.get("id").getAsString().equals("wok_delight"), "single mod id is wok_delight");
        check(mod.get("version").getAsString().equals("3.1.0"), "version is 3.1.0");
        var depends = mod.getAsJsonObject("depends");
        check(depends.has("handson_delight") && depends.has("diegesis") && depends.has("farmersdelight"),
                "requires Hands-On, Diegesis and Farmer's Delight");
        check(!depends.has("wok_in_motion"), "no dependency on a separate wok_in_motion mod");
        String mainText = mod.getAsJsonObject("entrypoints").getAsJsonArray("main").toString();
        String clientText = mod.getAsJsonObject("entrypoints").getAsJsonArray("client").toString();
        check(mainText.contains("kitchen.WokDelight"), "main entrypoint declared");
        check(clientText.contains("kitchen.motion.MotionClient"), "client entrypoint declared");
        String mixinsText = mod.getAsJsonArray("mixins").toString();
        check(mixinsText.contains("wok_delight.mixins.json") && mixinsText.contains("wok_preview.mixins.json"),
                "both mixin configs declared");

        Path recipeDir = Path.of("src/main/resources/data/wok_delight/recipe");
        boolean foundKitchenware = false;
        for (Path p : Files.list(recipeDir).toList()) {
            JsonObject r = JsonParser.parseString(Files.readString(p)).getAsJsonObject();
            String type = r.get("type").getAsString();
            check(!type.equals("farmersdelight:cooking"), "no legacy FD-only recipe type in " + p);
            String raw = Files.readString(p);
            check(!raw.contains("item_model") && !raw.contains("stir_fried_cabbage"),
                    "no custom finished-dish model component in " + p);
            if (type.equals("wok_delight:kitchenware")) foundKitchenware = true;
        }
        check(foundKitchenware, "custom kitchenware recipes present");
        System.out.println("Single mod metadata and JSON recipe checks OK");
    }

    static void testDelegation() throws Exception {
        var server = Class.forName("kitchen.motion.WokMotion$WokStation")
                .getDeclaredField("delegate").getType();
        var behavior = Class.forName("kitchen.motion.MotionClient$WokBehavior");
        check(server == com.pockyl.handson_delight.station.PotLogic.class, "server delegates to shipped PotLogic");
        var client = behavior.getDeclaredField("delegate").getType();
        check(client == com.pockyl.handson_delight.client.PotBehavior.class, "client delegates to shipped PotBehavior");
        var flip = behavior.getDeclaredMethod("flipDegrees", int.class, float.class, float.class);
        flip.setAccessible(true);
        for (int face = 0; face < 2; face++) {
            for (float end : new float[]{0, 1}) {
                check((float) flip.invoke(null, face, end, 0F) == 0, "flat after tossing");
            }
            check((float) flip.invoke(null, face, .5F, 0F) % 180 == 90, "half flip in air");
        }
        check(kitchen.motion.WokMotion.ID.getNamespace().equals("handson_delight"), "wok station ID kept");
        check(!WokSteps.forWok(net.minecraft.resources.Identifier.parse("farmersdelight:cooking/ratatouille")),
                "pot dish routing helper intact");
        behavior.getDeclaredMethod("drySurface", com.pockyl.diegesis.api.client.StationView.class);
        behavior.getDeclaredMethod("cookingSmoke", com.pockyl.diegesis.api.client.StationView.class, float.class);
        check(com.pockyl.handson_delight.client.HandsOnDelightClient.PAN_SMOKE != null, "PAN_SMOKE available");
        check(com.pockyl.handson_delight.client.HandsOnDelightClient.OIL_POP != null, "OIL_POP available");
        System.out.println("PotLogic/PotBehavior delegation, preview and toss helpers OK");
    }

    static void testRecipes() throws Exception {
        var ops = RegistryOps.create(JsonOps.INSTANCE,
                RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY));
        JsonObject json = JsonParser.parseString("""
                {
                  "type": "wok_delight:kitchenware",
                  "cookware": "wok",
                  "ingredients": ["minecraft:apple", "minecraft:wheat"],
                  "result": {"id": "minecraft:golden_apple", "count": 3},
                  "container": {"id": "minecraft:bucket"},
                  "cookingtime": 120,
                  "experience": 0.5
                }
                """).getAsJsonObject();
        KitchenwareRecipe r = KitchenwareRecipe.MAP_CODEC.codec().parse(ops, json).getOrThrow();
        check(r.cookware().equals("wok"), "codec cookware field");
        check(r.getCookTime() == 120 && Math.abs(r.getExperience() - 0.5F) < 1e-5, "codec time/xp");
        check(r.result().item().value() == Items.GOLDEN_APPLE && r.result().count() == 3, "arbitrary output item & count");
        check(r.container() != null && r.container().item().value() == Items.BUCKET, "arbitrary container item");
        check(!r.result().components().toString().contains("item_model"),
                "result carries no forced item_model override");

        Item cabbageItem = Items.WHEAT;
        check(KitchenwareRecipe.matchesItems(r.input(), List.of(Items.APPLE, cabbageItem)),
                "cross-mod ingredients match");
        check(!KitchenwareRecipe.matchesItems(r.input(), List.of(Items.APPLE)),
                "missing ingredient rejected");
        check(!KitchenwareRecipe.matchesItems(r.input(), List.of(Items.APPLE, Items.CARROT)), "wrong ingredient rejected");
        check(!KitchenwareRecipe.matchesItems(r.input(), List.of(Items.APPLE, cabbageItem, Items.STICK)),
                "extra ingredient rejected");

        // Backtracking overlapping tag/ingredient cases: [apple-or-carrot, apple] must match [apple, carrot].
        List<Ingredient> overlap = List.of(Ingredient.of(Items.APPLE, Items.CARROT), Ingredient.of(Items.APPLE));
        check(KitchenwareRecipe.matchesItems(overlap, List.of(Items.APPLE, Items.CARROT)),
                "backtracking matcher handles overlapping ingredients");

        // Second JSON using "cooking_time" alias and default bowl container
        JsonObject json2 = JsonParser.parseString("""
                {
                  "type": "wok_delight:kitchenware",
                  "ingredients": ["minecraft:stick"],
                  "result": {"id": "minecraft:torch", "count": 4},
                  "cooking_time": 60
                }
                """).getAsJsonObject();
        KitchenwareRecipe r2 = KitchenwareRecipe.MAP_CODEC.codec().parse(ops, json2).getOrThrow();
        check(r2.getCookTime() == 60 && r2.container() != null && r2.container().item().value() == Items.BOWL
                && r2.result().item().value() == Items.TORCH && r2.result().count() == 4,
                "cooking_time alias and default bowl container work");

        // Stream codec roundtrip (network sync to client recipe book / GUI).
        var registryAccess = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
        RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), registryAccess);
        KitchenwareRecipe.STREAM_CODEC.encode(buf, r);
        KitchenwareRecipe decoded = KitchenwareRecipe.STREAM_CODEC.decode(buf);
        check(decoded.cookware().equals(r.cookware()) && decoded.getCookTime() == 120
                && decoded.result().item().value() == Items.GOLDEN_APPLE && decoded.result().count() == 3
                && decoded.input().size() == 2, "stream codec roundtrip preserves recipe");
        check(KitchenwareRecipes.TYPE.getClass() != null && r.getType() == KitchenwareRecipes.TYPE,
                "recipe uses custom registered RecipeType");

        // Kind filtering and repeatable kinds across multiple holders.
        var keyWok = ResourceKey.create(net.minecraft.core.registries.Registries.RECIPE, Identifier.parse("test:wok_a"));
        var keySteamer = ResourceKey.create(net.minecraft.core.registries.Registries.RECIPE, Identifier.parse("test:steamer_a"));
        var keyStar = ResourceKey.create(net.minecraft.core.registries.Registries.RECIPE, Identifier.parse("test:any"));
        KitchenwareRecipe wokR = new KitchenwareRecipe("", "wok", null, r.input(), r.result(), Optional.empty(), 0, 50);
        KitchenwareRecipe steamR = new KitchenwareRecipe("", "steamer", null, r.input(), r.result(), Optional.empty(), 0, 50);
        KitchenwareRecipe anyR = new KitchenwareRecipe("", "*", null, r.input(), r.result(), Optional.empty(), 0, 50);
        List<RecipeHolder<?>> all = List.of(new RecipeHolder<>(keyWok, wokR),
                new RecipeHolder<>(keySteamer, steamR), new RecipeHolder<>(keyStar, anyR));
        var wokList = KitchenwareRecipes.filterTyped(all, "wok");
        var steamList = KitchenwareRecipes.filterTyped(all, "steamer");
        check(wokList.size() == 2 && steamList.size() == 2, "each cookware kind pulls its own + wildcard recipes");
        check(wokList.stream().anyMatch(h -> h.value() == wokR) && wokList.stream().noneMatch(h -> h.value() == steamR),
                "wok never sees steamer-only recipe");
        check(wokList.stream().anyMatch(h -> KitchenwareRecipe.matchesItems(h.value().input(),
                List.of(Items.APPLE, cabbageItem))), "recipe matching by cookware kind finds recipe");

        // GUI / recipe display data resolves clean result & ingredients without custom models.
        var display = r.display().get(0);
        check(display.result() instanceof net.minecraft.world.item.crafting.display.SlotDisplay.ItemStackSlotDisplay,
                "display result slot present");
        check(r.placementInfo() != null && r.placementInfo().ingredients().size() == 2, "placement info for GUI fill");
        System.out.println("Cross-mod recipe JSON, stream sync, matching, kind filter and display checks OK");
    }

    static void testCookwareSpecs() {
        CookwareSpec wok = CookwareSpec.forKind("wok");
        check(wok.interior().equals("fragments") && wok.sequence(), "wok defaults to fragments + sequence");
        JsonObject o = JsonParser.parseString("""
                {"id": "mypack:copper_wok", "kind": "steamer", "interior": "icons", "sequence": false,
                 "name": "铜蒸锅", "base_block": "farmersdelight:cooking_pot", "scene_model": "wok_in_motion:diegesis/wok"}
                """).getAsJsonObject();
        CookwareSpec custom = CookwareSpec.fromJson(o, CookwareSpec.forKind("steamer"));
        check(custom.kind().equals("steamer") && custom.interior().equals("icons") && !custom.sequence(),
                "custom spec overlays fields");
        check(custom.name().equals("铜蒸锅"), "custom display name kept");
        CookwareSpec otherSameKind = CookwareSpec.fromJson(JsonParser.parseString(
                "{\"kind\":\"steamer\"}").getAsJsonObject(), CookwareSpec.forKind("steamer"));
        check(custom.kind().equals(otherSameKind.kind()), "different blocks can share a repeatable kind");
        check(CookwareSpec.normalizeInterior("pot").equals("native")
                && CookwareSpec.normalizeInterior("fragment").equals("fragments"), "interior aliases normalized");
        System.out.println("CookwareSpec per-kind interior/sequence and repeatable kinds checks OK");
    }
}
