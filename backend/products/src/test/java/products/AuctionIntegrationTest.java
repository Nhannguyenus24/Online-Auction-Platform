package products;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.containers.MySQLContainer;

import com.auction.rabbitmq.services.ReactiveRabbitProducer;
import com.auction.utils.TimeUtils;

/**
 * The real service on a real MySQL, because row locks cannot be mocked. There is
 * no Redis and no RabbitMQ: bidding must not need them. The timers are off, the
 * tests run the jobs themselves.
 */
@SpringBootTest(properties = {
    "spring.grpc.server.port=0",
    "server.port=0",
    "grpc.internal-token=test-token-with-at-least-32-characters",
    "metrics.interval-ms=86400000",
    "auction.close-interval-ms=86400000",
    "outbox.relay-interval-ms=86400000"
})
public abstract class AuctionIntegrationTest {
    protected static final int SELLER = 1;
    /** Users 2 to 21 are bidders. */
    protected static final int FIRST_BIDDER = 2, BIDDERS = 20;

    // One container for all test classes; Testcontainers removes it at the end of the run
    protected static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.0");

    static {
        MYSQL.start();
    }

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.r2dbc.url", () -> MYSQL.getJdbcUrl().replace("jdbc:", "r2dbc:"));
        registry.add("spring.r2dbc.username", MYSQL::getUsername);
        registry.add("spring.r2dbc.password", MYSQL::getPassword);
        registry.add("spring.flyway.url", MYSQL::getJdbcUrl);
        registry.add("spring.flyway.user", MYSQL::getUsername);
        registry.add("spring.flyway.password", MYSQL::getPassword);
    }

    @MockitoBean
    protected ReactiveRabbitProducer rabbit;

    protected final JdbcTemplate db = new JdbcTemplate(
        new DriverManagerDataSource(MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword()));

    @BeforeEach
    void resetData() {
        db.execute("SET FOREIGN_KEY_CHECKS = 0");
        for (String table : new String[] {"outbox_events", "conversations", "orders", "product_bans", "proxy_bids",
                "bids", "products", "categories", "users"}) {
            db.execute("DELETE FROM " + table);
        }
        for (int id = SELLER; id < FIRST_BIDDER + BIDDERS; id++) {
            db.update("INSERT INTO users (id, email, password_hash, full_name) VALUES (?, ?, 'x', ?)",
                id, "user" + id + "@example.com", "User " + id);
        }
        db.update("INSERT INTO categories (id, name) VALUES (1, 'Things')");
    }

    /** An auction starting at 100,000 with a step of 10,000. */
    protected int product(int id, long endsInSeconds) {
        db.update("""
            INSERT INTO products (id, seller_id, category_id, title, description, starting_price, current_price,
                                  step_price, buy_now_price, starts_at, ends_at, is_auto_extend, auto_extend_seconds)
            VALUES (?, ?, 1, 'Lamp', '', 100000, 100000, 10000, 900000, ?, ?, false, 600)
            """, id, SELLER, TimeUtils.now().minusDays(1), TimeUtils.now().plusSeconds(endsInSeconds));
        return id;
    }

    protected long count(String sql, Object... args) {
        return db.queryForObject(sql, Long.class, args);
    }
}
