# 01-java-core — code mẫu chạy được

Module này gồm các ví dụ **plain Java 21** (không Spring) minh họa những điểm hay bị hỏi trong 4 file lý thuyết của thư mục `01-java-core`: OOP & ngôn ngữ cơ bản, Collections, Generics & Exceptions, các tính năng Java 8–21. Mỗi ví dụ là **một class có `main`**, in kết quả có nhãn `[KẾT QUẢ]`, và đầu file có khối comment giải thích: minh họa gì, liên kết tới Phần nào trong file `.md`, kết quả mong đợi, và mục **"Thử chọc ngoáy"** (sửa gì thì thấy gì).

## Cách chạy

```bash
# Chạy toàn bộ test của module (21 test)
mvn -q -f 01-java-core/examples/pom.xml test

# Chạy một ví dụ
mvn -q -f 01-java-core/examples/pom.xml compile exec:java -Dexec.mainClass=com.tutorial.javacore.oop.PassByValueDemo

# Hoặc chạy trực tiếp class đã compile (nhanh hơn, có thể thêm flag JVM)
java -cp 01-java-core/examples/target/classes com.tutorial.javacore.oop.PassByValueDemo
```

- **IntelliJ**: mở `pom.xml` ở thư mục gốc repo (File > Open > Open as Project), rồi bấm nút ▶ cạnh `main` hoặc cạnh class test.
- **Source-file mode**: mọi ví dụ trong module đều tự chứa trong một file (không phụ thuộc class khác), nên chạy thẳng được bằng `java <đường-dẫn>/X.java`, ví dụ `java 01-java-core/examples/src/main/java/com/tutorial/javacore/oop/StringPoolDemo.java`. Tiện khi muốn sửa một dòng rồi chạy lại ngay.
- **Tiếng Việt bị lỗi font trên console Windows?** Chạy `chcp 65001` trước, hoặc thêm `-Dstdout.encoding=UTF-8` vào lệnh `java`; với `exec:java` thì đặt `MAVEN_OPTS=-Dstdout.encoding=UTF-8`. Trong IntelliJ thường không bị.

## Danh sách ví dụ

Package gốc: `com.tutorial.javacore`. Lệnh chạy dạng `exec:java -Dexec.mainClass=com.tutorial.javacore.<package>.<Class>`.

| File/Class | Minh họa gì | Phần trong file .md | Test |
|---|---|---|---|
| `oop.PassByValueDemo` | Java luôn pass-by-value: swap không chạy, đổi state thì caller thấy, gán lại tham số thì không | `01-oop-va-ngon-ngu-co-ban.md` Phần 2 | |
| `oop.EqualsHashCodeDemo` | Thiếu `hashCode` → HashSet "không tìm thấy"; key mutable bị đổi → `map.get` trả null, entry mồ côi | `01-oop...md` Phần 3; `02-collections-framework.md` Phần 3.9 | `EqualsHashCodeDemoTest` |
| `oop.StringPoolDemo` | String pool, `==` vs `equals`, hằng compile-time, `intern()`, immutability, `+` trong vòng lặp vs StringBuilder | `01-oop...md` Phần 4 | |
| `oop.AutoboxingTrapsDemo` | Integer cache -128..127, NPE khi unboxing null, bẫy toán tử ba ngôi | `01-oop...md` Phần 12 | |
| `collections.HashMapInternalsDemo` | Tính bucket `(h ^ h>>>16) & (n-1)`, collision "Aa"/"BB", treeify cần key Comparable, thứ tự duyệt HashMap/LinkedHashMap/TreeMap | `02-collections...md` Phần 3, 4.1 | `CollectionsDemoTest` |
| `collections.FailFastIteratorDemo` | CME khi remove trong for-each, trường hợp **không** CME mà vẫn sai, `Iterator.remove`/`removeIf`, CopyOnWriteArrayList snapshot | `02-collections...md` Phần 9 | `CollectionsDemoTest` |
| `collections.ArrayListVsLinkedListDemo` | Benchmark đơn giản: get ngẫu nhiên, chèn giữa, chèn đầu, ListIterator; bẫy `remove(int)` vs `remove(Object)` | `02-collections...md` Phần 2 | |
| `collections.LruCacheDemo` | LRU cache bằng `LinkedHashMap(accessOrder=true)` + `removeEldestEntry` | `02-collections...md` Phần 4.3 | `CollectionsDemoTest` |
| `generics.TypeErasureDemo` | Erasure: cùng class lúc runtime, ClassCastException ở chỗ đọc, bridge method, super type token | `03-generics-exceptions.md` Phần 2 | |
| `generics.PecsDemo` | Invariance, `? extends` (producer) / `? super` (consumer), mảng covariant | `03-generics...md` Phần 1.5, 4 | `PecsDemoTest` |
| `generics.HeapPollutionDemo` | Varargs generic: lộ mảng `T...` và ghi vào mảng varargs → ClassCastException; `@SafeVarargs` | `03-generics...md` Phần 5 | |
| `exceptions.FinallyTrapsDemo` | `return` trong finally nuốt exception, giá trị trả về "chốt" trước finally, exception trong finally che lỗi gốc | `03-generics...md` Phần 8 | `ExceptionsDemoTest` |
| `exceptions.TryWithResourcesDemo` | Thứ tự đóng ngược, suppressed exception, exception chaining | `03-generics...md` Phần 9, 10.2 | `ExceptionsDemoTest` |
| `exceptions.CheckedInLambdaDemo` | Checked exception không đi được qua `Function`, bọc thành `UncheckedIOException` | `03-generics...md` Phần 7 | |
| `modern.StreamLazinessDemo` | Stream lazy, xử lý từng phần tử, short-circuit, stream vô hạn, chỉ dùng một lần | `04-java8-den-21-features.md` Phần 4 | |
| `modern.CollectorsDemo` | `groupingBy` + downstream, `partitioningBy`, `toMap` ném khi trùng key / merge function | `04-java8...md` Phần 5 | `ModernJavaDemoTest` |
| `modern.OptionalDemo` | `orElse` luôn tính đối số vs `orElseGet`, chuỗi `map/filter/orElseThrow`, dùng sai | `04-java8...md` Phần 7 | `ModernJavaDemoTest` |
| `modern.SealedPatternMatchingDemo` | sealed interface + record + switch pattern (record pattern, guard `when`, exhaustive), compact constructor, text block | `04-java8...md` Phần 9.2, 10; `01-oop...md` Phần 9, 10 | `ModernJavaDemoTest` |
| `modern.VirtualThreadIntroDemo` | 10.000 tác vụ chờ I/O: pool 200 platform thread (~5 s) vs virtual thread (~0,2 s) | `04-java8...md` Phần 12 (chi tiết ở `03-concurrency`) | |

## Thứ tự gợi ý và "thử chọc ngoáy" nổi bật nhất

1. **PassByValueDemo** — thêm `order.price = ...` *trước* dòng `order = new Order(...)` trong `reassign`: caller thấy giá mới.
2. **EqualsHashCodeDemo** — thêm `hashCode()` vào `BrokenTicker` rồi chạy lại cả main lẫn test (test đầu sẽ fail = bug đã hết).
3. **StringPoolDemo** — bỏ `final` ở biến `prefix`: `a == d` từ true thành false.
4. **AutoboxingTrapsDemo** — chạy với `-XX:AutoBoxCacheMax=2000`: `1000 == 1000` thành true.
5. **HashMapInternalsDemo** — sửa `hashCode()` của hai key về `Integer.hashCode(id)`: khoảng cách tốc độ biến mất.
6. **FailFastIteratorDemo** — đổi `ArrayList` thành `CopyOnWriteArrayList` trong `removeInForEach`: hết CME.
7. **ArrayListVsLinkedListDemo** — tăng `SIZE` lên 200_000 và xem `get(i)` của LinkedList.
8. **LruCacheDemo** — đổi `accessOrder` thành `false`: thành FIFO, VNM bị loại dù vừa đọc.
9. **TypeErasureDemo** — chạy `javap -p -c` lên `TypeErasureDemo$PriceComparator` để xem bridge method.
10. **PecsDemo** — đổi tham số `totalNotional` thành `Collection<Order>`: lời gọi với `List<LimitOrder>` lỗi compile.
11. **HeapPollutionDemo** — gọi `toArray("A", "B")` trực tiếp trong main: không lỗi; lỗi chỉ khi qua thêm một tầng generic.
12. **FinallyTrapsDemo** — xóa `return 0;` trong finally: exception hiện ra.
13. **TryWithResourcesDemo** — cho `send` không ném lỗi: lỗi đóng session thành exception chính.
14. **CheckedInLambdaDemo** — bỏ comment dòng `.map(CheckedInLambdaDemo::loadPrice)`: lỗi compile "unreported exception".
15. **StreamLazinessDemo** — thêm `.sorted(...)` trước `findFirst`: short-circuit mất tác dụng.
16. **CollectorsDemo** — thêm một fill có `price = null`: `toMap` ném NPE.
17. **OptionalDemo** — đổi id tìm thành "ACC999": cả hai cách đều gọi core.
18. **SealedPatternMatchingDemo** — thêm một loại lệnh mới vào `permits`: hai switch lỗi compile vì thiếu nhánh.
19. **VirtualThreadIntroDemo** — thay `sleep` bằng vòng lặp tính toán nặng: virtual thread hết lợi thế.

> Các số đo thời gian (StringPool, HashMapInternals, ArrayList vs LinkedList, VirtualThread) chỉ mang tính minh họa, khác nhau tùy máy và mỗi lần chạy. Muốn đo nghiêm túc phải dùng JMH (xem `02-jvm`, phần JIT warm-up).
