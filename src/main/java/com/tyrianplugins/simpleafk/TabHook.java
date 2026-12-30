package com.tyrianplugins.simpleafk;

import me.neznamy.tab.api.TabAPI;
import me.neznamy.tab.api.TabPlayer;
import me.neznamy.tab.api.nametag.NameTagManager;
import me.neznamy.tab.api.tablist.TabListFormatManager;
import org.bukkit.entity.Player;

import java.util.Objects;

/**
 * Shows AFK through the TAB plugin, which overwrites normal tab names and nametags.
 * Only load this class while TAB is enabled.
 *
 * <p>The show methods only send changes, so they can be called repeatedly. That also restores
 * the values after a TAB reload, which drops everything set through its API.
 */
final class TabHook {

    private TabHook() {
    }

    /** @return false if TAB does not control the tab list */
    static boolean showInTab(Player player, String before, String after) {
        TabListFormatManager manager = TabAPI.getInstance().getTabListFormatManager();
        if (manager == null) {
            return false;
        }
        TabPlayer target = loadedPlayer(player);
        if (target != null) {
            String prefix = emptyToNull(before);
            if (!Objects.equals(manager.getCustomPrefix(target), prefix)) {
                manager.setPrefix(target, prefix);
            }
            if (!player.getName().equals(manager.getCustomName(target))) {
                manager.setName(target, player.getName());
            }
            if (!after.equals(manager.getCustomSuffix(target))) {
                manager.setSuffix(target, after);
            }
        }
        return true;
    }

    /** @return false if TAB does not control nametags */
    static boolean showAboveHead(Player player, String before, String after) {
        NameTagManager manager = TabAPI.getInstance().getNameTagManager();
        if (manager == null) {
            return false;
        }
        TabPlayer target = loadedPlayer(player);
        if (target != null) {
            String prefix = emptyToNull(before);
            if (!Objects.equals(manager.getCustomPrefix(target), prefix)) {
                manager.setPrefix(target, prefix);
            }
            if (!after.equals(manager.getCustomSuffix(target))) {
                manager.setSuffix(target, after);
            }
        }
        return true;
    }

    /** Gives the player back their normal TAB format. */
    static void clear(Player player) {
        TabPlayer target = loadedPlayer(player);
        if (target == null) {
            return;
        }
        TabListFormatManager tabList = TabAPI.getInstance().getTabListFormatManager();
        if (tabList != null) {
            tabList.setPrefix(target, null);
            tabList.setName(target, null);
            tabList.setSuffix(target, null);
        }
        NameTagManager nametags = TabAPI.getInstance().getNameTagManager();
        if (nametags != null) {
            nametags.setPrefix(target, null);
            nametags.setSuffix(target, null);
        }
    }

    private static TabPlayer loadedPlayer(Player player) {
        TabPlayer target = TabAPI.getInstance().getPlayer(player.getUniqueId());
        return target != null && target.isLoaded() ? target : null;
    }

    /** null keeps TAB's own prefix for players without a LuckPerms prefix. */
    private static String emptyToNull(String text) {
        return text.isEmpty() ? null : text;
    }
}
