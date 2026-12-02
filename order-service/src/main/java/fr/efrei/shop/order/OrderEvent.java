package fr.efrei.shop.order;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Événement publié sur l'exchange RabbitMQ "shop.events".
 * Types : ORDER_CREATED (routing key order.created), ORDER_PAID (order.paid), ORDER_CANCELLED (order.cancelled).
 */
public record OrderEvent(
        String type,
        Long orderId,
        String customerEmail,
        Long productId,
        String productName,
        int quantity,
        BigDecimal total,
        Instant occurredAt) {

    public static OrderEvent of(String type, ShopOrder o) {
        return new OrderEvent(type, o.getId(), o.getCustomerEmail(), o.getProductId(),
                o.getProductName(), o.getQuantity(), o.getTotal(), Instant.now());
    }
}
