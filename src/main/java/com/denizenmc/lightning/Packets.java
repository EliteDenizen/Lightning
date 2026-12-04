package com.denizenmc.lightning;

import com.denizenmc.lightning.charge.Surface;
import com.denizenmc.lightning.listener.SurfaceListener;
import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.manager.server.ServerVersion;
import com.github.retrooper.packetevents.util.PEVersion;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Everything that touches PacketEvents lives here. Lightning only loads this class when the PacketEvents plugin
 * is installed, so a server without it can still start Lightning and use custom commands.
 */
final class Packets {

    // The PacketEvents version Lightning is built and tested against.
    static final String TESTED = "2.14.0";

    private final Lightning plugin;
    private SurfaceListener listener;
    private volatile boolean itemsSafe = true;

    private Packets(final Lightning plugin) {
        this.plugin = plugin;
    }

    // Returns null when the PacketEvents plugin is installed but did not start.
    static @Nullable Packets attach(@NotNull final Lightning plugin) {
        return PacketEvents.getAPI() == null ? null : new Packets(plugin);
    }

    void enable() {
        listener = new SurfaceListener(plugin);
        PacketEvents.getAPI().getEventManager().registerListener(listener);
        warnIfOutdated();
    }

    // Runs on every load and reload, so turning items on later still explains why they are skipped.
    void refresh() {
        itemsSafe = checkItems();
    }

    // PacketEvents is its own plugin and shuts itself down, so only Lightning's listener is removed.
    void disable() {
        if (listener != null) PacketEvents.getAPI().getEventManager().unregisterListener(listener);
    }

    boolean itemsSafe() {
        return itemsSafe;
    }

    // PacketEvents before 2.15.0 misreads goat horns on 26.3. Rewriting item packets read that way could corrupt
    // the items a player sees, so items are left alone until PacketEvents is updated.
    private boolean checkItems() {
        try {
            boolean newServer = PacketEvents.getAPI().getServerManager().getVersion().isNewerThanOrEquals(ServerVersion.V_26_3);
            boolean oldPackets = PacketEvents.getAPI().getVersion().isOlderThan(PEVersion.fromString("2.15.0"));
            if (newServer && oldPackets) {
                if (plugin.settings().reaches(Surface.ITEMS)) {
                    plugin.getLogger().warning("Item names and lore will not be styled on this Minecraft version until PacketEvents is updated to 2.15.0 or newer.");
                }
                return false;
            }
        } catch (Throwable ignored) {
            // Older PacketEvents builds don't know 26.3 and can't run on it anyway.
        }
        return true;
    }

    // An older PacketEvents plugin may not know newer packets, such as dialogs, or the newest Minecraft version.
    private void warnIfOutdated() {
        try {
            PEVersion installed = PacketEvents.getAPI().getVersion();
            plugin.getLogger().info("Using PacketEvents " + installed + ".");
            if (installed.isOlderThan(PEVersion.fromString(TESTED))) {
                plugin.getLogger().warning("PacketEvents " + installed + " is older than " + TESTED
                        + ", the version Lightning is tested with. Update it if newer Minecraft versions or dialogs do not work as expected.");
            }
        } catch (Throwable ignored) {
            // Very old PacketEvents builds don't report their version.
        }
    }
}
