package com.tutorial.dataaccess.repository;

import com.tutorial.dataaccess.domain.Account;
import jakarta.persistence.LockModeType;
import jakarta.persistence.QueryHint;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface AccountRepository extends JpaRepository<Account, Long> {

    /**
     * Pessimistic lock: Hibernate sinh "select ... for update" (01-jpa-hibernate.md, Phần 10.3).
     * Transaction khác gọi cùng method với cùng id sẽ BỊ CHẶN tới khi transaction này commit/rollback.
     * Hint lock timeout 5 giây được Hibernate dịch TUỲ DB: Oracle thành "for update wait 5"; còn H2 không hỗ trợ
     * chờ N giây trong câu SQL nên giá trị dương bị bỏ qua (đã kiểm chứng trong PessimisticLockingTest) – với nhiều
     * dialect chỉ 0 (NOWAIT) và -2 (SKIP LOCKED) chắc chắn có tác dụng. Khi đó lock timeout của chính DB quyết định:
     * H2 mặc định khoảng 1–2 giây, PostgreSQL mặc định chờ vô hạn (trừ khi đặt lock_timeout).
     * Quá timeout → Spring ném PessimisticLockingFailureException.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "5000"))
    @Query("select a from Account a where a.id = :id")
    Optional<Account> findForUpdate(@Param("id") Long id);
}
