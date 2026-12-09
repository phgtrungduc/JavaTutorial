package com.tutorial.dataaccess;

import com.tutorial.dataaccess.domain.TradeOrder;
import com.tutorial.dataaccess.domain.TradeOrder.Side;
import com.tutorial.dataaccess.repository.TradeOrderRepository;
import jakarta.persistence.EntityManagerFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * N+1 – giải pháp 3: {@code hibernate.default_batch_fetch_size}. Xem 07-data-access/01-jpa-hibernate.md, Phần 7.5.
 *
 * <p>Code y hệt test N+1 (findAll rồi duyệt), KHÔNG sửa query nào, chỉ thêm một property. Khi chạm vào
 * executions của lệnh đầu tiên, Hibernate gom tối đa 5 lệnh đang có collection chưa khởi tạo và load
 * chung một câu {@code where order_id in (...)} (Hibernate 6 trên H2 viết là {@code = any(?)} với tham số mảng).
 *
 * <p><b>Cách chạy:</b> {@code mvn -q -f 07-data-access/examples/pom.xml test -Dtest=BatchFetchSizeTest}
 *
 * <p><b>Kết quả mong đợi:</b> 10 lệnh, batch size 5 → 1 + ⌈10/5⌉ = <b>3</b> câu (thay vì 11).
 * Và phân trang vẫn đúng ở DB (LIMIT thật), vì câu chính không JOIN collection – khác hẳn JOIN FETCH.
 *
 * <p><b>Thử chọc ngoáy:</b>
 * <ol>
 *   <li>Đổi {@code default_batch_fetch_size=5} thành {@code =10}: còn 2 câu. Thành {@code =3}: 1 + 4 = 5 câu.</li>
 *   <li>Xoá hẳn property trong {@code @DataJpaTest(properties=...)}: quay về 11 câu như NPlusOneTest.</li>
 *   <li>Thay vì property toàn cục, đặt {@code @org.hibernate.annotations.BatchSize(size = 5)} lên field
 *       {@code TradeOrder.executions}: kết quả tương tự nhưng chỉ cho riêng quan hệ đó.</li>
 * </ol>
 */
@DataJpaTest(properties = "spring.jpa.properties.hibernate.default_batch_fetch_size=5")
class BatchFetchSizeTest {

    @Autowired TradeOrderRepository orders;
    @Autowired TestEntityManager tem;
    @Autowired EntityManagerFactory emf;

    SqlStats sql;

    @BeforeEach
    void seed() {
        for (int i = 0; i < 10; i++) {
            TradeOrder o = new TradeOrder("FPT", Side.SELL, 200, new BigDecimal("120.00"));
            o.addExecution(100, new BigDecimal("120.00"));
            o.addExecution(100, new BigDecimal("120.50"));
            tem.persist(o);
        }
        tem.flush();
        tem.clear();
        sql = new SqlStats(emf);
        sql.reset();
    }

    @Test
    void batchFetch_gomCacQueryCon_con_1_cong_NchiaBatch() {
        List<TradeOrder> list = orders.findAll();
        int total = list.stream().mapToInt(o -> o.getExecutions().size()).sum();
        System.out.printf("[KẾT QUẢ] %d lệnh, %d executions, số câu SQL = %d (1 + 10/5)%n",
                list.size(), total, sql.statements());

        assertThat(total).isEqualTo(20);
        assertThat(sql.statements()).isEqualTo(3);
    }

    @Test
    void batchFetch_vanPhanTrangDuocTrongDb() {
        var page = orders.findAll(PageRequest.of(0, 4, Sort.by("id")));
        int total = page.getContent().stream().mapToInt(o -> o.getExecutions().size()).sum();
        // 1 select có LIMIT + 1 count + 1 batch load executions cho 4 lệnh trên trang
        System.out.printf("[KẾT QUẢ] trang 1/%d, %d executions, số câu SQL = %d%n",
                page.getTotalPages(), total, sql.statements());

        assertThat(page.getContent()).hasSize(4);
        assertThat(total).isEqualTo(8);
        assertThat(sql.statements()).isEqualTo(3);
    }
}
