# 02-jvm — code mẫu chạy được

Module này gồm các ví dụ **plain Java 21** cho hai file lý thuyết `01-jvm-memory-gc.md` và `02-classloading-jit-tuning.md`: tái hiện OutOfMemoryError, StackOverflowError, memory leak, xem GC log và so sánh các bộ GC, reference types, đo kích thước object, escape analysis, JIT warm-up, classloader và thứ tự khởi tạo class, chẩn đoán deadlock bằng thread dump. Mỗi ví dụ là **một class có `main`**, đầu file có khối comment: minh họa gì, liên kết Phần trong `.md`, **lệnh chạy kèm flag JVM**, kết quả mong đợi, và mục **"Thử chọc ngoáy"**.

## Cách chạy

Phần lớn ví dụ ở đây cần **flag JVM** (`-Xmx32m`, `-Xlog:gc`, `-XX:+UseZGC`, `-Xint`...). `exec:java` chạy code *bên trong JVM của Maven* nên không nhận flag được; vì vậy hãy compile rồi chạy bằng `java` trực tiếp (lệnh dưới đây chạy từ thư mục gốc repo):

```bash
mvn -q -f 02-jvm/examples/pom.xml compile                 # hoặc: ... test (9 test)
java -Xmx32m -cp 02-jvm/examples/target/classes com.tutorial.jvm.memory.HeapOomDemo heap
```

- **Source-file mode**: mọi ví dụ đều tự chứa trong một file, nên chạy thẳng được, kể cả kèm flag: `java -Xmx32m 02-jvm/examples/src/main/java/com/tutorial/jvm/memory/HeapOomDemo.java heap`.
- **IntelliJ**: mở `pom.xml` gốc, bấm ▶ cạnh `main`; muốn thêm flag thì Edit Configurations > *VM options*; muốn truyền tham số (`heap`, `leak`...) thì *Program arguments*.
- Những ví dụ không cần flag cũng chạy được bằng `mvn -q -f 02-jvm/examples/pom.xml compile exec:java -Dexec.mainClass=...`.
- **Tiếng Việt lỗi font trên console Windows?** Thêm `-Dstdout.encoding=UTF-8` vào lệnh `java` (hoặc `chcp 65001`).
- **Ví dụ OOM / leak không có trong test tự động.** `HeapOomDemo` tự từ chối chạy nếu thấy heap/direct memory không bị giới hạn (> 256MB), để không ngốn RAM máy bạn.

## Danh sách ví dụ

Package gốc: `com.tutorial.jvm`. `CP` dưới đây = `-cp 02-jvm/examples/target/classes`.

| File/Class | Minh họa gì | Phần trong file .md | Lệnh chạy |
|---|---|---|---|
| `memory.HeapOomDemo` | 3 loại OOM: `Java heap space`, `Requested array size exceeds VM limit`, `Cannot reserve ... direct buffer memory`; heap dump khi OOM | `01-jvm-memory-gc.md` Phần 10; `02-...md` Phần 11.1 | `java -Xmx32m -XX:+HeapDumpOnOutOfMemoryError -XX:HeapDumpPath=oom.hprof CP com.tutorial.jvm.memory.HeapOomDemo heap` · `java -Xmx32m CP ...HeapOomDemo array` · `java -XX:MaxDirectMemorySize=16m CP ...HeapOomDemo direct` |
| `memory.StackOverflowDemo` | Độ sâu đệ quy theo `-Xss` và kích thước frame; toString vòng tròn của hai entity | `01-...md` Phần 2.3; `02-...md` Phần 6.1 | `java -Xss256k CP com.tutorial.jvm.memory.StackOverflowDemo` (so với `-Xss4m`) |
| `memory.MemoryLeakDemo` | Leak qua static cache + listener không hủy đăng ký: heap sau GC tăng 10MB/đợt; bản sửa đi ngang | `01-...md` Phần 9.1, 9.3, 9.7 | `java -Xmx128m CP com.tutorial.jvm.memory.MemoryLeakDemo leak` (rồi `fix`) |
| `memory.ObjectSizeDemo` | `int[]` 4 byte/phần tử vs `ArrayList<Integer>` 20–30 byte/phần tử, đo bằng `getCurrentThreadAllocatedBytes` | `01-...md` Phần 3 | `java CP com.tutorial.jvm.memory.ObjectSizeDemo` (thử thêm `-XX:-UseCompressedOops`) |
| `gc.GcLogDemo` | Đọc GC log, so sánh G1 / Serial / Parallel / ZGC qua số lần GC và thời gian | `01-...md` Phần 6, 7; `02-...md` Phần 6.2, 8 | `java -Xmx256m -Xlog:gc [-XX:+UseSerialGC \| -XX:+UseParallelGC \| -XX:+UseZGC] CP com.tutorial.jvm.gc.GcLogDemo` |
| `gc.ReferenceTypesDemo` | Strong / soft / weak / phantom, ReferenceQueue, WeakHashMap, Cleaner | `01-...md` Phần 8 | `exec:java` hoặc `java CP com.tutorial.jvm.gc.ReferenceTypesDemo` · test `ReferenceTypesDemoTest` |
| `classloading.ClassLoaderHierarchyDemo` | Bootstrap/Platform/App loader, chuỗi parent, parent delegation, child-first → "X cannot be cast to X" | `02-...md` Phần 2 | `exec:java` hoặc `java -Xlog:class+load CP ...ClassLoaderHierarchyDemo` · test `ClassLoadingDemoTest` |
| `classloading.ClassInitOrderDemo` | Active vs passive use, thứ tự static/instance init, holder idiom, ExceptionInInitializerError → NoClassDefFoundError | `02-...md` Phần 1.4 | `exec:java` hoặc `java CP ...ClassInitOrderDemo` · test `ClassLoadingDemoTest` |
| `jit.JitWarmupDemo` | Vòng đầu chậm, sau nhanh hàng chục lần; so với `-Xint` và chỉ C1 | `02-...md` Phần 3, 4.1 | `java CP com.tutorial.jvm.jit.JitWarmupDemo` · thêm `-Xint` / `-XX:TieredStopAtLevel=1` / `-XX:+PrintCompilation` |
| `jit.EscapeAnalysisDemo` | Object không thoát khỏi method → 0 byte cấp phát (scalar replacement); tắt EA → 64 byte/lần | `01-...md` Phần 4.3; `02-...md` Phần 4.3 | `java CP com.tutorial.jvm.jit.EscapeAnalysisDemo` rồi thêm `-XX:-DoEscapeAnalysis` |
| `troubleshoot.DeadlockThreadDumpDemo` | Deadlock chuyển tiền A↔B, phát hiện bằng `ThreadMXBean.findDeadlockedThreads`, lấy thread dump bằng `jcmd` | `02-...md` Phần 9.1, 10, 12.4 | `java CP com.tutorial.jvm.troubleshoot.DeadlockThreadDumpDemo 60` rồi `jcmd <pid> Thread.print` |

## Thứ tự gợi ý và "thử chọc ngoáy" nổi bật nhất

1. **ClassInitOrderDemo** — bỏ `final` ở `Parent.CONST`: đọc hằng giờ sẽ init `Parent`.
2. **ClassLoaderHierarchyDemo** — chạy kèm `-Xlog:class+load` để xem từng class được nạp từ đâu.
3. **StackOverflowDemo** — chạy cùng lệnh với `-Xint`: độ sâu ổn định hơn (JIT làm thay đổi kích thước frame).
4. **HeapOomDemo** — thêm `-XX:+ExitOnOutOfMemoryError`: JVM thoát ngay, khối catch không chạy (cấu hình nên dùng trong container).
5. **MemoryLeakDemo** — chạy `leak` với `-Xmx48m`: tới đợt 5 gặp OOM; trong lúc chạy dùng `jcmd <pid> GC.class_histogram`.
6. **ObjectSizeDemo** — thêm giá trị `i % 100` thay cho `1000 + i`: Integer lấy từ cache, gần như không cấp phát object.
7. **ReferenceTypesDemo** — chạy với `-XX:+DisableExplicitGC`: `System.gc()` bị bỏ qua, weak reference không bị dọn.
8. **GcLogDemo** — giảm `-Xmx64m` để thấy GC dày đặc; thêm `-XX:MaxGCPauseMillis=10` với G1.
9. **JitWarmupDemo** — chạy với `-XX:+PrintCompilation | findstr vwap` (bash: `grep vwap`) để thấy tier 3 → 4 và OSR (`%`).
10. **EscapeAnalysisDemo** — bỏ bước warm-up: `distance` không còn ≈ 0 byte vì code chưa được C2 biên dịch.
11. **DeadlockThreadDumpDemo** — sửa `transfer` để luôn khóa tài khoản có id nhỏ trước: deadlock biến mất.

## Kết quả tham khảo (JDK 26, Windows, máy tác giả)

- `HeapOomDemo heap` với `-Xmx32m`: `OutOfMemoryError: Java heap space sau khi giữ 29317 lệnh`, heap dump ~36MB.
- `MemoryLeakDemo leak`: heap sau GC 11 → 21 → 31 → 41 → 51 MB; `fix`: 1 MB suốt.
- `GcLogDemo` 3 giây, `-Xmx256m`: G1 173 lần / 279 ms; Serial 373 lần / 801 ms; Parallel 297 lần / 597 ms; ZGC pause tổng ~5 ms (nhưng "Cycles" ~2 s chạy song song).
- `EscapeAnalysisDemo`: 0 byte/lần (mặc định), 64 byte/lần (`-XX:-DoEscapeAnalysis` hoặc `-Xint`).
- `JitWarmupDemo`: vòng 1 ≈ 5.000 µs, vòng 200 ≈ 76 µs; với `-Xint` mọi vòng ≈ 3.400 µs.

Số liệu của bạn sẽ khác — quan trọng là xu hướng.
