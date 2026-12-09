package com.tutorial.testing.fee;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Tính phí giao dịch theo bậc giá trị lệnh (logic thuần, không phụ thuộc gì): ứng viên lý tưởng cho unit test và
 * {@code @ParameterizedTest}.
 *
 * <pre>
 * giá trị &lt; 100 triệu          : 0.25%
 * 100 triệu ≤ giá trị &lt; 1 tỷ    : 0.20%
 * giá trị ≥ 1 tỷ                : 0.15%
 * Kênh BROKER (qua môi giới)    : cộng thêm 0.05%
 * Phí tối thiểu                 : 5.000 đ;  làm tròn tới đồng (HALF_UP)
 * </pre>
 */
public class FeeCalculator {

    public enum Channel { ONLINE, BROKER }

    static final BigDecimal MIN_FEE = new BigDecimal("5000");
    private static final BigDecimal HUNDRED_MILLION = new BigDecimal("100000000");
    private static final BigDecimal ONE_BILLION = new BigDecimal("1000000000");

    public BigDecimal fee(BigDecimal tradeValue, Channel channel) {
        if (tradeValue == null || tradeValue.signum() <= 0) {
            throw new IllegalArgumentException("Giá trị giao dịch phải dương: " + tradeValue);
        }
        BigDecimal rate;
        if (tradeValue.compareTo(HUNDRED_MILLION) < 0) rate = new BigDecimal("0.0025");
        else if (tradeValue.compareTo(ONE_BILLION) < 0) rate = new BigDecimal("0.0020");
        else rate = new BigDecimal("0.0015");

        if (channel == Channel.BROKER) rate = rate.add(new BigDecimal("0.0005"));

        BigDecimal fee = tradeValue.multiply(rate).setScale(0, RoundingMode.HALF_UP);
        return fee.max(MIN_FEE);
    }
}
