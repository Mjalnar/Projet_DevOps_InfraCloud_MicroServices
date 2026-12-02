package fr.efrei.shop.order;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@RestController
@RequestMapping("/api/orders")
public class OrderController {

    private final OrderRepository repository;
    private final ProductClient productClient;
    private final OrderEventPublisher publisher;

    public OrderController(OrderRepository repository, ProductClient productClient, OrderEventPublisher publisher) {
        this.repository = repository;
        this.productClient = productClient;
        this.publisher = publisher;
    }

    @GetMapping
    public List<ShopOrder> findAll() {
        return repository.findAll();
    }

    @GetMapping("/{id}")
    public ShopOrder findById(@PathVariable Long id) {
        return repository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Commande " + id + " introuvable"));
    }

    /** Crée une commande : réserve le stock via product-service (REST) puis publie ORDER_CREATED (RabbitMQ). */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ShopOrder create(@Valid @RequestBody CreateOrderRequest request) {
        ProductClient.ProductDto product = productClient.reserve(request.productId(), request.quantity());
        ShopOrder order = repository.save(new ShopOrder(
                request.customerEmail(), product.id(), product.name(), request.quantity(), product.price()));
        publisher.publish("order.created", OrderEvent.of("ORDER_CREATED", order));
        return order;
    }

    @PostMapping("/{id}/pay")
    public ShopOrder pay(@PathVariable Long id) {
        return transition(id, ShopOrder.Status.PAID, "order.paid", "ORDER_PAID");
    }

    @PostMapping("/{id}/cancel")
    public ShopOrder cancel(@PathVariable Long id) {
        return transition(id, ShopOrder.Status.CANCELLED, "order.cancelled", "ORDER_CANCELLED");
    }

    private ShopOrder transition(Long id, ShopOrder.Status target, String routingKey, String eventType) {
        ShopOrder order = findById(id);
        if (order.getStatus() != ShopOrder.Status.CREATED) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Commande " + id + " déjà " + order.getStatus());
        }
        if (target == ShopOrder.Status.CANCELLED) {
            productClient.release(order.getProductId(), order.getQuantity());
        }
        order.setStatus(target);
        repository.save(order);
        publisher.publish(routingKey, OrderEvent.of(eventType, order));
        return order;
    }

    public record CreateOrderRequest(
            @NotBlank @Email String customerEmail,
            @NotNull Long productId,
            @Min(1) int quantity) {
    }
}
