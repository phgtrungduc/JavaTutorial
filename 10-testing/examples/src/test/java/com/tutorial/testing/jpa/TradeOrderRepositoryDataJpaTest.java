package com.tutorial.testing.jpa;

import com.tutorial.testing.order.OrderStatus;
import com.tutorial.testing.order.Side;
import com.tutorial.testing.order.TradeOrder;
import com.tutorial.testing.order.TradeOrderRepository;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Test slice {@code @DataJpaTest}: chỉ nạp JPA (entity, repository, DataSource H2 nhúng), mỗi test bọc trong một
 * transaction và ROLLBACK khi kết thúc.
 *
 * <p>Xem {@code 10-testing/01-testing-junit-mockito-spring.md}, Phần 7 (7.1 {@code @DataJpaTest}, 7.2
 * {@code @Transactional} trong test).
 *
 * <p><b>Cách chạy:</b> {@code mvn -q -f 10-testing/examples/pom.xml test -Dtest=TradeOrderRepositoryDataJpaTest}.
 * {@code @DataJpaTest} bật {@code showSql} mặc định nên console in các câu {@code insert}/{@code select}.
 *
 * <p><b>Kết quả mong đợi:</b> derived query lọc đúng tài khoản/trạng thái và sắp theo thời gian giảm dần; query
 * {@code @Query} tính đúng tổng giá trị lệnh mua đang chờ. Test {@code @Order(2)} thấy bảng RỖNG dù test
 * {@code @Order(1)} vừa insert 3 dòng: đó là rollback tự động.
 *
 * <p><b>Thử chọc ngoáy:</b>
 * <ol>
 *   <li>Thêm {@code @Commit} (org.springframework.test.annotation.Commit) lên test {@code @Order(1)}: test
 *       {@code @Order(2)} fail vì dữ liệu còn lại. Đó là lý do test không được phụ thuộc nhau.</li>
 *   <li>Bỏ {@code em.flush(); em.clear();} trong {@code saveRoiDocLai...}: câu {@code select} biến mất khỏi console,
 *       vì {@code findById} trả về object từ persistence context (cache cấp 1) chứ không đọc DB. Test như vậy không
 *       chứng minh được mapping đúng.</li>
 *   <li>Đổi tên method thành {@code findByAccountIdAndStatussss}: context không khởi động được, lỗi chỉ ra đúng
 *       property sai. Derived query được kiểm tra lúc khởi động, nên một test {@code @DataJpaTest} bắt được ngay.</li>
 * </ol>
 */
@DataJpaTest
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class TradeOrderRepositoryDataJpaTest {

    @Autowired TradeOrderRepository repository;
    @Autowired TestEntityManager em;

    private static final Instant T0 = Instant.parse("2025-03-03T02:00:00Z");

    private TradeOrder order(String account, Side side, int qty, String price, Instant at) {
        return new TradeOrder(account, "VNM", side, qty, new BigDecimal(price), at);
    }

    @Test
    @Order(1)
    void derivedQuery_locVaSapXep() {
        em.persist(order("A1", Side.BUY, 100, "65000", T0));
        em.persist(order("A1", Side.BUY, 200, "65100", T0.plusSeconds(60)));
        TradeOrder cancelled = order("A1", Side.BUY, 300, "65200", T0.plusSeconds(120));
        cancelled.cancel();
        em.persist(cancelled);
        em.persist(order("A2", Side.BUY, 400, "65000", T0));

        List<TradeOrder> result = repository.findByAccountIdAndStatusOrderByCreatedAtDesc("A1", OrderStatus.NEW);

        assertThat(result).extracting(TradeOrder::getQty).containsExactly(200, 100);   // mới nhất trước
    }

    @Test
    @Order(2)
    void moiTestBatDauVoiBangRong_nhoRollback() {
        System.out.println("[KẾT QUẢ] số dòng ở đầu test thứ hai = " + repository.count() + " (test trước đã bị rollback)");
        assertThat(repository.count()).isZero();
    }

    @Test
    void queryTuViet_tongGiaTriLenhMuaDangCho() {
        em.persist(order("A1", Side.BUY, 100, "65000", T0));     // 6.500.000
        em.persist(order("A1", Side.BUY, 200, "50000", T0));     // 10.000.000
        em.persist(order("A1", Side.SELL, 100, "70000", T0));    // lệnh bán: không tính
        em.persist(order("A2", Side.BUY, 100, "99999", T0));     // tài khoản khác: không tính

        assertThat(repository.pendingBuyValue("A1")).isEqualByComparingTo("16500000");
        assertThat(repository.pendingBuyValue("NO_ORDERS")).isEqualByComparingTo("0");
    }

    @Test
    void saveRoiDocLai_thatSuDocTuDb() {
        Long id = repository.save(order("A1", Side.BUY, 100, "65000.50", T0)).getId();
        em.flush();   // đẩy INSERT xuống DB
        em.clear();   // xóa cache cấp 1, buộc lần đọc sau phải SELECT

        TradeOrder reloaded = repository.findById(id).orElseThrow();
        assertThat(reloaded.getPrice()).isEqualByComparingTo("65000.50");
        assertThat(reloaded.getSide()).isEqualTo(Side.BUY);         // @Enumerated(STRING) map đúng
        assertThat(reloaded.getCreatedAt()).isEqualTo(T0);
    }
}
