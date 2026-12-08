# 3.3. Executor framework, ThreadPoolExecutor và CompletableFuture

> Mức độ ưu tiên: ⭐⭐⭐ (rất hay hỏi) — Thời gian ôn đề xuất: 5–6 giờ

## Mục lục

- [Checklist kiến thức cần nắm](#checklist-kiến-thức-cần-nắm)
- [Phần 1: Executor framework tổng quan](#phần-1-executor-framework-tổng-quan)
- [Phần 2: ThreadPoolExecutor — tham số và luồng xử lý khi submit](#phần-2-threadpoolexecutor--tham-số-và-luồng-xử-lý-khi-submit)
- [Phần 3: Vì sao không dùng Executors.newXxx trong production](#phần-3-vì-sao-không-dùng-executorsnewxxx-trong-production)
- [Phần 4: Sizing thread pool](#phần-4-sizing-thread-pool)
- [Phần 5: Shutdown, exception, giám sát](#phần-5-shutdown-exception-giám-sát)
- [Phần 6: ScheduledExecutorService](#phần-6-scheduledexecutorservice)
- [Phần 7: Future](#phần-7-future)
- [Phần 8: CompletableFuture chuyên sâu](#phần-8-completablefuture-chuyên-sâu)
- [Phần 9: ForkJoinPool và work stealing](#phần-9-forkjoinpool-và-work-stealing)
- [Phần 10: @Async trong Spring và các pitfall](#phần-10-async-trong-spring-và-các-pitfall)
- [Góc nhìn từ .NET](#góc-nhìn-từ-net)
- [Câu hỏi phỏng vấn thường gặp](#câu-hỏi-phỏng-vấn-thường-gặp)
- [Bẫy thường gặp & câu hỏi follow-up](#bẫy-thường-gặp--câu-hỏi-follow-up)
- [Bài tập thực hành](#bài-tập-thực-hành)
- [Tài liệu tham khảo](#tài-liệu-tham-khảo)

## Checklist kiến thức cần nắm

- [ ] Mô tả được phân cấp `Executor` → `ExecutorService` → `ScheduledExecutorService` và khác biệt giữa `execute` với `submit`.
- [ ] Kể được 7 tham số của constructor `ThreadPoolExecutor` và ý nghĩa từng tham số.
- [ ] Thuộc thứ tự xử lý khi submit: core → queue → max → reject, và giải thích được vì sao "xếp hàng trước, tăng thread sau" gây bất ngờ.
- [ ] Kể được 4 `RejectedExecutionHandler` có sẵn và giải thích vì sao `CallerRunsPolicy` tạo ra backpressure.
- [ ] Phân biệt được các loại queue `LinkedBlockingQueue`, `ArrayBlockingQueue`, `SynchronousQueue`, `PriorityBlockingQueue` và ảnh hưởng của chúng lên pool.
- [ ] Giải thích được vì sao `newFixedThreadPool`/`newSingleThreadExecutor`/`newCachedThreadPool` nguy hiểm trong production.
- [ ] Áp dụng được công thức sizing cho CPU-bound và IO-bound (JCIP), và nói được giới hạn thực tế của công thức.
- [ ] Phân biệt `shutdown`, `shutdownNow`, `awaitTermination`, `close()` (Java 19).
- [ ] Giải thích được exception trong `execute` và trong `submit` đi đâu.
- [ ] Phân biệt `scheduleAtFixedRate` với `scheduleWithFixedDelay`, và biết exception làm task định kỳ dừng im lặng.
- [ ] Kể được các hạn chế của `Future`.
- [ ] Dùng thành thạo `CompletableFuture`: `thenApply/thenAccept/thenRun/thenCompose/thenCombine/allOf/anyOf`.
- [ ] Xử lý lỗi đúng với `exceptionally/handle/whenComplete`, biết unwrap `CompletionException`, phân biệt `get` và `join`.
- [ ] Biết các biến thể `*Async`, executor mặc định `ForkJoinPool.commonPool()`, và trường hợp parallelism < 2.
- [ ] Dùng được timeout (`orTimeout`, `completeOnTimeout` — Java 9) và biết `cancel` không interrupt task.
- [ ] Giải thích được ForkJoinPool, `RecursiveTask`, work stealing, và việc parallel stream dùng common pool.
- [ ] Nắm các pitfall của `@Async` trong Spring: proxy, self-invocation, executor mặc định của Boot, mất context, exception với method `void`.
- [ ] So sánh được `CompletableFuture` với `Task`/`async-await` của .NET.

---

## Phần 1: Executor framework tổng quan

### 1.1. Bài toán: tạo thread cho mỗi việc

Hệ thống nhận lệnh đặt hàng. Mỗi lệnh cần gửi email xác nhận, mất khoảng 200 ms. Không muốn bắt người dùng chờ, bạn viết:

```java
public void placeOrder(Order order) {
    orderRepository.save(order);
    new Thread(() -> emailService.sendConfirmation(order)).start(); // mỗi lệnh một thread mới
}
```

Lúc ít người dùng thì ổn. Nhưng vào giờ cao điểm có 5000 lệnh mỗi giây:
1. **Tạo thread tốn kém**: mỗi platform thread cần một thread hệ điều hành và một vùng stack riêng (thường khoảng 1 MB). Tạo rồi hủy liên tục ngốn CPU.
2. **Không giới hạn số thread**: nếu server email chậm đi (mỗi lần gửi mất 5 giây thay vì 200 ms), số thread đang sống tăng lên hàng chục nghìn. Hệ thống hết bộ nhớ native và chết với `OutOfMemoryError: unable to create native thread`.
3. **Không quản lý được**: không biết bao nhiêu việc đang chờ, không tắt gọn được, exception trong thread biến mất.

Giải pháp là **thread pool**: tạo sẵn một số thread cố định, tái sử dụng chúng cho nhiều việc; việc đến mà chưa có thread rảnh thì xếp hàng.

> 💡 **Hình dung đời thường**: thread pool giống **quầy giao dịch ngân hàng có N nhân viên**. Khách (task) đến lấy số và ngồi chờ ở hàng ghế (queue). Nhân viên (worker thread) làm xong khách này thì gọi số tiếp theo. Ngân hàng không tuyển một nhân viên mới cho mỗi khách đến, rồi sa thải họ khi khách về. Khi hàng ghế đầy và mọi quầy đều bận, bảo vệ phải quyết định làm gì với khách mới (reject policy).

### 1.2. Phân cấp interface

Java gói thread pool vào **Executor framework** (gói `java.util.concurrent`, Java 5). Ý tưởng cốt lõi: tách **việc gửi task** (submit) khỏi **cách task được thực thi** (thread nào, bao nhiêu thread, hàng đợi ra sao, quá tải thì làm gì). Về bản chất đây là mô hình producer–consumer: code gọi `submit` là producer, các worker thread là consumer, ở giữa là một `BlockingQueue`.

```
Executor                         void execute(Runnable)
  └── ExecutorService            submit(), invokeAll(), invokeAny(), shutdown(), close() (Java 19)
        ├── AbstractExecutorService
        │     ├── ThreadPoolExecutor
        │     │     └── ScheduledThreadPoolExecutor
        │     └── ForkJoinPool
        └── ScheduledExecutorService   schedule(), scheduleAtFixedRate(), scheduleWithFixedDelay()
```

Đọc sơ đồ:
- **`Executor`** là interface tối giản, chỉ có một method `execute(Runnable)`: "hãy chạy việc này giúp tôi, bằng cách nào tùy anh".
- **`ExecutorService`** mở rộng thêm: gửi task có kết quả (`submit`), gửi hàng loạt (`invokeAll`, `invokeAny`), và quản lý vòng đời (`shutdown`, `close`).
- **`ScheduledExecutorService`** thêm khả năng hẹn giờ và chạy định kỳ.
- **`ThreadPoolExecutor`** là lớp cài đặt thread pool "chuẩn" mà bạn sẽ cấu hình nhiều nhất. **`ForkJoinPool`** là một cài đặt khác chuyên cho bài toán chia để trị (Phần 9).

### 1.3. Các cách gửi task

1. **`execute(Runnable)`**: không trả về gì. Nếu task ném exception, exception được ném ra trong worker thread và đi tới `UncaughtExceptionHandler` (mặc định in stack trace); worker đó chết và pool tạo thread mới thay thế.
2. **`submit(Runnable/Callable)`**: trả về `Future`. Exception được **giữ trong `Future`**, chỉ lộ ra khi bạn gọi `get()` (bọc trong `ExecutionException`). Không ai gọi `get()` thì lỗi **biến mất hoàn toàn** (xem file 3.1, Phần 1.5).
3. **`invokeAll(tasks)`**: gửi một danh sách `Callable`, chờ **tất cả** xong, trả về danh sách `Future`.
4. **`invokeAny(tasks)`**: gửi một danh sách, trả về kết quả của task **đầu tiên thành công**, hủy các task còn lại.

| Method | Trả về | Exception trong task |
|---|---|---|
| `execute(Runnable)` | `void` | Ném ra trong worker thread, tới `UncaughtExceptionHandler` (mặc định in stack trace); worker bị thay bằng thread mới |
| `submit(Runnable/Callable)` | `Future<?>` / `Future<T>` | Được **giữ trong Future**, chỉ thấy khi `get()` (bọc trong `ExecutionException`). Không gọi `get()` thì mất dấu hoàn toàn |
| `invokeAll(Collection<Callable>)` | `List<Future<T>>` | Chờ tất cả xong; lỗi của từng task nằm trong Future tương ứng |
| `invokeAny(Collection<Callable>)` | `T` | Trả kết quả của task đầu tiên thành công, hủy phần còn lại |

**Khi phỏng vấn, trả lời gọn như sau:** *"Executor framework tách việc gửi task khỏi cách thực thi; bên trong là mô hình producer–consumer với một `BlockingQueue` ở giữa. Dùng pool để tái sử dụng thread, giới hạn số thread và có chỗ quản lý vòng đời. `execute` không trả gì và exception đi tới `UncaughtExceptionHandler`; `submit` trả `Future` và exception bị giữ trong đó, không `get()` thì lỗi mất im lặng, đây là nguyên nhân hay gặp của task chết không dấu vết."*

---

## Phần 2: ThreadPoolExecutor — tham số và luồng xử lý khi submit

### 2.1. Constructor đầy đủ

```java
public ThreadPoolExecutor(int corePoolSize,
                          int maximumPoolSize,
                          long keepAliveTime,
                          TimeUnit unit,
                          BlockingQueue<Runnable> workQueue,
                          ThreadFactory threadFactory,
                          RejectedExecutionHandler handler)
```

Giải thích từng tham số qua hình ảnh quầy ngân hàng:

1. **`corePoolSize`**: số nhân viên **biên chế** (thread thường trực). Thread core không bị hủy khi rảnh, trừ khi bạn bật `allowCoreThreadTimeOut(true)`. Lưu ý: thread core được tạo **lười**, tức là chỉ khi có task đến mới tạo (muốn tạo sẵn thì gọi `prestartAllCoreThreads()`).
2. **`maximumPoolSize`**: số nhân viên **tối đa**, tính cả nhân viên thời vụ. Thread vượt quá core (thread "thời vụ") **chỉ được tạo khi hàng đợi đã đầy**. Đây là điểm phản trực giác nhất, xem 2.2.
3. **`keepAliveTime` + `unit`**: nhân viên thời vụ ngồi không quá khoảng thời gian này thì bị cho nghỉ (thread vượt core rảnh quá lâu thì bị hủy).
4. **`workQueue`**: **hàng ghế chờ**, nơi chứa task chưa có thread nhận.
5. **`threadFactory`**: "phòng nhân sự", tạo thread mới: đặt tên, daemon hay không, priority, `UncaughtExceptionHandler`.
6. **`handler`** (`RejectedExecutionHandler`): **chính sách khi quá tải**, được gọi khi không nhận thêm được task (hàng đợi đầy và đã đạt max thread, hoặc executor đã shutdown).

| Tham số | Ý nghĩa |
|---|---|
| `corePoolSize` | Số thread thường trực. Không bị hủy khi rảnh (trừ khi `allowCoreThreadTimeOut(true)`). Được tạo **lười** khi task đến (có thể `prestartAllCoreThreads()`) |
| `maximumPoolSize` | Số thread tối đa. Thread vượt core chỉ được tạo **khi queue đã đầy** |
| `keepAliveTime` + `unit` | Thread vượt core rảnh quá thời gian này thì bị hủy |
| `workQueue` | Hàng đợi chứa task đang chờ |
| `threadFactory` | Tạo thread: đặt tên, daemon, priority, `UncaughtExceptionHandler` |
| `handler` | Xử lý khi không nhận thêm được task (queue đầy và đã đạt max, hoặc executor đã shutdown) |

### 2.2. Luồng xử lý khi submit (phải thuộc lòng)

Khi bạn gọi `submit(task)`, `ThreadPoolExecutor` đi qua **bốn bước** theo đúng thứ tự:

1. **Số thread hiện có < `corePoolSize`?** Nếu đúng, **tạo thread mới** để chạy task này, **kể cả khi đang có thread core khác rảnh**. (Pool ưu tiên "đủ biên chế" trước.)
2. Nếu đã đủ core: **thử đưa task vào `workQueue`** (`offer`). Thành công thì task nằm chờ ở đó, một thread rảnh sẽ lấy ra chạy.
3. Nếu queue **đầy** (offer thất bại): **số thread < `maximumPoolSize`?** Nếu đúng, tạo thread mới (thread vượt core) để chạy **chính task này**.
4. Nếu đã đạt max: gọi **`RejectedExecutionHandler`** để xử lý task bị từ chối.

```
           submit(task)
                │
                ▼
   ┌─ số thread < corePoolSize? ──Yes──▶ tạo thread MỚI chạy task
   │            │ No                      (kể cả khi đang có thread core rảnh!)
   │            ▼
   │   workQueue.offer(task) thành công? ──Yes──▶ task nằm chờ trong queue
   │            │ No (queue đầy)
   │            ▼
   │   số thread < maximumPoolSize? ──Yes──▶ tạo thread MỚI (non-core) chạy task này
   │            │ No
   │            ▼
   └──▶ RejectedExecutionHandler.rejectedExecution(task, executor)
```

Ví dụ cụ thể với `core = 2, max = 4, queue = ArrayBlockingQueue(2)`, submit 7 task, mỗi task chạy lâu:

```
 Task  Diễn biến                                   Thread   Queue
 ────  ──────────────────────────────────────────  ──────   ─────
  T1   thread < core(2) → tạo thread 1 chạy T1      1        []
  T2   thread < core(2) → tạo thread 2 chạy T2      2        []
  T3   đủ core → vào queue                          2        [T3]
  T4   đủ core → vào queue                          2        [T3,T4]
  T5   queue đầy, thread < max(4) → tạo thread 3    3        [T3,T4]   (T5 chạy ngay, chen trước T3, T4!)
  T6   queue đầy, thread < max(4) → tạo thread 4    4        [T3,T4]
  T7   queue đầy, thread = max → REJECT             4        [T3,T4]
```

Hai điều đáng chú ý trong ví dụ: T3, T4 đến trước nhưng phải nằm chờ, trong khi T5, T6 đến sau lại được chạy ngay trên thread mới. Và T7 bị từ chối dù T3, T4 vẫn đang chờ.

**Điểm phản trực giác:** pool **ưu tiên xếp hàng trước, rồi mới tăng thread**. Hệ quả:
- Với **queue không giới hạn** (`new LinkedBlockingQueue<>()` không tham số), queue không bao giờ đầy, nên **không bao giờ tạo thread vượt core**. `maximumPoolSize` trở nên vô nghĩa, pool cũng không bao giờ reject. Task dồn vô hạn trong queue cho đến khi hết heap (OOM).
- Nhiều người kỳ vọng "tải tăng thì tăng thread lên max trước, rồi mới xếp hàng". Đó **không** phải hành vi mặc định của `ThreadPoolExecutor`. (Tomcat có `TaskQueue` riêng đảo ngược hành vi này để tăng thread trước; bạn cũng có thể tự viết queue override `offer` để làm tương tự.)

> 💡 **Hình dung đời thường**: ngân hàng có 2 nhân viên biên chế và 2 suất thời vụ. Quy định kỳ lạ: chỉ gọi nhân viên thời vụ khi **hàng ghế chờ đã kín chỗ**. Nếu hàng ghế dài vô tận, sẽ không bao giờ gọi thời vụ, khách cứ ngồi chờ mãi.

### 2.3. Các loại workQueue

Loại queue quyết định cách pool cư xử khi tải tăng:

1. **`LinkedBlockingQueue()`** (không tham số): danh sách liên kết với **sức chứa mặc định là `Integer.MAX_VALUE`**, tức gần như vô hạn. Như vừa phân tích: max vô nghĩa, nguy cơ OOM.
2. **`LinkedBlockingQueue(n)`**: có giới hạn `n`. Hợp lý cho đa số trường hợp.
3. **`ArrayBlockingQueue(n)`**: mảng kích thước cố định, dùng một lock chung cho cả put và take. Có giới hạn, bộ nhớ dự đoán được.
4. **`SynchronousQueue`**: **không có sức chứa**. `offer` chỉ thành công nếu đúng lúc đó có một thread đang chờ `take`. Nghĩa là: mọi task đến mà không có thread rảnh sẽ khiến pool tạo thread mới cho tới max, rồi reject. Đây là queue của `newCachedThreadPool`.
5. **`PriorityBlockingQueue`**: không giới hạn, sắp xếp theo độ ưu tiên. Cẩn thận: task phải `Comparable`; nhưng `submit` bọc task thành `FutureTask` (không `Comparable`), nên phải dùng `execute` hoặc override `newTaskFor`.
6. **`DelayedWorkQueue`**: queue nội bộ của `ScheduledThreadPoolExecutor`, không giới hạn.

| Queue | Đặc điểm | Hệ quả với pool |
|---|---|---|
| `LinkedBlockingQueue()` | Linked list, **mặc định capacity = `Integer.MAX_VALUE`** | Max size vô nghĩa, nguy cơ OOM |
| `LinkedBlockingQueue(n)` | Có giới hạn | Hợp lý cho đa số trường hợp |
| `ArrayBlockingQueue(n)` | Mảng cố định, một lock cho put/take | Có giới hạn, bộ nhớ dự đoán được |
| `SynchronousQueue` | Không có sức chứa: `offer` chỉ thành công nếu có thread đang chờ `take` | Không có thread rảnh thì tạo thread mới tới max, rồi reject. Dùng trong `newCachedThreadPool` |
| `PriorityBlockingQueue` | Không giới hạn, theo độ ưu tiên | Task phải `Comparable`; `submit` bọc thành `FutureTask` không Comparable, nên dùng `execute` hoặc override `newTaskFor` |
| `DelayedWorkQueue` | Nội bộ của `ScheduledThreadPoolExecutor`, không giới hạn | |

### 2.4. RejectedExecutionHandler

Khi pool quá tải (queue đầy, thread đã max) hoặc đã shutdown, task mới được giao cho handler. Có bốn handler dựng sẵn:

1. **`AbortPolicy`** (**mặc định**): ném `RejectedExecutionException` cho code gọi `submit`. Dùng khi muốn caller biết và tự xử lý (trả HTTP 503, retry sau).
2. **`CallerRunsPolicy`**: **thread đã gọi `submit` tự chạy task đó**. Đây là cơ chế **backpressure** (áp lực ngược) tự nhiên: khi caller bận chạy task, nó không thể submit thêm, nên tốc độ đổ việc vào pool tự giảm xuống, cho pool thời gian giải phóng hàng đợi.
3. **`DiscardPolicy`**: lặng lẽ **bỏ** task mới. Hiếm khi đúng, vì mất dữ liệu im lặng. Chỉ dùng cho việc thật sự không quan trọng (ví dụ lấy mẫu metrics).
4. **`DiscardOldestPolicy`**: bỏ task **cũ nhất** trong queue rồi thử submit lại task mới. Dùng khi dữ liệu mới quan trọng hơn dữ liệu cũ (ví dụ cập nhật giá). Nguy hiểm với `PriorityBlockingQueue`, vì "cũ nhất" ở đó là task có độ ưu tiên **cao nhất**.

Timeline của `CallerRunsPolicy` khi pool quá tải:

```
 Thread HTTP (caller)                         Pool (đầy)
 ─────────────────────────────────────────    ───────────────────────────────
 submit(T1) → vào queue
 submit(T2) → queue đầy, max thread → reject
   → CallerRunsPolicy: caller TỰ CHẠY T2      các worker tiếp tục xử lý queue,
     (mất 200ms, trong lúc đó không submit    hàng đợi vơi bớt
      được gì thêm)
 submit(T3) → queue đã có chỗ → vào queue
```

| Policy | Hành vi | Khi nào dùng |
|---|---|---|
| `AbortPolicy` (**mặc định**) | Ném `RejectedExecutionException` | Muốn caller biết và xử lý (trả 503, retry) |
| `CallerRunsPolicy` | Thread **gọi submit** tự chạy task | **Backpressure tự nhiên**. Lưu ý: nếu caller là thread HTTP (Tomcat) thì request đó bị chậm; nếu executor đã shutdown thì task bị bỏ |
| `DiscardPolicy` | Lặng lẽ bỏ task mới | Hiếm khi đúng, mất dữ liệu im lặng. Chỉ cho việc không quan trọng (metrics sampling) |
| `DiscardOldestPolicy` | Bỏ task cũ nhất trong queue rồi thử submit lại | Dữ liệu mới quan trọng hơn cũ (cập nhật giá). Nguy hiểm với `PriorityBlockingQueue` |
| Tự viết | Log + metric + lưu vào DB/Kafka để xử lý sau, hoặc chặn chờ `queue.put()` (cẩn thận deadlock) | Production |

### 2.5. Một pool "đúng chuẩn production"

```java
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

public final class Pools {
    public static ThreadPoolExecutor newIoPool(String name, int core, int max, int queueCapacity) {
        ThreadFactory tf = new ThreadFactory() {
            private final AtomicInteger seq = new AtomicInteger();
            @Override public Thread newThread(Runnable r) {
                Thread t = new Thread(r, name + "-" + seq.incrementAndGet()); // tên rõ ràng cho thread dump
                t.setDaemon(false);
                t.setUncaughtExceptionHandler((th, ex) ->
                        System.err.println("Uncaught in " + th.getName() + ": " + ex));
                return t;
            }
        };
        ThreadPoolExecutor pool = new ThreadPoolExecutor(
                core, max,
                60, TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(queueCapacity),   // CÓ GIỚI HẠN
                tf,
                new ThreadPoolExecutor.CallerRunsPolicy()); // backpressure thay vì OOM
        pool.allowCoreThreadTimeOut(false);
        return pool;
    }
}
```

Mọi quyết định quan trọng đều được viết ra tường minh: giới hạn thread, giới hạn queue, chính sách quá tải, tên thread, cách xử lý exception.

Bạn có thể override các hook của `ThreadPoolExecutor` để log hoặc đo metrics:

```java
ThreadPoolExecutor monitored = new ThreadPoolExecutor(4, 8, 60, TimeUnit.SECONDS,
        new LinkedBlockingQueue<>(1000)) {
    @Override
    protected void afterExecute(Runnable r, Throwable t) {
        super.afterExecute(r, t);
        // Với submit(), t luôn null — exception nằm trong FutureTask, phải tự lấy ra
        if (t == null && r instanceof Future<?> f && f.isDone()) {
            try { f.get(); }
            catch (CancellationException ce) { t = ce; }
            catch (ExecutionException ee) { t = ee.getCause(); }
            catch (InterruptedException ie) { Thread.currentThread().interrupt(); }
        }
        if (t != null) System.err.println("Task lỗi: " + t);
    }
};
```

(Đây là mẫu trong Javadoc của `ThreadPoolExecutor.afterExecute`.) Lý do phải "đào" exception ra: `submit` bọc task trong `FutureTask`, và `FutureTask` đã bắt mọi exception, nên với `afterExecute` thì task "chạy xong bình thường" (`t == null`).

Các chỉ số cần giám sát: `getPoolSize()` (số thread hiện có), `getActiveCount()` (số thread đang chạy task), `getQueue().size()` (số task đang chờ), `getCompletedTaskCount()`, `getLargestPoolSize()` (số thread lớn nhất từng đạt), và số lần reject. Micrometer có `ExecutorServiceMetrics` để đưa các chỉ số này lên Prometheus.

**Khi phỏng vấn, trả lời gọn như sau:** *"`ThreadPoolExecutor` có 7 tham số: core, max, keepAlive kèm đơn vị, work queue, thread factory và rejected handler. Khi submit, nó tạo thread nếu chưa đủ core, rồi đưa vào queue, queue đầy mới tạo thêm thread tới max, đạt max thì reject. Vì xếp hàng trước, tăng thread sau, nên dùng queue không giới hạn thì max vô nghĩa và task dồn tới OOM. Tôi luôn dùng queue có giới hạn, đặt tên thread qua ThreadFactory, và thường chọn `CallerRunsPolicy` để có backpressure thay vì mất task."*

---

## Phần 3: Vì sao không dùng Executors.newXxx trong production

### 3.1. Bài toán: những cái bẫy giấu trong factory method

Lớp `Executors` có các factory method rất tiện: `Executors.newFixedThreadPool(10)` là xong. Nhưng mỗi method đó chọn sẵn cho bạn những tham số mà bạn không nhìn thấy, và vài lựa chọn trong số đó là bom hẹn giờ.

Đi từng factory:

1. **`newFixedThreadPool(n)`**: core = max = n, dùng `LinkedBlockingQueue` **không giới hạn**. Khi producer nhanh hơn consumer (ví dụ downstream chậm lại), queue phình mãi cho tới **OOM**. Trong lúc đó latency tăng vô hạn mà không có bất kỳ tín hiệu reject nào báo hiệu.
2. **`newSingleThreadExecutor()`**: một thread, queue **không giới hạn**. Cùng rủi ro như trên.
3. **`newCachedThreadPool()`**: core = 0, max = **`Integer.MAX_VALUE`**, dùng `SynchronousQueue`, keepAlive 60 giây. Khi tải tăng đột biến hoặc downstream chậm, mỗi task mới không có thread rảnh sẽ tạo thread mới, có thể lên **hàng nghìn thread**, hết bộ nhớ native (`OutOfMemoryError: unable to create native thread`) và context switch nặng nề.
4. **`newScheduledThreadPool(n)`**: dùng `DelayedWorkQueue` không giới hạn.
5. **`newWorkStealingPool()`**: một `ForkJoinPool`; thread là daemon; không phù hợp với task chặn I/O.
6. **`newVirtualThreadPerTaskExecutor()`** (Java 21): mỗi task một virtual thread. Không giới hạn concurrency, nên phải tự giới hạn tài nguyên downstream bằng `Semaphore` (xem file 3.4).

```
 newFixedThreadPool(10), downstream chậm đi 10 lần (số liệu minh họa):

 Thời gian     Thread bận   Queue (không giới hạn)       Heap
 ─────────     ──────────   ───────────────────────      ─────────────
  0 phút       10/10        0                            ổn
  5 phút       10/10        150.000 task                 tăng dần
 30 phút       10/10        900.000 task                 gần đầy
 35 phút       ...          ...                          OutOfMemoryError
               (không có lần reject nào, không có cảnh báo nào trước đó)
```

| Factory | Cấu hình thực tế | Rủi ro |
|---|---|---|
| `newFixedThreadPool(n)` | core = max = n, `LinkedBlockingQueue` **không giới hạn** | Producer nhanh hơn consumer thì queue phình tới **OOM**; latency tăng vô hạn mà không có tín hiệu reject |
| `newSingleThreadExecutor()` | 1 thread, queue **không giới hạn** | Như trên |
| `newCachedThreadPool()` | core = 0, max = **`Integer.MAX_VALUE`**, `SynchronousQueue`, keepAlive 60s | Tải tăng đột biến hoặc downstream chậm thì tạo **hàng nghìn thread**, hết bộ nhớ native, context switch nặng |
| `newScheduledThreadPool(n)` | `DelayedWorkQueue` không giới hạn | Queue không giới hạn |
| `newWorkStealingPool()` | `ForkJoinPool` | Thread là daemon; không phù hợp task blocking |
| `newVirtualThreadPerTaskExecutor()` (Java 21) | Mỗi task một virtual thread | Không giới hạn concurrency, phải tự giới hạn tài nguyên downstream bằng `Semaphore` (file 3.4) |

Bộ quy tắc lập trình Java của Alibaba (Alibaba Java Coding Guidelines) cấm dùng `Executors` để tạo pool vì chính lý do này; người phỏng vấn hay nhắc tới.

### 3.2. Trả lời ở mức senior

`Executors` không "sai". Vấn đề là nó **giấu đi các quyết định quan trọng**: giới hạn queue, giới hạn thread, chính sách reject, đặt tên thread. Trong production, các quyết định này phải được viết ra tường minh để người đọc code (và người trực sự cố) biết hệ thống sẽ cư xử thế nào khi quá tải.

Trong Spring, nên dùng `ThreadPoolTaskExecutor` khai báo dưới dạng bean, để container quản lý vòng đời (graceful shutdown khi tắt ứng dụng) và có sẵn metrics.

**Khi phỏng vấn, trả lời gọn như sau:** *"`newFixedThreadPool` và `newSingleThreadExecutor` dùng `LinkedBlockingQueue` không giới hạn, downstream chậm là task dồn tới OOM mà không có tín hiệu reject. `newCachedThreadPool` có max bằng `Integer.MAX_VALUE` với `SynchronousQueue`, tải đột biến là tạo hàng nghìn thread và hết bộ nhớ native. Vấn đề không phải `Executors` sai mà là nó giấu các quyết định về giới hạn và quá tải. Tôi tạo `ThreadPoolExecutor` tường minh với queue có giới hạn, max hợp lý, reject policy, thread factory đặt tên; trong Spring thì dùng `ThreadPoolTaskExecutor` làm bean."*

---

## Phần 4: Sizing thread pool

### 4.1. Bài toán: pool nên có bao nhiêu thread?

Quá ít thread: CPU rảnh trong khi request xếp hàng dài. Quá nhiều thread: tốn bộ nhớ, CPU mất thời gian chuyển qua lại giữa các thread (context switch), và quan trọng hơn, dồn áp lực lên tài nguyên phía sau (DB, API đối tác). Không có con số "đúng cho mọi trường hợp", nhưng có một công thức khởi điểm và một danh sách các giới hạn thực tế.

### 4.2. Công thức (JCIP mục 8.2)

```
N_threads = N_cpu × U_cpu × (1 + W/C)

N_cpu  = Runtime.getRuntime().availableProcessors()
U_cpu  = mức sử dụng CPU mục tiêu (0..1)
W/C    = tỷ lệ thời gian chờ (I/O) / thời gian tính toán
```

Ý tưởng của công thức: nếu một thread dành 90% thời gian ngồi chờ I/O, thì một core có thể "nuôi" được khoảng 10 thread như vậy mà vẫn bận rộn.

- **CPU-bound** (mã hóa, nén, tính toán thuần): thời gian chờ gần bằng 0, W/C ≈ 0, nên số thread ≈ `N_cpu` hoặc `N_cpu + 1` (thêm một để bù khi một thread bị tạm dừng vì page fault). Nhiều thread hơn chỉ làm tăng context switch, không nhanh hơn.
- **IO-bound** (gọi HTTP, truy vấn DB): ví dụ máy 8 core, mỗi request chờ 90 ms và tính toán 10 ms, nên W/C = 9. Áp công thức: 8 × 1 × (1 + 9) = **80 thread**.

### 4.3. Những giới hạn thực tế quan trọng hơn công thức

1. **Tài nguyên downstream.** Pool 200 thread gọi DB, nhưng HikariCP (connection pool) chỉ có 10 connection. Kết quả: 190 thread ngồi chờ connection, không nhanh hơn chút nào so với 10 thread. Kích thước pool phải phù hợp với **connection pool, rate limit của API đối tác, số file descriptor**.
2. **Little's Law**: `L = λ × W`, tức **số việc đang xử lý đồng thời = throughput × latency**. Muốn đạt 500 request/giây với latency 200 ms thì cần khoảng 500 × 0,2 = **100** request được xử lý đồng thời. Đây là cách ước lượng nhanh concurrency cần thiết.
3. **Container.** Trong Docker/Kubernetes, `availableProcessors()` trả về gì? Từ JDK 10 (và được backport về 8u191), JVM nhận biết giới hạn CPU của cgroup. Có thể ghi đè bằng `-XX:ActiveProcessorCount=n`. Nếu limit chỉ 1–2 CPU, mọi giá trị mặc định dựa trên số CPU (common pool, số thread GC) sẽ rất nhỏ (xem Phần 8.5).
4. **Đo, đừng đoán.** Chạy load test, theo dõi queue size, active count, latency p99, rồi chỉnh dần.
5. **Bulkhead.** Tách pool theo loại công việc (pool riêng gọi payment, pool riêng gửi email) để một downstream chậm không làm cạn thread của cả hệ thống. Tên gọi lấy từ các vách ngăn kín nước trong thân tàu: một khoang thủng không làm chìm cả tàu.
6. **Java 21+**: với workload IO-bound thuần túy, cân nhắc virtual thread thay vì tinh chỉnh một pool lớn (file 3.4).

> 💡 **Liên hệ .NET**: `ThreadPool` của .NET tự điều chỉnh số thread bằng thuật toán hill-climbing và tự bơm thêm thread khi phát hiện starvation (tuy chậm). `ThreadPoolExecutor` của Java **không tự điều chỉnh**: bạn đặt bao nhiêu thì là bấy nhiêu. Vì thế việc sizing trong Java là trách nhiệm của bạn.

**Khi phỏng vấn, trả lời gọn như sau:** *"Điểm khởi đầu là công thức của JCIP: số CPU nhân mức sử dụng mục tiêu nhân một cộng tỷ lệ chờ trên tính toán; CPU-bound thì xấp xỉ số core, IO-bound thì nhiều hơn nhiều. Nhưng thực tế bị chặn bởi tài nguyên downstream như connection pool hay rate limit, nên tôi dùng Little's Law để ước lượng concurrency cần, rồi load test và theo dõi queue size, active count, p99 để chỉnh. Tôi tách pool theo loại việc để làm bulkhead, và để ý `availableProcessors` trong container. Với Java 21, việc IO-bound tôi cân nhắc virtual thread."*

---

## Phần 5: Shutdown, exception, giám sát

### 5.1. Shutdown đúng cách

**Bài toán**: ứng dụng nhận lệnh tắt (deploy phiên bản mới). Trong pool đang có 50 email chờ gửi và 4 email đang gửi dở. Làm sao tắt mà không mất việc, nhưng cũng không chờ vô hạn?

Bốn method liên quan:

1. **`shutdown()`**: pool **không nhận task mới**; task đang chạy và task đã nằm trong queue vẫn được chạy hết. Method này **không chờ**, nó trả về ngay.
2. **`shutdownNow()`**: không nhận task mới; **gửi interrupt** cho các worker đang chạy; **trả về** danh sách (`List<Runnable>`) các task chưa chạy trong queue. Task nào không phản hồi interrupt thì vẫn chạy tiếp.
3. **`awaitTermination(timeout)`**: chặn (block) cho tới khi mọi task xong sau khi đã shutdown, hoặc hết timeout. Trả về `true` nếu pool đã dừng hẳn.
4. **`close()`** (Java 19+): gọi `shutdown()` rồi chờ tới khi kết thúc; nếu thread gọi `close()` bị interrupt trong lúc chờ thì chuyển sang `shutdownNow()`. Nhờ có `close()`, `ExecutorService` dùng được với try-with-resources.

> 💡 **Hình dung đời thường**: `shutdown()` là **treo biển "hết nhận khách"** nhưng vẫn phục vụ hết những người đang ngồi chờ. `shutdownNow()` là **bật đèn báo đóng cửa và mời mọi người về**, nhân viên đang làm dở được nhắc dừng tay (nhưng ai cố làm cho xong thì vẫn làm). `awaitTermination` là **giám đốc đứng ở cửa chờ** nhân viên cuối cùng ra về, nhưng chỉ chờ tối đa một khoảng thời gian.

Mẫu chuẩn (theo Javadoc `ExecutorService`): thử tắt nhẹ nhàng trước, hết kiên nhẫn mới tắt mạnh.

```java
void shutdownAndAwaitTermination(ExecutorService pool) {
    pool.shutdown(); // (1) ngừng nhận task mới, cho task hiện có chạy hết
    try {
        if (!pool.awaitTermination(30, TimeUnit.SECONDS)) {  // (2) chờ tối đa 30s
            pool.shutdownNow(); // (3) hết kiên nhẫn: interrupt task đang chạy
            if (!pool.awaitTermination(30, TimeUnit.SECONDS)) // (4) chờ thêm cho chúng phản hồi interrupt
                System.err.println("Pool không dừng được");
        }
    } catch (InterruptedException ie) {
        pool.shutdownNow();                  // chính thread đang tắt bị interrupt → tắt mạnh luôn
        Thread.currentThread().interrupt();  // và khôi phục cờ (file 3.1, Phần 4.3)
    }
}
```

| Method | Hành vi |
|---|---|
| `shutdown()` | Không nhận task mới; task đang chạy và trong queue vẫn chạy hết. Không chờ |
| `shutdownNow()` | Không nhận task mới; **interrupt** worker đang chạy; trả về `List<Runnable>` task chưa chạy. Task không phản hồi interrupt vẫn chạy tiếp |
| `awaitTermination(timeout)` | Chặn tới khi mọi task xong sau shutdown, hoặc hết timeout |
| `close()` (Java 19+) | `shutdown()` rồi chờ tới khi kết thúc; nếu thread gọi bị interrupt thì `shutdownNow()`. Dùng được với try-with-resources |

Trong Spring Boot, `ThreadPoolTaskExecutor` là bean, nên container tự gọi shutdown khi đóng context. Muốn graceful shutdown chờ task chạy xong thì cấu hình `spring.task.execution.shutdown.await-termination=true` và `spring.task.execution.shutdown.await-termination-period`.

### 5.2. Exception biến mất — lỗi production phổ biến

```java
ExecutorService pool = Executors.newFixedThreadPool(2);
pool.submit(() -> { throw new RuntimeException("không ai thấy tôi"); }); // im lặng!
pool.execute(() -> { throw new RuntimeException("tôi được in ra"); });   // in stack trace
```

**Kết quả chạy**: chỉ có dòng stack trace của "tôi được in ra" xuất hiện trên console. Exception của `submit` nằm im trong một `Future` mà không ai giữ.

Cách phòng tránh:
1. Luôn xử lý kết quả `Future`/`CompletableFuture` (gọi `get()`/`join()`, hoặc gắn stage xử lý lỗi).
2. Bọc thân task trong `try/catch` có log.
3. Override `afterExecute` như ở Phần 2.5.

**Khi phỏng vấn, trả lời gọn như sau:** *"`shutdown` ngừng nhận task mới nhưng cho task đang có chạy hết và không chờ; `shutdownNow` interrupt worker và trả về task chưa chạy; muốn chờ thì dùng `awaitTermination`, từ Java 19 có `close()` gộp shutdown và chờ. Mẫu chuẩn là shutdown, chờ có timeout, rồi mới shutdownNow. Về exception: task gửi bằng `submit` mà lỗi thì exception bị giữ trong `Future`, không ai `get` là mất, nên tôi luôn xử lý kết quả hoặc log trong task, hoặc override `afterExecute`."*

---

## Phần 6: ScheduledExecutorService

### 6.1. Bài toán: chạy việc định kỳ

Nhiều việc cần chạy theo lịch: gửi heartbeat mỗi 10 giây, quét bảng outbox mỗi giây để đẩy message, dọn session hết hạn mỗi phút. `ScheduledExecutorService` là công cụ chuẩn cho việc này.

```java
import java.util.concurrent.*;

ScheduledExecutorService scheduler = Executors.newScheduledThreadPool(2);

// Chạy một lần sau 5 giây
ScheduledFuture<String> once = scheduler.schedule(() -> "done", 5, TimeUnit.SECONDS);

// Fixed RATE: bắt đầu tại t0, t0+10, t0+20... (tính từ lúc BẮT ĐẦU lần trước)
scheduler.scheduleAtFixedRate(() -> System.out.println("heartbeat"), 0, 10, TimeUnit.SECONDS);

// Fixed DELAY: lần sau bắt đầu 10s SAU KHI lần trước KẾT THÚC
scheduler.scheduleWithFixedDelay(() -> System.out.println("poll"), 0, 10, TimeUnit.SECONDS);
```

### 6.2. Fixed rate và fixed delay

Khác biệt nằm ở **mốc để tính lần chạy tiếp theo**:

- **`scheduleAtFixedRate`**: lần chạy kế tiếp được lên lịch tính từ **lúc bắt đầu** lần trước. Nếu task chạy nhanh hơn chu kỳ, các lần chạy cách đều nhau theo nhịp. Nếu task chạy **lâu hơn** chu kỳ, lần tiếp theo bắt đầu **ngay khi** lần trước xong (không bao giờ chạy chồng lên nhau).
- **`scheduleWithFixedDelay`**: lần chạy kế tiếp bắt đầu **sau khi lần trước kết thúc** một khoảng delay. Luôn có khoảng nghỉ.

Timeline với chu kỳ 10 giây, task mất 4 giây (lần thứ hai mất 13 giây):

```
 Fixed RATE (period = 10s):
 0s        10s       20s       30s       40s
 |█████|   |█████████████|█████|   |█████|
  chạy 4s   lần 2 mất 13s → lần 3 bắt đầu ngay ở 23s (trễ, không chồng chéo),
                            lần 4 quay lại nhịp ở 30s

 Fixed DELAY (delay = 10s):
 0s    4s        14s           27s       37s
 |█████|  nghỉ 10s |█████████████| nghỉ 10s |█████|
  luôn có đúng 10s nghỉ giữa lúc kết thúc lần trước và lúc bắt đầu lần sau
```

(Ở fixed rate, lịch được tính theo mốc t0 + n × period: lần 3 lẽ ra ở 20s nhưng bị trễ vì lần 2 chưa xong; lần 4 lên lịch ở 30s.)

| | `scheduleAtFixedRate` | `scheduleWithFixedDelay` |
|---|---|---|
| Mốc tính chu kỳ | Thời điểm bắt đầu lần trước | Thời điểm kết thúc lần trước |
| Task chạy lâu hơn chu kỳ | Lần tiếp theo bắt đầu **ngay khi** lần trước xong (không chạy chồng chéo) | Luôn có khoảng nghỉ đủ delay |
| Dùng cho | Heartbeat, metrics theo nhịp đều | Polling, job không muốn dồn việc |

### 6.3. Pitfall nghiêm trọng: task định kỳ chết im lặng

Nếu một lần chạy của task định kỳ **ném exception**, mọi lần chạy sau đó bị **hủy im lặng**. Javadoc viết rõ: *"If any execution of the task encounters an exception, subsequent executions are suppressed"*. Exception nằm trong `ScheduledFuture` mà không ai `get()`, nên không có log nào cả. Job quét outbox ngừng chạy lúc 2 giờ sáng, và bạn chỉ biết khi khách hàng phàn nàn không nhận được thông báo.

Cách phòng: luôn bọc thân task trong `try/catch (Throwable)` và log.

```java
scheduler.scheduleAtFixedRate(() -> {
    try {
        doWork();
    } catch (Throwable t) {           // bắt cả Error để task không chết im lặng
        System.err.println("Job lỗi, sẽ chạy lại lần sau: " + t);
    }
}, 0, 1, TimeUnit.MINUTES);
```

**So với `java.util.Timer`** (API cũ): `Timer` chỉ có **một thread**; một task ném exception làm **chết cả `Timer`** (mọi task khác cũng ngừng); và nhạy cảm với việc đổi đồng hồ hệ thống. Luôn dùng `ScheduledExecutorService` thay cho `Timer`.

**Trong Spring**: dùng `@Scheduled(fixedRate = ...)`, `@Scheduled(fixedDelay = ...)` hoặc `@Scheduled(cron = ...)` kèm `@EnableScheduling`. Hai lưu ý:
- Mặc định scheduler của Spring chỉ dùng **một thread** (Boot: `spring.task.scheduling.pool.size=1`), nên một job chậm làm trễ tất cả job khác.
- Khi ứng dụng chạy nhiều instance, **mỗi instance đều chạy job**. Muốn chỉ một instance chạy thì dùng ShedLock hoặc Quartz chế độ cluster.

**Khi phỏng vấn, trả lời gọn như sau:** *"Fixed rate tính chu kỳ từ lúc bắt đầu lần trước, task lâu hơn chu kỳ thì lần sau chạy ngay khi lần trước xong, không chồng chéo; fixed delay tính từ lúc kết thúc lần trước nên luôn có khoảng nghỉ. Pitfall lớn nhất: một lần chạy ném exception là mọi lần sau bị hủy im lặng, nên tôi luôn bọc task trong try/catch Throwable và log. Trong Spring, scheduler mặc định chỉ một thread, và chạy nhiều instance thì cần ShedLock để job không chạy trùng."*

---

## Phần 7: Future

### 7.1. Future làm được gì

`Future<T>` là "phiếu hẹn" bạn nhận khi `submit` một task: kết quả chưa có ngay, nhưng sau này bạn dùng phiếu để lấy.

```java
Future<Integer> f = pool.submit(() -> compute());
f.get();                          // chặn vô hạn tới khi có kết quả
f.get(2, TimeUnit.SECONDS);       // TimeoutException nếu quá hạn (task VẪN chạy tiếp!)
f.cancel(true);                   // true = interrupt thread đang chạy task (với FutureTask)
f.isDone(); f.isCancelled();
// Java 19+: f.state() (RUNNING/SUCCESS/FAILED/CANCELLED), f.resultNow(), f.exceptionNow()
```

Lưu ý `get(timeout)` hết giờ chỉ có nghĩa là **bạn thôi chờ**; task vẫn chạy tiếp trên pool. Muốn dừng nó phải `cancel(true)`, và với `FutureTask` thì lệnh này sẽ interrupt thread đang chạy task.

> 💡 **Hình dung đời thường**: `Future` giống **phiếu nhận đồ ở tiệm giặt là**. Bạn chỉ có thể làm hai việc: đứng đó chờ cho tới khi có đồ (`get`), hoặc thỉnh thoảng gọi điện hỏi "xong chưa?" (`isDone`). Bạn không thể dặn "giặt xong thì giao luôn sang tiệm may để sửa gấu quần" (callback, nối chuỗi).

### 7.2. Hạn chế của Future

1. Chỉ lấy được kết quả bằng cách **chặn** (`get`) hoặc **hỏi liên tục** (`isDone`).
2. Không đăng ký được callback, không nối chuỗi được ("A xong thì làm B").
3. Không kết hợp được nhiều `Future` một cách gọn gàng (chờ tất cả, hoặc lấy cái nhanh nhất).
4. Không hoàn thành thủ công được (không thể tự đặt kết quả từ bên ngoài).
5. Không có cơ chế xử lý lỗi kiểu pipeline.

Vì vậy Java 8 đưa ra **`CompletableFuture`** (implement cả `Future` và `CompletionStage`), giải quyết tất cả những điểm trên.

**Khi phỏng vấn, trả lời gọn như sau:** *"`Future` chỉ cho lấy kết quả bằng cách chặn ở `get` hoặc hỏi `isDone`; không có callback, không nối chuỗi, không kết hợp nhiều future, không hoàn thành thủ công, không xử lý lỗi theo pipeline. `get` có timeout nhưng hết giờ thì task vẫn chạy tiếp, muốn dừng phải `cancel(true)`. `CompletableFuture` từ Java 8 khắc phục tất cả những điểm đó."*

---

## Phần 8: CompletableFuture chuyên sâu

### 8.1. Bài toán: ghép nhiều lời gọi bất đồng bộ

Trang chi tiết đơn hàng cần dữ liệu từ ba nguồn: thông tin đơn hàng, thông tin khách hàng (cần `customerId` lấy từ đơn hàng), và trạng thái vận chuyển. Gọi tuần tự mất 300 + 200 + 250 = 750 ms. Nhưng thông tin khách hàng và vận chuyển độc lập với nhau, có thể gọi song song sau khi có đơn hàng, tổng chỉ còn khoảng 300 + 250 = 550 ms.

Với `Future`, bạn phải tự `get()` (chặn thread) ở từng bước, code rối và lãng phí thread. Với **`CompletableFuture`** (viết tắt CF), bạn mô tả **pipeline**: "lấy đơn hàng, *rồi thì* lấy khách hàng và vận chuyển song song, *rồi thì* ghép lại", và thư viện tự lo việc chạy từng bước khi bước trước xong.

> 💡 **Hình dung đời thường**: `CompletableFuture` giống **dây chuyền lắp ráp có băng tải**. Mỗi trạm (stage) nhận sản phẩm từ trạm trước, làm việc của mình rồi đặt lên băng tải cho trạm sau. Không ai phải đứng chờ: khi trạm trước xong, sản phẩm tự chạy tới trạm sau. Nếu một trạm làm hỏng sản phẩm (exception), sản phẩm bị đánh dấu lỗi và đi thẳng qua các trạm lắp ráp, chỉ dừng lại ở trạm "kiểm tra lỗi" (`exceptionally`, `handle`).

> 💡 **Liên hệ .NET**: `CompletableFuture<T>` là thứ gần nhất với `Task<T>`. Nhưng Java không có `async/await`, nên thay vì viết code tuần tự với `await`, bạn nối các callback bằng `thenApply`, `thenCompose`... Bảng đối chiếu đầy đủ ở phần Góc nhìn từ .NET.

### 8.2. Tạo CompletableFuture

```java
import java.util.concurrent.*;

ExecutorService ioPool = Executors.newFixedThreadPool(16); // ví dụ; production dùng pool có giới hạn queue

CompletableFuture<String> a = CompletableFuture.supplyAsync(() -> callApi());          // chạy trên commonPool
CompletableFuture<String> b = CompletableFuture.supplyAsync(() -> callApi(), ioPool);  // chạy trên executor riêng
CompletableFuture<Void>   c = CompletableFuture.runAsync(() -> log("x"), ioPool);     // không có kết quả
CompletableFuture<String> d = CompletableFuture.completedFuture("cached");            // đã xong sẵn
CompletableFuture<String> e = CompletableFuture.failedFuture(new RuntimeException()); // đã lỗi sẵn (Java 9)

// Hoàn thành thủ công — cầu nối từ API kiểu callback sang CompletableFuture (giống TaskCompletionSource của .NET)
CompletableFuture<String> manual = new CompletableFuture<>();
someAsyncClient.onResponse(resp -> manual.complete(resp), err -> manual.completeExceptionally(err));
```

- `supplyAsync` cho task **có kết quả** (nhận `Supplier<T>`), `runAsync` cho task **không có kết quả** (nhận `Runnable`).
- Phiên bản không truyền executor chạy trên `ForkJoinPool.commonPool()`. Như sẽ thấy ở 8.6, với tác vụ I/O bạn **nên luôn truyền executor riêng**.
- `new CompletableFuture<>()` rồi `complete(...)`/`completeExceptionally(...)` cho phép bạn tự quyết định khi nào future hoàn thành, rất hữu ích khi bọc một thư viện dùng callback.

### 8.3. Các phép biến đổi, giải thích từng nhóm

**Nhóm 1: làm gì đó với kết quả khi nó có.**
- **`thenApply(fn)`**: biến đổi kết quả `T` thành `U` (giống `map` trong stream). Ví dụ `orderF.thenApply(Order::total)`.
- **`thenAccept(consumer)`**: dùng kết quả nhưng không trả gì (giống `forEach`). Ví dụ ghi log.
- **`thenRun(runnable)`**: chạy tiếp một việc, không cần biết kết quả.

**Nhóm 2: bước tiếp theo cũng là bất đồng bộ.**
- **`thenCompose(fn)`**: `fn` nhận `T` và **trả về một `CompletableFuture<U>`** (giống `flatMap`). Dùng khi bước tiếp theo bản thân nó cũng là một lời gọi async. Nếu bạn dùng `thenApply` ở đây, kết quả sẽ là `CompletableFuture<CompletableFuture<U>>`, lồng hai lớp.

```java
// SAI: thenApply với hàm trả CF → lồng hai lớp
CompletableFuture<CompletableFuture<Customer>> nested = orderF.thenApply(o -> fetchCustomerAsync(o.customerId()));
// ĐÚNG: thenCompose "làm phẳng"
CompletableFuture<Customer> customerF = orderF.thenCompose(o -> fetchCustomerAsync(o.customerId()));
```

**Nhóm 3: kết hợp hai future chạy song song.**
- **`thenCombine(other, fn)`**: chờ **cả hai** xong, rồi gộp hai kết quả bằng `fn` (giống `zip`).
- `thenAcceptBoth`, `runAfterBoth`: biến thể không trả kết quả.
- `applyToEither`, `acceptEither`: dùng kết quả của future nào **xong trước**.

**Nhóm 4: kết hợp nhiều future.**
- **`allOf(cf...)`**: trả về `CompletableFuture<Void>` hoàn thành khi **tất cả** xong. Lưu ý: nó **không trả về kết quả**, bạn phải `join()` từng future sau đó.
- **`anyOf(cf...)`**: trả về `CompletableFuture<Object>` hoàn thành khi **future đầu tiên** hoàn thành. Mất kiểu (thành `Object`), và nếu future đầu tiên hoàn thành bằng **lỗi** thì kết quả cũng là lỗi.

**Nhóm 5: xử lý lỗi** (chi tiết ở 8.5): `exceptionally`, `exceptionallyCompose` (Java 12), `handle`, `whenComplete`.

**Nhóm 6: timeout** (Java 9): `orTimeout` hoàn thành future bằng `TimeoutException` khi quá hạn; `completeOnTimeout` hoàn thành bằng một giá trị mặc định khi quá hạn.

Bảng tóm tắt:

| Method | Input → Output | Tương đương | Ghi chú |
|---|---|---|---|
| `thenApply(Function<T,U>)` | `CF<T>` → `CF<U>` | `map` | Biến đổi đồng bộ |
| `thenAccept(Consumer<T>)` | `CF<T>` → `CF<Void>` | `forEach` | Tiêu thụ kết quả |
| `thenRun(Runnable)` | `CF<T>` → `CF<Void>` | | Không cần kết quả |
| `thenCompose(Function<T, CF<U>>)` | `CF<T>` → `CF<U>` | `flatMap` | Bước sau **cũng async**. Dùng `thenApply` sẽ ra `CF<CF<U>>` |
| `thenCombine(CF<U>, BiFunction<T,U,V>)` | 2 CF → `CF<V>` | `zip` | Chạy **song song**, gộp khi cả hai xong |
| `thenAcceptBoth`, `runAfterBoth` | 2 CF → `CF<Void>` | | |
| `applyToEither`, `acceptEither` | 2 CF → cái xong trước | | |
| `allOf(CF...)` | → `CF<Void>` | `Task.WhenAll` | **Không trả kết quả**, phải `join()` từng CF sau đó |
| `anyOf(CF...)` | → `CF<Object>` | `Task.WhenAny` | Mất kiểu; CF đầu tiên hoàn thành bằng lỗi thì kết quả cũng lỗi |
| `exceptionally(Function<Throwable,T>)` | | `catch` | Chỉ chạy khi lỗi, trả giá trị thay thế |
| `exceptionallyCompose` (Java 12) | | | Fallback bất đồng bộ |
| `handle(BiFunction<T,Throwable,U>)` | | `catch` + `map` | Luôn chạy; nhận (result, ex), một trong hai là null |
| `whenComplete(BiConsumer<T,Throwable>)` | | `finally` | Luôn chạy, **không đổi kết quả** (dùng để log/cleanup); lỗi vẫn lan tiếp |
| `orTimeout(long, TimeUnit)` (Java 9) | | | Hoàn thành bằng `TimeoutException` khi quá hạn |
| `completeOnTimeout(T, long, TimeUnit)` (Java 9) | | | Hoàn thành bằng giá trị mặc định khi quá hạn |

### 8.4. Ví dụ thực tế: trang chi tiết đơn hàng gọi nhiều service

```java
import java.time.Duration;
import java.util.List;
import java.util.concurrent.*;

public class OrderPageService {
    private final ExecutorService ioPool; // pool riêng cho I/O, KHÔNG dùng commonPool

    public OrderPageService(ExecutorService ioPool) { this.ioPool = ioPool; }

    record Order(long id, long customerId) {}
    record Customer(long id, String name) {}
    record Shipping(String status) {}
    record OrderPage(Order order, Customer customer, Shipping shipping, List<String> recs) {}

    public OrderPage load(long orderId) {
        // 1. Lấy order trước (các bước sau phụ thuộc customerId)
        CompletableFuture<Order> orderF =
                CompletableFuture.supplyAsync(() -> fetchOrder(orderId), ioPool);

        // 2. thenCompose: bước phụ thuộc vào order, và bản thân nó cũng async
        CompletableFuture<Customer> customerF = orderF.thenCompose(o ->
                CompletableFuture.supplyAsync(() -> fetchCustomer(o.customerId()), ioPool));

        // 3. Vận chuyển cũng phụ thuộc order nhưng độc lập với customer → chạy song song với bước 2
        CompletableFuture<Shipping> shippingF = orderF.thenApplyAsync(o -> fetchShipping(o.id()), ioPool)
                .completeOnTimeout(new Shipping("UNKNOWN"), 500, TimeUnit.MILLISECONDS); // quá 500ms thì degrade

        // 4. Gợi ý sản phẩm không quan trọng: chạy ngay từ đầu, lỗi hoặc chậm thì trả list rỗng
        CompletableFuture<List<String>> recsF = CompletableFuture
                .supplyAsync(() -> fetchRecommendations(orderId), ioPool)
                .orTimeout(300, TimeUnit.MILLISECONDS)
                .exceptionally(ex -> List.of());

        // 5. Chờ tất cả rồi gộp
        return CompletableFuture.allOf(customerF, shippingF, recsF)
                .thenApply(v -> new OrderPage(orderF.join(), customerF.join(), shippingF.join(), recsF.join()))
                .orTimeout(2, TimeUnit.SECONDS)   // timeout tổng
                .join();                          // chặn ở biên (controller) — hoặc trả CF cho Spring MVC
    }

    private Order fetchOrder(long id) { return new Order(id, 7L); }
    private Customer fetchCustomer(long id) { return new Customer(id, "An"); }
    private Shipping fetchShipping(long id) { return new Shipping("SHIPPED"); }
    private List<String> fetchRecommendations(long id) { return List.of("p1", "p2"); }
}
```

Timeline thực thi (giả sử order 300 ms, customer 200 ms, shipping 250 ms, recs 100 ms):

```
 Thời gian (ms)  0          100        200        300        400        500        550
                 │          │          │          │          │          │          │
 ioPool-1        [====== fetchOrder ======]
 ioPool-2        [= recs =]                        
 ioPool-3                                         [==== fetchCustomer ====]
 ioPool-4                                         [====== fetchShipping ======]
 allOf                                                                            ✓ ghép OrderPage
                                                                                  (≈550ms thay vì 850ms tuần tự)
```

Đọc timeline: `fetchOrder` và `fetchRecommendations` bắt đầu cùng lúc ở 0 ms vì không phụ thuộc gì. Khi order xong ở 300 ms, hai stage phụ thuộc (`thenCompose` cho customer, `thenApplyAsync` cho shipping) được kích hoạt cùng lúc trên hai thread khác nhau. `allOf` hoàn thành khi stage chậm nhất xong (shipping, ở 550 ms), rồi `thenApply` ghép kết quả. Tại thời điểm đó, mọi `join()` bên trong `thenApply` đều trả về ngay vì các future đã xong.

> Spring MVC cho phép controller trả về `CompletableFuture<T>`: request được xử lý bất đồng bộ, thread Tomcat được trả về pool trong lúc chờ, thay vì bị giữ ở `join()`.

**Hàm tiện ích hay được hỏi**: gộp `List<CF<T>>` thành `CF<List<T>>`:

```java
static <T> CompletableFuture<List<T>> sequence(List<CompletableFuture<T>> futures) {
    return CompletableFuture.allOf(futures.toArray(new CompletableFuture[0]))
            .thenApply(v -> futures.stream().map(CompletableFuture::join).toList()); // join không chặn vì đã xong
}
```

### 8.5. Xử lý lỗi — chi tiết dễ sai

```java
CompletableFuture<Integer> cf = CompletableFuture
        .<Integer>supplyAsync(() -> { throw new IllegalStateException("boom"); })
        .thenApply(x -> x + 1)               // BỊ BỎ QUA vì stage trước lỗi
        .exceptionally(ex -> {
            // ex ở đây thường là CompletionException bọc IllegalStateException
            Throwable cause = (ex instanceof CompletionException && ex.getCause() != null) ? ex.getCause() : ex;
            System.out.println("Lỗi: " + cause.getMessage());
            return -1;
        });

System.out.println(cf.join()); // -1
```

**Kết quả chạy**: in `Lỗi: boom` rồi `-1`. Đi từng bước:
1. `supplyAsync` ném `IllegalStateException`, nên future đầu tiên hoàn thành **bằng lỗi**.
2. `thenApply(x -> x + 1)` **không chạy**: khi stage trước lỗi, các stage "đường vui" (`thenApply`, `thenAccept`, `thenCompose`...) bị bỏ qua, lỗi được chuyển tiếp nguyên vẹn.
3. `exceptionally` là stage xử lý lỗi đầu tiên, nên nó chạy. Exception nó nhận được là `CompletionException` bọc lỗi gốc, nên phải `getCause()` mới thấy `IllegalStateException`.
4. `exceptionally` trả về `-1`, future cuối cùng hoàn thành **bình thường** với giá trị `-1`.

```
 supplyAsync ──✗ lỗi──▶ thenApply (bỏ qua) ──✗ lỗi──▶ exceptionally (bắt) ──✓ -1──▶ join() = -1
```

Các quy tắc cần nhớ:
- Lỗi **lan truyền qua các stage phía sau**, bỏ qua `thenApply/thenAccept/thenCompose`, cho tới stage xử lý lỗi đầu tiên (`exceptionally/handle/whenComplete`).
- Ở stage phụ thuộc, exception thường được bọc trong **`CompletionException`**. Phải **unwrap** bằng `getCause()` trước khi kiểm tra kiểu lỗi (`instanceof TimeoutException`...).
- **`get()`** ném checked `ExecutionException` (cùng `InterruptedException`); **`join()`** ném unchecked `CompletionException`. Trong lambda và stream, `join()` tiện hơn vì không phải bắt checked exception.
- **`whenComplete` không "nuốt" lỗi** (giống `finally`: chạy xong rồi lỗi vẫn lan tiếp); còn `handle` và `exceptionally` thì có (chúng trả về giá trị mới).
- **CF bị "quên"**: nếu không ai `join`/`get` và không có stage xử lý lỗi, exception biến mất hoàn toàn.

So sánh ba cách xử lý lỗi:

| Method | Khi nào chạy | Thay đổi kết quả? | Giống trong try/catch |
|---|---|---|---|
| `exceptionally(ex -> v)` | Chỉ khi lỗi | Có, trả giá trị thay thế | `catch` |
| `handle((r, ex) -> v)` | Luôn chạy | Có, biến đổi kết quả hoặc phục hồi | `catch` kèm xử lý cả nhánh thành công |
| `whenComplete((r, ex) -> {})` | Luôn chạy | Không, lỗi vẫn lan tiếp | `finally` |

### 8.6. Thread nào chạy callback? (câu hỏi senior)

Đây là câu hỏi phân biệt người dùng CF hời hợt với người hiểu sâu.

1. **`thenApply(fn)`** (không có hậu tố Async):
   - Nếu CF **đã hoàn thành** tại thời điểm bạn gọi `thenApply`, `fn` chạy **ngay lập tức trên thread đang gọi `thenApply`**.
   - Nếu CF **chưa hoàn thành**, `fn` được đăng ký và sau đó chạy **trên thread hoàn thành CF**, tức thread đã gọi `complete` (thường là worker chạy stage trước, nhưng cũng có thể là thread I/O của HTTP client hay thread timer của `orTimeout`).
2. **`thenApplyAsync(fn)`**: chạy trên **`ForkJoinPool.commonPool()`** (executor async mặc định).
3. **`thenApplyAsync(fn, executor)`**: chạy trên `executor` bạn chỉ định.

```
 Trường hợp CF chưa xong khi đăng ký thenApply:

 Thread main                               Thread ioPool-1
 ─────────────────────────────────────     ──────────────────────────────────────
 cf = supplyAsync(fetch, ioPool)   ──────▶ bắt đầu fetch() (mất 300ms)
 cf.thenApply(parse)  → chỉ đăng ký,
                        chưa chạy gì
 (main đi làm việc khác)                   fetch() xong → complete(result)
                                           → chạy luôn parse(result) TRÊN ioPool-1
```

Hệ quả thực tế:
- **Callback không Async mà nặng hoặc chặn có thể chạy trên thread không mong muốn.** Ví dụ HTTP client bất đồng bộ (Netty, WebClient) hoàn thành future trên thread event loop; nếu `thenApply` của bạn gọi DB, bạn đang chặn event loop và làm treo mọi request khác trên đó.
- **Executor mặc định cho `*Async` là `ForkJoinPool.commonPool()`, trừ khi `ForkJoinPool.getCommonPoolParallelism() < 2`.** Trường hợp container chỉ có 1–2 CPU, parallelism của common pool = `availableProcessors() - 1` ≤ 1, khi đó `CompletableFuture` dùng một `ThreadPerTaskExecutor` nội bộ, tức **tạo một thread mới cho mỗi task**. Rất bất ngờ trên pod Kubernetes 1 CPU.
- **Common pool dùng chung toàn JVM** (parallel stream, các thư viện khác). Đặt task **chặn I/O** vào đó sẽ làm cạn common pool, khiến mọi parallel stream và CF khác trong ứng dụng bị chậm theo. **Luôn truyền executor riêng cho tác vụ I/O.**
- Thread của common pool là daemon, **không mang ThreadLocal context** (MDC, SecurityContext), và context class loader có thể khác (đã từng gây lỗi khi load resource trong ứng dụng chạy trên app server hoặc Spring Boot fat jar).

| Biến thể | Thread chạy callback |
|---|---|
| `thenApply(fn)` (không Async) | CF **đã xong** khi đăng ký: chạy ngay trên **thread gọi `thenApply`**. Chưa xong: chạy trên **thread hoàn thành CF** |
| `thenApplyAsync(fn)` | `ForkJoinPool.commonPool()` (trừ khi parallelism < 2 thì mỗi task một thread mới) |
| `thenApplyAsync(fn, executor)` | `executor` chỉ định |

### 8.7. Cancel và timeout

- **`cf.cancel(true)` không interrupt thread đang chạy task.** Javadoc nói rõ tham số `mayInterruptIfRunning` *"has no effect in this implementation because interrupts are not used to control processing"*. `cancel` chỉ hoàn thành CF bằng `CancellationException` (và lan tới các stage phụ thuộc). Code bên dưới **vẫn chạy tiếp**, tiếp tục tốn tài nguyên.
- **`orTimeout` cũng vậy**: chỉ hoàn thành CF bằng `TimeoutException`, **không dừng** task gốc.

```
 Thread main                                Thread ioPool-1
 ───────────────────────────────────────    ───────────────────────────────────────
 cf = supplyAsync(slowHttpCall, ioPool) ──▶ bắt đầu gọi HTTP (mất 10 giây)
 cf.orTimeout(2s)
 (2 giây trôi qua)
 cf hoàn thành bằng TimeoutException
 → người gọi nhận lỗi timeout, đi tiếp       vẫn đang chờ HTTP...
                                            (thread ioPool-1 bị chiếm thêm 8 giây)
                                            HTTP trả về → kết quả bị vứt bỏ
```

Muốn dừng thật thì có ba cách: (1) task tự kiểm tra cờ hủy; (2) dùng `Future` từ `executor.submit` kèm `cancel(true)` (với `FutureTask` thì có interrupt); (3) **đặt timeout ở tầng client** (connect/read timeout của HTTP client, query timeout của JDBC). Cách thứ ba là đúng nhất, vì nó thực sự giải phóng tài nguyên.

- Timer của `orTimeout`, `completeOnTimeout` và `delayedExecutor` chạy trên một daemon thread nội bộ (`CompletableFutureDelayScheduler`). Nếu callback ngay sau timeout không có Async, nó có thể chạy trên thread này, nên đừng làm việc nặng ở đó.

> 💡 **Liên hệ .NET**: đây là điểm yếu rõ rệt của `CompletableFuture` so với .NET. Trong .NET, `CancellationToken` được truyền xuyên suốt API (`HttpClient.GetAsync(url, token)`), hủy là hủy thật tới tận tầng I/O. `CompletableFuture` không có mô hình hủy chuẩn như vậy. Khi phỏng vấn, nói rõ điểm này là một điểm cộng.

### 8.8. Anti-pattern

```java
// 1. Chặn ngay sau khi tạo → mất ý nghĩa async (chỉ thêm chi phí chuyển thread)
String r = CompletableFuture.supplyAsync(this::call).join();

// 2. Gọi join() bên trong một stage → chặn thread của pool, có thể gây starvation deadlock
cf1.thenApply(x -> cf2.join() + x);   // nên dùng thenCombine

// 3. thenApply với hàm trả CF → CF<CF<T>>
CompletableFuture<CompletableFuture<User>> nested = idF.thenApply(id -> findUserAsync(id)); // dùng thenCompose

// 4. Chặn I/O trên commonPool
CompletableFuture.supplyAsync(() -> jdbcTemplate.queryForList("...")); // truyền executor riêng!

// 5. Quên xử lý lỗi và không ai join → lỗi biến mất
CompletableFuture.runAsync(this::sendEmail);
```

Giải thích anti-pattern số 2 vì nó nguy hiểm nhất: giả sử pool có 4 thread, cả 4 đang chạy stage kiểu `cf1.thenApply(x -> cf2.join() + x)`, và `cf2` cần một thread của chính pool đó để chạy. Không còn thread nào rảnh, `cf2` không bao giờ chạy, cả 4 thread chờ mãi. Đây là **thread-starvation deadlock** (file 3.1, Phần 7.1). `thenCombine` tránh được vì nó không chặn thread nào: nó chỉ đăng ký "khi cả hai xong thì gộp".

**Khi phỏng vấn, trả lời gọn như sau:** *"`CompletableFuture` cho phép mô tả pipeline bất đồng bộ: `thenApply` là map, `thenCompose` là flatMap khi bước sau cũng async, `thenCombine` gộp hai future song song, `allOf` chờ tất cả nhưng không trả kết quả. Lỗi lan qua các stage thường cho tới `exceptionally` hoặc `handle`, và thường bị bọc trong `CompletionException` nên phải unwrap. Callback không Async chạy trên thread hoàn thành future, còn bản Async mặc định chạy trên common pool dùng chung toàn JVM, nên với I/O tôi luôn truyền executor riêng. Và `cancel` hay `orTimeout` không dừng task thật, muốn dừng phải đặt timeout ở tầng HTTP client hay JDBC."*

---

## Phần 9: ForkJoinPool và work stealing

### 9.1. Bài toán: chia để trị trên nhiều core

Bạn cần tính tổng một mảng 10 triệu phần tử trên máy 8 core. Ý tưởng tự nhiên là **chia để trị** (divide and conquer): chia mảng làm đôi, mỗi nửa lại chia đôi... cho tới khi mỗi phần đủ nhỏ để tính tuần tự, rồi cộng dồn kết quả ngược lên.

Làm việc này bằng `ThreadPoolExecutor` thường gặp hai vấn đề:
1. Task cha phải **chờ** task con (`future.get()`), chiếm thread mà không làm gì; với cây đệ quy sâu, mọi thread đều có thể là task cha đang chờ, gây thread-starvation deadlock.
2. Mọi thread tranh nhau lấy task từ **một hàng đợi chung**, gây tranh chấp lock khi có hàng triệu task nhỏ.

**`ForkJoinPool`** (Java 7) được thiết kế riêng cho loại bài toán này.

### 9.2. Ý tưởng: mỗi worker một deque, và đi "ăn trộm" việc

```
               ForkJoinPool
 ┌───────────┐ ┌───────────┐ ┌───────────┐
 │ Worker 1  │ │ Worker 2  │ │ Worker 3  │
 │ deque:    │ │ deque:    │ │ deque:    │
 │ [t1 t2 t3]│ │ [ ]  rảnh │ │ [t7]      │
 └─────▲─────┘ └─────┬─────┘ └───────────┘
   push/pop ở        │ steal từ đầu kia của deque Worker 1
   một đầu (LIFO)    └──────────────▶ lấy t1 (task lớn nhất, cũ nhất)
```

Cơ chế từng bước:

1. **Mỗi worker có một deque riêng** (deque là hàng đợi hai đầu). Khi một task chia ra subtask (`fork()`), subtask được đẩy vào deque **của chính worker đó**.
2. Worker lấy việc từ **cùng một đầu** mà nó đẩy vào (kiểu LIFO, vào sau ra trước). Lý do: subtask vừa sinh ra là nhỏ nhất và dữ liệu của nó vẫn còn "nóng" trong cache của core.
3. Worker nào **hết việc** sẽ đi **đánh cắp (steal)** việc từ **đầu kia** (FIFO) của deque của worker khác. Task ở đầu kia là task **cũ nhất**, thường là task **lớn nhất** (gần gốc cây đệ quy), nên một lần steal mang về nhiều việc, ít phải steal lại. Và vì chủ deque và kẻ trộm thao tác ở hai đầu khác nhau, tranh chấp rất thấp.
4. Khi một task gọi `join()` trên subtask chưa xong, worker **không ngồi chờ** mà **đi làm việc khác**: chạy chính subtask đó nếu nó còn trong deque, hoặc đi steal việc. Nhờ vậy tránh được thread-starvation deadlock của pool thường.

> 💡 **Hình dung đời thường**: một nhóm sinh viên chấm đống bài thi. Mỗi người có chồng bài riêng trên bàn, luôn lấy bài **trên cùng** (bài vừa đặt xuống) để chấm. Ai chấm xong sớm sẽ sang bàn bạn và rút một xấp từ **dưới đáy** chồng bài của bạn (xấp to nhất, đặt từ đầu buổi). Hai người lấy bài từ hai đầu khác nhau nên không va tay nhau.

### 9.3. RecursiveTask

```java
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.RecursiveTask;

public class SumTask extends RecursiveTask<Long> {
    private static final int THRESHOLD = 10_000; // dưới ngưỡng thì tính tuần tự
    private final long[] arr;
    private final int from, to;

    public SumTask(long[] arr, int from, int to) { this.arr = arr; this.from = from; this.to = to; }

    @Override
    protected Long compute() {
        if (to - from <= THRESHOLD) {          // đủ nhỏ → tính tuần tự
            long sum = 0;
            for (int i = from; i < to; i++) sum += arr[i];
            return sum;
        }
        int mid = (from + to) >>> 1;
        SumTask left = new SumTask(arr, from, mid);
        SumTask right = new SumTask(arr, mid, to);
        left.fork();                        // đẩy nửa trái vào deque (worker khác có thể steal)
        long rightResult = right.compute(); // tự tính nửa phải trên thread hiện tại
        return left.join() + rightResult;   // lấy kết quả nửa trái (trong lúc chờ, worker làm việc khác)
    }

    public static void main(String[] args) {
        long[] data = new long[10_000_000];
        java.util.Arrays.fill(data, 1);
        long total = ForkJoinPool.commonPool().invoke(new SumTask(data, 0, data.length));
        System.out.println(total); // 10000000
    }
}
```

**Kết quả chạy**: in `10000000`. Cây đệ quy có khoảng 1000 lá (10 triệu / 10 nghìn), được các worker của common pool chia nhau tính.

Lưu ý thứ tự gọi: `left.fork(); right.compute(); left.join();`. **Không** viết `left.fork(); right.fork(); left.join(); right.join();` (thread hiện tại ngồi không, lãng phí) và **không** gọi `join()` trước `compute()` (chờ nửa trái xong mới bắt đầu nửa phải, mất tính song song).

- `RecursiveAction`: phiên bản cho task không trả kết quả.
- `CountedCompleter`: cho trường hợp phức tạp hơn (parallel stream dùng nội bộ).

### 9.4. Common pool

- `ForkJoinPool.commonPool()`: một pool static, **dùng chung toàn JVM**. Parallelism mặc định = `availableProcessors() - 1` (vì thread gọi `invoke` cũng tham gia làm việc).
- Cấu hình bằng `-Djava.util.concurrent.ForkJoinPool.common.parallelism=N`.
- Ai dùng nó: **parallel stream**, `CompletableFuture.*Async` không truyền executor, `Arrays.parallelSort`.
- **Không đặt task chặn I/O vào common pool.** Nếu bắt buộc phải chặn trong ForkJoinPool, dùng `ForkJoinPool.managedBlock(ManagedBlocker)` để pool biết và bù thêm thread.
- Mẹo chạy parallel stream trong pool riêng: `customPool.submit(() -> list.parallelStream()...).get()`. Cách này hoạt động nhờ một chi tiết cài đặt (task được fork từ worker của pool nào thì vào pool đó), **không phải** API được đảm bảo chính thức.

### 9.5. ForkJoinPool vs ThreadPoolExecutor

| | `ThreadPoolExecutor` | `ForkJoinPool` |
|---|---|---|
| Hàng đợi | Một queue chung | Mỗi worker một deque, cộng các submission queue |
| Phù hợp | Task độc lập, có thể chặn I/O (với sizing phù hợp) | Task CPU-bound chia nhỏ đệ quy, rất nhiều task nhỏ |
| Chờ subtask | Chặn thread (nguy cơ starvation deadlock) | Worker làm việc khác trong lúc chờ |
| Thread | Non-daemon mặc định | Daemon |

> Scheduler mặc định của virtual thread (Java 21) cũng là một `ForkJoinPool`, chạy ở chế độ FIFO (file 3.4).

> 💡 **Liên hệ .NET**: `ForkJoinPool` và parallel stream tương ứng với `Parallel.For/ForEach` và PLINQ. Thread pool của .NET cũng dùng work-stealing với hàng đợi cục bộ cho từng worker.

**Khi phỏng vấn, trả lời gọn như sau:** *"ForkJoinPool tối ưu cho chia để trị: mỗi worker có deque riêng, tự lấy việc ở một đầu theo LIFO cho cache locality, worker rảnh thì steal từ đầu kia của deque khác, thường là task lớn nên ít phải steal lại. Khi `join` subtask chưa xong, worker đi làm việc khác thay vì ngồi chờ, nên tránh được starvation deadlock. Common pool dùng chung toàn JVM cho parallel stream và CompletableFuture không truyền executor, parallelism bằng số CPU trừ một, nên tuyệt đối không đặt task chặn I/O vào đó."*

---

## Phần 10: @Async trong Spring và các pitfall

### 10.1. Bài toán và cách hoạt động

Trong Spring, thay vì tự quản lý executor, bạn đánh dấu một method là `@Async`, và Spring sẽ chạy method đó trên một thread khác. Code gọi nhận về ngay lập tức.

```java
@Configuration
@EnableAsync // bật xử lý @Async (Boot không tự bật)
public class AsyncConfig implements AsyncConfigurer {

    @Bean(name = "mailExecutor")
    public ThreadPoolTaskExecutor mailExecutor() {
        ThreadPoolTaskExecutor ex = new ThreadPoolTaskExecutor();
        ex.setCorePoolSize(4);
        ex.setMaxPoolSize(8);
        ex.setQueueCapacity(500);                 // CÓ GIỚI HẠN
        ex.setThreadNamePrefix("mail-");
        ex.setRejectedExecutionHandler(new java.util.concurrent.ThreadPoolExecutor.CallerRunsPolicy());
        ex.setWaitForTasksToCompleteOnShutdown(true);
        ex.setAwaitTerminationSeconds(30);
        ex.setTaskDecorator(new MdcTaskDecorator()); // copy MDC/context sang thread async
        ex.initialize();
        return ex;
    }

    @Override
    public org.springframework.aop.interceptor.AsyncUncaughtExceptionHandler getAsyncUncaughtExceptionHandler() {
        // Chỉ áp dụng cho method @Async trả về void
        return (ex, method, params) ->
                org.slf4j.LoggerFactory.getLogger(method.getDeclaringClass())
                        .error("Lỗi @Async ở {}", method.getName(), ex);
    }
}

@org.springframework.stereotype.Service
public class MailService {
    @org.springframework.scheduling.annotation.Async("mailExecutor") // chỉ định executor theo tên bean
    public java.util.concurrent.CompletableFuture<Boolean> sendWelcome(String email) {
        // chạy trên thread "mail-N"
        return java.util.concurrent.CompletableFuture.completedFuture(true);
    }
}

// TaskDecorator copy MDC từ thread gọi sang thread thực thi
class MdcTaskDecorator implements org.springframework.core.task.TaskDecorator {
    @Override
    public Runnable decorate(Runnable runnable) {
        var context = org.slf4j.MDC.getCopyOfContextMap(); // chụp ở thread gọi
        return () -> {
            try {
                if (context != null) org.slf4j.MDC.setContextMap(context);
                runnable.run();
            } finally {
                org.slf4j.MDC.clear();
            }
        };
    }
}
```

Cơ chế từng bước:
1. `@EnableAsync` đăng ký một `AsyncAnnotationBeanPostProcessor`.
2. Khi Spring khởi tạo bean `MailService`, post processor này thấy method có `@Async`, nên bọc bean trong một **proxy** (JDK dynamic proxy hoặc CGLIB). Thứ được inject vào chỗ khác là proxy, không phải object thật.
3. Khi code gọi `mailService.sendWelcome(email)`, lời gọi đi vào proxy. Proxy **không** gọi method thật ngay, mà `submit` một task (gọi method thật) vào executor, rồi trả về cho caller ngay.
4. Thread của executor chạy method thật. Nếu method trả `CompletableFuture`, kết quả được chuyển vào future mà caller đang cầm.

```
 Thread http-exec-1                Proxy (do Spring tạo)          Thread mail-1
 ───────────────────────────       ──────────────────────────     ──────────────────────────
 mailService.sendWelcome(e) ─────▶ submit(task) vào mailExecutor
 ◀──── trả CompletableFuture ───── (trả về ngay)                  ─▶ chạy MailService.sendWelcome(e)
 tiếp tục xử lý request                                              thật sự
                                                                     hoàn thành future
```

**Kiểu trả về được hỗ trợ**: `void`, `Future<T>`, `CompletableFuture<T>` (`ListenableFuture` đã deprecated từ Spring 6.0). Nếu method trả kiểu khác (ví dụ `String`), caller luôn nhận `null`, vì proxy trả về trước khi method thật chạy.

### 10.2. Executor nào được dùng?

- `@Async("beanName")`: dùng executor có tên bean đó.
- Không chỉ định: dùng executor từ `AsyncConfigurer.getAsyncExecutor()`; nếu không có, tìm một bean `TaskExecutor` duy nhất, hoặc bean tên `taskExecutor`; nếu vẫn không tìm thấy, Spring Framework (không có Boot) dùng **`SimpleAsyncTaskExecutor`**, executor này **tạo thread mới cho mỗi task, không có pool**. Đây từng là nguồn gốc của nhiều sự cố.
- **Spring Boot** tự cấu hình một `ThreadPoolTaskExecutor` tên `applicationTaskExecutor` (cũng đăng ký với tên `taskExecutor`) với mặc định: core = 8, **max = `Integer.MAX_VALUE`, queue capacity = `Integer.MAX_VALUE`**. Kết hợp với Phần 2.2: queue không giới hạn nên **thực tế chỉ có 8 thread và queue phình vô hạn**. Keep-alive 60 giây, tên thread có prefix `task-`. Chỉnh bằng `spring.task.execution.pool.core-size`, `max-size`, `queue-capacity`, `keep-alive`. Auto-config này lùi lại khi bạn tự định nghĩa bean `Executor` (điều kiện cụ thể có thay đổi giữa các bản 3.x, hãy kiểm tra docs của bản đang dùng).
- **Boot 3.2+ với `spring.threads.virtual.enabled=true`** (Java 21): `applicationTaskExecutor` là một `SimpleAsyncTaskExecutor` dùng **virtual thread**.

### 10.3. Pitfall

Giải thích những pitfall quan trọng nhất trước khi tóm tắt:

**Self-invocation.** Đây là cùng một vấn đề với `@Transactional` (xem `04-spring-core/02-aop-proxy-transaction.md`, Phần 4). Nếu trong `MailService` có method `register()` gọi `this.sendWelcome(...)`, lời gọi đi thẳng vào object thật, **không qua proxy**, nên chạy **đồng bộ** trên thread hiện tại. Không có lỗi, không có cảnh báo. Cách sửa: tách method async sang bean khác; hoặc inject chính mình qua `@Lazy`/`ObjectProvider`; hoặc dùng executor trực tiếp.

**Transaction.** Method async chạy trên thread khác, nên **không tham gia transaction của caller** (transaction gắn với `ThreadLocal`, file 3.1 Phần 8). Tệ hơn, có thể xảy ra race:

```
 Thread http-exec-1 (@Transactional)          Thread mail-1 (@Async)
 ──────────────────────────────────────────   ─────────────────────────────────────────
 BEGIN
 INSERT order #42
 mailService.sendConfirmation(42) ──────────▶ SELECT order #42 → KHÔNG THẤY
                                              (transaction bên kia chưa commit)
                                              → ném lỗi "order not found"
 ... làm tiếp việc khác ...
 COMMIT
```

Cách sửa: dùng `@TransactionalEventListener(phase = AFTER_COMMIT)` để chỉ phát việc async **sau khi** transaction đã commit; method async tự mở `@Transactional` riêng nếu cần ghi.

**Mất context.** `SecurityContext`, MDC, `RequestContext` dựa trên `ThreadLocal` nên không sang thread mới. Sửa bằng `TaskDecorator` (như ví dụ trên), `DelegatingSecurityContextAsyncTaskExecutor`, hoặc Micrometer context propagation.

**Exception với method `void`.** Không có `Future` để chứa lỗi, nên exception chỉ tới `AsyncUncaughtExceptionHandler` (mặc định chỉ log). Cấu hình handler riêng, hoặc trả `CompletableFuture` để caller xử lý.

| Pitfall | Giải thích | Cách xử lý |
|---|---|---|
| **Self-invocation** | Gọi `this.asyncMethod()` từ method khác trong cùng class đi thẳng vào object, **bỏ qua proxy**, nên chạy đồng bộ | Tách sang bean khác, hoặc inject chính mình (`@Lazy`), hoặc dùng executor trực tiếp |
| Method `private` / `final` / `static` | Proxy không chặn được | Method phải `public` (với CGLIB: không final, không private) |
| Quên `@EnableAsync` | `@Async` bị bỏ qua, chạy đồng bộ, không báo lỗi | Thêm `@EnableAsync` vào một class `@Configuration` |
| Exception với method `void` | Không có Future chứa lỗi, chỉ tới `AsyncUncaughtExceptionHandler` (mặc định log) | Cấu hình handler, hoặc trả `CompletableFuture` |
| **Transaction** | Method async **không tham gia transaction của caller**; có thể đọc dữ liệu caller chưa commit | `@Transactional` riêng trong method async; `@TransactionalEventListener(phase = AFTER_COMMIT)` |
| **Mất context** | SecurityContext, MDC, RequestContext không sang thread mới | `TaskDecorator`, `DelegatingSecurityContextAsyncTaskExecutor`, Micrometer context propagation |
| Lazy-loading JPA | Entity truyền sang thread async ném `LazyInitializationException` vì session đã đóng | Truyền ID, load lại trong method async |
| Executor mặc định không giới hạn | Queue không giới hạn, dẫn tới OOM hoặc latency vô hạn | Cấu hình pool riêng, có giới hạn |
| `@Async` + `@Transactional` trên cùng method | Hoạt động (proxy async chạy trước, transaction mở trên thread mới), nhưng dễ hiểu lầm thứ tự | Hiểu rõ transaction thuộc về thread async |
| Gọi `.get()/.join()` ngay sau khi gọi `@Async` | Mất lợi ích async | Trả future lên trên, hoặc không dùng `@Async` |
| Graceful shutdown | Task đang chạy bị cắt khi tắt app | `setWaitForTasksToCompleteOnShutdown(true)` + `setAwaitTerminationSeconds` |

**Khi phỏng vấn, trả lời gọn như sau:** *"`@EnableAsync` khiến Spring bọc bean bằng proxy; proxy submit lời gọi vào executor rồi trả về ngay, nên `@Async` có cùng các giới hạn của proxy: self-invocation chạy đồng bộ, method private hay final không có tác dụng. Method async chạy trên thread khác nên không tham gia transaction của caller và mất các context dựa trên ThreadLocal như SecurityContext, MDC; tôi dùng `TaskDecorator` để copy context và `@TransactionalEventListener` AFTER_COMMIT khi cần chạy sau commit. Executor mặc định của Boot có queue không giới hạn, nên tôi luôn tự cấu hình `ThreadPoolTaskExecutor` có giới hạn và đặt tên."*

---

## Góc nhìn từ .NET

| Java | .NET / C# | Khác biệt |
|---|---|---|
| `ExecutorService` (nhiều pool do bạn tạo) | `ThreadPool` (toàn cục, tự điều chỉnh bằng hill-climbing) | .NET thường không tự tạo pool; Java khuyến khích pool riêng theo mục đích |
| `ThreadPoolExecutor` cấu hình tay | `ThreadPool.SetMinThreads/SetMaxThreads` | .NET tự tăng thread khi phát hiện starvation (chậm); Java không tự điều chỉnh |
| `Future<T>` | `Task<T>` (phần chặn: `.Result`, `.Wait()`) | |
| `CompletableFuture<T>` | `Task<T>` + `async/await` | `Task` có ngôn ngữ hỗ trợ (`await`); Java phải viết chuỗi callback (hoặc dùng virtual thread với code chặn) |
| `supplyAsync(fn, executor)` | `Task.Run(fn)` | |
| `thenApply` | `ContinueWith` / code sau `await` | |
| `thenCompose` | `await` lồng / `Unwrap()` | |
| `thenCombine` | `await Task.WhenAll(a, b)` rồi gộp | |
| `allOf` / `anyOf` | `Task.WhenAll` / `Task.WhenAny` | `WhenAll<T>` trả `T[]`; `allOf` trả `Void` |
| `exceptionally` / `handle` | `try/catch` quanh `await` | .NET: exception bọc trong `AggregateException` khi dùng `.Result`, còn `await` tự unwrap. Java: `CompletionException`/`ExecutionException` phải tự unwrap |
| `new CompletableFuture<>()` + `complete()` | `TaskCompletionSource<T>` | |
| `cancel(true)` (không interrupt với CF) | `CancellationToken` | .NET có mô hình hủy chuẩn xuyên suốt API; CF của Java thiếu, đây là điểm yếu cần nói rõ |
| `orTimeout` | `Task.WaitAsync(TimeSpan)` (.NET 6+), `CancellationTokenSource.CancelAfter` | |
| Executor mặc định = `ForkJoinPool.commonPool()` | `TaskScheduler.Default` = ThreadPool | |
| Callback chạy trên thread hoàn thành | `SynchronizationContext` / `ConfigureAwait(false)` | Java không có `SynchronizationContext`; không có khái niệm "quay lại UI thread" mặc định |
| `ForkJoinPool` / parallel stream | `Parallel.For/ForEach`, PLINQ | |
| `@Async` (Spring) | Không có tương đương trực tiếp; `IHostedService`/`BackgroundService`, `Channel<T>`, Hangfire | |
| `ScheduledExecutorService` | `System.Threading.Timer`, `PeriodicTimer` (.NET 6) | |
| Virtual thread (Java 21) | `async/await` | Hai cách khác nhau cho cùng mục tiêu: không chặn OS thread khi chờ I/O. .NET dùng biến đổi của compiler (state machine, "function coloring"); Java dùng runtime (virtual thread được unmount khi chặn), nên code chặn bình thường vẫn scale |

Những khác biệt quan trọng nhất khi chuyển từ .NET sang:

**Không có `async/await`.** Trong C#, bạn viết `var order = await GetOrderAsync(id); var customer = await GetCustomerAsync(order.CustomerId);` trông như code tuần tự. Trong Java trước 21, cùng logic đó phải viết thành chuỗi `supplyAsync(...).thenCompose(...)`. Từ Java 21, Java chọn một hướng khác hẳn: viết code chặn tuần tự bình thường (`var order = getOrder(id);`) và chạy trên virtual thread; runtime tự "nhả" thread hệ điều hành khi đang chờ I/O. Không có "function coloring" (phân biệt hàm async và hàm thường) như C#.

**Pool là trách nhiệm của bạn.** Ở .NET, gần như mọi thứ chạy trên một `ThreadPool` toàn cục tự điều chỉnh. Ở Java, bạn tạo và cấu hình pool, chọn kích thước, chọn queue, chọn chính sách quá tải. Sai một tham số (queue không giới hạn) là có OOM.

**Hủy tác vụ yếu hơn.** `CancellationToken` của .NET đi xuyên suốt tới tầng I/O. `CompletableFuture.cancel` chỉ đánh dấu future là đã hủy, việc bên dưới vẫn chạy. Ở Java, timeout thật phải đặt ở tầng client.

**Điểm hay bị hỏi khi bạn đến từ .NET:** "Java có async/await không?" Trả lời: không có từ khóa. Trước Java 21 dùng `CompletableFuture` (hoặc lập trình reactive: Project Reactor/WebFlux). Từ Java 21, virtual thread cho phép viết code chặn tuần tự mà vẫn scale như async; đó là phương án Java chọn thay cho async/await.

---

## Câu hỏi phỏng vấn thường gặp

### Cơ bản

**Q1. `execute()` và `submit()` khác nhau thế nào?**
<details><summary>Đáp án</summary>

`execute(Runnable)` trả `void`, exception đi tới `UncaughtExceptionHandler` của worker thread (mặc định in ra); `submit(Runnable/Callable)` trả `Future`, exception được giữ trong `Future` và chỉ lộ ra khi `get()`, bọc trong `ExecutionException`.

Hệ quả: task gửi bằng `submit` mà không ai `get()` thì lỗi biến mất hoàn toàn. Đây là nguyên nhân phổ biến của "task chết im lặng" trên production (Phần 1.3, 5.2).

Điểm cộng: nêu cách phòng: luôn xử lý `Future`, log trong task, hoặc override `afterExecute` và tự lấy exception ra khỏi `FutureTask`.

</details>

**Q2. Kể các tham số của `ThreadPoolExecutor`.**
<details><summary>Đáp án</summary>

Bảy tham số: `corePoolSize`, `maximumPoolSize`, `keepAliveTime`, `unit`, `workQueue`, `threadFactory`, `handler` (`RejectedExecutionHandler`).

Core là số thread thường trực, max là số thread tối đa (thread vượt core chỉ tạo khi queue đầy), keepAlive là thời gian thread vượt core rảnh trước khi bị hủy, queue chứa task chờ, thread factory tạo và đặt tên thread, handler xử lý khi quá tải (Phần 2.1). Ngoài ra có `allowCoreThreadTimeOut` và `prestartAllCoreThreads`.

Điểm cộng: nói ngay hệ quả của việc chọn queue không giới hạn làm max vô nghĩa.

</details>

**Q3. Khi submit một task, ThreadPoolExecutor xử lý ra sao?**
<details><summary>Đáp án</summary>

Bốn bước theo thứ tự: (1) số thread < core thì tạo thread mới, kể cả khi có thread core rảnh; (2) nếu không thì đưa vào queue; (3) queue đầy thì tạo thread mới nếu < max; (4) đã max thì gọi `RejectedExecutionHandler`.

Pool xếp hàng trước rồi mới tăng thread, nên task đến sau có thể chạy trước task đang chờ trong queue (ví dụ từng bước ở Phần 2.2).

Điểm cộng: chỉ ra rằng với queue không giới hạn thì max vô nghĩa; Tomcat dùng queue tùy biến để tăng thread trước khi xếp hàng.

</details>

**Q4. Các RejectedExecutionHandler có sẵn?**
<details><summary>Đáp án</summary>

Bốn handler: `AbortPolicy` (mặc định, ném `RejectedExecutionException`), `CallerRunsPolicy` (thread gọi tự chạy task), `DiscardPolicy` (bỏ im lặng), `DiscardOldestPolicy` (bỏ task cũ nhất trong queue rồi thử lại).

`CallerRunsPolicy` tạo backpressure: caller bận chạy task nên chậm submit lại, pool có thời gian giải phóng queue. Production thường dùng `CallerRunsPolicy` hoặc handler tự viết có log, metric, và lưu task lại để xử lý sau (Phần 2.4).

Điểm cộng: nêu mặt trái của `CallerRunsPolicy` khi caller là thread HTTP (request đó chậm), và cảnh báo `DiscardOldestPolicy` với `PriorityBlockingQueue`.

</details>

**Q5. `shutdown()` vs `shutdownNow()`?**
<details><summary>Đáp án</summary>

`shutdown()` ngừng nhận task mới nhưng chạy hết task đang chạy và trong queue, không chờ; `shutdownNow()` ngừng nhận, interrupt các worker và trả về danh sách task chưa chạy.

Cả hai đều không chặn; muốn chờ thì dùng `awaitTermination(timeout)`. Java 19+ có `close()` gộp shutdown và chờ, dùng được với try-with-resources. Mẫu chuẩn: shutdown, chờ có timeout, rồi mới shutdownNow (Phần 5.1).

Điểm cộng: nhắc task không phản hồi interrupt thì `shutdownNow` cũng không dừng được, và nhắc cấu hình graceful shutdown của Spring Boot.

</details>

**Q6. `Future` có hạn chế gì? `CompletableFuture` giải quyết thế nào?**
<details><summary>Đáp án</summary>

`Future` chỉ lấy kết quả bằng cách chặn hoặc hỏi liên tục, không có callback, không nối chuỗi, không kết hợp nhiều future, không hoàn thành thủ công, không xử lý lỗi kiểu pipeline. `CompletableFuture` implement `CompletionStage` và giải quyết tất cả.

Cụ thể CF có `thenApply/thenCompose/thenCombine/allOf/anyOf/exceptionally/handle`, `complete()` thủ công, và timeout từ Java 9 (Phần 7.2, 8.3).

Điểm cộng: chỉ ra điểm CF vẫn thua `Task` của .NET: không có mô hình hủy chuẩn, `cancel` không interrupt.

</details>

**Q7. `thenApply` vs `thenCompose`?**
<details><summary>Đáp án</summary>

`thenApply(T → U)` là `map`; `thenCompose(T → CompletionStage<U>)` là `flatMap`, dùng khi bước tiếp theo bản thân nó là async.

Dùng `thenApply` với hàm trả về CF sẽ ra `CompletableFuture<CompletableFuture<U>>` lồng hai lớp (ví dụ ở Phần 8.3). Tương đương trong .NET là `await` lồng hoặc `Unwrap()`.

Điểm cộng: liên hệ với `map`/`flatMap` của `Optional` và `Stream` để cho thấy hiểu bản chất.

</details>

**Q8. `scheduleAtFixedRate` vs `scheduleWithFixedDelay`?**
<details><summary>Đáp án</summary>

Fixed rate tính chu kỳ từ thời điểm bắt đầu lần trước; fixed delay tính từ lúc kết thúc lần trước.

Với fixed rate, nếu task lâu hơn chu kỳ thì lần sau chạy ngay khi lần trước xong, không chạy chồng chéo; với fixed delay thì luôn có đủ khoảng nghỉ (timeline ở Phần 6.2).

Điểm cộng: nêu pitfall: một lần chạy ném exception thì mọi lần sau bị hủy im lặng, nên phải bọc try/catch Throwable.

</details>

### Trung cấp

**Q9. Vì sao không nên dùng `Executors.newFixedThreadPool` và `newCachedThreadPool` trong production?**
<details><summary>Đáp án</summary>

`newFixedThreadPool`/`newSingleThreadExecutor` dùng `LinkedBlockingQueue` không giới hạn, nên task dồn tới OOM và latency tăng mà không có tín hiệu từ chối; `newCachedThreadPool` có max = `Integer.MAX_VALUE` với `SynchronousQueue`, nên khi tải tăng hoặc downstream chậm thì tạo thread không giới hạn, dẫn tới `OutOfMemoryError: unable to create native thread`.

Nên tạo `ThreadPoolExecutor` tường minh: queue có giới hạn, max hợp lý, reject policy, thread factory đặt tên, và giám sát metrics (Phần 3).

Điểm cộng: nói được "Executors không sai, nó giấu các quyết định quan trọng", và nhắc Alibaba Java Coding Guidelines cấm dùng.

</details>

**Q10. Sizing thread pool thế nào?**
<details><summary>Đáp án</summary>

CPU-bound: khoảng `N_cpu` (hoặc +1). IO-bound: `N_cpu × U × (1 + W/C)`. Nhưng thực tế bị chặn bởi tài nguyên downstream.

Cụ thể: connection pool DB, rate limit của đối tác giới hạn số thread có ích; dùng Little's Law ước lượng concurrency cần; đo bằng load test, theo dõi queue size, active count, latency. Tách pool theo loại việc (bulkhead). Chú ý `availableProcessors()` trong container. Với Java 21, cân nhắc virtual thread cho IO-bound (Phần 4).

Điểm cộng: đưa ví dụ "pool 200 thread nhưng Hikari 10 connection thì 190 thread ngồi chờ".

</details>

**Q11. Executor mặc định của `supplyAsync` là gì? Có vấn đề gì?**
<details><summary>Đáp án</summary>

Là `ForkJoinPool.commonPool()`, dùng chung toàn JVM (parallel stream, thư viện khác), số thread bằng số CPU trừ một.

Đặt I/O chặn vào đó làm cạn pool, ảnh hưởng toàn ứng dụng. Khi parallelism < 2 (container 1–2 CPU), CF chuyển sang tạo thread mới cho mỗi task. Thread của common pool không mang ThreadLocal context. Vì vậy luôn truyền executor riêng cho tác vụ I/O (Phần 8.6).

Điểm cộng: nhắc trường hợp pod Kubernetes 1 CPU là nơi hành vi "mỗi task một thread" hay gây bất ngờ.

</details>

**Q12. `exceptionally`, `handle`, `whenComplete` khác nhau thế nào?**
<details><summary>Đáp án</summary>

`exceptionally(fn)` chỉ chạy khi lỗi và trả giá trị thay thế; `handle((r, ex) -> ...)` luôn chạy và có thể biến đổi kết quả hoặc phục hồi; `whenComplete((r, ex) -> ...)` luôn chạy nhưng không đổi kết quả, lỗi vẫn lan tiếp, giống `finally`.

Exception nhận được thường là `CompletionException` bọc lỗi gốc, cần unwrap bằng `getCause()` trước khi kiểm tra kiểu (bảng ở Phần 8.5).

Điểm cộng: nêu ví dụ dùng `whenComplete` để log/đo thời gian mà không ảnh hưởng luồng lỗi.

</details>

**Q13. `get()` và `join()` khác nhau?**
<details><summary>Đáp án</summary>

`get()` (từ `Future`) ném checked `InterruptedException` và `ExecutionException`, có overload timeout; `join()` ném unchecked `CompletionException` (hoặc `CancellationException`), không có timeout, không phản hồi interrupt.

`join()` tiện trong lambda và stream vì không phải bắt checked exception. Java 19 thêm `resultNow()` để lấy kết quả của future đã xong mà không chặn.

Điểm cộng: chỉ ra rằng vì `join()` không phản hồi interrupt, gọi nó ở chỗ cần hủy được là không phù hợp.

</details>

**Q14. `cancel(true)` trên CompletableFuture có dừng task không?**
<details><summary>Đáp án</summary>

Không. CF không dùng interrupt để điều khiển; `cancel` chỉ hoàn thành CF bằng `CancellationException` và lan tới các stage phụ thuộc, code đang chạy vẫn tiếp tục.

`orTimeout` cũng vậy (timeline ở Phần 8.7). Muốn dừng thật: đặt timeout ở tầng I/O client, dùng cờ hủy mà task tự kiểm tra, hoặc dùng `Future` từ `executor.submit` (`FutureTask` có interrupt).

Điểm cộng: so sánh với `CancellationToken` của .NET và nhận đây là điểm yếu của CF.

</details>

**Q15. Self-invocation với `@Async` là gì?**
<details><summary>Đáp án</summary>

`@Async` hoạt động qua proxy; gọi method async từ method khác trong cùng class (`this.foo()`) không đi qua proxy nên chạy đồng bộ trên thread hiện tại, không báo lỗi.

Đây là cùng nguyên nhân với `@Transactional`, `@Cacheable` không có tác dụng khi gọi nội bộ. Giải pháp: tách sang bean khác, inject chính mình qua `@Lazy`, hoặc dùng AspectJ weaving (Phần 10.3).

Điểm cộng: gợi ý cách kiểm chứng: in `Thread.currentThread().getName()` trong method async.

</details>

**Q16. Executor mặc định của `@Async` trong Spring Boot là gì?**
<details><summary>Đáp án</summary>

Boot tự cấu hình `ThreadPoolTaskExecutor` tên `applicationTaskExecutor` với core 8, max và queue capacity đều là `Integer.MAX_VALUE`, nên thực tế chỉ có 8 thread và queue không giới hạn.

Chỉnh qua `spring.task.execution.pool.*`. Với `spring.threads.virtual.enabled=true` (Boot 3.2+, Java 21) thì là `SimpleAsyncTaskExecutor` dùng virtual thread. Spring Framework không có Boot và không có executor bean thì dùng `SimpleAsyncTaskExecutor` tạo thread mới cho mỗi task (Phần 10.2).

Điểm cộng: liên hệ với thứ tự xử lý submit để giải thích vì sao max = `Integer.MAX_VALUE` không bao giờ có tác dụng.

</details>

### Senior

**Q17. Thread nào chạy callback của `thenApply` (không Async)?**
<details><summary>Đáp án</summary>

Nếu CF đã hoàn thành khi đăng ký, callback chạy ngay trên thread gọi `thenApply`; nếu chưa, callback chạy trên thread hoàn thành CF.

Thread hoàn thành có thể là worker của stage trước, thread gọi `complete()` (ví dụ thread I/O của HTTP client), hoặc thread timer của `orTimeout`. Vì vậy callback nặng hoặc chặn nên dùng `thenApplyAsync(fn, executor)` để chủ động chọn thread (Phần 8.6).

Điểm cộng: lấy ví dụ chặn event loop của Netty/WebClient khi gọi DB trong `thenApply`.

</details>

**Q18. Thiết kế gọi song song 3 service, timeout tổng 2 giây, service phụ lỗi thì degrade.**
<details><summary>Đáp án</summary>

Mỗi lời gọi dùng `supplyAsync(..., ioPool)` với pool riêng có giới hạn; service phụ thêm `.orTimeout(...).exceptionally(ex -> default)` hoặc `completeOnTimeout(default, ...)`; bước phụ thuộc dùng `thenCompose`; gộp bằng `allOf(...).thenApply(v -> join từng cái)`; timeout tổng bằng `orTimeout(2s)` (ví dụ đầy đủ ở Phần 8.4).

Quan trọng: đặt timeout ở HTTP client (connect/read timeout) để task thực sự dừng, vì `orTimeout` không hủy task. Thêm circuit breaker (Resilience4j) và bulkhead. Trả `CompletableFuture` từ controller để không giữ thread Tomcat.

Điểm cộng: nhắc với Java 21 có thể viết tuần tự trên virtual thread kết hợp structured concurrency (preview ở các bản 21–24).

</details>

**Q19. Thread-starvation deadlock với CompletableFuture xảy ra thế nào?**
<details><summary>Đáp án</summary>

Task trong pool P gọi `join()` chờ một CF khác mà CF đó cũng cần chạy trên P; nếu mọi thread của P đều đang `join()` thì không ai chạy task con, hệ thống treo.

Ví dụ: pool 10 thread, 10 request, mỗi request `supplyAsync(A, P)`, và bên trong A gọi `supplyAsync(B, P).join()`. Phòng tránh: không chặn trong stage, dùng `thenCompose`; tách pool theo tầng; `join()` của ForkJoin task được hỗ trợ work-stealing, nhưng `CompletableFuture.join()` trên common pool chỉ có hỗ trợ bù hạn chế, không nên dựa vào (Phần 8.8).

Điểm cộng: nhắc thread dump không báo "deadlock" vì không có lock nào bị giữ; chỉ thấy mọi worker đều `WAITING` ở `join`.

</details>

**Q20. Production: service chạy được vài giờ thì OOM, heap dump thấy hàng triệu `FutureTask`. Nguyên nhân?**
<details><summary>Đáp án</summary>

Executor dùng queue không giới hạn (`newFixedThreadPool`, hay `applicationTaskExecutor` mặc định của Boot) và tốc độ submit lớn hơn tốc độ xử lý (downstream chậm), nên task tích lũy trong `LinkedBlockingQueue`.

Khắc phục: queue có giới hạn kèm reject policy (`CallerRunsPolicy` để backpressure); tăng throughput downstream hoặc giảm tốc độ nhận (rate limit); giám sát `queue.size()` và cảnh báo sớm. Kiểm tra cả các task định kỳ submit liên tục.

Điểm cộng: nói được vì sao không có cảnh báo trước: queue không giới hạn thì không bao giờ reject, nên metric duy nhất báo hiệu là queue size, mà thường không ai theo dõi.

</details>

**Q21. `@Async` method ghi log nhưng mất traceId và user. Vì sao và sửa thế nào?**
<details><summary>Đáp án</summary>

MDC và `SecurityContextHolder` dựa trên ThreadLocal, không tự sang thread của executor.

Sửa: `TaskDecorator` chụp MDC/SecurityContext ở thread gọi và đặt lại ở thread thực thi (clear trong `finally`); hoặc `DelegatingSecurityContextAsyncTaskExecutor`; với Boot 3 và Micrometer Tracing thì dùng `ContextPropagatingTaskDecorator` (thư viện context-propagation) để lan truyền observation và trace (Phần 10.1, 10.3).

Điểm cộng: nhắc phải clear trong `finally`, nếu không context lại rò sang task sau trên cùng thread.

</details>

**Q22. Vì sao `ForkJoinPool` không phù hợp với task blocking I/O?**
<details><summary>Đáp án</summary>

ForkJoinPool thiết kế cho task CPU-bound ngắn với số thread xấp xỉ số CPU; task chặn I/O giữ worker mà không làm gì, và pool không tự tạo thêm thread (trừ khi dùng `ManagedBlocker`), nên throughput sụp.

Với common pool, hậu quả còn lan ra toàn JVM: parallel stream và CF khác cùng chậm. Dùng `ThreadPoolExecutor` sized theo I/O hoặc virtual thread (Phần 9.4).

Điểm cộng: biết `ForkJoinPool.managedBlock` là lối thoát chính thức khi buộc phải chặn trong FJP.

</details>

**Q23. Khi nào chọn `CompletableFuture`, khi nào reactive (WebFlux), khi nào virtual threads?**
<details><summary>Đáp án</summary>

`CompletableFuture` cho việc kết hợp vài lời gọi async song song trong một request trong codebase MVC truyền thống; reactive cho streaming, backpressure đầu-cuối, số kết nối rất lớn; virtual thread cho code chặn tuần tự dễ đọc mà vẫn scale với I/O-bound.

Chi tiết:
- Reactive (Reactor/WebFlux): trả giá bằng độ phức tạp, debug khó, phải dùng driver non-blocking (R2DBC); hợp khi đội ngũ đã quen reactive.
- Virtual thread (Java 21+): dùng được JDBC và thư viện chặn sẵn có, dễ debug; không có backpressure tích hợp nên phải giới hạn tài nguyên bằng `Semaphore` hoặc pool.

Điểm cộng: kết luận rằng với dự án Spring MVC mới trên Java 21, virtual thread thường là lựa chọn mặc định hợp lý.

</details>

**Q24. Làm sao giám sát thread pool trong production?**
<details><summary>Đáp án</summary>

Expose metrics: pool size, active count, queue size, số task đã xong, số lần reject, và latency của task (thời gian chờ trong queue và thời gian chạy).

Dùng Micrometer `ExecutorServiceMetrics.monitor(...)` hoặc để Boot tự bind cho executor bean; dựng dashboard Grafana; cảnh báo khi queue tăng liên tục hoặc reject > 0. Đặt tên thread rõ ràng để đọc thread dump. Bọc task để đo thời gian chờ trong queue (so sánh thời điểm submit với thời điểm bắt đầu chạy).

Điểm cộng: nhấn mạnh thời gian chờ trong queue là chỉ số sớm nhất báo hiệu pool đang quá tải, sớm hơn cả CPU hay latency tổng.

</details>

---

## Bẫy thường gặp & câu hỏi follow-up

1. **"Pool tăng thread lên max trước rồi mới xếp hàng."**
   - (a) Sai: mô tả thứ tự core → max → queue.
   - (b) Vì sao sai: thứ tự thật là core → queue → max → reject. Follow-up: "Với `LinkedBlockingQueue()` thì max có tác dụng không?"
   - (c) Đúng: "Không; queue không giới hạn thì không bao giờ đầy nên không bao giờ tạo thread vượt core."

2. **"`newFixedThreadPool` an toàn vì số thread cố định."**
   - (a) Sai: chỉ nhìn số thread.
   - (b) Vì sao sai: số thread cố định nhưng queue không giới hạn, dồn task tới OOM.
   - (c) Đúng: "Rủi ro nằm ở queue; dùng `ThreadPoolExecutor` với queue có giới hạn."

3. **Quên executor riêng cho `supplyAsync` với I/O.**
   - (a) Sai: `supplyAsync(() -> callHttp())` không truyền executor.
   - (b) Vì sao sai: chạy trên common pool dùng chung toàn JVM, làm cạn pool của parallel stream và mọi CF khác.
   - (c) Đúng: "Luôn truyền executor riêng có giới hạn cho tác vụ I/O."

4. **Nghĩ `orTimeout`/`cancel` dừng được task.**
   - (a) Sai: "Đặt `orTimeout(2s)` là task bị dừng sau 2 giây."
   - (b) Vì sao sai: chỉ future bị hoàn thành bằng lỗi; task vẫn chạy và chiếm thread.
   - (c) Đúng: "Timeout thật phải đặt ở HTTP client hoặc JDBC."

5. **Không unwrap `CompletionException`.**
   - (a) Sai: `exceptionally(ex -> ex instanceof TimeoutException ? ... : ...)`.
   - (b) Vì sao sai: `ex` thường là `CompletionException` bọc lỗi gốc, nên `instanceof` luôn sai.
   - (c) Đúng: "Kiểm tra `ex.getCause()` khi `ex` là `CompletionException`."

6. **"`allOf` trả về kết quả."**
   - (a) Sai: chờ `allOf(...).join()` để lấy danh sách kết quả.
   - (b) Vì sao sai: `allOf` trả `CompletableFuture<Void>`.
   - (c) Đúng: "Sau `allOf`, `join()` từng future (lúc đó không chặn vì đã xong)."

7. **"`anyOf` trả kết quả thành công đầu tiên."**
   - (a) Sai: dùng `anyOf` làm cơ chế "lấy replica nào trả lời thành công trước".
   - (b) Vì sao sai: nó trả kết quả của future hoàn thành đầu tiên, kể cả khi hoàn thành bằng lỗi.
   - (c) Đúng: "Muốn 'thành công đầu tiên' phải tự viết: gắn `exceptionally` để bỏ qua lỗi, hoặc dùng một CF thủ công `complete` ở lần thành công đầu tiên."

8. **Task định kỳ ném exception.**
   - (a) Sai: "Lần sau nó sẽ chạy lại bình thường."
   - (b) Vì sao sai: mọi lần chạy sau bị hủy vĩnh viễn, không có log.
   - (c) Đúng: "Bọc thân task trong try/catch Throwable và log."

9. **`@Async` self-invocation, method private, quên `@EnableAsync`.**
   - (a) Sai: "Đã đánh `@Async` thì chắc chắn chạy trên thread khác."
   - (b) Vì sao sai: ba trường hợp trên đều làm method chạy đồng bộ mà không báo lỗi.
   - (c) Đúng: "`@Async` dựa trên proxy; phải gọi qua proxy, method public, và có `@EnableAsync`."

10. **`@Async` method đọc dữ liệu mà caller chưa commit.**
    - (a) Sai: gọi method async ngay trong method `@Transactional` sau khi insert.
    - (b) Vì sao sai: method async chạy trên thread khác, transaction của caller chưa commit nên không thấy dữ liệu. Follow-up: "Sửa thế nào?"
    - (c) Đúng: "Phát event và xử lý bằng `@TransactionalEventListener(phase = AFTER_COMMIT)`."

11. **`CallerRunsPolicy` trên thread HTTP.**
    - (a) Sai: "CallerRunsPolicy làm chậm request nên không bao giờ dùng."
    - (b) Vì sao sai: đúng là request đó chậm, nhưng đổi lại có backpressure và không mất task. Follow-up: "Vì sao vẫn là lựa chọn tốt?"
    - (c) Đúng: "Nó tự điều tiết tốc độ đầu vào khi quá tải và không mất việc; nếu không chấp nhận được độ trễ thì dùng `AbortPolicy` và trả 503."

12. **Gọi `shutdown()` rồi tưởng task đã xong.**
    - (a) Sai: đọc kết quả ngay sau `shutdown()`.
    - (b) Vì sao sai: `shutdown()` không chờ.
    - (c) Đúng: "Gọi `awaitTermination` (hoặc `close()` từ Java 19)."

13. **Follow-up: "Spring Boot có tự graceful shutdown executor không?"**
    - (a) Sai: "Có, Spring luôn chờ task chạy xong."
    - (b) Vì sao sai: bean executor được shutdown khi context đóng, nhưng mặc định không chờ task chạy xong.
    - (c) Đúng: "Phải cấu hình `spring.task.execution.shutdown.await-termination=true` và `await-termination-period`, hoặc `setWaitForTasksToCompleteOnShutdown(true)` nếu tự tạo bean."

---

## Bài tập thực hành

1. **Quan sát luồng submit:** tạo `ThreadPoolExecutor(2, 4, 60s, ArrayBlockingQueue(2))`, submit 10 task sleep 1s, in `getPoolSize()`, `getQueue().size()` sau mỗi lần submit; xác định task nào bị reject và so sánh với bảng ở Phần 2.2. Đổi sang `LinkedBlockingQueue()` và `SynchronousQueue`, so sánh.
2. **Exception biến mất:** so sánh `execute` và `submit` với task ném exception; cài `afterExecute` để log cả hai trường hợp.
3. **Scheduled job chết im lặng:** tạo `scheduleAtFixedRate` với task ném exception ở lần thứ 3; quan sát task ngừng chạy; sửa bằng try/catch.
4. **CompletableFuture pipeline:** cài `OrderPageService` với các hàm fetch giả lập độ trễ và lỗi ngẫu nhiên; kiểm chứng tổng thời gian xấp xỉ nhánh dài nhất thay vì tổng; thử `cancel(true)` và chứng minh task vẫn chạy (in log trong task).
5. **Common pool starvation:** chạy 50 `supplyAsync(() -> sleep(1000))` không truyền executor và đo thời gian; đồng thời chạy một parallel stream và quan sát nó bị chậm. Sửa bằng executor riêng.
6. **@Async pitfall:** tạo ứng dụng Spring Boot, tái hiện self-invocation (in tên thread), mất MDC, rồi sửa bằng bean riêng và `TaskDecorator`.

---

## Tài liệu tham khảo

- Brian Goetz et al., *Java Concurrency in Practice* — chương 6 (Task Execution), 7 (Cancellation and Shutdown), 8 (Applying Thread Pools).
- Joshua Bloch, *Effective Java* (3rd ed.) — Item 80 "Prefer executors, tasks, and streams to threads", Item 48 (parallel streams).
- Javadoc `ThreadPoolExecutor`, `ExecutorService`, `CompletableFuture`, `ForkJoinPool`: https://docs.oracle.com/en/java/javase/21/docs/api/
- Spring Framework Reference — Task Execution and Scheduling: https://docs.spring.io/spring-framework/reference/
- Spring Boot Reference — Task Execution and Scheduling: https://docs.spring.io/spring-boot/
- Microsoft Docs — Task-based asynchronous programming: https://learn.microsoft.com/dotnet/
