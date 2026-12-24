package com.denizenmc.lightning.charge;

import com.denizenmc.lightning.Lightning;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Deque;
import java.util.Iterator;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

// Remembers potentially unsafe player input so it can be kept as literal text when processed later.
public final class Guard {

    private static final int LIMIT = 2048;
    private static final int MAX_INPUT = 1024;
    // Keeps one player from pushing out what everyone else typed.
    private static final int PLAYER_LIMIT = 256;
    private static final int MAX_ARGUMENTS = 5;
    private static final MiniMessage MINI = MiniMessage.miniMessage();
    private static final Pattern TAGS = Pattern.compile("<[^<>]*>");
    private static final Pattern TAG = Pattern.compile("<([a-zA-Z_][a-zA-Z0-9_-]*):[^<>]*>");
    private static final Pattern PLACEHOLDERS = Pattern.compile("%[^%\\s]+%");

    // Tags that do more than change how text looks. A player who can sneak one of these into a message
    // could make other players run commands, show fake hover text, or trigger effects for everyone, so
    // they are remembered even when the rest of the input is too short to be remembered on its own.
    // Only written with arguments: a bare tag such as <face> is too common in real messages to block.
    private static final Set<String> RISKY = Set.of(
            "click", "insert", "insertion", "hover", "nbt", "data", "selector", "sel", "score",
            "actionbar", "title", "sound");

    private final Lightning plugin;
    private final Deque<Memory> memories = new ConcurrentLinkedDeque<>();

    public Guard(@NotNull final Lightning plugin) {
        this.plugin = plugin;
    }

    /**
     * Remembers what follows the command name. Commands put free text after a different number of arguments,
     * such as "/msg Bob hi" and "/mail send Bob hi", so the text is remembered from each of the first few.
     */
    public void rememberArguments(@NotNull final Player player, @NotNull final String command) {
        int space = command.indexOf(' ');
        for (int i = 0; i < MAX_ARGUMENTS && space >= 0; i++) {
            remember(player, command.substring(space + 1));
            space = command.indexOf(' ', space + 1);
        }
    }

    public void remember(@NotNull final Player player, @Nullable final String input) {
        if (input == null || (input.indexOf('<') < 0 && input.indexOf('%') < 0)) return;
        remember(input, player.getName(), PlainTextComponentSerializer.plainText().serialize(player.displayName()));
    }

    void remember(@Nullable final String input, @NotNull final String author, @NotNull final String nickname) {
        if (input == null || input.isEmpty() || !plugin.settings().guard()) return;
        if (input.indexOf('<') < 0 && input.indexOf('%') < 0) return;
        String text = input.length() > MAX_INPUT ? input.substring(0, MAX_INPUT) : input;

        // Text with no complete tag or placeholder cannot form one on its own. Remembering it anyway would let a
        // player escape markup they don't control: typing "<click:open_url:" would break every link on the server.
        if (!TAGS.matcher(text).find() && !PLACEHOLDERS.matcher(text).find()) return;

        long expires = System.currentTimeMillis() + plugin.settings().guardMemory();
        prune(System.currentTimeMillis());
        if (visible(text) >= 3) store(text, expires, author, Set.of());
        // A placeholder on its own also appears in other plugins' messages. Blocking it everywhere would let a player
        // break those, so it's only kept as text in messages that also show the name of whoever typed it.
        else if (PLACEHOLDERS.matcher(text).find()) store(text.strip(), expires, author, names(author, nickname));

        // Remember risky tags on their own as well. Plugins often reformat what a player typed, for example by
        // trimming it or adding their own text around it, so the full input may never appear unchanged.
        Matcher matcher = TAG.matcher(text);
        while (matcher.find()) {
            if (RISKY.contains(matcher.group(1).toLowerCase(Locale.ROOT))) store(matcher.group(), expires, author, Set.of());
        }
    }

    private static Set<String> names(final String author, final String nickname) {
        return nickname.isBlank() || nickname.equals(author) ? Set.of(author) : Set.of(author, nickname);
    }

    private void store(final String input, final long expires, final String author, final Set<String> near) {
        // Messages are matched against the text Lightning reads, so use the same escaping the serializer applies.
        String escaped = MINI.serialize(Component.text(input));
        String readable = Sense.unescape(escaped);
        boolean placeholders = input.indexOf('%') >= 0;
        if (readable.equals(escaped) && !placeholders) return;
        // The same text is kept once, so repeated chat lines or anvil events can't crowd out other memories.
        memories.removeIf(memory -> memory.readable().equals(readable) && memory.near().equals(near));
        memories.addLast(new Memory(readable, escaped, placeholders, expires, author, near));
        if (memories.stream().filter(memory -> memory.author().equals(author)).count() > PLAYER_LIMIT) {
            memories.stream().filter(memory -> memory.author().equals(author)).findFirst().ifPresent(memories::remove);
        }
        while (memories.size() > LIMIT) memories.pollFirst();
    }

    private void prune(final long now) {
        Memory oldest;
        while ((oldest = memories.peekFirst()) != null && oldest.expires() < now) memories.pollFirst();
    }

    @NotNull Defused defuse(@NotNull final String text) {
        if (memories.isEmpty()) return new Defused(text, false);
        long now = System.currentTimeMillis();
        String result = text;
        boolean blocksPlaceholders = false;

        Iterator<Memory> iterator = memories.iterator();
        while (iterator.hasNext()) {
            Memory memory = iterator.next();
            if (memory.expires() < now) {
                iterator.remove();
                continue;
            }
            if (!result.contains(memory.readable())) continue;
            if (!memory.near().isEmpty() && memory.near().stream().noneMatch(text::contains)) continue;
            result = escape(result, memory);
            if (memory.placeholders()) blocksPlaceholders = true;
        }
        return new Defused(result, blocksPlaceholders);
    }

    // Replaces each occurrence with its escaped form. An occurrence whose first '<' is already escaped, because
    // another memory or the sending plugin put a backslash before it, keeps that backslash as the escape.
    // Escaping it a second time would turn "\<tag>" into "\\<tag>": a literal backslash followed by a live tag.
    private static String escape(final String text, final Memory memory) {
        String readable = memory.readable();
        String escaped = memory.escaped();
        StringBuilder out = new StringBuilder(text.length() + 16);
        int from = 0;
        int at;
        while ((at = text.indexOf(readable, from)) >= 0) {
            int slashes = 0;
            for (int i = at - 1; i >= 0 && text.charAt(i) == '\\'; i--) slashes++;
            boolean escapedAlready = slashes % 2 == 1 && readable.charAt(0) == '<' && escaped.startsWith("\\<");
            out.append(text, from, at).append(escapedAlready ? escaped.substring(1) : escaped);
            from = at + readable.length();
        }
        return out.append(text, from, text.length()).toString();
    }

    // Counts the text left without tags and placeholders. Input with next to none isn't remembered as a whole,
    // since the same bare tag or placeholder is likely to appear in legitimate plugin messages.
    private static int visible(final String input) {
        String stripped = TAGS.matcher(input).replaceAll("");
        stripped = PLACEHOLDERS.matcher(stripped).replaceAll("");
        int count = 0;
        for (int i = 0; i < stripped.length(); i++) {
            if (!Character.isWhitespace(stripped.charAt(i))) count++;
        }
        return count;
    }

    public void clear() {
        memories.clear();
    }

    record Defused(@NotNull String text, boolean blocksPlaceholders) {
    }

    // readable is how the input appears in the text Lightning reads; escaped is the form MiniMessage shows literally.
    // When near isn't empty, the memory only applies to messages containing one of those names.
    private record Memory(String readable, String escaped, boolean placeholders, long expires, String author, Set<String> near) {
    }
}
