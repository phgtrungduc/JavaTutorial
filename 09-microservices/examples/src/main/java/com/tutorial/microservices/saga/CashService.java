package com.tutorial.microservices.saga;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;

/**
 * Participant "Cash Service": mỗi method là MỘT local transaction trong saga.
 * Ngoài đời đây là một service riêng có DB riêng, nhận command qua broker; ở đây gọi trực tiếp cho dễ theo dõi.
 */
@Service
public class CashService {

    private final CashAccountRepository accounts;
    private final CashHoldRepository holds;

    CashService(CashAccountRepository accounts, CashHoldRepository holds) {
        this.accounts = accounts;
        this.holds = holds;
    }

    /** Bước có thể bù (compensatable): giữ tiền. Gọi lại với cùng orderId thì không giữ thêm (idempotent). */
    @Transactional
    public void hold(String orderId, String accountNo, BigDecimal amount) {
        if (holds.existsById(orderId)) return;
        CashAccount acc = accounts.findById(accountNo).orElseThrow();
        acc.hold(amount);   // ném InsufficientFundsException nếu không đủ tiền → transaction này rollback
        holds.save(new CashHold(orderId, accountNo, amount));
    }

    /**
     * Giao dịch bù (compensating transaction): hoàn tiền đã giữ. Hoàn tác về NGHIỆP VỤ, không xoá lịch sử:
     * dòng cash_holds vẫn còn, chỉ đổi trạng thái sang RELEASED.
     *
     * @return true nếu lần gọi này thực sự hoàn tiền; false nếu đã hoàn trước đó (hoặc chưa từng giữ) – idempotent.
     */
    @Transactional
    public boolean release(String orderId) {
        CashHold hold = holds.findById(orderId).orElse(null);
        if (hold == null || hold.getStatus() == CashHold.Status.RELEASED) return false;
        accounts.findById(hold.getAccountNo()).orElseThrow().release(hold.getAmount());
        hold.markReleased();
        return true;
    }

    @Transactional(readOnly = true)
    public CashAccount account(String accountNo) {
        return accounts.findById(accountNo).orElseThrow();
    }

    @Transactional
    public void openAccount(String accountNo, BigDecimal available) {
        accounts.save(new CashAccount(accountNo, available));
    }
}
