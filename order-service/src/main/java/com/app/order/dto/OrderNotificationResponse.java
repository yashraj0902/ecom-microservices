package com.app.order.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class OrderNotificationResponse {
    private Long id;
    private Long orderId;
    private Long userId;
    private BigDecimal totalAmount;
    private String message;
    private LocalDateTime receivedAt;
}
