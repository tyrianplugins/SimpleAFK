package com.tyrianplugins.simpleafk;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import net.luckperms.api.LuckPerms;
import net.luckperms.api.LuckPermsProvider;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.Team;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;

public final class SimpleAFK extends JavaPlugin {

    private static final String TEAM_PREFIX = "safk_";
    private static final String NAME = "{name}";
    /** Ignore activity right after going AFK, so leftover momentum doesn't cancel it. */
    private static final long GRACE_MILLIS = 1000L;

    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.builder()
            .character('&')
            .hexColors()
            .build();

    /** AFK players and the tab name to restore (null value = the default name). Main thread only. */
    private final Map<UUID, AfkState> afk = new HashMap<>();
    /** Also written from the async chat thread. */
    private final Map<UUID, Long> lastActivity = new ConcurrentHashMap<>();

    private LuckPerms luckPerms;
    private boolean tabWarningShown;

    private record AfkState(Component previousTabName, long since) {
    }

    @Override
    public void onEnable() {
        saveDefaultConfig();
        luckPerms = LuckPermsProvider.get();
        removeLeftoverTeams();

        getServer().getPluginManager().registerEvents(new ActivityListener(this), this);
        getServer().getOnlinePlayers().forEach(this::touch);
        getServer().getScheduler().runTaskTimer(this, this::tick, 20L, 20L);
    }

    @Override
    public void onDisable() {
        for (UUID id : List.copyOf(afk.keySet())) {
            Player player = getServer().getPlayer(id);
            if (player != null) {
                clearAfk(player, false);
            }
        }
        afk.clear();
        lastActivity.clear();
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (command.getName().equalsIgnoreCase("simpleafk")) {
            if (args.length != 1 || !args[0].equalsIgnoreCase("reload")) {
                return false;
            }
            reloadConfig();
            refreshAfkPlayers();
            sender.sendMessage(LEGACY.deserialize("&aSimpleAFK config reloaded."));
            return true;
        }

        if (!(sender instanceof Player player)) {
            sender.sendMessage("Only players can use /afk.");
            return true;
        }
        if (isAfk(player)) {
            touch(player);
            clearAfk(player, true);
        } else {
            setAfk(player);
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        boolean reload = command.getName().equalsIgnoreCase("simpleafk") && args.length == 1;
        return reload ? List.of("reload") : List.of();
    }

    boolean isAfk(Player player) {
        return afk.containsKey(player.getUniqueId());
    }

    /** Records activity without changing AFK status. Safe from any thread. */
    void touch(Player player) {
        lastActivity.put(player.getUniqueId(), System.currentTimeMillis());
    }

    /** Records activity and ends AFK. Main thread only. */
    void active(Player player) {
        touch(player);
        AfkState state = afk.get(player.getUniqueId());
        if (state != null && System.currentTimeMillis() - state.since() >= GRACE_MILLIS) {
            clearAfk(player, true);
        }
    }

    void forget(Player player) {
        clearAfk(player, false);
        lastActivity.remove(player.getUniqueId());
    }

    private void setAfk(Player player) {
        Component tabName = player.playerListName();
        // An untouched tab name must be restored as null, or team colors would be lost.
        Component previous = tabName.equals(Component.text(player.getName())) ? null : tabName;
        afk.put(player.getUniqueId(), new AfkState(previous, System.currentTimeMillis()));
        applyDisplay(player);
        broadcast("messages.afk", player);
    }

    private void clearAfk(Player player, boolean announce) {
        AfkState state = afk.remove(player.getUniqueId());
        if (state == null) {
            return;
        }
        removeDisplay(player, state);
        if (announce) {
            broadcast("messages.back", player);
        }
    }

    private void tick() {
        syncTab();
        checkIdlePlayers();
    }

    private void checkIdlePlayers() {
        long seconds = getConfig().getLong("auto-afk-seconds", 300);
        if (seconds <= 0) {
            return;
        }
        long now = System.currentTimeMillis();
        for (Player player : getServer().getOnlinePlayers()) {
            if (isAfk(player) || player.hasPermission("simpleafk.exempt")) {
                continue;
            }
            if (now - lastActivity.getOrDefault(player.getUniqueId(), now) >= seconds * 1000L) {
                setAfk(player);
            }
        }
    }

    private void refreshAfkPlayers() {
        afk.forEach((id, state) -> {
            Player player = getServer().getPlayer(id);
            if (player != null) {
                removeDisplay(player, state);
                applyDisplay(player);
            }
        });
    }

    // --- Display ---

    private void applyDisplay(Player player) {
        String format = format();
        boolean tabList = getConfig().getBoolean("show-in-tab", true);
        boolean aboveHead = getConfig().getBoolean("show-above-head", true);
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
        boolean tabList = getConfig().getBoolean("show-in-tab", true);
        boolean aboveHead = getConfig().getBoolean("show-above-head", true);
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

    private void broadcast(String path, Player player) {
        String message = getConfig().getString(path, "");
        if (!message.isEmpty()) {
            getServer().broadcast(render(message, player));
        }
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
