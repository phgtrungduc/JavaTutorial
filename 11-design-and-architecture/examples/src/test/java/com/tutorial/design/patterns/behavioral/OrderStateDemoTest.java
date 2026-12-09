package com.tutorial.design.patterns.behavioral;

import com.tutorial.design.patterns.behavioral.OrderStateDemo.Order;
import com.tutorial.design.patterns.behavioral.OrderStateDemo.Status;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OrderStateDemoTest {

    @Test
    void khopMotPhanRoiKhopHet_new_partially_filled() {
        Order o = new Order("O", 1_000);
        o.fill(400);
        assertThat(o.status()).isEqualTo(Status.PARTIALLY_FILLED);
        o.fill(600);
        assertThat(o.status()).isEqualTo(Status.FILLED);
        assertThat(o.history()).containsExactly("NEW", "PARTIALLY_FILLED", "FILLED");
    }

    @Test
    void khopToanBoNgay_new_filled() {
        Order o = new Order("O", 500);
        o.fill(500);
        assertThat(o.history()).containsExactly("NEW", "FILLED");
    }

    @Test
    void huySauKhiKhopMotPhan_giuPhanDaKhop() {
        Order o = new Order("O", 1_000);
        o.fill(300);
        o.cancel();
        assertThat(o.status()).isEqualTo(Status.CANCELED);
        assertThat(o.filledQty()).isEqualTo(300);
        assertThat(o.remainingQty()).isZero();
    }

    @Test
    void trangThaiCuoi_tuChoiMoiThaoTac() {
        Order filled = new Order("O", 100);
        filled.fill(100);
        assertThatThrownBy(filled::cancel).isInstanceOf(IllegalStateException.class);

        Order canceled = new Order("P", 100);
        canceled.cancel();
        assertThatThrownBy(() -> canceled.fill(100)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void khopVuotKhoiLuong_biTuChoi_trangThaiKhongDoi() {
        Order o = new Order("O", 1_000);
        o.fill(300);
        assertThatThrownBy(() -> o.fill(800)).isInstanceOf(IllegalArgumentException.class);
        assertThat(o.status()).isEqualTo(Status.PARTIALLY_FILLED);
        assertThat(o.filledQty()).isEqualTo(300);
    }

    @Test
    void observer_listenerLoiKhongAnhHuongListenerKhac() {
        var publisher = new ObserverDemo.TradeEventPublisher();
        int[] received = {0};
        publisher.subscribe(e -> { throw new IllegalStateException("hỏng"); });
        publisher.subscribe(e -> received[0]++);
        int delivered = publisher.publish(new ObserverDemo.OrderFilled("O", "A", "FPT", 100, 1));
        assertThat(delivered).isEqualTo(1);
        assertThat(received[0]).isEqualTo(1);
    }

    @Test
    void templateMethod_lenhSaiLo_dungOValidate_khongPhongToa() {
        var p = new TemplateMethodDemo.StockOrderProcessor();
        assertThatThrownBy(() -> p.process(new TemplateMethodDemo.Order("STOCK", "VNM", 150, 1)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(p.steps).isEmpty();
    }
}
