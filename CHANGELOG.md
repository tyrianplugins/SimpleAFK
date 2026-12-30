## 1.1.0

- English and Hungarian: every player sees messages in their own Minecraft language
- `/afk <reason>`, shown in chat, in the list and to players who contact you
- `/afklist` shows who is AFK, for how long and why
- Coming back shows how long you were AFK
- AFK players see their status and time above the hotbar
- Mentioning, messaging or sending a tpa to an AFK player tells you they are AFK
- AFK players no longer block skipping the night
- Optional kick after a set time AFK (off by default)
- PlaceholderAPI placeholders: `afk`, `tag`, `time`, `reason`, `count`
- Vanished players are no longer announced to players who can't see them
- New settings are added to an existing `config.yml` automatically; messages moved to the `lang` folder

## 1.0.1

- Fixed the AFK tag not showing in the tab list and above the head on servers with the TAB plugin
- No TAB config changes needed; the tag also comes back after `/tab reload`

## 1.0.0

First release.

- AFK players are shown as `<LuckPerms prefix> <username> &4&lAFK` in the tab list, above the head and in chat
- `/afk` turns AFK on or off
- Players are marked AFK after 5 minutes without activity (configurable, `0` turns it off)
- `/simpleafk reload` reloads the config
- Format and chat messages can be changed in `config.yml`

**Requires:** Paper or Purpur 1.20.1+, Java 17+, LuckPerms
