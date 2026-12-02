package dev.anya.nomnomuwu.narration;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

final class NarrationFiles {
    static final Path ROOT = Path.of(System.getProperty("nomnomuwu.narrationRoot"));
    private NarrationFiles() {}
    static JsonObject read(String name) throws Exception {
        Path file = ROOT.resolve(name);
        return Files.isRegularFile(file) ? JsonParser.parseString(Files.readString(file)).getAsJsonObject() : null;
    }
    static void write(String name, JsonObject value) throws Exception {
        Files.createDirectories(ROOT);
        Path file = ROOT.resolve(name), temporary = ROOT.resolve(name + ".tmp");
        Files.writeString(temporary, new GsonBuilder().setPrettyPrinting().create().toJson(value) + "\n");
        Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }
    static void require(boolean condition, String code) {
        if (!condition) throw new IllegalStateException(code);
    }
    static void fail(String role, Throwable failure) {
        String code = failure.getMessage();
        if (code == null || !code.matches("[A-Z0-9_]{1,100}")) code = "NARRATION_FIXTURE_FAILURE";
        JsonObject result = new JsonObject();
        result.addProperty("status", "failed"); result.addProperty("failure_code", code);
        try { write(role + "-result.json", result); } catch (Exception ignored) {}
        System.out.println("NOMNOM_NARRATION_FAILURE " + role + " " + code);
        failure.printStackTrace(); // Runner-private log; only bounded diagnostics are collected.
    }
}
