package app.product.session14.repository;

import app.product.session14.model.entity.Order;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/**
 * ✅ OrderRepository - DAO for Order entity
 * 
 * Key methods for inventory reservation system:
 * 1. findExpiredPendingOrders() - For scheduled cleanup
 * 2. findByOrderNumber() - For payment verification
 * 3. findPendingOrdersByCustomer() - For customer dashboard
 */
@Repository
public interface OrderRepository extends JpaRepository<Order, Long> {

    /**
     * ✅ CRITICAL: Fetch orders that EXPIRED (passed 15 min)
     * 
     * Query:
     * - status = 'PENDING' (not yet paid)
     * - expiresAt < NOW (passed deadline)
     * - ORDER BY createdAt ASC (oldest first)
     * - LIMIT 1000 (batch processing)
     * 
     * Used by: ScheduledReservationCleanupTask
     * 
     * @param currentTime Current timestamp (System.currentTimeMillis())
     * @return List of expired PENDING orders
     */
    @Query("""
        SELECT o FROM Order o 
        WHERE o.status = 'PENDING' 
        AND o.expiresAt < :currentTime
        ORDER BY o.createdAt ASC
        LIMIT 1000
        """)
    List<Order> findExpiredPendingOrders(@Param("currentTime") Long currentTime);

    /**
     * Find order by unique order number
     * Used for payment gateway confirmation
     */
    Optional<Order> findByOrderNumber(String orderNumber);

    /**
     * Find all PENDING orders for a customer
     * Used for customer dashboard / cancel flow
     */
    @Query("""
        SELECT o FROM Order o 
        WHERE o.customerId = :customerId 
        AND o.status = 'PENDING'
        ORDER BY o.createdAt DESC
        """)
    List<Order> findPendingOrdersByCustomer(@Param("customerId") Long customerId);

    /**
     * Count active reservations for a product
     * Used for inventory dashboard
     */
    @Query("""
        SELECT COUNT(o) FROM Order o 
        WHERE o.productId = :productId 
        AND o.status IN ('PENDING', 'PAID')
        """)
    Long countActiveOrdersForProduct(@Param("productId") Long productId);
}
