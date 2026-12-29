/*
* Copyright 2025-2026 AvA-Anti-Cheat Contributers
*
* Licensed under the Apache License, Version 2.0 (the "License");
* you may not use this file except in compliance with the License.
* You may obtain a copy of the License at
*
* http://www.apache.org/licenses/LICENSE-2.0
*
* Unless required by applicable law or agreed to in writing, software
* distributed under the License is distributed on an "AS IS" BASIS,
* WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
* See the License for the specific language governing permissions and
* limitations under the License.
*/
package com.nolan.ava.checks;

import com.nolan.ava.AvAAntiCheat;
import com.nolan.ava.data.PlayerData;
import com.nolan.ava.prediction.PredictionEngine;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.UUID;

public class PacketChecks {

    public static final String SUPPORTED_PE_VERSION = "1.21.11";
    private static final String PACKETEVENTS_PLUGIN = "packetevents";
    private static final int MAX_MOVE_PER_SECOND = 45;
    private static final int ON_GROUND_MISMATCH_THRESHOLD = 20;
    private static final int DUPLICATE_MOVE_THRESHOLD = 25;
    private static final double EPS_DUPLICATE = 1.0E-6;
    private static final double EPS_MICRO = 1.0E-4;

    private final AvAAntiCheat plugin;
    private Object packetListener;
    private boolean packetHooksActive = false;
    private boolean unavailableLogged = false;
    private Method regMethod;
    private Method unregMethod;

    public PacketChecks(AvAAntiCheat plugin) {
        this.plugin = plugin;
    }

    public boolean isEnabled() {
        return plugin.isCheckPacketEnabled();
    }

    public boolean arePacketHooksActive() {
        return packetHooksActive;
    }

    public static boolean isPacketEventsPresent() {
        Plugin pe = Bukkit.getPluginManager().getPlugin(PACKETEVENTS_PLUGIN);
        return pe != null && pe.isEnabled();
    }

    private static int[] parseVersion(String ver) {
        String[] parts = ver.split("\\.");
        int[] out = new int[4];
        for (int i = 0; i < parts.length && i < 4; i++) {
            try {
                out[i] = Integer.parseInt(parts[i]);
            } catch (NumberFormatException ignored) {
            }
        }
        return out;
    }

    public static boolean isBukkitFallbackSupported() {
        String bukkitVer = Bukkit.getBukkitVersion();
        String raw = bukkitVer;
        if (raw == null) return false;
        int dash = raw.indexOf('-');
        if (dash > 0) raw = raw.substring(0, dash);
        int[] v = parseVersion(raw);
        int[] min = {1, 8, 0, 0};
        int[] max = {1, 21, 11, 0};
        for (int i = 0; i < 4; i++) {
            if (v[i] < min[i]) return false;
            if (v[i] > max[i]) return false;
            if (v[i] < max[i]) return true;
        }
        return true;
    }

    public static boolean isPacketEventsVersionMatch() {
        String bukkitVer = Bukkit.getBukkitVersion();
        if (bukkitVer == null) return false;
        int dashIdx = bukkitVer.indexOf('-');
        String base = dashIdx > 0 ? bukkitVer.substring(0, dashIdx) : bukkitVer;
        if (SUPPORTED_PE_VERSION.equals(base)) return true;
        String fullVersion = Bukkit.getVersion();
        return fullVersion != null && fullVersion.contains("MC: " + SUPPORTED_PE_VERSION);
    }

    public void tryRegisterPacketListeners() {
        unregisterPacketListeners();
        unavailableLogged = false;

        if (!isEnabled()) {
            plugin.getLogger().info("PacketChecks disabled in config (enabled-checks.packet=false).");
            return;
        }

        if (!isBukkitFallbackSupported()) {
            plugin.getLogger().warning("PacketChecks: Server version out of 1.8 ~ 1.21.11 range, all packet checks inactive.");
            return;
        }

        if (!isPacketEventsVersionMatch()) {
            plugin.getLogger().warning("PacketChecks: PacketEvents hooks only for " + SUPPORTED_PE_VERSION +
                    ", will use Bukkit fallback instead.");
            return;
        }

        if (!isPacketEventsPresent()) {
            plugin.getLogger().warning("PacketChecks: PacketEvents not installed, using Bukkit fallback.");
            return;
        }

        try {
            Class<?> listenerClass = Class.forName("com.nolan.ava.checks.AvAPacketListener");
            Constructor<?> ctor = listenerClass.getConstructor(AvAAntiCheat.class, PacketChecks.class);
            Object listenerInstance = ctor.newInstance(plugin, this);

            Class<?> peClass = Class.forName("com.github.retrooper.packetevents.PacketEvents");
            Object api = peClass.getMethod("getAPI").invoke(null);
            Object eventManager = api.getClass().getMethod("getEventManager").invoke(api);

            Class<?> listenerCommon = Class.forName("com.github.retrooper.packetevents.event.PacketListenerCommon");
            regMethod = eventManager.getClass().getMethod("registerListener", listenerCommon);
            unregMethod = eventManager.getClass().getMethod("unregisterListener", listenerCommon);

            regMethod.invoke(eventManager, listenerInstance);
            packetListener = listenerInstance;
            packetHooksActive = true;
            plugin.getLogger().info("PacketChecks: PacketEvents hooks active on "
                    + SUPPORTED_PE_VERSION + " (experimental, log-only="
                    + plugin.isExperimentalLogOnly() + ").");
        } catch (Throwable t) {
            packetListener = null;
            packetHooksActive = false;
            regMethod = null;
            unregMethod = null;
            plugin.getLogger().severe("PacketChecks: failed to register PacketEvents listeners: " + t.getMessage());
            t.printStackTrace();
        }
    }

    public void unregisterPacketListeners() {
        if (packetListener == null || unregMethod == null) {
            packetHooksActive = false;
            return;
        }

        try {
            if (isPacketEventsPresent()) {
                Class<?> peClass = Class.forName("com.github.retrooper.packetevents.PacketEvents");
                Object api = peClass.getMethod("getAPI").invoke(null);
                Object eventManager = api.getClass().getMethod("getEventManager").invoke(api);
                unregMethod.invoke(eventManager, packetListener);
            }
        } catch (Throwable t) {
            plugin.getLogger().warning("PacketChecks: failed to unregister PacketEvents listeners: " + t.getMessage());
            t.printStackTrace();
        } finally {
            packetListener = null;
            regMethod = null;
            unregMethod = null;
            packetHooksActive = false;
        }
    }

    public void onPlayerMove(PlayerMoveEvent event, PlayerData data) {
        if (!isEnabled()) return;
        if (packetHooksActive) return;
        if (!isBukkitFallbackSupported()) return;

        Player player = event.getPlayer();
        if (!player.isValid()) return;
        if (plugin.shouldBypassChecks(player)) return;
        if (plugin.getCurrentAntiCheatMode() == 0) return;
        if (data == null) return;

        Location to = event.getTo();
        if (to == null) return;

        long now = System.currentTimeMillis();
        long delta = now - data.lastPacketMoveTime;
        data.lastPacketMoveTime = now;
        data.packetMoveCountWindow++;

        if (now - data.packetWindowStartMs >= 1000L) {
            int count = data.packetMoveCountWindow;
            data.packetMoveCountWindow = 0;
            data.packetWindowStartMs = now;

            if (count > MAX_MOVE_PER_SECOND) {
                UUID uuid = player.getUniqueId();
                String msg = "EXPERIMENTAL PacketChecks (Bukkit fallback) timer: moves/s=" + count
                        + " lastDeltaMs=" + delta
                        + " uuid=" + uuid;
                plugin.logToFile(player.getName(), msg);
                if (!plugin.isExperimentalLogOnly()) {
                    player.sendMessage(plugin.getPrefix() + ChatColor.GRAY
                            + "[Experimental] Unusual move rate logged.");
                }
            }
        }

        probeOnGroundConsistency(player, data);
        probeDuplicateOrMicroMove(player, data, to);
    }

    private void probeOnGroundConsistency(Player player, PlayerData data) {
        boolean clientOnGround = player.isOnGround();
        boolean serverLikelyGround = MovementChecks.isServerOnGround(player);
        if (clientOnGround != serverLikelyGround) {
            data.onGroundMismatchStreak++;
            int ping = com.nolan.ava.util.PingUtils.getPlayerPing(player);
            double lagMargin = PredictionEngine.getLagMargin(ping,
                    com.nolan.ava.util.PingUtils.getServerTps(), 5);
            int mismatchThreshold = ON_GROUND_MISMATCH_THRESHOLD + (int) Math.round(lagMargin * 50.0);
            if (data.onGroundMismatchStreak >= mismatchThreshold) {
                plugin.logToFile(player.getName(),
                        "EXPERIMENTAL PacketChecks (Bukkit fallback) onGround mismatch streak="
                                + data.onGroundMismatchStreak
                                + " client=" + clientOnGround + " server=" + serverLikelyGround
                                + " uuid=" + player.getUniqueId());
                data.onGroundMismatchStreak = 0;
            }
        } else {
            data.onGroundMismatchStreak = Math.max(0, data.onGroundMismatchStreak - 1);
        }
    }

    private void probeDuplicateOrMicroMove(Player player, PlayerData data, Location to) {
        if (!Double.isNaN(data.lastPacketX)) {
            double dx = Math.abs(to.getX() - data.lastPacketX);
            double dy = Math.abs(to.getY() - data.lastPacketY);
            double dz = Math.abs(to.getZ() - data.lastPacketZ);
            boolean duplicate = dx < EPS_DUPLICATE && dy < EPS_DUPLICATE && dz < EPS_DUPLICATE;
            boolean micro = !duplicate && (dx + dy + dz) < EPS_MICRO;
            if (duplicate || micro) {
                data.duplicateMoveStreak++;
                int ping = com.nolan.ava.util.PingUtils.getPlayerPing(player);
                double lagMargin = PredictionEngine.getLagMargin(ping,
                        com.nolan.ava.util.PingUtils.getServerTps(), 5);
                int duplicateThreshold = DUPLICATE_MOVE_THRESHOLD + (int) Math.round(lagMargin * 40.0);
                if (data.duplicateMoveStreak >= duplicateThreshold) {
                    plugin.logToFile(player.getName(),
                            "EXPERIMENTAL PacketChecks (Bukkit fallback) duplicate/micro move streak="
                                    + data.duplicateMoveStreak
                                    + " uuid=" + player.getUniqueId());
                    data.duplicateMoveStreak = 0;
                }
            } else {
                data.duplicateMoveStreak = Math.max(0, data.duplicateMoveStreak - 2);
            }
        }
        data.lastPacketX = to.getX();
        data.lastPacketY = to.getY();
        data.lastPacketZ = to.getZ();
    }

    public void logUnavailableOnce() {
        if (unavailableLogged) return;
        if (!isEnabled()) return;
        if (packetHooksActive) return;
        unavailableLogged = true;

        if (!isBukkitFallbackSupported()) {
            plugin.getLogger().warning("PacketChecks enabled but inactive: server not in 1.8 ~ 1.21.11.");
        } else if (!isPacketEventsVersionMatch()) {
            plugin.getLogger().warning("PacketChecks: PacketEvents version mismatch, running Bukkit fallback.");
        } else if (!isPacketEventsPresent()) {
            plugin.getLogger().warning("PacketChecks enabled but PacketEvents plugin is not installed, using Bukkit fallback.");
        } else {
            plugin.getLogger().warning("PacketChecks enabled but PacketEvents hooks are not active.");
        }
    }
}