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
import com.nolan.ava.util.BlockUtils;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.entity.EntityShootBowEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemHeldEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerVelocityEvent;
import org.bukkit.event.server.TabCompleteEvent;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

import java.util.Locale;

public class ExtraChecks {

    

    private final AvAAntiCheat plugin;

    public ExtraChecks(AvAAntiCheat plugin) {
        this.plugin = plugin;
    }

    private boolean active(Player player) {
        if (!plugin.isCheckExtraEnabled()) return false;
        int mode = plugin.getCurrentAntiCheatMode();
        if (mode != 1 && mode != 3) return false;
        if (plugin.shouldBypassChecks(player)) return false;
        GameMode gameMode = player.getGameMode();
        return gameMode == GameMode.SURVIVAL || gameMode == GameMode.ADVENTURE;
    }

    private boolean stable(Player player, PlayerData data) {
        if (data.isTeleportExempt()) return false;
        if (System.currentTimeMillis() < data.velocityExemptUntil) return false;
        if (data.isRiptiding || data.isWindBursting) return false;
        if (player.isInsideVehicle()) return false;
        if (player.getAllowFlight()) return false;
        if (player.getPotionEffect(PotionEffectType.LEVITATION) != null) return false;
        if (player.getPotionEffect(PotionEffectType.SLOW_FALLING) != null) return false;
        return player.getPotionEffect(PotionEffectType.DOLPHINS_GRACE) == null;
    }

    private void flag(Player player, PlayerData data, String check, String detail) {
        if (!plugin.isExtraCheckEnabled(check)) return;
        long now = System.currentTimeMillis();
        Long last = data.extraFlagTimes.get(check);
        if (last != null && now - last < plugin.getExtraFlagCooldownMs()) return;
        data.extraFlagTimes.put(check, now);

        int vl = data.extraViolations.merge(check, 1, Integer::sum);
        plugin.logToFile(player.getName(), "CHECK:" + check + " VIO=" + vl + (detail.isEmpty() ? "" : " " + detail));
        plugin.debug("extra check " + check + " player=" + player.getName() + " vl=" + vl + " " + detail);
        if (vl >= plugin.getExtraViolationLimit()) {
            plugin.punishPlayer(player, check, vl);
            data.extraViolations.put(check, 0);
        }
    }

    private boolean streak(PlayerData data, String key, int need) {
        int count = data.extraStreaks.merge(key, 1, Integer::sum);
        if (count >= need) {
            data.extraStreaks.put(key, 0);
            return true;
        }
        return false;
    }

    private void clear(PlayerData data, String key) {
        if (data.extraStreaks.containsKey(key)) data.extraStreaks.put(key, 0);
    }

    public void onMove(PlayerMoveEvent event, PlayerData data) {
        Player player = event.getPlayer();
        if (!active(player)) return;

        Location from = event.getFrom();
        Location to = event.getTo();
        if (to == null) return;

        double dx = to.getX() - from.getX();
        double dy = to.getY() - from.getY();
        double dz = to.getZ() - from.getZ();

        if (Double.isNaN(dx) || Double.isNaN(dy) || Double.isNaN(dz)
                || Double.isInfinite(dx) || Double.isInfinite(dy) || Double.isInfinite(dz)
                || Math.abs(to.getY()) > 3.2E7D) {
            flag(player, data, "BadPosition", "y=" + to.getY());
            event.setTo(from);
            return;
        }
        if (Float.isNaN(to.getYaw()) || Float.isNaN(to.getPitch()) || Math.abs(to.getPitch()) > 90.5F) {
            flag(player, data, "BadRotation", "pitch=" + to.getPitch());
            return;
        }

        long now = System.currentTimeMillis();
        decay(data, now);
        if (dx != 0.0D || dy != 0.0D || dz != 0.0D) timer(player, data, now);

        double horiz = Math.hypot(dx, dz);

        if (player.isGliding()) {
            if (dy >= -0.02D && horiz < 0.06D) {
                if (++data.extraGlideTicks > 40) {
                    flag(player, data, "ElytraHover", "ticks=" + data.extraGlideTicks);
                    data.extraGlideTicks = 0;
                }
            } else if (data.extraGlideTicks > 0) {
                data.extraGlideTicks--;
            }
            return;
        }

        if (!stable(player, data)) return;

        boolean ground = MovementChecks.isServerOnGround(player);
        boolean water = BlockUtils.isInWater(player);
        boolean lava = BlockUtils.isInLava(player);
        Block feet = to.getBlock();
        Block below = belowBlock(to);

        if (water && !ground && Math.abs(dy) < 0.02D && horiz > 0.15D) {
            if (++data.extraWaterTicks > 14) {
                flag(player, data, "WaterWalk", "h=" + round(horiz));
                data.extraWaterTicks = 7;
            }
        } else if (data.extraWaterTicks > 0) {
            data.extraWaterTicks--;
        }

        if (feet.getType() == Material.COBWEB || below.getType() == Material.COBWEB) {
            if (horiz > 0.3D && streak(data, "web", 3)) flag(player, data, "NoWeb", "h=" + round(horiz));
        } else {
            clear(data, "web");
        }

        if (climbable(feet) || climbable(below)) {
            if (dy > 0.26D && streak(data, "ladder", 4)) flag(player, data, "FastLadder", "dy=" + round(dy));
        } else {
            clear(data, "ladder");
        }

        if (ground && dy > 0.61D && !player.isInsideVehicle() && streak(data, "step", 2)) {
            flag(player, data, "Step", "dy=" + round(dy));
        } else if (!ground || dy <= 0.61D) {
            clear(data, "step");
        }

        boolean bounce = below.getType() == Material.SLIME_BLOCK || feet.getType() == Material.SLIME_BLOCK
                || below.getType() == Material.HONEY_BLOCK || below.getType().name().endsWith("_BED");

        if (!ground && dy > 0.5D && !bounce && player.getPotionEffect(PotionEffectType.JUMP_BOOST) == null
                && !water && !lava && !climbable(feet) && streak(data, "highjump", 2)) {
            flag(player, data, "HighJump", "dy=" + round(dy));
        } else if (ground || dy <= 0.5D) {
            clear(data, "highjump");
        }

        if (!ground && !water && !lava && Math.abs(dy) < 0.005D
                && player.getVelocity().lengthSquared() < 0.01D && player.getFallDistance() > 0.5F) {
            if (++data.extraHoverTicks > 30) {
                flag(player, data, "Hover", "ticks=" + data.extraHoverTicks);
                data.extraHoverTicks = 0;
            }
        } else if (data.extraHoverTicks > 0) {
            data.extraHoverTicks--;
        }

        if (dy < -4.0D && !water && !lava && streak(data, "fastfall", 2)) {
            flag(player, data, "FastFall", "dy=" + round(dy));
        } else if (dy >= -4.0D) {
            clear(data, "fastfall");
        }

        if (!ground && dy > 0.33D && player.getFallDistance() > 1.2F
                && !water && !lava && !bounce && !climbable(feet) && !climbable(below)
                && player.getPotionEffect(PotionEffectType.JUMP_BOOST) == null && streak(data, "airjump", 2)) {
            flag(player, data, "AirJump", "dy=" + round(dy));
        } else if (ground || dy <= 0.33D) {
            clear(data, "airjump");
        }

        PotionEffect jump = player.getPotionEffect(PotionEffectType.JUMP_BOOST);
        if (jump != null && dy > 0.42D + jump.getAmplifier() * 0.12D) {
            flag(player, data, "JumpBoost", "amp=" + jump.getAmplifier() + " dy=" + round(dy));
        }

        PotionEffect speed = player.getPotionEffect(PotionEffectType.SPEED);
        if (BlockUtils.isOnIce(player) && horiz > 0.9D && speed == null && streak(data, "ice", 4)) {
            flag(player, data, "IceAccel", "h=" + round(horiz));
        } else if (!BlockUtils.isOnIce(player) || horiz <= 0.9D) {
            clear(data, "ice");
        }

        if (player.isSneaking() && !ground && horiz > 0.42D && streak(data, "sneak", 5)) {
            flag(player, data, "SneakSpeed", "h=" + round(horiz));
        } else if (!player.isSneaking() || ground || horiz <= 0.42D) {
            clear(data, "sneak");
        }

        if (player.isSprinting() && !ground && horiz > 0.5D && speed == null && !water
                && streak(data, "sprint", 4)) {
            flag(player, data, "SprintGain", "h=" + round(horiz));
        } else if (ground || horiz <= 0.5D) {
            clear(data, "sprint");
        }

        double moved = from.distance(to);
        if (moved > 8.0D) {
            flag(player, data, "DistanceJump", "d=" + round(moved));
        }

        if (Math.abs(dy) > 2.0D && !ground && !water && streak(data, "vsnap", 2)) {
            flag(player, data, "VerticalSnap", "dy=" + round(dy));
        } else if (ground || Math.abs(dy) <= 2.0D) {
            clear(data, "vsnap");
        }

        if (!ground && dy < -0.4D && player.getFallDistance() < 0.5F && !water && !lava) {
            if (++data.extraFallTicks > 18) {
                flag(player, data, "FallReset", "ticks=" + data.extraFallTicks);
                data.extraFallTicks = 0;
            }
        } else if (data.extraFallTicks > 0) {
            data.extraFallTicks--;
        }

        if (BlockUtils.isOnIce(player) && dy > 0.55D && jump == null && speed == null && streak(data, "icejump", 2)) {
            flag(player, data, "IceJump", "dy=" + round(dy));
        } else if (dy <= 0.55D || ground) {
            clear(data, "icejump");
        }

        if (!ground && !water && !lava && dy > 0.2D && player.getVelocity().getY() > 0.35D
                && !bounce && !climbable(below) && streak(data, "boost", 3)) {
            flag(player, data, "EntityBoost", "vy=" + round(player.getVelocity().getY()));
        } else if (ground || dy <= 0.2D) {
            clear(data, "boost");
        }

        if (water && dy > 0.55D && streak(data, "waterjump", 2)) {
            flag(player, data, "WaterJump", "dy=" + round(dy));
        } else if (!water || dy <= 0.55D) {
            clear(data, "waterjump");
        }

        if (!ground && horiz > 0.0D && dy == 0.0D && !water && player.getFallDistance() > 0.8F) {
            if (++data.extraStillTicks > 30) {
                flag(player, data, "AirStill", "ticks=" + data.extraStillTicks);
                data.extraStillTicks = 0;
            }
        } else if (data.extraStillTicks > 0) {
            data.extraStillTicks--;
        }

        if (player.isSprinting() && player.isSneaking() && streak(data, "sneaksprint", 6)) {
            flag(player, data, "SneakSprint", "h=" + round(horiz));
        } else if (!player.isSneaking()) {
            clear(data, "sneaksprint");
        }
    }

    public void onAttack(Player player, Entity victim, PlayerData data) {
        if (!active(player)) return;
        long now = System.currentTimeMillis();

        Location eye = player.getEyeLocation();
        double distance = eye.distance(victim.getLocation());

        long gap = now - data.extraLastAttackMs;
        if (data.extraLastAttackMs > 0 && gap < 40L && ++data.extraBurstHits > 2) {
            flag(player, data, "BurstHit", "gap=" + gap);
        } else if (gap >= 40L) {
            data.extraBurstHits = 0;
        }

        if (data.extraLastAttackMs > 0 && gap < 1000L) {
            data.extraAttackWindow++;
        } else {
            data.extraAttackWindow = 1;
        }
        if (data.extraAttackWindow > 18) {
            flag(player, data, "HitRate", "rate=" + data.extraAttackWindow);
            data.extraAttackWindow = 0;
        }
        data.extraLastAttackMs = now;

        if (data.lastSwingTime > 0 && now - data.lastSwingTime > 600L && distance < 5.0D) {
            flag(player, data, "NoSwing", "gap=" + (now - data.lastSwingTime));
        }

        double yaw = eye.getYaw();
        double pitch = eye.getPitch();
        double yawDelta = Math.abs(wrap(yaw - data.extraLastYaw));

        if (data.extraHasAim && yawDelta > 165.0D) {
            flag(player, data, "RotationSnap", "delta=" + round(yawDelta));
        }

        Vector look = eye.getDirection();
        Location target = victim.getLocation().add(0.0D, Math.min(victim.getHeight(), 2.0D) * 0.5D, 0.0D);
        Vector toTarget = target.toVector().subtract(eye.toVector());
        double angle = 180.0D;
        if (toTarget.lengthSquared() > 0.0001D && look.lengthSquared() > 0.0001D) {
            angle = Math.toDegrees(Math.acos(Math.max(-1.0D, Math.min(1.0D,
                    look.normalize().dot(toTarget.normalize())))));
        }

        if (angle < 0.55D) {
            if (++data.extraPerfectAim > 22) {
                flag(player, data, "PerfectAim", "angle=" + round(angle));
                data.extraPerfectAim = 0;
            }
        } else {
            data.extraPerfectAim = 0;
        }

        if (angle > 150.0D && distance > 1.5D) {
            flag(player, data, "HitBehind", "angle=" + round(angle));
        }

        if (pitch > 88.0F && streak(data, "lookdown", 3)) {
            flag(player, data, "LookDownHit", "pitch=" + round(pitch));
        } else if (pitch <= 88.0F) {
            clear(data, "lookdown");
        }

        if (data.extraLastTargetId != null && !data.extraLastTargetId.equals(victim.getUniqueId())) {
            long switchGap = now - data.extraLastTargetSwitchMs;
            if (switchGap < 70L && ++data.extraTargetSwitch > 5) {
                flag(player, data, "TargetSwitch", "gap=" + switchGap);
            } else if (switchGap >= 70L) {
                data.extraTargetSwitch = 0;
            }
            data.extraLastTargetSwitchMs = now;
        }
        data.extraLastTargetId = victim.getUniqueId();

        Material held = player.getInventory().getItemInMainHand().getType();
        boolean consumable = held.isEdible() || held == Material.POTION || held == Material.MILK_BUCKET;
        if (consumable && player.isHandRaised() && ++data.extraUseAttack > 3) {
            flag(player, data, "UseAttack", held.name());
        } else if (!consumable || !player.isHandRaised()) {
            data.extraUseAttack = 0;
        }

        if (data.extraHasAim && yawDelta < 0.001D && Math.abs(pitch - data.extraLastPitch) < 0.001D) {
            if (++data.extraLockedAim > 25) {
                flag(player, data, "LockedAim", "hits=" + data.extraLockedAim);
                data.extraLockedAim = 0;
            }
        } else {
            data.extraLockedAim = 0;
        }

        if (victim.getHeight() <= 2.0D) {
            double vertical = Math.abs(victim.getLocation().getY() - eye.getY());
            if (vertical > 5.0D) flag(player, data, "ReachVertical", "v=" + round(vertical));
        }

        data.extraLastYaw = yaw;
        data.extraLastPitch = pitch;
        data.extraHasAim = true;
    }

    public void onSwing(Player player, PlayerData data) {
        if (!active(player)) return;

        long now = System.currentTimeMillis();
        if (now - data.extraLastSwingMs > 1000L) {
            data.extraLastSwingMs = now;
            data.extraSwingBurst = 0;
        }
        if (++data.extraSwingBurst > 24) {
            flag(player, data, "SwingSpam", "swings=" + data.extraSwingBurst);
            data.extraSwingBurst = 0;
        }
    }

    public void onShootBow(EntityShootBowEvent event, PlayerData data) {
        if (!(event.getEntity() instanceof Player)) return;
        Player player = (Player) event.getEntity();
        if (!active(player)) return;

        long now = System.currentTimeMillis();
        if (data.extraLastBowMs > 0 && now - data.extraLastBowMs < 200L) {
            flag(player, data, "FastBow", "gap=" + (now - data.extraLastBowMs));
        }
        if (event.getForce() < 0.15F && data.extraLastBowForce < 0.15F) {
            flag(player, data, "WeakBow", "force=" + round(event.getForce()));
        }
        data.extraLastBowMs = now;
        data.extraLastBowForce = event.getForce();
    }

    public void onInventoryClick(InventoryClickEvent event, PlayerData data) {
        if (!(event.getWhoClicked() instanceof Player)) return;
        Player player = (Player) event.getWhoClicked();
        if (!active(player)) return;

        if (event.getView().getTopInventory().getHolder() instanceof Player) return;

        long now = System.currentTimeMillis();
        if (now - data.extraLastClickMs > 1000L) {
            data.extraLastClickMs = now;
            data.extraClickBurst = 0;
        }
        if (++data.extraClickBurst > 18) {
            flag(player, data, "ChestSteal", "clicks=" + data.extraClickBurst);
            data.extraClickBurst = 0;
        }
    }

    public void onDrop(PlayerDropItemEvent event, PlayerData data) {
        Player player = event.getPlayer();
        if (!active(player)) return;

        long now = System.currentTimeMillis();
        if (now - data.extraLastDropMs > 1000L) {
            data.extraLastDropMs = now;
            data.extraDropBurst = 0;
        }
        if (++data.extraDropBurst > 9) {
            flag(player, data, "DropSpam", "drops=" + data.extraDropBurst);
            data.extraDropBurst = 0;
        }
    }

    public void onBlockBreak(BlockBreakEvent event, PlayerData data) {
        Player player = event.getPlayer();
        if (!active(player)) return;

        long now = System.currentTimeMillis();
        if (now - data.extraLastBreakMs > 1000L) {
            data.extraLastBreakMs = now;
            data.extraBreakBurst = 0;
        }
        if (++data.extraBreakBurst > 16) {
            flag(player, data, "Nuker", "breaks=" + data.extraBreakBurst);
            data.extraBreakBurst = 0;
        }

        double dist = player.getEyeLocation().distance(event.getBlock().getLocation().add(0.5D, 0.5D, 0.5D));
        if (dist > 6.5D) {
            flag(player, data, "FarBreak", "d=" + round(dist));
        }
    }

    public void onInteract(PlayerInteractEvent event, PlayerData data) {
        Player player = event.getPlayer();
        if (!active(player)) return;

        long now = System.currentTimeMillis();
        if (now - data.extraLastUseMs > 1000L) {
            data.extraLastUseMs = now;
            data.extraUseBurst = 0;
        }
        if (++data.extraUseBurst > 14) {
            flag(player, data, "UseSpam", "uses=" + data.extraUseBurst);
            data.extraUseBurst = 0;
        }

        Block clicked = event.getClickedBlock();
        if (clicked != null) {
            double dist = player.getEyeLocation().distance(clicked.getLocation().add(0.5D, 0.5D, 0.5D));
            if (dist > 5.5D) {
                flag(player, data, "GhostHand", "d=" + round(dist));
            }
        }
    }

    public void onItemHeld(PlayerItemHeldEvent event, PlayerData data) {
        Player player = event.getPlayer();
        if (!active(player)) return;

        long now = System.currentTimeMillis();
        if (now - data.extraLastHeldMs > 1000L) {
            data.extraLastHeldMs = now;
            data.extraHeldBurst = 0;
        }
        if (++data.extraHeldBurst > 15) {
            flag(player, data, "SlotSpam", "switches=" + data.extraHeldBurst);
            data.extraHeldBurst = 0;
        }
    }

    public void onCommand(Player player, PlayerData data, String command) {
        if (!active(player)) return;

        long now = System.currentTimeMillis();
        if (now - data.extraLastCommandMs > 2000L) {
            data.extraLastCommandMs = now;
            data.extraCommandBurst = 0;
        }
        if (++data.extraCommandBurst > 8) {
            flag(player, data, "CommandSpam", "cmds=" + data.extraCommandBurst + " " + command);
            data.extraCommandBurst = 0;
        }
    }

    public void onTabComplete(TabCompleteEvent event, PlayerData data) {
        if (!(event.getSender() instanceof Player)) return;
        Player player = (Player) event.getSender();
        if (!active(player)) return;

        long now = System.currentTimeMillis();
        if (now - data.extraLastTabMs > 2000L) {
            data.extraLastTabMs = now;
            data.extraTabBurst = 0;
        }
        if (++data.extraTabBurst > 20) {
            flag(player, data, "TabSpam", "tabs=" + data.extraTabBurst);
            data.extraTabBurst = 0;
        }
    }

    public void onVelocity(PlayerVelocityEvent event, PlayerData data) {
        Player player = event.getPlayer();
        if (!active(player)) return;

        Vector velocity = event.getVelocity();
        if (velocity.lengthSquared() < 0.0004D && data.extraLastVelocity > 0.4D) {
            flag(player, data, "VelocityCancel", "was=" + round(data.extraLastVelocity));
        }
        data.extraLastVelocity = velocity.length();
    }

    public void onTeleport(Player player, PlayerData data) {
        if (!active(player)) return;

        long now = System.currentTimeMillis();
        if (now - data.extraLastTeleportMs > 1000L) {
            data.extraLastTeleportMs = now;
            data.extraTeleportBurst = 0;
        }
        if (++data.extraTeleportBurst > 8) {
            flag(player, data, "TeleportSpam", "tps=" + data.extraTeleportBurst);
            data.extraTeleportBurst = 0;
        }
    }

    public void onJoin(Player player, PlayerData data) {
        String name = player.getName();
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (c < 0x20 || c > 0x7E) {
                plugin.logToFile(name, "CHECK:NameChars invalid char at " + i);
                return;
            }
        }
    }

    private void timer(Player player, PlayerData data, long now) {
        if (now - data.extraTimerStart > 1000L) {
            data.extraTimerStart = now;
            data.extraTimerCount = 0;
            return;
        }
        if (++data.extraTimerCount > 32) {
            flag(player, data, "Timer", "moves=" + data.extraTimerCount);
            data.extraTimerCount = 0;
        }
    }

    private void decay(PlayerData data, long now) {
        if (now - data.extraLastDecay < plugin.getExtraDecayMs()) return;
        data.extraLastDecay = now;
        if (!data.extraViolations.isEmpty()) {
            data.extraViolations.replaceAll((key, value) -> value > 1 ? value - 1 : 0);
        }
    }

    private Block belowBlock(Location location) {
        return location.clone().subtract(0.0D, 0.12D, 0.0D).getBlock();
    }

    private boolean climbable(Block block) {
        Material type = block.getType();
        return type == Material.LADDER || type == Material.VINE || type == Material.SCAFFOLDING
                || type == Material.TWISTING_VINES || type == Material.TWISTING_VINES_PLANT
                || type == Material.WEEPING_VINES || type == Material.WEEPING_VINES_PLANT
                || type == Material.CAVE_VINES || type == Material.CAVE_VINES_PLANT;
    }

    private double wrap(double deg) {
        double d = deg % 360.0D;
        if (d > 180.0D) d -= 360.0D;
        if (d < -180.0D) d += 360.0D;
        return d;
    }

    private String round(double value) {
        return String.format(Locale.ROOT, "%.2f", value);
    }
}