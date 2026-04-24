package app.product.session14.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * ✅ SchedulingConfig - Enable Spring Scheduling
 * 
 * @EnableScheduling:
 * - Activates @Scheduled methods
 * - Required for ScheduledReservationCleanupTask
 * - Creates scheduled task executor
 */
@Configuration
@EnableScheduling
public class SchedulingConfig {
    // Configuration for Spring Task Scheduling
    // @Scheduled methods in project will now be recognized and executed
}
