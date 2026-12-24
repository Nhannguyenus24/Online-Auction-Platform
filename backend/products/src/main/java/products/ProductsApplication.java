package products;

import org.flywaydb.core.Flyway;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.data.r2dbc.repository.config.EnableR2dbcRepositories;

@EnableR2dbcRepositories(basePackages = "products.repository")
@SpringBootApplication
@ComponentScan(basePackages = {"products", "com.auction.utils", "com.auction.rabbitmq"})
public class ProductsApplication {

	public static void main(String[] args) {
		if (args.length == 1 && "migrate".equals(args[0])) {
			migrate();
			return;
		}
		SpringApplication.run(ProductsApplication.class, args);
	}

	/**
	 * Update the schema and exit. In production this runs before a release, with an
	 * account that may change tables; the service itself never has that account.
	 */
	private static void migrate() {
		Flyway.configure()
			.dataSource(System.getenv("MYSQL_JDBC_URL"), System.getenv("MYSQL_MIGRATION_USER"),
				System.getenv("MYSQL_MIGRATION_PASSWORD"))
			.baselineOnMigrate(true)
			.baselineVersion("1")
			.load()
			.migrate();
	}

}
