package com.tutorial.dataaccess;

import com.tutorial.dataaccess.domain.Account;
import com.tutorial.dataaccess.repository.AccountRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Flyway migration + {@code ddl-auto=validate}: cách làm đúng cho production.
 * Xem 07-data-access/02-spring-data-sql-database.md, Phần 9.1–9.2 và 01-jpa-hibernate.md, Phần 12.1.
 *
 * <p>Các test khác trong module để Hibernate tự tạo bảng ({@code create-drop}) cho gọn. Riêng test này:
 * Flyway chạy {@code src/main/resources/db/migration/V1__..., V2__...} TRƯỚC khi Hibernate khởi động, rồi
 * Hibernate chỉ KIỂM TRA ({@code validate}) schema có khớp entity không. Không khớp → context không lên → test đỏ.
 *
 * <p><b>Cách chạy:</b> {@code mvn -q -f 07-data-access/examples/pom.xml test -Dtest=FlywayMigrationTest}
 *
 * <p><b>Kết quả mong đợi:</b> bảng {@code flyway_schema_history} có 2 dòng (version 1, 2, success = true);
 * lưu được Account qua repository.
 *
 * <p><b>Thử chọc ngoáy:</b>
 * <ol>
 *   <li>Thêm field {@code private String currency;} vào {@code Account} mà không viết migration: test đỏ với
 *       "Schema-validation: missing column [currency] in table [accounts]". Viết {@code V3__add_currency.sql}
 *       ({@code alter table accounts add column currency varchar(3) default 'VND' not null}) → xanh lại.</li>
 *   <li>Sửa nội dung file V1 đã chạy rồi... trên một DB thật: Flyway báo checksum mismatch. Quy tắc: migration
 *       đã chạy thì KHÔNG sửa, chỉ thêm file mới (ở đây DB in-memory nên mỗi lần chạy đều từ đầu).</li>
 *   <li>Đổi {@code INCREMENT BY 50} của {@code account_seq} trong V1 thành {@code INCREMENT BY 1}: Hibernate 6 phát hiện
 *       lệch với {@code allocationSize = 50} và báo lỗi lúc khởi động (Phần 9.4 file 01).</li>
 * </ol>
 */
@DataJpaTest(properties = {
        "spring.flyway.enabled=true",
        "spring.jpa.hibernate.ddl-auto=validate"
})
class FlywayMigrationTest {

    @Autowired JdbcTemplate jdbc;
    @Autowired AccountRepository accounts;

    @Test
    void flywayChayMigration_hibernateValidateSchemaKhop() {
        List<Map<String, Object>> history = jdbc.queryForList(
                "select \"version\", \"description\", \"success\" from \"flyway_schema_history\" where \"version\" is not null order by \"installed_rank\"");
        history.forEach(row -> System.out.println("[KẾT QUẢ] migration: " + row));

        Account saved = accounts.saveAndFlush(new Account("ACC-FLY", new BigDecimal("100.00")));

        assertThat(history).hasSize(2);
        assertThat(history).allMatch(row -> Boolean.TRUE.equals(row.get("success")));
        assertThat(saved.getId()).isNotNull();
    }
}
