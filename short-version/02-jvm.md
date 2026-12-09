# JVM: bộ nhớ, GC, class loading và troubleshoot (bản rút gọn)

> Đọc trong khoảng 60–75 phút. Bản đầy đủ: [01-jvm-memory-gc.md](../02-jvm/01-jvm-memory-gc.md) và [02-classloading-jit-tuning.md](../02-jvm/02-classloading-jit-tuning.md). Code chạy thử: [02-jvm/examples/](../02-jvm/examples/) (xem [README](../02-jvm/examples/README.md)).
>
> Các lệnh `▶ Chạy thử` bên dưới chạy từ **thư mục gốc repo**, sau khi đã compile một lần: `mvn -q -f 02-jvm/examples/pom.xml compile`. Phần lớn ví dụ cần flag JVM nên chạy bằng `java` trực tiếp, không qua `exec:java`.

## Mục lục

- [1. Các vùng nhớ: heap, stack, Metaspace](#1-các-vùng-nhớ-heap-stack-metaspace)
- [2. Bộ nhớ ngoài heap và bẫy container](#2-bộ-nhớ-ngoài-heap-và-bẫy-container)
- [3. Cấp phát object: TLAB và escape analysis](#3-cấp-phát-object-tlab-và-escape-analysis)
- [4. GC tìm rác thế nào: GC roots, stop-the-world, safepoint](#4-gc-tìm-rác-thế-nào-gc-roots-stop-the-world-safepoint)
- [5. Generational GC: Eden, Survivor, Old](#5-generational-gc-eden-survivor-old)
- [6. Các bộ GC và chọn khi nào](#6-các-bộ-gc-và-chọn-khi-nào)
- [7. Reference types: strong, soft, weak, phantom](#7-reference-types-strong-soft-weak-phantom)
- [8. Memory leak trong Java](#8-memory-leak-trong-java)
- [9. Các loại OutOfMemoryError](#9-các-loại-outofmemoryerror)
- [10. Class loading và parent delegation](#10-class-loading-và-parent-delegation)
- [11. JIT ở mức cần biết](#11-jit-ở-mức-cần-biết)
- [12. Các flag hay hỏi và JVM trong container](#12-các-flag-hay-hỏi-và-jvm-trong-container)
- [13. Công cụ troubleshoot: GC log, jcmd, thread dump, heap dump](#13-công-cụ-troubleshoot-gc-log-jcmd-thread-dump-heap-dump)
- [14. Quy trình xử lý sự cố production](#14-quy-trình-xử-lý-sự-cố-production)
- [Câu hỏi phỏng vấn hay gặp nhất](#câu-hỏi-phỏng-vấn-hay-gặp-nhất)
- [Bẫy kinh điển (tóm tắt)](#bẫy-kinh-điển-tóm-tắt)
- [Checklist trước buổi phỏng vấn](#checklist-trước-buổi-phỏng-vấn)

---

## 1. Các vùng nhớ: heap, stack, Metaspace

Khi chương trình chạy, JVM chia bộ nhớ thành nhiều vùng, mỗi vùng có mục đích và vòng đời riêng. Ý quan trọng nhất cần nhớ: **có vùng dùng chung cho mọi thread, và có vùng riêng của từng thread**.

**Heap** là vùng dùng chung, chứa **mọi object và mảng** bạn tạo bằng `new`. Đây là vùng lớn nhất và là vùng Garbage Collector (GC) quản lý. Kích thước đặt bằng `-Xms` (ban đầu) và `-Xmx` (tối đa). Khi heap đã chạm `-Xmx` mà GC không dọn ra được chỗ, JVM ném `OutOfMemoryError: Java heap space`. Từ Java 7, String pool (nơi chứa chuỗi literal như `"abc"`) nằm trong heap; từ Java 8, static field cũng nằm trong heap (cùng object `java.lang.Class`).

**Metaspace** (từ Java 8) chứa **metadata của class**: cấu trúc class, danh sách field và method, bytecode, constant pool. Nó nằm trong **native memory**, tức bộ nhớ của process nằm ngoài heap Java. Trước Java 8, vùng này là **PermGen**, một phần của heap với kích thước cố định nhỏ, nên lỗi `OutOfMemoryError: PermGen space` rất phổ biến khi redeploy trên Tomcat. Metaspace mặc định **không giới hạn**, nghe tiện nhưng nếu có leak thì nó ăn dần RAM của container; vì vậy production nên đặt `-XX:MaxMetaspaceSize`. Một class chỉ bị gỡ khỏi Metaspace khi **classloader đã nạp nó** không còn ai tham chiếu, nên class do classloader hệ thống nạp gần như không bao giờ bị gỡ.

**JVM Stack** là vùng riêng của từng thread. Mỗi lần gọi method, JVM đẩy một **stack frame** lên stack; method kết thúc thì frame bị lấy ra. Frame chứa **biến local và tham số** (primitive lưu thẳng giá trị, reference chỉ lưu "con trỏ" tới object trên heap) cùng **operand stack** (vùng làm việc tạm của các lệnh bytecode). Kích thước stack mỗi thread đặt bằng `-Xss` (mặc định thường 1MB trên Linux x64). Số frame vượt dung lượng stack thì gặp `StackOverflowError`, thường do đệ quy vô hạn hoặc `toString()`/`equals()` gọi vòng giữa hai entity quan hệ hai chiều (ví dụ Lombok `@Data`).

Ngoài ra mỗi thread còn có **PC register** (vị trí lệnh bytecode đang chạy) và **native method stack** (cho code C/C++ gọi qua JNI; HotSpot gộp chung với JVM stack).

| Vùng | Dùng chung hay riêng | Chứa gì | Lỗi khi cạn |
|---|---|---|---|
| Heap | Chung | Mọi object và mảng | `OutOfMemoryError: Java heap space` |
| Metaspace | Chung | Metadata class, nằm trong native memory | `OutOfMemoryError: Metaspace` |
| JVM Stack | Riêng mỗi thread | Frame: biến local, tham số, operand stack | `StackOverflowError` |
| PC register, native stack | Riêng mỗi thread | Lệnh đang chạy, frame native | Hầu như không gặp |

> ⚠️ Bẫy: "primitive nằm trên stack, object nằm trên heap" là cách nói sai. **Biến local** (cả primitive lẫn reference) nằm trên stack; còn field primitive của một object thì nằm trên heap cùng object đó. Ngoài ra JIT có thể loại bỏ hẳn việc cấp phát object nhờ escape analysis (mục 3).

**Trả lời phỏng vấn:** *"Vùng dùng chung giữa các thread là heap, chứa mọi object, và Metaspace, chứa metadata class trong native memory từ Java 8 thay cho PermGen. Mỗi thread có stack riêng gồm các frame chứa biến local và operand stack, cùng PC register. Heap đầy thì OOM Java heap space, stack tràn thì StackOverflowError. Tôi luôn đặt MaxMetaspaceSize trong production để classloader leak lộ ra sớm."*

▶ Chạy thử: `java -Xss256k -cp 02-jvm/examples/target/classes com.tutorial.jvm.memory.StackOverflowDemo` — so độ sâu đệ quy với khi chạy `-Xss4m`, và xem `toString` vòng tròn giữa hai entity gây `StackOverflowError`.

📖 Chi tiết: [Phần 2 của bản full](../02-jvm/01-jvm-memory-gc.md#phần-2-runtime-data-areas)

---

## 2. Bộ nhớ ngoài heap và bẫy container

**Bài toán kinh điển:** service chạy với `-Xmx1g` trong một pod Kubernetes giới hạn 1GB. Heap chưa bao giờ đầy, log không có `OutOfMemoryError`, nhưng pod vẫn bị kill định kỳ với **exit code 137**. Vì sao?

Vì `-Xmx` chỉ giới hạn heap, còn **tổng bộ nhớ của process (RSS, Resident Set Size) luôn lớn hơn `-Xmx`**. Ngoài heap, JVM còn dùng: Metaspace; **thread stack** (200 thread Tomcat với stack 1MB là tới 200MB đặt chỗ); **code cache** chứa mã máy do JIT sinh ra (mặc định tới 240MB); **direct ByteBuffer** do Netty, NIO, WebClient cấp phát ngoài heap; cấu trúc dữ liệu của GC (remembered set của G1 tốn vài phần trăm heap); bộ nhớ của thư viện native.

Khi heap đã chiếm đủ 1GB, phần non-heap cộng thêm làm process vượt limit, và **kernel Linux giết process** (OOMKilled, exit 137) ngay lập tức, JVM không kịp ném exception hay ghi heap dump nào. Cách cấu hình đúng là để heap khoảng **70–75% memory limit** bằng `-XX:MaxRAMPercentage=75.0` thay cho `-Xmx` cố định, chừa phần còn lại cho non-heap.

Muốn biết từng phần non-heap tốn bao nhiêu, dùng **Native Memory Tracking (NMT)**: chạy JVM với `-XX:NativeMemoryTracking=summary`, rồi gọi `jcmd <pid> VM.native_memory summary` để thấy từng nhóm (Java Heap, Class, Thread, Code, GC...).

> ⚠️ Bẫy: đặt `-Xmx` bằng đúng memory limit của container. Process sẽ bị OOMKilled khi heap gần đầy, và `HeapDumpOnOutOfMemoryError` cũng không giúp được vì JVM bị giết trước khi kịp dump.

**Trả lời phỏng vấn:** *"Ngoài heap, process JVM còn dùng Metaspace, thread stack, code cache, direct buffer và cấu trúc của GC, nên RSS luôn lớn hơn Xmx. Pod bị kill với exit 137 mà log không có OOM là kernel OOMKill do tổng bộ nhớ vượt limit. Trong container tôi để heap khoảng 75% limit bằng MaxRAMPercentage, và dùng NMT để định lượng phần non-heap."*

📖 Chi tiết: [Phần 2.6 trong Phần 2 của bản full](../02-jvm/01-jvm-memory-gc.md#phần-2-runtime-data-areas)

---

## 3. Cấp phát object: TLAB và escape analysis

Một web service có 200 thread cùng tạo object liên tục. Nếu mỗi lần `new` phải khóa cả heap để tìm chỗ trống, cấp phát sẽ thành nút cổ chai. HotSpot giải quyết bằng hai kỹ thuật:

- **Bump-the-pointer**: vùng trống là một khối liền, nên cấp phát chỉ là lấy vị trí con trỏ "top" hiện tại rồi tăng con trỏ thêm đúng kích thước object, tốn vài lệnh máy.
- **TLAB (Thread-Local Allocation Buffer)**: mỗi thread được cấp một vùng nhỏ riêng trong Eden và cấp phát trong đó **không cần đồng bộ**, vì không thread nào khác dùng vùng ấy. Chỉ khi TLAB đầy mới phải xin vùng mới bằng một thao tác atomic.

Hệ quả: `new` trong Java **rất rẻ**, và object chết trẻ gần như miễn phí với GC (mục 5). Vì vậy **object pooling** (giữ object lại để tái dùng nhằm "giảm GC") thường **phản tác dụng** với object nhỏ: object trong pool sống lâu, bị đẩy sang old gen, cần đồng bộ, dễ quên reset trạng thái. Chỉ nên pool những thứ thật sự đắt như connection DB, thread, buffer lớn.

**Escape analysis** là phân tích của JIT C2 để biết object có "thoát" khỏi method tạo ra nó không. Nếu không thoát, C2 áp dụng **scalar replacement**: không cấp phát object nữa mà biến các field của nó thành biến local (thậm chí nằm luôn trong thanh ghi CPU). Nếu object không thoát khỏi thread, `synchronized` trên nó có thể bị bỏ (lock elision). Lưu ý hai điểm hay bị hỏi lại: HotSpot **không** thật sự cấp phát object trên stack, và escape analysis **chỉ áp dụng cho code đã được C2 biên dịch**.

Về kích thước: header của một object trên HotSpot 64-bit là 12 byte (mark word 8 byte chứa hash, tuổi GC, trạng thái lock; klass pointer 4 byte khi nén), cộng padding để tròn bội số 8. Vì vậy `new Object()` và một `Integer` đều chiếm 16 byte, gấp 4 lần một `int`.

**Trả lời phỏng vấn:** *"Mỗi thread có một TLAB riêng trong Eden, cấp phát chỉ là tăng con trỏ, không cần đồng bộ, nên new trong Java rất rẻ. Ngoài ra C2 làm escape analysis: object không thoát khỏi method thì được scalar replacement, tức không cấp phát mà biến field thành biến local. Vì vậy tôi không pool object nhỏ, chỉ pool connection, thread, buffer lớn."*

▶ Chạy thử: `java -cp 02-jvm/examples/target/classes com.tutorial.jvm.jit.EscapeAnalysisDemo` — thấy 0 byte cấp phát mỗi lần gọi; chạy lại với `-XX:-DoEscapeAnalysis` để thấy 64 byte/lần.

📖 Chi tiết: [Phần 4 của bản full](../02-jvm/01-jvm-memory-gc.md#phần-4-cấp-phát-object-tlab-escape-analysis)

---

## 4. GC tìm rác thế nào: GC roots, stop-the-world, safepoint

GC không biết bạn "còn định dùng" một object hay không. Nó chỉ dựa vào một tiêu chí khách quan: **còn đường nào đi tới object này không?**

Java dùng **reachability analysis** (phân tích khả năng tiếp cận): bắt đầu từ các **GC roots**, tức những điểm chắc chắn còn sống, đi theo mọi reference như duyệt đồ thị; object nào không đi tới được là **rác**, kể cả khi chúng trỏ lẫn nhau. GC roots gồm: biến local và tham số trên stack của mọi thread đang chạy, static field của class đã nạp, các thread đang sống, JNI reference do code native giữ, và object đang làm monitor của `synchronized`.

Java **không dùng reference counting** (đếm số reference trỏ tới object) vì hai lý do: nó không xử lý được **vòng tham chiếu** (A trỏ B, B trỏ A, không ai khác trỏ tới cả hai, nhưng bộ đếm mỗi bên vẫn là 1), và cập nhật bộ đếm atomic ở mỗi phép gán trong môi trường đa luồng rất đắt.

Từ đây có định nghĩa quan trọng: **memory leak trong Java** là object không còn cần dùng nhưng **vẫn reachable** từ một GC root (mục 8).

Sau khi đánh dấu, có ba cách thu hồi: **mark-sweep** (giải phóng tại chỗ, nhanh nhưng phân mảnh), **mark-compact** (dồn object sống về một đầu, không phân mảnh nhưng chậm), và **copying** (chép object sống sang vùng khác rồi coi vùng cũ là trống). Điểm mấu chốt của copying: **chi phí chỉ tỉ lệ với số object sống**, nên rất hợp với young gen nơi phần lớn object đã chết.

**Stop-the-world (STW)** là khoảng thời gian mọi thread ứng dụng bị dừng để GC làm một số pha; đây chính là "GC pause" gây latency spike. Nhưng JVM không dừng thread ở bất kỳ lệnh nào được, mà chỉ ở **safepoint**: những điểm trong code (cuối vòng lặp, khi return) tại đó JVM biết chính xác ô nào đang chứa reference. Pha STW chỉ bắt đầu khi **tất cả** thread đã tới safepoint. Thời gian chờ này gọi là **time-to-safepoint**; một vòng lặp đếm bằng `int` rất dài bị JIT bỏ lệnh kiểm tra safepoint có thể bắt cả JVM chờ, dù GC chỉ cần vài mili giây. Xem bằng `-Xlog:safepoint`.

**Trả lời phỏng vấn:** *"Java xác định rác bằng reachability: từ GC roots như biến local trên stack, static field, thread đang sống, JNI reference, duyệt đồ thị; object không tới được là rác, kể cả khi chúng trỏ vòng lẫn nhau, đó là lý do không dùng reference counting. Young gen dùng copying vì chi phí chỉ tỉ lệ với object sống. Các pha stop-the-world chỉ bắt đầu khi mọi thread đã vào safepoint, nên time-to-safepoint dài cũng gây pause."*

📖 Chi tiết: [Phần 5 của bản full](../02-jvm/01-jvm-memory-gc.md#phần-5-nguyên-lý-garbage-collection)

---

## 5. Generational GC: Eden, Survivor, Old

Đánh dấu toàn bộ heap vài chục GB mỗi lần GC thì rất đắt. May là có một quan sát đúng với hầu hết ứng dụng, gọi là **weak generational hypothesis**: **hầu hết object chết trẻ** (DTO của một request, iterator, chuỗi tạm), và rất ít reference đi từ object già sang object trẻ. Ý tưởng: chia heap thành **young gen** (dọn thường xuyên, rẻ vì đa số đã chết) và **old gen** (dọn hiếm khi).

Vòng đời của một object:

1. Object mới được cấp phát trong **Eden** (trong TLAB của thread).
2. Eden đầy thì xảy ra **minor GC**: object còn sống được copy sang một vùng **Survivor**, tuổi bằng 1; toàn bộ Eden coi như trống.
3. Hai Survivor (S0, S1) luôn có một vùng trống. Mỗi minor GC, object sống được copy sang Survivor còn lại và tăng tuổi.
4. Khi tuổi đạt **tenuring threshold** (tối đa 15, vì tuổi lưu trong 4 bit của mark word), object được **promote** sang **Old gen**. Nếu Survivor không đủ chỗ, object bị promote sớm (premature promotion), dấu hiệu Survivor quá nhỏ.
5. Old gen đầy thì cần một lần GC lớn hơn.

Thuật ngữ cần nói rõ khi phỏng vấn: **minor/young GC** chỉ dọn young gen (STW nhưng ngắn); **mixed GC** (riêng G1) dọn young cộng một số region old nhiều rác nhất; **full GC** dọn toàn heap kèm Metaspace, thường STW dài và là dấu hiệu cần điều tra. Nguyên nhân full GC hay gặp: old gen đầy, promotion failure, G1 hết region trống để copy (evacuation failure), cấp phát object khổng lồ (humongous) không đủ region liên tiếp, Metaspace chạm ngưỡng, hoặc code gọi `System.gc()`.

Để minor GC không phải quét cả old gen tìm reference trỏ sang young, JVM dùng **card table**: old gen chia thành các ô 512 byte, mỗi lần ghi reference vào field thì một **write barrier** (đoạn code nhỏ JIT chèn vào phép gán) đánh dấu ô đó "bẩn"; minor GC chỉ quét các ô bẩn. G1 mở rộng ý này thành **remembered set** cho từng region.

> ⚠️ Bẫy: "major GC" và "full GC" bị các tài liệu dùng lẫn lộn. Khi trả lời, hãy nói rõ định nghĩa bạn dùng, ví dụ "full GC là dọn toàn heap, stop-the-world".

**Trả lời phỏng vấn:** *"Generational GC dựa trên quan sát hầu hết object chết trẻ. Object được cấp phát ở Eden; minor GC copy object sống sang Survivor và tăng tuổi; đủ tuổi, tối đa 15, hoặc Survivor tràn thì promote sang Old. Minor GC rẻ vì chỉ tốn công cho object sống. Để không phải quét old gen, JVM dùng write barrier đánh dấu card table. Full GC thường do old đầy, promotion hoặc evacuation failure, humongous allocation hoặc System.gc()."*

▶ Chạy thử: `java -Xmx256m -Xlog:gc -cp 02-jvm/examples/target/classes com.tutorial.jvm.gc.GcLogDemo` — đọc từng dòng `Pause Young`; giảm xuống `-Xmx64m` để thấy GC dày đặc.

📖 Chi tiết: [Phần 6 của bản full](../02-jvm/01-jvm-memory-gc.md#phần-6-generational-gc-và-vòng-đời-object)

---

## 6. Các bộ GC và chọn khi nào

Mỗi bộ GC đánh đổi giữa ba mục tiêu: **throughput** (tỉ lệ thời gian CPU dành cho ứng dụng), **latency** (độ dài từng lần pause) và **footprint** (tổng bộ nhớ cần dùng). Không GC nào tối ưu cả ba cùng lúc; chọn GC là chọn hy sinh cái gì.

**Serial GC** dùng một thread duy nhất, dừng toàn bộ ứng dụng khi GC. Đơn giản, overhead thấp nhất, hợp ứng dụng nhỏ hoặc container 1 CPU. Điều quan trọng: JVM **tự chọn Serial** khi thấy máy "client-class" (dưới 2 CPU hoặc dưới khoảng 1792MB RAM), nên một pod limit 1 CPU sẽ chạy Serial GC mà nhiều người không hề biết.

**Parallel GC** giống Serial nhưng dùng nhiều thread GC song song. Vẫn stop-the-world hoàn toàn, nhưng đạt **throughput cao nhất** vì không tốn chi phí cho barrier phức tạp hay thread chạy nền. Hợp batch job, ETL, nơi tổng thời gian chạy quan trọng hơn từng lần pause.

**G1 (Garbage-First)** là **mặc định từ Java 9**, điểm khởi đầu tốt cho đa số web service. G1 chia heap thành nhiều **region** nhỏ bằng nhau (1–32MB), mỗi region đóng vai Eden, Survivor, Old hoặc Humongous và vai trò thay đổi động. Nó tự tăng giảm số region young để đạt mục tiêu pause `-XX:MaxGCPauseMillis` (mặc định **200ms**), và trong ngân sách đó ưu tiên dọn những region **nhiều rác nhất** trước (vì thế mới có tên "Garbage-First"). Khi old gen vượt ngưỡng IHOP (mặc định 45%), G1 chạy concurrent marking song song với ứng dụng, rồi các mixed GC dọn dần old gen. Hai vấn đề hay gặp: **humongous object** (object từ 50% kích thước region trở lên, như mảng byte lớn, JSON dựng trong bộ nhớ) chiếm region riêng và có thể gây full GC; và **evacuation failure** khi hết region trống để copy.

**ZGC** nhắm tới pause **dưới 1ms bất kể heap lớn cỡ nào**. G1 copy object trong pause STW nên pause tăng theo lượng object sống; ZGC thì **copy object trong khi ứng dụng vẫn chạy**. Nó dùng **colored pointers** (vài bit trong con trỏ 64-bit lưu trạng thái GC của object) và **load barrier** (mỗi lần đọc reference từ heap, một đoạn kiểm tra nhỏ xem object đã bị chuyển chưa; nếu rồi thì lấy địa chỉ mới và sửa luôn con trỏ). Từ Java 21 ZGC có thế hệ (Generational ZGC), mặc định từ Java 23. Cái giá: tốn CPU hơn, throughput thấp hơn một chút, không dùng compressed oops, và nếu ứng dụng cấp phát nhanh hơn tốc độ dọn thì thread phải dừng chờ (**allocation stall**).

**Shenandoah** (Red Hat) cùng mục tiêu với ZGC, không có trong Oracle JDK. **CMS** đã bị gỡ từ Java 14, đừng đề xuất nó.

| Tình huống | GC nên chọn | Lý do |
|---|---|---|
| Ứng dụng nhỏ, container 1 CPU, heap dưới ~100MB | Serial | Overhead thấp nhất, heap nhỏ nên pause vẫn ngắn |
| Batch, ETL, chấp nhận pause dài | Parallel | Throughput cao nhất |
| Web service thông thường, heap vài GB đến vài chục GB | G1 | Mặc định, cân bằng, tự điều chỉnh theo mục tiêu pause |
| SLA p99 rất chặt, heap rất lớn | Generational ZGC (Java 21+) | Pause dưới 1ms, không tăng theo heap |

Nguyên tắc tuning: bắt đầu với G1, đặt kích thước heap hợp lý, **bật GC log ngay từ đầu**, đo trước khi chỉnh, mỗi lần chỉ đổi một tham số. Thường cách hiệu quả nhất là **giảm allocation rate trong code và sửa leak**, chứ không phải vặn cờ GC.

> ⚠️ Bẫy: đặt `-Xmn` (kích thước young gen) khi dùng G1. Làm vậy khóa cứng young gen, G1 mất khả năng tự điều chỉnh để đạt `MaxGCPauseMillis`. Với G1 chỉ nên đặt mục tiêu pause và kích thước heap.

**Trả lời phỏng vấn:** *"Chọn GC là đánh đổi giữa throughput, latency và footprint. Serial cho app nhỏ hoặc 1 CPU, và JVM tự chọn nó trong container dưới 2 CPU, một cái bẫy hay gặp. Parallel cho batch vì throughput cao nhất. G1 là mặc định từ Java 9, chia heap thành region, tự điều chỉnh young gen để đạt MaxGCPauseMillis 200ms và ưu tiên region nhiều rác nhất. ZGC dùng colored pointers và load barrier để di chuyển object đồng thời, pause dưới 1ms không phụ thuộc heap, đổi lại tốn CPU hơn và có thể allocation stall. Tôi bắt đầu bằng G1, bật GC log, đo rồi mới chỉnh."*

▶ Chạy thử: `java -Xmx256m -Xlog:gc -XX:+UseSerialGC -cp 02-jvm/examples/target/classes com.tutorial.jvm.gc.GcLogDemo` — đổi lần lượt sang `-XX:+UseParallelGC`, `-XX:+UseZGC` (hoặc bỏ cờ để dùng G1) và so số lần GC, tổng thời gian pause.

📖 Chi tiết: [Phần 7 của bản full](../02-jvm/01-jvm-memory-gc.md#phần-7-các-bộ-gc-trong-hotspot)

---

## 7. Reference types: strong, soft, weak, phantom

Đôi khi bạn muốn "trỏ tới" một object mà **không giữ nó sống**, ví dụ cache gắn dữ liệu phụ cho object, hay dọn tài nguyên native khi object Java tương ứng bị thu hồi. Package `java.lang.ref` cung cấp các loại reference yếu hơn:

- **Strong** là reference bình thường; object còn reachable qua nó thì không bao giờ bị thu hồi.
- **Soft** (`SoftReference`) giữ object cho tới khi JVM **thiếu bộ nhớ**; JVM đảm bảo dọn hết soft reference trước khi ném OOM. Nghe hợp làm cache nhưng thực tế nên tránh: cache bị xóa hàng loạt đúng lúc tải cao nhất, mọi request đổ xuống DB. Dùng cache có giới hạn kích thước rõ ràng như Caffeine.
- **Weak** (`WeakReference`) không giữ object sống; object chỉ còn weak reference sẽ bị thu hồi **ở lần GC kế tiếp**. Dùng cho `WeakHashMap` và làm key của `ThreadLocalMap`.
- **Phantom** (`PhantomReference`) có `get()` **luôn trả `null`**; chỉ dùng để biết object đã bị thu hồi để dọn tài nguyên liên quan. Đây là nền tảng của `Cleaner` (Java 9), cách hiện đại thay cho `finalize()` đã bị deprecated.

`finalize()` bị khai tử vì không đảm bảo thời điểm chạy (thậm chí không đảm bảo có chạy), làm object cần ít nhất hai chu kỳ GC mới thu hồi được, và có thể "hồi sinh" object. Kể cả với `Cleaner`, nó chỉ là lưới an toàn: vẫn phải đóng tài nguyên tường minh bằng try-with-resources.

**Trả lời phỏng vấn:** *"Có bốn loại reference. Strong là bình thường. Soft giữ tới khi thiếu bộ nhớ, nhưng làm cache thì tệ vì bị xóa hàng loạt đúng lúc tải cao, nên tôi dùng Caffeine có giới hạn. Weak bị thu hồi ở lần GC kế tiếp, dùng cho WeakHashMap và key của ThreadLocalMap. Phantom thì get luôn null, chỉ để biết object đã bị thu hồi, là nền của Cleaner thay cho finalize."*

▶ Chạy thử: `java -cp 02-jvm/examples/target/classes com.tutorial.jvm.gc.ReferenceTypesDemo` — quan sát weak reference bị dọn sau GC; thêm `-XX:+DisableExplicitGC` để thấy `System.gc()` bị bỏ qua và weak reference còn nguyên.

📖 Chi tiết: [Phần 8 của bản full](../02-jvm/01-jvm-memory-gc.md#phần-8-reference-types-strong-soft-weak-phantom)

---

## 8. Memory leak trong Java

Nhiều người nghĩ "Java có GC nên không leak". Sai. Trong C, leak là quên `free()`. Trong Java, **leak là object không còn cần dùng nhưng vẫn reachable từ một GC root**, nên GC không được phép thu hồi.

**Dấu hiệu nhận biết:** biểu đồ heap có dạng răng cưa (tăng dần rồi tụt mỗi lần GC). Ứng dụng khỏe thì **đáy răng cưa** (heap ngay sau GC) nằm ngang; ứng dụng leak thì đáy răng cưa **đi lên dần**, full GC ngày càng thường xuyên và thu hồi ngày càng ít, cuối cùng là OOM.

Các nguồn leak hay gặp nhất:

1. **Static collection hoặc cache không giới hạn.** Một `static Map` là GC root; mọi thứ bỏ vào sống mãi nếu không xóa. Biến thể: key mutable bị sửa sau khi put (entry thành mồ côi), metrics với tag cardinality cao (mỗi `userId` một meter mới). Sửa: Caffeine có giới hạn kích thước và TTL.
2. **ThreadLocal trên thread pool.** Giá trị ThreadLocal nằm trong `ThreadLocalMap` thuộc **chính object `Thread`**. Thread của Tomcat sống suốt đời ứng dụng, nên quên `remove()` là giá trị không bao giờ được thu hồi. Tệ hơn, request sau chạy trên cùng thread có thể **thấy dữ liệu của request trước**, tức là lỗi bảo mật. Luôn `remove()` trong `finally`.
3. **Listener/callback không hủy đăng ký.** `bus.register(this::onEvent)` ngầm giữ `this`; một event bus sống lâu sẽ giữ mọi object đã đăng ký. Inner class không static cũng giữ ngầm reference tới object bên ngoài.
4. **Resource không đóng**: connection, stream, `ResultSet`. Một số còn giữ bộ nhớ native (ví dụ `Inflater` của zlib), heap trông bình thường nhưng RSS tăng dần. Dùng try-with-resources; HikariCP có `leakDetectionThreshold` để log nơi mượn connection quá lâu.
5. **ClassLoader leak**: chỉ một reference từ bên ngoài tới một object của webapp cũ (qua ThreadLocal, JDBC driver còn đăng ký trong `DriverManager`, thread không được dừng) là giữ lại **toàn bộ classloader và mọi class** của webapp đó. Chuỗi giữ là: object giữ class của nó, class giữ classloader, classloader giữ mọi class nó đã nạp. Triệu chứng là Metaspace tăng sau mỗi lần redeploy.

Cách chẩn đoán: xác nhận heap sau GC tăng dần; lấy heap dump (`jcmd <pid> GC.heap_dump`); mở bằng Eclipse MAT, xem **Dominator Tree** (object nào giữ nhiều bộ nhớ nhất) và **Path to GC Roots** (chuỗi reference từ root tới object nghi ngờ, trả lời câu hỏi "ai đang giữ nó"). Chi tiết ở mục 13.

```java
try {
    UserContext.set(user);
    chain.doFilter(req, res);
} finally {
    UserContext.clear(); // BẮT BUỘC: thread của Tomcat được tái sử dụng cho request khác
}
```

**Trả lời phỏng vấn:** *"Leak trong Java là object không còn dùng nhưng vẫn reachable từ GC root, nên GC không thu hồi được. Dấu hiệu là heap sau mỗi full GC tăng dần. Nguồn hay gặp: static map hoặc cache không giới hạn, ThreadLocal không remove trên thread pool, vừa leak vừa lộ dữ liệu giữa request, listener không hủy đăng ký, resource không đóng, và classloader leak. Tôi chẩn đoán bằng heap dump rồi dùng MAT xem Dominator Tree và Path to GC Roots để tìm ai đang giữ object."*

▶ Chạy thử: `java -Xmx128m -cp 02-jvm/examples/target/classes com.tutorial.jvm.memory.MemoryLeakDemo leak` — heap sau GC tăng 10MB mỗi đợt; chạy lại với tham số `fix` để thấy nó nằm ngang.

📖 Chi tiết: [Phần 9 của bản full](../02-jvm/01-jvm-memory-gc.md#phần-9-memory-leak-trong-java)

---

## 9. Các loại OutOfMemoryError

`OutOfMemoryError` không chỉ có một loại. **Message đi kèm** cho bạn biết vùng nào cạn, và hướng điều tra khác hẳn nhau. Câu hỏi "gặp OOM bạn làm gì?" luôn nên bắt đầu bằng "tùy message".

- **`Java heap space`**: heap không đủ chỗ cho object mới sau khi GC đã chạy. Do leak, dữ liệu quá lớn (load cả bảng, đọc file lớn vào một `byte[]`) hoặc heap quá nhỏ. Lấy heap dump phân tích; dùng streaming hoặc phân trang; chỉ tăng `-Xmx` khi chắc là ứng dụng thật sự cần.
- **`GC overhead limit exceeded`**: JVM dành hơn 98% thời gian để GC mà thu hồi dưới 2% heap. Bản chất giống heap space; tắt kiểm tra này chỉ là che giấu vấn đề.
- **`Metaspace`**: quá nhiều class, thường do classloader leak hoặc code sinh class động liên tục (tạo proxy CGLIB/ByteBuddy mới mỗi request, biên dịch script mỗi lần). Kiểm tra bằng `jcmd <pid> VM.classloader_stats`, `jstat -class`.
- **`unable to create native thread`**: không tạo được thread mới vì vượt `ulimit -u`, giới hạn số process của container, hoặc hết native memory cho stack. Lấy thread dump tìm thread leak, dùng thread pool có giới hạn.
- **`Direct buffer memory`**: direct ByteBuffer vượt `-XX:MaxDirectMemorySize`, hay gặp với Netty, WebClient.
- **Bị OOMKilled (exit 137) mà không có OOM trong log**: không phải lỗi của JVM mà là kernel giết process vì tổng bộ nhớ vượt limit (mục 2).

Cấu hình production nên có sẵn:

```bash
java -XX:MaxRAMPercentage=75.0 \
     -XX:+HeapDumpOnOutOfMemoryError -XX:HeapDumpPath=/dumps \
     -XX:+ExitOnOutOfMemoryError \
     -Xlog:gc*:file=/logs/gc.log:time,uptime,level,tags:filecount=5,filesize=20m \
     -jar app.jar
```

`HeapDumpPath` nên là volume bền vững; `ExitOnOutOfMemoryError` cho process thoát ngay để Kubernetes khởi động lại sạch sẽ thay vì chạy tiếp trong trạng thái hỏng.

> ⚠️ Bẫy: catch `OutOfMemoryError` để "chạy tiếp". Khi OOM xảy ra, bất kỳ thread nào cũng có thể thất bại giữa chừng (lock chưa nhả, cấu trúc dữ liệu cập nhật dở), tiếp tục chạy nguy hiểm hơn dừng hẳn.

**Trả lời phỏng vấn:** *"Đầu tiên tôi đọc message để biết vùng nào cạn. Java heap space hay GC overhead limit thì lấy heap dump phân tích leak hoặc dữ liệu quá lớn. Metaspace thường là classloader leak hoặc sinh class động. Unable to create native thread là quá nhiều thread hoặc chạm giới hạn OS. Direct buffer memory thường liên quan Netty. Pod bị kill exit 137 mà không có OOM trong log là kernel OOMKill, phải xem non-heap bằng NMT. Production tôi luôn bật HeapDumpOnOutOfMemoryError, ExitOnOutOfMemoryError và GC log, và không catch OOM."*

▶ Chạy thử: `java -Xmx32m -XX:+HeapDumpOnOutOfMemoryError -XX:HeapDumpPath=oom.hprof -cp 02-jvm/examples/target/classes com.tutorial.jvm.memory.HeapOomDemo heap` — tái hiện `Java heap space` và có file dump để mở bằng MAT; thử thêm tham số `array` hoặc `direct` (với `-XX:MaxDirectMemorySize=16m`) để thấy các message khác.

📖 Chi tiết: [Phần 10 của bản full](../02-jvm/01-jvm-memory-gc.md#phần-10-các-loại-outofmemoryerror)

---

## 10. Class loading và parent delegation

JVM nạp class **lười**: chỉ khi code cần một class lần đầu mới tìm, đọc và chuẩn bị nó. Vòng đời gồm ba pha:

1. **Loading**: tìm file `.class` theo tên đầy đủ, đọc vào Metaspace, tạo object `java.lang.Class` trên heap.
2. **Linking**: **Verification** kiểm tra bytecode hợp lệ và an toàn; **Preparation** cấp chỗ cho static field với **giá trị mặc định** (0, `null`), chưa chạy code của bạn; **Resolution** thay các tham chiếu dạng chuỗi tên (symbolic reference) bằng tham chiếu thật, làm lười khi lệnh dùng tới lần đầu.
3. **Initialization**: chạy `<clinit>`, gồm các phép gán static và khối `static {}` theo thứ tự trong source. Chỉ xảy ra khi có **active use**: `new`, gọi static method, đọc static field không phải hằng compile-time, `Class.forName`, hoặc initialize một subclass.

Ba hệ quả hay bị hỏi: `NoSuchMethodError` dù compile thành công thường là **xung đột phiên bản dependency** (compile với version A, lúc chạy classpath có version B), lộ ra ở bước Resolution; static initializer ném exception thì lần đầu gặp `ExceptionInInitializerError`, các lần sau là `NoClassDefFoundError: Could not initialize class X` (hãy tìm lỗi đầu tiên); và JVM đảm bảo `<clinit>` chạy **đúng một lần, thread-safe**, nên **holder idiom** là cách làm lazy singleton không cần lock.

**Các classloader có sẵn:** **Bootstrap** (viết bằng C++, nạp class lõi như `java.lang.*`, với class của nó `getClassLoader()` trả `null`), **Platform** (Java 9+, thay Extension của Java 8, nạp module như `java.sql`), và **Application** (nạp classpath của ứng dụng). Ngoài ra có custom classloader như của Tomcat cho từng webapp, `LaunchedClassLoader` của Spring Boot fat jar, `RestartClassLoader` của DevTools.

**Parent delegation**: khi được yêu cầu nạp class, classloader **hỏi cha trước**; chỉ khi cha không tìm thấy mới tự tìm. Thứ tự hỏi là Application, Platform, Bootstrap. Lợi ích: không ai thay được class lõi như `java.lang.String` bằng class giả trong classpath (Bootstrap luôn thắng), mỗi class lõi chỉ có một bản, và mọi nơi thấy cùng một kiểu. Viết custom classloader thì override `findClass` để giữ delegation; override `loadClass` là phá nó.

Delegation bị phá **có chủ đích** ở: **Tomcat** (tìm trong webapp trước để mỗi webapp dùng version thư viện riêng), **SPI và Thread Context ClassLoader** (code JDK ở loader cha cần nạp JDBC driver nằm ở loader con, nên dùng context classloader của thread), OSGi, và hot reload.

**Danh tính class là cặp (tên đầy đủ, classloader).** Cùng một file `.class` nạp bởi hai classloader là hai kiểu khác nhau, dẫn tới lỗi trông vô lý `ClassCastException: com.app.User cannot be cast to com.app.User`, hay gặp nhất với Spring Boot DevTools.

**Trả lời phỏng vấn:** *"Class loading có ba pha: Loading đọc bytecode và tạo object Class; Linking gồm Verification, Preparation gán giá trị mặc định cho static field, Resolution thay symbolic reference; Initialization chạy static block và phép gán static khi có active use, và JVM đảm bảo nó thread-safe. Có ba classloader: Bootstrap, Platform, Application. Theo parent delegation, loader hỏi cha trước rồi mới tự tìm, để không ai thay được class lõi. Danh tính class là tên cộng classloader, nên cùng class nạp bởi hai loader gây lỗi User cannot be cast to User. Delegation bị phá có chủ đích ở Tomcat và ở SPI qua thread context classloader."*

▶ Chạy thử: `java -cp 02-jvm/examples/target/classes com.tutorial.jvm.classloading.ClassInitOrderDemo` — thấy active và passive use, holder idiom, `ExceptionInInitializerError` rồi `NoClassDefFoundError`; tiếp theo chạy `com.tutorial.jvm.classloading.ClassLoaderHierarchyDemo` (thêm `-Xlog:class+load`) để thấy chuỗi parent và lỗi "X cannot be cast to X".

📖 Chi tiết: [Phần 1](../02-jvm/02-classloading-jit-tuning.md#phần-1-class-loading--loading-linking-initialization) và [Phần 2 của bản full](../02-jvm/02-classloading-jit-tuning.md#phần-2-các-classloader-và-parent-delegation)

---

## 11. JIT ở mức cần biết

Bytecode có hai cách chạy. **Interpreter** đọc và thực hiện từng lệnh: chạy được ngay nhưng chậm. **JIT (Just-In-Time) compiler** biên dịch những method "nóng" (gọi rất nhiều lần) thành mã máy lưu trong **code cache**: tốn thời gian lúc đầu nhưng sau đó nhanh ngang C. HotSpot kết hợp cả hai, và điểm mạnh là JIT tối ưu dựa trên **profile thực tế** đang chạy (kiểu thực tế tại mỗi lời gọi, nhánh nào hay chạy), điều compiler biên dịch trước khó làm được.

HotSpot có hai compiler: **C1** biên dịch nhanh, tối ưu cơ bản, giúp ứng dụng sớm nhanh lên; **C2** biên dịch chậm nhưng tối ưu sâu (escape analysis, inlining sâu, tối ưu vòng lặp). **Tiered compilation** (mặc định) kết hợp chúng: method nóng thường đi từ interpreter, sang C1 có thu thập profile, rồi C2.

C2 tối ưu **theo giả định** ("ở lời gọi này kiểu luôn là `Circle`, inline luôn"). Khi giả định sai (một class mới được nạp, nhánh hiếm bỗng chạy), JVM **deoptimize**: bỏ mã đã biên dịch, quay về interpreter rồi có thể biên dịch lại.

Tối ưu quan trọng nhất là **inlining** (thay lời gọi method bằng thân method), vì nó mở đường cho mọi tối ưu khác; nhờ vậy getter, setter, method nhỏ gần như miễn phí. Lời gọi interface tại một chỗ chỉ thấy 1–2 kiểu thực tế thì JIT inline được; từ 3 kiểu trở lên (megamorphic) thì không, và chậm hơn ở hot path.

Hai hệ quả thực tế:

- **Warm-up**: ứng dụng Java chạy chậm hơn trong vài phút đầu vì code còn chạy bằng interpreter. Trên Kubernetes, pod mới nhận traffic ngay có thể gây timeout dây chuyền; nên chỉ báo readiness sau khi warm-up, dùng slow start ở load balancer, hoặc AppCDS/CRaC/GraalVM Native Image để khởi động nhanh hơn.
- **Benchmark**: đo bằng `System.nanoTime()` quanh vòng lặp là sai, vì có warm-up, OSR thay code giữa chừng, và dead code elimination (JIT xóa luôn code có kết quả không được dùng). Hãy dùng **JMH**, có vòng warm-up, fork JVM riêng, và `Blackhole` để ngăn JIT xóa code.

> ⚠️ Bẫy: log production đầy `java.lang.NullPointerException` mà không có dòng `at ...` nào. Đó là `OmitStackTraceInFastThrow`: exception ngầm bị ném lặp lại ở cùng chỗ trong code đã C2 biên dịch được thay bằng exception dựng sẵn không có stack trace. Tìm lần xuất hiện đầu tiên trong log, hoặc chạy với `-XX:-OmitStackTraceInFastThrow`.

**Trả lời phỏng vấn:** *"HotSpot bắt đầu bằng interpreter để khởi động nhanh và thu thập profile, rồi JIT biên dịch method nóng thành mã máy. C1 biên dịch nhanh, tối ưu cơ bản; C2 chậm nhưng tối ưu sâu dựa trên profile, quan trọng nhất là inlining. C2 tối ưu theo giả định, sai thì deoptimize. Hệ quả là ứng dụng Java cần warm-up, nên trên Kubernetes tôi chỉ cho readiness sau khi warm-up, và benchmark thì phải dùng JMH."*

▶ Chạy thử: `java -cp 02-jvm/examples/target/classes com.tutorial.jvm.jit.JitWarmupDemo` — vòng đầu chậm, sau nhanh hàng chục lần; chạy thêm với `-Xint` để thấy mọi vòng đều chậm như nhau.

📖 Chi tiết: [Phần 3](../02-jvm/02-classloading-jit-tuning.md#phần-3-execution-engine--interpreter-và-jit) và [Phần 4 của bản full](../02-jvm/02-classloading-jit-tuning.md#phần-4-các-tối-ưu-của-jit)

---

## 12. Các flag hay hỏi và JVM trong container

Flag JVM có ba dạng: `-X...` (như `-Xmx`), `-XX:+Flag`/`-XX:-Flag` (bật/tắt), `-XX:Flag=value` (đặt giá trị). Muốn biết JVM **thực sự** đang dùng giá trị nào sau khi tự tính theo máy, dùng `java -XX:+PrintFlagsFinal -version` hoặc `jcmd <pid> VM.flags` với process đang chạy.

| Flag | Ý nghĩa | Ghi chú |
|---|---|---|
| `-Xms` / `-Xmx` | Heap ban đầu / tối đa | Trên server nên đặt bằng nhau để heap ổn định, thiếu RAM thì lộ ngay lúc khởi động |
| `-XX:MaxRAMPercentage=75.0` | Heap tối đa theo % RAM container | Dùng thay `-Xmx` cố định trong container |
| `-Xss` | Stack mỗi thread | Giảm nếu có rất nhiều thread |
| `-XX:MaxMetaspaceSize` | Giới hạn Metaspace | Để classloader leak lộ ra sớm |
| `-XX:+UseG1GC` / `+UseZGC` / ... | Chọn GC | Chỉ định tường minh để tránh bị chọn Serial |
| `-XX:MaxGCPauseMillis` | Mục tiêu pause của G1 | Mặc định 200ms |
| `-XX:+HeapDumpOnOutOfMemoryError` | Tự dump khi OOM | Kèm `HeapDumpPath` trỏ vào volume |
| `-XX:+ExitOnOutOfMemoryError` | Thoát ngay khi OOM | Để orchestrator restart |
| `-Xlog:gc*` | GC log (Java 9+) | Thay cho `-XX:+PrintGCDetails` đã bị gỡ |

**Container awareness.** Từ Java 10 (backport về 8u191), JVM đọc giới hạn RAM và CPU từ cgroup thay vì nhìn RAM, CPU của cả máy host; cgroup v2 chỉ được hỗ trợ từ Java 15 (backport 11.0.16), nên dùng JDK từ 17 trở lên cho chắc. Ba điểm cần nhớ:

1. Không đặt gì thì heap mặc định chỉ **25% RAM container**, rất lãng phí với container chỉ chạy một JVM. Luôn đặt `MaxRAMPercentage`.
2. Số CPU JVM thấy quyết định số thread GC, kích thước `ForkJoinPool.commonPool`, thread pool của nhiều framework, và **dưới 2 CPU thì JVM tự chọn Serial GC**.
3. **CPU throttling**: Kubernetes thực thi CPU limit bằng CFS quota theo chu kỳ 100ms, cộng dồn trên mọi thread. Limit 1 CPU mà JVM chạy 8 thread GC song song thì quota hết sau khoảng 12ms, **cả process bị dừng** 88ms còn lại. Kết quả là latency spike dù CPU trung bình trên dashboard chỉ 40%. Theo dõi metric `container_cpu_cfs_throttled_periods_total`; cách xử lý là bỏ CPU limit (chỉ giữ request) hoặc đặt `-XX:ActiveProcessorCount` khớp limit.

**Trả lời phỏng vấn:** *"Trong container tôi dùng MaxRAMPercentage khoảng 75% thay cho Xmx cố định, chỉ định GC tường minh, giới hạn Metaspace, bật HeapDumpOnOutOfMemoryError ghi vào volume, ExitOnOutOfMemoryError, GC log xoay vòng và JFR chạy liên tục. JVM đọc giới hạn từ cgroup từ Java 10; heap mặc định chỉ 25% RAM, dưới 2 CPU thì tự chọn Serial GC. CPU limit thấp còn gây throttling theo chu kỳ 100ms làm latency spike dù CPU trung bình thấp."*

📖 Chi tiết: [Phần 6](../02-jvm/02-classloading-jit-tuning.md#phần-6-jvm-flags-quan-trọng) và [Phần 7 của bản full](../02-jvm/02-classloading-jit-tuning.md#phần-7-jvm-trong-container)

---

## 13. Công cụ troubleshoot: GC log, jcmd, thread dump, heap dump

### GC log

GC log là nguồn thông tin quan trọng nhất cho vấn đề bộ nhớ và latency, chi phí rất thấp nên **luôn bật trên production**. Từ Java 9 dùng unified logging, ví dụ `-Xlog:gc*,safepoint:file=gc.log:time,uptime,level,tags:filecount=5,filesize=20m`. Một dòng log của G1:

```
[2024-05-01T10:00:00.123+0700][12.345s][info][gc] GC(42) Pause Young (Normal) (G1 Evacuation Pause) 512M->128M(1024M) 15.234ms
```

Đọc bằng lời: lần GC thứ 42 là một young pause bình thường do Eden đầy; heap đang dùng giảm từ 512MB xuống 128MB trên tổng 1024MB; ứng dụng bị dừng 15ms. Những dòng cần chú ý: `Pause Full (...)` (điều tra ngay, phần trong ngoặc là nguyên nhân), `To-space exhausted` (G1 hết chỗ copy, thường dẫn tới full GC), `G1 Humongous Allocation` lặp nhiều (có object lớn). Chỉ số nên theo dõi: p99 pause, allocation rate, và **xu hướng heap sau GC**.

### jcmd và các công cụ khác

**`jcmd`** là công cụ "tất cả trong một", được khuyến nghị thay cho `jmap`, `jstack`, `jinfo`:

```bash
jcmd                                     # liệt kê process Java
jcmd <pid> VM.flags                      # flag đang dùng
jcmd <pid> Thread.print -l               # thread dump
jcmd <pid> GC.heap_dump /dumps/heap.hprof   # heap dump (kích hoạt full GC trước)
jcmd <pid> GC.class_histogram            # số instance theo class
jcmd <pid> VM.native_memory summary      # cần chạy JVM với -XX:NativeMemoryTracking
jcmd <pid> JFR.start duration=60s filename=/tmp/rec.jfr
```

`jstat -gcutil <pid> 1000` in mỗi giây phần trăm sử dụng Eden, Old, Metaspace và số lần young/full GC: nếu cột Old tiến dần tới 100% trong khi số full GC tăng liên tục thì sắp OOM. **JFR** (Java Flight Recorder) là "hộp đen máy bay" tích hợp trong JVM, overhead chỉ khoảng 1–2% nên có thể bật liên tục trên production, phân tích bằng JDK Mission Control. **async-profiler** tạo flame graph CPU và không bị "safepoint bias" (lỗi của profiler cũ chỉ lấy mẫu được ở safepoint), rất hợp điều tra CPU cao. Trong Kubernetes, các công cụ này phải chạy **cùng user và cùng container** với JVM; image JRE tối giản có thể không có `jcmd`, nên hãy chuẩn bị sẵn `kubectl debug` hoặc bật JFR từ đầu.

### Thread dump

**Thread dump** là ảnh chụp mọi thread tại một thời điểm: trạng thái, stack trace, lock đang giữ hoặc chờ. Đây là công cụ số một khi ứng dụng treo, chậm hoặc ăn CPU. Các trạng thái cần hiểu đúng:

- **`RUNNABLE`**: đang chạy hoặc sẵn sàng chạy, **kể cả đang chờ I/O ở tầng native**. Thread `RUNNABLE` tại `socketRead0` thực chất đang chờ mạng, không dùng CPU.
- **`BLOCKED`**: chờ vào một khối `synchronized` mà thread khác đang giữ (`waiting to lock <0x...>`).
- **`WAITING` / `TIMED_WAITING`**: chờ vô thời hạn hoặc có thời hạn (`wait`, `join`, `park`, `sleep`). Thread chờ `ReentrantLock` là **WAITING** chứ không phải BLOCKED.

Pattern hay gặp: nhiều thread BLOCKED cùng một lock là **lock contention** (thường do làm I/O trong `synchronized`); mọi request thread `RUNNABLE` trong `socketRead0` là **hạ nguồn chậm, thiếu timeout**; nhiều thread WAITING tại `HikariPool.getConnection` là **cạn connection pool**; worker `TIMED_WAITING` tại `LinkedBlockingQueue.poll` là bình thường (đang rảnh). **Deadlock Java** được `jstack`/`jcmd Thread.print` tự phát hiện và in "Found one Java-level deadlock" ở cuối dump; deadlock ở tầng DB thì không hiện như vậy. **Nguyên tắc vàng**: lấy 3–5 dump cách nhau 5–10 giây, chỉ thread nằm **cùng chỗ qua nhiều dump** mới là vấn đề.

Tìm thread ăn CPU trên Linux: `top -H -p <pid>` lấy thread id dạng thập phân, `printf '%x\n' <tid>` đổi sang hex, rồi tìm `nid=0x...` trong thread dump. Nếu thread nóng là thread GC (`GC Thread#0`, `G1 Conc#0`) thì vấn đề nằm ở **bộ nhớ**, không phải logic code.

### Heap dump

Lấy bằng `jcmd <pid> GC.heap_dump` hoặc tự động khi OOM. Ba lưu ý trên production: lấy dump gây **stop-the-world** (heap 8GB có thể dừng vài giây đến vài chục giây) nên rút instance khỏi load balancer trước; file lớn bằng phần heap đang dùng nên cần đủ disk; và dump **chứa dữ liệu nhạy cảm** (password, token, thông tin khách hàng). Trong Eclipse MAT, đi theo thứ tự: **Leak Suspects** → **Histogram** (class có số instance bất thường) → **Dominator Tree** (object giữ nhiều bộ nhớ nhất; *retained heap* là tổng bộ nhớ được giải phóng nếu object đó bị thu hồi) → **Path to GC Roots** loại trừ weak/soft reference (ai đang giữ nó) → so sánh hai dump cách nhau vài giờ.

**Trả lời phỏng vấn:** *"GC log luôn bật vì rất rẻ; tôi chú ý Pause Full, To-space exhausted và xu hướng heap sau GC. Công cụ chính là jcmd để lấy thread dump, heap dump, xem flag và điều khiển JFR; JFR chạy liên tục vì overhead chỉ 1–2%, CPU cao thì dùng async-profiler. Thread dump tôi lấy 3 đến 5 lần, nhớ rằng RUNNABLE trong socketRead là đang chờ mạng và nhiều thread chờ HikariPool.getConnection là cạn connection pool. Heap dump lấy trên instance đã rút khỏi load balancer, phân tích bằng MAT qua Dominator Tree và Path to GC Roots."*

▶ Chạy thử: `java -cp 02-jvm/examples/target/classes com.tutorial.jvm.troubleshoot.DeadlockThreadDumpDemo 60` — trong lúc chạy, mở terminal khác gõ `jcmd` lấy pid rồi `jcmd <pid> Thread.print` để thấy "Found one Java-level deadlock".

📖 Chi tiết: [Phần 8](../02-jvm/02-classloading-jit-tuning.md#phần-8-gc-logging), [Phần 9](../02-jvm/02-classloading-jit-tuning.md#phần-9-công-cụ-troubleshoot), [Phần 10](../02-jvm/02-classloading-jit-tuning.md#phần-10-phân-tích-thread-dump) và [Phần 11 của bản full](../02-jvm/02-classloading-jit-tuning.md#phần-11-phân-tích-heap-dump)

---

## 14. Quy trình xử lý sự cố production

Vòng senior hay hỏi dạng tình huống "service bị X, bạn làm gì?". Interviewer muốn thấy **quy trình**, không chỉ tên công cụ.

**Nguyên tắc chung:** khôi phục dịch vụ trước, nhưng **thu thập bằng chứng trước khi restart** (thread dump, heap dump nếu khả thi, GC log, metrics), vì restart xóa sạch bằng chứng. Khoanh phạm vi: một instance hay tất cả, bắt đầu từ khi nào, có trùng deploy, traffic tăng hay sự cố hạ nguồn không. Mỗi lần chỉ thay đổi một thứ, cuối cùng viết postmortem.

**CPU 100%:** kiểm tra trước có phải CPU throttling của container không. Tìm thread nóng bằng `top -H` + thread dump, hoặc async-profiler 30–60 giây. Phân loại: thread GC nóng thì chuyển sang điều tra bộ nhớ; thread ứng dụng thì stack trace lặp lại chỉ ra code (vòng lặp vô hạn, regex backtracking với input xấu, thuật toán O(n²), serialize JSON khổng lồ); thread JIT thì xem khởi động, code cache. Giảm thiểu bằng rollback, scale out, rate limit, feature flag; sau đó sửa gốc và thêm alert.

**Memory leak / OOM:** đọc message OOM (mục 9). Xác nhận leak bằng **heap sau GC** tăng dần, không phải heap tổng dao động. Lấy heap dump, phân tích MAT. Nếu OOMKilled mà không có OOM Java thì vấn đề nằm ngoài heap, kiểm tra bằng NMT.

**Latency spike:** dùng distributed tracing để biết thời gian nằm trong JVM hay ở hạ nguồn. Trong JVM thì kiểm tra GC pause, time-to-safepoint, lock contention, thread pool hoặc connection pool cạn, CPU throttling, warm-up sau deploy. Ở hạ nguồn thì xem slow query, N+1, service khác chậm mà thiếu timeout gây **cascading failure** (lỗi lan truyền). Phòng ngừa bằng timeout ở mọi lời gọi ra ngoài, circuit breaker và bulkhead.

**Treo mà CPU thấp:** thread đang **chờ** cái gì đó. Lấy thread dump nhiều lần: deadlock, chờ connection pool (ai đang giữ connection? có gọi HTTP trong transaction không?), chờ hạ nguồn không có timeout (`RestTemplate` mặc định không có timeout).

| Triệu chứng | Công cụ đầu tiên |
|---|---|
| CPU cao | `top -H`, thread dump, async-profiler, JFR |
| Heap tăng / OOM | GC log, `jstat -gcutil`, heap dump + MAT |
| RSS lớn hơn heap, OOMKilled | NMT `jcmd VM.native_memory`, đếm thread |
| Latency spike | Tracing, GC log, thread dump, metric của các pool |
| Treo | Thread dump nhiều lần |
| Metaspace tăng | `jcmd VM.classloader_stats`, `-Xlog:class+load` |

**Trả lời phỏng vấn:** *"Tôi khôi phục dịch vụ trước nhưng luôn thu thập thread dump, heap dump nếu được, GC log và metrics trước khi restart, rồi khoanh phạm vi theo instance, thời điểm, deploy. CPU cao thì tìm thread nóng bằng top -H hoặc async-profiler, phân biệt thread GC với thread ứng dụng. Memory thì xem heap sau GC có tăng dần không rồi phân tích heap dump. Latency thì dùng tracing để biết thời gian nằm trong JVM hay hạ nguồn. Treo mà CPU thấp thì thread dump để xem đang chờ gì. Cuối cùng là sửa gốc, thêm alert và viết postmortem."*

📖 Chi tiết: [Phần 12 của bản full](../02-jvm/02-classloading-jit-tuning.md#phần-12-quy-trình-xử-lý-sự-cố-production)

---

## Câu hỏi phỏng vấn hay gặp nhất

**Q1. Mô tả các vùng nhớ của JVM. Vùng nào dùng chung giữa các thread?**
<details><summary>Đáp án</summary>

Heap và Metaspace dùng chung; JVM stack, PC register và native stack là riêng của từng thread.

Heap chứa mọi object, do GC quản lý. Metaspace chứa metadata class trong native memory từ Java 8, thay cho PermGen. Mỗi thread có stack gồm các frame chứa biến local và operand stack. Điểm cộng: nhắc tới bộ nhớ ngoài heap (code cache, direct buffer, thread stack) làm RSS lớn hơn `-Xmx`, rất quan trọng khi chạy container.

</details>

**Q2. PermGen và Metaspace khác nhau thế nào?**
<details><summary>Đáp án</summary>

PermGen (đến Java 7) là một phần heap kích thước cố định; Metaspace (từ Java 8) nằm trong native memory, mặc định không giới hạn.

PermGen rất khó đoán kích thước nên hay gây OOM khi redeploy. Metaspace quản lý metadata theo từng classloader, classloader chết thì trả lại bộ nhớ. Điểm cộng: vẫn nên đặt `MaxMetaspaceSize` để classloader leak lộ ra sớm thay vì ăn hết RAM container.

</details>

**Q3. GC xác định object nào là rác như thế nào? Vì sao Java không dùng reference counting?**
<details><summary>Đáp án</summary>

Bằng reachability analysis: duyệt đồ thị reference từ GC roots, object không tới được là rác.

GC roots gồm biến local trên stack, static field, thread đang sống, JNI reference, object làm monitor. Reference counting không xử lý được vòng tham chiếu và tốn chi phí cập nhật bộ đếm atomic. Điểm cộng: liên hệ sang định nghĩa memory leak trong Java là object vẫn reachable nhưng không còn dùng.

</details>

**Q4. Mô tả vòng đời một object trong generational GC.**
<details><summary>Đáp án</summary>

Cấp phát ở Eden, sống sót qua minor GC thì đi qua lại giữa hai Survivor và tăng tuổi, đủ tuổi thì promote sang Old.

Tenuring threshold tối đa 15 vì tuổi lưu trong 4 bit của mark word, và JVM điều chỉnh ngưỡng động. Survivor không đủ chỗ thì object bị promote sớm. Object rất lớn có thể đi thẳng vào Old hoặc humongous region của G1. Điểm cộng: giải thích vì sao minor GC rẻ (copying chỉ tốn công cho object sống).

</details>

**Q5. G1 hoạt động thế nào?**
<details><summary>Đáp án</summary>

G1 chia heap thành nhiều region có vai trò động, tự điều chỉnh young gen để đạt mục tiêu pause, và ưu tiên dọn region nhiều rác nhất.

Young GC là stop-the-world. Khi old gen vượt IHOP (mặc định 45%), G1 chạy concurrent marking rồi các mixed GC dọn young cộng một số region old. Không theo kịp thì vẫn full GC. Object từ nửa region trở lên là humongous. Điểm cộng: biết không đặt `-Xmn` với G1, và cách xử lý humongous allocation (tăng region size hoặc tránh dựng object lớn).

</details>

**Q6. ZGC khác G1 thế nào? Khi nào dùng ZGC?**
<details><summary>Đáp án</summary>

ZGC di chuyển object đồng thời với ứng dụng nhờ colored pointers và load barrier, nên pause dưới 1ms không phụ thuộc kích thước heap; G1 copy trong pause nên pause tăng theo lượng object sống.

Đổi lại ZGC tốn CPU hơn, throughput thấp hơn một chút, không dùng compressed oops, và có thể allocation stall. Dùng Generational ZGC (Java 21+) cho ứng dụng nhạy latency hoặc heap rất lớn; G1 vẫn đủ cho đa số web service. Điểm cộng: nhấn mạnh phải load test để quyết định.

</details>

**Q7. Chọn GC cho: batch xử lý dữ liệu ban đêm, API thanh toán SLA p99 dưới 50ms, microservice nhỏ trong container 1 CPU?**
<details><summary>Đáp án</summary>

Lần lượt là Parallel, Generational ZGC (hoặc G1 nếu đo thấy đạt), và Serial.

Batch chỉ quan tâm tổng thời gian nên chọn throughput cao nhất. SLA p99 chặt cần pause rất ngắn. Container 1 CPU heap nhỏ thì Serial vẫn ngắn và overhead thấp nhất, JVM cũng tự chọn nó; hoặc cấp từ 2 CPU rồi dùng G1. Điểm cộng: nêu mục tiêu tối ưu của từng trường hợp trước khi chọn.

</details>

**Q8. Nêu các nguyên nhân memory leak phổ biến và cách chẩn đoán.**
<details><summary>Đáp án</summary>

Static collection hoặc cache không giới hạn, ThreadLocal không `remove()`, listener không hủy đăng ký, resource không đóng, classloader leak.

Chẩn đoán: xác nhận heap sau GC tăng dần, lấy heap dump, dùng MAT xem Dominator Tree và Path to GC Roots để tìm ai đang giữ object, so sánh hai dump. Điểm cộng: phân biệt leak với cache đang warm-up rồi sẽ bão hòa.

</details>

**Q9. ThreadLocal gây memory leak như thế nào?**
<details><summary>Đáp án</summary>

Giá trị ThreadLocal nằm trong `ThreadLocalMap` của chính `Thread`; thread trong pool sống mãi nên không `remove()` thì giá trị không bao giờ được thu hồi.

Key của entry là weak reference nhưng value là strong reference. Ngoài leak còn lộ dữ liệu giữa request: request sau thấy user của request trước. Nếu value thuộc class của webapp thì giữ cả classloader. Điểm cộng: nhấn mạnh khía cạnh bảo mật và luôn `remove()` trong `finally`.

</details>

**Q10. Pod Spring Boot thỉnh thoảng restart với exit code 137, log không có OutOfMemoryError. Điều tra thế nào?**
<details><summary>Đáp án</summary>

Exit 137 là SIGKILL, thường do kernel OOMKill vì tổng bộ nhớ process vượt memory limit dù heap chưa đầy.

Xác nhận bằng `kubectl describe pod` (Reason: OOMKilled). Kiểm tra heap có chừa đủ chỗ cho non-heap không (không quá khoảng 75%), bật NMT so sánh theo thời gian (thread, Metaspace, code cache, direct buffer), kiểm tra thread leak và direct memory. Điểm cộng: biết `HeapDumpOnOutOfMemoryError` không giúp được vì JVM bị giết ngay.

</details>

**Q11. Parent delegation model là gì? Khi nào nó bị phá vỡ?**
<details><summary>Đáp án</summary>

Classloader luôn hỏi cha nạp trước, chỉ tự nạp khi cha không tìm thấy.

Lợi ích là bảo mật (không thay được `java.lang.String`), tránh nạp trùng, nhất quán kiểu. Bị phá có chủ đích ở Tomcat (tìm trong webapp trước để cô lập version thư viện), SPI qua thread context classloader (JDBC driver), OSGi và hot reload. Điểm cộng: giải thích lỗi "User cannot be cast to User" do danh tính class là tên cộng classloader.

</details>

**Q12. `NoSuchMethodError` lúc runtime dù compile thành công. Nguyên nhân?**
<details><summary>Đáp án</summary>

Gần như luôn là xung đột phiên bản dependency: compile với version A có method đó, lúc chạy classpath lại có version B không có.

Lỗi lộ ra ở bước Resolution khi dòng code đó chạy lần đầu. Điều tra bằng `mvn dependency:tree` tìm ai kéo version khác vào, và `-Xlog:class+load` để xem class được nạp từ jar nào. Điểm cộng: nhắc tới BOM để chốt version thống nhất.

</details>

**Q13. Vì sao ứng dụng Java chậm vài phút đầu sau khởi động? Giảm thiểu trên Kubernetes thế nào?**
<details><summary>Đáp án</summary>

Vì class nạp lười, code còn chạy bằng interpreter chờ JIT, cache và pool còn lạnh.

Giảm thiểu: readiness chỉ báo sẵn sàng sau warm-up, slow start ở load balancer, không đặt CPU limit quá thấp (JIT cần CPU lúc khởi động), AppCDS, CRaC hoặc GraalVM Native Image. Điểm cộng: nhắc nguy cơ timeout dây chuyền khi pod nhận traffic quá sớm.

</details>

**Q14. Pod bị throttle CPU, latency tăng dù CPU trung bình chỉ 40%. Giải thích.**
<details><summary>Đáp án</summary>

CFS quota tính theo chu kỳ 100ms và cộng dồn trên mọi thread; một đợt bùng nổ ngắn tiêu hết quota làm cả process bị dừng phần còn lại của chu kỳ.

Ví dụ 8 thread GC song song với limit 1 CPU tiêu hết quota sau khoảng 12ms, process đứng 88ms. Xử lý: bỏ hoặc tăng CPU limit, đặt `ActiveProcessorCount` khớp limit, theo dõi metric throttled. Điểm cộng: giải thích vì sao metric trung bình che giấu vấn đề.

</details>

**Q15. Service production CPU 100%. Bạn làm từng bước thế nào?**
<details><summary>Đáp án</summary>

Khoanh phạm vi, thu thập bằng chứng tìm thread nóng, phân loại thread, giảm thiểu, rồi sửa gốc.

`top -H -p <pid>` lấy thread id, đổi sang hex khớp `nid` trong 3–5 thread dump, hoặc async-profiler. Thread GC nóng thì là vấn đề bộ nhớ; thread ứng dụng thì stack trace chỉ ra code; thread compiler thì là JIT. Giảm thiểu bằng rollback, scale out, rate limit. Điểm cộng: nhấn mạnh thu thập bằng chứng trước khi restart và kiểm tra CPU throttling.

</details>

**Q16. Thread dump cho thấy 200 thread Tomcat đều WAITING tại `HikariPool.getConnection`. Xử lý thế nào?**
<details><summary>Đáp án</summary>

Connection pool đã cạn (Hikari mặc định 10 connection); câu hỏi then chốt là ai đang giữ connection.

Tìm thread **không** chờ pool: đang `socketRead` chờ query chậm, gọi HTTP bên trong `@Transactional`, connection leak, hay `open-in-view` giữ connection suốt request. Xử lý: `leakDetectionThreshold`, rút ngắn transaction, tắt open-in-view, tối ưu query, `connectionTimeout` hợp lý. Điểm cộng: biết tăng pool size thường không phải giải pháp đúng vì DB có giới hạn connection.

</details>

**Q17. Bạn thiết lập gì sẵn từ đầu để dễ troubleshoot JVM trên production?**
<details><summary>Đáp án</summary>

Flag chẩn đoán, observability đầy đủ và công cụ sẵn sàng, vì bằng chứng chỉ có nếu đã chuẩn bị trước sự cố.

Flag: GC log xoay vòng, `HeapDumpOnOutOfMemoryError` vào volume, `ExitOnOutOfMemoryError`, JFR chạy liên tục. Observability: Micrometer + Prometheus (heap, GC pause, thread, Hikari, CPU throttling), tracing, log có trace id. Actuator được bảo vệ, đặt tên thread pool có ý nghĩa, timeout ở mọi lời gọi ra ngoài. Điểm cộng: nhấn mạnh "observability phải có trước sự cố".

</details>

---

## Bẫy kinh điển (tóm tắt)

1. **"Java có GC nên không có memory leak."** Sai vì GC chỉ thu hồi object không reachable; object nằm trong static map hay ThreadLocal vẫn reachable dù không còn dùng. Nói đúng: "Leak trong Java là object không dùng nữa nhưng vẫn reachable từ GC root."

2. **"Đặt `-Xmx` bằng memory limit của container."** Sai vì process còn dùng Metaspace, thread stack, code cache, direct buffer; tổng vượt limit thì bị kernel OOMKill. Nói đúng: "Để heap khoảng 70–75% limit bằng MaxRAMPercentage và kiểm tra phần còn lại bằng NMT."

3. **"Metaspace không giới hạn nên không bao giờ OOM."** Sai vì nó vẫn bị chặn bởi native memory của container, bởi `MaxMetaspaceSize` và compressed class space. Nói đúng: "Vẫn có thể OOM: Metaspace, tôi đặt MaxMetaspaceSize để phát hiện classloader leak sớm."

4. **"`System.gc()` giải phóng bộ nhớ ngay."** Sai vì nó chỉ là gợi ý, và trên HotSpot thường gây một full GC stop-the-world không cần thiết. Nói đúng: "Không gọi trong production; với G1 có thể dùng ExplicitGCInvokesConcurrent."

5. **"G1 không bao giờ full GC" / "ZGC luôn tốt hơn G1".** G1 vẫn full GC khi evacuation failure hay humongous allocation; ZGC đổi throughput và CPU lấy latency. Nói đúng: "Tùy mục tiêu, đa số web service G1 là đủ, latency cực thấp thì ZGC, và luôn load test."

6. **"Thread `RUNNABLE` nghĩa là đang dùng CPU."** Sai vì RUNNABLE bao gồm cả lúc chờ I/O ở tầng native như `socketRead0`. Nói đúng: "Phải xem stack trace; RUNNABLE trong socketRead là đang chờ mạng."

7. **"Static block chạy khi class được load."** Sai vì load và initialize là hai bước khác nhau; `Class.forName(name, false, loader)` nạp mà không chạy static block, đọc hằng compile-time cũng không kích hoạt. Nói đúng: "Static block chạy ở bước initialization, tức lần active use đầu tiên."

8. **"Cứ lấy heap dump trên production là xong."** Sai vì dump gây stop-the-world, chiếm disk bằng heap, và chứa dữ liệu nhạy cảm. Nói đúng: "Rút instance khỏi load balancer trước, đảm bảo đủ disk, và lưu file dump như dữ liệu nhạy cảm."

---

## Checklist trước buổi phỏng vấn

- [ ] Giải thích được heap, stack, Metaspace: vùng nào chung, vùng nào riêng, và lỗi tương ứng khi mỗi vùng cạn.
- [ ] Giải thích được vì sao RSS lớn hơn `-Xmx` và vì sao pod bị OOMKilled với exit 137 mà không có OOM trong log.
- [ ] Giải thích được GC roots, reachability, vì sao Java không dùng reference counting, và stop-the-world/safepoint.
- [ ] Vẽ được vòng đời object qua Eden, Survivor, Old; phân biệt minor, mixed, full GC và nguyên nhân full GC.
- [ ] So sánh được Serial, Parallel, G1, ZGC và chọn được GC cho ba tình huống điển hình.
- [ ] Kể được 5 nguồn memory leak và quy trình chẩn đoán bằng heap dump + MAT.
- [ ] Phân biệt được các loại `OutOfMemoryError` theo message và hướng xử lý từng loại.
- [ ] Giải thích được ba pha class loading, parent delegation, và lỗi "X cannot be cast to X".
- [ ] Giải thích được interpreter, C1, C2, deoptimization, warm-up và vì sao benchmark phải dùng JMH.
- [ ] Trình bày được quy trình xử lý CPU 100%, memory leak, latency spike và ứng dụng treo, kèm lệnh `jcmd`, thread dump cụ thể.
