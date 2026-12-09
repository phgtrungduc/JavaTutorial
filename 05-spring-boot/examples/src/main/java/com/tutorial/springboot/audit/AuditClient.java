package com.tutorial.springboot.audit;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * "Thư viện" audit mà team platform muốn mọi service dùng chung. Trong thực tế nó gửi HTTP tới audit server;
 * ở đây chỉ ghi vào bộ nhớ để test kiểm tra được.
 *
 * <p>Class này KHÔNG có {@code @Component}: nó được tạo bởi {@link AuditAutoConfiguration}, giống cách các thư viện
 * thật (DataSource, ObjectMapper...) được Boot tạo ra.
 */
public class AuditClient {

    private final String endpoint;
    private final Duration timeout;
    private final List<String> sent = new CopyOnWriteArrayList<>();

    public AuditClient(String endpoint, Duration timeout) {
        this.endpoint = endpoint;
        this.timeout = timeout;
    }

    public void send(String action) {
        sent.add(action);
        System.out.println("[AUDIT -> " + endpoint + ", timeout " + timeout.toMillis() + "ms] " + action);
    }

    public String endpoint() { return endpoint; }
    public Duration timeout() { return timeout; }
    public List<String> sent() { return sent; }
}
