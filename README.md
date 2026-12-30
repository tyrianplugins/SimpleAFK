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
| `/afk` | `simpleafk.use` | everyone | Toggle AFK |
| `/simpleafk reload` | `simpleafk.reload` | op | Reload the config |
| | `simpleafk.exempt` | nobody | Never marked AFK automatically |

Players are also marked AFK after 5 minutes without activity. Moving, looking around, clicking, chatting or running a command ends it. Being pushed by water or carried by a vehicle does not.

## Config

| Key | Default | Meaning |
|---|---|---|
| `format` | `{prefix}{name} &4&lAFK` | How an AFK player is shown |
| `show-in-tab` | `true` | Use the format in the tab list |
| `show-above-head` | `true` | Use the format above the head |
| `auto-afk-seconds` | `300` | Idle time before AFK, `0` turns it off |
| `messages.afk` / `messages.back` | see file | Chat messages, `""` turns one off |

If another plugin such as TAB controls the tab list or nametags, turn off the matching option. Players who are already in a scoreboard team keep their own nametag.

## Building

`mvn package` creates `target/SimpleAFK-1.0.0.jar`. GitHub Actions also builds every push; the jar is under the run's artifacts.

To publish a release, update the version in `pom.xml` and `CHANGELOG.md`, then publish a GitHub release with a matching tag such as `v1.0.1`. Actions builds the jar and attaches it.
