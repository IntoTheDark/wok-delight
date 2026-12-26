package kitchen.cookware;

import com.google.gson.JsonObject;
import net.minecraft.resources.Identifier;

public record CookwareSpec(
        String kind,
        String interior,
        boolean sequence,
        String name,
        Identifier blockModel,
        Identifier itemModel,
        Identifier baseBlock,
        Identifier sceneModel,
        Identifier scene,
        float shapeFloor,
        float shapeDepth,
        float shapeSpoonEnd,
        float shapeRim,
        float shapeLean,
        int shapeLiquid) {

    public static final String FRAGMENTS = "fragments";
    public static final String ICONS = "icons";
    public static final String NATIVE = "native";

    public CookwareSpec {
        kind = kind == null || kind.isBlank() ? "wok" : kind.trim();
        interior = normalizeInterior(interior);
    }

    public static CookwareSpec forKind(String kind) {
        String safeKind = kind == null || kind.isBlank() ? "wok" : kind.trim();
        boolean wok = safeKind.equals("wok");
        return new CookwareSpec(safeKind, wok ? FRAGMENTS : ICONS, wok, null,
                Identifier.parse("wok_delight:block/wok"),
                Identifier.parse("wok_delight:block/wok"),
                Identifier.parse("wok_delight:wok"),
                Identifier.parse("wok_in_motion:diegesis/wok"),
                null, 1.1F, 2.35F, 2.0F, 6.0F, 22.5F, 0);
    }

    public static CookwareSpec fallbackWok() {
        return forKind("wok");
    }

    public static String normalizeInterior(String value) {
        if (value == null) return FRAGMENTS;
        String v = value.trim().toLowerCase(java.util.Locale.ROOT);
        return switch (v) {
            case FRAGMENTS, "fragment" -> FRAGMENTS;
            case ICONS, "icon" -> ICONS;
            case NATIVE, "pot", "vanilla" -> NATIVE;
            default -> FRAGMENTS;
        };
    }

    private static String str(JsonObject o, String key, String fallback) {
        return o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsString() : fallback;
    }

    private static Identifier id(JsonObject o, String key, Identifier fallback) {
        String s = str(o, key, null);
        return s == null || s.isBlank() ? fallback : Identifier.parse(s);
    }

    public static CookwareSpec fromJson(JsonObject o, CookwareSpec base) {
        CookwareSpec b = base != null ? base : forKind("wok");
        String kind = str(o, "kind", b.kind);
        String interior = str(o, "interior", b.interior);
        boolean sequence = o.has("sequence") && o.get("sequence").isJsonPrimitive() ? o.get("sequence").getAsBoolean() : b.sequence;
        String name = o.has("name") && o.get("name").isJsonPrimitive() ? o.get("name").getAsString() : b.name;
        Identifier blockModel = id(o, "block_model", b.blockModel);
        Identifier itemModel = id(o, "item_model", b.itemModel);
        Identifier baseBlock = id(o, "base_block", b.baseBlock);
        Identifier sceneModel = id(o, "scene_model", b.sceneModel);
        Identifier scene = id(o, "scene", b.scene);
        JsonObject shape = o.has("shape") && o.get("shape").isJsonObject() ? o.getAsJsonObject("shape") : null;
        float floor = fnum(shape, "floor", b.shapeFloor);
        float depth = fnum(shape, "depth", b.shapeDepth);
        float spoonEnd = fnum(shape, "spoon_end", b.shapeSpoonEnd);
        float rim = fnum(shape, "rim", b.shapeRim);
        float lean = fnum(shape, "lean", b.shapeLean);
        int liquid = shape != null && shape.has("liquid") ? shape.get("liquid").getAsInt() : b.shapeLiquid;
        return new CookwareSpec(kind, interior, sequence, name, blockModel, itemModel, baseBlock, sceneModel, scene,
                floor, depth, spoonEnd, rim, lean, liquid);
    }

    private static float fnum(JsonObject o, String key, float fallback) {
        if (o == null || !o.has(key) || !o.get(key).isJsonPrimitive()) return fallback;
        float v = o.get(key).getAsFloat();
        return Float.isFinite(v) ? v : fallback;
    }

    public JsonObject toJson(Identifier blockId) {
        JsonObject o = new JsonObject();
        o.addProperty("id", blockId.toString());
        o.addProperty("kind", kind);
        o.addProperty("interior", interior);
        o.addProperty("sequence", sequence);
        if (name != null && !name.isEmpty()) o.addProperty("name", name);
        o.addProperty("block_model", blockModel.toString());
        o.addProperty("item_model", itemModel.toString());
        o.addProperty("base_block", baseBlock.toString());
        o.addProperty("scene_model", sceneModel.toString());
        if (scene != null) o.addProperty("scene", scene.toString());
        JsonObject shape = new JsonObject();
        shape.addProperty("floor", shapeFloor);
        shape.addProperty("depth", shapeDepth);
        shape.addProperty("spoon_end", shapeSpoonEnd);
        shape.addProperty("rim", shapeRim);
        shape.addProperty("lean", shapeLean);
        shape.addProperty("liquid", shapeLiquid);
        o.add("shape", shape);
        return o;
    }
}
