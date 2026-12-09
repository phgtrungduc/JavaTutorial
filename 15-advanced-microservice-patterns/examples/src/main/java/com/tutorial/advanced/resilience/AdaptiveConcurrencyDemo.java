package com.tutorial.advanced.resilience;

import java.util.ArrayList;
import java.util.List;

/**
 * ADAPTIVE CONCURRENCY LIMIT bằng AIMD: tự tìm giới hạn đồng thời khi năng lực thật của downstream thay đổi.
 *
 * <p>Xem {@code 15-advanced-microservice-patterns/06-resilience-va-chiu-tai.md}, Phần 5, mục 5.5 "Giải pháp 3:
 * adaptive concurrency limit" (AIMD: tăng cộng khi thành công, giảm nhân khi lỗi/timeout — cùng ý tưởng điều khiển
 * tắc nghẽn của TCP; Netflix concurrency-limits có thêm Vegas/Gradient2 dựa trên latency).
 *
 * <p>Mô phỏng theo "vòng" (tất định): mỗi vòng CoreGW gửi {@code limit} request đồng thời sang ORS. ORS chịu được
 * {@code capacity} request đồng thời; vượt quá thì có request timeout. Năng lực thật KHÔNG được báo cho client:
 * vòng 0–59 là 40, từ vòng 60 DB chậm nên tụt còn 15, từ vòng 120 hồi về 30.
 *
 * <p><b>Cách chạy:</b> {@code mvn -q -f 15-advanced-microservice-patterns/examples/pom.xml compile exec:java
 * -Dexec.mainClass=com.tutorial.advanced.resilience.AdaptiveConcurrencyDemo} hoặc {@code java .../AdaptiveConcurrencyDemo.java}
 *
 * <p><b>Kết quả mong đợi:</b> limit tăng dần từ 10 lên quanh 40 rồi dao động hình răng cưa (chạm 41 → lỗi → giảm còn 20
 * → tăng lại). Khi năng lực tụt còn 15, chỉ sau 1–2 vòng limit đã xuống dưới 15. Khi hồi về 30, limit tự leo lên lại.
 * Một con số tĩnh (vd 40) sẽ làm ORS quá tải suốt giai đoạn DB chậm; con số tĩnh 15 lại lãng phí lúc bình thường.
 *
 * <p><b>Thử chọc ngoáy:</b>
 * <ol>
 *   <li>Đổi hệ số giảm 0.5 thành 0.9: phản ứng chậm hơn rất nhiều khi năng lực tụt (nhiều vòng quá tải liên tiếp).</li>
 *   <li>Đổi bước tăng 1 thành 5: tìm năng lực nhanh hơn nhưng răng cưa vượt ngưỡng mạnh hơn, nhiều request lỗi hơn.</li>
 * </ol>
 */
public class AdaptiveConcurrencyDemo {

    static int capacityAt(int round) {
        if (round < 60) return 40;
        if (round < 120) return 15;
        return 30;
    }

    static final class AimdLimit {
        double limit = 10;
        static final double INCREASE = 1, DECREASE_FACTOR = 0.5, MIN = 1, MAX = 200;
        void onRound(boolean hadTimeout) {
            limit = hadTimeout ? Math.max(MIN, Math.floor(limit * DECREASE_FACTOR)) : Math.min(MAX, limit + INCREASE);
        }
        int get() { return (int) limit; }
    }

    /** Trả limit sau mỗi vòng. */
    static List<Integer> run(int rounds) {
        AimdLimit aimd = new AimdLimit();
        List<Integer> trace = new ArrayList<>();
        for (int r = 0; r < rounds; r++) {
            int inflight = aimd.get();
            boolean overloaded = inflight > capacityAt(r);   // vượt năng lực ⇒ có request timeout trong vòng này
            aimd.onRound(overloaded);
            trace.add(aimd.get());
        }
        return trace;
    }

    public static void main(String[] args) {
        List<Integer> trace = run(180);
        for (int r = 0; r < trace.size(); r += 6) {
            System.out.printf("vòng %3d | năng lực thật %2d | limit %2d %s%n", r, capacityAt(r), trace.get(r),
                    "#".repeat(trace.get(r)));
        }
        System.out.println("[KẾT QUẢ] limit tự bám theo năng lực thật (40 -> 15 -> 30) mà client không cần biết con số đó");
    }
}
