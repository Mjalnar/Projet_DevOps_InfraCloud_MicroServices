package fr.efrei.shop.order;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.Map;

/** Client REST vers product-service (communication synchrone service à service). */
@Component
public class ProductClient {

    private final RestClient restClient;

    public ProductClient(RestClient.Builder builder, @Value("${services.product.url}") String productServiceUrl) {
        this.restClient = builder.baseUrl(productServiceUrl).build();
    }

    /** Réserve la quantité demandée ; renvoie le produit mis à jour. */
    public ProductDto reserve(Long productId, int quantity) {
        try {
            return restClient.post()
                    .uri("/api/products/{id}/reserve", productId)
                    .body(Map.of("quantity", quantity))
                    .retrieve()
                    .body(ProductDto.class);
        } catch (HttpClientErrorException.NotFound e) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Produit " + productId + " introuvable");
        } catch (HttpClientErrorException.Conflict e) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Stock insuffisant pour le produit " + productId);
        } catch (ResourceAccessException e) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "product-service injoignable");
        }
    }

    /** Remet en stock la quantité d'une commande annulée. */
    public void release(Long productId, int quantity) {
        try {
            restClient.post()
                    .uri("/api/products/{id}/release", productId)
                    .body(Map.of("quantity", quantity))
                    .retrieve()
                    .toBodilessEntity();
        } catch (ResourceAccessException e) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "product-service injoignable");
        }
    }

    public record ProductDto(Long id, String name, BigDecimal price, int stock) {
    }
}
