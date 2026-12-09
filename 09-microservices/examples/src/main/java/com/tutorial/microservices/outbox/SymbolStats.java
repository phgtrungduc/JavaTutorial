package com.tutorial.microservices.outbox;

import jakarta.persistence.*;

/**
 * Thống kê số lệnh theo mã, do consumer "analytics" cập nhật. Thao tác "count + 1" KHÔNG tự nhiên idempotent:
 * xử lý trùng một event là đếm sai ngay – đúng loại nghiệp vụ cần bảng processed_message.
 */
@Entity
@Table(name = "symbol_stats")
public class SymbolStats {

    @Id
    @Column(length = 10)
    private String symbol;

    private long orderCount;
    private long totalQuantity;

    protected SymbolStats() {
    }

    public SymbolStats(String symbol) {
        this.symbol = symbol;
    }

    public void add(int quantity) {
        orderCount++;
        totalQuantity += quantity;
    }

    public String getSymbol() { return symbol; }
    public long getOrderCount() { return orderCount; }
    public long getTotalQuantity() { return totalQuantity; }
}
