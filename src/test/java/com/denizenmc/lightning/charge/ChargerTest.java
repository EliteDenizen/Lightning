package com.denizenmc.lightning.charge;

import com.denizenmc.lightning.Lightning;
import com.denizenmc.lightning.Settings;
import com.denizenmc.lightning.rewire.Rewires;
import com.denizenmc.lightning.spark.Sparks;
import com.denizenmc.lightning.tag.Faces;
import me.clip.placeholderapi.PlaceholderAPI;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.plugin.PluginManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.MockedStatic;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZoneOffset;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

class ChargerTest {

    @TempDir
    Path folder;

    private MockedStatic<Bukkit> bukkit;
    private MockedStatic<PlaceholderAPI> papi;
    private Lightning plugin;
    private Guard guard;
    private Charger charger;
    private Player bob;

    @BeforeEach
    void setUp() throws IOException {
        PluginManager plugins = mock(PluginManager.class);
        when(plugins.isPluginEnabled("PlaceholderAPI")).thenReturn(true);
        bukkit = mockStatic(Bukkit.class);
        bukkit.when(Bukkit::getPluginManager).thenReturn(plugins);
        papi = mockStatic(PlaceholderAPI.class);
        papi.when(() -> PlaceholderAPI.setPlaceholders((OfflinePlayer) any(), anyString()))
                .thenAnswer(call -> call.<String>getArgument(1).replace("%coins%", "250"));

        Settings settings = mock(Settings.class);
        when(settings.reaches(any())).thenReturn(true);
        when(settings.cacheSize()).thenReturn(4096);
        when(settings.guard()).thenReturn(true);
        when(settings.guardMemory()).thenReturn(600_000L);
        when(settings.plainItemNames()).thenReturn(true);
        when(settings.centerWidth()).thenReturn(154);
        when(settings.faceFallback()).thenReturn("");
        when(settings.zone()).thenReturn(ZoneOffset.UTC);
        when(settings.placeholderApi()).thenReturn(true);
        when(settings.placeholderTrust()).thenReturn(Placeholders.Trust.FORMATTING);

        plugin = mock(Lightning.class);
        doReturn(Logger.getAnonymousLogger()).when(plugin).getLogger();
        when(plugin.getDataFolder()).thenReturn(folder.toFile());
        when(plugin.settings()).thenReturn(settings);
        Sparks sparks = new Sparks(plugin);
        when(plugin.sparks()).thenReturn(sparks);
        Faces faces = new Faces(plugin);
        when(plugin.faces()).thenReturn(faces);
        guard = new Guard(plugin);
        when(plugin.guard()).thenReturn(guard);
        charger = new Charger(plugin);
        when(plugin.charger()).thenReturn(charger);
        rewires("{}");

        bob = mock(Player.class);
        when(bob.getName()).thenReturn("Bob");
        when(bob.displayName()).thenReturn(Component.text("Bobby"));
    }

    @AfterEach
    void tearDown() {
        papi.close();
        bukkit.close();
    }

    private void rewires(final String yaml) throws IOException {
        Files.createDirectories(folder.resolve("rewires"));
        Files.writeString(folder.resolve("rewires/test.yml"), yaml);
        Rewires rewires = new Rewires(plugin);
        rewires.load();
        when(plugin.rewires()).thenReturn(rewires);
        charger.rebuild();
    }

    private String charge(final String text, final Surface surface) {
        Charged charged = charger.charge(Component.text(text), null, surface);
        return charged == null ? null : MiniMessage.miniMessage().serialize(charged.component());
    }

    @Test
    void rewiresStayOnTheirSurface() throws IOException {
        rewires("""
                one: { text: Hello, surfaces: [titles], to: '<red>Title' }
                two: { text: Other, surfaces: [bossbars], to: '<blue>Bar' }
                """);
        assertEquals("<red>Title", charge("Hello", Surface.TITLES));
        assertNull(charge("Hello", Surface.BOSSBARS));
        assertNull(charge("Other", Surface.TITLES));
        assertEquals("<blue>Bar", charge("Other", Surface.BOSSBARS));
    }

    @Test
    void itemsLoseItalicsWhateverWasCachedFirst() {
        assertEquals("<red>Sword", charge("<red>Sword", Surface.ENTITIES));
        assertEquals("<!italic><red>Sword", charge("<red>Sword", Surface.ITEMS));
    }

    @Test
    void boltsRunInChatAfterTheSameTextElsewhere() {
        charge("<sound:entity.player.levelup>Hi", Surface.TITLES);
        Charged charged = charger.charge(Component.text("<sound:entity.player.levelup>Hi"), null, Surface.CHAT);
        assertEquals(1, charged.effects().size());
    }

    @Test
    void placeholderTypedAloneStaysText() {
        guard.remember(bob, "%coins%");
        assertTrue(charge("Bob: %coins%", Surface.CHAT).endsWith("%coins%"));
        assertTrue(charge("Bobby: %coins%", Surface.CHAT).endsWith("%coins%"));
        // Other messages using the same placeholder still work.
        assertEquals("Coins: 250", charge("Coins: %coins%", Surface.SCOREBOARDS));
    }

    @Test
    void textAfterSeveralArgumentsStaysText() {
        guard.rememberArguments(bob, "/mail send Al <red>hi there");
        assertEquals("From Bob: \\<red>hi there", charge("From Bob: <red>hi there", Surface.CHAT));
    }

    @Test
    void onePlayerCannotPushOutAnothersInput() {
        Player al = mock(Player.class);
        when(al.getName()).thenReturn("Al");
        when(al.displayName()).thenReturn(Component.text("Al"));
        guard.remember(al, "<red>hello all");
        for (int i = 0; i < 3000; i++) guard.remember(bob, "<red>spam number " + i);
        assertEquals("Al: \\<red>hello all", charge("Al: <red>hello all", Surface.CHAT));
    }
}
