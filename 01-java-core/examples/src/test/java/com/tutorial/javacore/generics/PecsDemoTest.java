package com.tutorial.javacore.generics;

import static org.assertj.core.api.Assertions.assertThat;

import com.tutorial.javacore.generics.PecsDemo.LimitOrder;
import com.tutorial.javacore.generics.PecsDemo.Order;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** PECS: cùng một method nhận được nhiều kiểu List nhờ wildcard. */
class PecsDemoTest {

    @Test
    void extends_choPhepDocTuListCuaKieuCon() {
        List<LimitOrder> limits = List.of(new LimitOrder("VNM", 100, new BigDecimal("70000")));

        assertThat(PecsDemo.totalNotional(limits)).isEqualByComparingTo("7000000");
    }

    @Test
    void super_choPhepGhiVaoListCuaKieuCha() {
        List<Order> orders = new ArrayList<>();
        List<Object> objects = new ArrayList<>();

        PecsDemo.addDefaults(orders);
        PecsDemo.addDefaults(objects);

        assertThat(orders).hasSize(1).first().isInstanceOf(LimitOrder.class);
        assertThat(objects).hasSize(1);
    }
}
