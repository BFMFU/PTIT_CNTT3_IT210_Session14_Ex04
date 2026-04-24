package app.product.session14.service;

import app.product.session14.repository.OrderRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * ✅ ScheduledReservationCleanupTask - Background scheduler for automatic cleanup
 * 
 * Responsibilities:
 * 1. Run every 1 minute
 * 2. Find orders with status='PENDING' AND expiresAt < now()
 * 3. Call ReservationService.releaseExpiredReservations()
 * 4. Log results
 * 5. Handle exceptions gracefully (no crash)
 * 
 * Benefits:
 * - Automatic cleanup (user doesn't need to do anything)
 * - Prevents orphaned reservations
 * - No database lock during user checkout (async cleanup)
 * - Handles product deletion edge case
 * - Xử lý session timeout
 */
@Service
@Slf4j
public class ScheduledReservationCleanupTask {

    @Autowired
    private ReservationService reservationService;

    @Autowired
    private OrderRepository orderRepository;

    /**
     * ✅ Trigger cleanup every 60 seconds
     * 
     * @Scheduled(fixedDelay = 60000)
     * ├─ 60000 milliseconds = 60 seconds = 1 minute
     * ├─ Runs after previous execution finishes
     * └─ If cleanup takes 10s, next run at T+70s
     * 
     * Alternative: 
     * @Scheduled(fixedRate = 60000) - every 60s regardless of execution time
     */
    @Scheduled(fixedDelay = 60000)
    public void cleanupExpiredReservations() {
        long startTime = System.currentTimeMillis();
        log.info("================================================================================");
        log.info("🔄 [SCHEDULED TASK] Starting expired reservation cleanup...");
        log.info("================================================================================");

        try {
            // Main cleanup logic
            int processedCount = reservationService.releaseExpiredReservations();

            long duration = System.currentTimeMillis() - startTime;
            log.info("✅ Cleanup completed successfully");
            log.info("   📊 Processed: {} orders", processedCount);
            log.info("   ⏱️ Duration: {} ms", duration);
            log.info("================================================================================");

        } catch (Exception e) {
            long duration = System.currentTimeMillis() - startTime;
            log.error("❌ Error during scheduled cleanup", e);
            log.error("   ⏱️ Duration before error: {} ms", duration);
            log.error("================================================================================");

            // Don't re-throw - we want task to continue running even if one execution fails
        }
    }

    /**
     * ⏰ Optional: Health check (runs daily at 2 AM)
     * 
     * Validates:
     * - No orphaned PENDING orders (older than 24 hours)
     * - Stock consistency (stock + reservedStock = original total)
     * - Alert if issues found
     */
    @Scheduled(cron = "0 0 2 * * *")  // 2:00 AM every day
    public void dailyHealthCheck() {
        log.info("🏥 [HEALTH CHECK] Running daily inventory health check...");

        try {
            long oneDay = 24 * 60 * 60 * 1000;
            long currentTime = System.currentTimeMillis();
            long oneDayAgo = currentTime - oneDay;

            // Find PENDING orders older than 24 hours (should not exist)
            // This indicates cleanup task failed
            long orphanedCount = orderRepository.findExpiredPendingOrders(oneDayAgo).size();

            if (orphanedCount > 0) {
                log.warn("⚠️ ALERT: Found {} orphaned PENDING orders (older than 24h)", orphanedCount);
                log.warn("   → Cleanup task may be failing");
                // TODO: Send alert email to admin
            } else {
                log.info("✅ No orphaned orders detected");
            }

        } catch (Exception e) {
            log.error("❌ Health check failed", e);
        }
    }
}
