# SimpleAFK

A small AFK plugin for Paper. AFK players are shown as:

```
<LuckPerms prefix> <username> &4&lAFK
```

The style appears in the tab list, above the player's head and in the chat announcement.

## Download

Get the jar from [Releases](https://github.com/tyrianplugins/SimpleAFK/releases/latest) and put it in your `plugins/` folder.

## Requirements

- Paper (or a fork such as Purpur) 1.20.1 or newer
- Java 17 or newer (or whatever your server version needs)
- [LuckPerms](https://luckperms.net)

## Commands and permissions

| Command | Permission | Default | What it does |
|---|---|---|---|
| `/afk [reason]` | `simpleafk.use` | everyone | Toggle AFK, or change the reason while AFK |
| | `simpleafk.reason` | everyone | Give a reason with `/afk` |
| `/afklist` | `simpleafk.list` | everyone | List AFK players with time and reason |
| `/simpleafk reload` | `simpleafk.reload` | op | Reload the config and messages |
| | `simpleafk.exempt` | nobody | Never marked AFK automatically |
| | `simpleafk.kick-exempt` | op | Never kicked for being AFK |

Players are also marked AFK after 5 minutes without activity. Moving, looking around, clicking, chatting or running a command ends it. Being pushed by water or carried by a vehicle does not.

## Config

New settings are added to an existing `config.yml` automatically.

| Key | Default | Meaning |
|---|---|---|
| `language` | `auto` | Each player's own Minecraft language, or force `en` / `hu` |
| `format` | `{prefix}{name} &4&lAFK` | How an AFK player is shown |
| `show-in-tab` | `true` | Use the format in the tab list |
| `show-above-head` | `true` | Use the format above the head |
| `auto-afk-seconds` | `300` | Idle time before AFK, `0` turns it off |
| `kick-after-seconds` | `0` | Kick after this much time AFK, `0` turns it off |
| `ignore-for-sleeping` | `true` | AFK players don't block skipping the night |
| `action-bar` | `true` | Show AFK players their status and time above the hotbar |
| `notify-sender` | `true` | Tell players when they contact someone who is AFK |

Messages are in `lang/en.yml` and `lang/hu.yml`. Set a message to `""` to turn it off. Vanished players are only announced to those who can see them.

## Placeholders

With [PlaceholderAPI](https://github.com/PlaceholderAPI/PlaceholderAPI) installed:

| Placeholder | Value |
|---|---|
| `%simpleafk_afk%` | `yes` or `no` |
| `%simpleafk_tag%` | The AFK tag, or nothing |
| `%simpleafk_time%` | Time spent AFK, or nothing |
| `%simpleafk_reason%` | The reason, or nothing |
| `%simpleafk_count%` | Number of AFK players |

## Compatibility

The [TAB](https://github.com/NEZNAMY/TAB) plugin is supported without any extra setup. If a different plugin controls the tab list or nametags, turn off the matching option. Without TAB, players who are already in a scoreboard team keep their own nametag.

## Building

`mvn package` creates `target/SimpleAFK-<version>.jar`. GitHub Actions also builds every push; the jar is under the run's artifacts.

To publish a release, update the version in `pom.xml` and `CHANGELOG.md`, then publish a GitHub release with a matching tag such as `v1.1.1`. Actions builds the jar and attaches it.
