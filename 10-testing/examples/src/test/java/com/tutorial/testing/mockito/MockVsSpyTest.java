package com.tutorial.testing.mockito;

import com.tutorial.testing.order.TradeOrderRepository;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Mock vs Spy, và bẫy {@code when(spy.x())} gọi method THẬT.
 *
 * <p>Xem {@code 10-testing/01-testing-junit-mockito-spring.md}, Phần 4 (mục 4.2).
 *
 * <p><b>Cách chạy:</b> {@code mvn -q -f 10-testing/examples/pom.xml test -Dtest=MockVsSpyTest}
 *
 * <p><b>Kết quả mong đợi:</b>
 * <ul>
 *   <li>Mock: method chưa stub trả giá trị mặc định ({@code Optional.empty()}, {@code 0}, list rỗng, {@code null}).</li>
 *   <li>Spy: method chưa stub gọi method thật ({@code add} thật sự thêm phần tử).</li>
 *   <li>{@code when(spy.get(0))} trên list rỗng ném {@code IndexOutOfBoundsException} NGAY trong câu stub, vì Java phải
 *       gọi {@code spy.get(0)} (thật) trước để lấy giá trị truyền vào {@code when}. {@code doReturn().when(spy)} thì không.</li>
 * </ul>
 *
 * <p><b>Thử chọc ngoáy:</b> trong {@code mock_traVeGiaTriMacDinh}, in {@code repo.toString()} và
 * {@code repo.getClass()}: thấy class sinh ra bởi Mockito (inline mock maker), và toString được Mockito cài sẵn.
 */
class MockVsSpyTest {

    @Test
    void mock_traVeGiaTriMacDinh() {
        TradeOrderRepository repo = mock(TradeOrderRepository.class);

        assertThat(repo.findById(1L)).isEmpty();      // Optional → Optional.empty()
        assertThat(repo.count()).isZero();            // long → 0
        assertThat(repo.findAll()).isEmpty();         // List → list rỗng
        assertThat(repo.pendingBuyValue("A1")).isNull();   // object khác → null
    }

    @Test
    void spy_goiMethodThat() {
        List<String> symbols = spy(new ArrayList<String>());
        symbols.add("VNM");                           // method thật chạy

        assertThat(symbols).containsExactly("VNM");
        verify(symbols).add("VNM");                   // nhưng vẫn ghi lại tương tác như mock
    }

    @Test
    void spy_whenThenReturn_goiMethodThatNenNemLoi() {
        List<String> symbols = spy(new ArrayList<String>());

        assertThatThrownBy(() -> when(symbols.get(0)).thenReturn("VNM"))
                .isInstanceOf(IndexOutOfBoundsException.class);
    }

    @Test
    void spy_doReturn_khongGoiMethodThat() {
        List<String> symbols = spy(new ArrayList<String>());
        doReturn("VNM").when(symbols).get(0);

        assertThat(symbols.get(0)).isEqualTo("VNM");
        assertThat(symbols).isEmpty();                // list thật vẫn rỗng; chỉ get(0) bị thay
    }
}
