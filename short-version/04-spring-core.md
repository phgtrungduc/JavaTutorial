# Spring Core: IoC, Bean, AOP và @Transactional — bản rút gọn

> Đọc trong khoảng 90 phút. Bản đầy đủ: [01-ioc-di-bean.md](../04-spring-core/01-ioc-di-bean.md) và [02-aop-proxy-transaction.md](../04-spring-core/02-aop-proxy-transaction.md). Code chạy thử: [04-spring-core/examples/](../04-spring-core/examples/README.md).

Đây là file quan trọng nhất của vòng Spring. Gần như buổi phỏng vấn senior nào cũng có ít nhất một câu về constructor injection, bean scope, self-invocation hoặc propagation. Nửa đầu (mục 1–7) nói về container và bean; nửa sau (mục 8–15) nói về proxy, AOP và transaction. Hai nửa nối với nhau ở một ý duy nhất: **Spring thay bean của bạn bằng một proxy, và mọi "phép màu" như `@Transactional` chỉ chạy khi lời gọi đi qua proxy đó.**

## Mục lục

- [1. IoC và DI: giao quyền tạo object cho container](#1-ioc-và-di-giao-quyền-tạo-object-cho-container)
- [2. Khai báo bean và Configuration full mode vs lite mode](#2-khai-báo-bean-và-configuration-full-mode-vs-lite-mode)
- [3. Vì sao dùng constructor injection](#3-vì-sao-dùng-constructor-injection)
- [4. Nhiều bean cùng kiểu: Qualifier, Primary, List](#4-nhiều-bean-cùng-kiểu-qualifier-primary-list)
- [5. Bean scope và bài toán prototype trong singleton](#5-bean-scope-và-bài-toán-prototype-trong-singleton)
- [6. Bean lifecycle và BeanPostProcessor](#6-bean-lifecycle-và-beanpostprocessor)
- [7. Circular dependency](#7-circular-dependency)
- [8. AOP: khái niệm cốt lõi](#8-aop-khái-niệm-cốt-lõi)
- [9. Proxy: JDK dynamic proxy vs CGLIB](#9-proxy-jdk-dynamic-proxy-vs-cglib)
- [10. Self-invocation: vì sao Transactional tự nhiên không chạy](#10-self-invocation-vì-sao-transactional-tự-nhiên-không-chạy)
- [11. Transactional hoạt động thế nào bên trong](#11-transactional-hoạt-động-thế-nào-bên-trong)
- [12. Rollback rules: exception nào thì rollback](#12-rollback-rules-exception-nào-thì-rollback)
- [13. Propagation: REQUIRED, REQUIRES_NEW, NESTED](#13-propagation-required-requires_new-nested)
- [14. UnexpectedRollbackException](#14-unexpectedrollbackexception)
- [15. Isolation level](#15-isolation-level)
- [16. Khi nào Transactional không chạy: danh sách kiểm tra](#16-khi-nào-transactional-không-chạy-danh-sách-kiểm-tra)
- [Câu hỏi phỏng vấn hay gặp nhất](#câu-hỏi-phỏng-vấn-hay-gặp-nhất)
- [Bẫy kinh điển (tóm tắt)](#bẫy-kinh-điển-tóm-tắt)
- [Checklist trước buổi phỏng vấn](#checklist-trước-buổi-phỏng-vấn)

---

## 1. IoC và DI: giao quyền tạo object cho container

**Bài toán.** Nếu `OrderService` tự viết `private final PaymentGateway gateway = new StripeGateway();` thì có ba vấn đề: muốn đổi sang VNPay phải sửa `OrderService`; unit test sẽ gọi Stripe thật vì không có cách nào đưa mock vào; và nếu mỗi class tự `new` thì mỗi chỗ có một connection pool riêng, không ai đóng chúng khi tắt ứng dụng. Gốc rễ là class vừa làm nghiệp vụ, vừa tự quyết định và tự tạo những thứ nó phụ thuộc.

**IoC (Inversion of Control, đảo ngược quyền điều khiển)** là nguyên lý: quyền tạo và điều phối object được giao cho framework/container, code của bạn chỉ làm phần việc của mình. **DI (Dependency Injection)** là cách hiện thực IoC phổ biến nhất: object chỉ **khai báo** nó cần gì (thường qua tham số constructor), còn container **cung cấp**.

```java
public class OrderService {
    private final PaymentGateway gateway;
    public OrderService(PaymentGateway gateway) { this.gateway = gateway; } // container (hoặc test) truyền vào
}
```

Lợi ích: liên kết lỏng (phụ thuộc interface), dễ test (`new OrderService(mockGateway)`), và vòng đời được quản lý tập trung, kể cả việc container bọc proxy (transaction, cache, security) quanh bean mà class không hề biết. DI chỉ là một dạng IoC; dạng khác là service locator (`context.getBean(...)`), template method (`JdbcTemplate` gọi lại `RowMapper` của bạn), event. Service locator vẫn là IoC nhưng bị coi là anti-pattern trong code nghiệp vụ vì nó giấu dependency bên trong method.

**BeanDefinition.** Object do container tạo và quản lý gọi là **bean**. Container không tạo bean ngay: trước tiên nó đọc cấu hình (component scan, `@Configuration`, auto-config của Boot) thành các **`BeanDefinition`**, tức "bản vẽ" mô tả class nào, scope gì, phụ thuộc gì, init/destroy method nào. Giữa lúc có bản vẽ và lúc xây nhà có một khe để sửa bản vẽ (`BeanFactoryPostProcessor`, mục 6). Đó là chỗ placeholder `${...}` được thay giá trị và auto-configuration của Boot hoạt động.

**`ApplicationContext` vs `BeanFactory`.** `ApplicationContext` mở rộng `BeanFactory`, thêm việc tạo mọi singleton ngay lúc khởi động (eager), tự đăng ký các post processor, event, i18n, `Environment`/profile. Thực tế luôn dùng `ApplicationContext`. Eager init giúp **fail-fast**: thiếu bean hay sai cấu hình thì ứng dụng không khởi động được ngay lúc deploy, thay vì nổ ở request đầu tiên trên production.

> 💡 Liên hệ .NET: tư tưởng giống hệt `builder.Services.AddScoped<IPaymentGateway, StripeGateway>()`. Khác biệt lớn: .NET đăng ký tường minh từng service, Spring mặc định **quét annotation** để tự tìm bean.

**Trả lời phỏng vấn:** *"IoC là nguyên lý giao quyền tạo và điều phối object cho framework; DI là cách hiện thực phổ biến nhất, object khai báo dependency qua constructor và container cung cấp. Lợi ích là liên kết lỏng, dễ test bằng mock, vòng đời quản lý tập trung kể cả việc bọc proxy. Bên trong, Spring đọc cấu hình thành `BeanDefinition` trước, cho `BeanFactoryPostProcessor` sửa, rồi mới tạo bean. `ApplicationContext` tạo singleton ngay khi khởi động nên lỗi cấu hình lộ ra sớm."*

📖 Chi tiết: [Phần 1](../04-spring-core/01-ioc-di-bean.md#phần-1-ioc-và-di-là-gì), [Phần 2](../04-spring-core/01-ioc-di-bean.md#phần-2-beanfactory-vs-applicationcontext) của bản full

---

## 2. Khai báo bean và Configuration full mode vs lite mode

Có hai cách khai báo bean. **Cách 1: stereotype annotation + component scan.** `@SpringBootApplication` quét package của class main và mọi package con, tìm class có `@Component` hoặc các biến thể: `@Service` (thuần ngữ nghĩa), `@Controller`/`@RestController` (Spring MVC nhận diện làm handler), và `@Repository`, cái duy nhất có thêm hành vi thật là **exception translation**: dịch `SQLException`/exception của JPA, Hibernate thành hệ `DataAccessException` chung của Spring.

> ⚠️ Bẫy: class main ở `com.example.app`, service ở `com.example.shared` (không phải package con) thì không được quét, và bạn nhận `NoSuchBeanDefinitionException`.

**Cách 2: method `@Bean` trong class `@Configuration`.** Dùng cho class của thư viện (không gắn `@Component` được, ví dụ `HikariDataSource`) hoặc khi cần logic khởi tạo.

**Câu đố full mode.** Hai method `@Bean` cùng gọi `dataSource()`:

```java
@Configuration
public class AppConfig {
    @Bean public DataSource dataSource() { return new HikariDataSource(); }
    @Bean public JdbcTemplate jdbcTemplate() { return new JdbcTemplate(dataSource()); }
    @Bean public NamedParameterJdbcTemplate namedJdbc() { return new NamedParameterJdbcTemplate(dataSource()); }
}
```

Theo Java thuần, mỗi lần gọi `dataSource()` tạo một pool mới, vậy là ba pool? **Không**, nếu class có `@Configuration`. Ở **full mode** (mặc định `proxyBeanMethods = true`), Spring dùng CGLIB sinh **class con** `AppConfig$$SpringCGLIB$$0` override mọi method `@Bean`: "container đã có bean `dataSource` chưa? Có thì trả bean đó, chưa thì gọi `super.dataSource()` rồi đăng ký". Instance config mà Spring dùng chính là class con này, nên `this.dataSource()` đi vào method override và nhận lại singleton.

**Lite mode** (`@Bean` trong `@Component` thường, hoặc `@Configuration(proxyBeanMethods = false)`) không có class con, nên `dataSource()` là lời gọi Java thuần, **tạo object mới mỗi lần**. Spring Boot dùng `proxyBeanMethods = false` cho hầu hết auto-configuration để khởi động nhanh hơn và thân thiện với GraalVM native image.

Bài học: **luôn nhận dependency qua tham số method `@Bean`** (`@Bean JdbcTemplate jdbcTemplate(DataSource ds)`), khi đó code đúng ở cả hai mode. Hệ quả của CGLIB ở full mode: class `@Configuration` không được `final`, method `@Bean` không được `private`/`final`.

**Trả lời phỏng vấn:** *"Bean khai báo bằng stereotype cho component scan, hoặc method `@Bean` cho class bên thứ ba. Các stereotype chủ yếu khác ngữ nghĩa, riêng `@Repository` thêm exception translation. `@Configuration` full mode được CGLIB tạo class con nên `@Bean` method gọi nhau vẫn nhận singleton; lite mode là lời gọi Java thuần, tạo object mới. Vì vậy tôi luôn nhận dependency qua tham số, và Boot dùng `proxyBeanMethods = false` cho auto-config."*

▶ Chạy thử: `mvn -q -f 04-spring-core/examples/pom.xml test -Dtest=ConfigurationModeTest` — full mode in class `$$SpringCGLIB$$` và chỉ có 1 pool, lite mode tạo 3 pool.

📖 Chi tiết: [Phần 3 của bản full](../04-spring-core/01-ioc-di-bean.md#phần-3-khai-báo-bean-stereotype-annotation-configuration-và-bean)

---

## 3. Vì sao dùng constructor injection

Có ba "cửa" đưa dependency vào: **constructor** (tham số constructor), **setter** (container gọi setter sau khi tạo object), **field** (`@Autowired` trên field, gán bằng reflection). Câu hỏi "chọn cái nào, vì sao" gần như chắc chắn gặp. Đừng chỉ nói "vì Spring khuyên", hãy nêu lý do:

1. **Bất biến.** Field khai báo được `final`, không ai gán lại, và theo Java Memory Model field `final` được publish an toàn sang các thread khác sau khi constructor xong. Singleton được hàng trăm thread dùng chung nên đây là điểm cộng thật.
2. **Không có trạng thái "nửa vời".** Với field injection, có lúc object đã tồn tại nhưng field còn `null`. Với constructor, có object là có đủ dependency.
3. **Dễ test không cần Spring.** `new OrderService(mockRepo, mockGateway)`. Field injection buộc test dùng reflection hoặc dựng cả context.
4. **Lộ code smell.** Constructor 8–10 tham số trông rất khó chịu, và đó là tín hiệu tốt: class vi phạm Single Responsibility. Field injection giấu vấn đề này.
5. **Phát hiện vòng lặp phụ thuộc ngay lúc khởi động** (mục 7).

```java
@Service
@RequiredArgsConstructor          // Lombok sinh constructor cho mọi field final
public class OrderService {
    private final OrderRepository repo;
    private final PaymentGateway gateway;
}   // Từ Spring 4.3, class chỉ có một constructor thì không cần @Autowired
```

Setter injection hợp với dependency **tùy chọn** có giá trị mặc định. Field injection chỉ chấp nhận trong test class.

> 💡 Liên hệ .NET: ASP.NET Core DI chỉ có constructor injection, nên với bạn đây là thói quen tự nhiên. Primary constructor của C# 12 gọn tương tự Lombok `@RequiredArgsConstructor`.

**Trả lời phỏng vấn:** *"Tôi dùng constructor injection, thường qua `@RequiredArgsConstructor`: field `final` nên bất biến và an toàn khi chia sẻ giữa các thread, object luôn đủ dependency, unit test chỉ cần `new` với mock mà không cần Spring, constructor quá dài là tín hiệu class làm quá nhiều việc, và vòng lặp phụ thuộc lộ ra ngay lúc khởi động. Setter chỉ cho dependency tùy chọn, field injection chỉ trong test."*

📖 Chi tiết: [Phần 4 của bản full](../04-spring-core/01-ioc-di-bean.md#phần-4-các-kiểu-injection-constructor-setter-field)

---

## 4. Nhiều bean cùng kiểu: Qualifier, Primary, List

Có hai bean `EmailSender` và `SmsSender` cùng implement `NotificationSender`, service lại cần `NotificationSender`: không có thêm thông tin thì Spring ném `NoUniqueBeanDefinitionException`. Spring chọn theo thứ tự: tìm theo **kiểu** (có xét generic) → lọc theo **`@Qualifier`** ở injection point nếu có → chọn bean **`@Primary`** → `@Priority` cao nhất → cuối cùng so **tên bean với tên tham số**. Điểm hay bị hỏi: **`@Qualifier` thắng `@Primary`**, vì `@Primary` là "mặc định khi không ai nói gì", còn `@Qualifier` là "người dùng đã nói rõ muốn cái nào".

Khi cần **tất cả** implementation, inject `List<T>` (thứ tự theo `@Order`) hoặc `Map<String, T>` (key là tên bean). Đây là nền tảng của pattern **Strategy**: thêm phương thức thanh toán mới chỉ cần thêm một `@Component`, `PaymentService` không đổi dòng nào (Open/Closed).

```java
public PaymentService(List<PaymentProcessor> processors) {
    this.byMethod = processors.stream()
        .collect(Collectors.toUnmodifiableMap(PaymentProcessor::method, p -> p)); // trùng key thì lỗi ngay khi khởi động
}
```

Dependency tùy chọn thì dùng `Optional<T>` hoặc **`ObjectProvider<T>`**: một "người giữ chỗ" để lấy bean khi cần (`getObject()`, `getIfAvailable()`), cũng dùng để lấy prototype mới mỗi lần (mục 5) và phá vòng lặp (mục 7).

**Trả lời phỏng vấn:** *"`@Autowired` tìm theo kiểu trước; nhiều ứng viên thì lọc theo `@Qualifier`, rồi `@Primary`, `@Priority`, cuối cùng so tên tham số; không quyết được thì ném `NoUniqueBeanDefinitionException`. `@Qualifier` luôn thắng `@Primary`. Cần tất cả implementation thì tôi inject `List<T>` hoặc `Map<String, T>` để làm Strategy."*

▶ Chạy thử: `mvn -q -f 04-spring-core/examples/pom.xml test -Dtest=QualifierPrimaryTest` — thấy `NoUniqueBeanDefinitionException`, `@Qualifier` thắng `@Primary`, inject `List`/`Map`.

📖 Chi tiết: [Phần 5 của bản full](../04-spring-core/01-ioc-di-bean.md#phần-5-autowired-qualifier-primary-và-nhiều-bean-cùng-type)

---

## 5. Bean scope và bài toán prototype trong singleton

**Scope** quyết định container tạo bao nhiêu instance của một bean và mỗi instance sống bao lâu:

| Scope | Số instance | Ghi chú |
|---|---|---|
| `singleton` (mặc định) | Một instance cho mỗi container | Khác Singleton pattern GoF (một instance mỗi ClassLoader) |
| `prototype` | Instance mới mỗi lần được lấy (`getBean` hoặc inject) | Container **không gọi destroy** |
| `request` / `session` | Một instance mỗi HTTP request / session | Chỉ có trong web context |

**Singleton phải stateless.** Đây là lỗi production kinh điển với người từ .NET sang, vì bên đó service nghiệp vụ thường là `AddScoped` (mỗi request một instance), còn Spring mặc định **singleton dùng chung cho mọi thread**:

```java
@Service
public class PriceService {
    private BigDecimal discount;                       // BUG: state dùng chung giữa các request
    public BigDecimal calc(Order o) {
        discount = lookupDiscount(o.customer());       // request A (VIP) ghi 20
        return o.total().subtract(discount);           // ...nhưng đọc ra 0 do request B vừa ghi đè
    }
}
```

Hai request song song cùng ghi một field, khách VIP bị tính đủ giá. Lỗi chỉ xuất hiện dưới tải nên test một mình không bao giờ thấy. Sửa: dùng **biến cục bộ** (mỗi lời gọi có stack riêng), hoặc chỉ giữ field `final` bất biến.

**Prototype trong singleton.** `ShoppingCart` là prototype, inject vào `CheckoutService` (singleton) qua constructor. Vì singleton chỉ được tạo **một lần**, constructor chỉ chạy một lần, nên giỏ hàng cũng chỉ được "lấy" một lần: mọi khách dùng chung một giỏ. "Prototype" nghĩa là "mỗi lần *lấy* thì tạo mới", mà ở đây chỉ lấy đúng một lần. Cách giải:

1. **`ObjectProvider<ShoppingCart>`** (khuyên dùng): inject "cách để lấy giỏ", mỗi lần `cartProvider.getObject()` là một instance mới.
2. **`@Lookup`** trên một method abstract: Spring dùng CGLIB override method đó để mỗi lần gọi là một lần `getBean`.
3. **Scoped proxy** (`proxyMode = TARGET_CLASS`): singleton nhận một proxy, **mỗi lần gọi method** proxy lấy target từ container. Với prototype thì `cart.add(item)` rơi vào giỏ #1 còn `cart.total()` lại là giỏ #2 rỗng, nên scoped proxy thường **sai** với prototype. Nó hợp với request/session scope: cùng một request luôn trỏ về cùng instance.

Scoped proxy cũng là cách **request-scope bean được inject vào singleton controller**: proxy tra `RequestContextHolder` (một ThreadLocal) để lấy instance của request hiện tại. Vì dựa vào ThreadLocal nên gọi từ thread khác (`@Async`, `CompletableFuture`) sẽ lỗi `No thread-bound request found`.

**Trả lời phỏng vấn:** *"Scope mặc định là singleton, một instance mỗi container, nên bean phải stateless vì mọi thread dùng chung; state tạm để trong biến cục bộ. Prototype tạo mới mỗi lần lấy và container không gọi destroy. Inject prototype vào singleton thì chỉ inject một lần nên thực chất dùng chung; tôi giải bằng `ObjectProvider.getObject()` hoặc `@Lookup`. Scoped proxy lấy target mỗi lần gọi method nên hợp với request/session hơn prototype."*

▶ Chạy thử: `mvn -q -f 04-spring-core/examples/pom.xml test -Dtest=BeanScopeTest` — inject prototype vào singleton chỉ ra 1 instance; sửa bằng `ObjectProvider` và `@Lookup`.

📖 Chi tiết: [Phần 7 của bản full](../04-spring-core/01-ioc-di-bean.md#phần-7-bean-scope)

---

## 6. Bean lifecycle và BeanPostProcessor

Nhiều câu hỏi nghe rời rạc ("sao trong constructor field `@Autowired` lại null?", "proxy được tạo lúc nào?", "gọi `@Transactional` trong `@PostConstruct` có transaction không?") đều có chung gốc là thứ tự lifecycle. Với mỗi singleton, Spring đi qua:

```
(b) Gọi constructor              ← constructor injection xảy ra ở đây
(d) Populate                     ← field/setter injection, @Value
(e) Aware callbacks              ← BeanNameAware, ApplicationContextAware...
(f) BPP.postProcessBeforeInitialization   ← @PostConstruct được gọi ở đây
(g) Init: @PostConstruct → InitializingBean.afterPropertiesSet() → @Bean(initMethod)
(h) BPP.postProcessAfterInitialization    ← PROXY AOP ĐƯỢC TẠO Ở ĐÂY
(i) Bean (hoặc proxy của nó) vào singleton cache
...
Khi đóng: @PreDestroy → DisposableBean.destroy() → destroy-method
```

Ba hệ quả hay bị hỏi:
- **Trong constructor, field `@Autowired` còn `null`** vì bước (d) chưa chạy. `@PostConstruct` chạy khi mọi dependency đã sẵn sàng.
- **Proxy AOP tạo ở bước (h), sau `@PostConstruct`.** Bên trong `@PostConstruct`, `this` là object gốc, gọi method `@Transactional` không có transaction. Muốn chạy logic cần transaction lúc khởi động thì dùng `ApplicationRunner`, `@EventListener(ApplicationReadyEvent.class)` hoặc `TransactionTemplate`.
- **Prototype không được gọi destroy callback**: container tạo xong là giao cho bạn.

**BeanPostProcessor (BPP) vs BeanFactoryPostProcessor (BFPP).** Đây là hai điểm móc mở rộng container ở hai thời điểm khác nhau. **BFPP** sửa **`BeanDefinition`** (bản vẽ), chạy trước khi tạo bất kỳ bean thường nào; ví dụ `PropertySourcesPlaceholderConfigurer` thay `${...}`, `ConfigurationClassPostProcessor` xử lý `@Configuration`/`@ComponentScan`. **BPP** can thiệp **từng bean instance** quanh bước init và có thể **trả về object khác thay thế**; ví dụ `AutowiredAnnotationBeanPostProcessor` (chính `@Autowired` cũng là một BPP), `CommonAnnotationBeanPostProcessor` (`@PostConstruct`), và `AnnotationAwareAspectJAutoProxyCreator` (thay bean bằng proxy cho `@Transactional`, `@Async`, aspect). Method `@Bean` trả về BFPP nên khai báo `static`, để không kéo class config bị khởi tạo quá sớm.

> ⚠️ Bẫy production: log khởi động có dòng *"Bean 'x' is not eligible for getting processed by all BeanPostProcessors"*. Nghĩa là bean x bị tạo quá sớm (thường vì một BPP tự viết inject nó), trước khi auto-proxy creator sẵn sàng, nên **không có proxy** và `@Transactional` trên nó im lặng không chạy.

**Trả lời phỏng vấn:** *"Với mỗi bean: gọi constructor, inject field/setter, Aware callback, `postProcessBeforeInitialization` trong đó có `@PostConstruct`, rồi `afterPropertiesSet` và init-method, cuối cùng `postProcessAfterInitialization`, nơi proxy AOP được tạo. Khi đóng thì `@PreDestroy`, `destroy()`, destroy-method; prototype không được gọi destroy. BFPP sửa BeanDefinition trước khi tạo bean, BPP can thiệp từng instance và có thể thay bằng proxy. Vì proxy tạo sau `@PostConstruct` nên gọi `@Transactional` trong đó không có transaction."*

▶ Chạy thử: `mvn -q -f 04-spring-core/examples/pom.xml test -Dtest=BeanLifecycleTest` — in đúng thứ tự constructor → setter → Aware → BPP before → `@PostConstruct` → `afterPropertiesSet` → BPP after → destroy.

📖 Chi tiết: [Phần 8](../04-spring-core/01-ioc-di-bean.md#phần-8-bean-lifecycle-chi-tiết), [Phần 9](../04-spring-core/01-ioc-di-bean.md#phần-9-beanpostprocessor-vs-beanfactorypostprocessor) của bản full

---

## 7. Circular dependency

**Qua constructor: không giải được.** A cần B trong constructor, B cần A trong constructor. Spring bắt đầu tạo A, cần B trước; chuyển sang tạo B, cần A; nhưng A chưa tồn tại vì constructor của A đang chờ B. Con gà và quả trứng, Spring ném `BeanCurrentlyInCreationException`.

**Qua field/setter: Spring giải được bằng three-level cache**, vì nó có thể tạo object trước (constructor không tham số) rồi inject sau. Ba tầng trong `DefaultSingletonBeanRegistry`: tầng 1 `singletonObjects` (bean hoàn chỉnh), tầng 2 `earlySingletonObjects` (early reference: đã tạo nhưng chưa inject xong), tầng 3 `singletonFactories` (factory có thể *tạo ra* early reference). Diễn biến: tạo A, cất factory của A vào tầng 3 → inject A thấy cần B → tạo B, inject B thấy cần A → tìm thấy factory của A ở tầng 3, gọi nó lấy early reference (chuyển lên tầng 2) → B hoàn tất → A nhận B và hoàn tất.

Vì sao cần tầng 3? Để **trì hoãn việc tạo proxy AOP**: bình thường proxy tạo ở cuối lifecycle; factory ở tầng 3 chỉ tạo proxy sớm **khi thật sự có vòng lặp**, và đảm bảo B nhận đúng proxy của A (nếu không, B gọi A sẽ không có transaction).

**Từ Spring Boot 2.6, vòng lặp bị cấm mặc định** (`spring.main.allow-circular-references=false`), kể cả qua field, vì vòng lặp gần như luôn là dấu hiệu thiết kế sai. Cách xử lý theo thứ tự ưu tiên: **thiết kế lại** (tách phần dùng chung ra service thứ ba), **dùng event**, `@Lazy` tại injection point (inject proxy lười), `ObjectProvider`. Bật lại `allow-circular-references` là giải pháp cuối cùng.

**Trả lời phỏng vấn:** *"Vòng lặp qua constructor không giải được vì không tạo được A khi chưa có B và ngược lại, Spring ném `BeanCurrentlyInCreationException`. Qua field hoặc setter, Spring dùng three-level cache: tạo object trước, cất factory ở tầng 3, khi có vòng lặp thì lấy early reference; tầng 3 tồn tại để chỉ tạo proxy sớm khi thật cần. Từ Boot 2.6 vòng lặp bị cấm mặc định. Tôi ưu tiên thiết kế lại hoặc dùng event; tạm thời dùng `@Lazy` hoặc `ObjectProvider`."*

▶ Chạy thử: `mvn -q -f 04-spring-core/examples/pom.xml test -Dtest=CircularDependencyTest` — đọc thông báo `APPLICATION FAILED TO START` vẽ sẵn vòng lặp giữa hai bean.

📖 Chi tiết: [Phần 6 của bản full](../04-spring-core/01-ioc-di-bean.md#phần-6-circular-dependency)

---

## 8. AOP: khái niệm cốt lõi

**Bài toán.** Sếp yêu cầu mọi method service phải ghi log thời gian chạy, chạy trong transaction và kiểm tra quyền. Viết tay thì 2 dòng nghiệp vụ bị "chôn" giữa 15 dòng `getConnection / setAutoCommit / try / commit / catch / rollback / finally`, và 50 method thì 50 lần copy. Những thứ như log, transaction, phân quyền, cache, retry gọi là **cross-cutting concerns** (mối quan tâm cắt ngang), vì chúng cắt ngang qua rất nhiều class.

**AOP (Aspect-Oriented Programming)** cho phép viết phần hạ tầng **ở một chỗ**, rồi khai báo "áp dụng cho những method nào". Code nghiệp vụ trở lại sạch: chỉ còn `@Transactional` và `@PreAuthorize` trên method, còn đo thời gian viết một lần trong một aspect:

```java
@Aspect @Component                                   // thiếu @Component thì aspect không bao giờ chạy
public class TimingAspect {
    @Around("execution(public * com.example.service..*(..))")
    public Object measure(ProceedingJoinPoint pjp) throws Throwable {
        long start = System.nanoTime();
        try {
            return pjp.proceed();                    // chạy method thật, NHỚ return kết quả
        } finally {
            log.info("{} took {} ms", pjp.getSignature().toShortString(), (System.nanoTime() - start) / 1_000_000);
        }
    }
}
```

Bộ từ vựng, gắn vào ví dụ trên cho dễ nhớ:

| Thuật ngữ | Một câu dễ nhớ | Trong ví dụ |
|---|---|---|
| Aspect | Class chứa logic cắt ngang | `TimingAspect` |
| Join point | Điểm có thể chen logic vào; với Spring là **một lần gọi method** | Lần gọi `placeOrder(...)` |
| Pointcut | Bộ lọc chọn method, trả lời "ở đâu" | `execution(public * com.example.service..*(..))` |
| Advice | Code chạy tại đó, trả lời "làm gì, khi nào" | `measure()` với `@Around` |
| Target / Proxy | Object nghiệp vụ thật / object bọc ngoài chặn lời gọi | `OrderService` / `OrderService$$SpringCGLIB$$0` |
| Weaving | Quá trình gắn aspect vào target | Spring: tạo proxy lúc runtime |

Có 5 loại advice, hình dung như các vị trí trong một khối `try/catch/finally` quanh method gốc: `@Before` (trước), `@AfterReturning` (sau khi trả về bình thường, đọc được kết quả), `@AfterThrowing` (khi ném lỗi; chỉ quan sát, **không nuốt** được exception), `@After` (luôn chạy, như `finally`), và `@Around` (bao trọn, tự quyết định có gọi `proceed()` không, nên làm được retry, cache, sửa kết quả). Hai lỗi kinh điển với `@Around`: quên `proceed()` thì method gốc không chạy; gọi mà quên `return` thì caller nhận `null`. Nhiều aspect thì `@Order` nhỏ hơn nằm **ngoài** hơn; ví dụ aspect retry phải nằm ngoài transaction để mỗi lần thử là một transaction mới.

**Spring AOP khác AspectJ.** AspectJ **sửa bytecode** lúc compile hoặc lúc nạp class, nên chặn được gần như mọi thứ (method private, constructor, object tự `new`, gọi nội bộ). Spring AOP **không sửa bytecode**, chỉ tạo proxy bọc ngoài bean lúc runtime, nên chỉ chặn được lời gọi method **đi từ ngoài vào qua proxy**, trên Spring bean. Spring AOP mượn cú pháp `@Aspect`, `execution(...)` của AspectJ nhưng không dùng cơ chế weaving của nó.

> 💡 Liên hệ .NET: giống Action Filter/middleware của ASP.NET Core, nhưng filter chỉ bọc action của controller, còn Spring AOP bọc được method public của bất kỳ bean nào.

**Trả lời phỏng vấn:** *"AOP tách các mối quan tâm cắt ngang như transaction, log, security ra khỏi code nghiệp vụ: pointcut chọn method, advice là code chạy ở đó. Spring AOP hiện thực bằng proxy lúc runtime, nên chỉ chặn được lời gọi method đi từ ngoài vào qua proxy; đó cũng là lý do gọi nội bộ trong cùng class thì `@Transactional` không chạy. AspectJ sửa bytecode nên không bị giới hạn đó nhưng cấu hình phức tạp hơn."*

▶ Chạy thử: `mvn -q -f 04-spring-core/examples/pom.xml test -Dtest=AopTimingTest` — aspect `@Around` đo thời gian qua `@Timed`, in tên class proxy, và thấy self-invocation làm aspect không chạy.

📖 Chi tiết: [Phần 1](../04-spring-core/02-aop-proxy-transaction.md#phần-1-aop--khái-niệm-cốt-lõi), [Phần 2](../04-spring-core/02-aop-proxy-transaction.md#phần-2-viết-aspect-với-spring-aop) của bản full

---

## 9. Proxy: JDK dynamic proxy vs CGLIB

`OrderService` đã compile xong. Spring làm sao tạo một object "trông giống hệt" `OrderService` (để inject được) nhưng mỗi lần gọi thì chạy thêm advice? Java chỉ có hai cách để một object đóng vai kiểu khác:

- **JDK dynamic proxy: implement cùng interface.** `java.lang.reflect.Proxy` sinh lúc runtime một class `$Proxy42 implements OrderService`, mọi method của nó chuyển lời gọi sang một `InvocationHandler` (nơi chạy chuỗi advice rồi gọi target thật). Hạn chế: target **phải có interface**, và chỗ nào inject theo class cụ thể (`OrderServiceImpl`) sẽ lỗi `BeanNotOfRequiredTypeException`, vì bean trong container là `$Proxy42`, không phải `OrderServiceImpl`.
- **CGLIB: sinh class con.** Spring sinh `OrderServiceImpl$$SpringCGLIB$$0 extends OrderServiceImpl`, override các method để chạy advice. Vì là class con nên inject theo class hay interface đều được. Hạn chế của kế thừa: class không được `final`, method `final`/`private` không override được nên không bị chặn. Spring dùng Objenesis để tạo instance proxy **không gọi constructor**, nên field của *instance proxy* đều là `null` (proxy chỉ là cái vỏ, chi tiết ở mục 16).

**Spring chọn loại nào?** Spring Framework thuần: bean có interface thì JDK proxy, không có thì CGLIB. **Spring Boot 2.0+ mặc định luôn dùng CGLIB** (`spring.aop.proxy-target-class=true`), để tránh lỗi "vừa thêm `@Transactional` vào một bean thì chỗ khác inject theo class cụ thể hỏng". Debug nhanh: in `bean.getClass()`, thấy `$$SpringCGLIB$$` là CGLIB, `$Proxy` là JDK proxy; hoặc dùng `AopUtils.isAopProxy(bean)`.

**Trả lời phỏng vấn:** *"JDK proxy tạo class implement cùng interface với target và chuyển lời gọi qua `InvocationHandler`, nên target phải có interface và chỉ inject được theo interface. CGLIB sinh class con và override method, inject theo class được, nhưng không chặn được class hoặc method `final` và `private`. Boot 2.0+ mặc định CGLIB để tránh `BeanNotOfRequiredTypeException`. Cả hai đều ủy quyền sang một object target riêng, nên cả hai đều bị self-invocation."*

▶ Chạy thử: `mvn -q -f 04-spring-core/examples/pom.xml test -Dtest=ProxyTypeTest` — JDK proxy tự viết bằng `Proxy.newProxyInstance`, `ProxyFactory` JDK vs CGLIB, CGLIB không chặn được method `final`.

📖 Chi tiết: [Phần 3 của bản full](../04-spring-core/02-aop-proxy-transaction.md#phần-3-jdk-dynamic-proxy-vs-cglib)

---

## 10. Self-invocation: vì sao Transactional tự nhiên không chạy

> Đây là một trong những câu Spring **hay gặp nhất** ở vòng senior. Hiểu kỹ mục này là trả lời được cả loạt: "vì sao `@Transactional` không chạy", "vì sao `@Async` không async", "vì sao `@Cacheable` không cache".

**Hiện tượng.** Yêu cầu: import danh sách đơn hàng, **mỗi đơn một transaction riêng**, đơn nào lỗi thì chỉ đơn đó rollback.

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

Nhìn thì đúng, nhưng chạy thật thì `@Transactional` trên `importOne` **bị bỏ qua hoàn toàn**. Không có transaction nào được mở, mỗi `save` tự commit ngay (auto-commit), nên đơn lỗi `qty <= 0` **vẫn nằm trong DB** vì `save` đã chạy trước khi ném exception. Không lỗi, không cảnh báo.

**Vì sao? Đi theo đường đi của lời gọi.** Bean có `@Transactional` thì thứ Spring inject cho người khác là **proxy**, không phải object của bạn. Trong bộ nhớ có hai object, và chỉ proxy mới biết mở/commit/rollback.

1. Controller gọi `orderService.importOrders(list)`. Biến `orderService` trỏ tới **proxy**.
2. Proxy kiểm tra: `importOrders` có `@Transactional` không? **Không**, nên chuyển thẳng sang object thật.
3. Giờ ta đang **bên trong object thật**. Dòng `importOne(o)` thực chất là `this.importOne(o)`, và `this` là **chính object thật**, không phải proxy.
4. `importOne` được gọi như một method Java bình thường, **không đi qua proxy**, nên không ai đọc `@Transactional`.

```
Controller ──▶ Proxy.importOrders()  ──▶  target.importOrders()
                (không có @Tx,                    │
                 chuyển tiếp luôn)                └──▶ this.importOne()   (proxy không hề biết)
```

> 💡 Hình dung: proxy giống **lễ tân** công ty. Khách bên ngoài phải qua lễ tân kiểm tra, ghi sổ (chạy advice). Nhưng hai nhân viên trong cùng phòng nói chuyện với nhau thì không đi qua lễ tân, nên không có kiểm tra nào.

**Follow-up hay gặp: "Boot dùng CGLIB, proxy là class con, sao `this` không vào method override?"** Vì proxy CGLIB của Spring **không** gọi `super.importOne()`; nó giữ tham chiếu tới **một object target riêng biệt** và gọi `target.importOne()`. Code của bạn chạy bên trong target, nên `this` vẫn là target. (Ngoại lệ duy nhất là `@Configuration` full mode ở mục 2, nơi CGLIB nâng cấp chính class config.)

**Cách khắc phục:**

1. **Tách method sang bean khác (nên dùng).** Lời gọi bắt buộc đi qua proxy của bean kia, và thiết kế rõ hơn: một class điều phối, một class xử lý từng đơn.
   ```java
   @Service @RequiredArgsConstructor
   public class OrderImportService {
       private final OrderService orderService;          // Spring inject PROXY vào đây
       public void importOrders(List<Order> orders) {
           for (Order o : orders) {
               try { orderService.importOne(o); }         // đi qua proxy → REQUIRES_NEW có tác dụng
               catch (Exception e) { log.warn("Bỏ qua đơn {}", o.getId()); }
           }
       }
   }
   ```
2. **`TransactionTemplate`** (transaction bằng code, không phụ thuộc proxy): `txTemplate.executeWithoutResult(status -> importOne(o))`. Nên tạo instance riêng `new TransactionTemplate(transactionManager)` rồi mới `setPropagationBehavior(...)`, vì bean `TransactionTemplate` của Boot là dùng chung, sửa cấu hình của nó ảnh hưởng mọi chỗ khác.
3. Tự inject chính mình qua `ObjectProvider<OrderService>` (hoặc `@Lazy`), `AopContext.currentProxy()`, hoặc chuyển sang AspectJ weaving: chạy được nhưng khó hiểu hoặc nặng cấu hình, chỉ dùng khi không tách được class.

**Mọi annotation chạy bằng proxy đều dính lỗi này**: `@Transactional`, `@Async`, `@Cacheable`, `@Retryable`, `@PreAuthorize`, aspect tự viết.

**Trả lời phỏng vấn:** *"`@Transactional` hoạt động nhờ proxy bọc ngoài bean. Khi method A gọi method B trong cùng class, lời gọi đi qua `this`, tức object thật, không qua proxy, nên interceptor transaction không chạy. Điều này đúng cả với CGLIB vì proxy ủy quyền cho một target riêng. Cách tốt nhất là tách B sang bean khác; hoặc dùng `TransactionTemplate` nếu muốn quản lý transaction bằng code. Lỗi này cũng xảy ra với `@Async`, `@Cacheable`, `@PreAuthorize`."*

▶ Chạy thử: `mvn -q -f 04-spring-core/examples/pom.xml test -Dtest=SelfInvocationTransactionTest` — đúng ví dụ `importOrders/importOne`: bản lỗi lưu cả đơn hỏng (3 bản ghi), hai cách sửa chỉ lưu 2. Thêm: `-Dtest=AsyncSelfInvocationTest` cho thấy `@Async` gọi nội bộ chạy đồng bộ trên thread caller.

📖 Chi tiết: [Phần 4 của bản full](../04-spring-core/02-aop-proxy-transaction.md#phần-4-self-invocation-problem)

---

## 11. Transactional hoạt động thế nào bên trong

Ngoài chuyện lặp code, transaction viết tay còn một vấn đề: để `orderRepo.save()` và `stockRepo.decrease()` cùng một transaction thì cả hai phải dùng **cùng một `Connection`**, nên phải truyền `conn` qua tham số khắp nơi. `@Transactional` giải cả hai: code mở/commit/rollback nằm trong một interceptor dùng chung (nhờ proxy), còn connection được cất vào **`ThreadLocal`**, một biến mà mỗi thread có bản riêng. Repository nào chạy trên thread đó cũng tự lấy ra đúng connection.

Khi controller gọi `orderService.placeOrder(order)` (có `@Transactional`):

1. Lời gọi vào proxy, proxy chuyển cho **`TransactionInterceptor`** (một advice kiểu `@Around` Spring viết sẵn). Nó đọc thuộc tính transaction (propagation, isolation, timeout, readOnly, rollback rules) và cache lại.
2. Chọn **`PlatformTransactionManager`** (`JpaTransactionManager` khi có JPA; có nhiều thì dùng `@Primary` hoặc `@Transactional("tenManager")`).
3. `tm.getTransaction(...)`: lấy connection từ pool, `setAutoCommit(false)`, **gắn connection vào `TransactionSynchronizationManager`** (ThreadLocal).
4. `invocation.proceed()` chạy method thật; repository lấy connection từ ThreadLocal.
5. Thành công thì **commit**. Có exception thì xét rollback rule (mục 12): khớp thì **rollback**, không khớp thì vẫn **commit**; dù thế nào exception vẫn được ném lại cho caller.

> ⚠️ Vì trạng thái nằm trong ThreadLocal, **transaction gắn chặt với thread**. Code chạy trên thread khác (`@Async`, `CompletableFuture`, `parallelStream`) không thấy transaction này (mục 16).

Đặt `@Transactional` ở **tầng service**, vì service là ranh giới của một use case. Ở repository thì mỗi lần gọi là một transaction riêng, không nguyên tử; ở controller thì transaction kéo dài quá lâu. Dùng `org.springframework.transaction.annotation.Transactional`, không phải `jakarta.transaction.Transactional` (IDE hay import nhầm; bản jakarta không có `readOnly`, `isolation`, `timeout`).

**Trả lời phỏng vấn:** *"`@Transactional` được hiện thực bằng proxy. Proxy chuyển lời gọi cho `TransactionInterceptor`, interceptor đọc thuộc tính, chọn `PlatformTransactionManager`, mở transaction và gắn connection vào `TransactionSynchronizationManager`, vốn là ThreadLocal; repository lấy connection từ đó nên tự động chung transaction. Thành công thì commit, ném RuntimeException hoặc Error thì rollback. Vì dựa trên ThreadLocal nên transaction không sang được thread khác."*

📖 Chi tiết: [Phần 5 của bản full](../04-spring-core/02-aop-proxy-transaction.md#phần-5-transactional-hoạt-động-thế-nào)

---

## 12. Rollback rules: exception nào thì rollback

**Bài toán.** Method import file có `@Transactional`, bạn tin "có lỗi gì thì rollback". Rồi file bị thiếu, method ném `IOException`, và bản ghi `ImportJob` dở dang vẫn nằm trong DB.

```java
@Transactional
public void importFile(Path p) throws IOException {
    repo.save(new ImportJob(p));
    Files.readAllLines(p);     // ném IOException (checked) → transaction vẫn COMMIT!
}
```

**Quy tắc mặc định: Spring chỉ rollback khi gặp unchecked exception (`RuntimeException` và lớp con) hoặc `Error`. Checked exception thì vẫn COMMIT.** Nhắc cho người từ .NET: checked exception (kế thừa `Exception` nhưng không kế thừa `RuntimeException`, như `IOException`) bắt buộc khai báo `throws`; C# không có khái niệm này. Mặc định kỳ lạ này là di sản của EJB: checked được coi là "lỗi nghiệp vụ phục hồi được", có thể người gọi muốn giữ phần đã làm.

Cách đổi: `@Transactional(rollbackFor = Exception.class)` (rollback với mọi exception), `noRollbackFor = ...` (exception này thì không rollback). Từ **Spring 6.2** có thể đổi mặc định toàn cục bằng `@EnableTransactionManagement(rollbackOn = RollbackOn.ALL_EXCEPTIONS)`.

**Bẫy thứ hai: nuốt exception.** Interceptor chỉ quyết định rollback khi nó *thấy* exception lan ra khỏi method. Bạn `try { save(a); riskyCall(); } catch (Exception e) { log.error(...); }` mà không ném lại thì với interceptor method đã thành công, và nó **commit** phần đã save.

**Hai thuộc tính khác đáng nhớ:** `readOnly = true` là **gợi ý**: với Hibernate nó tắt flush và dirty checking (đỡ tốn bộ nhớ, CPU khi đọc nhiều entity) và có thể dùng để định tuyến sang read replica, nhưng **không phải cơ chế chặn ghi**. `timeout` tính bằng giây và chỉ được kiểm tra ở các thao tác DB, không ngắt được code Java đang chạy.

> 💡 Liên hệ .NET: `TransactionScope` ngược hẳn: chỉ commit khi bạn gọi `scope.Complete()`, quên là rollback. Spring **commit mặc định** khi không có exception loại rollback lan ra.

**Trả lời phỏng vấn:** *"Mặc định Spring chỉ rollback với RuntimeException và Error; checked exception vẫn commit, di sản từ EJB. Tôi dùng `rollbackFor = Exception.class`, hoặc từ Spring 6.2 đặt `rollbackOn = ALL_EXCEPTIONS` toàn cục. Nếu bắt exception mà không ném lại thì interceptor không thấy và sẽ commit. `readOnly` là gợi ý tối ưu cho Hibernate, không phải cơ chế chặn ghi."*

▶ Chạy thử: `mvn -q -f 04-spring-core/examples/pom.xml test -Dtest=RollbackRuleTest` — checked exception vẫn commit, `rollbackFor` sửa được, nuốt exception thì commit.

📖 Chi tiết: [Phần 8 của bản full](../04-spring-core/02-aop-proxy-transaction.md#phần-8-rollback-rules-readonly-timeout)

---

## 13. Propagation: REQUIRED, REQUIRES_NEW, NESTED

**Bài toán.** `placeOrder()` có `@Transactional` gọi `paymentService.charge()` cũng có `@Transactional`. Lúc `charge()` chạy, thread đã có transaction. Nó nên tham gia, mở transaction riêng, hay từ chối? **Propagation** trả lời câu đó, khai báo trên method **được gọi**. Nhớ: propagation chỉ có tác dụng khi lời gọi đi qua proxy, tức sang **bean khác** (mục 10).

**Hai khái niệm nền.** **Transaction vật lý** là transaction thật ở DB: một connection, một lần `COMMIT`/`ROLLBACK`. **Transaction logic** là phạm vi của từng method `@Transactional`; nhiều phạm vi logic có thể dùng chung một transaction vật lý. Chỉ phạm vi ngoài cùng (người thật sự mở transaction vật lý) mới commit/rollback thật; phạm vi bên trong gặp lỗi chỉ có thể **đánh dấu rollback-only**.

> 💡 Hình dung: transaction vật lý là **một chuyến xe**. REQUIRED là "có xe đang chạy thì lên chung, chưa có thì gọi xe mới"; người gọi xe quyết định khi nào tới đích (commit), hành khách đi ké chỉ bấm chuông báo "chuyến này hỏng rồi" (rollback-only). REQUIRES_NEW là "dừng chuyến hiện tại bên đường, gọi một xe khác cho riêng tôi".

**REQUIRED (mặc định): dùng chung một transaction.** `placeOrder()` mở T1 trên connection C1, lưu đơn; `stockService.reserve()` và `paymentService.charge()` (REQUIRED, bean khác) **tham gia T1**, không mở connection mới. `charge()` ném lỗi "thẻ hết hạn": interceptor của nó không phải người mở T1 nên chỉ **đánh dấu T1 rollback-only** rồi ném tiếp; exception lan lên `placeOrder()`, interceptor của `placeOrder()` **rollback T1 thật**. Kết quả: không có đơn, tồn kho không bị trừ, đúng điều ta muốn.

**REQUIRES_NEW: tạm dừng transaction cũ, mở transaction mới hoàn toàn.** Tình huống: mọi lần *thử* chuyển tiền đều phải có audit log, kể cả lần thất bại.

```java
@Transactional(propagation = Propagation.REQUIRES_NEW)   // AuditService.record(), bean khác
public void record(String action, String detail) { repo.save(new AuditLog(action, detail)); }

@Transactional                                           // TransferService
public void transfer(long from, long to, BigDecimal amount) {
    audit.record("TRANSFER_ATTEMPT", from + "->" + to);
    accounts.debit(from, amount);
    accounts.credit(to, amount);                         // ném lỗi: tài khoản đích bị khóa
}
```

Từng bước: `transfer()` mở T1 trên C1 → gọi `record()`: transaction manager **suspend T1** (gỡ C1 khỏi ThreadLocal, nhưng C1 **vẫn bị giữ**), mở **T2 trên connection mới C2**, insert audit, **T2 commit**, trả C2 → **resume T1** → `credit` lỗi → **T1 rollback**. Kết quả: tiền không bị chuyển, nhưng audit vẫn còn. Ngược lại, nếu inner REQUIRES_NEW lỗi và outer `try/catch` nó, T1 vẫn commit bình thường, vì T1 không biết gì về T2.

**Rủi ro của REQUIRES_NEW (rất hay bị hỏi):** mỗi request cần **hai connection cùng lúc**. Pool HikariCP 10 connection, 10 request đồng thời: mỗi thread giữ 1 connection cho T1 (pool hết sạch), rồi cùng xin connection thứ hai cho T2. Không ai có, và connection chỉ được trả khi T1 xong, mà T1 đang chờ T2. Sau `connectionTimeout` (mặc định 30 giây) các thread lần lượt nhận `SQLTransientConnectionException: Connection is not available`, ứng dụng trông như treo. Lỗi chỉ xuất hiện khi tải cao. Ngoài ra T2 có thể bị chặn bởi row lock của chính T1 trên cùng thread, và dữ liệu có thể "một nửa đã lưu" nếu nghiệp vụ không chấp nhận điều đó.

**NESTED: savepoint trong cùng transaction.** Nếu đã có transaction, tạo một **savepoint** (`SAVEPOINT sp1`, tính năng chuẩn của SQL/JDBC); inner lỗi thì chỉ `ROLLBACK TO SAVEPOINT`, phần trước savepoint giữ nguyên, outer chạy tiếp được. Tình huống: import 1.000 dòng, dòng lỗi thì bỏ qua, cả file **commit một lần**. Khác REQUIRES_NEW ở chỗ: vẫn một transaction vật lý, dùng chung connection, và **outer rollback thì phần của inner cũng mất** (inner chưa bao giờ commit riêng).

> ⚠️ NESTED với JPA: `JpaTransactionManager` mặc định không cho phép, ném `NestedTransactionNotSupportedException`, vì savepoint rollback được dữ liệu ở JDBC connection nhưng không rollback được persistence context của Hibernate. NESTED thực tế dùng với JDBC (`JdbcTemplate`, MyBatis).

Bốn loại còn lại, chỉ cần nhớ ý chính:

| Propagation | Khi đã có transaction | Khi chưa có | Dùng cho |
|---|---|---|---|
| `REQUIRED` (mặc định) | Tham gia | Tạo mới | Hầu hết use case |
| `REQUIRES_NEW` | Suspend, tạo transaction vật lý mới trên connection mới | Tạo mới | Audit log phải lưu dù transaction chính rollback |
| `NESTED` | Tạo savepoint | Tạo mới | Batch: dòng lỗi rollback riêng, commit một lần (chỉ JDBC) |
| `MANDATORY` | Tham gia | Ném `IllegalTransactionStateException` | Bảo vệ method chỉ hợp lệ trong transaction, như trừ tiền |
| `SUPPORTS` | Tham gia | Chạy không transaction | Method đọc dùng chung, ít dùng |
| `NOT_SUPPORTED` | Suspend, chạy không transaction | Chạy không transaction | Tác vụ dài không cần transaction (connection outer vẫn bị giữ) |
| `NEVER` | Ném lỗi | Chạy không transaction | Rất hiếm |

**Trả lời phỏng vấn:** *"Propagation quyết định method transactional làm gì khi đã có hoặc chưa có transaction. REQUIRED là mặc định, tham gia transaction đang có, nên inner lỗi thì cả transaction rollback. REQUIRES_NEW suspend transaction cũ và mở transaction vật lý mới trên connection mới, commit độc lập, hợp cho audit log, nhưng mỗi request cần hai connection nên có thể cạn pool khi tải cao. NESTED dùng savepoint trong cùng transaction: inner lỗi chỉ rollback về savepoint, nhưng outer rollback thì inner cũng mất; nó chỉ chạy với JDBC transaction manager."*

▶ Chạy thử: `mvn -q -f 04-spring-core/examples/pom.xml test -Dtest=PropagationTest` — log `DEBUG` in rõ `Participating in existing transaction`, `Suspending current transaction`, `Creating new transaction ... PROPAGATION_REQUIRES_NEW`; có cả NESTED rollback về savepoint và NESTED bị `JpaTransactionManager` từ chối.

📖 Chi tiết: [Phần 6 của bản full](../04-spring-core/02-aop-proxy-transaction.md#phần-6-propagation)

---

## 14. UnexpectedRollbackException

Câu senior kinh điển, vì nó kiểm tra bạn có thật hiểu transaction vật lý và logic (mục 13) không.

```java
@Transactional
public void outer() {                          // OuterService
    repo.save(entityA);
    try {
        inner.inner();                         // REQUIRED, bean khác → cùng transaction vật lý
    } catch (RuntimeException e) {
        log.warn("inner failed, continue");    // tưởng là "bỏ qua lỗi"
    }
    repo.save(entityB);
}   // lúc commit: ném UnexpectedRollbackException!

@Transactional                                 // InnerService, REQUIRED
public void inner() { throw new IllegalStateException("boom"); }
```

Người viết nghĩ "inner lỗi thì kệ, cứ lưu A và B". Thực tế cả A lẫn B đều không được lưu, và caller nhận `UnexpectedRollbackException: Transaction silently rolled back because it has been marked as rollback-only`. Từng bước:

1. `outer()` mở transaction vật lý T1, lưu A.
2. `inner()` tham gia T1 (REQUIRED) rồi ném exception. Interceptor của inner thấy exception thuộc loại rollback, nhưng inner **không phải người mở T1** nên không có quyền rollback thật; nó **đánh dấu T1 rollback-only** rồi ném tiếp.
3. `outer()` bắt exception, lưu B, kết thúc bình thường. Interceptor của outer gọi `commit()`.
4. Transaction manager thấy cờ rollback-only, **rollback T1 thay vì commit**, và ném `UnexpectedRollbackException`.

Vì sao Spring ném exception thay vì lặng lẽ rollback? Vì caller của `outer()` đã yêu cầu commit và đang tin dữ liệu đã lưu. Im lặng thì caller sẽ trả "thành công" cho người dùng trong khi không có gì được lưu.

**Cách sửa phụ thuộc ý đồ nghiệp vụ** (hãy hỏi lại: khi inner lỗi, bạn muốn gì?):
- Muốn **mọi thứ cùng rollback**: đừng bắt exception ở outer, để caller nhận đúng exception gốc.
- Muốn **inner thất bại độc lập, outer vẫn commit**: inner dùng `REQUIRES_NEW` (nhớ rủi ro pool) hoặc `NESTED` (nếu hỗ trợ).
- Nếu đó là **lỗi nghiệp vụ dự kiến**: kiểm tra điều kiện trước thay vì dùng exception để điều khiển luồng, hoặc `noRollbackFor` cho loại exception đó.
- Cẩn thận: method của Spring Data repository cũng có `@Transactional`, nên `save()` ném `DataIntegrityViolationException` rồi bị bắt lại vẫn để transaction ở trạng thái rollback-only.

**Trả lời phỏng vấn:** *"Lỗi này xảy ra khi một method REQUIRED bên trong ném RuntimeException. Vì nó chỉ tham gia transaction của outer, nó không rollback thật mà đánh dấu transaction vật lý chung là rollback-only. Outer bắt exception, chạy tiếp và cố commit, transaction manager thấy cờ nên rollback và ném `UnexpectedRollbackException` để báo commit không xảy ra. Cách sửa tùy nghiệp vụ: muốn rollback cả thì đừng bắt exception; muốn inner độc lập thì dùng REQUIRES_NEW hoặc NESTED; lỗi nghiệp vụ dự kiến thì kiểm tra trước."*

▶ Chạy thử: `mvn -q -f 04-spring-core/examples/pom.xml test -Dtest=PropagationTest#innerRequiredLoi_outerCatch_unexpectedRollback` — log in `marking existing transaction as rollback-only`; bỏ `try/catch` trong `OuterOrderService.placeAndAudit` thì caller nhận lại lỗi gốc.

📖 Chi tiết: [Phần 9 của bản full](../04-spring-core/02-aop-proxy-transaction.md#phần-9-unexpectedrollbackexception--rollback-only)

---

## 15. Isolation level

**Isolation** (chữ "I" trong ACID) quy định một transaction được thấy thay đổi của transaction khác đang chạy song song tới đâu. Mức càng cao càng an toàn nhưng càng nhiều lock hoặc xung đột. Trước hết phải hiểu các hiện tượng đọc:

- **Dirty read**: đọc dữ liệu transaction khác **đã ghi nhưng chưa commit**. Ví dụ T1 đặt số dư về 0 chưa commit, T2 đọc thấy 0 và từ chối giao dịch, rồi T1 rollback: T2 đã quyết định dựa trên con số chưa từng tồn tại.
- **Non-repeatable read**: trong cùng transaction, đọc **cùng một dòng** hai lần ra hai giá trị, vì ở giữa có transaction khác sửa dòng đó và commit.
- **Phantom read**: chạy **cùng một câu truy vấn có điều kiện** hai lần, lần hai xuất hiện thêm (hoặc mất) dòng do transaction khác INSERT/DELETE rồi commit.
- **Lost update**: hai transaction cùng đọc số dư 1.000, T1 ghi 700 (rút 300), T2 ghi 500 (rút 500): kết quả 500 thay vì 200, lần rút của T1 "biến mất".

| Level | Dirty read | Non-repeatable read | Phantom read |
|---|---|---|---|
| `READ_UNCOMMITTED` | Có thể | Có thể | Có thể |
| `READ_COMMITTED` | Bị chặn | Có thể | Có thể |
| `REPEATABLE_READ` | Bị chặn | Bị chặn | Có thể (theo chuẩn SQL) |
| `SERIALIZABLE` | Bị chặn | Bị chặn | Bị chặn |

Spring mặc định `Isolation.DEFAULT`, tức **dùng mặc định của DB**: PostgreSQL, Oracle, SQL Server là READ COMMITTED; MySQL InnoDB là REPEATABLE READ. Postgres và MySQL dùng **MVCC** (mỗi transaction đọc theo một snapshot), nên ở REPEATABLE READ chặn được phần lớn phantom.

Ba điểm thực tế senior cần nói được:
- **READ_COMMITTED không chặn lost update**, vì T2 chỉ đọc dữ liệu đã commit. Đây là lỗi hay gặp nhất với code "đọc entity, sửa field, save". Giải bằng **update nguyên tử** (`SET balance = balance - :amount WHERE ... AND balance >= :amount`), **optimistic locking** (`@Version`, xung đột thì `OptimisticLockException` rồi retry), hoặc **pessimistic locking** (`@Lock(PESSIMISTIC_WRITE)`, sinh `SELECT ... FOR UPDATE`).
- **Isolation và readOnly chỉ có tác dụng khi bắt đầu transaction mới.** Method `isolation = SERIALIZABLE` mà propagation REQUIRED, được gọi từ trong transaction READ_COMMITTED, sẽ tham gia transaction đó và isolation của nó **bị bỏ qua im lặng**.
- Đa số hệ thống giữ READ_COMMITTED và xử lý điểm nóng bằng locking tường minh; mức cao hơn bắt buộc phải có retry.

> 💡 Liên hệ .NET: `TransactionScope` mặc định **Serializable**, Spring dùng mặc định của DB (thường READ COMMITTED). Code chuyển sang mà ngầm dựa vào Serializable sẽ đột nhiên có race condition.

**Trả lời phỏng vấn:** *"Dirty read là đọc dữ liệu chưa commit, READ_COMMITTED chặn được. Non-repeatable read là đọc lại một dòng ra giá trị khác, REPEATABLE_READ chặn được. Phantom là chạy lại truy vấn thấy dòng mới, chuẩn SQL chỉ SERIALIZABLE chặn, nhưng Postgres và MySQL nhờ MVCC chặn phần lớn ở REPEATABLE_READ. Spring mặc định dùng isolation của DB. Lost update thì READ_COMMITTED không chặn được, tôi dùng `@Version`, `SELECT FOR UPDATE` hoặc update nguyên tử."*

📖 Chi tiết: [Phần 7 của bản full](../04-spring-core/02-aop-proxy-transaction.md#phần-7-isolation-level-và-các-hiện-tượng-đọc)

---

## 16. Khi nào Transactional không chạy: danh sách kiểm tra

Khi gặp câu "transaction của tôi không rollback, vì sao?", đi qua danh sách này:

1. **Self-invocation**: gọi method trong cùng class, không qua proxy (mục 10).
2. **Bean không do Spring quản lý**: object tự `new` thì không có proxy.
3. **Exception là checked** nên commit, hoặc **exception bị nuốt** trong method (mục 12).
4. **Method `private`, `static`, `final`.** Proxy chỉ chặn được method nó override được. `private` và `static` bị bỏ qua im lặng. `protected`/package-private hoạt động **từ Spring 6** với CGLIB (trước đó bị bỏ qua). `final` còn tệ hơn: có thể gây **NullPointerException**. Vì method `final` không override được, JVM chạy code gốc **ngay trên instance proxy**, mà instance proxy được tạo bằng Objenesis không qua constructor nên mọi field (`orderRepository`) đều `null`. Bẫy thật với Kotlin (class/method mặc định `final`, cần plugin `kotlin-spring`).
5. **Gọi trong `@PostConstruct`**: proxy chưa sẵn sàng, và lời gọi là self-invocation (mục 6).
6. **Bean không được auto-proxy** vì bị tạo quá sớm (log "not eligible for getting processed by all BeanPostProcessors", mục 6).
7. **Nhiều transaction manager, dùng nhầm**: transaction mở trên DB này, SQL chạy trên DB kia.
8. **DB không hỗ trợ transaction** (bảng MySQL MyISAM).

**Thread khác và `@Async`.** Transaction nằm trong ThreadLocal, nên code chạy trên thread khác không chung transaction. Hệ quả nguy hiểm nhất là race condition: thread chính `save(o)` chưa commit, gọi `notificationService.sendAsync(o)`; thread phụ chạy ngay, `SELECT` đơn hàng trên connection khác, **không thấy** vì chưa commit, báo "order not found"; vài mili giây sau thread chính mới commit. Lỗi ngẫu nhiên, rất khó tái hiện. Cách giải: chỉ khởi chạy việc async **sau khi commit**, bằng `@TransactionalEventListener(phase = AFTER_COMMIT)` kết hợp `@Async`. Ngoài ra rollback ở thread chính không hoàn tác được những gì thread async đã làm.

**Đừng làm I/O chậm trong transaction.** Gọi HTTP sang cổng thanh toán 2 giây bên trong `@Transactional` thì connection DB bị giữ suốt 2 giây (vài chục request đồng thời là cạn pool, cả API không liên quan cũng treo), row lock bị giữ lâu, và side effect như email đã gửi không rollback được. Pattern đúng: chuẩn bị và gọi bên ngoài trước, mở transaction **ngắn** chỉ để ghi DB, việc ra bên ngoài làm **sau khi commit** (event `AFTER_COMMIT` hoặc Transactional Outbox).

**Trả lời phỏng vấn:** *"`@Transactional` không có tác dụng khi gọi nội bộ, trên object tự new, trên method private, static, final; method final còn có thể gây NPE vì chạy trên instance proxy có field null. Checked exception hoặc exception bị nuốt thì commit. Transaction gắn với ThreadLocal nên không lan sang `@Async` hay `CompletableFuture`; code async còn có thể chạy trước khi commit và không thấy dữ liệu, nên tôi dùng `@TransactionalEventListener(AFTER_COMMIT)`. Tôi giữ transaction ngắn, không gọi HTTP hay gửi mail bên trong."*

▶ Chạy thử: `mvn -q -f 04-spring-core/examples/pom.xml test -Dtest=TransactionalLimitationsTest` — `@Transactional` trên method `private` vô tác dụng, package-private có tác dụng từ Spring 6; thêm `final` vào `publicTx()` để thấy transaction biến mất.

📖 Chi tiết: [Phần 10 của bản full](../04-spring-core/02-aop-proxy-transaction.md#phần-10-giới-hạn-của-transactional-private-final-thread-khác-async)

---

## Câu hỏi phỏng vấn hay gặp nhất

**Q1. IoC và DI khác nhau thế nào?**
<details><summary>Đáp án</summary>

IoC là nguyên lý giao quyền tạo và điều phối object cho framework; DI là một kỹ thuật hiện thực IoC, trong đó container cung cấp dependency cho object.

IoC còn có dạng khác: service locator, template method/callback (`JdbcTemplate` gọi `RowMapper`), event. DI được ưa chuộng vì dependency hiện rõ trên constructor. Điểm cộng: phân biệt DI với Dependency Inversion Principle (chữ D trong SOLID): DIP là nguyên lý "phụ thuộc vào abstraction", DI là cơ chế.

</details>

**Q2. Có những cách injection nào? Bạn chọn cách nào và vì sao?**
<details><summary>Đáp án</summary>

Constructor, setter, field; tôi chọn constructor injection.

Field `final` nên bất biến và publish an toàn giữa các thread, object luôn đủ dependency, test chỉ cần `new` với mock, constructor dài lộ ra class làm quá nhiều việc, vòng lặp phụ thuộc lộ ra khi khởi động. Setter cho dependency tùy chọn, field injection chỉ trong test. Điểm cộng: nhắc Spring 4.3+ không cần `@Autowired` khi chỉ có một constructor.

</details>

**Q3. `@Configuration` khác `@Component` chứa `@Bean` thế nào?**
<details><summary>Đáp án</summary>

`@Configuration` full mode được CGLIB tạo class con, nên `@Bean` method gọi `@Bean` method khác vẫn nhận singleton; `@Component` (lite mode) không có class con nên lời gọi đó tạo object mới.

Khuyến nghị: nhận dependency qua tham số method `@Bean`, khi đó đúng ở cả hai mode và có thể dùng `proxyBeanMethods = false` như Boot auto-config. Điểm cộng: class config không được `final`, method `@Bean` không được `private`/`final`.

</details>

**Q4. Singleton bean có thread-safe không?**
<details><summary>Đáp án</summary>

Không tự động. Singleton chỉ nghĩa là một instance được chia sẻ; thread-safe hay không phụ thuộc state của bean.

Bean stateless (chỉ có dependency `final`) là thread-safe. Bean có field mutable sẽ bị race condition dưới tải (ví dụ field `discount` bị request khác ghi đè). Việc *tạo* singleton thì Spring đồng bộ, đảm bảo chỉ tạo một lần. Điểm cộng: nhắc dev .NET quen `AddScoped` nên dễ mắc lỗi này.

</details>

**Q5. Inject prototype bean vào singleton thì chuyện gì xảy ra? Cách giải?**
<details><summary>Đáp án</summary>

Prototype chỉ được inject một lần lúc tạo singleton, nên singleton luôn dùng chung một instance đó.

Giải bằng `ObjectProvider<T>.getObject()` (khuyên dùng), `@Lookup`, hoặc scoped proxy (cẩn thận: mỗi lần gọi method lại ra instance mới, `cart.add()` rồi `cart.total()` ra 0). Điểm cộng: giải thích vì sao scoped proxy hợp với request/session hơn prototype.

</details>

**Q6. Mô tả lifecycle của một singleton bean. Proxy AOP được tạo lúc nào?**
<details><summary>Đáp án</summary>

Constructor → inject field/setter → Aware callbacks → BPP `postProcessBeforeInitialization` (gồm `@PostConstruct`) → `afterPropertiesSet` → init-method → BPP `postProcessAfterInitialization` (tạo proxy AOP) → sẵn sàng; khi đóng: `@PreDestroy` → `destroy()` → destroy-method.

Proxy tạo ở bước after-init bởi auto-proxy creator, nên trong `@PostConstruct` `this` là object gốc. Prototype không được gọi destroy. Điểm cộng: nếu có vòng lặp, proxy có thể được tạo sớm qua `getEarlyBeanReference`.

</details>

**Q7. Spring giải quyết circular dependency thế nào? Vì sao constructor injection không giải được?**
<details><summary>Đáp án</summary>

Qua field/setter, Spring dùng three-level cache đưa ra early reference của bean đã tạo nhưng chưa inject xong; qua constructor thì không thể tạo A khi chưa có B, nên ném `BeanCurrentlyInCreationException`.

Từ Boot 2.6 vòng lặp bị cấm mặc định. Xử lý: thiết kế lại, event, `@Lazy`, `ObjectProvider`. Điểm cộng: tầng 3 tồn tại để chỉ tạo proxy AOP sớm khi thật sự có vòng lặp.

</details>

**Q8. JDK dynamic proxy và CGLIB khác nhau thế nào? Boot mặc định dùng gì?**
<details><summary>Đáp án</summary>

JDK proxy implement cùng interface với target nên chỉ inject được theo interface; CGLIB sinh class con nên inject theo class được, nhưng không chặn được `final`/`private`. Boot 2.0+ mặc định CGLIB.

Lý do Boot chọn CGLIB: tránh `BeanNotOfRequiredTypeException` khi inject theo class cụ thể. Điểm cộng: cả hai đều ủy quyền sang target riêng nên đều bị self-invocation; CGLIB tạo proxy qua Objenesis không gọi constructor.

</details>

**Q9. Self-invocation problem là gì? Cách khắc phục?**
<details><summary>Đáp án</summary>

Method trong bean gọi method khác của chính nó qua `this`, tức object thật, không qua proxy, nên `@Transactional`, `@Async`, `@Cacheable` trên method được gọi không có tác dụng.

Ví dụ `importOrders()` gọi `importOne()` có `REQUIRES_NEW`: không có transaction nào, đơn lỗi vẫn được lưu. Sửa: tách sang bean khác (nên dùng), `TransactionTemplate`, tự inject qua `ObjectProvider`, `AopContext.currentProxy()`, hoặc AspectJ. Điểm cộng: giải thích được vì sao CGLIB (class con) vẫn bị.

</details>

**Q10. `@Transactional` mặc định rollback với exception nào?**
<details><summary>Đáp án</summary>

Chỉ với `RuntimeException` (và lớp con) và `Error`; checked exception thì vẫn commit.

Dùng `rollbackFor = Exception.class`, hoặc từ Spring 6.2 `@EnableTransactionManagement(rollbackOn = ALL_EXCEPTIONS)`. Exception bị nuốt trong method thì interceptor không thấy và cũng commit. Điểm cộng: nguồn gốc từ EJB, và so sánh với `scope.Complete()` của .NET.

</details>

**Q11. REQUIRES_NEW và NESTED khác nhau thế nào?**
<details><summary>Đáp án</summary>

REQUIRES_NEW suspend transaction cũ và mở transaction vật lý mới trên connection mới, commit độc lập; NESTED tạo savepoint trong cùng transaction, dùng chung connection.

Outer rollback: với REQUIRES_NEW phần inner đã commit vẫn còn, với NESTED phần inner mất theo. REQUIRES_NEW cần hai connection mỗi request nên có thể cạn pool; NESTED không chạy với `JpaTransactionManager` mặc định. Điểm cộng: chọn theo yêu cầu "phần inner có phải sống sót khi outer rollback không".

</details>

**Q12. Bạn gặp `UnexpectedRollbackException: Transaction silently rolled back because it has been marked as rollback-only`. Phân tích và xử lý.**
<details><summary>Đáp án</summary>

Inner REQUIRED ném RuntimeException, đánh dấu transaction chung là rollback-only; outer bắt exception, chạy tiếp và cố commit, transaction manager rollback và ném exception này để báo commit không xảy ra.

Sửa theo nghiệp vụ: muốn rollback cả thì đừng bắt exception; muốn inner độc lập thì REQUIRES_NEW hoặc NESTED; lỗi dự kiến thì kiểm tra trước. Điểm cộng: nhắc repository của Spring Data cũng có `@Transactional`, nên bắt `DataIntegrityViolationException` từ `save()` cũng gây lỗi này.

</details>

**Q13. Ứng dụng treo khi tải cao, thread dump thấy nhiều thread chờ `HikariPool.getConnection`. Code có REQUIRES_NEW. Vì sao?**
<details><summary>Đáp án</summary>

Mỗi request giữ một connection cho transaction outer trong khi xin thêm một connection cho REQUIRES_NEW; khi mọi thread đều đã giữ một connection, không ai lấy được connection thứ hai, và không ai trả connection vì outer đang chờ inner.

Sau `connectionTimeout` các thread nhận `SQLTransientConnectionException`. Sửa: tránh REQUIRES_NEW trên đường xử lý nóng, chuyển việc đó ra sau commit (qua event), đặt pool size tối thiểu bằng số thread × (số connection lồng nhau tối đa − 1) + 1 theo hướng dẫn pool sizing của HikariCP, hoặc giới hạn số request đồng thời. Điểm cộng: biết đọc thread dump, và biết lỗi này không lộ khi test đơn lẻ.

</details>

**Q14. Giải thích dirty read, non-repeatable read, phantom read và isolation level tương ứng. Lost update thì sao?**
<details><summary>Đáp án</summary>

Dirty read (đọc dữ liệu chưa commit) bị chặn từ READ_COMMITTED; non-repeatable read (đọc lại một dòng ra giá trị khác) bị chặn từ REPEATABLE_READ; phantom (truy vấn lại thấy dòng mới) chỉ SERIALIZABLE chặn theo chuẩn, nhưng Postgres/MySQL chặn phần lớn ở REPEATABLE_READ nhờ MVCC.

Lost update không bị READ_COMMITTED chặn; giải bằng `@Version`, `SELECT ... FOR UPDATE`, hoặc update nguyên tử. Spring mặc định dùng isolation của DB. Điểm cộng: isolation trên method REQUIRED tham gia transaction có sẵn bị bỏ qua.

</details>

**Q15. `@Transactional` trên method private có hoạt động không? Method final thì sao?**
<details><summary>Đáp án</summary>

Private không hoạt động (bị bỏ qua im lặng); final cũng không, và còn có thể gây NPE.

Proxy chỉ chặn được method override được. Method final chạy code gốc trên instance proxy (tạo qua Objenesis, field null), nên truy cập field ra NPE. Protected/package-private hoạt động từ Spring 6 với CGLIB. Điểm cộng: bẫy Kotlin `final` mặc định và plugin `kotlin-spring`.

</details>

**Q16. Gọi method `@Async` từ method `@Transactional`, method async có chung transaction không?**
<details><summary>Đáp án</summary>

Không. Transaction nằm trong ThreadLocal, method async chạy ở thread khác nên ngoài transaction (hoặc tự mở transaction riêng).

Rủi ro: code async chạy trước khi transaction chính commit nên không thấy dữ liệu; rollback ở thread chính không hoàn tác được việc async đã làm. Dùng `@TransactionalEventListener(AFTER_COMMIT)` + `@Async`. Điểm cộng: virtual threads không thay đổi điều này.

</details>

---

## Bẫy kinh điển (tóm tắt)

1. **"Thêm `@Transactional` là có transaction."** Sai khi gọi nội bộ trong cùng class, vì lời gọi qua `this` không đi qua proxy. Nói đúng: "`@Transactional` chỉ chạy khi lời gọi đi qua proxy; gọi nội bộ thì tách bean hoặc dùng `TransactionTemplate`."

2. **"Có exception là rollback."** Sai với checked exception (vẫn commit) và với exception bị nuốt trong method. Nói đúng: "Mặc định chỉ RuntimeException và Error; tôi dùng `rollbackFor = Exception.class` và không nuốt exception."

3. **"Bắt exception của inner là outer vẫn commit được."** Sai với REQUIRED, vì inner đã đánh dấu transaction chung rollback-only, outer commit sẽ nhận `UnexpectedRollbackException`. Nói đúng: "Muốn inner độc lập thì REQUIRES_NEW hoặc NESTED."

4. **"REQUIRES_NEW cứ dùng cho an toàn."** Sai vì mỗi request giữ hai connection cùng lúc, tải cao là cạn pool và treo; và dữ liệu có thể "một nửa đã lưu". Nói đúng: "Chỉ dùng khi phần inner thật sự phải sống sót, như audit log, và tính tới pool size."

5. **"Boot dùng CGLIB là class con nên gọi nội bộ vẫn qua proxy."** Sai vì proxy CGLIB của Spring ủy quyền cho một target riêng, `this` vẫn là target. Ngoại lệ duy nhất là `@Configuration` full mode.

6. **"Singleton của Spring là Singleton pattern và tự thread-safe."** Sai: singleton là một instance mỗi container, và Spring không làm bean thread-safe. Nói đúng: "Bean phải stateless, state tạm để trong biến cục bộ."

7. **"Prototype inject vào singleton thì mỗi lần dùng là instance mới."** Sai vì chỉ inject một lần lúc tạo singleton. Nói đúng: "Dùng `ObjectProvider.getObject()` mỗi khi cần instance mới."

8. **"Đặt `isolation = SERIALIZABLE` trên method là method đó chạy Serializable."** Sai nếu method được gọi từ trong một transaction đã có (REQUIRED tham gia transaction cũ, isolation bị bỏ qua). Nói đúng: "Isolation và readOnly chỉ áp dụng khi bắt đầu transaction mới."

---

## Checklist trước buổi phỏng vấn

- [ ] Giải thích được IoC vs DI và vì sao chọn constructor injection (ít nhất 4 lý do).
- [ ] Giải thích được `@Configuration` full mode vs lite mode bằng câu đố gọi `dataSource()` hai lần.
- [ ] Giải thích được vì sao singleton phải stateless, và bài toán prototype trong singleton cùng cách giải bằng `ObjectProvider`.
- [ ] Kể được thứ tự lifecycle và chỉ ra proxy AOP được tạo ở `postProcessAfterInitialization`, sau `@PostConstruct`.
- [ ] Phân biệt được BPP với BFPP, kèm một ví dụ mỗi loại.
- [ ] Giải thích được vì sao vòng lặp qua constructor không giải được và three-level cache giải vòng lặp qua field thế nào.
- [ ] Giải thích được aspect/advice/pointcut/join point, và Spring AOP khác AspectJ ở đâu.
- [ ] So sánh được JDK proxy với CGLIB, và vì sao Boot mặc định CGLIB.
- [ ] Vẽ được đường đi của lời gọi trong ví dụ `importOrders/importOne` và nêu 2 cách sửa chính.
- [ ] Kể từng bước được REQUIRED, REQUIRES_NEW (kèm rủi ro cạn pool), NESTED, và phân tích được `UnexpectedRollbackException`.
- [ ] Nói được rollback rule mặc định, isolation mặc định của các DB phổ biến, và cách chống lost update.
- [ ] Liệt kê được ít nhất 6 lý do khiến `@Transactional` "không chạy", kể cả `final` gây NPE và `@Async`.
