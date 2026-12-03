package dev.anya.nomnomuwu.connected;

import java.nio.file.Path;
import java.util.Set;

/** Isolates fixture coordination/proofs while both launches use the same disposable world. */
public final class RestartScope {
    public static final boolean ENABLED = Boolean.getBoolean("nomnomuwu.restartBeta6");
    public static final String PHASE = phase();
    private RestartScope() {}
    private static String phase() {
        if (!ENABLED) return "";
        String value = System.getenv("NOM_RESTART_PHASE");
        if (!Set.of("seed", "restored").contains(value == null ? "" : value))
            throw new IllegalStateException("Restart fixture requires an explicit seed/restored phase");
        return value;
    }
    public static Path sharedRoot() {
        Path root = Path.of(System.getProperty("nomnomuwu.connectedRoot", "."));
        return ENABLED ? root.resolve(PHASE) : root;
    }
    public static Path proofPath(Path base) {
        return ENABLED ? base.getParent().resolve(PHASE).resolve(base.getFileName()) : base;
    }
}
