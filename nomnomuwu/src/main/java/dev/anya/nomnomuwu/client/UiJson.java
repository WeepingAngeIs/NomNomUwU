package dev.anya.nomnomuwu.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/** Small defensive readers for the server-owned UI model. */
final class UiJson {
    private UiJson() {}

    static JsonObject object(JsonObject parent, String name) {
        JsonElement value = parent.get(name);
        return value != null && value.isJsonObject() ? value.getAsJsonObject() : new JsonObject();
    }

    static JsonArray array(JsonObject parent, String name) {
        JsonElement value = parent.get(name);
        return value != null && value.isJsonArray() ? value.getAsJsonArray() : new JsonArray();
    }

    static String text(JsonObject parent, String name, String fallback) {
        try { return parent.has(name) ? parent.get(name).getAsString() : fallback; }
        catch (RuntimeException exception) { return fallback; }
    }

    static boolean flag(JsonObject parent, String name, boolean fallback) {
        try { return parent.has(name) ? parent.get(name).getAsBoolean() : fallback; }
        catch (RuntimeException exception) { return fallback; }
    }

    static int number(JsonObject parent, String name, int fallback) {
        try { return parent.has(name) ? parent.get(name).getAsInt() : fallback; }
        catch (RuntimeException exception) { return fallback; }
    }

    static double decimal(JsonObject parent, String name, double fallback) {
        try {
            double result = parent.has(name) ? parent.get(name).getAsDouble() : fallback;
            return Double.isFinite(result) ? result : fallback;
        } catch (RuntimeException exception) { return fallback; }
    }

    static String compact(double value) {
        return value == Math.rint(value) ? Long.toString((long) value) : String.format(java.util.Locale.ROOT, "%.1f", value);
    }
}
