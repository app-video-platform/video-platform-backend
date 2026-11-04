package com.myproject.video.video_platform;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;

import java.math.BigDecimal;
import java.sql.DriverManager;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ConsultationPriceMigrationTest {
    @Test
    void migrationPreservesExistingIntegersAndFutureFractionalPrices() throws Exception {
        try (var connection = DriverManager.getConnection(
                "jdbc:h2:mem:consultation_price_migration;MODE=PostgreSQL;DATABASE_TO_UPPER=false", "sa", "")) {
            connection.createStatement().execute("CREATE TABLE consultation_products (id INTEGER PRIMARY KEY, price BIGINT NOT NULL)");
            connection.createStatement().execute("INSERT INTO consultation_products VALUES (1, 17), (2, 9223372036854775807)");
            ScriptUtils.executeSqlScript(connection, new ClassPathResource(
                    "db/changelog/scripts/41-preserve-consultation-price-cents.sql"));
            try (var result = connection.createStatement().executeQuery("SELECT price FROM consultation_products ORDER BY id")) {
                result.next();
                assertEquals(new BigDecimal("17.00"), result.getBigDecimal(1));
                result.next();
                assertEquals(new BigDecimal("9223372036854775807.00"), result.getBigDecimal(1));
            }
            for (String amount : new String[]{"17.25", "17.50", "0.49", "0.00"}) {
                try (var update = connection.prepareStatement("UPDATE consultation_products SET price=? WHERE id=1")) {
                    update.setBigDecimal(1, new BigDecimal(amount));
                    update.executeUpdate();
                }
                try (var result = connection.createStatement().executeQuery("SELECT price FROM consultation_products WHERE id=1")) {
                    result.next();
                    assertEquals(new BigDecimal(amount), result.getBigDecimal(1));
                }
            }
        }
    }
}
