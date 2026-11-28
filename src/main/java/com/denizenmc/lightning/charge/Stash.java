package com.denizenmc.lightning.charge;

import com.denizenmc.lightning.tag.Faces;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextReplacementConfig;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

// MiniMessage cannot preserve custom heads and sprites when converting components to text.
// This class replaces them with temporary markers and restores the original components afterwards.
final class Stash {

    private static final char OPEN = '\uE100';
    private static final char CLOSE = '\uE101';
    private static final Pattern MARKER = Pattern.compile(OPEN + "(\\d+)" + CLOSE);

    private final List<Component> objects = new ArrayList<>();
    private final Component component;

    private Stash(final Component input) {
        this.component = keeps(input) ? out(input) : input;
    }

    static @NotNull Stash of(@NotNull final Component input) {
        return new Stash(input);
    }

    @NotNull Component component() {
        return component;
    }

    @NotNull Component restore(@NotNull final Component output) {
        if (objects.isEmpty()) return output;
        return output.replaceText(TextReplacementConfig.builder()
                .match(MARKER)
                .replacement((match, builder) -> {
                    int index = Integer.parseInt(match.group(1));
                    return index < objects.size() ? objects.get(index) : Component.empty();
                })
                .build());
    }

    private Component out(final Component input) {
        // Text Lightning already produced, such as a rewire's replacement, is set aside whole. Any tag text
        // left in it was escaped on purpose and would otherwise be parsed when the message is read again.
        if (Charger.isOwn(input)) {
            objects.add(input);
            return Component.text(OPEN + String.valueOf(objects.size() - 1) + CLOSE);
        }
        List<Component> children = new ArrayList<>(input.children().size());
        for (Component child : input.children()) children.add(out(child));
        if (Faces.isObject(input)) {
            objects.add(input.children(List.of()));
            return Component.text(OPEN + String.valueOf(objects.size() - 1) + CLOSE).children(children);
        }
        return input.children(children);
    }

    // Replaces heads the client would reject with the fallback, keeping any children.
    static @NotNull Component repair(@NotNull final Component input, @NotNull final Component fallback) {
        List<Component> children = new ArrayList<>(input.children().size());
        for (Component child : input.children()) children.add(repair(child, fallback));
        if (Faces.isBrokenHead(input)) return fallback.append(children);
        return input.children(children);
    }

    static boolean broken(final Component component) {
        if (Faces.isBrokenHead(component)) return true;
        for (Component child : component.children()) {
            if (broken(child)) return true;
        }
        return false;
    }

    // Replaces every object component with the fallback, keeping any children.
    static @NotNull Component flatten(@NotNull final Component input, @NotNull final Component fallback) {
        List<Component> children = new ArrayList<>(input.children().size());
        for (Component child : input.children()) children.add(flatten(child, fallback));
        if (Faces.isObject(input)) return fallback.append(children);
        return input.children(children);
    }

    // Whether the component contains anything to set aside: objects, or text Lightning already produced.
    private static boolean keeps(final Component component) {
        if (Faces.isObject(component) || Charger.isOwn(component)) return true;
        for (Component child : component.children()) {
            if (keeps(child)) return true;
        }
        return false;
    }

    // Whether the component contains objects, which clients older than 1.21.9 cannot display.
    static boolean holds(final Component component) {
        if (Faces.isObject(component)) return true;
        for (Component child : component.children()) {
            if (holds(child)) return true;
        }
        return false;
    }
}