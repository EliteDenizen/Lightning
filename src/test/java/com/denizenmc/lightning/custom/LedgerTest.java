package com.denizenmc.lightning.custom;

import com.denizenmc.lightning.Lightning;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class LedgerTest {

    private static final UUID PLAYER = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final Spec SUBCOMMAND = once("kit.daily");
    private static final Spec COMMAND = once("kit-daily");

    @TempDir
    Path folder;
    private Lightning plugin;

    @BeforeEach
    void setUp() {
        plugin = mock(Lightning.class);
        when(plugin.getDataFolder()).thenReturn(folder.toFile());
        doReturn(Logger.getAnonymousLogger()).when(plugin).getLogger();
    }

    private static Spec once(final String path) {
        return new Spec(path, path, List.of(), "", null, Spec.Sender.ANY, 0, new Spec.Limit(1, 0), null, Map.of(), List.of(), List.of(), Map.of());
    }

    private Ledger open(final Spec... specs) {
        Ledger ledger = new Ledger(plugin);
        reload(ledger, specs);
        return ledger;
    }

    private static void reload(final Ledger ledger, final Spec... specs) {
        ledger.refresh();
        Map<String, Long> windows = new java.util.HashMap<>();
        for (Spec spec : specs) windows.put(Ledger.path(spec), 0L);
        ledger.retain(windows);
    }

    private void oldFile() throws IOException {
        Files.createDirectories(folder.resolve("data"));
        Files.writeString(folder.resolve("data/uses.yml"), PLAYER + ":\n  kit-daily:\n  - 1000\n");
    }

    @Test
    void similarNamesDoNotShareUses() {
        Ledger ledger = open(SUBCOMMAND, COMMAND);
        ledger.record(PLAYER, COMMAND);
        reload(ledger, SUBCOMMAND, COMMAND);
        assertTrue(ledger.limitReached(PLAYER, COMMAND));
        assertFalse(ledger.limitReached(PLAYER, SUBCOMMAND));
        ledger.save();
        Ledger restarted = open(SUBCOMMAND, COMMAND);
        assertTrue(restarted.limitReached(PLAYER, COMMAND));
        assertFalse(restarted.limitReached(PLAYER, SUBCOMMAND));
    }

    @Test
    void oldUsesMoveToTheSubcommand() throws IOException {
        oldFile();
        open(SUBCOMMAND).save();
        assertTrue(open(SUBCOMMAND).limitReached(PLAYER, SUBCOMMAND));
    }

    @Test
    void oldSharedUsesCountForBoth() throws IOException {
        oldFile();
        Ledger ledger = open(SUBCOMMAND, COMMAND);
        assertTrue(ledger.limitReached(PLAYER, SUBCOMMAND));
        assertTrue(ledger.limitReached(PLAYER, COMMAND));
    }

    @Test
    void failedSaveKeepsUsesOnReload() throws IOException {
        // A file where the data folder should be makes every save fail.
        Files.writeString(folder.resolve("data"), "");
        Ledger ledger = open(COMMAND);
        ledger.record(PLAYER, COMMAND);
        reload(ledger, COMMAND);
        assertTrue(ledger.limitReached(PLAYER, COMMAND));
    }
}
