package com.tutorial.design.patterns.creational;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CreationalPatternsTest {

    @Test
    void enumSingleton_serializationVanLaInstanceCu() throws Exception {
        assertThat(SingletonDemo.roundTrip(SingletonDemo.OrderIdSequence.INSTANCE)).isSameAs(SingletonDemo.OrderIdSequence.INSTANCE);
    }

    @Test
    void singletonCoDien_serializationRaObjectMoi() throws Exception {
        assertThat(SingletonDemo.roundTrip(SingletonDemo.ClassicSequence.INSTANCE)).isNotSameAs(SingletonDemo.ClassicSequence.INSTANCE);
    }

    @Test
    void factory_taoDungLoaiLenh() {
        assertThat(OrderFactoryDemo.OrderFactory.fromRequest(Map.of("type", "LO", "symbol", "FPT", "qty", "100", "price", "1000")))
                .isInstanceOf(OrderFactoryDemo.LimitOrder.class);
        assertThat(OrderFactoryDemo.OrderFactory.fromRequest(Map.of("type", "ATO", "symbol", "FPT", "qty", "100")))
                .isInstanceOf(OrderFactoryDemo.AtoOrder.class);
        assertThatThrownBy(() -> OrderFactoryDemo.OrderFactory.fromRequest(Map.of("type", "STOP", "symbol", "FPT", "qty", "100")))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
