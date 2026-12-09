package com.tutorial.web.validation;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;

/**
 * Logic của {@link LotSize}. Validator do Spring tạo (SpringConstraintValidatorFactory) nên có thể
 * inject bean vào đây (vd tra bảng lô theo sàn) - nhưng đừng dùng nó thay unique constraint của DB
 * (01-spring-mvc-rest-api.md, Phần 5.4).
 */
public class LotSizeValidator implements ConstraintValidator<LotSize, Integer> {

    private int lot;

    @Override
    public void initialize(LotSize annotation) {
        this.lot = annotation.value(); // đọc tham số của annotation một lần
    }

    @Override
    public boolean isValid(Integer value, ConstraintValidatorContext ctx) {
        // null coi là hợp lệ: "bắt buộc hay không" là việc của @NotNull, mỗi constraint làm một việc.
        return value == null || value % lot == 0;
    }
}
