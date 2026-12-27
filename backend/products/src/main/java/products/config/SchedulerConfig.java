package products.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Pool size is spring.task.scheduling.pool.size: a stuck message broker must not delay closing auctions. */
@Configuration
@EnableScheduling
public class SchedulerConfig {
}
