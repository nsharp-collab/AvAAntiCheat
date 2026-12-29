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
package com.nolan.ava.checks;

import com.nolan.ava.AvAAntiCheat;
import com.nolan.ava.data.PlayerData;
import org.bukkit.GameMode;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerMoveEvent;

public class LagChecks {

    private final AvAAntiCheat plugin;

    public LagChecks(AvAAntiCheat plugin) {
        this.plugin = plugin;
    }

    private boolean active(Player player) {
        if (!plugin.isCheckFakeLagEnabled()) return false;
        int mode = plugin.getCurrentAntiCheatMode();
        if (mode != 1 && mode != 3) return false;
        if (plugin.shouldBypassChecks(player)) return false;
        GameMode gameMode = player.getGameMode();
        return gameMode == GameMode.SURVIVAL || gameMode == GameMode.ADVENTURE;
    }

    public void onMove(PlayerMoveEvent event, PlayerData data) {
        Player player = event.getPlayer();
        if (!active(player)) return;

        long now = System.currentTimeMillis();
        long gap = now - data.lagLastMoveMs;
        double moved = event.getFrom().distance(event.getTo());
        double dy = event.getTo().getY() - event.getFrom().getY();

        if (data.lagLastMoveMs > 0 && gap > plugin.getLagGapMs()) {
        	
            if (moved > 2.0D) {
                report(player, data, "LagGap", "gap=" + gap + "ms move=" + fmt(moved));
            }
            if (gap > 1000L) {
                if (now - data.lagWindowStart > 10000L) {
                    data.lagWindowStart = now;
                    data.lagGapCount = 0;
                }
                if (++data.lagGapCount >= 3) {
                    report(player, data, "LagRepeat", "gaps=" + data.lagGapCount + " window=" + (now - data.lagWindowStart) + "ms");
                    data.lagGapCount = 0;
                }
            }
        }

        if (data.lagLastMoveMs > 0 && gap > plugin.getLagCombatGapMs() && data.lagDamageMs > 0
                && now - data.lagDamageMs < 1500L && moved > 1.5D) {
            report(player, data, "LagCombat", "gap=" + gap + "ms afterHit=" + (now - data.lagDamageMs) + "ms");
        }

        if (data.lagLastMoveMs > 0 && gap > 800L && Math.abs(dy) > 1.5D) {
            report(player, data, "LagVertical", "gap=" + gap + "ms dy=" + fmt(dy));
        }

        if (now - data.lagBurstStart > 1000L) {
            data.lagBurstStart = now;
            data.lagBurstCount = 0;
        }
        if (++data.lagBurstCount > plugin.getLagBurstPerSecond()) {
            report(player, data, "LagBurst", "packets=" + data.lagBurstCount);
            data.lagBurstCount = 0;
            data.lagBurstStart = now;
        }

        data.lagLastMoveMs = now;
    }

    private void report(Player player, PlayerData data, String check, String detail) {
        if (!plugin.isLagCheckEnabled(check)) return;
        long now = System.currentTimeMillis();
        plugin.logToFile(player.getName(), "LAG:" + check + " " + detail);
        plugin.debug("lag check " + check + " player=" + player.getName() + " " + detail);
        if (now - data.lagLastNotifyMs < plugin.getLagNotifyIntervalMs()) return;
        data.lagLastNotifyMs = now;
        plugin.notifyOperators(player.getName() + " network pattern: " + check + " (" + detail + ")");
    }

    private String fmt(double value) {
        return String.format(java.util.Locale.ROOT, "%.2f", value);
    }
}