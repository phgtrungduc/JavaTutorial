# 04.02. AOP, Proxy và @Transactional

> Mức độ ưu tiên: ⭐⭐⭐ (rất hay hỏi) — Thời gian ôn đề xuất: 6–7 giờ

## Mục lục

- [Checklist kiến thức cần nắm](#checklist-kiến-thức-cần-nắm)
- [Phần 1: AOP — khái niệm cốt lõi](#phần-1-aop--khái-niệm-cốt-lõi)
- [Phần 2: Viết aspect với Spring AOP](#phần-2-viết-aspect-với-spring-aop)
- [Phần 3: JDK dynamic proxy vs CGLIB](#phần-3-jdk-dynamic-proxy-vs-cglib)
- [Phần 4: Self-invocation problem](#phần-4-self-invocation-problem)
- [Phần 5: @Transactional hoạt động thế nào](#phần-5-transactional-hoạt-động-thế-nào)
- [Phần 6: Propagation](#phần-6-propagation)
- [Phần 7: Isolation level và các hiện tượng đọc](#phần-7-isolation-level-và-các-hiện-tượng-đọc)
- [Phần 8: Rollback rules, readOnly, timeout](#phần-8-rollback-rules-readonly-timeout)
- [Phần 9: UnexpectedRollbackException — rollback-only](#phần-9-unexpectedrollbackexception--rollback-only)
- [Phần 10: Giới hạn của @Transactional: private, final, thread khác, @Async](#phần-10-giới-hạn-của-transactional-private-final-thread-khác-async)
- [Phần 11: Programmatic transaction: TransactionTemplate, PlatformTransactionManager](#phần-11-programmatic-transaction-transactiontemplate-platformtransactionmanager)
- [Góc nhìn từ .NET](#góc-nhìn-từ-net)
- [Câu hỏi phỏng vấn thường gặp](#câu-hỏi-phỏng-vấn-thường-gặp)
- [Bẫy thường gặp & câu hỏi follow-up](#bẫy-thường-gặp--câu-hỏi-follow-up)
- [Bài tập thực hành](#bài-tập-thực-hành)
- [Tài liệu tham khảo](#tài-liệu-tham-khảo)

## Checklist kiến thức cần nắm

Sau khi học xong file này, bạn nên tự kiểm tra xem mình đã làm được những việc sau chưa:

- [ ] Giải thích được bằng lời của mình các thuật ngữ aspect, advice, pointcut, join point, target, proxy, weaving, và gắn từng từ vào một ví dụ cụ thể.
- [ ] Kể được 5 loại advice, biết mỗi loại chạy lúc nào, thứ tự chạy của chúng, và hiểu vì sao trong `@Around` bắt buộc phải gọi `proceed()` rồi trả về kết quả.
- [ ] Đọc và tự viết được pointcut expression với `execution`, `within`, `@annotation`, `@within`, `bean`, `args`.
- [ ] Phân biệt được Spring AOP (tạo proxy lúc runtime, chỉ chặn được lần gọi method) với AspectJ (sửa bytecode lúc compile hoặc lúc nạp class, chặn được gần như mọi thứ).
- [ ] So sánh được JDK dynamic proxy với CGLIB, và biết vì sao Spring Boot mặc định dùng CGLIB (`spring.aop.proxy-target-class=true`).
- [ ] Giải thích được vì sao gọi `this.method()` trong cùng class thì `@Transactional` không chạy, và nêu được 5 cách khắc phục.
- [ ] Mô tả được từng bước chuyện gì xảy ra khi gọi một method `@Transactional`: vai trò của `TransactionInterceptor`, `PlatformTransactionManager` và `TransactionSynchronizationManager` (ThreadLocal).
- [ ] Kể được 7 loại propagation và cho mỗi loại một tình huống sử dụng thực tế.
- [ ] Giải thích được khác biệt giữa REQUIRES_NEW (một transaction vật lý mới, connection mới) và NESTED (savepoint trong cùng transaction), kèm rủi ro cạn connection pool của REQUIRES_NEW.
- [ ] Mô tả được bằng kịch bản từng bước các hiện tượng dirty read, non-repeatable read, phantom read, lost update, và biết isolation level nào chặn được hiện tượng nào.
- [ ] Nhớ isolation mặc định của PostgreSQL, MySQL InnoDB, Oracle, SQL Server.
- [ ] Biết rằng mặc định Spring chỉ rollback khi gặp `RuntimeException` và `Error`, còn checked exception thì vẫn commit; biết dùng `rollbackFor`, `noRollbackFor`.
- [ ] Giải thích được `readOnly = true` thực sự làm gì khi dùng Hibernate, và vì sao nó không phải cơ chế bảo mật.
- [ ] Phân tích được lỗi `UnexpectedRollbackException: Transaction silently rolled back because it has been marked as rollback-only` và đưa ra cách sửa phù hợp với nghiệp vụ.
- [ ] Biết `@Transactional` trên method private, final, static thì có tác dụng không, và biết Spring 6 đã hỗ trợ protected/package-private khi dùng class-based proxy.
- [ ] Giải thích được vì sao transaction không lan sang thread khác hay method `@Async`, và hậu quả của điều đó.
- [ ] Biết dùng `TransactionTemplate` và biết khi nào nên chọn transaction bằng code thay vì annotation.
- [ ] Giải thích được vì sao không nên gọi I/O chậm (HTTP, gửi mail) bên trong transaction.
- [ ] So sánh được `@Transactional` với `TransactionScope` của .NET, đặc biệt những điểm khác dễ nhầm.

---

## Phần 1: AOP — khái niệm cốt lõi

### 1.1. Bài toán: code "phụ" bị lặp ở khắp nơi

Giả sử bạn có một `OrderService` với vài method nghiệp vụ. Sếp yêu cầu thêm ba thứ:
1. Ghi log thời gian chạy của mọi method.
2. Mọi method ghi dữ liệu phải chạy trong transaction.
3. Chỉ user có quyền `ORDER_WRITE` mới được gọi `placeOrder`.

Nếu viết tay, code sẽ trông như thế này:

```java
public class OrderService {

    public void placeOrder(Order order) {
        long start = System.nanoTime();                  // (1) đo thời gian
        checkPermission("ORDER_WRITE");                  // (3) kiểm tra quyền
        Connection conn = dataSource.getConnection();    // (2) mở transaction
        conn.setAutoCommit(false);
        try {
            // ===== Logic nghiệp vụ thật sự chỉ có 2 dòng =====
            orderRepository.save(order, conn);
            stockRepository.decrease(order.getProductId(), order.getQty(), conn);
            // ==================================================
            conn.commit();
        } catch (Exception e) {
            conn.rollback();
            throw e;
        } finally {
            conn.close();
            log.info("placeOrder took {} ms", (System.nanoTime() - start) / 1_000_000);
        }
    }

    public void cancelOrder(long id) {
        // ... lặp lại y hệt đoạn đo thời gian + transaction + kiểm tra quyền ...
    }
}
```

Có hai vấn đề rõ ràng:
- **Logic nghiệp vụ bị "chôn"**: 2 dòng code thật nằm lẫn giữa 15 dòng code hạ tầng. Người đọc rất khó thấy method này thực sự làm gì.
- **Lặp lại khắp nơi**: 50 method thì 50 lần copy đoạn try/commit/rollback. Muốn đổi cách ghi log thì phải sửa 50 chỗ, và chắc chắn sẽ sót.

Những thứ như log, transaction, phân quyền, cache, đo metrics, retry được gọi là **cross-cutting concerns** (mối quan tâm "cắt ngang"). Gọi vậy vì chúng không thuộc về riêng nghiệp vụ nào, mà cắt ngang qua rất nhiều class và method.

### 1.2. Ý tưởng của AOP: viết một lần, "gắn" vào nhiều chỗ

**AOP (Aspect-Oriented Programming)** cho phép bạn viết phần code hạ tầng **ở một chỗ duy nhất**, rồi khai báo "hãy áp dụng đoạn này cho những method nào". Code nghiệp vụ trở lại sạch sẽ:

```java
@Service
public class OrderService {

    @Transactional                        // transaction: do Spring tự lo
    @PreAuthorize("hasAuthority('ORDER_WRITE')")  // phân quyền: do Spring tự lo
    public void placeOrder(Order order) {
        orderRepository.save(order);
        stockRepository.decrease(order.getProductId(), order.getQty());
    }
}
```

Còn phần đo thời gian, bạn viết một lần trong một class riêng (gọi là **aspect**):

```java
@Aspect
@Component
public class TimingAspect {

    // "Áp dụng cho mọi method public trong package service"
    @Around("execution(public * com.example.service..*(..))")
    public Object measure(ProceedingJoinPoint pjp) throws Throwable {
        long start = System.nanoTime();
        try {
            return pjp.proceed();   // chạy method thật
        } finally {
            log.info("{} took {} ms", pjp.getSignature().toShortString(),
                     (System.nanoTime() - start) / 1_000_000);
        }
    }
}
```

> 💡 **Liên hệ .NET**: đây chính là tư tưởng của **Action Filter** trong ASP.NET Core (`OnActionExecuting` / `OnActionExecuted`) hay **middleware**. Điểm khác: filter của .NET chỉ bọc quanh *action của controller*, còn Spring AOP bọc được quanh *bất kỳ method public nào của bất kỳ bean nào* (service, repository...).

### 1.3. Bộ từ vựng AOP, giải thích qua ví dụ trên

Interviewer hay hỏi định nghĩa các thuật ngữ này. Cách dễ nhớ nhất là gắn mỗi từ vào ví dụ `TimingAspect` vừa viết:

- **Aspect**: *cái class chứa logic cắt ngang*. Ở đây là `TimingAspect`. Một aspect giống như một "module" cho một mối quan tâm (log, transaction...).

- **Join point**: *một điểm trong lúc chương trình chạy mà ta có thể chen logic vào*. Về lý thuyết có nhiều loại: lúc gọi method, lúc gán field, lúc khởi tạo object... Nhưng **Spring AOP chỉ hỗ trợ một loại: lúc thực thi method** (method execution). Vậy với Spring, cứ hiểu "join point = một lần gọi method", ví dụ lần gọi `orderService.placeOrder(...)`.

- **Pointcut**: *biểu thức chọn ra những join point nào sẽ bị can thiệp*. Ở đây là `execution(public * com.example.service..*(..))`, nghĩa là "mọi method public, trả về kiểu gì cũng được, trong package `service` và các package con, nhận tham số gì cũng được". Pointcut giống như câu `WHERE` trong SQL: lọc ra những method cần áp dụng.

- **Advice**: *đoạn code sẽ chạy tại những join point được chọn*, kèm thời điểm chạy (trước, sau, hay bao quanh). Ở đây là method `measure` với `@Around`. Tóm lại: pointcut trả lời câu hỏi "**ở đâu**", advice trả lời câu hỏi "**làm gì và khi nào**".

- **Target**: *object gốc chứa logic nghiệp vụ*, ở đây là instance `OrderService` thật.

- **Proxy**: *object "bọc" bên ngoài target*. Mọi lời gọi đi vào proxy trước, proxy chạy advice rồi mới chuyển tiếp cho target. Đây là trái tim của Spring AOP, sẽ giải thích kỹ ở Phần 3.

- **Weaving** ("đan"): *quá trình gắn aspect vào target*. Spring làm việc này **lúc runtime** bằng cách tạo proxy khi khởi tạo bean. Thư viện AspectJ thì có thể làm lúc compile (sửa thẳng file `.class`).

Bảng tóm tắt để ôn nhanh:

| Thuật ngữ | Một câu dễ nhớ | Trong ví dụ |
|---|---|---|
| Aspect | Class chứa logic cắt ngang | `TimingAspect` |
| Join point | Một lần gọi method (với Spring) | Lần gọi `placeOrder(...)` |
| Pointcut | Bộ lọc chọn method: "ở đâu" | `execution(public * com.example.service..*(..))` |
| Advice | Code chạy tại đó: "làm gì, khi nào" | `measure()` với `@Around` |
| Target | Object nghiệp vụ thật | instance `OrderService` |
| Proxy | Object bọc ngoài target, chặn lời gọi | `OrderService$$SpringCGLIB$$0` |
| Weaving | Quá trình gắn aspect vào target | Spring: tạo proxy lúc runtime |

### 1.4. Spring AOP khác AspectJ thế nào?

Đây là câu hỏi follow-up rất hay gặp, vì nhiều người tưởng hai cái là một.

**AspectJ** là một thư viện AOP "đầy đủ", độc lập với Spring. Nó **sửa trực tiếp bytecode** của class: lúc compile (dùng compiler riêng `ajc`) hoặc lúc class được nạp vào JVM (dùng Java agent). Vì logic advice được chèn thẳng vào bên trong method, AspectJ can thiệp được gần như mọi thứ: method private, constructor, gán field, kể cả object tạo bằng `new` thông thường.

**Spring AOP** đơn giản hơn nhiều: nó **không sửa bytecode** của class của bạn. Nó chỉ tạo một proxy bọc bên ngoài bean. Hệ quả:
- Chỉ can thiệp được khi lời gọi **đi từ bên ngoài, qua proxy**, vào bean.
- Chỉ áp dụng cho **Spring bean** (object do Spring tạo), không áp dụng cho object bạn tự `new`.
- Không can thiệp được method `private` hay `final` (vì proxy không override được chúng).
- Khi một method trong bean gọi method khác **của chính nó** thì không qua proxy, nên advice không chạy. Đây là "self-invocation problem", rất hay bị hỏi (Phần 4).

Đổi lại, Spring AOP không cần compiler đặc biệt hay Java agent, cấu hình đơn giản, và đủ dùng cho 95% nhu cầu (transaction, security, cache, log).

Một điểm gây nhầm lẫn: Spring AOP **mượn cú pháp** của AspectJ (`@Aspect`, `@Around`, biểu thức `execution(...)`, và dùng thư viện `aspectjweaver` để *phân tích* biểu thức pointcut), nhưng **không dùng cơ chế sửa bytecode** của AspectJ. Nên thấy `@Aspect` không có nghĩa là đang dùng AspectJ weaving.

| | Spring AOP | AspectJ |
|---|---|---|
| Cách hoạt động | Tạo proxy bọc ngoài bean lúc runtime | Sửa bytecode lúc compile hoặc lúc nạp class |
| Can thiệp được | Chỉ lời gọi method public từ bên ngoài, trên Spring bean | Gần như mọi thứ: method private, constructor, field, object `new` |
| Gọi nội bộ (`this.method()`) | **Không** chạy advice | Có chạy |
| Cấu hình | Đơn giản, có sẵn trong Spring Boot | Cần compiler `ajc` hoặc Java agent |

**Khi phỏng vấn, trả lời gọn như sau:** *"AOP tách các mối quan tâm cắt ngang như transaction, log, security ra khỏi code nghiệp vụ. Spring AOP hiện thực bằng proxy lúc runtime, nên chỉ chặn được lời gọi method public đi từ ngoài vào qua proxy. Đó cũng là lý do gọi nội bộ trong cùng class thì `@Transactional` không có tác dụng. AspectJ thì sửa bytecode nên không bị giới hạn đó, nhưng cấu hình phức tạp hơn."*

---

## Phần 2: Viết aspect với Spring AOP

Phần 1 đã cho bạn biết AOP là gì. Phần này đi vào chuyện thực hành: viết một aspect thật, chọn loại advice nào, viết pointcut ra sao, và khi có nhiều aspect cùng bọc một method thì cái nào chạy trước.

### 2.1. Bật AOP trong Spring Boot

Trong Spring Boot bạn chỉ cần thêm dependency `spring-boot-starter-aop` (Boot 3.x; ở các bản Boot mới nhất starter này được đổi tên thành `spring-boot-starter-aspectj`). Auto-configuration của Boot sẽ tự bật `@EnableAspectJAutoProxy`, nghĩa là Spring sẽ tự quét các bean có `@Aspect` và tạo proxy cho những bean bị pointcut chọn trúng. Bạn không cần cấu hình gì thêm.

Một aspect là một class bình thường, có hai annotation:
- `@Aspect` nói với Spring rằng "class này chứa advice và pointcut".
- `@Component` (hoặc khai báo bằng `@Bean`) để class đó trở thành Spring bean. Đây là chỗ hay quên: chỉ có `@Aspect` thôi thì Spring không biết tới class đó, aspect sẽ không bao giờ chạy.

### 2.2. Năm loại advice: chạy lúc nào, dùng để làm gì

**Bài toán.** Bạn muốn chen logic vào quanh method `placeOrder`. Nhưng "quanh" có nhiều nghĩa: chen vào *trước* khi method chạy (kiểm tra quyền), *sau khi method chạy thành công* (ghi audit kèm kết quả), *khi method ném lỗi* (gửi cảnh báo), *luôn luôn ở cuối* (dọn dẹp), hay *bao trọn* cả method (đo thời gian, retry). Spring cho bạn 5 loại advice tương ứng với 5 thời điểm đó.

Hãy hình dung method gốc được bọc trong một khối `try/catch/finally`. Mỗi loại advice tương ứng với một vị trí trong khối đó:

```java
// Mô phỏng: proxy chạy các advice quanh method gốc như thế nào
try {
    // @Before chạy ở đây
    Object result = target.placeOrder(order);      // method gốc
    // @AfterReturning chạy ở đây (thấy được result)
    return result;
} catch (Throwable ex) {
    // @AfterThrowing chạy ở đây (thấy được ex), sau đó ex vẫn bị ném tiếp
    throw ex;
} finally {
    // @After chạy ở đây, dù thành công hay lỗi
}
// @Around thì bọc ngoài toàn bộ khối trên, và tự quyết định có gọi method gốc hay không
```

Giải thích từng loại:

1. **`@Before`**: chạy *trước* method gốc. Nó không thể ngăn method chạy, trừ khi nó ném exception (ví dụ kiểm tra quyền thất bại thì ném `AccessDeniedException`, method gốc sẽ không được gọi).

2. **`@AfterReturning`**: chạy *sau khi method trả về bình thường*. Nó đọc được giá trị trả về qua thuộc tính `returning`. Nếu method ném lỗi thì advice này không chạy.

3. **`@AfterThrowing`**: chạy *khi method ném exception*. Nó đọc được exception qua thuộc tính `throwing`. Lưu ý quan trọng: advice này **không "nuốt" được exception**; sau khi nó chạy xong, exception vẫn tiếp tục bị ném ra cho caller. Muốn bắt và xử lý exception thì phải dùng `@Around`.

4. **`@After`**: chạy *luôn luôn* khi method kết thúc, giống khối `finally`. Hợp với việc dọn dẹp (xóa MDC log, giải phóng tài nguyên).

5. **`@Around`**: *bao trọn* method. Đây là loại mạnh nhất: nó nhận một `ProceedingJoinPoint`, và **chính nó quyết định** có gọi method gốc hay không bằng cách gọi `pjp.proceed()`. Nó có thể sửa tham số trước khi gọi, sửa kết quả sau khi gọi, bắt exception, gọi lại nhiều lần (retry), hoặc không gọi gì cả (trả kết quả từ cache).

> ⚠️ Hai lỗi kinh điển với `@Around`:
> - **Quên gọi `proceed()`**: method gốc không bao giờ chạy, và không có lỗi nào báo cho bạn biết.
> - **Gọi `proceed()` nhưng quên `return` kết quả**: caller luôn nhận `null` (hoặc NPE khi kiểu trả về là `int`, `boolean`...).

Tài liệu Spring khuyên dùng **loại advice "yếu nhất" mà đủ dùng**. Ví dụ chỉ cần ghi log trước khi chạy thì dùng `@Before`, đừng dùng `@Around`, vì `@Before` không thể vô tình làm mất lời gọi method gốc.

Bảng tóm tắt:

| Advice | Chạy khi nào | Làm được gì đặc biệt |
|---|---|---|
| `@Before` | Trước khi method gốc chạy | Chặn được method chỉ bằng cách ném exception |
| `@AfterReturning` | Sau khi method trả về bình thường | Đọc được giá trị trả về qua `returning` |
| `@AfterThrowing` | Khi method ném exception | Đọc được exception qua `throwing`, nhưng không nuốt được nó |
| `@After` | Luôn chạy khi method kết thúc, như `finally` | Hợp cho dọn dẹp |
| `@Around` | Bao trọn method | Quyết định có gọi `proceed()` không, sửa tham số, sửa kết quả, bắt exception, retry |

### 2.3. Ví dụ đầy đủ: một aspect thực tế

```java
@Aspect
@Component
@Slf4j
public class PerformanceAspect {

    // Pointcut tái sử dụng: mọi method public trong package service.
    // Method này rỗng, nó chỉ là "cái tên" để các advice tham chiếu tới.
    @Pointcut("execution(public * com.example.app.service..*(..))")
    void serviceLayer() {}

    // Pointcut theo annotation tùy chỉnh: method nào gắn @Timed thì bị chọn
    @Pointcut("@annotation(com.example.app.aop.Timed)")
    void timedMethods() {}

    // Kết hợp pointcut bằng ||, &&, !
    @Around("serviceLayer() || timedMethods()")
    public Object measure(ProceedingJoinPoint pjp) throws Throwable {
        long start = System.nanoTime();
        try {
            return pjp.proceed(); // BẮT BUỘC gọi và return, nếu không method gốc không chạy
        } finally {
            long ms = (System.nanoTime() - start) / 1_000_000;
            log.info("{} took {} ms", pjp.getSignature().toShortString(), ms);
        }
    }

    // Ghi log lỗi: exception vẫn bị ném tiếp cho caller sau khi advice chạy
    @AfterThrowing(pointcut = "serviceLayer()", throwing = "ex")
    public void logError(JoinPoint jp, Exception ex) {
        log.error("Error in {}: {}", jp.getSignature(), ex.getMessage());
    }

    // "Bind" annotation vào tham số của advice: Spring truyền luôn
    // instance @Audited đang gắn trên method, để đọc được audit.action()
    @Before("@annotation(audit)")
    public void audit(JoinPoint jp, Audited audit) {
        log.info("AUDIT action={} args={}", audit.action(), Arrays.toString(jp.getArgs()));
    }
}
```

Annotation tùy chỉnh dùng cho aspect trên:

```java
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME) // BẮT BUỘC RUNTIME, nếu không lúc chạy AOP không thấy annotation
public @interface Audited {
    String action();
}
```

Dùng nó trong service:

```java
@Service
public class OrderService {
    @Audited(action = "PLACE_ORDER")
    public OrderId placeOrder(Order order) { ... }
}
```

**Kết quả chạy** khi controller gọi `orderService.placeOrder(order)` và method mất 12 ms:

```
AUDIT action=PLACE_ORDER args=[Order(id=null, qty=5)]
OrderService.placeOrder(..) took 12 ms
```

Dòng `AUDIT` in trước vì `@Before` chạy trước method gốc. Dòng `took` in sau cùng vì nó nằm trong `finally` của `@Around`. (Về chuyện advice nào bọc ngoài advice nào, xem mục 2.5.)

> ⚠️ Vì sao `@Retention(RUNTIME)` bắt buộc? Mặc định annotation có retention `CLASS`, nghĩa là được ghi vào file `.class` nhưng JVM không nạp vào lúc runtime, nên reflection không đọc được. Spring AOP quyết định áp dụng advice bằng cách đọc annotation lúc runtime, nên annotation thiếu `RUNTIME` thì coi như không tồn tại.

### 2.4. Pointcut expression: cách "chọn" method

**Pointcut expression** là ngôn ngữ nhỏ để mô tả "những method nào bị can thiệp". Mỗi biểu thức bắt đầu bằng một **designator** (từ khóa chỉ loại tiêu chí lọc). Hai designator dùng nhiều nhất là `execution` (lọc theo chữ ký method) và `@annotation` (lọc theo annotation).

**Đọc biểu thức `execution`.** Cú pháp đầy đủ là:

```
execution( [modifier] kiểu-trả-về  [package.Class.]tên-method(tham-số)  [throws ...] )
```

Phần trong ngoặc vuông là tùy chọn. Hai ký tự đại diện:
- `*` khớp **đúng một** phần tử: một kiểu trả về bất kỳ, một tên bất kỳ, một đoạn package bất kỳ.
- `..` khớp **không hoặc nhiều** phần tử: trong package nghĩa là "package này và mọi package con", trong danh sách tham số nghĩa là "bao nhiêu tham số, kiểu gì cũng được".

Đọc thử vài ví dụ:
- `execution(* com.app..*Service.*(..))`: kiểu trả về bất kỳ, class có tên kết thúc bằng `Service` nằm trong `com.app` hoặc package con, method tên bất kỳ, tham số bất kỳ.
- `execution(public void com.app.service.OrderService.cancel(long))`: chính xác method `public void cancel(long)` của `OrderService`.
- `execution(* *(String, ..))`: mọi method có tham số đầu tiên kiểu `String`.

**Các designator khác:**
- `within(com.app.service..*)`: mọi method của mọi class nằm trong package đó. Gọn hơn `execution` khi bạn chỉ quan tâm "class ở đâu".
- `@annotation(org.springframework.transaction.annotation.Transactional)`: mọi method *có gắn* annotation đó.
- `@within(org.springframework.stereotype.Service)`: mọi method của class *có gắn* annotation đó (annotation ở cấp class).
- `bean(*Service)`: theo **tên bean** trong Spring container. Designator này chỉ có trong Spring AOP, AspectJ thuần không có.
- `args(java.lang.String, ..)`: theo **kiểu thực tế lúc runtime** của tham số truyền vào. Khác `execution(* *(String, ..))` ở chỗ `args` xét object thật được truyền vào, còn `execution` xét kiểu khai báo trong chữ ký.
- `this(Type)` / `target(Type)`: `this` khớp khi *proxy* là instance của `Type`, `target` khớp khi *object thật* là instance của `Type`. Hai cái này khác nhau khi dùng JDK proxy (proxy chỉ implement interface, không phải instance của class thật).

| Designator | Ví dụ | Ý nghĩa bằng lời |
|---|---|---|
| `execution` | `execution(* com.app..*Service.*(..))` | Chọn theo chữ ký method: modifier, kiểu trả về, package, class, tên, tham số |
| `within` | `within(com.app.service..*)` | Mọi method của các class nằm trong package này và package con |
| `@annotation` | `@annotation(com.app.aop.Timed)` | Method có gắn annotation này |
| `@within` | `@within(org.springframework.stereotype.Service)` | Method của class có gắn annotation này |
| `bean` | `bean(*Service)` | Bean có tên khớp mẫu (chỉ có trong Spring AOP) |
| `args` | `args(java.lang.String, ..)` | Kiểu thật lúc runtime của tham số khớp mẫu |
| `this` / `target` | `target(com.app.Repo)` | Proxy (`this`) hoặc object thật (`target`) là instance của kiểu này |

> 💡 **Liên hệ .NET**: .NET không có ngôn ngữ pointcut tích hợp sẵn. Với Castle DynamicProxy bạn viết `IInterceptor` rồi tự lọc method bằng code (`IProxyGenerationHook`), còn với filter ASP.NET Core thì bạn gắn attribute lên từng action hoặc đăng ký global. Pointcut của Spring cho phép chọn method theo mẫu tên/package mà không phải đụng vào code của các class đó.

### 2.5. Thứ tự chạy khi có nhiều advice

**Bài toán.** Method `transfer()` có `@Transactional`, đồng thời bị aspect log và aspect security chọn trúng. Ba "lớp vỏ" bọc cùng một method. Lớp nào ở ngoài, lớp nào ở trong? Câu trả lời ảnh hưởng tới hành vi thật: ví dụ nếu retry nằm *bên trong* transaction thì retry vô nghĩa.

**Trường hợp 1: nhiều advice trong cùng một aspect.** Từ Spring 5.2.7, thứ tự là:

1. `@Around` bắt đầu (phần code trước `proceed()`).
2. `@Before`.
3. Method gốc chạy.
4. `@AfterReturning` (nếu thành công) hoặc `@AfterThrowing` (nếu lỗi).
5. `@After`.
6. `@Around` kết thúc (phần code sau `proceed()`).

Nếu một aspect có *hai advice cùng loại* (ví dụ hai `@Before`) áp vào cùng một method thì thứ tự giữa chúng **không xác định**. Cách xử lý là gộp chúng vào một advice, hoặc tách sang hai aspect khác nhau rồi đặt `@Order`.

**Trường hợp 2: nhiều aspect khác nhau.** Dùng `@Order` (hoặc implement `Ordered`) trên class aspect. Quy tắc: **số nhỏ hơn thì ưu tiên cao hơn, tức là nằm ngoài cùng**. Aspect ngoài cùng được "vào" trước tiên và "ra" sau cùng, giống lớp vỏ ngoài cùng của củ hành.

```
  @Order(1) Security ──┐                       vào trước nhất
    @Order(2) Logging ──┐
      Transaction ──┐       (mặc định Ordered.LOWEST_PRECEDENCE, tức nằm trong cùng)
        target.transfer()
      ◀── commit/rollback
    ◀── ghi log
  ◀── ...                                        ra sau cùng
```

Đọc sơ đồ: lời gọi đi qua Security trước (kiểm tra quyền), rồi Logging, rồi Transaction mở transaction, rồi mới tới method thật. Khi method trả về, Transaction commit trước, Logging ghi log sau đó (nên log đã biết transaction commit thành công hay chưa), cuối cùng mới về tới Security.

> 💡 **Hình dung đời thường**: giống búp bê Nga lồng nhau. Con búp bê có số `@Order` nhỏ nhất là con to nhất ở ngoài cùng. Muốn chạm tới con nhỏ nhất (method thật) bạn phải mở lần lượt từ ngoài vào, và khi đóng lại thì đóng từ trong ra.

**Ứng dụng quan trọng: retry phải nằm ngoài transaction.** Giả sử bạn muốn tự động thử lại khi gặp lỗi optimistic locking. Mỗi lần thử phải là **một transaction mới hoàn toàn**, vì transaction cũ đã bị đánh dấu rollback và persistence context đang giữ entity cũ. Vậy aspect retry phải có `@Order` **nhỏ hơn** (ưu tiên cao hơn) transaction interceptor. Vì transaction interceptor mặc định có order `Ordered.LOWEST_PRECEDENCE` (nằm trong cùng), một aspect retry với `@Order(1)` sẽ tự động nằm ngoài. Nếu cần chỉnh thứ tự của chính transaction interceptor thì dùng `@EnableTransactionManagement(order = ...)`. (Code đầy đủ ở câu Q18.)

**Khi phỏng vấn, trả lời gọn như sau:** *"Spring AOP có 5 loại advice: Before, AfterReturning, AfterThrowing, After và Around. Around mạnh nhất vì nó tự quyết định có gọi `proceed()` không, nhưng phải nhớ gọi và return kết quả. Pointcut chọn method bằng `execution` theo chữ ký hoặc `@annotation` theo annotation, và annotation tùy chỉnh phải có retention RUNTIME. Khi có nhiều aspect, `@Order` nhỏ hơn thì nằm ngoài hơn; ví dụ retry phải nằm ngoài transaction để mỗi lần thử là một transaction mới."*

---

## Phần 3: JDK dynamic proxy vs CGLIB

### 3.1. Bài toán: làm sao "chen" code vào một object mà không sửa class của nó?

Ở Phần 1 ta nói Spring tạo một **proxy** bọc ngoài bean. Câu hỏi tự nhiên: proxy đó là gì về mặt kỹ thuật? `OrderService` là class bạn viết, đã compile xong. Spring làm cách nào tạo ra một object "trông giống hệt" `OrderService` (để inject được vào chỗ cần `OrderService`), nhưng mỗi lần gọi method thì chạy thêm advice?

Trong Java chỉ có hai cách để một object "đóng vai" một kiểu khác:
1. **Implement cùng interface**: nếu `OrderService` là interface, ta tạo một class khác cũng implement `OrderService`. Đây là cách của **JDK dynamic proxy**.
2. **Kế thừa class**: tạo một class con của `OrderServiceImpl`, override các method. Đây là cách của **CGLIB**.

Cả hai đều tạo class **lúc runtime** (không có file `.java` nào cho class proxy), nên gọi là "dynamic".

```
  Client ──▶ [ Proxy ] ──chuỗi advice──▶ [ Target bean ]
              ▲
              │ JDK proxy:  class $Proxy42 implements OrderService
              │ CGLIB:      class OrderServiceImpl$$SpringCGLIB$$0 extends OrderServiceImpl
```

### 3.2. JDK dynamic proxy: tự viết một cái để hiểu bản chất

JDK có sẵn class `java.lang.reflect.Proxy`. Bạn đưa cho nó một danh sách interface và một **`InvocationHandler`** (một hàm sẽ được gọi mỗi khi có ai gọi bất kỳ method nào trên proxy). JDK sẽ sinh ra lúc runtime một class mới implement các interface đó, và mọi method của class mới đều chỉ làm một việc: chuyển lời gọi sang `InvocationHandler`.

```java
public interface Greeter { String greet(String name); }

public class SimpleGreeter implements Greeter {
    public String greet(String name) { return "Hello " + name; }
}

public class ProxyDemo {
    public static void main(String[] args) {
        Greeter target = new SimpleGreeter();          // object thật

        Greeter proxy = (Greeter) Proxy.newProxyInstance(
            Greeter.class.getClassLoader(),
            new Class<?>[]{Greeter.class},              // proxy sẽ implement interface này
            (p, method, methodArgs) -> {                // InvocationHandler
                System.out.println("before " + method.getName());   // đây chính là "advice"
                Object result = method.invoke(target, methodArgs);  // gọi sang object thật
                System.out.println("after");
                return result;
            });

        System.out.println(proxy.greet("Duc"));
        System.out.println(proxy.getClass());
    }
}
```

**Kết quả chạy:**

```
before greet
after
Hello Duc
class jdk.proxy1.$Proxy0
```

Giải thích: gọi `proxy.greet("Duc")` không chạy thẳng `SimpleGreeter.greet`, mà chạy lambda `InvocationHandler`. Lambda in `before greet`, rồi tự gọi method thật trên `target`, in `after`, rồi trả kết quả. Dòng cuối cho thấy class của proxy là một class do JDK sinh ra (tên cụ thể tùy phiên bản JDK). Spring AOP với JDK proxy làm đúng như vậy, chỉ khác là trong `InvocationHandler` nó chạy cả chuỗi advice thay vì hai dòng `println`.

**Giới hạn của JDK proxy**: class `$Proxy0` implement `Greeter` nhưng **không phải** là `SimpleGreeter`. Nên:
- Target bắt buộc phải implement ít nhất một interface.
- Chỗ nào inject theo **class cụ thể** (`@Autowired SimpleGreeter g`) sẽ lỗi, vì bean trong container là `$Proxy0`, không phải `SimpleGreeter`. Spring báo `BeanNotOfRequiredTypeException`.

### 3.3. CGLIB: proxy bằng cách sinh class con

**CGLIB** (Code Generation Library) sinh bytecode cho một **class con** của class target lúc runtime, và override các method để chạy advice. Vì proxy là class con, nó *là* `OrderServiceImpl` theo nghĩa kế thừa, nên inject theo class cụ thể hay theo interface đều được.

Đổi lại, CGLIB có những giới hạn của kế thừa:
- Class target **không được `final`** (không kế thừa được).
- Method **`final`** hoặc **`private`** không override được, nên advice không áp vào đó (chi tiết và cái bẫy NullPointerException ở Phần 10).

Hai chi tiết kỹ thuật hay bị hỏi:
- **Constructor**: tạo class con thì bình thường phải gọi constructor của class cha. Spring dùng thư viện **Objenesis** để tạo instance proxy *mà không gọi constructor* (khi JVM cho phép). Nhờ vậy constructor của bạn không bị chạy hai lần (một lần cho target, một lần cho proxy). Hệ quả phụ: các field của *instance proxy* đều là `null`, vì proxy chỉ là cái vỏ, mọi lời gọi được chuyển sang target.
- **Thư viện**: Spring không dùng CGLIB gốc mà **đóng gói lại (repackage)** nó trong `org.springframework.cglib`, nằm sẵn trong `spring-core`. Bạn không cần thêm dependency nào.

### 3.4. Spring chọn loại nào?

- **Spring Framework thuần**: nếu bean implement ít nhất một interface thì dùng JDK proxy; nếu không có interface thì dùng CGLIB.
- **Spring Boot 2.0 trở lên**: **mặc định luôn dùng CGLIB**, kể cả khi bean có interface (`spring.aop.proxy-target-class=true`).

**Vì sao Boot chọn CGLIB?** Để tránh một lỗi rất khó hiểu với người mới: bạn có `OrderServiceImpl implements OrderService`, rồi ở đâu đó inject `@Autowired OrderServiceImpl service`. Với JDK proxy, bean thật trong container là `$Proxy42 implements OrderService`, không phải `OrderServiceImpl`, nên ứng dụng không khởi động được. Hơn nữa lỗi chỉ xuất hiện khi bean đó *bị proxy* (ví dụ vừa thêm `@Transactional`), nên thêm một annotation là ứng dụng hỏng ở chỗ không liên quan. CGLIB loại bỏ hẳn lớp lỗi này.

| Tiêu chí | JDK dynamic proxy | CGLIB |
|---|---|---|
| Cơ chế | `java.lang.reflect.Proxy` + `InvocationHandler`; proxy implement interface của target | Sinh bytecode class con của target, override method |
| Yêu cầu | Target phải implement interface | Class không `final`; method cần chặn không `final`/`private` |
| Inject được theo | Chỉ theo interface; inject theo class cụ thể sẽ lỗi `BeanNotOfRequiredTypeException` | Cả class cụ thể lẫn interface |
| Constructor | Không liên quan | Spring dùng Objenesis để tạo proxy mà không gọi constructor của class cha (khi có thể) |
| Thư viện | Có sẵn trong JDK | Spring đóng gói lại trong `org.springframework.cglib` (thuộc spring-core) |
| Mặc định | Spring Framework thuần: dùng khi bean có interface | **Spring Boot 2.0+: mặc định** (`spring.aop.proxy-target-class=true`) |

**Kiểm tra trong code** bean nào đang là proxy (hữu ích khi debug "vì sao advice không chạy"):
- `AopUtils.isAopProxy(bean)`: bean có phải proxy AOP không.
- `AopUtils.isCglibProxy(bean)`: có phải proxy CGLIB không.
- `AopUtils.getTargetClass(bean)`: class thật nằm sau proxy.
- `AopTestUtils.getTargetObject(bean)`: lấy object thật (dùng trong test).

Hoặc đơn giản in `bean.getClass()`: thấy `$$SpringCGLIB$$` trong tên (Spring 6; Spring 5 là `$$EnhancerBySpringCGLIB$$`) là CGLIB proxy, thấy `$Proxy` là JDK proxy.

> 💡 **Liên hệ .NET**: `DispatchProxy` của .NET tương đương JDK dynamic proxy (chỉ proxy được interface). **Castle DynamicProxy** (thư viện Moq, Autofac interceptor dùng bên dưới) tương đương CGLIB khi tạo class proxy, và có cùng giới hạn: chỉ chặn được method `virtual`. Khác biệt lớn: trong C# method mặc định **không** virtual nên phải khai báo `virtual` mới chặn được, còn trong Java method mặc định **có thể override**, nên CGLIB chặn được hầu hết method mà không cần làm gì.

**Khi phỏng vấn, trả lời gọn như sau:** *"JDK dynamic proxy tạo lúc runtime một class implement cùng interface với target và chuyển mọi lời gọi qua `InvocationHandler`, nên target phải có interface và chỉ inject được theo interface. CGLIB sinh class con của target và override method, nên inject theo class được, nhưng không chặn được class hoặc method final và private. Spring Boot từ 2.0 mặc định dùng CGLIB để tránh lỗi inject theo class cụ thể bị `BeanNotOfRequiredTypeException`. Cả hai đều ủy quyền lời gọi sang một object target riêng, nên cả hai đều bị self-invocation problem."*

---

## Phần 4: Self-invocation problem

> Đây là một trong những câu hỏi Spring **hay gặp nhất** ở vòng senior. Hiểu kỹ phần này thì bạn trả lời được luôn cả loạt câu: "vì sao `@Transactional` không chạy", "vì sao `@Async` không chạy", "vì sao `@Cacheable` không cache"...

### 4.1. Hiện tượng: `@Transactional` "tự nhiên" không có tác dụng

Xét đoạn code sau. Yêu cầu: import một danh sách đơn hàng, **mỗi đơn chạy trong một transaction riêng**, để đơn nào lỗi thì chỉ đơn đó bị rollback, các đơn khác vẫn được lưu.

```java
@Service
public class OrderService {

    public void importOrders(List<Order> orders) {
        for (Order o : orders) {
            try {
                importOne(o);          // gọi method của chính class này
            } catch (Exception e) {
                log.warn("Bỏ qua đơn {}: {}", o.getId(), e.getMessage());
            }
        }
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)  // mong muốn: mỗi đơn 1 transaction
    public void importOne(Order o) {
        orderRepository.save(o);
        if (o.getQty() <= 0) throw new IllegalArgumentException("qty không hợp lệ");
    }
}
```

Nhìn qua thì đúng. Nhưng chạy thật thì `@Transactional` trên `importOne` **hoàn toàn bị bỏ qua**: không có transaction nào được mở. Mỗi lệnh `save` tự commit ngay (auto-commit), nên đơn bị lỗi `qty <= 0` *vẫn được lưu vào DB* vì `save` đã chạy trước khi ném exception. Không có lỗi, không có cảnh báo nào cả.

### 4.2. Vì sao? Đi từng bước theo đường đi của lời gọi

Nhớ lại Phần 3: khi một bean có `@Transactional`, thứ Spring inject cho người khác dùng **không phải object `OrderService` của bạn**, mà là một **proxy** bọc bên ngoài nó. Trong bộ nhớ có hai object:

```
   ┌──────────────────────────┐          ┌──────────────────────────┐
   │  Proxy (do Spring tạo)   │  ──────▶ │  OrderService (target)   │
   │  biết về @Transactional  │          │  object thật của bạn     │
   └──────────────────────────┘          └──────────────────────────┘
```

Chỉ **proxy** mới biết mở/commit/rollback transaction. Object thật của bạn không biết gì về transaction cả.

Giờ theo dõi lời gọi `orderService.importOrders(list)` từ controller:

1. Controller giữ biến `orderService`, nhưng biến này thực chất trỏ tới **proxy**. Lời gọi đi vào proxy.
2. Proxy kiểm tra: `importOrders` có `@Transactional` không? **Không.** Vậy proxy chuyển thẳng lời gọi sang object thật.
3. Bây giờ ta đang ở **bên trong object thật**. Dòng `importOne(o)` thực chất là `this.importOne(o)`. Mà `this` ở đây là gì? Là **chính object thật**, không phải proxy.
4. Vì vậy `importOne` được gọi trực tiếp như một method Java bình thường. Lời gọi **không đi qua proxy**, nên không ai đọc annotation `@Transactional`, không có transaction nào được mở.

```
Controller ──▶ Proxy.importOrders()  ──▶  target.importOrders()
                (không có @Tx,                    │
                 chuyển tiếp luôn)                └──▶ this.importOne()
                                                       (target gọi chính nó,
                                                        proxy không hề biết)
```

> 💡 **Hình dung đời thường**: proxy giống **lễ tân** của một công ty. Khách bên ngoài muốn gặp nhân viên thì phải qua lễ tân, lễ tân sẽ kiểm tra thẻ, ghi sổ (tức là chạy advice). Nhưng khi hai nhân viên *trong cùng phòng* nói chuyện với nhau, họ không đi ra ngoài qua lễ tân. Lễ tân không biết cuộc nói chuyện đó, nên không có kiểm tra, không có ghi sổ.

**"Nhưng Spring Boot dùng CGLIB, proxy là class con, gọi `this` lẽ ra phải vào method override của proxy chứ?"** Đây là follow-up hay gặp. Câu trả lời: proxy CGLIB của Spring đúng là một class con, nhưng nó **không** gọi `super.importOne()`. Nó giữ một tham chiếu tới **một object target riêng biệt** và gọi `target.importOne()`. Vì code của bạn chạy bên trong object target đó, `this` vẫn là target. Kết quả y như với JDK proxy.

(Ngoại lệ duy nhất cần biết: class `@Configuration` ở "full mode". Ở đó CGLIB nâng cấp *chính class đó*, nên các lời gọi `@Bean` nội bộ vẫn bị chặn. Đó là lý do gọi `dataSource()` hai lần trong `@Configuration` vẫn trả về cùng một bean. Xem file `04-spring-core/01-ioc-di-bean.md`.)

**Mọi annotation chạy bằng proxy đều bị vấn đề này**: `@Transactional`, `@Async`, `@Cacheable`, `@Retryable`, `@PreAuthorize`, `@CircuitBreaker` của Resilience4j, và aspect tự viết.

### 4.3. Cách khắc phục

**Cách 1 (nên dùng): tách method ra một bean khác.** Lời gọi khi đó bắt buộc phải đi qua proxy của bean kia.

```java
@Service
@RequiredArgsConstructor
public class OrderImportService {
    private final OrderService orderService;   // Spring inject PROXY vào đây

    public void importOrders(List<Order> orders) {
        for (Order o : orders) {
            try {
                orderService.importOne(o);     // đi qua proxy → @Transactional có tác dụng
            } catch (Exception e) {
                log.warn("Bỏ qua đơn {}", o.getId());
            }
        }
    }
}
```

Đây là cách được khuyên dùng vì nó còn làm thiết kế rõ hơn: một class điều phối (import), một class xử lý từng đơn.

**Cách 2: dùng `TransactionTemplate` (quản lý transaction bằng code).** Không phụ thuộc proxy nên gọi ở đâu cũng được. Hợp khi bạn muốn kiểm soát ranh giới transaction thật rõ ràng trong cùng một method.

```java
@Service
@RequiredArgsConstructor
public class OrderService {
    private final TransactionTemplate txTemplate;

    public void importOrders(List<Order> orders) {
        txTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        for (Order o : orders) {
            try {
                txTemplate.executeWithoutResult(status -> importOne(o)); // mỗi đơn 1 transaction
            } catch (Exception e) {
                log.warn("Bỏ qua đơn {}", o.getId());
            }
        }
    }

    private void importOne(Order o) { ... }   // không cần @Transactional nữa
}
```

> ⚠️ `TransactionTemplate` là bean singleton dùng chung. Gọi `setPropagationBehavior` trên nó sẽ ảnh hưởng mọi chỗ khác đang dùng. Trong code thật nên tạo một instance riêng: `new TransactionTemplate(transactionManager)` rồi mới set.

**Cách 3: tự inject chính mình.** Inject proxy của chính bean vào bean, rồi gọi qua biến đó. Từ Spring Boot 2.6, vòng phụ thuộc bị cấm mặc định, nên phải inject kiểu "lười" bằng `ObjectProvider` (hoặc `@Lazy`):

```java
@Service
public class OrderService {
    private final ObjectProvider<OrderService> self;

    public OrderService(ObjectProvider<OrderService> self) { this.self = self; }

    public void importOrders(List<Order> orders) {
        OrderService proxy = self.getObject();  // lấy proxy của chính mình
        orders.forEach(proxy::importOne);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void importOne(Order o) { ... }
}
```

Chạy được, nhưng dễ gây khó hiểu cho người đọc sau. Chỉ nên dùng khi thật sự không tách class được.

**Cách 4: `AopContext.currentProxy()`.** Bật `@EnableAspectJAutoProxy(exposeProxy = true)`, rồi gọi `((OrderService) AopContext.currentProxy()).importOne(o)`. Ít dùng vì code nghiệp vụ bị dính chặt vào API của Spring AOP.

**Cách 5: chuyển sang AspectJ weaving** (`@EnableTransactionManagement(mode = AdviceMode.ASPECTJ)`). Vì AspectJ sửa thẳng bytecode nên gọi nội bộ cũng chạy advice. Nhưng phải cấu hình compiler hoặc Java agent, nên hiếm khi đáng.

**Khi phỏng vấn, trả lời gọn như sau:** *"`@Transactional` hoạt động nhờ proxy bọc ngoài bean. Khi method A gọi method B trong cùng class, lời gọi đi qua `this`, tức object thật, không qua proxy, nên interceptor transaction không chạy. Điều này đúng cả với CGLIB vì proxy ủy quyền cho một target riêng. Cách tốt nhất là tách B sang bean khác; hoặc dùng `TransactionTemplate` nếu muốn quản lý transaction bằng code. Lỗi này cũng xảy ra với `@Async`, `@Cacheable`, `@Retryable`."*

---

## Phần 5: @Transactional hoạt động thế nào

### 5.1. Bài toán: transaction viết tay và vấn đề "truyền connection"

Nhớ lại đoạn code viết tay ở Phần 1. Ngoài chuyện lặp code, còn một vấn đề tinh tế hơn: để `orderRepository.save()` và `stockRepository.decrease()` chạy **trong cùng một transaction**, cả hai phải dùng **cùng một `Connection`**. Trong code viết tay, ta phải truyền `conn` làm tham số cho từng repository. Nếu repository gọi tiếp sang repository khác, lại phải truyền tiếp. Rất phiền và dễ sai.

`@Transactional` giải quyết cả hai chuyện:
1. Code mở/commit/rollback được đặt vào một interceptor dùng chung (nhờ proxy, Phần 3).
2. Connection không cần truyền qua tham số nữa, mà được "cất" vào một chỗ gắn với **thread hiện tại**. Repository nào chạy trên thread đó cũng tự lấy ra được đúng connection ấy.

Chỗ "cất" đó là **`ThreadLocal`**: một biến mà mỗi thread có một bản giá trị riêng. Thread A cất connection A, thread B cất connection B, không ai thấy của ai.

> 💡 **Hình dung đời thường**: mỗi nhân viên ngân hàng (thread) có một ngăn kéo riêng (ThreadLocal). Khi bắt đầu phục vụ một khách (transaction), nhân viên lấy một cuốn sổ giao dịch (connection) bỏ vào ngăn kéo của mình. Trong suốt quá trình, mọi thao tác (repository) cứ mở ngăn kéo của chính nhân viên đó ra là có đúng cuốn sổ, không cần ai đưa tay cho. Nhân viên khác có ngăn kéo khác, nên không bao giờ dùng nhầm sổ.

### 5.2. Từng bước khi gọi một method @Transactional

Giả sử controller gọi `orderService.placeOrder(order)`, và `placeOrder` có `@Transactional`. Đây là những gì xảy ra:

```
 Controller
   │  orderService.placeOrder(order)
   ▼
 Proxy (CGLIB)
   │
   ▼
 TransactionInterceptor.invoke()                     (kế thừa TransactionAspectSupport)
   │  1. Đọc TransactionAttribute (propagation, isolation, timeout, readOnly, rollback rules)
   │     từ AnnotationTransactionAttributeSource (có cache)
   │  2. Chọn TransactionManager (bean duy nhất/@Primary, hoặc @Transactional("txName"))
   │  3. tm.getTransaction(definition) ──▶ lấy connection, setAutoCommit(false),
   │                                        bind vào TransactionSynchronizationManager (ThreadLocal)
   │  4. invocation.proceed() ──▶ target.placeOrder()  (repository lấy connection từ ThreadLocal)
   │  5a. Thành công       ──▶ tm.commit(status)
   │  5b. Có exception     ──▶ rollbackOn(ex)? tm.rollback(status) : tm.commit(status); ném lại ex
   ▼
 Trả kết quả cho Controller
```

Giải thích từng bước:

1. **Đọc cấu hình transaction.** Lời gọi đi vào proxy, proxy chuyển cho **`TransactionInterceptor`** (chính là một advice kiểu `@Around` do Spring viết sẵn). Interceptor hỏi `AnnotationTransactionAttributeSource`: "method này có `@Transactional` không, với thuộc tính gì?". Kết quả là một **`TransactionAttribute`** chứa propagation, isolation, timeout, readOnly, các quy tắc rollback. Kết quả này được cache lại, nên lần gọi sau không phải đọc annotation bằng reflection nữa.

2. **Chọn transaction manager.** **`PlatformTransactionManager`** là interface "biết cách" mở/commit/rollback cho một công nghệ cụ thể (JDBC, JPA...). Nếu ứng dụng chỉ có một transaction manager thì dùng nó; nếu có nhiều thì dùng cái `@Primary`, hoặc cái được chỉ định bằng `@Transactional("tenManager")`.

3. **Mở transaction.** Interceptor gọi `tm.getTransaction(definition)`. Với JDBC, transaction manager lấy một connection từ pool, gọi `setAutoCommit(false)` (từ giờ các câu SQL không tự commit nữa), rồi **gắn connection đó vào `TransactionSynchronizationManager`**, tức là cất vào ThreadLocal của thread hiện tại. Nếu đã có transaction đang chạy trên thread này thì bước này xử lý khác đi tùy propagation (Phần 6).

4. **Chạy method thật.** Interceptor gọi `invocation.proceed()`, tức là gọi `placeOrder` trên target. Bên trong, khi repository (JdbcTemplate, JPA `EntityManager`...) cần connection, nó hỏi `TransactionSynchronizationManager` và nhận lại đúng connection đã mở ở bước 3. Nhờ vậy mọi câu SQL trong method đều nằm trong một transaction mà không ai phải truyền connection.

5. **Kết thúc.**
   - **5a.** Method trả về bình thường: interceptor gọi `tm.commit(status)`.
   - **5b.** Method ném exception: interceptor kiểm tra quy tắc rollback (mặc định chỉ rollback với `RuntimeException` và `Error`, xem Phần 8). Nếu khớp thì `tm.rollback(status)`, không khớp thì vẫn `tm.commit(status)`. Dù thế nào, exception vẫn được ném lại cho caller.
   - Cuối cùng connection được gỡ khỏi ThreadLocal và trả về pool.

> ⚠️ Vì trạng thái transaction nằm trong ThreadLocal, **transaction gắn chặt với thread**. Code chạy trên thread khác (`@Async`, `CompletableFuture`, `parallelStream`) không thấy transaction này. Đây là gốc rễ của nhiều lỗi ở Phần 10.

### 5.3. Các thành phần chính

- **`PlatformTransactionManager`** (cho code imperative, chạy blocking) và **`ReactiveTransactionManager`** (cho code reactive). Cả hai mở rộng một interface đánh dấu chung là `TransactionManager`. Các implementation hay gặp:
  - `DataSourceTransactionManager`: cho JDBC thuần, MyBatis.
  - `JdbcTransactionManager` (Spring 5.3+): giống trên nhưng thêm dịch exception SQL sang exception của Spring (`DataAccessException`).
  - `JpaTransactionManager`: cho JPA/Hibernate. Spring Boot tự cấu hình cái này khi có JPA trên classpath.
  - `JtaTransactionManager`: cho transaction phân tán (XA) trải qua nhiều resource.
  - `R2dbcTransactionManager`: cho reactive với R2DBC.
- **`TransactionSynchronizationManager`**: giữ các resource của transaction (connection, `EntityManager`) và các callback đồng bộ (ví dụ "chạy cái này sau khi commit") trong **ThreadLocal**.
- **`TransactionDefinition`**: mô tả transaction *muốn* tạo (propagation, isolation, timeout, readOnly). **`TransactionStatus`**: đại diện cho transaction *đang chạy*, cho phép hỏi "có phải transaction mới không" hoặc đánh dấu `setRollbackOnly()`.

Spring Boot tự bật quản lý transaction qua `TransactionAutoConfiguration`, nên bạn **không cần** viết `@EnableTransactionManagement`.

### 5.4. Đặt @Transactional ở đâu

- **Đặt ở tầng service**, vì service là ranh giới của một use case (một "đơn vị công việc"). Một use case như "đặt lệnh" thường gồm nhiều lần gọi repository, và tất cả phải thành công hoặc cùng thất bại. Đặt ở repository thì mỗi lần gọi là một transaction riêng, không nguyên tử. Đặt ở controller thì transaction kéo dài quá lâu (cả lúc validate input, serialize response).
- **Đặt trên class**: áp dụng cho mọi method public (và từ Spring 6, cả protected/package-private khi dùng class-based proxy). Annotation trên method sẽ **ghi đè** annotation trên class.
- **Dùng đúng annotation**: nên dùng `org.springframework.transaction.annotation.Transactional` vì đủ thuộc tính. Spring cũng hiểu `jakarta.transaction.Transactional`, nhưng annotation đó có thuộc tính khác tên (`rollbackOn`, `dontRollbackOn`) và **không có** `readOnly`, `isolation`, `timeout`. IDE tự import nhầm cái này là chuyện thường gặp.
- **Spring Data JPA**: `SimpleJpaRepository` (implementation mặc định của mọi repository interface) đã có sẵn `@Transactional(readOnly = true)` ở cấp class và `@Transactional` trên các method ghi (`save`, `delete`...). Vì vậy gọi `repo.save()` một mình, không có transaction bên ngoài, vẫn chạy trong một transaction ngắn của riêng nó.

**Khi phỏng vấn, trả lời gọn như sau:** *"`@Transactional` được hiện thực bằng proxy. Proxy chuyển lời gọi cho `TransactionInterceptor`; interceptor đọc thuộc tính transaction, chọn `PlatformTransactionManager`, mở transaction và gắn connection vào `TransactionSynchronizationManager`, vốn là ThreadLocal. Repository trong method lấy connection từ đó nên tự động chung transaction. Method thành công thì commit, ném RuntimeException hoặc Error thì rollback. Vì dựa trên ThreadLocal nên transaction gắn với thread, không sang được thread khác."*

---

## Phần 6: Propagation

### 6.1. Bài toán: method transactional gọi method transactional khác

Trong ứng dụng thật, method `@Transactional` gọi sang method `@Transactional` của bean khác là chuyện thường xuyên. Ví dụ:

```java
@Transactional
public void placeOrder(Order o) {          // OrderService
    orderRepo.save(o);
    paymentService.charge(o);              // PaymentService.charge() cũng có @Transactional
}
```

Khi `charge()` được gọi, trên thread hiện tại **đã có** một transaction do `placeOrder()` mở. Vậy `charge()` nên làm gì?
- Tham gia vào transaction đang có, để nếu thanh toán lỗi thì đơn hàng cũng không được lưu?
- Hay mở một transaction riêng, để kết quả thanh toán độc lập với đơn hàng?
- Hay từ chối chạy?

**Propagation** (cách lan truyền) chính là câu trả lời cho câu hỏi đó: *"khi method transactional được gọi, mà trên thread đã có (hoặc chưa có) transaction, thì phải làm gì?"* Bạn khai báo bằng `@Transactional(propagation = Propagation.XXX)` trên method **được gọi**.

> ⚠️ Mọi thứ trong Phần 6 chỉ có tác dụng khi lời gọi **đi qua proxy**, tức là gọi sang method của một **bean khác**. Gọi nội bộ trong cùng class thì propagation của method được gọi bị bỏ qua hoàn toàn (Phần 4).

### 6.2. Hai khái niệm nền: transaction vật lý và transaction logic

Trước khi đi vào từng loại, cần phân biệt hai khái niệm, vì nếu không thì REQUIRED, REQUIRES_NEW, NESTED sẽ rất khó hiểu:

- **Physical transaction** (transaction vật lý): transaction *thật* ở database. Nó tương ứng với một connection, bắt đầu khi `setAutoCommit(false)` và kết thúc bằng một lần `COMMIT` hoặc `ROLLBACK` gửi xuống DB.
- **Logical transaction** (transaction logic): "phạm vi transaction" của từng method có `@Transactional`. Mỗi method transactional có một phạm vi logic riêng, nhưng **nhiều phạm vi logic có thể dùng chung một transaction vật lý**.

Với REQUIRED lồng nhau, `placeOrder()` và `charge()` mỗi cái có một phạm vi logic, nhưng chỉ có **một** transaction vật lý (một connection, một lần commit). Chỉ phạm vi ngoài cùng (người đã thật sự mở transaction vật lý) mới có quyền commit hoặc rollback thật. Phạm vi bên trong mà gặp lỗi thì chỉ có thể **đánh dấu "rollback-only"** lên transaction vật lý chung, và khi phạm vi ngoài cố commit thì sẽ bị rollback (Phần 9).

> 💡 **Hình dung đời thường**: transaction vật lý là **một chuyến xe**. REQUIRED nghĩa là "có xe đang chạy thì lên chung xe, chưa có thì gọi xe mới". Người gọi xe (method ngoài cùng) là người quyết định khi nào xe tới đích (commit). Hành khách đi ké (method bên trong) không lái được xe; nếu thấy có chuyện, họ chỉ có thể bấm chuông báo "chuyến này hỏng rồi" (rollback-only). REQUIRES_NEW nghĩa là "dừng chuyến hiện tại lại bên đường, gọi một chiếc xe khác cho riêng tôi, tôi đi xong thì chuyến cũ chạy tiếp".

### 6.3. REQUIRED (mặc định): dùng chung một transaction

**Quy tắc.** Nếu đã có transaction thì tham gia vào nó. Nếu chưa có thì tạo mới. Đây là mặc định, khi bạn chỉ viết `@Transactional`.

**Tình huống: đặt lệnh gồm lưu đơn, giữ hàng, thanh toán.** Cả ba phải thành công hoặc cùng thất bại.

```java
@Service @RequiredArgsConstructor
public class OrderService {
    private final OrderRepository orderRepo;
    private final StockService stockService;
    private final PaymentService paymentService;

    @Transactional                                // REQUIRED
    public void placeOrder(Order o) {
        orderRepo.save(o);                        // (1)
        stockService.reserve(o);                  // (2) @Transactional REQUIRED ở bean khác
        paymentService.charge(o);                 // (3) @Transactional REQUIRED, ném lỗi "thẻ hết hạn"
    }
}
```

**Diễn biến từng bước:**

1. Controller gọi `placeOrder()`. Chưa có transaction nào trên thread, nên transaction manager **mở transaction vật lý T1**, lấy connection C1.
2. `orderRepo.save(o)` chạy INSERT trên C1. Chưa commit.
3. `stockService.reserve(o)` được gọi qua proxy. Interceptor thấy đã có T1, propagation REQUIRED, nên **tham gia T1**. Không mở connection mới. UPDATE tồn kho chạy trên C1.
4. `paymentService.charge(o)` cũng tham gia T1, rồi ném `PaymentDeclinedException` (một RuntimeException).
5. Interceptor của `charge()` thấy exception. Nhưng `charge()` không phải người mở T1, nên nó **không rollback thật**, mà **đánh dấu T1 là rollback-only**, rồi ném exception tiếp lên.
6. Exception đi lên tới `placeOrder()`, không ai bắt, nên lan ra interceptor của `placeOrder()`. Đây là người mở T1, nên nó **rollback T1 thật**.
7. **Kết quả trong DB**: không có đơn hàng, tồn kho không bị trừ, không có thanh toán. Mọi thứ như chưa từng xảy ra. Đây chính là điều ta muốn.

```
placeOrder()  ─── mở T1 (C1) ─────────────────────────────────────── ROLLBACK T1
   ├─ save order          (C1)
   ├─ reserve()  ── tham gia T1 ──
   └─ charge()   ── tham gia T1 ── lỗi! đánh dấu rollback-only ──▶ exception lan lên
```

### 6.4. REQUIRES_NEW: tạm dừng transaction cũ, mở transaction mới hoàn toàn

**Quy tắc.** Luôn tạo một transaction vật lý **mới**, trên một connection **mới**. Nếu đang có transaction thì **suspend** (tạm treo) nó lại: gỡ connection cũ khỏi ThreadLocal và cất sang một bên. Khi method REQUIRES_NEW kết thúc (commit hoặc rollback transaction của riêng nó), transaction cũ được **resume** (khôi phục) và chạy tiếp.

**Tình huống: ghi log audit phải được lưu kể cả khi giao dịch chính thất bại.** Yêu cầu của bộ phận kiểm toán: mọi lần *thử* chuyển tiền đều phải có dấu vết, kể cả lần thất bại.

```java
@Service
@RequiredArgsConstructor
public class AuditService {
    private final AuditRepository repo;

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void record(String action, String detail) {
        repo.save(new AuditLog(action, detail)); // commit độc lập với transaction của người gọi
    }
}

@Service
@RequiredArgsConstructor
public class TransferService {
    private final AuditService audit; // bean khác, nên lời gọi đi qua proxy
    private final AccountRepository accounts;

    @Transactional
    public void transfer(long from, long to, BigDecimal amount) {
        audit.record("TRANSFER_ATTEMPT", from + "->" + to);
        accounts.debit(from, amount);
        accounts.credit(to, amount);      // giả sử ném lỗi: tài khoản đích bị khóa
    }
}
```

**Diễn biến từng bước:**

1. `transfer()` được gọi. Mở **T1** trên connection **C1**.
2. `audit.record()` được gọi qua proxy với REQUIRES_NEW. Transaction manager **suspend T1**: gỡ C1 khỏi ThreadLocal, cất tạm. C1 **vẫn đang bị giữ** (chưa trả về pool), vì T1 chưa kết thúc.
3. Mở **T2** trên connection mới **C2** lấy từ pool. INSERT audit log chạy trên C2.
4. `record()` kết thúc bình thường. **T2 commit**. C2 trả về pool. Bản ghi audit **đã nằm vĩnh viễn trong DB**.
5. **Resume T1**: gắn C1 trở lại ThreadLocal.
6. `debit` chạy trên C1. `credit` ném exception.
7. Interceptor của `transfer()` **rollback T1**. Việc trừ tiền bị hủy.
8. **Kết quả trong DB**: tiền không bị chuyển, nhưng **bản ghi audit "TRANSFER_ATTEMPT" vẫn còn**. Đúng yêu cầu.

```
transfer()  ── T1 (C1) ──┐ suspend                       resume ┌── debit ── credit lỗi ── ROLLBACK T1
                         │                                       │
audit.record()           └── T2 (C2) ── insert audit ── COMMIT ──┘
                                                    (audit đã lưu vĩnh viễn)
```

**Một tình huống ngược: inner REQUIRES_NEW lỗi, outer không bị ảnh hưởng.** Giả sử `audit.record()` ném exception (bảng audit bị đầy) và `transfer()` bọc lời gọi trong `try/catch`. T2 bị rollback, nhưng T1 hoàn toàn không biết gì về T2, nên T1 vẫn commit bình thường được. Đây là khác biệt lớn với REQUIRED: với REQUIRED, bắt exception của inner rồi tiếp tục sẽ dẫn tới `UnexpectedRollbackException` (Phần 9); với REQUIRES_NEW thì không.

**Rủi ro của REQUIRES_NEW**, rất hay bị hỏi ở vòng senior:

**Rủi ro 1: cạn connection pool, thậm chí "deadlock pool".** Ở bước 2, C1 vẫn bị giữ trong khi thread cần thêm C2. Mỗi request cần **hai connection cùng lúc**. Diễn biến khi tải cao:

1. Pool HikariCP có 10 connection. 10 request tới cùng lúc, chạy trên 10 thread.
2. Mỗi thread vào `transfer()`, lấy 1 connection cho T1. Pool hết sạch: 10/10 connection đang được dùng.
3. Cả 10 thread cùng tới `audit.record()`, mỗi thread xin connection thứ hai cho T2. Pool không còn connection nào.
4. Mỗi thread chờ một connection được trả về. Nhưng connection chỉ được trả về khi T1 kết thúc, mà T1 không thể kết thúc vì đang chờ T2. **Không thread nào tiến lên được.**
5. Sau `connectionTimeout` của HikariCP (mặc định 30 giây), các thread lần lượt nhận lỗi `SQLTransientConnectionException: Connection is not available, request timed out`. Ứng dụng trông như "treo".

Lỗi này không xuất hiện khi test một mình, chỉ xuất hiện khi tải cao, nên rất khó tìm. (Xem câu Q17.)

**Rủi ro 2: lock wait hoặc deadlock ở database.** T2 là một transaction khác, nên nó không thấy dữ liệu chưa commit của T1, và **bị chặn bởi lock của T1**. Ví dụ T1 đã `UPDATE account SET ... WHERE id = 1` (giữ row lock trên dòng 1), rồi gọi method REQUIRES_NEW cũng update dòng 1. T2 phải chờ T1 nhả lock, còn T1 thì đang chờ T2 kết thúc. Hai transaction chờ nhau trên **cùng một thread**. Database không phát hiện được đây là deadlock (vì với DB đó chỉ là hai session chờ nhau một chiều), nên T2 sẽ chờ tới khi hết lock timeout.

**Rủi ro 3: dữ liệu không nhất quán.** Inner đã commit, outer rollback. Nếu nghiệp vụ không chấp nhận chuyện "một nửa đã lưu" thì REQUIRES_NEW là lựa chọn sai. Với audit log thì chấp nhận được, với "trừ tiền tài khoản A" thì không.

### 6.5. NESTED: savepoint trong cùng transaction

**Quy tắc.** Nếu đã có transaction, tạo một **savepoint** (điểm lưu) trong transaction đó, rồi chạy method. Nếu method lỗi, chỉ rollback về savepoint đó, phần trước savepoint vẫn giữ nguyên. Nếu chưa có transaction thì hành xử như REQUIRED.

**Savepoint** là tính năng chuẩn của SQL/JDBC: trong một transaction, bạn có thể đánh dấu một điểm (`SAVEPOINT sp1`), và sau đó `ROLLBACK TO SAVEPOINT sp1` để hủy mọi thay đổi *kể từ điểm đó*, mà không hủy toàn bộ transaction.

> 💡 **Hình dung đời thường**: savepoint giống **chức năng lưu game** ở mỗi màn. Thua ở màn 5 thì chơi lại từ đầu màn 5, không phải từ màn 1. Nhưng nếu bạn tắt máy mà không lưu file cuối cùng (outer rollback) thì toàn bộ tiến trình, kể cả các màn đã qua, đều mất.

**Tình huống: import file 1.000 dòng, dòng lỗi thì bỏ qua, nhưng cả file chỉ commit một lần.**

```java
@Transactional
public void importAll(List<Row> rows) {
    for (Row r : rows) {
        try {
            rowImporter.importRow(r); // @Transactional(propagation = NESTED) ở bean khác
        } catch (DataIntegrityViolationException e) {
            // chỉ rollback về savepoint của dòng này, các dòng khác vẫn giữ
            log.warn("Skip row {}", r.id());
        }
    }
} // commit một lần cho cả batch
```

**Diễn biến từng bước** (giả sử dòng 2 bị trùng khóa):

1. `importAll()` mở **T1** trên C1.
2. Dòng 1: interceptor của `importRow()` tạo `SAVEPOINT sp1`, INSERT dòng 1 thành công, **giải phóng savepoint** (release). Dòng 1 vẫn chưa commit, nó là một phần của T1.
3. Dòng 2: tạo `SAVEPOINT sp2`, INSERT ném `DataIntegrityViolationException`. Interceptor chạy `ROLLBACK TO SAVEPOINT sp2`: chỉ hủy INSERT của dòng 2. T1 **không** bị đánh dấu rollback-only.
4. `importAll()` bắt exception, ghi log, chạy tiếp dòng 3...
5. Hết vòng lặp, `importAll()` kết thúc, **T1 commit**. Mọi dòng hợp lệ được lưu, dòng 2 không có.

Nếu thay NESTED bằng REQUIRED, bước 3 sẽ đánh dấu T1 rollback-only, và commit ở bước 5 thất bại với `UnexpectedRollbackException`. Nếu thay bằng REQUIRES_NEW thì mỗi dòng commit riêng (cần connection thứ hai cho mỗi dòng), và nếu `importAll()` sau đó lỗi thì các dòng đã commit không rollback được nữa.

**So sánh NESTED với REQUIRES_NEW:**

| | NESTED | REQUIRES_NEW |
|---|---|---|
| Transaction vật lý | Vẫn là một, chỉ thêm savepoint | Một transaction mới, độc lập |
| Connection | Dùng chung connection của outer | Cần connection thứ hai trong khi connection outer vẫn bị giữ |
| Outer rollback thì phần của inner có bị hủy không? | **Có**, vì inner chưa bao giờ commit riêng | **Không**, inner đã commit xong rồi |
| Inner lỗi ảnh hưởng outer thế nào? | Chỉ rollback về savepoint, outer chạy tiếp được | Outer không bị ảnh hưởng gì |
| Hỗ trợ bởi | `DataSourceTransactionManager` / `JdbcTransactionManager` (JDBC savepoint) | Mọi transaction manager hỗ trợ suspend |

> ⚠️ **NESTED với JPA**: Trong Spring 6.x, `JpaTransactionManager` có cờ `nestedTransactionAllowed` mặc định là `true` (Spring 7.0 sẽ đổi thành `false`), nhưng với Hibernate thì NESTED vẫn thất bại: `HibernateJpaDialect` không cung cấp savepoint, nên Spring ném `NestedTransactionNotSupportedException` với thông báo "JpaDialect does not support savepoints". Kể cả khi tạo được savepoint thì cũng không nên dùng. Lý do: savepoint chỉ rollback dữ liệu ở **JDBC connection**, không rollback được trạng thái của **persistence context** của Hibernate (các entity đang được quản lý trong bộ nhớ). Sau khi rollback về savepoint, persistence context có thể vẫn giữ entity "ma" của dòng lỗi và cố flush nó lần nữa. Vì vậy NESTED thực tế chủ yếu dùng với JDBC (`JdbcTemplate`, MyBatis).

### 6.6. Bốn propagation còn lại

**SUPPORTS: "có thì dùng, không có cũng được".** Nếu có transaction thì tham gia, nếu không thì chạy không có transaction. Tình huống: một method đọc dữ liệu dùng chung, được gọi cả từ trong use case có transaction (thì nên đọc trong transaction đó để thấy dữ liệu chưa commit của chính nó) và từ chỗ không có transaction. Ít dùng.

**MANDATORY: "bắt buộc phải có transaction sẵn".** Nếu có thì tham gia, nếu không thì ném `IllegalTransactionStateException` ngay. Tình huống: `debitAccount()` trừ tiền một tài khoản. Method này không bao giờ nên chạy một mình, vì trừ tiền mà không cộng tiền ở chỗ khác trong cùng transaction là sai nghiệp vụ. Đặt MANDATORY để nếu ai đó lỡ gọi nó trực tiếp từ controller thì lỗi lộ ra ngay ở môi trường dev, chứ không âm thầm chạy sai trên production.

```java
@Transactional(propagation = Propagation.MANDATORY)
public void debitAccount(long accountId, BigDecimal amount) { ... }
// Gọi từ ngoài transaction:
// IllegalTransactionStateException: No existing transaction found for transaction marked with propagation 'mandatory'
```

**NOT_SUPPORTED: "tạm dừng transaction, chạy không có transaction".** Nếu có transaction thì suspend nó, chạy method ngoài transaction, xong thì resume. Tình huống: một tác vụ dài không cần transaction (sinh báo cáo lớn chỉ đọc, gọi hệ thống ngoài) nhưng bị gọi từ trong một method transactional. Suspend giúp các câu SQL trong method này không nằm trong transaction outer (không kéo dài lock của outer thêm). Nhưng lưu ý: **connection của outer vẫn bị giữ** trong suốt lúc suspend, nên NOT_SUPPORTED không giải quyết được chuyện giữ connection lâu. Cách tốt hơn thường là thiết kế lại để tác vụ dài chạy *sau* khi transaction kết thúc.

**NEVER: "cấm chạy trong transaction".** Nếu có transaction thì ném `IllegalTransactionStateException`, nếu không thì chạy bình thường. Rất hiếm dùng, ví dụ method gọi một stored procedure tự quản lý transaction bên trong, và bạn muốn chắc chắn không ai gọi nó từ trong một transaction khác.

### 6.7. Bảng tóm tắt

| Propagation | Khi đã có transaction | Khi chưa có transaction | Dùng cho |
|---|---|---|---|
| `REQUIRED` (mặc định) | Tham gia transaction hiện tại | Tạo transaction mới | Hầu hết use case: mọi bước cùng thành công hoặc cùng thất bại |
| `REQUIRES_NEW` | Suspend transaction hiện tại, tạo transaction **vật lý mới** trên connection mới | Tạo mới | Audit log, ghi nhận lỗi phải lưu dù transaction chính rollback |
| `NESTED` | Tạo **savepoint** trong transaction hiện tại | Tạo mới (như REQUIRED) | Batch: phần lỗi rollback riêng, cả batch commit một lần (chỉ JDBC) |
| `SUPPORTS` | Tham gia | Chạy **không có** transaction | Method đọc dùng chung, ít dùng |
| `MANDATORY` | Tham gia | Ném `IllegalTransactionStateException` | Bảo vệ method chỉ hợp lệ trong transaction, như trừ tiền |
| `NOT_SUPPORTED` | Suspend transaction hiện tại, chạy không có transaction | Chạy không có transaction | Tác vụ dài không cần transaction (connection outer vẫn bị giữ) |
| `NEVER` | Ném `IllegalTransactionStateException` | Chạy không có transaction | Rất hiếm, như gọi stored procedure tự quản lý transaction |

> 💡 **Liên hệ .NET**: `TransactionScopeOption.Required` tương ứng REQUIRED, `RequiresNew` tương ứng REQUIRES_NEW, `Suppress` tương ứng NOT_SUPPORTED. `TransactionScope` không có NESTED; EF Core 5+ có `CreateSavepoint()` / `RollbackToSavepoint()` nếu bạn muốn savepoint thủ công.

**Khi phỏng vấn, trả lời gọn như sau:** *"Propagation quyết định method transactional làm gì khi đã có hoặc chưa có transaction. REQUIRED là mặc định, tham gia transaction đang có, nên inner lỗi thì cả transaction rollback. REQUIRES_NEW suspend transaction cũ và mở transaction vật lý mới trên connection mới, commit độc lập, hợp cho audit log, nhưng mỗi request cần hai connection nên có thể làm cạn pool khi tải cao. NESTED dùng savepoint trong cùng transaction: inner lỗi chỉ rollback về savepoint, nhưng outer rollback thì inner cũng mất; nó chỉ chạy với JDBC transaction manager, JPA mặc định không cho phép. MANDATORY dùng để bảo vệ method chỉ hợp lệ khi đã có transaction."*

---

## Phần 7: Isolation level và các hiện tượng đọc

### 7.1. Bài toán: hai transaction chạy cùng lúc thì nhìn thấy dữ liệu của nhau thế nào?

Trên production, hàng trăm transaction chạy song song trên cùng một database. Nếu mỗi transaction phải đợi transaction trước xong mới được chạy (chạy tuần tự hoàn toàn), dữ liệu luôn đúng nhưng hệ thống cực chậm. Nếu để chúng chạy thoải mái không kiểm soát, nhanh nhưng sẽ thấy dữ liệu "lạ": đọc phải số dư chưa được xác nhận, đọc hai lần ra hai giá trị khác nhau...

**Isolation level** (mức cô lập) là chữ "I" trong ACID: nó quy định **một transaction được phép nhìn thấy thay đổi của các transaction khác đang chạy song song tới mức nào**. Mức càng cao thì càng an toàn nhưng càng chậm (nhiều lock hơn, nhiều xung đột hơn). Để chọn đúng mức, trước hết phải hiểu các "hiện tượng đọc" (**read phenomena**) mà mỗi mức chặn hoặc không chặn.

Trong các kịch bản dưới đây, T1 và T2 là hai transaction chạy song song trên hai connection khác nhau. Mỗi dòng là một thời điểm, đọc từ trên xuống dưới.

### 7.2. Dirty read: đọc phải dữ liệu chưa commit

**Dirty read** (đọc bẩn) là khi một transaction đọc được dữ liệu mà transaction khác **đã ghi nhưng chưa commit**. Dữ liệu đó có thể bị rollback ngay sau đó, tức là bạn vừa ra quyết định dựa trên thứ chưa bao giờ thật sự tồn tại.

**Kịch bản: kiểm tra số dư trước khi cho rút tiền.** Tài khoản A có số dư 1.000.

| Thời điểm | T1 (chuyển tiền) | T2 (kiểm tra số dư) |
|---|---|---|
| t1 | `UPDATE account SET balance = 0 WHERE id = 'A'` (chưa commit) | |
| t2 | | `SELECT balance FROM account WHERE id = 'A'` → đọc được **0** |
| t3 | | Từ chối giao dịch của khách vì "số dư không đủ" |
| t4 | Gặp lỗi, `ROLLBACK`. Số dư quay về 1.000 | |

Giải thích: ở t2, T2 đọc được giá trị 0 mà T1 chưa commit. Ở t4, T1 rollback, nên giá trị 0 chưa bao giờ thật sự tồn tại. Nhưng T2 đã từ chối khách dựa trên con số "ma" đó.

Hiện tượng này chỉ xảy ra ở mức `READ_UNCOMMITTED`. Từ `READ_COMMITTED` trở lên, T2 ở t2 sẽ đọc được 1.000 (giá trị đã commit gần nhất).

### 7.3. Non-repeatable read: đọc cùng một dòng hai lần ra hai giá trị

**Non-repeatable read** (đọc không lặp lại được) là khi trong **cùng một transaction**, bạn đọc **cùng một dòng** hai lần và nhận về hai giá trị khác nhau, vì ở giữa hai lần đọc có transaction khác đã **sửa dòng đó và commit**.

**Kịch bản: tính phí dựa trên số dư.** Tài khoản A có số dư 100.

| Thời điểm | T1 (tính phí duy trì) | T2 (rút tiền) |
|---|---|---|
| t1 | `SELECT balance ... WHERE id = 'A'` → **100**. Quyết định: số dư dưới 200, thu phí | |
| t2 | | `UPDATE account SET balance = 50 WHERE id = 'A'` |
| t3 | | `COMMIT` |
| t4 | `SELECT balance ... WHERE id = 'A'` → **50** (đọc lại để tính phí 1%) | |
| t5 | Tính phí trên 50, ghi log "số dư lúc kiểm tra: 100" | |

Giải thích: T2 không làm gì sai, nó đã commit đàng hoàng. Nhưng T1 thấy hai giá trị khác nhau cho cùng một dòng trong cùng một transaction, nên báo cáo của T1 tự mâu thuẫn. Không có dirty read ở đây, vì T1 chỉ đọc dữ liệu đã commit.

Hiện tượng này xảy ra ở `READ_COMMITTED` (mức mặc định của PostgreSQL, Oracle, SQL Server). `REPEATABLE_READ` trở lên chặn được: ở t4, T1 vẫn đọc được 100.

### 7.4. Phantom read: chạy cùng một câu truy vấn hai lần, tập dòng thay đổi

**Phantom read** (đọc "bóng ma") giống non-repeatable read, nhưng ở cấp **tập hợp dòng**: bạn chạy **cùng một câu truy vấn có điều kiện** hai lần, và lần hai xuất hiện thêm (hoặc mất đi) những dòng mới, vì transaction khác đã **INSERT hoặc DELETE** dòng thỏa điều kiện rồi commit.

Khác biệt với non-repeatable read: non-repeatable read là *dòng cũ bị sửa giá trị*, phantom read là *xuất hiện dòng mới* (hoặc dòng biến mất). Sự khác biệt này quan trọng vì cách chặn khác nhau: muốn chặn non-repeatable read chỉ cần khóa (hoặc giữ snapshot) các dòng đã đọc; muốn chặn phantom thì phải khóa cả **khoảng trống** nơi dòng mới có thể được chèn vào.

**Kịch bản: giới hạn mỗi khách tối đa 5 lệnh đang chờ.**

| Thời điểm | T1 (đặt lệnh mới cho khách K) | T2 (cũng đặt lệnh cho khách K, từ thiết bị khác) |
|---|---|---|
| t1 | `SELECT count(*) FROM orders WHERE customer='K' AND status='NEW'` → **4** | |
| t2 | | `SELECT count(*) ...` → **4** |
| t3 | Còn dưới 5, `INSERT` lệnh mới | |
| t4 | | Còn dưới 5, `INSERT` lệnh mới |
| t5 | `COMMIT` | |
| t6 | | `COMMIT` |
| t7 | Khách K giờ có **6** lệnh, vi phạm giới hạn | |

Nếu T1 chạy lại câu `count(*)` sau t6, nó sẽ thấy dòng mới do T2 chèn: đó là phantom. Trường hợp cụ thể trong bảng (hai transaction cùng kiểm tra một điều kiện rồi cùng ghi, khiến điều kiện bị vi phạm) còn có tên riêng là **write skew**. Chỉ `SERIALIZABLE` (hoặc khóa tường minh) mới chặn được nó một cách chắc chắn.

Theo chuẩn SQL, phantom chỉ bị chặn ở `SERIALIZABLE`. Nhưng thực tế nhiều database chặn được phần lớn phantom ở `REPEATABLE_READ` (xem 7.7).

### 7.5. Lost update: ghi đè mất cập nhật của nhau

**Lost update** (mất cập nhật) xảy ra khi hai transaction cùng **đọc** một giá trị, cùng **tính toán** giá trị mới dựa trên giá trị đã đọc, rồi cùng **ghi**. Transaction ghi sau đè lên kết quả của transaction ghi trước, như thể lần cập nhật đầu chưa bao giờ xảy ra.

**Kịch bản: hai lần rút tiền cùng lúc.** Tài khoản A có 1.000.

| Thời điểm | T1 (rút 300) | T2 (rút 500) |
|---|---|---|
| t1 | `SELECT balance` → 1.000 | |
| t2 | | `SELECT balance` → 1.000 |
| t3 | Tính 1.000 − 300 = 700. `UPDATE ... SET balance = 700` | |
| t4 | `COMMIT` | |
| t5 | | Tính 1.000 − 500 = 500. `UPDATE ... SET balance = 500` |
| t6 | | `COMMIT` |

Kết quả: số dư là 500, trong khi đúng ra phải là 200. Khách rút tổng 800 mà tài khoản chỉ bị trừ 500. Lần rút 300 của T1 "biến mất".

Điểm quan trọng: **`READ_COMMITTED` không chặn được lost update**, vì T2 không đọc dữ liệu bẩn nào cả, nó chỉ đọc giá trị đã commit (1.000) tại thời điểm t2. Đây là lỗi hay gặp nhất trong thực tế, xảy ra với mọi code dạng "đọc entity, sửa field, save" trong JPA.

**Bốn cách giải lost update:**

1. **Cập nhật nguyên tử (atomic update)**: để database tự tính, không đọc lên Java rồi ghi xuống.
   ```sql
   UPDATE account SET balance = balance - :amount
   WHERE id = :id AND balance >= :amount
   ```
   Câu UPDATE tự khóa dòng trong lúc chạy, nên T2 sẽ chờ T1 commit rồi tính trên giá trị mới. Kiểm tra số dòng bị ảnh hưởng: bằng 0 nghĩa là không đủ tiền.

2. **Optimistic locking** (khóa lạc quan): thêm cột version. JPA hỗ trợ sẵn bằng `@Version`.
   ```java
   @Entity
   public class Account {
       @Id Long id;
       BigDecimal balance;
       @Version Long version;     // Hibernate tự tăng mỗi lần update
   }
   ```
   Hibernate sinh ra `UPDATE account SET balance=?, version=6 WHERE id=? AND version=5`. Trong kịch bản trên, T2 ở t5 vẫn mang version 5 trong khi T1 đã tăng lên 6, nên câu UPDATE của T2 khớp 0 dòng, Hibernate ném `OptimisticLockException` (Spring bọc thành `ObjectOptimisticLockingFailureException`). Sau đó bạn retry hoặc báo lỗi cho người dùng. Hợp khi xung đột hiếm.

3. **Pessimistic locking** (khóa bi quan): khóa dòng ngay lúc đọc.
   ```java
   @Lock(LockModeType.PESSIMISTIC_WRITE)       // sinh SELECT ... FOR UPDATE
   @Query("select a from Account a where a.id = :id")
   Account findForUpdate(@Param("id") Long id);
   ```
   T2 ở t2 sẽ bị chặn cho tới khi T1 commit, rồi đọc được 700. Hợp khi xung đột thường xuyên, nhưng giảm khả năng chạy song song và có nguy cơ deadlock nếu khóa nhiều dòng không theo thứ tự cố định.

4. **Nâng isolation**: ở PostgreSQL, `REPEATABLE_READ` phát hiện được trường hợp này và cho T2 thất bại với lỗi serialization; MySQL InnoDB ở `REPEATABLE_READ` thì **không** tự phát hiện lost update với SELECT thường. Vì hành vi khác nhau theo DB, cách 1 đến 3 phổ biến hơn.

### 7.6. Bốn isolation level chuẩn SQL

Sau khi đã hiểu các hiện tượng, bốn mức isolation chỉ đơn giản là "mức nào chặn được hiện tượng nào":

1. **`READ_UNCOMMITTED`**: gần như không cô lập, đọc được cả dữ liệu chưa commit. Hầu như không ai dùng.
2. **`READ_COMMITTED`**: chỉ đọc dữ liệu đã commit. Chặn dirty read. Mỗi câu SELECT thấy dữ liệu đã commit *tại thời điểm câu đó chạy*, nên hai câu SELECT trong cùng transaction có thể thấy khác nhau. Đây là mặc định của đa số database.
3. **`REPEATABLE_READ`**: dòng nào đã đọc thì đọc lại vẫn ra giá trị cũ suốt transaction. Chặn thêm non-repeatable read.
4. **`SERIALIZABLE`**: kết quả như thể các transaction chạy lần lượt từng cái một. Chặn mọi hiện tượng. Cái giá: nhiều lock hơn hoặc nhiều transaction bị hủy vì xung đột, nên **bắt buộc phải có cơ chế retry**. Ví dụ PostgreSQL ở mức này sẽ ném lỗi `40001 could not serialize access due to ...` khi phát hiện xung đột.

| Level | Dirty read | Non-repeatable read | Phantom read |
|---|---|---|---|
| `READ_UNCOMMITTED` | Có thể xảy ra | Có thể xảy ra | Có thể xảy ra |
| `READ_COMMITTED` | Bị chặn | Có thể xảy ra | Có thể xảy ra |
| `REPEATABLE_READ` | Bị chặn | Bị chặn | Có thể xảy ra (theo chuẩn SQL) |
| `SERIALIZABLE` | Bị chặn | Bị chặn | Bị chặn |

### 7.7. Mặc định của từng database và MVCC

Trong Spring, `@Transactional` mặc định dùng `Isolation.DEFAULT`, nghĩa là **không đặt gì cả, dùng mặc định của database/connection**. Vì vậy cần nhớ mặc định của các DB phổ biến:

| Database | Mặc định | Ghi chú |
|---|---|---|
| PostgreSQL | READ COMMITTED | REPEATABLE READ của Postgres thực chất là snapshot isolation, chặn được cả phantom; READ UNCOMMITTED của Postgres hành xử y như READ COMMITTED |
| MySQL InnoDB | REPEATABLE READ | Dùng MVCC cho SELECT thường và next-key lock cho SELECT khóa/UPDATE, nên phần lớn phantom bị chặn |
| Oracle | READ COMMITTED | Chỉ hỗ trợ READ COMMITTED và SERIALIZABLE |
| SQL Server | READ COMMITTED | Có thêm SNAPSHOT và tùy chọn READ_COMMITTED_SNAPSHOT |

Vì sao REPEATABLE READ của Postgres và MySQL lại chặn được phantom, trái với chuẩn SQL? Vì chúng dùng **MVCC (Multi-Version Concurrency Control)**: khi dòng bị sửa, database không ghi đè ngay mà giữ lại phiên bản cũ. Mỗi transaction được cấp một **snapshot** (ảnh chụp) dữ liệu ở thời điểm bắt đầu, và mọi câu SELECT thường trong transaction chỉ thấy dữ liệu theo snapshot đó. Dòng do transaction khác chèn sau thời điểm snapshot sẽ không hiện ra, nên không có phantom khi đọc. Ưu điểm lớn của MVCC: **người đọc không chặn người ghi, người ghi không chặn người đọc**.

> 💡 **Hình dung đời thường**: MVCC giống như mỗi transaction được phát một **bản photo** của sổ sách lúc nó bắt đầu làm việc. Người khác sửa bản gốc thế nào thì bản photo của bạn vẫn vậy, bạn đọc bao nhiêu lần cũng ra cùng kết quả. Đến lúc bạn muốn *ghi*, database mới đối chiếu với bản gốc xem có xung đột không.

### 7.8. Khai báo isolation trong Spring và những lưu ý thực tế

```java
@Transactional(isolation = Isolation.REPEATABLE_READ)
public Report generateConsistentReport() {
    BigDecimal total = orderRepo.sumAmount();       // lần đọc 1
    List<Order> orders = orderRepo.findAll();       // lần đọc 2: cùng snapshot với lần 1
    return new Report(total, orders);               // tổng và chi tiết khớp nhau
}
```

Giải thích: với `READ_COMMITTED`, nếu có đơn hàng mới được commit giữa hai câu truy vấn thì `total` sẽ không khớp với tổng của `orders`. Với `REPEATABLE_READ` (trên PostgreSQL hay MySQL), cả hai câu đọc cùng một snapshot nên báo cáo luôn nhất quán.

**Những lưu ý thực tế:**

- **Isolation chỉ có tác dụng khi bắt đầu một transaction mới.** Nếu method có `isolation = SERIALIZABLE` nhưng propagation REQUIRED và được gọi từ một method đã có transaction (READ_COMMITTED), nó sẽ tham gia transaction đó và **isolation của nó bị bỏ qua**, không có cảnh báo gì. Có thể bật `validateExistingTransaction = true` trên transaction manager để Spring ném lỗi khi gặp khai báo mâu thuẫn như vậy.
- `JpaTransactionManager` hỗ trợ isolation tùy chỉnh thông qua `JpaDialect`. `HibernateJpaDialect` (mặc định khi dùng Hibernate) có hỗ trợ.
- **Lost update không được giải bởi READ_COMMITTED.** Dùng optimistic locking (`@Version`), pessimistic locking (`SELECT ... FOR UPDATE` / `@Lock(PESSIMISTIC_WRITE)`), hoặc update nguyên tử (xem 7.5).
- **Isolation càng cao, càng nhiều lock hoặc serialization failure**, nên càng phải có retry. Trong thực tế, đa số hệ thống giữ READ_COMMITTED mặc định, và xử lý các điểm nóng bằng locking tường minh thay vì nâng isolation cho toàn bộ.

> 💡 **Liên hệ .NET**: đây là chỗ dev .NET dễ ngạc nhiên nhất. `TransactionScope` mặc định dùng **`Serializable`**, trong khi Spring mặc định dùng mặc định của DB (thường là READ COMMITTED). Code chuyển từ `TransactionScope` sang Spring mà ngầm dựa vào mức Serializable sẽ đột nhiên có race condition.

**Khi phỏng vấn, trả lời gọn như sau:** *"Isolation quy định một transaction thấy thay đổi của transaction khác tới đâu. Dirty read là đọc dữ liệu chưa commit, READ_COMMITTED chặn được. Non-repeatable read là đọc lại một dòng ra giá trị khác, REPEATABLE_READ chặn được. Phantom là chạy lại truy vấn thấy dòng mới, chuẩn SQL chỉ SERIALIZABLE chặn, nhưng Postgres và MySQL nhờ MVCC chặn được phần lớn ở REPEATABLE_READ. Spring mặc định dùng isolation của DB: Postgres, Oracle, SQL Server là READ COMMITTED, MySQL InnoDB là REPEATABLE READ. Lost update thì READ_COMMITTED không chặn được, tôi dùng `@Version`, `SELECT FOR UPDATE` hoặc update nguyên tử."*

---

## Phần 8: Rollback rules, readOnly, timeout

### 8.1. Rollback rules: exception nào thì rollback?

**Bài toán.** Bạn viết method import file, có `@Transactional`, và tin rằng "có lỗi gì thì transaction sẽ rollback". Rồi một ngày file bị thiếu, method ném `IOException`, và bạn phát hiện bản ghi `ImportJob` vẫn nằm trong DB với trạng thái dở dang.

```java
@Transactional
public void importFile(Path p) throws IOException {
    repo.save(new ImportJob(p));
    Files.readAllLines(p);  // ném IOException (checked exception)
    // Transaction vẫn COMMIT, ImportJob đã được lưu! Thường là bug.
}
```

**Quy tắc mặc định của Spring: chỉ rollback khi gặp unchecked exception (`RuntimeException` và các lớp con) hoặc `Error`. Gặp checked exception thì vẫn COMMIT.**

Nhắc lại cho người từ .NET sang: Java chia exception làm hai loại. **Checked exception** (kế thừa `Exception` nhưng không kế thừa `RuntimeException`, ví dụ `IOException`, `SQLException`) bắt buộc phải khai báo `throws` hoặc bắt bằng `try/catch`, compiler kiểm tra điều đó. **Unchecked exception** (kế thừa `RuntimeException`, ví dụ `IllegalArgumentException`, `NullPointerException`) thì không bắt buộc. C# không có khái niệm checked exception, mọi exception đều giống unchecked.

**Vì sao Spring lại chọn mặc định như vậy?** Lý do lịch sử, kế thừa từ triết lý của EJB: checked exception được coi là "lỗi nghiệp vụ có thể phục hồi" (người gọi được ép phải xử lý, nên có thể họ muốn giữ lại phần đã làm), còn unchecked exception là "lỗi hệ thống" (bug, lỗi hạ tầng) nên phải rollback. Ngày nay triết lý này không còn phổ biến, nhưng mặc định vẫn giữ để tương thích ngược.

**Cách đổi quy tắc:**

```java
@Transactional(rollbackFor = Exception.class) // rollback với mọi exception, kể cả checked
public void importFileSafe(Path p) throws IOException { ... }

@Transactional(noRollbackFor = InsufficientStockWarning.class) // exception này thì KHÔNG rollback
public void reserve(...) { ... }
```

Chi tiết cần biết:
- Quy tắc khớp theo **kiểu exception và mọi lớp con của nó**. `rollbackFor = Exception.class` nghĩa là mọi exception đều rollback.
- Ngoài dạng `Class` còn có dạng chuỗi `rollbackForClassName = "..."`, khớp theo mẫu tên class. Dạng này dễ khớp nhầm (ví dụ mẫu `"Exception"` khớp mọi class có chữ "Exception" trong tên). Từ Spring 6.0.5 việc khớp đã được cải thiện, nhưng vẫn nên dùng dạng `Class`.
- **Spring 6.2** bổ sung `@EnableTransactionManagement(rollbackOn = RollbackOn.ALL_EXCEPTIONS)` để đổi mặc định cho toàn ứng dụng: rollback cả checked exception, khỏi phải nhớ viết `rollbackFor` ở từng chỗ.

**Bẫy thứ hai: bắt exception rồi "nuốt".** Interceptor chỉ quyết định rollback khi nó *thấy* exception lan ra khỏi method. Nếu bạn tự bắt exception bên trong method và không ném lại, với interceptor thì method đã chạy thành công, và nó **commit**.

```java
@Transactional
public void process() {
    try {
        repo.save(a);
        riskyCall();             // ném RuntimeException
    } catch (Exception e) {
        log.error("ignored", e); // nuốt exception: interceptor không thấy gì, COMMIT phần đã save
    }
}
```

**Kết quả**: `a` được lưu vào DB dù quy trình thất bại ở giữa. Nếu bạn thật sự muốn rollback mà không ném exception ra ngoài (ví dụ để trả về một mã lỗi), có thể gọi `TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();`. Nhưng cách này làm code nghiệp vụ dính vào API nội bộ của Spring, nên tránh nếu có thể; ném lại exception (hoặc dùng `TransactionTemplate` với `status.setRollbackOnly()`) là sạch hơn.

> 💡 **Liên hệ .NET**: mô hình của .NET ngược hẳn. Với `TransactionScope`, transaction chỉ commit khi bạn **gọi tường minh** `scope.Complete()`; quên gọi hoặc có exception trước đó thì rollback. Spring thì **commit mặc định** khi không có exception (thuộc loại rollback) lan ra. Dev .NET hay mặc định nghĩ "có exception là rollback", và bị bất ngờ với checked exception.

### 8.2. readOnly: đánh dấu transaction chỉ đọc

**Bài toán.** Method `findOrders()` chỉ đọc 10.000 entity để hiển thị. Không có gì được sửa. Nhưng Hibernate vẫn làm khá nhiều việc thừa: với mỗi entity được load, nó giữ một **bản chụp (snapshot)** trạng thái ban đầu, và khi transaction commit, nó **so sánh từng entity với snapshot** để xem có gì thay đổi cần ghi xuống không. Cơ chế so sánh này gọi là **dirty checking**, và lần ghi xuống gọi là **flush**. Với 10.000 entity, đó là tốn bộ nhớ (gấp đôi) và CPU một cách vô ích.

`@Transactional(readOnly = true)` là một **gợi ý (hint)** cho transaction manager rằng "transaction này không ghi gì". Với `JpaTransactionManager` + Hibernate, gợi ý này dẫn tới:

1. **Flush mode của session được đặt thành `MANUAL`**: Hibernate không tự flush khi commit, nên không chạy dirty checking. Hibernate cũng có thể không giữ snapshot cho các entity load ở chế độ read-only, tiết kiệm bộ nhớ.
2. **Gọi `Connection.setReadOnly(true)`** trên JDBC connection: một số driver và database dùng thông tin này để tối ưu.
3. **Định tuyến sang read replica**: nếu bạn dùng `AbstractRoutingDataSource` và trong đó kiểm tra `TransactionSynchronizationManager.isCurrentTransactionReadOnly()`, bạn có thể gửi các transaction read-only sang database replica, giảm tải cho database chính.

> ⚠️ `readOnly` **không phải cơ chế bảo mật**. Với PostgreSQL, connection read-only thực sự từ chối lệnh ghi (`ERROR: cannot execute INSERT in a read-only transaction`). Nhưng với các DB/driver khác, lệnh ghi có thể vẫn chạy được. Đừng dựa vào nó để "chặn ghi".

**Pattern phổ biến**: đặt `readOnly = true` cho cả class, rồi ghi đè ở các method ghi.

```java
@Service
@Transactional(readOnly = true)     // mặc định read-only cho cả class
public class ProductService {
    public Product find(long id) { ... }

    @Transactional                  // ghi đè cho method ghi (readOnly mặc định là false)
    public Product create(ProductDto dto) { ... }
}
```

> ⚠️ Giống isolation, `readOnly` **chỉ có tác dụng khi bắt đầu transaction mới**. Method `readOnly = true` với propagation REQUIRED được gọi từ trong một transaction đọc-ghi sẽ tham gia transaction đó, và vẫn là đọc-ghi.

### 8.3. timeout: giới hạn thời gian của transaction

`@Transactional(timeout = 5)` đặt giới hạn **5 giây** (đơn vị là giây) cho transaction. Cơ chế thực sự như sau:

1. Khi transaction bắt đầu, Spring tính ra một **deadline** (thời điểm hết hạn).
2. Mỗi lần có thao tác DB đi qua Spring (`JdbcTemplate`, query của JPA), Spring đặt **query timeout** trên câu lệnh JDBC bằng thời gian còn lại tới deadline.
3. Nếu đã quá deadline trước khi chạy câu lệnh, Spring ném `TransactionTimedOutException`. Nếu câu lệnh chạy quá thời gian còn lại, driver hủy câu lệnh và ném lỗi timeout (Spring dịch thành `QueryTimeoutException` hoặc tương tự).

> ⚠️ Timeout **không ngắt** code Java đang chạy. Nếu method của bạn đang chạy một vòng lặp tính toán nặng, hoặc đang chờ một lời gọi HTTP chậm, Spring không thể dừng nó. Timeout chỉ được kiểm tra khi có thao tác DB tiếp theo. Một method chạy 60 giây vòng lặp CPU rồi kết thúc mà không đụng DB nữa vẫn có thể commit bình thường.

Mặc định không có timeout (tùy hệ thống transaction bên dưới). Trong Spring Boot có thể đặt mặc định toàn cục bằng `spring.transaction.default-timeout`.

### 8.4. Các thuộc tính khác

- **`transactionManager`** (hoặc `value`): chọn transaction manager theo tên bean khi ứng dụng có nhiều cái, ví dụ `@Transactional("reportingTxManager")`.
- **`label`** (Spring 5.3+): một hoặc nhiều nhãn tùy ý gắn vào transaction. Spring không tự xử lý nhãn này, nhưng transaction manager tùy chỉnh có thể đọc và diễn giải.

**Khi phỏng vấn, trả lời gọn như sau:** *"Mặc định Spring chỉ rollback với RuntimeException và Error; checked exception thì vẫn commit, đây là di sản từ EJB. Tôi thường dùng `rollbackFor = Exception.class`, hoặc từ Spring 6.2 đặt `rollbackOn = ALL_EXCEPTIONS` toàn cục. Nếu bắt exception mà không ném lại thì interceptor không thấy và sẽ commit. `readOnly = true` là gợi ý: với Hibernate nó tắt flush và dirty checking, và có thể dùng để định tuyến sang replica, nhưng không phải cơ chế chặn ghi. Timeout tính bằng giây và chỉ được kiểm tra ở các thao tác DB, không ngắt được code Java đang chạy."*

---

## Phần 9: UnexpectedRollbackException — rollback-only

Đây là câu hỏi phỏng vấn senior kinh điển, vì nó kiểm tra xem bạn có thật sự hiểu khác biệt giữa transaction vật lý và transaction logic (Phần 6.2) hay không.

### 9.1. Hiện tượng

```java
@Service
@RequiredArgsConstructor
public class OuterService {
    private final InnerService inner;

    @Transactional
    public void outer() {
        repo.save(entityA);
        try {
            inner.inner();           // REQUIRED, nên cùng transaction vật lý với outer
        } catch (RuntimeException e) {
            log.warn("inner failed, continue"); // tưởng là "bỏ qua lỗi"
        }
        repo.save(entityB);
    } // lúc commit: ném UnexpectedRollbackException!
}

@Service
public class InnerService {
    @Transactional // REQUIRED
    public void inner() {
        throw new IllegalStateException("boom");
    }
}
```

Người viết code nghĩ: "inner lỗi thì kệ, tôi đã bắt exception rồi, cứ lưu A và B". Nhưng khi chạy, cả A lẫn B đều không được lưu, và caller của `outer()` nhận được:

```
org.springframework.transaction.UnexpectedRollbackException:
  Transaction silently rolled back because it has been marked as rollback-only
```

### 9.2. Đi từng bước

1. `outer()` được gọi, mở transaction vật lý **T1**. `save(entityA)` chạy trong T1.
2. `inner.inner()` được gọi qua proxy, propagation REQUIRED, nên **tham gia T1**. Bây giờ có hai phạm vi logic (của outer và của inner) cùng chia sẻ T1.
3. `inner()` ném `IllegalStateException`. `TransactionInterceptor` của inner bắt được. Nó xét: exception này thuộc loại phải rollback. Nhưng inner **không phải người khởi tạo T1**, nên nó không có quyền rollback thật. Việc nó làm được là **đánh dấu T1 là rollback-only** (ý nghĩa: "transaction này chỉ được phép kết thúc bằng rollback"). Hành vi này do cờ `globalRollbackOnParticipationFailure = true` (mặc định) quy định. Rồi nó ném exception tiếp lên.
4. `outer()` bắt exception, ghi log, chạy tiếp `save(entityB)`, rồi kết thúc bình thường.
5. Interceptor của outer thấy method không ném gì, nên gọi `commit()`.
6. Transaction manager kiểm tra và thấy cờ rollback-only đang bật. Nó **rollback T1 thay vì commit**, rồi ném `UnexpectedRollbackException`.

```
outer()  ── mở T1 ── save A ──┬── (bắt exception) ── save B ── commit()? ──▶ thấy rollback-only
                              │                                             ROLLBACK + ném
inner()                       └── tham gia T1 ── lỗi! đánh dấu rollback-only     UnexpectedRollbackException
```

**Vì sao Spring lại ném exception thay vì lặng lẽ rollback?** Vì caller của `outer()` đã yêu cầu commit và đang tin rằng dữ liệu đã được lưu. Nếu Spring rollback mà không nói gì, caller sẽ trả về "thành công" cho người dùng trong khi không có gì được lưu. Exception này là cách Spring báo: "bạn muốn commit, nhưng commit đã **không** xảy ra".

> 💡 **Hình dung đời thường**: một hợp đồng cần nhiều người ký. Một người (inner) phát hiện vấn đề và đóng dấu "HỦY" lên hợp đồng. Người chủ trì (outer) không để ý, vẫn mang hợp đồng đi nộp. Phòng pháp chế (transaction manager) thấy dấu "HỦY" nên từ chối, và gửi thông báo lại cho người chủ trì là hợp đồng không có hiệu lực.

### 9.3. Cách xử lý: tùy ý đồ nghiệp vụ

Không có "một cách sửa đúng", vì phải hỏi lại: **khi inner lỗi, bạn muốn điều gì xảy ra?**

- **Muốn mọi thứ cùng rollback**: đừng bắt exception ở outer. Để nó lan ra, outer rollback, caller nhận đúng exception gốc (`IllegalStateException: boom`) thay vì một exception khó hiểu.
- **Muốn inner thất bại độc lập, outer vẫn commit**: inner dùng `REQUIRES_NEW` (transaction riêng, với rủi ro connection pool ở Phần 6.4) hoặc `NESTED` (savepoint, nếu transaction manager hỗ trợ).
- **Inner không nên làm hỏng transaction khi gặp loại lỗi này**: dùng `noRollbackFor` cho loại exception đó trên inner, hoặc tốt hơn là kiểm tra điều kiện trước, đừng dùng exception để điều khiển luồng bình thường.
- **Cẩn thận với repository**: method của Spring Data repository cũng có `@Transactional`. Nếu `save()` ném `DataIntegrityViolationException` (ví dụ trùng khóa) trong cùng transaction, thì kể cả bạn bắt lại, transaction đã bị đánh dấu rollback-only, và persistence context của Hibernate có thể ở trạng thái không nhất quán. Hãy kiểm tra tồn tại trước khi insert, hoặc chạy thao tác đó trong transaction riêng.
- Có thể gọi `transactionManager.setGlobalRollbackOnParticipationFailure(false)` để inner lỗi không đánh dấu rollback-only. **Không khuyên dùng**: lỗi của inner bị bỏ qua, dễ dẫn tới commit dữ liệu dở dang.

**Khi phỏng vấn, trả lời gọn như sau:** *"Lỗi này xảy ra khi một method REQUIRED bên trong ném RuntimeException. Vì nó chỉ tham gia transaction của outer, nó không rollback thật mà đánh dấu transaction vật lý chung là rollback-only. Outer bắt exception, chạy tiếp và cố commit, transaction manager thấy cờ nên rollback và ném `UnexpectedRollbackException` để báo commit không xảy ra. Cách sửa tùy nghiệp vụ: muốn rollback cả thì đừng bắt exception; muốn inner độc lập thì dùng REQUIRES_NEW hoặc NESTED; còn nếu đó là lỗi nghiệp vụ dự kiến thì kiểm tra trước thay vì dùng exception."*

---

## Phần 10: Giới hạn của @Transactional: private, final, thread khác, @Async

### 10.1. private / final / static: proxy chặn được method nào?

**Bài toán.** Bạn gắn `@Transactional` lên một method `private` (để "không ai bên ngoài gọi nhầm"), và transaction không bao giờ được mở. Không lỗi, không cảnh báo.

Nguyên nhân quay về cách proxy hoạt động (Phần 3): proxy chỉ chặn được lời gọi nếu nó **override** được method đó (CGLIB) hoặc method đó **nằm trong interface** (JDK proxy). Đi từng loại:

- **`public`**: hoạt động bình thường.
- **`protected` và package-private**: **từ Spring 6.0** hoạt động khi dùng class-based proxy (CGLIB, mặc định trong Boot). Trước Spring 6, Spring bỏ qua chúng một cách im lặng. Với JDK proxy (interface) thì vẫn chỉ public hoạt động, vì interface chỉ có method public.
- **`private`**: **không hoạt động**. Class con không override được method private, và cũng không ai từ bên ngoài gọi được nó qua proxy. Spring im lặng bỏ qua annotation.
- **`static`**: không hoạt động, vì method static không thuộc về object nào, không có gì để proxy chặn.
- **`final`**: không hoạt động với CGLIB, vì không override được. **Và tệ hơn: có thể gây `NullPointerException`.**

**Vì sao `final` gây NPE?** Đi từng bước:

1. Spring tạo proxy CGLIB là class con của `OrderService`. Instance proxy được tạo qua Objenesis, **không chạy constructor**, nên mọi field trong instance proxy (ví dụ `orderRepository`) đều là `null`. Bình thường không sao, vì proxy override mọi method và chuyển lời gọi sang target thật (có field đầy đủ).
2. Nhưng method `final` không override được. Khi controller gọi `orderService.finalMethod()` trên proxy, JVM chạy **bản gốc của method đó ngay trên instance proxy**.
3. Bên trong, method truy cập `this.orderRepository`, mà `this` lúc này là proxy, field là `null`.
4. Kết quả: `NullPointerException`, và tất nhiên không có transaction.

```
Controller ──▶ proxy.finalMethod()     (không override được, chạy code gốc trên chính proxy)
                  │
                  └── this.orderRepository.save(...)   ← this = proxy, field = null → NPE
```

> ⚠️ Đây là bẫy thật khi dùng **Kotlin**: trong Kotlin, class và method mặc định là `final`. Phải dùng compiler plugin `kotlin-spring` (hoặc `all-open`) để tự động "mở" các class có annotation của Spring. Spring Initializr đã cấu hình sẵn plugin này cho project Kotlin.

| Loại method | Với proxy (chế độ mặc định) | Ghi chú |
|---|---|---|
| `public` | Hoạt động | |
| `protected` / package-private | **Spring 6.0+**: hoạt động với class-based proxy (CGLIB); trước đó bị bỏ qua im lặng. JDK proxy vẫn chỉ public | |
| `private` | **Không** hoạt động: không override được, không gọi được qua proxy | Bị bỏ qua im lặng |
| `final` | **Không** hoạt động với CGLIB; còn có thể gây NPE vì method chạy trên instance proxy có field `null` | Bẫy với Kotlin nếu thiếu plugin `kotlin-spring`/all-open |
| `static` | Không hoạt động | Không có object để proxy |

Nếu thật sự cần transaction trên method private hoặc final thì phải chuyển sang AspectJ mode (sửa bytecode), nhưng thường cách đúng là thiết kế lại.

### 10.2. Transaction trong thread khác và @Async

**Bài toán.** Sau khi lưu đơn hàng, bạn muốn gửi thông báo và giữ hàng ở thread khác cho nhanh:

```java
@Transactional
public void placeOrder(Order o) {
    repo.save(o);
    CompletableFuture.runAsync(() -> inventory.reserve(o)); // thread khác: KHÔNG chung transaction
    notificationService.sendAsync(o);                        // @Async: cũng chạy ở thread khác
}
```

Như Phần 5 đã nói, trạng thái transaction nằm trong **ThreadLocal** của `TransactionSynchronizationManager`. Code chạy trên thread khác mở "ngăn kéo" của thread đó và không thấy gì. Từ đây sinh ra một loạt hệ quả:

1. **Code async chạy ngoài transaction**, hoặc tự mở một transaction riêng nếu method của nó có `@Transactional`. Transaction đó hoàn toàn độc lập với `placeOrder`.

2. **Race condition: code async có thể chạy trước khi transaction chính commit.** Diễn biến từng bước:
   1. Thread chính `save(o)`, đơn hàng nằm trong transaction chưa commit.
   2. Thread chính gọi `sendAsync(o)`, việc này chỉ đưa task vào hàng đợi rồi đi tiếp.
   3. Thread phụ nhận task ngay, chạy `SELECT * FROM orders WHERE id = ?`. Transaction chính chưa commit, nên thread phụ (một connection khác, mức READ_COMMITTED) **không thấy đơn hàng**. Lỗi "order not found".
   4. Một vài mili giây sau, thread chính commit.

   Lỗi này xảy ra ngẫu nhiên, tùy thread nào nhanh hơn, nên rất khó tái hiện. **Cách giải**: chỉ khởi chạy việc async **sau khi commit**, bằng `@TransactionalEventListener(phase = AFTER_COMMIT)` kết hợp `@Async`, hoặc `TransactionSynchronizationManager.registerSynchronization(...)` với callback `afterCommit` (ví dụ ở Phần 11).

3. **Rollback ở thread chính không hoàn tác được những gì thread async đã làm.** Email đã gửi, hàng đã giữ, dù đơn hàng bị rollback.

4. **`@Async` và `@Transactional` trên cùng một method là hợp lệ**: proxy đẩy việc sang thread mới trước, rồi transaction được mở trong thread mới đó. Transaction đó độc lập với caller.

5. **Lazy loading sang thread khác**: truyền một entity có quan hệ lazy sang thread khác rồi truy cập quan hệ đó sẽ ném `LazyInitializationException`, vì session Hibernate đã đóng hoặc không gắn với thread mới.

6. **Virtual threads (Java 21) không thay đổi điều này**: mỗi virtual thread cũng có ThreadLocal riêng, nên transaction vẫn không lan sang.

> 💡 **Liên hệ .NET**: `TransactionScope` mặc định cũng không đi theo `async/await` qua các continuation; bạn phải tạo scope với `TransactionScopeAsyncFlowOption.Enabled` để ambient transaction "chảy" theo luồng async. Spring không có tùy chọn tương đương cho thread pool; với code reactive, Spring dùng Reactor `Context` thay cho ThreadLocal (Phần 11).

### 10.3. Danh sách các lý do khiến @Transactional "không chạy"

Khi gặp câu hỏi "transaction của tôi không rollback, vì sao?", hãy đi qua danh sách này:

1. **Self-invocation**: gọi method trong cùng class, không qua proxy (Phần 4).
2. **Bean không do Spring quản lý**: object tự tạo bằng `new` không có proxy.
3. **Exception là checked** nên commit, hoặc **exception bị nuốt** trong method (Phần 8.1).
4. **Nhiều transaction manager, dùng nhầm**: `@Transactional` không chỉ định thì dùng manager primary, trong khi repository lại thuộc một datasource khác. Transaction được mở trên DB này, còn SQL chạy trên DB kia.
5. **Bean bị tạo quá sớm, không được auto-proxy**: log khởi động có dòng "Bean 'x' is not eligible for getting processed by all BeanPostProcessors". Thường do bean đó bị một `BeanPostProcessor` hoặc `@Configuration` cấp thấp phụ thuộc vào.
6. **Database engine không hỗ trợ transaction**: ví dụ bảng MySQL dùng engine MyISAM.
7. **Gọi trong `@PostConstruct`**: lúc đó proxy có thể chưa sẵn sàng, và lời gọi lại là self-invocation.
8. **Method private, final, static** (Phần 10.1).

### 10.4. Không làm I/O chậm trong transaction

**Bài toán.** Method `placeOrder` lưu đơn hàng, gọi HTTP sang cổng thanh toán (mất 2 giây), rồi gửi email xác nhận, tất cả trong một `@Transactional`.

Ba hậu quả:
1. **Giữ connection DB suốt thời gian chờ.** Trong 2 giây gọi HTTP, connection vẫn bị giữ nhưng không làm gì. Nếu cổng thanh toán chậm lên 10 giây, chỉ cần vài chục request đồng thời là connection pool cạn sạch, và cả những API không liên quan tới thanh toán cũng bị treo.
2. **Giữ row lock lâu**, làm các transaction khác cùng đụng vào những dòng đó phải chờ, tăng nguy cơ deadlock.
3. **Side effect không rollback được**: email đã gửi rồi, sau đó transaction rollback vì lỗi khác, khách nhận email xác nhận cho một đơn hàng không tồn tại.

**Pattern đúng**: chuẩn bị dữ liệu và gọi những gì cần gọi *trước*, mở một transaction **ngắn** chỉ để ghi DB, rồi **sau khi commit** mới làm các việc ra bên ngoài (qua event `AFTER_COMMIT`, hoặc qua **Transactional Outbox**: ghi một bản ghi "cần gửi" vào bảng outbox trong cùng transaction, một tiến trình khác đọc bảng đó và gửi đi).

Liên quan: **`spring.jpa.open-in-view`** (mặc định `true` trong Spring Boot, và Boot in cảnh báo khi khởi động nếu bạn không đặt tường minh) giữ `EntityManager`, và có thể cả connection, mở suốt toàn bộ request, kể cả lúc render response. Với REST API nên tắt (`false`).

**Khi phỏng vấn, trả lời gọn như sau:** *"`@Transactional` không có tác dụng trên method private, static, và final; method final còn có thể gây NPE vì nó chạy trên instance proxy có field null. Từ Spring 6, protected và package-private hoạt động với CGLIB. Transaction gắn với ThreadLocal nên không lan sang `@Async` hay `CompletableFuture`; code async còn có thể chạy trước khi commit và không thấy dữ liệu, nên tôi dùng `@TransactionalEventListener(AFTER_COMMIT)`. Tôi cũng giữ transaction ngắn, không gọi HTTP hay gửi mail bên trong, vì nó giữ connection và side effect không rollback được."*

---

## Phần 11: Programmatic transaction: TransactionTemplate, PlatformTransactionManager

### 11.1. Bài toán: khi annotation không đủ linh hoạt

`@Transactional` gắn ranh giới transaction vào **ranh giới method**. Nhưng có những lúc bạn cần ranh giới khác:

- **Import 10.000 dòng**: một transaction cho cả 10.000 dòng thì quá dài (giữ lock lâu, lỗi dòng cuối mất hết). Bạn muốn mỗi 500 dòng là một transaction, ngay trong một vòng lặp của *một* method.
- **Tránh self-invocation** (Phần 4) mà không muốn tách class.
- **Quyết định commit hay rollback lúc runtime** dựa trên kết quả kiểm tra, không qua exception.
- **Code không phải Spring bean**, hoặc cần transaction trong `@PostConstruct` / lúc khởi động (khi proxy chưa sẵn sàng).

Đó là lúc dùng **programmatic transaction** (quản lý transaction bằng code).

### 11.2. TransactionTemplate

**`TransactionTemplate`** nhận một đoạn code (lambda), chạy nó trong một transaction: thành công thì commit, ném `RuntimeException` hoặc `Error` thì rollback. Nó làm đúng những gì `TransactionInterceptor` làm, chỉ khác là bạn tự quyết định đoạn code nào nằm trong transaction.

**Tình huống: import theo từng chunk 500 dòng.**

```java
@Service
@Slf4j
public class BatchImporter {
    private final TransactionTemplate tx;
    private final RowRepository repo;

    public BatchImporter(PlatformTransactionManager tm, RowRepository repo) {
        this.tx = new TransactionTemplate(tm);   // tạo instance riêng, không sửa bean dùng chung
        this.tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.tx.setTimeout(30);                  // giây
        this.repo = repo;
    }

    public void importAll(List<Row> rows) {
        // Mỗi chunk 500 dòng một transaction: chunk sau lỗi không làm mất chunk trước
        for (List<Row> chunk : partition(rows, 500)) {
            Integer saved = tx.execute(status -> {
                repo.saveAll(chunk);
                if (chunk.stream().anyMatch(Row::isInvalid)) {
                    status.setRollbackOnly(); // đánh dấu rollback chunk này, không cần ném exception
                    return 0;
                }
                return chunk.size();
            });
            log.info("Chunk xong, lưu {} dòng", saved);
        }
        // Dùng tx.executeWithoutResult(status -> ...) khi không cần giá trị trả về
    }

    private static <T> List<List<T>> partition(List<T> list, int size) {
        List<List<T>> out = new ArrayList<>();
        for (int i = 0; i < list.size(); i += size) {
            out.add(list.subList(i, Math.min(i + size, list.size())));
        }
        return out;
    }
}
```

**Kết quả chạy** với 1.200 dòng, trong đó chunk thứ hai có một dòng không hợp lệ:

```
Chunk xong, lưu 500 dòng
Chunk xong, lưu 0 dòng
Chunk xong, lưu 200 dòng
```

DB chứa 700 dòng: chunk 1 (500) và chunk 3 (200) đã commit, chunk 2 bị rollback vì `status.setRollbackOnly()`.

Chi tiết cần biết:
- `TransactionTemplate` rollback khi callback ném `RuntimeException` hoặc `Error`. **Checked exception không ném được qua `TransactionCallback`** (chữ ký của nó không khai báo `throws`), nên phải bọc lại trong một unchecked exception.
- `TransactionTemplate` là thread-safe để dùng chung, nhưng **cấu hình của nó là dùng chung**. Bean `TransactionTemplate` do Boot tạo sẵn mà bị bạn gọi `setPropagationBehavior` thì mọi chỗ khác dùng nó cũng bị đổi theo. Vì vậy ví dụ trên tạo instance riêng.

### 11.3. Mức thấp nhất: dùng trực tiếp PlatformTransactionManager

`TransactionTemplate` thực chất chỉ là lớp bọc tiện lợi quanh `PlatformTransactionManager`. Bạn có thể gọi trực tiếp, giống hệt cách `TransactionInterceptor` làm bên trong:

```java
DefaultTransactionDefinition def = new DefaultTransactionDefinition();
def.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
TransactionStatus status = tm.getTransaction(def);   // mở (hoặc tham gia) transaction
try {
    // ... công việc
    tm.commit(status);
} catch (RuntimeException e) {
    tm.rollback(status);
    throw e;
}
```

Cách này dài dòng và dễ quên rollback, nên chỉ dùng khi viết hạ tầng (framework, thư viện). Code nghiệp vụ nên dùng `TransactionTemplate`.

### 11.4. Reactive

Với code reactive (WebFlux, R2DBC), không có "một thread cho một request", nên ThreadLocal không dùng được. Spring cung cấp:
- **`TransactionalOperator`**: phiên bản reactive của `TransactionTemplate`, dùng kiểu `operator.transactional(mono)`.
- Hoặc `@Transactional` trên method trả về `Mono`/`Flux`, khi có `ReactiveTransactionManager`.

Trong cả hai trường hợp, trạng thái transaction được truyền theo **Reactor `Context`** (một dạng ngữ cảnh đi theo chuỗi reactive), không phải ThreadLocal.

### 11.5. Callback theo vòng đời transaction

Bạn có thể đăng ký code chạy ở các thời điểm của transaction hiện tại: trước commit, sau commit, sau khi hoàn tất. Ứng dụng phổ biến nhất là gửi message chỉ khi DB đã commit thành công:

```java
TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
    @Override
    public void afterCommit() {
        kafkaTemplate.send("orders", event); // chỉ gửi khi DB đã commit
    }
});
```

Nếu transaction rollback, `afterCommit()` không bao giờ được gọi, nên không có message "ma". Cách khai báo gọn hơn là publish một event rồi xử lý bằng `@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)`.

> ⚠️ Cả hai cách trên đều có một khe hở: nếu ứng dụng crash **sau khi commit nhưng trước khi gửi xong** message, message bị mất. Muốn đảm bảo tuyệt đối thì dùng Transactional Outbox (câu Q19).

**Khi phỏng vấn, trả lời gọn như sau:** *"Tôi dùng programmatic transaction khi cần ranh giới transaction nhỏ hơn một method, ví dụ chia batch lớn thành nhiều transaction, khi cần tránh self-invocation, hoặc khi quyết định rollback dựa trên logic thay vì exception. `TransactionTemplate` chạy một lambda trong transaction và cho phép `status.setRollbackOnly()`; nên tạo instance riêng vì cấu hình của nó dùng chung. Với reactive thì dùng `TransactionalOperator`, transaction đi theo Reactor Context thay vì ThreadLocal."*

---

## Góc nhìn từ .NET

Bảng đối chiếu nhanh:

| Spring | .NET | Ghi chú |
|---|---|---|
| `@Transactional` (khai báo bằng annotation, chạy qua proxy) | `TransactionScope` (ambient, viết tường minh bằng `using`) hoặc `DbContext.Database.BeginTransaction()` | .NET không có transaction khai báo bằng attribute có sẵn |
| Propagation REQUIRED | `TransactionScopeOption.Required` (mặc định) | Tham gia transaction đang có, chưa có thì tạo mới |
| REQUIRES_NEW | `TransactionScopeOption.RequiresNew` | Luôn tạo transaction mới |
| NOT_SUPPORTED | `TransactionScopeOption.Suppress` | Chạy ngoài transaction |
| NESTED | Không có trong `TransactionScope`; EF Core 5+ có `CreateSavepoint()` | Savepoint phải gọi thủ công |
| Isolation mặc định là mặc định của DB | **`TransactionScope` mặc định `Serializable`** | Bẫy lớn của .NET, thường phải đặt `ReadCommitted` |
| Mặc định không có timeout | `TransactionScope` mặc định **1 phút** | |
| Gắn với ThreadLocal, không sang thread khác | Ambient transaction theo luồng; với `async/await` phải bật `TransactionScopeAsyncFlowOption.Enabled` | |
| Rollback khi exception (loại rollback) lan ra interceptor | Rollback nếu không gọi `scope.Complete()` trước `Dispose()` | Ngược nhau: .NET "commit tường minh", Spring "commit nếu không có exception" |
| Inner lỗi đánh dấu rollback-only, outer commit thì `UnexpectedRollbackException` | Inner scope không `Complete()`, outer `Dispose` ném `TransactionAbortedException` | Ý tưởng giống nhau |
| JTA, transaction phân tán | Nâng cấp lên MSDTC (.NET Framework); .NET Core/5+ hạn chế (có lại distributed transaction trên Windows từ .NET 7) | |
| Hibernate flush khi commit | `SaveChanges()` của EF Core tự bọc trong transaction | |
| Aspect của Spring AOP | Action filter, middleware, Castle DynamicProxy, source generator, `DispatchProxy` | `DispatchProxy` tương đương JDK dynamic proxy |
| Self-invocation không qua proxy | Cũng xảy ra với DynamicProxy/DispatchProxy | Cùng bản chất proxy |

Những khác biệt quan trọng nhất, cần nói được bằng lời:

**1. Khai báo so với tường minh, và "ai quyết định commit".** Trong .NET bạn viết `using (var scope = new TransactionScope()) { ...; scope.Complete(); }`. Transaction chỉ commit khi bạn gọi `Complete()`, nên mặc định là an toàn: quên gọi thì rollback. Trong Spring, `@Transactional` commit **mặc định** nếu không có exception thuộc loại rollback lan ra. Hệ quả là hai lỗi rất "Spring": checked exception vẫn commit (Phần 8.1), và nuốt exception trong method thì vẫn commit.

**2. Isolation mặc định.** `TransactionScope` mặc định `Serializable` (an toàn nhưng chậm, dễ deadlock), nên dev .NET thường đã quen đặt lại `ReadCommitted`. Spring mặc định dùng isolation của DB, thường là READ COMMITTED. Chuyển code sang Spring mà ngầm dựa vào Serializable sẽ xuất hiện race condition như lost update (Phần 7.5).

**3. Proxy và self-invocation.** Nếu bạn từng dùng interceptor của Castle DynamicProxy (qua Autofac chẳng hạn), bạn đã gặp đúng giới hạn này: gọi method nội bộ không qua interceptor. Filter của ASP.NET Core thì không gặp vì nó chỉ bọc action của controller. Trong Spring, transaction nằm ở tầng service, nên giới hạn proxy ảnh hưởng hằng ngày.

**4. Async.** .NET dùng `AsyncLocal` để ambient transaction đi theo `async/await` (khi bật `TransactionScopeAsyncFlowOption.Enabled`). Java truyền thống dùng thread-per-request và ThreadLocal, nên transaction không bao giờ "đi theo" sang thread khác; code reactive thì dùng Reactor Context.

Dev .NET hay nhầm hai điều: tưởng exception nào cũng rollback (thực tế checked exception commit), và tưởng gọi method nội bộ vẫn có transaction.

---

## Câu hỏi phỏng vấn thường gặp

### Cơ bản

**Q1. AOP là gì? Cho ví dụ cross-cutting concern.**
<details><summary>Đáp án</summary>

AOP là kỹ thuật tách các mối quan tâm "cắt ngang" như logging, transaction, security, caching, metrics, retry ra khỏi code nghiệp vụ, viết chúng ở một chỗ rồi khai báo áp dụng cho nhiều method qua pointcut.

Nếu không có AOP, mỗi method nghiệp vụ phải tự viết đoạn mở transaction, ghi log, kiểm tra quyền. Code nghiệp vụ bị trộn lẫn với code hạ tầng (gọi là **tangling**), và cùng một đoạn hạ tầng bị rải ở hàng trăm chỗ (gọi là **scattering**). Trong Spring, rất nhiều annotation quen thuộc thực chất là AOP: `@Transactional`, `@Cacheable`, `@Async`, `@PreAuthorize`, `@Retryable`. Xem Phần 1.

**Điểm cộng**: nêu được hai từ scattering/tangling, và nói rõ Spring AOP chỉ hỗ trợ join point là lần thực thi method trên Spring bean.

</details>

**Q2. Giải thích aspect, advice, pointcut, join point, weaving.**
<details><summary>Đáp án</summary>

Aspect là class chứa logic cắt ngang; join point là điểm có thể chen logic vào (với Spring là một lần gọi method); pointcut là biểu thức chọn join point; advice là code chạy tại đó kèm thời điểm; weaving là quá trình gắn aspect vào target.

Cách dễ nhớ: pointcut trả lời "ở đâu", advice trả lời "làm gì và khi nào". Spring weaving lúc runtime bằng cách tạo proxy khi khởi tạo bean, còn AspectJ weaving lúc compile hoặc lúc nạp class bằng cách sửa bytecode. Xem bảng ở Phần 1.3.

**Điểm cộng**: gắn từng thuật ngữ vào một ví dụ cụ thể như `TimingAspect`, thay vì đọc định nghĩa.

</details>

**Q3. Các loại advice? Khi nào dùng @Around?**
<details><summary>Đáp án</summary>

Có 5 loại: `@Before`, `@AfterReturning`, `@AfterThrowing`, `@After`, `@Around`. Dùng `@Around` khi cần kiểm soát toàn bộ lời gọi.

`@Around` cần cho các trường hợp như đo thời gian, retry, cache (không gọi method nếu đã có kết quả), sửa tham số hoặc kết quả, bắt và chuyển đổi exception. Nó phải gọi `proceed()` và trả về kết quả; quên `return` thì caller nhận `null`, quên `proceed()` thì method gốc không chạy. `@AfterThrowing` chỉ quan sát được exception chứ không nuốt được. Xem Phần 2.2.

**Điểm cộng**: nhắc nguyên tắc trong tài liệu Spring là dùng loại advice "yếu nhất mà đủ dùng" để giảm rủi ro.

</details>

**Q4. JDK dynamic proxy và CGLIB khác nhau thế nào?**
<details><summary>Đáp án</summary>

JDK proxy tạo một class implement cùng interface với target, nên target phải có interface và chỉ inject được theo interface. CGLIB sinh class con của target, nên inject theo class được, nhưng không chặn được class/method `final` và `private`.

JDK proxy dùng `java.lang.reflect.Proxy` và `InvocationHandler`. CGLIB được Spring đóng gói lại trong `spring-core`, và Spring dùng Objenesis để tạo instance proxy mà không gọi constructor. Spring Boot 2.0+ mặc định dùng CGLIB (`spring.aop.proxy-target-class=true`) để tránh lỗi `BeanNotOfRequiredTypeException` khi inject theo class cụ thể. Xem Phần 3.

**Điểm cộng**: nói được rằng cả hai đều ủy quyền sang một target riêng, nên cả hai đều bị self-invocation.

</details>

**Q5. `@Transactional` mặc định rollback với exception nào?**
<details><summary>Đáp án</summary>

Chỉ với `RuntimeException` (và lớp con) và `Error`. Checked exception thì vẫn commit.

Muốn rollback cả checked exception thì dùng `rollbackFor = Exception.class`. Từ Spring 6.2 có thể đổi mặc định toàn cục bằng `@EnableTransactionManagement(rollbackOn = RollbackOn.ALL_EXCEPTIONS)`. Ngoài ra, nếu exception bị bắt và nuốt trong method thì interceptor không thấy, và cũng commit. Xem Phần 8.1.

**Điểm cộng**: giải thích nguồn gốc từ triết lý EJB (checked là lỗi nghiệp vụ phục hồi được), và nêu ví dụ bug thật với `IOException`.

</details>

**Q6. Propagation mặc định là gì? Liệt kê các propagation.**
<details><summary>Đáp án</summary>

Mặc định là REQUIRED. Có 7 loại: REQUIRED, REQUIRES_NEW, NESTED, SUPPORTS, MANDATORY, NOT_SUPPORTED, NEVER.

REQUIRED tham gia transaction đang có hoặc tạo mới; REQUIRES_NEW luôn tạo transaction vật lý mới; NESTED dùng savepoint; SUPPORTS có thì tham gia, không thì chạy không transaction; MANDATORY bắt buộc phải có sẵn; NOT_SUPPORTED tạm dừng transaction; NEVER cấm có transaction. Xem bảng ở Phần 6.7.

**Điểm cộng**: cho được tình huống thực tế cho từng loại, ví dụ REQUIRES_NEW cho audit log, MANDATORY để bảo vệ method trừ tiền.

</details>

**Q7. Đặt `@Transactional` ở tầng nào?**
<details><summary>Đáp án</summary>

Ở tầng service, vì đó là ranh giới của một use case (unit of work).

Đặt ở controller thì transaction kéo dài cả lúc validate input và serialize response, giữ connection và lock lâu vô ích. Đặt ở từng repository thì không đủ, vì một use case gồm nhiều lần gọi repository cần được thực hiện nguyên tử. Xem Phần 5.4.

**Điểm cộng**: nhắc rằng Spring Data repository đã có `@Transactional` sẵn, nên gọi `save()` riêng lẻ cũng có transaction của riêng nó, nhưng như vậy là mỗi lần gọi một transaction.

</details>

### Trung cấp

**Q8. Self-invocation problem là gì? Cách khắc phục?**
<details><summary>Đáp án</summary>

Khi một method trong bean gọi method khác của chính bean đó (`this.method()`), lời gọi không đi qua proxy, nên `@Transactional`, `@Async`, `@Cacheable` trên method được gọi bị bỏ qua.

Nguyên nhân: proxy chuyển lời gọi sang object target, và bên trong target thì `this` là chính target, không phải proxy. Cách khắc phục theo thứ tự ưu tiên: tách method sang bean khác (khuyên dùng); dùng `TransactionTemplate`; tự inject chính mình qua `ObjectProvider` hoặc `@Lazy`; `AopContext.currentProxy()` với `exposeProxy = true`; chuyển sang AspectJ weaving. Xem Phần 4.

**Điểm cộng**: giải thích được vì sao CGLIB (là class con) vẫn bị, vì proxy của Spring ủy quyền cho một target riêng chứ không gọi `super`; và phân biệt với class `@Configuration` ở full mode.

</details>

**Q9. REQUIRES_NEW và NESTED khác nhau thế nào?**
<details><summary>Đáp án</summary>

REQUIRES_NEW tạm dừng transaction ngoài và mở một transaction vật lý mới trên connection mới, commit độc lập. NESTED tạo savepoint trong cùng transaction, inner lỗi chỉ rollback về savepoint, nhưng outer rollback thì phần của inner cũng mất.

Với REQUIRES_NEW, khi outer rollback thì những gì inner đã commit vẫn còn. Với NESTED, inner chưa bao giờ commit riêng. NESTED cần transaction manager hỗ trợ savepoint (JDBC); với Hibernate, `JpaTransactionManager` ném `NestedTransactionNotSupportedException` ("JpaDialect does not support savepoints"), và về nguyên tắc savepoint cũng không rollback được persistence context. Xem Phần 6.4 và 6.5.

**Điểm cộng**: chỉ ra rủi ro REQUIRES_NEW cần hai connection cùng lúc cho mỗi request, có thể gây cạn pool hoặc deadlock pool khi tải cao.

</details>

**Q10. Giải thích dirty read, non-repeatable read, phantom read và isolation level tương ứng.**
<details><summary>Đáp án</summary>

Dirty read là đọc dữ liệu chưa commit, bị chặn từ READ_COMMITTED. Non-repeatable read là đọc lại một dòng thấy giá trị khác, bị chặn từ REPEATABLE_READ. Phantom read là chạy lại truy vấn thấy dòng mới xuất hiện, theo chuẩn chỉ SERIALIZABLE chặn được.

Spring mặc định dùng isolation của DB: PostgreSQL, Oracle, SQL Server là READ COMMITTED, MySQL InnoDB là REPEATABLE READ. Kịch bản minh họa từng bước cho mỗi hiện tượng ở Phần 7.2 đến 7.4.

**Điểm cộng**: nói về lost update (READ_COMMITTED không chặn được) và cách giải bằng `@Version`, `SELECT FOR UPDATE` hoặc update nguyên tử; nhắc MVCC khiến REPEATABLE READ của Postgres/MySQL chặn được phần lớn phantom.

</details>

**Q11. `readOnly = true` có tác dụng gì?**
<details><summary>Đáp án</summary>

Đó là gợi ý cho transaction manager. Với Hibernate, nó đặt flush mode MANUAL nên bỏ qua dirty checking và flush, và có thể không giữ snapshot entity.

Ngoài ra Spring gọi `Connection.setReadOnly(true)` cho driver tối ưu, và có thể dùng để định tuyến sang read replica qua routing datasource. Nó không đảm bảo chặn ghi trên mọi DB (PostgreSQL thì chặn), và chỉ có tác dụng khi bắt đầu transaction mới. Xem Phần 8.2.

**Điểm cộng**: nêu pattern `@Transactional(readOnly = true)` ở cấp class và ghi đè `@Transactional` cho method ghi.

</details>

**Q12. `@Transactional` trên private method có hoạt động không?**
<details><summary>Đáp án</summary>

Không, ở chế độ proxy mặc định. Proxy không override được và không chặn được method private, và Spring bỏ qua annotation một cách im lặng.

Từ Spring 6, protected và package-private hoạt động với CGLIB proxy. Method final cũng không hoạt động, và còn có thể gây NPE vì nó chạy trên instance proxy có field null. Muốn hỗ trợ private/final thì phải dùng AspectJ mode. Xem Phần 10.1.

**Điểm cộng**: nhắc bẫy Kotlin (class/method mặc định final) và plugin `kotlin-spring`.

</details>

**Q13. Gọi method `@Async` từ method `@Transactional`, method async có chung transaction không?**
<details><summary>Đáp án</summary>

Không. Transaction gắn với ThreadLocal, thread chạy method async không thấy nó.

Nguy hiểm hơn, method async có thể chạy trước khi transaction ngoài commit, nên đọc DB không thấy dữ liệu mới, gây lỗi "not found" ngẫu nhiên. Rollback ở thread chính cũng không hoàn tác được việc async đã làm. Cách giải: `@TransactionalEventListener(phase = AFTER_COMMIT)` kết hợp `@Async`, hoặc `registerSynchronization` với `afterCommit`. Xem Phần 10.2.

**Điểm cộng**: mô tả được race condition theo từng bước, và nhắc virtual thread cũng không thay đổi điều này.

</details>

**Q14. Timeout của `@Transactional` hoạt động thế nào?**
<details><summary>Đáp án</summary>

Đơn vị là giây. Spring tính deadline khi bắt đầu transaction, và các thao tác JDBC/JPA đi qua Spring nhận query timeout bằng thời gian còn lại; quá hạn thì ném `TransactionTimedOutException` hoặc lỗi query timeout.

Timeout không ngắt được code Java không truy cập DB, như vòng lặp CPU hay lời gọi HTTP. Đặt mặc định toàn cục trong Boot bằng `spring.transaction.default-timeout`. Xem Phần 8.3.

**Điểm cộng**: nói rõ muốn giới hạn lời gọi HTTP thì phải đặt timeout trên HTTP client, không trông vào transaction timeout.

</details>

**Q15. Có nhiều DataSource, làm sao chỉ định transaction manager?**
<details><summary>Đáp án</summary>

Dùng `@Transactional("reportingTxManager")` hoặc `@Transactional(transactionManager = "...")`, và đánh `@Primary` cho manager mặc định.

Để đỡ lặp, có thể tạo meta-annotation `@ReportingTx` mang sẵn `@Transactional("reportingTxManager")`. Nếu dùng nhầm manager, transaction được mở trên DB này trong khi SQL chạy trên DB kia, và không có gì được rollback. Transaction trải trên hai DB cần JTA/XA hoặc thiết kế saga/outbox; `ChainedTransactionManager` đã deprecated.

**Điểm cộng**: nói được vì sao `ChainedTransactionManager` không thật sự nguyên tử (commit lần lượt, cái sau lỗi thì cái trước đã commit rồi).

</details>

### Senior

**Q16. Bạn gặp "UnexpectedRollbackException: Transaction silently rolled back because it has been marked as rollback-only". Phân tích và xử lý.**
<details><summary>Đáp án</summary>

Một method REQUIRED bên trong ném RuntimeException, interceptor của nó đánh dấu transaction vật lý chung là rollback-only; outer bắt exception, chạy tiếp và cố commit, nên transaction manager rollback và ném exception này để báo commit không xảy ra.

Cách xử lý phụ thuộc nghiệp vụ: muốn rollback cả thì để exception lan ra; muốn inner độc lập thì dùng REQUIRES_NEW hoặc NESTED; muốn inner không gây rollback thì dùng `noRollbackFor` hoặc kiểm tra điều kiện trước thay vì dùng exception cho luồng bình thường. Không nên tắt `globalRollbackOnParticipationFailure`. Diễn biến từng bước ở Phần 9.

**Điểm cộng**: chỉ ra thủ phạm hay gặp là method của repository (Spring Data có `@Transactional`) ném `DataIntegrityViolationException` rồi bị bắt ở service.

</details>

**Q17. Ứng dụng bị treo khi tải cao, thread dump thấy nhiều thread chờ `HikariPool.getConnection`. Code có REQUIRES_NEW. Vì sao?**
<details><summary>Đáp án</summary>

Đây là deadlock connection pool: mỗi request giữ một connection cho transaction ngoài và chờ connection thứ hai cho REQUIRES_NEW; khi số request đồng thời đạt pool size, không ai lấy được connection thứ hai.

Không thread nào trả connection về được vì transaction ngoài đang chờ inner, nên tất cả chờ tới `connectionTimeout` rồi lỗi. Cách giải: tránh REQUIRES_NEW trên đường xử lý nóng, chuyển việc đó ra sau commit (qua event), đặt pool size tối thiểu bằng số thread nhân (số connection lồng nhau tối đa trừ 1) cộng 1 theo hướng dẫn pool sizing của HikariCP, hoặc giới hạn số request đồng thời. Diễn biến từng bước ở Phần 6.4.

**Điểm cộng**: biết đọc thread dump, và biết lỗi này không lộ ra khi test đơn lẻ mà chỉ khi tải cao.

</details>

**Q18. Viết aspect retry cho optimistic locking failure. Cần chú ý gì về thứ tự?**
<details><summary>Đáp án</summary>

Retry phải bao ngoài transaction, để mỗi lần thử là một transaction mới với persistence context mới (entity cũ đã stale, phải load lại).

Đặt `@Order` của aspect retry nhỏ hơn transaction interceptor (mặc định `LOWEST_PRECEDENCE`), hoặc retry ở bean gọi method `@Transactional`. Retry bên trong cùng transaction là vô nghĩa, vì transaction đã bị đánh dấu rollback-only và persistence context vẫn giữ entity cũ. Xem Phần 2.5.

```java
@Aspect @Component @Order(Ordered.HIGHEST_PRECEDENCE)
public class OptimisticRetryAspect {
    @Around("@annotation(retry)")
    public Object retry(ProceedingJoinPoint pjp, RetryOnConflict retry) throws Throwable {
        for (int attempt = 1; ; attempt++) {
            try {
                return pjp.proceed();   // mỗi lần gọi đi qua transaction interceptor bên trong: transaction mới
            } catch (ObjectOptimisticLockingFailureException e) {
                if (attempt >= retry.maxAttempts()) throw e;
            }
        }
    }
}
```

**Điểm cộng**: nhắc Spring Retry `@Retryable` hoặc Resilience4j, backoff kèm jitter, và chỉ retry thao tác idempotent.

</details>

**Q19. Gửi message Kafka sau khi lưu order: làm sao đảm bảo không gửi khi rollback và không mất khi crash?**
<details><summary>Đáp án</summary>

Dùng Transactional Outbox: ghi event vào bảng outbox trong cùng transaction với order, rồi một tiến trình riêng đọc outbox và gửi lên Kafka.

`@TransactionalEventListener(AFTER_COMMIT)` giải được nửa đầu (không gửi khi rollback), nhưng nếu crash giữa lúc commit và lúc gửi thì message bị mất. Với outbox, event và order được commit nguyên tử; relay (polling hoặc CDC như Debezium) gửi đi theo kiểu at-least-once, nên consumer phải idempotent. Tránh dùng 2PC/XA giữa DB và Kafka.

**Điểm cộng**: nêu được vì sao gửi Kafka *trước* commit cũng sai (gửi rồi mà DB rollback thì có message "ma").

</details>

**Q20. Vì sao không nên dùng `@Transactional` ở controller hoặc bao quanh HTTP call?**
<details><summary>Đáp án</summary>

Vì transaction dài giữ connection và lock, làm giảm throughput, tăng deadlock, và side effect bên ngoài không rollback được.

Một HTTP call chậm trong transaction giữ connection suốt thời gian chờ, chỉ cần dịch vụ ngoài chậm là cạn pool. Transaction nên ngắn và chỉ bao các thao tác DB; việc gọi ra ngoài làm sau commit. Kết hợp tắt `spring.jpa.open-in-view`. Xem Phần 10.4.

**Điểm cộng**: đưa ra pattern thay thế cụ thể (event AFTER_COMMIT, outbox).

</details>

**Q21. Method final trong bean có `@Transactional` ở class gây lỗi gì?**
<details><summary>Đáp án</summary>

CGLIB không override được method final, nên lời gọi chạy thẳng code gốc trên instance proxy, nơi các field dependency là `null`, dẫn tới NullPointerException, và tất nhiên không có transaction.

Instance proxy được tạo qua Objenesis mà không chạy constructor, và không được inject dependency, vì bình thường nó chỉ chuyển tiếp lời gọi sang target. Đây là bẫy phổ biến với Kotlin nếu thiếu plugin all-open/`kotlin-spring`. Xem Phần 10.1.

**Điểm cộng**: mô tả được luồng gọi từng bước dẫn tới NPE.

</details>

**Q22. Isolation trên inner method REQUIRED có tác dụng không?**
<details><summary>Đáp án</summary>

Không. Isolation, timeout, readOnly chỉ áp dụng khi tạo transaction mới; inner tham gia transaction của outer thì dùng thiết lập của outer.

Spring không cảnh báo gì, nên dễ tưởng nhầm là đang chạy SERIALIZABLE. Có thể bật `AbstractPlatformTransactionManager.setValidateExistingTransaction(true)` để Spring báo lỗi khi gặp khai báo mâu thuẫn. Xem Phần 7.8.

**Điểm cộng**: đề xuất đặt isolation ở method ngoài cùng của use case, hoặc dùng REQUIRES_NEW nếu thật sự cần isolation khác.

</details>

**Q23. Test với `@Transactional` trong `@SpringBootTest` có bẫy gì?**
<details><summary>Đáp án</summary>

Spring TestContext mặc định rollback sau mỗi test, và điều này che giấu nhiều lỗi chỉ xảy ra khi commit thật.

Bẫy cụ thể: (1) test và code chạy chung một transaction, nên che giấu `LazyInitializationException` và lỗi propagation; (2) code chạy ở thread khác (`@Async`, web server thật với `RANDOM_PORT`) không thấy dữ liệu test chưa commit; (3) Hibernate không flush nên lỗi vi phạm constraint không lộ ra (cần gọi `flush()`); (4) `@TransactionalEventListener(AFTER_COMMIT)` không chạy vì không có commit. Cách xử lý: `@Commit`, `TestTransaction`, hoặc tự dọn dữ liệu và dùng Testcontainers.

**Điểm cộng**: nói được khi nào bạn chủ động không dùng `@Transactional` trong test tích hợp.

</details>

**Q24. So sánh `@Transactional` với `TransactionScope` trong .NET.**
<details><summary>Đáp án</summary>

Cả hai là ambient transaction với propagation tương tự (Required, RequiresNew, Suppress); khác biệt chính là Spring khai báo qua proxy và commit tự động nếu không có exception, còn .NET viết tường minh bằng `using` và phải gọi `Complete()`.

`TransactionScope` mặc định Serializable và timeout 1 phút; Spring dùng mặc định của DB và không timeout. .NET cần `TransactionScopeAsyncFlowOption.Enabled` cho async; Spring gắn ThreadLocal (reactive dùng Reactor Context). Spring có NESTED (savepoint). Xem mục "Góc nhìn từ .NET".

**Điểm cộng**: nêu bẫy khi chuyển code: mất mức Serializable ngầm định, và checked exception vẫn commit.

</details>

**Q25. Khi nào chọn programmatic transaction thay declarative?**
<details><summary>Đáp án</summary>

Khi cần ranh giới transaction nhỏ hơn một method, khi cần tránh self-invocation, hoặc khi quyết định commit/rollback dựa trên logic thay vì exception.

Các tình huống khác: chia batch lớn thành nhiều transaction, code không phải Spring bean, cần transaction trong `@PostConstruct` hoặc lúc khởi động. Dùng `TransactionTemplate` (imperative) hoặc `TransactionalOperator` (reactive). Xem Phần 11.

**Điểm cộng**: nhắc tạo instance `TransactionTemplate` riêng khi cần cấu hình khác, vì cấu hình của bean dùng chung ảnh hưởng mọi nơi.

</details>

---

## Bẫy thường gặp & câu hỏi follow-up

**1. "Có exception là transaction rollback."**
- *Câu trả lời sai hay gặp*: "`@Transactional` sẽ rollback khi method ném exception."
- *Vì sao sai*: mặc định chỉ `RuntimeException` và `Error` gây rollback. Checked exception như `IOException` thì vẫn commit.
- *Trả lời đúng*: "Mặc định chỉ unchecked exception và Error rollback; checked exception commit, nên tôi dùng `rollbackFor = Exception.class` hoặc từ Spring 6.2 cấu hình `rollbackOn = ALL_EXCEPTIONS`."

**2. Nuốt exception trong method `@Transactional`.**
- *Sai*: "Tôi bắt exception và log lại cho an toàn, transaction vẫn tự rollback."
- *Vì sao sai*: interceptor chỉ thấy exception lan ra khỏi method. Bị bắt bên trong thì với nó là thành công, nên commit dữ liệu dở dang.
- *Đúng*: ném lại exception, hoặc nếu bắt buộc không ném thì gọi `setRollbackOnly()` (qua `TransactionTemplate` là sạch nhất).

**3. Self-invocation, và follow-up "CGLIB là class con, sao vẫn không chạy?".**
- *Sai*: "Với CGLIB thì `this` là proxy nên gọi nội bộ vẫn có transaction."
- *Vì sao sai*: proxy CGLIB của Spring không gọi `super.method()` mà ủy quyền cho một object target riêng; code chạy trong target nên `this` là target.
- *Đúng*: "Gọi nội bộ không qua proxy với cả JDK lẫn CGLIB; ngoại lệ duy nhất là class `@Configuration` ở full mode." Xem Phần 4.

**4. Dùng REQUIRES_NEW để "tránh rollback" mà không nghĩ tới tài nguyên.**
- *Sai*: "Cứ đặt REQUIRES_NEW cho method nào không muốn bị rollback theo."
- *Vì sao sai*: mỗi request cần hai connection cùng lúc, dễ cạn pool khi tải cao; inner có thể bị chặn bởi lock của chính outer; và dữ liệu có thể không nhất quán khi outer rollback.
- *Đúng*: chỉ dùng REQUIRES_NEW khi nghiệp vụ thật sự cần commit độc lập (audit log), tính tới pool size, hoặc chuyển việc đó ra sau commit.

**5. NESTED với JPA.**
- *Sai*: "Dùng NESTED với Spring Data JPA để rollback từng phần."
- *Vì sao sai*: với Hibernate, `JpaTransactionManager` ném `NestedTransactionNotSupportedException` ("JpaDialect does not support savepoints"; cờ `nestedTransactionAllowed` ở Spring 6.x mặc định là `true` nên lỗi không đến từ cờ này). Về nguyên tắc, savepoint cũng không rollback được persistence context.
- *Đúng*: NESTED dùng với JDBC transaction manager; với JPA thì dùng transaction riêng cho từng phần hoặc kiểm tra dữ liệu trước.

**6. Đặt isolation hoặc readOnly ở inner method.**
- *Sai*: "Method này có `isolation = SERIALIZABLE` nên chạy ở mức serializable."
- *Vì sao sai*: nếu nó tham gia transaction có sẵn (REQUIRED), các thuộc tính đó bị bỏ qua.
- *Đúng*: đặt ở method mở transaction; bật `validateExistingTransaction` để phát hiện mâu thuẫn.

**7. Gọi HTTP hoặc gửi mail trong transaction.**
- *Sai*: "Gửi mail trong transaction để nếu gửi lỗi thì rollback luôn."
- *Vì sao sai*: giữ connection và lock suốt thời gian chờ; và chiều ngược lại không đúng: gửi mail thành công rồi transaction rollback thì không "thu hồi" được mail.
- *Đúng*: transaction ngắn chỉ cho DB, việc gọi ra ngoài làm sau commit (event AFTER_COMMIT, outbox).

**8. `@Async` trong transaction đọc dữ liệu chưa commit.**
- *Sai*: "Method `@Async` được gọi từ method transactional thì chung transaction."
- *Vì sao sai*: transaction gắn ThreadLocal; thread async không thấy nó, và có thể chạy trước khi commit.
- *Đúng*: kích hoạt việc async sau commit bằng `@TransactionalEventListener(AFTER_COMMIT)` + `@Async`.

**9. Import nhầm `jakarta.transaction.Transactional`.**
- *Sai*: "Hai annotation `@Transactional` như nhau."
- *Vì sao sai*: bản jakarta không có `readOnly`, `isolation`, `timeout`, và thuộc tính rollback khác tên (`rollbackOn`, `dontRollbackOn`).
- *Đúng*: dùng `org.springframework.transaction.annotation.Transactional`.

**10. Kotlin final class/method.**
- *Sai*: "Kotlin dùng Spring y như Java."
- *Vì sao sai*: class và method Kotlin mặc định final, CGLIB không proxy được, dẫn tới không có transaction và có thể NPE.
- *Đúng*: dùng plugin `kotlin-spring`/all-open (Spring Initializr cấu hình sẵn).

**11. Follow-up: "Transaction bắt đầu lúc nào, lúc vào method hay lúc query đầu tiên?"**
- *Sai*: "Lúc chạy câu SQL đầu tiên."
- *Vì sao sai*: transaction manager bắt đầu transaction ngay khi interceptor chạy, trước khi vào method.
- *Đúng*: "Lúc vào method: `JpaTransactionManager` gọi `begin` trên `EntityManager`, `DataSourceTransactionManager` lấy connection và `setAutoCommit(false)`. Có thể trì hoãn việc lấy connection với Hibernate 5.2.10+ bằng `hibernate.connection.provider_disables_autocommit=true` khi pool đã tắt autocommit sẵn."

**12. Follow-up: "Rollback có hoàn tác thay đổi trên object Java không?"**
- *Sai*: "Có, entity quay về trạng thái cũ."
- *Vì sao sai*: rollback chỉ diễn ra ở database.
- *Đúng*: "Không; entity trong bộ nhớ vẫn mang giá trị đã sửa. Persistence context bị clear khi transaction kết thúc, nên đừng tái sử dụng các entity đó."

**13. Follow-up: "Làm sao biết code đang chạy trong transaction?"**
- *Sai*: "Nhìn annotation là biết."
- *Vì sao sai*: annotation có thể bị bỏ qua (self-invocation, private, bean không qua proxy...).
- *Đúng*: "Gọi `TransactionSynchronizationManager.isActualTransactionActive()`, hoặc bật log `logging.level.org.springframework.transaction.interceptor=TRACE` và `org.springframework.orm.jpa.JpaTransactionManager=DEBUG` để thấy transaction được mở và đóng."

---

## Bài tập thực hành

1. **Aspect đo thời gian**: viết annotation `@Timed` và một aspect `@Around` ghi log thời gian chạy. Sau đó kiểm chứng self-invocation: gọi một method `@Timed` qua `this` và qua bean khác, so sánh log. Bạn sẽ thấy chỉ lời gọi qua bean khác được ghi log.
2. **Propagation lab**: tạo `OuterService` và `InnerService`, thử các tổ hợp REQUIRED / REQUIRES_NEW / NESTED (dùng `JdbcTemplate` + H2 để NESTED hoạt động). Sau mỗi kịch bản, đếm số dòng trong DB và đối chiếu với diễn biến từng bước ở Phần 6. Tái hiện `UnexpectedRollbackException` như Phần 9.
3. **Checked exception**: viết method `@Transactional` lưu entity rồi ném `IOException`. Xác nhận dữ liệu đã được commit, sau đó sửa bằng `rollbackFor`.
4. **Pool deadlock**: cấu hình `spring.datasource.hikari.maximum-pool-size=2`, gọi song song 5 request vào method có REQUIRES_NEW lồng nhau. Quan sát timeout và thread dump, rồi sửa thiết kế.
5. **Isolation**: dùng hai thread và `CountDownLatch` để tái hiện non-repeatable read dưới READ_COMMITTED như kịch bản ở Phần 7.3, rồi kiểm tra lại dưới REPEATABLE_READ (dùng PostgreSQL qua Testcontainers). Làm thêm kịch bản lost update ở Phần 7.5 và sửa bằng `@Version`.
6. **TransactionTemplate batch**: import 10.000 dòng chia chunk 500, chunk nào có dòng lỗi thì rollback riêng chunk đó; log số dòng lưu được của từng chunk.

---

## Tài liệu tham khảo

- Spring Framework Reference — Aspect Oriented Programming with Spring: https://docs.spring.io/spring-framework/reference/
- Spring Framework Reference — Data Access, Transaction Management: https://docs.spring.io/spring-framework/reference/
- Spring Framework Javadoc (`Propagation`, `Isolation`, `TransactionTemplate`, `TransactionalEventListener`): https://docs.spring.io/spring-framework/docs/current/javadoc-api/
- AspectJ Programming Guide: https://eclipse.dev/aspectj/
- HikariCP — About Pool Sizing: https://github.com/brettwooldridge/HikariCP/wiki
- PostgreSQL Documentation — Transaction Isolation: https://www.postgresql.org/docs/
- Microsoft Docs — TransactionScope: https://learn.microsoft.com/dotnet/api/system.transactions.transactionscope
- Sách: "Java Persistence with Hibernate" (Bauer, King, Gregory), "Designing Data-Intensive Applications" (Kleppmann) — chương Transactions
