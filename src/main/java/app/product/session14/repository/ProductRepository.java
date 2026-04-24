package app.product.session14.repository;

import app.product.session14.model.entity.Product;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;

/**
 * ✅ ProductRepository - DAO for Product entity
 * 
 * Key features:
 * - Supports Optimistic Locking via @Version
 * - Custom queries for inventory checks
 */
@Repository
public interface ProductRepository extends JpaRepository<Product, Long> {

    /**
     * Find product by SKU (unique identifier)
     */
    Optional<Product> findBySku(String sku);

    /**
     * Calculate available stock (not reserved)
     * Used for displaying to customers
     * 
     * @param productId
     * @return available = stock - reservedStock
     */
    @Query("""
        SELECT (p.stock - COALESCE(p.reservedStock, 0)) 
        FROM Product p 
        WHERE p.id = :productId
        """)
    Integer findAvailableStock(@Param("productId") Long productId);

    /**
     * Find products with low stock (for monitoring)
     * 
     * @param threshold e.g., 10 (show products with stock <= 10)
     * @return List of products below threshold
     */
    @Query("""
        SELECT p FROM Product p 
        WHERE p.stock <= :threshold
        ORDER BY p.stock ASC
        """)
    java.util.List<Product> findLowStockProducts(@Param("threshold") Integer threshold);
}
