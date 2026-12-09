package com.app.order.client;

import com.app.order.client.dto.ProductSummaryDTO;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

import java.util.Optional;

@Component
public class ProductServiceClient {

    private final RestClient restClient;

    public ProductServiceClient(
            RestClient.Builder restClientBuilder,
            @Value("${services.product.url:http://localhost:8082}") String productServiceUrl) {
        this.restClient = restClientBuilder.baseUrl(productServiceUrl).build();
    }

    public Optional<ProductSummaryDTO> getProductById(Long productId) {
        try {
            ProductSummaryDTO product = restClient.get()
                    .uri("/api/products/{id}", productId)
                    .retrieve()
                    .body(ProductSummaryDTO.class);
            return Optional.ofNullable(product);
        } catch (HttpClientErrorException.NotFound ex) {
            return Optional.empty();
        }
    }

    public void reduceStock(Long productId, int quantity) {
        restClient.put()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/products/{id}/reduce-stock")
                        .queryParam("quantity", quantity)
                        .build(productId))
                .retrieve()
                .toBodilessEntity();
    }
}
