package com.tutorial.jvm.jit;

/**
 * <h2>JIT warm-up: lần chạy đầu chậm, sau đó nhanh dần khi C1 rồi C2 biên dịch</h2>
 *
 * <p>Xem {@code 02-jvm/02-classloading-jit-tuning.md}, Phần 3 (3.1 interpreter và JIT, 3.3 C1 và C2, 3.4 tiered
 * compilation, 3.5 OSR, 3.8 warm-up và hệ quả thực tế) và Phần 4.1 (inlining).
 *
 * <p>Bytecode ban đầu chạy bằng interpreter. Method nào được gọi nhiều ("nóng") sẽ được C1 biên dịch nhanh (tier 3,
 * kèm thu thập profile), rồi C2 biên dịch tối ưu mạnh dựa trên profile (tier 4: inlining, loop unrolling, escape
 * analysis...). Ta đo thời gian tính VWAP (giá bình quân gia quyền theo khối lượng) cho cùng một mảng dữ liệu qua
 * nhiều vòng: vòng đầu chậm, các vòng sau nhanh hơn nhiều lần. Hệ quả thực tế: service Java vừa khởi động (hoặc vừa
 * deploy) có latency cao trong vài chục giây đầu — lý do cần warm-up trước khi nhận traffic, và lý do benchmark phải
 * dùng JMH thay vì {@code System.nanoTime()} một lần.
 *
 * <p><b>Cách chạy</b> (cần flag JVM nên dùng {@code java} trực tiếp):
 * <pre>
 * mvn -q -f 02-jvm/examples/pom.xml compile
 * java -cp 02-jvm/examples/target/classes com.tutorial.jvm.jit.JitWarmupDemo                          (mặc định: tiered C1 + C2)
 * java -Xint -cp 02-jvm/examples/target/classes com.tutorial.jvm.jit.JitWarmupDemo                    (chỉ interpreter)
 * java -XX:TieredStopAtLevel=1 -cp 02-jvm/examples/target/classes com.tutorial.jvm.jit.JitWarmupDemo  (chỉ C1)
 * java -XX:+PrintCompilation -cp 02-jvm/examples/target/classes com.tutorial.jvm.jit.JitWarmupDemo     (xem method nào được biên dịch)
 * </pre>
 * Cũng chạy được qua {@code exec:java -Dexec.mainClass=com.tutorial.jvm.jit.JitWarmupDemo} (không có flag).
 *
 * <p><b>Kết quả mong đợi</b> (số tuyệt đối tùy máy):
 * <ul>
 *   <li>Mặc định: vòng 1 chậm nhất, vài vòng sau giảm mạnh rồi tiếp tục giảm nhẹ khi C2 thay C1 — vòng cuối nhanh
 *       hơn vòng 1 cỡ vài chục lần (máy tác giả: 5.060 µs → 76 µs).</li>
 *   <li>{@code -Xint}: mọi vòng đều chậm như nhau (không có JIT), chậm hơn bản JIT hàng chục lần.</li>
 *   <li>{@code -XX:TieredStopAtLevel=1}: nhanh lên sớm nhưng dừng ở mức chậm hơn C2.</li>
 *   <li>{@code -XX:+PrintCompilation}: thấy dòng {@code JitWarmupDemo::vwap} với cột tier 3 rồi 4, ký hiệu {@code %}
 *       là OSR (biên dịch vòng lặp đang chạy dở).</li>
 * </ul>
 *
 * <p><b>Thử chọc ngoáy:</b>
 * <ol>
 *   <li>Chạy với {@code -XX:+UnlockDiagnosticVMOptions -XX:+PrintInlining}: xem {@code price()}/{@code qty()} được inline.</li>
 *   <li>Đổi {@code ROUNDS} thành 3: kết quả "trung bình" sẽ bị vòng đầu kéo lệch — đo không warm-up là đo sai.</li>
 *   <li>Thêm {@code -XX:CICompilerCount=2 -XX:ReservedCodeCacheSize=4m}: code cache nhỏ, khi đầy JIT ngừng biên dịch
 *       (log "CodeCache is full") và ứng dụng chậm hẳn — một sự cố production có thật.</li>
 * </ol>
 */
public class JitWarmupDemo {

    static final int TRADES = 100_000;
    static final int ROUNDS = 200;

    record Trade(long price, long qty) {}

    static double vwap(Trade[] trades) {
        long notional = 0, volume = 0;
        for (Trade t : trades) {
            notional += t.price() * t.qty();
            volume += t.qty();
        }
        return (double) notional / volume;
    }

    public static void main(String[] args) {
        java.util.Random rnd = new java.util.Random(42);
        Trade[] trades = new Trade[TRADES];
        for (int i = 0; i < TRADES; i++) {
            trades[i] = new Trade(69_000 + rnd.nextInt(2_000), 100 * (1 + rnd.nextInt(50)));
        }

        double result = 0;
        long first = 0, last = 0;
        for (int round = 1; round <= ROUNDS; round++) {
            long t0 = System.nanoTime();
            result = vwap(trades);
            long us = (System.nanoTime() - t0) / 1_000;
            if (round == 1) first = us;
            last = us;
            if (round <= 5 || round % 25 == 0) { // in vài vòng đầu và lấy mẫu các vòng sau
                System.out.printf("vòng %3d: %,8d µs%n", round, us);
            }
        }
        System.out.printf("[KẾT QUẢ] VWAP = %.2f; vòng 1 = %,d µs, vòng cuối = %,d µs -> nhanh hơn %.1f lần nhờ JIT%n",
                result, first, last, (double) first / Math.max(last, 1));
    }
}
