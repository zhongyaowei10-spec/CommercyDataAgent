package com.commerce.dataagent.domain.po;

import java.time.Instant;

public record ShipmentPO(String carrier, String trackingNumber, Instant shippedAt) {
}
