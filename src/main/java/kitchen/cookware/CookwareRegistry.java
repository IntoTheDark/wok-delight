package kitchen.cookware;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.pockyl.diegesis.api.Diegesis;
import com.pockyl.handson_delight.station.CookingPotStation;
import net.fabricmc.fabric.api.object.builder.v1.block.entity.FabricBlockEntityType;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockBehaviour;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import kitchen.WokDelight;
import kitchen.motion.WokMotion;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class CookwareRegistry {
    private static final Logger LOGGER = LoggerFactory.getLogger("wok_delight");
    private static final List<Registered> ALL = new ArrayList<>();
    private static boolean initialized;

    public record Registered(Identifier blockId, CookwareBlock block, Item item, Identifier stationId,
            Identifier sceneId, CookwareSpec spec, boolean ownBlockstate) {
    }

    private CookwareRegistry() {
    }

    public static List<Registered> all() {
        return List.copyOf(ALL);
    }

    public static synchronized void initialize() {
        if (initialized) return;
        initialized = true;

        CookwareSpec wokSpec = CookwareSpec.forKind("wok");
        CookwareSpec steamerSpec = CookwareSpec.forKind("steamer");

        Map<String, CookwareSpec> specs = new LinkedHashMap<>();
        Identifier wokId = WokDelight.ID;
        Identifier steamerId = Identifier.fromNamespaceAndPath("wok_delight", "steamer");
        specs.put(wokId.toString(), wokSpec);
        specs.put(steamerId.toString(), steamerSpec);

        Path file = FabricLoader.getInstance().getConfigDir().resolve("wok_delight").resolve("cookwares.json");
        try {
            Files.createDirectories(file.getParent());
            if (!Files.exists(file)) {
                JsonArray template = new JsonArray();
                template.add(wokSpec.toJson(wokId));
                template.add(steamerSpec.toJson(steamerId));
                Files.writeString(file, new GsonBuilder().setPrettyPrinting().create().toJson(template)
                        + "\n", StandardCharsets.UTF_8);
            } else {
                String text = Files.readString(file, StandardCharsets.UTF_8);
                JsonElement parsed = JsonParser.parseString(text);
                if (parsed.isJsonArray()) {
                    for (JsonElement element : parsed.getAsJsonArray()) {
                        if (!element.isJsonObject()) continue;
                        JsonObject obj = element.getAsJsonObject();
                        if (!obj.has("id")) continue;
                        String id = obj.get("id").getAsString();
                        CookwareSpec base = specs.getOrDefault(id,
                                CookwareSpec.forKind(optString(obj, "kind", "wok")));
                        specs.put(id, CookwareSpec.fromJson(obj, base));
                    }
                } else {
                    LOGGER.warn("Config {} is not a JSON array; using built-in cookware defaults", file);
                }
            }
        } catch (Exception e) {
            LOGGER.warn("Could not read cookware config {}; using built-in cookware defaults", file, e);
        }

        for (Map.Entry<String, CookwareSpec> entry : specs.entrySet()) {
            Identifier id = Identifier.parse(entry.getKey());
            CookwareSpec spec = entry.getValue();
            boolean originalWok = id.equals(wokId);
            registerOne(id, spec, originalWok);
        }
    }

    private static String optString(JsonObject o, String key, String fallback) {
        return o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsString() : fallback;
    }

    private static void registerOne(Identifier id, CookwareSpec spec, boolean originalWok) {
        ResourceKey<Block> blockKey = ResourceKey.create(Registries.BLOCK, id);
        CookwareBlock block = Registry.register(BuiltInRegistries.BLOCK, blockKey,
                new CookwareBlock(BlockBehaviour.Properties.ofFullCopy(Blocks.CAULDRON).noOcclusion()
                        .strength(2f, 6f).setId(blockKey), spec));
        ResourceKey<Item> itemKey = ResourceKey.create(Registries.ITEM, id);
        BlockItem item = Registry.register(BuiltInRegistries.ITEM, itemKey, new BlockItem(block,
                new Item.Properties().setId(itemKey).useBlockDescriptionPrefix().stacksTo(1)) {
            @Override
            public Component getName(ItemStack stack) {
                return spec.name() != null && !spec.name().isEmpty()
                        ? Component.literal(spec.name()) : super.getName(stack);
            }
        });

        ((FabricBlockEntityType) vectorwing.farmersdelight.common.registry.ModBlockEntityTypes.COOKING_POT.get())
                .addValidBlock(block);

        Identifier stationId = originalWok ? WokMotion.ID : id;
        Identifier sceneId = spec.scene() != null ? spec.scene() : (originalWok
                ? Identifier.fromNamespaceAndPath("handson_delight", "wok_workshop")
                : Identifier.fromNamespaceAndPath("wok_delight", "cookware"));

        Diegesis.register(Diegesis.station(stationId)
                .block(() -> block)
                .scene(sceneId)
                .schema(CookingPotStation.SCHEMA)
                .logic(WokMotion.WokStation::new)
                .orientation(com.pockyl.diegesis.api.station.StationType.Orientation.BLOCK_OPPOSITE)
                .openWhen(WokMotion::opens)
                .idleLogic()
                .hidesBlock()
                .build());

        ALL.add(new Registered(id, block, item, stationId, sceneId, spec, originalWok));
        if (originalWok) {
            WokDelight.wok = block;
        }
    }

    public static Item representativeItem(String kind) {
        for (Registered r : ALL) {
            if (r.spec.kind().equals(kind)) return r.item();
        }
        for (Registered r : ALL) {
            if (r.spec.kind().equals("wok")) return r.item();
        }
        return null;
    }
}
