package com.tutorial.design.patterns.structural;

import com.tutorial.design.patterns.structural.DecoratorDemo.ExchangeSender;
import com.tutorial.design.patterns.structural.DecoratorDemo.LoggingSender;
import com.tutorial.design.patterns.structural.DecoratorDemo.RetryingSender;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DecoratorDemoTest {

    @Test
    void logBocNgoaiRetry_chiLogMotLanChoCaBaLanThu() {
        ExchangeSender base = new ExchangeSender(2);
        LoggingSender logging = new LoggingSender(new RetryingSender(base, 3));
        assertThat(logging.send("X")).isEqualTo("ACK(X)");
        assertThat(base.calls).isEqualTo(3);
        assertThat(logging.log).hasSize(1);
    }

    @Test
    void retryBocNgoaiLog_logChoTungLanThu() {
        ExchangeSender base = new ExchangeSender(2);
        LoggingSender logging = new LoggingSender(base);
        new RetryingSender(logging, 3).send("X");
        assertThat(logging.log).hasSize(3);    // thứ tự bọc quyết định ngữ nghĩa
    }

    @Test
    void hetLuotRetry_exceptionDiXuyenQua() {
        assertThatThrownBy(() -> new RetryingSender(new ExchangeSender(5), 2).send("X")).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void adapter_dichMaPhanHoi() {
        var adapter = new AdapterDemo.FixGatewayAdapter(new AdapterDemo.LegacyFixClient());
        var ack = adapter.submit(new AdapterDemo.Order("C-1", "FPT", true, 100, java.math.BigDecimal.ZERO));
        assertThat(ack.status()).isEqualTo(AdapterDemo.AckStatus.REJECTED);
    }
}
