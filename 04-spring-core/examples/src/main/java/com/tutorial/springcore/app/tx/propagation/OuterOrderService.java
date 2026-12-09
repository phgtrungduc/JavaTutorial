package com.tutorial.springcore.app.tx.propagation;

import com.tutorial.springcore.app.tx.TradeOrder;
import com.tutorial.springcore.app.tx.TradeOrderRepository;
import com.tutorial.springcore.app.tx.TxProbe;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Phía "outer": luôn chạy trong transaction REQUIRED, lưu lệnh "OUTER", gọi inner, BẮT lỗi của inner rồi
 * đi tiếp ("lỗi audit thì kệ, lệnh vẫn phải lưu"). Kết quả khác nhau hoàn toàn tùy propagation của inner.
 * Test: {@code PropagationTest}.
 */
@Service
public class OuterOrderService {

    private final TradeOrderRepository repo;
    private final InnerAuditService inner;

    public OuterOrderService(TradeOrderRepository repo, InnerAuditService inner) {
        this.repo = repo;
        this.inner = inner;
    }

    public enum Mode { REQUIRED, REQUIRES_NEW, NESTED_ON_JPA }

    /**
     * Trả về lỗi mà outer đã bắt ("TênException: message") hoặc "none". Trả về thay vì chỉ log để test biết
     * CHÍNH XÁC lỗi nào đã xảy ra: catch {@code RuntimeException} chung chung rất dễ nuốt nhầm lỗi hạ tầng.
     */
    @Transactional
    public String placeAndAudit(Mode mode, boolean innerFails) {
        System.out.println("  outer               -> " + TxProbe.describe());
        repo.save(new TradeOrder("OUTER", 100));
        try {
            switch (mode) {
                case REQUIRED -> inner.required("INNER", innerFails);
                case REQUIRES_NEW -> inner.requiresNew("INNER", innerFails);
                case NESTED_ON_JPA -> inner.nestedWithJpa("INNER");
            }
            return "none";
        } catch (RuntimeException e) {
            System.out.println("  outer bắt lỗi: " + e.getMessage() + " -> đi tiếp, định commit");
            return e.getClass().getSimpleName() + ": " + e.getMessage();
        }
    }

    /** Inner REQUIRES_NEW thành công, nhưng outer lỗi SAU ĐÓ: inner đã commit độc lập nên không bị kéo theo. */
    @Transactional
    public void auditThenFail() {
        repo.save(new TradeOrder("OUTER", 100));
        inner.requiresNew("INNER", false);
        throw new IllegalStateException("outer lỗi sau khi inner đã commit");
    }
}
