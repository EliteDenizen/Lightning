package com.denizenmc.lightning.custom;

import com.denizenmc.lightning.Durations;
import com.denizenmc.lightning.Lightning;
import com.denizenmc.lightning.Yaml;
import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import io.papermc.paper.command.brigadier.argument.resolvers.selector.PlayerSelectorArgumentResolver;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

// Loads command definitions from commands/ and registers them with Brigadier.
public final class CommandBook {

    private final Lightning plugin;
    private final Ledger ledger;
    private final Runner runner;
    private volatile Map<String, Spec> commands = Map.of();
    // What was registered with the server, by command name. Players only see these until the next restart.
    private volatile Map<String, String> registered = Map.of();
    private volatile boolean registeredOnce;

    public CommandBook(@NotNull final Lightning plugin) {
        this.plugin = plugin;
        this.ledger = new Ledger(plugin);
        this.runner = new Runner(plugin, ledger);
    }

    public int size() {
        return commands.size();
    }

    public void load() {
        Path folder = plugin.getDataFolder().toPath().resolve("commands");
        Map<String, Spec> found = new LinkedHashMap<>();
        if (Files.isDirectory(folder)) {
            List<Path> files;
            try (Stream<Path> walk = Files.walk(folder)) {
                files = walk.filter(path -> path.toString().endsWith(".yml") || path.toString().endsWith(".yaml")).sorted().toList();
            } catch (IOException e) {
                plugin.getLogger().warning("Could not read the commands folder: " + e.getMessage());
                files = List.of();
            }
            for (Path path : files) read(folder.relativize(path).toString(), path, found);
        }
        commands = Map.copyOf(found);
        // Write uses recorded since the last autosave first, or a reload would quietly reset recent cooldowns.
        ledger.save();
        ledger.load();
        Map<String, Long> windows = new HashMap<>();
        for (Spec spec : found.values()) windows(spec, windows);
        ledger.retain(windows);
    }

    // Records how long each command's uses matter: the longer of its cooldown and limit window, or forever.
    private static void windows(final Spec spec, final Map<String, Long> out) {
        if (spec.cooldown() > 0 || spec.limit() != null) {
            long window = spec.limit() != null && spec.limit().window() == 0 ? 0
                    : Math.max(spec.cooldown(), spec.limit() == null ? 0 : spec.limit().window());
            out.put(Ledger.path(spec), window);
        }
        for (Spec child : spec.subcommands().values()) windows(child, out);
    }

    public void save() {
        ledger.save();
    }

    public void forget(@NotNull final UUID player) {
        ledger.reset(player);
    }

    // Reloads update existing command behavior. New commands and arguments need /minecraft:reload or a restart,
    // since Paper only rebuilds the command tree then. Paper calls this again on /minecraft:reload.
    public void register(@NotNull final Commands registrar) {
        Map<String, String> shapes = new HashMap<>();
        for (Spec spec : commands.values()) {
            // One broken command shouldn't stop the others from registering.
            try {
                Set<String> taken = registrar.register(literal(spec.name(), spec, spec.name()).build(),
                        spec.description().isEmpty() ? null : spec.description(), spec.aliases());
                shapes.put(spec.name(), shape(spec));
                if (!taken.contains(spec.name())) {
                    plugin.getLogger().warning("The command /" + spec.name() + " is already registered by another plugin. Use /lightning:" + spec.name() + " to run Lightning's version.");
                }
            } catch (RuntimeException e) {
                plugin.getLogger().warning("Could not register the command /" + spec.name() + ": " + e.getMessage());
            }
        }
        registered = Map.copyOf(shapes);
        registeredOnce = true;
    }

    /**
     * Commands whose new or changed name, aliases, arguments or subcommands only apply after /minecraft:reload
     * or a restart, such as "/acheck (new)". Removed commands are not listed: they stop working right away.
     */
    public @NotNull List<String> pendingRestart() {
        if (!registeredOnce) return List.of();
        Map<String, String> before = registered;
        List<String> pending = new ArrayList<>();
        for (Spec spec : commands.values()) {
            String old = before.get(spec.name());
            if (old == null) pending.add("/" + spec.name() + " (new)");
            else if (!old.equals(shape(spec))) pending.add("/" + spec.name() + " (changed)");
        }
        return pending;
    }

    // Sends every online player their command list again, so removed commands and changed permissions show up right away.
    public void refreshPlayers() {
        for (Player player : plugin.getServer().getOnlinePlayers()) {
            player.getScheduler().run(plugin, task -> player.updateCommands(), null);
        }
    }

    // Everything about a command that is fixed when it is registered with the server.
    private static String shape(final Spec spec) {
        StringBuilder out = new StringBuilder(spec.name()).append(spec.aliases()).append('(');
        for (Arg arg : spec.args()) {
            out.append(arg.name()).append(':').append(arg.kind()).append(arg.optional() ? "?" : "").append(arg.options())
                    .append(':').append(arg.min()).append(':').append(arg.max()).append(',');
        }
        out.append(')');
        spec.subcommands().values().stream().map(CommandBook::shape).sorted().forEach(child -> out.append('[').append(child).append(']'));
        return out.toString();
    }

    private void read(final String file, final Path path, final Map<String, Spec> found) {
        YamlConfiguration yaml = Yaml.read(path, file, plugin.getLogger());
        for (String key : yaml.getKeys(false)) {
            ConfigurationSection section = yaml.getConfigurationSection(key);
            String name = key.toLowerCase(Locale.ROOT);
            if (section == null || !section.getBoolean("enabled", true)) continue;
            if (!name.matches("[a-z0-9_-]+")) {
                plugin.getLogger().warning(file + ": Skipped the command '" + key + "'. Command names may only contain letters, numbers, dashes and underscores.");
                continue;
            }
            if (found.containsKey(name)) {
                plugin.getLogger().warning(file + ": Skipped the command /" + name + " because another file already defines it.");
                continue;
            }
            found.put(name, parse(name, name, section, file, Spec.Sender.ANY));
        }
    }

    private LiteralArgumentBuilder<CommandSourceStack> literal(final String word, final Spec spec, final String label) {
        LiteralArgumentBuilder<CommandSourceStack> node = Commands.literal(word);
        // Checked against the latest loaded definition, so permission changes and removed commands apply on reload.
        node.requires(source -> allowed(spec, source.getSender()));
        for (Spec child : spec.subcommands().values()) node.then(literal(child.name(), child, label + " " + child.name()));

        node.executes(context -> {
            Spec now = live(spec);
            if (now == null) return removed(context.getSource().getSender());
            if (now.required() > 0 || (now.actions().isEmpty() && !now.subcommands().isEmpty())) {
                runner.notify(context.getSource().getSender(), now, "usage", Placeholder.unparsed("usage", now.usage(label)));
                return 0;
            }
            return execute(spec, context, 0);
        });
        attach(node, spec, 0);
        return node;
    }

    private void attach(final ArgumentBuilder<CommandSourceStack, ?> parent, final Spec spec, final int index) {
        if (index >= spec.args().size()) return;
        Arg arg = spec.args().get(index);
        var node = Commands.argument(arg.name(), arg.type());
        if (arg.kind() == Arg.Kind.CHOICE) {
            node.suggests((context, builder) -> {
                for (String option : arg.options()) {
                    if (option.startsWith(builder.getRemainingLowerCase())) builder.suggest(option);
                }
                return builder.buildFuture();
            });
        }
        if (index + 1 >= spec.required()) node.executes(context -> execute(spec, context, index + 1));
        attach(node, spec, index + 1);
        parent.then(node);
    }

    private int execute(final Spec spec, final CommandContext<CommandSourceStack> context, final int provided) throws CommandSyntaxException {
        CommandSender sender = context.getSource().getSender();
        Spec now = live(spec);
        if (now == null) return removed(sender);
        Map<String, String> values = values(spec, now, context, provided, sender);
        if (values == null) return 0;
        runner.run(now, sender, values);
        return 1;
    }

    private boolean allowed(final Spec spec, final CommandSender sender) {
        Spec now = live(spec);
        return now != null && (now.permission() == null || sender.hasPermission(now.permission()));
    }

    // A client can still send a command it saw before the reload, so it gets a short reply instead of the old actions.
    private int removed(final CommandSender sender) {
        sender.sendMessage(plugin.message("removed"));
        return 0;
    }

    private @Nullable Map<String, String> values(final Spec spec, final Spec now, final CommandContext<CommandSourceStack> context,
                                                 final int provided, final CommandSender sender) throws CommandSyntaxException {
        Map<String, String> values = new HashMap<>();
        for (int i = 0; i < spec.args().size(); i++) {
            Arg arg = spec.args().get(i);
            if (i >= provided) {
                values.put(arg.name(), arg.fallback() == null ? "" : arg.fallback());
                continue;
            }
            String value = switch (arg.kind()) {
                case PLAYER -> {
                    List<Player> players = context.getArgument(arg.name(), PlayerSelectorArgumentResolver.class).resolve(context.getSource());
                    yield players.isEmpty() ? null : players.get(0).getName();
                }
                case NUMBER -> String.valueOf(context.getArgument(arg.name(), Integer.class));
                case DECIMAL -> String.valueOf(context.getArgument(arg.name(), Double.class));
                case BOOLEAN -> String.valueOf(context.getArgument(arg.name(), Boolean.class));
                case WORLD -> context.getArgument(arg.name(), World.class).getName();
                default -> context.getArgument(arg.name(), String.class);
            };
            if (value == null) {
                runner.notify(sender, now, "offline", Placeholder.unparsed("name", arg.name()));
                return null;
            }
            if (arg.kind() == Arg.Kind.CHOICE && !arg.options().contains(value.toLowerCase(Locale.ROOT))) {
                runner.notify(sender, now, "choice", Placeholder.unparsed("choices", String.join(", ", arg.options())));
                return null;
            }
            values.put(arg.name(), value);
        }
        return values;
    }

    // The registered argument tree stays fixed until restart, but command behavior uses the latest loaded definition.
    // Returns null when the command was removed or disabled since it was registered.
    private @Nullable Spec live(final Spec built) {
        String[] parts = built.path().split("\\.");
        Spec spec = commands.get(parts[0]);
        for (int i = 1; i < parts.length && spec != null; i++) spec = spec.subcommands().get(parts[i]);
        return spec;
    }

    private Spec parse(final String path, final String name, final ConfigurationSection section, final String file, final Spec.Sender inherited) {
        String where = file + ", /" + path.replace('.', ' ');

        List<Arg> args = new ArrayList<>();
        List<String> problems = new ArrayList<>();
        for (Map<?, ?> entry : section.getMapList("arguments")) {
            Arg arg = Arg.parse(entry, problems);
            if (arg == null) continue;
            if (!args.isEmpty() && args.get(args.size() - 1).kind() == Arg.Kind.TEXT) {
                problems.add("Skipped the argument '" + arg.name() + "' because it follows a text argument, which must always come last");
                continue;
            }
            if (!arg.optional() && !args.isEmpty() && args.get(args.size() - 1).optional()) {
                problems.add("Skipped the required argument '" + arg.name() + "' because it follows an optional one");
                continue;
            }
            args.add(arg);
        }
        for (String problem : problems) plugin.getLogger().warning(where + ": " + problem + ".");

        // Subcommands inherit their parent's sender restriction unless they define their own.
        String written = section.getString("sender");
        Spec.Sender sender = written == null ? inherited : switch (written.toLowerCase(Locale.ROOT)) {
            case "player", "players" -> Spec.Sender.PLAYER;
            case "console" -> Spec.Sender.CONSOLE;
            default -> Spec.Sender.ANY;
        };

        Map<String, Spec> subcommands = new LinkedHashMap<>();
        ConfigurationSection children = section.getConfigurationSection("subcommands");
        if (children != null) {
            for (String key : children.getKeys(false)) {
                ConfigurationSection child = children.getConfigurationSection(key);
                String word = key.toLowerCase(Locale.ROOT);
                if (child == null || !child.getBoolean("enabled", true)) continue;
                if (!word.matches("[a-z0-9_-]+")) {
                    plugin.getLogger().warning(where + ": Skipped the subcommand '" + key + "'. Subcommand names may only contain letters, numbers, dashes and underscores.");
                    continue;
                }
                subcommands.put(word, parse(path + "." + word, word, child, file, sender));
            }
        }

        Map<String, String> messages = new HashMap<>();
        ConfigurationSection custom = section.getConfigurationSection("messages");
        if (custom != null) {
            for (String key : custom.getKeys(false)) messages.put(key.toLowerCase(Locale.ROOT), custom.getString(key, ""));
        }

        List<String> aliases = new ArrayList<>();
        for (String alias : section.getStringList("aliases")) {
            String clean = alias.trim().toLowerCase(Locale.ROOT);
            if (clean.matches("[a-z0-9_-]+")) aliases.add(clean);
            else plugin.getLogger().warning(where + ": Skipped the alias '" + alias + "'. Aliases may only contain letters, numbers, dashes and underscores.");
        }
        for (Arg arg : args) {
            if (Set.of("player", "world", "uuid").contains(arg.name())) {
                plugin.getLogger().warning(where + ": The argument '" + arg.name() + "' replaces the built-in {" + arg.name() + "} value in this command.");
            }
        }

        return new Spec(path, name, List.copyOf(aliases), section.getString("description", ""),
                section.getString("permission"), sender, Durations.millis(section.getString("cooldown"), 0L),
                limit(section, where), section.getString("usage"), Map.copyOf(messages), List.copyOf(args),
                steps(section.get("actions")), Map.copyOf(subcommands));
    }

    // Supports limit: { amount: 3, reset: day } or limit: 1 for a limit that never resets.
    private @Nullable Spec.Limit limit(final ConfigurationSection section, final String where) {
        if (!section.contains("limit")) return null;
        if (section.isInt("limit")) return new Spec.Limit(Math.max(1, section.getInt("limit")), 0);

        ConfigurationSection limit = section.getConfigurationSection("limit");
        if (limit == null || limit.getInt("amount", 0) < 1) {
            plugin.getLogger().warning(where + ": Ignored the limit because its amount must be at least 1.");
            return null;
        }
        String reset = limit.getString("reset", "never").toLowerCase(Locale.ROOT);
        long window = switch (reset) {
            case "never" -> 0L;
            case "hour" -> 3_600_000L;
            case "day" -> 86_400_000L;
            case "week" -> 604_800_000L;
            case "month" -> 2_592_000_000L;
            default -> Durations.millis(reset, -1L);
        };
        if (window < 0) {
            plugin.getLogger().warning(where + ": Ignored the limit because its reset must be never, hour, day, week, month or a duration such as 12h.");
            return null;
        }
        return new Spec.Limit(limit.getInt("amount"), window);
    }

    private List<Step> steps(final @Nullable Object raw) {
        if (raw == null) return List.of();
        if (!(raw instanceof List<?> list)) return List.of(new Step.Say(raw.toString()));

        List<Step> steps = new ArrayList<>(list.size());
        for (Object entry : list) {
            if (!(entry instanceof Map<?, ?> map)) {
                steps.add(new Step.Say(String.valueOf(entry)));
                continue;
            }
            Step step = step(map);
            if (step != null) steps.add(step);
            else plugin.getLogger().warning("Skipped an unknown command action: " + map);
        }
        return List.copyOf(steps);
    }

    private List<Step> stepsOf(final Map<?, ?> map) {
        Step step = step(map);
        return step == null ? List.of() : List.of(step);
    }

    private @Nullable Step step(final Map<?, ?> map) {
        if (map.containsKey("message")) return new Step.Say(String.valueOf(map.get("message")));
        if (map.containsKey("console")) return new Step.Console(String.valueOf(map.get("console")));
        if (map.containsKey("player")) return new Step.Perform(String.valueOf(map.get("player")));
        if (map.containsKey("broadcast")) {
            Object permission = map.get("permission");
            return new Step.Broadcast(String.valueOf(map.get("broadcast")), permission == null ? null : permission.toString());
        }
        if (map.containsKey("wait")) return new Step.Wait(Durations.millis(String.valueOf(map.get("wait")), 0L));
        if (map.containsKey("if")) return new Step.Branch(String.valueOf(map.get("if")), steps(map.get("then")), steps(map.get("else")));
        if (map.containsKey("chance")) {
            String percent = String.valueOf(map.get("chance")).replace("%", "").trim();
            try {
                return new Step.Chance(Double.parseDouble(percent), steps(map.get("then")), steps(map.get("else")));
            } catch (NumberFormatException e) {
                return null;
            }
        }
        if (map.containsKey("stop")) return new Step.Stop();
        if (map.get("pick") instanceof List<?> options && !options.isEmpty()) {
            List<List<Step>> picks = new ArrayList<>(options.size());
            for (Object option : options) picks.add(option instanceof Map<?, ?> single ? stepsOf(single) : steps(option));
            return new Step.Pick(List.copyOf(picks));
        }
        return null;
    }
}