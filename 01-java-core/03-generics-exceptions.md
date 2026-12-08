# 03. Generics và Exceptions

> Mức độ ưu tiên: ⭐⭐⭐ (rất hay hỏi) — Thời gian ôn đề xuất: 5–6 giờ

## Mục lục

- [Checklist kiến thức cần nắm](#checklist-kiến-thức-cần-nắm)
- [Phần 1: Generics cơ bản](#phần-1-generics-cơ-bản)
- [Phần 2: Type erasure](#phần-2-type-erasure)
- [Phần 3: Bounded types và generic method](#phần-3-bounded-types-và-generic-method)
- [Phần 4: Wildcard và PECS](#phần-4-wildcard-và-pecs)
- [Phần 5: Raw types, heap pollution, các giới hạn của generics](#phần-5-raw-types-heap-pollution-các-giới-hạn-của-generics)
- [Phần 6: Exception hierarchy](#phần-6-exception-hierarchy)
- [Phần 7: Checked vs unchecked](#phần-7-checked-vs-unchecked)
- [Phần 8: try-catch-finally và các bẫy của finally](#phần-8-try-catch-finally-và-các-bẫy-của-finally)
- [Phần 9: try-with-resources và suppressed exception](#phần-9-try-with-resources-và-suppressed-exception)
- [Phần 10: Custom exception và exception chaining](#phần-10-custom-exception-và-exception-chaining)
- [Phần 11: Best practices xử lý exception](#phần-11-best-practices-xử-lý-exception)
- [Phần 12: Exception trong Spring (liên hệ)](#phần-12-exception-trong-spring-liên-hệ)
- [Góc nhìn từ .NET](#góc-nhìn-từ-net)
- [Câu hỏi phỏng vấn thường gặp](#câu-hỏi-phỏng-vấn-thường-gặp)
- [Bẫy thường gặp & câu hỏi follow-up](#bẫy-thường-gặp--câu-hỏi-follow-up)
- [Bài tập thực hành](#bài-tập-thực-hành)
- [Tài liệu tham khảo](#tài-liệu-tham-khảo)

## Checklist kiến thức cần nắm

- [ ] Giải thích được generics mang lại gì: kiểm tra kiểu ngay lúc compile và bỏ được việc cast thủ công.
- [ ] Giải thích được type erasure: compiler xóa type argument, thay bằng bound, chèn cast, sinh bridge method; và nêu được các hệ quả.
- [ ] Kể được những gì KHÔNG làm được do erasure: `new T()`, `new T[]`, `instanceof List<String>`, overload `f(List<String>)` cùng `f(List<Integer>)`, static field kiểu `T`.
- [ ] Viết được generic class, generic interface, generic method; hiểu type inference và diamond `<>`.
- [ ] Đọc hiểu được bounded type như `<T extends Comparable<? super T>>` và multiple bounds `<T extends A & B>`.
- [ ] Giải thích được vì sao generic là invariant: `List<Integer>` không phải `List<Number>`.
- [ ] Dùng đúng wildcard `?`, `? extends T` (tham số để đọc ra), `? super T` (tham số để ghi vào) theo quy tắc PECS.
- [ ] Giải thích được raw type nguy hiểm thế nào, heap pollution là gì, và `@SafeVarargs` cam kết điều gì.
- [ ] Biết cách lấy type argument lúc runtime bằng super type token (`TypeReference` của Jackson, `ParameterizedTypeReference` của Spring).
- [ ] Vẽ được cây `Throwable` → `Error` / `Exception` → `RuntimeException`.
- [ ] Phân biệt được checked và unchecked exception, nêu được tranh cãi và xu hướng hiện đại.
- [ ] Biết `finally` gần như luôn chạy (trừ vài trường hợp đặc biệt), và `return` trong `finally` nuốt exception.
- [ ] Nắm try-with-resources: thứ tự đóng, suppressed exception, khác biệt `AutoCloseable` và `Closeable`.
- [ ] Dùng được multi-catch và hiểu precise rethrow.
- [ ] Thiết kế được custom exception: khi nào checked/unchecked, luôn giữ cause, không làm mất stack trace.
- [ ] Nắm các best practice: không nuốt exception, không log rồi ném lại, fail fast, chỉ dùng exception cho tình huống ngoại lệ.
- [ ] Biết chi phí tạo exception nằm ở `fillInStackTrace` và khi nào nên tắt stack trace.
- [ ] Giải thích được quan hệ giữa exception và rollback của `@Transactional` (checked exception mặc định không rollback).

---

## Phần 1: Generics cơ bản

### 1.1 Bài toán: collection chứa "gì cũng được"

Trước Java 5, collection chỉ biết chứa `Object`. Không có gì ngăn bạn bỏ nhầm kiểu vào, và lỗi chỉ lộ ra khi lấy ra dùng:

```java
// Trước Java 5
List list = new ArrayList();
list.add("hello");
list.add(42);                     // không ai ngăn
String s = (String) list.get(1);  // ClassCastException lúc runtime
```

Lỗi `ClassCastException` xảy ra ở dòng **lấy ra**, có thể cách dòng **bỏ vào** hàng nghìn dòng code, ở một class khác, do một người khác viết. Rất khó lần ra nguyên nhân.

### 1.2 Ý tưởng

**Generics** (Java 5) cho phép *tham số hóa kiểu*: bạn khai báo "đây là list chứa `String`", và compiler kiểm tra mọi chỗ dùng list đó ngay **lúc compile**.

```java
List<String> names = new ArrayList<>(); // <> là "diamond operator" (Java 7): compiler tự suy ra <String>
names.add("hello");
// names.add(42);                 // LỖI COMPILE: phát hiện ngay tại chỗ sai
String first = names.get(0);      // không cần cast
```

Lợi ích: lỗi kiểu được phát hiện sớm và đúng chỗ; không cần cast thủ công; code tái sử dụng được cho nhiều kiểu; và API tự mô tả (`Map<UserId, User>` nói rõ hơn nhiều so với `Map`).

### 1.3 Generic class và interface

**Type parameter** là *tên đại diện cho một kiểu sẽ được chỉ định sau*, như `T` trong `Box<T>`. Khi dùng, bạn thay nó bằng một **type argument** cụ thể, như `Box<String>`.

```java
public class Box<T> {
    private T value;
    public Box(T value) { this.value = value; }
    public T get() { return value; }

    // Generic method bên trong generic class: R là type parameter riêng của method
    public <R> Box<R> map(java.util.function.Function<? super T, ? extends R> fn) {
        return new Box<>(fn.apply(value));
    }
}

public interface Repository<T, ID> {
    java.util.Optional<T> findById(ID id);
    T save(T entity);
}
```

Quy ước đặt tên type parameter (một chữ cái in hoa): `T` (type), `E` (element), `K`/`V` (key/value), `R` (result), `N` (number), `S`, `U` (kiểu thứ hai, thứ ba).

### 1.4 Generic method và type inference

Một method cũng có thể có type parameter riêng, khai báo **trước kiểu trả về**:

```java
public final class Utils {
    private Utils() {}

    // <T> đứng trước kiểu trả về T: khai báo T là type parameter của method này
    public static <T> T firstOrDefault(java.util.List<T> list, T defaultValue) {
        return list.isEmpty() ? defaultValue : list.get(0);
    }
}

String s = Utils.firstOrDefault(List.of("a"), "x");         // compiler suy ra T = String
Integer i = Utils.<Integer>firstOrDefault(List.of(), 0);     // chỉ định tường minh (hiếm khi cần)
```

**Type inference** (suy luận kiểu) là việc compiler tự tìm ra type argument từ đối số. Java 8 cải thiện thêm **target typing**: suy kiểu từ **kiểu đích** mà kết quả được gán vào, ví dụ `List<String> l = Collections.emptyList();` suy ra `T = String` từ vế trái.

> ⚠️ Cẩn thận với `var` (Java 10): `var list = new ArrayList<>();` không có thông tin kiểu ở cả hai vế, nên compiler suy ra `ArrayList<Object>`. Khi dùng `var` với diamond, hãy ghi rõ type argument: `var list = new ArrayList<String>();`.

### 1.5 Invariance: `List<Integer>` không phải `List<Number>`

`Integer` là kiểu con của `Number`. Nhiều người nghĩ vậy thì `List<Integer>` cũng là kiểu con của `List<Number>`. **Không phải.** Generic trong Java là **invariant** (bất biến về kiểu): `List<A>` và `List<B>` không có quan hệ cha-con, dù A và B có.

```java
List<Integer> ints = new ArrayList<>();
// List<Number> nums = ints;   // LỖI COMPILE
```

Vì sao Java cấm? Giả sử được phép:
1. `List<Number> nums = ints;` thì `nums` và `ints` cùng trỏ tới **một** list.
2. `nums.add(3.14);` hợp lệ, vì `Double` là `Number`.
3. Giờ `ints`, một list được khai báo chỉ chứa `Integer`, lại chứa một `Double`. `Integer x = ints.get(0);` sẽ nổ `ClassCastException`.

Toàn bộ ý nghĩa của generics (an toàn kiểu) bị phá. Nên compiler chặn ngay từ bước 1.

So sánh với **mảng**, vốn là **covariant** (`Integer[]` là kiểu con của `Number[]`):

```java
Integer[] intArr = new Integer[1];
Number[] numArr = intArr;      // OK: mảng covariant
numArr[0] = 3.14;              // compile OK, nhưng runtime ném ArrayStoreException
```

Mảng cho phép bước gán, nhưng phải trả giá bằng một kiểm tra **lúc runtime** mỗi lần ghi. Generics chọn cách an toàn hơn: chặn từ lúc compile. Khi thật sự cần tính "covariant" cho generics (ví dụ một method nhận được cả `List<Integer>` lẫn `List<Double>`), bạn dùng wildcard `List<? extends Number>` (Phần 4).

**Khi phỏng vấn, trả lời gọn như sau:** *"Generics cho phép tham số hóa kiểu để compiler kiểm tra lúc compile thay vì để `ClassCastException` nổ lúc runtime, và bỏ được cast thủ công. Generic là invariant: `List<Integer>` không phải `List<Number>`, vì nếu cho phép thì có thể add Double vào list Integer. Mảng thì covariant nên phải kiểm tra runtime bằng `ArrayStoreException`. Cần linh hoạt thì dùng wildcard."*

---

## Phần 2: Type erasure

> 💡 **Liên hệ .NET**: đây là khác biệt lớn nhất giữa generics của Java và C#. Trong C#, CLR biết `List<int>` và `List<string>` là hai kiểu khác nhau lúc runtime (generics được **reify**, tức giữ nguyên thông tin kiểu). Trong Java, lúc runtime cả hai chỉ là `ArrayList`. Rất nhiều câu hỏi "vì sao Java không làm được X" đều có chung câu trả lời: **type erasure**.

### 2.1 Bài toán: thêm generics mà không phá code cũ

Khi generics ra đời ở Java 5 (2004), thế giới đã có hàng triệu dòng code và thư viện viết cho Java 1.4, dùng `List` không có type argument. Yêu cầu đặt ra: code mới dùng generics phải **chạy chung** được với code cũ, trên JVM gần như không đổi. Yêu cầu này gọi là **migration compatibility** (tương thích khi chuyển đổi).

### 2.2 Cơ chế: compiler kiểm tra rồi xóa

Java chọn cách cài đặt gọi là **type erasure** (xóa kiểu): *thông tin generic chỉ tồn tại lúc compile, compiler dùng nó để kiểm tra rồi xóa đi, bytecode giống hệt code không generic*. Compiler làm bốn việc:

1. **Kiểm tra kiểu** lúc compile như bình thường.
2. **Xóa** type parameter: thay `T` bằng **bound đầu tiên** của nó. Nếu không có bound thì là `Object`; nếu là `<T extends Comparable<T>>` thì là `Comparable`.
3. **Chèn cast** tại những chỗ lấy giá trị ra.
4. **Sinh bridge method** khi cần, để giữ đa hình (xem 2.3).

```java
// Code bạn viết
public class Box<T extends Comparable<T>> {
    private T value;
    public T get() { return value; }
}
String s = new Box<String>().get();

// Thứ compiler thực sự sinh ra (tương đương)
public class Box {
    private Comparable value;              // T được thay bằng bound đầu tiên
    public Comparable get() { return value; }
}
String s = (String) new Box().get();       // cast được chèn ở nơi dùng
```

Cast được chèn tự động, nhưng vì compiler đã kiểm tra trước, cast đó chắc chắn thành công (trừ khi bạn lách qua bằng raw type, xem Phần 5).

### 2.3 Bridge method

**Bài toán**: bạn viết class implement `Comparator<String>`:

```java
class StringComparator implements java.util.Comparator<String> {
    @Override public int compare(String a, String b) { return a.compareTo(b); }
}
```

Sau erasure, interface `Comparator` chỉ còn method `compare(Object, Object)`. Class của bạn lại chỉ có `compare(String, String)`, một method **khác signature**. Nếu không làm gì, code cũ gọi `comparator.compare(obj1, obj2)` qua interface sẽ không tìm thấy method của bạn, và đa hình bị hỏng.

**Giải pháp**: compiler tự sinh thêm một method "cầu nối", gọi là **bridge method** (được đánh dấu synthetic):

```java
// Compiler sinh thêm (bạn không thấy trong source):
public int compare(Object a, Object b) {
    return compare((String) a, (String) b);  // cast rồi chuyển sang method thật của bạn
}
```

Bridge method cũng được sinh cho trường hợp **covariant return type** (class con override method và trả về kiểu hẹp hơn).

Bạn có thể nhìn thấy bridge method bằng `javap -c -p StringComparator.class`, hoặc bằng reflection `Method.isBridge()`. Đôi khi chúng gây bất ngờ khi dùng reflection hay AOP (một class trông như có hai method `compare`); Spring có class `BridgeMethodResolver` để xử lý chuyện này.

### 2.4 Hệ quả của erasure: những gì không làm được

Vì lúc runtime không còn biết `T` là gì, có một loạt việc Java không cho phép. Mỗi mục dưới đây đi kèm lý do và cách xoay xở:

```java
// 1. Không tạo instance của T: runtime không biết T là class nào để gọi constructor
// T obj = new T();                       // lỗi
// Giải pháp: truyền vào Supplier<T> hoặc Class<T>
static <T> T create(java.util.function.Supplier<T> factory) { return factory.get(); }
static <T> T create(Class<T> type) throws ReflectiveOperationException {
    return type.getDeclaredConstructor().newInstance();
}

// 2. Không tạo mảng generic: mảng cần biết kiểu phần tử lúc runtime (để kiểm tra ArrayStoreException)
// T[] arr = new T[10];                   // lỗi
@SuppressWarnings("unchecked")
static <T> T[] newArray(Class<T> type, int n) {
    return (T[]) java.lang.reflect.Array.newInstance(type, n);
}

// 3. Không instanceof với type argument cụ thể: runtime chỉ thấy "List"
Object o = List.of("a");
// if (o instanceof List<String>) {}      // lỗi (Java 16+ chỉ cho phép nếu compiler chứng minh được là an toàn)
if (o instanceof List<?> l) {}            // OK: "list của một kiểu nào đó"

// 4. Không overload chỉ khác type argument: sau erasure cả hai đều là process(List)
// void process(List<String> l) {}
// void process(List<Integer> l) {}       // lỗi "name clash: have the same erasure"

// 5. Static field không dùng được T: static dùng chung cho mọi Box<X>, mà mỗi Box<X> có T khác nhau
// static T defaultValue;                 // lỗi

// 6. Không dùng primitive làm type argument: List<int> lỗi, phải dùng List<Integer> (boxing)

// 7. Class generic không kế thừa Throwable được: catch cần biết kiểu chính xác lúc runtime
// class MyEx<T> extends Exception {}     // lỗi

// 8. Runtime class là một
System.out.println(new ArrayList<String>().getClass() == new ArrayList<Integer>().getClass()); // true
```

### 2.5 Thông tin generic nào còn lại lúc runtime?

Đây là điểm nhiều người không biết, và là câu follow-up hay gặp: *"Nếu erasure xóa hết, sao Spring biết `UserRepository extends JpaRepository<User, Long>` làm việc với `User`?"*

Câu trả lời: erasure xóa type argument của **object** (instance), nhưng thông tin generic trong **khai báo** vẫn được ghi trong file `.class` (trong một thuộc tính tên là `Signature`) và đọc được bằng reflection:
- Kiểu generic của field: `Field.getGenericType()`.
- Kiểu tham số và kiểu trả về của method: `Method.getGenericReturnType()`...
- **Superclass generic** của class: `Class.getGenericSuperclass()`.

Nói cách khác: object `new ArrayList<String>()` không biết mình chứa `String`. Nhưng nếu bạn viết `class UserList extends ArrayList<String>`, thì class `UserList` nhớ rằng cha của nó là `ArrayList<String>`.

#### Kỹ thuật super type token

Tận dụng điều đó, ta có kỹ thuật **super type token**: tạo một **lớp con ẩn danh** để "ghi" kiểu generic vào khai báo superclass, rồi đọc lại bằng reflection.

```java
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;

public abstract class TypeRef<T> {
    private final Type type;
    protected TypeRef() {
        // getClass() là lớp con ẩn danh; superclass generic của nó là TypeRef<List<String>>
        this.type = ((ParameterizedType) getClass().getGenericSuperclass()).getActualTypeArguments()[0];
    }
    public Type getType() { return type; }
}

// Dấu {} ở cuối tạo một lớp con ẩn danh: chính nó lưu "List<String>" trong khai báo superclass
Type t = new TypeRef<java.util.List<String>>() {}.getType(); // java.util.List<java.lang.String>
```

Đi từng bước:
1. `new TypeRef<List<String>>() {}` tạo một class ẩn danh, ví dụ `Main$1`, khai báo là `extends TypeRef<List<String>>`. Thông tin này được ghi vào file class của `Main$1`.
2. Trong constructor, `getClass()` trả về `Main$1`; `getGenericSuperclass()` trả về `TypeRef<List<String>>` dưới dạng `ParameterizedType`.
3. `getActualTypeArguments()[0]` lấy ra `List<String>`, đầy đủ cả type argument bên trong.

Ứng dụng thực tế (rất hay gặp trong code Spring):
- Jackson: `mapper.readValue(json, new TypeReference<List<UserDto>>() {})`.
- Spring `RestTemplate`/`WebClient`: `new ParameterizedTypeReference<List<UserDto>>() {}`.
- Spring Data suy ra kiểu entity từ `interface UserRepository extends JpaRepository<User, Long>`.
- Spring DI phân biệt được `@Autowired Repository<User>` với `Repository<Order>` (dùng class `ResolvableType`).

**Khi phỏng vấn, trả lời gọn như sau:** *"Java cài generics bằng type erasure để tương thích với code trước Java 5: compiler kiểm tra kiểu, thay T bằng bound, chèn cast và sinh bridge method. Vì vậy không làm được `new T()`, `new T[]`, `instanceof List<String>`, hay overload chỉ khác type argument. Tuy nhiên metadata generic trong khai báo class, field, method vẫn còn, nên super type token như `TypeReference` của Jackson hay `ParameterizedTypeReference` của Spring đọc được kiểu đầy đủ qua `getGenericSuperclass`. C# thì reify generics nên không có các giới hạn này."*

---

## Phần 3: Bounded types và generic method

### 3.1 Upper bound: giới hạn T phải là kiểu con của gì đó

**Bài toán**: viết method tính tổng một list số. Nếu khai báo `<T>`, bên trong bạn chỉ gọi được method của `Object`, không gọi được `doubleValue()`.

**Giải pháp**: **upper bound** (giới hạn trên) `<T extends Number>` nghĩa là *T phải là `Number` hoặc kiểu con của nó*. Nhờ vậy bên trong method gọi được mọi method của `Number`.

```java
public static <T extends Number> double sum(java.util.List<T> list) {
    double total = 0;
    for (T n : list) total += n.doubleValue(); // gọi được vì T chắc chắn là Number
    return total;
}

sum(List.of(1, 2, 3));        // T = Integer
sum(List.of(1.5, 2.5));       // T = Double
// sum(List.of("a"));         // lỗi compile: String không phải Number
```

Chú ý: trong bound, `extends` dùng cho cả class lẫn interface (không có `implements`).

### 3.2 Multiple bounds

Có thể yêu cầu T thỏa mãn nhiều điều kiện cùng lúc bằng dấu `&`. Quy tắc: nếu có class thì class phải đứng **đầu tiên**, sau đó mới tới các interface.

```java
public static <T extends Number & Comparable<T>> T maxOf(java.util.List<T> list) {
    T max = list.get(0);
    for (T x : list) if (x.compareTo(max) > 0) max = x; // dùng được compareTo nhờ bound thứ hai
    return max;
}
// Sau erasure, T được thay bằng bound ĐẦU TIÊN: Number
```

### 3.3 Recursive bound: đọc hiểu signature của `Collections.max`

Đây là signature thật (rút gọn) của `Collections.max`, thường bị đưa ra để hỏi "giải thích signature này":

```java
public static <T extends Object & Comparable<? super T>> T max(Collection<? extends T> coll)
```

Tách từng phần:

1. **`Comparable<? super T>`** thay vì `Comparable<T>`: cho phép T so sánh được **thông qua một kiểu cha**. Ví dụ: `class Fruit implements Comparable<Fruit>` và `class Apple extends Fruit`. `Apple` không implement `Comparable<Apple>`, nó chỉ thừa kế `Comparable<Fruit>`. Với `Comparable<T>` thì `max(List<Apple>)` không compile; với `Comparable<? super T>` thì được, vì `Fruit` là kiểu cha của `Apple`.
2. **`Collection<? extends T>`**: collection là nơi method **đọc** phần tử ra (producer), nên dùng `extends` (xem PECS ở Phần 4).
3. **`T extends Object & ...`**: một mẹo để sau erasure, kiểu trả về của `max` là `Object` (bound đầu tiên) chứ không phải `Comparable`. Lý do: trước Java 5, `Collections.max` trả về `Object`; giữ nguyên erasure đó đảm bảo **tương thích nhị phân** với code đã biên dịch từ trước.

#### Recursive generic cho builder kế thừa (self type)

**Recursive bound** là khi type parameter xuất hiện trong chính bound của nó, như `T extends Builder<T>`. Ứng dụng điển hình là builder có kế thừa (Effective Java Item 2):

```java
abstract class Pizza {
    abstract static class Builder<T extends Builder<T>> {
        java.util.Set<String> toppings = new java.util.HashSet<>();
        public T addTopping(String t) { toppings.add(t); return self(); } // trả về T, không phải Builder
        protected abstract T self();     // lớp con trả về "this" với kiểu cụ thể của nó
        abstract Pizza build();
    }
}
```

Nhờ `addTopping` trả về `T` (kiểu builder cụ thể của lớp con), bạn có thể gọi nối `calzoneBuilder.addTopping("x").sauceInside()` (method riêng của builder lớp con) mà không mất kiểu. Bản thân `Enum<E extends Enum<E>>` trong JDK cũng là một recursive bound.

**Khi phỏng vấn, trả lời gọn như sau:** *"Bounded type `<T extends Number>` cho phép gọi method của Number trên T; multiple bounds dùng `&`, class đứng đầu, và erasure lấy bound đầu tiên. Signature `Collections.max` có `T extends Comparable<? super T>` để so sánh được qua kiểu cha như Apple kế thừa `Comparable<Fruit>`, `Collection<? extends T>` vì collection là producer, và `T extends Object &` để erasure trả về Object, giữ tương thích nhị phân."*

---

## Phần 4: Wildcard và PECS

### 4.1 Bài toán: method quá cứng vì invariance

```java
static double sumAll(List<Number> list) { ... }

List<Integer> ints = List.of(1, 2, 3);
sumAll(ints);   // LỖI COMPILE: List<Integer> không phải List<Number> (invariance, Phần 1.5)
```

Method `sumAll` chỉ **đọc** số ra để cộng, hoàn toàn an toàn với `List<Integer>`. Nhưng invariance chặn lại. Ta cần một cách nói: "list của Number hoặc bất kỳ kiểu con nào của Number".

### 4.2 Ba dạng wildcard

**Wildcard** (ký tự đại diện) `?` nghĩa là *"một kiểu nào đó, tôi không cần biết chính xác"*. Có ba dạng:

1. **`List<?>`** (unbounded): list của một kiểu nào đó chưa biết. Đọc ra chỉ biết là `Object`. Không thêm được gì ngoài `null` (vì không biết kiểu thật là gì).
2. **`List<? extends Number>`** (upper bounded): list của `Number` hoặc một kiểu con nào đó (có thể là `List<Integer>`, `List<Double>`...). Đọc ra chắc chắn là `Number`. **Không thêm được gì** ngoài `null`, vì có thể thực chất là `List<Double>`, thêm `Integer` vào sẽ sai.
3. **`List<? super Integer>`** (lower bounded): list của `Integer` hoặc một kiểu cha nào đó (`List<Integer>`, `List<Number>`, `List<Object>`). **Thêm được `Integer`** (và kiểu con), vì list nào trong số đó cũng chứa được Integer. Nhưng đọc ra chỉ biết là `Object`.

```java
List<? extends Number> producer = List.of(1, 2.5, 3L);
Number n = producer.get(0);   // OK: dù là list gì thì phần tử cũng là Number
// producer.add(1);           // LỖI: biết đâu thực chất là List<Double>

List<? super Integer> consumer = new ArrayList<Number>();
consumer.add(42);             // OK: Integer chứa được trong List<Integer>, List<Number> hay List<Object>
Object o = consumer.get(0);   // chỉ biết là Object: có thể là list Number hay Object
```

| Wildcard | Ý nghĩa | Đọc ra được kiểu gì | Ghi vào được gì |
|---|---|---|---|
| `List<?>` | List của một kiểu chưa biết | `Object` | Chỉ `null` |
| `List<? extends Number>` | List của Number hoặc kiểu con | `Number` | Chỉ `null` |
| `List<? super Integer>` | List của Integer hoặc kiểu cha | `Object` | `Integer` (và kiểu con) |

> 💡 **Hình dung đời thường**: `? extends Fruit` giống một giỏ có dán nhãn "trái cây loại nào đó". Bạn lấy ra thì chắc chắn được trái cây, nhưng không dám bỏ táo vào vì biết đâu đó là giỏ chỉ dành cho cam. `? super Apple` giống một thùng có nhãn "chứa được táo" (thùng táo, thùng trái cây, hay thùng đồ linh tinh). Bỏ táo vào thì luôn đúng, nhưng lấy ra thì không biết chắc mình cầm cái gì.

### 4.3 PECS: Producer Extends, Consumer Super

Quy tắc ghi nhớ của Effective Java Item 31, xét từ góc nhìn **tham số của method**:
- Tham số **cung cấp dữ liệu cho method** (method đọc từ nó, tham số là **producer**) thì dùng **`? extends T`**.
- Tham số **nhận dữ liệu từ method** (method ghi vào nó, tham số là **consumer**) thì dùng **`? super T`**.
- Tham số vừa đọc vừa ghi thì dùng đúng `T`, không wildcard.

Ví dụ kinh điển, `Collections.copy`:

```java
public static <T> void copy(List<? super T> dest, List<? extends T> src) {
    for (int i = 0; i < src.size(); i++) {
        dest.set(i, src.get(i)); // đọc từ src (producer → extends), ghi vào dest (consumer → super)
    }
}

List<Number> dest = new ArrayList<>(List.of(0, 0, 0));
List<Integer> src = List.of(1, 2, 3);
Collections.copy(dest, src); // T = Integer: dest là List<? super Integer>, src là List<? extends Integer>
```

Nhờ wildcard, bạn copy được từ `List<Integer>` sang `List<Number>`, điều mà signature `copy(List<T> dest, List<T> src)` không cho phép.

Một ví dụ khác, stack generic:

```java
class MyStack<E> {
    private final java.util.Deque<E> items = new java.util.ArrayDeque<>();
    public void push(E e) { items.push(e); }
    public E pop() { return items.pop(); }

    // src là producer (ta đọc từ nó) → extends: cho phép pushAll(List<Integer>) vào MyStack<Number>
    public void pushAll(Iterable<? extends E> src) { for (E e : src) push(e); }

    // dst là consumer (ta ghi vào nó) → super: cho phép popAll(List<Object>) từ MyStack<Number>
    public void popAll(java.util.Collection<? super E> dst) { while (!items.isEmpty()) dst.add(pop()); }
}
```

Các API của JDK đều tuân theo PECS:
- `Comparator<? super T>`: Comparator **nhận** T để so sánh, tức là consumer. Nhờ vậy sort được `List<Apple>` bằng `Comparator<Fruit>`.
- `Function<? super T, ? extends R>`: function nhận T (consumer) và trả về R (producer).
- `Stream.map(Function<? super T, ? extends R>)`, `Collection.addAll(Collection<? extends E>)`, `List.sort(Comparator<? super E>)`.

> ⚠️ Quy tắc phụ: **không dùng wildcard ở kiểu trả về**. Trả về `List<? extends Number>` buộc người gọi phải xử lý wildcard, rất khó dùng. Wildcard chỉ nên xuất hiện ở tham số.

### 4.4 Wildcard capture

Đôi khi bạn có `List<?>` và muốn hoán đổi hai phần tử. Không ghi được vào `List<?>`, nhưng ta biết chắc phần tử lấy ra và phần tử ghi vào là cùng một kiểu. Mẹo là chuyển sang một generic method phụ để compiler "bắt" (capture) kiểu chưa biết thành một type variable có tên:

```java
static void swap(List<?> list, int i, int j) {
    // list.set(i, list.get(j));  // LỖI: không ghi được vào List<?>
    swapHelper(list, i, j);       // compiler "capture" ? thành một T cụ thể
}
private static <T> void swapHelper(List<T> list, int i, int j) {
    T tmp = list.get(i);
    list.set(i, list.get(j));     // OK: giờ đã có tên T, ghi T vào List<T> là hợp lệ
    list.set(j, tmp);
}
```

API public giữ được signature đơn giản (`List<?>`), còn helper private lo phần kiểu.

### 4.5 `List<?>` vs `List<Object>` vs raw `List`

Ba thứ này trông giống nhau nhưng khác hẳn:
- **`List<Object>`**: list chứa object bất kỳ. Thêm được mọi thứ. Nhưng vì invariance, **không nhận** được `List<String>`.
- **`List<?>`**: list của một kiểu nào đó. Nhận được `List<String>`, `List<Integer>`... nhưng chỉ thêm được `null`. Vẫn an toàn kiểu.
- **`List`** (raw type): tắt hẳn kiểm tra generic. Nhận mọi thứ, thêm mọi thứ (chỉ có warning). **Không an toàn kiểu** (Phần 5).

| | Gán `List<String>` vào được? | Thêm phần tử? | An toàn kiểu? |
|---|---|---|---|
| `List<Object>` | Không | Mọi Object | Có |
| `List<?>` | Có | Chỉ null | Có |
| `List` (raw) | Có | Mọi thứ (có warning) | **Không** |

> 💡 **Liên hệ .NET**: C# khai báo variance **một lần ở interface** (declaration-site variance): `IEnumerable<out T>` (covariant), `IComparer<in T>` (contravariant). Java khai báo variance **mỗi lần dùng** (use-site variance) bằng `? extends` / `? super`. `out` của C# tương ứng `? extends`, `in` tương ứng `? super`. Kotlin có cả hai cách.

**Khi phỏng vấn, trả lời gọn như sau:** *"Wildcard giải quyết sự cứng nhắc của invariance. `? extends T` đọc ra được T nhưng không ghi được, `? super T` ghi được T nhưng đọc ra chỉ là Object. Quy tắc PECS: tham số mà method đọc từ đó là producer thì dùng extends, tham số method ghi vào là consumer thì dùng super, ví dụ `Collections.copy(List<? super T> dest, List<? extends T> src)` hay `Comparator<? super T>`. Không dùng wildcard ở kiểu trả về. Đây là use-site variance, tương đương `out`/`in` của C#."*

---

## Phần 5: Raw types, heap pollution, các giới hạn của generics

### 5.1 Raw type

**Raw type** là *dùng một generic type mà không kèm type argument*, ví dụ `List` thay vì `List<String>`. Nó chỉ tồn tại để code viết trước Java 5 còn biên dịch được. **Không dùng trong code mới** (Effective Java Item 26).

Vì sao nguy hiểm? Vì raw type tắt kiểm tra kiểu, và lỗi chỉ lộ ra ở một chỗ khác, rất xa:

```java
List<String> strings = new ArrayList<>();
List raw = strings;            // warning: unchecked (raw và strings cùng trỏ một list)
raw.add(42);                   // compile được! Không có lỗi ở đây
String s = strings.get(0);     // ClassCastException ở ĐÂY, xa nơi thực sự gây lỗi
```

Raw type còn "lây": khi gọi method trên một biến raw type, **mọi** generic trong signature của method đó đều bị xóa, kể cả những generic không liên quan tới type parameter của class.

Hai trường hợp duy nhất buộc phải viết raw:
- **Class literal**: viết `List.class`, không có `List<String>.class`.
- **`instanceof`** (trước khi có `List<?>`, nay dùng `instanceof List<?>` tốt hơn).

### 5.2 Heap pollution và varargs generic

**Heap pollution** (ô nhiễm heap) là *tình huống một biến có kiểu tham số hóa (như `List<String>`) lại trỏ tới một object không thuộc kiểu đó*. Nó xảy ra qua raw type, unchecked cast, hoặc **varargs generic**.

Vì sao varargs generic gây ra heap pollution? Vì varargs (`T...`) thực chất tạo ra một **mảng**, mà mảng generic không reify (không nhớ được `T` là gì lúc runtime). Và mảng lại covariant, nên có thể gán sang `Object[]` rồi ghi bậy vào:

```java
static void dangerous(List<String>... lists) {
    Object[] array = lists;        // mảng List[] gán được sang Object[] (mảng covariant)
    array[0] = List.of(42);        // heap pollution: không có lỗi nào được báo
    String s = lists[0].get(0);    // ClassCastException ở đây
}
```

Vì thế compiler cảnh báo ở cả nơi khai báo và nơi gọi method varargs generic. Nếu bạn chắc method của mình an toàn, đánh dấu **`@SafeVarargs`**. Annotation này là **lời cam kết của tác giả**: method không ghi gì vào mảng varargs và không để mảng đó lộ ra ngoài. Nó tắt cảnh báo cho người gọi.

```java
@SafeVarargs
static <T> List<T> listOf(T... items) { return List.of(items); }
```

`@SafeVarargs` chỉ dùng được cho method **không override được**: `static`, `final`, `private` (từ Java 9) và constructor. Lý do: nếu method override được, class con có thể vi phạm cam kết. Các API như `List.of(E...)`, `Arrays.asList`, `Stream.of` đều có `@SafeVarargs`.

### 5.3 Unchecked warning

Đôi khi bạn buộc phải cast unchecked (như `(T[]) Array.newInstance(...)` ở Phần 2.4). Quy tắc của Effective Java Item 27: dùng `@SuppressWarnings("unchecked")` ở **phạm vi hẹp nhất có thể** (đặt trên một biến local thay vì cả method hay cả class), và **viết comment giải thích vì sao cast đó an toàn**. Đừng tắt warning hàng loạt, vì bạn sẽ bỏ lỡ những warning thật sự báo lỗi.

**Khi phỏng vấn, trả lời gọn như sau:** *"Raw type tắt kiểm tra generic, nên có thể add sai kiểu và `ClassCastException` nổ ở chỗ khác rất xa; chỉ dùng raw cho class literal. Heap pollution là khi biến `List<String>` trỏ tới object không đúng kiểu, xảy ra qua raw type, unchecked cast hoặc varargs generic vì varargs tạo mảng. `@SafeVarargs` là cam kết không ghi vào và không làm lộ mảng varargs, chỉ dùng cho method static, final, private và constructor."*

---

## Phần 6: Exception hierarchy

### 6.1 Cây kế thừa

Mọi thứ "ném" được trong Java đều kế thừa từ `java.lang.Throwable`. Dưới nó chia làm hai nhánh lớn:

```
                    java.lang.Throwable
                   /                    \
          java.lang.Error            java.lang.Exception
          (unchecked)                  /              \
          ├─ OutOfMemoryError    (checked)        RuntimeException (unchecked)
          ├─ StackOverflowError  ├─ IOException     ├─ NullPointerException
          ├─ NoClassDefFoundError│   └─ FileNotFoundException
          ├─ ExceptionInInitializerError            ├─ IllegalArgumentException
          └─ AssertionError      ├─ SQLException    │   └─ NumberFormatException
                                 ├─ InterruptedException├─ IllegalStateException
                                 ├─ ClassNotFoundException├─ IndexOutOfBoundsException
                                 ├─ ReflectiveOperationException├─ ClassCastException
                                 └─ TimeoutException  ├─ ArithmeticException
                                                      ├─ UnsupportedOperationException
                                                      ├─ ConcurrentModificationException
                                                      └─ UncheckedIOException (Java 8)
```

Đọc sơ đồ:
1. **`Error`** (nhánh trái): *lỗi nghiêm trọng của môi trường hoặc JVM*, như hết bộ nhớ (`OutOfMemoryError`), tràn stack (`StackOverflowError`), thiếu class (`LinkageError` và các con của nó). Ứng dụng thường **không nên bắt** vì không có cách phục hồi hợp lý. Ngoại lệ: framework hoặc container có thể bắt `Throwable` ở tầng ngoài cùng để ghi log và giữ cho thread pool tiếp tục sống.
2. **`Exception`** (nhánh phải) chia tiếp làm hai:
   - **Checked exception**: `Exception` và mọi class con, **trừ** nhánh `RuntimeException`. Compiler bắt buộc bạn phải `catch` hoặc khai báo `throws`.
   - **`RuntimeException`** và các class con: **unchecked**, compiler không bắt buộc xử lý.
3. Tóm lại: **unchecked = `RuntimeException` + `Error` (và các class con)**; còn lại là checked.

### 6.2 `ClassNotFoundException` vs `NoClassDefFoundError`

Hai lỗi có tên gần giống nhau nhưng nguyên nhân khác hẳn, và câu này rất hay được hỏi vì liên quan tới debug production:

- **`ClassNotFoundException`** (checked exception): xảy ra khi bạn **chủ động nạp class bằng tên** lúc runtime (`Class.forName("com.mysql.Driver")`, `ClassLoader.loadClass(...)`) mà không tìm thấy. Code của bạn đã chuẩn bị cho khả năng này.
- **`NoClassDefFoundError`** (Error): class **có mặt lúc compile** nhưng lúc runtime JVM không tìm thấy, thường do **thiếu jar** trên classpath hoặc xung đột phiên bản thư viện. Một nguyên nhân khác ít người biết: class **từng khởi tạo thất bại**. Lần đầu static initializer của class ném exception, bạn nhận `ExceptionInInitializerError`; các lần sau dùng class đó, bạn nhận `NoClassDefFoundError: Could not initialize class X`.

Mẹo debug: thấy `NoClassDefFoundError: Could not initialize class X` thì đừng đi tìm jar thiếu, mà hãy **kéo log lên trên** tìm `ExceptionInInitializerError` đầu tiên, đó mới là nguyên nhân thật.

**Khi phỏng vấn, trả lời gọn như sau:** *"Gốc là Throwable, chia thành Error cho lỗi nghiêm trọng của JVM như OOM, StackOverflow mà ứng dụng không nên bắt, và Exception. Trong Exception, nhánh RuntimeException là unchecked, còn lại là checked và compiler bắt buộc xử lý. ClassNotFoundException là khi nạp class động bằng tên mà không thấy; NoClassDefFoundError là class có lúc compile nhưng thiếu lúc runtime, hoặc static initializer từng thất bại."*

---

## Phần 7: Checked vs unchecked

> 💡 **Liên hệ .NET**: C# **không có** checked exception. Đây là khác biệt mà dev .NET cảm nhận rõ nhất khi chuyển sang Java: compiler liên tục bắt bạn `catch` hoặc khai báo `throws`. Hiểu vì sao Java thiết kế vậy, và vì sao cộng đồng (kể cả Spring) dần rời xa nó, là câu chuyện senior hay được hỏi.

### 7.1 Ý tưởng ban đầu

Người thiết kế Java chia exception thành hai loại theo **ai chịu trách nhiệm** và **có phục hồi được không**:

- **Checked exception**: lỗi **nằm ngoài tầm kiểm soát** của chương trình và **có thể phục hồi**: file không tồn tại, mạng chập chờn, DB tạm thời không kết nối được. Code đúng đến mấy cũng có thể gặp. Java muốn **ép** người gọi phải nghĩ tới chúng, nên compiler bắt buộc xử lý.
- **Unchecked exception**: lỗi **lập trình** (vi phạm điều kiện đầu vào, bug như truyền `null`, index sai) hoặc lỗi không thể phục hồi hợp lý. Ép người gọi `catch` những lỗi này là vô nghĩa; cách đúng là sửa code.

| | Checked | Unchecked |
|---|---|---|
| Kế thừa từ | `Exception` (không thuộc nhánh `RuntimeException`) | `RuntimeException`, `Error` |
| Compiler bắt buộc xử lý? | Có: phải `catch` hoặc khai báo `throws` | Không |
| Ý nghĩa thiết kế | Lỗi có thể phục hồi, nằm ngoài tầm kiểm soát của chương trình (I/O, mạng) | Lỗi lập trình (vi phạm precondition, bug) hoặc không thể phục hồi hợp lý |
| Ví dụ | `IOException`, `SQLException`, `InterruptedException` | `NullPointerException`, `IllegalArgumentException` |

### 7.2 Thực tế: vì sao checked exception gây tranh cãi

Trên giấy thì hay, nhưng thực tế có bốn vấn đề:

1. **Dẫn tới code tệ hơn.** Khi bị ép, nhiều người viết `catch (Exception e) {}` rỗng (nuốt lỗi), hoặc khai báo `throws Exception` lan khắp mọi method. Cả hai đều tệ hơn là không có checked exception.
2. **Không hợp với lambda và stream.** Các functional interface chuẩn (`Function`, `Consumer`, `Supplier`) không khai báo `throws`, nên bạn không thể gọi một method ném `IOException` trong `stream.map(...)` mà không bọc lại (xem ví dụ dưới).
3. **Phá vỡ encapsulation.** Nếu tầng repository khai báo `throws SQLException`, tầng service và controller phía trên cũng phải khai báo theo, tức là chi tiết "tôi dùng JDBC" bị lộ ra khắp nơi. Đổi sang MongoDB thì phải sửa signature của cả chuỗi.
4. **Ngôn ngữ khác không theo.** Kotlin, C#, Scala đều không có checked exception.

**Spring chọn hướng unchecked.** `JdbcTemplate` bắt `SQLException` (checked) và dịch sang `DataAccessException` (unchecked), kèm một cây phân loại có ý nghĩa nghiệp vụ như `DuplicateKeyException`, `DataIntegrityViolationException`. Tương tự `RestClientException` cho HTTP client.

**Effective Java Item 70–71** đưa ra hướng dẫn cân bằng: dùng checked exception khi lỗi **có thể phục hồi và người gọi thực sự làm được điều gì đó hữu ích**; tránh dùng checked exception không cần thiết; cân nhắc trả `Optional` thay vì ném checked exception.

### 7.3 Bọc checked exception trong lambda

```java
List<String> contents = paths.stream()
        .map(p -> {
            try {
                return java.nio.file.Files.readString(p);
            } catch (java.io.IOException e) {
                throw new java.io.UncheckedIOException(e); // bọc lại, GIỮ cause để không mất thông tin
            }
        })
        .toList();
```

`UncheckedIOException` (Java 8) được tạo ra đúng cho mục đích này: một vỏ unchecked bọc quanh `IOException`. Ở tầng ngoài, nếu cần, có thể `catch (UncheckedIOException e)` rồi lấy `e.getCause()` ra. Các cách khác xem câu Q16.

**Khi phỏng vấn, trả lời gọn như sau:** *"Checked exception là con của Exception nhưng không thuộc RuntimeException, compiler bắt buộc catch hoặc throws, dành cho lỗi phục hồi được ngoài tầm kiểm soát như I/O. Unchecked là RuntimeException và Error, thường là lỗi lập trình. Thực tế checked exception hay dẫn tới catch rỗng hoặc `throws Exception` lan khắp nơi, không hợp lambda và làm lộ chi tiết tầng dưới, nên Spring dịch SQLException sang DataAccessException unchecked. Tôi dùng unchecked cho phần lớn lỗi nghiệp vụ, và nhớ rằng checked exception mặc định không làm `@Transactional` rollback."*

---

## Phần 8: try-catch-finally và các bẫy của finally

### 8.1 Multi-catch và precise rethrow (Java 7)

**Multi-catch** cho phép bắt nhiều loại exception trong một khối `catch`, khi cách xử lý giống nhau:

```java
try {
    riskyIO();
    riskyReflection();
} catch (java.io.IOException | ReflectiveOperationException e) { // multi-catch
    // e ngầm là final; các kiểu liệt kê không được có quan hệ cha-con với nhau
    throw new ServiceException("failed", e);
}
```

Hai quy tắc: biến `e` ngầm là `final` (không gán lại được); và các kiểu trong danh sách không được là cha-con của nhau (vì như vậy là thừa, compiler báo lỗi).

**Precise rethrow** (ném lại chính xác) là một tính năng tinh tế: nếu bạn `catch (Exception e)` rồi `throw e` mà không gán lại `e`, compiler đủ thông minh để biết `e` **chỉ có thể** là những checked exception mà khối `try` thực sự ném ra, không phải mọi `Exception`:

```java
void process() throws java.io.IOException, java.sql.SQLException {
    try {
        doWork(); // khai báo throws IOException, SQLException
    } catch (Exception e) {
        log(e);
        throw e; // OK: compiler biết e chỉ có thể là IOException hoặc SQLException (vì e effectively final)
    }
}
```

Nhờ vậy method chỉ cần khai báo `throws IOException, SQLException` thay vì `throws Exception`.

**Thứ tự catch**: class con phải đứng **trước** class cha. Nếu viết `catch (Exception e)` trước `catch (IOException e)`, khối sau không bao giờ chạy tới, và compiler báo lỗi "exception has already been caught".

### 8.2 Khi nào finally KHÔNG chạy?

Khối `finally` chạy trong gần như mọi trường hợp: try kết thúc bình thường, có `return`, `break`, `continue`, hay có exception. Các trường hợp ngoại lệ hiếm hoi:

- Gọi `System.exit()` hoặc `Runtime.halt()` trong try/catch: JVM dừng ngay.
- JVM crash, process bị kill (`kill -9`), mất điện.
- Daemon thread bị dừng khi JVM thoát: các daemon thread bị bỏ dở giữa chừng, không chạy finally.
- Khối try bị treo vĩnh viễn (vòng lặp vô hạn, deadlock), nên không bao giờ tới được finally.

### 8.3 Bẫy 1: `return` trong finally ghi đè kết quả và nuốt exception

```java
static int tricky() {
    try {
        return 1;
    } finally {
        return 2;     // trả về 2: return trong try bị ghi đè
    }
}

static int swallow() {
    try {
        throw new RuntimeException("boom");
    } finally {
        return 0;     // exception BỊ NUỐT: caller nhận 0, không hề biết có lỗi
    }
}
```

Giải thích: khi try kết thúc (bằng `return 1` hay bằng exception), Java ghi nhớ "cách kết thúc" đó rồi chạy finally. Nếu finally tự kết thúc bằng `return` (hoặc `throw`), cách kết thúc mới **thay thế hoàn toàn** cách cũ. Kết quả `1` bị bỏ, và nguy hiểm hơn, **exception bị bỏ** mà không để lại dấu vết.

Compiler có cảnh báo (javac `-Xlint:finally`): *"finally clause cannot complete normally"*. Quy tắc: **không bao giờ `return` hay `throw` trong finally.**

### 8.4 Bẫy 2: giá trị trả về đã được "chốt" trước khi finally chạy

```java
static int value() {
    int x = 1;
    try {
        return x;     // giá trị 1 được lưu vào một biến tạm TRƯỚC khi chạy finally
    } finally {
        x = 2;        // chỉ đổi biến local x, không ảnh hưởng giá trị đã lưu
    }
}
// value() trả về 1
```

Cơ chế: khi gặp `return x`, JVM tính giá trị biểu thức (1), cất vào một chỗ tạm, rồi mới chạy finally. Finally sửa `x` thì cũng không đụng tới chỗ tạm đó.

Nhưng nếu giá trị trả về là **reference tới object mutable**, thứ được "chốt" là reference, còn object vẫn sửa được:

```java
static java.util.List<String> list() {
    var l = new java.util.ArrayList<String>();
    try {
        return l;     // chốt reference tới list
    } finally {
        l.add("added in finally"); // sửa nội dung object → caller THẤY "added in finally"
    }
}
```

Đây chính là quy tắc pass-by-value ở file 01: copy reference, không copy object.

### 8.5 Bẫy 3: exception trong finally che mất exception gốc

```java
// Cách viết trước Java 7
InputStream in = null;
try {
    in = new FileInputStream(file);
    process(in);                // ném ExceptionA: đây là lỗi THẬT
} finally {
    if (in != null) in.close(); // nếu close ném ExceptionB → ExceptionA MẤT HẲN
}
```

Nếu `process` ném lỗi A, rồi trong finally `close()` lại ném lỗi B, thì B thay thế A (giống Bẫy 1). Log chỉ cho thấy "lỗi khi đóng file", còn nguyên nhân thật (lỗi khi xử lý) biến mất. Muốn tránh phải viết thêm try-catch lồng trong finally, rất rối. Đây chính là lý do Java 7 ra đời **try-with-resources**.

**Khi phỏng vấn, trả lời gọn như sau:** *"finally chạy cả khi có return hay exception, chỉ không chạy khi System.exit, JVM crash hoặc bị kill, hoặc daemon thread bị dừng khi JVM thoát. Không bao giờ return hay throw trong finally vì nó ghi đè kết quả và nuốt exception gốc. Giá trị return được chốt trước khi finally chạy, nên gán lại biến local trong finally không ảnh hưởng, nhưng sửa nội dung object thì caller thấy. Exception khi close trong finally che exception gốc, đó là lý do có try-with-resources."*

---

## Phần 9: try-with-resources và suppressed exception

### 9.1 Cú pháp

**try-with-resources** (Java 7) tự động gọi `close()` cho các resource khai báo trong ngoặc sau `try`, bất kể khối try kết thúc thế nào. Điều kiện duy nhất: resource phải implement interface **`AutoCloseable`**.

```java
try (var in = new java.io.FileInputStream("in.txt");
     var out = new java.io.FileOutputStream("out.txt")) {
    in.transferTo(out);  // Java 9
} catch (java.io.IOException e) {
    // khối catch chạy SAU KHI cả hai resource đã được đóng
    throw new java.io.UncheckedIOException(e);
}

// Java 9: dùng được biến effectively final đã khai báo từ trước
var conn = dataSource.getConnection();
try (conn) {
    // ...
}
```

> 💡 **Liên hệ .NET**: tương đương `using` + `IDisposable` trong C#. Nhưng có một khác biệt quan trọng ở 9.2: Java giữ lại exception gốc và gắn exception khi đóng vào dạng "suppressed", còn trong C#, exception ném ra từ `Dispose()` **ghi đè** exception gốc.

### 9.2 Ngữ nghĩa từng bước

1. Resource được khởi tạo theo thứ tự khai báo (`in` rồi `out`).
2. Khi khối try kết thúc, resource được đóng theo **thứ tự ngược lại** (`out` đóng trước, `in` đóng sau). Lý do: resource khai báo sau thường phụ thuộc vào resource khai báo trước (ví dụ `PreparedStatement` phụ thuộc `Connection`), nên phải đóng cái phụ thuộc trước.
3. Chỉ resource đã **khởi tạo thành công** (khác `null`) mới được đóng. Resource là `null` thì `close` không được gọi (không ném NPE).
4. Nếu thân try ném exception A, và sau đó `close()` ném exception B, thì **A được ném ra ngoài**, còn B được **gắn vào A** dưới dạng **suppressed exception** (truy xuất bằng `A.getSuppressed()`). Không exception nào bị mất.
5. Khối `catch`/`finally` của câu lệnh try-with-resources chạy **sau khi** tất cả resource đã đóng.

### 9.3 Ví dụ: xem thứ tự đóng và suppressed exception

```java
class Res implements AutoCloseable {
    private final String name;
    Res(String name) { this.name = name; System.out.println("open " + name); }
    @Override public void close() {
        System.out.println("close " + name);
        throw new IllegalStateException("close failed: " + name); // cố tình ném lỗi khi đóng
    }
}

public static void main(String[] args) {
    try (Res a = new Res("A"); Res b = new Res("B")) {
        throw new RuntimeException("body failed");
    } catch (RuntimeException e) {
        System.out.println("Caught: " + e.getMessage());
        for (Throwable s : e.getSuppressed()) System.out.println("  suppressed: " + s.getMessage());
    }
}
```

Kết quả chạy:

```
open A
open B
close B
close A
Caught: body failed
  suppressed: close failed: B
  suppressed: close failed: A
```

Giải thích từng dòng:
1. `open A`, `open B`: khởi tạo theo thứ tự khai báo.
2. Thân try ném "body failed". Đây là exception chính.
3. `close B` rồi `close A`: đóng theo thứ tự ngược. Mỗi lần đóng đều ném lỗi, nhưng thay vì thay thế exception chính, chúng được gắn vào làm suppressed.
4. Khối `catch` chạy sau cùng, nhận đúng exception gốc "body failed", và vẫn đọc được hai lỗi khi đóng qua `getSuppressed()`. Khi in stack trace, chúng hiện ra dưới dòng `Suppressed: ...`.

### 9.4 `AutoCloseable` vs `Closeable`

| | `AutoCloseable` (Java 7, `java.lang`) | `Closeable` (Java 5, `java.io`) |
|---|---|---|
| `close()` khai báo ném | `Exception` | `IOException` |
| Gọi `close()` nhiều lần | Khuyến nghị không có tác dụng phụ | **Bắt buộc** idempotent (gọi nhiều lần cũng như một lần) |
| Quan hệ | Interface cha | `Closeable extends AutoCloseable` |

`AutoCloseable` được thêm ở Java 7 làm interface cha tổng quát hơn, để cả những resource không phải I/O (như lock, transaction) cũng dùng được try-with-resources.

Lưu ý khi tự implement: khai báo `close()` với exception **hẹp nhất có thể** (hoặc không ném gì), để người dùng không phải `catch (Exception e)`. Ví dụ `Res` ở trên khai báo `close()` không có `throws`, nên khối try-with-resources không bắt buộc catch gì thêm.

### 9.5 Bọc resource lồng nhau

```java
// Khai báo RIÊNG từng resource: nếu constructor BufferedReader ném lỗi, FileReader vẫn được đóng
try (var fr = new java.io.FileReader("a.txt");
     var br = new java.io.BufferedReader(fr)) {
    // ...
}
```

Nếu bạn viết gộp `try (var br = new BufferedReader(new FileReader("a.txt")))`, chỉ `br` được quản lý. Khi constructor của wrapper ném lỗi, `FileReader` bên trong đã mở nhưng không ai đóng. Thực tế `new BufferedReader(reader)` hiếm khi ném, nhưng với wrapper như `GZIPInputStream` (đọc header ngay trong constructor) thì hoàn toàn có thể.

### 9.6 Liên hệ JDBC và Spring

```java
try (Connection c = ds.getConnection();
     PreparedStatement ps = c.prepareStatement("select name from users where id = ?")) {
    ps.setLong(1, id);
    try (ResultSet rs = ps.executeQuery()) {
        return rs.next() ? rs.getString(1) : null;
    }
}
```

Thứ tự đóng: `ResultSet`, rồi `PreparedStatement`, rồi `Connection`, đúng thứ tự phụ thuộc.

Trong Spring, bạn hiếm khi tự viết như trên: `JdbcTemplate` lo việc mở/đóng resource và dịch `SQLException` sang `DataAccessException`. Khi dùng `@Transactional`, connection được gắn vào transaction hiện tại và chỉ được đóng (trả về pool) khi transaction kết thúc.

**Khi phỏng vấn, trả lời gọn như sau:** *"try-with-resources tự gọi close cho resource implement AutoCloseable, đóng theo thứ tự ngược với khai báo, chỉ đóng resource khác null, và catch/finally chạy sau khi đã đóng. Nếu thân try ném A và close ném B thì A được ném ra và B được gắn vào làm suppressed, lấy bằng `getSuppressed()`, nên không mất lỗi gốc như finally thủ công. Khác C#, nơi exception trong Dispose ghi đè exception gốc."*

---

## Phần 10: Custom exception và exception chaining

### 10.1 Thiết kế custom exception

**Bài toán**: service chuyển tiền phát hiện số dư không đủ. Ném `RuntimeException("Insufficient balance")` thì tầng trên chỉ có một chuỗi message; muốn trả về mã lỗi cho client hay hiển thị số tiền thiếu, nó phải **parse chuỗi**, rất mong manh.

**Giải pháp**: tạo exception riêng mang **dữ liệu có cấu trúc**.

```java
// Exception gốc cho domain: unchecked
public class BusinessException extends RuntimeException {
    private final String errorCode;

    public BusinessException(String errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
    }

    public BusinessException(String errorCode, String message, Throwable cause) {
        super(message, cause);   // LUÔN có constructor nhận cause
        this.errorCode = errorCode;
    }

    public String getErrorCode() { return errorCode; }
}

public class InsufficientBalanceException extends BusinessException {
    private final long required;
    private final long available;

    public InsufficientBalanceException(long required, long available) {
        super("BAL_001", "Insufficient balance: required=%d, available=%d".formatted(required, available));
        this.required = required;
        this.available = available;
    }
    // getter...: tầng trên đọc required/available trực tiếp, không phải parse message
}
```

Các nguyên tắc:
1. **Tên kết thúc bằng `Exception`.**
2. **Luôn có constructor nhận `cause`**, để khi bọc exception khác không làm mất nguyên nhân gốc (10.2).
3. **Mang thông tin ngữ cảnh** (id, giá trị liên quan). Effective Java Item 75: *"include failure-capture information in detail messages"*, tức message phải đủ để hiểu chuyện gì xảy ra mà không cần tái hiện lỗi.
4. **Không đưa thông tin nhạy cảm** (password, số thẻ, token) vào message, vì message sẽ xuất hiện trong log.
5. **Ưu tiên exception chuẩn khi phù hợp** (Item 72): `IllegalArgumentException` (tham số sai), `IllegalStateException` (object ở trạng thái không cho phép thao tác này), `NullPointerException`, `UnsupportedOperationException`, `IndexOutOfBoundsException`, `ConcurrentModificationException`. Người đọc code hiểu ngay ý nghĩa.
6. **Hierarchy vừa đủ.** Đừng tạo hàng trăm class exception mà không ai bắt riêng; chỉ tạo class riêng khi có nơi cần xử lý nó khác đi (xem Q18).

### 10.2 Exception chaining

**Exception translation** (dịch exception, Item 73) là *bắt exception của tầng thấp và ném exception phù hợp với tầng hiện tại*, để tầng trên không phụ thuộc chi tiết cài đặt. Khi làm vậy, **luôn giữ exception gốc làm `cause`**, gọi là **exception chaining** (xâu chuỗi exception):

```java
public User loadUser(long id) {
    try {
        return repository.find(id);
    } catch (java.sql.SQLException e) {
        // SAI: throw new UserLoadException("Cannot load user " + id);
        //      → mất toàn bộ stack trace và nguyên nhân gốc
        // SAI: throw new UserLoadException("Cannot load user " + id + ": " + e.getMessage());
        //      → có message gốc nhưng vẫn mất stack trace
        throw new UserLoadException("Cannot load user " + id, e); // ĐÚNG: truyền e làm cause
    }
}
```

Khi in stack trace, bạn sẽ thấy cả hai tầng:

```
UserLoadException: Cannot load user 42
    at UserService.loadUser(UserService.java:15)
    ...
Caused by: java.sql.SQLException: Connection refused
    at ...
```

Phần `Caused by:` là thông tin vô giá khi debug production: nó chỉ ra lỗi thật (DB từ chối kết nối) chứ không chỉ triệu chứng (không load được user). Với exception không có constructor nhận cause, có thể dùng `initCause()` (chỉ gọi được một lần).

### 10.3 Chi phí của exception

Tạo một exception tốn kém chủ yếu vì `fillInStackTrace()`: constructor của `Throwable` gọi method này để **duyệt toàn bộ call stack** và ghi lại từng frame. Stack càng sâu (ứng dụng Spring thường sâu hàng trăm frame) thì càng tốn. Ngoài ra, việc ném và bắt exception còn làm gián đoạn các tối ưu của JIT. Hệ quả:

1. **Không dùng exception để điều khiển luồng thông thường** (Item 69). Ví dụ tệ: dùng `Integer.parseInt` rồi bắt `NumberFormatException` để kiểm tra một chuỗi có phải số không, trong vòng lặp xử lý hàng triệu dòng.
2. Với exception nghiệp vụ được ném **với tần suất rất cao**, có thể tắt stack trace bằng constructor 4 tham số của `Throwable`:

```java
public class FastBusinessException extends RuntimeException {
    public FastBusinessException(String msg) {
        super(msg, null, false, false); // cause=null, enableSuppression=false, writableStackTrace=false
    }
}
```

3. **JVM có tối ưu `-XX:+OmitStackTraceInFastThrow`** (bật mặc định). Với các exception **ngầm định** do JVM tự ném (NPE, `ArithmeticException`, `ArrayIndexOutOfBoundsException`, `ClassCastException`...), nếu chúng bị ném lặp đi lặp lại nhiều lần ở **cùng một vị trí** trong code đã được JIT biên dịch, JVM có thể thay bằng một instance dựng sẵn **không có stack trace** để tiết kiệm. Hệ quả là log production chỉ thấy `java.lang.NullPointerException` trơ trọi, không có dòng nào. Cách xử lý: tìm lần xuất hiện **đầu tiên** trong log (lúc đó vẫn có stack trace đầy đủ), hoặc chạy với `-XX:-OmitStackTraceInFastThrow` (xem Q22).

### 10.4 Helpful NullPointerException (Java 14+)

**JEP 358** làm message của NPE chỉ rõ **biến nào** là null. Tính năng có từ Java 14 và **bật mặc định từ Java 15**:

```
Exception in thread "main" java.lang.NullPointerException:
  Cannot invoke "String.length()" because "user.address.street" is null
```

Trước đây, với dòng `user.getAddress().getStreet().length()`, bạn không biết `user`, `address` hay `street` là null. Giờ message nói thẳng.

**Khi phỏng vấn, trả lời gọn như sau:** *"Custom exception nên kế thừa RuntimeException, có error code và dữ liệu có cấu trúc, luôn có constructor nhận cause, message đủ ngữ cảnh nhưng không chứa dữ liệu nhạy cảm, và ưu tiên dùng exception chuẩn khi phù hợp. Khi dịch exception giữa các tầng phải truyền exception gốc làm cause để giữ dòng 'Caused by'. Chi phí exception chủ yếu nằm ở fillInStackTrace, nên không dùng exception cho control flow; exception tần suất cao có thể tắt stack trace. Log NPE không có stack trace thường do OmitStackTraceInFastThrow."*

---

## Phần 11: Best practices xử lý exception

Mỗi quy tắc dưới đây đi kèm lý do, vì interviewer thường hỏi "tại sao".

**1. Không nuốt exception.**

```java
try { doSomething(); } catch (Exception e) { } // TỘI ÁC: lỗi biến mất không để lại dấu vết
```

Hệ thống sẽ chạy tiếp với trạng thái sai, và khi hậu quả lộ ra ở chỗ khác, không ai biết bắt đầu từ đâu. Nếu thật sự cố ý bỏ qua, đặt tên biến là `ignored` và viết comment giải thích lý do.

**2. Không log rồi lại ném lại (log-and-rethrow).**

```java
catch (SQLException e) {
    log.error("DB error", e);
    throw new DataException("DB error", e); // tầng trên lại log lần nữa...
}
```

Cùng một lỗi bị log ở nhiều tầng, log trở nên rối và khó đếm số lỗi thật. Quy tắc: **hoặc xử lý (và log), hoặc ném lên, không làm cả hai**. Log ở **một nơi**, thường là biên của hệ thống: global handler (`@RestControllerAdvice`), consumer của message, scheduled job.

**3. Bắt exception cụ thể.** Không bắt `Exception` hay `Throwable` bừa bãi, trừ ở tầng ngoài cùng. Đặc biệt không bắt `Throwable` rồi chạy tiếp như không có gì, vì có thể bạn vừa nuốt một `OutOfMemoryError`.

**4. Xử lý `InterruptedException` đúng cách.**

```java
try {
    Thread.sleep(1000);
} catch (InterruptedException e) {
    Thread.currentThread().interrupt(); // khôi phục cờ interrupt để tầng trên biết
    throw new IllegalStateException("Interrupted", e); // hoặc return sớm
}
```

Khi `InterruptedException` được ném, JVM **xóa** cờ interrupt của thread. Nếu bạn nuốt nó, tầng trên (ví dụ thread pool đang muốn shutdown) không bao giờ biết thread đã được yêu cầu dừng. Gọi lại `interrupt()` để khôi phục cờ. Chi tiết ở phần concurrency.

**5. Fail fast.** Kiểm tra tham số ngay đầu method (`Objects.requireNonNull`, ném `IllegalArgumentException`), để lỗi xuất hiện **gần nguyên nhân** nhất, thay vì một NPE ở sâu bên dưới.

**6. Throw early, catch late.** Ném ngay khi phát hiện lỗi; bắt ở tầng **có đủ ngữ cảnh** để xử lý có ý nghĩa (thường là tầng trên cùng), không phải ở mọi tầng.

**7. Failure atomicity** (Item 76). Sau khi method ném exception, object nên ở **trạng thái như trước khi gọi**. Cách làm: kiểm tra mọi điều kiện trước khi sửa state, hoặc làm việc trên bản sao rồi mới gán.

**8. Dọn dẹp bằng try-with-resources**, không dùng finally thủ công (Phần 8.5).

**9. Ghi tài liệu cho exception** bằng `@throws` trong Javadoc, kể cả unchecked exception quan trọng (Item 74), để người gọi biết cần chuẩn bị gì.

**10. Đừng trả `null` để báo lỗi.** Ném exception hoặc dùng `Optional`/result type. `null` không mang thông tin "lỗi gì", và người gọi dễ quên kiểm tra.

**11. Không dùng exception cho control flow bình thường** (Phần 10.3).

**12. Ở biên hệ thống, ánh xạ exception thành response có cấu trúc** (HTTP status + mã lỗi). Không bao giờ để lộ stack trace ra client: vừa vô ích với họ, vừa lộ thông tin nội bộ cho kẻ tấn công.

**Khi phỏng vấn, trả lời gọn như sau:** *"Nguyên tắc của tôi: không nuốt exception; không log rồi ném lại mà chỉ log một lần ở biên hệ thống; bắt exception cụ thể; khi bắt InterruptedException thì khôi phục cờ interrupt; fail fast bằng validate đầu method; throw early catch late; dọn dẹp bằng try-with-resources; không dùng exception cho control flow; và ở biên thì ánh xạ sang response có cấu trúc, không lộ stack trace."*

---

## Phần 12: Exception trong Spring (liên hệ)

Phần này sẽ học chi tiết ở các file Spring, nhưng phỏng vấn thường nối từ câu hỏi exception sang đây.

### 12.1 `@Transactional` rollback rule (rất hay hỏi)

**Hiện tượng**: method `@Transactional` ném một checked exception, nhưng dữ liệu vẫn được lưu vào DB. Nhiều người ngạc nhiên vì nghĩ "có exception là rollback".

**Quy tắc mặc định của Spring**:
1. Rollback khi gặp **`RuntimeException` và `Error`**.
2. **Checked exception KHÔNG rollback**, transaction vẫn **commit**. Quy ước này kế thừa từ EJB: checked exception được coi là "kết quả nghiệp vụ dự kiến" (ví dụ `InsufficientFundsException` là một tình huống hợp lệ mà caller sẽ xử lý), không phải lỗi hệ thống.
3. Tùy chỉnh bằng `@Transactional(rollbackFor = Exception.class)` hoặc `noRollbackFor = ...`.

Hai tình huống liên quan:
- **Bắt exception bên trong method `@Transactional` mà không ném lại**: với Spring, method kết thúc bình thường, nên transaction **commit**.
- **Inner method `@Transactional` (propagation REQUIRED, dùng chung transaction) ném RuntimeException**: transaction bị đánh dấu **rollback-only**. Nếu outer method bắt exception đó rồi chạy tiếp, đến lúc commit Spring phát hiện cờ rollback-only và ném **`UnexpectedRollbackException`**.

Chi tiết xem file `04-spring-core/02-aop-proxy-transaction.md`.

### 12.2 Global exception handling

```java
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(InsufficientBalanceException.class)
    public ProblemDetail handleBalance(InsufficientBalanceException ex) {
        // ProblemDetail (chuẩn RFC 7807 / RFC 9457) có sẵn từ Spring Framework 6
        ProblemDetail pd = ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_ENTITY, ex.getMessage());
        pd.setProperty("errorCode", ex.getErrorCode());
        return pd;
    }

    @ExceptionHandler(Exception.class)
    public ProblemDetail handleUnexpected(Exception ex) {
        // Log đầy đủ ở đây (MỘT nơi duy nhất), trả message chung chung cho client
        return ProblemDetail.forStatusAndDetail(HttpStatus.INTERNAL_SERVER_ERROR, "Unexpected error");
    }
}
```

`@RestControllerAdvice` là một bean "bao quanh" mọi controller: khi controller ném exception, Spring tìm method `@ExceptionHandler` khớp với kiểu exception cụ thể nhất và dùng kết quả của nó làm response. Đây chính là "biên hệ thống" nơi bạn log và ánh xạ exception (quy tắc 2 và 12 ở Phần 11).

> 💡 **Liên hệ .NET**: tương đương exception-handling middleware hoặc `IExceptionHandler` của ASP.NET Core 8, và `ProblemDetail` tương ứng `ProblemDetails`.

**Khi phỏng vấn, trả lời gọn như sau:** *"Mặc định `@Transactional` chỉ rollback với RuntimeException và Error; checked exception thì commit, theo quy ước EJB, nên phải dùng `rollbackFor` hoặc thống nhất dùng unchecked exception. Bắt exception trong method mà không ném lại thì cũng commit. Inner method REQUIRED ném lỗi làm transaction thành rollback-only, outer bắt rồi chạy tiếp sẽ gặp UnexpectedRollbackException. Exception được ánh xạ tập trung bằng `@RestControllerAdvice` trả ProblemDetail."*

---

## Góc nhìn từ .NET

Ba khác biệt lớn nhất mà dev .NET cần đặc biệt chú ý:

**1. Generics: erasure vs reified.** CLR giữ nguyên thông tin kiểu generic lúc runtime: C# làm được `new T()` (với constraint `where T : new()`), `typeof(T)`, `obj is List<string>`, và `List<int>` không boxing vì JIT sinh code riêng cho value type. Java xóa kiểu, nên không làm được những điều đó, và phải dùng các kỹ thuật như truyền `Class<T>` hay super type token. Khi interviewer hỏi "Spring biết kiểu generic của repository bằng cách nào", câu trả lời là metadata trong khai báo (Phần 2.5), một khái niệm không cần thiết trong .NET.

**2. Variance: use-site vs declaration-site.** C# khai báo variance một lần trong interface (`IEnumerable<out T>`), người dùng không phải nghĩ. Java bắt bạn khai báo ở **mỗi chỗ dùng** (`? extends T`, `? super T`), nên phải thuộc PECS.

**3. Checked exception và cách ném lại.** C# không có checked exception và không có `throws`. Ngoài ra có một khác biệt tinh tế dễ trả lời sai: trong C#, `throw e;` **reset** stack trace (phải dùng `throw;`), còn trong Java, `throw e;` **giữ nguyên** stack trace, vì stack trace được ghi lúc **tạo** exception chứ không phải lúc ném (xem Q19). Và C# `using` để exception trong `Dispose` ghi đè exception gốc, còn Java gắn nó thành suppressed.

| Java | C# / .NET | Khác biệt dễ nhầm |
|---|---|---|
| Generics dùng **type erasure** | Generics được **reify** (CLR biết `List<int>` lúc runtime) | C# làm được `new T()` (với `where T : new()`), `typeof(T)`, `is List<string>`; Java thì không |
| `List<Integer>` (boxing) | `List<int>` (không boxing, JIT sinh code riêng cho value type) | |
| `<T extends Number>` | `where T : Number` (constraint) | Java không có constraint `new()`, `struct`, `class` |
| Use-site variance: `? extends T`, `? super T` | Declaration-site variance: `IEnumerable<out T>`, `IComparer<in T>`, `Action<in T>` | Java khai báo variance mỗi lần dùng (PECS); C# khai báo một lần ở interface. Kotlin có cả hai (`out`/`in`) |
| `List<?>` | Không có tương đương trực tiếp (dùng `IList` non-generic hoặc generic method) | |
| Super type token `new TypeReference<List<X>>(){}` | Không cần, dùng `typeof(List<X>)` | |
| Checked exception | **Không có** | Khác biệt lớn nhất; người từ C# hay thấy compiler "làm phiền" |
| `throws` trong signature | Không có (chỉ có XML doc `<exception>`) | |
| `Throwable` → `Error`/`Exception` | `System.Exception` là gốc | .NET không có nhánh `Error` riêng; `OutOfMemoryException`, `StackOverflowException` (không bắt được trong .NET Core) |
| try-with-resources + `AutoCloseable` | `using` + `IDisposable` | Java gắn suppressed exception; trong C# exception từ `Dispose` **ghi đè** exception gốc |
| `getSuppressed()` | Không có (`AggregateException` dùng cho tình huống khác) | |
| `catch (A \| B e)` | `catch (Exception e) when (e is A or B)` (exception filter) | C# có filter `when` không unwind stack; Java không có filter |
| `throw e;` giữ nguyên stack trace | `throw;` giữ stack, `throw e;` **reset** stack trace | Trong Java stack trace được ghi lúc tạo exception, không phải lúc ném |
| `e.getCause()` | `e.InnerException` | |
| `UncheckedIOException` | Không có | |
| `IllegalArgumentException` | `ArgumentException` | |
| `IllegalStateException` | `InvalidOperationException` | |
| `UnsupportedOperationException` | `NotSupportedException` / `NotImplementedException` | |
| `NullPointerException` | `NullReferenceException` | `Objects.requireNonNull` tương đương `ArgumentNullException.ThrowIfNull` |

---

## Câu hỏi phỏng vấn thường gặp

### Cơ bản

**Q1. Generics mang lại lợi ích gì?**
<details><summary>Đáp án</summary>

Generics cho phép compiler kiểm tra kiểu lúc compile thay vì để `ClassCastException` nổ lúc runtime, và bỏ được việc cast thủ công.

Giải thích: ngoài an toàn kiểu, generics giúp viết code tái sử dụng cho nhiều kiểu (`Repository<T, ID>`), và làm API tự mô tả (`Map<UserId, User>` rõ nghĩa hơn `Map`). Lỗi được phát hiện ngay tại chỗ bỏ sai kiểu vào, không phải ở chỗ lấy ra cách đó hàng nghìn dòng. Xem Phần 1.

**Điểm cộng**: nhắc generics được cài bằng type erasure nên không có chi phí runtime riêng, nhưng vẫn có chi phí boxing khi dùng với primitive.

</details>

**Q2. Type erasure là gì?**
<details><summary>Đáp án</summary>

Type erasure là cách Java cài generics: compiler kiểm tra kiểu rồi xóa type argument khỏi bytecode, thay `T` bằng bound (thường là `Object`), chèn cast ở nơi dùng và sinh bridge method khi cần.

Giải thích: mục đích là tương thích ngược với code và JVM trước Java 5. Hệ quả: không `new T()`, không `new T[]`, không `instanceof List<String>`, không overload chỉ khác type argument, không có `List<String>.class`, và `new ArrayList<String>().getClass() == new ArrayList<Integer>().getClass()`. Xem Phần 2.

**Điểm cộng**: biết metadata generic trong khai báo vẫn còn (đọc bằng `getGenericSuperclass`), là nền tảng của super type token trong Jackson và Spring.

</details>

**Q3. Checked và unchecked exception khác nhau thế nào?**
<details><summary>Đáp án</summary>

Checked exception (con của `Exception` nhưng không thuộc nhánh `RuntimeException`) bắt buộc phải `catch` hoặc khai báo `throws`; unchecked (`RuntimeException`, `Error`) thì không.

Giải thích: checked dành cho lỗi có thể phục hồi, nằm ngoài tầm kiểm soát của chương trình (I/O, mạng); unchecked thường là lỗi lập trình (tham số sai, null). Xem Phần 7.

**Điểm cộng**: nêu quan điểm thực tế: Spring dùng unchecked (`DataAccessException`), checked exception không hợp với lambda, và checked exception mặc định không làm `@Transactional` rollback.

</details>

**Q4. `Error` và `Exception` khác nhau thế nào? Có nên bắt `Error`?**
<details><summary>Đáp án</summary>

`Error` báo lỗi nghiêm trọng của JVM hoặc môi trường (OOM, StackOverflow, LinkageError) mà ứng dụng thường không phục hồi được, nên không nên bắt; `Exception` là lỗi ứng dụng có thể xử lý.

Giải thích: có thể bắt `Error` (qua `Throwable`) ở tầng ngoài cùng chỉ để log và shutdown có kiểm soát. Sau OOM, trạng thái ứng dụng có thể không còn nhất quán (một thao tác dở dang ở đâu đó), nên thường cấu hình `-XX:+ExitOnOutOfMemoryError` để process thoát và container restart, kèm `-XX:+HeapDumpOnOutOfMemoryError` để có dữ liệu phân tích. Xem Phần 6.

**Điểm cộng**: nhắc rằng tiếp tục chạy sau OOM là nguy hiểm hơn là chết hẳn.

</details>

**Q5. `finally` có luôn chạy không?**
<details><summary>Đáp án</summary>

Gần như luôn, kể cả khi try có `return`, `break`, `continue` hoặc ném exception.

Giải thích: không chạy khi gọi `System.exit()` hoặc `Runtime.halt()`, JVM crash hoặc bị kill, daemon thread bị dừng khi JVM thoát, hoặc try bị treo vô hạn. Xem Phần 8.2.

**Điểm cộng**: chủ động nhắc bẫy `return` trong finally nuốt exception (Phần 8.3).

</details>

**Q6. try-with-resources là gì? Yêu cầu gì?**
<details><summary>Đáp án</summary>

Là cú pháp Java 7 tự động gọi `close()` cho các resource implement `AutoCloseable`, kể cả khi có exception.

Giải thích: resource được đóng theo thứ tự ngược với khai báo; exception từ `close()` được gắn làm suppressed vào exception chính thay vì che mất nó; `catch`/`finally` chạy sau khi đã đóng. Java 9 cho phép dùng biến effectively final khai báo từ trước (`try (conn) {...}`). Xem Phần 9.

**Điểm cộng**: so sánh với `using` của C#, nơi exception trong `Dispose` ghi đè exception gốc.

</details>

**Q7. `throw` và `throws` khác nhau thế nào?**
<details><summary>Đáp án</summary>

`throw` là câu lệnh ném một instance exception; `throws` là phần khai báo trong signature method, liệt kê các exception mà method có thể ném.

Giải thích: `throws` bắt buộc với checked exception; có thể ghi thêm unchecked exception để làm tài liệu, nhưng compiler không yêu cầu. Ví dụ `void read() throws IOException { ... throw new IOException("x"); }`.

**Điểm cộng**: nhắc method override không được khai báo `throws` checked exception rộng hơn method gốc.

</details>

**Q8. `ClassNotFoundException` khác `NoClassDefFoundError` thế nào?**
<details><summary>Đáp án</summary>

`ClassNotFoundException` (checked) xảy ra khi nạp class động bằng tên mà không thấy; `NoClassDefFoundError` (Error) xảy ra khi class có lúc compile nhưng thiếu lúc runtime, hoặc class từng khởi tạo thất bại.

Giải thích: xem Phần 6.2. Tình huống hay gặp khi debug: `NoClassDefFoundError: Could not initialize class X` thì phải kéo log lên tìm `ExceptionInInitializerError` đầu tiên, vì static initializer của X đã ném exception ở lần đầu.

**Điểm cộng**: nhắc nguyên nhân thường gặp của `NoClassDefFoundError` trong thực tế là xung đột phiên bản dependency (hai jar khác phiên bản của cùng thư viện).

</details>

**Q9. Wildcard `?` là gì? `List<?>` khác `List<Object>` ra sao?**
<details><summary>Đáp án</summary>

`?` là "một kiểu nào đó chưa biết". `List<?>` nhận được bất kỳ `List<X>` nào nhưng chỉ đọc ra `Object` và chỉ thêm được `null`; `List<Object>` chỉ nhận đúng `List<Object>` (do invariance) nhưng thêm được mọi object.

Giải thích: `List<?>` hợp cho method chỉ cần đọc chung chung (như in ra); `List<Object>` hợp khi thật sự cần một list chứa hỗn hợp. Raw `List` thì khác cả hai: tắt kiểm tra kiểu. Xem Phần 4.5.

**Điểm cộng**: nêu bảng ba cột `List<Object>` / `List<?>` / raw `List`.

</details>

**Q10. Tại sao `List<Integer>` không phải là subtype của `List<Number>`?**
<details><summary>Đáp án</summary>

Vì nếu cho phép thì có thể gán `List<Integer>` cho biến `List<Number>` rồi `add(3.14)`, làm list Integer chứa Double và phá vỡ an toàn kiểu.

Giải thích: generic là invariant để chặn vấn đề này ngay lúc compile. Mảng thì covariant (`Integer[]` là con của `Number[]`) và phải trả giá bằng kiểm tra lúc runtime (`ArrayStoreException`). Muốn linh hoạt thì dùng `List<? extends Number>`. Xem Phần 1.5.

**Điểm cộng**: liên hệ Effective Java Item 28 "ưu tiên List hơn array".

</details>

### Trung cấp

**Q11. Giải thích PECS với ví dụ.**
<details><summary>Đáp án</summary>

PECS là Producer Extends, Consumer Super: tham số mà method **đọc** từ đó dùng `? extends T`, tham số mà method **ghi** vào dùng `? super T`.

Giải thích: ví dụ `Collections.copy(List<? super T> dest, List<? extends T> src)`, hay `Collections.max(Collection<? extends T>)` với `T extends Comparable<? super T>`. Lợi ích là API linh hoạt: `pushAll(List<Integer>)` vào `Stack<Number>`, sort `List<Apple>` bằng `Comparator<Fruit>`. Xem Phần 4.3.

**Điểm cộng**: so sánh với `out`/`in` của C#/Kotlin (declaration-site variance); nhắc quy tắc không dùng wildcard ở kiểu trả về.

</details>

**Q12. Bridge method là gì?**
<details><summary>Đáp án</summary>

Bridge method là method synthetic do compiler sinh ra để giữ đa hình sau type erasure.

Giải thích: class implement `Comparable<String>` có `compareTo(String)`; sau erasure interface chỉ còn `compareTo(Object)`, nên compiler sinh thêm `compareTo(Object)` để cast rồi gọi `compareTo(String)`. Bridge method cũng được sinh cho covariant return type. Kiểm tra bằng `javap -p` hoặc `Method.isBridge()`. Xem Phần 2.3.

**Điểm cộng**: nhắc bridge method có thể gây bất ngờ khi dùng reflection hoặc AOP, và Spring có `BridgeMethodResolver` để xử lý.

</details>

**Q13. Làm sao lấy được `Class<T>` hay kiểu generic lúc runtime?**
<details><summary>Đáp án</summary>

Có ba cách: truyền tường minh `Class<T>`, dùng super type token, hoặc đọc từ khai báo có type argument cụ thể.

Giải thích:
1. **Type token**: truyền `Class<T>` vào, ví dụ `repo.find(User.class, id)`. Hạn chế: không biểu diễn được `List<User>`.
2. **Super type token**: lớp con ẩn danh `new TypeReference<List<User>>() {}`, rồi đọc `getGenericSuperclass()`.
3. **Đọc từ khai báo** field/method/superclass có type argument cụ thể: Spring Data đọc `JpaRepository<User, Long>`; Spring có tiện ích `ResolvableType`, `GenericTypeResolver`.

Xem Phần 2.5.

**Điểm cộng**: giải thích được vì sao cần dấu `{}` (để tạo lớp con, nơi kiểu được ghi vào khai báo superclass).

</details>

**Q14. Kết quả của đoạn code sau?**
```java
static int f() {
    int x = 10;
    try { return x; } finally { x = 20; }
}
```
<details><summary>Đáp án</summary>

Trả về `10`.

Giải thích: giá trị của biểu thức `return` được lưu vào một chỗ tạm trước khi finally chạy; gán lại biến local trong finally không ảnh hưởng chỗ tạm đó. Nhưng nếu return một object mutable và finally sửa nội dung object, caller sẽ thấy thay đổi. Nếu finally có `return 20` thì kết quả là 20 (và exception, nếu có, bị nuốt). Xem Phần 8.4.

**Điểm cộng**: liên hệ với pass-by-value: thứ được chốt là giá trị (với primitive) hoặc reference (với object).

</details>

**Q15. Suppressed exception là gì?**
<details><summary>Đáp án</summary>

Là exception phụ bị "đè" bởi exception chính, được gắn vào exception chính qua `addSuppressed()` và lấy ra bằng `getSuppressed()` (Java 7).

Giải thích: try-with-resources tự động làm điều này khi `close()` ném lỗi trong lúc đã có exception từ thân try, nên lỗi gốc không bị mất. Stack trace in ra hiển thị dòng `Suppressed: ...`. Bạn cũng có thể dùng thủ công khi cần gom nhiều lỗi dọn dẹp vào một exception. Xem Phần 9.3.

**Điểm cộng**: chỉ ra được thứ tự suppressed tương ứng thứ tự đóng (ngược thứ tự khai báo).

</details>

**Q16. Bạn xử lý checked exception trong lambda/stream thế nào?**
<details><summary>Đáp án</summary>

Thường bọc nó trong unchecked exception (giữ cause), hoặc tách logic ra method riêng xử lý lỗi.

Giải thích bốn cách:
1. Bọc trong unchecked (`UncheckedIOException` hoặc runtime exception riêng), giữ cause, có thể unwrap ở ngoài.
2. Viết functional interface riêng có `throws`, kèm helper `unchecked(...)` để chuyển đổi.
3. Tách logic ra method riêng tự xử lý exception, trả về `Optional` hoặc result type.
4. Dùng vòng `for` thường nếu xử lý lỗi phức tạp.

Tránh "sneaky throw" (lợi dụng erasure để ném checked exception mà không khai báo) trong code nghiệp vụ: khó hiểu, và không `catch` trực tiếp được vì compiler không biết method có ném. Xem Phần 7.3.

**Điểm cộng**: nhắc `Files.lines()` tự ném `UncheckedIOException` khi đọc lỗi giữa chừng.

</details>

**Q17. Tại sao không nên dùng raw type?**
<details><summary>Đáp án</summary>

Vì raw type tắt hoàn toàn kiểm tra kiểu: có thể thêm phần tử sai kiểu, và `ClassCastException` xuất hiện xa nơi gây lỗi (heap pollution).

Giải thích: raw type còn "lây": gọi method trên biến raw type thì mọi generic trong signature của method đó đều bị xóa, kể cả những generic không liên quan tới type parameter của class. Chỉ dùng raw cho class literal (`List.class`). Xem Phần 5.1.

**Điểm cộng**: nhắc Effective Java Item 26.

</details>

**Q18. Thiết kế exception hierarchy cho một service như thế nào?**
<details><summary>Đáp án</summary>

Một base exception unchecked có error code, các nhánh con theo loại phản hồi, và một global handler ánh xạ sang HTTP.

Giải thích:
- Base `AppException extends RuntimeException` có `errorCode`.
- Các nhánh theo loại phản hồi: `NotFoundException` (404), `ValidationException` (400), `ConflictException` (409), `BusinessRuleException` (422), `ExternalServiceException` (502/503, có thể retry).
- Global handler ánh xạ sang HTTP/ProblemDetail; log mức WARN cho lỗi nghiệp vụ, ERROR cho lỗi hệ thống.
- Exception mang dữ liệu có cấu trúc; message không chứa dữ liệu nhạy cảm.
- Phân biệt retryable và non-retryable để cấu hình Spring Retry/Resilience4j.

Xem Phần 10.1 và 12.2.

**Điểm cộng**: giải thích vì sao phân nhánh theo **cách xử lý** (status code, retry hay không) chứ không theo từng tình huống nghiệp vụ.

</details>

**Q19. `throw e` có làm mất stack trace gốc như C# không?**
<details><summary>Đáp án</summary>

Không. Trong Java, stack trace được ghi khi **tạo** exception, không phải khi ném, nên `throw e` giữ nguyên stack trace gốc.

Giải thích: constructor của `Throwable` gọi `fillInStackTrace()`. `throw e` ném lại **cùng object**, nên stack trace không đổi. Trong C#, `throw e;` reset stack trace còn `throw;` giữ nguyên. Trong Java, stack gốc chỉ mất khi bạn tạo exception mới **mà không truyền cause**.

**Điểm cộng**: nhắc nếu muốn thì vẫn có thể gọi `fillInStackTrace()` thủ công để ghi lại stack tại điểm ném lại, nhưng hiếm khi cần.

</details>

**Q20. `@SafeVarargs` dùng để làm gì?**
<details><summary>Đáp án</summary>

`@SafeVarargs` là lời cam kết của tác giả rằng method varargs generic không ghi vào mảng varargs và không làm lộ mảng đó, để tắt cảnh báo heap pollution cho người gọi.

Giải thích: varargs generic (`T...`) tạo ra một mảng mà kiểu phần tử đã bị erase, có thể gây heap pollution, nên compiler cảnh báo ở cả nơi khai báo lẫn nơi gọi. Annotation chỉ áp dụng cho method không override được (`static`, `final`, `private` từ Java 9) và constructor. Xem Phần 5.2.

**Điểm cộng**: nhắc `List.of`, `Arrays.asList`, `Stream.of` đều có `@SafeVarargs`.

</details>

### Senior

**Q21. Vì sao method `@Transactional` ném checked exception lại không rollback? Làm sao xử lý nhất quán trong dự án?**
<details><summary>Đáp án</summary>

Vì Spring theo quy ước EJB: checked exception được coi là kết quả nghiệp vụ dự kiến nên commit, unchecked là lỗi hệ thống nên rollback. Xử lý nhất quán bằng cách dùng unchecked cho lỗi nghiệp vụ, hoặc một meta-annotation có `rollbackFor = Exception.class`.

Giải thích: `RuleBasedTransactionAttribute` kiểm tra `rollbackOn(Throwable)`, mặc định là `ex instanceof RuntimeException || ex instanceof Error`. Hai chiến lược: (1) dùng unchecked exception cho mọi lỗi nghiệp vụ (phổ biến nhất); (2) tạo meta-annotation, ví dụ `@MyTransactional` chứa `@Transactional(rollbackFor = Exception.class)`, và dùng thống nhất. Xem Phần 12.1.

**Điểm cộng**: nhắc thêm hai bẫy liên quan: bắt exception trong method mà không ném lại thì commit; self-invocation bỏ qua proxy nên không có transaction nào cả.

</details>

**Q22. Log production chỉ có `java.lang.NullPointerException` không có stack trace. Vì sao và xử lý ra sao?**
<details><summary>Đáp án</summary>

Thường do tối ưu `OmitStackTraceInFastThrow` của JIT: exception ngầm định bị ném lặp lại nhiều lần ở cùng vị trí trong code đã biên dịch được thay bằng instance dựng sẵn không có stack trace.

Giải thích: xử lý bằng cách tìm lần xuất hiện **đầu tiên** trong log (lúc đó vẫn có stack trace), hoặc restart với `-XX:-OmitStackTraceInFastThrow`. Ngoài ra hãy kiểm tra code có log `e.getMessage()` thay vì truyền `e` vào logger (`log.error("msg", e)`), đây là nguyên nhân phổ biến khác làm mất stack trace. Xem Phần 10.3.

**Điểm cộng**: với Java 15+, nhắc helpful NPE message sẽ chỉ rõ biến nào null nếu có stack trace đầy đủ.

</details>

**Q23. So sánh cách tiếp cận lỗi bằng exception với result type (Either/Result).**
<details><summary>Đáp án</summary>

Exception tách luồng lỗi khỏi luồng chính và tự lan qua stack; result type đưa lỗi vào kiểu trả về để buộc xử lý. Thực tế dùng exception cho lỗi ngoại lệ, result type/Optional cho kết quả nghiệp vụ dự kiến.

Giải thích:
- **Exception**: tách luồng lỗi, lan tự động, có stack trace; nhưng ẩn khỏi signature (với unchecked), tốn chi phí, khó compose trong pipeline async/functional.
- **Result type** (sealed interface `Result<T> permits Ok, Err` từ Java 17+, `Either` của Vavr, `CompletableFuture` với `exceptionally`): lỗi hiển thị trong kiểu trả về, buộc người gọi xử lý, compose tốt; nhưng dài dòng hơn, không có stack trace, và Java thiếu cú pháp hỗ trợ (như toán tử `?` của Rust).

Thực tế: exception cho lỗi ngoại lệ/lỗi hệ thống; result type hoặc Optional cho kết quả nghiệp vụ xảy ra thường xuyên (validate nhiều lỗi cùng lúc, tìm không thấy).

**Điểm cộng**: chỉ ra sealed interface + switch pattern matching (Java 21) làm result type trong Java dễ dùng hơn nhiều.

</details>

**Q24. Viết method generic trả về phần tử lớn nhất của một collection. Giải thích signature.**
<details><summary>Đáp án</summary>

```java
public static <T extends Comparable<? super T>> T max(java.util.Collection<? extends T> coll) {
    java.util.Iterator<? extends T> it = coll.iterator();
    T best = it.next(); // NoSuchElementException nếu rỗng, giống Collections.max
    while (it.hasNext()) {
        T x = it.next();
        if (x.compareTo(best) > 0) best = x;
    }
    return best;
}
```

Giải thích signature:
- `T extends Comparable<? super T>`: T so sánh được với chính nó hoặc thông qua kiểu cha (ví dụ `ScheduledFuture` kế thừa `Delayed`, mà `Delayed` extends `Comparable<Delayed>`).
- `Collection<? extends T>`: collection là producer, nên dùng extends.

Xem Phần 3.3.

**Điểm cộng**: nhắc JDK viết `<T extends Object & Comparable<? super T>>` để erasure của kiểu trả về là `Object`, giữ tương thích nhị phân với phiên bản trước Java 5.

</details>

**Q25. Vì sao không thể tạo `new T[]` nhưng `ArrayList<T>` vẫn hoạt động?**
<details><summary>Đáp án</summary>

Vì mảng cần biết kiểu phần tử lúc runtime mà T đã bị erase; còn `ArrayList` lưu nội bộ bằng `Object[]` và cast khi trả ra.

Giải thích: mảng được reify, phải biết kiểu phần tử để kiểm tra `ArrayStoreException` mỗi lần ghi. `ArrayList` lưu `Object[] elementData` và cast `(E) elementData[i]` khi trả ra; đây là unchecked cast nhưng an toàn vì chỉ có thể add phần tử kiểu E. Method `toArray(T[] a)` nhận mảng từ caller để biết kiểu runtime; Java 11 có thêm `toArray(IntFunction<T[]>)`, ví dụ `list.toArray(String[]::new)`.

**Điểm cộng**: liên hệ Phần 2.4 (cách tạo mảng generic bằng `Array.newInstance`).

</details>

**Q26. Exception trong thread pool/CompletableFuture bị "biến mất". Vì sao?**
<details><summary>Đáp án</summary>

Vì exception được lưu vào `Future` thay vì ném ra, và chỉ lộ ra khi có ai đó lấy kết quả.

Giải thích từng trường hợp:
- `executor.submit(task)`: exception được bắt và lưu trong `Future`; chỉ lộ ra khi gọi `future.get()` (bọc trong `ExecutionException`). Không gọi `get` thì lỗi mất im lặng.
- `executor.execute(task)`: exception lan ra thread, tới `UncaughtExceptionHandler` (mặc định in ra stderr); worker thread chết và được thay bằng thread mới.
- `CompletableFuture`: exception lưu trong future (bọc trong `CompletionException`); phải xử lý bằng `exceptionally`, `handle`, `whenComplete`, hoặc `join`.
- Method `@Async` trả `void`: dùng `AsyncUncaughtExceptionHandler`.

Giải pháp: luôn quan sát kết quả future, đặt `UncaughtExceptionHandler` qua `ThreadFactory`, và log trong task.

**Điểm cộng**: chỉ ra đây là lỗi hay gặp khi gọi `submit` "fire-and-forget".

</details>

**Q27. Phân tích ưu nhược của việc dùng exception để kiểm soát luồng nghiệp vụ (ví dụ ném `NotFoundException` từ service).**
<details><summary>Đáp án</summary>

Ném `NotFoundException` từ service rồi để global handler ánh xạ sang 404 là pattern phổ biến và chấp nhận được, nhưng cần cân nhắc tần suất và tác động lên transaction.

Giải thích:
- Ưu: code gọn, nhất quán, controller không phải kiểm tra null.
- Nếu tần suất rất cao (ví dụ kiểm tra cache miss hàng nghìn lần mỗi giây) thì chi phí stack trace đáng kể; dùng `Optional` hoặc tắt stack trace.
- Không dùng exception thay cho `if` trong vòng lặp (parse số, kiểm tra tồn tại).
- Exception nghiệp vụ unchecked trong `@Transactional` sẽ gây rollback, đôi khi không mong muốn (ví dụ vẫn muốn lưu audit log); dùng `noRollbackFor` hoặc ghi audit bằng `REQUIRES_NEW`.

**Điểm cộng**: phân biệt "không tìm thấy là lỗi của request" (404, exception hợp lý) với "không tìm thấy là kết quả bình thường" (Optional).

</details>

**Q28. Khi nào nên dùng `UncheckedIOException` và khi nào giữ `IOException`?**
<details><summary>Đáp án</summary>

Giữ `IOException` ở API tầng thấp nơi caller có thể làm gì đó; bọc thành `UncheckedIOException` khi đi qua API không cho phép checked exception hoặc khi tầng trên không thể phục hồi.

Giải thích: thư viện I/O nên giữ `IOException` (checked) để caller có thể retry hay chọn file khác. Bọc thành `UncheckedIOException` khi đi qua lambda, `Iterator`, `Stream` (ví dụ stream của `Files.lines()` ném `UncheckedIOException` khi đọc lỗi giữa chừng), hoặc khi tầng trên không có cách phục hồi. Luôn giữ cause.

**Điểm cộng**: nhắc ở tầng ngoài có thể `catch (UncheckedIOException e)` rồi xử lý `e.getCause()`.

</details>

---

## Bẫy thường gặp & câu hỏi follow-up

1. **`return` trong finally.**
   - (a) Sai hay gặp: nghĩ finally chỉ để dọn dẹp, `return` ở đó vô hại.
   - (b) Vì sao sai: `return` trong finally ghi đè kết quả của try và nuốt mất exception.
   - (c) Đúng: không bao giờ return/throw trong finally; follow-up "exception trong try đi đâu?" thì trả lời là bị nuốt hoàn toàn.

2. **"Java generics giống C# generics".**
   - (a) Sai hay gặp: coi hai bên như nhau.
   - (b) Vì sao sai: Java dùng erasure, C# reify ở runtime.
   - (c) Đúng: nói rõ khác biệt; follow-up "vậy Spring biết kiểu generic của repository bằng cách nào?" thì trả lời bằng metadata trong khai báo và `getGenericSuperclass`.

3. **Nghĩ `? extends` cho phép add.**
   - (a) Sai hay gặp: `List<? extends Number> l; l.add(1);`.
   - (b) Vì sao sai: list có thể thực chất là `List<Double>`.
   - (c) Đúng: chỉ add được `null`; muốn add thì dùng `? super Integer`.

4. **`List<Object>` nhận được `List<String>`?**
   - (a) Sai hay gặp: "được, vì String là Object".
   - (b) Vì sao sai: generic là invariant.
   - (c) Đúng: không; dùng `List<?>` hoặc `List<? extends Object>` nếu cần nhận mọi list.

5. **Overload `void f(List<String>)` và `void f(List<Integer>)`.**
   - (a) Sai hay gặp: nghĩ đây là hai overload hợp lệ.
   - (b) Vì sao sai: sau erasure cả hai đều là `f(List)`.
   - (c) Đúng: lỗi compile "name clash"; đặt tên method khác nhau.

6. **Bắt `Exception` rồi `e.printStackTrace()`.**
   - (a) Sai hay gặp: dùng `printStackTrace()` hoặc `log.error(e.getMessage())`.
   - (b) Vì sao sai: in ra stderr không đi vào hệ thống log; chỉ log message thì mất stack trace.
   - (c) Đúng: dùng logger và truyền chính `e`: `log.error("Context...", e)`.

7. **Checked exception không rollback `@Transactional`.**
   - (a) Sai hay gặp: "có exception là rollback".
   - (b) Vì sao sai: mặc định chỉ rollback với RuntimeException và Error.
   - (c) Đúng: nêu quy tắc và cách sửa bằng `rollbackFor`; gần như chắc chắn bị hỏi ở vòng Spring.

8. **`catch (Exception e)` có bắt được `StackOverflowError`?**
   - (a) Sai hay gặp: "có, vì bắt mọi lỗi".
   - (b) Vì sao sai: `Error` không phải con của `Exception`.
   - (c) Đúng: không; `catch (Throwable t)` thì có.

9. **Thứ tự đóng resource trong try-with-resources.**
   - (a) Sai hay gặp: "đóng theo thứ tự khai báo".
   - (b) Vì sao sai: resource sau thường phụ thuộc resource trước.
   - (c) Đúng: đóng theo thứ tự ngược với khai báo.

10. **`catch` trong try-with-resources chạy trước hay sau close?**
    - (a) Sai hay gặp: "trước, rồi mới đóng".
    - (b) Vì sao sai: đặc tả quy định resource đóng trước.
    - (c) Đúng: sau; trong catch resource đã đóng rồi.

11. **Nuốt `InterruptedException`.**
    - (a) Sai hay gặp: `catch (InterruptedException e) {}`.
    - (b) Vì sao sai: cờ interrupt đã bị xóa, tầng trên không biết thread được yêu cầu dừng.
    - (c) Đúng: gọi `Thread.currentThread().interrupt()` rồi thoát hoặc ném lại.

12. **`static <T> T cast(Object o) { return (T) o; }`.**
    - (a) Sai hay gặp: nghĩ cast này kiểm tra kiểu.
    - (b) Vì sao sai: sau erasure đó là cast sang `Object`, không kiểm tra gì.
    - (c) Đúng: lỗi chỉ xảy ra ở nơi gán kết quả vào biến kiểu cụ thể; dùng `Class<T>.cast(o)` nếu muốn kiểm tra thật.

13. **Exception trong static initializer.**
    - (a) Sai hay gặp: đi tìm jar thiếu khi thấy `NoClassDefFoundError`.
    - (b) Vì sao sai: có thể class đã từng khởi tạo thất bại.
    - (c) Đúng: lần đầu là `ExceptionInInitializerError`, các lần sau là `NoClassDefFoundError: Could not initialize class`; tìm lỗi đầu tiên trong log.

14. **Override method và checked exception.**
    - (a) Sai hay gặp: "method override được ném thêm checked exception".
    - (b) Vì sao sai: người gọi qua kiểu cha chỉ chuẩn bị cho các exception của method cha.
    - (c) Đúng: không được ném checked exception rộng hơn, nhưng được ném ít hơn hoặc bất kỳ unchecked nào.

15. **`Optional` thay cho exception?**
    - (a) Sai hay gặp: dùng Optional cho mọi tình huống lỗi.
    - (b) Vì sao sai: Optional chỉ nói "không có giá trị", không mang thông tin lỗi gì.
    - (c) Đúng: dùng Optional khi "không có" là kết quả bình thường; lỗi cần thông tin thì dùng exception hoặc result type.

---

## Bài tập thực hành

1. **Erasure**: viết class `Box<T extends Comparable<T>>` và một class implement `Comparator<String>`; dùng `javap -c -p` xem bytecode sau erasure và bridge method. Dùng reflection liệt kê các method có `isBridge()`.
2. **PECS**: cài đặt `MyStack<E>` với `pushAll(Iterable<? extends E>)` và `popAll(Collection<? super E>)`. Viết code chứng minh: bỏ wildcard thì `pushAll(List<Integer>)` vào `MyStack<Number>` không compile.
3. **Super type token**: viết `TypeRef<T>` như Phần 2.5, in ra kiểu của `new TypeRef<Map<String, List<Integer>>>() {}`. Dùng Jackson đọc JSON thành `List<UserDto>` bằng `TypeReference`.
4. **finally & suppressed**: viết các hàm minh họa: return trong finally, sửa biến trong finally, resource ném lỗi khi close; in `getSuppressed()`.
5. **Exception hierarchy + Spring**: tạo Spring Boot app nhỏ với `BusinessException`, `NotFoundException`, `@RestControllerAdvice` trả `ProblemDetail`. Viết một method `@Transactional` ném checked exception và kiểm chứng dữ liệu vẫn được commit; sửa bằng `rollbackFor`.
6. **Chi phí exception**: dùng JMH đo chi phí tạo exception có stack trace và không có (`writableStackTrace=false`) ở độ sâu stack 10 và 100.

---

## Tài liệu tham khảo

- Java Tutorials – Generics và Exceptions (Oracle): https://docs.oracle.com/javase/tutorial/
- The Java Language Specification (chương Types, Exceptions): https://docs.oracle.com/javase/specs/
- Java SE 21 API: https://docs.oracle.com/en/java/javase/21/docs/api/
- Dev.java – Learn Java: https://dev.java/learn/
- JEP 358 (Helpful NullPointerExceptions): https://openjdk.org/jeps/358
- Joshua Bloch – *Effective Java*, 3rd Edition (chương 5 Generics, chương 10 Exceptions)
- Maurice Naftalin, Philip Wadler – *Java Generics and Collections*
- Spring Framework Reference – Transaction Management: https://docs.spring.io/spring-framework/reference/
