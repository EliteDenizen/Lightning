# Lightning

<a href="https://papermc.io"><img src="https://tools.denizenmc.com/f/FLGZHRuUtLzZ.png" alt="Runs on Paper and Folia" width="237"></a> <a href="https://swiftness.dev/docs/lightning"><img src="https://tools.denizenmc.com/f/AdpqKHfmd6PQ.png" alt="Documentation" width="202"></a> <a href="https://support.swiftness.dev"><img src="https://tools.denizenmc.com/f/ykQp85BiQ4Nx.png" alt="Discord" width="142"></a>

**Lightning lets you edit messages on your server, including the ones that have no option for it.** Use [MiniMessage](https://docs.papermc.io/adventure/minimessage/format/) in any plugin's config, replace text that is fixed in a plugin's code, and rewrite minecraft's own messages, such as joins, deaths and the ban screen.

The other plugins don't need to support Lightning or MiniMessage. It formats each message just before it reaches the player.

## Use MiniMessage in any plugin

Write it straight into the plugin's config, even if that plugin only supports `&` codes:

```yaml
welcome: "<gradient:#FFE259:#FFA751>Welcome back, %player_name%!</gradient>"
home-set: "<actionbar><green>Home set.<sound:entity.player.levelup>"
```

The second line also moves the message to the action bar and plays a sound.

This works in chat, action bars, titles, boss bars, the tab list, scoreboards, menus, items, holograms, dialogs, kick screens and the server list. You can turn each one on or off, and items are off by default.

## Change messages that have no option

Some messages aren't in any config. With **Rewires**, you can replace them, move them or hide them:

```yaml
# minecraft's join message
join:
  lang: multiplayer.player.joined
  to: "<green>+ {1}"

# a plugin's fixed message, moved to the action bar
region-deny:
  regex: "Hey! Sorry, but you can't (.+) here\\."
  to: "<actionbar><red>You can't {1} here."

# hides a message completely
quiet:
  lang: commands.save.saving
  drop: true
```

Don't know where a message comes from? Turn on `/lightning inspect`, trigger the message, and copy its text or key from chat.

## Make your own tags

**Sparks** are tags you define once and use in every plugin. Change your `<spark:prefix>` in one file, and it changes everywhere. A spark can also:

* Turn `1520000` into `1.5M`, or seconds into `17d 14h`
* Change color with a number, such as ping or TPS
* Show each player their own rank, or a line in their own language
* Rotate through several lines, or pick a random one

## More features

* **Titles and sounds:** show a title, play a sound or hide a message with a tag inside the message.
* **Text styles:** use small caps, centered lines, a live clock and player heads. Heads need 1.21.9 or newer.
* **Custom commands:** create commands in YAML with tab completion, arguments, subcommands, cooldowns, limits and conditions.
* **Convert old colors:** `/lightning convert` changes a plugin's `&` codes to MiniMessage and saves a backup first.
* **Find mistakes:** `/lightning check` looks through your plugins' configs for misspelled tags and shows the file and line.
* **Guard:** tags that players type are shown as plain text, so they can't add clickable buttons to your messages. Operators can use tags by default.

Text such as `/home <name>` isn't changed, because Lightning only formats tags it knows.

## Requirements

* **Server:** Paper 1.21 to 26.4, or Folia 1.21 to 26.3
* **Java:** 21 or newer, or 25 for minecraft 26.x
* **Required:** [PacketEvents](https://modrinth.com/plugin/packetevents) 2.14.0 or newer. We recommend 2.15.1 or newer.
* **Optional:** [PlaceholderAPI](https://modrinth.com/plugin/placeholderapi), to use `%placeholders%`

Put Lightning and PacketEvents in your `plugins` folder and restart your server. The [documentation](https://swiftness.dev/docs/lightning/getting-started) explains the rest, with examples you can copy.

## Building

You need JDK 21. Clone the repository and run:

```
./gradlew build
```

The jar is saved in `build/libs`.

## Downloads

* [Modrinth](https://modrinth.com/plugin/lightning-was-taken)
* [SpigotMC](https://www.spigotmc.org/resources/lightning.140174/)
* [Swiftness Studio](https://swiftness.dev/store/lightning)

## Support

Found a bug, or have a question or an idea? Join our [Discord server](https://support.swiftness.dev). If you find a security issue, please message us there privately instead of opening a public issue.

## Statistics

Lightning collects anonymous statistics through [Arrow Stats](https://arrowstats.org/plugin/21). You can turn this off in `plugins/ArrowStats/config.yml`.

[![Lightning statistics on Arrow Stats](https://arrowstats.org/plugin/21/image.png)](https://arrowstats.org/plugin/21)

## License

Lightning is free and open source under the [GPL-3.0](LICENSE) license.
