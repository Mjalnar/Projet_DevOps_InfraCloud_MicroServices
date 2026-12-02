package fr.efrei.shop.order;

import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class MessagingConfig {

    public static final String EXCHANGE = "shop.events";

    @Bean
    public TopicExchange shopEventsExchange() {
        return new TopicExchange(EXCHANGE, true, false);
    }

    /** Sérialise les événements en JSON (lisibles par n'importe quel consommateur, ex. Node.js). */
    @Bean
    public MessageConverter jsonMessageConverter() {
        return new Jackson2JsonMessageConverter();
    }
}
