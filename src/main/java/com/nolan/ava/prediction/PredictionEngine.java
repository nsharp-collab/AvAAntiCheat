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
 *
 * This file was created with Jesse Bauer.
 */

package com.nolan.ava.prediction;

public final class PredictionEngine {

    public static final double DEFAULT_GRAVITY = 0.08;
    public static final double DEFAULT_DRAG = 0.98;

    private PredictionEngine() {
    }

    public static VerticalPrediction predictVertical(double velocityY, double gravity, boolean landed, boolean takeoff, double jumpStrength) {
        if (landed) {
            return new VerticalPrediction(0.0, 0.03);
        }

        double next = (velocityY - gravity) * DEFAULT_DRAG;
        if (takeoff) {
            next = Math.max(next, jumpStrength);
        }
        double uncertainty = 0.06 + Math.abs(next) * 0.02;
        return new VerticalPrediction(next, uncertainty);
    }

    public static HorizontalPrediction predictHorizontal(double observed, double average, double variance, double limit) {
        double stdev = Math.sqrt(Math.max(variance, 0.0));
        double momentum = observed * 0.76 + average * 0.24;
        double uncertainty = Math.max(0.04, stdev * 1.15 + 0.01);
        double predicted = momentum + uncertainty + Math.max(observed, average) * 0.04;
        return new HorizontalPrediction(Math.max(0.15, predicted), Math.max(limit, predicted));
    }

    public static double getLagMargin(int ping, double tps, int severity) {
        double pingMargin = ping > 250 ? Math.min(0.16, (ping - 250) * 0.0007) : 0.0;
        double tpsMargin = tps < 18.0 ? (18.0 - tps) * 0.015 : 0.0;
        double severityMargin = (5 - severity) * 0.012;
        return Math.max(0.0, pingMargin + tpsMargin + severityMargin);
    }

    public record VerticalPrediction(double velocityY, double uncertainty) {
    }

    public record HorizontalPrediction(double predictedDistance, double limit) {
    }
}
