package app.product.session14;

import app.product.session14.exception.*;
import app.product.session14.model.dto.CheckoutResponse;
import app.product.session14.model.entity.Order;
import app.product.session14.model.entity.Product;
import app.product.session14.repository.OrderRepository;
import app.product.session14.repository.ProductRepository;
import app.product.session14.service.ReservationService;
import lombok.extern.slf4j.Slf4j;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import static org.junit.jupiter.api.Assertions.*;

/**
 * ✅ Integration Tests for Inventory Reservation System
 * 
 * Test Scenarios:
 * 1. ✅ Normal checkout (15 min reservation)
 * 2. ✅ Payment confirmation (convert reserved → permanent)
 * 3. ✅ Expired order cleanup (auto-release after 15 min)
 * 4. ✅ Insufficient stock (sold out)
 * 5. ✅ Concurrent checkout (race condition via optimistic lock)
 * 6. ✅ Product deletion during payment
 * 7. ✅ Order cancellation
 */
@SpringBootTest
@ActiveProfiles("test")
@Slf4j
public class InventoryReservationIntegrationTests {

    @Autowired
    private ReservationService reservationService;

    @Autowired
    private ProductRepository productRepository;

    @Autowired
    private OrderRepository orderRepository;

    private Product testProduct;
    private Long customerId = 100L;

    @BeforeEach
    public void setup() {
        // Clean up before each test
        orderRepository.deleteAll();
        productRepository.deleteAll();

        // Create test product: iPhone 15, stock=10
        testProduct = new Product();
        testProduct.setProductName("iPhone 15 Pro");
        testProduct.setSku("IPHONE-15-PRO");
        testProduct.setPrice(999.99);
        testProduct.setStock(10);
        testProduct.setReservedStock(0);
        testProduct.setVersion(0);
        testProduct.setCreatedAt(System.currentTimeMillis());
        testProduct = productRepository.save(testProduct);

        log.info("✅ Setup complete: Product created with stock=10");
    }

    /**
     * ✅ TEST 1: Normal Checkout Flow
     * 
     * Scenario:
     * - Customer checkout 2 units
     * - Expect: stock=10, reserved=2
     * - Order status=PENDING
     * - Response contains orderId & expiresAt
     */
    @Test
    public void testNormalCheckout() {
        log.info("\n🧪 TEST 1: Normal Checkout");

        // Action
        CheckoutResponse response = reservationService.checkout(
            testProduct.getId(), 2, customerId);

        // Verify response
        assertTrue(response.isSuccess(), "Checkout should succeed");
        assertEquals("SUCCESS", response.getCode());
        assertNotNull(response.getData());
        assertNotNull(response.getData().getOrderId());
        assertNotNull(response.getData().getOrderNumber());
        assertTrue(response.getData().getOrderNumber().startsWith("ORDER-"));

        // Verify stock after checkout
        Product product = productRepository.findById(testProduct.getId()).orElseThrow();
        assertEquals(10, product.getStock(), "Stock should NOT decrease at checkout");
        assertEquals(2, product.getReservedStock(), "ReservedStock should be 2");

        // Verify order
        Order order = orderRepository.findById(response.getData().getOrderId()).orElseThrow();
        assertEquals("PENDING", order.getStatus());
        assertEquals(2, order.getQuantity());
        assertEquals(customerId, order.getCustomerId());

        log.info("✅ TEST 1 PASSED");
    }

    /**
     * ✅ TEST 2: Payment Confirmation
     * 
     * Scenario:
     * - Checkout 2 units (reserved=2)
     * - Confirm payment
     * - Expect: stock=8 (10-2), reserved=0
     * - Order status=PAID
     */
    @Test
    public void testPaymentConfirmation() {
        log.info("\n🧪 TEST 2: Payment Confirmation");

        // Step 1: Checkout
        CheckoutResponse checkoutResponse = reservationService.checkout(
            testProduct.getId(), 3, customerId);
        assertTrue(checkoutResponse.isSuccess());
        Long orderId = checkoutResponse.getData().getOrderId();

        // Verify after checkout
        Product afterCheckout = productRepository.findById(testProduct.getId()).orElseThrow();
        assertEquals(10, afterCheckout.getStock());
        assertEquals(3, afterCheckout.getReservedStock());

        // Step 2: Confirm payment
        CheckoutResponse paymentResponse = reservationService.confirmPayment(orderId);
        assertTrue(paymentResponse.isSuccess(), "Payment confirmation should succeed");

        // Verify after payment
        Product afterPayment = productRepository.findById(testProduct.getId()).orElseThrow();
        assertEquals(7, afterPayment.getStock(), "Stock should decrease by 3");
        assertEquals(0, afterPayment.getReservedStock(), "Reserved should clear");

        Order order = orderRepository.findById(orderId).orElseThrow();
        assertEquals("PAID", order.getStatus());

        log.info("✅ TEST 2 PASSED");
    }

    /**
     * ✅ TEST 3: Sold Out (Insufficient Stock)
     * 
     * Scenario:
     * - Checkout more than available
     * - Expect: InsufficientStockException
     * - Response code = SOLD_OUT
     */
    @Test
    public void testSoldOut() {
        log.info("\n🧪 TEST 3: Sold Out");

        // Action: Try to checkout 15 units (only 10 available)
        CheckoutResponse response = reservationService.checkout(
            testProduct.getId(), 15, customerId);

        // Verify
        assertFalse(response.isSuccess(), "Checkout should fail");
        assertEquals("SOLD_OUT", response.getCode());
        assertTrue(response.getMessage().contains("hết hàng"));

        // Stock should not change
        Product product = productRepository.findById(testProduct.getId()).orElseThrow();
        assertEquals(10, product.getStock());
        assertEquals(0, product.getReservedStock());

        log.info("✅ TEST 3 PASSED");
    }

    /**
     * ✅ TEST 4: Concurrent Checkout (Optimistic Lock)
     * 
     * Scenario:
     * - Thread A: Checkout 5 units
     * - Thread B: Checkout 5 units (concurrent)
     * - One may get OptimisticLockException but retry logic handles it
     * - Both should succeed eventually (with retry)
     * - Final: reserved should be 10 (full stock reserved)
     */
    @Test
    public void testConcurrentCheckout() throws InterruptedException {
        log.info("\n🧪 TEST 4: Concurrent Checkout (Optimistic Lock)");

        Thread thread1 = new Thread(() -> {
            CheckoutResponse response = reservationService.checkout(
                testProduct.getId(), 5, 101L);
            log.info("Thread 1: {}", response.isSuccess() ? "SUCCESS" : "FAILED");
            assertTrue(response.isSuccess(), "Thread 1 checkout should succeed");
        });

        Thread thread2 = new Thread(() -> {
            CheckoutResponse response = reservationService.checkout(
                testProduct.getId(), 5, 102L);
            log.info("Thread 2: {}", response.isSuccess() ? "SUCCESS" : "FAILED");
            assertTrue(response.isSuccess(), "Thread 2 checkout should succeed");
        });

        thread1.start();
        thread2.start();

        thread1.join();
        thread2.join();

        // Verify final state
        Product product = productRepository.findById(testProduct.getId()).orElseThrow();
        assertEquals(10, product.getReservedStock(), "Both reservations should succeed");

        log.info("✅ TEST 4 PASSED");
    }

    /**
     * ✅ TEST 5: Expired Order Cleanup
     * 
     * Scenario:
     * - Checkout 2 units (reserved=2)
     * - Simulate expiry (modify expiresAt to past)
     * - Run cleanup task
     * - Expect: reserved=0, stock=10 (restored)
     * - Order status=EXPIRED
     */
    @Test
    public void testExpiredOrderCleanup() {
        log.info("\n🧪 TEST 5: Expired Order Cleanup");

        // Step 1: Checkout
        CheckoutResponse checkoutResponse = reservationService.checkout(
            testProduct.getId(), 2, customerId);
        assertTrue(checkoutResponse.isSuccess());
        Long orderId = checkoutResponse.getData().getOrderId();

        // Step 2: Simulate expiry by modifying order
        Order order = orderRepository.findById(orderId).orElseThrow();
        order.setExpiresAt(System.currentTimeMillis() - 1000); // Expired 1 second ago
        orderRepository.save(order);

        // Verify before cleanup
        Product beforeCleanup = productRepository.findById(testProduct.getId()).orElseThrow();
        assertEquals(2, beforeCleanup.getReservedStock());

        // Step 3: Run cleanup (call directly, or wait for scheduled task)
        int processedCount = reservationService.releaseExpiredReservations();
        assertTrue(processedCount > 0, "At least 1 order should be processed");

        // Verify after cleanup
        Product afterCleanup = productRepository.findById(testProduct.getId()).orElseThrow();
        assertEquals(0, afterCleanup.getReservedStock(), "Reserved should be released");
        assertEquals(10, afterCleanup.getStock(), "Stock should be restored");

        Order expiredOrder = orderRepository.findById(orderId).orElseThrow();
        assertEquals("EXPIRED", expiredOrder.getStatus());

        log.info("✅ TEST 5 PASSED");
    }

    /**
     * ✅ TEST 6: Product Deleted During Cleanup
     * 
     * Scenario:
     * - Checkout 2 units
     * - Delete product
     * - Run cleanup (should handle gracefully)
     * - Expect: No crash, order marked EXPIRED
     */
    @Test
    public void testProductDeletedDuringCleanup() {
        log.info("\n🧪 TEST 6: Product Deleted During Cleanup");

        // Step 1: Checkout
        CheckoutResponse checkoutResponse = reservationService.checkout(
            testProduct.getId(), 2, customerId);
        assertTrue(checkoutResponse.isSuccess());
        Long orderId = checkoutResponse.getData().getOrderId();

        // Step 2: Expire the order
        Order order = orderRepository.findById(orderId).orElseThrow();
        order.setExpiresAt(System.currentTimeMillis() - 1000);
        orderRepository.save(order);

        // Step 3: Delete product
        productRepository.deleteById(testProduct.getId());

        // Step 4: Run cleanup (should not crash)
        assertDoesNotThrow(() -> {
            int processedCount = reservationService.releaseExpiredReservations();
            log.info("Cleanup processed {} orders", processedCount);
        });

        // Verify order marked as EXPIRED (graceful handling)
        Order expiredOrder = orderRepository.findById(orderId).orElseThrow();
        assertEquals("EXPIRED", expiredOrder.getStatus());

        log.info("✅ TEST 6 PASSED");
    }

    /**
     * ✅ TEST 7: User Cancellation
     * 
     * Scenario:
     * - Checkout 3 units
     * - User cancels order
     * - Expect: reserved=0, stock=10
     * - Order status=CANCELLED
     */
    @Test
    public void testUserCancellation() {
        log.info("\n🧪 TEST 7: User Cancellation");

        // Step 1: Checkout
        CheckoutResponse checkoutResponse = reservationService.checkout(
            testProduct.getId(), 3, customerId);
        assertTrue(checkoutResponse.isSuccess());
        Long orderId = checkoutResponse.getData().getOrderId();

        // Verify after checkout
        Product beforeCancel = productRepository.findById(testProduct.getId()).orElseThrow();
        assertEquals(3, beforeCancel.getReservedStock());

        // Step 2: Cancel order
        CheckoutResponse cancelResponse = reservationService.cancelOrder(orderId);
        assertTrue(cancelResponse.isSuccess(), "Cancellation should succeed");

        // Verify after cancellation
        Product afterCancel = productRepository.findById(testProduct.getId()).orElseThrow();
        assertEquals(0, afterCancel.getReservedStock(), "Reserved should be 0");
        assertEquals(10, afterCancel.getStock(), "Stock should be restored");

        Order cancelledOrder = orderRepository.findById(orderId).orElseThrow();
        assertEquals("CANCELLED", cancelledOrder.getStatus());

        log.info("✅ TEST 7 PASSED");
    }

    /**
     * ✅ TEST 8: Multiple Sequential Orders
     * 
     * Scenario:
     * - Customer 1: Checkout 3 units (reserved=3)
     * - Customer 2: Checkout 4 units (reserved=7)
     * - Customer 3: Try checkout 5 units (should fail: only 3 available)
     * - Customer 1 pays: stock=7, reserved=4
     * - Customer 2 pays: stock=3, reserved=0
     */
    @Test
    public void testMultipleSequentialOrders() {
        log.info("\n🧪 TEST 8: Multiple Sequential Orders");

        // Customer 1: Checkout 3
        CheckoutResponse order1 = reservationService.checkout(
            testProduct.getId(), 3, 101L);
        assertTrue(order1.isSuccess());
        Long orderId1 = order1.getData().getOrderId();

        // Verify: reserved=3
        Product after1 = productRepository.findById(testProduct.getId()).orElseThrow();
        assertEquals(3, after1.getReservedStock());
        assertEquals(10, after1.getStock());

        // Customer 2: Checkout 4
        CheckoutResponse order2 = reservationService.checkout(
            testProduct.getId(), 4, 102L);
        assertTrue(order2.isSuccess());
        Long orderId2 = order2.getData().getOrderId();

        // Verify: reserved=7
        Product after2 = productRepository.findById(testProduct.getId()).orElseThrow();
        assertEquals(7, after2.getReservedStock());
        assertEquals(10, after2.getStock());

        // Customer 3: Try checkout 5 (fail)
        CheckoutResponse order3 = reservationService.checkout(
            testProduct.getId(), 5, 103L);
        assertFalse(order3.isSuccess(), "Should fail - only 3 available");
        assertEquals("SOLD_OUT", order3.getCode());

        // Customer 1 pays
        CheckoutResponse payment1 = reservationService.confirmPayment(orderId1);
        assertTrue(payment1.isSuccess());
        Product after1Pay = productRepository.findById(testProduct.getId()).orElseThrow();
        assertEquals(4, after1Pay.getReservedStock(), "reserved = 7-3 = 4");
        assertEquals(7, after1Pay.getStock(), "stock = 10-3 = 7");

        // Customer 2 pays
        CheckoutResponse payment2 = reservationService.confirmPayment(orderId2);
        assertTrue(payment2.isSuccess());
        Product after2Pay = productRepository.findById(testProduct.getId()).orElseThrow();
        assertEquals(0, after2Pay.getReservedStock());
        assertEquals(3, after2Pay.getStock(), "stock = 7-4 = 3");

        // Now Customer 4 can checkout 3
        CheckoutResponse order4 = reservationService.checkout(
            testProduct.getId(), 3, 104L);
        assertTrue(order4.isSuccess(), "Should succeed - 3 available");

        log.info("✅ TEST 8 PASSED");
    }
}
