package fr.efrei.shop.product;

import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.List;

/** Insère un petit catalogue de démonstration si la base est vide. */
@Component
public class DataInitializer implements CommandLineRunner {

    private final ProductRepository repository;

    public DataInitializer(ProductRepository repository) {
        this.repository = repository;
    }

    @Override
    public void run(String... args) {
        if (repository.count() > 0) {
            return;
        }
        repository.saveAll(List.of(
                new Product("Clavier mécanique", "Switchs rouges, rétroéclairé", new BigDecimal("89.90"), 25),
                new Product("Souris sans fil", "Capteur 16000 DPI", new BigDecimal("49.99"), 40),
                new Product("Écran 27 pouces", "IPS, 144 Hz", new BigDecimal("279.00"), 10),
                new Product("Casque audio", "Réduction de bruit active", new BigDecimal("159.50"), 15)
        ));
    }
}
