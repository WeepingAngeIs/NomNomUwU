package dev.anya.nomnomuwu.gametest;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.io.InputStream;
import java.net.JarURLConnection;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import net.minecraft.SharedConstants;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.internal.versions.neoforge.NeoForgeVersion;

/** Test-companion-only proof of the exact archive and runtime actually loaded by the game. */
public final class RuntimeIdentityProbe {
    private static final String VERSION = "0.1.0-beta.4";
    private static final String PRODUCTION_FILE = "NomNomUwU-1.21.1-neoforge-" + VERSION + ".jar";
    private static final String FIXTURE_FILE = "NomNomUwU-test-fixtures-" + VERSION + ".jar";
    private static final String JAVA_RUNTIME = "21.0.13.1+2-LTS";
    private static final List<String> COMMON_CLASSES = List.of(
            "dev.anya.nomnomuwu.NomNomUwU",
            "dev.anya.nomnomuwu.FoodInteractions",
            "dev.anya.nomnomuwu.NomNetwork");
    private static final List<String> CLIENT_CLASSES = List.of(
            "dev.anya.nomnomuwu.client.NomJournalScreen",
            "dev.anya.nomnomuwu.client.NomRecipeScreen",
            "dev.anya.nomnomuwu.client.NomSettingsScreen",
            "dev.anya.nomnomuwu.client.BookUi",
            "dev.anya.nomnomuwu.client.BookButton");
    private static final Set<String> GAME_TESTS = Set.of(
            "strangersFeedVanillaThroughInteraction", "recipientOptOutIsImmediateAndPersistent",
            "deliberateShareConsumesOneAndCreditsBoth", "oddModdedMealKeepsExactHalvesAcrossPersistence",
            "duplicateAndOffhandCallsCannotDoubleConsume", "moddedContainerReturnsExactlyOnceToGiver",
            "sharedContainerMealReturnsOneContainer", "harmfulAndCustomFoodsFailBeforeConsumption",
            "beneficialEffectUsesNativeConsumptionOnlyOnce", "changingEffectSupplierCannotReplaceValidatedEffect",
            "eligibilityRejectsRangeFullnessAndNonfoodBeforeConsume", "invalidFoodComponentsFailWithoutConsumption",
            "progressHeartsAndOptOutSurvivePlayerReplacement", "percentageCommandsAreExplicitAndPermissionChecked",
            "serverSettingsRejectInvalidPatchAtomically", "cookbookRevealsRecipesOnlyAfterRecipientsTaste",
            "clientActionsCannotGrantAuthorityAndOptOutIsImmediate");
    private static final Set<String> REQUIRED_CAPTURES = Set.of(
            "journal", "discover", "cookbook-focus", "recipe", "together", "settings-first",
            "settings-last", "reduced-motion", "wide-spread", "wide-search");
    private static final Set<String> CHECKPOINTS = new LinkedHashSet<>();
    private static JsonObject verified;
    private static String verifiedSide;
    private static Path proofPath;
    private static Path productionPath;
    private static String productionSha;
    private static long productionBytes;

    private RuntimeIdentityProbe() {}

    public static void serverRegistration() { checkpoint("server", "gametest-registration"); }

    public static void gameTest(String name) {
        require(GAME_TESTS.contains(name), "UNKNOWN_GAME_TEST");
        checkpoint("server", "gametest:" + name);
    }

    public static void clientReady() { checkpoint("client", "client-ready"); }

    public static void captured(String scenario) {
        require(REQUIRED_CAPTURES.contains(scenario) || scenario.equals("page-turn"), "UNKNOWN_CAPTURE");
        checkpoint("client", "capture:" + scenario);
    }

    public static synchronized void clientComplete() {
        try {
            require(CHECKPOINTS.contains("client-ready"), "CLIENT_ENTRY_MISSING");
            for (String required : REQUIRED_CAPTURES)
                require(CHECKPOINTS.contains("capture:" + required), "REQUIRED_CAPTURE_ENTRY_MISSING");
            checkpoint("client", "client-smoke-complete");
        } catch (RuntimeException failure) {
            invalidateProof();
            throw failure;
        }
    }

    private static synchronized void checkpoint(String side, String checkpoint) {
        try {
            if (verified == null) {
                proofPath = Path.of(requiredProperty("nomnomuwu.runtimeProof")).toAbsolutePath().normalize();
                require(proofPath.getFileName().toString().equals("runtime-proof.json"), "INVALID_PROOF_FILENAME");
                Files.deleteIfExists(proofPath); // A stale success must never survive a failed new attempt.
                verified = inspect(side);
                verifiedSide = side;
            }
            require(side.equals(verifiedSide), "RUNTIME_SIDE_MISMATCH");
            require(Files.size(productionPath) == productionBytes && digest(productionPath).equals(productionSha),
                    "PRODUCTION_ARCHIVE_CHANGED_DURING_RUN");
            CHECKPOINTS.add(checkpoint);
            JsonObject output = verified.deepCopy();
            JsonArray checkpoints = new JsonArray();
            CHECKPOINTS.forEach(checkpoints::add);
            output.add("checkpoints", checkpoints);
            Files.createDirectories(proofPath.getParent());
            Path temporary = proofPath.resolveSibling("runtime-proof.json.tmp");
            Files.writeString(temporary, new GsonBuilder().setPrettyPrinting().create().toJson(output) + "\n", StandardCharsets.UTF_8);
            Files.move(temporary, proofPath, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (ProbeFailure failure) {
            invalidateProof();
            throw failure;
        } catch (Exception failure) {
            invalidateProof();
            // Do not leak exception paths, launcher arguments or filesystem URLs into evidence.
            throw new ProbeFailure("ORIGIN_OR_PROOF_IO_FAILED");
        }
    }

    private static JsonObject inspect(String side) throws Exception {
        require(Boolean.getBoolean("nomnomuwu.packagedVerification"), "PACKAGED_VERIFICATION_NOT_ENABLED");
        require(side.equals("server") || side.equals("client"), "INVALID_SIDE");
        String minecraft = SharedConstants.getCurrentVersion().getName();
        String neoforge = NeoForgeVersion.getVersion();
        String runtime = System.getProperty("java.runtime.version", "");
        require(minecraft.equals("1.21.1"), "MINECRAFT_VERSION_MISMATCH");
        require(neoforge.equals("21.1.249"), "NEOFORGE_VERSION_MISMATCH");
        require(Runtime.version().feature() == 21 && runtime.equals(JAVA_RUNTIME), "JAVA_RUNTIME_VERSION_MISMATCH");
        String vendor = System.getProperty("java.vendor", "");
        require(vendor.matches("[A-Za-z0-9 ._()+,-]{1,100}"), "INVALID_JAVA_VENDOR_METADATA");
        String commit = requiredEnvironment("GITHUB_SHA");
        String run = requiredEnvironment("GITHUB_RUN_ID");
        require(commit.matches("[0-9a-f]{40}") && run.matches("[0-9]{1,20}"), "INVALID_WORKFLOW_IDENTITY");

        productionPath = expectedArchive("nomnomuwu.expectedJar", PRODUCTION_FILE);
        Path fixture = expectedArchive("nomnomuwu.expectedFixtureJar", FIXTURE_FILE);
        require(!Files.isSameFile(productionPath, fixture), "PRODUCTION_AND_FIXTURE_MUST_DIFFER");
        productionSha = requiredEnvironment("NOMNOMUWU_EXPECTED_JAR_SHA256");
        require(productionSha.matches("[0-9a-f]{64}"), "INVALID_EXPECTED_JAR_DIGEST");
        String byteText = requiredEnvironment("NOMNOMUWU_EXPECTED_JAR_BYTES");
        require(byteText.matches("[1-9][0-9]{0,8}"), "INVALID_EXPECTED_JAR_SIZE");
        productionBytes = Long.parseLong(byteText);
        require(Files.size(productionPath) == productionBytes && digest(productionPath).equals(productionSha),
                "EXPECTED_PRODUCTION_JAR_MISMATCH");

        var productionContainer = ModList.get().getModContainerById("nomnomuwu").orElseThrow(() -> new ProbeFailure("PRODUCTION_MOD_MISSING"));
        require(productionContainer.getModInfo().getVersion().toString().equals(VERSION), "LOADED_MOD_VERSION_MISMATCH");
        Path loadedProduction = ModList.get().getModFileById("nomnomuwu").getFile().getFilePath();
        requireArchive(loadedProduction, productionPath);
        require(ModList.get().getModContainerById(NomTestMod.ID).isPresent(), "FIXTURE_MOD_MISSING");
        Path loadedFixture = ModList.get().getModFileById(NomTestMod.ID).getFile().getFilePath();
        requireArchive(loadedFixture, fixture);

        JsonObject mod;
        try (ZipFile archive = new ZipFile(productionPath.toFile())) {
            require(archive.stream().noneMatch(entry -> entry.getName().contains("/gametest/")
                    || entry.getName().contains("nomnomuwu_test") || entry.getName().endsWith(".jar")),
                    "FIXTURE_OR_NESTED_JAR_IN_PRODUCTION");
            String metadata = new String(entryBytes(archive, "META-INF/neoforge.mods.toml"), StandardCharsets.UTF_8);
            mod = inspectMetadata(metadata);
        }
        JsonArray origins = new JsonArray();
        for (String name : COMMON_CLASSES) origins.add(inspectClass(name, productionPath));
        if (side.equals("client")) for (String name : CLIENT_CLASSES) origins.add(inspectClass(name, productionPath));
        origins.add(inspectClass("dev.anya.nomnomuwu.gametest.NomTestMod", fixture));

        JsonObject java = new JsonObject();
        java.addProperty("feature", Runtime.version().feature());
        java.addProperty("runtime_version", runtime);
        java.addProperty("vendor", vendor);
        JsonObject origin = new JsonObject();
        origin.addProperty("kind", "packaged-jar");
        origin.addProperty("mod_file_matches_expected", true);
        origin.add("code_sources", origins);
        JsonObject result = new JsonObject();
        result.addProperty("schema", 1);
        result.addProperty("status", "passed");
        result.addProperty("side", side);
        result.addProperty("source_commit", commit);
        result.addProperty("source_run_id", run);
        result.addProperty("minecraft", minecraft);
        result.addProperty("neoforge", neoforge);
        result.add("java", java);
        result.add("production_jar", archiveIdentity(productionPath));
        result.add("fixture_jar", archiveIdentity(fixture));
        result.add("mod", mod);
        result.add("origin", origin);
        return result;
    }

    private static JsonObject inspectClass(String name, Path expected) throws Exception {
        Class<?> type = Class.forName(name, false, RuntimeIdentityProbe.class.getClassLoader());
        require(type.getProtectionDomain() != null && type.getProtectionDomain().getCodeSource() != null,
                "CLASS_CODE_SOURCE_MISSING");
        URL source = type.getProtectionDomain().getCodeSource().getLocation();
        require(source != null, "CLASS_CODE_SOURCE_URL_MISSING");
        Origin code = resolveOrigin(source);
        requireArchive(code.archive(), expected);
        String entry = name.replace('.', '/') + ".class";
        URL resource = type.getResource("/" + entry);
        require(resource != null, "CLASS_RESOURCE_MISSING");
        Origin resourceOrigin = resolveOrigin(resource);
        requireArchive(resourceOrigin.archive(), expected);
        byte[] resourceBytes;
        try (InputStream stream = resource.openStream()) {
            resourceBytes = stream.readNBytes(1_048_577);
        }
        require(resourceBytes.length <= 1_048_576, "CLASS_RESOURCE_TOO_LARGE");
        try (ZipFile archive = new ZipFile(expected.toFile())) {
            require(Arrays.equals(resourceBytes, entryBytes(archive, entry)), "CLASS_RESOURCE_DIFFERS_FROM_JAR");
        }
        JsonObject result = new JsonObject();
        result.addProperty("class", name);
        result.addProperty("archive", expected.getFileName().toString());
        result.addProperty("source_kind", code.kind());
        result.addProperty("matches_expected", true);
        result.addProperty("resource_bytes_match_archive", true);
        return result;
    }

    /** SecureJarHandler's public UnionFileSystem API exposes the underlying archive path. */
    private static Origin resolveOrigin(URL url) throws Exception {
        URI uri = url.toURI();
        if (uri.getScheme().equals("union")) {
            Path virtual = Path.of(uri);
            Object filesystem = virtual.getFileSystem();
            require(filesystem.getClass().getName().equals("cpw.mods.niofs.union.UnionFileSystem"), "UNKNOWN_UNION_FILESYSTEM");
            Object primary = filesystem.getClass().getMethod("getPrimaryPath").invoke(filesystem);
            require(primary instanceof Path, "UNION_PRIMARY_PATH_MISSING");
            Path archive = ((Path) primary).toRealPath();
            require(Files.isRegularFile(archive) && archive.getFileName().toString().endsWith(".jar"), "CLASS_DIRECTORY_OR_NONJAR_ORIGIN");
            return new Origin(archive, "union");
        }
        if (uri.getScheme().equals("jar")) {
            var connection = url.openConnection();
            require(connection instanceof JarURLConnection, "UNKNOWN_JAR_CONNECTION");
            URL archiveUrl = ((JarURLConnection) connection).getJarFileURL();
            require(archiveUrl.getProtocol().equals("file"), "NONLOCAL_JAR_ORIGIN");
            Path archive = Path.of(archiveUrl.toURI()).toRealPath();
            require(Files.isRegularFile(archive), "NONFILE_JAR_ORIGIN");
            return new Origin(archive, "jar");
        }
        require(uri.getScheme().equals("file"), "UNKNOWN_CLASS_ORIGIN_SCHEME");
        Path archive = Path.of(uri).toRealPath();
        require(Files.isRegularFile(archive) && archive.getFileName().toString().endsWith(".jar"), "CLASS_DIRECTORY_OR_NONJAR_ORIGIN");
        return new Origin(archive, "jar");
    }

    private static Path expectedArchive(String property, String filename) throws Exception {
        Path path = Path.of(requiredProperty(property)).toRealPath();
        require(path.getFileName().toString().equals(filename) && Files.isRegularFile(path), "INVALID_EXPECTED_ARCHIVE");
        return path;
    }

    private static void requireArchive(Path actual, Path expected) throws Exception {
        require(Files.isRegularFile(actual) && actual.getFileName().toString().endsWith(".jar")
                && Files.isSameFile(actual.toRealPath(), expected), "LOADED_ARCHIVE_MISMATCH_OR_CLASSES_DIRECTORY");
    }

    private static JsonObject archiveIdentity(Path path) throws Exception {
        JsonObject identity = new JsonObject();
        identity.addProperty("file", path.getFileName().toString());
        identity.addProperty("sha256", digest(path));
        identity.addProperty("bytes", Files.size(path));
        return identity;
    }

    private static String digest(Path path) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (InputStream stream = Files.newInputStream(path)) {
            byte[] buffer = new byte[8192];
            int count;
            while ((count = stream.read(buffer)) != -1) digest.update(buffer, 0, count);
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    private static byte[] entryBytes(ZipFile archive, String entryName) throws Exception {
        ZipEntry entry = archive.getEntry(entryName);
        require(entry != null && !entry.isDirectory() && entry.getSize() >= 0 && entry.getSize() <= 1_048_576,
                "EXPECTED_ARCHIVE_ENTRY_MISSING_OR_TOO_LARGE");
        try (InputStream stream = archive.getInputStream(entry)) {
            byte[] bytes = stream.readNBytes(1_048_577);
            require(bytes.length <= 1_048_576, "ARCHIVE_ENTRY_TOO_LARGE");
            return bytes;
        }
    }

    /** Reads only the declared scalar fields under exact known TOML tables, failing on duplicates. */
    private static JsonObject inspectMetadata(String metadata) {
        Pattern header = Pattern.compile("^\\s*(\\[\\[?[^\\r\\n]+?\\]\\]?)\\s*(?:#.*)?$");
        Pattern scalar = Pattern.compile("^\\s*([A-Za-z][A-Za-z0-9_]*)\\s*=\\s*\"([^\"\\r\\n]*)\"\\s*(?:#.*)?$");
        Map<String, List<Map<String, String>>> tables = new LinkedHashMap<>();
        Map<String, String> current = new LinkedHashMap<>();
        tables.put("root", new ArrayList<>(List.of(current)));
        for (String line : metadata.lines().toList()) {
            Matcher table = header.matcher(line);
            if (table.matches()) {
                current = new LinkedHashMap<>();
                tables.computeIfAbsent(table.group(1), ignored -> new ArrayList<>()).add(current);
            } else {
                Matcher value = scalar.matcher(line);
                if (value.matches()) require(current.put(value.group(1), value.group(2)) == null, "DUPLICATE_METADATA_FIELD");
            }
        }
        Map<String, String> root = only(tables, "root");
        Map<String, String> mod = only(tables, "[[mods]]");
        Map<String, String> features = only(tables, "[features.nomnomuwu]");
        require("javafml".equals(root.get("modLoader")) && "[4,)".equals(root.get("loaderVersion")), "LOADER_METADATA_MISMATCH");
        require("nomnomuwu".equals(mod.get("modId")) && VERSION.equals(mod.get("version")), "PRODUCTION_METADATA_MISMATCH");
        require("[21,22)".equals(features.get("javaVersion")), "JAVA_FEATURE_METADATA_MISMATCH");
        List<Map<String, String>> dependencies = tables.getOrDefault("[[dependencies.nomnomuwu]]", List.of());
        require(dependencies.size() == 2, "UNEXPECTED_REQUIRED_DEPENDENCY_COUNT");
        Map<String, String> ranges = new LinkedHashMap<>();
        for (Map<String, String> dependency : dependencies) {
            require("required".equals(dependency.get("type")) && "BOTH".equals(dependency.get("side")), "DEPENDENCY_FLAGS_MISMATCH");
            require(ranges.put(dependency.get("modId"), dependency.get("versionRange")) == null, "DUPLICATE_MOD_DEPENDENCY");
        }
        require("[1.21.1]".equals(ranges.get("minecraft")) && "[21.1.249]".equals(ranges.get("neoforge")), "DECLARED_DEPENDENCY_RANGE_MISMATCH");
        JsonObject result = new JsonObject();
        result.addProperty("id", "nomnomuwu");
        result.addProperty("version", VERSION);
        result.addProperty("minecraft_range", ranges.get("minecraft"));
        result.addProperty("neoforge_range", ranges.get("neoforge"));
        result.addProperty("loader_range", root.get("loaderVersion"));
        result.addProperty("java_range", features.get("javaVersion"));
        return result;
    }

    private static Map<String, String> only(Map<String, List<Map<String, String>>> tables, String name) {
        List<Map<String, String>> matches = tables.getOrDefault(name, List.of());
        require(matches.size() == 1, "EXPECTED_METADATA_TABLE_MISSING_OR_DUPLICATE");
        return matches.getFirst();
    }

    private static String requiredProperty(String key) {
        String value = System.getProperty(key);
        require(value != null && !value.isBlank(), "REQUIRED_RUNTIME_PROPERTY_MISSING");
        return value;
    }

    private static String requiredEnvironment(String key) {
        String value = System.getenv(key);
        require(value != null && !value.isBlank(), "REQUIRED_RUNTIME_ENVIRONMENT_MISSING");
        return value;
    }

    private static void invalidateProof() {
        if (proofPath == null) return;
        try {
            Files.deleteIfExists(proofPath);
            Files.deleteIfExists(proofPath.resolveSibling("runtime-proof.json.tmp"));
        } catch (Exception ignored) { /* Runtime failure remains fatal; collector also checks process outcomes. */ }
    }

    private static void require(boolean condition, String code) {
        if (!condition) throw new ProbeFailure(code);
    }

    private record Origin(Path archive, String kind) {}
    private static final class ProbeFailure extends IllegalStateException {
        private ProbeFailure(String code) { super("NOMNOMUWU_RUNTIME_PROBE_FAILED " + code); }
    }
}
