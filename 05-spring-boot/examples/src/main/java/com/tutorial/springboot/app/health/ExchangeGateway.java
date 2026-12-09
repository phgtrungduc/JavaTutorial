package com.tutorial.springboot.app.health;

import com.tutorial.springboot.app.config.OmsProperties;
import org.springframework.stereotype.Component;

import java.util.concurrent.atomic.AtomicBoolean;

/** Giả lập kết nối FIX tới sàn. {@link #setConnected(boolean)} để test "rút dây mạng". */
@Component
public class ExchangeGateway {

    private final String exchange;
    private final AtomicBoolean connected = new AtomicBoolean(true);

    public ExchangeGateway(OmsProperties oms) {
        this.exchange = oms.exchange();
    }

    public boolean isConnected() { return connected.get(); }
    public void setConnected(boolean value) { connected.set(value); }
    public String exchange() { return exchange; }
}
