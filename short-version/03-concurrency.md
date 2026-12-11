# Concurrency (đa luồng) — bản phân tích sâu

> Bản này chỉ giữ những chủ đề gần như chắc chắn bị hỏi ở vòng Senior, nhưng mỗi chủ đề được phân tích tới tận gốc: đi qua ví dụ với giá trị thật, trích mã nguồn JDK, giải thích vì sao thiết kế như vậy, sự cố production và chuỗi câu hỏi đào sâu kèm đáp án. Mục tiêu: đọc xong không cần mở thêm tài liệu nào khác.
>
> Bản đầy đủ gồm 4 file: [3.1 Thread cơ bản và đồng bộ](../03-concurrency/01-thread-co-ban-va-dong-bo.md), [3.2 JMM, Lock và Atomic](../03-concurrency/02-java-memory-model-locks-atomic.md), [3.3 Executor và CompletableFuture](../03-concurrency/03-executor-completablefuture.md), [3.4 Concurrent collections và Virtual threads](../03-concurrency/04-concurrent-collections-virtual-threads.md). Code chạy thử: [03-concurrency/examples](../03-concurrency/examples/README.md).
>
> Cách chạy nhanh một ví dụ (Java 21, không cần Maven): `java 03-concurrency/examples/src/main/java/com/tutorial/concurrency/race/RaceConditionDemo.java` từ thư mục gốc repo. Trên Windows nếu lỗi font tiếng Việt thì chạy `chcp 65001` trước.
>
> ⚠️ Về mã nguồn trích dẫn: các đoạn mã JDK được chép từ `src.zip` của JDK 26 đang cài trên máy. Với những method được trích, logic giống JDK 21 (phiên bản mục tiêu); chỗ nào khác giữa các phiên bản đều được ghi rõ tại chỗ.

## Mục lục

- [1. Race condition, synchronized và monitor](#1-race-condition-synchronized-và-monitor)
- [2. Java Memory Model: visibility, reordering, happens-before, volatile](#2-java-memory-model-visibility-reordering-happens-before-volatile)
- [3. CAS, Atomic và LongAdder](#3-cas-atomic-và-longadder)
- [4. ReentrantLock, AQS và so sánh với synchronized](#4-reentrantlock-aqs-và-so-sánh-với-synchronized)
- [5. Deadlock](#5-deadlock)
- [6. ThreadPoolExecutor](#6-threadpoolexecutor)
- [7. CompletableFuture](#7-completablefuture)
- [8. ConcurrentHashMap](#8-concurrenthashmap)
- [9. Virtual threads](#9-virtual-threads)
- [10. ThreadLocal và memory leak trong thread pool](#10-threadlocal-và-memory-leak-trong-thread-pool)
- [Các câu hỏi nhanh](#các-câu-hỏi-nhanh)
- [Tự kiểm tra](#tự-kiểm-tra)

---

## 1. Race condition, synchronized và monitor

**Interviewer muốn kiểm tra gì.** Câu mở thường là *"`count++` có thread-safe không? Vì sao? Sửa thế nào?"*, rồi tiếp *"`synchronized` hoạt động ra sao bên trong?"*. Câu trả lời của bạn sẽ được xếp vào một trong ba tầng:

- Tầng "dùng được": bạn biết là cần khóa.
- Tầng "hiểu cơ chế": bạn chỉ ra `count++` thật ra là ba lệnh bytecode, biết `synchronized` đảm bảo **cả** loại trừ lẫn visibility, biết khóa nằm trên object nào và vì sao nó cho phép vào lại (reentrant).
- Tầng "từng debug production": bạn đọc được trạng thái `BLOCKED` trong thread dump, và biết `synchronized` vô dụng khi service chạy nhiều instance.

### 1.1. Bài toán cụ thể

Hệ thống khớp lệnh chứng khoán có một bộ đếm số lệnh đã khớp trong ngày. Nhiều thread khớp lệnh cùng tăng bộ đếm này:

```java
public class MatchCounter {
    private int count = 0;
    public void increment() { count++; }
    public int get() { return count; }
}
// 2 thread, mỗi thread gọi increment() 100_000 lần, rồi join
// Kỳ vọng: 200000. Thực tế: 137512, 161004, ... mỗi lần chạy một số khác, hầu như luôn nhỏ hơn.
```

Hậu quả nghiệp vụ là báo cáo cuối ngày lệch với số lệnh thật, nên đối soát với sở giao dịch thất bại. Điều khó chịu nhất là lỗi **không tái hiện được** trên máy dev: chạy một thread thì lúc nào cũng đúng. Đây là đặc điểm chung của lỗi concurrency: nó phụ thuộc vào thời điểm các thread chen nhau, nên hiếm khi xuất hiện đúng lúc bạn đang debug.

### 1.2. Bên trong hoạt động thế nào — đi từng bước

Để hiểu vì sao số bị thiếu, ta cần nhìn xem JVM thực sự chạy `count++` thế nào, rồi xem `synchronized` chặn khoảng hở đó bằng cách nào và nó cất "ổ khóa" ở đâu.

**Cần nhớ:** race condition (đọc–sửa–ghi, check-then-act), monitor, 3 cách dùng `synchronized` (instance method / static method / block), `synchronized` = loại trừ + visibility, reentrant, entry set (`BLOCKED`) và wait set (`WAITING`).

**Bước 1: `count++` trông như một lệnh, nhưng thật ra là ba lệnh.** Biên dịch class trên rồi chạy `javap -c MatchCounter.class` để xem bytecode (đã chạy thật):

```
public void increment();
  Code:
     0: aload_0
     1: dup
     2: getfield      #7     // Field count:I     ← ĐỌC count lên operand stack
     5: iconst_1
     6: iadd                                    ← CỘNG 1 (trên stack, riêng của thread)
     7: putfield      #7     // Field count:I     ← GHI lại vào field
    10: return
```

Bạn chỉ cần nhìn ba dòng có chú thích. Lệnh thứ nhất đọc giá trị `count` từ object lên **operand stack**, tức vùng làm việc tạm riêng của từng thread. Lệnh thứ hai cộng 1 trên vùng tạm đó. Lệnh thứ ba ghi kết quả ngược lại vào object. Như vậy giữa lúc đọc và lúc ghi có một khoảng hở. Thread có thể bị hệ điều hành tạm dừng ở bất kỳ đâu trong khoảng hở đó, hoặc hai thread chạy song song thật trên hai core.

Bảng dưới đây đi qua từng thời điểm khi `count` đang là 5 và hai thread cùng tăng:

| Thời điểm | Thread 1 | Thread 2 | `count` trong bộ nhớ | Giải thích |
|---|---|---|---|---|
| t1 | đọc → 5 | | 5 | T1 đọc 5 lên stack riêng của nó. |
| t2 | | đọc → 5 | 5 | T2 cũng đọc 5, vì T1 chưa ghi gì. |
| t3 | cộng → 6 | | 5 | T1 tính ra 6 trên stack của mình. |
| t4 | | cộng → 6 | 5 | T2 cũng tính ra 6. |
| t5 | ghi 6 | | 6 | T1 ghi 6. |
| t6 | | ghi 6 | 6 | T2 ghi đè 6: **một lần tăng bị mất**, lẽ ra phải là 7. |

Tình huống mà kết quả phụ thuộc vào thứ tự xen kẽ giữa các thread như vậy gọi là **race condition** (điều kiện tranh chấp). Đoạn code đọc, sửa rồi ghi dữ liệu chung, và vì thế phải chạy trọn vẹn không bị chen ngang, gọi là **critical section** (vùng găng).

Race còn một dạng phổ biến thứ hai gọi là **check-then-act** (kiểm tra rồi hành động). Ví dụ `if (!map.containsKey(k)) map.put(k, v)` hay `if (balance >= amount) balance -= amount`. Lỗi nằm ở chỗ giữa lúc "kiểm tra" và lúc "hành động", một thread khác đã kịp đổi trạng thái, nên điều bạn vừa kiểm tra không còn đúng nữa.

> 💡 Hình dung đời thường: hai thủ quỹ cùng nhìn sổ thấy "5 triệu", mỗi người nhận 1 triệu tiền nộp, tự tính "6 triệu" và ghi đè lên sổ. Két có 7 triệu, sổ ghi 6.

**Bước 2: `synchronized` biến khoảng hở thành vùng độc quyền.** Trong Java, mọi object đều có thể dùng làm ổ khóa. Ổ khóa gắn với object này gọi là **monitor** (hay **intrinsic lock**, khóa nội tại, vì nó có sẵn trong mọi object chứ không phải một class riêng). Khi bạn viết `synchronized (this) { count++; }`, thread phải giành được monitor của `this` rồi mới được vào khối lệnh, và chỉ một thread giữ monitor tại một thời điểm.

**Có 3 cách dùng `synchronized`, khác nhau ở chỗ khóa trên object nào.** Interviewer thường hỏi thẳng "có mấy cách dùng `synchronized`?", nên hãy nắm cả ba cùng với object bị khóa của từng cách:

1. **Synchronized instance method**: đặt từ khóa lên một method thường. Thread phải lấy monitor của **instance hiện tại** (`this`) trước khi chạy method.

   ```java
   public synchronized void increment() { count++; }          // khóa trên this
   ```

2. **Synchronized static method**: đặt từ khóa lên một method `static`. Vì method static không có `this`, thread lấy monitor của **object `Class`** đại diện cho class đó (`MatchCounter.class`).

   ```java
   public static synchronized void resetAll() { total = 0; }  // khóa trên MatchCounter.class
   ```

3. **Synchronized block**: chỉ khóa một đoạn code, trên **object do bạn chỉ định** trong ngoặc. Cách này cho phép thu hẹp vùng găng (chỉ khóa đúng mấy dòng cần khóa) và chọn một object khóa riêng mà code bên ngoài không chạm tới được.

   ```java
   private final Object lock = new Object();
   public void increment() {
       validate();                   // không cần khóa
       synchronized (lock) {         // khóa trên object lock
           count++;
       }
   }
   ```

Cả ba cách đều dùng chung một cơ chế monitor bên dưới; chỗ khác nhau duy nhất là **object nào** được dùng làm ổ khóa. Điều đó quyết định hai đoạn code có chặn nhau hay không, và bước 5 bên dưới sẽ quay lại chi tiết này.

Để thấy compiler dịch `synchronized` thành gì, hãy `javap -c` lần nữa (đã chạy thật, rút gọn phần comment):

```
 3: monitorenter              ← lấy monitor của object (this)
 4: aload_0
 5: dup
 6: getfield      #7
 9: iconst_1
10: iadd
11: putfield      #7
14: aload_1
15: monitorexit               ← nhả monitor ở đường bình thường
16: goto          24
19: astore_2                  ← exception handler
20: aload_1
21: monitorexit               ← nhả monitor ở đường có exception
22: aload_2
23: athrow
Exception table:  from 4 to 16 target 19 type any
                  from 19 to 22 target 19 type any
```

Ba lệnh đọc, cộng, ghi giờ nằm gọn giữa `monitorenter` và `monitorexit`. Điều đáng chú ý là compiler sinh ra **hai** lệnh `monitorexit`:

- Lệnh ở vị trí 15 chạy khi khối lệnh kết thúc bình thường.
- Lệnh ở vị trí 21 nằm trong một exception handler. Bảng `Exception table` ở cuối nói rằng nếu có bất kỳ exception nào (`type any`) xảy ra từ lệnh 4 tới 16, JVM nhảy tới lệnh 19, nhả monitor rồi ném exception tiếp (`athrow`).

Nhờ vậy lock **luôn được nhả**, kể cả khi có exception. Đó là lý do bạn không bao giờ "quên unlock" với `synchronized`, còn với `ReentrantLock` thì bạn có thể quên (Phần 4).

Nếu bạn khai báo cả method là `synchronized` thì bytecode trong thân method không có `monitorenter` nào. Thay vào đó method được đánh một cờ "synchronized" trong metadata, và JVM tự lấy monitor khi vào method, tự nhả khi ra.

> 📎 **Để tra mã nguồn (không cần thuộc):** ba lệnh của `count++` = `getfield`, `iadd`, `putfield`; cờ của method `synchronized` = `ACC_SYNCHRONIZED`.

**Bước 3: monitor được cất ở đâu?** Câu hỏi tiếp theo của interviewer thường là "vậy cái khóa đó nằm ở đâu trong object?". Để trả lời, cần biết mỗi object trên heap có một phần đầu gọi là **object header**, nơi JVM ghi thông tin quản lý của riêng nó, tách biệt với các field bạn khai báo. Word (ô nhớ) đầu tiên của header gọi là **mark word**. Trên JVM 64-bit nó dài 8 byte, và JVM dùng nó để ghi nhiều thứ: hashCode của object, tuổi của object dùng cho GC, và **trạng thái khóa**.

Một ô 8 byte không đủ chỗ chứa tất cả cùng lúc, nên HotSpot dùng **2 bit cuối** của mark word làm "nhãn" cho biết phần còn lại đang mang ý nghĩa gì. Đọc bảng dưới theo trình tự một object đi qua khi bị khóa ngày càng nặng:

| 2 bit cuối | Trạng thái | Khi nào | Chi phí |
|---|---|---|---|
| `01` | Không khóa | Bình thường | 0 |
| `00` | **Thin lock** (khóa nhẹ, lightweight) | Một thread lấy lock mà không ai tranh: chỉ cần một lệnh CAS lên mark word | Một CAS, vài chục nano giây, không cần hệ điều hành |
| `10` | **Inflated** (khóa nặng, heavyweight) | Có tranh chấp thật, hoặc có thread gọi `wait()`: mark word trỏ tới một cấu trúc monitor đầy đủ nằm ngoài object | Thread thua phải spin rồi park ở mức hệ điều hành, tốn micro giây |
| `11` | Dành cho GC đánh dấu | | |

Hãy đi theo một object cụ thể để thấy các trạng thái này nối với nhau:

1. Object vừa tạo, chưa ai khóa: 2 bit cuối là `01`.
2. Thread T1 vào `synchronized(obj)` và không ai tranh. T1 chỉ cần thực hiện một lệnh **CAS** (compare-and-swap, "so sánh rồi đổi" một ô nhớ trong một bước nguyên tử, Phần 3 sẽ giải thích kỹ) để đổi mark word sang trạng thái thin lock, đánh dấu "T1 đang giữ". Không cần hỏi hệ điều hành gì cả, nên rất rẻ.
3. Trong lúc T1 còn giữ, T2 cũng muốn vào. CAS của T2 thất bại vì mark word không còn ở trạng thái "trống". Lúc này một ô 8 byte không đủ để ghi "ai đang giữ, ai đang chờ", nên JVM **inflate** (phồng) khóa: nó tạo một cấu trúc monitor đầy đủ ở bên ngoài object (viết bằng C++ trong JVM), rồi ghi con trỏ tới cấu trúc đó vào mark word, kèm nhãn `10`.
4. Từ đây mọi thông tin về khóa nằm trong cấu trúc monitor đó. T2 thử quay vòng (**spin**) một lúc xem T1 có nhả sớm không; nếu không, T2 **park**, tức nhờ hệ điều hành cho ngủ hẳn cho tới khi được đánh thức. Việc ngủ và đánh thức qua hệ điều hành tốn cỡ micro giây, đắt hơn một CAS cả trăm lần.

Bên trong monitor đầy đủ có ba thứ đáng nhớ: **owner** (thread đang giữ khóa), **recursions** (số lần owner đã vào lại, dùng cho reentrant ở bước 4), và hai tập thread đang chờ:

```
  Monitor của object X
  ├── owner      = T1        (thread đang giữ lock, recursions = 0)
  ├── entry set  = [T2, T3]  (chờ GIÀNH lock → trạng thái BLOCKED)
  └── wait set   = [T4]      (đã giữ lock, gọi X.wait() để nhả lock và chờ ĐIỀU KIỆN → WAITING)

  X.wait()   : owner nhả lock, tự chuyển mình vào wait set
  X.notify() : chuyển MỘT thread từ wait set sang hàng giành lock (chưa chạy ngay,
               phải chờ owner nhả lock rồi giành lại monitor như mọi thread khác)
```

Hai tập chờ này khác nhau ở chỗ thread đang chờ **cái gì**:

- **Entry set** là nơi thread đứng chờ để **vào** khối `synchronized`. Nó chưa có khóa và đang muốn giành khóa. Trong thread dump, thread ở đây có trạng thái `BLOCKED`.
- **Wait set** là nơi thread đã **từng** giữ khóa, rồi gọi `wait()` để tự nhả khóa và ngủ chờ một điều kiện (ví dụ "hàng đợi có phần tử"). Trạng thái của nó là `WAITING`. Nó chỉ quay lại tranh khóa khi được `notify`/`notifyAll` đánh thức (hoặc bị interrupt, hết timeout, hay thức dậy ngẫu nhiên, gọi là spurious wakeup).

**`BLOCKED` và `WAITING` là hai trong sáu trạng thái của một thread Java.** Vì từ đây trở đi tài liệu liên tục nhắc tới các trạng thái này khi đọc thread dump, hãy nắm đủ cả sáu (đúng tên trong enum `Thread.State`), kèm việc gì đưa thread vào từng trạng thái:

1. **`NEW`**: đã `new Thread(...)` nhưng chưa gọi `start()`.
2. **`RUNNABLE`**: đã `start()` và đang chạy hoặc sẵn sàng chạy. Java không tách "đang chạy" với "chờ CPU"; thread đang chặn trong một lời gọi native như đọc socket cũng hiện là `RUNNABLE`.
3. **`BLOCKED`**: đứng ở entry set, chờ giành monitor để vào một khối `synchronized`. Chỉ `synchronized` mới sinh ra trạng thái này.
4. **`WAITING`**: chờ không thời hạn cho tới khi thread khác đánh thức: `obj.wait()`, `t.join()`, `LockSupport.park()` (cũng là cách `ReentrantLock` cho thread chờ, Phần 4).
5. **`TIMED_WAITING`**: như `WAITING` nhưng có hạn: `Thread.sleep(ms)`, `wait(ms)`, `join(ms)`, `tryLock(timeout)`.
6. **`TERMINATED`**: method `run()` đã kết thúc, bình thường hay bằng exception.

```java
Thread t = new Thread(() -> {
    synchronized (lock) { lock.wait(); }   // trong lúc chờ: WAITING
});
System.out.println(t.getState());          // NEW
t.start();                                  // RUNNABLE, rồi BLOCKED nếu lock đang bị giữ, rồi WAITING
```

Đoạn code trên cho thấy một thread có thể đi qua nhiều trạng thái chỉ trong vài dòng: vừa tạo là `NEW`; `start()` xong là `RUNNABLE`; nếu lúc đó thread khác đang giữ `lock` thì nó `BLOCKED` ở entry set; vào được khối và gọi `wait()` thì nó nhả lock và sang `WAITING` ở wait set. (Code đã lược phần bắt `InterruptedException` cho gọn.)

Sơ đồ monitor ở trên (owner, entry set, wait set) cũng trả lời một câu hỏi phỏng vấn kinh điển: vì sao `wait()`/`notify()` là method của `Object` chứ không phải của `Thread`? Vì chúng thao tác trên wait set của monitor, mà monitor gắn với object. Cũng vì thế bạn phải gọi chúng khi đang giữ monitor của object đó; gọi khi không giữ sẽ nhận `IllegalMonitorStateException`.

> 📎 **Để tra mã nguồn (không cần thuộc):** cấu trúc monitor đầy đủ trong HotSpot = `ObjectMonitor` (C++); entry set = `_cxq` + `_EntryList`, wait set = `_WaitSet`, đếm vào lại = `_recursions`.

> ⚠️ Phụ thuộc phiên bản: **biased locking** đã bị tắt mặc định từ JDK 15 (JEP 374) và bị gỡ hẳn sau đó, đừng nhắc như kiến thức hiện hành. Từ JDK 23, HotSpot mặc định dùng cơ chế "lightweight locking" mới (mỗi thread có một lock stack nhỏ thay vì chép mark word ra stack frame), nhưng ý tưởng "không tranh chấp thì chỉ một CAS, tranh chấp mới inflate thành monitor đầy đủ" vẫn giữ nguyên. Khi phỏng vấn, nói ở mức ý tưởng này là đủ.

**Bước 4: vì sao một thread vào lại được khóa mình đang giữ?** Tính chất này gọi là **reentrant** (vào lại được). Monitor làm được điều đó vì nó nhớ owner là ai và đếm số lần owner đã vào. Lấy ví dụ `Child.doSomething()` (có `synchronized`) gọi `super.doSomething()` (cũng `synchronized` trên cùng `this`):

| Bước | Hành động | Owner | Đếm | Giải thích |
|---|---|---|---|---|
| 1 | T1 vào `Child.doSomething()` | T1 | 1 | Lock trống, T1 lấy. |
| 2 | T1 gọi `super.doSomething()` | T1 | 2 | Lock đang bị giữ, nhưng owner chính là T1 nên được vào luôn. |
| 3 | Ra khỏi method cha | T1 | 1 | Chưa nhả thật. |
| 4 | Ra khỏi method con | không | 0 | Về 0 mới nhả, thread khác mới vào được. |

Nếu lock không reentrant, ở bước 2 T1 sẽ đứng chờ một cái khóa mà chính nó đang giữ, tức tự deadlock với chính mình.

**Bước 5: lock nằm trên object nào?** Đây là chỗ nhiều người viết `synchronized` ở hai nơi rồi tưởng chúng chặn nhau. Quy tắc là: hai đoạn code chỉ loại trừ nhau khi khóa trên **cùng một object**.

| Cách viết | Khóa trên |
|---|---|
| Method `synchronized` thường, `synchronized (this)` | Instance hiện tại |
| Method `static synchronized`, `synchronized (Counter.class)` | Object `Class` (mỗi ClassLoader một object) |
| `synchronized (lock)` với `private final Object lock` | Object `lock` |

Hệ quả là một instance method `synchronized` và một static method `synchronized` **không chặn nhau**, vì chúng khóa trên hai object khác nhau. Nếu cả hai cùng sửa một field static thì vẫn có race.

**Bước 6: phần thứ hai mà nhiều người quên — visibility.** `synchronized` đảm bảo hai điều chứ không chỉ một:

- **Mutual exclusion** (loại trừ lẫn nhau): tại một thời điểm chỉ một thread ở trong vùng găng.
- **Visibility** (nhìn thấy được): mọi thay đổi mà thread A làm trước khi nhả monitor M đều được thread B thấy sau khi B lấy M.

Chính vì vế thứ hai, **getter cũng phải `synchronized`**. Mục đích không phải chặn hai thread cùng đọc (đọc cùng lúc thì không hỏng gì), mà để thread đọc chắc chắn thấy giá trị mới nhất. Nếu getter không lấy monitor, nó không được hưởng đảm bảo visibility và có thể đọc mãi một giá trị cũ. Vì sao lại có chuyện "đọc mãi giá trị cũ" thì Phần 2 (happens-before) sẽ giải thích.

### 1.3. Vì sao thiết kế như vậy — trade-off

- **Vì sao mọi object đều có thể làm lock?** Java 1.0 chọn mô hình monitor của Hoare/Brinch Hansen và gắn khóa vào object, để viết một class thread-safe chỉ cần thêm `synchronized` vào method. Cái giá thứ nhất là mark word phải dành chỗ cho trạng thái lock. Cái giá thứ hai là vì ai cũng `synchronized` được trên object của bạn, code bên ngoài có thể vô tình tranh lock với bạn. Phương án an toàn hơn là khóa trên một `private final Object lock` mà không ai bên ngoài chạm tới được.
- **Vì sao có thin lock rồi mới inflate?** Đo đạc thực tế cho thấy phần lớn lock không bao giờ bị tranh chấp. Vì vậy JVM tối ưu cho trường hợp phổ biến (chỉ một CAS) và chỉ trả giá đắt (cho thread ngủ và đánh thức qua hệ điều hành) khi thật sự có tranh chấp. Mặt trái là lock bị tranh chấp nặng thì rất đắt; khi đó nên thu hẹp vùng khóa hoặc chuyển sang cấu trúc lock-free.
- **Vì sao `synchronized` không có timeout, không interrupt được, không fair?** Thiết kế từ Java 1.0 ưu tiên sự đơn giản và không thể dùng sai (luôn nhả lock). Khi cần những tính năng đó, Java 5 thêm `ReentrantLock` (Phần 4) thay vì làm phức tạp từ khóa có sẵn.
- **Vì sao không khóa trên String literal hay `Integer`?** Vì đó là object dùng chung toàn JVM: String literal được intern (mọi chỗ viết `"LOCK"` đều trỏ tới cùng một object), còn `Integer` từ -128 tới 127 được cache. `synchronized ("LOCK")` của bạn có thể trùng với một thư viện khác, gây tranh chấp hoặc deadlock không ai hiểu nổi.

### 1.4. Khi chạy thật (production): lỗi hay gặp, triệu chứng, cách phát hiện, cách sửa

**Sự cố 1: request chậm hàng loạt vì một lock "nóng".** Triệu chứng là latency p99 tăng vọt khi tải cao, trong khi CPU lại không cao. CPU thấp mà chậm là dấu hiệu các thread đang **đứng chờ** chứ không phải đang làm việc.

Cách chẩn đoán là chụp thread dump vài lần, cách nhau vài giây (`jcmd <pid> Thread.print > dump1.txt`). Trong dump bạn sẽ thấy hàng chục thread `http-nio-8080-exec-*` ở trạng thái `BLOCKED (on object monitor)` kèm dòng `- waiting to lock <0x...> (a com.x.PriceCache)`. Đồng thời có đúng một thread mang dòng `- locked <0x...>` với cùng địa chỉ đó, và stack của nó đang gọi HTTP hoặc DB. Nguyên nhân: có I/O nằm bên trong vùng `synchronized`, nên mọi thread khác phải chờ cả lời gọi mạng.

Cách sửa là đưa I/O ra ngoài lock (đọc dữ liệu trước, chỉ khóa lúc cập nhật state), hoặc dùng `ConcurrentHashMap.computeIfAbsent` với hàm ngắn, hoặc dùng cache lock-free.

**Sự cố 2: `synchronized` trong service Spring chạy nhiều instance.** Triệu chứng: team đã thêm `synchronized` vào `OrderService.reserveStock()` nhưng thỉnh thoảng vẫn bán vượt tồn kho. Nguyên nhân là monitor chỉ có nghĩa **trong một JVM**. Ba pod là ba JVM, tức ba monitor độc lập không biết gì về nhau. Cách sửa là khóa ở tầng mà các pod dùng chung:

- Câu lệnh có điều kiện ngay trong DB: `UPDATE stock SET qty = qty - ? WHERE sku = ? AND qty >= ?`, rồi kiểm tra số dòng bị ảnh hưởng (0 dòng nghĩa là không đủ hàng).
- Optimistic locking bằng `@Version`, hoặc `SELECT ... FOR UPDATE`.
- Distributed lock (Redis, ZooKeeper) khi thật sự cần.

**Sự cố 3: chỉ đồng bộ phần ghi.** Triệu chứng: dashboard trên một số node thỉnh thoảng hiển thị một con số cũ "mãi không đổi". Nguyên nhân: setter có `synchronized` nhưng getter thì không, nên thread đọc không được đảm bảo visibility (bước 6). Cách sửa là mọi truy cập vào state chia sẻ đều dùng cùng một lock, hoặc nếu chỉ là một biến đơn thì đổi sang `volatile`/`AtomicLong`.

### 1.5. Chuỗi follow-up interviewer hay hỏi tiếp

**Hỏi: Thêm `volatile` vào `count` có sửa được `count++` không?**
Không. `volatile` làm cho mỗi lần đọc và mỗi lần ghi riêng lẻ được thread khác nhìn thấy ngay, nhưng nó không gộp ba lệnh đọc, cộng, ghi thành một. Timeline ở bảng 1.2 vẫn xảy ra y hệt: hai thread vẫn có thể cùng đọc 5 và cùng ghi 6. Muốn thao tác nguyên tử thì phải dùng `AtomicInteger.incrementAndGet()`, `LongAdder` hoặc lock.

**Hỏi: Static synchronized method và instance synchronized method có chặn nhau không?**
Không, vì một cái khóa trên object `Class`, cái kia khóa trên instance. Hai lock khác nhau nên hai thread chạy song song được. Nếu cả hai cùng sửa một field static thì vẫn có race, dù "cả hai đều có `synchronized`".

**Hỏi: Thread đang chờ vào `synchronized` và thread đang `wait()` khác nhau thế nào?**
Thread chờ vào nằm ở entry set với trạng thái `BLOCKED`: nó chưa có lock và đang muốn giành lock. Thread đã gọi `wait()` thì nằm ở wait set với trạng thái `WAITING` (hoặc `TIMED_WAITING` nếu gọi `wait(ms)`): nó từng có lock và đã tự nhả ra để chờ một điều kiện. Khi được `notify`, nó cũng không chạy ngay mà phải quay lại giành monitor như mọi thread khác.

**Hỏi: Vì sao `wait()` luôn phải đặt trong vòng `while`?**
Có ba lý do. Thứ nhất, đặc tả Java cho phép **spurious wakeup**, tức thread có thể tự thức dậy dù không ai gọi `notify`. Thứ hai, giữa lúc được đánh thức và lúc giành lại được monitor, một thread khác có thể đã vào trước và lấy mất phần tử. Thứ ba, khi producer và consumer chờ chung một wait set, `notifyAll` đánh thức cả những thread mà điều kiện của chúng chưa thỏa. Vì vậy sau khi thức dậy phải kiểm tra lại điều kiện: `while (queue.isEmpty()) wait();`. Còn trong code thật thì đừng tự viết, hãy dùng `BlockingQueue`.

**Hỏi: `sleep()` khác `wait()` thế nào?**
`Thread.sleep()` không cần giữ lock, và nếu đang giữ lock thì nó **không nhả**. Một `sleep(5000)` nằm trong vùng `synchronized` sẽ khiến mọi thread cần lock đó đứng chờ 5 giây. Ngược lại, `wait()` bắt buộc phải đang giữ monitor, nó **nhả** monitor trong lúc chờ, và khi thức dậy thì phải giành lại.

**Hỏi: `synchronized` có tốn kém không? Có nên tránh?**
Khi không có tranh chấp, nó chỉ tốn một CAS lên mark word. JIT còn có thể bỏ hẳn lock nếu chứng minh được object không bao giờ bị thread khác nhìn thấy (gọi là **lock elision**, dựa trên phân tích escape analysis), hoặc gộp nhiều lần lock liên tiếp trên cùng object thành một (**lock coarsening**). Chi phí thật chỉ xuất hiện khi tranh chấp cao: thread phải ngủ, được đánh thức, và CPU phải chuyển ngữ cảnh. Vì vậy câu trả lời đúng là: không cần tránh `synchronized`, mà hãy giữ vùng găng ngắn và giảm tranh chấp.

**Hỏi: Nếu một exception xảy ra trong khối `synchronized` thì sao?**
Lock vẫn được nhả, nhờ lệnh `monitorexit` thứ hai trong exception handler mà compiler sinh ra (đã thấy ở bytecode bước 2). Nhưng state có thể đang dở dang, ví dụ đã trừ tiền tài khoản A mà chưa cộng vào B, và thread lấy lock sau sẽ thấy trạng thái sai đó. Vì vậy trong vùng găng nên kiểm tra mọi điều kiện trước, và chỉ thay đổi state ở bước cuối.

### 1.6. Trả lời mẫu

**Bản 30 giây.** *"`count++` nhìn như một lệnh nhưng bytecode là ba bước: đọc, cộng, ghi. Hai thread chen vào giữa thì cả hai cùng đọc 5, cùng ghi 6, mất một lần tăng. `synchronized` lấy monitor gắn với object nên chỉ một thread vào vùng găng, và nó còn đảm bảo visibility: những gì thread trước thay đổi trước khi nhả lock thì thread lấy lock sau nhìn thấy. Vì thế getter cũng phải đồng bộ. Monitor cho phép vào lại; instance method khóa trên `this`, còn static method khóa trên object `Class`."*

**Bản 2 phút.** *"Race condition xuất hiện khi một thao tác tưởng là một bước nhưng thật ra gồm đọc, sửa, ghi. Với `count++`, javap cho thấy ba lệnh đọc, cộng, ghi (`getfield`, `iadd`, `putfield` — nói thêm được thì là điểm cộng), và nếu hai thread xen vào giữa thì lần ghi sau đè lên lần ghi trước. `synchronized` được dịch thành `monitorenter` và `monitorexit`; compiler còn sinh thêm một `monitorexit` trong exception handler nên lock luôn được nhả kể cả khi có lỗi.*

*Bên trong HotSpot, trạng thái lock nằm ở mark word trong header của object. Nếu không ai tranh thì lấy lock chỉ tốn một CAS. Khi có tranh chấp hoặc có thread gọi `wait()`, JVM inflate thành một monitor đầy đủ (trong HotSpot gọi là `ObjectMonitor` — nói thêm được thì là điểm cộng) gồm owner, entry set chứa các thread `BLOCKED` đang chờ vào, và wait set chứa các thread đã `wait()`. Lock vào lại được vì monitor đếm số lần owner vào.*

*Ngoài loại trừ, `synchronized` còn tạo quan hệ happens-before giữa lần nhả lock và lần lấy lock sau, nên getter cũng phải khóa. Trong thực tế tôi khóa trên một `private final Object`, giữ vùng găng ngắn, không làm I/O bên trong, và luôn nhớ rằng lock của JVM vô dụng khi service chạy nhiều instance; lúc đó phải khóa ở DB hoặc dùng optimistic locking."*

▶ Chạy thử: [`race/RaceConditionDemo.java`](../03-concurrency/examples/src/main/java/com/tutorial/concurrency/race/RaceConditionDemo.java) — 8 thread cùng `count++` mất hàng loạt cập nhật, rồi 4 cách sửa (`synchronized`, `ReentrantLock`, `AtomicLong`, `LongAdder`) đều cho kết quả đúng. Và [`waitnotify/BoundedBufferDemo.java`](../03-concurrency/examples/src/main/java/com/tutorial/concurrency/waitnotify/BoundedBufferDemo.java) — producer–consumer bằng `wait/notifyAll`; thử đổi `while` thành `if` để thấy buffer vượt capacity.

📖 Bản full: [Phần 5 của file 3.1](../03-concurrency/01-thread-co-ban-va-dong-bo.md#phần-5-synchronized--monitor-reentrant-object-lock-vs-class-lock) và [Phần 6 của file 3.1](../03-concurrency/01-thread-co-ban-va-dong-bo.md#phần-6-wait--notify--notifyall)

---

## 2. Java Memory Model: visibility, reordering, happens-before, volatile

**Interviewer muốn kiểm tra gì.** Câu mở thường là *"`volatile` dùng để làm gì?"*, *"happens-before là gì?"*, hoặc *"vì sao double-checked locking cần `volatile`?"*. Ba tầng câu trả lời:

- Tầng "dùng được": biết dùng `volatile` cho cờ dừng.
- Tầng "hiểu cơ chế": giải thích được vì sao một thread **có thể không bao giờ thấy** giá trị mà thread khác đã ghi, kể được các quy tắc happens-before và biết ghép chúng lại bằng tính bắc cầu.
- Tầng "từng debug": biết có những bug chỉ xuất hiện sau khi JIT đã biên dịch code, hoặc chỉ xuất hiện trên máy ARM.

### 2.1. Bài toán cụ thể

Một worker xử lý lệnh trong một vòng lặp và chờ cờ `stop` để tắt gọn khi deploy:

```java
public class OrderWorker {
    private static boolean stop = false;           // KHÔNG volatile

    public static void main(String[] args) throws InterruptedException {
        Thread worker = new Thread(() -> {
            long processed = 0;
            while (!stop) { processed++; }          // giả lập xử lý lệnh
            System.out.println("Dừng sau " + processed);
        });
        worker.start();
        Thread.sleep(1000);
        stop = true;                                // main đã ghi
        System.out.println("Đã yêu cầu dừng");
    }
}
```

Trên HotSpot, chương trình này thường in "Đã yêu cầu dừng" rồi **treo mãi**. Main đã ghi `true`, worker đọc `stop` hàng tỷ lần sau đó, nhưng không lần nào thấy `true`. Trong production, hệ quả là pod không tắt được: Kubernetes chờ hết thời gian cho phép rồi `SIGKILL`, và các lệnh đang xử lý dở bị cắt ngang.

### 2.2. Bên trong hoạt động thế nào — đi từng bước

Phần này trả lời hai câu: vì sao worker không thấy giá trị mới, và Java cho bạn công cụ gì để buộc nó phải thấy.

**Cần nhớ:** 3 vấn đề của đa luồng (atomicity, visibility, ordering), happens-before (và tính bắc cầu), `volatile` = visibility + ordering nhưng không nguyên tử, data race, safe publication, double-checked locking cần `volatile`.

**Trước hết: lập trình đa luồng có 3 vấn đề, và Phần 1 mới giải quyết một.** Câu "`volatile` dùng làm gì" chỉ trả lời được khi bạn tách bạch ba vấn đề này, vì mỗi công cụ của Java giải quyết một tập con khác nhau:

1. **Atomicity** (tính nguyên tử): một thao tác nhiều bước có bị thread khác chen vào giữa không. Đây là vấn đề của `count++` ở Phần 1: đọc, cộng, ghi bị xen kẽ nên mất cập nhật.
2. **Visibility** (tính nhìn thấy): giá trị mà thread A đã ghi thì thread B có **thấy** được không, và thấy khi nào. Đây là vấn đề của ví dụ `stop` ở 2.1: main đã ghi `true` nhưng worker không bao giờ thấy.
3. **Ordering** (thứ tự): thread B có thấy các lệnh ghi của A theo **đúng thứ tự** A viết không. Đây là vấn đề của double-checked locking ở bước 5: B thấy reference đã được gán trước khi thấy các field đã được khởi tạo.

```java
count++;              // atomicity: 3 bước có thể bị chen ngang
while (!stop) { }     // visibility: có thể không bao giờ thấy stop = true
instance = new X();   // ordering: reference có thể "lộ" ra trước khi constructor xong
```

Ứng với ba vấn đề là ba mức công cụ. `synchronized` và lock giải cả ba. `volatile` chỉ giải visibility và ordering, **không** giải atomicity. Các lớp `Atomic*` (Phần 3) giải cả ba nhưng chỉ cho một biến. Phần còn lại của mục này đi sâu vào visibility và ordering, vì đó là hai vấn đề khó thấy nhất.

**Bước 1: vì sao worker không thấy — JIT đã "kéo" lệnh đọc ra ngoài vòng lặp.** Sau vài nghìn vòng, vòng lặp trở thành "hot" (chạy nhiều) và trình biên dịch JIT C2 dịch nó ra mã máy tối ưu. JIT nhìn thân vòng lặp và thấy: trong vòng không có lệnh nào ghi `stop`, không gọi method nào, không có đồng bộ nào. Nếu chỉ xét **một** thread thì `stop` không thể đổi trong lúc vòng lặp chạy. Vậy JIT được phép đọc `stop` đúng một lần ở ngoài vòng. Kỹ thuật này gọi là **hoisting** (kéo lên):

```java
// Code bạn viết           // Code JIT được phép sinh ra (hoisting)
while (!stop) {            if (!stop) {
    processed++;               while (true) { processed++; }
}                          }
```

Nhìn cột bên phải: một khi đã vào vòng `while (true)`, worker không bao giờ đọc `stop` nữa, nên main có ghi gì cũng vô ích. Phép biến đổi này đúng với chương trình đơn luồng. Và đặc tả Java cho phép nó, vì giữa lần ghi của main và lần đọc của worker **không có quan hệ happens-before** nào (bước 3 sẽ định nghĩa).

**Bước 2: có ba nguồn khiến thread "nhìn không thấy" hoặc "thấy sai thứ tự".** JIT chỉ là một trong số đó:

1. **Compiler/JIT**: giữ biến trong register của CPU thay vì đọc lại bộ nhớ, kéo lệnh đọc ra khỏi vòng lặp, đổi thứ tự lệnh. Tất cả đều hợp lệ miễn là kết quả nhìn từ bên trong **một** thread không đổi. Nguyên tắc này gọi là **as-if-serial** ("như thể chạy tuần tự").
2. **Store buffer**: khi một core ghi dữ liệu, giá trị không xuống cache ngay mà vào một hàng đợi ghi riêng của core đó. Core khác chưa nhìn thấy giá trị nằm trong hàng đợi này.
3. **CPU reordering**: bản thân CPU cũng chạy lệnh không đúng thứ tự. x86 dùng mô hình bộ nhớ khá chặt tên **TSO**, chỉ cho phép một lệnh đọc "vượt" lên trước lệnh ghi đứng trước nó. ARM và POWER lỏng hơn nhiều. Vì thế code có data race "chạy đúng trên laptop Intel" vẫn có thể sai trên AWS Graviton hay Apple Silicon.

Để thấy reorder có thật ngay cả trên x86, xét ví dụ kinh điển gọi là **store buffering**. Hai biến `a`, `b` ban đầu bằng 0, không volatile:

```java
int a = 0, b = 0;          // không volatile
// Thread 1:  a = 1;  r1 = b;
// Thread 2:  b = 1;  r2 = a;
```

Theo trực giác, ít nhất một trong hai thread phải ghi xong trước khi thread kia đọc, nên không thể có `r1 = 0` **và** `r2 = 0`. Nhưng hãy đi qua từng bước với store buffer:

| Bước | Core 1 (Thread 1) | Core 2 (Thread 2) | Giải thích |
|---|---|---|---|
| 1 | `a = 1` vào store buffer 1 | `b = 1` vào store buffer 2 | Hai lệnh ghi chưa xuống cache, core kia chưa thấy. |
| 2 | `r1 = b` đọc từ cache: 0 | `r2 = a` đọc từ cache: 0 | Lệnh đọc không chờ store buffer của core khác. |
| 3 | buffer đẩy `a = 1` xuống | buffer đẩy `b = 1` xuống | Quá muộn. |
| Kết quả | `r1 = 0` | `r2 = 0` | Không có thứ tự xen kẽ tuần tự nào cho ra kết quả này, nhưng nó xảy ra thật (kiểm chứng được bằng công cụ jcstress). |

Mấu chốt nằm ở bước 2: mỗi core đọc trước khi lệnh ghi của chính nó kịp ra khỏi hàng đợi, nên nhìn từ bên ngoài, lệnh đọc như đã "vượt" lên trước lệnh ghi.

**Bước 3: JMM là bản hợp đồng, và happens-before là ngôn ngữ của hợp đồng đó.** Với ngần ấy nguồn gây rối, lập trình viên không thể tự suy luận về register, store buffer, kiến trúc CPU. Java giải quyết bằng **Java Memory Model** (JMM, chương 17 của đặc tả ngôn ngữ, được viết lại bởi JSR-133 cho Java 5). JMM không nói gì về cache hay register. Nó chỉ trả lời một câu: *một lần đọc biến được phép thấy những lần ghi nào?*

Câu trả lời dựa trên quan hệ **happens-before** (viết tắt hb). Nếu X hb Y thì Y chắc chắn thấy kết quả của X và của mọi thứ xảy ra trước X. Lưu ý: hb **không** phải là thứ tự thời gian. Nếu không có hb, một lần ghi xảy ra trước cả giây vẫn có thể không được thấy, đúng như ví dụ `stop`.

**Có 8 quy tắc tạo ra hb mà bạn cần thuộc.** Bảy quy tắc đầu đến từ chương 17 của đặc tả ngôn ngữ (JLS 17.4.4–17.4.5; đặc tả còn vài quy tắc hiếm khi được hỏi, như việc gán giá trị mặc định cho field hb mọi thao tác khác), quy tắc cuối do Javadoc của gói `java.util.concurrent` cam kết thêm. Khi interviewer hỏi "kể các quy tắc happens-before", hãy kể theo đúng thứ tự trong bảng:

| Quy tắc | Nội dung |
|---|---|
| Program order | Trong một thread, lệnh trước hb lệnh sau. |
| Monitor lock | Unlock monitor M hb mọi lần lock M sau đó. |
| Volatile | Ghi biến volatile V hb mọi lần đọc V sau đó (đọc thấy giá trị đã ghi). |
| Thread start | `t.start()` hb mọi hành động trong `t`. |
| Thread termination | Mọi hành động trong `t` hb lúc `t.join()` trả về. |
| Interrupt | `t.interrupt()` hb lúc `t` phát hiện bị interrupt. |
| Transitivity | A hb B và B hb C thì A hb C. |
| `java.util.concurrent` | `put` vào concurrent collection hb lúc lấy ra; `submit` hb lúc task chạy; task xong hb `Future.get()` trả về; `countDown()` hb `await()` trả về. |

Với bảng này, JMM định nghĩa **data race**: hai truy cập vào cùng một biến từ hai thread, ít nhất một là ghi, và không được nối với nhau bằng hb. Đảm bảo quan trọng nhất mà JMM đưa ra gọi là **DRF-SC** (data-race-free thì sequentially consistent): nếu chương trình không có data race, nó chạy như thể **sequentially consistent**, tức mọi thao tác của mọi thread xếp được thành một hàng duy nhất, và trong hàng đó thao tác của mỗi thread giữ đúng thứ tự code. Nói cách khác, bạn chỉ cần dùng các quy tắc hb để loại bỏ data race; bạn không phải suy luận về store buffer hay ARM.

**Bước 4: một lần ghi `volatile` "chở theo" mọi lần ghi thường trước nó.** Nhờ tính bắc cầu, chỉ cần một biến volatile là đủ để publish (công bố cho thread khác) cả một cấu hình gồm nhiều field thường. Ví dụ:

```java
class Config {
    private int port;                    // field thường
    private String host;                 // field thường
    private volatile boolean ready;

    void init() {                        // Thread A
        port = 8080;                     // (1)
        host = "db.internal";            // (2)
        ready = true;                    // (3) ghi volatile = release
    }
    void use() {                         // Thread B
        if (ready) {                     // (4) đọc volatile = acquire
            connect(host, port);         // (5)
        }
    }
}
```

Ta nối các mắt xích hb bằng đúng các quy tắc ở bảng trên:

| Bước | Quan hệ | Theo quy tắc |
|---|---|---|
| a | (1), (2) hb (3) | Program order trong A |
| b | (3) hb (4) | Volatile: B đọc thấy `true` mà A đã ghi |
| c | (4) hb (5) | Program order trong B |
| d | (1), (2) hb (5) | Transitivity |

Kết luận: khi B thấy `ready == true`, nó **chắc chắn** thấy `host = "db.internal"` và `port = 8080`, dù hai field này không volatile. Nếu bỏ `volatile` ở `ready`, chuỗi đứt ở mắt xích b, và B có thể thấy `ready == true` nhưng `port == 0`. Đây chính là cơ chế mà `FutureTask`, `ConcurrentHashMap`, `AtomicXxx` dùng để publish dữ liệu an toàn. Hai chữ "release" và "acquire" trong comment chỉ đúng vai trò này: lần ghi volatile "thả" mọi thứ trước nó ra cho thread khác thấy, lần đọc volatile "nhận" tất cả những thứ đó.

Ở mức phần cứng, trên x86 JIT dịch một lần ghi volatile thành lệnh ghi thường kèm một **rào chắn bộ nhớ** (memory barrier) loại `StoreLoad`. Rào chắn này buộc store buffer phải đẩy hết xuống trước khi lệnh đọc tiếp theo được chạy, đúng thứ đã gây ra kết quả `0, 0` ở bước 2. Còn đọc volatile trên x86 thì gần như miễn phí. Vì vậy nếu đánh dấu `a`, `b` trong ví dụ store buffering là volatile, kết quả `r1 = r2 = 0` sẽ không còn xảy ra.

> 📎 **Để tra mã nguồn (không cần thuộc):** rào `StoreLoad` trên x86 thường là một lệnh có tiền tố `lock`, ví dụ `lock addl $0x0,(%rsp)`.

**Bước 5: double-checked locking và vì sao cần `volatile`.** Double-checked locking (DCL) là cách tạo singleton lười: kiểm tra một lần không khóa cho nhanh, chỉ khi thấy `null` mới khóa và kiểm tra lại. Đây là câu hỏi kinh điển để kiểm tra bạn có hiểu JMM thật không:

```java
public class ConnectionPool {
    private static volatile ConnectionPool instance;     // thiếu volatile là sai
    private final int maxSize;
    private ConnectionPool() { this.maxSize = loadFromConfig(); }

    public static ConnectionPool getInstance() {
        ConnectionPool local = instance;                 // check 1: KHÔNG khóa
        if (local == null) {
            synchronized (ConnectionPool.class) {
                local = instance;                        // check 2: trong khóa
                if (local == null) {
                    instance = local = new ConnectionPool();
                }
            }
        }
        return local;
    }
}
```

Vấn đề nằm ở dòng `instance = new ConnectionPool()`. Nó trông như một lệnh nhưng gồm ba bước: (1) cấp phát vùng nhớ, lúc này các field mang giá trị mặc định (`maxSize = 0`); (2) chạy constructor (`maxSize = 50`); (3) gán reference vào `instance`. Nếu thiếu `volatile`, không có quy tắc nào cấm JIT hoặc CPU đưa bước (3) lên trước bước (2), vì trong phạm vi thread A, không ai nhận ra sự khác biệt. Timeline khi điều đó xảy ra:

| Thời điểm | Thread A (đang khởi tạo, giữ lock) | Thread B (check 1, không khóa) | Giải thích |
|---|---|---|---|
| t1 | Cấp phát object, `maxSize = 0` | | |
| t2 | Gán `instance` = object (đã bị đưa lên trước) | | Reorder hợp lệ vì trong thread A không ai nhận ra. |
| t3 | | Đọc `instance != null`, return ngay | B không vào `synchronized` nên không có hb với A. |
| t4 | | Dùng `maxSize` → thấy **0** | B nhận object dở dang. |
| t5 | Constructor chạy xong, `maxSize = 50` | | Quá muộn. |

Khi thêm `volatile`, lần ghi `instance` ở bước (3) trở thành một lần release, nên mọi lệnh ghi trong constructor hb nó. Thread B đọc volatile thấy khác `null` thì cũng thấy luôn `maxSize = 50`, theo đúng chuỗi bắc cầu ở bước 4. Lưu ý rằng quy tắc này chỉ đúng từ Java 5 (JSR-133); trước đó DCL hỏng kể cả khi có `volatile`. Biến cục bộ `local` trong code có tác dụng nhỏ về hiệu năng: ở đường nhanh (instance đã có), biến volatile chỉ bị đọc một lần thay vì hai.

Có những cách tốt hơn DCL. Cách thứ nhất là **holder idiom**: đặt `static final INSTANCE` trong một class lồng; JVM chỉ khởi tạo class lồng khi có người dùng tới, đúng một lần, và thread-safe nhờ khóa khởi tạo class mà JVM tự lo. Cách thứ hai là **enum singleton**. Còn trong Spring thì singleton bean đã lo việc này cho bạn.

### 2.3. Vì sao thiết kế như vậy — trade-off

- **Vì sao JMM cho phép reorder và hoisting?** Vì đó là nguồn hiệu năng chính: giữ biến trong register thay vì đọc bộ nhớ, đổi thứ tự lệnh để CPU không phải ngồi chờ cache miss, dùng store buffer để core không phải chờ mỗi lần ghi. Nếu JMM bắt mọi truy cập đều sequentially consistent, mọi chương trình (kể cả code đơn luồng, vốn chiếm đa số) sẽ chậm đi nhiều lần. JMM chọn cách: mặc định chạy nhanh, lập trình viên **tự đánh dấu** chỗ cần đồng bộ, và đổi lại được đảm bảo DRF-SC.
- **Vì sao định nghĩa bằng happens-before chứ không bằng "flush cache"?** Vì Java chạy trên nhiều kiến trúc CPU khác nhau. Một hợp đồng trừu tượng cho phép JVM trên mỗi kiến trúc chèn đúng loại rào chắn tối thiểu cần thiết. Ví dụ x86 chỉ cần rào `StoreLoad` sau mỗi lần ghi volatile, còn ARM cần nhiều hơn.
- **`volatile` của Java mạnh hơn bạn nghĩ.** Các thao tác trên các biến volatile với nhau là sequentially consistent, mạnh hơn mức acquire/release thuần. Đó là lý do ghi volatile phải trả chi phí rào `StoreLoad`. Nếu cần mức yếu hơn và rẻ hơn, Java 9 có `VarHandle` với các chế độ `getAcquire`/`setRelease`/`getOpaque`, nhưng code ứng dụng hiếm khi cần.
- **`volatile` hay lock?** `volatile` rẻ và không chặn ai, nhưng chỉ đúng trong hai trường hợp: giá trị ghi không phụ thuộc giá trị cũ (cờ trạng thái, publish một object immutable), và không có bất biến nào ràng buộc nhiều biến với nhau. Ngoài hai trường hợp đó, hãy dùng atomic hoặc lock.

> ⚠️ Câu trả lời sai phổ biến: "`volatile` nghĩa là đọc/ghi thẳng xuống RAM, không qua cache". Thực tế cache của các core đã được giữ nhất quán bằng giao thức coherence (MESI). Vấn đề thật nằm ở register, store buffer và reorder. Hãy trả lời bằng ngôn ngữ happens-before.
>
> 💡 Liên hệ .NET: `volatile` của C# chỉ có ngữ nghĩa acquire/release, yếu hơn Java (không sequentially consistent giữa các biến volatile khác nhau), nên ví dụ store buffering ở trên vẫn có thể ra `0, 0` với `volatile` của C#.

### 2.4. Khi chạy thật (production): lỗi hay gặp, triệu chứng, cách phát hiện, cách sửa

**Sự cố 1: worker không dừng khi shutdown.** Triệu chứng: pod nằm ở trạng thái Terminating đến hết `terminationGracePeriodSeconds` rồi bị kill; log có dòng "Đã yêu cầu dừng" nhưng không có "Dừng sau...". Thread dump cho thấy worker `RUNNABLE` mãi ở cùng một dòng trong vòng lặp.

Đặc điểm nhận dạng của loại bug này là nó **biến mất khi bạn debug hoặc thêm `System.out.println` vào vòng lặp**. Lý do: `println` có lock bên trong và là một lời gọi method phức tạp, nên JIT không còn chứng minh được `stop` không đổi và thôi hoist. Bug chỉ "ẩn đi", chứ chưa được sửa. Cách sửa đúng là đánh dấu `volatile`, hoặc tốt hơn là dùng interrupt (`while (!Thread.currentThread().isInterrupted())`), vì interrupt còn đánh thức được thread đang chặn ở `sleep`/`take`.

**Sự cố 2: object "nửa vời" khi publish không an toàn.** Triệu chứng: thỉnh thoảng có `NullPointerException` ở một field rõ ràng đã được gán trong constructor, chỉ trên vài node, không tái hiện được. Nguyên nhân: object được gán vào một field không volatile, không final, rồi thread khác đọc field đó mà không qua đồng bộ nào, giống hệt timeline DCL ở bước 5.

Cách sửa là dùng một trong các cách **safe publication** (công bố an toàn):

- Gán vào field `volatile` hoặc `AtomicReference`.
- Gán trong khối `synchronized` mà bên đọc cũng dùng cùng lock.
- Đưa qua concurrent collection hoặc `BlockingQueue`.
- Khởi tạo trong static initializer.
- Làm mọi field của object là `final`. Đặc tả (JLS 17.5) đảm bảo field `final` được thấy đúng sau khi constructor xong, miễn là `this` không bị rò ra ngoài trong lúc constructor đang chạy.

**Sự cố 3: "chạy đúng trên dev, sai trên ARM".** Triệu chứng: sau khi chuyển cluster sang instance Graviton, một cờ trạng thái tự chế giữa hai thread thỉnh thoảng cho kết quả sai thứ tự. Nguyên nhân là một data race đã có từ trước, nhưng mô hình TSO khá chặt của x86 vô tình che đi. Cách phát hiện là review code tìm field chia sẻ không volatile và không có lock, rồi dùng jcstress để chứng minh. Cách sửa là loại bỏ data race; đừng dựa vào hành vi của một loại phần cứng cụ thể.

### 2.5. Chuỗi follow-up interviewer hay hỏi tiếp

**Hỏi: `volatile` đảm bảo gì và không đảm bảo gì?**
Nó đảm bảo ba điều. Một là visibility: lần đọc sau thấy lần ghi trước. Hai là ordering: ghi volatile là release, đọc volatile là acquire, và các thao tác volatile với nhau là sequentially consistent. Ba là đọc/ghi `long`/`double` nguyên tử; với biến `long`/`double` thường, JVM được phép ghi thành hai nửa 32 bit, nên có thể xảy ra **tearing**, tức đọc được nửa cao của giá trị mới ghép với nửa thấp của giá trị cũ.

Nó không đảm bảo tính nguyên tử của thao tác ghép như `count++` hay check-then-act, và không giữ được bất biến giữa hai biến (ví dụ `lower <= upper`).

**Hỏi: Khi nào `volatile` là đủ?**
Khi cả ba điều sau cùng đúng: giá trị ghi không phụ thuộc giá trị hiện tại (hoặc chỉ có một thread ghi), biến không tham gia bất biến với biến khác, và không cần khóa vì lý do nào khác. Có hai mẫu điển hình: cờ trạng thái (`volatile boolean shutdown`) và publish object immutable (`volatile Config current`, mỗi lần cập nhật thì gán một object mới).

**Hỏi: Happens-before có nghĩa là "chạy trước" không?**
Không. Nó là quan hệ về visibility và thứ tự, không phải về đồng hồ. X có thể chạy trước Y theo thời gian mà Y vẫn không thấy X nếu không có hb, như ví dụ `stop`. Ngược lại, JIT vẫn được phép đổi thứ tự hai lệnh có hb với nhau nếu không ai quan sát được sự khác biệt.

**Hỏi: Truyền một object thường (không volatile, không final) qua `BlockingQueue` từ producer sang consumer có an toàn không?**
An toàn, miễn là producer không sửa object sau khi `put`. Javadoc của gói `java.util.concurrent` đảm bảo mọi hành động trước khi `put` hb mọi hành động sau khi `take` lấy được object đó. Nhờ tính bắc cầu, mọi field producer đã ghi trước `put` đều được consumer thấy.

**Hỏi: Vì sao DCL cần `volatile`? Đã có `synchronized` ở bên trong chưa đủ sao?**
Chưa đủ, vì lần check đầu tiên đọc `instance` ở **ngoài** khóa. Thread B không lấy monitor nên không có hb với các lệnh ghi trong constructor của thread A, và có thể thấy reference đã được gán trong khi field bên trong còn giá trị mặc định (bảng ở bước 5). `volatile` tạo ra hb giữa lệnh ghi reference của A và lệnh đọc ở check 1 của B.

**Hỏi: Field `final` liên quan gì đến JMM?**
JLS 17.5 cho field `final` một đảm bảo riêng: thread nào thấy reference tới object sau khi constructor đã chạy xong thì thấy đúng giá trị của các field `final`, kể cả khi reference được publish qua data race. Điều kiện là `this` không bị rò ra ngoài trong lúc constructor chạy, ví dụ không đăng ký listener `eventBus.register(this)` hay start thread trong constructor. Đây là nền tảng thread-safe của các object immutable như `String`.

**Hỏi: Đánh dấu cả object là `volatile` thì các field bên trong có volatile không?**
Không. `volatile` chỉ áp dụng cho chính **reference**. `volatile List<Order> orders` chỉ đảm bảo việc gán một list mới được nhìn thấy; còn `orders.add(...)` từ nhiều thread vẫn là data race trên `ArrayList`. Muốn an toàn thì mỗi lần cập nhật phải gán một object immutable mới, hoặc dùng collection đồng thời.

### 2.6. Trả lời mẫu

**Bản 30 giây.** *"Lập trình đa luồng có ba vấn đề: atomicity, visibility và ordering. Hai vấn đề sau sinh ra vì JIT giữ biến trong register và sắp xếp lại lệnh, còn CPU thì có store buffer và cũng chạy lệnh không theo thứ tự. JMM định nghĩa khi nào một lần đọc chắc chắn thấy một lần ghi, thông qua quan hệ happens-before: thứ tự trong một thread, nhả lock trước lấy lock sau, ghi volatile trước đọc volatile sau, start và join, cộng với tính bắc cầu. `volatile` cho visibility và ordering nhưng không làm `count++` nguyên tử. DCL cần `volatile` để thread khác không thấy một object chưa khởi tạo xong."*

**Bản 2 phút.** *"Ví dụ kinh điển là vòng `while (!stop)` không bao giờ dừng. JIT thấy thân vòng không ghi `stop` nên chỉ đọc một lần rồi lặp vô hạn, và điều đó hợp lệ vì giữa lần ghi của main và lần đọc của worker không có happens-before.*

*JMM là một bản hợp đồng: nếu chương trình không có data race, tức mọi truy cập dữ liệu chung đều được nối bằng happens-before, thì nó chạy như tuần tự nhất quán trên mọi phần cứng. Nguồn tạo happens-before gồm thứ tự trong thread, monitor, volatile, start/join và các lớp trong `java.util.concurrent`, ghép với nhau bằng tính bắc cầu. Nhờ bắc cầu, một lần ghi volatile publish luôn mọi lần ghi thường trước nó.*

*Với DCL, lệnh `new` gồm cấp phát, chạy constructor và gán reference, và reference có thể được gán trước khi constructor xong. Thread ở lần check không khóa thấy khác null nhưng field vẫn là giá trị mặc định, nên field `instance` phải volatile, hoặc tốt hơn là dùng holder idiom. Trong thực tế tôi dùng volatile cho cờ trạng thái và để publish object immutable; còn chỗ nào có đọc-sửa-ghi thì dùng atomic hoặc lock."*

▶ Chạy thử: [`jmm/VisibilityDemo.java`](../03-concurrency/examples/src/main/java/com/tutorial/concurrency/jmm/VisibilityDemo.java) — vòng `while (!stop)` treo thật khi thiếu `volatile` (có timeout tự thoát); và [`jmm/DoubleCheckedLockingDemo.java`](../03-concurrency/examples/src/main/java/com/tutorial/concurrency/jmm/DoubleCheckedLockingDemo.java) — bản lazy ngây thơ tạo ra nhiều instance.

📖 Bản full: [Phần 1](../03-concurrency/02-java-memory-model-locks-atomic.md#phần-1-vì-sao-cần-java-memory-model), [Phần 2](../03-concurrency/02-java-memory-model-locks-atomic.md#phần-2-happens-before), [Phần 3](../03-concurrency/02-java-memory-model-locks-atomic.md#phần-3-volatile) và [Phần 4 của file 3.2](../03-concurrency/02-java-memory-model-locks-atomic.md#phần-4-double-checked-locking-singleton)

---

## 3. CAS, Atomic và LongAdder

**Interviewer muốn kiểm tra gì.** Câu mở thường là *"`AtomicInteger` hoạt động thế nào?"*, *"CAS là gì, ABA là gì?"*, *"`LongAdder` khác `AtomicLong` ra sao?"*. Ba tầng câu trả lời:

- Tầng "dùng được": biết dùng `incrementAndGet`.
- Tầng "hiểu cơ chế": vẽ được vòng lặp CAS, giải thích vì sao lambda truyền vào `updateAndGet` không được có side effect, vì sao khi nhiều thread tranh nhau thì atomic lại chậm.
- Tầng "production": biết chọn `LongAdder` cho metrics, và biết vì sao không dùng nó để sinh ID được.

### 3.1. Bài toán cụ thể

Gateway nhận lệnh cần hai bộ đếm. Bộ thứ nhất **sinh số thứ tự lệnh** `orderSeq`: tăng dần, không trùng, không mất số. Bộ thứ hai **đếm số request** cho metrics, bị 64 thread trên 64 core tăng liên tục.

Dùng `synchronized` cho cả hai thì kết quả đúng, nhưng mỗi lần tăng một số nguyên lại có thể phải cho thread ngủ rồi đánh thức, quá nặng cho một phép cộng. Ta cần một cơ chế nguyên tử mà **không cần khóa**. Ta cũng cần hiểu vì sao hai bộ đếm trên, dù trông giống nhau, lại nên dùng hai công cụ khác nhau.

### 3.2. Bên trong hoạt động thế nào — đi từng bước

Phần này đi từ một lệnh CPU (CAS), lên cách `AtomicInteger` dùng nó, rồi tới các giới hạn của nó (ABA, tranh chấp) và cách `LongAdder` vượt qua giới hạn tranh chấp.

**Cần nhớ:** CAS (compare-and-swap), vòng lặp thử lại (optimistic), 5 nhóm lớp atomic, ABA và `AtomicStampedReference`, `LongAdder` (chia nhỏ bộ đếm), false sharing.

**Bước 1: CAS là một lệnh CPU làm "so sánh rồi đổi" trong một bước.** **CAS** (Compare-And-Swap) nhận ba thứ: một địa chỉ, một giá trị kỳ vọng `expected` và một giá trị mới `newValue`. Nó nói: *"nếu ô nhớ tại địa chỉ này đang **bằng** `expected` thì ghi `newValue` vào và báo thành công; còn nếu không bằng thì không làm gì cả và báo thất bại"*. Toàn bộ việc so sánh và ghi diễn ra trong một bước mà không thread nào chen ngang được. Mỗi kiến trúc CPU có lệnh máy riêng cho việc này (x86 có một lệnh, ARM có lệnh riêng hoặc một cặp lệnh).

Điểm quan trọng: CAS **phát hiện được** việc ai đó đã đổi giá trị kể từ lúc bạn đọc. Đây đúng là thứ còn thiếu ở `count++`: ở thời điểm t6 trong bảng Phần 1, T2 ghi đè mù mà không biết `count` đã đổi.

**Bước 2: các lớp Atomic dùng CAS trong một vòng lặp thử lại.** `AtomicInteger.incrementAndGet()` làm đúng bốn việc, lặp lại cho tới khi thành công:

1. Đọc giá trị hiện tại vào `v`, bằng một lần đọc volatile để chắc chắn thấy giá trị mới nhất.
2. Thử CAS: "nếu ô nhớ vẫn đang là `v` thì ghi `v + 1`".
3. Nếu CAS thành công, nghĩa là từ lúc đọc tới lúc ghi không ai chen vào, thì thoát vòng.
4. Nếu CAS thất bại, nghĩa là có thread khác vừa đổi giá trị, thì vòng lại từ bước 1 với giá trị mới. Thread không ngủ, không chờ ai, chỉ thử lại.

Chạy lại kịch bản hai thread cùng tăng khi `value = 5`, lần này bằng CAS:

| Bước | Thread A | Thread B | `value` | Giải thích |
|---|---|---|---|---|
| 1 | đọc `v = 5` | | 5 | |
| 2 | | đọc `v = 5` | 5 | |
| 3 | | CAS(5 → 6) ✓ | 6 | B thắng. |
| 4 | CAS(5 → 6) ✗ | | 6 | Giá trị hiện tại là 6 ≠ 5, CAS thất bại, **không ghi gì**. |
| 5 | đọc lại `v = 6` | | 6 | A không ngủ, chỉ thử lại. |
| 6 | CAS(6 → 7) ✓ | | 7 | Không mất lần tăng nào. |

So với bảng ở Phần 1, khác biệt nằm ở bước 4: lần "ghi đè mù" đã bị CAS chặn lại, vì A phát hiện giá trị đã đổi và làm lại. Cách làm này gọi là **optimistic concurrency** (đồng thời lạc quan): cứ làm như thể không ai chen vào, đến lúc ghi mới kiểm tra, có ai chen thì làm lại. Nó giống hệt optimistic locking bằng cột `version` trong DB.

**Nếu muốn nhìn vòng lặp này trong mã nguồn:** `incrementAndGet` gọi xuống một lớp nội bộ của JDK cho phép thao tác trực tiếp lên bộ nhớ. Đây là phần để đối chiếu, không cần nhớ; chỉ cần nhận ra vòng `do ... while` chính là bốn việc ở trên:

```java
// AtomicInteger
public final int incrementAndGet() {
    return U.getAndAddInt(this, VALUE, 1) + 1;   // VALUE = vị trí (offset) của field value trong object
}

// Unsafe (lớp nội bộ của JDK)
public final int getAndAddInt(Object o, long offset, int delta) {
    int v;
    do {
        v = getIntVolatile(o, offset);                          // (1) đọc giá trị hiện tại (volatile)
    } while (!weakCompareAndSetInt(o, offset, v, v + delta));  // (2)-(4) CAS; thua thì vòng lại
    return v;                                                   // trả giá trị CŨ; incrementAndGet cộng thêm 1
}
```

> Trên HotSpot, method này là một **intrinsic**: JIT nhận ra nó và thay cả vòng lặp bằng một lệnh máy "cộng rồi trả giá trị cũ" nguyên tử, nên thực tế không còn vòng retry. Vòng lặp Java ở trên là phiên bản dự phòng và là mô hình để hiểu.

> 📎 **Để tra mã nguồn (không cần thuộc):** lớp nội bộ = `jdk.internal.misc.Unsafe`, method = `getAndAddInt` → `weakCompareAndSetInt`; lệnh CAS trên x86 = `lock cmpxchg`, trên ARMv8.1+ = `cas`, ARM cũ = cặp `ldxr/stxr`; lệnh mà intrinsic thay vào trên x86 = `lock xadd`.

**`AtomicInteger` chỉ là một thành viên; gói `java.util.concurrent.atomic` có 5 nhóm lớp.** Câu hỏi "Java có những lớp atomic nào?" rất hay gặp, và tất cả đều dựa trên cùng vòng CAS ở trên, chỉ khác ở **thứ được CAS**:

1. **Atomic cho một biến đơn**: `AtomicInteger`, `AtomicLong`, `AtomicBoolean`, `AtomicReference<V>`. Dùng cho bộ đếm, cờ, hoặc một reference tới object immutable.

   ```java
   AtomicLong seq = new AtomicLong();
   long id = seq.incrementAndGet();                 // 1, 2, 3...
   AtomicBoolean started = new AtomicBoolean(false);
   if (started.compareAndSet(false, true)) init();  // chỉ một thread được init
   ```

2. **Atomic cho từng phần tử mảng**: `AtomicIntegerArray`, `AtomicLongArray`, `AtomicReferenceArray`. Mỗi phần tử CAS độc lập; khác với `volatile int[]`, vốn chỉ làm cho **reference tới mảng** là volatile chứ không phải từng phần tử.

   ```java
   AtomicLongArray perShard = new AtomicLongArray(16);
   perShard.incrementAndGet(shardId);
   ```

3. **Field updater**: `AtomicIntegerFieldUpdater`, `AtomicLongFieldUpdater`, `AtomicReferenceFieldUpdater`. Cho phép CAS trực tiếp lên một field `volatile` có sẵn trong class của bạn, thay vì bọc nó trong một object `AtomicXxx` riêng. Dùng khi có hàng triệu object và muốn tiết kiệm bộ nhớ của một object bọc cho mỗi cái.

   ```java
   class Order { volatile int state; }
   static final AtomicIntegerFieldUpdater<Order> STATE =
           AtomicIntegerFieldUpdater.newUpdater(Order.class, "state");
   STATE.compareAndSet(order, NEW, PAID);
   ```

4. **Reference có kèm dấu**: `AtomicStampedReference` (kèm một số phiên bản `int`) và `AtomicMarkableReference` (kèm một cờ `boolean`). Dùng để chống ABA, bước 5 sẽ giải thích.
5. **Bộ cộng dồn chia nhỏ** (Java 8): `LongAdder`, `DoubleAdder`, `LongAccumulator`, `DoubleAccumulator`. Dùng cho counter bị rất nhiều thread ghi cùng lúc, bước 6 sẽ giải thích.

   ```java
   LongAdder requests = new LongAdder();
   requests.increment();                            // ghi: không trả về gì
   long total = requests.sum();                     // đọc: cộng tất cả các ô
   LongAccumulator maxLatency = new LongAccumulator(Long::max, 0);
   maxLatency.accumulate(latencyMs);                // giữ giá trị lớn nhất
   ```

Bốn nhóm đầu đều có `compareAndSet` và trả về giá trị mới hoặc cũ ngay sau khi cập nhật. Nhóm thứ năm thì không, và đó chính là cái giá của nó (xem 3.3).

> 💡 **Liên hệ .NET:** nhóm 1 tương đương `Interlocked.Increment` / `Interlocked.CompareExchange`; .NET không có sẵn lớp tương đương `LongAdder`.

**Bước 3: `updateAndGet` gọi hàm của bạn bao nhiêu lần?** `updateAndGet` cho phép bạn truyền vào một hàm tính giá trị mới từ giá trị cũ. Nó cũng là một vòng CAS, và hàm của bạn nằm **bên trong** vòng:

- Lần đầu, nó đọc giá trị hiện tại rồi gọi hàm của bạn để tính giá trị mới.
- Thử CAS từ giá trị cũ sang giá trị mới. Thành công thì trả về luôn.
- Thất bại thì đọc lại giá trị hiện tại. Nếu giá trị **không đổi** (CAS "yếu" có thể thất bại giả, xem 3.5) thì kết quả đã tính vẫn dùng được, thử CAS lại mà không gọi hàm. Còn nếu giá trị đã đổi thì vòng sau **gọi lại hàm của bạn** với giá trị mới.

Hệ quả: dưới tải cao, hàm của bạn có thể bị gọi hai, ba lần cho một lần cập nhật thành công. Nếu trong hàm có `log.info(...)`, `kafka.send(...)` hay `otherCounter.increment()`, chúng sẽ chạy hai, ba lần. Vì vậy hàm phải là **hàm thuần** (pure function): chỉ tính toán từ đầu vào, không tác động gì ra bên ngoài.

**Nếu muốn nhìn trong mã nguồn** (mã nguồn thật của `AtomicInteger.updateAndGet`, để đối chiếu):

```java
public final int updateAndGet(IntUnaryOperator updateFunction) {
    int prev = get(), next = 0;
    for (boolean haveNext = false;;) {
        if (!haveNext)
            next = updateFunction.applyAsInt(prev);      // hàm của BẠN được gọi ở đây
        if (weakCompareAndSetVolatile(prev, next))
            return next;
        haveNext = (prev == (prev = get()));             // giá trị đổi → phải gọi lại hàm
    }
}
```

**Bước 4: muốn cập nhật nhiều biến cùng lúc thì sao?** CAS chỉ nguyên tử trên **một** ô nhớ. Giả sử bạn có biên độ giá gồm `lower` và `upper`, và luôn phải giữ `lower <= upper`. Nếu đặt hai biến atomic riêng thì giữa hai lần CAS, thread khác có thể thấy trạng thái vi phạm. Mẹo là gói cả hai vào một object immutable rồi CAS cái **reference** tới object đó:

```java
record PriceBand(long lower, long upper) { }
private final AtomicReference<PriceBand> band = new AtomicReference<>(new PriceBand(0, 100));

void setLower(long lower) {
    band.updateAndGet(b -> {
        if (lower > b.upper()) throw new IllegalArgumentException("lower > upper");
        return new PriceBand(lower, b.upper());     // object mới, CAS reference
    });
}
```

Mỗi lần cập nhật tạo ra một `PriceBand` mới và CAS reference từ object cũ sang object mới. Vì object không bao giờ bị sửa tại chỗ, thread nào đọc cũng thấy một cặp `lower`/`upper` nhất quán.

**Bước 5: ABA — khi CAS bị "lừa".** CAS chỉ so sánh **giá trị**, không biết giá trị đó đã trải qua những gì. Kịch bản: thread 1 đọc giá trị A rồi bị tạm dừng; trong lúc đó thread 2 đổi A thành B rồi lại đổi về A; thread 1 tỉnh dậy, CAS(A → C) **thành công** vì giá trị vẫn là A, dù trạng thái thực ra đã thay đổi ở giữa. Hiện tượng này gọi là **ABA**.

Với một bộ đếm thì ABA vô hại: 5 vẫn là 5. Nó chỉ gây hại cho cấu trúc dữ liệu lock-free mà node có thể bị **tái sử dụng**. Ví dụ một stack lock-free, trong đó `pop` được làm bằng CAS(top, node hiện tại → node kế tiếp):

| Bước | Hành động | Stack | Giải thích |
|---|---|---|---|
| 0 | Ban đầu | `top → A → B → C` | |
| 1 | T1 đọc `top = A`, `next = B`, chuẩn bị CAS(top, A → B), bị tạm dừng | như trên | |
| 2 | T2 pop A, pop B | `top → C` | |
| 3 | T2 push lại node A (tái sử dụng) | `top → A → C` | |
| 4 | T1 CAS(top, A → B) ✓ | `top → B → ?` | Thành công vì top vẫn là A, nhưng B đã bị pop và có thể đang được dùng ở nơi khác: stack hỏng. |

Vấn đề là T1 đã đọc `next = B` từ trước, mà B lúc này không còn thuộc stack.

Cách sửa là **`AtomicStampedReference`**: kèm theo reference một con số phiên bản (stamp) tăng lên sau mỗi lần sửa, và CAS phải khớp **cả** reference **lẫn** stamp. Chuỗi A → B → A làm stamp đi từ 0 lên 2, nên CAS của T1 (vẫn cầm stamp 0) thất bại. Trong Java, ABA ít gặp hơn C/C++ nhờ GC: một node chưa bị thu hồi chừng nào còn reference trỏ tới nó, nên không có chuyện địa chỉ cũ bị cấp lại cho node khác. Nhưng ABA vẫn xảy ra khi bạn tự pool object, hoặc khi giá trị là con số quay vòng.

**Bước 6: khi quá nhiều thread cùng CAS một ô — và cách `LongAdder` giải quyết.** Quay lại bộ đếm request với 64 thread. Khi 64 thread cùng CAS vào **một** ô nhớ, mỗi lượt chỉ một thread thắng, 63 thread còn lại thất bại và thử lại. Tệ hơn, để thực hiện CAS, core phải giành quyền sở hữu độc quyền **cache line** chứa ô nhớ đó (cache line là khối 64 byte mà CPU dùng làm đơn vị để chép dữ liệu giữa RAM và cache, và để đồng bộ giữa các core). Vậy là cache line bị chuyền qua lại giữa 64 core liên tục. Kết quả: CPU cao mà throughput thấp.

`LongAdder` (Java 8) giải quyết bằng cách **chia nhỏ bộ đếm** (kỹ thuật gọi là **striping**): thay vì một ô cho mọi thread, nó có một ô gốc và một mảng các ô phụ (cell). Mỗi thread cộng vào một ô khác nhau, khi cần đọc thì cộng tất cả lại. Hãy đi theo đúng thứ tự mà một bộ đếm trải qua trong đời:

1. **Lúc chưa ai tranh chấp**, mảng cell chưa tồn tại. Thread thử CAS thẳng vào ô gốc. Thành công thì xong, nhanh y như `AtomicLong`.
2. **Lần đầu CAS vào ô gốc thất bại**, đó là dấu hiệu có tranh chấp. Thread chuyển sang đường chậm, tạo mảng cell (ban đầu 2 phần tử).
3. **Từ đó trở đi**, mảng cell đã có nên mọi thread bỏ qua ô gốc. Mỗi thread có một con số riêng gọi là **probe** (giống một mã băm gắn với thread), dùng nó để chọn cell, rồi CAS vào cell ấy. Hai thread rơi vào hai cell khác nhau thì không đụng nhau.
4. **Nếu cell của mình vẫn bị tranh chấp** (CAS vào cell thất bại), thread đổi probe để chuyển sang cell khác. Nếu vẫn va chạm, mảng cell được gấp đôi, nhưng chỉ mở rộng khi số cell còn nhỏ hơn số CPU, vì nhiều cell hơn số CPU cũng không giúp gì thêm.
5. **Khi đọc**, `sum()` lấy ô gốc cộng với giá trị của từng cell, không khóa gì cả.

Tóm tắt thành bảng:

| Giai đoạn | Điều gì xảy ra |
|---|---|
| Không tranh chấp | Chưa có cell, mọi thread CAS vào ô gốc, nhanh như `AtomicLong`. |
| CAS vào ô gốc thất bại lần đầu | Dấu hiệu tranh chấp: tạo mảng cell (ban đầu 2 phần tử). |
| Sau đó | Mỗi thread cộng vào cell chọn theo probe của nó. Hai thread khác cell không đụng nhau. |
| Cell vẫn tranh chấp | Thread đổi probe (chọn cell khác); nếu vẫn va chạm, mảng cell gấp đôi, nhưng chỉ mở rộng khi số cell còn nhỏ hơn số CPU. |
| Đọc | `sum()` = ô gốc + tổng các cell, không khóa. |

Còn một chi tiết nữa: mỗi cell được đánh dấu để JVM chèn khoảng đệm (padding) xung quanh, cho mỗi cell nằm trên một cache line riêng. Nếu không, hai cell nằm sát nhau sẽ chung một cache line, và hai core cập nhật hai cell khác nhau vẫn phải tranh nhau cache line đó. Hiện tượng này gọi là **false sharing** (chia sẻ giả: hai biến độc lập về logic nhưng chung cache line nên vẫn tranh chấp về phần cứng). Không có padding thì striping mất tác dụng.

**Nếu muốn nhìn các giai đoạn này trong mã nguồn** (mã nguồn thật của `LongAdder.add` và `sum`, để đối chiếu, không cần nhớ):

```java
public void add(long x) {
    Cell[] cs; long b, v; int m; Cell c;
    if ((cs = cells) != null || !casBase(b = base, b + x)) {   // (1) chưa tranh chấp: CAS vào ô gốc
        int index = getProbe();                                  // (3) "probe hash" riêng của thread
        boolean uncontended = true;
        if (cs == null || (m = cs.length - 1) < 0 ||
            (c = cs[index & m]) == null ||
            !(uncontended = c.cas(v = c.value, v + x)))          // (3) CAS vào cell của mình
            longAccumulate(x, null, uncontended, index);         // (2)(4) đường chậm: tạo/mở rộng cell, đổi probe
    }
}

public long sum() {
    Cell[] cs = cells;
    long sum = base;
    if (cs != null) {
        for (Cell c : cs)
            if (c != null)
                sum += c.value;          // (5) cộng dồn từng cell, KHÔNG khóa
    }
    return sum;
}
```

> 📎 **Để tra mã nguồn (không cần thuộc):** ô gốc = field `base` (CAS qua `casBase`), mảng cell = `cells` (kiểu `Cell[]`), đường chậm = `longAccumulate`, probe = `getProbe()`; padding chống false sharing = annotation `@Contended` trên class `Cell`.

### 3.3. Vì sao thiết kế như vậy — trade-off

- **Lock-free hay lock?** CAS không làm thread ngủ, không gây context switch, không thể deadlock. Một thread bị dừng giữa chừng (do GC, do hệ điều hành tạm ngưng) cũng không chặn được ai, vì nó không giữ khóa nào. Cái giá là khi tranh chấp cao, các lần retry đốt CPU; CAS chỉ nguyên tử trên một biến; và logic lock-free phức tạp (queue, stack) rất khó viết đúng. Khi vùng găng lớn hoặc liên quan nhiều biến thì lock vẫn là lựa chọn hợp lý.
- **`LongAdder` đánh đổi độ chính xác tức thời lấy throughput.** `sum()` không phải một ảnh chụp nguyên tử: trong lúc nó đang cộng từng cell, các thread khác vẫn cộng vào những cell nó đã đọc qua, nên kết quả có thể không ứng với bất kỳ thời điểm nào. `increment()` trả về `void`, không có `incrementAndGet` hay `compareAndSet`. Nó cũng tốn bộ nhớ hơn vì mảng cell có padding. Tóm lại:

| | `AtomicLong` | `LongAdder` |
|---|---|---|
| Tranh chấp cao | Chậm: CAS thất bại và retry, cache line bị chuyền qua lại | Nhanh hơn nhiều nhờ chia cell |
| Đọc giá trị | `get()` chính xác, nguyên tử | `sum()` chỉ gần đúng khi đang có cập nhật |
| Trả về giá trị mới sau khi tăng | Có (`incrementAndGet`) | Không (`increment()` trả `void`) |
| Dùng cho | Sinh ID, sequence, giá trị cần chính xác ngay | Counter metrics: ghi nhiều, đọc ít |

Áp vào bài toán 3.1: `orderSeq` dùng `AtomicLong.incrementAndGet()` vì mỗi lệnh cần một giá trị mới duy nhất ngay lúc tăng; bộ đếm request dùng `LongAdder` vì chỉ cần ghi nhanh và thỉnh thoảng đọc tổng. `ConcurrentHashMap` dùng đúng ý tưởng này để đếm `size()` (Phần 8), và Micrometer cũng dùng adder cho counter.

- **Vì sao Java không chặn ABA mặc định?** Vì stamp tốn thêm bộ nhớ và chi phí cho mọi thao tác, trong khi đa số use case (bộ đếm, cờ, publish reference tới một object mới) không bị ABA ảnh hưởng. Ai cần thì chủ động chọn `AtomicStampedReference`.

### 3.4. Khi chạy thật (production): lỗi hay gặp, triệu chứng, cách phát hiện, cách sửa

**Sự cố 1: counter metrics ngốn CPU.** Triệu chứng: sau khi thêm một `AtomicLong` đếm mọi request vào filter, trên máy nhiều core CPU tăng mà throughput lại giảm. Profiler (async-profiler, JFR) cho thấy nhiều thời gian nằm trong `incrementAndGet` (và method CAS nội bộ mà nó gọi), đúng là cảnh 64 thread tranh một cache line ở bước 6. Cách sửa: đổi sang `LongAdder` hoặc dùng counter của Micrometer.

**Sự cố 2: side effect trong `updateAndGet`.** Triệu chứng: số message gửi đi nhiều hơn số lần cập nhật, và chỉ xảy ra khi tải cao. Nguyên nhân: lambda gửi message nằm bên trong `updateAndGet`/`accumulateAndGet`, nên bị gọi lại mỗi khi CAS thua (bước 3). Cách sửa: chỉ dùng hàm thuần để tính giá trị mới, rồi thực hiện side effect **sau** khi CAS đã thành công, dựa trên giá trị trả về.

**Sự cố 3: dùng `LongAdder.sum()` như một giá trị chính xác.** Triệu chứng: logic "đủ 1000 lệnh thì đóng phiên" thỉnh thoảng vẫn nhận lệnh thứ 1001. Nguyên nhân: gọi `sum()` rồi so sánh là một check-then-act, lại trên một giá trị không phải ảnh chụp chính xác. Cách sửa: dùng `AtomicLong.incrementAndGet()` và quyết định dựa trên giá trị nó trả về, vì giá trị đó là duy nhất cho mỗi lần tăng.

### 3.5. Chuỗi follow-up interviewer hay hỏi tiếp

**Hỏi: CAS có phải là "không có lock" thật không?**
Ở mức ngôn ngữ thì đúng: không thread nào giữ khóa và không ai bị chặn chờ ai. Ở mức phần cứng thì lệnh có tiền tố `lock` trên x86 vẫn giữ độc quyền cache line trong lúc thực hiện để thao tác được nguyên tử. Vì vậy CAS rẻ hơn lock rất nhiều khi ít tranh chấp, nhưng không miễn phí khi tranh chấp cao.

**Hỏi: `compareAndSet` và `weakCompareAndSet` khác nhau thế nào?**
`weakCompareAndSet*` được phép thất bại "giả" (spurious failure), tức báo thất bại dù giá trị thật sự bằng `expected`. Lý do là trên ARM nó ánh xạ thẳng sang một cặp lệnh "đọc có đánh dấu / ghi có điều kiện", mà cặp này có thể thất bại khi bị ngắt giữa chừng. Bản weak phù hợp khi đã nằm sẵn trong vòng retry, như vòng lặp của `incrementAndGet` ở trên, vì thất bại giả chỉ tốn thêm một vòng. Còn `compareAndSet` thì chỉ thất bại khi giá trị thật sự khác.

**Hỏi: Vì sao `volatile` không đủ mà phải có `AtomicInteger`?**
`volatile` cho visibility nhưng không làm đọc-sửa-ghi trở thành nguyên tử. `AtomicInteger` có field `value` là volatile, **cộng thêm** thao tác CAS, nên vừa thấy giá trị mới nhất vừa ghi nguyên tử. Bản thân các thao tác CAS cũng mang ngữ nghĩa bộ nhớ như một lần đọc và ghi volatile, nên chúng tạo ra happens-before.

**Hỏi: Khi nào chọn `AtomicReference` thay vì lock?**
Khi trạng thái gói gọn được trong một object immutable nhỏ, cập nhật nhanh, và tranh chấp ở mức vừa phải. Mỗi lần cập nhật tạo một object mới, nên với object lớn hoặc cập nhật rất dày thì chi phí cấp phát cộng với retry có thể vượt chi phí lock. Khi vùng găng có I/O hoặc gồm nhiều bước, lock rõ ràng hơn.

**Hỏi: `LongAdder` có thay được `AtomicLong` trong mọi trường hợp không?**
Không. Nó không trả về giá trị sau khi tăng, không có `compareAndSet`, và `sum()` không phải ảnh chụp chính xác. Mọi logic cần "giá trị ngay sau khi tăng" (sinh ID, giới hạn số lượng) phải dùng `AtomicLong`. `LongAdder` chỉ thắng khi ghi nhiều, đọc ít.

**Hỏi: False sharing là gì và liên quan gì tới `LongAdder`?**
CPU đồng bộ dữ liệu giữa các core theo đơn vị cache line, thường 64 byte. Nếu hai biến độc lập nằm chung một cache line thì khi core 1 ghi biến này, bản sao cache line ở core 2 bị vô hiệu hóa, dù core 2 chỉ dùng biến kia. Nếu các `Cell` của `LongAdder` nằm sát nhau trong bộ nhớ, striping sẽ mất tác dụng vì các core vẫn tranh nhau cache line. JDK chèn khoảng đệm (padding) để mỗi cell có một cache line riêng (cụ thể là annotation `@Contended` — nói thêm được thì là điểm cộng).

### 3.6. Trả lời mẫu

**Bản 30 giây.** *"CAS là một lệnh CPU nguyên tử: nó chỉ ghi giá trị mới khi giá trị hiện tại còn bằng giá trị tôi đã đọc. Các lớp Atomic dùng CAS trong vòng lặp: thua thì đọc lại và thử lại, nên không cần khóa. ABA là khi giá trị đi từ A sang B rồi về A khiến CAS vẫn thành công; sửa bằng `AtomicStampedReference`. Khi tranh chấp cao, tôi dùng `LongAdder` cho metrics vì nó chia bộ đếm ra nhiều cell, đổi lại `sum()` không chính xác tức thời và không dùng để sinh ID được."*

**Bản 2 phút.** *"Bên trong `incrementAndGet` là một vòng lặp: đọc volatile, CAS từ v lên v+1, thua thì vòng lại; JIT thường thay cả vòng bằng một lệnh máy nguyên tử duy nhất (`lock xadd` trên x86 — nói thêm được thì là điểm cộng). Vì là cách tiếp cận lạc quan nên thread không ngủ và không thể deadlock. Nhưng `updateAndGet` có thể gọi lambda nhiều lần, nên lambda phải là hàm thuần. CAS chỉ nguyên tử trên một biến; muốn cập nhật nhiều biến thì tôi gói chúng vào một record immutable rồi CAS reference. ABA quan trọng với cấu trúc lock-free có tái sử dụng node, và được giải bằng stamp.*

*Về hiệu năng, 64 thread cùng CAS một ô nhớ khiến cache line bị chuyền liên tục giữa các core. `LongAdder` bắt đầu bằng một ô gốc; khi CAS vào ô gốc thất bại lần đầu, nó tạo mảng cell có padding chống false sharing, mỗi thread cộng vào cell của mình, và `sum()` cộng tất cả lại. Vì vậy tôi dùng `AtomicLong` cho sequence và `LongAdder` cho counter metrics."*

▶ Chạy thử: [`race/RaceConditionDemo.java`](../03-concurrency/examples/src/main/java/com/tutorial/concurrency/race/RaceConditionDemo.java) — so sánh thời gian của `AtomicLong` và `LongAdder` khi 8 thread cùng tăng.

📖 Bản full: [Phần 8 của file 3.2](../03-concurrency/02-java-memory-model-locks-atomic.md#phần-8-atomic-cas-aba-longadder)

---

## 4. ReentrantLock, AQS và so sánh với synchronized

**Interviewer muốn kiểm tra gì.** Câu mở gần như luôn là *"`synchronized` và `ReentrantLock` khác nhau thế nào, khi nào dùng cái nào?"*. Ba tầng câu trả lời:

- Tầng "dùng được": kể ra `tryLock`, fairness, và nhớ `unlock` trong `finally`.
- Tầng "hiểu cơ chế": giải thích AQS gồm một biến `state` và một hàng đợi, vì sao bản unfair nhanh hơn, vì sao thread chờ `ReentrantLock` có trạng thái `WAITING` chứ không phải `BLOCKED`.
- Tầng "production": dùng `tryLock` có timeout để tránh treo, và đọc được thread dump của loại lock này.

### 4.1. Bài toán cụ thể

API đặt lệnh phải trả lời trong 200 ms. Việc cập nhật hạn mức của một tài khoản cần khóa theo tài khoản. Nếu một thread khác đang giữ khóa lâu (chẳng hạn đang đối soát), ta muốn **chờ tối đa 50 ms rồi trả "hệ thống bận, thử lại"**, thay vì đứng chờ vô hạn và làm cạn thread của Tomcat. `synchronized` không làm được việc này: nó không có timeout và không hủy được bằng interrupt.

Ngoài ra, hàng đợi lệnh có hai loại thread chờ khác nhau: producer chờ "còn chỗ trống", consumer chờ "có lệnh". `synchronized` chỉ có một wait set chung cho cả hai, nên không đánh thức riêng được từng loại.

### 4.2. Bên trong hoạt động thế nào — đi từng bước

Phần này đi theo thứ tự: cách dùng đúng, cấu trúc bên trong (AQS), các nhánh lấy và nhả lock, một timeline với giá trị thật, rồi tới `Condition`.

**Cần nhớ:** 4 cách lấy lock (`lock` / `lockInterruptibly` / `tryLock` / `tryLock(timeout)`), AQS (một biến `state` + một hàng đợi), park/unpark, fair và unfair (barging), `Condition`, `ReentrantReadWriteLock` / `StampedLock`.

**Bước 1: mẫu sử dụng chuẩn.** Trước khi vào bên trong, hãy xem cách dùng đúng, vì phần lớn lỗi với `ReentrantLock` đến từ dùng sai mẫu này:

```java
private final ReentrantLock lock = new ReentrantLock();       // mặc định unfair

boolean updateLimit(Account acc, long delta) throws InterruptedException {
    if (!lock.tryLock(50, TimeUnit.MILLISECONDS)) {
        return false;                       // không lấy được trong 50 ms → báo bận
    }
    try {
        acc.limit += delta;
        return true;
    } finally {
        lock.unlock();                      // BẮT BUỘC trong finally
    }
}
```

Mẫu này có hai quy tắc:

- **`unlock()` phải nằm trong `finally`.** Khác với `synchronized`, `ReentrantLock` **không tự nhả** khi có exception, vì không có `monitorexit` nào được compiler chèn giùm. Quên thì lock bị giữ vĩnh viễn và mọi thread đến sau đều treo.
- **`lock()` (hoặc `tryLock`) đặt ngoài `try`.** Nếu đặt trong `try` mà việc lấy lock thất bại (ví dụ bị interrupt), `finally` vẫn chạy và gọi `unlock()` trên một lock mà thread không hề giữ. Khi đó `unlock()` ném `IllegalMonitorStateException`, và exception này che mất lỗi gốc.

**`ReentrantLock` có 4 cách lấy lock, và đây chính là lý do nó tồn tại.** `synchronized` chỉ có một cách: đứng chờ vô hạn, không hủy được. Interface `Lock` cho bạn chọn cách chờ phù hợp với từng tình huống:

1. **`lock()`**: chờ vô hạn cho tới khi lấy được, bỏ qua interrupt trong lúc chờ. Hành vi giống `synchronized`.

   ```java
   lock.lock();
   try { ... } finally { lock.unlock(); }
   ```

2. **`lockInterruptibly()`**: chờ vô hạn nhưng **hủy được**: nếu thread bị interrupt trong lúc chờ thì ném `InterruptedException` và bỏ cuộc. Dùng cho task cần dừng được khi `shutdownNow()`.

   ```java
   lock.lockInterruptibly();                    // ném InterruptedException nếu bị interrupt
   try { ... } finally { lock.unlock(); }
   ```

3. **`tryLock()`**: thử **một lần**, không chờ chút nào. Lấy được thì trả `true`, đang bị giữ thì trả `false` ngay. Dùng khi "bận thì bỏ qua", ví dụ job dọn dẹp chạy định kỳ.

   ```java
   if (lock.tryLock()) {
       try { cleanup(); } finally { lock.unlock(); }
   }                                            // không lấy được: lần sau dọn
   ```

4. **`tryLock(timeout, unit)`**: chờ **tối đa** một khoảng thời gian, hết hạn thì trả `false`; trong lúc chờ cũng phản hồi interrupt. Đây là cách ở mẫu `updateLimit` phía trên, dùng cho API có SLA.

Cả bốn cách đều đi kèm cùng một quy tắc: chỉ khi đã lấy được lock mới vào `try`, và `unlock()` nằm trong `finally`.

**Bước 2: AQS — mọi bộ đồng bộ chỉ là một số nguyên cộng một hàng đợi.** Nếu mở mã nguồn, bạn sẽ thấy `ReentrantLock`, `Semaphore`, `CountDownLatch`, `ReentrantReadWriteLock` đều rất ngắn. Phần khó của chúng nằm chung trong một lớp nền tên **`AbstractQueuedSynchronizer`** (AQS). AQS chỉ có hai thành phần:

```
 private volatile int state;          ← ReentrantLock: số lần giữ (0 = trống)
                                         Semaphore: số permit còn lại
                                         CountDownLatch: số đếm còn lại
 Hàng đợi (biến thể CLH): head ⇄ [Node T2] ⇄ [Node T3] ⇄ tail    (head là node giả)
```

Thành phần thứ nhất là một số nguyên `state`. AQS không quy định `state` nghĩa là gì; mỗi lớp con tự gán ý nghĩa. Với `ReentrantLock`, `state = 0` là lock trống, `state = 2` là owner đã vào hai lần. Với `Semaphore`, `state` là số giấy phép còn lại. Với `CountDownLatch`, đó là số đếm còn lại.

Thành phần thứ hai là hàng đợi các thread đang chờ, là một biến thể của **CLH queue** (đặt theo tên ba tác giả Craig, Landin, Hagersten). Hãy hình dung nó như một hàng người xếp trước quầy:

- Mỗi thread phải chờ được bọc trong một node và tự gắn mình vào **đuôi** hàng bằng một lệnh CAS lên con trỏ đuôi. Không cần khóa nào để xếp hàng; nếu hai thread cùng muốn vào đuôi, CAS đảm bảo chỉ một người thành công, người kia thử lại.
- `head` là một node "giả" đánh dấu đầu hàng; node đứng ngay sau nó là thread được quyền thử lấy lock tiếp theo.
- Thread trong hàng không quay vòng tốn CPU mà đi ngủ bằng `LockSupport.park()`. Khi lock được nhả, thread vừa nhả sẽ gọi `unpark()` để đánh thức đúng thread đứng kế tiếp.

**Bước 3: lấy lock và nhả lock đi qua những nhánh nào.** Khi bạn gọi `lock.lock()`, `ReentrantLock` làm hai việc: thử nhanh một lần, thất bại thì giao cho AQS lo phần xếp hàng và ngủ. Phần thử nhanh có ba nhánh:

- **Nhánh 1: lock đang trống.** Thread CAS `state` từ 0 lên 1: "nếu `state` đang là 0 thì đổi thành 1". Thành công nghĩa là lock trống và thread này vừa giành được, nên nó ghi mình làm owner rồi trả `true`. Lần thử này **không nhìn xem có ai đang xếp hàng không** (comment gốc của JDK ghi *"first attempt is unguarded"*). Thread vừa đến có thể chen lên trước những thread đã chờ từ lâu. Hành vi chen hàng này gọi là **barging**, và chính nó làm cho lock này "unfair".
- **Nhánh 2: lock đang bị giữ, nhưng owner chính là thread hiện tại.** Đây là trường hợp vào lại (reentrant). Thread chỉ cần tăng `state` lên 1. Không cần CAS vì chỉ owner mới đi vào nhánh này, không ai khác sửa `state` cùng lúc. Có thêm một kiểm tra chặn trường hợp vào lại quá nhiều lần làm số nguyên tràn.
- **Nhánh 3: lock đang bị thread khác giữ.** Trả `false`. Lúc đó AQS thử thêm, rồi đưa thread vào đuôi hàng đợi và `park()`.

**Bản fair khác ở đâu?** Chỉ một điều kiện. Ở nhánh 1, bản fair thấy lock trống vẫn phải hỏi thêm "có ai đang xếp hàng không?"; nếu có thì không chen mà trả `false` để tự xếp vào cuối hàng. Toàn bộ khác biệt giữa fair và unfair nằm ở điều kiện này.

**Nhả lock** đi theo ba bước:

1. Giảm `state` đi 1. Nếu thread gọi không phải owner thì ném `IllegalMonitorStateException`; đây chính là exception bạn gặp khi gọi `unlock()` mà không giữ lock (quy tắc thứ hai ở bước 1).
2. Nếu `state` về 0 thì lock thật sự trống: xóa owner và báo "đã trống". Nếu chưa về 0 (owner đã vào lại nhiều lần và mới thoát ra một lớp) thì lock vẫn bị giữ.
3. Chỉ khi lock đã trống thật, AQS mới đánh thức (`unpark`) thread đứng kế tiếp trong hàng.

**Nếu muốn nhìn các nhánh này trong mã nguồn:** mã nguồn thật của JDK (đã bỏ annotation). Đây là phần để đối chiếu, không cần nhớ; comment tiếng Việt chỉ ra nhánh nào ứng với ý nào ở trên:

```java
// ReentrantLock.Sync
final void lock() {
    if (!initialTryLock())
        acquire(1);                       // AQS: thử lại, thất bại thì vào hàng đợi và park
}

// ReentrantLock.NonfairSync
final boolean initialTryLock() {
    Thread current = Thread.currentThread();
    if (compareAndSetState(0, 1)) { // first attempt is unguarded   ← nhánh 1: chen hàng (barging)
        setExclusiveOwnerThread(current);
        return true;
    } else if (getExclusiveOwnerThread() == current) {
        int c = getState() + 1;           // nhánh 2: reentrant, tăng số lần giữ
        if (c < 0) // overflow
            throw new Error("Maximum lock count exceeded");
        setState(c);
        return true;
    } else
        return false;                     // nhánh 3
}

// ReentrantLock.FairSync.initialTryLock (rút gọn)
int c = getState();
if (c == 0) {
    if (!hasQueuedThreads() && compareAndSetState(0, 1)) {   // có người đang xếp hàng thì KHÔNG chen
        setExclusiveOwnerThread(current);
        return true;
    }
} else if (getExclusiveOwnerThread() == current) {
    ...                                                       // reentrant như trên
}
return false;

// ReentrantLock.Sync.tryRelease và AbstractQueuedSynchronizer.release
protected final boolean tryRelease(int releases) {
    int c = getState() - releases;                  // bước 1: giảm state
    if (getExclusiveOwnerThread() != Thread.currentThread())
        throw new IllegalMonitorStateException();   // nhả lock không phải của mình
    boolean free = (c == 0);                        // bước 2: về 0 mới trống thật
    if (free)
        setExclusiveOwnerThread(null);
    setState(c);
    return free;
}

public final boolean release(int arg) {
    if (tryRelease(arg)) {
        signalNext(head);                 // bước 3: unpark thread kế tiếp trong hàng đợi
        return true;
    }
    return false;
}
```

> 📎 **Để tra mã nguồn (không cần thuộc):** thử nhanh = `initialTryLock` (bản unfair trong `NonfairSync`, bản fair trong `FairSync`); giao cho AQS = `acquire(1)`; CAS state = `compareAndSetState`; ghi owner = `setExclusiveOwnerThread`; điều kiện fair = `hasQueuedThreads()`; nhả = `tryRelease` → `release` → `signalNext(head)`.

**Bước 4: chạy thử với giá trị thật.** Ghép các nhánh trên lại, ta đi qua một kịch bản gồm ba thread T1, T2, T3 dùng chung một `ReentrantLock` unfair:

| Bước | Hành động | `state` | Owner | Hàng đợi | Giải thích |
|---|---|---|---|---|---|
| 1 | T1 `lock()` | 0 → 1 | T1 | rỗng | CAS(0, 1) thành công ngay. |
| 2 | T1 gọi method khác cũng `lock()` | 1 → 2 | T1 | rỗng | Owner là chính T1: reentrant, tăng state. |
| 3 | T2 `lock()` | 2 | T1 | T2 | CAS thất bại, không phải owner → giao cho AQS → vào hàng đợi, `park()`. T2 ở trạng thái `WAITING`. |
| 4 | T1 `unlock()` | 2 → 1 | T1 | T2 | Chưa về 0, chưa nhả thật, không đánh thức ai. |
| 5 | T1 `unlock()` | 1 → 0 | không | T2 | Về 0 → đánh thức `unpark(T2)`. T2 bắt đầu tỉnh (mất vài micro giây). |
| 6 | T3 vừa tới, `lock()` | 0 → 1 | T3 | T2 | Unfair: CAS(0, 1) thành công, **chen trước T2** (barging). |
| 7 | T2 tỉnh, thử lại | 1 | T3 | T2 | Thất bại, park tiếp. |
| 8 | T3 `unlock()` | 1 → 0 | không | T2 | Đánh thức T2; lần này T2 lấy được. |

Chỗ đáng chú ý là bước 5 tới 7. Khi T1 nhả lock và đánh thức T2, T2 cần vài micro giây để hệ điều hành cho nó chạy lại. Trong khoảng trống đó, T3 vừa tới và đang chạy sẵn trên CPU, nên CAS ở nhánh 1 thành công và T3 chen lên trước. Khi T2 tỉnh dậy thì lock đã bị lấy mất, nó phải ngủ tiếp.

Nếu lock là fair, ở bước 6 T3 sẽ thấy đã có người xếp hàng nên không chen mà tự xếp hàng sau T2.

**Bước 5: `Condition` — nhiều phòng chờ trên cùng một lock.** Quay lại vấn đề thứ hai ở 4.1: producer và consumer cần chờ hai điều kiện khác nhau. `lock.newCondition()` tạo ra một hàng đợi điều kiện riêng, tương tự wait set của monitor nhưng bạn tạo được bao nhiêu cái tùy ý. `await()` nhả lock và chuyển thread vào hàng đợi điều kiện đó. `signal()` chuyển một node từ hàng đợi điều kiện sang hàng đợi chính của lock, để thread đó tranh lock lại. Dưới đây là một bounded buffer với hai điều kiện; đây gần như chính là cách `ArrayBlockingQueue` được viết:

```java
private final ReentrantLock lock = new ReentrantLock();
private final Condition notFull  = lock.newCondition();
private final Condition notEmpty = lock.newCondition();

public void put(Order o) throws InterruptedException {
    lock.lock();
    try {
        while (count == items.length) notFull.await();   // chỉ producer chờ ở đây
        enqueue(o);
        notEmpty.signal();                               // chỉ đánh thức consumer
    } finally { lock.unlock(); }
}
```

Với `synchronized`, producer và consumer phải nằm chung một wait set, nên khi thêm phần tử bạn phải `notifyAll` và chấp nhận đánh thức nhầm cả các producer khác. Với hai `Condition`, `notEmpty.signal()` chỉ đánh thức consumer, luôn trúng đúng nhóm cần đánh thức.

**Bảng so sánh tổng kết** những gì đã đi qua:

| | `synchronized` | `ReentrantLock` |
|---|---|---|
| Tự nhả khi có exception | Có, JVM lo | Không, phải `unlock()` trong `finally` |
| Chờ có timeout / thử không chờ | Không | `tryLock(timeout)` / `tryLock()` |
| Chờ có thể bị interrupt | Không | `lockInterruptibly()` |
| Fairness | Luôn unfair | Chọn được: `new ReentrantLock(true)` |
| Hàng chờ điều kiện | Một wait set | Nhiều `Condition` |
| Trạng thái thread khi chờ | `BLOCKED` | `WAITING` / `TIMED_WAITING` (vì dùng `LockSupport.park`) |
| Truy vấn trạng thái | Chỉ `Thread.holdsLock(obj)` | `isLocked()`, `getHoldCount()`, `getQueueLength()`... |
| Hiệu năng | Tương đương ở JDK hiện đại | Tương đương |

**Bước 6: ngoài `ReentrantLock`, gói `java.util.concurrent.locks` còn hai loại lock nữa.** Câu hỏi "Java có những loại lock nào?" mong đợi bạn kể đủ: `synchronized` (khóa nội tại, Phần 1) và ba lớp lock tường minh dưới đây. Hai lớp sau sinh ra cho bài toán **đọc nhiều, ghi ít**, nơi một khóa độc quyền bắt các reader phải chờ nhau một cách vô ích (đọc cùng lúc thì không hỏng gì):

1. **`ReentrantLock`**: khóa độc quyền, đã đi qua ở các bước trên.
2. **`ReentrantReadWriteLock`**: tách thành một cặp khóa. **Read lock** là khóa chia sẻ: nhiều thread cùng giữ được, miễn là không ai giữ write lock. **Write lock** là khóa độc quyền: chỉ một thread giữ, và phải chờ mọi read lock nhả hết.

   ```java
   private final ReentrantReadWriteLock rw = new ReentrantReadWriteLock();
   private final Map<String, Price> prices = new HashMap<>();

   Price get(String sku) {
       rw.readLock().lock();                    // nhiều reader vào cùng lúc
       try { return prices.get(sku); } finally { rw.readLock().unlock(); }
   }
   void put(String sku, Price p) {
       rw.writeLock().lock();                   // writer độc quyền, chặn cả reader
       try { prices.put(sku, p); } finally { rw.writeLock().unlock(); }
   }
   ```

   Bên dưới nó vẫn là AQS: 16 bit cao của `state` đếm số lần giữ read lock, 16 bit thấp đếm số lần giữ write lock. Bẫy kinh điển: đang giữ read lock mà xin write lock (upgrade) thì tự deadlock, vì write lock chờ mọi read lock nhả, kể cả read lock của chính mình. Chiều ngược lại (downgrade: đang giữ write lock, lấy thêm read lock rồi nhả write lock) thì hợp lệ.

3. **`StampedLock`** (Java 8): thêm chế độ **đọc lạc quan** không khóa gì cả. Bạn lấy một "con tem" (stamp, một số `long`), đọc dữ liệu, rồi hỏi "từ lúc lấy tem tới giờ có ai ghi không?". Không ai ghi thì dùng luôn kết quả; có người ghi thì đọc lại bằng read lock thật.

   ```java
   private final StampedLock sl = new StampedLock();
   private double x, y;

   double distanceFromOrigin() {
       long stamp = sl.tryOptimisticRead();     // không khóa, chỉ lấy tem
       double cx = x, cy = y;                   // đọc vào biến cục bộ
       if (!sl.validate(stamp)) {               // có writer chen vào → đọc lại có khóa
           stamp = sl.readLock();
           try { cx = x; cy = y; } finally { sl.unlockRead(stamp); }
       }
       return Math.hypot(cx, cy);
   }
   ```

   Đường lạc quan không ghi gì vào bộ nhớ chung, nên reader không làm nhau chậm đi. Đổi lại `StampedLock` **không reentrant**, không có `Condition`, và code dài, dễ sai hơn.

Quy tắc chọn: mặc định `synchronized`; cần timeout, interrupt, fairness hay nhiều `Condition` thì `ReentrantLock`; đọc áp đảo ghi **và** đã đo được tranh chấp thì mới tới `ReentrantReadWriteLock` hoặc `StampedLock`.

> 💡 **Liên hệ .NET:** `ReentrantReadWriteLock` tương ứng `ReaderWriterLockSlim`; `ReentrantLock` gần với `Monitor.Enter/TryEnter` có timeout.

### 4.3. Vì sao thiết kế như vậy — trade-off

- **Vì sao unfair là mặc định?** Đánh thức một thread đang park tốn vài micro giây. Trong khoảng "thời gian chết" đó, một thread vừa đến và đang chạy sẵn trên CPU có thể lấy lock, làm xong việc và nhả ra trước khi thread được đánh thức kịp chạy (bước 6 tới 8 ở bảng trên). Kết quả là throughput cao hơn đáng kể. Cái giá là có thể xảy ra **starvation** (chết đói): một thread bị chen hàng mãi mà không tới lượt. Fair lock xếp hàng FIFO nên tránh được starvation, nhưng mỗi lần chuyển lock đều phải chờ một thread tỉnh dậy, nên throughput thấp hơn. Chỉ chọn fair khi cần đảm bảo thứ tự hoặc đã thấy starvation thật.
- **Vì sao tách AQS thành một framework riêng?** Mọi bộ đồng bộ đều cần cùng một phần khó: hàng đợi thread an toàn, park/unpark, xử lý interrupt và timeout. AQS viết phần đó một lần. Lớp con chỉ cần định nghĩa ý nghĩa của `state` qua `tryAcquire/tryRelease` (chế độ độc quyền, như `ReentrantLock`) hoặc `tryAcquireShared/tryReleaseShared` (chế độ chia sẻ, như `Semaphore` hay read lock). Nhờ vậy bạn cũng có thể tự viết bộ đồng bộ riêng mà không phải tự quản lý hàng đợi.
- **Vì sao vẫn khuyên mặc định dùng `synchronized`?** Vì không thể quên unlock, code ngắn, JVM tối ưu tốt (lock elision, coarsening), và thread dump hiển thị rõ ràng. Câu "`ReentrantLock` nhanh hơn" chỉ đúng ở thời Java 5. Hãy chọn theo **tính năng cần dùng**: timeout, interrupt, fairness, nhiều condition. Riêng với virtual thread trên JDK 21 tới 23, `ReentrantLock` còn có lợi thế là không gây pinning (Phần 9).
- **`ReadWriteLock` và `StampedLock`.** Khi đọc nhiều ghi ít, `ReentrantReadWriteLock` cho phép nhiều reader cùng lúc, nhưng không nâng cấp được từ read lock lên write lock (thử là tự deadlock). `StampedLock` (Java 8) có chế độ đọc lạc quan không khóa, nhưng không reentrant và không có `Condition`. Chỉ dùng khi đo được lợi ích thật.

### 4.4. Khi chạy thật (production): lỗi hay gặp, triệu chứng, cách phát hiện, cách sửa

**Sự cố 1: quên `unlock` ở một nhánh code.** Triệu chứng: sau một exception hiếm gặp, mọi request liên quan đến tài khoản đó treo vĩnh viễn, không có lỗi gì trong log. Thread dump cho thấy nhiều thread `WAITING (parking)` với dòng `- parking to wait for <0x...> (a java.util.concurrent.locks.ReentrantLock$NonfairSync)` (tên class nội bộ của bản unfair, nhìn thấy là biết đang chờ `ReentrantLock`), nhưng **không thread nào** đang ở trong vùng găng. Owner của lock là một thread đã xong việc và quay về pool, mang theo cái lock chưa nhả.

Để tìm ra thread đang giữ, dùng `jcmd <pid> Thread.print -l`: tùy chọn `-l` in thêm mục "Locked ownable synchronizers" cho từng thread. Cách sửa: mọi `lock()` phải đi kèm `try/finally`, và bật rule phân tích tĩnh (SpotBugs, Sonar đều có rule cho mẫu này).

**Sự cố 2: dò sai nguyên nhân vì chỉ tìm `BLOCKED`.** Triệu chứng: hệ thống chậm, người trực grep thread dump tìm `BLOCKED`, không thấy gì và kết luận "không có tranh chấp lock". Thực tế mọi thread đều đang `WAITING (parking)` trên `ReentrantLock`, hoặc trên pool kết nối DB (cũng chờ bằng park). Bài học: tranh chấp trên các lock của `java.util.concurrent` hiện ra dưới dạng `WAITING`/`TIMED_WAITING` kèm dòng `parking to wait for`, không phải `BLOCKED`.

**Sự cố 3: `tryLock()` trên lock fair.** Triệu chứng: team đã chuyển sang fair lock để tránh starvation, nhưng một job vẫn liên tục chen hàng. Nguyên nhân: `tryLock()` không tham số **luôn chen hàng**, kể cả trên fair lock; Javadoc ghi rõ điều này. Muốn thử lấy lock mà vẫn tôn trọng thứ tự hàng đợi thì dùng `tryLock(0, TimeUnit.SECONDS)`.

### 4.5. Chuỗi follow-up interviewer hay hỏi tiếp

**Hỏi: Vì sao `lock()` phải đặt ngoài `try`?**
Nếu `lock()` nằm trong `try` và ném exception (ví dụ `lockInterruptibly()` bị interrupt), `finally` vẫn chạy `unlock()` trên một lock mà thread không giữ. Bước nhả lock sẽ ném `IllegalMonitorStateException`, và exception gốc bị che mất. Đặt `lock()` ngoài `try` thì chỉ khi đã lấy được lock mới vào `try`, nên `finally` luôn nhả đúng lock mình giữ.

**Hỏi: Thread chờ `ReentrantLock` có trạng thái gì? Vì sao?**
`WAITING`, hoặc `TIMED_WAITING` nếu dùng `tryLock(timeout)`. Lý do là AQS cho thread ngủ bằng `LockSupport.park()`. Trạng thái `BLOCKED` chỉ dành riêng cho thread đang chờ vào monitor của `synchronized`. Đây là chi tiết quan trọng khi đọc thread dump.

**Hỏi: `lock()` có phản hồi interrupt không?**
Không. `lock()` bỏ qua interrupt trong lúc chờ, và chỉ khôi phục lại cờ interrupt sau khi đã lấy được lock. Muốn hủy được thì dùng `lockInterruptibly()` hoặc `tryLock(timeout)`; cả hai ném `InterruptedException`. Còn `synchronized` thì hoàn toàn không hủy được khi đang chờ.

**Hỏi: `Condition.await()` có cần vòng `while` không?**
Có, cùng lý do với `wait()`: spurious wakeup được phép xảy ra, và giữa lúc được `signal` với lúc giành lại lock, thread khác có thể đã thay đổi trạng thái.

**Hỏi: AQS hỗ trợ chế độ chia sẻ thế nào, ví dụ `Semaphore`?**
Trong chế độ chia sẻ, `state` là số permit còn lại. Khi xin permit, `Semaphore` dùng CAS giảm `state` nếu còn đủ permit và trả về số còn lại; nếu kết quả âm thì nghĩa là thất bại và thread vào hàng đợi. Khi trả permit, nó dùng CAS tăng `state`, rồi AQS đánh thức thread kế tiếp; việc đánh thức này có thể lan tiếp cho các thread chế độ chia sẻ phía sau. `CountDownLatch` dùng `state` làm số đếm: `await` thành công khi `state == 0`, còn `countDown` giảm `state`.

**Hỏi: Fair lock có đảm bảo thread được lập lịch công bằng không?**
Không. Nó chỉ đảm bảo thứ tự **cấp lock** theo hàng đợi. Hệ điều hành vẫn lập lịch thread theo cách riêng của nó, và `tryLock()` không tham số vẫn chen hàng.

### 4.6. Trả lời mẫu

**Bản 30 giây.** *"`ReentrantLock` có cùng ngữ nghĩa với `synchronized`: loại trừ, visibility, vào lại được, và hiệu năng tương đương ở JDK hiện đại. Nó thêm `tryLock` có timeout, `lockInterruptibly`, tùy chọn fair và nhiều `Condition`. Đổi lại tôi phải gọi `lock()` ngoài `try` và `unlock()` trong `finally`. Bên dưới là AQS: một biến `volatile int state` cộng với một hàng đợi thread (biến thể CLH), xếp hàng bằng CAS và ngủ bằng park/unpark. Mặc định tôi vẫn dùng `synchronized`, chỉ chọn `ReentrantLock` khi cần đúng những tính năng đó."*

**Bản 2 phút.** *"AQS giữ một biến `state` volatile và một hàng đợi thread. Khi gọi `ReentrantLock.lock()`, thread trước hết CAS `state` từ 0 lên 1. Nếu thread đó đã là owner thì chỉ tăng `state`, đó là reentrant. Nếu thất bại thì nó tự gắn vào đuôi hàng đợi bằng CAS rồi `park`, nên trong thread dump bạn thấy `WAITING (parking)` chứ không phải `BLOCKED`. `unlock` giảm `state`; khi về 0 thì xóa owner và `unpark` node kế tiếp.*

*Bản unfair thử CAS ngay mà không nhìn hàng đợi, nên thread mới đến có thể chen trước thread đang tỉnh dậy. Điều đó tận dụng khoảng thời gian chết khi đánh thức và cho throughput cao hơn, đổi lại có thể gây starvation. Bản fair chỉ thêm một điều kiện: không có ai đang xếp hàng thì mới được CAS.*

*`Condition` cho mỗi điều kiện một hàng chờ riêng, ví dụ `notFull` và `notEmpty` như trong `ArrayBlockingQueue`. Trong thực tế tôi dùng `tryLock(timeout)` cho các API có SLA để trả 'bận' thay vì treo, và luôn `unlock` trong `finally`."*

▶ Chạy thử: [`locks/ReadWriteLockDemo.java`](../03-concurrency/examples/src/main/java/com/tutorial/concurrency/locks/ReadWriteLockDemo.java) — biến thể read-write lock: nhiều reader song song, downgrade được nhưng upgrade read lên write thì tự deadlock. Và [`waitnotify/BoundedBufferDemo.java`](../03-concurrency/examples/src/main/java/com/tutorial/concurrency/waitnotify/BoundedBufferDemo.java) — bản `ReentrantLock` + 2 `Condition`.

📖 Bản full: [Phần 6 của file 3.2](../03-concurrency/02-java-memory-model-locks-atomic.md#phần-6-reentrantlock-và-condition)

---

## 5. Deadlock

**Interviewer muốn kiểm tra gì.** Câu mở thường là *"Deadlock là gì? Viết hàm chuyển tiền giữa hai tài khoản mà không bị deadlock."* Ba tầng câu trả lời:

- Tầng "dùng được": biết khóa theo thứ tự cố định (lock ordering).
- Tầng "hiểu cơ chế": kể được bốn điều kiện Coffman và chỉ ra mỗi giải pháp phá điều kiện nào.
- Tầng "production": đọc được thread dump có deadlock, và biết những loại deadlock **không** hiện trong thread dump (thread-starvation deadlock, deadlock ở DB).

### 5.1. Bài toán cụ thể

Hệ thống chuyển tiền nội bộ làm theo trình tự: khóa tài khoản nguồn, khóa tài khoản đích, trừ tiền bên nguồn, cộng tiền bên đích. Cùng lúc đó, khách A chuyển cho B và khách B chuyển cho A:

```java
static void transfer(Account from, Account to, long amount) {
    synchronized (from) {
        sleep(50);                                   // giả lập kiểm tra hạn mức, ghi log
        synchronized (to) {
            from.balance -= amount;
            to.balance += amount;
        }
    }
}
// Thread "transfer-A-to-B": transfer(a, b, 10)
// Thread "transfer-B-to-A": transfer(b, a, 20)
```

Chương trình không in gì và không bao giờ kết thúc. Trên production, hai thread của Tomcat bị mất vĩnh viễn. Mỗi lần có một cặp giao dịch ngược chiều trùng thời điểm lại mất thêm hai thread, cho tới khi hết thread và service ngừng phản hồi.

### 5.2. Bên trong hoạt động thế nào — đi từng bước

Ta sẽ xem deadlock hình thành theo thời gian ra sao, nó trông thế nào trong thread dump thật, điều kiện nào gây ra nó, rồi mới tới hai cách sửa.

**Cần nhớ:** bốn điều kiện Coffman, lock ordering, `tryLock` có timeout + lùi ngẫu nhiên, livelock, thread dump (`jstack`/`jcmd`) và `ThreadMXBean`.

**Định nghĩa: deadlock là gì?** **Deadlock** (khóa chết) là tình trạng hai hay nhiều thread **chờ nhau thành một vòng tròn**: mỗi thread đang giữ một tài nguyên (thường là lock) mà thread kế tiếp trong vòng cần, đồng thời lại chờ một tài nguyên đang nằm trong tay thread khác của vòng. Không thread nào chịu nhả thứ mình đang giữ, nên không thread nào đi tiếp được, và tình trạng này kéo dài **vĩnh viễn** chứ không tự hết. Khác với một lock bị tranh chấp nặng (chậm nhưng rồi cũng tới lượt), deadlock không bao giờ tự giải. Trong bài toán 5.1, vòng tròn chỉ gồm hai thread và hai tài khoản.

**Timeline: hai thread khóa chéo nhau thế nào.** Đi theo từng mốc thời gian:

| Thời điểm | transfer-A-to-B | transfer-B-to-A | Giải thích |
|---|---|---|---|
| 0 ms | Lấy monitor của `a` ✓ | Lấy monitor của `b` ✓ | Mỗi thread giữ một tài khoản. |
| 0–50 ms | `sleep(50)` (vẫn giữ `a`) | `sleep(50)` (vẫn giữ `b`) | `sleep` không nhả lock. |
| 50 ms | Muốn lấy `b` → đang bị giữ → `BLOCKED` | Muốn lấy `a` → đang bị giữ → `BLOCKED` | |
| mãi mãi | Chờ `b`, không nhả `a` | Chờ `a`, không nhả `b` | Vòng tròn chờ đợi. |

Vẽ lại quan hệ "giữ" và "chờ" thì thấy một vòng khép kín:

```
   transfer-A-to-B ──giữ──▶ a ◀──chờ── transfer-B-to-A
   transfer-A-to-B ──chờ──▶ b ◀──giữ── transfer-B-to-A
```

**Thread dump thật trông thế nào.** Chạy đoạn code trên (class `TransferDeadlock`) rồi chụp dump bằng `jstack <pid>` (đã chạy thật trên JDK 26, cắt bớt các frame cuối):

```
"transfer-A-to-B" #36 ... waiting for monitor entry
   java.lang.Thread.State: BLOCKED (on object monitor)
	at TransferDeadlock.transfer(TransferDeadlock.java:6)
	- waiting to lock <0x0000000711a31258> (a TransferDeadlock$Account)
	- locked <0x0000000711a31238> (a TransferDeadlock$Account)

"transfer-B-to-A" #37 ... waiting for monitor entry
   java.lang.Thread.State: BLOCKED (on object monitor)
	at TransferDeadlock.transfer(TransferDeadlock.java:6)
	- waiting to lock <0x0000000711a31238> (a TransferDeadlock$Account)
	- locked <0x0000000711a31258> (a TransferDeadlock$Account)

Found one Java-level deadlock:
=============================
"transfer-A-to-B":
  waiting to lock monitor 0x0000027cf9c2a1a0 (object 0x0000000711a31258, a TransferDeadlock$Account),
  which is held by "transfer-B-to-A"

"transfer-B-to-A":
  waiting to lock monitor 0x0000027cf9c29e20 (object 0x0000000711a31238, a TransferDeadlock$Account),
  which is held by "transfer-A-to-B"
...
Found 1 deadlock.
```

Cách đọc dump này:

- Ở mỗi thread, nhìn hai dòng `locked` và `waiting to lock`. Thread A đã khóa object đuôi `...238` và đang chờ `...258`. Thread B thì ngược lại: đã khóa `...258`, chờ `...238`. Hai địa chỉ đổi chỗ cho nhau giữa hai thread chính là dấu hiệu của vòng tròn.
- Dòng `TransferDeadlock.java:6` chỉ đúng dòng `synchronized (to)`, tức chỗ thread bị kẹt.
- Phần cuối `Found one Java-level deadlock` là JVM tự phát hiện vòng tròn và tóm tắt lại giùm bạn.

Bạn cũng lấy được thông tin này bằng code qua `ManagementFactory.getThreadMXBean().findDeadlockedThreads()`. Method này phát hiện cả deadlock trên monitor lẫn trên `ReentrantLock`; có một method cũ hơn chỉ thấy được monitor, nên đừng dùng nhầm.

> 📎 **Để tra mã nguồn (không cần thuộc):** method cũ chỉ thấy monitor = `ThreadMXBean.findMonitorDeadlockedThreads()`.

**Bốn điều kiện Coffman: deadlock cần đủ cả bốn.** Lý thuyết của Coffman nói deadlock chỉ xảy ra khi **cả bốn** điều kiện dưới đây cùng đúng. Điều này rất hữu ích, vì nó có nghĩa là chỉ cần phá **một** điều kiện là hết deadlock. Mọi giải pháp đều là phá một trong bốn:

| Điều kiện | Ý nghĩa trong ví dụ | Cách phá |
|---|---|---|
| Mutual exclusion | Mỗi tài khoản mỗi lúc một thread giữ | Cấu trúc lock-free/immutable; hiếm khi bỏ được với tiền |
| Hold and wait | Giữ `a` trong khi chờ `b` | Lấy tất cả lock một lần, hoặc không đủ thì nhả hết |
| No preemption | Không ai giật được `a` khỏi tay thread | `tryLock(timeout)`: chờ lâu thì tự nhả |
| Circular wait | A chờ B, B chờ A | **Lock ordering**: mọi thread khóa theo cùng một thứ tự |

**Sửa 1: khóa theo thứ tự cố định (lock ordering) để phá vòng tròn.** Ý tưởng: nếu mọi thread luôn khóa tài khoản có id nhỏ trước, bất kể chiều chuyển tiền, thì không thể có vòng tròn.

```java
static void transfer(Account from, Account to, long amount) {
    Account first  = from.id < to.id ? from : to;      // id nhỏ luôn khóa trước
    Account second = from.id < to.id ? to : from;
    synchronized (first) {
        synchronized (second) {
            if (from.balance < amount) throw new IllegalStateException("Không đủ số dư");
            from.balance -= amount;
            to.balance += amount;
        }
    }
}
```

Chạy lại cùng kịch bản với `a.id = 1`, `b.id = 2`:

| Thời điểm | A→B (a.id=1, b.id=2) | B→A | Giải thích |
|---|---|---|---|
| 0 ms | `first = a`, lấy `a` ✓ | `first = a` (cùng thứ tự!), muốn lấy `a` → `BLOCKED` | B→A bị chặn khi **chưa giữ gì**. |
| 0 ms | lấy `b` ✓, chuyển tiền, nhả `b`, nhả `a` | | |
| sau đó | | lấy `a` ✓, lấy `b` ✓, chuyển tiền | Không còn vòng tròn. |

Mấu chốt nằm ở dòng đầu: giao dịch B→A giờ cũng phải khóa `a` trước, nên nó bị chặn ngay ở lock đầu tiên khi tay còn trống. Một thread đang chờ mà không giữ gì thì không thể là một mắt xích của vòng tròn.

Nếu object không có id duy nhất, bạn có thể dùng `System.identityHashCode` để sắp thứ tự, kèm một "tie-breaking lock" (khóa phân xử) dùng khi hai hash trùng nhau. Đây là cách được trình bày trong cuốn *Java Concurrency in Practice*.

**Sửa 2: `tryLock` có timeout và lùi lại ngẫu nhiên.** Cách này phá điều kiện "không ai giật được lock": nếu không lấy được lock thứ hai trong 100 ms thì tự nhả lock thứ nhất, ngủ một khoảng **ngẫu nhiên** (ví dụ 10 tới 50 ms) rồi thử lại. Khoảng ngủ phải ngẫu nhiên, vì nếu cố định thì hai thread sẽ nhả rồi thử lại cùng nhịp mãi mãi. Tình trạng đó gọi là **livelock**: thread vẫn chạy, vẫn tốn CPU, nhưng không ai tiến được bước nào.

Code cho cách này (mỗi `Account` giữ một `ReentrantLock` riêng thay vì dùng monitor, vì `synchronized` không có timeout):

```java
static boolean transfer(Account from, Account to, long amount) throws InterruptedException {
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(1);     // tổng thời gian cho phép
    while (System.nanoTime() < deadline) {
        if (from.lock.tryLock(100, TimeUnit.MILLISECONDS)) {             // lock thứ nhất
            try {
                if (to.lock.tryLock(100, TimeUnit.MILLISECONDS)) {       // lock thứ hai
                    try {
                        from.balance -= amount;
                        to.balance += amount;
                        return true;                                     // thành công
                    } finally { to.lock.unlock(); }
                }
            } finally { from.lock.unlock(); }                            // không có lock thứ hai → NHẢ lock thứ nhất
        }
        Thread.sleep(ThreadLocalRandom.current().nextLong(10, 50));      // lùi lại NGẪU NHIÊN rồi thử lại
    }
    return false;                                                        // hết hạn → báo "hệ thống bận"
}
```

Đi qua kịch bản A→B và B→A với code này: hai thread vẫn có thể cùng lấy được lock thứ nhất (A giữ `a`, B giữ `b`). Nhưng lần này, sau 100 ms chờ lock thứ hai mà không được, mỗi thread **tự nhả** lock đang giữ ở khối `finally` ngoài. Thứ chúng giữ được buông ra, nên vòng tròn bị phá. Sau đó mỗi thread ngủ một khoảng ngẫu nhiên khác nhau (giả sử A ngủ 12 ms, B ngủ 41 ms), nên ở lần thử sau A thường lấy được cả hai lock trước khi B tỉnh dậy. Nếu sau 1 giây vẫn không xong, method trả `false` để tầng trên báo lỗi, thay vì treo thread mãi mãi.

### 5.3. Vì sao thiết kế như vậy — trade-off

- **Vì sao JVM không tự phá deadlock như database?** DB có thể chọn một transaction làm nạn nhân và rollback nó, vì transaction có ngữ nghĩa nguyên tử và hoàn tác được. JVM không biết cách "hoàn tác" một thread đang làm dở: giật lock khỏi thread đang giữ sẽ để state ở trạng thái dở dang (đó cũng là lý do `Thread.stop()` bị loại bỏ). Vì vậy JVM chỉ **phát hiện** deadlock; phòng tránh là trách nhiệm thiết kế. Một khi đã deadlock trên monitor thì chỉ còn cách restart.
- **Lock ordering hay `tryLock`?** Lock ordering rẻ, đơn giản và đúng tuyệt đối, nhưng đòi hỏi bạn biết trước mọi lock cần lấy và có một thứ tự toàn cục; điều này khó khi lock nằm rải rác qua nhiều module. `tryLock` linh hoạt hơn nhưng phức tạp, cần retry và backoff, và có thể thất bại dưới tải cao. Trong thực tế, lock ordering là mặc định; `tryLock` dành cho chỗ có ràng buộc thời gian.
- **Lựa chọn tốt nhất thường là không giữ nhiều lock JVM cùng lúc.** Với chuyển tiền thật, state nằm trong DB. Một transaction `UPDATE` hai dòng theo thứ tự id tăng dần, để DB lo việc khóa và phát hiện deadlock.

### 5.4. Khi chạy thật (production): lỗi hay gặp, triệu chứng, cách phát hiện, cách sửa

**Sự cố 1: deadlock monitor kinh điển.** Triệu chứng: số thread bận của Tomcat tăng dần theo bậc thang và không bao giờ giảm, trong khi CPU thấp. Chẩn đoán: chạy `jcmd <pid> Thread.print`, tìm dòng `Found one Java-level deadlock`, rồi đọc các cặp `locked`/`waiting to lock` như hướng dẫn ở 5.2. Sửa lâu dài bằng lock ordering; trước mắt thì restart. Để phòng, thêm health check gọi `findDeadlockedThreads()` để báo động sớm.

**Sự cố 2: thread-starvation deadlock, loại không hiện trong thread dump.** Kịch bản: một task chạy trong pool lại `submit` một task con vào **chính pool đó**, rồi gọi `get()` để chờ task con. Giả sử pool có 4 thread và có 4 task cha chạy cùng lúc:

```
 Pool 4 thread: [cha-1 chờ con-1] [cha-2 chờ con-2] [cha-3 chờ con-3] [cha-4 chờ con-4]
 Queue:         con-1, con-2, con-3, con-4        ← không bao giờ được chạy
```

Cả 4 thread đều bị task cha chiếm và đang chờ. 4 task con nằm trong queue, nhưng không còn thread nào rảnh để chạy chúng. Task cha chờ con, con chờ thread, thread bị cha giữ: hệ thống đứng im. Thread dump chỉ thấy 4 thread `WAITING (parking)` trong `FutureTask.get`/`CompletableFuture.join`, và **không có** dòng "Found one Java-level deadlock", vì không có vòng chờ lock nào để JVM phát hiện. Cách sửa: dùng một pool riêng cho task con, hoặc viết lại bằng `thenCompose`/`thenCombine` để không chặn thread.

**Sự cố 3: deadlock ở tầng DB.** Triệu chứng: log có `Deadlock found when trying to get lock; try restarting transaction` (MySQL) hoặc `deadlock detected` (PostgreSQL). Nguyên lý y hệt: hai transaction cập nhật hai dòng theo thứ tự ngược nhau. Cách sửa: luôn cập nhật (hoặc `SELECT ... FOR UPDATE`) theo id tăng dần, giữ transaction ngắn, và retry transaction bị DB chọn làm nạn nhân.

### 5.5. Chuỗi follow-up interviewer hay hỏi tiếp

**Hỏi: Deadlock, livelock, starvation khác nhau thế nào?**
Deadlock là các thread đứng chờ nhau vĩnh viễn, không tốn CPU. Livelock là các thread vẫn chạy và phản ứng với nhau (nhả lock rồi thử lại cùng nhịp) nhưng không ai tiến được, và tốn CPU; chữa bằng backoff ngẫu nhiên. Starvation là hệ thống nói chung vẫn tiến, nhưng một thread cụ thể mãi không được cấp tài nguyên, thường do lock unfair; chữa bằng fair lock hoặc thiết kế lại.

**Hỏi: Làm sao phát hiện deadlock trong production mà không cần SSH vào máy?**
Gọi `ThreadMXBean.findDeadlockedThreads()` định kỳ trong một health indicator hoặc một job giám sát; nếu kết quả khác `null` thì log `ThreadInfo` và báo động. Spring Boot Actuator cũng có endpoint `/actuator/threaddump` để lấy thread dump qua HTTP (nếu đã bật và có bảo vệ endpoint).

**Hỏi: Lock ordering khi object không có id thì sao?**
Dùng `System.identityHashCode(obj)` làm khóa sắp xếp. Vì hai object khác nhau vẫn có thể trùng hash, cần thêm một lock thứ ba dùng chung ("tie-breaking lock"), chỉ lấy khi hai hash bằng nhau, để ngay cả trường hợp hiếm này cũng có thứ tự xác định.

**Hỏi: Gọi một callback/listener bên trong `synchronized` nguy hiểm thế nào?**
Đó là gọi **alien method** ("method lạ"), tức code mà bạn không kiểm soát nó làm gì. Nếu callback lấy một lock khác, trong khi một thread khác đang giữ lock đó và chờ lock của bạn, bạn có deadlock mà không ai nhìn thấy được thứ tự khóa nếu chỉ đọc một file. Quy tắc: trong lock chỉ chụp lại dữ liệu cần thiết, nhả lock, rồi mới gọi callback. Cách gọi này gọi là "open call".

**Hỏi: Có thể treo chỉ với một lock không?**
Monitor cho phép vào lại nên một thread không tự deadlock khi vào lại lock của mình. Nhưng vẫn treo được trong hai trường hợp. Một là thread giữ lock rồi chờ một việc mà thread khác cần chính lock đó mới làm được, ví dụ `get()` một `Future` của task cũng cần lock này. Hai là `ReentrantReadWriteLock` nâng cấp từ read lên write: write lock phải chờ mọi read lock nhả, kể cả read lock của chính thread đang chờ.

**Hỏi: Deadlock khởi tạo class là gì?**
Hai class có static initializer phụ thuộc vòng vào nhau (trong `static {}` của A dùng B, của B dùng A), và được khởi tạo cùng lúc từ hai thread. Mỗi thread giữ khóa khởi tạo của một class và chờ class kia. Cách sửa: bỏ phụ thuộc vòng trong khởi tạo static.

### 5.6. Trả lời mẫu

**Bản 30 giây.** *"Deadlock là khi các thread giữ lock và chờ lock của nhau thành một vòng. Nó cần đủ bốn điều kiện Coffman: loại trừ, giữ và chờ, không giành lại được, chờ vòng tròn. Với bài chuyển tiền, tôi luôn khóa tài khoản có id nhỏ trước để phá vòng tròn; ở chỗ có SLA thì dùng `tryLock` có timeout kèm lùi lại ngẫu nhiên. JVM không tự phá deadlock, chỉ phát hiện được qua `jstack` hay `ThreadMXBean`."*

**Bản 2 phút.** *"Lấy ví dụ A chuyển cho B và B chuyển cho A cùng lúc, mỗi bên khóa tài khoản nguồn rồi khóa tài khoản đích. Thread dump sẽ cho thấy hai thread `BLOCKED`, mỗi thread `locked` một tài khoản và `waiting to lock` tài khoản kia, và cuối dump có dòng 'Found one Java-level deadlock'.*

*Bốn điều kiện Coffman phải cùng đúng, nên chỉ cần phá một. Cách phổ biến nhất là phá vòng tròn bằng một thứ tự khóa toàn cục, ví dụ id nhỏ trước; khi đó giao dịch ngược chiều bị chặn ngay ở lock đầu tiên trong lúc chưa giữ gì. Cách thứ hai là phá điều kiện 'không giành lại' bằng `tryLock(timeout)`: hết hạn thì nhả lock đang giữ và ngủ một khoảng ngẫu nhiên để tránh livelock. JVM không rollback được thread như DB rollback transaction, nên đã deadlock là phải restart.*

*Tôi cũng cảnh giác với loại deadlock không hiện trong dump: task trong pool chờ task con của cùng pool; sửa bằng pool riêng hoặc pipeline không chặn. Và trong thực tế, chuyển tiền nên để DB khóa theo thứ tự id trong một transaction."*

▶ Chạy thử: [`deadlock/TransferDeadlockDemo.java`](../03-concurrency/examples/src/main/java/com/tutorial/concurrency/deadlock/TransferDeadlockDemo.java) — tạo deadlock A↔B, phát hiện bằng `ThreadMXBean` giống `jstack`, rồi sửa bằng thứ tự khóa và `tryLock` + lùi ngẫu nhiên.

📖 Bản full: [Phần 7 của file 3.1](../03-concurrency/01-thread-co-ban-va-dong-bo.md#phần-7-deadlock-livelock-starvation)

---

## 6. ThreadPoolExecutor

**Interviewer muốn kiểm tra gì.** Gần như chắc chắn bạn sẽ gặp: *"Khi submit một task vào `ThreadPoolExecutor`, chuyện gì xảy ra?"*, *"vì sao không dùng `Executors.newFixedThreadPool`?"*, *"pool nên có bao nhiêu thread?"*. Ba tầng câu trả lời:

- Tầng "dùng được": kể được 7 tham số.
- Tầng "hiểu cơ chế": đi đúng thứ tự core → queue → max → reject, và chỉ ra hệ quả phản trực giác khi dùng queue không giới hạn.
- Tầng "production": từng thấy OOM vì queue phình, biết chọn reject policy và tính số thread dựa trên tài nguyên phía sau (downstream).

### 6.1. Bài toán cụ thể

Service gửi thông báo khớp lệnh: với mỗi lệnh khớp, cần gọi API SMS của đối tác, mất khoảng 200 ms. Phiên bản đầu viết `new Thread(() -> sendSms(o)).start()` cho mỗi lệnh. Giờ cao điểm nó tạo ra hàng chục nghìn thread và chết với `OutOfMemoryError: unable to create native thread`.

Phiên bản hai chuyển sang `Executors.newFixedThreadPool(20)` và chạy ổn định, cho tới hôm API đối tác chậm từ 200 ms lên 5 giây. 20 thread không xả kịp, task dồn trong queue tới hàng triệu cái, heap đầy dần trong 30 phút rồi OOM, và **không có một lỗi reject nào báo trước**. Muốn tránh chuyện này, bạn phải hiểu chính xác pool xử lý một task mới như thế nào.

### 6.2. Bên trong hoạt động thế nào — đi từng bước

**Cần nhớ:** 7 tham số của `ThreadPoolExecutor`, thứ tự core → queue → max → reject, loại queue (`ArrayBlockingQueue` / `LinkedBlockingQueue` / `SynchronousQueue`), queue có giới hạn, reject policy (`AbortPolicy`, `CallerRunsPolicy`), backpressure.

**Constructor đầy đủ của `ThreadPoolExecutor` có 7 tham số, theo đúng thứ tự sau:**

1. `corePoolSize`: số thread "thường trực". Chúng được tạo lười, tức chỉ khi có task đến mới tạo.
2. `maximumPoolSize`: trần số thread tối đa.
3. `keepAliveTime`: thread vượt quá số core mà rảnh lâu hơn khoảng này thì bị hủy.
4. `unit`: đơn vị thời gian của `keepAliveTime` (`TimeUnit.SECONDS`...). Tham số 3 và 4 luôn đi đôi với nhau.
5. `workQueue`: hàng đợi chứa task chưa có thread chạy.
6. `threadFactory`: cách tạo thread, dùng để đặt tên, chọn daemon hay không, gắn exception handler.
7. `handler`: một `RejectedExecutionHandler`, tức chính sách xử lý khi pool quá tải và phải từ chối task.

```java
new ThreadPoolExecutor(
        2,                                   // (1) corePoolSize
        4,                                   // (2) maximumPoolSize
        60,                                  // (3) keepAliveTime
        TimeUnit.SECONDS,                    // (4) unit
        new ArrayBlockingQueue<>(100),       // (5) workQueue
        Executors.defaultThreadFactory(),    // (6) threadFactory
        new ThreadPoolExecutor.AbortPolicy() // (7) handler
);
```

Hai tham số cuối có thể bỏ qua nhờ các constructor ngắn hơn (khi đó dùng factory mặc định và `AbortPolicy`), nhưng năm tham số đầu thì luôn phải truyền. Một pool production thật, với từng tham số được chọn có chủ đích, nằm ở cuối mục này.

**Tham số `workQueue` quyết định hành vi của cả pool, và có 4 loại hay dùng.** Như các bước bên dưới sẽ cho thấy, pool chỉ tạo thêm thread vượt core khi queue **từ chối** nhận task, nên chọn loại queue nào gần như là chọn pool sẽ cư xử thế nào:

1. **`ArrayBlockingQueue(n)`**: có giới hạn, mảng cố định `n` ô. Queue đầy thì pool mới tăng thread lên max, rồi mới reject. Đây là lựa chọn mặc định nên dùng cho production.
2. **`LinkedBlockingQueue()`**: không truyền sức chứa thì gần như vô hạn (`Integer.MAX_VALUE`), nên pool không bao giờ vượt core và không bao giờ reject. Có truyền sức chứa (`new LinkedBlockingQueue<>(1000)`) thì cư xử như loại 1.
3. **`SynchronousQueue`**: sức chứa bằng 0, mỗi lần `offer` chỉ thành công khi có một thread rảnh đang chờ nhận ngay. Kết quả là task không bao giờ xếp hàng: không có thread rảnh thì tạo thread mới tới max, chạm max thì reject. Đây là queue của `newCachedThreadPool`.
4. **`PriorityBlockingQueue`**: không giới hạn, lấy task theo độ ưu tiên (task phải `Comparable` hoặc truyền `Comparator`) thay vì FIFO. Vì không giới hạn nên mang cùng rủi ro với loại 2.

**Pool cũng có vòng đời gồm 5 trạng thái.** Đây là "trạng thái" mà đoạn về số nguyên gói thông tin bên dưới nhắc tới:

1. **RUNNING**: nhận task mới và xử lý task trong queue.
2. **SHUTDOWN**: sau `shutdown()`. Không nhận task mới, nhưng vẫn chạy hết task đang chạy và task còn trong queue.
3. **STOP**: sau `shutdownNow()`. Không nhận task mới, bỏ task trong queue, interrupt các task đang chạy.
4. **TIDYING**: mọi task đã kết thúc, số worker về 0; pool sắp gọi hook `terminated()`.
5. **TERMINATED**: `terminated()` đã chạy xong; `awaitTermination` trả về.

Gọi `execute` khi pool không còn ở RUNNING thì task bị chuyển cho reject handler.

Biết tên các tham số chưa đủ; điều interviewer thật sự muốn nghe là **thứ tự** pool dùng chúng khi có task mới. (`submit` mà bạn hay dùng chỉ bọc task thành một `FutureTask` rồi gọi `execute`, nên mọi thứ dưới đây áp dụng cho cả hai.) Khi một task đến, `execute` hỏi bốn câu, lần lượt:

1. **"Đã đủ số thread core chưa?"** Nếu chưa, pool tạo một thread mới và giao luôn task này làm việc đầu tiên của nó. Lưu ý: pool tạo thread mới **kể cả khi đang có thread core khác rảnh**. Pool ưu tiên "đủ biên chế" trước đã.
2. **"Đủ core rồi, queue còn chỗ không?"** Pool gọi `offer` trên queue. `offer` là thao tác **không chặn**: còn chỗ thì thêm vào và trả `true`, hết chỗ thì trả `false` ngay. Nếu thêm được, pool kiểm tra lại hai tình huống hiếm: pool vừa bị shutdown trong tích tắc đó (thì rút task ra và reject), hoặc số worker vừa về 0 (thì tạo một worker rỗng để có người lấy task ra chạy).
3. **"Queue đầy rồi, còn được tạo thêm thread không?"** Chỉ khi `offer` thất bại mới tới bước này. Pool thử tạo thread mới, lần này so với giới hạn `maximumPoolSize`. Thread mới chạy ngay task vừa đến.
4. **"Đã chạm max rồi"** thì pool từ chối task, giao nó cho reject handler.

Có một chi tiết làm việc "hỏi" này an toàn khi nhiều thread cùng submit: pool phải theo dõi hai thông tin, trạng thái của pool (đang chạy, đang shutdown...) và số worker hiện có. Để đọc và cập nhật cả hai một cách nguyên tử bằng một CAS duy nhất, JDK gói chúng vào **một** số nguyên `AtomicInteger`: 3 bit cao chứa trạng thái, 29 bit thấp chứa số worker. Tạo worker mới nghĩa là CAS tăng phần "số worker" trong số nguyên đó (nếu chưa vượt giới hạn core hoặc max tùy câu hỏi), rồi start một thread.

**Nếu muốn nhìn bốn câu hỏi này trong mã nguồn:** mã nguồn thật của `ThreadPoolExecutor.execute`, đã bỏ dòng kiểm tra null và comment. Đây là phần để đối chiếu, không cần nhớ; các số (1)–(4) ứng với bốn câu ở trên:

```java
public void execute(Runnable command) {
    int c = ctl.get();                                  // số nguyên gói trạng thái + số worker
    if (workerCountOf(c) < corePoolSize) {              // (1) chưa đủ core
        if (addWorker(command, true))                   //     → tạo thread MỚI, task này là việc đầu tiên
            return;
        c = ctl.get();
    }
    if (isRunning(c) && workQueue.offer(command)) {     // (2) đủ core → thử đưa vào queue (không chặn)
        int recheck = ctl.get();
        if (! isRunning(recheck) && remove(command))    //     pool vừa shutdown → rút task ra, reject
            reject(command);
        else if (workerCountOf(recheck) == 0)           //     không còn worker nào → tạo một worker rỗng
            addWorker(null, false);
    }
    else if (!addWorker(command, false))                // (3) queue đầy → thử tạo thread vượt core (≤ max)
        reject(command);                                // (4) đã đạt max → reject
}
```

> 📎 **Để tra mã nguồn (không cần thuộc):** số nguyên gói trạng thái + số worker = field `ctl` (tách bằng `workerCountOf`, `isRunning`); tạo worker = `addWorker(task, core)` — tham số `true` so với core, `false` so với max; `submit` định nghĩa ở `AbstractExecutorService`.

**Ví dụ với giá trị thật.** Pool có `core = 2, max = 4, queue = ArrayBlockingQueue(2)`, ta submit 7 task chạy lâu. Bảng dưới đúng với output của demo trong repo:

| Task | Câu hỏi nào quyết định | Số thread | Queue | Giải thích |
|---|---|---|---|---|
| T1 | (1) 0 < 2 | 1 | `[]` | Tạo thread 1 chạy T1. |
| T2 | (1) 1 < 2 | 2 | `[]` | Tạo thread 2 chạy T2. |
| T3 | (2) offer ✓ | 2 | `[T3]` | Đủ core, vào queue. |
| T4 | (2) offer ✓ | 2 | `[T3, T4]` | Queue đầy (sức chứa 2). |
| T5 | (3) offer ✗, 2 < 4 | 3 | `[T3, T4]` | Tạo thread 3 chạy **ngay T5**, chen trước T3, T4. |
| T6 | (3) offer ✗, 3 < 4 | 4 | `[T3, T4]` | Tạo thread 4 chạy T6. |
| T7 | (4) offer ✗, 4 = max | 4 | `[T3, T4]` | Reject, dù T3, T4 vẫn đang chờ. |

Thứ tự **bắt đầu chạy** thực tế mà demo in ra là `T1, T2, T5, T6, T3, T4`. Có hai điểm phản trực giác. Thứ nhất, pool **xếp hàng trước, tăng thread sau**: chỉ khi queue đầy nó mới chịu tạo thêm thread. Thứ hai, T5 và T6 đến sau nhưng lại chạy trước T3, T4, vì chúng được giao thẳng cho thread mới tạo, còn T3, T4 vẫn nằm chờ trong queue.

**Điều gì xảy ra với queue không giới hạn?** `new LinkedBlockingQueue<>()` không truyền tham số có sức chứa `Integer.MAX_VALUE`, coi như vô hạn. Khi đó câu hỏi (2) **luôn** trả lời "còn chỗ", nên câu hỏi (3) không bao giờ được hỏi tới. Hệ quả nối tiếp nhau: pool không bao giờ vượt số core, `maximumPoolSize` trở nên vô nghĩa, pool không bao giờ reject, và task cứ dồn vào queue cho tới khi OOM. Đó chính là sự cố ở 6.1.

**Worker lấy việc và tự hủy thế nào.** Mỗi worker chạy một vòng lặp: làm task đầu tiên được giao, rồi lấy task tiếp theo từ queue. Chính bước "lấy task tiếp theo" quyết định thread nào sống, thread nào chết:

- Nếu số worker hiện tại lớn hơn số core (hoặc đã bật `allowCoreThreadTimeOut`), thread này chờ "có hạn": gọi `poll(keepAliveTime)` trên queue, chờ tối đa `keepAliveTime`, hết hạn mà không có việc thì nhận `null`.
- Ngược lại, thread chờ vô hạn bằng `take()` cho tới khi có task.
- Nhận được `null` (hết hạn chờ) thì ở vòng sau, nếu số worker vẫn vượt core, thread giảm số worker rồi kết thúc.

Một điểm tinh tế: không có thread nào được gắn nhãn cố định "thread core" hay "thread vượt core". Bất kỳ thread nào đi lấy việc vào lúc số worker đang lớn hơn core thì dùng `poll` có hạn, và hết hạn mà không có việc thì tự kết thúc. Nhờ vậy pool tự co về đúng số core khi rảnh.

**Nếu muốn nhìn trong mã nguồn** (trích `ThreadPoolExecutor.getTask`, rút gọn, để đối chiếu):

```java
boolean timed = allowCoreThreadTimeOut || wc > corePoolSize;   // thread vượt core thì có hạn chờ
...
Runnable r = timed ?
    workQueue.poll(keepAliveTime, TimeUnit.NANOSECONDS) :      // chờ tối đa keepAlive
    workQueue.take();                                          // thread core: chờ vô hạn
if (r != null)
    return r;
timedOut = true;            // vòng sau: nếu vẫn vượt core → giảm workerCount, trả null → thread kết thúc
```

**Bốn reject policy có sẵn.** Khi tới câu hỏi (4), handler bạn chọn quyết định số phận của task:

| Policy | Hành vi | Khi nào dùng |
|---|---|---|
| `AbortPolicy` (**mặc định**) | Ném `RejectedExecutionException` | Muốn caller biết để trả 503 hoặc retry sau |
| `CallerRunsPolicy` | Thread gọi `execute`/`submit` tự chạy task (nếu pool chưa shutdown) | **Backpressure**: caller bận chạy task nên không đổ thêm việc được |
| `DiscardPolicy` | Lặng lẽ bỏ task mới | Chỉ cho việc thật sự không quan trọng (lấy mẫu metrics) |
| `DiscardOldestPolicy` | Bỏ task cũ nhất trong queue rồi thử lại | Dữ liệu mới quan trọng hơn cũ (cập nhật giá); nguy hiểm với `PriorityBlockingQueue` |

**Backpressure** (áp lực ngược) trong dòng `CallerRunsPolicy` nghĩa là: khi pool quá tải, chính thread đang đổ việc vào bị bắt chạy task, nên nó tự chậm lại và không đổ thêm việc được nữa. Tốc độ đầu vào tự giảm theo tốc độ xử lý.

**Một pool đúng chuẩn production** trông như sau, mỗi tham số đều được chọn có chủ đích:

```java
ThreadPoolExecutor smsPool = new ThreadPoolExecutor(
        20, 40,                                        // core, max
        60, TimeUnit.SECONDS,                          // keepAlive cho thread vượt core
        new ArrayBlockingQueue<>(1_000),               // CÓ giới hạn
        Thread.ofPlatform().name("sms-", 0).factory(), // tên thread dễ đọc trong thread dump (Java 21)
        new ThreadPoolExecutor.CallerRunsPolicy());    // quá tải → backpressure
```

### 6.3. Vì sao thiết kế như vậy — trade-off

- **Vì sao xếp hàng trước, tăng thread sau?** Thread là tài nguyên đắt (stack native khoảng 1 MB, chi phí chuyển ngữ cảnh), còn một chỗ trong queue gần như miễn phí. Thiết kế này coi `corePoolSize` là kích thước "bình thường", queue để hấp thụ các đợt tăng đột biến ngắn, và thread vượt core chỉ là phương án cuối cùng khi queue đã đầy. Cái giá là task trong queue phải chờ lâu hơn trước khi pool chịu mở rộng, và queue không giới hạn vô hiệu hóa hoàn toàn `max`.

  Có phương án ngược lại. Tomcat dùng một queue riêng (tên `TaskQueue`), mà `offer` trả `false` chừng nào pool còn tạo thêm thread được. Nhờ vậy `execute` rơi vào câu hỏi (3), và Tomcat tăng thread lên max trước rồi mới xếp hàng. Bạn có thể làm tương tự, hoặc đơn giản hơn là đặt core = max kèm `allowCoreThreadTimeOut(true)`.
- **Vì sao các factory `Executors.newXxx` nguy hiểm?** Không phải vì chúng sai, mà vì chúng **giấu** các quyết định về giới hạn. Lớp `Executors` có 6 factory hay gặp; 4 dòng đầu bảng dưới là 4 loại pool "kinh điển" mà interviewer hay bắt kể tên, 2 dòng cuối là hai loại mới hơn. Mở ra xem cấu hình thật:

| Factory | Cấu hình thật | Rủi ro |
|---|---|---|
| `newFixedThreadPool(n)` | core = max = n, `LinkedBlockingQueue` không giới hạn | Queue phình tới OOM, không có tín hiệu reject |
| `newSingleThreadExecutor()` | 1 thread, queue không giới hạn | Như trên |
| `newCachedThreadPool()` | core = 0, max = `Integer.MAX_VALUE`, `SynchronousQueue`, keepAlive 60 giây | `SynchronousQueue` không có sức chứa nên mỗi task không có thread rảnh là tạo thread mới: tải đột biến tạo hàng nghìn thread |
| `newScheduledThreadPool(n)` | `DelayedWorkQueue` không giới hạn | Queue không giới hạn |
| `newWorkStealingPool()` (Java 8) | Một `ForkJoinPool` riêng, số thread = số CPU, mỗi worker một deque, work stealing | Hợp với việc chia nhỏ CPU-bound; không hợp với I/O chặn |
| `newVirtualThreadPerTaskExecutor()` (Java 21) | Không phải pool: mỗi task một virtual thread mới | Không giới hạn số việc đồng thời, phải tự giới hạn downstream (Phần 9) |

- **Pool nên có bao nhiêu thread?** Điểm khởi đầu là công thức trong *Java Concurrency in Practice*: `N_threads = N_cpu × U_cpu × (1 + W/C)`. Trong đó `U_cpu` là mức CPU bạn muốn dùng (0 tới 1), còn W/C là tỷ lệ giữa thời gian chờ (W, wait) và thời gian tính toán (C, compute) của một task.
  - Với việc CPU-bound (gần như không chờ), W/C ≈ 0 nên số thread xấp xỉ số core.
  - Với việc IO-bound: máy 8 core, mỗi task chờ 90 ms và tính 10 ms, nhắm 100% CPU, thì 8 × 1 × (1 + 90/10) = 8 × 10 = 80 thread.

  Nhưng giới hạn thật thường nằm ở **downstream**, tức hệ thống phía sau mà các thread gọi tới. Pool 200 thread gọi DB trong khi connection pool chỉ có 10 connection thì 190 thread chỉ ngồi chờ connection. Một công cụ hữu ích khác là **Little's Law**: số việc đang chạy đồng thời = throughput × latency. Muốn đạt 500 request/giây với latency 200 ms thì cần khoảng 500 × 0,2 = 100 việc chạy đồng thời. Từ con số khởi điểm đó, load test rồi chỉnh. Ngoài ra nên tách pool theo loại việc, kỹ thuật gọi là **bulkhead** (vách ngăn, như các khoang kín trong tàu thủy), để một đối tác chậm không làm cạn thread của cả hệ thống.

> 💡 Liên hệ .NET: `ThreadPool` của .NET tự điều chỉnh số thread (hill-climbing, tự bơm thêm thread khi starvation). `ThreadPoolExecutor` của Java không tự điều chỉnh: đặt bao nhiêu là bấy nhiêu, nên việc tính số thread là trách nhiệm của bạn.

### 6.4. Khi chạy thật (production): lỗi hay gặp, triệu chứng, cách phát hiện, cách sửa

**Sự cố 1: OOM vì queue không giới hạn.** Triệu chứng: heap tăng đều theo một đường thẳng, GC chạy liên tục, cuối cùng ra `OutOfMemoryError: Java heap space`; độ trễ gửi SMS tăng lên hàng chục phút. Chẩn đoán: `jcmd <pid> GC.class_histogram | head` cho thấy hàng triệu object `java.util.concurrent.LinkedBlockingQueue$Node` và `FutureTask` (hoặc lambda task); heap dump chỉ ra queue của pool là thứ đang giữ chúng. Cách sửa: queue có giới hạn, reject policy rõ ràng, timeout ở HTTP client, và metric cho `queue.size()`, `getActiveCount()` kèm cảnh báo.

**Sự cố 2: `RejectedExecutionException` lúc cao điểm.** Log thật có dạng:

```
java.util.concurrent.RejectedExecutionException: Task java.util.concurrent.FutureTask@1b6d3586[Not completed,
task = ...] rejected from java.util.concurrent.ThreadPoolExecutor@4554617c[Running, pool size = 4,
active threads = 4, queued tasks = 2, completed tasks = 0]
```

Phần trong ngoặc vuông cuối cùng là ảnh chụp trạng thái pool ngay lúc reject: `pool size = 4` (đã đủ max thread), `active threads = 4` (thread nào cũng bận), `queued tasks = 2` (queue đầy). Đây là hệ thống **đang báo quá tải đúng như thiết kế**, không phải bug. Cách xử lý: bắt exception ở biên (controller) và trả 503 kèm header `Retry-After`; hoặc dùng `CallerRunsPolicy` nếu caller chịu được chậm; hoặc tăng sức chứa dựa trên số liệu đo chứ không phải đoán.

**Sự cố 3: exception biến mất.** Triệu chứng: SMS không được gửi nhưng log sạch trơn. Nguyên nhân: task được gửi bằng `submit`, nên exception bị giữ lại bên trong `Future` mà không ai gọi `get()`. (Nếu dùng `execute` thì khác: exception làm worker chết và được `UncaughtExceptionHandler` in ra, rồi pool tạo worker mới thay thế.) Cách sửa: bọc thân task bằng `try/catch` có log, hoặc override `afterExecute`, hoặc luôn xử lý kết quả của `Future`.

### 6.5. Chuỗi follow-up interviewer hay hỏi tiếp

**Hỏi: Pool vừa tạo xong có bao nhiêu thread?**
Không có thread nào, vì thread core được tạo lười khi task đến (câu hỏi 1 của `execute`). Muốn tạo sẵn thì gọi `prestartAllCoreThreads()`.

**Hỏi: Thread core có bao giờ chết không?**
Mặc định thì không, chúng chờ `take()` vô hạn. Nếu gọi `allowCoreThreadTimeOut(true)` thì thread core cũng tự hủy sau `keepAliveTime` rảnh. Ngoài ra, thread nào ném exception từ một task chạy bằng `execute` cũng chết và được thay bằng một worker mới.

**Hỏi: `execute` khác `submit` thế nào?**
`execute(Runnable)` không trả gì; exception trong task làm worker chết và được giao cho `UncaughtExceptionHandler`. `submit` bọc task thành `FutureTask` và trả về `Future`; exception bị bắt và lưu trong `Future`, chỉ lộ ra khi bạn gọi `get()` (bọc trong `ExecutionException`).

**Hỏi: `CallerRunsPolicy` có nhược điểm gì?**
Caller thường là thread HTTP của Tomcat, nên request đó chậm thêm đúng bằng thời gian chạy task; nếu task rất lâu thì thread HTTP bị chiếm lâu. Nếu pool đã shutdown thì task bị bỏ im lặng. Thứ tự thực hiện cũng không còn là FIFO. Policy này phù hợp khi task ngắn và bạn muốn tự động giảm tốc nguồn đổ việc.

**Hỏi: `shutdown()` và `shutdownNow()` khác nhau thế nào? Tắt đúng cách ra sao?**
`shutdown()` ngừng nhận task mới, để task đang chạy và đang chờ chạy hết, và **trả về ngay** chứ không chờ. `shutdownNow()` interrupt các worker và trả về danh sách task chưa chạy; task nào không phản hồi interrupt thì vẫn chạy tiếp. Mẫu chuẩn: gọi `shutdown()`, rồi `awaitTermination(30s)`, hết hạn thì gọi `shutdownNow()` và chờ thêm. Từ Java 19 có `close()` gộp việc shutdown và chờ, dùng được với try-with-resources. Trong Spring, hãy dùng `ThreadPoolTaskExecutor` làm bean để container lo vòng đời.

**Hỏi: Muốn pool tăng thread lên max trước rồi mới xếp hàng (như Tomcat) thì làm sao?**
Viết một lớp queue con override `offer` để trả `false` khi `pool.getPoolSize() < pool.getMaximumPoolSize()`, nhờ vậy `execute` rơi vào câu hỏi (3), tạo thread. Kèm theo một reject handler thử `queue.put` lần nữa khi pool đã đạt max. Đó chính là cách Tomcat làm (queue riêng của nó tên `TaskQueue` — nói thêm được thì là điểm cộng).

**Hỏi: Có nên dùng một pool chung cho mọi việc?**
Không. Một đối tác chậm sẽ chiếm hết thread và làm treo cả những việc không liên quan. Hãy tách pool theo từng downstream (bulkhead), mỗi pool có giới hạn và metric riêng.

### 6.6. Trả lời mẫu

**Bản 30 giây.** *"`ThreadPoolExecutor` có 7 tham số: core, max, keepAlive kèm đơn vị, queue, thread factory và reject handler. Khi submit, pool hỏi lần lượt: chưa đủ core thì tạo thread mới; đủ core thì đưa vào queue; queue đầy mới tạo thêm thread tới max; chạm max thì reject. Vì pool xếp hàng trước rồi mới tăng thread, một queue không giới hạn làm max vô nghĩa và dồn task tới OOM; đó là cái bẫy của `newFixedThreadPool`. Tôi luôn dùng queue có giới hạn, đặt tên thread và chọn reject policy rõ ràng."*

**Bản 2 phút.** *"Trong `execute`, bước thứ nhất là nếu số worker nhỏ hơn core thì tạo thread mới chạy luôn task, kể cả khi đang có thread rảnh. Bước thứ hai là `offer` vào queue, không chặn. Chỉ khi `offer` thất bại mới thử tạo thread với giới hạn max, và thất bại nữa thì gọi reject handler. Ví dụ core 2, max 4, queue 2, submit 7 task: T1, T2 tạo thread; T3, T4 vào queue; T5, T6 tạo thread vượt core và chạy trước T3, T4; T7 bị reject.*

*Vì vậy với `LinkedBlockingQueue` không giới hạn, pool không bao giờ vượt core và không bao giờ reject; khi downstream chậm, heap đầy `FutureTask` rồi OOM mà không có tín hiệu nào. Thread vượt core tự hủy vì khi lấy việc, nó dùng `poll(keepAlive)` có hạn thay vì `take` vô hạn.*

*Trong thực tế tôi tạo pool tường minh: queue có giới hạn, đặt tên thread, dùng `CallerRunsPolicy` để tạo backpressure hoặc `AbortPolicy` rồi trả 503. Số thread tôi bắt đầu từ công thức N_cpu × (1 + W/C), nhưng chặn trên bởi connection pool và rate limit của downstream. Tôi tách pool theo từng downstream và theo dõi queue size, active count."*

▶ Chạy thử: [`executor/ThreadPoolSubmitFlowDemo.java`](../03-concurrency/examples/src/main/java/com/tutorial/concurrency/executor/ThreadPoolSubmitFlowDemo.java) — submit đúng 7 task vào pool core=2/max=4/queue=2, in ra RUN / QUEUE / RUN vượt core / REJECT khớp bảng trên; thử đổi queue sang `new LinkedBlockingQueue<>()` để thấy pool không bao giờ vượt 2 thread.

📖 Bản full: [Phần 2](../03-concurrency/03-executor-completablefuture.md#phần-2-threadpoolexecutor--tham-số-và-luồng-xử-lý-khi-submit), [Phần 3](../03-concurrency/03-executor-completablefuture.md#phần-3-vì-sao-không-dùng-executorsnewxxx-trong-production), [Phần 4](../03-concurrency/03-executor-completablefuture.md#phần-4-sizing-thread-pool) và [Phần 5 của file 3.3](../03-concurrency/03-executor-completablefuture.md#phần-5-shutdown-exception-giám-sát)

---

## 7. CompletableFuture

**Interviewer muốn kiểm tra gì.** Câu mở thường là *"Gọi song song 3 service rồi ghép kết quả thế nào?"*, *"`thenApply` khác `thenCompose` ra sao?"*, *"callback chạy trên thread nào?"*. Ba tầng câu trả lời:

- Tầng "dùng được": viết được một pipeline.
- Tầng "hiểu cơ chế": biết lỗi lan truyền qua pipeline ra sao, `CompletionException` từ đâu ra, và callback không có hậu tố Async chạy trên thread nào.
- Tầng "production": biết common pool có thể bị cạn, và biết `orTimeout` không dừng task thật.

### 7.1. Bài toán cụ thể

Trang chi tiết đơn hàng cần ba thứ. Đầu tiên lấy order (300 ms). Sau khi có order, lấy customer theo `order.customerId()` (200 ms) và shipping theo `order.id()` (400 ms), hai việc này chạy **song song**. Cuối cùng ghép cả ba lại. Tổng thời gian mong muốn là khoảng 300 + 400 = 700 ms, chứ không phải 300 + 200 + 400 = 900 ms nếu làm tuần tự. Thêm một yêu cầu: shipping chậm quá 500 ms thì hiển thị "đang cập nhật" thay vì làm hỏng cả trang.

`Future` cổ điển không làm được điều này một cách gọn gàng: nó chỉ có `get()` (chặn thread để chờ) và `isDone()`, không có callback, không nối chuỗi, không gộp được nhiều future. **`CompletableFuture`** (viết tắt CF, Java 8) cho phép bạn mô tả cả pipeline ngay từ đầu, rồi thư viện tự chạy bước sau khi bước trước xong.

> 💡 Liên hệ .NET: CF gần nhất với `Task<T>`, nhưng Java không có `async/await` nên bạn nối các bước bằng callback như `thenApply`, `thenCompose`...

### 7.2. Bên trong hoạt động thế nào — đi từng bước

Phần này trả lời bốn câu theo thứ tự: viết pipeline thế nào, callback chạy trên thread nào, lỗi đi qua pipeline ra sao, và vì sao timeout không dừng được task.

**Cần nhớ:** `supplyAsync` / `runAsync`, `thenApply` / `thenAccept` / `thenRun`, `thenCompose` / `thenCombine`, 3 biến thể (thường / `Async` / `Async` + executor), `exceptionally` / `handle` / `whenComplete`, `CompletionException`, common pool (`ForkJoinPool.commonPool()`), `orTimeout` không dừng task thật.

**Bước 1: viết pipeline cho bài toán 7.1.** Comment cuối mỗi dòng ghi mốc thời gian dự kiến:

```java
ExecutorService ioPool = ...;  // pool riêng cho I/O, có giới hạn

CompletableFuture<Order> orderF =
        CompletableFuture.supplyAsync(() -> orderClient.get(id), ioPool);           // 0 → 300 ms

CompletableFuture<Customer> customerF = orderF.thenCompose(o ->                      // bước sau CŨNG async → thenCompose
        CompletableFuture.supplyAsync(() -> customerClient.get(o.customerId()), ioPool)); // 300 → 500 ms

CompletableFuture<Shipping> shippingF = orderF
        .thenApplyAsync(o -> shippingClient.get(o.id()), ioPool)                     // 300 → 700 ms
        .completeOnTimeout(Shipping.UNKNOWN, 500, TimeUnit.MILLISECONDS);           // chậm thì degrade

OrderPage page = customerF
        .thenCombine(shippingF, (c, s) -> new OrderPage(orderF.join(), c, s))       // chờ cả hai, không chặn thread
        .orTimeout(2, TimeUnit.SECONDS)
        .join();
```

Các method trong pipeline này đóng vai trò khác nhau:

- **`thenApply`** giống `map`: nhận kết quả của bước trước và biến đổi đồng bộ thành giá trị khác.
- **`thenCompose`** giống `flatMap`: dùng khi hàm của bạn **cũng trả về một CF** (bước sau cũng bất đồng bộ). Nếu dùng `thenApply` ở chỗ lấy customer, bạn sẽ nhận về `CF<CF<Customer>>`, một future lồng trong future. `thenCompose` "làm phẳng" nó thành `CF<Customer>`.
- **`thenCombine`** gộp hai CF độc lập: khi cả hai xong, nó gọi hàm của bạn với hai kết quả. Ở đây customer và shipping đều phụ thuộc order nhưng độc lập với nhau, nên chúng chạy song song và được gộp ở cuối.
- **`allOf(...)`** (không dùng ở đây) hoàn thành khi tất cả CF xong, nhưng trả về `CF<Void>`, nên sau đó bạn phải `join()` từng cái để lấy kết quả.

Một chi tiết dễ khiến người đọc lo: gọi `orderF.join()` bên trong lambda của `thenCombine` có chặn thread không? Không, vì `customerF` và `shippingF` đều phụ thuộc vào `orderF`, nên khi lambda này chạy thì `orderF` chắc chắn đã xong và `join()` trả về ngay.

**Bức tranh đầy đủ: API của CF chia thành 4 nhóm.** Pipeline trên chỉ dùng vài method; khi phỏng vấn bạn sẽ được hỏi về những method còn lại, nên hãy nhớ theo nhóm thay vì nhớ từng tên:

1. **Tạo CF (có 4 cách)**: `supplyAsync(supplier)` chạy một việc **có** kết quả; `runAsync(runnable)` chạy một việc **không** có kết quả (`CF<Void>`); `completedFuture(value)` tạo một CF đã xong sẵn (hay dùng trong test hoặc cache hit); và `new CompletableFuture<>()` rồi tự gọi `complete(v)` / `completeExceptionally(ex)` khi có kết quả, dùng để bọc một API callback cũ thành CF.

   ```java
   CompletableFuture<Order> a = CompletableFuture.supplyAsync(() -> load(id), ioPool);
   CompletableFuture<Void>  b = CompletableFuture.runAsync(() -> audit(id), ioPool);
   CompletableFuture<Order> c = CompletableFuture.completedFuture(cachedOrder);
   CompletableFuture<Order> d = new CompletableFuture<>();
   legacyClient.fetch(id, order -> d.complete(order), err -> d.completeExceptionally(err));
   ```

2. **Nối tiếp một bước (3 method, khác nhau ở đầu vào và đầu ra)**: `thenApply(fn)` nhận kết quả và **trả về** giá trị mới (như `map`); `thenAccept(consumer)` nhận kết quả nhưng **không trả** gì, dùng cho bước cuối như lưu hay gửi đi; `thenRun(runnable)` **không nhận cũng không trả**, chỉ cần biết bước trước đã xong. Cộng thêm `thenCompose(fn)` khi hàm của bạn trả về một CF khác (như `flatMap`).

   ```java
   orderF.thenApply(Order::total)              // CF<BigDecimal>: nhận Order, trả số tiền
         .thenAccept(t -> log.info("total={}", t))  // CF<Void>: nhận số tiền, không trả gì
         .thenRun(() -> metrics.increment());       // CF<Void>: không nhận gì
   ```

3. **Gộp nhiều CF**: `thenCombine` (hai CF, cần cả hai kết quả), `allOf` (chờ tất cả), `anyOf` (lấy cái xong đầu tiên), cùng các biến thể ít gặp `thenAcceptBoth`, `applyToEither`.
4. **Xử lý lỗi (3 method)**: `exceptionally`, `handle`, `whenComplete`; bước 3 bên dưới so sánh chi tiết.

Thêm một quy tắc đặt tên áp dụng cho mọi method nối tiếp: mỗi method có **3 biến thể**. Ví dụ với `thenApply`: `thenApply(fn)` (chạy trên thread "tiện tay", bước 2 sẽ giải thích là thread nào), `thenApplyAsync(fn)` (chạy trên executor mặc định) và `thenApplyAsync(fn, executor)` (chạy trên executor bạn chỉ định). Cùng quy tắc đó áp dụng cho `thenAccept`, `thenRun`, `thenCompose`, `thenCombine`, `handle`, `whenComplete`.

**Bước 2: callback chạy trên thread nào?** Câu này hay bị hỏi vì câu trả lời phụ thuộc vào **thời điểm** bạn đăng ký callback. Kết quả chạy thử trên JDK 26:

| Biến thể | Thread chạy callback | Kết quả chạy thử |
|---|---|---|
| `thenApply(fn)` khi CF **đã xong** lúc đăng ký | Thread đang gọi `thenApply` | `A (đã xong) chạy trên main` |
| `thenApply(fn)` khi CF **chưa xong** | Thread hoàn thành CF (thread gọi `complete`) | `B (chưa xong) chạy trên io-...` (thread của pool chạy `supplyAsync`) |
| `supplyAsync(fn)` / `thenApplyAsync(fn)` không truyền executor | Executor mặc định: `ForkJoinPool.commonPool()` | `supplyAsync mặc định: ForkJoinPool.commonPool-worker-1` |
| `thenApplyAsync(fn, executor)` | `executor` chỉ định | |

Hai dòng đầu là chỗ dễ nhầm. Với bản không Async, CF không đưa callback đi đâu cả; nó chỉ ghi callback vào danh sách. Ai là người "hoàn thành" CF thì người đó chạy luôn các callback đang chờ. Nếu lúc đăng ký mà CF đã xong rồi, thì không cần chờ ai, thread đang đăng ký chạy luôn. Sơ đồ cho trường hợp CF chưa xong:

```
 Thread main                               Thread io-1
 ─────────────────────────────────────     ──────────────────────────────────────
 cf = supplyAsync(fetch, ioPool)   ──────▶ bắt đầu fetch() (300 ms)
 cf.thenApply(parse) → chỉ ĐĂNG KÝ
 (main đi làm việc khác)                   fetch() xong → complete(result)
                                           → chạy luôn parse(result) TRÊN io-1
```

Hệ quả thực tế: nếu CF được hoàn thành bởi thread event loop của một HTTP client bất đồng bộ (như Netty), một `thenApply` có gọi DB sẽ chạy ngay trên event loop đó, chặn nó lại và làm treo mọi request khác đang dùng chung event loop.

> ⚠️ Phụ thuộc phiên bản: trên **JDK 21**, nếu `ForkJoinPool.getCommonPoolParallelism() < 2` (container 1–2 CPU, vì parallelism = số CPU − 1), CF không dùng common pool mà dùng một executor nội bộ tạo **mỗi task một thread mới**. JDK 26 đã đổi: luôn dùng common pool và chỉ ép parallelism lên 2 khi nó bằng 0. Dù phiên bản nào, kết luận giống nhau: đừng để I/O chạy trên executor mặc định.

> 📎 **Để tra mã nguồn (không cần thuộc):** executor mặc định của CF là field `ASYNC_POOL`; JDK 21 dùng `ThreadPerTaskExecutor` khi parallelism < 2, JDK 26 dùng `ForkJoinPool.asyncCommonPool()`.

**Bước 3: lỗi lan truyền qua pipeline thế nào?** Xét một pipeline nhỏ có lỗi ngay ở bước đầu (đã chạy thử):

```java
CompletableFuture<Integer> cf = CompletableFuture
        .<Integer>supplyAsync(() -> { throw new IllegalStateException("boom"); })
        .thenApply(x -> x + 1)                       // KHÔNG chạy
        .exceptionally(ex -> {                       // ex là CompletionException, cause = IllegalStateException("boom")
            log.warn("Lỗi: {}", ex.getCause().getMessage());
            return -1;
        });
cf.join();                                           // -1
```

Đi qua từng stage (mỗi bước trong pipeline là một stage):

| Stage | Trạng thái nhận vào | Hành động | Trạng thái ra |
|---|---|---|---|
| `supplyAsync` | | Ném `IllegalStateException` | Hoàn thành **bằng lỗi** (lưu một object bọc `CompletionException`, bên trong là lỗi gốc) |
| `thenApply` | Lỗi | Hàm **bị bỏ qua**, lỗi chuyển tiếp nguyên vẹn | Lỗi |
| `exceptionally` | Lỗi | Hàm chạy, nhận `CompletionException` | Hoàn thành **bình thường** với `-1` |
| `join()` | Giá trị | Trả `-1` | |

Đọc bảng như đọc một khối `try/catch`. Khi `supplyAsync` ném lỗi, CF không lưu giá trị mà lưu một object bọc lỗi ("kết quả thay thế"). Các stage thường như `thenApply` thấy đầu vào là lỗi thì không chạy hàm, chỉ chuyển lỗi đi tiếp, giống như các dòng code sau chỗ `throw` bị bỏ qua. Tới `exceptionally`, đóng vai `catch`, hàm mới được chạy và trả về giá trị thay thế, nên từ đó pipeline trở lại bình thường. Lưu ý lỗi bạn nhận trong `exceptionally` là `CompletionException` bọc lỗi gốc, nên phải gọi `getCause()` mới thấy `IllegalStateException`.

> 📎 **Để tra mã nguồn (không cần thuộc):** object bọc lỗi trong CF = `CompletableFuture.AltResult`.

CF có ba cách xử lý lỗi, khác nhau ở chỗ khi nào chạy và có đổi kết quả không:

| Method | Khi nào chạy | Đổi kết quả? | Giống |
|---|---|---|---|
| `exceptionally(ex -> v)` | Chỉ khi lỗi | Có, trả giá trị thay thế | `catch` |
| `handle((r, ex) -> v)` | Luôn chạy | Có | `catch` kèm xử lý nhánh thành công |
| `whenComplete((r, ex) -> {})` | Luôn chạy | Không, lỗi vẫn lan tiếp | `finally` |

Khi lấy kết quả cuối, `join()` ném `CompletionException` (unchecked), còn `get()` ném `ExecutionException` (checked). Cả hai đều bọc lỗi gốc, nên luôn `getCause()` trước khi kiểm tra kiểu, ví dụ trước khi viết `instanceof TimeoutException`.

**Bước 4: timeout không hủy task thật.** Đây là điều nhiều người không ngờ. Thử nghiệm: một task ngủ 1 giây, gắn `orTimeout(200 ms)`. Kết quả chạy thật: sau 200 ms, `join()` ném `CompletionException` với cause là `TimeoutException`, đúng như mong đợi. Nhưng dòng log "task gốc VẪN chạy xong lúc ~1s" vẫn được in ra từ thread của pool. Timeline:

```
 Thread main                                Thread io-2
 ───────────────────────────────────────    ───────────────────────────────────────
 cf = supplyAsync(slowCall, ioPool)   ───▶  bắt đầu gọi HTTP (1 giây)
 cf.orTimeout(200 ms)
 (200 ms) cf hoàn thành bằng TimeoutException
 → người gọi nhận lỗi, đi tiếp               vẫn chờ HTTP... (thread bị chiếm thêm 800 ms)
                                            HTTP trả về → kết quả bị vứt bỏ
```

Điều `orTimeout` làm chỉ là đánh dấu CF "xong bằng lỗi timeout" để người gọi không phải chờ nữa. Nó không động gì tới thread `io-2`, nên thread đó vẫn bị chiếm cho tới khi lời gọi HTTP tự kết thúc. `cancel(true)` cũng vậy: Javadoc của CF nói rõ tham số `mayInterruptIfRunning` *"has no effect in this implementation because interrupts are not used to control processing"* (không có tác dụng gì, vì CF không dùng interrupt để điều khiển việc xử lý).

### 7.3. Vì sao thiết kế như vậy — trade-off

- **Vì sao callback không Async chạy luôn trên thread hoàn thành?** Để tránh một lần chuyển thread (đưa vào queue, đánh thức worker) cho những bước nhẹ như map dữ liệu; đây là một tối ưu hiệu năng. Cái giá là bạn không kiểm soát được thread nào sẽ chạy callback. Quy tắc: bước nhẹ, thuần tính toán thì dùng bản không Async; bước có I/O hoặc nặng thì dùng bản `*Async(fn, executor)`.
- **Vì sao mặc định là common pool?** Vì tiện: viết ví dụ đơn giản không cần tạo pool. Nhưng common pool được thiết kế cho việc tính toán CPU-bound (parallel stream, fork/join), chỉ có số thread xấp xỉ số core trừ một, và dùng chung cho toàn JVM. Đặt I/O chặn vào đó sẽ làm cạn pool, kéo chậm mọi parallel stream và mọi CF khác. Với I/O, hãy luôn truyền executor riêng (hoặc executor virtual thread trên Java 21).
- **Vì sao hủy không dừng được task?** CF tách "kết quả" khỏi "việc tính ra kết quả": bất kỳ ai cũng có thể gọi `complete` lên một CF, và CF không biết thread nào đang tính nó, nên không có gì để interrupt. Cái giá là hủy chỉ là hủy "lời hứa". Muốn giải phóng tài nguyên thật thì phải đặt timeout ở chính tầng tài nguyên: connect/read timeout của HTTP client, query timeout của JDBC.
- **Vì sao lỗi bị bọc trong `CompletionException`?** Để một stage phụ thuộc phân biệt được lỗi phát sinh ở chính nó với lỗi lan từ stage trước, và để `join()` ném được exception unchecked. Cái giá là bạn phải unwrap.

> 💡 Liên hệ .NET: `CancellationToken` của .NET được truyền xuyên suốt tới tầng I/O nên hủy là hủy thật. CF không có mô hình hủy chuẩn như vậy; nói rõ điểm này khi phỏng vấn là một điểm cộng.

### 7.4. Khi chạy thật (production): lỗi hay gặp, triệu chứng, cách phát hiện, cách sửa

**Sự cố 1: common pool bị cạn.** Triệu chứng: sau khi ai đó thêm `supplyAsync(() -> restTemplate.get(...))` mà không truyền executor, mọi API dùng parallel stream hoặc CF khác đều chậm hẳn. Thread dump cho thấy toàn bộ `ForkJoinPool.commonPool-worker-*` đều `RUNNABLE` trong `socketRead`/`SocketInputStream.read` hoặc `WAITING` chờ HTTP. Cách sửa: truyền executor riêng có giới hạn cho mọi việc I/O, và thêm quy tắc review "cấm `*Async` không có executor".

**Sự cố 2: đã timeout nhưng thread vẫn bị chiếm.** Triệu chứng: API trả lỗi timeout sau 2 giây đúng như cấu hình, nhưng pool `ioPool` vẫn đầy và queue vẫn tăng, vì các lời gọi HTTP chậm vẫn chạy ngầm (bước 4). Cách sửa: đặt `connectTimeout`/`readTimeout` cho HTTP client nhỏ hơn timeout của pipeline; còn `orTimeout` chỉ để bảo vệ người gọi.

**Sự cố 3: lỗi biến mất và mất context.** Triệu chứng: `runAsync(this::sendEmail)` thỉnh thoảng không gửi được mà không có dòng log nào; còn log của các task async thì không có `traceId`. Có hai nguyên nhân. Một là không ai `join` CF đó và cũng không có stage xử lý lỗi, nên lỗi nằm im trong CF. Hai là thread của pool không mang theo các `ThreadLocal` của thread gọi (MDC, `SecurityContext`). Cách sửa: luôn gắn `whenComplete`/`exceptionally` có log; và truyền context bằng một executor có decorator (Spring `TaskDecorator`, Micrometer context propagation).

### 7.5. Chuỗi follow-up interviewer hay hỏi tiếp

**Hỏi: `allOf` và `anyOf` khác nhau thế nào? Có bẫy gì?**
`allOf` hoàn thành khi tất cả xong và trả `CF<Void>`, nên phải `join()` từng future để lấy kết quả. Nếu một future lỗi thì `allOf` cũng hoàn thành bằng lỗi, nhưng **chỉ sau khi tất cả đã xong** chứ không dừng sớm. `anyOf` hoàn thành theo future xong đầu tiên, **kể cả khi future đó xong bằng lỗi**, và trả `CF<Object>` nên mất thông tin kiểu.

**Hỏi: `orTimeout` khác `completeOnTimeout` thế nào?**
Cả hai có từ Java 9. `orTimeout` hoàn thành CF bằng `TimeoutException` nếu chưa xong trong hạn. `completeOnTimeout(value, ...)` hoàn thành bằng một giá trị mặc định, dùng để giảm chất lượng một cách êm (degrade) như ví dụ shipping. Cả hai đều không dừng task gốc.

**Hỏi: Gọi `join()` bên trong một stage có vấn đề gì?**
Nó chặn thread của pool. Nếu future được `join` lại cần chính pool đó để chạy, và mọi thread của pool đều đang `join`, thì không ai chạy nó: đó là thread-starvation deadlock (Phần 5). Hãy dùng `thenCombine`/`thenCompose` để mô tả quan hệ phụ thuộc mà không chặn thread.

**Hỏi: `handle` và `whenComplete` khác nhau ở đâu?**
`handle` trả về giá trị mới, nên có thể "nuốt" lỗi và phục hồi. `whenComplete` chỉ quan sát (để log, ghi metric), kết quả hoặc lỗi gốc đi tiếp nguyên vẹn. Có một ngoại lệ: nếu chính hàm trong `whenComplete` ném exception trong khi stage trước thành công, thì exception đó trở thành lỗi của stage.

**Hỏi: `CompletableFuture` hay virtual thread cho bài toán gọi song song nhiều nơi?**
Trên Java 21, với I/O chặn thông thường, virtual thread cho code tuần tự dễ đọc hơn: mỗi lời gọi chạy trong một virtual thread, và bạn dùng `Future.get()` bình thường. CF vẫn hữu ích khi cần kết hợp phức tạp (`thenCombine`, `anyOf`, timeout riêng cho từng nhánh) hoặc khi làm việc với API vốn đã trả về CF (HTTP client bất đồng bộ). Hai thứ kết hợp được với nhau: truyền `Executors.newVirtualThreadPerTaskExecutor()` làm executor cho CF.

**Hỏi: Làm sao dừng thật một task CF?**
Có ba cách. Task tự kiểm tra một cờ hủy, hoặc `isCancelled()` của CF, ở những điểm hợp lý. Hoặc dùng `executor.submit` để lấy `Future` rồi gọi `cancel(true)`; với `FutureTask` thì lệnh này interrupt thread thật. Hoặc tốt nhất là đặt timeout ở tầng client để I/O tự kết thúc.

### 7.6. Trả lời mẫu

**Bản 30 giây.** *"`CompletableFuture` mô tả một pipeline bất đồng bộ: `thenApply` giống map, `thenCompose` giống flatMap khi bước sau cũng async, `thenCombine` gộp hai future chạy song song, `allOf` chờ tất cả. Lỗi khiến các stage thường bị bỏ qua cho tới `exceptionally` hoặc `handle`, và bị bọc trong `CompletionException`. Các method Async mặc định chạy trên common pool dùng chung toàn JVM, nên với I/O tôi luôn truyền executor riêng. Và tôi nhớ rằng `orTimeout` hay `cancel` không dừng task thật."*

**Bản 2 phút.** *"Lấy ví dụ trang đơn hàng: `supplyAsync` lấy order trên một pool I/O riêng, `thenCompose` lấy customer, `thenApplyAsync` lấy shipping kèm `completeOnTimeout` để degrade, `thenCombine` ghép kết quả, và `orTimeout` bảo vệ tổng thể.*

*Về thread: callback không Async chạy ngay trên thread đang gọi nếu CF đã xong; nếu chưa xong thì chạy trên thread hoàn thành CF, mà đó có thể là event loop của HTTP client, nên không được chặn. Bản Async không truyền executor chạy trên common pool, vốn dành cho tính toán và chỉ có khoảng số core trừ một thread, nên đặt I/O vào đó làm cạn pool của cả JVM; trên JDK 21 với container ít CPU thì còn có thể tạo mỗi task một thread mới.*

*Về lỗi: một stage lỗi khiến các stage thường phía sau bị bỏ qua, `exceptionally` nhận `CompletionException` cần unwrap, còn `whenComplete` chỉ quan sát. Về hủy: CF không biết ai đang tính nó, nên `cancel` và `orTimeout` chỉ hoàn thành lời hứa, task vẫn chạy và chiếm thread. Vì vậy tôi luôn đặt timeout ở HTTP client và JDBC."*

▶ Chạy thử: [`executor/CompletableFutureDemo.java`](../03-concurrency/examples/src/main/java/com/tutorial/concurrency/executor/CompletableFutureDemo.java) — xem `supplyAsync` rơi vào commonPool, các phép `thenCompose`/`thenCombine`/`allOf`, xử lý lỗi và callback chạy ở thread nào.

📖 Bản full: [Phần 8 của file 3.3](../03-concurrency/03-executor-completablefuture.md#phần-8-completablefuture-chuyên-sâu)

---

## 8. ConcurrentHashMap

**Interviewer muốn kiểm tra gì.** Câu mở thường là *"`ConcurrentHashMap` Java 8 khác Java 7 thế nào? `put` hoạt động ra sao?"*, hoặc *"vì sao CHM cấm null?"*. Ba tầng câu trả lời:

- Tầng "dùng được": biết CHM thread-safe còn `HashMap` thì không.
- Tầng "hiểu cơ chế": mô tả được việc chèn vào bin rỗng bằng CAS, khóa `synchronized` trên node đầu của bin, resize có nhiều thread cùng giúp, `get` không khóa, và `size` được đếm theo kiểu `LongAdder`.
- Tầng "production": biết thao tác ghép (đọc rồi ghi) vẫn không nguyên tử, và biết cái bẫy của `computeIfAbsent`.

### 8.1. Bài toán cụ thể

Hệ thống cần đếm số lệnh theo từng mã chứng khoán, và bộ đếm này được 16 thread khớp lệnh cùng cập nhật:

```java
Map<String, Integer> counts = new ConcurrentHashMap<>();
counts.put(symbol, counts.getOrDefault(symbol, 0) + 1);      // mỗi lệnh khớp
```

Cuối ngày, tổng số lệnh theo mã lại ít hơn tổng số lệnh thật. Team đã đổi từ `HashMap` sang CHM rồi mà vẫn sai. Còn nếu dùng `HashMap` thì còn tệ hơn: hai thread cùng `put` vào một bin rỗng có thể ghi đè mất node của nhau; và trên Java 7, hai thread cùng resize có thể tạo ra một vòng lặp trong linked list, khiến `get()` lặp vô hạn và đẩy CPU lên 100%.

### 8.2. Bên trong hoạt động thế nào — đi từng bước

Để hiểu vì sao CHM nhanh mà vẫn an toàn, ta xem nó cất dữ liệu ra sao, rồi đi theo `put` qua từng nhánh, sau đó tới `get`, resize và cách đếm `size`.

**Cần nhớ:** bin, bin rỗng thì CAS còn bin có dữ liệu thì `synchronized` trên node đầu bin, `get` không khóa nhờ volatile, resize có nhiều thread cùng giúp, 5 method nguyên tử cho thao tác ghép (`putIfAbsent`, `computeIfAbsent`, `computeIfPresent`, `compute`, `merge`), cấm `null`.

**Cấu trúc: một mảng các "bin".** Giống `HashMap`, CHM là một mảng; mỗi ô của mảng gọi là một **bin** (ngăn). Key được băm ra một chỉ số để biết nó thuộc bin nào. Mỗi bin có thể rỗng, chứa một node, chứa một danh sách node (khi nhiều key rơi vào cùng bin, gọi là va chạm), hoặc chứa một cây khi danh sách quá dài. Sơ đồ dưới cho thấy các dạng bin có thể gặp:

```
ConcurrentHashMap (Java 8+)
 mảng bin (volatile)                 (mặc định 16 bin, resize khi đạt 75%: ngưỡng 12)
   [0]  Node("Aa") → Node("BB")      linked list (bin có va chạm)
   [4]  Node("VNM")
   [11] null                         bin rỗng
   [x]  gốc của cây đỏ-đen           khi bin ≥ 8 node và table ≥ 64
   [y]  node chuyển tiếp (hash âm)   bin đã chuyển sang table mới khi resize
 biến điều khiển (volatile)          âm = đang khởi tạo/resize; dương = ngưỡng resize kế tiếp
 ô đếm gốc + mảng ô đếm phụ          đếm size theo ý tưởng LongAdder
```

Ngoài các bin chứa dữ liệu, có hai loại node đặc biệt cần biết:

- **Gốc cây**: khi một bin có quá nhiều node, danh sách được chuyển thành cây đỏ-đen để tìm kiếm nhanh hơn. Bin lúc đó chứa một node đặc biệt đại diện cho cả cây.
- **Node chuyển tiếp** (forwarding node): trong lúc resize, bin nào đã được chép sang table mới thì được thay bằng node này, như một tấm biển "đã chuyển nhà, sang table mới mà tìm".

Hai loại node đặc biệt này có hash **âm**, còn node thường luôn có hash không âm. Nhờ đó chỉ cần nhìn dấu của hash là biết node thường hay node đặc biệt.

Cuối cùng là một biến điều khiển: số âm nghĩa là đang có thread khởi tạo hoặc resize table, số dương là ngưỡng mà khi số phần tử vượt qua thì phải resize.

**`put` đi qua những nhánh nào.** Trước hết CHM **trộn hash**: chỉ số bin được tính bằng `(n - 1) & hash`, tức chỉ dùng vài **bit thấp** của hash (table 16 bin thì chỉ dùng 4 bit thấp). Nếu hai hashCode chỉ khác nhau ở bit cao, chúng sẽ luôn rơi vào cùng một bin. Vì vậy CHM tính `h ^ (h >>> 16)`: lấy 16 bit cao trộn (XOR) xuống 16 bit thấp, để bit cao cũng ảnh hưởng tới việc chọn bin. Nó cũng xóa bit dấu, để hash của node thường luôn không âm (giá trị âm dành cho node đặc biệt như đã nói).

Sau đó `put` chạy trong một vòng lặp vô hạn, mỗi vòng xét trạng thái của bin và đi vào đúng một nhánh. Một số nhánh (như đi giúp resize) xong thì quay lại vòng sau để thử lại:

- **(a) Table chưa có:** tạo table lần đầu. CHM cũng khởi tạo lười như `ArrayList`.
- **(b) Bin rỗng:** đọc bin bằng một lần đọc volatile (nên thấy được giá trị mới nhất). Nếu bin là `null`, dùng một lệnh CAS: "nếu bin vẫn là `null` thì đặt node mới vào". Thành công là xong, **không cần khóa gì**. Comment gốc của JDK nói đúng điều này: *"no lock when adding to empty bin"*. Nếu CAS thất bại, nghĩa là thread khác vừa đặt node vào bin đó, vòng lặp chạy lại và lần này sẽ rơi vào nhánh khác.
- **(c) Bin là node chuyển tiếp:** table đang được resize. Thay vì đứng chờ, thread này **đi giúp** chép dữ liệu sang table mới, rồi thử lại trên table mới.
- **(d) Đường tắt cho `putIfAbsent`:** nếu chỉ cần "thêm khi chưa có" và node đầu bin chính là key cần tìm, trả về giá trị hiện có mà không cần khóa.
- **(e) Bin đã có dữ liệu:** lúc này mới khóa, và chỉ khóa **node đầu tiên của bin** bằng `synchronized`. Các bin khác vẫn hoàn toàn tự do. Ngay sau khi lấy được khóa, code kiểm tra lại node đầu bin có còn là node vừa khóa không, vì trong lúc chờ khóa, bin có thể đã bị thread khác thay đổi (ví dụ đã bị chuyển đi khi resize). Nếu vẫn đúng thì mới duyệt danh sách (trùng key thì thay value, hết danh sách thì nối node mới vào cuối) hoặc chèn vào cây. Nếu gặp một node "giữ chỗ" (đặt vào trong lúc `computeIfAbsent` đang chạy) thì nghĩa là có cập nhật đệ quy, ném `IllegalStateException` (xem sự cố 2 ở 8.4).
- **Sau khi chèn vào list:** nếu bin đã dài từ 8 node thì chuyển thành cây; nhưng nếu table còn nhỏ hơn 64 bin, nó resize table thay vì chuyển thành cây.
- **(f) Cuối cùng:** tăng bộ đếm số phần tử và kiểm tra xem đã vượt ngưỡng cần resize chưa.

**Nếu muốn nhìn các nhánh này trong mã nguồn:** mã nguồn thật của JDK (đã rút gọn phần duyệt list/tree). Đây là phần để đối chiếu, không cần nhớ; các chữ (a)–(f) ứng với các nhánh ở trên:

```java
static final int spread(int h) {
    return (h ^ (h >>> 16)) & HASH_BITS;        // trộn hash; HASH_BITS = 0x7fffffff: bit dấu luôn 0
}

final V putVal(K key, V value, boolean onlyIfAbsent) {
    if (key == null || value == null) throw new NullPointerException();
    int hash = spread(key.hashCode());
    int binCount = 0;
    for (Node<K,V>[] tab = table;;) {
        Node<K,V> f; int n, i, fh; K fk; V fv;
        if (tab == null || (n = tab.length) == 0)
            tab = initTable();                                       // (a) khởi tạo lười
        else if ((f = tabAt(tab, i = (n - 1) & hash)) == null) {
            if (casTabAt(tab, i, null, new Node<K,V>(hash, key, value)))
                break;                   // no lock when adding to empty bin   ← (b) CAS
        }
        else if ((fh = f.hash) == MOVED)
            tab = helpTransfer(tab, f);                              // (c) đang resize → đi giúp
        else if (onlyIfAbsent // check first node without acquiring lock
                 && fh == hash
                 && ((fk = f.key) == key || (fk != null && key.equals(fk)))
                 && (fv = f.val) != null)
            return fv;                                               // (d) putIfAbsent đường tắt
        else {
            V oldVal = null;
            synchronized (f) {                                       // (e) khóa CHỈ node đầu của bin
                if (tabAt(tab, i) == f) {                            //     kiểm tra lại: bin có thể đã đổi
                    if (fh >= 0) { /* duyệt list: trùng key → thay value; hết list → nối node mới */ }
                    else if (f instanceof TreeBin) { /* chèn vào cây */ }
                    else if (f instanceof ReservationNode)           //     node "giữ chỗ" của computeIfAbsent
                        throw new IllegalStateException("Recursive update");
                }
            }
            if (binCount != 0) {
                if (binCount >= TREEIFY_THRESHOLD)                   // 8
                    treeifyBin(tab, i);                              // table < 64 thì resize thay vì treeify
                if (oldVal != null)
                    return oldVal;
                break;
            }
        }
    }
    addCount(1L, binCount);                                          // (f) đếm size, kiểm tra cần resize
    return null;
}
```

> 📎 **Để tra mã nguồn (không cần thuộc):** trộn hash = `spread`; mảng bin = field `table`; đọc/CAS bin = `tabAt`/`casTabAt`; gốc cây = `TreeBin`; node chuyển tiếp = `ForwardingNode` (hash = hằng `MOVED`); node giữ chỗ = `ReservationNode`; biến điều khiển = `sizeCtl`; đi giúp resize = `helpTransfer`; ngưỡng cây = `TREEIFY_THRESHOLD` → `treeifyBin`; đếm = `addCount`.

**Chạy thử với giá trị thật.** Table có 16 bin, nên chỉ số bin = (hash sau khi trộn) `& 15`. Các con số dưới đây đã được tính bằng một chương trình Java:

| Key | `hashCode()` | Hash sau khi trộn | Bin | Nhánh | Giải thích |
|---|---|---|---|---|---|
| `"VNM"` | 85141 | 85140 | 4 | (b) CAS | Bin rỗng: một lệnh CAS, không khóa. |
| `"FPT"` | 69834 | 69835 | 11 | (b) CAS | Bin khác, rỗng: chạy song song hoàn toàn với `"VNM"`. |
| `"Aa"` | 2112 | 2112 | 0 | (b) CAS | Bin 0 rỗng. |
| `"BB"` | 2112 | 2112 | 0 | (e) `synchronized` | Trùng hashCode với `"Aa"` (2112): bin 0 đã có node, khóa node `"Aa"` rồi nối `"BB"` vào cuối list. |

Ở hai dòng `"VNM"` và `"FPT"`, phép trộn làm đổi giá trị vì hai hash này lớn hơn 65535, nên `h >>> 16` bằng 1, và XOR với 1 làm đổi bit thấp nhất (85141 thành 85140, 69834 thành 69835). Với `"Aa"` và `"BB"`, hash nhỏ hơn 65536 nên `h >>> 16` bằng 0 và hash giữ nguyên.

Bây giờ cho ba thread chạy cùng lúc để thấy hai thread chỉ phải chờ nhau khi đụng cùng một bin:

| Thời điểm | Thread A: `put("Aa")` lần hai | Thread B: `put("FPT")` | Thread C: `put("BB")` | Giải thích |
|---|---|---|---|---|
| t1 | bin 0 có dữ liệu → `synchronized(nodeAa)` ✓ | bin 11 rỗng → CAS ✓, xong | bin 0 → `synchronized(nodeAa)` → chờ | A và B không đụng nhau. |
| t2 | thay value, nhả khóa | | lấy khóa, nối node, nhả | Chỉ A và C (cùng bin) phải chờ nhau. |

**`get` hoàn toàn không khóa.** `get` trộn hash, đọc bin bằng một lần đọc volatile, rồi so node đầu với key cần tìm. Nếu node đầu có hash âm, tức là gốc cây hoặc node chuyển tiếp, nó nhờ chính node đặc biệt đó tự tìm (trong cây, hoặc trong table mới). Nếu không, nó duyệt theo danh sách. Vì giá trị và con trỏ "node kế tiếp" của mỗi node đều là field `volatile`, `get` luôn thấy được cập nhật mới nhất mà không cần lock.

**Resize có nhiều thread cùng làm.** Khi số phần tử vượt ngưỡng, CHM tạo một table mới gấp đôi và chép dữ liệu sang. Thay vì để một thread làm hết, công việc được chia thành từng đoạn (tối thiểu 16 bin mỗi đoạn). Thread nào đang `put` mà gặp node chuyển tiếp thì nhận một đoạn và chép giúp (nhánh (c) ở trên). Vì table mới gấp đôi, mỗi bin cũ ở chỉ số `i` được tách thành hai danh sách: danh sách "low" giữ nguyên chỉ số `i`, danh sách "high" sang chỉ số `i + n` (với `n` là kích thước table cũ). Trong lúc đó, `get` gặp node chuyển tiếp thì tự tìm tiếp trong table mới.

**Đếm `size` theo kiểu `LongAdder`.** Nếu mọi lần `put` đều CAS vào một biến đếm chung, biến đó sẽ thành điểm nóng giống bộ đếm ở Phần 3. CHM dùng lại đúng ý tưởng của `LongAdder`: ở phía ghi, trước hết CAS vào một ô đếm gốc; nếu thất bại (có tranh chấp) thì cộng vào một ô đếm phụ. Ở phía đọc, lấy ô gốc cộng với từng ô phụ. Hệ quả là `size()` chỉ là ước lượng khi đang có cập nhật. Method `mappingCount()` trả về `long` (không bị giới hạn bởi `int`) và được khuyên dùng thay cho `size()`.

**Nếu muốn nhìn trong mã nguồn** (`ConcurrentHashMap.sumCount`, để đối chiếu; gần như giống hệt `LongAdder.sum()`):

```java
final long sumCount() {
    CounterCell[] cs = counterCells;
    long sum = baseCount;                // ô đếm gốc
    if (cs != null) {
        for (CounterCell c : cs)
            if (c != null)
                sum += c.value;          // cộng từng ô đếm phụ
    }
    return sum;
}
```

> 📎 **Để tra mã nguồn (không cần thuộc):** ô đếm gốc = `baseCount`, ô đếm phụ = `CounterCell[] counterCells`, đọc tổng = `sumCount`.

### 8.3. Vì sao thiết kế như vậy — trade-off

- **Vì sao bỏ Segment của Java 7?** CHM Java 7 chia map thành 16 **segment** (phân đoạn) cố định, mỗi segment có một `ReentrantLock` riêng. Như vậy tối đa chỉ 16 thread ghi song song được, và mỗi segment tốn một object lock. Java 8 đẩy khóa xuống từng bin: số luồng ghi song song bằng số bin, còn bin rỗng thì không cần khóa luôn.
- **Vì sao dùng `synchronized` thay vì `ReentrantLock`?** Vì khóa trên monitor của chính node đầu bin thì không tốn thêm object lock nào cho mỗi bin. Tranh chấp trên một bin cụ thể thường thấp, nên thin lock (chỉ một CAS, Phần 1) đã đủ rẻ.
- **Vì sao cấm `null`?** Trong môi trường đồng thời, `get(k) == null` sẽ mơ hồ: không có key đó, hay có key với value là null? Với `HashMap`, bạn gọi thêm `containsKey` để phân biệt, nhưng với CHM, thread khác có thể chen vào giữa hai lời gọi đó. Doug Lea cấm `null` để `null` luôn chỉ có một nghĩa duy nhất là "không có". Các method như `computeIfAbsent`, `merge` cũng dùng `null` làm tín hiệu "xóa entry".
- **Cái giá của việc không có khóa toàn cục.** `size()`, `isEmpty()` và iterator đều chỉ là ảnh chụp gần đúng. Iterator của CHM là **weakly consistent** (nhất quán yếu): nó có thể thấy hoặc không thấy các thay đổi xảy ra sau khi tạo, không bao giờ ném `ConcurrentModificationException`, và mỗi phần tử được trả về tối đa một lần. Nếu cần một ảnh chụp nhất quán tuyệt đối thì phải khóa ở tầng trên.

### 8.4. Khi chạy thật (production): lỗi hay gặp, triệu chứng, cách phát hiện, cách sửa

**Sự cố 1: mất cập nhật dù đã dùng CHM.** Chính là bài toán 8.1. `put(k, getOrDefault(k, 0) + 1)` gồm hai lời gọi riêng biệt: một lần đọc và một lần ghi. Mỗi lời gọi thì an toàn, nhưng ghép lại thì giữa chúng có khoảng hở, cùng bản chất với `count++`. Cách sửa là dùng các thao tác nguyên tử mà CHM chạy toàn bộ "đọc, tính, ghi" trong lúc giữ khóa bin:

```java
counts.merge(symbol, 1, Integer::sum);                               // chưa có → 1, có rồi → cộng
ConcurrentHashMap<String, LongAdder> adders = new ConcurrentHashMap<>();
adders.computeIfAbsent(symbol, k -> new LongAdder()).increment();    // tốt hơn khi tranh chấp cao
```

Dòng đầu dùng `merge`: nếu chưa có key thì đặt giá trị 1, có rồi thì cộng dồn bằng `Integer::sum`, tất cả trong khóa bin. Dòng thứ ba tốt hơn khi một mã chứng khoán bị cập nhật rất dày: mỗi mã có một `LongAdder` riêng, `computeIfAbsent` chỉ tạo nó lần đầu, còn các lần tăng sau không đụng tới khóa bin nữa.

**CHM có 5 method "đọc–tính–ghi" nguyên tử, và cần biết chọn đúng cái.** Cả năm đều nguyên tử theo cùng cách `put` ở 8.2: bin rỗng thì dùng CAS (riêng `computeIfAbsent` và `compute`, vốn phải gọi hàm của bạn ngay cả khi bin rỗng, thì CHM CAS một node "giữ chỗ" đã được khóa vào bin rồi mới gọi hàm), bin có dữ liệu thì chạy trong khóa `synchronized` trên node đầu bin (nhánh (e)). Vì vậy không thread nào chen được vào giữa bước đọc và bước ghi. Chúng khác nhau ở điều kiện chạy:

1. **`putIfAbsent(k, v)`**: chưa có key thì đặt `v`, có rồi thì giữ nguyên và trả giá trị cũ. Value `v` được tạo sẵn trước khi gọi, kể cả khi không dùng tới.
2. **`computeIfAbsent(k, fn)`**: chưa có key thì gọi `fn(k)` để **tạo** value rồi đặt vào; có rồi thì không gọi `fn`. Hợp với "lấy hoặc tạo" (cache, map của `LongAdder`).
3. **`computeIfPresent(k, fn)`**: chỉ khi **đã có** key mới gọi `fn(k, cũ)` để tính value mới; `fn` trả `null` thì xóa entry.
4. **`compute(k, fn)`**: **luôn** gọi `fn(k, cũ)`, với `cũ` là `null` nếu chưa có key; `fn` trả `null` thì xóa entry. Linh hoạt nhất nhưng dài dòng nhất.
5. **`merge(k, v, fn)`**: chưa có key thì đặt `v`; có rồi thì đặt `fn(cũ, v)`; `fn` trả `null` thì xóa. Gọn nhất cho bài toán đếm hay cộng dồn.

```java
counts.putIfAbsent("VNM", 0);                                  // khởi tạo nếu chưa có
counts.computeIfAbsent("VNM", k -> loadInitial(k));            // tạo lười
counts.computeIfPresent("VNM", (k, v) -> v > 1 ? v - 1 : null); // giảm, về 0 thì xóa entry
counts.compute("VNM", (k, v) -> v == null ? 1 : v + 1);        // tương đương merge ở dưới
counts.merge("VNM", 1, Integer::sum);                          // cách gọn nhất để đếm
```

Quy tắc chung cho bốn method nhận hàm (trừ `putIfAbsent`): hàm truyền vào chạy **trong lúc giữ khóa bin**, nên phải ngắn, không có I/O và không được sửa chính map đó. Sự cố 2 ngay dưới đây cho thấy chuyện gì xảy ra khi vi phạm quy tắc này.

**Sự cố 2: `computeIfAbsent` làm nghẽn hoặc treo.** Triệu chứng: một cache viết dạng `cache.computeIfAbsent(sku, k -> priceClient.fetch(k))` khiến request của **các key khác** cũng chậm theo. Nguyên nhân: hàm bạn truyền vào chạy trong lúc đang giữ khóa của bin. Một lời gọi I/O 2 giây trong đó làm mọi key cùng bin, và cả việc resize đi qua bin đó, phải chờ 2 giây.

Tệ hơn, nếu hàm lại gọi `computeIfAbsent` trên chính map đó (ví dụ khi tính đệ quy), Java 9 trở lên sẽ ném `IllegalStateException("Recursive update")` (chính là nhánh gặp node "giữ chỗ" trong `put` ở trên), còn Java 8 có thể treo vĩnh viễn. Cách sửa: hàm phải ngắn, thuần, và không đụng tới map. Với cache cần tải dữ liệu chậm, lưu một `CompletableFuture` làm value (`computeIfAbsent(k, key -> CompletableFuture.supplyAsync(() -> fetch(key), ioPool))`), để hàm trong khóa chỉ tạo future rồi thoát ngay; hoặc dùng thư viện cache như Caffeine.

**Sự cố 3: `HashMap` bị dùng chung giữa các thread.** Triệu chứng trên Java 7: một thread `RUNNABLE` chiếm 100% CPU, thread dump đứng mãi ở `HashMap.get` hoặc ở method resize của `HashMap`. Trên Java 8 trở lên không còn vòng lặp vô hạn, nhưng dữ liệu mất một cách im lặng, đôi khi có `ClassCastException` liên quan tới node của cây. Cách sửa: dùng CHM, hoặc dùng một map bất biến được publish an toàn.

### 8.5. Chuỗi follow-up interviewer hay hỏi tiếp

**Hỏi: `get` không khóa thì làm sao thấy dữ liệu mới?**
Bin được đọc bằng một lần đọc volatile trên phần tử mảng, còn giá trị và con trỏ "node kế tiếp" của mỗi node đều là `volatile`. Lệnh ghi trong `put` (bằng CAS hoặc ghi bên trong `synchronized`) tạo quan hệ happens-before với lần đọc volatile sau đó, nên `get` thấy được node đã được publish đầy đủ.

**Hỏi: `putIfAbsent` và `computeIfAbsent` khác nhau thế nào?**
`putIfAbsent(k, v)` nhận sẵn value, nghĩa là value đã được tạo ra dù có cần dùng hay không. `computeIfAbsent(k, fn)` chỉ gọi `fn` khi key chưa có, và việc gọi `fn` cộng với chèn kết quả là nguyên tử trong khóa bin, nên `fn` chạy tối đa một lần cho mỗi key vắng mặt. Đổi lại, `fn` chạy trong lúc giữ khóa nên phải ngắn.

**Hỏi: Khi nào bin chuyển thành cây? Vì sao cần ngưỡng 64?**
Khi một bin có từ 8 node trở lên **và** table có ít nhất 64 bin. Nếu table nhỏ hơn 64, nhiều va chạm thường là do table quá nhỏ, nên resize hiệu quả hơn chuyển sang cây. Cây đỏ-đen cho tìm kiếm `O(log n)` thay vì `O(n)`, và chống được cả kiểu tấn công gửi thật nhiều key trùng hash.

**Hỏi: `Collections.synchronizedMap` và `Hashtable` khác CHM thế nào?**
Hai cái đầu khóa toàn bộ map cho mọi thao tác, kể cả đọc, nên tại một thời điểm chỉ một thread làm việc với map. Iterator của chúng cũng không an toàn nếu bạn không tự khóa map trong lúc duyệt. CHM khóa từng bin, đọc không khóa, và iterator weakly consistent.

**Hỏi: Cần một map vừa có thứ tự vừa đồng thời thì sao?**
Dùng `ConcurrentSkipListMap`: sắp xếp theo key, lock-free dựa trên cấu trúc skip list, các thao tác là `O(log n)`; đây là phiên bản đồng thời của `TreeMap`. Còn nếu cần một set đồng thời dựa trên CHM thì dùng `ConcurrentHashMap.newKeySet()`.

### 8.6. Trả lời mẫu

**Bản 30 giây.** *"CHM Java 8 bỏ segment. Chèn vào bin rỗng chỉ cần một CAS; bin đã có dữ liệu thì `synchronized` trên node đầu của bin; bin từ 8 node và table từ 64 bin thì chuyển thành cây đỏ-đen; resize thì nhiều thread cùng giúp; `get` không khóa nhờ volatile; `size` đếm theo kiểu `LongAdder`. CHM cấm null vì nếu không, `get` trả null sẽ mơ hồ. Thao tác ghép đọc rồi ghi phải dùng `merge` hoặc `compute*`, và hàm truyền vào phải ngắn vì nó chạy trong lúc giữ khóa bin."*

**Bản 2 phút.** *"`put` trộn hash bằng `h ^ (h >>> 16)` để kéo bit cao xuống, rồi lấy bin bằng `(n - 1) & hash`. Nếu bin rỗng thì CAS từ null sang node mới, không khóa. Nếu bin là node chuyển tiếp (forwarding node) thì table đang resize và thread này đi giúp chép. Còn lại thì `synchronized` trên node đầu, kiểm tra lại node đầu chưa đổi, rồi duyệt list hoặc cây.*

*Ví dụ `\"Aa\"` và `\"BB\"` có cùng hashCode 2112 nên cùng rơi vào bin 0, thread thứ hai phải khóa node đầu; trong khi đó `\"FPT\"` vào bin 11 bằng CAS, chạy song song không chờ ai. Sau khi chèn, bộ đếm CAS vào ô đếm gốc, nếu tranh chấp thì dùng ô đếm phụ, y như `LongAdder`. `get` không khóa vì table, `next` và `val` đều volatile. Cái giá là `size` và iterator chỉ gần đúng.*

*Lỗi hay gặp nhất là ghép `get` rồi `put`, mất cập nhật y như `count++`. Tôi dùng `merge` hoặc `computeIfAbsent(k, x -> new LongAdder()).increment()`, và không bao giờ gọi I/O hay sửa chính map bên trong hàm compute."*

▶ Chạy thử: [`collections/ConcurrentHashMapDemo.java`](../03-concurrency/examples/src/main/java/com/tutorial/concurrency/collections/ConcurrentHashMapDemo.java) — cả `HashMap` lẫn CHM kiểu "get rồi put" đều mất cập nhật; `merge`/`compute`/`LongAdder` cho kết quả đúng.

📖 Bản full: [Phần 1 của file 3.4](../03-concurrency/04-concurrent-collections-virtual-threads.md#phần-1-concurrenthashmap-internals)

---

## 9. Virtual threads

**Interviewer muốn kiểm tra gì.** Câu mở thường là *"Virtual thread là gì, khác platform thread thế nào?"*, *"có nên pool virtual thread không?"*, *"pinning là gì?"*. Ba tầng câu trả lời:

- Tầng "dùng được": biết bật bằng `spring.threads.virtual.enabled=true`.
- Tầng "hiểu cơ chế": giải thích được continuation, mount/unmount, và vì sao chặn I/O không chiếm carrier thread.
- Tầng "production": biết hiện tượng pinning trên JDK 21–23, và biết bật virtual thread có thể dồn tải xuống DB.

### 9.1. Bài toán cụ thể

Service tra cứu danh mục đầu tư chạy Spring MVC trên Tomcat với 200 thread. Mỗi request mất 200 ms, trong đó 190 ms là chờ DB và API giá. Theo Little's Law, server phục vụ tối đa khoảng 200 thread / 0,2 giây = 1.000 request/giây, trong khi CPU chỉ bận 5%. Nói cách khác, server bị giới hạn bởi **số thread**, không phải bởi CPU.

Các lối thoát truyền thống đều có giá. Tăng lên 5.000 platform thread thì mỗi thread giữ một stack native khoảng 1 MB, và hệ điều hành phải lập lịch hàng nghìn thread. Chuyển sang reactive (WebFlux) thì phải viết lại toàn bộ code thành chuỗi callback, stack trace khó đọc. Virtual thread (chính thức ở **Java 21**, JEP 444) đưa ra lối thứ ba: giữ nguyên code chặn tuần tự, nhưng làm thread rẻ tới mức tạo được hàng triệu cái.

### 9.2. Bên trong hoạt động thế nào — đi từng bước

Câu hỏi cốt lõi là: làm sao một thread "chặn" mà không chiếm thread hệ điều hành? Ta đi từ khái niệm continuation, xem điều gì xảy ra lúc chặn, theo dõi một timeline, rồi tới trường hợp cơ chế này thất bại (pinning).

**Cần nhớ:** 4 cách tạo (`Thread.startVirtualThread`, `Thread.ofVirtual()`, executor per-task, cấu hình Spring), carrier thread, continuation (mount/unmount), pinning (`synchronized` trên JDK 21–23, sửa ở JDK 24), không pool virtual thread mà giới hạn bằng `Semaphore`, `Executors.newVirtualThreadPerTaskExecutor()`.

**Bước 1: virtual thread được xây trên continuation.** Virtual thread là một `Thread` thật (`isVirtual()` trả `true`), bạn dùng nó như mọi thread khác. Nhưng bên dưới, nó được hiện thực bằng một **continuation** (một lớp nội bộ của JDK): một đoạn tính toán có thể **tạm dừng** giữa chừng (yield) và **tiếp tục** từ đúng chỗ đó sau này (run).

Để chạy các continuation này, JVM có một scheduler riêng, là một `ForkJoinPool` (không phải common pool) với số thread mặc định bằng số CPU. Các thread hệ điều hành thật của pool này gọi là **carrier thread** (thread "chở"). Hai thao tác cơ bản:

- **Mount** (gắn lên): carrier chạy continuation, tức bắt đầu hoặc tiếp tục chạy virtual thread đó.
- **Unmount** (gỡ xuống): khi virtual thread chặn, continuation yield. Các stack frame của nó được chép ra heap, và carrier rảnh tay để chạy một virtual thread khác.

**Có 4 cách tạo virtual thread.** Trước khi vào cơ chế, hãy biết cách dùng, vì câu "tạo virtual thread thế nào?" thường là câu mở. Không có `new VirtualThread()`; mọi cách đều đi qua API mới của Java 21:

1. **`Thread.startVirtualThread(runnable)`**: tạo và chạy ngay, ngắn nhất.

   ```java
   Thread vt = Thread.startVirtualThread(() -> callPriceApi());
   ```

2. **`Thread.ofVirtual()`**: một builder, cho phép đặt tên trước rồi mới `start` (hoặc chỉ tạo bằng `unstarted`). Cùng kiểu builder này, `Thread.ofPlatform()` tạo platform thread.

   ```java
   Thread vt = Thread.ofVirtual().name("price-", 0).start(() -> callPriceApi());   // price-0
   ```

3. **`Executors.newVirtualThreadPerTaskExecutor()`**: một `ExecutorService` tạo **mỗi task một virtual thread mới**. Đây là cách dùng phổ biến nhất trong code ứng dụng, vì nó giữ nguyên API `submit`/`Future` quen thuộc. Từ Java 19, `ExecutorService` dùng được với try-with-resources: ra khỏi khối là chờ mọi task xong.

   ```java
   try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
       Future<Price> p = executor.submit(() -> priceClient.get(sku));
       Future<Stock> s = executor.submit(() -> stockClient.get(sku));
       return new View(p.get(), s.get());       // hai lời gọi chạy song song
   }
   ```

4. **Qua framework**: trong Spring Boot 3.2 trở lên, đặt `spring.threads.virtual.enabled=true` thì Tomcat xử lý mỗi request trên một virtual thread, và `@Async`, `@Scheduled` cũng chạy trên virtual thread. Bạn không cần đổi dòng code nào.

Dù tạo bằng cách nào, kết quả vẫn là một object `Thread` bình thường: `vt.isVirtual()` trả `true`, `join()`, `interrupt()`, `ThreadLocal` đều dùng như cũ.

> 💡 **Liên hệ .NET:** cách 3 có vai trò gần giống `Task.Run` trên thread pool của .NET, nhưng code bên trong vẫn là code chặn đồng bộ, không cần `async/await`.

**Bước 2: chuyện gì xảy ra khi virtual thread chặn?** Để việc unmount xảy ra tự động, các API chặn của JDK đã được viết lại trong dự án Loom. Socket, `BlockingQueue.take`, `ReentrantLock`... khi phải chờ đều đi qua `LockSupport.park()`, còn `Thread.sleep` đi qua bản có hạn giờ của park. Nếu thread đang chạy là virtual thread, các lời gọi này rơi vào bản park riêng của virtual thread, và bản này có ba đường:

1. **Đường tắt.** Nếu đã có sẵn "giấy phép" (ai đó đã gọi `unpark` trước) hoặc thread đã bị interrupt, thì không cần ngủ, trả về luôn.
2. **Đường bình thường.** Cố gắng yield continuation, tức unmount virtual thread khỏi carrier. Nếu thành công, carrier được giải phóng để chạy việc khác. Chỗ code này sẽ "tiếp tục" về sau, khi virtual thread được mount lại.
3. **Đường thất bại.** Nếu không yield được, virtual thread đang bị **pin** (ghim) vào carrier, vì lý do sẽ nói ở bước 5. Khi đó nó ngủ **ngay trên** carrier, nghĩa là carrier bị chặn y như một platform thread bình thường. (Thiếu bộ nhớ để chép stack ra heap cũng rơi vào đường này.)

Như vậy có hai số phận của một virtual thread khi chặn: yield được thì carrier tự do, không yield được thì carrier bị chặn theo.

**Nếu muốn nhìn ba đường này trong mã nguồn:** mã nguồn thật (JDK 26, `java.lang.VirtualThread.park`, đã bỏ assert; JDK 21 có cùng cấu trúc chính). Đây là phần để đối chiếu, không cần nhớ:

```java
void park() {
    // complete immediately if parking permit available or interrupted
    if (getAndSetParkPermit(false) || interrupted)
        return;                                // (1) đường tắt

    // park the thread
    boolean yielded = false;
    setState(PARKING);
    try {
        yielded = yieldContinuation();         // (2) yield continuation: UNMOUNT
    } catch (OutOfMemoryError e) {
        // park on carrier
    } finally {
        if (!yielded) setState(RUNNING);
    }

    // park on the carrier thread when pinned
    if (!yielded) {
        parkOnCarrierThread(false, 0);         // (3) không yield được (bị PIN) → chặn luôn carrier
    }
}
```

> 📎 **Để tra mã nguồn (không cần thuộc):** lớp continuation = `jdk.internal.vm.Continuation` (yield qua `Continuation.yield(VTHREAD_SCOPE)`); park của virtual thread = `VirtualThread.park()`/`parkNanos()`; ngủ trên carrier khi bị pin = `parkOnCarrierThread`; stack chép ra heap thành object "stack chunk".

**Bước 3: theo dõi 2 carrier chạy 3 virtual thread.** Giả sử máy có 2 carrier và 3 virtual thread A, B, C:

| Thời điểm | Carrier 1 | Carrier 2 | Heap (đang chờ) | Giải thích |
|---|---|---|---|---|
| t0 | VT-A tính toán | VT-B tính toán | VT-C sẵn sàng | |
| t1 | VT-A gọi DB → unmount | VT-B tính toán | VT-A (chờ DB) | Stack của VT-A ra heap. |
| t2 | VT-C mount, chạy | VT-B `socket.read` → unmount | VT-A, VT-B | Carrier 1 không phí thời gian chờ DB. |
| t3 | VT-C chạy | rảnh | VT-A, VT-B | |
| t4 | VT-C chạy | VT-A mount lại, chạy tiếp từ dòng sau lời gọi DB | VT-B | Poller báo socket của VT-A sẵn sàng; VT-A **đổi carrier**, code không hề biết. |

Điểm đáng chú ý là ở t4: VT-A bắt đầu trên carrier 1 nhưng chạy tiếp trên carrier 2, và code của VT-A hoàn toàn không biết điều đó. Với nó, lời gọi DB chỉ là một lời gọi chặn bình thường.

Ai báo cho VT-A biết dữ liệu đã đến? Với network I/O, JDK chuyển socket sang chế độ non-blocking và đăng ký nó với một **poller** nội bộ, là một thread chuyên theo dõi các socket. Khi dữ liệu đến, poller đưa virtual thread tương ứng trở lại hàng đợi của scheduler để được mount lại. Còn file I/O thì trên nhiều hệ điều hành vẫn là system call chặn thật; khi đó JDK **bù** bằng cách tạm thời tăng thêm carrier.

**Bước 4: số liệu cho thấy khác biệt.** Chạy 100.000 task, mỗi task `Thread.sleep(1 giây)`. Với `Executors.newVirtualThreadPerTaskExecutor()`, tất cả xong trong khoảng hơn 1 giây, vì 100.000 virtual thread cùng ngủ mà không chiếm carrier nào. Với `newFixedThreadPool(200)`, mỗi đợt chỉ 200 task chạy, nên mất khoảng 100.000 / 200 = 500 giây. Mỗi virtual thread chỉ tốn từ vài trăm byte đến vài KB, tùy độ sâu stack.

**Bước 5: pinning — khi virtual thread không gỡ ra được.** **Pinning** là tình huống virtual thread không unmount được lúc chặn, tức rơi vào đường thất bại (3) ở bước 2. Có hai nguyên nhân chính:

1. **Chặn bên trong `synchronized`** (kể cả gọi `Object.wait()`) trên **JDK 21 tới 23**. Lý do: monitor của HotSpot ghi nhận owner là thread hệ điều hành, tức là carrier. Nếu gỡ virtual thread ra rồi sau đó gắn lên một carrier khác, owner ghi trong monitor sẽ sai. Vì vậy JVM không cho gỡ. **JDK 24 (JEP 491)** đã sửa: virtual thread unmount được cả khi chặn trong `synchronized`.
2. **Đang chạy native method hoặc foreign function** (JNI, FFM): vẫn bị pin ở mọi phiên bản.

Pinning nguy hiểm vì số carrier rất ít. Hình dung một máy 4 core:

```
 Máy 4 core → 4 carrier. 4 virtual thread chặn I/O bên trong synchronized (JDK 21–23):
 Carrier 1: VT-1 [pinned, chờ DB]   Carrier 2: VT-2 [pinned, chờ DB]
 Carrier 3: VT-3 [pinned, chờ DB]   Carrier 4: VT-4 [pinned, chờ DB]
 Hàng đợi: VT-5 ... VT-10000 sẵn sàng nhưng KHÔNG CÒN CARRIER NÀO → ứng dụng gần như treo
```

Chỉ cần 4 virtual thread bị pin cùng lúc là toàn bộ 10.000 virtual thread còn lại không có chỗ chạy. Lưu ý là chỉ bị pin khi **chặn bên trong** `synchronized`. Một khối `synchronized` ngắn chỉ tính toán trong bộ nhớ, không chờ I/O, thì không đáng ngại.

### 9.3. Vì sao thiết kế như vậy — trade-off

- **Giải ở runtime thay vì ở compiler.** .NET giải bài toán I/O bằng `async/await`: compiler biến method thành một state machine, và `async` phải lan khắp call stack (hiện tượng gọi là "function coloring", hàm bị "tô màu" async hay không). Java chọn giải ở runtime: code chặn viết bình thường, JVM tự tạm dừng và tiếp tục. Lợi ích là không phải viết lại code, thư viện cũ (JDBC, `RestTemplate`) vẫn chạy, stack trace và debugger vẫn bình thường. Cái giá là JDK phải viết lại mọi điểm chặn để chúng biết yield, và chỗ nào chưa yield được (`synchronized` trước JDK 24, native) thì thành pinning.
- **Tăng throughput, không giảm latency.** Virtual thread không làm một request chạy nhanh hơn. Nó cho phép nhiều request cùng chờ một lúc mà không tốn thread hệ điều hành. Việc CPU-bound thì không được lợi gì, vì số carrier chỉ bằng số core.
- **Không pool virtual thread.** Pool tồn tại để chia sẻ một tài nguyên đắt, mà virtual thread thì không đắt. Pool virtual thread chỉ thêm độ phức tạp và phá vỡ giả định "mỗi task một thread" (ví dụ `ThreadLocal` bị task sau dùng lại). Muốn giới hạn số việc chạy đồng thời thì hãy giới hạn **tài nguyên**: `Semaphore`, connection pool, rate limiter.

Tóm lại khi nào nên dùng:

| Nên dùng | Không có lợi / cẩn thận |
|---|---|
| Server thread-per-request chủ yếu chờ I/O (HTTP, DB, broker) | Tác vụ CPU-bound |
| Fan-out nhiều lời gọi I/O song song | Code dày đặc `synchronized` quanh I/O trên JDK 21–23 |
| Thay code reactive phức tạp bằng code tuần tự | Cache object lớn trong `ThreadLocal` (nhân với hàng triệu thread) |
| | Gọi native/JNI kéo dài |

### 9.4. Khi chạy thật (production): lỗi hay gặp, triệu chứng, cách phát hiện, cách sửa

**Sự cố 1: bật virtual thread xong, lỗi lấy connection DB hàng loạt.** Triệu chứng: sau khi đặt `spring.threads.virtual.enabled=true` (Spring Boot 3.2 trở lên), log đầy `SQLTransientConnectionException: HikariPool-1 - Connection is not available, request timed out after 30000ms`. Nguyên nhân: trước đây 200 thread của Tomcat vô tình đóng vai trò giới hạn số request đồng thời; giờ giới hạn đó biến mất, và hàng nghìn request cùng đổ xuống một pool chỉ có 10 connection.

Cách sửa là đặt giới hạn có chủ đích: `Semaphore` quanh phần gọi DB, `spring.task.execution.simple.concurrency-limit` cho executor async, rate limit ở gateway; đồng thời chỉnh `connectionTimeout` và giám sát pool. Nút thắt đã chuyển xuống DB, và đó là điều bình thường; việc của bạn là quản lý nó chứ không phải ngạc nhiên vì nó.

**Sự cố 2: pinning trên JDK 21.** Triệu chứng: throughput sụp khi tải cao. Thread dump (dùng `jcmd <pid> Thread.dump_to_file -format=json dump.json` để thấy được cả virtual thread) cho thấy mọi carrier `ForkJoinPool-1-worker-*` đều đang chở một virtual thread đứng yên trong một khối `synchronized` có I/O, thường nằm trong driver JDBC cũ hoặc code tự viết. Cách phát hiện: JFR event `jdk.VirtualThreadPinned` (mặc định ghi lại khi bị pin quá 20 ms), hoặc trên JDK 21–23 chạy với `-Djdk.tracePinnedThreads=full` để in stack mỗi lần bị pin. Cách sửa: thay `synchronized` quanh I/O bằng `ReentrantLock`, nâng cấp driver, hoặc lên JDK 24 trở lên.

**Sự cố 3: ứng dụng chỉ có job `@Scheduled` tự thoát ngay sau khi khởi động.** Virtual thread luôn là daemon thread, mà JVM sẽ thoát khi không còn thread non-daemon nào. Nếu mọi việc đều chạy trên virtual thread, JVM không còn lý do để sống. Spring Boot 3.2 có `spring.main.keep-alive=true` cho đúng trường hợp này.

### 9.5. Chuỗi follow-up interviewer hay hỏi tiếp

**Hỏi: Virtual thread có nhanh hơn platform thread không?**
Không. Mỗi đoạn code chạy với tốc độ như nhau; chỉ có việc tạo và chuyển đổi virtual thread là rẻ hơn nhiều. Lợi ích là phục vụ được rất nhiều việc đang **chờ** cùng lúc. Với việc CPU-bound thì dùng pool cỡ số core.

**Hỏi: `ThreadLocal` có dùng được với virtual thread không?**
Có. Mỗi virtual thread có `ThreadLocal` riêng, nên MDC và `SecurityContext` vẫn hoạt động bình thường (mỗi request một thread). Nhưng đừng dùng `ThreadLocal` để cache object đắt như formatter hay buffer. Với pool, thread sống lâu nên cache có ích; với virtual thread, mỗi task là một thread mới nên cache vô dụng và tốn bộ nhớ nhân với số thread, có thể tới hàng triệu. `ScopedValue` (chính thức từ JDK 25) là phương án thay thế cho việc truyền context bất biến.

**Hỏi: Vì sao `ReentrantLock` không gây pinning còn `synchronized` thì có (trên JDK 21–23)?**
`ReentrantLock` chờ bằng `LockSupport.park()`, mà park của virtual thread chính là yield continuation (bước 2), nên nó unmount bình thường. Còn monitor của `synchronized` được HotSpot cài đặt bằng C++ và ghi owner là thread hệ điều hành; nếu gỡ virtual thread ra rồi gắn lên carrier khác, owner sẽ sai. JEP 491 sửa bằng cách cho monitor ghi nhận chính virtual thread làm owner.

**Hỏi: Có nên đổi từ WebFlux sang Spring MVC + virtual thread?**
Nếu team đang vật lộn với độ phức tạp của reactive và workload là I/O thông thường, virtual thread cho throughput tương đương với code đơn giản hơn nhiều. WebFlux vẫn có ưu thế với streaming, backpressure xuyên suốt từ đầu tới cuối, và các stack đã reactive hoàn toàn. Không cần bật virtual thread cho WebFlux vì vốn dĩ nó không chặn thread.

**Hỏi: Muốn giới hạn tối đa 50 lời gọi đồng thời tới đối tác khi dùng virtual thread thì làm thế nào?**
Dùng `Semaphore(50)`: gọi `acquire()` trước khi gọi đối tác, `release()` trong `finally`. Virtual thread chờ ở `acquire()` sẽ unmount, nên việc chờ rất rẻ. Không dùng kiểu "pool 50 virtual thread".

### 9.6. Trả lời mẫu

**Bản 30 giây.** *"Virtual thread, chính thức từ Java 21, là thread nhẹ do JVM quản lý, nhiều virtual thread chạy trên một số ít carrier thread. Khi nó chặn I/O, continuation của nó yield: stack được chép ra heap, carrier đi chạy virtual thread khác, rồi sau đó nó được gắn lại, có thể trên một carrier khác. Nhờ vậy tôi giữ được code chặn tuần tự mà vẫn có hàng triệu thread cho việc I/O-bound; nó không giúp gì cho việc CPU-bound và không giảm latency. Trên JDK 21–23, chặn bên trong `synchronized` gây pinning, JDK 24 đã sửa. Tôi không pool virtual thread mà giới hạn downstream bằng `Semaphore` hoặc connection pool."*

**Bản 2 phút.** *"Mô hình mỗi request một thread bị giới hạn bởi số platform thread: 200 thread, mỗi request 200 ms mà phần lớn là chờ DB, thì trần khoảng 1.000 request/giây trong khi CPU còn rảnh. Virtual thread là một `Thread` thật nhưng chạy bằng continuation trên một ForkJoinPool riêng có cỡ bằng số core.*

*Các API chặn của JDK đều dẫn tới park, và park của virtual thread chính là yield continuation: các frame được chép ra heap, carrier được giải phóng; khi poller báo socket sẵn sàng, virtual thread được xếp lại hàng đợi và gắn lên một carrier bất kỳ. Nếu không yield được, ví dụ chặn trong `synchronized` trên JDK 21–23 hoặc trong code native, thì virtual thread ngủ luôn trên carrier. Đó là pinning, và chỉ cần số thread bị pin bằng số core là ứng dụng treo. Tôi phát hiện nó bằng JFR event `jdk.VirtualThreadPinned` và sửa bằng `ReentrantLock` hoặc lên JDK 24.*

*Khi bật trong Spring Boot 3.2 trở lên, nút thắt chuyển xuống DB, nên tôi chủ động giới hạn bằng `Semaphore` và theo dõi Hikari. Tôi không pool virtual thread và không cache object đắt trong `ThreadLocal`."*

▶ Chạy thử: [`virtualthreads/VirtualThreadsDemo.java`](../03-concurrency/examples/src/main/java/com/tutorial/concurrency/virtualthreads/VirtualThreadsDemo.java) — 10.000 tác vụ chặn: pool 200 platform thread mất khoảng 6 giây, virtual thread dưới 1 giây; thử thay `sleep` bằng vòng lặp CPU để thấy ưu thế biến mất.

📖 Bản full: [Phần 5 của file 3.4](../03-concurrency/04-concurrent-collections-virtual-threads.md#phần-5-virtual-threads-project-loom-java-21)

---

## 10. ThreadLocal và memory leak trong thread pool

**Interviewer muốn kiểm tra gì.** Câu mở thường là *"`ThreadLocal` hoạt động thế nào? Vì sao nó gây memory leak?"*. Ba tầng câu trả lời:

- Tầng "dùng được": biết phải gọi `remove()`.
- Tầng "hiểu cơ chế": biết dữ liệu nằm trong `ThreadLocalMap` của từng `Thread`, key là weak reference còn value là strong reference.
- Tầng "production": biết hậu quả tệ nhất không phải tốn bộ nhớ mà là **rò dữ liệu giữa các request**, và biết context không tự đi theo sang `@Async`.

### 10.1. Bài toán cụ thể

Hệ thống giao dịch cần biết "user hiện tại" ở mọi tầng: controller, service, audit log. Thay vì truyền tham số qua mọi method, team viết một class `UserContext` dùng `static ThreadLocal<String>`: filter gọi `set` để gán user khi request vào, và cuối method thì gọi `clear()`. Một ngày nọ, một khách hàng chưa đăng nhập lại xem được danh mục của tài khoản admin. Trong log không có lỗi nào.

### 10.2. Bên trong hoạt động thế nào — đi từng bước

Để hiểu vì sao dữ liệu của admin "lọt" sang request khác, ta cần biết dữ liệu của `ThreadLocal` thật ra được cất ở đâu và ai giữ nó sống.

**Cần nhớ:** 4 thao tác (`withInitial` / `set` / `get` / `remove`), `ThreadLocalMap` nằm trong từng `Thread`, key weak / value strong, `remove()` trong `finally`, context không tự sang `@Async` (dùng `TaskDecorator`), `ScopedValue`.

**Trước hết: `ThreadLocal` là gì và dùng thế nào?** `ThreadLocal<T>` là một biến mà **mỗi thread có một bản giá trị riêng**: thread A `set("alice")` thì chỉ thread A `get()` ra `"alice"`, thread B đọc cùng biến đó vẫn thấy giá trị của riêng B. Nó có 4 thao tác cần biết:

1. **`ThreadLocal.withInitial(supplier)`**: khai báo biến, kèm hàm tạo giá trị ban đầu cho thread nào `get()` lần đầu mà chưa `set`. Không truyền thì giá trị ban đầu là `null`.
2. **`set(value)`**: gán giá trị cho **thread hiện tại**.
3. **`get()`**: đọc giá trị của **thread hiện tại**.
4. **`remove()`**: xóa giá trị của thread hiện tại. Đây là thao tác bị quên nhiều nhất, và cũng là nguồn gốc của toàn bộ sự cố trong phần này.

Class `UserContext` ở bài toán 10.1 trông như sau:

```java
public final class UserContext {
    private static final ThreadLocal<String> CURRENT = new ThreadLocal<>();   // mặc định null

    public static void set(String user) { CURRENT.set(user); }
    public static String get()          { return CURRENT.get(); }
    public static void clear()          { CURRENT.remove(); }
}

// Ứng dụng kinh điển thứ hai: mỗi thread một object không thread-safe, khỏi phải khóa
private static final ThreadLocal<SimpleDateFormat> FMT =
        ThreadLocal.withInitial(() -> new SimpleDateFormat("yyyy-MM-dd"));
String today = FMT.get().format(new Date());
```

Hai ví dụ ứng với hai mục đích sử dụng chính. Thứ nhất là **truyền context ngầm** qua nhiều tầng mà không cần thêm tham số (user hiện tại, `traceId` trong MDC, transaction của Spring). Thứ hai là **cho mỗi thread một bản riêng của object không thread-safe** (như `SimpleDateFormat`), thay vì khóa để dùng chung. Ngày nay mục đích thứ hai ít gặp hơn vì `DateTimeFormatter` đã immutable và thread-safe sẵn.

> 💡 **Liên hệ .NET:** tương đương `ThreadLocal<T>` hoặc `[ThreadStatic]` của .NET. Còn `AsyncLocal<T>` của .NET tự chảy theo `async/await` sang thread khác, điều mà `ThreadLocal` của Java **không** làm (xem sự cố 2 ở 10.4).

**Bước 1: dữ liệu không nằm trong `ThreadLocal`, mà nằm trong `Thread`.** Nhiều người tưởng bên trong `ThreadLocal` là một `Map<Thread, Value>`. Thực tế thì ngược lại: mỗi object `Thread` có một map riêng kiểu `ThreadLocalMap`, và object `ThreadLocal` chỉ đóng vai **key** để tra trong map đó.

Đi theo `get()`: lấy map của thread hiện tại; nếu có map thì tra với key là chính object `ThreadLocal` đang được gọi; tìm thấy thì trả value, không thấy thì khởi tạo giá trị ban đầu (mặc định `null`). `set()` cũng vậy: lấy map của thread hiện tại, chưa có thì tạo, rồi ghi cặp (object `ThreadLocal` này, value) vào.

Hệ quả quan trọng: mỗi thread chỉ chạm vào map của chính nó, nên không cần lock. Bên trong, `ThreadLocalMap` là một bảng băm kiểu **open addressing**: khi ô cần ghi đã bị chiếm thì thử ô kế tiếp, thay vì nối danh sách như `HashMap`.

**Nếu muốn nhìn trong mã nguồn:** mã nguồn thật (JDK, `ThreadLocal.get` và `ThreadLocal.set`; bản JDK 26 tách thêm tham số `Thread t` để hỗ trợ carrier thread, logic giống JDK 21). Đây là phần để đối chiếu, không cần nhớ:

```java
private T get(Thread t) {                       // t = Thread.currentThread()
    ThreadLocalMap map = getMap(t);             // map riêng của thread t
    if (map != null) {
        ThreadLocalMap.Entry e = map.getEntry(this);   // dùng CHÍNH object ThreadLocal làm key
        if (e != null) {
            @SuppressWarnings("unchecked")
            T result = (T) e.value;
            return result;
        }
    }
    return setInitialValue(t);                  // chưa có → initialValue() (mặc định null)
}

private void set(Thread t, T value) {
    ThreadLocalMap map = getMap(t);
    if (map != null) {
        map.set(this, value);
    } else {
        createMap(t, value);
    }
}
```

> 📎 **Để tra mã nguồn (không cần thuộc):** map của thread nằm ở field `Thread.threadLocals` (lấy qua `getMap(t)`); mỗi ô của map là `ThreadLocal.ThreadLocalMap.Entry`.

**Bước 2: key là weak reference, value là strong reference.** Trước hết cần phân biệt hai loại reference. Một **strong reference** là reference thông thường: chừng nào còn nó, GC không được thu hồi object. Một **weak reference** thì không giữ object sống: nếu ngoài nó ra không còn strong reference nào khác, GC được phép thu hồi object và weak reference trở thành `null`.

Mỗi ô (entry) trong `ThreadLocalMap` bản thân là một `WeakReference` trỏ tới object `ThreadLocal`, nên **key** được giữ bằng weak reference. Còn **value** được giữ bằng một field thường, tức strong reference. Mã nguồn thật của ô này, để đối chiếu:

```java
static class Entry extends WeakReference<ThreadLocal<?>> {
    /** The value associated with this ThreadLocal. */
    Object value;                               // STRONG reference

    Entry(ThreadLocal<?> k, Object v) {
        super(k);                               // key: WEAK reference tới ThreadLocal
        value = v;
    }
}
```

Vẽ lại chuỗi ai giữ ai trong bài toán 10.1:

```
 Thread "http-nio-8080-exec-7"  (sống bằng tuổi thọ ứng dụng)
  └── ThreadLocalMap
         └── mảng entry
               entry ── key   ··(weak)··▶ UserContext.CURRENT (ThreadLocal, giữ bởi field static)
                     └─ value ──(strong)──▶ "admin"
```

Ý nghĩa của weak key: nếu ngoài map ra không ai giữ object `ThreadLocal` nữa, GC thu hồi nó và key của entry thành `null`. Entry như vậy gọi là **stale entry** (entry ôi). Nhưng value vẫn còn đó, được entry giữ bằng strong reference, cho tới khi xảy ra một trong ba việc: thread chết; map tình cờ dọn stale entry trong một lần `get/set/remove` sau đó; hoặc bạn gọi `remove()`.

**Bước 3: tái hiện sự cố ở 10.1 từng bước.** Theo dõi thread `exec-7` của Tomcat qua hai request:

| Bước | Request | Hành động trên thread `exec-7` | Giá trị trong map | Giải thích |
|---|---|---|---|---|
| 1 | R1 (admin) | `UserContext.set("admin")` | `"admin"` | |
| 2 | R1 | Service ném exception | `"admin"` | Dòng `clear()` ở cuối method bị bỏ qua. |
| 3 | R1 | Tomcat trả 500, thread về pool | `"admin"` | Thread không chết nên map không chết. |
| 4 | R2 (chưa đăng nhập) | Filter xác thực thất bại, **không gọi `set`** | `"admin"` | |
| 5 | R2 | `UserContext.get()` | → `"admin"` | Lộ quyền admin. |

Mấu chốt ở bước 3: thread của pool không chết sau mỗi request, nên map của nó, và giá trị `"admin"` trong đó, sống sang request tiếp theo. Ở bước 4, request ẩn danh không ghi đè gì, nên ở bước 5 nó đọc được giá trị cũ.

**Bước 4: vì sao weak key không cứu được tình huống này?** Weak key chỉ giúp khi object `ThreadLocal` không còn ai giữ. Nhưng `ThreadLocal` thường được khai báo `static final`, nên class luôn giữ strong reference tới nó. Kết quả là key không bao giờ bị GC, entry không bao giờ thành stale, và cơ chế tự dọn không bao giờ được kích hoạt.

Còn một hậu quả về bộ nhớ khi redeploy webapp trên Tomcat. Value là object thuộc class do **ClassLoader** của webapp nạp. Thread của container (sống qua các lần redeploy) giữ value; value giữ class của nó; class giữ ClassLoader đã nạp nó; ClassLoader giữ toàn bộ class và biến static của phiên bản ứng dụng cũ. Vậy là cả phiên bản cũ không được GC dọn. Sau vài lần redeploy sẽ ra `OutOfMemoryError: Metaspace`. Tomcat có cảnh báo riêng cho tình huống này: "created a ThreadLocal ... but failed to remove it".

**Cách sửa bắt buộc:** gọi `remove()` trong `finally`, ngay tại chỗ đã `set`, để dọn dẹp chạy bất kể có exception hay không:

```java
public void doFilter(ServletRequest req, ServletResponse res, FilterChain chain)
        throws IOException, ServletException {
    try {
        UserContext.set(extractUser(req));
        MDC.put("traceId", traceIdOf(req));
        chain.doFilter(req, res);
    } finally {
        UserContext.clear();         // ThreadLocal.remove(), chạy cả khi có exception
        MDC.clear();
    }
}
```

### 10.3. Vì sao thiết kế như vậy — trade-off

- **Vì sao map nằm trong `Thread`?** Nếu là một `Map<Thread, Value>` toàn cục thì mọi truy cập đều phải đồng bộ, và thread đã chết vẫn bị map giữ lại. Đặt map trong `Thread` thì truy cập không cần lock, và khi thread chết, toàn bộ map chết theo. Cái giá là thread sống lâu (như thread của pool) sẽ giữ value lâu.
- **Vì sao key weak mà value strong?** Key weak để khi code không còn dùng một `ThreadLocal` nữa (object bị bỏ), entry có thể được nhận ra là rác và dọn dần. Value thì không thể weak, vì khi đó GC có thể thu hồi value trong lúc `ThreadLocal` vẫn đang được dùng, và `get()` trả về `null` một cách bất ngờ. Cái giá là value sống cho tới khi có người dọn, nên trách nhiệm gọi `remove()` thuộc về bạn.
- **`ThreadLocal` hay truyền tham số?** `ThreadLocal` tiện cho context xuyên qua nhiều tầng (security, transaction, traceId). Nhưng thực chất nó là một "biến toàn cục ẩn": khó test, dễ rò, và gắn chặt với giả định "một request chạy trên một thread". Giả định này gãy ngay khi có `@Async`, `CompletableFuture` hay reactive.

### 10.4. Khi chạy thật (production): lỗi hay gặp, triệu chứng, cách phát hiện, cách sửa

**Sự cố 1: rò dữ liệu giữa các request.** Triệu chứng: thỉnh thoảng người dùng thấy dữ liệu của người khác, không tái hiện được, và thường xuất hiện ngay sau một lỗi 500. Chẩn đoán: tìm mọi chỗ gọi `ThreadLocal.set` và kiểm tra xem có `remove()` trong `finally` không; thêm log giá trị context ở đầu request (trước khi `set`) để bắt trường hợp đã có giá trị sẵn từ request trước. Cách sửa: dùng `try/finally` ở filter hoặc interceptor. Nếu dùng `HandlerInterceptor`, hãy dọn trong `afterCompletion` (luôn chạy), không dọn ở `postHandle` (không chạy khi có exception).

**Sự cố 2: mất context trong `@Async`.** Triệu chứng: method `@Async` gửi email xác nhận lệnh ghi log không có `traceId`, `SecurityContextHolder.getContext().getAuthentication()` trả về `null`, và method không tham gia transaction của người gọi. Nguyên nhân: task chạy trên một thread khác, mà `ThreadLocal` thì gắn với thread cũ. Cách sửa: cấu hình một `TaskDecorator` cho `ThreadPoolTaskExecutor` để chụp context ở thread gọi rồi set/clear nó ở thread chạy; hoặc dùng context propagation của Micrometer; riêng Spring Security có sẵn `DelegatingSecurityContextExecutor`.

**Sự cố 3: Metaspace OOM sau nhiều lần redeploy.** Triệu chứng: mỗi lần redeploy WAR trên Tomcat, Metaspace tăng mà không giảm, và log Tomcat có cảnh báo "failed to remove it ... memory leak". Cách phát hiện: lấy heap dump, tìm các `WebappClassLoader` cũ và xem đường đi từ chúng tới GC root, sẽ thấy đi qua `Thread.threadLocals`. Cách sửa: `remove()` đúng chỗ. Với Spring Boot fat jar, mỗi JVM chạy một ứng dụng và không redeploy nóng, nên vấn đề này ít gặp.

### 10.5. Chuỗi follow-up interviewer hay hỏi tiếp

**Hỏi: Leak là vì key là strong reference, đúng không?**
Ngược lại: key là weak, value mới là strong. Leak xảy ra vì value sống theo thread, mà thread của pool thì sống mãi. Thêm nữa, với `static ThreadLocal`, key không bao giờ bị GC, nên cơ chế dọn stale entry cũng không giúp được gì.

**Hỏi: `InheritableThreadLocal` có giải quyết được việc truyền context sang thread pool không?**
Không. Nó chỉ sao chép giá trị từ thread cha sang thread con **tại thời điểm tạo thread con**. Worker của pool chỉ được tạo một lần, mang theo context của đúng cái task đã kích hoạt việc tạo nó, rồi mọi task sau chạy trên worker đó đều nhận nhầm context cũ này. Với pool, phải truyền context theo **task** (bằng decorator), không phải theo thread.

**Hỏi: `remove()` khác `set(null)` thế nào?**
`set(null)` vẫn giữ entry trong map, chỉ là value bằng null, và key vẫn chiếm chỗ. `remove()` xóa hẳn entry, và còn dọn các stale entry ở gần đó. Luôn dùng `remove()`.

**Hỏi: `SecurityContextHolder` và `@Transactional` liên quan gì tới `ThreadLocal`?**
`SecurityContextHolder` mặc định lưu thông tin đăng nhập trong `ThreadLocal`. Spring cũng lưu connection và trạng thái transaction hiện tại trong `ThreadLocal` (một "bản đồ tài nguyên gắn với thread"). Đó là lý do transaction không lan sang thread khác, và method `@Async` chạy bên ngoài transaction của người gọi.

**Hỏi: Có gì thay được `ThreadLocal` khi dùng virtual thread?**
`ScopedValue` (preview ở Java 21, chính thức từ JDK 25). Giá trị của nó bất biến và gắn với một phạm vi thực thi, ví dụ `ScopedValue.where(USER, u).run(...)`. Ra khỏi phạm vi đó thì giá trị tự hết hiệu lực, nên không thể rò. Nó cũng được chia sẻ rất rẻ cho các thread con trong structured concurrency.

### 10.6. Trả lời mẫu

**Bản 30 giây.** *"Dữ liệu của `ThreadLocal` nằm trong `ThreadLocalMap` của từng `Thread`; bản thân `ThreadLocal` chỉ là key. Key được giữ bằng weak reference nhưng value thì bằng strong reference. Trong thread pool, thread sống mãi nên value sống mãi, và vì `ThreadLocal` thường là static nên weak key cũng vô dụng. Hậu quả tệ nhất là request sau đọc được dữ liệu của request trước, nên tôi luôn `remove()` trong `finally`. Context cũng không tự đi theo sang `@Async`, phải truyền bằng `TaskDecorator`."*

**Bản 2 phút.** *"`get()` lấy `ThreadLocalMap` của thread hiện tại rồi dùng chính object `ThreadLocal` làm key để tra trong bảng băm riêng đó, nên không cần lock. Mỗi entry giữ key bằng weak reference còn value là một field thường, tức strong reference. Thiết kế này nhằm để khi thread chết thì map chết theo, và khi một `ThreadLocal` bị bỏ thì entry của nó dần được dọn.*

*Nhưng Tomcat có 200 thread sống suốt đời ứng dụng, và `ThreadLocal` thường là static nên key không bao giờ bị GC: value nằm đó cho tới khi có ai gọi `remove`. Kịch bản thật: request của admin `set` user rồi ném exception, bỏ qua lệnh `clear`; request ẩn danh sau đó chạy trên cùng thread, không `set` gì, và `get` ra admin. Khi redeploy WAR, value còn giữ ClassLoader cũ, gây Metaspace OOM.*

*Vì vậy tôi luôn set và remove trong cùng một `try/finally` ở filter hoặc trong `afterCompletion`, không dùng `InheritableThreadLocal` với pool, và truyền context sang `@Async` bằng `TaskDecorator`."*

▶ Chạy thử: [`threadlocal/ThreadLocalLeakDemo.java`](../03-concurrency/examples/src/main/java/com/tutorial/concurrency/threadlocal/ThreadLocalLeakDemo.java) — quên `remove()` trong pool, request ẩn danh thấy tài khoản của request trước.

📖 Bản full: [Phần 8 của file 3.1](../03-concurrency/01-thread-co-ban-va-dong-bo.md#phần-8-threadlocal-và-memory-leak-trong-thread-pool)

---

## Các câu hỏi nhanh

**1. Có mấy cách tạo thread? `Runnable` khác `Callable` thế nào? Vì sao nên giao task cho `ExecutorService` thay vì `extends Thread`?**
Câu trả lời kinh điển là **có 4 cách**, chia làm hai nhóm: hai cách đầu tạo thread trực tiếp, hai cách sau dùng tới kết quả trả về hoặc thread pool.

1. **Kế thừa `Thread`** và override `run()`.

   ```java
   class Worker extends Thread { public void run() { process(); } }
   new Worker().start();
   ```

2. **Implement `Runnable`** rồi truyền vào constructor của `Thread` (thường viết bằng lambda).

   ```java
   new Thread(() -> process(), "worker-1").start();
   ```

3. **Implement `Callable<V>`** để có kết quả trả về, bọc trong `FutureTask` (vừa là `Runnable` vừa là `Future`) rồi giao cho `Thread`.

   ```java
   FutureTask<Integer> task = new FutureTask<>(() -> computeTotal());
   new Thread(task).start();
   Integer total = task.get();                  // chặn chờ kết quả
   ```

4. **Giao task cho thread pool** qua `ExecutorService`, nhận lại `Future`. Đây là cách nên dùng trong code thật.

   ```java
   ExecutorService pool = Executors.newFixedThreadPool(4);   // production: tự tạo ThreadPoolExecutor có giới hạn (Phần 6)
   Future<Integer> f = pool.submit(() -> computeTotal());
   ```

Từ Java 21 có thêm virtual thread (`Thread.ofVirtual()`, `Thread.startVirtualThread`, Phần 9). Lưu ý cho đúng bản chất: chỉ có **một** cách thật sự tạo ra thread là gọi `start()` trên một object `Thread`; `Runnable` và `Callable` chỉ mô tả **việc cần làm**, còn pool là nơi tạo sẵn và tái sử dụng các object `Thread`. Nói được ý này là điểm cộng.

`Runnable.run()` không trả kết quả và không được ném checked exception; `Callable<V>.call()` trả về `V` và được ném `Exception`. Giao task cho `ExecutorService` có ba lợi ích. Một là tách "công việc" khỏi "cách chạy nó": hôm nay chạy trên pool, mai đổi sang virtual thread mà không phải sửa logic. Hai là không chiếm mất suất kế thừa duy nhất của class (Java chỉ cho `extends` một class). Ba là tái sử dụng thread, vì platform thread rất đắt: mỗi cái có stack native khoảng 1 MB và phải nhờ hệ điều hành tạo ra.

**2. `start()` khác `run()` thế nào?**
`start()` yêu cầu JVM tạo một thread mới; thread mới đó gọi `run()`, còn thread hiện tại đi tiếp ngay lập tức. Gọi `run()` trực tiếp chỉ là gọi một method bình thường trên thread hiện tại, không có gì chạy song song cả. Gọi `start()` lần thứ hai trên cùng một object sẽ ném `IllegalThreadStateException`.

**3. Sáu trạng thái của thread là gì? Thread đang chờ đọc socket ở trạng thái nào?**
Sáu trạng thái là `NEW`, `RUNNABLE`, `BLOCKED`, `WAITING`, `TIMED_WAITING`, `TERMINATED` (danh sách đánh số kèm việc gì đưa thread vào từng trạng thái nằm ở bước 3 của Phần 1). `BLOCKED` chỉ dành cho thread chờ vào `synchronized`; thread chờ `ReentrantLock` là `WAITING` vì nó dùng `park`. Thread đang đọc socket lại là `RUNNABLE`, vì từ góc nhìn của JVM nó đang ở trong một lời gọi native. Điều này quan trọng khi đọc thread dump: 200 thread `RUNNABLE` cùng dừng ở `socketRead` nghĩa là chúng đang chờ downstream, chứ không phải CPU đang bận.

**4. Interrupt hoạt động thế nào? Xử lý `InterruptedException` ra sao?**
Interrupt là cơ chế hủy **hợp tác**: `t.interrupt()` chỉ bật một cờ trên thread `t`, còn `t` tự quyết định khi nào dừng. Nếu `t` đang chặn ở `sleep`, `wait`, `join`, `BlockingQueue.take`... thì nó bị đánh thức bằng `InterruptedException`, và **cờ bị xóa** ngay lúc exception được ném. Vì cờ đã bị xóa, exception là dấu vết duy nhất còn lại, nên bạn chỉ có hai lựa chọn đúng: ném tiếp nó, hoặc gọi `Thread.currentThread().interrupt()` để bật lại cờ rồi thoát. Nuốt im lặng (chỉ `e.printStackTrace()`) sẽ làm `shutdownNow()` không tắt được task. Còn `Thread.stop()` bị loại bỏ vì nó dừng thread ở một điểm bất kỳ và để state dở dang; từ Java 20 nó ném `UnsupportedOperationException`.

**5. Daemon thread là gì?**
Là thread mà JVM không chờ khi thoát: JVM kết thúc ngay khi mọi thread non-daemon kết thúc, lúc đó các daemon thread bị dừng đột ngột và khối `finally` của chúng không được đảm bảo chạy. Vì thế đừng dùng daemon thread để ghi dữ liệu. Thread của `Executors.newFixedThreadPool` là non-daemon, nên quên gọi `shutdown()` thì chương trình không thoát. Virtual thread thì luôn là daemon.

**6. `CountDownLatch` khác `CyclicBarrier` thế nào?**
Hai lớp này thuộc nhóm **synchronizer** (bộ đồng bộ) của `java.util.concurrent`, gồm **4 lớp hay được hỏi**: `CountDownLatch` (chờ N sự kiện, dùng một lần), `CyclicBarrier` (N thread chờ nhau, dùng lại được), `Semaphore` (giới hạn N truy cập đồng thời, câu 7) và `Phaser` (như barrier nhưng số thread tham gia thay đổi được giữa các vòng). Ít gặp hơn còn có `Exchanger` (hai thread đổi dữ liệu cho nhau tại một điểm hẹn). `CountDownLatch` và `Semaphore` được xây trực tiếp trên AQS giống như `ReentrantLock` (Phần 4), còn `CyclicBarrier` dùng bên trong một `ReentrantLock` cộng một `Condition`. Code ngắn cho hai lớp đầu:

```java
CountDownLatch ready = new CountDownLatch(3);         // chờ 3 service khởi động
for (Service s : services) pool.execute(() -> { try { s.start(); } finally { ready.countDown(); } });
ready.await(30, TimeUnit.SECONDS);                     // main chặn tới khi đếm về 0 (hoặc hết hạn)

CyclicBarrier barrier = new CyclicBarrier(4, () -> mergePartialResults());  // chạy khi đủ 4
// mỗi worker, sau khi xử lý xong phần của mình ở mỗi vòng:
barrier.await();                                       // chờ 3 worker còn lại rồi cùng sang vòng sau
```

Chi tiết từng lớp như sau. `CountDownLatch(N)` là một bộ đếm lùi chỉ dùng được một lần. Thread gọi `countDown()` không bị chặn; thread gọi `await()` chờ tới khi bộ đếm về 0. Nó dùng để chờ N sự kiện (ví dụ chờ 3 service con khởi động xong), hoặc làm "cổng xuất phát" cho nhiều thread trong test. Luôn gọi `countDown()` trong `finally` và `await` có timeout. Còn `CyclicBarrier(N)` là N thread **chờ lẫn nhau** tại một điểm hẹn; khi đủ N thread thì tất cả cùng đi tiếp, barrier tự reset để dùng cho vòng sau, và có thể chạy một "barrier action" mỗi khi đủ người.

**7. `Semaphore` dùng khi nào? Có bẫy gì?**
Dùng để giới hạn số truy cập đồng thời vào một tài nguyên, ví dụ API đối tác chỉ cho 10 kết nối cùng lúc: `tryAcquire(500, MILLISECONDS)` rồi `try { call(); } finally { release(); }`. Bẫy nằm ở chỗ semaphore **không có owner**: thread nào cũng `release` được, kể cả thread chưa từng `acquire`. Vì vậy một lần `release` thừa (ví dụ vẫn `release` khi `acquire` đã thất bại) làm số permit tăng vượt con số ban đầu, và giới hạn của bạn âm thầm bị nới ra. Đây cũng là công cụ giới hạn downstream khi dùng virtual thread.

**8. `BlockingQueue` có những method nào và khác nhau ra sao?**
Có bốn nhóm, khác nhau ở cách phản ứng khi không làm được ngay (queue đầy khi thêm, rỗng khi lấy): ném exception (`add`, `remove`); trả về giá trị đặc biệt (`offer` trả `false`, `poll` trả `null`); chặn chờ (`put`, `take`); chặn có thời hạn (`offer(e, timeout)`, `poll(timeout)`). Về các cài đặt: `ArrayBlockingQueue` có giới hạn và dùng một lock; `LinkedBlockingQueue` mặc định gần như vô hạn và dùng hai lock tách riêng cho đầu ghi và đầu đọc; `SynchronousQueue` không có sức chứa, mỗi `put` phải chờ một `take`. Để dừng consumer một cách gọn gàng, dùng "poison pill" (một phần tử đặc biệt báo hiệu kết thúc) hoặc interrupt.

**9. `CopyOnWriteArrayList` dùng khi nào?**
Mỗi lần ghi, nó chép toàn bộ mảng sang một mảng mới, sửa trên mảng mới rồi đổi reference (volatile) sang mảng đó. Nhờ vậy đọc và duyệt không cần khóa, và iterator duyệt trên một ảnh chụp cố định nên không bao giờ ném `ConcurrentModificationException`. Nó hợp với danh sách đọc rất nhiều, ghi rất ít, như danh sách listener. Ghi nhiều thì cực kỳ tốn kém, vì mỗi lần ghi tốn `O(n)` cả bộ nhớ lẫn thời gian.

**10. `@Async` trong Spring có những bẫy gì?**
`@Async` hoạt động qua proxy, nên gọi từ chính class đó (`this.sendEmail()`) sẽ không đi qua proxy và chạy đồng bộ. Method phải là `public` và bean phải do Spring quản lý. Exception từ một method `void` không quay về caller, nên cần cấu hình `AsyncUncaughtExceptionHandler`. Task chạy trên thread khác nên mất các context lưu trong `ThreadLocal` (security, MDC, transaction). Cuối cùng, hãy khai báo một executor riêng có giới hạn thay vì phụ thuộc vào executor mặc định.

**11. Vì sao exception trong task gửi bằng `submit` "biến mất"?**
`submit` bọc task thành `FutureTask`, và `FutureTask.run` bắt mọi `Throwable` rồi lưu vào kết quả. Nó chỉ ném lại (bọc trong `ExecutionException`) khi có người gọi `get()`. Không ai gọi `get()` thì không có dòng log nào. Với `execute` thì khác: exception thoát ra khỏi worker, được `UncaughtExceptionHandler` in ra, và worker đó chết rồi được thay bằng worker mới. Cách phòng: luôn xử lý kết quả của `Future`, bọc thân task bằng `try/catch` có log, hoặc override `afterExecute`.

**12. `ForkJoinPool` và work stealing là gì?**
Trong `ForkJoinPool`, mỗi worker có một hàng đợi hai đầu (deque) riêng. Worker tự đẩy và lấy task con ở một đầu theo kiểu LIFO, để tận dụng dữ liệu còn nóng trong cache. Worker nào rảnh thì "ăn trộm" task từ đầu kia của deque worker khác theo kiểu FIFO; task ở đầu này thường là task lớn, nên trộm một lần được nhiều việc. Mô hình này hợp với bài toán chia để trị (`RecursiveTask`) và parallel stream. Common pool có số thread khoảng số CPU trừ một và dùng chung toàn JVM, nên đừng đặt việc chặn I/O vào đó.

**13. Safe publication là gì? Kể vài cách.**
Là cách đưa một object sang thread khác sao cho thread đó chắc chắn thấy object ở trạng thái đã khởi tạo đầy đủ, không phải dở dang như ví dụ DCL ở Phần 2. Các cách: khởi tạo trong static initializer; gán vào field `volatile` hoặc `AtomicReference`; gán vào field `final` của một object đã khởi tạo đúng; gán trong khối được bảo vệ bởi một lock mà bên đọc cũng dùng; đưa qua concurrent collection hoặc `BlockingQueue`. Riêng object immutable (mọi field là `final`, không rò `this` trong constructor) thì an toàn ngay cả khi được publish qua data race.

**14. Làm sao in số chẵn, lẻ xen kẽ bằng hai thread?**
Dùng một lock và một biến chung `n`. Mỗi thread lặp: `synchronized (lock) { while (n là lượt của thread kia) lock.wait(); in n; n++; lock.notifyAll(); }`. Interviewer sẽ chấm ba điểm: điều kiện được kiểm tra trong `while` chứ không phải `if`; `notifyAll` được gọi sau khi đã đổi state; và có điều kiện dừng để không thread nào bị bỏ lại chờ mãi ở lượt cuối. Phương án gọn hơn là dùng hai `Semaphore` chuyền lượt qua lại cho nhau, hoặc `ReentrantLock` với hai `Condition`.

---

## Tự kiểm tra

Đọc từng câu, tự trả lời thành tiếng trong khoảng 1–2 phút, rồi mở mục tương ứng để đối chiếu.

1. Vì sao `count++` không thread-safe? Chỉ ra ba bước đọc–cộng–ghi và vẽ timeline mất cập nhật. → [Phần 1](#1-race-condition-synchronized-và-monitor)
2. Monitor nằm ở đâu? Thin lock và inflated lock khác nhau thế nào? Entry set và wait set chứa thread ở trạng thái nào? → [Phần 1](#1-race-condition-synchronized-và-monitor)
3. `synchronized` đảm bảo hai điều gì? Vì sao getter cũng phải đồng bộ? → [Phần 1](#1-race-condition-synchronized-và-monitor)
4. Vì sao vòng `while (!stop)` có thể chạy mãi? JIT đã làm gì? → [Phần 2](#2-java-memory-model-visibility-reordering-happens-before-volatile)
5. Kể các quy tắc happens-before và lập luận vì sao ghi volatile "chở theo" các ghi thường trước nó. → [Phần 2](#2-java-memory-model-visibility-reordering-happens-before-volatile)
6. Vẽ timeline cho thấy vì sao DCL thiếu `volatile` trả về object dở dang. → [Phần 2](#2-java-memory-model-visibility-reordering-happens-before-volatile)
7. Mô tả vòng CAS bên trong `incrementAndGet`. Vì sao lambda của `updateAndGet` không được có side effect? → [Phần 3](#3-cas-atomic-và-longadder)
8. ABA là gì, khi nào gây hại, sửa thế nào? → [Phần 3](#3-cas-atomic-và-longadder)
9. `LongAdder` hoạt động ra sao? Vì sao không dùng nó để sinh ID? → [Phần 3](#3-cas-atomic-và-longadder)
10. Trace `state` và hàng đợi AQS khi T1 lock hai lần, T2 chờ, T3 chen hàng. Fair khác unfair ở điều kiện nào? → [Phần 4](#4-reentrantlock-aqs-và-so-sánh-với-synchronized)
11. Vì sao `lock()` đặt ngoài `try`? Thread chờ `ReentrantLock` có trạng thái gì? → [Phần 4](#4-reentrantlock-aqs-và-so-sánh-với-synchronized)
12. Đọc một thread dump có deadlock: dòng nào cho biết vòng tròn? Bốn điều kiện Coffman và cách phá từng điều kiện. → [Phần 5](#5-deadlock)
13. Thread-starvation deadlock là gì và vì sao `jstack` không báo? → [Phần 5](#5-deadlock)
14. Đi qua bốn câu hỏi của `ThreadPoolExecutor.execute` với 7 task, core 2, max 4, queue 2. Vì sao queue không giới hạn làm max vô nghĩa? → [Phần 6](#6-threadpoolexecutor)
15. So sánh bốn reject policy. Pool nên có bao nhiêu thread và cái gì thật sự giới hạn con số đó? → [Phần 6](#6-threadpoolexecutor)
16. Callback `thenApply` chạy trên thread nào trong hai trường hợp? Vì sao không đặt I/O lên common pool? → [Phần 7](#7-completablefuture)
17. Lỗi lan qua pipeline CF thế nào? Vì sao `orTimeout` không giải phóng thread? → [Phần 7](#7-completablefuture)
18. Trace `put` với `"FPT"` và `"BB"`: nhánh CAS và nhánh `synchronized`. Vì sao CHM cấm null? → [Phần 8](#8-concurrenthashmap)
19. Mount/unmount và pinning: khi virtual thread chặn, nó có những đường nào và đường nào là pinning? Vì sao bật virtual thread làm lỗi Hikari? → [Phần 9](#9-virtual-threads)
20. Vì sao `ThreadLocal` leak trong pool dù key là weak reference? Kể kịch bản rò dữ liệu giữa hai request. → [Phần 10](#10-threadlocal-và-memory-leak-trong-thread-pool)
