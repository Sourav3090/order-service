package com.devilhai.order_service.service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import org.springframework.stereotype.Service;

import com.devilhai.order_service.client.CartClient;
import com.devilhai.order_service.client.ProductClient;
import com.devilhai.order_service.dto.CartItemDto;
import com.devilhai.order_service.dto.CartResponse;
import com.devilhai.order_service.dto.ProductResponse;
import com.devilhai.order_service.entity.Order;
import com.devilhai.order_service.entity.OrderItem;
import com.devilhai.order_service.entity.OrderStatus;
import com.devilhai.order_service.repository.OrderRepository;

@Service
public class OrderService {

    private final OrderRepository orderRepository;
    private final CartClient cartClient;
    private final ProductClient productClient;

    public OrderService(OrderRepository orderRepository, CartClient cartClient, ProductClient productClient) {
        this.orderRepository = orderRepository;
        this.cartClient = cartClient;
        this.productClient = productClient;
    }

    /**
     * Checkout only reserves the order — it leaves it PENDING and does NOT
     * clear the cart. An order only becomes CONFIRMED (and the cart only
     * clears) once payment-service verifies a real payment via confirmOrder().
     */
    public Order checkout(Integer userId, String bearerToken, String shippingAddress) {
        if (shippingAddress == null || shippingAddress.isBlank()) {
            throw new IllegalStateException("Shipping address is required to place an order");
        }

        CartResponse cart = cartClient.getCart(bearerToken);
        if (cart == null || cart.getItems() == null || cart.getItems().isEmpty()) {
            throw new IllegalStateException("Cart is empty");
        }

        for (CartItemDto item : cart.getItems()) {
            ProductResponse product = productClient.getProduct(item.getProductId());
            if (product == null) {
                throw new IllegalStateException("Product " + item.getProductId() + " is no longer available");
            }
            if (product.getStockQuantity() < item.getQuantity()) {
                throw new IllegalStateException("Not enough stock for " + product.getName());
            }
        }

        List<Integer> decrementedProductIds = new ArrayList<>();
        List<Integer> decrementedQuantities = new ArrayList<>();

        try {
            for (CartItemDto item : cart.getItems()) {
                productClient.adjustStock(item.getProductId(), -item.getQuantity(), bearerToken);
                decrementedProductIds.add(item.getProductId());
                decrementedQuantities.add(item.getQuantity());
            }
        } catch (Exception e) {
            rollbackStock(decrementedProductIds, decrementedQuantities, bearerToken);
            throw new IllegalStateException("Stock reservation failed, order not placed", e);
        }

        Order order = new Order();
        order.setUserId(userId);
        order.setShippingAddress(shippingAddress);

        BigDecimal total = BigDecimal.ZERO;
        for (CartItemDto item : cart.getItems()) {
            OrderItem orderItem = new OrderItem(
                    item.getProductId(), item.getName(), item.getPrice(), item.getQuantity());
            order.addItem(orderItem);
            total = total.add(orderItem.getLineTotal());
        }
        order.setTotalAmount(total);

        Order savedOrder;
        try {
            order.setStatus(OrderStatus.PENDING);
            savedOrder = orderRepository.save(order);
        } catch (Exception e) {
            rollbackStock(decrementedProductIds, decrementedQuantities, bearerToken);
            throw new IllegalStateException("Failed to save order, stock restored", e);
        }

        return savedOrder;
    }

    /**
     * Called by payment-service only after a verified successful payment.
     * This is the only path that moves an order to CONFIRMED and clears the cart.
     */
    public Order confirmOrder(Long orderId, String bearerToken) {
        Order order = orderRepository.findById(orderId)
                .orElseThrow(() -> new IllegalArgumentException("Order not found"));
        if (order.getStatus() != OrderStatus.PENDING) {
            throw new IllegalStateException("Order is not pending payment");
        }
        order.setStatus(OrderStatus.CONFIRMED);
        Order saved = orderRepository.save(order);

        try {
            cartClient.clearCart(bearerToken);
        } catch (Exception e) {
            System.out.printf("[WARN] Order %d confirmed but cart clear failed: %s%n", saved.getId(), e.getMessage());
        }

        return saved;
    }

    private void rollbackStock(List<Integer> productIds, List<Integer> quantities, String bearerToken) {
        for (int i = 0; i < productIds.size(); i++) {
            productClient.adjustStock(productIds.get(i), quantities.get(i), bearerToken);
        }
    }

    public List<Order> getOrdersForUser(Integer userId) {
        return orderRepository.findByUserIdOrderByCreatedAtDesc(userId);
    }

    public Order getOrder(Long orderId, Integer userId) {
        Order order = orderRepository.findById(orderId)
                .orElseThrow(() -> new IllegalArgumentException("Order not found"));
        if (!order.getUserId().equals(userId)) {
            throw new SecurityException("Not your order");
        }
        return order;
    }

    public Order cancelOrder(Long orderId, Integer userId, String bearerToken, String reason) {
        Order order = getOrder(orderId, userId);

        if (order.getStatus() != OrderStatus.CONFIRMED && order.getStatus() != OrderStatus.PENDING) {
            throw new IllegalStateException("Only pending or confirmed orders can be cancelled");
        }

        for (OrderItem item : order.getItems()) {
            productClient.adjustStock(item.getProductId(), item.getQuantity(), bearerToken);
        }

        order.setStatus("payment_failed".equalsIgnoreCase(reason) ? OrderStatus.PAYMENT_FAILED : OrderStatus.CANCELLED);
        return orderRepository.save(order);
    }
}