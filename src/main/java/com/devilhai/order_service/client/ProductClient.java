package com.devilhai.order_service.client;

import com.devilhai.order_service.dto.ProductResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;

import java.util.Map;

@Component
public class ProductClient {

    private final WebClient webClient;

    public ProductClient(@Value("${services.product-url}") String productServiceUrl) {
        this.webClient = WebClient.builder().baseUrl(productServiceUrl).build();
    }

    public ProductResponse getProduct(Integer productId) {
        try {
            return webClient.get()
                    .uri("/api/products/{id}", productId)
                    .retrieve()
                    .bodyToMono(ProductResponse.class)
                    .block();
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Adjusts stock by delta — negative to decrement (checkout), positive to
     * restore (Saga rollback). Requires the caller's bearer token since
     * product-service's stock endpoint is JWT-protected.
     */
    public void adjustStock(Integer productId, Integer delta, String bearerToken) {
        webClient.patch()
                .uri("/api/products/{id}/stock", productId)
                .header("Authorization", bearerToken)
                .bodyValue(Map.of("delta", delta))
                .retrieve()
                .toBodilessEntity()
                .block();
    }
}