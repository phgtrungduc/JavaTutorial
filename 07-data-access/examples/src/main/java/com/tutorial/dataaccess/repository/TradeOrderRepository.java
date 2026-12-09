package com.tutorial.dataaccess.repository;

import com.tutorial.dataaccess.domain.TradeOrder;
import com.tutorial.dataaccess.domain.TradeOrder.Status;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

/**
 * Repository của lệnh. Mỗi method minh họa một mục trong 07-data-access (ghi ở comment từng method).
 * Spring Data tạo implementation lúc khởi động bằng JDK proxy (02-spring-data-sql-database.md, Phần 1.3).
 */
public interface TradeOrderRepository extends JpaRepository<TradeOrder, Long> {

    /** N+1 – giải pháp 1: JOIN FETCH (01-jpa-hibernate.md, Phần 7.3). Hibernate 6 tự loại trùng entity gốc. */
    @Query("select o from TradeOrder o left join fetch o.executions")
    List<TradeOrder> findAllWithExecutions();

    /** N+1 – giải pháp 2: @EntityGraph trên derived query, không phải viết JPQL (Phần 7.4). */
    @EntityGraph(attributePaths = "executions")
    List<TradeOrder> findByStatus(Status status);

    /** Interface-based projection: chỉ SELECT 3 cột, không tạo entity (02-spring-data-sql-database.md, Phần 3.2). */
    List<OrderView> findBySymbol(String symbol);

    /** DTO/record projection bằng "select new" (01-jpa-hibernate.md Phần 7.6, 02-... Phần 3.4). */
    @Query("""
           select new com.tutorial.dataaccess.repository.OrderSummary(o.id, o.symbol, o.quantity, count(e))
           from TradeOrder o left join o.executions e
           group by o.id, o.symbol, o.quantity
           order by o.id
           """)
    List<OrderSummary> findSummaries();

    /** Page: chạy THÊM một câu COUNT để biết tổng số trang (02-..., Phần 5.2). */
    Page<TradeOrder> findPageByStatus(Status status, Pageable pageable);

    /** Slice: không COUNT, lấy dư 1 dòng (size + 1) để biết còn trang sau không. */
    Slice<TradeOrder> findSliceByStatus(Status status, Pageable pageable);

    /** Keyset pagination / seek method: "where id > :lastSeenId order by id limit 5" (02-..., Phần 14.3). */
    List<TradeOrder> findTop5ByIdGreaterThanOrderByIdAsc(Long lastSeenId);

    /**
     * Bulk update: một câu UPDATE đi thẳng xuống DB, BỎ QUA persistence context (01-..., Phần 9.6).
     * Cố ý KHÔNG đặt clearAutomatically để PersistenceContextTest thấy entity đã load bị "cũ".
     * Thử chọc ngoáy: đổi thành @Modifying(clearAutomatically = true, flushAutomatically = true).
     */
    @Modifying
    @Query("update TradeOrder o set o.status = :to where o.status = :from")
    int bulkUpdateStatus(@Param("from") Status from, @Param("to") Status to);
}
