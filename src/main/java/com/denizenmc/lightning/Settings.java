package com.denizenmc.lightning;

import com.denizenmc.lightning.charge.Placeholders;
import com.denizenmc.lightning.charge.Surface;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.jetbrains.annotations.NotNull;

import java.time.DateTimeException;
import java.time.ZoneId;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public final class Settings {

    private final Lightning plugin;
    // Network threads read these during a reload, so each is replaced in one step rather than cleared and refilled.
    private volatile Set<Surface> surfaces = Set.of();
    private volatile Map<String, String> messages = Map.of();
    private volatile boolean markerOnly;
    private volatile boolean placeholderApi;
    private volatile Placeholders.Trust placeholderTrust = Placeholders.Trust.FORMATTING;
    private volatile boolean guard;
    private volatile long guardMemory;
    private volatile boolean plainItemNames;
    private volatile String faceFallback;
    private volatile int cacheSize;
    private volatile int centerWidth;
    private volatile boolean faceShadow;
    private volatile long pulse;
    private volatile ZoneId zone;
    private volatile boolean debug;

    Settings(@NotNull final Lightning plugin) {
        this.plugin = plugin;
    }

    void load() {
        plugin.reloadConfig();
        FileConfiguration config = plugin.getConfig();

        markerOnly = config.getString("detect", "smart").equalsIgnoreCase("marker");
        placeholderApi = config.getBoolean("placeholders", true);
        placeholderTrust = Placeholders.Trust.of(config.getString("placeholder-tags", "formatting"));
        long memory = Durations.millis(config.getString("guard"), 600_000L);
        guardMemory = memory;
        guard = memory > 0;
        plainItemNames = !config.getBoolean("items.italics", false);
        faceFallback = config.getString("faces.fallback", "");
        faceShadow = config.getBoolean("faces.shadow", false);
        cacheSize = Math.max(0, config.getInt("cache", 4096));
        debug = config.getBoolean("debug", false);
        centerWidth = Math.max(1, config.getInt("center", 154));
        pulse = Durations.millis(config.getString("pulse"), 1000L);

        String zoneName = config.getString("timezone", "server");
        try {
            zone = zoneName.equalsIgnoreCase("server") ? ZoneId.systemDefault() : ZoneId.of(zoneName);
        } catch (DateTimeException e) {
            zone = ZoneId.systemDefault();
            plugin.getLogger().warning("The time zone '" + zoneName + "' is unknown, so the system default is used instead.");
        }

        Set<Surface> reached = EnumSet.noneOf(Surface.class);
        for (Surface surface : Surface.values()) {
            // Surfaces added after a server set up its config stay off until enabled, so updating changes nothing.
            boolean fallback = surface != Surface.NAMES;
            if (config.getBoolean("surfaces." + surface.key(), fallback)) reached.add(surface);
        }
        surfaces = reached;

        Map<String, String> written = new HashMap<>();
        ConfigurationSection section = config.getConfigurationSection("messages");
        if (section != null) {
            for (String key : section.getKeys(false)) written.put(key, section.getString(key, ""));
        }
        messages = written;
    }

    public boolean markerOnly() {
        return markerOnly;
    }

    public boolean reaches(@NotNull final Surface surface) {
        return surfaces.contains(surface);
    }

    public boolean placeholderApi() {
        return placeholderApi;
    }

    public @NotNull Placeholders.Trust placeholderTrust() {
        return placeholderTrust;
    }

    public boolean guard() {
        return guard;
    }

    public long guardMemory() {
        return guardMemory;
    }

    public boolean plainItemNames() {
        return plainItemNames;
    }

    public @NotNull String faceFallback() {
        return faceFallback;
    }

    public int cacheSize() {
        return cacheSize;
    }

    public long pulse() {
        return pulse;
    }

    public boolean faceShadow() {
        return faceShadow;
    }

    public int centerWidth() {
        return centerWidth;
    }

    public @NotNull ZoneId zone() {
        return zone;
    }

    // Toggles debug logging until the next configuration reload.
    public boolean toggleDebug() {
        debug = !debug;
        return debug;
    }

    public boolean debug() {
        return debug;
    }

    public @NotNull String message(@NotNull final String key) {
        String wanted = key.toLowerCase(Locale.ROOT);
        String written = messages.get(wanted);
        if (written != null) return written;
        // Messages added in an update are missing from older configs, so the bundled default is used instead.
        // getString with a fallback skips the bundled defaults, so ask without one.
        String bundled = plugin.getConfig().getString("messages." + wanted);
        return bundled == null ? key : bundled;
    }
}