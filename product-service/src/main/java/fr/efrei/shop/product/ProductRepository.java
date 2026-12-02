package fr.efrei.shop.product;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ProductRepository extends JpaRepository<Product, Long> {

    /**
     * Décrément atomique du stock : ne modifie la ligne que si le stock est suffisant.
     * clearAutomatically : vide le contexte de persistance pour que la relecture suivante voie le nouveau stock.
     * @return 1 si le stock a été réservé, 0 sinon.
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update Product p set p.stock = p.stock - :qty where p.id = :id and p.stock >= :qty")
    int decrementStock(@Param("id") Long id, @Param("qty") int qty);
}
