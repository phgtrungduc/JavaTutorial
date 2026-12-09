package com.tutorial.testing.order;

import org.springframework.stereotype.Component;

import java.math.BigDecimal;

/** Cài đặt "giả" cho môi trường dev: luôn duyệt. Production sẽ là một HTTP client. */
@Component
public class AlwaysApproveRiskClient implements RiskClient {
    @Override
    public RiskDecision check(String accountId, BigDecimal orderValue) {
        return RiskDecision.approve();
    }
}
