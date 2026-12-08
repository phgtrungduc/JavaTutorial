# 3.2. Java Memory Model, Lock và Atomic

> Mức độ ưu tiên: ⭐⭐⭐ (rất hay hỏi) — Thời gian ôn đề xuất: 5–6 giờ

## Mục lục

- [Checklist kiến thức cần nắm](#checklist-kiến-thức-cần-nắm)
- [Phần 1: Vì sao cần Java Memory Model](#phần-1-vì-sao-cần-java-memory-model)
- [Phần 2: Happens-before](#phần-2-happens-before)
- [Phần 3: volatile](#phần-3-volatile)
- [Phần 4: Double-checked locking singleton](#phần-4-double-checked-locking-singleton)
- [Phần 5: final field và safe publication](#phần-5-final-field-và-safe-publication)
- [Phần 6: ReentrantLock và Condition](#phần-6-reentrantlock-và-condition)
- [Phần 7: ReadWriteLock và StampedLock](#phần-7-readwritelock-và-stampedlock)
- [Phần 8: Atomic*, CAS, ABA, LongAdder](#phần-8-atomic-cas-aba-longadder)
- [Phần 9: Bảng chọn công cụ đồng bộ](#phần-9-bảng-chọn-công-cụ-đồng-bộ)
- [Góc nhìn từ .NET](#góc-nhìn-từ-net)
- [Câu hỏi phỏng vấn thường gặp](#câu-hỏi-phỏng-vấn-thường-gặp)
- [Bẫy thường gặp & câu hỏi follow-up](#bẫy-thường-gặp--câu-hỏi-follow-up)
- [Bài tập thực hành](#bài-tập-thực-hành)
- [Tài liệu tham khảo](#tài-liệu-tham-khảo)

## Checklist kiến thức cần nắm

- [ ] Giải thích được ba vấn đề cốt lõi của concurrency: atomicity, visibility, ordering, mỗi cái kèm một ví dụ.
- [ ] Giải thích được vì sao CPU cache, store buffer và việc compiler/JIT sắp xếp lại lệnh gây ra lỗi visibility.
- [ ] Nói được JMM là gì (JSR-133, Java 5) và định nghĩa data race theo JMM.
- [ ] Kể được các quy tắc happens-before chính (program order, monitor, volatile, thread start/join, transitivity...) và áp dụng được vào một đoạn code.
- [ ] Giải thích được `volatile` đảm bảo gì (visibility, ordering) và không đảm bảo gì (tính nguyên tử cho thao tác ghép).
- [ ] Giải thích được vì sao `count++` trên `volatile int` vẫn sai.
- [ ] Biết `long`/`double` không volatile có thể bị word tearing theo đặc tả.
- [ ] Giải thích được vì sao double-checked locking thiếu `volatile` là sai, và nêu được phương án thay thế (holder idiom, enum).
- [ ] Giải thích được ngữ nghĩa của field `final`, safe publication, và lỗi `this` escape trong constructor.
- [ ] Dùng đúng `ReentrantLock`: `lock/unlock` trong `try/finally`, `tryLock`, `lockInterruptibly`, fair và unfair.
- [ ] Dùng được `Condition`: `await/signal/signalAll`, nhiều condition trên một lock.
- [ ] Mô tả được AQS (AbstractQueuedSynchronizer) ở mức ý tưởng.
- [ ] Biết `ReentrantReadWriteLock` cho downgrade nhưng upgrade thì tự deadlock.
- [ ] Giải thích được `StampedLock`: optimistic read, không reentrant, không có Condition.
- [ ] Giải thích được CAS, `compareAndSet`, vòng lặp retry, `updateAndGet/accumulateAndGet`.
- [ ] Giải thích được ABA problem và cách dùng `AtomicStampedReference`.
- [ ] Chọn đúng giữa `LongAdder` và `AtomicLong` và giải thích được vì sao.
- [ ] Biết `VarHandle` (Java 9) là gì ở mức tổng quan.
- [ ] So sánh được với `lock`/`Monitor`, `Interlocked`, `volatile` của C#, đặc biệt chỗ `volatile` hai bên khác nhau.

---

## Phần 1: Vì sao cần Java Memory Model

### 1.1. Bài toán: chương trình không bao giờ dừng

Hãy bắt đầu bằng một chương trình mà hầu hết mọi người đều nghĩ là đúng:

```java
public class VisibilityBug {
    private static boolean stop = false; // KHÔNG volatile

    public static void main(String[] args) throws InterruptedException {
        Thread worker = new Thread(() -> {
            long i = 0;
            while (!stop) { i++; } // JIT có thể biến thành: if (!stop) while (true) i++;
            System.out.println("Dừng sau " + i);
        });
        worker.start();
        Thread.sleep(1000);
        stop = true;            // worker có thể KHÔNG BAO GIỜ thấy
        System.out.println("main đã set stop = true");
    }
}
```

Ý đồ: worker đếm trong một giây, rồi main bật cờ `stop` để worker dừng. **Kết quả chạy** trên HotSpot (với JIT bình thường): in ra `main đã set stop = true`, rồi **treo vĩnh viễn**. Dòng "Dừng sau ..." không bao giờ xuất hiện.

Main rõ ràng đã ghi `stop = true`. Vì sao worker không thấy?

Câu trả lời là: **không có gì bắt buộc worker phải thấy**. Sau vài nghìn vòng lặp, JIT compiler biên dịch vòng `while` thành mã máy. JIT nhìn vào vòng lặp và nhận ra: trong thân vòng lặp không có gì ghi vào `stop`. Theo góc nhìn của một thread, `stop` không bao giờ thay đổi, nên JIT được phép đọc `stop` **một lần** rồi biến vòng lặp thành `if (!stop) while (true) i++;`. Đây gọi là **hoisting** (kéo việc đọc biến ra khỏi vòng lặp). Từ góc nhìn đơn luồng, phép biến đổi này hoàn toàn đúng. Chỉ có điều nó phá hỏng chương trình đa luồng của bạn.

Sửa: khai báo `private static volatile boolean stop`, hoặc đọc/ghi qua `synchronized`, hoặc dùng `AtomicBoolean`. Phần còn lại của file sẽ giải thích vì sao những cách này có tác dụng.

### 1.2. Ba vấn đề của concurrency

Lỗi ở trên thuộc một trong ba loại vấn đề cốt lõi khi nhiều thread dùng chung dữ liệu:

1. **Atomicity (tính nguyên tử)**: một thao tác có bị thread khác chen vào giữa chừng không? Ví dụ `count++` thực chất là ba bước đọc, cộng, ghi; hai thread xen kẽ nhau có thể làm mất một lần tăng (xem file 3.1, Phần 5.1).
2. **Visibility (khả năng nhìn thấy)**: khi thread A ghi một giá trị, **khi nào** thread B thấy giá trị đó? Có thể là ngay lập tức, có thể là một lúc sau, và như ví dụ trên, có thể là **không bao giờ**.
3. **Ordering (thứ tự)**: các lệnh có thực sự chạy theo đúng thứ tự viết trong code không? Không nhất thiết. Compiler và CPU được phép đổi thứ tự, miễn là một thread đơn lẻ không nhận ra. Nhưng thread khác thì có thể nhận ra. Ví dụ: thread khác thấy reference tới object trước khi constructor ghi xong các field.

| Vấn đề | Câu hỏi | Ví dụ lỗi |
|---|---|---|
| **Atomicity** | Thao tác có bị chen ngang giữa chừng không? | `count++` gồm đọc, cộng, ghi; hai thread có thể mất một lần tăng |
| **Visibility** | Ghi của thread A khi nào thread B thấy? | Cờ `stop = true` không bao giờ được worker nhìn thấy |
| **Ordering** | Thứ tự chạy có giống thứ tự trong code không? | Object được publish ra ngoài trước khi constructor ghi xong field |

### 1.3. Nguồn gốc: phần cứng và compiler

Vì sao máy tính lại "làm bừa" như vậy? Vì mọi tầng đều tối ưu cho tốc độ của **một** thread.

```
   Core 0                      Core 1
 ┌──────────┐                ┌──────────┐
 │ Registers│                │ Registers│
 │ Store buf│                │ Store buf│
 │ L1 / L2  │                │ L1 / L2  │
 └────┬─────┘                └────┬─────┘
      └──────────┬────────────────┘
             L3 (shared)
                 │
               RAM
```

Đọc sơ đồ từ trên xuống: mỗi core có **register** (nhanh nhất, riêng tư hoàn toàn), một **store buffer** (hàng đợi các lệnh ghi chưa đẩy xuống cache), cache **L1/L2** riêng, rồi mới đến **L3** dùng chung và **RAM**. Đi xuống RAM chậm hơn đọc register hàng trăm lần, nên phần cứng cố gắng tránh điều đó tối đa.

Ba nguồn gây ra vấn đề:

1. **Store buffer và cache riêng.** Khi core 0 ghi `stop = true`, giá trị có thể nằm trong store buffer của core 0 một thời gian trước khi các core khác thấy. Trong khi đó, core 1 vẫn đọc giá trị cũ.
2. **CPU reordering.** CPU được phép thực hiện lệnh không theo thứ tự. Mức độ "được phép" phụ thuộc kiến trúc. **x86** dùng mô hình TSO (Total Store Order), khá chặt: chỉ cho phép một lệnh ghi bị "vượt" bởi một lệnh đọc phía sau (store→load reorder). **ARM/POWER** lỏng hơn nhiều, cho phép nhiều kiểu đổi chỗ hơn. Hệ quả thực tế: code có data race "chạy đúng trên laptop Intel" có thể sai khi deploy lên máy ARM như AWS Graviton hay Apple Silicon.
3. **Compiler/JIT tối ưu.** JIT có thể kéo việc đọc biến ra khỏi vòng lặp, giữ biến trong register thay vì đọc lại từ bộ nhớ, sắp xếp lại lệnh, miễn là kết quả **trong phạm vi một thread** không đổi. Nguyên tắc này gọi là **as-if-serial** ("như thể chạy tuần tự").

> 💡 **Hình dung đời thường**: mỗi core giống một nhân viên làm việc với **sổ tay riêng** (cache, register), thỉnh thoảng mới chép lên **bảng thông báo chung** của công ty (RAM). Nhân viên A sửa số liệu trong sổ tay của mình, nhân viên B nhìn bảng chung vẫn thấy số cũ. Hơn nữa, để làm nhanh, mỗi người còn tự đổi thứ tự công việc trong danh sách của mình, miễn là kết quả cuối cùng của *chính họ* không đổi. Không ai đảm bảo người khác nhìn thấy các thay đổi theo đúng thứ tự.

### 1.4. JMM là gì

Nếu mỗi kiến trúc CPU có luật riêng, làm sao Java giữ được lời hứa "viết một lần, chạy mọi nơi"? Câu trả lời là **Java Memory Model (JMM)**.

JMM (đặc tả trong JLS chương 17, được viết lại hoàn toàn bởi **JSR-133** cho **Java 5**) là một **hợp đồng** giữa lập trình viên và JVM. Nó không mô tả cache hay register. Nó chỉ trả lời một câu hỏi: **một lần đọc biến được phép thấy những lần ghi nào?** Và câu trả lời được định nghĩa bằng một quan hệ duy nhất: **happens-before** (Phần 2).

Phía lập trình viên: nếu bạn dùng đúng các công cụ đồng bộ để tạo quan hệ happens-before, JMM đảm bảo kết quả đúng trên mọi phần cứng. Phía JVM: trên mỗi kiến trúc, JVM tự chèn các lệnh rào chắn bộ nhớ (memory barrier) cần thiết để giữ lời hứa đó.

Ba khái niệm cần nắm:

- **Data race** (theo định nghĩa của JMM): hai truy cập vào **cùng một biến** từ **hai thread khác nhau**, **ít nhất một là ghi**, và **không được sắp thứ tự bởi happens-before**. Ví dụ `stop` ở trên: main ghi, worker đọc, không có gì nối hai việc đó lại, nên đó là data race.
- **Đảm bảo DRF-SC** (Data-Race-Free implies Sequentially Consistent): nếu chương trình **không có data race** (gọi là "correctly synchronized"), thì nó hành xử như thể **sequentially consistent**, tức là mọi thao tác của mọi thread có thể xếp thành **một thứ tự toàn cục duy nhất**, và thứ tự đó khớp với thứ tự code của từng thread. Đây là điểm mấu chốt: **bạn chỉ cần loại bỏ data race bằng happens-before, và không phải suy nghĩ về reorder của phần cứng nữa.**
- **Out-of-thin-air safety**: ngay cả khi có data race, một lần đọc không bao giờ thấy một giá trị "từ trên trời rơi xuống". Nó chỉ thấy giá trị mặc định hoặc một giá trị mà thread nào đó đã từng ghi. Ngoại lệ: `long`/`double` không volatile có thể bị **tearing** (Phần 3.1).

**Khi phỏng vấn, trả lời gọn như sau:** *"Concurrency có ba vấn đề: atomicity, visibility và ordering. Visibility và ordering sinh ra vì CPU có cache và store buffer riêng, CPU và JIT được phép sắp xếp lại lệnh miễn là một thread không nhận ra. Java Memory Model là hợp đồng định nghĩa khi nào một lần đọc được thấy một lần ghi, thông qua quan hệ happens-before. Đảm bảo quan trọng nhất là DRF-SC: chương trình không có data race thì hành xử như chạy tuần tự nhất quán, nên tôi chỉ cần loại bỏ data race bằng `volatile`, lock hay atomic, không phải suy luận về phần cứng."*

---

## Phần 2: Happens-before

### 2.1. Ý tưởng

Nếu hành động X **happens-before** hành động Y, thì mọi kết quả của X (và mọi thứ trước X) **được Y nhìn thấy**, và X được coi là sắp thứ tự trước Y.

Lưu ý quan trọng: happens-before **không** có nghĩa "X thực sự chạy trước Y về mặt thời gian". Nó là một quan hệ về **visibility và thứ tự**: nếu đồng hồ nói X chạy trước Y nhưng giữa chúng không có quan hệ happens-before, thì Y **không được đảm bảo** thấy X. Ví dụ `stop` ở Phần 1: main ghi `stop = true` sau 1 giây, worker đọc sau đó hàng tỷ lần, nhưng vì không có happens-before nên worker không được đảm bảo thấy.

> 💡 **Hình dung đời thường**: happens-before giống **biên bản bàn giao có chữ ký**. Nhân viên ca sáng (thread A) ghi vào sổ, rồi ký bàn giao (nhả lock, ghi volatile). Nhân viên ca chiều (thread B) ký nhận bàn giao (lấy lock, đọc volatile), và từ lúc đó được đảm bảo thấy mọi thứ ca sáng đã ghi. Nếu ca chiều đến làm mà không ký nhận gì cả, không ai đảm bảo họ thấy được ghi chép của ca sáng, dù ca sáng ghi từ mấy tiếng trước.

### 2.2. Các quy tắc chính

JMM định nghĩa một danh sách quy tắc tạo ra happens-before. Bạn không cần học thuộc số thứ tự, nhưng cần hiểu từng quy tắc:

1. **Program order**: trong **cùng một thread**, mỗi hành động happens-before hành động đứng sau nó trong code. Đây là lý do code đơn luồng luôn "đúng như bạn viết".
2. **Monitor lock**: việc **nhả** (unlock) monitor M happens-before mọi lần **lấy** (lock) M **sau đó**. Đây chính là phần "visibility" của `synchronized` đã nói ở file 3.1.
3. **Volatile**: một lần **ghi** biến volatile V happens-before mọi lần **đọc** V **sau đó** (đọc thấy giá trị đã ghi).
4. **Thread start**: `t.start()` happens-before mọi hành động bên trong thread `t`. Nhờ vậy, những gì bạn chuẩn bị trước khi `start()` đều được thread mới thấy.
5. **Thread termination**: mọi hành động trong thread `t` happens-before việc một thread khác phát hiện `t` đã kết thúc (`t.join()` trả về, hoặc `t.isAlive()` trả về `false`). Nhờ vậy, sau `join()` bạn đọc được kết quả thread `t` đã ghi.
6. **Interrupt**: việc gọi `t.interrupt()` happens-before lúc `t` phát hiện mình bị interrupt.
7. **Finalizer**: kết thúc constructor của một object happens-before lúc bắt đầu `finalize()` của nó.
8. **Transitivity (bắc cầu)**: nếu A hb B và B hb C thì A hb C. Quy tắc này là "keo dán" cho phép ghép các quy tắc trên lại với nhau.

| # | Quy tắc | Ý nghĩa |
|---|---|---|
| 1 | **Program order** | Trong cùng một thread, mỗi hành động happens-before hành động sau nó trong code |
| 2 | **Monitor lock** | `unlock` monitor M happens-before mọi `lock` M **sau đó** |
| 3 | **Volatile** | Ghi volatile V happens-before mọi lần đọc V **sau đó** |
| 4 | **Thread start** | `t.start()` happens-before mọi hành động trong `t` |
| 5 | **Thread termination** | Mọi hành động trong `t` happens-before việc thread khác phát hiện `t` kết thúc (`t.join()` trả về, `t.isAlive() == false`) |
| 6 | **Interrupt** | `t.interrupt()` happens-before lúc `t` phát hiện bị interrupt |
| 7 | **Finalizer** | Kết thúc constructor happens-before bắt đầu `finalize()` |
| 8 | **Transitivity** | A hb B và B hb C thì A hb C |

Thư viện `java.util.concurrent` mở rộng thêm các quy tắc (ghi trong Javadoc của package `java.util.concurrent`, mục "Memory Consistency Properties"):
- Đặt một object vào concurrent collection (`ConcurrentHashMap.put`, `BlockingQueue.put`) happens-before việc thread khác truy cập hoặc lấy object đó ra.
- Các hành động trước khi `submit` task vào `Executor` happens-before task bắt đầu chạy; các hành động của task happens-before lúc `Future.get()` trả về.
- `CountDownLatch.countDown()` happens-before `await()` trả về; `Semaphore.release()` happens-before `acquire()` thành công; `Lock.unlock()` happens-before `Lock.lock()` tiếp theo...

Đây là lý do bạn có thể truyền một object **thường** (không volatile, không final) qua `BlockingQueue` từ producer sang consumer mà vẫn an toàn.

### 2.3. "Piggybacking" trên volatile

Kết hợp program order, volatile và transitivity cho ra một kỹ thuật rất mạnh: **một lần ghi volatile "chở theo" mọi lần ghi thường đứng trước nó**.

```java
class Config {
    private int port;             // field thường
    private String host;          // field thường
    private volatile boolean ready = false;

    // Thread A
    void init() {
        port = 8080;              // (1)
        host = "localhost";       // (2)
        ready = true;             // (3) ghi volatile — "release"
    }

    // Thread B
    void use() {
        if (ready) {              // (4) đọc volatile — "acquire"
            System.out.println(host + ":" + port); // (5)
        }
    }
}
```

Lập luận từng bước khi thread B đọc thấy `ready == true`:

1. (1) và (2) happens-before (3), theo **program order** trong thread A.
2. (3) happens-before (4), theo quy tắc **volatile** (B đọc thấy giá trị A đã ghi).
3. (4) happens-before (5), theo **program order** trong thread B.
4. Theo **transitivity**, (1) và (2) happens-before (5).
5. Vậy B **chắc chắn** in ra `localhost:8080`, dù `port` và `host` không phải volatile.

```
 Thread A                          Thread B
 ────────────────────────          ────────────────────────
 (1) port = 8080
 (2) host = "localhost"
 (3) ready = true  ═══════════════▶ (4) if (ready)        [volatile: hb]
                                    (5) đọc host, port    → thấy đầy đủ
```

Nếu bỏ `volatile` ở `ready`, chuỗi bị đứt ở bước 2, và B có thể thấy `ready == true` nhưng `port == 0`, `host == null` (do reorder ở A hoặc ở B).

Đây chính là cơ chế mà `AtomicXxx`, `ConcurrentHashMap`, `FutureTask`... dùng bên trong để publish dữ liệu an toàn.

### 2.4. Reordering có thể làm gì nếu thiếu happens-before

Ví dụ kinh điển gọi là "store buffering" (một biến thể của thuật toán Dekker):

```java
int a = 0, b = 0;   // shared, KHÔNG volatile
int r1, r2;

// Thread 1          // Thread 2
a = 1;               b = 1;
r1 = b;              r2 = a;
```

Theo trực giác, dù hai thread xen kẽ thế nào, ít nhất một thread phải đọc được 1. Thử liệt kê: nếu thread 1 chạy hết trước thì `r1 = 0, r2 = 1`; ngược lại `r1 = 1, r2 = 0`; xen kẽ thì `r1 = 1, r2 = 1`. Không có thứ tự xen kẽ nào cho ra `r1 == 0 && r2 == 0`.

Nhưng trong thực tế, kết quả `r1 == 0 && r2 == 0` **có thể xảy ra**, kể cả trên x86:

```
 Core 1 (Thread 1)                       Core 2 (Thread 2)
 ─────────────────────────────────       ─────────────────────────────────
 a = 1  → nằm trong store buffer 1       b = 1  → nằm trong store buffer 2
          (chưa xuống cache)                      (chưa xuống cache)
 r1 = b → đọc từ cache: b vẫn = 0        r2 = a → đọc từ cache: a vẫn = 0
 store buffer 1 đẩy a = 1 xuống cache    store buffer 2 đẩy b = 1 xuống cache
 Kết quả: r1 = 0, r2 = 0
```

Mỗi lệnh ghi nằm trong store buffer riêng của core, trong khi lệnh đọc phía sau lấy giá trị cũ từ cache. Đây đúng là kiểu reorder store→load mà x86 cho phép.

Đánh dấu `a`, `b` là `volatile` sẽ loại bỏ kết quả này, vì **volatile trong Java là sequentially consistent**: JIT chèn một rào chắn `StoreLoad` sau mỗi lần ghi volatile (trên x86 là một lệnh có tiền tố `lock` hoặc `mfence`), buộc store buffer được đẩy xong trước khi lệnh đọc tiếp theo chạy.

> Công cụ kiểm chứng: **jcstress** (OpenJDK Code Tools) chạy các test concurrency hàng triệu lần để quan sát những kết quả "không thể xảy ra" như trên.

**Khi phỏng vấn, trả lời gọn như sau:** *"Happens-before là quan hệ trong JMM: nếu A happens-before B thì B thấy mọi kết quả của A. Nó không phải thứ tự thời gian thật; không có happens-before thì dù ghi trước cả giây vẫn có thể không thấy. Các quy tắc chính là program order, unlock trước lock sau trên cùng monitor, ghi volatile trước đọc volatile sau, `start()` và `join()`, và transitivity. Nhờ transitivity, một lần ghi volatile publish luôn mọi lần ghi thường trước nó, đó là cách các lớp trong `java.util.concurrent` publish dữ liệu an toàn."*

---

## Phần 3: volatile

### 3.1. volatile đảm bảo gì

Khi khai báo một field là `volatile`, bạn nhận được ba đảm bảo:

1. **Visibility**: mỗi lần ghi volatile được nhìn thấy bởi mọi lần đọc volatile sau đó của cùng biến. Cụ thể, JIT **không được** giữ biến volatile trong register hay kéo việc đọc ra khỏi vòng lặp, nên lỗi `VisibilityBug` ở Phần 1 biến mất.
2. **Ordering**: ghi volatile có ngữ nghĩa **release**: mọi lần đọc/ghi đứng **trước** nó trong code không được dời xuống **sau** nó. Đọc volatile có ngữ nghĩa **acquire**: mọi lần đọc/ghi đứng **sau** nó không được dời lên **trước** nó. Thêm vào đó, các thao tác volatile với nhau là **sequentially consistent** (đó là lý do ví dụ store buffering ở Phần 2.4 được sửa).
3. **Nguyên tử cho từng lần đọc/ghi đơn lẻ**, kể cả với `long` và `double`. JLS 17.7 cho phép JVM ghi một `long`/`double` **không volatile** thành hai lần ghi 32 bit riêng biệt, nên thread khác có thể đọc được "nửa cũ nửa mới" (gọi là **word tearing**). Với `volatile` thì không.

> 💡 **Hình dung đời thường**: biến thường giống **ghi chú trong sổ tay riêng** của mỗi nhân viên, còn biến `volatile` giống **bảng thông báo chung**: ai ghi thì ghi thẳng lên bảng, ai đọc thì phải ngẩng lên đọc bảng, không được đọc bản chép tay cũ. Thêm nữa, trước khi dán thông báo mới lên bảng, bạn phải hoàn tất mọi việc ghi trước đó (release).

### 3.2. volatile KHÔNG đảm bảo gì

`volatile` **không** làm cho thao tác ghép (compound action) trở thành nguyên tử. Thao tác ghép có hai dạng phổ biến: **read-modify-write** (đọc rồi sửa rồi ghi, như `count++`) và **check-then-act** (kiểm tra rồi hành động).

```java
public class VolatileCounter {
    private volatile int count = 0;

    public void increment() {
        count++; // KHÔNG nguyên tử: getfield → iadd → putfield
    }
}
```

Timeline hai thread cùng gọi `increment()`:

```
 Thread A                         Thread B                         count
 ──────────────────────────────   ──────────────────────────────   ─────
 đọc count (volatile) → 5                                          5
                                  đọc count (volatile) → 5         5
 cộng 1 → 6
                                  cộng 1 → 6
 ghi count (volatile) = 6                                          6
                                  ghi count (volatile) = 6         6  ← mất một lần tăng
```

Mỗi lần đọc đều thấy giá trị mới nhất **tại thời điểm đọc**, mỗi lần ghi đều được thấy ngay. Nhưng **giữa** lần đọc và lần ghi của A, B đã chen vào. `volatile` không ngăn được điều đó. Sửa: `AtomicInteger.incrementAndGet()`, `LongAdder`, hoặc `synchronized`.

Check-then-act cũng sai tương tự:

```java
private volatile Map<String, Object> cache;
if (cache == null) {            // check
    cache = loadCache();        // act — hai thread có thể cùng thấy null và cùng load
}
```

### 3.3. Khi nào volatile là đủ

Theo JCIP, chỉ dùng `volatile` khi **tất cả** các điều kiện sau đúng:

1. Lần ghi vào biến **không phụ thuộc giá trị hiện tại** của nó (ví dụ gán `true`/`false`, gán một reference mới), **hoặc** chỉ có **một thread duy nhất** ghi.
2. Biến **không tham gia vào một bất biến (invariant) cùng với biến khác**. Ví dụ hai biến `lower` và `upper` phải luôn thỏa `lower <= upper`: dù mỗi biến đều volatile, việc cập nhật hai biến không nguyên tử với nhau nên bất biến có thể bị phá.
3. Không cần lock vì lý do nào khác khi truy cập biến.

Các use case điển hình:
- **Cờ trạng thái**: `volatile boolean shutdownRequested`.
- **Publish một object immutable**: `volatile Config currentConfig`. Một thread nạp lại cấu hình rồi gán reference mới; các thread khác đọc reference và luôn thấy một cấu hình đầy đủ (cũ hoặc mới, không bao giờ "nửa nọ nửa kia").
- **"Cheap read-write lock"**: đọc qua volatile (không lock, rất rẻ), ghi qua `synchronized`.

```java
public class CheesyCounter { // ví dụ từ bài viết của Brian Goetz
    private volatile int value;
    public int getValue() { return value; }                  // đọc rẻ, không lock; volatile đảm bảo thấy giá trị mới
    public synchronized int increment() { return value++; }  // ghi có lock để ++ nguyên tử
}
```

### 3.4. Chi phí volatile

- **Đọc volatile trên x86** gần như rẻ như đọc thường; nó chỉ cấm compiler cache giá trị hay đổi thứ tự lệnh.
- **Ghi volatile** tốn hơn, vì cần rào chắn `StoreLoad`.
- **Trên ARM**, cả đọc lẫn ghi đều cần lệnh có ngữ nghĩa acquire/release (`ldar`/`stlr`).
- Vấn đề hiệu năng lớn hơn thường là **false sharing**: hai biến volatile khác nhau nhưng nằm chung một **cache line** (đơn vị 64 byte mà CPU nạp vào cache). Khi hai core cùng ghi vào hai biến đó, cache line bị chuyền qua chuyền lại giữa hai core ("ping-pong"), dù logic không hề chia sẻ gì. JDK dùng annotation nội bộ `@jdk.internal.vm.annotation.Contended` để thêm padding cho những chỗ như `LongAdder.Cell` và một số field của `Thread`.

> 💡 **Liên hệ .NET**: từ khóa `volatile` của C# **khác ngữ nghĩa** với Java. C# `volatile` chỉ là acquire/release, **cho phép** một lần ghi volatile bị đổi chỗ với một lần đọc volatile của biến khác. Ví dụ store buffering ở Phần 2.4 được sửa bởi `volatile` của Java nhưng **không** được sửa bởi `volatile` của C#; ở C# phải dùng `Interlocked` hoặc `Thread.MemoryBarrier()`. Chi tiết ở phần Góc nhìn từ .NET.

**Khi phỏng vấn, trả lời gọn như sau:** *"`volatile` đảm bảo visibility: ghi được thấy ở lần đọc sau, JIT không cache biến trong register; và đảm bảo ordering: ghi volatile là release, đọc volatile là acquire, các thao tác volatile với nhau là sequentially consistent. Nó cũng làm đọc/ghi `long`, `double` nguyên tử. Nhưng nó không làm thao tác ghép như `count++` hay check-then-act nguyên tử, vì thread khác chen vào giữa đọc và ghi được. Tôi dùng volatile cho cờ trạng thái hoặc để publish một object immutable; cần đếm thì dùng atomic hoặc lock."*

---

## Phần 4: Double-checked locking singleton

### 4.1. Bài toán: lazy singleton vừa an toàn vừa nhanh

Bạn cần một object duy nhất (singleton), khởi tạo **lười** (lazy, chỉ tạo khi lần đầu cần), và an toàn khi nhiều thread cùng gọi. Cách đơn giản nhất là `synchronized` cả method:

```java
public static synchronized Singleton getInstance() {
    if (instance == null) instance = new Singleton();
    return instance;
}
```

Đúng, nhưng **mọi** lần gọi đều phải lấy lock, kể cả hàng triệu lần sau khi instance đã được tạo xong. Ngày xưa, khi lock còn đắt, người ta nghĩ ra **double-checked locking** (DCL): kiểm tra một lần không lock, chỉ khi thấy `null` mới lấy lock và kiểm tra lại.

### 4.2. Bản sai (thiếu volatile)

```java
public class Singleton {
    private static Singleton instance; // KHÔNG volatile → SAI

    public static Singleton getInstance() {
        if (instance == null) {                 // check 1 (không lock)
            synchronized (Singleton.class) {
                if (instance == null) {         // check 2 (có lock)
                    instance = new Singleton(); // vấn đề nằm ở đây
                }
            }
        }
        return instance;
    }
}
```

Trông rất hợp lý. Vấn đề nằm ở dòng `instance = new Singleton()`. Dòng này thực chất gồm **3 bước**:
1. Cấp phát vùng nhớ cho object.
2. Chạy constructor để khởi tạo các field.
3. Gán địa chỉ object vào biến `instance`.

JIT hoặc CPU được phép đổi thứ tự bước 2 và 3 (từ góc nhìn của thread đang chạy, kết quả cuối cùng như nhau). Khi đó:

```
 Thread A                                       Thread B
 ────────────────────────────────────────────   ────────────────────────────────────────────
 check 1: instance == null → vào
 lấy lock
 check 2: instance == null → tạo object
   (1) cấp phát vùng nhớ
   (3) instance = địa chỉ   ← bị đổi lên trước!
                                                check 1 (KHÔNG lock): instance != null
                                                return instance
                                                dùng object: field vẫn là 0 / null  ✗
   (2) chạy constructor, ghi field
 nhả lock
```

Thread B ở check 1 không lấy lock, nên **không có quan hệ happens-before** nào giữa những gì A ghi trong khối `synchronized` và những gì B đọc. B có thể thấy reference khác `null` nhưng object bên trong chưa khởi tạo xong.

### 4.3. Bản đúng (Java 5+)

```java
public class Singleton {
    private static volatile Singleton instance; // volatile là BẮT BUỘC

    private Singleton() { }

    public static Singleton getInstance() {
        Singleton local = instance;             // đọc volatile một lần (tối ưu nhỏ)
        if (local == null) {
            synchronized (Singleton.class) {
                local = instance;
                if (local == null) {
                    instance = local = new Singleton(); // ghi volatile → publish an toàn
                }
            }
        }
        return local;
    }
}
```

Vì sao `volatile` sửa được? Ghi volatile có ngữ nghĩa release: mọi lần ghi trong constructor (bước 2) không được dời xuống sau lần ghi `instance` (bước 3). Và lần đọc volatile ở check 1 của thread B tạo happens-before với lần ghi đó. Nên nếu B thấy `instance != null`, B chắc chắn thấy object đã khởi tạo đầy đủ. Điều này chỉ đúng **từ Java 5** (JSR-133); trước đó `volatile` không có ngữ nghĩa ordering đủ mạnh và DCL sai ngay cả khi có `volatile`.

Biến `local` giúp chỉ đọc biến volatile một lần trên đường đi phổ biến (instance đã có), thay vì hai lần (một lần để kiểm tra, một lần để return). Đây là kỹ thuật trong *Effective Java* Item 83.

### 4.4. Phương án tốt hơn

**Initialization-on-demand holder idiom**: lazy, thread-safe, không cần lock, không cần volatile.

```java
public class Singleton {
    private Singleton() { }

    private static class Holder {
        static final Singleton INSTANCE = new Singleton(); // chỉ khởi tạo khi Holder được truy cập lần đầu
    }

    public static Singleton getInstance() { return Holder.INSTANCE; }
}
```

Nó dựa vào hai đảm bảo của JVM:
1. **Class được khởi tạo lười**: class lồng `Holder` chỉ được khởi tạo khi có code truy cập `Holder.INSTANCE` lần đầu, tức lần đầu gọi `getInstance()`. Nạp class `Singleton` không kéo theo khởi tạo `Holder`.
2. **Khởi tạo class chạy đúng một lần và có lock nội bộ** (JLS 12.4.2). Nếu hai thread cùng kích hoạt khởi tạo, một thread chạy, thread kia chờ. Và mọi thread dùng class sau khi khởi tạo đều thấy kết quả khởi tạo.

Sau lần đầu, `getInstance()` chỉ là một lần đọc field static bình thường, không có chi phí đồng bộ nào.

**Enum singleton** (Effective Java Item 3): ngắn gọn nhất, và chống được cả việc dùng reflection hay serialization để tạo instance thứ hai.

```java
public enum AppRegistry {
    INSTANCE;
    public void register(String key) { /* ... */ }
}
```

> 💡 **Liên hệ .NET**: .NET có sẵn `Lazy<T>` (chế độ mặc định `LazyThreadSafetyMode.ExecutionAndPublication`) làm đúng việc này. Java không có lớp tương đương trong thư viện chuẩn, nên phải dùng holder idiom hoặc thư viện (Guava `Suppliers.memoize`).

> Trong thực tế với Spring: bean mặc định là singleton do container quản lý, bạn gần như không bao giờ tự viết DCL. Nhưng DCL vẫn là câu hỏi kinh điển để kiểm tra hiểu biết về JMM. DCL còn có chỗ dùng thật: khởi tạo lười một **field instance** (holder idiom chỉ dùng được cho field static).

**Khi phỏng vấn, trả lời gọn như sau:** *"`new Singleton()` gồm cấp phát, chạy constructor và gán reference; JIT hoặc CPU có thể gán reference trước khi constructor chạy xong. Thread khác ở lần check đầu không lấy lock nên không có happens-before, có thể thấy reference khác null nhưng object dở dang. Khai báo `volatile` cho field tạo happens-before và cấm reorder đó, đúng từ Java 5. Nhưng tôi thích holder idiom hơn: JVM đảm bảo khởi tạo class lười, đúng một lần và thread-safe, không cần lock; hoặc enum nếu cần chống reflection và serialization."*

---

## Phần 5: final field và safe publication

### 5.1. Bài toán: publish object không an toàn

**Publish** một object nghĩa là làm cho nó truy cập được từ code bên ngoài phạm vi hiện tại, ví dụ gán vào một field public hay field static để thread khác đọc. Xét ví dụ trong JCIP mục 3.5:

```java
class Holder { int value; Holder(int v) { value = v; } }

public Holder holder;                         // public, không volatile
public void init() { holder = new Holder(42); }

// Thread khác:
if (holder != null) System.out.println(holder.value); // có thể in ra 0!
```

Đây đúng là vấn đề của DCL thiếu volatile: không có happens-before giữa việc ghi `holder` và việc đọc ở thread khác, nên thread kia có thể thấy reference nhưng chưa thấy `value = 42`.

### 5.2. Ngữ nghĩa final (JLS 17.5)

Field `final` có một đảm bảo đặc biệt trong JMM: nếu object được **khởi tạo đúng cách** (tức là reference `this` không bị lộ ra ngoài trong lúc constructor đang chạy), thì **mọi thread** thấy reference tới object sẽ thấy giá trị đã khởi tạo của các field `final`, **kể cả khi object được publish qua data race**. Về mặt cơ chế, JVM chèn một hành động "freeze" ở cuối constructor, đảm bảo các lần ghi field `final` không bị dời ra sau lần publish reference.

Áp dụng vào ví dụ trên: chỉ cần khai báo `final int value;`, thread khác thấy `holder != null` thì chắc chắn thấy `value == 42`.

Hệ quả quan trọng: **object immutable (mọi field `final`, không lộ `this`) là thread-safe một cách tự nhiên**, có thể chia sẻ giữa các thread mà không cần đồng bộ gì. Đây là lý do `String`, `Integer`, `LocalDate`, hay `record` (các field của record là `private final`) được chia sẻ thoải mái.

> ⚠️ `final` chỉ đảm bảo cho **reference** và cho các object được truy cập **qua** field `final` tại thời điểm constructor kết thúc. Nếu field `final` trỏ tới một `ArrayList`, và **sau khi** constructor xong bạn còn `add` vào list đó, thì các thay đổi sau đó **không** được bảo vệ. "final" không có nghĩa "immutable sâu".

> 💡 **Liên hệ .NET**: `readonly` của C# tương đương `final` về mặt cú pháp (chỉ gán được trong constructor). Nhưng đặc tả JLS 17.5 cho `final` một đảm bảo publish rõ ràng trong memory model; đừng mặc định đánh đồng hai bên ở khía cạnh này.

### 5.3. `this` escape

Đảm bảo của `final` có điều kiện "khởi tạo đúng cách". Điều kiện này bị phá khi `this` **thoát ra ngoài** (escape) trước khi constructor chạy xong:

```java
public class EventListenerBad {
    private final int threshold;

    public EventListenerBad(EventSource source) {
        source.registerListener(e -> onEvent(e)); // lambda giữ `this` → `this` thoát ra trước khi constructor xong
        this.threshold = 10;                      // thread khác có thể gọi onEvent và thấy threshold = 0
    }
    void onEvent(Object e) { /* dùng threshold */ }
    interface EventSource { void registerListener(java.util.function.Consumer<Object> l); }
}
```

Lambda `e -> onEvent(e)` ngầm giữ `this`. Ngay khi đăng ký, một thread khác phát sự kiện có thể gọi `onEvent` trên một object mà `threshold` còn là 0.

Cách sửa: để constructor `private` và dùng một **static factory method** tạo object xong xuôi rồi mới đăng ký listener:

```java
public static EventListenerGood create(EventSource source) {
    EventListenerGood l = new EventListenerGood();  // constructor chạy xong hoàn toàn
    source.registerListener(l::onEvent);            // rồi mới cho `this` ra ngoài
    return l;
}
```

Tương tự, **đừng `start()` thread trong constructor**, vì thread mới có thể truy cập object khi nó chưa khởi tạo xong.

### 5.4. Các cách safe publication (JCIP 3.5.3)

**Safe publication** là publish sao cho cả reference **lẫn** trạng thái của object đều được thread khác nhìn thấy đầy đủ. Có năm cách:

1. Khởi tạo reference trong **static initializer** (nhờ khởi tạo class có lock nội bộ, như holder idiom).
2. Lưu reference vào field **volatile** hoặc `AtomicReference`.
3. Lưu reference vào field **final** của một object được khởi tạo đúng cách.
4. Lưu reference vào field được bảo vệ bởi **lock** (mọi truy cập đều qua lock).
5. Đặt object vào **thread-safe collection** (`ConcurrentHashMap`, `BlockingQueue`, `Collections.synchronizedList`...).

Object immutable thì an toàn kể cả khi publish không đúng cách, nhờ ngữ nghĩa `final`.

**Khi phỏng vấn, trả lời gọn như sau:** *"Field `final` có đảm bảo đặc biệt trong JMM: nếu `this` không lộ ra trong constructor, mọi thread thấy reference sẽ thấy giá trị đã khởi tạo của field final, kể cả khi publish qua data race. Vì thế object immutable là thread-safe tự nhiên. Phải tránh `this` escape như đăng ký listener hay start thread trong constructor; dùng static factory thay thế. Để publish object mutable an toàn thì dùng static initializer, field volatile hoặc `AtomicReference`, field được lock bảo vệ, hoặc concurrent collection."*

---

## Phần 6: ReentrantLock và Condition

### 6.1. Bài toán: những thứ `synchronized` không làm được

`synchronized` đơn giản và đủ dùng trong đa số trường hợp. Nhưng có những tình huống nó bất lực:

- **Không chờ vô hạn được**: API đặt lệnh phải trả lời trong 200 ms. Nếu không lấy được lock trong 100 ms, bạn muốn trả lỗi "hệ thống bận" thay vì treo request. `synchronized` không có timeout.
- **Không hủy được**: thread đang chờ vào `synchronized` không phản hồi interrupt. Ứng dụng muốn tắt cũng không gỡ được nó.
- **Không công bằng**: không có tùy chọn "ai đến trước vào trước".
- **Chỉ có một wait set**: như đã thấy ở file 3.1 Phần 6.5, producer và consumer chờ chung một chỗ dẫn tới phải dùng `notifyAll` và đánh thức nhầm.

`ReentrantLock` (trong `java.util.concurrent.locks`, từ Java 5) giải quyết tất cả những điểm này. Nó là một **explicit lock** (khóa tường minh): bạn tự gọi `lock()` và `unlock()`, thay vì để JVM làm ngầm như `synchronized`.

### 6.2. Mẫu sử dụng chuẩn

```java
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;

public class SafeCounter {
    private final Lock lock = new ReentrantLock(); // mặc định unfair
    private long count;

    public void increment() {
        lock.lock();            // lấy lock NGOÀI try
        try {
            count++;
        } finally {
            lock.unlock();      // BẮT BUỘC trong finally — khác synchronized, không tự nhả
        }
    }
}
```

Hai quy tắc, mỗi quy tắc có lý do riêng:

1. **`unlock()` phải nằm trong `finally`.** Khác với `synchronized` (JVM tự nhả lock kể cả khi có exception), `ReentrantLock` không tự nhả. Nếu code giữa `lock()` và `unlock()` ném exception mà không có `finally`, lock bị giữ **mãi mãi**, và mọi thread khác cần lock đó treo vĩnh viễn.
2. **`lock()` phải nằm ngoài `try`.** Nếu đặt `lock()` bên trong `try` và `lock()` thất bại (ví dụ `lockInterruptibly()` bị interrupt), khối `finally` vẫn chạy và gọi `unlock()` trên một lock mà thread không giữ. Kết quả là `IllegalMonitorStateException`, và exception này **che mất** exception gốc.

### 6.3. Những gì ReentrantLock có mà synchronized không có

Giải thích từng tính năng trước khi tóm tắt:

- **`tryLock()`**: thử lấy lock, nếu đang bận thì trả về `false` ngay, không chờ.
- **`tryLock(long, TimeUnit)`**: thử lấy lock, chờ tối đa một khoảng thời gian.
- **`lockInterruptibly()`**: chờ lấy lock, nhưng có thể bị hủy bằng interrupt.
- **Fairness**: `new ReentrantLock(true)` tạo lock công bằng (mục 6.4).
- **Nhiều `Condition`**: một lock có thể có nhiều hàng chờ riêng biệt (mục 6.6).
- **Introspection**: hỏi được trạng thái lock như `isLocked()`, `getQueueLength()`, `hasQueuedThreads()`, `isHeldByCurrentThread()`, `getHoldCount()`. Hữu ích cho monitoring và assert trong test.
- **Lock và unlock ở hai chỗ khác nhau**: lock trong method này, unlock trong method khác. Linh hoạt, nhưng rất dễ sai.

| Tính năng | `synchronized` | `ReentrantLock` |
|---|---|---|
| Reentrant | Có | Có (`getHoldCount()` cho biết đã vào mấy lần) |
| Tự nhả lock khi có exception | Có (JVM lo) | **Không**, phải `unlock()` trong `finally` |
| Chờ có timeout | Không | `tryLock(long, TimeUnit)` |
| Thử lấy mà không chờ | Không | `tryLock()` |
| Chờ có thể bị interrupt | Không | `lockInterruptibly()` |
| Fairness | Không (luôn unfair) | Chọn được: `new ReentrantLock(true)` |
| Nhiều điều kiện chờ | Một wait set cho mỗi monitor | Nhiều `Condition` trên một lock |
| Lock/unlock ở hai method khác nhau | Không (bắt buộc lồng theo khối) | Được (nhưng dễ sai) |
| Introspection | Hạn chế (`Thread.holdsLock`) | `isLocked()`, `getQueueLength()`, `hasQueuedThreads()`, `isHeldByCurrentThread()` |
| Hiệu năng | Tương đương ở JDK hiện đại | Tương đương |
| Trong thread dump | Hiện "locked <0x...>" | Hiện ở mục "Locked ownable synchronizers" |
| Trạng thái thread khi chờ | `BLOCKED` | `WAITING`/`TIMED_WAITING` (do dùng `LockSupport.park`) |

**Khuyến nghị (JCIP, Effective Java):** mặc định dùng `synchronized` vì đơn giản và không thể quên unlock. Chỉ dùng `ReentrantLock` khi cần một trong các tính năng nâng cao ở bảng trên. Với virtual thread trên **Java 21–23**, `ReentrantLock` được khuyến nghị thay `synchronized` ở những chỗ chặn lâu (I/O bên trong lock) để tránh pinning; từ **JDK 24** (JEP 491) thì không cần nữa.

> ⚠️ Câu "`ReentrantLock` nhanh hơn `synchronized`" chỉ đúng thời Java 5. Từ Java 6, `synchronized` được tối ưu mạnh, và ở JDK hiện đại hai bên tương đương. Chọn theo tính năng, không chọn theo tốc độ.

### 6.4. Fair vs unfair

**Unfair lock (mặc định)**: khi lock vừa được nhả, một thread **vừa mới đến** có thể giành lock ngay, dù trong hàng đợi đã có thread chờ từ trước (gọi là **barging**, "chen hàng"). Nghe có vẻ bất công, nhưng throughput cao hơn nhiều. Lý do nằm ở chi phí đánh thức:

```
 Unfair (barging):
 T1 nhả lock ──▶ JVM bắt đầu đánh thức T2 (đang park, mất vài micro giây để chạy lại)
                 T3 vừa đến, thấy lock trống → lấy luôn, làm việc, nhả lock
                 T2 tỉnh dậy xong → lấy lock (T3 đã dùng xong từ trước)
 → Trong khoảng thời gian chết lúc T2 đang tỉnh dậy, T3 đã làm xong một việc.

 Fair (FIFO):
 T1 nhả lock ──▶ lock dành cho T2; T3 phải xếp hàng sau T2
                 cả hệ thống chờ T2 tỉnh dậy xong mới chạy tiếp
```

**Fair lock**: cấp lock theo thứ tự FIFO của hàng đợi. Không có starvation, nhưng throughput thấp hơn đáng kể vì nhiều context switch hơn và không tận dụng được "khoảng thời gian chết".

> ⚠️ `tryLock()` (không tham số) **luôn barging**, kể cả trên fair lock: nếu lock trống thì nó lấy ngay, bất kể hàng đợi. Muốn thử lấy mà vẫn tôn trọng fairness thì dùng `tryLock(0, TimeUnit.SECONDS)`.

### 6.5. tryLock và lockInterruptibly

```java
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;

public class PaymentProcessor {
    private final ReentrantLock lock = new ReentrantLock();

    public boolean process() throws InterruptedException {
        if (!lock.tryLock(200, TimeUnit.MILLISECONDS)) {
            // Không lấy được trong 200ms → fail fast thay vì treo request
            return false;
        }
        try {
            // xử lý thanh toán
            return true;
        } finally {
            lock.unlock();
        }
    }

    public void cancellableWork() throws InterruptedException {
        lock.lockInterruptibly(); // đang chờ mà bị interrupt → ném InterruptedException, thoát ra
        try {
            // ...
        } finally {
            lock.unlock();
        }
    }
}
```

`tryLock` với timeout còn là công cụ phá deadlock (phá điều kiện "no preemption", xem file 3.1 Phần 7.1).

### 6.6. Condition — bounded buffer với hai điều kiện

Một **`Condition`** là một hàng chờ gắn với một `Lock`, đóng vai trò giống wait set của monitor. Khác biệt then chốt: **một lock có thể có nhiều `Condition`**. Các method tương ứng:

| Monitor | Condition |
|---|---|
| `obj.wait()` | `cond.await()` |
| `obj.notify()` | `cond.signal()` |
| `obj.notifyAll()` | `cond.signalAll()` |

Viết lại bounded buffer với hai `Condition`: producer chờ ở `notFull`, consumer chờ ở `notEmpty`.

```java
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;

public class ConditionBoundedBuffer<T> {
    private final Object[] items;
    private int putIndex, takeIndex, count;
    private final ReentrantLock lock = new ReentrantLock();
    private final Condition notFull  = lock.newCondition(); // producer chờ ở đây
    private final Condition notEmpty = lock.newCondition(); // consumer chờ ở đây

    public ConditionBoundedBuffer(int capacity) { items = new Object[capacity]; }

    public void put(T item) throws InterruptedException {
        lock.lock();
        try {
            while (count == items.length) notFull.await(); // nhả lock và chờ
            items[putIndex] = item;
            putIndex = (putIndex + 1) % items.length;
            count++;
            notEmpty.signal(); // chỉ đánh thức MỘT consumer — an toàn vì tách riêng điều kiện
        } finally {
            lock.unlock();
        }
    }

    @SuppressWarnings("unchecked")
    public T take() throws InterruptedException {
        lock.lock();
        try {
            while (count == 0) notEmpty.await();
            T item = (T) items[takeIndex];
            items[takeIndex] = null; // giúp GC
            takeIndex = (takeIndex + 1) % items.length;
            count--;
            notFull.signal();
            return item;
        } finally {
            lock.unlock();
        }
    }
}
```

Vì sao giờ `signal()` (đánh thức một) lại an toàn, trong khi `notify()` ở file 3.1 thì không? Vì mỗi hàng chờ giờ chỉ chứa **một loại** thread chờ **một điều kiện**:

```
                      ┌──────────────────────┐
                      │   ReentrantLock      │
                      └──────────────────────┘
        notFull (hàng chờ producer)       notEmpty (hàng chờ consumer)
        [P1] [P2] [P3]                    [C1] [C2]

 take() lấy 1 phần tử → notFull.signal()  → chắc chắn đánh thức một PRODUCER
 put() thêm 1 phần tử → notEmpty.signal() → chắc chắn đánh thức một CONSUMER
```

Không còn cảnh consumer đánh thức nhầm consumer. Không cần `signalAll`, nên cũng tránh được **thundering herd** (đánh thức cả đàn thread chỉ để một thread chạy, số còn lại ngủ lại). Đây gần như chính xác là cách `ArrayBlockingQueue` được cài đặt.

`Condition` còn có `awaitNanos`, `await(long, TimeUnit)`, `awaitUntil(Date)`, `awaitUninterruptibly()`. Vẫn phải dùng `while`, vì spurious wakeup vẫn có thể xảy ra.

### 6.7. AQS — nền móng của java.util.concurrent

Nếu bạn mở mã nguồn `ReentrantLock`, `Semaphore`, `CountDownLatch`, bạn sẽ thấy chúng đều rất ngắn, vì phần khó đều nằm ở một lớp chung: **`AbstractQueuedSynchronizer` (AQS)**, do Doug Lea viết. AQS là một framework để xây dựng các bộ đồng bộ, gồm hai thành phần:

```
 state (volatile int)   ← ý nghĩa tùy từng synchronizer: số lần giữ lock / số permit / số đếm còn lại
 Hàng đợi (biến thể CLH):  head ⇄ [Node: thread A] ⇄ [Node: thread B] ⇄ tail
```

Cơ chế từng bước:

1. **Lấy lock**: thread thử CAS (so sánh và hoán đổi nguyên tử) trường `state`, ví dụ từ 0 lên 1. Thành công thì có lock, xong.
2. **Thất bại**: thread tạo một node chứa chính nó, gắn vào cuối hàng đợi (cũng bằng CAS trên `tail`), rồi gọi `LockSupport.park()` để ngủ. Đây là lý do thread chờ `ReentrantLock` có trạng thái `WAITING`.
3. **Nhả lock**: thread giữ lock cập nhật `state` (ví dụ về 0), rồi `unpark()` thread kế tiếp trong hàng đợi để nó thử lại.
4. **Lớp con chỉ cần định nghĩa ý nghĩa của `state`** bằng cách override `tryAcquire/tryRelease` (cho chế độ độc quyền, như lock) hoặc `tryAcquireShared/tryReleaseShared` (cho chế độ chia sẻ, như semaphore, read lock).
5. **`Condition`** được cài đặt bằng `ConditionObject`, một hàng đợi riêng. `await()` chuyển thread vào hàng đợi condition và nhả lock; `signal()` chuyển node từ hàng đợi condition sang hàng đợi chính để nó tranh lock lại.

Các lớp dựa trên AQS: `ReentrantLock`, `ReentrantReadWriteLock`, `Semaphore`, `CountDownLatch`, `ThreadPoolExecutor.Worker` (và từng là `FutureTask` trước Java 7).

**Khi phỏng vấn, trả lời gọn như sau:** *"`ReentrantLock` có cùng ngữ nghĩa mutual exclusion, visibility và reentrant như `synchronized`, hiệu năng tương đương ở JDK hiện đại, nhưng thêm `tryLock` có hoặc không có timeout, `lockInterruptibly`, tùy chọn fair, và nhiều `Condition` trên một lock. Đổi lại phải `unlock()` trong `finally`, và `lock()` đặt ngoài `try`. Unfair là mặc định vì throughput cao hơn nhờ barging. Nhiều `Condition` cho phép tách hàng chờ producer và consumer để `signal` đúng nhóm, đó là cách `ArrayBlockingQueue` làm. Bên dưới, các lớp này dựa trên AQS: một `volatile int state` cộng một hàng đợi thread dùng CAS và `park/unpark`."*

---

## Phần 7: ReadWriteLock và StampedLock

### 7.1. Bài toán: nhiều người đọc, ít người ghi

Hệ thống có một bảng tỷ giá trong bộ nhớ. Mỗi giây có hàng nghìn request **đọc** tỷ giá, nhưng chỉ vài phút mới có một lần **cập nhật**. Nếu bảo vệ bằng `ReentrantLock` hay `synchronized`, các thread đọc phải xếp hàng **từng người một**, dù việc đọc đồng thời hoàn toàn vô hại (không ai sửa gì cả). Đó là lãng phí.

Ý tưởng của **read-write lock**: có hai loại khóa.
- **Read lock** (khóa đọc): nhiều thread giữ cùng lúc được, miễn là không có ai đang giữ write lock.
- **Write lock** (khóa ghi): độc quyền; khi một thread giữ write lock thì không ai khác được giữ bất kỳ khóa nào.

> 💡 **Hình dung đời thường**: một **phòng đọc thư viện**. Bao nhiêu người vào đọc cùng lúc cũng được. Nhưng khi thủ thư cần sắp xếp lại kệ sách (ghi), thủ thư phải chờ mọi người đọc ra hết, khóa cửa lại, làm xong mới mở cho người đọc vào tiếp.

### 7.2. ReentrantReadWriteLock

```java
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.locks.ReadWriteLock;
import java.util.concurrent.locks.ReentrantReadWriteLock;

public class RwCache<K, V> {
    private final Map<K, V> map = new HashMap<>();
    private final ReadWriteLock rw = new ReentrantReadWriteLock();

    public V get(K key) {
        rw.readLock().lock();            // nhiều thread đọc cùng lúc được
        try { return map.get(key); }
        finally { rw.readLock().unlock(); }
    }

    public void put(K key, V value) {
        rw.writeLock().lock();           // độc quyền
        try { map.put(key, value); }
        finally { rw.writeLock().unlock(); }
    }
}
```

Read-write lock chỉ có lợi khi **đọc rất nhiều, ghi ít, và mỗi lần đọc giữ lock đủ lâu**. Nếu critical section ngắn (như một lần `map.get`), chi phí quản lý read-write lock (mỗi lần lấy read lock vẫn phải CAS trên một `state` dùng chung) có thể làm nó **chậm hơn** một `ReentrantLock` thường. Luôn đo trước khi chọn.

**Downgrade và upgrade:**

- **Downgrade (từ write xuống read): được phép.** Thread đang giữ write lock lấy thêm read lock, rồi nhả write lock. Kết quả: thread vẫn đọc được dữ liệu vừa ghi, và các reader khác cũng vào được ngay.
- **Upgrade (từ read lên write): KHÔNG được.** Thread đang giữ read lock gọi `writeLock().lock()` sẽ **tự deadlock**. Lý do: write lock phải chờ **mọi** read lock được nhả, kể cả read lock của chính thread đó, mà thread đó lại đang đứng chờ nên không bao giờ nhả.

```
 Upgrade (SAI):
 Thread T: readLock().lock()   ✓  (đang giữ read lock)
           writeLock().lock()     → chờ mọi read lock nhả... bao gồm read lock của chính T
                                  → T chờ chính T → treo vĩnh viễn
```

```java
// Downgrade đúng cách (theo Javadoc ReentrantReadWriteLock)
rw.writeLock().lock();
try {
    // cập nhật dữ liệu
    rw.readLock().lock();      // lấy read lock khi VẪN giữ write lock
} finally {
    rw.writeLock().unlock();   // nhả write, vẫn giữ read
}
try {
    // đọc dữ liệu vừa ghi; các reader khác cũng vào được
} finally {
    rw.readLock().unlock();
}
```

Các lưu ý khác:
- **Writer starvation**: ở chế độ unfair, nếu reader đến liên tục, luôn có ít nhất một reader đang giữ lock, writer có thể chờ rất lâu. Cài đặt có một heuristic giảm thiểu (reader mới sẽ chờ nếu thread đứng đầu hàng đợi là writer), nhưng không đảm bảo tuyệt đối.
- **Read lock không hỗ trợ `Condition`**: `readLock().newCondition()` ném `UnsupportedOperationException`. Chỉ write lock có `Condition`.

> Trong thực tế, cache đọc nhiều thường dùng `ConcurrentHashMap` hoặc thư viện Caffeine, thay vì tự viết với read-write lock.

### 7.3. StampedLock (Java 8)

**Bài toán**: ngay cả read lock cũng có chi phí: mỗi lần lấy và nhả đều phải **ghi** vào `state` dùng chung bằng CAS. Với hàng triệu lần đọc mỗi giây trên nhiều core, cache line chứa `state` bị chuyền qua lại liên tục giữa các core. Liệu có cách đọc mà **không ghi gì vào bộ nhớ chung**?

`StampedLock` giải quyết bằng **optimistic read** (đọc lạc quan). Ý tưởng: cứ đọc mà không khóa, rồi kiểm tra xem trong lúc đọc có ai ghi không. Không có thì dùng kết quả; có thì đọc lại với khóa thật.

> 💡 **Hình dung đời thường**: optimistic read giống **chụp ảnh bảng giá** mà không xin phép ai. Trước khi chụp bạn ghi lại "số phiên bản" của bảng (stamp). Chụp xong, bạn nhìn lại số phiên bản. Nếu vẫn như cũ, nghĩa là không ai sửa bảng trong lúc bạn chụp, ảnh dùng được. Nếu số đã đổi, ảnh có thể bị lẫn giá cũ và giá mới, bạn phải xin khóa và chụp lại cẩn thận.

`StampedLock` có ba chế độ: **write**, **read** (bi quan, giống read lock thường) và **optimistic read**. Mỗi lần lấy khóa trả về một số `long` gọi là **stamp**, dùng để nhả khóa hoặc kiểm tra.

```java
import java.util.concurrent.locks.StampedLock;

public class Point {
    private double x, y;
    private final StampedLock sl = new StampedLock();

    public void move(double dx, double dy) {
        long stamp = sl.writeLock();
        try {
            x += dx; y += dy;
        } finally {
            sl.unlockWrite(stamp);
        }
    }

    public double distanceFromOrigin() {
        long stamp = sl.tryOptimisticRead(); // không khóa gì cả, chỉ lấy "phiên bản"
        double cx = x, cy = y;               // đọc vào biến local
        if (!sl.validate(stamp)) {           // có writer chen vào trong lúc đọc?
            stamp = sl.readLock();           // có → fallback sang read lock thật
            try {
                cx = x; cy = y;
            } finally {
                sl.unlockRead(stamp);
            }
        }
        return Math.sqrt(cx * cx + cy * cy); // chỉ dùng dữ liệu SAU khi đã validate
    }

    // Nâng cấp read → write có điều kiện (ReentrantReadWriteLock không làm được)
    public void moveIfAtOrigin(double nx, double ny) {
        long stamp = sl.readLock();
        try {
            while (x == 0.0 && y == 0.0) {
                long ws = sl.tryConvertToWriteLock(stamp);
                if (ws != 0L) { stamp = ws; x = nx; y = ny; break; } // nâng cấp thành công
                sl.unlockRead(stamp);                               // không được → nhả read
                stamp = sl.writeLock();                             // và lấy write lock thật
            }
        } finally {
            sl.unlock(stamp);
        }
    }
}
```

Timeline của `distanceFromOrigin` khi có writer chen vào:

```
 Reader                                       Writer
 ──────────────────────────────────────────   ──────────────────────────────────────────
 stamp = tryOptimisticRead()  (version = 4)
 cx = x  (đọc x cũ = 1.0)
                                              writeLock()  (version → 5)
                                              x = 3.0; y = 4.0
                                              unlockWrite()
 cy = y  (đọc y mới = 4.0)  ← cặp (1.0, 4.0) lẫn lộn!
 validate(stamp): version 4 ≠ hiện tại → false
 → readLock(), đọc lại cx = 3.0, cy = 4.0, unlockRead()
 return 5.0  ✓
```

**Đặc điểm và cảnh báo:**
- Optimistic read **cực rẻ** vì không ghi gì vào bộ nhớ chung, nên scale rất tốt khi đọc nhiều.
- **Không reentrant**: thread đang giữ write lock gọi lại `writeLock()` sẽ tự deadlock.
- **Không có `Condition`.**
- **Không có khái niệm owner**: stamp có thể được nhả từ một thread khác thread đã lấy.
- **Dữ liệu đọc ở chế độ optimistic có thể không nhất quán cho tới khi `validate`.** Không được dùng dữ liệu đó để làm bất cứ điều gì có hậu quả trước khi validate. Ví dụ: đọc một index rồi dùng nó truy cập mảng có thể ném `ArrayIndexOutOfBoundsException` vì index là giá trị "lẫn lộn".
- Có `asReadLock()`, `asWriteLock()`, `asReadWriteLock()` để dùng `StampedLock` như một `Lock` thông thường.

| | `ReentrantLock` | `ReentrantReadWriteLock` | `StampedLock` |
|---|---|---|---|
| Reentrant | Có | Có | **Không** |
| Nhiều thread đọc đồng thời | Không | Có | Có, thêm chế độ optimistic không khóa |
| Condition | Có | Chỉ write lock có | Không |
| Tùy chọn fairness | Có | Có | Không |
| Độ phức tạp khi dùng | Thấp | Trung bình | Cao, dễ dùng sai |

**Khi phỏng vấn, trả lời gọn như sau:** *"`ReentrantReadWriteLock` cho nhiều reader cùng lúc hoặc một writer, chỉ có lợi khi đọc nhiều, ghi ít và critical section đủ dài. Downgrade từ write xuống read được, còn upgrade từ read lên write thì tự deadlock vì write lock chờ cả read lock của chính mình. `StampedLock` thêm optimistic read: lấy stamp, đọc vào biến local, `validate`, thất bại thì fallback sang read lock; rất rẻ vì không ghi vào bộ nhớ chung. Nhưng nó không reentrant, không có Condition, dữ liệu trước khi validate có thể lẫn lộn. Thực tế cache đọc nhiều tôi dùng `ConcurrentHashMap` hoặc Caffeine."*

---

## Phần 8: Atomic*, CAS, ABA, LongAdder

### 8.1. Bài toán: đồng bộ mà không cần khóa

Quay lại bộ đếm `count++`. `synchronized` sửa được, nhưng với một thao tác nhỏ xíu như tăng một số nguyên, việc lấy lock, có thể phải park thread rồi đánh thức lại, là quá nặng. CPU hiện đại có sẵn một lệnh làm được "đọc, so sánh, ghi" trong **một bước không thể chen ngang**. Đó là **CAS**.

### 8.2. CAS (Compare-And-Swap)

**CAS** là một lệnh CPU nguyên tử (trên x86 là `lock cmpxchg`; trên ARMv8.1+ là `cas`, các bản ARM cũ hơn dùng cặp `ldxr/stxr`). Ngữ nghĩa của nó: *"nếu giá trị hiện tại ở địa chỉ X **bằng** `expected` thì ghi `newValue` vào X và báo thành công; nếu không bằng thì không làm gì và báo thất bại"*. Toàn bộ diễn ra trong một bước, không thread nào chen vào được.

> 💡 **Hình dung đời thường**: CAS giống **sửa tài liệu chung có kiểm tra phiên bản** (như Google Docs hay optimistic locking trong DB). Bạn nói: "Tôi muốn đổi số dư từ 5 thành 6, *nhưng chỉ khi* nó vẫn đang là 5". Nếu ai đó đã đổi thành 7 trong lúc bạn tính toán, yêu cầu của bạn bị từ chối, và bạn đọc lại giá trị mới rồi thử lại.

Dùng CAS để tăng biến đếm theo **vòng lặp retry**:

```
 Thread A                                   Thread B                       count
 ────────────────────────────────────────   ──────────────────────────     ─────
 đọc current = 5                                                           5
                                            đọc current = 5
                                            CAS(5 → 6): thành công ✓       6
 CAS(5 → 6): giá trị hiện tại là 6 ≠ 5
             → THẤT BẠI ✗                                                  6
 đọc lại current = 6
 CAS(6 → 7): thành công ✓                                                  7  ← không mất lần tăng nào
```

Khác với lock, không thread nào phải ngủ. Thread thua chỉ cần thử lại.

Các lớp trong `java.util.concurrent.atomic`:
- Giá trị đơn: `AtomicInteger`, `AtomicLong`, `AtomicBoolean`, `AtomicReference<V>`.
- Mảng: `AtomicIntegerArray`, `AtomicLongArray`, `AtomicReferenceArray`.
- Cập nhật field của object khác: `AtomicIntegerFieldUpdater`, `AtomicLongFieldUpdater`, `AtomicReferenceFieldUpdater`.
- Chống ABA: `AtomicStampedReference`, `AtomicMarkableReference`.
- Bộ đếm hiệu năng cao: `LongAdder`, `LongAccumulator`, `DoubleAdder`, `DoubleAccumulator`.

```java
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

public class AtomicDemo {
    private final AtomicInteger counter = new AtomicInteger();

    public int next() { return counter.incrementAndGet(); } // nguyên tử, lock-free

    // Vòng lặp CAS tự viết — đây là cách incrementAndGet hoạt động "về mặt khái niệm"
    public int incrementIfBelow(int max) {
        while (true) {
            int current = counter.get();
            if (current >= max) return current;
            if (counter.compareAndSet(current, current + 1)) return current + 1;
            // CAS thất bại = thread khác vừa sửa → vòng lại, đọc lại và thử lại
        }
    }

    // Java 8+: truyền vào một hàm. Hàm phải KHÔNG có side effect vì có thể bị gọi nhiều lần khi retry
    public int capped(int max) {
        return counter.updateAndGet(v -> Math.min(v + 1, max));
    }

    // AtomicReference với object immutable: cập nhật nhiều field nguyên tử cùng lúc
    record Range(int lower, int upper) { }
    private final AtomicReference<Range> range = new AtomicReference<>(new Range(0, 10));

    public void setLower(int lower) {
        range.updateAndGet(r -> {
            if (lower > r.upper()) throw new IllegalArgumentException("lower > upper");
            return new Range(lower, r.upper()); // tạo object mới, CAS reference
        });
    }
}
```

Hai kỹ thuật đáng chú ý trong ví dụ:
1. **`updateAndGet`/`accumulateAndGet`** đóng gói sẵn vòng lặp CAS: đọc giá trị, áp dụng hàm, CAS, thất bại thì lặp lại. Vì hàm có thể chạy **nhiều lần**, nó **không được có side effect** (không ghi log, không gửi message, không tăng biến khác).
2. **Gói nhiều field vào một object immutable rồi CAS reference.** CAS chỉ nguyên tử trên **một** biến. Muốn cập nhật `lower` và `upper` cùng lúc mà giữ bất biến `lower <= upper`, ta gói chúng vào record `Range` và thay cả object bằng CAS. Đây là cách giải bài toán "bất biến giữa nhiều biến" mà `volatile` không làm được (Phần 3.3).

> Trên HotSpot, `getAndIncrement`/`getAndAdd` được JIT thay bằng (intrinsify) một lệnh duy nhất `lock xadd` trên x86, không có vòng lặp retry nào.

**Lock-free so với blocking:**
- **Ưu điểm**: không deadlock, không context switch; một thread bị dừng giữa chừng (do GC, do bị hệ điều hành tạm ngưng) không chặn được thread khác.
- **Nhược điểm**: khi contention cao, nhiều CAS thất bại và retry liên tục, tốn CPU và làm cache line bị chuyền qua lại; chỉ nguyên tử trên **một** biến (muốn nhiều biến phải gói vào object immutable kèm `AtomicReference`); logic phức tạp thì rất khó viết đúng.

### 8.3. ABA problem

**ABA problem**: thread 1 đọc giá trị A rồi bị tạm dừng. Trong lúc đó thread 2 đổi A thành B, rồi đổi B trở lại A. Thread 1 tỉnh dậy, thực hiện CAS(A → C) và **thành công**, vì giá trị hiện tại vẫn là A. Nhưng trạng thái thực ra đã thay đổi ở giữa, và thread 1 không hề biết.

> 💡 **Hình dung đời thường**: bạn để cốc nước trên bàn rồi đi ra ngoài. Trong lúc đó có người uống hết rồi rót lại đầy bằng nước khác. Bạn quay lại, thấy cốc vẫn đầy "như cũ", và uống, không biết đó đã là cốc nước khác.

Với số nguyên đơn thuần, ABA thường vô hại. Nó **có hại** khi giá trị là **reference tới node có thể được tái sử dụng**, ví dụ trong lock-free stack:

```
 Trạng thái ban đầu: top → A → B → C

 T1: đọc top = A, next = B; chuẩn bị CAS(top, A → B) ... bị tạm dừng
 T2: pop A                         → top → B → C
 T2: pop B                         → top → C
 T2: push A lại (tái sử dụng node) → top → A → C
 T1: tỉnh dậy, CAS(top, A → B): top vẫn là A → THÀNH CÔNG!
                                   → top → B → C   (nhưng B đã bị pop từ lâu và có thể đang được
                                    thread khác dùng; stack hỏng)
```

Trong Java, nhờ có GC, một node không bị giải phóng rồi cấp phát lại cho object khác khi vẫn còn reference tới nó, nên ABA **ít xảy ra hơn C/C++**. Nhưng nó vẫn xảy ra nếu bạn **tự tái sử dụng** object (ví dụ dùng object pool), hoặc với giá trị số (bộ đếm quay về giá trị cũ).

**Giải pháp**: kèm thêm một **số phiên bản (stamp)** tăng sau mỗi lần sửa. CAS phải khớp cả giá trị lẫn stamp. A→B→A thì giá trị như cũ nhưng stamp đã tăng từ 0 lên 2, nên CAS thất bại.

```java
import java.util.concurrent.atomic.AtomicStampedReference;

AtomicStampedReference<String> ref = new AtomicStampedReference<>("A", 0);

int[] stampHolder = new int[1];
String current = ref.get(stampHolder);     // đọc cả value và stamp (stamp trả qua mảng)
int stamp = stampHolder[0];
// ... thread khác có thể đổi A→B→A, nhưng stamp đã tăng lên 2
boolean ok = ref.compareAndSet(current, "C", stamp, stamp + 1); // thất bại nếu stamp đã đổi
```

> ⚠️ `AtomicStampedReference.compareAndSet` so sánh reference bằng `==`, không phải `equals`. Với string literal `"A"` thì cùng một instance nhờ intern, nên đúng. Nhưng với `Integer` nằm ngoài khoảng cache (-128..127), hai giá trị bằng nhau có thể là hai object khác nhau và `==` sai. Đừng dùng kiểu số boxed làm value.

`AtomicMarkableReference` dùng một bit boolean thay cho stamp kiểu `int`, ví dụ để đánh dấu node "đã bị xóa logic" trong lock-free linked list.

### 8.4. LongAdder vs AtomicLong

**Bài toán**: một counter đếm số request, được 64 thread trên 64 core cùng tăng liên tục. Với `AtomicLong`, cả 64 thread cùng CAS vào **một** ô nhớ. Mỗi lúc chỉ một thread thành công, 63 thread còn lại thất bại và retry; cache line chứa ô nhớ đó bị chuyền giữa các core liên tục. CPU cao mà throughput thấp.

`LongAdder` (Java 8) giải quyết bằng kỹ thuật **striping** (chia nhỏ): thay vì một ô nhớ, dùng nhiều ô, mỗi thread cộng vào một ô khác nhau, khi cần giá trị tổng thì cộng tất cả lại.

```
LongAdder
 ├── base (volatile long)        ← khi không có tranh chấp: CAS vào đây
 └── cells[] (Cell, @Contended)  ← khi có tranh chấp: mỗi thread (chọn theo probe hash) cộng vào cell riêng
 sum() = base + Σ cells[i]
```

Cơ chế từng bước:
1. Ban đầu chỉ có `base`. Thread nào tăng thì CAS vào `base`.
2. Khi một CAS vào `base` thất bại (dấu hiệu có tranh chấp), `LongAdder` tạo mảng `cells`.
3. Mỗi thread được gán một "probe hash" và từ đó cộng vào một cell riêng. Các cell được thêm padding (`@Contended`) để mỗi cell nằm trên một cache line riêng, tránh false sharing.
4. Nếu vẫn tranh chấp ở cell, mảng `cells` có thể được mở rộng (tối đa xấp xỉ số CPU).
5. `sum()` cộng `base` với tất cả cell.

> 💡 **Hình dung đời thường**: `AtomicLong` giống **một hòm phiếu** cho cả hội trường, mọi người chen nhau bỏ phiếu vào một khe. `LongAdder` giống **mỗi dãy ghế một hòm phiếu**, ai ngồi dãy nào bỏ vào hòm dãy đó, không ai phải chờ ai. Muốn biết tổng thì đi đếm từng hòm rồi cộng lại, và nếu trong lúc đếm vẫn có người bỏ phiếu thì con số không phản ánh chính xác một thời điểm.

Cái giá phải trả:
- **`sum()` không phải là snapshot nguyên tử**: nếu có cập nhật đồng thời trong lúc cộng, kết quả có thể không tương ứng với bất kỳ thời điểm cụ thể nào.
- **Không có `incrementAndGet` hay `compareAndSet`**: `increment()` trả về `void`. Không thể dùng `LongAdder` để sinh ID.
- Tốn bộ nhớ hơn (mảng cell, padding).

| | `AtomicLong` | `LongAdder` |
|---|---|---|
| `increment` khi tranh chấp cao | Chậm (CAS thất bại và retry liên tục) | Nhanh hơn nhiều |
| Bộ nhớ | Một `long` | Nhiều hơn (mảng cell có padding chống false sharing) |
| Đọc giá trị | `get()` chính xác, nguyên tử | `sum()` **không phải snapshot nguyên tử** |
| Có `compareAndSet`, `incrementAndGet` trả giá trị mới | Có | **Không** (`increment()` trả `void`) |
| Use case | Sinh ID, sequence, cần giá trị chính xác ngay sau mỗi cập nhật | Counter thống kê, metrics (số request, số cache hit): ghi nhiều, đọc ít |

`ConcurrentHashMap` dùng cùng ý tưởng cho `size()` (gồm `baseCount` và mảng `CounterCell[]`). Micrometer cũng dùng adder cho counter. `LongAccumulator` tổng quát hóa với một hàm tùy ý, ví dụ `new LongAccumulator(Long::max, Long.MIN_VALUE)` để theo dõi giá trị lớn nhất.

Mẫu đếm theo key rất hay dùng: `map.computeIfAbsent(key, k -> new LongAdder()).increment();`

### 8.5. VarHandle (Java 9) — biết ở mức tổng quan

`VarHandle` thay thế cho `sun.misc.Unsafe` (API nội bộ, không được hỗ trợ chính thức) và cho các `AtomicXxxFieldUpdater`, để thực hiện thao tác nguyên tử hoặc có kiểm soát thứ tự bộ nhớ trên một field hay phần tử mảng. Nó có nhiều "access mode": plain, opaque, acquire/release, volatile; và các thao tác `compareAndSet`, `getAndAdd`, `weakCompareAndSet`... Các lớp trong `java.util.concurrent` hiện đại đã được viết lại bằng `VarHandle`. Lập trình viên ứng dụng hiếm khi dùng trực tiếp.

```java
import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;

public class VhCounter {
    private volatile int count;
    private static final VarHandle COUNT;
    static {
        try {
            COUNT = MethodHandles.lookup().findVarHandle(VhCounter.class, "count", int.class);
        } catch (ReflectiveOperationException e) {
            throw new ExceptionInInitializerError(e);
        }
    }
    public int increment() { return (int) COUNT.getAndAdd(this, 1) + 1; } // nguyên tử trên field thường của object
}
```

Ưu điểm so với `AtomicInteger`: không cần một object wrapper riêng cho mỗi counter, tiết kiệm bộ nhớ khi có rất nhiều object.

**Khi phỏng vấn, trả lời gọn như sau:** *"CAS là lệnh CPU nguyên tử: chỉ ghi giá trị mới nếu giá trị hiện tại bằng giá trị kỳ vọng. Các lớp `Atomic*` dùng CAS trong vòng lặp retry nên lock-free, không deadlock, không context switch; hàm truyền vào `updateAndGet` phải không có side effect vì có thể chạy nhiều lần. CAS chỉ nguyên tử trên một biến, muốn nhiều field thì gói vào object immutable và CAS reference. ABA là khi giá trị đổi A sang B rồi về A khiến CAS vẫn thành công; sửa bằng `AtomicStampedReference`. Với counter metrics ghi nhiều tôi dùng `LongAdder` vì nó chia ra nhiều cell giảm tranh chấp, đổi lại `sum()` không phải snapshot nguyên tử và không sinh ID được."*

---

## Phần 9: Bảng chọn công cụ đồng bộ

Sau khi đã hiểu từng công cụ, đây là bảng tra nhanh. Nguyên tắc chung: **dùng công cụ cấp cao nhất giải quyết được bài toán** (collection có sẵn trước, rồi atomic, rồi lock), và tự viết cơ chế đồng bộ là lựa chọn cuối cùng.

| Tình huống | Công cụ | Vì sao |
|---|---|---|
| Cờ dừng, publish một config immutable | `volatile` | Chỉ cần visibility, ghi không phụ thuộc giá trị cũ |
| Một counter hoặc sequence cần giá trị chính xác | `AtomicInteger`/`AtomicLong` | Nguyên tử, lock-free, trả về giá trị mới |
| Counter metrics ghi rất nhiều | `LongAdder` | Giảm tranh chấp nhờ chia cell |
| Cập nhật nhiều field cùng lúc, logic ngắn | `synchronized` hoặc `AtomicReference<ImmutableState>` | Giữ được bất biến giữa nhiều field |
| Cần timeout, hủy được, nhiều condition, fairness | `ReentrantLock` | Có đủ các tính năng mà `synchronized` thiếu |
| Đọc rất nhiều, ghi ít, critical section dài | `ReentrantReadWriteLock` / `StampedLock` | Cho nhiều reader chạy song song |
| Map dùng chung giữa các thread | `ConcurrentHashMap` (đừng tự lock `HashMap`) | Đã tối ưu sẵn, có các thao tác nguyên tử như `compute`, `merge` |
| Producer–consumer | `BlockingQueue` | Đã giải quyết sẵn việc chờ khi rỗng/đầy |
| Giới hạn số truy cập đồng thời | `Semaphore` | Đếm số "giấy phép" đang dùng |
| Service chạy nhiều instance (phân tán) | **Không** dùng lock JVM; dùng DB lock, optimistic locking, Redis/Redisson, ZooKeeper | Lock JVM chỉ có phạm vi trong một process |

---

## Góc nhìn từ .NET

| Java | .NET / C# | Khác biệt cần chú ý |
|---|---|---|
| `synchronized (obj)` | `lock (obj)`, tức `Monitor.Enter/Exit` | Gần như giống hệt; cả hai đều reentrant |
| `Object.wait/notify/notifyAll` | `Monitor.Wait/Pulse/PulseAll` | Giống nhau |
| `ReentrantLock.tryLock(timeout)` | `Monitor.TryEnter(obj, timeout)` | C# không cần lớp riêng để có timeout |
| `ReentrantLock` + `Condition` | Không có tương đương trực tiếp; dùng `Monitor`, `SemaphoreSlim`, hoặc `System.Threading.Lock` (.NET 9, không có condition) | Java linh hoạt hơn ở chỗ nhiều hàng chờ trên một lock |
| `ReentrantReadWriteLock` | `ReaderWriterLockSlim` | `ReaderWriterLockSlim` mặc định **không** reentrant (`LockRecursionPolicy.NoRecursion`) và **có** upgradeable read lock (`EnterUpgradeableReadLock`); read-write lock của Java không cho upgrade |
| `StampedLock` (optimistic read) | Không có tương đương sẵn | |
| `AtomicInteger.incrementAndGet()` | `Interlocked.Increment(ref x)` | C# thao tác trực tiếp trên field thường qua `ref`; Java cần object wrapper (hoặc `VarHandle`) |
| `compareAndSet(expect, update)` trả về `boolean` | `Interlocked.CompareExchange(ref x, value, comparand)` trả về **giá trị cũ** | Thứ tự tham số ngược và kiểu trả về khác, rất dễ nhầm khi chuyển code |
| `LongAdder` | Không có sẵn trong BCL | |
| `volatile` (Java) | `volatile` (C#) / `Volatile.Read/Write` | **Khác ngữ nghĩa**: C# volatile chỉ là acquire/release, **cho phép** store→load reorder giữa hai biến volatile khác nhau. Java volatile là sequentially consistent, cấm cả kiểu reorder đó. Ví dụ store buffering ở Phần 2.4 được sửa bởi Java volatile nhưng không được sửa bởi C# volatile; C# cần `Interlocked` hoặc `Thread.MemoryBarrier()` |
| JMM (JLS chương 17) | Memory model của ECMA-335 (cộng với mô hình mạnh hơn mà CLR thực tế cài đặt) | Java có đặc tả memory model chặt chẽ hơn; .NET cài đặt thực tế mạnh hơn đặc tả ECMA |
| Ngữ nghĩa field `final` | `readonly` | Về cú pháp tương đương (gán một lần trong constructor), nhưng JLS 17.5 cho `final` một đảm bảo publish rõ ràng; đừng mặc định đánh đồng hai bên về memory model |
| `Semaphore` | `Semaphore` / `SemaphoreSlim` (có `WaitAsync`) | Java không có phiên bản async; với virtual thread thì không cần |
| Holder idiom / DCL | `Lazy<T>` (mặc định `ExecutionAndPublication`) | .NET có sẵn; Java phải dùng idiom hoặc thư viện (Guava `Suppliers.memoize`) |

Ba khác biệt đáng chú ý nhất:

**`volatile` không cùng nghĩa.** Đây là bẫy lớn nhất khi chuyển từ C# sang Java (và ngược lại). Trong C#, `volatile` chỉ đảm bảo đọc là acquire và ghi là release; hai thao tác volatile trên hai biến khác nhau vẫn có thể bị đổi chỗ kiểu "ghi trước, đọc sau" thành "đọc trước, ghi sau". Trong Java, mọi thao tác volatile xếp thành một thứ tự toàn cục. Nếu bạn từng viết thuật toán kiểu cờ hai bên (Dekker, Peterson) trong C# với `Interlocked`/`MemoryBarrier`, trong Java chỉ cần `volatile`. Ngược lại, đừng mang code Java dùng `volatile` sang C# và nghĩ nó vẫn đúng.

**`Interlocked.CompareExchange` và `compareAndSet` ngược nhau.** C# trả về giá trị cũ và nhận tham số theo thứ tự `(ref location, newValue, comparand)`; Java trả về `boolean` và nhận `(expected, newValue)`. Khi dịch vòng lặp CAS từ C# sang Java, hãy viết lại từ đầu thay vì dịch từng dòng.

**Java có nhiều loại lock tường minh hơn.** C# dựa chủ yếu vào `lock`/`Monitor` cộng `SemaphoreSlim` (đặc biệt vì có `WaitAsync` cho code `async`). Java không có `async/await`, nên hệ sinh thái lock của Java phát triển theo hướng khác: `ReentrantLock` với nhiều `Condition`, `StampedLock` với optimistic read, `LongAdder`. Với virtual thread (file 3.4), Java giữ mô hình chặn đồng bộ thay vì chuyển sang `async`.

---

## Câu hỏi phỏng vấn thường gặp

### Cơ bản

**Q1. `volatile` dùng để làm gì?**
<details><summary>Đáp án</summary>

`volatile` đảm bảo visibility (lần ghi được thread khác thấy ở lần đọc sau) và ordering (không được reorder vượt qua lần đọc/ghi volatile). Nó không làm thao tác ghép như `count++` thành nguyên tử.

Cụ thể: ghi volatile có ngữ nghĩa release, đọc volatile có ngữ nghĩa acquire, các thao tác volatile với nhau là sequentially consistent. JIT không được giữ biến volatile trong register. Đọc/ghi đơn lẻ nguyên tử kể cả với `long`/`double` (xem Phần 3).

Điểm cộng: nói được cơ chế "piggyback": một lần ghi volatile publish luôn mọi lần ghi thường đứng trước nó, nhờ happens-before kết hợp transitivity (Phần 2.3).

</details>

**Q2. Vì sao `volatile int count; count++` không thread-safe?**
<details><summary>Đáp án</summary>

Vì `count++` là ba thao tác đọc, cộng, ghi; `volatile` chỉ đảm bảo từng lần đọc/ghi riêng lẻ thấy giá trị mới nhất, không ngăn thread khác chen vào giữa lần đọc và lần ghi.

Hai thread cùng đọc 5, cùng tính 6, cùng ghi 6: mất một lần tăng (timeline ở Phần 3.2). Sửa bằng `AtomicInteger.incrementAndGet()`, `LongAdder`, hoặc `synchronized`.

Điểm cộng: tổng quát hóa thành quy tắc: `volatile` không giúp gì cho read-modify-write lẫn check-then-act.

</details>

**Q3. Happens-before là gì? Kể vài quy tắc.**
<details><summary>Đáp án</summary>

Happens-before là quan hệ trong JMM: nếu A happens-before B thì mọi kết quả của A được B nhìn thấy và A được sắp thứ tự trước B. Nó không phải thứ tự thời gian thực.

Các quy tắc chính: program order trong một thread; unlock monitor happens-before lần lock sau trên cùng monitor; ghi volatile happens-before lần đọc sau; `Thread.start()` happens-before mọi hành động trong thread đó; mọi hành động trong thread happens-before `join()` trả về; interrupt; transitivity. Thư viện `java.util.concurrent` bổ sung: `put` vào concurrent collection happens-before `get`; `submit` happens-before task chạy; task happens-before `Future.get()` trả về.

Điểm cộng: nhấn mạnh "không có happens-before thì dù ghi trước cả giây vẫn có thể không thấy", minh họa bằng ví dụ cờ `stop` (Phần 1.1).

</details>

**Q4. `synchronized` vs `ReentrantLock`?**
<details><summary>Đáp án</summary>

Cả hai đều reentrant, đảm bảo mutual exclusion và visibility, hiệu năng tương đương ở JDK hiện đại. `ReentrantLock` thêm `tryLock` (có hoặc không timeout), `lockInterruptibly`, fairness, nhiều `Condition`, và các method introspection.

Nhược điểm của `ReentrantLock`: phải `unlock()` trong `finally`, quên là lock bị giữ mãi. Mặc định dùng `synchronized`; cần tính năng nâng cao thì dùng `ReentrantLock` (bảng ở Phần 6.3).

Điểm cộng: nhắc vấn đề pinning của virtual thread với `synchronized` trên Java 21–23 và đã được sửa ở JDK 24 (JEP 491); và thread chờ `ReentrantLock` có trạng thái `WAITING`, không phải `BLOCKED`.

</details>

**Q5. CAS là gì?**
<details><summary>Đáp án</summary>

CAS (Compare-And-Swap) là lệnh CPU nguyên tử: so sánh giá trị tại một địa chỉ với giá trị kỳ vọng, nếu bằng thì ghi giá trị mới, tất cả trong một bước không thể chen ngang.

CAS là nền tảng của các lớp `Atomic*`, các cấu trúc lock-free và cả AQS. Cách dùng điển hình là vòng lặp: đọc giá trị, tính giá trị mới, CAS; nếu thất bại (thread khác vừa sửa) thì đọc lại và thử lại (Phần 8.2).

Điểm cộng: biết trên x86 CAS là `lock cmpxchg`, và `getAndAdd` được JIT thay bằng `lock xadd` không cần vòng lặp.

</details>

**Q6. Fair lock và unfair lock khác gì? Mặc định là gì?**
<details><summary>Đáp án</summary>

Fair lock cấp lock theo thứ tự FIFO, không có starvation nhưng throughput thấp; unfair lock cho phép barging (thread mới đến có thể giành lock trước thread đang chờ), throughput cao hơn. Mặc định là unfair.

Unfair nhanh hơn vì tận dụng được khoảng thời gian chết khi thread đang chờ được đánh thức (Phần 6.4). `ReentrantLock` mặc định unfair và cho chọn fair qua constructor; `synchronized` luôn unfair, không có tùy chọn.

Điểm cộng: biết `tryLock()` không tham số luôn barging kể cả trên fair lock.

</details>

**Q7. Immutable object có thread-safe không? Vì sao?**
<details><summary>Đáp án</summary>

Có, nếu được xây dựng đúng: mọi field `final`, không lộ `this` trong constructor, không có cách sửa state (copy phòng thủ cho các thành phần mutable).

Ngữ nghĩa `final` của JMM đảm bảo mọi thread thấy giá trị đã khởi tạo kể cả khi object được publish qua data race. Và vì không có thay đổi state nào, không thể có race condition (Phần 5.2).

Điểm cộng: lưu ý `final` không có nghĩa là immutable sâu; field `final` trỏ tới `ArrayList` vẫn bị sửa được nội dung.

</details>

### Trung cấp

**Q8. Giải thích vì sao double-checked locking cần `volatile`.**
<details><summary>Đáp án</summary>

Vì `instance = new Singleton()` gồm cấp phát, chạy constructor và gán reference, và JIT/CPU có thể gán reference trước khi constructor chạy xong. Thread khác ở lần check đầu (không lấy lock) có thể thấy reference khác null và dùng object dở dang.

Lần đọc không lấy lock không có happens-before với lần ghi trong `synchronized`. `volatile` tạo happens-before giữa lần ghi và lần đọc, và cấm reorder đó; điều này đúng từ Java 5 (JSR-133). Timeline ở Phần 4.2.

Điểm cộng: đề xuất phương án tốt hơn là holder idiom hoặc enum singleton, và biết DCL vẫn có chỗ dùng cho khởi tạo lười field instance.

</details>

**Q9. Holder idiom vì sao thread-safe mà không cần lock?**
<details><summary>Đáp án</summary>

Vì JVM đảm bảo khởi tạo class chạy đúng một lần, có lock nội bộ (JLS 12.4.2), và mọi thread dùng class sau khi khởi tạo đều thấy kết quả khởi tạo.

Class `Holder` chỉ được khởi tạo khi `getInstance()` truy cập `Holder.INSTANCE` lần đầu, nên vẫn lazy. Sau đó `getInstance()` chỉ là đọc một field static, không còn chi phí đồng bộ nào (Phần 4.4).

Điểm cộng: chỉ ra giới hạn: holder idiom chỉ dùng cho field static, không dùng cho field instance.

</details>

**Q10. ABA problem là gì? Giải quyết thế nào?**
<details><summary>Đáp án</summary>

ABA là khi giá trị đổi từ A sang B rồi về lại A, khiến CAS vẫn thành công dù trạng thái đã thay đổi ở giữa. Giải quyết bằng cách kèm số phiên bản: `AtomicStampedReference` (stamp kiểu int) hoặc `AtomicMarkableReference` (một bit boolean).

ABA nguy hiểm với cấu trúc lock-free có node được tái sử dụng, như stack hay queue (ví dụ từng bước ở Phần 8.3). Java ít gặp hơn C++ nhờ GC (node không bị giải phóng và cấp phát lại khi còn được tham chiếu), nhưng vẫn xảy ra với object pool hoặc giá trị số.

Điểm cộng: biết `AtomicStampedReference` so sánh bằng `==`, nên không dùng kiểu số boxed làm value.

</details>

**Q11. `LongAdder` khác `AtomicLong` thế nào? Khi nào dùng?**
<details><summary>Đáp án</summary>

`LongAdder` chia giá trị thành `base` cộng một mảng `Cell` có padding chống false sharing; khi có tranh chấp, mỗi thread cộng vào cell riêng nên giảm hẳn CAS thất bại. Dùng `LongAdder` cho counter thống kê ghi nhiều đọc ít; dùng `AtomicLong` khi cần giá trị chính xác ngay sau mỗi cập nhật hoặc cần CAS.

`sum()` cộng tất cả lại nhưng không phải snapshot nguyên tử. `LongAdder` không có `incrementAndGet` hay `compareAndSet`, nên không dùng để sinh ID hay sequence (Phần 8.4).

Điểm cộng: biết `ConcurrentHashMap.size()` và Micrometer counter dùng cùng ý tưởng; và mẫu `computeIfAbsent(key, k -> new LongAdder()).increment()`.

</details>

**Q12. `ReadWriteLock` có upgrade từ read lên write được không?**
<details><summary>Đáp án</summary>

Với `ReentrantReadWriteLock` thì không: thread giữ read lock gọi `writeLock().lock()` sẽ tự deadlock, vì write lock chờ mọi read lock (kể cả của chính thread đó) được nhả. Downgrade từ write xuống read thì được.

Muốn "nâng cấp" có điều kiện, `StampedLock` có `tryConvertToWriteLock`; còn `ReaderWriterLockSlim` của .NET có upgradeable read lock (Phần 7.2).

Điểm cộng: viết được thứ tự downgrade đúng: lấy read lock trong khi vẫn giữ write lock, rồi mới nhả write lock.

</details>

**Q13. StampedLock optimistic read hoạt động thế nào? Rủi ro?**
<details><summary>Đáp án</summary>

`tryOptimisticRead()` trả về một stamp (phiên bản) mà không khóa gì; bạn đọc dữ liệu vào biến local; `validate(stamp)` kiểm tra xem có write lock nào được cấp kể từ lúc lấy stamp không; nếu có thì fallback sang `readLock()` và đọc lại.

Rủi ro: dữ liệu đọc trước khi validate có thể không nhất quán, không được dùng để làm gì có hậu quả (ví dụ dùng làm index mảng). `StampedLock` không reentrant (lấy lại write lock là tự deadlock), không có `Condition`, không có owner, và dễ dùng sai (timeline ở Phần 7.3).

Điểm cộng: giải thích được vì sao nó nhanh: optimistic read không ghi gì vào bộ nhớ chung nên không gây chuyền cache line giữa các core.

</details>

**Q14. Tại sao phải `lock()` ngoài `try` và `unlock()` trong `finally`?**
<details><summary>Đáp án</summary>

`unlock()` trong `finally` để luôn nhả lock kể cả khi có exception, vì `ReentrantLock` không tự nhả như `synchronized`; quên thì lock bị giữ mãi và mọi thread khác treo. `lock()` đặt ngoài `try` vì nếu chính `lock()` thất bại thì không được gọi `unlock()`.

Ví dụ `lockInterruptibly()` bị interrupt: nếu nó nằm trong `try`, `finally` sẽ gọi `unlock()` trên lock không giữ, ném `IllegalMonitorStateException` và che mất exception gốc (Phần 6.2).

Điểm cộng: nhắc static analysis (SpotBugs, Sonar) có rule bắt lỗi này.

</details>

**Q15. Word tearing với `long`/`double` là gì?**
<details><summary>Đáp án</summary>

JLS 17.7 cho phép JVM ghi `long`/`double` không volatile thành hai lần ghi 32 bit riêng, nên thread khác có thể đọc được giá trị nửa cũ nửa mới.

Khai báo `volatile`, dùng `AtomicLong`, hoặc đồng bộ bằng lock sẽ loại bỏ vấn đề. Trên JVM 64-bit hiện đại thực tế hầu như không xảy ra, nhưng đặc tả không đảm bảo.

Điểm cộng: liên hệ với "out-of-thin-air safety": đây là ngoại lệ duy nhất mà một lần đọc có thể thấy giá trị chưa từng được ghi.

</details>

**Q16. Safe publication là gì? Có những cách nào?**
<details><summary>Đáp án</summary>

Safe publication là đưa reference tới object cho thread khác sao cho cả reference lẫn trạng thái của object đều được nhìn thấy đầy đủ.

Năm cách: static initializer; field volatile hoặc `AtomicReference`; field final của object khởi tạo đúng cách; field được lock bảo vệ; concurrent collection. Object immutable thì an toàn kể cả khi publish không an toàn, nhờ ngữ nghĩa `final` (Phần 5.4).

Điểm cộng: kể được lỗi `this` escape (đăng ký listener hoặc start thread trong constructor) làm mất đảm bảo của `final`.

</details>

### Senior

**Q17. Giải thích DRF-SC. Vì sao nó quan trọng?**
<details><summary>Đáp án</summary>

DRF-SC là "data-race-free programs are sequentially consistent": nếu mọi truy cập xung đột đều được sắp thứ tự bởi happens-before, chương trình hành xử như thể mọi lệnh chạy theo một thứ tự toàn cục khớp với thứ tự code của từng thread.

Ý nghĩa thực tế: lập trình viên chỉ cần loại bỏ data race bằng các công cụ đồng bộ, không phải suy luận về cache, store buffer hay kiểu reorder của từng kiến trúc CPU. Nếu có data race, chương trình có thể quan sát những kết quả phi trực giác như `r1 == 0 && r2 == 0` ở Phần 2.4.

Điểm cộng: nêu hệ quả: code có data race "chạy đúng" trên x86 không chứng minh được gì, vì JMM mới là hợp đồng, không phải phần cứng.

</details>

**Q18. Code này có lỗi gì?**
```java
class Holder { int value; Holder(int v) { value = v; } }
public Holder holder;               // public, không volatile
public void init() { holder = new Holder(42); }
// Thread khác: if (holder != null) assert holder.value == 42;
```
<details><summary>Đáp án</summary>

Đây là publish không an toàn: không có happens-before giữa lần ghi `holder` và lần đọc ở thread khác, nên thread kia có thể thấy `holder != null` nhưng `value == 0`.

Nguyên nhân là reorder: lần ghi `value` trong constructor có thể bị dời ra sau lần gán `holder`, hoặc thread đọc thấy các lần ghi không theo thứ tự. Sửa bằng một trong các cách: khai báo `value` là `final` (ngữ nghĩa final đảm bảo); khai báo `holder` là `volatile`; hoặc publish qua lock hay concurrent collection. Đây là ví dụ trong JCIP mục 3.5 (xem Phần 5.1).

Điểm cộng: chỉ ra cách sửa bằng `final` là "rẻ" nhất vì không có chi phí đồng bộ lúc đọc.

</details>

**Q19. Hệ thống có metric counter `AtomicLong` bị CPU cao dưới tải. Bạn xử lý thế nào?**
<details><summary>Đáp án</summary>

Nghi ngờ tranh chấp CAS cộng false sharing trên cùng một cache line khi nhiều core cùng tăng. Chuyển sang `LongAdder`, hoặc dùng Micrometer Counter vốn đã tối ưu.

Quy trình: kiểm chứng bằng profiler (async-profiler, JFR) thấy hotspot ở `getAndAdd` hoặc vòng lặp CAS; thay bằng `LongAdder`; đo lại trước và sau bằng JMH. Nếu có nhiều counter là field nằm cạnh nhau trong cùng object, cân nhắc padding để tránh false sharing.

Điểm cộng: nhắc rằng nếu logic cần giá trị chính xác tức thời (như rate limit cứng), `LongAdder.sum()` không phù hợp; phải tách phần metrics khỏi phần quyết định.

</details>

**Q20. Trên laptop Intel code chạy đúng, deploy lên AWS Graviton (ARM) thì thi thoảng sai. Vì sao?**
<details><summary>Đáp án</summary>

Code có data race nhưng vô tình đúng trên x86 nhờ mô hình bộ nhớ TSO khá chặt (chỉ cho phép store→load reorder). ARM có mô hình yếu hơn, cho phép thêm các kiểu reorder như load→load, store→store, nên lỗi lộ ra.

Các lỗi điển hình: publish object không an toàn, cờ không volatile, DCL thiếu volatile. Sửa đúng theo JMM: thêm `volatile`, `synchronized` hoặc atomic; viết test bằng jcstress để kiểm chứng.

Điểm cộng: rút ra bài học "không suy luận từ hành vi phần cứng, chỉ dựa vào happens-before".

</details>

**Q21. Thiết kế cache `get-or-compute` thread-safe, mỗi key chỉ tính một lần.**
<details><summary>Đáp án</summary>

Cách đơn giản và đúng là `ConcurrentHashMap.computeIfAbsent(key, this::load)`, nguyên tử theo từng key. Với tính toán chậm, nên lưu `CompletableFuture<V>` trong map thay vì giá trị trực tiếp.

Lưu ý với `computeIfAbsent`: hàm compute chạy trong lúc giữ lock của bin, nên không được chậm (gọi network lâu sẽ chặn các key khác chung bin) và không được sửa chính map (có thể ném `IllegalStateException: Recursive update`). Cách tốt hơn cho tính toán lâu là mẫu `Memoizer` của JCIP chương 5.6: `computeIfAbsent(key, k -> CompletableFuture.supplyAsync(() -> load(k), executor))` rồi `join()`. Việc đưa future vào map rất nhanh; tính toán chạy ngoài lock. Nhớ xóa entry nếu future thất bại để không cache lỗi.

Điểm cộng: trong production dùng Caffeine (`LoadingCache` hoặc `AsyncLoadingCache`), có sẵn expiry, giới hạn kích thước, refresh.

</details>

**Q22. Khi nào bạn chọn lock-free (CAS) thay vì lock? Khi nào không?**
<details><summary>Đáp án</summary>

Chọn lock-free khi state là một biến hoặc gói được vào một reference immutable, thao tác ngắn, tranh chấp thấp đến trung bình. Không chọn khi phải cập nhật nhiều cấu trúc cùng lúc, thao tác dài hoặc có side effect, hoặc tranh chấp rất cao.

Ưu điểm của lock-free: không deadlock, không context switch, chịu được thread bị trễ. Nhược điểm: hàm trong `updateAndGet` có thể chạy nhiều lần nên không được có side effect; tranh chấp rất cao làm CAS retry đốt CPU, lúc đó lock có park thread hoặc striping như `LongAdder` có thể tốt hơn.

Điểm cộng: ưu tiên cấu trúc lock-free có sẵn (`ConcurrentLinkedQueue`, `ConcurrentHashMap`) thay vì tự viết.

</details>

**Q23. So sánh `volatile` của Java và C#.**
<details><summary>Đáp án</summary>

Java volatile là sequentially consistent giữa các truy cập volatile (JIT chèn rào chắn StoreLoad sau mỗi lần ghi volatile); C# volatile chỉ là acquire (đọc) và release (ghi), cho phép một lần ghi volatile rồi một lần đọc volatile biến khác bị đổi chỗ.

Hệ quả: thuật toán kiểu Dekker/Peterson đúng với Java volatile nhưng sai với C# volatile; trong C# phải dùng `Interlocked` hoặc `Thread.MemoryBarrier()`. Cả hai đều không làm `x++` nguyên tử (xem Góc nhìn từ .NET).

Điểm cộng: nhắc `Interlocked.CompareExchange` trả về giá trị cũ, thứ tự tham số khác `compareAndSet`.

</details>

**Q24. AQS là gì? Kể tên các lớp dựa trên nó.**
<details><summary>Đáp án</summary>

AQS (`AbstractQueuedSynchronizer`) là framework quản lý một `volatile int state` và một hàng đợi FIFO các thread chờ (biến thể CLH queue), dùng CAS và `LockSupport.park/unpark`. Lớp con định nghĩa ý nghĩa của `state` qua `tryAcquire/tryRelease` (độc quyền) hoặc `tryAcquireShared/tryReleaseShared` (chia sẻ).

Các lớp dựa trên AQS: `ReentrantLock` (state là số lần giữ lock), `ReentrantReadWriteLock` (16 bit cao là số read lock, 16 bit thấp là số write lock), `Semaphore` (state là số permit), `CountDownLatch` (state là số đếm còn lại), worker của `ThreadPoolExecutor`. Còn `CyclicBarrier` dùng `ReentrantLock` kèm `Condition`; `Phaser` và `StampedLock` có cài đặt riêng (Phần 6.7).

Điểm cộng: liên hệ được rằng vì AQS dùng `park`, thread chờ các synchronizer này hiện `WAITING (parking)` trong thread dump.

</details>

**Q25. Lock trong JVM có bảo vệ được dữ liệu khi service chạy 3 instance không?**
<details><summary>Đáp án</summary>

Không. Lock JVM chỉ có phạm vi trong một process; ba instance là ba JVM với ba bộ lock riêng.

Cần cơ chế phân tán: DB (pessimistic `SELECT ... FOR UPDATE`, optimistic `@Version`, unique constraint, `UPDATE ... WHERE` có điều kiện); Redis lock (Redisson, có lease time và watchdog; cẩn thận các tranh luận về độ an toàn của Redlock); ZooKeeper/etcd; ShedLock cho scheduled job. Đồng thời thiết kế idempotent để chịu được trường hợp lock hết hạn giữa chừng.

Điểm cộng: đây là câu hỏi "thực tế" phân biệt senior; nên chủ động nêu rằng phần lớn bài toán đồng bộ trong hệ thống web nên được đẩy xuống DB thay vì giải bằng lock JVM.

</details>

---

## Bẫy thường gặp & câu hỏi follow-up

1. **"volatile làm biến thread-safe."**
   - (a) Sai: "Khai báo volatile là an toàn đa luồng."
   - (b) Vì sao sai: chỉ đúng với đọc/ghi đơn lẻ; thao tác ghép vẫn race. Follow-up chắc chắn: "Vậy `count++` thì sao?"
   - (c) Đúng: "volatile cho visibility và ordering, không cho tính nguyên tử của thao tác ghép; đếm thì dùng atomic hoặc lock."

2. **"volatile làm CPU flush cache ra RAM."**
   - (a) Sai: giải thích volatile bằng "đọc thẳng từ RAM, ghi thẳng xuống RAM".
   - (b) Vì sao sai: giao thức cache coherence (như MESI) đã giữ cache nhất quán; vấn đề thật là store buffer, register và reorder. Giải thích kiểu này cũng không áp dụng được cho các kiến trúc khác.
   - (c) Đúng: trả lời bằng ngôn ngữ happens-before, và nếu cần đi sâu thì nói về memory barrier.

3. **Quên `unlock()` trong `finally`, hoặc đặt `lock()` trong `try`.**
   - (a) Sai: `try { lock.lock(); ... } finally { lock.unlock(); }`.
   - (b) Vì sao sai: nếu `lock()` thất bại, `finally` gọi `unlock()` trên lock không giữ, ném `IllegalMonitorStateException` che mất lỗi gốc.
   - (c) Đúng: `lock.lock(); try { ... } finally { lock.unlock(); }`.

4. **"ReentrantLock nhanh hơn synchronized."**
   - (a) Sai: chọn `ReentrantLock` vì hiệu năng.
   - (b) Vì sao sai: đúng thời Java 5, không còn đúng; hiện tại tương đương.
   - (c) Đúng: "Chọn theo tính năng: cần timeout, interruptible, fairness, nhiều condition thì dùng `ReentrantLock`."

5. **"Fair lock tốt hơn vì công bằng."**
   - (a) Sai: bật fair cho mọi lock.
   - (b) Vì sao sai: throughput giảm mạnh do nhiều context switch và mất cơ hội barging.
   - (c) Đúng: "Chỉ dùng fair khi starvation là vấn đề thực sự đã đo được."

6. **Upgrade read lên write trong `ReentrantReadWriteLock`.**
   - (a) Sai: giữ read lock rồi gọi `writeLock().lock()`.
   - (b) Vì sao sai: write lock chờ mọi read lock nhả, kể cả của chính mình, nên tự deadlock.
   - (c) Đúng: "Nhả read lock rồi lấy write lock và kiểm tra lại điều kiện; hoặc dùng `StampedLock.tryConvertToWriteLock`."

7. **"StampedLock reentrant."**
   - (a) Sai: gọi lồng `writeLock()` trong cùng thread.
   - (b) Vì sao sai: `StampedLock` không reentrant, gọi lồng là tự deadlock.
   - (c) Đúng: "StampedLock không reentrant, không có Condition, không có owner."

8. **Hàm trong `updateAndGet`/`accumulateAndGet` có side effect.**
   - (a) Sai: ghi log hoặc gửi message bên trong hàm cập nhật.
   - (b) Vì sao sai: hàm có thể chạy nhiều lần khi CAS thất bại và retry.
   - (c) Đúng: "Hàm phải thuần túy; side effect làm sau khi cập nhật thành công."

9. **`ConcurrentHashMap.computeIfAbsent` với hàm chậm hoặc đệ quy sửa map.**
   - (a) Sai: gọi HTTP hoặc gọi `computeIfAbsent` lồng trong hàm compute.
   - (b) Vì sao sai: hàm chạy khi giữ lock của bin, chặn các key khác; sửa chính map có thể ném `IllegalStateException: Recursive update`.
   - (c) Đúng: "Giữ hàm compute nhanh; tính toán lâu thì lưu `CompletableFuture` vào map."

10. **DCL thiếu volatile.**
    - (a) Sai: viết DCL không có `volatile` và cho là đúng vì "đã có synchronized".
    - (b) Vì sao sai: lần check đầu không lấy lock nên không có happens-before. Follow-up: "Vì sao holder idiom không cần volatile?"
    - (c) Đúng: "Cần volatile; holder idiom không cần vì JVM đảm bảo khởi tạo class thread-safe và lazy."

11. **Dùng `LongAdder.sum()` để quyết định logic.**
    - (a) Sai: dùng `sum()` để chặn request khi vượt ngưỡng chính xác.
    - (b) Vì sao sai: `sum()` không phải snapshot nguyên tử.
    - (c) Đúng: "LongAdder cho metrics; logic cần giá trị chính xác dùng `AtomicLong` hoặc lock."

12. **Follow-up: "Thread chờ `ReentrantLock` có trạng thái gì?"**
    - (a) Sai: "BLOCKED."
    - (b) Vì sao sai: `ReentrantLock` dựa trên AQS dùng `LockSupport.park`.
    - (c) Đúng: "`WAITING` hoặc `TIMED_WAITING` (nếu dùng `tryLock` có timeout)."

13. **Follow-up: "`AtomicInteger` có dùng lock không?"**
    - (a) Sai: "Có, nó dùng synchronized bên trong."
    - (b) Vì sao sai: `AtomicInteger` dùng CAS hoặc `lock xadd`, không có lock ở mức Java.
    - (c) Đúng: "Không có lock ở mức Java, nhưng ở mức phần cứng, tiền tố `lock` khóa cache line trong thời gian thực hiện lệnh."

---

## Bài tập thực hành

1. **Tái hiện lỗi visibility:** chạy `VisibilityBug` ở Phần 1.1 (không dùng `-Xint`), quan sát chương trình treo. Thêm `volatile` và thấy nó dừng. Thử với `-Xint` (chỉ chạy interpreter) để thấy lỗi biến mất, rồi giải thích vì sao (gợi ý: không có JIT thì không có hoisting).
2. **Lost update:** 10 thread, mỗi thread tăng một `volatile int` 100.000 lần, in kết quả (sẽ nhỏ hơn 1.000.000). Sửa bằng `AtomicInteger`, `LongAdder`, `synchronized`; đo thời gian bằng JMH.
3. **Bounded buffer với Condition:** cài đặt `ConditionBoundedBuffer` và so sánh hiệu năng với `ArrayBlockingQueue` và bản `wait/notifyAll` ở file 3.1.
4. **Cache với ReadWriteLock và ConcurrentHashMap:** benchmark với tỷ lệ đọc/ghi 95/5 và 50/50, rút ra khi nào read-write lock có lợi.
5. **ABA:** viết lock-free stack (Treiber stack) bằng `AtomicReference`, tái hiện ABA bằng cách tái sử dụng node; sửa bằng `AtomicStampedReference`.
6. **jcstress (nâng cao):** viết test store buffering (Phần 2.4) với và không có `volatile`, đọc bảng kết quả để thấy kết quả `(0, 0)` xuất hiện khi không có volatile.

---

## Tài liệu tham khảo

- Brian Goetz et al., *Java Concurrency in Practice* — chương 3 (Sharing Objects), 13 (Explicit Locks), 15 (Atomic Variables and Nonblocking Synchronization), 16 (The Java Memory Model).
- Joshua Bloch, *Effective Java* (3rd ed.) — Item 3, 17, 78, 83.
- Java Language Specification, chương 17 "Threads and Locks": https://docs.oracle.com/javase/specs/
- Javadoc `java.util.concurrent` (mục Memory Consistency Properties), `java.util.concurrent.locks`, `java.util.concurrent.atomic`: https://docs.oracle.com/en/java/javase/21/docs/api/
- JSR-133 (Java Memory Model) FAQ và tài liệu: https://www.cs.umd.edu/~pugh/java/memoryModel/
- OpenJDK jcstress: https://github.com/openjdk/jcstress
- Microsoft Docs — Threading in .NET (`Interlocked`, `Volatile`, `Monitor`): https://learn.microsoft.com/dotnet/
