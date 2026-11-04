package com.myproject.video.video_platform;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import java.sql.DriverManager;
import java.sql.SQLException;
import static org.junit.jupiter.api.Assertions.*;

class DownloadUploadReceiptMigrationTest {
    @Test
    void migratedReceiptsEnforceUniqueKeysAndCascadeWithTheirSection() throws Exception {
        try (var c = DriverManager.getConnection("jdbc:h2:mem:upload_receipts;MODE=PostgreSQL;DATABASE_TO_UPPER=false","sa","")) {
            c.createStatement().execute("CREATE TABLE users (user_id UUID PRIMARY KEY)");
            c.createStatement().execute("CREATE TABLE sections_download_products (id UUID PRIMARY KEY)");
            ScriptUtils.executeSqlScript(c,new ClassPathResource("db/changelog/scripts/43-create-download-upload-receipts.sql"));
            String owner="00000000-0000-4000-8000-000000000001";
            String section="00000000-0000-4000-8000-000000000002";
            c.createStatement().execute("INSERT INTO users VALUES ('"+owner+"')");
            c.createStatement().execute("INSERT INTO sections_download_products VALUES ('"+section+"')");
            String values="'key','"+owner+"','"+owner+"','"+section+"','test.txt',CURRENT_TIMESTAMP,NULL";
            c.createStatement().execute("INSERT INTO download_upload_receipts VALUES ('00000000-0000-4000-8000-000000000003',"+values+")");
            assertThrows(SQLException.class,()->c.createStatement().execute("INSERT INTO download_upload_receipts VALUES ('00000000-0000-4000-8000-000000000004',"+values+")"));
            c.createStatement().execute("DELETE FROM sections_download_products WHERE id='"+section+"'");
            try (var row=c.createStatement().executeQuery("SELECT COUNT(*) FROM download_upload_receipts")) {
                row.next(); assertEquals(0,row.getInt(1));
            }
        }
    }
}
