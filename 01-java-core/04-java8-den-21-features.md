# 04. Các tính năng Java 8 đến Java 21

> Mức độ ưu tiên: ⭐⭐⭐ (rất hay hỏi) — Thời gian ôn đề xuất: 7–9 giờ

## Mục lục

- [Checklist kiến thức cần nắm](#checklist-kiến-thức-cần-nắm)
- [Phần 1: Lambda expression](#phần-1-lambda-expression)
- [Phần 2: Functional interfaces](#phần-2-functional-interfaces)
- [Phần 3: Method reference](#phần-3-method-reference)
- [Phần 4: Stream API chuyên sâu](#phần-4-stream-api-chuyên-sâu)
- [Phần 5: Collectors](#phần-5-collectors)
- [Phần 6: Parallel stream và các bẫy](#phần-6-parallel-stream-và-các-bẫy)
- [Phần 7: Optional dùng đúng cách](#phần-7-optional-dùng-đúng-cách)
- [Phần 8: Date/Time API (java.time)](#phần-8-datetime-api-javatime)
- [Phần 9: var, text blocks, switch expressions](#phần-9-var-text-blocks-switch-expressions)
- [Phần 10: Pattern matching (instanceof, switch, record pattern)](#phần-10-pattern-matching-instanceof-switch-record-pattern)
- [Phần 11: Records, sealed (nhắc lại ngắn)](#phần-11-records-sealed-nhắc-lại-ngắn)
- [Phần 12: Virtual threads (giới thiệu)](#phần-12-virtual-threads-giới-thiệu)
- [Phần 13: Sequenced collections và các API nhỏ đáng nhớ](#phần-13-sequenced-collections-và-các-api-nhỏ-đáng-nhớ)
- [Phần 14: Tổng hợp thay đổi theo từng LTS](#phần-14-tổng-hợp-thay-đổi-theo-từng-lts)
- [Góc nhìn từ .NET](#góc-nhìn-từ-net)
- [Câu hỏi phỏng vấn thường gặp](#câu-hỏi-phỏng-vấn-thường-gặp)
- [Bẫy thường gặp & câu hỏi follow-up](#bẫy-thường-gặp--câu-hỏi-follow-up)
- [Bài tập thực hành](#bài-tập-thực-hành)
- [Tài liệu tham khảo](#tài-liệu-tham-khảo)

## Checklist kiến thức cần nắm

- [ ] Viết được lambda ở mọi dạng cú pháp, và giải thích được target typing, vì sao chỉ capture biến effectively final, và `this` trong lambda trỏ tới đâu.
- [ ] Giải thích được functional interface và `@FunctionalInterface`; thuộc 4 nhóm chính `Supplier`/`Consumer`/`Function`/`Predicate`, các biến thể primitive, `BiFunction`, `UnaryOperator`.
- [ ] Phân biệt được 4 loại method reference, đặc biệt là bound và unbound.
- [ ] Mô tả được stream pipeline gồm nguồn, các thao tác trung gian (lazy) và thao tác kết thúc; phân biệt stateless/stateful và short-circuit.
- [ ] Biết stream chỉ dùng được một lần, không được sửa nguồn trong pipeline, và vì sao side effect nguy hiểm.
- [ ] Phân biệt được `map` và `flatMap`; dùng đúng `reduce`, `collect`, `mapMulti` (Java 16).
- [ ] Dùng thành thạo Collectors: `groupingBy` với downstream, `partitioningBy`, `toMap` (merge function, key trùng), `joining`, `teeing` (Java 12).
- [ ] Giải thích được parallel stream chạy trên `ForkJoinPool.commonPool`, khi nào có lợi, và các bẫy (blocking I/O, shared state, thứ tự, nguồn khó chia).
- [ ] Dùng Optional đúng cách: chủ yếu làm kiểu trả về; phân biệt `orElse` với `orElseGet`; không gọi `get()` mù quáng.
- [ ] Phân biệt được `LocalDate`/`LocalDateTime`/`ZonedDateTime`/`OffsetDateTime`/`Instant`, `Duration` với `Period`; biết `java.time` immutable và `DateTimeFormatter` thread-safe.
- [ ] Biết `var` (Java 10) làm gì và các giới hạn của nó.
- [ ] Dùng được text block (Java 15) và switch expression với `yield` (Java 14).
- [ ] Dùng được pattern matching cho `instanceof` (16), và switch pattern + record pattern + guard `when` (21).
- [ ] Nhắc lại được record (16) và sealed (17).
- [ ] Giải thích được virtual thread (21) là gì, khác platform thread thế nào, và pinning là gì.
- [ ] Biết Sequenced Collections (21).
- [ ] Kể được các thay đổi đáng chú ý ở Java 8, 11, 17, 21, kể cả những thứ bị gỡ bỏ.

---

## Phần 1: Lambda expression

### 1.1 Bài toán: truyền một hành vi phải viết cả một class

Trước Java 8, muốn truyền "một đoạn hành vi" (như cách so sánh hai chuỗi) vào một method, bạn phải tạo một object implement interface, thường bằng anonymous class:

```java
// Anonymous class (trước Java 8): 3 dòng thủ tục cho 1 dòng logic
Comparator<String> byLength1 = new Comparator<String>() {
    @Override public int compare(String a, String b) { return Integer.compare(a.length(), b.length()); }
};
```

### 1.2 Ý tưởng

**Lambda** là *cách viết gọn cho một instance của functional interface*. **Functional interface** là *interface có đúng một method trừu tượng* (Phần 2). Vì chỉ có một method, compiler biết chắc lambda chính là phần thân của method đó, nên không cần viết tên method, kiểu tham số hay `new`.

```java
// Lambda: chỉ còn lại phần logic
Comparator<String> byLength2 = (a, b) -> Integer.compare(a.length(), b.length());
```

Các dạng cú pháp:

```java
Runnable r = () -> System.out.println("hi");                       // không tham số
Function<String, Integer> len = s -> s.length();                   // 1 tham số: bỏ được ngoặc
BinaryOperator<Integer> add = (Integer x, Integer y) -> x + y;     // khai báo kiểu tường minh
BiFunction<Integer, Integer, Integer> mul = (var x, var y) -> x * y; // Java 11: var trong lambda (để gắn annotation như @NonNull var x)
Supplier<List<String>> s = () -> {                                 // thân nhiều lệnh: cần {} và return
    var list = new ArrayList<String>();
    list.add("a");
    return list;
};
```

### 1.3 Các đặc điểm quan trọng

1. **Target typing.** Một lambda **không có kiểu riêng**; kiểu của nó được suy ra từ **ngữ cảnh** nơi nó xuất hiện (biến được gán, tham số method, giá trị trả về). Cùng một lambda `() -> 42` có thể là `Supplier<Integer>` hoặc `Callable<Integer>` tùy chỗ đặt. Vì thế `var f = x -> x + 1;` là **lỗi compile**: không có ngữ cảnh để suy ra kiểu.
2. **Capture biến.** Lambda chỉ dùng được biến local **effectively final** (không bao giờ bị gán lại). Field instance hay static thì đọc và sửa thoải mái, vì lambda thực chất capture `this` (hoặc truy cập class), chứ không copy field. Lý do của giới hạn xem file 01, Phần 5.2.
3. **`this` trong lambda** là object bao bên ngoài, không phải bản thân lambda. Khác với anonymous class, nơi `this` là chính object anonymous.
4. **Exception.** Lambda chỉ ném được checked exception nếu method trừu tượng của interface khai báo `throws`. Ví dụ lambda gán cho `Callable` ném được `Exception`, còn gán cho `Supplier` thì không (xem file 03, Phần 7.3).
5. **Cách chạy lúc runtime.** javac **không** sinh file `.class` riêng cho lambda. Nó đưa thân lambda vào một method private (tên kiểu `lambda$main$0`) trong chính class đó, và tại chỗ tạo lambda đặt một lệnh `invokedynamic`. Lần đầu chạy tới, `LambdaMetafactory` sinh ra một class implement functional interface (từ Java 15 là **hidden class**). Chi tiết xem Q17.

> 💡 **Liên hệ .NET**: cú pháp gần như giống C# (`x -> x + 1` so với `x => x + 1`). Khác biệt lớn: C# có **delegate** là một kiểu hàm thật sự (`Func<int,int>`); Java không có kiểu hàm, lambda phải có một interface làm đích. Hệ quả: hai interface cùng chữ ký (ví dụ `Supplier<Integer>` và `Callable<Integer>`) **không gán qua lại được**, dù lambda bên trong giống hệt.

**Khi phỏng vấn, trả lời gọn như sau:** *"Lambda là cách viết gọn cho instance của functional interface, kiểu của nó được suy ra từ ngữ cảnh nên cùng một lambda có thể là Supplier hoặc Callable. Lambda chỉ capture biến local effectively final, `this` trong lambda là object bao ngoài. Lúc runtime javac đưa thân lambda vào một method private và dùng invokedynamic, LambdaMetafactory sinh class ở lần chạy đầu, không có file class riêng như anonymous class."*

---

## Phần 2: Functional interfaces

### 2.1 Bốn nhóm cốt lõi trong `java.util.function`

**Functional interface** là interface có **đúng một method trừu tượng**. Default method, static method và các method public của `Object` khai báo lại (như `equals`) **không** tính vào con số này. Package `java.util.function` cung cấp sẵn các interface cho những "hình dạng" hàm phổ biến, xoay quanh bốn nhóm:

1. **`Supplier<T>`** với `T get()`: *không nhận gì, trả về một giá trị*. Như một nhà máy: `() -> new ArrayList<>()`.
2. **`Consumer<T>`** với `void accept(T)`: *nhận một giá trị, không trả về gì*, thường để tạo side effect: `s -> System.out.println(s)`.
3. **`Function<T,R>`** với `R apply(T)`: *biến đổi T thành R*: `String::length`.
4. **`Predicate<T>`** với `boolean test(T)`: *kiểm tra một điều kiện*: `s -> s.isEmpty()`.

| Interface | Method | Ý nghĩa | Ví dụ |
|---|---|---|---|
| `Supplier<T>` | `T get()` | Không nhận gì, trả về T | `() -> new ArrayList<>()` |
| `Consumer<T>` | `void accept(T)` | Nhận T, không trả về | `s -> System.out.println(s)` |
| `Function<T,R>` | `R apply(T)` | Biến đổi T thành R | `String::length` |
| `Predicate<T>` | `boolean test(T)` | Kiểm tra điều kiện trên T | `s -> s.isEmpty()` |

Các biến thể:
- **Hai tham số**: `BiFunction<T,U,R>`, `BiConsumer<T,U>`, `BiPredicate<T,U>`.
- **Kiểu vào và ra giống nhau**: `UnaryOperator<T>` (kế thừa `Function<T,T>`), `BinaryOperator<T>` (kế thừa `BiFunction<T,T,T>`).
- **Biến thể primitive** để tránh boxing: `IntFunction<R>`, `ToIntFunction<T>`, `IntPredicate`, `IntUnaryOperator`, `IntBinaryOperator`, `IntSupplier`, `ObjIntConsumer<T>`, `IntToLongFunction`..., và tương tự cho `Long`, `Double`. (`BooleanSupplier` là biến thể boolean duy nhất.)

Các interface có từ trước Java 8 cũng là functional interface vì chỉ có một method trừu tượng: `Runnable`, `Callable<V>`, `Comparator<T>`, `ActionListener`...

> 💡 **Liên hệ .NET**: `Function<T,R>` tương ứng `Func<T,TResult>`, `Consumer<T>` tương ứng `Action<T>`, `Predicate<T>` giống `Predicate<T>`, `Supplier<T>` tương ứng `Func<T>`.

### 2.2 Default method để ghép hàm (compose)

Các functional interface chuẩn có sẵn default method để ghép nhiều hàm nhỏ thành hàm lớn:

```java
Predicate<String> notEmpty = s -> !s.isEmpty();
Predicate<String> shortStr = s -> s.length() < 10;
Predicate<String> valid = notEmpty.and(shortStr).or(s -> s.equals("ADMIN"));
Predicate<String> notBlank = Predicate.not(String::isBlank); // Java 11: tiện khi dùng với method reference

Function<Integer, Integer> plus1 = x -> x + 1;
Function<Integer, Integer> times2 = x -> x * 2;
plus1.andThen(times2).apply(3); // chạy plus1 TRƯỚC rồi times2: (3 + 1) * 2 = 8
plus1.compose(times2).apply(3); // chạy times2 TRƯỚC rồi plus1: 3 * 2 + 1 = 7

Consumer<String> log = System.out::println;
log.andThen(s -> audit(s)).accept("event"); // in ra rồi ghi audit
```

Cách nhớ `andThen` và `compose`: `f.andThen(g)` đọc theo thứ tự tự nhiên "f rồi g"; `f.compose(g)` theo nghĩa toán học f(g(x)), tức g chạy trước.

### 2.3 Tự định nghĩa functional interface

Khi các interface chuẩn không đủ (ví dụ cần ném checked exception), bạn tự định nghĩa:

```java
@FunctionalInterface // compiler báo lỗi nếu interface có nhiều hơn một method trừu tượng
public interface ThrowingFunction<T, R, E extends Exception> {
    R apply(T t) throws E;

    // Default/static method không tính vào "một method trừu tượng"
    static <T, R> java.util.function.Function<T, R> unchecked(ThrowingFunction<T, R, ?> f) {
        return t -> {
            try {
                return f.apply(t);
            } catch (RuntimeException e) {
                throw e;                        // giữ nguyên unchecked exception
            } catch (Exception e) {
                throw new RuntimeException(e);  // bọc checked exception, giữ cause
            }
        };
    }
}

// Dùng: paths.stream().map(ThrowingFunction.unchecked(Files::readString))
```

`@FunctionalInterface` là **tùy chọn**: interface có đúng một method trừu tượng thì đã là functional interface. Annotation chỉ nhờ compiler kiểm tra và báo lỗi nếu ai đó vô tình thêm method trừu tượng thứ hai.

Lưu ý: method public của `Object` khai báo lại trong interface không tính là method trừu tượng. Ví dụ `Comparator` có khai báo `boolean equals(Object)` nhưng vẫn là functional interface.

**Khi phỏng vấn, trả lời gọn như sau:** *"Functional interface có đúng một method trừu tượng, không tính default, static và method của Object; `@FunctionalInterface` là tùy chọn để compiler kiểm tra. Bốn nhóm chính: Supplier không nhận trả về, Consumer nhận không trả, Function biến đổi, Predicate kiểm tra; có biến thể Bi, Unary/BinaryOperator và biến thể primitive như IntPredicate để tránh boxing. Chúng có default method như `and`, `andThen`, `compose` để ghép hàm."*

---

## Phần 3: Method reference

### 3.1 Bốn loại method reference

**Method reference** là *cách viết còn gọn hơn lambda khi lambda chỉ làm mỗi việc gọi một method có sẵn*. Thay vì `s -> s.toUpperCase()`, bạn viết `String::toUpperCase`. Có bốn loại, và điểm dễ nhầm nhất là loại 2 và 3:

1. **Static method**: `Integer::parseInt` tương đương `s -> Integer.parseInt(s)`.
2. **Instance method của một object cụ thể** (gọi là **bound**, vì object đã được "gắn" sẵn): `System.out::println` tương đương `x -> System.out.println(x)`. Object `System.out` được xác định ngay từ đầu.
3. **Instance method của một object bất kỳ thuộc kiểu đó** (gọi là **unbound**, chưa gắn object): `String::toUpperCase` tương đương `s -> s.toUpperCase()`. Ở đây **tham số đầu tiên của lambda chính là object nhận lời gọi**.
4. **Constructor**: `ArrayList::new` tương đương `() -> new ArrayList<>()`; `int[]::new` tương đương `n -> new int[n]`.

| Loại | Cú pháp | Lambda tương đương |
|---|---|---|
| Static method | `Integer::parseInt` | `s -> Integer.parseInt(s)` |
| Instance method của object cụ thể (bound) | `System.out::println`, `user::getName` | `x -> System.out.println(x)` |
| Instance method của object bất kỳ thuộc kiểu (unbound) | `String::toUpperCase` | `s -> s.toUpperCase()` |
| Constructor | `ArrayList::new`, `int[]::new` | `() -> new ArrayList<>()`, `n -> new int[n]` |

```java
List<String> names = List.of("an", "binh");
names.stream().map(String::toUpperCase).forEach(System.out::println); // unbound + bound

BiFunction<String, String, Boolean> eq = String::equals;   // unbound 2 tham số: (a, b) -> a.equals(b)
Function<String, User> ctor = User::new;                    // gọi constructor User(String)
String[] arr = names.toArray(String[]::new);                // constructor mảng
```

Với `String::equals` gán cho `BiFunction<String, String, Boolean>`: tham số thứ nhất (`a`) trở thành object nhận lời gọi, tham số thứ hai (`b`) là đối số. Compiler tự suy ra dựa trên interface đích.

### 3.2 Khác biệt tinh tế của bound reference

Bound reference `obj::method` **đánh giá `obj` ngay lúc tạo reference**, còn lambda `x -> obj.method(x)` chỉ đánh giá `obj` **lúc được gọi**. Hai hệ quả:

```java
User user = null;
Supplier<String> s1 = () -> user.getName(); // OK lúc tạo; chỉ NPE nếu được gọi
Supplier<String> s2 = user::getName;        // NPE NGAY dòng này, kể cả khi s2 không bao giờ được gọi
```

Và nếu sau đó biến trỏ sang object khác, bound reference vẫn giữ object cũ (với lambda thì biến phải effectively final nên không có tình huống này, nhưng với field thì có: lambda `() -> this.current.getName()` đọc field mỗi lần gọi, còn `this.current::getName` chốt object tại thời điểm tạo).

**Khi phỏng vấn, trả lời gọn như sau:** *"Có bốn loại method reference: static như `Integer::parseInt`, bound như `System.out::println` khi object đã xác định, unbound như `String::toUpperCase` khi tham số đầu tiên chính là object nhận lời gọi, và constructor như `ArrayList::new`. Điểm tinh tế: bound reference đánh giá object ngay lúc tạo, nên object null sẽ NPE ngay, còn lambda chỉ NPE khi được gọi."*

---

## Phần 4: Stream API chuyên sâu

### 4.1 Bài toán và ý tưởng

**Bài toán:** lấy tên (viết hoa) của các khách hàng VIP có đơn hàng trên 10 triệu, sắp xếp theo tên. Với vòng lặp, bạn phải tạo list tạm, viết `for`, `if`, `add`, rồi sort. Logic "làm gì" bị lẫn với thủ tục "làm thế nào".

**Stream API** (Java 8) cho phép mô tả việc xử lý dữ liệu như một **dây chuyền** (pipeline) các bước, theo phong cách khai báo:

```java
List<String> names = customers.stream()
        .filter(Customer::isVip)
        .filter(c -> c.maxOrder() > 10_000_000)
        .map(c -> c.name().toUpperCase())
        .sorted()
        .toList();
```

### 4.2 Mô hình pipeline

```
Source ──► Intermediate ops (lazy, trả Stream) ──► Terminal op (kích hoạt xử lý)
List.stream()   filter / map / sorted / distinct     collect / forEach / reduce / count
Arrays.stream() flatMap / peek / limit / skip         findFirst / anyMatch / toList
Stream.of()     takeWhile / dropWhile (9) / mapMulti (16) min / max / toArray
IntStream.range() / Files.lines() / Stream.iterate() / Stream.generate()
```

Một pipeline có ba phần:
1. **Source** (nguồn): nơi lấy dữ liệu, như `list.stream()`, `Arrays.stream(arr)`, `Files.lines(path)`.
2. **Intermediate operation** (thao tác trung gian): mỗi thao tác trả về một Stream mới, nên nối tiếp được. Chúng **lazy** (lười): chỉ "ghi nhận" việc cần làm, chưa chạy gì.
3. **Terminal operation** (thao tác kết thúc): kích hoạt toàn bộ pipeline, cho ra kết quả (một list, một số, một Optional) hoặc side effect (`forEach`). Sau đó stream đóng lại.

> 💡 **Hình dung đời thường**: stream giống một dây chuyền nhà máy. Các trạm (filter, map) được lắp đặt sẵn, nhưng dây chuyền chỉ chạy khi có người bấm nút ở cuối (terminal op). Và mỗi sản phẩm đi lần lượt qua từng trạm, chứ không phải trạm 1 làm xong cả lô rồi mới chuyển sang trạm 2.

### 4.3 Năm đặc điểm phải nhớ

1. **Không lưu trữ dữ liệu.** Stream không phải collection; nó là một pipeline tính toán chạy trên nguồn.
2. **Lazy.** Intermediate op không chạy gì cho tới khi có terminal op. Pipeline chỉ có `filter`/`map` mà không có terminal op thì **không in ra gì cả**.
3. **Dùng một lần.** Gọi terminal op lần thứ hai trên cùng stream ném `IllegalStateException: stream has already been operated upon or closed`.
4. **Không sửa nguồn trong pipeline** (nguyên tắc non-interference): sửa list nguồn trong lúc stream đang chạy có thể gây CME hoặc kết quả sai.
5. **Xử lý theo chiều dọc** (vertical): **từng phần tử** đi qua toàn bộ chuỗi thao tác, không phải từng thao tác chạy hết cả danh sách rồi mới tới thao tác sau (trừ các thao tác stateful như `sorted`, vốn phải đọc hết đầu vào).

Ví dụ chứng minh đặc điểm 2 và 5, kèm short-circuit:

```java
Stream.of("a", "bb", "ccc", "dddd")
      .filter(s -> { System.out.println("filter " + s); return s.length() > 1; })
      .map(s -> { System.out.println("map " + s); return s.toUpperCase(); })
      .findFirst();
```

Kết quả in ra:

```
filter a
filter bb
map bb
```

Giải thích từng dòng:
1. `"a"` đi vào `filter`, không qua (độ dài 1), nên **không** tới `map`.
2. `"bb"` đi vào `filter`, qua, rồi **ngay lập tức** đi tiếp vào `map`. Đây là xử lý theo chiều dọc: không có chuyện filter cả bốn phần tử trước.
3. `findFirst` đã có kết quả (`"BB"`), nên pipeline **dừng ngay** (short-circuit). `"ccc"` và `"dddd"` không bao giờ được xử lý.

### 4.4 Phân loại operation

- **Intermediate stateless**: xử lý từng phần tử độc lập, không cần nhớ gì về các phần tử khác: `filter`, `map`, `flatMap`, `peek`, `mapToInt`, `mapMulti`.
- **Intermediate stateful**: cần nhớ trạng thái qua nhiều phần tử: `sorted`, `distinct`, `limit`, `skip`, `takeWhile`, `dropWhile`. Đặc biệt `sorted` phải đọc **hết** đầu vào trước khi phát ra phần tử đầu tiên (giống một "rào chắn"), nên `sorted` trên stream vô hạn sẽ treo.
- **Short-circuit**: có thể dừng sớm mà không cần đọc hết, nhờ vậy xử lý được stream vô hạn: `limit`, `takeWhile`, `findFirst`, `findAny`, `anyMatch`, `allMatch`, `noneMatch`.
- **Terminal**: `forEach`, `forEachOrdered`, `collect`, `reduce`, `count`, `min`, `max`, `toArray`, `toList` (16).

| Loại | Op | Ghi chú |
|---|---|---|
| Intermediate stateless | `filter`, `map`, `flatMap`, `peek`, `mapToInt`, `mapMulti` | Xử lý từng phần tử độc lập |
| Intermediate stateful | `sorted`, `distinct`, `limit`, `skip`, `takeWhile`, `dropWhile` | Cần nhớ trạng thái; `sorted` phải đọc **hết** đầu vào trước khi phát phần tử đầu tiên |
| Short-circuit | `limit`, `takeWhile`, `findFirst`, `findAny`, `anyMatch`, `allMatch`, `noneMatch` | Có thể dừng sớm, xử lý được stream vô hạn |
| Terminal | `forEach`, `forEachOrdered`, `collect`, `reduce`, `count`, `min`, `max`, `toArray`, `toList` (16) | Kích hoạt pipeline |

> ⚠️ **Bẫy `count()`**: từ Java 9, `count()` có thể **bỏ qua hoàn toàn việc chạy pipeline** nếu tính được số lượng trực tiếp từ nguồn. Ví dụ `list.stream().peek(System.out::println).count()` trả về `list.size()` mà **không gọi `peek`**. Vì vậy đừng đặt logic quan trọng trong `peek`/`map` và trông chờ nó chạy khi gọi `count()`. `peek` chỉ nên dùng để debug.

### 4.5 map vs flatMap

- **`map`**: mỗi phần tử biến thành **đúng một** phần tử (quan hệ 1-1).
- **`flatMap`**: mỗi phần tử biến thành **một stream** (0, 1 hoặc nhiều phần tử), rồi tất cả các stream con được **nối phẳng** thành một stream duy nhất (quan hệ 1-n).

```java
List<List<Integer>> nested = List.of(List.of(1, 2), List.of(3), List.of());

nested.stream().map(List::size).toList();            // [2, 1, 0]: mỗi list → một số
nested.stream().flatMap(List::stream).toList();      // [1, 2, 3]: mỗi list → các phần tử của nó, rồi làm phẳng

// Ví dụ thực tế: lấy tất cả mã sản phẩm (không trùng) từ danh sách đơn hàng
List<String> productIds = orders.stream()
        .flatMap(o -> o.lines().stream())   // mỗi đơn → các dòng hàng của nó
        .map(OrderLine::productId)
        .distinct()
        .toList();

// Optional cũng có flatMap; Optional.stream() (Java 9) giúp lọc bỏ các phần tử rỗng
List<User> users = ids.stream()
        .map(repo::findById)       // Stream<Optional<User>>
        .flatMap(Optional::stream) // Optional rỗng → stream rỗng (biến mất); có giá trị → stream 1 phần tử
        .toList();

// mapMulti (Java 16): thay flatMap khi mỗi phần tử chỉ sinh ra vài phần tử, tránh tạo Stream con
List<Integer> evens = Stream.of(1, 2, 3, 4)
        .<Integer>mapMulti((n, sink) -> { if (n % 2 == 0) { sink.accept(n); sink.accept(n * 10); } })
        .toList(); // [2, 20, 4, 40]
```

Với `mapMulti`, thay vì trả về một Stream, bạn được đưa một "cái phễu" (`sink`) và gọi `sink.accept(...)` cho mỗi phần tử muốn phát ra. Nó tránh chi phí tạo object Stream cho mỗi phần tử.

### 4.6 reduce

**`reduce`** là *gộp tất cả phần tử thành một giá trị duy nhất* bằng cách áp dụng lặp đi lặp lại một phép toán.

```java
int sum = IntStream.rangeClosed(1, 100).sum();                       // cách tốt nhất cho tổng
int sum2 = Stream.of(1, 2, 3).reduce(0, Integer::sum);               // identity + accumulator
Optional<Integer> max = Stream.of(1, 2, 3).reduce(Integer::max);     // không có identity → trả Optional (stream có thể rỗng)

// 3 tham số (identity, accumulator, combiner): combiner dùng khi parallel để gộp các kết quả từng phần
int totalLen = Stream.of("a", "bb", "ccc").reduce(0, (acc, s) -> acc + s.length(), Integer::sum);
```

Hai yêu cầu bắt buộc:
- **Accumulator phải có tính kết hợp** (associative): `(a op b) op c == a op (b op c)`. Phép cộng thì có, phép trừ thì không.
- **Identity phải thật sự là phần tử trung hòa**: `identity op x == x`. Với phép cộng là 0, với phép nhân là 1.

Vì sao? Khi chạy parallel, stream chia dữ liệu thành nhiều phần, **mỗi phần bắt đầu từ identity**, rồi gộp lại. Nếu viết `reduce(10, Integer::sum)` và chạy song song trên 4 phần, số 10 sẽ bị cộng 4 lần, cho kết quả sai. Chạy tuần tự thì "tình cờ" đúng, nên lỗi này rất khó phát hiện.

Khi cần gộp vào một **container mutable** (như list, map, StringBuilder), dùng `collect` thay vì `reduce`. `reduce` được thiết kế cho phép gộp bất biến (immutable reduction): mỗi bước tạo ra giá trị mới.

### 4.7 Primitive stream

`IntStream`, `LongStream`, `DoubleStream` làm việc trực tiếp với primitive, tránh boxing, và có thêm các method tiện lợi như `sum()`, `average()`, `summaryStatistics()`, `range()`.

```java
IntSummaryStatistics stats = employees.stream().mapToInt(Employee::salary).summaryStatistics();
stats.getAverage(); stats.getMax(); stats.getCount(); // một lần duyệt, có đủ min/max/avg/count/sum

List<Integer> boxed = IntStream.range(0, 5).boxed().toList(); // chuyển ngược về Stream<Integer> khi cần
```

### 4.8 Tạo stream

```java
Stream.of(1, 2, 3);
Arrays.stream(array, 1, 3);                              // một đoạn của mảng
Stream.iterate(1, x -> x * 2).limit(10);                 // vô hạn → bắt buộc limit
Stream.iterate(1, x -> x <= 1000, x -> x * 2);           // Java 9: có điều kiện dừng, như vòng for
Stream.generate(UUID::randomUUID).limit(5);
"a,b,c".chars();                                         // IntStream các mã ký tự
Pattern.compile(",").splitAsStream("a,b,c");
try (Stream<String> lines = Files.lines(Path.of("big.log"))) { // stream giữ file handle → PHẢI đóng
    long errors = lines.filter(l -> l.contains("ERROR")).count();
}
```

Lưu ý `Files.lines`: stream này giữ một file handle mở, nên phải dùng try-with-resources. Phần lớn stream khác (từ collection) không cần đóng.

### 4.9 Stream vs vòng lặp

- **Stream** hợp với pipeline biến đổi, lọc, gom nhóm: dễ đọc, khai báo, dễ song song hóa.
- **Vòng lặp** tốt hơn khi cần `break`/`continue` phức tạp, cần sửa biến local, cần xử lý checked exception, hoặc cần hiệu năng tối đa ở hot path. Stream có overhead nhỏ (object pipeline, lambda); JIT thường tối ưu tốt nhưng không phải lúc nào cũng vậy.
- Effective Java Item 45: *"Use streams judiciously"* (dùng stream một cách có cân nhắc). Đừng biến mọi vòng lặp thành stream chỉ vì "hiện đại".

**Khi phỏng vấn, trả lời gọn như sau:** *"Stream là pipeline gồm nguồn, các thao tác trung gian lazy và một thao tác kết thúc kích hoạt xử lý. Stream không lưu dữ liệu, chỉ dùng được một lần, không được sửa nguồn trong pipeline, và xử lý theo chiều dọc: từng phần tử đi qua cả chuỗi, có short-circuit như findFirst. Thao tác stateful như sorted phải đọc hết đầu vào. map là 1-1, flatMap là 1-n rồi làm phẳng. reduce cần accumulator kết hợp và identity đúng, nếu không chạy parallel sẽ sai; gộp vào container mutable thì dùng collect."*

---

## Phần 5: Collectors

**`Collector`** là *"công thức" gom các phần tử của stream vào một kết quả*: một list, một map, một chuỗi, một con số thống kê... Bạn truyền collector vào terminal op `collect(...)`. Lớp `Collectors` cung cấp sẵn rất nhiều collector, và có thể **lồng** chúng vào nhau.

Dữ liệu dùng cho các ví dụ trong phần này:

```java
record Employee(String name, String dept, int salary, boolean remote) {}

List<Employee> emps = List.of(
    new Employee("An", "IT", 3000, true),
    new Employee("Binh", "IT", 4000, false),
    new Employee("Chi", "HR", 2500, true),
    new Employee("Dung", "HR", 2800, false));
```

### 5.1 groupingBy

**`groupingBy(classifier)`** chia các phần tử thành nhóm theo một **khóa** do hàm `classifier` tính ra, và trả về `Map<khóa, List<phần tử>>`. Giống `GROUP BY` của SQL.

```java
// Mặc định: HashMap, mỗi nhóm là một List
Map<String, List<Employee>> byDept = emps.stream().collect(Collectors.groupingBy(Employee::dept));
// {IT=[An, Binh], HR=[Chi, Dung]}
```

Sức mạnh thật sự nằm ở tham số thứ hai, gọi là **downstream collector**: *collector áp dụng cho từng nhóm*, thay cho `toList()` mặc định. Đây chính là phần "SELECT COUNT(*)", "SELECT AVG(...)" của câu GROUP BY:

```java
// Đếm số người mỗi phòng: SELECT dept, COUNT(*) GROUP BY dept
Map<String, Long> countByDept = emps.stream()
        .collect(Collectors.groupingBy(Employee::dept, Collectors.counting()));
// {IT=2, HR=2}

// Lương trung bình mỗi phòng
Map<String, Double> avgSalary = emps.stream()
        .collect(Collectors.groupingBy(Employee::dept, Collectors.averagingInt(Employee::salary)));
// {IT=3500.0, HR=2650.0}

// Chỉ lấy tên trong mỗi nhóm: mapping biến đổi phần tử trước khi gom
Map<String, List<String>> namesByDept = emps.stream()
        .collect(Collectors.groupingBy(Employee::dept,
                 Collectors.mapping(Employee::name, Collectors.toList())));
// {IT=[An, Binh], HR=[Chi, Dung]}

// Người lương cao nhất mỗi phòng
Map<String, Optional<Employee>> topEarner = emps.stream()
        .collect(Collectors.groupingBy(Employee::dept,
                 Collectors.maxBy(Comparator.comparingInt(Employee::salary))));

// Chỉ định loại Map (TreeMap để key được sắp xếp)
TreeMap<String, Integer> totalByDept = emps.stream()
        .collect(Collectors.groupingBy(Employee::dept, TreeMap::new,
                 Collectors.summingInt(Employee::salary)));
// {HR=5300, IT=7000}

// Gom nhóm nhiều cấp: theo phòng, rồi trong mỗi phòng theo remote
Map<String, Map<Boolean, List<Employee>>> byDeptThenRemote = emps.stream()
        .collect(Collectors.groupingBy(Employee::dept, Collectors.groupingBy(Employee::remote)));

// collectingAndThen: biến đổi kết quả cuối của downstream (ở đây bỏ lớp Optional)
Map<String, Employee> topEarnerUnwrapped = emps.stream()
        .collect(Collectors.groupingBy(Employee::dept,
                 Collectors.collectingAndThen(
                     Collectors.maxBy(Comparator.comparingInt(Employee::salary)),
                     Optional::get)));   // an toàn vì nhóm do groupingBy tạo ra không bao giờ rỗng
```

#### filtering khác filter trước groupingBy thế nào?

```java
// filtering / flatMapping (Java 9): lọc BÊN TRONG từng nhóm
Map<String, List<Employee>> highPaid = emps.stream()
        .collect(Collectors.groupingBy(Employee::dept,
                 Collectors.filtering(e -> e.salary() > 3500, Collectors.toList())));
// {IT=[Binh], HR=[]}  ← HR vẫn có mặt, với danh sách rỗng
```

Nếu bạn `filter(e -> e.salary() > 3500)` **trước** `groupingBy`, nhân viên HR bị loại hết từ đầu, nên key `HR` **không xuất hiện** trong map. Với `filtering` đặt bên trong, việc phân nhóm diễn ra trước, nên mọi phòng đều có key, chỉ là danh sách có thể rỗng. Điều này quan trọng khi bạn muốn báo cáo "mọi phòng, kể cả phòng không có ai thỏa điều kiện".

> ⚠️ `groupingBy` **ném NPE nếu classifier trả về `null`** (ví dụ nhân viên chưa có phòng ban). Hãy thay null bằng một giá trị mặc định trong classifier.

### 5.2 partitioningBy

**`partitioningBy(predicate)`** là trường hợp đặc biệt: chia thành **đúng 2 nhóm** theo một điều kiện true/false. Kết quả luôn có **cả key `true` lẫn `false`**, kể cả khi một nhóm rỗng.

```java
Map<Boolean, List<Employee>> remoteOrNot = emps.stream()
        .collect(Collectors.partitioningBy(Employee::remote));
// {false=[Binh, Dung], true=[An, Chi]}

Map<Boolean, Long> countHigh = emps.stream()
        .collect(Collectors.partitioningBy(e -> e.salary() >= 3000, Collectors.counting()));
// {false=2, true=2}
```

### 5.3 toMap: collector có nhiều bẫy nhất

```java
// Bẫy 1: key trùng → IllegalStateException: Duplicate key
Map<String, Employee> byDeptBad = emps.stream()
        .collect(Collectors.toMap(Employee::dept, e -> e)); // NÉM EXCEPTION: "IT" xuất hiện 2 lần

// Cách sửa: truyền merge function, quyết định giữ value nào khi key trùng
Map<String, Integer> maxSalaryByDept = emps.stream()
        .collect(Collectors.toMap(Employee::dept, Employee::salary, Integer::max));
// {IT=4000, HR=2800}

// Bẫy 2: mặc định là HashMap, không giữ thứ tự → truyền map supplier
Map<String, Employee> byName = emps.stream()
        .collect(Collectors.toMap(Employee::name, Function.identity(), (a, b) -> a, LinkedHashMap::new));

// Bẫy 3: value null → NullPointerException (vì bên trong dùng HashMap.merge, vốn cấm value null)
// Collectors.toMap(k, v -> null) → NPE. Cần value null thì dùng vòng lặp thường.
```

Tóm tắt các bẫy: key trùng thì ném exception (phải có merge function); value null thì NPE; không giữ thứ tự (phải truyền `LinkedHashMap::new`); và kiểu map trả về không được đặc tả nếu không truyền supplier (đừng giả định nó là HashMap sửa được). Ngoài ra có `Collectors.toUnmodifiableMap` (Java 10) và `toConcurrentMap` cho parallel stream.

### 5.4 Các collector khác

```java
// joining: nối chuỗi với dấu phân cách, tiền tố, hậu tố
String csv = emps.stream().map(Employee::name).collect(Collectors.joining(", ", "[", "]"));
// [An, Binh, Chi, Dung]

// teeing (Java 12): chạy HAI collector trên cùng dữ liệu rồi gộp hai kết quả
record MinMax(int min, int max) {}
MinMax mm = emps.stream().collect(Collectors.teeing(
        Collectors.minBy(Comparator.comparingInt(Employee::salary)),
        Collectors.maxBy(Comparator.comparingInt(Employee::salary)),
        (min, max) -> new MinMax(min.orElseThrow().salary(), max.orElseThrow().salary())));
// MinMax[min=2500, max=4000], chỉ duyệt dữ liệu một lần

// toCollection: chọn loại collection cụ thể
Set<String> depts = emps.stream().map(Employee::dept).collect(Collectors.toCollection(TreeSet::new));
```

### 5.5 Tự viết Collector

Một collector gồm bốn thành phần, và hiểu chúng giúp bạn hiểu collector chạy song song thế nào:
1. **supplier**: tạo một container rỗng.
2. **accumulator**: thêm một phần tử vào container.
3. **combiner**: gộp hai container (chỉ dùng khi parallel: mỗi luồng có container riêng, cuối cùng gộp lại).
4. **finisher** (tùy chọn): biến container thành kết quả cuối.

```java
// Collector.of(supplier, accumulator, combiner, [finisher], characteristics...)
Collector<String, StringJoiner, String> pipeJoin = Collector.of(
        () -> new StringJoiner("|"),   // supplier: tạo container
        StringJoiner::add,              // accumulator: thêm phần tử
        StringJoiner::merge,            // combiner: gộp 2 container (khi parallel)
        StringJoiner::toString);        // finisher: ra kết quả cuối

Stream.of("a", "b", "c").collect(pipeJoin); // "a|b|c"
```

### 5.6 Stream vs LINQ

> 💡 **Liên hệ .NET**: Stream là "LINQ của Java", nhưng có những khác biệt quan trọng mà bạn phải nói được khi phỏng vấn.

| LINQ (C#) | Java Stream |
|---|---|
| `Where` | `filter` |
| `Select` | `map` |
| `SelectMany` | `flatMap` |
| `OrderBy / ThenBy` | `sorted(Comparator.comparing(...).thenComparing(...))` |
| `GroupBy` | `collect(groupingBy(...))`: trả về `Map`, không phải `IGrouping` |
| `ToDictionary` | `collect(toMap(...))` |
| `ToList` | `toList()` (Java 16, unmodifiable) / `collect(Collectors.toList())` |
| `Aggregate` | `reduce` |
| `Any / All` | `anyMatch / allMatch` |
| `First / FirstOrDefault` | `findFirst()` trả `Optional` (`.orElse(null)` để có hành vi FirstOrDefault) |
| `Count / Sum / Average` | `count()`, `mapToInt(...).sum()/average()` |
| `Distinct` | `distinct()` |
| `Take / Skip` | `limit / skip` |
| `TakeWhile / SkipWhile` | `takeWhile / dropWhile` (Java 9) |
| `Zip` | Không có sẵn |
| `Chunk` (.NET 6) | Không có sẵn (Java 24 có Stream Gatherers với `windowFixed`) |
| `AsParallel()` (PLINQ) | `parallel()` / `parallelStream()` |
| `IQueryable` (dịch sang SQL) | **Không có tương đương** trong Stream; JPA dùng JPQL/Criteria/Querydsl, Spring Data dùng tên method |

Bốn khác biệt cốt lõi:
1. **Duyệt lại.** `IEnumerable` duyệt lại được nhiều lần (mỗi lần duyệt chạy lại query); Java Stream **chỉ dùng một lần**.
2. **Cú pháp.** LINQ có query syntax (`from x in ... select x`); Java không có.
3. **`IQueryable` và SQL.** LINQ trên `IQueryable` (EF Core) được **dịch thành SQL** chạy ở DB. Java Stream **luôn chạy trong bộ nhớ**. Vì vậy `repository.findAll().stream().filter(...)` là **kéo toàn bộ bảng về rồi mới lọc**, một anti-pattern nghiêm trọng (xem Q21). Đây là bẫy rất hay gặp với dev từ .NET sang.
4. **Cách gọi.** LINQ là extension method trên mọi `IEnumerable`; Java phải gọi `.stream()` trước và thường kết thúc bằng một collector.

**Khi phỏng vấn, trả lời gọn như sau:** *"Collector là công thức gom phần tử stream vào kết quả. groupingBy chia nhóm theo khóa, mạnh nhất ở downstream collector như counting, mapping, averagingInt, có thể chỉ định loại map và lồng nhiều cấp; classifier trả null thì NPE. partitioningBy chia đúng hai nhóm true/false. toMap có nhiều bẫy nhất: key trùng ném IllegalStateException nên cần merge function, value null thì NPE, không giữ thứ tự. Khác LINQ, Stream không dịch sang SQL, nên findAll rồi stream filter là kéo cả bảng về."*

---

## Phần 6: Parallel stream và các bẫy

### 6.1 Cơ chế

Chỉ cần đổi `stream()` thành `parallelStream()` (hoặc thêm `.parallel()`), stream sẽ chạy song song:

```java
long count = bigList.parallelStream().filter(this::isPrime).count();
```

Bên dưới diễn ra ba bước:
1. **Chia**: nguồn được chia thành nhiều phần bằng `Spliterator.trySplit()` (**Spliterator** là "iterator biết tự chia đôi"), chia đệ quy cho tới khi các phần đủ nhỏ.
2. **Chạy**: các phần được xử lý song song trên **`ForkJoinPool.commonPool()`**, một thread pool **dùng chung cho toàn JVM**. Số thread mặc định bằng số CPU trừ 1; thread gọi stream cũng tham gia làm việc.
3. **Gộp**: kết quả từng phần được gộp lại qua combiner (của `reduce` hoặc collector).

### 6.2 Khi nào có lợi (luôn phải đo bằng JMH)

Parallel stream chỉ có lợi khi **cả ba** điều kiện sau thỏa:
1. **Đủ nhiều việc**: mô hình N×Q, tức số phần tử (N) nhân chi phí xử lý mỗi phần tử (Q) phải đủ lớn để bù chi phí chia và gộp. Thường là hàng chục nghìn phần tử trở lên với tác vụ CPU-bound.
2. **Nguồn dễ chia**: `ArrayList`, mảng, `IntStream.range` chia rất tốt (biết trước kích thước, chia đôi tức thì). `LinkedList`, `Stream.iterate`, `BufferedReader.lines()`, và `Files.lines` (ở Java trước 9) chia rất kém vì phải duyệt tuần tự mới chia được.
3. **Tác vụ phù hợp**: CPU-bound, không chia sẻ state, các thao tác stateless.

### 6.3 Các bẫy

**Bẫy 1: blocking I/O trong commonPool.** Gọi HTTP hoặc DB trong parallel stream sẽ chiếm các thread của commonPool để **chờ**. Mà commonPool dùng chung cho toàn JVM, kể cả `CompletableFuture.supplyAsync` khi không chỉ định executor. Kết quả: mọi parallel stream và mọi tác vụ async khác trong ứng dụng đều bị nghẽn. Giải pháp: dùng executor riêng, hoặc virtual threads (xem Q22).

**Bẫy 2: shared mutable state gây race condition.**

```java
List<Integer> result = new ArrayList<>();
IntStream.range(0, 10_000).parallel().forEach(result::add); // SAI: nhiều thread cùng add vào ArrayList
// → mất phần tử, hoặc ArrayIndexOutOfBoundsException

List<Integer> ok = IntStream.range(0, 10_000).parallel().boxed().toList(); // ĐÚNG: để stream tự gom
```

`ArrayList` không thread-safe; nhiều thread `add` cùng lúc sẽ ghi đè nhau. Cách đúng là để collector lo việc gom, vì collector tạo container riêng cho mỗi luồng rồi gộp bằng combiner.

**Bẫy 3: thứ tự.** `forEach` không đảm bảo thứ tự khi parallel; cần thứ tự thì dùng `forEachOrdered`. Các thao tác phụ thuộc thứ tự như `findFirst`, `limit`, `skip`, `distinct` trên stream có thứ tự rất **đắt** khi parallel (phải phối hợp giữa các luồng); nếu không cần thứ tự, dùng `findAny` hoặc gọi `unordered()`.

**Bẫy 4: `reduce` sai** khi accumulator không có tính kết hợp hoặc identity sai (Phần 4.6).

**Bẫy 5: overhead.** Với dữ liệu nhỏ, chi phí chia và gộp lớn hơn lợi ích; boxing cũng làm chậm.

**Bẫy 6: môi trường server.** Trong Spring MVC, mỗi request đã chạy trên một thread riêng và CPU đã bận phục vụ nhiều request đồng thời. Parallel stream ít có lợi, thậm chí có hại vì các request tranh nhau commonPool.

**Bẫy 7: ThreadLocal và context không lan sang worker thread.** `SecurityContext`, MDC (dùng cho log), transaction của Spring đều gắn với thread hiện tại qua `ThreadLocal`; code chạy trên worker thread của commonPool sẽ không thấy chúng.

**Bẫy 8: mẹo "chạy parallel stream trong ForkJoinPool riêng"** (`customPool.submit(() -> list.parallelStream()...).get()`) có chạy được, nhưng dựa trên chi tiết cài đặt chứ không được đặc tả, có thể thay đổi giữa các phiên bản.

> 💡 **Hình dung đời thường**: commonPool giống một đội xe tải dùng chung cho cả công ty. Nếu một phòng ban mượn hết xe rồi để xe đứng chờ ở kho đối tác (blocking I/O), mọi phòng ban khác đều không có xe để chở hàng.

**Khi phỏng vấn, trả lời gọn như sau:** *"Parallel stream chia nguồn bằng Spliterator và chạy trên ForkJoinPool.commonPool dùng chung toàn JVM với số thread bằng CPU trừ 1. Nó chỉ có lợi khi dữ liệu lớn, tác vụ CPU-bound, stateless, nguồn dễ chia như ArrayList hay mảng, và phải đo bằng JMH. Bẫy lớn nhất là blocking I/O làm nghẽn commonPool của cả ứng dụng; ngoài ra là race condition khi add vào list chung, thứ tự, reduce sai, và mất ThreadLocal context. Trong ứng dụng web tôi gần như không dùng."*

---

## Phần 7: Optional dùng đúng cách

### 7.1 Bài toán và ý tưởng

Method `findUserByEmail(email)` không tìm thấy thì trả gì? Nếu trả `null`, signature `User findUserByEmail(String)` không cho người gọi biết là có thể null, và họ quên kiểm tra, dẫn tới NPE.

**`Optional<T>`** (Java 8) là *một cái hộp có thể chứa một giá trị hoặc rỗng*, dùng để **nói rõ ngay trong API rằng kết quả có thể vắng mặt**. Nhìn signature `Optional<User> findUserByEmail(String)`, người gọi biết ngay phải xử lý trường hợp không có.

```java
Optional<User> u1 = Optional.of(user);          // user là null → NPE ngay (dùng khi chắc chắn không null)
Optional<User> u2 = Optional.ofNullable(maybe); // null → Optional rỗng
Optional<User> u3 = Optional.empty();

// Biến đổi và lấy giá trị theo kiểu chuỗi, không cần if
String name = repo.findById(id)
        .map(User::getName)               // có user → lấy tên; rỗng → vẫn rỗng
        .filter(n -> !n.isBlank())        // tên trống → coi như rỗng
        .orElse("anonymous");             // rỗng → giá trị mặc định

User user = repo.findById(id).orElseThrow(() -> new NotFoundException("User " + id)); // phổ biến nhất
User user2 = repo.findById(id).orElseThrow(); // Java 10: ném NoSuchElementException

repo.findById(id).ifPresent(this::sendWelcome);
repo.findById(id).ifPresentOrElse(this::sendWelcome, () -> log.warn("not found")); // Java 9
Optional<User> any = cache.get(id).or(() -> repo.findById(id)); // Java 9: fallback sang Optional khác
```

### 7.2 `orElse` vs `orElseGet`

```java
// orElse: đối số LUÔN được tính, kể cả khi Optional có giá trị
User a = opt.orElse(createDefaultUser());        // createDefaultUser() LUÔN chạy! (có thể ghi DB, gọi API...)
// orElseGet: chỉ gọi supplier khi Optional rỗng
User b = opt.orElseGet(() -> createDefaultUser());
```

Vì sao `orElse` luôn chạy? Đây chỉ là quy tắc thông thường của Java: **đối số của method được tính trước khi gọi method**. `createDefaultUser()` là một đối số, nên nó chạy trước, rồi kết quả mới được truyền vào `orElse`. Còn `orElseGet` nhận một **lambda** (một hành vi chưa chạy), và chỉ gọi nó khi cần.

Quy tắc: `orElse` cho hằng số hoặc giá trị đã có sẵn (`orElse("anonymous")`); `orElseGet` cho tính toán tốn kém hoặc có side effect. Nếu `createDefaultUser()` có ghi DB, dùng nhầm `orElse` sẽ tạo user rác mỗi lần gọi, kể cả khi đã tìm thấy user.

### 7.3 Nên và không nên

**Nên:**
1. Dùng làm **kiểu trả về** của method có thể không có kết quả (`findById`). Đây là mục đích thiết kế chính.
2. Nối chuỗi `map`/`flatMap`/`filter`/`orElse...` thay vì `if`.
3. Dùng `orElseThrow` khi bắt buộc phải có giá trị.
4. Trả `Optional.empty()` thay vì `null`.
5. Dùng `OptionalInt`, `OptionalLong`, `OptionalDouble` cho primitive.

**Không nên:**
1. Dùng làm **field** của class: `Optional` không `Serializable`, tốn thêm một object, và JPA entity không hỗ trợ.
2. Dùng làm **tham số method**: người gọi phải bọc giá trị, rườm rà; dùng overload hoặc tham số nullable có tài liệu rõ.
3. Gọi `get()` mà không kiểm tra (Java 10 thêm `orElseThrow()` làm tên rõ nghĩa hơn cho cùng hành vi).
4. **Trả `null` từ method có kiểu `Optional`**: tệ nhất, phá vỡ hoàn toàn lời hứa của API.
5. `Optional<List<T>>`: trả list rỗng thay thế.
6. `if (opt.isPresent()) { opt.get() }`: vẫn đúng nhưng dài dòng; dùng `ifPresent`/`map`.
7. Dùng Optional chỉ để né `if (x != null)` trong code nội bộ (`Optional.ofNullable(x).ifPresent(...)`): tạo object thừa mà không thêm giá trị.

| Nên | Không nên |
|---|---|
| Dùng làm **kiểu trả về** của method có thể không có kết quả (`findById`) | Dùng làm **field** của class (không Serializable, tốn bộ nhớ; JPA entity không hỗ trợ) |
| Nối chuỗi `map/flatMap/filter/orElse...` | Dùng làm **tham số method** (caller phải bọc; dùng overload hoặc nullable) |
| `orElseThrow` khi bắt buộc phải có | Gọi `get()` không kiểm tra |
| `Optional.empty()` thay vì trả null | **Trả `null` từ method kiểu Optional** (tệ nhất) |
| `OptionalInt` cho primitive | `Optional<List<T>>` (trả list rỗng thay thế) |
| | `if (opt.isPresent()) { opt.get() }` (dài dòng; dùng `ifPresent`/`map`) |
| | Dùng Optional chỉ để né `if (x != null)` trong code nội bộ |

Brian Goetz (kiến trúc sư ngôn ngữ Java) nhấn mạnh: Optional được thiết kế cho **kiểu trả về** mang ngữ nghĩa "không có kết quả", **không phải** để thay thế toàn bộ `null` trong ngôn ngữ.

Trong Spring: Spring Data hỗ trợ `Optional<T> findByEmail(String email)`; Spring MVC chấp nhận `Optional` cho `@RequestParam(required = false)`.

> 💡 **Liên hệ .NET**: C# có `Nullable<T>` cho value type và **nullable reference types** (`string?`), được compiler kiểm tra lúc compile. Java không có cơ chế ở mức ngôn ngữ như vậy; Optional chỉ là một class thư viện, phần còn lại dựa vào annotation như `@Nullable` của JSpecify kết hợp công cụ phân tích tĩnh (xem Q28).

**Khi phỏng vấn, trả lời gọn như sau:** *"Optional dùng làm kiểu trả về để nói rõ kết quả có thể vắng mặt, như findById, và xử lý bằng map, filter, orElse, orElseThrow. orElse luôn tính đối số vì đó là đối số method, còn orElseGet chỉ gọi supplier khi rỗng, nên giá trị mặc định tốn kém hoặc có side effect thì dùng orElseGet. Không dùng Optional làm field, tham số, không bọc collection, và tuyệt đối không trả null từ method kiểu Optional."*

---

## Phần 8: Date/Time API (java.time)

### 8.1 Vấn đề của API cũ

`java.util.Date` và `Calendar` có một loạt vấn đề:
1. **Mutable**: không thread-safe, phải defensive copy mỗi khi nhận vào hay trả ra.
2. **Thiết kế khó hiểu**: tháng bắt đầu từ 0, năm tính từ 1900. `new Date(2024, 1, 1)` thực ra là **năm 3924, tháng 2**.
3. **Khái niệm lẫn lộn**: `Date` thực chất là một thời điểm (instant), nhưng `toString()` lại in theo timezone mặc định của máy, khiến người ta tưởng nó chứa timezone.
4. **`SimpleDateFormat` không thread-safe**: lỗi kinh điển là khai báo `static final SimpleDateFormat` dùng chung cho nhiều thread, dẫn tới kết quả parse sai một cách ngẫu nhiên.

**`java.time`** (JSR-310, Java 8, thiết kế dựa trên thư viện Joda-Time) sửa tất cả: **mọi class đều immutable và thread-safe**, mỗi khái niệm có một class riêng rõ ràng.

### 8.2 Các lớp chính

Chìa khóa để chọn đúng class là phân biệt **thời điểm tuyệt đối** (một khoảnh khắc trên dòng thời gian của cả thế giới) với **thời gian theo lịch địa phương** (con số trên đồng hồ treo tường):

1. **`Instant`**: *một điểm trên dòng thời gian*, tính bằng giây và nano giây kể từ epoch (1970-01-01T00:00:00Z), luôn ở UTC. Dùng cho timestamp hệ thống, log, lưu DB, so sánh thời điểm.
2. **`LocalDate`**, **`LocalTime`**, **`LocalDateTime`**: ngày, giờ, ngày-giờ **không có timezone**. `LocalDateTime` "2024-05-01T10:00" **không phải** một thời điểm tuyệt đối: 10h sáng ở Hà Nội và 10h sáng ở New York là hai thời điểm khác nhau. Dùng cho ngày sinh, ngày lễ, giờ mở cửa, lịch hẹn "10h sáng" theo giờ địa phương.
3. **`ZonedDateTime`**: ngày-giờ kèm một **`ZoneId`** (như `Asia/Ho_Chi_Minh`), tức kèm luôn **quy tắc múi giờ**, bao gồm DST. **DST** (Daylight Saving Time, giờ mùa hè) là việc một số nước chỉnh đồng hồ sớm lên 1 giờ vào mùa hè. Dùng khi hiển thị hoặc tính toán theo lịch có DST.
4. **`OffsetDateTime`**: ngày-giờ kèm một **độ lệch cố định** so với UTC (như `+07:00`), không có quy tắc DST. Dùng để lưu DB (`TIMESTAMP WITH TIME ZONE`) và trong API JSON (chuẩn ISO-8601).
5. **`Duration`**: khoảng thời gian tính bằng giây/nano ("thời gian máy"). Dùng cho timeout, đo thời gian chạy.
6. **`Period`**: khoảng thời gian tính bằng năm/tháng/ngày ("thời gian lịch"). Dùng cho tuổi, kỳ hạn hợp đồng.
7. **`Clock`**: nguồn cung cấp "bây giờ". **Inject vào code để test được** (8.4).

| Lớp | Biểu diễn | Ví dụ | Dùng khi |
|---|---|---|---|
| `Instant` | Điểm trên dòng thời gian (UTC, nano giây từ epoch) | `2024-05-01T03:00:00Z` | Timestamp hệ thống, log, lưu DB, so sánh thời điểm |
| `LocalDate` | Ngày không timezone | `2024-05-01` | Ngày sinh, ngày lễ |
| `LocalTime` | Giờ không timezone | `09:30` | Giờ mở cửa |
| `LocalDateTime` | Ngày giờ **không timezone** | `2024-05-01T10:00` | Lịch hẹn "10h sáng" theo giờ địa phương; **không phải** thời điểm tuyệt đối |
| `ZonedDateTime` | Ngày giờ + `ZoneId` (có quy tắc DST) | `2024-05-01T10:00+07:00[Asia/Ho_Chi_Minh]` | Hiển thị, tính toán theo lịch có DST |
| `OffsetDateTime` | Ngày giờ + offset cố định | `2024-05-01T10:00+07:00` | Lưu DB (`TIMESTAMP WITH TIME ZONE`), API JSON (ISO-8601) |
| `Duration` | Lượng thời gian theo giây/nano | `PT2H30M` | Timeout, đo thời gian |
| `Period` | Lượng thời gian theo năm/tháng/ngày | `P1Y2M3D` | Tuổi, kỳ hạn |
| `ZoneId` / `ZoneOffset` | Múi giờ / độ lệch | `Asia/Ho_Chi_Minh`, `+07:00` | |
| `Clock` | Nguồn thời gian | `Clock.systemUTC()` | **Inject vào code để test được** |

```java
LocalDate today = LocalDate.now();
LocalDate due = today.plusDays(30).with(TemporalAdjusters.lastDayOfMonth()); // immutable: trả object MỚI
long days = ChronoUnit.DAYS.between(today, due);
Period age = Period.between(LocalDate.of(1995, 3, 15), today);

Instant start = Instant.now();
// ... làm việc
Duration elapsed = Duration.between(start, Instant.now());

ZonedDateTime hcm = ZonedDateTime.now(ZoneId.of("Asia/Ho_Chi_Minh"));
ZonedDateTime tokyo = hcm.withZoneSameInstant(ZoneId.of("Asia/Tokyo")); // cùng thời điểm, đồng hồ Tokyo nhanh hơn 2 giờ

DateTimeFormatter fmt = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm"); // immutable, thread-safe → static final OK
String s = LocalDateTime.now().format(fmt);
LocalDateTime parsed = LocalDateTime.parse("01/05/2024 10:00", fmt);

// Chuyển đổi qua lại với API cũ
Date legacy = Date.from(Instant.now());
Instant fromLegacy = legacy.toInstant();
```

### 8.3 Duration vs Period: khác nhau khi qua mốc DST

```java
ZonedDateTime beforeDst = ZonedDateTime.of(2024, 3, 9, 12, 0, 0, 0, ZoneId.of("America/New_York"));
beforeDst.plus(Duration.ofDays(1)); // 2024-03-10T13:00: cộng đúng 24 giờ
beforeDst.plus(Period.ofDays(1));   // 2024-03-10T12:00: cộng 1 ngày theo lịch
```

Giải thích: rạng sáng ngày 10/3/2024, New York chuyển sang giờ mùa hè, đồng hồ nhảy từ 2:00 lên 3:00, nên ngày đó chỉ có 23 giờ.
- `Duration.ofDays(1)` nghĩa là **đúng 24 giờ** thời gian thực. Trôi qua 24 giờ thì đồng hồ (đã bị nhảy 1 giờ) chỉ 13:00.
- `Period.ofDays(1)` nghĩa là **"cùng giờ đồng hồ, ngày hôm sau"**, nên ra 12:00 (thực tế chỉ 23 giờ trôi qua).

Quy tắc chọn: timeout và đo thời gian thì dùng `Duration`; "nhắc tôi lúc 9h sáng mai", tuổi, kỳ hạn thì dùng `Period`.

### 8.4 Best practices

1. **Lưu và truyền thời điểm bằng UTC** (`Instant`/`OffsetDateTime`), chỉ đổi sang timezone địa phương khi hiển thị cho người dùng.
2. **Không dùng `LocalDateTime` cho thời điểm sự kiện** trong hệ thống phân tán: nó mất thông tin timezone, hai server ở hai múi giờ sẽ hiểu khác nhau.
3. **Inject `Clock`** thay vì gọi `LocalDate.now()` trực tiếp. Trong test, truyền `Clock.fixed(...)` để "đóng băng" thời gian, test chạy ngày nào cũng cho cùng kết quả.

```java
@Service
public class InvoiceService {
    private final Clock clock;                          // Spring inject Clock bean
    public InvoiceService(Clock clock) { this.clock = clock; }

    public boolean isOverdue(Invoice inv) {
        return LocalDate.now(clock).isAfter(inv.dueDate()); // test truyền Clock.fixed(...)
    }
}
```

4. **JPA/Hibernate 6** map trực tiếp `Instant`, `LocalDate`, `OffsetDateTime`; cấu hình `hibernate.jdbc.time_zone=UTC` để tránh lệch giờ.
5. **Jackson** cần module `jackson-datatype-jsr310` (Spring Boot tự cấu hình) và tắt `WRITE_DATES_AS_TIMESTAMPS` để xuất ISO-8601 thay vì mảng số.
6. **Độ chính xác của `Instant.now()`**: Java 8 là mili giây; Java 9+ có thể tới micro giây tùy hệ điều hành. Cẩn thận khi so sánh với giá trị đã lưu DB, vì DB thường cắt bớt độ chính xác, làm `equals` trả false bất ngờ.

> 💡 **Liên hệ .NET**: `Instant` tương ứng `DateTimeOffset.UtcNow`/`DateTime.UtcNow`; `LocalDate`/`LocalTime` tương ứng `DateOnly`/`TimeOnly` (.NET 6); `Clock` tương ứng `TimeProvider` (.NET 8). .NET không có sẵn kiểu như `ZonedDateTime` hay `Period` (thư viện NodaTime có).

**Khi phỏng vấn, trả lời gọn như sau:** *"java.time immutable và thread-safe, khác Date/Calendar mutable và SimpleDateFormat không thread-safe. Instant là thời điểm UTC; LocalDateTime không có timezone nên không phải thời điểm tuyệt đối; ZonedDateTime có ZoneId với quy tắc DST; OffsetDateTime có offset cố định, hợp để lưu DB và API. Duration là thời gian máy, Period là thời gian lịch, khác nhau khi qua mốc DST. Tôi lưu thời điểm bằng UTC, chỉ đổi timezone khi hiển thị, và inject Clock để test được."*

---

## Phần 9: var, text blocks, switch expressions

### 9.1 `var` (Java 10, JEP 286)

**Bài toán**: `Map<String, List<Order>> ordersByCustomer = new HashMap<String, List<Order>>();` viết kiểu hai lần, dài và thừa.

**`var`** là **local variable type inference** (suy luận kiểu cho biến local): compiler nhìn vế phải để suy ra kiểu của biến. Điều quan trọng: kiểu vẫn **tĩnh** và được chốt lúc compile; bytecode y hệt như khi bạn viết kiểu tường minh. `var` không biến Java thành ngôn ngữ dynamic.

```java
var users = new ArrayList<User>();              // ArrayList<User>
var map = new HashMap<String, List<Order>>();   // HashMap<String, List<Order>>
for (var entry : map.entrySet()) { }            // dùng được trong for
try (var in = Files.newInputStream(path)) { }   // dùng được trong try-with-resources
```

**Không dùng được** ở: field, tham số method, kiểu trả về, `var x;` (không khởi tạo thì không có gì để suy ra), `var x = null;` (null không có kiểu cụ thể), lambda (`var f = () -> 1;`, lambda cần target type), array initializer (`var a = {1, 2};`).

Bẫy:

```java
var list = new ArrayList<>();   // ArrayList<Object>: diamond không có thông tin gì → Object
var n = 10;                     // int, không phải long
var items = List.of(1, 2.0);    // List<Number & Comparable<...>>: một intersection type khó đọc
```

Hướng dẫn: dùng `var` khi kiểu **hiển nhiên** từ vế phải (`var users = new ArrayList<User>()`); tránh khi làm giảm khả năng đọc (`var result = service.process();`: người đọc không biết `result` là gì).

> 💡 **Liên hệ .NET**: giống hệt `var` của C#. Không liên quan tới `dynamic` của C#.

### 9.2 Text blocks (Java 15, JEP 378)

**Bài toán**: viết JSON hay SQL nhiều dòng trong Java trước đây phải nối chuỗi bằng `+`, thêm `\n`, escape mọi dấu `"`, rất khó đọc.

**Text block** là *chuỗi nhiều dòng đặt giữa hai cặp `"""`*:

```java
String json = """
        {
          "name": "Duc",
          "role": "senior"
        }
        """;
// Thụt lề chung (incidental whitespace) bị loại bỏ, tính theo dòng thụt ít nhất (kể cả dòng """ đóng)
// Kết quả: "{\n  \"name\": \"Duc\",\n  \"role\": \"senior\"\n}\n"

String sql = """
        SELECT u.id, u.name
        FROM users u
        WHERE u.status = ? \
        AND u.created_at > ?
        """;  // "\" ở cuối dòng: nối với dòng sau, không xuống dòng (Java 15); "\s": giữ một khoảng trắng

String html = """
        <p>Hello, %s</p>
        """.formatted(name);
```

Các quy tắc:
1. Dấu `"""` mở phải đứng cuối dòng; nội dung bắt đầu từ dòng sau.
2. **Thụt lề chung** (phần khoảng trắng đầu dòng mà mọi dòng đều có, chỉ do bạn thụt code cho đẹp) tự động bị loại bỏ. Mức thụt được tính theo dòng thụt ít nhất, kể cả dòng chứa `"""` đóng. Vì vậy vị trí của `"""` đóng quyết định nội dung có bị thụt hay không.
3. Không cần escape dấu `"`.
4. Ký tự xuống dòng luôn được chuẩn hóa thành `\n`, bất kể file source dùng hệ điều hành nào.
5. Hai escape mới: `\` ở cuối dòng (nối dòng, không chèn `\n`) và `\s` (một khoảng trắng không bị cắt).

> 💡 **Liên hệ .NET**: tương đương raw string literal `"""` của C# 11. Nhưng Java **chưa có string interpolation** kiểu `$"Hi {x}"`; phải dùng `.formatted(...)`. (String templates từng là preview ở Java 21 nhưng đã bị rút lại ở Java 23.)

### 9.3 Switch expressions (Java 14, JEP 361)

**Bài toán**: switch kiểu cũ có hai vấn đề kinh điển: quên `break` gây **fall-through** (rơi xuống case tiếp theo), và không trả về giá trị trực tiếp nên phải khai báo biến tạm rồi gán ở từng case.

**Switch expression** là switch **trả về giá trị**, với nhãn mũi tên `->`:

```java
// Nhãn ->: không fall-through, không cần break, nhiều nhãn trên một case
String type = switch (day) {
    case SATURDAY, SUNDAY -> "Weekend";
    case MONDAY, TUESDAY, WEDNESDAY, THURSDAY, FRIDAY -> "Weekday";
    // Với enum, switch EXPRESSION phải exhaustive (phủ hết); phủ đủ mọi hằng thì không cần default
};

// Thân nhiều lệnh: dùng yield để trả giá trị
int score = switch (grade) {
    case "A" -> 90;
    case "B" -> {
        log("B grade");
        yield 80;      // yield trả giá trị cho cả biểu thức switch (return thì thoát khỏi method)
    }
    default -> throw new IllegalArgumentException("Unknown grade: " + grade);
};

// Nhãn ":" kiểu cũ vẫn dùng được trong switch expression, nhưng phải yield
int legacy = switch (x) {
    case 1:
        yield 10;
    default:
        yield 0;
};
```

Các điểm chính:
1. **Trả về giá trị**: gán thẳng kết quả vào biến.
2. **Nhãn `->` không fall-through**: chỉ chạy đúng nhánh khớp, không cần `break`.
3. **Nhiều nhãn trên một case**: `case SATURDAY, SUNDAY ->`.
4. **Phải exhaustive**: switch expression phải xử lý mọi giá trị có thể. Với `String`/`int` thì cần `default`; với enum thì phủ đủ mọi hằng là được.
5. **`yield`** để trả giá trị từ một khối lệnh.

Chi tiết tinh tế: khi switch expression trên enum phủ đủ mọi hằng mà không có `default`, compiler vẫn ngầm chèn một nhánh `default` ném exception, phòng trường hợp enum được thêm hằng mới **sau khi** code này đã biên dịch (ví dụ enum nằm ở thư viện khác). Exception đó là `MatchException` từ Java 21; trước đó là `IncompatibleClassChangeError`.

**Khi phỏng vấn, trả lời gọn như sau:** *"`var` là suy luận kiểu lúc compile cho biến local, kiểu vẫn tĩnh, không dùng cho field, tham số, kiểu trả về; cẩn thận `var list = new ArrayList<>()` ra ArrayList<Object>. Text block Java 15 là chuỗi nhiều dòng tự loại thụt lề chung và chuẩn hóa xuống dòng. Switch expression Java 14 trả về giá trị, nhãn mũi tên không fall-through, nhiều nhãn trên một case, phải exhaustive, và dùng yield cho khối lệnh."*

---

## Phần 10: Pattern matching (instanceof, switch, record pattern)

### 10.1 Pattern matching cho instanceof (Java 16, JEP 394)

**Bài toán**: kiểm tra kiểu rồi cast là một cặp lặp đi lặp lại, viết tên kiểu hai lần:

```java
// Trước
if (obj instanceof String) {
    String s = (String) obj;      // cast thủ công, dù vừa kiểm tra xong
    System.out.println(s.length());
}
```

**Pattern matching** gộp kiểm tra và khai báo biến làm một:

```java
// Java 16+
if (obj instanceof String s && s.length() > 5) { // nếu khớp, s được khai báo sẵn với kiểu String
    System.out.println(s.toUpperCase());
}

if (!(obj instanceof Integer i)) return;
System.out.println(i + 1); // i vẫn dùng được ở đây vì nhánh trên đã return
```

Biến `s` (gọi là **pattern variable**) có phạm vi theo **flow scoping**: nó tồn tại ở những chỗ mà compiler chứng minh được là phép kiểm tra đã thành công. Vì thế `&& s.length() > 5` dùng được `s` (vế phải của `&&` chỉ chạy khi vế trái đúng), và ở ví dụ thứ hai, `i` dùng được sau câu `if` vì nhánh không khớp đã `return`.

Rất tiện khi viết `equals`: `return o instanceof Point p && x == p.x && y == p.y;`.

### 10.2 Pattern matching cho switch (Java 21, JEP 441)

Switch giờ có thể **rẽ nhánh theo kiểu** của object, kèm điều kiện phụ:

```java
static String describe(Object obj) {
    return switch (obj) {
        case null -> "null!";                                  // Java 21: switch xử lý được null
        case Integer i when i > 100 -> "Số lớn " + i;          // guard: điều kiện phụ với "when"
        case Integer i -> "Số " + i;
        case String s when s.isBlank() -> "Chuỗi rỗng";
        case String s -> "Chuỗi " + s;
        case int[] arr -> "Mảng int dài " + arr.length;
        default -> "Khác: " + obj.getClass().getSimpleName();
    };
}

describe(500);      // "Số lớn 500"
describe(7);        // "Số 7"
describe("  ");     // "Chuỗi rỗng"
describe(null);     // "null!"
```

Các quy tắc:
1. **Dominance** (thứ tự "bao trùm"): case cụ thể hơn phải đứng **trước** case tổng quát hơn. `Integer i when ...` phải đứng trước `Integer i`; `String s` phải đứng trước `CharSequence cs`. Nếu đặt sai, case cụ thể không bao giờ được chạy tới, và compiler báo lỗi.
2. **Exhaustiveness**: switch pattern phải phủ hết mọi khả năng. Với selector kiểu `Object` thì cần `default`; với sealed hierarchy thì không cần nếu đã liệt kê đủ các kiểu con.
3. **Null**: nếu không có `case null`, switch vẫn ném NPE khi selector là null (giữ hành vi cũ để tương thích).

### 10.3 Record pattern (Java 21, JEP 440)

**Record pattern** cho phép **"mở" (destructure)** một record ngay trong pattern, lấy ra các component, kể cả lồng nhiều cấp:

```java
sealed interface Shape permits Circle, Rect {}
record Point(int x, int y) {}
record Circle(Point center, int r) implements Shape {}
record Rect(Point topLeft, Point bottomRight) implements Shape {}

static int area(Shape s) {
    return switch (s) {
        case Circle(Point c, int r) -> (int) (Math.PI * r * r);
        // Record pattern lồng nhau + var: mở Rect, rồi mở luôn hai Point bên trong
        case Rect(Point(var x1, var y1), Point(var x2, var y2)) -> Math.abs((x2 - x1) * (y2 - y1));
    }; // không cần default: Shape là sealed và đã phủ hết các kiểu con
}

if (obj instanceof Point(int x, int y) && x == y) {
    System.out.println("Trên đường chéo");
}
```

Ở nhánh `Rect`, thay vì viết `Rect r -> r.bottomRight().x() - r.topLeft().x() ...`, bạn lấy thẳng bốn tọa độ ra bốn biến `x1, y1, x2, y2`.

Java 21 cũng có **unnamed pattern `_`** ở dạng preview (JEP 443), chính thức ở Java 22 (JEP 456): `case Circle(_, int r) ->` khi bạn không cần component đầu tiên.

### 10.4 Ý nghĩa thiết kế: data-oriented programming

Ghép ba tính năng **record + sealed + pattern matching** lại, bạn có một phong cách gọi là **data-oriented programming**:
- Mô hình hóa dữ liệu bằng **ADT** (algebraic data type): sealed interface liệt kê các trường hợp, mỗi trường hợp là một record bất biến.
- Xử lý bằng **switch exhaustive**: compiler đảm bảo bạn không bỏ sót trường hợp nào, và báo lỗi ở mọi switch khi thêm trường hợp mới.

Cách này thay thế được **Visitor pattern**, vốn cồng kềnh (mỗi kiểu con phải có method `accept`, mỗi thao tác cần một class visitor).

> 💡 **Liên hệ .NET**: C# có pattern matching từ C# 7 (`is T t`), switch expression `=>` từ C# 8, positional pattern `Point(var x, var y)`, và còn có **property pattern** `{ X: 0 }`, **list pattern** mà Java chưa có. Nhưng C# **không có** kiểm tra exhaustive cho class hierarchy (chỉ cảnh báo với enum), còn Java có nhờ sealed. Đây là điểm Java mạnh hơn.

**Khi phỏng vấn, trả lời gọn như sau:** *"Java 16 có pattern matching cho instanceof, gộp kiểm tra kiểu và khai báo biến, phạm vi theo flow scoping. Java 21 có pattern matching cho switch với case theo kiểu, guard `when`, `case null`, kiểm tra dominance và exhaustiveness, cùng record pattern để mở record lồng nhau. Kết hợp với record và sealed, ta có data-oriented programming: compiler kiểm tra đủ mọi trường hợp, thay được Visitor pattern."*

---

## Phần 11: Records, sealed (nhắc lại ngắn)

Chi tiết ở file `01-oop-va-ngon-ngu-co-ban.md` (Phần 9, 10).

- **Record** (Java 16): class chở dữ liệu bất biến; compiler sinh constructor, accessor, `equals`/`hashCode`/`toString`; compact constructor để validate; không extends được class khác. Dùng cho DTO, value object, key của map, và kết quả trung gian trong stream (dưới dạng **local record**).
- **Sealed** (Java 17): giới hạn tập class con bằng `permits`; class con phải là `final`/`sealed`/`non-sealed`; cho phép switch exhaustive.

**Local record** là record khai báo **bên trong một method**, chỉ dùng trong method đó. Rất tiện để đặt tên cho kết quả trung gian của stream, thay cho `Map.Entry` hay mảng `Object[]` khó đọc:

```java
List<String> topCustomers(List<Order> orders) {
    record CustomerTotal(String customer, BigDecimal total) {}   // chỉ tồn tại trong method này
    return orders.stream()
            .collect(Collectors.groupingBy(Order::customer,
                     Collectors.reducing(BigDecimal.ZERO, Order::amount, BigDecimal::add)))
            .entrySet().stream()
            .map(e -> new CustomerTotal(e.getKey(), e.getValue())) // đặt tên rõ ràng thay vì getKey/getValue
            .sorted(Comparator.comparing(CustomerTotal::total).reversed())
            .limit(10)
            .map(CustomerTotal::customer)
            .toList();
}
```

**Khi phỏng vấn, trả lời gọn như sau:** *"Record từ Java 16 là class chở dữ liệu bất biến, compiler sinh constructor, accessor, equals, hashCode, toString. Sealed từ Java 17 giới hạn class con bằng permits để switch kiểm tra exhaustive. Tôi hay dùng local record để đặt tên cho kết quả trung gian trong stream."*

---

## Phần 12: Virtual threads (giới thiệu)

> Chi tiết (cơ chế carrier thread, pinning, so sánh với reactive, cấu hình Spring Boot) xem ở phần Concurrency.

### 12.1 Bài toán: thread quá đắt cho kiểu "mỗi request một thread"

Mô hình **thread-per-request** (mỗi request được một thread xử lý từ đầu tới cuối) rất dễ viết và dễ debug. Nhưng mỗi **platform thread** (thread truyền thống của Java) ánh xạ 1-1 với một thread của hệ điều hành, tốn khoảng 1MB stack và chi phí tạo đắt. Một server thường chỉ chịu được vài nghìn thread. Trong khi đó, phần lớn thời gian của một request là **chờ** (chờ DB, chờ HTTP gọi service khác), và trong lúc chờ, thread OS đó bị chiếm không làm gì.

Trước đây, cách giải quyết là lập trình **reactive/non-blocking** (WebFlux), hiệu quả nhưng code khó viết, khó đọc, khó debug.

### 12.2 Ý tưởng

**Virtual thread** (Java 21, JEP 444, thuộc Project Loom) là *thread nhẹ do JVM quản lý*, không ánh xạ 1-1 với thread OS. Nhiều virtual thread chạy luân phiên trên một số ít thread OS gọi là **carrier thread** (do một `ForkJoinPool` riêng quản lý). Cơ chế then chốt:

1. Virtual thread chạy code của bạn trên một carrier thread.
2. Khi gặp thao tác blocking I/O (đọc socket, query DB...), JVM **unmount** virtual thread: cất stack của nó lên heap, giải phóng carrier.
3. Carrier rảnh tay chạy một virtual thread khác.
4. Khi I/O xong, virtual thread được **mount** lại lên một carrier nào đó và chạy tiếp như chưa có gì xảy ra.

Kết quả: bạn viết code blocking tuần tự bình thường, nhưng có thể chạy **hàng triệu** virtual thread đồng thời.

> 💡 **Hình dung đời thường**: platform thread giống mỗi khách hàng được một nhân viên ngân hàng phục vụ riêng; khi khách đi photo giấy tờ, nhân viên ngồi chờ. Virtual thread giống nhân viên ghi số phiếu cho khách đi photo, phục vụ khách khác trong lúc đó, khách quay lại thì nhân viên nào rảnh tiếp tục hồ sơ.

| | Platform thread | Virtual thread |
|---|---|---|
| Ánh xạ | 1-1 với thread OS | M-N: nhiều virtual thread chạy trên ít **carrier thread** (ForkJoinPool riêng) |
| Chi phí tạo | Đắt (stack khoảng 1MB mặc định, syscall) | Rẻ (stack nằm trên heap, tăng giảm động) |
| Số lượng | Hàng nghìn | Hàng triệu |
| Khi blocking I/O | Chiếm thread OS trong lúc chờ | **Unmount** khỏi carrier, carrier chạy virtual thread khác |
| Pool | Nên dùng pool | **Không pool**, tạo mới cho mỗi task |
| Phù hợp | CPU-bound | I/O-bound, nhiều tác vụ chờ đồng thời (thread-per-request) |

```java
// Tạo virtual thread
Thread vt = Thread.ofVirtual().name("worker").start(() -> System.out.println("hello"));
Thread.startVirtualThread(() -> doWork());

// Executor tạo một virtual thread MỚI cho mỗi task
try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
    List<Future<String>> futures = urls.stream()
            .map(url -> executor.submit(() -> httpGet(url))) // code blocking viết tuần tự, vẫn scale
            .toList();
    for (var f : futures) System.out.println(f.get());
} // close() chờ mọi task hoàn thành
```

### 12.3 Lưu ý chính

1. **Không làm code CPU-bound nhanh hơn.** Số CPU không đổi; lợi ích là **throughput** cho tác vụ chờ I/O.
2. **Pinning** (Java 21): virtual thread bị "ghim" vào carrier, không unmount được, khi blocking **bên trong `synchronized` block** hoặc trong native call. Carrier bị chiếm như platform thread, mất lợi ích. Java 21 khuyên dùng `ReentrantLock` thay `synchronized` ở đoạn có I/O. **Java 24 (JEP 491)** đã loại bỏ pinning do `synchronized`.
3. **Cẩn thận `ThreadLocal`** với hàng triệu thread: mỗi thread một bản, tốn bộ nhớ. Scoped Values (preview) là hướng thay thế.
4. **Giới hạn tài nguyên hạ nguồn bằng `Semaphore`**, không bằng pool thread. Một triệu virtual thread cùng gọi DB sẽ làm cạn connection pool; hãy dùng `Semaphore` để giới hạn số lời gọi đồng thời.
5. **Spring Boot 3.2+**: bật `spring.threads.virtual.enabled=true` để Tomcat, `@Async`, scheduler dùng virtual threads.

> 💡 **Liên hệ .NET**: .NET giải quyết cùng bài toán bằng `async/await`, một mô hình "stackless coroutine": mọi hàm trên đường gọi phải đánh dấu `async` và trả `Task`, lan khắp code (gọi là "function coloring", tô màu hàm). Virtual thread giữ code **đồng bộ bình thường**; JVM tự lo việc nhường carrier khi block. Bạn không cần đổi signature method nào.

**Khi phỏng vấn, trả lời gọn như sau:** *"Virtual thread của Java 21 là thread nhẹ do JVM quản lý, nhiều virtual thread chạy trên ít carrier thread; khi blocking I/O nó unmount khỏi carrier để carrier chạy việc khác, nên có thể tạo hàng triệu thread và viết code blocking tuần tự mà vẫn scale. Nó không làm CPU-bound nhanh hơn, không nên pool, giới hạn tài nguyên hạ nguồn bằng Semaphore. Ở Java 21 blocking trong synchronized gây pinning, Java 24 đã khắc phục. Khác async/await của C#, không cần tô màu hàm."*

---

## Phần 13: Sequenced collections và các API nhỏ đáng nhớ

### 13.1 Sequenced collections (Java 21, JEP 431)

Như đã nói ở file 02 (Phần 1.2), trước Java 21 mỗi collection có thứ tự lại có một cách riêng để lấy phần tử đầu/cuối. Java 21 thống nhất bằng interface mới:

```java
interface SequencedCollection<E> extends Collection<E> {
    SequencedCollection<E> reversed();   // view đảo ngược, không copy
    void addFirst(E e); void addLast(E e);
    E getFirst(); E getLast();
    E removeFirst(); E removeLast();
}
// SequencedSet, SequencedMap (firstEntry, lastEntry, pollFirstEntry, putFirst, putLast, sequencedKeySet...)
```

`List`, `Deque`, `LinkedHashSet`, `SortedSet` là `SequencedCollection`; `LinkedHashMap`, `SortedMap` là `SequencedMap`. Thao tác nào không hỗ trợ thì ném `UnsupportedOperationException`, ví dụ `addFirst` trên `List.of(...)` (immutable), hoặc trên `SortedSet` (vị trí do thứ tự sắp xếp quyết định, không chèn đầu tùy ý được).

> ⚠️ **Bẫy tương thích khi nâng lên JDK 21**: class tự viết implement `List` mà đã có sẵn method `getFirst()` trả về kiểu khác, hoặc code Kotlin đang dùng extension function `getFirst()`, có thể đổi hành vi hoặc không biên dịch được nữa.

### 13.2 API nhỏ theo phiên bản

Những API này hay xuất hiện trong câu hỏi "phiên bản X có gì mới":

```java
// Java 9
List.of(1, 2); Set.of("a"); Map.of("k", 1);          // factory tạo collection bất biến
Stream.ofNullable(x); stream.takeWhile(...); stream.dropWhile(...);
Optional.ifPresentOrElse / or / stream
inputStream.transferTo(out);
ProcessHandle.current().pid();

// Java 10
List.copyOf(c); Collectors.toUnmodifiableList(); Optional.orElseThrow();

// Java 11
"  ".isBlank(); s.strip(); s.lines(); s.repeat(3);
Files.readString(path); Files.writeString(path, s);
Predicate.not(String::isBlank);
HttpClient (java.net.http): chuẩn hóa, hỗ trợ HTTP/2 và async
collection.toArray(String[]::new);

// Java 12
Collectors.teeing(...); s.indent(2); s.transform(f);
NumberFormat.getCompactNumberInstance(); // "1K"

// Java 14
Helpful NullPointerExceptions (bật mặc định từ 15)

// Java 15
"...%s".formatted(x); s.stripIndent();

// Java 16
stream.toList(); stream.mapMulti(...);

// Java 17
RandomGenerator API (JEP 356); HexFormat

// Java 19
HashMap.newHashMap(n);

// Java 21
String.indexOf(ch, begin, end); StringBuilder.repeat(...); Character.isEmoji(...);
Math.clamp(value, min, max);
```

**Khi phỏng vấn, trả lời gọn như sau:** *"Java 21 thêm SequencedCollection, SequencedSet, SequencedMap với getFirst, getLast, addFirst, reversed thống nhất cho List, Deque, LinkedHashSet, SortedSet, LinkedHashMap; thao tác không hỗ trợ thì ném UnsupportedOperationException. Ngoài ra tôi nhớ vài API nhỏ theo phiên bản như List.of ở 9, List.copyOf ở 10, String API và HttpClient ở 11, Stream.toList ở 16, HashMap.newHashMap ở 19."*

---

## Phần 14: Tổng hợp thay đổi theo từng LTS

**LTS** (Long-Term Support) là các phiên bản được hỗ trợ dài hạn, thường là phiên bản doanh nghiệp dùng trên production. Từ Java 9 (2017), Java phát hành **mỗi 6 tháng một bản**; các bản LTS là **8, 11, 17, 21** (và **25**, tháng 9/2025). Từ Java 17, Oracle đặt nhịp LTS **mỗi 2 năm**.

Khi bị hỏi "Java X có gì mới", hãy trả lời theo nhóm: tính năng ngôn ngữ, API, JVM/GC, và **những thứ bị gỡ bỏ** (phần cuối hay bị bỏ quên nhưng rất quan trọng khi nâng cấp).

### Java 8 (3/2014): bước ngoặt lớn

- Lambda, functional interface, method reference.
- Stream API.
- Default và static method trong interface.
- `Optional`.
- `java.time` (JSR-310).
- `CompletableFuture`, `ConcurrentHashMap` mới (bỏ segment), `LongAdder`, `StampedLock`.
- **Metaspace thay thế PermGen** (metadata của class chuyển ra bộ nhớ native, hết lỗi `OutOfMemoryError: PermGen space`).
- Nashorn JavaScript engine (đã gỡ ở Java 15).
- `Base64`, `String.join`, annotation lặp lại và type annotation.

### Java 9–11 → LTS 11 (9/2018)

- **Java 9**: Module system (JPMS, Project Jigsaw), JShell (REPL), `List.of/Set.of/Map.of`, private method trong interface, bổ sung Stream API, `Process` API, **G1 trở thành GC mặc định**, Compact Strings, `invokedynamic` cho nối chuỗi, Reactive Streams (`Flow`), multi-release JAR.
- **Java 10**: `var`, `List.copyOf`, **container awareness** (JVM nhận đúng giới hạn CPU/memory của Docker; đã được backport về 8u191), Application Class-Data Sharing.
- **Java 11**: `HttpClient` chuẩn, String API mới (`isBlank`, `strip`, `lines`, `repeat`), `Files.readString`, chạy trực tiếp file nguồn `java Hello.java`, `var` trong lambda, **ZGC (experimental)**, Epsilon GC, Flight Recorder mở nguồn (JFR miễn phí trong OpenJDK), TLS 1.3, nest-based access.
- **Gỡ bỏ ở 11**: các module Java EE (JAX-WS, JAXB, JAF, CORBA, `javax.annotation`...), giờ phải thêm dependency riêng; JavaFX tách khỏi JDK; Java Web Start, applet.
- Oracle JDK 11 đổi sang license thương mại, nên cộng đồng chuyển sang các bản build OpenJDK (Temurin, Corretto, Zulu...).

### Java 12–17 → LTS 17 (9/2021)

- **12**: Switch expression (preview), Shenandoah (experimental), `Collectors.teeing`.
- **13**: Text blocks (preview).
- **14**: Switch expression chính thức, Helpful NPE, record (preview), pattern matching instanceof (preview), JFR event streaming.
- **15**: Text blocks chính thức, **ZGC và Shenandoah sẵn sàng cho production**, hidden classes, sealed (preview), gỡ Nashorn.
- **16**: Record và pattern matching instanceof chính thức, `Stream.toList()`, **strong encapsulation cho JDK internals mặc định** (JEP 396), chuyển mã nguồn sang GitHub, Unix domain socket channel.
- **17**: Sealed classes chính thức; **strongly encapsulate JDK internals** (JEP 403: bỏ hẳn tùy chọn `--illegal-access`; thư viện dùng reflection vào `sun.*` hay phần private của JDK phải được mở bằng `--add-opens`); pattern matching switch (preview); RandomGenerator API; hỗ trợ macOS AArch64; deprecate Security Manager để gỡ bỏ (JEP 411); gỡ RMI Activation; gỡ AOT/JIT Graal thử nghiệm.
- **Spring Boot 3 / Spring Framework 6 yêu cầu tối thiểu Java 17** và chuyển `javax.*` sang `jakarta.*`. Đây là lý do Java 17 trở thành baseline phổ biến.

### Java 18–21 → LTS 21 (9/2023)

- **18**: UTF-8 là charset mặc định (JEP 400: `Charset.defaultCharset()` là UTF-8 trên mọi OS), web server đơn giản `jwebserver`, `@snippet` trong Javadoc, deprecate finalization để gỡ bỏ (JEP 421).
- **19**: Virtual threads (preview), record pattern (preview), structured concurrency (incubator).
- **20**: Scoped values (incubator), các preview tiếp tục.
- **21**:
  - **Virtual threads** chính thức (JEP 444).
  - **Pattern matching for switch** chính thức (JEP 441).
  - **Record patterns** chính thức (JEP 440).
  - **Sequenced collections** (JEP 431).
  - **Generational ZGC** (JEP 439, bật bằng `-XX:+ZGenerational`; từ Java 23 chế độ generational là mặc định của ZGC).
  - Key Encapsulation Mechanism API; deprecate Windows 32-bit x86.
  - Preview: String templates (sau đó **bị rút lại** ở Java 23), unnamed patterns và variables, unnamed classes và instance main methods, structured concurrency, scoped values.
  - Cảnh báo khi agent được nạp động (JEP 451).

### Bảng tóm tắt nhanh để trả lời phỏng vấn

| Phiên bản | 3 điểm nổi bật nhất |
|---|---|
| 8 | Lambda/Stream, Optional, java.time |
| 11 | HttpClient, String API mới, `var` (có từ 10), gỡ các module Java EE |
| 17 | Record, sealed, text block/switch expression; baseline của Spring Boot 3 |
| 21 | Virtual threads, pattern matching switch + record pattern, sequenced collections |

### Những điều cần lưu ý khi nâng cấp 8 → 17/21

1. **JAXB và các module Java EE đã bị gỡ**: thêm dependency như `jakarta.xml.bind-api`.
2. **Thư viện dùng reflection sâu** (Lombok cũ, Mockito cũ, ByteBuddy cũ, Spring 4) sẽ lỗi do strong encapsulation: nâng phiên bản thư viện, hoặc tạm thời `--add-opens`.
3. **Spring Boot 2.x lên 3.x**: đổi `javax.*` sang `jakarta.*`, Hibernate 5 lên 6, cấu hình Spring Security kiểu mới.
4. **GC mặc định đổi** từ Parallel (Java 8) sang G1 (Java 9+): hành vi pause và throughput khác; cờ log GC đổi sang `-Xlog:gc*` (unified logging).
5. **Charset mặc định là UTF-8** (Java 18+): code đọc file không chỉ định charset có thể đổi hành vi, nhất là trên Windows.
6. Dùng **`jdeps`** để tìm các phụ thuộc vào internal API của JDK.

**Khi phỏng vấn, trả lời gọn như sau:** *"Java 8 là bước ngoặt với lambda, stream, Optional, java.time. Java 11 có HttpClient, String API mới và gỡ các module Java EE như JAXB. Java 17 có record, sealed, text block, switch expression, strong encapsulation JDK internals, và là baseline của Spring Boot 3 cùng việc chuyển sang jakarta. Java 21 có virtual threads, pattern matching cho switch, record pattern và sequenced collections. Khi nâng cấp tôi chú ý module bị gỡ, thư viện dùng reflection, GC mặc định đổi sang G1, và charset mặc định UTF-8."*

---

## Góc nhìn từ .NET

Bạn sẽ thấy nhiều tính năng Java 8–21 "quen quen" vì C# đã có từ trước. Những khác biệt cần chú ý nhất:

**1. Lambda và kiểu hàm.** C# có delegate là kiểu hàm thật; Java không có, lambda phải gắn vào một functional interface. Hai interface cùng chữ ký không gán qua lại được. Java cũng chỉ capture biến effectively final.

**2. Stream không phải LINQ-to-SQL.** Đây là bẫy nguy hiểm nhất: Stream luôn chạy trong bộ nhớ, không có `IQueryable` dịch sang SQL. Stream cũng chỉ dùng được một lần, khác `IEnumerable` duyệt lại được.

**3. Null.** C# có nullable reference types được compiler kiểm tra. Java chỉ có `Optional` (một class thư viện, chủ yếu cho kiểu trả về) và annotation `@Nullable` dựa vào công cụ bên ngoài.

**4. Concurrency.** C# dùng `async/await`, phải "tô màu" hàm. Java 21 dùng virtual threads, code vẫn đồng bộ bình thường. Đây là hai triết lý khác nhau cho cùng một bài toán scale I/O.

**5. Pattern matching.** C# phong phú hơn (property pattern, list pattern), nhưng Java có kiểm tra exhaustive cho sealed hierarchy mà C# không có.

| Java | C# / .NET | Ghi chú |
|---|---|---|
| Lambda `x -> x + 1` | `x => x + 1` | |
| Functional interface (`Function<T,R>`, `Supplier<T>`, `Consumer<T>`, `Predicate<T>`) | Delegate (`Func<T,TResult>`, `Action<T>`, `Predicate<T>`) | Java không có kiểu hàm; lambda phải có target là interface. Hai interface cùng chữ ký **không gán qua lại được** |
| Lambda capture biến effectively final | Closure capture chính biến | |
| Method reference `String::length` | Method group (chỉ dùng được cho method, ví dụ `list.Select(int.Parse)`); với property phải viết `x => x.Length` | |
| Stream API | LINQ | Xem bảng Phần 5.6 |
| Stream dùng một lần | `IEnumerable` duyệt nhiều lần | |
| Không có `IQueryable` | `IQueryable` + EF Core dịch sang SQL | |
| `Optional<T>` | `Nullable<T>` (value type), nullable reference type (`string?`) | C# NRT được kiểm tra lúc compile; Java không có (dùng annotation `@Nullable` của JSpecify/Spring) |
| `java.time.Instant` | `DateTimeOffset.UtcNow` / `DateTime.UtcNow` | |
| `LocalDate` / `LocalTime` | `DateOnly` / `TimeOnly` (.NET 6) | |
| `ZonedDateTime` | `DateTimeOffset` + `TimeZoneInfo` | .NET không có kiểu gộp sẵn quy tắc múi giờ (NodaTime có `ZonedDateTime`) |
| `Duration` / `Period` | `TimeSpan` / không có (NodaTime có `Period`) | |
| `Clock` (inject) | `TimeProvider` (.NET 8) | |
| `var` | `var` | Giống nhau |
| Text block `"""` | Raw string literal `"""` (C# 11) | |
| `"Hi %s".formatted(x)` | `$"Hi {x}"` (string interpolation) | Java chưa có string interpolation (String templates bị rút ở Java 23) |
| Switch expression `->` | Switch expression `=>` (C# 8) | |
| Pattern matching `instanceof T t` | `is T t` | |
| `case Point(int x, int y)` | Positional pattern `Point(var x, var y)` / property pattern `{ X: 0 }` | C# có property pattern, list pattern; Java chưa có |
| Guard `when` | Guard `when` | |
| Record | Record | |
| Sealed interface + switch exhaustive | Không có kiểm tra exhaustive cho class hierarchy (chỉ cảnh báo với enum) | Điểm Java mạnh hơn |
| Virtual threads | `async/await` + `Task` | Mô hình khác: Java không cần "tô màu" hàm async |
| `CompletableFuture` | `Task<T>` | Chi tiết ở phần concurrency |
| Parallel stream | PLINQ / `Parallel.ForEach` | |

---

## Câu hỏi phỏng vấn thường gặp

### Cơ bản

**Q1. Functional interface là gì? Kể tên vài cái trong JDK.**
<details><summary>Đáp án</summary>

Functional interface là interface có **đúng một method trừu tượng**, nhờ vậy dùng được làm đích cho lambda và method reference.

Giải thích: default method, static method và method public của `Object` khai báo lại không tính vào con số "một". `@FunctionalInterface` là tùy chọn, chỉ giúp compiler kiểm tra. Ví dụ: `Runnable`, `Callable`, `Comparator`, `Supplier`, `Consumer`, `Function`, `Predicate`, `BiFunction`, `UnaryOperator`. Xem Phần 2.

**Điểm cộng**: nhắc các biến thể primitive (`IntPredicate`, `ToIntFunction`...) để tránh boxing, và việc Java không có kiểu hàm như delegate của C#.

</details>

**Q2. Intermediate và terminal operation khác nhau thế nào?**
<details><summary>Đáp án</summary>

Intermediate operation (`filter`, `map`, `sorted`...) trả về Stream mới và **lazy**, không làm gì cho tới khi có terminal operation. Terminal operation (`collect`, `forEach`, `count`, `reduce`, `findFirst`) kích hoạt pipeline, cho ra kết quả hoặc side effect, rồi đóng stream.

Giải thích: pipeline không có terminal op thì không chạy gì. Khi chạy, từng phần tử đi qua cả chuỗi (xử lý theo chiều dọc), và các op short-circuit như `findFirst` có thể dừng sớm. Xem Phần 4.3.

**Điểm cộng**: kể ví dụ in log trong filter/map với `findFirst` để chứng minh xử lý theo chiều dọc; nhắc op stateful như `sorted` là "rào chắn" phải đọc hết đầu vào.

</details>

**Q3. `map` và `flatMap` khác nhau?**
<details><summary>Đáp án</summary>

`map` biến mỗi phần tử thành đúng một phần tử (`Function<T,R>`); `flatMap` biến mỗi phần tử thành một Stream (0..n phần tử) rồi nối phẳng tất cả lại (`Function<T, Stream<R>>`).

Giải thích: dùng `flatMap` cho danh sách lồng nhau (lấy mọi dòng hàng từ danh sách đơn hàng), hoặc với Optional để tránh `Optional<Optional<T>>`. Java 16 có `mapMulti` thay `flatMap` khi mỗi phần tử chỉ sinh vài phần tử. Xem Phần 4.5.

**Điểm cộng**: nhắc mẹo `flatMap(Optional::stream)` để lọc bỏ Optional rỗng.

</details>

**Q4. Có dùng lại một Stream nhiều lần được không?**
<details><summary>Đáp án</summary>

Không. Terminal operation thứ hai ném `IllegalStateException: stream has already been operated upon or closed`.

Giải thích: stream không lưu dữ liệu, nó là pipeline chạy một lần trên nguồn. Cần lặp lại thì tạo stream mới từ nguồn, hoặc giữ một `Supplier<Stream<T>>` để tạo stream mỗi khi cần. Đây là khác biệt với `IEnumerable` của C#, vốn duyệt lại được. Xem Phần 4.3.

**Điểm cộng**: chỉ ra rằng nếu cần dùng kết quả nhiều lần, hãy collect vào một list.

</details>

**Q5. `Optional.orElse` khác `orElseGet` thế nào?**
<details><summary>Đáp án</summary>

`orElse(value)` luôn tính đối số (eager), kể cả khi Optional có giá trị; `orElseGet(supplier)` chỉ gọi supplier khi Optional rỗng (lazy).

Giải thích: đối số của method luôn được tính trước khi gọi method, nên `orElse(createDefaultUser())` luôn chạy `createDefaultUser()`. Dùng `orElseGet` khi giá trị mặc định tốn kém hoặc có side effect (gọi DB, tạo object lớn). Xem Phần 7.2.

**Điểm cộng**: kể tình huống thật: `orElse(userRepository.save(new User()))` tạo user rác mỗi lần gọi.

</details>

**Q6. Vì sao `java.time` tốt hơn `Date`/`Calendar`?**
<details><summary>Đáp án</summary>

`java.time` immutable và thread-safe, API rõ ràng, tách bạch các khái niệm thời gian, hỗ trợ timezone/DST đúng.

Giải thích: `Date`/`Calendar` mutable, tháng bắt đầu từ 0, năm tính từ 1900, `SimpleDateFormat` không thread-safe. `java.time` có tháng bắt đầu từ 1, mỗi khái niệm một class (`Instant`, `LocalDate`, `ZonedDateTime`, `Duration`, `Period`), `DateTimeFormatter` thread-safe, độ chính xác nano giây. Xem Phần 8.

**Điểm cộng**: nhắc lỗi kinh điển `static final SimpleDateFormat` dùng chung giữa các thread.

</details>

**Q7. `var` có làm Java thành ngôn ngữ dynamic typing không?**
<details><summary>Đáp án</summary>

Không. `var` chỉ là suy luận kiểu lúc compile cho biến local; kiểu được chốt và bytecode giống hệt khai báo tường minh.

Giải thích: `var` không dùng được cho field, tham số, kiểu trả về; không dùng được với `null` hay lambda vì không có gì để suy ra kiểu. Xem Phần 9.1.

**Điểm cộng**: nhắc bẫy `var list = new ArrayList<>()` ra `ArrayList<Object>`.

</details>

**Q8. Switch expression khác switch statement cũ ở điểm nào?**
<details><summary>Đáp án</summary>

Switch expression trả về giá trị, nhãn `->` không fall-through và không cần `break`, cho nhiều nhãn trên một case, bắt buộc exhaustive, và dùng `yield` cho khối lệnh.

Giải thích: switch cũ dễ quên `break` và phải gán vào biến tạm. Java 21 còn thêm pattern theo kiểu, guard `when` và `case null`. Xem Phần 9.3.

**Điểm cộng**: nhắc compiler ngầm chèn `default` ném `MatchException` (Java 21) cho switch enum phủ đủ hằng, phòng enum được thêm hằng sau khi biên dịch.

</details>

**Q9. Method reference có mấy loại?**
<details><summary>Đáp án</summary>

Bốn loại: static (`Integer::parseInt`), bound instance (`obj::method`), unbound instance (`String::toUpperCase`, tham số đầu tiên là object nhận lời gọi), và constructor (`ArrayList::new`, `int[]::new`).

Giải thích: xem Phần 3.1. Khác biệt dễ nhầm nhất là bound và unbound: `System.out::println` gắn sẵn object `System.out`, còn `String::toUpperCase` để object là tham số.

**Điểm cộng**: nhắc bound reference đánh giá object ngay lúc tạo, nên object null gây NPE ngay.

</details>

**Q10. Text block là gì? Lợi ích?**
<details><summary>Đáp án</summary>

Text block là chuỗi nhiều dòng `"""..."""` (Java 15), tự loại bỏ thụt lề chung, chuẩn hóa xuống dòng thành `\n`, không cần escape `"`.

Giải thích: rất tiện cho SQL, JSON, HTML trong code và test. Có hai escape mới: `\` ở cuối dòng (nối dòng) và `\s` (giữ một khoảng trắng). Xem Phần 9.2.

**Điểm cộng**: nhắc Java chưa có string interpolation, phải dùng `.formatted(...)`; String templates đã bị rút ở Java 23.

</details>

### Trung cấp

**Q11. `Collectors.toMap` có những bẫy gì?**
<details><summary>Đáp án</summary>

Bốn bẫy: key trùng ném exception, value null gây NPE, không giữ thứ tự, và kiểu map không được đặc tả.

Giải thích:
1. Key trùng ném `IllegalStateException: Duplicate key`, phải truyền merge function.
2. Value null gây NPE (vì bên trong dùng `Map.merge`).
3. Mặc định không giữ thứ tự, muốn giữ thì truyền `LinkedHashMap::new`.
4. Kiểu map trả về không được đặc tả; đừng giả định là HashMap sửa được nếu không truyền supplier.

Xem Phần 5.3.

**Điểm cộng**: đề xuất `groupingBy` khi thực sự có nhiều value cho một key.

</details>

**Q12. `groupingBy` và `partitioningBy` khác nhau?**
<details><summary>Đáp án</summary>

`groupingBy` chia theo giá trị bất kỳ và chỉ có các key xuất hiện trong dữ liệu; `partitioningBy` chia đúng hai nhóm `true`/`false` và luôn có cả hai key.

Giải thích: `groupingBy(classifier)` trả `Map<K, List<T>>`; classifier trả null thì NPE. `partitioningBy(predicate)` trả `Map<Boolean, ...>`. Cả hai đều nhận downstream collector (`counting`, `mapping`, `summingInt`, `toSet`...). Xem Phần 5.1–5.2.

**Điểm cộng**: phân biệt `filtering` (downstream, giữ key có nhóm rỗng) với `filter` trước khi `groupingBy`.

</details>

**Q13. Khi nào nên dùng parallel stream? Có rủi ro gì?**
<details><summary>Đáp án</summary>

Chỉ khi dữ liệu lớn, tác vụ CPU-bound, các op stateless, nguồn dễ chia (ArrayList, mảng, range), không cần thứ tự, và đã đo thấy có lợi.

Giải thích rủi ro: dùng chung `ForkJoinPool.commonPool` nên blocking I/O làm nghẽn cả JVM; race condition với shared state; `reduce` sai nếu không kết hợp; chi phí gộp lớn; thứ tự không đảm bảo; mất ThreadLocal context. Trong ứng dụng web nhiều request đồng thời, thường không nên dùng. Xem Phần 6.

**Điểm cộng**: nhắc mô hình N×Q và việc phải đo bằng JMH.

</details>

**Q14. Optional nên dùng ở đâu, không nên dùng ở đâu?**
<details><summary>Đáp án</summary>

Nên dùng làm kiểu trả về của method có thể không có kết quả. Không nên dùng làm field, tham số method, bọc collection, và không bao giờ trả `null` từ method kiểu Optional.

Giải thích: field Optional không Serializable và tốn thêm object; tham số Optional làm caller phải bọc; `Optional<List>` thì nên trả list rỗng; gọi `get()` không kiểm tra cũng là anti-pattern. Xem bảng Phần 7.3.

**Điểm cộng**: dẫn lời Brian Goetz; nói về JSpecify/`@Nullable` cho các trường hợp còn lại; Spring Data hỗ trợ Optional làm kiểu trả về.

</details>

**Q15. `LocalDateTime` khác `ZonedDateTime`, `OffsetDateTime`, `Instant` thế nào? Lưu thời gian vào DB dùng kiểu nào?**
<details><summary>Đáp án</summary>

`LocalDateTime` không có timezone nên không xác định một thời điểm tuyệt đối; `ZonedDateTime` có ZoneId với quy tắc DST; `OffsetDateTime` có offset cố định; `Instant` là thời điểm UTC. Lưu thời điểm sự kiện vào DB bằng `Instant`/`OffsetDateTime` ở UTC.

Giải thích: dùng cột `timestamp with time zone`, hoặc `timestamp` với quy ước UTC kèm `hibernate.jdbc.time_zone=UTC`. `LocalDate` cho ngày thuần (ngày sinh). `LocalDateTime` chỉ cho giờ "theo lịch địa phương" (giờ hẹn lặp lại). Xem Phần 8.2 và 8.4.

**Điểm cộng**: nhắc vấn đề container thường chạy ở UTC còn máy dev ở +07:00, nên `LocalDateTime.now()` cho kết quả khác nhau.

</details>

**Q16. Pattern matching cho switch ở Java 21 có gì mới?**
<details><summary>Đáp án</summary>

Case theo kiểu (`case String s`), guard `when`, `case null`, record pattern lồng nhau, kiểm tra exhaustiveness với sealed hierarchy, và kiểm tra dominance cho thứ tự case.

Giải thích: ví dụ `case Rect(Point(var x, var y), ...)` mở record nhiều cấp. Với sealed hierarchy, phủ hết kiểu con thì không cần `default`, và thêm kiểu con mới sẽ báo lỗi compile. Cho phép thay Visitor pattern bằng switch. Xem Phần 10.2–10.4.

**Điểm cộng**: gọi tên phong cách data-oriented programming.

</details>

**Q17. Lambda được biên dịch như thế nào? Có tạo class mới mỗi lần không?**
<details><summary>Đáp án</summary>

javac đưa thân lambda vào một method private `lambda$xxx$N` và đặt lệnh `invokedynamic` tại chỗ tạo lambda; class implement interface được sinh lúc runtime ở lần chạy đầu, không phải mỗi lần.

Giải thích: lần đầu thực thi, bootstrap method `LambdaMetafactory.metafactory` sinh một class (hidden class từ Java 15) implement functional interface và trả về một `CallSite`. Lambda không capture gì thường dùng lại cùng một instance cho các lần sau; lambda có capture biến tạo instance mới mỗi lần (để giữ giá trị đã capture). Đây là chi tiết cài đặt, không được đặc tả, nên không được dựa vào identity của lambda.

**Điểm cộng**: so sánh với anonymous class, mỗi cái sinh một file `Outer$1.class` lúc compile và mỗi lần `new` tạo object mới.

</details>

**Q18. Viết code: đếm tần suất từ trong danh sách câu, lấy 3 từ xuất hiện nhiều nhất.**
<details><summary>Đáp án</summary>

```java
List<String> top3 = sentences.stream()
        .flatMap(s -> Arrays.stream(s.toLowerCase().split("\\W+"))) // tách câu thành từ
        .filter(w -> !w.isBlank())
        .collect(Collectors.groupingBy(Function.identity(), Collectors.counting())) // từ → số lần
        .entrySet().stream()
        .sorted(Map.Entry.<String, Long>comparingByValue().reversed()   // nhiều nhất trước
                .thenComparing(Map.Entry.comparingByKey()))             // hòa thì theo chữ cái
        .limit(3)
        .map(Map.Entry::getKey)
        .toList();
```

Giải thích: `flatMap` biến mỗi câu thành các từ; `groupingBy` + `counting` đếm tần suất; sau đó stream lại trên entry set để sort theo số lần giảm dần và lấy 3.

**Điểm cộng**: chú ý `Map.Entry.<String, Long>comparingByValue()` cần type witness khi nối `.reversed()` (compiler không suy được kiểu); với dữ liệu rất lớn có thể dùng PriorityQueue kích thước 3 thay vì sort toàn bộ.

</details>

**Q19. `Stream.toList()` và `Collectors.toList()` khác nhau thế nào?**
<details><summary>Đáp án</summary>

`Stream.toList()` (Java 16) trả list unmodifiable và cho phép null; `Collectors.toList()` không đặc tả khả năng sửa (thực tế là ArrayList sửa được).

Giải thích: đổi qua lại có thể gây `UnsupportedOperationException` nếu code phía sau sửa list. `Collectors.toUnmodifiableList()` thì unmodifiable và không cho null. Xem file 02, Phần 10.3.

**Điểm cộng**: khi refactor sang `.toList()`, rà các chỗ sửa kết quả trước.

</details>

**Q20. `Duration` và `Period` khác nhau thế nào?**
<details><summary>Đáp án</summary>

`Duration` đo bằng giây/nano (thời gian máy), cộng 1 ngày là đúng 24 giờ; `Period` đo bằng năm/tháng/ngày (thời gian lịch), cộng 1 ngày là giữ nguyên giờ đồng hồ sang ngày hôm sau.

Giải thích: hai cái cho kết quả khác nhau khi qua mốc DST hoặc khi cộng tháng có số ngày khác nhau. Dùng `Duration` cho timeout, `Period` cho tuổi, kỳ hạn hợp đồng. Xem Phần 8.3.

**Điểm cộng**: kể ví dụ New York 10/3/2024: cộng `Duration.ofDays(1)` ra 13:00, cộng `Period.ofDays(1)` ra 12:00.

</details>

### Senior

**Q21. Service gọi `repository.findAll().stream().filter(...)`. Bạn review sẽ nói gì?**
<details><summary>Đáp án</summary>

Đây là kéo toàn bộ bảng vào bộ nhớ rồi lọc bằng Java: tốn bộ nhớ, chậm, không scale, có thể gây OOM. Phải đẩy điều kiện lọc xuống DB.

Giải thích: Stream **không** phải `IQueryable`, không dịch sang SQL. Nên dùng Spring Data derived query, `@Query` JPQL, Specification/Criteria, hoặc Querydsl, kèm phân trang (`Pageable`) và projection chỉ lấy cột cần. Nếu thực sự cần xử lý tuần tự dữ liệu lớn: dùng `Stream<T>` trả từ repository (Spring Data hỗ trợ trong transaction read-only, phải đóng stream), hoặc batch/keyset pagination. Xem Phần 5.6.

**Điểm cộng**: chỉ ra đây là thói quen dễ mắc của người từ .NET quen với LINQ trên `IQueryable`.

</details>

**Q22. Một API dùng `parallelStream()` gọi HTTP sang service khác cho từng phần tử. Production bị chậm toàn hệ thống khi tải cao. Giải thích và đề xuất.**
<details><summary>Đáp án</summary>

Parallel stream chạy trên `ForkJoinPool.commonPool` (CPU trừ 1 thread) dùng chung toàn JVM; blocking HTTP chiếm hết thread của commonPool, nên mọi parallel stream và mọi `CompletableFuture.*Async` không chỉ định executor đều phải chờ.

Giải thích: ngoài ra, số thread ít nên throughput I/O cũng thấp. Đề xuất: dùng executor riêng có giới hạn (bulkhead) với `CompletableFuture.supplyAsync(task, executor)`; hoặc virtual threads Java 21 (`newVirtualThreadPerTaskExecutor`) kèm `Semaphore` giới hạn số lời gọi đồng thời tới hạ nguồn; hoặc WebClient non-blocking. Thêm timeout, retry, circuit breaker (Resilience4j), và cân nhắc API batch phía service kia. Xem Phần 6.3.

**Điểm cộng**: dùng thuật ngữ bulkhead và giải thích vì sao cần giới hạn concurrency ngay cả với virtual threads.

</details>

**Q23. Virtual threads có thay thế reactive programming (WebFlux) không?**
<details><summary>Đáp án</summary>

Phần lớn trường hợp "cần scale I/O-bound" thì có: virtual threads cho throughput tương đương với code imperative dễ đọc, dễ debug. Nhưng reactive vẫn có lợi thế ở một số bài toán.

Giải thích: virtual threads cho stack trace đầy đủ, dùng được JDBC và thư viện blocking. Reactive vẫn mạnh khi cần backpressure, streaming dữ liệu, kết hợp nhiều luồng sự kiện, hoặc khi hệ sinh thái đã reactive (R2DBC, RSocket). Lưu ý virtual threads không giải quyết giới hạn tài nguyên hạ nguồn (DB pool), có vấn đề pinning ở Java 21 với `synchronized`, và ThreadLocal nặng. Xem Phần 12.

**Điểm cộng**: đưa ra quan điểm cân bằng thay vì "cái này thay hoàn toàn cái kia".

</details>

**Q24. Bạn thiết kế mô hình kết quả thanh toán bằng Java 21 như thế nào?**
<details><summary>Đáp án</summary>

Dùng sealed interface liệt kê các trường hợp, mỗi trường hợp là một record, và xử lý bằng switch pattern matching.

```java
public sealed interface PaymentResult permits Approved, Declined, RequiresAction {}
public record Approved(String txId, java.time.Instant at) implements PaymentResult {}
public record Declined(String code, String reason) implements PaymentResult {}
public record RequiresAction(java.net.URI redirect) implements PaymentResult {}

String toMessage(PaymentResult r) {
    return switch (r) {
        case Approved(var tx, var at) -> "OK " + tx;
        case Declined(var code, var reason) when code.startsWith("FRAUD") -> "Blocked";
        case Declined d -> "Declined: " + d.reason();
        case RequiresAction(var uri) -> "Redirect to " + uri;
    };
}
```

Giải thích: compiler bắt buộc xử lý mọi trường hợp; thêm subtype mới thì lỗi compile ở mọi switch; dữ liệu bất biến; không cần Visitor. Khi serialize JSON đa hình với Jackson, dùng `@JsonTypeInfo` + `@JsonSubTypes`.

**Điểm cộng**: nhắc thứ tự case: `Declined ... when` phải đứng trước `Declined d` vì dominance.

</details>

**Q25. Những rủi ro khi nâng cấp ứng dụng từ Java 8 lên Java 21?**
<details><summary>Đáp án</summary>

Các module Java EE bị gỡ, strong encapsulation làm thư viện cũ dùng reflection bị lỗi, GC mặc định và cờ JVM thay đổi, charset mặc định thành UTF-8, và nhiều thư viện phải nâng phiên bản.

Giải thích chi tiết: JAXB, JAX-WS bị gỡ; thư viện cũ reflection vào internal sẽ gặp `InaccessibleObjectException`; GC mặc định đổi sang G1 và cờ GC log đổi sang `-Xlog`; một số cờ JVM bị gỡ (`-XX:MaxPermSize` đã vô nghĩa từ Java 8, CMS bị gỡ ở Java 14 nên `-XX:+UseConcMarkSweepGC` làm JVM không khởi động); Nashorn bị gỡ; Security Manager và `finalize` bị deprecate; cần nâng Lombok, Mockito, ByteBuddy, ASM, Spring, Hibernate. Kế hoạch: chạy `jdeps --jdk-internals`, nâng dần qua 11, 17 rồi 21, chạy test đầy đủ, theo dõi GC và latency sau khi đổi. Xem Phần 14.

**Điểm cộng**: trình bày dưới dạng kế hoạch có thứ tự, không chỉ liệt kê rủi ro.

</details>

**Q26. Viết Collector nhóm danh sách đơn hàng theo tháng, mỗi tháng lấy tổng tiền, kết quả sắp xếp theo tháng.**
<details><summary>Đáp án</summary>

```java
record Order(String id, java.time.LocalDate date, java.math.BigDecimal amount) {}

SortedMap<java.time.YearMonth, java.math.BigDecimal> totals = orders.stream()
        .collect(Collectors.groupingBy(
                o -> java.time.YearMonth.from(o.date()),       // khóa: tháng
                TreeMap::new,                                   // TreeMap để sắp xếp theo tháng
                Collectors.reducing(java.math.BigDecimal.ZERO, Order::amount, java.math.BigDecimal::add)));
```

Giải thích: `groupingBy` với ba tham số: classifier, map supplier, downstream. `reducing` cộng dồn `BigDecimal` với identity `ZERO`.

**Điểm cộng**: dùng `YearMonth` thay vì chuỗi "2024-05"; dùng `BigDecimal` cho tiền; và nhắc nếu dữ liệu nằm trong DB thì nên `GROUP BY` ngay ở SQL.

</details>

**Q27. Vì sao `Stream.peek` hoặc `map` có side effect là nguy hiểm?**
<details><summary>Đáp án</summary>

Vì stream lazy và được tối ưu: op có thể không chạy, chạy theo thứ tự không xác định, hoặc chạy trên thread khác, nên side effect trở nên khó đoán.

Giải thích: `count()` từ Java 9 có thể bỏ qua pipeline khi biết trước kích thước; short-circuit dừng sớm; khi parallel, thứ tự không xác định và code chạy trên worker thread. Đặc tả chỉ khuyến khích `peek` để debug. Side effect hợp lệ nên nằm ở terminal `forEach`, và tốt hơn là dùng collector. Xem Phần 4.4.

**Điểm cộng**: kể ví dụ `list.stream().peek(System.out::println).count()` không in gì.

</details>

**Q28. Tại sao Java có Optional nhưng vẫn có NPE khắp nơi? Có giải pháp nào ở mức hệ thống không?**
<details><summary>Đáp án</summary>

Vì Optional chỉ là một class thư viện, không bắt buộc; `null` vẫn là giá trị hợp lệ cho mọi reference. Giải pháp hệ thống là annotation nullness kết hợp công cụ phân tích tĩnh.

Giải thích: dùng annotation như JSpecify (Spring Framework 7 chuyển sang JSpecify; trước đó Spring dùng `@NonNullApi`/`@Nullable` riêng), kết hợp NullAway, Error Prone hoặc inspection của IntelliJ. Bổ sung: fail fast bằng `Objects.requireNonNull`; trả collection rỗng; validate trong compact constructor của record; Bean Validation `@NotNull` ở biên. Project Valhalla có đề xuất null-restricted types (`String!`) nhưng chưa có trong bản phát hành.

**Điểm cộng**: so sánh với nullable reference types của C#, được compiler kiểm tra.

</details>

---

## Bẫy thường gặp & câu hỏi follow-up

1. **Stream lazy.**
   - (a) Sai hay gặp: đoán pipeline chỉ có `filter`/`map` (không có terminal op) sẽ in log.
   - (b) Vì sao sai: intermediate op lazy, không chạy cho tới khi có terminal op.
   - (c) Đúng: không in gì cả.

2. **`toMap` với key trùng.**
   - (a) Sai hay gặp: nghĩ key sau ghi đè key trước.
   - (b) Vì sao sai: `toMap` không có merge function sẽ ném `IllegalStateException: Duplicate key`.
   - (c) Đúng: follow-up "sửa thế nào?" thì truyền merge function, hoặc dùng `groupingBy`.

3. **`orElse(expensiveCall())`.**
   - (a) Sai hay gặp: nghĩ `expensiveCall()` chỉ chạy khi Optional rỗng.
   - (b) Vì sao sai: đối số luôn được tính trước khi gọi method.
   - (c) Đúng: dùng `orElseGet(() -> expensiveCall())`.

4. **`Optional.of(null)`.**
   - (a) Sai hay gặp: nghĩ nó trả Optional rỗng.
   - (b) Vì sao sai: `of` yêu cầu giá trị khác null.
   - (c) Đúng: ném NPE; dùng `ofNullable`.

5. **`parallelStream().forEach(list::add)` với ArrayList.**
   - (a) Sai hay gặp: nghĩ chỉ là thứ tự lộn xộn.
   - (b) Vì sao sai: ArrayList không thread-safe, nhiều thread add cùng lúc gây mất phần tử hoặc exception.
   - (c) Đúng: để collector gom (`.toList()`).

6. **`sorted()` trên stream vô hạn.**
   - (a) Sai hay gặp: viết `Stream.iterate(...).sorted().limit(10)`.
   - (b) Vì sao sai: `sorted` phải đọc hết đầu vào trước khi phát phần tử đầu tiên.
   - (c) Đúng: treo hoặc OOM; đặt `limit` trước `sorted`.

7. **`Stream.iterate(1, x -> x + 1).filter(x -> x < 10).forEach(...)`.**
   - (a) Sai hay gặp: nghĩ nó in 1 tới 9 rồi dừng.
   - (b) Vì sao sai: `filter` không short-circuit; stream vô hạn tiếp tục chạy mãi sau 9.
   - (c) Đúng: không bao giờ dừng; dùng `takeWhile(x -> x < 10)` hoặc `limit`.

8. **`LocalDateTime.now()` trên server.**
   - (a) Sai hay gặp: dùng để lưu thời điểm sự kiện.
   - (b) Vì sao sai: kết quả phụ thuộc timezone mặc định của JVM; container thường là UTC, máy dev là +07:00.
   - (c) Đúng: dùng `Instant.now(clock)` và lưu UTC.

9. **`SimpleDateFormat` static.**
   - (a) Sai hay gặp: khai báo `static final SimpleDateFormat` dùng chung.
   - (b) Vì sao sai: không thread-safe, parse sai ngẫu nhiên dưới tải.
   - (c) Đúng: dùng `DateTimeFormatter`, immutable và thread-safe.

10. **`var list = new ArrayList<>()`.**
    - (a) Sai hay gặp: nghĩ compiler suy ra kiểu từ cách dùng phía sau.
    - (b) Vì sao sai: compiler chỉ nhìn vế phải, diamond không có thông tin.
    - (c) Đúng: ra `ArrayList<Object>`; ghi rõ `new ArrayList<String>()`.

11. **Switch pattern sai thứ tự.**
    - (a) Sai hay gặp: đặt `case Integer i` trước `case Integer i when i > 100`.
    - (b) Vì sao sai: case tổng quát "nuốt" case cụ thể, case sau không bao giờ chạy.
    - (c) Đúng: compiler báo lỗi dominance; đặt case cụ thể trước.

12. **Virtual thread làm code CPU-bound nhanh hơn?**
    - (a) Sai hay gặp: "có, vì tạo được nhiều thread hơn".
    - (b) Vì sao sai: số CPU không đổi; virtual thread chỉ giúp khi thread phải chờ.
    - (c) Đúng: không; lợi ích là throughput cho tác vụ I/O-bound.

13. **Pool virtual threads?**
    - (a) Sai hay gặp: tạo fixed pool virtual thread như platform thread.
    - (b) Vì sao sai: virtual thread rẻ, pool chỉ làm mất lợi ích.
    - (c) Đúng: tạo mới cho mỗi task; giới hạn tài nguyên bằng `Semaphore`.

14. **`synchronized` + I/O trong virtual thread (Java 21).**
    - (a) Sai hay gặp: nghĩ virtual thread luôn unmount khi blocking.
    - (b) Vì sao sai: ở Java 21, blocking trong `synchronized` gây pinning.
    - (c) Đúng: dùng `ReentrantLock` ở Java 21; follow-up "Java 24 thì sao?" thì trả lời JEP 491 đã bỏ pinning do `synchronized`.

15. **`Collectors.groupingBy` với classifier trả null.**
    - (a) Sai hay gặp: nghĩ sẽ có một nhóm key `null`.
    - (b) Vì sao sai: `groupingBy` cấm key null.
    - (c) Đúng: ném NPE; thay null bằng giá trị mặc định trong classifier.

16. **"Java 11 có gì mới?"**
    - (a) Sai hay gặp: chỉ kể `var`.
    - (b) Vì sao sai: `var` là của Java 10.
    - (c) Đúng: kể HttpClient, String API mới, `Files.readString`, chạy file nguồn trực tiếp, ZGC thử nghiệm, và việc gỡ các module Java EE.

---

## Bài tập thực hành

1. **Stream laziness**: viết pipeline có `peek` in log ở mỗi bước, thử với `findFirst`, `sorted`, `count` để quan sát thứ tự thực thi và short-circuit; giải thích vì sao `count()` có thể không gọi `peek`.
2. **Collectors**: với danh sách `Employee(name, dept, salary, joinDate)`, viết: (a) lương trung bình theo phòng, (b) nhân viên lương cao nhất mỗi phòng (không dùng Optional), (c) map dept → danh sách tên đã sắp xếp, (d) phân chia nhân viên vào trước/sau 2020, (e) min và max lương bằng `teeing`.
3. **Parallel stream benchmark**: dùng JMH so sánh tuần tự và song song cho phép tính tổng bình phương 10 triệu số trên `ArrayList`, `LinkedList` và `IntStream.range`. Giải thích kết quả theo khả năng chia của Spliterator.
4. **java.time**: viết hàm tính số ngày làm việc (bỏ T7, CN và danh sách ngày lễ) giữa hai `LocalDate`; viết test dùng `Clock.fixed`. Thử cộng `Duration.ofDays(1)` và `Period.ofDays(1)` qua mốc DST ở `America/New_York`.
5. **Data-oriented programming**: mô hình hóa biểu thức số học `Expr = Num | Add | Mul | Neg` bằng sealed interface + record; viết `eval` và `simplify` bằng switch pattern matching với record pattern lồng nhau.
6. **Virtual threads**: viết chương trình gửi 10.000 tác vụ `Thread.sleep(1000)` bằng (a) fixed thread pool 200, (b) `newVirtualThreadPerTaskExecutor`; đo thời gian. Thêm `synchronized` quanh `sleep` và chạy với `-Djdk.tracePinnedThreads=full` (Java 21) để quan sát pinning.

---

## Tài liệu tham khảo

- Java SE 21 API (`java.util.stream`, `java.time`, `java.util.function`): https://docs.oracle.com/en/java/javase/21/docs/api/
- Dev.java – Learn Java (Lambda, Stream, Records, Pattern matching): https://dev.java/learn/
- OpenJDK JEP Index (JEP 286, 361, 378, 394, 395, 409, 431, 440, 441, 444...): https://openjdk.org/jeps/0
- OpenJDK project pages (Amber, Loom, Valhalla): https://openjdk.org/
- Joshua Bloch – *Effective Java*, 3rd Edition (chương 7 Lambdas and Streams, Item 55 Optional)
- Raoul-Gabriel Urma, Mario Fusco, Alan Mycroft – *Modern Java in Action*
- Spring Boot Reference (virtual threads): https://docs.spring.io/spring-boot/
