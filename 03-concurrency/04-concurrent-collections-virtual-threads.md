# 3.4. Concurrent Collections, Synchronizers và Virtual Threads

> Mức độ ưu tiên: ⭐⭐⭐ (rất hay hỏi) — Thời gian ôn đề xuất: 5–6 giờ

## Mục lục

- [Checklist kiến thức cần nắm](#checklist-kiến-thức-cần-nắm)
- [Phần 1: ConcurrentHashMap internals](#phần-1-concurrenthashmap-internals)
- [Phần 2: CopyOnWriteArrayList và các collection khác](#phần-2-copyonwritearraylist-và-các-collection-khác)
- [Phần 3: BlockingQueue và producer–consumer](#phần-3-blockingqueue-và-producerconsumer)
- [Phần 4: Synchronizers — CountDownLatch, CyclicBarrier, Semaphore, Phaser, Exchanger](#phần-4-synchronizers--countdownlatch-cyclicbarrier-semaphore-phaser-exchanger)
- [Phần 5: Virtual Threads (Project Loom, Java 21)](#phần-5-virtual-threads-project-loom-java-21)
- [Phần 6: Structured Concurrency và Scoped Values](#phần-6-structured-concurrency-và-scoped-values)
- [Phần 7: Các bài toán kinh điển](#phần-7-các-bài-toán-kinh-điển)
- [Góc nhìn từ .NET](#góc-nhìn-từ-net)
- [Câu hỏi phỏng vấn thường gặp](#câu-hỏi-phỏng-vấn-thường-gặp)
- [Bẫy thường gặp & câu hỏi follow-up](#bẫy-thường-gặp--câu-hỏi-follow-up)
- [Bài tập thực hành](#bài-tập-thực-hành)
- [Tài liệu tham khảo](#tài-liệu-tham-khảo)

## Checklist kiến thức cần nắm

- [ ] Giải thích được vì sao `HashMap` không thread-safe (mất cập nhật, và vòng lặp vô hạn khi resize ở Java 7).
- [ ] So sánh được `Hashtable` / `Collections.synchronizedMap` với `ConcurrentHashMap`.
- [ ] Mô tả được CHM Java 7: `Segment` (kế thừa `ReentrantLock`), `concurrencyLevel`.
- [ ] Mô tả được CHM Java 8+: mảng `Node`, CAS cho bin rỗng, `synchronized` trên node đầu bin, treeify, resize nhiều thread cùng giúp (`ForwardingNode`), đếm size kiểu `LongAdder`.
- [ ] Giải thích được vì sao CHM không cho phép `null` key/value.
- [ ] Phân biệt iterator weakly consistent với fail-fast, và biết `size()` chỉ là ước lượng.
- [ ] Dùng đúng các thao tác nguyên tử `putIfAbsent`, `computeIfAbsent`, `compute`, `merge`, và biết các pitfall của chúng.
- [ ] Giải thích được `CopyOnWriteArrayList`, snapshot iterator, và khi nào nên dùng.
- [ ] Thuộc bảng method của `BlockingQueue` (ném exception / trả giá trị đặc biệt / chặn / chặn có timeout) và các cài đặt chính.
- [ ] Viết được producer–consumer với poison pill và dừng gọn gàng.
- [ ] Phân biệt `CountDownLatch`, `CyclicBarrier`, `Phaser`; dùng được `Semaphore`; biết `Exchanger` dùng làm gì.
- [ ] Giải thích được virtual thread là gì và khác platform thread thế nào.
- [ ] Mô tả được cơ chế mount/unmount trên carrier thread, continuation, stack nằm trên heap.
- [ ] Giải thích được pinning: nguyên nhân (`synchronized` trước JDK 24, native/FFM) và cách phát hiện.
- [ ] Biết khi nào dùng và không dùng virtual thread; không pool virtual thread; giới hạn tài nguyên bằng `Semaphore`.
- [ ] Nói được `spring.threads.virtual.enabled` (Boot 3.2+) bật những gì.
- [ ] Nói đúng trạng thái theo phiên bản của Structured Concurrency (preview) và Scoped Values (final ở JDK 25).
- [ ] Tự code được: in chẵn lẻ bằng 2 thread, rate limiter, bounded buffer.

---

## Phần 1: ConcurrentHashMap internals

### 1.1. Bài toán: vì sao không dùng HashMap trong môi trường đa luồng

Hệ thống đếm số lệnh theo mã chứng khoán, nhiều thread cùng cập nhật một `HashMap<String, Integer>`. Chạy một lúc, tổng số đếm được ít hơn số lệnh thật, thỉnh thoảng còn mất hẳn một mã. Vì sao?

`HashMap` không có bất kỳ cơ chế đồng bộ nào. Ba loại lỗi có thể xảy ra:

1. **Mất cập nhật (lost update)**: hai thread cùng `put` vào một bin (ô) đang rỗng. Cả hai cùng thấy bin rỗng, cùng tạo node mới, và node ghi sau đè mất node ghi trước.

```
 Thread A: put("VNM", 1)                    Thread B: put("FPT", 1)       bin[5]
 ────────────────────────────────────────   ──────────────────────────    ──────
 tính index → 5, thấy bin[5] == null                                      null
                                            tính index → 5, thấy null     null
 bin[5] = Node("VNM")                                                     VNM
                                            bin[5] = Node("FPT")          FPT   ← "VNM" biến mất
```

2. **`size` sai** và đọc thấy trạng thái dở dang khi map đang resize (mở rộng mảng).
3. **Java 7 trở về trước**: khi resize, node được chuyển sang mảng mới theo kiểu **chèn đầu** (head insertion), làm đảo thứ tự danh sách. Hai thread cùng resize có thể tạo ra **vòng lặp trong linked list**, sau đó `get()` lặp vô hạn, CPU 100%. Java 8 đổi sang giữ nguyên thứ tự (tail insertion) nên không còn vòng lặp, nhưng **vẫn không thread-safe** (vẫn mất dữ liệu).

### 1.2. Các lựa chọn thay thế

- **`Hashtable`**: class cũ, mọi method đều `synchronized` trên chính object. Mỗi lúc chỉ một thread được đọc hoặc ghi.
- **`Collections.synchronizedMap(map)`**: bọc mọi method trong `synchronized(mutex)`. Cũng chỉ một thread mỗi lúc. Thêm một bẫy: khi **duyệt** map, bạn phải tự `synchronized(map)` bao quanh, nếu không có thể gặp `ConcurrentModificationException`.
- **`ConcurrentHashMap`** (CHM): khóa theo từng bin cộng CAS, **đọc không khóa**. Nhiều thread ghi vào các bin khác nhau chạy song song hoàn toàn.

> 💡 **Hình dung đời thường**: `Hashtable` giống **một kho hàng chỉ có một cửa và một chìa khóa**: ai muốn lấy hay cất hàng đều phải xếp hàng chờ chìa. `ConcurrentHashMap` giống **kho có hàng trăm ngăn tủ, mỗi ngăn một khóa riêng**: người cất hàng vào ngăn 5 không cản người cất vào ngăn 17; còn người chỉ đến xem hàng thì nhìn qua cửa kính, không cần chìa nào cả.

| | `Hashtable` | `Collections.synchronizedMap` | `ConcurrentHashMap` |
|---|---|---|---|
| Cơ chế | `synchronized` trên mọi method | Bọc mọi method trong `synchronized(mutex)` | Khóa theo bin + CAS |
| Đọc | Có khóa | Có khóa | **Không khóa** |
| Mức đồng thời | Một thread tại một thời điểm | Như trên | Cao |
| Iterator | Fail-fast (`Enumeration` thì không) | Fail-fast, **phải tự `synchronized(map)` khi duyệt** | Weakly consistent, không ném CME |
| `null` key/value | Không | Theo map gốc | **Không** |
| Thao tác ghép nguyên tử | Không | Không | Có (`compute`, `merge`...) |

### 1.3. Java 7: Segment

Bản CHM đầu tiên dùng kỹ thuật **lock striping** (chia khóa thành nhiều sọc):

```
ConcurrentHashMap (Java 7)
 └── Segment[] segments  (mặc định 16 = concurrencyLevel, cố định sau khi tạo)
       Segment extends ReentrantLock
         └── HashEntry[] table  → HashEntry → HashEntry ...
```

Cơ chế:
1. Từ hash của key, chọn ra một segment. Mỗi segment vừa là một `ReentrantLock` vừa chứa một hash table nhỏ.
2. Ghi: `lock()` segment đó, thao tác như một HashMap nhỏ, rồi `unlock()`.
3. Với mặc định 16 segment, tối đa **16 thread ghi đồng thời**.
4. `get()` không khóa, dựa vào `volatile` trên `HashEntry.value` và `HashEntry.next`.
5. `size()`: thử cộng không khóa hai lần; nếu `modCount` thay đổi giữa hai lần thì **khóa tất cả segment** để đếm.

Nhược điểm: số segment cố định từ lúc tạo, tốn bộ nhớ, và độ chia nhỏ khóa bị giới hạn ở con số đó.

### 1.4. Java 8+: CAS + synchronized trên từng bin

Java 8 viết lại hoàn toàn, bỏ segment, đẩy độ chia nhỏ khóa xuống tới **từng bin**:

```
ConcurrentHashMap (Java 8+)
 volatile Node<K,V>[] table
   [0] null
   [1] Node(h,k,v) → Node → Node          (linked list)
   [2] TreeBin → TreeNode (red-black tree) (bin dài ≥ 8 và table ≥ 64)
   [3] ForwardingNode (hash = MOVED)       (bin đã được chuyển sang table mới khi resize)
 volatile int sizeCtl                      (âm = đang init/resize; dương = ngưỡng resize tiếp theo)
 volatile long baseCount + CounterCell[]   (đếm size theo kiểu LongAdder)
```

Đọc sơ đồ: một mảng `table` duy nhất (volatile). Mỗi ô (bin) có thể là: rỗng; một linked list các `Node`; một `TreeBin` (cây đỏ-đen, khi bin quá dài); hoặc một `ForwardingNode` (đánh dấu bin này đã được chuyển sang mảng mới trong lúc resize). `sizeCtl` điều phối việc khởi tạo và resize. `baseCount` cộng `CounterCell[]` dùng để đếm số phần tử theo ý tưởng của `LongAdder` (file 3.2, Phần 8.4).

**Thuật toán `putVal` (đơn giản hóa):**

```
1. hash = spread(key.hashCode())       // trộn bit cao xuống bit thấp, bit dấu = 0
2. loop:
   a. table chưa có → initTable()      // CAS sizeCtl = -1 để chỉ một thread khởi tạo
   b. f = tabAt(i) == null             // bin rỗng
        → casTabAt(i, null, newNode)   // CAS, KHÔNG khóa; thất bại thì loop lại
   c. f.hash == MOVED                  // đang resize
        → helpTransfer()               // thread này đi giúp chuyển dữ liệu
   d. (Java 9+) onlyIfAbsent và node đầu khớp key → trả về luôn không khóa
   e. synchronized (f) {               // khóa CHỈ node đầu của bin
          if (tabAt(i) == f) {         // kiểm tra lại vì có thể đã đổi
              duyệt list: có key → thay value; không → nối cuối
              hoặc TreeBin.putTreeVal
          }
      }
      nếu binCount >= TREEIFY_THRESHOLD (8) → treeifyBin()
                                         (nếu table < 64 thì resize thay vì treeify)
3. addCount(1)                         // CAS baseCount, có tranh chấp → CounterCell; kiểm tra cần resize
```

Giải thích bằng lời các nhánh quan trọng:
- **Bin rỗng (nhánh b)**: trường hợp phổ biến nhất khi map còn thưa. Chỉ cần một lệnh CAS "nếu ô này vẫn null thì đặt node mới vào". Không khóa gì. Nếu thread khác vừa đặt trước (CAS thất bại), vòng lặp chạy lại và lần này sẽ rơi vào nhánh e.
- **Đang resize (nhánh c)**: thay vì đứng chờ, thread **đi giúp** chuyển dữ liệu sang mảng mới.
- **Bin có dữ liệu (nhánh e)**: khóa **chỉ node đầu** của bin đó bằng `synchronized`. Sau khi lấy khóa phải kiểm tra lại node đầu vẫn là `f` (có thể bin đã bị resize hay treeify trong lúc chờ khóa).
- **Bin quá dài**: khi một bin có từ 8 node trở lên (và mảng đủ lớn, từ 64 ô), list được chuyển thành cây đỏ-đen để tìm kiếm `O(log n)` thay vì `O(n)`.

Timeline hai thread ghi vào hai bin khác nhau và cùng một bin:

```
 Thread A: put("VNM")  (bin 5)          Thread B: put("FPT") (bin 17)      Thread C: put("HPG") (bin 5)
 ──────────────────────────────────     ──────────────────────────────    ──────────────────────────────
 bin 5 có dữ liệu → synchronized(f5)    bin 17 rỗng → CAS ✓ (không khóa)   bin 5 → synchronized(f5)
 thêm node                              xong                               → f5 đang bị A giữ → chờ
 nhả khóa f5  ────────────────────────────────────────────────────────────▶ lấy khóa, thêm node
 (A và B chạy hoàn toàn song song; chỉ A và C, cùng bin, mới phải chờ nhau)
```

**`get()`**: hoàn toàn **không khóa**. Nó đọc `table` (volatile), `tabAt` dùng volatile read (`Unsafe.getReferenceAcquire`), và `Node.val`, `Node.next` đều là `volatile`. Khi gặp `ForwardingNode`, nó tìm tiếp trong mảng mới.

**Resize (transfer):**
1. Mảng mới gấp đôi mảng cũ.
2. Công việc được chia thành các đoạn ("stride", tối thiểu 16 bin). **Nhiều thread cùng giúp** (`helpTransfer`), mỗi thread nhận một đoạn bin.
3. Bin nào chuyển xong được thay bằng `ForwardingNode`: `get` gặp nó thì chuyển sang tìm ở mảng mới; `put` vào bin đó thì đi giúp resize.
4. Mỗi bin được tách thành hai list "low" (giữ index `i`) và "high" (sang index `i + n`), giống HashMap Java 8.

**Đếm size:**
- `baseCount` cộng `CounterCell[]` (cùng ý tưởng `LongAdder`), nên `addCount` không thành nút thắt khi nhiều thread cùng thêm phần tử.
- `size()` trả `int` và chỉ là **ước lượng tại thời điểm gọi** khi có cập nhật đồng thời. `mappingCount()` (Java 8) trả `long`, được khuyên dùng thay `size()`.

**`concurrencyLevel`** ở Java 8 chỉ còn là gợi ý kích thước ban đầu, giữ lại để tương thích.

Vì sao Java 8 dùng `synchronized` thay vì `ReentrantLock` như Java 7? Vì dùng monitor của chính node đầu thì không cần tạo thêm một object khóa riêng cho mỗi bin (tiết kiệm bộ nhớ), và JVM đã tối ưu rất tốt cho monitor không có tranh chấp (file 3.1, Phần 5.8).

### 1.5. Vì sao CHM không cho phép null?

Trong môi trường đồng thời, `get(key) == null` là **mơ hồ**: key không tồn tại, hay key tồn tại với value là `null`? Với `HashMap`, bạn có thể gọi tiếp `containsKey(key)` để phân biệt. Nhưng với CHM, giữa hai lời gọi đó thread khác có thể đã thêm hoặc xóa key, nên không có cách phân biệt đáng tin cậy:

```
 Thread A                                    Thread B
 ─────────────────────────────────────────   ─────────────────────────────
 map.get("X") → null   (không có, hay null?)
                                             map.put("X", ...)
 map.containsKey("X") → true
 → kết luận sai: "X có value là null"
```

Doug Lea chọn cấm hẳn `null` để `null` luôn có nghĩa duy nhất là "không có". `put(null, ...)` hoặc `put(k, null)` ném `NullPointerException`.

### 1.6. Thao tác nguyên tử và pitfall

**Bài toán**: mỗi method của CHM đều thread-safe, nhưng **ghép hai lời gọi** lại thì không.

```java
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;

ConcurrentHashMap<String, LongAdder> counts = new ConcurrentHashMap<>();

// SAI — check-then-act, không nguyên tử dù mỗi lời gọi đều thread-safe
if (!counts.containsKey("a")) counts.put("a", new LongAdder());

// SAI — get-then-put làm mất cập nhật
ConcurrentHashMap<String, Integer> c2 = new ConcurrentHashMap<>();
c2.put("a", c2.getOrDefault("a", 0) + 1);

// ĐÚNG
counts.computeIfAbsent("a", k -> new LongAdder()).increment();
c2.merge("a", 1, Integer::sum);             // nguyên tử: chưa có thì 1, có rồi thì cộng
c2.compute("a", (k, v) -> v == null ? 1 : v + 1);
```

Dòng `c2.put("a", c2.getOrDefault("a", 0) + 1)` có cùng vấn đề với `count++` (file 3.1, Phần 5.1): hai thread cùng đọc 5, cùng ghi 6. `merge`, `compute`, `computeIfAbsent` giải quyết bằng cách chạy toàn bộ "đọc, tính, ghi" **trong khi giữ khóa của bin**.

**Pitfall của `compute*`/`merge`:**
1. Hàm được gọi **trong khi giữ khóa của bin**, nên phải **ngắn**: không I/O, không gọi network. Hàm chậm làm nghẽn mọi key khác trong cùng bin (và có thể chặn cả resize).
2. **Không được sửa chính map** bên trong hàm (ví dụ dùng `computeIfAbsent` đệ quy để tính Fibonacci). Java 9+ phát hiện và ném `IllegalStateException("Recursive update")`; Java 8 có thể **treo vĩnh viễn** (bug JDK-8062841).
3. Hàm `compute` trả về `null` nghĩa là **xóa** entry.
4. `computeIfAbsent` trên Java 8 luôn khóa bin, ngay cả khi key đã có (tốn kém với key "nóng"); Java 9 thêm đường tắt kiểm tra node đầu trước khi khóa.

**Bulk operations (Java 8)**: `forEach`, `search`, `reduce` với tham số `parallelismThreshold`, chạy song song trên common pool.

**Iterator weakly consistent**: phản ánh trạng thái tại hoặc sau lúc tạo iterator; có thể thấy hoặc không thấy các thay đổi xảy ra sau đó; **không bao giờ** ném `ConcurrentModificationException`; mỗi phần tử được trả về tối đa một lần. So với iterator **fail-fast** của `HashMap`/`ArrayList`: chúng theo dõi một bộ đếm `modCount` và ném CME nếu thấy collection bị sửa trong lúc duyệt; đó chỉ là cơ chế phát hiện lỗi "cố gắng hết sức", không phải cơ chế đồng bộ.

### 1.7. Các concurrent map/set khác

- **`ConcurrentSkipListMap` / `ConcurrentSkipListSet`**: có sắp xếp, lock-free (dựa trên skip list), các thao tác `O(log n)`. Là phiên bản đồng thời của `TreeMap`/`TreeSet`.
- **`ConcurrentHashMap.newKeySet()`**: một `Set` đồng thời dựa trên CHM.

**Khi phỏng vấn, trả lời gọn như sau:** *"`HashMap` không đồng bộ nên mất cập nhật khi hai thread ghi cùng bin, và ở Java 7 còn có thể tạo vòng lặp vô hạn khi resize. CHM Java 7 chia thành 16 segment, mỗi segment một `ReentrantLock`; Java 8 bỏ segment, bin rỗng thì chèn bằng CAS, bin có dữ liệu thì `synchronized` trên node đầu, bin dài thì chuyển thành cây đỏ-đen, resize thì nhiều thread cùng giúp, còn `get` không khóa nhờ volatile. CHM cấm null vì `get` trả null sẽ mơ hồ mà không có cách kiểm tra nguyên tử. Thao tác ghép như kiểm tra rồi put phải dùng `computeIfAbsent`, `merge`, và hàm truyền vào phải ngắn vì chạy trong khi giữ khóa bin."*

---

## Phần 2: CopyOnWriteArrayList và các collection khác

### 2.1. CopyOnWriteArrayList

**Bài toán**: một `EventBus` giữ danh sách listener. Sự kiện được phát hàng nghìn lần mỗi giây (duyệt danh sách), nhưng listener chỉ được đăng ký lúc khởi động hoặc rất hiếm khi. Nếu dùng `synchronizedList`, mỗi lần duyệt phải khóa cả list. Nếu dùng `ArrayList` thường, một listener tự hủy đăng ký trong lúc đang duyệt sẽ gây `ConcurrentModificationException`.

**`CopyOnWriteArrayList`** ("sao chép khi ghi") giải quyết bằng một ý tưởng đơn giản:

1. Mọi thao tác **ghi** (`add`, `set`, `remove`) **sao chép toàn bộ mảng** bên trong (dưới một khóa), sửa trên bản sao, rồi gán reference mảng mới vào một field `volatile`.
2. Mọi thao tác **đọc** chỉ đọc reference mảng hiện tại, **không khóa**.
3. Iterator duyệt trên **snapshot** của mảng tại lúc tạo iterator: không bao giờ ném CME, không thấy thay đổi xảy ra sau đó. `iterator.remove()` ném `UnsupportedOperationException`.
4. Cái giá: mỗi lần ghi tốn `O(n)` bộ nhớ và thời gian.

```
 Thread đọc (đang duyệt)                     Thread ghi: add(L4)
 ──────────────────────────────────────────  ──────────────────────────────────────────
 it = list.iterator() → snapshot [L1,L2,L3]
 đọc L1                                      khóa; copy [L1,L2,L3] → [L1,L2,L3,L4]
 đọc L2                                      array = mảng mới (volatile); nhả khóa
 đọc L3   ← vẫn duyệt mảng cũ, không thấy L4, không có CME
 (lần duyệt sau mới thấy L4)
```

> 💡 **Hình dung đời thường**: giống **bảng thực đơn in sẵn** trong nhà hàng. Muốn thêm một món, quán in **cả tờ thực đơn mới** rồi thay vào. Khách đang cầm tờ cũ vẫn đọc bình thường, không bị ai giật tờ thực đơn khỏi tay. In lại tốn kém, nhưng nếu thực đơn chỉ đổi mỗi tháng một lần còn khách đọc cả ngày thì rất đáng.

| Phù hợp | Không phù hợp |
|---|---|
| Đọc/duyệt rất nhiều, ghi rất ít, list nhỏ | Ghi thường xuyên, list lớn |
| Danh sách listener/observer, cấu hình, bảng định tuyến | Hàng đợi công việc, cache lớn |

```java
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

public class EventBus {
    private final List<java.util.function.Consumer<String>> listeners = new CopyOnWriteArrayList<>();

    public void subscribe(java.util.function.Consumer<String> l) { listeners.add(l); }

    public void publish(String event) {
        // Duyệt an toàn kể cả khi listener tự hủy đăng ký trong lúc duyệt
        for (var l : listeners) l.accept(event);
    }
}
```

`CopyOnWriteArraySet` dựa trên `CopyOnWriteArrayList` (`contains` là `O(n)`).

> 💡 **Liên hệ .NET**: .NET không có COW list trực tiếp; cách tương đương là `ImmutableList<T>` kết hợp `ImmutableInterlocked` để thay reference nguyên tử.

### 2.2. Bảng chọn collection đồng thời

| Nhu cầu | Lựa chọn |
|---|---|
| Map dùng chung | `ConcurrentHashMap` |
| Map có thứ tự | `ConcurrentSkipListMap` |
| List đọc nhiều ghi ít | `CopyOnWriteArrayList` |
| Queue không chặn, không giới hạn | `ConcurrentLinkedQueue` / `ConcurrentLinkedDeque` (lock-free, thuật toán Michael–Scott) |
| Producer–consumer | `BlockingQueue` (Phần 3) |
| Cache có eviction | Caffeine (không tự viết trên CHM) |

> `Collections.synchronizedList` vẫn có chỗ dùng (ghi nhiều, cần đầy đủ API của `List`), nhưng nhớ: **duyệt phải đặt trong `synchronized(list)`**, và thao tác ghép phải tự khóa.

**Khi phỏng vấn, trả lời gọn như sau:** *"`CopyOnWriteArrayList` sao chép toàn bộ mảng mỗi lần ghi rồi thay reference volatile, còn đọc và duyệt không khóa, iterator chạy trên snapshot nên không bao giờ ném CME. Nó hợp với list nhỏ đọc rất nhiều ghi rất ít, như danh sách listener; ghi thường xuyên thì rất tốn. Cho các nhu cầu khác: map dùng CHM, map có thứ tự dùng `ConcurrentSkipListMap`, queue không chặn dùng `ConcurrentLinkedQueue`, producer–consumer dùng `BlockingQueue`, cache dùng Caffeine."*

---

## Phần 3: BlockingQueue và producer–consumer

### 3.1. Bài toán và ý tưởng

Ở file 3.1 (Phần 6) và 3.2 (Phần 6.6), bạn đã tự viết bounded buffer bằng `wait/notify` và bằng `Condition`, và thấy nó dễ sai thế nào. **`BlockingQueue`** là phiên bản có sẵn, đã được kiểm chứng của đúng thứ đó: một hàng đợi mà thao tác lấy ra sẽ **chờ** khi hàng đợi rỗng, và thao tác thêm vào sẽ **chờ** khi hàng đợi đầy (nếu có giới hạn).

> 💡 **Hình dung đời thường**: `BlockingQueue` giống **băng chuyền giữa bếp và quầy phục vụ** trong nhà hàng. Đầu bếp (producer) đặt món lên băng chuyền; nếu băng chuyền kín chỗ, đầu bếp phải đứng chờ (tự nhiên nấu chậm lại). Nhân viên phục vụ (consumer) lấy món xuống; nếu băng chuyền trống, họ đứng chờ món. Không ai phải liên tục hỏi "có chưa?".

### 3.2. Bảng method (phải nhớ)

Mỗi thao tác có bốn biến thể, khác nhau ở cách phản ứng khi không thực hiện được ngay:

1. **Ném exception**: `add(e)` ném `IllegalStateException` khi đầy; `remove()` ném `NoSuchElementException` khi rỗng.
2. **Trả giá trị đặc biệt**: `offer(e)` trả `false` khi đầy; `poll()` trả `null` khi rỗng.
3. **Chặn (chờ vô hạn)**: `put(e)` chờ tới khi có chỗ; `take()` chờ tới khi có phần tử.
4. **Chặn có timeout**: `offer(e, t, unit)` và `poll(t, unit)` chờ tối đa một khoảng thời gian.

| Thao tác | Ném exception | Trả giá trị đặc biệt | Chặn | Chặn có timeout |
|---|---|---|---|---|
| Thêm | `add(e)` → `IllegalStateException` | `offer(e)` → `false` | `put(e)` | `offer(e, t, unit)` |
| Lấy | `remove()` → `NoSuchElementException` | `poll()` → `null` | `take()` | `poll(t, unit)` |
| Xem | `element()` | `peek()` | Không có | Không có |

`BlockingQueue` không chấp nhận `null` (vì `null` là giá trị đặc biệt mà `poll` dùng để báo "rỗng"). `drainTo(collection, max)` lấy nhiều phần tử một lúc, hiệu quả cho xử lý theo lô (batch).

### 3.3. Các cài đặt

1. **`ArrayBlockingQueue`**: mảng vòng kích thước cố định (bắt buộc truyền capacity), dùng **một** `ReentrantLock` kèm hai `Condition` (đúng như bản tự viết ở file 3.2). Có tùy chọn fair; bộ nhớ được cấp phát trước.
2. **`LinkedBlockingQueue`**: linked list, capacity tùy chọn (**mặc định `Integer.MAX_VALUE`**, gần như vô hạn). Dùng **hai khóa riêng** (`putLock` và `takeLock`), nên producer và consumer chạy song song mà không tranh nhau khóa. Throughput thường cao hơn `ArrayBlockingQueue`, nhưng tạo một node cho mỗi phần tử (thêm việc cho GC).
3. **`LinkedBlockingDeque`**: hàng đợi hai đầu, một khóa. Dùng cho work stealing đơn giản.
4. **`PriorityBlockingQueue`**: không giới hạn, sắp xếp bằng heap, một khóa. `put` không bao giờ chặn.
5. **`DelayQueue`**: phần tử phải implement `Delayed`; `take` chỉ trả về phần tử khi nó đã hết thời gian trì hoãn. Dùng cho hẹn giờ, retry có delay, cache hết hạn.
6. **`SynchronousQueue`**: sức chứa bằng 0, kiểu "trao tay trực tiếp": `put` chờ tới khi có thread `take` nhận. Dùng trong `newCachedThreadPool`.
7. **`LinkedTransferQueue`** (Java 7): không giới hạn, lock-free. Có thêm `transfer(e)` chờ tới khi consumer nhận; tổng quát hóa `SynchronousQueue` và `LinkedBlockingQueue`.

| Lớp | Có giới hạn | Cấu trúc / khóa | Ghi chú |
|---|---|---|---|
| `ArrayBlockingQueue` | Có (bắt buộc capacity) | Mảng vòng, **một** `ReentrantLock` + 2 `Condition` | Tùy chọn fair; bộ nhớ cấp phát trước |
| `LinkedBlockingQueue` | Tùy chọn (mặc định `Integer.MAX_VALUE`) | Linked list, **hai khóa** (`putLock`, `takeLock`), put và take song song | Throughput thường cao hơn ABQ; tạo node cho mỗi phần tử |
| `LinkedBlockingDeque` | Tùy chọn | Một khóa | Deque, dùng cho work stealing đơn giản |
| `PriorityBlockingQueue` | Không | Heap, một khóa | `put` không bao giờ chặn |
| `DelayQueue` | Không | Phần tử implement `Delayed`; `take` chỉ trả khi hết delay | Hẹn giờ, retry có delay, cache hết hạn |
| `SynchronousQueue` | Sức chứa 0 | Trao tay trực tiếp | `put` chờ tới khi có `take`; dùng trong `newCachedThreadPool` |
| `LinkedTransferQueue` (Java 7) | Không | Lock-free | `transfer(e)` chờ tới khi consumer nhận |

### 3.4. Producer–consumer với poison pill

Một vấn đề thường bị bỏ qua: **làm sao báo cho consumer biết là hết việc để dừng?** Consumer đang chặn ở `take()`, nó sẽ chờ mãi. Một cách kinh điển là **poison pill** ("viên thuốc độc"): producer đặt vào hàng đợi một phần tử đặc biệt; consumer lấy được nó thì biết là phải dừng.

```java
import java.util.concurrent.*;

public class ProducerConsumer {
    private static final String POISON = "__STOP__"; // phần tử đặc biệt báo dừng

    public static void main(String[] args) throws Exception {
        BlockingQueue<String> queue = new ArrayBlockingQueue<>(100); // có giới hạn → backpressure
        int consumers = 3;

        try (ExecutorService pool = Executors.newFixedThreadPool(consumers + 1)) {
            // Producer
            pool.submit(() -> {
                try {
                    for (int i = 0; i < 1_000; i++) {
                        queue.put("job-" + i);           // chặn khi đầy → producer tự chậm lại
                    }
                    for (int i = 0; i < consumers; i++) {
                        queue.put(POISON);               // mỗi consumer một viên thuốc độc
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return null;
            });

            // Consumers
            for (int c = 0; c < consumers; c++) {
                pool.submit(() -> {
                    try {
                        while (true) {
                            String job = queue.take();   // chặn khi rỗng
                            if (POISON.equals(job)) break;
                            process(job);
                        }
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                    return null;
                });
            }
        } // close(): chờ tất cả xong
    }

    static void process(String job) { /* xử lý */ }
}
```

Timeline cuối quá trình (3 consumer C1, C2, C3):

```
 Producer                    Queue                         Consumers
 ─────────────────────────   ───────────────────────────   ──────────────────────────────────
 put(job-999)                [..., job-999]
 put(POISON) ×3              [job-999, P, P, P]
                                                           C1 take → job-999 → xử lý
                                                           C2 take → P → break, thoát
                                                           C3 take → P → break, thoát
                                                           C1 take → P → break, thoát
 → mọi consumer đều nhận đúng một viên thuốc độc và dừng; close() trả về
```

Lưu ý:
- So sánh bằng `equals`, hoặc so sánh reference với một object sentinel riêng.
- **Số poison pill = số consumer**. Nếu có nhiều producer, cần đếm (ví dụ bằng `CountDownLatch`) để biết khi nào **tất cả** producer đã xong rồi mới gửi pill.
- Các cách dừng khác: `executor.shutdownNow()` (interrupt các `take()` đang chờ), hoặc `poll(timeout)` kết hợp cờ volatile.
- Trong hệ thống phân tán, producer–consumer thường là Kafka/RabbitMQ. `BlockingQueue` chỉ tồn tại trong một JVM và **mất dữ liệu khi crash**.

> 💡 **Liên hệ .NET**: `BlockingQueue` tương ứng với `BlockingCollection<T>`, và hiện đại hơn là `Channel<T>` (System.Threading.Channels) có `WriteAsync/ReadAsync`, chế độ bounded/unbounded và `BoundedChannelFullMode`, giống `BlockingQueue` cộng reject policy.

**Khi phỏng vấn, trả lời gọn như sau:** *"`BlockingQueue` là hàng đợi mà lấy ra thì chờ khi rỗng, thêm vào thì chờ khi đầy; mỗi thao tác có bốn biến thể: ném exception, trả false hoặc null, chặn, và chặn có timeout. `ArrayBlockingQueue` dùng một khóa và bắt buộc có giới hạn; `LinkedBlockingQueue` dùng hai khóa nên put và take song song, nhưng mặc định gần như không giới hạn nên tôi luôn truyền capacity. Queue có giới hạn tự tạo backpressure cho producer. Để dừng consumer tôi dùng poison pill, mỗi consumer một viên, hoặc `shutdownNow` để interrupt các `take`."*

---

## Phần 4: Synchronizers — CountDownLatch, CyclicBarrier, Semaphore, Phaser, Exchanger

**Synchronizer** là các lớp tiện ích giúp điều phối nhiều thread: "chờ cho tới khi N việc xong", "chờ nhau tại một điểm", "tối đa N thread vào cùng lúc". Mỗi loại giải một bài toán điều phối khác nhau.

### 4.1. CountDownLatch — chờ N sự kiện, dùng một lần

**Bài toán**: ứng dụng khởi động 3 service con song song (kết nối DB, nạp cache, kết nối message broker). Thread chính phải chờ cả 3 sẵn sàng rồi mới mở cổng nhận request.

`CountDownLatch` là một bộ đếm lùi: khởi tạo với số N; các thread gọi `countDown()` để giảm 1; thread nào gọi `await()` sẽ chờ cho tới khi bộ đếm về 0.

> 💡 **Hình dung đời thường**: giống **đếm ngược phóng tên lửa**, hoặc **cổng soát vé chờ đủ 3 chữ ký mới mở**. Mỗi bộ phận xong việc thì ký một chữ (countDown). Đủ chữ ký thì cổng mở, và **không đóng lại được** nữa.

```java
import java.util.concurrent.*;

public class LatchDemo {
    public static void main(String[] args) throws InterruptedException {
        int services = 3;
        CountDownLatch ready = new CountDownLatch(services);
        ExecutorService pool = Executors.newFixedThreadPool(services);

        for (int i = 0; i < services; i++) {
            int id = i;
            pool.submit(() -> {
                try {
                    System.out.println("Khởi động service " + id);
                } finally {
                    ready.countDown();   // luôn countDown trong finally, nếu không await treo mãi
                }
            });
        }

        if (!ready.await(10, TimeUnit.SECONDS)) {   // luôn có timeout
            throw new IllegalStateException("Service khởi động quá lâu");
        }
        System.out.println("Tất cả service đã sẵn sàng");
        pool.shutdown();
    }
}
```

Timeline:

```
 main                         service-0           service-1           service-2         count
 ──────────────────────────   ─────────────────   ─────────────────   ───────────────   ─────
 await(10s) → chờ                                                                       3
                              khởi động, countDown                                      2
                                                                      khởi động, cD     1
                                                  khởi động, cD                         0
 await trả về true ◀──────────────────────────────────────────────────────────────────
 "Tất cả service đã sẵn sàng"
```

**Kết quả chạy**: ba dòng "Khởi động service N" theo thứ tự bất kỳ, rồi luôn là dòng "Tất cả service đã sẵn sàng" ở cuối.

Đặc điểm:
- Bộ đếm chỉ giảm, **không reset được**.
- Một hoặc nhiều thread có thể `await`; bất kỳ thread nào cũng có thể `countDown`. Thread gọi `countDown` **không bị chặn**.
- Use case: chờ khởi tạo xong; "cổng xuất phát" (starting gate) trong test, tức latch với count 1 để thả tất cả thread cùng lúc nhằm tái hiện race condition; chờ N task xong (thay cho `join` từng thread).

### 4.2. CyclicBarrier — N thread chờ nhau tại một điểm, dùng lại được

**Bài toán**: mô phỏng tính rủi ro danh mục theo từng ngày. 3 worker, mỗi worker tính một phần dữ liệu của ngày. Phải đợi **cả 3** tính xong ngày hôm nay, gộp kết quả, rồi **cả 3** mới cùng sang ngày tiếp theo.

`CyclicBarrier` là một điểm hẹn: mỗi thread đến điểm hẹn gọi `await()` và đứng chờ; khi đủ N thread, tất cả cùng được đi tiếp, và barrier **tự reset** cho vòng sau.

> 💡 **Hình dung đời thường**: giống **nhóm leo núi hẹn nhau ở mỗi trạm dừng chân**. Ai đến trước ngồi chờ. Đủ cả nhóm thì trưởng đoàn điểm danh (barrier action), rồi cả nhóm cùng đi tiếp tới trạm sau, và lại hẹn như vậy.

```java
import java.util.concurrent.*;

public class BarrierDemo {
    public static void main(String[] args) {
        int workers = 3;
        // Barrier action chạy MỘT lần mỗi "vòng", bởi thread cuối cùng tới barrier
        CyclicBarrier barrier = new CyclicBarrier(workers, () -> System.out.println("--- Hết một pha, gộp kết quả ---"));

        for (int w = 0; w < workers; w++) {
            int id = w;
            new Thread(() -> {
                try {
                    for (int phase = 0; phase < 3; phase++) {
                        System.out.println("Worker " + id + " xong pha " + phase);
                        barrier.await();          // chờ đủ 3 worker rồi cùng đi tiếp; barrier tự reset
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } catch (BrokenBarrierException e) {
                    // Một thread khác bị interrupt/timeout → barrier "vỡ", mọi thread đang chờ nhận exception này
                    System.err.println("Barrier vỡ");
                }
            }).start();
        }
    }
}
```

**Kết quả chạy**: ba dòng "Worker N xong pha 0" (thứ tự bất kỳ), rồi một dòng "--- Hết một pha, gộp kết quả ---", rồi ba dòng pha 1, lại một dòng gộp, và tương tự cho pha 2. Không bao giờ có dòng "pha 1" nào xuất hiện trước dòng gộp của pha 0.

Timeline của một vòng:

```
 Worker 0               Worker 1               Worker 2               Barrier (cần 3)
 ────────────────────   ────────────────────   ────────────────────   ────────────────
 xong pha 0, await ──▶                                                1/3 đã đến
 (chờ)                  xong pha 0, await ──▶                         2/3
 (chờ)                  (chờ)                  xong pha 0, await ──▶  3/3 → Worker 2 chạy
                                                                      barrier action
 ◀────────────── cả ba cùng được thả, barrier tự reset về 0/3 ──────────────────────
 làm pha 1              làm pha 1              làm pha 1
```

Nếu một thread bị interrupt hoặc hết timeout trong lúc chờ, barrier chuyển sang trạng thái **"vỡ"** (broken): mọi thread đang chờ và sẽ chờ đều nhận `BrokenBarrierException`. Điều này ngăn các thread còn lại chờ mãi một người không bao giờ đến.

| | `CountDownLatch` | `CyclicBarrier` |
|---|---|---|
| Ai chờ ai | Một số thread chờ **sự kiện** (bộ đếm về 0) | Các thread **chờ lẫn nhau** |
| Dùng lại | Không | Có (tự reset sau mỗi vòng; `reset()` thủ công) |
| Thread báo hiệu có bị chặn? | Không (`countDown` trả về ngay) | Có (`await` vừa là "đến" vừa là "chờ") |
| Hành động khi đủ | Không có | Barrier action |
| Khi có lỗi | Không có cơ chế riêng | `BrokenBarrierException` lan tới mọi bên |
| Cài đặt | AQS | `ReentrantLock` + `Condition` |

### 4.3. Semaphore — giới hạn số truy cập đồng thời

**Bài toán**: API của đối tác thanh toán chỉ cho phép tối đa 10 kết nối đồng thời từ hệ thống của bạn. Vượt quá là họ trả lỗi 429 hoặc chặn luôn. Bạn có 200 thread có thể cùng gọi.

**`Semaphore`** quản lý một số **"giấy phép"** (permit). `acquire()` lấy một giấy phép (hết thì chờ); `release()` trả lại.

> 💡 **Hình dung đời thường**: semaphore giống **bãi đỗ xe có 10 chỗ với bảng điện tử báo số chỗ trống**. Xe vào thì số chỗ giảm 1; hết chỗ thì xe sau phải đợi ở cổng; xe ra thì số chỗ tăng 1 và một xe đang đợi được vào.

```java
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

public class ExternalApiClient {
    private final Semaphore permits = new Semaphore(10); // tối đa 10 request đồng thời tới API đối tác

    public String call(String req) throws InterruptedException {
        if (!permits.tryAcquire(500, TimeUnit.MILLISECONDS)) {
            throw new IllegalStateException("Quá tải, thử lại sau"); // fail fast
        }
        try {
            return doHttpCall(req);
        } finally {
            permits.release(); // luôn release trong finally
        }
    }

    private String doHttpCall(String req) { return "ok"; }
}
```

Đặc điểm:
- **Không có khái niệm owner**: thread khác với thread đã `acquire` vẫn có thể `release` (nhờ vậy semaphore dùng được làm tín hiệu giữa các thread, xem Phần 7.1). Mặt trái: `release` thừa sẽ làm số permit **tăng vượt** con số ban đầu, một lỗi rất khó phát hiện (xem Bẫy số 8).
- `new Semaphore(n, true)`: chế độ fair.
- `Semaphore(1)` gần giống một mutex nhưng **không reentrant**.
- Use case: bulkhead, giới hạn số kết nối, **giới hạn concurrency khi dùng virtual thread** (Phần 5.6), bounded buffer (Phần 7.3).
- `Bulkhead` loại semaphore của Resilience4j chính là ý tưởng này.

### 4.4. Phaser — barrier linh hoạt, số bên thay đổi động (Java 7)

**Bài toán**: giống `CyclicBarrier` nhưng số bên tham gia **thay đổi theo thời gian**: có worker gia nhập giữa chừng, có worker xong việc sớm và rời đi.

```java
import java.util.concurrent.Phaser;

public class PhaserDemo {
    public static void main(String[] args) {
        Phaser phaser = new Phaser(1); // "1" = thread main đăng ký để điều phối

        for (int i = 0; i < 3; i++) {
            phaser.register();         // thêm bên tham gia động
            int id = i;
            new Thread(() -> {
                System.out.println("Task " + id + " pha 0");
                phaser.arriveAndAwaitAdvance();   // giống barrier.await()
                System.out.println("Task " + id + " pha 1");
                phaser.arriveAndDeregister();     // xong việc, rời khỏi phaser
            }).start();
        }

        phaser.arriveAndAwaitAdvance(); // main chờ pha 0 xong
        phaser.arriveAndAwaitAdvance(); // main chờ pha 1 xong
        phaser.arriveAndDeregister();
        System.out.println("Phase hiện tại: " + phaser.getPhase()); // âm nghĩa là phaser đã terminate
    }
}
```

Các khái niệm:
- **`register()`**: thêm một bên tham gia. **`arriveAndDeregister()`**: báo đã đến và rời khỏi phaser.
- **`arriveAndAwaitAdvance()`**: đến và chờ những bên còn lại (giống `barrier.await()`).
- **`arrive()`**: báo đã đến nhưng **không chờ**. `awaitAdvance(phase)`: chờ một pha cụ thể kết thúc.
- Override `onAdvance(phase, registeredParties)` để quyết định có kết thúc phaser hay không (trả `true` là terminate). Mặc định phaser terminate khi số bên đăng ký về 0, và khi đó `getPhase()` trả về số âm.
- Có thể thay thế cả `CountDownLatch` lẫn `CyclicBarrier` khi số bên **thay đổi**. Hỗ trợ phân tầng (tiered phaser) để giảm tranh chấp khi có rất nhiều bên.

### 4.5. Exchanger — hai thread đổi dữ liệu cho nhau

```java
import java.util.concurrent.Exchanger;

Exchanger<StringBuilder> exchanger = new Exchanger<>();
// Thread A (fill): đổ đầy buffer rồi exchanger.exchange(fullBuffer) → nhận lại buffer rỗng
// Thread B (drain): xử lý buffer rồi exchanger.exchange(emptyBuffer) → nhận buffer đầy
```

`exchange(x)` chờ cho tới khi thread kia cũng gọi `exchange(y)`, rồi hai bên đổi object cho nhau. Use case hiếm: double-buffering giữa đúng hai thread (một thread đổ dữ liệu vào buffer, một thread xử lý buffer, xong thì đổi). Ít gặp trong ứng dụng doanh nghiệp, chủ yếu biết để trả lời.

### 4.6. Bảng tóm tắt

| Synchronizer | Mục đích trong một câu |
|---|---|
| `CountDownLatch` | Chờ N sự kiện xảy ra, dùng một lần |
| `CyclicBarrier` | N thread hẹn gặp nhau tại một điểm, lặp lại nhiều vòng |
| `Phaser` | Barrier nhiều pha với số bên tham gia thay đổi |
| `Semaphore` | Giới hạn tối đa N truy cập đồng thời |
| `Exchanger` | Hai thread trao đổi object với nhau |

> 💡 **Liên hệ .NET**: `CountDownLatch` ≈ `CountdownEvent`; `CyclicBarrier`/`Phaser` ≈ `Barrier` (của .NET hỗ trợ thêm/bớt participant như Phaser và có post-phase action); `Semaphore` ≈ `SemaphoreSlim` (có `WaitAsync`). .NET không có `Exchanger` sẵn.

**Khi phỏng vấn, trả lời gọn như sau:** *"`CountDownLatch` là bộ đếm lùi dùng một lần: các thread `countDown` không bị chặn, thread `await` chờ tới khi về 0, tôi dùng để chờ khởi tạo xong hoặc làm cổng xuất phát trong test. `CyclicBarrier` là điểm hẹn mà các thread chờ lẫn nhau, tự reset sau mỗi vòng, có barrier action, và một bên lỗi thì barrier vỡ cho mọi bên. `Phaser` là barrier nhiều pha với số bên thay đổi. `Semaphore` giới hạn số truy cập đồng thời, không có owner, nên phải `release` trong finally và chỉ khi đã acquire thành công."*

---

## Phần 5: Virtual Threads (Project Loom, Java 21)

### 5.1. Lịch sử và trạng thái

| Phiên bản | Trạng thái |
|---|---|
| JDK 19 | Preview (JEP 425) |
| JDK 20 | Second preview (JEP 436) |
| **JDK 21 (LTS)** | **Final** (JEP 444) |
| JDK 24 | JEP 491: virtual thread **không còn bị pin khi chặn trong `synchronized`** |

### 5.2. Bài toán: thread-per-request đụng trần

Mô hình **thread-per-request** (mỗi request một thread, như Servlet và Spring MVC) rất dễ viết và dễ debug: code chạy tuần tự từ trên xuống, stack trace rõ ràng, gọi JDBC chặn bình thường. Vấn đề nằm ở **platform thread** (thread "truyền thống" của Java):

- Mỗi platform thread ánh xạ **1-1 với một thread của hệ điều hành**. Stack được cấp phát cố định (thường khoảng 1 MB bộ nhớ ảo, tùy `-Xss` và hệ điều hành). Tạo thread và chuyển đổi giữa các thread (context switch) phải đi qua kernel, tốn kém.
- Trên thực tế, một server chỉ chạy được vài nghìn thread. Khi phần lớn thời gian của mỗi request là **chờ I/O** (chờ DB, chờ API khác trả lời), server bị giới hạn bởi **số thread**, không phải bởi CPU.

Làm một phép tính: mỗi request mất 200 ms, trong đó 190 ms là chờ DB. Tomcat có 200 thread. Theo Little's Law, throughput tối đa ≈ 200 / 0,2 = 1000 request/giây, trong khi CPU gần như rảnh rỗi (mỗi request chỉ tính toán 10 ms).

**Giải pháp cũ: async/reactive** (`CompletableFuture`, WebFlux). Thread không đứng chờ I/O nữa, nên một số ít thread phục vụ được rất nhiều request. Nhưng cái giá rất đắt: code thành chuỗi callback phức tạp, stack trace gần như vô nghĩa, debug khó, và phải dùng thư viện non-blocking cho mọi thứ (R2DBC thay JDBC...).

**Virtual thread** chọn con đường khác: **giữ nguyên mô hình code chặn tuần tự**, nhưng làm cho mỗi thread **rẻ đến mức có thể tạo hàng triệu**. Khi một virtual thread chờ I/O, nó "nhường chỗ" cho virtual thread khác mà không chiếm thread hệ điều hành.

> 💡 **Hình dung đời thường**: platform thread giống **mỗi khách hàng có một tài xế riêng**: tài xế phải ngồi chờ suốt lúc khách vào ngân hàng làm thủ tục (chờ I/O), nên muốn phục vụ nhiều khách thì phải thuê rất nhiều tài xế. Virtual thread giống **dịch vụ gọi xe công nghệ**: chỉ có vài tài xế (carrier thread), khách vào ngân hàng thì tài xế đi chở khách khác; khi khách xong việc thì app gọi một tài xế bất kỳ đang rảnh tới đón, chở tiếp từ đúng chỗ đó. Khách (code của bạn) không cần biết đã đổi tài xế.

### 5.3. Cơ chế mount/unmount

```
             JVM scheduler (ForkJoinPool, FIFO mode, parallelism = số CPU)
   ┌──────────────────┐ ┌──────────────────┐
   │ Carrier thread 1 │ │ Carrier thread 2 │      ← platform threads
   │  (mounted: VT-A) │ │  (mounted: VT-B) │
   └──────────────────┘ └──────────────────┘
          ▲  mount                │ VT-B gọi socket.read() → I/O chưa sẵn sàng
          │                       ▼ unmount: stack frames của VT-B được copy ra heap
   Heap:  [VT-C stack chunk] [VT-D stack chunk] [VT-B stack chunk (chờ I/O)]
          VT-C sẵn sàng → mount lên carrier 2 và chạy tiếp
   Khi I/O của VT-B sẵn sàng (poller báo) → VT-B được đưa lại vào hàng đợi scheduler
```

Đọc sơ đồ: có một số ít **carrier thread** (là platform thread bình thường) do một scheduler quản lý. Mỗi carrier tại một thời điểm "chở" (mount) một virtual thread. Các virtual thread khác đang chờ hoặc đang xếp hàng thì nằm trên heap dưới dạng các "stack chunk".

Cơ chế từng bước:

1. **Virtual thread là một `Thread` thật** (`Thread.isVirtual()` trả `true`), dùng được mọi API của `Thread`. JVM chạy nó bằng cách **mount** nó lên một carrier thread.
2. Bên dưới, virtual thread được hiện thực bằng **continuation**: một đoạn tính toán có thể **tạm dừng** và **tiếp tục** sau.
3. Khi virtual thread gọi một thao tác chặn mà JDK hỗ trợ (socket I/O, `Thread.sleep`, `BlockingQueue.take`, `LockSupport.park`, `ReentrantLock`...), JDK **unmount** nó: các stack frame được lưu ra heap (thành các object "stack chunk"), và carrier được giải phóng để chạy virtual thread khác.
4. Khi điều kiện chờ được thỏa (dữ liệu socket đã đến, hết thời gian sleep, có người `unpark`), virtual thread được đưa lại vào hàng đợi của scheduler, rồi được **mount** lại, **có thể trên một carrier khác**, và chạy tiếp từ đúng chỗ đã dừng.

Timeline 2 carrier phục vụ 3 virtual thread:

```
 Thời gian   Carrier 1                          Carrier 2                    Heap (đang chờ)
 ─────────   ────────────────────────────────   ──────────────────────────   ────────────────────
   t0        VT-A: tính toán                    VT-B: tính toán              VT-C (sẵn sàng)
   t1        VT-A: gọi DB → unmount             VT-B: tính toán              VT-A (chờ DB)
   t2        VT-C: mount, chạy                  VT-B: socket.read → unmount  VT-A, VT-B (chờ)
   t3        VT-C: chạy                         (rảnh)                       VT-A, VT-B
   t4        VT-C: chạy                         VT-A: DB trả về → mount,     VT-B
                                                chạy tiếp từ dòng sau lời gọi DB
   (VT-A bắt đầu trên Carrier 1, kết thúc trên Carrier 2; code của VT-A không hề biết)
```

Các chi tiết cần biết:
- **Stack nằm trên heap**, co giãn theo nhu cầu, nên bộ nhớ cho mỗi virtual thread rất nhỏ (cỡ vài trăm byte đến vài KB, tùy độ sâu stack).
- **Scheduler mặc định**: một `ForkJoinPool` riêng (không phải common pool), chạy ở chế độ FIFO, parallelism mặc định = `availableProcessors()`. Chỉnh qua system property `jdk.virtualThreadScheduler.parallelism` và `jdk.virtualThreadScheduler.maxPoolSize`.
- **Network I/O** đã được JDK viết lại để dùng cơ chế non-blocking kết hợp một poller nội bộ, nên virtual thread unmount được. **File I/O** trên nhiều hệ điều hành vẫn là system call chặn; khi đó JDK **bù** (compensation) bằng cách tạm thời tăng số carrier thay vì unmount.
- Virtual thread luôn là **daemon**, priority luôn `NORM_PRIORITY`, không có thread group riêng có ý nghĩa.

> 💡 **Liên hệ .NET**: đây là điểm khác biệt triết lý lớn nhất giữa hai nền tảng. .NET giải bài toán I/O scalability bằng **compiler**: `async/await` được biến đổi thành state machine, và bạn phải đánh dấu `async` lan dần lên cả call stack ("function coloring"). Java giải bằng **runtime**: code chặn bình thường, JVM tự tạm dừng và tiếp tục virtual thread. Hệ quả: trong .NET, chặn đồng bộ trên I/O (`.Result`, `.Wait()`) gây thread pool starvation; với virtual thread của Java, chặn là chuyện bình thường.

### 5.4. API

```java
import java.time.Duration;
import java.util.concurrent.*;
import java.util.stream.IntStream;

public class VirtualThreadDemo {
    public static void main(String[] args) throws Exception {
        // 1. Tạo trực tiếp
        Thread vt = Thread.ofVirtual().name("vt-", 0).start(() -> System.out.println(Thread.currentThread()));
        vt.join();
        Thread.startVirtualThread(() -> System.out.println("hello"));

        // 2. Executor: mỗi task một virtual thread MỚI (không phải pool)
        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            IntStream.range(0, 100_000).forEach(i ->
                    executor.submit(() -> {
                        Thread.sleep(Duration.ofSeconds(1)); // unmount, không chiếm carrier
                        return i;
                    }));
        } // close() chờ tất cả xong — ~1 giây cho 100.000 task, thay vì cần 100.000 platform thread

        // 3. ThreadFactory cho thư viện cần factory
        ThreadFactory factory = Thread.ofVirtual().name("worker-", 0).factory();
    }
}
```

**Kết quả chạy**: dòng đầu in ra dạng `VirtualThread[#21,vt-0]/runnable@ForkJoinPool-1-worker-1` (tên virtual thread kèm carrier đang chở nó; số hiệu cụ thể tùy lần chạy). Phần executor với 100.000 task, mỗi task ngủ 1 giây, kết thúc trong khoảng hơn 1 giây. Cùng việc đó với `newFixedThreadPool(200)` sẽ mất khoảng 100.000 / 200 = 500 giây, vì mỗi lúc chỉ 200 task được ngủ.

### 5.5. Pinning

**Pinning** (bị "ghim") là khi virtual thread **không thể unmount** lúc chặn. Khi đó carrier bị chặn theo, y như một platform thread. Nếu nhiều virtual thread cùng bị pin, toàn bộ carrier (chỉ bằng số core) bị chiếm hết, throughput sụp, thậm chí ứng dụng treo.

```
 Máy 4 core → 4 carrier. 4 virtual thread cùng chặn I/O bên trong synchronized (JDK 21–23):

 Carrier 1: VT-1 [pinned, chờ DB...]
 Carrier 2: VT-2 [pinned, chờ DB...]
 Carrier 3: VT-3 [pinned, chờ DB...]
 Carrier 4: VT-4 [pinned, chờ DB...]
 Hàng đợi:  VT-5 ... VT-10000 sẵn sàng chạy nhưng KHÔNG CÒN CARRIER NÀO
```

Nguyên nhân pinning:
1. **Chặn bên trong khối hoặc method `synchronized`** (kể cả `Object.wait()`), trên **JDK 21–23**. Lý do kỹ thuật: monitor của `synchronized` gắn với thread đang chạy (ở đây là carrier), nên JVM không thể tách virtual thread ra. Từ **JDK 24 (JEP 491)**, virtual thread có thể unmount khi chặn trong `synchronized`, nên nguyên nhân này hầu như đã được loại bỏ.
2. **Đang chạy native method hoặc foreign function** (JNI, FFM): vẫn còn ở mọi phiên bản.
3. Một số trường hợp hiếm khác, như đang chạy class initializer.

Lưu ý: chỉ bị pin khi **chặn bên trong** `synchronized`. Một khối `synchronized` ngắn chỉ làm phép tính trong bộ nhớ thì không đáng ngại.

**Phát hiện (JDK 21–23):**
- `-Djdk.tracePinnedThreads=full` (hoặc `short`) in stack trace mỗi khi virtual thread chặn trong lúc bị pin. Option này bị gỡ bỏ ở JDK 24.
- JFR event `jdk.VirtualThreadPinned` (mặc định được ghi khi pin quá 20 ms), dùng được ở mọi phiên bản.

**Giảm thiểu trên Java 21:**
- Thay `synchronized` bao quanh I/O bằng `ReentrantLock` (vì `ReentrantLock` dùng `LockSupport.park`, virtual thread unmount được).
- Nâng cấp thư viện: nhiều driver và thư viện đã sửa (một số bản JDBC driver cũ dùng `synchronized` dày đặc quanh I/O; hãy kiểm tra release note của driver đang dùng).
- Hoặc nâng lên JDK 24+.

### 5.6. Khi nào dùng / không dùng

| Nên dùng | Không nên / không có lợi |
|---|---|
| Server thread-per-request, phần lớn thời gian chờ I/O (HTTP, DB, message broker) | Tác vụ **CPU-bound**: virtual thread không làm CPU nhanh hơn; số carrier = số core |
| Fan-out nhiều lời gọi I/O song song | Code dùng nhiều `synchronized` quanh I/O trên JDK 21–23 (pinning) |
| Thay code async/reactive phức tạp bằng code tuần tự | Phụ thuộc nặng vào ThreadLocal (cache object lớn trong ThreadLocal nhân với hàng triệu thread) |
| | Gọi native/JNI kéo dài |

**Quy tắc vàng:**
1. **Không pool virtual thread.** Chúng rẻ, hãy tạo mới cho mỗi task. Pool tồn tại để chia sẻ một tài nguyên đắt; virtual thread không đắt.
2. **Giới hạn tài nguyên, không giới hạn thread.** Muốn tối đa 50 lời gọi đồng thời tới DB hay API, hãy dùng `Semaphore(50)` hoặc connection pool, không dùng "pool 50 virtual thread".
3. **Không cache object đắt trong `ThreadLocal`.** Với pool, ThreadLocal đóng vai trò cache theo thread (thread sống lâu, dùng lại nhiều lần); với virtual thread, mỗi task một thread mới nên cache vô dụng và tốn bộ nhớ.
4. **Throughput tăng, latency của từng request không giảm.** Virtual thread cho phép phục vụ nhiều request đồng thời hơn, chứ không làm một request chạy nhanh hơn.
5. **Downstream sẽ bị dồn tải nhiều hơn.** Trước đây pool 200 thread của Tomcat vô tình đóng vai trò giới hạn concurrency. Với virtual thread, 10.000 request đồng thời sẽ cùng xếp hàng ở HikariCP (pool 10 connection) và gặp timeout lấy connection. Phải chủ động backpressure hoặc rate limit.

```java
// Giới hạn concurrency tới downstream khi dùng virtual threads
public class InventoryClient {
    private final java.util.concurrent.Semaphore limit = new java.util.concurrent.Semaphore(50);

    public String check(String sku) throws InterruptedException {
        limit.acquire();          // virtual thread chờ ở đây sẽ unmount, rất rẻ
        try {
            return httpGet("/inventory/" + sku);
        } finally {
            limit.release();
        }
    }
    private String httpGet(String path) { return "ok"; }
}
```

### 5.7. Spring Boot 3.2+: `spring.threads.virtual.enabled`

Yêu cầu Java 21+ và Spring Boot 3.2+. Cấu hình:

```properties
spring.threads.virtual.enabled=true
# Virtual thread là daemon → nếu app chỉ có scheduler chạy virtual thread, JVM có thể thoát.
# Boot 3.2 thêm thuộc tính giữ JVM sống:
spring.main.keep-alive=true
```

Khi bật, Spring Boot tự cấu hình (theo tài liệu Spring Boot):
- **Tomcat / Jetty** xử lý request trên virtual thread.
- `applicationTaskExecutor` (dùng cho `@Async`, Spring MVC async) trở thành `SimpleAsyncTaskExecutor` dùng virtual thread.
- Task scheduler (`@Scheduled`) trở thành `SimpleAsyncTaskScheduler` dùng virtual thread.
- Các listener container như RabbitMQ, Kafka (Spring for Apache Kafka), Redis message listener... dùng virtual thread (tùy integration và phiên bản, xem docs của Boot).

Cần lưu ý khi bật:
- Kiểm tra pinning (JDK 21–23) trong code và thư viện; theo dõi JFR.
- **Giới hạn concurrency**: `SimpleAsyncTaskExecutor` mặc định không có queue hay giới hạn; có thể đặt `spring.task.execution.simple.concurrency-limit`.
- Kích thước connection pool DB trở thành nút thắt thực sự; cấu hình timeout và giám sát.
- ThreadLocal (MDC, SecurityContext) vẫn hoạt động bình thường với virtual thread (mỗi request vẫn là một thread).
- WebFlux không cần virtual thread (vốn đã non-blocking).

### 5.8. Platform thread vs virtual thread

| | Platform thread | Virtual thread |
|---|---|---|
| Ánh xạ | 1-1 với thread hệ điều hành | M:N lên các carrier thread |
| Chi phí tạo | Cao (system call, stack cố định) | Rất thấp (object trên heap) |
| Số lượng thực tế | Hàng nghìn | Hàng triệu |
| Stack | Vùng nhớ native cố định | Stack chunk trên heap, co giãn |
| Scheduler | Hệ điều hành | JVM (ForkJoinPool) |
| Daemon | Tùy chọn | Luôn daemon |
| Pool | Nên pool | **Không pool** |
| Phù hợp | CPU-bound, task dài | I/O-bound, rất nhiều task đồng thời |
| ThreadLocal | Bình thường | Hỗ trợ, nhưng cẩn thận bộ nhớ |

**Khi phỏng vấn, trả lời gọn như sau:** *"Virtual thread, final ở Java 21, là thread nhẹ do JVM quản lý, chạy M:N trên vài carrier thread. Khi chặn ở I/O hay lock của `java.util.concurrent`, nó unmount: stack được lưu ra heap, carrier đi chạy virtual thread khác, rồi sau đó mount lại, có thể trên carrier khác. Nhờ vậy giữ được code chặn tuần tự mà vẫn có hàng triệu thread cho tác vụ I/O-bound; nó không giúp gì cho CPU-bound và không giảm latency. Trên JDK 21–23, chặn trong `synchronized` gây pinning, JDK 24 đã sửa. Tôi không pool virtual thread mà giới hạn tài nguyên downstream bằng `Semaphore` hay connection pool, vì bật virtual thread là chuyển nút thắt xuống DB."*

---

## Phần 6: Structured Concurrency và Scoped Values

### 6.1. Structured Concurrency — **vẫn là preview**

| Phiên bản | JEP | Trạng thái |
|---|---|---|
| JDK 19, 20 | JEP 428, 437 | Incubator |
| JDK 21 | JEP 453 | Preview |
| JDK 22, 23, 24 | JEP 462, 480, 499 | Preview (2nd, 3rd, 4th) |
| JDK 25 | JEP 505 | Fifth preview — **API thiết kế lại**: tạo scope bằng `StructuredTaskScope.open()` + `Joiner` thay vì các subclass `ShutdownOnFailure`/`ShutdownOnSuccess` |

> ⚠️ Là preview nên cần `--enable-preview` khi compile và chạy, và API có thể thay đổi giữa các phiên bản. **Không dùng trong production** trừ khi chấp nhận rủi ro này. Kiểm tra trạng thái mới nhất tại openjdk.org/jeps trước khi đi phỏng vấn.

**Bài toán**: một request gọi song song hai service, `findUser()` và `fetchOrder()`, bằng `ExecutorService` hoặc `CompletableFuture`. Nếu `findUser()` lỗi ngay lập tức, chuyện gì xảy ra với `fetchOrder()`?

```
 Với ExecutorService / CompletableFuture:

 Thread request                    Task findUser                 Task fetchOrder
 ───────────────────────────────   ───────────────────────────   ───────────────────────────
 submit cả hai                     chạy...                       chạy... (mất 5 giây)
                                   LỖI sau 10ms
 nhận lỗi, trả 500 cho client
 (request đã kết thúc)                                           vẫn chạy tiếp 5 giây ← "orphan task"
                                                                 kết quả bị vứt bỏ, tài nguyên lãng phí
```

Các task con **độc lập** với task cha: một task lỗi thì task kia vẫn chạy (rò rỉ tài nguyên, gọi là "orphan task"); muốn hủy phải tự viết code; thread cha bị interrupt thì không lan xuống con; thread dump không thể hiện được quan hệ cha–con.

**Ý tưởng của Structured Concurrency**: coi một nhóm subtask đồng thời là **một đơn vị công việc có phạm vi rõ ràng**, giống như một khối code `{ ... }`:
- Subtask **không sống lâu hơn** scope cha: khi ra khỏi scope, mọi subtask đã kết thúc.
- Một subtask lỗi thì các subtask còn lại bị **hủy**.
- Thread cha bị interrupt thì các con bị hủy theo.
- Thread dump thể hiện quan hệ cha–con.

> 💡 **Hình dung đời thường**: giống **một nhóm dự án có trưởng nhóm**. Trưởng nhóm giao việc cho các thành viên và chờ tất cả báo cáo. Nếu một người báo "dự án không khả thi", trưởng nhóm lập tức bảo mọi người dừng tay. Không có chuyện nhóm đã giải tán mà vẫn còn người âm thầm làm tiếp.

Ví dụ với API của **JDK 21 (preview)**:

```java
// javac --release 21 --enable-preview ... ; java --enable-preview ...
import java.util.concurrent.StructuredTaskScope;
import java.util.concurrent.StructuredTaskScope.Subtask;

record Response(String user, int order) {}

Response handle() throws Exception {
    try (var scope = new StructuredTaskScope.ShutdownOnFailure()) {
        Subtask<String>  user  = scope.fork(() -> findUser());   // mỗi fork chạy trên một virtual thread mới
        Subtask<Integer> order = scope.fork(() -> fetchOrder());

        scope.join()            // chờ cả hai (hoặc tới khi một cái lỗi → hủy cái còn lại)
             .throwIfFailed();  // ném lại exception của subtask lỗi

        return new Response(user.get(), order.get());
    } // ra khỏi scope: đảm bảo không còn subtask nào chạy
}
```

Ví dụ với API của **JDK 25 (fifth preview)**:

```java
Response handle() throws InterruptedException {
    try (var scope = StructuredTaskScope.open()) {          // Joiner mặc định: tất cả phải thành công, lỗi thì hủy phần còn lại
        var user  = scope.fork(() -> findUser());
        var order = scope.fork(() -> fetchOrder());
        scope.join();                                       // ném StructuredTaskScope.FailedException nếu một subtask lỗi
        return new Response(user.get(), order.get());
    }
}
```

Timeline với structured concurrency khi `findUser` lỗi:

```
 Thread request (scope)             Subtask findUser             Subtask fetchOrder
 ────────────────────────────────   ──────────────────────────   ──────────────────────────
 fork cả hai, join()                chạy...                      chạy...
                                    LỖI sau 10ms ──▶ scope hủy ─▶ bị interrupt, dừng
 join() trả về / ném lỗi
 ra khỏi try: chắc chắn không còn subtask nào chạy
```

### 6.2. Scoped Values — **final từ JDK 25**

| Phiên bản | JEP | Trạng thái |
|---|---|---|
| JDK 20 | JEP 429 | Incubator |
| JDK 21 | JEP 446 | Preview |
| JDK 22, 23, 24 | JEP 464, 481, 487 | Preview |
| **JDK 25 (LTS)** | **JEP 506** | **Final** |

Trên **Java 21**, Scoped Values vẫn là preview (cần `--enable-preview`).

**Bài toán**: như đã thấy ở file 3.1 (Phần 8), `ThreadLocal` có ba vấn đề: có thể `set()` bất kỳ lúc nào (khó lần ra ai đã sửa), phải nhớ `remove()` (quên là leak và rò dữ liệu giữa request), và `InheritableThreadLocal` phải copy cho từng thread con (tốn kém với hàng triệu virtual thread).

**Scoped Values** là phương án thay thế cho việc truyền context **một chiều, bất biến, có phạm vi**:
- Giá trị **bất biến** trong phạm vi (không có `set()`); chỉ có thể "gắn lại" (rebind) một giá trị khác cho một phạm vi con.
- **Tự hết hiệu lực** khi ra khỏi phạm vi, nên **không cần `remove()`, không leak**.
- Được subtask của `StructuredTaskScope` kế thừa mà **không phải copy** (rẻ hơn `InheritableThreadLocal`).
- Đọc nhanh, phù hợp với hàng triệu virtual thread.

```java
public class RequestContext {
    public static final ScopedValue<String> USER = ScopedValue.newInstance();
}

// Ở filter / entry point
ScopedValue.where(RequestContext.USER, "alice")
           .run(() -> service.handle());   // trong phạm vi run(), USER.get() == "alice"

// Ở tầng sâu bên trong
class Service {
    void handle() {
        String user = RequestContext.USER.get();  // ném NoSuchElementException nếu chưa bind
        // RequestContext.USER.isBound() để kiểm tra
    }
}
```

```
 ScopedValue.where(USER, "alice").run(...)
 ┌──────────────────────────────────────────────────┐
 │ service.handle()   → USER.get() = "alice"        │
 │   repo.save()      → USER.get() = "alice"        │
 │   where(USER, "system").run(...)                 │
 │   ┌─────────────────────────────────────┐        │
 │   │ audit() → USER.get() = "system"     │        │  ← rebind cho phạm vi con
 │   └─────────────────────────────────────┘        │
 │   → USER.get() lại là "alice"                    │
 └──────────────────────────────────────────────────┘
 ra khỏi run(): USER không còn được bind, không cần dọn dẹp gì
```

| | `ThreadLocal` | `ScopedValue` |
|---|---|---|
| Thay đổi giá trị | `set()` bất kỳ lúc nào | Bất biến trong phạm vi; chỉ rebind cho phạm vi con |
| Thời gian sống | Tới khi `remove()` hoặc thread chết | Đúng phạm vi `run()/call()` |
| Leak | Dễ leak trong pool | Không |
| Kế thừa sang thread con | `InheritableThreadLocal` (copy) | Tự động với `StructuredTaskScope` |

> 💡 **Liên hệ .NET**: Scoped Values gần với `AsyncLocal<T>` về mục đích (truyền context theo luồng thực thi), nhưng `AsyncLocal` có thể gán lại, còn `ScopedValue` bất biến trong phạm vi. Structured Concurrency không có tương đương chính thức trong .NET; gần nhất là `Task.WhenAll` cộng một `CancellationTokenSource` liên kết mà bạn tự truyền đi.

**Khi phỏng vấn, trả lời gọn như sau:** *"Structured Concurrency gom các subtask đồng thời vào một scope có phạm vi như một khối code: ra khỏi scope là mọi subtask đã kết thúc, một subtask lỗi thì hủy các subtask còn lại, interrupt lan từ cha xuống con, tránh orphan task như với `CompletableFuture`. Nó vẫn là preview tới JDK 25, và API đã được thiết kế lại ở JDK 25 với `StructuredTaskScope.open()` và `Joiner`. Scoped Values thay `ThreadLocal` cho context bất biến có phạm vi, tự hết hiệu lực nên không leak, kế thừa rẻ sang subtask; nó preview ở Java 21 và final ở JDK 25."*

---

## Phần 7: Các bài toán kinh điển

Đây là các bài code hay được yêu cầu viết trực tiếp trong phỏng vấn. Mục tiêu không phải là thuộc lòng code, mà là thể hiện bạn nắm các nguyên tắc: kiểm tra điều kiện trong `while`, xử lý interrupt, đảm bảo kết thúc gọn gàng.

### 7.1. In số chẵn lẻ bằng 2 thread (1..N theo thứ tự)

**Đề bài**: thread ODD in số lẻ, thread EVEN in số chẵn, kết quả phải là 1, 2, 3, ..., N đúng thứ tự. Bản chất là hai thread phải **trao lượt** cho nhau.

**Cách 1: `synchronized` + `wait/notifyAll`**

```java
public class OddEvenPrinter {
    private final int max;
    private int current = 1;               // được bảo vệ bởi monitor của `this`

    public OddEvenPrinter(int max) { this.max = max; }

    private synchronized void print(boolean printOdd) throws InterruptedException {
        while (current <= max) {
            // Chưa đến lượt mình → chờ (dùng while vì spurious wakeup)
            while (current <= max && (current % 2 == 1) != printOdd) {
                wait();
            }
            if (current > max) break;
            System.out.println(Thread.currentThread().getName() + ": " + current);
            current++;
            notifyAll();                   // đánh thức thread còn lại
        }
        notifyAll();                       // đảm bảo thread kia không chờ mãi khi kết thúc
    }

    public static void main(String[] args) throws InterruptedException {
        OddEvenPrinter p = new OddEvenPrinter(10);
        Thread odd  = new Thread(() -> run(p, true),  "ODD");
        Thread even = new Thread(() -> run(p, false), "EVEN");
        odd.start(); even.start();
        odd.join(); even.join();
    }

    private static void run(OddEvenPrinter p, boolean odd) {
        try { p.print(odd); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    }
}
```

Giải thích các điểm then chốt:
- Vòng `while` bên trong kiểm tra "đã đến lượt mình chưa". Dùng `while` chứ không `if`, vì có spurious wakeup (file 3.1, Phần 6.4).
- Điều kiện `current <= max` trong vòng chờ đảm bảo khi số cuối đã in xong, thread đang chờ thoát ra được thay vì chờ mãi.
- Lệnh `notifyAll()` cuối cùng để "thả" thread kia nếu nó còn đang chờ khi mọi việc đã xong.

**Cách 2: hai `Semaphore` (gọn, dễ mở rộng ra N thread)**

```java
import java.util.concurrent.Semaphore;

public class OddEvenSemaphore {
    public static void main(String[] args) throws InterruptedException {
        int max = 10;
        Semaphore oddTurn  = new Semaphore(1); // lẻ đi trước
        Semaphore evenTurn = new Semaphore(0);

        Thread odd = new Thread(() -> {
            for (int i = 1; i <= max; i += 2) {
                try {
                    oddTurn.acquire();
                    System.out.println("ODD : " + i);
                    evenTurn.release();          // trao lượt cho thread chẵn
                } catch (InterruptedException e) { Thread.currentThread().interrupt(); return; }
            }
        });

        Thread even = new Thread(() -> {
            for (int i = 2; i <= max; i += 2) {
                try {
                    evenTurn.acquire();
                    System.out.println("EVEN: " + i);
                    oddTurn.release();
                } catch (InterruptedException e) { Thread.currentThread().interrupt(); return; }
            }
        });

        odd.start(); even.start();
        odd.join(); even.join();
    }
}
```

Timeline trao lượt (hai semaphore giống hai chiếc gậy tiếp sức):

```
 ODD                              EVEN                             oddTurn  evenTurn
 ──────────────────────────────   ──────────────────────────────   ───────  ────────
                                  evenTurn.acquire() → chờ         1        0
 oddTurn.acquire() ✓                                               0        0
 in 1
 evenTurn.release() ────────────▶ được đánh thức ✓                 0        1→0
 oddTurn.acquire() → chờ          in 2
 được đánh thức ✓ ◀────────────── oddTurn.release()                1→0      0
 in 3
 ...
```

**Kết quả chạy** (cả hai cách): in 1 tới 10 xen kẽ ODD và EVEN, đúng thứ tự.

> Biến thể hay gặp: 3 thread in "A B C A B C..." Dùng 3 semaphore xoay vòng, hoặc `ReentrantLock` với 3 `Condition`. Semaphore không yêu cầu thread `release` phải là thread đã `acquire`, nên đặc biệt hợp với kiểu "trao lượt".

### 7.2. Rate limiter

**Đề bài**: giới hạn API chỉ cho phép tối đa N request mỗi giây. Trước khi code, phân biệt hai khái niệm hay bị lẫn:
- **Rate**: số request **mỗi đơn vị thời gian** (ví dụ 100 request/giây).
- **Concurrency**: số request **đang được xử lý cùng lúc** (ví dụ tối đa 10). Cái này dùng `Semaphore` (Phần 4.3).

**a) Token bucket**: cho phép burst (dồn dập) tới `capacity`, rồi nạp lại `refillPerSecond` token mỗi giây.

> 💡 **Hình dung đời thường**: một **cái xô chứa tối đa 10 đồng xu**, mỗi giây có người bỏ thêm 5 đồng (xô đầy thì tràn ra ngoài). Mỗi request phải lấy một đồng xu mới được đi qua. Xô đầy thì 10 request đến cùng lúc vẫn qua được (burst); sau đó chỉ còn 5 request mỗi giây.

```java
public class TokenBucketRateLimiter {
    private final long capacity;
    private final double refillPerNano;
    private double tokens;
    private long lastRefill;

    public TokenBucketRateLimiter(long capacity, double refillPerSecond) {
        this.capacity = capacity;
        this.refillPerNano = refillPerSecond / 1_000_000_000.0;
        this.tokens = capacity;
        this.lastRefill = System.nanoTime();   // nanoTime: đơn điệu, không bị ảnh hưởng khi chỉnh đồng hồ
    }

    public synchronized boolean tryAcquire() {
        refill();
        if (tokens >= 1) {
            tokens -= 1;
            return true;
        }
        return false;                          // hết token → từ chối (HTTP 429)
    }

    private void refill() {
        long now = System.nanoTime();
        tokens = Math.min(capacity, tokens + (now - lastRefill) * refillPerNano); // nạp lười, tính theo thời gian trôi qua
        lastRefill = now;
    }
}
```

Điểm hay của cài đặt này là **nạp lười** (lazy refill): không cần thread nền nạp token định kỳ. Mỗi lần có request, ta tính từ lần trước tới giờ đã trôi qua bao lâu và cộng số token tương ứng. Dùng `System.nanoTime()` thay vì `currentTimeMillis()` vì nó đơn điệu (không nhảy lùi khi đồng hồ hệ thống bị chỉnh).

**b) Sliding window log**: chính xác, nhưng tốn bộ nhớ theo số request.

```java
import java.util.ArrayDeque;
import java.util.Deque;

public class SlidingWindowRateLimiter {
    private final int maxRequests;
    private final long windowNanos;
    private final Deque<Long> timestamps = new ArrayDeque<>();

    public SlidingWindowRateLimiter(int maxRequests, long windowMillis) {
        this.maxRequests = maxRequests;
        this.windowNanos = windowMillis * 1_000_000L;
    }

    public synchronized boolean tryAcquire() {
        long now = System.nanoTime();
        while (!timestamps.isEmpty() && now - timestamps.peekFirst() >= windowNanos) {
            timestamps.pollFirst();            // bỏ request đã ra khỏi cửa sổ
        }
        if (timestamps.size() < maxRequests) {
            timestamps.addLast(now);
            return true;
        }
        return false;
    }
}
```

Ý tưởng: ghi lại thời điểm của mọi request trong cửa sổ gần nhất; mỗi lần có request mới, bỏ những mốc đã quá cũ, rồi đếm xem còn bao nhiêu.

**c) Giới hạn concurrency (không phải rate)**: dùng `Semaphore` (Phần 4.3).

So sánh các thuật toán:

| Thuật toán | Ưu điểm | Nhược điểm |
|---|---|---|
| Fixed window counter | Đơn giản, rẻ | Có thể burst gấp đôi ở ranh giới hai cửa sổ |
| Sliding window log | Chính xác | Bộ nhớ O(số request) |
| Sliding window counter | Xấp xỉ tốt, rẻ | Không chính xác tuyệt đối |
| Token bucket | Cho phép burst có kiểm soát | Cần chọn capacity và tốc độ nạp |
| Leaky bucket | Đầu ra đều đặn | Không cho phép burst |

**Production:** trong một JVM, dùng Resilience4j `RateLimiter` hoặc Guava `RateLimiter` (Guava đánh dấu `@Beta` trong nhiều phiên bản). Nhiều instance thì cần rate limiter phân tán (Redis kèm Lua script, Bucket4j với backend phân tán) hoặc đặt ở API gateway (Spring Cloud Gateway `RequestRateLimiter` dùng Redis).

### 7.3. Bounded buffer

Đã có bản `wait/notifyAll` (file 3.1) và bản `ReentrantLock + Condition` (file 3.2). Bản dùng **Semaphore** (theo JCIP mục 12.1) đếm riêng "số phần tử có thể lấy" và "số chỗ trống có thể thêm":

```java
import java.util.concurrent.Semaphore;

public class SemaphoreBoundedBuffer<E> {
    private final Semaphore availableItems;   // số phần tử có thể take
    private final Semaphore availableSpaces;  // số chỗ trống có thể put
    private final Object[] items;
    private int putPosition = 0, takePosition = 0;

    public SemaphoreBoundedBuffer(int capacity) {
        availableItems = new Semaphore(0);
        availableSpaces = new Semaphore(capacity);
        items = new Object[capacity];
    }

    public void put(E x) throws InterruptedException {
        availableSpaces.acquire();   // chờ có chỗ trống
        doInsert(x);
        availableItems.release();    // báo có thêm 1 phần tử
    }

    public E take() throws InterruptedException {
        availableItems.acquire();    // chờ có phần tử
        E item = doExtract();
        availableSpaces.release();   // báo có thêm 1 chỗ trống
        return item;
    }

    private synchronized void doInsert(E x) {   // vẫn cần mutex cho chỉ số và mảng
        items[putPosition] = x;
        putPosition = (putPosition + 1) % items.length;
    }

    @SuppressWarnings("unchecked")
    private synchronized E doExtract() {
        E x = (E) items[takePosition];
        items[takePosition] = null;
        takePosition = (takePosition + 1) % items.length;
        return x;
    }
}
```

Hai semaphore lo việc **chờ** (đầy thì producer chờ, rỗng thì consumer chờ), còn `synchronized` lo việc **bảo vệ mảng và chỉ số** khi thao tác thật. Khởi tạo: `availableSpaces = capacity` (ban đầu mọi chỗ đều trống), `availableItems = 0` (chưa có gì để lấy).

Câu trả lời production: **dùng `ArrayBlockingQueue`/`LinkedBlockingQueue`**; tự viết chỉ để chứng minh hiểu biết.

**Khi phỏng vấn, trả lời gọn như sau:** *"Bài in chẵn lẻ bản chất là trao lượt: tôi dùng hai semaphore, một cái khởi tạo 1, một cái 0, mỗi thread acquire semaphore của mình rồi release semaphore của thread kia; mở rộng ra N thread thì dùng N semaphore xoay vòng. Với rate limiter, tôi phân biệt rate và concurrency; rate thường dùng token bucket nạp lười theo `nanoTime`, concurrency thì dùng semaphore; nhiều instance thì cần Redis hoặc gateway. Bounded buffer trong production thì luôn dùng `ArrayBlockingQueue`."*

---

## Góc nhìn từ .NET

| Java | .NET / C# | Ghi chú |
|---|---|---|
| `ConcurrentHashMap` | `ConcurrentDictionary<TKey,TValue>` | `ConcurrentDictionary` dùng mảng lock (striped locks), đọc không khóa. `GetOrAdd(key, factory)`: **factory có thể chạy nhiều lần** khi có race (vì không chạy trong khóa), khác `computeIfAbsent` của Java (chạy đúng một lần, trong khóa). Mẹo .NET: `ConcurrentDictionary<K, Lazy<V>>` |
| `compute` / `merge` | `AddOrUpdate` | Delegate của `AddOrUpdate` cũng có thể chạy nhiều lần |
| `CopyOnWriteArrayList` | `ImmutableList<T>` + `ImmutableInterlocked` | .NET không có COW list trực tiếp |
| `ConcurrentLinkedQueue` | `ConcurrentQueue<T>` | |
| `BlockingQueue` | `BlockingCollection<T>`, `Channel<T>` (System.Threading.Channels) | `Channel<T>` có `WriteAsync/ReadAsync`, bounded/unbounded, `BoundedChannelFullMode`, tương tự BlockingQueue + reject policy |
| `CountDownLatch` | `CountdownEvent` | |
| `CyclicBarrier` / `Phaser` | `Barrier` | `Barrier` của .NET hỗ trợ thêm/bớt participant (giống Phaser) và post-phase action |
| `Semaphore` | `SemaphoreSlim` (`WaitAsync`), `Semaphore` (named, liên tiến trình) | |
| `Exchanger` | Không có sẵn | |
| Virtual threads | `async/await` + ThreadPool | .NET giải bài toán I/O scalability bằng compiler (state machine); Java bằng runtime. Trong .NET, chặn đồng bộ trên I/O (`.Result`) gây thread pool starvation; với virtual thread của Java, chặn là bình thường |
| Pinning (synchronized) | Tương tự: không thể `await` trong `lock` | Cả hai nền tảng đều có "vùng cấm" quanh lock |
| Structured Concurrency | `Task.WhenAll` + `CancellationTokenSource` liên kết | .NET không có scope cấu trúc chính thức; phải tự truyền `CancellationToken` |
| `ScopedValue` | `AsyncLocal<T>` | `AsyncLocal` có thể gán lại; ScopedValue bất biến trong phạm vi |
| Rate limiter (Resilience4j/Bucket4j) | `System.Threading.RateLimiting` (.NET 7: `TokenBucketRateLimiter`, `FixedWindowRateLimiter`, `SlidingWindowRateLimiter`, `ConcurrencyLimiter`) + ASP.NET Core Rate Limiting middleware | .NET có sẵn trong BCL; Java dùng thư viện |

Ba khác biệt quan trọng nhất:

**`computeIfAbsent` khác `GetOrAdd`.** Đây là bẫy hay gặp khi chuyển code giữa hai bên. Trong .NET, `GetOrAdd(key, factory)` không khóa trong lúc chạy factory, nên khi hai thread cùng thấy key chưa có, factory có thể chạy **hai lần** (chỉ một kết quả được lưu). Đó là lý do người .NET hay dùng mẹo `Lazy<V>`. Trong Java, `computeIfAbsent` của CHM chạy hàm **đúng một lần** vì chạy trong khóa của bin; đổi lại, hàm chậm sẽ chặn các key khác chung bin. Hai bên đánh đổi ngược nhau.

**Virtual thread và async/await giải cùng một bài toán theo hai cách.** Người .NET quen nguyên tắc "đừng bao giờ `.Result` trên I/O". Trong Java với virtual thread, gọi chặn lại là cách viết **được khuyến khích**. Thói quen cần thay đổi: với virtual thread, đừng giới hạn bằng số thread mà giới hạn bằng `Semaphore` hoặc connection pool.

**Rate limiting.** .NET 7 có sẵn `System.Threading.RateLimiting` và middleware cho ASP.NET Core. Java không có trong thư viện chuẩn; bạn dùng Resilience4j, Bucket4j, hoặc đặt ở gateway.

---

## Câu hỏi phỏng vấn thường gặp

### Cơ bản

**Q1. Vì sao `HashMap` không thread-safe? Dùng gì thay thế?**
<details><summary>Đáp án</summary>

Vì `HashMap` không có đồng bộ: hai thread `put` có thể ghi đè node của nhau (mất cập nhật), `size` sai, đọc thấy trạng thái dở dang khi resize; Java 7 còn có thể tạo vòng lặp vô hạn khi resize đồng thời. Thay bằng `ConcurrentHashMap`.

CHM đọc không khóa, ghi khóa theo từng bin, nên mức đồng thời cao. `Hashtable` và `synchronizedMap` khóa toàn bộ map cho mọi thao tác nên chậm (xem Phần 1.1, 1.2).

Điểm cộng: giải thích được Java 8 đổi sang tail insertion nên hết vòng lặp vô hạn, nhưng vẫn mất dữ liệu.

</details>

**Q2. `ConcurrentHashMap` có cho phép null không? Vì sao?**
<details><summary>Đáp án</summary>

Không, cả key lẫn value (ném `NullPointerException`). Lý do là `get()` trả `null` sẽ mơ hồ, không biết là không có key hay value là null.

Với `HashMap` có thể gọi thêm `containsKey` để phân biệt, nhưng trong môi trường đồng thời, giữa hai lời gọi thread khác có thể đã sửa map, nên không phân biệt nguyên tử được (timeline ở Phần 1.5).

Điểm cộng: biết đây là lựa chọn thiết kế có chủ đích của Doug Lea để `null` luôn nghĩa là "không có".

</details>

**Q3. Iterator của CHM có ném `ConcurrentModificationException` không?**
<details><summary>Đáp án</summary>

Không. Iterator của CHM là weakly consistent: phản ánh trạng thái tại hoặc sau lúc tạo, có thể thấy hoặc không thấy thay đổi sau đó, không bao giờ ném CME, mỗi phần tử trả về tối đa một lần.

Ngược lại, iterator fail-fast của `HashMap`/`ArrayList` dựa trên `modCount` và ném CME khi phát hiện sửa đổi trong lúc duyệt; đó chỉ là cơ chế phát hiện lỗi "cố gắng hết sức", không phải cơ chế đồng bộ.

Điểm cộng: nhắc `synchronizedList` vẫn fail-fast nên phải tự khóa khi duyệt.

</details>

**Q4. Khi nào dùng `CopyOnWriteArrayList`?**
<details><summary>Đáp án</summary>

Khi đọc/duyệt nhiều hơn ghi rất nhiều và list nhỏ, ví dụ danh sách listener.

Mỗi lần ghi sao chép toàn bộ mảng (`O(n)`); iterator duyệt trên snapshot nên không ném CME và không cần khóa. Không phù hợp cho list ghi thường xuyên hoặc list lớn (Phần 2.1).

Điểm cộng: chỉ ra `iterator.remove()` ném `UnsupportedOperationException`, và iterator không thấy phần tử thêm sau khi tạo.

</details>

**Q5. `put()` và `offer()` của BlockingQueue khác gì?**
<details><summary>Đáp án</summary>

`put` chặn tới khi có chỗ; `offer(e)` trả `false` ngay nếu đầy; `offer(e, timeout, unit)` chờ có giới hạn; còn `add` ném `IllegalStateException`.

Phía lấy tương tự: `take` (chặn), `poll` (trả `null`), `poll(timeout)` (chờ có giới hạn), `remove` (ném exception). Bảng đầy đủ ở Phần 3.2.

Điểm cộng: nêu lựa chọn thực tế: phía API nên dùng `offer` có timeout để trả 429/503 thay vì chặn thread request vô hạn.

</details>

**Q6. `CountDownLatch` và `CyclicBarrier` khác nhau thế nào?**
<details><summary>Đáp án</summary>

Latch: một hay nhiều thread chờ bộ đếm về 0, thread gọi `countDown` không bị chặn, chỉ dùng một lần. Barrier: N thread chờ lẫn nhau tại điểm hẹn, `await` vừa là "đến" vừa là "chờ", tự reset nên dùng lại được.

Barrier còn có barrier action chạy khi đủ người, và một bên lỗi (interrupt, timeout) thì barrier "vỡ", mọi bên nhận `BrokenBarrierException` (bảng ở Phần 4.2).

Điểm cộng: nêu use case cụ thể: latch cho "chờ khởi tạo xong" hoặc "cổng xuất phát" trong test; barrier cho tính toán nhiều pha.

</details>

**Q7. Semaphore dùng để làm gì?**
<details><summary>Đáp án</summary>

Semaphore giới hạn số thread truy cập đồng thời vào một tài nguyên bằng N giấy phép: `acquire/tryAcquire` lấy giấy phép, `release` trả lại.

Semaphore không có owner, thread khác vẫn release được. Use case: bulkhead, giới hạn lời gọi tới API đối tác, giới hạn concurrency khi dùng virtual thread, bounded buffer. Luôn `release` trong `finally`, và chỉ khi đã acquire thành công.

Điểm cộng: chỉ ra lỗi release thừa làm số permit tăng dần (Bẫy số 8).

</details>

**Q8. Virtual thread là gì?**
<details><summary>Đáp án</summary>

Virtual thread là thread nhẹ do JVM quản lý (final ở Java 21, JEP 444), chạy trên một số ít carrier platform thread.

Khi chặn ở thao tác I/O hoặc lock mà JDK hỗ trợ, nó unmount khỏi carrier (stack được lưu trên heap), giải phóng carrier cho thread khác. Nhờ vậy có thể có hàng triệu thread và giữ được mô hình code chặn tuần tự cho ứng dụng I/O-bound (Phần 5.3).

Điểm cộng: nói rõ nó tăng throughput chứ không giảm latency, và không có lợi cho CPU-bound.

</details>

### Trung cấp

**Q9. So sánh ConcurrentHashMap Java 7 và Java 8.**
<details><summary>Đáp án</summary>

Java 7 dùng mảng `Segment`, mỗi segment là một `ReentrantLock` kèm hash table nhỏ, số segment cố định theo `concurrencyLevel` (mặc định 16) nên tối đa 16 writer đồng thời. Java 8 bỏ segment, khóa xuống tới từng bin: bin rỗng chèn bằng CAS, bin có dữ liệu `synchronized` trên node đầu.

Thêm ở Java 8: bin dài (≥ 8, table ≥ 64) chuyển thành cây đỏ-đen; resize nhiều thread cùng giúp với `ForwardingNode`; đếm size kiểu `LongAdder`; `get()` không khóa. `concurrencyLevel` chỉ còn là gợi ý kích thước. Ở Java 7, `size()` có thể phải khóa tất cả segment (Phần 1.3, 1.4).

Điểm cộng: nêu lý do dùng `synchronized` thay `ReentrantLock` ở Java 8: tốn ít bộ nhớ hơn (không cần object khóa riêng cho mỗi bin) và JVM đã tối ưu tốt monitor không tranh chấp.

</details>

**Q10. `computeIfAbsent` của CHM có pitfall gì?**
<details><summary>Đáp án</summary>

Hàm mapping chạy trong khi giữ khóa của bin, nên hàm chậm (I/O) chặn các key khác chung bin; và không được sửa chính map bên trong hàm.

Sửa map bên trong (ví dụ đệ quy) thì Java 9+ ném `IllegalStateException: Recursive update`, Java 8 có thể treo. Hàm trả `null` thì không thêm entry. Với tính toán lâu, lưu `CompletableFuture` làm value hoặc dùng Caffeine (Phần 1.6).

Điểm cộng: so sánh với `GetOrAdd` của .NET, nơi factory có thể chạy nhiều lần.

</details>

**Q11. `size()` của CHM có chính xác không?**
<details><summary>Đáp án</summary>

Không, nó chỉ là ước lượng khi có cập nhật đồng thời, vì việc cộng `baseCount` và các `CounterCell` không phải snapshot nguyên tử.

Kiểu trả về là `int`; nên dùng `mappingCount()` (trả `long`). Không dùng `size()` để ra quyết định logic cần chính xác, ví dụ "nếu size < 100 thì put" (đó cũng là check-then-act).

Điểm cộng: liên hệ với `LongAdder.sum()` có cùng tính chất.

</details>

**Q12. ArrayBlockingQueue và LinkedBlockingQueue khác gì?**
<details><summary>Đáp án</summary>

ABQ là mảng cố định, bắt buộc có capacity, dùng một khóa cho cả put và take, có tùy chọn fair, không tạo object cho mỗi phần tử. LBQ là linked list, capacity tùy chọn (mặc định `Integer.MAX_VALUE`, nguy hiểm), dùng hai khóa riêng nên producer và consumer ít tranh chấp, nhưng tạo một node cho mỗi phần tử.

Thường LBQ có throughput cao hơn, còn ABQ dự đoán được bộ nhớ tốt hơn (Phần 3.3).

Điểm cộng: nhắc luôn truyền capacity cho LBQ, và liên hệ với `newFixedThreadPool` dùng LBQ không giới hạn.

</details>

**Q13. Pinning là gì? Cách phát hiện và khắc phục?**
<details><summary>Đáp án</summary>

Pinning là khi virtual thread không thể unmount lúc chặn, nên chiếm luôn carrier. Nguyên nhân: chặn trong `synchronized` (JDK 21–23; đã sửa ở JDK 24 bằng JEP 491), hoặc đang ở trong native method/foreign function.

Phát hiện: `-Djdk.tracePinnedThreads=full` (JDK 21–23), JFR event `jdk.VirtualThreadPinned`. Khắc phục: đổi `synchronized` quanh I/O sang `ReentrantLock`, nâng cấp thư viện, hoặc nâng JDK lên 24+ (Phần 5.5).

Điểm cộng: nói rõ `synchronized` ngắn chỉ tính toán trong bộ nhớ thì không đáng lo; chỉ chặn bên trong mới gây pin.

</details>

**Q14. Có nên tạo pool virtual thread không?**
<details><summary>Đáp án</summary>

Không. Virtual thread rẻ, hãy tạo mới cho mỗi task bằng `newVirtualThreadPerTaskExecutor`.

Pool tồn tại để chia sẻ tài nguyên đắt, mà virtual thread không đắt. Muốn giới hạn concurrency tới một tài nguyên thì dùng `Semaphore` hoặc connection pool, không giới hạn số thread (Phần 5.6).

Điểm cộng: chỉ ra rằng pool virtual thread còn làm ThreadLocal "rò" giữa các task giống như với pool platform thread.

</details>

**Q15. Virtual thread có giúp tác vụ CPU-bound nhanh hơn không?**
<details><summary>Đáp án</summary>

Không. Số carrier bằng số core, nên virtual thread chỉ có lợi khi thread dành phần lớn thời gian chờ I/O.

CPU-bound nên dùng pool platform thread cỡ số core, hoặc ForkJoinPool/parallel stream. Virtual thread tăng throughput (nhiều request đồng thời hơn), không giảm latency của một request.

Điểm cộng: nêu thêm rằng task CPU-bound dài chạy trên virtual thread có thể chiếm carrier lâu, làm các virtual thread khác phải chờ.

</details>

**Q16. `spring.threads.virtual.enabled=true` làm gì?**
<details><summary>Đáp án</summary>

Trên Spring Boot 3.2+ và Java 21+: Tomcat/Jetty xử lý request bằng virtual thread; `applicationTaskExecutor` (`@Async`) thành `SimpleAsyncTaskExecutor` dùng virtual thread; scheduler thành `SimpleAsyncTaskScheduler` dùng virtual thread; nhiều message listener container (Kafka, RabbitMQ...) dùng virtual thread.

Nên kết hợp `spring.main.keep-alive=true` nếu ứng dụng không có thread non-daemon nào giữ JVM sống. Cần kiểm tra pinning, và giới hạn concurrency tới DB/API (ví dụ `spring.task.execution.simple.concurrency-limit`). Xem Phần 5.7.

Điểm cộng: nhắc ThreadLocal như MDC, SecurityContext vẫn hoạt động bình thường vì mỗi request vẫn là một thread.

</details>

### Senior

**Q17. Mô tả chi tiết luồng `put` của ConcurrentHashMap Java 8.**
<details><summary>Đáp án</summary>

Tính `spread(hash)`, rồi vòng lặp: table chưa khởi tạo thì `initTable` (CAS `sizeCtl`); bin rỗng thì CAS node mới, không khóa; node đầu có hash `MOVED` (ForwardingNode) thì `helpTransfer` đi giúp resize; ngược lại `synchronized` trên node đầu, kiểm tra lại node đầu không đổi, rồi duyệt list (thay value hoặc nối cuối) hoặc chèn vào `TreeBin`.

Sau đó nếu độ dài bin ≥ 8 thì `treeifyBin` (nếu table < 64 thì resize thay vì treeify). Cuối cùng `addCount` (CAS `baseCount`, tranh chấp thì dùng `CounterCell`) và kiểm tra ngưỡng resize. `get` không khóa nhờ volatile read trên table và trên `Node.val/next` (Phần 1.4).

Điểm cộng: giải thích được vì sao phải kiểm tra lại node đầu sau khi lấy khóa (bin có thể đã bị resize hay treeify trong lúc chờ).

</details>

**Q18. Hệ thống Spring MVC bật virtual threads xong thì bị lỗi timeout lấy connection DB hàng loạt. Vì sao?**
<details><summary>Đáp án</summary>

Trước đây pool Tomcat (mặc định tối đa 200 thread) vô tình giới hạn concurrency; với virtual thread, số request đồng thời gần như không giới hạn, nên hàng nghìn request cùng chờ HikariCP (ví dụ 10 connection) và vượt `connectionTimeout` (mặc định 30 giây). Virtual thread đã chuyển nút thắt xuống tài nguyên downstream.

Giải pháp: giới hạn concurrency ở tầng vào (Semaphore, rate limiter, `concurrency-limit`); bulkhead cho từng downstream; tối ưu query và giữ connection ngắn; chỉnh pool size hợp lý (không đơn giản tăng vô hạn vì DB cũng có giới hạn). Kiểm tra cả pinning trong driver JDBC (JDK 21–23).

Điểm cộng: dùng Little's Law để giải thích con số concurrency, và nhấn mạnh "giới hạn tài nguyên, không giới hạn thread".

</details>

**Q19. Giải thích cơ chế mount/unmount của virtual thread.**
<details><summary>Đáp án</summary>

Virtual thread được hiện thực bằng continuation. Scheduler (ForkJoinPool chế độ FIFO) mount virtual thread lên carrier, frame của nó được đưa về stack của carrier để chạy.

Khi gặp thao tác chặn được JDK hỗ trợ (socket I/O dùng non-blocking cộng poller, `park`, `sleep`, lock của `java.util.concurrent`), continuation `yield`: frame được copy ra heap dưới dạng stack chunk, carrier rảnh để chạy thread khác. Khi sự kiện sẵn sàng (poller báo, `unpark`), virtual thread được submit lại vào scheduler và mount lên một carrier bất kỳ, copy lười các frame cần thiết về. Với thao tác không unmount được (file I/O chặn trên một số hệ điều hành, `Object.wait` trước JDK 24), JDK tạm thời tăng số carrier để bù (timeline ở Phần 5.3).

Điểm cộng: nêu hệ quả quan sát được: một virtual thread có thể bắt đầu trên carrier này và kết thúc trên carrier khác.

</details>

**Q20. ThreadLocal với virtual threads có vấn đề gì? Scoped Values giải quyết thế nào?**
<details><summary>Đáp án</summary>

ThreadLocal vẫn hoạt động, nhưng: dùng làm cache object đắt là vô nghĩa vì mỗi task một thread mới; hàng triệu thread nhân với giá trị thì tốn bộ nhớ; nó mutable và cần `remove()`; `InheritableThreadLocal` copy cho mỗi thread con thì tốn kém.

Scoped Values: bất biến trong phạm vi `where(...).run(...)`, tự hết hiệu lực khi ra khỏi phạm vi, kế thừa rẻ sang subtask của `StructuredTaskScope`. Trạng thái: preview ở Java 21–24, final ở JDK 25 (JEP 506). Xem Phần 6.2.

Điểm cộng: chủ động nêu trạng thái theo phiên bản; nói "Scoped Values là tính năng Java 21" là không chính xác.

</details>

**Q21. Structured Concurrency giải quyết vấn đề gì của `ExecutorService`/`CompletableFuture`? Trạng thái hiện tại?**
<details><summary>Đáp án</summary>

Với executor/CF, task con độc lập với task cha: một task lỗi thì task khác vẫn chạy (orphan task, rò tài nguyên), hủy phải tự làm, interrupt ở thread cha không lan xuống con, thread dump không thấy quan hệ cha–con. Structured Concurrency gom subtask vào một scope có phạm vi lexical (try-with-resources): khi scope đóng, mọi subtask đã kết thúc.

Scope có chính sách lỗi (hủy hết khi một cái lỗi, hoặc lấy kết quả thành công đầu tiên) và interrupt được lan truyền. Trạng thái: preview từ JDK 21 (JEP 453) tới JDK 25 (JEP 505, API thiết kế lại với `StructuredTaskScope.open()` và `Joiner`); chưa final, cần `--enable-preview` (Phần 6.1).

Điểm cộng: vẽ được timeline so sánh orphan task với structured concurrency.

</details>

**Q22. Thiết kế rate limiter cho API, chạy 5 instance.**
<details><summary>Đáp án</summary>

Trước hết xác định nhu cầu: giới hạn theo user, API key hay IP; giới hạn rate (req/s) hay concurrency; có cho burst không. Thường chọn token bucket. Vì có 5 instance, state phải chia sẻ: Redis với Lua script nguyên tử, Bucket4j với Redis/Hazelcast, hoặc làm ở API gateway.

Chi tiết: với một instance thì token bucket trong bộ nhớ (Resilience4j, Bucket4j) đặt trong `ConcurrentHashMap<key, bucket>` có eviction (Caffeine) để không leak. Với nhiều instance: Redis + Lua (token bucket hoặc sliding window), hoặc Spring Cloud Gateway `RequestRateLimiter`, Nginx, Kong. Trả 429 kèm header `Retry-After`. Cân nhắc fail-open hay fail-closed khi Redis lỗi, độ trễ thêm, và hot key (Phần 7.2).

Điểm cộng: phân biệt rõ rate và concurrency, và nêu được nhược điểm của fixed window (burst gấp đôi ở ranh giới).

</details>

**Q23. Producer nhanh hơn consumer rất nhiều. Bạn xử lý thế nào?**
<details><summary>Đáp án</summary>

Dùng queue có giới hạn để tạo backpressure: `put` chặn producer, hoặc `offer` có timeout rồi reject/trả 429. Không bao giờ dùng queue không giới hạn làm "giải pháp".

Các bước khác: `CallerRunsPolicy` nếu dùng executor; tăng số consumer nếu consumer không bị giới hạn bởi tài nguyên khác; xử lý theo lô (`drainTo`); nếu dữ liệu không được mất thì chuyển sang message broker bền vững (Kafka) thay vì queue trong bộ nhớ; giám sát độ dài queue hoặc consumer lag.

Điểm cộng: nói được vì sao queue không giới hạn chỉ "trì hoãn" sự cố: latency tăng dần rồi OOM, không có tín hiệu sớm.

</details>

**Q24. Viết code in số chẵn lẻ bằng 2 thread. Làm sao mở rộng ra N thread in xoay vòng?**
<details><summary>Đáp án</summary>

Xem Phần 7.1 (wait/notifyAll hoặc hai semaphore). Mở rộng ra N thread: mảng N semaphore, `semaphore[0]` có 1 permit, các cái khác 0; thread i `acquire` `semaphore[i]`, in, rồi `release` `semaphore[(i+1) % N]`.

Cách khác: `ReentrantLock` cùng một biến `turn` và N `Condition`, `signal` đúng thread kế tiếp để tránh `signalAll`.

Điểm cộng: nhắc dùng `while` khi chờ, xử lý interrupt, và đảm bảo kết thúc gọn (không thread nào chờ mãi ở cuối).

</details>

---

## Bẫy thường gặp & câu hỏi follow-up

1. **"CHM khóa toàn bộ map khi ghi."**
   - (a) Sai: nghĩ CHM giống `Hashtable`.
   - (b) Vì sao sai: Java 8 khóa theo bin, bin rỗng dùng CAS không khóa, đọc không khóa.
   - (c) Đúng: "Khóa theo bin bằng `synchronized` trên node đầu; nhiều thread ghi bin khác nhau chạy song song."

2. **"CHM Java 8 vẫn dùng Segment."**
   - (a) Sai: mô tả cấu trúc Java 7 như hiện hành.
   - (b) Vì sao sai: Java 8 chỉ còn class `Segment` rỗng phục vụ tương thích serialization.
   - (c) Đúng: "Java 8 dùng một mảng Node, CAS cộng synchronized theo bin."

3. **"CHM thread-safe nên `if (!map.containsKey(k)) map.put(k, v)` là an toàn."**
   - (a) Sai: tin rằng ghép các lời gọi thread-safe thì vẫn thread-safe.
   - (b) Vì sao sai: thao tác ghép không nguyên tử; hai thread cùng thấy chưa có và cùng put.
   - (c) Đúng: "Dùng `putIfAbsent`, `computeIfAbsent`, `merge`."

4. **I/O trong `computeIfAbsent`.**
   - (a) Sai: `cache.computeIfAbsent(id, k -> httpClient.get(k))`.
   - (b) Vì sao sai: hàm chạy khi giữ khóa bin, chặn mọi key khác chung bin.
   - (c) Đúng: "Lưu `CompletableFuture` làm value, hoặc dùng Caffeine `AsyncLoadingCache`."

5. **`Collections.synchronizedList` duyệt không khóa.**
   - (a) Sai: `for (x : syncList)` mà không `synchronized`.
   - (b) Vì sao sai: iterator vẫn fail-fast, có thể ném CME khi thread khác sửa.
   - (c) Đúng: "Bọc vòng duyệt trong `synchronized(list)`, hoặc dùng `CopyOnWriteArrayList`."

6. **`LinkedBlockingQueue()` không tham số.**
   - (a) Sai: nghĩ queue có giới hạn mặc định hợp lý.
   - (b) Vì sao sai: capacity mặc định là `Integer.MAX_VALUE`, gần như không giới hạn.
   - (c) Đúng: "Luôn truyền capacity."

7. **Quên `countDown()` trong `finally`; quên timeout cho `await`.**
   - (a) Sai: gọi `countDown()` ở cuối khối try.
   - (b) Vì sao sai: task ném exception thì không bao giờ countDown, `await()` treo mãi.
   - (c) Đúng: "`countDown()` trong `finally`, và `await(timeout)` để có lối thoát."

8. **Semaphore release thừa.**
   - (a) Sai: release trong `finally` dù acquire thất bại:

     ```java
     // SAI: nếu tryAcquire trả false vẫn release
     try { if (!sem.tryAcquire()) return; work(); } finally { sem.release(); }
     ```
   - (b) Vì sao sai: semaphore không có owner, release thừa làm số permit tăng dần, giới hạn mất tác dụng.
   - (c) Đúng: "Chỉ vào try/finally sau khi acquire thành công: `if (!sem.tryAcquire()) return; try { work(); } finally { sem.release(); }`."

9. **"Virtual thread nhanh hơn."**
   - (a) Sai: chuyển task CPU-bound sang virtual thread để tăng tốc.
   - (b) Vì sao sai: số carrier bằng số core; virtual thread không làm CPU nhanh hơn, chỉ scale tốt hơn cho I/O-bound.
   - (c) Đúng: "Virtual thread tăng throughput cho I/O-bound, không giảm latency."

10. **Pool virtual thread để "giới hạn".**
    - (a) Sai: `newFixedThreadPool(50, virtualFactory)`.
    - (b) Vì sao sai: giới hạn sai chỗ; virtual thread không phải tài nguyên đắt.
    - (c) Đúng: "Dùng `Semaphore(50)` quanh lời gọi tới tài nguyên cần giới hạn."

11. **"`synchronized` luôn gây pinning."**
    - (a) Sai: cấm hẳn `synchronized` khi dùng virtual thread.
    - (b) Vì sao sai: chỉ khi chặn bên trong, và chỉ trên JDK 21–23. Follow-up: "JDK 24 thay đổi gì?"
    - (c) Đúng: "JEP 491 ở JDK 24 cho phép virtual thread unmount khi chặn trong `synchronized`."

12. **Nói Structured Concurrency/Scoped Values là "tính năng Java 21" mà không nói rõ preview.**
    - (a) Sai: giới thiệu như API ổn định của Java 21.
    - (b) Vì sao sai: Structured Concurrency vẫn preview tới JDK 25 (API thay đổi lớn ở JDK 25); Scoped Values preview ở 21–24, final ở 25.
    - (c) Đúng: nêu trạng thái theo từng phiên bản.

13. **Follow-up: "Virtual thread có dùng được với `ThreadLocal`, `synchronized`, JDBC không?"**
    - (a) Sai: "Không, phải viết lại code."
    - (b) Vì sao sai: tất cả đều hoạt động đúng; vấn đề chỉ là hiệu năng và pinning.
    - (c) Đúng: "Có, đều chạy đúng; cần lưu ý pinning trên JDK 21–23 và bộ nhớ của ThreadLocal."

14. **Follow-up: "Bật virtual threads rồi thì còn cần WebFlux không?"**
    - (a) Sai: "WebFlux đã lỗi thời."
    - (b) Vì sao sai: WebFlux vẫn có thế mạnh riêng.
    - (c) Đúng: "Với đa số ứng dụng CRUD I/O-bound thì virtual thread đơn giản hơn; WebFlux vẫn hữu ích cho streaming, backpressure đầu-cuối, SSE/WebSocket quy mô lớn."

---

## Bài tập thực hành

1. **CHM vs synchronizedMap vs HashMap:** 8 thread, mỗi thread `merge` 1 triệu lần trên 1.000 key; kiểm tra tổng (HashMap sẽ sai) và đo thời gian (dùng JMH nếu có thể).
2. **Recursive update:** viết Fibonacci memo bằng `computeIfAbsent` đệ quy, chạy trên Java 17/21 để thấy `IllegalStateException`; sửa bằng cách không sửa map bên trong hàm compute.
3. **Producer–consumer:** 2 producer, 4 consumer, `ArrayBlockingQueue(50)`, dừng gọn bằng poison pill (dùng `CountDownLatch` để biết khi nào cả 2 producer xong rồi mới gửi pill).
4. **Virtual threads vs platform threads:** chạy 10.000 task `Thread.sleep(1s)` với `newFixedThreadPool(200)` và với `newVirtualThreadPerTaskExecutor()`, so sánh thời gian. Sau đó thêm `synchronized` quanh `sleep` và chạy trên JDK 21 với `-Djdk.tracePinnedThreads=full` để thấy pinning (so sánh với JDK 24+ nếu có).
5. **In chẵn lẻ & ABC:** cài cả 2 cách cho bài chẵn lẻ, rồi mở rộng ra 3 thread in "ABCABC..." 10 lần.
6. **Rate limiter:** cài token bucket, viết test bắn 1.000 request từ 20 thread trong 2 giây, kiểm tra số request được phép xấp xỉ capacity + tốc độ nạp × 2. Mở rộng: map theo user với Caffeine để có eviction.

---

## Tài liệu tham khảo

- Brian Goetz et al., *Java Concurrency in Practice* — chương 5 (Building Blocks), 12 (Testing), 14 (Building Custom Synchronizers).
- Javadoc `java.util.concurrent` (`ConcurrentHashMap`, `BlockingQueue`, `CountDownLatch`, `CyclicBarrier`, `Phaser`, `Semaphore`, `Exchanger`): https://docs.oracle.com/en/java/javase/21/docs/api/
- Oracle — Virtual Threads guide (Core Libraries, Java 21): https://docs.oracle.com/en/java/javase/21/
- OpenJDK JEPs — 444 (Virtual Threads), 491 (Synchronize Virtual Threads without Pinning), 453/505 (Structured Concurrency), 446/506 (Scoped Values): https://openjdk.org/jeps/0
- Spring Boot Reference — Virtual threads, Task Execution: https://docs.spring.io/spring-boot/
- Mã nguồn OpenJDK (đọc `ConcurrentHashMap.java`): https://github.com/openjdk/jdk
