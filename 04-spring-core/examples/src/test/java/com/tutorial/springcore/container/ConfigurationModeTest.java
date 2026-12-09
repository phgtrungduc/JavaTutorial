package com.tutorial.springcore.container;

import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@code @Configuration} full mode vs lite mode: gọi method {@code @Bean} hai lần ra một hay hai object?
 *
 * <p>Xem {@code 04-spring-core/01-ioc-di-bean.md}, Phần 3 (mục 3.3).
 *
 * <p><b>Bối cảnh:</b> {@code ConnectionPool} là tài nguyên đắt (giả lập connection pool tới DB lệnh).
 * {@code OrderDao} và {@code TradeDao} đều cần pool. Cả hai config đều viết {@code new OrderDao(pool())}, tức
 * là gọi thẳng method {@code pool()} như Java thuần.
 *
 * <p><b>Cách chạy:</b> {@code mvn -q -f 04-spring-core/examples/pom.xml test -Dtest=ConfigurationModeTest}
 *
 * <p><b>Kết quả mong đợi:</b>
 * <ul>
 *   <li>Full mode: class config thật là {@code FullConfig$$SpringCGLIB$$0}. Lời gọi {@code pool()} nội bộ đi vào
 *       method override của class con CGLIB, method này trả bean có sẵn trong container. Kết quả: 1 pool.</li>
 *   <li>Lite mode ({@code proxyBeanMethods = false}): không có class con, {@code pool()} là lời gọi Java thuần
 *       nên chạy lại thân method. Kết quả: 3 pool (1 bean trong container + 2 pool "lậu" bên trong DAO).</li>
 *   <li>{@code SafeLiteConfig}: lite mode nhưng nhận pool qua THAM SỐ method {@code @Bean} → vẫn 1 pool.
 *       Đây là cách Boot viết mọi auto-configuration.</li>
 * </ul>
 *
 * <p><b>Thử chọc ngoáy:</b>
 * <ol>
 *   <li>Thêm {@code final} vào method {@code pool()} của {@code FullConfig}: context khởi động lỗi vì CGLIB
 *       không override được method {@code @Bean} final.</li>
 *   <li>Đổi {@code pool()} trong {@code FullConfig} thành {@code static}: lời gọi static không bị chặn nên lại ra
 *       nhiều pool (đó cũng là lý do {@code BeanFactoryPostProcessor} nên khai báo bằng method static).</li>
 *   <li>Xem console: thông điệp {@code "Tạo ConnectionPool #n"} in ra mấy lần ở mỗi mode.</li>
 * </ol>
 */
class ConfigurationModeTest {

    static class ConnectionPool {
        static int created = 0;
        final int id = ++created;
        ConnectionPool() { System.out.println("  Tạo ConnectionPool #" + id); }
    }

    record OrderDao(ConnectionPool pool) { }
    record TradeDao(ConnectionPool pool) { }

    @Configuration // mặc định proxyBeanMethods = true → FULL mode
    static class FullConfig {
        @Bean ConnectionPool pool() { return new ConnectionPool(); }
        @Bean OrderDao orderDao() { return new OrderDao(pool()); }
        @Bean TradeDao tradeDao() { return new TradeDao(pool()); }
    }

    @Configuration(proxyBeanMethods = false) // LITE mode
    static class LiteConfig {
        @Bean ConnectionPool pool() { return new ConnectionPool(); }
        @Bean OrderDao orderDao() { return new OrderDao(pool()); }   // NGUY HIỂM: tạo pool mới
        @Bean TradeDao tradeDao() { return new TradeDao(pool()); }   // NGUY HIỂM: tạo pool mới
    }

    @Configuration(proxyBeanMethods = false)
    static class SafeLiteConfig {
        @Bean ConnectionPool pool() { return new ConnectionPool(); }
        @Bean OrderDao orderDao(ConnectionPool pool) { return new OrderDao(pool); } // nhận từ container
        @Bean TradeDao tradeDao(ConnectionPool pool) { return new TradeDao(pool); }
    }

    @Test
    void fullMode_goiPoolNhieuLanVanRaMotBean() {
        ConnectionPool.created = 0;
        try (var ctx = new AnnotationConfigApplicationContext(FullConfig.class)) {
            String configClass = ctx.getBean(FullConfig.class).getClass().getSimpleName();
            System.out.println("[KẾT QUẢ] full mode: class config = " + configClass
                    + ", số pool đã tạo = " + ConnectionPool.created);

            assertThat(configClass).contains("$$SpringCGLIB$$");
            assertThat(ctx.getBean(OrderDao.class).pool()).isSameAs(ctx.getBean(ConnectionPool.class));
            assertThat(ConnectionPool.created).isEqualTo(1);
        }
    }

    @Test
    void liteMode_moiLanGoiLaMotObjectMoi() {
        ConnectionPool.created = 0;
        try (var ctx = new AnnotationConfigApplicationContext(LiteConfig.class)) {
            String configClass = ctx.getBean(LiteConfig.class).getClass().getSimpleName();
            System.out.println("[KẾT QUẢ] lite mode: class config = " + configClass
                    + ", số pool đã tạo = " + ConnectionPool.created + " (mong đợi 1, thực tế 3!)");

            assertThat(configClass).doesNotContain("$$");
            assertThat(ctx.getBean(OrderDao.class).pool()).isNotSameAs(ctx.getBean(ConnectionPool.class));
            assertThat(ConnectionPool.created).isEqualTo(3);
        }
    }

    @Test
    void liteMode_nhanQuaThamSo_vanDung() {
        ConnectionPool.created = 0;
        try (var ctx = new AnnotationConfigApplicationContext(SafeLiteConfig.class)) {
            assertThat(ctx.getBean(OrderDao.class).pool()).isSameAs(ctx.getBean(TradeDao.class).pool());
            assertThat(ConnectionPool.created).isEqualTo(1);
        }
    }
}
