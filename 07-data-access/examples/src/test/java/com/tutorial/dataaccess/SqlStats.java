package com.tutorial.dataaccess;

import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;

/**
 * Tiện ích nhỏ bọc Hibernate {@link Statistics} để test ĐẾM được số câu SQL.
 * Xem 07-data-access/01-jpa-hibernate.md, Phần 7.2 ("Viết test kiểm tra số query").
 *
 * <p>Cần {@code hibernate.generate_statistics=true} (đã bật trong application.properties).
 * {@code getPrepareStatementCount()} đếm số lần Hibernate chuẩn bị một PreparedStatement:
 * mỗi câu SELECT/INSERT/UPDATE riêng lẻ là 1; một JDBC batch nhiều dòng dùng chung 1 statement.
 * Statistics là của cả SessionFactory, nên luôn {@link #reset()} ngay trước đoạn cần đo.
 *
 * <p>Ngoài đời, nhiều đội dùng thư viện datasource-proxy / hypersistence-utils để làm việc này
 * ở tầng JDBC; Statistics đủ dùng cho mục đích học.
 */
public final class SqlStats {

    private final Statistics stats;

    public SqlStats(EntityManagerFactory emf) {
        this.stats = emf.unwrap(SessionFactory.class).getStatistics();
    }

    public void reset() { stats.clear(); }

    /** Số câu SQL đã chạy (chính xác hơn: số PreparedStatement đã chuẩn bị). */
    public long statements() { return stats.getPrepareStatementCount(); }

    /** Số entity được Hibernate dựng lên từ ResultSet (projection DTO không tính). */
    public long entityLoads() { return stats.getEntityLoadCount(); }

    public long entityUpdates() { return stats.getEntityUpdateCount(); }

    public long entityInserts() { return stats.getEntityInsertCount(); }

    /** Số lần lazy collection được khởi tạo bằng một lần load riêng. */
    public long collectionFetches() { return stats.getCollectionFetchCount(); }
}
