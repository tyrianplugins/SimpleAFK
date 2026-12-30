package com.tyrianplugins.simpleafk;

import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.OfflinePlayer;

/** Placeholders for PlaceholderAPI. Only load this class while PlaceholderAPI is enabled. */
final class AfkExpansion extends PlaceholderExpansion {

    private final SimpleAFK plugin;

    private AfkExpansion(SimpleAFK plugin) {
        this.plugin = plugin;
    }

    /** @return an action that removes the placeholders again */
    static Runnable install(SimpleAFK plugin) {
        AfkExpansion expansion = new AfkExpansion(plugin);
        expansion.register();
        return expansion::unregister;
    }

    @Override
    public String getIdentifier() {
        return "simpleafk";
    }

    @Override
    public String getAuthor() {
        return "Tyrian Plugins";
    }

    @Override
    @SuppressWarnings("deprecation") // getPluginMeta() is not in every supported version
    public String getVersion() {
        return plugin.getDescription().getVersion();
    }

    @Override
    public boolean persist() {
        return true;
    }

    @Override
    public String onRequest(OfflinePlayer player, String params) {
        return plugin.placeholder(player, params);
    }
}
