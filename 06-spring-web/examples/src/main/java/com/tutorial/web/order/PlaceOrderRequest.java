package com.tutorial.web.order;

import com.tutorial.web.validation.LotSize;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;

import java.math.BigDecimal;

/**
 * Body của {@code POST /api/v1/orders}. Xem 01-spring-mvc-rest-api.md, Phần 5.1 và 5.4.
 *
 * <p>Constraint đặt trên record component; chỉ có tác dụng khi controller ghi {@code @Valid}
 * trước {@code @RequestBody}. Quên {@code @Valid} là KHÔNG có gì được kiểm tra (khác ASP.NET Core
 * {@code [ApiController]} tự validate).
 *
 * <p>Thử chọc ngoáy: bỏ {@code @NotNull} trên {@code side} rồi gửi body thiếu side -> request lọt qua,
 * service nhận {@code side = null}. Mỗi constraint chỉ làm đúng một việc: {@link LotSize} coi null là hợp lệ.
 */
public record PlaceOrderRequest(
        // Mã chứng khoán sàn VN: 3 chữ in hoa (FPT, VNM, HPG...). null cũng bị @Pattern bỏ qua nên cần @NotNull.
        @NotNull @Pattern(regexp = "^[A-Z]{3}$", message = "symbol phải gồm 3 chữ cái in hoa") String symbol,
        @NotNull Order.Side side,
        // Custom constraint: HOSE giao dịch theo lô 100 cổ phiếu
        @NotNull @Positive @LotSize(100) Integer quantity,
        @NotNull @DecimalMin(value = "0.01") @Digits(integer = 10, fraction = 2) BigDecimal price) {
}
