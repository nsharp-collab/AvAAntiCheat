/*
- Copyright 2025-2026 AvA-Anti-Cheat Contributers
- 
- Licensed under the Apache License, Version 2.0 (the "License");
- you may not use this file except in compliance with the License.
- You may obtain a copy of the License at
- 
- http://www.apache.org/licenses/LICENSE-2.0
- 
- Unless required by applicable law or agreed to in writing, software
- distributed under the License is distributed on an "AS IS" BASIS,
- WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
- See the License for the specific language governing permissions and
- limitations under the License.
*/
package com.nolan.ava.util;

import com.nolan.ava.AvAAntiCheat;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

public class ConfigUpdater {

    private final AvAAntiCheat plugin;

    public ConfigUpdater(AvAAntiCheat plugin) {
        this.plugin = plugin;
    }

    public void upgrade() {
        InputStream stream = plugin.getResource("config.yml");
        if (stream == null) return;

        YamlConfiguration defaults = YamlConfiguration.loadConfiguration(
                new InputStreamReader(stream, StandardCharsets.UTF_8));
        File file = new File(plugin.getDataFolder(), "config.yml");
        YamlConfiguration current = YamlConfiguration.loadConfiguration(file);

        List<String> added = new ArrayList<>();
        List<String> removed = new ArrayList<>();

        sync(defaults, current, "", added);
        if (plugin.isConfigPruneEnabled()) {
            prune(defaults, current, "", removed);
        }

        int targetVersion = defaults.getInt("config-version", plugin.getConfigVersion());
        current.set("config-version", targetVersion);

        try {
            current.save(file);
            plugin.reloadConfig();
        } catch (Exception e) {
            plugin.getLogger().warning("Could not save upgraded config.yml: " + e.getMessage());
            return;
        }

        if (added.isEmpty() && removed.isEmpty()) {
            plugin.debug("config.yml already up to date (version " + targetVersion + ")");
            return;
        }

        plugin.getLogger().info("config.yml upgraded to version " + targetVersion
                + " (+" + added.size() + " keys, -" + removed.size() + " keys)");
        for (String path : added) {
            plugin.getLogger().info("  + " + path + " = " + current.get(path));
        }
        for (String path : removed) {
            plugin.getLogger().info("  - " + path);
        }
    }

    void sync(ConfigurationSection defaults, ConfigurationSection current, String path, List<String> added) {
        for (String key : defaults.getKeys(false)) {
            String full = path.isEmpty() ? key : path + "." + key;
            Object value = defaults.get(key);
            if (value instanceof ConfigurationSection) {
                ConfigurationSection child = current.getConfigurationSection(key);
                if (child == null) {
                    if (current.contains(key)) current.set(key, null);
                    child = current.createSection(key);
                    copy((ConfigurationSection) value, child, full, added);
                } else {
                    sync((ConfigurationSection) value, child, full, added);
                }
            } else if (!current.contains(key)) {
                current.set(key, value);
                List<String> comments = defaults.getComments(key);
                if (!comments.isEmpty()) current.setComments(key, comments);
                added.add(full);
            }
        }
    }

    void copy(ConfigurationSection source, ConfigurationSection target, String path, List<String> added) {
        for (String key : source.getKeys(false)) {
            String full = path + "." + key;
            Object value = source.get(key);
            if (value instanceof ConfigurationSection) {
                copy((ConfigurationSection) value, target.createSection(key), full, added);
            } else {
                target.set(key, value);
                List<String> comments = source.getComments(key);
                if (!comments.isEmpty()) target.setComments(key, comments);
                added.add(full);
            }
        }
    }

    void prune(ConfigurationSection defaults, ConfigurationSection current, String path, List<String> removed) {
        List<String> keys = new ArrayList<>(current.getKeys(false));
        for (String key : keys) {
            String full = path.isEmpty() ? key : path + "." + key;
            Object value = current.get(key);
            if (!defaults.contains(key)) {
                current.set(key, null);
                removed.add(full);
            } else if (value instanceof ConfigurationSection) {
                ConfigurationSection defChild = defaults.getConfigurationSection(key);
                if (defChild != null) prune(defChild, (ConfigurationSection) value, full, removed);
            }
        }
    }
}