# 01. OOP và ngôn ngữ Java cơ bản

> Mức độ ưu tiên: ⭐⭐⭐ (rất hay hỏi) — Thời gian ôn đề xuất: 6–8 giờ

## Mục lục

- [Checklist kiến thức cần nắm](#checklist-kiến-thức-cần-nắm)
- [Phần 1: 4 tính chất OOP](#phần-1-4-tính-chất-oop)
- [Phần 2: Pass-by-value trong Java](#phần-2-pass-by-value-trong-java)
- [Phần 3: Các method của Object, equals/hashCode contract](#phần-3-các-method-của-object-equalshashcode-contract)
- [Phần 4: String, String pool, immutability, StringBuilder](#phần-4-string-string-pool-immutability-stringbuilder)
- [Phần 5: static và final](#phần-5-static-và-final)
- [Phần 6: Access modifiers](#phần-6-access-modifiers)
- [Phần 7: Interface vs abstract class](#phần-7-interface-vs-abstract-class)
- [Phần 8: Nested, inner, local, anonymous class](#phần-8-nested-inner-local-anonymous-class)
- [Phần 9: Record](#phần-9-record)
- [Phần 10: Sealed class/interface](#phần-10-sealed-classinterface)
- [Phần 11: Enum nâng cao](#phần-11-enum-nâng-cao)
- [Phần 12: Wrapper class & autoboxing](#phần-12-wrapper-class--autoboxing)
- [Phần 13: Thiết kế immutable class](#phần-13-thiết-kế-immutable-class)
- [Phần 14: Các item quan trọng trong Effective Java](#phần-14-các-item-quan-trọng-trong-effective-java)
- [Góc nhìn từ .NET](#góc-nhìn-từ-net)
- [Câu hỏi phỏng vấn thường gặp](#câu-hỏi-phỏng-vấn-thường-gặp)
- [Bẫy thường gặp & câu hỏi follow-up](#bẫy-thường-gặp--câu-hỏi-follow-up)
- [Bài tập thực hành](#bài-tập-thực-hành)
- [Tài liệu tham khảo](#tài-liệu-tham-khảo)

## Checklist kiến thức cần nắm

- [ ] Giải thích được 4 tính chất OOP bằng ví dụ nghiệp vụ thật, và nói rõ overloading được quyết định lúc compile còn overriding được quyết định lúc runtime.
- [ ] Chứng minh được Java luôn truyền tham số theo giá trị (pass-by-value), kể cả khi tham số là object, bằng ví dụ hàm `swap`.
- [ ] Đọc thuộc 5 điều kiện của contract `equals()` (reflexive, symmetric, transitive, consistent, so với `null` thì `false`) và giải thích vì sao nó gắn chặt với `hashCode()`.
- [ ] Giải thích được chuyện gì xảy ra với `HashMap`/`HashSet` khi override `equals` mà quên `hashCode`.
- [ ] Giải thích được String pool, `intern()`, khác biệt giữa `==` và `equals`, và vì sao String được thiết kế bất biến.
- [ ] Phân biệt được `String`, `StringBuilder`, `StringBuffer`, và biết compiler xử lý toán tử `+` thế nào (Java 9+ dùng `invokedynamic`).
- [ ] Nắm được ý nghĩa của `static` (field, method, block, nested class), `final` (biến, method, class) và khái niệm "effectively final".
- [ ] Phân biệt được 4 mức access modifier, đặc biệt là package-private (mặc định) và `protected` của Java rộng hơn C#.
- [ ] So sánh được interface và abstract class, biết default/static/private method trong interface, và cách Java xử lý diamond problem.
- [ ] Phân biệt được static nested class với inner class, và giải thích được vì sao inner class có thể gây memory leak.
- [ ] Biết record được compiler sinh ra những gì, compact constructor dùng để làm gì, và record có những giới hạn nào.
- [ ] Biết dùng sealed class/interface với `permits`, `final`/`sealed`/`non-sealed`, và kết hợp với pattern matching để compiler kiểm tra đủ trường hợp.
- [ ] Viết được enum có field, constructor, abstract method; biết khi nào dùng `EnumSet`/`EnumMap`; biết vì sao enum là cách tốt nhất để viết singleton.
- [ ] Giải thích được autoboxing, NPE khi unboxing, Integer cache -128..127 và vì sao dùng `==` trên wrapper là bẫy.
- [ ] Thiết kế được một immutable class đúng chuẩn, có defensive copy.
- [ ] Kể được các item Effective Java hay hỏi: static factory, builder, composition over inheritance, minimize mutability...

---

## Phần 1: 4 tính chất OOP

Bốn tính chất OOP (encapsulation, inheritance, polymorphism, abstraction) là câu hỏi "khởi động" gần như buổi phỏng vấn nào cũng có. Với vị trí senior, interviewer không muốn nghe định nghĩa sách giáo khoa, mà muốn nghe bạn **giải thích vì sao từng tính chất tồn tại và nó sai ở đâu khi dùng sai**. Phần này đi qua từng tính chất theo hướng đó.

### 1.1 Encapsulation (Đóng gói)

#### Bài toán: ai cũng sửa được dữ liệu thì dữ liệu sẽ sai

Giả sử bạn viết class tài khoản ngân hàng theo kiểu "cho nhanh":

```java
public class BankAccount {
    public long balance;   // ai cũng đọc/ghi trực tiếp được
}

// Ở một service nào đó, một đồng nghiệp viết:
account.balance -= amount;   // không kiểm tra gì cả, balance có thể âm
```

Quy tắc nghiệp vụ "số dư không bao giờ âm" bây giờ phụ thuộc vào việc **mọi** chỗ trong codebase đều nhớ kiểm tra. Chỉ cần một chỗ quên là dữ liệu sai, và bạn không biết tìm lỗi ở đâu vì có hàng trăm chỗ ghi vào `balance`.

#### Ý tưởng

**Encapsulation** (đóng gói) nghĩa là: *giấu trạng thái bên trong object, chỉ cho bên ngoài tác động qua các method do chính class kiểm soát*. Mục đích thật sự **không phải** là "viết getter/setter cho mọi field", mà là **bảo vệ invariant**. **Invariant** là *một ràng buộc luôn luôn đúng với object trong suốt vòng đời của nó*, ví dụ "số dư ≥ 0".

```java
public class BankAccount {
    private long balance; // giấu trạng thái: bên ngoài không gán trực tiếp được

    public void withdraw(long amount) {
        // Invariant "balance không bao giờ âm" chỉ được kiểm tra ở MỘT chỗ duy nhất
        if (amount <= 0) throw new IllegalArgumentException("amount must be > 0");
        if (amount > balance) throw new IllegalStateException("insufficient funds");
        balance -= amount;
    }

    public long getBalance() { return balance; }
    // KHÔNG có setBalance(): một setter tùy tiện sẽ phá vỡ đúng invariant mà ta vừa bảo vệ
}
```

Giờ muốn trừ tiền thì bắt buộc phải gọi `withdraw`, và mọi kiểm tra nằm gọn trong đó. Nếu sau này thêm quy tắc "rút quá 50 triệu phải ghi log kiểm toán", bạn chỉ sửa một chỗ.

> 💡 **Hình dung đời thường**: encapsulation giống quầy giao dịch ngân hàng. Bạn không được tự vào két lấy tiền; bạn đưa yêu cầu qua quầy, nhân viên kiểm tra số dư, giấy tờ rồi mới xử lý. Két (state) được giấu, quầy (method public) là cửa duy nhất.

#### Bẫy hay gặp: "Anemic domain model"

Rất nhiều project Spring có entity chỉ gồm field + getter/setter, còn toàn bộ logic nằm ở service:

```java
// Service tự kiểm tra rồi set thẳng: logic nghiệp vụ "rò" ra ngoài entity
if (account.getBalance() >= amount) {
    account.setBalance(account.getBalance() - amount);
}
```

Kiểu thiết kế này gọi là **anemic domain model** (mô hình "thiếu máu": object chỉ là túi dữ liệu, không có hành vi). Về bản chất nó vi phạm encapsulation, vì ai cũng có thể gọi `setBalance` với giá trị bất kỳ. Trong Spring hay gặp do JPA entity được sinh kèm getter/setter cho mọi field. Khi hợp lý, hãy đặt logic nghiệp vụ vào entity (ví dụ `account.withdraw(amount)`), service chỉ điều phối.

> 💡 **Liên hệ .NET**: C# có **property** (`public long Balance { get; private set; }`) nên viết encapsulation gọn hơn. Java không có property, phải dùng getter/setter thủ công, Lombok, hoặc record. Nhưng nguyên tắc vẫn vậy: đừng mở setter chỉ vì "tiện".

### 1.2 Inheritance (Kế thừa)

#### Các quy tắc cơ bản

**Inheritance** (kế thừa) cho phép một class (class con, **subclass**) dùng lại field và method của class khác (class cha, **superclass**) bằng từ khóa `extends`. Ba quy tắc cần nhớ:

1. Java chỉ cho **kế thừa đơn** với class: một class chỉ `extends` được **một** class, nhưng có thể `implements` **nhiều** interface.
2. Mọi class ngầm định kế thừa `java.lang.Object`, kể cả khi bạn không viết `extends`.
3. Constructor **không được kế thừa**. Constructor của class con luôn phải gọi một constructor của class cha bằng `super(...)` ở dòng đầu tiên. Nếu bạn không viết, compiler tự chèn `super()` (không tham số). Nếu class cha không có constructor không tham số, code sẽ lỗi compile.

```java
class Animal {
    protected String name;
    Animal(String name) { this.name = name; }
    String sound() { return "..."; }
}

class Dog extends Animal {
    Dog(String name) { super(name); } // bắt buộc phải viết, vì Animal không có constructor không tham số
    @Override
    String sound() { return "Woof"; }
}
```

#### Bài toán: kế thừa làm class con phụ thuộc vào "ruột" của class cha

Kế thừa trông tiện, nhưng có một vấn đề lớn mà Effective Java Item 18 (*"Favor composition over inheritance"*) nêu bằng ví dụ kinh điển sau. Yêu cầu: tạo một `HashSet` có đếm tổng số phần tử từng được thêm vào.

```java
// Cách sai: kế thừa HashSet
class CountingSet<E> extends java.util.HashSet<E> {
    int addCount = 0;

    @Override public boolean add(E e) {
        addCount++;
        return super.add(e);
    }

    @Override public boolean addAll(java.util.Collection<? extends E> c) {
        addCount += c.size();
        return super.addAll(c);
    }
}

var s = new CountingSet<String>();
s.addAll(List.of("a", "b", "c"));
System.out.println(s.addCount); // In ra 6, không phải 3!
```

Đi từng bước để thấy vì sao ra 6:

1. `s.addAll(...)` chạy method `addAll` mà ta override. Dòng `addCount += c.size()` cộng 3.
2. Ta gọi `super.addAll(c)`. Method này (thực ra được cài trong `AbstractCollection`, class cha của `HashSet`) duyệt từng phần tử và gọi `add(e)` cho mỗi phần tử.
3. Nhưng `add` là method **đã bị override**, và Java gọi method theo kiểu thực của object (đây là polymorphism, xem 1.3). Kiểu thực là `CountingSet`, nên `add` của **ta** được gọi, và mỗi lần nó lại `addCount++`.
4. Kết quả: 3 (từ `addAll`) + 3 (từ ba lần `add`) = 6.

Vấn đề cốt lõi: class con của bạn bị phụ thuộc vào một **chi tiết cài đặt nội bộ** của class cha ("`addAll` có tự gọi `add` hay không"). Chi tiết này không được ghi trong hợp đồng của `HashSet`, và có thể đổi ở phiên bản JDK sau. Hiện tượng này gọi là **fragile base class** (class cha "dễ vỡ"): class cha đổi ruột một chút là class con hỏng, dù không ai đổi API.

#### Giải pháp: composition (bọc lại thay vì kế thừa)

**Composition** nghĩa là *class của bạn chứa một object khác bên trong và chuyển tiếp (forward) lời gọi cho nó*, thay vì trở thành class con của nó.

```java
class CountingSet<E> {
    private final Set<E> inner = new HashSet<>(); // chứa, không kế thừa
    private int addCount = 0;

    public boolean add(E e) {
        addCount++;
        return inner.add(e);
    }

    public boolean addAll(Collection<? extends E> c) {
        addCount += c.size();
        return inner.addAll(c); // inner.addAll có gọi inner.add, nhưng đó là add của HashSet, không phải của ta
    }

    public int addCount() { return addCount; }
}
```

Giờ `inner.addAll` có gọi `add` bên trong cũng không sao, vì đó là `add` của `HashSet`, không phải `add` của `CountingSet`. Kết quả đúng là 3. Trong thực tế bạn sẽ cho class này `implements Set<E>` và forward toàn bộ method (Effective Java gọi là `ForwardingSet` + `InstrumentedSet`). Đây chính là **Decorator pattern**.

> 💡 **Hình dung đời thường**: kế thừa giống việc bạn "nhận nuôi" toàn bộ thói quen của người cha, kể cả những thói quen bạn không biết. Composition giống việc bạn **thuê** một người làm việc cho mình: bạn chỉ dùng những gì họ cam kết trên hợp đồng (API public), còn họ làm bên trong thế nào thì không ảnh hưởng tới bạn.

Kế thừa vẫn hợp lý khi quan hệ thật sự là **"is-a"** (là một) và class cha được **thiết kế để kế thừa** (có tài liệu mô tả method nào gọi method nào), hoặc cả hai class nằm cùng package do cùng một đội kiểm soát.

### 1.3 Polymorphism (Đa hình)

**Polymorphism** (đa hình) là khả năng *cùng một lời gọi method nhưng chạy ra hành vi khác nhau tùy vào ngữ cảnh*. Java có hai loại, và điểm mấu chốt để phân biệt là **thời điểm** quyết định method nào được chạy.

#### Overloading: quyết định lúc compile, theo kiểu khai báo

**Overloading** (nạp chồng) là *nhiều method cùng tên nhưng khác danh sách tham số trong cùng một class*. Compiler chọn method nào **ngay lúc biên dịch**, dựa trên **kiểu khai báo** (static type) của đối số, tức là kiểu bạn viết ở khai báo biến, không phải kiểu thật của object lúc chạy.

```java
class Printer {
    void print(Object o) { System.out.println("Object"); }
    void print(String s) { System.out.println("String"); }
}

Object o = "hello";        // kiểu khai báo: Object; kiểu thật lúc chạy: String
new Printer().print(o);    // In ra "Object"
```

Vì sao in "Object"? Lúc compile, compiler chỉ biết `o` có kiểu `Object` (nó không chạy code nên không biết bên trong là String). Nó chọn `print(Object)` và ghi cứng lựa chọn đó vào bytecode. Lúc runtime, JVM chỉ việc gọi đúng method đã được chọn.

Khi có nhiều overload cùng khớp, compiler tìm theo **3 giai đoạn**, dừng ở giai đoạn đầu tiên tìm được:
1. Tìm method khớp mà **không** cần autoboxing và không cần varargs.
2. Nếu không có, cho phép autoboxing/unboxing (ví dụ `int` thành `Integer`).
3. Nếu vẫn không có, mới xét varargs (`int...`).

Vì vậy với `void f(long x)` và `void f(Integer x)`, lời gọi `f(5)` sẽ chọn `f(long)`: mở rộng `int` thành `long` thuộc giai đoạn 1, còn boxing thành `Integer` thuộc giai đoạn 2.

Lưu ý: chỉ khác kiểu trả về thì **không** tạo thành overload, compiler sẽ báo lỗi trùng method.

#### Overriding: quyết định lúc runtime, theo kiểu thật của object

**Overriding** (ghi đè) là *class con định nghĩa lại một method của class cha với cùng signature*. Method nào được chạy chỉ được quyết định **lúc runtime**, dựa vào **kiểu thật** của object. Cơ chế này gọi là **dynamic dispatch**: JVM nhìn vào object thật, tra bảng method của class đó (thường cài đặt bằng **vtable** cho class và **itable** cho interface) để tìm phiên bản đúng.

```java
Animal a = new Dog("Rex");   // kiểu khai báo Animal, kiểu thật Dog
System.out.println(a.sound()); // "Woof": JVM nhìn kiểu thật là Dog
```

Các quy tắc để override hợp lệ, kèm lý do:
1. **Cùng tên, cùng danh sách tham số.** Khác tham số thì thành overload, không phải override.
2. **Kiểu trả về giống hệt, hoặc là kiểu con** của kiểu trả về gốc. Trường hợp kiểu con gọi là **covariant return type**, ví dụ cha trả `Animal`, con trả `Dog`. Hợp lệ vì người gọi mong một `Animal` và `Dog` cũng là `Animal`.
3. **Access modifier không được hẹp hơn.** Cha là `public` thì con không được là `protected`. Nếu được phép, code đang gọi qua kiểu cha sẽ bỗng nhiên không gọi được nữa.
4. **Không được ném checked exception mới hoặc rộng hơn.** Người gọi qua kiểu cha chỉ chuẩn bị `catch` những exception mà method cha khai báo.
5. Method `static` **không override được**, chỉ bị **che** (method hiding). Method `private` cũng không override được (class con không nhìn thấy nó). Method `final` thì bị cấm override.

Ví dụ về method hiding:

```java
class Parent { static String who() { return "Parent"; } }
class Child extends Parent { static String who() { return "Child"; } }

Parent p = new Child();
p.who(); // "Parent": static method được chọn theo kiểu khai báo (Parent), không có dynamic dispatch
```

Static method thuộc về class chứ không thuộc về object, nên không có "kiểu thật của object" nào để tra. Compiler chọn theo kiểu khai báo, giống overloading. Viết `p.who()` qua một biến instance là được phép nhưng gây hiểu nhầm, IDE sẽ cảnh báo.

> 💡 **Liên hệ .NET**: Trong Java, **mọi instance method không phải `private`, `static`, `final` đều mặc định là virtual**. Trong C# thì ngược lại: method mặc định không virtual, bạn phải viết `virtual` ở cha và `override` ở con. Annotation `@Override` trong Java **không bắt buộc**, nó chỉ nhờ compiler kiểm tra "method này thật sự override một method của cha", nhưng nên luôn dùng để bắt lỗi gõ sai tên hoặc sai tham số. Muốn chặn override trong Java thì dùng `final` (tương đương `sealed override` của C#).

Bảng tóm tắt:

| | Overloading | Overriding |
|---|---|---|
| Là gì | Nhiều method cùng tên, khác tham số | Class con định nghĩa lại method của class cha |
| Quyết định lúc nào | Lúc compile | Lúc runtime |
| Dựa vào đâu | Kiểu khai báo của đối số | Kiểu thật của object nhận lời gọi |
| Tên gọi khác | Static (compile-time) polymorphism | Dynamic (runtime) polymorphism |
| Áp dụng cho static method? | Có | Không, static chỉ bị che (hiding) |

### 1.4 Abstraction (Trừu tượng)

**Abstraction** (trừu tượng hóa) là *chỉ cho người dùng thấy object làm được "cái gì", giấu đi "làm như thế nào"*. Công cụ chính trong Java là interface và abstract class.

Ví dụ quen thuộc: `List` là một abstraction ("một dãy phần tử có thứ tự, truy cập theo chỉ số"), còn `ArrayList` và `LinkedList` là hai cách cài đặt. Nếu code của bạn khai báo `List<Order> orders` thay vì `ArrayList<Order> orders`, bạn có thể đổi cài đặt mà không phải sửa nơi dùng. Ở mức kiến trúc, đây là nền tảng của **Dependency Inversion**: module cấp cao phụ thuộc vào abstraction (interface `PaymentGateway`), không phụ thuộc vào cài đặt cụ thể (`VnPayGateway`). Spring DI được xây trên ý tưởng này.

Phân biệt với encapsulation (hay bị hỏi): encapsulation là **giấu dữ liệu** để bảo vệ invariant của một object; abstraction là **giấu cách cài đặt** để người dùng chỉ phụ thuộc vào hợp đồng. Hai cái bổ trợ nhau nhưng giải quyết hai vấn đề khác nhau.

**Khi phỏng vấn, trả lời gọn như sau:** *"Encapsulation là giấu state và chỉ cho thay đổi qua method để bảo vệ invariant, chứ không phải viết getter/setter cho mọi field. Inheritance cho dùng lại code nhưng làm class con phụ thuộc vào chi tiết cài đặt của class cha, nên tôi ưu tiên composition, ví dụ kinh điển là `CountingSet extends HashSet` đếm sai vì `addAll` gọi `add`. Polymorphism có hai loại: overloading chọn lúc compile theo kiểu khai báo, overriding chọn lúc runtime theo kiểu thật của object. Abstraction là phụ thuộc vào interface thay vì cài đặt cụ thể, nền tảng của DI trong Spring."*

---

## Phần 2: Pass-by-value trong Java

### 2.1 Bài toán: hàm swap không hoạt động

Bạn chuyển từ C# sang, quen viết hàm hoán đổi hai biến bằng `ref`. Trong Java bạn thử:

```java
static void swap(int a, int b) { int t = a; a = b; b = t; }

int x = 1, y = 2;
swap(x, y);
System.out.println(x + " " + y); // In "1 2": không có gì thay đổi
```

Với số nguyên thì nhiều người chấp nhận. Nhưng với object thì sao? Rất nhiều người tin rằng "Java truyền object theo tham chiếu", và đó là câu trả lời **sai** mà interviewer đang chờ để bắt lỗi.

### 2.2 Quy tắc: Java LUÔN pass-by-value

**Pass-by-value** (truyền theo giá trị) nghĩa là *khi gọi method, giá trị của đối số được **copy** vào tham số*. Method làm gì với bản copy thì biến gốc của người gọi không bị ảnh hưởng. Ngược lại, **pass-by-reference** nghĩa là tham số chính là "bí danh" của biến gốc, gán lại tham số thì biến gốc cũng đổi theo (như `ref` trong C#).

Java **luôn** pass-by-value. Điều gây nhầm lẫn nằm ở chỗ **cái gì được copy**:
- Với kiểu primitive (`int`, `long`...), giá trị số được copy.
- Với object, biến của bạn không chứa object mà chứa một **reference** (có thể hiểu là "địa chỉ" trỏ tới object trên heap). Thứ được copy là **giá trị của reference đó**, không phải object.

Hệ quả là có hai tình huống trông "ngược nhau":

```java
public class PassByValueDemo {
    static void reassign(StringBuilder sb) {
        sb = new StringBuilder("new"); // chỉ gán lại BẢN COPY của reference, người gọi không thấy
    }

    static void mutate(StringBuilder sb) {
        sb.append(" world"); // sửa chính object mà cả hai reference cùng trỏ tới, người gọi thấy
    }

    public static void main(String[] args) {
        StringBuilder sb = new StringBuilder("hello");
        reassign(sb);
        System.out.println(sb); // hello
        mutate(sb);
        System.out.println(sb); // hello world
    }
}
```

Đi từng bước:

1. Trong `main`, biến `sb` chứa reference trỏ tới object `StringBuilder("hello")` trên heap.
2. Gọi `mutate(sb)`: Java copy giá trị reference vào tham số `sb` của `mutate`. Giờ có **hai biến** (một ở `main`, một ở `mutate`) cùng chứa một địa chỉ, tức cùng trỏ tới **một object**.
3. `sb.append(" world")` đi theo địa chỉ và sửa object đó. Vì `main` cũng trỏ tới object ấy, `main` thấy thay đổi.
4. Với `reassign(sb)`: dòng `sb = new StringBuilder("new")` chỉ ghi một địa chỉ mới vào **biến tham số** của `reassign`. Biến `sb` của `main` vẫn giữ địa chỉ cũ, nên không thấy gì.

```
Stack (main)        Heap
 sb ──────────┐
              ├──► [StringBuilder "hello world"]
Stack (mutate)│
 sb ──────────┘    (hai biến khác nhau, cùng chứa một địa chỉ)

Sau khi reassign gán lại:
Stack (main)    sb ──────► [StringBuilder "hello"]
Stack (reassign) sb ─────► [StringBuilder "new"]   (object mới, main không biết)
```

Câu nói chính xác là: **"Java truyền reference theo giá trị"** (passes references by value). Đó khác hẳn với "pass-by-reference".

> 💡 **Hình dung đời thường**: reference giống tờ giấy ghi địa chỉ nhà. Khi gọi method, Java photo tờ giấy đưa cho method. Method có thể theo địa chỉ đến sơn lại nhà (mutate), và bạn sẽ thấy nhà mình đổi màu. Nhưng nếu method xé tờ photo và ghi địa chỉ khác (reassign), tờ giấy gốc trong tay bạn vẫn ghi địa chỉ cũ.

### 2.3 Chứng minh khi bị hỏi

Cách chứng minh gọn nhất: viết `swap(Object a, Object b)`. Không có cách nào trong Java viết được hàm này để hoán đổi hai biến của người gọi. Nếu Java là pass-by-reference thì hàm swap sẽ chạy được, như trong C# với `ref`.

> 💡 **Liên hệ .NET**: C# mặc định cũng truyền reference theo giá trị (giống Java), nhưng có thêm `ref`, `out`, `in` để truyền theo tham chiếu thật sự. **Java không có tương đương nào.** Khi cần "trả về nhiều giá trị", trong Java bạn dùng một record/object chứa kết quả (`record Result(long total, int count)`). Các cách "hack" như truyền mảng một phần tử hay `AtomicReference` để method ghi vào thì chạy được nhưng khó đọc, chỉ nên dùng khi bất đắc dĩ.

**Khi phỏng vấn, trả lời gọn như sau:** *"Java luôn pass-by-value. Với object, giá trị được copy là reference, nên method có thể sửa nội dung object và người gọi thấy thay đổi, nhưng nếu method gán tham số sang object khác thì người gọi không bị ảnh hưởng. Bằng chứng là không viết được hàm swap hai object trong Java. Java không có `ref`/`out` như C#, muốn trả nhiều giá trị thì dùng record."*

---

## Phần 3: Các method của Object, equals/hashCode contract

### 3.1 Các method của `java.lang.Object`

Vì mọi class đều kế thừa `Object`, mọi object đều có sẵn một bộ method. Bạn cần biết hành vi mặc định của từng method để hiểu khi nào phải override:

- **`equals(Object)`**: mặc định so sánh **reference** (giống `==`), tức là chỉ `true` khi hai biến trỏ tới cùng một object. Muốn so sánh theo nội dung thì phải override.
- **`hashCode()`**: mặc định trả về **identity hash**, một số gắn với chính object đó. Nó không nhất thiết là địa chỉ bộ nhớ (JVM có thể sinh ngẫu nhiên rồi lưu vào header của object).
- **`toString()`**: mặc định trả về dạng `ClassName@hexHashCode`, ví dụ `Order@1b6d3586`. Nên override để log dễ đọc (Effective Java Item 12).
- **`getClass()`**: là method `final`, trả về class thật lúc runtime của object.
- **`clone()`**: là method `protected`, chỉ chạy được khi class implement `Cloneable`, và chỉ copy nông (shallow copy). Effective Java khuyên tránh, dùng copy constructor hoặc static factory thay thế (xem câu Q27).
- **`finalize()`**: được GC gọi trước khi thu hồi object. **Deprecated từ Java 9, deprecated for removal từ Java 18 (JEP 421).** Không dùng; thay bằng `try-with-resources` hoặc `java.lang.ref.Cleaner`.
- **`wait()`, `notify()`, `notifyAll()`**: đều `final`, dùng phối hợp với monitor (`synchronized`) để các thread chờ/đánh thức nhau. Xem phần concurrency.

Hai method quan trọng nhất trong phỏng vấn là `equals` và `hashCode`, vì chúng quyết định `HashMap`, `HashSet` có hoạt động đúng hay không.

### 3.2 Bài toán: tìm một object "bằng nhau" trong HashSet nhưng không thấy

```java
class Point {
    final int x, y;
    Point(int x, int y) { this.x = x; this.y = y; }

    @Override public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof Point p)) return false; // pattern matching cho instanceof, Java 16+
        return x == p.x && y == p.y;
    }
    // QUÊN override hashCode!
}

var set = new java.util.HashSet<Point>();
set.add(new Point(1, 2));
System.out.println(set.contains(new Point(1, 2))); // gần như chắc chắn in false
```

`equals` đã đúng, hai điểm (1,2) rõ ràng "bằng nhau". Vậy tại sao `contains` trả `false`? Để hiểu, phải biết `HashSet` (thực chất là `HashMap` bên trong) tìm phần tử thế nào.

### 3.3 HashMap dùng hashCode và equals thế nào

`HashMap` chia dữ liệu vào một mảng các "ngăn", gọi là **bucket**. Khi bạn gọi `contains(x)` hoặc `get(x)`:

1. HashMap gọi `x.hashCode()` để lấy một số nguyên.
2. Từ số đó, nó tính ra chỉ số bucket (đại khái là `hash % số_bucket`, thực tế dùng phép AND bit sau khi trộn bit).
3. Nó **chỉ** tìm trong bucket đó. Trong bucket có thể có vài phần tử (do trùng hash), nó gọi `equals` với từng phần tử để tìm phần tử đúng.

```
contains(new Point(1,2))
   │
   ├─(1) hashCode() = 98765   (identity hash của object MỚI)
   ├─(2) bucket = 98765 % 16 = 13
   └─(3) tìm trong bucket 13 ... không có gì → false
         (Point(1,2) cũ nằm ở bucket 7 vì identity hash của nó khác)
```

Quay lại ví dụ: vì không override `hashCode`, mỗi object `Point` có identity hash riêng. Object được `add` nằm ở một bucket, object dùng để `contains` có hash khác nên HashMap đi tìm ở bucket khác. `equals` **không bao giờ được gọi**, vì HashMap đã tìm sai chỗ ngay từ bước 2.

> 💡 **Hình dung đời thường**: hashCode giống số tủ đồ trong siêu thị, equals giống việc mở tủ ra xem có đúng đồ của mình không. Nếu bạn nhớ sai số tủ, bạn sẽ mở nhầm tủ và kết luận "đồ mất rồi", dù đồ vẫn nằm nguyên trong tủ đúng.

Cách sửa:

```java
@Override public int hashCode() {
    return java.util.Objects.hash(x, y);
    // Tiện, nhưng mỗi lần gọi tạo một mảng varargs và boxing x, y.
    // Nếu ở hot path (gọi hàng triệu lần), tự tính: 31 * x + y
}
```

### 3.4 Contract của `equals()`

Vì HashMap, HashSet, `List.contains`, `indexOf`... đều dựa vào `equals`, JDK đặt ra một "hợp đồng" (contract) mà mọi cài đặt `equals` phải tuân theo. Vi phạm thì các collection sẽ cho kết quả khó lường.

1. **Reflexive** (phản xạ): `x.equals(x)` phải là `true`. Một object luôn bằng chính nó.
2. **Symmetric** (đối xứng): nếu `x.equals(y)` là `true` thì `y.equals(x)` cũng phải `true`.
3. **Transitive** (bắc cầu): nếu `x.equals(y)` và `y.equals(z)` thì `x.equals(z)`.
4. **Consistent** (nhất quán): gọi nhiều lần phải cho cùng kết quả, miễn là các field dùng để so sánh không đổi.
5. **Non-null**: `x.equals(null)` phải là `false` (và không được ném exception).

### 3.5 Contract của `hashCode()`

1. Gọi nhiều lần trên cùng object (khi các field dùng trong `equals` không đổi) phải trả về cùng một giá trị, **trong một lần chạy ứng dụng**. Giữa hai lần chạy thì được phép khác.
2. **Nếu `a.equals(b)` thì bắt buộc `a.hashCode() == b.hashCode()`.** Đây là điều kiện bị vi phạm trong ví dụ `Point` ở trên.
3. Chiều ngược lại **không** bắt buộc: hai object khác nhau được phép trùng hash (gọi là **collision**, va chạm). Nhưng hash càng phân tán thì các phần tử càng chia đều vào bucket, HashMap càng nhanh. Trường hợp xấu nhất là mọi object trả cùng một hash: HashMap vẫn đúng nhưng chậm như duyệt danh sách.

Câu tóm tắt dễ nhớ: **"equals bằng nhau thì hash phải bằng nhau; hash bằng nhau thì equals chưa chắc bằng nhau."**

### 3.6 Các lỗi equals hay gặp

**Lỗi 1: dùng `instanceof` khi class con thêm field.** Giả sử `ColorPoint extends Point` thêm field `color`, và `ColorPoint.equals` so sánh cả màu:

```java
Point p = new Point(1, 2);
ColorPoint cp = new ColorPoint(1, 2, RED);
p.equals(cp);  // true: Point.equals dùng instanceof Point, cp cũng là Point, x y bằng nhau
cp.equals(p);  // false: ColorPoint.equals đòi o phải là ColorPoint
```

Vi phạm symmetric. Nếu cố sửa để `ColorPoint` "bỏ qua màu khi so với Point thường" thì lại vi phạm transitive (RED(1,2) bằng (1,2), (1,2) bằng BLUE(1,2), nhưng RED khác BLUE). Effective Java Item 10 kết luận: **không có cách nào kế thừa một class có thể tạo instance, thêm field tham gia so sánh, mà vẫn giữ được contract equals**. Giải pháp là dùng composition: `ColorPoint` chứa một `Point` thay vì kế thừa nó.

**Lỗi 2: dùng `getClass() != o.getClass()` để chặn vấn đề trên.** Cách này đảm bảo symmetric, nhưng làm object của class con không bao giờ bằng object của class cha, kể cả khi class con không thêm field nào. Điều này vi phạm **nguyên lý Liskov** (object của class con phải dùng thay được cho object của class cha). Và quan trọng hơn trong Spring: **Hibernate proxy là class con của entity**, nên `getClass()` của proxy khác với của entity thật, dẫn tới `equals` trả `false` cho cùng một bản ghi.

**Lỗi 3: dùng field có thể thay đổi để tính hashCode.**

```java
var p = new MutablePoint(1, 2);
set.add(p);       // p nằm ở bucket tính từ hash(1, 2)
p.x = 10;         // hashCode đổi, nhưng p vẫn nằm ở bucket cũ
set.contains(p);  // false: HashSet tính hash mới, đi tìm ở bucket mới
set.remove(p);    // false: không xóa được, object "kẹt" trong set mãi mãi (rò bộ nhớ tiềm ẩn)
```

Quy tắc: object làm key của HashMap hoặc phần tử của HashSet thì các field tham gia `hashCode` không được thay đổi khi nó đang nằm trong đó. Tốt nhất là dùng immutable object.

**Lỗi 4: overload thay vì override.**

```java
public boolean equals(Point p) { ... }  // SAI: đây là overload, tham số là Point chứ không phải Object
```

`HashSet` gọi `equals(Object)`, nên method này không bao giờ được dùng. Luôn viết `@Override`: compiler sẽ báo lỗi ngay vì method không override gì cả.

### 3.7 equals/hashCode với JPA entity (hay hỏi ở vòng Spring)

Entity JPA có ba đặc điểm khiến equals/hashCode khó viết:
- **Id thường do DB sinh ra**, nên trước khi `persist` thì id là `null`, sau đó mới có giá trị. Nếu hashCode tính từ id thì hash **đổi** giữa chừng, và entity bị "lạc" trong HashSet (đúng Lỗi 3 ở trên).
- **Hibernate có thể trả về proxy** (class con được sinh ra để lazy loading), nên so sánh bằng `getClass()` sẽ sai.
- **Quan hệ lazy**: nếu equals/hashCode chạm vào collection lazy, nó sẽ kích hoạt query hoặc ném `LazyInitializationException`; với quan hệ hai chiều còn có thể gây đệ quy vô hạn.

Vì vậy:
- **Không dùng `@Data` của Lombok trên entity.** `@Data` sinh equals/hashCode trên mọi field, kể cả các association lazy.
- Nếu entity có **business key** (khóa nghiệp vụ tự nhiên, bất biến, như mã đơn hàng, email, ISBN) thì so sánh theo key đó.
- Nếu không có, so sánh theo id (`id != null && id.equals(other.id)`), còn `hashCode()` trả về một **hằng số** cho cả class (ví dụ `getClass().hashCode()`) để hash không đổi trước và sau khi persist. Đánh đổi là HashSet chứa nhiều entity cùng class sẽ dồn vào một bucket, nhưng thường số lượng nhỏ nên chấp nhận được.

Chi tiết hơn xem câu Q21.

**Khi phỏng vấn, trả lời gọn như sau:** *"HashMap tìm phần tử theo hai bước: dùng hashCode để chọn bucket, rồi dùng equals để so trong bucket. Vì vậy contract bắt buộc: hai object equals thì hashCode phải bằng nhau. Quên override hashCode thì hai object bằng nhau rơi vào hai bucket khác nhau, `contains` trả false và Set có thể chứa phần tử trùng. Ngoài ra không nên dùng field mutable trong hashCode, và với JPA entity thì không dùng Lombok `@Data`, nên so sánh theo business key hoặc id kèm hashCode hằng số."*

---

## Phần 4: String, String pool, immutability, StringBuilder

> 💡 **Liên hệ .NET**: đây là phần mà dev C# hay "dính" nhất. Trong C#, `==` trên `string` so sánh **nội dung** (vì C# overload toán tử `==` cho string). Trong Java, `==` trên `String` so sánh **reference**. Thói quen viết `if (status == "DONE")` mang từ C# sang sẽ cho kết quả lúc đúng lúc sai, rất khó debug.

### 4.1 String là immutable

**Immutable** (bất biến) nghĩa là *một khi object đã được tạo thì nội dung của nó không bao giờ thay đổi*. `String` trong Java là immutable: class `String` được khai báo `final` (không ai kế thừa để thêm hành vi thay đổi được), và mọi method trông như "sửa" (`toUpperCase`, `replace`, `substring`, `concat`) thực chất đều **trả về một String mới**, String cũ giữ nguyên.

```java
String s = "order";
s.toUpperCase();          // tạo ra "ORDER" nhưng không gán vào đâu, s vẫn là "order"
s = s.toUpperCase();      // giờ biến s trỏ sang object mới "ORDER"; object "order" cũ không đổi
```

Về cách lưu trữ: từ **Java 9 (JEP 254 – Compact Strings)**, nội dung String được lưu trong một mảng `byte[] value` kèm một cờ `coder` cho biết mã hóa là `LATIN1` (1 byte mỗi ký tự) hay `UTF16` (2 byte mỗi ký tự). Trước đó (Java 8) String lưu trong `char[]`, luôn tốn 2 byte mỗi ký tự. Với chuỗi chỉ gồm ký tự Latin-1 (phần lớn chuỗi trong hệ thống: mã đơn, email, JSON key), Compact Strings tiết kiệm khoảng 50% bộ nhớ.

#### Vì sao String được thiết kế immutable?

1. **Để String pool khả thi.** Nhiều biến có thể dùng chung một object `"ACTIVE"` một cách an toàn, vì không ai sửa được nó. Nếu String sửa được, một chỗ đổi `"ACTIVE"` thành `"INACTIVE"` sẽ làm mọi chỗ khác đổi theo.
2. **Bảo mật.** Tên class, URL, đường dẫn file, username thường được truyền vào API dưới dạng String. Code hệ thống kiểm tra quyền trên String đó rồi mới dùng. Nếu String sửa được, kẻ tấn công có thể đổi nội dung **sau khi** đã qua kiểm tra.
3. **Thread-safe tự nhiên.** Nhiều thread đọc cùng một String không cần đồng bộ, vì không ai ghi.
4. **Cache được hashCode.** String có field `hash` được tính lười ở lần gọi `hashCode()` đầu tiên rồi giữ lại. Vì nội dung không đổi nên hash không bao giờ phải tính lại. Đây là lý do String là kiểu key cực kỳ hiệu quả cho HashMap.
5. **Class loading** dùng String làm tên class; tên này không được phép bị đổi giữa chừng.

### 4.2 String pool

#### Ý tưởng

Một ứng dụng có thể có hàng triệu chỗ dùng cùng chuỗi `"VND"` hay `"PENDING"`. Thay vì tạo hàng triệu object giống hệt nhau, JVM giữ một vùng nhớ đặc biệt gọi là **String pool** (bể chuỗi): *mỗi nội dung chuỗi chỉ có một object duy nhất trong pool, ai cần thì dùng chung*. Việc đưa một chuỗi vào pool (hoặc lấy ra bản đã có) gọi là **intern**.

Các quy tắc:
1. Mọi **literal** (chuỗi viết trực tiếp trong code như `"abc"`) và mọi **compile-time constant** (biểu thức mà compiler tính được giá trị ngay lúc biên dịch, như `"ab" + "c"`) đều được intern vào pool.
2. Từ **Java 7**, pool nằm trong **heap** (nên được GC dọn như object bình thường). Trước đó pool nằm trong PermGen, có kích thước cố định, dễ gây `OutOfMemoryError: PermGen space`.
3. `new String("abc")` **luôn** tạo một object mới trên heap, nằm ngoài pool (literal `"abc"` dùng làm tham số thì vẫn ở pool).
4. Method `intern()` trả về object "chuẩn" trong pool có cùng nội dung (thêm vào pool nếu chưa có).

#### Ví dụ: đoán kết quả từng dòng

```java
String a = "hello";
String b = "hello";
String c = new String("hello");
String d = "hel" + "lo";          // compile-time constant: compiler gộp luôn thành "hello"
String part = "hel";
String e = part + "lo";           // part là biến thường → nối lúc runtime → object mới

System.out.println(a == b);          // true:  cùng literal, cùng object trong pool
System.out.println(a == c);          // false: c là object mới trên heap
System.out.println(a == d);          // true:  d được compiler biến thành literal "hello"
System.out.println(a == e);          // false: e tạo lúc runtime, không tự vào pool
System.out.println(a == e.intern()); // true:  intern() trả object trong pool, chính là a
System.out.println(a.equals(c));     // true:  LUÔN dùng equals để so sánh nội dung
```

Giải thích dòng gây bất ngờ nhất: `d` và `e` cùng là "hel" + "lo", nhưng kết quả khác nhau. Lý do là compiler chỉ gộp được khi **mọi thành phần đều là hằng số lúc compile**. Với `d`, cả hai là literal nên compiler ghi thẳng `"hello"` vào bytecode. Với `e`, `part` là biến thường (compiler không đảm bảo nó không bị gán lại), nên phép nối phải chạy lúc runtime và tạo object mới.

**Câu bẫy hay gặp:** nếu khai báo `final String part = "hel";` thì `part` trở thành compile-time constant, `part + "lo"` được compiler gộp, và `a == e` sẽ là `true`.

**Câu hỏi kinh điển: `new String("abc")` tạo bao nhiêu object?** Trả lời: **tối đa 2**. Một object là literal `"abc"` trong pool (chỉ tạo nếu pool chưa có, việc này xảy ra khi class được load/resolve), và một object mới trên heap do `new` tạo ra. Nếu literal đã có trong pool thì chỉ có 1 object mới.

> ⚠️ Kết luận thực tế: **luôn so sánh String bằng `equals`** (hoặc `Objects.equals(a, b)` nếu có thể null). Việc `==` đôi khi trả `true` chỉ là tác dụng phụ của pool, không phải hành vi bạn được dựa vào.

### 4.3 String, StringBuilder, StringBuffer

#### Bài toán: nối chuỗi trong vòng lặp rất chậm

```java
// Tệ: mỗi vòng lặp tạo một String mới
String s = "";
for (int i = 0; i < 10_000; i++) s += i;
```

Vì String immutable, `s += i` không thể "gắn thêm" vào `s`. Nó phải tạo một String mới, **copy toàn bộ** nội dung cũ sang rồi thêm `i`. Vòng thứ 1 copy 1 ký tự, vòng thứ 2 copy 2 ký tự, ..., vòng thứ n copy n ký tự. Tổng số ký tự bị copy là 1 + 2 + ... + n, tức **O(n²)**. Với 10.000 vòng, đó là khoảng 50 triệu lần copy ký tự, chưa kể rác cho GC.

#### Giải pháp: StringBuilder

`StringBuilder` là một chuỗi **mutable** (sửa được): bên trong nó có một mảng đệm lớn hơn nhu cầu, `append` chỉ ghi thêm vào cuối mảng, khi đầy thì mới cấp mảng lớn hơn (gấp khoảng đôi). Tổng chi phí là **O(n)**.

```java
var sb = new StringBuilder();
for (int i = 0; i < 10_000; i++) sb.append(i);
String result = sb.toString(); // chỉ tạo String một lần ở cuối
```

`StringBuffer` giống hệt `StringBuilder` nhưng **mọi method đều `synchronized`** (có khóa để nhiều thread dùng chung an toàn). Nó ra đời từ Java 1.0; `StringBuilder` được thêm ở Java 5 vì người ta nhận ra hầu như không ai build một chuỗi từ nhiều thread cùng lúc, và khóa chỉ làm chậm.

| | String | StringBuilder | StringBuffer |
|---|---|---|---|
| Sửa được nội dung? | Không, mọi thao tác trả object mới | Có | Có |
| Thread-safe? | Có, vì bất biến | Không | Có, mọi method `synchronized` |
| Hiệu năng | Nối trong vòng lặp là O(n²) | Nhanh nhất | Chậm hơn StringBuilder do khóa |
| Khi nào dùng | Mặc định cho mọi giá trị chuỗi | Build chuỗi trong một thread | Hầu như không dùng (legacy) |

#### Compiler làm gì với toán tử `+`?

- **Java 8**: `a + b + c` được biên dịch thành `new StringBuilder().append(a).append(b).append(c).toString()`.
- **Java 9+ (JEP 280)**: compiler sinh lệnh `invokedynamic` gọi tới `StringConcatFactory`. Lúc chạy lần đầu, JVM chọn chiến lược nối tối ưu nhất (ví dụ tính trước tổng độ dài rồi cấp mảng đúng một lần). Lợi ích là cải thiện hiệu năng mà không cần biên dịch lại code khi nâng JDK.

> ⚠️ Dù Java 9+ tối ưu `+`, **trong vòng lặp vẫn tạo chuỗi mới mỗi vòng**, vì tối ưu chỉ áp dụng cho từng biểu thức riêng lẻ. Vẫn phải dùng `StringBuilder` khi nối trong vòng lặp. Còn nối một dòng kiểu `"Order " + id + " status " + status` thì cứ dùng `+`, compiler lo.

### 4.4 Các API String hiện đại hay dùng

```java
"  hi  ".strip();              // Java 11: cắt khoảng trắng theo chuẩn Unicode
                               // (khác trim() chỉ cắt các ký tự có mã <= U+0020)
"".isBlank();                  // Java 11: true nếu rỗng hoặc chỉ toàn khoảng trắng
"a\nb\nc".lines();             // Java 11: trả về Stream<String> theo từng dòng
"ab".repeat(3);                // Java 11: "ababab"
"Hello %s".formatted("Duc");   // Java 15: tương đương String.format("Hello %s", "Duc")
String.join(",", List.of("a", "b")); // "a,b"
```

### 4.5 Bẫy bảo mật: password trong String

Vì String immutable, sau khi dùng xong bạn **không có cách nào xóa** nội dung password khỏi bộ nhớ. Nó nằm trong heap cho tới khi GC thu hồi (có thể rất lâu), và có thể bị lộ nếu ai đó lấy được **heap dump** (bản chụp toàn bộ bộ nhớ heap, thường được tạo khi debug lỗi OOM). Vì vậy các API nhạy cảm (như `JPasswordField.getPassword()`, `KeyStore`) dùng `char[]`: dùng xong bạn ghi đè bằng `Arrays.fill(pwd, '\0')`.

**Khi phỏng vấn, trả lời gọn như sau:** *"String immutable để String pool chia sẻ được, để an toàn bảo mật, thread-safe và cache được hashCode. Literal và compile-time constant được intern vào pool, còn `new String` hay nối chuỗi lúc runtime tạo object mới, nên phải so sánh bằng `equals` chứ không phải `==`. Nối chuỗi trong vòng lặp phải dùng `StringBuilder` vì `+` tạo chuỗi mới mỗi lần, O(n²). `StringBuffer` có synchronized nhưng gần như không còn lý do để dùng."*

---

## Phần 5: static và final

### 5.1 `static`: thuộc về class, không thuộc về object

Từ khóa **`static`** nghĩa là *thành viên đó thuộc về **class**, không thuộc về từng object*. Dùng cho năm thứ:

1. **Static field**: chỉ có **một bản duy nhất** dùng chung cho mọi object của class. Chính xác hơn: một bản cho mỗi class được load bởi một classloader (trong app server có nhiều classloader, cùng một class có thể có nhiều bản static field).
2. **Static method**: gọi qua tên class, không cần object. Vì không gắn với object nào nên **không có `this`**, không truy cập trực tiếp được field/method instance, và **không override được** (chỉ bị che, xem 1.3).
3. **Static block** (`static { ... }`): chạy **đúng một lần** khi class được **initialize**. Class được initialize ở lần **sử dụng chủ động** đầu tiên: tạo instance, gọi static method, đọc/ghi static field (trừ trường hợp field là compile-time constant, xem Q24).
4. **Static nested class**: class lồng không giữ tham chiếu tới object bên ngoài, xem Phần 8.
5. **Static import**: `import static java.lang.Math.max;` để gọi `max(a, b)` thay vì `Math.max(a, b)`.

#### Thứ tự khởi tạo khi gọi `new Child()` lần đầu

Đây là câu hay bị hỏi dưới dạng "đoán output". Quy tắc:

```
1. Static field/static block của Parent (theo thứ tự xuất hiện trong code)
2. Static field/static block của Child
   (bước 1 và 2 chỉ chạy MỘT lần, khi class được initialize lần đầu)
3. Instance field/instance block của Parent, rồi constructor của Parent
4. Instance field/instance block của Child, rồi constructor của Child
```

```java
class Parent {
    static { System.out.println("1. Parent static"); }
    { System.out.println("3. Parent instance block"); }
    Parent() { System.out.println("4. Parent constructor"); }
}
class Child extends Parent {
    static { System.out.println("2. Child static"); }
    { System.out.println("5. Child instance block"); }
    Child() { System.out.println("6. Child constructor"); }
}

new Child(); // in 1, 2, 3, 4, 5, 6
new Child(); // lần hai chỉ in 3, 4, 5, 6 (static đã chạy rồi)
```

Lý do của thứ tự: class cha phải sẵn sàng trước class con (vì class con có thể dùng static của cha), và phần cha của object phải được dựng xong trước phần con (vì constructor con có thể dùng field của cha). Về mặt kỹ thuật, constructor `Child()` ngầm gọi `super()` ở dòng đầu, rồi mới chạy các instance initializer của `Child`, rồi mới chạy thân constructor.

#### Bẫy: gọi method có thể override trong constructor của class cha

```java
class Base {
    Base() { init(); }   // NGUY HIỂM: gọi method có thể bị override
    void init() {}
}

class Derived extends Base {
    private java.util.List<String> list = new java.util.ArrayList<>();
    @Override void init() { list.add("x"); } // NPE!
}

new Derived();
```

Đi theo thứ tự khởi tạo ở trên:
1. `new Derived()` gọi constructor `Derived`, dòng đầu ngầm là `super()`, nên `Base()` chạy trước.
2. `Base()` gọi `init()`. Vì dynamic dispatch, phiên bản được chạy là `Derived.init()`.
3. Nhưng lúc này instance initializer của `Derived` (dòng `list = new ArrayList<>()`) **chưa chạy** (bước 4 trong thứ tự), nên `list` vẫn là `null`.
4. `list.add("x")` ném `NullPointerException`.

Đây là lý do Effective Java Item 19 nói: *"Constructor không được gọi method có thể override."* Bẫy này cũng liên quan tới framework như Hibernate hay Spring, vốn tạo class con (proxy) của class bạn.

### 5.2 `final`: không được thay đổi nữa

Từ khóa **`final`** mang nghĩa "chốt", nhưng chốt cái gì thì tùy nơi dùng:

- **Biến local hoặc tham số `final`**: không được gán lại sau lần gán đầu tiên.
- **Field `final`**: phải được gán **đúng một lần**, ở chỗ khai báo, trong instance initializer, hoặc trong **mọi** constructor. Ngoài ra, theo **Java Memory Model**, field `final` có một đảm bảo đặc biệt về **visibility** (khả năng nhìn thấy giữa các thread): sau khi constructor chạy xong, mọi thread khác nhìn thấy object đều thấy đúng giá trị của field final, không cần đồng bộ thêm, với điều kiện `this` không bị lộ ra ngoài (escape) trong lúc constructor đang chạy. Đây là nền tảng giúp immutable object thread-safe.
- **Method `final`**: class con không override được.
- **Class `final`**: không ai kế thừa được. Ví dụ `String`, `Integer`, mọi record.

| Áp dụng cho | Ý nghĩa |
|---|---|
| Biến local / tham số | Không gán lại được sau lần gán đầu tiên |
| Field | Phải gán đúng một lần (khi khai báo, trong initializer block hoặc mọi constructor); được Java Memory Model đảm bảo visibility sau khi constructor kết thúc nếu `this` không escape |
| Method | Class con không override được |
| Class | Không kế thừa được (`String`, `Integer`...) |

> ⚠️ `final` reference **không** làm object bất biến. `final List<String> l = new ArrayList<>(); l.add("x");` hoàn toàn hợp lệ. `final` chỉ chốt **biến** `l` không được trỏ sang list khác, còn nội dung list vẫn sửa thoải mái.

#### Effectively final và vì sao lambda cần nó

Từ Java 8 có khái niệm **effectively final**: *một biến không khai báo `final` nhưng trên thực tế không bao giờ bị gán lại*. Lambda và anonymous class chỉ được dùng (capture) biến local thuộc loại này.

```java
int count = 0;
Runnable r = () -> System.out.println(count); // OK: count effectively final
// count++;  // Nếu thêm dòng này ở bất kỳ đâu, dòng lambda ở trên sẽ lỗi compile
```

Vì sao có giới hạn này? Lambda capture **giá trị** của biến local (copy giá trị vào object lambda), không capture chính biến. Biến local nằm trên stack của thread đang chạy method, và có thể biến mất khi method kết thúc, trong khi lambda có thể được chạy sau đó, ở một thread khác. Nếu cho phép sửa biến sau khi capture, bản copy trong lambda và biến gốc sẽ lệch nhau, gây nhầm lẫn và race condition. Java chọn cách cấm luôn cho rõ ràng.

> 💡 **Liên hệ .NET**: C# capture **chính biến** (closure thật): compiler "nâng" biến local thành field của một class ẩn, nên lambda và method dùng chung một biến, sửa bên này bên kia thấy. Đây là khác biệt lớn: đoạn `count++` ở trên chạy được trong C# nhưng lỗi compile trong Java. Muốn có biến đếm sửa được trong lambda Java, dùng `AtomicInteger` hoặc thiết kế lại bằng stream.

**Khi phỏng vấn, trả lời gọn như sau:** *"`static` nghĩa là thuộc về class, không có `this`, static method không override được mà chỉ bị che. Static block chạy một lần khi class được initialize; thứ tự khởi tạo là static cha, static con, rồi instance cha và constructor cha, rồi instance con và constructor con. Vì vậy không được gọi method overridable trong constructor. `final` trên biến là không gán lại, trên method là không override, trên class là không kế thừa; field final còn có đảm bảo visibility theo Java Memory Model. Lambda chỉ capture biến effectively final vì nó copy giá trị, khác với C# capture chính biến."*

---

## Phần 6: Access modifiers

### 6.1 Bốn mức truy cập

**Access modifier** (phạm vi truy cập) quyết định *code ở đâu được phép dùng một class, field hay method*. Java có 4 mức, từ hẹp đến rộng:

1. **`private`**: chỉ code bên trong chính class đó.
2. **Package-private** (không viết từ khóa gì, còn gọi là "default"): code trong cùng **package**. Đây là mức **mặc định** khi bạn không ghi gì.
3. **`protected`**: code trong cùng package, **cộng thêm** class con ở package khác (truy cập thông qua kế thừa).
4. **`public`**: mọi nơi.

| Modifier | Cùng class | Cùng package | Subclass (khác package) | Mọi nơi |
|---|---|---|---|---|
| `private` | ✔ | ✘ | ✘ | ✘ |
| (default / package-private) | ✔ | ✔ | ✘ | ✘ |
| `protected` | ✔ | ✔ | ✔ (qua kế thừa) | ✘ |
| `public` | ✔ | ✔ | ✔ | ✔ |

"Qua kế thừa" nghĩa là: class con ở package khác dùng được member `protected` thông qua `this` hoặc qua tham chiếu có kiểu là chính class con đó, nhưng **không** dùng được qua một tham chiếu kiểu class cha trỏ tới object khác.

### 6.2 Những điểm dễ nhầm, nhất là với dev .NET

- **`protected` của Java rộng hơn C#.** Trong C#, `protected` chỉ cho class con. Trong Java, `protected` cho cả class con **và mọi class cùng package**. Gần nhất với C# là `protected internal`.
- **Java không có `internal` chính xác.** Gần nhất là package-private, nhưng package trong Java **không phân cấp**: `com.shop.order` và `com.shop.order.internal` là **hai package độc lập**, class package-private ở package này không nhìn thấy được từ package kia, dù tên trông như cha con. Đây là điểm dev .NET hay nhầm khi nghĩ package giống namespace lồng nhau.
- **Mặc định khác nhau.** Member C# không ghi gì là `private`; member Java không ghi gì là package-private. Member của interface Java mặc định là `public`.
- **Module system (JPMS) từ Java 9.** Trong file `module-info.java`, bạn khai báo package nào được `exports`. Class `public` nằm trong package **không** được export thì module khác không truy cập được. Đây là thứ gần với `internal` của C# ở mức assembly nhất.
- **Top-level class** (class không lồng trong class khác) chỉ được là `public` hoặc package-private.
- **Nested class và outer class truy cập được private của nhau.** Từ **Java 11 (JEP 181 – nest-based access control)**, JVM hiểu trực tiếp quan hệ "cùng tổ" này, compiler không còn phải sinh các method trung gian (synthetic accessor) như trước.

**Khi phỏng vấn, trả lời gọn như sau:** *"Java có 4 mức: private, package-private là mặc định khi không ghi gì, protected và public. Protected của Java rộng hơn C# vì cho cả class cùng package. Package không phân cấp nên package con không thấy package-private của package cha. Muốn giới hạn ở mức module giống `internal` thì dùng JPMS với `exports` từ Java 9."*

---

## Phần 7: Interface vs abstract class

### 7.1 Bài toán: thêm method vào interface mà không làm vỡ code người khác

Trước Java 8, interface chỉ được chứa method trừu tượng. Khi đội JDK muốn thêm `stream()` vào `Collection` và `forEach()` vào `Iterable`, họ gặp vấn đề: hàng triệu class trên thế giới đang implement các interface này (cả trong thư viện bên thứ ba). Thêm một method trừu tượng nghĩa là **mọi class đó lỗi compile** cho tới khi tự cài method mới.

Giải pháp ở Java 8 là **default method**: *method trong interface có sẵn phần thân, class implement không cần viết lại nhưng có thể override nếu muốn*. Nhờ vậy interface có thể tiến hóa mà không phá vỡ code cũ.

### 7.2 Tiến hóa của interface qua các phiên bản

| Phiên bản | Thành phần được phép trong interface |
|---|---|
| Java 7 | Method `public abstract` và hằng số `public static final` |
| Java 8 | Thêm `default` method (có thân) và `static` method |
| Java 9 | Thêm `private` method và `private static` method, để các default method dùng chung code |

Ví dụ tổng hợp:

```java
public interface PaymentGateway {
    int MAX_RETRY = 3; // ngầm định public static final

    Receipt charge(Money amount); // ngầm định public abstract

    default Receipt chargeWithRetry(Money amount) { // Java 8: có thân, class implement được dùng sẵn
        for (int i = 1; ; i++) {
            try {
                return charge(amount);   // gọi method abstract, mỗi cài đặt tự lo
            } catch (RuntimeException e) {
                if (i >= MAX_RETRY) throw e;
                log("retry " + i);
            }
        }
    }

    static PaymentGateway noop() { return amount -> new Receipt("NOOP"); } // Java 8: static factory

    private void log(String msg) { System.out.println(msg); } // Java 9: chỉ dùng nội bộ interface
}

record Money(long cents) {}
record Receipt(String id) {}
```

Chú ý dòng `chargeWithRetry`: default method không có state riêng, nên nó chỉ làm việc được thông qua các method abstract khác (ở đây là `charge`). Đây cũng là câu trả lời cho follow-up "default method dùng state ở đâu?".

> ⚠️ Static method của interface **không được kế thừa** bởi class implement. Phải gọi `PaymentGateway.noop()`, không gọi được `VnPayGateway.noop()` hay qua instance. Điều này khác với static method của class (gọi qua class con vẫn được).

### 7.3 So sánh interface và abstract class

Dù interface đã có default method, khác biệt cốt lõi vẫn còn: **interface không có instance state (field thường) và không có constructor; một class chỉ kế thừa được một abstract class nhưng implement được nhiều interface**.

Về mặt thiết kế, hai thứ mang ý nghĩa khác nhau:
- Interface thể hiện **"có khả năng làm gì"** (can-do), một hợp đồng: `Comparable` (so sánh được), `Runnable` (chạy được), `PaymentGateway` (thanh toán được). Một class có thể có nhiều khả năng.
- Abstract class thể hiện **"là một loại gì"** (is-a) và **chia sẻ state cùng code chung**. Ví dụ điển hình là **Template Method pattern**: abstract class định nghĩa khung thuật toán (`process()` gọi `validate()`, `doProcess()`, `audit()`), class con chỉ điền vào các bước cụ thể.

| Tiêu chí | Interface | Abstract class |
|---|---|---|
| Đa kế thừa | Một class implement được nhiều interface | Một class chỉ extends được một class |
| State | Không có instance field, chỉ có hằng số | Có instance field |
| Constructor | Không có | Có |
| Access của method | `public` (hoặc `private` từ Java 9) | Mọi mức |
| Ý nghĩa thiết kế | "Can do": khả năng, hợp đồng (`Comparable`, `Runnable`) | "Is a": base chia sẻ state và code (Template Method) |
| Tiến hóa API | Thêm default method không phá class implement | Thêm method cụ thể dễ dàng |

**Khi nào dùng cái nào?**
- **Mặc định ưu tiên interface** để định nghĩa kiểu (Effective Java Item 20). Có thể kết hợp cả hai bằng **skeletal implementation**: một interface định nghĩa kiểu, kèm một abstract class cài sẵn phần lớn method để người dùng kế thừa cho nhanh. JDK làm đúng như vậy: `List` + `AbstractList`, `Map` + `AbstractMap`.
- Dùng abstract class khi cần chia sẻ **state**, **constructor**, method không public, hoặc khi cài Template Method.

### 7.4 Diamond problem với default method

**Diamond problem** là *tình huống một class nhận cùng một method từ hai nguồn khác nhau, không biết chọn bản nào*. Vì Java không cho đa kế thừa class, không có diamond problem với state. Nhưng từ khi có default method, hai interface có thể cùng cung cấp phần thân cho một method:

```java
interface A { default String hello() { return "A"; } }
interface B { default String hello() { return "B"; } }

class C implements A, B {
    // BẮT BUỘC override, nếu không sẽ lỗi compile vì mơ hồ
    @Override public String hello() {
        return A.super.hello() + B.super.hello(); // cú pháp X.super.method() để chọn bản của interface nào
    }
}
```

Java phân giải theo ba quy tắc, xét theo thứ tự:
1. **Class thắng**: method trong class hoặc superclass luôn ưu tiên hơn default method của interface.
2. **Interface cụ thể hơn thắng**: nếu `B extends A` và cả hai có default `hello()`, class implement cả hai sẽ lấy bản của `B`.
3. Nếu vẫn mơ hồ (như ví dụ trên), class **bắt buộc** phải tự override.

**Khi phỏng vấn, trả lời gọn như sau:** *"Interface định nghĩa hợp đồng, một class implement được nhiều interface; abstract class chia sẻ state và constructor nhưng chỉ kế thừa được một. Từ Java 8 interface có default và static method, Java 9 có private method, chủ yếu để tiến hóa API như thêm `stream()` vào `Collection` mà không phá code cũ, nhưng interface vẫn không có instance state. Tôi mặc định dùng interface, dùng abstract class khi cần state chung hoặc Template Method. Xung đột default method thì class thắng, interface cụ thể hơn thắng, còn lại phải override và gọi `X.super.method()`."*

---

## Phần 8: Nested, inner, local, anonymous class

### 8.1 Bốn loại class lồng

Java cho phép khai báo class bên trong class khác. Có bốn loại, và điểm phân biệt quan trọng nhất là: **object của class lồng có giữ ngầm một tham chiếu tới object bên ngoài (outer) hay không**.

1. **Static nested class** (`static class X` khai báo trong class): **không** giữ tham chiếu tới outer. Nó giống hệt một class bình thường, chỉ là được đặt "trong namespace" của outer cho gọn. Ví dụ: `Map.Entry`, class `Builder` trong Builder pattern.
2. **Inner class** (`class X` không có `static`, khai báo trong class): **có** giữ một tham chiếu ngầm tới object outer đã tạo ra nó (truy cập bằng `Outer.this`). Vì thế muốn tạo inner object phải có outer object trước: `outer.new Inner()`.
3. **Local class**: khai báo bên trong một method. Có giữ tham chiếu outer nếu method là instance method. Capture được biến local effectively final.
4. **Anonymous class**: class không tên, khai báo và tạo instance cùng lúc, kiểu `new Runnable() { ... }`. Có giữ tham chiếu outer nếu được tạo trong instance context. Trước Java 8 dùng rất nhiều cho callback.

```java
public class Outer {
    private int value = 42;

    static class StaticNested {
        // Không có Outer.this: muốn đọc value phải được truyền một object Outer vào
        int read(Outer o) { return o.value; }
    }

    class Inner {
        // Đọc value trực tiếp được vì ngầm giữ Outer.this
        int read() { return value; }   // thực chất là Outer.this.value
    }

    void demo() {
        Outer.Inner inner = this.new Inner();    // cần có object Outer (this)
        StaticNested nested = new StaticNested(); // không cần
        Runnable anon = new Runnable() {          // anonymous class, giữ Outer.this
            @Override public void run() { System.out.println(value); }
        };
    }
}
```

| Loại | Khai báo | Giữ tham chiếu outer? | Ghi chú |
|---|---|---|---|
| Static nested class | `static class X` trong class | Không | Như class thường đặt trong namespace của outer; ví dụ `Map.Entry`, Builder |
| Inner class | `class X` trong class | Có (`Outer.this`) | Tạo bằng `outer.new Inner()` |
| Local class | Trong method | Có, nếu trong instance method | Capture biến effectively final |
| Anonymous class | `new Interface() { ... }` | Có, nếu trong instance context | Trước Java 8 dùng nhiều cho callback |

### 8.2 Bẫy: memory leak do inner class

Vì inner class và anonymous class giữ ngầm tham chiếu tới outer, chừng nào object inner còn sống thì object outer **không thể bị GC thu hồi**. Nếu object inner sống lâu hơn dự kiến, ví dụ:
- được đưa vào một cache tĩnh,
- được đăng ký làm listener vào một đối tượng sống suốt đời ứng dụng,
- được submit vào thread pool và chạy rất lâu,

thì cả object outer (cùng mọi thứ nó tham chiếu, có thể là cả một màn hình hoặc một request context lớn) bị giữ lại theo. Đây là nguồn memory leak kinh điển, đặc biệt nổi tiếng ở Android (Activity bị giữ bởi anonymous `Handler`).

Quy tắc của **Effective Java Item 24**: *nếu class lồng không cần truy cập object outer, hãy khai báo nó là `static`*.

> 💡 **Liên hệ .NET**: nested class trong C# **không** giữ tham chiếu tới object outer (giống static nested class của Java). Khái niệm inner class giữ `Outer.this` không có trong C#, nên dev .NET hay quên mất cái tham chiếu ngầm này.

### 8.3 Lambda khác anonymous class thế nào?

Lambda (Java 8) thường thay thế anonymous class cho các interface có một method trừu tượng (**functional interface**), nhưng chúng không hoàn toàn giống nhau:

1. **Ý nghĩa của `this`**: trong lambda, `this` là object bao bên ngoài (giống như code xung quanh lambda). Trong anonymous class, `this` là chính object anonymous.
2. **Cách cài đặt**: anonymous class được compile thành một file `.class` riêng (ví dụ `Outer$1.class`). Lambda không sinh file `.class` lúc compile; compiler sinh lệnh `invokedynamic`, và lần đầu chạy, `LambdaMetafactory` tạo class cho lambda lúc runtime.
3. **Tham chiếu outer**: lambda **chỉ** capture `this` của outer nếu thân lambda thật sự dùng tới member instance. Anonymous class trong instance context thì (trước JDK 18) luôn giữ field ẩn `this$0` trỏ tới outer, dù không dùng. Từ JDK 18, javac bỏ tham chiếu outer không dùng tới cho inner class trong một số trường hợp, nhưng không nên dựa vào chi tiết này.
4. **Phạm vi áp dụng**: lambda chỉ dùng được cho functional interface (đúng một method trừu tượng). Anonymous class có thể implement interface nhiều method, kế thừa abstract class, và có field riêng.

Chi tiết hơn xem câu Q23.

**Khi phỏng vấn, trả lời gọn như sau:** *"Static nested class không giữ tham chiếu tới object outer, còn inner class và anonymous class trong instance context thì giữ ngầm `Outer.this`. Nếu object inner sống lâu, ví dụ làm listener hay task trong thread pool, outer không được GC và gây memory leak. Vì vậy theo Effective Java, class lồng nào không cần outer thì khai báo static, Builder luôn là static nested. Lambda chỉ capture `this` khi thật sự dùng tới nên ít rủi ro hơn."*

---

## Phần 9: Record

### 9.1 Bài toán: một class chở dữ liệu tốn 40 dòng code

Muốn có một DTO đơn giản chứa tọa độ, trước Java 16 bạn phải viết: hai field `private final`, constructor, hai getter, `equals`, `hashCode`, `toString`. Khoảng 40 dòng cho một ý tưởng gói gọn trong một câu "điểm gồm x và y". Tệ hơn, khi thêm field mới, rất dễ quên cập nhật `equals`/`hashCode`, và ta quay lại lỗi ở Phần 3.

### 9.2 Ý tưởng

**Record** (preview ở Java 14, chính thức ở **Java 16, JEP 395**) là *một loại class đặc biệt dùng để chở dữ liệu bất biến* (JEP gọi là "transparent data carrier": class mà toàn bộ ý nghĩa của nó chính là dữ liệu nó chứa). Bạn chỉ khai báo các thành phần, compiler sinh phần còn lại:

```java
public record Point(int x, int y) {}
```

Một dòng này tương đương với class đầy đủ. Compiler tự sinh ra:
1. Field `private final int x` và `private final int y`. Các thành phần khai báo trong ngoặc được gọi là **component**.
2. **Canonical constructor** `Point(int x, int y)`: constructor "chuẩn" nhận đúng toàn bộ component theo thứ tự.
3. Accessor `x()` và `y()`. Chú ý: **không có tiền tố `get`**, gọi là `p.x()` chứ không phải `p.getX()`.
4. `equals()` và `hashCode()` dựa trên **tất cả** component, và `toString()` dạng `Point[x=1, y=2]`.

```java
var p1 = new Point(1, 2);
var p2 = new Point(1, 2);
System.out.println(p1.equals(p2)); // true: so sánh theo giá trị các component
System.out.println(p1);            // Point[x=1, y=2]
```

### 9.3 Những gì record được và không được làm

- Record ngầm là `final` và ngầm `extends java.lang.Record`, nên **không kế thừa được class khác** và không ai kế thừa được nó. Nhưng record **implement interface** thoải mái.
- **Không khai báo thêm instance field** được (chỉ được thêm static field). Mọi state phải nằm trong component, để `equals`/`hashCode` luôn phản ánh đủ dữ liệu.
- Được thêm method thường, static factory, nested type, và tự viết lại accessor/constructor nếu cần.

#### Compact constructor: validate và chuẩn hóa dữ liệu

Thường bạn muốn kiểm tra dữ liệu đầu vào. Record có cú pháp **compact canonical constructor**: *constructor không có danh sách tham số*, chỉ chứa logic kiểm tra/chuẩn hóa. Việc gán vào field được compiler tự làm **sau khi** thân constructor chạy xong.

```java
public record Range(int start, int end) {
    // Compact constructor: không có (int start, int end), không có this.start = start
    public Range {
        if (start > end) throw new IllegalArgumentException("start > end");
        // Sau dòng cuối cùng, compiler tự chèn: this.start = start; this.end = end;
    }

    public static Range of(int start, int end) { return new Range(start, end); }

    public int length() { return end - start; }
}
```

#### Record chỉ bất biến "nông"

Record **shallow immutable** (bất biến nông): field là `final` nên không trỏ sang object khác được, nhưng nếu component là object mutable (như `ArrayList`) thì **nội dung** của nó vẫn sửa được từ bên ngoài:

```java
var items = new ArrayList<>(List.of("A"));
var order = new Order("O1", items);
items.add("B");                 // sửa list gốc
System.out.println(order.items()); // [A, B] nếu không defensive copy: order bị đổi từ bên ngoài!
```

Cách sửa là **defensive copy** (sao chép phòng thủ, xem Phần 13) ngay trong compact constructor. Trong compact constructor, bạn được phép **gán lại tham số**, và giá trị mới đó sẽ được gán vào field:

```java
public record Order(String id, java.util.List<String> items) {
    public Order {
        items = java.util.List.copyOf(items); // gán lại tham số; field nhận bản copy bất biến
    }
}
```

### 9.4 Dùng record ở đâu trong thực tế

- **Rất hợp**: DTO request/response, projection của Spring Data (Spring Data hỗ trợ record projection), message gửi qua Kafka, key phức hợp của `Map`, kết quả trả nhiều giá trị, `@ConfigurationProperties`. Jackson hỗ trợ record từ **2.12**.
- **Không hợp làm JPA entity**: entity cần constructor không tham số, cần field thay đổi được (Hibernate theo dõi thay đổi để update, gọi là dirty checking), và cần class không final để Hibernate tạo proxy cho lazy loading. Record vi phạm cả ba. (Riêng `@Embeddable` thì Hibernate hỗ trợ record từ 6.2, xem Q14.)
- **Record pattern (Java 21)** cho phép "mở" record ngay trong `instanceof` hay `switch`: `if (obj instanceof Point(int x, int y)) { ... }`. Xem file 04.

> 💡 **Liên hệ .NET**: C# 9 cũng có `record`, nhưng khác vài điểm: C# record có biểu thức `with` để tạo bản sao sửa một field (`p with { X = 5 }`), có thể có property mutable (`set`), và có thể kế thừa record khác. Java record luôn final, field luôn final, và (tới Java 21) chưa có `with` (đang có JEP draft). Muốn "with" trong Java thì tự viết method `withX(...)`.

**Khi phỏng vấn, trả lời gọn như sau:** *"Record là class chở dữ liệu bất biến từ Java 16: compiler sinh field private final, canonical constructor, accessor không có tiền tố get, equals, hashCode, toString dựa trên mọi component. Record là final, không extends được nhưng implement interface được, không thêm instance field được. Compact constructor dùng để validate và defensive copy, vì record chỉ bất biến nông. Tôi dùng record cho DTO, projection, value object, nhưng không dùng làm JPA entity vì entity cần no-arg constructor, mutable và không final để tạo proxy."*

---

## Phần 10: Sealed class/interface

### 10.1 Bài toán: "một trong vài trường hợp cố định"

Kết quả thanh toán chỉ có thể là **Thành công**, **Thất bại** hoặc **Đang chờ**. Bạn mô hình hóa bằng một interface và ba class. Nhưng có hai vấn đề:
1. Bất kỳ ai cũng có thể viết thêm `class Weird implements PaymentResult`, phá vỡ giả định "chỉ có ba trường hợp".
2. Khi `switch` trên kết quả, compiler không biết chỉ có ba trường hợp, nên bạn phải viết `default -> throw ...`. Khi đồng nghiệp thêm trường hợp thứ tư (`Refunded`), compiler không nhắc gì, lỗi chỉ lộ ra lúc runtime.

### 10.2 Ý tưởng

**Sealed** (preview ở Java 15, chính thức ở **Java 17, JEP 409**) cho phép một class hoặc interface *liệt kê chính xác những class nào được phép kế thừa/implement nó*, bằng từ khóa `permits`.

```java
public sealed interface Shape permits Circle, Rectangle, Square {}

public record Circle(double radius) implements Shape {}          // record ngầm là final
public final class Rectangle implements Shape {
    final double w, h;
    public Rectangle(double w, double h) { this.w = w; this.h = h; }
}
public non-sealed class Square implements Shape {}               // "mở khóa" lại cho kế thừa tự do
```

Các quy tắc:
1. Mỗi class được permit **phải tự khai báo** mình thuộc một trong ba loại:
   - `final`: không ai kế thừa tiếp được (record và enum ngầm là final).
   - `sealed`: tiếp tục giới hạn class con của mình bằng `permits` riêng.
   - `non-sealed`: mở ra cho bất kỳ ai kế thừa. Đây là "lối thoát" có chủ đích.
2. Các class được permit phải nằm **cùng module** với class sealed (hoặc **cùng package** nếu project không dùng module, tức là "unnamed module").
3. Nếu các class con nằm cùng file với class sealed, có thể bỏ `permits`, compiler tự suy ra.

### 10.3 Lợi ích chính: compiler kiểm tra đủ trường hợp

Kết hợp với switch pattern matching (chính thức ở Java 21), compiler biết tập con là **đóng**, nên kiểm tra được **exhaustiveness** (tính đầy đủ: đã xử lý hết mọi trường hợp chưa) mà không cần `default`:

```java
static double area(Shape s) {
    return switch (s) {
        case Circle c    -> Math.PI * c.radius() * c.radius();
        case Rectangle r -> r.w * r.h;
        case Square sq   -> 0; // ví dụ
        // Không cần default: compiler biết đã phủ hết các trường hợp.
        // Nếu ai đó thêm Triangle vào permits, dòng switch này sẽ LỖI COMPILE: đây là điều ta muốn.
    };
}
```

Điểm hay là lỗi chuyển từ **runtime** (rơi vào `default -> throw`) sang **compile time**: thêm một trường hợp mới, compiler chỉ ra mọi chỗ `switch` chưa xử lý.

Cách mô hình hóa này gọi là **algebraic data type**, cụ thể là **sum type** (kiểu "hoặc cái này, hoặc cái kia"), tương tự **discriminated union** trong F# hay union type trong TypeScript.

> 💡 **Liên hệ .NET**: từ khóa `sealed` của C# nghĩa là "không ai được kế thừa", tương đương `final` của Java. Còn `sealed` của Java nghĩa là "chỉ những class được liệt kê mới được kế thừa". Cùng một từ, hai ý nghĩa khác nhau, rất dễ nhầm khi phỏng vấn.

**Khi phỏng vấn, trả lời gọn như sau:** *"Sealed từ Java 17 cho phép giới hạn tập class con bằng `permits`; mỗi class con phải là final, sealed hoặc non-sealed và phải cùng module hoặc package. Lợi ích chính là mô hình hóa domain đóng như `PaymentResult` gồm Success, Failed, Pending, và kết hợp switch pattern matching của Java 21 để compiler kiểm tra exhaustive mà không cần default. Thêm trường hợp mới thì lỗi compile ở mọi switch chưa xử lý, thay vì lỗi runtime."*

---

## Phần 11: Enum nâng cao

### 11.1 Enum trong Java là class đầy đủ

Trong C#, enum về bản chất là **một số nguyên có tên**. Trong Java, enum là **một class đầy đủ**: ngầm `extends java.lang.Enum`, và mỗi hằng số là **một object duy nhất** (singleton) của class đó, được tạo khi class enum được khởi tạo. Vì là class, enum có thể có field, constructor, method, thậm chí mỗi hằng có cài đặt method riêng.

#### Bài toán: switch lặp lại khắp nơi

Giả sử bạn có các phép toán, và ở nhiều chỗ bạn viết:

```java
switch (op) {
    case "+": return a + b;
    case "-": return a - b;
    // thêm phép mới thì phải tìm và sửa MỌI switch như thế này
}
```

Với enum Java, mỗi hằng mang theo hành vi của chính nó:

```java
public enum Operation {
    PLUS("+") {
        @Override public double apply(double a, double b) { return a + b; }
    },
    MINUS("-") {
        @Override public double apply(double a, double b) { return a - b; }
    };

    private final String symbol;

    Operation(String symbol) { this.symbol = symbol; } // constructor của enum ngầm là private

    public abstract double apply(double a, double b);  // mỗi hằng BẮT BUỘC cài đặt
                                                       // (gọi là constant-specific method)
    public String symbol() { return symbol; }

    // Tra cứu ngược theo symbol: tạo map một lần, lưu trong static field
    private static final java.util.Map<String, Operation> BY_SYMBOL =
            java.util.Arrays.stream(values())
                    .collect(java.util.stream.Collectors.toMap(Operation::symbol, op -> op));

    public static java.util.Optional<Operation> fromSymbol(String s) {
        return java.util.Optional.ofNullable(BY_SYMBOL.get(s));
    }
}

Operation.fromSymbol("+").map(op -> op.apply(2, 3)); // Optional[5.0]
```

Thêm phép nhân giờ chỉ cần thêm một hằng `TIMES("*") { ... }`, compiler bắt buộc bạn cài `apply` cho nó. Không có switch nào bị sót.

### 11.2 Những điểm cần biết

- **Method có sẵn**: `values()` trả về mảng mọi hằng (method này do compiler sinh, và **trả mảng mới mỗi lần gọi**, nên nếu gọi trong vòng lặp nóng hãy cache lại); `valueOf(String)` tìm hằng theo tên, ném `IllegalArgumentException` nếu không có; `ordinal()` trả về vị trí khai báo (bắt đầu từ 0); `name()` trả về tên hằng.
- **Không dùng `ordinal()` để lưu trữ** (Effective Java Item 35). Nếu lưu `ordinal` vào DB rồi sau này ai đó chèn hằng mới vào giữa hoặc sắp xếp lại, dữ liệu cũ âm thầm mang nghĩa khác mà không có lỗi nào. Với JPA, mặc định của `@Enumerated` là `ORDINAL`, nên phải ghi rõ `@Enumerated(EnumType.STRING)`.
- **So sánh enum bằng `==`** là đúng và an toàn, vì mỗi hằng là singleton. `==` còn null-safe hơn `equals` (`status == Status.DONE` không ném NPE khi `status` null) và được kiểm tra kiểu lúc compile.
- Enum **implement interface** được, và dùng được trong `switch`.
- **`EnumSet`** cài đặt bằng **bit vector** (mỗi hằng là một bit trong một số `long`), cực nhanh và gọn. Dùng thay cho cờ bit kiểu `READ | WRITE`. **`EnumMap`** cài đặt bằng mảng đánh chỉ số theo `ordinal`, nhanh hơn `HashMap` khi key là enum.
- **Enum singleton** (Effective Java Item 3): `enum Singleton { INSTANCE; }` là cách viết singleton tốt nhất. Nó tự chống được tấn công bằng reflection (JVM cấm tạo instance enum qua reflection) và chống việc deserialization tạo ra instance mới, đồng thời thread-safe nhờ cơ chế khởi tạo class của JVM.
- Constructor enum có thể chạy logic, nhưng **không truy cập được static field (không phải hằng) của chính enum đó** trong constructor, vì lúc các hằng được tạo, static field khác chưa được khởi tạo. Compiler sẽ báo lỗi.

```java
var weekend = java.util.EnumSet.of(java.time.DayOfWeek.SATURDAY, java.time.DayOfWeek.SUNDAY);
var schedule = new java.util.EnumMap<java.time.DayOfWeek, String>(java.time.DayOfWeek.class);
```

> 💡 **Liên hệ .NET**: enum C# là số nguyên, muốn gắn thêm dữ liệu phải dùng attribute hoặc extension method. Java enum có field, method, abstract method ngay trong nó. `EnumSet` tương đương với `[Flags]` enum của C# nhưng an toàn kiểu hơn.

**Khi phỏng vấn, trả lời gọn như sau:** *"Enum Java là class đầy đủ, mỗi hằng là một singleton, nên có field, constructor, method, và mỗi hằng có thể override method riêng để thay switch. So sánh enum bằng `==` là đúng. Không nên lưu `ordinal` vào DB vì đổi thứ tự là hỏng dữ liệu, với JPA dùng `EnumType.STRING`. Dùng `EnumSet`, `EnumMap` khi key là enum vì chúng dựa trên bit vector và mảng nên rất nhanh. Enum cũng là cách viết singleton tốt nhất vì chống được reflection và serialization."*

---

## Phần 12: Wrapper class & autoboxing

### 12.1 Primitive và wrapper

Java có 8 kiểu **primitive** (kiểu nguyên thủy, lưu trực tiếp giá trị, không phải object). Mỗi kiểu có một **wrapper class** tương ứng: một class bọc giá trị primitive thành object.

| Primitive | Wrapper | Kích thước |
|---|---|---|
| `byte` | `Byte` | 8 bit |
| `short` | `Short` | 16 bit |
| `int` | `Integer` | 32 bit |
| `long` | `Long` | 64 bit |
| `float` | `Float` | 32 bit |
| `double` | `Double` | 64 bit |
| `char` | `Character` | 16 bit (một UTF-16 code unit) |
| `boolean` | `Boolean` | JVM không quy định cụ thể |

Vì sao cần wrapper? Vì **generic của Java chỉ làm việc với kiểu tham chiếu** (object). Bạn viết được `List<Integer>` nhưng không viết được `List<int>`. Project Valhalla đang hướng tới cải thiện việc này nhưng chưa có trong Java 21.

> 💡 **Liên hệ .NET**: generic của C# hỗ trợ value type trực tiếp: `List<int>` lưu các `int` liền nhau, không boxing. Trong Java, `List<Integer>` là danh sách các **object** `Integer` nằm rải rác trên heap. Đây là khác biệt lớn về hiệu năng và bộ nhớ.

### 12.2 Autoboxing, unboxing và NPE

**Autoboxing** là *compiler tự chuyển primitive thành wrapper* khi cần, và **unboxing** là chiều ngược lại. Bạn không thấy lời gọi, nhưng compiler đã chèn vào:

```java
Integer a = 10;          // autoboxing: compiler viết thành Integer.valueOf(10)
int b = a;               // unboxing: compiler viết thành a.intValue()
```

Chính vì lời gọi `intValue()` bị ẩn, bạn dễ quên rằng **unboxing một giá trị `null` sẽ ném `NullPointerException`**:

```java
Integer nullable = null;
int crash = nullable;    // NPE: thực chất là nullable.intValue()

Map<String, Integer> counts = new HashMap<>();
int c = counts.get("missing"); // NPE: get() trả null, rồi bị unbox thành int
```

Dòng thứ hai rất hay gặp trong code thật. Cách an toàn là `counts.getOrDefault("missing", 0)` hoặc khai báo biến kiểu `Integer` rồi kiểm tra null.

### 12.3 Integer cache -128..127

#### Hiện tượng

```java
Integer x1 = 127, x2 = 127;
System.out.println(x1 == x2);       // true

Integer y1 = 128, y2 = 128;
System.out.println(y1 == y2);       // false !
System.out.println(y1.equals(y2));  // true
```

#### Vì sao?

1. `Integer x1 = 127` được compiler đổi thành `Integer.valueOf(127)`.
2. `Integer.valueOf` có một bộ đệm gọi là `IntegerCache`, chứa sẵn các object `Integer` cho giá trị **từ -128 đến 127**. Nếu giá trị nằm trong khoảng này, nó trả về object có sẵn; nếu không, nó tạo object mới.
3. Vì vậy `x1` và `x2` cùng trỏ tới **một** object trong cache, `==` (so sánh reference) ra `true`. Còn `y1` và `y2` là **hai** object khác nhau, `==` ra `false`, dù giá trị bằng nhau.

Chi tiết thêm:
- Giới hạn trên của cache có thể tăng bằng tham số JVM `-XX:AutoBoxCacheMax=<n>` (hoặc system property `java.lang.Integer.IntegerCache.high`). Chỉ áp dụng cho `Integer`, chỉ tăng được giới hạn trên.
- `Byte`, `Short`, `Long` cũng cache cố định -128..127; `Character` cache 0..127; `Boolean` có hai object `TRUE`/`FALSE`; `Float`/`Double` không cache.

Một bẫy khác cùng họ:

```java
Long l = 127L;
System.out.println(l.equals(127));  // false! 127 bị autobox thành Integer,
                                    // Long.equals kiểm tra "o có phải Long không" → không phải
```

Kết luận: **luôn so sánh wrapper bằng `equals`**, hoặc unbox về primitive trước khi dùng `==`. Việc `==` đúng trong khoảng -128..127 chỉ là tác dụng phụ của cache, và chính vì nó "đúng" trong test với số nhỏ nên lỗi thường chỉ lộ ra trên production với số lớn.

> ⚠️ `new Integer(...)` bị **deprecated từ Java 9**, và **deprecated for removal từ Java 16 (JEP 390 – value-based classes)**. Dùng `Integer.valueOf`.

### 12.4 Hiệu năng boxing

```java
Long sum = 0L; // Sai: dùng wrapper làm biến cộng dồn
for (long i = 0; i < Integer.MAX_VALUE; i++) sum += i; // mỗi vòng: unbox sum, cộng, box kết quả thành Long MỚI
```

Mỗi vòng lặp tạo ra một object `Long` mới (vì giá trị vượt ngoài cache), tức khoảng 2 tỷ object rác. Chỉ đổi `Long sum` thành `long sum` là chương trình nhanh hơn nhiều lần (Effective Java Item 61: ưu tiên primitive hơn boxed primitive). Với Stream, dùng `IntStream`, `LongStream`, `mapToInt` để tránh boxing.

### 12.5 Bẫy với toán tử ba ngôi

```java
Integer i = null;
boolean flag = true;
Integer r = flag ? i : 0; // NPE!
```

Lý do: khi một nhánh là `Integer` và nhánh kia là `int` (số `0`), quy tắc của Java xác định kiểu của cả biểu thức là **`int`**. Vì vậy nhánh `i` bị unbox thành `int` trước khi gán, và unbox `null` thì NPE. Sửa bằng cách cho cả hai nhánh cùng là `Integer`: `flag ? i : Integer.valueOf(0)`.

**Khi phỏng vấn, trả lời gọn như sau:** *"Autoboxing là compiler tự chèn `Integer.valueOf` và `intValue()`. Rủi ro gồm: NPE khi unbox null, hay gặp với `map.get` và toán tử ba ngôi; `==` trên wrapper so sánh reference, chỉ trùng hợp đúng trong khoảng -128..127 do Integer cache; `Long.equals(Integer)` luôn false; và tạo rác trong vòng lặp nóng. Vì vậy so sánh wrapper bằng `equals`, biến cộng dồn dùng primitive, stream dùng `IntStream`."*

---

## Phần 13: Thiết kế immutable class

### 13.1 Vì sao muốn immutable?

Một object **immutable** (bất biến) có trạng thái không đổi sau khi tạo. Lợi ích:
- **Thread-safe mà không cần đồng bộ**: không ai ghi thì không có race condition.
- **An toàn làm key HashMap**: hashCode không bao giờ đổi (không bị "lạc bucket" như ở Phần 3).
- **Dễ cache, dễ chia sẻ**: truyền đi đâu cũng không sợ bị sửa.
- **Dễ suy luận**: đọc code không cần lo "ai đó đã sửa object này ở đâu chưa".

Nhược điểm là mỗi lần "sửa" phải tạo object mới. Thường không đáng lo vì GC thế hệ trẻ thu hồi object ngắn hạn rất rẻ. Khi thật sự cần, có thể cung cấp một class "bạn đồng hành" mutable, như `String` đi kèm `StringBuilder`.

### 13.2 Năm quy tắc (Effective Java Item 17 – Minimize mutability)

1. **Không cung cấp method thay đổi state** (không setter).
2. **Đảm bảo class không bị kế thừa**: khai báo `final`, hoặc để constructor `private` và cung cấp static factory. Nếu không, một class con có thể thêm state mutable và giả làm class của bạn.
3. **Mọi field là `private final`**.
4. **Defensive copy cho các thành phần mutable**: copy khi **nhận vào** (constructor) và khi **trả ra** (getter). **Defensive copy** là *tạo bản sao riêng của object mutable, để bên ngoài giữ bản gốc có sửa cũng không ảnh hưởng tới object của ta*.
5. **Không để `this` thoát ra ngoài trong constructor** (ví dụ đăng ký `this` làm listener ngay trong constructor), vì thread khác có thể thấy object khi nó chưa dựng xong, mất luôn đảm bảo visibility của field `final` (Phần 5.2).

```java
import java.util.Date;
import java.util.List;

public final class Meeting {                       // quy tắc 2: final
    private final String title;                    // quy tắc 3
    private final Date start;                      // Date là mutable: dùng để minh họa defensive copy
    private final List<String> attendees;

    public Meeting(String title, Date start, List<String> attendees) {
        this.title = title;
        this.start = new Date(start.getTime());    // quy tắc 4: copy khi NHẬN VÀO
        this.attendees = List.copyOf(attendees);   // copy thành list bất biến (Java 10); cấm phần tử null
    }

    public String title() { return title; }
    public Date start() { return new Date(start.getTime()); } // quy tắc 4: copy khi TRẢ RA
    public List<String> attendees() { return attendees; }      // đã bất biến rồi, trả thẳng được

    // "Wither": muốn đổi thì trả object MỚI, không sửa object hiện tại
    public Meeting withTitle(String newTitle) { return new Meeting(newTitle, start, attendees); }
}
```

Đi qua lý do của từng defensive copy:
- Nếu constructor gán thẳng `this.start = start`, người gọi vẫn giữ biến `start` gốc và có thể gọi `start.setTime(...)` sau đó, làm `Meeting` bị đổi giờ từ bên ngoài.
- Nếu getter trả thẳng `start`, người nhận có thể `meeting.start().setTime(...)` và sửa luôn object bên trong.
- `attendees` sau khi `List.copyOf` đã là list bất biến, nên trả thẳng ra không sao (ai gọi `add` sẽ nhận `UnsupportedOperationException`).

> ⚠️ `Collections.unmodifiableList(list)` **không** phải bản copy, nó chỉ là một **view** (lớp nhìn) chỉ đọc bọc quanh list gốc. Ai giữ list gốc mà sửa thì view thấy thay đổi. Muốn bất biến thật, dùng `List.copyOf` (Java 10).

> 💡 Thực tế hiện đại: dùng `java.time.Instant`/`LocalDateTime` (vốn immutable) thay cho `Date`, và dùng record khi phù hợp. Ví dụ trên dùng `Date` chỉ để minh họa kỹ thuật.

### 13.3 Lưu ý TOCTOU

**TOCTOU** (Time-Of-Check to Time-Of-Use) là lỗi xảy ra khi *dữ liệu bị đổi giữa lúc kiểm tra và lúc sử dụng*. Áp dụng ở đây: defensive copy phải làm **trước** khi validate, và validate trên **bản copy**.

```java
// SAI: kiểm tra trên object gốc rồi mới copy
if (start.after(end)) throw ...;          // thread khác có thể sửa start ngay sau dòng này
this.start = new Date(start.getTime());   // copy giá trị đã bị sửa, bỏ qua kiểm tra

// ĐÚNG: copy trước, kiểm tra trên bản copy (không ai khác giữ bản copy)
this.start = new Date(start.getTime());
this.end = new Date(end.getTime());
if (this.start.after(this.end)) throw ...;
```

**Khi phỏng vấn, trả lời gọn như sau:** *"Immutable class cần: class final, field private final, không setter, defensive copy khi nhận vào và khi trả ra với thành phần mutable, và không để `this` escape trong constructor. Collection thì dùng `List.copyOf` chứ không phải `unmodifiableList` vì cái sau chỉ là view. Copy trước rồi validate trên bản copy để tránh TOCTOU. Lợi ích là thread-safe không cần lock, làm key HashMap an toàn; muốn sửa thì trả object mới qua method `withX`."*

---

## Phần 14: Các item quan trọng trong Effective Java

*Effective Java* (Joshua Bloch, bản thứ 3, 2018) là cuốn sách interviewer Java hay trích dẫn nhất. Bạn không cần thuộc số item, nhưng nên nói được ý chính và **liên hệ với code Spring hằng ngày**. Dưới đây là các item hay được hỏi, nhiều item đã được giải thích kỹ ở các phần trên.

| Item | Nội dung | Ý chính |
|---|---|---|
| 1 | Dùng static factory method thay constructor | Có tên rõ nghĩa (`of`, `from`, `valueOf`), có thể trả object cache sẵn, có thể trả kiểu con. Ví dụ `List.of`, `Optional.empty()` |
| 2 | Dùng Builder khi constructor có nhiều tham số | Tránh "telescoping constructor" (một chuỗi constructor 3, 4, 5... tham số); Lombok có `@Builder` |
| 3 | Singleton bằng private constructor hoặc enum | Enum singleton là cách tốt nhất nếu không cần kế thừa |
| 5 | Dependency injection thay vì tự tạo tài nguyên bên trong | Đây chính là nền tảng của Spring |
| 6 | Tránh tạo object không cần thiết | Boxing trong vòng lặp, gọi `Pattern.compile` hay `String.matches` lặp đi lặp lại |
| 7 | Bỏ tham chiếu tới object không còn dùng | Class tự quản lý bộ nhớ (stack tự cài, cache) dễ gây memory leak |
| 9 | Dùng try-with-resources thay try-finally | Xem file 03 |
| 10, 11 | Tuân thủ contract equals; override equals thì phải override hashCode | Phần 3 |
| 12 | Luôn override toString | Log và debug dễ đọc hơn nhiều |
| 13 | Cẩn trọng khi override clone | Dùng copy constructor hoặc static factory |
| 15 | Giảm phạm vi truy cập tới mức nhỏ nhất | Mặc định private, chỉ mở khi cần |
| 17 | Giảm thiểu tính mutable | Phần 13 |
| 18 | Ưu tiên composition hơn inheritance | Phần 1.2 |
| 19 | Thiết kế để kế thừa và viết tài liệu, nếu không thì cấm kế thừa | Không gọi method overridable trong constructor (Phần 5.1) |
| 20 | Ưu tiên interface hơn abstract class | Phần 7 |
| 24 | Ưu tiên static member class | Phần 8 |
| 26 | Không dùng raw type | File 03 |
| 28 | Ưu tiên List hơn array | Array covariant, generic invariant (xem Q25) |
| 31 | Dùng bounded wildcard để API linh hoạt (PECS) | File 03 |
| 34–37 | Dùng enum thay hằng số int; không dùng ordinal; dùng EnumSet, EnumMap | Phần 11 |
| 42–48 | Dùng lambda, method reference, stream một cách hợp lý | File 04 |
| 50 | Defensive copy khi cần | Phần 13 |
| 54 | Trả collection rỗng thay vì null | Người gọi không phải kiểm tra null |
| 55 | Trả Optional một cách hợp lý | File 04 |
| 57 | Thu hẹp phạm vi biến local | Khai báo biến ngay tại chỗ dùng lần đầu |
| 61 | Ưu tiên primitive hơn boxed primitive | Phần 12 |
| 64 | Tham chiếu object qua interface | `List<Order> l = new ArrayList<>()` |
| 69–77 | Exception | File 03 |
| 78–84 | Concurrency | Phần concurrency |
| 85–90 | Serialization: ưu tiên phương án khác Java serialization | Deserialization là nguồn lỗ hổng bảo mật lớn |

### Ví dụ Builder (Item 2)

**Bài toán**: một class có 1 tham số bắt buộc và nhiều tham số tùy chọn. Nếu dùng constructor, bạn sẽ có `new HttpRequestSpec(url, "POST", 2000, true, null, 3)`, không ai nhớ tham số thứ tư là gì. Builder giải quyết bằng cách đặt tên cho từng tham số qua method:

```java
public final class HttpRequestSpec {
    private final String url;
    private final String method;
    private final int timeoutMs;

    private HttpRequestSpec(Builder b) {   // constructor private: chỉ Builder tạo được
        this.url = b.url;
        this.method = b.method;
        this.timeoutMs = b.timeoutMs;
    }

    public static Builder builder(String url) { return new Builder(url); }

    public static final class Builder {   // static nested class: không giữ tham chiếu outer (Phần 8)
        private final String url;          // bắt buộc: nhận qua constructor của Builder
        private String method = "GET";     // tùy chọn: có giá trị mặc định
        private int timeoutMs = 5_000;

        private Builder(String url) { this.url = java.util.Objects.requireNonNull(url); }
        public Builder method(String m) { this.method = m; return this; }    // trả this để gọi nối tiếp
        public Builder timeoutMs(int t) { this.timeoutMs = t; return this; }
        public HttpRequestSpec build() {
            if (timeoutMs <= 0) throw new IllegalStateException("timeout must be > 0"); // validate một chỗ
            return new HttpRequestSpec(this);
        }
    }
}

// Dùng: đọc như một câu, rõ từng tham số
var spec = HttpRequestSpec.builder("https://example.com").method("POST").timeoutMs(2000).build();
```

Builder còn cho phép object kết quả hoàn toàn immutable (mọi field final), vì toàn bộ việc "lắp ráp" diễn ra trên Builder chứ không phải trên object thật.

**Khi phỏng vấn, trả lời gọn như sau:** *"Những item tôi áp dụng hằng ngày là: static factory thay constructor, Builder khi nhiều tham số tùy chọn, composition hơn inheritance, minimize mutability với defensive copy, override equals thì override hashCode, trả collection rỗng thay vì null, ưu tiên primitive hơn wrapper, và không gọi method overridable trong constructor. Item 5 về dependency injection chính là tư tưởng của Spring."*

---

## Góc nhìn từ .NET

Bạn đã quen C#, nên phần lớn khái niệm OOP ở đây không mới. Cái nguy hiểm là những chỗ **trông giống nhưng hành vi khác**, vì đó là nơi thói quen cũ làm bạn trả lời sai mà không biết. Bốn khác biệt quan trọng nhất:

**1. `==` trên String.** Trong C#, `a == b` với `string` so sánh nội dung vì C# overload toán tử. Java không có operator overloading, nên `==` trên mọi object (kể cả `String`, `Integer`, `BigDecimal`) đều so sánh **reference**. Đây là bẫy số 1 khi chuyển sang Java. Tương tự, `BigDecimal` phải dùng `.add()`, `.compareTo()` thay cho `+`, `<`.

**2. Method mặc định là virtual.** Trong C#, bạn phải chủ động viết `virtual` thì class con mới override được. Trong Java, mọi instance method không `private`/`static`/`final` đều override được, và framework như Spring, Hibernate tận dụng điều này để tạo proxy là class con của class bạn. Hệ quả: khai báo class hay method `final` trong Java có thể làm hỏng proxy của framework (xem Q28).

**3. Generic và value type.** C# có `struct` do người dùng định nghĩa và generic được giữ nguyên kiểu ở runtime (`List<int>` không boxing). Java chỉ có 8 primitive là value type, generic bị xóa kiểu (type erasure) và chỉ chấp nhận object, nên `List<Integer>` luôn boxing. Đây là lý do Integer cache và bẫy `==` trên wrapper chỉ có ở Java.

**4. Closure và inner class.** Lambda C# capture chính biến (sửa được), lambda Java chỉ capture giá trị của biến effectively final. Nested class C# không giữ tham chiếu tới object outer; inner class Java (không static) thì giữ, có thể gây memory leak.

| Java | C# / .NET | Khác biệt dễ nhầm |
|---|---|---|
| Method mặc định virtual | Method mặc định không virtual, cần `virtual`/`override` | Java dùng `final` để chặn override; `@Override` chỉ là annotation để compiler kiểm tra |
| `final` class / method | `sealed` class / `sealed override` | `sealed` của Java (Java 17) mang nghĩa khác: giới hạn class con bằng `permits` |
| `final` field | `readonly` field | `final` cho biến local không có tương đương trực tiếp trong C# (C# có `const` cho hằng compile-time) |
| `static final` constant | `const` / `static readonly` | `static final` kiểu primitive/String khởi tạo bằng hằng là compile-time constant, được **inline** vào class dùng nó (đổi giá trị phải biên dịch lại phía dùng), giống `const` của C# |
| Package-private (mặc định) | `internal` (theo assembly) | Member C# mặc định là `private`; member Java mặc định là package-private |
| `protected` | `protected internal` (gần đúng) | `protected` của Java gồm class con và cả class cùng package |
| Không có `ref`/`out` | `ref`, `out`, `in` | Java luôn pass-by-value |
| Không có struct do người dùng định nghĩa | `struct`, `record struct` | Java chỉ có 8 primitive là value type; Project Valhalla chưa GA |
| `record` (Java 16) | `record` / `record class` (C# 9) | C# record có biểu thức `with`, có thể mutable (`init`/`set`); Java record luôn final, field final, chưa có `with` (đang có JEP draft) |
| Enum là class đầy đủ | Enum là số nguyên | Java enum có field, method, abstract method; C# cần extension method hoặc attribute |
| `Integer` cache, `==` so sánh reference | Boxing `int` thành `object`, `==` trên `object` cũng so sánh reference | C# hiếm khi boxing vì generic hỗ trợ value type; trong Java `Integer == Integer` là bẫy kinh điển |
| `String ==` so sánh reference | `string ==` so sánh **nội dung** (operator overloading) | Bẫy số 1 khi chuyển từ C# sang Java |
| Không có operator overloading | Có | `BigDecimal` phải dùng `.add()`, `.compareTo()` |
| Không có property | Property `{ get; set; }` | Java dùng getter/setter, Lombok, hoặc accessor của record |
| Lambda chỉ capture biến effectively final | Closure capture chính biến (sửa được) | Muốn biến đếm trong lambda Java phải dùng `AtomicInteger` |
| Inner class (không static) giữ `Outer.this` | Nested class C# **không** giữ tham chiếu outer | Static nested class của Java tương đương nested class C# |
| Anonymous class implement interface | Không có tương đương (anonymous type C# `new { A = 1 }` là thứ khác hẳn) | |
| Checked exception | Không có | Xem file 03 |
| `Object.equals/hashCode` | `Object.Equals/GetHashCode`, `IEquatable<T>` | Contract giống nhau |
| `finalize()` (deprecated) | Finalizer `~Class()` + `IDisposable` | Java dùng `AutoCloseable` + try-with-resources, tương đương `using` |
| Default method trong interface (Java 8) | Default interface method (C# 8) | Ý tưởng tương tự |
| Generic dùng type erasure | Generic được giữ nguyên kiểu (reified) ở runtime | Xem file 03 |

---

## Câu hỏi phỏng vấn thường gặp

### Cơ bản

**Q1. Java là pass-by-value hay pass-by-reference?**
<details><summary>Đáp án</summary>

Java **luôn pass-by-value**. Với object, thứ được copy là giá trị của reference, nên method sửa được nội dung object nhưng không làm biến của người gọi trỏ sang object khác được.

Giải thích: khi gọi method, tham số là một biến mới chứa bản copy của đối số. Nếu đối số là reference, hai biến (của người gọi và của method) cùng trỏ tới một object, nên `list.add(x)` trong method thì người gọi thấy. Nhưng `list = new ArrayList<>()` trong method chỉ đổi biến tham số, biến của người gọi vẫn trỏ object cũ. Cách chứng minh gọn nhất: không viết được hàm `swap(Object a, Object b)` hoán đổi hai biến của người gọi, trong khi C# làm được với `ref`. Xem Phần 2.

**Điểm cộng**: dùng đúng cụm "Java truyền reference theo giá trị" (passes references by value), phân biệt rõ với pass-by-reference; nhắc Java không có `ref`/`out`, muốn trả nhiều giá trị thì dùng record.

</details>

**Q2. Phân biệt overloading và overriding.**
<details><summary>Đáp án</summary>

Overloading là nhiều method cùng tên khác tham số, được chọn **lúc compile** theo kiểu khai báo của đối số. Overriding là class con định nghĩa lại method của cha với cùng signature, được chọn **lúc runtime** theo kiểu thật của object.

Giải thích: với overloading, compiler quyết định ngay và ghi cứng vào bytecode, nên `Object o = "x"; print(o)` sẽ chọn `print(Object)` chứ không phải `print(String)`. Chỉ khác kiểu trả về thì không đủ để overload. Với overriding, JVM dùng dynamic dispatch tra bảng method của class thật. Ràng buộc khi override: kiểu trả về giống hoặc covariant, access không hẹp hơn, không ném checked exception rộng hơn, và không override được `static`, `private`, `final`. Xem Phần 1.3.

**Điểm cộng**: nêu ví dụ `print(Object)` vs `print(String)`; nhắc quá trình chọn overload có 3 giai đoạn: không boxing/varargs, rồi cho phép boxing, rồi mới tới varargs.

</details>

**Q3. `==` khác `equals()` thế nào?**
<details><summary>Đáp án</summary>

Với primitive, `==` so sánh giá trị. Với object, `==` so sánh **reference** (có phải cùng một object không), còn `equals()` so sánh **logic** theo cách class định nghĩa.

Giải thích: `equals` mặc định của `Object` cũng chỉ là `==`; các class như `String`, `Integer`, record override nó để so sánh nội dung. Vì vậy `new String("a") == "a"` là `false`, và `Integer` 128 `==` `Integer` 128 cũng là `false` (nằm ngoài Integer cache). Xem Phần 4.2 và 12.3.

**Điểm cộng**: nhắc người từ C# rất dễ nhầm vì C# overload `==` cho string; với enum thì dùng `==` là đúng và còn null-safe; với giá trị có thể null thì dùng `Objects.equals(a, b)`.

</details>

**Q4. Vì sao String immutable?**
<details><summary>Đáp án</summary>

Để String pool chia sẻ được, để an toàn bảo mật, để thread-safe và cache được hashCode.

Giải thích chi tiết từng lý do:
1. **String pool**: nhiều biến dùng chung một object literal chỉ an toàn khi không ai sửa được nó.
2. **Bảo mật**: tham số như tên class, URL, đường dẫn file được kiểm tra rồi mới dùng; nếu sửa được thì có thể bị đổi sau khi đã qua kiểm tra.
3. **Thread-safe**: nhiều thread đọc chung không cần khóa.
4. **Cache hashCode**: hash tính một lần rồi giữ lại, nên String là key HashMap rất hiệu quả.
5. **Class loading** dùng String làm tên class.

Xem Phần 4.1.

**Điểm cộng**: nhắc Compact Strings từ Java 9 (`byte[]` + `coder` LATIN1/UTF16, tiết kiệm khoảng một nửa bộ nhớ cho chuỗi Latin-1); nhắc password nên lưu trong `char[]` để xóa được sau khi dùng.

</details>

**Q5. Phân biệt String, StringBuilder, StringBuffer.**
<details><summary>Đáp án</summary>

`String` bất biến; `StringBuilder` sửa được và không đồng bộ (nhanh); `StringBuffer` sửa được và mọi method `synchronized` (legacy). Nối chuỗi trong vòng lặp thì dùng `StringBuilder`.

Giải thích: nối `String` bằng `+=` trong vòng lặp phải copy toàn bộ chuỗi cũ mỗi vòng, tổng chi phí O(n²). `StringBuilder` ghi thêm vào mảng đệm, chỉ mở rộng mảng khi đầy, tổng chi phí O(n). Xem Phần 4.3.

**Điểm cộng**: từ Java 9, `+` được biên dịch thành `invokedynamic` gọi `StringConcatFactory` (JEP 280), nhưng trong vòng lặp vẫn O(n²); `StringBuffer` hầu như vô dụng vì hiếm khi build một chuỗi từ nhiều thread cùng lúc.

</details>

**Q6. `final`, `finally`, `finalize` khác nhau ra sao?**
<details><summary>Đáp án</summary>

Ba thứ hoàn toàn khác nhau, chỉ giống tên: `final` là từ khóa "chốt", `finally` là khối luôn chạy sau try/catch, `finalize()` là method mà GC gọi trước khi thu hồi object (đã deprecated).

Giải thích:
- `final`: trên biến là không gán lại, trên method là không override, trên class là không kế thừa (Phần 5.2).
- `finally`: khối luôn chạy sau `try`/`catch`, trừ khi gọi `System.exit()`, JVM crash, hoặc thread bị kill (ví dụ daemon thread khi JVM tắt).
- `finalize()`: **deprecated từ Java 9, deprecated for removal từ Java 18 (JEP 421)**, vì không đảm bảo bao giờ được gọi, làm chậm GC, và có thể "hồi sinh" object. Thay bằng `AutoCloseable` + try-with-resources, hoặc `java.lang.ref.Cleaner`.

**Điểm cộng**: nhắc `return` trong `finally` sẽ nuốt mất exception đang bay ra (xem file 03).

</details>

**Q7. Interface và abstract class khác nhau thế nào? Java 8+ thì sao?**
<details><summary>Đáp án</summary>

Interface không có instance state và constructor, một class implement được nhiều interface; abstract class có state và constructor nhưng chỉ kế thừa được một. Từ Java 8 interface có default/static method, Java 9 có private method, nhưng khác biệt về state và constructor vẫn còn.

Giải thích: về thiết kế, interface thể hiện "có khả năng làm gì" (hợp đồng như `Comparable`), abstract class thể hiện "là một loại gì" và chia sẻ code chung (Template Method). Tôi mặc định dùng interface, chỉ dùng abstract class khi cần state hoặc constructor chung. Xem Phần 7.

**Điểm cộng**: giải thích default method ra đời để tiến hóa API (thêm `Collection.stream()`, `Iterable.forEach()` mà không phá vỡ hàng triệu class đã implement); nhắc skeletal implementation (`List` + `AbstractList`).

</details>

**Q8. Static method có override được không?**
<details><summary>Đáp án</summary>

Không. Class con khai báo static method cùng signature thì đó là **method hiding** (che), không phải override.

Giải thích: static method thuộc về class, không gắn với object, nên không có dynamic dispatch. Gọi qua biến có kiểu khai báo nào thì chạy method của kiểu đó: `Parent p = new Child(); p.who()` chạy `Parent.who()`. Nếu thêm `@Override` vào static method của class con, compiler sẽ báo lỗi. Xem Phần 1.3.

**Điểm cộng**: nhắc rằng gọi static method qua biến instance là được phép nhưng gây hiểu nhầm, nên luôn gọi qua tên class.

</details>

**Q9. Autoboxing là gì? Có rủi ro gì?**
<details><summary>Đáp án</summary>

Autoboxing là compiler tự chuyển primitive sang wrapper (`Integer.valueOf`) và ngược lại (`intValue()`) khi cần. Rủi ro chính là NPE khi unbox `null` và `==` so sánh sai.

Giải thích bốn rủi ro:
1. NPE khi unbox `null`, hay gặp với `int c = map.get(key)` và toán tử ba ngôi `flag ? integerNull : 0`.
2. `==` trên wrapper so sánh reference, chỉ "trùng hợp" đúng trong khoảng -128..127 nhờ Integer cache.
3. Hiệu năng: tạo nhiều object rác trong vòng lặp nóng (ví dụ biến cộng dồn kiểu `Long`).
4. `Long.equals(Integer)` luôn `false` vì khác kiểu.

Xem Phần 12.

**Điểm cộng**: đề xuất dùng `getOrDefault`, dùng `IntStream`/`LongStream` để tránh boxing, và nhắc Effective Java Item 61.

</details>

**Q10. Access modifier mặc định trong Java là gì?**
<details><summary>Đáp án</summary>

Package-private (không ghi từ khóa nào): truy cập được từ mọi class trong cùng package, kể cả không phải class con; class con ở package khác thì **không** truy cập được.

Giải thích: đây là điểm khác C# (mặc định `private`). Package không phân cấp, nên `com.a.b` không thấy package-private của `com.a`. Riêng member của interface thì mặc định là `public`. Xem Phần 6.

**Điểm cộng**: nhắc `protected` của Java rộng hơn package-private (thêm class con ở package khác), và JPMS từ Java 9 cho phép giới hạn ở mức module, gần với `internal` của C#.

</details>

### Trung cấp

**Q11. Nêu contract của equals và hashCode. Override equals mà không override hashCode thì sao?**
<details><summary>Đáp án</summary>

`equals` phải reflexive, symmetric, transitive, consistent và `x.equals(null) == false`; `hashCode` phải nhất quán và hai object `equals` thì phải cùng hashCode. Quên override `hashCode` thì `HashMap`/`HashSet` tìm sai.

Giải thích: HashMap dùng `hashCode` để chọn bucket trước, rồi mới dùng `equals` để so trong bucket. Hai object "bằng nhau" nhưng có identity hash khác nhau sẽ rơi vào hai bucket khác nhau, nên `get` trả `null`, `contains` trả `false`, và Set có thể chứa hai phần tử trùng. `equals` thậm chí không bao giờ được gọi. Xem Phần 3.3–3.5.

**Điểm cộng**: nói về field mutable trong hashCode làm object "lạc bucket"; vấn đề `instanceof` vs `getClass()` khi có kế thừa (Effective Java Item 10); Hibernate proxy; dùng record để khỏi phải tự viết.

</details>

**Q12. Integer cache là gì? Output của đoạn code `Integer a=127,b=127; Integer c=128,d=128; a==b; c==d`?**
<details><summary>Đáp án</summary>

Kết quả là `true` rồi `false`. `Integer.valueOf` có cache sẵn object cho giá trị -128..127, và autoboxing gọi `valueOf`, nên 127 dùng chung một object còn 128 tạo hai object khác nhau.

Giải thích: `==` so sánh reference. `a` và `b` cùng trỏ tới object 127 trong cache nên `true`; `c` và `d` là hai object mới nên `false`, dù `c.equals(d)` là `true`. Giới hạn trên của cache chỉnh được bằng `-XX:AutoBoxCacheMax`. Xem Phần 12.3.

**Điểm cộng**: biết `Long`, `Short`, `Byte` cũng cache -128..127 nhưng không chỉnh được; `Character` cache 0..127; `Float`/`Double` không cache. Kết luận luôn dùng `equals` hoặc unbox trước khi so sánh, và chỉ ra rằng lỗi này hay lọt test vì test thường dùng số nhỏ.

</details>

**Q13. Static nested class khác inner class thế nào? Khi nào dùng?**
<details><summary>Đáp án</summary>

Inner class giữ ngầm tham chiếu `Outer.this` và cần object outer để tạo; static nested class không giữ. Mặc định nên dùng static nested, trừ khi thật sự cần truy cập object outer.

Giải thích: vì tham chiếu ngầm đó, nếu object inner sống lâu hơn outer (làm listener, task trong executor, Activity trong Android...), outer không được GC và gây memory leak. Effective Java Item 24 khuyên ưu tiên static member class. Builder pattern luôn dùng static nested class. Xem Phần 8.

**Điểm cộng**: so sánh với lambda, vốn chỉ capture `this` khi thân lambda thật sự dùng tới member instance.

</details>

**Q14. Record là gì? Có dùng record làm JPA entity được không?**
<details><summary>Đáp án</summary>

Record là class chở dữ liệu bất biến (Java 16): compiler sinh field private final, canonical constructor, accessor, `equals`/`hashCode`/`toString`. Không dùng làm JPA entity được.

Giải thích: record là final, ngầm extends `Record`, không thêm được instance field. JPA entity lại cần constructor không tham số, cần field thay đổi được để Hibernate dirty checking, và cần class không final để Hibernate tạo proxy cho lazy loading. Record rất hợp làm DTO, projection, value object, `@ConfigurationProperties` (Spring Boot 2.6+ hỗ trợ constructor binding với record), và **`@Embeddable` được Hibernate hỗ trợ từ 6.2**. Xem Phần 9.

**Điểm cộng**: nhắc compact constructor để validate; record chỉ bất biến nông nên phải defensive copy collection bằng `List.copyOf`.

</details>

**Q15. Sealed class dùng để làm gì?**
<details><summary>Đáp án</summary>

Sealed class/interface giới hạn chính xác tập class con được phép bằng `permits`, để mô hình hóa domain đóng và để compiler kiểm tra đủ trường hợp trong switch.

Giải thích: ví dụ `PaymentResult = Success | Failure | Pending`. Kết hợp switch pattern matching (Java 21), compiler kiểm tra exhaustive mà không cần `default`; thêm trường hợp mới sẽ báo lỗi compile tại mọi switch chưa xử lý, thay vì lỗi runtime. Class con phải là `final`, `sealed` hoặc `non-sealed`, và phải cùng module (hoặc cùng package nếu không dùng module). Xem Phần 10.

**Điểm cộng**: gọi tên đúng khái niệm sum type / algebraic data type; nhắc `sealed` của C# có nghĩa khác (tương đương `final` của Java).

</details>

**Q16. Diamond problem trong Java giải quyết thế nào?**
<details><summary>Đáp án</summary>

Java không cho đa kế thừa class nên không có diamond problem với state. Với default method, Java phân giải bằng ba quy tắc: class thắng, interface cụ thể hơn thắng, còn lại bắt buộc override.

Giải thích: (1) method trong class hoặc superclass luôn ưu tiên hơn default method; (2) nếu `B extends A` thì default của `B` thắng; (3) nếu vẫn mơ hồ, class phải tự override và có thể gọi bản cụ thể bằng `A.super.hello()`. Xem Phần 7.4.

**Điểm cộng**: chỉ ra rằng vì interface không có state, xung đột chỉ là về hành vi, không có vấn đề "hai bản copy của field" như đa kế thừa trong C++.

</details>

**Q17. Thứ tự khởi tạo khi tạo object của subclass?**
<details><summary>Đáp án</summary>

Static của cha, static của con (chỉ lần đầu class được initialize), rồi instance field/block của cha và constructor cha, rồi instance field/block của con và constructor con.

Giải thích: class cha phải sẵn sàng trước class con, và phần cha của object phải dựng xong trước phần con vì constructor con có thể dùng field của cha. Constructor con ngầm gọi `super()` ở dòng đầu. Xem Phần 5.1.

**Điểm cộng**: nêu bẫy gọi method overridable trong constructor cha: method của class con chạy khi field của class con chưa được khởi tạo (vẫn là `null`/0), dễ gây NPE.

</details>

**Q18. Tại sao không nên dùng `ordinal()` của enum để lưu DB?**
<details><summary>Đáp án</summary>

Vì `ordinal` phụ thuộc vào thứ tự khai báo; chèn hằng mới vào giữa hoặc sắp xếp lại sẽ làm dữ liệu cũ mang nghĩa khác mà không có lỗi nào.

Giải thích: ví dụ `PENDING=0, PAID=1`; ai đó chèn `CONFIRMED` vào giữa thì mọi bản ghi `1` cũ bỗng thành `CONFIRMED`. JPA mặc định `@Enumerated` là `ORDINAL`, nên phải dùng `@Enumerated(EnumType.STRING)`, hoặc một field mã riêng + `AttributeConverter` nếu muốn mã ngắn và ổn định. Xem Phần 11.2.

**Điểm cộng**: nhắc `EnumType.STRING` cũng có rủi ro khi đổi tên hằng, nên với dữ liệu quan trọng dùng mã cố định + converter.

</details>

**Q19. Làm sao implement Singleton thread-safe?**
<details><summary>Đáp án</summary>

Cách tốt nhất là enum singleton; ngoài ra có eager static final, holder idiom (lazy), và double-checked locking với `volatile`.

Giải thích bốn cách:
1. **Enum singleton**: đơn giản nhất, chống được reflection và serialization.
2. **Eager static final**: `private static final X INSTANCE = new X();` thread-safe nhờ JVM khởi tạo class một lần duy nhất và có khóa.
3. **Holder idiom (lazy)**: tận dụng việc class lồng chỉ được khởi tạo khi được dùng lần đầu.
```java
public final class Config {
    private Config() {}
    private static class Holder { static final Config INSTANCE = new Config(); }
    public static Config getInstance() { return Holder.INSTANCE; } // Holder chỉ được init khi gọi lần đầu
}
```
4. **Double-checked locking**: field phải là `volatile`, nếu không thread khác có thể thấy object đang khởi tạo dở do CPU/compiler sắp xếp lại lệnh (reordering).

**Điểm cộng**: trong Spring, bean mặc định là singleton **trong phạm vi một ApplicationContext**, không phải singleton theo nghĩa GoF (một instance mỗi classloader), nên hiếm khi phải tự viết singleton.

</details>

**Q20. `Collections.unmodifiableList` có làm class immutable không? Thiết kế immutable class thế nào?**
<details><summary>Đáp án</summary>

Không. `unmodifiableList` chỉ là một **view** chỉ đọc bọc quanh list gốc; ai giữ list gốc mà sửa thì view thấy thay đổi. Để bất biến thật, dùng `List.copyOf` (Java 10).

Giải thích các quy tắc immutable: class `final`, field `private final`, không setter, defensive copy khi nhận vào và khi trả ra, không để `this` thoát ra trong constructor. Xem Phần 13.

**Điểm cộng**: nhắc copy trước rồi validate trên bản copy để tránh TOCTOU; `List.copyOf` cấm phần tử null và có thể trả lại chính list đầu vào nếu nó vốn đã là list bất biến (chi tiết cài đặt).

</details>

### Senior

**Q21. Thiết kế equals/hashCode cho JPA entity thế nào?**
<details><summary>Đáp án</summary>

Ưu tiên so sánh theo business key bất biến; nếu không có thì so theo id kèm `hashCode` trả về hằng số, xử lý proxy bằng `instanceof` hoặc `Hibernate.getClass()`, và tránh Lombok `@Data`.

Giải thích vấn đề:
- Id do DB sinh nên `null` trước persist, có giá trị sau đó; nếu hashCode tính từ id thì hash đổi và entity lạc khỏi HashSet.
- Hibernate proxy là class con, nên `getClass()` của proxy khác của entity thật.
- Đụng vào lazy association trong equals gây `LazyInitializationException` hoặc query thừa.

Giải pháp:
- Có natural/business key bất biến (email, ISBN, mã đơn) thì equals/hashCode trên key đó.
- Không có: equals theo id (`id != null && id.equals(other.id)`), hashCode trả hằng (`getClass().hashCode()`), chấp nhận HashSet kém hiệu quả với set lớn. So sánh class bằng `Hibernate.getClass()` hoặc `instanceof` để xử lý proxy.
- Tránh Lombok `@Data`/`@EqualsAndHashCode` mặc định trên entity.

**Điểm cộng**: nhắc bài viết của Vlad Mihalcea về chủ đề này, và nói rằng bạn test equals qua đủ 4 trạng thái transient, managed, detached, removed.

</details>

**Q22. Vì sao "composition over inheritance"? Cho ví dụ thực tế.**
<details><summary>Đáp án</summary>

Vì kế thừa làm class con phụ thuộc vào chi tiết cài đặt nội bộ của class cha, phá vỡ encapsulation; composition chỉ phụ thuộc vào API public.

Giải thích: ví dụ `CountingSet extends HashSet` đếm gấp đôi vì `addAll` của cha gọi `add` đã bị override (Phần 1.2). Class cha thêm method mới ở phiên bản sau cũng có thể "lách" qua kiểm tra của class con: ví dụ `Hashtable`/`Vector` được bổ sung method khi gia nhập Collections Framework, và class con nào override để kiểm tra điều kiện sẽ bị bỏ qua ở method mới. Composition (wrapper chứa object và forward lời gọi) không gặp vấn đề này. Spring cũng theo hướng này: proxy/decorator bọc bean để thêm `@Transactional`.

Kế thừa vẫn phù hợp khi thực sự là quan hệ "is-a" và class cha được **thiết kế để kế thừa** (có tài liệu về việc method nào gọi method nào), hoặc cả hai nằm cùng package/module do cùng một đội kiểm soát.

**Điểm cộng**: gọi tên fragile base class problem và Decorator pattern; nhắc Effective Java Item 18 và 19.

</details>

**Q23. Lambda khác anonymous class ở những điểm nào (cả ngữ nghĩa và runtime)?**
<details><summary>Đáp án</summary>

Khác ở ý nghĩa của `this`, ở cách cài đặt lúc runtime, ở việc giữ tham chiếu outer, và ở phạm vi áp dụng.

Giải thích:
- **`this`**: trong lambda là object bao ngoài; trong anonymous class là chính object anonymous.
- **State và phạm vi**: lambda không có field riêng và chỉ dùng cho functional interface; anonymous class có thể có field, implement interface nhiều method hoặc kế thừa abstract class.
- **Runtime**: anonymous class compile thành file `Outer$1.class`, mỗi lần chạy `new` tạo một object mới. Lambda dùng `invokedynamic` + `LambdaMetafactory` sinh class lúc runtime ở lần chạy đầu; lambda **không capture** gì thường được tái sử dụng một instance duy nhất (đây là chi tiết cài đặt, không phải đặc tả).
- **Tham chiếu outer**: lambda chỉ giữ tham chiếu tới object outer nếu dùng tới member của nó, nên ít nguy cơ leak hơn.
- **Shadowing**: lambda không được khai báo biến trùng tên với biến local bao ngoài; anonymous class thì được (vì nó có scope riêng).

**Điểm cộng**: biết rằng lambda capture biến effectively final theo giá trị, và giải thích vì sao.

</details>

**Q24. Tại sao `static final` constant khi đổi giá trị có thể không có hiệu lực ở module khác?**
<details><summary>Đáp án</summary>

Vì `static final` kiểu primitive/String khởi tạo bằng biểu thức hằng là **compile-time constant**, và compiler **chép thẳng giá trị** vào bytecode của class sử dụng nó.

Giải thích: nếu bạn chỉ build lại jar chứa hằng số mà không build lại jar phía dùng, phía dùng vẫn mang giá trị cũ trong bytecode của nó. Ngoài ra, truy cập hằng số loại này **không kích hoạt class initialization**, nên static block của class chứa hằng không chạy. Giải pháp: nếu giá trị có thể đổi, cung cấp qua method getter hoặc khởi tạo bằng biểu thức không phải hằng (ví dụ `static final int X = Integer.parseInt("5")`).

**Điểm cộng**: so sánh với `const` (bị inline) vs `static readonly` (không bị inline) trong C#, đúng cùng một vấn đề.

</details>

**Q25. Giải thích vì sao array covariant còn generic thì invariant, và hệ quả.**
<details><summary>Đáp án</summary>

Array **covariant** (`String[]` là kiểu con của `Object[]`) nên lỗi ghi sai kiểu chỉ bị phát hiện lúc runtime bằng `ArrayStoreException`. Generic **invariant** (`List<String>` không phải kiểu con của `List<Object>`) nên lỗi bị chặn ngay lúc compile.

Giải thích: array được **reified**, tức là lúc runtime mỗi array biết kiểu phần tử của nó, nên JVM kiểm tra được mỗi lần ghi. Generic bị xóa kiểu (type erasure), runtime không biết `T` là gì, nên Java buộc phải chặn từ lúc compile bằng cách làm generic invariant.

```java
Object[] arr = new String[1]; // hợp lệ vì array covariant
arr[0] = 1;                   // compile OK, runtime ném ArrayStoreException
```

Hệ quả: Effective Java Item 28 khuyên dùng `List` thay array, và bạn không tạo được generic array `new T[]`. Xem file 03.

**Điểm cộng**: nhắc wildcard `List<? extends Object>` là cách "có kiểm soát" để đạt tính covariant cho generic (PECS).

</details>

**Q26. Bạn sẽ làm gì để một class value object vừa immutable vừa tiện tạo bản sửa đổi?**
<details><summary>Đáp án</summary>

Dùng record hoặc final class, kèm method `withX(...)` trả về bản mới; dùng Builder khi có nhiều field tùy chọn.

Giải thích các kỹ thuật:
- Record + method `withX(...)`, hoặc Lombok `@With` / `@Builder(toBuilder = true)`.
- Builder cho trường hợp nhiều field tùy chọn.
- Validate trong compact constructor hoặc trong `build()` để object luôn hợp lệ.
- Thành phần collection dùng `List.copyOf`.
- Cân nhắc static factory có cache cho các giá trị phổ biến (như `BigDecimal.ZERO`).

**Điểm cộng**: liên hệ value object trong DDD; so sánh với biểu thức `with` của record C#.

</details>

**Q27. `clone()` có vấn đề gì? Thay thế bằng gì?**
<details><summary>Đáp án</summary>

`clone()` có thiết kế lỗi: `Cloneable` là marker interface không có method `clone`, hành vi dựa vào "phép màu" của `Object.clone()`, chỉ copy nông và bỏ qua constructor. Thay bằng copy constructor hoặc static factory.

Giải thích: `clone()` nằm trong `Object` và là `protected`; `Cloneable` chỉ là cờ báo hiệu cho `Object.clone()` được phép chạy. `Object.clone()` copy từng field (shallow copy) mà không gọi constructor, nên không tương thích với field `final` cần deep copy, và còn bắt xử lý `CloneNotSupportedException` là checked exception. Thay thế: copy constructor (`new ArrayList<>(other)`) hoặc static factory `copyOf`. Ngoại lệ: `clone()` của array thì dùng tốt (`arr.clone()`).

**Điểm cộng**: nhắc Effective Java Item 13.

</details>

**Q28. Khi nào một class nên là final?**
<details><summary>Đáp án</summary>

Khi class không được thiết kế để kế thừa: value class, immutable class, utility class (kèm constructor private). `final` giúp bảo vệ invariant và bảo mật.

Giải thích: Effective Java Item 19 nói hoặc thiết kế cẩn thận để kế thừa (có tài liệu), hoặc cấm kế thừa. Nhưng trong hệ sinh thái Spring có một đánh đổi: class `final` không tạo được CGLIB proxy (vì CGLIB tạo class con), nên `@Transactional`, `@Async`, `@Configuration` (với `proxyBeanMethods`) trên class final sẽ lỗi hoặc không hoạt động; JPA entity final cản Hibernate tạo lazy proxy.

**Điểm cộng**: nhắc Kotlin (class mặc định final) dùng với Spring phải bật plugin `all-open` chính vì lý do này.

</details>

---

## Bẫy thường gặp & câu hỏi follow-up

1. **So sánh String bằng `==`.**
   - (a) Sai hay gặp: viết `if (status == "DONE")` theo thói quen C#, và nói "`==` so sánh nội dung chuỗi".
   - (b) Vì sao sai: `==` trên object so sánh reference; nó chỉ "tình cờ" đúng khi cả hai là literal trong String pool.
   - (c) Đúng: dùng `equals` hoặc `Objects.equals`. Follow-up "vậy tại sao `"a" == "a"` lại true?" thì giải thích String pool và compile-time constant.

2. **"Java pass object by reference".**
   - (a) Sai hay gặp: "primitive truyền theo giá trị, object truyền theo tham chiếu".
   - (b) Vì sao sai: Java copy giá trị reference; gán lại tham số không ảnh hưởng người gọi.
   - (c) Đúng: "Java luôn pass-by-value, với object thì giá trị là reference". Follow-up "vậy viết hàm swap hai object được không?" thì trả lời không, và đó chính là bằng chứng.

3. **Cho rằng `final List` là immutable.**
   - (a) Sai hay gặp: "khai báo `final` rồi thì list không đổi được".
   - (b) Vì sao sai: `final` chỉ chốt biến không trỏ sang object khác; nội dung list vẫn `add` được.
   - (c) Đúng: muốn nội dung bất biến thì dùng `List.of`/`List.copyOf`.

4. **`Arrays.asList` là immutable?**
   - (a) Sai hay gặp: "đó là list bất biến" hoặc "đó là ArrayList bình thường".
   - (b) Vì sao sai: nó là list **kích thước cố định** bọc quanh mảng gốc: `add`/`remove` ném `UnsupportedOperationException`, nhưng `set()` vẫn được và ghi xuyên xuống mảng gốc.
   - (c) Đúng: nói rõ "fixed-size, write-through", muốn list sửa được thì `new ArrayList<>(Arrays.asList(...))`, muốn bất biến thì `List.of`.

5. **Integer cache.**
   - (a) Sai hay gặp: "`Integer` so sánh bằng `==` được vì Java tự unbox".
   - (b) Vì sao sai: hai `Integer` so sánh bằng `==` là so reference, chỉ đúng trong -128..127.
   - (c) Đúng: dùng `equals`. Follow-up "có chỉnh được khoảng cache không?" thì `-XX:AutoBoxCacheMax` chỉ áp dụng cho `Integer` và chỉ tăng giới hạn trên.

6. **`Objects.hash` trong hot path.**
   - (a) Sai hay gặp: dùng `Objects.hash(...)` mọi nơi vì "chuẩn".
   - (b) Vì sao sai: mỗi lần gọi tạo một mảng varargs và boxing các primitive, tốn ở chỗ gọi hàng triệu lần.
   - (c) Đúng: bình thường dùng được; ở hot path tự tính `31 * x + y`. Biết điều này là dấu hiệu senior.

7. **Interface có constructor/state không?**
   - (a) Sai hay gặp: "Java 8 có default method nên interface giờ như abstract class".
   - (b) Vì sao sai: interface vẫn không có instance field và constructor.
   - (c) Đúng: "Không. Default method chỉ làm việc qua các abstract method khác", đó cũng là câu trả lời cho follow-up "default method dùng state ở đâu?".

8. **Record có setter không? Có kế thừa không?**
   - (a) Sai hay gặp: "record giống Lombok `@Data`".
   - (b) Vì sao sai: record không có setter, là final, không extends được class khác.
   - (c) Đúng: record bất biến (nông), implement interface được, giống `@Value` của Lombok hơn là `@Data`.

9. **Enum `values()` trong vòng lặp nóng.**
   - (a) Sai hay gặp: gọi `Status.values()` mỗi lần cần tra.
   - (b) Vì sao sai: `values()` trả **mảng mới** mỗi lần gọi, gây cấp phát liên tục.
   - (c) Đúng: cache vào một `static final` field hoặc dùng map tra cứu dựng sẵn.

10. **Static method trong interface có được kế thừa?**
    - (a) Sai hay gặp: "có, giống static method của class".
    - (b) Vì sao sai: static method của interface chỉ gọi được qua tên interface; còn static method của class thì gọi được qua class con.
    - (c) Đúng: "Không, phải gọi `InterfaceName.method()`".

11. **Ternary unboxing NPE.**
    - (a) Sai hay gặp: nghĩ `Integer r = flag ? integerNull : 0;` chỉ gán `null`.
    - (b) Vì sao sai: một nhánh là `int` nên kiểu cả biểu thức là `int`, nhánh `null` bị unbox và NPE.
    - (c) Đúng: giải thích quy tắc kiểu của toán tử ba ngôi, sửa bằng cách cho hai nhánh cùng kiểu `Integer`.

12. **`finally` có luôn chạy?**
    - (a) Sai hay gặp: "luôn luôn chạy".
    - (b) Vì sao sai: không chạy nếu `System.exit()`, JVM crash, hoặc thread bị kill; và `return` trong `finally` nuốt mất exception.
    - (c) Đúng: nêu các ngoại lệ và cảnh báo về `return` trong `finally` (xem file 03).

13. **`hashCode` của String có thể bằng 0.**
    - (a) Sai hay gặp: "String cache hashCode nên không bao giờ tính lại".
    - (b) Vì sao chưa đủ: trước đây nếu hash thực sự là 0 thì cache dùng giá trị 0 làm "chưa tính", nên chuỗi có hash 0 bị tính lại mỗi lần.
    - (c) Đúng: Java 13+ thêm field `hashIsZero` để phân biệt. Đây là câu hỏi chi tiết dành cho người thích đào sâu.

14. **Gọi overridable method trong constructor.**
    - (a) Sai hay gặp: gọi `init()` trong constructor của class cha cho tiện.
    - (b) Vì sao sai: method của class con chạy khi field của class con chưa được khởi tạo; với framework tạo proxy (Hibernate, Spring) còn khó lường hơn.
    - (c) Đúng: không gọi method overridable trong constructor (Effective Java Item 19), dùng method `final`/`private` hoặc static factory.

15. **Lombok `@EqualsAndHashCode` trên class kế thừa.**
    - (a) Sai hay gặp: thêm `@EqualsAndHashCode` vào class con và tin là đã so sánh đủ.
    - (b) Vì sao sai: mặc định `callSuper = false`, nên field của class cha bị bỏ qua.
    - (c) Đúng: cân nhắc `callSuper = true`, hoặc tốt hơn là tránh kế thừa ở các class value.

---

## Bài tập thực hành

1. **String pool**: viết chương trình in kết quả của 10 phép so sánh `==` giữa literal, `new String`, nối chuỗi lúc runtime, nối chuỗi với biến `final`, và `intern()`. Đoán trước kết quả rồi chạy để kiểm chứng, giải thích từng dòng bằng lời.
2. **equals/hashCode**: tạo class `Money(BigDecimal amount, Currency currency)`. Viết equals/hashCode đúng (chú ý `BigDecimal.equals` coi `2.0` khác `2.00`, cân nhắc dùng `compareTo` hoặc `stripTrailingZeros()`). Viết unit test kiểm tra contract (có thể dùng thư viện EqualsVerifier).
3. **Composition**: viết `InstrumentedSet<E>` dùng composition (forwarding) để đếm số phần tử đã thêm; so sánh với phiên bản kế thừa `HashSet` và chứng minh bản kế thừa đếm sai với `addAll`.
4. **Sealed + record**: mô hình hóa `PaymentResult` gồm `Success(String txId)`, `Failed(String reason)`, `Pending(Instant until)` bằng sealed interface + record; viết hàm switch pattern matching không có `default`. Thêm một subtype mới và quan sát lỗi compile.
5. **Enum strategy**: cài đặt enum `DiscountPolicy` với abstract method `apply(BigDecimal)`, thêm `fromCode(String)` dùng map tĩnh; so sánh với cách dùng `switch` thông thường.
6. **Immutable class**: viết `Schedule` chứa `List<LocalDate>`; viết test chứng minh người gọi không thể sửa nội dung từ bên ngoài (cả qua tham số constructor lẫn giá trị trả về).

---

## Tài liệu tham khảo

- The Java Language Specification & JVM Specification: https://docs.oracle.com/javase/specs/
- Java SE 21 API Documentation: https://docs.oracle.com/en/java/javase/21/docs/api/
- Dev.java – Learn Java (Oracle): https://dev.java/learn/
- OpenJDK JEP Index (JEP 254, 280, 395, 409, 421...): https://openjdk.org/jeps/0
- Joshua Bloch – *Effective Java*, 3rd Edition (Addison-Wesley, 2018)
- Cay S. Horstmann – *Core Java*, Volume I – Fundamentals (bản mới nhất)
- Brian Goetz et al. – *Java Concurrency in Practice* (phần về immutability, safe publication)
