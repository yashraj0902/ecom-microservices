package com.app.order.kafka;

import com.app.order.config.KafkaTopicConfig;
import com.app.order.event.OrderCreatedEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@Slf4j
public class OrderEventProducer {

    private final KafkaTemplate<String, OrderCreatedEvent> kafkaTemplate;

    public void publishOrderCreated(OrderCreatedEvent event) {
        log.info("Publishing OrderCreatedEvent to topic '{}': {}", KafkaTopicConfig.ORDER_CREATED_TOPIC, event);
        kafkaTemplate.send(
                KafkaTopicConfig.ORDER_CREATED_TOPIC,
                String.valueOf(event.getOrderId()),
                event
        );
    }
}
