# JVM: bộ nhớ, GC, class loading và troubleshoot (bản phân tích sâu)

> Bản này chỉ giữ **9 chủ đề gần như chắc chắn bị hỏi ở vòng senior**, nhưng mỗi chủ đề được mổ xẻ tới tận cơ chế: đi qua ví dụ có số liệu thật, log thật, thread dump thật, rồi tới các câu hỏi đào sâu mà interviewer hay hỏi tiếp. Mục tiêu là đọc xong không cần mở thêm tài liệu nào khác.
>
> Bản đầy đủ: [01-jvm-memory-gc.md](../02-jvm/01-jvm-memory-gc.md) và [02-classloading-jit-tuning.md](../02-jvm/02-classloading-jit-tuning.md). Code chạy thử: [02-jvm/examples/](../02-jvm/examples/) (xem [README](../02-jvm/examples/README.md)).
>
> **Về số liệu trong bài.** Mọi GC log, thread dump, histogram, output `PrintCompilation` trích trong bài đều được chạy thật trên máy tác giả (OpenJDK 26.0.2, Windows, 18 CPU), bằng các ví dụ trong `02-jvm/examples` hoặc bằng chương trình nhỏ viết kèm trong bài. Con số trên máy bạn sẽ khác, nhưng **cấu trúc log và xu hướng** thì giống nhau trên Java 17/21. Chỗ nào hành vi phụ thuộc phiên bản đều được đánh dấu ⚠️.
>
> Các lệnh `▶ Chạy thử` chạy từ **thư mục gốc repo**, sau khi đã compile một lần bằng `mvn -q -f 02-jvm/examples/pom.xml compile`. Phần lớn ví dụ cần truyền flag cho JVM nên được chạy bằng `java` trực tiếp, không qua `exec:java`. Trên console Windows, thêm `-Dstdout.encoding=UTF-8` nếu tiếng Việt hiển thị lỗi.

## Mục lục

- [1. Vùng nhớ JVM và vòng đời một object](#1-vùng-nhớ-jvm-và-vòng-đời-một-object)
- [2. GC tìm rác thế nào: GC roots, reachability, stop-the-world](#2-gc-tìm-rác-thế-nào-gc-roots-reachability-stop-the-world)
- [3. G1 bên trong và cách đọc GC log](#3-g1-bên-trong-và-cách-đọc-gc-log)
- [4. ZGC và cách chọn GC](#4-zgc-và-cách-chọn-gc)
- [5. Memory leak và OutOfMemoryError: chẩn đoán từng bước](#5-memory-leak-và-outofmemoryerror-chẩn-đoán-từng-bước)
- [6. CPU 100% và ứng dụng treo: đọc thread dump từng bước](#6-cpu-100-và-ứng-dụng-treo-đọc-thread-dump-từng-bước)
- [7. Class loading và parent delegation](#7-class-loading-và-parent-delegation)
- [8. JIT, warm-up và deoptimization](#8-jit-warm-up-và-deoptimization)
- [9. JVM trong container](#9-jvm-trong-container)
- [Các câu hỏi nhanh](#các-câu-hỏi-nhanh)
- [Tự kiểm tra](#tự-kiểm-tra)

---

## 1. Vùng nhớ JVM và vòng đời một object

**Interviewer muốn kiểm tra gì.** Câu mở đầu thường là "JVM có những vùng nhớ nào?" hoặc "kể vòng đời của một object từ lúc `new` tới lúc bị thu hồi". Người mới thường dừng ở mức kể tên Heap, Stack, Metaspace. Người hiểu cơ chế thì giải thích được vì sao `new` trong Java rất rẻ, object đi từ Eden qua Survivor sang Old theo quy tắc nào, và vì sao tuổi tối đa của object là 15. Người từng làm production còn nói được loại object "sống trung bình" (sống qua vài lần GC rồi mới chết) gây hại ra sao, và đọc được bảng tuổi object trong GC log.

### 1.1. Bài toán cụ thể

Giả sử bạn viết service nhận lệnh đặt mua chứng khoán. Mỗi lệnh tạo ra một `OrderEvent`, một mảng `byte[256]` chứa bản tin gốc, và vài chuỗi JSON tạm để ghi log. Phần lớn những object này chỉ sống vài micro giây. Nhưng service còn giữ **cửa sổ 20.000 lệnh gần nhất** để tra cứu, nên cứ 10 lệnh thì có 1 lệnh sống lâu hơn, khoảng vài trăm mili giây, rồi mới bị đẩy ra khỏi cửa sổ.

```java
record OrderEvent(long id, String symbol, long qty, long price, byte[] raw) {}

OrderEvent e = new OrderEvent(id++, "VNM", 100, 70_000, new byte[256]); // phần lớn chết ngay
String json = "{\"id\":" + e.id() + ",\"symbol\":\"" + e.symbol() + "\"}"; // rác tạm
if (id % 10 == 0) {               // 10% lệnh vào cửa sổ trượt
    recent.addLast(e);
    if (recent.size() > 20_000) recent.removeFirst();
}
```

Trên máy tác giả, đoạn code này (lấy từ `GcLogDemo`) xử lý **54 triệu lệnh trong 3 giây**. Từ đó nảy ra ba câu hỏi. Các object này nằm ở đâu trong bộ nhớ? Ai cấp chỗ cho chúng mà nhanh đến vậy? Và vì sao một lệnh nằm trong cửa sổ lại "đắt" với GC hơn hẳn một lệnh chết ngay? Nếu không hiểu vòng đời object, khi GC pause tăng bạn sẽ dễ chỉnh sai cờ, ví dụ tăng heap mà vấn đề vẫn nguyên đó.

### 1.2. Bên trong hoạt động thế nào — đi từng bước

Phần này đi theo đúng hành trình của một object: nó được đặt vào vùng nhớ nào, chiếm bao nhiêu byte, được cấp chỗ ra sao, và di chuyển qua các vùng thế nào cho tới khi bị thu hồi.

**Cần nhớ:** 5 vùng nhớ (Heap, Method Area/Metaspace, JVM stack, PC register, native method stack); Eden → Survivor → Old; TLAB; tenuring threshold (tuổi tối đa 15); `-Xmx`.

**Bước 1: JVM chia bộ nhớ thành những vùng nào?** Điều quan trọng nhất cần nhớ là **có vùng dùng chung cho mọi thread, và có vùng riêng của từng thread**. Vùng dùng chung thì cần GC dọn và cần đồng bộ khi nhiều thread cùng ghi. Vùng riêng thì tự dọn khi method kết thúc.

**Theo đặc tả JVM, có đúng 5 vùng nhớ lúc chạy (runtime data areas): 2 vùng dùng chung và 3 vùng riêng của từng thread.** Đây là danh sách interviewer chờ nghe khi hỏi "JVM có những vùng nhớ nào", nên hãy kể đủ cả năm, theo thứ tự:

1. **Heap** (dùng chung) chứa mọi object và mảng tạo bằng `new`. Đây là vùng GC quản lý.
2. **Method Area** (dùng chung) chứa metadata của class: tên field, danh sách method, bytecode, và **runtime constant pool** (bảng hằng số cùng các tham chiếu dạng tên tới class, method, field khác). "Method Area" là tên trong đặc tả; HotSpot hiện thực nó bằng **Metaspace** từ Java 8, trước đó là PermGen. Vì vậy khi nói chuyện, "Method Area" và "Metaspace" thường được dùng thay cho nhau.
3. **JVM stack** (riêng từng thread) chứa các stack frame của những method đang chạy trên thread đó.
4. **PC register** (riêng từng thread) ghi thread đang chạy tới lệnh bytecode nào.
5. **Native method stack** (riêng từng thread) chứa frame của method native, tức code C/C++ gọi qua JNI. HotSpot gộp vùng này chung với JVM stack, nên trên thực tế bạn ít khi phân biệt chúng.

Đoạn code nhỏ dưới đây chỉ ra mỗi thứ trong một class bình thường rơi vào vùng nào:

```java
class Order {                        // metadata của class Order        → Method Area (Metaspace)
    static int count;                // giá trị static field            → Heap (gắn với object Class, từ Java 8)
    long price;                      // field của object                → Heap, nằm trong chính object Order
}

void place() {                       // mỗi lần place() chạy            → một frame mới trên JVM stack của thread
    Order o = new Order();           // biến o: trong frame; object Order: trên Heap
    long now = System.currentTimeMillis(); // method native             → native method stack (HotSpot: chung JVM stack)
}                                    // suốt thời gian chạy, PC register của thread ghi lệnh bytecode hiện tại
```

Đi qua đoạn code: bản mô tả class `Order` chỉ có một bản trong Method Area dù bạn tạo bao nhiêu object. Mỗi lần `new Order()` thì có thêm một object trên Heap, và field `price` nằm ngay trong object đó. Biến `o` và `now` là biến local nên nằm trong frame của `place()`, và frame biến mất khi `place()` trả về. Ngoài năm vùng của đặc tả, một process HotSpot thật còn dùng thêm bộ nhớ ngoài heap như code cache, direct buffer và cấu trúc dữ liệu của GC. Đặc tả không liệt kê chúng, nhưng chúng tốn RAM thật (mục 9). Sơ đồ dưới gom cả hai loại:

```
                ┌──────────────────────── Process JVM (RSS) ─────────────────────────┐
 Dùng chung     │  HEAP (-Xms/-Xmx, GC quản lý)                                      │
 giữa thread    │   ┌──────────── Young ─────────────┐ ┌─────────── Old ───────────┐ │
                │   │ Eden (TLAB T1 | TLAB T2 | ...) │ │ object sống lâu           │ │
                │   │ Survivor S0 | Survivor S1      │ │                           │ │
                │   └────────────────────────────────┘ └───────────────────────────┘ │
                │  Metaspace (metadata class, native memory)  Code cache (mã JIT)    │
                │  Direct buffer (Netty/NIO)  Cấu trúc GC (card table, RSet)         │
 Riêng từng     │  Thread T1: JVM stack [frame main][frame placeOrder] + PC register │
 thread         │  Thread T2: JVM stack [...]                                        │
                └────────────────────────────────────────────────────────────────────┘
```

Khung ngoài cùng là toàn bộ bộ nhớ của process JVM. **RSS** (Resident Set Size) là lượng RAM thật mà hệ điều hành đang cấp cho process đó. Bên trong có mấy vùng chính:

- **Heap** chứa mọi object và mảng tạo bằng `new`. Đây là vùng duy nhất GC quản lý, và kích thước của nó được giới hạn bằng `-Xms` (ban đầu) và `-Xmx` (tối đa). Từ Java 7, String pool nằm trong heap. Từ Java 8, static field cũng nằm trong heap, gắn với object `java.lang.Class` của class đó.
- **Metaspace** (có từ Java 8, thay cho PermGen) chứa **metadata của class**, tức là bản mô tả class: tên field, danh sách method, bytecode, constant pool. Metaspace nằm trong **native memory**, nghĩa là bộ nhớ của process nằm ngoài heap Java, và mặc định không có giới hạn trên.
- **Code cache** chứa mã máy mà JIT biên dịch ra (mục 8). **Direct buffer** là bộ nhớ ngoài heap mà Netty, NIO dùng để đọc ghi mạng. **Card table** và **RSet** là cấu trúc phụ của GC, sẽ giải thích ở mục 3. Cả ba đều nằm ngoài heap, nên `-Xmx` không giới hạn chúng (mục 9 sẽ cho thấy điều này quan trọng thế nào trong container).
- **JVM stack** là vùng riêng của mỗi thread. Mỗi lần gọi method, JVM đẩy lên stack một **stack frame** chứa **biến local, tham số** và **operand stack**. Operand stack là vùng nháp nơi các lệnh bytecode đặt toán hạng để tính toán, ví dụ lệnh cộng lấy hai số ở đỉnh vùng này. Khi method kết thúc, frame bị lấy ra và mọi thứ trong đó biến mất theo, nên stack không cần GC dọn.
- **PC register** của mỗi thread ghi lại thread đó đang chạy tới lệnh bytecode nào.

Để thấy rõ cái gì nằm ở đâu, xét method `placeOrder(long price)` đang chạy trên thread `http-nio-8080-exec-1`:

```java
void placeOrder(long price) {
    int qty = 100;
    Order o = new Order("VNM", price, qty);
    repo.save(o);
}
```

| Thứ | Nằm ở đâu | Vì sao |
|---|---|---|
| `price` (tham số `long`), `qty` (biến local `int`) | Trong frame của `placeOrder` trên stack của thread này | Biến local luôn nằm trong frame, dù là primitive |
| `o` (biến local kiểu reference) | Trong frame, chỉ chứa "địa chỉ" (reference) 4 hoặc 8 byte | Bản thân biến là biến local |
| Object `Order` mà `o` trỏ tới, cùng field `long price` bên trong nó | Trên heap | Mọi object nằm trên heap, và field primitive nằm chung với object chứa nó |
| Class `Order` (danh sách field, bytecode của method) | Metaspace | Đây là metadata của class |

> ⚠️ Câu "primitive nằm trên stack, object nằm trên heap" là **sai**. Cách nói đúng: **biến local** (cả primitive lẫn reference) nằm trong frame; còn **field** (kể cả field primitive) nằm cùng object trên heap. Ngoại lệ duy nhất là khi JIT xóa luôn việc cấp phát object nhờ escape analysis (bước 4).

> 💡 **Liên hệ .NET**: Heap của Java tương ứng với managed heap của CLR, còn stack của thread thì giống hệt. Metaspace gần với các "loader heap" nơi CLR giữ metadata kiểu (MethodTable), cũng nằm ngoài vùng GC dọn hằng ngày. Khác biệt lớn: Java chưa có `struct` (value type do người dùng định nghĩa) ở dạng chính thức (Project Valhalla vẫn đang phát triển), nên mọi kiểu bạn tự viết, kể cả `record`, đều là object trên heap; chỉ 8 kiểu primitive mới được lưu trực tiếp trong frame hay trong field.

**Bước 2: một object thực sự chiếm bao nhiêu byte?** Câu này hay bị hỏi vì nó giải thích vì sao `List<Integer>` tốn bộ nhớ hơn `int[]` rất nhiều. Trên HotSpot 64-bit, mỗi object bắt đầu bằng một phần đầu gọi là **object header**, dài 12 byte, gồm hai phần:

- **Mark word** (8 byte) là chỗ JVM ghi thông tin quản lý object: hash code, **tuổi GC** (4 bit, sẽ quay lại ở bước 5) và trạng thái khóa khi object được dùng trong `synchronized`.
- **Con trỏ class** (4 byte) trỏ tới bản mô tả class trong Metaspace, để JVM biết object này thuộc kiểu gì. Con trỏ này vốn dài 8 byte nhưng được nén xuống 4 byte (kỹ thuật **compressed class pointers**, bật mặc định).

Sau header là các field của object. Cuối cùng JVM thêm **padding** (byte đệm) để tổng kích thước tròn lên bội số của 8, vì HotSpot luôn đặt object ở địa chỉ chia hết cho 8. Riêng mảng có thêm 4 byte lưu độ dài.

> 📎 **Để tra mã nguồn (không cần thuộc):** trong mã HotSpot và trong nhiều bài viết, con trỏ class được gọi là *klass pointer* (viết bằng chữ "k" để phân biệt cấu trúc C++ `Klass` với `java.lang.Class`).

Ta tính tay vài object, rồi đối chiếu với số liệu thật. Số liệu thật lấy từ lệnh `jcmd <pid> GC.class_histogram`, lệnh này đếm số instance và tổng byte của từng class đang sống trong heap. Chương trình đo giữ 200.000 record `OrderSnapshot(long orderId, String symbol, byte[] raw)` trong một `HashMap<Long, ...>`. Mỗi reference tốn 4 byte vì JVM nén reference (giải thích ở câu hỏi nhanh Q4).

| Object | Tính tay | Histogram thật (bytes / số instance) |
|---|---|---|
| `OrderSnapshot` (1 `long` + 2 reference) | 12 + 8 + 4 + 4 = 28, padding lên **32** | 6.400.000 / 200.000 = **32** |
| `java.lang.Long` (1 `long`) | 12 + 8 = 20, padding lên **24** | 4.803.072 / 200.128 = **24** |
| `HashMap$Node` (`int hash` + 3 reference) | 12 + 4 + 3×4 = 28, padding lên **32** | 6.595.424 / 206.107 = **32** |
| `byte[100]` | 16 (12 header + 4 độ dài) + 100 = 116, padding lên **120** | khớp (cột `[B` gồm cả các mảng byte khác) |
| `OrderEvent` của bài toán (3 `long` + 2 reference) | 12 + 24 + 8 = 44, padding lên **48** | |

Hệ quả thực tế: mỗi entry của `Map<Long, OrderSnapshot>` tốn 32 byte cho `Node`, 24 byte cho key `Long` và 32 byte cho record, tổng cộng 88 byte, **trước khi** tính tới dữ liệu thật mà record chứa. Đây cũng là lý do `List<Integer>` tốn gấp nhiều lần `int[]`: mỗi số nguyên 4 byte bị bọc trong một object 16 byte, cộng thêm một reference 4 byte trỏ tới nó.

**Bước 3: `new` được cấp chỗ thế nào mà nhanh vậy?** Heap là vùng dùng chung. Nếu 200 thread cùng gọi `new` và mỗi lần phải khóa heap để giành chỗ, cấp phát sẽ thành nút cổ chai. HotSpot tránh chuyện này bằng hai kỹ thuật đi cùng nhau:

- **Bump-the-pointer** ("đẩy con trỏ"). Vùng trống được giữ thành một khối liền, có một con trỏ đánh dấu chỗ trống bắt đầu từ đâu. Cấp phát một object chỉ là lấy vị trí con trỏ hiện tại làm địa chỉ object, rồi đẩy con trỏ lên thêm đúng kích thước object. Toàn bộ chỉ tốn vài lệnh máy.
- **TLAB (Thread-Local Allocation Buffer)**. Mỗi thread được chia riêng một mẩu Eden gọi là TLAB, và chỉ thread đó cấp phát trong mẩu ấy. Vì không ai khác đụng vào, thread cấp phát bằng bump-the-pointer mà **không cần khóa**. Chỉ khi TLAB đầy, thread mới phải xin một mẩu mới từ Eden chung, và việc xin này dùng một lệnh atomic (CAS, so sánh rồi hoán đổi) thay vì khóa.

Bạn có thể quan sát TLAB bằng cờ `-Xlog:gc+tlab=trace`. Chạy `GcLogDemo` với cờ này, thread main được cấp TLAB khoảng **60–80KB**, và kích thước này tự điều chỉnh theo tốc độ cấp phát của thread. Một dòng log như sau:

```
[0.051s][trace][gc,tlab] TLAB: fill thread: 0x000002895ce717b0 [id: 38200] desired_size: 60KB slow allocs: 0  refill waste: 968B ... refills: 35 waste  1.2% ...
```

Đọc từng trường:

- `[0.051s][trace][gc,tlab]` là thời điểm (giây tính từ lúc JVM khởi động), mức log và nhóm log. Mọi dòng unified logging của JVM đều có ba phần này ở đầu.
- `fill thread: 0x000002895ce717b0 [id: 38200]` cho biết dòng này nói về thread nào: địa chỉ của thread trong JVM và id hệ điều hành của nó.
- `desired_size: 60KB` là kích thước TLAB mà JVM định cấp cho thread này ở lần tới. Thread cấp phát càng nhiều thì con số này càng lớn.
- `slow allocs: 0` là số lần thread phải cấp phát **ngoài** TLAB (đường chậm, cần đồng bộ). Bằng 0 nghĩa là mọi lần `new` đều đi đường nhanh.
- `refill waste: 968B` là một ngưỡng. Khi một object không vừa phần còn lại của TLAB, JVM so phần còn lại với ngưỡng này. Nếu phần còn lại nhỏ hơn 968 byte, JVM bỏ luôn cái đuôi đó và xin TLAB mới. Nếu phần còn lại lớn hơn, bỏ đi thì phí, nên JVM giữ TLAB lại và cấp riêng object đó ở ngoài TLAB.
- `refills: 35` là số lần thread đã xin TLAB mới, và `waste 1.2%` là tỉ lệ bộ nhớ bị bỏ phí do những cái đuôi TLAB bị bỏ trống.

Tóm lại, thread này cấp phát gần như hoàn toàn không cần đồng bộ, và chỉ phí khoảng 1% bộ nhớ cho sự tiện lợi đó.

**Bước 4: có khi nào `new` không cấp phát gì cả?** Có. Trình biên dịch JIT C2 (mục 8) có một phân tích gọi là **escape analysis**: nó xem object có "thoát" ra khỏi method hay không. Object thoát khi nó được trả về, được gán vào field của object khác, hoặc được truyền vào method mà JIT không nhìn vào được. Nếu object không thoát, C2 làm **scalar replacement**: không tạo object nữa, mà biến từng field của nó thành biến local riêng, nhiều khi nằm luôn trong thanh ghi CPU.

`EscapeAnalysisDemo` kiểm chứng điều này. Method `distance` tạo hai object `Point` tạm để tính khoảng cách, và chương trình đo số byte mà thread đã cấp phát:

```
[KẾT QUẢ] distance (NoEscape):              0 byte cho 10,000,000 lần gọi ≈ 0.00 byte/lần     (mặc định)
[KẾT QUẢ] distance (NoEscape):    640,000,000 byte cho 10,000,000 lần gọi ≈ 64.00 byte/lần    (-XX:-DoEscapeAnalysis)
```

Dòng đầu chạy với cấu hình mặc định: 10 triệu lần gọi mà không cấp phát byte nào. Dòng thứ hai tắt escape analysis bằng `-XX:-DoEscapeAnalysis`: mỗi lần gọi tốn đúng 64 byte, tức hai object `Point`, mỗi cái 32 byte. Hai điều cần nhớ ở đây. Thứ nhất, HotSpot **không** cấp phát object trên stack như nhiều bài viết nói; object biến mất hẳn. Thứ hai, chỉ code đã được **C2** biên dịch mới có tối ưu này, nên lúc mới khởi động object vẫn được cấp phát bình thường.

**Bước 5: object di chuyển qua các vùng thế nào?** Heap chia thành **young gen** (thế hệ trẻ, gồm Eden và hai vùng Survivor S0, S1) và **old gen** (thế hệ già). Lý do chia như vậy sẽ bàn ở mục 1.3; ở đây ta xem quy tắc di chuyển:

1. Object mới sinh ra trong Eden, cụ thể là trong TLAB của thread tạo ra nó.
2. Khi Eden đầy, JVM chạy **minor GC** (còn gọi là young GC). Object còn sống trong Eden và trong Survivor đang dùng (gọi là "from") được **copy** sang Survivor còn trống (gọi là "to"), hoặc sang Old, và tuổi của chúng tăng 1. Sau đó toàn bộ Eden coi như trống. Hai Survivor đổi vai cho nhau ở lần sau.
3. Object có tuổi **đạt tới tenuring threshold** (ngưỡng tuổi) thì được **promote**, tức chuyển sang Old, thay vì ở lại Survivor.
4. Tenuring threshold **không cố định ở 15**. Đầu mỗi lần young GC, JVM xem lượng object trong Survivor ở từng tuổi, rồi cộng dồn kích thước từ tuổi nhỏ đến tuổi lớn. Tuổi đầu tiên làm tổng cộng dồn vượt quá **desired survivor size** sẽ trở thành ngưỡng mới. Desired survivor size mặc định bằng **50%** dung lượng Survivor, tức JVM muốn Survivor chỉ đầy khoảng một nửa. Mục đích của việc hạ ngưỡng là không để Survivor tràn.

> 📎 **Để tra mã nguồn (không cần thuộc):** tỉ lệ 50% là cờ `-XX:TargetSurvivorRatio`; tuổi tối đa là cờ `-XX:MaxTenuringThreshold`.

Quy tắc thứ 4 nghe trừu tượng, nên ta xem nó diễn ra trong log thật. Đây là log của `GcLogDemo` chạy với G1, cờ `-Xmx256m -Xlog:gc*,gc+age=trace`. G1 chia heap thành các ô 1MB gọi là region (mục 3), và lúc đầu chỉ có 1 region làm Survivor:

```
GC(0) Desired survivor size 524288 bytes, new threshold 15 (max threshold 15)
GC(0) - age   1:     462128 bytes,     462128 total
GC(0) Eden regions: 4->0(3)   Survivor regions: 0->1(1)   Old regions: 2->2
GC(1) Desired survivor size 524288 bytes, new threshold 15 (max threshold 15)
GC(1) - age   1:     260728 bytes,     260728 total
GC(1) - age   2:     457032 bytes,     717760 total
GC(1) Eden regions: 3->0(3)   Survivor regions: 1->1(1)   Old regions: 2->2
GC(2) Desired survivor size 524288 bytes, new threshold 2 (max threshold 15)
GC(2) - age   1:     263856 bytes,     263856 total
GC(2) - age   2:     253120 bytes,     516976 total
GC(2) Eden regions: 3->0(16)  Survivor regions: 1->1(1)   Old regions: 2->3
GC(3) Desired survivor size 1572864 bytes, new threshold 15 (max threshold 15)
```

Trước khi đi từng dòng, hãy biết cách đọc ba loại dòng trong log này:

- `GC(n)` là số thứ tự lần GC, đếm từ 0.
- `Desired survivor size X bytes, new threshold N (max threshold 15)` cho biết lượng byte JVM muốn giữ trong Survivor, ngưỡng tuổi sẽ áp dụng, và ngưỡng tối đa cho phép.
- `- age 2: 457032 bytes, 717760 total` nghĩa là có 457.032 byte object đang ở tuổi 2, và cộng dồn từ tuổi 1 tới tuổi 2 được 717.760 byte.
- `Eden regions: 3->0(16)` nghĩa là trước GC có 3 region Eden, sau GC còn 0, và số trong ngoặc là số region Eden mà G1 dự định dùng cho lần tới.

| Bước | Trạng thái | Giải thích |
|---|---|---|
| GC(0) | 462.128 byte sống sót từ Eden, tuổi 1, vào 1 region Survivor | Desired survivor size = 1MB × 50% = 524.288 byte. Chưa vượt, nên ngưỡng giữ ở 15 |
| GC(1) | Tuổi 1: 260.728 byte (lứa mới); tuổi 2: 457.032 byte (lứa của GC(0) sống thêm một vòng) | Cộng dồn tới tuổi 2 là 717.760, lớn hơn 524.288. Survivor sắp tràn |
| Đầu GC(2) | **new threshold 2** | Tuổi đầu tiên làm tổng vượt ngưỡng là 2, nên ngưỡng hạ từ 15 xuống 2 |
| GC(2) | Old regions 2 → 3 | Lứa đang ở tuổi 2 (457.032 byte) đạt ngưỡng nên bị promote sang Old. Lứa tuổi 1 được copy, lên tuổi 2 và ở lại Survivor (253.120 byte) |
| GC(2) | Eden regions `3->0(16)` | G1 thấy pause chỉ khoảng 2ms, còn xa mục tiêu 200ms, nên nới young gen từ 3 lên 16 region cho lần sau |
| Đầu GC(3) | Desired survivor size 1.572.864, ngưỡng về lại 15 | Survivor giờ được cấp 3 region, 3MB × 50% = 1,5MB, đủ chỗ nên ngưỡng được nới lại |

Bài học từ trace này: object trong cửa sổ 20.000 lệnh không chết trong Eden. Nó bị copy qua lại giữa các Survivor, rồi khi Survivor chật thì **bị promote sớm** sang Old, dù chỉ vài trăm mili giây sau nó cũng chết. Hiện tượng này gọi là **premature promotion** (promote sớm). Rác đã nằm ở Old thì young GC không dọn được, phải chờ chu kỳ dọn Old, vốn đắt hơn nhiều.

**Vì sao dọn cả trăm MB rác lại nhanh?** Chi phí của young GC tỉ lệ với **lượng object còn sống** (vì chỉ object sống mới phải copy), không tỉ lệ với lượng rác. Dòng cuối log của lần chạy trên cho thấy rõ:

```
GC(142) Pause Young (Normal) (G1 Evacuation Pause) 164M->17M(256M) 2.344ms
```

Đọc từng phần: đây là lần GC thứ 142, loại young pause bình thường, nguyên nhân là Eden đầy (`G1 Evacuation Pause`). Heap đang dùng giảm từ 164MB xuống 17MB, trên tổng heap 256MB, và ứng dụng bị dừng 2,344ms. Nghĩa là GC dọn 147MB rác chỉ trong 2,3ms, vì nó chỉ phải copy khoảng 17MB object còn sống. Cả lần chạy có 143 young GC, mỗi lần giải phóng khoảng 146MB. Từ đó suy ra **tốc độ cấp phát khoảng 143 × 146MB / 3 giây ≈ 7GB/s**, trong khi tổng thời gian dừng chỉ 317ms.

### 1.3. Vì sao thiết kế như vậy — trade-off

- **Vì sao phải chia thế hệ?** Thiết kế này dựa trên một quan sát thực nghiệm gọi là **weak generational hypothesis** (giả thuyết thế hệ yếu): hầu hết object chết trẻ, và hiếm khi object già trỏ sang object trẻ. Nếu dọn riêng vùng trẻ thật thường xuyên thì mỗi lần dọn rất rẻ, vì chỉ có ít object sống phải copy. Cái giá là GC phải biết những reference nào đi từ Old sang Young, nếu không nó sẽ tưởng object trẻ đó là rác. Để biết, JVM chèn một đoạn code nhỏ gọi là **write barrier** vào sau mỗi lệnh gán reference, đoạn này đánh dấu vào **card table** (bảng chia heap thành các ô nhỏ, ô nào có reference mới được gán thì bị đánh dấu "bẩn"). Mục 3 sẽ đi chi tiết. Mỗi lệnh gán reference vì vậy tốn thêm vài lệnh máy.
- **Vì sao young gen dùng copying với hai Survivor?** Copying chỉ tốn công cho object sống, và sau khi copy thì vùng trống là một khối liền, nên cấp phát lại được bằng bump-the-pointer mà không bị phân mảnh. Nhưng copying cần một vùng trống làm đích, nên lúc nào cũng có một Survivor để rỗng. Với Serial và Parallel GC, tỉ lệ mặc định Eden:S0:S1 là 8:1:1 (`SurvivorRatio=8`), nghĩa là chỉ "phí" 10% young gen. Phương án thay thế là mark-compact (dồn object sống về một đầu): không phí chỗ nhưng phải dời object, chậm hơn, nên được dùng cho Old.
- **Vì sao tuổi tối đa là 15?** Vì tuổi được lưu trong **4 bit** của mark word, mà 4 bit chỉ biểu diễn được các số từ 0 đến 15. Muốn tăng thì phải nới header, tức tốn thêm bộ nhớ cho mọi object trong heap. Vì vậy `-XX:MaxTenuringThreshold` không thể lớn hơn 15.
- **Vì sao ngưỡng tuổi phải động?** Nếu cứ giữ ngưỡng 15 trong khi Survivor đã đầy, object sẽ bị **đẩy thẳng sang Old vì tràn**, không chọn lọc gì cả. Chủ động hạ ngưỡng để promote những object già nhất vẫn tốt hơn. Cái giá là object "trung niên" vẫn bị promote sớm, như trace ở trên.
- **Vì sao dùng TLAB?** JVM chấp nhận lãng phí một chút (đuôi TLAB bị bỏ, khoảng 1% trong log trên) để đổi lấy cấp phát không cần đồng bộ. Hệ quả thực tế là **object pooling** (giữ sẵn object để tái sử dụng) thường phản tác dụng với object nhỏ. Object trong pool sống lâu nên bị promote sang Old, việc mượn và trả cần đồng bộ giữa các thread, và rất dễ quên reset trạng thái trước khi trả lại. Chỉ nên pool những thứ thật sự đắt: connection DB, thread, buffer lớn.

### 1.4. Khi chạy thật (production): lỗi hay gặp, triệu chứng, cách phát hiện, cách sửa

**Sự cố 1: Old gen đầy nhanh dù không có leak (premature promotion).** Triệu chứng là heap sau mỗi chu kỳ dọn Old vẫn quay về mức thấp, tức không có leak, nhưng các chu kỳ concurrent mark và mixed GC (mục 3) chạy dày đặc và p99 latency nhích lên. Để chẩn đoán, bật `-Xlog:gc+age=trace` và xem ngưỡng tuổi có liên tục bị hạ xuống 1–2 không. Đồng thời theo dõi **promotion rate**, tức tốc độ object được chuyển sang Old; Micrometer có sẵn metric `jvm.gc.memory.promoted`. Nguyên nhân hay gặp là những object sống "vừa vừa": cache ngắn hạn, batch gom dữ liệu 10 giây rồi mới flush, session chờ timeout. Cách sửa tốt nhất là rút ngắn thời gian sống của dữ liệu (flush sớm hơn, xử lý theo stream), hoặc tăng heap để G1 có chỗ nới young gen; với Serial/Parallel thì có thể tăng Survivor. Cũng không phải lúc nào cũng cần sửa: nếu pause vẫn nằm trong mục tiêu thì cứ để yên.

**Sự cố 2: `StackOverflowError` khi log một entity.** Triệu chứng là stack trace lặp đi lặp lại `Customer.toString` → `Order.toString` → `Customer.toString`... Nguyên nhân: hai entity JPA có quan hệ hai chiều và cùng dùng Lombok `@Data`. Annotation này sinh ra `toString`, `equals`, `hashCode` đi qua mọi field, nên `Customer.toString` gọi `Order.toString`, và `Order.toString` lại gọi ngược `Customer.toString`, vô hạn, tới khi stack của thread tràn. Stack mặc định khoảng 1MB mỗi thread trên Linux x64, chỉnh bằng `-Xss`. Cách sửa: loại field quan hệ khỏi `toString`/`equals` bằng `@ToString.Exclude`, hoặc không dùng `@Data` cho entity. Đừng tăng `-Xss` để "chữa", vì vòng gọi vô hạn thì stack bao nhiêu cũng tràn.

**Sự cố 3: allocation rate quá cao làm young GC chạy liên tục.** Triệu chứng là hàng chục young GC mỗi giây và CPU của các thread GC cao. Để chẩn đoán, tính allocation rate từ GC log như cách làm ở bước 5, hoặc dùng JFR (event cấp phát theo TLAB cho biết đoạn code nào cấp phát nhiều nhất), hoặc async-profiler ở chế độ `-e alloc`. Nguyên nhân hay gặp: nối chuỗi cho log DEBUG trong khi log level là INFO (chuỗi vẫn bị dựng ra dù không in), serialize JSON cả object lớn chỉ để ghi log, dùng `stream()` trên hot path làm sinh nhiều object trung gian. Cách sửa: dùng placeholder của logger (`log.debug("id={}", id)`) để chuỗi chỉ được dựng khi thật sự in, và bỏ việc dựng dữ liệu không dùng tới. Giảm allocation thường hiệu quả hơn mọi cờ GC.

### 1.5. Chuỗi follow-up interviewer hay hỏi tiếp

**Hỏi: Vùng nào dùng chung giữa các thread, vùng nào riêng?**
Đáp: Heap và Metaspace là dùng chung, code cache cũng vậy. Mỗi thread có riêng JVM stack chứa các frame, PC register ghi vị trí lệnh bytecode đang chạy, và native method stack cho code native (HotSpot gộp cái này chung với JVM stack). Mỗi vùng cạn thì báo một lỗi khác nhau: heap đầy thì `OutOfMemoryError: Java heap space`, stack tràn thì `StackOverflowError`, Metaspace đầy thì `OutOfMemoryError: Metaspace`.

**Hỏi: PermGen khác Metaspace thế nào, vì sao bỏ PermGen?**
Đáp: PermGen, dùng tới Java 7, là một phần của heap và có kích thước cố định khá nhỏ. Ứng dụng nạp nhiều class, hoặc redeploy nhiều lần trên Tomcat, hay gặp `OutOfMemoryError: PermGen space`, và chọn kích thước cho nó rất khó. Java 8 chuyển metadata class sang Metaspace nằm trong native memory, tự giãn theo nhu cầu. Cái giá là mặc định không có giới hạn, nên một classloader leak sẽ âm thầm ăn RAM của container thay vì báo lỗi sớm. Vì vậy trên production nên đặt `-XX:MaxMetaspaceSize`. Còn String pool và static field thì đã chuyển vào heap từ Java 7 và 8.

**Hỏi: `new Object()` chiếm bao nhiêu byte? `Integer` thì sao?**
Đáp: Cả hai đều 16 byte trên HotSpot 64-bit, với compressed oops và compressed class pointers bật (mặc định khi heap dưới khoảng 32GB). `Object` gồm 12 byte header cộng 4 byte padding cho tròn bội số 8. `Integer` gồm 12 byte header cộng 4 byte cho field `int`. Tức một `Integer` tốn gấp 4 lần một `int`, chưa kể 4 byte reference trỏ tới nó trong mảng của `ArrayList`. ⚠️ Java 24 có cờ thử nghiệm `-XX:+UseCompactObjectHeaders` (Project Lilliput) nén header còn 8 byte, nên con số này có thể thay đổi ở các bản mới.

**Hỏi: Object có bao giờ được cấp phát thẳng vào Old không?**
Đáp: Có. Với G1, object có kích thước từ **nửa region trở lên** được gọi là **humongous** và được cấp phát thẳng vào các region riêng thuộc Old (mục 3). Với Serial/Parallel, object lớn hơn một ngưỡng kích thước do bạn tự cấu hình (mặc định không bật), hoặc không vừa young gen, cũng vào thẳng Old. Ngoài ra object còn bị đẩy sang Old khi Survivor không đủ chỗ trong lúc GC.

**Hỏi: Vì sao không nên dùng object pool cho DTO để "giảm GC"?**
Đáp: Vì object chết trẻ gần như miễn phí với copying GC: chỉ object sống mới tốn công copy, còn cấp phát trong TLAB chỉ là tăng một con trỏ. Pool làm điều ngược lại. Nó biến object chết trẻ thành object sống lâu, khiến chúng bị promote sang Old và làm chu kỳ dọn Old đắt hơn. Nó thêm chi phí đồng bộ khi mượn và trả. Và nếu quên reset trạng thái, dữ liệu của request này có thể lộ sang request khác. Pool chỉ đáng dùng cho tài nguyên thật sự đắt như connection, thread, hay buffer lớn dùng direct memory.

**Hỏi: Escape analysis có nghĩa là object được cấp phát trên stack không?**
Đáp: Không, HotSpot không cấp phát object trên stack. C2 dùng **scalar replacement**: tách object thành các biến local độc lập, và object biến mất hoàn toàn. Nếu object có thoát khỏi method nhưng không thoát khỏi thread, C2 vẫn có thể bỏ lock `synchronized` trên nó, tối ưu này gọi là **lock elision**. Escape analysis chỉ áp dụng cho code đã được C2 biên dịch, nên trong lúc warm-up object vẫn được cấp phát bình thường. Và nếu object được truyền vào một method mà JIT không inline được, nó bị coi là đã thoát.

**Hỏi: Tenuring threshold đọc ở đâu và khi nào nó bị hạ?**
Đáp: Bật `-Xlog:gc+age=trace` (trên Java 8 là `-XX:+PrintTenuringDistribution`). Dòng `Desired survivor size X bytes, new threshold N` cho biết ngưỡng hiện tại, còn bảng `age 1, age 2...` cho biết có bao nhiêu byte ở mỗi tuổi. Ngưỡng bị hạ khi tổng cộng dồn theo tuổi vượt quá khoảng một nửa dung lượng Survivor (tỉ lệ mặc định 50%). Nếu thấy ngưỡng thường xuyên chỉ là 1 hoặc 2, Survivor đang quá chật so với lượng object sống trung bình của ứng dụng.

### 1.6. Trả lời mẫu

**Bản 30 giây.** "Heap và Metaspace là vùng dùng chung giữa các thread. Heap chứa mọi object, còn Metaspace chứa metadata của class, nằm trong native memory từ Java 8. Mỗi thread có stack riêng, gồm các frame chứa biến local. Khi `new`, object được cấp phát trong TLAB của thread ở Eden, chỉ là tăng một con trỏ nên rất rẻ. Mỗi lần minor GC, object còn sống được copy sang Survivor và tăng một tuổi. Khi đạt tenuring threshold thì nó được promote sang Old; ngưỡng tối đa là 15 vì tuổi lưu trong 4 bit, và JVM hạ ngưỡng xuống khi Survivor chật."

**Bản 2 phút.** "JVM có vùng dùng chung là heap, Metaspace, code cache, và vùng riêng của từng thread là stack và PC register. Một điểm hay bị nói sai: biến local, kể cả biến primitive hay reference, nằm trong frame; còn object và mọi field của nó, kể cả field primitive, nằm trên heap. Mỗi object trên HotSpot có header 12 byte, gồm mark word lưu hash, trạng thái lock và tuổi GC 4 bit, cộng con trỏ tới class; vì thế một `Integer` tốn 16 byte.

Khi `new`, thread cấp phát trong TLAB riêng của nó ở Eden bằng cách đẩy con trỏ, không cần lock. Với code đã qua C2, escape analysis còn có thể xóa hẳn việc cấp phát. Khi Eden đầy, minor GC copy object sống sang Survivor. Chi phí chỉ tỉ lệ với lượng object sống, nên dọn 150MB rác có thể chỉ mất 2–3ms. Mỗi lần sống sót tuổi tăng một, tới ngưỡng thì promote sang Old.

Ngưỡng này động: JVM hạ nó khi Survivor sắp đầy. Vì vậy những object sống trung bình, ví dụ một cửa sổ trượt giữ dữ liệu vài trăm mili giây, hay bị promote sớm rồi chết ở Old, làm chu kỳ dọn Old dày hơn. Tôi kiểm tra bằng `-Xlog:gc+age=trace` và promotion rate, và thường xử lý bằng cách rút ngắn thời gian sống của dữ liệu hơn là vặn cờ GC."

▶ Chạy thử: `java -Xmx256m "-Xlog:gc*,gc+age=trace" -cp 02-jvm/examples/target/classes com.tutorial.jvm.gc.GcLogDemo` — tìm các dòng `new threshold` và bảng `age`; chạy `com.tutorial.jvm.jit.EscapeAnalysisDemo` rồi thêm `-XX:-DoEscapeAnalysis` để thấy 0 byte thành 64 byte mỗi lần; chạy `java -Xss256k -cp 02-jvm/examples/target/classes com.tutorial.jvm.memory.StackOverflowDemo` để thấy `toString` vòng tròn.

📖 Bản full: [Phần 2](../02-jvm/01-jvm-memory-gc.md#phần-2-runtime-data-areas), [Phần 3](../02-jvm/01-jvm-memory-gc.md#phần-3-object-layout-trong-heap), [Phần 4](../02-jvm/01-jvm-memory-gc.md#phần-4-cấp-phát-object-tlab-escape-analysis) và [Phần 6](../02-jvm/01-jvm-memory-gc.md#phần-6-generational-gc-và-vòng-đời-object)

---

## 2. GC tìm rác thế nào: GC roots, reachability, stop-the-world

**Interviewer muốn kiểm tra gì.** Các câu hay gặp là "GC biết object nào là rác bằng cách nào?", "Java có dùng reference counting không?", "stop-the-world là gì?". Trả lời "object không còn ai trỏ tới" là mức dùng được. Mức hiểu cơ chế là kể đúng các GC root, giải thích vì sao hai object trỏ vòng lẫn nhau vẫn bị thu hồi, và vì sao GC chạy song song với ứng dụng thì cần barrier. Mức production là biết một pause dài có thể không phải do GC làm việc lâu, mà do JVM phải chờ mọi thread dừng lại (**time-to-safepoint**), và biết đọc `-Xlog:safepoint` để phân biệt hai chuyện đó.

### 2.1. Bài toán cụ thể

Service quản lý đơn hàng có quan hệ hai chiều: `Order` giữ `Customer`, còn `Customer` giữ `List<Order>`. Một đồng nghiệp lo rằng "hai object trỏ lẫn nhau thì GC không bao giờ dọn được, phải set `null` thủ công trước khi bỏ". Cùng lúc đó, service có một `static Map<Long, Order> PENDING` để tra cứu các đơn đang chờ khớp, và đơn đã khớp xong thì code "quên" xóa khỏi map. Câu hỏi đặt ra: đơn nào là rác, đơn nào không, và vì sao? Trả lời đúng câu này cũng chính là định nghĩa memory leak trong Java (mục 5).

### 2.2. Bên trong hoạt động thế nào — đi từng bước

Để trả lời bài toán, trước hết cần biết GC định nghĩa "rác" thế nào. Sau đó ta xem hai vấn đề khó hơn: làm sao GC đánh dấu đúng khi ứng dụng vẫn đang sửa các reference, và vì sao có những lúc GC buộc phải dừng mọi thread.

**Cần nhớ:** GC roots, reachability, 4 loại reference (strong / soft / weak / phantom), tri-color marking, barrier (G1 dùng SATB), stop-the-world, safepoint.

**GC không đếm reference, mà đi tìm những gì còn tới được.** Cách làm này gọi là **reachability analysis** (phân tích khả năng tiếp cận). GC bắt đầu từ một tập điểm xuất phát gọi là **GC roots**, là những chỗ chắc chắn còn đang được dùng. Từ đó nó đi theo mọi reference như duyệt một đồ thị, và đánh dấu "sống" cho mọi object gặp được trên đường. Object nào không được đánh dấu là rác, **kể cả khi chúng trỏ lẫn nhau**. GC roots gồm:

1. **Biến local và tham số** trong mọi frame của mọi thread đang chạy, kể cả các giá trị đang nằm trên operand stack.
2. **Static field** của các class đã nạp, ví dụ map `PENDING` trong bài toán.
3. Các **thread đang sống**: bản thân object `Thread`, kéo theo `ThreadLocalMap` của nó (nơi chứa giá trị của mọi `ThreadLocal`).
4. **JNI reference**, tức reference mà code native (C/C++ gọi qua JNI) đang giữ.
5. Object đang được dùng làm khóa của một khối `synchronized`.
6. Các object nội bộ của JVM: class do bootstrap/system loader nạp, các exception dựng sẵn, v.v.

Áp vào bài toán, giả sử tại thời điểm GC chạy, đồ thị object trông như sau:

```
GC roots
 ├─ stack của http-exec-1: biến `o` ─────► Order#7 ──► Customer#2 ──► List ──► Order#7 (vòng, vẫn sống vì có đường từ root)
 ├─ static PENDING (HashMap) ──► Node ──► Order#3 (đã khớp xong nhưng quên remove) ──► Customer#1
 └─ (không có đường nào)              Order#5 ◄──► Customer#9   (trỏ lẫn nhau, không ai từ root tới)
```

Sơ đồ có ba nhánh. Nhánh trên là một request đang xử lý `Order#7`, và `Order#7` nằm trong một vòng tham chiếu. Nhánh giữa là map static đang giữ một đơn đã khớp. Nhánh dưới là một cặp object trỏ lẫn nhau nhưng không gắn với root nào. GC duyệt như sau:

| Bước | Object được xét | Kết quả | Giải thích |
|---|---|---|---|
| 1 | Root: biến local `o` trên stack thread `http-exec-1` | Order#7 sống | Request đang xử lý nó |
| 2 | Order#7 → Customer#2 → List → Order#7 | Customer#2 và List sống; quay lại Order#7 thì thấy đã đánh dấu nên dừng | Vòng tham chiếu không làm GC duyệt lặp vô hạn, vì object đã đánh dấu thì bỏ qua |
| 3 | Root: static field `PENDING` | Order#3, Customer#1 sống | Đơn đã khớp nhưng vẫn nằm trong map, nên GC **không được phép** dọn. Đây là leak |
| 4 | Order#5, Customer#9 | Không được đánh dấu, là **rác** | Hai object trỏ lẫn nhau nhưng không có đường nào từ root tới. Không cần set `null` thủ công |

Vậy nỗi lo của đồng nghiệp là thừa: vòng tham chiếu vẫn được thu hồi bình thường. Cái map static mới là vấn đề thật.

**Không phải reference nào cũng giữ object sống: Java có 4 loại reference, khác nhau ở độ "mạnh".** Khi GC đi theo reference từ root, nó còn xem reference đó thuộc loại nào. Chỉ reference loại mạnh mới chắc chắn giữ object lại. Bốn loại, từ mạnh tới yếu:

1. **Strong** là reference bình thường bạn viết hằng ngày. Còn tới được object qua một strong reference thì GC không bao giờ thu hồi nó.
2. **Soft** (`SoftReference`) giữ object cho tới khi JVM **thiếu bộ nhớ**. JVM bảo đảm dọn hết soft reference trước khi chịu ném `OutOfMemoryError`.
3. **Weak** (`WeakReference`) **không** giữ object sống. Nếu object chỉ còn weak reference trỏ tới, nó bị thu hồi ở lần GC kế tiếp. `WeakHashMap` và key của bảng ThreadLocal bên trong mỗi thread dùng loại này.
4. **Phantom** (`PhantomReference`) yếu nhất: `get()` luôn trả `null`, nên không bao giờ lấy lại được object. Nó chỉ dùng để **được báo** khi object đã bị thu hồi, để dọn tài nguyên native đi kèm. `Cleaner`, thứ thay thế `finalize()`, được xây trên loại này.

```java
Order strong = new Order();                                   // 1. strong: giữ chắc
SoftReference<byte[]> soft = new SoftReference<>(new byte[1 << 20]);  // 2. soft: mất khi JVM thiếu bộ nhớ
WeakReference<Order> weak = new WeakReference<>(strong);      // 3. weak: không tự giữ object

strong = null;          // bỏ strong reference duy nhất tới Order
System.gc();            // chỉ là gợi ý; HotSpot thường chạy GC thật
System.out.println(weak.get());   // rất có thể in "null": Order chỉ còn weak reference nên đã bị thu hồi
```

Đi qua đoạn code: sau dòng `strong = null`, object `Order` chỉ còn được `weak` trỏ tới. Lần GC kế tiếp coi nó là không reachable theo nghĩa mạnh, nên thu hồi, và `weak.get()` trả `null`. Mảng 1MB trong `soft` thì vẫn còn, vì heap đang dư; nó chỉ bị dọn khi JVM sắp hết chỗ. Loại phantom luôn đi kèm một **`ReferenceQueue`**: khi object bị thu hồi, GC đẩy chính đối tượng reference vào queue, và code của bạn đọc queue để biết "object nào vừa chết". Weak và soft cũng có thể đăng ký queue như vậy.

Hệ quả cho bài toán: nếu `PENDING` là một map giữ value bằng strong reference (như `HashMap`), đơn đã khớp không bao giờ được dọn. Đừng vội đổi sang `WeakHashMap` để "chữa": nó chỉ yếu ở **key**, và đơn chờ khớp sẽ biến mất bất cứ lúc nào nếu không ai khác giữ. Lời giải đúng là `remove` khi đơn khớp xong. Câu hỏi nhanh Q1, Q2, Q3 ở cuối bài đi sâu thêm về soft reference làm cache, `Cleaner` và ThreadLocal.

> 📎 **Để tra mã nguồn (không cần thuộc):** cả bốn loại nằm trong package `java.lang.ref`; lớp cha chung là `java.lang.ref.Reference`.

**Khó khăn khi đánh dấu trong lúc ứng dụng vẫn chạy.** Cách duyệt ở trên đơn giản nếu ứng dụng đứng yên. Nhưng các GC hiện đại (G1, ZGC, Shenandoah) muốn đánh dấu **concurrent**, tức chạy song song với ứng dụng để giảm thời gian dừng. Khi đó ứng dụng có thể sửa reference ngay trong lúc GC đang duyệt, và GC có thể bỏ sót object.

Để lý luận về chuyện này, người ta dùng mô hình **tri-color marking** (đánh dấu ba màu). Mỗi object mang một trong ba màu:

- **Trắng**: GC chưa thăm tới. Kết thúc đánh dấu mà vẫn trắng thì là rác.
- **Xám**: GC đã thăm object này, nhưng chưa duyệt hết các object mà nó trỏ tới.
- **Đen**: GC đã thăm và đã duyệt hết các object nó trỏ tới. GC sẽ không quay lại object đen nữa.

Bảng dưới là kịch bản nguy hiểm: thread ứng dụng chuyển một reference từ object xám sang object đen đúng lúc GC đang duyệt.

| Thời điểm | GC thread | Thread ứng dụng | Trạng thái |
|---|---|---|---|
| t1 | Duyệt xong `A`, tô đen. `B` đang xám, `B.next = C` (C trắng) | | A đen, B xám, C trắng |
| t2 | | `A.ref = C` (gán reference từ object đen tới object trắng) | C giờ được A trỏ tới |
| t3 | | `B.next = null` (xóa đường duy nhất còn lại tới C từ object xám) | C chỉ còn được A (đen) trỏ tới |
| t4 | Duyệt B: không thấy C. Không quay lại A vì A đã đen | | Kết thúc marking, C vẫn trắng |
| t5 | Thu hồi C | Vẫn dùng `A.ref` | **C bị thu hồi khi đang được dùng**: lỗi nghiêm trọng nhất mà một GC có thể mắc |

Lỗi xảy ra vì hai điều cùng đúng: một object đen được gán reference tới object trắng (t2), và đường cuối cùng từ object xám tới object trắng đó bị xóa (t3). Chặn được một trong hai điều là đủ.

Lời giải là **barrier**: một đoạn code nhỏ mà JIT chèn vào ngay trước hoặc sau mỗi lệnh đọc/ghi reference, để báo cho GC biết ứng dụng vừa làm gì. G1 dùng loại barrier gọi là **SATB** (Snapshot-At-The-Beginning, "chụp ảnh lúc bắt đầu"). Ở bước t3, ngay trước khi `B.next` bị ghi đè, barrier ghi lại giá trị cũ (chính là C) vào một hàng đợi, và GC sẽ đánh dấu mọi thứ trong hàng đợi đó. Nhờ vậy C không bị bỏ sót. Tên gọi "chụp ảnh" đến từ hệ quả của cách làm này: GC coi như đánh dấu trên ảnh chụp của heap tại lúc bắt đầu marking. Mọi object còn sống lúc đó đều được giữ lại; object nào chết sau thời điểm đó thì phải chờ chu kỳ sau mới được dọn. ZGC dùng một loại barrier khác là **load barrier**, kiểm tra mỗi khi đọc reference (mục 4).

**Stop-the-world và safepoint: vì sao GC không dừng thread ngay lập tức được?** Dù đánh dấu concurrent, một số pha vẫn bắt buộc phải dừng toàn bộ thread ứng dụng. Việc dừng đó gọi là **stop-the-world (STW)**, và đây là nguồn gốc của cái gọi là "GC pause". Nhưng JVM không thể dừng một thread ở bất kỳ lệnh máy nào. Để GC làm việc, nó cần biết chính xác ô nhớ nào trên stack và thanh ghi nào đang chứa reference, và JIT chỉ ghi lại thông tin đó tại một số điểm nhất định trong mã máy. Những điểm đó gọi là **safepoint**. JIT chèn một lệnh kiểm tra nhỏ gọi là **safepoint poll** ở những chỗ như cuối vòng lặp và trước khi return. Quy trình dừng diễn ra như sau:

1. JVM bật cờ "yêu cầu safepoint".
2. Mỗi thread chạy tiếp tới lệnh poll gần nhất, thấy cờ đã bật thì tự dừng. Thread đang chạy code native, hoặc đang chờ I/O hay chờ lock, được coi là đã ở safepoint sẵn, vì chúng không đụng vào heap.
3. Chỉ khi **thread cuối cùng** đã dừng, GC mới bắt đầu làm việc.
4. Xong việc, JVM cho tất cả chạy tiếp.

Khoảng thời gian từ bước 1 tới bước 3 gọi là **time-to-safepoint (TTSP)**. Pause mà ứng dụng cảm nhận được bằng TTSP cộng thời gian GC thật sự làm việc. TTSP thường rất nhỏ, nhưng có trường hợp lớn bất thường. Ví dụ một vòng lặp đếm bằng biến `int` chạy rất lâu: JIT biết chắc vòng lặp này sẽ kết thúc nên có thể bỏ lệnh poll bên trong để chạy nhanh hơn, và cả JVM phải chờ nó chạy xong. Từ Java 10, JIT chia vòng lặp dài thành các đoạn ngắn và đặt poll giữa các đoạn, giảm được vấn đề này. Nhưng nó không loại trừ hoàn toàn, ví dụ một lệnh copy mảng khổng lồ vẫn chạy liền một mạch không có poll.

> 📎 **Để tra mã nguồn (không cần thuộc):** kỹ thuật chia vòng lặp này tên là *loop strip mining*, điều khiển bởi cờ `-XX:+UseCountedLoopSafepoints` (bật mặc định với G1/ZGC).

> 💡 **Hình dung đời thường**: safepoint giống kiểm kê kho. Quản lý hô "mọi người dừng tay", nhưng mỗi người phải đặt thùng hàng đang khiêng xuống mới dừng được. Một người khiêng liền 1.000 thùng không chịu đặt xuống thì cả kho đứng chờ, dù việc kiểm kê chỉ mất 5 phút.

### 2.3. Vì sao thiết kế như vậy — trade-off

- **Vì sao dùng tracing thay vì reference counting?** Reference counting (mỗi object giữ một bộ đếm số reference trỏ tới nó) có hai nhược điểm lớn. Thứ nhất, nó không xử lý được vòng tham chiếu: bộ đếm của Order#5 và Customer#9 mãi là 1 dù không ai dùng chúng. Thứ hai, mỗi phép gán reference phải cập nhật bộ đếm bằng lệnh atomic để an toàn giữa các thread, và việc này rất đắt. Cái giá của tracing là phải duyệt đồ thị, nên hoặc phải dừng ứng dụng, hoặc phải dùng barrier. (Để so sánh, CPython dùng reference counting và phải có thêm một bộ dò vòng tham chiếu riêng.)
- **Đánh dấu xong thì thu hồi bằng cách nào?** Có ba cách, mỗi cách một kiểu đánh đổi:
  - **Mark-sweep** giải phóng object chết ngay tại chỗ. Nhanh, nhưng để lại heap bị phân mảnh: tổng chỗ trống có thể đủ, nhưng không mảnh trống nào đủ lớn cho một object to.
  - **Mark-compact** dồn object sống về một đầu heap. Không phân mảnh, nhưng phải dời object và sửa mọi reference trỏ tới chúng.
  - **Copying/evacuation** chép object sống sang một vùng trống khác. Chi phí chỉ tỉ lệ với object sống, nhưng cần sẵn một vùng trống làm đích.

  Young gen dùng copying. Old gen của Serial/Parallel và Full GC của G1 dùng mark-compact. Mixed GC của G1 và ZGC dùng evacuation theo từng region.
- **Dừng hẳn ứng dụng hay chạy song song?** Dừng hẳn (như Parallel GC) cho throughput cao nhất, vì không cần barrier phức tạp và không tranh CPU với ứng dụng. Chạy song song (G1 khi đánh dấu, ZGC gần như mọi pha) cho pause ngắn, nhưng tốn barrier ở mọi lệnh gán hoặc đọc reference, và tốn CPU cho các thread GC chạy nền. Đây là lý do không có GC nào "tốt nhất", chỉ có GC hợp với mục tiêu của bạn.

### 2.4. Khi chạy thật (production): lỗi hay gặp, triệu chứng, cách phát hiện, cách sửa

**Sự cố 1: app đứng 800ms nhưng GC log chỉ ghi pause 20ms.** Triệu chứng là latency spike trùng thời điểm GC, nhưng con số trong dòng `Pause Young` lại nhỏ. Phần thời gian còn thiếu thường nằm ở time-to-safepoint. Để kiểm tra, bật `-Xlog:safepoint`: log này in riêng thời gian **reaching safepoint** (chờ mọi thread dừng, tức TTSP) và thời gian **at safepoint** (thời gian làm việc thật khi mọi thread đã dừng). Nếu TTSP lớn, có thread không chịu dừng: một vòng lặp đếm dài trên mảng lớn, một lệnh copy mảng khổng lồ, hoặc code native/JNI. Cách sửa: chia nhỏ vòng lặp xử lý dữ liệu lớn, và đảm bảo không ai tắt cơ chế đặt poll trong vòng lặp dài của JIT (cờ ở dòng 📎 mục 2.2).

**Sự cố 2: `Pause Full (System.gc())` xuất hiện định kỳ.** Triệu chứng là GC log có Full GC theo chu kỳ đều đặn dù heap còn trống nhiều. Phần trong ngoặc của dòng `Pause Full` cho biết nguyên nhân, ở đây là có code hoặc thư viện gọi `System.gc()`. Cách sửa: tìm và bỏ lời gọi đó. Nếu không sửa được thư viện, với G1 hãy dùng `-XX:+ExplicitGCInvokesConcurrent` để biến lời gọi thành một chu kỳ concurrent thay vì Full GC. Cẩn thận với `-XX:+DisableExplicitGC` (bỏ qua hoàn toàn `System.gc()`): việc dọn direct buffer đôi khi dựa vào `System.gc()`, nên tắt hẳn có thể dẫn tới `OutOfMemoryError: Direct buffer memory`.

**Sự cố 3: "đã set null mà heap không giảm".** Đây là hiểu lầm hay gặp. Object chỉ được thu hồi ở lần GC **kế tiếp**, và chỉ khi **không còn đường nào** từ root tới nó. Set `null` cho một biến local hầu như vô nghĩa, vì JIT đã tự biết biến đó không còn được dùng. Nếu heap sau GC không giảm, hãy tìm xem ai khác còn giữ object (map static, listener, ThreadLocal) bằng heap dump và chức năng "Path to GC Roots" (mục 5).

### 2.5. Chuỗi follow-up interviewer hay hỏi tiếp

**Hỏi: Hai object trỏ vòng lẫn nhau có bị leak không?**
Đáp: Không, miễn là không có đường nào từ GC root tới chúng. Tracing GC chỉ quan tâm object có tới được từ root hay không, nên cả vòng bị thu hồi cùng lúc. Vòng tham chiếu chỉ là vấn đề với reference counting.

**Hỏi: Một biến local vẫn còn trong scope thì object nó trỏ tới chắc chắn còn sống?**
Đáp: Không chắc. JIT tính **liveness** của biến, tức biết biến còn được dùng tới đâu. Sau lần dùng cuối cùng, ô chứa biến đó không còn được coi là root, nên object có thể bị thu hồi trước khi method kết thúc. Điều này thường vô hại. Nhưng nó gây lỗi tinh vi khi object có cơ chế dọn dẹp gắn với GC (Cleaner, finalizer): object bị thu hồi, cơ chế dọn dẹp đóng tài nguyên native của nó, trong khi code vẫn đang dùng tài nguyên đó. Java 9 thêm `Reference.reachabilityFence(obj)` để giữ object sống tới một điểm cụ thể trong code (nói thêm được thì là điểm cộng).

**Hỏi: Ngoài GC, còn gì cần safepoint?**
Đáp: Deoptimization (bỏ mã JIT đã biên dịch, mục 8), lấy thread dump, định nghĩa lại class khi hot swap, và nhiều lệnh `jcmd`. Vì vậy `-Xlog:safepoint` có ích cả khi GC không phải nghi phạm.

**Hỏi: G1 có pha nào STW, pha nào concurrent?**
Đáp: Young GC và mixed GC là STW, nhưng chạy bằng nhiều thread song song. Remark và Cleanup cũng là STW, nhưng ngắn. Concurrent Mark chạy song song với ứng dụng. Full GC là STW. ZGC thì khác hẳn: chỉ còn vài pause cỡ micro giây để xử lý root, còn việc đánh dấu và di chuyển object đều concurrent.

**Hỏi: SATB khác incremental update thế nào?**
Đáp: Cả hai đều ngăn lỗi "mất object" ở kịch bản trên, nhưng chặn ở hai đầu khác nhau. **SATB** (G1, Shenandoah) dùng barrier chạy **trước** lệnh ghi: nó lưu lại giá trị **cũ** sắp bị ghi đè, nên mọi object sống lúc bắt đầu marking đều được đánh dấu. Đổi lại, SATB hay "giữ thừa" rác mới phát sinh trong lúc marking tới chu kỳ sau. **Incremental update** (CMS cũ) dùng barrier chạy **sau** lệnh ghi: nó ghi nhận khi một object đen được gán reference tới object trắng, để quét lại object đen đó. Cách này chính xác hơn, nhưng pha remark cuối cùng phải quét lại nhiều hơn.

**Hỏi: Static field có phải GC root không? Vậy class có bao giờ bị thu hồi?**
Đáp: Static field là root chừng nào class còn được nạp. Class chỉ bị gỡ khi **classloader đã nạp nó** không còn reachable; khi đó toàn bộ class của loader và static field của chúng được thu hồi cùng lúc. Class do Bootstrap, Platform hay Application loader nạp thì thực tế không bao giờ bị gỡ, nên một `static Map` trong code ứng dụng thông thường sống suốt đời process.

### 2.6. Trả lời mẫu

**Bản 30 giây.** "Java xác định rác bằng reachability. GC bắt đầu từ các GC root như biến local trên stack của các thread, static field, thread đang sống, JNI reference, rồi duyệt đồ thị object. Object nào không tới được là rác, kể cả khi chúng trỏ vòng lẫn nhau; đó cũng là lý do Java không dùng reference counting. Một số pha của GC là stop-the-world, và chúng chỉ bắt đầu khi mọi thread đã dừng ở safepoint."

**Bản 2 phút.** "GC xác định rác bằng tracing chứ không đếm reference, vì đếm reference không xử lý được vòng tham chiếu, và việc cập nhật bộ đếm atomic ở mỗi phép gán rất đắt. Roots gồm biến local và tham số trong frame của mọi thread, static field của class đã nạp, thread đang sống, JNI reference, và monitor đang bị giữ. Hệ quả quan trọng là memory leak trong Java chính là object không dùng nữa nhưng vẫn reachable, ví dụ một đơn đã khớp nhưng còn nằm trong static map.

Để đánh dấu song song với ứng dụng, GC lý luận bằng mô hình ba màu và dùng barrier. G1 dùng SATB: trước khi một reference bị ghi đè, barrier lưu lại giá trị cũ, nhờ vậy GC không thu hồi nhầm object vẫn đang được dùng.

Các pha STW chỉ bắt đầu khi mọi thread đã vào safepoint, nên pause mà ứng dụng thấy gồm cả thời gian chờ các thread dừng. Một vòng lặp dài không có safepoint poll có thể bắt cả JVM chờ. Tôi tách hai phần thời gian này bằng `-Xlog:safepoint`."

▶ Chạy thử: `java -cp 02-jvm/examples/target/classes com.tutorial.jvm.gc.ReferenceTypesDemo` — thấy object chỉ còn weak reference bị dọn sau GC; thêm `-XX:+DisableExplicitGC` để thấy `System.gc()` bị bỏ qua và weak reference còn nguyên.

📖 Bản full: [Phần 5 của bản full](../02-jvm/01-jvm-memory-gc.md#phần-5-nguyên-lý-garbage-collection)

---

## 3. G1 bên trong và cách đọc GC log

**Interviewer muốn kiểm tra gì.** Các câu hay gặp là "G1 hoạt động thế nào?", "mixed GC là gì?", hoặc đưa bạn một dòng GC log và bảo "đọc giúp tôi". Mức dùng được là biết G1 là GC mặc định từ Java 9 và có cờ `MaxGCPauseMillis`. Mức hiểu cơ chế là giải thích được region, remembered set, vì sao G1 không cần quét cả heap, và một chu kỳ young → concurrent mark → mixed diễn ra thế nào. Mức production là nhìn log là nhận ra humongous allocation, nhận ra evacuation failure dẫn tới Full GC, và biết vì sao không được đặt `-Xmn` khi dùng G1.

### 3.1. Bài toán cụ thể

Service sổ lệnh (order book) giữ các lệnh đang chờ khớp trong một `HashMap`. Lệnh mới vào liên tục; lệnh cũ được khớp hoặc hủy thì bị xóa khỏi map. Thỉnh thoảng hệ thống dựng một báo cáo dạng `byte[]` dài 600KB. Chương trình dưới đây mô phỏng tải này, và toàn bộ log trong mục này lấy từ việc chạy nó:

```java
import java.util.*;
public class G1Cycle {
    record Order(long id, byte[] payload) {}
    public static void main(String[] a) {
        Map<Long, Order> book = new HashMap<>();          // sổ lệnh sống lâu
        long id = 0, sink = 0;
        long end = System.currentTimeMillis() + 4000;
        while (System.currentTimeMillis() < end) {
            for (int i = 0; i < 1000; i++) {
                Order o = new Order(id, new byte[200]);
                if (id % 4 == 0) book.put(id, o);           // 25% lệnh nằm lại sổ
                book.remove(id - 400_000);                    // lệnh cũ được khớp/hủy -> thành rác ở old gen
                id++;
            }
            if (id % 200_000 == 0) sink += new byte[600 * 1024].length; // báo cáo lớn: humongous (>= 1/2 region 1MB)
        }
        System.out.println(book.size() + " " + sink);
    }
}
```

Điểm khó của tải này nằm ở dòng `book.remove(id - 400_000)`. Một lệnh nằm trong sổ đủ lâu để được promote lên Old, rồi mới **chết ở Old** khi bị khớp. Young GC chỉ dọn young gen nên không thu hồi được nó. Nếu không có cách dọn Old từng phần một, Old sẽ đầy dần và cuối cùng JVM phải chạy Full GC, dừng cả ứng dụng. G1 giải bài toán này bằng concurrent marking và mixed GC, sẽ thấy rõ trong log dưới đây. Lệnh chạy: `java -Xmx256m -Xlog:gc:file=g1cycle.log:uptime G1Cycle.java`.

### 3.2. Bên trong hoạt động thế nào — đi từng bước

Ta đi qua năm bước: G1 tổ chức heap ra sao, nó làm cách nào để dọn một phần heap mà không quét toàn bộ, một chu kỳ đầy đủ trông thế nào trong log, cách đọc chi tiết một lần GC, và chuyện gì xảy ra khi G1 không theo kịp.

**Cần nhớ:** region, remembered set, IHOP, mixed GC, humongous object, `MaxGCPauseMillis`.

**Bước 1: heap được chia thành các region.** Thay vì hai khối Young và Old liền mạch, G1 chia heap thành khoảng 2.048 ô bằng nhau gọi là **region**. Kích thước region là một lũy thừa của 2, từ 1MB tới 32MB, và được tính tự động theo heap tối đa (có thể chỉnh bằng `-XX:G1HeapRegionSize`). Bảng dưới cũng ghi ngưỡng **humongous**: object từ nửa region trở lên được coi là "khổng lồ" và được đối xử riêng (bước 3 sẽ gặp).

| Heap tối đa | Region | Ngưỡng humongous (½ region) |
|---|---|---|
| 256MB (ví dụ này, log in `Heap Region Size: 1M`) | 1MB | 512KB |
| 4GB | 2MB | 1MB |
| 8GB | 4MB | 2MB |
| 16GB | 8MB | 4MB |
| 32GB | 16MB | 8MB |
| từ 64GB | 32MB | 16MB |

Mỗi region tại một thời điểm đóng một vai: Eden, Survivor, Old, Humongous hoặc Free (trống). Điều quan trọng là **vai này đổi động**: một region Eden sau khi được dọn sạch trở thành Free, và lần sau có thể được dùng làm Old. Nhờ vậy young gen không có kích thước cố định, và G1 có thể tự chọn dùng bao nhiêu region Eden để đạt mục tiêu thời gian pause.

**Bước 2: remembered set giúp G1 khỏi phải quét cả heap.** Mỗi lần dọn, G1 chọn một nhóm region để dọn, gọi là **collection set**. Để biết object nào trong nhóm đó còn sống, nó cần biết không chỉ các root, mà cả "những object nào **ở ngoài** nhóm này đang trỏ vào trong nó". Nếu phải quét cả heap để tìm, việc chia region sẽ vô nghĩa.

Lời giải là mỗi region có một sổ ghi chép riêng gọi là **remembered set (RSet)**. Sổ này không ghi từng object, mà ghi theo đơn vị **card**. Card là một ô nhớ 512 byte của heap (log của G1 in dòng `CardTable entry size: 512`), và cả heap được chia thành các card như vậy. RSet của region R ghi lại: "những card nào ở region khác đang chứa reference trỏ vào R".

RSet được cập nhật nhờ **post-write barrier**: một đoạn code nhỏ JIT chèn ngay **sau** mỗi lệnh gán reference. Logic của nó như sau (giả mã rút gọn, không phải mã nguồn HotSpot):

```
// sau lệnh gán:  order.customer = c
if (c != null && region(&order.customer) != region(c)) {   // chỉ quan tâm reference chéo region
    card = cardOf(&order.customer)                         // card chứa field vừa được gán
    if (card không phải young và chưa dirty) { đánh dấu dirty; đưa card vào hàng đợi }
}
// các thread nền xử lý hàng đợi: quét card, thêm vào RSet của region đích
```

Đọc từng phần:

- Dòng `if` đầu tiên lọc bỏ phần lớn trường hợp. Gán `null` thì không tạo reference nào. Gán reference tới object nằm cùng region thì không cần ghi, vì khi dọn region đó GC sẽ tự thấy. Chỉ reference **chéo region** mới đáng quan tâm.
- Card chứa field vừa gán được đánh dấu **dirty** ("bẩn", nghĩa là có reference mới cần xử lý) rồi đưa vào hàng đợi. Card thuộc region young thì bỏ qua, vì young luôn được dọn trong mọi lần GC nên không cần ghi nhận reference xuất phát từ nó.
- Thread ứng dụng không tự cập nhật RSet, vì việc đó tốn thời gian. Một nhóm thread nền của G1 lấy card từ hàng đợi, quét xem card đó trỏ tới region nào, rồi ghi vào RSet của region đích.

Kết quả: khi young GC chạy, root của nó gồm các root thông thường (stack, static field...) **cộng thêm** các card ghi trong RSet của những region young. Đó là lý do minor GC không phải quét Old. Cái giá phải trả là bộ nhớ cho RSet (vài phần trăm heap) và vài lệnh máy ở mỗi phép gán reference.

⚠️ Chi tiết barrier đang được đơn giản hóa ở các JDK rất mới; mô tả trên đúng về ý tưởng cho Java 17/21.

> 📎 **Để tra mã nguồn (không cần thuộc):** nhóm thread nền cập nhật RSet tên là *Concurrent Refinement*.

**Bước 3: một chu kỳ G1 hoàn chỉnh, đọc từ log thật.** Giờ ta xem G1 xử lý bài toán "lệnh chết ở Old" thế nào. Dưới đây là một đoạn log của `G1Cycle`. Mỗi dòng có dạng `[thời điểm] GC(số thứ tự) Loại pause (nguyên nhân) heap trước->heap sau(tổng heap) thời gian dừng`:

```
[0.648s] GC(10) Pause Young (Concurrent Start) (G1 Evacuation Pause) 64M->48M(151M) 5.684ms
[0.649s] GC(11) Concurrent Mark Cycle
[0.657s] GC(11) Pause Remark 53M->51M(151M) 1.720ms
[0.660s] GC(11) Pause Cleanup 56M->56M(151M) 0.050ms
[0.661s] GC(11) Concurrent Mark Cycle 12.400ms
[0.710s] GC(12) Pause Young (Prepare Mixed) (G1 Evacuation Pause) 111M->64M(151M) 10.770ms
[0.756s] GC(13) Pause Young (Mixed) (G1 Evacuation Pause) 116M->72M(151M) 9.890ms
[0.812s] GC(15) Pause Young (Concurrent Start) (G1 Humongous Allocation) 105M->92M(151M) 4.893ms
[0.812s] GC(16) Concurrent Mark Cycle
[0.820s] GC(16) Pause Remark 100M->54M(151M) 1.097ms
```

Trước khi đọc bảng, cần biết hai thuật ngữ. **Evacuate** (sơ tán) nghĩa là copy mọi object còn sống ra khỏi một region sang region khác, để region cũ trở thành trống hoàn toàn. Đây là cách G1 thu hồi bộ nhớ. **IHOP** (Initiating Heap Occupancy Percent) là ngưỡng phần trăm heap bị chiếm; khi lượng Old vượt ngưỡng này, G1 bắt đầu một chu kỳ đánh dấu để chuẩn bị dọn Old.

| Bước | Dòng log | Chuyện gì xảy ra |
|---|---|---|
| 1 | GC(0)…GC(9) (không in ở trên) `Pause Young (Normal)` | **Giai đoạn chỉ có young GC**: mỗi lần Eden đầy, G1 evacuate Eden và Survivor sang Survivor mới hoặc sang Old. Các lệnh nằm trong sổ dần dần lên Old |
| 2 | GC(10) `Pause Young (Concurrent Start)` | Old đã vượt **IHOP** (mặc định 45% heap, có cơ chế adaptive tự chỉnh). G1 tận dụng luôn một lần young GC bình thường để đánh dấu các root, và **khởi động** concurrent marking |
| 3 | GC(11) `Concurrent Mark Cycle` | Duyệt đồ thị object **song song với ứng dụng**, dùng SATB như mục 2. Chu kỳ mất 12,4ms thời gian thực nhưng ứng dụng không bị dừng |
| 4 | `Pause Remark 53M->51M` 1,7ms | STW ngắn để xử lý nốt hàng đợi SATB và chốt kết quả đánh dấu. Region nào chết hoàn toàn (không còn object sống nào) được trả lại ngay |
| 5 | `Pause Cleanup` 0,05ms | STW rất ngắn: tính toán và chọn những region Old nào đáng dọn |
| 6 | GC(12) `Pause Young (Prepare Mixed)` | Lần young GC cuối cùng trước giai đoạn dọn Old |
| 7 | GC(13) `Pause Young (Mixed)` | **Mixed GC**: evacuate toàn bộ young **cộng thêm một số region Old có nhiều rác nhất**. Đây là cách G1 dọn các lệnh "chết ở Old" mà không cần Full GC |
| 8 | GC(15) `(G1 Humongous Allocation)` | Đây là lời gọi `new byte[600*1024]`. 600KB lớn hơn 512KB (nửa region) nên là **humongous**, được cấp phát thẳng vào region riêng. G1 kiểm tra IHOP ngay lúc cấp phát humongous và quyết định khởi động một chu kỳ marking mới |
| 9 | GC(16) `Pause Remark 100M->54M` | Lần này Remark trả lại 46MB: các region Old đã chết toàn bộ, kể cả region humongous của báo cáo cũ, được giải phóng ngay khi G1 biết chắc chúng chết |

**G1 chọn region Old nào cho mixed GC?** Sau khi marking xong, G1 biết mỗi region còn bao nhiêu dữ liệu sống. Region có tỉ lệ sống **dưới 85%** trở thành ứng viên, và được xếp theo thứ tự **nhiều rác nhất trước**. Đây chính là nguồn gốc cái tên "Garbage-First": dọn region nhiều rác trước thì thu được nhiều chỗ trống nhất mà ít phải copy nhất. G1 không dọn hết ứng viên trong một lần, mà chia ra tối đa **8 lần mixed GC**, mỗi lần lấy bao nhiêu region tùy vào ngân sách thời gian pause. Giai đoạn mixed kết thúc khi phần rác còn có thể thu hồi **dưới 5% heap**, vì dọn tiếp lúc đó không đáng công copy.

> 📎 **Để tra mã nguồn (không cần thuộc):** ba con số trên là ba cờ `G1MixedGCLiveThresholdPercent` (85%), `G1MixedGCCountTarget` (8), `G1HeapWastePercent` (5%). Hiếm khi cần chỉnh.

**Bước 4: đọc trọn một bản ghi GC chi tiết.** Cờ `-Xlog:gc` chỉ in một dòng tóm tắt cho mỗi lần GC. Với `-Xlog:gc*`, mỗi lần GC in ra nhiều dòng, mỗi dòng thuộc một nhóm tag (cột thứ ba trong ngoặc vuông). Đây là lần GC(1) thật của `GcLogDemo`:

```
[0.115s][info ][gc,start    ] GC(1) Pause Young (Normal) (G1 Evacuation Pause)
[0.115s][info ][gc,task     ] GC(1) Using 2 workers of 14 for evacuation
[0.116s][info ][gc,phases   ] GC(1)   Pre Evacuate Collection Set: 0.09ms
[0.116s][info ][gc,phases   ] GC(1)   Merge Heap Roots: 0.02ms
[0.116s][info ][gc,phases   ] GC(1)   Evacuate Collection Set: 0.64ms
[0.116s][info ][gc,phases   ] GC(1)   Post Evacuate Collection Set: 0.23ms
[0.116s][info ][gc,phases   ] GC(1)   Other: 0.21ms
[0.116s][info ][gc,heap     ] GC(1) Eden regions: 3->0(3)
[0.116s][info ][gc,heap     ] GC(1) Survivor regions: 1->1(1)
[0.116s][info ][gc,heap     ] GC(1) Old regions: 2->2
[0.116s][info ][gc,heap     ] GC(1) Humongous regions: 0->0
[0.117s][info ][gc,metaspace] GC(1) Metaspace: 299K(512K)->299K(512K) NonClass: 288K(384K)->288K(384K) Class: 10K(128K)->10K(128K)
[0.117s][info ][gc          ] GC(1) Pause Young (Normal) (G1 Evacuation Pause) 4M->1M(10M) 1.551ms
[0.117s][info ][gc,cpu      ] GC(1) User=0.00s Sys=0.00s Real=0.00s
```

Đọc từ trên xuống theo từng nhóm:

- **`gc,start`**: lần GC thứ 1 là một young pause bình thường. Nguyên nhân `G1 Evacuation Pause` nghĩa là Eden đã đầy.
- **`gc,task`**: G1 dùng 2 trong số 14 thread GC (worker). Heap còn nhỏ nên không cần huy động nhiều.
- **`gc,phases`** chia thời gian pause theo từng pha. Tên pha chỉ để đọc log, không cần thuộc; pha đáng để ý là pha copy object sống (`Evacuate Collection Set`):
  - `Pre Evacuate Collection Set` là chuẩn bị trước khi copy.
  - `Merge Heap Roots` là gom các card trong RSet (bước 2) vào làm root.
  - `Evacuate Collection Set` là copy object sống ra khỏi các region được dọn. Đây thường là pha tốn thời gian nhất.
  - `Post Evacuate Collection Set` là dọn dẹp sau khi copy, ví dụ trả region về trạng thái Free.
  - `Other` là các việc lặt vặt còn lại.
- **`gc,heap`** cho biết số region theo vai, dạng `trước->sau(dự định cho lần sau)`. Eden 3 → 0, và G1 dự định 3 region cho lần sau. Survivor 1 → 1. Old giữ nguyên 2. Không có humongous.
- **`gc,metaspace`**: Metaspace không đổi. Mỗi cặp số là `đang dùng(đã cấp)`.
- **`gc`** là dòng tóm tắt quan trọng nhất: heap đang dùng **4MB trước GC, 1MB sau GC, trên tổng heap đã cấp 10MB**, và ứng dụng bị dừng **1,551ms**.
- **`gc,cpu`**: `User` là tổng thời gian CPU mà các thread GC dùng ở chế độ người dùng, `Sys` là thời gian CPU trong kernel, `Real` là thời gian thực trôi qua. Ở đây đều làm tròn về 0. Trên hệ thống lớn, hai so sánh đáng chú ý là: `User` lớn hơn nhiều so với `Real` nghĩa là GC chạy song song tốt trên nhiều core; còn `Real` lớn hơn `User + Sys` đáng kể là dấu hiệu thread GC phải chờ CPU, tức máy bị thiếu CPU hoặc bị throttling (mục 9).

**Bước 5: khi G1 không theo kịp — evacuation failure rồi Full GC.** Mọi thứ ở trên chạy tốt vì heap còn rộng. Để thấy G1 thất bại trông ra sao, chạy lại cùng chương trình nhưng ép heap chỉ còn `-Xmx60m`:

```
[0.853s] GC(64) Pause Young (Normal) (G1 Evacuation Pause) 57M->55M(60M) 1.357ms
[0.855s] GC(65) Pause Young (Normal) (G1 Evacuation Pause) (Evacuation Failure: Allocation) 58M->56M(60M) 1.063ms
[0.857s] GC(66) Pause Young (Normal) (G1 Evacuation Pause) (Evacuation Failure: Allocation) 59M->59M(60M) 1.693ms
[0.882s] GC(67) Pause Full (G1 Compaction Pause) 59M->34M(60M) 24.659ms
```

| Bước | Dấu hiệu | Ý nghĩa |
|---|---|---|
| GC(64) | 57M → 55M | Young GC chỉ thu được 2MB: gần như mọi thứ còn sống, heap sắp hết |
| GC(65) | `Evacuation Failure: Allocation` | G1 cần region trống để copy object sống vào, nhưng không còn region nào. Object không copy được đành nằm lại tại chỗ, và region chứa nó bị coi là Old. Log của các bản cũ gọi hiện tượng này là `To-space exhausted` |
| GC(66) | 59M → 59M | Không thu hồi được gì |
| GC(67) | `Pause Full (G1 Compaction Pause)` 24,7ms | Hết cách, G1 chạy **Full GC**: dừng toàn bộ ứng dụng, đánh dấu và dồn object trên toàn heap (dùng nhiều thread song song từ Java 10). Ở đây chỉ mất 25ms vì heap 60MB; với heap 8GB nhiều object sống, con số này là hàng giây |

Sau Full GC, heap về 34MB. Nghĩa là dữ liệu thật sự còn sống chỉ 34MB, nhưng heap 60MB không đủ "khoảng thở" để G1 cùng lúc chứa dữ liệu sống, có Eden để cấp phát, và có region trống để copy vào. Bài học: G1 cần **headroom** (phần dư). Một heap chỉ vừa khít dữ liệu sống gần như chắc chắn sẽ dẫn tới Full GC.

### 3.3. Vì sao thiết kế như vậy — trade-off

- **Region thay vì hai khối liền.** Chia region cho phép G1 dọn **một phần** Old (mixed GC) thay vì "dọn tất cả hoặc không dọn gì", và kiểm soát thời gian pause bằng cách chọn bao nhiêu region đưa vào collection set. Cái giá là phải duy trì RSet cho từng region (tốn bộ nhớ và tốn barrier), và object lớn không vừa region trở thành humongous.
- **Pause target là mục tiêu mềm.** `MaxGCPauseMillis=200` là con số G1 **cố gắng** đạt bằng cách co giãn young gen và số region Old trong mỗi lần mixed, không phải một cam kết. Nếu đặt quá thấp (ví dụ 10ms), young gen bị thu nhỏ, GC chạy dày hơn hẳn, throughput giảm, và mixed GC dọn Old chậm hơn tốc độ rác sinh ra, dễ dẫn tới Full GC.
- **Concurrent marking thay vì đánh dấu trong pause.** G1 đổi CPU (thread marking chạy nền, chi phí SATB barrier) lấy pause ngắn. Cái giá là marking phải bắt đầu **đủ sớm**, đó là vai trò của IHOP. Bắt đầu muộn thì Old đầy trước khi marking kịp xong.
- **Humongous có region riêng.** Copy qua lại một object khổng lồ rất đắt, nên G1 không di chuyển chúng trong young hay mixed GC mà cấp hẳn region riêng. Cái giá là lãng phí phần thừa (object 600KB trong region 1MB phí 424KB), và object lớn hơn một region cần nhiều **region liên tiếp**, khó tìm khi heap đã phân mảnh.
- **Phương án khác.** Parallel GC không cần RSet phức tạp nên throughput cao hơn, nhưng pause tỉ lệ với kích thước heap. ZGC copy object ngay trong lúc ứng dụng chạy, nên pause không phụ thuộc lượng object sống, đổi lại tốn CPU hơn (mục 4).

### 3.4. Khi chạy thật (production): lỗi hay gặp, triệu chứng, cách phát hiện, cách sửa

**Sự cố 1: humongous allocation dày đặc.** Triệu chứng là log có nhiều dòng `(G1 Humongous Allocation)`, số `Humongous regions` trong nhóm `gc,heap` tăng vọt, đôi khi có Full GC dù heap còn trống. Nguyên nhân hay gặp: endpoint xuất báo cáo dựng nguyên file Excel/JSON vài MB trong `byte[]` hoặc `StringBuilder`; đọc cả request body lớn vào bộ nhớ; mảng nội bộ của một `ArrayList`/`HashMap` rất lớn. Để tìm chỗ cấp phát, dùng JFR: nó có event ghi stack trace của các lần cấp phát nằm ngoài TLAB, tức các object lớn. Cách sửa: stream thẳng ra output thay vì dựng toàn bộ trong bộ nhớ. Nếu object lớn là thật sự cần và kích thước ổn định, tăng `-XX:G1HeapRegionSize` để nó không còn bị coi là humongous.

**Sự cố 2: `Evacuation Failure` rồi `Pause Full`.** Triệu chứng giống log ở bước 5, với pause hàng giây trên heap lớn. Có ba nguyên nhân thường gặp: heap quá chật so với dữ liệu sống; marking bắt đầu quá muộn so với tốc độ promote; hoặc có leak (heap sau mỗi Full GC tăng dần, khi đó xem mục 5). Sửa theo thứ tự: trước hết xác nhận không phải leak; sau đó tăng heap; cho marking bắt đầu sớm hơn bằng cách hạ IHOP (`-XX:InitiatingHeapOccupancyPercent`), có thể kèm tắt cơ chế adaptive IHOP để cố định ngưỡng; hoặc tăng phần heap G1 để dành làm chỗ copy (mặc định 10%).

> 📎 **Để tra mã nguồn (không cần thuộc):** event JFR cấp phát ngoài TLAB là `jdk.ObjectAllocationOutsideTLAB`; tắt adaptive IHOP bằng `-XX:-G1UseAdaptiveIHOP`; phần heap để dành là `-XX:G1ReservePercent`.

**Sự cố 3: ai đó đặt `-Xmn` hoặc `-XX:NewRatio` cho G1.** Triệu chứng là pause của young GC vượt xa `MaxGCPauseMillis` mà G1 không tự điều chỉnh được. Nguyên nhân: hai cờ này cố định kích thước young gen, nên G1 mất công cụ chính để đạt mục tiêu pause là co giãn số region Eden. Cách sửa: bỏ các cờ đó. Với G1, chỉ nên đặt kích thước heap và mục tiêu pause, rồi đo.

### 3.5. Chuỗi follow-up interviewer hay hỏi tiếp

**Hỏi: "Garbage-First" nghĩa là gì?**
Đáp: Trong ngân sách thời gian pause cho phép, G1 ưu tiên dọn các region Old có **nhiều rác nhất** trước. Chỉ việc copy object sống mới tốn công, nên region có ít object sống nhất sẽ cho nhiều chỗ trống nhất với ít công nhất. G1 biết region nào còn bao nhiêu dữ liệu sống nhờ kết quả của mỗi chu kỳ concurrent marking.

**Hỏi: Young GC của G1 có stop-the-world không?**
Đáp: Có. Cả young GC và mixed GC đều STW, chỉ là chạy bằng nhiều thread song song. Phần concurrent của G1 chỉ có **marking**. Việc copy object (evacuation) luôn diễn ra trong pause, nên pause của G1 tỉ lệ với lượng object sống trong collection set. Đây là điểm khác cốt lõi so với ZGC.

**Hỏi: IHOP là gì và đặt sai thì sao?**
Đáp: IHOP là ngưỡng chiếm dụng heap (mặc định 45%) mà khi vượt qua, G1 khởi động concurrent marking. Từ Java 9, G1 có **adaptive IHOP**: nó tự học tốc độ promote và thời gian một chu kỳ marking để chọn ngưỡng phù hợp. Ngưỡng quá cao thì Old đầy trước khi marking xong, dẫn tới evacuation failure và Full GC. Ngưỡng quá thấp thì marking chạy liên tục, tốn CPU vô ích.

**Hỏi: Humongous object có bị thu hồi trong young GC không?**
Đáp: Humongous object nằm ở region riêng thuộc Old, nên bình thường nó được thu hồi khi marking xác định nó đã chết (như dòng Remark 100M→54M ở trên). Ngoài ra G1 có **eager reclaim** (thu hồi sớm): trong young GC, nếu G1 xác định được không ai còn trỏ tới một humongous object, nó thu hồi ngay mà không chờ marking. Việc này dễ xác định nhất với mảng primitive như `byte[]`, vì loại mảng này không chứa reference nào.

**Hỏi: Đọc dòng `Pause Young (Normal) (G1 Evacuation Pause) 512M->128M(1024M) 15.234ms`?**
Đáp: Đây là một young GC bình thường, nguyên nhân là Eden đầy. Heap đang dùng giảm từ 512MB xuống 128MB, trên tổng heap đã cấp (committed) 1024MB, và ứng dụng dừng 15,2ms. Điều cần chú ý nhất là xu hướng của con số **sau** GC (128M) theo thời gian: nếu nó tăng dần thì đó là dấu hiệu leak.

**Hỏi: Bạn theo dõi chỉ số GC nào trên production?**
Đáp: Tôi theo dõi p99 và max của pause, không chỉ trung bình. Tôi theo dõi **GC throughput**, tức phần trăm thời gian ứng dụng không bị GC chặn, mục tiêu trên 95–99%. Tôi theo dõi **allocation rate** và **promotion rate** tính bằng MB/s, **heap sau GC** theo thời gian, và số lần Full GC, lý tưởng là 0. Với Micrometer, các metric tương ứng là `jvm.gc.pause`, `jvm.gc.memory.allocated`, `jvm.gc.memory.promoted`, `jvm.memory.used`. GC log ghi ra file xoay vòng thì tôi luôn bật, vì chi phí gần như bằng 0.

**Hỏi: Các cờ GC log của Java 8 còn dùng được không?**
Đáp: Không. Từ Java 9, JVM dùng **unified logging** với cú pháp `-Xlog:<tags>:<output>:<decorators>:<options>`, ví dụ `-Xlog:gc*:file=/logs/gc.log:time,uptime,level,tags:filecount=5,filesize=20m`. Các cờ cũ được đổi như sau: `-XX:+PrintGCDetails` thành `-Xlog:gc*`, `-Xloggc:file` thành `file=`, `-XX:+PrintTenuringDistribution` thành `-Xlog:gc+age=trace`, `-XX:+PrintGCApplicationStoppedTime` thành `-Xlog:safepoint`. Gặp cờ đã bị gỡ hẳn, JVM báo `Unrecognized VM option` và **không khởi động**. Đây là lỗi hay gặp khi nâng cấp từ Java 8.

### 3.6. Trả lời mẫu

**Bản 30 giây.** "G1 là GC mặc định từ Java 9. Nó chia heap thành khoảng 2.048 region bằng nhau, mỗi region đóng vai Eden, Survivor, Old hoặc Humongous. G1 tự co giãn young gen để đạt `MaxGCPauseMillis`, mặc định 200ms. Khi Old vượt ngưỡng IHOP, nó đánh dấu concurrent, rồi chạy mixed GC để dọn young cùng với các region Old nhiều rác nhất. Nếu không theo kịp thì xảy ra evacuation failure và Full GC."

**Bản 2 phút.** "G1 chia heap thành các region. Mỗi region có một remembered set ghi lại các card ở region khác đang trỏ vào nó, và sổ này được cập nhật bởi write barrier. Nhờ vậy G1 dọn được một nhóm region bất kỳ mà không phải quét cả heap.

Young GC là stop-the-world, copy object sống từ Eden và Survivor sang region mới. G1 chọn số region Eden sao cho pause sát mục tiêu 200ms. Khi Old vượt IHOP, khoảng 45% và tự điều chỉnh, G1 khởi động concurrent marking kèm theo một lần young GC. Việc đánh dấu chạy song song với ứng dụng nhờ SATB, kết thúc bằng hai pause ngắn là Remark và Cleanup, và region nào chết hoàn toàn được trả lại ngay. Tiếp theo là các mixed GC, mỗi lần dọn young cộng thêm một số region Old có ít dữ liệu sống nhất; đó là ý nghĩa của cái tên Garbage-First.

Hai sự cố tôi hay gặp: humongous allocation do dựng file báo cáo lớn trong bộ nhớ, sửa bằng streaming hoặc tăng region size; và evacuation failure dẫn tới Full GC khi heap thiếu headroom hoặc marking bắt đầu muộn. Tôi không đặt `-Xmn` với G1, vì nó khóa cứng young gen và G1 mất khả năng tự điều chỉnh."

▶ Chạy thử: `java -Xmx256m -Xlog:gc -cp 02-jvm/examples/target/classes com.tutorial.jvm.gc.GcLogDemo` — đọc từng dòng `Pause Young`; giảm xuống `-Xmx64m` để thấy GC dày đặc; thêm `-XX:MaxGCPauseMillis=10` để thấy G1 thu nhỏ young gen và GC nhiều lần hơn. Chép chương trình `G1Cycle` ở mục 3.1 ra file rồi chạy `java -Xmx256m -Xlog:gc G1Cycle.java` (và `-Xmx60m`) để thấy cả chu kỳ mixed lẫn Full GC.

📖 Bản full: [Phần 7 (mục 7.4)](../02-jvm/01-jvm-memory-gc.md#phần-7-các-bộ-gc-trong-hotspot), [Phần 6 (card table)](../02-jvm/01-jvm-memory-gc.md#phần-6-generational-gc-và-vòng-đời-object) và [Phần 8 của file 02 (GC logging)](../02-jvm/02-classloading-jit-tuning.md#phần-8-gc-logging)

---

## 4. ZGC và cách chọn GC

**Interviewer muốn kiểm tra gì.** Các câu hay gặp là "service của bạn dùng GC nào, vì sao?", "ZGC khác G1 chỗ nào?", "khi nào thì chọn Parallel?". Liệt kê tên các GC là mức thấp. Mức hiểu cơ chế là giải thích được **vì sao** pause của G1 tăng theo lượng object sống còn pause của ZGC thì không, và cái giá ZGC phải trả cho điều đó. Mức production là biết bẫy "container 1 CPU tự chạy Serial GC", biết hiện tượng allocation stall của ZGC, và chọn GC dựa trên số đo chứ không theo cảm tính.

### 4.1. Bài toán cụ thể

Bạn có hai service với hai nhu cầu trái ngược nhau. Service A là API đặt lệnh, yêu cầu p99 dưới 20ms, heap 16GB chứa cache giá và sổ lệnh, tức có rất nhiều object sống. Với G1, mỗi lần young hoặc mixed GC phải copy nhiều object sống ngay trong pause, nên p99 thỉnh thoảng nhảy lên 150ms. Service B là job đối soát chạy ban đêm, xử lý 200 triệu bản ghi; không ai quan tâm pause, chỉ muốn job chạy xong sớm. Hai service cần hai GC khác nhau, và bạn phải giải thích được lý do. Thêm một chi tiết: service C chạy trong pod giới hạn 1 CPU, và không ai biết nó đang chạy Serial GC.

### 4.2. Bên trong hoạt động thế nào — đi từng bước

Phần này trả lời câu hỏi cốt lõi: làm sao ZGC dời object mà không cần dừng ứng dụng. Sau đó ta xem cái giá của cách làm đó, so sánh các GC trên cùng một chương trình, và xem vì sao service C lại chạy Serial GC.

**Cần nhớ:** 5 bộ GC dùng được (Serial, Parallel, G1, ZGC, Shenandoah), colored pointers, load barrier, allocation stall, Generational ZGC, bộ ba throughput / latency / footprint.

**Trước hết: HotSpot hiện có 5 bộ GC dùng được cho production, chọn bằng một cờ khi khởi động.** Câu "JVM có những GC nào?" là câu mở màn của chủ đề này, nên hãy kể đủ và nói được mỗi bộ sinh ra để làm gì:

1. **Serial GC** dọn bằng **một thread**, dừng toàn bộ ứng dụng trong lúc dọn. Đơn giản và tốn ít bộ nhớ nhất, hợp với heap nhỏ và máy 1 CPU.
2. **Parallel GC** cũng dừng toàn bộ ứng dụng, nhưng dọn bằng **nhiều thread** song song. Nó cho throughput cao nhất và là mặc định của Java 8 trên máy server.
3. **G1** (Garbage-First), **mặc định từ Java 9**, chia heap thành region, đánh dấu song song với ứng dụng, và cố giữ pause quanh một mục tiêu (mặc định 200ms). Mục 3 đã mổ xẻ nó.
4. **ZGC** dời object ngay trong lúc ứng dụng chạy, nên pause dưới 1ms bất kể heap lớn cỡ nào. Production-ready từ Java 15. Phần còn lại của mục này giải thích cơ chế.
5. **Shenandoah** có cùng mục tiêu pause cực ngắn như ZGC, do Red Hat phát triển, và **không có trong bản build của Oracle**.

```bash
java -XX:+UseSerialGC     -jar app.jar   # 1. Serial
java -XX:+UseParallelGC   -jar app.jar   # 2. Parallel
java -XX:+UseG1GC         -jar app.jar   # 3. G1 (không ghi cờ nào cũng là G1, trừ máy < 2 CPU)
java -XX:+UseZGC          -jar app.jar   # 4. ZGC
java -XX:+UseShenandoahGC -jar app.jar   # 5. Shenandoah (chỉ trên bản build có nó, ví dụ Temurin, Red Hat)
```

Mỗi lần chỉ bật được một GC. Nếu không ghi cờ nào, JVM tự chọn G1, trừ khi nó thấy máy quá nhỏ thì chọn Serial (bẫy container ở cuối mục 4.2). Có hai cái tên nữa bạn có thể nghe. **CMS** (Concurrent Mark Sweep) là GC pause thấp đời trước, đã bị **gỡ hẳn từ Java 14**, nên đừng đề xuất nó. **Epsilon** (Java 11, cờ thử nghiệm `-XX:+UnlockExperimentalVMOptions -XX:+UseEpsilonGC`) là GC "không làm gì": nó cấp phát nhưng không bao giờ thu hồi, chỉ dùng để đo hiệu năng hoặc chạy job cực ngắn. Bảng so sánh đánh đổi của từng bộ nằm ở mục 4.3.

> 💡 **Liên hệ .NET**: CLR chỉ có một bộ GC với vài chế độ (Workstation/Server, có hoặc không Background GC). Java thì cho bạn chọn hẳn bộ GC khác nhau. Gần đúng: Server GC giống Parallel về tinh thần "nhiều thread, ưu tiên throughput", còn Background GC giống G1 ở chỗ đánh dấu Old song song với ứng dụng.

**Vấn đề: dời object trong lúc ứng dụng còn đang dùng nó.** Nhớ lại ở mục 3, G1 thu hồi bộ nhớ bằng cách copy object sống sang region khác, và việc copy luôn diễn ra trong pause. Lý do là sau khi dời object từ địa chỉ X sang địa chỉ Y, mọi reference đang trỏ tới X phải được sửa thành Y. Nếu ứng dụng vẫn chạy trong lúc đó, nó có thể đọc hoặc ghi vào bản cũ ở X. ZGC giải quyết chuyện này bằng hai cơ chế đi cùng nhau:

1. **Colored pointers** (con trỏ có màu). Một con trỏ 64-bit có nhiều bit hơn mức cần để đánh địa chỉ. ZGC dùng một số bit đó để ghi trạng thái GC của chính reference ấy, ví dụ "đã được đánh dấu chưa", "đã trỏ tới địa chỉ mới chưa". Tập trạng thái này được gọi là "màu" của con trỏ. Chỉ cần nhìn con trỏ là biết nó "sạch" (dùng được ngay) hay "cũ" (có thể đang trỏ tới vị trí object đã bị dời đi).
2. **Load barrier**. Mỗi lần ứng dụng **đọc** một reference từ heap, ví dụ `Customer c = order.customer;`, JIT chèn thêm một đoạn kiểm tra nhỏ ngay sau lệnh đọc:

```
// giả mã rút gọn của load barrier, không phải mã nguồn HotSpot
ref = order.customer                 // đọc con trỏ từ field
if (màu của ref là "cũ") {           // nhánh hiếm
    ref = địa chỉ mới (tra bảng chuyển tiếp; nếu object chưa được dời thì tự dời nó)
    order.customer = ref             // self-healing: sửa luôn field để lần sau đi nhánh nhanh
}
dùng ref
```

Đọc đoạn này theo hai nhánh:

- **Nhánh nhanh (gần như mọi lần đọc)**: màu của con trỏ là "sạch", nên điều kiện `if` sai và ứng dụng dùng ngay `ref`. Chi phí chỉ là vài lệnh kiểm tra bit.
- **Nhánh chậm (hiếm)**: màu là "cũ", nghĩa là object có thể đã bị dời. Barrier tra **bảng chuyển tiếp** (nơi GC ghi "object ở X đã chuyển sang Y") để lấy địa chỉ mới. Nếu GC chưa kịp dời object đó, chính thread ứng dụng tự dời nó. Sau đó barrier ghi địa chỉ mới ngược vào field. Việc tự sửa field này gọi là **self-healing**: lần sau đọc lại field đó sẽ đi nhánh nhanh, nên mỗi field chỉ phải sửa một lần trong một chu kỳ.

Bảng dưới theo dõi một object `Customer` bị dời, nhìn từ cả hai phía GC và ứng dụng. **Relocation set** là tập region mà ZGC chọn để dời object ra.

| Thời điểm | GC thread | Thread ứng dụng | Field `order.customer` |
|---|---|---|---|
| t1 | Chọn region R để dời (relocation set) | | trỏ tới X trong R, giờ bị coi là màu "cũ" |
| t2 | Copy Customer từ X sang Y, ghi X→Y vào bảng chuyển tiếp | | vẫn trỏ X |
| t3 | | Đọc `order.customer`: barrier thấy màu cũ, tra bảng được Y, ghi Y vào field | trỏ Y, màu "sạch" |
| t4 | | Đọc lại `order.customer`: màu sạch, đi thẳng | trỏ Y |
| t5 | Khi mọi reference đã được sửa (việc sửa nốt được gộp vào lần marking sau), bảng chuyển tiếp của R được bỏ | | |

Điểm mấu chốt nằm ở t2 và t3: GC dời object mà ứng dụng không cần dừng, vì bất kỳ thread nào đọc phải con trỏ cũ đều được barrier dẫn tới địa chỉ mới. Nhờ vậy cả việc đánh dấu, dời object và sửa reference đều chạy **concurrent**. Pause chỉ còn dành cho việc xử lý root (quét stack của các thread), nên không phụ thuộc kích thước heap hay lượng object sống.

Log thật của `GcLogDemo` chạy với `-XX:+UseZGC -Xlog:gc,gc+phases` cho thấy điều đó:

```
[0.077s][info][gc,phases] GC(0) Y: Pause Mark Start (Major) 0.010ms
[0.079s][info][gc,phases] GC(0) Y: Concurrent Mark 1.827ms
[0.079s][info][gc,phases] GC(0) Y: Pause Mark End 0.009ms
[0.079s][info][gc,phases] GC(0) Y: Concurrent Select Relocation Set 0.214ms
[0.079s][info][gc,phases] GC(0) Y: Pause Relocate Start 0.004ms
[0.080s][info][gc,phases] GC(0) Y: Concurrent Relocate 1.075ms
[0.081s][info][gc       ] GC(0) Major Collection (Warmup) 26M(10%)->14M(5%) 0.005s
```

Cách đọc:

- Tiền tố `Y:` nghĩa là pha này thuộc young generation, `O:` là old generation. Từ Java 21, ZGC có chia thế hệ giống G1.
- Dòng bắt đầu bằng `Pause` là lúc ứng dụng bị dừng. Có ba pause: bắt đầu đánh dấu (`Pause Mark Start`), kết thúc đánh dấu (`Pause Mark End`) và bắt đầu dời object (`Pause Relocate Start`). Cả ba chỉ tốn **micro giây**: 10µs, 9µs và 4µs.
- Dòng bắt đầu bằng `Concurrent` là việc chạy song song với ứng dụng: đánh dấu, chọn relocation set, dời object. Chúng tốn thời gian thật, nhưng ứng dụng vẫn chạy.
- Dòng cuối là tóm tắt cả chu kỳ: `Major Collection` (dọn cả hai thế hệ), lý do `Warmup` (chu kỳ khởi động đầu tiên), heap từ 26MB (10% heap) xuống 14MB (5%). Con số `0.005s` là thời gian của **cả chu kỳ**, **không phải** thời gian ứng dụng bị dừng.

**Cái giá của ZGC: allocation stall.** Vì ZGC dọn rác song song với ứng dụng, có một cuộc đua giữa tốc độ ứng dụng cấp phát và tốc độ GC giải phóng. Nếu ứng dụng cấp phát nhanh hơn, heap hết chỗ trước khi chu kỳ dọn xong, và thread đang muốn cấp phát buộc phải **dừng chờ** GC giải phóng thêm. Hiện tượng này gọi là **allocation stall**. Ép heap còn `-Xmx48m` với chương trình `G1Cycle` để thấy nó:

```
[0.684s][info][gc] Allocation Stall (main) 0.741ms
[0.690s][info][gc] GC(6) Minor Collection (Allocation Stall)
[0.700s][info][gc] Allocation Stall (main) 9.398ms
```

Dòng đầu và dòng cuối cho biết thread `main` bị chặn lần lượt 0,7ms và 9,4ms vì không có chỗ cấp phát. Dòng giữa cho thấy GC(6) được khởi động với lý do chính là `Allocation Stall`. Đây là kiểu "pause" riêng của ZGC, và nó **không hiện** trong số liệu GC pause thông thường. Vì vậy bạn phải theo dõi riêng, bằng dòng `Allocation Stall` trong log hoặc event tương ứng của JFR. Cách chữa là cho thêm heap (headroom) hoặc giảm allocation rate.

> 📎 **Để tra mã nguồn (không cần thuộc):** event JFR là `jdk.ZAllocationStall`; trong mã ZGC, "bảng chuyển tiếp" là *forwarding table*, và việc sửa nốt reference cũ là pha *remap*.

**So sánh thật trên cùng một chương trình.** Bảng dưới chạy `GcLogDemo` 3 giây với `-Xmx256m`, lần lượt với từng GC (số liệu trong README của examples, trên máy tác giả):

| GC | Số lần GC | Tổng thời gian GC | Nhận xét |
|---|---|---|---|
| G1 | 173 | 279ms | Cân bằng |
| Parallel | 297 | 597ms | Heap nhỏ và có nhiều object sống trong cửa sổ, nên Parallel không thắng ở đây. Lợi thế throughput của nó rõ hơn ở job batch với heap lớn |
| Serial | 373 | 801ms | Chỉ một thread GC, chậm nhất |
| ZGC | (theo chu kỳ) | pause tổng ~5ms | Nhưng các chu kỳ concurrent tốn khoảng 2 giây chạy song song trên thread GC |

Bảng này cho thấy rõ sự đánh đổi: trong lần chạy này, tổng pause của ZGC nhỏ hơn G1 khoảng 50 lần (con số chỉ đúng cho demo này, không phải tỉ lệ cố định), nhưng tổng công việc GC (chạy nền) lại lớn hơn nhiều.

**Bẫy Serial GC trong container.** Khi bạn không chỉ định GC, JVM tự chọn dựa trên phần cứng nó nhìn thấy. Nếu thấy **dưới 2 CPU** (hoặc dưới khoảng 1.792MB RAM), JVM coi đây là máy "client-class" (máy cấu hình nhỏ) và **tự chọn Serial GC**. Có thể kiểm chứng trên máy 18 CPU bằng cách giả lập chỉ có 1 CPU:

```
$ java -XX:ActiveProcessorCount=1 -XX:+PrintCommandLineFlags -version
-XX:ActiveProcessorCount=1 ... -XX:MaxHeapSize=4004461568 ... -XX:+UseSerialGC
```

`-XX:ActiveProcessorCount=1` bảo JVM coi như chỉ có 1 CPU, còn `-XX:+PrintCommandLineFlags` in ra các cờ JVM đã tự chọn. Ở cuối output là `-XX:+UseSerialGC`: JVM đã tự chọn Serial dù bạn không yêu cầu. Pod giới hạn 1 CPU cho ra kết quả y hệt. Với heap vài GB, Serial GC dừng ứng dụng và dọn bằng một thread duy nhất, nên pause có thể kéo dài từ vài trăm mili giây đến vài giây.

### 4.3. Vì sao thiết kế như vậy — trade-off

Mọi GC đều phải đánh đổi giữa ba mục tiêu: **throughput** (tỉ lệ thời gian CPU dành cho ứng dụng thay vì cho GC), **latency** (độ dài của từng pause) và **footprint** (lượng bộ nhớ cần dùng). Không GC nào tối ưu được cả ba cùng lúc. Bảng dưới tóm tắt mỗi GC chọn hy sinh cái gì:

| GC | Đánh đổi | Chọn khi |
|---|---|---|
| **Serial** (`-XX:+UseSerialGC`) | Một thread, dừng ứng dụng hoàn toàn. Overhead thấp nhất, footprint nhỏ nhất | Heap nhỏ (dưới ~100MB), container 1 CPU mà bạn **chủ động** chọn, công cụ dòng lệnh |
| **Parallel** (`-XX:+UseParallelGC`) | Nhiều thread, nhưng vẫn dừng ứng dụng hoàn toàn. Không có thread marking chạy nền, barrier đơn giản, nên **throughput cao nhất**; pause tỉ lệ với heap | Batch, ETL, job ban đêm (service B) |
| **G1** (mặc định từ Java 9) | Pause có mục tiêu, đánh dấu concurrent. Tốn RSet và barrier. Pause vẫn tỉ lệ với lượng object sống trong collection set | Đa số web service, heap từ vài GB tới vài chục GB |
| **ZGC** (`-XX:+UseZGC`) | Pause dưới 1ms, không phụ thuộc heap. Tốn CPU hơn (barrier, thread GC chạy nền), **không dùng compressed oops** (vì cần bit trong con trỏ), cần headroom để tránh allocation stall | SLA p99 chặt, heap lớn (service A) |
| **Shenandoah** | Cùng mục tiêu với ZGC nhưng vẫn dùng compressed oops. **Không có trong Oracle JDK**, có trong bản build của Red Hat, Temurin... | Như ZGC, khi bạn dùng bản build có nó |

⚠️ **Phiên bản ZGC.** ZGC sẵn sàng cho production từ Java 15. Java 21 thêm **Generational ZGC** (JEP 439, phải bật thêm `-XX:+ZGenerational`). Java 23 đặt chế độ có thế hệ làm mặc định, và Java 24 gỡ hẳn chế độ không thế hệ. Generational ZGC giảm mạnh CPU overhead vì không phải đánh dấu toàn heap ở mỗi chu kỳ. Để làm được vậy, nó dùng thêm **store barrier** (barrier khi ghi reference) để theo dõi reference từ old sang young, cùng ý tưởng với card table ở G1. **CMS** đã bị gỡ từ Java 14, đừng đề xuất nó.

### 4.4. Khi chạy thật (production): lỗi hay gặp, triệu chứng, cách phát hiện, cách sửa

**Sự cố 1: service "tự nhiên" có pause dài sau khi lên Kubernetes.** Triệu chứng là chạy trên VM thì ổn, lên pod giới hạn 1 CPU thì pause hàng trăm mili giây. Để kiểm tra JVM đang dùng GC nào, xem dòng đầu của GC log (có `Using Serial`), hoặc chạy `jcmd <pid> VM.flags`, hoặc chạy `java -XX:+PrintCommandLineFlags -version` ngay trong image. Cách sửa: chỉ định GC tường minh (`-XX:+UseG1GC`) và cấp ít nhất 2 CPU. G1 trên 1 CPU cũng không thần kỳ gì, vì thread marking sẽ tranh CPU với ứng dụng.

**Sự cố 2: chuyển sang ZGC rồi CPU tăng, throughput giảm.** Triệu chứng là p99 đẹp hơn hẳn nhưng cần thêm pod để chịu cùng một mức tải. Đây là cái giá đã biết trước của barrier và thread GC chạy nền. Để đo, so CPU trước và sau ở cùng mức tải. Cách xử lý: dùng Generational ZGC (Java 21+) và cho heap thêm headroom. Nếu SLA không thật sự cần pause dưới 10ms, G1 với heap phù hợp thường rẻ hơn.

**Sự cố 3: dùng ZGC nhưng thỉnh thoảng request vẫn chậm 50ms.** Hãy tìm `Allocation Stall` trong GC log hoặc event allocation stall của JFR (tên event ở dòng 📎 mục 4.2). Nguyên nhân thường là heap quá sát với nhu cầu, hoặc có đợt cấp phát đột biến, ví dụ một request load 500MB dữ liệu. Cách sửa: tăng heap, và giảm cấp phát ở đợt đột biến bằng streaming hoặc phân trang.

### 4.5. Chuỗi follow-up interviewer hay hỏi tiếp

**Hỏi: Vì sao pause của G1 tăng theo lượng object sống còn ZGC thì không?**
Đáp: Vì G1 copy object sống (evacuation) **trong pause STW**, nên collection set càng nhiều object sống thì pause càng dài. ZGC copy object **trong lúc ứng dụng vẫn chạy**, và dùng load barrier để ứng dụng luôn đọc được địa chỉ mới. Pause của ZGC chỉ còn để xử lý root như quét stack của các thread, nên nó không phụ thuộc kích thước heap hay lượng object sống.

**Hỏi: Load barrier có làm chậm mọi lần đọc field không?**
Đáp: Có một chi phí nhỏ. Ở nhánh nhanh, nó chỉ là vài lệnh kiểm tra bit trên con trỏ vừa đọc. Nhánh chậm (con trỏ cũ) hiếm khi xảy ra, và nhờ self-healing, mỗi field chỉ phải sửa một lần trong mỗi chu kỳ. Barrier chỉ áp dụng khi đọc reference **từ heap**; dùng biến local hay đọc field primitive thì không có barrier. Tổng chi phí thể hiện ở chỗ throughput của ZGC thấp hơn G1 vài phần trăm.

**Hỏi: Vì sao ZGC không dùng compressed oops?**
Đáp: Compressed oops nén reference xuống còn 32 bit, trong khi ZGC cần các bit dư trong con trỏ 64-bit để lưu "màu". Hai thứ này không đi cùng nhau được. Vì vậy với cùng một lượng dữ liệu, ZGC tốn bộ nhớ hơn một chút cho các reference. (ZGC vẫn dùng compressed class pointers cho con trỏ class trong header.)

**Hỏi: Parallel GC còn chỗ đứng không khi đã có G1?**
Đáp: Có, cho batch và xử lý dữ liệu, nơi tổng thời gian chạy quan trọng hơn độ dài từng pause. Parallel không có remembered set kiểu G1 và không có thread marking chạy nền, nên trên cùng phần cứng nó thường làm xong job sớm hơn. Nó cũng là GC mặc định của Java 8 trên máy server.

**Hỏi: Bạn sẽ chọn GC cho một service mới thế nào?**
Đáp: Tôi bắt đầu với G1, đặt kích thước heap hợp lý (trong container thì dùng `MaxRAMPercentage`), bật GC log, xác định rõ mục tiêu là p99 pause hay throughput, rồi đo dưới tải thật hoặc load test. Tôi chỉ chuyển sang ZGC khi số đo cho thấy pause của G1 vi phạm SLA, và không giảm được bằng cách giảm allocation hay thêm heap. Với batch thì tôi chuyển sang Parallel. Mỗi lần tôi chỉ đổi một tham số. Thực tế, cách hiệu quả nhất thường là giảm allocation rate và sửa leak, chứ không phải đổi GC.

**Hỏi: Có nên đặt `-Xms` bằng `-Xmx` không?**
Đáp: Trên server thường là nên, vì hai lý do. Heap không phải co giãn, mà mỗi lần giãn có thể kèm theo một lần GC. Và nếu máy thiếu RAM thì lỗi lộ ra ngay lúc khởi động, chứ không phải lúc đang tải cao. Trong container, cách tương đương là đặt `-XX:InitialRAMPercentage` bằng `-XX:MaxRAMPercentage`. Có thể thêm `-XX:+AlwaysPreTouch` để JVM chạm trước vào mọi trang nhớ của heap lúc khởi động: khởi động chậm hơn, nhưng đổi lại không bị độ trễ cấp trang nhớ khi đang phục vụ request.

### 4.6. Trả lời mẫu

**Bản 30 giây.** "Chọn GC là đánh đổi giữa throughput, latency và footprint. Parallel hợp với batch vì throughput cao nhất. G1 là mặc định cho đa số service, với mục tiêu pause 200ms. ZGC dành cho SLA latency chặt, vì pause dưới 1ms và không phụ thuộc heap, đổi lại tốn CPU hơn và có thể bị allocation stall. Và tôi luôn chỉ định GC tường minh, vì trong container dưới 2 CPU, JVM sẽ tự chọn Serial."

**Bản 2 phút.** "Tôi nhìn vào ba mục tiêu: throughput, latency, footprint, và không GC nào tối ưu được cả ba. Serial và Parallel dừng hẳn ứng dụng khi dọn; Parallel dùng nhiều thread và không có thread marking chạy nền nên throughput cao nhất, hợp với job đối soát ban đêm. G1 chia heap thành region và đánh dấu concurrent, nhưng vẫn copy object trong pause, nên pause tăng theo lượng object sống.

ZGC giải quyết đúng chỗ đó. Nó dùng colored pointer và load barrier để dời object trong lúc ứng dụng vẫn chạy: khi ứng dụng đọc phải một reference cũ, barrier tra địa chỉ mới và sửa luôn field. Log ZGC tôi chạy cho thấy các pause chỉ khoảng 10 micro giây. Cái giá là CPU cao hơn, không có compressed oops, và allocation stall nếu heap thiếu headroom; stall này phải theo dõi riêng vì nó không hiện ra như GC pause. Từ Java 21 nên dùng Generational ZGC.

Với service mới, tôi bắt đầu bằng G1, bật GC log, đo p99 dưới tải, và chỉ chuyển sang ZGC khi G1 không đạt SLA. Tôi cũng luôn ghi rõ cờ GC, vì pod 1 CPU sẽ âm thầm chạy Serial GC."

▶ Chạy thử: `java -Xmx256m -Xlog:gc -XX:+UseSerialGC -cp 02-jvm/examples/target/classes com.tutorial.jvm.gc.GcLogDemo` — đổi lần lượt sang `-XX:+UseParallelGC`, `-XX:+UseZGC` (JDK 21 thêm `-XX:+ZGenerational`), hoặc bỏ cờ để dùng G1, rồi so dòng `[KẾT QUẢ]`; thêm `-Xlog:gc+phases` với ZGC để thấy pause cỡ micro giây.

📖 Bản full: [Phần 7 của bản full](../02-jvm/01-jvm-memory-gc.md#phần-7-các-bộ-gc-trong-hotspot)

---

## 5. Memory leak và OutOfMemoryError: chẩn đoán từng bước

**Interviewer muốn kiểm tra gì.** Các câu hay gặp là "Java có GC rồi thì sao còn leak?" và "gặp OOM trên production bạn làm gì?". Người trả lời yếu nói "tăng `-Xmx`". Người hiểu cơ chế định nghĩa đúng leak (object không dùng nữa nhưng vẫn reachable) và phân biệt được các loại OOM qua message. Người từng xử lý production kể được cả quy trình: xác nhận leak bằng heap **sau GC**, lấy heap dump, đọc Dominator Tree, đi theo Path to GC Roots để tìm **ai đang giữ** object, sửa, rồi xác minh rằng đường heap sau GC đã đi ngang.

### 5.1. Bài toán cụ thể

Service giao dịch mở một `TradingSession` cho mỗi phiên của khách. Mỗi session giữ một buffer 100KB và đăng ký nhận giá từ `PriceFeed`, một singleton dùng chung. Khi phiên kết thúc, code "quên" hai việc: xóa session khỏi cache static, và hủy đăng ký listener. Đoạn code dưới rút gọn từ `MemoryLeakDemo`:

```java
static final Map<String, TradingSession> SESSION_CACHE = new HashMap<>();   // static: là GC root

static final class TradingSession {
    final byte[] buffer = new byte[100 * 1024];
    final Consumer<Long> onPrice = price -> buffer[0] = (byte) (long) price; // lambda bắt "this"
}

TradingSession s = new TradingSession(id);
SESSION_CACHE.put(id, s);
PriceFeed.INSTANCE.subscribe(s.onPrice);
// ... phiên kết thúc, nhưng không remove khỏi cache, không unsubscribe ...
```

Dòng lambda cần để ý: `buffer` là field của session, nên lambda muốn dùng nó thì phải giữ một reference tới chính session (`this`). Đăng ký lambda vào `PriceFeed` vì thế cũng là cho `PriceFeed` giữ cả session.

Chạy thật với `-Xmx128m`, mỗi đợt mở 100 phiên rồi đo heap sau GC:

```
[KẾT QUẢ] đợt 1: heap sau GC =  11 MB, cache = 100, listener = 100
[KẾT QUẢ] đợt 2: heap sau GC =  21 MB, cache = 200, listener = 200
[KẾT QUẢ] đợt 3: heap sau GC =  31 MB, cache = 300, listener = 300
[KẾT QUẢ] đợt 4: heap sau GC =  41 MB, cache = 400, listener = 400
[KẾT QUẢ] đợt 5: heap sau GC =  51 MB, cache = 500, listener = 500
```

Mỗi đợt heap tăng đúng 10MB, bằng 100 phiên nhân 100KB. Chạy bản `fix` (có `remove` và `unsubscribe`) thì heap sau GC đứng yên ở 1MB. Ngoài đời, đường tăng này kéo dài vài ngày, rồi một sáng thứ Hai service chết vì `OutOfMemoryError`.

### 5.2. Bên trong hoạt động thế nào — đi từng bước

Chẩn đoán leak là một quy trình có thứ tự: đọc message để biết vùng nào cạn, xác nhận có leak thật, tìm xem cái gì đang nhiều, lấy heap dump, tìm object giữ nhiều bộ nhớ nhất, rồi tìm ai đang giữ object đó. Ta đi lần lượt từng bước.

**Cần nhớ:** 6 nguồn leak kinh điển, heap sau GC (đáy răng cưa), `jcmd <pid> GC.class_histogram`, `-XX:+HeapDumpOnOutOfMemoryError`, Eclipse MAT với Dominator Tree / retained size, Path to GC Roots.

**Trước khi chẩn đoán: leak trong Java gần như luôn rơi vào 6 nguồn kinh điển.** Vì leak là "object không dùng nữa nhưng vẫn reachable" (mục 2), câu hỏi luôn là "reference nào còn sót lại". Interviewer hay hỏi thẳng "kể các nguồn memory leak bạn biết", và đây là sáu nguồn nên kể, mỗi nguồn kèm một dòng code điển hình:

1. **Collection static hoặc cache không giới hạn.** Map static là GC root, nên mọi thứ bỏ vào mà không `remove` sẽ sống suốt đời process.
   ```java
   static final Map<String, Session> CACHE = new HashMap<>();
   CACHE.put(id, session);              // không bao giờ remove, không có giới hạn kích thước
   ```
2. **Listener hoặc callback không hủy đăng ký.** Đối tượng phát sự kiện (thường là singleton) giữ listener, và listener giữ đối tượng đã đăng ký nó. Đây chính là đường thứ hai trong bài toán 5.1.
   ```java
   PriceFeed.INSTANCE.subscribe(s.onPrice);   // quên unsubscribe khi phiên kết thúc
   ```
3. **ThreadLocal không `remove()` trên thread pool.** Giá trị nằm trong chính object `Thread`, mà thread của pool sống suốt đời ứng dụng (chi tiết ở sự cố 1 mục 5.4).
   ```java
   USER.set(user);                      // thiếu USER.remove() trong finally
   ```
4. **Inner class không static, anonymous class hoặc lambda giữ ngầm object bên ngoài.** Một inner class không `static` luôn mang theo reference tới object bao ngoài, và lambda dùng field của object cũng bắt `this`. Đưa object nhỏ này vào nơi sống lâu là kéo theo cả object lớn bao ngoài.
   ```java
   class Report { byte[] data = new byte[50_000_000];
       Runnable task() { return () -> System.out.println(data.length); } }  // lambda giữ cả Report
   ```
5. **Classloader leak sau redeploy.** Chỉ một reference từ bên ngoài tới một object của webapp cũ là giữ lại cả classloader của nó cùng mọi class nó đã nạp, làm Metaspace tăng sau mỗi lần redeploy (mục 7.5).
6. **Tài nguyên không được đóng.** Stream, connection, `Inflater` quên `close()` giữ bộ nhớ native, file descriptor hoặc connection trong pool. Cách phòng là luôn dùng try-with-resources.
   ```java
   try (var in = Files.newInputStream(path)) { /* ... */ }   // tự close() kể cả khi có exception
   ```

Mục 5.4 còn hai nguồn hay gặp trên production là metric gắn tag theo ID và hàng đợi executor không giới hạn; về bản chất chúng là biến thể của nguồn 1. Biết trước danh sách này giúp bạn đoán nhanh khi đọc Path to GC Roots ở bước 5 bên dưới.

> 💡 **Liên hệ .NET**: danh sách này gần như trùng với .NET: event handler không `-=` (nguồn 2), static collection (nguồn 1), `IDisposable` không `Dispose` (nguồn 6). Nguồn 5 tương ứng với `AssemblyLoadContext` không unload được vì còn reference.

**Bước 0: đọc message để biết vùng nào cạn.** `OutOfMemoryError` không phải chỉ có một loại. Phần message phía sau cho biết vùng nhớ nào đã cạn, và mỗi loại dẫn tới một hướng điều tra khác. Có **sáu message hay gặp**, ứng với bốn nơi có thể cạn: heap (`Java heap space`, `GC overhead limit exceeded`, và `Requested array size exceeds VM limit`, loại này không phải hết chỗ mà là xin một mảng lớn quá mức JVM cho phép), Metaspace (`Metaspace`), direct memory (`Direct buffer memory`) và tài nguyên hệ điều hành (`unable to create native thread`). Ngoài ra còn trường hợp thứ bảy: process bị kernel giết mà không có message nào. Bảng dưới đi từng loại; các message là output thật từ `HeapOomDemo`:

| Message | Vùng cạn | Nguyên nhân hay gặp | Hướng điều tra |
|---|---|---|---|
| `Java heap space` | Heap | Leak; load cả bảng dữ liệu vào bộ nhớ; heap quá nhỏ | Heap dump + MAT (các bước dưới) |
| `GC overhead limit exceeded` | Heap | JVM dành hơn 98% thời gian cho GC mà thu hồi được dưới 2% heap. Cơ chế này được hiện thực cho Parallel GC; với G1 thường gặp thẳng `Java heap space` | Như trên; tắt kiểm tra này chỉ là che giấu vấn đề |
| `Requested array size exceeds VM limit` | Không phải hết chỗ | Xin một mảng gần `Integer.MAX_VALUE` phần tử | Xem code tính kích thước mảng |
| `Metaspace` | Metaspace | Classloader leak sau redeploy; sinh class động liên tục (proxy, compile script mỗi request) | `jcmd <pid> VM.classloader_stats`, `-Xlog:class+load` |
| `Cannot reserve 1048576 bytes of direct buffer memory (allocated: 16777216, limit: 16777216)` | Direct memory | Netty/NIO/WebClient giữ buffer, vượt `-XX:MaxDirectMemorySize` | NMT, metric buffer pool |
| `unable to create native thread` | Hệ điều hành | Thread leak; chạm giới hạn `ulimit -u` hoặc giới hạn số process (pids) của container | Thread dump, đếm thread theo tên |
| Không có OOM, pod chết với **exit 137** | Toàn process | Kernel giết process (OOMKill) vì RSS vượt memory limit | Mục 9 (NMT) |

Message direct buffer đáng đọc kỹ: JVM xin thêm 1.048.576 byte (1MB) nhưng đã dùng 16.777.216 byte (16MB), đúng bằng giới hạn, nên không cấp được nữa.

**Bước 1: xác nhận có leak thật.** Đồ thị heap **tổng** của mọi ứng dụng Java đều có dạng răng cưa: tăng dần khi cấp phát, tụt xuống khi GC chạy. Điều đó hoàn toàn bình thường. Cái cần nhìn là **đáy răng cưa**, tức lượng heap ngay sau mỗi lần GC, vì đó là lượng dữ liệu thật sự còn sống. Ứng dụng khỏe thì đáy nằm ngang. Ứng dụng leak thì đáy đi lên, như output ở trên. Có ba nguồn lấy số liệu này:

- Con số sau mũi tên trong GC log, ví dụ `164M->17M` thì đáy là 17MB.
- Metric `jvm.memory.used` đo ngay sau GC.
- Lệnh `jstat -gcutil <pid> 1000`, in số liệu mỗi giây. Cột `O` là phần trăm Old đang dùng, cột `FGC` là số lần Full GC. Nếu `O` sau mỗi lần GC lớn tiến dần tới 100% trong khi `FGC` tăng liên tục, ứng dụng sắp OOM.

**Bước 2: dùng histogram để biết "cái gì" đang nhiều.** Lệnh `jcmd <pid> GC.class_histogram` đếm số instance và tổng số byte của từng class trong heap. Nó chạy một Full GC trước khi đếm, để chỉ đếm object còn sống. Dưới đây là output thật của một chương trình giữ 200.000 `OrderSnapshot` trong một `static Map AUDIT_CACHE`, loại map được tạo "tạm để tra cứu" rồi không bao giờ xóa:

```
 num     #instances         #bytes  class name (module)
-------------------------------------------------------
   1:        219055       25051648  [B (java.base@26.0.2)
   2:        206107        6595424  java.util.HashMap$Node (java.base@26.0.2)
   3:        200000        6400000  LeakHisto$OrderSnapshot
   4:        200128        4803072  java.lang.Long (java.base@26.0.2)
   5:           361        2166480  [Ljava.util.HashMap$Node; (java.base@26.0.2)
```

Các cột lần lượt là thứ hạng (xếp theo tổng byte giảm dần), số instance, tổng số byte, và tên class. Tên class dùng ký hiệu nội bộ của JVM: `[B` là `byte[]`, còn `[Ljava.util.HashMap$Node;` là mảng `HashMap$Node[]`, chính là mảng bảng băm bên trong `HashMap`.

Đọc bảng này: có đúng 200.000 `OrderSnapshot`, đi kèm khoảng 200.000 `HashMap$Node`, khoảng 200.000 `Long` và khoảng 200.000 `byte[]`. `Long` ở đây là key của map. Chúng là object riêng chứ không dùng chung, vì `Long.valueOf` chỉ cache sẵn các giá trị từ -128 tới 127. Mẫu hình "một class nghiệp vụ + `Node` + key, với số lượng bằng nhau" gần như chắc chắn chỉ ra một `Map` lớn.

Histogram cho biết **cái gì** đang nhiều, nhưng chưa cho biết **ai** đang giữ chúng. Một mẹo hữu ích: lấy hai histogram cách nhau vài giờ rồi so; class nào tăng đều là nghi phạm.

**Bước 3: lấy heap dump.** Heap dump là bản chụp toàn bộ heap ra file, gồm mọi object và mọi reference giữa chúng. Có hai cách lấy:

- Lấy chủ động: `jcmd <pid> GC.heap_dump /dumps/heap.hprof`. Mặc định lệnh này chỉ lấy object còn sống, nên cũng chạy một Full GC trước.
- Lấy tự động khi OOM xảy ra, bằng cờ `-XX:+HeapDumpOnOutOfMemoryError -XX:HeapDumpPath=/dumps`.

Output thật khi chạy `HeapOomDemo heap` với `-Xmx32m` và cờ tự động:

```
java.lang.OutOfMemoryError: Java heap space
Dumping heap to .../oom.hprof ...
Heap dump file created [35809507 bytes in 0.029 secs]
```

File dump có kích thước xấp xỉ lượng heap đang dùng: 36MB cho heap 32MB. Với heap 8GB, việc dump làm ứng dụng dừng từ vài giây đến vài chục giây, và cần khoảng 8GB đĩa.

**Bước 4: mở dump bằng Eclipse MAT và đọc Dominator Tree.** Eclipse MAT (Memory Analyzer Tool) là công cụ phổ biến nhất để phân tích heap dump. Để đọc được nó, bạn phải phân biệt chính xác hai khái niệm:

- **Shallow size** là bộ nhớ của riêng object đó, không tính các object nó trỏ tới. Object `HashMap` `AUDIT_CACHE` chỉ có shallow size 48 byte.
- **Retained size** là tổng bộ nhớ **sẽ được giải phóng nếu object này bị thu hồi**, tức gồm chính nó và mọi object chỉ tới được thông qua nó. Liên quan là khái niệm **dominate**: object X dominate object Y nếu mọi đường từ GC root tới Y đều phải đi qua X. Retained size của X chính là tổng kích thước những object mà X dominate.

Tính thử retained size của `AUDIT_CACHE` từ histogram. Mỗi entry gồm `HashMap$Node` 32 byte, `Long` 24 byte, `OrderSnapshot` 32 byte và `byte[100]` 120 byte, cộng lại là **208 byte**. Nhân với 200.000 entry được **41,6MB**. Cộng thêm mảng bảng băm: 200.000 entry với load factor 0,75 cần capacity 262.144 ô, mỗi ô 4 byte, khoảng 1MB. Tổng khoảng **42,6MB**, trong khi shallow size chỉ 48 byte.

Có một chi tiết tinh tế: chuỗi `"VNM"` mà mọi snapshot cùng trỏ tới **không** được tính vào retained size. Lý do là string pool cũng đang giữ chuỗi này, tức có một đường khác tới nó không đi qua map, nên thu hồi map cũng không giải phóng được nó.

**Dominator Tree** là màn hình xếp các object theo retained size giảm dần. Vì vậy `HashMap` này sẽ đứng đầu, chỉ thẳng vào thủ phạm.

**Bước 5: Path to GC Roots — ai đang giữ object này?** Biết thủ phạm rồi, ta cần biết vì sao nó không được thu hồi. Trong MAT, chuột phải object nghi ngờ, chọn "Path To GC Roots", và chọn **loại trừ weak/soft reference** (vì hai loại này không ngăn GC thu hồi object, giữ chúng lại chỉ làm rối kết quả). MAT sẽ in chuỗi reference đi từ root xuống object. Với bài toán 5.1, một `TradingSession` bị giữ bởi **hai** đường:

```
class MemoryLeakDemo  (static field SESSION_CACHE)                ← GC root: static field
  └─ java.util.HashMap  → table → HashMap$Node → value
       └─ MemoryLeakDemo$TradingSession                            (retained ~100KB)

class MemoryLeakDemo$PriceFeed  (static field INSTANCE)           ← GC root: static field
  └─ PriceFeed → listeners (ArrayList) → elementData (Object[])
       └─ lambda (class ẩn sinh cho price -> buffer[0] = ...) → field bắt được "this"
            └─ MemoryLeakDemo$TradingSession
```

Đọc hai đường này:

- **Đường thứ nhất** đi từ static field `SESSION_CACHE`, qua mảng bảng băm bên trong `HashMap` và một entry của nó, tới session. Đây là lỗi quên `remove`.
- **Đường thứ hai** đi từ static field `INSTANCE` của `PriceFeed`, qua danh sách listener (một `ArrayList`, bên trong là một mảng thường), tới object lambda. Compiler sinh cho lambda một class ẩn, và class đó có một field giữ session mà lambda đã "bắt" được. Đây là lỗi quên `unsubscribe`.

Trong MAT bạn sẽ thấy tên field nội bộ của `HashMap`, `ArrayList` trên đường đi (như trong sơ đồ). Không cần thuộc chúng; chỉ cần nhận ra đâu là **root**, đâu là **collection**, đâu là **object bị giữ**.

Đây là lý do sửa một chỗ chưa đủ. Nếu chỉ `remove` khỏi cache, session vẫn bị giữ qua lambda listener. Phải gỡ **mọi** đường thì object mới thành rác.

**Bước 6: sửa và xác minh.** Sửa ngay ở nguồn: thêm `remove`, thêm `unsubscribe`, hoặc thay map bằng cache có giới hạn. Deploy xong, theo dõi đường heap sau GC trong vài giờ hoặc vài ngày; nó phải nằm ngang. Chưa xác minh thì chưa thể coi là xong.

### 5.3. Vì sao thiết kế như vậy — trade-off

- **Vì sao GC không tự "đoán" được object nào không còn cần?** Vì "còn cần" là ý định của lập trình viên, thứ GC không quan sát được. Tiêu chí khách quan duy nhất GC có là reachability. Do đó mọi leak trong Java đều là một reference còn sót lại, và các công cụ chẩn đoán đều xoay quanh việc tìm ra reference đó.
- **Heap dump cho thông tin đầy đủ nhưng giá đắt.** Dump chứa mọi object và reference nên trả lời được câu "ai giữ". Nhưng nó gây dừng ứng dụng lâu, file lớn, và **chứa dữ liệu nhạy cảm** như mật khẩu, token, dữ liệu khách hàng. Histogram rẻ hơn nhiều nhưng chỉ đếm được số lượng. JFR, với event Old Object Sample, có thể chỉ ra các object sống lâu đáng ngờ với overhead thấp, dùng được khi không thể dump. Cách chọn tùy mức độ: lấy histogram trước, chỉ dump khi cần chứng cứ.
- **Dùng `ExitOnOutOfMemoryError` thay vì catch OOM.** Khi OOM xảy ra, bất kỳ thread nào cũng có thể chết giữa chừng: lock chưa kịp nhả, cấu trúc dữ liệu cập nhật dở, thread pool mất worker. Chạy tiếp trong trạng thái đó nguy hiểm hơn là dừng hẳn. Trong Kubernetes, hãy cho process thoát để orchestrator khởi động lại sạch sẽ, kèm heap dump đã được ghi trước đó.
- **Cache bằng `SoftReference` không phải lời giải.** JVM dọn soft reference hàng loạt khi thiếu bộ nhớ, nghĩa là đúng lúc tải cao nhất thì cache biến mất và mọi request đổ dồn xuống DB. Hãy dùng cache có giới hạn kích thước và thời gian sống (TTL) rõ ràng, ví dụ Caffeine.

### 5.4. Khi chạy thật (production): lỗi hay gặp, triệu chứng, cách phát hiện, cách sửa

**Sự cố 1: ThreadLocal trên thread pool vừa leak vừa lộ dữ liệu.** Tình huống: một filter gọi `UserContext.set(user)` để lưu user hiện tại vào `ThreadLocal`, nhưng không xóa khi request xong. Giá trị của ThreadLocal thực ra được lưu trong `ThreadLocalMap` thuộc về **chính object `Thread`**, mà thread của Tomcat thì sống suốt đời ứng dụng. Hậu quả là kép. Thứ nhất, object không bao giờ được thu hồi. Thứ hai, request sau chạy trên cùng thread sẽ **thấy user của request trước**, tức là lỗi bảo mật. Path to GC Roots trong MAT sẽ dẫn tới chuỗi `Thread` → bảng ThreadLocal của thread → entry → value. Cách sửa là luôn xóa trong `finally`:

```java
try {
    UserContext.set(user);
    chain.doFilter(req, res);
} finally {
    UserContext.clear(); // gọi ThreadLocal.remove(); bắt buộc vì thread được tái sử dụng
}
```

Còn một hậu quả tệ hơn khi chạy trên app server. Nếu value thuộc một class của webapp, nó giữ class đó; class giữ **classloader** đã nạp nó; và classloader giữ **mọi class** nó đã nạp. Kết quả là sau mỗi lần redeploy trên Tomcat, cả webapp cũ nằm lại trong bộ nhớ, và Metaspace tăng dần tới `OutOfMemoryError: Metaspace`. MAT sẽ cho thấy một classloader của webapp cũ giữ hàng trăm MB.

> 📎 **Để tra mã nguồn (không cần thuộc):** trong MAT, chuỗi ThreadLocal hiện là `Thread.threadLocals` → `ThreadLocalMap$Entry` → `value`; classloader của webapp trong Tomcat là `ParallelWebappClassLoader`.

**Sự cố 2: metric có tag với quá nhiều giá trị khác nhau.** Tình huống: code ghi `meterRegistry.counter("order.placed", "userId", userId).increment()`. Mỗi `userId` mới tạo ra một meter mới, và registry giữ nó mãi mãi. Số giá trị khác nhau của một tag gọi là **cardinality**; tag `userId` có cardinality bằng số user, tức gần như không giới hạn. Histogram sẽ cho thấy hàng triệu object của Micrometer (`Meter.Id`, `Tags`). Cách sửa: chỉ dùng tag có tập giá trị hữu hạn (trạng thái, loại lệnh), không bao giờ dùng ID.

**Sự cố 3: hàng đợi không giới hạn.** `Executors.newFixedThreadPool(10)` dùng bên trong một `LinkedBlockingQueue` **không giới hạn** kích thước. Khi hệ thống phía sau chậm, task dồn lại trong hàng đợi, mỗi task giữ payload của nó, và heap tăng tới OOM. Histogram sẽ thấy hàng triệu `LinkedBlockingQueue$Node` và `FutureTask`. Cách sửa: tự tạo `ThreadPoolExecutor` với hàng đợi có giới hạn và chính sách từ chối (`CallerRunsPolicy` bắt thread gọi tự chạy task, hoặc trả lỗi). Như vậy áp lực được đẩy ngược về phía gọi thay vì bị nuốt vào bộ nhớ.

Cấu hình dưới đây nên có sẵn **trước khi** sự cố xảy ra, để khi OOM thì đã có đủ bằng chứng:

```bash
java -XX:MaxRAMPercentage=75.0 \
     -XX:+HeapDumpOnOutOfMemoryError -XX:HeapDumpPath=/dumps \
     -XX:+ExitOnOutOfMemoryError \
     -XX:MaxMetaspaceSize=256m \
     -Xlog:gc*:file=/logs/gc.log:time,uptime,level,tags:filecount=5,filesize=20m \
     -jar app.jar
```

Từng dòng: heap bằng 75% RAM container (mục 9); tự ghi heap dump vào `/dumps` khi OOM; thoát process ngay sau OOM; chặn Metaspace ở 256MB để classloader leak lộ ra sớm; ghi GC log ra file, xoay vòng 5 file mỗi file 20MB. Lưu ý `/dumps` phải là volume bền vững, vì pod restart xong thì thư mục tạm biến mất cùng với dump, và volume phải đủ chỗ chứa dump.

### 5.5. Chuỗi follow-up interviewer hay hỏi tiếp

**Hỏi: Định nghĩa memory leak trong Java?**
Đáp: Đó là object không còn cần cho logic nhưng **vẫn reachable** từ một GC root, nên GC không được phép thu hồi. Khác với C/C++, nơi leak là quên gọi `free`, trong Java leak luôn là một reference còn sót lại. Nguồn thường gặp là static collection, cache không giới hạn, listener chưa hủy đăng ký, ThreadLocal chưa remove, hoặc classloader bị giữ.

**Hỏi: Làm sao phân biệt leak với "ứng dụng cần nhiều bộ nhớ"?**
Đáp: Nhìn heap **sau GC** theo thời gian dưới tải ổn định. Nếu là leak, đáy tăng đều và không có trần. Nếu ứng dụng chỉ cần nhiều bộ nhớ, đáy cao nhưng đi ngang. Với trường hợp thứ hai, tăng heap hoặc giảm dữ liệu giữ trong bộ nhớ là hợp lý. Với trường hợp đầu, tăng heap chỉ làm OOM đến muộn hơn.

**Hỏi: Shallow size khác retained size thế nào? Vì sao Dominator Tree hữu ích hơn Histogram?**
Đáp: Shallow là kích thước của riêng object; retained là lượng bộ nhớ được giải phóng nếu object đó bị thu hồi, gồm mọi thứ chỉ tới được qua nó. Histogram gom theo class, nên bạn thấy "400.000 `byte[]` chiếm 40MB" nhưng không biết chúng thuộc về ai. Dominator Tree gom theo **người giữ**: một `HashMap` có shallow 48 byte nhưng retained 42MB sẽ đứng đầu danh sách, chỉ thẳng vào thủ phạm.

**Hỏi: Pod bị OOMKill nên `HeapDumpOnOutOfMemoryError` không có tác dụng. Làm sao lấy bằng chứng?**
Đáp: Kernel giết process bằng SIGKILL nên JVM không kịp làm gì, và trường hợp này thường là vấn đề **ngoài heap** (mục 9) chứ không phải trong heap. Cách lấy bằng chứng: bật NMT và gọi `jcmd VM.native_memory summary` định kỳ trước khi process chết; theo dõi metric RSS của container so với heap. Nếu nghi heap leak thì lấy dump chủ động khi heap sau GC vượt một ngưỡng (bằng job hoặc bằng tay), trên một instance đã được rút khỏi load balancer.

**Hỏi: Heap dump trên production cần lưu ý gì?**
Đáp: Có bốn điều. Dump gây dừng ứng dụng, heap lớn có thể hàng chục giây, nên rút instance khỏi load balancer trước. Cần dung lượng đĩa bằng lượng heap đang dùng; từ Java 15 có thể nén bằng `jcmd <pid> GC.heap_dump -gz=1 ...`. File chứa dữ liệu nhạy cảm nên phải xử lý theo chính sách bảo mật, không tải lên công cụ online. MAT cần nhiều RAM để mở dump lớn, chỉnh bằng `-Xmx` trong `MemoryAnalyzer.ini`. Ngoài ra, `GC.heap_dump` mặc định chỉ lấy object sống (có Full GC trước); thêm `-all` nếu muốn lấy cả object không còn reachable.

**Hỏi: `OutOfMemoryError: Metaspace` thì bạn làm gì?**
Đáp: Tôi kiểm tra số class và classloader. `jcmd <pid> VM.classloader_stats` cho biết loader nào đang giữ nhiều class. `jstat -class <pid>` cho số class được nạp và gỡ theo thời gian. `-Xlog:class+load` cho biết class nào đang bị nạp liên tục. Có hai nguyên nhân chính. Một là classloader leak sau redeploy: tìm trong heap dump reference từ bên ngoài đang giữ loader cũ. Hai là sinh class động liên tục, ví dụ tạo proxy CGLIB/ByteBuddy mới hoặc compile script ở mỗi request. Tôi đặt `MaxMetaspaceSize` để lỗi lộ ra sớm, thay vì âm thầm ăn dần RAM của container.

**Hỏi: Có nên catch `OutOfMemoryError`?**
Đáp: Gần như không bao giờ. OOM có thể xảy ra ở bất kỳ thread nào, giữa bất kỳ thao tác nào, và để lại trạng thái hỏng. Ngoại lệ hợp lý duy nhất là một thao tác **tự cô lập** xin một mảng cực lớn, ví dụ thử load một ảnh lớn, và có sẵn đường lui rõ ràng. Còn lại thì để process chết với `ExitOnOutOfMemoryError`, có heap dump, và để orchestrator khởi động lại.

### 5.6. Trả lời mẫu

**Bản 30 giây.** "Leak trong Java là object không còn dùng nhưng vẫn reachable từ một GC root. Gặp OOM, tôi đọc message để biết vùng nào cạn, rồi xác nhận có leak bằng cách xem heap sau GC có tăng dần không. Sau đó tôi lấy heap dump, mở bằng MAT, xem Dominator Tree để tìm object có retained size lớn nhất, rồi dùng Path to GC Roots để biết ai đang giữ nó. Sửa xong, tôi xác minh rằng heap sau GC đã đi ngang."

**Bản 2 phút.** "Message của OOM cho tôi hướng điều tra. Java heap space thì phân tích heap. Metaspace thường là classloader leak hoặc sinh class động. Direct buffer memory thường do Netty hay NIO. Unable to create native thread là thread leak hoặc chạm giới hạn của hệ điều hành. Còn pod chết với exit 137 mà không có OOM là kernel giết process vì tổng bộ nhớ vượt limit.

Với heap, tôi xác nhận leak bằng đáy răng cưa, tức heap sau GC, tăng đều theo thời gian. Rồi tôi lấy histogram vài lần để xem class nào tăng; ví dụ 200 nghìn record đi kèm đúng 200 nghìn HashMap Node và 200 nghìn Long là dấu hiệu của một map lớn. Mở heap dump bằng MAT, Dominator Tree cho thấy một HashMap có shallow 48 byte nhưng retained hơn 40MB. Path to GC Roots, loại trừ weak và soft reference, cho thấy nó bị giữ bởi một static field. Cần kiểm tra mọi đường giữ: ví dụ một session vừa nằm trong cache, vừa bị lambda listener bắt this, thì phải gỡ cả hai.

Các nguồn leak tôi gặp nhiều nhất là cache không giới hạn, ThreadLocal không remove trên thread pool (vừa leak vừa lộ dữ liệu giữa các request), metric gắn tag theo userId, và hàng đợi executor không giới hạn. Trên production tôi luôn bật HeapDumpOnOutOfMemoryError ghi ra volume, ExitOnOutOfMemoryError và GC log, và không bao giờ catch OOM."

▶ Chạy thử: `java -Xmx128m -cp 02-jvm/examples/target/classes com.tutorial.jvm.memory.MemoryLeakDemo leak` — heap sau GC tăng 10MB mỗi đợt; chạy lại với tham số `fix` để thấy nó nằm ngang. `java -Xmx32m -XX:+HeapDumpOnOutOfMemoryError -XX:HeapDumpPath=oom.hprof -cp 02-jvm/examples/target/classes com.tutorial.jvm.memory.HeapOomDemo heap` — tái hiện `Java heap space` và có file dump để mở bằng MAT; thử thêm tham số `array`, hoặc `direct` (với `-XX:MaxDirectMemorySize=16m`) để thấy các message khác.

📖 Bản full: [Phần 9](../02-jvm/01-jvm-memory-gc.md#phần-9-memory-leak-trong-java), [Phần 10 của file 01](../02-jvm/01-jvm-memory-gc.md#phần-10-các-loại-outofmemoryerror) và [Phần 11 của file 02 (heap dump)](../02-jvm/02-classloading-jit-tuning.md#phần-11-phân-tích-heap-dump)

---

## 6. CPU 100% và ứng dụng treo: đọc thread dump từng bước

**Interviewer muốn kiểm tra gì.** Đây là câu tình huống kinh điển: "service đang ăn 100% CPU, bạn làm gì?" hoặc "service không phản hồi nhưng CPU thấp, bạn làm gì?". Interviewer muốn thấy một **quy trình**, không phải một danh sách công cụ: thu thập bằng chứng trước khi restart, tìm đúng thread đang nóng, đọc stack trace, phân biệt thread GC với thread ứng dụng, hiểu đúng các trạng thái `RUNNABLE`/`BLOCKED`/`WAITING`, và biết vì sao phải lấy nhiều thread dump chứ không phải một.

### 6.1. Bài toán cụ thể

Chiều thứ Sáu, dashboard báo một instance của service thanh toán ăn CPU cao liên tục. Cùng lúc, API xuất báo cáo bị treo: request chờ mãi không trả về, dù CPU của phần này lại thấp. Hai hiện tượng được mô phỏng bằng hai chương trình dưới đây, và các thread dump trong mục này lấy từ việc chạy thật chúng:

```java
// (A) Job đối soát "khử trùng lặp" mã lệnh bằng List.contains: O(n²) với 400.000 phần tử
static List<String> dedup(List<String> ids) {
    List<String> out = new ArrayList<>();
    for (String id : ids) if (!out.contains(id)) out.add(id);   // mỗi contains quét tuyến tính
    return out;
}
// chạy trên thread tên "settlement-job"

// (B) Xuất báo cáo: giữ lock chung trong lúc "gọi DB" chậm
static final Object REPORT_LOCK = new Object();
static void buildReport() {
    synchronized (REPORT_LOCK) {
        Thread.sleep(60_000);          // giả lập truy vấn DB 60 giây
    }
}
// 3 thread "order-worker-*" cùng gọi buildReport
```

Chương trình (A) gây CPU cao: với mỗi phần tử, `contains` duyệt lại toàn bộ danh sách `out`, nên 400.000 phần tử thành khoảng 400.000² / 2 phép so sánh. Chương trình (B) gây treo: một thread giữ khóa 60 giây, các thread còn lại xếp hàng chờ.

Restart thì hết ngay, nhưng tuần sau lại bị. Nếu restart trước khi lấy thread dump, bạn mất toàn bộ bằng chứng để tìm nguyên nhân.

### 6.2. Bên trong hoạt động thế nào — đi từng bước

Công cụ chính của mục này là **thread dump**: bản chụp tại một thời điểm của mọi thread trong JVM, gồm tên, trạng thái, stack trace và các khóa đang giữ hoặc đang chờ. Ta đi qua quy trình xử lý CPU cao, cách đọc dump của thread nóng, cách đọc dump của tình huống treo, rồi ý nghĩa đúng của các trạng thái thread.

**Cần nhớ:** `top -H`, `jcmd <pid> Thread.print`, trường `nid`, 6 trạng thái của `Thread.State` (nhất là `RUNNABLE` / `BLOCKED` / `WAITING`), async-profiler (flame graph).

**Quy trình CPU cao, từng lệnh.** Mục tiêu là đi từ "process này ăn CPU" xuống "thread nào, đang chạy dòng code nào":

```bash
# 1. Process nào? Có phải CPU throttling của container không? (mục 9)
top                                  # hoặc: jcmd   (liệt kê các process Java)
# 2. Thread nào trong process đang nóng? (Linux)
top -H -p <pid>                      # -H: hiện từng thread; cột PID ở đây là thread id (TID) thập phân, ví dụ 18916
# 3. Đổi TID sang hex nếu thread dump của bạn in nid dạng hex
printf '%x\n' 18916                  # → 49e4
# 4. Lấy 3 thread dump cách nhau ~5 giây
for i in 1 2 3; do jcmd <pid> Thread.print -l > td-$i.txt; sleep 5; done
# 5. Tìm thread theo nid
grep -A 20 'nid=0x49e4' td-1.txt     # hoặc 'nid=18916' nếu dump in thập phân
```

Ý tưởng của quy trình: `top -H` cho biết id của thread đang nóng theo cách hệ điều hành đánh số. Thread dump của JVM cũng in id hệ điều hành đó trong trường `nid` (native id). Khớp hai con số là tìm được thread nóng trong dump. Cờ `-l` của `Thread.print` in thêm thông tin về các khóa kiểu `java.util.concurrent` mà thread đang giữ.

⚠️ **Định dạng `nid` phụ thuộc phiên bản.** JDK 8, 11, 17 in `nid=0x49e4` ở dạng hex, nên phải đổi TID sang hex như bước 3. Dump trên JDK mới (dump thật dưới đây từ JDK 26) in thêm `[18916]` ngay sau số thứ tự thread, và in `nid=18916` ở dạng **thập phân**, khớp thẳng với `top -H`. Cách đơn giản nhất là nhìn dump thật của bạn: có `0x` thì đổi sang hex, không có thì so trực tiếp.

**Đọc dump của thread nóng.** Dưới đây là cùng một thread trong hai lần dump cách nhau khoảng 5 giây:

```
"settlement-job" #40 [18916] daemon prio=5 os_prio=0 cpu=7250.00ms elapsed=8.22s tid=0x000001fc897f8420 nid=18916 runnable  [0x0000000cc30fe000]
   java.lang.Thread.State: RUNNABLE
	at java.util.ArrayList.indexOfRange(java.base@26.0.2/ArrayList.java:299)
	at java.util.ArrayList.indexOf(java.base@26.0.2/ArrayList.java:287)
	at java.util.ArrayList.contains(java.base@26.0.2/ArrayList.java:276)
	at CpuHot.dedup(CpuHot.java:6)
	at CpuHot.lambda$main$0(CpuHot.java:12)

"settlement-job" #40 [18916] daemon prio=5 os_prio=0 cpu=11093.75ms elapsed=13.49s tid=0x000001fc897f8420 nid=18916 runnable  [0x0000000cc30fe000]
   java.lang.Thread.State: RUNNABLE
	at java.util.ArrayList.indexOfRange(java.base@26.0.2/ArrayList.java:299)
	...
	at CpuHot.dedup(CpuHot.java:6)
```

Dòng đầu tiên của mỗi thread là dòng tiêu đề, chứa nhiều trường. Đọc lần lượt từ trái sang phải:

- `"settlement-job"` là tên thread. `#40` là số thứ tự JVM gán cho thread. `[18916]` là id của thread trong hệ điều hành.
- `daemon` nghĩa là thread nền: JVM không chờ nó kết thúc khi thoát. `prio=5` là độ ưu tiên ở mức Java, `os_prio=0` là độ ưu tiên ở mức hệ điều hành.
- `cpu=7250.00ms` là tổng thời gian CPU thread này đã dùng từ lúc sinh ra. `elapsed=8.22s` là thời gian thread đã tồn tại.
- `tid=0x000001fc...` là địa chỉ của thread trong bộ nhớ JVM, ít khi cần. `nid=18916` là native id, chính là con số để khớp với `top -H`.
- `runnable` là mô tả ngắn trạng thái. Số trong ngoặc vuông cuối dòng là một địa chỉ trên stack của thread, thường không cần đọc.

Dòng thứ hai `java.lang.Thread.State` là trạng thái chính thức theo Java. Các dòng `at ...` phía dưới là stack trace, **dòng trên cùng là chỗ thread đang chạy**, các dòng dưới là những method đã gọi tới nó.

So sánh hai lần dump:

| Phần | Giá trị | Ý nghĩa |
|---|---|---|
| Tên | `settlement-job` | Cho biết thread thuộc job nào. Vì vậy **luôn đặt tên có nghĩa** cho thread pool tự tạo; tên `pool-3-thread-12` thì không ai biết là của ai |
| `cpu=` và `elapsed=` | 7.250ms → 11.093ms CPU, trong khi elapsed 8,22s → 13,49s | Trong 5,27 giây thực, thread tiêu thêm 3,84 giây CPU: gần như một core bận liên tục |
| `java.lang.Thread.State` | `RUNNABLE` ở cả hai dump | Đang chạy thật, khớp với việc `cpu=` tăng |
| Đỉnh stack | `ArrayList.indexOfRange` ← `contains` ← `CpuHot.dedup` dòng 6 | Cùng một vị trí qua nhiều dump: đây là hot spot. Dòng code đầu tiên **của bạn** trong stack (`dedup`) là chỗ cần sửa |

Kết luận: thread đang dành gần hết thời gian để duyệt `ArrayList` trong `contains`. Cách sửa là dùng `LinkedHashSet` (vẫn giữ thứ tự chèn, nhưng `contains` là O(1)), đưa độ phức tạp từ O(n²) về O(n).

**Đọc dump của API báo cáo bị treo.** Tình huống này khác hẳn: CPU thấp, nghĩa là các thread không làm gì cả mà đang **chờ**. Câu hỏi là chờ cái gì. Dump thật, rút gọn:

```
"order-worker-200" #40 [3080] prio=5 os_prio=0 cpu=0.00ms elapsed=7.01s ... nid=3080 waiting on condition
   java.lang.Thread.State: TIMED_WAITING (sleeping)
	at java.lang.Thread.sleep(java.base@26.0.2/Thread.java:582)
	at HotThread.buildReport(HotThread.java:10)
	- locked <0x00000007126b2178> (a java.lang.Object)

"order-worker-500" #41 [14920] prio=5 os_prio=0 cpu=0.00ms elapsed=7.01s ... nid=14920 waiting for monitor entry
   java.lang.Thread.State: BLOCKED (on object monitor)
	at HotThread.buildReport(HotThread.java:10)
	- waiting to lock <0x00000007126b2178> (a java.lang.Object)

"order-worker-600" #42 [41860] ... waiting for monitor entry
   java.lang.Thread.State: BLOCKED (on object monitor)
	at HotThread.buildReport(HotThread.java:10)
	- waiting to lock <0x00000007126b2178> (a java.lang.Object)
```

Điểm mấu chốt là các dòng bắt đầu bằng dấu gạch: `- locked <địa chỉ>` nghĩa là thread **đang giữ** khóa trên object ở địa chỉ đó, còn `- waiting to lock <địa chỉ>` nghĩa là thread **đang chờ** khóa đó. Mỗi object Java dùng trong `synchronized` có một khóa đi kèm gọi là **monitor**, nên trạng thái mới ghi "on object monitor".

Cách đọc theo từng bước:

1. Hai thread `order-worker-500` và `order-worker-600` đều `BLOCKED` và cùng `waiting to lock <0x00000007126b2178>`.
2. Tìm địa chỉ đó trong dump: thread `order-worker-200` đang `locked <0x00000007126b2178>`.
3. Thread giữ khóa đang làm gì? Đỉnh stack của nó là `Thread.sleep`. Ngoài đời, chỗ này thường là `socketRead` đang chờ DB trả lời.
4. `cpu=0.00ms` ở mọi thread khẳng định đây là **chờ**, không phải tính toán.

Kết luận: đây là **lock contention** (tranh chấp khóa), do làm I/O chậm ngay bên trong khối `synchronized`. Cách sửa: không giữ lock trong lúc gọi I/O. Nếu cần giới hạn số request đồng thời, dùng `Semaphore` có timeout, hoặc cache lại kết quả báo cáo.

**Thread trong Java có đúng 6 trạng thái, là 6 giá trị của enum `Thread.State`.** Dòng `java.lang.Thread.State:` trong dump luôn là một trong sáu giá trị này, nên đây là danh sách cần thuộc:

1. **`NEW`**: đã tạo object `Thread` nhưng chưa gọi `start()`.
2. **`RUNNABLE`**: đang chạy hoặc sẵn sàng chạy (kể cả đang chờ I/O ở tầng native, xem bẫy bên dưới).
3. **`BLOCKED`**: đang chờ để vào một khối `synchronized` mà thread khác đang giữ.
4. **`WAITING`**: chờ không thời hạn cho tới khi thread khác đánh thức: `wait()`, `join()`, `LockSupport.park()`.
5. **`TIMED_WAITING`**: chờ có thời hạn: `sleep(ms)`, `wait(ms)`, `join(ms)`, `parkNanos`.
6. **`TERMINATED`**: method `run()` đã kết thúc, thread không chạy lại được nữa.

```java
Thread t = new Thread(() -> {
    try { Thread.sleep(1_000); } catch (InterruptedException e) { }
});
System.out.println(t.getState());   // NEW: chưa start
t.start();
Thread.sleep(100);
System.out.println(t.getState());   // TIMED_WAITING: đang trong sleep(1000)
t.join();
System.out.println(t.getState());   // TERMINATED: run() đã xong
```

Đi qua đoạn code: lúc vừa tạo, thread ở `NEW`. Sau `start()` nó chạy thân lambda và gặp ngay `sleep(1000)`, nên 100ms sau main thấy nó ở `TIMED_WAITING`. `join()` làm main chờ tới khi thread kết thúc, lúc đó trạng thái là `TERMINATED`. Trong thread dump trên production, bạn hầu như chỉ gặp bốn trạng thái ở giữa, vì thread `NEW` hay `TERMINATED` không có stack để in.

> 💡 **Liên hệ .NET**: .NET có `ThreadState` với các cờ như `Unstarted`, `Running`, `WaitSleepJoin`, `Stopped`. Khác biệt đáng nhớ: .NET gộp mọi kiểu chờ vào `WaitSleepJoin`, còn Java tách riêng `BLOCKED` (chờ monitor của `synchronized`) khỏi `WAITING`/`TIMED_WAITING`, và chính sự tách này giúp đọc dump nhanh hơn.

**Các trạng thái thread, hiểu cho đúng.** Ví dụ trên cho thấy trạng thái thread là manh mối quan trọng, nhưng có một cái bẫy với `RUNNABLE`. Javadoc của `Thread.State` trong mã nguồn JDK ghi:

> *"A thread in the runnable state is executing in the Java virtual machine but it may be waiting for other resources from the operating system such as processor."*

Nghĩa là: thread ở trạng thái runnable đang chạy trong JVM, nhưng có thể đang chờ tài nguyên của hệ điều hành, ví dụ chờ CPU. Nói cách khác, JVM không phân biệt "đang tính toán" với "đang chờ hệ điều hành". Một thread đang chờ dữ liệu từ socket, ở tầng JVM, vẫn là `RUNNABLE`. Bảng dưới tóm tắt bốn trạng thái hay gặp:

| Trạng thái | Khi nào | Bẫy |
|---|---|---|
| `RUNNABLE` | Đang chạy, sẵn sàng chạy, **hoặc đang chờ I/O ở tầng native** | Thread `RUNNABLE` tại `socketRead0`/`SocketDispatcher.read` thực chất đang **chờ mạng**, không dùng CPU. Đối chiếu với `cpu=` |
| `BLOCKED` | Chờ vào khối `synchronized` mà thread khác đang giữ | Đi kèm dòng `waiting to lock <0x...>` |
| `WAITING` | Chờ không giới hạn thời gian: `Object.wait()`, `join()`, `LockSupport.park()` | Thread chờ `ReentrantLock` ở trạng thái **WAITING (parking)**, không phải BLOCKED, vì `ReentrantLock` được xây trên `park` |
| `TIMED_WAITING` | Chờ có thời hạn: `sleep`, `wait(timeout)`, `parkNanos`, `poll(timeout)` | Worker rảnh của thread pool thường ở trạng thái này, hoặc WAITING tại `LinkedBlockingQueue.take`. Đây là bình thường |

**Deadlock thì dễ nhất, vì JVM tự phát hiện.** Lệnh `jcmd <pid> Thread.print` tự phát hiện deadlock, cả với `synchronized` lẫn `ReentrantLock`, và in kết quả ở cuối dump:

```
Found one Java-level deadlock:
=============================
"transfer-B-to-A":
  waiting to lock monitor 0x00007f..., (object 0x000000071a, a ...Account),
  which is held by "transfer-A-to-B"
"transfer-A-to-B":
  waiting to lock monitor 0x00007f..., (object 0x000000071b, a ...Account),
  which is held by "transfer-B-to-A"
```

Đọc như một vòng tròn: thread `transfer-B-to-A` đang chờ khóa trên object `0x...71a`, khóa đó do `transfer-A-to-B` giữ; còn `transfer-A-to-B` lại đang chờ khóa trên object `0x...71b`, do `transfer-B-to-A` giữ. Hai bên chờ nhau mãi mãi. Đây là deadlock chuyển tiền kinh điển trong `DeadlockThreadDumpDemo`: thread 1 khóa tài khoản A rồi chờ B, thread 2 khóa B rồi chờ A. Cách sửa là đặt một thứ tự khóa chung cho mọi thread (ví dụ luôn khóa tài khoản có id nhỏ trước), hoặc dùng `tryLock(timeout)` để không chờ vô hạn.

### 6.3. Vì sao thiết kế như vậy — trade-off

- **Vì sao phải lấy nhiều dump?** Một dump chỉ là một ảnh chụp. Một thread tình cờ đang ở `socketRead` hay `HashMap.get` trong một ảnh là chuyện bình thường. Chỉ thread **đứng cùng một chỗ qua 3–5 dump** (hoặc ở cùng vùng code trong khi `cpu=` tăng đều) mới là vấn đề. Cái giá: mỗi lần dump, JVM phải đưa mọi thread về safepoint (mục 2), rất ngắn nhưng không bằng 0.
- **Vì sao không chỉ dùng thread dump để profile CPU?** Thread dump chỉ chụp được thread tại safepoint, nên kết quả bị lệch về những chỗ có safepoint poll. Hiện tượng này gọi là **safepoint bias**. Ngoài ra, vài dump thì quá thưa để thấy bức tranh tổng thể. **async-profiler** lấy mẫu bằng tín hiệu của hệ điều hành nên không bị safepoint bias, và cho ra **flame graph** (biểu đồ cho thấy method nào chiếm bao nhiêu CPU) của toàn JVM chỉ sau 30–60 giây (`asprof -d 30 -f flame.html <pid>`). JFR, với overhead khoảng 1–2%, cũng có method profiling và có thể bật liên tục. Dù vậy thread dump vẫn là công cụ đầu tiên, vì có sẵn trong mọi JDK và trả lời ngay câu "thread nào, đang ở đâu, chờ ai".
- **`jcmd` thay cho `jstack`.** `jcmd` là công cụ "tất cả trong một": thread dump, heap dump, xem cờ, điều khiển JFR. Nó được khuyến nghị thay cho `jstack`, `jmap`, `jinfo`. Cả `jcmd` và `jstack` đều kết nối tới JVM qua **Attach API**, dùng một file socket trong thư mục tạm. Vì vậy chúng phải chạy **cùng user và cùng container** với JVM (với Kubernetes là `kubectl exec` vào đúng container). Image JRE tối giản có thể không có `jcmd`. Hãy chuẩn bị sẵn `kubectl debug` với ephemeral container (container tạm gắn vào pod để chẩn đoán), hoặc bật endpoint `/actuator/threaddump` của Spring Boot (nhớ bảo vệ bằng xác thực).

### 6.4. Khi chạy thật (production): lỗi hay gặp, triệu chứng, cách phát hiện, cách sửa

**Sự cố 1: thread nóng lại là thread GC.** Triệu chứng là `top -H` cho thấy các thread tên `GC Thread#0..n` hoặc `G1 Conc#0` chiếm CPU. Kết luận: vấn đề nằm ở **bộ nhớ** (heap gần đầy, GC chạy liên tục, allocation rate cao), không phải ở logic code. Chuyển sang đọc GC log và theo quy trình ở mục 5. Tương tự, thread nóng là `C2 CompilerThread0` (thread của JIT) trong lúc mới khởi động là bình thường; nếu kéo dài thì nghi deoptimization liên tục hoặc code cache đầy (mục 8).

**Sự cố 2: cạn connection pool.** Triệu chứng là API treo nhưng CPU thấp. Dump cho thấy hàng chục thread `http-nio-*-exec-*` ở trạng thái `TIMED_WAITING (parking)` tại `HikariPool.getConnection`, tức đang chờ mượn connection từ pool của HikariCP. Log có dòng `Connection is not available, request timed out after 30000ms`. Câu hỏi tiếp theo là: **ai đang giữ connection?** Tìm các thread có lớp proxy connection của Hikari trong stack. Chúng thường đang `RUNNABLE` trong `socketRead` để chờ DB (query chậm, hoặc bị lock ở DB), hoặc đang gọi HTTP sang service khác **ngay bên trong `@Transactional`**, tức giữ connection DB trong lúc chờ mạng. Cách sửa: đưa lời gọi ra ngoài khỏi transaction, sửa query chậm, và cấu hình `leakDetectionThreshold` của Hikari để nó log ra chỗ nào mượn connection quá lâu.

> 📎 **Để tra mã nguồn (không cần thuộc):** dòng ngay dưới `HikariPool.getConnection` trong stack của thread đang chờ là `ConcurrentBag.borrow`; lớp proxy connection để `grep` tìm người đang giữ là `HikariProxyConnection`.

**Sự cố 3: hệ thống phía sau chậm, thiếu timeout, lỗi lan dây chuyền.** Triệu chứng là mọi request thread đều `RUNNABLE` tại `socketRead`/`SocketDispatcher.read` của HTTP client, số thread bận bằng mức tối đa, và service này chậm kéo theo các service gọi nó. Hiện tượng lan dây chuyền này gọi là **cascading failure**. Nguyên nhân: `RestTemplate`/`HttpURLConnection` mặc định không có timeout, nên một hệ thống phía sau bị treo sẽ giữ thread mãi. Cách sửa: đặt connect timeout và read timeout cho **mọi** lời gọi ra ngoài; thêm **circuit breaker** (tạm ngừng gọi khi phía sau lỗi nhiều) và **bulkhead** (giới hạn số thread dành cho từng hệ thống phía sau, để một chỗ hỏng không kéo sập tất cả).

> ⚠️ **ReDoS** (regex chạy rất lâu vì phải thử lại quá nhiều cách khớp, gọi là backtracking) là nguyên nhân CPU 100% hay được nhắc tới. Engine regex của Java từ bản 9 đã tối ưu được các mẫu kinh điển như `^(a+)+$`: trên máy tác giả (JDK 26), mẫu này với input 26 ký tự chạy dưới 1ms. Nhưng không phải mẫu nào cũng được cứu: `(.*a){12}` với input `aaa...!` mất 5ms ở 14 ký tự, 27ms ở 18 ký tự, 161ms ở 22 ký tự, tức tăng rất nhanh theo độ dài. Vì vậy vẫn phải giới hạn độ dài input trước khi match, và tránh lượng từ lồng nhau kiểu `(x+)+`.

### 6.5. Chuỗi follow-up interviewer hay hỏi tiếp

**Hỏi: Vì sao không restart ngay cho nhanh?**
Đáp: Khôi phục dịch vụ là ưu tiên, nhưng restart xóa sạch bằng chứng: thread dump, trạng thái heap, các kết nối đang treo. Lấy 3 thread dump chỉ mất 15 giây. Heap dump thì lấy nếu nghi vấn đề bộ nhớ và chấp nhận được thời gian dừng (rút instance khỏi load balancer trước). Nếu có nhiều instance, tôi rút instance lỗi ra khỏi traffic và giữ nguyên nó để điều tra, rồi mới restart.

**Hỏi: Thread `RUNNABLE` có phải đang tốn CPU không?**
Đáp: Không chắc. `RUNNABLE` bao gồm cả thread đang chờ I/O ở tầng native, như đọc socket. Muốn biết chắc, tôi đối chiếu trường `cpu=` giữa các dump (Java 11+ có in trường này), hoặc dùng `top -H`. Thread đang chờ mạng có `cpu=` gần như không tăng.

**Hỏi: Thread chờ `ReentrantLock` ở trạng thái gì? Deadlock với `ReentrantLock` có được phát hiện không?**
Đáp: Thread đó ở trạng thái `WAITING (parking)`, hoặc `TIMED_WAITING (parking)` nếu dùng `tryLock(timeout)`, kèm dòng `parking to wait for <0x...>` trỏ tới object khóa của `ReentrantLock`. Thông tin thread nào đang giữ khóa nằm ở phần `Locked ownable synchronizers` của thread đó, và phần này chỉ được in khi có cờ `-l`. `jcmd Thread.print` phát hiện deadlock cho cả monitor của `synchronized` lẫn các khóa kiểu `ReentrantLock`. Trong code, có thể dùng `ThreadMXBean.findDeadlockedThreads()` (nói thêm được thì là điểm cộng).

**Hỏi: Deadlock ở DB có hiện trong thread dump như vậy không?**
Đáp: Không. Khi hai transaction khóa các row theo thứ tự ngược nhau, deadlock xảy ra ở DB. Trong JVM, hai thread chỉ đơn giản là `RUNNABLE` trong `socketRead`, chờ DB trả lời. DB tự phát hiện deadlock và rollback một bên; phía Spring nhận `DeadlockLoserDataAccessException` hoặc `CannotAcquireLockException` tùy driver. Muốn thấy deadlock này phải xem log hoặc bảng lock của DB.

**Hỏi: Service treo mà CPU thấp, bạn kiểm tra những gì?**
Đáp: CPU thấp nghĩa là thread đang **chờ** cái gì đó, nên tôi lấy thread dump nhiều lần và gom thread theo chỗ chúng đang chờ. Các khả năng tôi kiểm tra: deadlock (dump có dòng "Found one Java-level deadlock"); chờ connection pool (ai đang giữ connection, có gọi HTTP trong transaction không); chờ hệ thống phía sau mà không có timeout; lock contention (nhiều thread BLOCKED cùng chờ một địa chỉ); thread kẹt trong `<clinit>` (deadlock lúc khởi tạo class, mục 7). Ngoài JVM, tôi xem có hết file descriptor không (`Too many open files`), đĩa đầy làm logger ghi đồng bộ bị kẹt, hay DNS chậm.

**Hỏi: Với virtual thread (Java 21), thread dump có gì khác?**
Đáp: `jcmd Thread.print` truyền thống chủ yếu in platform thread. Virtual thread đang chạy chỉ hiện qua carrier thread, là platform thread đang chở nó. Để xem mọi virtual thread, dùng `jcmd <pid> Thread.dump_to_file -format=json /tmp/threads.json` (Java 21). Lưu ý thêm: ở Java 21, virtual thread đi vào khối `synchronized` rồi bị block sẽ **ghim** (pin) luôn carrier thread, làm carrier đó không chở được virtual thread khác. Lỗi này được khắc phục ở Java 24 (JEP 491).

**Hỏi: Kể quy trình xử lý sự cố production nói chung?**
Đáp: Khôi phục dịch vụ trước, nhưng thu thập bằng chứng trước khi restart. Khoanh vùng phạm vi: một hay mọi instance, bắt đầu từ khi nào, có trùng lúc deploy hay đổi cấu hình không, traffic tăng hay hệ thống phía sau lỗi. Điều tra theo thứ tự metrics → log → tracing → công cụ JVM. Mỗi lần chỉ thay đổi một thứ và xác minh kết quả. Cuối cùng viết postmortem theo tinh thần không đổ lỗi, gồm nguyên nhân gốc, cách phát hiện sớm hơn và hành động phòng ngừa.

### 6.6. Trả lời mẫu

**Bản 30 giây.** "Gặp CPU cao, tôi kiểm tra throttling của container trước, rồi dùng `top -H -p <pid>` để tìm thread nóng, lấy 3 thread dump cách nhau vài giây bằng `jcmd Thread.print`, khớp thread id với trường `nid`, và xem stack lặp lại ở đâu. Nếu thread nóng là thread GC thì tôi chuyển sang điều tra bộ nhớ. Gặp treo mà CPU thấp, tôi dùng thread dump để xem các thread đang chờ gì: deadlock, connection pool, hệ thống phía sau không có timeout, hay lock contention."

**Bản 2 phút.** "Nguyên tắc đầu tiên là thu thập bằng chứng trước khi restart.

Với CPU cao, tôi xác nhận không phải container bị throttling, rồi dùng `top -H -p` để có thread id, đổi sang hex nếu dump in nid dạng hex, và lấy 3 dump cách nhau 5 giây. Ví dụ tôi từng thấy thread `settlement-job` có `cpu=` tăng 3,8 giây trong 5 giây thực, stack đứng yên ở `ArrayList.contains` trong một hàm khử trùng lặp, tức là thuật toán O(n²); sửa bằng `LinkedHashSet`. Nếu thread nóng là thread GC thì vấn đề nằm ở bộ nhớ. Nếu cần bức tranh đầy đủ, tôi chạy async-profiler 30 giây để lấy flame graph, vì nó không bị safepoint bias.

Với treo mà CPU thấp: nếu nhiều thread BLOCKED cùng `waiting to lock` một địa chỉ, tôi tìm thread đang `locked` địa chỉ đó xem nó làm gì, thường là I/O bên trong `synchronized`. Nếu nhiều thread chờ ở `HikariPool.getConnection` thì pool đã cạn, và phải tìm ai đang giữ connection. Nếu mọi thread đều RUNNABLE trong `socketRead` thì hệ thống phía sau chậm mà thiếu timeout.

Tôi luôn nhớ hai điểm: RUNNABLE bao gồm cả chờ I/O ở tầng native, và thread chờ `ReentrantLock` là WAITING chứ không phải BLOCKED. Deadlock trong Java được `jcmd` tự báo, còn deadlock ở DB thì không."

▶ Chạy thử: `java -cp 02-jvm/examples/target/classes com.tutorial.jvm.troubleshoot.DeadlockThreadDumpDemo 60` — trong lúc chạy, mở terminal khác gõ `jcmd` lấy pid rồi `jcmd <pid> Thread.print` để thấy "Found one Java-level deadlock"; sửa `transfer` để luôn khóa tài khoản có id nhỏ trước thì deadlock biến mất.

📖 Bản full: [Phần 9 (công cụ)](../02-jvm/02-classloading-jit-tuning.md#phần-9-công-cụ-troubleshoot), [Phần 10 (thread dump)](../02-jvm/02-classloading-jit-tuning.md#phần-10-phân-tích-thread-dump) và [Phần 12 của file 02 (quy trình sự cố)](../02-jvm/02-classloading-jit-tuning.md#phần-12-quy-trình-xử-lý-sự-cố-production)

---

## 7. Class loading và parent delegation

**Interviewer muốn kiểm tra gì.** Các câu hay gặp là "class được nạp thế nào?", "parent delegation là gì, vì sao cần?", và câu đắt giá: "bạn từng gặp `NoSuchMethodError` hay `ClassCastException: X cannot be cast to X` chưa?". Kể tên ba classloader là mức thấp. Mức hiểu cơ chế là đọc được method `ClassLoader.loadClass`, biết danh tính của một class gồm **tên cộng classloader đã nạp nó**, và biết khi nào static initializer chạy. Mức production là chẩn đoán được xung đột phiên bản dependency, và giải thích được vì sao lỗi chỉ nổ ra ở lần gọi đầu tiên chứ không phải lúc khởi động.

### 7.1. Bài toán cụ thể

Service đặt lệnh dùng một thư viện nội bộ là `pricing-client`. Thư viện này được build với `lib.PriceUtil` phiên bản 2, có method `round(long price, int tick)`. Nhưng trong `pom.xml` của service còn một dependency khác kéo theo `PriceUtil` phiên bản 1, bản này chỉ có `round(long price)`. Maven phải chọn một bản, và theo luật "bản gần gốc nhất trong cây dependency thắng", nó chọn bản 1. Mọi thứ vẫn compile thành công, service khởi động bình thường, test đều qua. Đến khi khách đặt lệnh đầu tiên đi qua đoạn code làm tròn giá, log mới nổ lỗi. Tái hiện thật bằng hai phiên bản thư viện:

```
$ javac -cp v2out -d appout app/OrderService.java     # compile với bản 2
$ java -cp "appout;v2out" OrderService                  # chạy với bản 2
70150
$ java -cp "appout;v1out" OrderService                  # chạy với bản 1
Exception in thread "main" java.lang.NoSuchMethodError: 'long lib.PriceUtil.round(long, int)'
	at OrderService.main(OrderService.java:1)
```

Dòng đầu compile `OrderService` với bản 2 của thư viện. Chạy với bản 2 thì ra kết quả `70150`. Chạy cùng file `.class` đó nhưng đặt bản 1 vào classpath thì JVM báo không tìm thấy method `round` nhận `(long, int)` và trả `long`.

Cùng lúc đó, một đồng nghiệp chạy local với Spring Boot DevTools gặp `ClassCastException: com.app.User cannot be cast to com.app.User`, một lỗi nghe như vô lý. Cả hai lỗi đều giải thích được bằng cơ chế class loading.

### 7.2. Bên trong hoạt động thế nào — đi từng bước

Để hiểu hai lỗi trên, ta cần biết bốn điều: một class đi qua những pha nào trước khi dùng được, JVM tìm file class theo thứ tự nào (parent delegation), JVM phân biệt hai class bằng gì, và tại sao lỗi phiên bản lại nổ muộn.

**Cần nhớ:** loading → linking (verification, preparation, resolution) → initialization (`<clinit>`, static block), parent delegation, Bootstrap / Platform / Application loader, `loadClass` và `findClass`, `-Xlog:class+load`.

**Bước 1: vòng đời một class.** JVM nạp class theo kiểu **lười**: chỉ nạp khi class được cần tới lần đầu, không nạp hết lúc khởi động.

**Trước khi dùng được, mỗi class đi qua 3 giai đoạn, trong đó giai đoạn giữa có 3 bước con, tổng cộng 5 bước.** Đây là câu trả lời chuẩn cho "class được nạp thế nào":

1. **Loading**: tìm file `.class` và đọc bytecode vào bộ nhớ.
2. **Linking**, gồm 3 bước con:
   - **Verification**: kiểm tra bytecode hợp lệ.
   - **Preparation**: cấp chỗ cho static field và gán **giá trị mặc định** (0, `false`, `null`).
   - **Resolution**: đổi các tham chiếu dạng tên thành tham chiếu thật (làm lười, khi lệnh dùng tới lần đầu).
3. **Initialization**: chạy code khởi tạo static do bạn viết, tức các phép gán static và khối `static {}`.

Một số tài liệu kể thêm hai pha **Using** (đang được dùng) và **Unloading** (bị gỡ khi classloader của nó bị thu hồi) thành "7 pha của vòng đời class"; nếu interviewer dùng cách đếm đó thì năm bước trên vẫn là phần cốt lõi. Ví dụ nhỏ cho thấy khác biệt giữa Preparation và Initialization, hai bước hay bị nhầm nhất:

```java
class TradingConfig {
    static int port = 8080;                        // Preparation: port = 0  →  Initialization: port = 8080
    static { System.out.println("TradingConfig init"); }   // chạy ở Initialization, đúng một lần
}

int p = TradingConfig.port;   // lần đầu đọc static field = "active use" → kích hoạt Initialization
```

Đi qua đoạn code: khi `TradingConfig` vừa được link, `port` đã tồn tại nhưng mang giá trị 0, và chưa dòng code nào của bạn chạy. Chỉ khi có lần dùng chủ động đầu tiên (ở đây là đọc `TradingConfig.port`), JVM mới chạy Initialization: gán `port = 8080` rồi in dòng `init`, theo đúng thứ tự viết trong source. Bảng dưới đi chi tiết từng bước và lỗi mà mỗi bước có thể ném ra:

| Pha | Việc làm | Hệ quả thực tế |
|---|---|---|
| **Loading** | Tìm file `.class` theo tên đầy đủ, đọc bytecode vào Metaspace, tạo object `java.lang.Class` trên heap | Không tìm thấy thì ném `ClassNotFoundException` (khi nạp bằng tên qua reflection) hoặc `NoClassDefFoundError` (khi class có mặt lúc compile mà lúc chạy không tìm thấy) |
| **Linking: Verification** | Kiểm tra bytecode hợp lệ và an toàn về kiểu | `VerifyError` khi bytecode bị biến đổi sai |
| **Linking: Preparation** | Cấp chỗ cho static field với **giá trị mặc định** (0, `null`). Chưa chạy dòng code nào của bạn | |
| **Linking: Resolution** | Thay các tham chiếu dạng tên (**symbolic reference**, ví dụ `lib.PriceUtil.round:(JI)J`) bằng tham chiếu thật tới method/field. Việc này cũng làm **lười**: chỉ khi lệnh bytecode dùng tới tham chiếu đó lần đầu | Đây là chỗ `NoSuchMethodError`/`NoSuchFieldError` nổ ra: ở lần **gọi** đầu tiên, không phải lúc khởi động |
| **Initialization** | Chạy `<clinit>`, là method do compiler gom tất cả phép gán static và khối `static {}` theo thứ tự trong source. Chỉ chạy khi có **active use** (dùng chủ động): `new`, gọi static method, đọc/ghi static field không phải hằng compile-time, `Class.forName(name)`, hoặc initialize một subclass | JVM đảm bảo `<clinit>` chạy **đúng một lần và thread-safe** |

Trong ký hiệu `round:(JI)J`, phần trong ngoặc là kiểu tham số (`J` là `long`, `I` là `int`) và chữ sau ngoặc là kiểu trả về. Đây là cách bytecode ghi chữ ký method.

Initialization là pha dễ gây bất ngờ nhất, vì có những cách "dùng" class mà không kích hoạt nó. Output thật của `ClassInitOrderDemo` cho thấy những trường hợp đó:

```
=== 1. Passive use ===
   Parent init
   value=10
   CONST=constant
   arr=10, class=Child
[KẾT QUẢ] không có 'Child init': chỉ class KHAI BÁO field được init
```

Demo này có class `Parent` và class con `Child`, mỗi class in một dòng "init" trong khối `static {}`. Đọc output:

- Đọc `Child.value`, một field được khai báo ở `Parent`, chỉ initialize `Parent`. JVM chỉ initialize class thật sự khai báo field.
- Đọc hằng `Parent.CONST` không initialize gì cả, vì compiler đã chép thẳng chuỗi `"constant"` vào bytecode của nơi dùng.
- Tạo mảng `new Parent[10]` cũng không initialize `Parent`.

Nên không bao giờ thấy dòng `Child init`. Còn khi static initializer ném exception thì sao? Demo thử với một class đọc cấu hình sai định dạng:

```
   lần 1: ExceptionInInitializerError - cause = java.lang.NumberFormatException: For input string: "không-phải-số"
   lần 2: NoClassDefFoundError - Could not initialize class com.tutorial.jvm.classloading.ClassInitOrderDemo$TradingConfig
```

Lần đầu dùng class, `<clinit>` ném `NumberFormatException`, và JVM bọc nó trong `ExceptionInInitializerError`. Từ lần thứ hai trở đi, JVM không thử lại nữa: class đã bị đánh dấu hỏng vĩnh viễn, và mọi lần dùng sau đều nhận `NoClassDefFoundError: Could not initialize class`. Vì vậy khi thấy dòng này trong log, đừng đi tìm jar bị thiếu; hãy kéo log lên tìm `ExceptionInInitializerError` **đầu tiên**, đó mới là nguyên nhân thật.

**Bước 2: parent delegation — hỏi cha trước.** Khi cần một class, JVM nhờ một **classloader** (đối tượng biết cách tìm và đọc file class) nạp nó.

**JVM có sẵn 3 classloader xếp thành tầng cha con, và bạn có thể tự viết thêm loader thứ tư.** Từ trên xuống:

1. **Bootstrap** nạp các class lõi như `java.lang.*`, `java.util.*` (module `java.base`). Nó được viết bằng C++ bên trong JVM chứ không phải một object Java, nên với các class này, `getClassLoader()` trả về `null`.
2. **Platform** (từ Java 9, thay cho Extension loader của Java 8) nạp các module của JDK nằm ngoài phần lõi, ví dụ `java.sql`. Cha của nó là Bootstrap.
3. **Application** (còn gọi là System loader) nạp các class trên classpath của bạn. Cha của nó là Platform.
4. Ngoài ra là **custom classloader** do ứng dụng hoặc framework tự tạo, thường nhận Application làm cha: loader riêng của từng webapp trong Tomcat, loader hot reload của DevTools, loader đọc fat jar của Spring Boot (mục 7.3).

Output thật của `ClassLoaderHierarchyDemo` xác nhận chuỗi này:

```
String.class             -> null  (null = bootstrap, viết bằng C++)
java.sql.Connection      -> jdk.internal.loader.ClassLoaders$PlatformClassLoader@764c12b6
ClassLoaderHierarchyDemo -> jdk.internal.loader.ClassLoaders$AppClassLoader@18ff02e4
Chuỗi parent: app (AppClassLoader) -> platform (PlatformClassLoader) -> bootstrap
```

Đọc output: `String` thuộc Bootstrap nên in `null`; `java.sql.Connection` thuộc Platform; class của chính demo nằm trên classpath nên thuộc Application. Dòng cuối là chuỗi cha con, đi từ dưới lên trên.

> 💡 **Liên hệ .NET**: .NET Core không có chuỗi loader cha con như vậy. Thứ gần nhất là `AssemblyLoadContext`: context mặc định nạp ứng dụng, còn context tự tạo dùng để cô lập plugin hoặc unload, giống vai trò loader riêng của Tomcat. Và giống Java, cùng một assembly nạp vào hai context khác nhau cũng cho ra hai kiểu khác nhau (bước 3 bên dưới).

**Quy tắc các loader phối hợp với nhau nằm gọn trong method `ClassLoader.loadClass`.** Method này làm đúng ba bước:

1. **Đã nạp rồi thì trả luôn.** Loader kiểm tra chính nó đã từng nạp class này chưa. Nếu có thì dùng lại, không đọc file lần nữa.
2. **Hỏi cha trước.** Nếu chưa nạp, loader không tự tìm mà chuyển câu hỏi lên loader cha. Cha lại làm y hệt, hỏi tiếp lên cha của nó, cho tới loader gốc nhất là **Bootstrap**. Bootstrap được viết bằng C++ chứ không phải một object Java, nên loader nào "không có cha" thì thực chất là đang hỏi Bootstrap. Nếu cha không tìm thấy, nó ném `ClassNotFoundException`, và loader con lặng lẽ nuốt exception đó vì đây là chuyện bình thường.
3. **Cha không có thì mới tự tìm.** Chỉ khi cả chuỗi cha đều không thấy, loader hiện tại mới gọi `findClass` để tìm trong nguồn của chính nó (classpath, thư mục, jar...).

Toàn bộ quá trình nằm dưới một khóa theo tên class, nên hai thread cùng xin một class sẽ không nạp trùng.

**Nếu muốn nhìn ba bước này trong mã nguồn:** đây là `java.lang.ClassLoader.loadClass(String, boolean)` của JDK, chỉ bỏ các dòng đo thời gian. Đây là phần để đối chiếu, không cần nhớ; chỉ cần nhận ra ba dòng đánh số (1), (2), (3) ứng với ba bước ở trên:

```java
protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
    synchronized (getClassLoadingLock(name)) {                 // khóa theo tên class: hai thread không nạp trùng một class
        // First, check if the class has already been loaded
        Class<?> c = findLoadedClass(name);                    // (1) loader này đã nạp class này chưa?
        if (c == null) {
            try {
                if (parent != null) {
                    c = parent.loadClass(name, false);         // (2) hỏi loader cha trước
                } else {
                    c = findBootstrapClassOrNull(name);        // (2) không có cha nghĩa là cha là Bootstrap
                }
            } catch (ClassNotFoundException e) {
                // ClassNotFoundException thrown if class not found
                // from the non-null parent class loader
            }
            if (c == null) {
                // If still not found, then invoke findClass in order
                // to find the class.
                c = findClass(name);                           // (3) cha không thấy thì mới tự tìm
            }
        }
        if (resolve) {
            resolveClass(c);
        }
        return c;
    }
}
```

Chi tiết đáng để ý trong code là khối `catch` để trống ở bước (2): cha không tìm thấy là chuyện bình thường, nên exception bị nuốt và loader đi tiếp xuống bước (3).

> 📎 **Để tra mã nguồn (không cần thuộc):** bước 1 = `findLoadedClass`; bước 2 = `parent.loadClass(...)`, hoặc `findBootstrapClassOrNull` khi `parent == null`; bước 3 = `findClass`; khóa theo tên class = `getClassLoadingLock`.

⚠️ Từ Java 9, các loader có sẵn override logic trên để hiểu được module. Nếu package của class thuộc một **named module** (module có tên, đã khai báo trong JDK hoặc qua `module-info`) mà JVM đã biết, loader đi thẳng tới loader sở hữu module đó. Còn class nằm trên classpath, là trường hợp của đa số ứng dụng Spring Boot, vẫn **hỏi parent trước** rồi mới tìm trong classpath. Ý tưởng delegation giữ nguyên.

> 📎 **Để tra mã nguồn (không cần thuộc):** lớp cha chung của các loader có sẵn là `jdk.internal.loader.BuiltinClassLoader`, logic theo module nằm ở `loadClassOrNull`.

Để thấy delegation bảo vệ hệ thống ra sao, so sánh hai lời gọi `loadClass` từ Application loader. Cột phải giả sử có ai đó đặt một file `java/lang/String.class` giả vào classpath:

| Bước | `com.app.OrderService` | `java.lang.String` (kể cả khi classpath có một `java/lang/String.class` giả) |
|---|---|---|
| 1. App đã nạp chưa? | Chưa có | Chưa có ở App |
| 2. Hỏi Platform → Bootstrap | Bootstrap không có, Platform không có | **Bootstrap tìm thấy bản thật** trong module `java.base`, trả về |
| 3. `findClass` ở App | Tìm trong classpath, thấy, đọc bytecode và tạo class | Không bao giờ tới bước này, bản giả không được nạp |

Ngoài ra JVM còn một lớp bảo vệ nữa: nó cấm mọi loader không phải Bootstrap hay Platform định nghĩa class trong package `java.*`, và ném `SecurityException: Prohibited package name` nếu có ai thử.

**Bước 3: JVM phân biệt class bằng cặp (tên đầy đủ, classloader).** Đây là chìa khóa của lỗi "X cannot be cast to X". Cùng một file `.class`, nếu được nạp bởi hai loader khác nhau, sẽ tạo ra **hai kiểu khác nhau** trong mắt JVM, dù tên giống hệt. `ClassLoaderHierarchyDemo` kiểm chứng điều này: nó tạo một loader kiểu "child-first" (override `loadClass` để tự `defineClass` trước, không hỏi cha), dùng nó nạp lại class `PricingPlugin`, rồi ép kiểu object sang `PricingPlugin` do loader `app` nạp:

```
tên giống nhau? true, cùng class? false, loader = child-first
[KẾT QUẢ] ClassCastException: class com.tutorial.jvm.classloading.ClassLoaderHierarchyDemo$PricingPlugin cannot be cast to class com.tutorial.jvm.classloading.ClassLoaderHierarchyDemo$PricingPlugin (com.tutorial.jvm.classloading.ClassLoaderHierarchyDemo$PricingPlugin is in unnamed module of loader 'child-first' @7852e922; com.tutorial.jvm.classloading.ClassLoaderHierarchyDemo$PricingPlugin is in unnamed module of loader 'app')
```

Dòng đầu cho thấy hai class có tên giống nhau nhưng không phải cùng một class. Message của `ClassCastException` dài, nhưng phần quan trọng nằm trong ngoặc ở cuối: class thứ nhất thuộc loader `'child-first'`, class thứ hai thuộc loader `'app'`. Từ Java 11, message ghi rõ tên hai loader như vậy, nên đọc kỹ là thấy nguyên nhân ngay.

Với Spring Boot DevTools, hai loader đó là `RestartClassLoader`, nạp code của bạn và được tạo mới mỗi khi bạn sửa code, và loader gốc, nạp các thư viện. Nếu một thư viện nằm ở loader gốc đã cache một object `User` được tạo trước lần restart, hoặc tự deserialize ra `User` bằng loader của chính nó, thì `User` đó khác kiểu với `User` trong code mới, và phép ép kiểu thất bại.

**Bước 4: vì sao `NoSuchMethodError` lại nổ muộn.** Giờ ta có đủ kiến thức để giải thích bài toán 7.1 theo dòng thời gian:

| Thời điểm | Chuyện gì xảy ra |
|---|---|
| Compile | `javac` thấy `PriceUtil` bản 2, và ghi vào bytecode của `OrderService` một symbolic reference `lib/PriceUtil.round:(JI)J` (nhận `long`, `int`, trả `long`) |
| Khởi động | Classpath có bản 1. `OrderService` được nạp, nhưng chưa ai chạy tới dòng làm tròn giá, nên chưa có gì cần resolve |
| Lần gọi đầu tiên | Lệnh `invokestatic` (lệnh bytecode gọi static method) cần resolve `round:(JI)J`. JVM nạp `PriceUtil` (bản 1), tìm method có đúng chữ ký đó, không thấy, và ném `NoSuchMethodError` |

Bằng chứng quyết định là class được nạp **từ đâu**, và cờ `-Xlog:class+load` in ra đúng thông tin đó:

```
[0.031s][info][class,load] lib.PriceUtil source: file:/.../nsme/v1out/
```

Dòng này nói `lib.PriceUtil` được nạp từ thư mục `v1out`, tức bản 1. Trên dự án thật, phần `source:` sẽ là đường dẫn tới file jar, chỉ thẳng ra jar nào đang thắng.

### 7.3. Vì sao thiết kế như vậy — trade-off

- **Parent delegation** mang lại ba lợi ích: bảo mật (không ai thay được `java.lang.String`), mỗi class lõi chỉ có đúng một bản, và mọi nơi trong ứng dụng thấy cùng một kiểu `String`, `List`. Cái giá: loader cha không "nhìn xuống" được các class do loader con nạp, và không cô lập được phiên bản thư viện giữa các ứng dụng chạy chung một JVM.
- **Có những nơi phá delegation có chủ đích**, mỗi nơi để giải một bài toán cụ thể:
  - **Tomcat** cho mỗi webapp một loader riêng, loader này **tìm trong webapp trước** (`WEB-INF/classes`, `WEB-INF/lib`) rồi mới hỏi cha, trừ class lõi Java và Servlet API. Nhờ vậy webapp A dùng Jackson 2.12 còn webapp B dùng Jackson 2.17 trên cùng một server.
  - **SPI và Thread Context ClassLoader (TCCL)**. SPI (Service Provider Interface) là cơ chế JDK định nghĩa interface còn thư viện bên ngoài cung cấp implementation. Ví dụ interface `java.sql.Driver` nằm ở loader platform, còn driver PostgreSQL nằm trên classpath. Code JDK ở loader cha cần nạp class ở loader con, điều mà delegation không cho phép. Lời giải là lấy loader gắn với thread hiện tại qua `Thread.currentThread().getContextClassLoader()`; `ServiceLoader.load(...)` dùng chính loader này.
  - **Hot reload** (DevTools): tạo loader mới để nạp lại class vừa sửa. Cái giá chính là lỗi "X cannot be cast to X".
  - **Spring Boot fat jar**: Boot có loader riêng đọc được các jar lồng bên trong `BOOT-INF/lib/`, thứ mà loader của JDK không tự đọc được.

  > 📎 **Để tra mã nguồn (không cần thuộc):** loader của Tomcat là `WebappClassLoader` (bản dùng mặc định: `ParallelWebappClassLoader`); loader fat jar của Boot là `LaunchedClassLoader`.
- **Nạp lười và resolve lười** giúp khởi động nhanh và không tốn bộ nhớ cho class không dùng tới. Cái giá: lỗi phiên bản không lộ ra lúc khởi động, mà nằm chờ ở một nhánh code ít chạy, có khi vài tuần sau mới nổ.
- **Viết custom loader thì override `findClass`, đừng override `loadClass`.** Như mã nguồn ở trên, `findClass` chỉ được gọi ở bước 3, sau khi cha không tìm thấy, nên override nó vẫn giữ nguyên delegation. Override `loadClass` là tự quyết định thứ tự tìm, và chỉ nên làm khi thật sự cần (như Tomcat, hay loader child-first của demo).

### 7.4. Khi chạy thật (production): lỗi hay gặp, triệu chứng, cách phát hiện, cách sửa

**Sự cố 1: `NoSuchMethodError` / `NoSuchFieldError` / `AbstractMethodError` sau khi nâng một dependency.** Nguyên nhân gần như luôn là **xung đột phiên bản**: hai thư viện cần hai bản khác nhau của cùng một artifact. Maven chọn bản "gần gốc nhất" trong cây dependency, còn Gradle mặc định chọn bản cao nhất. Chẩn đoán bằng hai lệnh:

```bash
mvn dependency:tree -Dverbose -Dincludes=com.example:pricing-util   # xem ai kéo bản nào, bản nào bị loại "omitted for conflict"
java -Xlog:class+load ... | grep PriceUtil                        # class thật sự được nạp từ jar nào
```

Lệnh đầu cho biết ai kéo bản nào vào; bản bị Maven loại được đánh dấu `omitted for conflict`. Lệnh thứ hai xác nhận lúc chạy thật, class được nạp từ jar nào. Trong code, bạn cũng có thể in `PriceUtil.class.getProtectionDomain().getCodeSource().getLocation()` để biết điều tương tự. Cách sửa: ghim phiên bản trong `<dependencyManagement>` (hoặc dùng BOM như `spring-boot-dependencies`, một file khai báo sẵn phiên bản tương thích cho cả bộ thư viện), loại bản thừa bằng `<exclusions>`, và bật `maven-enforcer-plugin` với rule `dependencyConvergence` để build thất bại ngay khi có xung đột. Trong Spring Boot, hạn chế tự khai version cho các thư viện mà BOM của Boot đã quản lý.

**Sự cố 2: `ClassCastException: X cannot be cast to X` với DevTools.** Lỗi này chỉ xảy ra ở môi trường local/dev. Để chẩn đoán, đọc message: nó ghi tên hai loader, và một trong hai là `RestartClassLoader`. Cách sửa: đưa jar liên quan vào restart classloader bằng `restart.include` trong `META-INF/spring-devtools.properties`, hoặc tắt DevTools khi debug phần đó. Trên app server chạy nhiều webapp, lỗi tương tự xảy ra khi object đi qua ranh giới giữa các webapp (cache dùng chung, JNDI).

**Sự cố 3: `NoClassDefFoundError: Could not initialize class X` lặp đi lặp lại.** Đây không phải thiếu jar. Static initializer của X đã ném exception ở lần đầu (ví dụ đọc biến môi trường sai định dạng, hoặc kết nối tới tài nguyên ngay khi class được nạp), và class bị đánh dấu hỏng. Hãy tìm `ExceptionInInitializerError` đầu tiên trong log, sửa nguyên nhân, và tránh đặt logic dễ lỗi trong `static {}`. Có một biến thể nguy hiểm hơn: hai thread cùng initialize hai class phụ thuộc vòng vào nhau (A cần B, B cần A), gây **deadlock khởi tạo class**. Thread dump sẽ cho thấy các thread kẹt trong `<clinit>`, nhưng JVM **không** báo đây là deadlock.

### 7.5. Chuỗi follow-up interviewer hay hỏi tiếp

**Hỏi: `ClassNotFoundException` khác `NoClassDefFoundError` thế nào?**
Đáp: `ClassNotFoundException` là checked exception, ném ra khi bạn **nạp class bằng tên** qua `Class.forName` hay `ClassLoader.loadClass` và không tìm thấy. Vì là checked exception, code đã phải lường trước khả năng này. `NoClassDefFoundError` là một `Error`, ném ra khi một class **có mặt lúc compile** nhưng lúc chạy JVM không nạp được, do thiếu jar, hoặc do class đã initialize lỗi trước đó như sự cố 3. Lỗi sau thường là lỗi đóng gói hoặc lỗi static init.

**Hỏi: Tôi tự viết class `java.lang.String` rồi đặt trong classpath được không?**
Đáp: Không có tác dụng gì. Theo parent delegation, Bootstrap luôn được hỏi trước và trả về bản thật. Nếu cố định nghĩa class trong package `java.*` bằng loader của mình, JVM ném `SecurityException: Prohibited package name`.

**Hỏi: Khi nào static block chạy? Cho ví dụ không chạy.**
Đáp: Nó chạy ở lần active use đầu tiên: `new`, gọi static method, đọc/ghi static field không phải hằng compile-time, `Class.forName(name)` (mặc định có initialize), initialize một subclass, hoặc đây là class chứa `main`. Nó không chạy khi: đọc một `static final` là hằng compile-time (giá trị đã được chép vào nơi dùng), đọc static field của cha qua tên class con (chỉ cha được initialize), tạo mảng kiểu đó, lấy `X.class`, hoặc gọi `Class.forName(name, false, loader)`.

**Hỏi: Vì sao holder idiom là lazy singleton thread-safe mà không cần lock?**
Đáp: Trong holder idiom, `Holder` là một nested class chứa `static final INSTANCE = new Registry()`. Nạp class `Registry` không làm initialize `Holder`. Chỉ khi `getInstance()` truy cập `Holder.INSTANCE` lần đầu, `Holder` mới được initialize và `INSTANCE` mới được tạo. JVM đảm bảo `<clinit>` chạy đúng một lần dưới khóa khởi tạo của class, và mọi thread đều thấy kết quả sau khi initialize xong. Output demo cho thấy đúng thứ tự đó: `PriceCache: class init` → `warmUp() — chưa đụng Holder` → `PriceCache: tạo INSTANCE`, dòng cuối chỉ xuất hiện khi gọi `getInstance()`.

**Hỏi: Class có bị gỡ khỏi bộ nhớ không? Điều đó liên quan gì tới Metaspace leak?**
Đáp: Class chỉ bị gỡ khi classloader đã nạp nó không còn reachable, và khi đó mọi class của loader được gỡ cùng lúc. Chỉ cần một reference từ bên ngoài tới **bất kỳ** object nào thuộc một class của loader đó, ví dụ qua ThreadLocal, qua JDBC driver vẫn còn đăng ký trong `DriverManager`, hay qua một thread do webapp tạo mà chưa dừng, là cả loader và mọi class của nó bị giữ lại. Đó là classloader leak, và nó làm Metaspace tăng sau mỗi lần redeploy.

**Hỏi: Nâng từ Java 8 lên 17 gặp `InaccessibleObjectException`, vì sao?**
Đáp: Từ Java 9, các class lõi được tổ chức thành module (hệ thống module JPMS), và từ Java 16/17, JDK áp dụng **strong encapsulation** mặc định: package nào không được khai báo `opens` thì code bên ngoài không truy cập được bằng reflection. Thư viện cũ dùng reflection để đọc field private của JDK sẽ gặp lỗi `Unable to make field ... accessible: module java.base does not "opens java.lang" to unnamed module`. Cách sửa đúng là nâng phiên bản thư viện. Tạm thời có thể thêm `--add-opens java.base/java.lang=ALL-UNNAMED`.

### 7.6. Trả lời mẫu

**Bản 30 giây.** "Class được nạp lười, qua ba pha: loading; linking gồm verification, preparation và resolution; rồi initialization chạy static block khi có active use. Classloader làm việc theo parent delegation: hỏi cha trước, cha không có mới tự tìm, nên không ai thay được class lõi. Danh tính của class gồm tên cộng classloader, nên cùng một class nạp bởi hai loader sẽ gây lỗi 'X cannot be cast to X'. Còn `NoSuchMethodError` dù compile được thường là xung đột phiên bản dependency."

**Bản 2 phút.** "JVM nạp class khi nó được cần lần đầu. Loading đọc bytecode và tạo object Class. Linking kiểm tra bytecode, cấp chỗ cho static field với giá trị mặc định, và resolve các symbolic reference một cách lười, tức chỉ khi lệnh dùng nó chạy lần đầu. Initialization chạy `<clinit>` đúng một lần và thread-safe, đây là nền tảng của holder idiom.

Vì resolve lười, `NoSuchMethodError` không nổ lúc khởi động mà ở lần gọi đầu tiên. Ví dụ code được compile với bản 2 của một thư viện có `round(long, int)`, nhưng classpath lại có bản 1 do Maven chọn bản gần nhất. Tôi chẩn đoán bằng `mvn dependency:tree -Dverbose` và `-Xlog:class+load` để thấy class được nạp từ jar nào, rồi sửa bằng dependencyManagement hoặc BOM, và bật enforcer `dependencyConvergence`.

Về delegation, `ClassLoader.loadClass` kiểm tra class đã nạp chưa, hỏi parent, và chỉ khi parent không có mới gọi `findClass`; vì vậy custom loader nên override `findClass`. Delegation bị phá có chủ đích ở ba chỗ: Tomcat, để cô lập phiên bản thư viện giữa các webapp; SPI, qua thread context classloader; và DevTools, để hot reload. Vì danh tính class gồm cả loader, DevTools có thể gây lỗi 'User cannot be cast to User', và từ Java 11, message ghi rõ tên hai loader liên quan."

▶ Chạy thử: `java -cp 02-jvm/examples/target/classes com.tutorial.jvm.classloading.ClassInitOrderDemo` — thấy passive use, thứ tự khởi tạo, holder idiom, `ExceptionInInitializerError` rồi `NoClassDefFoundError`; tiếp theo chạy `java -Xlog:class+load -cp 02-jvm/examples/target/classes com.tutorial.jvm.classloading.ClassLoaderHierarchyDemo` để thấy chuỗi parent, nguồn nạp của từng class và lỗi "X cannot be cast to X".

📖 Bản full: [Phần 1](../02-jvm/02-classloading-jit-tuning.md#phần-1-class-loading--loading-linking-initialization) và [Phần 2 của file 02](../02-jvm/02-classloading-jit-tuning.md#phần-2-các-classloader-và-parent-delegation)

---

## 8. JIT, warm-up và deoptimization

**Interviewer muốn kiểm tra gì.** Các câu hay gặp là "JIT là gì, C1 khác C2 thế nào?", "vì sao app Java chậm lúc mới khởi động?", "deoptimization là gì?", "bạn benchmark code Java thế nào?". Biết bytecode được thông dịch rồi mới biên dịch là mức dùng được. Mức hiểu cơ chế là giải thích được tiered compilation, việc JIT tối ưu theo profile kiểu "đặt cược", inlining, và deoptimization khi cược sai. Mức production là xử lý được warm-up trên Kubernetes, nhận ra NPE mất stack trace do `OmitStackTraceInFastThrow`, và biết code cache đầy làm app chậm dần.

### 8.1. Bài toán cụ thể

Mỗi lần deploy, pod mới vừa báo sẵn sàng là đã nhận ngay phần traffic của nó. Trong 1–2 phút đầu, p99 latency của pod đó cao gấp nhiều lần bình thường, một số request timeout, và service gọi nó retry, dồn thêm tải. Một tháng sau, team thêm biểu phí VIP (`VipFee`) bên cạnh biểu phí chuẩn (`StandardFee`). Ngay lần đầu có khách VIP, hàm tính phí vốn chạy 127µs bỗng mất 4,5ms. Cả hai hiện tượng đều là hệ quả trực tiếp của cách JIT làm việc.

### 8.2. Bên trong hoạt động thế nào — đi từng bước

Ta đi qua bốn bước: bytecode được chạy thế nào từ lúc khởi động tới lúc "nóng", cách đọc log biên dịch, vì sao mã đã biên dịch đôi khi bị vứt bỏ (deoptimization), và inlining, tối ưu quan trọng nhất của JIT.

**Cần nhớ:** C1 / C2, tiered compilation, warm-up, inlining, deoptimization, JMH.

**Bước 1: từ interpreter tới JIT, theo từng tầng.** Lúc mới khởi động, bytecode được chạy bằng **interpreter** (trình thông dịch): đọc từng lệnh bytecode rồi thực hiện. Cách này khởi động ngay nhưng chậm. Trong lúc chạy, JVM thu thập **profile**, tức thống kê về cách code thực sự chạy: method được gọi bao nhiêu lần, vòng lặp chạy bao nhiêu vòng, tại mỗi lời gọi qua interface thì object thật thuộc class nào, nhánh `if` nào hay chạy. Method nào đủ "nóng" (chạy đủ nhiều) sẽ được **JIT** (Just-In-Time compiler) biên dịch thành mã máy, và mã máy đó được lưu trong **code cache**.

HotSpot có hai compiler JIT:

- **C1** biên dịch nhanh, chỉ tối ưu cơ bản.
- **C2** biên dịch chậm hơn nhưng tối ưu sâu: inlining sâu, escape analysis (mục 1), tối ưu vòng lặp, vector hóa (dùng lệnh CPU xử lý nhiều phần tử cùng lúc).

**Tiered compilation** (bật mặc định) kết hợp cả hai thành 5 tầng (level): level 0 là interpreter; level 1, 2, 3 là C1 với mức thu thập profile khác nhau; level 4 là C2. Một method nóng thường đi theo đường **0 → 3 → 4**: chạy bằng interpreter, rồi được C1 biên dịch kèm thu profile chi tiết, rồi được C2 biên dịch lại dựa trên profile đó. Ngưỡng tham khảo trên JDK hiện tại: khoảng **200** lần gọi thì lên C1 có profile, khoảng **5.000** lần gọi thì lên C2. Đây là giá trị nội bộ, đừng chỉnh.

> 📎 **Để tra mã nguồn (không cần thuộc):** hai ngưỡng trên là cờ `Tier3InvocationThreshold=200` và `Tier4InvocationThreshold=5000`.

> 💡 **Liên hệ .NET**: ý tưởng giống tiered compilation của .NET (Tier0 biên dịch nhanh, Tier1 tối ưu lại method nóng, và Dynamic PGO dùng profile thu được lúc chạy). Khác biệt: CoreCLR trên server không thông dịch IL, method được JIT (Tier0) hoặc dùng mã ReadyToRun biên dịch sẵn ngay ở lần gọi đầu; còn HotSpot bắt đầu bằng interpreter thật sự, rồi mới lên C1, C2. Hai bên cùng chung hệ quả: cần warm-up thì mới đạt hiệu năng đỉnh.

Hiệu ứng của quá trình này thấy rõ trong output thật của `JitWarmupDemo`. Chương trình tính VWAP (giá trung bình theo khối lượng) của 100.000 giao dịch, lặp 200 vòng, và đo thời gian từng vòng:

```
vòng   1:   11,467 µs
vòng   2:    1,322 µs
vòng   3:      624 µs
vòng   4:      469 µs
vòng   5:      318 µs
vòng  25:      175 µs
vòng 200:      166 µs
[KẾT QUẢ] VWAP = 69998.19; vòng 1 = 11,467 µs, vòng cuối = 166 µs -> nhanh hơn 69.1 lần nhờ JIT
```

Cùng code, cùng dữ liệu, nhưng vòng đầu chậm gấp **69 lần** vòng cuối. Vòng đầu chủ yếu chạy bằng interpreter; trong các vòng sau, method lần lượt được C1 rồi C2 biên dịch, nên thời gian giảm dần rồi đứng yên khi đã có mã C2. Chạy với `-Xint` (chỉ dùng interpreter, tắt JIT) thì mọi vòng đều chậm như nhau. Hiện tượng "chậm lúc đầu rồi nhanh dần" này chính là **warm-up**, và là nguyên nhân của bài toán pod mới ở 8.1.

**Bước 2: đọc log biên dịch `-XX:+PrintCompilation`.** Cờ này in một dòng mỗi khi JIT biên dịch hoặc bỏ một method. Các dòng thật cho method `vwap`:

```
 94   29 %     4       com.tutorial.jvm.jit.JitWarmupDemo::vwap @ 17 (62 bytes)
102   30       4       com.tutorial.jvm.jit.JitWarmupDemo::vwap (62 bytes)
102   29 %     4       com.tutorial.jvm.jit.JitWarmupDemo::vwap @ 17 (62 bytes)   made not entrant: uncommon trap
```

| Cột | Ví dụ | Ý nghĩa |
|---|---|---|
| 1 | `94` | Thời điểm, tính bằng ms từ lúc JVM khởi động |
| 2 | `29` | Mã số của lần biên dịch |
| 3 | `%` | **OSR** (On-Stack Replacement): biên dịch một vòng lặp **đang chạy dở** và thay frame ngay giữa vòng lặp, không chờ method được gọi lại. Cần cho method chỉ được gọi một lần nhưng có vòng lặp rất dài |
| 4 | `4` | Level: 4 là C2 |
| 5 | `vwap @ 17 (62 bytes)` | Tên method; với OSR, `@ 17` là vị trí trong bytecode nơi vòng lặp bắt đầu; `62 bytes` là kích thước bytecode của method |
| đuôi | `made not entrant: uncommon trap` | Bản mã máy này bị **vô hiệu hóa** (deoptimize), vì một giả định khi biên dịch không còn đúng |

Ghép ba dòng lại thành một câu chuyện: ở ms 94, C2 biên dịch vòng lặp của `vwap` theo kiểu OSR (id 29) vì vòng lặp đang chạy lâu. Ở ms 102, C2 biên dịch xong bản đầy đủ của cả method (id 30). Cùng lúc, bản OSR 29 bị vô hiệu hóa vì gặp một trường hợp nó không lường trước. "Made not entrant" nghĩa là không lời gọi mới nào được đi vào bản mã này nữa.

**Bước 3: tối ưu theo giả định, và deoptimization khi giả định sai.** C2 không chỉ dịch bytecode sang mã máy; nó tối ưu dựa trên profile, theo kiểu "đặt cược". Ví dụ: "ở lời gọi `rule.fee(n)` này, profile cho thấy object thật luôn là `StandardFee`, vậy chép luôn thân method `StandardFee.fee` vào đây thay vì gọi qua interface". Tại mỗi chỗ có thể cược sai, C2 đặt một điểm kiểm tra gọi là **uncommon trap** (bẫy cho trường hợp hiếm). Nếu chương trình đi vào trường hợp mà C2 đã cược là không xảy ra, trap bật, và JVM thực hiện **deoptimize**: bỏ mã đã biên dịch, chuyển frame đang chạy về interpreter, rồi về sau biên dịch lại với profile mới.

Chương trình dưới tái hiện bài toán tính phí ở 8.1:

```java
interface FeeRule { long fee(long notional); }
static final class StandardFee implements FeeRule { public long fee(long n) { return n * 15 / 10_000; } } // 0,15%
static final class VipFee      implements FeeRule { public long fee(long n) { return n * 5 / 10_000; } }  // 0,05%

static long totalFee(FeeRule rule, long[] notionals) {
    long sum = 0;
    for (long n : notionals) sum += rule.fee(n);   // call site: profile chỉ thấy StandardFee
    return sum;
}
// warm-up 300 lần với StandardFee, sau đó lần đầu dùng VipFee
```

Chỗ gọi `rule.fee(n)` được gọi là một **call site** (vị trí gọi method trong code). Trong 300 lần warm-up, profile tại call site này chỉ thấy đúng một class là `StandardFee`. Output thật, chạy với `-XX:+PrintCompilation` và lọc theo `totalFee`:

```
 821 1799       4       Deopt::totalFee (46 bytes)
std warmed: 127 us
 867 1799       4       Deopt::totalFee (46 bytes)   made not entrant: uncommon trap
 868 1810       4       Deopt::totalFee (46 bytes)
first vip call: 4566 us
vip warmed: 127 us
```

| Bước | Trạng thái | Giải thích |
|---|---|---|
| Warm-up | C2 biên dịch `totalFee` (id 1799), inline `StandardFee.fee` | Profile tại call site chỉ có một kiểu (**monomorphic**), cược này an toàn. 100.000 phép tính mất 127µs |
| Lần đầu gọi với `VipFee` | Trap bật, bản 1799 **made not entrant** | Kiểu thật khác với kiểu đã cược. Frame quay về interpreter |
| Ngay sau đó | Biên dịch lại (id 1810) | Profile mới đã có hai kiểu |
| Chính lần gọi đó | **4.566µs**, chậm gấp khoảng 36 lần | Phần lớn vòng lặp chạy bằng interpreter trong lúc chờ bản mới |
| Ổn định | 127µs | Bản mới xử lý được cả hai kiểu (**bimorphic**, vẫn inline được) |

Deoptimization thỉnh thoảng xảy ra là bình thường, cái giá chỉ là một lần chậm. Vấn đề thật là **deopt liên tục** (deopt storm): JVM biên dịch, bỏ, rồi biên dịch lại không ngừng, khiến CPU của thread compiler luôn cao và hiệu năng không bao giờ ổn định.

**Bước 4: inlining, "mẹ của mọi tối ưu".** Inlining là thay một lời gọi method bằng chính thân method đó. Lợi ích trực tiếp là bỏ được chi phí gọi method. Nhưng lợi ích lớn hơn là nó mở đường cho các tối ưu khác: khi thân method nằm ngay tại chỗ gọi, C2 nhìn được toàn bộ code và tối ưu chung. Ví dụ escape analysis chỉ làm được khi object không bị truyền vào một method mà JIT không inline được.

C2 quyết định inline theo các quy tắc sau (giá trị mặc định trên JDK hiện tại):

- Method nóng có bytecode tới **325 byte** được inline.
- Method không nóng chỉ được inline nếu tới **35 byte**.
- Độ sâu inline tối đa là 15 tầng.

> 📎 **Để tra mã nguồn (không cần thuộc):** hai ngưỡng kích thước là cờ `FreqInlineSize` (325) và `MaxInlineSize` (35).

Với lời gọi qua interface hoặc method có thể bị override, JIT không biết trước sẽ gọi vào class nào, nên nó dựa vào profile tại call site:

- **Monomorphic** (profile chỉ thấy 1 kiểu) và **bimorphic** (2 kiểu): inline được, kèm một phép kiểm tra kiểu đặt trước.
- **Megamorphic** (từ 3 kiểu trở lên, không kiểu nào chiếm đa số): không inline, phải gọi thật qua bảng method của class.

Hệ quả thực tế: getter/setter và các method nhỏ gần như miễn phí, vì luôn được inline. Ngược lại, một hot path gọi qua interface có 5 implementation xen kẽ nhau sẽ chậm hơn đáng kể.

### 8.3. Vì sao thiết kế như vậy — trade-off

- **Vì sao không biên dịch hết từ đầu như C/C++ (AOT)?** Interpreter cho phép khởi động ngay. Quan trọng hơn, khoảng thời gian chạy bằng interpreter và C1 là lúc JVM thu **profile thực tế**, thứ cho phép C2 tối ưu những điều mà compiler AOT (biên dịch trước khi chạy) không thể biết trước: object thật tại mỗi call site thuộc class nào, nhánh nào không bao giờ chạy. Cái giá là warm-up, CPU dành cho biên dịch, và deopt khi cược sai.
- **Vì sao cần hai compiler?** C1 cho ra mã máy "đủ nhanh" từ sớm, còn C2 cho ra mã tốt nhất về lâu dài. Nếu chỉ dùng C1 (`-XX:TieredStopAtLevel=1`), app khởi động nhanh hơn và tốn ít CPU biên dịch hơn, nhưng hiệu năng đỉnh thấp hơn. Cách này hợp với công cụ chạy ngắn hạn hoặc môi trường dev.
- **Đặt cược và deopt** cho phép tối ưu cực mạnh cho trường hợp phổ biến (inline thẳng `StandardFee.fee`) mà vẫn chạy đúng trong trường hợp hiếm. Cái giá là một lần chậm đột ngột khi giả định thay đổi.
- **Các phương án khác cho khởi động nhanh:**
  - **CDS/AppCDS** (Class Data Sharing): lưu sẵn metadata của class đã được phân tích ra file, để lần khởi động sau nạp class nhanh hơn.
  - **CRaC** (Coordinated Restore at Checkpoint): chụp lại trạng thái của một JVM đã warm-up xong, rồi khởi động bằng cách khôi phục từ bản chụp đó. Cần hỗ trợ từ cả JDK lẫn framework.
  - **GraalVM Native Image**: biên dịch AOT toàn bộ ứng dụng thành một file chạy native. Khởi động tính bằng mili giây và tốn ít bộ nhớ, nhưng mất JIT theo profile nên hiệu năng đỉnh có thể thấp hơn, và reflection/proxy động phải được khai báo trước.

  ⚠️ Các JDK mới (từ 24) bắt đầu có AOT cache qua Project Leyden; kiểm tra phiên bản bạn dùng trước khi nhắc tới.

### 8.4. Khi chạy thật (production): lỗi hay gặp, triệu chứng, cách phát hiện, cách sửa

**Sự cố 1: latency cao sau mỗi lần deploy hoặc scale.** Triệu chứng là p99 của pod mới cao trong 1–3 phút đầu, CPU cao (do các thread `C1/C2 CompilerThread`), và timeout lan sang service gọi nó. Để chẩn đoán, so latency theo tuổi của pod, hoặc xem các event biên dịch JIT trong JFR (`jdk.Compilation`). Cách sửa: chỉ báo **readiness** (sẵn sàng nhận traffic) sau khi đã chủ động gửi request warm-up tới các endpoint chính; bật **slow start** ở load balancer để instance mới nhận traffic tăng dần; cấp thêm CPU lúc khởi động; cân nhắc AppCDS hoặc CRaC.

**Sự cố 2: log đầy `java.lang.NullPointerException` mà không có dòng `at ...` nào.** Nguyên nhân là tối ưu **`OmitStackTraceInFastThrow`** (bật mặc định). Khi một exception do JVM tự ném (NPE, `ArithmeticException`, `ArrayIndexOutOfBounds`...) bị ném lặp đi lặp lại ở cùng một chỗ trong code đã được C2 biên dịch, JVM thay nó bằng một exception dựng sẵn **không có stack trace** để tiết kiệm chi phí. Cách chẩn đoán: kéo log lên tìm lần xuất hiện **đầu tiên** của lỗi, lúc đó stack trace vẫn còn đầy đủ. Cách sửa: dựa vào lần đầu tiên đó để sửa lỗi gốc; nếu cần điều tra lâu dài thì chạy với `-XX:-OmitStackTraceInFastThrow`.

**Sự cố 3: app chậm dần sau vài ngày, log có `CodeCache is full. Compiler has been disabled.`** Nguyên nhân là code cache (mặc định khoảng 240MB khi bật tiered, chỉnh bằng `-XX:ReservedCodeCacheSize`) đã đầy, nên JIT ngừng biên dịch. Từ đó code mới, hoặc code bị deopt, đều phải chạy bằng interpreter. Lỗi này thường gặp ở ứng dụng rất lớn hoặc sinh nhiều class động. Chẩn đoán bằng `jcmd <pid> Compiler.codecache`. Cách sửa: tăng `ReservedCodeCacheSize`, và giảm việc sinh class động.

### 8.5. Chuỗi follow-up interviewer hay hỏi tiếp

**Hỏi: Vì sao đo hiệu năng bằng `System.nanoTime()` quanh vòng lặp là sai?**
Đáp: Vì có nhiều thứ làm sai lệch con số. Vòng đầu chạy bằng interpreter (như vòng 1 = 11.467µs ở trên). OSR thay code giữa chừng. GC có thể chen vào. Và có **dead code elimination**: nếu kết quả tính toán không được dùng tới, C2 xóa luôn đoạn code bạn muốn đo, cho ra con số gần 0. Nên dùng **JMH**: nó có các vòng warm-up không tính vào kết quả (`@Warmup`), chạy mỗi benchmark trong một JVM riêng (`@Fork`) để profile không bị nhiễu, và có `Blackhole.consume(...)` để kết quả được coi là "đã dùng". JMH bên Java tương đương BenchmarkDotNet bên .NET.

**Hỏi: OSR là gì, khi nào cần?**
Đáp: OSR (On-Stack Replacement) là biên dịch dựa trên số vòng lặp đã chạy (số lần nhảy ngược về đầu vòng lặp, gọi là back-edge), rồi thay frame đang chạy giữa vòng lặp bằng bản đã biên dịch. Nó cần cho method chỉ được gọi một lần mà có vòng lặp rất dài, như `main` xử lý hàng triệu bản ghi: nếu chỉ đếm số lần gọi thì method đó không bao giờ "nóng". Trong `PrintCompilation`, dòng OSR có ký hiệu `%` và một số `@ ...` chỉ vị trí trong bytecode nơi vòng lặp bắt đầu.

**Hỏi: Megamorphic call site là gì, có cần lo không?**
Đáp: Đó là lời gọi qua interface hoặc method có thể override mà profile thấy từ 3 kiểu trở lên. C2 không inline được nó, nên mất luôn các tối ưu đi kèm inlining. Chỉ đáng lo ở hot path đã đo được là chậm, ví dụ vòng lặp xử lý hàng triệu phần tử qua một interface có nhiều implementation. Khi đó có thể tách vòng lặp theo từng kiểu, hoặc chấp nhận. Đừng tối ưu sớm khi profiler chưa chỉ ra.

**Hỏi: `final` method có giúp JIT chạy nhanh hơn không?**
Đáp: Gần như không. JIT có **class hierarchy analysis**: nó biết tại thời điểm hiện tại có bao nhiêu class override một method. Kết hợp với profile tại call site, C2 inline được method không `final` nếu thực tế chỉ có một implementation. Khi một subclass mới được nạp làm giả định đó sai, JVM deoptimize, giống ví dụ phí VIP. Vì vậy hãy dùng `final` vì lý do thiết kế, không phải vì hiệu năng.

**Hỏi: Escape analysis và JIT liên quan thế nào?**
Đáp: Escape analysis là một phân tích của C2, và nó phụ thuộc vào inlining: object bị truyền vào một method không được inline sẽ bị coi là "thoát". Kết quả của escape analysis là scalar replacement (bỏ hẳn việc cấp phát) hoặc lock elision (bỏ khóa không cần thiết). Vì nó chỉ có ở code đã qua C2, trong lúc warm-up object vẫn được cấp phát bình thường (mục 1).

**Hỏi: GraalVM Native Image có thay được JVM không?**
Đáp: Với trường hợp cần khởi động trong mili giây và tốn ít bộ nhớ, như serverless, CLI hay dịch vụ scale về 0, thì rất hợp, và Spring Boot 3 hỗ trợ chính thức. Cái giá: build lâu; giả định "closed world" (mọi code phải biết trước lúc build) nên reflection, proxy động và việc nạp class lúc chạy phải được khai báo trước; và không có JIT theo profile nên hiệu năng đỉnh có thể thấp hơn JVM đã warm-up (bản Oracle GraalVM có PGO, tối ưu theo profile thu trước, giúp thu hẹp khoảng cách). Với service chạy lâu và tải cao, JVM thường vẫn là lựa chọn mặc định.

### 8.6. Trả lời mẫu

**Bản 30 giây.** "HotSpot bắt đầu bằng interpreter để khởi động nhanh và thu profile, rồi JIT biên dịch các method nóng. C1 biên dịch nhanh và tối ưu cơ bản; C2 biên dịch chậm hơn nhưng tối ưu sâu dựa trên profile, quan trọng nhất là inlining. C2 tối ưu theo giả định, và khi giả định sai thì deoptimize về interpreter. Hệ quả là app Java cần warm-up, nên tôi chỉ báo readiness sau khi warm-up xong, và benchmark thì phải dùng JMH."

**Bản 2 phút.** "Tiered compilation có 5 level, và một method nóng thường đi qua level 0, 3, 4: interpreter thu profile, C1 biên dịch kèm thu profile chi tiết, rồi C2 tối ưu dựa trên profile đó. Trong demo của tôi, cùng một hàm tính VWAP, vòng đầu mất 11 mili giây còn vòng thứ 200 chỉ 166 micro giây, nhanh gấp 69 lần.

C2 đặt cược theo profile. Ví dụ call site chỉ thấy `StandardFee` thì nó inline thẳng thân method. Lần đầu gặp `VipFee`, uncommon trap bật, bản mã bị 'made not entrant', code chạy lại bằng interpreter rồi được biên dịch lại; lần gọi đó chậm gấp mấy chục lần rồi mới ổn định. Inlining là tối ưu quan trọng nhất vì nó mở đường cho escape analysis, và call site megamorphic từ 3 kiểu trở lên thì không inline được.

Trên production, tôi xử lý warm-up bằng cách chỉ báo readiness sau khi gửi request warm-up, kèm slow start ở load balancer, và cân nhắc AppCDS hay CRaC khi thời gian khởi động là vấn đề. Hai bẫy khác tôi để ý: NPE mất stack trace do `OmitStackTraceInFastThrow`, phải tìm lần xuất hiện đầu tiên; và code cache đầy làm JIT ngừng biên dịch. Còn benchmark thì tôi luôn dùng JMH để có warm-up, fork và Blackhole."

▶ Chạy thử: `java -cp 02-jvm/examples/target/classes com.tutorial.jvm.jit.JitWarmupDemo` — vòng đầu chậm, sau nhanh hàng chục lần; chạy thêm với `-Xint` để thấy mọi vòng đều chậm như nhau, với `-XX:TieredStopAtLevel=1` để thấy chỉ C1, và `-XX:+PrintCompilation` (lọc `vwap`) để thấy OSR `%` và level 3 → 4.

📖 Bản full: [Phần 3](../02-jvm/02-classloading-jit-tuning.md#phần-3-execution-engine--interpreter-và-jit) và [Phần 4 của file 02](../02-jvm/02-classloading-jit-tuning.md#phần-4-các-tối-ưu-của-jit)

---

## 9. JVM trong container

**Interviewer muốn kiểm tra gì.** Các câu hay gặp là "bạn cấu hình JVM trên Kubernetes thế nào?" và "pod bị kill với exit 137 mà log không có OOM, vì sao?". Trả lời "đặt `-Xmx`" là mức thấp. Mức hiểu cơ chế là biết bộ nhớ thật của process (RSS) luôn lớn hơn heap và gồm những gì, biết JVM đọc giới hạn tài nguyên từ cgroup, và biết số CPU mà JVM nhìn thấy quyết định những gì. Mức production là tính được ngân sách bộ nhớ cho pod, dùng được NMT, và nhận ra latency spike do CPU throttling dù CPU trung bình thấp.

### 9.1. Bài toán cụ thể

Một service chạy với `-Xmx1g` trong pod có `resources.limits.memory: 1Gi`. Heap chưa bao giờ đầy, log không có `OutOfMemoryError`, nhưng pod vẫn bị restart vài lần mỗi ngày, và `kubectl describe pod` ghi `Last State: Terminated, Reason: OOMKilled, Exit Code: 137`. Cùng lúc đó, một service khác có limit 1 CPU bị p99 latency nhảy vọt theo chu kỳ, dù dashboard cho thấy CPU trung bình chỉ 40%. Cả hai đều là bẫy kinh điển của JVM chạy trong container.

### 9.2. Bên trong hoạt động thế nào — đi từng bước

Ta đi qua bốn bước: đo xem process JVM thực sự dùng bao nhiêu bộ nhớ ngoài heap, hiểu exit 137 nghĩa là gì, xem JVM tính kích thước heap từ giới hạn của container ra sao, và cuối cùng là chuyện CPU.

**Cần nhớ:** RSS lớn hơn heap, NMT (Native Memory Tracking), exit 137 = OOMKilled, `MaxRAMPercentage`, CPU throttling, `ActiveProcessorCount`.

**Bước 1: RSS của process lớn hơn heap bao nhiêu?** `-Xmx` chỉ giới hạn heap. Nhưng như sơ đồ ở mục 1, process JVM còn dùng Metaspace, stack của các thread, code cache, direct buffer, cấu trúc dữ liệu của GC, bảng symbol, v.v. Tất cả đều nằm ngoài heap, và kernel tính hết vào memory limit của container.

Để biết chính xác phần ngoài heap là bao nhiêu, dùng **Native Memory Tracking (NMT)**, tính năng của JVM tự theo dõi bộ nhớ native theo từng nhóm. Bật bằng `-XX:NativeMemoryTracking=summary`, rồi xem bằng `jcmd <pid> VM.native_memory summary scale=MB`. Chương trình đo có heap tối đa 512MB (đang dùng khoảng 111MB), 64MB direct buffer (mô phỏng Netty) và 200 thread:

```
Total: reserved=2222MB, committed=268MB
-                 Java Heap (reserved=512MB, committed=111MB)
-                     Class (reserved=1024MB, committed=0MB)
-                    Thread (reserved=225MB, committed=4MB)
                            (threads #224)
                            (stack: reserved=224MB, committed=3MB, peak=3MB)
-                      Code (reserved=242MB, committed=7MB)
-                        GC (reserved=72MB, committed=63MB)
-                     Other (reserved=64MB, committed=64MB)
-                 Metaspace (reserved=64MB, committed=0MB)
```

Mỗi dòng có hai con số, và phân biệt chúng là điều quan trọng nhất khi đọc NMT. **Reserved** là vùng địa chỉ mà JVM đã đặt chỗ trước với hệ điều hành, chưa chắc đã có RAM thật đằng sau. **Committed** là phần đã thực sự được cấp bộ nhớ. Vì vậy tổng reserved 2.222MB nghe đáng sợ nhưng không quan trọng; con số cần nhìn là committed 268MB.

| Dòng | Đọc | Bài học |
|---|---|---|
| `reserved` vs `committed` | Reserved là vùng địa chỉ đã đặt chỗ; **committed** là bộ nhớ thật đã cấp | Thứ kernel đếm cho memory limit là bộ nhớ thật (gần với committed), không phải reserved |
| Java Heap 111MB committed | Phần heap đang dùng | |
| Thread: 224 thread, stack reserved 224MB, committed 3MB | Mỗi thread đặt chỗ khoảng 1MB stack, nhưng chỉ phần stack đã thật sự được dùng tới mới tốn RAM | Thread nhàn rỗi rẻ hơn nhiều so với con số "200 × 1MB". Thread có stack sâu (đệ quy, framework nhiều tầng) thì tốn thật |
| Code 242MB reserved | Code cache, mặc định khoảng 240MB | Phần committed tăng dần theo lượng code được JIT biên dịch |
| GC 63MB committed | Card table, remembered set, bitmap đánh dấu của G1 (mục 3) | Rất đáng kể: ở đây hơn một nửa lượng heap đang dùng |
| Other 64MB | Đúng 64MB direct buffer | Direct buffer không nằm trong heap, nên `-Xmx` không giới hạn nó |
| Total committed 268MB | Gấp khoảng 2,4 lần heap đang dùng | RSS luôn lớn hơn heap |

**Bước 2: exit 137 nghĩa là gì?** Trên Linux, khi một process bị giết bằng tín hiệu, exit code bằng 128 cộng số hiệu tín hiệu. 137 = 128 + 9, và tín hiệu số 9 là **SIGKILL**, tín hiệu giết ngay lập tức mà process không thể bắt hay xử lý. Khi tổng bộ nhớ của container vượt limit, thành phần OOM killer của kernel Linux (tính theo cgroup của container) gửi SIGKILL cho process. JVM không kịp ném exception, không chạy `HeapDumpOnOutOfMemoryError`, không ghi được dòng log nào.

Áp vào bài toán: với `-Xmx1g` trong pod 1Gi, chỉ riêng heap đã có thể chiếm trọn limit. Khi heap được dùng gần hết, heap cộng phần ngoài heap (vài trăm MB như ở bước 1) đã vượt 1Gi, và kernel giết process.

Để so sánh: khi JVM tự phát hiện OOM trong heap và được bật `-XX:+ExitOnOutOfMemoryError`, nó in `Terminating due to java.lang.OutOfMemoryError: Java heap space` rồi thoát với **exit code 3** (đã kiểm chứng). Vì vậy chỉ cần nhìn exit code là phân biệt được hai trường hợp.

**Bước 3: JVM đọc giới hạn từ cgroup và tính kích thước heap thế nào?** **cgroup** (control group) là cơ chế của Linux dùng để giới hạn tài nguyên cho một nhóm process, và đây chính là cách Kubernetes áp memory limit và CPU limit cho container. Từ Java 10 (được backport về 8u191), cờ `-XX:+UseContainerSupport` bật mặc định: JVM đọc memory limit và CPU quota từ cgroup, thay vì nhìn toàn bộ RAM và CPU của máy host.

Nếu bạn không đặt gì, heap tối đa bằng **25%** RAM của container (`MaxRAMPercentage=25`, kiểm chứng bằng `-XX:+PrintFlagsFinal`). Đặt `-XX:MaxRAMPercentage=75` với RAM 1GB thì được `MaxHeapSize = 805306368` byte, tức **768MB** (kiểm chứng bằng cách giả lập RAM với `-XX:MaxRAM=1g`).

Vậy 768MB heap có để lại đủ chỗ cho phần còn lại không? Bảng dưới ước lượng ngân sách cho pod 1Gi:

| Phần | Ước lượng | Ghi chú |
|---|---|---|
| Heap (`MaxRAMPercentage=75`) | 768MB | |
| Metaspace | 80–150MB | Mức của một ứng dụng Spring Boot cỡ vừa; đặt `MaxMetaspaceSize` để chặn |
| Code cache | 30–80MB thực dùng | Reserved 240MB nhưng committed tăng dần |
| Thread stack | 20–60MB thực dùng | 200 thread Tomcat; phụ thuộc độ sâu stack |
| GC + khác | 30–80MB | G1 cần nhiều hơn Serial/Parallel |
| Direct buffer | 0–? | Netty/WebClient: phải tính riêng, giới hạn bằng `MaxDirectMemorySize` |

Cộng các phần ngoài heap lại dễ dàng được 200–300MB. Nghĩa là 75% đã là mức trên cùng; ứng dụng nhiều thread hoặc dùng nhiều direct buffer nên để 60–70%. Không có con số đúng cho mọi ứng dụng: hãy **đo bằng NMT** dưới tải thật rồi mới chỉnh.

**Bước 4: JVM thấy bao nhiêu CPU, và CFS throttling là gì?** `Runtime.availableProcessors()` trả về số CPU lấy từ CPU limit của cgroup. Con số này quan trọng hơn bạn tưởng, vì JVM và thư viện dùng nó để quyết định rất nhiều thứ: số thread GC, kích thước `ForkJoinPool.commonPool` (dùng cho parallel stream và `CompletableFuture` không chỉ định executor), số thread JIT, thread pool mặc định của Netty/Reactor. Và như đã thấy ở mục 4, **dưới 2 CPU thì JVM tự chọn Serial GC**.

Vấn đề thứ hai nằm ở cách Kubernetes thực thi CPU limit. Nó dùng **CFS quota** của Linux (CFS là bộ lập lịch CPU mặc định của Linux): trong mỗi chu kỳ **100ms**, container chỉ được dùng một lượng CPU nhất định, tính **cộng dồn trên mọi thread** của nó. Limit 1 CPU nghĩa là 100ms thời gian CPU cho mỗi chu kỳ 100ms. Dùng hết quota sớm thì cả container bị dừng tới hết chu kỳ, gọi là bị **throttle**. Xem chuyện gì xảy ra khi GC chạy 8 thread song song:

| Thời gian trong chu kỳ | Chuyện gì xảy ra |
|---|---|
| 0 → 12,5ms | 8 thread GC cùng chạy, tiêu 8 × 12,5 = 100ms CPU, hết quota |
| 12,5 → 100ms | **Toàn bộ process bị dừng** (throttled), kể cả thread đang xử lý request |
| 100ms | Chu kỳ mới bắt đầu, quota được nạp lại |

Request nào rơi vào khoảng bị dừng phải chờ thêm tới 87,5ms. Nhưng tính trung bình theo phút thì CPU vẫn chỉ 40%, nên dashboard trông hoàn toàn bình thường. Metric cần theo dõi là tỉ lệ giữa `container_cpu_cfs_throttled_periods_total` (số chu kỳ bị throttle) và `container_cpu_cfs_periods_total` (tổng số chu kỳ).

### 9.3. Vì sao thiết kế như vậy — trade-off

- **Đặt heap theo phần trăm thay vì `-Xmx` cố định.** Một image thường được dùng chung cho nhiều môi trường với memory limit khác nhau, và `MaxRAMPercentage` tự co giãn theo limit của từng nơi. Nếu đặt cả hai, `-Xmx` thắng. Cái giá: bạn phải hiểu phần ngoài heap của ứng dụng mình để chọn phần trăm cho đúng.
- **Mặc định 25% quá thận trọng cho container.** Mặc định này được thiết kế cho máy chạy nhiều process cùng lúc. Container thường chỉ chạy một JVM, nên 25% là lãng phí: container 4GB mà heap chỉ có 1GB. Vì vậy luôn đặt tường minh.
- **Có nên đặt CPU limit không?** Có limit thì các container được cô lập tốt, nhưng dễ bị throttle khi tải bùng nổ ngắn, như GC chạy song song hay JIT lúc khởi động. Nhiều team bỏ CPU limit cho JVM, chỉ đặt CPU request (phần tối thiểu được bảo đảm) và chấp nhận dùng chung phần CPU dư của node. Nếu giữ limit, hãy đặt `-XX:ActiveProcessorCount` khớp với limit để JVM không tạo quá nhiều thread chạy song song. ⚠️ Từ JDK 19 (backport về 17.0.5 và 11.0.17), JVM chỉ dựa vào CPU **limit** (quota) để tính số CPU, không dùng CPU **request** (shares) nữa; nếu không đặt limit, JVM thấy toàn bộ CPU của node.
- **Phiên bản JDK rất quan trọng.** cgroup v2, mặc định trên các bản Linux và Kubernetes mới, chỉ được hỗ trợ từ Java 15 (backport về 11.0.16 và 8u372). JDK cũ hơn chạy trên host cgroup v2 sẽ **mất khả năng nhận biết container mà không cảnh báo gì**: nó nhìn thấy RAM của cả host, tính heap mặc định quá lớn, rồi bị OOMKill. Dùng JDK từ 17 trở lên cho chắc.

### 9.4. Khi chạy thật (production): lỗi hay gặp, triệu chứng, cách phát hiện, cách sửa

**Sự cố 1: OOMKilled exit 137, không có OOM Java.** Chẩn đoán theo các bước:

1. Xác nhận `Reason: OOMKilled` trong `kubectl describe pod`.
2. So metric bộ nhớ của container (working set/RSS) với heap đang dùng (`jvm.memory.used`). Khoảng cách lớn và tăng dần nghĩa là vấn đề nằm ngoài heap.
3. Bật `-XX:NativeMemoryTracking=summary`. Tài liệu Oracle cảnh báo NMT tốn khoảng 5–10% hiệu năng, nên hãy bật có chủ đích, ví dụ trên một vài pod. Sau đó chụp `jcmd <pid> VM.native_memory summary` định kỳ. Hoặc tạo một mốc so sánh bằng `jcmd <pid> VM.native_memory baseline`, rồi vài giờ sau chạy `summary.diff` để thấy nhóm nào tăng.
4. Đếm số thread.

Cách sửa: hạ `MaxRAMPercentage` xuống 65–75%; giới hạn `MaxMetaspaceSize` và `MaxDirectMemorySize`; giới hạn số thread. Nếu NMT không thấy nhóm nào tăng mà RSS vẫn tăng, hãy nghi tới thư viện native, vì bộ nhớ do code native tự `malloc` nằm ngoài tầm theo dõi của NMT. Ví dụ điển hình là `Inflater` của zlib không được gọi `end()`.

**Sự cố 2: latency spike định kỳ dù CPU trung bình thấp.** Dấu hiệu nhận biết: tỉ lệ throttled periods cao; GC log có giá trị `Real` lớn bất thường so với `User` và `Sys` (thread GC phải chờ, mục 3); spike trùng thời điểm GC hoặc lúc khởi động. Cách sửa: bỏ CPU limit hoặc tăng limit; đặt `-XX:ActiveProcessorCount`; giảm `ParallelGCThreads`/`ConcGCThreads` (số thread GC) nếu cần.

**Sự cố 3: heap "tự nhiên" quá lớn hoặc quá nhỏ.** Trước hết, kiểm tra JVM thực sự đang nhìn thấy gì:

```bash
java -XshowSettings:system -version          # Linux: phiên bản cgroup, memory limit, số CPU JVM thấy
java -XX:+PrintFlagsFinal -version | grep -E "MaxHeapSize|UseContainerSupport|ActiveProcessorCount"
jcmd <pid> VM.flags                           # với process đang chạy
```

Lệnh đầu in những gì JVM đọc được từ cgroup. Lệnh thứ hai in giá trị cuối cùng của các cờ liên quan sau khi JVM đã tự tính. Lệnh thứ ba làm điều tương tự cho một process đang chạy.

Cấu hình tham khảo cho Spring Boot trong container, gom lại các khuyến nghị của cả chủ đề này:

```bash
java -XX:MaxRAMPercentage=75.0 -XX:InitialRAMPercentage=75.0 \
     -XX:+UseG1GC -XX:MaxMetaspaceSize=256m \
     -XX:+HeapDumpOnOutOfMemoryError -XX:HeapDumpPath=/dumps -XX:+ExitOnOutOfMemoryError \
     -Xlog:gc*:file=/logs/gc.log:time,uptime,level,tags:filecount=5,filesize=20m \
     -XX:StartFlightRecording=maxage=6h,disk=true,filename=/dumps/app.jfr \
     -jar app.jar
```

Đọc từng dòng: heap ban đầu và tối đa đều bằng 75% RAM container; chỉ định G1 tường minh và chặn Metaspace ở 256MB; tự ghi heap dump và thoát khi OOM; GC log xoay vòng; JFR ghi liên tục, giữ 6 giờ gần nhất trên đĩa.

### 9.5. Chuỗi follow-up interviewer hay hỏi tiếp

**Hỏi: Vì sao RSS lớn hơn `-Xmx`?**
Đáp: Vì `-Xmx` chỉ giới hạn heap. Process còn có Metaspace, thread stack, code cache, direct buffer, cấu trúc của GC (card table, remembered set, bitmap), bảng symbol và string, và thư viện native. Trong lần đo ở trên, tổng committed gấp 2,4 lần heap đang dùng. Muốn định lượng cụ thể thì dùng NMT.

**Hỏi: Exit code 137 và exit code 3 khác gì?**
Đáp: 137 = 128 + 9, nghĩa là process bị SIGKILL; trong Kubernetes thường là OOMKilled do vượt memory limit, và JVM không kịp làm gì. Exit code 3 là JVM tự thoát vì `OutOfMemoryError` khi bật `-XX:+ExitOnOutOfMemoryError`, và trước đó nó đã ghi heap dump nếu bật `HeapDumpOnOutOfMemoryError`. Hai mã dẫn tới hai hướng điều tra: 137 thì nhìn ra ngoài heap, 3 thì nhìn vào trong heap.

**Hỏi: `-XX:MaxDirectMemorySize` mặc định bao nhiêu?**
Đáp: Nếu không đặt, giới hạn direct memory xấp xỉ bằng heap tối đa. Tức là heap 768MB thì direct buffer có thể dùng thêm 768MB nữa, vượt xa một pod 1Gi. Ứng dụng dùng Netty/WebClient nên đặt giá trị cụ thể.

**Hỏi: JVM có biết nó đang chạy trong container không?**
Đáp: Có, từ Java 10 (và 8u191) nhờ `UseContainerSupport` bật mặc định; còn cgroup v2 thì từ Java 15 (backport về 11.0.16 và 8u372). Kiểm tra bằng `java -XshowSettings:system -version` trên Linux. JDK cũ chạy trên host cgroup v2 có thể không nhận ra giới hạn mà cũng không báo gì.

**Hỏi: Pod limit 1 CPU thì có vấn đề gì ngoài throttling?**
Đáp: JVM tự chọn Serial GC vì thấy dưới 2 CPU. `ForkJoinPool.commonPool` có độ song song bằng max(1, số CPU − 1) = 1, nên parallel stream gần như chạy tuần tự. JIT và GC tranh CPU với request. ⚠️ Riêng `CompletableFuture.supplyAsync` không chỉ định executor có một bẫy: trên Java 8 tới 21, khi độ song song của common pool không lớn hơn 1, nó **không dùng common pool mà tạo một thread mới cho mỗi task**, dễ thành hàng trăm thread dưới tải. JDK rất mới (máy tác giả, JDK 26) đã đổi sang một pool bảo đảm độ song song tối thiểu. Thường nên cấp ít nhất 2 CPU cho service JVM, và luôn truyền executor riêng cho `supplyAsync`.

**Hỏi: Có nên chạy nhiều JVM trong một container?**
Đáp: Không nên. Phần trăm heap, số CPU, health check, log và restart policy đều được thiết kế với giả định có một process chính. Một container một JVM thì mọi phép tính ở trên mới đúng.

### 9.6. Trả lời mẫu

**Bản 30 giây.** "Trong container, tôi dùng `MaxRAMPercentage` khoảng 75% thay cho `-Xmx` cố định, vì RSS luôn lớn hơn heap: còn Metaspace, thread stack, code cache, direct buffer và cấu trúc của GC. Pod chết với exit 137 mà log không có OOM là kernel OOMKill, và tôi định lượng phần ngoài heap bằng NMT. Ngoài ra, dưới 2 CPU thì JVM tự chọn Serial GC, và CPU limit thấp gây throttling theo chu kỳ 100ms, làm latency spike dù CPU trung bình thấp."

**Bản 2 phút.** "JVM đọc memory limit và CPU quota từ cgroup từ Java 10, và hỗ trợ cgroup v2 từ Java 15, nên tôi dùng JDK 17 trở lên. Heap mặc định chỉ bằng 25% RAM container, nên tôi luôn đặt `MaxRAMPercentage`, thường 65–75%, để chừa chỗ cho phần ngoài heap. Tôi từng đo bằng NMT một process có heap đang dùng 111MB mà tổng committed là 268MB: cấu trúc GC 63MB, direct buffer 64MB, phần còn lại là thread, code cache và class.

Nếu đặt `-Xmx` bằng memory limit, thì khi heap gần đầy, process đã vượt limit; kernel gửi SIGKILL, exit 137, không có heap dump hay dòng log nào. Trường hợp này khác với exit 3, là khi JVM tự thoát do OOM với `ExitOnOutOfMemoryError`.

Về CPU, số CPU JVM thấy quyết định số thread GC, kích thước ForkJoinPool, và dưới 2 CPU thì JVM tự chọn Serial GC. CFS quota tính theo chu kỳ 100ms, cộng dồn trên mọi thread: 8 thread GC tiêu hết quota 1 CPU trong khoảng 12ms, rồi cả process bị dừng phần còn lại của chu kỳ, tạo latency spike dù CPU trung bình chỉ 40%. Tôi theo dõi tỉ lệ throttled periods, và cân nhắc bỏ CPU limit hoặc đặt `ActiveProcessorCount`.

Cấu hình chuẩn của tôi gồm GC chỉ định tường minh, giới hạn Metaspace và direct memory, heap dump ghi ra volume, ExitOnOutOfMemoryError, GC log xoay vòng và JFR chạy liên tục."

📖 Bản full: [Phần 2 của file 01 (mục 2.6)](../02-jvm/01-jvm-memory-gc.md#phần-2-runtime-data-areas), [Phần 6](../02-jvm/02-classloading-jit-tuning.md#phần-6-jvm-flags-quan-trọng) và [Phần 7 của file 02](../02-jvm/02-classloading-jit-tuning.md#phần-7-jvm-trong-container)

---

## Các câu hỏi nhanh

**Q1. Bốn loại reference trong Java khác nhau thế nào?**
Bốn loại khác nhau ở chỗ chúng giữ object sống mạnh tới đâu.

- **Strong** là reference bình thường. Còn tới được object qua nó thì object không bao giờ bị thu hồi.
- **Soft** (`SoftReference`) giữ object cho tới khi JVM thiếu bộ nhớ, và JVM đảm bảo dọn hết soft reference trước khi ném OOM. Nghe thì hợp để làm cache, nhưng cache sẽ bị xóa hàng loạt đúng lúc tải cao, nên hãy dùng cache có giới hạn như Caffeine.
- **Weak** (`WeakReference`) không giữ object sống: object chỉ còn weak reference trỏ tới sẽ bị thu hồi ở lần GC kế tiếp. Loại này được dùng trong `WeakHashMap` và làm key của `ThreadLocalMap`.
- **Phantom** có `get()` luôn trả `null`. Nó chỉ dùng để được báo khi object đã bị thu hồi, nhằm dọn các tài nguyên liên quan, và là nền tảng của `Cleaner`.

**Q2. Vì sao `finalize()` bị khai tử, thay bằng gì?**
`finalize()` có nhiều vấn đề. Nó không đảm bảo thời điểm chạy, thậm chí không đảm bảo có chạy. Object có finalizer cần ít nhất hai chu kỳ GC mới thu hồi được. Finalizer có thể "hồi sinh" object bằng cách gán `this` vào đâu đó. Và mọi finalizer chạy trên một thread riêng, dễ bị nghẽn. Vì vậy nó bị deprecated từ Java 9 và được đánh dấu để gỡ bỏ (JEP 421, Java 18). Thay thế là `java.lang.ref.Cleaner`, dựa trên phantom reference. Nhưng Cleaner cũng chỉ là lưới an toàn: tài nguyên vẫn phải được đóng tường minh bằng try-with-resources.

**Q3. ThreadLocalMap dùng weak key, vậy sao ThreadLocal vẫn leak?**
Vì chỉ có key là weak. Key của mỗi entry là một `WeakReference` tới object `ThreadLocal`, nhưng **value là strong reference**. Khi object `ThreadLocal` bị thu hồi, key thành `null`, nhưng value vẫn bị giữ theo chuỗi `Thread` → `ThreadLocalMap` → entry, và chỉ được dọn khi map tình cờ dọn các entry cũ (stale entry) trong những lần `get`/`set` sau. Còn với `ThreadLocal` khai báo `static final`, cách dùng phổ biến nhất, thì key không bao giờ bị thu hồi, và value sống cho tới khi thread chết, tức suốt đời thread pool. Vì vậy luôn gọi `remove()` trong `finally`.

**Q4. Compressed oops là gì, vì sao có "ngưỡng 32GB"?**
Trên JVM 64-bit, một reference tự nhiên chiếm 8 byte. **Compressed oops** (oop là "ordinary object pointer", con trỏ tới object) nén nó xuống còn 4 byte. Mẹo nằm ở chỗ mọi object đều được đặt ở địa chỉ chia hết cho 8, nên 3 bit cuối của địa chỉ luôn bằng 0. JVM chỉ cần lưu "địa chỉ chia 8" trong 32 bit, rồi nhân lại với 8 khi dùng. 32 bit biểu diễn được 2^32 giá trị, nhân 8 byte thì ra 32GB địa chỉ. Đặt heap từ khoảng 32GB trở lên thì JVM tắt compressed oops, mọi reference phình lên 8 byte, đến mức một heap 32GB có thể chứa được ít object hơn heap 31GB. Lời khuyên: ở dưới ngưỡng, hoặc vượt hẳn lên (khoảng 48GB trở lên). Kiểm tra bằng `java -Xmx40g -XX:+PrintFlagsFinal -version | grep UseCompressedOops`.

**Q5. String pool nằm ở đâu, có nên dùng `intern()`?**
Từ Java 7, string pool nằm trong heap (trước đó ở PermGen), nên các chuỗi đã intern được GC thu hồi khi không còn ai dùng. Chuỗi literal viết trong code được tự động intern. Gọi `intern()` cho dữ liệu động để tiết kiệm bộ nhớ hiếm khi đáng, vì bảng intern có chi phí tra cứu. Nếu ứng dụng có nhiều chuỗi trùng nội dung (mã tiền tệ, trạng thái đọc từ DB), G1 có cờ `-XX:+UseStringDeduplication`: nó cho các object `String` khác nhau nhưng cùng nội dung dùng chung một mảng `byte[]` bên trong, mà không cần sửa code.

**Q6. "Java Memory Model" có phải là các vùng nhớ của JVM không?**
Không, đây là hai thứ hay bị nhầm. **Các vùng nhớ** (heap, stack, Metaspace) là cách JVM tổ chức bộ nhớ, là nội dung của chủ đề này. **Java Memory Model (JMM)** là đặc tả về **tính nhìn thấy và thứ tự** của các thao tác đọc/ghi giữa các thread: khi nào một thread thấy được giá trị mà thread khác vừa ghi, quan hệ happens-before, và ý nghĩa của `volatile`, `synchronized`, `final`. Interviewer hỏi "memory model" thường là hỏi về JMM, thuộc phần concurrency.

**Q7. `System.gc()` có bắt buộc GC chạy không?**
Theo đặc tả thì không, nó chỉ là gợi ý. Nhưng HotSpot mặc định **có** thực hiện, và với G1 đó là một Full GC dừng toàn bộ ứng dụng (log ghi `Pause Full (System.gc())`). Cờ `-XX:+DisableExplicitGC` bỏ qua lời gọi này (cẩn thận với direct buffer, xem mục 2.4), còn `-XX:+ExplicitGCInvokesConcurrent` biến nó thành một chu kỳ concurrent của G1. Code ứng dụng không nên gọi `System.gc()`.

**Q8. Minor, major, mixed, full GC khác nhau thế nào?**

- **Minor/young GC** chỉ dọn young gen. Nó dừng ứng dụng nhưng ngắn.
- **Mixed GC** (chỉ có ở G1) dọn young cộng thêm một số region Old nhiều rác nhất.
- **Full GC** dọn toàn bộ heap (và cả Metaspace), dừng ứng dụng lâu, và là dấu hiệu cần điều tra. Nguyên nhân hay gặp: Old đầy, evacuation/promotion failure, humongous allocation không tìm đủ region liên tiếp, Metaspace chạm ngưỡng, hoặc có ai gọi `System.gc()`.
- **Major GC** là thuật ngữ bị các tài liệu dùng lẫn lộn: có khi nghĩa là dọn Old, có khi nghĩa là Full GC. Khi trả lời, hãy nói rõ bạn dùng định nghĩa nào.

**Q9. Đọc output `jstat -gcutil <pid> 1000` thế nào?**
Lệnh này in một dòng số liệu mỗi 1000ms. Các cột `S0 S1 E O M CCS` là phần trăm sử dụng của hai Survivor, Eden, Old, Metaspace và Compressed Class Space (phần Metaspace chứa bản mô tả class mà con trỏ class nén trỏ tới). Các cột `YGC/FGC/CGC` là số lần young GC, full GC và concurrent GC. Các cột kết thúc bằng `T` là tổng thời gian tương ứng tính bằng giây, và `GCT` là tổng thời gian GC. Hãy nhìn xu hướng qua nhiều dòng: `O` sau mỗi lần GC lớn tiến dần tới 100% trong khi `FGC` tăng liên tục là sắp OOM; `YGC` tăng rất nhanh là allocation rate cao. Đây là cách nhanh nhất để "bắt mạch" heap khi chưa có dashboard.

**Q10. JFR là gì, có bật trên production được không?**
Java Flight Recorder là "hộp đen máy bay" tích hợp sẵn trong JVM. Nó ghi các sự kiện như mẫu CPU, cấp phát, GC, tranh chấp lock, I/O, exception, nạp class, JIT..., với overhead khoảng 1% (cấu hình `default`) đến 2% (cấu hình `profile`). Vì overhead thấp, bạn có thể bật nó liên tục ở chế độ vòng, chỉ giữ N giờ gần nhất (`-XX:StartFlightRecording=maxage=6h,disk=true`). Khi có sự cố, xuất dữ liệu bằng `jcmd <pid> JFR.dump name=... filename=...`, rồi phân tích bằng JDK Mission Control hoặc `jfr print`. JFR miễn phí trong OpenJDK từ Java 11.

**Q11. `StackOverflowError` và `OutOfMemoryError` khác gì, `-Xss` chỉnh khi nào?**
`StackOverflowError` nghĩa là stack của **một thread** bị tràn vì có quá nhiều frame, gần như luôn do đệ quy vô hạn hoặc quá sâu (kể cả trường hợp `toString` gọi vòng tròn giữa hai entity ở mục 1.4). `OutOfMemoryError` nghĩa là một vùng nhớ dùng chung (heap, Metaspace, direct memory) hoặc một tài nguyên của hệ điều hành đã cạn. `-Xss` (mặc định khoảng 1MB trên Linux x64) chỉ nên tăng khi có đệ quy sâu **hợp lệ**, ví dụ parser hay duyệt cây sâu, và nên giảm khi có rất nhiều thread cần tiết kiệm bộ nhớ đặt chỗ. Tăng `-Xss` không chữa được đệ quy vô hạn.

**Q12. JDK, JRE, JVM khác nhau thế nào?**
**JVM** là máy ảo chạy bytecode; HotSpot là bản cài đặt phổ biến nhất. **JRE** là JVM cộng thư viện chuẩn, đủ để chạy ứng dụng. **JDK** là JRE cộng các công cụ phát triển và chẩn đoán như `javac`, `jcmd`, `jstack`, `jmap`, `jfr`. Từ Java 11, Oracle không còn phát hành JRE riêng. Image container thường dùng bản "JRE" của Temurin, hoặc tự tạo một runtime tối giản bằng `jlink`. Hãy nhớ những image đó có thể **không có `jcmd`**, nên cần chuẩn bị kế hoạch chẩn đoán từ trước.

**Q13. Spring Boot Actuator có endpoint `heapdump`, `threaddump`, có nên mở?**
Chúng có ích khi bạn không vào được container, nhưng **bắt buộc phải bảo vệ**. Heap dump chứa mật khẩu, token và dữ liệu khách hàng, và endpoint heapdump còn làm ứng dụng dừng lâu. Chỉ expose chúng trên một cổng quản trị riêng (`management.server.port`), yêu cầu xác thực, và không mở ra Internet. Thread dump ít nhạy cảm hơn, nhưng vẫn để lộ cấu trúc nội bộ của hệ thống.

**Q14. Biased locking là gì, giờ còn không?**
Biased locking là một tối ưu cũ: JVM ghi ID của thread "sở hữu" vào mark word của object, để thread đó khóa và mở khóa object gần như miễn phí khi không có ai tranh chấp. Với ứng dụng hiện đại có nhiều thread và dùng nhiều `java.util.concurrent`, lợi ích này nhỏ, trong khi chi phí thu hồi bias (khi thread khác muốn khóa, cần một safepoint) lại lớn. Nó bị deprecate và tắt mặc định từ Java 15 (JEP 374), sau đó bị gỡ hẳn khỏi HotSpot. Nếu interviewer nhắc tới, trả lời đúng hiện trạng này là đủ.

**Q15. Có nên đặt `-Xmx` thật lớn cho "chắc ăn"?**
Không. Heap lớn hơn mức cần kéo theo nhiều cái giá. Các pause dừng toàn bộ ứng dụng (Serial/Parallel, Full GC của G1), khi xảy ra, sẽ dài hơn. Heap dump to hơn và lâu hơn. Leak lộ ra muộn hơn, OOM sau một tuần thay vì một ngày. Và trong container, heap lớn lấn vào phần dành cho bộ nhớ ngoài heap, dẫn tới OOMKill. Hãy đặt heap theo lượng dữ liệu sống đo được cộng thêm headroom cho GC (với G1, thường dữ liệu sống không nên chiếm quá khoảng một nửa heap), rồi theo dõi.

---

## Tự kiểm tra

Hãy tự trả lời thành tiếng từng câu, rồi bấm link để đối chiếu.

1. Biến local `int qty` và field `long price` của một object nằm ở đâu? Vì sao câu "primitive nằm trên stack" sai? → [1.2](#12-bên-trong-hoạt-động-thế-nào--đi-từng-bước)
2. `new` trong Java rẻ cỡ nào và vì sao (TLAB, bump-the-pointer)? Vì sao object pooling thường phản tác dụng? → [1.3](#13-vì-sao-thiết-kế-như-vậy--trade-off)
3. Kể vòng đời một object từ Eden tới Old. Tenuring threshold bị hạ khi nào, đọc ở đâu trong log? → [1.2](#12-bên-trong-hoạt-động-thế-nào--đi-từng-bước)
4. `OrderSnapshot(long, String, byte[])` chiếm bao nhiêu byte? `Integer` bao nhiêu? → [1.2](#12-bên-trong-hoạt-động-thế-nào--đi-từng-bước)
5. GC roots gồm những gì? Hai object trỏ vòng lẫn nhau có bị leak không? → [2.2](#22-bên-trong-hoạt-động-thế-nào--đi-từng-bước)
6. Vì sao GC concurrent cần barrier? Kể kịch bản "mất object" và cách SATB chặn nó. → [2.2](#22-bên-trong-hoạt-động-thế-nào--đi-từng-bước)
7. App dừng 800ms nhưng GC log chỉ ghi pause 20ms: bạn nghi gì, kiểm tra bằng gì? → [2.4](#24-khi-chạy-thật-production-lỗi-hay-gặp-triệu-chứng-cách-phát-hiện-cách-sửa)
8. Remembered set giải quyết bài toán gì? Kể một chu kỳ G1 từ young tới mixed qua các dòng log. → [3.2](#32-bên-trong-hoạt-động-thế-nào--đi-từng-bước)
9. Đọc dòng `Pause Young (Normal) (G1 Evacuation Pause) 4M->1M(10M) 1.551ms`. `Evacuation Failure` dẫn tới gì? → [3.2](#32-bên-trong-hoạt-động-thế-nào--đi-từng-bước)
10. Vì sao không đặt `-Xmn` với G1? Humongous object là gì và xử lý thế nào? → [3.4](#34-khi-chạy-thật-production-lỗi-hay-gặp-triệu-chứng-cách-phát-hiện-cách-sửa)
11. Vì sao pause của ZGC không tăng theo heap? Allocation stall là gì? → [4.2](#42-bên-trong-hoạt-động-thế-nào--đi-từng-bước)
12. Chọn GC cho API có SLA p99 chặt, cho job ban đêm, cho pod 1 CPU. → [4.3](#43-vì-sao-thiết-kế-như-vậy--trade-off)
13. Kể từng bước chẩn đoán memory leak, từ đọc message OOM tới xác minh sau khi sửa. Shallow khác retained thế nào? → [5.2](#52-bên-trong-hoạt-động-thế-nào--đi-từng-bước)
14. ThreadLocal trên thread pool gây ra hai vấn đề gì? → [5.4](#54-khi-chạy-thật-production-lỗi-hay-gặp-triệu-chứng-cách-phát-hiện-cách-sửa)
15. Service ăn 100% CPU: kể các lệnh bạn gõ theo thứ tự. Nếu thread nóng là `GC Thread#0` thì sao? → [6.2](#62-bên-trong-hoạt-động-thế-nào--đi-từng-bước)
16. Thread `RUNNABLE` có chắc đang tốn CPU không? Thread chờ `ReentrantLock` ở trạng thái gì? → [6.5](#65-chuỗi-follow-up-interviewer-hay-hỏi-tiếp)
17. Kể ba bước mà một classloader làm khi được xin một class (parent delegation). Vì sao custom loader nên override `findClass` chứ không phải `loadClass`? → [7.2](#72-bên-trong-hoạt-động-thế-nào--đi-từng-bước)
18. `NoSuchMethodError` dù compile thành công: vì sao nổ ở lần gọi đầu chứ không phải lúc khởi động, chẩn đoán và sửa thế nào? → [7.4](#74-khi-chạy-thật-production-lỗi-hay-gặp-triệu-chứng-cách-phát-hiện-cách-sửa)
19. Deoptimization xảy ra khi nào? Kể ví dụ biểu phí VIP và đọc dòng `made not entrant`. → [8.2](#82-bên-trong-hoạt-động-thế-nào--đi-từng-bước)
20. Pod exit 137 không có OOM trong log: giải thích và kể các bước chẩn đoán. CFS throttling gây latency spike thế nào? → [9.2](#92-bên-trong-hoạt-động-thế-nào--đi-từng-bước)
