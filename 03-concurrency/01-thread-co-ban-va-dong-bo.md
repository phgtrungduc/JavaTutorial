# 3.1. Thread cơ bản và đồng bộ hóa (synchronized, wait/notify, deadlock, ThreadLocal)

> Mức độ ưu tiên: ⭐⭐⭐ (rất hay hỏi) — Thời gian ôn đề xuất: 4–5 giờ

## Mục lục

- [Checklist kiến thức cần nắm](#checklist-kiến-thức-cần-nắm)
- [Phần 1: Tạo thread — Thread vs Runnable vs Callable](#phần-1-tạo-thread--thread-vs-runnable-vs-callable)
- [Phần 2: Vòng đời thread — 6 trạng thái](#phần-2-vòng-đời-thread--6-trạng-thái)
- [Phần 3: Daemon thread, priority, thread name](#phần-3-daemon-thread-priority-thread-name)
- [Phần 4: Interrupt — cơ chế hủy hợp tác](#phần-4-interrupt--cơ-chế-hủy-hợp-tác)
- [Phần 5: synchronized — monitor, reentrant, object lock vs class lock](#phần-5-synchronized--monitor-reentrant-object-lock-vs-class-lock)
- [Phần 6: wait / notify / notifyAll](#phần-6-wait--notify--notifyall)
- [Phần 7: Deadlock, livelock, starvation](#phần-7-deadlock-livelock-starvation)
- [Phần 8: ThreadLocal và memory leak trong thread pool](#phần-8-threadlocal-và-memory-leak-trong-thread-pool)
- [Góc nhìn từ .NET](#góc-nhìn-từ-net)
- [Câu hỏi phỏng vấn thường gặp](#câu-hỏi-phỏng-vấn-thường-gặp)
- [Bẫy thường gặp & câu hỏi follow-up](#bẫy-thường-gặp--câu-hỏi-follow-up)
- [Bài tập thực hành](#bài-tập-thực-hành)
- [Tài liệu tham khảo](#tài-liệu-tham-khảo)

## Checklist kiến thức cần nắm

- [ ] Phân biệt được `Thread`, `Runnable`, `Callable` và giải thích vì sao nên dùng `Runnable`/`Callable` kết hợp Executor thay vì `extends Thread`.
- [ ] Giải thích được khác biệt giữa `start()` và `run()`, và điều gì xảy ra khi gọi `start()` hai lần.
- [ ] Kể đủ 6 trạng thái của `Thread.State` và nói được thread chuyển sang mỗi trạng thái khi nào.
- [ ] Phân biệt được `BLOCKED` (chờ vào `synchronized`) với `WAITING` (chờ tín hiệu), và biết thread chờ `ReentrantLock` hay chờ I/O socket mang trạng thái gì.
- [ ] Giải thích được daemon thread là gì, khi nào JVM tắt, và vì sao không nên dùng daemon thread để ghi dữ liệu.
- [ ] Mô tả được cơ chế interrupt: cờ interrupt, `interrupt()`, `isInterrupted()`, `Thread.interrupted()` khác nhau thế nào.
- [ ] Xử lý `InterruptedException` đúng cách (ném tiếp hoặc khôi phục cờ) và giải thích được vì sao nuốt nó là sai.
- [ ] Giải thích được vì sao `Thread.stop()` bị loại bỏ.
- [ ] Giải thích được `synchronized` hoạt động dựa trên monitor như thế nào, kể cả ở mức bytecode (`monitorenter`/`monitorexit`).
- [ ] Giải thích được tính reentrant của `synchronized` và vì sao thiếu nó thì code kế thừa sẽ tự deadlock.
- [ ] Phân biệt object lock và class lock; biết `static synchronized` lock trên cái gì.
- [ ] Nói được `synchronized` đảm bảo cả mutual exclusion lẫn visibility (happens-before), không chỉ "một thread vào một lúc".
- [ ] Dùng đúng `wait/notify/notifyAll`: phải giữ monitor, luôn kiểm tra điều kiện trong vòng `while`, hiểu spurious wakeup.
- [ ] Giải thích được khi nào `notify` gây treo (lost wakeup) và vì sao `notifyAll` an toàn hơn.
- [ ] So sánh được `sleep`, `wait`, `yield`, `join`, đặc biệt là cái nào nhả lock, cái nào không.
- [ ] Kể được 4 điều kiện Coffman của deadlock và cách phá từng điều kiện.
- [ ] Biết cách phát hiện deadlock bằng `jstack`, `jcmd`, `ThreadMXBean.findDeadlockedThreads()`.
- [ ] Phân biệt được livelock và starvation với deadlock.
- [ ] Giải thích được cơ chế `ThreadLocalMap`, weak key / strong value, và vì sao `ThreadLocal` vẫn leak trong thread pool.
- [ ] Giải thích được `InheritableThreadLocal` hoạt động thế nào và vì sao nó cho kết quả sai khi dùng với thread pool.

---

## Phần 1: Tạo thread — Thread vs Runnable vs Callable

### 1.1. Bài toán: vì sao cần thread?

Giả sử bạn viết một API "tạo báo cáo cuối ngày" cho hệ thống quản lý lệnh. Để tạo báo cáo, server phải làm ba việc: lấy danh sách lệnh từ DB (mất 300 ms), gọi sang hệ thống giá để lấy giá đóng cửa (mất 400 ms), và lấy số dư tài khoản từ một service khác (mất 300 ms). Nếu làm tuần tự trên một luồng, tổng thời gian là 1 giây. Trong phần lớn thời gian đó, CPU **không làm gì cả**, chỉ ngồi chờ mạng trả lời.

Ba việc này độc lập với nhau. Nếu cho ba "người" làm song song thì tổng thời gian chỉ còn khoảng 400 ms (bằng việc lâu nhất). Mỗi "người" như vậy trong Java gọi là một **thread** (luồng thực thi): một dòng chạy lệnh độc lập, có call stack riêng, nhưng **dùng chung bộ nhớ heap** với các thread khác trong cùng tiến trình JVM.

Chính cái "dùng chung bộ nhớ" này vừa là sức mạnh (các thread trao đổi dữ liệu dễ dàng, không cần gửi message) vừa là nguồn gốc của mọi rắc rối trong file này (hai thread cùng sửa một biến thì ai thắng?).

> 💡 **Hình dung đời thường**: một tiến trình JVM giống một **căn bếp nhà hàng**. Mỗi thread là một **đầu bếp**. Mỗi đầu bếp có tờ công thức riêng đang đọc dở (call stack riêng), nhưng tất cả dùng chung tủ lạnh, bếp, dao thớt (heap). Thêm đầu bếp thì nấu được nhiều món cùng lúc, nhưng nếu hai người cùng thò tay lấy miếng thịt cuối cùng trong tủ lạnh thì sẽ có chuyện.

### 1.2. Ba cách biểu diễn "một đơn vị công việc"

Trong Java có một sự tách biệt quan trọng mà người mới hay bỏ qua: **công việc cần làm** (task) và **người làm việc đó** (thread) là hai khái niệm khác nhau.

- **`Thread`** là "người làm". Nó là một class trong `java.lang`, đại diện cho một luồng thực thi thật, ánh xạ tới một thread của hệ điều hành (với platform thread).
- **`Runnable`** là "công việc không trả về gì". Nó là một interface chỉ có một method `void run()`. Bạn mô tả việc cần làm trong `run()`, rồi đưa nó cho một thread (hoặc một thread pool) chạy.
- **`Callable<V>`** là "công việc có trả về kết quả". Nó là interface có method `V call() throws Exception`. Xuất hiện từ Java 5 trong `java.util.concurrent`, dùng khi bạn cần lấy kết quả hoặc muốn ném checked exception ra ngoài.

Vì `Runnable` và `Callable` chỉ là "mô tả công việc", bạn có thể đem cùng một công việc chạy trên `new Thread`, trên thread pool, hay trên virtual thread mà không phải sửa nội dung của nó.

Ví dụ dưới đây minh họa cả bốn cách tạo và chạy việc song song:

```java
import java.util.concurrent.*;

public class CreateThreadDemo {
    public static void main(String[] args) throws Exception {
        // Cách 1: kế thừa Thread — KHÔNG khuyến khích.
        // Lý do: trộn "công việc" (nội dung run) với "cơ chế chạy" (là một Thread).
        Thread t1 = new Thread() {
            @Override public void run() {
                System.out.println("extends Thread: " + Thread.currentThread().getName());
            }
        };
        t1.start();

        // Cách 2: Runnable (viết bằng lambda) — tách công việc khỏi thread.
        // Tham số thứ hai là tên thread, rất có ích khi đọc log/thread dump.
        Thread t2 = new Thread(() -> System.out.println("Runnable"), "worker-2");
        t2.start();

        // Cách 3: Callable + ExecutorService — có kết quả trả về và exception.
        // ExecutorService là AutoCloseable từ Java 19, nên dùng được try-with-resources:
        // khi ra khỏi khối try, pool tự shutdown và chờ các task chạy xong.
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            Future<Integer> f = pool.submit(() -> {
                Thread.sleep(100);   // lambda này được phép ném InterruptedException
                return 42;           // có return nên compiler hiểu đây là Callable
            });
            System.out.println("Callable result = " + f.get()); // block đến khi có kết quả
        }

        // Cách 4 (Java 21): builder API cho platform thread và virtual thread.
        Thread t4 = Thread.ofPlatform().name("platform-1").start(() -> System.out.println("ofPlatform"));
        Thread t5 = Thread.ofVirtual().name("virtual-1").start(() -> System.out.println("ofVirtual"));

        // join(): main thread đứng chờ từng thread kia chạy xong rồi mới đi tiếp.
        t1.join(); t2.join(); t4.join(); t5.join();
    }
}
```

**Kết quả chạy**: chương trình in ra năm dòng `extends Thread: Thread-0`, `Runnable`, `Callable result = 42`, `ofPlatform`, `ofVirtual`, nhưng **thứ tự giữa các dòng của t1, t2 có thể thay đổi** giữa các lần chạy. Lý do là sau khi `start()`, việc thread nào được CPU chạy trước là do bộ lập lịch (scheduler) của hệ điều hành quyết định, không phải theo thứ tự dòng code. Riêng dòng `Callable result = 42` luôn in sau khi task chạy xong, vì `f.get()` bắt main thread chờ.

Bảng tóm tắt sau khi đã hiểu:

| Tiêu chí | `Thread` (extends) | `Runnable` | `Callable<V>` |
|---|---|---|---|
| Package | `java.lang` | `java.lang` | `java.util.concurrent` (Java 5) |
| Method cần viết | `run()` | `void run()` | `V call() throws Exception` |
| Trả về kết quả | Không | Không | Có, lấy qua `Future<V>` |
| Ném checked exception ra ngoài | Không | Không | Có |
| Cách chạy | `thread.start()` | `new Thread(r).start()` hoặc `executor.execute/submit` | Chỉ qua `executor.submit` (hoặc bọc trong `FutureTask`) |
| Ảnh hưởng tới kế thừa | Chiếm mất "suất" kế thừa duy nhất của class | Là interface nên class vẫn kế thừa được class khác | Là interface |

**Vì sao nên ưu tiên `Runnable`/`Callable`?**

1. **Tách task khỏi chính sách thực thi (execution policy).** "Chính sách thực thi" là các quyết định như: chạy trên thread nào, tối đa bao nhiêu thread cùng lúc, task xếp hàng ra sao. Khi task là `Runnable`, hôm nay bạn chạy bằng `new Thread`, mai đổi sang thread pool, năm sau đổi sang virtual thread, mà không sửa một dòng logic nghiệp vụ.
2. **Java chỉ cho kế thừa một class.** `extends Thread` dùng mất suất đó, class của bạn không thể kế thừa class nghiệp vụ nào khác.
3. **Tạo platform thread tốn kém.** Mỗi platform thread ánh xạ 1-1 tới một thread của hệ điều hành, và được cấp một vùng stack riêng (kích thước mặc định thường khoảng 1 MB, tùy hệ điều hành và tham số `-Xss`). Tạo và hủy liên tục cho mỗi request là lãng phí, nên người ta tái sử dụng thread qua **thread pool**. Mà thread pool thì nhận `Runnable`/`Callable`, không nhận subclass của `Thread`.

> 💡 **Liên hệ .NET**: `Runnable` tương ứng với delegate `ThreadStart`/`Action`, `Callable<V>` tương ứng `Func<T>`. Còn `Future<V>` giống một `Task<T>` "nghèo nàn": nó chỉ cho bạn chờ kết quả (`get()`) chứ không nối tiếp được (`ContinueWith`). Thứ tương đương `Task<T>` thật sự trong Java là `CompletableFuture` (xem file 3.3).

### 1.3. `start()` vs `run()`

Đây là câu hỏi cơ bản nhưng vẫn có người trả lời sai, vì cả hai đều làm code trong `run()` chạy.

- Khi gọi **`start()`**, JVM yêu cầu hệ điều hành tạo một thread mới. Thread mới đó sẽ gọi `run()`. Trong khi đó thread hiện tại (thread đã gọi `start()`) **đi tiếp ngay dòng tiếp theo**, không chờ. Đây mới là chạy song song.
- Khi gọi **`run()`** trực tiếp, bạn chỉ đang gọi một method Java bình thường **trên thread hiện tại**. Không có thread mới nào được tạo, code chạy tuần tự, không có concurrency gì cả.
- Gọi `start()` **lần thứ hai** trên cùng một object `Thread` sẽ ném `IllegalThreadStateException`. Một thread chỉ được rời trạng thái `NEW` đúng một lần; chạy xong rồi thì không "khởi động lại" được. Muốn chạy lại thì tạo object `Thread` mới (hoặc tốt hơn, dùng thread pool).

```java
Thread t = new Thread(() -> System.out.println("Chạy trên: " + Thread.currentThread().getName()), "worker");
t.run();    // in "Chạy trên: main"   — vẫn là main thread!
t.start();  // in "Chạy trên: worker" — thread mới
t.start();  // IllegalThreadStateException
```

Dòng đầu in ra `main` chính là bằng chứng rõ nhất: gọi `run()` không tạo thread nào.

### 1.4. Muốn `Runnable` có kết quả? Dùng `FutureTask`

Đôi khi bạn có một `Callable` (có kết quả) nhưng lại muốn chạy nó bằng `new Thread`, mà constructor của `Thread` chỉ nhận `Runnable`. Lớp **`FutureTask<V>`** giải quyết việc này: nó **vừa là `Runnable`** (nên đưa cho `Thread` được), **vừa là `Future<V>`** (nên lấy được kết quả).

```java
FutureTask<String> task = new FutureTask<>(() -> "hello from callable");
new Thread(task).start();          // FutureTask là Runnable
System.out.println(task.get());    // FutureTask là Future → in "hello from callable"
```

Điều đáng biết ở mức senior: đây chính là thứ `ExecutorService.submit()` làm bên trong. Khi bạn `submit` một `Callable`, `AbstractExecutorService` gọi `newTaskFor(...)`, method này trả về một `FutureTask` bọc `Callable` của bạn. Pool chạy nó như một `Runnable`, còn bạn cầm phần `Future` để chờ kết quả.

### 1.5. Exception trong thread đi đâu?

**Bài toán**: bạn quen với việc exception "nổi" lên người gọi. Nhưng với thread thì "người gọi" là ai? Thread main đã gọi `start()` rồi đi tiếp từ lâu, nó không đứng đó để bắt exception.

Câu trả lời: exception không được bắt trong `run()` sẽ **làm chết thread đó**, rồi được chuyển cho **`UncaughtExceptionHandler`** của thread. Handler mặc định chỉ in stack trace ra `System.err`. Thread cha **không hề nhận được** exception này.

```java
Thread t = new Thread(() -> { throw new IllegalStateException("boom"); });
t.setUncaughtExceptionHandler((th, ex) ->
        System.err.println("Thread " + th.getName() + " chết vì: " + ex.getMessage()));
t.start();
// Hoặc đặt cho toàn bộ JVM: Thread.setDefaultUncaughtExceptionHandler(...)
```

Kết quả: in ra `Thread Thread-0 chết vì: boom`. Main thread vẫn chạy bình thường như không có gì.

> ⚠️ **Lỗi production kinh điển: task chết im lặng.** Với `executor.submit(...)`, exception **bị "nuốt" vào object `Future`**: `FutureTask` bắt mọi exception và cất vào trong nó, nên `UncaughtExceptionHandler` **không được gọi**, không có log gì cả. Bạn chỉ thấy exception khi gọi `future.get()`, lúc đó nó được bọc trong `ExecutionException`. Nếu bạn `submit` mà không bao giờ `get()`, lỗi biến mất không dấu vết. Ngược lại, với `executor.execute(...)`, exception đi thẳng tới handler như thread thường.

**Khi phỏng vấn, trả lời gọn như sau:** *"`Thread` là luồng thực thi, còn `Runnable` và `Callable` là mô tả công việc; `Callable` khác `Runnable` ở chỗ trả về kết quả và được ném checked exception. Tôi ưu tiên viết task dạng `Runnable`/`Callable` và giao cho `ExecutorService`, để tách công việc khỏi chính sách thực thi và tái sử dụng thread. `start()` mới tạo thread mới, còn gọi `run()` chỉ là gọi method trên thread hiện tại. Một điểm hay gây lỗi production: exception trong task `submit` bị giữ trong `Future`, không ai `get()` thì lỗi mất im lặng."*

---

## Phần 2: Vòng đời thread — 6 trạng thái

### 2.1. Vì sao cần biết trạng thái thread?

Kỹ năng này dùng nhiều nhất khi **đọc thread dump** lúc hệ thống bị treo hoặc chậm. Thread dump là bản chụp toàn bộ thread trong JVM tại một thời điểm, mỗi thread kèm trạng thái và stack. Nếu bạn thấy 200 thread `BLOCKED` cùng chờ một lock, đó là tắc nghẽn lock. Nếu thấy 200 thread `RUNNABLE` ở `socketRead0`, đó là đang chờ một service bên ngoài trả lời chậm. Đọc sai trạng thái thì chẩn đoán sai bệnh.

### 2.2. Sáu trạng thái, giải thích từng cái

Enum `java.lang.Thread.State` có đúng **6** giá trị:

1. **`NEW`**: object `Thread` đã được tạo bằng `new` nhưng chưa gọi `start()`. Lúc này nó chỉ là một object Java bình thường, chưa có thread hệ điều hành nào.
2. **`RUNNABLE`**: thread đang chạy trên CPU, **hoặc** đã sẵn sàng và đang chờ đến lượt được CPU. Java gộp hai tình huống này làm một, vì việc chia CPU là do hệ điều hành quyết định, JVM không theo dõi. Trạng thái này cũng bao gồm thread đang chờ I/O ở mức hệ điều hành (ví dụ đang đọc socket).
3. **`BLOCKED`**: thread muốn **đi vào** một khối `synchronized`, nhưng monitor (khóa) của khối đó đang bị thread khác giữ, nên phải đứng ngoài chờ. `BLOCKED` **chỉ** dành cho tình huống chờ monitor của `synchronized`.
4. **`WAITING`**: thread tự nguyện chờ **vô thời hạn** cho đến khi thread khác làm một việc gì đó (gửi tín hiệu, kết thúc...). Vào trạng thái này khi gọi `Object.wait()`, `Thread.join()`, hoặc `LockSupport.park()`.
5. **`TIMED_WAITING`**: giống `WAITING` nhưng có hẹn giờ, hết giờ thì tự dậy. Vào khi gọi `Thread.sleep(ms)`, `wait(ms)`, `join(ms)`, `LockSupport.parkNanos/parkUntil`.
6. **`TERMINATED`**: `run()` đã kết thúc, dù là chạy xong bình thường hay chết vì exception. Không có đường quay lại.

> 💡 **Hình dung đời thường**: hình dung thread là một nhân viên ngân hàng.
> - `NEW`: mới ký hợp đồng, chưa đi làm ngày nào.
> - `RUNNABLE`: đang ở văn phòng, hoặc đang làm việc, hoặc đang ngồi chờ đến lượt dùng máy tính chung.
> - `BLOCKED`: đứng trước cửa phòng họp đã có người khóa trong, chờ người kia ra để vào.
> - `WAITING`: ngồi chờ sếp gọi, không biết đến bao giờ.
> - `TIMED_WAITING`: đặt báo thức ngủ trưa 30 phút.
> - `TERMINATED`: đã nghỉ việc.

Sơ đồ chuyển trạng thái:

```
                 start()
     NEW ───────────────────▶ RUNNABLE ◀──────────────────────────┐
                               │  ▲   │                           │
     vào synchronized bị chiếm │  │   │ wait()/join()/park()      │
                               ▼  │   ▼                           │
                           BLOCKED  WAITING ── notify/unpark ─────┤
                               ▲      │  (sau wait() phải lấy lại │
                               └──────┘   monitor → BLOCKED)      │
                                       TIMED_WAITING ─ hết giờ ───┘
                               │ (sleep(n)/wait(n)/join(n)/parkNanos)
                               ▼
                           TERMINATED (run() kết thúc)
```

Đọc sơ đồ: mọi thread bắt đầu ở `NEW`, sau `start()` thì sang `RUNNABLE`. Từ `RUNNABLE`, thread có thể rơi vào `BLOCKED` (đụng `synchronized` đang bị giữ), `WAITING` hoặc `TIMED_WAITING` (tự gọi các method chờ), và khi điều kiện được thỏa thì quay lại `RUNNABLE`. Có một đường đặc biệt: thread đang `WAITING` vì `wait()`, khi được `notify`, **không** về thẳng `RUNNABLE` mà phải giành lại monitor trước, nên có thể ghé qua `BLOCKED`. Cuối cùng, khi `run()` kết thúc, thread sang `TERMINATED`.

Bảng tóm tắt:

| Trạng thái | Ý nghĩa | Vào trạng thái này khi |
|---|---|---|
| `NEW` | Đã tạo object, chưa gọi `start()` | `new Thread(...)` |
| `RUNNABLE` | Đang chạy hoặc sẵn sàng chạy, kể cả đang chờ I/O ở mức hệ điều hành | Sau `start()`; khi thoát khỏi BLOCKED/WAITING |
| `BLOCKED` | Chờ để **vào** một monitor `synchronized` đang bị thread khác giữ | Vào `synchronized` mà lock đang bận; hoặc sau `wait()` được notify, chờ lấy lại monitor |
| `WAITING` | Chờ vô thời hạn tới khi thread khác hành động | `Object.wait()`, `Thread.join()`, `LockSupport.park()` |
| `TIMED_WAITING` | Chờ có hẹn giờ | `Thread.sleep(ms)`, `wait(ms)`, `join(ms)`, `LockSupport.parkNanos/parkUntil` |
| `TERMINATED` | `run()` đã kết thúc (bình thường hoặc do exception) | Hết `run()` |

### 2.3. Những điểm hay bị hỏi

1. **Java không có trạng thái "RUNNING" riêng.** `RUNNABLE` gộp cả "đang chạy trên CPU" và "sẵn sàng chạy". Lý do là JVM giao việc chia CPU cho scheduler của hệ điều hành và không biết chính xác ở từng thời điểm thread nào đang chiếm CPU.
2. **Thread đang chờ I/O (đọc socket, gọi HTTP) có trạng thái `RUNNABLE`, không phải `BLOCKED`.** Từ góc nhìn của JVM, thread đang ở trong một lời gọi native và chưa trả về, nên nó vẫn "đang chạy". Khi đọc thread dump mà thấy rất nhiều thread `RUNNABLE` dừng ở `socketRead0` hay `read`, đừng kết luận "CPU đang bận". Thực ra chúng đang chờ mạng.
3. **Thread chờ `ReentrantLock.lock()` có trạng thái `WAITING`, không phải `BLOCKED`.** Đây là câu bẫy rất hay gặp. `ReentrantLock` được viết bằng Java thuần (dựa trên `AbstractQueuedSynchronizer`), và khi phải chờ, nó gọi `LockSupport.park()`. Mà `park()` thì đưa thread vào `WAITING`. `BLOCKED` chỉ xuất hiện với monitor của `synchronized`.
4. **Sau `wait()` được notify, thread có thể qua `BLOCKED`.** Thread gọi `wait()` vào `WAITING`. Khi được `notify`, nó phải giành lại monitor mà nó đã nhả lúc `wait()`. Nếu thread gửi `notify` vẫn còn giữ monitor, thread vừa dậy sẽ `BLOCKED` cho đến khi lấy được.
5. **`TERMINATED` là điểm cuối.** Không có cách nào "restart" một thread đã kết thúc.

### 2.4. Ví dụ quan sát trạng thái

Chương trình sau cố ý đưa một thread đi qua `NEW`, `WAITING`, `BLOCKED`, `TERMINATED`:

```java
public class StateDemo {
    public static void main(String[] args) throws Exception {
        Object lock = new Object();
        Thread t = new Thread(() -> {
            synchronized (lock) {
                try { lock.wait(); }                     // nhả lock và chờ tín hiệu
                catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            }
        });
        System.out.println(t.getState()); // NEW
        t.start();
        Thread.sleep(100);                // cho t kịp chạy tới wait()
        System.out.println(t.getState()); // WAITING (đang wait trên lock)

        synchronized (lock) {
            lock.notify();                // đánh thức t...
            Thread.sleep(100);            // ...nhưng main vẫn đang giữ lock
            System.out.println(t.getState()); // BLOCKED: t đã dậy nhưng chờ lấy lại monitor
        }                                 // main ra khỏi synchronized → nhả lock → t chạy tiếp
        t.join();
        System.out.println(t.getState()); // TERMINATED
    }
}
```

Timeline giữa hai thread, đọc từ trên xuống:

```
 Thời gian   main                                  t
 ─────────   ───────────────────────────────────   ───────────────────────────────
   0 ms      t.getState() → NEW
             t.start()                             (bắt đầu chạy)
                                                   lấy lock
                                                   lock.wait(): nhả lock, ngủ
                                                   → WAITING
  100 ms     t.getState() → WAITING
             lấy lock
             lock.notify()  ─────────────────────▶ được đánh thức, nhưng lock
                                                   đang ở chỗ main → BLOCKED
  200 ms     t.getState() → BLOCKED
             ra khỏi synchronized, nhả lock  ────▶ lấy được lock, wait() return
                                                   ra khỏi synchronized, run() hết
                                                   → TERMINATED
             t.join() trả về
             t.getState() → TERMINATED
```

Điểm mấu chốt nằm ở mốc 100 ms đến 200 ms: `notify()` **không nhả lock**. Thread `t` dậy rồi nhưng vẫn phải đứng chờ ngoài cửa cho tới khi main thoát khỏi khối `synchronized`.

**Khi phỏng vấn, trả lời gọn như sau:** *"Thread có 6 trạng thái: NEW, RUNNABLE, BLOCKED, WAITING, TIMED_WAITING, TERMINATED, và Java không có trạng thái RUNNING riêng. BLOCKED chỉ dành cho thread chờ vào `synchronized`; còn chờ tín hiệu qua `wait`, `join`, `park` là WAITING. Vì thế thread chờ `ReentrantLock` là WAITING, vì bên trong nó dùng `LockSupport.park`. Thread đang chờ I/O socket thì lại là RUNNABLE, điều này quan trọng khi đọc thread dump."*

---

## Phần 3: Daemon thread, priority, thread name

### 3.1. Daemon thread

**Bài toán**: bạn viết một ứng dụng console, trong đó có một thread chạy nền cứ 5 giây gửi "heartbeat" lên server. Hàm `main` làm xong việc chính và kết thúc. Câu hỏi: chương trình có thoát không, khi thread heartbeat vẫn đang chạy vòng lặp vô hạn?

Câu trả lời phụ thuộc vào việc thread heartbeat là **daemon** hay không. Quy tắc của JVM: **JVM thoát khi tất cả thread non-daemon (còn gọi là user thread) đã kết thúc.** Daemon thread là thread "phục vụ nền", không được tính vào điều kiện đó. Còn daemon thread nào đang chạy khi JVM thoát thì bị dừng đột ngột.

> 💡 **Hình dung đời thường**: user thread là **khách hàng** trong quán cà phê, daemon thread là **nhân viên dọn dẹp**. Quán đóng cửa khi khách cuối cùng ra về, không ai chờ nhân viên dọn xong. Nhân viên đang lau dở bàn cũng phải về ngay.

Các quy tắc cần nhớ:

1. **Khi JVM thoát, daemon thread bị dừng ngay lập tức**, không có cơ hội dọn dẹp. Khối `finally` **không được đảm bảo chạy**, buffer chưa ghi xuống đĩa thì mất.
2. **Phải gọi `setDaemon(true)` trước `start()`**. Gọi sau khi thread đã chạy sẽ ném `IllegalThreadStateException`.
3. **Thread mới kế thừa trạng thái daemon của thread tạo ra nó.** Thread tạo từ một daemon thread mặc định cũng là daemon.
4. Một số daemon thread quen thuộc: các thread của GC, thread của JIT compiler, thread `Finalizer`, worker của `ForkJoinPool.commonPool()`. Đặc biệt, **virtual thread luôn là daemon**; gọi `setDaemon(false)` trên virtual thread sẽ ném `IllegalArgumentException`.

```java
Thread daemon = new Thread(() -> {
    try {
        while (true) { System.out.println("heartbeat"); Thread.sleep(500); }
    } catch (InterruptedException ignored) {
    } finally {
        System.out.println("finally"); // KHÔNG được đảm bảo in ra khi JVM thoát
    }
});
daemon.setDaemon(true);
daemon.start();
Thread.sleep(1200); // main kết thúc → không còn user thread → JVM thoát, daemon bị giết
```

**Kết quả chạy**: in khoảng 3 dòng `heartbeat` (ở các mốc 0, 500, 1000 ms), sau đó chương trình kết thúc. Dòng `finally` thường **không** xuất hiện. Nếu bỏ dòng `setDaemon(true)`, chương trình sẽ chạy mãi không dừng, vì thread heartbeat là user thread giữ JVM sống.

> ⚠️ **Lỗi production:** dùng daemon thread để ghi log, flush dữ liệu hay gửi message. Khi ứng dụng tắt, các việc đang dở bị cắt ngang, dữ liệu mất. Nếu cần dọn dẹp lúc tắt, hãy dùng user thread kèm cơ chế dừng có kiểm soát (interrupt, cờ dừng), hoặc đăng ký `Runtime.getRuntime().addShutdownHook(...)`.

> ⚠️ Thread do `Executors.defaultThreadFactory()` tạo ra là **non-daemon**. Nghĩa là mọi pool tạo bằng `Executors.newFixedThreadPool(...)` mà bạn quên `shutdown()` sẽ giữ JVM sống mãi. Đây là lỗi rất hay gặp với ứng dụng console và test: `main` chạy xong mà chương trình không thoát.

### 3.2. Priority

`setPriority(1..10)` cho phép đặt độ ưu tiên của thread, nhưng đó **chỉ là gợi ý** cho scheduler của hệ điều hành. Trên Linux với HotSpot, ở cấu hình mặc định, priority gần như bị bỏ qua. Vì vậy **không bao giờ dựa vào priority để đảm bảo tính đúng đắn** của chương trình (ví dụ "thread A priority cao nên sẽ chạy trước B" là sai). Với virtual thread, priority luôn là `NORM_PRIORITY` và `setPriority` bị bỏ qua.

### 3.3. Đặt tên thread

Khi hệ thống gặp sự cố lúc 2 giờ sáng và bạn mở thread dump, một thread tên `order-processor-1` cho biết ngay nó làm gì, còn `pool-7-thread-3` thì không nói gì cả. Vì vậy hãy luôn đặt tên có ý nghĩa thông qua một `ThreadFactory` (đối tượng mà thread pool dùng để tạo thread mới):

```java
// Java 21: builder tạo factory, tên thread sẽ là order-worker-0, order-worker-1, ...
ThreadFactory factory = Thread.ofPlatform().name("order-worker-", 0).daemon(false).factory();
ExecutorService pool = Executors.newFixedThreadPool(4, factory);
```

Trong Spring, `ThreadPoolTaskExecutor` có sẵn thuộc tính `threadNamePrefix` cho việc này.

**Khi phỏng vấn, trả lời gọn như sau:** *"JVM thoát khi mọi user thread kết thúc; daemon thread không giữ JVM sống và bị dừng đột ngột khi JVM thoát, `finally` không được đảm bảo chạy, nên không dùng daemon cho việc ghi dữ liệu. `setDaemon` phải gọi trước `start()`, và virtual thread luôn là daemon. Ngược lại, thread của `Executors` mặc định là non-daemon, nên quên `shutdown()` thì JVM không thoát. Priority chỉ là gợi ý, không được dựa vào nó cho tính đúng đắn."*

---

## Phần 4: Interrupt — cơ chế hủy hợp tác

### 4.1. Bài toán: làm sao dừng một thread đang chạy?

Người dùng bấm "Hủy" trên màn hình xuất báo cáo, hoặc ứng dụng đang tắt và cần dừng các worker. Bạn có một thread đang chạy giữa chừng. Làm sao bảo nó dừng?

Cách "thô bạo" là giết thread ngay lập tức từ bên ngoài. Java từng có `Thread.stop()` làm việc này, và nó gây ra lỗi nghiêm trọng (xem 4.5). Bài học rút ra: **không có cách an toàn nào để giết một thread từ bên ngoài**, vì người bên ngoài không biết thread đang làm dở việc gì.

Vì thế Java chọn cơ chế **hợp tác** (cooperative cancellation), gọi là **interrupt**: thread A không giết thread B, mà chỉ **"nhờ"** B dừng bằng cách bật một lá cờ của B. B tự kiểm tra cờ đó ở những điểm an toàn và tự quyết định dừng như thế nào (dọn dẹp tài nguyên, rollback, ghi log...).

> 💡 **Hình dung đời thường**: interrupt giống như **gõ cửa phòng** một đồng nghiệp đang làm việc và nói "về thôi". Bạn không lôi họ ra khỏi ghế. Họ nghe thấy, lưu file đang làm, tắt máy rồi mới về. Còn nếu họ đang ngủ gật (đang `sleep`), tiếng gõ cửa sẽ đánh thức họ dậy ngay.

### 4.2. Cơ chế: cờ interrupt và ba method

Mỗi thread có một **cờ interrupt** (interrupt flag), là một giá trị boolean, mặc định `false`. Có ba method thao tác với cờ này:

1. **`t.interrupt()`**: bật cờ interrupt của thread `t` lên `true`. Thêm một hiệu ứng quan trọng: nếu `t` **đang bị chặn** ở `sleep`, `wait`, `join` (hoặc các method chờ có hỗ trợ interrupt khác), `t` sẽ bị đánh thức ngay bằng một `InterruptedException`, **và cờ bị xóa về `false`** ngay lúc ném exception.
2. **`t.isInterrupted()`**: đọc cờ của thread `t`, **không** thay đổi nó.
3. **`Thread.interrupted()`** (method static): đọc cờ của **thread hiện tại** rồi **xóa** nó về `false`. Tên method dễ gây nhầm vì nghe như chỉ hỏi, nhưng thực ra nó có tác dụng phụ.

Điểm "cờ bị xóa khi ném `InterruptedException`" là gốc rễ của lỗi phổ biến nhất trong phần này (xem 4.3).

Timeline khi thread worker đang ngủ thì bị interrupt:

```
 main                                   worker
 ────────────────────────────────────   ─────────────────────────────────────
                                        Thread.sleep(10_000)   cờ = false
                                        (TIMED_WAITING)
 worker.interrupt()  ─────────────────▶ cờ = true
                                        JVM đánh thức worker ngay lập tức,
                                        sleep ném InterruptedException,
                                        đồng thời cờ bị xóa → cờ = false
                                        vào khối catch: quyết định dừng thế nào
```

Bảng tóm tắt:

| API | Tác dụng |
|---|---|
| `t.interrupt()` | Bật cờ interrupt của `t`. Nếu `t` đang chặn ở `sleep/wait/join` (và các method chờ có phản hồi interrupt khác) thì `t` bị đánh thức với `InterruptedException` **và cờ bị xóa** |
| `t.isInterrupted()` | Chỉ đọc cờ, **không** xóa |
| `Thread.interrupted()` (static) | Đọc cờ của thread **hiện tại** rồi **xóa** nó |

**Những thao tác nào phản hồi interrupt?** Không phải mọi chỗ chờ đều bị interrupt đánh thức:

- **Ném `InterruptedException`**: `Thread.sleep`, `Object.wait`, `Thread.join`, `BlockingQueue.put/take`, `Future.get`, `Lock.lockInterruptibly`, `CountDownLatch.await`, và nhiều method chờ khác trong `java.util.concurrent`.
- **Kênh NIO loại `InterruptibleChannel`**: channel bị đóng và thread nhận `ClosedByInterruptException`.
- **`Selector.select()`**: trả về ngay lập tức.
- **Không phản hồi interrupt**: thread đang chờ vào `synchronized`, thread đang chờ `ReentrantLock.lock()` (phải dùng `lockInterruptibly()` nếu muốn), và I/O cổ điển của `java.io` như `InputStream.read` trên socket. Với loại cuối, cách duy nhất để gỡ là đóng socket từ thread khác.

### 4.3. Xử lý `InterruptedException` đúng cách

Vì `InterruptedException` là checked exception, compiler bắt bạn phải xử lý. Phản xạ của nhiều người là `catch` rồi in log. Đó chính là lỗi.

```java
// SAI — "nuốt" interrupt: code phía trên không bao giờ biết đã có yêu cầu dừng
try {
    Thread.sleep(1000);
} catch (InterruptedException e) {
    e.printStackTrace(); // cờ ĐÃ BỊ XÓA lúc exception được ném, thông tin mất hẳn
}
```

**Vì sao sai?** Nhớ lại: lúc `sleep` ném `InterruptedException`, cờ interrupt đã bị xóa về `false`. Exception là dấu vết duy nhất còn lại của yêu cầu dừng. Bạn bắt rồi bỏ đi, nghĩa là xóa luôn dấu vết đó. Giả sử đoạn code trên nằm trong một task chạy trên thread pool, và ứng dụng đang tắt nên pool gọi `shutdownNow()` (gửi interrupt cho mọi worker). Task của bạn nuốt mất tín hiệu, chạy tiếp như không có gì, và ứng dụng không tắt được gọn.

Có hai cách đúng:

```java
// ĐÚNG cách 1: ném tiếp, nếu method của bạn được phép khai báo throws.
// Để người gọi (biết nhiều ngữ cảnh hơn) quyết định.
void doWork() throws InterruptedException {
    Thread.sleep(1000);
}

// ĐÚNG cách 2: khi không thể ném tiếp (ví dụ trong Runnable.run() không có throws),
// hãy khôi phục cờ để code phía trên (vòng lặp của executor chẳng hạn) vẫn thấy.
void doWork2() {
    try {
        Thread.sleep(1000);
    } catch (InterruptedException e) {
        Thread.currentThread().interrupt(); // bật lại cờ
        return;                              // và thoát sớm
    }
}
```

Quy tắc dễ nhớ: **hoặc ném tiếp, hoặc bật lại cờ. Không bao giờ im lặng nuốt.**

### 4.4. Mẫu worker có thể dừng

Đây là mẫu worker chuẩn, kết hợp cả hai cơ chế: kiểm tra cờ ở mỗi vòng lặp (cho trường hợp đang tính toán, không có điểm chờ nào) và bắt `InterruptedException` (cho trường hợp đang chờ ở `take()`).

```java
public class StoppableWorker implements Runnable {
    private final java.util.concurrent.BlockingQueue<String> queue;

    public StoppableWorker(java.util.concurrent.BlockingQueue<String> queue) { this.queue = queue; }

    @Override
    public void run() {
        try {
            // Kiểm tra cờ ở mỗi vòng: cần cho phần việc tính toán không có điểm chờ
            while (!Thread.currentThread().isInterrupted()) {
                String job = queue.take(); // điểm chờ có phản hồi interrupt
                process(job);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt(); // giữ lại trạng thái cho người phía trên
        } finally {
            System.out.println("Dọn dẹp tài nguyên rồi thoát");
        }
    }

    private void process(String job) { /* ... */ }
}
// Bên ngoài: workerThread.interrupt();
// hoặc executor.shutdownNow() — method này gọi interrupt() cho mọi worker của pool.
```

Có hai đường dừng:
1. Worker đang chờ ở `queue.take()` (hàng đợi rỗng). Interrupt làm `take()` ném `InterruptedException`, nhảy vào `catch`, rồi `finally`, rồi thoát.
2. Worker đang chạy `process(job)`. Interrupt chỉ bật cờ. Khi `process` xong, vòng `while` kiểm tra thấy cờ `true`, thoát vòng lặp, chạy `finally`.

### 4.5. Vì sao `Thread.stop()` bị loại bỏ?

`stop()` làm thread đích ném ra một `ThreadDeath` tại **bất kỳ điểm nào** nó đang chạy. Exception này lan ra ngoài, và trên đường đi, thread **nhả mọi monitor đang giữ**. Vấn đề là thread có thể đang ở giữa một thao tác nhiều bước.

Ví dụ: thread đang chuyển tiền, đã trừ 1 triệu ở tài khoản A nhưng chưa kịp cộng vào tài khoản B, thì bị `stop()`. Lock bảo vệ hai tài khoản được nhả ra, và các thread khác giờ nhìn thấy một trạng thái hỏng: 1 triệu biến mất khỏi hệ thống. Không có cách nào để biết dữ liệu nào đã hỏng.

`stop()`, `suspend()`, `resume()` đã bị đánh dấu deprecated từ **Java 1.2**. Từ **Java 20**, `Thread.stop()` ném `UnsupportedOperationException`, tức là không còn dùng được nữa.

> 💡 **Liên hệ .NET**: .NET cũng đi đúng con đường này. `Thread.Abort()` không được hỗ trợ trên .NET Core / .NET 5+ (ném `PlatformNotSupportedException`). Thay vào đó .NET dùng `CancellationToken`, một mô hình hủy hợp tác tường minh: bạn truyền token vào method, method tự kiểm tra `token.IsCancellationRequested` hoặc gọi `ThrowIfCancellationRequested()`. Về ý tưởng, `CancellationToken` chính là "cờ interrupt" nhưng được truyền rõ ràng qua tham số, thay vì gắn ngầm vào thread.

### 4.6. Cờ `volatile` tự chế vs interrupt

Một cách khác hay thấy là tự tạo cờ dừng:

```java
private volatile boolean running = true;   // volatile để thread khác thấy thay đổi (xem file 3.2)
public void stop() { running = false; }
public void run() { while (running) { /* ... */ } }
```

Cách này dùng được cho vòng lặp tính toán thuần. Nhưng nó có một nhược điểm lớn: nếu thread đang ngủ ở `sleep(60_000)` hoặc đang chờ ở `queue.take()`, việc đổi `running = false` **không đánh thức được nó**. Thread sẽ chỉ thấy cờ sau khi tự tỉnh dậy, có thể là một phút sau, hoặc không bao giờ nếu hàng đợi mãi rỗng.

Interrupt làm được cả hai việc: bật cờ và đánh thức thread đang chờ. Hơn nữa, interrupt là "ngôn ngữ chung" mà cả hệ sinh thái dùng: `executor.shutdownNow()` và `future.cancel(true)` đều gửi interrupt. Trong thực tế, người ta thường kết hợp cả hai.

**Khi phỏng vấn, trả lời gọn như sau:** *"Java không cho giết thread an toàn từ bên ngoài, nên interrupt là cơ chế hủy hợp tác: `interrupt()` chỉ bật cờ, và nếu thread đang chặn ở `sleep`, `wait`, `join` thì nó bị đánh thức bằng `InterruptedException`, đồng thời cờ bị xóa. Vì cờ đã bị xóa, khi bắt `InterruptedException` tôi phải ném tiếp hoặc gọi `Thread.currentThread().interrupt()` để khôi phục, không được nuốt. `synchronized`, `ReentrantLock.lock()` và I/O của `java.io` không phản hồi interrupt. `Thread.stop()` bị bỏ vì nó dừng thread ở điểm bất kỳ và nhả lock khi dữ liệu đang dở dang."*

---

## Phần 5: synchronized — monitor, reentrant, object lock vs class lock

### 5.1. Bài toán: race condition với `count++`

Xét một bộ đếm số lệnh đã khớp, được hai thread cùng tăng:

```java
public class MatchCounter {
    private int count = 0;
    public void increment() { count++; }
    public int get() { return count; }

    public static void main(String[] args) throws InterruptedException {
        MatchCounter c = new MatchCounter();
        Runnable task = () -> { for (int i = 0; i < 100_000; i++) c.increment(); };
        Thread t1 = new Thread(task), t2 = new Thread(task);
        t1.start(); t2.start();
        t1.join(); t2.join();
        System.out.println(c.get()); // mong đợi 200000
    }
}
```

**Kết quả chạy**: hầu như mỗi lần chạy ra một số khác nhau, và thường **nhỏ hơn 200000** (ví dụ 137 512, 161 004...). Vì sao?

Vì `count++` trông như một lệnh, nhưng thực ra là **ba bước**: (1) đọc giá trị `count` từ bộ nhớ, (2) cộng thêm 1, (3) ghi kết quả lại. Hai thread có thể xen kẽ giữa các bước đó:

```
 Thời gian   Thread 1                     Thread 2                     count trong bộ nhớ
 ─────────   ──────────────────────────   ──────────────────────────   ──────────────────
    t1       đọc count → 5                                             5
    t2                                    đọc count → 5                5
    t3       cộng 1 → 6                                                5
    t4                                    cộng 1 → 6                   5
    t5       ghi 6                                                     6
    t6                                    ghi 6                        6   ← mất một lần tăng!
```

Hai thread mỗi bên tăng một lần, lẽ ra `count` phải là 7, nhưng kết quả là 6. Một lần tăng bị "ghi đè" mất. Tình huống kết quả phụ thuộc vào thứ tự xen kẽ ngẫu nhiên giữa các thread như thế này gọi là **race condition** (điều kiện tranh chấp). Đoạn code truy cập dữ liệu chung mà phải chạy trọn vẹn không bị xen ngang (ở đây là `count++`) gọi là **critical section** (vùng găng).

> 💡 **Hình dung đời thường**: hai thủ quỹ cùng cập nhật một cuốn sổ ghi số dư. Cả hai cùng nhìn thấy "5 triệu", mỗi người nhận 1 triệu tiền nộp, mỗi người tự tính "6 triệu" và ghi đè lên sổ. Cuối ngày sổ ghi 6 triệu, trong khi két có 7 triệu.

### 5.2. Ý tưởng: chỉ cho một thread vào một lúc

Giải pháp là đặt một **ổ khóa** trước critical section: thread nào muốn vào phải cầm được chìa khóa; trong lúc nó đang ở trong, các thread khác phải đứng ngoài chờ. Trong Java, cách đơn giản nhất là từ khóa `synchronized`:

```java
public synchronized void increment() { count++; }
public synchronized int get() { return count; }
```

Giờ chạy lại luôn ra đúng 200000. Timeline trở thành:

```
 Thread 1                                   Thread 2
 ────────────────────────────────────────   ────────────────────────────────────────
 lấy lock (lock đang trống → thành công)
 đọc 5, cộng 1, ghi 6                       muốn lấy lock → đang bị T1 giữ → BLOCKED
 nhả lock  ───────────────────────────────▶ được đánh thức, lấy lock
                                            đọc 6, cộng 1, ghi 7
                                            nhả lock
```

### 5.3. Cơ chế: monitor là gì

Ổ khóa mà `synchronized` dùng gọi là **monitor** (còn gọi là **intrinsic lock**, "khóa nội tại"). Điểm đặc biệt của Java: **mọi object đều có sẵn một monitor gắn với nó**. Vì thế bạn có thể `synchronized` trên bất kỳ object nào.

> 💡 **Hình dung đời thường**: mỗi object giống một **phòng có một chìa khóa duy nhất treo ở cửa**. `synchronized (obj)` nghĩa là "lấy chìa khóa phòng `obj`, vào trong, khóa cửa lại". Ai đến sau thấy chìa không còn thì đứng xếp hàng ngoài cửa (trạng thái `BLOCKED`). Ra khỏi phòng thì treo chìa lại.

`synchronized` đảm bảo **hai** điều, và cả hai đều quan trọng:

1. **Mutual exclusion (loại trừ lẫn nhau)**: tại một thời điểm, chỉ một thread giữ được monitor của một object. Đây là điều mọi người đều biết.
2. **Visibility (khả năng nhìn thấy)**: mọi thay đổi mà thread A làm **trước khi nhả** monitor M sẽ được **nhìn thấy** bởi thread B **sau khi B lấy** monitor M. Thuật ngữ chính thức là "unlock M **happens-before** lock M tiếp theo". Điều này tồn tại vì CPU hiện đại có cache riêng cho từng core và compiler được phép sắp xếp lại lệnh; không có đồng bộ thì thread B có thể đọc mãi giá trị cũ. Chi tiết ở file 3.2 (Java Memory Model).

Điểm thứ hai giải thích vì sao trong ví dụ trên **getter `get()` cũng phải `synchronized`**: không phải để ngăn hai thread cùng đọc, mà để đảm bảo thread đọc nhìn thấy giá trị mới nhất.

### 5.4. Ba cách viết `synchronized` và lock nằm ở đâu

```java
public class Counter {
    private int count;
    private final Object lock = new Object(); // lock riêng tư — best practice

    public synchronized void incA() { count++; }      // lock trên `this`

    public void incB() {
        synchronized (this) { count++; }              // tương đương incA
    }

    public void incC() {
        synchronized (lock) { count++; }              // lock trên object riêng — KHÔNG loại trừ với incA/incB!
    }

    public static synchronized void staticMethod() {} // lock trên Counter.class
}
```

Điều quan trọng nhất cần thấy ở đây: **hai đoạn code chỉ loại trừ lẫn nhau nếu chúng `synchronized` trên cùng một object**. `incA` và `incB` cùng dùng `this` nên loại trừ nhau. Nhưng `incC` dùng `lock`, một object khác, nên một thread chạy `incA` và một thread chạy `incC` có thể cùng sửa `count` một lúc, race condition quay lại.

**Ở mức bytecode** (câu hỏi senior):
- **Khối `synchronized`** được compiler dịch thành hai lệnh `monitorenter` và `monitorexit`. Compiler còn sinh thêm một `monitorexit` thứ hai trong exception handler, để lock vẫn được nhả khi có exception xảy ra trong khối. Nhờ vậy bạn không bao giờ "quên nhả lock" với `synchronized`.
- **Method `synchronized`** không có `monitorenter` trong thân. Thay vào đó method được đánh cờ `ACC_SYNCHRONIZED`, và JVM tự lấy/nhả monitor khi vào/ra method.

### 5.5. Object lock vs Class lock

Có hai "loại" lock tùy vào object được dùng làm khóa:

- **Object lock**: khóa trên một instance cụ thể. Đây là lock của method `synchronized` thường, của `synchronized(this)` và `synchronized(obj)`. Hai thread làm việc trên **hai instance khác nhau** thì cầm hai chìa khác nhau, chạy song song được.
- **Class lock**: khóa trên object `Class` của class đó, ví dụ `Counter.class`. Đây là lock của method `static synchronized` và `synchronized(Counter.class)`. Vì mỗi class chỉ có một object `Class` (trên mỗi ClassLoader), mọi thread dùng class lock đều loại trừ nhau, bất kể instance nào.

**Câu bẫy:** Thread 1 gọi `instance.syncInstanceMethod()`, Thread 2 gọi `Counter.staticSyncMethod()`. Hai thread có chặn nhau không? **Không.** Hai method dùng hai lock khác nhau (`this` và `Counter.class`), nên chạy song song được. Hệ quả nguy hiểm: nếu cả hai method cùng sửa một field `static`, sẽ có race condition dù cả hai đều "có `synchronized`".

| | Object lock | Class lock |
|---|---|---|
| Cú pháp | Method `synchronized` thường, `synchronized(this)`, `synchronized(obj)` | Method `static synchronized`, `synchronized(Counter.class)` |
| Khóa trên | Một instance cụ thể | Object `Class` duy nhất (trên mỗi ClassLoader) |
| Hai thread, hai instance khác nhau | Chạy song song được | Loại trừ nhau |

### 5.6. Reentrancy

**Bài toán**: một thread đang giữ lock của `this`, và bên trong nó lại gọi một method `synchronized` khác cũng trên `this`. Nếu lock "ngây thơ", thread sẽ thấy lock đang bị giữ (bởi chính nó!) và đứng chờ mãi, tức là tự deadlock với chính mình.

Intrinsic lock của Java là **reentrant** (vào lại được): thread đang giữ lock có thể vào lại các khối `synchronized` khác trên cùng lock mà không bị chặn. Cơ chế: JVM ghi nhớ **ai đang giữ lock** (owner) và **đã vào bao nhiêu lần** (recursion count). Mỗi lần vào, count tăng 1; mỗi lần ra, count giảm 1; khi count về 0 thì lock mới thực sự được nhả.

```java
public class Parent {
    public synchronized void doSomething() { System.out.println("Parent"); }
}
public class Child extends Parent {
    @Override
    public synchronized void doSomething() {
        System.out.println("Child");
        super.doSomething(); // cùng lock `this` → nếu không reentrant sẽ tự deadlock
    }
}
```

`new Child().doSomething()` in ra `Child` rồi `Parent`. Khi gọi `super.doSomething()`, thread đã giữ lock của `this` (count = 1), method cha lại yêu cầu lock của cùng `this`, JVM thấy owner chính là thread hiện tại nên cho vào luôn (count = 2).

> 💡 **Liên hệ .NET**: `lock` của C# cũng reentrant. `ReentrantLock` của Java (file 3.2) cũng vậy, đúng như tên gọi.

### 5.7. Best practices với synchronized

1. **Lock trên một `private final Object`**, không lock trên `this` của một class public. Lý do: `this` là object mà code bên ngoài cũng cầm được, và họ có thể `synchronized(yourObject)` vì lý do riêng, gây tranh chấp hoặc deadlock mà bạn không kiểm soát. Tránh tuyệt đối lock trên:
   - **String literal**: chuỗi literal được intern, tức là toàn JVM dùng chung một object cho cùng nội dung. `synchronized ("LOCK")` của bạn có thể trùng với một thư viện nào đó.
   - **`Integer`/`Boolean`**: các giá trị nhỏ được cache và dùng chung toàn JVM.
   - **Field có thể bị gán lại**: nếu field trỏ sang object khác, các thread sẽ khóa trên các object khác nhau và không còn loại trừ nhau.
2. **Giữ critical section ngắn.** Không gọi I/O, network, hay **alien method** bên trong lock. "Alien method" là method mà bạn không kiểm soát nội dung, như callback hay listener do người khác truyền vào; nó có thể chạy lâu, hoặc tự lấy một lock khác và gây deadlock.
3. **Mọi truy cập (cả đọc lẫn ghi) vào state chia sẻ phải dùng cùng một lock.** Chỉ đồng bộ phần ghi mà phần đọc không đồng bộ thì thread đọc có thể thấy giá trị cũ (vấn đề visibility ở 5.3).
4. **`synchronized` có giới hạn**: không đặt timeout được, không interrupt được khi đang chờ, không fair (không đảm bảo ai đến trước vào trước). Khi cần những thứ đó, dùng `ReentrantLock` (file 3.2).

### 5.8. Tối ưu lock của HotSpot (biết để trả lời senior)

Lấy và nhả lock nghe có vẻ tốn kém, nhưng HotSpot có nhiều tối ưu để trường hợp phổ biến (không có tranh chấp) gần như miễn phí:

- **Object header / mark word**: mỗi object trên heap có một phần header, trong đó có một word gọi là "mark word". Trạng thái lock của object được lưu ở đây.
- **Thin lock (lightweight locking)**: khi không có tranh chấp (chỉ một thread dùng lock tại một thời điểm), JVM chỉ cần một thao tác CAS (compare-and-swap, so sánh và hoán đổi nguyên tử ở mức CPU) lên mark word. Không cần nhờ hệ điều hành.
- **Inflated lock (heavyweight, `ObjectMonitor`)**: khi có tranh chấp thật, hoặc khi có thread gọi `wait()`, lock được "phình ra" thành một cấu trúc `ObjectMonitor` có entry list (hàng chờ vào) và wait set (tập thread đang `wait`). Thread phải chờ thì bị park ở mức hệ điều hành, tốn kém hơn nhiều.
- **Biased locking**: đã bị deprecated và **tắt mặc định từ JDK 15** (JEP 374), sau đó bị gỡ bỏ hẳn. Đừng nói "JVM dùng biased locking" như kiến thức hiện hành.
- **Lock elision và lock coarsening**: JIT có thể bỏ hẳn lock nếu escape analysis chứng minh object không bao giờ thoát ra khỏi một thread (không ai khác cầm được thì cần gì khóa). JIT cũng có thể gộp nhiều lần lock/unlock liên tiếp trên cùng object thành một.
- **Virtual threads (Java 21–23)**: khi virtual thread chặn bên trong `synchronized`, nó bị **pin** (dính chặt) vào carrier thread, làm mất lợi thế của virtual thread. Từ **JDK 24** (JEP 491), vấn đề này đã được giải quyết. Chi tiết ở file 3.4.

**Khi phỏng vấn, trả lời gọn như sau:** *"Mọi object Java có một monitor; `synchronized` lấy monitor đó, nên đảm bảo chỉ một thread vào critical section, và còn đảm bảo visibility: thay đổi trước khi nhả lock được thread lấy lock sau nhìn thấy. Vì vậy getter cũng phải đồng bộ. Lock này reentrant, nên một method synchronized gọi method synchronized khác trên cùng object không tự deadlock. Instance method lock trên `this`, static method lock trên object `Class`, hai lock khác nhau nên không chặn nhau. Tôi luôn lock trên một `private final Object` và giữ critical section ngắn."*

---

## Phần 6: wait / notify / notifyAll

### 6.1. Bài toán: chờ đến khi điều kiện thỏa mãn

Hệ thống có một hàng đợi lệnh giới hạn 100 phần tử. Thread **producer** (nhận lệnh từ API) bỏ lệnh vào hàng đợi; thread **consumer** (gửi lệnh ra sàn) lấy lệnh ra xử lý. Hai tình huống cần xử lý:
- Hàng đợi **rỗng**: consumer phải chờ đến khi có lệnh.
- Hàng đợi **đầy**: producer phải chờ đến khi có chỗ trống.

Cách ngây thơ là cho thread "hỏi liên tục" (busy-waiting):

```java
while (queue.isEmpty()) { /* quay vòng hỏi mãi */ }
```

Cách này đốt 100% một core CPU chỉ để hỏi "có chưa? có chưa?". Ta cần một cơ chế để thread **ngủ** cho đến khi có người báo "điều kiện có thể đã thay đổi, dậy kiểm tra đi". Đó là `wait()` và `notify()`.

> 💡 **Hình dung đời thường**: một quầy phát đồ ăn chỉ có một nhân viên đứng trong (monitor). Khách đến lấy món mà món chưa xong (điều kiện chưa thỏa) thì **ra ghế chờ ngồi** (`wait()`), nhường quầy cho người khác. Khi bếp đặt món mới lên quầy, nhân viên **gọi loa** (`notify`/`notifyAll`). Khách nghe loa thì đứng dậy, **xếp hàng lại để vào quầy** (giành lại monitor), rồi **kiểm tra lại** xem có phải món của mình không. Nếu không phải thì lại ra ghế ngồi.

### 6.2. Cơ chế từng bước

1. `wait()`, `notify()`, `notifyAll()` là method của **`Object`**, không phải của `Thread`. Lý do: chúng thao tác trên monitor, mà monitor gắn với object.
2. **Phải gọi khi đang giữ monitor của chính object đó** (tức là đang ở trong `synchronized (obj)`), nếu không sẽ ném `IllegalMonitorStateException`.
3. Khi gọi `obj.wait()`, thread làm **ba việc cùng lúc**: nhả monitor của `obj`, vào **wait set** (danh sách các thread đang chờ trên `obj`), và chuyển sang trạng thái `WAITING`. Việc nhả monitor rất quan trọng: nhờ đó thread khác mới vào được để thay đổi điều kiện.
4. Khi gọi `obj.notify()`, JVM đánh thức **một** thread bất kỳ trong wait set (không xác định được thread nào). `obj.notifyAll()` đánh thức **tất cả**.
5. Thread gọi `notify` **không nhả lock ngay**. Nó vẫn giữ monitor cho đến khi ra khỏi khối `synchronized`.
6. Thread được đánh thức phải **giành lại monitor** trước khi `wait()` trả về. Trong lúc chờ giành lại, nó có thể ở trạng thái `BLOCKED`.
7. **Spurious wakeup** (thức dậy giả): JLS cho phép một thread đang `wait()` tự thức dậy mà không có ai `notify`. Hiếm, nhưng có thật. Vì vậy **luôn kiểm tra điều kiện trong vòng `while`, không dùng `if`**.

**Vì sao Java bắt phải giữ lock khi gọi `wait`/`notify`?** Để tránh một race condition gọi là **lost wakeup** (tín hiệu đánh thức bị mất). Giả sử không cần lock:

```
 Consumer                                    Producer
 ─────────────────────────────────────────   ─────────────────────────────────────────
 kiểm tra: queue rỗng → quyết định chờ
                                             thêm 1 phần tử vào queue
                                             notify()  → wait set đang trống,
                                                         tín hiệu rơi vào khoảng không
 wait()  → ngủ                               (không ai notify nữa)
 → ngủ mãi dù queue đã có phần tử
```

Khoảng hở giữa "kiểm tra điều kiện" và "bắt đầu chờ" là nơi tín hiệu bị mất. Bắt buộc giữ lock khiến "kiểm tra điều kiện và bắt đầu chờ" trở thành một khối không bị xen ngang, vì producer không thể `notify` khi consumer chưa nhả lock bằng `wait()`.

### 6.3. Bounded buffer kinh điển với wait/notifyAll

```java
import java.util.ArrayDeque;
import java.util.Deque;

public class BoundedBuffer<T> {
    private final Deque<T> items = new ArrayDeque<>();
    private final int capacity;

    public BoundedBuffer(int capacity) { this.capacity = capacity; }

    public synchronized void put(T item) throws InterruptedException {
        while (items.size() == capacity) { // WHILE, không phải IF
            wait();                        // nhả lock, ngủ chờ có chỗ trống
        }
        items.addLast(item);
        notifyAll();                       // báo cho consumer (và cả producer khác)
    }

    public synchronized T take() throws InterruptedException {
        while (items.isEmpty()) {
            wait();                        // nhả lock, ngủ chờ có hàng
        }
        T item = items.removeFirst();
        notifyAll();                       // báo cho producer đang chờ chỗ trống
        return item;
    }
}
```

Timeline với buffer dung lượng 1, một producer P và một consumer C:

```
 Consumer C                                  Producer P                     buffer
 ─────────────────────────────────────────   ─────────────────────────────  ──────
 take(): lấy lock                                                           []
 buffer rỗng → wait(): nhả lock, ngủ
                                             put("L1"): lấy lock
                                             buffer chưa đầy → thêm L1      [L1]
                                             notifyAll()  ── đánh thức C
 dậy, chờ lấy lại lock (BLOCKED)             ra khỏi put(): nhả lock
 lấy được lock, wait() trả về
 vòng while kiểm tra lại: không rỗng → thoát
 lấy L1 ra                                                                  []
 notifyAll(), nhả lock, trả về "L1"
```

### 6.4. Vì sao `while` chứ không phải `if`?

Có ba lý do khiến điều kiện có thể **vẫn chưa thỏa** khi thread thức dậy:

1. **Spurious wakeup**: thread dậy mà không ai gọi `notify`. JLS cho phép điều này.
2. **Bị thread khác "cướp" mất**: với `notifyAll`, hai consumer C1, C2 cùng dậy. C1 giành được lock trước, lấy phần tử duy nhất. Đến lượt C2 giành được lock thì buffer đã rỗng lại. Nếu dùng `if`, C2 sẽ đi tiếp và gọi `removeFirst()` trên buffer rỗng, ném `NoSuchElementException`.
3. **Được đánh thức vì một điều kiện khác**: producer và consumer chờ chung một wait set. Một consumer có thể bị đánh thức bởi `notifyAll` của một consumer khác (vốn để gọi producer).

`while` đảm bảo: sau khi giành lại lock, thread **kiểm tra lại** điều kiện, chưa thỏa thì ngủ tiếp.

### 6.5. `notify()` vs `notifyAll()` — khi nào `notify` gây treo

Trong bounded buffer trên, producer và consumer **chờ trên cùng một wait set** nhưng với **điều kiện khác nhau** (producer chờ "không đầy", consumer chờ "không rỗng"). Nếu thay `notifyAll()` bằng `notify()`, có thể xảy ra kịch bản sau (buffer dung lượng 1, hai consumer C1, C2, một producer P):

```
 Bước  Diễn biến                                                wait set     buffer
 ────  ───────────────────────────────────────────────────────  ───────────  ──────
  1    C1 take(): rỗng → wait                                   {C1}         []
  2    C2 take(): rỗng → wait                                   {C1,C2}      []
  3    P put(A): thêm A, notify() → đánh thức C1               {C2}         [A]
  4    P put(B): đầy → wait                                     {C2,P}       [A]
  5    C1 dậy, lấy A, notify() → JVM chọn ĐÁNH THỨC C2         {P}          []
       (lẽ ra phải đánh thức P!)
  6    C2 dậy, while kiểm tra: rỗng → wait lại                  {P,C2}       []
  7    C1 take() lần nữa: rỗng → wait                           {P,C2,C1}    []
       → Cả ba đều đang chờ, không ai còn để notify. TREO VĨNH VIỄN.
```

Ở bước 5, tín hiệu duy nhất bị dùng để đánh thức nhầm một thread không thể tiến lên được. Hiện tượng này là một dạng **lost wakeup** (mất tín hiệu đánh thức).

**Quy tắc**: chỉ dùng `notify()` khi thỏa **cả hai** điều kiện:
1. Mọi thread đang chờ đều chờ **cùng một điều kiện** (uniform waiters).
2. Mỗi lần notify chỉ cho phép **đúng một** thread tiến lên (one-in, one-out).

Không chắc thì dùng `notifyAll()`. Nó tốn hơn một chút (đánh thức nhiều thread mà phần lớn sẽ ngủ lại), nhưng an toàn.

**Giải pháp tốt hơn**: dùng `ReentrantLock` với **hai `Condition` riêng** (`notFull` cho producer, `notEmpty` cho consumer). Khi đó `signal()` đánh thức đúng nhóm cần đánh thức (file 3.2). Còn trong code production, đừng tự viết: **dùng luôn `ArrayBlockingQueue`** hoặc `LinkedBlockingQueue`.

### 6.6. So sánh sleep / wait / yield / join

Bốn method này hay bị hỏi gộp vì đều làm thread "dừng lại", nhưng bản chất rất khác:

- **`Thread.sleep(ms)`**: ngủ một khoảng thời gian. **Không nhả lock** đang giữ. Không cần giữ lock để gọi.
- **`obj.wait()`**: chờ tín hiệu trên `obj`. **Phải giữ** monitor của `obj` và **nhả nó** trong lúc chờ (chỉ nhả monitor của `obj`, các lock khác vẫn giữ).
- **`Thread.yield()`**: gợi ý cho scheduler "tôi sẵn sàng nhường CPU cho thread khác". Chỉ là gợi ý, có thể bị bỏ qua. Thread vẫn ở `RUNNABLE`. Hầu như không dùng trong code ứng dụng.
- **`t.join()`**: chờ thread `t` chạy xong. Bên trong, `join` được hiện thực bằng `wait` trên chính object `Thread` `t` (khi thread kết thúc, JVM gọi `notifyAll` trên nó).

| | `Thread.sleep(ms)` | `obj.wait()` | `Thread.yield()` | `t.join()` |
|---|---|---|---|---|
| Thuộc class | `Thread` (static) | `Object` | `Thread` (static) | `Thread` |
| Cần giữ lock để gọi? | Không | Có (monitor của `obj`) | Không | Không |
| Nhả lock đang giữ? | **Không** | **Có**, chỉ monitor của `obj` | Không | Không (bên trong `wait` trên chính object `Thread`) |
| Thức dậy khi | Hết giờ hoặc bị interrupt | `notify`/`notifyAll`, interrupt, hết timeout, spurious wakeup | Không áp dụng | Thread `t` kết thúc |
| Trạng thái trong lúc chờ | `TIMED_WAITING` | `WAITING` hoặc `TIMED_WAITING` | `RUNNABLE` | `WAITING` hoặc `TIMED_WAITING` |

> ⚠️ **Bẫy**: gọi `sleep()` bên trong `synchronized` vẫn **giữ nguyên lock**. Mọi thread khác cần lock đó sẽ `BLOCKED` suốt thời gian sleep. Một `sleep(5000)` "cho chắc ăn" trong `synchronized` có thể làm cả hệ thống đứng 5 giây.

> 💡 **Liên hệ .NET**: `wait/notify/notifyAll` tương ứng với `Monitor.Wait/Pulse/PulseAll` trong C#, cùng ngữ nghĩa và cũng bắt buộc giữ lock. Trong .NET hiện đại bạn cũng hiếm khi dùng trực tiếp mà dùng `BlockingCollection<T>` hay `Channel<T>`.

**Khi phỏng vấn, trả lời gọn như sau:** *"`wait()` nhả monitor và cho thread ngủ trong wait set đến khi được `notify`; thức dậy rồi phải giành lại monitor mới chạy tiếp. Phải giữ lock khi gọi, để việc kiểm tra điều kiện và bắt đầu chờ không bị xen ngang, tránh mất tín hiệu. Luôn kiểm tra điều kiện trong `while` vì có spurious wakeup và vì thread khác có thể giành mất trước. `notify` chỉ an toàn khi mọi thread chờ cùng một điều kiện; nếu producer và consumer chung wait set thì dùng `notifyAll`, hoặc tốt hơn là `Condition` riêng hay đơn giản dùng `BlockingQueue`."*

---

## Phần 7: Deadlock, livelock, starvation

### 7.1. Deadlock

#### Bài toán

Hệ thống chuyển tiền: thread T1 chuyển từ tài khoản A sang B, thread T2 cùng lúc chuyển từ B sang A. Mỗi thread khóa tài khoản nguồn trước, rồi khóa tài khoản đích. Đây là đoạn code tối giản tái hiện tình huống đó:

```java
public class DeadlockDemo {
    private static final Object A = new Object();
    private static final Object B = new Object();

    public static void main(String[] args) {
        new Thread(() -> {
            synchronized (A) {
                sleep(50);                                            // tăng xác suất xen kẽ
                synchronized (B) { System.out.println("T1 xong"); } // chờ B mãi
            }
        }, "T1").start();

        new Thread(() -> {
            synchronized (B) {
                sleep(50);
                synchronized (A) { System.out.println("T2 xong"); } // chờ A mãi
            }
        }, "T2").start();
    }

    static void sleep(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    }
}
```

**Kết quả chạy**: không in gì cả, và chương trình **không bao giờ kết thúc**. Timeline:

```
 Thời gian   T1                                  T2
 ─────────   ─────────────────────────────────   ─────────────────────────────────
   0 ms      lấy lock A ✓                         lấy lock B ✓
             sleep(50)                            sleep(50)
  50 ms      muốn lấy lock B                      muốn lấy lock A
             → B đang ở chỗ T2 → BLOCKED          → A đang ở chỗ T1 → BLOCKED
   ...       chờ T2 nhả B...                      chờ T1 nhả A...
   mãi mãi   (T1 không nhả A vì chưa xong việc)   (T2 không nhả B vì chưa xong việc)

              T1 ──giữ──▶ A ◀──chờ── T2
              T1 ──chờ──▶ B ◀──giữ── T2       ← vòng tròn chờ đợi
```

Đây là **deadlock** (khóa chết): hai (hoặc nhiều) thread chờ nhau vĩnh viễn, mỗi thread giữ một tài nguyên mà thread kia cần.

> 💡 **Hình dung đời thường**: hai xe ô tô gặp nhau trên một cây cầu hẹp chỉ đủ một làn. Xe nào cũng đã lên được nửa cầu (giữ một nửa tài nguyên), xe nào cũng cần nửa còn lại để đi tiếp, và không xe nào chịu lùi. Hai xe đứng đó mãi.

#### Bốn điều kiện Coffman

Deadlock chỉ xảy ra khi **cả bốn** điều kiện sau cùng đúng (gọi là điều kiện Coffman). Phá được **một** điều kiện bất kỳ là deadlock không thể xảy ra:

1. **Mutual exclusion (loại trừ lẫn nhau)**: tài nguyên không chia sẻ được, mỗi lúc chỉ một thread giữ. Cách phá: dùng cấu trúc dữ liệu lock-free hoặc immutable, hoặc dùng read lock để nhiều thread đọc cùng lúc.
2. **Hold and wait (giữ và chờ)**: thread giữ một lock trong khi chờ lock khác. Cách phá: lấy tất cả lock cần thiết trong một lần, hoặc không lấy được thì nhả hết rồi thử lại.
3. **No preemption (không thể giành lại)**: không ai có thể giật lock ra khỏi tay thread đang giữ. Cách phá: dùng `tryLock(timeout)`, chờ quá lâu thì tự nhả lock đang giữ.
4. **Circular wait (chờ vòng tròn)**: có một chuỗi thread chờ nhau thành vòng (T1 chờ T2, T2 chờ T1). Cách phá: **lock ordering**, tức là mọi thread luôn lấy lock theo một thứ tự toàn cục thống nhất. Đây là cách phổ biến và hiệu quả nhất.

| Điều kiện | Ý nghĩa | Cách phá |
|---|---|---|
| Mutual exclusion | Tài nguyên không chia sẻ được | Dùng cấu trúc lock-free/immutable, hoặc read lock dùng chung |
| Hold and wait | Giữ một lock trong khi chờ lock khác | Lấy tất cả lock một lần, hoặc nhả hết rồi thử lại |
| No preemption | Không thể giành lock từ thread khác | `tryLock(timeout)`: không lấy được thì tự nhả |
| Circular wait | Có chuỗi chờ thành vòng tròn | **Lock ordering**: luôn lấy lock theo một thứ tự toàn cục |

#### Cách 1: Lock ordering (bài chuyển tiền trong "Java Concurrency in Practice")

Ý tưởng: thay vì "khóa nguồn trước, đích sau" (thứ tự phụ thuộc vào hướng chuyển), ta khóa theo một thứ tự **không phụ thuộc** hướng chuyển, ví dụ **id nhỏ hơn khóa trước**.

```java
public class Account {
    private final long id;
    private long balance;
    public Account(long id, long balance) { this.id = id; this.balance = balance; }

    // Luôn lock tài khoản có id nhỏ hơn trước → không bao giờ có vòng tròn
    public static void transfer(Account from, Account to, long amount) {
        Account first  = from.id < to.id ? from : to;
        Account second = from.id < to.id ? to : from;
        synchronized (first) {
            synchronized (second) {
                if (from.balance < amount) throw new IllegalStateException("Không đủ tiền");
                from.balance -= amount;
                to.balance += amount;
            }
        }
    }
}
```

Giờ T1 chuyển A(id=1) sang B(id=2), T2 chuyển B sang A. **Cả hai** đều khóa A trước rồi mới B. Timeline:

```
 T1 (A→B)                                   T2 (B→A)
 ─────────────────────────────────────────  ─────────────────────────────────────────
 first = A, second = B                      first = A, second = B   (cùng thứ tự!)
 lấy lock A ✓                               muốn lấy lock A → BLOCKED (chưa giữ gì cả)
 lấy lock B ✓
 chuyển tiền, nhả B, nhả A  ──────────────▶ lấy lock A ✓, lấy lock B ✓, chuyển tiền
```

T2 bị chặn ngay ở lock đầu tiên khi **chưa giữ lock nào**, nên không có "giữ và chờ" theo vòng tròn.

> Nếu object không có id duy nhất, có thể dùng `System.identityHashCode(obj)` để làm thứ tự, kèm một "tie-breaking lock" (khóa phân xử) dùng khi hai hash trùng nhau. Đây là cách được trình bày trong JCIP.

#### Cách 2: `tryLock` với timeout (phá "no preemption")

```java
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;

boolean transfer(ReentrantLock l1, ReentrantLock l2) throws InterruptedException {
    while (true) {
        if (l1.tryLock(100, TimeUnit.MILLISECONDS)) {        // thử lấy l1, chờ tối đa 100ms
            try {
                if (l2.tryLock(100, TimeUnit.MILLISECONDS)) { // thử lấy l2
                    try {
                        /* làm việc */ return true;
                    } finally { l2.unlock(); }
                }
                // không lấy được l2 → ra khỏi try, finally nhả l1
            } finally { l1.unlock(); }
        }
        // Ngủ một khoảng NGẪU NHIÊN để tránh livelock (hai thread cùng thử lại đồng nhịp)
        Thread.sleep(java.util.concurrent.ThreadLocalRandom.current().nextInt(10, 50));
    }
}
```

Thread không lấy được lock thứ hai trong 100 ms sẽ **tự nhả lock thứ nhất**, tạo cơ hội cho thread kia đi tiếp. Khoảng ngủ ngẫu nhiên rất quan trọng, lý do ở mục 7.2.

#### Phát hiện deadlock

- **Thread dump**: chạy `jstack <pid>` hoặc `jcmd <pid> Thread.print`. Nếu có deadlock, cuối output sẽ có mục `Found one Java-level deadlock:` liệt kê thread nào giữ lock nào, chờ lock nào.
- **Công cụ GUI**: JConsole, VisualVM, JMC đều có nút "Detect Deadlock".
- **Bằng code**: `ManagementFactory.getThreadMXBean().findDeadlockedThreads()` phát hiện cả deadlock trên monitor lẫn trên **ownable synchronizer** (các lock kiểu `ReentrantLock`). Method cũ `findMonitorDeadlockedThreads()` chỉ phát hiện deadlock trên monitor.

```java
import java.lang.management.*;

ThreadMXBean mx = ManagementFactory.getThreadMXBean();
long[] ids = mx.findDeadlockedThreads();     // null nếu không có deadlock
if (ids != null) {
    for (ThreadInfo info : mx.getThreadInfo(ids, true, true)) {
        System.err.println(info); // in tên thread, lock đang chờ, ai đang giữ lock đó
    }
}
```

> ⚠️ JVM **không tự phá** deadlock giữa các Java thread. Điều này khác với database: DB có bộ phát hiện deadlock, chọn một transaction làm "nạn nhân" (victim) để rollback, giải phóng cho các transaction khác. JVM chỉ có công cụ để *phát hiện*. Khi đã deadlock, cách duy nhất là restart ứng dụng. Vì thế phải phòng tránh ngay từ thiết kế.

#### Những deadlock ẩn trong thực tế

Deadlock trên production hiếm khi trông rõ ràng như ví dụ A/B. Các dạng hay gặp:

1. **Gọi alien method trong lock**: bạn giữ lock rồi gọi một listener/callback do người khác viết. Callback đó lại lấy một lock khác, trong khi một thread khác đang giữ lock đó và chờ lock của bạn.
2. **Thread-starvation deadlock trong thread pool**: một task trong pool `submit` một task con vào **cùng pool** rồi `get()` chờ kết quả. Nếu pool có N thread và cả N thread đều đang là task cha chờ task con, thì các task con nằm trong hàng đợi không có thread nào để chạy. Treo vĩnh viễn. Đặc biệt dễ gặp với pool nhỏ hoặc `newSingleThreadExecutor`. Điều đáng sợ: không có lock nào bị giữ, nên `jstack` **không** báo "deadlock".
3. **Deadlock ở tầng DB**: hai transaction cập nhật hai row theo thứ tự ngược nhau. Cùng nguyên lý, cùng giải pháp lock ordering (ví dụ luôn `SELECT ... FOR UPDATE` theo id tăng dần).
4. **Deadlock khởi tạo class**: hai class có static initializer phụ thuộc vòng vào nhau, được khởi tạo đồng thời từ hai thread. Mỗi thread giữ "lock khởi tạo" của một class và chờ class kia.

### 7.2. Livelock

**Livelock** là khi các thread **không bị chặn**, vẫn chạy liên tục, nhưng cứ phản ứng lại nhau nên không ai tiến được.

> 💡 **Hình dung đời thường**: hai người gặp nhau trong hành lang hẹp. Cả hai lịch sự cùng bước sang trái để nhường. Thấy vẫn chắn nhau, cả hai cùng bước sang phải. Rồi lại cùng sang trái... Họ không đứng yên (khác deadlock), nhưng cũng không ai đi qua được.

Trong code: hai thread cùng `tryLock` lock thứ hai thất bại, cùng nhả lock thứ nhất, cùng ngủ đúng 10 ms, rồi cùng thử lại, lại cùng thất bại... cứ thế mãi.

```
 T1: lấy A ✓ → thử B ✗ → nhả A → ngủ 10ms → lấy A ✓ → thử B ✗ → nhả A → ...
 T2: lấy B ✓ → thử A ✗ → nhả B → ngủ 10ms → lấy B ✓ → thử A ✗ → nhả B → ...
     (đồng nhịp với nhau, CPU vẫn chạy nhưng không ai làm xong việc)
```

**Cách chữa**: thêm **random backoff** hoặc **exponential backoff** (chờ ngẫu nhiên, hoặc chờ lâu dần sau mỗi lần thất bại), như ví dụ `tryLock` ở trên. Khi khoảng chờ khác nhau, sớm muộn một thread sẽ lấy được cả hai lock trước khi thread kia thử lại.

Ở tầng message queue cũng có livelock: một **poison message** (message lỗi mà xử lý lần nào cũng thất bại) bị đưa lại vào hàng đợi và retry vô hạn, chiếm consumer mãi. Cách chữa là giới hạn số lần retry rồi chuyển message sang **dead-letter queue** (hàng đợi chứa message hỏng để xem xét sau).

### 7.3. Starvation

**Starvation** (chết đói) là khi một thread **không bao giờ được cấp tài nguyên** (CPU, lock) vì các thread khác liên tục giành trước. Hệ thống nói chung vẫn chạy, chỉ thread bị đói là không tiến được.

Nguyên nhân hay gặp:
1. **Lock không fair**: `synchronized` và `ReentrantLock` mặc định đều không fair. "Không fair" nghĩa là khi lock được nhả, một thread **vừa mới đến** có thể giành được lock trước các thread đã xếp hàng chờ lâu (hiện tượng **barging**, "chen hàng"). Điều này tăng throughput, nhưng một thread xui xẻo có thể bị chen mãi.
2. **Thread priority**: về lý thuyết, thread priority thấp bị đói. Trong thực tế ít ảnh hưởng (xem Phần 3).
3. **Một thread giữ lock quá lâu**, các thread khác phải chờ.
4. **`ReentrantReadWriteLock` ở chế độ non-fair với reader liên tục**: luôn có ít nhất một reader đang giữ read lock, nên writer chờ mãi không được (writer starvation).

**Cách chữa**: dùng fair lock (`new ReentrantLock(true)`), đổi lại throughput thấp hơn đáng kể; giảm thời gian giữ lock; chọn cấu trúc dữ liệu phù hợp.

Bảng so sánh ba hiện tượng:

| | Deadlock | Livelock | Starvation |
|---|---|---|---|
| Thread có đang chạy không? | Không, đứng yên ở BLOCKED/WAITING | Có, RUNNABLE và tốn CPU | Thread bị đói thì chờ; các thread khác chạy bình thường |
| Hệ thống có tiến triển không? | Không, với các thread liên quan | Không | Có, trừ thread bị đói |
| Có tự hết không? | Không bao giờ | Có thể, nhờ may mắn về thời điểm | Có thể |
| Cách chữa chính | Lock ordering, `tryLock` | Random/exponential backoff | Fair lock, giảm thời gian giữ lock |

**Khi phỏng vấn, trả lời gọn như sau:** *"Deadlock là các thread giữ lock và chờ lock của nhau thành vòng tròn, cần đủ bốn điều kiện Coffman: mutual exclusion, hold and wait, no preemption, circular wait. Cách tôi hay dùng nhất là lock ordering, ví dụ chuyển tiền thì luôn khóa tài khoản id nhỏ trước; hoặc `tryLock` có timeout kèm random backoff. JVM không tự phá deadlock, chỉ phát hiện được qua `jstack` hay `ThreadMXBean`. Livelock là thread vẫn chạy nhưng cứ nhường nhau không ai tiến, chữa bằng backoff ngẫu nhiên; starvation là một thread bị giành tài nguyên mãi, chữa bằng fair lock."*

---

## Phần 8: ThreadLocal và memory leak trong thread pool

### 8.1. Bài toán: mỗi thread cần một bản riêng

Có hai loại tình huống khiến bạn muốn "mỗi thread một bản sao biến riêng":

**Tình huống 1: object không thread-safe nhưng đắt khi tạo.** Ví dụ kinh điển thời Java 8 trở về trước là `SimpleDateFormat`: nó không thread-safe (hai thread dùng chung sẽ cho ra ngày sai), mà tạo mới mỗi lần thì tốn. Giải pháp: mỗi thread giữ một instance riêng, dùng lại mãi. Ngày nay `SimpleDateFormat` đã được thay bằng `DateTimeFormatter` (immutable, thread-safe), và `Random` dùng chung thì được thay bằng `ThreadLocalRandom`, nhưng ý tưởng vẫn còn nguyên.

**Tình huống 2: context theo request.** Một request HTTP đi qua controller, service, repository, logger. Ở mọi tầng, code cần biết "user hiện tại là ai", "traceId của request này là gì". Truyền các giá trị đó qua tham số của mọi method thì rất rườm rà. Vì trong mô hình servlet truyền thống, **một request được xử lý trọn vẹn trên một thread**, ta có thể gắn context vào thread hiện tại, và ai cần thì lấy ra.

`ThreadLocal<T>` làm đúng việc đó: nó là một biến mà **mỗi thread nhìn thấy một giá trị riêng**. Thread A `set("alice")`, thread B `set("bob")`, thì A `get()` luôn ra `"alice"`, B luôn ra `"bob"`. Không cần đồng bộ, vì không có gì được chia sẻ.

> 💡 **Hình dung đời thường**: `ThreadLocal` giống **tủ đồ cá nhân ở phòng gym**. Cả phòng gym dùng chung một "hệ thống tủ" (biến `ThreadLocal`), nhưng mỗi người (thread) mở ra thì chỉ thấy đồ của mình. Vấn đề là: nếu người tập xong **quên dọn tủ** và tủ được giao lại cho người khác (thread pool tái sử dụng thread), người sau sẽ thấy đồ của người trước.

Spring dùng `ThreadLocal` rất nhiều:
- `SecurityContextHolder` giữ thông tin user đăng nhập (strategy mặc định là `MODE_THREADLOCAL`).
- `TransactionSynchronizationManager` giữ connection và transaction đang gắn với thread (đây là lý do `@Transactional` không lan sang thread khác).
- `RequestContextHolder`, `LocaleContextHolder`.
- `MDC` của SLF4J/Logback giữ traceId để in vào mọi dòng log.

```java
public class UserContext {
    private static final ThreadLocal<String> CURRENT_USER = new ThreadLocal<>();
    // hoặc có giá trị mặc định: ThreadLocal.withInitial(() -> "anonymous")

    public static void set(String user) { CURRENT_USER.set(user); }
    public static String get() { return CURRENT_USER.get(); }
    public static void clear() { CURRENT_USER.remove(); } // BẮT BUỘC gọi khi xong việc
}
```

### 8.2. Cơ chế bên trong

Nhiều người tưởng `ThreadLocal` bên trong là một `Map<Thread, Value>`. Thực tế **ngược lại**: dữ liệu nằm **trong từng object `Thread`**, còn `ThreadLocal` chỉ đóng vai trò **chìa khóa**.

```
Thread object
 └── threadLocals : ThreadLocal.ThreadLocalMap
        └── Entry[] table
              Entry extends WeakReference<ThreadLocal<?>>
                 key   = (weak) ThreadLocal instance
                 value = (STRONG) giá trị của bạn
```

Đi từng bước khi gọi `CURRENT_USER.get()`:
1. Lấy thread hiện tại: `Thread.currentThread()`.
2. Lấy field `threadLocals` của thread đó, một `ThreadLocalMap` (map riêng của thread, được tạo lần đầu khi cần).
3. Dùng chính object `CURRENT_USER` làm key để tra trong map. Map này dùng `threadLocalHashCode` của `ThreadLocal` để băm, và giải quyết va chạm bằng open addressing (linear probing: ô bị chiếm thì thử ô kế tiếp).
4. Trả về value tìm được.

Vì mỗi thread chỉ chạm vào map của chính nó, không có tranh chấp, không cần lock.

Hai chi tiết về tham chiếu quyết định chuyện memory leak:
- **Key là weak reference** tới `ThreadLocal`. "Weak reference" là tham chiếu không ngăn GC thu hồi object. Nếu ngoài map ra không còn ai giữ strong reference tới object `ThreadLocal` (ví dụ object chứa nó đã bị GC), key sẽ bị GC thu hồi và trở thành `null`. Entry như vậy gọi là **stale entry** (mục "ôi thiu").
- **Value là strong reference.** Value vẫn nằm đó, không bị GC, cho đến khi: thread chết, hoặc `ThreadLocalMap` tình cờ dọn stale entry trong lúc bạn `get/set/remove` (qua method nội bộ `expungeStaleEntry`), hoặc bạn tự gọi `remove()`.

### 8.3. Vì sao leak trong thread pool / app server?

Với thread thường (tạo ra, chạy xong, chết), map của thread chết theo, nên không có vấn đề. Rắc rối nằm ở **thread pool**, nơi thread sống rất lâu:

1. **Thread trong pool sống bằng tuổi thọ của ứng dụng.** Tomcat có pool khoảng 200 thread xử lý request, chúng không bao giờ chết. Nếu bạn `set` mà không `remove()`, `threadLocals` của các thread đó cứ giữ value mãi.
2. **Rò rỉ dữ liệu giữa các request (lỗi bảo mật!).** Đây là hậu quả nguy hiểm hơn cả memory leak:

```
 Thread "http-nio-8080-exec-7" (tái sử dụng cho nhiều request)
 ───────────────────────────────────────────────────────────────────────────
 Request 1 (user admin):   UserContext.set("admin")
                           xử lý...
                           exception ném ra, bỏ qua dòng clear() ở cuối method
                           → ThreadLocal vẫn chứa "admin"
 Request 2 (chưa đăng nhập): filter xác thực thất bại, không gọi set(...)
                           UserContext.get() → "admin"   ← lộ quyền admin!
```

3. **ClassLoader leak khi redeploy (Tomcat).** Value của bạn là object thuộc một class do ClassLoader của webapp nạp. Thread của container (không thuộc webapp) giữ strong reference tới value, value giữ class của nó, class giữ ClassLoader, và ClassLoader giữ **toàn bộ class và biến static** của webapp cũ. Sau vài lần redeploy, bạn gặp `OutOfMemoryError: Metaspace`. Tomcat có cảnh báo riêng cho tình huống này: "created a ThreadLocal ... but failed to remove it".
4. **`static ThreadLocal`** (cách khai báo phổ biến nhất) thì class luôn giữ strong reference tới nó, nên key **không bao giờ** bị GC. Cơ chế weak key hoàn toàn không giúp gì. Chỉ có `remove()` cứu được.

**Mẫu bắt buộc**: luôn `remove()` trong `finally`, ngay tại nơi đã `set`.

```java
// Ví dụ trong một Servlet Filter / HandlerInterceptor
public void doFilter(ServletRequest req, ServletResponse res, FilterChain chain)
        throws java.io.IOException, jakarta.servlet.ServletException {
    try {
        UserContext.set(extractUser(req));
        org.slf4j.MDC.put("traceId", java.util.UUID.randomUUID().toString());
        chain.doFilter(req, res);
    } finally {
        UserContext.clear();       // luôn clear trong finally, kể cả khi có exception
        org.slf4j.MDC.clear();
    }
}
```

### 8.4. ThreadLocal và code bất đồng bộ

**Bài toán**: trong controller, bạn gọi một method `@Async` để gửi email xác nhận lệnh. Trong method đó, log không có traceId, và `SecurityContextHolder.getContext().getAuthentication()` trả về `null`. Vì sao?

Vì `@Async` (cũng như `CompletableFuture.supplyAsync`, hay bất kỳ executor nào) chạy task **trên một thread khác**. `ThreadLocal` gắn với thread, nên thread mới **không có** context của thread cũ. Mất `SecurityContext`, mất MDC traceId, và cũng **không tham gia transaction** của người gọi.

```
 Thread http-exec-3                            Thread task-1 (của pool @Async)
 ─────────────────────────────────────────     ─────────────────────────────────────
 MDC: traceId=abc                              MDC: (trống)
 SecurityContext: user=alice                   SecurityContext: (trống)
 gọi emailService.sendAsync(order) ─────────▶  chạy sendAsync(order)
                                               log.info(...) → không có traceId
```

**Giải pháp**: phải chủ động copy context sang thread mới:
- Spring **`TaskDecorator`**: bọc mỗi `Runnable` trước khi giao cho pool. Wrapper chụp context ở thread gửi, rồi đặt vào thread chạy trước khi chạy task, và dọn dẹp sau đó.
- `DelegatingSecurityContextExecutor` (và các biến thể) của Spring Security để copy `SecurityContext`.
- **Micrometer Context Propagation** (dùng trong Spring Boot 3) để truyền MDC, tracing context.

```java
// Ví dụ TaskDecorator copy MDC sang thread của pool
public class MdcTaskDecorator implements TaskDecorator {
    @Override
    public Runnable decorate(Runnable task) {
        Map<String, String> ctx = MDC.getCopyOfContextMap(); // chụp ở thread GỬI
        return () -> {
            if (ctx != null) MDC.setContextMap(ctx);          // đặt vào thread CHẠY
            try { task.run(); }
            finally { MDC.clear(); }                          // dọn, tránh rò sang task sau
        };
    }
}
```

**Còn `InheritableThreadLocal` thì sao?** Đây là một biến thể: khi một thread **tạo ra** thread con, thread con sẽ copy giá trị của thread cha **tại thời điểm được tạo**. Nghe có vẻ giải quyết được vấn đề, nhưng với thread pool thì sai:

```
 Request 1 (user=alice) → pool chưa có thread → tạo worker-1, worker-1 copy "alice"
 Request 2 (user=bob)   → pool tái sử dụng worker-1 → worker-1 vẫn mang "alice"  ✗
```

Worker được tạo **một lần** rồi tái sử dụng, nên giá trị bị "đóng băng" từ task đã kích hoạt việc tạo thread. Vì thế đừng dùng `InheritableThreadLocal` để truyền context qua pool. Thư viện bên thứ ba như TransmittableThreadLocal (của Alibaba) được viết riêng để giải quyết việc này.

**Virtual thread** hỗ trợ `ThreadLocal`, nhưng nếu bạn có hàng triệu virtual thread, mỗi thread một bản sao sẽ tốn bộ nhớ đáng kể. Java đưa ra **Scoped Values** (chính thức ở JDK 25) làm phương án thay thế: giá trị bất biến, có phạm vi rõ ràng, tự hết hiệu lực khi ra khỏi phạm vi (file 3.4).

> 💡 **Liên hệ .NET**: đây là chỗ Java và .NET khác nhau nhiều nhất. Trong .NET, `AsyncLocal<T>` **tự chảy theo** `ExecutionContext` qua mọi `await`, `Task.Run`, nên `HttpContext`, `Activity` (tracing) đi theo code bất đồng bộ một cách tự động. Java không có cơ chế tự động tương đương cho `CompletableFuture` hay executor: bạn phải tự propagate bằng `TaskDecorator` hoặc thư viện.

**Khi phỏng vấn, trả lời gọn như sau:** *"`ThreadLocal` cho mỗi thread một giá trị riêng; thực chất dữ liệu nằm trong `ThreadLocalMap` của từng `Thread`, `ThreadLocal` chỉ là key, key là weak reference còn value là strong reference. Trong thread pool, thread sống mãi nên value sống mãi, và thường `ThreadLocal` khai báo static nên weak key cũng vô dụng. Hậu quả tệ nhất không phải leak bộ nhớ mà là request sau đọc được dữ liệu của request trước, nên luôn `remove()` trong `finally`. Context trong `ThreadLocal` cũng không đi theo sang `@Async` hay `CompletableFuture`; muốn truyền phải dùng `TaskDecorator` hoặc context propagation, không dùng `InheritableThreadLocal` với pool."*

---

## Góc nhìn từ .NET

| Java | .NET / C# | Ghi chú khác biệt |
|---|---|---|
| `Thread`, `Runnable` | `System.Threading.Thread`, delegate `ThreadStart` | Tương tự nhau |
| `Callable<V>` + `Future<V>` | `Func<T>` + `Task<T>` | `Task` mạnh hơn `Future` nhiều; thứ tương đương gần nhất trong Java là `CompletableFuture` |
| `Thread.State` (6 trạng thái) | `ThreadState` (flags enum: `Running`, `WaitSleepJoin`, `Stopped`, `Background`...) | .NET có trạng thái `Running` riêng; Java gộp vào `RUNNABLE` |
| Daemon thread (`setDaemon(true)`) | Background thread (`IsBackground = true`) | Cùng ngữ nghĩa: không giữ process sống. Thread pool của .NET là background; thread của `Executors` trong Java mặc định là **non-daemon** |
| `synchronized(obj) {}` | `lock(obj) {}` | Cả hai đều dịch thành monitor enter/exit bọc trong try/finally |
| Method `synchronized` | `[MethodImpl(MethodImplOptions.Synchronized)]` | Ít dùng trong C# |
| `wait/notify/notifyAll` | `Monitor.Wait/Pulse/PulseAll` | Cùng ngữ nghĩa, cũng bắt buộc giữ lock |
| `t.interrupt()` | `Thread.Interrupt()` (ném `ThreadInterruptedException`) | .NET hiện đại dùng `CancellationToken`, mô hình hủy hợp tác tường minh, rõ ràng hơn cờ interrupt |
| `Thread.stop()` (đã bỏ) | `Thread.Abort()` (không hỗ trợ trên .NET Core/.NET 5+, ném `PlatformNotSupportedException`) | Cả hai nền tảng loại bỏ vì cùng một lý do |
| `ThreadLocal<T>` | `ThreadLocal<T>`, `[ThreadStatic]` | Giống nhau |
| `InheritableThreadLocal` / Scoped Values | `AsyncLocal<T>` | **Khác biệt lớn**: `AsyncLocal` chảy theo `ExecutionContext` qua `await`. Java không có cơ chế tự động tương đương cho `CompletableFuture`, phải tự propagate |
| `UncaughtExceptionHandler` | `AppDomain.UnhandledException` | Ở .NET, exception không bắt trên một thread thường làm **crash cả process**; ở Java chỉ thread đó chết |

Ba khác biệt đáng nói kỹ hơn:

**Hủy tác vụ.** Trong .NET bạn quen truyền `CancellationToken` vào method, và đó là một tham số tường minh, ai đọc chữ ký method cũng biết method này hủy được. Trong Java, "token" đó là cờ interrupt gắn ngầm vào thread. Hệ quả: một method Java có thể vô tình nuốt mất yêu cầu hủy (bắt `InterruptedException` rồi bỏ qua) mà không ai biết. Khi viết Java, hãy coi `InterruptedException` nghiêm túc như cách bạn coi `OperationCanceledException`.

**Exception trên thread nền.** Một exception không được bắt trên thread nền làm sập cả process .NET, nên bạn quen với việc lỗi "ồn ào". Ở Java, chỉ thread đó chết, process vẫn chạy, và nếu là task `submit` vào executor thì lỗi còn bị giữ im lặng trong `Future`. Đừng chờ lỗi "tự hiện ra"; hãy chủ động `get()` hoặc log trong task.

**Context bất đồng bộ.** Thói quen dùng `AsyncLocal`/`HttpContext` ở mọi nơi trong .NET không mang sang Java được. Trong Java, `ThreadLocal` dừng lại ở ranh giới thread; mọi chỗ bạn chuyển việc sang executor là một chỗ có thể mất context.

**Dễ nhầm:**
- Trong C#, không được `await` bên trong `lock` (lỗi compile). Java không có `await`, nhưng nguyên tắc tương tự: đừng chặn lâu bên trong `synchronized`.
- .NET có một `ThreadPool` toàn cục dùng chung; Java khuyến khích tạo pool riêng theo mục đích (mẫu **bulkhead**: cô lập để một loại tác vụ chậm không kéo sập tác vụ khác).
- .NET 9 thêm kiểu `System.Threading.Lock` riêng cho `lock`; Java vẫn dùng monitor của mọi object hoặc `ReentrantLock`.

---

## Câu hỏi phỏng vấn thường gặp

### Cơ bản

**Q1. Có những cách nào để tạo thread trong Java? Nên dùng cách nào?**
<details><summary>Đáp án</summary>

Có bốn cách: kế thừa `Thread`, implement `Runnable`, implement `Callable` rồi chạy qua Executor, và từ Java 21 là builder `Thread.ofPlatform()`/`Thread.ofVirtual()` hoặc `Executors.newVirtualThreadPerTaskExecutor()`. Nên dùng `Runnable`/`Callable` kết hợp `ExecutorService`.

Lý do: `Runnable`/`Callable` chỉ mô tả công việc, còn executor quyết định chạy ở đâu, bao nhiêu thread. Nhờ tách biệt như vậy, bạn tái sử dụng được thread (tạo platform thread tốn kém), giới hạn được số thread chạy cùng lúc, lấy được kết quả và exception qua `Future`, và shutdown gọn gàng. `extends Thread` vừa trộn công việc với cơ chế chạy, vừa chiếm mất suất kế thừa duy nhất (xem Phần 1).

Điểm cộng: nói rằng trong ứng dụng Spring, bạn hầu như không tự tạo thread mà inject `TaskExecutor`/`ThreadPoolTaskExecutor`, để Spring quản lý vòng đời, metrics và graceful shutdown.

</details>

**Q2. Khác nhau giữa `start()` và `run()`?**
<details><summary>Đáp án</summary>

`start()` tạo một thread mới và thread đó gọi `run()`; còn gọi `run()` trực tiếp chỉ là gọi method bình thường trên thread hiện tại.

Bằng chứng dễ thấy: trong `run()` in ra `Thread.currentThread().getName()`. Gọi `run()` trực tiếp từ `main` sẽ in ra `main`. Ngoài ra, gọi `start()` lần thứ hai trên cùng object `Thread` sẽ ném `IllegalThreadStateException`, vì thread chỉ được rời trạng thái `NEW` một lần.

Điểm cộng: nhắc rằng thread đã `TERMINATED` không khởi động lại được, muốn chạy lại thì tạo thread mới hoặc dùng pool.

</details>

**Q3. `Runnable` và `Callable` khác nhau thế nào?**
<details><summary>Đáp án</summary>

`Runnable.run()` trả về `void` và không được ném checked exception; `Callable.call()` trả về giá trị kiểu `V` và được khai báo `throws Exception`.

`Callable` chỉ chạy được qua `ExecutorService.submit` (hoặc bọc trong `FutureTask` để đưa cho `Thread`). Kết quả lấy qua `Future.get()`. Nếu `call()` ném exception, exception đó được cất trong `Future` và khi `get()` sẽ được ném ra dưới dạng `ExecutionException` bọc exception gốc (lấy bằng `getCause()`).

Điểm cộng: biết `FutureTask` vừa là `Runnable` vừa là `Future`, và chính là thứ `submit()` dùng bên trong.

</details>

**Q4. Kể tên các trạng thái của thread.**
<details><summary>Đáp án</summary>

Có 6 trạng thái: `NEW`, `RUNNABLE`, `BLOCKED`, `WAITING`, `TIMED_WAITING`, `TERMINATED`. Java không có trạng thái `RUNNING` riêng.

`RUNNABLE` gộp cả đang chạy lẫn sẵn sàng chạy, vì JVM không kiểm soát scheduler của hệ điều hành. `BLOCKED` là chờ vào `synchronized`; `WAITING`/`TIMED_WAITING` là chờ tín hiệu hoặc chờ hết giờ (xem Phần 2).

Điểm cộng: nói được thread chờ I/O socket vẫn là `RUNNABLE`, thread chờ `ReentrantLock` là `WAITING` (vì bên trong dùng `LockSupport.park`), chỉ chờ `synchronized` mới là `BLOCKED`. Điều này quyết định bạn đọc thread dump đúng hay sai.

</details>

**Q5. Daemon thread là gì?**
<details><summary>Đáp án</summary>

Daemon thread là thread phục vụ nền, không giữ JVM sống: JVM thoát khi chỉ còn lại daemon thread.

Phải gọi `setDaemon(true)` trước `start()`. Khi JVM thoát, daemon thread bị dừng ngay lập tức, khối `finally` không được đảm bảo chạy, nên không được dùng daemon cho việc cần hoàn tất như ghi file, flush log, gửi message. Virtual thread luôn là daemon.

Điểm cộng: nhắc chiều ngược lại cũng gây lỗi: thread của `Executors` mặc định là non-daemon, quên `shutdown()` thì JVM không thoát. Nếu cần dọn dẹp khi tắt, dùng shutdown hook.

</details>

**Q6. `sleep()` và `wait()` khác nhau thế nào?**
<details><summary>Đáp án</summary>

Khác biệt cốt lõi: `sleep` **không nhả lock**, còn `wait` **nhả monitor** trong lúc chờ.

Chi tiết:
- `sleep` là method static của `Thread`, không cần giữ lock để gọi, thức dậy khi hết giờ hoặc bị interrupt.
- `wait` là method của `Object`, bắt buộc đang giữ monitor của object đó (nếu không sẽ ném `IllegalMonitorStateException`). Nó thức dậy khi có `notify`/`notifyAll`, bị interrupt, hết timeout, hoặc spurious wakeup, và phải giành lại monitor trước khi trả về.

Điểm cộng: nêu hậu quả thực tế: `sleep` bên trong `synchronized` khiến mọi thread khác cần lock đó bị `BLOCKED` suốt thời gian ngủ.

</details>

**Q7. `synchronized` đảm bảo điều gì?**
<details><summary>Đáp án</summary>

Hai điều: mutual exclusion (chỉ một thread vào critical section tại một thời điểm) và visibility (unlock một monitor happens-before lần lock tiếp theo trên cùng monitor đó). Ngoài ra lock này là reentrant.

Visibility nghĩa là những gì thread A ghi trước khi ra khỏi `synchronized` sẽ được thread B nhìn thấy khi B vào `synchronized` trên cùng object. Không có đồng bộ, B có thể đọc giá trị cũ do cache CPU hoặc compiler sắp xếp lại lệnh (xem Phần 5 và file 3.2).

Điểm cộng: nhiều ứng viên chỉ nói "chỉ một thread vào được" mà quên visibility. Nói được điều này cũng giải thích vì sao getter phải `synchronized` khi setter đã `synchronized`.

</details>

**Q8. Static synchronized method và instance synchronized method có chặn nhau không?**
<details><summary>Đáp án</summary>

Không chặn nhau. Instance method lock trên `this`, static method lock trên object `Class`; hai lock khác nhau nên hai thread chạy song song được.

Hệ quả nguy hiểm: nếu cả hai method cùng sửa một field `static`, sẽ có race condition dù cả hai đều có `synchronized`. Muốn bảo vệ field static, mọi truy cập phải dùng cùng một lock, ví dụ đều là `static synchronized` hoặc đều `synchronized (Counter.class)`.

Điểm cộng: nêu nguyên tắc chung "hai đoạn code chỉ loại trừ nhau khi lock trên cùng một object".

</details>

**Q9. Deadlock là gì? Cho ví dụ.**
<details><summary>Đáp án</summary>

Deadlock là khi hai (hoặc nhiều) thread mỗi bên giữ một lock và chờ lock của bên kia, nên chờ nhau mãi mãi.

Ví dụ: T1 lock A rồi lock B; T2 lock B rồi lock A. Nếu T1 lấy được A và T2 lấy được B cùng lúc, cả hai kẹt (timeline ở Phần 7.1). Điều kiện cần là đủ bốn điều kiện Coffman: mutual exclusion, hold and wait, no preemption, circular wait. Phòng tránh: lock ordering, `tryLock` có timeout, giảm số lock lồng nhau, không gọi alien method khi đang giữ lock.

Điểm cộng: lấy ví dụ thực tế chuyển tiền hai chiều, và nói lock ordering theo id tài khoản.

</details>

### Trung cấp

**Q10. Xử lý `InterruptedException` thế nào cho đúng?**
<details><summary>Đáp án</summary>

Không được nuốt. Hoặc khai báo `throws InterruptedException` để ném tiếp, hoặc (khi không thể, như trong `Runnable.run()`) gọi `Thread.currentThread().interrupt()` để khôi phục cờ rồi thoát sớm.

Lý do: khi `InterruptedException` được ném, cờ interrupt **đã bị xóa**. Exception là dấu vết duy nhất của yêu cầu dừng. Nuốt nó thì code phía trên (vòng lặp worker, executor đang `shutdownNow`) không biết có yêu cầu dừng, ứng dụng không tắt gọn được (xem Phần 4.3).

Điểm cộng: nói được `Thread.interrupted()` xóa cờ còn `isInterrupted()` thì không; `synchronized` và `ReentrantLock.lock()` không phản hồi interrupt, muốn thế phải dùng `lockInterruptibly()`.

</details>

**Q11. Vì sao phải gọi `wait()` trong vòng `while`?**
<details><summary>Đáp án</summary>

Vì khi thread thức dậy, điều kiện nó chờ chưa chắc đã đúng, nên phải kiểm tra lại.

Ba lý do khiến điều kiện có thể sai: (1) spurious wakeup, thread tự dậy mà không ai notify, được JLS cho phép; (2) với `notifyAll`, nhiều thread cùng dậy nhưng thread khác giành lock trước và "lấy mất" phần tử; (3) thread được đánh thức vì một điều kiện khác cùng dùng chung wait set. `while` kiểm tra lại điều kiện sau khi giành lại monitor, chưa thỏa thì ngủ tiếp (xem Phần 6.4).

Điểm cộng: chỉ ra cụ thể hậu quả của `if`: consumer thứ hai gọi `removeFirst()` trên deque rỗng và ném `NoSuchElementException`.

</details>

**Q12. `notify()` vs `notifyAll()` — dùng cái nào?**
<details><summary>Đáp án</summary>

Mặc định dùng `notifyAll()` vì an toàn hơn; `notify()` chỉ an toàn khi mọi thread chờ có cùng một điều kiện và mỗi tín hiệu chỉ cho một thread tiến lên.

Nếu producer và consumer chờ chung một wait set, `notify()` có thể đánh thức nhầm loại thread (consumer đánh thức consumer khác thay vì producer). Thread bị đánh thức nhầm thấy điều kiện chưa thỏa nên ngủ lại, tín hiệu bị mất, và cuối cùng mọi thread cùng chờ mãi (kịch bản từng bước ở Phần 6.5).

Điểm cộng: đề xuất giải pháp tốt hơn là `ReentrantLock` với hai `Condition` (`notFull`, `notEmpty`) để `signal` đúng nhóm, hoặc dùng luôn `ArrayBlockingQueue`.

</details>

**Q13. Vì sao `wait/notify` nằm trong `Object` mà không phải `Thread`?**
<details><summary>Đáp án</summary>

Vì lock (monitor) gắn với object, không gắn với thread.

Một thread chờ "điều kiện trên một object cụ thể" (ví dụ buffer này hết rỗng). Wait set là thuộc tính của monitor của object đó. Vì mọi object đều có thể làm lock, các method thao tác wait set phải nằm ở `Object`.

Điểm cộng: liên hệ rằng `Condition` của `java.util.concurrent` cho phép một lock có nhiều wait set, khắc phục giới hạn "mỗi object chỉ một wait set" của monitor.

</details>

**Q14. Phát hiện deadlock trên production như thế nào?**
<details><summary>Đáp án</summary>

Lấy thread dump và tìm mục "Found one Java-level deadlock", hoặc giám sát chủ động bằng `ThreadMXBean.findDeadlockedThreads()`.

Cách lấy thread dump: `jstack <pid>`, `jcmd <pid> Thread.print`, `kill -3 <pid>` (dump in ra stdout của JVM), hoặc qua Spring Boot Actuator endpoint `/actuator/threaddump`. Dump sẽ liệt kê chuỗi: thread nào giữ lock nào, đang chờ lock nào. `findDeadlockedThreads()` phát hiện cả deadlock trên monitor lẫn trên `ReentrantLock`, có thể dùng để cảnh báo tự động.

Điểm cộng: lấy vài dump cách nhau vài giây để phân biệt deadlock (các thread đứng yên ở cùng chỗ) với contention (stack thay đổi giữa các lần). Và nhắc rằng thread-starvation deadlock trong pool không hiện ra là "deadlock" trong dump.

</details>

**Q15. Livelock và starvation khác deadlock thế nào?**
<details><summary>Đáp án</summary>

Deadlock: thread bị chặn hoàn toàn, đứng yên. Livelock: thread vẫn chạy và tốn CPU nhưng cứ phản ứng lẫn nhau nên không tiến được. Starvation: một số thread không bao giờ được tài nguyên vì thread khác luôn giành trước, còn hệ thống nói chung vẫn chạy.

Livelock chữa bằng random backoff hoặc exponential backoff để các thread lệch nhịp. Starvation chữa bằng fair lock, giảm thời gian giữ lock (xem bảng ở Phần 7.3).

Điểm cộng: đưa ví dụ livelock ở tầng message queue (poison message retry vô hạn) và cách chữa bằng dead-letter queue.

</details>

**Q16. ThreadLocal hoạt động thế nào?**
<details><summary>Đáp án</summary>

Mỗi `Thread` có một field `threadLocals` kiểu `ThreadLocalMap`; `ThreadLocal` chỉ đóng vai trò key để tra trong map của thread hiện tại.

Khi gọi `get()`, code lấy `Thread.currentThread()`, lấy map của thread đó, dùng object `ThreadLocal` làm key để tìm value. Key được giữ bằng weak reference, value bằng strong reference. Vì mỗi thread chỉ truy cập map của chính nó, không cần đồng bộ (xem Phần 8.2).

Điểm cộng: chỉ ra hiểu lầm phổ biến "ThreadLocal là `Map<Thread, Value>`" là sai; dữ liệu nằm trong `Thread`, nhờ đó thread chết thì dữ liệu chết theo.

</details>

**Q17. Vì sao ThreadLocal gây memory leak dù key là weak reference?**
<details><summary>Đáp án</summary>

Vì chỉ key là weak, còn value là strong reference theo chuỗi `Thread → ThreadLocalMap → Entry → value`, và thread trong pool sống mãi nên value sống mãi.

Thêm vào đó, `ThreadLocal` thường khai báo `static`, nên luôn có strong reference tới key, key không bao giờ bị GC, cơ chế weak key vô dụng. Stale entry chỉ được dọn khi tình cờ `get/set/remove` chạm tới. Ở app server, value giữ class của webapp, class giữ ClassLoader, gây leak Metaspace sau vài lần redeploy.

Điểm cộng: nhấn mạnh hậu quả tệ hơn leak là dữ liệu rò sang request sau (lộ thông tin user khác), và giải pháp duy nhất là `remove()` trong `finally`.

</details>

**Q18. Spring dùng ThreadLocal ở đâu? Có vấn đề gì với `@Async`?**
<details><summary>Đáp án</summary>

Spring dùng `ThreadLocal` trong `SecurityContextHolder`, `TransactionSynchronizationManager` (connection và transaction gắn với thread), `RequestContextHolder`, `LocaleContextHolder`, và MDC cho logging. Với `@Async`, task chạy trên thread khác nên mất toàn bộ context này.

Cụ thể: method `@Async` không thấy user đăng nhập, log mất traceId, và **không tham gia transaction** của người gọi. Giải pháp: `TaskDecorator` để copy context sang thread mới, `DelegatingSecurityContextAsyncTaskExecutor` cho security, Micrometer context propagation cho tracing. Riêng transaction thì không "copy" được; method async phải tự mở transaction mới (xem Phần 8.4).

Điểm cộng: liên hệ được rằng chính vì transaction gắn với `ThreadLocal` nên `@Transactional` không lan sang thread khác.

</details>

### Senior

**Q19. Giải thích cơ chế bên trong của `synchronized` trong HotSpot.**
<details><summary>Đáp án</summary>

Ở mức bytecode, khối `synchronized` dịch thành `monitorenter`/`monitorexit` (thêm một `monitorexit` trong exception table để nhả lock khi có exception); method `synchronized` dùng cờ `ACC_SYNCHRONIZED`. Trạng thái lock lưu ở mark word trong header của object.

Khi không có tranh chấp, HotSpot dùng lightweight locking: chỉ một thao tác CAS lên mark word, không gọi hệ điều hành. Khi có tranh chấp hoặc có thread gọi `wait()`, lock được inflate thành `ObjectMonitor` gồm owner, recursion count, entry list và wait set; thread phải chờ thì bị park ở mức hệ điều hành. Biased locking đã bị tắt mặc định từ JDK 15 (JEP 374) và gỡ bỏ sau đó. JIT còn có lock elision (bỏ lock nhờ escape analysis) và lock coarsening (gộp các lock liên tiếp). Xem Phần 5.8.

Điểm cộng: đề cập JDK 24 (JEP 491) cho phép virtual thread unmount khỏi carrier khi chặn trong `synchronized`; trước đó (Java 21–23) là pinning.

</details>

**Q20. Thiết kế chuyển tiền giữa hai tài khoản không deadlock.**
<details><summary>Đáp án</summary>

Trong một JVM: lock ordering theo id tài khoản (id nhỏ khóa trước), hoặc `tryLock(timeout)` cả hai lock, thất bại thì nhả và thử lại với random backoff.

Nếu không có id duy nhất, dùng `System.identityHashCode` kèm một tie-breaker lock khi hai hash trùng. Nhưng trong hệ thống thật, dữ liệu nằm trong DB, nên lock JVM không phải công cụ đúng. Các lựa chọn: `SELECT ... FOR UPDATE` theo thứ tự id tăng dần; optimistic locking với `@Version`; hoặc một câu `UPDATE ... SET balance = balance - ? WHERE id = ? AND balance >= ?` nguyên tử có điều kiện. Trong hệ phân tán nhiều service, dùng saga và outbox thay vì lock.

Điểm cộng: nhấn mạnh lock trong JVM vô nghĩa khi ứng dụng chạy nhiều instance sau load balancer.

</details>

**Q21. Thread-starvation deadlock trong thread pool là gì?**
<details><summary>Đáp án</summary>

Là khi task trong pool submit subtask vào **cùng pool** rồi chờ kết quả, và tất cả worker đều là task cha đang chờ, nên subtask nằm trong hàng đợi không có thread nào chạy. Hệ thống treo vĩnh viễn.

Ví dụ: `newFixedThreadPool(2)`, submit 2 task, mỗi task submit 1 subtask vào cùng pool rồi `future.get()`. Hai worker đều chờ, hai subtask nằm trong queue. Điểm khó: không có lock nào bị giữ, nên `jstack` không báo "deadlock"; bạn chỉ thấy mọi worker đều `WAITING` ở `FutureTask.get`. Giải pháp: dùng pool riêng cho subtask, không chặn chờ mà nối tiếp bằng `thenCompose`, hoặc dùng `ForkJoinPool` (cơ chế work-stealing cho phép thread đang `join()` chạy task khác thay vì ngồi chờ).

Điểm cộng: liên hệ với `@Async` gọi `@Async` khác rồi `.get()` trên cùng một executor nhỏ trong Spring.

</details>

**Q22. Một service thỉnh thoảng trả về thông tin của user khác. Bạn nghi ngờ điều gì?**
<details><summary>Đáp án</summary>

Nghi ngờ hàng đầu là `ThreadLocal` (hoặc MDC, SecurityContext tự quản lý) không được `remove()`, nên request sau chạy trên cùng thread đọc phải dữ liệu của request trước.

Nghi ngờ thứ hai: bean singleton có field mutable lưu state theo request. Spring bean mặc định là singleton, dùng chung giữa mọi thread, nên field instance kiểu `private User currentUser` là race condition. Nghi ngờ thứ ba: cache key thiếu thành phần user. Cách kiểm tra: tìm các chỗ `ThreadLocal.set` không có `remove` trong `finally`, tìm field instance không `final` trong `@Service`/`@Controller`, và xem lại cách tạo cache key.

Điểm cộng: nhấn mạnh đây là sự cố bảo mật, không chỉ là bug, và đề xuất thêm test tải đồng thời với nhiều user để tái hiện.

</details>

**Q23. Làm sao dừng một thread đang block ở `InputStream.read()` của socket?**
<details><summary>Đáp án</summary>

`interrupt()` không có tác dụng với I/O chặn của `java.io`; phải đóng socket từ thread khác bằng `socket.close()`, khi đó `read()` ném `SocketException`.

Các cách khác: dùng NIO `InterruptibleChannel` (interrupt sẽ đóng channel và thread nhận `ClosedByInterruptException`), hoặc đặt `setSoTimeout` để `read()` định kỳ trả về bằng `SocketTimeoutException`, nhờ đó thread có dịp kiểm tra cờ dừng. JCIP gợi ý override `interrupt()` của thread, hoặc override `newTaskFor` của executor, để việc hủy task kèm theo đóng socket.

Điểm cộng: biết rằng virtual thread làm I/O socket qua cơ chế khác (I/O non-blocking bên dưới), nhưng ở tầng API thì quy tắc an toàn vẫn là đóng tài nguyên hoặc đặt timeout.

</details>

**Q24. Khi nào dùng `InheritableThreadLocal`? Vì sao nó không hợp với thread pool?**
<details><summary>Đáp án</summary>

Dùng khi muốn thread con mới được tạo nhận giá trị của thread cha; giá trị được copy tại thời điểm tạo thread (có thể tùy biến bằng cách override `childValue`). Nó không hợp với pool vì thread trong pool được tạo một lần rồi tái sử dụng.

Hệ quả: giá trị mà worker mang là của task đã kích hoạt việc tạo worker, không phải của task hiện tại, và cập nhật sau đó ở thread cha không lan sang. Kết quả là context sai và rất khó debug. Thay vào đó dùng `TaskDecorator`, wrapper `Runnable` tự copy context, hoặc thư viện chuyên dụng như TransmittableThreadLocal (xem Phần 8.4).

Điểm cộng: nhắc Scoped Values (JDK 25) là hướng đi mới của Java cho việc truyền context bất biến, đặc biệt với virtual thread và structured concurrency.

</details>

**Q25. Trong code review bạn thấy `synchronized (someString)` hoặc `synchronized (Boolean.TRUE)`. Vấn đề là gì?**
<details><summary>Đáp án</summary>

Các object này được dùng chung toàn JVM: string literal bị intern, `Boolean` và `Integer` giá trị nhỏ được cache. Lock trên chúng nghĩa là chia sẻ ổ khóa với code hoàn toàn không liên quan ở chỗ khác, kể cả trong thư viện.

Hậu quả là tranh chấp ngoài ý muốn hoặc deadlock rất khó hiểu. Một biến thể khác: lock trên field không `final` có thể bị gán lại; khi đó các thread lock trên các object khác nhau và mất hẳn mutual exclusion. Luôn dùng `private final Object lock = new Object()`.

Điểm cộng: nhắc thêm việc không lock trên `this` của class public vì code bên ngoài cũng lock được trên nó.

</details>

---

## Bẫy thường gặp & câu hỏi follow-up

1. **"BLOCKED và WAITING như nhau."**
   - (a) Câu trả lời sai: "Cả hai đều là thread đang chờ."
   - (b) Vì sao sai: `BLOCKED` chỉ dành cho thread chờ vào monitor của `synchronized`; `WAITING` là thread tự chờ tín hiệu qua `wait`, `join`, `park`. Nhầm lẫn này dẫn tới đọc sai thread dump.
   - (c) Trả lời đúng: "BLOCKED là chờ lấy monitor, WAITING là chờ tín hiệu. Thread chờ `ReentrantLock` là WAITING vì nó dùng `LockSupport.park`."

2. **"Thread đang đọc socket ở trạng thái BLOCKED."**
   - (a) Sai: "Đang chờ dữ liệu nên là BLOCKED."
   - (b) Vì sao sai: từ góc nhìn JVM, thread đang ở trong một lời gọi native chưa trả về, nên vẫn là `RUNNABLE`.
   - (c) Đúng: "Là RUNNABLE. Khi thấy nhiều thread RUNNABLE ở `socketRead0` thì đó là đang chờ I/O, không phải CPU bận."

3. **Nuốt `InterruptedException` bằng `e.printStackTrace()`.**
   - (a) Sai: viết `catch (InterruptedException e) { e.printStackTrace(); }` và cho là đã xử lý.
   - (b) Vì sao sai: cờ interrupt đã bị xóa khi exception được ném; nuốt exception là xóa dấu vết yêu cầu dừng. Interviewer sẽ hỏi "cờ interrupt lúc này là gì?" và câu trả lời là `false`.
   - (c) Đúng: "Ném tiếp, hoặc gọi `Thread.currentThread().interrupt()` để khôi phục cờ rồi thoát."

4. **"`synchronized` chỉ để tránh hai thread cùng ghi."**
   - (a) Sai: chỉ đồng bộ setter, để getter tự do.
   - (b) Vì sao sai: quên visibility; thread đọc không qua lock có thể thấy giá trị cũ mãi. Follow-up hay gặp: "Getter không synchronized thì sao?"
   - (c) Đúng: "`synchronized` đảm bảo cả mutual exclusion và visibility; mọi truy cập đọc lẫn ghi phải qua cùng một lock, hoặc dùng `volatile`/atomic nếu phù hợp."

5. **Dùng `if` thay `while` với `wait()`.**
   - (a) Sai: `if (queue.isEmpty()) wait();`
   - (b) Vì sao sai: spurious wakeup, và thread khác có thể giành mất phần tử trước khi thread này lấy lại lock.
   - (c) Đúng: "Luôn `while (điều kiện chưa thỏa) wait();` để kiểm tra lại sau khi thức dậy."

6. **`sleep()` trong `synchronized`.**
   - (a) Sai: "Thread đang ngủ nên thread khác vào được."
   - (b) Vì sao sai: `sleep` không nhả lock; mọi thread khác cần lock đó bị `BLOCKED` suốt thời gian ngủ.
   - (c) Đúng: "Muốn chờ mà nhả lock thì dùng `wait(timeout)` hoặc `Condition.await`."

7. **Gọi `wait()`/`notify()` mà không giữ lock.**
   - (a) Sai: gọi `obj.notify()` ở ngoài `synchronized (obj)`.
   - (b) Vì sao sai: ném `IllegalMonitorStateException`. Follow-up: "Vì sao Java bắt buộc điều này?"
   - (c) Đúng: "Để việc kiểm tra điều kiện và bắt đầu chờ là một khối không bị xen ngang, tránh lost wakeup giữa hai bước đó."

8. **"ThreadLocal leak vì key là strong reference."**
   - (a) Sai: nói ngược cơ chế.
   - (b) Vì sao sai: key là weak reference, value mới là strong reference; và với `static ThreadLocal` thì key cũng không bao giờ bị GC.
   - (c) Đúng: "Value bị thread trong pool giữ mãi qua `ThreadLocalMap`; giải pháp là `remove()` trong `finally`."

9. **Quên `shutdown()` executor.**
   - (a) Sai: "`main` kết thúc thì chương trình kết thúc."
   - (b) Vì sao sai: thread của `Executors` mặc định là non-daemon, giữ JVM sống.
   - (c) Đúng: "Luôn `shutdown()` (hoặc dùng try-with-resources từ Java 19), hoặc dùng `ThreadPoolTaskExecutor` để Spring quản lý vòng đời."

10. **`executor.submit()` nuốt exception.**
    - (a) Sai: "Exception trong task sẽ được log bởi `UncaughtExceptionHandler`."
    - (b) Vì sao sai: `FutureTask` bắt và giữ exception trong `Future`; handler không được gọi. Follow-up: "Làm sao biết task fail?"
    - (c) Đúng: "Gọi `future.get()`, hoặc try/catch và log ngay trong task, hoặc override `afterExecute` của `ThreadPoolExecutor`, hoặc dùng `execute()` nếu không cần kết quả."

11. **Lock trên `this` của bean Spring singleton.**
    - (a) Sai: thêm `synchronized` vào method service để "cho an toàn".
    - (b) Vì sao sai: mọi request bị tuần tự hóa qua một lock, throughput sụp; và khi chạy nhiều instance thì lock JVM không bảo vệ gì cả.
    - (c) Đúng: "Ưu tiên bean stateless; state chung thì đưa xuống DB với lock/optimistic locking, hoặc dùng distributed lock nếu thật sự cần."

12. **"Deadlock thì JVM tự phát hiện và phá."**
    - (a) Sai: nhầm với database.
    - (b) Vì sao sai: JVM chỉ có công cụ phát hiện (`jstack`, `ThreadMXBean`), không chọn victim để giải phóng như DB.
    - (c) Đúng: "JVM không tự phá; đã deadlock thì phải restart, nên phải phòng từ thiết kế bằng lock ordering hoặc `tryLock`."

13. **Follow-up: "Vì sao `Thread.stop()` nguy hiểm mà `interrupt()` thì không?"**
    - (a) Sai: "Vì `stop()` chậm hơn."
    - (b) Vì sao sai: vấn đề là tính toàn vẹn dữ liệu, không phải tốc độ.
    - (c) Đúng: "`stop()` dừng thread ở điểm bất kỳ và nhả mọi lock khi dữ liệu đang dở dang, nên thread khác thấy trạng thái hỏng; `interrupt()` chỉ nhờ thread tự dừng ở điểm an toàn."

---

## Bài tập thực hành

1. **Quan sát trạng thái thread:** viết chương trình tạo các thread ở đủ 6 trạng thái (dùng `synchronized`, `wait`, `sleep`, `ReentrantLock`), in `getState()` của từng thread. Chạy `jstack` để so sánh với thread dump, và xác nhận thread chờ `ReentrantLock` hiện là `WAITING (parking)`.
2. **Tạo deadlock rồi phát hiện:** viết deadlock hai lock, chạy `jcmd <pid> Thread.print`, đọc mục "Found one Java-level deadlock". Sau đó sửa bằng lock ordering, và sửa thêm một lần nữa bằng `tryLock` + random backoff.
3. **Bounded buffer:** cài đặt `BoundedBuffer` bằng `wait/notifyAll`, viết test với 3 producer, 3 consumer. Thử đổi sang `notify()` và `if` để tái hiện lỗi (có thể cần chạy nhiều lần, dùng buffer dung lượng 1 để tăng xác suất).
4. **Worker có thể hủy:** viết worker đọc từ `BlockingQueue`, dừng gọn khi bị `interrupt()`; viết thêm phiên bản nuốt exception để thấy nó không dừng.
5. **ThreadLocal leak:** tạo `Executors.newFixedThreadPool(1)`, task 1 set ThreadLocal, task 2 đọc và thấy giá trị rò rỉ. Sửa bằng `try/finally remove()`. Mở rộng: viết wrapper kiểu `TaskDecorator` copy MDC sang thread khác.
6. **Thread-starvation deadlock:** dùng `newFixedThreadPool(2)`, submit 2 task mà mỗi task submit task con vào cùng pool rồi `get()`. Quan sát chương trình treo và thread dump không báo deadlock; sửa bằng pool riêng.

---

## Tài liệu tham khảo

- Brian Goetz et al., *Java Concurrency in Practice* — chương 2, 3, 5, 7, 10, 14.
- Joshua Bloch, *Effective Java* (3rd ed.) — chương 11 "Concurrency" (Item 78–84).
- Java Language Specification, chương 17 "Threads and Locks": https://docs.oracle.com/javase/specs/
- Javadoc `java.lang.Thread`, `java.lang.Object`, `java.lang.ThreadLocal`: https://docs.oracle.com/en/java/javase/21/docs/api/
- Oracle Java Tutorials — Concurrency: https://docs.oracle.com/javase/tutorial/essential/concurrency/
- OpenJDK JEP index (JEP 374 biased locking, JEP 491 synchronized virtual threads): https://openjdk.org/jeps/0
