package com.tutorial.concurrency.executor;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.RejectedExecutionHandler;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * THREADPOOLEXECUTOR: SUBMIT 7 TASK VÀO POOL core=2, max=4, queue=2 — TASK NÀO CHẠY NGAY, VÀO QUEUE, BỊ REJECT?
 *
 * <p><b>Minh họa điều gì</b>: đúng bảng ví dụ trong {@code 03-concurrency/03-executor-completablefuture.md},
 * Phần 2.2 (luồng xử lý khi submit) và 2.4 (RejectedExecutionHandler). Thứ tự phải thuộc lòng:
 * <b>đủ core trước → rồi xếp hàng → queue đầy mới tạo thread vượt core → chạm max thì reject</b>.
 * Mỗi task "chạy lâu" bằng cách chờ một latch, nên trạng thái pool đứng yên đủ lâu để quan sát.
 * Sau khi mở latch, demo in THỨ TỰ BẮT ĐẦU CHẠY: T5, T6 (đến sau) lại chạy trước T3, T4 (đến trước, nằm trong queue).
 *
 * <p><b>Cách chạy</b>:
 * {@code mvn -q -f 03-concurrency/examples/pom.xml compile exec:java -Dexec.mainClass=com.tutorial.concurrency.executor.ThreadPoolSubmitFlowDemo}
 * hoặc {@code java .../executor/ThreadPoolSubmitFlowDemo.java}. Có test tương ứng: {@code ThreadPoolSubmitFlowDemoTest}.
 *
 * <p><b>Kết quả mong đợi</b>:
 * <pre>
 *  T1  RUN (thread mới, core)     poolSize=1  queue=[]
 *  T2  RUN (thread mới, core)     poolSize=2  queue=[]
 *  T3  QUEUE                      poolSize=2  queue=[T3]
 *  T4  QUEUE                      poolSize=2  queue=[T3, T4]
 *  T5  RUN (thread mới, vượt core) poolSize=3 queue=[T3, T4]
 *  T6  RUN (thread mới, vượt core) poolSize=4 queue=[T3, T4]
 *  T7  REJECT                     poolSize=4  queue=[T3, T4]
 * </pre>
 *
 * <p><b>Thử chọc ngoáy</b>:
 * <ol>
 *   <li>Đổi queue thành {@code new LinkedBlockingQueue<>()} (không giới hạn): T3..T7 đều vào queue, poolSize không bao
 *       giờ vượt 2 — maximumPoolSize trở nên vô nghĩa, và trong production queue phình tới OOM (Phần 3.1).</li>
 *   <li>Đổi queue thành {@code new SynchronousQueue<>()}: T3, T4 tạo thread mới ngay, T5, T6, T7 bị reject
 *       (giống {@code newCachedThreadPool} nhưng có trần max).</li>
 *   <li>Đổi handler thành {@code new ThreadPoolExecutor.CallerRunsPolicy()}: T7 chạy trên chính thread "main",
 *       main bị chặn ~2 giây (task chờ latch có timeout) và không submit thêm được — đó chính là backpressure.</li>
 *   <li>Gọi {@code pool.prestartAllCoreThreads()} trước khi submit: T1, T2 không còn "tạo thread mới" nữa mà được
 *       thread core có sẵn nhận.</li>
 * </ol>
 */
public class ThreadPoolSubmitFlowDemo {

    /** Task có tên để kiểm tra nó có đang nằm trong queue không (dùng execute, không submit — submit bọc thành FutureTask). */
    record NamedTask(String name, CountDownLatch gate, List<String> startOrder) implements Runnable {
        public void run() {
            startOrder.add(name + "@" + Thread.currentThread().getName());
            try {
                gate.await(2, TimeUnit.SECONDS);   // "chạy lâu" cho tới khi main mở cổng
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        @Override public String toString() { return name; }
    }

    /** Kết quả của một lần submit, dùng cho cả main lẫn test. */
    public record Outcome(String task, String decision, int poolSize, List<String> queue) { }

    public static ThreadPoolExecutor newPool(RejectedExecutionHandler handler) {
        return new ThreadPoolExecutor(
                2, 4,                               // core = 2, max = 4
                30, TimeUnit.SECONDS,               // thread vượt core rảnh 30s thì bị thu hồi
                new ArrayBlockingQueue<>(2),        // queue có giới hạn = 2
                handler);
    }

    /** Submit {@code n} task vào pool, ghi lại quyết định cho từng task. Trả về outcome + thứ tự bắt đầu chạy. */
    public static List<Outcome> simulate(int n, List<String> startOrderOut) throws InterruptedException {
        ThreadPoolExecutor pool = newPool(new ThreadPoolExecutor.AbortPolicy()); // AbortPolicy là mặc định
        CountDownLatch gate = new CountDownLatch(1);
        List<String> startOrder = Collections.synchronizedList(new ArrayList<>());
        List<Outcome> outcomes = new ArrayList<>();
        try {
            for (int i = 1; i <= n; i++) {
                NamedTask task = new NamedTask("T" + i, gate, startOrder);
                int sizeBefore = pool.getPoolSize();
                String decision;
                try {
                    pool.execute(task);
                    if (pool.getQueue().contains(task)) decision = "QUEUE";
                    else decision = sizeBefore < pool.getCorePoolSize() ? "RUN (thread mới, core)" : "RUN (thread mới, vượt core)";
                } catch (RejectedExecutionException e) {
                    decision = "REJECT";
                }
                outcomes.add(new Outcome(task.name(), decision, pool.getPoolSize(),
                        pool.getQueue().stream().map(Object::toString).toList()));
            }
            // Chờ các task đã được giao thread thật sự bắt đầu chạy (thread mới start có thể chậm vài ms),
            // để thứ tự in ra phản ánh đúng logic của pool chứ không phải độ trễ khởi động thread.
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
            while (startOrder.size() < pool.getPoolSize() && System.nanoTime() < deadline) Thread.onSpinWait();
            gate.countDown();                       // mở cổng: các task đang chạy xong, worker lấy T3, T4 trong queue
        } finally {
            pool.shutdown();
            pool.awaitTermination(10, TimeUnit.SECONDS);
        }
        startOrderOut.addAll(startOrder);
        return outcomes;
    }

    public static void main(String[] args) throws InterruptedException {
        System.out.println("Pool: core=2, max=4, queue=ArrayBlockingQueue(2), handler=AbortPolicy\n");
        List<String> startOrder = new ArrayList<>();
        for (Outcome o : simulate(7, startOrder)) {
            System.out.printf("[KẾT QUẢ] %-3s %-28s poolSize=%d  queue=%s%n", o.task(), o.decision(), o.poolSize(), o.queue());
        }
        System.out.println("\nThứ tự BẮT ĐẦU chạy (task@thread): " + startOrder);
        System.out.println("-> T5, T6 đến sau nhưng chạy trước T3, T4; T7 bị reject dù T3, T4 vẫn đang chờ.");
    }
}
