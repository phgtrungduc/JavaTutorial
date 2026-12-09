# Java Core — bản rút gọn

> Đọc trong khoảng 70–80 phút. Bản đầy đủ (4 file): [OOP & ngôn ngữ cơ bản](../01-java-core/01-oop-va-ngon-ngu-co-ban.md), [Collections](../01-java-core/02-collections-framework.md), [Generics & Exceptions](../01-java-core/03-generics-exceptions.md), [Java 8 → 21](../01-java-core/04-java8-den-21-features.md). Code chạy thử: [01-java-core/examples/](../01-java-core/examples/README.md) (mọi ví dụ chạy thẳng được bằng `java <đường-dẫn-file>.java` từ thư mục gốc repo).

## Mục lục

- [1. Pass-by-value](#1-pass-by-value)
- [2. equals và hashCode](#2-equals-và-hashcode)
- [3. String: immutable, String pool, StringBuilder](#3-string-immutable-string-pool-stringbuilder)
- [4. Overloading, overriding và composition over inheritance](#4-overloading-overriding-và-composition-over-inheritance)
- [5. Interface vs abstract class](#5-interface-vs-abstract-class)
- [6. Autoboxing và Integer cache](#6-autoboxing-và-integer-cache)
- [7. ArrayList vs LinkedList](#7-arraylist-vs-linkedlist)
- [8. HashMap bên trong hoạt động thế nào](#8-hashmap-bên-trong-hoạt-động-thế-nào)
- [9. Fail-fast iterator và ConcurrentModificationException](#9-fail-fast-iterator-và-concurrentmodificationexception)
- [10. Immutable và unmodifiable collection](#10-immutable-và-unmodifiable-collection)
- [11. Generics: invariance và type erasure](#11-generics-invariance-và-type-erasure)
- [12. Wildcard và PECS](#12-wildcard-và-pecs)
- [13. Checked vs unchecked exception](#13-checked-vs-unchecked-exception)
- [14. Bẫy của finally và try-with-resources](#14-bẫy-của-finally-và-try-with-resources)
- [15. Lambda, functional interface, method reference](#15-lambda-functional-interface-method-reference)
- [16. Stream API và Collectors](#16-stream-api-và-collectors)
- [17. Optional dùng đúng cách](#17-optional-dùng-đúng-cách)
- [18. Record, sealed và pattern matching](#18-record-sealed-và-pattern-matching)
- [19. Virtual threads (nhắc ngắn)](#19-virtual-threads-nhắc-ngắn)
- [Câu hỏi phỏng vấn hay gặp nhất](#câu-hỏi-phỏng-vấn-hay-gặp-nhất)
- [Bẫy kinh điển (tóm tắt)](#bẫy-kinh-điển-tóm-tắt)
- [Checklist trước buổi phỏng vấn](#checklist-trước-buổi-phỏng-vấn)

---

## 1. Pass-by-value

Rất nhiều người tin rằng "Java truyền object theo tham chiếu", và đó chính là câu trả lời sai mà interviewer chờ để bắt lỗi. **Pass-by-value** (truyền theo giá trị) nghĩa là khi gọi method, giá trị của đối số được **copy** vào tham số; **pass-by-reference** nghĩa là tham số là "bí danh" của biến gốc, gán lại tham số thì biến gốc đổi theo (như `ref` của C#). Java **luôn** pass-by-value.

Điều gây nhầm lẫn nằm ở chỗ *cái gì* được copy. Với primitive (`int`, `long`...), giá trị số được copy. Với object, biến của bạn không chứa object mà chứa một **reference** (hiểu như "địa chỉ" trỏ tới object trên heap), và thứ được copy là giá trị của reference đó. Hệ quả là có hai tình huống trông như ngược nhau:

```java
static void mutate(StringBuilder sb)   { sb.append(" world"); }       // sửa object mà cả hai biến cùng trỏ tới
static void reassign(StringBuilder sb) { sb = new StringBuilder("new"); } // chỉ gán lại BẢN COPY của reference

var sb = new StringBuilder("hello");
reassign(sb); System.out.println(sb); // hello       → người gọi không thấy
mutate(sb);   System.out.println(sb); // hello world → người gọi thấy
```

Khi gọi `mutate`, có hai biến (một ở caller, một ở method) cùng chứa một địa chỉ, nên `append` đi theo địa chỉ và sửa đúng object mà caller đang giữ. Khi gọi `reassign`, dòng gán chỉ ghi địa chỉ mới vào biến tham số; biến của caller vẫn giữ địa chỉ cũ. Câu nói chính xác là **"Java truyền reference theo giá trị"**. Cách chứng minh gọn nhất: trong Java không thể viết được hàm `swap(a, b)` hoán đổi hai biến của người gọi.

> 💡 Liên hệ .NET: C# mặc định cũng truyền reference theo giá trị, nhưng có thêm `ref`/`out`. Java không có tương đương; muốn trả nhiều giá trị thì dùng một `record`.

**Trả lời phỏng vấn:** *"Java luôn pass-by-value. Với object, giá trị được copy là reference, nên method có thể sửa nội dung object và người gọi thấy thay đổi, nhưng nếu method gán tham số sang object khác thì người gọi không bị ảnh hưởng. Bằng chứng là không viết được hàm swap hai object. Java không có `ref`/`out`, muốn trả nhiều giá trị thì dùng record."*

▶ Chạy thử: [`oop/PassByValueDemo.java`](../01-java-core/examples/src/main/java/com/tutorial/javacore/oop/PassByValueDemo.java) — swap không chạy, đổi state thì caller thấy, gán lại tham số thì không.
📖 Chi tiết: [Phần 2 bản full](../01-java-core/01-oop-va-ngon-ngu-co-ban.md#phần-2-pass-by-value-trong-java)

---

## 2. equals và hashCode

Mặc định, `equals` của `Object` so sánh **reference** (giống `==`), còn `hashCode` trả về **identity hash** gắn với chính object đó. Muốn hai object "bằng nhau theo nội dung" thì phải override, và đây là chỗ hay sai nhất: override `equals` mà quên `hashCode`.

```java
class Point {
    final int x, y;
    Point(int x, int y) { this.x = x; this.y = y; }
    @Override public boolean equals(Object o) {
        return o instanceof Point p && x == p.x && y == p.y;
    }
    // QUÊN hashCode!
}
var set = new HashSet<Point>();
set.add(new Point(1, 2));
set.contains(new Point(1, 2)); // gần như chắc chắn false
```

Để hiểu vì sao, cần biết `HashSet` (bên trong là `HashMap`) tìm phần tử theo hai bước: (1) gọi `hashCode()` để tính ra **bucket** (ngăn chứa) cần tìm; (2) **chỉ trong bucket đó**, gọi `equals` với từng phần tử. Vì không override `hashCode`, object mới có identity hash khác object cũ nên HashMap đi tìm ở bucket khác, và `equals` thậm chí **không bao giờ được gọi**. Hình dung: hashCode là số tủ đồ ở siêu thị, equals là mở tủ ra xem có đúng đồ của mình không; nhớ sai số tủ thì mở nhầm tủ và kết luận "mất đồ".

Từ đó có **contract** (hợp đồng) mà mọi cài đặt phải tuân theo:
- `equals` phải **reflexive** (x bằng chính nó), **symmetric** (x=y thì y=x), **transitive** (x=y, y=z thì x=z), **consistent** (gọi nhiều lần cùng kết quả) và `x.equals(null)` là `false`.
- **Nếu `a.equals(b)` thì bắt buộc `a.hashCode() == b.hashCode()`.** Chiều ngược lại không bắt buộc: hai object khác nhau được phép trùng hash (gọi là **collision**), chỉ làm HashMap chậm đi chứ không sai.

Câu dễ nhớ: *"equals bằng nhau thì hash phải bằng nhau; hash bằng nhau thì equals chưa chắc bằng nhau."*

Ba lỗi hay gặp khác: (1) viết `equals(Point p)` thay vì `equals(Object o)`, tức là **overload** chứ không phải override, HashSet không bao giờ gọi tới (luôn viết `@Override` để compiler bắt lỗi); (2) dùng **field mutable** để tính hash: object đã nằm trong set mà bị sửa field thì hash đổi, `contains`/`remove` đều trả `false` và object "kẹt" trong set mãi mãi; (3) với **JPA entity**, không dùng Lombok `@Data` (sinh equals/hashCode trên mọi field kể cả quan hệ lazy), mà so theo business key, hoặc so theo id kèm `hashCode()` trả hằng số để hash không đổi trước và sau khi persist.

> ⚠️ Bẫy: dùng `getClass() != o.getClass()` trong equals của entity sẽ sai với **Hibernate proxy**, vì proxy là class con sinh ra lúc runtime nên `getClass()` khác entity thật.

**Trả lời phỏng vấn:** *"HashMap tìm phần tử theo hai bước: hashCode để chọn bucket, rồi equals để so trong bucket. Vì vậy contract bắt buộc hai object equals thì hashCode phải bằng nhau. Quên override hashCode thì hai object bằng nhau rơi vào hai bucket khác nhau, `contains` trả false và Set có thể chứa phần tử trùng. Không nên dùng field mutable trong hashCode, và với JPA entity thì không dùng `@Data`, nên so theo business key hoặc id kèm hashCode hằng số."*

▶ Chạy thử: [`oop/EqualsHashCodeDemo.java`](../01-java-core/examples/src/main/java/com/tutorial/javacore/oop/EqualsHashCodeDemo.java) — thiếu `hashCode` thì HashSet "không tìm thấy"; key mutable bị sửa thì `map.get` trả null.
📖 Chi tiết: [Phần 3 bản full](../01-java-core/01-oop-va-ngon-ngu-co-ban.md#phần-3-các-method-của-object-equalshashcode-contract)

---

## 3. String: immutable, String pool, StringBuilder

**Immutable** (bất biến) nghĩa là một khi object đã được tạo thì nội dung không bao giờ đổi. `String` là immutable: class được khai báo `final`, và mọi method trông như "sửa" (`toUpperCase`, `replace`, `substring`) thực chất đều **trả về String mới**. Vì sao thiết kế như vậy?
1. **Để String pool khả thi**: nhiều biến dùng chung một object `"ACTIVE"` an toàn vì không ai sửa được nó.
2. **Bảo mật**: tên class, URL, đường dẫn file được kiểm tra quyền rồi mới dùng; nếu String sửa được, kẻ tấn công có thể đổi nội dung sau khi đã qua kiểm tra.
3. **Thread-safe tự nhiên**: không ai ghi thì không cần đồng bộ.
4. **Cache được hashCode**: hash tính một lần rồi giữ lại, nên String là kiểu key rất hiệu quả cho HashMap.

**String pool** là vùng nhớ mà JVM giữ *mỗi nội dung chuỗi đúng một object, ai cần thì dùng chung*. Mọi **literal** (chuỗi viết thẳng trong code) và **compile-time constant** (biểu thức compiler tính được ngay lúc biên dịch) đều được đưa vào pool, gọi là **intern**. Từ Java 7, pool nằm trong heap. Còn `new String(...)` và phép nối lúc runtime luôn tạo object mới ngoài pool:

```java
String a = "hello";
String c = new String("hello");
String d = "hel" + "lo";        // compile-time constant → compiler gộp thành literal "hello"
String part = "hel";
String e = part + "lo";         // part là biến thường → nối lúc runtime → object mới
a == c;          // false: c là object mới trên heap
a == d;          // true:  cùng một object trong pool
a == e;          // false (nhưng nếu khai báo final String part thì thành true)
a == e.intern(); // true:  intern() trả object chuẩn trong pool
a.equals(c);     // true:  LUÔN so sánh nội dung bằng equals
```

Câu kinh điển *"`new String("abc")` tạo bao nhiêu object?"*: **tối đa 2**, gồm literal `"abc"` trong pool (nếu pool chưa có) và object mới trên heap do `new` tạo.

**StringBuilder**: vì String immutable, `s += i` trong vòng lặp phải tạo String mới và copy toàn bộ nội dung cũ mỗi vòng, tổng chi phí **O(n²)**. `StringBuilder` là chuỗi mutable có mảng đệm, `append` chỉ ghi thêm vào cuối, tổng **O(n)**. `StringBuffer` giống hệt nhưng mọi method `synchronized`, gần như không còn lý do để dùng. Nối một dòng kiểu `"Order " + id` thì cứ dùng `+` (Java 9+ compiler sinh `invokedynamic` tối ưu sẵn), nhưng trong vòng lặp vẫn phải dùng StringBuilder.

> ⚠️ Bẫy: `if (status == "DONE")` (thói quen từ C#, nơi `==` trên string so nội dung) lúc đúng lúc sai, vì `==` trong Java so **reference**. Việc `==` đôi khi `true` chỉ là tác dụng phụ của pool.

**Trả lời phỏng vấn:** *"String immutable để String pool chia sẻ được, để an toàn bảo mật, thread-safe và cache được hashCode. Literal và compile-time constant được intern vào pool, còn `new String` hay nối chuỗi lúc runtime tạo object mới, nên phải so sánh bằng `equals` chứ không phải `==`. Nối chuỗi trong vòng lặp phải dùng StringBuilder vì `+` tạo chuỗi mới mỗi lần, O(n²). StringBuffer có synchronized nhưng gần như không còn dùng."*

▶ Chạy thử: [`oop/StringPoolDemo.java`](../01-java-core/examples/src/main/java/com/tutorial/javacore/oop/StringPoolDemo.java) — bỏ `final` ở biến `prefix` để thấy `a == d` từ true thành false.
📖 Chi tiết: [Phần 4 bản full](../01-java-core/01-oop-va-ngon-ngu-co-ban.md#phần-4-string-string-pool-immutability-stringbuilder)

---

## 4. Overloading, overriding và composition over inheritance

Hai loại đa hình khác nhau ở **thời điểm** quyết định method nào chạy:
- **Overloading** (nạp chồng: nhiều method cùng tên, khác tham số) được chọn **lúc compile**, dựa trên **kiểu khai báo** của đối số. Với `print(Object)` và `print(String)`, lời gọi `print(o)` với `Object o = "hello"` in ra "Object", vì compiler chỉ biết `o` là `Object`.
- **Overriding** (ghi đè: class con định nghĩa lại method của cha) được chọn **lúc runtime**, dựa trên **kiểu thật** của object (gọi là dynamic dispatch). Trong Java, mọi instance method không phải `private`/`static`/`final` đều mặc định là virtual, khác C# phải ghi `virtual`.

Method `static` không override được, chỉ bị **che** (hiding): `Parent p = new Child(); p.who()` gọi bản của `Parent` vì static được chọn theo kiểu khai báo. Quy tắc override hợp lệ: cùng tham số, kiểu trả về giống hoặc là kiểu con (covariant return), access không được hẹp hơn, không ném checked exception mới hoặc rộng hơn.

**Composition over inheritance** (Effective Java Item 18) là câu senior hay bị hỏi. Ví dụ kinh điển: `CountingSet extends HashSet` override cả `add` (tăng đếm 1) và `addAll` (tăng đếm `c.size()`). Gọi `addAll` với 3 phần tử ra **6** chứ không phải 3, vì `super.addAll` bên trong lại gọi `add`, mà `add` đã bị override nên đếm thêm lần nữa. Class con bị phụ thuộc vào **chi tiết cài đặt nội bộ** của class cha, hiện tượng gọi là **fragile base class**. Cách sửa là **composition**: class của bạn *chứa* một `Set` bên trong và chuyển tiếp lời gọi cho nó, thay vì kế thừa (chính là Decorator pattern). Kế thừa chỉ hợp lý khi quan hệ thật sự là "is-a" và class cha được thiết kế để kế thừa.

**Trả lời phỏng vấn:** *"Overloading chọn lúc compile theo kiểu khai báo của đối số, overriding chọn lúc runtime theo kiểu thật của object; static method không override được mà chỉ bị che. Tôi ưu tiên composition hơn kế thừa vì kế thừa làm class con phụ thuộc vào chi tiết cài đặt của class cha, ví dụ kinh điển `CountingSet extends HashSet` đếm sai vì `addAll` gọi `add`."*

📖 Chi tiết: [Phần 1 bản full](../01-java-core/01-oop-va-ngon-ngu-co-ban.md#phần-1-4-tính-chất-oop)

---

## 5. Interface vs abstract class

Trước Java 8, interface chỉ có method trừu tượng. Khi đội JDK muốn thêm `stream()` vào `Collection`, họ gặp vấn đề: hàng triệu class trên thế giới đang implement interface này sẽ lỗi compile. Giải pháp là **default method**: method trong interface có sẵn phần thân, class implement không cần viết lại. Java 8 cũng thêm `static` method, Java 9 thêm `private` method để các default method dùng chung code.

Dù vậy, khác biệt cốt lõi vẫn còn: **interface không có instance state (field thường) và không có constructor; một class chỉ extends được một abstract class nhưng implement được nhiều interface**. Default method không có state riêng, nên nó chỉ làm việc được thông qua các method abstract khác của interface. Về thiết kế: interface thể hiện **"có khả năng làm gì"** (`Comparable`, `Runnable`, `PaymentGateway`), abstract class thể hiện **"là một loại gì"** và chia sẻ state cùng code chung, điển hình là **Template Method** (khung thuật toán cố định, class con điền từng bước).

| Tiêu chí | Interface | Abstract class |
|---|---|---|
| Đa kế thừa | Implement được nhiều interface | Chỉ extends được một class |
| State, constructor | Không có (chỉ hằng số) | Có |
| Ý nghĩa | Hợp đồng, khả năng ("can do") | Base chia sẻ state và code ("is a") |

**Diamond problem**: nếu hai interface cùng có default `hello()`, class implement cả hai phải tự giải quyết. Java xét theo thứ tự: (1) method trong class/superclass luôn thắng; (2) interface cụ thể hơn thắng (`B extends A` thì lấy bản của `B`); (3) vẫn mơ hồ thì class **bắt buộc override**, có thể gọi `A.super.hello()` để chọn bản cụ thể.

**Trả lời phỏng vấn:** *"Interface định nghĩa hợp đồng, một class implement được nhiều interface; abstract class chia sẻ state và constructor nhưng chỉ kế thừa được một. Từ Java 8 interface có default và static method, Java 9 có private method, chủ yếu để tiến hóa API mà không phá code cũ, nhưng vẫn không có instance state. Tôi mặc định dùng interface, dùng abstract class khi cần state chung hoặc Template Method. Xung đột default method thì class thắng, interface cụ thể hơn thắng, còn lại phải override và gọi `X.super.method()`."*

📖 Chi tiết: [Phần 7 bản full](../01-java-core/01-oop-va-ngon-ngu-co-ban.md#phần-7-interface-vs-abstract-class)

---

## 6. Autoboxing và Integer cache

**Autoboxing** là việc compiler tự chuyển primitive thành wrapper (`Integer a = 10` thành `Integer.valueOf(10)`), **unboxing** là chiều ngược lại (`int b = a` thành `a.intValue()`). Vì lời gọi bị ẩn đi, bạn dễ quên rằng **unbox một giá trị `null` sẽ ném NPE**. Hai chỗ hay dính: `int c = map.get("missing")` (get trả null rồi bị unbox), và toán tử ba ngôi `Integer r = flag ? i : 0` với `i` null (một nhánh là `int` nên cả biểu thức có kiểu `int`, nhánh `i` bị unbox).

Bẫy thứ hai là **Integer cache**: `Integer.valueOf` giữ sẵn object cho giá trị **-128 đến 127**. Vì vậy:

```java
Integer x1 = 127, x2 = 127;  x1 == x2;   // true:  cùng một object trong cache
Integer y1 = 128, y2 = 128;  y1 == y2;   // false: hai object khác nhau
y1.equals(y2);                            // true
```

Lỗi loại này rất nguy hiểm vì test với số nhỏ thì "đúng", lên production với số lớn mới sai. Ngoài ra `Long l = 127L; l.equals(127)` là `false` vì `127` bị box thành `Integer`, không phải `Long`. Về hiệu năng, biến cộng dồn kiểu `Long sum` trong vòng lặp tạo ra hàng tỷ object rác; dùng `long`, và trong stream dùng `IntStream`/`mapToInt`.

**Trả lời phỏng vấn:** *"Autoboxing là compiler tự chèn `Integer.valueOf` và `intValue()`. Rủi ro gồm NPE khi unbox null, hay gặp với `map.get` và toán tử ba ngôi; `==` trên wrapper so reference, chỉ trùng hợp đúng trong khoảng -128..127 do Integer cache; và tạo rác trong vòng lặp nóng. Vì vậy so sánh wrapper bằng `equals`, biến cộng dồn dùng primitive."*

▶ Chạy thử: [`oop/AutoboxingTrapsDemo.java`](../01-java-core/examples/src/main/java/com/tutorial/javacore/oop/AutoboxingTrapsDemo.java) — chạy với `-XX:AutoBoxCacheMax=2000` để thấy `1000 == 1000` thành true.
📖 Chi tiết: [Phần 12 bản full](../01-java-core/01-oop-va-ngon-ngu-co-ban.md#phần-12-wrapper-class--autoboxing)

---

## 7. ArrayList vs LinkedList

**ArrayList** là *một mảng được bọc lại để tự giãn khi đầy*. Bên trong chỉ có mảng `Object[] elementData` và biến `size`. Lần `add` đầu tiên mới cấp mảng 10 ô; khi đầy, nó tạo mảng mới lớn hơn **khoảng 1,5 lần** và copy sang. Vì các lần resize ngày càng thưa, tính trung bình thì `add` cuối vẫn là **amortized O(1)** (thỉnh thoảng có một lần đắt nhưng chia đều ra thì rẻ). `get(i)` là O(1); chèn/xóa ở giữa là O(n) vì phải dịch các phần tử phía sau.

**LinkedList** là *danh sách liên kết đôi*: mỗi phần tử nằm trong một object `Node` riêng có `prev`/`next`. Thêm/xóa ở hai đầu là O(1), nhưng `get(i)` là O(n) vì phải đi từng node.

Nhìn Big-O, nhiều người kết luận "chèn nhiều thì dùng LinkedList", nhưng thực tế gần như ngược lại vì hai yếu tố Big-O không thể hiện:
1. **Cache locality**: CPU đọc RAM theo từng khối (cache line). Mảng của ArrayList nằm liền nhau, đọc một phần tử là kéo luôn hàng xóm vào cache. Node của LinkedList rải rác trên heap, mỗi bước nhảy có thể là một lần **cache miss** (chậm hơn hàng chục đến hàng trăm lần).
2. **Bộ nhớ**: ArrayList tốn khoảng một reference mỗi phần tử; LinkedList tốn cả một object Node (header cộng 3 reference, khoảng 24 byte trở lên).

Vì vậy ngay cả chèn giữa, việc LinkedList phải nhảy từng node để **tìm** vị trí thường chậm hơn việc ArrayList dịch một khối bộ nhớ liền nhau bằng `System.arraycopy`. Cần queue hoặc stack thì dùng `ArrayDeque`.

> ⚠️ Bẫy: với `List<Integer>`, `nums.remove(1)` xóa theo **index** chứ không phải giá trị 1, vì compiler ưu tiên overload không cần boxing (`remove(int)`). Muốn xóa theo giá trị thì viết `remove(Integer.valueOf(1))`.

**Trả lời phỏng vấn:** *"ArrayList là mảng động: get O(1), add cuối amortized O(1) vì tăng 1,5 lần khi đầy, chèn hoặc xóa ở giữa O(n). LinkedList là danh sách liên kết đôi: thêm xóa ở hai đầu O(1) nhưng get O(n). Thực tế tôi gần như luôn dùng ArrayList vì mảng liền nhau tận dụng tốt CPU cache và tốn ít bộ nhớ hơn nhiều; cần queue hay stack thì dùng ArrayDeque."*

▶ Chạy thử: [`collections/ArrayListVsLinkedListDemo.java`](../01-java-core/examples/src/main/java/com/tutorial/javacore/collections/ArrayListVsLinkedListDemo.java) — so thời gian get ngẫu nhiên, chèn giữa, chèn đầu, và bẫy `remove(int)`.
📖 Chi tiết: [Phần 2 bản full](../01-java-core/02-collections-framework.md#phần-2-list--arraylist-vs-linkedlist)

---

## 8. HashMap bên trong hoạt động thế nào

Đây là câu bị hỏi nhiều nhất trong collections, thường mở đầu bằng "HashMap hoạt động thế nào?" rồi đào sâu dần. Ý tưởng của bảng băm: biến key thành một **số** (hash), dùng số đó tính ra **vị trí trong mảng**, nên tra cứu là O(1) bất kể có bao nhiêu phần tử.

**Cấu trúc.** HashMap là một mảng `table`, mỗi ô là một **bucket**. Mỗi cặp key-value nằm trong một `Node { hash, key, value, next }`. Khi hai key khác nhau rơi vào cùng bucket (collision), các node được xâu thành linked list qua `next`. Mặc định capacity là **16**, load factor **0.75**, và mảng chỉ được cấp ở lần `put` đầu tiên.

**Từ key ra bucket**:

```java
static final int hash(Object key) {
    int h;
    return (key == null) ? 0 : (h = key.hashCode()) ^ (h >>> 16); // trộn 16 bit cao xuống
}
int index = (n - 1) & hash; // n = table.length, luôn là lũy thừa của 2
```

Phép `(n - 1) & hash` chỉ giữ vài bit thấp (với n=16 là 4 bit), nên HashMap XOR thêm 16 bit cao xuống để các bit cao cũng góp phần, tránh việc các key chỉ khác nhau ở bit cao dồn vào một bucket. Capacity luôn là **lũy thừa của 2** vì hai lý do: phép AND thay được phép chia (`%`) và nhanh hơn nhiều; và khi resize, mỗi node chỉ có hai khả năng (ở lại index cũ hoặc sang `index + oldCap`), quyết định bởi đúng một bit `hash & oldCap`.

**Luồng `put`**: tính hash → tính index → bucket trống thì tạo node mới; bucket có node thì so từng node, **so `hash` trước** (so hai số int, cực rẻ), bằng nhau mới gọi `equals`. Gặp key trùng thì ghi đè value, không thấy thì nối node mới vào **đuôi** list. Cuối cùng tăng `modCount` và `size`; nếu `size > capacity × 0.75` (mặc định là phần tử thứ 13) thì **resize** gấp đôi.

**Treeify (Java 8).** Nếu một bucket có từ **8** node trở lên **và** table có ít nhất **64** bucket, linked list được chuyển thành **cây đỏ đen** (cây nhị phân tự cân bằng), nên worst case tra cứu trong bucket giảm từ O(n) xuống O(log n). Nếu table còn nhỏ hơn 64 thì HashMap resize thay vì treeify. Khi cây còn ≤ 6 node thì quay về list (khoảng đệm 6–8 để không chuyển qua lại liên tục). Với hash bình thường, xác suất một bucket có 8 node là cực nhỏ, nên treeify chủ yếu để chống **hash flooding**: kẻ tấn công gửi hàng nghìn key cố tình trùng hash để biến mọi thao tác thành O(n) và làm treo CPU server.

**Null và thread-safety.** HashMap cho một null key (hash quy ước là 0) và nhiều null value. `Hashtable` và `ConcurrentHashMap` cấm null: trong môi trường đa luồng, `get` trả `null` không phân biệt được "không có key" với "value là null", và không có cách kiểm tra lại một cách nguyên tử. HashMap **không thread-safe**: hai thread cùng `put` có thể ghi đè node của nhau (mất dữ liệu); ở **Java 7**, resize đồng thời còn có thể tạo vòng tròn trong linked list khiến `get` chạy vô hạn, CPU 100% (Java 8 chèn đuôi nên hết lỗi này, nhưng vẫn không thread-safe). Đa luồng thì dùng `ConcurrentHashMap`: bucket trống thì chèn bằng **CAS** (lệnh CPU nguyên tử "nếu vẫn là X thì đổi thành Y"), bucket có node thì `synchronized` trên node đầu, `get` không khóa.

> ⚠️ Bẫy: dùng ConcurrentHashMap nhưng viết `if (!map.containsKey(k)) map.put(k, v)` vẫn race condition, vì hai lời gọi riêng lẻ không nguyên tử. Phải dùng `putIfAbsent`, `computeIfAbsent`, `merge`.

> ⚠️ Bẫy: dùng object **mutable** làm key rồi sửa nó (ví dụ `List` làm key rồi `add`). Hash đổi nên `get` đi tìm ở bucket khác và trả `null`, entry cũ thành "mồ côi" trong map. Key nên là `String`, `Integer`, enum, record bất biến.

Mẹo nhỏ đáng nhớ: `new HashMap<>(1000)` không có nghĩa "chứa 1000 phần tử không resize" (tham số là capacity, sẽ resize khi vượt 768); Java 19+ có `HashMap.newHashMap(1000)` tính hộ. Đếm tần suất thì dùng `map.merge(w, 1, Integer::sum)`.

**Trả lời phỏng vấn:** *"HashMap là mảng bucket với capacity lũy thừa 2, mặc định 16. Khi put, nó trộn hashCode bằng cách XOR với 16 bit cao, lấy index bằng `(n-1) & hash`; bucket trống thì tạo node, có rồi thì so hash rồi equals để ghi đè hoặc nối vào đuôi list. Bucket từ 8 node và table từ 64 thì chuyển thành cây đỏ đen để worst case là O(log n), chủ yếu chống hash flooding. Khi size vượt capacity nhân 0,75 thì resize gấp đôi, mỗi node ở lại index cũ hoặc chuyển sang index cộng oldCap tùy một bit. HashMap không thread-safe: mất dữ liệu, và ở Java 7 còn có thể vòng lặp vô hạn khi resize đồng thời; đa luồng thì dùng ConcurrentHashMap."*

▶ Chạy thử: [`collections/HashMapInternalsDemo.java`](../01-java-core/examples/src/main/java/com/tutorial/javacore/collections/HashMapInternalsDemo.java) — xem cách tính bucket, collision "Aa"/"BB", treeify cần key Comparable. Thêm: [`collections/LruCacheDemo.java`](../01-java-core/examples/src/main/java/com/tutorial/javacore/collections/LruCacheDemo.java) — LRU cache bằng `LinkedHashMap(accessOrder=true)` + `removeEldestEntry`.
📖 Chi tiết: [Phần 3 bản full](../01-java-core/02-collections-framework.md#phần-3-hashmap-internals)

---

## 9. Fail-fast iterator và ConcurrentModificationException

```java
List<String> list = new ArrayList<>(List.of("a", "b", "c", "d"));
for (String s : list) {
    if (s.equals("a")) list.remove(s);   // ném ConcurrentModificationException
}
```

Cái tên **ConcurrentModificationException** (CME) khiến nhiều người nghĩ đây là lỗi đa luồng, nhưng trường hợp phổ biến nhất xảy ra **ngay trong một thread**. Cơ chế **fail-fast** ("hỏng sớm": phát hiện bất thường thì ném lỗi ngay thay vì chạy tiếp với dữ liệu sai):
1. Collection có field `modCount`, tăng mỗi khi thêm hoặc xóa phần tử.
2. Khi tạo iterator (vòng for-each ngầm dùng iterator), nó ghi nhớ `expectedModCount = modCount`.
3. Mỗi lần `next()`, iterator so hai số; khác nhau nghĩa là ai đó đã sửa collection mà không qua iterator, nó ném CME.

Một trường hợp thú vị: nếu xóa **phần tử kế cuối** (`"c"`), sẽ **không** có CME. Sau khi xóa, `size` giảm còn 3, bằng đúng con trỏ của iterator, nên `hasNext()` trả `false` và vòng lặp dừng; phần tử `"d"` bị bỏ qua âm thầm. Fail-fast chỉ là "best effort", không được đảm bảo.

Cách xóa đúng khi duyệt: `iterator.remove()`, hoặc gọn nhất là `list.removeIf(s -> ...)` (với map: `map.entrySet().removeIf(...)`), hoặc duyệt index từ cuối về đầu.

Collection đồng thời không ném CME (phỏng vấn hay gọi là "fail-safe", dù Javadoc không dùng từ này): `CopyOnWriteArrayList` cho iterator duyệt trên **bản chụp** mảng lúc tạo (mỗi lần ghi copy cả mảng, nên chỉ hợp khi đọc rất nhiều, ghi rất ít); `ConcurrentHashMap` là **weakly consistent**, mỗi phần tử duyệt tối đa một lần, thay đổi sau khi tạo iterator có thể thấy hoặc không.

**Trả lời phỏng vấn:** *"Collection thường có modCount tăng mỗi lần thay đổi cấu trúc; iterator nhớ expectedModCount và ném ConcurrentModificationException khi thấy khác. Lỗi này hay xảy ra ngay trong một thread khi sửa list trong for-each, và xóa phần tử kế cuối thì lại không ném mà bỏ sót phần tử. Xóa đúng cách là `Iterator.remove`, `removeIf` hoặc duyệt index ngược. Collection đồng thời thì không ném CME: CopyOnWriteArrayList duyệt trên snapshot, ConcurrentHashMap thì weakly consistent."*

▶ Chạy thử: [`collections/FailFastIteratorDemo.java`](../01-java-core/examples/src/main/java/com/tutorial/javacore/collections/FailFastIteratorDemo.java) — CME khi remove trong for-each, trường hợp không CME mà vẫn sai, đổi sang `CopyOnWriteArrayList` thì hết CME.
📖 Chi tiết: [Phần 9 bản full](../01-java-core/02-collections-framework.md#phần-9-iterator-fail-fast-vs-fail-safe-concurrentmodificationexception)

---

## 10. Immutable và unmodifiable collection

Khi một class trả thẳng list nội bộ ra ngoài (`return lines;`), người gọi có thể `add` vào mà không qua logic nghiệp vụ nào. Java có hai khái niệm dễ nhầm:
- **Unmodifiable view**: lớp bọc chặn ghi qua nó (ném `UnsupportedOperationException`), nhưng **list gốc vẫn sửa được và view thấy thay đổi**. Ví dụ `Collections.unmodifiableList(list)`.
- **Immutable**: không ai sửa được, kể cả người tạo; thường là bản copy độc lập. Ví dụ `List.of(...)` (Java 9), `List.copyOf(coll)` (Java 10).

```java
List<String> source = new ArrayList<>(List.of("a"));
List<String> view = Collections.unmodifiableList(source);
List<String> copy = List.copyOf(source);
source.add("b");
System.out.println(view); // [a, b]: view nhìn xuyên xuống list gốc
System.out.println(copy); // [a]
```

Những chi tiết hay bị hỏi: `List.of`/`List.copyOf` **không cho null** (kể cả `contains(null)` cũng ném NPE); `Set.of("a", "a")` ném `IllegalArgumentException`; `Arrays.asList` là list **kích thước cố định** bọc quanh mảng (`set` được và ghi xuyên xuống mảng, `add`/`remove` thì không); `stream.toList()` (Java 16) unmodifiable nhưng cho null, còn `Collectors.toList()` thực tế trả `ArrayList` sửa được. Khi trả collection từ API: trả `List.copyOf` hoặc view, và trả collection rỗng chứ không bao giờ trả `null`.

**Trả lời phỏng vấn:** *"`Collections.unmodifiableList` chỉ là view chỉ đọc, list gốc đổi thì view đổi theo. `List.of` và `List.copyOf` là immutable thật và không cho null. `Arrays.asList` là list kích thước cố định ghi xuyên xuống mảng. Khi trả collection nội bộ ra ngoài, tôi dùng `List.copyOf` hoặc view, và không bao giờ trả null."*

📖 Chi tiết: [Phần 10 bản full](../01-java-core/02-collections-framework.md#phần-10-immutableunmodifiable-collections)

---

## 11. Generics: invariance và type erasure

**Generics** cho phép tham số hóa kiểu (`List<Order>`) để compiler kiểm tra lúc compile thay vì để `ClassCastException` nổ lúc runtime, và bỏ được cast thủ công.

**Invariance.** `Integer` là con của `Number`, nhưng `List<Integer>` **không** phải con của `List<Number>`. Vì nếu được phép: gán `List<Number> nums = ints`, rồi `nums.add(3.14)` hợp lệ, thì list chỉ chứa Integer giờ lại chứa một Double, và đọc ra sẽ nổ. Compiler chặn ngay từ bước gán. Ngược lại, **mảng là covariant** (`Integer[]` là con của `Number[]`), nên phải trả giá bằng kiểm tra lúc runtime: `numArr[0] = 3.14` compile được nhưng ném `ArrayStoreException`.

**Type erasure.** Khi generics ra đời ở Java 5, code mới phải chạy chung được với hàng triệu dòng code cũ không có generics. Java chọn cách *compiler kiểm tra kiểu rồi xóa thông tin generic đi*: thay `T` bằng bound đầu tiên của nó (không có bound thì là `Object`), chèn cast ở chỗ lấy giá trị ra, và sinh **bridge method** khi cần. Bridge method là method "cầu nối" compiler tự sinh để giữ đa hình: class implement `Comparator<String>` có `compare(String, String)`, nhưng sau erasure interface chỉ còn `compare(Object, Object)`, nên compiler sinh thêm `compare(Object, Object)` cast rồi gọi sang method thật.

Hệ quả là lúc runtime **không còn biết T là gì**, nên không làm được: `new T()`, `new T[]`, `obj instanceof List<String>`, overload `f(List<String>)` cùng `f(List<Integer>)` (cùng erasure), static field kiểu `T`, `List<int>`. Và `new ArrayList<String>().getClass() == new ArrayList<Integer>().getClass()` là `true`. Cách xoay xở khi cần tạo T: truyền vào `Supplier<T>` hoặc `Class<T>`.

Follow-up hay gặp: *"Erasure xóa hết thì sao Spring biết `UserRepository extends JpaRepository<User, Long>` làm việc với `User`?"* Erasure chỉ xóa type argument của **object**; thông tin generic trong **khai báo** (superclass, field, method) vẫn được ghi trong file `.class` và đọc được bằng reflection (`getGenericSuperclass()`). Kỹ thuật **super type token** tận dụng điều này: `new TypeReference<List<UserDto>>() {}` của Jackson (hay `ParameterizedTypeReference` của Spring) tạo một lớp con ẩn danh để "ghi" kiểu đầy đủ vào khai báo superclass.

> 💡 Liên hệ .NET: C# **reify** generics (CLR biết `List<int>` và `List<string>` là hai kiểu khác nhau lúc runtime), nên không có các giới hạn trên.

**Trả lời phỏng vấn:** *"Generic là invariant: `List<Integer>` không phải `List<Number>`, vì nếu cho phép thì add được Double vào list Integer; mảng thì covariant nên phải kiểm tra runtime bằng ArrayStoreException. Java cài generics bằng type erasure để tương thích code trước Java 5: compiler kiểm tra kiểu, thay T bằng bound, chèn cast và sinh bridge method. Vì vậy không làm được `new T()`, `new T[]`, `instanceof List<String>`. Tuy nhiên metadata generic trong khai báo vẫn còn, nên super type token như `TypeReference` của Jackson đọc được kiểu đầy đủ."*

▶ Chạy thử: [`generics/TypeErasureDemo.java`](../01-java-core/examples/src/main/java/com/tutorial/javacore/generics/TypeErasureDemo.java) — cùng class lúc runtime, ClassCastException ở chỗ đọc, bridge method, super type token.
📖 Chi tiết: [Phần 1](../01-java-core/03-generics-exceptions.md#phần-1-generics-cơ-bản) và [Phần 2 bản full](../01-java-core/03-generics-exceptions.md#phần-2-type-erasure)

---

## 12. Wildcard và PECS

Invariance làm method quá cứng: `sumAll(List<Number> list)` chỉ **đọc** số ra để cộng, hoàn toàn an toàn với `List<Integer>`, nhưng vẫn bị compiler chặn. **Wildcard** `?` nghĩa là "một kiểu nào đó, không cần biết chính xác", giải quyết đúng chuyện này:

| Wildcard | Ý nghĩa | Đọc ra được | Ghi vào được |
|---|---|---|---|
| `List<? extends Number>` | List của Number hoặc một kiểu con | `Number` | Chỉ `null` (biết đâu thực chất là `List<Double>`) |
| `List<? super Integer>` | List của Integer hoặc một kiểu cha | chỉ `Object` | `Integer` (list nào trong số đó cũng chứa được Integer) |
| `List<?>` | List của một kiểu chưa biết | `Object` | Chỉ `null` |

Hình dung: `? extends Fruit` là giỏ "trái cây loại nào đó": lấy ra chắc chắn được trái cây, nhưng không dám bỏ táo vào vì biết đâu là giỏ chỉ dành cho cam. `? super Apple` là thùng "chứa được táo": bỏ táo vào luôn đúng, nhưng lấy ra thì không biết chắc cầm cái gì.

Quy tắc ghi nhớ **PECS — Producer Extends, Consumer Super** (Effective Java Item 31), xét từ góc nhìn tham số của method: tham số **cung cấp** dữ liệu cho method (method đọc từ nó) dùng `? extends T`; tham số **nhận** dữ liệu từ method (method ghi vào nó) dùng `? super T`; vừa đọc vừa ghi thì dùng đúng `T`.

```java
public static <T> void copy(List<? super T> dest, List<? extends T> src) {
    for (int i = 0; i < src.size(); i++) dest.set(i, src.get(i)); // đọc src (producer), ghi dest (consumer)
}
// Nhờ vậy copy được từ List<Integer> sang List<Number>
```

JDK theo PECS khắp nơi: `Comparator<? super T>` (comparator *nhận* T nên là consumer, nhờ vậy sort được `List<Apple>` bằng `Comparator<Fruit>`), `Function<? super T, ? extends R>`, `addAll(Collection<? extends E>)`. Không dùng wildcard ở **kiểu trả về**, vì nó buộc người gọi phải xử lý wildcard.

> 💡 Liên hệ .NET: C# khai báo variance một lần ở interface (`IEnumerable<out T>`, `IComparer<in T>`); Java khai báo mỗi lần dùng. `out` tương ứng `? extends`, `in` tương ứng `? super`.

**Trả lời phỏng vấn:** *"Wildcard giải quyết sự cứng nhắc của invariance. `? extends T` đọc ra được T nhưng không ghi được, `? super T` ghi được T nhưng đọc ra chỉ là Object. PECS: tham số mà method đọc từ đó là producer thì dùng extends, tham số method ghi vào là consumer thì dùng super, ví dụ `Collections.copy(List<? super T> dest, List<? extends T> src)` hay `Comparator<? super T>`. Không dùng wildcard ở kiểu trả về."*

▶ Chạy thử: [`generics/PecsDemo.java`](../01-java-core/examples/src/main/java/com/tutorial/javacore/generics/PecsDemo.java) — đổi tham số thành `Collection<Order>` để thấy lời gọi với `List<LimitOrder>` lỗi compile.
📖 Chi tiết: [Phần 4 bản full](../01-java-core/03-generics-exceptions.md#phần-4-wildcard-và-pecs)

---

## 13. Checked vs unchecked exception

Mọi thứ ném được đều kế thừa `Throwable`, chia hai nhánh. **`Error`** là lỗi nghiêm trọng của JVM/môi trường (`OutOfMemoryError`, `StackOverflowError`), ứng dụng không nên bắt. **`Exception`** chia tiếp: nhánh **`RuntimeException`** là **unchecked** (compiler không bắt buộc xử lý); phần còn lại là **checked** (compiler bắt buộc `catch` hoặc khai báo `throws`). Tóm lại: *unchecked = RuntimeException + Error; còn lại là checked*.

Ý tưởng ban đầu: checked dành cho lỗi **nằm ngoài tầm kiểm soát và phục hồi được** (file không tồn tại, mạng chập chờn), nên Java ép người gọi phải nghĩ tới; unchecked dành cho **lỗi lập trình** (null, index sai, tham số sai), cách đúng là sửa code chứ không phải catch. Thực tế checked exception gây tranh cãi vì:
1. Bị ép thì người ta viết `catch (Exception e) {}` rỗng hoặc `throws Exception` lan khắp nơi.
2. Không hợp với lambda: `Function`, `Supplier` không khai báo `throws`, nên gọi method ném `IOException` trong `stream.map(...)` phải bọc lại, thường bằng `UncheckedIOException` (giữ exception gốc làm cause).
3. Làm lộ chi tiết tầng dưới: repository `throws SQLException` thì service, controller cũng phải khai báo theo.

Vì vậy Spring chọn hướng unchecked: `JdbcTemplate` dịch `SQLException` sang `DataAccessException` (unchecked) với các con có nghĩa như `DuplicateKeyException`. Khi tự thiết kế: custom exception nên kế thừa `RuntimeException`, mang error code và dữ liệu có cấu trúc, **luôn có constructor nhận `cause`**, và khi dịch exception giữa các tầng thì truyền exception gốc làm cause để giữ dòng `Caused by:` trong stack trace.

> ⚠️ Bẫy rất hay hỏi ở vòng Spring: mặc định `@Transactional` **chỉ rollback với `RuntimeException` và `Error`**; method ném checked exception thì transaction vẫn **commit**. Muốn khác thì `@Transactional(rollbackFor = Exception.class)`. Chi tiết ở [04-spring-core.md](04-spring-core.md).

Ngoài ra, nhớ phân biệt `ClassNotFoundException` (checked, khi nạp class động bằng tên mà không thấy) với `NoClassDefFoundError` (class có lúc compile nhưng thiếu lúc runtime, hoặc static initializer từng thất bại).

**Trả lời phỏng vấn:** *"Checked exception là con của Exception nhưng không thuộc RuntimeException, compiler bắt buộc catch hoặc throws, dành cho lỗi phục hồi được như I/O. Unchecked là RuntimeException và Error, thường là lỗi lập trình. Thực tế checked exception hay dẫn tới catch rỗng hoặc `throws Exception` lan khắp nơi, không hợp lambda và làm lộ chi tiết tầng dưới, nên Spring dịch SQLException sang DataAccessException unchecked. Tôi dùng unchecked cho phần lớn lỗi nghiệp vụ, và nhớ rằng checked exception mặc định không làm `@Transactional` rollback."*

▶ Chạy thử: [`exceptions/CheckedInLambdaDemo.java`](../01-java-core/examples/src/main/java/com/tutorial/javacore/exceptions/CheckedInLambdaDemo.java) — checked exception không đi qua được `Function`, phải bọc thành `UncheckedIOException`.
📖 Chi tiết: [Phần 6](../01-java-core/03-generics-exceptions.md#phần-6-exception-hierarchy) và [Phần 7 bản full](../01-java-core/03-generics-exceptions.md#phần-7-checked-vs-unchecked)

---

## 14. Bẫy của finally và try-with-resources

Khối `finally` chạy trong gần như mọi trường hợp (kể cả có `return` hay exception), chỉ không chạy khi `System.exit()`, JVM crash hoặc bị kill, hoặc daemon thread bị dừng khi JVM thoát. Ba bẫy kinh điển:

```java
static int tricky()  { try { return 1; } finally { return 2; } }        // trả 2: return trong try bị ghi đè
static int swallow() { try { throw new RuntimeException("boom"); }
                       finally { return 0; } }                           // exception BỊ NUỐT, caller nhận 0
static int value()   { int x = 1; try { return x; } finally { x = 2; } } // trả 1: giá trị đã được "chốt"
```

1. **`return` trong finally** thay thế hoàn toàn cách kết thúc của try, kể cả nuốt mất exception không để lại dấu vết. Quy tắc: không bao giờ `return` hay `throw` trong finally.
2. **Giá trị trả về được chốt trước khi finally chạy**, nên gán lại biến local trong finally không ảnh hưởng. Nhưng nếu trả về reference tới object mutable thì finally vẫn sửa được nội dung object (đúng quy tắc pass-by-value ở mục 1).
3. **Exception trong finally che exception gốc**: code trước Java 7 đóng file trong finally, nếu `process()` ném lỗi A rồi `close()` ném lỗi B thì B thay thế A, log chỉ còn "lỗi khi đóng file" còn nguyên nhân thật biến mất.

**try-with-resources** (Java 7) ra đời để giải quyết bẫy 3. Nó tự gọi `close()` cho resource implement `AutoCloseable`:

```java
try (Connection c = ds.getConnection();
     PreparedStatement ps = c.prepareStatement(sql)) {
    // ...
} // đóng ps trước, rồi tới c
```

Ngữ nghĩa cần nói được: resource được **đóng theo thứ tự ngược** với khai báo (vì cái khai báo sau thường phụ thuộc cái trước); chỉ resource khác null mới được đóng; khối `catch`/`finally` chạy **sau khi** đã đóng hết. Quan trọng nhất: nếu thân try ném A và `close()` ném B, thì **A được ném ra ngoài, B được gắn vào A làm suppressed exception** (lấy bằng `A.getSuppressed()`), không lỗi nào bị mất.

> 💡 Liên hệ .NET: tương đương `using` + `IDisposable`, nhưng trong C# exception ném từ `Dispose()` ghi đè exception gốc, còn Java giữ lại gốc và gắn lỗi đóng vào dạng suppressed.

**Trả lời phỏng vấn:** *"finally chạy cả khi có return hay exception, chỉ không chạy khi System.exit, JVM crash hoặc bị kill. Không bao giờ return hay throw trong finally vì nó ghi đè kết quả và nuốt exception gốc. try-with-resources tự gọi close cho resource AutoCloseable theo thứ tự ngược với khai báo, catch/finally chạy sau khi đã đóng; nếu thân try ném A và close ném B thì A được ném ra và B được gắn vào làm suppressed, nên không mất lỗi gốc như finally thủ công."*

▶ Chạy thử: [`exceptions/FinallyTrapsDemo.java`](../01-java-core/examples/src/main/java/com/tutorial/javacore/exceptions/FinallyTrapsDemo.java) — xóa `return 0;` trong finally để thấy exception hiện ra; [`exceptions/TryWithResourcesDemo.java`](../01-java-core/examples/src/main/java/com/tutorial/javacore/exceptions/TryWithResourcesDemo.java) — thứ tự đóng ngược và suppressed exception.
📖 Chi tiết: [Phần 8](../01-java-core/03-generics-exceptions.md#phần-8-try-catch-finally-và-các-bẫy-của-finally) và [Phần 9 bản full](../01-java-core/03-generics-exceptions.md#phần-9-try-with-resources-và-suppressed-exception)

---

## 15. Lambda, functional interface, method reference

**Functional interface** là *interface có đúng một method trừu tượng* (default, static và các method của `Object` khai báo lại không tính). **Lambda** là *cách viết gọn cho một instance của functional interface*: vì chỉ có một method, compiler biết lambda chính là thân của method đó. Bốn nhóm cốt lõi trong `java.util.function`:
- `Supplier<T>` (`T get()`): không nhận gì, trả về giá trị.
- `Consumer<T>` (`void accept(T)`): nhận giá trị, không trả về.
- `Function<T,R>` (`R apply(T)`): biến đổi T thành R.
- `Predicate<T>` (`boolean test(T)`): kiểm tra điều kiện.

Ngoài ra có biến thể hai tham số (`BiFunction`...), `UnaryOperator`/`BinaryOperator`, và biến thể primitive (`IntPredicate`, `ToIntFunction`...) để tránh boxing.

Những đặc điểm hay bị hỏi:
1. **Target typing**: lambda không có kiểu riêng, kiểu được suy ra từ ngữ cảnh. Cùng `() -> 42` có thể là `Supplier<Integer>` hoặc `Callable<Integer>`; vì vậy `var f = x -> x + 1;` là lỗi compile.
2. **Chỉ capture biến local effectively final** (không bao giờ bị gán lại). Lý do: lambda copy **giá trị** biến vào object lambda và có thể chạy sau đó ở thread khác; cho phép sửa thì bản copy và biến gốc lệch nhau. C# thì capture chính biến nên `count++` trong lambda chạy được, Java thì lỗi compile; muốn đếm thì dùng `AtomicInteger` hoặc stream.
3. **`this` trong lambda** là object bao bên ngoài, khác anonymous class (`this` là chính object anonymous).
4. **Runtime**: javac không sinh file `.class` riêng cho lambda; nó đưa thân lambda vào một method private và dùng `invokedynamic`, lần chạy đầu `LambdaMetafactory` mới sinh class.

**Method reference** là cách viết gọn hơn khi lambda chỉ gọi một method có sẵn, có 4 loại: static (`Integer::parseInt`), bound — object đã xác định (`System.out::println`), unbound — tham số đầu tiên là object nhận lời gọi (`String::toUpperCase` tương đương `s -> s.toUpperCase()`), và constructor (`ArrayList::new`). Điểm tinh tế: bound reference đánh giá object **ngay lúc tạo**, nên `user::getName` với `user == null` ném NPE ngay dòng đó, còn lambda `() -> user.getName()` chỉ NPE khi được gọi.

**Trả lời phỏng vấn:** *"Lambda là cách viết gọn cho instance của functional interface, tức interface có đúng một method trừu tượng; kiểu của lambda được suy ra từ ngữ cảnh. Lambda chỉ capture biến local effectively final vì nó copy giá trị, `this` trong lambda là object bao ngoài. Lúc runtime javac dùng invokedynamic và LambdaMetafactory sinh class ở lần chạy đầu, không có file class riêng như anonymous class. Method reference có bốn loại: static, bound, unbound và constructor."*

📖 Chi tiết: [Phần 1](../01-java-core/04-java8-den-21-features.md#phần-1-lambda-expression), [Phần 2](../01-java-core/04-java8-den-21-features.md#phần-2-functional-interfaces) và [Phần 3 bản full](../01-java-core/04-java8-den-21-features.md#phần-3-method-reference)

---

## 16. Stream API và Collectors

**Stream** cho phép mô tả việc xử lý dữ liệu như một **dây chuyền** (pipeline) theo phong cách khai báo: **source** (nguồn, như `list.stream()`) → các **intermediate operation** (thao tác trung gian như `filter`, `map`, `sorted`; mỗi cái trả về Stream mới) → một **terminal operation** (thao tác kết thúc như `collect`, `toList`, `count`, `findFirst`) kích hoạt toàn bộ.

Năm đặc điểm phải nhớ:
1. **Không lưu dữ liệu**: stream không phải collection.
2. **Lazy**: intermediate op không chạy gì cho tới khi có terminal op.
3. **Dùng một lần**: gọi terminal op lần hai ném `IllegalStateException`.
4. **Không sửa nguồn** trong lúc pipeline đang chạy.
5. **Xử lý theo chiều dọc**: *từng phần tử* đi qua cả chuỗi, không phải `filter` hết danh sách rồi mới `map`.

```java
Stream.of("a", "bb", "ccc", "dddd")
      .filter(s -> { System.out.println("filter " + s); return s.length() > 1; })
      .map(s -> { System.out.println("map " + s); return s.toUpperCase(); })
      .findFirst();
// In ra: filter a / filter bb / map bb   → "ccc", "dddd" không bao giờ được xử lý (short-circuit)
```

Các thao tác **stateful** như `sorted`, `distinct` phải nhớ trạng thái; riêng `sorted` phải đọc **hết** đầu vào mới phát phần tử đầu tiên (nên `sorted` trên stream vô hạn sẽ treo, và chèn `sorted` trước `findFirst` làm mất short-circuit). `map` là 1-1, `flatMap` là 1-n rồi làm phẳng (`orders.stream().flatMap(o -> o.lines().stream())`). `reduce` cần accumulator có tính kết hợp và identity đúng là phần tử trung hòa (0 cho phép cộng), nếu không chạy parallel sẽ sai; gộp vào container mutable thì dùng `collect`.

**Collectors** hay bị hỏi nhất:
- `groupingBy(classifier, downstream)` giống `GROUP BY` của SQL: `groupingBy(Employee::dept, counting())`, `groupingBy(Employee::dept, mapping(Employee::name, toList()))`. Classifier trả `null` thì NPE.
- `partitioningBy(predicate)` chia đúng 2 nhóm, kết quả luôn có cả key `true` lẫn `false`.
- `toMap` có nhiều bẫy nhất: **key trùng ném `IllegalStateException`** (phải truyền merge function, ví dụ `toMap(Employee::dept, Employee::salary, Integer::max)`); **value null ném NPE**; không giữ thứ tự (truyền `LinkedHashMap::new` nếu cần).

**Parallel stream** chạy trên `ForkJoinPool.commonPool()` **dùng chung cho toàn JVM**. Chỉ có lợi khi dữ liệu lớn, tác vụ CPU-bound, stateless, nguồn dễ chia (ArrayList, mảng), và phải đo. Bẫy lớn nhất: gọi HTTP/DB trong parallel stream làm các thread của commonPool đứng chờ, nghẽn luôn cả `CompletableFuture` và các parallel stream khác trong ứng dụng. Ngoài ra `forEach(list::add)` vào `ArrayList` chung từ nhiều thread gây mất phần tử. Trong ứng dụng web gần như không nên dùng.

> ⚠️ Bẫy (đặc biệt với dev từ .NET): Stream **luôn chạy trong bộ nhớ**, không có tương đương `IQueryable` dịch sang SQL. `repository.findAll().stream().filter(...)` là kéo cả bảng về rồi mới lọc; phải lọc ở query.

**Trả lời phỏng vấn:** *"Stream là pipeline gồm nguồn, các thao tác trung gian lazy và một thao tác kết thúc kích hoạt xử lý. Stream không lưu dữ liệu, chỉ dùng một lần, xử lý theo chiều dọc với short-circuit như findFirst; sorted phải đọc hết đầu vào. map là 1-1, flatMap là 1-n rồi làm phẳng. toMap có bẫy key trùng ném IllegalStateException nên cần merge function, value null thì NPE. Parallel stream chạy trên commonPool dùng chung, nên tuyệt đối không làm blocking I/O trong đó."*

▶ Chạy thử: [`modern/StreamLazinessDemo.java`](../01-java-core/examples/src/main/java/com/tutorial/javacore/modern/StreamLazinessDemo.java) — lazy, xử lý từng phần tử, short-circuit; thêm `.sorted(...)` trước `findFirst` để thấy short-circuit mất tác dụng. [`modern/CollectorsDemo.java`](../01-java-core/examples/src/main/java/com/tutorial/javacore/modern/CollectorsDemo.java) — `groupingBy`, `partitioningBy`, `toMap` ném khi trùng key.
📖 Chi tiết: [Phần 4](../01-java-core/04-java8-den-21-features.md#phần-4-stream-api-chuyên-sâu), [Phần 5](../01-java-core/04-java8-den-21-features.md#phần-5-collectors) và [Phần 6 bản full](../01-java-core/04-java8-den-21-features.md#phần-6-parallel-stream-và-các-bẫy)

---

## 17. Optional dùng đúng cách

Method `findUserByEmail` không tìm thấy thì trả gì? Trả `null` thì signature không cho người gọi biết là có thể null, và họ quên kiểm tra. **`Optional<T>`** là *một cái hộp có thể chứa một giá trị hoặc rỗng*, dùng để **nói rõ ngay trong API** rằng kết quả có thể vắng mặt.

```java
String name = repo.findById(id)
        .map(User::getName)          // có user → lấy tên; rỗng → vẫn rỗng
        .filter(n -> !n.isBlank())
        .orElse("anonymous");
User user = repo.findById(id).orElseThrow(() -> new NotFoundException("User " + id));
```

Câu kinh điển **`orElse` vs `orElseGet`**: `opt.orElse(createDefaultUser())` **luôn** chạy `createDefaultUser()`, kể cả khi Optional có giá trị, vì đó đơn giản là quy tắc của Java: đối số được tính trước khi gọi method. `orElseGet(() -> createDefaultUser())` nhận một lambda và chỉ gọi khi rỗng. Nếu `createDefaultUser()` có ghi DB, dùng nhầm `orElse` sẽ tạo user rác mỗi lần gọi. Quy tắc: `orElse` cho hằng số hoặc giá trị có sẵn, `orElseGet` cho tính toán tốn kém hoặc có side effect.

**Nên**: dùng Optional làm **kiểu trả về** (đây là mục đích thiết kế chính), nối chuỗi `map`/`filter`/`orElseThrow`. **Không nên**: làm field (không Serializable, JPA không hỗ trợ), làm tham số method, bọc collection (`Optional<List<T>>`, hãy trả list rỗng), gọi `get()` không kiểm tra, và tệ nhất là **trả `null` từ method có kiểu Optional**.

**Trả lời phỏng vấn:** *"Optional dùng làm kiểu trả về để nói rõ kết quả có thể vắng mặt, như findById, và xử lý bằng map, filter, orElse, orElseThrow. orElse luôn tính đối số vì đó là đối số method, còn orElseGet chỉ gọi supplier khi rỗng, nên giá trị mặc định tốn kém hoặc có side effect thì dùng orElseGet. Không dùng Optional làm field, tham số, không bọc collection, và tuyệt đối không trả null từ method kiểu Optional."*

▶ Chạy thử: [`modern/OptionalDemo.java`](../01-java-core/examples/src/main/java/com/tutorial/javacore/modern/OptionalDemo.java) — `orElse` luôn tính đối số còn `orElseGet` thì không.
📖 Chi tiết: [Phần 7 bản full](../01-java-core/04-java8-den-21-features.md#phần-7-optional-dùng-đúng-cách)

---

## 18. Record, sealed và pattern matching

**Record** (chính thức Java 16) là *class chở dữ liệu bất biến*. Chỉ một dòng `record Point(int x, int y) {}`, compiler sinh: field `private final`, **canonical constructor** (constructor nhận đủ mọi component theo thứ tự), accessor `x()`/`y()` (**không có tiền tố `get`**), và `equals`/`hashCode`/`toString` dựa trên mọi component. Record ngầm là `final`, không extends được class khác (nhưng implement interface được), không thêm được instance field. **Compact constructor** (constructor không có danh sách tham số) dùng để validate và chuẩn hóa; việc gán field được compiler làm sau khi thân chạy xong:

```java
public record Order(String id, List<String> items) {
    public Order {
        if (id == null) throw new IllegalArgumentException("id null");
        items = List.copyOf(items); // record chỉ bất biến NÔNG: phải defensive copy component mutable
    }
}
```

Record hợp cho DTO, projection, value object, key của map, message Kafka; **không hợp làm JPA entity** vì entity cần constructor không tham số, field sửa được (dirty checking) và class không final để Hibernate tạo proxy.

**Sealed** (chính thức Java 17) cho phép một class/interface *liệt kê chính xác những class được phép kế thừa nó* bằng `permits`. Mỗi class con phải tự khai báo là `final`, `sealed` hoặc `non-sealed` (mở lại cho kế thừa tự do), và phải cùng module (hoặc cùng package nếu không dùng module). Lợi ích chính: compiler biết tập con là **đóng**, nên kiểm tra được **exhaustiveness** (đã xử lý đủ mọi trường hợp chưa).

> 💡 Liên hệ .NET: `sealed` của C# nghĩa là "không ai được kế thừa" (tương đương `final` của Java), còn `sealed` của Java nghĩa là "chỉ những class được liệt kê mới được kế thừa". Cùng một từ, hai nghĩa.

**Pattern matching.** Java 16 có pattern matching cho `instanceof`: `if (obj instanceof String s && s.length() > 5)` gộp kiểm tra kiểu và khai báo biến. Java 21 có pattern matching cho `switch` (case theo kiểu, guard `when`, `case null`) và **record pattern** để "mở" record ngay trong pattern. Ghép cả ba lại:

```java
sealed interface PaymentResult permits Success, Failed, Pending {}
record Success(String txId) implements PaymentResult {}
record Failed(String reason) implements PaymentResult {}
record Pending() implements PaymentResult {}

String message(PaymentResult r) {
    return switch (r) {
        case Success(String txId)               -> "OK " + txId;
        case Failed(String reason) when reason.isBlank() -> "Lỗi không rõ";
        case Failed(String reason)              -> "Lỗi: " + reason;
        case Pending p                          -> "Đang chờ";
        // Không cần default. Thêm Refunded vào permits → switch này LỖI COMPILE.
    };
}
```

Điểm đáng giá là lỗi chuyển từ **runtime** (rơi vào `default -> throw`) sang **compile time**: thêm một trường hợp mới, compiler chỉ ra mọi switch chưa xử lý. Case cụ thể hơn phải đứng trước case tổng quát hơn (quy tắc **dominance**), nếu không compiler báo lỗi. Phong cách này gọi là **data-oriented programming**, thay được Visitor pattern cồng kềnh.

**Trả lời phỏng vấn:** *"Record từ Java 16 là class chở dữ liệu bất biến, compiler sinh constructor, accessor, equals, hashCode, toString; record là final, chỉ bất biến nông nên phải defensive copy trong compact constructor, và không dùng làm JPA entity. Sealed từ Java 17 giới hạn tập class con bằng permits. Kết hợp với pattern matching cho switch và record pattern của Java 21, tôi mô hình hóa domain đóng như PaymentResult gồm Success, Failed, Pending, và compiler kiểm tra exhaustive mà không cần default; thêm trường hợp mới thì lỗi compile thay vì lỗi runtime."*

▶ Chạy thử: [`modern/SealedPatternMatchingDemo.java`](../01-java-core/examples/src/main/java/com/tutorial/javacore/modern/SealedPatternMatchingDemo.java) — thêm một loại lệnh mới vào `permits` để thấy hai switch lỗi compile vì thiếu nhánh.
📖 Chi tiết: [Record](../01-java-core/01-oop-va-ngon-ngu-co-ban.md#phần-9-record), [Sealed](../01-java-core/01-oop-va-ngon-ngu-co-ban.md#phần-10-sealed-classinterface), [Pattern matching](../01-java-core/04-java8-den-21-features.md#phần-10-pattern-matching-instanceof-switch-record-pattern)

---

## 19. Virtual threads (nhắc ngắn)

Mỗi **platform thread** (thread truyền thống) ánh xạ 1-1 với một thread của hệ điều hành, tốn khoảng 1MB stack, nên server chỉ chịu được vài nghìn thread, trong khi phần lớn thời gian của request là **chờ** DB hay HTTP. **Virtual thread** (Java 21) là *thread nhẹ do JVM quản lý*: nhiều virtual thread chạy luân phiên trên vài **carrier thread**; khi gặp blocking I/O, JVM cất stack của nó lên heap (**unmount**) để carrier chạy việc khác, I/O xong thì gắn lại chạy tiếp. Kết quả là viết code blocking tuần tự bình thường mà vẫn chạy được hàng triệu thread đồng thời.

Ba điều cần nói được: virtual thread **không làm code CPU-bound nhanh hơn** (lợi ích là throughput cho tác vụ chờ I/O); **không pool** virtual thread (tạo mới cho mỗi task bằng `Executors.newVirtualThreadPerTaskExecutor()`), giới hạn tài nguyên hạ nguồn bằng `Semaphore`; ở Java 21, blocking bên trong `synchronized` gây **pinning** (bị ghim vào carrier, mất lợi ích), Java 24 đã khắc phục. Spring Boot 3.2+ bật bằng `spring.threads.virtual.enabled=true`. Khác `async/await` của C#, không phải "tô màu" hàm bằng `async`.

▶ Chạy thử: [`modern/VirtualThreadIntroDemo.java`](../01-java-core/examples/src/main/java/com/tutorial/javacore/modern/VirtualThreadIntroDemo.java) — 10.000 tác vụ chờ I/O: pool 200 platform thread (khoảng 5 s) so với virtual thread (khoảng 0,2 s).
📖 Chi tiết: [Phần 12 bản full](../01-java-core/04-java8-den-21-features.md#phần-12-virtual-threads-giới-thiệu); đầy đủ cơ chế, pinning, so sánh reactive ở [03-concurrency.md](03-concurrency.md) và [bản full concurrency](../03-concurrency/04-concurrent-collections-virtual-threads.md#phần-5-virtual-threads-project-loom-java-21).

---

## Câu hỏi phỏng vấn hay gặp nhất

**Q1. Java là pass-by-value hay pass-by-reference?**
<details><summary>Đáp án</summary>

Luôn pass-by-value. Với object, giá trị được copy là reference, nên method sửa được nội dung object (caller thấy) nhưng gán tham số sang object khác thì caller không bị ảnh hưởng. Bằng chứng: không viết được hàm `swap` hai object. Điểm cộng: nói được câu "Java truyền reference theo giá trị" và nhắc Java không có `ref`/`out` như C#.

</details>

**Q2. `==` khác `equals()` thế nào? Vì sao `Integer a = 128, b = 128; a == b` là false?**
<details><summary>Đáp án</summary>

`==` so reference (với primitive thì so giá trị), `equals` so nội dung nếu class override nó. `Integer.valueOf` chỉ cache object cho -128..127, nên 127 thì `==` ra true (cùng object trong cache), 128 thì ra false (hai object khác nhau). Cùng lý do, String phải so bằng `equals` vì `==` chỉ "tình cờ" đúng khi hai chuỗi cùng nằm trong pool.

</details>

**Q3. Nêu contract của equals/hashCode. Override equals mà quên hashCode thì sao?**
<details><summary>Đáp án</summary>

equals phải reflexive, symmetric, transitive, consistent và `equals(null)` là false; hai object equals thì hashCode bắt buộc bằng nhau. Quên hashCode thì hai object "bằng nhau" có identity hash khác nhau, HashMap tìm ở bucket khác nên `contains`/`get` trả false/null và HashSet có thể chứa phần tử trùng. Điểm cộng: nói thêm về key mutable và cách viết equals/hashCode cho JPA entity (business key hoặc id + hashCode hằng số, không dùng `@Data`).

</details>

**Q4. Vì sao String immutable? `new String("abc")` tạo mấy object?**
<details><summary>Đáp án</summary>

Để String pool chia sẻ được an toàn, để bảo mật (nội dung không bị đổi sau khi kiểm tra), thread-safe tự nhiên và cache được hashCode. `new String("abc")` tạo tối đa 2 object: literal `"abc"` trong pool (nếu pool chưa có) và object mới trên heap do `new`.

</details>

**Q5. Interface và abstract class khác nhau thế nào khi interface đã có default method?**
<details><summary>Đáp án</summary>

Interface vẫn không có instance state và constructor, một class implement được nhiều interface nhưng chỉ extends được một class. Default method sinh ra để tiến hóa API (thêm `stream()` vào `Collection`) mà không phá code cũ, nó chỉ làm việc qua các method abstract khác. Tôi mặc định dùng interface, dùng abstract class khi cần state chung hoặc Template Method. Điểm cộng: nêu ba quy tắc giải quyết diamond problem.

</details>

**Q6. ArrayList khác LinkedList thế nào? Khi nào dùng LinkedList?**
<details><summary>Đáp án</summary>

ArrayList là mảng động (get O(1), add cuối amortized O(1), chèn giữa O(n)); LinkedList là danh sách liên kết đôi (thêm xóa hai đầu O(1), get O(n)). Thực tế gần như luôn dùng ArrayList vì cache locality và ít tốn bộ nhớ, kể cả khi chèn giữa; cần queue/stack thì dùng ArrayDeque. LinkedList gần như không có chỗ dùng trong code mới.

</details>

**Q7. HashMap hoạt động thế nào? Vì sao capacity luôn là lũy thừa của 2?**
<details><summary>Đáp án</summary>

Mảng bucket, index tính bằng `(n-1) & (h ^ h>>>16)`; collision thì xâu linked list, bucket từ 8 node và table từ 64 thì thành cây đỏ đen; vượt `capacity × 0.75` thì resize gấp đôi. Lũy thừa của 2 để thay phép chia bằng phép AND, và để khi resize mỗi node chỉ ở lại index cũ hoặc sang `index + oldCap` tùy một bit. Điểm cộng: giải thích XOR 16 bit cao để các bit cao cũng ảnh hưởng tới index.

</details>

**Q8. Vì sao HashMap không thread-safe? Vì sao ConcurrentHashMap không cho null?**
<details><summary>Đáp án</summary>

Hai thread cùng put có thể ghi đè node của nhau, `size++` không nguyên tử, không có đảm bảo visibility; Java 7 còn có thể tạo vòng lặp vô hạn khi resize đồng thời. ConcurrentHashMap cấm null vì trong đa luồng, `get` trả null không phân biệt được "không có key" với "value null", và không thể kiểm tra lại bằng `containsKey` một cách nguyên tử. Điểm cộng: nhắc bẫy check-then-act, phải dùng `putIfAbsent`/`merge`.

</details>

**Q9. ConcurrentModificationException là gì? Làm sao tránh?**
<details><summary>Đáp án</summary>

Iterator fail-fast so `modCount` với `expectedModCount`, thấy khác (collection bị sửa không qua iterator) thì ném CME; hay xảy ra ngay trong một thread khi `list.remove` trong for-each. Tránh bằng `Iterator.remove()`, `removeIf`, duyệt index ngược, hoặc dùng collection đồng thời (CopyOnWriteArrayList duyệt snapshot, ConcurrentHashMap weakly consistent). Điểm cộng: xóa phần tử kế cuối thì không ném CME nhưng bỏ sót phần tử cuối.

</details>

**Q10. `Collections.unmodifiableList` khác `List.of`/`List.copyOf` thế nào?**
<details><summary>Đáp án</summary>

`unmodifiableList` chỉ là view chỉ đọc, list gốc bị sửa thì view thấy thay đổi. `List.of`/`List.copyOf` là immutable thật, độc lập với nguồn, và không cho null (kể cả `contains(null)` ném NPE). Vì vậy muốn class bất biến thật thì defensive copy bằng `List.copyOf`, không phải bọc view.

</details>

**Q11. Type erasure là gì? Hệ quả?**
<details><summary>Đáp án</summary>

Compiler kiểm tra generic lúc compile rồi xóa type argument (thay T bằng bound, chèn cast, sinh bridge method) để tương thích code trước Java 5. Hệ quả: không `new T()`, `new T[]`, `instanceof List<String>`, không overload chỉ khác type argument, `ArrayList<String>` và `ArrayList<Integer>` cùng một class lúc runtime. Điểm cộng: generic trong khai báo (superclass, field) vẫn còn, nên `TypeReference` của Jackson hay Spring Data đọc được kiểu.

</details>

**Q12. Giải thích PECS với ví dụ. Vì sao `List<Integer>` không phải `List<Number>`?**
<details><summary>Đáp án</summary>

Generic invariant vì nếu cho phép thì add được Double vào list Integer qua biến kiểu `List<Number>`. PECS: tham số mà method đọc từ đó (producer) dùng `? extends T`, tham số method ghi vào (consumer) dùng `? super T`, ví dụ `Collections.copy(List<? super T> dest, List<? extends T> src)`. `Comparator<? super T>` cho phép sort `List<Apple>` bằng `Comparator<Fruit>`.

</details>

**Q13. Checked và unchecked exception khác nhau thế nào? Bạn chọn loại nào cho lỗi nghiệp vụ?**
<details><summary>Đáp án</summary>

Checked (con của Exception, không thuộc RuntimeException) bị compiler bắt buộc catch hoặc throws; unchecked (RuntimeException, Error) thì không. Tôi chọn unchecked cho lỗi nghiệp vụ vì checked exception dẫn tới catch rỗng, không hợp lambda và làm lộ chi tiết tầng dưới; Spring cũng dịch SQLException sang DataAccessException. Điểm cộng: nhắc `@Transactional` mặc định không rollback với checked exception.

</details>

**Q14. `finally` có luôn chạy không? Có `return` trong cả try và finally thì sao?**
<details><summary>Đáp án</summary>

Gần như luôn chạy, trừ `System.exit`, JVM crash/bị kill, daemon thread bị dừng khi JVM thoát. `return` trong finally ghi đè giá trị trả về của try và nuốt luôn exception nếu có, nên không bao giờ return/throw trong finally. Còn gán lại biến local trong finally sau `return x` thì không ảnh hưởng, vì giá trị đã được chốt trước.

</details>

**Q15. try-with-resources hoạt động thế nào? Suppressed exception là gì?**
<details><summary>Đáp án</summary>

Tự gọi `close()` cho resource `AutoCloseable` theo thứ tự ngược với khai báo, catch/finally chạy sau khi đã đóng. Nếu thân try ném A và close ném B, A được ném ra còn B được gắn vào A làm suppressed (`getSuppressed()`), nên lỗi gốc không bị mất như khi đóng thủ công trong finally. Điểm cộng: so với C#, exception trong `Dispose` ghi đè lỗi gốc.

</details>

**Q16. Intermediate và terminal operation khác nhau thế nào? Dùng lại stream được không?**
<details><summary>Đáp án</summary>

Intermediate (filter, map, sorted) lazy, trả về Stream mới; terminal (collect, count, findFirst) kích hoạt pipeline. Stream chỉ dùng một lần, gọi terminal lần hai ném `IllegalStateException`. Điểm cộng: stream xử lý theo chiều dọc từng phần tử và có short-circuit, còn `sorted` phải đọc hết đầu vào.

</details>

**Q17. `Collectors.toMap` có những bẫy gì?**
<details><summary>Đáp án</summary>

Key trùng ném `IllegalStateException: Duplicate key`, phải truyền merge function; value null ném NPE; map trả về không giữ thứ tự (truyền `LinkedHashMap::new` nếu cần). Ngoài ra `groupingBy` cũng ném NPE nếu classifier trả null.

</details>

**Q18. `Optional.orElse` khác `orElseGet` thế nào? Optional nên dùng ở đâu?**
<details><summary>Đáp án</summary>

`orElse(x)` luôn tính `x` vì đối số được tính trước khi gọi method; `orElseGet(supplier)` chỉ gọi supplier khi rỗng, nên giá trị mặc định tốn kém hoặc có side effect thì dùng orElseGet. Optional dùng làm kiểu trả về; không làm field, tham số, không bọc collection, không trả null từ method kiểu Optional.

</details>

**Q19. Bạn thiết kế mô hình kết quả thanh toán bằng Java 21 như thế nào?**
<details><summary>Đáp án</summary>

Sealed interface `PaymentResult permits Success, Failed, Pending`, mỗi trường hợp là một record bất biến, xử lý bằng switch pattern matching với record pattern. Compiler kiểm tra exhaustive nên không cần `default`; thêm trường hợp `Refunded` thì mọi switch chưa xử lý đều lỗi compile thay vì lỗi runtime. Điểm cộng: gọi tên được "data-oriented programming" và nói nó thay được Visitor pattern.

</details>

**Q20. Có dùng record làm JPA entity được không?**
<details><summary>Đáp án</summary>

Không. Entity cần constructor không tham số, field sửa được để Hibernate dirty checking, và class không final để tạo proxy lazy loading; record vi phạm cả ba. Record hợp cho DTO, projection của Spring Data, value object, message.

</details>

---

## Bẫy kinh điển (tóm tắt)

1. **"Java truyền object theo tham chiếu."** Sai, vì gán lại tham số không ảnh hưởng caller và không viết được `swap`. Nói đúng: Java luôn pass-by-value, với object thì giá trị được copy là reference.

2. **So sánh String/Integer bằng `==`.** Test với chuỗi literal hay số nhỏ thì "đúng", lên production với chuỗi tạo lúc runtime hay số ≥ 128 thì sai, vì `==` so reference và chỉ trùng hợp đúng nhờ String pool hoặc Integer cache. Luôn dùng `equals` (hoặc `Objects.equals` nếu có thể null).

3. **Override equals mà quên hashCode, hoặc dùng field mutable trong hashCode.** Kết quả là HashSet chứa trùng, `contains` trả false, entry "mồ côi" trong map. Nói đúng: hai object equals thì hashCode phải bằng nhau, và key của HashMap phải bất biến.

4. **"Chèn nhiều thì dùng LinkedList."** Sai trong thực tế, vì LinkedList phải nhảy từng node để tìm vị trí, cache miss liên tục và tốn bộ nhớ. Gần như luôn dùng ArrayList; queue/stack thì ArrayDeque.

5. **"ConcurrentModificationException là lỗi đa luồng."** Trường hợp phổ biến nhất là sửa list trong for-each ngay trong một thread. Cơ chế là `modCount`; xóa đúng cách là `removeIf` hoặc `Iterator.remove`.

6. **"Dùng ConcurrentHashMap là hết race condition."** Từng method riêng lẻ thread-safe, nhưng ghép `containsKey` rồi `put` thì không nguyên tử. Phải dùng `putIfAbsent`, `computeIfAbsent`, `merge`.

7. **"Có exception là `@Transactional` rollback."** Mặc định chỉ rollback với RuntimeException và Error; checked exception thì transaction vẫn commit. Dùng `rollbackFor` hoặc thống nhất dùng unchecked exception.

8. **`return` trong finally, hoặc `opt.orElse(createDefault())`.** Cả hai đều "chạy ngầm" thứ bạn không ngờ: finally nuốt exception gốc, `orElse` luôn chạy đối số kể cả khi Optional có giá trị. Không return trong finally; giá trị mặc định tốn kém thì dùng `orElseGet`.

---

## Checklist trước buổi phỏng vấn

- [ ] Giải thích được Java luôn pass-by-value bằng ví dụ `mutate` vs `reassign` và hàm `swap`.
- [ ] Giải thích được HashMap dùng hashCode và equals thế nào, contract của chúng, và hậu quả khi quên hashCode hoặc dùng key mutable.
- [ ] Giải thích được vì sao String immutable, String pool hoạt động ra sao, và vì sao nối chuỗi trong vòng lặp phải dùng StringBuilder.
- [ ] So sánh được interface với abstract class (kể cả sau Java 8), và nêu được ba quy tắc giải quyết diamond problem.
- [ ] Giải thích được Integer cache -128..127 và NPE khi unboxing null.
- [ ] Mô tả được luồng `put` của HashMap: hash, index, collision, treeify (8 và 64), resize (0.75, gấp đôi), và vì sao không thread-safe.
- [ ] Giải thích được cơ chế fail-fast bằng `modCount` và các cách xóa phần tử an toàn khi duyệt.
- [ ] Giải thích được type erasure và các hệ quả, cùng quy tắc PECS với ví dụ `Collections.copy`.
- [ ] Phân biệt được checked/unchecked, ba bẫy của finally, và cách try-with-resources giữ lỗi gốc bằng suppressed exception.
- [ ] Giải thích được stream lazy và xử lý theo chiều dọc, bẫy `toMap`, bẫy parallel stream với blocking I/O, `orElse` vs `orElseGet`.
- [ ] Viết được ví dụ sealed + record + switch pattern matching và giải thích lợi ích exhaustiveness.
