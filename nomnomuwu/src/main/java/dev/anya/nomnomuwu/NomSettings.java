package dev.anya.nomnomuwu;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;

/** The sole server-authoritative settings object, stored in the world's NomData. */
public final class NomSettings {
    public int firstMilestone = 3;
    public List<Integer> laterPercentages = List.of(10, 20, 35, 50, 70, 90);
    public List<Integer> explicitMilestones = List.of();
    public double heartsPerMilestone = 1.0;
    public int minNutrition = 1;
    public List<String> excludedIds = List.of();
    public List<String> excludedNamespaces = List.of();
    public boolean showUndiscoveredNames = false;
    public boolean feedingEnabled = true;
    public boolean sharingEnabled = true;
    public boolean defaultAllowFeeding = true;
    public double feedRange = 3.0;
    public int cooldownTicks = 20;
    public boolean hungerBars = true;
    public double hungerRange = 8.0;
    public String hungerVisibility = "targeted";
    public boolean safeSpecialFoodsOnly = true;

    private static final Set<String> KEYS = Set.of(
        "firstMilestone", "laterPercentages", "explicitMilestones", "heartsPerMilestone",
        "minNutrition", "excludedIds", "excludedNamespaces", "showUndiscoveredNames",
        "feedingEnabled", "sharingEnabled", "defaultAllowFeeding", "feedRange",
        "cooldownTicks", "hungerBars", "hungerRange", "hungerVisibility", "safeSpecialFoodsOnly");

    public JsonObject toJson() {
        JsonObject out = new JsonObject();
        out.addProperty("firstMilestone", firstMilestone);
        out.add("laterPercentages", numbers(laterPercentages));
        out.add("explicitMilestones", numbers(explicitMilestones));
        out.addProperty("heartsPerMilestone", heartsPerMilestone);
        out.addProperty("minNutrition", minNutrition);
        out.add("excludedIds", strings(excludedIds));
        out.add("excludedNamespaces", strings(excludedNamespaces));
        out.addProperty("showUndiscoveredNames", showUndiscoveredNames);
        out.addProperty("feedingEnabled", feedingEnabled);
        out.addProperty("sharingEnabled", sharingEnabled);
        out.addProperty("defaultAllowFeeding", defaultAllowFeeding);
        out.addProperty("feedRange", feedRange);
        out.addProperty("cooldownTicks", cooldownTicks);
        out.addProperty("hungerBars", hungerBars);
        out.addProperty("hungerRange", hungerRange);
        out.addProperty("hungerVisibility", hungerVisibility);
        out.addProperty("safeSpecialFoodsOnly", safeSpecialFoodsOnly);
        return out;
    }

    /** Validates a partial update in full before changing any setting. Unknown keys fail closed. */
    public void applyJson(JsonObject patch) {
        if (patch == null) throw invalid("Settings must be an object");
        JsonObject merged = toJson();
        for (var entry : patch.entrySet()) {
            if (!KEYS.contains(entry.getKey())) throw invalid("Unknown setting: " + entry.getKey());
            merged.add(entry.getKey(), entry.getValue().deepCopy());
        }
        NomSettings next = new NomSettings();
        next.firstMilestone = integer(merged.get("firstMilestone"), "firstMilestone", 1, 1_000_000);
        next.laterPercentages = integerList(merged, "laterPercentages", 1, 100);
        next.explicitMilestones = integerList(merged, "explicitMilestones", 1, 1_000_000);
        next.heartsPerMilestone = number(merged.get("heartsPerMilestone"), "heartsPerMilestone", 0, 100);
        next.minNutrition = integer(merged.get("minNutrition"), "minNutrition", 0, 1000);
        next.excludedIds = stringList(merged, "excludedIds", true);
        next.excludedNamespaces = stringList(merged, "excludedNamespaces", false);
        next.showUndiscoveredNames = bool(merged, "showUndiscoveredNames");
        next.feedingEnabled = bool(merged, "feedingEnabled");
        next.sharingEnabled = bool(merged, "sharingEnabled");
        next.defaultAllowFeeding = bool(merged, "defaultAllowFeeding");
        next.feedRange = number(merged.get("feedRange"), "feedRange", 0.5, 6.0);
        next.cooldownTicks = integer(merged.get("cooldownTicks"), "cooldownTicks", 1, 1200);
        next.hungerBars = bool(merged, "hungerBars");
        next.hungerRange = number(merged.get("hungerRange"), "hungerRange", 0, 32);
        next.hungerVisibility = text(merged.get("hungerVisibility"), "hungerVisibility");
        if (!Set.of("targeted", "nearby", "off").contains(next.hungerVisibility))
            throw invalid("hungerVisibility must be targeted, nearby, or off");
        next.safeSpecialFoodsOnly = bool(merged, "safeSpecialFoodsOnly");
        if (!next.safeSpecialFoodsOnly)
            throw invalid("safeSpecialFoodsOnly must stay true; unsafe food callbacks cannot be enabled");

        firstMilestone = next.firstMilestone;
        laterPercentages = next.laterPercentages;
        explicitMilestones = next.explicitMilestones;
        heartsPerMilestone = next.heartsPerMilestone;
        minNutrition = next.minNutrition;
        excludedIds = next.excludedIds;
        excludedNamespaces = next.excludedNamespaces;
        showUndiscoveredNames = next.showUndiscoveredNames;
        feedingEnabled = next.feedingEnabled;
        sharingEnabled = next.sharingEnabled;
        defaultAllowFeeding = next.defaultAllowFeeding;
        feedRange = next.feedRange;
        cooldownTicks = next.cooldownTicks;
        hungerBars = next.hungerBars;
        hungerRange = next.hungerRange;
        hungerVisibility = next.hungerVisibility;
        safeSpecialFoodsOnly = next.safeSpecialFoodsOnly;
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putInt("schema", 1);
        tag.putString("json", toJson().toString());
        return tag;
    }

    public static NomSettings load(CompoundTag tag) {
        NomSettings settings = new NomSettings();
        if (!tag.contains("json")) return settings;
        try {
            JsonElement parsed = JsonParser.parseString(tag.getString("json"));
            if (!parsed.isJsonObject()) throw invalid("Stored settings must be an object");
            settings.applyJson(parsed.getAsJsonObject());
        } catch (RuntimeException ex) {
            LogUtils.getLogger().error("NomNomUwU settings could not be read; using defaults: {}", ex.getMessage());
        }
        return settings;
    }

    /** Only these values affect the eligible-food denominator. */
    public String catalogFingerprint() {
        return minNutrition + "|" + String.join(",", excludedIds) + "|" + String.join(",", excludedNamespaces);
    }

    private static JsonArray numbers(List<Integer> values) {
        JsonArray out = new JsonArray();
        values.forEach(out::add);
        return out;
    }

    private static JsonArray strings(List<String> values) {
        JsonArray out = new JsonArray();
        values.forEach(out::add);
        return out;
    }

    private static List<Integer> integerList(JsonObject object, String key, int min, int max) {
        JsonElement element = object.get(key);
        if (!element.isJsonArray() || element.getAsJsonArray().size() > 128)
            throw invalid(key + " must be an array of at most 128 integers");
        TreeSet<Integer> values = new TreeSet<>();
        for (JsonElement value : element.getAsJsonArray()) values.add(integer(value, key, min, max));
        return List.copyOf(values);
    }

    private static List<String> stringList(JsonObject object, String key, boolean ids) {
        JsonElement element = object.get(key);
        if (!element.isJsonArray() || element.getAsJsonArray().size() > 4096)
            throw invalid(key + " must be an array of at most 4096 strings");
        TreeSet<String> values = new TreeSet<>();
        for (JsonElement value : element.getAsJsonArray()) {
            String string = text(value, key).trim();
            if (ids) {
                ResourceLocation id = ResourceLocation.tryParse(string);
                if (id == null || !string.contains(":")) throw invalid("Invalid item ID: " + string);
                string = id.toString();
            } else if (!string.matches("[a-z0-9_.-]+")) {
                throw invalid("Invalid namespace: " + string);
            }
            values.add(string);
        }
        return List.copyOf(values);
    }

    private static boolean bool(JsonObject object, String key) {
        JsonElement value = object.get(key);
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isBoolean())
            throw invalid(key + " must be true or false");
        return value.getAsBoolean();
    }

    private static String text(JsonElement value, String key) {
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString())
            throw invalid(key + " must be a string");
        String result = value.getAsString();
        if (result.length() > 256) throw invalid(key + " is too long");
        return result;
    }

    private static int integer(JsonElement value, String key, int min, int max) {
        double number = number(value, key, min, max);
        if (number != Math.rint(number)) throw invalid(key + " must be a whole number");
        return (int) number;
    }

    private static double number(JsonElement value, String key, double min, double max) {
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber())
            throw invalid(key + " must be a number");
        double result = value.getAsDouble();
        if (!Double.isFinite(result) || result < min || result > max)
            throw invalid(key + " must be between " + min + " and " + max);
        return result;
    }

    private static IllegalArgumentException invalid(String message) {
        return new IllegalArgumentException(message);
    }
}
