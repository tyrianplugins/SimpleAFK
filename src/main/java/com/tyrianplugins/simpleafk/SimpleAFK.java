package com.tyrianplugins.simpleafk;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import net.luckperms.api.LuckPerms;
import net.luckperms.api.LuckPermsProvider;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.Configuration;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.Team;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;

public final class SimpleAFK extends JavaPlugin {

    private static final String TEAM_PREFIX = "safk_";
    private static final String NAME = "{name}";
    /** Ignore activity right after going AFK, so leftover momentum doesn't cancel it. */
    private static final long GRACE_MILLIS = 1000L;

    private static final int MAX_REASON_LENGTH = 64;

    private static final LegacyComponentSerializer SECTION = LegacyComponentSerializer.builder()
            .hexColors()
            .useUnusualXRepeatedCharacterHexFormat()
            .build();
    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.builder()
            .character('&')
            .hexColors()
            .build();

    /** Written on the main thread only; placeholders may read it from other threads. */
    private final Map<UUID, AfkState> afk = new ConcurrentHashMap<>();
    /** Also written from the async chat thread. */
    private final Map<UUID, Long> lastActivity = new ConcurrentHashMap<>();

    private LuckPerms luckPerms;
    private volatile Messages messages;
    private Runnable removePlaceholders = () -> {
    };
    private boolean tabWarningShown;

    /**
     * @param previousTabName tab name to restore, null = the default name
     * @param reason empty if none was given
     * @param sleepingIgnored value to restore
     */
    private record AfkState(Component previousTabName, long since, String reason, boolean sleepingIgnored) {

        long duration() {
            return System.currentTimeMillis() - since;
        }
    }

    @Override
    public void onEnable() {
        saveDefaultConfig();
        addMissingSettings();
        messages = new Messages(this);
        luckPerms = LuckPermsProvider.get();
        removeLeftoverTeams();
        if (getServer().getPluginManager().isPluginEnabled("PlaceholderAPI")) {
            removePlaceholders = AfkExpansion.install(this);
        }

        getServer().getPluginManager().registerEvents(new ActivityListener(this), this);
        getServer().getOnlinePlayers().forEach(this::touch);
        getServer().getScheduler().runTaskTimer(this, this::tick, 20L, 20L);
    }

    @Override
    public void onDisable() {
        removePlaceholders.run();
        for (UUID id : List.copyOf(afk.keySet())) {
            Player player = getServer().getPlayer(id);
            if (player != null) {
                clearAfk(player, false);
            }
        }
        afk.clear();
        lastActivity.clear();
    }

    /** Adds settings from newer versions to an existing config.yml. */
    private void addMissingSettings() {
        FileConfiguration config = getConfig();
        Configuration defaults = config.getDefaults();
        if (defaults == null) {
            return;
        }
        boolean changed = false;
        for (String key : defaults.getKeys(false)) {
            if (!config.isSet(key)) {
                config.set(key, defaults.get(key));
                config.setComments(key, defaults.getComments(key));
                changed = true;
            }
        }
        if (changed) {
            saveConfig();
        }
    }

    // --- Commands ---

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        switch (command.getName().toLowerCase(Locale.ROOT)) {
            case "simpleafk" -> {
                if (args.length != 1 || !args[0].equalsIgnoreCase("reload")) {
                    return false;
                }
                reloadConfig();
                messages = new Messages(this);
                refreshAfkPlayers();
                sender.sendMessage(LEGACY.deserialize(messages.get(sender, "reloaded")));
            }
            case "afklist" -> sendList(sender);
            default -> {
                if (sender instanceof Player player) {
                    toggle(player, args);
                } else {
                    sender.sendMessage(LEGACY.deserialize(messages.get(sender, "players-only")));
                }
            }
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        boolean reload = command.getName().equalsIgnoreCase("simpleafk") && args.length == 1;
        return reload ? List.of("reload") : List.of();
    }

    private void toggle(Player player, String[] args) {
        String reason = "";
        if (args.length > 0 && player.hasPermission("simpleafk.reason")) {
            reason = String.join(" ", args).replace("§", "").strip();
            reason = reason.substring(0, Math.min(reason.length(), MAX_REASON_LENGTH));
        }

        AfkState state = afk.get(player.getUniqueId());
        if (state == null) {
            setAfk(player, reason);
        } else if (reason.isEmpty()) {
            touch(player);
            clearAfk(player, true);
        } else {
            // Already AFK: only change the reason.
            AfkState updated = new AfkState(state.previousTabName(), state.since(), reason, state.sleepingIgnored());
            afk.put(player.getUniqueId(), updated);
            broadcast("afk", player, updated);
        }
    }

    private void sendList(CommandSender sender) {
        List<Player> players = new ArrayList<>();
        for (UUID id : afk.keySet()) {
            Player player = getServer().getPlayer(id);
            if (player != null && canSee(sender, player)) {
                players.add(player);
            }
        }
        if (players.isEmpty()) {
            sender.sendMessage(LEGACY.deserialize(messages.get(sender, "list-empty")));
            return;
        }
        players.sort(Comparator.comparing(Player::getName, String.CASE_INSENSITIVE_ORDER));
        String header = messages.get(sender, "list-header").replace("{count}", String.valueOf(players.size()));
        sender.sendMessage(LEGACY.deserialize(header));
        for (Player player : players) {
            sender.sendMessage(message(sender, "list-entry", player, afk.get(player.getUniqueId())));
        }
    }

    // --- AFK state ---

    /** Records activity without changing AFK status. Safe from any thread. */
    void touch(Player player) {
        lastActivity.put(player.getUniqueId(), System.currentTimeMillis());
    }

    /** Records activity and ends AFK. Main thread only. */
    void active(Player player) {
        touch(player);
        AfkState state = afk.get(player.getUniqueId());
        if (state != null && state.duration() >= GRACE_MILLIS) {
            clearAfk(player, true);
        }
    }

    void forget(Player player) {
        clearAfk(player, false);
        lastActivity.remove(player.getUniqueId());
    }

    /** Tells the sender about every AFK player whose name is in the given lowercase set. */
    void notifySender(Player sender, Set<String> names) {
        if (!getConfig().getBoolean("notify-sender")) {
            return;
        }
        afk.forEach((id, state) -> {
            Player player = getServer().getPlayer(id);
            if (player != null && !player.equals(sender) && canSee(sender, player)
                    && names.contains(player.getName().toLowerCase(Locale.ROOT))
                    && !messages.get(sender, "notice").isEmpty()) {
                sender.sendMessage(message(sender, "notice", player, state));
            }
        });
    }

    private void setAfk(Player player, String reason) {
        Component tabName = player.playerListName();
        // An untouched tab name must be restored as null, or team colors would be lost.
        Component previous = tabName.equals(Component.text(player.getName())) ? null : tabName;
        AfkState state = new AfkState(previous, System.currentTimeMillis(), reason, player.isSleepingIgnored());
        afk.put(player.getUniqueId(), state);
        applyDisplay(player);
        applySleeping(player, state);
        broadcast("afk", player, state);
    }

    private void clearAfk(Player player, boolean announce) {
        AfkState state = afk.remove(player.getUniqueId());
        if (state == null) {
            return;
        }
        removeDisplay(player, state);
        player.setSleepingIgnored(state.sleepingIgnored());
        if (announce) {
            player.sendActionBar(Component.empty());
            broadcast("back", player, state);
        }
    }

    private void applySleeping(Player player, AfkState state) {
        player.setSleepingIgnored(state.sleepingIgnored() || getConfig().getBoolean("ignore-for-sleeping"));
    }

    private void tick() {
        syncTab();
        updateAfkPlayers();
        checkIdlePlayers();
    }

    private void updateAfkPlayers() {
        boolean actionBar = getConfig().getBoolean("action-bar");
        long kickMillis = getConfig().getLong("kick-after-seconds") * 1000L;
        // A copy, because kicking a player removes them from the map.
        for (Map.Entry<UUID, AfkState> entry : Map.copyOf(afk).entrySet()) {
            Player player = getServer().getPlayer(entry.getKey());
            AfkState state = entry.getValue();
            if (player == null) {
                continue;
            }
            if (kickMillis > 0 && state.duration() >= kickMillis && !player.hasPermission("simpleafk.kick-exempt")) {
                player.kick(LEGACY.deserialize(messages.get(player, "kick")));
            } else if (actionBar && !messages.get(player, "action-bar").isEmpty()) {
                player.sendActionBar(message(player, "action-bar", player, state));
            }
        }
    }

    private void checkIdlePlayers() {
        long seconds = getConfig().getLong("auto-afk-seconds");
        if (seconds <= 0) {
            return;
        }
        long now = System.currentTimeMillis();
        for (Player player : getServer().getOnlinePlayers()) {
            if (afk.containsKey(player.getUniqueId()) || player.hasPermission("simpleafk.exempt")) {
                continue;
            }
            if (now - lastActivity.getOrDefault(player.getUniqueId(), now) >= seconds * 1000L) {
                setAfk(player, "");
            }
        }
    }

    private void refreshAfkPlayers() {
        afk.forEach((id, state) -> {
            Player player = getServer().getPlayer(id);
            if (player != null) {
                removeDisplay(player, state);
                applyDisplay(player);
                applySleeping(player, state);
            }
        });
    }

    // --- Placeholders ---

    /** Value of %simpleafk_...%, or null if unknown. May be called from any thread. */
    String placeholder(OfflinePlayer player, String name) {
        if (name.equalsIgnoreCase("count")) {
            return String.valueOf(afk.size());
        }
        AfkState state = player == null ? null : afk.get(player.getUniqueId());
        return switch (name.toLowerCase(Locale.ROOT)) {
            case "afk" -> state != null ? "yes" : "no";
            case "tag" -> state != null ? tag() : "";
            case "reason" -> state != null ? state.reason() : "";
            case "time" -> state != null ? messages.duration(player.getPlayer(), state.duration()) : "";
            default -> null;
        };
    }

    /** The part of the format behind the name, e.g. " AFK" in bold dark red. */
    private String tag() {
        String format = format();
        int split = format.indexOf(NAME);
        String tag = split < 0 ? format : format.substring(split + NAME.length());
        return SECTION.serialize(LEGACY.deserialize(tag.replace("{prefix}", "")));
    }

    // --- Display ---

    private void applyDisplay(Player player) {
        String format = format();
        boolean tabList = getConfig().getBoolean("show-in-tab");
        boolean aboveHead = getConfig().getBoolean("show-above-head");
        String before = before(format, player);
        String after = after(format, player);

        if (tabList && !withTab(() -> TabHook.showInTab(player, before, after))) {
            player.playerListName(render(format, player));
        }
        if (aboveHead && !withTab(() -> TabHook.showAboveHead(player, before, after))) {
            showNametag(player, before, after);
        }
    }

    /** Re-sends the AFK format to TAB if it was lost, e.g. after /tab reload. */
    private void syncTab() {
        if (afk.isEmpty() || !getServer().getPluginManager().isPluginEnabled("TAB")) {
            return;
        }
        String format = format();
        boolean tabList = getConfig().getBoolean("show-in-tab");
        boolean aboveHead = getConfig().getBoolean("show-above-head");
        for (UUID id : afk.keySet()) {
            Player player = getServer().getPlayer(id);
            if (player == null) {
                continue;
            }
            String before = before(format, player);
            String after = after(format, player);
            if (tabList) {
                withTab(() -> TabHook.showInTab(player, before, after));
            }
            if (aboveHead) {
                withTab(() -> TabHook.showAboveHead(player, before, after));
            }
        }
    }

    private void removeDisplay(Player player, AfkState state) {
        withTab(() -> {
            TabHook.clear(player);
            return true;
        });
        player.playerListName(state.previousTabName());
        Team team = mainScoreboard().getTeam(teamName(player));
        if (team != null) {
            team.unregister();
        }
    }

    /** Runs a TAB action. Returns false if TAB is missing or did not handle it. */
    private boolean withTab(BooleanSupplier action) {
        if (!getServer().getPluginManager().isPluginEnabled("TAB")) {
            return false;
        }
        try {
            return action.getAsBoolean();
        } catch (IllegalStateException reloading) {
            // TAB is reloading; syncTab() tries again within a second.
            return true;
        } catch (LinkageError unsupported) {
            if (!tabWarningShown) {
                tabWarningShown = true;
                getLogger().warning("This TAB version is not supported, please update TAB: " + unsupported);
            }
            return false;
        }
    }

    private void showNametag(Player player, String before, String after) {
        Scoreboard board = mainScoreboard();
        // Never pull a player out of a team that belongs to something else.
        if (board.getEntryTeam(player.getName()) != null) {
            return;
        }
        Team team = board.registerNewTeam(teamName(player));
        team.prefix(LEGACY.deserialize(before));
        team.suffix(LEGACY.deserialize(after));
        // The game colors the name itself with the team color, not with the prefix.
        TextColor color = lastColor(LEGACY.deserialize(before + "x"));
        if (color != null) {
            team.color(NamedTextColor.nearestTo(color));
        }
        team.addEntry(player.getName());
    }

    private void removeLeftoverTeams() {
        for (Team team : List.copyOf(mainScoreboard().getTeams())) {
            if (team.getName().startsWith(TEAM_PREFIX)) {
                team.unregister();
            }
        }
    }

    private Scoreboard mainScoreboard() {
        return getServer().getScoreboardManager().getMainScoreboard();
    }

    private static String teamName(Player player) {
        return TEAM_PREFIX + player.getUniqueId().toString().replace("-", "");
    }

    // --- Text ---

    private String format() {
        return getConfig().getString("format", "{prefix}{name} &4&lAFK");
    }

    /** The part of the format in front of the name. */
    private String before(String format, Player player) {
        int split = format.indexOf(NAME);
        return withPrefix(split < 0 ? format : format.substring(0, split), player);
    }

    /** The part of the format behind the name. */
    private String after(String format, Player player) {
        int split = format.indexOf(NAME);
        return split < 0 ? "" : withPrefix(format.substring(split + NAME.length()), player);
    }

    /** Sends a message to everyone who can see the player, each in their own language. */
    private void broadcast(String key, Player player, AfkState state) {
        List<CommandSender> viewers = new ArrayList<>(getServer().getOnlinePlayers());
        viewers.add(getServer().getConsoleSender());
        for (CommandSender viewer : viewers) {
            if (canSee(viewer, player) && !messages.get(viewer, key).isEmpty()) {
                viewer.sendMessage(message(viewer, key, player, state));
            }
        }
    }

    private static boolean canSee(CommandSender viewer, Player player) {
        return !(viewer instanceof Player other) || other.equals(player) || other.canSee(player);
    }

    private Component message(CommandSender viewer, String key, Player player, AfkState state) {
        String reason = state.reason().isEmpty() ? "" : messages.get(viewer, "reason");
        String text = messages.get(viewer, key)
                .replace("{time}", messages.duration(viewer, state.duration()))
                .replace("{reason}", reason);
        // The reason is typed by a player, so it is added as plain text without color codes.
        return render(text, player).replaceText(replace -> replace
                .matchLiteral("{text}")
                .replacement(Component.text(state.reason())));
    }

    private Component render(String format, Player player) {
        return LEGACY.deserialize(withPrefix(format, player).replace(NAME, player.getName()));
    }

    private String withPrefix(String text, Player player) {
        return text.replace("{prefix}", luckPermsPrefix(player));
    }

    private String luckPermsPrefix(Player player) {
        String prefix = luckPerms.getPlayerAdapter(Player.class).getMetaData(player).getPrefix();
        if (prefix == null) {
            return "";
        }
        prefix = prefix.replace('§', '&');
        String visible = PlainTextComponentSerializer.plainText().serialize(LEGACY.deserialize(prefix));
        return visible.isEmpty() || visible.endsWith(" ") ? prefix : prefix + " ";
    }

    /** Color of the last piece of text in a component. */
    private static TextColor lastColor(Component component) {
        TextColor color = component.color();
        while (!component.children().isEmpty()) {
            component = component.children().get(component.children().size() - 1);
            if (component.color() != null) {
                color = component.color();
            }
        }
        return color;
    }
}
