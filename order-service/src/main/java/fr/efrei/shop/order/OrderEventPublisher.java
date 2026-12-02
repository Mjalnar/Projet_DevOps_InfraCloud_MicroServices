package fr.efrei.shop.order;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;

@Component
public class OrderEventPublisher {

    private static final Logger log = LoggerFactory.getLogger(OrderEventPublisher.class);

    private final RabbitTemplate rabbitTemplate;

    public OrderEventPublisher(RabbitTemplate rabbitTemplate) {
        this.rabbitTemplate = rabbitTemplate;
    }

    public void publish(String routingKey, OrderEvent event) {
        try {
            rabbitTemplate.convertAndSend(MessagingConfig.EXCHANGE, routingKey, event);
            log.info("Événement publié [{}] commande #{}", routingKey, event.orderId());
        } catch (AmqpException e) {
            // La commande reste valide même si le broker est indisponible (amélioration possible : outbox pattern)
            log.warn("Impossible de publier l'événement {} : {}", routingKey, e.getMessage());
        }
    }
}
