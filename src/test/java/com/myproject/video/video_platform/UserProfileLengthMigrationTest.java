package com.myproject.video.video_platform;

import com.myproject.video.video_platform.dto.user.UpdateUserRequest;
import com.myproject.video.video_platform.entity.user.User;
import jakarta.persistence.Column;
import jakarta.validation.Validation;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;

import java.sql.DriverManager;

import static org.junit.jupiter.api.Assertions.*;

class UserProfileLengthMigrationTest {
    @Test
    void migrationPreservesExistingTextAndStoresAllSupportedBoundaryLengths() throws Exception {
        try (var c = DriverManager.getConnection(
                "jdbc:h2:mem:profile_lengths;MODE=PostgreSQL;DATABASE_TO_UPPER=false", "sa", "")) {
            c.createStatement().execute("CREATE TABLE users (id INTEGER PRIMARY KEY)");
            ScriptUtils.executeSqlScript(c, new ClassPathResource("db/changelog/scripts/18-add-users-details.sql"));
            c.createStatement().execute("INSERT INTO users (id,bio,tagline_mission,website) VALUES (1,'Existing bio','Existing tagline','https://example.test')");
            ScriptUtils.executeSqlScript(c, new ClassPathResource("db/changelog/scripts/42-align-profile-text-limits.sql"));
            try (var row = c.createStatement().executeQuery("SELECT bio,tagline_mission,website FROM users WHERE id=1")) {
                row.next();
                assertEquals("Existing bio", row.getString(1));
                assertEquals("Existing tagline", row.getString(2));
                assertEquals("https://example.test", row.getString(3));
            }
            try (var update = c.prepareStatement("UPDATE users SET bio=?,tagline_mission=?,website=? WHERE id=1")) {
                update.setString(1, "b".repeat(1000));
                update.setString(2, "t".repeat(500));
                update.setString(3, "w".repeat(255));
                assertEquals(1, update.executeUpdate());
            }
            try (var row = c.createStatement().executeQuery("SELECT bio,tagline_mission,website FROM users WHERE id=1")) {
                row.next();
                assertEquals("b".repeat(1000), row.getString(1));
                assertEquals("t".repeat(500), row.getString(2));
                assertEquals("w".repeat(255), row.getString(3));
            }
        }
    }

    @Test
    void validationAndEntityMappingsAgreeAtAndAboveEachLimit() throws Exception {
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            var validator = factory.getValidator();
            var request = new UpdateUserRequest();
            for (String field : new String[]{"bio", "taglineMission", "website"}) {
                int limit = User.class.getDeclaredField(field).getAnnotation(Column.class).length();
                var setter = UpdateUserRequest.class.getMethod("set" + Character.toUpperCase(field.charAt(0)) + field.substring(1), String.class);
                setter.invoke(request, "x".repeat(limit));
                assertTrue(validator.validateProperty(request, field).isEmpty(), field);
                setter.invoke(request, "x".repeat(limit + 1));
                assertFalse(validator.validateProperty(request, field).isEmpty(), field);
                setter.invoke(request, (Object) null);
                assertTrue(validator.validateProperty(request, field).isEmpty(), field);
            }
        }
    }
}
