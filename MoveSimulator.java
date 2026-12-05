/*
- Copyright 2025-2026 AvA-AntiCheat Contributers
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
import com.nolan.ava.util.PredictionUtils;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;

public class MoveSimulator {

    private static final double GRAVITY = 0.08;
    private static final double AIR_DRAG = 0.98;
    private static final double GROUND_DRAG = 0.54;
    private static final double WATER_DRAG = 0.8;
    private static final double LAVA_DRAG = 0.65;
    private static final double JUMP_BASE = 0.42;
    private static final double JUMP_MIN = 0.3;
    private static final double STEP_HEIGHT = 0.6;
    private static final double PLAYER_WIDTH = 0.6;
    private static final double PLAYER_HEIGHT = 1.8;
    private static final double EMA_ALPHA = 0.25;
    private static final double VERTICAL_THRESHOLD = 0.35;
    private static final double HORIZONTAL_THRESHOLD = 0.45;
    private static final int STREAK_TRIGGER = 8;
    private static final double SLIME_BOUNCE = 1.2;
    private static final double CARPET_FRICTION = 0.62;
    private static final double ICE_FRICTION = 0.98;
    private static final double PACKED_ICE_FRICTION = 0.95;
    private static final double BLUE_ICE_FRICTION = 0.93;
    private static final double SNOW_FRICTION = 0.72;
    private static final double STAIR_FRICTION = 0.58;
    private static final double SCAFFOLD_FACTOR = 0.75;
    private static final double SNEAK_FACTOR = 0.3;
    private static final double SPRINT_FACTOR = 1.3;
    private static final double WATER_BASE_FACTOR = 0.6;
    private static final double DOLPHIN_GRACE_BASE = 0.05;
    private static final double SPEED_POTION_BASE = 0.2;
    private static final double SLOW_POTION_BASE = 0.15;
    private static final double DEPTH_STRIDER_SCALE = 0.3;
    private static final double FROST_WALKER_SCALE = 0.15;
    private static final double SWIFT_SNEAK_SCALE = 0.15;
    private static final int PREDICTION_TICKS = 3;
    private static final double TICK_EPS = 1e-5;
    private static final long KA_MIN_ATTACK_DELAY = 80;
    private static final long KA_MAX_ATTACK_DELAY = 450;
    private static final double KA_MAX_ANGLE_DEG = 90.0;
    private static final int KA_STREAK_THRESHOLD = 6;

    private final AvAAntiCheat plugin;

    public MoveSimulator(AvAAntiCheat plugin) {
        this.plugin = plugin;
    }

    public boolean isEnabled() {
        return plugin.isCheckMoveSimulatorEnabled();
    }

    public void onPlayerMove(PlayerMoveEvent event, PlayerData data) {
        if (!isEnabled()) return;
        Player player = event.getPlayer();
        if (plugin.shouldBypassChecks(player)) return;
        if (plugin.getCurrentAntiCheatMode() == 0) return;
        if (player.getAllowFlight() || player.isFlying() || player.isGliding() || player.isInsideVehicle()
                || BlockUtils.isInLiquid(player) || player.hasPotionEffect(PotionEffectType.LEVITATION)
                || player.hasPotionEffect(PotionEffectType.SLOW_FALLING)) {
            resetState(data);
            return;
        }
        if (System.currentTimeMillis() < data.velocityExemptUntil) {
            Location to = event.getTo();
            if (to != null) {
                double obsDy = to.getY() - event.getFrom().getY();
                syncState(data, to, obsDy);
            }
            return;
        }

        Location from = event.getFrom();
        Location to = event.getTo();
        if (to == null) return;

        double obsDx = to.getX() - from.getX();
        double obsDy = to.getY() - from.getY();
        double obsDz = to.getZ() - from.getZ();
        double obsHorizontal = Math.hypot(obsDx, obsDz);

        if (!data.simInitialized) {
            syncState(data, to, obsDy);
            return;
        }

        boolean serverOnGround = MovementChecks.isServerOnGround(player);
        boolean inWater = BlockUtils.isInWater(player);
        boolean inLava = BlockUtils.isInLava(player);
        boolean onIce = BlockUtils.isOnIce(player);
        boolean onPackedIce = BlockUtils.isOnPackedIce(player);
        boolean onBlueIce = BlockUtils.isOnBlueIce(player);
        boolean onSlime = BlockUtils.isOnSlime(player);
        boolean onCarpet = BlockUtils.isOnCarpet(player);
        boolean onSnow = BlockUtils.isOnSnow(player);
        boolean onStair = BlockUtils.isOnStair(player);
        boolean onScaffolding = BlockUtils.isOnScaffolding(player);
        boolean onSoulSand = BlockUtils.isOnSoulSand(player);
        boolean onHoney = BlockUtils.isOnHoneyBlock(player);

        double gravity = GRAVITY;
        AttributeInstance gravityAttr = player.getAttribute(Attribute.GENERIC_GRAVITY);
        if (gravityAttr != null && gravityAttr.getValue() > 0) {
            gravity = gravityAttr.getValue();
        }

        double drag = AIR_DRAG;
        if (serverOnGround) drag = GROUND_DRAG;
        if (inWater) drag = WATER_DRAG;
        if (inLava) drag = LAVA_DRAG;
        if (onIce) drag *= ICE_FRICTION;
        if (onPackedIce) drag *= PACKED_ICE_FRICTION;
        if (onBlueIce) drag *= BLUE_ICE_FRICTION;
        if (onCarpet) drag *= CARPET_FRICTION;
        if (onSnow) drag *= SNOW_FRICTION;
        if (onStair) drag *= STAIR_FRICTION;
        if (onSlime) drag *= 1.25;
        if (onSoulSand) drag *= 0.4;
        if (onHoney) drag *= 0.35;

        double simVelY = data.simVelY;
        boolean jumpTriggered = false;
        if (data.wasOnGround && !serverOnGround && obsDy > 0.0) {
            double jump = JUMP_BASE;
            AttributeInstance jumpAttr = player.getAttribute(Attribute.GENERIC_JUMP_STRENGTH);
            if (jumpAttr != null) {
                jump = Math.max(JUMP_MIN, jumpAttr.getValue());
            }
            simVelY = jump;
            jumpTriggered = true;
        }
        if (onSlime && !jumpTriggered) {
            simVelY = Math.max(simVelY, SLIME_BOUNCE);
        }
        double expectedDy = (simVelY - gravity) * drag;

        double speedFactor = 1.0;
        PotionEffect speedEffect = player.getPotionEffect(PotionEffectType.SPEED);
        if (speedEffect != null) {
            speedFactor *= 1.0 + SPEED_POTION_BASE * (speedEffect.getAmplifier() + 1);
        }
        PotionEffect slowEffect = player.getPotionEffect(PotionEffectType.SLOWNESS);
        if (slowEffect != null) {
            speedFactor *= 1.0 - SLOW_POTION_BASE * (slowEffect.getAmplifier() + 1);
        }
        PotionEffect dolphinGrace = player.getPotionEffect(PotionEffectType.DOLPHINS_GRACE);
        if (dolphinGrace != null) {
            speedFactor *= 1.0 + DOLPHIN_GRACE_BASE * (dolphinGrace.getAmplifier() + 1);
        }

        ItemStack boots = player.getInventory().getBoots();
        if (boots != null && boots.hasItemMeta() && boots.getItemMeta().hasEnchants()) {
            int depthStrider = boots.getEnchantmentLevel(org.bukkit.enchantments.Enchantment.DEPTH_STRIDER);
            if (depthStrider > 0) {
                speedFactor *= 1.0 + DEPTH_STRIDER_SCALE * depthStrider;
            }
            int frostWalker = boots.getEnchantmentLevel(org.bukkit.enchantments.Enchantment.FROST_WALKER);
            if (frostWalker > 0) {
                speedFactor *= 1.0 + FROST_WALKER_SCALE * frostWalker;
            }
            int swiftSneak = boots.getEnchantmentLevel(org.bukkit.enchantments.Enchantment.SWIFT_SNEAK);
            if (swiftSneak > 0 && player.isSneaking()) {
                speedFactor *= 1.0 + SWIFT_SNEAK_SCALE * swiftSneak;
            }
        }

        if (player.isSneaking()) speedFactor *= SNEAK_FACTOR;
        if (player.isSprinting()) speedFactor *= SPRINT_FACTOR;
        if (inWater) speedFactor *= WATER_BASE_FACTOR;
        if (onScaffolding) speedFactor *= SCAFFOLD_FACTOR;
        if (onSoulSand) speedFactor *= 0.4;
        if (onHoney) speedFactor *= 0.5;

        double rawPredictedHorizontal = PredictionUtils.predictGroundSpeed(
                data.lastHorizontalDistance, data.averageHorizontalSpeed, data.horizontalSpeedVariance) * speedFactor;
        double attrCap = plugin.getBaseSpeedLimit();
        AttributeInstance moveAttr = player.getAttribute(Attribute.GENERIC_MOVEMENT_SPEED);
        if (moveAttr != null) {
            attrCap *= Math.max(0.5, Math.min(3.5, moveAttr.getValue() / 0.1));
        }
        double cappedHorizontal = Math.min(rawPredictedHorizontal, attrCap);

        boolean stepCandidate = serverOnGround && obsDy > 0 && obsDy <= STEP_HEIGHT;
        if (stepCandidate) {
            expectedDy = 0;
        }

        Vector predPos = new Vector(data.simX, data.simY, data.simZ);
        Vector vel = new Vector(obsDx, expectedDy, obsDz);
        boolean collisionBlocked = false;
        for (int tick = 0; tick < PREDICTION_TICKS; tick++) {
            double minX = predPos.getX();
            double minY = predPos.getY();
            double minZ = predPos.getZ();
            double maxX = minX + PLAYER_WIDTH;
            double maxY = minY + PLAYER_HEIGHT;
            double maxZ = minZ + PLAYER_WIDTH;
            BoundingBox box = new BoundingBox(minX, minY, minZ, maxX, maxY, maxZ);
            Block hit = findCollisionBlock(player, box);
            if (hit != null) {
                collisionBlocked = true;
                vel = resolveCollision(vel, hit, box);
                break;
            }
            predPos.add(vel);
            vel.setY((vel.getY() - gravity) * drag);
        }

        double verticalResidual = Math.abs(obsDy - expectedDy);
        double horizontalResidual = Math.max(0.0, obsHorizontal - cappedHorizontal);
        if (collisionBlocked) {
            horizontalResidual *= 0.4;
            verticalResidual *= 0.4;
        }

        data.simResidualAverage = PredictionUtils.exponentialMovingAverage(
                data.simResidualAverage, verticalResidual + horizontalResidual, EMA_ALPHA);

        if (verticalResidual > VERTICAL_THRESHOLD || horizontalResidual > HORIZONTAL_THRESHOLD) {
            data.simMismatchStreak++;
            if (data.simMismatchStreak >= STREAK_TRIGGER) {
                String msg = "EXPERIMENTAL MoveSimulator residual V=" + String.format("%.3f", verticalResidual)
                        + " H=" + String.format("%.3f", horizontalResidual)
                        + " avg=" + String.format("%.3f", data.simResidualAverage)
                        + " obsH=" + String.format("%.3f", obsHorizontal)
                        + " expectedDy=" + String.format("%.3f", expectedDy)
                        + " onGround=" + serverOnGround
                        + " sprint=" + player.isSprinting()
                        + " sneak=" + player.isSneaking()
                        + " collide=" + collisionBlocked
                        + " jump=" + jumpTriggered;
                plugin.logToFile(player.getName(), msg);
                if (!plugin.isExperimentalLogOnly()) {
                    player.sendMessage(plugin.getPrefix() + ChatColor.GRAY
                            + "[Experimental] Movement residual logged.");
                }
                data.simMismatchStreak = 0;
            }
        } else {
            data.simMismatchStreak = Math.max(0, data.simMismatchStreak - 1);
        }

        data.wasOnGround = serverOnGround;
        syncState(data, to, obsDy);
    }

    public void checkKillaura(Player player, PlayerData data, long attackTime, double yaw, double pitch) {
        if (!isEnabled() || plugin.shouldBypassChecks(player)) return;
        if (plugin.getCurrentAntiCheatMode() == 0) return;

        long delta = attackTime - data.kaLastAttackTime;
        double angleDiff = Math.abs(yaw - data.kaLastYaw);
        if (angleDiff > 180) angleDiff = 360 - angleDiff;

        boolean invalidTiming = delta < KA_MIN_ATTACK_DELAY || delta > KA_MAX_ATTACK_DELAY;
        boolean invalidAngle = angleDiff > KA_MAX_ANGLE_DEG;

        if (invalidTiming || invalidAngle) {
            data.kaViolationStreak++;
            if (data.kaViolationStreak >= KA_STREAK_THRESHOLD) {
                String log = "Killaura VIO | delta=" + delta + " angle=" + String.format("%.2f", angleDiff);
                plugin.logToFile(player.getName(), log);
                data.kaViolationStreak = 0;
            }
        } else {
            data.kaViolationStreak = Math.max(0, data.kaViolationStreak - 1);
        }

        data.kaLastAttackTime = attackTime;
        data.kaLastYaw = yaw;
        data.kaLastPitch = pitch;
    }

    private Block findCollisionBlock(Player player, BoundingBox box) {
        int minX = (int) Math.floor(box.getMinX());
        int minY = (int) Math.floor(box.getMinY());
        int minZ = (int) Math.floor(box.getMinZ());
        int maxX = (int) Math.floor(box.getMaxX());
        int maxY = (int) Math.floor(box.getMaxY());
        int maxZ = (int) Math.floor(box.getMaxZ());
        Location base = player.getLocation();
        for (int x = minX; x <= maxX; x++) {
            for (int y = minY; y <= maxY; y++) {
                for (int z = minZ; z <= maxZ; z++) {
                    Block b = base.getWorld().getBlockAt(x, y, z);
                    if (b.getType().isSolid() && b.getBoundingBox().overlaps(box)) {
                        return b;
                    }
                }
            }
        }
        return null;
    }

    private Vector resolveCollision(Vector vel, Block hit, BoundingBox box) {
        BoundingBox bBox = hit.getBoundingBox();
        if (box.getMaxX() > bBox.getMinX() && box.getMinX() < bBox.getMaxX()) {
            vel.setX(0);
        }
        if (box.getMaxY() > bBox.getMinY() && box.getMinY() < bBox.getMaxY()) {
            vel.setY(0);
        }
        if (box.getMaxZ() > bBox.getMinZ() && box.getMinZ() < bBox.getMaxZ()) {
            vel.setZ(0);
        }
        return vel;
    }

    private void syncState(PlayerData data, Location to, double dy) {
        data.simX = to.getX();
        data.simY = to.getY();
        data.simZ = to.getZ();
        data.simVelY = dy;
        data.simInitialized = true;
    }

    private void resetState(PlayerData data) {
        data.simInitialized = false;
        data.simMismatchStreak = 0;
        data.simVelY = 0.0;
        data.wasOnGround = false;
    }

    public void applyKnockbackHint(PlayerData data, Vector velocity) {
        if (!isEnabled() || data == null || velocity == null) return;
        data.simVelY = velocity.getY();
        data.simInitialized = true;
    }
}
