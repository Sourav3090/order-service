package com.devilhai.order_service.client;

import com.devilhai.order_service.dto.CartResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;

@Component
public class CartClient {

    private final WebClient webClient;

    public CartClient(@Value("${services.cart-url}") String cartServiceUrl) {
        this.webClient = WebClient.builder().baseUrl(cartServiceUrl).build();
    }

    public CartResponse getCart(String bearerToken) {
        return webClient.get()
                .uri("/api/cart")
                .header("Authorization", bearerToken)
                .retrieve()
                .bodyToMono(CartResponse.class)
                .block();
    }

    public void clearCart(String bearerToken) {
        webClient.delete()
                .uri("/api/cart")
                .header("Authorization", bearerToken)
                .retrieve()
                .toBodilessEntity()
                .block();
    }
}