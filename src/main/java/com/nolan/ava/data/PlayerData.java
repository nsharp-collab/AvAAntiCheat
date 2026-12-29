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
package com.nolan.ava.data;
import org.bukkit.boss.BossBar;
import org.bukkit.util.Vector;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public class PlayerData {
    public String clientBrand = "Unknown";
    public long kaLastAttackTime;
    public double kaLastYaw;
    public double kaLastPitch;
    public int kaViolationStreak;
    public double lastAttackAngle;
    public long lastAttackAngleTime;
    public int killauraAngleSuspicion;
    public int killauraAngleViolations;
    public UUID multiAngleVictim = null;
    public Vector multiAngleVector = null;
    public long multiAngleTime = 0;
    public int multiAngleSuspicion = 0;
    public int multiAngleViolations = 0;
    public int blindBehindStreak = 0;
    public int blindBehindViolations = 0;
    public int blindWallStreak = 0;
    public int blindWallViolations = 0;
    public int blindFarStreak = 0;
    public int blindFarViolations = 0;
    public int blindFloorStreak = 0;
    public int blindFloorViolations = 0;
    public int blindWhiffStreak = 0;
    public int blindWhiffViolations = 0;
    public long lagLastMoveMs = 0;
    public long lagBurstStart = 0;
    public int lagBurstCount = 0;
    public int lagGapCount = 0;
    public long lagWindowStart = 0;
    public long lagDamageMs = 0;
    public long lagLastNotifyMs = 0;
    public int flyViolations = 0;
    public int spiderViolations = 0;
    public int spiderTicks = 0;
    public int speedViolations = 0;
    public int spamViolations = 0;
    public int dupeViolations = 0;
    public long lastDupeSuspicionTime = 0;
    public long lastChatTime = 0;
    public String lastMessage = "";
    public long combatEndTime = 0;
    public long lastDamageTime = 0;
    public long lastSwingTime = System.currentTimeMillis();
    public UUID lastAttacker = null;
    public BossBar combatBossBar = null;
    public int sequenceViolations = 0;
    public long lastAttackTime = 0;
    public int attackSpeedViolations = 0;
    public long lastAttackSpeedViolationTime = 0;
    public boolean isGliding = false;
    public long lastGlideTime = 0;
    public long glideEndTime = 0;
    public boolean isRiptiding = false;
    public boolean isWindBursting = false;
    public long lastBreezeBoostTime = 0;
    public long lastVelocityTime = 0;
    public long velocityExemptUntil = 0;
    public long lastCombatActivityTime = 0;
    public long teleportExemptUntil = 0;
    public int inventoryWalkStreak = 0;
    public long lastMoveTime = System.currentTimeMillis();
    public double lastDeltaY = 0.0;
    public double lastHorizontalDistance = 0.0;
    public double averageHorizontalSpeed = 0.0;
    public double horizontalSpeedVariance = 0.0;
    public double averageVerticalDelta = 0.0;
    public int airborneTicks = 0;
    public int hoverTicks = 0;
    public double serverFallDistance = 0.0;
    public boolean tookFallDamage = false;
    public long lastFallDamageTime = 0;
    public int noFallViolations = 0;
    public double attackIntervalAverage = 0.0;
    public double attackIntervalVariance = 0.0;
    public int attackSpeedSuspicion = 0;
    public boolean wasOnGround = true;
    public int reachViolations = 0;
    public int multiHitViolations = 0;
    public long multiHitWindowStart = 0;
    public int multiHitCount = 0;
    public UUID multiHitLastTarget = null;
    public final Set<UUID> multiHitTargets = new HashSet<>();
    public int scaffoldPlaceCount = 0;
    public long scaffoldWindowStart = 0;
    public int scaffoldSuspicion = 0;
    public int scaffoldViolations = 0;
    public long lastScaffoldReset = 0;
    public double lastPacketX = Double.NaN;
    public double lastPacketY = Double.NaN;
    public double lastPacketZ = Double.NaN;
    public int duplicateMoveStreak = 0;
    public long lastPacketMoveTime = System.currentTimeMillis();
    public long packetWindowStartMs = System.currentTimeMillis();
    public int packetMoveCountWindow = 0;
    public int packetFlyingCountWindow = 0;
    public int onGroundMismatchStreak = 0;
    public long lastSwingPacketTime = 0;
    public long lastAttackPacketTime = 0;
    public boolean simInitialized = false;
    public double simX = 0.0;
    public double simY = 0.0;
    public double simZ = 0.0;
    public double simVelY = 0.0;
    public double simResidualAverage = 0.0;
    public int simMismatchStreak = 0;
    public final Map<String, Integer> extraViolations = new HashMap<>();
    public final Map<String, Integer> extraStreaks = new HashMap<>();
    public final Map<String, Long> extraFlagTimes = new HashMap<>();
    public long extraLastDecay = 0;
    public long extraTimerStart = System.currentTimeMillis();
    public int extraTimerCount = 0;
    public int extraWaterTicks = 0;
    public int extraHoverTicks = 0;
    public int extraVehicleTicks = 0;
    public int extraGlideTicks = 0;
    public int extraFallTicks = 0;
    public int extraStillTicks = 0;
    public double extraLastYaw = 0.0;
    public double extraLastPitch = 0.0;
    public boolean extraHasAim = false;
    public long extraLastAttackMs = 0;
    public int extraBurstHits = 0;
    public int extraAttackWindow = 0;
    public int extraPerfectAim = 0;
    public int extraLockedAim = 0;
    public int extraUseAttack = 0;
    public int extraTargetSwitch = 0;
    public long extraLastTargetSwitchMs = 0;
    public UUID extraLastTargetId = null;
    public long extraLastBowMs = 0;
    public float extraLastBowForce = 0.0F;
    public long extraLastClickMs = 0;
    public int extraClickBurst = 0;
    public long extraLastDropMs = 0;
    public int extraDropBurst = 0;
    public long extraLastBreakMs = 0;
    public int extraBreakBurst = 0;
    public long extraLastCommandMs = 0;
    public int extraCommandBurst = 0;
    public long extraLastTabMs = 0;
    public int extraTabBurst = 0;
    public long extraLastUseMs = 0;
    public int extraUseBurst = 0;
    public long extraLastHeldMs = 0;
    public int extraHeldBurst = 0;
    public long extraLastTeleportMs = 0;
    public int extraTeleportBurst = 0;
    public long extraLastSwingMs = 0;
    public int extraSwingBurst = 0;
    public double extraLastVelocity = 0.0;

    public long inventoryClickWindowStart = System.currentTimeMillis();
    public int inventoryClickCount = 0;
    public int inventoryMismatchStreak = 0;
    public long inventoryResyncUntil = 0;
    public int inventoryDragCount = 0;
    public long inventoryDragWindowStart = System.currentTimeMillis();
    public int itemDropMismatchStreak = 0;

    public boolean isInCombat() {
        return System.currentTimeMillis() < combatEndTime;
    }
    public void extendVelocityExempt(long durationMs) {
        long until = System.currentTimeMillis() + Math.max(0L, durationMs);
        if (until > velocityExemptUntil) {
            velocityExemptUntil = until;
        }
        lastVelocityTime = System.currentTimeMillis();
    }
    public void extendTeleportExempt(long durationMs) {
        long until = System.currentTimeMillis() + Math.max(0L, durationMs);
        if (until > teleportExemptUntil) {
            teleportExemptUntil = until;
        }
    }
    public boolean isTeleportExempt() {
        return System.currentTimeMillis() < teleportExemptUntil;
    }
}
