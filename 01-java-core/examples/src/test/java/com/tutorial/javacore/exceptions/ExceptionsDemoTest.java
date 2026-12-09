package com.tutorial.javacore.exceptions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

/** Khóa lại các bẫy finally và ngữ nghĩa try-with-resources. */
class ExceptionsDemoTest {

    @Test
    void returnTrongFinally_nuotException() {
        assertThat(FinallyTrapsDemo.placeOrderSwallowed()).isZero(); // không có exception nào bay ra
    }

    @Test
    void giaTriTraVe_duocChotTruocKhiFinallyChay() {
        assertThat(FinallyTrapsDemo.lockedQty()).isEqualTo(100);
    }

    @Test
    void finallySuaNoiDungObject_callerThay() {
        assertThat(FinallyTrapsDemo.auditTrail()).containsExactly("try", "finally");
    }

    @Test
    void exceptionTrongFinally_cheMatLoiGoc() {
        assertThatThrownBy(FinallyTrapsDemo::closeHidesRootCause)
                .hasMessage("đóng kết nối thất bại")
                .satisfies(e -> assertThat(e.getSuppressed()).isEmpty()); // lỗi gốc không còn dấu vết
    }

    @Test
    void tryWithResources_dongNguocThuTuVaGiuLoiGoc() {
        RuntimeException e = TryWithResourcesDemo.sendOrder("BUY VNM 100");

        assertThat(TryWithResourcesDemo.LOG).containsExactly(
                "open conn", "open session", "send BUY VNM 100", "close session", "close conn", "catch");
        assertThat(e).isInstanceOf(IllegalArgumentException.class).hasMessageStartingWith("Sàn từ chối lệnh");
        assertThat(e.getSuppressed()).extracting(Throwable::getMessage)
                .containsExactly("lỗi đóng session", "lỗi đóng connection");
    }
}
