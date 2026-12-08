# 01. JVM: Kiến trúc, bộ nhớ và Garbage Collection

> Mức độ ưu tiên: ⭐⭐⭐ (rất hay hỏi ở vòng Senior) — Thời gian ôn đề xuất: 6–8 giờ

## Mục lục

- [Checklist kiến thức cần nắm](#checklist-kiến-thức-cần-nắm)
- [Phần 1: Kiến trúc tổng quan của JVM](#phần-1-kiến-trúc-tổng-quan-của-jvm)
- [Phần 2: Runtime data areas](#phần-2-runtime-data-areas)
- [Phần 3: Object layout trong heap](#phần-3-object-layout-trong-heap)
- [Phần 4: Cấp phát object: TLAB, escape analysis](#phần-4-cấp-phát-object-tlab-escape-analysis)
- [Phần 5: Nguyên lý Garbage Collection](#phần-5-nguyên-lý-garbage-collection)
- [Phần 6: Generational GC và vòng đời object](#phần-6-generational-gc-và-vòng-đời-object)
- [Phần 7: Các bộ GC trong HotSpot](#phần-7-các-bộ-gc-trong-hotspot)
- [Phần 8: Reference types: strong, soft, weak, phantom](#phần-8-reference-types-strong-soft-weak-phantom)
- [Phần 9: Memory leak trong Java](#phần-9-memory-leak-trong-java)
- [Phần 10: Các loại OutOfMemoryError](#phần-10-các-loại-outofmemoryerror)
- [Góc nhìn từ .NET](#góc-nhìn-từ-net)
- [Câu hỏi phỏng vấn thường gặp](#câu-hỏi-phỏng-vấn-thường-gặp)
- [Bẫy thường gặp & câu hỏi follow-up](#bẫy-thường-gặp--câu-hỏi-follow-up)
- [Bài tập thực hành](#bài-tập-thực-hành)
- [Tài liệu tham khảo](#tài-liệu-tham-khảo)

## Checklist kiến thức cần nắm

- [ ] Phân biệt được JDK, JRE và JVM, và biết HotSpot là bản cài đặt JVM phổ biến nhất.
- [ ] Kể được ba khối lớn của JVM (Class Loader Subsystem, Runtime Data Areas, Execution Engine) và mỗi khối làm gì.
- [ ] Liệt kê được các vùng nhớ (Heap, Metaspace, JVM Stack, PC Register, Native Method Stack) và nói được vùng nào dùng chung, vùng nào riêng cho từng thread.
- [ ] Mô tả được một stack frame chứa những gì và khi nào xảy ra `StackOverflowError`.
- [ ] Giải thích được vì sao Java 8 bỏ PermGen để chuyển sang Metaspace, và các cờ cấu hình liên quan.
- [ ] Biết String pool và static field nằm ở đâu từ Java 7/8 (trong heap).
- [ ] Vẽ được cấu trúc một object trong heap (mark word, klass pointer, padding) và giải thích compressed oops cùng "ngưỡng 32GB".
- [ ] Giải thích được TLAB, bump-the-pointer và vì sao cấp phát object trong Java rất rẻ; escape analysis và scalar replacement làm gì.
- [ ] Giải thích được GC tìm rác bằng reachability từ GC roots, và vì sao Java không dùng reference counting.
- [ ] So sánh được ba thuật toán mark-sweep, mark-compact, copying; giải thích được tri-color marking và vì sao cần barrier.
- [ ] Giải thích được weak generational hypothesis, vòng đời object qua Eden, Survivor, Old; phân biệt minor, major, full GC; promotion và tenuring threshold.
- [ ] Giải thích được card table / remembered set giúp minor GC không phải quét old gen như thế nào.
- [ ] Giải thích được stop-the-world và safepoint, và vì sao time-to-safepoint có thể làm pause dài.
- [ ] Nói được cơ chế và trường hợp dùng của Serial, Parallel, CMS (đã gỡ), G1, ZGC, Shenandoah.
- [ ] Giải thích được G1: region, humongous object, mixed GC, `MaxGCPauseMillis`.
- [ ] Giải thích được ZGC: colored pointers, load barrier, pause dưới mili giây, Generational ZGC (Java 21).
- [ ] Phân biệt được strong, soft, weak, phantom reference; biết `ReferenceQueue` và `Cleaner` dùng để làm gì.
- [ ] Kể được các nguồn memory leak thường gặp (static collection, ThreadLocal, listener, cache, classloader leak, resource không đóng) và cách chẩn đoán.
- [ ] Phân biệt được các loại `OutOfMemoryError` theo message và biết hướng xử lý từng loại, kể cả trường hợp bị OOMKilled trong container.

---

## Phần 1: Kiến trúc tổng quan của JVM

### 1.1. Bài toán: "viết một lần, chạy mọi nơi" cần một lớp ở giữa

Khi bạn viết C và biên dịch, compiler sinh ra **mã máy** cho đúng một loại CPU và một hệ điều hành. File chạy trên Windows x64 không chạy được trên Linux ARM. Java muốn tránh điều đó: bạn biên dịch một lần, rồi mang file kết quả đi chạy ở bất cứ đâu.

Để làm được, `javac` không sinh mã máy mà sinh ra **bytecode**, tức là một bộ lệnh trung gian, không phụ thuộc CPU, lưu trong file `.class`. Sau đó cần một chương trình chạy trên từng máy cụ thể để đọc bytecode và thực thi nó. Chương trình đó chính là **JVM (Java Virtual Machine)**, "máy ảo Java".

> 💡 **Liên hệ .NET**: đây đúng là mô hình của .NET. `javac` tương đương compiler C# sinh ra **IL** (Intermediate Language), file `.class` tương đương assembly `.dll`, còn JVM tương đương **CLR**. Khái niệm JIT, GC, thế hệ heap bạn đã biết từ .NET phần lớn áp dụng được sang Java, chỉ khác chi tiết.

### 1.2. JDK, JRE, JVM: ba cái tên hay bị nhầm

Ba khái niệm này lồng vào nhau như búp bê Nga:

- **JVM** là phần lõi: cái máy ảo đọc và chạy bytecode. JVM được mô tả bằng một bản đặc tả (JVM Specification), và có nhiều bản cài đặt khác nhau. Phổ biến nhất là **HotSpot**, có trong OpenJDK và Oracle JDK. Ngoài ra còn **OpenJ9** (của Eclipse) và **GraalVM** (dựa trên HotSpot, thêm Graal JIT và khả năng biên dịch thành file chạy native gọi là Native Image). Khi tài liệu này nói "JVM" mà không nói gì thêm, hãy hiểu là HotSpot.
- **JRE (Java Runtime Environment)** là JVM cộng với thư viện chuẩn (`java.lang`, `java.util`...). Đây là thứ đủ để *chạy* một ứng dụng Java. Từ Java 11, Oracle/OpenJDK không phát hành gói JRE riêng nữa; thay vào đó bạn dùng `jlink` để tự tạo một runtime tối giản chỉ chứa những module ứng dụng cần. Một số nhà phân phối (ví dụ Eclipse Temurin) vẫn có bản build JRE.
- **JDK (Java Development Kit)** là JRE cộng với công cụ phát triển: `javac` (compiler), `jar`, và các công cụ chẩn đoán như `jcmd`, `jstack`, `jmap`, `jfr`. Trên server production, có các công cụ chẩn đoán này sẵn sàng là rất có giá trị khi cần điều tra sự cố.

### 1.3. Ba khối lớn bên trong JVM

Bên trong, JVM có ba khối chính. Hãy theo dõi một chương trình đi từ file `.java` đến lúc chạy:

```
   .java ──javac──► .class (bytecode)
                          │
┌─────────────────────────▼─────────────────────────────────────────┐
│                  CLASS LOADER SUBSYSTEM                           │
│  Loading (Bootstrap / Platform / Application) → Linking           │
│  (Verify, Prepare, Resolve) → Initialization                      │
└─────────────────────────┬─────────────────────────────────────────┘
                          ▼
┌───────────────────────────────────────────────────────────────────┐
│                   RUNTIME DATA AREAS                              │
│  Dùng chung giữa các thread:   ┌──────────┐  ┌────────────────┐   │
│                                │   HEAP   │  │  METHOD AREA   │   │
│                                │ (objects)│  │  (Metaspace)   │   │
│                                └──────────┘  └────────────────┘   │
│  Riêng mỗi thread:  ┌──────────┐ ┌────────────┐ ┌──────────────┐  │
│                     │ JVM Stack│ │ PC Register│ │ Native Stack │  │
│                     └──────────┘ └────────────┘ └──────────────┘  │
└─────────────────────────┬─────────────────────────────────────────┘
                          ▼
┌───────────────────────────────────────────────────────────────────┐
│                     EXECUTION ENGINE                              │
│  Interpreter │ JIT Compiler (C1, C2) │ Garbage Collector           │
└─────────────────────────┬─────────────────────────────────────────┘
                          ▼
            JNI ◄──► Native Libraries (.so/.dll)
```

Đọc sơ đồ từ trên xuống:

1. **Class Loader Subsystem** (hệ thống nạp class) tìm file `.class` khi cần, đọc nó vào bộ nhớ, kiểm tra bytecode có hợp lệ không (verify), cấp chỗ cho static field (prepare), nối các tham chiếu tượng trưng thành tham chiếu thật (resolve), rồi chạy khối `static {}` (initialization). Có ba classloader chính xếp tầng: Bootstrap, Platform, Application. Chi tiết nằm ở file `02-classloading-jit-tuning.md`.
2. **Runtime Data Areas** là các vùng nhớ JVM dùng khi chạy chương trình. Có vùng dùng chung cho mọi thread (heap chứa object, Metaspace chứa thông tin class) và vùng riêng cho từng thread (stack, PC register). Phần 2 sẽ đi qua từng vùng.
3. **Execution Engine** là phần thực sự chạy code. Nó gồm **interpreter** (thông dịch từng lệnh bytecode, khởi động nhanh nhưng chạy chậm), **JIT compiler** (biên dịch những đoạn code chạy nhiều thành mã máy để chạy nhanh; HotSpot có hai compiler là C1 và C2), và **Garbage Collector** (tự động thu hồi object không còn dùng).
4. Cuối cùng, **JNI (Java Native Interface)** là cầu nối để code Java gọi thư viện viết bằng C/C++ (file `.so` trên Linux, `.dll` trên Windows).

**Khi phỏng vấn, trả lời gọn như sau:** *"JVM là máy ảo chạy bytecode; JRE là JVM cộng thư viện chuẩn, JDK là JRE cộng công cụ phát triển. Bên trong JVM có ba khối: Class Loader Subsystem nạp và liên kết class, Runtime Data Areas là các vùng nhớ như heap, Metaspace, stack, và Execution Engine gồm interpreter, JIT C1/C2 và garbage collector. Bản cài đặt phổ biến nhất là HotSpot trong OpenJDK."*

---

## Phần 2: Runtime data areas

Khi chương trình chạy, dữ liệu phải nằm ở đâu đó: object bạn `new` ra, biến local trong method, thông tin về class, vị trí lệnh đang chạy. JVM chia bộ nhớ thành các vùng, mỗi vùng có mục đích và vòng đời riêng. Nắm được bức tranh này là nền tảng để hiểu GC, memory leak và các loại `OutOfMemoryError` ở phần sau.

Trước khi đi chi tiết, hãy nhớ một ý quan trọng nhất: **có vùng dùng chung cho mọi thread, có vùng riêng cho từng thread.**

| Vùng | Dùng chung hay riêng | Chứa gì |
|---|---|---|
| Heap | Dùng chung cho mọi thread | Mọi object và mảng tạo bằng `new` |
| Method Area (Metaspace) | Dùng chung cho mọi thread | Thông tin về class: cấu trúc, method, bytecode, constant pool |
| JVM Stack | Mỗi thread một cái riêng | Các stack frame của những method đang chạy |
| PC Register | Mỗi thread một cái riêng | Vị trí lệnh bytecode đang thực thi |
| Native Method Stack | Mỗi thread một cái riêng | Frame của method native (C/C++) |

> 💡 **Hình dung đời thường**: hãy nghĩ JVM như một văn phòng. **Heap** là kho hồ sơ chung, ai cũng vào lấy được, nên khi hai người cùng sửa một hồ sơ thì phải phối hợp (đồng bộ). **Metaspace** là tủ quy trình, ghi cách làm từng loại việc (định nghĩa class). Còn **stack** là cái bàn làm việc riêng của mỗi nhân viên (thread): giấy nháp trên bàn ai người nấy dùng, không ai đụng vào, xong việc thì dọn.

### 2.1. Heap

**Heap** là vùng nhớ **dùng chung** cho mọi thread, chứa **tất cả object và mảng**, tức là mọi thứ bạn tạo bằng `new`. Đây là vùng lớn nhất và là vùng mà Garbage Collector quản lý.

Kích thước heap được điều khiển bằng hai cờ:
- `-Xms`: kích thước ban đầu.
- `-Xmx`: kích thước tối đa. Khi heap đã đạt `-Xmx` mà GC không dọn được chỗ trống cho object mới, JVM ném `OutOfMemoryError: Java heap space`.

Với các GC theo thế hệ (Serial, Parallel, G1, Generational ZGC), heap được chia làm hai phần: **Young Generation** (vùng trẻ, gồm Eden và hai Survivor) cho object mới tạo, và **Old Generation** (vùng già, còn gọi Tenured) cho object sống lâu. Lý do chia như vậy được giải thích ở Phần 6.

```
Heap (GC thế hệ cổ điển, ví dụ Parallel)
┌────────────────────────────────────┬───────────────────────────────┐
│            Young Generation        │        Old Generation         │
│  ┌──────────────┬──────┬──────┐    │                               │
│  │     Eden     │  S0  │  S1  │    │   (object sống lâu)           │
│  └──────────────┴──────┴──────┘    │                               │
└────────────────────────────────────┴───────────────────────────────┘
 Mặc định -XX:NewRatio=2 (Old:Young = 2:1), -XX:SurvivorRatio=8 (Eden:S0:S1 = 8:1:1)
 (G1 không dùng tỉ lệ cố định này mà điều chỉnh động theo region)
```

Với Parallel GC, mặc định `NewRatio=2` nghĩa là Old lớn gấp đôi Young, và `SurvivorRatio=8` nghĩa là Eden lớn gấp 8 lần mỗi Survivor. G1 thì không dùng tỉ lệ cố định này; nó tự điều chỉnh số lượng region dành cho young để đạt mục tiêu pause (Phần 7.4).

Hai thay đổi lịch sử hay bị hỏi:
- Từ **Java 7**, **String pool** (nơi lưu các chuỗi được intern, ví dụ chuỗi literal `"abc"`) chuyển từ PermGen vào heap.
- Từ **Java 8**, **static field** được lưu cùng object `java.lang.Class` trong heap (trước đó nằm trong PermGen).

### 2.2. Method Area / Metaspace

Để tạo object `Order`, JVM cần biết class `Order` có những field nào, method nào, bytecode của từng method là gì. Những thông tin đó gọi là **metadata của class**. JVM spec gọi nơi chứa chúng là **Method Area**, gồm: cấu trúc class, **runtime constant pool** (bảng hằng số và tham chiếu tượng trưng của class), thông tin field/method, và bytecode của method.

Method Area là khái niệm trong đặc tả. HotSpot hiện thực nó theo hai cách khác nhau qua các thời kỳ:

**Java 7 trở về trước: PermGen (Permanent Generation).** PermGen là một phần của heap do GC quản lý, với kích thước cố định đặt bằng `-XX:PermSize` / `-XX:MaxPermSize`. Mặc định khá nhỏ (khoảng 64–82MB tùy nền tảng). Lỗi kinh điển thời đó là `java.lang.OutOfMemoryError: PermGen space`, thường gặp khi redeploy ứng dụng nhiều lần trên Tomcat hoặc khi dùng nhiều thư viện sinh class động (CGLIB, Groovy).

**Java 8 trở đi: Metaspace.** Metadata class được chuyển ra **native memory**, tức bộ nhớ của process nằm ngoài heap Java. Một số điểm cần nhớ:
- Mặc định Metaspace **không giới hạn**, chỉ bị chặn bởi bộ nhớ của máy. Nghe có vẻ tiện, nhưng nếu có leak thì nó sẽ ăn dần hết RAM của container. Vì vậy trong production nên đặt `-XX:MaxMetaspaceSize` để lỗi xuất hiện sớm và rõ ràng.
- `-XX:MetaspaceSize` **không phải** kích thước ban đầu như tên gọi gợi ý. Nó là ngưỡng mà khi Metaspace dùng vượt qua thì JVM kích hoạt GC để thử dọn các class không còn dùng.
- Khi đầy, lỗi là `OutOfMemoryError: Metaspace`.
- **Compressed Class Space**: khi bật compressed class pointers (mặc định trên 64-bit), phần metadata mà object trỏ tới (gọi là klass) được đặt trong một vùng riêng có kích thước giới hạn (`-XX:CompressedClassSpaceSize`, mặc định 1GB). Vùng này đầy thì gặp `OutOfMemoryError: Compressed class space`.

**Vì sao bỏ PermGen?** Bốn lý do:
1. Rất khó đoán kích thước PermGen phù hợp, nên OOM PermGen xảy ra thường xuyên.
2. Oracle gộp HotSpot với JRockit (một JVM khác họ mua lại), và JRockit không có PermGen.
3. Đơn giản hóa GC, vì dọn PermGen cần full GC.
4. Metadata class có vòng đời gắn với classloader đã nạp nó. Quản lý theo từng "chunk" của classloader trong native memory hiệu quả hơn: khi classloader chết thì trả lại cả chunk.

**Khi nào class được dọn khỏi Metaspace?** Một class chỉ được **unload** khi classloader đã nạp nó không còn reachable, nghĩa là classloader đó, mọi class nó đã nạp và mọi instance của các class đó đều không còn ai tham chiếu. Vì thế class do Bootstrap/Platform/Application classloader nạp gần như không bao giờ bị unload. Điều này giải thích "classloader leak" ở Phần 9.5.

### 2.3. JVM Stack

Mỗi thread có **một stack riêng**, được tạo cùng lúc với thread. Stack hoạt động theo kiểu LIFO (vào sau ra trước):

1. Mỗi lần gọi một method, JVM đẩy (push) một **stack frame** mới lên đỉnh stack.
2. Khi method kết thúc (return bình thường hoặc ném exception), frame đó bị lấy ra (pop).

Một stack frame gồm ba phần:
- **Local variable array** (mảng biến local): chứa tham số và biến local của method. Biến kiểu primitive (`int`, `long`...) lưu thẳng giá trị; biến kiểu reference chỉ lưu "con trỏ" tới object nằm trên heap. Với instance method, ô số 0 luôn là `this`.
- **Operand stack** (stack toán hạng): vùng làm việc tạm của các lệnh bytecode. JVM là máy kiểu "stack-based": để tính `a + b`, nó chạy `iload a` (đẩy a lên), `iload b` (đẩy b lên), `iadd` (lấy hai giá trị ra, cộng, đẩy kết quả lên), `istore` (lấy kết quả cất vào biến).
- **Frame data**: tham chiếu tới runtime constant pool của class, thông tin để quay về method gọi, và bảng exception.

Kích thước stack mỗi thread đặt bằng `-Xss` (ví dụ `-Xss512k`; mặc định thường là 1MB trên Linux x64).

Hai lỗi liên quan:
- **`StackOverflowError`**: số frame chồng lên nhau vượt quá dung lượng stack. Nguyên nhân thường gặp là đệ quy vô hạn hoặc quá sâu, `toString()`/`equals()`/`hashCode()` gọi vòng giữa hai object tham chiếu lẫn nhau (ví dụ Lombok `@Data` trên hai entity quan hệ hai chiều), hoặc Jackson serialize quan hệ hai chiều.
- **`OutOfMemoryError: unable to create native thread`**: không xin được bộ nhớ cho stack của thread mới (hoặc chạm giới hạn số thread của hệ điều hành).

Ví dụ đo độ sâu đệ quy:

```java
public class StackDemo {
    static int depth = 0;
    static void recurse() { depth++; recurse(); }   // đệ quy vô hạn, mỗi lần thêm 1 frame
    public static void main(String[] args) {
        try { recurse(); }
        catch (StackOverflowError e) { System.out.println("Depth: " + depth); }
    }
}
```

Chạy chương trình sẽ in ra một dòng như `Depth: 11423` (con số cụ thể tùy máy, thường ở mức vài nghìn đến vài chục nghìn với stack mặc định). Chạy lại với `-Xss4m` thì con số tăng lên rõ rệt, vì stack lớn hơn chứa được nhiều frame hơn. Kết quả có thể dao động giữa các lần chạy vì JIT có thể biên dịch method giữa chừng và frame của code đã biên dịch có kích thước khác frame của interpreter.

> ⚠️ Một hiểu lầm phổ biến: "biến local nằm trên heap". Không phải. **Biến local nằm trên stack**, nhưng **object mà nó trỏ tới thì nằm trên heap** (trừ khi JIT loại bỏ được việc cấp phát nhờ escape analysis, xem Phần 4.2). Riêng **virtual thread** (Java 21) thì khi bị tạm dừng (unmount), các stack frame của nó được chép lên heap.

### 2.4. PC Register

Mỗi thread có một **PC (Program Counter) register** chứa địa chỉ của lệnh bytecode đang thực thi. Nhờ vậy, khi CPU chuyển qua lại giữa các thread, mỗi thread biết mình đang chạy tới đâu. Khi thread đang chạy native method thì giá trị PC là không xác định (undefined).

Một chi tiết hay được hỏi để "bắt bài": PC Register là **vùng duy nhất** mà JVM spec không quy định trường hợp `OutOfMemoryError`, vì kích thước của nó cố định và rất nhỏ.

### 2.5. Native Method Stack

Vùng này phục vụ native method (code C/C++ gọi qua JNI). Đặc tả tách nó riêng, nhưng HotSpot gộp chung native stack với JVM stack thành một.

### 2.6. Bộ nhớ ngoài heap: thứ hay bị quên

Đây là phần **rất quan trọng khi chạy Java trong container**, và là nơi nhiều người mất điểm.

**Bài toán**: bạn chạy service với `-Xmx1g` trong một pod Kubernetes giới hạn 1GB. Heap chưa bao giờ đầy, log không có `OutOfMemoryError`, nhưng pod vẫn bị kill định kỳ với exit code 137. Vì sao?

Vì **tổng bộ nhớ của process JVM (RSS, Resident Set Size) luôn lớn hơn `-Xmx`**. Ngoài heap, process còn dùng:
- **Heap** (tối đa `-Xmx`).
- **Metaspace** và compressed class space.
- **Thread stack**: số thread nhân với `-Xss`. 200 thread Tomcat với stack 1MB là tới 200MB đặt chỗ (bộ nhớ thực dùng thường ít hơn vì chỉ được cấp khi chạm tới).
- **Code cache**: nơi chứa mã máy do JIT sinh ra (`-XX:ReservedCodeCacheSize`, mặc định 240MB khi bật tiered compilation).
- **Direct ByteBuffer**: bộ nhớ ngoài heap cấp bằng `ByteBuffer.allocateDirect`, dùng nhiều trong Netty, NIO, WebClient. Giới hạn bằng `-XX:MaxDirectMemorySize` (mặc định xấp xỉ bằng `-Xmx`).
- **Cấu trúc dữ liệu của GC**: card table, remembered set của G1 (có thể tốn vài phần trăm heap).
- **Symbol table, string table**, bộ nhớ của thư viện native (JNI, zlib, file được mmap).

Muốn biết từng phần tốn bao nhiêu, dùng **Native Memory Tracking (NMT)**: chạy JVM với `-XX:NativeMemoryTracking=summary`, rồi gọi `jcmd <pid> VM.native_memory summary`. Lệnh này in ra từng nhóm (Java Heap, Class, Thread, Code, GC, Internal, Other...) với lượng bộ nhớ đặt chỗ (reserved) và đã cấp thật (committed).

Quay lại bài toán: vì heap chiếm 1GB rồi, phần non-heap cộng thêm làm process vượt limit, và **kernel Linux kill process** (OOMKilled, exit code 137) mà JVM không kịp ném exception nào. Cách cấu hình thường dùng là để heap khoảng **70–75% memory limit** bằng `-XX:MaxRAMPercentage=75.0` thay vì đặt cứng `-Xmx`, để phần còn lại cho non-heap.

**Khi phỏng vấn, trả lời gọn như sau:** *"Vùng dùng chung giữa các thread là heap, chứa mọi object, và Metaspace, chứa metadata class trong native memory từ Java 8 thay cho PermGen. Mỗi thread có stack riêng gồm các frame với biến local và operand stack, cùng PC register và native stack. Ngoài heap, process JVM còn dùng Metaspace, thread stack, code cache, direct buffer, cấu trúc của GC, nên RSS luôn lớn hơn Xmx. Trong container tôi để heap khoảng 75% memory limit và dùng NMT để kiểm tra phần non-heap."*

---

## Phần 3: Object layout trong heap

### 3.1. Bài toán: vì sao `List<Integer>` tốn bộ nhớ hơn `int[]` nhiều lần?

Một `int` chỉ có 4 byte. Nhưng khi bạn bỏ nó vào `List<Integer>`, mỗi phần tử trở thành một object `Integer` riêng, và mỗi object lại có thêm phần "đầu" (header) và phần đệm (padding). Để trả lời được câu hỏi này, và các câu như "`new Object()` chiếm bao nhiêu byte", bạn cần biết một object trông như thế nào trong bộ nhớ.

### 3.2. Cấu trúc một object (HotSpot 64-bit)

```
┌─────────────────────────────────────────────┐
│ Mark Word (8 byte)                          │ hash code, tuổi GC (4 bit), trạng thái lock,
│                                             │ GC flags (nội dung đổi theo trạng thái)
├─────────────────────────────────────────────┤
│ Klass Pointer (4 byte nếu compressed,       │ trỏ tới metadata class trong Metaspace
│                8 byte nếu không)            │
├─────────────────────────────────────────────┤
│ [Array length (4 byte) — chỉ với mảng]      │
├─────────────────────────────────────────────┤
│ Instance data (các field)                   │ JVM có thể sắp xếp lại field để giảm padding
├─────────────────────────────────────────────┤
│ Padding (căn lề bội số của 8 byte)          │
└─────────────────────────────────────────────┘
Header = 12 byte (compressed class pointers) hoặc 16 byte
```

Giải thích từng phần:

1. **Mark Word** (8 byte) là một "ô đa năng". Nội dung của nó thay đổi theo trạng thái của object: có lúc chứa hash code (khi bạn gọi `hashCode()` lần đầu), **tuổi GC** (số lần object sống sót qua minor GC, dùng 4 bit), trạng thái lock khi object được dùng trong `synchronized`, và các cờ của GC.
2. **Klass Pointer** trỏ tới metadata của class trong Metaspace, để JVM biết object này thuộc class nào. Với compressed class pointers (mặc định), nó chỉ chiếm 4 byte.
3. **Array length** (4 byte) chỉ có ở mảng, lưu độ dài mảng.
4. **Instance data** là các field của object. JVM được phép sắp xếp lại thứ tự field (ví dụ để các field `long` cạnh nhau) nhằm giảm khoảng trống.
5. **Padding**: mọi object được căn lề sao cho tổng kích thước là bội số của 8 byte.

Vậy header thông thường là 8 + 4 = **12 byte**. Từ đó:
- `new Object()` chiếm **16 byte**: 12 byte header cộng 4 byte padding để tròn bội số 8.
- `Integer` cũng chiếm **16 byte**: 12 byte header cộng 4 byte cho field `int value`. Tức là gấp 4 lần một `int` trần. Thêm 4 byte cho reference trỏ tới nó trong mảng của `ArrayList`, mỗi phần tử `List<Integer>` tốn khoảng 20 byte so với 4 byte của `int[]`. Đây là lý do boxing tốn bộ nhớ, và vì sao các thư viện như Eclipse Collections, fastutil có collection primitive riêng.

Mark word dùng **4 bit** cho tuổi object, nên tuổi tối đa biểu diễn được là 15. Đó là lý do `-XX:MaxTenuringThreshold` không thể lớn hơn 15 (Phần 6).

### 3.3. Compressed Oops và "ngưỡng 32GB"

**Oop** (ordinary object pointer) là cách HotSpot gọi một reference tới object. Trên máy 64-bit, một reference "tự nhiên" chiếm 8 byte. Nhưng heap của đa số ứng dụng nhỏ hơn nhiều so với không gian địa chỉ 64-bit, nên 8 byte là lãng phí.

**Compressed Oops** (`-XX:+UseCompressedOops`, bật mặc định khi heap nhỏ hơn khoảng 32GB) nén reference xuống còn **4 byte**. Mẹo nằm ở chỗ: vì mọi object đều căn lề 8 byte, địa chỉ của object luôn chia hết cho 8, tức là 3 bit cuối luôn bằng 0. JVM chỉ cần lưu "địa chỉ chia 8" trong 32 bit, khi dùng thì nhân lại với 8 (dịch trái 3 bit). 32 bit đánh số được 2^32 ô, mỗi ô 8 byte, tổng cộng **32GB** địa chỉ.

Hệ quả thực tế: khi bạn đặt `-Xmx` từ 32GB trở lên, compressed oops bị tắt, **mọi reference phình lên 8 byte**. Với ứng dụng nhiều object nhỏ chứa nhiều reference, phần tăng thêm này có thể lớn đến mức **heap 32GB chứa được ít object hơn heap 31GB**. Lời khuyên kinh điển: tránh đặt heap trong khoảng 32GB đến khoảng 48GB; hoặc ở dưới ngưỡng, hoặc vượt hẳn lên.

Bạn kiểm tra JVM có đang dùng compressed oops không bằng `java -Xmx40g -XX:+PrintFlagsFinal -version | grep UseCompressedOops`.

### 3.4. Thay đổi gần đây cần biết

- **Project Lilliput** (JEP 450, experimental ở Java 24) nén object header xuống còn 8 byte với cờ `-XX:+UseCompactObjectHeaders`. Mục tiêu là giảm bộ nhớ cho ứng dụng có nhiều object nhỏ.
- **Biased locking** (một tối ưu cũ, ghi ID của thread "sở hữu" lock vào mark word) bị deprecate và vô hiệu hóa mặc định từ Java 15 (JEP 374), sau đó bị gỡ bỏ ở các bản sau.

Muốn tự xem layout thật của một object, dùng thư viện **JOL** (Java Object Layout) của OpenJDK: `ClassLayout.parseClass(Integer.class).toPrintable()` in ra từng offset, từng field và phần padding.

> 💡 **Liên hệ .NET**: trên x64, object .NET có header 16 byte (sync block index 8 byte + method table pointer 8 byte), tương đương mark word + klass pointer của Java. Khác biệt lớn là .NET có `struct` (value type) nên `List<int>` lưu `int` trực tiếp, không boxing. Java (trước khi có Project Valhalla) không có value type do người dùng định nghĩa, nên `List<Integer>` luôn là danh sách các object.

**Khi phỏng vấn, trả lời gọn như sau:** *"Một object HotSpot 64-bit gồm mark word 8 byte chứa hash, tuổi GC, trạng thái lock; klass pointer 4 byte khi nén; rồi đến field và padding để tròn bội số 8. Nên `new Object()` là 16 byte và `Integer` cũng 16 byte, gấp 4 lần `int`. Compressed oops nén reference còn 4 byte nhờ object căn lề 8 byte, chỉ áp dụng khi heap dưới khoảng 32GB; vượt ngưỡng đó reference thành 8 byte nên tránh heap từ 32 đến khoảng 48GB."*

---

## Phần 4: Cấp phát object: TLAB, escape analysis

### 4.1. Bài toán: hàng nghìn thread cùng `new` một lúc thì sao?

Một web service có 200 thread xử lý request, mỗi request tạo ra hàng trăm object tạm (DTO, String, iterator...). Nếu mỗi lần `new` đều phải khóa (lock) cả heap để tìm chỗ trống, các thread sẽ xếp hàng chờ nhau và cấp phát trở thành nút cổ chai. HotSpot giải quyết bằng hai kỹ thuật: **bump-the-pointer** và **TLAB**.

### 4.2. Các bước khi bạn viết `new Order()`

1. **Kiểm tra class**: class `Order` đã được nạp, liên kết và khởi tạo chưa? Nếu chưa thì chạy class loading trước.
2. **Tính kích thước object**: sau khi class được nạp, JVM biết chính xác object cần bao nhiêu byte (header + field + padding).
3. **Tìm chỗ trong heap**:
   - Khi vùng nhớ đã được dồn gọn (compact), phần đã dùng nằm ở một đầu và phần trống nằm liền một khối ở đầu kia. Lúc này cấp phát chỉ cần lấy vị trí con trỏ "top" hiện tại làm địa chỉ object, rồi tăng con trỏ thêm đúng kích thước object. Kỹ thuật này gọi là **bump-the-pointer** ("đẩy con trỏ"), chỉ tốn vài lệnh máy. Serial, Parallel và G1 dùng cách này ở young gen.
   - Nhưng nếu 200 thread cùng đẩy một con trỏ chung thì vẫn phải đồng bộ. Vì vậy mỗi thread được cấp một vùng nhỏ riêng trong Eden gọi là **TLAB (Thread-Local Allocation Buffer)**. Thread cấp phát trong TLAB của mình bằng bump-the-pointer mà **không cần đồng bộ gì cả**, vì không ai khác dùng vùng đó. Khi TLAB đầy, thread xin một TLAB mới (thao tác này mới cần CAS, tức một lệnh atomic) hoặc cấp phát trực tiếp trong Eden.
   - Object rất lớn có thể được cấp phát thẳng vào Old Gen (Serial/Parallel với `-XX:PretenureSizeThreshold`) hoặc vào **humongous region** (với G1, xem Phần 7.4).
4. **Xóa trắng bộ nhớ** (zeroing): đặt mọi field về giá trị mặc định 0, `null`, `false`. Đây là lý do field chưa gán luôn có giá trị mặc định, khác với biến local.
5. **Thiết lập header**: ghi mark word và klass pointer.
6. **Chạy constructor**: gọi method `<init>` (tên của constructor ở mức bytecode).

> 💡 **Hình dung đời thường**: TLAB giống như mỗi nhân viên được phát sẵn một xấp giấy riêng. Muốn viết thì cứ rút tờ tiếp theo trong xấp của mình, không cần ra quầy xin. Chỉ khi hết xấp mới phải ra quầy (đồng bộ) lấy xấp mới.

**Hệ quả quan trọng**: cấp phát object trong Java **rất rẻ**, chỉ vài chục lệnh máy. Và như bạn sẽ thấy ở Phần 5–6, object chết trẻ gần như không tốn chi phí GC vì copying GC chỉ tốn công cho object còn sống. Do đó kỹ thuật "object pooling" (giữ lại object để tái sử dụng nhằm giảm GC) thường **phản tác dụng** với object nhỏ. Chỉ nên pool những object thật sự đắt để tạo: connection DB, thread, buffer lớn.

### 4.3. Escape analysis: khi JIT xóa luôn việc cấp phát

**Escape analysis** ("phân tích thoát") là một phân tích mà JIT compiler C2 thực hiện để trả lời câu hỏi: object này có "thoát" ra khỏi method (hoặc khỏi thread) tạo ra nó không? Tùy câu trả lời, C2 áp dụng tối ưu khác nhau:

- **NoEscape** (không thoát): object chỉ được dùng bên trong method. C2 có thể áp dụng **scalar replacement** ("thay bằng giá trị vô hướng"): không cấp phát object nữa, mà biến các field của nó thành biến local bình thường, có thể nằm luôn trong thanh ghi CPU.
- **ArgEscape** (thoát qua tham số): object được truyền vào method khác nhưng không thoát khỏi thread hiện tại. C2 có thể áp dụng **lock elision** (bỏ lock): nếu có `synchronized` trên object này thì bỏ đi, vì chắc chắn không thread nào khác nhìn thấy nó.
- **GlobalEscape** (thoát hoàn toàn): object được gán vào static field, được trả về, hoặc được lưu vào nơi thread khác truy cập được. Object được cấp phát bình thường trên heap.

Ví dụ:

```java
int distance(int x1, int y1, int x2, int y2) {
    Point a = new Point(x1, y1); // a và b không thoát khỏi method
    Point b = new Point(x2, y2);
    return Math.abs(a.x() - b.x()) + Math.abs(a.y() - b.y());
}
```

Sau khi method này được C2 biên dịch, có thể không có object `Point` nào được cấp phát cả. C2 thay `a.x()` bằng `x1`, `b.x()` bằng `x2`..., code chạy như thể bạn tự viết `Math.abs(x1 - x2) + Math.abs(y1 - y2)`.

> ⚠️ Hai lưu ý hay bị hỏi lại. Thứ nhất, HotSpot **không** cấp phát object trên stack theo nghĩa đen như nhiều bài viết nói; nó dùng scalar replacement, tức là object biến mất hẳn. Thứ hai, escape analysis bật mặc định (`-XX:+DoEscapeAnalysis`) nhưng **chỉ áp dụng cho code đã được C2 biên dịch**, không áp dụng khi code còn chạy bằng interpreter hay C1.

Nhờ escape analysis, code dùng nhiều object tạm nhỏ (iterator trong vòng for-each, `Optional`, record nhỏ) thường gần như không tốn chi phí cấp phát sau khi đã "nóng".

> 💡 **Liên hệ .NET**: .NET giảm áp lực GC chủ yếu bằng value type (`struct`), `Span<T>` và `stackalloc`, do lập trình viên chủ động chọn. Java không có các công cụ đó, nên dựa vào JIT tự phát hiện bằng escape analysis.

**Khi phỏng vấn, trả lời gọn như sau:** *"Mỗi thread có một TLAB riêng trong Eden, cấp phát chỉ là tăng con trỏ, không cần đồng bộ, nên `new` trong Java rất rẻ. Ngoài ra C2 làm escape analysis: object không thoát khỏi method thì được scalar replacement, tức không cấp phát mà biến field thành biến local; object không thoát khỏi thread thì lock trên nó có thể bị bỏ. Vì cấp phát rẻ và object chết trẻ gần như miễn phí với GC, tôi không pool object nhỏ, chỉ pool connection, thread, buffer lớn."*

---

## Phần 5: Nguyên lý Garbage Collection

### 5.1. Xác định object "rác": reachability

**Bài toán**: GC cần biết object nào còn dùng, object nào có thể thu hồi. Nhưng JVM không thể biết bạn "còn định dùng" một object hay không. Nó chỉ có thể dựa vào một tiêu chí khách quan: **còn ai trỏ tới object này không?**

Có hai cách tiếp cận:

**Cách 1: Reference counting (đếm tham chiếu).** Mỗi object giữ một bộ đếm số reference trỏ tới nó; đếm về 0 thì thu hồi. Java **không dùng** cách này vì hai lý do:
- Không xử lý được **vòng tham chiếu**: A trỏ tới B, B trỏ lại A, nhưng không ai khác trỏ tới cả hai. Bộ đếm của mỗi object vẫn là 1, nên chúng không bao giờ bị thu hồi dù đã vô dụng.
- Tốn chi phí cập nhật bộ đếm mỗi lần gán reference, và trong môi trường đa luồng thì việc cập nhật phải là thao tác atomic, rất đắt.

**Cách 2: Tracing / reachability analysis (phân tích khả năng tiếp cận).** Đây là cách Java dùng:
1. Bắt đầu từ một tập điểm xuất phát chắc chắn còn sống, gọi là **GC roots**.
2. Đi theo mọi reference từ các root, rồi từ các object tìm được lại đi tiếp, giống duyệt đồ thị. Mỗi object gặp trên đường được đánh dấu là "sống".
3. Object nào không được đánh dấu thì là **rác**, dù chúng có trỏ lẫn nhau.

**GC roots gồm những gì?**
1. **Biến local và tham số** trong mọi stack frame của mọi thread đang chạy (kể cả giá trị trên operand stack).
2. **Static field** của các class đã nạp.
3. Các **thread đang sống** (bản thân object `Thread`).
4. **JNI references** (local và global) mà code native đang giữ.
5. Object đang được dùng làm **monitor** trong `synchronized`.
6. Các class do bootstrap/system classloader nạp, và các object nội bộ của JVM (exception dựng sẵn, object `Class` của kiểu primitive...).

```
GC Roots
  │
  ├─► A ──► B ──► C        A, B, C: reachable (sống)
  │
  └─► D
                E ◄──► F    E, F: vòng tham chiếu nhưng không reachable từ root → RÁC
```

Trong sơ đồ, A, B, C, D đi tới được từ root nên sống. E và F trỏ lẫn nhau, nếu dùng reference counting thì cả hai có bộ đếm bằng 1 và sẽ không bao giờ bị thu hồi. Với tracing, không có đường nào từ root tới E hay F, nên cả hai là rác.

> 💡 **Hình dung đời thường**: GC roots giống các cổng vào một khu vườn. Người làm vườn đi từ cổng, theo các lối đi, đánh dấu mọi cây mình tới được. Cây nào không có lối dẫn tới, dù dây leo của nó quấn vào cây khác, đều bị coi là bỏ hoang và được dọn.

Từ đây có một định nghĩa quan trọng: **memory leak trong Java** không phải là "quên giải phóng" như trong C, mà là object **không còn cần dùng nhưng vẫn reachable** từ một GC root, ví dụ vẫn nằm trong một static `Map`. Phần 9 sẽ đi chi tiết.

### 5.2. Ba thuật toán thu hồi cơ bản

Sau khi đánh dấu xong, GC cần giải phóng vùng nhớ của rác. Có ba cách chính:

**Mark-Sweep (đánh dấu rồi quét).** Đánh dấu object sống, sau đó quét toàn bộ vùng nhớ và đưa chỗ của object chết vào một danh sách vùng trống (free-list). Ưu điểm là không phải di chuyển object. Nhược điểm là bộ nhớ bị **phân mảnh** (fragmentation): chỗ trống nằm rải rác thành nhiều mảnh nhỏ, có thể tổng chỗ trống đủ nhưng không mảnh nào đủ lớn cho một object to. Cấp phát cũng chậm hơn vì phải tìm trong free-list thay vì bump-the-pointer.

**Mark-Compact (đánh dấu rồi dồn).** Đánh dấu xong thì dồn tất cả object sống về một đầu vùng nhớ, phần còn lại là một khối trống liền mạch. Không phân mảnh, cấp phát lại dùng được bump-the-pointer. Nhưng chậm, vì phải di chuyển object và cập nhật mọi reference trỏ tới chúng.

**Copying (sao chép).** Chia vùng nhớ làm hai nửa, chỉ dùng một nửa. Khi GC, sao chép các object sống sang nửa kia (xếp liền nhau), rồi coi toàn bộ nửa cũ là trống. Điểm mấu chốt: **chi phí chỉ tỉ lệ với số object sống**, không phụ thuộc số object chết. Nếu 98% object đã chết thì chỉ phải copy 2%. Nhược điểm là lãng phí một nửa không gian. Young gen giảm lãng phí này bằng cách chia Eden và hai Survivor theo tỉ lệ 8:1:1, nên chỉ lãng phí 10%.

| Thuật toán | Cách làm | Ưu điểm | Nhược điểm |
|---|---|---|---|
| **Mark-Sweep** | Đánh dấu object sống, quét và giải phóng object chết tại chỗ | Không phải di chuyển object | Bộ nhớ bị phân mảnh; cấp phát phải tìm trong free-list nên chậm hơn |
| **Mark-Compact** | Đánh dấu rồi dồn object sống về một đầu | Không phân mảnh | Chậm vì phải di chuyển object và cập nhật reference |
| **Copying** | Sao chép object sống sang vùng khác rồi xóa cả vùng cũ | Rất nhanh khi tỉ lệ sống thấp, không phân mảnh | Tốn thêm không gian (Survivor giảm bằng tỉ lệ 8:1:1) |

**Mỗi vùng dùng thuật toán nào?**
- **Young gen** dùng **copying**, vì đa số object ở đây đã chết, nên chỉ phải copy rất ít.
- **Old gen** dùng **mark-sweep** (CMS), **mark-compact** (Serial Old, Parallel Old, full GC của G1), hoặc **copying theo từng region** (mixed GC của G1, ZGC, Shenandoah). Kiểu copying theo region còn gọi là **evacuation** ("sơ tán"): chuyển object sống ra khỏi một region để giải phóng nguyên region đó.

### 5.3. Tri-color marking: đánh dấu trong khi ứng dụng vẫn chạy

**Bài toán**: đánh dấu một heap 16GB có thể mất hàng trăm mili giây đến vài giây. Nếu dừng toàn bộ ứng dụng trong lúc đó thì latency rất tệ. Các GC hiện đại (CMS, G1, ZGC, Shenandoah) muốn đánh dấu **đồng thời** (concurrent) trong khi ứng dụng vẫn chạy. Nhưng ứng dụng (trong ngữ cảnh GC gọi là **mutator**, "kẻ làm thay đổi") vẫn liên tục thay đổi reference trong lúc GC đang duyệt. Làm sao để không đánh dấu sai?

Để lý luận, GC dùng mô hình **tri-color marking** (đánh dấu ba màu):
- **Trắng**: chưa được thăm. Kết thúc quá trình mà vẫn trắng thì là rác.
- **Xám**: đã được thăm, nhưng chưa duyệt hết các reference con của nó.
- **Đen**: đã được thăm và đã duyệt hết các con.

Quá trình: các root được tô xám; GC lấy từng object xám, tô các con của nó thành xám, rồi tô chính nó thành đen; lặp lại đến khi không còn object xám.

**Lỗi có thể xảy ra**: giả sử GC đã duyệt xong object A (đen). Trong lúc đó ứng dụng làm hai việc: (1) gán `A.field = C` với C đang trắng, và (2) xóa reference duy nhất từ một object xám tới C. Khi đó C chỉ còn được trỏ từ A, mà A đã đen nên GC sẽ không quay lại duyệt A. C vẫn trắng đến cuối và **bị thu hồi nhầm trong khi vẫn đang được dùng** (lỗi "lost object"). Đây là lỗi nghiêm trọng nhất một GC có thể mắc.

Giải pháp là **barrier**: một đoạn code nhỏ do JIT chèn vào mỗi lần ứng dụng đọc hoặc ghi reference, để báo cho GC biết có thay đổi. Có ba trường phái:
- **Incremental update** (CMS dùng): khi một object đen được gán thêm reference tới object trắng, ghi nhận lại để sau đó quét lại.
- **SATB (Snapshot-At-The-Beginning)** (G1 và Shenandoah dùng): trước khi một reference bị ghi đè, ghi nhận giá trị cũ của nó (pre-write barrier). Nhờ vậy GC coi như đang đánh dấu trên "ảnh chụp" heap tại thời điểm bắt đầu marking: mọi object sống lúc đó đều được giữ lại.
- **ZGC** dùng **load barrier** kết hợp **colored pointers** (xem Phần 7.5): kiểm tra ngay khi ứng dụng đọc một reference từ heap.

### 5.4. Stop-the-world (STW) và safepoint

**Stop-the-world (STW)** là khoảng thời gian mà **mọi thread ứng dụng bị dừng** để GC làm một số pha nhất định, ví dụ young GC của G1, hay pha initial mark và remark. Ngay cả GC "concurrent" cũng có vài pha STW ngắn. Đây chính là nguồn gốc của "GC pause" gây ra các đỉnh latency (latency spike) mà bạn thấy trên dashboard.

Nhưng JVM không thể dừng một thread ở bất kỳ lệnh nào. Để GC làm việc an toàn, nó phải biết chính xác ô nào trên stack và thanh ghi nào đang chứa reference. Thông tin này chỉ được ghi lại ở một số điểm nhất định trong code, gọi là **safepoint**. JIT chèn các lệnh "safepoint poll" (kiểm tra xem JVM có đang yêu cầu dừng không) ở những vị trí như cuối vòng lặp hay khi return từ method.

Quy trình một lần STW:
1. JVM bật cờ "yêu cầu safepoint".
2. Mỗi thread đang chạy, khi tới lệnh poll gần nhất, thấy cờ và tự dừng lại.
3. Khi **tất cả** thread đã dừng, GC (hoặc thao tác VM khác) bắt đầu làm việc.
4. Xong việc, JVM cho tất cả thread chạy tiếp.

Safepoint không chỉ dùng cho GC. Deoptimization (hủy mã đã JIT, xem file 02), lấy thread dump, định nghĩa lại class (hot swap) và một số lệnh `jcmd` cũng cần đưa JVM về safepoint.

**Time-to-safepoint (TTSP)** là thời gian từ lúc JVM yêu cầu đến khi thread cuối cùng dừng lại. Đây là một cái bẫy: một vòng lặp đếm bằng `int` (counted loop) rất dài có thể bị JIT tối ưu bỏ luôn lệnh poll bên trong. Thread chạy vòng lặp đó sẽ không dừng cho tới khi vòng lặp xong, và **cả JVM phải chờ nó**, dù GC chỉ cần vài mili giây. Từ Java 10, kỹ thuật **loop strip mining** (chia vòng lặp lớn thành các đoạn nhỏ có poll ở giữa, liên quan cờ `-XX:+UseCountedLoopSafepoints`, bật mặc định với G1/ZGC) giảm nhẹ vấn đề này.

Muốn xem safepoint tốn bao lâu, bật log `-Xlog:safepoint`.

> 💡 **Hình dung đời thường**: safepoint giống việc kiểm kê kho. Quản lý thông báo "mọi người dừng tay để kiểm kê", nhưng mỗi nhân viên phải làm xong thao tác đang dở (đặt thùng hàng xuống) mới dừng được. Nếu có một người đang khiêng một chuỗi 1.000 thùng liên tục mà không chịu đặt xuống giữa chừng, cả kho phải đứng chờ người đó.

**Khi phỏng vấn, trả lời gọn như sau:** *"Java xác định rác bằng reachability: từ GC roots như biến local trên stack, static field, thread sống, JNI reference, duyệt đồ thị; object không tới được là rác, kể cả khi chúng trỏ vòng lẫn nhau, đó là lý do không dùng reference counting. Có ba thuật toán: mark-sweep bị phân mảnh, mark-compact chậm, copying nhanh khi ít object sống nên dùng cho young gen. GC concurrent dùng tri-color marking với barrier như SATB của G1 hay load barrier của ZGC để không thu hồi nhầm. Các pha STW chỉ bắt đầu khi mọi thread đã vào safepoint, nên time-to-safepoint dài cũng gây pause."*

---

## Phần 6: Generational GC và vòng đời object

### 6.1. Bài toán và quan sát thực tế

Nếu mỗi lần GC đều phải đánh dấu toàn bộ heap vài chục GB thì rất tốn kém. May thay, có một quan sát thực nghiệm đúng với hầu hết ứng dụng, gọi là **weak generational hypothesis** (giả thuyết thế hệ yếu):

1. **Hầu hết object chết trẻ.** Biến tạm, DTO của một request, iterator, String trung gian khi nối chuỗi... đều vô dụng chỉ sau vài mili giây.
2. **Rất ít reference đi từ object già tới object trẻ.**

**Ý tưởng**: chia heap thành các thế hệ. GC vùng trẻ **thường xuyên**; việc này rẻ vì phần lớn object trong đó đã chết, và copying GC chỉ tốn công cho số ít còn sống. Vùng già thì GC **hiếm khi**, vì object ở đó đã chứng tỏ là sống lâu.

> 💡 **Hình dung đời thường**: giống cách bạn dọn bàn làm việc. Giấy nháp trên bàn (young gen) thì dọn hằng ngày, phần lớn vứt đi, chỉ vài tờ quan trọng được giữ lại. Thứ gì giữ qua vài lần dọn thì cho vào tủ hồ sơ (old gen), và tủ hồ sơ thì vài tháng mới sắp xếp lại một lần.

### 6.2. Vòng đời của object

```
new Object()
     │
     ▼
   Eden ──(Eden đầy → Minor GC)──► object sống được copy sang Survivor "to" (tuổi = 1)
                                     │
   S0 ◄──────── hoán đổi vai trò ───► S1   (mỗi minor GC: sống sót → copy sang survivor kia, tuổi++)
                                     │
               tuổi ≥ tenuring threshold (tối đa 15, động)
               hoặc Survivor không đủ chỗ (premature promotion)
                                     ▼
                                Old Generation ──(đầy)──► Major/Full GC
```

Đi từng bước:

1. Object mới được cấp phát trong **Eden** (trong TLAB của thread).
2. Khi Eden đầy, một **minor GC** xảy ra. Các object còn sống trong Eden được copy sang một vùng Survivor (gọi là "to"), và tuổi của chúng được đặt bằng 1. Toàn bộ Eden sau đó được coi là trống.
3. Hai vùng Survivor S0 và S1 luôn có một vùng trống. Ở mỗi minor GC tiếp theo, object sống trong Eden và trong Survivor đang dùng ("from") được copy sang Survivor còn lại ("to"), tuổi tăng thêm 1. Sau đó hai vùng đổi vai trò cho nhau.
4. Khi tuổi của object đạt **tenuring threshold** (ngưỡng "lên lão"), nó được chuyển sang **Old Generation**. Việc chuyển này gọi là **promotion**. Object cũng bị promote sớm nếu Survivor không đủ chỗ chứa, trường hợp này gọi là **premature promotion** và là dấu hiệu Survivor quá nhỏ.
5. Khi Old gen đầy, một lần GC lớn hơn (major GC hoặc full GC) sẽ dọn nó.

**Tenuring threshold là động.** `-XX:MaxTenuringThreshold` chỉ là giới hạn trên (tối đa 15, vì tuổi được lưu trong 4 bit của mark word). JVM tự điều chỉnh ngưỡng thực tế: nếu tổng kích thước các object cùng một tuổi trở lên trong Survivor vượt `TargetSurvivorRatio` (mặc định 50% dung lượng Survivor), thì mọi object có tuổi đó trở lên sẽ được promote ngay, để Survivor không bị tràn.

### 6.3. Thuật ngữ GC: minor, major, mixed, full

| Thuật ngữ | Ý nghĩa |
|---|---|
| **Minor GC / Young GC** | Chỉ dọn young gen. Với Serial, Parallel và G1, nó luôn là STW nhưng thường ngắn vì ít object sống |
| **Major GC / Old GC** | Dọn old gen. Lưu ý: cách dùng thuật ngữ này không thống nhất giữa các tài liệu |
| **Mixed GC** (riêng G1) | Dọn young gen cộng thêm một số region old có nhiều rác nhất |
| **Full GC** | Dọn toàn bộ heap (và cả Metaspace). Thường là STW dài, và là dấu hiệu cần điều tra |

> ⚠️ Vì "major GC" và "full GC" bị dùng lẫn lộn trong nhiều tài liệu, khi phỏng vấn hãy nói rõ định nghĩa bạn đang dùng. Ví dụ: "theo nghĩa tôi dùng, full GC là dọn toàn heap, STW".

**Nguyên nhân Full GC thường gặp**:
- Old gen đầy.
- **Promotion failure**: minor GC muốn promote object sang old nhưng old không còn đủ chỗ.
- Với G1: **evacuation failure** (còn gọi to-space exhausted), tức là không còn region trống để copy object sống sang.
- Cấp phát humongous object (G1) mà không có đủ region liên tiếp.
- Metaspace chạm ngưỡng.
- Code gọi `System.gc()`. Có thể tắt bằng `-XX:+DisableExplicitGC`, nhưng phải cẩn thận vì việc dọn direct buffer đôi khi dựa vào nó. Với G1, `-XX:+ExplicitGCInvokesConcurrent` là lựa chọn an toàn hơn: biến `System.gc()` thành một chu kỳ concurrent thay vì full GC STW.

### 6.4. Card table và remembered set

**Bài toán**: minor GC chỉ muốn quét young gen. Nhưng nếu một object trong old gen trỏ tới một object trong young gen, thì object trẻ đó **đang sống**, và minor GC phải biết điều này. Tức là reference từ old sang young cũng đóng vai trò như GC root đối với minor GC. Nếu phải quét toàn bộ old gen để tìm những reference đó thì minor GC mất hết ý nghĩa "rẻ".

**Giải pháp: card table.**
1. Old gen được chia thành các ô nhỏ 512 byte gọi là **card**. Card table là một mảng byte, mỗi byte đại diện cho một card.
2. Mỗi khi ứng dụng ghi một reference vào field của một object, JIT chèn thêm một **write barrier** (đoạn code nhỏ chạy kèm lệnh gán) để đánh dấu card chứa object đó là "dirty" (bẩn).
3. Khi minor GC chạy, nó chỉ cần quét các object nằm trong các card dirty để tìm reference trỏ vào young gen, thay vì quét toàn bộ old gen.

Nhờ quan sát thứ hai của weak generational hypothesis (ít reference từ già sang trẻ), số card dirty thường ít.

G1 mở rộng ý tưởng này thành **remembered set** (RSet) cho từng region: mỗi region ghi lại "những region nào có reference trỏ vào tôi". Nhờ vậy G1 có thể dọn bất kỳ tập region nào mà không cần quét cả heap. Cái giá là bộ nhớ: remembered set có thể tốn vài phần trăm heap.

**Khi phỏng vấn, trả lời gọn như sau:** *"Generational GC dựa trên quan sát hầu hết object chết trẻ. Object được cấp phát ở Eden; minor GC copy object sống sang Survivor và tăng tuổi; đủ tuổi theo tenuring threshold, tối đa 15 vì tuổi lưu trong 4 bit mark word, hoặc Survivor tràn thì promote sang Old. Minor GC rẻ vì chỉ tốn công cho object sống. Để không phải quét old gen tìm reference sang young, JVM dùng write barrier đánh dấu card table, G1 thì dùng remembered set theo region. Full GC thường do old đầy, promotion hoặc evacuation failure, humongous allocation, hoặc `System.gc()`."*

---

## Phần 7: Các bộ GC trong HotSpot

HotSpot có nhiều bộ GC (collector), mỗi bộ đánh đổi khác nhau giữa ba mục tiêu:
- **Throughput** (thông lượng): tỉ lệ thời gian CPU dành cho ứng dụng so với tổng thời gian. Throughput 99% nghĩa là chỉ 1% thời gian dành cho GC.
- **Latency** (độ trễ): độ dài của từng lần pause. Một API có SLA p99 dưới 50ms không chấp nhận được pause 500ms.
- **Footprint** (dấu chân bộ nhớ): tổng bộ nhớ cần dùng, kể cả cấu trúc phụ của GC.

Không có GC nào tối ưu cả ba cùng lúc. Người ta gọi đây là "tam giác bất khả" (GC trilemma) của GC. Chọn GC là chọn xem bạn hy sinh cái gì.

### 7.1. Bảng tổng quan

Bảng dưới đây để ôn nhanh; từng GC được giải thích bằng lời ở các mục tiếp theo.

| GC | Cờ bật | Young | Old | Pause | Throughput | Heap phù hợp | Ghi chú |
|---|---|---|---|---|---|---|---|
| **Serial** | `-XX:+UseSerialGC` | Copying, 1 thread | Mark-compact, 1 thread | Dài (STW) | Thấp khi heap lớn | Nhỏ (dưới ~100MB), 1 CPU | Được chọn mặc định khi JVM thấy máy "client-class" (dưới 2 CPU hoặc dưới 1792MB RAM), **rất hay gặp trong container nhỏ** |
| **Parallel** | `-XX:+UseParallelGC` | Copying, nhiều thread | Mark-compact, nhiều thread | Dài (STW) nhưng nhanh hơn Serial | **Cao nhất** | Vừa đến lớn | Mặc định của Java 8 trên máy server-class. Hợp batch, xử lý dữ liệu |
| **CMS** | `-XX:+UseConcMarkSweepGC` | ParNew | Concurrent mark-sweep | Ngắn | Trung bình | Vừa | Deprecated ở Java 9, **gỡ bỏ ở Java 14** (JEP 363). Bị phân mảnh, có lỗi concurrent mode failure |
| **G1** | `-XX:+UseG1GC` | Theo region, copying | Concurrent mark + mixed evacuation | Có mục tiêu (mặc định 200ms) | Tốt | Vừa đến lớn (vài GB đến hàng chục GB) | **Mặc định từ Java 9** |
| **ZGC** | `-XX:+UseZGC` | Có thế hệ từ Java 21 (bật bằng cờ), mặc định từ Java 23 | Concurrent hoàn toàn | **Dưới 1ms**, không tăng theo heap | Giảm nhẹ (vài phần trăm) | Lớn, tới 16TB | Production-ready từ Java 15 |
| **Shenandoah** | `-XX:+UseShenandoahGC` | Không thế hệ (chế độ thế hệ experimental từ 21+) | Concurrent compaction | Rất ngắn | Giảm nhẹ | Vừa đến lớn | Production-ready từ Java 15; có trong bản build OpenJDK của Red Hat, Temurin..., **không có trong Oracle JDK** |
| **Epsilon** | `-XX:+UnlockExperimentalVMOptions -XX:+UseEpsilonGC` | Không thu hồi gì | Không có | 0 | Không áp dụng | Không áp dụng | Chỉ để đo hiệu năng hoặc job cực ngắn (Java 11) |

### 7.2. Serial GC

Serial GC dùng **một thread duy nhất** làm mọi việc GC, và dừng toàn bộ ứng dụng (STW) trong lúc đó. Young gen dùng copying, old gen dùng mark-compact. Nó đơn giản và có overhead thấp nhất (không cần barrier phức tạp, không có thread GC chạy nền). Phù hợp ứng dụng nhỏ, công cụ dòng lệnh, container chỉ có 1 CPU.

> ⚠️ **Bẫy container**: một pod Kubernetes có limit 1 CPU và 1GB RAM. JVM nhìn thấy "dưới 2 CPU" nên coi đây là máy client-class và **tự chọn Serial GC**, không phải G1. Khi heap lớn dần, các pause STW một thread trở nên dài bất ngờ. Nhiều người không hề biết service của mình đang chạy Serial GC. Cách phòng: chỉ định GC tường minh bằng cờ, hoặc cấp ít nhất 2 CPU. Kiểm tra GC đang dùng bằng `java -XX:+PrintCommandLineFlags -version` hoặc xem dòng đầu GC log.

### 7.3. Parallel GC (Throughput collector)

Parallel GC giống Serial về thuật toán, nhưng dùng **nhiều thread GC chạy song song**, nên mỗi lần pause ngắn hơn Serial trên máy nhiều nhân. Vẫn là STW hoàn toàn: khi GC chạy, ứng dụng dừng hẳn. Đổi lại, nó không tốn chi phí cho các barrier phức tạp hay thread chạy nền, nên đạt **throughput cao nhất** trong các GC.

Các cờ thường dùng: `-XX:ParallelGCThreads` (số thread GC), `-XX:MaxGCPauseMillis` (mục tiêu pause), `-XX:GCTimeRatio` (mục tiêu tỉ lệ thời gian GC).

Phù hợp với batch job, ETL, xử lý dữ liệu ban đêm, nơi tổng thời gian chạy quan trọng hơn từng lần pause, và pause vài trăm mili giây đến vài giây là chấp nhận được.

### 7.4. G1 (Garbage-First)

G1 là GC mặc định từ Java 9 và là điểm khởi đầu tốt cho đa số web service.

**Ý tưởng chính: chia heap thành nhiều region nhỏ bằng nhau** thay vì hai khối Young/Old liền mạch.

```
Heap chia thành các region bằng nhau (1MB – 32MB, lũy thừa 2, mục tiêu ~2048 region;
Java 18+ cho phép tới 512MB qua -XX:G1HeapRegionSize)
┌───┬───┬───┬───┬───┬───┬───┬───┐
│ E │ E │ S │ O │ O │ H │ H │   │   E = Eden, S = Survivor, O = Old,
├───┼───┼───┼───┼───┼───┼───┼───┤   H = Humongous (object ≥ 50% region size,
│ O │   │ E │ O │ E │   │ O │ S │       chiếm 1 hoặc nhiều region liên tiếp),
└───┴───┴───┴───┴───┴───┴───┴───┘   trống = Free
```

Mỗi region có thể đóng vai Eden, Survivor, Old hoặc Humongous, và **vai trò thay đổi động**: một region đang là Eden, sau khi được dọn sạch, có thể trở thành Old ở lần sau. Nhờ vậy:

- **Young gen không có kích thước cố định.** G1 tự tăng giảm số region young để đạt **mục tiêu pause** `-XX:MaxGCPauseMillis` (mặc định **200ms**). Nhiều region young thì mỗi lần young GC lâu hơn; ít thì GC thường xuyên hơn. G1 tự cân bằng.
- Vì vậy **không nên đặt `-Xmn` hay `NewRatio` với G1**. Làm vậy sẽ khóa cứng kích thước young gen và G1 mất khả năng tự điều chỉnh để đạt mục tiêu pause.
- **"Garbage-First"** nghĩa là: trong ngân sách thời gian pause cho phép, G1 ưu tiên dọn những region có **nhiều rác nhất** trước, vì dọn chúng được nhiều chỗ trống nhất với ít công copy nhất.

**Một chu kỳ G1 diễn ra như sau:**

1. **Young-only phase**: G1 chạy các young GC (STW, nhiều thread song song), copy object sống từ Eden và Survivor sang Survivor mới hoặc sang Old.
2. Khi tỉ lệ old gen trên heap vượt **IHOP** (Initiating Heap Occupancy Percent, mặc định 45%, và có cơ chế adaptive IHOP tự điều chỉnh ngưỡng), G1 bắt đầu một chu kỳ đánh dấu:
   - **Concurrent Start**: đi kèm một lần young GC, đánh dấu các root.
   - **Concurrent Marking**: duyệt đồ thị object **đồng thời** với ứng dụng, dùng SATB (Phần 5.3).
   - **Remark** (STW): hoàn tất việc đánh dấu.
   - **Cleanup** (STW): giải phóng ngay những region hoàn toàn rỗng, và tính toán region nào đáng dọn.
3. **Space-reclamation phase**: G1 chạy các **mixed GC**, mỗi lần evacuate young gen cộng thêm một số region old có nhiều rác nhất.
4. Nếu tất cả những việc trên không theo kịp tốc độ cấp phát (evacuation failure, không đủ chỗ cho humongous object), G1 phải chạy **Full GC**. Từ Java 10, full GC của G1 chạy song song nhiều thread (JEP 307); trước đó nó chỉ chạy một thread và rất chậm.

**Hai vấn đề hay gặp với G1:**

- **Humongous allocation**: object có kích thước từ 50% region trở lên (ví dụ một mảng byte lớn, `StringBuilder` lớn, response JSON lớn được dựng trong bộ nhớ) được gọi là **humongous object**. Nó được cấp phát thẳng vào một hoặc nhiều region liên tiếp dành riêng, gây lãng phí (phần thừa của region cuối bỏ trống) và có thể gây full GC khi không tìm được đủ region liên tiếp. Cách xử lý: tăng `-XX:G1HeapRegionSize` để object đó không còn là humongous, hoặc sửa code để tránh dựng object lớn (dùng streaming).
- **To-space exhausted / evacuation failure**: khi GC cần copy object sống mà không còn region trống. Cách xử lý: tăng heap, giảm IHOP để chu kỳ marking bắt đầu sớm hơn, hoặc tăng `-XX:G1ReservePercent` (phần heap để dành).

Một tính năng nhỏ: **String deduplication** (`-XX:+UseStringDeduplication`). Ban đầu chỉ có ở G1, từ Java 18 mở rộng cho các GC khác. Nó tìm các `String` khác nhau nhưng nội dung giống nhau và cho chúng dùng chung mảng `byte[]` bên trong, tiết kiệm bộ nhớ khi ứng dụng có nhiều chuỗi trùng (ví dụ mã tiền tệ, trạng thái đơn hàng đọc từ DB).

### 7.5. ZGC

**Mục tiêu của ZGC**: pause **dưới 1ms** bất kể heap lớn cỡ nào, từ vài trăm MB đến 16TB.

**Vì sao G1 không làm được?** Với G1, việc copy object sống (evacuation) diễn ra trong pause STW. Heap càng nhiều object sống trong vùng cần dọn thì pause càng dài. ZGC giải quyết bằng cách **copy object trong khi ứng dụng vẫn đang chạy**. Nhưng điều này đặt ra một vấn đề khó: nếu GC di chuyển object từ địa chỉ X sang Y trong khi ứng dụng vẫn đang giữ reference trỏ tới X, ứng dụng sẽ đọc phải dữ liệu cũ.

**Cơ chế của ZGC:**

1. **Colored pointers** ("con trỏ có màu"): ZGC dùng một số bit trong con trỏ 64-bit để lưu trạng thái GC của object, như "đã được đánh dấu" hay "đã được ánh xạ lại tới vị trí mới". Nhìn vào con trỏ là biết nó có "sạch" hay không.
2. **Load barrier**: mỗi khi ứng dụng **đọc** một reference từ heap (ví dụ `order.customer`), JIT chèn một đoạn kiểm tra nhỏ xem màu của con trỏ. Nếu con trỏ "sạch", đi tiếp bình thường (trường hợp phổ biến, rất nhanh). Nếu object đã bị di chuyển, barrier tra bảng chuyển tiếp để lấy địa chỉ mới, **sửa luôn con trỏ trong field** đó để lần sau không phải sửa nữa (gọi là **self-healing**, "tự chữa"), rồi trả về địa chỉ mới.
3. Nhờ hai cơ chế trên, gần như mọi việc đều chạy **concurrent**: marking, relocation (di chuyển object), xử lý reference. Pause STW chỉ còn để xử lý root (quét stack của thread), và thời gian này **không phụ thuộc** kích thước heap hay số object sống.

Một vài đặc điểm khác:
- ZGC **không hỗ trợ compressed oops**, vì cần các bit trong con trỏ 64-bit để làm "màu". Do đó tốn bộ nhớ hơn một chút với cùng dữ liệu.
- **Generational ZGC**: Java 21 thêm thế hệ cho ZGC (JEP 439, bật bằng `-XX:+UseZGC -XX:+ZGenerational`), giảm đáng kể overhead CPU và tăng throughput, vì không phải đánh dấu toàn heap mỗi chu kỳ. Java 23 đặt chế độ có thế hệ làm mặc định (JEP 474), và Java 24 gỡ bỏ hẳn chế độ không thế hệ (JEP 490).

**Khi nào dùng**: ứng dụng nhạy latency (trading, API thanh toán có SLA p99 chặt), heap lớn.

**Trade-off**: throughput thấp hơn một chút, tốn thêm CPU cho các thread GC chạy nền và cho barrier. Ngoài ra cần **headroom** (phần heap dư): nếu ứng dụng cấp phát nhanh hơn tốc độ GC dọn, thread ứng dụng phải dừng chờ, gọi là **allocation stall**. Đây là kiểu "pause" riêng của ZGC mà bạn cần theo dõi.

> 💡 **Hình dung đời thường**: G1 giống chuyển nhà mà bắt cả gia đình đứng chờ ngoài sân cho tới khi chuyển xong từng phòng. ZGC giống chuyển nhà trong khi mọi người vẫn sinh hoạt: món đồ nào đã chuyển thì dán một mảnh giấy ở chỗ cũ ghi "đã chuyển sang phòng B". Ai tới lấy đồ ở chỗ cũ (load barrier) sẽ đọc giấy, đi sang chỗ mới, và sửa luôn sổ địa chỉ của mình (self-healing).

### 7.6. Shenandoah

Shenandoah do Red Hat phát triển, cùng mục tiêu với ZGC: pause thấp nhờ **concurrent compaction** (di chuyển object đồng thời với ứng dụng). Nó dùng **load reference barrier** để đảm bảo ứng dụng luôn thấy vị trí mới của object. Phiên bản đầu dùng **Brooks forwarding pointer** (thêm một word trước mỗi object, trỏ tới bản sao hiện hành của chính nó); từ Java 13 đã bỏ forwarding pointer riêng này.

Pause của Shenandoah cũng không phụ thuộc kích thước heap. Khác ZGC, Shenandoah **hỗ trợ compressed oops**. Chế độ có thế hệ của Shenandoah là experimental từ Java 21+. Lưu ý Shenandoah không có trong Oracle JDK, chỉ có trong các bản build OpenJDK như của Red Hat, Temurin.

### 7.7. Chọn GC như thế nào

```
Ứng dụng nhỏ / container ≤ 1 CPU / heap < 100MB ──► Serial
Batch, ưu tiên throughput, chấp nhận pause dài   ──► Parallel
Web service thông thường, heap vài GB – vài chục GB ──► G1 (mặc định, điểm khởi đầu tốt)
Yêu cầu p99 latency rất thấp / heap rất lớn      ──► ZGC (Generational, Java 21+) hoặc Shenandoah
```

**Nguyên tắc tuning GC**:
1. Bắt đầu với mặc định (G1), đặt kích thước heap hợp lý, và **bật GC log** ngay từ đầu.
2. Xác định rõ mục tiêu: throughput, latency (p99 pause), hay footprint. Như đã nói, không thể tối ưu cả ba.
3. **Đo trước khi chỉnh** bằng GC log (có thể đưa vào công cụ phân tích như GCeasy), hoặc JFR. Mỗi lần chỉ thay đổi một tham số để biết tác động của nó.
4. Thường thì cách hiệu quả nhất là **giảm tốc độ cấp phát** (allocation rate) trong code và sửa leak, chứ không phải vặn cờ GC. Một đoạn code tạo ra 1GB rác mỗi giây thì GC nào cũng vất vả.

**Khi phỏng vấn, trả lời gọn như sau:** *"Chọn GC là đánh đổi giữa throughput, latency và footprint. Serial cho app nhỏ hoặc 1 CPU, và JVM sẽ tự chọn nó trong container dưới 2 CPU, một cái bẫy hay gặp. Parallel cho batch vì throughput cao nhất. G1 là mặc định từ Java 9, chia heap thành region, tự điều chỉnh young gen để đạt `MaxGCPauseMillis` 200ms, và ưu tiên dọn region nhiều rác nhất. ZGC dùng colored pointers và load barrier để di chuyển object đồng thời, pause dưới 1ms không phụ thuộc heap, từ Java 21 có thế hệ; đổi lại tốn CPU hơn và có thể bị allocation stall. Tôi luôn bắt đầu bằng G1, bật GC log, đo rồi mới chỉnh."*

---

## Phần 8: Reference types: strong, soft, weak, phantom

### 8.1. Bài toán: muốn "trỏ tới" object nhưng không muốn giữ nó sống

Bình thường, khi bạn viết `Order o = new Order()`, biến `o` giữ object sống chừng nào biến còn reachable. Nhưng có những tình huống bạn muốn tham chiếu tới một object **mà không ngăn GC thu hồi nó**:
- Một cache gắn thêm dữ liệu phụ cho object: khi object gốc chết thì dữ liệu phụ cũng nên được dọn.
- Một danh sách listener: nếu component đăng ký đã bị đóng thì không nên giữ nó lại chỉ vì nó còn nằm trong danh sách.
- Dọn tài nguyên native (file handle, bộ nhớ C) khi object Java tương ứng đã bị GC thu hồi.

Package `java.lang.ref` cung cấp các loại reference "yếu" hơn để làm những việc này.

### 8.2. Bốn loại reference

- **Strong reference** là reference bình thường (`Object o = ...`). Chừng nào object còn reachable qua strong reference, GC không bao giờ thu hồi nó.
- **Soft reference** (`SoftReference`) giữ object cho tới khi JVM **thiếu bộ nhớ**. JVM đảm bảo mọi soft reference đều đã được dọn trước khi nó chịu ném `OutOfMemoryError`. Nghe hợp để làm cache, nhưng thực tế nên tránh (giải thích bên dưới).
- **Weak reference** (`WeakReference`) không giữ object sống. Nếu object chỉ còn được trỏ bởi weak reference, nó sẽ bị thu hồi **ở lần GC kế tiếp**. Dùng cho `WeakHashMap`, các map chuẩn hóa (canonicalizing map), registry listener, và key của `ThreadLocalMap`.
- **Phantom reference** (`PhantomReference`) yếu nhất: `get()` **luôn trả về `null`**, nên bạn không bao giờ lấy lại được object qua nó. Mục đích duy nhất là **nhận thông báo khi object đã bị thu hồi**, để dọn tài nguyên liên quan. Đây là nền tảng của `Cleaner`.

Các reference yếu thường đi kèm một **`ReferenceQueue`**: khi GC thu hồi object được trỏ tới (gọi là **referent**), nó đẩy chính đối tượng reference vào queue. Code của bạn đọc queue để biết "object nào vừa bị thu hồi" và dọn những thứ đi kèm.

| Loại | Khi nào GC thu hồi object | `get()` trả về | Ứng dụng |
|---|---|---|---|
| **Strong** (`Object o = ...`) | Không bao giờ, chừng nào còn reachable | Không áp dụng | Mặc định |
| **Soft** (`SoftReference`) | Khi JVM thiếu bộ nhớ (đảm bảo dọn trước khi ném OOM) | Object, hoặc `null` nếu đã bị dọn | Cache nhạy bộ nhớ (thực tế nên tránh) |
| **Weak** (`WeakReference`) | Ở lần GC kế tiếp khi chỉ còn weak reference | Object, hoặc `null` nếu đã bị dọn | `WeakHashMap`, canonicalizing map, listener registry, key của `ThreadLocalMap` |
| **Phantom** (`PhantomReference`) | Dùng để biết object đã không còn reachable và đã bị thu hồi | **Luôn `null`** | Dọn tài nguyên native thay cho `finalize`, nền tảng của `Cleaner` |

Ví dụ:

```java
import java.lang.ref.*;

Object strong = new byte[10 * 1024 * 1024];
WeakReference<Object> weak = new WeakReference<>(strong);
strong = null;          // bỏ strong reference duy nhất
System.gc();            // chỉ là gợi ý; dùng cho demo
System.out.println(weak.get()); // rất có thể in "null"

// ReferenceQueue: GC đẩy reference object vào queue khi referent bị thu hồi
ReferenceQueue<Object> queue = new ReferenceQueue<>();
WeakReference<Object> ref = new WeakReference<>(new Object(), queue);
// ... sau GC: queue.poll() trả về chính "ref" → biết để dọn entry liên quan
```

Kết quả: sau khi `strong = null`, mảng 10MB chỉ còn được trỏ bởi `weak`. Nếu `System.gc()` thực sự chạy GC (HotSpot thường làm vậy, nhưng không đảm bảo), mảng bị thu hồi và `weak.get()` trả về `null`. Nếu chưa bị thu hồi, nó vẫn in ra mảng. Đó là lý do ghi "rất có thể".

### 8.3. `Cleaner`: cách hiện đại để dọn tài nguyên native

`Cleaner` (Java 9) là API dựng sẵn trên `PhantomReference`, dùng để thay thế `finalize()`:

```java
import java.lang.ref.Cleaner;

public class NativeResource implements AutoCloseable {
    private static final Cleaner CLEANER = Cleaner.create();

    // State phải là class static/riêng, KHÔNG được tham chiếu tới NativeResource
    // (nếu không, object không bao giờ unreachable và không bao giờ được dọn)
    private static final class State implements Runnable {
        private final long handle;
        State(long handle) { this.handle = handle; }
        @Override public void run() { /* giải phóng handle native */ System.out.println("released " + handle); }
    }

    private final Cleaner.Cleanable cleanable;

    public NativeResource(long handle) {
        this.cleanable = CLEANER.register(this, new State(handle));
    }

    @Override public void close() { cleanable.clean(); } // ưu tiên đóng tường minh; Cleaner chỉ là lưới an toàn
}
```

Cách hoạt động:
1. Khi tạo `NativeResource`, ta đăng ký `this` với Cleaner cùng một hành động dọn dẹp (`State`).
2. Nếu người dùng gọi `close()` (thường qua try-with-resources), `cleanable.clean()` chạy `State.run()` ngay lập tức và in `released <handle>`. Hành động chỉ chạy tối đa một lần.
3. Nếu người dùng quên `close()`, khi object `NativeResource` trở nên unreachable và bị GC phát hiện, thread nền của Cleaner sẽ chạy `State.run()`. Đây chỉ là **lưới an toàn**: không biết khi nào nó chạy, thậm chí có thể không bao giờ nếu GC không chạy.

> ⚠️ Lỗi kinh điển: viết `State` là inner class không static, hoặc là lambda dùng field của `NativeResource`. Khi đó `State` giữ reference ngầm tới `NativeResource`, mà Cleaner giữ `State` bằng strong reference, nên `NativeResource` **không bao giờ unreachable**. Hành động dọn dẹp không bao giờ chạy, và object bị leak.

### 8.4. Vì sao cache bằng SoftReference thường là ý tưởng tồi?

Nghe thì hợp lý: "giữ cache cho tới khi thiếu bộ nhớ thì nhả ra". Thực tế có ba vấn đề:
1. Khi heap gần đầy, **toàn bộ** soft reference có thể bị dọn hàng loạt. Cache trống trơn đúng lúc hệ thống đang chịu tải cao nhất, mọi request đổ xuống DB, và hiệu năng sụp đổ.
2. GC phải làm thêm việc để xử lý soft reference.
3. Vì cache cứ phình ra cho tới khi heap gần đầy, heap luôn trong trạng thái đầy, khiến GC chạy thường xuyên hơn.

HotSpot quyết định giữ soft reference bao lâu dựa trên `-XX:SoftRefLRUPolicyMSPerMB` (mặc định 1000ms cho mỗi MB heap còn trống): object được truy cập gần đây thì được giữ lâu hơn. Nhưng chính sách này khó kiểm soát. Thay vào đó, hãy dùng **cache có giới hạn kích thước rõ ràng** như Caffeine.

### 8.5. `finalize()`: vì sao bị khai tử

`finalize()` bị đánh dấu deprecated for removal (JEP 421, Java 18). Các vấn đề của nó:
- Không đảm bảo thời điểm chạy, thậm chí không đảm bảo có được gọi hay không.
- Làm chậm GC: object có `finalize()` cần ít nhất hai chu kỳ GC mới được thu hồi (một lần để phát hiện và xếp hàng chạy finalizer, một lần sau khi finalizer chạy xong).
- Có thể "hồi sinh" object (finalizer gán `this` vào một biến static).
- Tất cả finalizer chạy trên **một thread Finalizer duy nhất**. Nếu một finalizer chậm, hàng đợi phình to, các object chờ finalize không được thu hồi, và cuối cùng là OOM.

> 💡 **Liên hệ .NET**: `WeakReference<T>` có ở cả hai bên. .NET **không có** tương đương `SoftReference`. Vai trò của `Cleaner`/`PhantomReference` bên .NET do `SafeHandle` và `CriticalFinalizerObject` đảm nhận. Finalizer `~T()` của .NET cũng bị khuyên tránh như `finalize()` của Java; cả hai bên đều ưu tiên dọn tường minh (`IDisposable` + `using` bên .NET, `AutoCloseable` + try-with-resources bên Java).

**Khi phỏng vấn, trả lời gọn như sau:** *"Có bốn loại reference. Strong là bình thường. Soft giữ object tới khi thiếu bộ nhớ, đảm bảo dọn trước OOM, nhưng làm cache thì tệ vì bị xóa hàng loạt đúng lúc tải cao, nên tôi dùng Caffeine có giới hạn. Weak bị thu hồi ở lần GC kế tiếp, dùng cho `WeakHashMap` và key của `ThreadLocalMap`. Phantom thì `get()` luôn null, chỉ để biết object đã bị thu hồi, là nền của `Cleaner` thay cho `finalize()` đã deprecated. Cleaner chỉ là lưới an toàn, vẫn phải đóng tường minh bằng try-with-resources."*

---

## Phần 9: Memory leak trong Java

### 9.0. Leak trong Java nghĩa là gì?

Nhiều người nghĩ "Java có GC nên không có memory leak". Sai. Trong C, leak là quên gọi `free()`. Trong Java, **memory leak là object không còn cần dùng nhưng vẫn reachable từ một GC root**, nên GC không được phép thu hồi nó. GC chỉ biết "còn ai trỏ tới không", không biết "bạn còn định dùng không".

**Dấu hiệu nhận biết** trên biểu đồ heap: đồ thị bộ nhớ có dạng "răng cưa" (tăng dần rồi tụt xuống mỗi lần GC). Với ứng dụng khỏe, các đáy răng cưa (heap ngay sau GC) nằm ngang. Với ứng dụng bị leak, **các đáy răng cưa cứ đi lên** theo thời gian. Kèm theo đó full GC ngày càng thường xuyên, mỗi lần thu hồi được ít hơn, và cuối cùng là `OutOfMemoryError`.

Các mục dưới đây là những nguồn leak hay gặp nhất, kèm cách khắc phục.

### 9.1. Static collection / cache không giới hạn

```java
public class SessionRegistry {
    private static final Map<String, UserSession> SESSIONS = new HashMap<>(); // sống suốt đời JVM

    public static void register(String id, UserSession s) { SESSIONS.put(id, s); }
    // Quên remove khi logout/hết hạn → map tăng mãi
}
```

`SESSIONS` là static field, tức là một GC root. Mọi `UserSession` bỏ vào đó sẽ sống mãi, kể cả khi người dùng đã logout từ lâu. Mỗi ngày có thêm hàng nghìn session mới, map lớn dần cho tới khi heap đầy.

Các biến thể cùng bản chất:
- Cache tự viết bằng `HashMap` mà không có cơ chế loại bỏ (eviction).
- `Map` dùng key **mutable**: bạn bỏ object vào map, rồi sửa field tham gia tính `hashCode()`. Lúc này entry nằm sai "ngăn" (bucket), bạn không bao giờ tìm lại hay xóa được nó nữa, entry thành "mồ côi".
- Một `List` tích lũy event để "xử lý sau" nhưng không bao giờ được xóa.
- Metrics với tag có **cardinality cao** (số giá trị khác nhau rất lớn). Ví dụ trong Micrometer, nếu bạn gắn tag `userId` hoặc URL chứa path variable (`/orders/12345`), mỗi giá trị khác nhau tạo ra một meter mới và meter registry giữ chúng mãi.

Khắc phục: dùng cache có giới hạn kích thước và TTL (Caffeine), xóa entry khi hết vòng đời, và với metrics thì dùng URL template (`/orders/{id}`) thay cho URL thật.

### 9.2. ThreadLocal trong thread pool

**`ThreadLocal`** là một biến mà mỗi thread có một bản giá trị riêng. Nó hay được dùng để lưu "ngữ cảnh của request hiện tại" (user đang đăng nhập, transaction, trace ID) mà không cần truyền qua tham số.

```java
public class UserContext {
    private static final ThreadLocal<User> CURRENT = new ThreadLocal<>();
    public static void set(User u) { CURRENT.set(u); }
    public static User get() { return CURRENT.get(); }
    public static void clear() { CURRENT.remove(); }
}

// Trong filter/interceptor
try {
    UserContext.set(user);
    chain.doFilter(req, res);
} finally {
    UserContext.clear(); // BẮT BUỘC — thread của Tomcat được tái sử dụng
}
```

**Cơ chế bên trong**: giá trị của ThreadLocal thực ra không nằm trong object `ThreadLocal`, mà nằm trong một map gọi là `ThreadLocalMap` thuộc về **chính object `Thread`**. Mỗi entry của map có **key là WeakReference tới ThreadLocal**, nhưng **value là strong reference**.

Nếu bạn quên `remove()`, chuyện gì xảy ra?
1. Thread trong pool (ví dụ thread của Tomcat) **sống suốt đời ứng dụng** và được tái sử dụng cho request khác. Value bạn đã set vẫn nằm trong `ThreadLocalMap` của thread đó, nên không bao giờ được thu hồi. Đó là leak.
2. Tệ hơn, request tiếp theo chạy trên cùng thread sẽ **thấy user của request trước** nếu nó đọc `UserContext.get()` trước khi set. Đây là **lỗi bảo mật**, không chỉ là lỗi bộ nhớ.
3. Nếu chính object `ThreadLocal` bị GC (vì key là weak reference), entry còn lại với key `null` nhưng value vẫn còn. Entry "cũ" (stale) này chỉ được dọn khi `ThreadLocalMap` tình cờ được thao tác (set/get/remove trên một ThreadLocal khác).
4. Nếu value là object của một class do webapp classloader nạp, nó giữ luôn cả classloader và toàn bộ class của ứng dụng (xem 9.5).

Spring dùng ThreadLocal rất nhiều (`SecurityContextHolder`, `TransactionSynchronizationManager`, `RequestContextHolder`, MDC của thư viện logging) và tự dọn dẹp cẩn thận. Nhưng ThreadLocal **bạn tự viết thì bạn phải tự dọn**, luôn trong khối `finally`. Thêm một lưu ý: với virtual threads (Java 21), có thể có hàng triệu thread, mỗi thread giữ một ThreadLocal nặng thì tổng bộ nhớ rất lớn.

> 💡 **Hình dung đời thường**: thread pool giống quầy giao dịch ngân hàng với vài nhân viên phục vụ lần lượt từng khách. ThreadLocal là tờ giấy ghi chú dán trên bàn của nhân viên. Nếu nhân viên phục vụ xong khách A mà quên gỡ tờ ghi chú "khách: A, số tài khoản: ...", khách B ngồi xuống sẽ thấy thông tin của A, và giấy ghi chú cứ chồng chất mãi.

### 9.3. Listener / callback không hủy đăng ký

```java
public class Dashboard {
    public Dashboard(EventBus bus) {
        bus.register(this::onEvent); // bus sống lâu giữ reference tới Dashboard (lambda capture this)
    }
    void onEvent(Object e) { }
    // Không unregister khi Dashboard bị đóng → Dashboard (và mọi thứ nó giữ) không bao giờ được GC
}
```

Method reference `this::onEvent` ngầm giữ `this`. `EventBus` sống lâu (thường là singleton) giữ danh sách listener, nên giữ luôn mọi `Dashboard` đã từng được tạo. Mỗi lần người dùng mở rồi đóng dashboard, một object bị bỏ lại.

Khắc phục: hủy đăng ký trong `close()` hoặc method `@PreDestroy`; dùng weak listener; trong Spring thì dùng `@EventListener` để container tự quản lý vòng đời.

Một biến thể liên quan: **inner class không static hoặc anonymous class** luôn giữ reference ngầm tới object bên ngoài (`Outer.this`). Nếu object inner đó bị đưa vào một nơi sống lâu (static field, thread pool, cache), nó kéo theo cả object bên ngoài.

### 9.4. Resource không đóng

Connection DB, `InputStream`, `ResultSet`, response body của `HttpClient` nếu không đóng sẽ giữ buffer, file descriptor, socket. Một số còn gây **leak bộ nhớ native**: ví dụ `Inflater`/`Deflater` bên trong `GZIPInputStream` giữ bộ nhớ của thư viện zlib (viết bằng C) cho tới khi `end()` được gọi; heap Java trông vẫn bình thường nhưng RSS của process tăng dần.

Khắc phục: luôn dùng **try-with-resources**. Connection pool HikariCP có cấu hình `leakDetectionThreshold`: nếu một connection bị mượn quá thời gian đó mà chưa trả về pool, nó log ra stack trace của chỗ đã mượn, giúp bạn tìm đúng đoạn code quên đóng.

### 9.5. ClassLoader leak

**Bối cảnh**: application server (như Tomcat) có tính năng hot redeploy, hệ thống plugin, hoặc thư viện sinh class động.

Mỗi webapp trên Tomcat có một classloader riêng. Khi bạn undeploy webapp, classloader đó cùng **toàn bộ class nó đã nạp**, metadata trong Metaspace và mọi static field chỉ được thu hồi nếu **không còn bất kỳ reference nào** tới classloader, tới bất kỳ class nào của nó, hay tới bất kỳ instance nào của các class đó. Chỉ cần **một** reference từ bên ngoài là toàn bộ bị giữ lại:

```
GC Root (thread của server, sống lâu)
   └─► ThreadLocalMap ──► value: object của class com.app.Foo
                                     └─► Foo.class ──► WebappClassLoader ──► TẤT CẢ class của webapp
                                                                              + static fields
```

Đọc sơ đồ: thread của Tomcat sống lâu là GC root. ThreadLocalMap của nó còn giữ một object `Foo` (do quên `remove()`). Mỗi object biết class của nó, nên giữ `Foo.class`. Mỗi class biết classloader đã nạp nó, nên giữ `WebappClassLoader`. Và classloader giữ mọi class nó đã nạp. Kết quả: một object nhỏ bị quên giữ lại cả ứng dụng cũ.

Nguyên nhân phổ biến:
- ThreadLocal không được dọn trên thread pool của container.
- JDBC driver tự đăng ký vào `DriverManager` (một class của JDK, nạp bởi bootstrap classloader nên sống mãi) mà không được deregister khi undeploy.
- Thread do ứng dụng tạo ra (timer, scheduler, thread pool) không được shutdown khi undeploy.
- Đăng ký vào các singleton toàn cục của JVM: shutdown hook, cache của `java.beans.Introspector`, JMX MBean, logging framework.

**Triệu chứng**: sau mỗi lần redeploy, Metaspace tăng thêm một nấc, cuối cùng là `OutOfMemoryError: Metaspace`. Tomcat có in cảnh báo dạng "The web application [...] appears to have started a thread ... but has failed to stop it", và có `JreMemoryLeakPreventionListener` để phòng một số trường hợp.

> 💡 Với Spring Boot dạng fat jar (server nhúng, một ứng dụng một JVM, deploy bằng cách restart container), classloader leak ít xảy ra hơn nhiều. Nhưng vẫn gặp khi dùng Spring DevTools restart, hoặc khi thư viện sinh class động liên tục: tạo `new GroovyClassLoader` cho mỗi request, Javassist/CGLIB/ByteBuddy tạo proxy class mới mỗi lần gọi do cache key sai, script engine.

### 9.6. Các nguồn leak khác

- **`String.intern()` quá mức**, hoặc `substring` ở Java 6 (khi đó chuỗi con giữ lại cả mảng `char[]` của chuỗi gốc; đã sửa từ Java 7u6).
- **First-level cache của Hibernate** (Persistence Context): một transaction dài xử lý hàng triệu entity mà không gọi `flush()` và `clear()` định kỳ thì mọi entity đều bị giữ trong persistence context cho tới hết transaction. Về kỹ thuật đây không hẳn là leak (hết transaction là được giải phóng), nhưng triệu chứng giống hệt và cũng dẫn tới OOM.
- **Thread không kết thúc**: một thread bị kẹt (chờ lock, chờ I/O mãi) giữ nguyên stack frame và mọi object được tham chiếu từ stack.
- **Hàng đợi không giới hạn**: `Executors.newFixedThreadPool` dùng `LinkedBlockingQueue` không giới hạn. Nếu producer gửi task nhanh hơn consumer xử lý, hàng đợi task phình to mãi.
- **`equals`/`hashCode` sai** trên class dùng làm key: `HashSet` không nhận ra phần tử trùng, nên cứ thêm mãi.
- **HTTP session** giữ object lớn (ví dụ cả danh sách kết quả tìm kiếm) cho mỗi người dùng.

### 9.7. Chẩn đoán memory leak (tóm tắt, chi tiết ở file 02)

1. **Xác nhận là leak**: theo dõi lượng heap **ngay sau full GC** qua thời gian (từ GC log, hoặc metric `jvm.memory.used` sau GC trong Micrometer/Prometheus). Nếu nó tăng dần đều thì nhiều khả năng là leak.
2. **Lấy heap dump**: `jcmd <pid> GC.heap_dump /tmp/heap.hprof`, hoặc cấu hình tự động bằng `-XX:+HeapDumpOnOutOfMemoryError` để JVM tự dump khi OOM.
3. **Phân tích bằng Eclipse MAT** (Memory Analyzer Tool):
   - Báo cáo **"Leak Suspects"** gợi ý các nghi phạm.
   - **Dominator Tree** sắp xếp object theo lượng bộ nhớ mà nó "giữ" (retained heap), giúp tìm ra object đang giữ nhiều bộ nhớ nhất.
   - **"Path to GC Roots"** (chọn loại trừ weak/soft reference) chỉ ra chuỗi reference từ GC root tới object nghi ngờ, tức là trả lời câu hỏi "ai đang giữ nó".
4. **So sánh theo thời gian**: lấy hai heap dump cách nhau một khoảng, hoặc chạy `jmap -histo:live <pid>` nhiều lần để xem class nào có số instance tăng đều.

Hai khái niệm cần phân biệt trong MAT:
- **Shallow heap** là kích thước của chính object đó (header + field).
- **Retained heap** là tổng bộ nhớ sẽ được giải phóng nếu object này bị thu hồi, tức là gồm chính nó cộng mọi object chỉ có thể tới được thông qua nó. Một `HashMap` có shallow heap vài chục byte nhưng retained heap có thể tới vài GB.

**Khi phỏng vấn, trả lời gọn như sau:** *"Leak trong Java là object không còn dùng nhưng vẫn reachable từ GC root, nên GC không thu hồi được. Dấu hiệu là heap sau mỗi full GC tăng dần. Nguồn hay gặp: static map hoặc cache không giới hạn, ThreadLocal không `remove()` trên thread pool, vừa leak vừa lộ dữ liệu giữa request, listener không hủy đăng ký, resource không đóng, và classloader leak khi redeploy. Tôi chẩn đoán bằng heap dump rồi dùng MAT xem Dominator Tree và Path to GC Roots để tìm ai đang giữ object."*

---

## Phần 10: Các loại OutOfMemoryError

### 10.1. Đọc message để biết vùng nào hết

`OutOfMemoryError` không phải chỉ có một loại. **Phần message đi kèm** cho bạn biết vùng nhớ nào đã cạn, và từ đó hướng điều tra hoàn toàn khác nhau. Câu hỏi phỏng vấn kinh điển là "bạn gặp OOM, bạn làm gì?", và câu trả lời tốt luôn bắt đầu bằng "tùy message".

**`Java heap space`**: heap không còn đủ chỗ cho object mới, ngay cả sau khi GC đã chạy. Nguyên nhân có thể là leak, dữ liệu quá lớn (load cả bảng vào bộ nhớ, đọc file lớn vào một `byte[]`), hoặc heap thực sự quá nhỏ. Hướng xử lý: lấy heap dump và phân tích bằng MAT; dùng streaming hoặc phân trang; chỉ tăng `-Xmx` khi đã chắc là ứng dụng thực sự cần nhiều hơn.

**`GC overhead limit exceeded`**: Parallel GC (và một số GC khác) phát hiện JVM dành hơn 98% thời gian để GC mà chỉ thu hồi được dưới 2% heap. JVM chủ động ném lỗi này thay vì để ứng dụng "sống dở chết dở". Bản chất giống `Java heap space`: gần như luôn do leak hoặc heap quá nhỏ. Tắt kiểm tra này bằng `-XX:-UseGCOverheadLimit` chỉ là che giấu vấn đề.

**`Metaspace`**: có quá nhiều class. Nguyên nhân thường là classloader leak, sinh class động không kiểm soát, hoặc `MaxMetaspaceSize` đặt quá nhỏ. Hướng xử lý: kiểm tra số class đã nạp bằng `jcmd <pid> VM.classloader_stats` hoặc `jstat -class`, tìm nguồn sinh class.

**`Compressed class space`**: vùng chứa klass metadata (dùng với compressed class pointers) đã đầy. Tăng `-XX:CompressedClassSpaceSize` và điều tra giống như Metaspace.

**`unable to create native thread`** (các bản JDK mới in thêm "possibly out of memory or process/resource limits reached"): không tạo được thread mới. Nguyên nhân là quá nhiều thread: vượt `ulimit -u` của hệ điều hành, chạm giới hạn số process/thread của container (`pids.max`), hoặc hết native memory cho stack. Hướng xử lý: lấy thread dump để tìm thread leak, dùng thread pool có giới hạn, giảm `-Xss`, tăng ulimit, hoặc cân nhắc virtual threads.

**`Requested array size exceeds VM limit`**: cố cấp phát mảng có kích thước gần `Integer.MAX_VALUE`, vượt giới hạn của VM. Thường là lỗi logic (kích thước bị tính sai), hoặc dữ liệu cần được chia nhỏ.

**`Direct buffer memory`**: tổng direct ByteBuffer vượt `-XX:MaxDirectMemorySize`. Hay gặp với Netty, NIO, WebClient. Kiểm tra leak buffer (Netty có `ResourceLeakDetector`), hoặc tăng giới hạn.

**`Map failed`** (lỗi mmap): hết vùng địa chỉ hoặc chạm giới hạn `vm.max_map_count` của Linux khi map nhiều file vào bộ nhớ. Elasticsearch hay gặp lỗi này. Tăng `vm.max_map_count`.

**Process bị OOMKilled (exit code 137) mà không có OOM nào trong log Java**: đây không phải `OutOfMemoryError` của JVM, mà là kernel Linux kill process vì tổng bộ nhớ (heap + non-heap) vượt memory limit của container. Hướng xử lý: giảm `MaxRAMPercentage`, dùng NMT kiểm tra native memory, kiểm tra số thread và direct memory (xem Phần 2.6).

Bảng tóm tắt:

| Message | Nguyên nhân | Hướng xử lý |
|---|---|---|
| `Java heap space` | Heap không đủ chỗ cho object mới sau GC: leak, dữ liệu quá lớn, heap quá nhỏ | Heap dump + MAT; streaming/phân trang; tăng `-Xmx` nếu thực sự cần |
| `GC overhead limit exceeded` | Hơn 98% thời gian dành cho GC nhưng thu hồi dưới 2% heap | Xử lý như heap space; `-XX:-UseGCOverheadLimit` chỉ che giấu vấn đề |
| `Metaspace` | Quá nhiều class: classloader leak, sinh class động, `MaxMetaspaceSize` nhỏ | Đếm class đã nạp (`jcmd VM.classloader_stats`, `jstat -class`), tìm nguồn sinh class |
| `Compressed class space` | Vùng compressed class pointer đầy | Tăng `CompressedClassSpaceSize`, xử lý như Metaspace |
| `unable to create native thread` | Quá nhiều thread: vượt `ulimit -u`, `pids.max` của container, hết native memory | Thread dump tìm thread leak, thread pool có giới hạn, giảm `-Xss`, cân nhắc virtual threads |
| `Requested array size exceeds VM limit` | Mảng có kích thước gần `Integer.MAX_VALUE` | Sửa lỗi tính kích thước hoặc chia dữ liệu |
| `Direct buffer memory` | Direct ByteBuffer vượt `MaxDirectMemorySize` (Netty, NIO, WebClient) | Tìm leak buffer (Netty `ResourceLeakDetector`), tăng giới hạn |
| `Map failed` / lỗi mmap | Hết vùng địa chỉ hoặc chạm `vm.max_map_count` | Tăng `vm.max_map_count` |
| Bị **OOMKilled** (exit 137), không có OOM Java | Tổng bộ nhớ process vượt container limit, kernel kill | Giảm `MaxRAMPercentage`, kiểm tra NMT, thread, direct memory |

### 10.2. Cấu hình nên có trong production

```bash
java -XX:MaxRAMPercentage=75.0 \
     -XX:+HeapDumpOnOutOfMemoryError \
     -XX:HeapDumpPath=/dumps \
     -XX:+ExitOnOutOfMemoryError \       # để orchestrator restart thay vì chạy tiếp trong trạng thái hỏng
     -Xlog:gc*:file=/logs/gc.log:time,uptime,level,tags:filecount=5,filesize=20m \
     -jar app.jar
```

Từng dòng có ý nghĩa:
- `MaxRAMPercentage=75.0`: heap tối đa bằng 75% bộ nhớ container, chừa 25% cho non-heap.
- `HeapDumpOnOutOfMemoryError` và `HeapDumpPath`: khi OOM, tự động ghi heap dump vào thư mục `/dumps` (nên là volume bền vững, không mất khi container restart) để phân tích sau.
- `ExitOnOutOfMemoryError`: thoát process ngay khi OOM. Sau OOM, ứng dụng có thể ở trạng thái hỏng; để Kubernetes khởi động lại sạch sẽ tốt hơn là chạy tiếp.
- `-Xlog:gc*...`: ghi GC log ra file, xoay vòng 5 file, mỗi file 20MB. Chi phí rất thấp nên luôn nên bật.

> ⚠️ `HeapDumpOnOutOfMemoryError` chỉ kích hoạt khi **JVM tự ném OOM** (heap, metaspace...). Nó **không** kích hoạt khi kernel OOMKill process, vì lúc đó JVM bị giết ngay lập tức. Ngoài ra heap dump có kích thước xấp xỉ heap đang dùng và **chứa dữ liệu nhạy cảm** (password, token, thông tin cá nhân), nên phải được lưu trữ và chia sẻ cẩn thận.

### 10.3. Có nên catch `OutOfMemoryError`?

Gần như **không**. Khi OOM xảy ra, bất kỳ thread nào cũng có thể đã thất bại giữa chừng: một lock không được giải phóng, một cấu trúc dữ liệu đang cập nhật dở, một thread nền đã chết. Tiếp tục chạy trong trạng thái đó nguy hiểm hơn là dừng hẳn.

Ngoại lệ hẹp duy nhất: bạn cố tình cấp phát một mảng rất lớn mang tính tùy chọn (ví dụ buffer để tăng tốc), bắt OOM ngay tại chỗ đó để chuyển sang phương án dự phòng dùng ít bộ nhớ hơn.

**Khi phỏng vấn, trả lời gọn như sau:** *"Đầu tiên tôi đọc message để biết vùng nào cạn. `Java heap space` hay `GC overhead limit exceeded` thì lấy heap dump phân tích leak hoặc dữ liệu quá lớn. `Metaspace` thường là classloader leak hoặc sinh class động. `unable to create native thread` là quá nhiều thread hoặc chạm giới hạn của OS. `Direct buffer memory` thường liên quan Netty. Nếu pod bị kill với exit 137 mà không có OOM trong log thì đó là kernel OOMKill do tổng bộ nhớ process vượt limit, phải xem non-heap bằng NMT. Production tôi luôn bật HeapDumpOnOutOfMemoryError, ExitOnOutOfMemoryError và GC log, và không catch OOM."*

---

## Góc nhìn từ .NET

Bạn đến từ .NET nên phần lớn khái niệm đã quen. Bảng dưới tóm tắt các điểm tương ứng; sau đó là vài khác biệt quan trọng nhất cần nắm.

| JVM (HotSpot) | .NET (CLR / CoreCLR) | Ghi chú |
|---|---|---|
| Bytecode (`.class`) | IL/CIL (trong assembly `.dll`) | Cùng mô hình biên dịch ra mã trung gian |
| JIT C1/C2, tiered compilation | RyuJIT, tiered compilation (Tier0/Tier1), Dynamic PGO (mặc định từ .NET 8) | Khái niệm rất giống nhau |
| GraalVM Native Image | Native AOT (.NET 7+) | Biên dịch trước thành file chạy native |
| Heap: Young (Eden + 2 Survivor) / Old | Gen0 / Gen1 / Gen2 | .NET dùng 3 thế hệ; Gen1 đóng vai vùng đệm |
| Humongous region (G1) | **LOH** (Large Object Heap, object từ 85.000 byte) | LOH mặc định không compact (có thể bật `GCLargeObjectHeapCompactionMode`); .NET 5+ còn có POH (Pinned Object Heap) |
| Metaspace (class metadata, native) | Loader heap / High-frequency heap trong AppDomain/AssemblyLoadContext | Đều là vùng ngoài heap GC chứa metadata kiểu |
| ClassLoader leak | `AssemblyLoadContext` (collectible) không unload được | Cùng bản chất: một reference giữ lại toàn bộ |
| Serial / Parallel / G1 / ZGC / Shenandoah | Workstation GC / Server GC, Concurrent (Background) GC; .NET 8+ có DATAS | Java có nhiều lựa chọn GC hơn hẳn |
| `-Xmx`, `-XX:MaxRAMPercentage` | `GCHeapHardLimit`, `GCHeapHardLimitPercent` (`DOTNET_GCHeapHardLimit`) | Giới hạn heap |
| Không có struct do người dùng định nghĩa (chỉ có primitive) | `struct`, `Span<T>`, `stackalloc` | .NET giảm áp lực GC tốt hơn nhờ value type; Java dựa vào escape analysis |
| `finalize()` (deprecated) | Finalizer `~T()` | Cả hai đều khuyên tránh |
| `AutoCloseable` + try-with-resources | `IDisposable` + `using` | Dọn tài nguyên tường minh |
| `Cleaner` / `PhantomReference` | `SafeHandle`, `CriticalFinalizerObject` | Lưới an toàn cho tài nguyên native |
| `WeakReference<T>` | `WeakReference<T>` | Giống nhau |
| `SoftReference<T>` | Không có tương đương | |
| `WeakHashMap` | `ConditionalWeakTable` (gần đúng) | Java không có ephemeron thực sự: nếu value giữ reference tới key thì entry không bao giờ bị dọn |
| Object header 12–16 byte | Object header 16 byte (sync block index + method table pointer) trên x64 | |
| `System.gc()` | `GC.Collect()` | |
| `jcmd`, `jmap`, `jstack`, JFR, MAT | `dotnet-counters`, `dotnet-dump`, `dotnet-trace`, `dotnet-gcdump`, PerfView | Bộ công cụ chẩn đoán |
| `OutOfMemoryError` (là `Error`) | `OutOfMemoryException` | |
| `StackOverflowError` bắt được (nhưng không nên) | `StackOverflowException` **không bắt được**, process chết | |

**Khác biệt 1: value type.** Đây là khác biệt lớn nhất về hiệu năng bộ nhớ. Trong C#, bạn có thể khai báo `struct Point` và một `Point[]` là một khối liền chứa giá trị, không có object nào. Trong Java, `Point[]` là mảng các reference, mỗi phần tử là một object riêng có header. Java bù lại bằng escape analysis (Phần 4.3), nhưng nó chỉ áp dụng cho object không thoát khỏi method. Khi thiết kế cấu trúc dữ liệu lớn trong Java, hãy nhớ rằng mỗi object tốn ít nhất 16 byte.

**Khác biệt 2: lựa chọn GC.** Bên .NET bạn chủ yếu chọn giữa Workstation và Server GC, bật tắt concurrent. Bên Java bạn phải thực sự chọn collector theo mục tiêu (throughput hay latency), và JVM có thể tự chọn Serial GC trong container nhỏ, điều không có tương đương bên .NET.

**Khác biệt 3: thế hệ.** .NET có 3 thế hệ cố định (Gen0, Gen1, Gen2) cộng LOH. Java cổ điển có 2 thế hệ, Young có cấu trúc Eden + 2 Survivor để copying. G1 thì chia region động, và object lớn (humongous) cũng nằm trong region chứ không phải một heap riêng như LOH.

**Khác biệt 4: StackOverflow.** Trong .NET, stack overflow giết process ngay. Trong Java, `StackOverflowError` là một `Error` có thể catch (dù không nên), nên ứng dụng có thể sống sót qua nó; điều này đôi khi che giấu lỗi đệ quy.

---

## Câu hỏi phỏng vấn thường gặp

### Cơ bản

**Q1. Mô tả các vùng nhớ của JVM. Vùng nào dùng chung giữa các thread?**
<details><summary>Đáp án</summary>

Heap và Metaspace (Method Area) dùng chung cho mọi thread; JVM Stack, PC Register và Native Method Stack là riêng của từng thread.

Heap chứa mọi object và mảng tạo bằng `new`, do GC quản lý. Metaspace chứa metadata của class (cấu trúc, method, bytecode, runtime constant pool) và nằm trong native memory từ Java 8. Mỗi thread có stack riêng gồm các frame, mỗi frame chứa biến local và operand stack của một lần gọi method; PC register ghi lệnh bytecode đang chạy. Xem Phần 2.

**Điểm cộng**: nhắc đến bộ nhớ ngoài heap khác (code cache, direct buffer, thread stack, cấu trúc GC) làm cho RSS lớn hơn `-Xmx`, rất quan trọng khi chạy container; và biết String pool, static field nằm trong heap từ Java 7/8.

</details>

**Q2. Stack và heap khác nhau thế nào?**
<details><summary>Đáp án</summary>

Stack là vùng riêng của từng thread, chứa frame của các method đang chạy và tự giải phóng khi method kết thúc; heap là vùng dùng chung chứa object, được GC quản lý.

Khi bạn gọi method, một frame được đẩy lên stack chứa tham số và biến local. Biến primitive lưu giá trị trực tiếp, biến reference chỉ lưu con trỏ tới object trên heap. Method return thì frame bị pop, không cần GC. Heap thì lớn hơn nhiều và object trên đó sống cho tới khi không còn reachable.

| Stack | Heap |
|---|---|
| Mỗi thread có một stack riêng | Dùng chung cho mọi thread |
| Lưu frame, biến local, reference | Lưu object và mảng |
| Cấp phát và giải phóng tự động theo lời gọi method (LIFO) | GC quản lý việc thu hồi |
| Nhỏ (`-Xss`), truy cập nhanh | Lớn (`-Xmx`) |
| Tràn thì ném `StackOverflowError` | Đầy thì ném `OutOfMemoryError: Java heap space` |
| An toàn đa luồng tự nhiên vì không chia sẻ | Cần đồng bộ khi nhiều thread cùng sửa một object |

**Điểm cộng**: chỉ ra rằng "primitive trên stack, object trên heap" là cách nói không chính xác: field primitive của object nằm trên heap cùng object, và escape analysis có thể loại bỏ hẳn việc cấp phát object.

</details>

**Q3. PermGen và Metaspace khác nhau thế nào?**
<details><summary>Đáp án</summary>

PermGen (đến Java 7) là một phần của heap với kích thước cố định; Metaspace (từ Java 8) nằm trong native memory, mặc định không giới hạn và tự mở rộng.

PermGen đặt bằng `MaxPermSize`, rất khó đoán kích thước nên hay gây `OutOfMemoryError: PermGen space`, nhất là khi redeploy trên Tomcat. Metaspace quản lý metadata theo từng classloader, khi classloader chết thì trả lại bộ nhớ. String pool đã được chuyển khỏi PermGen vào heap từ Java 7. Xem Phần 2.2.

**Điểm cộng**: vẫn nên đặt `MaxMetaspaceSize` trong production để phát hiện classloader leak sớm thay vì để nó ăn hết RAM container; và biết `MetaspaceSize` là ngưỡng kích hoạt GC chứ không phải kích thước ban đầu.

</details>

**Q4. Garbage Collector xác định object nào là rác như thế nào?**
<details><summary>Đáp án</summary>

Bằng reachability analysis: bắt đầu từ các GC roots, duyệt đồ thị reference; object nào không tới được là rác.

GC roots gồm biến local và tham số trên stack của thread đang chạy, static field, JNI reference, thread đang sống, object đang làm monitor. Java không dùng reference counting vì nó không xử lý được vòng tham chiếu (A trỏ B, B trỏ A, không ai trỏ tới cả hai) và tốn chi phí cập nhật bộ đếm atomic mỗi lần gán. Xem Phần 5.1.

**Điểm cộng**: liên hệ sang định nghĩa memory leak trong Java: object vẫn reachable nhưng không còn dùng.

</details>

**Q5. GC roots gồm những gì?**
<details><summary>Đáp án</summary>

Biến local và tham số trên stack của mọi thread đang chạy, static field của class đã nạp, thread đang sống, JNI reference, object đang làm monitor, và các object nội bộ của JVM.

Cụ thể hơn: mọi giá trị reference trong local variable array và operand stack của mọi frame; static field (nằm cùng object `Class` trong heap); bản thân object `Thread` đang sống; JNI local/global reference do code native giữ; object đang bị khóa bởi `synchronized`; class do bootstrap/system classloader nạp; các object nội bộ như exception dựng sẵn, `Class` của kiểu primitive.

**Điểm cộng**: biết rằng với minor GC, reference từ old gen sang young gen cũng đóng vai trò như root, và JVM tìm chúng qua card table (Phần 6.4).

</details>

**Q6. Minor GC, Major GC, Full GC khác nhau thế nào?**
<details><summary>Đáp án</summary>

Minor GC dọn young gen, Major GC dọn old gen, Full GC dọn toàn bộ heap kèm Metaspace.

Minor GC xảy ra thường xuyên (mỗi khi Eden đầy), STW nhưng ngắn vì ít object sống. Full GC thường STW dài với các GC cổ điển, và là dấu hiệu có vấn đề: old gen đầy, promotion failure, gọi `System.gc()`, Metaspace đầy, evacuation failure hoặc humongous allocation ở G1. G1 còn có Mixed GC: dọn young cộng một số region old nhiều rác nhất.

**Điểm cộng**: nói rõ rằng "major" và "full" bị dùng lẫn lộn trong tài liệu, và nêu định nghĩa mình dùng.

</details>

**Q7. Vì sao heap chia thành young và old generation?**
<details><summary>Đáp án</summary>

Vì weak generational hypothesis: đa số object chết trẻ, nên tách riêng vùng trẻ để GC thường xuyên với chi phí thấp.

Young gen được dọn bằng copying, mà chi phí copying chỉ tỉ lệ với số object còn sống. Khi 95% object trong Eden đã chết, minor GC chỉ phải copy 5%. Object sống lâu được promote sang old gen và không bị quét lại ở mỗi minor GC. Tổng chi phí GC thấp hơn nhiều so với lần nào cũng quét cả heap. Xem Phần 6.

**Điểm cộng**: nhắc đến vế thứ hai của giả thuyết (ít reference từ già sang trẻ) là lý do card table hiệu quả.

</details>

**Q8. `System.gc()` có đảm bảo GC chạy không?**
<details><summary>Đáp án</summary>

Không, nó chỉ là một gợi ý cho JVM.

Trên thực tế HotSpot thường thực hiện một full GC STW khi được gọi, nên gọi `System.gc()` trong code production thường gây hại: tạo ra full GC không cần thiết. Có thể vô hiệu hóa bằng `-XX:+DisableExplicitGC`, hoặc với G1 dùng `-XX:+ExplicitGCInvokesConcurrent` để biến nó thành chu kỳ concurrent.

**Điểm cộng**: biết rằng tắt hẳn `System.gc()` có rủi ro vì việc dọn direct buffer đôi khi dựa vào nó, nên `ExplicitGCInvokesConcurrent` an toàn hơn.

</details>

**Q9. `StackOverflowError` xảy ra khi nào? Có nên catch không?**
<details><summary>Đáp án</summary>

Xảy ra khi số frame trên stack vượt dung lượng `-Xss`; không nên catch mà nên sửa nguyên nhân.

Nguyên nhân hay gặp: đệ quy vô hạn hoặc quá sâu; `toString`/`equals`/`hashCode` gọi vòng giữa hai object (ví dụ Lombok `@Data` trên hai entity quan hệ hai chiều); Jackson serialize quan hệ hai chiều. Cách sửa: chuyển đệ quy sang vòng lặp hoặc dùng stack tường minh; ngắt vòng bằng `@JsonManagedReference`/`@JsonBackReference`, `@ToString.Exclude`.

**Điểm cộng**: so sánh với .NET, nơi `StackOverflowException` không bắt được và giết process.

</details>

**Q10. Có những loại reference nào trong Java?**
<details><summary>Đáp án</summary>

Bốn loại: strong, soft, weak và phantom.

Strong là reference bình thường. Soft bị thu hồi khi JVM thiếu bộ nhớ, đảm bảo trước khi ném OOM. Weak bị thu hồi ở lần GC kế tiếp khi chỉ còn weak reference. Phantom có `get()` luôn trả `null`, chỉ dùng để biết khi nào object đã bị thu hồi để dọn tài nguyên, là nền tảng của `Cleaner`. Các reference yếu đi kèm `ReferenceQueue` để nhận thông báo. Xem Phần 8.

**Điểm cộng**: nói được vì sao không nên dùng SoftReference làm cache, và vì sao `Cleaner` thay `finalize()`.

</details>

### Trung cấp

**Q11. Mô tả vòng đời một object từ khi tạo tới khi bị GC trong generational GC.**
<details><summary>Đáp án</summary>

Object được cấp phát trong Eden, sống sót qua các minor GC thì đi qua lại giữa hai Survivor, đủ tuổi thì được promote sang Old, và cuối cùng bị thu hồi ở một lần GC old/mixed/full khi không còn reachable.

Chi tiết: cấp phát trong TLAB của thread ở Eden. Eden đầy kích hoạt minor GC, object sống được copy sang Survivor với tuổi 1. Mỗi minor GC tiếp theo, object sống được copy sang Survivor còn lại và tăng tuổi. Khi tuổi đạt tenuring threshold (tối đa 15, điều chỉnh động theo `TargetSurvivorRatio`) hoặc Survivor không đủ chỗ, object được promote sang Old. Object rất lớn có thể đi thẳng vào Old (Serial/Parallel) hoặc humongous region (G1). Xem Phần 6.2.

**Điểm cộng**: giải thích vì sao tuổi tối đa là 15 (4 bit trong mark word), và premature promotion là dấu hiệu Survivor quá nhỏ.

</details>

**Q12. G1 GC hoạt động thế nào?**
<details><summary>Đáp án</summary>

G1 chia heap thành nhiều region bằng nhau có vai trò động, tự điều chỉnh young gen để đạt mục tiêu pause, và ưu tiên dọn những region có nhiều rác nhất.

Region có kích thước 1–32MB (Java 18+ tới 512MB), mỗi region có thể là Eden, Survivor, Old hoặc Humongous. Young GC là STW, evacuate Eden và Survivor. Khi old gen vượt IHOP (mặc định 45%, có adaptive), G1 chạy concurrent marking (dùng SATB), rồi remark và cleanup (STW), sau đó là các mixed GC dọn young cộng những region old nhiều rác nhất trong giới hạn `MaxGCPauseMillis` (mặc định 200ms). Không theo kịp thì full GC (song song từ Java 10). Object từ nửa region trở lên là humongous. Xem Phần 7.4.

**Điểm cộng**: biết không đặt `-Xmn` với G1, cách xử lý humongous allocation và to-space exhausted, và vai trò của remembered set.

</details>

**Q13. ZGC khác G1 thế nào? Khi nào dùng ZGC?**
<details><summary>Đáp án</summary>

ZGC di chuyển object đồng thời với ứng dụng nhờ colored pointers và load barrier, nên pause dưới 1ms không phụ thuộc kích thước heap; G1 thì evacuate trong pause STW, pause tỉ lệ với lượng object sống cần copy.

Với G1, mục tiêu pause mặc định là 200ms và pause tăng theo số object sống trong collection set. ZGC đổi lại throughput thấp hơn một chút, tốn CPU hơn cho thread GC và barrier, không dùng compressed oops, và có thể gặp allocation stall nếu cấp phát nhanh hơn tốc độ dọn. Dùng ZGC (Generational, Java 21+) cho ứng dụng nhạy latency hoặc heap rất lớn; G1 vẫn là lựa chọn tốt cho đa số web service. Xem Phần 7.5.

**Điểm cộng**: biết lịch sử Generational ZGC (Java 21 bật bằng cờ, Java 23 mặc định, Java 24 gỡ chế độ không thế hệ) và nhấn mạnh phải load test để quyết định.

</details>

**Q14. Stop-the-world là gì? Safepoint là gì?**
<details><summary>Đáp án</summary>

STW là lúc mọi thread ứng dụng bị dừng để GC hoặc một thao tác VM khác thực hiện; safepoint là những điểm trong code mà tại đó thread có thể dừng an toàn vì trạng thái reference đã được xác định.

JVM yêu cầu mọi thread đi tới safepoint gần nhất và dừng lại, rồi mới bắt đầu pha STW. Thời gian chờ đó gọi là time-to-safepoint. Một counted loop lớn bị JIT bỏ lệnh poll có thể khiến cả JVM chờ một thread, làm pause dài dù GC chỉ tốn vài mili giây. Ngoài GC, deoptimization, thread dump, class redefinition cũng cần safepoint. Debug bằng `-Xlog:safepoint`. Xem Phần 5.4.

**Điểm cộng**: biết loop strip mining (Java 10+) giảm nhẹ vấn đề time-to-safepoint.

</details>

**Q15. Nêu các nguyên nhân memory leak phổ biến trong Java.**
<details><summary>Đáp án</summary>

Static collection hoặc cache không giới hạn, ThreadLocal không `remove()`, listener không hủy đăng ký, resource không đóng, và classloader leak là những nguồn hay gặp nhất.

Ngoài ra còn: inner class giữ reference ngầm tới outer; key HashMap mutable hoặc `equals`/`hashCode` sai; hàng đợi task không giới hạn của `newFixedThreadPool`; metrics với tag cardinality cao; persistence context của Hibernate quá lớn trong transaction dài; thread bị kẹt. Xem Phần 9.

**Điểm cộng**: nêu được cách chẩn đoán (heap sau GC tăng dần, heap dump, MAT Dominator Tree và Path to GC Roots) chứ không chỉ liệt kê.

</details>

**Q16. ThreadLocal gây memory leak như thế nào?**
<details><summary>Đáp án</summary>

Giá trị ThreadLocal nằm trong `ThreadLocalMap` của chính `Thread`; thread trong pool sống mãi nên nếu không `remove()` thì giá trị không bao giờ được thu hồi.

Entry của `ThreadLocalMap` có key là weak reference tới ThreadLocal nhưng value là strong reference. Nếu ThreadLocal bị GC, entry thành stale (key null, value còn) cho tới khi map được thao tác. Nếu value là object của class thuộc webapp, nó giữ cả classloader. Ngoài leak, còn rò rỉ dữ liệu giữa request: request sau có thể thấy user của request trước. Cách phòng: luôn `remove()` trong `finally`. Xem Phần 9.2.

**Điểm cộng**: nhấn mạnh khía cạnh bảo mật, và nhắc rằng với virtual threads, ThreadLocal nặng nhân với hàng triệu thread rất tốn bộ nhớ.

</details>

**Q17. Tổng bộ nhớ của process Java lớn hơn nhiều so với `-Xmx`. Vì sao?**
<details><summary>Đáp án</summary>

Vì `-Xmx` chỉ giới hạn heap, còn process JVM dùng thêm nhiều vùng nhớ khác ngoài heap.

Gồm: Metaspace và compressed class space; code cache (tới 240MB); thread stack (mỗi thread đặt chỗ khoảng 1MB, bộ nhớ thật được cấp theo nhu cầu); direct buffer (mặc định tối đa xấp xỉ bằng `-Xmx`); cấu trúc của GC như remembered set của G1; symbol table, string table; bộ nhớ do thư viện native cấp phát (glibc malloc arena có thể phân mảnh, chỉnh bằng `MALLOC_ARENA_MAX`). Dùng NMT (`-XX:NativeMemoryTracking=summary`, `jcmd <pid> VM.native_memory summary`) để định lượng. Xem Phần 2.6.

**Điểm cộng**: liên hệ ngay sang container: để heap khoảng 75% limit, nếu không sẽ bị OOMKilled.

</details>

**Q18. Compressed oops là gì? Tại sao không nên đặt heap 32GB?**
<details><summary>Đáp án</summary>

Compressed oops nén reference 64-bit thành 32-bit khi heap dưới khoảng 32GB; vượt ngưỡng đó mọi reference thành 8 byte nên cùng dữ liệu tốn bộ nhớ hơn hẳn.

Vì object căn lề 8 byte, 3 bit cuối địa chỉ luôn bằng 0, JVM chỉ cần lưu địa chỉ chia 8 trong 32 bit và dịch trái 3 bit khi dùng, đủ đánh địa chỉ 32GB. Đặt heap từ 32GB đến khoảng 40GB có thể chứa được ít dữ liệu hơn heap 31GB. Kiểm tra bằng `java -Xmx32g -XX:+PrintFlagsFinal -version | grep UseCompressedOops`. Xem Phần 3.3.

**Điểm cộng**: biết ZGC không dùng compressed oops, và compressed oops giúp CPU cache hiệu quả hơn chứ không chỉ tiết kiệm RAM.

</details>

**Q19. SoftReference khác WeakReference thế nào? Có nên dùng SoftReference làm cache?**
<details><summary>Đáp án</summary>

Weak bị thu hồi ngay ở lần GC kế tiếp khi không còn strong reference; Soft được giữ tới khi JVM thiếu bộ nhớ. Không nên dùng SoftReference làm cache.

HotSpot giữ soft reference theo chính sách kiểu LRU dựa trên lượng heap trống (`SoftRefLRUPolicyMSPerMB`) và đảm bảo dọn hết trước khi ném OOM. Cache bằng SoftReference không có giới hạn kích thước rõ ràng, làm heap luôn đầy khiến GC chạy thường xuyên, và mất sạch cache đúng lúc áp lực bộ nhớ cao nhất. Nên dùng cache có giới hạn kích thước như Caffeine. Xem Phần 8.4.

**Điểm cộng**: mô tả được hiệu ứng dây chuyền: cache trống khi tải cao, mọi request đổ xuống DB.

</details>

**Q20. Escape analysis là gì?**
<details><summary>Đáp án</summary>

Là phân tích của JIT C2 để xác định một object có thoát khỏi method hoặc thread tạo ra nó không, từ đó loại bỏ cấp phát hoặc bỏ lock.

Nếu object không thoát khỏi method, C2 áp dụng scalar replacement: không cấp phát trên heap mà biến field thành biến local hoặc thanh ghi. Nếu không thoát khỏi thread, có thể áp dụng lock elision (bỏ `synchronized`). HotSpot không thật sự cấp phát trên stack. Nhờ vậy code dùng nhiều object tạm như iterator, `Optional`, record nhỏ gần như không tốn chi phí cấp phát. Xem Phần 4.3.

**Điểm cộng**: biết escape analysis chỉ áp dụng cho code đã được C2 biên dịch, nên microbenchmark không warm-up sẽ cho kết quả sai.

</details>

### Senior

**Q21. Một service Spring Boot chạy trên Kubernetes thỉnh thoảng bị restart với exit code 137, log không có OutOfMemoryError. Bạn điều tra thế nào?**
<details><summary>Đáp án</summary>

Exit code 137 là SIGKILL, thường do kernel OOMKill vì tổng bộ nhớ process vượt memory limit của container, dù heap chưa đầy.

Đầu tiên xác nhận bằng `kubectl describe pod`, tìm `Reason: OOMKilled`. Sau đó:
1. Kiểm tra cấu hình heap: `-Xmx` hoặc `MaxRAMPercentage` có để đủ chỗ cho non-heap không (thường không quá 75%).
2. Bật NMT, so sánh `jcmd <pid> VM.native_memory summary` theo thời gian: số thread, Metaspace, code cache, direct buffer, nhóm "Other"/malloc.
3. Kiểm tra thread leak, direct memory (Netty/WebClient không release buffer), thư viện native.
4. Kiểm tra glibc malloc arena (nhiều thread sinh nhiều arena): thử `MALLOC_ARENA_MAX=2` hoặc đổi sang jemalloc.
5. So sánh metric container (`container_memory_working_set_bytes`) với metric JVM để thấy phần chênh lệch nằm ngoài heap.

Khắc phục: chỉnh tỉ lệ heap; giới hạn `MaxDirectMemorySize`, `MaxMetaspaceSize`, `ReservedCodeCacheSize`; sửa leak native; hoặc tăng limit nếu thực sự cần.

**Điểm cộng**: biết rằng `HeapDumpOnOutOfMemoryError` không giúp được trong trường hợp này vì JVM bị kill ngay, không kịp dump.

</details>

**Q22. Heap dashboard cho thấy old gen sau mỗi full GC tăng dần, cuối cùng OOM sau khoảng 3 ngày. Quy trình xử lý?**
<details><summary>Đáp án</summary>

Đây là dấu hiệu điển hình của memory leak; quy trình là giảm thiểu ngay, thu thập heap dump, phân tích tìm ai giữ object, sửa và xác minh.

1. **Giảm thiểu ngay**: tăng heap hoặc restart theo lịch để mua thời gian; bật `HeapDumpOnOutOfMemoryError`.
2. **Thu thập**: lấy 2–3 heap dump cách nhau vài giờ (`jcmd <pid> GC.heap_dump`). Lưu ý dump gây STW và cần dung lượng disk tương đương heap; nên lấy trên instance đã rút khỏi load balancer. Hoặc chạy `jmap -histo:live` định kỳ.
3. **Phân tích bằng MAT**: Leak Suspects, Dominator Tree, so sánh histogram giữa các dump để tìm class tăng đều; Path to GC Roots để thấy ai giữ (ví dụ một static `HashMap` trong service, `ThreadLocalMap` của thread Tomcat, cache query plan của Hibernate, meter registry của Micrometer).
4. **Tìm nguyên nhân** trong code hoặc thay đổi gần đây; tái hiện ở môi trường test bằng load test.
5. **Sửa và xác minh**: theo dõi heap sau GC đã nằm ngang trở lại.

**Điểm cộng**: phân biệt leak với "working set tăng tự nhiên" (cache đang warm-up rồi sẽ bão hòa), và biết heap dump chứa dữ liệu nhạy cảm.

</details>

**Q23. API có p99 latency spike định kỳ vài giây. Nghi do GC. Bạn kiểm chứng và xử lý thế nào?**
<details><summary>Đáp án</summary>

Kiểm chứng bằng cách đối chiếu thời điểm pause trong GC log với thời điểm spike, rồi xử lý theo đúng loại pause tìm được.

Bật GC log kèm safepoint (`-Xlog:gc*,safepoint`), xem loại pause nào dài: young, full GC, remark, hay time-to-safepoint. Dùng JFR để có thêm event GC, safepoint, allocation.

Xử lý theo nguyên nhân:
- Full GC do old đầy hoặc leak: sửa leak, tăng heap.
- Full GC do humongous allocation (G1): giảm object lớn, tăng region size.
- Young pause dài do quá nhiều object sống: giảm allocation rate, kiểm tra Survivor overflow.
- Evacuation failure: tăng heap hoặc `G1ReservePercent`, giảm IHOP.
- Time-to-safepoint dài: tìm counted loop lớn, thread đang chạy native.
- Container chỉ có 1 CPU nên JVM chọn Serial GC: cấp thêm CPU hoặc chỉ định G1.
- Cần pause cực thấp: chuyển sang Generational ZGC (Java 21+), đo lại throughput và CPU.

**Điểm cộng**: biết spike có thể **không** do GC mà do CPU throttling của container (CFS quota), kiểm tra bằng metric `container_cpu_cfs_throttled_seconds_total`.

</details>

**Q24. Giải thích classloader leak và cách phát hiện.**
<details><summary>Đáp án</summary>

Classloader leak là khi một classloader cũ (cùng mọi class nó nạp, static data và metadata trong Metaspace) không được thu hồi vì vẫn còn một reference từ bên ngoài trỏ vào.

Nguồn reference hay gặp: ThreadLocal trên thread của container, thread do ứng dụng tạo không được dừng, JDBC driver còn đăng ký trong `DriverManager`, shutdown hook, JMX MBean, cache toàn cục. Triệu chứng: Metaspace tăng sau mỗi lần redeploy (hoặc tăng theo thời gian khi sinh class động), cuối cùng là `OOM: Metaspace`. Xem Phần 9.5.

Phát hiện: `jcmd <pid> VM.classloader_stats` hoặc `jcmd <pid> VM.classloaders`; `jstat -class` để xem số class loaded/unloaded; heap dump mở bằng MAT tìm nhiều instance classloader cùng loại (ví dụ nhiều `ParallelWebappClassLoader`) rồi xem Path to GC Roots; log `-Xlog:class+load,class+unload`.

**Điểm cộng**: giải thích được chuỗi giữ: object giữ class, class giữ classloader, classloader giữ mọi class.

</details>

**Q25. Bạn chọn GC nào cho: (a) batch xử lý 50GB dữ liệu ban đêm, (b) API thanh toán SLA p99 dưới 50ms heap 8GB, (c) microservice nhỏ 512MB trong container 1 CPU?**
<details><summary>Đáp án</summary>

(a) Parallel GC, (b) Generational ZGC hoặc Shenandoah (hoặc G1 nếu đo thấy đạt), (c) Serial GC.

(a) Batch chỉ quan tâm tổng thời gian chạy, pause không quan trọng, nên **Parallel GC** với throughput cao nhất là hợp lý.

(b) SLA p99 dưới 50ms cần pause rất ngắn: **Generational ZGC** (Java 21+) hoặc Shenandoah cho pause dưới 1ms. Cũng có thể dùng G1 với `MaxGCPauseMillis` thấp nếu load test cho thấy đạt SLA mà throughput tốt hơn. Phải đo, không đoán.

(c) Heap nhỏ nên pause của **Serial GC** vẫn ngắn, và overhead thấp nhất; JVM cũng tự chọn Serial khi dưới 2 CPU. Hoặc cấp từ 2 CPU trở lên rồi dùng G1. Có thể cân nhắc giảm footprint bằng CDS/AppCDS hoặc GraalVM Native Image.

**Điểm cộng**: nêu rõ mục tiêu tối ưu (throughput, latency, footprint) của từng trường hợp trước khi chọn.

</details>

**Q26. Vì sao object pooling để "giảm GC" thường phản tác dụng trong Java hiện đại?**
<details><summary>Đáp án</summary>

Vì cấp phát trong TLAB rất rẻ và object chết trẻ gần như miễn phí với copying GC, còn pool lại biến object thành sống lâu và gây thêm chi phí khác.

Object trong pool sống lâu nên bị promote sang old gen, làm tăng chi phí old GC và card marking (mỗi lần gán reference vào object cũ cần write barrier). Pool dùng chung giữa các thread cần đồng bộ (lock). Pool còn dễ gây lỗi: dùng lại object chưa reset trạng thái, quên trả về pool gây leak. Chỉ nên pool object thực sự đắt: connection DB, thread, buffer lớn hoặc direct buffer (ví dụ `PooledByteBufAllocator` của Netty). Xem Phần 4.2.

**Điểm cộng**: nhắc đến escape analysis có thể loại bỏ hoàn toàn cấp phát của object tạm, điều mà pool làm mất đi.

</details>

**Q27. Phân biệt allocation rate cao và memory leak qua GC log/metrics.**
<details><summary>Đáp án</summary>

Allocation rate cao làm young GC rất thường xuyên nhưng heap sau GC vẫn ổn định; leak làm heap sau mỗi GC (đáy răng cưa) tăng dần.

Với allocation rate cao, old gen không tăng dài hạn (trừ khi có premature promotion). Giải pháp là giảm cấp phát: tránh boxing, nối String trong vòng lặp, DTO thừa, logging không cần thiết; hoặc tăng young gen. Với leak, GC ngày càng thường xuyên và thu hồi ngày càng ít; giải pháp là heap dump tìm nguồn giữ object.

**Điểm cộng**: biết dùng JFR (event allocation) hoặc async-profiler ở chế độ alloc để tìm đoạn code cấp phát nhiều nhất.

</details>

**Q28. Một object có thể "hồi sinh" sau khi được xác định là rác không?**
<details><summary>Đáp án</summary>

Có, thông qua `finalize()`: trong finalizer, gán `this` vào một biến static thì object trở lại reachable.

Finalizer chỉ chạy tối đa một lần cho mỗi object, nên lần sau khi object đó lại thành rác, nó sẽ không được finalize nữa. Khả năng hồi sinh là một trong các lý do `finalize` bị deprecated. `PhantomReference.get()` luôn trả `null` chính là để ngăn hồi sinh, và hành động dọn dẹp của `Cleaner` không được tham chiếu tới object cần dọn.

**Điểm cộng**: liên hệ với việc object có finalizer cần ít nhất hai chu kỳ GC mới được thu hồi.

</details>

---

## Bẫy thường gặp & câu hỏi follow-up

1. **"Primitive nằm trên stack, object nằm trên heap."**
   - *Vì sao sai*: field primitive của một object nằm trong heap cùng object đó. Chỉ biến local mới nằm trên stack; biến local kiểu reference nằm trên stack nhưng object nó trỏ tới nằm trên heap. Ngoài ra escape analysis có thể loại bỏ hoàn toàn việc cấp phát object.
   - *Trả lời đúng*: "Biến local (cả primitive lẫn reference) nằm trên stack; mọi object, kể cả field primitive bên trong, nằm trên heap, trừ khi JIT áp dụng scalar replacement."

2. **"Metaspace không giới hạn nên không bao giờ OOM."**
   - *Vì sao sai*: Metaspace vẫn bị giới hạn bởi native memory của máy hoặc container, bởi `MaxMetaspaceSize` nếu được đặt, và bởi compressed class space (mặc định 1GB).
   - *Trả lời đúng*: "Mặc định không có giới hạn riêng, nhưng vẫn có thể OOM: Metaspace hoặc Compressed class space. Tôi đặt `MaxMetaspaceSize` để phát hiện classloader leak sớm."

3. **"Java không có memory leak vì có GC."**
   - *Vì sao sai*: GC chỉ thu hồi object không reachable. Object vẫn reachable nhưng không còn dùng (nằm trong static map, ThreadLocal...) sẽ không bao giờ bị thu hồi.
   - *Trả lời đúng*: "Leak trong Java là object không dùng nữa nhưng vẫn reachable từ GC root."

4. **"`System.gc()` giải phóng bộ nhớ ngay."**
   - *Vì sao sai*: nó chỉ là gợi ý, JVM có quyền bỏ qua (và có thể bị tắt bằng `DisableExplicitGC`).
   - *Trả lời đúng*: "Chỉ là gợi ý; HotSpot thường chạy full GC STW nên không nên gọi trong production."

5. **"G1 không bao giờ full GC."**
   - *Vì sao sai*: G1 vẫn full GC khi evacuation failure hoặc không đủ region cho humongous object.
   - *Trả lời đúng*: "G1 cố tránh full GC bằng concurrent marking và mixed GC, nhưng khi không theo kịp thì vẫn full GC (song song từ Java 10)."

6. **"Đặt `-Xmx` bằng đúng memory limit của container."**
   - *Vì sao sai*: process còn dùng non-heap (Metaspace, thread stack, code cache, direct buffer...), tổng vượt limit và bị OOMKilled.
   - *Trả lời đúng*: "Để heap khoảng 70–75% limit bằng `MaxRAMPercentage`, dùng NMT kiểm tra phần còn lại."

7. **"Đặt `-Xmn` với G1 để tối ưu young gen."**
   - *Vì sao sai*: cố định young gen làm G1 mất khả năng tự điều chỉnh số region young để đạt `MaxGCPauseMillis`.
   - *Trả lời đúng*: "Với G1, chỉ đặt mục tiêu pause và kích thước heap, để G1 tự điều chỉnh young gen."

8. **"ZGC luôn tốt hơn G1."**
   - *Vì sao sai*: ZGC đổi throughput và CPU lấy latency, không dùng compressed oops, cần headroom heap.
   - *Trả lời đúng*: "Tùy mục tiêu: latency cực thấp hoặc heap rất lớn thì ZGC, đa số web service thì G1 là đủ; luôn load test để quyết định."

9. **"CMS là lựa chọn low-latency."**
   - *Vì sao sai*: CMS đã deprecated ở Java 9 và bị gỡ ở Java 14 (JEP 363).
   - *Trả lời đúng*: "Low-latency hiện nay là ZGC hoặc Shenandoah; CMS không còn tồn tại từ Java 14."

10. **Dùng "Major GC" và "Full GC" như nhau mà không nói rõ.**
    - *Vì sao sai*: các tài liệu dùng hai thuật ngữ này không thống nhất, interviewer có thể hiểu khác bạn.
    - *Trả lời đúng*: nói rõ "theo định nghĩa tôi dùng, major GC dọn old gen, full GC dọn toàn heap cộng Metaspace".

11. **"WeakHashMap với key là String literal sẽ tự dọn entry."**
    - *Vì sao sai*: String literal nằm trong String pool và luôn reachable, nên weak reference tới nó không bao giờ bị thu hồi.
    - *Trả lời đúng*: "WeakHashMap chỉ dọn được entry khi key không còn strong reference nào khác; key là literal hoặc được intern thì không bao giờ bị dọn."

12. **"ThreadLocal tự dọn khi thread kết thúc, nên không cần `remove()`."**
    - *Vì sao sai*: đúng là thread kết thúc thì map của nó được thu hồi, nhưng thread trong pool **không bao giờ kết thúc**.
    - *Trả lời đúng*: "Trên thread pool phải luôn `remove()` trong `finally`, vừa tránh leak vừa tránh lộ dữ liệu giữa request."

13. **"Cứ lấy heap dump trên production là xong."**
    - *Vì sao sai*: heap dump gây STW (vài giây tới vài phút với heap lớn), chiếm disk bằng kích thước heap, và chứa dữ liệu nhạy cảm.
    - *Trả lời đúng*: "Tôi rút instance khỏi load balancer trước khi dump, đảm bảo đủ disk, và lưu trữ file dump như dữ liệu nhạy cảm."

**Câu hỏi follow-up hay gặp** (đã có đáp án trong các phần trên):
- "Tại sao tuổi tối đa là 15?" Vì tuổi được lưu trong 4 bit của mark word (Phần 3.2).
- "TLAB là gì?" Vùng cấp phát riêng của mỗi thread trong Eden (Phần 4.2).
- "Card table để làm gì?" Giúp minor GC tìm reference từ old sang young mà không quét cả old gen (Phần 6.4).
- "Object header bao nhiêu byte? Tại sao `new Object()` là 16 byte?" 12 byte header cộng 4 byte padding (Phần 3.2).

---

## Bài tập thực hành

1. **StackOverflow**: chạy hàm đệ quy ở Phần 2.3 với `-Xss256k`, `-Xss1m`, `-Xss4m`, ghi lại độ sâu đạt được và giải thích vì sao con số dao động giữa các lần chạy.
2. **Quan sát GC**: viết chương trình liên tục cấp phát object ngắn hạn và giữ lại một phần trong một list. Chạy với `-Xmx256m -Xlog:gc*` lần lượt với Serial, Parallel, G1, ZGC; so sánh số lần GC, thời gian pause, tổng thời gian chạy.
3. **Memory leak và MAT**: tạo leak bằng một static `Map` tích lũy object 1KB cho mỗi "request" giả lập; chạy với `-Xmx128m -XX:+HeapDumpOnOutOfMemoryError`; mở heap dump bằng Eclipse MAT và tìm ra leak qua Dominator Tree và Path to GC Roots.
4. **ThreadLocal leak**: dùng `Executors.newFixedThreadPool(2)`, set một ThreadLocal chứa mảng 10MB trong task mà không remove; quan sát heap; sửa bằng `finally { remove(); }`. Chứng minh dữ liệu rò rỉ giữa các task (task sau đọc được giá trị của task trước).
5. **Reference types**: viết demo `WeakReference`, `SoftReference` (chạy với heap nhỏ và cấp phát tới gần OOM để thấy soft reference bị dọn), `PhantomReference` kèm `ReferenceQueue`, và `Cleaner`.
6. **Object layout**: thêm dependency JOL (`org.openjdk.jol:jol-core`), in layout của `new Object()`, `Integer`, `String`, một record có vài field, mảng `int[10]`; chạy lại với `-XX:-UseCompressedOops` và so sánh.
7. **Native memory**: chạy một ứng dụng Spring Boot với `-XX:NativeMemoryTracking=summary`, dùng `jcmd <pid> VM.native_memory summary` để so sánh heap với các vùng khác và tính xem phần non-heap chiếm bao nhiêu phần trăm.

---

## Tài liệu tham khảo

- The Java Virtual Machine Specification (Chương 2 – Run-Time Data Areas): https://docs.oracle.com/javase/specs/
- HotSpot Virtual Machine Garbage Collection Tuning Guide (Java SE 21), trong bộ tài liệu Java SE: https://docs.oracle.com/en/java/javase/21/
- OpenJDK – ZGC wiki và Shenandoah wiki: https://wiki.openjdk.org/
- JEP 122 (Remove PermGen), JEP 248 (G1 default), JEP 363 (Remove CMS), JEP 377 (ZGC production), JEP 379 (Shenandoah production), JEP 439 (Generational ZGC): https://openjdk.org/jeps/0
- JOL (Java Object Layout): https://github.com/openjdk/jol
- Eclipse Memory Analyzer (MAT): https://eclipse.dev/mat/
- Scott Oaks – *Java Performance: In-Depth Advice for Tuning and Programming Java 8, 11, and Beyond* (2nd Edition, O'Reilly)
- Charlie Hunt, Monica Beckwith et al. – *Java Performance Companion* (chi tiết G1)
- Brian Goetz et al. – *Java Concurrency in Practice* (ThreadLocal, safe publication)
