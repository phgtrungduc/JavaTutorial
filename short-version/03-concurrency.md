# Concurrency (đa luồng) — bản rút gọn

> Đọc trong khoảng 60–75 phút. Bản đầy đủ gồm 4 file: [3.1 Thread cơ bản và đồng bộ](../03-concurrency/01-thread-co-ban-va-dong-bo.md), [3.2 JMM, Lock và Atomic](../03-concurrency/02-java-memory-model-locks-atomic.md), [3.3 Executor và CompletableFuture](../03-concurrency/03-executor-completablefuture.md), [3.4 Concurrent collections và Virtual threads](../03-concurrency/04-concurrent-collections-virtual-threads.md). Code chạy thử: [03-concurrency/examples](../03-concurrency/examples/README.md).
>
> Cách chạy nhanh một ví dụ (Java 21, không cần Maven): `java 03-concurrency/examples/src/main/java/com/tutorial/concurrency/race/RaceConditionDemo.java` từ thư mục gốc repo. Trên Windows nếu lỗi font tiếng Việt thì chạy `chcp 65001` trước.

## Mục lục

- [1. Thread, Runnable, Callable và vòng đời thread](#1-thread-runnable-callable-và-vòng-đời-thread)
- [2. Interrupt: cách dừng thread đúng](#2-interrupt-cách-dừng-thread-đúng)
- [3. Race condition và synchronized](#3-race-condition-và-synchronized)
- [4. wait và notify](#4-wait-và-notify)
- [5. Java Memory Model, happens-before và volatile](#5-java-memory-model-happens-before-và-volatile)
- [6. CAS, Atomic và LongAdder](#6-cas-atomic-và-longadder)
- [7. ReentrantLock so với synchronized](#7-reentrantlock-so-với-synchronized)
- [8. Deadlock](#8-deadlock)
- [9. ThreadPoolExecutor](#9-threadpoolexecutor)
- [10. CompletableFuture](#10-completablefuture)
- [11. ConcurrentHashMap](#11-concurrenthashmap)
- [12. CountDownLatch và Semaphore](#12-countdownlatch-và-semaphore)
- [13. Virtual threads](#13-virtual-threads)
- [14. ThreadLocal và memory leak trong thread pool](#14-threadlocal-và-memory-leak-trong-thread-pool)
- [Câu hỏi phỏng vấn hay gặp nhất](#câu-hỏi-phỏng-vấn-hay-gặp-nhất)
- [Bẫy kinh điển (tóm tắt)](#bẫy-kinh-điển-tóm-tắt)
- [Checklist trước buổi phỏng vấn](#checklist-trước-buổi-phỏng-vấn)

---

## 1. Thread, Runnable, Callable và vòng đời thread

**Thread** (luồng) là một dòng chạy lệnh độc lập: có call stack riêng nhưng **dùng chung heap** với mọi thread khác trong JVM. Dùng chung bộ nhớ giúp trao đổi dữ liệu dễ dàng, nhưng cũng là nguồn gốc của mọi rắc rối ở các phần sau: hai thread cùng sửa một biến thì ai thắng?

Java tách hai khái niệm: **công việc** và **người làm việc**. `Thread` là người làm (ánh xạ 1-1 tới một thread của hệ điều hành). `Runnable` (`void run()`) là công việc không trả kết quả. `Callable<V>` (`V call() throws Exception`) là công việc có kết quả và được phép ném checked exception. Nên viết task dạng `Runnable`/`Callable` rồi giao cho `ExecutorService`, thay vì `extends Thread`, vì ba lý do: tách công việc khỏi chính sách thực thi (hôm nay chạy trên pool, mai chuyển sang virtual thread mà không sửa logic), không chiếm mất suất kế thừa duy nhất của class, và tạo platform thread rất tốn (mỗi thread có stack riêng cỡ 1 MB) nên cần tái sử dụng qua thread pool.

**`start()` và `run()`**: `start()` yêu cầu tạo thread mới, thread mới gọi `run()`, còn thread hiện tại đi tiếp ngay. Gọi `run()` trực tiếp chỉ là gọi method bình thường trên thread hiện tại, không có song song gì cả. Gọi `start()` lần hai trên cùng object ném `IllegalThreadStateException`.

**Exception trong thread đi đâu?** Exception không bắt trong `run()` làm thread đó chết và được chuyển cho `UncaughtExceptionHandler` (mặc định in stack trace); thread cha không hề nhận được. Riêng với `executor.submit(...)`, exception bị **giữ trong `Future`**: không ai gọi `get()` thì lỗi biến mất không một dòng log.

**Sáu trạng thái** của `Thread.State`:

1. `NEW`: đã `new` nhưng chưa `start()`.
2. `RUNNABLE`: đang chạy **hoặc** sẵn sàng chờ CPU. Java không có trạng thái "RUNNING" riêng. Thread đang chờ I/O socket cũng là `RUNNABLE`, vì từ góc nhìn JVM nó đang ở trong một lời gọi native.
3. `BLOCKED`: chờ để **vào** một khối `synchronized` mà thread khác đang giữ. Chỉ dành cho monitor của `synchronized`.
4. `WAITING`: chờ vô thời hạn tín hiệu từ thread khác (`wait()`, `join()`, `LockSupport.park()`).
5. `TIMED_WAITING`: chờ có hẹn giờ (`sleep(ms)`, `wait(ms)`, `join(ms)`).
6. `TERMINATED`: `run()` đã kết thúc, không khởi động lại được.

> ⚠️ Bẫy: thread chờ `ReentrantLock.lock()` có trạng thái **`WAITING`**, không phải `BLOCKED`, vì bên trong `ReentrantLock` dùng `LockSupport.park()`. Khi đọc thread dump, 200 thread `RUNNABLE` dừng ở `socketRead0` nghĩa là đang chờ mạng, không phải CPU đang bận.

Ngoài ra cần nhớ: **daemon thread** không giữ JVM sống (JVM thoát khi mọi thread non-daemon kết thúc) và bị dừng đột ngột, `finally` không được đảm bảo chạy, nên đừng dùng daemon để ghi dữ liệu. Ngược lại, thread của `Executors.newFixedThreadPool` là non-daemon, quên `shutdown()` thì chương trình không thoát.

**Trả lời phỏng vấn:** *"`Thread` là luồng thực thi, còn `Runnable` và `Callable` là mô tả công việc; `Callable` trả kết quả và được ném checked exception. Tôi giao task cho `ExecutorService` để tách công việc khỏi cách chạy và tái sử dụng thread. Thread có 6 trạng thái; `BLOCKED` chỉ dành cho chờ vào `synchronized`, còn chờ `ReentrantLock` là `WAITING`, chờ I/O socket là `RUNNABLE`. Một lỗi production hay gặp: exception của task `submit` bị giữ trong `Future`, không ai `get()` là mất im lặng."*

📖 Chi tiết: [Phần 1](../03-concurrency/01-thread-co-ban-va-dong-bo.md#phần-1-tạo-thread--thread-vs-runnable-vs-callable) và [Phần 2 của file 3.1](../03-concurrency/01-thread-co-ban-va-dong-bo.md#phần-2-vòng-đời-thread--6-trạng-thái)

---

## 2. Interrupt: cách dừng thread đúng

Không có cách an toàn nào để giết một thread từ bên ngoài, vì người bên ngoài không biết thread đang làm dở việc gì. `Thread.stop()` từng làm vậy và có thể để lại dữ liệu hỏng (đã trừ tiền tài khoản A nhưng chưa cộng vào B thì bị dừng, lock được nhả, thread khác thấy trạng thái sai). Nó bị deprecated từ Java 1.2 và từ Java 20 thì ném `UnsupportedOperationException`.

Java dùng cơ chế **hủy hợp tác** gọi là **interrupt**. Mỗi thread có một cờ boolean:

- `t.interrupt()` bật cờ của `t`. Nếu `t` đang chặn ở `sleep`, `wait`, `join`, `BlockingQueue.take`... thì `t` bị đánh thức ngay bằng `InterruptedException`, **và cờ bị xóa về `false`** lúc ném exception.
- `t.isInterrupted()` chỉ đọc cờ. `Thread.interrupted()` (static) đọc cờ của thread hiện tại **rồi xóa** nó.

Vì cờ đã bị xóa, exception là dấu vết duy nhất còn lại của yêu cầu dừng. Bắt rồi `printStackTrace()` là xóa luôn dấu vết đó, và `executor.shutdownNow()` sẽ không tắt được task của bạn. Quy tắc: **hoặc ném tiếp, hoặc bật lại cờ, không bao giờ nuốt im lặng**.

```java
try {
    Thread.sleep(1000);
} catch (InterruptedException e) {
    Thread.currentThread().interrupt(); // khôi phục cờ để code phía trên vẫn thấy
    return;                              // và thoát sớm
}
```

Lưu ý những chỗ **không** phản hồi interrupt: thread đang chờ vào `synchronized`, đang chờ `ReentrantLock.lock()` (muốn thì dùng `lockInterruptibly()`), và I/O cổ điển của `java.io` như `InputStream.read` trên socket (chỉ gỡ được bằng cách đóng socket).

**Trả lời phỏng vấn:** *"Interrupt là cơ chế hủy hợp tác: `interrupt()` chỉ bật cờ, thread đang chặn ở `sleep`, `wait`, `join` thì bị đánh thức bằng `InterruptedException` và cờ bị xóa. Vì vậy khi bắt exception này tôi phải ném tiếp hoặc gọi `Thread.currentThread().interrupt()`, không được nuốt. `Thread.stop()` bị bỏ vì nó dừng thread ở điểm bất kỳ và nhả lock khi dữ liệu đang dở dang."*

📖 Chi tiết: [Phần 4 của file 3.1](../03-concurrency/01-thread-co-ban-va-dong-bo.md#phần-4-interrupt--cơ-chế-hủy-hợp-tác)

---

## 3. Race condition và synchronized

**Vấn đề.** Hai thread cùng tăng một biến đếm 100.000 lần, kỳ vọng ra 200.000, nhưng thực tế mỗi lần chạy ra một số khác và thường nhỏ hơn. Lý do: `count++` trông như một lệnh nhưng thực ra là **ba bước** đọc, cộng, ghi. Hai thread có thể cùng đọc 5, cùng tính 6, cùng ghi 6, và một lần tăng bị mất:

```
 Thread 1          Thread 2          count
 đọc 5                               5
                   đọc 5             5
 ghi 6                               6
                   ghi 6             6   ← mất một lần tăng
```

Tình huống kết quả phụ thuộc vào thứ tự xen kẽ ngẫu nhiên giữa các thread gọi là **race condition**. Đoạn code truy cập dữ liệu chung phải chạy trọn vẹn không bị chen ngang gọi là **critical section** (vùng găng).

**Cơ chế của `synchronized`.** Mọi object Java đều có sẵn một ổ khóa gọi là **monitor** (intrinsic lock). `synchronized (obj)` nghĩa là lấy monitor của `obj`; thread khác đến sau phải đứng chờ ở trạng thái `BLOCKED`. `synchronized` đảm bảo **hai** điều:

1. **Mutual exclusion**: tại một thời điểm chỉ một thread giữ monitor.
2. **Visibility**: mọi thay đổi thread A làm trước khi nhả monitor được thread B nhìn thấy sau khi B lấy cùng monitor đó (quan hệ happens-before, xem Phần 5). Đây là lý do **getter cũng phải `synchronized`**: không phải để chặn hai thread cùng đọc, mà để thread đọc thấy giá trị mới nhất.

**Lock nằm ở đâu?** Method `synchronized` thường và `synchronized(this)` khóa trên **instance**. Method `static synchronized` và `synchronized(Counter.class)` khóa trên **object `Class`**. Hai đoạn code chỉ loại trừ nhau khi khóa trên **cùng một object**. Vì vậy một instance method `synchronized` và một static method `synchronized` **không chặn nhau**; nếu cả hai cùng sửa một field static thì vẫn có race.

**Reentrant.** Thread đang giữ monitor có thể vào lại các khối `synchronized` khác trên cùng monitor (JVM ghi nhớ owner và số lần vào). Nhờ vậy `Child.doSomething()` gọi `super.doSomething()` (cả hai đều `synchronized`) không tự deadlock.

Ở mức bytecode, khối `synchronized` được dịch thành `monitorenter`/`monitorexit`, kèm một `monitorexit` trong exception handler để lock luôn được nhả kể cả khi có exception. Khi không có tranh chấp, HotSpot chỉ cần một lệnh CAS lên header của object (thin lock) nên gần như miễn phí; lưu ý **biased locking đã bị tắt mặc định từ JDK 15**, đừng nói về nó như kiến thức hiện hành.

**Best practices:** khóa trên một `private final Object` thay vì `this` của class public; tuyệt đối không khóa trên String literal hay `Integer`/`Boolean` (được cache và dùng chung toàn JVM); giữ critical section ngắn, không gọi I/O hay callback lạ bên trong; mọi truy cập (cả đọc lẫn ghi) vào state chia sẻ dùng cùng một lock.

> ⚠️ Bẫy: `synchronized` trên một bean Spring singleton chỉ có tác dụng **trong một JVM**. Service chạy 3 instance thì lock JVM vô dụng; phải dùng DB lock, optimistic locking hoặc distributed lock (Redis, ZooKeeper).

**Trả lời phỏng vấn:** *"`count++` gồm đọc, cộng, ghi nên hai thread xen kẽ sẽ mất cập nhật. `synchronized` lấy monitor gắn với object, đảm bảo chỉ một thread trong critical section và đảm bảo visibility: thay đổi trước khi nhả lock được thread lấy lock sau nhìn thấy, nên getter cũng phải đồng bộ. Lock reentrant. Instance method khóa trên `this`, static method khóa trên object `Class`, hai lock khác nhau nên không chặn nhau. Tôi khóa trên một `private final Object` và giữ critical section ngắn."*

▶ Chạy thử: [`race/RaceConditionDemo.java`](../03-concurrency/examples/src/main/java/com/tutorial/concurrency/race/RaceConditionDemo.java) — 8 thread cùng `count++` mất hàng loạt cập nhật, rồi 4 cách sửa (`synchronized`, `ReentrantLock`, `AtomicLong`, `LongAdder`) đều cho kết quả đúng.

📖 Chi tiết: [Phần 5 của file 3.1](../03-concurrency/01-thread-co-ban-va-dong-bo.md#phần-5-synchronized--monitor-reentrant-object-lock-vs-class-lock)

---

## 4. wait và notify

**Vấn đề.** Consumer cần chờ đến khi hàng đợi có phần tử. Vòng lặp hỏi liên tục `while (queue.isEmpty()) {}` đốt 100% một core. Cần cơ chế cho thread **ngủ** đến khi có người báo "điều kiện có thể đã đổi, dậy kiểm tra đi".

**Cơ chế.** `wait()`, `notify()`, `notifyAll()` là method của `Object` (vì chúng thao tác trên monitor, mà monitor gắn với object). Phải gọi khi **đang giữ monitor** của object đó, nếu không sẽ ném `IllegalMonitorStateException`. `obj.wait()` nhả monitor, vào wait set và ngủ. `notify()` đánh thức một thread bất kỳ, `notifyAll()` đánh thức tất cả, nhưng thread gửi tín hiệu **không nhả lock ngay**; thread được đánh thức phải giành lại monitor rồi mới chạy tiếp. Bắt buộc giữ lock là để "kiểm tra điều kiện rồi bắt đầu chờ" không bị xen ngang, tránh tín hiệu rơi vào khoảng hở (**lost wakeup**).

```java
public synchronized T take() throws InterruptedException {
    while (items.isEmpty()) wait();   // WHILE, không phải IF
    T item = items.removeFirst();
    notifyAll();                      // báo cho producer đang chờ chỗ trống
    return item;
}
```

**Vì sao `while` chứ không phải `if`?** Ba lý do: JLS cho phép **spurious wakeup** (tự thức dậy không ai gọi); thread khác có thể giành mất phần tử trước khi bạn lấy lại được lock; và producer với consumer chờ chung một wait set nên có thể bị đánh thức nhầm. Dùng `notify()` khi producer và consumer chờ chung có thể đánh thức nhầm đúng thread không tiến lên được, cả hệ thống treo; không chắc thì dùng `notifyAll()`. Trong code thật, đừng tự viết: dùng `BlockingQueue`.

**`sleep` vs `wait`:** `Thread.sleep()` **không nhả lock** và không cần giữ lock để gọi; `wait()` phải giữ monitor và **nhả** nó trong lúc chờ. Một `sleep(5000)` trong `synchronized` làm mọi thread cần lock đó đứng 5 giây.

**Trả lời phỏng vấn:** *"`wait()` nhả monitor và ngủ trong wait set đến khi được notify, rồi phải giành lại monitor mới chạy tiếp. Phải giữ lock khi gọi để kiểm tra điều kiện và bắt đầu chờ không bị chen ngang. Luôn kiểm tra trong `while` vì spurious wakeup và vì thread khác có thể giành trước. Producer và consumer chung wait set thì dùng `notifyAll`, tốt hơn là `Condition` riêng hoặc dùng luôn `BlockingQueue`."*

▶ Chạy thử: [`waitnotify/BoundedBufferDemo.java`](../03-concurrency/examples/src/main/java/com/tutorial/concurrency/waitnotify/BoundedBufferDemo.java) — producer–consumer bằng `wait/notifyAll` và bằng `ReentrantLock` + 2 `Condition`; thử đổi `while` thành `if` để thấy buffer vượt capacity.

📖 Chi tiết: [Phần 6 của file 3.1](../03-concurrency/01-thread-co-ban-va-dong-bo.md#phần-6-wait--notify--notifyall)

---

## 5. Java Memory Model, happens-before và volatile

**Vấn đề: chương trình không bao giờ dừng.**

```java
private static boolean stop = false;            // KHÔNG volatile
// worker:  while (!stop) { i++; }               // có thể chạy mãi
// main:    Thread.sleep(1000); stop = true;
```

Main đã ghi `stop = true` nhưng worker có thể không bao giờ thấy. Sau vài nghìn vòng, JIT biên dịch vòng lặp, thấy trong thân vòng không ai ghi `stop`, nên được phép đọc `stop` một lần rồi biến thành `if (!stop) while (true) i++;` (gọi là **hoisting**). Với một thread, phép biến đổi này hoàn toàn đúng; với đa luồng thì phá hỏng chương trình.

**Ba vấn đề của concurrency:** **atomicity** (thao tác có bị chen ngang giữa chừng không, như `count++`), **visibility** (ghi của thread A khi nào thread B thấy, có thể là không bao giờ), **ordering** (lệnh có chạy đúng thứ tự trong code không; compiler và CPU được phép đổi chỗ miễn là một thread không nhận ra). Nguồn gốc là phần cứng và compiler đều tối ưu cho tốc độ của **một** thread: mỗi core có register, store buffer, cache riêng; CPU và JIT được sắp xếp lại lệnh. x86 khá chặt nhưng ARM lỏng hơn nhiều, nên code có data race "chạy đúng trên laptop Intel" có thể sai khi deploy lên AWS Graviton.

**Java Memory Model (JMM)** là hợp đồng (JSR-133, Java 5) trả lời một câu hỏi: một lần đọc biến được phép thấy những lần ghi nào? Câu trả lời dựa trên quan hệ **happens-before**: nếu X happens-before Y thì Y thấy mọi kết quả của X. Đây **không** phải thứ tự thời gian thật; không có happens-before thì ghi trước cả giây vẫn có thể không thấy. **Data race** là hai truy cập cùng biến từ hai thread, ít nhất một là ghi, không được nối bằng happens-before. Đảm bảo quan trọng nhất là **DRF-SC**: chương trình không có data race thì hành xử như chạy tuần tự nhất quán, nên bạn chỉ cần loại bỏ data race, không phải suy luận về phần cứng.

Các quy tắc happens-before chính: **program order** (trong một thread, lệnh trước hb lệnh sau); **monitor** (unlock M hb lần lock M tiếp theo); **volatile** (ghi volatile V hb lần đọc V sau đó); **thread start/join** (`t.start()` hb mọi việc trong `t`; mọi việc trong `t` hb lúc `t.join()` trả về); **transitivity** (A hb B, B hb C thì A hb C). Thư viện `java.util.concurrent` bổ sung: `put` vào concurrent collection hb lúc lấy ra, `submit` hb lúc task chạy, task xong hb `Future.get()` trả về.

Nhờ transitivity, **một lần ghi volatile "chở theo" mọi lần ghi thường trước nó**:

```java
port = 8080; host = "localhost";   // ghi thường
ready = true;                      // ghi volatile (release)
// Thread khác: if (ready) { dùng host, port }   → chắc chắn thấy đủ
```

**`volatile` đảm bảo:** visibility (JIT không được cache biến trong register), ordering (ghi volatile là release, đọc volatile là acquire, các thao tác volatile với nhau là sequentially consistent), và đọc/ghi `long`/`double` nguyên tử. **Không đảm bảo** thao tác ghép nguyên tử: `count++` trên `volatile int` vẫn mất cập nhật, check-then-act vẫn sai. Dùng `volatile` cho cờ trạng thái hoặc để publish một object immutable (gán reference mới).

**Double-checked locking** là ứng dụng kinh điển: `instance = new Singleton()` gồm cấp phát, chạy constructor, gán reference, và JIT/CPU có thể gán reference **trước** khi constructor chạy xong. Thread khác ở lần check đầu (không lock) có thể thấy reference khác null nhưng object dở dang. Khai báo field `volatile` sửa được (từ Java 5). Cách tốt hơn là **holder idiom** (class lồng chứa `static final INSTANCE`, JVM đảm bảo khởi tạo class lười, đúng một lần, thread-safe) hoặc **enum singleton**.

> ⚠️ Bẫy: "volatile nghĩa là đọc/ghi thẳng xuống RAM" là giải thích sai; cache coherence đã giữ cache nhất quán, vấn đề thật là store buffer, register và reorder. Hãy trả lời bằng ngôn ngữ happens-before.
>
> 💡 Liên hệ .NET: `volatile` của C# yếu hơn Java (chỉ acquire/release, không sequentially consistent giữa các biến volatile khác nhau).

**Trả lời phỏng vấn:** *"Concurrency có ba vấn đề: atomicity, visibility, ordering; hai cái sau sinh ra vì cache, store buffer và việc CPU, JIT sắp xếp lại lệnh. JMM định nghĩa khi nào một lần đọc thấy một lần ghi qua happens-before: program order, unlock trước lock sau, ghi volatile trước đọc volatile sau, start và join, transitivity. Chương trình không có data race thì chạy như tuần tự nhất quán. `volatile` cho visibility và ordering nhưng không làm `count++` nguyên tử; tôi dùng nó cho cờ dừng hoặc publish object immutable, còn đếm thì dùng atomic."*

▶ Chạy thử: [`jmm/VisibilityDemo.java`](../03-concurrency/examples/src/main/java/com/tutorial/concurrency/jmm/VisibilityDemo.java) — vòng `while (!stop)` treo thật khi thiếu `volatile` (có timeout tự thoát); và [`jmm/DoubleCheckedLockingDemo.java`](../03-concurrency/examples/src/main/java/com/tutorial/concurrency/jmm/DoubleCheckedLockingDemo.java) — bản lazy ngây thơ tạo ra nhiều instance.

📖 Chi tiết: [Phần 1](../03-concurrency/02-java-memory-model-locks-atomic.md#phần-1-vì-sao-cần-java-memory-model), [Phần 2](../03-concurrency/02-java-memory-model-locks-atomic.md#phần-2-happens-before), [Phần 3](../03-concurrency/02-java-memory-model-locks-atomic.md#phần-3-volatile) và [Phần 4 của file 3.2](../03-concurrency/02-java-memory-model-locks-atomic.md#phần-4-double-checked-locking-singleton)

---

## 6. CAS, Atomic và LongAdder

**Vấn đề.** Với một thao tác nhỏ như tăng một số nguyên, lấy lock (có thể phải cho thread ngủ rồi đánh thức) là quá nặng. CPU có sẵn lệnh làm "đọc, so sánh, ghi" trong một bước không thể chen ngang: **CAS** (Compare-And-Swap).

**Cơ chế.** CAS nói: "nếu giá trị hiện tại **bằng** `expected` thì ghi `newValue` và báo thành công; nếu không thì không làm gì và báo thất bại". Các lớp `AtomicInteger`, `AtomicLong`, `AtomicReference`... dùng CAS trong **vòng lặp retry**: thread thua không phải ngủ, chỉ đọc lại giá trị mới rồi thử lại. Kết quả là **lock-free**: không deadlock, không context switch.

```java
AtomicInteger counter = new AtomicInteger();
counter.incrementAndGet();                       // nguyên tử
counter.updateAndGet(v -> Math.min(v + 1, max)); // hàm có thể chạy NHIỀU lần khi retry → không được có side effect
```

CAS chỉ nguyên tử trên **một** biến. Muốn cập nhật nhiều field cùng lúc mà giữ bất biến (ví dụ `lower <= upper`), gói chúng vào một object immutable rồi CAS reference bằng `AtomicReference`.

**ABA problem:** thread 1 đọc A, thread 2 đổi A→B→A, thread 1 CAS(A→C) vẫn thành công dù trạng thái đã thay đổi ở giữa. Với số đếm thường vô hại, nhưng nguy hiểm với cấu trúc lock-free tái sử dụng node. Sửa bằng `AtomicStampedReference` (kèm số phiên bản tăng sau mỗi lần sửa).

**`LongAdder` vs `AtomicLong`.** Khi 64 thread cùng CAS vào **một** ô nhớ, chỉ một thread thắng mỗi lượt, 63 thread retry, cache line bị chuyền qua lại giữa các core: CPU cao mà throughput thấp. `LongAdder` chia nhỏ (striping): có `base` và một mảng `cells`, khi có tranh chấp mỗi thread cộng vào cell riêng, `sum()` cộng tất cả lại. Cái giá: `sum()` **không phải snapshot nguyên tử**, và không có `incrementAndGet`/`compareAndSet` nên không sinh ID được.

| | `AtomicLong` | `LongAdder` |
|---|---|---|
| Tranh chấp cao | Chậm vì CAS thất bại và retry liên tục | Nhanh hơn nhiều nhờ chia cell |
| Đọc giá trị | `get()` chính xác | `sum()` chỉ gần đúng khi đang có cập nhật |
| Dùng cho | Sinh ID, sequence, cần giá trị chính xác ngay | Counter metrics: ghi nhiều, đọc ít |

**Trả lời phỏng vấn:** *"CAS là lệnh CPU nguyên tử: chỉ ghi giá trị mới khi giá trị hiện tại bằng giá trị kỳ vọng. Các lớp Atomic dùng CAS trong vòng retry nên lock-free; hàm truyền vào `updateAndGet` không được có side effect vì có thể chạy nhiều lần. ABA là A sang B rồi về A khiến CAS vẫn thành công, sửa bằng `AtomicStampedReference`. Counter metrics ghi nhiều tôi dùng `LongAdder` vì chia cell giảm tranh chấp, đổi lại `sum()` không phải snapshot và không sinh ID được."*

▶ Chạy thử: [`race/RaceConditionDemo.java`](../03-concurrency/examples/src/main/java/com/tutorial/concurrency/race/RaceConditionDemo.java) — so sánh thời gian của `AtomicLong` và `LongAdder` khi 8 thread cùng tăng.

📖 Chi tiết: [Phần 8 của file 3.2](../03-concurrency/02-java-memory-model-locks-atomic.md#phần-8-atomic-cas-aba-longadder)

---

## 7. ReentrantLock so với synchronized

**Vấn đề.** `synchronized` đơn giản nhưng bất lực trong vài tình huống: không chờ có timeout được (API phải trả lời trong 200 ms, không lấy được lock thì muốn báo "hệ thống bận"), không hủy được bằng interrupt, không có tùy chọn công bằng, và chỉ có một wait set cho mỗi monitor.

`ReentrantLock` (Java 5) có cùng ngữ nghĩa mutual exclusion, visibility, reentrant như `synchronized`, nhưng là **khóa tường minh**: bạn tự gọi `lock()`/`unlock()`. Mẫu chuẩn:

```java
lock.lock();          // NGOÀI try
try {
    count++;
} finally {
    lock.unlock();    // BẮT BUỘC trong finally
}
```

Hai quy tắc: `unlock()` phải nằm trong `finally` vì `ReentrantLock` **không tự nhả** khi có exception (khác `synchronized`), quên là lock bị giữ mãi mãi. Và `lock()` đặt ngoài `try`: nếu `lock()` thất bại mà nằm trong `try`, `finally` sẽ `unlock()` một lock không giữ, ném `IllegalMonitorStateException` che mất lỗi gốc.

| | `synchronized` | `ReentrantLock` |
|---|---|---|
| Tự nhả khi có exception | Có, JVM lo | Không, phải `unlock()` trong `finally` |
| Chờ có timeout / thử không chờ | Không | `tryLock(timeout)` / `tryLock()` |
| Chờ có thể bị interrupt | Không | `lockInterruptibly()` |
| Fairness | Luôn unfair | Chọn được: `new ReentrantLock(true)` |
| Nhiều hàng chờ điều kiện | Một wait set | Nhiều `Condition` trên một lock |
| Trạng thái thread khi chờ | `BLOCKED` | `WAITING`/`TIMED_WAITING` |
| Hiệu năng | Tương đương ở JDK hiện đại | Tương đương |

**Unfair là mặc định** vì throughput cao hơn: khi lock vừa nhả, một thread vừa đến có thể "chen hàng" (barging) và làm xong việc trong lúc thread đang ngủ còn chưa tỉnh dậy. Fair lock (FIFO) tránh starvation nhưng chậm hơn đáng kể. **Nhiều `Condition`** cho phép tách hàng chờ producer (`notFull`) và consumer (`notEmpty`), nên `signal()` luôn đánh thức đúng nhóm; đây gần như chính là cách `ArrayBlockingQueue` được cài đặt. Bên dưới, `ReentrantLock`, `Semaphore`, `CountDownLatch` đều dựa trên **AQS**: một `volatile int state` cộng một hàng đợi thread dùng CAS và `park/unpark`.

**Khuyến nghị:** mặc định dùng `synchronized` vì đơn giản và không thể quên unlock; chỉ dùng `ReentrantLock` khi cần timeout, interrupt, fairness hoặc nhiều condition. Câu "`ReentrantLock` nhanh hơn" chỉ đúng thời Java 5.

**Trả lời phỏng vấn:** *"`ReentrantLock` có cùng ngữ nghĩa với `synchronized`, hiệu năng tương đương ở JDK hiện đại, nhưng thêm `tryLock` có timeout, `lockInterruptibly`, tùy chọn fair và nhiều `Condition`. Đổi lại phải `unlock()` trong `finally` và `lock()` đặt ngoài `try`. Unfair là mặc định vì barging cho throughput cao hơn. Tôi chọn theo tính năng cần, không theo tốc độ; mặc định vẫn là `synchronized`."*

▶ Chạy thử: [`locks/ReadWriteLockDemo.java`](../03-concurrency/examples/src/main/java/com/tutorial/concurrency/locks/ReadWriteLockDemo.java) — biến thể read-write lock: nhiều reader song song, downgrade được nhưng upgrade read lên write thì tự deadlock.

📖 Chi tiết: [Phần 6 của file 3.2](../03-concurrency/02-java-memory-model-locks-atomic.md#phần-6-reentrantlock-và-condition)

---

## 8. Deadlock

**Vấn đề.** T1 chuyển tiền A→B, T2 cùng lúc chuyển B→A. Mỗi thread khóa tài khoản nguồn trước rồi tài khoản đích. T1 giữ A chờ B, T2 giữ B chờ A: cả hai chờ nhau vĩnh viễn. Đây là **deadlock**.

```
 T1 ──giữ──▶ A ◀──chờ── T2
 T1 ──chờ──▶ B ◀──giữ── T2      ← vòng tròn chờ đợi
```

Deadlock chỉ xảy ra khi **đủ cả bốn điều kiện Coffman**, phá một điều kiện là hết:

1. **Mutual exclusion**: tài nguyên mỗi lúc một thread giữ.
2. **Hold and wait**: giữ một lock trong khi chờ lock khác.
3. **No preemption**: không ai giật lock ra khỏi tay thread đang giữ. Phá bằng `tryLock(timeout)`.
4. **Circular wait**: chờ nhau thành vòng. Phá bằng **lock ordering**, cách phổ biến nhất.

**Lock ordering:** luôn khóa theo một thứ tự toàn cục, không phụ thuộc hướng chuyển, ví dụ id nhỏ khóa trước. Khi đó cả T1 lẫn T2 đều khóa A trước; T2 bị chặn ngay ở lock đầu tiên khi chưa giữ gì, nên không có vòng tròn.

```java
Account first  = from.id < to.id ? from : to;
Account second = from.id < to.id ? to : from;
synchronized (first) {
    synchronized (second) { from.balance -= amount; to.balance += amount; }
}
```

**`tryLock` có timeout:** không lấy được lock thứ hai trong 100 ms thì tự nhả lock thứ nhất, ngủ một khoảng **ngẫu nhiên** rồi thử lại. Khoảng ngủ phải ngẫu nhiên, nếu không hai thread cứ nhả rồi thử lại đồng nhịp mãi: đó là **livelock** (thread vẫn chạy, tốn CPU nhưng không ai tiến). Còn **starvation** là một thread bị giành tài nguyên mãi (thường do lock unfair), chữa bằng fair lock.

**Phát hiện:** `jstack <pid>` hoặc `jcmd <pid> Thread.print` sẽ có dòng `Found one Java-level deadlock`; bằng code thì `ThreadMXBean.findDeadlockedThreads()`. **JVM không tự phá deadlock** (khác database chọn một transaction làm nạn nhân để rollback); đã deadlock thì chỉ còn restart, nên phải phòng từ thiết kế.

> ⚠️ Deadlock ẩn hay gặp nhất: **thread-starvation deadlock**. Một task trong pool `submit` task con vào **cùng pool** rồi `get()` chờ. Nếu cả N thread đều là task cha đang chờ con, task con nằm trong queue không có thread nào chạy. Không có lock nào bị giữ nên `jstack` **không** báo deadlock.

**Trả lời phỏng vấn:** *"Deadlock là các thread giữ lock và chờ lock của nhau thành vòng, cần đủ bốn điều kiện Coffman. Tôi hay dùng lock ordering, ví dụ chuyển tiền luôn khóa tài khoản id nhỏ trước; hoặc `tryLock` có timeout kèm random backoff để tránh livelock. JVM không tự phá deadlock, chỉ phát hiện qua `jstack` hay `ThreadMXBean`. Cần cảnh giác thêm thread-starvation deadlock khi task trong pool chờ task con của cùng pool."*

▶ Chạy thử: [`deadlock/TransferDeadlockDemo.java`](../03-concurrency/examples/src/main/java/com/tutorial/concurrency/deadlock/TransferDeadlockDemo.java) — tạo deadlock A↔B, phát hiện bằng `ThreadMXBean` giống `jstack`, rồi sửa bằng thứ tự khóa và `tryLock` + lùi ngẫu nhiên.

📖 Chi tiết: [Phần 7 của file 3.1](../03-concurrency/01-thread-co-ban-va-dong-bo.md#phần-7-deadlock-livelock-starvation)

---

## 9. ThreadPoolExecutor

**Vấn đề.** `new Thread(...)` cho mỗi việc: tạo thread tốn kém, số thread không giới hạn (downstream chậm là hàng chục nghìn thread, chết với `OutOfMemoryError: unable to create native thread`), và không quản lý được. **Thread pool** tạo sẵn một số thread, tái sử dụng chúng; việc đến mà chưa có thread rảnh thì xếp hàng. Bản chất là producer–consumer: code gọi `submit` là producer, worker là consumer, ở giữa là `BlockingQueue`.

**Bảy tham số** của constructor: `corePoolSize` (số thread thường trực, tạo lười khi có task), `maximumPoolSize` (số thread tối đa), `keepAliveTime` + `unit` (thread vượt core rảnh quá lâu thì bị hủy), `workQueue` (hàng đợi), `threadFactory` (tạo thread: đặt tên, daemon, exception handler), `handler` (chính sách khi quá tải).

**Luồng xử lý khi submit (phải thuộc lòng):**

1. Số thread < core: **tạo thread mới**, kể cả khi đang có thread core rảnh.
2. Đủ core: **đưa vào queue**.
3. Queue đầy: số thread < max thì **tạo thread mới** chạy chính task này.
4. Đã đạt max: gọi **`RejectedExecutionHandler`**.

Ví dụ `core = 2, max = 4, queue = ArrayBlockingQueue(2)`, submit 7 task chạy lâu:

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

Điểm phản trực giác: pool **xếp hàng trước, tăng thread sau**. T3, T4 đến trước nhưng phải chờ, trong khi T5, T6 đến sau lại chạy ngay. Hệ quả quan trọng nhất: với queue **không giới hạn** (`new LinkedBlockingQueue<>()` có capacity `Integer.MAX_VALUE`), queue không bao giờ đầy, nên pool **không bao giờ** vượt core, `maximumPoolSize` vô nghĩa, không bao giờ reject, và task dồn đến OOM.

**Bốn reject policy có sẵn:** `AbortPolicy` (**mặc định**, ném `RejectedExecutionException`); `CallerRunsPolicy` (thread gọi `submit` tự chạy task, tạo **backpressure** tự nhiên vì trong lúc bận chạy task nó không submit thêm được; lưu ý nếu caller là thread HTTP thì request đó chậm theo); `DiscardPolicy` (lặng lẽ bỏ task mới, mất dữ liệu im lặng); `DiscardOldestPolicy` (bỏ task cũ nhất trong queue rồi thử lại).

**Vì sao không dùng `Executors.newXxx` trong production?** `newFixedThreadPool` và `newSingleThreadExecutor` dùng queue không giới hạn: downstream chậm thì task dồn tới OOM mà không có tín hiệu reject nào. `newCachedThreadPool` có max = `Integer.MAX_VALUE` với `SynchronousQueue` (không có sức chứa): tải đột biến là tạo hàng nghìn thread. Vấn đề không phải `Executors` sai, mà là nó **giấu** các quyết định về giới hạn và quá tải. Hãy tạo `ThreadPoolExecutor` tường minh (queue có giới hạn, reject policy, tên thread), hoặc trong Spring dùng `ThreadPoolTaskExecutor` làm bean.

**Sizing.** Công thức khởi điểm (JCIP): `N_threads = N_cpu × U_cpu × (1 + W/C)` với W/C là tỷ lệ thời gian chờ trên thời gian tính. CPU-bound thì xấp xỉ số core; IO-bound thì nhiều hơn (8 core, chờ 90 ms tính 10 ms → 80 thread). Nhưng thực tế bị chặn bởi tài nguyên downstream: pool 200 thread gọi DB mà HikariCP chỉ có 10 connection thì 190 thread ngồi chờ. Dùng **Little's Law** (concurrency = throughput × latency) để ước lượng, rồi load test. Tách pool theo loại việc (**bulkhead**) để một downstream chậm không làm cạn thread của cả hệ thống.

**Shutdown:** `shutdown()` ngừng nhận task mới, cho task hiện có chạy hết, **không chờ**; `shutdownNow()` gửi interrupt cho worker và trả về danh sách task chưa chạy; `awaitTermination(timeout)` chặn chờ. Mẫu chuẩn: `shutdown()`, chờ có timeout, hết kiên nhẫn mới `shutdownNow()`. Từ Java 19, `close()` gộp shutdown và chờ, dùng được với try-with-resources.

**Trả lời phỏng vấn:** *"`ThreadPoolExecutor` có 7 tham số: core, max, keepAlive kèm đơn vị, queue, thread factory và reject handler. Khi submit, nó tạo thread nếu chưa đủ core, rồi đưa vào queue, queue đầy mới tạo thêm tới max, đạt max thì reject. Vì xếp hàng trước tăng thread sau, queue không giới hạn làm max vô nghĩa và dồn task tới OOM, đó là bẫy của `newFixedThreadPool`. Tôi luôn dùng queue có giới hạn, đặt tên thread, và thường chọn `CallerRunsPolicy` để có backpressure."*

▶ Chạy thử: [`executor/ThreadPoolSubmitFlowDemo.java`](../03-concurrency/examples/src/main/java/com/tutorial/concurrency/executor/ThreadPoolSubmitFlowDemo.java) — submit đúng 7 task vào pool core=2/max=4/queue=2, in ra RUN / QUEUE / RUN vượt core / REJECT khớp bảng trên; thử đổi queue sang `new LinkedBlockingQueue<>()` để thấy pool không bao giờ vượt 2 thread.

📖 Chi tiết: [Phần 2](../03-concurrency/03-executor-completablefuture.md#phần-2-threadpoolexecutor--tham-số-và-luồng-xử-lý-khi-submit), [Phần 3](../03-concurrency/03-executor-completablefuture.md#phần-3-vì-sao-không-dùng-executorsnewxxx-trong-production), [Phần 4](../03-concurrency/03-executor-completablefuture.md#phần-4-sizing-thread-pool) và [Phần 5 của file 3.3](../03-concurrency/03-executor-completablefuture.md#phần-5-shutdown-exception-giám-sát)

---

## 10. CompletableFuture

**Vấn đề.** `Future` chỉ cho lấy kết quả bằng cách chặn ở `get()` hoặc hỏi `isDone()`: không callback, không nối chuỗi, không kết hợp nhiều future, không xử lý lỗi theo pipeline. Trang chi tiết đơn hàng cần lấy order (300 ms), rồi lấy customer và shipping song song: với `Future` bạn phải tự `get()` từng bước, chặn thread. **`CompletableFuture`** (CF, Java 8) cho phép mô tả pipeline "lấy order, rồi thì lấy customer và shipping song song, rồi thì ghép lại", thư viện tự chạy bước sau khi bước trước xong.

> 💡 Liên hệ .NET: CF gần nhất với `Task<T>`, nhưng Java không có `async/await` nên bạn nối callback bằng `thenApply`, `thenCompose`...

**Các phép biến đổi chính:**

- `thenApply(fn)`: biến đổi kết quả (giống `map`).
- `thenCompose(fn)`: khi bước sau **cũng là async** và trả về CF (giống `flatMap`). Dùng `thenApply` ở đây sẽ ra `CF<CF<U>>` lồng hai lớp.
- `thenCombine(other, fn)`: chờ hai future chạy song song rồi gộp kết quả.
- `allOf(...)`: hoàn thành khi tất cả xong nhưng trả `CF<Void>`, **không trả kết quả**; phải `join()` từng future sau đó. `anyOf(...)` lấy future xong đầu tiên, kể cả khi nó xong bằng lỗi.
- `orTimeout` (hoàn thành bằng `TimeoutException`) và `completeOnTimeout` (hoàn thành bằng giá trị mặc định), từ Java 9.

```java
CompletableFuture<Order> orderF = CompletableFuture.supplyAsync(() -> fetchOrder(id), ioPool);
CompletableFuture<Customer> customerF = orderF.thenCompose(o ->
        CompletableFuture.supplyAsync(() -> fetchCustomer(o.customerId()), ioPool));
CompletableFuture<Shipping> shippingF = orderF.thenApplyAsync(o -> fetchShipping(o.id()), ioPool)
        .completeOnTimeout(new Shipping("UNKNOWN"), 500, TimeUnit.MILLISECONDS); // chậm thì degrade
OrderPage page = CompletableFuture.allOf(customerF, shippingF)
        .thenApply(v -> new OrderPage(orderF.join(), customerF.join(), shippingF.join()))
        .orTimeout(2, TimeUnit.SECONDS)
        .join();
```

**Xử lý lỗi.** Khi một stage lỗi, các stage "đường vui" phía sau (`thenApply`, `thenCompose`...) bị **bỏ qua**, lỗi chảy thẳng tới stage xử lý lỗi đầu tiên. Exception ở đó thường bị bọc trong **`CompletionException`**, phải `getCause()` trước khi kiểm tra kiểu.

| Method | Khi nào chạy | Đổi kết quả? | Giống |
|---|---|---|---|
| `exceptionally(ex -> v)` | Chỉ khi lỗi | Có, trả giá trị thay thế | `catch` |
| `handle((r, ex) -> v)` | Luôn chạy | Có | `catch` kèm xử lý nhánh thành công |
| `whenComplete((r, ex) -> {})` | Luôn chạy | Không, lỗi vẫn lan tiếp | `finally` |

`get()` ném checked `ExecutionException`; `join()` ném unchecked `CompletionException`, tiện hơn trong lambda.

**Chọn executor (câu hỏi senior).** Bản `*Async` không truyền executor chạy trên **`ForkJoinPool.commonPool()`**, dùng chung cho cả JVM (parallel stream cũng dùng nó) và có số thread ≈ số core trừ 1. Đặt việc chặn I/O vào đó sẽ làm cạn common pool, kéo chậm mọi thứ khác. Trên pod 1–2 CPU, khi parallelism của common pool nhỏ hơn 2, CF còn chuyển sang tạo **một thread mới cho mỗi task**. Vì vậy với I/O **luôn truyền executor riêng**. Callback không có hậu tố Async (`thenApply`) chạy trên thread đã hoàn thành future (hoặc ngay trên thread gọi nếu future đã xong), nên nếu thread đó là event loop của HTTP client thì đừng làm việc chặn trong callback. Thread của pool cũng **không mang ThreadLocal context** (MDC, SecurityContext).

> ⚠️ Bẫy: `cf.cancel(true)` và `orTimeout` **không dừng task thật**; chúng chỉ hoàn thành CF bằng exception, code bên dưới vẫn chạy và vẫn chiếm thread. Muốn giải phóng tài nguyên thật thì đặt timeout ở tầng client (connect/read timeout của HTTP client, query timeout của JDBC). Thêm một anti-pattern nguy hiểm: gọi `cf2.join()` bên trong một stage của cùng pool có thể gây thread-starvation deadlock; hãy dùng `thenCombine`.

**Trả lời phỏng vấn:** *"`CompletableFuture` mô tả pipeline bất đồng bộ: `thenApply` là map, `thenCompose` là flatMap khi bước sau cũng async, `thenCombine` gộp hai future song song, `allOf` chờ tất cả nhưng không trả kết quả. Lỗi bỏ qua các stage thường cho tới `exceptionally` hoặc `handle`, và bị bọc trong `CompletionException` nên phải unwrap. Bản Async mặc định chạy trên common pool dùng chung toàn JVM, nên với I/O tôi luôn truyền executor riêng. Và `cancel` hay `orTimeout` không dừng task thật, phải đặt timeout ở HTTP client hay JDBC."*

▶ Chạy thử: [`executor/CompletableFutureDemo.java`](../03-concurrency/examples/src/main/java/com/tutorial/concurrency/executor/CompletableFutureDemo.java) — xem `supplyAsync` rơi vào commonPool, các phép `thenCompose`/`thenCombine`/`allOf`, xử lý lỗi và callback chạy ở thread nào.

📖 Chi tiết: [Phần 8 của file 3.3](../03-concurrency/03-executor-completablefuture.md#phần-8-completablefuture-chuyên-sâu)

---

## 11. ConcurrentHashMap

**Vấn đề.** `HashMap` không có đồng bộ: hai thread cùng `put` vào một bin rỗng, cả hai cùng thấy rỗng, node ghi sau đè mất node ghi trước. Ở Java 7, hai thread cùng resize còn có thể tạo vòng lặp trong linked list khiến `get()` lặp vô hạn, CPU 100%. `Hashtable` và `Collections.synchronizedMap` an toàn nhưng khóa cả map, mỗi lúc chỉ một thread đọc hoặc ghi.

**Cơ chế của CHM Java 8+.** Bỏ hẳn Segment của Java 7 (16 segment, mỗi segment một `ReentrantLock`), đẩy khóa xuống **từng bin**:

1. Bin rỗng: chèn bằng **CAS**, không khóa gì.
2. Bin có dữ liệu: `synchronized` **chỉ trên node đầu** của bin đó. Hai thread ghi vào hai bin khác nhau chạy song song hoàn toàn.
3. Bin dài (từ 8 node, mảng từ 64 ô): chuyển thành cây đỏ-đen để tìm `O(log n)`.
4. Đang resize: thread đến `put` sẽ **đi giúp** chuyển dữ liệu sang mảng mới thay vì đứng chờ.
5. `get()` **không khóa**, dựa vào đọc volatile.
6. Đếm size theo ý tưởng `LongAdder`; `size()` chỉ là ước lượng khi có cập nhật đồng thời.

**Vì sao CHM cấm `null`?** Trong môi trường đồng thời, `get(key) == null` là mơ hồ: không có key, hay có key với value null? Với `HashMap` bạn gọi thêm `containsKey`, nhưng với CHM thread khác có thể chen vào giữa hai lời gọi. Cấm `null` để `null` luôn có nghĩa duy nhất là "không có".

**Pitfall lớn nhất: mỗi method thread-safe, nhưng ghép hai lời gọi thì không.**

```java
// SAI: get-then-put, hai thread cùng đọc 5, cùng ghi 6
map.put("a", map.getOrDefault("a", 0) + 1);
// ĐÚNG: đọc, tính, ghi trong khi giữ khóa của bin
map.merge("a", 1, Integer::sum);
counts.computeIfAbsent("a", k -> new LongAdder()).increment();
```

Hàm truyền vào `compute*`/`merge` chạy **trong khi giữ khóa bin**, nên phải ngắn: không I/O, không gọi network, và không được sửa chính map bên trong (Java 9+ ném `IllegalStateException("Recursive update")`, Java 8 có thể treo). Iterator của CHM là **weakly consistent**: không bao giờ ném `ConcurrentModificationException`.

**Trả lời phỏng vấn:** *"`HashMap` mất cập nhật khi hai thread ghi cùng bin, Java 7 còn có thể lặp vô hạn khi resize. CHM Java 8 bỏ segment: bin rỗng chèn bằng CAS, bin có dữ liệu thì `synchronized` trên node đầu, bin dài thành cây đỏ-đen, resize thì nhiều thread cùng giúp, `get` không khóa. CHM cấm null vì `get` trả null sẽ mơ hồ. Thao tác ghép như kiểm tra rồi put phải dùng `computeIfAbsent` hay `merge`, và hàm truyền vào phải ngắn vì chạy khi giữ khóa bin."*

▶ Chạy thử: [`collections/ConcurrentHashMapDemo.java`](../03-concurrency/examples/src/main/java/com/tutorial/concurrency/collections/ConcurrentHashMapDemo.java) — cả `HashMap` lẫn CHM kiểu "get rồi put" đều mất cập nhật; `merge`/`compute`/`LongAdder` cho kết quả đúng.

📖 Chi tiết: [Phần 1 của file 3.4](../03-concurrency/04-concurrent-collections-virtual-threads.md#phần-1-concurrenthashmap-internals)

---

## 12. CountDownLatch và Semaphore

**`CountDownLatch`: chờ N sự kiện, dùng một lần.** Bài toán: ứng dụng khởi động 3 service con song song, thread chính phải chờ cả 3 sẵn sàng mới mở cổng. Latch là bộ đếm lùi khởi tạo bằng N; các thread gọi `countDown()` (không bị chặn); thread gọi `await()` chờ tới khi bộ đếm về 0. Bộ đếm **không reset được**.

```java
CountDownLatch ready = new CountDownLatch(3);
// mỗi service: try { start(); } finally { ready.countDown(); }   // luôn trong finally
if (!ready.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("Khởi động quá lâu");
```

Use case hay gặp khác: "cổng xuất phát" trong test (latch count 1 để thả tất cả thread cùng lúc nhằm tái hiện race condition). Nếu cần các thread **chờ lẫn nhau** qua nhiều vòng thì dùng `CyclicBarrier` (tự reset, có barrier action).

**`Semaphore`: giới hạn số truy cập đồng thời.** Bài toán: API đối tác chỉ cho tối đa 10 kết nối đồng thời, trong khi bạn có 200 thread. Semaphore quản lý một số "giấy phép": `acquire()` lấy một cái (hết thì chờ), `release()` trả lại.

```java
private final Semaphore permits = new Semaphore(10);

if (!permits.tryAcquire(500, TimeUnit.MILLISECONDS)) throw new IllegalStateException("Quá tải");
try {
    return doHttpCall(req);
} finally {
    permits.release();   // chỉ release khi đã acquire thành công
}
```

Semaphore **không có owner**: thread nào cũng `release` được, nên `release` thừa sẽ làm số permit tăng vượt con số ban đầu, một lỗi rất khó phát hiện. Semaphore chính là công cụ để **giới hạn concurrency tới downstream khi dùng virtual thread** (Phần 13).

**Trả lời phỏng vấn:** *"`CountDownLatch` là bộ đếm lùi dùng một lần: thread `countDown` không bị chặn, thread `await` chờ tới khi về 0, tôi dùng để chờ khởi tạo hoặc làm cổng xuất phát trong test; luôn `countDown` trong finally và `await` có timeout. `CyclicBarrier` thì các thread chờ lẫn nhau và dùng lại được. `Semaphore` giới hạn số truy cập đồng thời, không có owner nên phải `release` trong finally và chỉ khi đã acquire thành công."*

▶ Chạy thử: [`synchronizers/SynchronizersDemo.java`](../03-concurrency/examples/src/main/java/com/tutorial/concurrency/synchronizers/SynchronizersDemo.java) — `CountDownLatch` chờ 3 nguồn dữ liệu, `CyclicBarrier` theo vòng, `Semaphore` tối đa 3 phiên; thử bỏ `release()` để thấy rò permit làm các thread sau bị chặn.

📖 Chi tiết: [Phần 4 của file 3.4](../03-concurrency/04-concurrent-collections-virtual-threads.md#phần-4-synchronizers--countdownlatch-cyclicbarrier-semaphore-phaser-exchanger)

---

## 13. Virtual threads

**Vấn đề.** Mô hình thread-per-request (Servlet, Spring MVC) dễ viết và dễ debug, nhưng mỗi platform thread ánh xạ 1-1 với thread hệ điều hành, stack cố định cỡ 1 MB, nên server chỉ chạy được vài nghìn thread. Khi request dành phần lớn thời gian chờ I/O, server bị giới hạn bởi **số thread** chứ không phải CPU: Tomcat 200 thread, mỗi request 200 ms (190 ms chờ DB) thì tối đa khoảng 1000 request/giây trong khi CPU gần như rảnh. Giải pháp cũ là async/reactive, nhưng code thành chuỗi callback khó đọc, stack trace vô nghĩa.

**Virtual thread** (final ở **Java 21**, JEP 444) giữ nguyên code chặn tuần tự nhưng làm thread **rẻ đến mức tạo được hàng triệu**. Cơ chế mount/unmount:

1. Virtual thread là một `Thread` thật, được JVM **mount** lên một số ít **carrier thread** (platform thread do một `ForkJoinPool` riêng quản lý, số lượng mặc định bằng số core).
2. Khi gặp thao tác chặn mà JDK hỗ trợ (socket I/O, `sleep`, `BlockingQueue.take`, `ReentrantLock`...), JDK **unmount** nó: stack frame được lưu ra heap, carrier đi chạy virtual thread khác.
3. Khi I/O sẵn sàng, virtual thread được mount lại, **có thể trên carrier khác**, và chạy tiếp từ đúng chỗ đã dừng.

```java
try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
    IntStream.range(0, 100_000).forEach(i -> executor.submit(() -> {
        Thread.sleep(Duration.ofSeconds(1));   // unmount, không chiếm carrier
        return i;
    }));
}   // ~1 giây cho 100.000 task; pool 200 platform thread sẽ mất ~500 giây
```

**Khi nào dùng:** server thread-per-request phần lớn thời gian chờ I/O, fan-out nhiều lời gọi I/O song song, thay code reactive phức tạp. **Không có lợi:** tác vụ CPU-bound (số carrier bằng số core, virtual thread không làm CPU nhanh hơn). Virtual thread **tăng throughput, không giảm latency** của từng request.

**Pinning** là khi virtual thread **không thể unmount** lúc chặn, nên carrier bị chặn theo. Nhiều virtual thread cùng bị pin là toàn bộ carrier (chỉ bằng số core) bị chiếm hết, ứng dụng gần như treo. Nguyên nhân chính: **chặn bên trong `synchronized` trên JDK 21–23** (monitor gắn với carrier nên không tách ra được); **JDK 24 (JEP 491) đã sửa** điểm này. Gọi native/JNI vẫn gây pin ở mọi phiên bản. Phát hiện bằng JFR event `jdk.VirtualThreadPinned` (hoặc `-Djdk.tracePinnedThreads=full` trên JDK 21–23). Giảm thiểu trên Java 21: thay `synchronized` bao quanh I/O bằng `ReentrantLock`, nâng cấp driver/thư viện, hoặc lên JDK 24+.

**Quy tắc vàng:**
1. **Không pool virtual thread.** Pool tồn tại để chia sẻ tài nguyên đắt; virtual thread không đắt, hãy tạo mới cho mỗi task.
2. **Giới hạn tài nguyên, không giới hạn thread.** Muốn tối đa 50 lời gọi tới DB/API thì dùng `Semaphore(50)` hoặc connection pool.
3. **Downstream bị dồn tải.** Trước đây pool 200 thread của Tomcat vô tình giới hạn concurrency; bật virtual thread là 10.000 request cùng xếp hàng ở HikariCP và timeout lấy connection hàng loạt.

Spring Boot 3.2+ bật bằng `spring.threads.virtual.enabled=true`: Tomcat/Jetty xử lý request trên virtual thread, `@Async` và `@Scheduled` cũng dùng virtual thread.

> ⚠️ Bẫy: nói "`synchronized` luôn gây pinning" là sai; chỉ khi **chặn bên trong** `synchronized` và chỉ trên JDK 21–23. Khối `synchronized` ngắn chỉ tính toán trong bộ nhớ thì không đáng ngại.
>
> 💡 Liên hệ .NET: .NET giải bài toán I/O bằng compiler (`async/await`, phải đánh dấu async lan khắp call stack); Java giải bằng runtime, code chặn bình thường.

**Trả lời phỏng vấn:** *"Virtual thread, final ở Java 21, là thread nhẹ do JVM quản lý, chạy M:N trên vài carrier thread. Khi chặn I/O, nó unmount: stack lưu ra heap, carrier đi chạy virtual thread khác, rồi mount lại sau, có thể trên carrier khác. Nhờ vậy giữ code chặn tuần tự mà vẫn có hàng triệu thread cho việc I/O-bound; nó không giúp CPU-bound và không giảm latency. Trên JDK 21–23, chặn trong `synchronized` gây pinning, JDK 24 đã sửa. Tôi không pool virtual thread mà giới hạn downstream bằng `Semaphore` hay connection pool."*

▶ Chạy thử: [`virtualthreads/VirtualThreadsDemo.java`](../03-concurrency/examples/src/main/java/com/tutorial/concurrency/virtualthreads/VirtualThreadsDemo.java) — 10.000 tác vụ chặn: pool 200 platform thread mất khoảng 6 giây, virtual thread dưới 1 giây; thử thay `sleep` bằng vòng lặp CPU để thấy ưu thế biến mất.

📖 Chi tiết: [Phần 5 của file 3.4](../03-concurrency/04-concurrent-collections-virtual-threads.md#phần-5-virtual-threads-project-loom-java-21)

---

## 14. ThreadLocal và memory leak trong thread pool

**Vấn đề.** Một request đi qua controller, service, repository, logger, và ở tầng nào cũng cần biết "user hiện tại", "traceId". Truyền qua tham số mọi method thì rườm rà. Trong mô hình servlet, một request chạy trọn trên một thread, nên ta gắn context vào thread: `ThreadLocal<T>` là biến mà **mỗi thread thấy một giá trị riêng**. Spring dùng nó rất nhiều: `SecurityContextHolder`, `TransactionSynchronizationManager` (lý do `@Transactional` không lan sang thread khác), `MDC` của logging.

**Cơ chế.** Dữ liệu không nằm trong `ThreadLocal`, mà nằm trong **`ThreadLocalMap` của từng object `Thread`**; `ThreadLocal` chỉ đóng vai trò **key**. Key là **weak reference** (không ngăn GC thu hồi `ThreadLocal`), còn **value là strong reference**: nó sống tới khi thread chết, hoặc bạn tự `remove()`.

**Vì sao leak trong thread pool?** Thread của pool (Tomcat khoảng 200 thread) sống bằng tuổi thọ ứng dụng, nên value không `remove()` cũng sống mãi. Thêm nữa, `ThreadLocal` thường khai báo `static` nên key luôn được class giữ, cơ chế weak key không giúp gì. Hậu quả tệ nhất **không phải bộ nhớ mà là bảo mật**:

```
 Thread "http-nio-8080-exec-7" (tái sử dụng)
 Request 1 (admin):  UserContext.set("admin"), exception → bỏ qua dòng clear()
 Request 2 (ẩn danh): không set gì, UserContext.get() → "admin"   ← lộ quyền admin!
```

Khi redeploy trên Tomcat, value còn giữ ClassLoader của webapp cũ, sau vài lần redeploy là `OutOfMemoryError: Metaspace`. Mẫu bắt buộc: **`remove()` trong `finally`** ngay tại nơi đã `set`.

```java
try {
    UserContext.set(extractUser(req));
    chain.doFilter(req, res);
} finally {
    UserContext.clear();   // ThreadLocal.remove(), chạy cả khi có exception
    MDC.clear();
}
```

**Với code bất đồng bộ:** `@Async`, `CompletableFuture.supplyAsync` chạy trên thread khác nên **không có** context của thread gọi (mất SecurityContext, mất traceId). Phải chủ động copy bằng Spring `TaskDecorator` hoặc context propagation của Micrometer. Đừng dùng `InheritableThreadLocal` với pool: worker được tạo một lần và giữ giá trị của task đã kích hoạt việc tạo nó, các task sau nhận nhầm context.

**Trả lời phỏng vấn:** *"Dữ liệu của `ThreadLocal` nằm trong `ThreadLocalMap` của từng thread, `ThreadLocal` chỉ là key; key là weak reference nhưng value là strong reference. Trong thread pool thread sống mãi nên value sống mãi, và `ThreadLocal` thường là static nên weak key vô dụng. Hậu quả tệ nhất là request sau đọc được dữ liệu của request trước, nên tôi luôn `remove()` trong `finally`. Context cũng không đi theo sang `@Async` hay `CompletableFuture`; phải truyền bằng `TaskDecorator`, không dùng `InheritableThreadLocal` với pool."*

▶ Chạy thử: [`threadlocal/ThreadLocalLeakDemo.java`](../03-concurrency/examples/src/main/java/com/tutorial/concurrency/threadlocal/ThreadLocalLeakDemo.java) — quên `remove()` trong pool, request ẩn danh thấy tài khoản của request trước.

📖 Chi tiết: [Phần 8 của file 3.1](../03-concurrency/01-thread-co-ban-va-dong-bo.md#phần-8-threadlocal-và-memory-leak-trong-thread-pool)

---

## Câu hỏi phỏng vấn hay gặp nhất

**Q1. `synchronized` đảm bảo điều gì?**
<details><summary>Đáp án</summary>

Hai điều: mutual exclusion (một thread trong critical section tại một thời điểm) và visibility (thay đổi trước khi nhả lock được thread lấy cùng lock sau đó nhìn thấy). Nhiều người chỉ nói vế đầu. Vế thứ hai giải thích vì sao getter cũng phải đồng bộ. Lock còn reentrant, nên method synchronized gọi method synchronized khác trên cùng object không tự deadlock.

</details>

**Q2. Static synchronized method và instance synchronized method có chặn nhau không?**
<details><summary>Đáp án</summary>

Không. Instance method khóa trên `this`, static method khóa trên object `Class`, đó là hai lock khác nhau. Hệ quả: nếu cả hai cùng sửa một field static thì vẫn có race condition dù cả hai đều có `synchronized`.

</details>

**Q3. `sleep()` và `wait()` khác nhau thế nào?**
<details><summary>Đáp án</summary>

`sleep()` là static method của `Thread`, không cần giữ lock và **không nhả** lock đang giữ. `wait()` là method của `Object`, phải giữ monitor của object đó và **nhả** nó trong lúc chờ, thức dậy khi được `notify` (hoặc interrupt, timeout, spurious wakeup) rồi phải giành lại monitor. Điểm cộng: nhắc `wait()` luôn đặt trong vòng `while`.

</details>

**Q4. Thread đang chờ `ReentrantLock` và thread đang đọc socket có trạng thái gì?**
<details><summary>Đáp án</summary>

Chờ `ReentrantLock` là `WAITING` (hoặc `TIMED_WAITING` với `tryLock` có timeout), vì bên trong dùng `LockSupport.park()`; `BLOCKED` chỉ dành cho chờ vào `synchronized`. Thread đọc socket là `RUNNABLE`, vì nó đang trong lời gọi native. Điều này quan trọng khi đọc thread dump: nhiều thread `RUNNABLE` ở `socketRead0` nghĩa là đang chờ downstream, không phải CPU bận.

</details>

**Q5. Xử lý `InterruptedException` thế nào cho đúng?**
<details><summary>Đáp án</summary>

Ném tiếp nếu method được phép khai báo `throws`; nếu không thì gọi `Thread.currentThread().interrupt()` để khôi phục cờ rồi thoát. Lý do: khi exception được ném, cờ interrupt đã bị xóa, nuốt exception là xóa luôn yêu cầu dừng, khiến `shutdownNow()` không tắt được task.

</details>

**Q6. Vì sao `volatile int count; count++` không thread-safe?**
<details><summary>Đáp án</summary>

Vì `count++` là ba bước đọc, cộng, ghi; `volatile` chỉ đảm bảo mỗi lần đọc/ghi đơn lẻ được nhìn thấy và có thứ tự, không ngăn thread khác chen vào giữa lần đọc và lần ghi. Sửa bằng `AtomicInteger.incrementAndGet()`, `LongAdder` hoặc `synchronized`.

</details>

**Q7. Happens-before là gì? Kể vài quy tắc.**
<details><summary>Đáp án</summary>

Là quan hệ trong JMM: nếu A happens-before B thì B thấy mọi kết quả của A. Nó không phải thứ tự thời gian thật. Các quy tắc: program order trong một thread, unlock monitor trước lần lock sau, ghi volatile trước lần đọc sau, `start()` trước mọi việc trong thread, mọi việc trong thread trước `join()` trả về, và transitivity. Điểm cộng: nhắc DRF-SC, chương trình không có data race thì chạy như tuần tự nhất quán.

</details>

**Q8. Giải thích vì sao double-checked locking cần `volatile`.**
<details><summary>Đáp án</summary>

`new Singleton()` gồm cấp phát, chạy constructor, gán reference, và JIT/CPU có thể gán reference trước khi constructor xong. Thread khác ở lần check đầu không lấy lock nên không có happens-before, có thể thấy reference khác null nhưng object dở dang. `volatile` tạo happens-before và cấm reorder đó (đúng từ Java 5). Điểm cộng: đề xuất holder idiom hoặc enum thay thế.

</details>

**Q9. `synchronized` vs `ReentrantLock`, chọn cái nào?**
<details><summary>Đáp án</summary>

Mặc định chọn `synchronized` vì đơn giản và không thể quên unlock; hiệu năng hai bên tương đương ở JDK hiện đại. Chọn `ReentrantLock` khi cần `tryLock` có timeout, `lockInterruptibly`, fairness hoặc nhiều `Condition`. Khi dùng phải `lock()` ngoài `try` và `unlock()` trong `finally`.

</details>

**Q10. `LongAdder` khác `AtomicLong` thế nào? Khi nào dùng?**
<details><summary>Đáp án</summary>

`AtomicLong` dùng một ô nhớ, tranh chấp cao thì CAS thất bại và retry liên tục. `LongAdder` chia ra nhiều cell, mỗi thread cộng vào cell riêng, `sum()` cộng lại. Dùng `LongAdder` cho counter metrics ghi nhiều đọc ít; dùng `AtomicLong` khi cần giá trị chính xác ngay hoặc sinh ID, vì `LongAdder` không có `incrementAndGet` và `sum()` không phải snapshot nguyên tử.

</details>

**Q11. Deadlock là gì? Thiết kế chuyển tiền giữa hai tài khoản không deadlock.**
<details><summary>Đáp án</summary>

Deadlock là các thread giữ lock và chờ lock của nhau thành vòng, cần đủ 4 điều kiện Coffman. Chuyển tiền: luôn khóa tài khoản có id nhỏ trước (lock ordering), nên hai giao dịch ngược chiều cùng khóa theo một thứ tự, không thể có vòng. Phương án khác là `tryLock` có timeout kèm random backoff. Phát hiện bằng `jstack` hoặc `ThreadMXBean.findDeadlockedThreads()`; JVM không tự phá deadlock.

</details>

**Q12. Khi submit một task, `ThreadPoolExecutor` xử lý ra sao?**
<details><summary>Đáp án</summary>

Chưa đủ core thì tạo thread mới; đủ core thì đưa vào queue; queue đầy thì tạo thêm thread tới max; đạt max thì gọi reject handler. Điểm phản trực giác: xếp hàng trước, tăng thread sau, nên với queue không giới hạn thì pool không bao giờ vượt core và `maximumPoolSize` vô nghĩa.

</details>

**Q13. Vì sao không nên dùng `Executors.newFixedThreadPool` và `newCachedThreadPool` trong production?**
<details><summary>Đáp án</summary>

`newFixedThreadPool` dùng `LinkedBlockingQueue` không giới hạn: downstream chậm thì task dồn tới OOM mà không có tín hiệu reject. `newCachedThreadPool` có max bằng `Integer.MAX_VALUE`: tải đột biến tạo hàng nghìn thread. Nên tạo `ThreadPoolExecutor` tường minh với queue có giới hạn, reject policy, thread factory đặt tên. Điểm cộng: kể ca thực tế "OOM, heap dump có hàng triệu `FutureTask`" chính là triệu chứng của queue không giới hạn.

</details>

**Q14. `CallerRunsPolicy` hoạt động thế nào và vì sao hay được chọn?**
<details><summary>Đáp án</summary>

Khi pool quá tải, thread gọi `submit` tự chạy task đó. Trong lúc bận chạy, nó không submit thêm được, nên tốc độ đổ việc tự giảm: đó là backpressure tự nhiên, thay vì mất task hay OOM. Cần lưu ý nếu caller là thread HTTP của Tomcat thì request đó bị chậm theo.

</details>

**Q15. `thenApply` vs `thenCompose`?**
<details><summary>Đáp án</summary>

`thenApply` biến đổi kết quả đồng bộ (giống `map`). `thenCompose` dùng khi hàm trả về một `CompletableFuture`, tức bước sau cũng async (giống `flatMap`). Dùng `thenApply` với hàm trả CF sẽ ra `CompletableFuture<CompletableFuture<T>>` lồng hai lớp.

</details>

**Q16. Executor mặc định của `supplyAsync` là gì? Có vấn đề gì?**
<details><summary>Đáp án</summary>

Là `ForkJoinPool.commonPool()`, dùng chung toàn JVM với số thread khoảng số core trừ 1. Đặt việc chặn I/O vào đó làm cạn common pool, kéo chậm parallel stream và các CF khác; trên container 1–2 CPU, CF còn chuyển sang tạo thread mới cho mỗi task. Vì vậy với I/O luôn truyền executor riêng. Điểm cộng: nhắc `cancel`/`orTimeout` không dừng task thật.

</details>

**Q17. `ConcurrentHashMap` Java 8 hoạt động thế nào? Vì sao cấm null?**
<details><summary>Đáp án</summary>

Bin rỗng chèn bằng CAS, bin có dữ liệu thì `synchronized` trên node đầu, bin dài thành cây đỏ-đen, resize nhiều thread cùng giúp, `get` không khóa. Cấm null vì trong môi trường đồng thời `get` trả null sẽ mơ hồ (không có key hay value là null) và không kiểm tra lại nguyên tử được. Thao tác ghép phải dùng `merge`/`compute*`.

</details>

**Q18. Virtual thread là gì? Có nên tạo pool virtual thread không?**
<details><summary>Đáp án</summary>

Là thread nhẹ do JVM quản lý (final ở Java 21), chạy M:N trên vài carrier thread, unmount khi chặn I/O nên tạo được hàng triệu thread cho việc I/O-bound. Không nên pool, vì pool để chia sẻ tài nguyên đắt mà virtual thread rất rẻ. Muốn giới hạn thì giới hạn tài nguyên downstream bằng `Semaphore` hoặc connection pool.

</details>

**Q19. Bật virtual threads trong Spring MVC xong thì lỗi timeout lấy connection DB hàng loạt. Vì sao?**
<details><summary>Đáp án</summary>

Trước đây pool 200 thread của Tomcat vô tình giới hạn số request đồng thời. Bật virtual thread thì hàng nghìn request cùng lúc đổ xuống HikariCP chỉ có vài chục connection, nên chờ connection quá hạn. Khắc phục bằng giới hạn concurrency (`Semaphore`, `spring.task.execution.simple.concurrency-limit`), rate limit, cấu hình timeout và giám sát pool. Ngoài ra kiểm tra pinning nếu đang ở JDK 21–23.

</details>

**Q20. Một service thỉnh thoảng trả về thông tin của user khác. Bạn nghi ngờ điều gì?**
<details><summary>Đáp án</summary>

Nghi ngờ đầu tiên là `ThreadLocal` không được `remove()`: thread của pool được tái sử dụng, request sau đọc được context của request trước (thường khi có exception làm bỏ qua dòng clear). Sửa bằng `remove()` trong `finally` ngay nơi `set`. Nghi ngờ thứ hai là state dùng chung trong bean singleton (field instance của bean bị nhiều request ghi).

</details>

---

## Bẫy kinh điển (tóm tắt)

1. **"`volatile` làm biến thread-safe."** Sai, vì `volatile` chỉ cho visibility và ordering, không làm thao tác ghép như `count++` hay check-then-act nguyên tử. Nói đúng: volatile cho cờ trạng thái và publish object immutable; đếm thì dùng atomic hoặc lock.

2. **"Thread chờ lock luôn ở trạng thái `BLOCKED`."** Chỉ đúng với `synchronized`. Thread chờ `ReentrantLock` là `WAITING` vì dùng `LockSupport.park()`, và thread chờ I/O socket là `RUNNABLE`. Đọc sai trạng thái thì chẩn đoán thread dump sai.

3. **Nuốt `InterruptedException` bằng `e.printStackTrace()`.** Cờ interrupt đã bị xóa khi exception được ném, nên nuốt nó là mất luôn yêu cầu dừng và pool không tắt gọn được. Đúng: ném tiếp, hoặc `Thread.currentThread().interrupt()` rồi thoát.

4. **"Pool tăng thread lên max trước rồi mới xếp hàng."** Ngược lại: `ThreadPoolExecutor` xếp hàng trước, queue đầy mới tạo thread vượt core. Vì vậy `newFixedThreadPool` với queue không giới hạn không bao giờ reject, chỉ âm thầm dồn tới OOM.

5. **"`orTimeout` hay `cancel(true)` dừng được task của `CompletableFuture`."** Chúng chỉ hoàn thành CF bằng exception, task bên dưới vẫn chạy và chiếm thread. Đúng: đặt timeout ở tầng HTTP client hoặc JDBC để giải phóng tài nguyên thật.

6. **"CHM thread-safe nên `if (!map.containsKey(k)) map.put(k, v)` là an toàn."** Mỗi method an toàn, nhưng ghép hai lời gọi thì thread khác chen vào giữa được. Đúng: dùng `putIfAbsent`, `computeIfAbsent`, `merge`, và giữ hàm truyền vào thật ngắn.

7. **"Virtual thread nhanh hơn" và "pool virtual thread để giới hạn".** Virtual thread tăng throughput cho I/O-bound, không làm CPU-bound nhanh hơn, không giảm latency. Giới hạn đúng là giới hạn tài nguyên downstream bằng `Semaphore` hoặc connection pool, không phải pool thread.

8. **"ThreadLocal leak vì key là strong reference."** Ngược lại: key là weak reference, value mới là strong reference; và với `static ThreadLocal` thì key không bao giờ bị GC nên weak key cũng không giúp gì. Cách duy nhất chắc chắn là `remove()` trong `finally`.

---

## Checklist trước buổi phỏng vấn

- [ ] Giải thích được 6 trạng thái thread, phân biệt `BLOCKED`/`WAITING`, và trạng thái của thread chờ `ReentrantLock` hay chờ socket.
- [ ] Giải thích được vì sao `count++` gây race condition và `synchronized` đảm bảo cả mutual exclusion lẫn visibility.
- [ ] Giải thích được JMM, happens-before (kể được 5 quy tắc), volatile đảm bảo gì và không đảm bảo gì, và vì sao DCL cần volatile.
- [ ] Giải thích được CAS, vòng lặp retry, ABA và khi nào chọn `LongAdder` thay `AtomicLong`.
- [ ] So sánh được `ReentrantLock` với `synchronized` và nêu mẫu `lock()` ngoài `try`, `unlock()` trong `finally`.
- [ ] Kể được 4 điều kiện Coffman, viết được bài chuyển tiền không deadlock, và biết thread-starvation deadlock trong pool.
- [ ] Đọc thuộc luồng submit của `ThreadPoolExecutor` qua ví dụ 7 task (core=2, max=4, queue=2) và giải thích vì sao `newFixedThreadPool` nguy hiểm.
- [ ] Viết được pipeline `CompletableFuture` có `thenCompose`, `thenCombine`/`allOf`, xử lý lỗi, timeout, và giải thích vì sao phải truyền executor riêng.
- [ ] Mô tả được `put` của `ConcurrentHashMap` Java 8 và vì sao CHM cấm null.
- [ ] Giải thích được virtual thread mount/unmount, pinning (JDK 21–23 và JEP 491), khi nào dùng, và vì sao giới hạn bằng `Semaphore`.
- [ ] Giải thích được vì sao `ThreadLocal` leak trong thread pool và hậu quả rò dữ liệu giữa các request.
