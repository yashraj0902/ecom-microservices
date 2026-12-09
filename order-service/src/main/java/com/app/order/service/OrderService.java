package com.app.order.service;

import com.app.order.client.ProductServiceClient;
import com.app.order.client.UserServiceClient;
import com.app.order.dto.OrderItemDTO;
import com.app.order.dto.OrderNotificationResponse;
import com.app.order.dto.OrderResponse;
import com.app.order.event.OrderCreatedEvent;
import com.app.order.exception.BadRequestException;
import com.app.order.kafka.OrderEventProducer;
import com.app.order.model.CartItem;
import com.app.order.model.Order;
import com.app.order.model.OrderItem;
import com.app.order.model.OrderStatus;
import com.app.order.repository.CartItemRepository;
import com.app.order.repository.OrderNotificationRepository;
import com.app.order.repository.OrderRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class OrderService {

    private final OrderRepository orderRepository;
    private final CartItemRepository cartItemRepository;
    private final OrderNotificationRepository notificationRepository;
    private final UserServiceClient userServiceClient;
    private final ProductServiceClient productServiceClient;
    private final OrderEventProducer orderEventProducer;

    @Transactional
    public Optional<OrderResponse> createOrder(Long userId) {
        if (userServiceClient.getUserById(userId).isEmpty()) {
            return Optional.empty();
        }

        List<CartItem> cartItems = cartItemRepository.findByUserId(userId);
        if (cartItems.isEmpty()) {
            return Optional.empty();
        }

        // Reserve stock in product-service for each cart item
        for (CartItem item : cartItems) {
            try {
                productServiceClient.reduceStock(item.getProductId(), item.getQuantity());
            } catch (Exception ex) {
                throw new BadRequestException(
                        "Unable to reserve stock for product id " + item.getProductId() + ": " + ex.getMessage());
            }
        }

        BigDecimal totalAmount = cartItems.stream()
                .map(item -> item.getPrice().multiply(BigDecimal.valueOf(item.getQuantity())))
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        Order order = new Order();
        order.setUserId(userId);
        order.setOrderStatus(OrderStatus.CONFIRMED);
        order.setTotalAmount(totalAmount);

        List<OrderItem> orderItems = cartItems.stream()
                .map(item -> new OrderItem(
                        null,
                        item.getProductId(),
                        item.getQuantity(),
                        item.getPrice(),
                        order
                ))
                .toList();
        order.setItems(new java.util.ArrayList<>(orderItems));

        Order savedOrder = orderRepository.save(order);
        cartItemRepository.deleteByUserId(userId);

        orderEventProducer.publishOrderCreated(new OrderCreatedEvent(
                savedOrder.getId(),
                savedOrder.getUserId(),
                savedOrder.getTotalAmount(),
                savedOrder.getCreatedAt()
        ));

        return Optional.of(mapToOrderResponse(savedOrder));
    }

    @Transactional(readOnly = true)
    public List<OrderResponse> getAllOrders() {
        return orderRepository.findAll().stream()
                .map(this::mapToOrderResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public Optional<OrderResponse> getOrderById(Long id) {
        return orderRepository.findById(id).map(this::mapToOrderResponse);
    }

    @Transactional(readOnly = true)
    public List<OrderResponse> getOrdersByUserId(Long userId) {
        return orderRepository.findByUserId(userId).stream()
                .map(this::mapToOrderResponse)
                .toList();
    }

    @Transactional
    public Optional<OrderResponse> updateOrderStatus(Long id, OrderStatus status) {
        if (status == null) {
            throw new BadRequestException("Order status is required");
        }
        return orderRepository.findById(id).map(order -> {
            order.setOrderStatus(status);
            Order updatedOrder = orderRepository.save(order);
            return mapToOrderResponse(updatedOrder);
        });
    }

    public List<OrderNotificationResponse> getOrderNotifications() {
        return notificationRepository.findAll().stream()
                .map(n -> new OrderNotificationResponse(
                        n.getId(),
                        n.getOrderId(),
                        n.getUserId(),
                        n.getTotalAmount(),
                        n.getMessage(),
                        n.getReceivedAt()
                ))
                .toList();
    }

    private OrderResponse mapToOrderResponse(Order order) {
        List<OrderItemDTO> itemDTOs = order.getItems().stream()
                .map(item -> new OrderItemDTO(
                        item.getId(),
                        item.getProductId(),
                        item.getQuantity(),
                        item.getPrice(),
                        item.getPrice().multiply(BigDecimal.valueOf(item.getQuantity()))
                ))
                .toList();

        return new OrderResponse(
                order.getId(),
                order.getUserId(),
                order.getTotalAmount(),
                order.getOrderStatus(),
                itemDTOs,
                order.getCreatedAt()
        );
    }
}
