package com.app.order.service;

import com.app.order.client.ProductServiceClient;
import com.app.order.client.UserServiceClient;
import com.app.order.client.dto.ProductSummaryDTO;
import com.app.order.dto.CartItemRequest;
import com.app.order.dto.CartItemResponse;
import com.app.order.model.CartItem;
import com.app.order.repository.CartItemRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class CartService {

    private final CartItemRepository cartItemRepository;
    private final UserServiceClient userServiceClient;
    private final ProductServiceClient productServiceClient;

    @Transactional
    public boolean addToCart(Long userId, CartItemRequest request) {
        if (request.getProductId() == null || request.getQuantity() == null || request.getQuantity() <= 0) {
            return false;
        }
        if (userServiceClient.getUserById(userId).isEmpty()) {
            return false;
        }

        Optional<ProductSummaryDTO> productOpt = productServiceClient.getProductById(request.getProductId());
        if (productOpt.isEmpty()) {
            return false;
        }

        ProductSummaryDTO product = productOpt.get();
        if (!Boolean.TRUE.equals(product.getIsActive())) {
            return false;
        }

        CartItem cartItem = cartItemRepository.findByUserIdAndProductId(userId, request.getProductId())
                .orElseGet(CartItem::new);

        int existingQuantity = cartItem.getId() != null ? cartItem.getQuantity() : 0;
        int newQuantity = existingQuantity + request.getQuantity();
        if (product.getStockQuantity() == null || product.getStockQuantity() < newQuantity) {
            return false;
        }

        cartItem.setUserId(userId);
        cartItem.setProductId(request.getProductId());
        cartItem.setQuantity(newQuantity);
        cartItem.setPrice(product.getPrice());
        cartItemRepository.save(cartItem);
        return true;
    }

    @Transactional
    public boolean deleteItemFromCart(Long userId, Long productId) {
        return cartItemRepository.deleteByUserIdAndProductId(userId, productId) > 0;
    }

    public List<CartItemResponse> getCart(Long userId) {
        return cartItemRepository.findByUserId(userId).stream()
                .map(this::mapToCartItemResponse)
                .toList();
    }

    @Transactional
    public void clearCart(Long userId) {
        cartItemRepository.deleteByUserId(userId);
    }

    private CartItemResponse mapToCartItemResponse(CartItem item) {
        BigDecimal subTotal = item.getPrice().multiply(BigDecimal.valueOf(item.getQuantity()));
        return new CartItemResponse(
                item.getId(),
                item.getUserId(),
                item.getProductId(),
                item.getQuantity(),
                item.getPrice(),
                subTotal
        );
    }
}
