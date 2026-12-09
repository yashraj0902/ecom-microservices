package com.app.product.service;

import com.app.product.dto.ProductRequest;
import com.app.product.dto.ProductResponse;
import com.app.product.exception.InsufficientStockException;
import com.app.product.exception.ProductNotFoundException;
import com.app.product.model.Product;
import com.app.product.repository.ProductRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.CachePut;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.cache.annotation.Caching;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class ProductService {

    private final ProductRepository productRepository;

    @Transactional
    @Caching(
            put = @CachePut(value = "product", key = "#result.id"),
            evict = @CacheEvict(value = "products", allEntries = true)
    )
    public ProductResponse createProduct(ProductRequest productRequest) {
        Product product = new Product();
        updateProductFromRequest(product, productRequest);
        Product savedProduct = productRepository.save(product);
        return mapToProductResponse(savedProduct);
    }

    @Cacheable(value = "product", key = "#id")
    public ProductResponse getProductById(Long id) {
        log.info("Cache miss - querying PostgreSQL for product id={}", id);
        Product product = productRepository.findById(id)
                .filter(p -> Boolean.TRUE.equals(p.getActive()))
                .orElseThrow(() -> new ProductNotFoundException(id));
        return mapToProductResponse(product);
    }

    @Transactional
    @Caching(
            put = @CachePut(value = "product", key = "#id"),
            evict = @CacheEvict(value = "products", allEntries = true)
    )
    public ProductResponse updateProduct(Long id, ProductRequest productRequest) {
        Product existingProduct = productRepository.findById(id)
                .filter(p -> Boolean.TRUE.equals(p.getActive()))
                .orElseThrow(() -> new ProductNotFoundException(id));
        updateProductFromRequest(existingProduct, productRequest);
        Product savedProduct = productRepository.save(existingProduct);
        return mapToProductResponse(savedProduct);
    }

    @Cacheable(value = "products", key = "'all'")
    public List<ProductResponse> getAllProducts() {
        log.info("Cache miss - querying PostgreSQL for all active products");
        return productRepository.findByActiveTrue().stream()
                .map(this::mapToProductResponse)
                .collect(Collectors.toCollection(ArrayList::new));
    }

    @Transactional
    @Caching(evict = {
            @CacheEvict(value = "product", key = "#id"),
            @CacheEvict(value = "products", allEntries = true)
    })
    public boolean deleteProduct(Long id) {
        return productRepository.findById(id)
                .filter(p -> Boolean.TRUE.equals(p.getActive()))
                .map(product -> {
                    product.setActive(false);
                    productRepository.save(product);
                    return true;
                })
                .orElse(false);
    }

    public List<ProductResponse> searchProducts(String keyword) {
        return productRepository.searchProducts(keyword).stream()
                .map(this::mapToProductResponse)
                .toList();
    }

    @Transactional
    @Caching(
            put = @CachePut(value = "product", key = "#id"),
            evict = @CacheEvict(value = "products", allEntries = true)
    )
    public ProductResponse reduceStock(Long id, int quantity) {
        if (quantity <= 0) {
            throw new InsufficientStockException("Quantity to reduce must be positive");
        }
        Product product = productRepository.findById(id)
                .filter(p -> Boolean.TRUE.equals(p.getActive()))
                .orElseThrow(() -> new ProductNotFoundException(id));
        if (product.getStockQuantity() == null || product.getStockQuantity() < quantity) {
            throw new InsufficientStockException("Insufficient stock for product id: " + id);
        }
        product.setStockQuantity(product.getStockQuantity() - quantity);
        Product savedProduct = productRepository.save(product);
        return mapToProductResponse(savedProduct);
    }

    private ProductResponse mapToProductResponse(Product product) {
        ProductResponse response = new ProductResponse();
        response.setId(product.getId());
        response.setName(product.getName());
        response.setCategory(product.getCategory());
        response.setDescription(product.getDescription());
        response.setPrice(product.getPrice());
        response.setImageUrl(product.getImageUrl());
        response.setIsActive(product.getActive());
        response.setStockQuantity(product.getStockQuantity());
        return response;
    }

    private void updateProductFromRequest(Product product, ProductRequest productRequest) {
        product.setName(productRequest.getName());
        product.setCategory(productRequest.getCategory());
        product.setDescription(productRequest.getDescription());
        product.setPrice(productRequest.getPrice());
        product.setImageUrl(productRequest.getImageUrl());
        product.setStockQuantity(productRequest.getStockQuantity());
    }
}
