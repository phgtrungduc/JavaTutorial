# 11.1. SOLID, Design Patterns & Clean Code

> Mức độ ưu tiên: ⭐⭐⭐ (gần như phỏng vấn nào cũng hỏi) — Thời gian ôn đề xuất: 6–8 giờ

## Mục lục

- [Checklist kiến thức cần nắm](#checklist-kiến-thức-cần-nắm)
- [Phần 1: SOLID với ví dụ Java](#phần-1-solid-với-ví-dụ-java)
- [Phần 2: DRY, KISS, YAGNI, Composition over Inheritance](#phần-2-dry-kiss-yagni-composition-over-inheritance)
- [Phần 3: Creational patterns](#phần-3-creational-patterns)
- [Phần 4: Structural patterns](#phần-4-structural-patterns)
- [Phần 5: Behavioral patterns](#phần-5-behavioral-patterns)
- [Phần 6: Design patterns trong Spring Framework](#phần-6-design-patterns-trong-spring-framework)
- [Phần 7: Layered, Clean & Hexagonal Architecture](#phần-7-layered-clean--hexagonal-architecture)
- [Phần 8: DDD tactical patterns](#phần-8-ddd-tactical-patterns)
- [Phần 9: Anti-patterns](#phần-9-anti-patterns)
- [Phần 10: Clean code & code review checklist](#phần-10-clean-code--code-review-checklist)
- [Góc nhìn từ .NET](#góc-nhìn-từ-net)
- [Câu hỏi phỏng vấn thường gặp](#câu-hỏi-phỏng-vấn-thường-gặp)
- [Bẫy thường gặp & câu hỏi follow-up](#bẫy-thường-gặp--câu-hỏi-follow-up)
- [Bài tập thực hành](#bài-tập-thực-hành)
- [Tài liệu tham khảo](#tài-liệu-tham-khảo)

## Checklist kiến thức cần nắm

- [ ] Phát biểu được cả 5 nguyên tắc SOLID bằng lời của mình, và với mỗi nguyên tắc đưa ra được một ví dụ vi phạm cùng cách sửa.
- [ ] Phân biệt rõ ba khái niệm hay bị trộn lẫn: Dependency Inversion Principle (nguyên tắc), Inversion of Control (nguyên lý) và Dependency Injection (kỹ thuật).
- [ ] Giải thích được vì sao `Square extends Rectangle` vi phạm LSP, và nói được LSP theo ngôn ngữ "hợp đồng" (precondition, postcondition, invariant).
- [ ] Hiểu DRY nói về tri thức chứ không phải về đoạn text giống nhau, và biết khi nào gộp code trùng lại gây hại (sai abstraction).
- [ ] Giải thích được vì sao nên ưu tiên composition hơn inheritance, minh họa bằng ví dụ `InstrumentedHashSet` (fragile base class).
- [ ] Viết được 5 cách cài đặt Singleton (eager, lazy synchronized, double-checked locking với `volatile`, holder idiom, enum) và biết cách "phá" singleton bằng reflection, serialization, clone.
- [ ] Phân biệt Simple Factory, Factory Method và Abstract Factory.
- [ ] Viết được Builder theo Effective Java Item 2 và biết khi nào dùng Lombok `@Builder` hay record.
- [ ] Giải thích và cài đặt được Strategy, Observer, Template Method, Chain of Responsibility, Command.
- [ ] Phân biệt Decorator, Proxy và Adapter dựa trên **mục đích**, không phải cấu trúc code.
- [ ] Chỉ ra được các pattern Spring dùng bên trong và giải thích được cơ chế: Proxy (AOP, `@Transactional`), Template Method (`JdbcTemplate`), Factory (`BeanFactory`, `FactoryBean`), Observer (`ApplicationEvent`), Strategy, Chain of Responsibility (Security filter chain), Adapter (`HandlerAdapter`), Front Controller (`DispatcherServlet`), Singleton scope.
- [ ] Mô tả được layered architecture trong Spring và quy tắc phụ thuộc giữa các tầng.
- [ ] Mô tả được Clean Architecture / Hexagonal (ports & adapters) và vẽ được cấu trúc package cụ thể cho một module Spring Boot.
- [ ] Giải thích được các khối DDD tactical: entity, value object, aggregate (root, invariant, ranh giới transaction), repository, domain service, domain event.
- [ ] Nhận diện được các anti-pattern phổ biến: anemic domain model, God class, service locator, golden hammer...
- [ ] Trình bày được một code review checklist ở mức senior, theo thứ tự ưu tiên rủi ro.

---

## Phần 1: SOLID với ví dụ Java

SOLID là năm nguyên tắc thiết kế hướng đối tượng do Robert C. Martin ("Uncle Bob") tổng hợp. Mục tiêu chung của cả năm là **giúp code dễ thay đổi**: khi yêu cầu nghiệp vụ đổi, bạn chỉ phải sửa ít chỗ, và sửa chỗ này không làm hỏng chỗ khác. Interviewer thường không hỏi định nghĩa suông mà yêu cầu "cho ví dụ vi phạm và cách sửa", nên phần này đi theo đúng mạch đó.

### 1.1. S — Single Responsibility Principle

**Bài toán.** Xét class `Employee` sau:

```java
// Một class nhưng có 3 nhóm người khác nhau muốn sửa nó
public class Employee {
    public BigDecimal calculatePay() { /* ... */ return BigDecimal.ZERO; } // phòng nhân sự (HR) quyết định
    public String reportHours()      { /* ... */ return ""; }               // phòng kế toán quyết định
    public void save()               { /* JDBC ... */ }                     // DBA / team hạ tầng quyết định
}
```

Nhìn qua thì hợp lý: mọi thứ liên quan tới nhân viên nằm chung một chỗ. Nhưng hãy tưởng tượng điều gì xảy ra theo thời gian:
- HR đổi công thức tính lương làm thêm giờ. Bạn sửa `calculatePay()`.
- Cùng tuần đó, kế toán muốn đổi định dạng báo cáo giờ làm. Một dev khác sửa `reportHours()`.
- Hai người cùng sửa một file, dễ conflict. Tệ hơn, nếu `calculatePay()` và `reportHours()` dùng chung một method nội bộ (ví dụ `regularHours()`), thì sửa cho HR có thể làm sai báo cáo của kế toán mà không ai nhận ra.

**Ý tưởng.** Uncle Bob phát biểu: *"A class should have only one reason to change"*, tức một class chỉ nên có **một lý do để thay đổi**. Về sau ông diễn đạt rõ hơn: một module chỉ nên chịu trách nhiệm trước **một actor**. **Actor** ở đây là một nhóm người hoặc một bên liên quan có quyền yêu cầu thay đổi (HR, kế toán, DBA). Nếu hai actor khác nhau cùng có thể yêu cầu sửa một class, class đó đang gánh hai trách nhiệm.

**Cách sửa.** Tách theo actor:

```java
public record Employee(String id, String name, BigDecimal hourlyRate) {}  // chỉ là dữ liệu

public class PayCalculator {               // actor: HR / payroll
    public BigDecimal calculate(Employee e, int hours) {
        return e.hourlyRate().multiply(BigDecimal.valueOf(hours));
    }
}

public class HourReporter { /* actor: kế toán */ }

public interface EmployeeRepository {      // actor: persistence (lưu trữ)
    void save(Employee e);
}
```

Giờ HR muốn đổi công thức thì chỉ đụng `PayCalculator`; kế toán đổi báo cáo thì chỉ đụng `HourReporter`. Hai thay đổi không giẫm chân nhau.

**Trong dự án Spring thật**, dấu hiệu vi phạm SRP rõ nhất là một `OrderService` dài 2000 dòng chứa cả validate, tính giá, gửi email, gọi cổng thanh toán, xuất PDF hóa đơn. Cách sửa là tách ra `PricingService`, `OrderNotifier`, `InvoiceGenerator`, hoặc đẩy bớt logic nghiệp vụ vào chính domain model (xem Phần 8).

> ⚠️ SRP **không** có nghĩa là "mỗi class chỉ có một method". Tách quá mức sẽ sinh ra hàng trăm class vụn vặt, đọc một luồng nghiệp vụ phải nhảy qua mười file. Thước đo đúng là "có bao nhiêu nhóm lý do khác nhau khiến class này phải sửa", không phải "class này có bao nhiêu method".

### 1.2. O — Open/Closed Principle

**Bài toán.** Bạn có service tính chiết khấu theo loại khách hàng:

```java
public class DiscountService {
    public BigDecimal discount(String customerType, BigDecimal amount) {
        // Mỗi khi có loại khách mới (GOLD, STUDENT...) lại phải mở method này ra sửa
        return switch (customerType) {
            case "VIP"     -> amount.multiply(new BigDecimal("0.20"));
            case "REGULAR" -> amount.multiply(new BigDecimal("0.05"));
            default        -> BigDecimal.ZERO;
        };
    }
}
```

Mỗi lần marketing nghĩ ra loại khách mới, bạn phải sửa method này. Method này đã được test, đang chạy ổn trên production; mỗi lần sửa là một lần có rủi ro làm hỏng các nhánh cũ (gọi là **rủi ro hồi quy**, regression). Và nếu logic `switch` này bị lặp ở nhiều chỗ, bạn phải nhớ sửa tất cả.

**Ý tưởng.** Open/Closed nghĩa là module nên **mở để mở rộng** (thêm được hành vi mới) nhưng **đóng để sửa đổi** (không phải sửa code cũ đã ổn định). Nói đơn giản: thêm tính năng bằng cách **thêm code mới**, không phải sửa code cũ.

**Cách sửa: Strategy + Spring DI.** Mỗi loại khách là một class riêng cùng implement một interface:

```java
public interface DiscountPolicy {
    String customerType();                     // loại khách mà policy này phụ trách
    BigDecimal discount(BigDecimal amount);
}

@Component
class VipDiscount implements DiscountPolicy {
    public String customerType() { return "VIP"; }
    public BigDecimal discount(BigDecimal a) { return a.multiply(new BigDecimal("0.20")); }
}

@Component
class RegularDiscount implements DiscountPolicy {
    public String customerType() { return "REGULAR"; }
    public BigDecimal discount(BigDecimal a) { return a.multiply(new BigDecimal("0.05")); }
}

@Service
class DiscountService {
    private final Map<String, DiscountPolicy> policies;

    // Spring tự tìm MỌI bean implement DiscountPolicy và inject thành List
    DiscountService(List<DiscountPolicy> list) {
        this.policies = list.stream()
                .collect(Collectors.toMap(DiscountPolicy::customerType, Function.identity()));
    }

    BigDecimal discount(String type, BigDecimal amount) {
        return Optional.ofNullable(policies.get(type))
                .map(p -> p.discount(amount))
                .orElse(BigDecimal.ZERO);          // loại không biết thì không chiết khấu
    }
}
```

Cơ chế từng bước:
1. Khi khởi động, Spring quét thấy `VipDiscount` và `RegularDiscount` đều là bean kiểu `DiscountPolicy`.
2. Constructor của `DiscountService` khai báo tham số `List<DiscountPolicy>`, nên Spring gom tất cả bean đó thành một list và truyền vào.
3. Constructor chuyển list thành `Map` theo `customerType()`, để tra cứu nhanh.
4. Khi marketing thêm loại `STUDENT`, bạn chỉ cần **viết thêm** class `StudentDiscount` có `@Component`. `DiscountService` không phải sửa một dòng nào.

> 💡 **Liên hệ .NET**: kỹ thuật này giống hệt việc inject `IEnumerable<IDiscountPolicy>` trong `Microsoft.Extensions.DependencyInjection`.

**Cân bằng: không phải lúc nào `switch` cũng xấu.** Từ Java 21, bạn có `sealed interface` kết hợp `switch` pattern matching. Compiler sẽ kiểm tra **exhaustive** (đã xử lý hết mọi trường hợp chưa). Khi tập các loại là **đóng** và hiếm thay đổi, `switch` lại tốt: thêm một *phép toán* mới (một method `switch` mới) thì dễ, còn thêm một *loại* mới thì compiler bắt bạn sửa mọi `switch` liên quan, nên không sót chỗ nào. Ngược lại, kiểu Strategy/OOP thì thêm loại mới dễ, thêm phép toán mới khó (phải thêm method vào interface và mọi class). Hiện tượng "mỗi cách dễ một chiều" này có tên là **expression problem**: OOP dễ thêm loại, functional dễ thêm phép toán. Nói được điểm này trong phỏng vấn sẽ cho thấy bạn không áp dụng nguyên tắc một cách máy móc.

### 1.3. L — Liskov Substitution Principle

**Ý tưởng.** Phát biểu của Barbara Liskov: *đối tượng của class con (subtype) phải thay thế được cho class cha (supertype) mà không làm chương trình chạy sai*. Nói cách khác, bất kỳ code nào đang dùng class cha một cách đúng đắn, khi bạn đưa vào một object class con, vẫn phải đúng.

**Bài toán kinh điển: Rectangle và Square.** Về toán học, hình vuông "là một" hình chữ nhật, nên nhiều người cho `Square` kế thừa `Rectangle`:

```java
class Rectangle {
    protected int width, height;
    void setWidth(int w)  { this.width = w; }
    void setHeight(int h) { this.height = h; }
    int area() { return width * height; }
}

class Square extends Rectangle {
    // Hình vuông phải có width == height, nên đổi một cạnh thì đổi luôn cạnh kia
    @Override void setWidth(int w)  { this.width = w; this.height = w; }
    @Override void setHeight(int h) { this.width = h; this.height = h; }
}

void resize(Rectangle r) {
    r.setWidth(5);
    r.setHeight(4);
    assert r.area() == 20;   // truyền Square vào: width = height = 4, area = 16. Sai!
}
```

Đi từng bước khi gọi `resize(new Square())`:
1. `setWidth(5)` chạy bản override của `Square`, đặt cả width và height bằng 5.
2. `setHeight(4)` lại đặt cả hai bằng 4.
3. `area()` trả về 16, trong khi người viết `resize` hoàn toàn có lý khi kỳ vọng 20.

Người viết `resize` chỉ biết `Rectangle`, và với `Rectangle` thì "đặt width không làm đổi height" là một kỳ vọng hợp lý. `Square` phá vỡ kỳ vọng đó, nên `Square` không thay thế được `Rectangle`. Đó là vi phạm LSP.

**Hình thức hóa theo "hợp đồng" (design by contract).** Cách nói chặt chẽ hơn, nghe rất "senior":
- **Precondition** (điều kiện đầu vào mà method đòi hỏi): class con **không được đòi hỏi nhiều hơn** class cha. Ví dụ class cha chấp nhận mọi số dương, class con chỉ chấp nhận số chẵn, thế là vi phạm.
- **Postcondition** (điều method hứa đảm bảo sau khi chạy): class con **không được hứa ít hơn**. Ví dụ class cha hứa trả về list không null, class con lại có lúc trả null.
- **Invariant** (điều luôn đúng với object): class con phải giữ nguyên các invariant của class cha. `Rectangle` ngầm có invariant "width và height độc lập", `Square` phá nó.
- Class con **không được ném exception mới** mà caller của class cha không lường trước.

**Cách sửa.** Đừng cho `Square` kế thừa một `Rectangle` có thể thay đổi (mutable). Thay vào đó dùng một interface chung và các record bất biến:

```java
sealed interface Shape permits Rect, Sq { int area(); }
record Rect(int width, int height) implements Shape { public int area() { return width * height; } }
record Sq(int side) implements Shape { public int area() { return side * side; } }
```

Không còn setter, nên không còn kỳ vọng nào để phá.

**Ví dụ vi phạm LSP ngay trong JDK** (interviewer rất hay hỏi): `Collections.unmodifiableList()` trả về một `List`, nhưng gọi `add()` trên đó sẽ ném `UnsupportedOperationException`. Code nào nhận `List` và gọi `add()` sẽ chết. Đây là vi phạm có chủ đích: Javadoc của `List` ghi rõ `add` là "optional operation", nên về mặt hợp đồng JDK đã "báo trước". `Arrays.asList().add()` cũng tương tự.

**Khi phỏng vấn, trả lời gọn như sau:** *"LSP nói class con phải thay được class cha mà code dùng class cha vẫn đúng. Theo ngôn ngữ hợp đồng: class con không được đòi precondition chặt hơn, không được hứa postcondition yếu hơn, phải giữ invariant của cha. Ví dụ kinh điển là Square kế thừa Rectangle mutable: setWidth làm đổi luôn height nên phá kỳ vọng của caller. Trong JDK, `unmodifiableList().add()` ném `UnsupportedOperationException` là vi phạm có chủ đích, được Javadoc gọi là optional operation."*

### 1.4. I — Interface Segregation Principle

**Bài toán.** Một interface "béo" gom quá nhiều method:

```java
interface Worker {
    void work();
    void eat();
    void attendMeeting();
}

class Robot implements Worker {
    public void work() {}
    public void eat() { throw new UnsupportedOperationException(); }           // robot không ăn
    public void attendMeeting() { throw new UnsupportedOperationException(); } // robot không họp
}
```

`Robot` bị buộc phải implement những method nó không hề cần, và giải pháp duy nhất là ném exception. Đó là dấu hiệu vi phạm **cả ISP lẫn LSP** (ai gọi `worker.eat()` với một `Robot` sẽ nhận exception bất ngờ). Ngoài ra, khi ai đó thêm method mới vào `Worker`, mọi class implement đều phải sửa theo, kể cả những class không liên quan.

**Ý tưởng.** Interface Segregation: *client không nên bị buộc phụ thuộc vào những method nó không dùng*. Thay vì một interface lớn, hãy chia thành nhiều interface nhỏ theo **vai trò** (gọi là **role interface**).

```java
interface Workable { void work(); }
interface Feedable { void eat(); }

class Human implements Workable, Feedable { public void work() {} public void eat() {} }
class RobotWorker implements Workable { public void work() {} }   // chỉ nhận vai trò nó thật sự có
```

**Ví dụ trong Spring Data.** Spring Data chia repository thành nhiều tầng interface: `Repository` (rỗng, chỉ để đánh dấu), `CrudRepository`, `ListCrudRepository`, `PagingAndSortingRepository`... Nếu bạn muốn một repository **chỉ đọc**, bạn có thể extend thẳng `Repository<T, ID>` rồi tự khai báo đúng những method cần (như `findById`, `findAll`). Nhờ vậy service dùng repository đó không thể vô tình gọi `deleteAll()`, vì method đó không hề tồn tại trên interface.

### 1.5. D — Dependency Inversion Principle

**Bài toán.** Logic nghiệp vụ tự tạo và phụ thuộc trực tiếp vào chi tiết hạ tầng:

```java
class OrderService {
    private final SmtpEmailSender sender = new SmtpEmailSender();  // gắn chặt vào SMTP
}
```

Có ba vấn đề:
1. **Không test được**: unit test `OrderService` sẽ thật sự gửi email qua SMTP, hoặc bạn phải dựng SMTP server giả.
2. **Không đổi được**: muốn chuyển sang gửi qua SendGrid hay SMS, phải sửa `OrderService`, một class nghiệp vụ.
3. **Hướng phụ thuộc sai**: phần quan trọng nhất (nghiệp vụ đặt hàng) lại phụ thuộc vào phần dễ thay đổi nhất (thư viện gửi mail).

**Ý tưởng.** Dependency Inversion có hai vế:
- Module cấp cao (nghiệp vụ) **không** phụ thuộc module cấp thấp (hạ tầng); **cả hai** phụ thuộc vào một abstraction (interface).
- Abstraction không phụ thuộc chi tiết; chi tiết phụ thuộc abstraction.

**Cách sửa:**

```java
// Interface được đặt CÙNG PACKAGE với nghiệp vụ, do nghiệp vụ định nghĩa theo nhu cầu của nó
public interface NotificationPort {
    void orderConfirmed(String orderId, String email);
}

@Service
class OrderService {
    private final NotificationPort notifier;
    OrderService(NotificationPort notifier) { this.notifier = notifier; }   // constructor injection
}

@Component
class SmtpNotificationAdapter implements NotificationPort {   // chi tiết hạ tầng phụ thuộc vào abstraction
    public void orderConfirmed(String orderId, String email) { /* JavaMailSender ... */ }
}
```

**"Inversion" (đảo ngược) nằm ở đâu?** Đây là chỗ nhiều người hiểu lơ mơ. Hãy so sánh hai hướng:
- **Luồng điều khiển** lúc chạy vẫn là: `OrderService` gọi xuống `SmtpNotificationAdapter`.
- **Phụ thuộc mã nguồn** (ai `import` ai) thì ngược lại: `SmtpNotificationAdapter` import `NotificationPort` thuộc package nghiệp vụ. Package nghiệp vụ không import gì từ hạ tầng.

```
Luồng điều khiển (runtime):   OrderService ──gọi──▶ SmtpNotificationAdapter
Phụ thuộc mã nguồn (import):  OrderService ──▶ NotificationPort ◀── SmtpNotificationAdapter
                              (cả hai cùng nằm ở tầng nghiệp vụ)    (tầng hạ tầng)
```

Mũi tên phụ thuộc mã nguồn đi **ngược** chiều với luồng điều khiển, đó là ý nghĩa của chữ "inversion". Mấu chốt là interface phải **thuộc về** tầng nghiệp vụ (đặt cùng package, đặt tên theo ngôn ngữ nghiệp vụ như `NotificationPort`), chứ không phải thuộc về hạ tầng (như `SmtpClient`). Đây chính là nền móng của Hexagonal/Clean Architecture ở Phần 7.

**Phân biệt DIP, IoC và DI (rất hay hỏi).** Ba khái niệm này hay bị dùng lẫn lộn, nhưng ở ba tầng khác nhau:

- **DIP (Dependency Inversion Principle)** là một **nguyên tắc thiết kế**: hãy phụ thuộc vào abstraction, và abstraction thuộc về tầng cấp cao. Nó nói về *hướng của phụ thuộc*.
- **IoC (Inversion of Control)** là một **nguyên lý rộng hơn**: thay vì code của bạn điều khiển luồng chương trình và gọi thư viện, thì framework điều khiển luồng và gọi code của bạn. Câu nói nổi tiếng là "Don't call us, we'll call you" (nguyên tắc Hollywood). Ví dụ: bạn không viết vòng lặp nhận HTTP request, Spring MVC nhận rồi gọi method controller của bạn.
- **DI (Dependency Injection)** là một **kỹ thuật cụ thể** để thực hiện IoC: object không tự `new` dependency, mà dependency được đưa vào từ bên ngoài (qua constructor, setter hoặc field).

> 💡 **Hình dung đời thường**: DIP giống quy định "mọi thiết bị điện trong nhà phải dùng ổ cắm chuẩn" (phụ thuộc vào chuẩn chung, không hàn dây thẳng vào lưới điện). DI là việc thợ điện cắm sẵn thiết bị vào ổ cho bạn, thay vì bạn tự đi nối dây. IoC là cả tòa nhà vận hành theo kiểu "ban quản lý điều phối, cư dân chỉ việc dùng".

| Khái niệm | Bản chất | Ví dụ |
|---|---|---|
| **DIP** | Nguyên tắc thiết kế: phụ thuộc vào abstraction, và abstraction thuộc về tầng cấp cao. | `OrderService` phụ thuộc `NotificationPort` do chính nó định nghĩa. |
| **IoC** | Nguyên lý rộng: framework điều khiển luồng và gọi code của bạn. | Spring MVC nhận request rồi gọi controller của bạn. |
| **DI** | Kỹ thuật thực hiện IoC: dependency được cung cấp từ bên ngoài thay vì tự tạo. | Spring truyền `NotificationPort` vào constructor của `OrderService`. |

> ⚠️ Có thể **dùng DI mà vẫn vi phạm DIP**: nếu constructor của `OrderService` nhận thẳng class cụ thể `SmtpEmailSender`, Spring vẫn inject được (DI vẫn có), nhưng nghiệp vụ vẫn phụ thuộc trực tiếp vào hạ tầng (DIP bị vi phạm).

**Khi phỏng vấn, trả lời gọn như sau:** *"DIP là nguyên tắc: module cấp cao và cấp thấp cùng phụ thuộc vào abstraction, và abstraction thuộc về phía nghiệp vụ, nên mũi tên phụ thuộc mã nguồn ngược với luồng gọi. IoC là nguyên lý framework gọi code của mình thay vì ngược lại. DI là kỹ thuật thực hiện IoC bằng cách đưa dependency từ ngoài vào, thường qua constructor. Ba cái liên quan nhưng khác tầng, và hoàn toàn có thể dùng DI mà vẫn vi phạm DIP nếu inject class cụ thể của hạ tầng."*

---

## Phần 2: DRY, KISS, YAGNI, Composition over Inheritance

Bốn nguyên tắc này ngắn gọn nhưng hay bị hiểu sai theo hướng cực đoan. Interviewer senior thường hỏi "khi nào nguyên tắc này gây hại" để xem bạn có biết cân bằng không.

### 2.1. DRY — Don't Repeat Yourself

**Định nghĩa gốc** trong sách *The Pragmatic Programmer*: *"Every piece of **knowledge** must have a single, unambiguous, authoritative representation within a system"*, nghĩa là mỗi mẩu **tri thức** phải có đúng một nơi biểu diễn rõ ràng, có thẩm quyền. Chữ quan trọng là **tri thức**, không phải **đoạn text**.

**Bài toán: hai đoạn code giống nhau có nên gộp?** Giả sử bạn có:

```java
// Trong CustomerService
if (age < 18) throw new ValidationException("Khách hàng phải đủ 18 tuổi");

// Trong EmployeeService
if (age < 18) throw new ValidationException("Nhân viên phải đủ 18 tuổi");
```

Hai dòng trông giống nhau, nên phản xạ là gộp thành `AgeValidator.requireAdult(age)`. Nhưng đây là **hai tri thức khác nhau**: một là luật bán hàng, một là luật lao động. Năm sau luật lao động đổi thành "đủ 16 tuổi với việc bán thời gian". Nếu đã gộp, bạn phải thêm tham số, cờ `if`, rồi cái hàm chung dần thành một mớ điều kiện. Hai thứ vốn độc lập bị trói vào nhau, đó gọi là **coupling ngẫu nhiên**.

Vài nguyên tắc thực tế:
- Hai đoạn code giống nhau nhưng **thay đổi vì lý do khác nhau** thì **không nên gộp**.
- Câu nổi tiếng của Sandi Metz: *"Duplication is far cheaper than the wrong abstraction"*, tức trùng lặp rẻ hơn nhiều so với một abstraction sai. Abstraction sai rất khó gỡ, còn code trùng thì gộp lúc nào cũng được.
- **Rule of three**: chỉ trừu tượng hóa khi thấy lặp lần thứ ba, lúc đó bạn đã đủ dữ kiện để biết phần nào thật sự chung.
- **Trong microservices**: chia sẻ một thư viện chứa domain model giữa các service sẽ phá vỡ tính tự chủ của service (đổi model thì mọi service phải nâng cấp cùng lúc). Lặp lại DTO giữa các service là chấp nhận được.

### 2.2. KISS — Keep It Simple, Stupid

Chọn **giải pháp đơn giản nhất đáp ứng được yêu cầu**. Độ phức tạp là chi phí phải trả mãi mãi: mỗi người mới vào team phải hiểu nó, mỗi lần debug phải đi qua nó.

Ví dụ vi phạm điển hình:
- Dùng Kafka + CQRS + Event Sourcing cho một trang admin CRUD quản lý 10 user.
- Viết cả một generic framework "để sau này tái sử dụng" cho đúng một use case.

### 2.3. YAGNI — You Aren't Gonna Need It

Đừng xây tính năng hay "khả năng mở rộng" **phòng khi sau này cần**. Chi phí của việc làm trước là có thật: viết thêm code, viết thêm test, bảo trì thêm, và thường là **đoán sai** hướng thay đổi thật sự của nghiệp vụ, nên phần làm trước thành vô dụng hoặc cản đường.

> ⚠️ YAGNI **không áp dụng** cho những thứ rất đắt nếu thêm sau: bảo mật, khả năng quan sát cơ bản (log, metric), thiết kế dữ liệu cốt lõi (khóa chính, kiểu tiền tệ). Những thứ này cần làm đúng ngay từ đầu.

### 2.4. Composition over Inheritance

**Bài toán.** Bạn muốn một `HashSet` có thể đếm "đã có bao nhiêu phần tử từng được thêm vào". Cách nhanh nhất là kế thừa (ví dụ kinh điển từ *Effective Java*, Item 18):

```java
public class InstrumentedHashSet<E> extends HashSet<E> {
    private int addCount = 0;

    @Override public boolean add(E e) {
        addCount++;
        return super.add(e);
    }

    @Override public boolean addAll(Collection<? extends E> c) {
        addCount += c.size();
        return super.addAll(c);   // bên trong, HashSet.addAll lại gọi add() cho từng phần tử!
    }

    public int getAddCount() { return addCount; }
}

var s = new InstrumentedHashSet<String>();
s.addAll(List.of("a", "b", "c"));
System.out.println(s.getAddCount());   // in ra 6, không phải 3
```

Vì sao in ra 6? Đi từng bước:
1. `addAll` của bạn cộng `addCount += 3`.
2. Nó gọi `super.addAll(c)`. Cài đặt của `HashSet.addAll` (thừa kế từ `AbstractCollection`) lặp qua từng phần tử và gọi `add(e)`.
3. Nhưng `add` đã bị bạn override, nên mỗi lần gọi lại cộng thêm 1. Ba phần tử, cộng thêm 3.
4. Tổng là 6.

Lỗi nằm ở chỗ class con phụ thuộc vào **chi tiết cài đặt nội bộ** của class cha (việc `addAll` có gọi `add` hay không), một chi tiết không hề được ghi trong hợp đồng và có thể đổi ở phiên bản JDK sau. Hiện tượng này gọi là **fragile base class problem** (vấn đề lớp cha mong manh): class cha thay đổi nội bộ một chút là class con hỏng. Inheritance là dạng coupling mạnh nhất trong OOP vì nó phá vỡ đóng gói.

**Cách sửa: composition + forwarding.** Thay vì "là một" `HashSet` (is-a), class mới "có một" `Set` bên trong (has-a) và chuyển tiếp lời gọi cho nó:

```java
public class InstrumentedSet<E> implements Set<E> {
    private final Set<E> delegate;          // has-a thay vì is-a
    private int addCount = 0;
    public InstrumentedSet(Set<E> delegate) { this.delegate = delegate; }

    @Override public boolean add(E e) { addCount++; return delegate.add(e); }
    @Override public boolean addAll(Collection<? extends E> c) { addCount += c.size(); return delegate.addAll(c); }
    public int getAddCount() { return addCount; }

    // Chuyển tiếp (forward) các method còn lại cho delegate
    @Override public int size() { return delegate.size(); }
    @Override public boolean isEmpty() { return delegate.isEmpty(); }
    @Override public boolean contains(Object o) { return delegate.contains(o); }
    @Override public Iterator<E> iterator() { return delegate.iterator(); }
    @Override public Object[] toArray() { return delegate.toArray(); }
    @Override public <T> T[] toArray(T[] a) { return delegate.toArray(a); }
    @Override public boolean remove(Object o) { return delegate.remove(o); }
    @Override public boolean containsAll(Collection<?> c) { return delegate.containsAll(c); }
    @Override public boolean retainAll(Collection<?> c) { return delegate.retainAll(c); }
    @Override public boolean removeAll(Collection<?> c) { return delegate.removeAll(c); }
    @Override public void clear() { delegate.clear(); }
}
```

Bây giờ `delegate.addAll(c)` có gọi `delegate.add()` nội bộ hay không cũng không sao, vì đó là `add` của delegate, không phải `add` đã đếm của bạn. Kết quả luôn đúng là 3. Thêm một lợi ích: `InstrumentedSet` bọc được **bất kỳ** `Set` nào (`HashSet`, `TreeSet`...), đổi được lúc runtime, điều mà kế thừa không làm được. Đây chính là dáng dấp của Decorator pattern (Phần 4.2).

**Khi nào kế thừa vẫn hợp lý?**
- Quan hệ "là một" thật sự và ổn định.
- Class cha **được thiết kế để kế thừa**, có tài liệu rõ ràng về việc method nào gọi method nào nội bộ ("self-use"), ví dụ `AbstractList`.
- Template Method trong framework (Phần 5.3).

Effective Java Item 19: *"Design and document for inheritance or else prohibit it"*, tức hoặc thiết kế và viết tài liệu cho việc kế thừa, hoặc cấm hẳn nó. Trong Java, cấm bằng `final`, hoặc giới hạn danh sách class con bằng `sealed`.

> 💡 **Liên hệ .NET**: C# cũng có `sealed` để cấm kế thừa, và Microsoft guideline cũng khuyên đánh `sealed` mặc định cho class không thiết kế để kế thừa. Khác biệt: method C# mặc định **không** virtual (phải ghi `virtual`), còn method Java mặc định **có thể override** (phải ghi `final` để cấm). Vì vậy fragile base class dễ xảy ra hơn trong Java.

**Khi phỏng vấn, trả lời gọn như sau:** *"Kế thừa làm class con phụ thuộc vào chi tiết cài đặt của class cha, nên class cha đổi nội bộ là class con có thể hỏng, gọi là fragile base class. Ví dụ `InstrumentedHashSet` override cả `add` và `addAll` sẽ đếm đôi vì `HashSet.addAll` gọi lại `add`. Composition, tức giữ một object bên trong và chuyển tiếp lời gọi, tránh được chuyện đó, lại thay đổi được lúc runtime. Kế thừa chỉ nên dùng khi quan hệ is-a thật sự và class cha được thiết kế để kế thừa; còn lại nên đánh `final` hoặc `sealed`."*

---

## Phần 3: Creational patterns

**Design pattern** là những lời giải đã được kiểm chứng cho các bài toán thiết kế lặp đi lặp lại. Cuốn sách kinh điển *Design Patterns* của "Gang of Four" (GoF: Gamma, Helm, Johnson, Vlissides) chia chúng thành ba nhóm:
- **Creational** (khởi tạo): cách tạo object.
- **Structural** (cấu trúc): cách ghép object lại với nhau.
- **Behavioral** (hành vi): cách object phối hợp và chia trách nhiệm.

Giá trị lớn nhất của pattern không phải là code mẫu, mà là **từ vựng chung**: khi bạn nói "chỗ này dùng Strategy", cả team hiểu ngay cấu trúc và ý đồ.

### 3.1. Singleton — các cách cài đặt

**Bài toán.** Có những thứ trong ứng dụng chỉ nên có **đúng một instance**: một registry cấu hình, một connection pool, một cache dùng chung. Nếu ai cũng `new` được, bạn có thể vô tình có hai pool riêng, mỗi pool giữ 50 connection, và DB bị quá tải. Singleton đảm bảo một class chỉ có một instance và cung cấp một điểm truy cập toàn cục tới nó.

Ý tưởng chung của mọi cách cài đặt: **constructor để `private`** (không ai bên ngoài `new` được), và class tự giữ instance duy nhất trong một field `static`. Khác biệt nằm ở chỗ **tạo instance lúc nào** và **làm sao an toàn khi nhiều thread cùng gọi**. Interviewer rất hay bắt viết tại chỗ, nên bạn cần thuộc cả 5 cách.

**Cách 1: Eager initialization (khởi tạo sớm)**

```java
public final class EagerSingleton {
    private static final EagerSingleton INSTANCE = new EagerSingleton();  // tạo ngay khi class được khởi tạo
    private EagerSingleton() {}
    public static EagerSingleton getInstance() { return INSTANCE; }
}
```

Cách này **thread-safe** nhờ cơ chế khởi tạo class của JVM: đặc tả ngôn ngữ (JLS) đảm bảo quá trình khởi tạo một class (chạy các static initializer) được JVM đồng bộ hóa, chỉ một thread làm, các thread khác chờ. Tên là "eager" nhưng thực ra nó cũng "lazy" ở mức class: JVM chỉ khởi tạo class khi class được dùng lần đầu (ví dụ lần đầu gọi `getInstance()`), không phải ngay lúc ứng dụng khởi động. Nhược điểm: nếu class có thêm static method khác và bạn gọi method đó trước, instance cũng bị tạo theo dù chưa cần.

**Cách 2: Lazy synchronized**

```java
public final class LazySingleton {
    private static LazySingleton instance;
    private LazySingleton() {}
    public static synchronized LazySingleton getInstance() {   // mọi lời gọi đều phải lấy lock
        if (instance == null) instance = new LazySingleton();
        return instance;
    }
}
```

Đúng và lazy thật sự, nhưng **mỗi lần gọi `getInstance()` đều phải lấy lock**, kể cả khi instance đã được tạo từ lâu. Với code gọi rất nhiều lần, đây là chi phí thừa.

**Cách 3: Double-checked locking (DCL) — bắt buộc có `volatile`**

Ý tưởng: chỉ lấy lock khi instance còn `null`. Kiểm tra hai lần: lần một không lock (nhanh), lần hai trong lock (an toàn).

```java
public final class DclSingleton {
    // volatile là BẮT BUỘC, giải thích ngay bên dưới
    private static volatile DclSingleton instance;
    private DclSingleton() {}

    public static DclSingleton getInstance() {
        DclSingleton local = instance;          // đọc biến volatile một lần (tối ưu nhỏ)
        if (local == null) {                    // lần kiểm tra 1: không lock
            synchronized (DclSingleton.class) {
                local = instance;
                if (local == null) {            // lần kiểm tra 2: trong lock
                    instance = local = new DclSingleton();
                }
            }
        }
        return local;
    }
}
```

**Vì sao thiếu `volatile` là sai?** Đây là câu follow-up gần như chắc chắn. Dòng `instance = new DclSingleton()` trông như một bước, nhưng thực chất gồm ba bước:
1. Cấp phát vùng nhớ cho object.
2. Chạy constructor để khởi tạo các field.
3. Gán địa chỉ vùng nhớ vào biến `instance`.

JIT compiler và CPU được phép **sắp xếp lại thứ tự** (reorder) các bước này miễn là kết quả trong *cùng một thread* không đổi. Chúng có thể làm bước 3 trước bước 2. Khi đó:
- Thread A đang ở giữa: `instance` đã khác `null` nhưng constructor chưa chạy xong.
- Thread B đến, kiểm tra lần 1 (không lock), thấy `instance != null`, trả về luôn và dùng một object **chưa khởi tạo xong**, field có thể còn giá trị mặc định.

`volatile` thiết lập quan hệ **happens-before** giữa lần ghi và lần đọc biến đó: mọi thứ thread A làm trước khi ghi `instance` (bao gồm chạy constructor) đảm bảo được thread B nhìn thấy khi B đọc `instance`. Nhờ vậy việc reorder nguy hiểm kia bị cấm.

> ⚠️ DCL chỉ đúng **từ Java 5** trở đi. JSR-133 (Java 5) mới sửa Java Memory Model để `volatile` có ngữ nghĩa đủ mạnh như trên. Trước đó, DCL bị hỏng kể cả khi có `volatile`.

**Cách 4: Initialization-on-demand holder (Bill Pugh)** — lazy, thread-safe, không cần lock

```java
public final class HolderSingleton {
    private HolderSingleton() {}

    private static final class Holder {
        static final HolderSingleton INSTANCE = new HolderSingleton(); // chỉ chạy khi Holder được truy cập lần đầu
    }

    public static HolderSingleton getInstance() { return Holder.INSTANCE; }
}
```

Cơ chế: JVM chỉ khởi tạo class lồng `Holder` khi có ai truy cập `Holder.INSTANCE`, tức lần đầu gọi `getInstance()`. Việc khởi tạo class lại được JVM đồng bộ hóa sẵn (như Cách 1). Vậy bạn có được cả lazy lẫn thread-safe mà không phải viết `synchronized` hay `volatile` nào. Đây là cách gọn và hiệu quả nhất nếu cần lazy.

**Cách 5: Enum singleton** — Effective Java Item 3 khuyến nghị

```java
public enum ConfigRegistry {
    INSTANCE;
    private final Map<String, String> values = new ConcurrentHashMap<>();
    public String get(String key) { return values.get(key); }
    public void put(String key, String value) { values.put(key, value); }
}
// dùng: ConfigRegistry.INSTANCE.get("x");
```

Ưu điểm của enum:
- **Chống reflection**: nếu ai đó cố tạo instance bằng `Constructor.newInstance()`, JVM ném `IllegalArgumentException("Cannot reflectively create enum objects")`.
- **Chống serialization tạo bản sao**: JVM serialize enum chỉ bằng **tên** hằng, và khi deserialize thì trả về đúng hằng đã có sẵn, không tạo object mới.
- Thread-safe, ngắn gọn.

Nhược điểm: không lazy (tạo khi enum được khởi tạo), và không kế thừa được class khác (vẫn implement interface được).

**Cách "phá" singleton thường (không phải enum) và cách chống.** Interviewer thường hỏi tiếp câu này sau khi bạn viết xong.

| Cách tấn công | Cách chống |
|---|---|
| Dùng reflection gọi constructor private (`setAccessible(true)` rồi `newInstance()`). | Cho constructor ném exception nếu `INSTANCE != null` (không chống tuyệt đối được), hoặc chuyển sang enum. |
| Serialize rồi deserialize, quá trình deserialize tạo ra object mới. | Thêm method `private Object readResolve() { return INSTANCE; }` để thay object mới bằng instance cũ, hoặc dùng enum. |
| Gọi `clone()`. | Không implement `Cloneable`, hoặc override `clone()` để ném exception. |
| Ứng dụng có nhiều ClassLoader. | Không chống được: mỗi ClassLoader nạp class riêng nên có instance riêng. Singleton thực chất là "một instance trên mỗi classloader". |

**Singleton pattern khác Spring singleton scope.** Đây là điểm dev hay nói sai:
- GoF Singleton: **một instance trên mỗi ClassLoader** (thực tế thường là một trên JVM), giữ trong field static.
- Spring singleton scope: **một instance trên mỗi `ApplicationContext`, theo từng bean definition**. Bạn hoàn toàn có thể khai báo hai bean khác tên cùng class (ví dụ hai `DataSource` cho hai database), mỗi bean là một instance.

Trong ứng dụng Spring, nên ưu tiên bean singleton thay vì GoF Singleton tĩnh. GoF Singleton thực chất là **biến toàn cục** (global state): code gọi `ConfigRegistry.INSTANCE` ở khắp nơi, không mock được khi test. Bean Spring thì được container quản lý vòng đời, được inject qua constructor, test thì thay bằng mock dễ dàng.

> 💡 **Liên hệ .NET**: Spring singleton scope tương ứng `services.AddSingleton<T>()`. Còn GoF singleton trong C# thường viết bằng `static readonly` hoặc `Lazy<T>` (tương đương holder idiom).

**Khi phỏng vấn, trả lời gọn như sau:** *"Cách tôi hay dùng nhất là holder idiom vì vừa lazy vừa thread-safe nhờ cơ chế khởi tạo class của JVM, không cần lock. Nếu cần chống reflection và serialization thì dùng enum như Effective Java khuyên. Double-checked locking bắt buộc có `volatile`, vì không có nó thread khác có thể thấy reference khác null trỏ tới object chưa chạy xong constructor do reorder. Còn trong ứng dụng Spring, tôi dùng bean singleton scope thay vì tự viết, vì nó inject và mock được."*

### 3.2. Factory

**Bài toán.** Code thanh toán của bạn cần tạo processor tùy theo phương thức thanh toán:

```java
PaymentProcessor p;
if (method == CARD) p = new CardProcessor();
else if (method == WALLET) p = new WalletProcessor();
else p = new CodProcessor();
```

Nếu đoạn `if/else` này nằm rải rác ở năm chỗ, thêm phương thức mới phải sửa năm chỗ. Hơn nữa code gọi bị phụ thuộc vào mọi class cụ thể. Nhóm pattern Factory giải quyết việc này bằng cách **gom logic "tạo cái gì" vào một chỗ**. Có ba biến thể hay bị nhầm, cộng thêm một kỹ thuật liên quan.

**Simple Factory** (không phải pattern GoF chính thức, nhưng dùng nhiều nhất): một method, thường là static, chọn class cần tạo.

```java
public final class PaymentProcessorFactory {
    public static PaymentProcessor of(PaymentMethod m) {
        return switch (m) {          // switch trên enum: compiler kiểm tra đủ mọi giá trị
            case CARD   -> new CardProcessor();
            case WALLET -> new WalletProcessor();
            case COD    -> new CodProcessor();
        };
    }
}
```

**Static factory method** (Effective Java Item 1): dùng một method static có tên thay cho constructor. Bạn gặp hằng ngày: `List.of()`, `Optional.of()`, `LocalDate.of()`, `Integer.valueOf()`. Lợi ích so với constructor:
- **Có tên** mô tả ý nghĩa (`Optional.empty()` rõ hơn `new Optional()`).
- **Không nhất thiết tạo object mới**: `Integer.valueOf()` trả về object có sẵn trong cache cho các giá trị từ -128 tới 127.
- **Có thể trả về subtype**: `List.of()` trả về các class nội bộ khác nhau tùy số phần tử, người gọi chỉ thấy `List`.

**Factory Method (GoF)**: class cha định nghĩa một method trừu tượng để tạo object, còn **class con quyết định** tạo class cụ thể nào. Điểm mấu chốt: dựa trên **kế thừa**.

```java
abstract class NotificationService {
    // Khung xử lý dùng factory method, không biết channel cụ thể là gì
    public void notify(String user, String msg) {
        Channel channel = createChannel();     // factory method
        channel.send(user, msg);
    }
    protected abstract Channel createChannel();
}

class SmsNotificationService extends NotificationService {
    protected Channel createChannel() { return new SmsChannel(); }   // class con chọn SMS
}
```

**Abstract Factory**: một interface có **nhiều** method tạo object, dùng để tạo ra **một họ** các object liên quan, và đảm bảo chúng **tương thích với nhau**. Điểm mấu chốt: dựa trên **composition** (bạn inject một factory object).

```java
interface UiFactory {               // một "họ" sản phẩm: button và checkbox cùng theme
    Button createButton();
    Checkbox createCheckbox();
}
class DarkThemeFactory implements UiFactory {
    public Button createButton()     { return new DarkButton(); }
    public Checkbox createCheckbox() { return new DarkCheckbox(); }
}
class LightThemeFactory implements UiFactory {
    public Button createButton()     { return new LightButton(); }
    public Checkbox createCheckbox() { return new LightCheckbox(); }
}
```

Nếu code nhận một `UiFactory`, mọi button và checkbox nó tạo ra chắc chắn cùng theme. Không thể lỡ tay ghép `DarkButton` với `LightCheckbox`.

Ví dụ trong JDK/Java EE: `DocumentBuilderFactory`, `javax.xml.transform.TransformerFactory`. JDBC cũng là một ví dụ tinh tế: một `Connection` của driver PostgreSQL tạo ra họ `Statement`, `PreparedStatement` của chính driver đó, đảm bảo chúng tương thích với nhau.

| | Factory Method | Abstract Factory |
|---|---|---|
| Tạo ra gì | Một loại sản phẩm. | Một họ sản phẩm liên quan, đảm bảo tương thích. |
| Cơ chế | Kế thừa: class con override method tạo. | Composition: inject một object factory vào nơi cần dùng. |

### 3.3. Builder

**Bài toán.** Một class có nhiều tham số, phần lớn là tùy chọn:

```java
// "Telescoping constructor": mỗi tổ hợp tham số một constructor
new HttpRequestSpec("https://...", "POST", null, 2000, true, false, null);  // tham số thứ 5 là gì nhỉ?
```

Đọc dòng trên, không ai biết `true, false` nghĩa là gì, và truyền nhầm thứ tự hai tham số cùng kiểu thì compiler không bắt được. Cách thứ hai là dùng constructor rỗng rồi gọi setter (kiểu JavaBean), nhưng như thế object bị **mutable** và có những khoảnh khắc ở trạng thái **không nhất quán** (đã có url nhưng chưa có method), đồng thời không thể validate tổng thể.

**Ý tưởng.** Builder là một object trung gian thu thập tham số từng bước qua các method có tên rõ ràng, rồi mới tạo object cuối cùng (bất biến) trong một lần gọi `build()`, tại đó validate toàn bộ.

```java
public final class HttpRequestSpec {
    private final String url;             // bắt buộc
    private final String method;
    private final Duration timeout;
    private final Map<String, String> headers;

    private HttpRequestSpec(Builder b) {   // constructor private: chỉ Builder gọi được
        this.url = b.url;
        this.method = b.method;
        this.timeout = b.timeout;
        this.headers = Map.copyOf(b.headers);    // bản sao bất biến, Builder đổi sau cũng không ảnh hưởng
    }

    public static Builder builder(String url) { return new Builder(url); }   // tham số bắt buộc đi vào đây

    public static final class Builder {
        private final String url;
        private String method = "GET";                      // giá trị mặc định
        private Duration timeout = Duration.ofSeconds(5);
        private final Map<String, String> headers = new HashMap<>();

        private Builder(String url) { this.url = Objects.requireNonNull(url); }
        public Builder method(String m)              { this.method = m; return this; }   // trả về this để gọi nối tiếp
        public Builder timeout(Duration t)           { this.timeout = t; return this; }
        public Builder header(String k, String v)    { headers.put(k, v); return this; }

        public HttpRequestSpec build() {
            // validate invariant một lần tại build(), không phải rải ở từng setter
            if (timeout.isNegative()) throw new IllegalStateException("timeout âm");
            return new HttpRequestSpec(this);
        }
    }
}

var req = HttpRequestSpec.builder("https://api.example.com")
        .method("POST").header("X-Trace", "1").timeout(Duration.ofSeconds(2)).build();
```

Đọc dòng cuối, ai cũng hiểu từng giá trị là gì. Object `req` bất biến, không bao giờ ở trạng thái "nửa vời".

Ví dụ trong JDK/Spring bạn đã gặp: `StringBuilder`, `HttpClient.newBuilder()`, `Stream.builder()`, `UriComponentsBuilder`, `ResponseEntity.ok().header(...).body(...)`, `RestClient.builder()`, `MockMvcRequestBuilders`. Lombok `@Builder` sinh code Builder tự động. **Record** có canonical constructor gọn gàng, nhưng không thay thế được Builder khi có nhiều tham số tùy chọn (record vẫn bắt truyền đủ mọi thành phần theo thứ tự).

### 3.4. Prototype (ngắn)

Prototype tạo object mới bằng cách **sao chép** một object có sẵn. Trong Java, cơ chế `Cloneable`/`clone()` bị coi là thiết kế kém (Effective Java Item 13: `Cloneable` không có method `clone()`, `Object.clone()` là protected, sao chép nông dễ gây lỗi). Thay vào đó nên dùng **copy constructor** (`new Order(otherOrder)`) hoặc **copy factory** (`Order.copyOf(other)`).

> ⚠️ Spring có **prototype scope** (mỗi lần lấy bean là một instance mới), nhưng đó **không phải** cùng khái niệm với GoF Prototype. Prototype scope không sao chép gì cả, chỉ tạo mới.

---

## Phần 4: Structural patterns

### 4.1. Adapter

**Bài toán.** Hệ thống của bạn có interface thanh toán nội bộ, dùng tiền dạng `BigDecimal`. Bạn cần tích hợp một SDK bên thứ ba có API hoàn toàn khác (nhận số tiền tính bằng cent kiểu `long`, trả về object riêng) và bạn không sửa được SDK đó. Nếu để code nghiệp vụ gọi thẳng SDK, khắp nơi sẽ đầy logic đổi đơn vị, và mai đổi nhà cung cấp là phải sửa toàn bộ.

**Ý tưởng.** Adapter là một lớp "phiên dịch": nó implement interface mà client mong đợi, và bên trong chuyển lời gọi sang API của class cần tích hợp.

```java
// Interface nội bộ của hệ thống
public interface PaymentGateway {
    PaymentResult charge(String orderId, BigDecimal amount);
}

// SDK bên thứ ba có API khác (không sửa được)
class StripeLikeClient {
    StripeCharge createCharge(long amountInCents, String currency, String reference) { return null; }
}

// Adapter: implement interface nội bộ, bên trong gọi SDK
@Component
class StripePaymentAdapter implements PaymentGateway {
    private final StripeLikeClient client;
    StripePaymentAdapter(StripeLikeClient client) { this.client = client; }

    @Override
    public PaymentResult charge(String orderId, BigDecimal amount) {
        long cents = amount.movePointRight(2).longValueExact();      // đổi đơn vị: 12.50 -> 1250
        StripeCharge c = client.createCharge(cents, "USD", orderId);
        return PaymentResult.from(c);                                // đổi model của SDK sang model nội bộ
    }
}
```

> 💡 **Hình dung đời thường**: Adapter giống **cục chuyển đổi ổ cắm** khi đi du lịch: laptop của bạn (client) có phích cắm kiểu Việt Nam, ổ điện ở Anh (SDK) kiểu khác, cục chuyển đổi đứng giữa để hai bên khớp nhau mà không ai phải thay đổi.

Ví dụ trong JDK: `Arrays.asList()` (biến mảng thành `List`), `InputStreamReader` (biến stream byte thành stream ký tự). Trong Spring: `HandlerAdapter`, giúp `DispatcherServlet` gọi được mọi loại handler (method `@RequestMapping`, `HttpRequestHandler`...) qua một interface chung; `HandlerInterceptorAdapter` (nay đã deprecated). Trong Hexagonal architecture (Phần 7), mọi "adapter" đúng nghĩa là Adapter pattern.

### 4.2. Decorator

**Bài toán.** Bạn có một `DataSource` ghi dữ liệu ra file. Giờ cần thêm nén, thêm mã hóa, và có lúc cần cả hai. Nếu dùng kế thừa, bạn sẽ phải tạo `CompressedFileDataSource`, `EncryptedFileDataSource`, `CompressedEncryptedFileDataSource`... Số class bùng nổ theo cấp số nhân với mỗi tính năng mới.

**Ý tưởng.** Decorator thêm hành vi cho một object **lúc runtime** bằng cách **bọc** nó trong một object khác **cùng interface**. Vì cùng interface nên có thể bọc nhiều lớp chồng lên nhau, mỗi lớp thêm một trách nhiệm.

```java
public interface DataSource {
    void write(String data);
    String read();
}

class FileDataSource implements DataSource { /* ghi file thật */
    public void write(String d) {} public String read() { return ""; }
}

abstract class DataSourceDecorator implements DataSource {
    protected final DataSource wrappee;               // object bị bọc
    DataSourceDecorator(DataSource w) { this.wrappee = w; }
}

class EncryptionDecorator extends DataSourceDecorator {
    EncryptionDecorator(DataSource w) { super(w); }
    public void write(String d) { wrappee.write(encrypt(d)); }   // thêm việc mã hóa rồi chuyển tiếp
    public String read() { return decrypt(wrappee.read()); }
    private String encrypt(String s) { return s; } private String decrypt(String s) { return s; }
}

class CompressionDecorator extends DataSourceDecorator {
    CompressionDecorator(DataSource w) { super(w); }
    public void write(String d) { wrappee.write(compress(d)); }
    public String read() { return decompress(wrappee.read()); }
    private String compress(String s) { return s; } private String decompress(String s) { return s; }
}

// Xếp chồng: khi write, dữ liệu được mã hóa trước, rồi nén, rồi ghi file
DataSource ds = new EncryptionDecorator(new CompressionDecorator(new FileDataSource()));
```

Luồng khi gọi `ds.write("abc")`:
1. `EncryptionDecorator.write` mã hóa "abc", gọi `wrappee.write(...)`, mà `wrappee` là `CompressionDecorator`.
2. `CompressionDecorator.write` nén dữ liệu đã mã hóa, gọi tiếp `FileDataSource.write`.
3. `FileDataSource` ghi ra file.

Hai tính năng, ba class, ghép theo bất kỳ thứ tự nào bạn muốn.

> 💡 **Hình dung đời thường**: Decorator giống **gói quà nhiều lớp**: món quà vẫn là món quà, bạn bọc thêm giấy, rồi thêm hộp, rồi thêm nơ. Mỗi lớp thêm một thứ, và lớp nào cũng "trông như một gói quà".

Ví dụ trong JDK: cả thư viện `java.io` là Decorator, `new BufferedReader(new InputStreamReader(new FileInputStream(f)))`; `Collections.synchronizedList()`, `Collections.unmodifiableList()`. Trong Spring: `TransactionAwareDataSourceProxy`, `BeanPostProcessor` bọc bean, `ServerHttpRequestDecorator` trong WebFlux, `ContentCachingRequestWrapper`.

### 4.3. Proxy

**Ý tưởng.** Proxy là một object **đại diện** cho object thật và **kiểm soát truy cập** tới nó. Proxy có cùng interface với object thật (giống Decorator), nhưng **mục đích khác**. Các loại proxy theo mục đích:
- **Virtual proxy**: trì hoãn việc tạo/nạp object đắt cho tới khi thật sự cần. Ví dụ: lazy loading của Hibernate trả về proxy của entity, chỉ query DB khi bạn gọi getter.
- **Protection proxy**: kiểm tra quyền trước khi cho gọi. Ví dụ: `@PreAuthorize`.
- **Remote proxy**: đại diện cho object nằm ở máy khác, gọi method thì thực chất là gửi request qua mạng. Ví dụ: Feign client, RMI stub.
- **Smart proxy**: thêm logic quanh lời gọi như transaction, cache, log.

Java có sẵn cơ chế **dynamic proxy** để tạo proxy lúc runtime mà không phải viết class proxy bằng tay:

```java
public interface AccountService { void transfer(String from, String to, long amount); }

public class TimingProxyDemo {
    @SuppressWarnings("unchecked")
    static <T> T timed(T target, Class<T> iface) {
        // JDK dynamic proxy: chỉ proxy được INTERFACE
        return (T) Proxy.newProxyInstance(
                iface.getClassLoader(),
                new Class<?>[]{iface},
                (proxy, method, args) -> {                         // InvocationHandler: chạy cho MỌI lời gọi
                    long start = System.nanoTime();
                    try {
                        return method.invoke(target, args);        // gọi object thật
                    } finally {
                        System.out.printf("%s mất %d µs%n", method.getName(), (System.nanoTime() - start) / 1000);
                    }
                });
    }
}
// AccountService svc = timed(new AccountServiceImpl(), AccountService.class);
// svc.transfer("A", "B", 100);  // in ra: "transfer mất 42 µs" (số tùy máy)
```

Spring AOP dùng hai loại proxy:
- **JDK dynamic proxy**: khi bean implement interface và cấu hình cho phép. Proxy implement cùng interface.
- **CGLIB**: tạo một **class con** của class bean lúc runtime và override các method.

Spring Boot mặc định `spring.aop.proxy-target-class=true`, tức **dùng CGLIB kể cả khi bean có interface**. Hệ quả của CGLIB: không proxy được class `final` hay method `final`, và method `private` không bị chặn (class con không override được chúng). Chi tiết xem file `04-spring-core/02-aop-proxy-transaction.md`.

**Decorator vs Proxy vs Adapter.** Ba pattern này đều "bọc" một object khác, nên rất hay bị hỏi để phân biệt. Cách phân biệt đúng là theo **mục đích**:
- **Adapter** đổi interface: client cần interface A, class có interface B, adapter nối hai bên. Mục đích là **tương thích**.
- **Decorator** giữ nguyên interface và **thêm trách nhiệm**, có thể xếp chồng nhiều lớp. Client thường chủ động bọc và biết mình đang bọc gì.
- **Proxy** giữ nguyên interface và **kiểm soát truy cập** (lazy, quyền, remote, transaction). Thường do framework tạo ra, client không biết mình đang cầm proxy.

| Pattern | Interface | Mục đích | Ai tạo/quản lý |
|---|---|---|---|
| Adapter | Đổi sang một interface khác. | Làm cho hai bên không khớp nhau trở nên tương thích. | Client chủ động bọc. |
| Decorator | Giữ nguyên interface. | Thêm trách nhiệm, có thể xếp chồng nhiều lớp. | Client chủ động bọc, thường biết rõ các lớp bọc. |
| Proxy | Giữ nguyên interface. | Kiểm soát truy cập: lazy, phân quyền, remote, transaction. | Thường do framework tạo, client không biết mình đang dùng proxy. |

Về cấu trúc code, Decorator và Proxy gần như giống hệt nhau; khác nhau ở **ý định**.

**Khi phỏng vấn, trả lời gọn như sau:** *"Cả ba đều bọc một object khác, nhưng khác mục đích. Adapter đổi interface để hai bên tương thích, ví dụ `InputStreamReader`. Decorator giữ interface và thêm trách nhiệm, xếp chồng được, như `BufferedReader` bọc `FileReader`. Proxy cũng giữ interface nhưng để kiểm soát truy cập: lazy loading của Hibernate, transaction của Spring; thường framework tạo và client không biết. Decorator với Proxy cấu trúc gần như giống nhau, khác ở ý định."*

### 4.4. Facade (ngắn)

**Facade** cung cấp một interface đơn giản đứng trước một hệ thống con phức tạp. Thay vì client phải tự gọi năm class theo đúng thứ tự, nó gọi một method của facade. Ví dụ: `JdbcTemplate` cũng đóng vai trò facade cho JDBC API (ẩn việc mở connection, tạo statement, đóng tài nguyên); một `CheckoutFacade` gọi lần lượt inventory, pricing, payment. Trong modular monolith, public API của mỗi module thường là một facade.

### 4.5. Composite (ngắn)

**Composite** cho phép xử lý một cây object và một object đơn lẻ theo **cùng một cách**: một nhóm cũng implement cùng interface với phần tử, và khi được gọi thì chuyển lời gọi cho từng phần tử con. Ví dụ trong Spring: `CompositeCacheManager` (gom nhiều cache manager, tìm lần lượt), `CompositePropertySource`, `HandlerMethodArgumentResolverComposite`.

---

## Phần 5: Behavioral patterns

### 5.1. Strategy

**Bài toán.** Phí vận chuyển tính khác nhau theo phương thức giao hàng: tiêu chuẩn, hỏa tốc, sau này có thể thêm giao trong ngày. Nếu viết bằng `if/else` trong một method, method đó phình dần và phải sửa mỗi lần thêm phương thức (vi phạm OCP như Phần 1.2).

**Ý tưởng.** Strategy đóng gói **mỗi thuật toán vào một object riêng**, các object này cùng implement một interface nên **thay thế được cho nhau**. Code dùng thuật toán chỉ biết interface, không biết thuật toán cụ thể. Trong Java hiện đại, interface đó thường là một **functional interface** (interface có đúng một method trừu tượng), nên mỗi strategy có thể viết gọn bằng lambda.

```java
// Strategy là functional interface
@FunctionalInterface
interface ShippingFeeStrategy {
    BigDecimal fee(BigDecimal weightKg);
}

enum ShippingMethod {
    STANDARD(w -> new BigDecimal("2.5").multiply(w)),                       // 2.5 mỗi kg
    EXPRESS(w -> new BigDecimal("5.0").multiply(w).add(BigDecimal.TEN));    // 5 mỗi kg + 10 phí cố định

    private final ShippingFeeStrategy strategy;
    ShippingMethod(ShippingFeeStrategy s) { this.strategy = s; }
    public BigDecimal fee(BigDecimal w) { return strategy.fee(w); }
}

// ShippingMethod.EXPRESS.fee(new BigDecimal("2"))  ->  20.0  (5.0 * 2 + 10)

// JDK: Comparator chính là Strategy, "thuật toán so sánh" được truyền vào sort
list.sort(Comparator.comparing(Order::createdAt).reversed());
```

Ví dụ trong Spring: `ResourceLoader`, `PlatformTransactionManager` (cùng interface, có bản cho JPA, JDBC, JTA), `PasswordEncoder` (BCrypt, Argon2...), `HandlerMethodArgumentResolver`. Khi bạn inject `Map<String, Strategy>` hoặc chọn bean theo `@Qualifier`, bạn đang dùng Strategy với Spring làm nơi đăng ký.

**Strategy khác State thế nào?** Cấu trúc giống hệt nhau (một interface, nhiều implementation). Khác ở **ai chọn**: với Strategy, **client** chọn thuật toán từ bên ngoài; với State, **chính object** tự chuyển sang trạng thái khác khi trạng thái nội bộ thay đổi (đơn hàng chuyển từ "chờ thanh toán" sang "đã thanh toán" và hành vi đổi theo).

### 5.2. Observer

**Bài toán.** Khi một đơn hàng được đặt, cần: gửi email xác nhận, ghi audit, cộng điểm thưởng, báo cho kho. Nếu `OrderService.place()` gọi trực tiếp cả bốn service, nó phụ thuộc vào cả bốn, và mỗi khi thêm một việc phải xử lý sau khi đặt hàng thì lại sửa `OrderService`.

**Ý tưởng.** Observer: một **subject** (bên phát) thông báo cho nhiều **observer** (bên nghe) khi có sự kiện xảy ra. Subject không biết có bao nhiêu observer hay chúng làm gì; observer tự đăng ký hoặc hủy đăng ký.

Spring có sẵn Observer ở mức framework qua `ApplicationEvent`:

```java
// Event là một POJO bất kỳ (từ Spring 4.2), không cần extends ApplicationEvent
public record OrderPlacedEvent(String orderId, String email) {}

@Service
class OrderService {
    private final ApplicationEventPublisher publisher;
    OrderService(ApplicationEventPublisher publisher) { this.publisher = publisher; }

    @Transactional
    public void place(String orderId, String email) {
        // ... lưu order
        publisher.publishEvent(new OrderPlacedEvent(orderId, email));  // OrderService không biết ai đang nghe
    }
}

@Component
class EmailListener {
    // Chỉ chạy SAU khi transaction commit thành công, nên không gửi email cho đơn bị rollback
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void on(OrderPlacedEvent e) { /* gửi email */ }
}

@Component
class AuditListener {
    @EventListener                      // chạy đồng bộ, cùng thread, cùng transaction với publisher
    @Order(1)
    public void on(OrderPlacedEvent e) { /* ghi audit */ }
}
```

Luồng khi gọi `orderService.place(...)`:
1. Proxy transaction mở transaction, rồi gọi `place()` thật.
2. `publishEvent` được gọi. Spring tìm mọi listener của `OrderPlacedEvent`.
3. `AuditListener` (`@EventListener`) chạy **ngay lập tức**, trong cùng thread và cùng transaction.
4. `EmailListener` (`@TransactionalEventListener`) **chưa chạy**; Spring ghi nhớ nó lại để chạy sau.
5. `place()` kết thúc, transaction commit.
6. Lúc này Spring mới gọi `EmailListener`. Nếu transaction rollback, `EmailListener` không bao giờ chạy.

Những điểm hay bị hỏi:
- `@EventListener` mặc định **đồng bộ**: nếu listener ném exception, exception lan ngược lên publisher và có thể làm **rollback transaction** của publisher. Nhiều người tưởng listener độc lập, hóa ra không. Muốn chạy bất đồng bộ thì thêm `@Async` (cần `@EnableAsync`), hoặc cấu hình `ApplicationEventMulticaster` với một executor.
- `@TransactionalEventListener` **không chạy nếu không có transaction đang hoạt động** lúc publish, trừ khi đặt `fallbackExecution = true`.
- Event trong process **không bền**: nếu ứng dụng crash sau commit nhưng trước khi listener chạy, event mất. Nếu cần đảm bảo, dùng Outbox pattern hoặc Spring Modulith (lưu event vào DB cùng transaction).
- Trong JDK, `java.util.Observer` đã **deprecated từ Java 9**. Thay bằng `PropertyChangeListener`, `Flow` (Reactive Streams, Java 9), hoặc tự cài đặt.

> 💡 **Liên hệ .NET**: `event`/delegate của C# là Observer ở mức ngôn ngữ. Ở mức ứng dụng, MediatR notifications (`INotification` + nhiều `INotificationHandler`) tương đương Spring `ApplicationEvent` + `@EventListener`.

### 5.3. Template Method

**Bài toán.** Bạn có nhiều loại import file (CSV khách hàng, CSV sản phẩm, file đơn hàng). Mọi loại đều theo cùng một khung: đọc file, parse từng dòng, validate, lưu, trả báo cáo. Chỉ có bước parse và lưu là khác nhau. Copy khung này cho mỗi loại thì vi phạm DRY, và khi muốn thêm bước (ví dụ ghi log) phải sửa mọi bản copy.

**Ý tưởng.** Template Method: class cha định nghĩa **khung thuật toán** (thứ tự các bước), còn các bước cụ thể để class con (hoặc callback) điền vào.

```java
public abstract class DataImporter {
    // final: không cho class con đổi KHUNG, chỉ được điền các bước
    public final ImportReport importFile(Path file) {
        List<String> lines = read(file);
        List<Record> records = lines.stream().map(this::parse).toList();
        validate(records);
        save(records);
        return new ImportReport(records.size());
    }
    protected List<String> read(Path f) {             // bước có sẵn cài đặt mặc định
        try { return Files.readAllLines(f); } catch (IOException e) { throw new UncheckedIOException(e); }
    }
    protected abstract Record parse(String line);   // bước bắt buộc class con phải viết
    protected void validate(List<Record> r) {}       // "hook": bước tùy chọn, mặc định không làm gì
    protected abstract void save(List<Record> r);
}
```

**Spring dùng biến thể dựa trên callback** (composition thay vì kế thừa): `JdbcTemplate`, `TransactionTemplate`, `RestTemplate`, `JmsTemplate`, `KafkaTemplate`, `RedisTemplate`. Bạn không kế thừa `JdbcTemplate`; thay vào đó bạn **truyền phần thay đổi dưới dạng lambda**. Template lo toàn bộ phần lặp lại: lấy và trả connection, xử lý exception, dịch `SQLException` (checked) sang `DataAccessException` (unchecked), đóng tài nguyên.

```java
List<Customer> list = jdbcTemplate.query(
        "SELECT id, name FROM customer WHERE status = ?",
        (rs, rowNum) -> new Customer(rs.getLong("id"), rs.getString("name")),   // RowMapper callback: phần duy nhất bạn viết
        "ACTIVE");

// TransactionTemplate: quản lý transaction bằng code
Long id = transactionTemplate.execute(status -> {
    Long newId = repo.save(entity).getId();
    if (somethingWrong) status.setRollbackOnly();     // đánh dấu rollback thay vì ném exception
    return newId;
});
```

`AbstractController`, `HttpServlet.service()` (gọi xuống `doGet()`/`doPost()` do bạn override) cũng là Template Method dạng kế thừa.

> 💡 **Liên hệ .NET**: `JdbcTemplate` + `RowMapper` có ý tưởng gần với Dapper: bạn viết SQL, thư viện lo connection và mapping.

### 5.4. Chain of Responsibility

**Bài toán.** Trước khi chấp nhận một đơn hàng, cần qua nhiều bước kiểm tra: còn hàng không, có dấu hiệu gian lận không, khách có vượt hạn mức không. Danh sách bước thay đổi theo thời gian và thứ tự cũng quan trọng (kiểm tra rẻ chạy trước).

**Ý tưởng.** Chain of Responsibility: request đi qua một **chuỗi handler**; mỗi handler có thể xử lý, chặn lại, và/hoặc **chuyển tiếp** cho handler tiếp theo. Bên gửi không biết chuỗi có bao nhiêu mắt xích.

```java
public interface OrderValidator {
    void validate(Order order, ValidatorChain chain);
}

public final class ValidatorChain {
    private final List<OrderValidator> validators;
    private int index = 0;
    public ValidatorChain(List<OrderValidator> v) { this.validators = v; }
    public void next(Order order) {
        if (index < validators.size()) validators.get(index++).validate(order, this);   // gọi mắt xích kế tiếp
    }
}

@Component @Order(1)          // @Order quyết định thứ tự khi Spring inject List<OrderValidator>
class StockValidator implements OrderValidator {
    public void validate(Order o, ValidatorChain chain) {
        if (!o.inStock()) throw new IllegalStateException("Hết hàng");   // chặn: không gọi next
        chain.next(o);                      // hợp lệ: chuyển tiếp
    }
}

@Component @Order(2)
class FraudValidator implements OrderValidator {
    public void validate(Order o, ValidatorChain chain) {
        if (o.suspicious()) throw new IllegalStateException("Nghi gian lận");
        chain.next(o);
    }
}
```

Bạn gặp pattern này hằng ngày trong Java web: Servlet `FilterChain`; **Spring Security `SecurityFilterChain`**, một chuỗi `Filter` như `SecurityContextHolderFilter`, `UsernamePasswordAuthenticationFilter`, `BearerTokenAuthenticationFilter`, `AuthorizationFilter`...; `HandlerInterceptor` của Spring MVC; filter của Spring Cloud Gateway; và chuỗi `MethodInterceptor` trong AOP (`ReflectiveMethodInvocation.proceed()` gọi lần lượt từng interceptor).

> 💡 **Liên hệ .NET**: middleware pipeline của ASP.NET Core (`app.Use(async (ctx, next) => { ...; await next(); })`) chính là Chain of Responsibility. `chain.next(o)` tương đương `await next()`.

### 5.5. Command

**Bài toán.** Ứng dụng ngân hàng cần ghi lại mọi thao tác (nạp, rút) để có thể hoàn tác (undo), ghi log, hoặc thực hiện lại. Nếu thao tác chỉ là một lời gọi method `account.deposit(100)`, nó biến mất ngay sau khi chạy, không có gì để lưu hay hoàn tác.

**Ý tưởng.** Command **đóng gói một yêu cầu thành một object**. Khi yêu cầu là object, bạn có thể xếp nó vào hàng đợi, ghi log, lưu lịch sử để undo, retry, hoặc gửi qua mạng.

```java
public sealed interface Command permits DepositCommand, WithdrawCommand {
    void execute(Account account);
    void undo(Account account);
}
public record DepositCommand(long amount) implements Command {
    public void execute(Account a) { a.deposit(amount); }
    public void undo(Account a)    { a.withdraw(amount); }   // hoàn tác nạp = rút
}
public record WithdrawCommand(long amount) implements Command {
    public void execute(Account a) { a.withdraw(amount); }
    public void undo(Account a)    { a.deposit(amount); }
}

class CommandInvoker {
    private final Deque<Command> history = new ArrayDeque<>();
    void run(Command c, Account a) { c.execute(a); history.push(c); }          // chạy và lưu lịch sử
    void undoLast(Account a) { if (!history.isEmpty()) history.pop().undo(a); } // lấy lệnh cuối ra hoàn tác
}
```

Trong JDK: `Runnable`, `Callable` gửi vào `ExecutorService` chính là command (một "việc cần làm" được đóng gói để thread khác chạy). Ở mức kiến trúc: command trong CQRS, message command trong Saga, command bus (Axon Framework).

### 5.6. Các pattern khác nên biết tên

- **Iterator**: duyệt một tập hợp mà không lộ cấu trúc bên trong. Trong JDK: `Iterator`, `Spliterator`.
- **State**: object đổi hành vi theo trạng thái nội bộ, ví dụ state machine của đơn hàng; có thư viện Spring State Machine.
- **Visitor**: thêm phép toán mới cho một cây class mà không sửa các class đó. Từ Java 21, `sealed` + `switch` pattern matching thay thế Visitor gọn hơn nhiều, nên Visitor ít dùng hơn.
- **Mediator**: một object trung gian điều phối giao tiếp giữa nhiều object, để chúng không gọi trực tiếp nhau. Trong .NET có MediatR; Spring không có thư viện chuẩn tương đương, thường dùng `ApplicationEvent` hoặc gọi service trực tiếp.
- **Null Object**: thay vì trả `null`, trả một object "rỗng" có hành vi vô hại. Ví dụ: `Optional`, `Collections.emptyList()`.

---

## Phần 6: Design patterns trong Spring Framework

Câu hỏi "Spring dùng những design pattern nào?" xuất hiện rất thường xuyên. Câu trả lời yếu là đọc một danh sách tên. Câu trả lời mạnh là chọn vài pattern và **giải thích cơ chế** của chúng trong Spring. Dưới đây là các pattern quan trọng nhất, giải thích trước, bảng tổng hợp sau.

**Proxy** là pattern quan trọng nhất. Mọi annotation "có phép thuật" của Spring (`@Transactional`, `@Cacheable`, `@Async`, `@PreAuthorize`, `@Retryable`) đều hoạt động nhờ Spring bọc bean của bạn trong một proxy. Spring Data repository cũng là proxy: bạn chỉ viết interface, Spring tạo proxy implement nó lúc runtime. Class `@Configuration` cũng được CGLIB proxy để các lời gọi method `@Bean` trả về cùng một bean. Vì dựa trên proxy nên có bẫy self-invocation.

**Factory**: bản thân container (`BeanFactory`, `ApplicationContext`) là một factory khổng lồ tạo ra mọi bean. Method `@Bean` là factory method. `FactoryBean<T>` là interface cho những object phức tạp cần logic tạo riêng, ví dụ `LocalContainerEntityManagerFactoryBean` hay `SqlSessionFactoryBean` của MyBatis. Một chi tiết hay: `getBean("x")` trả về object mà FactoryBean tạo ra, còn muốn lấy chính FactoryBean thì dùng `getBean("&x")`.

**Template Method**: các class `*Template` (`JdbcTemplate`, `TransactionTemplate`, `RestTemplate`...) lo phần lặp lại và nhận phần thay đổi qua callback (Phần 5.3). `AbstractApplicationContext.refresh()` cũng là một template method lớn với nhiều bước con.

**Observer**: `ApplicationEvent`, `@EventListener`, `@TransactionalEventListener` (Phần 5.2).

**Strategy**: `PlatformTransactionManager` có nhiều cài đặt (JPA, JDBC, JTA) mà `TransactionInterceptor` dùng qua cùng một interface; tương tự `Resource`/`ResourceLoader`, `PasswordEncoder`, `ViewResolver`, `HandlerMapping`.

**Chain of Responsibility**: filter chain của Spring Security, `HandlerInterceptor`, chuỗi interceptor của AOP.

**Front Controller**: `DispatcherServlet` là một servlet duy nhất nhận mọi request rồi điều phối tới controller phù hợp.

| Pattern | Ở đâu trong Spring | Giải thích |
|---|---|---|
| **Singleton** | Scope mặc định của bean. | Một instance mỗi container theo bean definition, không phải GoF singleton tĩnh. |
| **Factory** | `BeanFactory`, `ApplicationContext`, `FactoryBean<T>`, method `@Bean`. | Container là factory tạo mọi bean; `FactoryBean` tạo object phức tạp; lấy chính FactoryBean bằng `&beanName`. |
| **Abstract Factory** | Interface `BeanFactory` với nhiều implementation. | Cùng một interface tạo bean, nhiều cách cài đặt container. |
| **Prototype** | `@Scope("prototype")`. | Mỗi lần lấy bean là một instance mới (khác nghĩa với GoF Prototype). |
| **Builder** | `BeanDefinitionBuilder`, `UriComponentsBuilder`, `RestClient.Builder`, builder của `MockMvc`, DSL `HttpSecurity` cho `SecurityFilterChain`. | Tạo object phức tạp từng bước. |
| **Proxy** | Spring AOP (`@Transactional`, `@Cacheable`, `@Async`, `@PreAuthorize`, `@Retryable`), Spring Data repository, `@Configuration` CGLIB proxy, `@Lazy`. | Chặn lời gọi để thêm logic; là nguồn gốc của bẫy self-invocation. |
| **Decorator** | `BeanPostProcessor` bọc bean, `TransactionAwareDataSourceProxy`, `HttpServletRequestWrapper`. | Bọc object để thêm hành vi, giữ nguyên interface. |
| **Template Method** | `JdbcTemplate`, `TransactionTemplate`, `RestTemplate`, `JmsTemplate`, `KafkaTemplate`, `AbstractApplicationContext.refresh()`. | Template lo phần lặp lại, bạn truyền phần thay đổi qua callback. |
| **Observer** | `ApplicationEvent`, `ApplicationListener`, `@EventListener`, `@TransactionalEventListener`. | Phát sự kiện mà không cần biết ai nghe. |
| **Strategy** | `PlatformTransactionManager`, `Resource`/`ResourceLoader`, `PasswordEncoder`, `ViewResolver`, `HandlerMapping`, `InstantiationStrategy`. | Nhiều cài đặt thay thế nhau sau một interface. |
| **Chain of Responsibility** | Filter chain của Spring Security, `HandlerInterceptor`, chuỗi interceptor của AOP. | Request đi qua từng mắt xích, mỗi mắt xích có thể chặn hoặc chuyển tiếp. |
| **Adapter** | `HandlerAdapter` (`RequestMappingHandlerAdapter`), `MessageListenerAdapter`, `AdvisorAdapter` của AOP. | Gọi nhiều loại handler khác nhau qua một interface chung. |
| **Front Controller** | `DispatcherServlet`. | Một servlet nhận mọi request rồi điều phối. |
| **MVC** | Spring MVC. | Tách Model, View, Controller. |
| **Dependency Injection / IoC** | Cốt lõi của container. | Container tạo object và nối dependency cho bạn. |
| **Composite** | `CompositeCacheManager`, `CompositePropertySource`. | Gom nhiều object cùng loại thành một. |

**Khi phỏng vấn, trả lời gọn như sau** (một "câu chuyện" nối nhiều pattern lại với nhau, nghe rất thuyết phục): *"Ví dụ rõ nhất là `@Transactional`. Khi gọi `orderService.place()`, thực ra tôi đang gọi một proxy, đó là Proxy pattern. Proxy chạy một chuỗi interceptor của AOP, đó là Chain of Responsibility, trong đó có `TransactionInterceptor`. Interceptor này dùng `PlatformTransactionManager`, một Strategy có cài đặt cho JPA hay JDBC, để begin transaction, gọi method thật, rồi commit hoặc rollback. Cũng vì dựa trên proxy nên gọi `this.place()` từ trong cùng class sẽ không qua proxy và không có transaction."*

---

## Phần 7: Layered, Clean & Hexagonal Architecture

Các nguyên tắc SOLID áp dụng ở mức class. Phần này nâng lên mức **cả ứng dụng**: chia code thành các vùng nào, và vùng nào được phép phụ thuộc vào vùng nào. Đây là chủ đề senior rất hay hỏi vì nó cho thấy bạn có từng tổ chức một codebase lớn hay chưa.

### 7.1. Layered architecture truyền thống trong Spring

Đây là kiến trúc mà gần như mọi dự án Spring bắt đầu với: chia code thành các **tầng** (layer) xếp chồng, tầng trên chỉ gọi tầng ngay dưới.

```
┌────────────────────────────────────────────────────────┐
│ Presentation  (@RestController, DTO, validation)       │
├────────────────────────────────────────────────────────┤
│ Application/Service (@Service, @Transactional)         │
├────────────────────────────────────────────────────────┤
│ Persistence  (@Repository, JPA entity)                 │
├────────────────────────────────────────────────────────┤
│ Database                                               │
└────────────────────────────────────────────────────────┘
Phụ thuộc: trên → dưới
```

Đọc sơ đồ: request HTTP vào tầng Presentation (controller), controller gọi tầng Service, service gọi tầng Persistence (repository), repository nói chuyện với database. Mỗi tầng chỉ biết tầng ngay dưới nó.

Các quy tắc thực tế cần nắm:
- **Controller mỏng**: nhận request, map sang dữ liệu đầu vào, gọi service, map kết quả sang response. Không chứa logic nghiệp vụ, không gọi repository trực tiếp (trừ trường hợp đọc đơn giản nếu team đã thống nhất chấp nhận).
- **Không trả JPA entity ra API.** Lý do: (1) lộ cấu trúc database ra ngoài, đổi bảng là đổi API; (2) khi Jackson serialize, nó gọi getter của quan hệ lazy sau khi session đã đóng và gây `LazyInitializationException`; (3) quan hệ hai chiều gây vòng lặp JSON vô hạn; (4) nếu nhận entity làm request body thì dính **mass assignment**, tức client gửi thêm field như `role` hay `balance` và Jackson gán luôn vào entity. Hãy dùng DTO/record riêng cho API.
- **`@Transactional` đặt ở tầng service**, vì mỗi method service tương ứng một use case, cũng là một đơn vị công việc cần nguyên tử.
- **Tắt Open Session In View**: `spring.jpa.open-in-view=false`. Spring Boot mặc định bật (`true`) và in cảnh báo lúc khởi động. Khi bật, Hibernate session (và connection DB) được giữ mở suốt request, kể cả lúc render response, khiến pool connection cạn nhanh khi tải cao và che giấu lỗi lazy loading.

**Nhược điểm của layered:** vì tầng nghiệp vụ nằm **trên** và phụ thuộc vào tầng persistence, domain bị kéo theo database: entity mang đầy annotation JPA, logic xoay quanh cấu trúc bảng ("database-driven design"). Theo thời gian, tầng service phình to chứa mọi logic, còn entity chỉ còn getter/setter (anemic, xem Phần 9.1).

**Package by layer vs package by feature.** Đây là quyết định tổ chức thư mục, ảnh hưởng lớn tới khả năng đọc code.

```
Package by layer (khó tìm, mọi thứ public)     Package by feature (khuyến nghị)
com.shop.controller.OrderController             com.shop.order.OrderController
com.shop.controller.ProductController           com.shop.order.OrderService
com.shop.service.OrderService                   com.shop.order.Order
com.shop.repository.OrderRepository             com.shop.order.OrderRepository (package-private)
                                                com.shop.product....
```

Với **package by layer**, mọi thứ liên quan tới đơn hàng nằm rải ở ba thư mục, và vì controller ở package khác service nên mọi class buộc phải `public`. Với **package by feature**, mọi thứ của "order" nằm chung một chỗ; bạn có thể để `OrderRepository` là **package-private** (không có `public`), nên module khác không thể gọi thẳng vào repository của order mà phải đi qua service. Đây là bước đầu tiến tới modular monolith.

### 7.2. Hexagonal Architecture (Ports & Adapters) — Alistair Cockburn

**Bài toán.** Trong layered, nghiệp vụ phụ thuộc database. Hệ quả: muốn unit test logic đặt hàng phải dựng cả JPA; muốn thêm một cách gọi mới vào hệ thống (ngoài REST còn có Kafka consumer, CLI) thì logic dễ bị copy sang từng chỗ. Ta muốn **nghiệp vụ là trung tâm** và không biết gì về công nghệ.

**Ý tưởng.** Hexagonal Architecture (do Alistair Cockburn đề xuất, còn gọi là **Ports & Adapters**) đặt **application core** (domain + use case) ở giữa. Core giao tiếp với thế giới bên ngoài chỉ qua các **port** (interface do core định nghĩa). Công nghệ cụ thể (HTTP, JPA, Kafka, Stripe) nằm ở vòng ngoài dưới dạng **adapter** cắm vào các port.

```
                    Driving (primary) adapters                 Driven (secondary) adapters
                ┌──────────────────────┐               ┌──────────────────────┐
  HTTP ────────▶│ OrderController      │               │ JpaOrderRepository   │──▶ PostgreSQL
  Kafka ───────▶│ OrderEventListener   │               │ KafkaEventPublisher  │──▶ Kafka
  CLI/Test ────▶│                      │               │ StripePaymentAdapter │──▶ Stripe
                └──────────┬───────────┘               └──────────▲───────────┘
                           │ gọi                                   │ implement
                ┌──────────▼───────────────────────────────────────┴───────────┐
                │  Input ports (use case interface)    Output ports (interface)  │
                │  PlaceOrderUseCase                   OrderRepository, PaymentPort │
                │              ┌──────────────────────────┐                      │
                │              │ Domain: Order, Money...  │  ← không phụ thuộc   │
                │              │ (thuần Java, không Spring)│     framework        │
                │              └──────────────────────────┘                      │
                └─────────────────────── Application core ──────────────────────┘
```

Giải thích sơ đồ:
- Bên trái là **driving adapter** (adapter "chủ động", còn gọi primary): những thứ **gọi vào** hệ thống, như REST controller, Kafka listener, CLI, hay chính test. Chúng gọi qua **input port** (còn gọi driving port), là interface use case như `PlaceOrderUseCase`.
- Bên phải là **driven adapter** (adapter "bị động", còn gọi secondary): những thứ hệ thống **cần dùng**, như database, message broker, cổng thanh toán. Core định nghĩa **output port** (driven port) như `OrderRepository`, `PaymentPort`, và adapter bên ngoài **implement** chúng. Đây chính là DIP ở Phần 1.5.
- Ở giữa là domain thuần Java, không import Spring hay JPA.

Lợi ích:
- Core không biết HTTP, JPA, Kafka tồn tại. Thay PostgreSQL bằng MongoDB, hay REST bằng gRPC, chỉ cần viết adapter mới.
- Test core bằng unit test thuần, không cần Spring context, không cần database: thay adapter thật bằng adapter in-memory.

> 💡 **Hình dung đời thường**: core giống một chiếc **laptop**, port là các **cổng USB-C** trên laptop (chuẩn do laptop quy định). Chuột, màn hình, ổ cứng là các adapter: hãng nào cũng được, miễn cắm vừa cổng. Đổi chuột không cần mở laptop ra sửa.

### 7.3. Clean Architecture — Robert C. Martin

Clean Architecture vẽ hệ thống thành các **vòng tròn đồng tâm**, từ trong ra ngoài: **Entities** (luật nghiệp vụ cốt lõi) → **Use Cases** (luật của ứng dụng) → **Interface Adapters** (controller, presenter, gateway) → **Frameworks & Drivers** (web, DB, UI). Quy tắc duy nhất và quan trọng nhất là **Dependency Rule**: phụ thuộc mã nguồn **chỉ được hướng vào trong**. Vòng trong không được biết tên bất cứ thứ gì ở vòng ngoài.

Về bản chất, Clean Architecture, Hexagonal và **Onion Architecture** (Jeffrey Palermo) là cùng một ý tưởng với cách vẽ khác nhau: domain ở trung tâm, hạ tầng ở ngoài, dùng DIP để đảo chiều phụ thuộc. Trong phỏng vấn, bạn có thể nói thẳng điều này.

### 7.4. Cấu trúc package Hexagonal với Spring Boot

Lý thuyết dễ hiểu, nhưng interviewer thường hỏi "cụ thể package của bạn trông thế nào". Đây là một cấu trúc phổ biến cho module `order`:

```
com.shop.order
├── domain/                         // thuần Java: không import org.springframework, jakarta.persistence
│   ├── Order.java                  // aggregate root
│   ├── OrderLine.java
│   ├── Money.java                  // value object
│   └── OrderPlaced.java            // domain event
├── application/
│   ├── port/in/PlaceOrderUseCase.java
│   ├── port/out/OrderRepository.java
│   ├── port/out/PaymentPort.java
│   └── PlaceOrderService.java      // implement use case, @Transactional ở đây
└── adapter/
    ├── in/web/OrderController.java
    ├── in/messaging/PaymentResultListener.java
    ├── out/persistence/OrderJpaEntity.java
    ├── out/persistence/SpringDataOrderRepository.java   // extends JpaRepository<OrderJpaEntity, UUID>
    ├── out/persistence/OrderPersistenceAdapter.java     // implements OrderRepository, map entity <-> domain
    └── out/payment/StripePaymentAdapter.java
```

Code tương ứng cho luồng đặt hàng:

```java
// application/port/in: input port, thứ thế giới bên ngoài gọi vào
public interface PlaceOrderUseCase {
    OrderId place(PlaceOrderCommand command);
}

// application/port/out: output port, thứ core cần từ bên ngoài
public interface OrderRepository {
    void save(Order order);
    Optional<Order> findById(OrderId id);
}

// application: cài đặt use case, điều phối domain và port
@Service
class PlaceOrderService implements PlaceOrderUseCase {
    private final OrderRepository orders;     // là interface của core, không phải Spring Data
    private final PaymentPort payment;

    PlaceOrderService(OrderRepository orders, PaymentPort payment) {
        this.orders = orders; this.payment = payment;
    }

    @Override
    @Transactional
    public OrderId place(PlaceOrderCommand cmd) {
        Order order = Order.place(cmd.customerId(), cmd.lines());   // luật nghiệp vụ nằm trong domain
        orders.save(order);
        return order.id();
    }
}

// adapter/out/persistence: driven adapter, nối output port với Spring Data JPA
@Component
class OrderPersistenceAdapter implements OrderRepository {
    private final SpringDataOrderRepository jpa;
    OrderPersistenceAdapter(SpringDataOrderRepository jpa) { this.jpa = jpa; }

    public void save(Order order) { jpa.save(OrderJpaEntity.fromDomain(order)); }                         // domain -> JPA entity
    public Optional<Order> findById(OrderId id) { return jpa.findById(id.value()).map(OrderJpaEntity::toDomain); } // JPA entity -> domain
}
```

**Trade-off thực tế (câu hỏi senior).** Tách riêng domain model (`Order`) và JPA entity (`OrderJpaEntity`) cho domain sạch tuyệt đối, nhưng cái giá là:
- Rất nhiều code mapping qua lại, dễ có bug mapping.
- Mất một số lợi ích của JPA: **dirty checking** (Hibernate tự phát hiện field thay đổi và UPDATE khi commit) và lazy loading xuyên qua domain, vì domain object không phải là entity được Hibernate quản lý.

Vì vậy nhiều team chọn **thỏa hiệp**: đặt annotation JPA trực tiếp lên domain entity (lập luận rằng annotation chỉ là metadata, không phải phụ thuộc hành vi), nhưng vẫn giữ port/adapter cho các tích hợp bên ngoài (thanh toán, messaging). Hãy chọn mức độ theo độ phức tạp của domain: ứng dụng CRUD đơn giản không cần hexagonal đầy đủ.

**Giữ kỷ luật kiến trúc bằng ArchUnit.** Quy tắc "domain không import Spring" rất dễ bị phá khi có người vội. **ArchUnit** là thư viện cho phép viết quy tắc kiến trúc thành unit test, chạy trong CI:

```java
@AnalyzeClasses(packages = "com.shop")
class ArchitectureTest {
    // Domain không được phụ thuộc Spring hay JPA
    @ArchTest
    static final ArchRule domainIsPure = noClasses().that().resideInAPackage("..domain..")
            .should().dependOnClassesThat().resideInAnyPackage("org.springframework..", "jakarta.persistence..");

    // Quy tắc giữa các tầng
    @ArchTest
    static final ArchRule layers = layeredArchitecture().consideringAllDependencies()
            .layer("Adapter").definedBy("..adapter..")
            .layer("Application").definedBy("..application..")
            .layer("Domain").definedBy("..domain..")
            .whereLayer("Adapter").mayNotBeAccessedByAnyLayer()
            .whereLayer("Application").mayOnlyBeAccessedByLayers("Adapter")
            .whereLayer("Domain").mayOnlyBeAccessedByLayers("Application", "Adapter");
}
```

Nếu ai đó lỡ `import org.springframework...` trong package `domain`, test fail và PR bị chặn.

**Khi phỏng vấn, trả lời gọn như sau:** *"Hexagonal đặt domain và use case ở trung tâm, giao tiếp ra ngoài qua port là interface do core định nghĩa. Adapter bên trái như controller hay Kafka listener gọi vào qua input port; adapter bên phải như JPA hay Stripe implement output port. Nhờ vậy core không phụ thuộc framework, test bằng unit test thuần được. Clean Architecture và Onion là cùng ý tưởng: phụ thuộc chỉ hướng vào trong. Cái giá là nhiều interface và code mapping, nên tôi áp dụng đầy đủ cho domain phức tạp, còn CRUD thì không cần; và tôi dùng ArchUnit để giữ quy tắc."*

---

## Phần 8: DDD tactical patterns

**DDD (Domain-Driven Design)** là cách tiếp cận thiết kế do Eric Evans đề xuất, đặt **mô hình nghiệp vụ** làm trung tâm. DDD có hai phần: **strategic** (chia hệ thống thành các bounded context, xem file system design) và **tactical** (các khối xây dựng bên trong một context). Phần này nói về tactical: entity, value object, aggregate, repository, domain service, domain event.

### 8.1. Entity

**Entity** là object có **danh tính** (identity) xuyên suốt vòng đời. Hai entity được coi là "cùng một" nếu cùng id, dù các thuộc tính khác nhau. Ví dụ: khách hàng đổi tên, đổi email, nhưng vẫn là khách hàng đó. Entity có trạng thái thay đổi theo thời gian và có hành vi.

**`equals/hashCode` cho JPA entity** là chủ đề hay bị hỏi, vì cài sai sẽ gây lỗi rất khó tìm:
- **Không dùng mọi field**: field có thể là lazy collection (gọi tới sẽ query DB hoặc ném exception), và entity mutable nên hashCode đổi khi field đổi, làm object "biến mất" khỏi `HashSet` đang chứa nó.
- **Không dùng id do DB sinh một cách ngây thơ**: trước khi persist, id là `null`; sau khi persist, id có giá trị. Nếu `hashCode` tính theo id, nó đổi sau khi persist, và object đã bỏ vào `HashSet` trước đó không tìm lại được.

Các cách phổ biến:
- Dùng id do **ứng dụng sinh** (UUID) và gán ngay trong constructor, nên id không bao giờ đổi.
- Dùng **business key** bất biến (ví dụ mã số thuế).
- Hoặc `equals` so sánh theo id có kiểm tra null, còn `hashCode` trả về một hằng số theo class (cách Vlad Mihalcea đề xuất). HashCode hằng làm `HashSet` kém hiệu quả hơn một chút, nhưng luôn đúng.

### 8.2. Value Object

**Bài toán.** Code dùng `BigDecimal price` và `String currency` rời rạc ở khắp nơi. Ai đó cộng giá VND với giá USD; ai đó quên làm tròn; ai đó truyền giá âm. Mỗi chỗ dùng phải tự nhớ kiểm tra. Hiện tượng dùng kiểu nguyên thủy (`String`, `long`, `BigDecimal`) cho các khái niệm nghiệp vụ gọi là **primitive obsession**.

**Ý tưởng.** **Value object** là object **không có danh tính**, hai value object **bằng nhau khi giá trị bằng nhau** (hai tờ 100 nghìn là như nhau, không cần phân biệt tờ nào). Value object **bất biến**, **tự validate** khi tạo, và có **hành vi** riêng. Record của Java là công cụ lý tưởng vì đã bất biến và có sẵn `equals` theo giá trị.

```java
public record Money(BigDecimal amount, Currency currency) {
    public Money {                                       // compact constructor: validate invariant ngay khi tạo
        Objects.requireNonNull(amount);
        Objects.requireNonNull(currency);
        if (amount.signum() < 0) throw new IllegalArgumentException("Số tiền âm");
        amount = amount.setScale(currency.getDefaultFractionDigits(), RoundingMode.HALF_EVEN);  // chuẩn hóa số lẻ
    }
    public static Money of(String amount, String currency) {
        return new Money(new BigDecimal(amount), Currency.getInstance(currency));
    }
    public Money plus(Money other) {
        requireSameCurrency(other);
        return new Money(amount.add(other.amount), currency);      // trả object MỚI, không sửa object cũ
    }
    public Money times(int qty) { return new Money(amount.multiply(BigDecimal.valueOf(qty)), currency); }
    private void requireSameCurrency(Money o) {
        if (!currency.equals(o.currency)) throw new IllegalArgumentException("Khác loại tiền");
    }
}

// Money.of("10.5", "USD").plus(Money.of("2", "USD"))  ->  Money[amount=12.50, currency=USD]
// Money.of("10", "USD").plus(Money.of("10", "VND"))   ->  IllegalArgumentException: Khác loại tiền
```

Giờ không thể tạo `Money` âm, không thể cộng nhầm loại tiền, và làm tròn luôn nhất quán. Mọi luật về tiền nằm ở một chỗ (đây cũng là DRY đúng nghĩa: một tri thức, một nơi).

Trong JPA, map value object bằng `@Embeddable` (Hibernate 6.2+ hỗ trợ record làm embeddable) hoặc bằng `AttributeConverter`.

> 💡 **Liên hệ .NET**: đừng nhầm value object DDD với `struct` (value type) của C#. Value object là khái niệm thiết kế (so sánh theo giá trị, bất biến). Java record là reference type nhưng vẫn là value object rất tốt.

### 8.3. Aggregate & Aggregate Root

**Bài toán.** Đơn hàng có luật: "không được thêm dòng khi đơn đã thanh toán", "tổng tiền không vượt hạn mức". Nếu code bên ngoài có thể lấy thẳng `List<OrderLine>` rồi `add` vào, hoặc có một `OrderLineRepository` cho phép lưu dòng đơn độc lập, thì không có chỗ nào đảm bảo luật được kiểm tra.

**Ý tưởng.** **Aggregate** là một cụm entity và value object được coi như **một đơn vị nhất quán**. Mỗi aggregate có đúng một **aggregate root**, là entity duy nhất mà bên ngoài được phép tham chiếu và gọi. Mọi thay đổi bên trong aggregate phải đi qua root, nên root là nơi kiểm tra mọi luật. Ở ví dụ đơn hàng: `Order` là root, `OrderLine` nằm bên trong.

**Invariant** là luật nghiệp vụ phải **luôn đúng** sau mỗi thao tác (ví dụ "đơn đã thanh toán thì không có thêm dòng"). Aggregate chính là **ranh giới bảo vệ invariant**.

Bốn quy tắc thiết kế aggregate (theo Vaughn Vernon, loạt bài "Effective Aggregate Design"):
1. **Bảo vệ invariant** nghiệp vụ bên trong ranh giới aggregate.
2. **Thiết kế aggregate nhỏ**. Aggregate lớn phải nạp nhiều dữ liệu và dễ xung đột khi nhiều người cùng sửa.
3. **Tham chiếu aggregate khác bằng id**, không bằng object reference. `Order` giữ `CustomerId`, không giữ cả object `Customer`.
4. **Một transaction chỉ sửa một aggregate**. Sự nhất quán giữa các aggregate khác nhau dùng **eventual consistency** (nhất quán sau một khoảng thời gian), thông qua domain event.

```java
public class Order {                                  // aggregate root
    private final OrderId id;
    private final CustomerId customerId;              // tham chiếu aggregate khác bằng ID
    private final List<OrderLine> lines = new ArrayList<>();
    private OrderStatus status = OrderStatus.DRAFT;
    private final List<Object> domainEvents = new ArrayList<>();

    private Order(OrderId id, CustomerId customerId) { this.id = id; this.customerId = customerId; }

    // Static factory: cách duy nhất để tạo đơn, đảm bảo đơn mới luôn hợp lệ
    public static Order place(CustomerId customerId, List<OrderLine> lines) {
        if (lines.isEmpty()) throw new IllegalArgumentException("Đơn phải có ít nhất 1 dòng");
        Order o = new Order(OrderId.newId(), customerId);
        lines.forEach(o::addLine);
        o.status = OrderStatus.PLACED;
        o.domainEvents.add(new OrderPlaced(o.id, o.total()));
        return o;
    }

    public void addLine(OrderLine line) {
        if (status == OrderStatus.PAID) throw new IllegalStateException("Đơn đã thanh toán");  // invariant
        lines.add(line);
    }

    public void markPaid() {
        if (status != OrderStatus.PLACED) throw new IllegalStateException("Trạng thái không hợp lệ: " + status);
        status = OrderStatus.PAID;
        domainEvents.add(new OrderPaid(id));
    }

    public Money total() {
        return lines.stream().map(OrderLine::subtotal).reduce(Money::plus)
                .orElseThrow();
    }

    public List<OrderLine> lines() { return List.copyOf(lines); }   // trả bản sao: bên ngoài không add trực tiếp được
    public OrderId id() { return id; }
    public List<Object> pullDomainEvents() { var e = List.copyOf(domainEvents); domainEvents.clear(); return e; }
}

public record OrderLine(String sku, int quantity, Money unitPrice) {
    public OrderLine {
        if (quantity <= 0) throw new IllegalArgumentException("Số lượng phải dương");
    }
    public Money subtotal() { return unitPrice.times(quantity); }
}
```

Để ý: không có setter nào. Muốn đổi trạng thái thì phải gọi `markPaid()`, và method đó kiểm tra luật. `lines()` trả về bản sao, nên ai gọi `order.lines().add(...)` sẽ nhận `UnsupportedOperationException` thay vì lén phá invariant.

**Concurrency:** đặt `@Version` (optimistic locking) trên aggregate root. Khi hai request cùng sửa một đơn, request commit sau sẽ thấy version đã đổi và nhận `OptimisticLockException`, thay vì âm thầm ghi đè thay đổi của request kia.

**Khi phỏng vấn, trả lời gọn như sau:** *"Aggregate là cụm object nhất quán có một root, là ranh giới của invariant và của transaction. Tôi chọn ranh giới theo những luật phải đúng ngay lập tức, như đơn hàng và các dòng đơn; còn những gì chấp nhận nhất quán sau thì để ở aggregate khác và tham chiếu bằng id, như Customer hay Product. Aggregate nên nhỏ để giảm xung đột và dữ liệu phải nạp. Mỗi transaction chỉ sửa một aggregate, các aggregate liên kết với nhau qua domain event, và root có `@Version` để chống ghi đè."*

### 8.4. Repository

Trong DDD, **repository** tạo ra ảo giác rằng có một **collection các aggregate nằm sẵn trong bộ nhớ**: bạn `save` vào và `findById` ra, không cần biết đằng sau là SQL hay gì. Các quy tắc:
- **Một repository cho mỗi aggregate root**, không phải cho mỗi bảng hay mỗi entity. Có `OrderRepository`, nhưng **không** có `OrderLineRepository`, vì `OrderLine` chỉ được truy cập qua `Order`.
- Interface repository thuộc tầng domain/application; cài đặt thuộc tầng hạ tầng (đúng DIP).
- Spring Data JPA repository là một cài đặt tiện lợi; trong hexagonal thuần, bạn bọc nó trong một adapter (như `OrderPersistenceAdapter` ở Phần 7.4).

### 8.5. Domain Service & Application Service

Hai khái niệm này cùng có chữ "service" nên hay bị trộn:
- **Domain service**: chứa **luật nghiệp vụ** không thuộc tự nhiên về một entity nào. Ví dụ chuyển tiền giữa hai tài khoản (đặt vào `Account` nào cũng không hợp), hay tính giá dựa trên nhiều aggregate. Domain service không có trạng thái và dùng ngôn ngữ nghiệp vụ.
- **Application service**: **điều phối** một use case: nạp aggregate từ repository, gọi method của domain, lưu lại, publish event, quản lý transaction và bảo mật. Application service **không chứa luật nghiệp vụ**. `PlaceOrderService` ở Phần 7.4 là application service.

Một cách kiểm tra nhanh: nếu bạn đọc method và thấy `if` thể hiện một luật mà chuyên gia nghiệp vụ hiểu được, thì nó nên nằm trong domain (entity hoặc domain service), không phải application service.

### 8.6. Domain Event

**Domain event** là một sự kiện **có ý nghĩa nghiệp vụ đã xảy ra** trong domain, như `OrderPlaced`, `PaymentFailed`. Đặt tên ở **thì quá khứ** (vì nó đã xảy ra rồi) và là object bất biến. Domain event là cách các aggregate thông báo cho nhau mà không phụ thuộc trực tiếp, hỗ trợ quy tắc "một transaction sửa một aggregate".

Spring Data hỗ trợ sẵn việc publish domain event từ aggregate root:

```java
@Entity
public class Customer extends AbstractAggregateRoot<Customer> {
    @Id private UUID id;
    private String email;

    public void changeEmail(String newEmail) {
        this.email = newEmail;
        registerEvent(new CustomerEmailChanged(id, newEmail));   // được publish khi repository.save() được gọi
    }
}
// Hoặc tự viết method có @DomainEvents (trả về danh sách event) và @AfterDomainEventPublication (dọn danh sách)
```

> ⚠️ Event chỉ được publish khi bạn **gọi tường minh** `save()` (hoặc `saveAll`, `delete`) của Spring Data repository. Nếu bạn dựa vào dirty checking (sửa entity trong transaction rồi để Hibernate tự flush, không gọi `save`), event **không** được publish.

**Domain event khác integration event thế nào?**
- **Domain event** dùng **bên trong** một bounded context, in-process, có thể chứa chi tiết nội bộ.
- **Integration event** được thiết kế làm **contract công khai** giữa các service, gửi qua broker (thường qua Outbox rồi Kafka). Nó cần ổn định, có version, và chứa ít chi tiết nội bộ hơn. Một domain event thường được "dịch" sang integration event trước khi gửi ra ngoài.

### 8.7. Các building block khác

- **Factory**: tạo aggregate phức tạp và đảm bảo nó hợp lệ ngay từ đầu. `Order.place(...)` ở trên là một static factory.
- **Specification**: đóng gói một điều kiện nghiệp vụ thành object có thể kết hợp (and/or/not). Spring Data JPA có `Specification<T>`, nhưng thiên về xây dựng query.
- **Ubiquitous language** (ngôn ngữ chung): tên class và method phản ánh đúng ngôn ngữ mà chuyên gia nghiệp vụ dùng. Nếu nghiệp vụ nói "xác nhận đơn", code nên có `order.confirm()`, không phải `order.setStatus(2)`.

---

## Phần 9: Anti-patterns

**Anti-pattern** là những "lời giải" trông hợp lý, được dùng phổ biến, nhưng về lâu dài gây hại nhiều hơn lợi. Biết gọi tên chúng giúp bạn nói rõ vấn đề trong code review và trong phỏng vấn.

### 9.1. Anemic Domain Model

**Hiện tượng.** Entity chỉ có field và getter/setter, toàn bộ logic nằm trong các service. Martin Fowler gọi đây là anti-pattern vì nó đánh mất lợi ích cốt lõi của OOP (dữ liệu và hành vi đi cùng nhau):
- **Invariant không được bảo vệ**: bất kỳ ai cũng có thể gọi setter và đưa object vào trạng thái sai.
- **Logic trùng lặp**: luật "chỉ đơn PLACED mới được thanh toán" phải viết lại ở mọi service động tới thanh toán.
- Ai cũng `setStatus()` tùy ý.

```java
// Anemic: bất kỳ ai cũng làm được, bỏ qua mọi kiểm tra
order.setStatus(OrderStatus.PAID);
order.setPaidAt(Instant.now());

// Rich domain model: một method có tên nghiệp vụ, tự kiểm tra trạng thái, ghi thời điểm, phát event
order.markPaid(clock);
```

> ⚠️ Công bằng mà nói: với ứng dụng CRUD hoặc logic đơn giản, anemic model + service vẫn chấp nhận được. Fowler gọi cách tổ chức này là **Transaction Script** (mỗi use case là một script thủ tục). Vấn đề chỉ thật sự xuất hiện khi domain phức tạp, nhiều luật nghiệp vụ.

### 9.2. God Class / God Object

**Hiện tượng.** Một class biết quá nhiều và làm quá nhiều: `OrderManager` 5000 dòng với 40 dependency được inject. Dấu hiệu nhận biết:
- Constructor có rất nhiều tham số (trên khoảng 7 dependency đã là đáng ngờ).
- Tên mơ hồ: `Manager`, `Helper`, `Util`, `Processor`.
- Unit test phải mock hàng chục thứ mới chạy được.

**Cách sửa:** tách theo trách nhiệm hoặc theo use case, đẩy logic vào domain model, áp dụng SRP (Phần 1.1). Làm dần dần, có test bảo vệ.

### 9.3. Các anti-pattern khác

Mỗi mục dưới đây đều hay xuất hiện trong code review của dự án Spring:

- **Service Locator**: gọi `applicationContext.getBean(...)` ngay trong code nghiệp vụ. Dependency bị che giấu (đọc constructor không biết class cần gì), khó test. Sửa: constructor injection.
- **Field injection** (`@Autowired` trên field): field không thể `final`, không tạo được object trong unit test mà không có Spring hoặc reflection, và che giấu việc class có quá nhiều dependency. Sửa: constructor injection.
- **Primitive Obsession**: dùng `String` cho email, `long` cho tiền. Sửa: value object (Phần 8.2).
- **Shotgun Surgery**: một thay đổi nhỏ phải sửa ở rất nhiều nơi, vì một tri thức bị rải khắp codebase. Sửa: gom tri thức về một chỗ.
- **Feature Envy**: một method dùng dữ liệu của class khác nhiều hơn của chính class nó. Sửa: chuyển method sang class kia.
- **Golden Hammer**: "trong tay có búa thì cái gì cũng là đinh", dùng một công nghệ quen thuộc cho mọi vấn đề. Sửa: chọn công nghệ theo yêu cầu.
- **Lava Flow / Dead code**: code cũ không ai dám xóa vì không ai hiểu. Sửa: viết test bảo vệ rồi xóa.
- **Magic numbers/strings**: `if (status == 3)`. Sửa: enum, hằng có tên.
- **Exception swallowing**: `catch (Exception e) {}`, lỗi biến mất không dấu vết. Sửa: xử lý thật sự, hoặc ném lại kèm ngữ cảnh.
- **Distributed Monolith**: tách microservices nhưng các service phụ thuộc chặt (phải deploy cùng nhau, gọi đồng bộ chuỗi dài). Sửa: vẽ lại ranh giới đúng, dùng giao tiếp bất đồng bộ.
- **Leaky abstraction**: chi tiết hạ tầng rò ra ngoài lớp trừu tượng, như repository trả `Page` của Spring Data lên tận domain, hay lộ JPA entity ra API. Sửa: DTO, port riêng.
- **Overengineering**: interface cho mọi class dù chỉ có một implementation, bảy tầng abstraction cho một CRUD. Sửa: YAGNI, KISS.

| Anti-pattern | Mô tả | Cách sửa |
|---|---|---|
| Service Locator | Gọi `applicationContext.getBean()` trong code nghiệp vụ, che giấu dependency. | Constructor injection. |
| Field injection | `@Autowired` trên field: không `final`, khó test, che giấu số lượng dependency. | Constructor injection. |
| Primitive Obsession | Dùng `String` cho email, `long` cho tiền. | Value object. |
| Shotgun Surgery | Một thay đổi phải sửa ở nhiều nơi. | Gom tri thức về một chỗ. |
| Feature Envy | Method dùng dữ liệu của class khác nhiều hơn của chính nó. | Chuyển method sang class đó. |
| Golden Hammer | Dùng một công nghệ cho mọi vấn đề. | Chọn công nghệ theo yêu cầu. |
| Lava Flow / Dead code | Code cũ không ai dám xóa. | Viết test bảo vệ rồi xóa. |
| Magic numbers/strings | `if (status == 3)`. | Enum, hằng có tên. |
| Exception swallowing | `catch (Exception e) {}`. | Xử lý hoặc ném lại kèm ngữ cảnh. |
| Distributed Monolith | Microservices phụ thuộc chặt vào nhau. | Ranh giới đúng, giao tiếp bất đồng bộ. |
| Leaky abstraction | Repository trả `Page` của Spring Data lên domain, lộ JPA entity ra API. | DTO, port riêng. |
| Overengineering | Interface cho mọi class chỉ có một implementation, bảy tầng abstraction. | YAGNI, KISS. |

---

## Phần 10: Clean code & code review checklist

### 10.1. Nguyên tắc clean code cốt lõi

Clean code không phải là bộ luật cứng, mà là những thói quen giúp người sau (thường chính là bạn sáu tháng sau) đọc hiểu code nhanh. Những nguyên tắc quan trọng nhất:

- **Tên có ý nghĩa.** `daysSinceLastLogin` thay vì `d`. Method đặt tên bằng động từ (`calculateTotal`), class bằng danh từ (`Invoice`). Tránh các từ vô nghĩa như `Manager`, `Data`, `Info`.
- **Hàm nhỏ, làm một việc**, và mọi dòng trong hàm ở cùng một mức trừu tượng (không trộn "xử lý đơn hàng" với "nối chuỗi SQL" trong một hàm). Ít tham số: trên 3 tham số thì cân nhắc gom thành một object tham số.
- **Không có side effect ẩn.** Một method tên `checkPassword()` không được lén khởi tạo session. Tên phải nói đúng và đủ những gì method làm.
- **Command-Query Separation (CQS):** một method hoặc **thay đổi trạng thái** (command), hoặc **trả dữ liệu** (query), không làm cả hai. Ngoại lệ có lý do như `Stack.pop()`.
- **Fail fast:** kiểm tra tham số ngay đầu method (`Objects.requireNonNull`), dùng **guard clause** (`if (x == null) return;` ở đầu) thay vì `if` lồng nhiều tầng.
- **Không trả `null` cho collection**, hãy trả `List.of()`. Dùng `Optional` cho **giá trị trả về** có thể vắng; không dùng `Optional` cho field hay tham số.
- **Mặc định bất biến:** `final`, record, `List.copyOf`. Object bất biến không thể bị sửa bất ngờ và an toàn khi dùng chung giữa các thread.
- **Comment giải thích "vì sao"**, không giải thích "làm gì". Code đã nói nó làm gì; comment nên ghi lại lý do, ràng buộc, hay quyết định không hiển nhiên.
- **Exception:** trong Spring, dùng unchecked exception cho lỗi lập trình và lỗi nghiệp vụ; ném exception kèm ngữ cảnh (id nào, giá trị nào); không dùng exception để điều khiển luồng bình thường.
- **Boy Scout Rule:** "để khu cắm trại sạch hơn lúc bạn đến", mỗi lần đụng vào code thì dọn dẹp một chút.

### 10.2. Code review checklist (cỡ senior)

Interviewer senior hay hỏi "khi review PR bạn kiểm tra gì". Câu trả lời tốt thể hiện **thứ tự ưu tiên theo rủi ro**: những gì gây mất tiền hay mất dữ liệu trên production được xem trước, còn style để công cụ tự động lo. Dưới đây là checklist theo nhóm, nhóm trên quan trọng hơn.

**Tính đúng đắn**
- [ ] Logic đúng yêu cầu, xử lý đủ edge case: null, rỗng, giá trị biên, dữ liệu trùng lặp, timezone.
- [ ] Xử lý lỗi đầy đủ, không nuốt exception, message lỗi có ngữ cảnh.
- [ ] Có idempotency cho API hoặc consumer có thể bị gọi lại (gọi hai lần cho cùng kết quả như một lần).

**Concurrency & transaction**
- [ ] Ranh giới `@Transactional` đặt đúng chỗ; không gọi HTTP hay Kafka bên trong một transaction dài (giữ connection DB trong lúc chờ mạng).
- [ ] Không có self-invocation làm mất tác dụng của `@Transactional`/`@Async`/`@Cacheable`.
- [ ] Không có trạng thái mutable dùng chung trong bean singleton (ví dụ field lưu dữ liệu request trong `@Service`), vì mọi thread dùng chung bean đó nên sẽ có race condition.
- [ ] Không có race condition kiểu check-then-act (kiểm tra rồi mới làm, giữa hai bước thread khác chen vào); cân nhắc optimistic locking hoặc unique constraint.

**Hiệu năng**
- [ ] Không có N+1 query, không thiếu index, không nạp cả bảng vào bộ nhớ, có phân trang.
- [ ] Không gọi network trong vòng lặp.
- [ ] Mọi lời gọi ra ngoài đều có timeout.
- [ ] Cache có chiến lược invalidation rõ ràng.

**Bảo mật**
- [ ] Không có SQL injection (nối chuỗi vào query), input được validate (`@Valid`), không có mass assignment (bind request thẳng vào entity).
- [ ] Phân quyền ở mức object: user A có xem được đơn của user B không? (lỗi **IDOR**, Insecure Direct Object Reference).
- [ ] Không log hay trả về dữ liệu nhạy cảm; secret không hard-code trong code.
- [ ] Dependency mới không có lỗ hổng đã biết và có license phù hợp.

**Thiết kế & bảo trì**
- [ ] Tuân theo kiến trúc và quy ước của dự án; không phá ranh giới module.
- [ ] Tên rõ ràng, method không quá dài, không trùng lặp tri thức.
- [ ] Không overengineering (YAGNI).
- [ ] API backward compatible; migration DB (Flyway/Liquibase) an toàn khi rolling deploy, theo mô hình **expand-contract** (thêm cột mới trước, chuyển code, rồi mới xóa cột cũ).

**Test & vận hành**
- [ ] Có test cho logic mới và cho bug fix (một test tái hiện đúng bug đó).
- [ ] Test có assertion có ý nghĩa, không phụ thuộc thứ tự chạy hay thời gian thật.
- [ ] Đủ log và metric để debug trên production; có feature flag cho thay đổi rủi ro.

**Thái độ review** cũng là thứ được đánh giá ở senior: phân biệt rõ "bắt buộc sửa" và "gợi ý" (ví dụ thêm tiền tố `nit:` cho góp ý nhỏ), luôn giải thích lý do, khen điểm tốt, và tự động hóa những gì máy làm được (formatter, linter, SonarQube) để con người tập trung review thiết kế.

**Khi phỏng vấn, trả lời gọn như sau:** *"Tôi review theo thứ tự rủi ro. Trước hết là tính đúng đắn và bảo mật: logic, edge case, phân quyền ở mức object, injection, dữ liệu nhạy cảm. Tiếp theo là transaction và concurrency: ranh giới `@Transactional`, self-invocation, state dùng chung trong singleton, idempotency. Sau đó là hiệu năng: N+1, index, gọi mạng trong vòng lặp, timeout. Rồi mới tới thiết kế và test. Style thì để formatter và linter lo. Khi góp ý tôi phân biệt rõ bắt buộc với gợi ý và luôn nêu lý do."*

---

## Góc nhìn từ .NET

Phần lớn kiến thức ở file này là kiến thức OOP chung, nên bạn mang từ .NET sang được gần như nguyên vẹn. Ba điểm đáng chú ý nhất:

**Thứ nhất, AOP.** Trong Spring, transaction, cache, phân quyền đều là annotation chạy bằng proxy và có sẵn trong framework. ASP.NET Core **không có** AOP proxy tích hợp sẵn cho service: không có `[Transactional]`, bạn dùng `TransactionScope` hoặc unit of work tường minh; muốn bọc service thì dùng Castle DynamicProxy hoặc decorator qua thư viện Scrutor. Vì Java dựa vào proxy nhiều hơn, dev .NET cần đặc biệt chú ý bẫy self-invocation.

**Thứ hai, Mediator.** Dev .NET quen MediatR thường hỏi "Java có MediatR không?". Câu trả lời là không có thư viện chuẩn tương đương, và thường cũng không cần: Spring event (`ApplicationEventPublisher` + `@EventListener`) cho phần notification, còn phần request/handler thì gọi thẳng service use case (mỗi use case một class).

**Thứ ba, record và value type.** C# record có biểu thức `with` để tạo bản sao có sửa một vài field; Java record chưa có tính năng này (đang ở dạng đề xuất). Java chưa có value type thực sự như `struct` của C# (Project Valhalla đang phát triển), nhưng Java record vẫn là lựa chọn tốt cho value object vì bất biến và so sánh theo giá trị. Ngược lại, Java mạnh hơn ở chỗ `sealed` + `switch` pattern matching được compiler kiểm tra exhaustive đầy đủ.

| Java / Spring | .NET / C# | Ghi chú |
|---|---|---|
| Spring IoC container | `Microsoft.Extensions.DependencyInjection` | Spring singleton tương ứng `AddSingleton`; prototype tương ứng `AddTransient`; request scope tương ứng `AddScoped` (trong ứng dụng web). |
| Inject `List<Strategy>` | Inject `IEnumerable<IStrategy>` | Cùng kỹ thuật để đạt OCP; .NET 8 có keyed services, tương đương `@Qualifier`. |
| Enum singleton | `Lazy<T>` / `static readonly` | Enum của C# không mang hành vi được như enum Java. |
| Holder idiom | `static readonly` + static constructor, `Lazy<T>` | Cùng dựa vào việc runtime khởi tạo kiểu một cách thread-safe. |
| Spring AOP Proxy | Castle DynamicProxy, decorator qua Scrutor, middleware/filter | ASP.NET Core không có AOP proxy tích hợp; không có `[Transactional]`, dùng `TransactionScope` hoặc unit of work. |
| `ApplicationEvent` | MediatR notifications, `event` của C# | `event`/delegate là Observer ở mức ngôn ngữ. |
| Mediator (không có chuẩn) | MediatR | Trong Java thường dùng Spring event hoặc gọi service trực tiếp. |
| `JdbcTemplate` | Dapper | Cùng ý tưởng: SQL thô kèm mapping kết quả. |
| Spring Data repository | `DbSet` của EF Core (vốn đã là repository + unit of work) | Tranh luận "có nên bọc repository quanh EF Core" tương tự "có nên bọc Spring Data". |
| Record (Java 16) | `record` (C# 9) | C# record có biểu thức `with`; Java chưa có. |
| Sealed interface + switch pattern | Pattern matching C#, chưa có sealed hierarchy kiểm tra exhaustive đầy đủ | Java kiểm tra exhaustive khi dùng sealed. |
| Servlet FilterChain / Security filter chain | Middleware pipeline của ASP.NET Core | Cả hai là Chain of Responsibility. |
| ArchUnit | NetArchTest, ArchUnitNET | Viết quy tắc kiến trúc thành unit test. |
| Hexagonal/Clean trong Spring | Clean Architecture template (Jason Taylor, Ardalis) | Cấu trúc tương tự: Domain, Application, Infrastructure, Web. |

> 💡 **Liên hệ .NET**: `struct` của C# là value type (cấp phát trên stack, sao chép theo giá trị), đó là khái niệm của runtime. Value object của DDD là khái niệm thiết kế. Hai thứ không đồng nhất: một `class` hay một Java `record` vẫn có thể là value object hoàn hảo.

---

## Câu hỏi phỏng vấn thường gặp

### Cơ bản

**Q1. SOLID là gì? Cho ví dụ mỗi nguyên tắc.**
<details><summary>Đáp án</summary>

SOLID là năm nguyên tắc thiết kế giúp code dễ thay đổi: Single Responsibility, Open/Closed, Liskov Substitution, Interface Segregation, Dependency Inversion.

Giải thích ngắn từng nguyên tắc kèm ví dụ (chi tiết ở Phần 1):
- **SRP**: một class chỉ có một lý do để thay đổi, tức chịu trách nhiệm trước một actor. Ví dụ tách `Employee` thành `PayCalculator` (HR), `HourReporter` (kế toán), `EmployeeRepository` (lưu trữ).
- **OCP**: thêm hành vi bằng code mới thay vì sửa code cũ. Ví dụ thay `switch` loại khách bằng các `DiscountPolicy` riêng.
- **LSP**: class con thay được class cha mà không làm chương trình sai. Ví dụ phản diện: `Square extends Rectangle`.
- **ISP**: interface nhỏ theo vai trò, client không phụ thuộc method nó không dùng. Ví dụ tách `Worker` thành `Workable`, `Feedable`.
- **DIP**: nghiệp vụ và hạ tầng cùng phụ thuộc abstraction, abstraction thuộc về nghiệp vụ. Ví dụ `OrderService` phụ thuộc `NotificationPort`.

**Điểm cộng:** liên hệ với Spring: DI hiện thực DIP; inject `List<Strategy>` để đạt OCP; phân cấp interface của Spring Data là ISP; `Collections.unmodifiableList().add()` là ví dụ vi phạm LSP ngay trong JDK.

</details>

**Q2. Viết Singleton thread-safe. Cách nào tốt nhất?**
<details><summary>Đáp án</summary>

Holder idiom nếu cần lazy và hiệu năng, enum nếu cần chống reflection và serialization; trong ứng dụng Spring thì dùng bean singleton scope thay vì tự viết.

Holder idiom dựa vào việc JVM chỉ khởi tạo class lồng `Holder` khi nó được truy cập lần đầu, và quá trình khởi tạo class đã được JVM đồng bộ hóa, nên vừa lazy vừa thread-safe mà không cần lock. Enum được Effective Java Item 3 khuyến nghị vì JVM cấm tạo enum bằng reflection và serialize enum theo tên. Double-checked locking cũng đúng nhưng bắt buộc phải có `volatile` (xem Q3). Code của cả 5 cách ở Phần 3.1.

**Điểm cộng:** chỉ ra rằng GoF Singleton là global state, khó mock khi test, nên trong Spring ưu tiên bean singleton được inject qua constructor.

</details>

**Q3. Vì sao DCL cần `volatile`?**
<details><summary>Đáp án</summary>

Vì không có `volatile`, thread khác có thể thấy biến `instance` đã khác `null` nhưng trỏ tới một object chưa chạy xong constructor.

Lệnh `instance = new X()` gồm ba bước: cấp phát bộ nhớ, chạy constructor, gán reference. JIT và CPU được phép đổi thứ tự để gán reference trước khi constructor chạy xong. Một thread khác đi qua lần kiểm tra thứ nhất (không có lock), thấy `instance != null`, và dùng ngay object còn dở dang. `volatile` thiết lập quan hệ happens-before giữa lần ghi và lần đọc biến, nên mọi thứ xảy ra trước khi ghi (gồm cả constructor) đều được thread đọc nhìn thấy, ngăn kiểu reorder nguy hiểm này.

**Điểm cộng:** nói rõ DCL chỉ đúng từ Java 5, khi JSR-133 sửa lại Java Memory Model; và đề xuất holder idiom như một cách đơn giản hơn để khỏi phải nghĩ về `volatile`.

</details>

**Q4. Factory Method khác Abstract Factory thế nào?**
<details><summary>Đáp án</summary>

Factory Method để class con quyết định tạo **một** sản phẩm, dựa trên kế thừa; Abstract Factory là một object tạo **một họ** sản phẩm tương thích với nhau, dựa trên composition.

Với Factory Method, class cha có method trừu tượng như `createChannel()`, mỗi class con override để trả về channel cụ thể. Với Abstract Factory, bạn có interface như `UiFactory` với `createButton()` và `createCheckbox()`; inject `DarkThemeFactory` thì mọi thành phần chắc chắn cùng theme dark. Simple Factory (một method static có `switch`) thì không phải pattern GoF chính thức nhưng dùng nhiều nhất.

**Điểm cộng:** ví dụ trong Spring: `BeanFactory` là interface có nhiều cài đặt (dáng dấp abstract factory), còn `FactoryBean.getObject()` là factory method cho một loại object phức tạp.

</details>

**Q5. Khi nào dùng Builder?**
<details><summary>Đáp án</summary>

Khi object có nhiều tham số, đặc biệt là nhiều tham số tùy chọn, và bạn muốn object bất biến, được validate tổng thể lúc tạo.

Builder thay thế hai cách kém hơn: telescoping constructor (nhiều constructor nhiều tham số, khó đọc, dễ truyền nhầm thứ tự) và kiểu JavaBean setter (object mutable, có lúc ở trạng thái nửa vời, không validate tổng thể được). Builder gom tham số qua các method có tên rõ ràng rồi validate một lần trong `build()`. Ví dụ quen thuộc: `HttpClient.newBuilder()`, `RestClient.builder()`, `UriComponentsBuilder`, Lombok `@Builder`.

**Điểm cộng:** nói được record không thay thế được Builder khi có nhiều tham số tùy chọn, vì record vẫn bắt truyền đủ các thành phần theo thứ tự.

</details>

**Q6. Strategy pattern là gì? Ví dụ trong JDK/Spring?**
<details><summary>Đáp án</summary>

Strategy đóng gói các thuật toán thay thế được cho nhau sau một interface chung, để code sử dụng không phụ thuộc thuật toán cụ thể.

Trong JDK, `Comparator` là ví dụ kinh điển: `list.sort(...)` nhận "thuật toán so sánh" từ bên ngoài. Trong Spring: `PlatformTransactionManager` (cài đặt cho JPA, JDBC, JTA), `PasswordEncoder`, `ResourceLoader`. Từ Java 8, strategy thường viết bằng lambda vì interface chỉ có một method. Kết hợp với DI, bạn inject `List<Strategy>` hoặc `Map<String, Strategy>` để thêm thuật toán mới mà không sửa code cũ.

**Điểm cộng:** phân biệt với State: cùng cấu trúc, nhưng Strategy do client chọn, còn State do object tự chuyển khi trạng thái nội bộ đổi.

</details>

**Q7. Composition over inheritance nghĩa là gì?**
<details><summary>Đáp án</summary>

Ưu tiên quan hệ "có một" (giữ object khác bên trong và ủy quyền cho nó) thay vì quan hệ "là một" (kế thừa).

Lý do: kế thừa phá vỡ đóng gói vì class con phụ thuộc chi tiết cài đặt của class cha (fragile base class); không đổi được lúc runtime; và Java chỉ cho đơn kế thừa. Ví dụ `InstrumentedHashSet` override cả `add` và `addAll` sẽ đếm đôi vì `HashSet.addAll` gọi lại `add` bên trong (Phần 2.4). Phiên bản dùng composition bọc một `Set` bất kỳ và chuyển tiếp lời gọi nên luôn đúng.

**Điểm cộng:** dẫn Effective Java Item 19: "design and document for inheritance or else prohibit it", tức đánh `final` hoặc `sealed` cho class không thiết kế để kế thừa.

</details>

**Q8. DRY, KISS, YAGNI?**
<details><summary>Đáp án</summary>

DRY: mỗi mẩu tri thức chỉ có một nơi biểu diễn. KISS: chọn giải pháp đơn giản nhất đáp ứng yêu cầu. YAGNI: đừng xây thứ chưa cần.

Điểm tinh tế nhất là DRY nói về **tri thức**, không phải về đoạn text giống nhau. Hai đoạn code giống nhau nhưng thay đổi vì lý do khác nhau thì không nên gộp, vì gộp sẽ trói chúng vào nhau. YAGNI cũng có ngoại lệ: những thứ rất đắt nếu thêm sau như bảo mật, observability cơ bản, thiết kế dữ liệu cốt lõi thì phải làm đúng từ đầu.

**Điểm cộng:** dẫn câu của Sandi Metz "duplication is far cheaper than the wrong abstraction" và rule of three.

</details>

### Trung cấp

**Q9. DIP, DI, IoC khác nhau thế nào?**
<details><summary>Đáp án</summary>

DIP là nguyên tắc thiết kế về hướng phụ thuộc; IoC là nguyên lý framework gọi code của bạn; DI là kỹ thuật cụ thể để thực hiện IoC bằng cách đưa dependency từ ngoài vào.

DIP yêu cầu cả tầng cấp cao lẫn cấp thấp phụ thuộc vào abstraction, và abstraction thuộc về tầng cấp cao, nên mũi tên phụ thuộc mã nguồn đi ngược luồng điều khiển. IoC là ý tưởng "Don't call us, we'll call you": Spring nhận request rồi gọi controller của bạn. DI là việc object không tự `new` dependency mà nhận qua constructor, setter hoặc field. Chi tiết ở Phần 1.5.

**Điểm cộng:** chỉ ra có thể dùng DI mà vẫn vi phạm DIP, ví dụ inject thẳng class cụ thể `SmtpEmailSender` vào service nghiệp vụ.

</details>

**Q10. Decorator, Proxy, Adapter khác nhau thế nào?**
<details><summary>Đáp án</summary>

Adapter đổi interface để tương thích; Decorator giữ interface và thêm trách nhiệm; Proxy giữ interface và kiểm soát truy cập.

Decorator có thể xếp chồng nhiều lớp và thường do client chủ động bọc (`new BufferedReader(new FileReader(f))`). Proxy thường do framework tạo và client không biết mình đang cầm proxy (proxy `@Transactional`, lazy proxy của Hibernate, Feign client). Về cấu trúc code, Decorator và Proxy gần như giống nhau; khác ở ý định. Xem bảng ở Phần 4.3.

**Điểm cộng:** đưa ví dụ cụ thể cho cả ba từ JDK và Spring: `InputStreamReader` (adapter), `java.io` buffered stream (decorator), Spring AOP proxy (proxy).

</details>

**Q11. Spring dùng những design pattern nào?**
<details><summary>Đáp án</summary>

Nhiều pattern: Singleton scope, Factory (`BeanFactory`, `FactoryBean`), Proxy (AOP), Template Method (`JdbcTemplate`), Observer (`ApplicationEvent`), Strategy (`PlatformTransactionManager`), Chain of Responsibility (Security filter chain), Adapter (`HandlerAdapter`), Front Controller (`DispatcherServlet`), Builder.

Thay vì đọc danh sách, hãy chọn một luồng và kể cơ chế: gọi `orderService.place()` thực ra là gọi proxy (Proxy), proxy chạy chuỗi interceptor của AOP (Chain of Responsibility), `TransactionInterceptor` dùng `PlatformTransactionManager` (Strategy) để begin, gọi method thật, rồi commit hoặc rollback. Bảng đầy đủ ở Phần 6.

**Điểm cộng:** nối tới hệ quả thực tế: vì dựa trên proxy nên self-invocation làm mất `@Transactional`.

</details>

**Q12. Spring singleton có phải Singleton pattern không? Có thread-safe không?**
<details><summary>Đáp án</summary>

Không hẳn, và Spring không tự làm bean thread-safe.

Spring singleton là một instance trên mỗi container, theo từng bean definition, chứ không phải một instance trên JVM hay ClassLoader như GoF Singleton; bạn có thể có nhiều bean cùng class (ví dụ hai `DataSource`). Về thread-safety, bean singleton được mọi thread xử lý request dùng chung. Spring chỉ đảm bảo tạo bean an toàn, còn việc bean có trạng thái mutable thì là trách nhiệm của bạn: hãy giữ bean stateless, hoặc dùng cấu trúc thread-safe nếu buộc phải có state.

**Điểm cộng:** nêu lỗi thực tế hay gặp: lưu dữ liệu của request vào field của `@Service`, khiến request này đọc nhầm dữ liệu của request khác khi tải cao.

</details>

**Q13. Template Method trong `JdbcTemplate` hoạt động thế nào?**
<details><summary>Đáp án</summary>

`JdbcTemplate` nắm toàn bộ khung xử lý JDBC, còn bạn chỉ cung cấp phần thay đổi qua callback; đây là biến thể composition của Template Method.

Từng bước: lấy connection từ `DataSource` (qua `DataSourceUtils`, nên tham gia được transaction đang có), tạo statement, gán tham số, thực thi, gọi callback của bạn như `RowMapper` hay `PreparedStatementSetter`, dịch `SQLException` (checked) sang `DataAccessException` (unchecked), rồi đóng tài nguyên. Bạn không kế thừa `JdbcTemplate` mà truyền lambda vào.

**Điểm cộng:** nhắc tới việc dịch exception sang phân cấp `DataAccessException` độc lập với công nghệ, giúp code service không phụ thuộc JDBC.

</details>

**Q14. `@EventListener` và `@TransactionalEventListener` khác nhau thế nào?**
<details><summary>Đáp án</summary>

`@EventListener` chạy ngay lúc publish, đồng bộ, trong cùng transaction; `@TransactionalEventListener` được hoãn tới một phase của transaction, mặc định là sau khi commit.

Với `@EventListener`, nếu listener ném exception thì exception lan lên publisher và có thể rollback transaction. `@TransactionalEventListener` không chạy nếu lúc publish không có transaction (trừ khi đặt `fallbackExecution = true`). Ở phase `AFTER_COMMIT`, transaction đã commit xong, nên nếu listener cần ghi DB thì phải mở transaction mới (`REQUIRES_NEW`). Luồng chi tiết ở Phần 5.2.

**Điểm cộng:** chỉ ra event trong process không bền, crash là mất; cần Outbox hoặc Spring Modulith nếu phải đảm bảo.

</details>

**Q15. Hexagonal architecture là gì? Lợi ích và chi phí?**
<details><summary>Đáp án</summary>

Hexagonal đặt domain và use case ở trung tâm, giao tiếp với bên ngoài qua port (interface do core định nghĩa), còn công nghệ cụ thể là adapter cắm vào port.

Lợi ích: core không phụ thuộc framework, test core bằng unit test thuần dễ dàng, thay công nghệ chỉ cần thay adapter, nghiệp vụ hiện rõ trong code. Chi phí: nhiều interface hơn, phải mapping giữa domain với JPA entity và DTO, team cần thời gian làm quen. Phù hợp với domain phức tạp và hệ thống sống lâu; quá mức cần thiết cho CRUD. Chi tiết ở Phần 7.2 và 7.4.

**Điểm cộng:** nói được Clean Architecture và Onion là cùng ý tưởng, và đề cập ArchUnit để giữ quy tắc phụ thuộc trong CI.

</details>

**Q16. Entity và Value Object khác nhau thế nào?**
<details><summary>Đáp án</summary>

Entity có danh tính và so sánh theo id; value object không có danh tính, so sánh theo giá trị và bất biến.

Entity như `Customer` vẫn là chính nó dù đổi tên hay email; nó có thể thay đổi nhưng thay đổi có kiểm soát. Value object như `Money`, `Email`, `Address` thì hai object cùng giá trị là như nhau; nó tự validate khi tạo và mỗi phép biến đổi trả về object mới. Java record rất hợp làm value object; trong JPA map bằng `@Embeddable` (Hibernate 6.2+ hỗ trợ record) hoặc `AttributeConverter`.

**Điểm cộng:** nêu value object là cách chữa primitive obsession, và lưu ý cách viết `equals/hashCode` đúng cho JPA entity (Phần 8.1).

</details>

**Q17. Anemic domain model là gì? Có luôn xấu không?**
<details><summary>Đáp án</summary>

Anemic domain model là khi entity chỉ có dữ liệu và getter/setter, còn toàn bộ logic nằm trong service; nó không luôn xấu.

Vấn đề của anemic model: invariant không được bảo vệ (ai cũng `setStatus()` được), luật nghiệp vụ bị lặp ở nhiều service. Nhưng với ứng dụng CRUD hoặc logic đơn giản, cách tổ chức "Transaction Script" (mỗi use case là một script trong service) là hợp lý và đơn giản. Nó chỉ thành vấn đề khi domain phức tạp, nhiều luật.

**Điểm cộng:** đưa ví dụ so sánh `order.setStatus(PAID)` với `order.markPaid(clock)` và giải thích method có tên nghiệp vụ bảo vệ luật thế nào.

</details>

### Senior

**Q18. Aggregate là gì? Làm sao chọn ranh giới aggregate?**
<details><summary>Đáp án</summary>

Aggregate là cụm object nhất quán có một root, đồng thời là ranh giới của invariant và của transaction.

Chọn ranh giới theo những invariant phải đúng **ngay lập tức**: đơn hàng và các dòng đơn (tổng tiền, trạng thái) phải ở chung. Những gì chấp nhận nhất quán sau một lúc thì để ở aggregate khác và tham chiếu bằng id, như Customer, Product. Giữ aggregate nhỏ để giảm xung đột concurrency và lượng dữ liệu phải nạp. Mỗi transaction chỉ sửa một aggregate; các aggregate liên kết với nhau qua domain event. Code mẫu ở Phần 8.3.

**Điểm cộng:** nêu hậu quả của aggregate quá lớn (Customer chứa mọi Order): nạp nặng và xung đột optimistic lock liên tục; và nhắc `@Version` trên root.

</details>

**Q19. Thiết kế hệ thống tính phí vận chuyển với nhiều nhà vận chuyển, mỗi nhà luật khác nhau, thường xuyên thêm nhà mới.**
<details><summary>Đáp án</summary>

Dùng Strategy cho phần tính phí của từng nhà vận chuyển để đạt OCP, Adapter cho API của từng nhà, và bổ sung các pattern khác theo nhu cầu.

Cụ thể:
- Interface `ShippingRateCalculator` với method `carrierCode()` và `calculate(...)`. Mỗi nhà vận chuyển là một bean Spring; service inject `List` rồi gom thành `Map` theo `carrierCode()`. Thêm nhà mới chỉ cần thêm một class.
- Mỗi nhà có API riêng, nên dùng Adapter để chuyển về model nội bộ.
- Các luật phụ phí (vùng xa, hàng dễ vỡ) có thể làm bằng Chain of Responsibility.
- Bọc lời gọi API bên ngoài bằng Decorator/Proxy để thêm cache và circuit breaker.
- Nếu nghiệp vụ muốn tự đổi luật mà không cần deploy, có thể lưu cấu hình luật trong DB như một rule engine nhẹ.

**Điểm cộng:** chủ động cảnh báo YAGNI: chỉ làm rule engine khi thật sự có yêu cầu, vì nó tăng độ phức tạp đáng kể.

</details>

**Q20. Hexagonal: có nên tách domain model khỏi JPA entity?**
<details><summary>Đáp án</summary>

Đó là trade-off, không có câu trả lời đúng cho mọi dự án.

Tách riêng: domain sạch, không bị ràng buộc bởi JPA (constructor không tham số, proxy, lazy loading, không được `final`), nhưng phải viết nhiều code mapping, mất dirty checking và lazy loading tự nhiên, dễ có bug mapping. Không tách: đặt annotation JPA lên domain entity, thực dụng hơn, chấp nhận một số ràng buộc như constructor `protected` và class không `final`. Quyết định dựa trên độ phức tạp domain và kinh nghiệm của team.

**Điểm cộng:** nhấn mạnh điều quan trọng hơn cả là giữ luật nghiệp vụ nằm trong domain và không để JPA hay HTTP rò vào luật nghiệp vụ; còn annotation trên class là chuyện thứ yếu.

</details>

**Q21. Làm sao phá một Singleton thường? Vì sao enum chống được?**
<details><summary>Đáp án</summary>

Có bốn cách phá: reflection gọi constructor private, serialization/deserialization tạo object mới, `clone()`, và nhiều ClassLoader; enum chống được ba cách đầu nhờ JVM.

Lý do enum chống được:
- Reflection: `Constructor.newInstance` kiểm tra cờ ENUM của class và ném `IllegalArgumentException("Cannot reflectively create enum objects")`.
- Serialization: enum được serialize theo tên và khi deserialize JVM trả về đúng hằng có sẵn.
- Clone: `Enum.clone()` là `final` và ném `CloneNotSupportedException`.

Với singleton thường, chống serialization bằng `readResolve()`, chống clone bằng cách không implement `Cloneable`, còn chống reflection chỉ làm được một phần (constructor ném exception nếu instance đã tồn tại).

**Điểm cộng:** nói rõ nhiều ClassLoader thì không cách nào chống được, kể cả enum: singleton thực chất là "một trên mỗi classloader".

</details>

**Q22. Một service có 15 dependency inject, bạn refactor thế nào?**
<details><summary>Đáp án</summary>

Đó là dấu hiệu God class vi phạm SRP; tôi sẽ tách theo use case, làm dần dần với test bảo vệ.

Các bước:
1. Viết **characterization test** (test ghi lại hành vi hiện tại, đúng hay sai cũng được) để bảo vệ trước khi sửa.
2. Phân tích xem mỗi method dùng những dependency nào; các method dùng chung một nhóm dependency thường là một trách nhiệm.
3. Tách thành nhiều class nhỏ, mỗi use case một class (kiểu command handler).
4. Đẩy luật nghiệp vụ vào domain model.
5. Chuyển các việc cắt ngang như audit, gửi thông báo sang event listener.
6. Nếu caller cần một điểm vào duy nhất, thêm một facade mỏng.

**Điểm cộng:** nhấn mạnh làm từng bước nhỏ, mỗi bước đều deploy được, thay vì một lần "big bang".

</details>

**Q23. Domain event khác integration event thế nào? Publish thế nào cho tin cậy?**
<details><summary>Đáp án</summary>

Domain event là chi tiết nội bộ của một bounded context, chạy in-process; integration event là contract công khai giữa các service, cần ổn định và có version.

Domain event publish bằng Spring `ApplicationEvent` hoặc `AbstractAggregateRoot`. Integration event cần đi qua broker và phải tin cậy: lưu event vào bảng outbox **trong cùng transaction** với việc lưu aggregate (hoặc dùng event publication registry của Spring Modulith), một tiến trình relay đọc outbox và gửi sang broker, và consumer phải idempotent vì event có thể được gửi nhiều hơn một lần.

**Điểm cộng:** giải thích vì sao không publish thẳng lên Kafka trong transaction: DB commit nhưng gửi Kafka thất bại (hoặc ngược lại) sẽ làm hai bên lệch nhau, đó là bài toán dual write.

</details>

**Q24. Bạn review một PR, những điều bạn ưu tiên kiểm tra?**
<details><summary>Đáp án</summary>

Tôi kiểm tra theo thứ tự rủi ro, từ thứ có thể gây mất tiền hay mất dữ liệu tới thứ chỉ ảnh hưởng thẩm mỹ.

Thứ tự: tính đúng đắn và bảo mật (phân quyền ở mức object, injection, dữ liệu nhạy cảm), sau đó transaction và concurrency (ranh giới `@Transactional`, race condition, idempotency), rồi hiệu năng (N+1, thiếu index, gọi mạng trong vòng lặp, timeout), rồi thiết kế và khả năng bảo trì, rồi test. Style để công cụ tự động lo. Checklist đầy đủ ở Phần 10.2.

**Điểm cộng:** nói về thái độ review: phân biệt bắt buộc với gợi ý (`nit:`), luôn giải thích lý do, khen điểm tốt.

</details>

**Q25. Khi nào design pattern trở thành vấn đề?**
<details><summary>Đáp án</summary>

Khi pattern được áp dụng vì muốn dùng pattern, chứ không phải vì có vấn đề cụ thể cần giải quyết.

Ví dụ: interface cho mọi class dù chỉ có một implementation, factory của factory, strategy cho logic không bao giờ thay đổi. Kết quả là code phức tạp hơn và khó đọc hơn mà không có lợi ích gì. Pattern là từ vựng để giao tiếp và là giải pháp cho một áp lực thiết kế cụ thể. Java hiện đại (lambda, record, sealed, pattern matching) còn làm nhiều pattern GoF gọn đi hoặc không cần nữa: Visitor được thay bằng sealed + switch, Command và Strategy viết bằng lambda.

**Điểm cộng:** liên hệ với KISS và YAGNI, và đưa một ví dụ thật từ kinh nghiệm bản thân về việc gỡ bỏ một abstraction thừa.

</details>

---

## Bẫy thường gặp & câu hỏi follow-up

1. **Viết DCL mà quên `volatile`.**
   - (a) Câu trả lời sai: viết double-checked locking không có `volatile` và cho rằng hai lần kiểm tra là đủ.
   - (b) Vì sao sai: lệnh `new` có thể bị reorder để gán reference trước khi constructor chạy xong, thread khác thấy object dở dang. Interviewer gần như chắc chắn hỏi "tại sao cần volatile".
   - (c) Trả lời đúng: thêm `volatile`, giải thích happens-before và nhắc DCL chỉ đúng từ Java 5; hoặc chủ động đề xuất holder idiom.

2. **Nói Spring singleton chính là GoF singleton, và bean singleton thì thread-safe.**
   - (a) Câu trả lời sai: "Bean singleton là Singleton pattern nên Spring đảm bảo an toàn."
   - (b) Vì sao sai: Spring singleton là một instance trên mỗi container theo bean definition; Spring không làm cho trạng thái của bean thread-safe.
   - (c) Trả lời đúng: phân biệt phạm vi (container vs ClassLoader) và nói bean phải stateless hoặc tự đảm bảo thread-safety.

3. **Nhầm DIP với DI.**
   - (a) Câu trả lời sai: "DIP là dùng `@Autowired` để inject dependency."
   - (b) Vì sao sai: DI chỉ là kỹ thuật; DIP là nguyên tắc về hướng phụ thuộc và quyền sở hữu abstraction. Inject class cụ thể vẫn vi phạm DIP.
   - (c) Trả lời đúng: phân biệt ba tầng DIP, IoC, DI như Phần 1.5.

4. **Hiểu SRP là "mỗi class một method".**
   - (a) Câu trả lời sai: "SRP nghĩa là mỗi class chỉ làm một việc nhỏ, một method."
   - (b) Vì sao sai: tách như vậy tạo ra hàng trăm class vụn; SRP nói về lý do thay đổi. Follow-up thường gặp: "tách bao nhiêu là đủ?".
   - (c) Trả lời đúng: tách theo actor, tức theo nhóm người có thể yêu cầu thay đổi class đó.

5. **Không phân biệt được Decorator và Proxy.**
   - (a) Câu trả lời sai: so sánh theo cấu trúc code và kết luận "giống nhau".
   - (b) Vì sao sai: cấu trúc đúng là gần như giống hệt, nên phân biệt theo cấu trúc là vô nghĩa.
   - (c) Trả lời đúng: phân biệt theo ý định: Decorator thêm trách nhiệm, xếp chồng, client chủ động bọc; Proxy kiểm soát truy cập, thường framework tạo, client không biết.

6. **Kể tên pattern trong Spring mà không giải thích được cơ chế.**
   - (a) Câu trả lời sai: "Spring dùng Proxy" rồi dừng.
   - (b) Vì sao sai: follow-up sẽ là "JDK proxy hay CGLIB?", "vì sao gọi nội bộ thì `@Transactional` không chạy?", và câu trả lời bị lộ là học thuộc.
   - (c) Trả lời đúng: kể luồng `@Transactional` qua proxy, interceptor, transaction manager, và hệ quả self-invocation.

7. **Trả JPA entity ra REST và coi là bình thường.**
   - (a) Câu trả lời sai: "Trả entity cho nhanh, Jackson tự serialize."
   - (b) Vì sao sai: lộ cấu trúc DB, gây `LazyInitializationException`, vòng lặp JSON, và mass assignment nếu nhận entity làm input.
   - (c) Trả lời đúng: dùng DTO/record riêng cho API và giải thích bốn rủi ro trên.

8. **Không có ví dụ vi phạm LSP trong JDK khi được hỏi.**
   - (a) Câu trả lời sai: "JDK được thiết kế tốt nên không vi phạm."
   - (b) Vì sao sai: JDK có những vi phạm nổi tiếng và interviewer hay hỏi đúng câu này.
   - (c) Trả lời đúng: `Collections.unmodifiableList().add()` và `Arrays.asList().add()` ném `UnsupportedOperationException`; `java.sql.Timestamp extends Date` phá tính đối xứng của `equals`.

9. **Thiết kế aggregate quá lớn.**
   - (a) Câu trả lời sai: cho `Customer` chứa danh sách mọi `Order` "để truy cập tiện".
   - (b) Vì sao sai: mỗi lần sửa khách phải nạp mọi đơn, và mọi thao tác trên đơn đều tranh nhau version của `Customer`, gây xung đột optimistic lock liên tục.
   - (c) Trả lời đúng: aggregate nhỏ, tham chiếu bằng id, một transaction sửa một aggregate.

10. **`equals/hashCode` sai cho JPA entity.**
    - (a) Câu trả lời sai: dùng Lombok `@Data` trên entity.
    - (b) Vì sao sai: `hashCode` sinh ra dùng mọi field, chạm vào lazy collection; `toString` của hai entity tham chiếu nhau gây vòng lặp vô hạn; hashCode đổi sau khi persist.
    - (c) Trả lời đúng: dùng id do ứng dụng sinh, business key bất biến, hoặc `equals` theo id kèm `hashCode` hằng theo class.

11. **Tưởng `@EventListener` độc lập với publisher.**
    - (a) Câu trả lời sai: "Listener lỗi thì chỉ listener hỏng, đơn hàng vẫn được lưu."
    - (b) Vì sao sai: `@EventListener` chạy đồng bộ trong cùng transaction; exception lan lên và làm rollback transaction của publisher.
    - (c) Trả lời đúng: dùng `@TransactionalEventListener(AFTER_COMMIT)` hoặc `@Async` nếu muốn tách, và nói rõ hệ quả của từng lựa chọn.

12. **Vẫn dùng `java.util.Observer`.**
    - (a) Câu trả lời sai: "Java có sẵn `Observer` và `Observable` để làm Observer pattern."
    - (b) Vì sao sai: hai class này đã deprecated từ Java 9.
    - (c) Trả lời đúng: dùng `PropertyChangeListener`, `java.util.concurrent.Flow`, Spring `ApplicationEvent`, hoặc tự cài đặt.

---

## Bài tập thực hành

1. **SOLID refactor**: viết một `InvoiceService` "xấu" (tính thuế bằng `switch` theo quốc gia, gửi email SMTP trực tiếp, ghi file PDF). Refactor theo SOLID với Strategy và port/adapter, rồi viết unit test chạy được mà không cần Spring context.
2. **Singleton**: cài đặt cả 5 cách; viết test phá singleton thường bằng reflection và serialization, chứng minh enum chống được; thêm `readResolve` cho bản holder và chứng minh nó chống được serialization.
3. **Proxy**: viết một JDK dynamic proxy đo thời gian; sau đó viết annotation `@Timed` tự chế với Spring AOP `@Around`; viết test chứng minh self-invocation không bị chặn.
4. **Observer + transaction**: publish event trong một method `@Transactional` rồi ném exception sau đó; so sánh hành vi của `@EventListener` và `@TransactionalEventListener(AFTER_COMMIT)`.
5. **Hexagonal**: xây module `order` theo cấu trúc ở Phần 7.4, viết test ArchUnit đảm bảo `domain` không import Spring/JPA; thay adapter persistence JPA bằng một adapter in-memory để test use case.
6. **DDD aggregate**: cài đặt `Order` với invariant (không sửa sau khi thanh toán, tổng tiền không vượt hạn mức), `Money` là record, có `@Version`; viết test concurrency hai thread cùng sửa một đơn và kiểm chứng `OptimisticLockingFailureException`.

---

## Tài liệu tham khảo

- Joshua Bloch — *Effective Java* (3rd ed.): Item 1, 2, 3, 13, 18, 19
- Gamma, Helm, Johnson, Vlissides — *Design Patterns: Elements of Reusable Object-Oriented Software*
- Robert C. Martin — *Clean Code*, *Clean Architecture*, *Agile Software Development: Principles, Patterns, and Practices*
- Eric Evans — *Domain-Driven Design*; Vaughn Vernon — *Implementing Domain-Driven Design*, *Domain-Driven Design Distilled*
- Martin Fowler — *Refactoring* (2nd ed.), *Patterns of Enterprise Application Architecture*; https://martinfowler.com/ (AnemicDomainModel)
- Hunt & Thomas — *The Pragmatic Programmer*
- Alistair Cockburn — Hexagonal Architecture: https://alistair.cockburn.us/
- Tom Hombergs — *Get Your Hands Dirty on Clean Architecture* (Hexagonal với Spring Boot)
- Spring Framework Reference: https://docs.spring.io/spring-framework/reference/
- Spring Data JPA (`AbstractAggregateRoot`, domain events): https://docs.spring.io/spring-data/jpa/reference/
- ArchUnit: https://www.archunit.org/
- Refactoring Guru (minh họa design patterns): https://refactoring.guru/
