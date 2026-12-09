package com.tutorial.design.patterns.creational;

import com.tutorial.design.patterns.creational.OrderBuilderDemo.Order;
import com.tutorial.design.patterns.creational.OrderBuilderDemo.Side;
import com.tutorial.design.patterns.creational.OrderBuilderDemo.TimeInForce;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OrderBuilderDemoTest {

    @Test
    void macDinhLaLenhDay() {
        assertThat(Order.builder("A", "FPT", Side.BUY, 100).build().tif()).isEqualTo(TimeInForce.DAY);
    }

    @Test
    void gtdKhongCoGia_biBuildTuChoi() {
        assertThatThrownBy(() -> Order.builder("A", "FPT", Side.BUY, 100).goodTill(LocalDate.now().plusDays(1)).build())
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("GTD");
    }

    @Test
    void khoiLuongLe_biTuChoi() {
        assertThatThrownBy(() -> Order.builder("A", "FPT", Side.BUY, 150).build()).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void buildHaiLan_haiObjectDocLap() {
        Order.Builder b = Order.builder("A", "FPT", Side.BUY, 100).price(BigDecimal.TEN);
        Order first = b.build();
        Order second = b.qty(500).build();
        assertThat(first.qty()).isEqualTo(100);
        assertThat(second.qty()).isEqualTo(500);
    }
}
