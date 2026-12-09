package com.tutorial.testing.mockito;

import com.tutorial.testing.order.OrderService;
import com.tutorial.testing.order.TradeOrderRepository;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoSession;
import org.mockito.exceptions.misusing.PotentialStubbingProblem;
import org.mockito.exceptions.misusing.UnnecessaryStubbingException;
import org.mockito.quality.Strictness;

import java.time.Clock;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mockitoSession;
import static org.mockito.Mockito.when;

/**
 * Strict stubs: Mockito báo lỗi khi có stub THỪA, hoặc stub lệch tham số so với lời gọi thật.
 *
 * <p>Xem {@code 10-testing/01-testing-junit-mockito-spring.md}, Phần 4 (mục 4.5).
 *
 * <p>{@code MockitoExtension} bật strict stubs mặc định và báo lỗi khi test kết thúc, nên không thể viết một test
 * "xanh" để minh họa bằng extension. Ở đây dùng {@link MockitoSession} (chính là cơ chế bên dưới extension) để bắt
 * được các exception đó và assert.
 *
 * <p><b>Cách chạy:</b> {@code mvn -q -f 10-testing/examples/pom.xml test -Dtest=StrictStubsTest}
 *
 * <p><b>Kết quả mong đợi:</b> ba test xanh: stub không dùng tới → {@code UnnecessaryStubbingException} lúc kết thúc;
 * stub {@code findById(1L)} nhưng code nghiệp vụ gọi {@code findById(2L)} → {@code PotentialStubbingProblem} NGAY lúc
 * gọi; {@code lenient()} tắt kiểm tra cho riêng stub đó.
 *
 * <p>Chi tiết thú vị (phát hiện khi viết demo này): Mockito chỉ báo {@code PotentialStubbingProblem} khi lời gọi lệch
 * tham số đến từ một FILE NGUỒN KHÁC với chỗ stub, tức là từ code đang được test. Nếu gọi
 * {@code repository.findById(2L)} ngay trong file test, Mockito coi đó là code test và bỏ qua. Vì vậy test thứ hai gọi
 * qua {@code OrderService.findById}.
 *
 * <p><b>Thử chọc ngoáy:</b> mở {@code OrderServiceTest} (dùng {@code MockitoExtension}), thêm vào test happy path
 * một dòng {@code when(repository.count()).thenReturn(5L);} không dùng tới, chạy lại và đọc thông báo
 * "Unnecessary stubbings detected" kèm số dòng.
 */
class StrictStubsTest {

    @Mock TradeOrderRepository repository;

    @Test
    void stubThua_baoLoiKhiKetThuc() {
        MockitoSession session = mockitoSession().initMocks(this).strictness(Strictness.STRICT_STUBS).startMocking();

        when(repository.count()).thenReturn(5L);   // không ai gọi count()

        assertThatThrownBy(session::finishMocking).isInstanceOf(UnnecessaryStubbingException.class);
    }

    @Test
    void stubLechThamSo_baoLoiNgayLucGoi() {
        MockitoSession session = mockitoSession().initMocks(this).strictness(Strictness.STRICT_STUBS).startMocking();
        try {
            when(repository.findById(1L)).thenReturn(Optional.empty());
            OrderService service = new OrderService(repository, null, null, Clock.systemUTC());

            // Code nghiệp vụ gọi với tham số khác: thay vì lặng lẽ trả Optional.empty() rồi test fail ở chỗ khó hiểu,
            // Mockito báo ngay chỗ lệch, in ra cả dòng stub lẫn dòng gọi.
            assertThatThrownBy(() -> service.findById(2L)).isInstanceOf(PotentialStubbingProblem.class);
        } finally {
            // Truyền vào một lỗi = "test đã có lỗi rồi", Mockito bỏ qua kiểm tra stub thừa (stub findById(1L) chưa dùng).
            session.finishMocking(new RuntimeException("đã kiểm chứng xong"));
        }
    }

    @Test
    void lenient_tatKiemTraChoMotStub() {
        MockitoSession session = mockitoSession().initMocks(this).strictness(Strictness.STRICT_STUBS).startMocking();

        lenient().when(repository.count()).thenReturn(5L);   // stub dùng chung, không phải test nào cũng cần

        session.finishMocking();                             // không lỗi
    }
}
