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
 
/*
* TO-DO
* Fix issue #21 which is a duping glitch where a small dripleaf and update skipper allow players to exploit the server and dupe items
*/
 
package com.nolan.ava.checks;
 
import com.nolan.ava.AvAAntiCheat;
import com.nolan.ava.data.PlayerData;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.Bisected;
import org.bukkit.block.data.type.Dispenser;
import org.bukkit.block.data.type.SmallDripleaf;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockDispenseEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.event.block.BlockPlaceEvent;
 
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
 
 
public class DupeCheck {
 
    private final AvAAntiCheat plugin;
 
    /** Last time a blocked dispenser attempt was logged, per dispenser position (log spam guard). */
    private final Map<String, Long> dispenserLogTimes = new ConcurrentHashMap<>();
    private static final long DISPENSER_LOG_COOLDOWN_MS = 5000L;
 
    public DupeCheck(AvAAntiCheat plugin) {
        this.plugin = plugin;
    }
 
    public void checkInventoryClick(InventoryClickEvent event, PlayerData data) {
        if (!plugin.isCheckDupeEnabled()) return;
        if (!(event.getWhoClicked() instanceof Player player)) return;
        if (player.getGameMode().toString().contains("CREATIVE")
                || player.getGameMode().toString().contains("SPECTATOR")
                || data == null) return;

        long now = System.currentTimeMillis();
        if (now < data.inventoryResyncUntil) {
            event.setCancelled(true);
            return;
        }

        if (now - data.inventoryClickWindowStart >= 1000L) {
            data.inventoryClickWindowStart = now;
            data.inventoryClickCount = 0;
        }
        data.inventoryClickCount++;

        ItemStack cursor = event.getCursor();
        ItemStack current = event.getCurrentItem();
        boolean cursorInvalid = cursor != null && cursor.getType() != Material.AIR
                && (cursor.getAmount() < 1 || cursor.getAmount() > cursor.getMaxStackSize());
        boolean currentInvalid = current != null && current.getType() != Material.AIR
                && (current.getAmount() < 1 || current.getAmount() > current.getMaxStackSize());

        if (cursorInvalid || currentInvalid) {
            data.inventoryMismatchStreak++;
        } else {
            data.inventoryMismatchStreak = Math.max(0, data.inventoryMismatchStreak - 1);
        }

        boolean burst = data.inventoryClickCount > 80;
        if (burst || data.inventoryMismatchStreak >= 4) {
            event.setCancelled(true);
            plugin.logToFile(player.getName(), "CHECK:Dupe blocked inventory desync"
                    + " Clicks/s=" + data.inventoryClickCount
                    + " Mismatch=" + data.inventoryMismatchStreak);
            if (data.inventoryMismatchStreak >= 4) {
                data.dupeViolations++;
                if (plugin.getDupeSeverity() >= 6) {
                    plugin.punishPlayer(player, "item duplication", data.dupeViolations);
                }
            }
            data.inventoryMismatchStreak = 2;
            data.inventoryResyncUntil = now + 500L;
            player.updateInventory();
        }
    }
 
    public void checkInventoryClose(InventoryCloseEvent event, PlayerData data) {
        if (!plugin.isCheckDupeEnabled()) return;
 
        if (!(event.getPlayer() instanceof Player)) return;
        Player player = (Player) event.getPlayer();
        if (player.getGameMode().toString().contains("CREATIVE") || player.getGameMode().toString().contains("SPECTATOR")) {
            return;
        }
 
        // Soft resync only — do not kick for cursor items (legitimate vanilla state).
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            if (!player.isOnline()) return;
            player.updateInventory();
        }, 1L);
        if (data == null) return;
        data.inventoryResyncUntil = System.currentTimeMillis() + 750L;
        data.inventoryMismatchStreak = 0;
    }
 
    /**
     * Player bone-meal on a malformed small dripleaf (issue #21).
     *
     * The interaction is always cancelled when the plant is provably malformed (cancelling a
     * right-click does not consume the bone meal). A violation is only recorded if the plant is
     * STILL malformed two ticks later, so a plant caught mid-update by a piston, WorldEdit,
     * physics, etc. is never punished.
     *
     * @param data may be null (no punishment is applied then, the interaction is still blocked)
     */
    public void checkDripleafFertilize(PlayerInteractEvent event, PlayerData data) {
        if (!plugin.isCheckDupeEnabled()) return;
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK) return;
 
        final Block block = event.getClickedBlock();
        if (block == null || block.getType() != Material.SMALL_DRIPLEAF) return;
        if (!isBoneMeal(event.getItem())) return;
 
        final Player player = event.getPlayer();
        if (player.getGameMode().toString().contains("CREATIVE") || player.getGameMode().toString().contains("SPECTATOR")) {
            return;
        }
        if (player.getEyeLocation().distance(block.getLocation().add(0.5, 0.5, 0.5)) > 6.5) return;
        if (!isMalformedDripleaf(block)) return;
 
        event.setCancelled(true);
 
        if (data == null) return;
 
        long now = System.currentTimeMillis();
        if (now - data.lastDupeSuspicionTime < 250L) return; // both hands fire the event
        data.lastDupeSuspicionTime = now;
 
        final String where = block.getWorld().getName() + "," + block.getX() + "," + block.getY() + "," + block.getZ();
        plugin.logToFile(player.getName(), "CHECK:Dupe blocked bone-meal on malformed small dripleaf at " + where);
 
        if (plugin.getDupeSeverity() <= 2) return;
 
        // Confirm the bad state is persistent before counting a violation.
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            if (!player.isOnline()) return;
            if (!isMalformedDripleaf(block)) return; // was transient
            PlayerData current = plugin.getPlayerData(player.getUniqueId());
            if (current == null) return;
            current.dupeViolations++;
            plugin.punishPlayer(player, "item duplication", current.dupeViolations);
        }, 2L);
    }
 
    /**
     * Dispenser bone-meal into a malformed small dripleaf.
     *
     * Cancelling BlockDispenseEvent makes the server restore the item to the dispenser (bone meal
     * is not consumed and nothing is dropped). A powered dispenser only fires once per redstone
     * pulse, so the cancel cannot loop by itself; a clock will just retry each pulse, which is why
     * logging is rate-limited per dispenser. No player is punished here (no actor is known).
     */
    public void checkDripleafDispense(BlockDispenseEvent event) {
        if (!plugin.isCheckDupeEnabled()) return;
        if (!isBoneMeal(event.getItem())) return;
 
        Block dispenser = event.getBlock();
        if (!(dispenser.getBlockData() instanceof Dispenser)) return;
 
        Block target = dispenser.getRelative(((Dispenser) dispenser.getBlockData()).getFacing());
        if (target.getType() != Material.SMALL_DRIPLEAF) return;
        if (!isMalformedDripleaf(target)) return;
 
        event.setCancelled(true);
 
        String key = dispenser.getWorld().getName() + "," + dispenser.getX() + "," + dispenser.getY() + "," + dispenser.getZ();
        long now = System.currentTimeMillis();
        Long last = dispenserLogTimes.get(key);
        if (last != null && now - last < DISPENSER_LOG_COOLDOWN_MS) return;
        if (dispenserLogTimes.size() > 256) {
            dispenserLogTimes.values().removeIf(t -> now - t > DISPENSER_LOG_COOLDOWN_MS);
        }
        dispenserLogTimes.put(key, now);
 
        plugin.logToFile("dispenser@" + key,
                "CHECK:Dupe blocked dispenser bone-meal on malformed small dripleaf at "
                        + target.getX() + "," + target.getY() + "," + target.getZ());
    }
 
    /**
     * True only when the block is a small dripleaf half whose required partner is provably missing.
     *
     * Vanilla pairs are strictly (LOWER at y, UPPER at y+1). Bone meal on an UPPER half acts on the
     * block below it, and on a LOWER half overwrites the block above it, which is what the
     * update-skipper dupe abuses. So the rule is exactly:
     *   UPPER needs a SMALL_DRIPLEAF LOWER directly below,
     *   LOWER needs a SMALL_DRIPLEAF UPPER directly above.
     * Facing and waterlogging are NOT compared: vanilla does not require them to match, so
     * comparing them would flag legitimate plants.
     *
     * Returns false (not provable) when the partner position is outside the world's height range
     * or its chunk is not loaded, instead of guessing.
     */
    private boolean isMalformedDripleaf(Block block) {
        if (block.getType() != Material.SMALL_DRIPLEAF) return false;
        if (!(block.getBlockData() instanceof SmallDripleaf)) return false;
 
        SmallDripleaf self = (SmallDripleaf) block.getBlockData();
        boolean isTop = self.getHalf() == Bisected.Half.TOP;
        int partnerY = block.getY() + (isTop ? -1 : 1);
 
        if (partnerY < block.getWorld().getMinHeight() || partnerY >= block.getWorld().getMaxHeight()) return false;
        if (!block.getWorld().isChunkLoaded(block.getX() >> 4, block.getZ() >> 4)) return false;
 
        Block partner = block.getRelative(isTop ? BlockFace.DOWN : BlockFace.UP);
        if (partner.getType() != Material.SMALL_DRIPLEAF) return true;
        if (!(partner.getBlockData() instanceof SmallDripleaf)) return true;
 
        Bisected.Half expected = isTop ? Bisected.Half.BOTTOM : Bisected.Half.TOP;
        return ((SmallDripleaf) partner.getBlockData()).getHalf() != expected;
    }
 
    private boolean isBoneMeal(ItemStack item) {
        return item != null && item.getType() == Material.BONE_MEAL;
    }

    public void checkInventoryDrag(InventoryDragEvent event, PlayerData data) {
        if (!plugin.isCheckDupeEnabled() || data == null) return;
        if (!(event.getWhoClicked() instanceof Player player)) return;
        if (player.getGameMode().toString().contains("CREATIVE")
                || player.getGameMode().toString().contains("SPECTATOR")) return;

        long now = System.currentTimeMillis();
        if (now < data.inventoryResyncUntil) {
            event.setCancelled(true);
            return;
        }
        if (now - data.inventoryDragWindowStart >= 1000L) {
            data.inventoryDragWindowStart = now;
            data.inventoryDragCount = 0;
        }
        data.inventoryDragCount++;

        ItemStack oldCursor = event.getOldCursor();
        boolean invalidCursor = oldCursor != null && oldCursor.getType() != Material.AIR
                && (oldCursor.getAmount() < 1 || oldCursor.getAmount() > oldCursor.getMaxStackSize());
        if (invalidCursor || data.inventoryDragCount > 60) {
            event.setCancelled(true);
            data.inventoryMismatchStreak++;
            data.inventoryResyncUntil = now + 750L;
            player.updateInventory();
            plugin.logToFile(player.getName(), "CHECK:Dupe blocked inventory drag desync"
                    + " Drags/s=" + data.inventoryDragCount
                    + " Mismatch=" + data.inventoryMismatchStreak);
        }
    }

    public void checkItemDrop(PlayerDropItemEvent event, PlayerData data) {
        if (!plugin.isCheckDupeEnabled() || data == null) return;
        Player player = event.getPlayer();
        ItemStack item = event.getItemDrop().getItemStack();
        if (item == null || item.getType() == Material.AIR) return;
        if (item.getAmount() < 1 || item.getAmount() > item.getMaxStackSize()) {
            event.setCancelled(true);
            data.itemDropMismatchStreak++;
            data.inventoryResyncUntil = System.currentTimeMillis() + 750L;
            player.updateInventory();
            plugin.logToFile(player.getName(), "CHECK:Dupe blocked invalid dropped stack");
        } else {
            data.itemDropMismatchStreak = Math.max(0, data.itemDropMismatchStreak - 1);
        }
    }

    public void checkItemPickup(EntityPickupItemEvent event) {
        if (!plugin.isCheckDupeEnabled()) return;
        if (!(event.getEntity() instanceof Player player)) return;
        ItemStack item = event.getItem().getItemStack();
        if (item == null || item.getType() == Material.AIR) return;
        if (item.getAmount() < 1 || item.getAmount() > item.getMaxStackSize()) {
            event.setCancelled(true);
            player.updateInventory();
            plugin.logToFile(player.getName(), "CHECK:Dupe blocked invalid picked-up stack");
        }
    }

    public void checkDripleafPlace(BlockPlaceEvent event, PlayerData data) {
        if (!plugin.isCheckDupeEnabled()) return;
        Block block = event.getBlock();
        if (block.getType() != Material.SMALL_DRIPLEAF) return;
        if (!(block.getBlockData() instanceof SmallDripleaf dripleaf)) return;
        if (dripleaf.getHalf() != Bisected.Half.TOP) return;

        Block partner = block.getRelative(BlockFace.DOWN);
        if (partner.getType() == Material.SMALL_DRIPLEAF
                && partner.getBlockData() instanceof SmallDripleaf lower
                && lower.getHalf() == Bisected.Half.BOTTOM) return;

        event.setCancelled(true);
        if (data == null) return;
        data.inventoryResyncUntil = System.currentTimeMillis() + 500L;
        data.dupeViolations++;
        plugin.logToFile(event.getPlayer().getName(),
                "CHECK:Dupe blocked malformed small dripleaf placement");
        if (plugin.getDupeSeverity() >= 6) {
            plugin.punishPlayer(event.getPlayer(), "item duplication", data.dupeViolations);
        }
    }
}
