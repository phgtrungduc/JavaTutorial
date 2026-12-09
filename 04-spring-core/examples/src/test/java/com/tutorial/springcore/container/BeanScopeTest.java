package com.tutorial.springcore.container;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Lookup;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Scope;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Bean scope: inject PROTOTYPE vào SINGLETON thì "prototype" chỉ còn MỘT instance.
 *
 * <p>Xem {@code 04-spring-core/01-ioc-di-bean.md}, Phần 7 (mục 7.3).
 *
 * <p><b>Bối cảnh nghiệp vụ:</b> {@code OrderTicket} là "phiếu lệnh" tạm, gom các lệnh con trước khi gửi
 * lên sàn. Mỗi lần đặt lệnh phải là một phiếu MỚI (prototype). Ba service singleton dùng phiếu theo ba cách:
 * <ul>
 *   <li>{@code NaiveDesk}: inject thẳng qua constructor (SAI: mọi lần dùng chung một phiếu).</li>
 *   <li>{@code ProviderDesk}: inject {@code ObjectProvider<OrderTicket>} (ĐÚNG, cách khuyên dùng).</li>
 *   <li>{@code LookupDesk}: method {@code @Lookup} do Spring override bằng CGLIB (ĐÚNG).</li>
 * </ul>
 *
 * <p><b>Cách chạy:</b> {@code mvn -q -f 04-spring-core/examples/pom.xml test -Dtest=BeanScopeTest}
 * hoặc bấm Run cạnh tên class trong IntelliJ. Ở đây dùng thẳng {@link AnnotationConfigApplicationContext}
 * (Spring Core thuần, không có Boot) để thấy container hoạt động không cần "phép màu" nào của Boot.
 *
 * <p><b>Kết quả mong đợi:</b> {@code NaiveDesk} gọi hai lần ra CÙNG một phiếu, phiếu lần 2 còn dính lệnh của
 * lần 1 ({@code [VNM, FPT]}); hai desk còn lại mỗi lần một phiếu mới. Vì sao: singleton chỉ được tạo một
 * lần, nên constructor chỉ chạy một lần, nên dependency prototype chỉ được "lấy" đúng một lần.
 *
 * <p><b>Thử chọc ngoáy:</b>
 * <ol>
 *   <li>Bỏ {@code @Scope("prototype")} trên {@code OrderTicket}: test {@code providerDesk} và
 *       {@code lookupDesk} sẽ fail vì giờ ai lấy cũng ra một phiếu duy nhất.</li>
 *   <li>Thêm {@code proxyMode = ScopedProxyMode.TARGET_CLASS} vào {@code @Scope} rồi in
 *       {@code ticket.add("X"); ticket.symbols()} trong {@code NaiveDesk}: kết quả rỗng, vì MỖI LỜI GỌI METHOD
 *       trên scoped proxy lại tạo phiếu mới (mục 7.3, cách 3: scoped proxy thường sai với prototype).</li>
 *   <li>In {@code lookupDesk.getClass().getName()}: thấy {@code LookupDesk$$SpringCGLIB$$0}, chứng tỏ Spring
 *       đã sinh class con để override method {@code @Lookup}.</li>
 * </ol>
 */
class BeanScopeTest {

    @Component
    @Scope("prototype")
    static class OrderTicket {
        private static int counter = 0;
        private final int no = ++counter;          // số thứ tự phiếu, để nhìn bằng mắt
        private final List<String> symbols = new ArrayList<>();

        void add(String symbol) { symbols.add(symbol); }
        List<String> symbols() { return symbols; }
        @Override public String toString() { return "Ticket#" + no + symbols; }
    }

    /** SAI: prototype bị "đóng băng" thành 1 instance vì chỉ inject một lần lúc tạo singleton. */
    @Component
    static class NaiveDesk {
        private final OrderTicket ticket;
        NaiveDesk(OrderTicket ticket) { this.ticket = ticket; }

        OrderTicket placeOrder(String symbol) {
            ticket.add(symbol);
            return ticket;
        }
    }

    /** ĐÚNG: inject "cách để lấy phiếu"; mỗi lần getObject() là một lần lấy → phiếu mới. */
    @Component
    static class ProviderDesk {
        private final ObjectProvider<OrderTicket> tickets;
        ProviderDesk(ObjectProvider<OrderTicket> tickets) { this.tickets = tickets; }

        OrderTicket placeOrder(String symbol) {
            OrderTicket t = tickets.getObject();
            t.add(symbol);
            return t;
        }
    }

    /** ĐÚNG: Spring sinh class con CGLIB, override newTicket() thành getBean(OrderTicket.class). */
    @Component
    static abstract class LookupDesk {
        OrderTicket placeOrder(String symbol) {
            OrderTicket t = newTicket();
            t.add(symbol);
            return t;
        }

        @Lookup
        protected abstract OrderTicket newTicket();
    }

    @Test
    void naiveDesk_prototypeChiCoMotInstance() {
        try (var ctx = new AnnotationConfigApplicationContext(OrderTicket.class, NaiveDesk.class)) {
            NaiveDesk desk = ctx.getBean(NaiveDesk.class);
            OrderTicket first = desk.placeOrder("VNM");
            OrderTicket second = desk.placeOrder("FPT");

            System.out.println("[KẾT QUẢ] NaiveDesk: lần 1 = " + first + ", lần 2 = " + second
                    + " -> cùng một phiếu, lệnh của khách trước dính sang khách sau!");
            assertThat(second).isSameAs(first);
            assertThat(second.symbols()).containsExactly("VNM", "FPT");
        }
    }

    @Test
    void providerDesk_moiLanMotInstanceMoi() {
        try (var ctx = new AnnotationConfigApplicationContext(OrderTicket.class, ProviderDesk.class)) {
            ProviderDesk desk = ctx.getBean(ProviderDesk.class);
            OrderTicket first = desk.placeOrder("VNM");
            OrderTicket second = desk.placeOrder("FPT");

            System.out.println("[KẾT QUẢ] ProviderDesk: " + first + " / " + second + " -> hai phiếu độc lập");
            assertThat(second).isNotSameAs(first);
            assertThat(second.symbols()).containsExactly("FPT");
        }
    }

    @Test
    void lookupDesk_springOverrideMethodBangCglib() {
        try (var ctx = new AnnotationConfigApplicationContext(OrderTicket.class, LookupDesk.class)) {
            LookupDesk desk = ctx.getBean(LookupDesk.class);
            OrderTicket first = desk.placeOrder("VNM");
            OrderTicket second = desk.placeOrder("FPT");

            System.out.println("[KẾT QUẢ] LookupDesk class thật = " + desk.getClass().getSimpleName()
                    + ", phiếu: " + first + " / " + second);
            assertThat(desk.getClass().getName()).contains("$$SpringCGLIB$$");
            assertThat(second).isNotSameAs(first);
        }
    }
}
