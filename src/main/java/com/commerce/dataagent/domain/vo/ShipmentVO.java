package com.commerce.dataagent.domain.vo;

import java.time.Instant;

public record ShipmentVO(String carrier, String trackingNumber, Instant shippedAt) {
}
