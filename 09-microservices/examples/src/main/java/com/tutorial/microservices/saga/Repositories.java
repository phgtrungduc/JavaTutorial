package com.tutorial.microservices.saga;

import org.springframework.data.jpa.repository.JpaRepository;

/** Gom các repository nhỏ của package saga vào một file cho gọn. */
final class Repositories {
    private Repositories() {
    }
}

interface CashAccountRepository extends JpaRepository<CashAccount, String> {
}

interface CashHoldRepository extends JpaRepository<CashHold, String> {
}

interface OrderSagaRepository extends JpaRepository<OrderSaga, String> {
}
