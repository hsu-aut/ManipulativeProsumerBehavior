package lem.io;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.TimeUnit;

/**
 * Code state a result was computed from: commit, whether anything that enters the computation had uncommitted
 * changes, and where the information came from ("git", "package" = stamp inside the jar, "none").
 * Results meant for publication should come from a committed state.
 */
public record GitState(String commit, boolean dirty, String source) {
    /** Paths that enter a computation; changes elsewhere (notes, documents) do not make a result preliminary. */
    public static final List<String> CODE_PATHS = List.of("src", "data", "test.ps1",
            "run.ps1", "pom.xml");

    private static final String STAMP_RESOURCE = "/lem/code_state.properties";

    /** Stamp first (package jar), git only if there is no stamp. */
    public static GitState current() {
        Properties stamp = loadStamp();
        if (stamp != null) return resolve(null, null, stamp);
        String commit = git("rev-parse", "HEAD");
        String changes = null;
        if (commit != null) {
            List<String> status = new ArrayList<>(List.of("status", "--porcelain", "--untracked-files=all", "--"));
            status.addAll(CODE_PATHS);
            changes = git(status.toArray(String[]::new));
        }
        return resolve(commit, changes, null);
    }

    /**
     * Pure resolution. Order: valid stamp, invalid stamp (no fallback to git, warning on stderr), git, nothing.
     */
    static GitState resolve(String gitCommit, String gitChanges, Properties stamp) {
        if (stamp != null) {
            String commit = stamp.getProperty("commit");
            String dirty = stamp.getProperty("uncommitted_changes");
            if (commit == null || !commit.matches("[0-9a-f]{40}")) return invalid("commit invalid: " + commit);
            if (!"true".equals(dirty) && !"false".equals(dirty)) {
                return invalid("uncommitted_changes invalid: " + dirty);
            }
            return new GitState(commit, Boolean.parseBoolean(dirty), "package");
        }
        if (gitCommit != null) return new GitState(gitCommit, gitChanges == null || !gitChanges.isEmpty(), "git");
        return new GitState("unknown", true, "none");
    }

    private static GitState invalid(String reason) {
        System.err.println("WARNING: code_state.properties invalid: " + reason);
        return new GitState("unknown", true, "none");
    }

    /** The stamp inside the jar, or null if there is none. An unreadable stamp yields a marker that resolve rejects. */
    static Properties loadStamp() {
        try (InputStream in = GitState.class.getResourceAsStream(STAMP_RESOURCE)) {
            if (in == null) return null;
            Properties properties = new Properties();
            properties.load(in);
            return properties;
        } catch (IOException | IllegalArgumentException ex) {
            return new Properties(); // empty: resolve reports it as invalid
        }
    }

    /** Output of a git command, or null if git is not available or fails. */
    private static String git(String... command) {
        try {
            List<String> full = new ArrayList<>(List.of("git"));
            full.addAll(List.of(command));
            Process process = new ProcessBuilder(full).redirectErrorStream(true).start();
            String out = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
            if (!process.waitFor(10, TimeUnit.SECONDS) || process.exitValue() != 0) return null;
            return out;
        } catch (Exception ex) {
            return null;
        }
    }
}
