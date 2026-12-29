package com.nolan.ava.checks;

import com.nolan.ava.AvAAntiCheat;
import com.nolan.ava.data.PlayerData;
import com.nolan.ava.util.PingUtils;
import com.nolan.ava.util.PredictionUtils;
import com.nolan.ava.prediction.PredictionEngine;
import org.bukkit.ChatColor;
import org.bukkit.FluidCollisionMode;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

import java.util.UUID;
import java.util.concurrent.TimeUnit;

public class CombatChecks {

    private static final long MAX_SWING_DELAY_MS = 350;
    private static final long MIN_ATTACK_DELAY_MS = 100;
    private static final long MULTI_HIT_WINDOW_MS = 350;
    private static final double REACH_MAX_FOV_DEGREES = 70.0;
    private static final double SCAFFOLD_RAY_STEP = 0.125;
    private static final double SCAFFOLD_MAX_Y_OFFSET = 0.45;

    private final AvAAntiCheat plugin;

    public CombatChecks(AvAAntiCheat plugin) {
        this.plugin = plugin;
    }

    public void checkAttackSequence(Player player, PlayerData data) {
        if (!plugin.isCheckCombatEnabled()) return;
        if (plugin.getCurrentAntiCheatMode() != 1 && plugin.getCurrentAntiCheatMode() != 3) return;
        if (plugin.shouldBypassChecks(player)) return;

        long now = System.currentTimeMillis();
        long timeSinceSwing = now - data.lastSwingTime;
        long maxSwingDelay = Math.max(150, MAX_SWING_DELAY_MS + (5 - plugin.getCombatSeverity()) * 20L);
        int ping = PingUtils.getPlayerPing(player);
        maxSwingDelay += Math.min(150, ping / 2L);
        if (PingUtils.isGeyserPlayer(player)) {
            maxSwingDelay += 50;
        }

        if (timeSinceSwing > maxSwingDelay) {
            data.sequenceViolations++;
            plugin.logToFile(player.getName(), "CHECK:Sequence VIO=" + data.sequenceViolations
                    + " SinceSwing=" + timeSinceSwing + "ms Threshold=" + maxSwingDelay);
            if (data.sequenceViolations > plugin.getSequenceViolationLimit()) {
                plugin.punishPlayer(player, "Illegal Attack Sequence", data.sequenceViolations);
            } else {
                player.sendMessage(plugin.getPrefix() + ChatColor.YELLOW
                        + "Warning: Suspicious attack sequence detected. (Swing check failed)");
            }
        }
    }

    public void checkAttackSpeed(Player attacker, PlayerData data) {
        if (!plugin.isCheckCombatEnabled()) return;
        if (plugin.getCurrentAntiCheatMode() != 1 && plugin.getCurrentAntiCheatMode() != 3) return;
        if (plugin.shouldBypassChecks(attacker)) return;

        long currentTime = System.currentTimeMillis();
        long timeSinceLastAttack = currentTime - data.lastAttackTime;
        int ping = PingUtils.getPlayerPing(attacker);
        double serverTps = PingUtils.getServerTps();

        if (data.lastAttackTime > 0) {
            double intervalSeconds = timeSinceLastAttack / 1000.0;
            data.attackIntervalAverage = PredictionUtils.exponentialMovingAverage(data.attackIntervalAverage, intervalSeconds, 0.2);
            data.attackIntervalVariance = PredictionUtils.updateVariance(data.attackIntervalVariance, data.attackIntervalAverage, intervalSeconds, 0.2);

            double predictedInterval = PredictionUtils.predictAttackInterval(data.attackIntervalAverage, data.attackIntervalVariance);
            double severityFactor = Math.max(0.75, Math.min(1.25, 1.0 - (plugin.getCombatSeverity() - 5) * 0.05));
            double adaptiveDelay = Math.max(MIN_ATTACK_DELAY_MS / 1000.0, predictedInterval * severityFactor);
            adaptiveDelay += (ping > 250 ? 0.02 : 0.0);
            adaptiveDelay += (serverTps < 18.0 ? (18.0 - serverTps) * 0.005 : 0.0);
            if (PingUtils.isGeyserPlayer(attacker)) {
                adaptiveDelay += 0.03;
            }

            float cooldown = attacker.getAttackCooldown();
            boolean intervalTooFast = intervalSeconds < adaptiveDelay;
            boolean cooldownBoost = intervalTooFast && cooldown < 0.7f && intervalSeconds < 0.35;

            boolean isTooFast = intervalTooFast;
            double consistencyThreshold = 0.04 + (5 - plugin.getCombatSeverity()) * 0.01;
            boolean isConsistent = data.attackIntervalVariance < consistencyThreshold;
            int requiredSuspicion = Math.max(2, 4 - plugin.getCombatSeverity() / 3);

            if (isTooFast && isConsistent) {
                data.attackSpeedSuspicion += 2;
                if (cooldownBoost) data.attackSpeedSuspicion++;
            } else if (isTooFast) {
                data.attackSpeedSuspicion++;
            } else {
                data.attackSpeedSuspicion = Math.max(0, data.attackSpeedSuspicion - 1);
            }

            if (isTooFast && data.attackSpeedSuspicion > requiredSuspicion) {
                data.attackSpeedViolations++;
                plugin.logToFile(attacker.getName(), "CHECK:AttackSpeed (Predictive) VIO=" + data.attackSpeedViolations
                        + " Delay=" + timeSinceLastAttack + "ms Pred=" + String.format("%.3f", predictedInterval * 1000.0)
                        + "ms Var=" + String.format("%.4f", data.attackIntervalVariance)
                        + " CD=" + String.format("%.2f", cooldown)
                        + " Ping=" + ping + "ms TPS=" + String.format("%.2f", serverTps));
                if (data.attackSpeedViolations > plugin.getAttackSpeedViolationLimit()) {
                    if (currentTime - data.lastAttackSpeedViolationTime > TimeUnit.SECONDS.toMillis(5)) {
                        plugin.punishPlayer(attacker, "Attack Speed (Autoclicker)", data.attackSpeedViolations);
                        data.lastAttackSpeedViolationTime = currentTime;
                    }
                } else {
                    attacker.sendMessage(plugin.getPrefix() + ChatColor.RED + "Warning! Suspicious attack rhythm detected. ("
                            + data.attackSpeedViolations + "/" + plugin.getAttackSpeedViolationLimit() + ")");
                }
            } else if (data.attackSpeedViolations > 0 && timeSinceLastAttack > MIN_ATTACK_DELAY_MS * 2) {
                data.attackSpeedViolations = Math.max(0, data.attackSpeedViolations - 1);
            }
        }

        data.lastAttackTime = currentTime;
    }

    public void checkKillauraAngle(Player attacker, Entity victim, PlayerData data) {
        if (!plugin.isCheckCombatEnabled()) return;
        if (plugin.getCurrentAntiCheatMode() != 1 && plugin.getCurrentAntiCheatMode() != 3) return;
        if (plugin.shouldBypassChecks(attacker)) return;
        if (!(victim instanceof LivingEntity)) return;
        if (victim.equals(attacker)) return;
        if (PingUtils.isGeyserPlayer(attacker)) return;
        if (attacker.getGameMode() != GameMode.SURVIVAL && attacker.getGameMode() != GameMode.ADVENTURE) return;

        Location eye = attacker.getEyeLocation();
        Vector eyeVec = eye.toVector();
        BoundingBox box = victim.getBoundingBox();
        Vector closest = closestPointOnAABB(eyeVec, box);

        double distance = eyeVec.distance(closest);
        Vector toBox = closest.clone().subtract(eyeVec);
        if (toBox.lengthSquared() < 1.0E-6) return;

        Vector lookDir = eye.getDirection();
        if (lookDir.lengthSquared() < 1.0E-6) return;
        double dot = Math.max(-1.0, Math.min(1.0, lookDir.normalize().dot(toBox.normalize())));
        double angleToTarget = Math.toDegrees(Math.acos(dot));

        if (distance > 1.5 && angleToTarget > 70.0) {
            data.killauraAngleSuspicion++;
            plugin.logToFile(attacker.getName(), "CHECK:KillauraAim SUSP=" + data.killauraAngleSuspicion
                    + " Angle=" + String.format("%.2f", angleToTarget)
                    + " Dist=" + String.format("%.2f", distance));
            if (data.killauraAngleSuspicion >= 3) {
                data.killauraAngleViolations++;
                data.killauraAngleSuspicion = 0;
                plugin.punishPlayer(attacker, "Killaura (Aim)", data.killauraAngleViolations);
            }
        } else {
            data.killauraAngleSuspicion = Math.max(0, data.killauraAngleSuspicion - 1);
        }

        data.lastAttackAngle = angleToTarget;
        data.lastAttackAngleTime = System.currentTimeMillis();
    }

    public void checkMultiAngleAura(Player attacker, Entity victim, PlayerData data) {
        if (!plugin.isCheckCombatEnabled()) return;
        if (plugin.getCurrentAntiCheatMode() != 1 && plugin.getCurrentAntiCheatMode() != 3) return;
        if (plugin.shouldBypassChecks(attacker)) return;
        if (!(victim instanceof LivingEntity)) return;
        if (victim.equals(attacker)) return;
        if (PingUtils.isGeyserPlayer(attacker)) return;
        if (attacker.getGameMode() != GameMode.SURVIVAL && attacker.getGameMode() != GameMode.ADVENTURE) return;

        long now = System.currentTimeMillis();
        Location eye = attacker.getEyeLocation();
        Vector eyeVec = eye.toVector();
        Vector closest = closestPointOnAABB(eyeVec, victim.getBoundingBox());
        Vector toVictim = closest.clone().subtract(eyeVec);
        double distance = toVictim.length();
        if (distance <= 1.5) {
            data.multiAngleVictim = null;
            return;
        }

        Vector lookDir = eye.getDirection();
        double dot = Math.max(-1.0, Math.min(1.0, lookDir.normalize().dot(toVictim.clone().normalize())));
        double centered = Math.toDegrees(Math.acos(dot));
        if (centered > 8.0) {
            data.multiAngleVictim = null;
            return;
        }

        UUID targetId = victim.getUniqueId();
        if (data.multiAngleVictim != null && !data.multiAngleVictim.equals(targetId)
                && now - data.multiAngleTime < 80L && data.multiAngleVector != null) {
            Vector previous = data.multiAngleVector.clone().subtract(eyeVec);
            if (previous.lengthSquared() > 1.0E-6) {
                double dotBetween = Math.max(-1.0, Math.min(1.0,
                        previous.normalize().dot(toVictim.clone().normalize())));
                double between = Math.toDegrees(Math.acos(dotBetween));
                if (between > 150.0) {
                    data.multiAngleSuspicion++;
                    plugin.logToFile(attacker.getName(), "CHECK:KillauraMultiAim SUSP=" + data.multiAngleSuspicion
                            + " Angle=" + String.format("%.1f", between)
                            + " Window=" + (now - data.multiAngleTime) + "ms");
                    if (data.multiAngleSuspicion >= 2) {
                        data.multiAngleViolations++;
                        data.multiAngleSuspicion = 0;
                        plugin.punishPlayer(attacker, "Killaura (MultiAim)", data.multiAngleViolations);
                    }
                }
            }
        } else if (now - data.multiAngleTime > 400L) {
            data.multiAngleSuspicion = Math.max(0, data.multiAngleSuspicion - 1);
        }

        data.multiAngleVictim = targetId;
        data.multiAngleVector = closest.clone();
        data.multiAngleTime = now;
    }

    public void checkBlindHit(Player attacker, Entity victim, PlayerData data) {
        if (!plugin.isCheckCombatEnabled()) return;
        if (plugin.getCurrentAntiCheatMode() != 1 && plugin.getCurrentAntiCheatMode() != 3) return;
        if (plugin.shouldBypassChecks(attacker)) return;
        if (!(victim instanceof LivingEntity)) return;
        if (victim.equals(attacker)) return;
        if (PingUtils.isGeyserPlayer(attacker)) return;
        if (attacker.getGameMode() != GameMode.SURVIVAL && attacker.getGameMode() != GameMode.ADVENTURE) return;

        Location eye = attacker.getEyeLocation();
        Vector eyeVec = eye.toVector();
        Vector look = eye.getDirection();
        if (look.lengthSquared() < 1.0E-6) return;
        look.normalize();

        BoundingBox box = victim.getBoundingBox();
        Vector closest = closestPointOnAABB(eyeVec, box);
        Vector toBox = closest.clone().subtract(eyeVec);
        double distance = toBox.length();
        if (distance < 0.3) return;

        double dot = Math.max(-1.0, Math.min(1.0, look.dot(toBox.clone().normalize())));
        double angle = Math.toDegrees(Math.acos(dot));

        RayTraceResult boxHit = box.rayTrace(eyeVec, look, 64.0);
        double entry = boxHit != null ? eyeVec.distance(boxHit.getHitPosition()) : -1.0;

        boolean occluded = false;
        if (entry > 0.2) {
            RayTraceResult blockHit = attacker.getWorld().rayTraceBlocks(eye, look, entry - 0.05,
                    FluidCollisionMode.NEVER, true);
            if (blockHit != null && blockHit.getHitBlock() != null) {
                Material type = blockHit.getHitBlock().getType();
                occluded = type.isOccluding() && !partialBlock(type);
            }
        }

        if (angle > 120.0 && distance > 2.0) {
            if (++data.blindBehindStreak >= 2) {
                data.blindBehindStreak = 0;
                data.blindBehindViolations++;
                plugin.logToFile(attacker.getName(), "CHECK:BlindBehind VIO=" + data.blindBehindViolations
                        + " Angle=" + String.format("%.1f", angle) + " Dist=" + String.format("%.2f", distance));
                plugin.punishPlayer(attacker, "Killaura (BlindBehind)", data.blindBehindViolations);
            }
        } else {
            data.blindBehindStreak = 0;
        }

        if (occluded) {
            if (++data.blindWallStreak >= 3) {
                data.blindWallStreak = 0;
                data.blindWallViolations++;
                plugin.logToFile(attacker.getName(), "CHECK:BlindWall VIO=" + data.blindWallViolations
                        + " Entry=" + String.format("%.2f", entry));
                plugin.punishPlayer(attacker, "Killaura (BlindWall)", data.blindWallViolations);
            }
            if (occluded && distance > 4.0) {
                if (++data.blindFarStreak >= 2) {
                    data.blindFarStreak = 0;
                    data.blindFarViolations++;
                    plugin.logToFile(attacker.getName(), "CHECK:BlindWallFar VIO=" + data.blindFarViolations
                            + " Dist=" + String.format("%.2f", distance));
                    plugin.punishPlayer(attacker, "Killaura (BlindWallFar)", data.blindFarViolations);
                }
            } else {
                data.blindFarStreak = 0;
            }
            if (victim.getLocation().getY() + victim.getHeight() < eye.getY() - 1.2) {
                if (++data.blindFloorStreak >= 3) {
                    data.blindFloorStreak = 0;
                    data.blindFloorViolations++;
                    plugin.logToFile(attacker.getName(), "CHECK:BlindFloor VIO=" + data.blindFloorViolations
                            + " Drop=" + String.format("%.2f", eye.getY() - victim.getLocation().getY()));
                    plugin.punishPlayer(attacker, "Killaura (BlindFloor)", data.blindFloorViolations);
                }
            } else {
                data.blindFloorStreak = 0;
            }
        } else {
            data.blindWallStreak = 0;
            data.blindFarStreak = 0;
            data.blindFloorStreak = 0;
        }

        if (boxHit == null && distance < 3.0 && victim.getWidth() >= 0.6) {
            if (++data.blindWhiffStreak >= 3) {
                data.blindWhiffStreak = 0;
                data.blindWhiffViolations++;
                plugin.logToFile(attacker.getName(), "CHECK:BlindWhiff VIO=" + data.blindWhiffViolations
                        + " Dist=" + String.format("%.2f", distance));
                plugin.punishPlayer(attacker, "Killaura (BlindWhiff)", data.blindWhiffViolations);
            }
        } else {
            data.blindWhiffStreak = 0;
        }
    }

    private static boolean partialBlock(Material type) {
        String name = type.name();
        return name.contains("SLAB") || name.contains("STAIR") || name.contains("FENCE")
                || name.contains("PANE") || name.contains("DOOR") || name.contains("TRAPDOOR")
                || name.contains("GATE") || name.contains("LEAVES") || name.contains("COBWEB")
                || name.contains("SCAFFOLDING") || name.contains("CARPET") || name.contains("SNOW")
                || name.contains("WALL") || type == Material.LADDER || type == Material.VINE;
    }

    public void checkReachAndLos(Player attacker, Entity victim, PlayerData data) {
        if (!plugin.isCheckCombatEnabled()) return;
        if (plugin.getCurrentAntiCheatMode() != 1 && plugin.getCurrentAntiCheatMode() != 3) return;
        if (plugin.shouldBypassChecks(attacker)) return;
        if (!(victim instanceof LivingEntity)) return;

        Location eye = attacker.getEyeLocation();
        Vector eyeVec = eye.toVector();
        Vector closest = closestPointOnAABB(eyeVec, victim.getBoundingBox());
        double distEye = eyeVec.distance(closest);

        Vector toClosest = closest.clone().subtract(eyeVec);
        double angleDeg = 0.0;
        if (toClosest.lengthSquared() > 1.0E-6) {
            Vector look = eye.getDirection().normalize();
            Vector toward = toClosest.normalize();
            double dot = Math.max(-1.0, Math.min(1.0, look.dot(toward)));
            angleDeg = Math.toDegrees(Math.acos(dot));
        }

        double maxReach = 3.1;
        AttributeInstance reachAttr = attacker.getAttribute(Attribute.PLAYER_ENTITY_INTERACTION_RANGE);
        if (reachAttr != null) {
            maxReach = Math.max(3.0, reachAttr.getValue());
        }

        int ping = PingUtils.getPlayerPing(attacker);
        maxReach += Math.min(1.2, ping / 250.0);
        if (PingUtils.isGeyserPlayer(attacker)) {
            maxReach += 0.35;
        }
        maxReach += (5 - plugin.getCombatSeverity()) * 0.08;
        maxReach += PredictionEngine.getLagMargin(ping, PingUtils.getServerTps(), plugin.getCombatSeverity());

        // Apply prediction lag uncertainty
        double predictabilityMargin = Math.min(1.0, PredictionEngine.getPlayerPredictability(attacker) * 0.5);
        maxReach += predictabilityMargin;

        if (distEye > maxReach + 0.15 && angleDeg <= REACH_MAX_FOV_DEGREES) {
            data.reachViolations++;
            plugin.logToFile(attacker.getName(), "CHECK:Reach VIO=" + data.reachViolations
                    + " Dist=" + String.format("%.2f", distEye) + " Max=" + String.format("%.2f", maxReach)
                    + " Angle=" + String.format("%.1f", angleDeg)
                    + " Ping=" + ping + "ms");
            if (data.reachViolations > plugin.getReachViolationLimit()) {
                plugin.punishPlayer(attacker, "Reach", data.reachViolations);
            } else if (data.reachViolations >= 2) {
                attacker.sendMessage(plugin.getPrefix() + ChatColor.RED + "Warning! Suspicious reach. ("
                        + data.reachViolations + "/" + plugin.getReachViolationLimit() + ")");
            }
        } else if (data.reachViolations > 0) {
            data.reachViolations = Math.max(0, data.reachViolations - 1);
        }

        LivingEntity livingVictim = (LivingEntity) victim;
        Vector dir = livingVictim.getEyeLocation().toVector().subtract(eye.toVector());
        double losDist = dir.length();
        if (losDist < 0.2) return;
        dir.normalize();

        RayTraceResult blockHit = attacker.getWorld().rayTraceBlocks(eye, dir, losDist - 0.15,
                FluidCollisionMode.NEVER, true);
        if (blockHit != null && blockHit.getHitBlock() != null
                && blockHit.getHitBlock().getType().isOccluding()) {
            String name = blockHit.getHitBlock().getType().name();
            if (name.contains("SLAB") || name.contains("STAIR") || name.contains("FENCE")
                    || name.contains("WALL") || name.contains("PANE") || name.contains("DOOR")
                    || name.contains("TRAPDOOR") || name.contains("GATE")) {
                return;
            }
            data.reachViolations++;
            plugin.logToFile(attacker.getName(), "CHECK:LOS VIO=" + data.reachViolations
                    + " Block=" + blockHit.getHitBlock().getType().name()
                    + " Dist=" + String.format("%.2f", losDist));
            if (data.reachViolations > plugin.getLosViolationLimit()) {
                plugin.punishPlayer(attacker, "Hit Through Blocks (LOS)", data.reachViolations);
            }
        }
    }

    public void checkScaffold(Player player, PlayerData data) {
        if (!plugin.isCheckScaffoldEnabled()) return;
        if (plugin.getCurrentAntiCheatMode() != 1 && plugin.getCurrentAntiCheatMode() != 3) return;
        if (plugin.shouldBypassChecks(player)) return;

        long now = System.currentTimeMillis();
        Location loc = player.getLocation();
        Vector pos = loc.toVector();
        Vector down = new Vector(0, -SCAFFOLD_RAY_STEP, 0);
        boolean foundGround = false;
        double checkRange = SCAFFOLD_MAX_Y_OFFSET;

        for (double step = 0; step < checkRange; step += SCAFFOLD_RAY_STEP) {
            Vector current = pos.clone().add(down.clone().multiply(step));
            Location checkLoc = current.toLocation(loc.getWorld());
            if (!checkLoc.getBlock().isPassable()) {
                foundGround = true;
                break;
            }
        }

        if (!foundGround && !player.isOnGround() && player.getVelocity().getY() <= 0 && player.isSneaking()) {
            data.scaffoldSuspicion++;
            plugin.logToFile(player.getName(), "CHECK:Scaffold SUSP=" + data.scaffoldSuspicion);
            if (data.scaffoldSuspicion >= 6) {
                data.scaffoldViolations++;
                plugin.punishPlayer(player, "Scaffold", data.scaffoldViolations);
                data.scaffoldSuspicion = 0;
            }
        } else {
            data.scaffoldSuspicion = Math.max(0, data.scaffoldSuspicion - 1);
        }

        if (now - data.lastScaffoldReset > 1200) {
            data.scaffoldSuspicion = Math.max(0, data.scaffoldSuspicion - 2);
            data.lastScaffoldReset = now;
        }
    }

    public void checkMultiHit(Player attacker, Entity victim, PlayerData data) {
        if (!plugin.isCheckCombatEnabled()) return;
        if (plugin.getCurrentAntiCheatMode() != 1 && plugin.getCurrentAntiCheatMode() != 3) return;
        if (plugin.shouldBypassChecks(attacker)) return;
        if (!(victim instanceof LivingEntity)) return;

        long now = System.currentTimeMillis();
        UUID targetId = victim.getUniqueId();

        if (now - data.multiHitWindowStart > MULTI_HIT_WINDOW_MS) {
            data.multiHitWindowStart = now;
            data.multiHitTargets.clear();
            data.multiHitTargets.add(targetId);
            data.multiHitCount = 1;
            data.multiHitLastTarget = targetId;
            return;
        }

        data.multiHitTargets.add(targetId);
        data.multiHitLastTarget = targetId;
        data.multiHitCount = data.multiHitTargets.size();

        if (data.multiHitCount >= 3) {
            data.multiHitViolations++;
            plugin.logToFile(attacker.getName(), "CHECK:MultiHit VIO=" + data.multiHitViolations
                    + " Targets=" + data.multiHitCount + " WindowMs=" + MULTI_HIT_WINDOW_MS);
            data.multiHitTargets.clear();
            data.multiHitCount = 0;
            data.multiHitWindowStart = now;
            data.multiHitLastTarget = null;
            if (data.multiHitViolations > plugin.getMultiAuraViolationLimit()) {
                plugin.punishPlayer(attacker, "MultiAura", data.multiHitViolations);
            } else {
                attacker.sendMessage(plugin.getPrefix() + ChatColor.RED
                        + "Warning! Suspicious multi-target attacks. ("
                        + data.multiHitViolations + "/" + plugin.getMultiAuraViolationLimit() + ")");
            }
        }
    }

    private static Vector closestPointOnAABB(Vector point, BoundingBox box) {
        double x = Math.max(box.getMinX(), Math.min(point.getX(), box.getMaxX()));
        double y = Math.max(box.getMinY(), Math.min(point.getY(), box.getMaxY()));
        double z = Math.max(box.getMinZ(), Math.min(point.getZ(), box.getMaxZ()));
        return new Vector(x, y, z);
    }
}
