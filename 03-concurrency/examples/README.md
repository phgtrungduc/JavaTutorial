# 03-concurrency — code mẫu chạy được

Module này gom các ví dụ **plain Java 21** (không Spring, không thư viện ngoài) cho bốn file lý thuyết của chương 3. Concurrency là mảng "đọc thì hiểu, chạy mới tin": race condition làm mất hàng triệu lần cập nhật, vòng lặp thiếu `volatile` treo thật, deadlock hiện ra trong thread dump, pool `core=2/max=4/queue=2` reject đúng task thứ 7. Mỗi class có `main` in ra các dòng `[KẾT QUẢ]` kèm giải thích; phần đầu mỗi file có khối comment ghi rõ: minh họa điều gì, link tới Phần trong file `.md`, kết quả mong đợi và mục **"Thử chọc ngoáy"** (sửa một dòng, chạy lại, quan sát).

## Cách chạy

- **IntelliJ**: File > Open > chọn `pom.xml` ở thư mục gốc repo > Open as Project. Mở class bất kỳ, bấm nút Run xanh cạnh `main` (hoặc cạnh class test).
- **Maven** (chạy từ thư mục gốc repo):
  ```
  mvn -q -f 03-concurrency/examples/pom.xml test
  mvn -q -f 03-concurrency/examples/pom.xml compile exec:java -Dexec.mainClass=com.tutorial.concurrency.race.RaceConditionDemo
  ```
- **Source-file mode** (không cần Maven): mọi class `main` ở đây chỉ dùng JDK và không phụ thuộc class khác, nên chạy thẳng được:
  ```
  java 03-concurrency/examples/src/main/java/com/tutorial/concurrency/race/RaceConditionDemo.java
  ```
- Tiếng Việt bị lỗi font trong terminal Windows? Chạy `chcp 65001` trước, và với `exec:java` thì đặt `MAVEN_OPTS=-Dstdout.encoding=UTF-8`. Trong IntelliJ không gặp vấn đề này.

## Danh sách ví dụ

Package gốc: `com.tutorial.concurrency`. Lệnh chạy viết tắt: `exec <Class>` nghĩa là `mvn -q -f 03-concurrency/examples/pom.xml compile exec:java -Dexec.mainClass=com.tutorial.concurrency.<Class>`.

| File / Class | Minh họa gì | Phần trong file .md | Lệnh chạy |
|---|---|---|---|
| `race/RaceConditionDemo` | `count++` mất cập nhật với 8 thread; 4 cách sửa: `synchronized`, `ReentrantLock`, `AtomicLong`, `LongAdder` (kèm thời gian) | 01 Phần 5.1–5.4; 02 Phần 6, 8.2, 8.4 | `exec race.RaceConditionDemo` |
| `jmm/VisibilityDemo` | `while (!stop)` treo khi thiếu `volatile` (JIT hoisting), có timeout tự thoát | 02 Phần 1.1, 2, 3 | `exec jmm.VisibilityDemo` |
| `jmm/DoubleCheckedLockingDemo` | Lazy singleton: bản ngây thơ tạo 16 instance; DCL + `volatile`; holder idiom | 02 Phần 4, 5 | `exec jmm.DoubleCheckedLockingDemo` |
| `deadlock/TransferDeadlockDemo` | Deadlock chuyển tiền A↔B, phát hiện bằng `ThreadMXBean` (như `jstack`); sửa bằng thứ tự khóa và `tryLock` + lùi ngẫu nhiên | 01 Phần 7.1–7.2; 02 Phần 6.5 | `exec deadlock.TransferDeadlockDemo` |
| `waitnotify/BoundedBufferDemo` | Producer–consumer: `wait/notifyAll` vs `ReentrantLock` + 2 `Condition` | 01 Phần 6.3–6.5; 02 Phần 6.6 | `exec waitnotify.BoundedBufferDemo` |
| `locks/ReadWriteLockDemo` | `ReentrantReadWriteLock` (đọc song song, downgrade được, upgrade thì tự deadlock); `StampedLock` optimistic read + `validate` | 02 Phần 7 | `exec locks.ReadWriteLockDemo` |
| `executor/ThreadPoolSubmitFlowDemo` | Submit 7 task vào pool core=2, max=4, queue=2: RUN / QUEUE / RUN vượt core / REJECT, đúng bảng trong file 03 | 03 Phần 2.2, 2.4 | `exec executor.ThreadPoolSubmitFlowDemo` |
| `executor/CompletableFutureDemo` | `supplyAsync` rơi vào commonPool; `thenApply`/`thenCompose`/`thenCombine`/`allOf`; `exceptionally`/`handle`; `orTimeout`/`completeOnTimeout`; callback chạy ở thread nào | 03 Phần 8, 9.4 | `exec executor.CompletableFutureDemo` |
| `collections/ConcurrentHashMapDemo` | `HashMap` và CHM "get rồi put" đều mất cập nhật; `merge`/`compute`/`LongAdder` đúng | 04 Phần 1.6 | `exec collections.ConcurrentHashMapDemo` |
| `synchronizers/SynchronizersDemo` | `CountDownLatch` (chờ 3 nguồn dữ liệu mới mở phiên), `CyclicBarrier` (tính P&L theo vòng), `Semaphore` (tối đa 3 phiên gửi lệnh) | 04 Phần 4.1–4.3, 4.6 | `exec synchronizers.SynchronizersDemo` |
| `virtualthreads/VirtualThreadsDemo` | 10.000 tác vụ chặn: pool 200 platform thread (~6 s) vs virtual thread (<1 s); pinning với `synchronized` trên JDK 21–23, đã hết từ JDK 24 (JEP 491) | 04 Phần 5.2–5.8 | `exec virtualthreads.VirtualThreadsDemo` |
| `threadlocal/ThreadLocalLeakDemo` | ThreadLocal quên `remove()` trong pool: request ẩn danh thấy tài khoản của request trước | 01 Phần 8 | `exec threadlocal.ThreadLocalLeakDemo` |

Test JUnit (`src/test/java`, chạy bằng `mvn test`, 12 test):

| Test | Kiểm tra gì |
|---|---|
| `RaceConditionDemoTest` | 4 cách sửa cho kết quả chính xác; bản không đồng bộ không bao giờ vượt giá trị đúng (không assert "luôn sai" vì race mang tính xác suất) |
| `ThreadPoolSubmitFlowDemoTest` | Đúng chuỗi quyết định của 7 task, poolSize 1,2,2,2,3,4,4, T5/T6 chạy trước T3/T4 |
| `TransferDeadlockDemoTest` | Hai cách sửa deadlock chạy xong trong thời hạn (`assertTimeoutPreemptively`) và bảo toàn tổng tiền |
| `BoundedBufferDemoTest` | Cả hai bounded buffer chuyển đủ lệnh, checksum khớp, không vượt capacity |
| `ThreadLocalLeakDemoTest` | Assert có chủ đích hành vi SAI (quên remove thì rò dữ liệu) và hành vi đúng (finally remove) |

## Thứ tự gợi ý và một thí nghiệm "chọc ngoáy" nổi bật cho mỗi ví dụ

1. **RaceConditionDemo**: thêm `volatile` vào `UnsafeCounter.count` rồi chạy lại. Vẫn sai, vì `volatile` không làm `count++` thành nguyên tử.
2. **VisibilityDemo**: chạy bằng `java -Xint ...VisibilityDemo.java` (tắt JIT). Bản thiếu `volatile` lại dừng được, chứng tỏ thủ phạm là tối ưu của JIT. Lưu ý: hành vi treo phụ thuộc JIT, JLS chỉ cho phép chứ không bắt buộc; nếu máy bạn không thấy treo, tăng `WARMUP_MS`.
3. **DoubleCheckedLockingDemo**: bỏ lần kiểm tra thứ hai trong khối `synchronized`, lập tức lại tạo nhiều instance.
4. **TransferDeadlockDemo**: tăng `DETECT_AFTER_MS` lên 30000, trong lúc chờ chạy `jps -l` rồi `jstack <pid>` để tự đọc dòng "Found one Java-level deadlock".
5. **BoundedBufferDemo**: đổi `while` thành `if` trong `WaitNotifyBuffer`, thấy buffer vượt capacity hoặc ném `NoSuchElementException`.
6. **ReadWriteLockDemo**: bỏ khối `validate(stamp)` trong `BestBidAsk.read`, thỉnh thoảng sẽ thấy bid > ask (đọc bị "xé").
7. **ThreadPoolSubmitFlowDemo**: đổi queue sang `new LinkedBlockingQueue<>()`, pool không bao giờ vượt 2 thread và không bao giờ reject. Đây là cái bẫy của `Executors.newFixedThreadPool`.
8. **CompletableFutureDemo**: đổi `thenCompose` thành `thenApply`, kiểu trả về thành `CompletableFuture<CompletableFuture<Long>>` và không compile được nữa.
9. **ConcurrentHashMapDemo**: `put("FPT", null)` vào CHM, ném NPE. Từ đó trả lời câu "vì sao CHM cấm null".
10. **SynchronizersDemo**: bỏ `release()` trong finally của Semaphore để thấy rò permit làm các thread sau bị chặn vĩnh viễn.
11. **VirtualThreadsDemo**: thay `sleep(100)` bằng vòng lặp CPU, ưu thế của virtual thread biến mất (CPU-bound thì giới hạn là số core).
12. **ThreadLocalLeakDemo**: đổi pool thành 2 thread, lỗi trở nên chập chờn, đúng kiểu lỗi production "chỉ lộ ra dưới tải".

## Ghi chú

- Kết quả của các demo race/visibility **mang tính xác suất** và có thể khác mỗi lần chạy. Thời gian in ra chỉ để tham khảo, không phải benchmark (muốn đo nghiêm túc thì dùng JMH).
- Code viết cho Java 21 và không bật preview. Vì vậy **Scoped Values** (final từ JDK 25) và **Structured Concurrency** (vẫn preview) chỉ được nhắc trong comment; đọc Phần 6 của `04-concurrent-collections-virtual-threads.md`.
- Các thread có thể bị kẹt (deadlock, visibility) đều là daemon và mọi `join`/`await` đều có timeout, nên không demo nào treo terminal của bạn. Ngoại lệ duy nhất là khi bạn cố ý làm theo các thí nghiệm "treo vĩnh viễn" ghi trong comment.
