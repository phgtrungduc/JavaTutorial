package com.tutorial.springcore.app.tx;

import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * "Máy dò" transaction: đọc ThreadLocal của {@link TransactionSynchronizationManager} để biết dòng code hiện tại
 * có đang chạy trong một transaction thật hay không. Dùng để CHỨNG MINH thay vì đoán.
 */
public final class TxProbe {
    private TxProbe() { }

    public static boolean active() {
        return TransactionSynchronizationManager.isActualTransactionActive();
    }

    public static String describe() {
        return active()
                ? "tx ĐANG MỞ [" + TransactionSynchronizationManager.getCurrentTransactionName() + "]"
                : "KHÔNG có transaction";
    }
}
