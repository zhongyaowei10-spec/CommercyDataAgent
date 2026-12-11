package com.commerce.dataagent.service;

import java.math.BigDecimal;
import java.math.RoundingMode;

public final class MetricCalculator {
    private MetricCalculator() {
    }

    public static BigDecimal calculate(String operation, BigDecimal left, BigDecimal right) {
        if (left == null || right == null) {
            return null;
        }
        switch (operation) {
            case "ADD":
                return left.add(right);
            case "SUBTRACT":
                return left.subtract(right);
            case "RATIO":
                if (right.compareTo(BigDecimal.ZERO) == 0) {
                    return null;
                }
                return left.divide(right, 6, RoundingMode.HALF_UP);
            default:
                throw new IllegalArgumentException("Unsupported metric operation " + operation);
        }
    }

    public static BigDecimal changePercent(BigDecimal current, BigDecimal previous) {
        BigDecimal ratio = calculate("RATIO", current.subtract(previous), previous);
        if (ratio == null) {
            return null;
        }
        return ratio.multiply(new BigDecimal("100")).setScale(2, RoundingMode.HALF_UP);
    }
}
