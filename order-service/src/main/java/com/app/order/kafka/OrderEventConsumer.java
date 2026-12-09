package com.app.order.kafka;

import com.app.order.config.KafkaTopicConfig;
import com.app.order.event.OrderCreatedEvent;
import com.app.order.model.OrderNotification;
import com.app.order.repository.OrderNotificationRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

@Component
@RequiredArgsConstructor
@Slf4j
public class OrderEventConsumer {

    private final OrderNotificationRepository notificationRepository;

    @KafkaListener(topics = KafkaTopicConfig.ORDER_CREATED_TOPIC, groupId = "order-notification-group")
    public void handleOrderCreated(OrderCreatedEvent event) {
        log.info("Received OrderCreatedEvent for orderId={}, userId={}, totalAmount={}",
                event.getOrderId(), event.getUserId(), event.getTotalAmount());

        OrderNotification notification = new OrderNotification();
        notification.setOrderId(event.getOrderId());
        notification.setUserId(event.getUserId());
        notification.setTotalAmount(event.getTotalAmount());
        notification.setMessage("Order #" + event.getOrderId() + " confirmed for user #" + event.getUserId());
        notification.setReceivedAt(LocalDateTime.now());

        notificationRepository.save(notification);
        log.info("Saved order notification for orderId={}", event.getOrderId());
    }
}
