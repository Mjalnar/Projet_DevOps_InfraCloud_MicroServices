package fr.efrei.shop.order;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.jayway.jsonpath.JsonPath;

import java.math.BigDecimal;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * product-service et RabbitMQ sont simulés : le test ne dépend d'aucune infrastructure.
 * Chaque test est annulé (rollback) à la fin pour rester indépendant des autres.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class OrderControllerTest {

    private static final String ORDER_JSON =
            "{\"customerEmail\":\"alice@example.com\",\"productId\":1,\"quantity\":2}";

    @Autowired
    private MockMvc mvc;

    @MockBean
    private ProductClient productClient;

    @MockBean
    private OrderEventPublisher publisher;

    private void givenProductAvailable() {
        when(productClient.reserve(1L, 2))
                .thenReturn(new ProductClient.ProductDto(1L, "Clavier", new BigDecimal("89.90"), 23));
    }

    /** Crée une commande et renvoie son identifiant (les ID ne sont pas réinitialisés entre les tests). */
    private long createOrder() throws Exception {
        givenProductAvailable();
        String body = mvc.perform(post("/api/orders").contentType(MediaType.APPLICATION_JSON).content(ORDER_JSON))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(body, "$.id")).longValue();
    }

    @Test
    void createsOrderAndPublishesEvent() throws Exception {
        givenProductAvailable();

        mvc.perform(post("/api/orders").contentType(MediaType.APPLICATION_JSON).content(ORDER_JSON))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("CREATED"))
                .andExpect(jsonPath("$.total").value(179.80));

        verify(publisher).publish(eq("order.created"), argThat(e -> e.type().equals("ORDER_CREATED")));
    }

    @Test
    void propagatesStockConflict() throws Exception {
        when(productClient.reserve(1L, 2))
                .thenThrow(new ResponseStatusException(HttpStatus.CONFLICT, "Stock insuffisant"));

        mvc.perform(post("/api/orders").contentType(MediaType.APPLICATION_JSON).content(ORDER_JSON))
                .andExpect(status().isConflict());

        verify(publisher, never()).publish(any(), any());
    }

    @Test
    void rejectsInvalidEmail() throws Exception {
        mvc.perform(post("/api/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerEmail\":\"pas-un-email\",\"productId\":1,\"quantity\":2}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void paysOrderOnlyOnce() throws Exception {
        long id = createOrder();

        mvc.perform(post("/api/orders/{id}/pay", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PAID"));
        mvc.perform(post("/api/orders/{id}/pay", id)).andExpect(status().isConflict());

        verify(publisher).publish(eq("order.paid"), any());
    }

    @Test
    void cancelReleasesStock() throws Exception {
        long id = createOrder();

        mvc.perform(post("/api/orders/{id}/cancel", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));

        verify(productClient).release(1L, 2);
        verify(publisher).publish(eq("order.cancelled"), any());
    }
}
