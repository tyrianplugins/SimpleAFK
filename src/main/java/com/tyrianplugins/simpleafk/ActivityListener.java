package com.tyrianplugins.simpleafk;

import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.command.Command;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.Arrays;
import java.util.Locale;
import java.util.Set;

final class ActivityListener implements Listener {

    /** Commands whose first argument is the player being contacted. */
    private static final Set<String> CONTACT_COMMANDS =
            Set.of("msg", "tell", "w", "whisper", "m", "pm", "dm", "t", "tpa", "tpahere");

    private final SimpleAFK plugin;

    ActivityListener(SimpleAFK plugin) {
        this.plugin = plugin;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        plugin.touch(event.getPlayer());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        plugin.forget(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        Player player = event.getPlayer();
        // Water and vehicles can move a player who is not at the keyboard.
        boolean walked = event.hasChangedPosition() && !player.isInWater() && !player.isInsideVehicle();
        if (walked || event.hasChangedOrientation()) {
            plugin.active(player);
        }
    }

    // Cancelled interactions (air clicks, protected regions) still count as activity.
    @EventHandler(priority = EventPriority.MONITOR)
    public void onInteract(PlayerInteractEvent event) {
        if (event.getAction() != Action.PHYSICAL) {
            plugin.active(event.getPlayer());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onChat(AsyncChatEvent event) {
        Player player = event.getPlayer();
        String text = PlainTextComponentSerializer.plainText().serialize(event.message());
        Set<String> words = Set.copyOf(Arrays.asList(text.toLowerCase(Locale.ROOT).split("[^a-z0-9_]+")));
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            if (player.isOnline()) {
                plugin.active(player);
                plugin.notifySender(player, words);
            }
        });
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onCommand(PlayerCommandPreprocessEvent event) {
        String[] parts = event.getMessage().substring(1).toLowerCase(Locale.ROOT).split(" +", 3);
        String label = parts[0];
        Command command = plugin.getServer().getCommandMap().getCommand(label);
        // /afk toggles by itself; ending AFK here first would turn it straight back on.
        if (command == null || !command.equals(plugin.getCommand("afk"))) {
            plugin.active(event.getPlayer());
        }
        if (!event.isCancelled() && parts.length > 1
                && CONTACT_COMMANDS.contains(label.substring(label.indexOf(':') + 1))) {
            plugin.notifySender(event.getPlayer(), Set.of(parts[1]));
        }
    }
}
