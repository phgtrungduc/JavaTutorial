package com.tutorial.springcore.app.aop;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Đánh dấu method cần đo thời gian. {@code RUNTIME} là BẮT BUỘC: thiếu nó thì lúc chạy reflection không thấy
 * annotation và aspect coi như không tồn tại (thử đổi thành {@code CLASS} rồi chạy {@code AopTimingTest}).
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface Timed {
}
