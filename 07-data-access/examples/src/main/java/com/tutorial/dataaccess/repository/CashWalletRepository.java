package com.tutorial.dataaccess.repository;

import com.tutorial.dataaccess.domain.CashWallet;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CashWalletRepository extends JpaRepository<CashWallet, Long> {
}
