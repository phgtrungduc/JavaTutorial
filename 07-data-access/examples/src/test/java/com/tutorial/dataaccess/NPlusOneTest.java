package com.tutorial.dataaccess;

import com.tutorial.dataaccess.domain.TradeOrder;
import com.tutorial.dataaccess.domain.TradeOrder.Side;
import com.tutorial.dataaccess.domain.TradeOrder.Status;
import com.tutorial.dataaccess.repository.TradeOrderRepository;
import jakarta.persistence.EntityManagerFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * N+1 problem và hai cách sửa phổ biến nhất: JOIN FETCH và @EntityGraph.
 * Xem 07-data-access/01-jpa-hibernate.md, Phần 7.1–7.4 (cách thứ 3 – batch size – ở {@link BatchFetchSizeTest},
 * cách thứ 4 – DTO projection – ở {@link ProjectionAndPagingTest}).
 *
 * <p><b>Cách chạy:</b> {@code mvn -q -f 07-data-access/examples/pom.xml test -Dtest=NPlusOneTest}
 * (hoặc bấm Run cạnh tên class trong IntelliJ). Nhìn console: mỗi dòng "Hibernate: select ..." là một câu SQL.
 *
 * <p><b>Kết quả mong đợi</b> với 10 lệnh, mỗi lệnh 3 lần khớp:
 * <ul>
 *   <li>{@code findAll()} rồi duyệt {@code getExecutions()}: 1 câu lấy lệnh + 10 câu lấy executions = <b>11</b>.
 *       Vì {@code executions} là LAZY: mỗi lần chạm vào collection của một lệnh, Hibernate bắn một SELECT riêng.</li>
 *   <li>JOIN FETCH: <b>1</b> câu, có LEFT JOIN executions.</li>
 *   <li>@EntityGraph: <b>1</b> câu, SQL gần giống JOIN FETCH nhưng khai báo bằng annotation.</li>
 * </ul>
 *
 * <p><b>Thử chọc ngoáy:</b>
 * <ol>
 *   <li>Đổi số lệnh seed từ 10 lên 50: test N+1 sẽ fail và báo 51 câu. Đây đúng là thứ "chạy máy dev
 *       không sao, lên production chậm" – số câu SQL tăng tuyến tính theo dữ liệu.</li>
 *   <li>Trong {@code TradeOrderRepository.findAllWithExecutions()}, bỏ chữ {@code fetch} (chỉ còn
 *       {@code left join}): lại về 11 câu. {@code join} thường chỉ để lọc; {@code join fetch} mới khởi tạo collection.</li>
 *   <li>Gọi {@code findAll(PageRequest.of(0, 5))} theo kiểu JOIN FETCH collection (viết thêm một method
 *       có {@code Pageable}): log hiện cảnh báo HHH90003004 "applying in memory" – Hibernate cắt trang trong RAM.</li>
 *   <li>Bỏ dòng {@code tem.clear()} trong {@code seed()}: test N+1 chỉ còn 1 câu – findAll vẫn query, nhưng các lệnh
 *       trả về chính là object đang nằm trong persistence context, executions đã có sẵn. Bài học: test đếm query phải clear trước khi đo.</li>
 * </ol>
 */
@DataJpaTest
class NPlusOneTest {

    @Autowired TradeOrderRepository orders;
    @Autowired TestEntityManager tem;
    @Autowired EntityManagerFactory emf;

    SqlStats sql;

    @BeforeEach
    void seed() {
        String[] symbols = {"VNM", "FPT", "HPG", "VCB", "MWG"};
        for (int i = 0; i < 10; i++) {
            TradeOrder o = new TradeOrder(symbols[i % symbols.length], Side.BUY, 300, new BigDecimal("50.00"));
            o.addExecution(100, new BigDecimal("49.90"));
            o.addExecution(100, new BigDecimal("50.00"));
            o.addExecution(100, new BigDecimal("50.10"));
            tem.persist(o); // cascade ALL -> executions cũng được persist
        }
        tem.flush();  // đẩy INSERT xuống DB
        tem.clear();  // xoá persistence context: lần đọc sau buộc phải đi DB, như một request mới
        sql = new SqlStats(emf);
        sql.reset();
    }

    @Test
    void lazyCollection_trongVongLap_sinhRa_1_cong_N_cauSQL() {
        System.out.println("\n===== N+1: findAll() rồi duyệt executions =====");
        List<TradeOrder> list = orders.findAll();                 // 1 câu
        int totalFilled = 0;
        for (TradeOrder o : list) {
            totalFilled += o.getExecutions().size();              // mỗi lệnh thêm 1 câu
        }
        System.out.printf("[KẾT QUẢ] %d lệnh, %d executions, số câu SQL = %d (1 + N = 1 + %d)%n",
                list.size(), totalFilled, sql.statements(), list.size());

        assertThat(totalFilled).isEqualTo(30);
        assertThat(sql.statements()).isEqualTo(11);
    }

    @Test
    void joinFetch_chiCon_1_cauSQL() {
        System.out.println("\n===== JOIN FETCH =====");
        List<TradeOrder> list = orders.findAllWithExecutions();
        int totalFilled = list.stream().mapToInt(o -> o.getExecutions().size()).sum();
        System.out.printf("[KẾT QUẢ] %d lệnh (không bị nhân bản thành 30 dòng), %d executions, số câu SQL = %d%n",
                list.size(), totalFilled, sql.statements());

        assertThat(list).hasSize(10); // Hibernate 6 tự loại trùng; Hibernate 5 phải viết "select distinct"
        assertThat(totalFilled).isEqualTo(30);
        assertThat(sql.statements()).isEqualTo(1);
    }

    @Test
    void entityGraph_chiCon_1_cauSQL() {
        System.out.println("\n===== @EntityGraph =====");
        List<TradeOrder> list = orders.findByStatus(Status.NEW);
        int totalFilled = list.stream().mapToInt(o -> o.getExecutions().size()).sum();
        System.out.printf("[KẾT QUẢ] %d lệnh, %d executions, số câu SQL = %d%n",
                list.size(), totalFilled, sql.statements());

        assertThat(totalFilled).isEqualTo(30);
        assertThat(sql.statements()).isEqualTo(1);
    }
}
