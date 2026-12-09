package com.tutorial.testing.order;

import java.math.BigDecimal;

/** Cổng tới hệ thống quản lý rủi ro BÊN NGOÀI (thực tế là HTTP). Trong test luôn được thay bằng mock. */
public interface RiskClient {

    RiskDecision check(String accountId, BigDecimal orderValue);

    record RiskDecision(boolean approved, String reason) {
        public static RiskDecision approve() { return new RiskDecision(true, null); }
        public static RiskDecision reject(String reason) { return new RiskDecision(false, reason); }
    }
}
