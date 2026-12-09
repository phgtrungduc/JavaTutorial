package com.tutorial.dataaccess;

import com.tutorial.dataaccess.domain.TradeOrder;
import com.tutorial.dataaccess.domain.TradeOrder.Side;
import com.tutorial.dataaccess.domain.TradeOrder.Status;
import com.tutorial.dataaccess.repository.OrderSummary;
import com.tutorial.dataaccess.repository.OrderView;
import com.tutorial.dataaccess.repository.TradeOrderRepository;
import jakarta.persistence.EntityManagerFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Slice;
import org.springframework.data.domain.Sort;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Projection (interface, DTO record) so với load entity; Page vs Slice; keyset pagination.
 * Xem 07-data-access/02-spring-data-sql-database.md, Phần 3 (Projections), Phần 5 (Page/Slice), Phần 14 (offset vs keyset);
 * và 01-jpa-hibernate.md, Phần 7.6 (DTO projection là cách thứ 4 chống N+1).
 *
 * <p><b>Cách chạy:</b> {@code mvn -q -f 07-data-access/examples/pom.xml test -Dtest=ProjectionAndPagingTest}
 *
 * <p><b>Kết quả mong đợi</b> (25 lệnh, 15 lệnh VNM):
 * <ul>
 *   <li>Load entity: 15 entity được dựng, chui vào persistence context (kèm snapshot để dirty checking).</li>
 *   <li>Interface projection {@code OrderView}: SQL chỉ có 3 cột {@code id, symbol, quantity}; 0 entity.</li>
 *   <li>Record {@code OrderSummary} với {@code count(e)} + {@code group by}: 1 câu, 0 entity, không thể có N+1.</li>
 *   <li>{@code Page}: 2 câu (select ... limit + select count). {@code Slice}: 1 câu, lấy dư 1 dòng để biết hasNext.</li>
 *   <li>Keyset: mỗi trang 1 câu {@code where id > ? order by id fetch first 5 rows} – không OFFSET.</li>
 * </ul>
 *
 * <p><b>Thử chọc ngoáy:</b>
 * <ol>
 *   <li>Thêm getter {@code BigDecimal getPrice();} vào {@code OrderView}: SQL có thêm cột price.</li>
 *   <li>Thêm {@code @Value("#{target.symbol + '-' + target.quantity}") String getLabel();} vào {@code OrderView}
 *       (open projection, Phần 3.3): Spring Data quay lại load NGUYÊN entity – entityLoads không còn là 0.</li>
 *   <li>Đổi {@code PageRequest.of(0, 10)} thành {@code PageRequest.of(2, 10)} ở test Page: trang cuối chỉ có 5 dòng,
 *       Spring Data đủ thông minh để BỎ câu COUNT (tự suy ra tổng) – còn 1 câu.</li>
 * </ol>
 */
@DataJpaTest
class ProjectionAndPagingTest {

    @Autowired TradeOrderRepository orders;
    @Autowired TestEntityManager tem;
    @Autowired EntityManagerFactory emf;

    SqlStats sql;

    @BeforeEach
    void seed() {
        for (int i = 0; i < 25; i++) {
            TradeOrder o = new TradeOrder(i < 15 ? "VNM" : "FPT", Side.BUY, 100 * (i + 1), new BigDecimal("70.00"));
            o.addExecution(100, new BigDecimal("70.00"));
            tem.persist(o);
        }
        tem.flush();
        tem.clear();
        sql = new SqlStats(emf);
        sql.reset();
    }

    @Test
    void loadEntity_tonBoNho_soVoiInterfaceProjection() {
        List<TradeOrder> entities = orders.findAll().stream().filter(o -> o.getSymbol().equals("VNM")).toList();
        long entityLoads = sql.entityLoads();
        System.out.printf("[KẾT QUẢ] load entity: %d lệnh VNM, nhưng đã dựng %d entity (cả FPT vì lọc trong Java)%n",
                entities.size(), entityLoads);

        sql.reset();
        List<OrderView> views = orders.findBySymbol("VNM");
        System.out.printf("[KẾT QUẢ] interface projection: %d dòng, entity dựng = %d, class thật = %s%n",
                views.size(), sql.entityLoads(), views.get(0).getClass().getName());

        assertThat(entityLoads).isEqualTo(25);
        assertThat(views).hasSize(15);
        assertThat(sql.entityLoads()).isZero();
        assertThat(sql.statements()).isEqualTo(1);
    }

    @Test
    void dtoRecordProjection_motCauGroupBy_khongEntityKhongNPlus1() {
        List<OrderSummary> summaries = orders.findSummaries();
        System.out.println("[KẾT QUẢ] 3 dòng đầu: " + summaries.subList(0, 3));
        System.out.printf("[KẾT QUẢ] %d summary, số câu SQL = %d, entity dựng = %d%n",
                summaries.size(), sql.statements(), sql.entityLoads());

        assertThat(summaries).hasSize(25).allMatch(s -> s.executionCount() == 1);
        assertThat(sql.statements()).isEqualTo(1);
        assertThat(sql.entityLoads()).isZero();
    }

    @Test
    void page_chayThemCauCount_slice_thiKhong() {
        Page<TradeOrder> page = orders.findPageByStatus(Status.NEW, PageRequest.of(0, 10, Sort.by("id")));
        long pageStatements = sql.statements();
        System.out.printf("[KẾT QUẢ] Page: %d dòng, tổng %d phần tử / %d trang, số câu SQL = %d%n",
                page.getNumberOfElements(), page.getTotalElements(), page.getTotalPages(), pageStatements);

        sql.reset();
        Slice<TradeOrder> slice = orders.findSliceByStatus(Status.NEW, PageRequest.of(0, 10, Sort.by("id")));
        System.out.printf("[KẾT QUẢ] Slice: %d dòng, hasNext = %s, số câu SQL = %d (không COUNT)%n",
                slice.getNumberOfElements(), slice.hasNext(), sql.statements());

        assertThat(page.getTotalElements()).isEqualTo(25);
        assertThat(pageStatements).isEqualTo(2);
        assertThat(slice.hasNext()).isTrue();
        assertThat(sql.statements()).isEqualTo(1);
    }

    @Test
    void keysetPagination_duyetHetBangMaKhongDungOffset() {
        List<Long> seen = new ArrayList<>();
        Long lastSeenId = 0L;
        int pages = 0;
        while (true) {
            List<TradeOrder> batch = orders.findTop5ByIdGreaterThanOrderByIdAsc(lastSeenId);
            if (batch.isEmpty()) break;
            pages++;
            batch.forEach(o -> seen.add(o.getId()));
            lastSeenId = batch.get(batch.size() - 1).getId(); // "con trỏ" cho trang sau
        }
        System.out.printf("[KẾT QUẢ] keyset: %d trang (trang cuối rỗng để biết đã hết), %d lệnh, %d câu SQL%n",
                pages, seen.size(), sql.statements());
        assertThat(seen).hasSize(25).doesNotHaveDuplicates().isSorted();
        assertThat(sql.statements()).isEqualTo(6); // 5 trang có dữ liệu + 1 câu trả về rỗng
    }
}
