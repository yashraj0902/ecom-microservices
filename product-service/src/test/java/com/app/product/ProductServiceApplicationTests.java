package com.app.product;

import com.app.product.dto.ProductRequest;
import com.app.product.dto.ProductResponse;
import com.app.product.repository.ProductRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.cache.CacheManager;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;

import static org.hamcrest.Matchers.hasSize;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ProductServiceApplicationTests {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoSpyBean
    private ProductRepository productRepository;

    @Autowired
    private CacheManager cacheManager;

    @BeforeEach
    void setUp() {
        productRepository.deleteAll();
        cacheManager.getCacheNames().forEach(name -> {
            var cache = cacheManager.getCache(name);
            if (cache != null) {
                cache.clear();
            }
        });
        clearInvocations(productRepository);
    }

    @Test
    void contextLoads() {
    }

    @Test
    void shouldCacheProductOnGetAndRefreshOrEvictOnUpdateAndDelete() throws Exception {
        ProductRequest request = new ProductRequest();
        request.setName("Wireless Mouse");
        request.setDescription("Ergonomic wireless mouse");
        request.setPrice(new BigDecimal("29.99"));
        request.setStockQuantity(50);
        request.setCategory("Electronics");
        request.setImageUrl("https://example.com/mouse.png");

        String createdJson = mockMvc.perform(post("/api/products")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("Wireless Mouse"))
                .andReturn()
                .getResponse()
                .getContentAsString();

        ProductResponse created = objectMapper.readValue(createdJson, ProductResponse.class);
        Long productId = created.getId();

        // Clear cache populated by @CachePut during create to observe @Cacheable miss -> hit
        cacheManager.getCache("product").clear();
        clearInvocations(productRepository);

        // First GET: cache miss -> hits repository once
        mockMvc.perform(get("/api/products/{id}", productId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Wireless Mouse"));

        // Second GET: cache hit -> does NOT hit repository again
        mockMvc.perform(get("/api/products/{id}", productId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Wireless Mouse"));

        verify(productRepository, times(1)).findById(productId);

        // Update refreshes cache via @CachePut
        request.setPrice(new BigDecimal("24.99"));
        mockMvc.perform(put("/api/products/{id}", productId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.price").value(24.99));

        clearInvocations(productRepository);
        mockMvc.perform(get("/api/products/{id}", productId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.price").value(24.99));
        verify(productRepository, times(0)).findById(productId);

        // Search and list active products
        mockMvc.perform(get("/api/products/search").param("keyword", "mouse"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)));

        mockMvc.perform(get("/api/products"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)));

        // Reduce stock
        mockMvc.perform(put("/api/products/{id}/reduce-stock", productId).param("quantity", "5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.stockQuantity").value(45));

        // Soft delete evicts cache and marks inactive
        mockMvc.perform(delete("/api/products/{id}", productId))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/products/{id}", productId))
                .andExpect(status().isNotFound());
    }
}
