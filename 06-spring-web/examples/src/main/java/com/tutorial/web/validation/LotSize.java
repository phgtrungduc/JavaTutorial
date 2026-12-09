package com.tutorial.web.validation;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Custom constraint: khối lượng phải là bội số của lô (HOSE: lô chẵn 100 cổ phiếu).
 * Xem 01-spring-mvc-rest-api.md, Phần 5.4 "Custom constraint".
 *
 * <p>Ba thuộc tính {@code message/groups/payload} là BẮT BUỘC theo chuẩn Jakarta Validation; thiếu một cái
 * thì Hibernate Validator ném {@code ConstraintDefinitionException} lúc khởi tạo validator.
 * {@code {value}} trong message được thay bằng giá trị thuộc tính {@link #value()}.
 *
 * <p>Thử chọc ngoáy: đổi {@code @LotSize(100)} trong PlaceOrderRequest thành {@code @LotSize(10)} rồi chạy
 * {@code ValidationTest}: test "quantity 150" sẽ đỏ vì 150 giờ đã hợp lệ.
 */
@Documented
@Constraint(validatedBy = LotSizeValidator.class)
@Target({ElementType.FIELD, ElementType.PARAMETER, ElementType.RECORD_COMPONENT})
@Retention(RetentionPolicy.RUNTIME)
public @interface LotSize {
    int value() default 100;

    String message() default "khối lượng phải là bội số của lô {value}";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};
}
