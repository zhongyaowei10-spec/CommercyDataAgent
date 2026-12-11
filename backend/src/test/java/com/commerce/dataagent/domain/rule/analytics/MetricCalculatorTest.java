package com.commerce.dataagent.domain.rule.analytics;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class MetricCalculatorTest {
    @Test
    void divisionByZeroCannotProduceAPercentage() {
        assertNull(MetricCalculator.calculate("RATIO", new BigDecimal("318"), BigDecimal.ZERO));
        assertEquals(0, new BigDecimal("218").compareTo(
                MetricCalculator.changePercent(new BigDecimal("318"), new BigDecimal("100"))));
        assertEquals(0, BigDecimal.ZERO.compareTo(
                MetricCalculator.calculate("SUBTRACT", new BigDecimal("318"), new BigDecimal("318"))));
    }
}
