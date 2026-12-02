package dev.anya.nomnomuwu.narration;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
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
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.ModList;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.internal.versions.neoforge.NeoForgeVersion;

/**
 * Hosted companion-only identity proof for a dedicated server and one real narration client.
 * A checkpoint attests the runtime identity; only the calling scenario harness can attest
 * its interactions. The evidence collector must require its independent scenario results
 * and the final complete checkpoint from both narration processes.
 */
public final class NarrationRuntimeProof {
    private static String productionSha;
    private static long productionBytes;
    private static final boolean CLOSE_FIX = Boolean.getBoolean("nomnomuwu.narrationCloseFix");
    private static final boolean WORLD_VIEW = Boolean.getBoolean("nomnomuwu.worldView");
    private static final boolean WORLD_PROBE = Boolean.getBoolean("nomnomuwu.worldViewProbe");
    private static final boolean BUILT_CANDIDATE = CLOSE_FIX || (WORLD_VIEW && !WORLD_PROBE);
    private static final String VERSION = WORLD_VIEW ? "0.1.0-beta.6" : CLOSE_FIX ? "0.1.0-beta.5" : "0.1.0-beta.4";
    private static final String PRODUCTION_FILE = "NomNomUwU-1.21.1-neoforge-" + VERSION + ".jar";
    private static final String FIXTURE_FILE = "NomNomUwU-narration-fixtures-0.1.0-beta.4.jar";
    private static final String FIXTURE_ID = "nomnomuwu_narration";
    private static final String REPOSITORY = "WeepingAngeIs/NomNomUwU";
    private static final String JAVA_RUNTIME = "21.0.13.1+2-LTS";
    private static final List<String> COMMON_CLASSES = List.of(
            "dev.anya.nomnomuwu.NomNomUwU",
            "dev.anya.nomnomuwu.FoodInteractions",
            "dev.anya.nomnomuwu.NomNetwork",
            "dev.anya.nomnomuwu.NomData",
            "dev.anya.nomnomuwu.NomProgress",
            "dev.anya.nomnomuwu.FoodCatalog");
    private static final List<String> CLIENT_CLASSES = List.of(
            "dev.anya.nomnomuwu.client.NomClient",
            "dev.anya.nomnomuwu.client.NomJournalScreen",
            "dev.anya.nomnomuwu.client.NomRecipeScreen",
            "dev.anya.nomnomuwu.client.NomSettingsScreen",
            "dev.anya.nomnomuwu.client.BookUi",
            "dev.anya.nomnomuwu.client.BookButton");
    private static final Set<String> CHECKPOINTS = new LinkedHashSet<>();
    private static JsonObject verified;
    private static String verifiedRole;
    private static Path proofPath;
    private static Path productionPath;
    private static Path fixturePath;
    private static String fixtureSha;
    private static long fixtureBytes;
    private static boolean failed;

    private NarrationRuntimeProof() {}

    /** Call after real scenario actions; names are allowlisted characters, never player data. */
    public static synchronized void checkpoint(String name) {
        try {
            require(!failed, "PROOF_PREVIOUSLY_FAILED");
            require(name != null && name.matches("[a-z][a-z0-9._:-]{0,100}"), "INVALID_CHECKPOINT_NAME");
            require(!CHECKPOINTS.contains("complete") || name.equals("complete"), "CHECKPOINT_AFTER_COMPLETION");
            String role = requiredProperty("nomnomuwu.narrationRole");
            require(Set.of("server", "client").contains(role), "INVALID_CONNECTED_ROLE");
            if (verified == null) {
                Path candidate = Path.of(requiredProperty("nomnomuwu.runtimeProof")).toAbsolutePath().normalize();
                require(candidate.getFileName().toString().equals("runtime-" + role + ".json"), "INVALID_PROOF_FILENAME");
                proofPath = candidate;
                Files.deleteIfExists(proofPath);
                verified = inspect(role);
                verifiedRole = role;
            }
            require(role.equals(verifiedRole), "CONNECTED_ROLE_CHANGED");
            require(Files.size(productionPath) == productionBytes && digest(productionPath).equals(productionSha),
                    "PRODUCTION_ARCHIVE_CHANGED_DURING_RUN");
            require(Files.size(fixturePath) == fixtureBytes && digest(fixturePath).equals(fixtureSha),
                    "FIXTURE_ARCHIVE_CHANGED_DURING_RUN");
            if (name.equals("complete")) require(!CHECKPOINTS.isEmpty(), "COMPLETION_WITHOUT_ENTRY");
            CHECKPOINTS.add(name);
            JsonObject output = verified.deepCopy();
            JsonArray checkpoints = new JsonArray();
            CHECKPOINTS.forEach(checkpoints::add);
            output.add("checkpoints", checkpoints);
            output.addProperty("complete", CHECKPOINTS.contains("complete"));
            Files.createDirectories(proofPath.getParent());
            Path temporary = proofPath.resolveSibling("runtime-" + role + ".json.tmp");
            Files.writeString(temporary, new GsonBuilder().setPrettyPrinting().create().toJson(output) + "\n", StandardCharsets.UTF_8);
            Files.move(temporary, proofPath, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (ProbeFailure failure) {
            failed = true;
            invalidateProof();
            throw failure;
        } catch (Exception | LinkageError failure) {
            failed = true;
            invalidateProof();
            // Do not leak filesystem paths, launcher arguments, accounts or network identities.
            throw new ProbeFailure("ORIGIN_OR_PROOF_IO_FAILED");
        }
    }

    private static JsonObject inspect(String role) throws Exception {
        require(Set.of("server", "client").contains(role), "INVALID_CONNECTED_ROLE");
        String side = role.equals("server") ? "server" : "client";
        require(FMLEnvironment.dist == (role.equals("server") ? Dist.DEDICATED_SERVER : Dist.CLIENT),
                "LAUNCH_DISTRIBUTION_ROLE_MISMATCH");
        String minecraft = SharedConstants.getCurrentVersion().getName();
        String neoforge = NeoForgeVersion.getVersion();
        String runtime = System.getProperty("java.runtime.version", "");
        require(minecraft.equals("1.21.1"), "MINECRAFT_VERSION_MISMATCH");
        require(neoforge.equals("21.1.249"), "NEOFORGE_VERSION_MISMATCH");
        require(Runtime.version().feature() == 21 && runtime.equals(JAVA_RUNTIME), "JAVA_RUNTIME_VERSION_MISMATCH");
        String vendor = System.getProperty("java.vendor", "");
        require(vendor.matches("[A-Za-z0-9 ._()+,-]{1,100}"), "INVALID_JAVA_VENDOR_METADATA");
        String harnessCommit = requiredEnvironment("GITHUB_SHA");
        String run = requiredEnvironment("GITHUB_RUN_ID");
        require(harnessCommit.matches("[0-9a-f]{40}") && run.matches("[0-9]{1,20}"), "INVALID_WORKFLOW_IDENTITY");
        require(REPOSITORY.equals(requiredEnvironment("GITHUB_REPOSITORY")), "UNEXPECTED_WORKFLOW_REPOSITORY");

        JsonObject expected = JsonParser.parseString(Files.readString(
                Path.of(requiredProperty("nomnomuwu.expectedIdentity")))).getAsJsonObject();
        require(expected.get("repository").getAsString().equals(REPOSITORY)
                && expected.get("commit").getAsString().equals(harnessCommit)
                && expected.get("run_id").getAsString().equals(run)
                && expected.get("rebuilt").getAsBoolean() == BUILT_CANDIDATE, "CANDIDATE_BUILD_PROVENANCE_MISMATCH");
        JsonObject expectedJar = expected.getAsJsonObject("production_jar");
        require(expectedJar.get("file").getAsString().equals(PRODUCTION_FILE)
                && expectedJar.get("version").getAsString().equals(VERSION), "CANDIDATE_ARCHIVE_NAME_MISMATCH");
        productionSha = expectedJar.get("sha256").getAsString();
        productionBytes = expectedJar.get("bytes").getAsLong();
        if (WORLD_PROBE) {
            require(productionSha.equals("de609a8b24938c486ce93e09aed165650acc8e58dc4d77b7df8de685f0379879")
                    && productionBytes == 131154
                    && expected.get("only_world_view_and_version_changed").getAsBoolean()
                    && expected.getAsJsonObject("production_source").get("commit").getAsString()
                        .equals("a204225a735dfd34856cd4ecf87abc679a27674a")
                    && expected.getAsJsonObject("production_source").get("run_id").getAsString().equals("46939868842"),
                    "EXACT_REUSED_BETA6_SOURCE_MISMATCH");
        } else if (BUILT_CANDIDATE) {
            require(productionSha.matches("[0-9a-f]{64}") && productionBytes > 0 && productionBytes < 2_000_000
                    && expected.get(WORLD_VIEW ? "only_world_view_and_version_changed" : "only_book_close_and_version_changed").getAsBoolean()
                    && expected.getAsJsonObject("production_source").get("commit").getAsString().equals(harnessCommit)
                    && expected.getAsJsonObject("production_source").get("run_id").getAsString().equals(run),
                    "CLOSE_FIX_BUILD_AUDIT_INVALID");
        } else require(productionSha.equals("a74cb2f9e732e62ba6842b7b157c1f8de0bad2832b495012dee500a75bb2eca3")
                && productionBytes == 131039, "CANDIDATE_FINGERPRINT_INVALID");

        productionPath = expectedArchive("nomnomuwu.expectedJar", PRODUCTION_FILE);
        fixturePath = expectedArchive("nomnomuwu.expectedFixtureJar", FIXTURE_FILE);
        require(!Files.isSameFile(productionPath, fixturePath), "PRODUCTION_AND_FIXTURE_MUST_DIFFER");
        require(Files.size(productionPath) == productionBytes && digest(productionPath).equals(productionSha),
                "EXACT_CANDIDATE_PRODUCTION_JAR_MISMATCH");
        fixtureSha = digest(fixturePath);
        fixtureBytes = Files.size(fixturePath);
        require(fixtureBytes > 0 && fixtureBytes <= 5_000_000, "INVALID_FIXTURE_SIZE");

        var productionContainer = ModList.get().getModContainerById("nomnomuwu")
                .orElseThrow(() -> new ProbeFailure("PRODUCTION_MOD_MISSING"));
        require(productionContainer.getModInfo().getVersion().toString().equals(VERSION), "LOADED_MOD_VERSION_MISMATCH");
        requireArchive(ModList.get().getModFileById("nomnomuwu").getFile().getFilePath(), productionPath);
        var fixtureContainer = ModList.get().getModContainerById(FIXTURE_ID)
                .orElseThrow(() -> new ProbeFailure("FIXTURE_MOD_MISSING"));
        require(fixtureContainer.getModInfo().getVersion().toString().equals("0.1.0-beta.4"), "LOADED_FIXTURE_VERSION_MISMATCH");
        requireArchive(ModList.get().getModFileById(FIXTURE_ID).getFile().getFilePath(), fixturePath);

        JsonObject mod;
        try (ZipFile archive = new ZipFile(productionPath.toFile())) {
            require(archive.stream().noneMatch(entry -> entry.getName().contains("/gametest/")
                    || entry.getName().contains("/connected/") || entry.getName().contains("/narration/") || entry.getName().contains("nomnomuwu_test")
                    || entry.getName().contains(FIXTURE_ID) || entry.getName().endsWith(".jar")),
                    "FIXTURE_OR_NESTED_JAR_IN_PRODUCTION");
            String metadata = new String(entryBytes(archive, "META-INF/neoforge.mods.toml"), StandardCharsets.UTF_8);
            mod = inspectMetadata(metadata);
        }
        JsonArray origins = new JsonArray();
        for (String name : COMMON_CLASSES) origins.add(inspectClass(name, productionPath));
        if (side.equals("client")) for (String name : CLIENT_CLASSES) origins.add(inspectClass(name, productionPath));
        origins.add(inspectClass("dev.anya.nomnomuwu.narration.NarrationRuntimeProof", fixturePath));

        JsonObject java = new JsonObject();
        java.addProperty("feature", Runtime.version().feature());
        java.addProperty("runtime_version", runtime);
        java.addProperty("vendor", vendor);
        JsonObject origin = new JsonObject();
        origin.addProperty("kind", "packaged-jar");
        origin.addProperty("mod_file_matches_expected", true);
        origin.add("code_sources", origins);
        JsonObject productionSource = new JsonObject();
        productionSource.addProperty("repository", REPOSITORY);
        productionSource.addProperty("commit", WORLD_PROBE ? "a204225a735dfd34856cd4ecf87abc679a27674a"
                : BUILT_CANDIDATE ? harnessCommit : "1580f7e2c94e42e3b39373f05bcdbb8ae94f117d");
        productionSource.addProperty("run_id", WORLD_PROBE ? "46939868842" : BUILT_CANDIDATE ? run : "46835293160");
        productionSource.addProperty("reused_without_rebuild", !BUILT_CANDIDATE);
        JsonObject harnessSource = new JsonObject();
        harnessSource.addProperty("repository", REPOSITORY);
        harnessSource.addProperty("commit", harnessCommit);
        harnessSource.addProperty("run_id", run);
        JsonObject result = new JsonObject();
        result.addProperty("schema", 1);
        result.addProperty("status", "runtime-identity-verified");
        result.addProperty("role", role);
        result.addProperty("side", side);
        result.addProperty("launch_distribution", FMLEnvironment.dist.name());
        result.add("production_source", productionSource);
        result.add("harness_source", harnessSource);
        result.addProperty("minecraft", minecraft);
        result.addProperty("neoforge", neoforge);
        result.add("java", java);
        result.add("production_jar", archiveIdentity(productionPath));
        result.add("fixture_jar", archiveIdentity(fixturePath));
        result.add("mod", mod);
        result.add("origin", origin);
        result.addProperty("installed_emi", ModList.get().isLoaded("emi"));
        return result;
    }

    private static JsonObject inspectClass(String name, Path expected) throws Exception {
        Class<?> type = Class.forName(name, false, NarrationRuntimeProof.class.getClassLoader());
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
        require(resourceBytes.length >= 8 && resourceBytes[0] == (byte) 0xca
                && resourceBytes[1] == (byte) 0xfe && resourceBytes[2] == (byte) 0xba
                && resourceBytes[3] == (byte) 0xbe && resourceBytes[6] == 0
                && (resourceBytes[7] & 0xff) == 65, "EXPECTED_JAVA_21_CLASS_BYTES_MISSING");
        try (ZipFile archive = new ZipFile(expected.toFile())) {
            require(Arrays.equals(resourceBytes, entryBytes(archive, entry)), "CLASS_RESOURCE_DIFFERS_FROM_JAR");
        }
        JsonObject result = new JsonObject();
        result.addProperty("class", name);
        result.addProperty("archive", expected.getFileName().toString());
        result.addProperty("source_kind", code.kind());
        result.addProperty("matches_expected", true);
        result.addProperty("resource_bytes_match_archive", true);
        result.addProperty("class_major_version", 65);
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
            Files.deleteIfExists(proofPath.resolveSibling(proofPath.getFileName().toString() + ".tmp"));
        } catch (Exception ignored) { /* Runtime failure remains fatal; collector also checks process outcomes. */ }
    }

    private static void require(boolean condition, String code) {
        if (!condition) throw new ProbeFailure(code);
    }

    private record Origin(Path archive, String kind) {}
    private static final class ProbeFailure extends IllegalStateException {
        private ProbeFailure(String code) { super("NOMNOMUWU_NARRATION_RUNTIME_PROOF_FAILED " + code); }
    }
}
