package com.tutorial.dataaccess;

import com.tutorial.dataaccess.domain.TradeOrder;
import com.tutorial.dataaccess.domain.TradeOrder.Side;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * JdbcTemplate / JdbcClient so với JPA. Xem 07-data-access/02-spring-data-sql-database.md, Phần 7.
 *
 * <p>JdbcTemplate/JdbcClient: bạn viết SQL, Spring lo mở/đóng connection, map ResultSet, dịch SQLException.
 * Không có persistence context, không dirty checking, không lazy loading → đơn giản, đoán trước được, hợp cho
 * báo cáo, batch lớn, SQL đặc thù DB. Hai thế giới dùng CHUNG connection/transaction (JpaTransactionManager
 * expose connection JDBC cho JdbcTemplate) – và đó là nguồn của một cái bẫy thú vị ở test thứ hai.
 *
 * <p><b>Cách chạy:</b> {@code mvn -q -f 07-data-access/examples/pom.xml test -Dtest=JdbcClientTest}
 *
 * <p><b>Kết quả mong đợi:</b>
 * <ul>
 *   <li>{@code batchUpdate} 3 dòng trả về mảng số dòng bị ảnh hưởng [1, 1, 1]; JdbcClient map thẳng vào record.</li>
 *   <li>Entity vừa {@code persist} (id SEQUENCE) mà chưa flush: JdbcTemplate đếm ra 0 – INSERT còn nằm trong
 *       persistence context. Sau {@code em.flush()}: ra 1.</li>
 * </ul>
 *
 * <p><b>Thử chọc ngoáy:</b>
 * <ol>
 *   <li>Đổi câu SQL trong JdbcClient thành {@code select id, symbol as sym ...}: record {@code OrderRow} không còn
 *       khớp tên cột → symbol = null. DataClassRowMapper map theo TÊN cột (snake_case ↔ camelCase).</li>
 *   <li>Đổi entity trong test thứ hai sang {@code new AuditEvent("x")} (IDENTITY) và đếm bảng {@code audit_events}:
 *       JdbcTemplate đếm ra 1 ngay, KHÔNG cần flush – vì IDENTITY buộc INSERT ngay lúc persist (Phần 9.3 file 01).</li>
 * </ol>
 */
@DataJpaTest
class JdbcClientTest {

    @Autowired JdbcTemplate jdbcTemplate;
    @Autowired JdbcClient jdbcClient;   // Spring 6.1+: API fluent, gộp JdbcTemplate + NamedParameterJdbcTemplate
    @PersistenceContext EntityManager em;

    /** Record làm "row DTO": JdbcClient.query(Class) dùng DataClassRowMapper gọi constructor theo tên cột. */
    record OrderRow(Long id, String symbol, int quantity) {}

    @Test
    void jdbcTemplateBatch_vaJdbcClientMapVaoRecord() {
        List<Object[]> rows = List.of(
                new Object[]{1L, "VNM", "BUY", 100, "NEW"},
                new Object[]{2L, "FPT", "SELL", 200, "NEW"},
                new Object[]{3L, "HPG", "BUY", 300, "CANCELLED"});
        int[] affected = jdbcTemplate.batchUpdate(
                "insert into trade_orders(id, symbol, side, quantity, status) values (?, ?, ?, ?, ?)", rows);
        System.out.println("[KẾT QUẢ] batchUpdate trả về: " + java.util.Arrays.toString(affected));

        List<OrderRow> newOrders = jdbcClient.sql("""
                        select id, symbol, quantity from trade_orders
                        where status = :status order by id""")
                .param("status", "NEW")        // named parameter, không phải đếm dấu ?
                .query(OrderRow.class)
                .list();
        System.out.println("[KẾT QUẢ] JdbcClient: " + newOrders);

        assertThat(affected).containsExactly(1, 1, 1);
        assertThat(newOrders).containsExactly(new OrderRow(1L, "VNM", 100), new OrderRow(2L, "FPT", 200));
    }

    @Test
    void jdbcTemplateKhongThayEntityChuaFlush() {
        em.persist(new TradeOrder("MWG", Side.BUY, 100, new BigDecimal("60.00")));

        Integer before = jdbcTemplate.queryForObject("select count(*) from trade_orders", Integer.class);
        em.flush();
        Integer after = jdbcTemplate.queryForObject("select count(*) from trade_orders", Integer.class);
        System.out.printf("[KẾT QUẢ] JdbcTemplate đếm: trước flush = %d, sau flush = %d%n", before, after);

        assertThat(before).isZero();
        assertThat(after).isEqualTo(1);
    }
}
