package com.tutorial.springcore.app.tx.rollback;

import com.tutorial.springcore.app.tx.TradeOrder;
import com.tutorial.springcore.app.tx.TradeOrderRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Rollback rules: exception nào thì rollback?
 * Xem {@code 04-spring-core/02-aop-proxy-transaction.md}, Phần 8 (mục 8.1).
 *
 * <p>Cả bốn method đều: lưu lệnh trước, rồi ném lỗi (hoặc nuốt lỗi). Khác nhau ở loại exception và cấu hình.
 * Test: {@code RollbackRuleTest}.
 */
@Service
public class RollbackRuleService {

    private final TradeOrderRepository repo;

    public RollbackRuleService(TradeOrderRepository repo) { this.repo = repo; }

    /** Checked exception + mặc định → vẫn COMMIT (bẫy hay gặp của dev .NET). */
    @Transactional
    public void placeWithCheckedException(String symbol) throws InsufficientBalanceException {
        repo.save(new TradeOrder(symbol, 100));
        throw new InsufficientBalanceException("Sức mua không đủ");
    }

    /** Checked exception + rollbackFor = Exception.class → ROLLBACK. */
    @Transactional(rollbackFor = Exception.class)
    public void placeWithCheckedExceptionRollbackFor(String symbol) throws InsufficientBalanceException {
        repo.save(new TradeOrder(symbol, 100));
        throw new InsufficientBalanceException("Sức mua không đủ");
    }

    /** RuntimeException → ROLLBACK theo mặc định. */
    @Transactional
    public void placeWithRuntimeException(String symbol) {
        repo.save(new TradeOrder(symbol, 100));
        throw new IllegalStateException("Mã chứng khoán bị tạm ngừng giao dịch");
    }

    /** Bắt rồi "nuốt" exception: interceptor không thấy gì → COMMIT phần đã save. */
    @Transactional
    public void placeAndSwallow(String symbol) {
        try {
            repo.save(new TradeOrder(symbol, 100));
            throw new IllegalStateException("Lỗi gửi lệnh lên sàn");
        } catch (IllegalStateException e) {
            System.out.println("[NUỐT LỖI] " + e.getMessage() + " -> interceptor tưởng method thành công");
        }
    }
}
