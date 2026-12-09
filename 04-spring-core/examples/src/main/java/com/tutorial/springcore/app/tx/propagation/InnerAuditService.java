package com.tutorial.springcore.app.tx.propagation;

import com.tutorial.springcore.app.tx.TradeOrder;
import com.tutorial.springcore.app.tx.TradeOrderRepository;
import com.tutorial.springcore.app.tx.TxProbe;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Phía "inner" của các demo propagation. Mỗi method lưu một bản ghi rồi (tùy tham số) ném lỗi.
 * Phải là bean RIÊNG với outer, nếu không sẽ dính self-invocation và propagation chẳng có nghĩa gì.
 * Xem {@code 04-spring-core/02-aop-proxy-transaction.md}, Phần 6 và Phần 9.
 */
@Service
public class InnerAuditService {

    private final TradeOrderRepository repo;

    public InnerAuditService(TradeOrderRepository repo) {
        this.repo = repo;
    }

    @Transactional(propagation = Propagation.REQUIRED)       // tham gia transaction của outer
    public void required(String symbol, boolean fail) {
        System.out.println("  inner REQUIRED      -> " + TxProbe.describe());
        repo.save(new TradeOrder(symbol, 1));
        if (fail) throw new IllegalStateException("inner REQUIRED lỗi");
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)   // tạm dừng outer, mở transaction vật lý mới
    public void requiresNew(String symbol, boolean fail) {
        System.out.println("  inner REQUIRES_NEW  -> " + TxProbe.describe());
        repo.save(new TradeOrder(symbol, 1));
        if (fail) throw new IllegalStateException("inner REQUIRES_NEW lỗi");
    }

    /**
     * NESTED trên JpaTransactionManager + Hibernate: Spring ném {@code NestedTransactionNotSupportedException}
     * ("JpaDialect does not support savepoints") ngay khi vào method, vì rollback về savepoint chỉ tác động lên JDBC
     * connection chứ không dọn được persistence context của Hibernate. Demo NESTED chạy đúng: {@link NestedSavepointService}.
     */
    @Transactional(propagation = Propagation.NESTED)
    public void nestedWithJpa(String symbol) {
        repo.save(new TradeOrder(symbol, 1));
    }
}
