package dev.pvpanalysis.core.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import dev.pvpanalysis.Constants;
import dev.pvpanalysis.core.rating.PvpTier;
import dev.pvpanalysis.core.storage.FileUtil;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Owns the live config: consumers must call {@link #get()} each time and never cache the result. */
public final class ConfigManager {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    /**
     * Written to the file next to the settings but not one itself. The file holds every key, so a changed default
     * only reaches existing servers through {@link #migrate}.
     */
    private static final String VERSION_KEY = "configVersion";
    private static final int VERSION = 2;

    private final Path file;
    private volatile PvpConfig config = new PvpConfig();

    public ConfigManager(Path file) {
        this.file = file;
    }

    public PvpConfig get() {
        return config;
    }

    /** Loads the file, adding new default keys. A broken file is kept as *.broken and replaced by defaults. */
    public void load() {
        if (Files.exists(file)) {
            try {
                JsonObject json = GSON.fromJson(Files.readString(file), JsonObject.class);
                if (json != null) migrate(json);
                PvpConfig loaded = GSON.fromJson(json, PvpConfig.class);
                String error = loaded == null ? "empty file" : loaded.validate();
                if (error != null) throw new IllegalArgumentException(error);
                config = loaded;
            } catch (IOException | RuntimeException e) {
                Constants.LOG.error("Invalid config {}, using defaults: {}", file, e.getMessage());
                config = new PvpConfig();
                try {
                    Files.move(file, file.resolveSibling(file.getFileName() + ".broken"),
                            StandardCopyOption.REPLACE_EXISTING);
                } catch (IOException moveError) {
                    Constants.LOG.error("Cannot back up broken config, leaving it untouched", moveError);
                    return;
                }
            }
        }
        try {
            save();
        } catch (IOException e) {
            Constants.LOG.error("Cannot write config {}", file, e);
        }
    }

    private void save() throws IOException {
        JsonObject json = new JsonObject();
        json.addProperty(VERSION_KEY, VERSION);
        GSON.toJsonTree(config).getAsJsonObject().asMap().forEach(json::add);
        FileUtil.writeAtomically(file, GSON.toJson(json));
    }

    /** The 12-tier scale of versions below 2, LT6 to HT1: LT and HT of every number. */
    private static final Map<String, Double> OLD_TIER_THRESHOLDS = oldTierThresholds();

    /** Moves values that still equal an old default to the new one; anything an admin chose stays. */
    private static void migrate(JsonObject json) {
        int version = json.has(VERSION_KEY) ? json.get(VERSION_KEY).getAsInt() : 0;
        if (version < 1) {
            PvpConfig defaults = new PvpConfig();
            replaceDefault(json, "efficiencyCostReference", 150, defaults.efficiencyCostReference);
            replaceDefault(json, "armorWearPointValue", 0.2, defaults.armorWearPointValue);
            if (json.get("techniques") instanceof JsonObject techniques) {
                replaceDefault(techniques, "shieldParryMaxTicks", 8, defaults.techniques.shieldParryMaxTicks);
            }
        }
        if (version < 2) addMiddleTiers(json);
    }

    /**
     * Turns a 12-tier scale into the 18-tier one. An untouched scale becomes the new default. A custom one keeps all
     * its values, and every MT goes halfway between its LT and HT: replacing values one by one would mix two scales,
     * which need not increase. Anything else is left for {@link PvpConfig#validate}.
     */
    private static void addMiddleTiers(JsonObject json) {
        if (!(json.get("tierThresholds") instanceof JsonObject old)
                || !old.keySet().equals(OLD_TIER_THRESHOLDS.keySet())
                || !old.asMap().values().stream()
                .allMatch(v -> v instanceof JsonPrimitive p && p.isNumber())) {
            return;
        }
        boolean untouched = OLD_TIER_THRESHOLDS.entrySet().stream()
                .allMatch(e -> old.get(e.getKey()).getAsDouble() == e.getValue());
        if (untouched) {
            json.add("tierThresholds", GSON.toJsonTree(new PvpConfig().tierThresholds));
            return;
        }
        // Built in ladder order, which is the order the file and /pvp config list them in
        JsonObject updated = new JsonObject();
        for (PvpTier tier : PvpTier.ranked()) {
            String name = tier.name();
            if (name.startsWith("MT")) {
                String number = name.substring(2);
                double middle = (old.get("LT" + number).getAsDouble() + old.get("HT" + number).getAsDouble()) / 2;
                updated.addProperty(name, middle);
            } else {
                updated.add(name, old.get(name));
            }
        }
        json.add("tierThresholds", updated);
    }

    private static Map<String, Double> oldTierThresholds() {
        String[] names = {"LT6", "HT6", "LT5", "HT5", "LT4", "HT4", "LT3", "HT3", "LT2", "HT2", "LT1", "HT1"};
        double[] values = {0, 150, 250, 350, 450, 540, 630, 710, 785, 850, 905, 950};
        Map<String, Double> t = new LinkedHashMap<>();
        for (int i = 0; i < names.length; i++) t.put(names[i], values[i]);
        return t;
    }

    private static void replaceDefault(JsonObject parent, String key, double old, Number updated) {
        if (parent.get(key) instanceof JsonPrimitive value && value.isNumber() && value.getAsDouble() == old) {
            parent.addProperty(key, updated);
        }
    }

    /** Gson silently drops the fraction of "2.5" when the field is an int. */
    private static boolean isTruncated(JsonElement wanted, PvpConfig updated, String section, String name) {
        if (!wanted.getAsJsonPrimitive().isNumber()) return false;
        JsonObject parent = GSON.toJsonTree(updated).getAsJsonObject();
        if (section != null) parent = parent.getAsJsonObject(section);
        return parent.get(name).getAsDouble() != wanted.getAsDouble();
    }

    /** All settable keys in dotted form. */
    public List<String> keys() {
        List<String> keys = new ArrayList<>();
        collect("", GSON.toJsonTree(config).getAsJsonObject(), keys);
        return keys;
    }

    private static void collect(String prefix, JsonObject object, List<String> out) {
        for (Map.Entry<String, JsonElement> e : object.entrySet()) {
            if (e.getValue().isJsonObject()) collect(prefix + e.getKey() + ".", e.getValue().getAsJsonObject(), out);
            else out.add(prefix + e.getKey());
        }
    }

    /** Current value for display (webhook token masked, lists comma-separated), or null for an unknown key. */
    public String display(String key) {
        int dot = key.indexOf('.');
        JsonObject parent = GSON.toJsonTree(config).getAsJsonObject();
        if (dot > 0) {
            JsonElement section = parent.get(key.substring(0, dot));
            if (section == null || !section.isJsonObject()) return null;
            parent = section.getAsJsonObject();
        }
        JsonElement value = parent.get(key.substring(dot + 1));
        if (value != null && value.isJsonArray()) {
            List<String> items = new ArrayList<>();
            value.getAsJsonArray().forEach(e -> items.add(e.getAsString()));
            return items.isEmpty() ? "[]" : String.join(",", items);
        }
        if (value == null || !value.isJsonPrimitive()) return null;
        if (key.equals("webhook.token")) return value.getAsString().isEmpty() ? "(empty)" : "********";
        if (key.equals("webhook.url")) return maskUrl(value.getAsString());
        return value.getAsString();
    }

    /**
     * A webhook URL with only the scheme and host left, for chat and logs: a Discord-style webhook carries its secret
     * in the path ({@code https://discord.com/api/webhooks/<id>/<token>}), others in the query.
     */
    public static String maskUrl(String url) {
        if (url == null || url.isBlank()) return "(empty)";
        try {
            URI uri = new URI(url.trim());
            if (uri.getScheme() == null || uri.getHost() == null) return "***";
            String origin = uri.getScheme() + "://" + uri.getHost() + (uri.getPort() >= 0 ? ":" + uri.getPort() : "");
            boolean secretPart = (uri.getRawPath() != null && !uri.getRawPath().isEmpty() && !uri.getRawPath().equals("/"))
                    || uri.getRawQuery() != null || uri.getRawFragment() != null || uri.getRawUserInfo() != null;
            return secretPart ? origin + "/***" : origin;
        } catch (URISyntaxException e) {
            return "***";
        }
    }

    /**
     * Changes one value, applies it immediately and persists it.
     *
     * @return an error message, or null on success
     */
    public synchronized String set(String key, String raw) {
        JsonObject root = GSON.toJsonTree(config).getAsJsonObject();
        JsonObject parent = root;
        String name = key;
        boolean itemValue = false;
        int dot = key.indexOf('.');
        if (dot > 0) {
            String section = key.substring(0, dot);
            if (!root.has(section) || !root.get(section).isJsonObject()) return "unknown key: " + key;
            parent = root.getAsJsonObject(section);
            name = key.substring(dot + 1);
            itemValue = section.equals("itemValues") && name.matches("[a-z0-9_.-]+:[a-z0-9_./-]+");
        }
        JsonElement old = parent.get(name);
        if (old == null && !itemValue) return "unknown key: " + key;
        if (old != null && !old.isJsonPrimitive() && !old.isJsonArray()) return "not a single value: " + key;

        String value = raw.trim();
        try {
            if (old != null && old.isJsonArray()) {
                // A comma-separated list; "[]" empties it
                JsonArray list = new JsonArray();
                if (!value.equals("[]")) {
                    for (String part : value.split(",")) {
                        if (!part.isBlank()) list.add(part.trim());
                    }
                }
                parent.add(name, list);
            } else if (old != null && old.getAsJsonPrimitive().isBoolean()) {
                if (!value.equals("true") && !value.equals("false")) return key + ": true|false";
                parent.addProperty(name, Boolean.parseBoolean(value));
            } else if (old != null && old.getAsJsonPrimitive().isString()) {
                parent.addProperty(name, value);
            } else {
                parent.add(name, new JsonPrimitive(new java.math.BigDecimal(value)));
            }
            PvpConfig updated = GSON.fromJson(root, PvpConfig.class);
            String error = updated.validate();
            if (error != null) return error;
            String section = dot > 0 ? key.substring(0, dot) : null;
            if (parent.get(name).isJsonPrimitive() && isTruncated(parent.get(name), updated, section, name)) {
                return key + ": whole number expected";
            }
            config = updated;
        } catch (RuntimeException e) {
            return "invalid value for " + key + ": " + value;
        }
        try {
            save();
        } catch (IOException e) {
            Constants.LOG.error("Config changed in memory but could not be saved", e);
            return "applied, but saving the file failed: " + e.getMessage();
        }
        return null;
    }
}
