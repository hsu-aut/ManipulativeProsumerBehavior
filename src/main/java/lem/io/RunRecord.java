package lem.io;

import lem.config.SimulationConfig;
import lem.data.Composition;
import lem.model.Season;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Profile ("profile") of a result: date, code state, command, switches, parameters, seeds, input data.
 * Written as run.json; fields keep their insertion order. Values: String, Number, Boolean, null, List, Map.
 */
public final class RunRecord {
    private final Map<String, Object> fields = new LinkedHashMap<>();

    /** Common head: date, commit, uncommitted changes, tool and exact command. */
    public static RunRecord start(LocalDate date, GitState git, String tool, String command) {
        return new RunRecord().put("date", date.toString()).put("commit", git.commit())
                .put("commit_source", git.source()).put("uncommitted_changes", git.dirty()).put("tool", tool).put("command", command);
    }

    public RunRecord put(String key, Object value) {
        fields.put(key, value);
        return this;
    }

    public Object get(String key) {
        return fields.get(key);
    }

    /** Input profiles with SHA-256 and size, plus the week of every season used. */
    public static Map<String, Object> inputs(Path dataDir, Collection<Season> seasons, Composition z)
            throws IOException {
        Map<String, Object> files = new LinkedHashMap<>();
        for (String name : List.of(SimulationConfig.BASELOAD_FILE, SimulationConfig.PV_FILE, SimulationConfig.HEAT_PUMP_FILE)) {
            Path file = dataDir.resolve(name);
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("sha256", sha256(file));
            entry.put("bytes", Files.size(file));
            files.put(name, entry);
        }
        Map<String, Object> weeks = new LinkedHashMap<>();
        for (Season season : seasons) weeks.put(season.name(), season.weekStart() + " to " + season.weekEnd());
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("data_dir", dataDir.toString());
        result.put("files", files);
        result.put("weeks", weeks);
        result.put("community", "CommunityFactory.community(" + z.name() + ") (" + z.total() + " participants)");
        return result;
    }

    public static String sha256(Path file) throws IOException {
        try (InputStream in = Files.newInputStream(file)) {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[1 << 16];
            for (int n = in.read(buffer); n > 0; n = in.read(buffer)) digest.update(buffer, 0, n);
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    public String toJson() {
        StringBuilder out = new StringBuilder();
        write(out, fields, "");
        return out.append('\n').toString();
    }

    private static void write(StringBuilder out, Object value, String indent) {
        if (value == null) {
            out.append("null");
        } else if (value instanceof String s) {
            out.append('"').append(escape(s)).append('"');
        } else if (value instanceof Number || value instanceof Boolean) {
            out.append(value);
        } else if (value instanceof Enum<?> e) {
            out.append('"').append(escape(e.name())).append('"');
        } else if (value instanceof Map<?, ?> map) {
            if (map.isEmpty()) { out.append("{}"); return; }
            out.append("{\n");
            List<Object> keys = new ArrayList<>(map.keySet());
            for (int i = 0; i < keys.size(); i++) {
                out.append(indent).append("  \"").append(escape(String.valueOf(keys.get(i)))).append("\": ");
                write(out, map.get(keys.get(i)), indent + "  ");
                out.append(i + 1 < keys.size() ? ",\n" : "\n");
            }
            out.append(indent).append('}');
        } else if (value instanceof Collection<?> list) {
            out.append('[');
            int i = 0;
            for (Object item : list) {
                if (i++ > 0) out.append(", ");
                write(out, item, indent);
            }
            out.append(']');
        } else {
            throw new IllegalArgumentException("Unsupported value in run.json: " + value.getClass());
        }
    }

    private static String escape(String s) {
        StringBuilder out = new StringBuilder();
        for (char c : s.toCharArray()) {
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                default -> {
                    if (c < 0x20) out.append(String.format("\\u%04x", (int) c));
                    else out.append(c);
                }
            }
        }
        return out.toString();
    }
}
