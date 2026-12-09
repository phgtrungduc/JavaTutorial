package com.tutorial.springcore.app.tx.visibility;

import com.tutorial.springcore.app.tx.TxProbe;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * {@code @Transactional} trên method private / package-private / public.
 * Xem {@code 04-spring-core/02-aop-proxy-transaction.md}, Phần 10 (mục 10.1).
 *
 * <p>Mỗi method trả về {@code true} nếu lúc chạy CÓ transaction thật. Test: {@code TransactionalLimitationsTest}.
 */
@Service
public class MethodVisibilityService {

    /** public, không annotation, gọi nội bộ method private có @Transactional. */
    public boolean callPrivateTransactional() {
        return privateTx();
    }

    @Transactional   // VÔ TÁC DỤNG: proxy không override được method private (IntelliJ cũng cảnh báo)
    private boolean privateTx() {
        return TxProbe.active();
    }

    /** Package-private + @Transactional: từ Spring 6.0 hoạt động với CGLIB proxy khi gọi từ bean khác cùng package. */
    @Transactional
    boolean packagePrivateTx() {
        return TxProbe.active();
    }

    @Transactional
    public boolean publicTx() {
        return TxProbe.active();
    }
}
