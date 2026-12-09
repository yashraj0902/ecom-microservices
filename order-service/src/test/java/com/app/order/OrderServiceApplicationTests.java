package com.app.order;

import com.app.order.client.ProductServiceClient;
import com.app.order.client.UserServiceClient;
import com.app.order.client.dto.ProductSummaryDTO;
import com.app.order.client.dto.UserSummaryDTO;
import com.app.order.dto.CartItemRequest;
import com.app.order.dto.OrderResponse;
import com.app.order.dto.OrderStatusUpdateRequest;
import com.app.order.model.OrderStatus;
import com.app.order.repository.CartItemRepository;
import com.app.order.repository.OrderNotificationRepository;
import com.app.order.repository.OrderRepository;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.Optional;

import static org.hamcrest.Matchers.hasSize;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@EmbeddedKafka(partitions = 1, topics = {"order-created"})
class OrderServiceApplicationTests {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private CartItemRepository cartItemRepository;

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private OrderNotificationRepository notificationRepository;

    @MockitoBean
    private UserServiceClient userServiceClient;

    @MockitoBean
    private ProductServiceClient productServiceClient;

    @BeforeEach
    void setUp() {
        notificationRepository.deleteAll();
        orderRepository.deleteAll();
        cartItemRepository.deleteAll();

        UserSummaryDTO user = new UserSummaryDTO();
        user.setId("1");
        user.setFirstName("Yashraj");
        user.setLastName("Dev");
        user.setEmail("yashraj@example.com");
        when(userServiceClient.getUserById(1L)).thenReturn(Optional.of(user));

        ProductSummaryDTO product1 = new ProductSummaryDTO();
        product1.setId(10L);
        product1.setName("Mechanical Keyboard");
        product1.setPrice(new BigDecimal("100.00"));
        product1.setStockQuantity(20);
        product1.setIsActive(true);
        when(productServiceClient.getProductById(10L)).thenReturn(Optional.of(product1));

        ProductSummaryDTO product2 = new ProductSummaryDTO();
        product2.setId(20L);
        product2.setName("USB-C Cable");
        product2.setPrice(new BigDecimal("15.00"));
        product2.setStockQuantity(50);
        product2.setIsActive(true);
        when(productServiceClient.getProductById(20L)).thenReturn(Optional.of(product2));

        doNothing().when(productServiceClient).reduceStock(10L, 2);
    }

    @Test
    void shouldManageCartPlaceOrderAndConsumeKafkaOrderCreatedEvent() throws Exception {
        // Add two products to cart
        CartItemRequest item1 = new CartItemRequest();
        item1.setProductId(10L);
        item1.setQuantity(2);

        CartItemRequest item2 = new CartItemRequest();
        item2.setProductId(20L);
        item2.setQuantity(1);

        mockMvc.perform(post("/api/cart")
                        .header("X-User-Id", "1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(item1)))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/cart")
                        .header("X-User-Id", "1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(item2)))
                .andExpect(status().isCreated());

        mockMvc.perform(get("/api/cart/items")
                        .header("X-User-Id", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)));

        // Remove product 20 from cart
        mockMvc.perform(delete("/api/cart/items/{productId}", 20L)
                        .header("X-User-Id", "1"))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/cart/items")
                        .header("X-User-Id", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].subTotal").value(200.00));

        // Create order -> saves order, reduces stock, clears cart, publishes OrderCreatedEvent
        String orderJson = mockMvc.perform(post("/api/orders")
                        .header("X-User-Id", "1"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.userId").value(1))
                .andExpect(jsonPath("$.totalAmount").value(200.00))
                .andExpect(jsonPath("$.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andReturn()
                .getResponse()
                .getContentAsString();

        OrderResponse order = objectMapper.readValue(orderJson, OrderResponse.class);
        verify(productServiceClient).reduceStock(10L, 2);

        // Cart should now be empty
        mockMvc.perform(get("/api/cart/items")
                        .header("X-User-Id", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));

        // Retrieve orders & update status
        mockMvc.perform(get("/api/orders/{id}", order.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalAmount").value(200.00));

        mockMvc.perform(get("/api/orders/user/{userId}", 1L))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)));

        OrderStatusUpdateRequest statusUpdate = new OrderStatusUpdateRequest();
        statusUpdate.setStatus(OrderStatus.SHIPPED);

        mockMvc.perform(patch("/api/orders/{id}/status", order.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(statusUpdate)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SHIPPED"));

        // Wait for Kafka consumer to process OrderCreatedEvent and persist notification
        Awaitility.await()
                .atMost(Duration.ofSeconds(10))
                .untilAsserted(() -> mockMvc.perform(get("/api/orders/notifications"))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$", hasSize(1)))
                        .andExpect(jsonPath("$[0].orderId").value(order.getId()))
                        .andExpect(jsonPath("$[0].userId").value(1)));
    }
}
