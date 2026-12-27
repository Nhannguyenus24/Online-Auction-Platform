package products;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/** An installation created from the old docs/mysqldb.sql must be upgraded without losing a bid. */
@Testcontainers
class MigrationTest {
    @Container
    static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.0");

    @Test
    void runningAuctionsKeepTheirLeader() {
        var dataSource = new DriverManagerDataSource(MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword());
        var db = new JdbcTemplate(dataSource);
        Flyway.configure().dataSource(dataSource).target("1").load().migrate();
        db.execute("DROP TABLE flyway_schema_history"); // the old installation never had Flyway

        for (int id = 1; id <= 4; id++) {
            db.update("INSERT INTO users (id, email, password_hash) VALUES (?, ?, 'x')", id, "u" + id + "@example.com");
        }
        db.update("INSERT INTO categories (id, name) VALUES (1, 'c')");
        db.update("""
            INSERT INTO products (id, seller_id, category_id, title, starting_price, current_price, step_price, starts_at, ends_at)
            VALUES (1, 1, 1, 'Lamp', 100, 300, 10, NOW(), NOW()), (2, 1, 1, 'Desk', 100, 100, 10, NOW(), NOW())
            """);
        // 2 bid 500 and then lowered it to 200 (possible before), 3 and 4 tie at 400 but 4 is banned
        db.update("INSERT INTO bids (product_id, bidder_id, amount) VALUES (1,2,500), (1,4,400), (1,3,400), (1,2,200)");
        db.update("INSERT INTO product_bans (product_id, user_id) VALUES (1, 4)");

        // Sold, but the old service died before it ended the auction
        db.update("INSERT INTO orders (product_id, buyer_id, seller_id, amount) VALUES (2, 3, 1, 100)");

        Flyway.configure().dataSource(dataSource).baselineOnMigrate(true).baselineVersion("1").load().migrate();

        assertEquals(List.of(3, 2), db.queryForList(
            "SELECT bidder_id FROM proxy_bids WHERE product_id = 1 ORDER BY max_amount DESC", Integer.class));
        assertEquals(java.util.Arrays.asList(3, null), db.queryForList(
            "SELECT highest_bidder_id FROM products ORDER BY id", Integer.class));
        assertEquals(List.of("active", "ended"), db.queryForList("SELECT status FROM products ORDER BY id", String.class));
    }
}
