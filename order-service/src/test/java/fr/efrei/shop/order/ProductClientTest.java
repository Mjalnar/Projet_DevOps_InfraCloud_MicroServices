package fr.efrei.shop.order;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.client.RestClientTest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.server.ResponseStatusException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/** Vérifie le contrat REST avec product-service et la traduction des erreurs HTTP. */
@RestClientTest(ProductClient.class)
@TestPropertySource(properties = "services.product.url=http://product-service")
class ProductClientTest {

    @Autowired
    private ProductClient client;

    @Autowired
    private MockRestServiceServer server;

    @Test
    void reserveReturnsUpdatedProduct() {
        server.expect(requestTo("http://product-service/api/products/1/reserve"))
                .andExpect(content().json("{\"quantity\":2}"))
                .andRespond(withSuccess(
                        "{\"id\":1,\"name\":\"Clavier\",\"price\":89.90,\"stock\":23}", MediaType.APPLICATION_JSON));

        ProductClient.ProductDto product = client.reserve(1L, 2);

        assertThat(product.name()).isEqualTo("Clavier");
        assertThat(product.stock()).isEqualTo(23);
    }

    @Test
    void reserveTranslatesConflict() {
        server.expect(requestTo("http://product-service/api/products/1/reserve"))
                .andRespond(withStatus(HttpStatus.CONFLICT));

        assertThatThrownBy(() -> client.reserve(1L, 2))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(e -> ((ResponseStatusException) e).getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    void reserveTranslatesNotFound() {
        server.expect(requestTo("http://product-service/api/products/9/reserve"))
                .andRespond(withStatus(HttpStatus.NOT_FOUND));

        assertThatThrownBy(() -> client.reserve(9L, 1))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(e -> ((ResponseStatusException) e).getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);
    }
}
