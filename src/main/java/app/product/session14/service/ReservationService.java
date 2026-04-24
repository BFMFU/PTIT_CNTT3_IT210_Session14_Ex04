package app.product.session14.service;

import app.product.session14.exception.*;
import app.product.session14.model.dto.CheckoutResponse;
import app.product.session14.model.entity.Order;
import app.product.session14.model.entity.Product;
import app.product.session14.model.entity.Wallet;
import app.product.session14.repository.OrderRepository;
import app.product.session14.repository.ProductRepository;
import app.product.session14.repository.WalletRepository;
import jakarta.persistence.LockModeType;
import jakarta.persistence.OptimisticLockException;
import lombok.extern.slf4j.Slf4j;
import org.hibernate.Session;
import org.hibernate.SessionFactory;
import org.hibernate.Transaction;
import org.hibernate.exception.LockAcquisitionException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.UUID;

/**
 * ✅ ReservationService - Core business logic for 15-minute inventory reservation
 * 
 * SOLUTION 2: Scheduled Task + Optimistic Locking Strategy
 * 
 * Responsibilities:
 * 1. ✅ Reserve stock during checkout (PESSIMISTIC LOCK)
 * 2. ✅ Handle payment confirmation (Update reserved → permanent)
 * 3. ✅ Cleanup expired reservations (via scheduled task)
 * 4. ✅ Implement retry logic with exponential backoff
 * 
 * Key Features:
 * - Non-blocking checkout (fast path)
 * - Automatic cleanup after 15 minutes
 * - Optimistic lock to prevent race conditions
 * - Comprehensive exception handling
 * - Full transaction atomicity (all-or-nothing)
 */
@Service
@Slf4j
public class ReservationService {

    @Autowired
    private SessionFactory sessionFactory;

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private ProductRepository productRepository;

    @Autowired
    private WalletRepository walletRepository;

    // Constants
    private static final long RESERVATION_DURATION_MINUTES = 15;
    private static final long RESERVATION_DURATION_MS = RESERVATION_DURATION_MINUTES * 60 * 1000;
    private static final int MAX_RETRY_ATTEMPTS = 3;
    private static final long RETRY_BACKOFF_BASE_MS = 100;

    /**
     * ✅ MAIN: Checkout & Reserve Stock
     * 
     * Flow:
     * 1. Validate input (productId, quantity, customerId)
     * 2. Load Product with PESSIMISTIC_WRITE lock (FOR UPDATE)
     * 3. Double-check available stock
     * 4. Reserve stock (productId.reservedStock += quantity)
     * 5. Create Order with PENDING status
     * 6. Commit transaction
     * 7. Return immediately (FAST PATH)
     * 
     * @param productId Product to reserve
     * @param quantity Qty to reserve
     * @param customerId Customer ID
     * @return CheckoutResponse with orderId & expiresAt
     */
    public CheckoutResponse checkout(Long productId, Integer quantity, Long customerId) {
        log.info("🛒 Checkout: Product={}, Qty={}, Customer={}", productId, quantity, customerId);

        // Step 1: Validate input
        if (productId == null || productId <= 0) {
            log.warn("❌ Invalid productId: {}", productId);
            return CheckoutResponse.invalidInput("productId không hợp lệ");
        }

        if (quantity == null || quantity <= 0) {
            log.warn("❌ Invalid quantity: {}", quantity);
            return CheckoutResponse.invalidInput("quantity phải > 0");
        }

        if (customerId == null || customerId <= 0) {
            log.warn("❌ Invalid customerId: {}", customerId);
            return CheckoutResponse.invalidInput("customerId không hợp lệ");
        }

        // Step 2: Check wallet balance (without lock)
        try {
            Wallet wallet = walletRepository.findByCustomerId(customerId)
                .orElseThrow(() -> new InsufficientBalanceException("Khách hàng không có ví"));
            
            // Note: We'll defer actual balance deduction until payment confirmation
            log.info("✓ Wallet found for customer {}, balance: {}", customerId, wallet.getBalance());
        } catch (Exception e) {
            log.warn("❌ Wallet check failed: {}", e.getMessage());
            return CheckoutResponse.insufficientBalance();
        }

        // Step 3: Try checkout with retries (handle OptimisticLock)
        int attempt = 0;
        while (attempt < MAX_RETRY_ATTEMPTS) {
            attempt++;
            try {
                log.info("📍 Attempt {}/{} for checkout", attempt, MAX_RETRY_ATTEMPTS);
                return performCheckoutWithLock(productId, quantity, customerId);

            } catch (OptimisticLockException e) {
                log.warn("⚠️ Attempt {}: OptimisticLockException - version conflict", attempt);
                
                if (attempt >= MAX_RETRY_ATTEMPTS) {
                    log.error("❌ All {} retries exhausted", MAX_RETRY_ATTEMPTS);
                    return CheckoutResponse.systemBusy();
                }

                // Exponential backoff: 100ms, 200ms, 400ms
                long backoffMs = RETRY_BACKOFF_BASE_MS * attempt;
                log.info("⏳ Backoff {} ms before retry", backoffMs);
                try {
                    Thread.sleep(backoffMs);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    log.error("❌ Interrupted during backoff");
                    return CheckoutResponse.systemBusy();
                }

            } catch (LockAcquisitionException e) {
                log.error("❌ Database lock acquisition timeout");
                return CheckoutResponse.systemBusy();

            } catch (ProductNotFoundException e) {
                log.error("❌ Product not found");
                return CheckoutResponse.productNotFound();

            } catch (InsufficientStockException e) {
                log.warn("❌ Insufficient stock: {}", e.getMessage());
                return CheckoutResponse.soldOut("Sản phẩm");

            } catch (Exception e) {
                log.error("❌ Unexpected error during checkout", e);
                return CheckoutResponse.error(e.getMessage());
            }
        }

        return CheckoutResponse.systemBusy();
    }

    /**
     * ✅ Internal: Perform checkout with pessimistic lock
     * 
     * Transaction scope:
     * - Load Product with FOR_UPDATE
     * - Validate stock
     * - Reserve stock (reservedStock += quantity)
     * - Create Order with PENDING status
     * - Commit (atomic)
     * 
     * On error:
     * - Rollback automatically
     * - Exception propagates to caller
     */
    private CheckoutResponse performCheckoutWithLock(
            Long productId, Integer quantity, Long customerId) {

        Session session = sessionFactory.openSession();
        Transaction tx = null;

        try {
            tx = session.beginTransaction();
            log.debug("✓ Transaction started");

            // Load Product with PESSIMISTIC_WRITE lock (SELECT ... FOR UPDATE)
            Product product = session.createQuery(
                    "FROM Product WHERE id = :id",
                    Product.class)
                .setLockMode(LockModeType.PESSIMISTIC_WRITE)
                .setParameter("id", productId)
                .uniqueResult();

            if (product == null) {
                log.warn("❌ Product not found: {}", productId);
                throw new ProductNotFoundException("Sản phẩm không tồn tại");
            }

            log.info("✓ Product loaded: {}, Stock: {}, Reserved: {}",
                    product.getId(), product.getStock(), product.getReservedStock());

            // Double-check available stock (within lock)
            int available = product.getStock() - product.getReservedStock();
            if (available < quantity) {
                log.warn("❌ Insufficient stock: available={}, requested={}", available, quantity);
                throw new InsufficientStockException(
                    String.format("Chỉ còn %d sản phẩm", available));
            }

            // Reserve stock
            product.setReservedStock(product.getReservedStock() + quantity);
            product.setUpdatedAt(System.currentTimeMillis());
            session.update(product);
            log.info("✓ Stock reserved: reservedStock now = {}", product.getReservedStock());

            // Create Order
            Order order = new Order();
            order.setCustomerId(customerId);
            order.setOrderNumber(generateOrderNumber());
            order.setProductId(productId);
            order.setQuantity(quantity);
            order.setStatus("PENDING");
            order.setTotalAmount(product.getPrice() * quantity);
            order.setCreatedAt(System.currentTimeMillis());
            order.setExpiresAt(System.currentTimeMillis() + RESERVATION_DURATION_MS);
            order.setUpdatedAt(System.currentTimeMillis());

            session.save(order);
            log.info("✓ Order created: {}, expiresAt: {}",
                    order.getOrderNumber(), order.getExpiresAt());

            // Commit transaction
            tx.commit();
            log.info("✓ Transaction committed - Checkout successful");

            return CheckoutResponse.success(order.getId(), order.getOrderNumber(), order.getExpiresAt());

        } catch (OptimisticLockException | LockAcquisitionException e) {
            // Re-throw for retry logic
            if (tx != null) tx.rollback();
            throw e;

        } catch (Exception e) {
            if (tx != null) {
                try {
                    tx.rollback();
                    log.warn("✓ Transaction rolled back due to exception");
                } catch (Exception rollbackEx) {
                    log.error("❌ Error during rollback", rollbackEx);
                }
            }
            throw e;

        } finally {
            session.close();
        }
    }

    /**
     * ✅ Payment Confirmation: Convert reserved → permanent stock reduction
     * 
     * Called when payment gateway confirms payment success.
     * 
     * Flow:
     * 1. Load Order (should be PENDING)
     * 2. Verify payment status
     * 3. Load Product with lock
     * 4. Reduce permanent stock (stock -= quantity)
     * 5. Clear reservation (reservedStock -= quantity)
     * 6. Update Order.status = "PAID"
     * 7. Commit
     * 
     * @param orderId Order ID to confirm
     * @return CheckoutResponse indicating success/failure
     */
    public CheckoutResponse confirmPayment(Long orderId) {
        log.info("💳 Payment Confirmation: Order={}", orderId);

        Session session = sessionFactory.openSession();
        Transaction tx = null;

        try {
            tx = session.beginTransaction();

            // Load Order
            Order order = session.get(Order.class, orderId);
            if (order == null) {
                log.error("❌ Order not found: {}", orderId);
                throw new OrderNotFoundException("Đơn hàng không tồn tại");
            }

            if (!order.getStatus().equals("PENDING")) {
                log.warn("❌ Order not in PENDING status: {}", order.getStatus());
                throw new OrderExpiredException("Đơn hàng không ở trạng thái chờ thanh toán");
            }

            if (order.isExpired()) {
                log.warn("❌ Order expired: {}", orderId);
                order.setStatus("EXPIRED");
                session.update(order);
                tx.commit();
                throw new OrderExpiredException("Đơn hàng đã hết hạn");
            }

            // Load Product with lock
            Product product = session.createQuery(
                    "FROM Product WHERE id = :id",
                    Product.class)
                .setLockMode(LockModeType.PESSIMISTIC_WRITE)
                .setParameter("id", order.getProductId())
                .uniqueResult();

            if (product == null) {
                log.warn("⚠️ Product deleted but order exists: {}", order.getProductId());
                // Product was deleted - still mark order as paid
                order.setStatus("PAID");
                session.update(order);
                tx.commit();
                log.info("✓ Order marked as PAID (product was deleted)");
                return CheckoutResponse.success(order.getId(), order.getOrderNumber(), order.getExpiresAt());
            }

            // Reduce permanent stock
            product.setStock(product.getStock() - order.getQuantity());
            product.setReservedStock(product.getReservedStock() - order.getQuantity());
            product.setUpdatedAt(System.currentTimeMillis());
            session.update(product);

            // Update Order status
            order.setStatus("PAID");
            order.setUpdatedAt(System.currentTimeMillis());
            session.update(order);

            tx.commit();
            log.info("✓ Payment confirmed: Order={}, Stock now={}", 
                    orderId, product.getStock());

            return CheckoutResponse.success(order.getId(), order.getOrderNumber(), order.getExpiresAt());

        } catch (Exception e) {
            if (tx != null) {
                try {
                    tx.rollback();
                } catch (Exception rollbackEx) {
                    log.error("❌ Error during rollback", rollbackEx);
                }
            }
            log.error("❌ Payment confirmation failed", e);
            return CheckoutResponse.error(e.getMessage());

        } finally {
            session.close();
        }
    }

    /**
     * ✅ Release Expired Reservations (Scheduled Task)
     * 
     * Called by ScheduledTask every 1 minute.
     * 
     * Flow:
     * 1. Query: Order.status='PENDING' AND expiresAt < now
     * 2. FOR EACH expired order:
     *    a. Load Product with lock
     *    b. If product exists: Reduce reservedStock, increase stock
     *    c. Mark order as EXPIRED
     *    d. Commit or rollback on error
     *    e. Retry up to 3 times on OptimisticLock
     * 3. Log summary
     * 
     * @return Number of orders processed
     */
    public int releaseExpiredReservations() {
        log.info("🔄 [SCHEDULED] Releasing expired reservations...");

        long currentTime = System.currentTimeMillis();

        // Fetch expired orders (PENDING + past deadline)
        java.util.List<Order> expiredOrders = orderRepository.findExpiredPendingOrders(currentTime);

        if (expiredOrders.isEmpty()) {
            log.info("✓ No expired orders found");
            return 0;
        }

        log.info("📍 Found {} expired orders to release", expiredOrders.size());

        int processedCount = 0;
        int failedCount = 0;

        for (Order expiredOrder : expiredOrders) {
            try {
                releaseOrderReservationWithRetry(expiredOrder, 0);
                processedCount++;

            } catch (Exception e) {
                log.error("❌ Failed to release order {}: {}", expiredOrder.getId(), e.getMessage());
                failedCount++;
            }
        }

        log.info("✅ Scheduled cleanup complete: Processed={}, Failed={}", 
                processedCount, failedCount);
        return processedCount;
    }

    /**
     * ✅ Internal: Release single order reservation (with retry logic)
     * 
     * Retry on OptimisticLockException (max 3 attempts)
     */
    private void releaseOrderReservationWithRetry(Order expiredOrder, int attemptNumber) {
        if (attemptNumber >= MAX_RETRY_ATTEMPTS) {
            log.error("❌ Max retries ({}) exceeded for order {}", 
                    MAX_RETRY_ATTEMPTS, expiredOrder.getId());
            throw new ReservationLockException(
                String.format("Failed to release after %d retries", MAX_RETRY_ATTEMPTS));
        }

        Session session = sessionFactory.openSession();
        Transaction tx = null;

        try {
            tx = session.beginTransaction();

            // Load Product with PESSIMISTIC_WRITE lock
            Product product = session.createQuery(
                    "FROM Product WHERE id = :id",
                    Product.class)
                .setLockMode(LockModeType.PESSIMISTIC_WRITE)
                .setParameter("id", expiredOrder.getProductId())
                .uniqueResult();

            if (product == null) {
                // Product was deleted - just mark order as EXPIRED
                log.warn("⚠️ Product {} deleted, skipping stock release", expiredOrder.getProductId());
                Order order = session.get(Order.class, expiredOrder.getId());
                if (order != null) {
                    order.setStatus("EXPIRED");
                    order.setUpdatedAt(System.currentTimeMillis());
                    session.update(order);
                }
                tx.commit();
                return;
            }

            // Reduce reserved stock and restore to available
            product.setReservedStock(product.getReservedStock() - expiredOrder.getQuantity());
            product.setStock(product.getStock() + expiredOrder.getQuantity());
            product.setUpdatedAt(System.currentTimeMillis());
            session.update(product);

            // Update order status
            Order order = session.get(Order.class, expiredOrder.getId());
            order.setStatus("EXPIRED");
            order.setUpdatedAt(System.currentTimeMillis());
            session.update(order);

            tx.commit();
            log.info("✅ Released reservation for order {}: reservedStock={}, stock={}",
                    expiredOrder.getId(), product.getReservedStock(), product.getStock());

        } catch (OptimisticLockException e) {
            if (tx != null) {
                try {
                    tx.rollback();
                } catch (Exception ex) {
                    log.error("Error during rollback", ex);
                }
            }

            log.warn("⚠️ OptimisticLock on attempt {}, retrying...", attemptNumber + 1);

            // Exponential backoff
            long backoffMs = RETRY_BACKOFF_BASE_MS * (attemptNumber + 1);
            try {
                Thread.sleep(backoffMs);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
            }

            // Retry
            releaseOrderReservationWithRetry(expiredOrder, attemptNumber + 1);

        } catch (Exception e) {
            if (tx != null) {
                try {
                    tx.rollback();
                } catch (Exception rollbackEx) {
                    log.error("Error during rollback", rollbackEx);
                }
            }
            log.error("❌ Error releasing reservation", e);
            throw new ReservationLockException("Failed to release reservation", e);

        } finally {
            session.close();
        }
    }

    /**
     * ✅ Cancel Order (User-initiated)
     * 
     * Flow:
     * 1. Load Order
     * 2. If status != PENDING: Error
     * 3. Release reservation (reverse the checkout)
     * 4. Mark as CANCELLED
     * 5. Commit
     * 
     * @param orderId Order to cancel
     * @return Result message
     */
    public CheckoutResponse cancelOrder(Long orderId) {
        log.info("❌ Cancelling order: {}", orderId);

        Session session = sessionFactory.openSession();
        Transaction tx = null;

        try {
            tx = session.beginTransaction();

            Order order = session.get(Order.class, orderId);
            if (order == null) {
                throw new OrderNotFoundException("Đơn hàng không tồn tại");
            }

            if (!order.getStatus().equals("PENDING")) {
                throw new OrderExpiredException(
                    "Không thể hủy đơn hàng ở trạng thái: " + order.getStatus());
            }

            // Load Product
            Product product = session.createQuery(
                    "FROM Product WHERE id = :id",
                    Product.class)
                .setLockMode(LockModeType.PESSIMISTIC_WRITE)
                .setParameter("id", order.getProductId())
                .uniqueResult();

            if (product != null) {
                // Release reservation
                product.setReservedStock(product.getReservedStock() - order.getQuantity());
                product.setStock(product.getStock() + order.getQuantity());
                product.setUpdatedAt(System.currentTimeMillis());
                session.update(product);
            }

            // Cancel order
            order.setStatus("CANCELLED");
            order.setUpdatedAt(System.currentTimeMillis());
            session.update(order);

            tx.commit();
            log.info("✅ Order cancelled: {}", orderId);

            return new CheckoutResponse(true, "✅ Đã hủy đơn hàng", null, "SUCCESS");

        } catch (Exception e) {
            if (tx != null) {
                try {
                    tx.rollback();
                } catch (Exception rollbackEx) {
                    log.error("Error during rollback", rollbackEx);
                }
            }
            log.error("❌ Error cancelling order", e);
            return CheckoutResponse.error(e.getMessage());

        } finally {
            session.close();
        }
    }

    /**
     * Generate unique order number
     */
    private String generateOrderNumber() {
        // Format: ORDER-<timestamp>-<randomUUID>
        String uuid = UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        return String.format("ORDER-%d-%s", System.currentTimeMillis(), uuid);
    }
}
