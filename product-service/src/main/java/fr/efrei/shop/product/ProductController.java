package fr.efrei.shop.product;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@RestController
@RequestMapping("/api/products")
public class ProductController {

    private final ProductRepository repository;

    public ProductController(ProductRepository repository) {
        this.repository = repository;
    }

    @GetMapping
    public List<Product> findAll() {
        return repository.findAll();
    }

    @GetMapping("/{id}")
    public Product findById(@PathVariable Long id) {
        return repository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Produit " + id + " introuvable"));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Product create(@Valid @RequestBody Product product) {
        product.setId(null);
        return repository.save(product);
    }

    @PutMapping("/{id}")
    public Product update(@PathVariable Long id, @Valid @RequestBody Product product) {
        if (!repository.existsById(id)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Produit " + id + " introuvable");
        }
        product.setId(id);
        return repository.save(product);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Long id) {
        repository.deleteById(id);
    }

    /** Appelé par order-service pour réserver du stock lors d'une commande. */
    @PostMapping("/{id}/reserve")
    @Transactional
    public Product reserve(@PathVariable Long id, @RequestBody ReserveRequest request) {
        Product product = findById(id);
        if (repository.decrementStock(id, request.quantity()) == 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Stock insuffisant pour le produit " + id + " (disponible : " + product.getStock() + ")");
        }
        return repository.findById(id).orElseThrow();
    }

    /** Appelé par order-service lors de l'annulation d'une commande : remet le stock. */
    @PostMapping("/{id}/release")
    @Transactional
    public Product release(@PathVariable Long id, @RequestBody ReserveRequest request) {
        Product product = findById(id);
        product.setStock(product.getStock() + request.quantity());
        return repository.save(product);
    }

    public record ReserveRequest(@Min(1) int quantity) {
    }
}
