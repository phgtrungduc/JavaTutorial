package com.tutorial.dataaccess;

import com.tutorial.dataaccess.domain.AuditEvent;
import com.tutorial.dataaccess.domain.MarketTick;
import com.tutorial.dataaccess.repository.AuditEventRepository;
import com.tutorial.dataaccess.repository.MarketTickRepository;
import jakarta.persistence.EntityManagerFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;

import java.math.BigDecimal;
import java.util.List;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@code saveAll} + JDBC batching, và vì sao {@code GenerationType.IDENTITY} làm mất batch insert.
 * Xem 07-data-access/01-jpa-hibernate.md, Phần 9.2–9.5.
 *
 * <p>Cấu hình batch được bật riêng cho test này ({@code hibernate.jdbc.batch_size=50}, {@code order_inserts=true}).
 * Đo bằng số PreparedStatement Hibernate chuẩn bị: một JDBC batch 50 dòng chỉ dùng 1 statement.
 * {@code showSql = false} để console không ngập 200 dòng INSERT; bật lại nếu muốn nhìn.
 *
 * <p><b>Cách chạy:</b> {@code mvn -q -f 07-data-access/examples/pom.xml test -Dtest=BatchInsertTest}
 *
 * <p><b>Kết quả mong đợi</b> khi lưu 100 bản ghi:
 * <ul>
 *   <li>IDENTITY ({@code AuditEvent}): 100 statement. Persistence context cần id ngay lúc {@code persist()},
 *       mà id chỉ có SAU khi INSERT → Hibernate buộc phải INSERT ngay từng câu, không chờ flush để gom được.</li>
 *   <li>SEQUENCE + pooled ({@code MarketTick}, allocationSize 50): chỉ vài statement – vài lần gọi
 *       {@code next value for tick_seq} + 2 batch INSERT (50 + 50).</li>
 * </ul>
 * Lưu ý: {@code saveAll()} chỉ là vòng lặp gọi {@code save()}; có batch hay không là do cấu hình Hibernate + ID strategy.
 *
 * <p><b>Thử chọc ngoáy:</b>
 * <ol>
 *   <li>Xoá {@code hibernate.jdbc.batch_size=50} khỏi {@code @DataJpaTest(properties=...)}: test SEQUENCE fail,
 *       số statement nhảy lên ~100 – không có batch_size thì Hibernate không batch gì cả.</li>
 *   <li>Đổi {@code allocationSize = 50} trong {@code MarketTick} thành {@code 1}: vẫn batch INSERT, nhưng phải gọi
 *       sequence 100 lần – số statement lên ~102. Đây là lý do cần pooled optimizer.</li>
 *   <li>Đặt {@code showSql = true} và thêm property {@code logging.level.org.hibernate.engine.jdbc.batch=DEBUG}
 *       để thấy Hibernate log việc thực thi batch.</li>
 * </ol>
 */
@DataJpaTest(showSql = false, properties = {
        "spring.jpa.properties.hibernate.jdbc.batch_size=50",
        "spring.jpa.properties.hibernate.order_inserts=true"
})
class BatchInsertTest {

    @Autowired AuditEventRepository auditEvents;
    @Autowired MarketTickRepository ticks;
    @Autowired TestEntityManager tem;
    @Autowired EntityManagerFactory emf;

    SqlStats sql;

    @BeforeEach
    void setUp() {
        sql = new SqlStats(emf);
        sql.reset();
    }

    @Test
    void identity_khongBatchDuoc_moiDongMotCauInsert() {
        List<AuditEvent> events = IntStream.range(0, 100).mapToObj(i -> new AuditEvent("Đặt lệnh #" + i)).toList();
        auditEvents.saveAll(events);
        tem.flush();
        System.out.printf("[KẾT QUẢ] IDENTITY: %d insert, %d statement%n", sql.entityInserts(), sql.statements());

        assertThat(sql.entityInserts()).isEqualTo(100);
        assertThat(sql.statements()).isGreaterThanOrEqualTo(100);
    }

    @Test
    void sequencePooled_batchDuoc_chiVaiStatement() {
        List<MarketTick> list = IntStream.range(0, 100)
                .mapToObj(i -> new MarketTick("VNM", new BigDecimal("70.00").add(BigDecimal.valueOf(i, 2))))
                .toList();
        ticks.saveAll(list);   // chưa INSERT gì: id lấy từ sequence, INSERT để dành tới flush
        long beforeFlush = sql.statements();
        tem.flush();           // gom thành 2 batch, mỗi batch 50 dòng
        System.out.printf("[KẾT QUẢ] SEQUENCE: trước flush %d statement (chỉ gọi sequence), sau flush %d statement cho %d insert%n",
                beforeFlush, sql.statements(), sql.entityInserts());

        assertThat(sql.entityInserts()).isEqualTo(100);
        assertThat(sql.statements()).isLessThan(10);
    }
}
