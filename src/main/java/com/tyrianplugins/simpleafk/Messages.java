package com.tyrianplugins.simpleafk;

import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.io.File;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/** Message texts in every supported language. Immutable, so it can be read from any thread. */
final class Messages {

    private static final String FALLBACK = "en";
    private static final List<String> LANGUAGES = List.of(FALLBACK, "hu");

    private final Map<String, Map<String, String>> texts = new HashMap<>();
    /** null = use each player's own language. */
    private final String forced;

    Messages(SimpleAFK plugin) {
        for (String language : LANGUAGES) {
            texts.put(language, load(plugin, "lang/" + language + ".yml"));
        }
        String setting = plugin.getConfig().getString("language", "auto").toLowerCase(Locale.ROOT);
        forced = LANGUAGES.contains(setting) ? setting : null;
        if (forced == null && !setting.equals("auto")) {
            plugin.getLogger().warning("Unknown language '" + setting + "', using auto. Available: auto, en, hu");
        }

        // 1.0.x kept these two in config.yml; keep using them if they were customized.
        keepOldMessage(plugin, "afk", "{prefix}{name} &4&lAFK");
        keepOldMessage(plugin, "back", "{prefix}{name} &7is no longer AFK");
    }

    String get(CommandSender viewer, String key) {
        String language = forced;
        if (language == null) {
            language = viewer instanceof Player player ? player.locale().getLanguage() : FALLBACK;
        }
        return texts.getOrDefault(language, texts.get(FALLBACK)).getOrDefault(key, "");
    }

    String duration(CommandSender viewer, long millis) {
        long seconds = Math.max(0, millis / 1000);
        long hours = seconds / 3600;
        long minutes = seconds % 3600 / 60;
        String minuteText = minutes + get(viewer, "unit-minute");
        if (hours > 0) {
            return hours + get(viewer, "unit-hour") + " " + minuteText;
        }
        String secondText = seconds % 60 + get(viewer, "unit-second");
        return minutes > 0 ? minuteText + " " + secondText : secondText;
    }

    private static Map<String, String> load(SimpleAFK plugin, String path) {
        File file = new File(plugin.getDataFolder(), path);
        if (!file.exists()) {
            plugin.saveResource(path, false);
        }
        // The bundled file fills in messages that are missing from an older or edited file.
        YamlConfiguration bundled = YamlConfiguration.loadConfiguration(new InputStreamReader(
                Objects.requireNonNull(plugin.getResource(path)), StandardCharsets.UTF_8));
        YamlConfiguration edited = YamlConfiguration.loadConfiguration(file);
        Map<String, String> result = new HashMap<>();
        for (String key : bundled.getKeys(false)) {
            result.put(key, edited.getString(key, bundled.getString(key)));
        }
        return result;
    }

    private void keepOldMessage(SimpleAFK plugin, String key, String oldDefault) {
        String old = plugin.getConfig().getString("messages." + key);
        if (old != null && !old.equals(oldDefault)) {
            texts.values().forEach(language -> language.put(key, old));
        }
    }
}
