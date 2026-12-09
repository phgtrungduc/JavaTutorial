package com.tutorial.advanced.idempotency;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

/**
 * IDEMPOTENCY KEY KIỂU STRIPE: bốn nhánh xử lý + bẫy check-then-act.
 *
 * <p>Xem {@code 15-advanced-microservice-patterns/01-idempotency-va-retry-an-toan.md}:
 * Phần 2 (mục 2.3 "Bốn tình huống server phải xử lý"), Phần 3 (3.1 "SET NX rồi không nhả",
 * 3.2 "trả duplicate thay vì kết quả cũ", 3.5 "check-then-act không nguyên tử").
 *
 * <p>Bối cảnh: app đặt lệnh mua chứng khoán gửi kèm {@code Idempotency-Key}. Store ở đây là
 * {@link ConcurrentHashMap} đóng vai Redis/bảng DB; {@code putIfAbsent} tương đương
 * {@code SET key NX} hoặc {@code INSERT ... ON CONFLICT DO NOTHING}: nguyên tử ở phía storage.
 *
 * <p><b>Cách chạy:</b> {@code mvn -q -f 15-advanced-microservice-patterns/examples/pom.xml compile exec:java
 * -Dexec.mainClass=com.tutorial.advanced.idempotency.IdempotencyKeyStoreDemo} hoặc
 * {@code java .../IdempotencyKeyStoreDemo.java}.
 *
 * <p><b>Kết quả mong đợi:</b>
 * <ul>
 *   <li>Nhánh 1 (key mới) tạo lệnh ORD-1; nhánh 3 (gửi lại cùng key, cùng payload) trả lại ĐÚNG ORD-1
 *       chứ không phải lỗi "duplicate", và sàn chỉ nhận 1 lệnh.</li>
 *   <li>Nhánh 4 (cùng key, payload khác) trả 422. Nhánh 2 (đang PROCESSING) trả 409.</li>
 *   <li>Lỗi hạ tầng TRƯỚC khi có side effect thì key bị xóa, client retry cùng key được (sửa sai lầm 3.1).</li>
 *   <li>Check-then-act: hai request cùng key qua được bước kiểm tra cùng lúc ⇒ đặt 2 lệnh.
 *       putIfAbsent ⇒ chỉ 1 lệnh. Demo dùng {@link CyclicBarrier} để race xảy ra 100%.</li>
 * </ul>
 *
 * <p><b>Thử chọc ngoáy:</b>
 * <ol>
 *   <li>Trong {@code handle}, bỏ dòng {@code store.remove(key, claim)} ở nhánh lỗi: lần retry sau lỗi 503
 *       sẽ nhận 409 mãi mãi, đúng sai lầm 3.1 (giống CoreGW giữ key 24h dù core lỗi).</li>
 *   <li>Bỏ kiểm tra fingerprint: client dùng lại key cho lệnh BÁN sẽ nhận nhầm kết quả của lệnh MUA.</li>
 *   <li>Trong {@code naiveHandle}, bọc thân hàm bằng {@code synchronized}: race biến mất trong 1 JVM,
 *       nhưng hỏi lại bản thân: có 4 instance CoreGW thì sao? (đáp án: vẫn trùng, xem 3.5).</li>
 * </ol>
 */
public class IdempotencyKeyStoreDemo {

    enum Status { PROCESSING, COMPLETED }

    record IdemRecord(Status status, String fingerprint, String response) {}

    record Response(int httpStatus, String body) {}

    /** Lỗi hạ tầng xảy ra trước khi có side effect (vd core trả 503 ngay): an toàn để retry. */
    static class RetryableBeforeSideEffect extends RuntimeException {
        RetryableBeforeSideEffect(String m) { super(m); }
    }

    static class IdempotentOrderApi {
        final Map<String, IdemRecord> store = new ConcurrentHashMap<>();
        final AtomicInteger ordersSentToExchange = new AtomicInteger();

        Response handle(String key, String payload, Supplier<String> placeOrder) {
            String fp = Integer.toHexString(payload.hashCode());   // thực tế: SHA-256 của body đã chuẩn hóa
            IdemRecord claim = new IdemRecord(Status.PROCESSING, fp, null);
            IdemRecord existing = store.putIfAbsent(key, claim);    // "SET key NX": kiểm tra + giữ chỗ NGUYÊN TỬ
            if (existing != null) {
                if (!existing.fingerprint().equals(fp)) return new Response(422, "Key đã dùng cho request khác");
                if (existing.status() == Status.PROCESSING) return new Response(409, "Đang xử lý, Retry-After: 1");
                return new Response(200, existing.response() + " (Idempotent-Replayed: true)");
            }
            try {
                String orderId = placeOrder.get();                  // nhánh 1: thực thi nghiệp vụ đúng một lần
                store.put(key, new IdemRecord(Status.COMPLETED, fp, orderId));
                return new Response(200, orderId);
            } catch (RetryableBeforeSideEffect e) {
                store.remove(key, claim);                           // chưa có side effect ⇒ nhả key cho client retry
                return new Response(503, e.getMessage());
            }
        }

        /** Phiên bản SAI: kiểm tra rồi mới ghi, hai bước tách rời. Hook dùng để ép race xảy ra. */
        Response naiveHandle(String key, Supplier<String> placeOrder, Runnable afterCheck) {
            if (!store.containsKey(key)) {                          // (1) kiểm tra
                afterCheck.run();                                   // cửa sổ race: request kia cũng đang ở đây
                store.put(key, new IdemRecord(Status.PROCESSING, "", null)); // (2) ghi
                return new Response(200, placeOrder.get());
            }
            return new Response(409, "duplicate");
        }

        Supplier<String> exchange() {
            return () -> "ORD-" + ordersSentToExchange.incrementAndGet();
        }
    }

    /** Chạy hai request cùng key đồng thời; trả số lệnh thực sự gửi lên sàn. */
    static int raceTwoRequests(boolean atomic) throws InterruptedException {
        IdempotentOrderApi api = new IdempotentOrderApi();
        CyclicBarrier bothChecked = new CyclicBarrier(2);
        Runnable task = () -> {
            if (atomic) {
                api.handle("K-RACE", "BUY VNM 100", api.exchange());
            } else {
                api.naiveHandle("K-RACE", api.exchange(), () -> await(bothChecked));
            }
        };
        Thread t1 = new Thread(task), t2 = new Thread(task);
        t1.start(); t2.start(); t1.join(); t2.join();
        return api.ordersSentToExchange.get();
    }

    private static void await(CyclicBarrier b) {
        try { b.await(); } catch (Exception e) { throw new IllegalStateException(e); }
    }

    public static void main(String[] args) throws Exception {
        IdempotentOrderApi api = new IdempotentOrderApi();
        System.out.println("Nhánh 1 (key mới)            : " + api.handle("K1", "BUY VNM 100@60000", api.exchange()));
        System.out.println("Nhánh 3 (retry cùng payload)  : " + api.handle("K1", "BUY VNM 100@60000", api.exchange()));
        System.out.println("Nhánh 4 (cùng key, khác body) : " + api.handle("K1", "SELL VNM 100@60000", api.exchange()));
        api.store.put("K2", new IdemRecord(Status.PROCESSING, Integer.toHexString("BUY FPT 10".hashCode()), null));
        System.out.println("Nhánh 2 (đang PROCESSING)     : " + api.handle("K2", "BUY FPT 10", api.exchange()));
        System.out.println("[KẾT QUẢ] Sàn nhận " + api.ordersSentToExchange.get() + " lệnh (mong đợi 1)");

        Response fail = api.handle("K3", "BUY HPG 500", () -> { throw new RetryableBeforeSideEffect("core 503"); });
        Response retry = api.handle("K3", "BUY HPG 500", api.exchange());
        System.out.println("[KẾT QUẢ] Lỗi 503 trước side effect: " + fail + " -> retry cùng key: " + retry);

        System.out.println("[KẾT QUẢ] check-then-act : " + raceTwoRequests(false) + " lệnh gửi sàn -> ĐẶT TRÙNG");
        System.out.println("[KẾT QUẢ] putIfAbsent (NX): " + raceTwoRequests(true) + " lệnh gửi sàn -> đúng");
    }
}
