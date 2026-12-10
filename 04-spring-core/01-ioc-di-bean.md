# 04.01. Spring Core: IoC, DI và Bean

> Mức độ ưu tiên: ⭐⭐⭐ (rất hay hỏi) — Thời gian ôn đề xuất: 5–6 giờ

## Mục lục

- [Checklist kiến thức cần nắm](#checklist-kiến-thức-cần-nắm)
- [Phần 1: IoC và DI là gì](#phần-1-ioc-và-di-là-gì)
- [Phần 2: BeanFactory vs ApplicationContext](#phần-2-beanfactory-vs-applicationcontext)
- [Phần 3: Khai báo bean: stereotype annotation, @Configuration và @Bean](#phần-3-khai-báo-bean-stereotype-annotation-configuration-và-bean)
- [Phần 4: Các kiểu injection: constructor, setter, field](#phần-4-các-kiểu-injection-constructor-setter-field)
- [Phần 5: @Autowired, @Qualifier, @Primary và nhiều bean cùng type](#phần-5-autowired-qualifier-primary-và-nhiều-bean-cùng-type)
- [Phần 6: Circular dependency](#phần-6-circular-dependency)
- [Phần 7: Bean scope](#phần-7-bean-scope)
- [Phần 8: Bean lifecycle chi tiết](#phần-8-bean-lifecycle-chi-tiết)
- [Phần 9: BeanPostProcessor vs BeanFactoryPostProcessor](#phần-9-beanpostprocessor-vs-beanfactorypostprocessor)
- [Phần 10: @Lazy, @Conditional, @Profile](#phần-10-lazy-conditional-profile)
- [Phần 11: Application Events](#phần-11-application-events)
- [Góc nhìn từ .NET](#góc-nhìn-từ-net)
- [Câu hỏi phỏng vấn thường gặp](#câu-hỏi-phỏng-vấn-thường-gặp)
- [Bẫy thường gặp & câu hỏi follow-up](#bẫy-thường-gặp--câu-hỏi-follow-up)
- [Bài tập thực hành](#bài-tập-thực-hành)
- [Tài liệu tham khảo](#tài-liệu-tham-khảo)

## Checklist kiến thức cần nắm

Sau khi học xong file này, bạn nên tự kiểm tra xem mình đã làm được những việc sau chưa:

- [ ] Phân biệt được IoC (một nguyên lý thiết kế) với DI (một cách cụ thể để hiện thực nguyên lý đó), và kể được các hình thức IoC khác.
- [ ] Giải thích được `BeanFactory` khác `ApplicationContext` thế nào, và kể được vài implementation phổ biến.
- [ ] Giải thích được `BeanDefinition` là gì, và vì sao nói container làm việc với `BeanDefinition` chứ không làm việc trực tiếp với class.
- [ ] Biết `@Component`, `@Service`, `@Repository`, `@Controller` khác nhau ở đâu, đặc biệt là `@Repository` có thêm exception translation.
- [ ] Giải thích được `@Configuration` ở full mode khác lite mode thế nào, vì sao full mode cần CGLIB, và khi nào dùng `proxyBeanMethods = false`.
- [ ] Trình bày được vì sao nên dùng constructor injection thay vì field injection.
- [ ] Mô tả được từng bước cách `@Autowired` chọn bean: theo type, rồi `@Qualifier`, `@Primary`, tên tham số, rồi `@Priority` (thứ tự của Spring 6.2).
- [ ] Biết inject `List<T>`, `Map<String, T>`, `Optional<T>`, `ObjectProvider<T>` và dùng chúng cho pattern Strategy.
- [ ] Giải thích được vì sao circular dependency qua constructor không giải được, three-level cache giải vòng lặp qua field thế nào, và vì sao Boot 2.6+ cấm vòng lặp mặc định.
- [ ] Kể được các scope: singleton, prototype, request, session, application, websocket, và biết singleton bean phải stateless.
- [ ] Giải thích được bài toán inject prototype vào singleton và 3 cách giải (`ObjectProvider`, `@Lookup`, scoped proxy).
- [ ] Kể được thứ tự lifecycle đầy đủ từ lúc tạo tới lúc hủy bean, và biết proxy AOP được tạo ở `postProcessAfterInitialization`.
- [ ] Biết rằng container không gọi destroy callback cho prototype bean.
- [ ] Phân biệt được `BeanPostProcessor` với `BeanFactoryPostProcessor`, có ví dụ thực tế cho mỗi loại.
- [ ] Biết dùng `@Lazy` trên class và trên injection point, và trade-off của lazy initialization.
- [ ] Hiểu `@Conditional`, `@Profile` và cách Spring Boot dùng chúng cho auto-configuration.
- [ ] Biết dùng application events: `ApplicationEventPublisher`, `@EventListener`, `@TransactionalEventListener`, listener bất đồng bộ.
- [ ] Ánh xạ được Singleton/Scoped/Transient của ASP.NET Core sang scope của Spring, và chỉ ra những điểm khác dễ nhầm.

---

## Phần 1: IoC và DI là gì

### 1.1. Bài toán: class tự tạo dependency của nó

Giả sử bạn viết `OrderService` cần thanh toán qua Stripe:

```java
public class OrderService {
    private final PaymentGateway gateway = new StripeGateway(); // tự tạo dependency

    public void placeOrder(Order o) {
        gateway.charge(o.getTotal());
        // ...
    }
}
```

Code chạy được, nhưng có ba vấn đề:

1. **Khó đổi implementation.** Muốn chuyển sang VNPay, bạn phải sửa `OrderService`, dù logic đặt hàng không đổi gì. Mỗi chỗ `new StripeGateway()` là một chỗ phải sửa.
2. **Khó test.** Unit test `placeOrder` sẽ gọi Stripe thật. Bạn không có cách nào đưa một object giả (mock) vào thay, vì `OrderService` tự tạo gateway bên trong.
3. **Ai quản lý vòng đời?** `StripeGateway` có thể giữ HTTP connection pool, cần được tạo một lần và đóng khi tắt ứng dụng. Nếu mỗi class tự `new`, sẽ có nhiều pool, không ai đóng chúng.

Gốc rễ: `OrderService` vừa làm nghiệp vụ, vừa **tự quyết định và tự tạo** những thứ nó phụ thuộc vào.

### 1.2. Ý tưởng: đảo quyền điều khiển

**IoC (Inversion of Control, đảo ngược quyền điều khiển)** là nguyên lý: thay vì code của bạn tự tạo và điều phối các đối tượng nó phụ thuộc, **quyền đó được giao cho một framework hoặc container**. Code của bạn chỉ làm phần việc của mình và để framework "gọi" mình khi cần. Câu nói kinh điển của nguyên lý này là "Don't call us, we'll call you" (Hollywood Principle: "đừng gọi cho chúng tôi, chúng tôi sẽ gọi bạn").

**DI (Dependency Injection, tiêm phụ thuộc)** là cách phổ biến nhất để hiện thực IoC: object chỉ **khai báo** nó cần gì (qua tham số constructor, setter, hoặc field), còn container **cung cấp** những thứ đó.

```java
// CÓ DI: chỉ khai báo dependency qua interface
public class OrderService {
    private final PaymentGateway gateway;

    public OrderService(PaymentGateway gateway) { // container (hoặc test) sẽ truyền vào
        this.gateway = gateway;
    }
}
```

Bây giờ `OrderService` không biết, cũng không quan tâm, gateway là Stripe hay VNPay. Ba vấn đề ở trên được giải:
- **Loose coupling** (liên kết lỏng): class phụ thuộc vào interface, đổi implementation chỉ cần đổi cấu hình container.
- **Testability**: unit test chỉ cần `new OrderService(mockGateway)`, không cần Spring.
- **Quản lý vòng đời tập trung**: container tạo `StripeGateway` một lần (singleton), đóng nó khi tắt ứng dụng, và còn có thể bọc proxy quanh nó (transaction, security, cache) mà class không hề biết.

> 💡 **Hình dung đời thường**: không có DI giống như mỗi nhân viên tự đi mua máy tính, tự lắp mạng trước khi làm việc. Có DI giống như công ty có phòng IT: nhân viên chỉ cần nói "tôi cần một máy tính có kết nối mạng", phòng IT (container) chuẩn bị sẵn và đặt lên bàn. Muốn đổi hãng máy tính thì phòng IT đổi, nhân viên không phải biết.

### 1.3. IoC rộng hơn DI

DI chỉ là một hình thức của IoC. Interviewer đôi khi hỏi "IoC có những dạng nào khác?":

- **Dependency Injection**: container đưa dependency vào object. Đây là hình thức chính của Spring.
- **Service Locator**: object tự hỏi một registry để lấy dependency, ví dụ `context.getBean(PaymentGateway.class)`. Vẫn là IoC (object không tự `new`), nhưng bị coi là **anti-pattern trong code nghiệp vụ**, vì dependency bị giấu bên trong method, nhìn constructor không biết class cần gì, và test phải dựng cả registry.
- **Template Method / callback**: framework điều khiển luồng chính và gọi lại đoạn code của bạn. Ví dụ `JdbcTemplate` lo mở connection, chạy query, đóng connection, và gọi `RowMapper` của bạn cho từng dòng.
- **Event-driven**: framework gọi listener của bạn khi có sự kiện.

> 💡 **Liên hệ .NET**: bạn đã dùng DI hằng ngày trong ASP.NET Core: `builder.Services.AddScoped<IPaymentGateway, StripeGateway>()` rồi nhận `IPaymentGateway` qua constructor. Tư tưởng hoàn toàn giống. Khác biệt lớn nhất là cách đăng ký: .NET đăng ký tường minh từng service, còn Spring mặc định **quét annotation** để tự tìm class cần quản lý (Phần 3).

### 1.4. Container của Spring làm gì, và BeanDefinition

Object do Spring container tạo và quản lý được gọi là **bean**. Container làm việc theo ba giai đoạn:

```
  Nguồn cấu hình                      Container                         Kết quả
 ┌──────────────────┐   đọc     ┌──────────────────────┐   tạo    ┌──────────────┐
 │ @Component scan  │ ───────▶  │  BeanDefinition      │ ───────▶ │ Bean đã wire │
 │ @Configuration   │           │  Registry            │          │ + proxy      │
 │ XML (cũ)         │           │ (class, scope, deps, │          │ (singleton   │
 │ Boot auto-config │           │  init/destroy, lazy) │          │  cache)      │
 └──────────────────┘           └──────────────────────┘          └──────────────┘
                                        ▲
                                        │ BeanFactoryPostProcessor sửa definition
```

Đọc sơ đồ từ trái sang phải:

1. **Đọc cấu hình.** Container đọc từ nhiều nguồn: các class có `@Component` (qua component scan), các method `@Bean` trong class `@Configuration`, file XML (cách cũ), và auto-configuration của Spring Boot.
2. **Chuyển thành `BeanDefinition`.** Mỗi bean được mô tả bằng một **`BeanDefinition`**: một "bản thiết kế" chứa metadata như class nào, scope gì, tham số constructor, giá trị property, có lazy không, có primary không, phụ thuộc bean nào (depends-on), init/destroy method là gì. Tất cả được lưu trong một registry. **Lúc này chưa có object nào được tạo.**
3. **Tạo bean.** Dựa vào bản thiết kế, container tạo object, inject dependency, gọi các callback khởi tạo, bọc proxy nếu cần, và cất singleton vào cache.

Điểm quan trọng cho vòng senior: **container không làm việc trực tiếp với class, mà với `BeanDefinition`**. Giữa bước 2 và bước 3 có một "khe" để sửa bản thiết kế, đó là `BeanFactoryPostProcessor` (Phần 9). Hầu hết cơ chế mở rộng mạnh của Spring đều hoạt động bằng cách đọc hoặc sửa `BeanDefinition` *trước khi* bean được tạo: auto-configuration của Boot, `@ConfigurationProperties`, placeholder `${...}`.

> 💡 **Hình dung đời thường**: `BeanDefinition` là **bản vẽ kiến trúc**, bean là **ngôi nhà đã xây**. Container thu thập tất cả bản vẽ trước, cho phép kỹ sư (BeanFactoryPostProcessor) chỉnh sửa bản vẽ, rồi mới khởi công xây.

**Khi phỏng vấn, trả lời gọn như sau:** *"IoC là nguyên lý giao quyền tạo và điều phối object cho framework thay vì code tự làm; DI là cách hiện thực phổ biến nhất, trong đó object khai báo dependency qua constructor và container cung cấp. Lợi ích là liên kết lỏng, dễ test bằng mock, và vòng đời được quản lý tập trung, kể cả việc bọc proxy cho transaction hay cache. Bên trong, Spring đọc cấu hình thành các `BeanDefinition` trước, cho phép `BeanFactoryPostProcessor` sửa chúng, rồi mới tạo bean. Service locator cũng là IoC nhưng là anti-pattern trong code nghiệp vụ."*

---

## Phần 2: BeanFactory vs ApplicationContext

### 2.1. Hai interface, một là phiên bản đầy đủ của cái kia

Spring có hai interface đại diện cho container:

- **`BeanFactory`**: interface gốc, chỉ lo phần DI cơ bản: tạo bean, inject dependency, trả bean khi được hỏi (`getBean`).
- **`ApplicationContext`**: **mở rộng** `BeanFactory`, là "container đầy đủ" mà mọi ứng dụng thực tế dùng. Nó thêm hàng loạt tính năng mà ứng dụng doanh nghiệp cần.

Những gì `ApplicationContext` thêm vào, giải thích từng cái:

1. **Khởi tạo singleton ngay lúc khởi động (eager).** Khi gọi `refresh()` (Spring Boot gọi giúp bạn lúc start), `ApplicationContext` tạo **tất cả** singleton không đánh dấu lazy. `BeanFactory` thuần thì chỉ tạo bean khi có người gọi `getBean` lần đầu.
2. **Tự phát hiện và đăng ký `BeanPostProcessor`, `BeanFactoryPostProcessor`** có trong context. Với `BeanFactory` thuần, bạn phải tự add tay. Đây là lý do quan trọng: `@Autowired`, `@Transactional`, `@PostConstruct` đều hoạt động nhờ các post processor này (Phần 9), nên dùng `BeanFactory` thuần thì những annotation đó không chạy.
3. **Publish event** qua `ApplicationEventPublisher` (Phần 11).
4. **Đa ngôn ngữ (i18n)** qua `MessageSource`.
5. **Nạp resource** qua `ResourceLoader`, hiểu các tiền tố như `classpath:`, `file:`.
6. **`Environment` và profile**: property sources, `@Profile`.

**Vì sao eager init là điểm cộng lớn?** Vì nó giúp **fail-fast**: thiếu bean, sai cấu hình, sai URL database sẽ làm ứng dụng không khởi động được, ngay lúc deploy. Nếu tạo lazy, lỗi chỉ lộ ra khi request đầu tiên chạm tới bean đó, có khi vài giờ sau deploy, trên production.

| Tiêu chí | `BeanFactory` | `ApplicationContext` |
|---|---|---|
| Vai trò | Interface gốc, chỉ có DI cơ bản | Mở rộng `BeanFactory`, là container đầy đủ |
| Khi nào tạo singleton | Lazy: khi có người gọi `getBean` | **Eager**: tạo mọi singleton không lazy khi `refresh()` |
| Tự đăng ký `BeanPostProcessor`/`BeanFactoryPostProcessor` | Không, phải add tay | Có, tự phát hiện trong context |
| Publish event | Không | Có (`ApplicationEventPublisher`) |
| i18n | Không | Có (`MessageSource`) |
| Nạp resource | Không | Có (`ResourceLoader`, `classpath:`, `file:`) |
| Environment/Profile | Hạn chế | Đầy đủ (`Environment`, `@Profile`, property sources) |
| Dùng thực tế | Hầu như không dùng trực tiếp | Luôn dùng |

### 2.2. Các implementation hay gặp

- `AnnotationConfigApplicationContext`: cấu hình bằng Java annotation, dùng cho ứng dụng standalone không có Boot.
- `AnnotationConfigServletWebServerApplicationContext`: Spring Boot chọn cái này cho ứng dụng web MVC (servlet).
- `AnnotationConfigReactiveWebServerApplicationContext`: Spring Boot chọn cái này cho ứng dụng WebFlux.
- `ClassPathXmlApplicationContext`: cấu hình XML, gặp trong dự án cũ.
- `DefaultListableBeanFactory`: đây là implementation `BeanFactory` thực sự nằm **bên trong** mọi `ApplicationContext`. `ApplicationContext` ủy quyền phần DI cho nó, còn bản thân lo các tính năng bổ sung.

Bạn có thể tự dựng container mà không cần Spring Boot, để thấy rõ nó chỉ là một object Java:

```java
public class Main {
    public static void main(String[] args) {
        try (var ctx = new AnnotationConfigApplicationContext(AppConfig.class)) {
            // Lúc này mọi singleton đã được tạo xong (eager)
            OrderService svc = ctx.getBean(OrderService.class);
            svc.placeOrder();
        } // close() được gọi tự động: chạy destroy callback của các singleton
    }
}
```

**Khi phỏng vấn, trả lời gọn như sau:** *"`ApplicationContext` mở rộng `BeanFactory`. Ngoài DI, nó tạo singleton ngay khi khởi động, tự đăng ký các post processor, hỗ trợ event, i18n, nạp resource và Environment với profile. Thực tế luôn dùng `ApplicationContext`; bên trong nó ủy quyền cho `DefaultListableBeanFactory`. Việc tạo singleton sớm giúp fail-fast: lỗi cấu hình lộ ra lúc khởi động chứ không phải lúc request đầu tiên."*

---

## Phần 3: Khai báo bean: stereotype annotation, @Configuration và @Bean

Có hai cách chính để nói với Spring "hãy quản lý object này": gắn annotation lên class của bạn (component scan), hoặc viết method `@Bean` trả về object.

### 3.1. Stereotype annotation và component scan

**Component scan** là quá trình Spring quét các package để tìm class có gắn `@Component` (hoặc annotation được đánh dấu bởi `@Component`), rồi tạo `BeanDefinition` cho từng class. Trong Spring Boot, `@SpringBootApplication` đã chứa sẵn `@ComponentScan`, và nó quét **package của class main cùng mọi package con**.

> ⚠️ Lỗi kinh điển: class main nằm ở `com.example.app`, còn bạn đặt một service ở `com.example.shared`. Package đó không phải package con của `com.example.app`, nên service không được quét, và ứng dụng báo `NoSuchBeanDefinitionException` ở chỗ cần inject nó.

**Stereotype annotation** là các annotation "chuyên biệt hóa" của `@Component`, mang thêm ý nghĩa về tầng mà class thuộc về. Đi từng cái:

- **`@Component`**: bean chung, không thuộc tầng cụ thể nào.
- **`@Service`**: đánh dấu tầng nghiệp vụ. Về hành vi thì **hoàn toàn giống `@Component`** (nó chỉ là `@Component` được dùng làm meta-annotation). Lợi ích là ngữ nghĩa rõ ràng cho người đọc.
- **`@Repository`**: đánh dấu tầng truy cập dữ liệu, và có **thêm một hành vi thật**: **exception translation**. Spring dùng `PersistenceExceptionTranslationPostProcessor` để bọc proxy quanh bean, dịch exception đặc thù của từng công nghệ (`SQLException` của JDBC, `PersistenceException` của JPA, exception của Hibernate) thành hệ exception chung `DataAccessException` của Spring. Nhờ vậy tầng service chỉ cần bắt `DataIntegrityViolationException` chẳng hạn, không cần biết bên dưới là JDBC hay JPA.
- **`@Controller`**: web controller của Spring MVC. `RequestMappingHandlerMapping` nhận diện class này để định tuyến request.
- **`@RestController`**: bằng `@Controller` cộng `@ResponseBody`, nghĩa là giá trị trả về của method được serialize (thường ra JSON) vào body response.
- **`@Configuration`**: class cấu hình chứa các method `@Bean`. Nó được CGLIB "nâng cấp" ở full mode (mục 3.3).

| Annotation | Ý nghĩa | Hành vi thêm so với `@Component` |
|---|---|---|
| `@Component` | Bean chung | Không có |
| `@Service` | Tầng nghiệp vụ | Không có, thuần ngữ nghĩa |
| `@Repository` | Tầng truy cập dữ liệu | **Exception translation**: dịch exception của JDBC/JPA/Hibernate thành `DataAccessException` |
| `@Controller` | Web controller MVC | Được Spring MVC nhận diện là handler |
| `@RestController` | `@Controller` + `@ResponseBody` | Giá trị trả về được serialize vào body |
| `@Configuration` | Lớp cấu hình chứa `@Bean` | Được CGLIB nâng cấp (full mode) |

> ⚠️ Repository interface của Spring Data JPA (`interface OrderRepository extends JpaRepository<...>`) **không cần** `@Repository`: Spring Data tự tạo bean cho nó và đã có sẵn exception translation.

### 3.2. @Configuration và @Bean

**Bài toán.** Bạn cần một bean `HikariDataSource`. Nhưng `HikariDataSource` là class của thư viện, bạn không thể mở source của nó ra để gắn `@Component`. Hơn nữa nó cần cấu hình (URL, username, pool size) trước khi dùng.

Giải pháp là viết một method trả về object đã cấu hình, gắn `@Bean`, đặt trong class `@Configuration`. Spring gọi method đó và quản lý object trả về như một bean. Dùng `@Bean` khi:
- Tạo bean cho **class của bên thứ ba** (không gắn được `@Component`).
- Cần **logic khởi tạo** phức tạp hơn "gọi constructor".
- Muốn **cấu hình tập trung** ở một chỗ.

```java
@Configuration
public class AppConfig {

    @Bean
    public DataSource dataSource() {
        var ds = new HikariDataSource();
        ds.setJdbcUrl("jdbc:postgresql://localhost:5432/app");
        return ds;
    }

    @Bean
    public JdbcTemplate jdbcTemplate() {
        // Gọi dataSource() trực tiếp: ở FULL mode vẫn trả về CÙNG một singleton (xem 3.3)
        return new JdbcTemplate(dataSource());
    }

    @Bean
    public TransactionManager txManager(DataSource ds) {
        // Cách được khuyên: nhận dependency qua tham số method, Spring tự truyền bean vào
        return new DataSourceTransactionManager(ds);
    }
}
```

Tên bean mặc định là **tên method** (`dataSource`, `jdbcTemplate`, `txManager`).

### 3.3. Full mode và lite mode: vì sao gọi `dataSource()` hai lần vẫn ra một object?

**Câu đố.** Trong `AppConfig` ở trên, giả sử có thêm một bean khác cũng gọi `dataSource()`:

```java
@Bean
public JdbcTemplate jdbcTemplate() { return new JdbcTemplate(dataSource()); }

@Bean
public NamedParameterJdbcTemplate namedJdbc() { return new NamedParameterJdbcTemplate(dataSource()); }
```

Theo Java thuần, mỗi lần gọi `dataSource()` là chạy lại thân method, tạo một `HikariDataSource` mới. Vậy ứng dụng có ba connection pool? Câu trả lời: **không, nếu class có `@Configuration`**. Cả ba đều dùng chung một instance. Vì sao?

**Full mode** (class có `@Configuration`, mặc định `proxyBeanMethods = true`). Từng bước:

1. Khi khởi động, Spring **không dùng trực tiếp class `AppConfig` của bạn**. Nó dùng CGLIB sinh ra một **class con** `AppConfig$$SpringCGLIB$$0`, override mọi method `@Bean`.
2. Method override làm việc này: "kiểm tra container đã có bean tên `dataSource` chưa. Có rồi thì trả về bean đó. Chưa có thì gọi `super.dataSource()` để tạo, rồi đăng ký vào container."
3. Instance config mà Spring dùng là instance của class con này. Nên khi `jdbcTemplate()` gọi `dataSource()` (tức `this.dataSource()`), `this` chính là instance class con, lời gọi đi vào method override, và nhận lại singleton có sẵn.

Đây chính là "ngoại lệ" được nhắc ở file AOP (Phần 4 của `02-aop-proxy-transaction.md`): khác với proxy AOP thông thường (ủy quyền cho một target riêng), ở đây CGLIB nâng cấp **chính class config**, nên lời gọi nội bộ vẫn bị chặn.

**Lite mode**: method `@Bean` nằm trong một `@Component` thường, hoặc trong `@Configuration(proxyBeanMethods = false)`, hoặc trong class không có annotation nào. Không có class con CGLIB, nên gọi `dataSource()` là **lời gọi Java thuần, tạo object mới mỗi lần**.

```java
@Configuration(proxyBeanMethods = false) // lite mode
public class LiteConfig {
    @Bean
    public A a() { return new A(); }

    @Bean
    public B b() {
        return new B(a()); // NGUY HIỂM: a() là lời gọi Java thuần, tạo A MỚI, không phải bean singleton
    }

    @Bean
    public C c(A a) {      // ĐÚNG: nhận A từ container qua tham số
        return new C(a);
    }
}
```

**Kết quả** khi kiểm tra: `b` chứa một `A` khác với bean `a` trong container (hai `System.identityHashCode` khác nhau), còn `c` chứa đúng bean `a`. Nếu `A` là một connection pool, bạn vừa tạo ra hai pool mà không hề hay biết.

**Vì sao Spring Boot dùng `proxyBeanMethods = false` cho hầu hết auto-configuration?**
1. Giảm thời gian khởi động và bộ nhớ, vì không phải sinh class CGLIB cho mỗi class config.
2. Thân thiện với GraalVM native image, nơi việc sinh class lúc runtime bị hạn chế.
3. Không cần chặn lời gọi, vì các method `@Bean` của Boot đều nhận dependency qua tham số chứ không gọi lẫn nhau.

Bài học: **luôn nhận dependency qua tham số method `@Bean`**. Khi đó code đúng ở cả hai mode, và bạn có thể dùng `proxyBeanMethods = false` cho nhẹ.

**Hệ quả của CGLIB ở full mode** (vì CGLIB cần kế thừa và override):
- Class `@Configuration` **không được `final`**.
- Method `@Bean` **không được `private` hoặc `final`**.
- Method `@Bean` **`static`** thì không bị chặn (static không override được). Đây lại là điều ta muốn cho `BeanFactoryPostProcessor` (xem Phần 9).

### 3.4. Các thuộc tính của @Bean

```java
@Bean(name = {"mainDs", "primaryDs"}, initMethod = "init", destroyMethod = "close")
@Primary                         // ưu tiên khi có nhiều bean cùng kiểu (Phần 5)
@Scope("prototype")              // scope (Phần 7)
@Lazy                            // không tạo lúc khởi động (Phần 10)
@DependsOn("flywayInitializer")  // ép tạo bean flywayInitializer trước
public MyDataSource dataSource() { ... }
```

- `name`: đặt một hoặc nhiều tên (alias) cho bean thay vì dùng tên method.
- `initMethod` / `destroyMethod`: tên method sẽ được gọi sau khi tạo và trước khi hủy.

> ⚠️ `@Bean` **tự suy luận destroy method**: giá trị mặc định của `destroyMethod` là `(inferred)`, nghĩa là nếu class có method public tên `close()` hoặc `shutdown()`, Spring sẽ tự gọi nó khi context đóng. Thường đây là điều tốt (pool được đóng), nhưng nếu bạn không muốn (ví dụ object dùng chung với nơi khác), hãy tắt bằng `@Bean(destroyMethod = "")`.

**Khi phỏng vấn, trả lời gọn như sau:** *"Có hai cách khai báo bean: gắn stereotype như `@Component`, `@Service` để component scan tìm thấy, hoặc viết method `@Bean` trong class `@Configuration`, dùng cho class bên thứ ba hoặc cần logic khởi tạo. Các stereotype chủ yếu khác về ngữ nghĩa, riêng `@Repository` thêm exception translation sang `DataAccessException`. `@Configuration` ở full mode được CGLIB tạo class con, nên `@Bean` method gọi nhau vẫn nhận singleton; lite mode thì là lời gọi Java thuần, tạo object mới. Vì vậy tôi luôn nhận dependency qua tham số, và Boot dùng `proxyBeanMethods = false` cho auto-config để khởi động nhanh hơn."*

---

## Phần 4: Các kiểu injection: constructor, setter, field

### 4.1. Ba cách để container "đưa" dependency vào

Container có thể đưa dependency vào object qua ba "cửa":

**Cách 1: constructor injection (khuyên dùng).** Dependency là tham số của constructor. Container gọi constructor và truyền bean vào.

```java
@Service
public class OrderService {
    private final OrderRepository repo;
    private final PaymentGateway gateway;

    // Từ Spring 4.3: class chỉ có MỘT constructor thì không cần @Autowired
    public OrderService(OrderRepository repo, PaymentGateway gateway) {
        this.repo = repo;
        this.gateway = gateway;
    }
}
```

**Cách 2: setter injection.** Container tạo object bằng constructor không tham số, rồi gọi setter để đưa dependency vào. Hợp với dependency **tùy chọn**, có giá trị mặc định.

```java
@Service
public class ReportService {
    private Formatter formatter = new DefaultFormatter();   // mặc định

    @Autowired(required = false)          // có bean Formatter thì dùng, không có thì giữ mặc định
    public void setFormatter(Formatter formatter) { this.formatter = formatter; }
}
```

**Cách 3: field injection.** Gắn `@Autowired` thẳng lên field. Container dùng reflection gán giá trị vào field sau khi tạo object. Ngắn gọn nhất, nhưng **không khuyên dùng**.

```java
@Service
public class LegacyService {
    @Autowired
    private OrderRepository repo; // không final được, nhìn từ ngoài không biết class cần gì
}
```

Với Lombok, cách viết constructor injection phổ biến nhất trong dự án thực tế là:

```java
@Service
@RequiredArgsConstructor // Lombok sinh constructor nhận mọi field final
public class OrderService {
    private final OrderRepository repo;
    private final PaymentGateway gateway;
}
```

> 💡 **Liên hệ .NET**: ASP.NET Core DI **chỉ hỗ trợ constructor injection** (không có property injection có sẵn). Nên với dev .NET, constructor injection là thói quen tự nhiên. Từ C# 12, primary constructor (`public class OrderService(IOrderRepository repo)`) gọn tương tự Lombok `@RequiredArgsConstructor`.

### 4.2. Vì sao khuyên constructor injection

Đây là câu hỏi gần như chắc chắn gặp. Đừng chỉ nói "vì Spring khuyên", hãy nêu được lý do cụ thể:

1. **Bất biến (immutability).** Field có thể khai báo `final`. Không ai gán lại được sau khi tạo, và theo Java Memory Model, field `final` được đảm bảo hiển thị đúng cho các thread khác sau khi constructor chạy xong (safe publication). Với singleton được hàng trăm thread dùng chung, đây là điểm cộng thật.

2. **Object không bao giờ ở trạng thái "nửa vời".** Với field injection, có một khoảng thời gian object đã tồn tại nhưng field vẫn là `null` (sau constructor, trước khi inject). Với constructor injection, có object là có đủ dependency.

3. **Dễ test, không cần Spring.** Unit test chỉ cần `new OrderService(mockRepo, mockGateway)`. Với field injection, field là `private` không có setter, test phải dùng reflection (`ReflectionTestUtils.setField`) hoặc dựng cả Spring context.

4. **Lộ "mùi code" (code smell).** Constructor có 8–10 tham số trông rất khó chịu, và đó chính là tín hiệu tốt: class đang làm quá nhiều việc, vi phạm Single Responsibility. Field injection giấu vấn đề này, vì thêm một dòng `@Autowired` không thấy "đau".

5. **Phát hiện circular dependency sớm.** Vòng lặp qua constructor làm ứng dụng fail ngay khi khởi động, thay vì được giải ngầm và để lại thiết kế rối (Phần 6).

6. **Không phụ thuộc container.** Class là POJO thuần, không cần annotation Spring trên field, có thể dùng lại ngoài Spring.

| Lý do | Giải thích ngắn |
|---|---|
| Bất biến | Field có thể `final`, không bị gán lại, publish an toàn giữa các thread |
| Luôn đầy đủ dependency | Không có trạng thái "đã tạo nhưng field còn null" |
| Dễ test | `new OrderService(mockRepo, mockGateway)`, không cần Spring hay reflection |
| Lộ code smell | Constructor quá nhiều tham số là dấu hiệu class làm quá nhiều việc |
| Phát hiện vòng lặp sớm | Vòng lặp constructor làm fail khi khởi động thay vì bị giấu đi |
| Không phụ thuộc container | Class là POJO thuần, không có annotation Spring trên field |

**Khi nào setter injection hợp lý?** Dependency tùy chọn có giá trị mặc định (như `ReportService` ở trên), hoặc cần cấu hình lại sau khi tạo (hiếm).

**Khi nào field injection chấp nhận được?** Trong test class (`@Autowired` trong `@SpringBootTest`), vì ở đó bạn không tự gọi constructor. Thực ra JUnit 5 với Spring cũng hỗ trợ constructor injection cho test class (gắn `@Autowired` lên constructor của test class), nên kể cả trong test cũng có lựa chọn khác.

**Khi phỏng vấn, trả lời gọn như sau:** *"Có ba cách: constructor, setter, field. Tôi dùng constructor injection, thường qua Lombok `@RequiredArgsConstructor`: field là `final` nên bất biến và an toàn khi chia sẻ giữa các thread, object luôn đủ dependency, unit test chỉ cần `new` với mock mà không cần Spring, và constructor quá dài là tín hiệu class vi phạm Single Responsibility. Vòng lặp phụ thuộc cũng lộ ra ngay lúc khởi động. Setter chỉ dùng cho dependency tùy chọn, field injection chỉ chấp nhận trong test."*

---

## Phần 5: @Autowired, @Qualifier, @Primary và nhiều bean cùng type

### 5.1. Bài toán: có hai bean cùng kiểu, inject cái nào?

Bạn có interface `NotificationSender` với hai implementation: `EmailSender` và `SmsSender`, cả hai đều là bean. Giờ một service khai báo `public AlertService(NotificationSender sender)`. Spring phải chọn một trong hai. Nếu không có thông tin gì thêm, nó không biết chọn cái nào và báo lỗi:

```
NoUniqueBeanDefinitionException: No qualifying bean of type 'NotificationSender' available:
expected single matching bean but found 2: email,sms
```

### 5.2. Spring chọn bean từng bước như thế nào

Khi cần inject một dependency kiểu `T`, Spring đi qua các bước sau:

1. **Tìm mọi bean gán được cho kiểu `T`.** Spring xét cả generic: `Repository<User>` và `Repository<Order>` được coi là hai kiểu khác nhau, nên inject `Repository<User>` không bị nhầm sang `Repository<Order>`.
2. **Nếu đúng một bean**: dùng luôn.
3. **Nếu injection point có `@Qualifier`**: chỉ giữ lại các bean khớp qualifier đó.
4. **Nếu vẫn còn nhiều**: chọn bean có `@Primary`.
5. **Nếu không có primary**: so khớp **tên bean** với **tên tham số hoặc tên field**. Ví dụ tham số tên `sms` sẽ khớp bean tên `sms`.
6. **Nếu tên không khớp bean nào**: chọn bean có `@Priority` (của `jakarta.annotation`) cao nhất.
7. **Không quyết định được**: ném `NoUniqueBeanDefinitionException`. **Không có bean nào**: ném `NoSuchBeanDefinitionException`, trừ khi dependency được đánh dấu tùy chọn (`required = false`, `Optional<T>`, `ObjectProvider<T>`, `@Nullable`).

> ⚠️ **Thứ tự bước 5 và 6 phụ thuộc phiên bản.** Từ **Spring 6.2** (Boot 3.4+), so tên được xét **trước** `@Priority`; mã nguồn `DefaultListableBeanFactory.determineAutowireCandidate` ghi rõ: primary → khớp tên → priority. Ở Spring 6.1 trở về trước thì ngược lại: `@Priority` được xét trước tên.

> ⚠️ Bước so tên cần tên tham số có trong bytecode, tức code phải được compile với cờ `-parameters`. Spring Boot cấu hình sẵn cờ này qua plugin Maven/Gradle. Từ **Spring 6.1**, Spring đã bỏ cách dự phòng là đọc tên tham số từ debug info (`LocalVariableTableParameterNameDiscoverer`), nên nếu bạn build không qua cấu hình của Boot mà thiếu `-parameters` thì bước này sẽ không hoạt động.

**Ví dụ:**

```java
public interface NotificationSender { void send(String msg); }

@Component("email")
@Primary // mặc định dùng email khi không chỉ rõ
public class EmailSender implements NotificationSender { ... }

@Component("sms")
public class SmsSender implements NotificationSender { ... }

@Service
public class AlertService {
    private final NotificationSender defaultSender;
    private final NotificationSender smsSender;

    public AlertService(NotificationSender defaultSender,                 // nhận email (@Primary)
                        @Qualifier("sms") NotificationSender smsSender) { // nhận sms
        this.defaultSender = defaultSender;
        this.smsSender = smsSender;
    }
}
```

Giải thích: tham số đầu không có qualifier, có hai ứng viên, bước 4 chọn `email` vì nó là `@Primary`. Tham số thứ hai có `@Qualifier("sms")`, bước 3 lọc chỉ còn `sms`.

> ⚠️ **`@Qualifier` thắng `@Primary`.** Khi injection point đã có qualifier, `@Primary` bị bỏ qua. Hiểu đơn giản: `@Primary` là "mặc định khi không ai nói gì", còn `@Qualifier` là "người dùng đã nói rõ muốn cái nào".

**Qualifier tự định nghĩa** (an toàn kiểu hơn chuỗi, gõ sai tên thì compiler báo lỗi):

```java
@Qualifier
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.FIELD, ElementType.PARAMETER, ElementType.TYPE, ElementType.METHOD})
public @interface Sms {}

@Component @Sms
public class SmsSender implements NotificationSender { ... }

// Dùng: public AlertService(@Sms NotificationSender sender)
```

### 5.3. Inject tất cả bean cùng kiểu: List, Map, Set

Đôi khi bạn không muốn chọn một, mà muốn **tất cả**. Đây là nền tảng của pattern **Strategy**, rất hay gặp trong phỏng vấn.

**Tình huống:** hệ thống hỗ trợ nhiều phương thức thanh toán (thẻ, MoMo, VNPay). Bạn muốn thêm phương thức mới mà không phải sửa `PaymentService`.

```java
public interface PaymentProcessor {
    String method();             // "CARD", "MOMO", "VNPAY"
    void pay(BigDecimal amount);
}

@Component class CardProcessor  implements PaymentProcessor { public String method() { return "CARD"; } ... }
@Component class MomoProcessor  implements PaymentProcessor { public String method() { return "MOMO"; } ... }

@Service
public class PaymentService {
    private final Map<String, PaymentProcessor> byMethod;

    // Spring inject TẤT CẢ bean kiểu PaymentProcessor vào list
    public PaymentService(List<PaymentProcessor> processors) {
        this.byMethod = processors.stream()
            .collect(Collectors.toUnmodifiableMap(PaymentProcessor::method, p -> p));
            // toUnmodifiableMap ném lỗi nếu hai processor trùng method: fail-fast lúc khởi động
    }

    public void pay(String method, BigDecimal amount) {
        var p = byMethod.get(method);
        if (p == null) throw new IllegalArgumentException("Unsupported: " + method);
        p.pay(amount);
    }
}
```

Giải thích: thêm VNPay chỉ cần viết thêm một class `VnpayProcessor` có `@Component`. `PaymentService` không đổi một dòng nào. Đây là nguyên lý Open/Closed (mở để mở rộng, đóng để sửa đổi).

Chi tiết cần biết:
- **`List<T>`**: thứ tự theo `@Order` / `Ordered` / `@Priority`; không có thì theo thứ tự đăng ký bean.
- **`Map<String, T>`**: key là **tên bean**.
- **Không có bean nào**: inject `List<T>` bắt buộc sẽ lỗi. Dùng `ObjectProvider<T>`, `Optional<List<T>>`, hoặc `@Autowired(required = false)` nếu danh sách có thể rỗng.
- `@Order` chỉ ảnh hưởng **thứ tự trong collection**, **không** ảnh hưởng thứ tự tạo bean.

### 5.4. Dependency tùy chọn: Optional và ObjectProvider

```java
public MyService(Optional<MetricsClient> metrics,             // có thể không có bean này
                 ObjectProvider<AuditClient> auditProvider) { // lấy lười, linh hoạt
    this.metrics = metrics;
    this.audit = auditProvider.getIfAvailable(NoopAuditClient::new); // không có thì dùng bản "không làm gì"
}
```

**`ObjectProvider<T>`** (mở rộng `ObjectFactory<T>`) là một "người giữ chỗ" cho phép bạn lấy bean **khi cần**, thay vì nhận ngay lúc khởi tạo. Các method:
- `getObject()`: lấy bean, không có thì lỗi.
- `getIfAvailable()`: có thì trả, không có thì `null` (hoặc dùng supplier mặc định).
- `getIfUnique()`: chỉ trả khi có đúng một ứng viên (hoặc có primary).
- `stream()`, `orderedStream()`: duyệt mọi bean cùng kiểu.

`ObjectProvider` còn dùng để lấy **prototype bean mới mỗi lần** (Phần 7) và để phá circular dependency (Phần 6).

### 5.5. @Resource và @Inject

Ngoài `@Autowired` của Spring, còn hai annotation chuẩn Java mà Spring cũng hiểu:
- **`@Inject`** (`jakarta.inject`, chuẩn JSR-330): tương đương `@Autowired`, nhưng không có thuộc tính `required`.
- **`@Resource`** (`jakarta.annotation`): chọn bean **theo tên trước**, rồi mới theo kiểu. Ngược với `@Autowired` (kiểu trước, tên là bước cuối).

**Khi phỏng vấn, trả lời gọn như sau:** *"`@Autowired` tìm bean theo kiểu trước. Nếu có nhiều ứng viên, nó lọc theo `@Qualifier` nếu có, rồi chọn `@Primary`, rồi so tên bean với tên tham số, rồi `@Priority` (thứ tự này là của Spring 6.2; bản cũ hơn xét `@Priority` trước tên); không quyết định được thì ném `NoUniqueBeanDefinitionException`. `@Qualifier` luôn thắng `@Primary`. Khi cần tất cả implementation, tôi inject `List<T>` hoặc `Map<String, T>` để làm Strategy, thêm implementation mới chỉ cần thêm một `@Component`. Dependency tùy chọn thì dùng `Optional` hoặc `ObjectProvider`."*

---

## Phần 6: Circular dependency

### 6.1. Bài toán: A cần B, B cần A

```java
@Service
public class A {
    public A(B b) { }
}
@Service
public class B {
    public B(A a) { }
}
```

Khi khởi động, ứng dụng chết với:

```
BeanCurrentlyInCreationException: Error creating bean with name 'a':
Requested bean is currently in creation: Is there an unresolvable circular reference?
```

Đi từng bước để thấy vì sao **không thể** giải với constructor injection:

1. Spring bắt đầu tạo A. Để gọi `new A(b)`, nó cần B trước.
2. Spring chuyển sang tạo B. Để gọi `new B(a)`, nó cần A.
3. Nhưng A chưa tồn tại, vì constructor của A còn chưa được gọi (đang chờ B). Spring thấy A "đang trong quá trình tạo" và dừng lại.

Không có thứ tự nào giải được: muốn có A phải có B trước, muốn có B phải có A trước. Giống bài toán con gà và quả trứng. (Ngoại lệ: dùng `@Lazy` để chèn một proxy, xem 6.4.)

### 6.2. Với field/setter injection: three-level cache

Với field hoặc setter injection, tình huống khác: Spring có thể **tạo object trước** (gọi constructor không tham số), **inject sau**. Điều này mở ra cơ hội: đưa cho B một tham chiếu tới A "chưa hoàn chỉnh" (đã có object nhưng chưa inject xong). Đó là cơ chế **three-level cache** trong `DefaultSingletonBeanRegistry`.

Ba tầng cache:
- **Tầng 1, `singletonObjects`**: bean đã hoàn chỉnh, sẵn sàng dùng.
- **Tầng 2, `earlySingletonObjects`**: **early reference** (tham chiếu sớm), tức bean đã được tạo bằng constructor nhưng chưa inject xong.
- **Tầng 3, `singletonFactories`**: các `ObjectFactory` có khả năng **tạo ra** early reference khi cần. Factory này gọi `getEarlyBeanReference`, và đây là chỗ để AOP **tạo proxy sớm** nếu bean cần proxy.

**Diễn biến từng bước** khi A và B phụ thuộc nhau qua field:

1. Spring tạo A bằng constructor. A đã tồn tại nhưng field `b` còn `null`. Spring đăng ký một factory của A vào **tầng 3**.
2. Spring inject field cho A, thấy cần B. B chưa có, bắt đầu tạo B.
3. Tạo B bằng constructor, rồi inject field cho B, thấy cần A.
4. Spring tìm A: tầng 1 chưa có (A chưa hoàn chỉnh), tầng 2 chưa có, **tầng 3 có factory của A**. Gọi factory, nhận được early reference của A. Nếu A cần proxy (ví dụ có `@Transactional`), proxy được tạo **sớm** ngay tại đây. Kết quả được chuyển lên **tầng 2**, factory bị xóa khỏi tầng 3.
5. B nhận early reference của A, hoàn tất mọi bước khởi tạo, vào **tầng 1**.
6. Quay lại A: nhận B, hoàn tất khởi tạo, vào **tầng 1**.

**Vì sao cần tầng 3, sao không chỉ hai tầng?** Để **trì hoãn việc tạo proxy AOP**. Bình thường proxy được tạo ở cuối lifecycle (`postProcessAfterInitialization`, Phần 8). Nếu chỉ có hai tầng, Spring phải đặt sẵn early reference vào tầng 2 cho *mọi* bean, tức là phải tạo proxy sớm cho mọi bean "phòng khi" có vòng lặp. Với tầng 3, Spring chỉ cất một factory (rẻ), và **chỉ khi thực sự có vòng lặp** mới gọi factory để tạo proxy sớm. Factory này cũng đảm bảo B nhận đúng **proxy** của A chứ không phải object gốc, nếu không B sẽ gọi A mà không có transaction.

| Tầng | Tên field | Chứa gì |
|---|---|---|
| 1 | `singletonObjects` | Bean đã hoàn chỉnh |
| 2 | `earlySingletonObjects` | Bean đã tạo nhưng chưa inject xong (early reference) |
| 3 | `singletonFactories` | `ObjectFactory` có thể tạo early reference, kể cả proxy AOP sớm, chỉ khi cần |

### 6.3. Spring Boot 2.6+ cấm vòng lặp mặc định

Từ **Spring Boot 2.6**, `spring.main.allow-circular-references` mặc định là `false`. Nghĩa là **kể cả vòng lặp qua field/setter** cũng làm ứng dụng không khởi động được, với thông báo:

```
The dependencies of some of the beans in the application context form a cycle:
┌─────┐
|  a (field private B A.b)
↑     ↓
|  b (field private A B.a)
└─────┘
Action: Relying upon circular references is discouraged and they are prohibited by default.
```

Lý do: vòng lặp phụ thuộc gần như luôn là dấu hiệu thiết kế có vấn đề, và việc Spring âm thầm giải nó bằng three-level cache khiến vấn đề bị giấu. Có thể bật lại bằng `spring.main.allow-circular-references=true`, nhưng **không khuyên**.

### 6.4. Cách xử lý đúng, theo thứ tự ưu tiên

1. **Thiết kế lại.** Vòng lặp thường báo hiệu trách nhiệm bị chia sai. Ví dụ `OrderService` gọi `CustomerService` để lấy hạng khách, còn `CustomerService` gọi `OrderService` để đếm số đơn. Phần dùng chung (thống kê đơn của khách) nên được tách ra một service thứ ba C, cả A và B cùng phụ thuộc C, không ai phụ thuộc ai.
2. **Dùng event.** A publish event, B lắng nghe. A không cần biết B tồn tại, nên phá được phụ thuộc trực tiếp (Phần 11).
3. **`@Lazy` tại injection point.** Spring inject một **proxy lười** thay vì bean thật. Proxy được tạo ngay mà không cần B tồn tại; bean B thật chỉ được tra ra khi bạn gọi method trên proxy lần đầu.
   ```java
   public A(@Lazy B b) { this.b = b; } // b là proxy CGLIB, B thật được lấy khi gọi b.xxx() lần đầu
   ```
4. **`ObjectProvider<B>`**: không lấy B lúc khởi tạo, mà gọi `provider.getObject()` khi cần.
5. Setter injection kèm bật `allow-circular-references`: giải pháp cuối cùng.

**Khi phỏng vấn, trả lời gọn như sau:** *"Với constructor injection, vòng lặp không giải được vì không thể tạo A khi chưa có B và ngược lại, Spring ném `BeanCurrentlyInCreationException`. Với field hoặc setter, Spring giải bằng three-level cache: tạo object trước, cất một factory ở tầng 3, khi có vòng lặp thì lấy early reference, và tầng 3 tồn tại để chỉ tạo proxy AOP sớm khi thật sự cần. Từ Boot 2.6, vòng lặp bị cấm mặc định. Tôi ưu tiên thiết kế lại bằng cách tách service chung hoặc dùng event; tạm thời có thể dùng `@Lazy` hoặc `ObjectProvider`."*

---

## Phần 7: Bean scope

### 7.1. Scope là gì

**Scope** (phạm vi) quyết định **container tạo bao nhiêu instance của một bean, và mỗi instance sống bao lâu**. Đi từng loại:

- **`singleton`** (mặc định): **một instance cho mỗi container**. Mọi chỗ inject đều nhận cùng một object. Chú ý: khác với Singleton pattern của GoF (một instance cho mỗi ClassLoader). Spring singleton là "một instance mỗi bean definition trong một container": bạn hoàn toàn có thể có hai bean singleton cùng class với hai tên khác nhau, hoặc hai container mỗi cái một instance.
- **`prototype`**: **tạo instance mới mỗi lần được lấy** (mỗi lần `getBean` hoặc mỗi lần được inject). Container tạo xong là "giao" cho bạn, **không quản lý việc hủy**.
- **`request`**: một instance cho mỗi HTTP request. Chỉ có trong web context.
- **`session`**: một instance cho mỗi HTTP session.
- **`application`**: một instance cho mỗi `ServletContext`.
- **`websocket`**: một instance cho mỗi WebSocket session.

```java
@Component
@Scope(ConfigurableBeanFactory.SCOPE_PROTOTYPE)
public class ShoppingCart { ... }

@Component
@RequestScope // tương đương @Scope(value = "request", proxyMode = ScopedProxyMode.TARGET_CLASS)
public class RequestContext {
    private String correlationId;
    // getter/setter
}
```

| Scope | Số instance và vòng đời | Ghi chú |
|---|---|---|
| `singleton` (mặc định) | Một instance cho **mỗi container** | Khác Singleton pattern GoF (một instance mỗi ClassLoader) |
| `prototype` | Instance mới **mỗi lần được lấy** (`getBean` hoặc inject) | Container không gọi destroy |
| `request` | Một instance mỗi HTTP request | Chỉ có trong web-aware context |
| `session` | Một instance mỗi HTTP session | |
| `application` | Một instance mỗi `ServletContext` | |
| `websocket` | Một instance mỗi WebSocket session | |

> 💡 **Liên hệ .NET**: singleton tương ứng `AddSingleton`, prototype gần với `AddTransient`, request gần với `AddScoped`. Nhưng có hai khác biệt quan trọng: .NET dispose các Transient `IDisposable` khi scope kết thúc, còn Spring **không** hủy prototype; và **Spring mặc định là singleton**, trong khi dev .NET quen dùng `AddScoped` cho service nghiệp vụ. Xem "Góc nhìn từ .NET".

### 7.2. Singleton bean phải stateless

**Bài toán.** Singleton được **dùng chung bởi mọi thread** đang xử lý request. Nếu bean có field thay đổi được (mutable state), các request sẽ ghi đè lên nhau. Đây là lỗi production kinh điển:

```java
@Service
public class PriceService {
    private BigDecimal discount; // BUG: state dùng chung giữa các request

    public BigDecimal calc(Order o) {
        discount = lookupDiscount(o.customer()); // request A ghi
        // ... request B ghi đè ở đây ...
        return o.total().subtract(discount);     // request A đọc giá trị của B
    }
}
```

**Diễn biến từng bước** với hai request chạy song song:

1. Thread của request A (khách VIP, giảm 20%) gán `discount = 20`.
2. Ngay sau đó, thread của request B (khách thường, giảm 0) gán `discount = 0`. Cùng một field, vì chỉ có một instance `PriceService`.
3. Thread A đọc `discount` để trừ, nhận được **0**. Khách VIP bị tính giá đầy đủ.

Lỗi này không bao giờ xuất hiện khi test một mình, chỉ xảy ra dưới tải, và kết quả sai một cách ngẫu nhiên.

**Cách sửa:**
- Dùng **biến cục bộ** trong method (mỗi lời gọi có stack riêng). Đây là cách đúng trong 99% trường hợp: `BigDecimal discount = lookupDiscount(...)`.
- Giữ state **bất biến** (chỉ có field `final` được gán lúc khởi tạo).
- `ThreadLocal`, nhưng cẩn thận rò rỉ: thread trong pool được tái sử dụng, quên `remove()` thì request sau thấy dữ liệu của request trước.
- Dùng scope phù hợp (request scope) nếu thật sự cần state theo request.

> 💡 **Hình dung đời thường**: singleton bean giống **một tấm bảng trắng treo giữa phòng làm việc chung**. Nếu mỗi người viết số liệu tạm của mình lên đó, người sau sẽ xóa số của người trước. Mỗi người nên dùng giấy nháp riêng của mình (biến cục bộ).

### 7.3. Inject prototype vào singleton: "prototype" mà chỉ có một instance

**Bài toán.** `ShoppingCart` là prototype (mỗi lần lấy là một giỏ hàng mới). Bạn inject nó vào `CheckoutService` (singleton):

```java
@Service
public class CheckoutService {
    private final ShoppingCart cart; // prototype nhưng chỉ inject 1 lần -> dùng chung!
    public CheckoutService(ShoppingCart cart) { this.cart = cart; }
}
```

**Vì sao sai:** singleton chỉ được tạo **một lần**, nên constructor chỉ chạy một lần, nên dependency prototype cũng chỉ được inject **một lần**. "Prototype" chỉ có nghĩa là "mỗi lần *lấy* thì tạo mới", nhưng ở đây chỉ lấy đúng một lần. Kết quả: mọi khách hàng dùng chung một giỏ hàng.

**Cách 1: `ObjectProvider` (khuyên dùng).** Không inject giỏ hàng, mà inject "cách để lấy giỏ hàng". Mỗi lần gọi `getObject()` là một lần "lấy", nên được instance mới.

```java
@Service
public class CheckoutService {
    private final ObjectProvider<ShoppingCart> cartProvider;

    public CheckoutService(ObjectProvider<ShoppingCart> cartProvider) {
        this.cartProvider = cartProvider;
    }

    public void checkout() {
        ShoppingCart cart = cartProvider.getObject(); // instance MỚI mỗi lần gọi
    }
}
```

Tương tự có `jakarta.inject.Provider<T>` (chuẩn JSR-330).

**Cách 2: `@Lookup` method injection.** Khai báo một method trả về `ShoppingCart`, gắn `@Lookup`. Spring dùng CGLIB tạo class con, override method này để mỗi lần gọi là một lần `getBean`.

```java
@Service
public abstract class CheckoutService {
    public void checkout() {
        ShoppingCart cart = createCart(); // Spring override method này bằng CGLIB
    }

    @Lookup
    protected abstract ShoppingCart createCart();
}
```

Hạn chế: dựa vào CGLIB subclass, nên **không áp dụng cho bean tạo bằng method `@Bean`** (vì khi đó chính bạn gọi `new`, container không kiểm soát được việc tạo class con).

**Cách 3: scoped proxy.**

```java
@Component
@Scope(value = "prototype", proxyMode = ScopedProxyMode.TARGET_CLASS)
public class ShoppingCart { ... }
```

Singleton nhận một **proxy** thay vì giỏ hàng thật. **Mỗi lần gọi method** trên proxy, proxy lấy bean target từ container. Với prototype, điều đó nghĩa là **mỗi lần gọi method lại là một instance mới**:

```java
cart.add(item);          // gọi trên giỏ hàng #1
cart.total();            // gọi trên giỏ hàng #2, rỗng! trả về 0
```

Nên scoped proxy **thường sai với prototype**. Nó hợp với `request`/`session` scope: trong cùng một request, proxy luôn trỏ tới cùng một instance, nên `add` rồi `total` cho kết quả đúng. Đây chính là cách `@RequestScope` hoạt động.

**Cách 4 (không khuyên):** implement `ApplicationContextAware` rồi gọi `context.getBean()` khi cần. Đây là service locator, khó test và gắn chặt vào Spring.

### 7.4. Vì sao request-scope bean inject được vào singleton

Controller là singleton, sống suốt đời ứng dụng. `RequestContext` là request scope, mỗi request một cái. Làm sao inject cái sống ngắn vào cái sống dài?

Câu trả lời là **scoped proxy**. Từng bước:

1. Lúc khởi động, controller được inject một **proxy** của `RequestContext`, không phải instance thật (lúc đó chưa có request nào).
2. Khi request đến, Spring gắn thông tin request vào `RequestContextHolder`, một biến **ThreadLocal** của thread đang xử lý request.
3. Mỗi lần controller gọi method trên proxy, proxy đọc `RequestContextHolder` để biết "request hiện tại là request nào", lấy (hoặc tạo) instance `RequestContext` của đúng request đó, rồi chuyển lời gọi sang.
4. Request kết thúc, instance bị hủy.

> ⚠️ Vì dựa vào ThreadLocal, gọi proxy từ **thread khác** (ví dụ trong `@Async`, `CompletableFuture`) sẽ lỗi `IllegalStateException: No thread-bound request found` (hoặc thông báo "Scope 'request' is not active for the current thread"), vì thread đó không có request nào được gắn.

> 💡 **Liên hệ .NET**: inject service Scoped vào Singleton trong .NET được gọi là **captive dependency**, và .NET **báo lỗi** khi bật `ValidateScopes` (mặc định bật ở môi trường Development). Spring thì giải bằng scoped proxy, nên cho phép.

**Khi phỏng vấn, trả lời gọn như sau:** *"Scope mặc định là singleton, một instance mỗi container, nên bean phải stateless vì mọi thread dùng chung; tôi giữ state trong biến cục bộ. Prototype tạo mới mỗi lần lấy và container không gọi destroy. Inject prototype vào singleton thì chỉ inject một lần nên thực chất dùng chung; tôi giải bằng `ObjectProvider.getObject()`, hoặc `@Lookup`. Scoped proxy thì lấy target mới mỗi lần gọi method, nên hợp với request và session scope hơn là prototype; đó là cách request-scope bean được inject vào singleton, dựa trên ThreadLocal nên không dùng được ở thread khác."*

---

## Phần 8: Bean lifecycle chi tiết

### 8.1. Vì sao phải biết lifecycle?

Nhiều câu hỏi phỏng vấn nghe như rời rạc nhưng đều có chung một gốc là lifecycle:
- "Sao trong constructor field `@Autowired` lại `null`?"
- "Sao gọi method `@Transactional` trong `@PostConstruct` không có transaction?"
- "Proxy AOP được tạo lúc nào?"
- "`@PostConstruct` và `afterPropertiesSet` cái nào chạy trước?"

Trả lời được hết nếu bạn nắm được bean đi qua những bước nào, theo thứ tự nào.

### 8.2. Sơ đồ tổng thể

```
 ApplicationContext.refresh()
   │
   ├─ 1. Load BeanDefinition (scan, @Configuration, auto-config)
   ├─ 2. BeanFactoryPostProcessor (sửa BeanDefinition, resolve ${...})
   ├─ 3. Đăng ký BeanPostProcessor
   └─ 4. Khởi tạo singleton non-lazy, với MỖI bean:
        │
        ├─ (a) InstantiationAwareBeanPostProcessor.postProcessBeforeInstantiation
        ├─ (b) Instantiate: gọi constructor (constructor injection xảy ra ở đây)
        ├─ (c) MergedBeanDefinitionPostProcessor (thu thập metadata @Autowired, @PostConstruct)
        ├─ (d) Populate properties: field/setter injection (@Autowired, @Value)
        ├─ (e) Aware callbacks:
        │        BeanNameAware.setBeanName
        │        BeanClassLoaderAware.setBeanClassLoader
        │        BeanFactoryAware.setBeanFactory
        │      (qua ApplicationContextAwareProcessor - thực chất là một BPP before-init:)
        │        EnvironmentAware, ResourceLoaderAware, ApplicationEventPublisherAware,
        │        MessageSourceAware, ApplicationContextAware
        ├─ (f) BeanPostProcessor.postProcessBeforeInitialization
        │        (CommonAnnotationBeanPostProcessor gọi @PostConstruct ở bước này)
        ├─ (g) Init callbacks theo thứ tự:
        │        1. @PostConstruct
        │        2. InitializingBean.afterPropertiesSet()
        │        3. init-method tùy chỉnh (@Bean(initMethod=...))
        ├─ (h) BeanPostProcessor.postProcessAfterInitialization
        │        <-- AOP PROXY ĐƯỢC TẠO Ở ĐÂY (AbstractAutoProxyCreator)
        │            @Transactional, @Async, @Cacheable, aspect tùy chỉnh
        └─ (i) Bean sẵn sàng, vào singleton cache
   5. SmartInitializingSingleton.afterSingletonsInstantiated (sau khi TẤT CẢ singleton xong)
   6. Lifecycle/SmartLifecycle.start(); publish ContextRefreshedEvent
       (Boot: tiếp theo ApplicationStartedEvent, ApplicationRunner/CommandLineRunner, ApplicationReadyEvent)

 ApplicationContext.close()
   ├─ publish ContextClosedEvent, SmartLifecycle.stop()
   └─ Destroy singleton (ngược thứ tự phụ thuộc):
        1. @PreDestroy
        2. DisposableBean.destroy()
        3. destroy-method tùy chỉnh (hoặc inferred close()/shutdown())
```

### 8.3. Giải thích từng bước

**Giai đoạn chuẩn bị (bước 1–3, chạy một lần cho cả container):**

1. **Nạp `BeanDefinition`** từ component scan, class `@Configuration`, auto-configuration. Chưa có bean nào được tạo.
2. **Chạy các `BeanFactoryPostProcessor`**: chúng sửa bản thiết kế, ví dụ thay `${db.url}` bằng giá trị thật (Phần 9).
3. **Đăng ký các `BeanPostProcessor`**: những "trạm kiểm tra" mà mọi bean sẽ đi qua ở bước 4.

**Giai đoạn tạo từng bean (bước 4, lặp cho mỗi singleton không lazy):**

- **(a)** Trước khi tạo, `InstantiationAwareBeanPostProcessor` có cơ hội trả về một object thay thế (hiếm dùng).
- **(b) Instantiate**: gọi constructor. **Constructor injection xảy ra ở đây**, vì dependency là tham số constructor.
- **(c)** `MergedBeanDefinitionPostProcessor` quét class để ghi nhớ field nào có `@Autowired`, method nào có `@PostConstruct`, chuẩn bị cho các bước sau.
- **(d) Populate**: **field và setter injection xảy ra ở đây**, cùng với `@Value`. Đây là lý do trong constructor, field `@Autowired` vẫn là `null`: bước (d) chưa chạy.
- **(e) Aware callbacks**: nếu bean implement các interface `...Aware`, Spring gọi setter tương ứng để "báo" cho bean biết về môi trường: tên bean của nó (`BeanNameAware`), ClassLoader, `BeanFactory`. Nhóm thứ hai (`EnvironmentAware`, `ApplicationContextAware`...) thực chất được gọi bởi `ApplicationContextAwareProcessor`, một BeanPostProcessor chạy ở đầu bước (f).
- **(f) `postProcessBeforeInitialization`**: mọi BeanPostProcessor được gọi. Trong đó `CommonAnnotationBeanPostProcessor` gọi method `@PostConstruct` của bạn.
- **(g) Init callbacks**, theo đúng thứ tự: `@PostConstruct`, rồi `InitializingBean.afterPropertiesSet()`, rồi init-method khai báo trong `@Bean(initMethod = ...)`. Lúc này mọi dependency đã sẵn sàng.
- **(h) `postProcessAfterInitialization`**: **proxy AOP được tạo ở đây**, bởi `AbstractAutoProxyCreator` (cụ thể là `AnnotationAwareAspectJAutoProxyCreator`). Nếu bean có `@Transactional`, `@Async`, `@Cacheable`, hay bị aspect chọn trúng, BPP này trả về **proxy** thay vì object gốc. Từ đây, container giữ và inject **proxy**.
- **(i)** Bean (hoặc proxy của nó) vào singleton cache, sẵn sàng.

**Sau khi mọi singleton đã xong (bước 5–6):**

5. `SmartInitializingSingleton.afterSingletonsInstantiated()`: callback chạy khi **tất cả** singleton đã tạo xong. Chỗ tốt để làm việc cần mọi bean đã sẵn sàng.
6. Các bean `Lifecycle`/`SmartLifecycle` được `start()` (ví dụ web server, Kafka listener container), rồi `ContextRefreshedEvent` được publish. Với Spring Boot, tiếp theo là `ApplicationStartedEvent`, các `ApplicationRunner`/`CommandLineRunner`, rồi `ApplicationReadyEvent`.

**Khi đóng context:** publish `ContextClosedEvent`, dừng các `SmartLifecycle`, rồi hủy singleton theo **thứ tự ngược với phụ thuộc** (bean phụ thuộc người khác bị hủy trước, để lúc hủy nó vẫn dùng được dependency). Thứ tự callback hủy: `@PreDestroy`, rồi `DisposableBean.destroy()`, rồi destroy-method (hoặc `close()`/`shutdown()` được suy luận).

> 💡 **Hình dung đời thường**: giống quy trình nhận một nhân viên mới. (b) ký hợp đồng (constructor), (d) cấp máy tính, thẻ ra vào (inject), (e) cho biết tên phòng ban, sếp là ai (Aware), (g) buổi định hướng (init), (h) giao cho một trợ lý đi kèm để lọc cuộc gọi (proxy), (i) chính thức làm việc. Khi nghỉ việc thì làm thủ tục bàn giao (destroy) theo thứ tự ngược lại.

### 8.4. Ví dụ quan sát lifecycle

```java
@Component
public class LifecycleDemo implements BeanNameAware, InitializingBean, DisposableBean {

    private final Dep dep;

    public LifecycleDemo(Dep dep) {
        this.dep = dep;
        System.out.println("1. Constructor");
    }

    @Autowired
    public void setOther(OtherDep other) { System.out.println("2. Setter injection"); }

    @Override
    public void setBeanName(String name) { System.out.println("3. BeanNameAware: " + name); }

    @PostConstruct
    public void postConstruct() { System.out.println("4. @PostConstruct"); }

    @Override
    public void afterPropertiesSet() { System.out.println("5. afterPropertiesSet"); }

    @PreDestroy
    public void preDestroy() { System.out.println("6. @PreDestroy"); }

    @Override
    public void destroy() { System.out.println("7. DisposableBean.destroy"); }
}
```

**Kết quả chạy** (khởi động rồi tắt ứng dụng):

```
1. Constructor
2. Setter injection
3. BeanNameAware: lifecycleDemo
4. @PostConstruct
5. afterPropertiesSet
... ứng dụng chạy ...
6. @PreDestroy
7. DisposableBean.destroy
```

Giải thích: thứ tự in ra khớp đúng sơ đồ: constructor ở (b), setter ở (d), Aware ở (e), `@PostConstruct` ở (f)/(g), `afterPropertiesSet` ở (g). Tên bean mặc định là tên class viết thường chữ đầu (`lifecycleDemo`). Nếu thêm `@Scope("prototype")` và lấy bean bằng `getBean`, bạn sẽ thấy dòng 1–5 nhưng **không bao giờ thấy dòng 6–7**.

### 8.5. Những điểm hay bị hỏi

**"`@PostConstruct` để làm gì, sao không làm luôn trong constructor?"** Trong constructor, field/setter injection chưa xảy ra (bước d chưa chạy) và proxy chưa có. `@PostConstruct` chạy khi mọi dependency đã được inject. Với constructor injection thì dependency đã có ngay trong constructor, nhưng `@PostConstruct` vẫn hữu ích để tách logic khởi tạo (nạp cache, kiểm tra cấu hình) ra khỏi việc gán field.

**"Gọi method `@Transactional` trong `@PostConstruct` có transaction không?"** **Không đáng tin**. `@PostConstruct` chạy ở bước (f)/(g), **trước khi** proxy được tạo ở bước (h). Bên trong `@PostConstruct`, `this` là object gốc, gọi `this.someTxMethod()` là self-invocation, không qua proxy. Muốn chạy logic cần transaction lúc khởi động, hãy dùng `ApplicationRunner`, `@EventListener(ApplicationReadyEvent.class)`, `SmartInitializingSingleton`, hoặc `TransactionTemplate` ngay trong `@PostConstruct`.

**"Sao không tìm thấy `javax.annotation.PostConstruct`?"** Package `javax.annotation` đã bị **gỡ khỏi JDK từ Java 11** (JEP 320). Spring Boot 3 dùng `jakarta.annotation.PostConstruct`, có sẵn qua dependency `jakarta.annotation-api`.

**Prototype bean**: container chạy lifecycle tới hết bước init, rồi giao bean cho bạn và **không gọi destroy callback**. Người dùng bean tự chịu trách nhiệm giải phóng tài nguyên.

**"`getBean` trả về cái gì?"** Trả về **proxy** (nếu bean có proxy), không phải object gốc. Vì vậy `bean.getClass()` thường in ra `OrderService$$SpringCGLIB$$0` (Spring 6) hoặc `OrderService$$EnhancerBySpringCGLIB$$...` (Spring 5).

**Khi phỏng vấn, trả lời gọn như sau:** *"Container nạp BeanDefinition, chạy BeanFactoryPostProcessor, đăng ký BeanPostProcessor, rồi với mỗi bean: gọi constructor, inject field và setter, gọi các Aware callback, chạy `postProcessBeforeInitialization` trong đó có `@PostConstruct`, rồi `afterPropertiesSet` và init-method, cuối cùng `postProcessAfterInitialization`, nơi proxy AOP được tạo. Khi đóng thì `@PreDestroy`, `destroy()`, destroy-method; prototype không được gọi destroy. Vì proxy tạo sau `@PostConstruct`, gọi method `@Transactional` trong `@PostConstruct` không có transaction; tôi dùng `ApplicationRunner` hoặc `ApplicationReadyEvent` thay thế."*

---

## Phần 9: BeanPostProcessor vs BeanFactoryPostProcessor

### 9.1. Hai "điểm móc" để mở rộng container

Spring cho bạn hai điểm móc (extension point) chính để can thiệp vào container, ở hai thời điểm khác nhau:

- **`BeanFactoryPostProcessor` (BFPP)**: can thiệp vào **bản thiết kế** (`BeanDefinition`), chạy **sau khi** nạp mọi definition và **trước khi** tạo bất kỳ bean thường nào. Nó sửa "bản vẽ", chưa có "ngôi nhà" nào.
- **`BeanPostProcessor` (BPP)**: can thiệp vào **từng bean instance**, chạy **quanh bước khởi tạo** của mỗi bean (bước f và h trong Phần 8). Nó có thể sửa object, hoặc **trả về một object khác thay thế**, thường là proxy.

Phần lớn "phép màu" của Spring thực chất là các BFPP và BPP có sẵn:

**Ví dụ BFPP:**
- `PropertySourcesPlaceholderConfigurer`: thay các placeholder `${...}` trong definition bằng giá trị thật từ `Environment`.
- `ConfigurationClassPostProcessor`: xử lý `@Configuration`, `@ComponentScan`, `@Import`, `@Bean`, tức là tạo ra phần lớn BeanDefinition của bạn. Nó là một **`BeanDefinitionRegistryPostProcessor`**, biến thể của BFPP có thể **đăng ký thêm** definition mới.

**Ví dụ BPP:**
- `AutowiredAnnotationBeanPostProcessor`: xử lý `@Autowired`, `@Value`. Vâng, chính việc inject cũng là một BPP.
- `CommonAnnotationBeanPostProcessor`: xử lý `@PostConstruct`, `@PreDestroy`, `@Resource`.
- `AnnotationAwareAspectJAutoProxyCreator`: tạo proxy AOP (cho `@Transactional`, aspect...).
- `AsyncAnnotationBeanPostProcessor`: tạo proxy cho `@Async`.
- `ConfigurationPropertiesBindingPostProcessor`: bind property vào bean `@ConfigurationProperties`.

| | `BeanFactoryPostProcessor` (BFPP) | `BeanPostProcessor` (BPP) |
|---|---|---|
| Tác động lên | **`BeanDefinition`** (metadata, bản thiết kế) | **Bean instance** (object thật) |
| Thời điểm | Sau khi nạp definition, **trước khi** tạo bất kỳ bean thường nào | Quanh bước khởi tạo của **mỗi** bean |
| Ví dụ trong Spring | `PropertySourcesPlaceholderConfigurer` (thay `${...}`), `ConfigurationClassPostProcessor` (xử lý `@Configuration`, `@ComponentScan`, `@Import`) | `AutowiredAnnotationBeanPostProcessor`, `CommonAnnotationBeanPostProcessor`, `AnnotationAwareAspectJAutoProxyCreator`, `AsyncAnnotationBeanPostProcessor`, `ConfigurationPropertiesBindingPostProcessor` |
| Biến thể | `BeanDefinitionRegistryPostProcessor`: đăng ký thêm definition mới | `InstantiationAwareBeanPostProcessor`, `SmartInstantiationAwareBeanPostProcessor`, `DestructionAwareBeanPostProcessor`, `MergedBeanDefinitionPostProcessor` |

### 9.2. Ví dụ tự viết

```java
// BPP tùy chỉnh: đo thời gian gọi method của các bean có annotation @Timed
@Component
public class TimingBeanPostProcessor implements BeanPostProcessor {
    @Override
    public Object postProcessAfterInitialization(Object bean, String beanName) {
        if (bean.getClass().isAnnotationPresent(Timed.class)) {
            // Trả về một proxy bọc bean gốc: từ giờ container giữ proxy này
            return Proxy.newProxyInstance(
                bean.getClass().getClassLoader(),
                bean.getClass().getInterfaces(),
                (proxy, method, args) -> {
                    long t = System.nanoTime();
                    try { return method.invoke(bean, args); }
                    finally { System.out.printf("%s.%s took %d ns%n",
                              beanName, method.getName(), System.nanoTime() - t); }
                });
        }
        return bean; // BẮT BUỘC trả về bean (hoặc wrapper), không trả null
    }
}

// BFPP: khai báo bằng method @Bean STATIC
@Configuration
public class PostProcessorConfig {
    @Bean
    public static BeanFactoryPostProcessor lazyAllReports() {
        return beanFactory -> {
            for (String name : beanFactory.getBeanDefinitionNames()) {
                if (name.endsWith("Report")) {
                    beanFactory.getBeanDefinition(name).setLazyInit(true); // sửa bản thiết kế
                }
            }
        };
    }
}
```

Giải thích: BPP ở trên chính là phiên bản "tự chế" của cách Spring AOP hoạt động: ở bước after-init, thay bean gốc bằng proxy. BFPP ở dưới đánh dấu lazy cho mọi bean có tên kết thúc bằng `Report`, trước khi bất kỳ bean nào được tạo. Nó không đụng tới object nào, chỉ sửa definition.

### 9.3. Vì sao method @Bean trả về BFPP nên là static?

BFPP phải được tạo **rất sớm**, trước mọi bean khác (vì nó cần sửa definition của chúng). Nếu method `@Bean` không static, để gọi method đó Spring phải tạo **instance của class `@Configuration`** trước. Hệ quả: class config bị khởi tạo quá sớm, khi các BPP chưa được đăng ký, nên nó không được xử lý đầy đủ (ví dụ `@Autowired`, `@Value` trong class config có thể không hoạt động). Spring sẽ log cảnh báo dạng: "@Bean method ... is non-static and returns an object assignable to Spring's BeanFactoryPostProcessor interface". Method `static` thì gọi được mà không cần instance của class config.

### 9.4. Lỗi production khó tìm: "not eligible for getting processed by all BeanPostProcessors"

Cùng một nguyên lý: bean nào mà **một BPP phụ thuộc vào** sẽ phải được tạo trước BPP đó, tức là được tạo khi các BPP khác chưa sẵn sàng, và **không được các BPP khác xử lý**. Spring log:

```
Bean 'x' of type [...] is not eligible for getting processed by all BeanPostProcessors
(for example: not eligible for auto-proxying)
```

Diễn biến điển hình:
1. Bạn viết một BPP tùy chỉnh và inject `OrderService` vào nó (để tra cứu gì đó).
2. Để tạo BPP, Spring phải tạo `OrderService` trước, ở thời điểm `AnnotationAwareAspectJAutoProxyCreator` có thể chưa được đăng ký.
3. `OrderService` được tạo mà không đi qua BPP tạo proxy, nên **không có proxy**.
4. `@Transactional` trên `OrderService` **im lặng không hoạt động**. Không lỗi, chỉ có một dòng log INFO lúc khởi động.

Cách tránh: BPP/BFPP không inject trực tiếp bean nghiệp vụ; nếu cần thì dùng `ObjectProvider` hoặc `@Lazy` để trì hoãn; method `@Bean` trả về BFPP khai báo `static`.

**Khi phỏng vấn, trả lời gọn như sau:** *"BeanFactoryPostProcessor sửa BeanDefinition trước khi bất kỳ bean nào được tạo, ví dụ `PropertySourcesPlaceholderConfigurer` thay `${...}` hay `ConfigurationClassPostProcessor` xử lý `@Configuration`. BeanPostProcessor can thiệp từng bean instance quanh bước init và có thể trả về object thay thế, ví dụ `AutowiredAnnotationBeanPostProcessor` xử lý `@Autowired`, và auto-proxy creator tạo proxy AOP. Method `@Bean` trả về BFPP nên `static` để không kéo class config khởi tạo sớm. Bean bị BPP phụ thuộc sẽ được tạo sớm và có thể không được proxy, khiến `@Transactional` im lặng không chạy."*

---

## Phần 10: @Lazy, @Conditional, @Profile

### 10.1. @Lazy: trì hoãn việc tạo bean

Mặc định `ApplicationContext` tạo mọi singleton lúc khởi động (Phần 2). `@Lazy` thay đổi điều đó, và có hai cách dùng với ý nghĩa khác nhau:

- **Trên class hoặc method `@Bean`**: singleton đó **không được tạo lúc khởi động**, mà khi có người cần nó lần đầu. Hợp với bean nặng mà hiếm khi dùng (ví dụ client cho một hệ thống báo cáo chỉ chạy cuối tháng).
- **Trên injection point** (tham số constructor, field): Spring inject một **proxy lười** thay vì bean thật. Bean thật chỉ được tra ra (và tạo nếu chưa có) khi bạn gọi method trên proxy lần đầu. Dùng để **phá circular dependency** (Phần 6.4) hoặc trì hoãn bean nặng.

Spring Boot có `spring.main.lazy-initialization=true` để bật lazy **cho toàn bộ ứng dụng**. Khởi động nhanh hơn rõ rệt (hữu ích khi dev), nhưng phải trả giá:
- Mất **fail-fast**: lỗi cấu hình chỉ lộ ra khi bean được dùng lần đầu, có thể trên production.
- **Request đầu tiên chậm**, vì phải tạo bean lúc đó.

Vì vậy không khuyên dùng cho production.

### 10.2. @Conditional: chỉ tạo bean khi điều kiện đúng

**`@Conditional`** cho phép một bean (hoặc cả class cấu hình) **chỉ được đăng ký nếu một điều kiện là đúng**. Điều kiện được viết bằng một class implement `Condition`, và được kiểm tra lúc nạp `BeanDefinition`, trước khi tạo bean.

```java
public class OnLinuxCondition implements Condition {
    @Override
    public boolean matches(ConditionContext ctx, AnnotatedTypeMetadata metadata) {
        return ctx.getEnvironment().getProperty("os.name", "").toLowerCase().contains("linux");
    }
}

@Configuration
public class OsConfig {
    @Bean
    @Conditional(OnLinuxCondition.class)   // chỉ có bean này khi chạy trên Linux
    public FileWatcher inotifyWatcher() { return new InotifyWatcher(); }
}
```

Đây là nền móng của Spring Boot: **toàn bộ auto-configuration được xây trên các condition dạng này**, như `@ConditionalOnClass` (có class trên classpath), `@ConditionalOnMissingBean` (bạn chưa tự khai báo bean), `@ConditionalOnProperty`, `@ConditionalOnBean`, `@ConditionalOnWebApplication`... Chi tiết ở file `05-spring-boot/01-spring-boot-auto-config.md`.

### 10.3. @Profile: bean theo môi trường

**`@Profile("dev")`** nghĩa là "chỉ đăng ký bean này khi profile `dev` đang được kích hoạt". Bên dưới, `@Profile` thực chất chính là `@Conditional(ProfileCondition.class)`.

`@Profile` hỗ trợ biểu thức logic: `@Profile("!prod")` (mọi profile trừ prod), `@Profile("dev | test")` (dev hoặc test), `@Profile("cloud & !local")`.

**Tình huống:** production lưu file lên S3, còn môi trường dev và test lưu ra ổ đĩa local.

```java
@Configuration
public class StorageConfig {
    @Bean @Profile("prod")
    public Storage s3Storage() { return new S3Storage(); }

    @Bean @Profile("!prod")
    public Storage localStorage() { return new LocalDiskStorage(); }
}
```

Kích hoạt profile bằng `spring.profiles.active=prod` (trong file cấu hình, biến môi trường `SPRING_PROFILES_ACTIVE`, hoặc tham số dòng lệnh). Service nào inject `Storage` sẽ nhận đúng implementation theo môi trường mà không cần `if`.

> 💡 **Liên hệ .NET**: tương đương việc dùng `IWebHostEnvironment.IsDevelopment()` khi đăng ký service, kết hợp `appsettings.{Environment}.json`. Khác biệt là trong .NET bạn viết `if` trong `Program.cs`, còn Spring khai báo điều kiện ngay trên bean.

**Khi phỏng vấn, trả lời gọn như sau:** *"`@Lazy` trên bean trì hoãn việc tạo tới lần dùng đầu; trên injection point thì inject proxy lười, hay dùng để phá vòng lặp phụ thuộc. Lazy toàn cục khởi động nhanh nhưng mất fail-fast nên không dùng cho production. `@Conditional` đăng ký bean chỉ khi một điều kiện đúng, và là nền tảng của auto-configuration với `@ConditionalOnClass`, `@ConditionalOnMissingBean`. `@Profile` thực chất là một `@Conditional` theo profile đang kích hoạt, hỗ trợ biểu thức như `!prod`."*

---

## Phần 11: Application Events

### 11.1. Bài toán: OrderService biết quá nhiều

Sau khi đặt hàng, hệ thống cần: cập nhật thống kê, gửi email xác nhận, thông báo cho khách VIP, đẩy dữ liệu sang hệ thống phân tích. Nếu viết thẳng:

```java
public void placeOrder(Order order) {
    repo.save(order);
    statsService.update(order);
    emailService.sendConfirmation(order);
    vipService.notifyIfVip(order);
    analyticsClient.push(order);
}
```

`OrderService` phụ thuộc vào 4 service không liên quan tới việc đặt hàng. Thêm một việc mới lại phải sửa `OrderService`. Và nếu `analyticsClient` lỗi, việc đặt hàng cũng lỗi theo.

**Ý tưởng**: `OrderService` chỉ cần **thông báo** "có đơn hàng mới" (publish một event). Ai quan tâm thì tự **lắng nghe** (listener). `OrderService` không cần biết có bao nhiêu listener, là ai.

> 💡 **Hình dung đời thường**: thay vì gọi điện cho từng phòng ban báo "có đơn mới", bạn đăng một tin lên **bảng tin chung**. Phòng nào quan tâm thì tự theo dõi bảng tin. Thêm phòng ban mới không làm bạn phải thay đổi gì.

### 11.2. Publish và listen

```java
// Từ Spring 4.2, event không cần kế thừa ApplicationEvent: dùng record bất kỳ
public record OrderPlacedEvent(Long orderId, BigDecimal total) {}

@Service
@RequiredArgsConstructor
public class OrderService {
    private final ApplicationEventPublisher publisher;
    private final OrderRepository repo;

    @Transactional
    public void placeOrder(Order order) {
        repo.save(order);
        publisher.publishEvent(new OrderPlacedEvent(order.getId(), order.getTotal()));
    }
}

@Component
public class OrderListeners {

    @EventListener // Mặc định: ĐỒNG BỘ, cùng thread, cùng transaction với publisher
    public void updateStats(OrderPlacedEvent e) { ... }

    @EventListener(condition = "#e.total > 1000") // lọc bằng biểu thức SpEL
    public void notifyVip(OrderPlacedEvent e) { ... }

    @Async // chạy ở thread khác (cần @EnableAsync)
    @EventListener
    public void sendAnalytics(OrderPlacedEvent e) { ... }
}
```

Spring tìm listener theo **kiểu của tham số**: method có tham số `OrderPlacedEvent` sẽ nhận event đó.

**Đặc điểm quan trọng, hay bị hỏi:**

1. **Mặc định là đồng bộ.** `publishEvent` chỉ trả về khi **mọi listener đồng bộ đã chạy xong**, trên cùng thread với publisher, và trong cùng transaction. Hệ quả: listener ném exception thì exception **lan ngược ra `publishEvent`**, lan ra `placeOrder`, và có thể làm **rollback transaction đặt hàng**. Nhiều người tưởng event là "bắn rồi quên", nhưng mặc định không phải vậy.
2. **Muốn bất đồng bộ**: thêm `@Async` (cần `@EnableAsync`), hoặc cấu hình `ApplicationEventMulticaster` với một `TaskExecutor` (cách này ảnh hưởng **toàn bộ** listener).
3. **Thứ tự listener**: dùng `@Order`.
4. Listener có thể **trả về giá trị** (một object hoặc collection), và giá trị đó sẽ được publish như event mới.

### 11.3. @TransactionalEventListener: chỉ chạy sau khi commit

**Bài toán.** Listener gửi email "đặt hàng thành công" bằng `@EventListener`. Từng bước:
1. `placeOrder` lưu đơn, publish event.
2. Listener chạy ngay (đồng bộ), gửi email.
3. Quay lại `placeOrder`, một bước sau đó lỗi, transaction rollback.
4. Khách nhận email xác nhận cho một đơn hàng không tồn tại.

Một biến thể khác: listener `@Async` chạy ở thread khác, đọc DB để lấy chi tiết đơn, nhưng transaction chưa commit, nên không thấy đơn hàng.

**Giải pháp:** `@TransactionalEventListener` trì hoãn listener tới một **pha** của transaction đang chạy:

```java
@Component
public class OrderEmailListener {

    // Chỉ chạy SAU KHI transaction của publisher commit thành công
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void sendConfirmation(OrderPlacedEvent e) {
        emailService.send(e.orderId());
    }
}
```

Các pha: `BEFORE_COMMIT`, `AFTER_COMMIT` (mặc định), `AFTER_ROLLBACK`, `AFTER_COMPLETION` (sau commit hoặc rollback).

**Ba bẫy senior:**

1. **Publish ngoài transaction thì listener không chạy.** Vì không có transaction nào để "đợi commit". Muốn listener vẫn chạy trong trường hợp này, đặt `fallbackExecution = true`.

2. **Ghi DB trong listener `AFTER_COMMIT` có thể không được lưu.** Ở pha `AFTER_COMMIT`, transaction cũ đã commit, nhưng resource (connection) của nó **vẫn còn gắn với thread**. Nếu listener gọi một method `@Transactional` mặc định (REQUIRED), method đó sẽ "tham gia" vào transaction cũ đã commit, và thay đổi **không bao giờ được commit nữa**. Phải dùng `@Transactional(propagation = Propagation.REQUIRES_NEW)` trong listener, hoặc làm listener `@Async` để nó chạy ở thread khác với transaction riêng. Javadoc của `TransactionSynchronization.afterCommit` nêu rõ điều này.

3. **Event chỉ nằm trong bộ nhớ.** Nếu ứng dụng crash sau khi commit nhưng trước khi listener chạy xong, event bị mất (email không bao giờ được gửi). Cần đảm bảo tuyệt đối thì dùng **Transactional Outbox pattern** (ghi event vào bảng trong cùng transaction) hoặc event publication registry của **Spring Modulith**.

### 11.4. Các event có sẵn của Spring và Boot

- **Spring Framework**: `ContextRefreshedEvent` (context đã refresh xong), `ContextStartedEvent`, `ContextStoppedEvent`, `ContextClosedEvent`.
- **Spring Boot** (theo thứ tự khởi động): `ApplicationStartingEvent`, `ApplicationEnvironmentPreparedEvent`, `ApplicationContextInitializedEvent`, `ApplicationPreparedEvent`, `ApplicationStartedEvent`, `ApplicationReadyEvent`; khi lỗi thì `ApplicationFailedEvent`; ngoài ra có `AvailabilityChangeEvent` (liveness/readiness).

`ApplicationReadyEvent` là chỗ tốt để chạy việc khởi động cần mọi thứ đã sẵn sàng (kể cả proxy và transaction).

**Khi phỏng vấn, trả lời gọn như sau:** *"Event giúp tách publisher khỏi các bên quan tâm: publisher gọi `publishEvent`, listener khai báo bằng `@EventListener`. Mặc định listener chạy đồng bộ, cùng thread và cùng transaction, nên exception trong listener có thể rollback transaction của publisher; muốn bất đồng bộ thì thêm `@Async`. Với tác vụ chỉ nên làm khi dữ liệu đã lưu như gửi email, tôi dùng `@TransactionalEventListener(AFTER_COMMIT)`; nếu listener đó ghi DB thì phải dùng REQUIRES_NEW. Event nằm trong bộ nhớ nên có thể mất khi crash; cần đảm bảo tuyệt đối thì dùng Outbox."*

---

## Góc nhìn từ .NET

Bảng đối chiếu nhanh:

| Spring | ASP.NET Core | Ghi chú |
|---|---|---|
| `ApplicationContext` | `IServiceProvider` (được build từ `IServiceCollection`) | Đều là container |
| Component scan với `@Component` | Đăng ký thủ công `services.AddScoped<...>()` (hoặc dùng Scrutor để scan) | .NET mặc định **không** scan |
| Method `@Bean` | `services.AddSingleton(sp => new X(...))` (factory) | |
| **singleton** | **Singleton** | Tương đương |
| **prototype** | **Transient** | Khác: .NET dispose Transient `IDisposable` khi scope kết thúc; Spring **không** hủy prototype |
| **request** scope | **Scoped** (mỗi request là một scope) | .NET dùng Scoped rất nhiều (DbContext); Spring ít dùng request scope vì `EntityManager` đã được quản lý theo transaction/thread |
| Inject request-scope vào singleton (qua scoped proxy) | **Captive dependency**, .NET báo lỗi khi bật `ValidateScopes` (mặc định ở Development) | Spring giải bằng proxy, .NET cấm |
| `ObjectProvider<T>` | `IServiceProvider.GetService<T>()`, factory `Func<T>`, `IServiceScopeFactory` | |
| `@Qualifier` | Keyed services `[FromKeyedServices("sms")]` (.NET 8+) | |
| Inject `List<T>` | Inject `IEnumerable<T>` | Giống nhau |
| `@PostConstruct` | Không có sẵn; dùng constructor hoặc `IHostedService` | |
| `@PreDestroy`, `DisposableBean` | `IDisposable` / `IAsyncDisposable` | |
| `@Profile` | `IWebHostEnvironment.IsDevelopment()` + `appsettings.{Env}.json` | |
| `ApplicationEventPublisher` | Không có sẵn; thường dùng MediatR `INotification` | |
| `@Lazy` | `Lazy<T>` (phải tự đăng ký) | |
| AOP proxy tự động | Không có sẵn; dùng decorator (Scrutor), Castle DynamicProxy | Khác biệt lớn |

Những khác biệt quan trọng nhất, cần nói được bằng lời:

**1. Mặc định là singleton.** Trong .NET, mỗi lần đăng ký bạn phải chọn lifetime, và service nghiệp vụ thường là `AddScoped`, nên một instance chỉ sống trong một request và có thể giữ state tạm mà không sao. Sang Spring, mọi `@Service` mặc định là **singleton**, dùng chung cho mọi request và mọi thread, nên **phải stateless**. Đây là nguồn gốc của lỗi race condition ở Phần 7.2 với người mới chuyển sang.

**2. DbContext so với EntityManager.** DbContext là Scoped, mỗi request một instance. Trong Spring, `EntityManager` bạn inject vào một singleton thực chất là một **shared proxy** an toàn cho singleton: mỗi lần dùng, nó tự trỏ tới `EntityManager` thật gắn với transaction hiện tại trên thread hiện tại. Vì vậy Spring hiếm khi cần request scope cho tầng dữ liệu.

**3. Scan so với đăng ký tường minh.** .NET liệt kê mọi service trong `Program.cs`, nhìn vào là biết có gì. Spring tự quét annotation, gọn hơn nhưng "ẩn" hơn: class đặt sai package là không được quét (Phần 3.1).

**4. Captive dependency.** .NET cấm inject Scoped vào Singleton (khi bật validate). Spring cho phép nhờ scoped proxy, nhưng cái giá là proxy dựa vào ThreadLocal và hỏng khi dùng ở thread khác.

**5. Circular dependency.** .NET luôn báo lỗi vòng lặp. Spring trước đây âm thầm giải vòng lặp qua field; từ Boot 2.6 đã hành xử giống .NET.

---

## Câu hỏi phỏng vấn thường gặp

### Cơ bản

**Q1. IoC và DI khác nhau thế nào?**
<details><summary>Đáp án</summary>

IoC là nguyên lý giao quyền tạo và điều phối object cho framework; DI là một kỹ thuật hiện thực IoC, trong đó container cung cấp dependency cho object.

IoC còn có các dạng khác: service locator (object tự hỏi registry), template method/callback (framework gọi lại code của bạn, như `JdbcTemplate` gọi `RowMapper`), và event. DI là dạng được ưa chuộng vì dependency hiện rõ trên constructor. Xem Phần 1.

**Điểm cộng**: phân biệt DI với Dependency Inversion Principle (chữ D trong SOLID): DIP là nguyên lý thiết kế "phụ thuộc vào abstraction", còn DI là cơ chế; bạn hoàn toàn có thể dùng DI mà vẫn phụ thuộc vào class cụ thể.

</details>

**Q2. BeanFactory và ApplicationContext khác nhau thế nào?**
<details><summary>Đáp án</summary>

`ApplicationContext` mở rộng `BeanFactory`, thêm việc tạo singleton ngay khi khởi động, tự đăng ký BPP/BFPP, event, i18n, nạp resource, `Environment` và profile.

Thực tế luôn dùng `ApplicationContext`; bên trong nó ủy quyền phần DI cho `DefaultListableBeanFactory`. Với `BeanFactory` thuần, các annotation như `@Autowired`, `@Transactional` không chạy vì không có BPP nào được đăng ký tự động. Xem Phần 2.

**Điểm cộng**: nêu tạo singleton sớm giúp fail-fast, lỗi cấu hình lộ ra lúc khởi động.

</details>

**Q3. `@Component`, `@Service`, `@Repository`, `@Controller` khác nhau gì?**
<details><summary>Đáp án</summary>

Tất cả đều là `@Component` và được component scan tìm thấy; `@Service` thuần ngữ nghĩa, `@Repository` thêm exception translation, `@Controller` được Spring MVC nhận diện là handler.

Exception translation của `@Repository` do `PersistenceExceptionTranslationPostProcessor` thực hiện: nó bọc proxy và dịch exception của JDBC/JPA/Hibernate thành hệ `DataAccessException` của Spring, để tầng service không phụ thuộc công nghệ lưu trữ. Xem Phần 3.1.

**Điểm cộng**: dùng đúng stereotype còn giúp viết pointcut theo tầng (`@within(org.springframework.stereotype.Service)`) và dùng test slice (`@WebMvcTest` chỉ nạp controller).

</details>

**Q4. Có những cách injection nào? Bạn chọn cách nào và vì sao?**
<details><summary>Đáp án</summary>

Có constructor, setter và field injection; tôi chọn constructor injection.

Lý do: field có thể `final` (bất biến, an toàn khi chia sẻ giữa các thread), object luôn có đủ dependency, unit test chỉ cần `new` với mock mà không cần Spring, constructor quá dài lộ ra class làm quá nhiều việc, và vòng lặp phụ thuộc bị phát hiện ngay khi khởi động. Setter dùng cho dependency tùy chọn; field injection chỉ chấp nhận trong test. Xem Phần 4.

**Điểm cộng**: nhắc từ Spring 4.3 không cần `@Autowired` khi class chỉ có một constructor, và Lombok `@RequiredArgsConstructor`.

</details>

**Q5. Bean scope mặc định là gì? Liệt kê các scope.**
<details><summary>Đáp án</summary>

Mặc định là singleton, một instance cho mỗi container. Các scope khác: prototype, request, session, application, websocket.

Có thể đăng ký scope tùy chỉnh qua interface `Scope`; ví dụ Spring có sẵn `SimpleThreadScope` nhưng không đăng ký mặc định. Xem Phần 7.

**Điểm cộng**: phân biệt singleton của Spring (một instance mỗi bean definition trong một container) với Singleton pattern (một instance mỗi ClassLoader); hai container có thể có hai instance, và một class có thể có hai bean singleton với tên khác nhau.

</details>

**Q6. `@Configuration` khác `@Component` chứa `@Bean` thế nào?**
<details><summary>Đáp án</summary>

`@Configuration` ở full mode được CGLIB tạo class con, nên một method `@Bean` gọi method `@Bean` khác vẫn nhận singleton từ container; `@Component` (lite mode) không có class con, nên lời gọi đó là Java thuần và tạo object mới.

Khuyến nghị hiện đại là nhận dependency qua tham số method `@Bean`; khi đó code đúng ở cả hai mode và có thể dùng `proxyBeanMethods = false` cho nhẹ. Xem Phần 3.3.

**Điểm cộng**: nêu hệ quả của CGLIB: class config không được `final`, method `@Bean` không được `private`/`final`.

</details>

**Q7. Khi có hai bean cùng type, Spring xử lý thế nào?**
<details><summary>Đáp án</summary>

Spring ném `NoUniqueBeanDefinitionException`, trừ khi phân biệt được bằng `@Qualifier` ở injection point, `@Primary` trên một bean, `@Priority`, hoặc tên tham số trùng tên bean.

Thứ tự xét là qualifier, primary, priority, rồi tên. Nếu cần tất cả thì inject `List<T>` hoặc `Map<String, T>`. Xem Phần 5.2.

**Điểm cộng**: nói rõ `@Qualifier` luôn thắng `@Primary`, và việc so tên tham số cần compile với `-parameters` (Spring 6.1 bỏ cách đọc debug info).

</details>

**Q8. `@PostConstruct` và `@PreDestroy` dùng làm gì?**
<details><summary>Đáp án</summary>

`@PostConstruct` chạy sau khi mọi dependency đã được inject, `@PreDestroy` chạy trước khi bean bị hủy.

Trong Boot 3 chúng thuộc `jakarta.annotation`. Thứ tự init: `@PostConstruct`, `afterPropertiesSet()`, init-method. Thứ tự destroy: `@PreDestroy`, `destroy()`, destroy-method. Prototype không được gọi destroy. Xem Phần 8.

**Điểm cộng**: nhắc proxy AOP chưa tồn tại lúc `@PostConstruct` chạy, nên đừng gọi method `@Transactional` trong đó.

</details>

### Trung cấp

**Q9. Mô tả lifecycle đầy đủ của một singleton bean.**
<details><summary>Đáp án</summary>

Nạp BeanDefinition, chạy BFPP, gọi constructor, inject field/setter, gọi các Aware callback, BPP `postProcessBeforeInitialization` (gồm `@PostConstruct`), `afterPropertiesSet`, init-method, BPP `postProcessAfterInitialization` (tạo AOP proxy), sẵn sàng; khi đóng thì `@PreDestroy`, `destroy()`, destroy-method.

Aware callback gồm `BeanNameAware`, `BeanClassLoaderAware`, `BeanFactoryAware`, rồi nhóm `ApplicationContextAware` và tương tự (được gọi qua một BPP). Sơ đồ và ví dụ có kết quả chạy ở Phần 8.

**Điểm cộng**: nói rõ proxy tạo ở bước after-init nên trong `@PostConstruct`, `this` là object gốc và gọi method `@Transactional` không có transaction; nếu có circular reference thì proxy có thể được tạo sớm qua `getEarlyBeanReference`.

</details>

**Q10. Inject prototype bean vào singleton bean thì chuyện gì xảy ra? Cách giải?**
<details><summary>Đáp án</summary>

Prototype chỉ được inject một lần lúc tạo singleton, nên singleton luôn dùng chung một instance đó.

Cách giải: `ObjectProvider<T>.getObject()` hoặc `jakarta.inject.Provider<T>` (khuyên dùng); method `@Lookup`; scoped proxy (cẩn thận vì mỗi lần gọi method lại ra instance mới); hoặc `ApplicationContext.getBean` (không khuyên). Xem Phần 7.3.

**Điểm cộng**: giải thích bằng ví dụ `cart.add()` rồi `cart.total()` vì sao scoped proxy hợp với request/session hơn prototype.

</details>

**Q11. Spring giải quyết circular dependency thế nào? Vì sao constructor injection không giải được?**
<details><summary>Đáp án</summary>

Với field/setter, Spring dùng three-level cache (`singletonObjects`, `earlySingletonObjects`, `singletonFactories`) để đưa ra early reference của bean đã tạo nhưng chưa inject xong; với constructor injection thì không thể tạo A khi chưa có B, nên ném `BeanCurrentlyInCreationException`.

Từ Boot 2.6, vòng lặp bị cấm mặc định (`spring.main.allow-circular-references=false`). Cách xử lý: thiết kế lại (tách service chung), dùng event, `@Lazy` ở injection point, `ObjectProvider`. Diễn biến từng bước ở Phần 6.2.

**Điểm cộng**: giải thích tầng 3 tồn tại để chỉ tạo proxy AOP sớm khi thật sự có vòng lặp, và đảm bảo bean kia nhận đúng proxy.

</details>

**Q12. BeanPostProcessor và BeanFactoryPostProcessor khác nhau thế nào? Cho ví dụ.**
<details><summary>Đáp án</summary>

BFPP sửa BeanDefinition trước khi bean được tạo; BPP can thiệp từng bean instance quanh bước khởi tạo và có thể trả về object thay thế.

Ví dụ BFPP: `PropertySourcesPlaceholderConfigurer`, `ConfigurationClassPostProcessor`. Ví dụ BPP: `AutowiredAnnotationBeanPostProcessor`, `CommonAnnotationBeanPostProcessor`, auto-proxy creator cho AOP. Method `@Bean` trả về BFPP nên `static`. Xem Phần 9.

**Điểm cộng**: chỉ ra rằng chính `@Autowired` cũng được xử lý bởi một BPP, nên `BeanFactory` thuần không hỗ trợ nó.

</details>

**Q13. `@Autowired` trên `List<Interface>` hoạt động thế nào? Ứng dụng?**
<details><summary>Đáp án</summary>

Spring inject mọi bean gán được cho kiểu đó, theo thứ tự `@Order`/`Ordered`; với `Map<String, T>` thì key là tên bean.

Ứng dụng: pattern Strategy, chain of responsibility (chuỗi validator), plugin. Thêm implementation mới chỉ cần thêm một `@Component`, tuân thủ Open/Closed. Ví dụ `PaymentService` ở Phần 5.3.

**Điểm cộng**: kiểm tra trùng key lúc khởi tạo (ví dụ `toUnmodifiableMap` ném lỗi) để fail-fast.

</details>

**Q14. `@Transactional` gọi trong `@PostConstruct` có hoạt động không?**
<details><summary>Đáp án</summary>

Không đáng tin: `@PostConstruct` chạy trước khi proxy được tạo, và gọi `this.method()` là self-invocation không qua proxy.

Thay vào đó dùng `ApplicationRunner`, `@EventListener(ApplicationReadyEvent.class)`, `SmartInitializingSingleton`, hoặc `TransactionTemplate` ngay trong `@PostConstruct`. Xem Phần 8.5.

**Điểm cộng**: liên hệ với self-invocation problem ở file `02-aop-proxy-transaction.md`.

</details>

**Q15. `@EventListener` mặc định đồng bộ hay bất đồng bộ? Exception trong listener ảnh hưởng gì?**
<details><summary>Đáp án</summary>

Đồng bộ, cùng thread và cùng transaction với publisher; exception trong listener lan ngược ra `publishEvent` và có thể làm rollback transaction của publisher.

Muốn bất đồng bộ: `@Async` kèm `@EnableAsync`, hoặc cấu hình `ApplicationEventMulticaster` với `TaskExecutor` (ảnh hưởng toàn cục). Muốn chỉ chạy sau commit: `@TransactionalEventListener`. Xem Phần 11.

**Điểm cộng**: nêu rõ nhiều người lầm tưởng event là "bắn rồi quên".

</details>

**Q16. `@Lazy` có tác dụng gì? Dùng ở đâu?**
<details><summary>Đáp án</summary>

Trên bean, nó trì hoãn việc tạo tới lần dùng đầu; trên injection point, nó inject một proxy lười, dùng để phá vòng lặp hoặc trì hoãn bean nặng.

Boot có `spring.main.lazy-initialization` để bật lazy toàn cục. Trade-off: mất fail-fast, request đầu chậm, lỗi cấu hình lộ muộn. Xem Phần 10.1.

**Điểm cộng**: khuyên chỉ bật lazy toàn cục ở môi trường dev.

</details>

### Senior

**Q17. Bạn thấy log "Bean 'xyz' is not eligible for getting processed by all BeanPostProcessors". Có vấn đề gì?**
<details><summary>Đáp án</summary>

Bean xyz bị khởi tạo quá sớm, thường vì một BPP (hoặc BFPP không static) phụ thuộc vào nó, nên nó có thể không được proxy và `@Transactional`, `@Async`, `@Cacheable` trên nó im lặng không hoạt động.

Xử lý: BPP/BFPP không inject trực tiếp bean nghiệp vụ; dùng `ObjectProvider` hoặc `@Lazy` để trì hoãn; method `@Bean` trả về BFPP khai báo `static`. Diễn biến từng bước ở Phần 9.4.

**Điểm cộng**: kể đây là lỗi production thực tế, chỉ phát hiện khi đọc kỹ log khởi động.

</details>

**Q18. Thiết kế cơ chế plugin: thêm loại thanh toán mới không sửa code cũ.**
<details><summary>Đáp án</summary>

Định nghĩa interface `PaymentProcessor` với `method()` (hoặc `supports(method)`), mỗi nhà cung cấp là một `@Component`, và `PaymentService` inject `List<PaymentProcessor>` để dựng `Map` lúc khởi tạo.

Kiểm tra trùng key để fail-fast. Bật/tắt từng nhà cung cấp bằng `@ConditionalOnProperty`. Có thể đóng gói mỗi nhà cung cấp thành module riêng kèm auto-configuration, thêm vào classpath là có. Xem Phần 5.3.

**Điểm cộng**: nêu thứ tự bằng `@Order`, kiểm tra key duy nhất, và test từng processor độc lập không cần Spring.

</details>

**Q19. Singleton bean có thread-safe không?**
<details><summary>Đáp án</summary>

Không tự động. Spring không làm bean thread-safe; singleton chỉ có nghĩa là một instance được chia sẻ, và thread-safe hay không phụ thuộc vào state của bean.

Bean stateless (chỉ có dependency `final`) là thread-safe. Bean có mutable state thì cần đồng bộ hóa, dùng cấu trúc concurrent, hoặc đổi thiết kế/scope. Việc *tạo* singleton thì được Spring đồng bộ, đảm bảo chỉ tạo một lần. Ví dụ lỗi ở Phần 7.2.

**Điểm cộng**: mô tả được kịch bản race condition từng bước, và cách phát hiện (code review tránh field không final trong service, load test).

</details>

**Q20. `@TransactionalEventListener(AFTER_COMMIT)` ghi DB nhưng dữ liệu không được lưu. Vì sao?**
<details><summary>Đáp án</summary>

Listener chạy trong callback `afterCommit`, khi transaction cũ đã commit nhưng connection vẫn gắn với thread; method `@Transactional` mặc định REQUIRED tham gia vào transaction đã commit đó, nên thay đổi không được commit nữa.

Giải: dùng `@Transactional(propagation = Propagation.REQUIRES_NEW)` cho listener, hoặc `@Async` để chạy ở thread khác với transaction riêng. Xem Phần 11.3.

**Điểm cộng**: nêu rủi ro mất event khi crash, và giải pháp Transactional Outbox hoặc Spring Modulith.

</details>

**Q21. Request-scope bean được inject vào singleton controller như thế nào? Có rủi ro gì?**
<details><summary>Đáp án</summary>

Qua scoped proxy (`@RequestScope` mặc định `proxyMode = TARGET_CLASS`): mỗi lần gọi method, proxy tra `RequestContextHolder` (ThreadLocal) để lấy instance của request hiện tại.

Rủi ro: dùng ở thread khác (`@Async`, `CompletableFuture`, reactive) thì không có request nào được gắn, ném `IllegalStateException`. Có thể dùng `RequestContextHolder.setRequestAttributes(attrs, true)` (kế thừa sang thread con) hoặc `TaskDecorator` để truyền context, nhưng cẩn thận request có thể đã kết thúc. Xem Phần 7.4.

**Điểm cộng**: so sánh với captive dependency của .NET, nơi việc này bị cấm.

</details>

**Q22. Tại sao Spring Boot auto-config dùng `@Configuration(proxyBeanMethods = false)`?**
<details><summary>Đáp án</summary>

Vì không cần CGLIB khi method `@Bean` nhận dependency qua tham số; bỏ CGLIB giúp khởi động nhanh hơn, ít bộ nhớ hơn và thân thiện GraalVM native image hơn.

Boot bắt đầu chuyển sang cách này từ 2.2. Từ Boot 2.7/3.x dùng `@AutoConfiguration`, vốn đã mang sẵn `@Configuration(proxyBeanMethods = false)`. Xem Phần 3.3.

**Điểm cộng**: giải thích full mode hoạt động thế nào để thấy rõ cái gì bị bỏ đi.

</details>

**Q23. Làm sao đăng ký bean động lúc runtime (số lượng bean phụ thuộc cấu hình)?**
<details><summary>Đáp án</summary>

Dùng `BeanDefinitionRegistryPostProcessor` (khai báo bằng method `@Bean` static), đọc `Environment` rồi gọi `registry.registerBeanDefinition(...)` cho từng bean.

Đọc cấu hình qua `EnvironmentAware` hoặc `Binder.get(env)`. Cách khác: `ImportBeanDefinitionRegistrar` kết hợp `@Import`. Spring 5 có `GenericApplicationContext.registerBean(Class, Supplier)` cho đăng ký kiểu functional; Spring Framework 7 bổ sung `BeanRegistrar`. Tránh `ConfigurableBeanFactory.registerSingleton` sau khi refresh, vì bean đó không đi qua lifecycle đầy đủ (không được inject, không có proxy).

**Điểm cộng**: ví dụ thực tế như tạo một `DataSource` cho mỗi tenant khai báo trong cấu hình.

</details>

**Q24. So sánh Spring DI với ASP.NET Core DI — cái gì giống, cái gì khác?**
<details><summary>Đáp án</summary>

Giống ở constructor injection, inject tập hợp (`IEnumerable<T>` / `List<T>`) và khái niệm singleton; khác ở cách đăng ký, lifetime mặc định, cách xử lý captive dependency và AOP.

Spring quét annotation còn .NET đăng ký tường minh; Spring mặc định singleton; prototype gần Transient nhưng Spring không hủy prototype; Scoped của .NET ứng với request scope, nhưng .NET cấm captive dependency còn Spring giải bằng scoped proxy; Spring có AOP proxy tích hợp (transaction, cache, security), .NET dùng middleware/filter/decorator; keyed services của .NET 8 tương đương `@Qualifier`. Xem "Góc nhìn từ .NET".

**Điểm cộng**: nêu bẫy khi chuyển sang: service Spring mặc định singleton nên phải stateless.

</details>

**Q25. Hai bean `DataSource` (primary và reporting). Thiết kế cấu hình thế nào để JPA dùng primary, reporting dùng JdbcTemplate riêng?**
<details><summary>Đáp án</summary>

Khai báo hai `@Bean DataSource`, đánh `@Primary` cho cái chính để auto-config JPA dùng nó, còn cái thứ hai đặt tên `reportingDataSource` và tạo `JdbcTemplate` riêng với `@Qualifier`.

Auto-config JPA dùng `@ConditionalOnSingleCandidate(DataSource.class)`, điều kiện này vẫn thỏa khi có nhiều bean nhưng một cái là primary. Tạo `JdbcTemplate reportingJdbc(@Qualifier("reportingDataSource") DataSource ds)`. Bind cấu hình bằng `@ConfigurationProperties("app.datasource.reporting")` kết hợp `DataSourceProperties`. Nếu reporting cần transaction, tạo `DataSourceTransactionManager` riêng và chỉ định `@Transactional(transactionManager = "reportingTx")`.

**Điểm cộng**: nhắc rằng khai báo `DataSource` của riêng bạn sẽ làm auto-config `DataSource` của Boot lùi lại (`@ConditionalOnMissingBean`), nên phải tự khai báo cả cái chính.

</details>

---

## Bẫy thường gặp & câu hỏi follow-up

**1. "Singleton của Spring chính là Singleton pattern."**
- *Câu trả lời sai hay gặp*: "Singleton nghĩa là cả JVM chỉ có một instance của class."
- *Vì sao sai*: Spring singleton là một instance cho mỗi bean definition trong một container. Có thể có hai bean singleton cùng class với tên khác nhau, hoặc hai container mỗi cái một instance.
- *Trả lời đúng*: "Spring singleton theo container và theo tên bean, khác Singleton pattern của GoF là theo ClassLoader."

**2. Mutable state trong singleton.**
- *Sai*: "Service giữ field tạm để dùng giữa các method cho tiện."
- *Vì sao sai*: mọi thread dùng chung một instance, gây race condition production kinh điển (Phần 7.2).
- *Đúng*: dùng biến cục bộ hoặc state bất biến. Follow-up "làm sao phát hiện?": code review tránh field không `final` trong service, và load test.

**3. Gọi method `@Bean` khác trong một `@Component`.**
- *Sai*: "Gọi `dataSource()` ở đâu cũng trả về singleton."
- *Vì sao sai*: chỉ đúng ở full mode (`@Configuration`). Trong `@Component` (lite mode), đó là lời gọi Java thuần, tạo object mới.
- *Đúng*: nhận dependency qua tham số method `@Bean`.

**4. Class `@Configuration` là `final`, hoặc method `@Bean` là `private`/`final`.**
- *Sai*: "Annotation không quan tâm modifier."
- *Vì sao sai*: full mode dùng CGLIB tạo class con và override method; `final`/`private` không override được, nên ứng dụng lỗi khi khởi động.
- *Đúng*: để class và method `@Bean` có thể override, hoặc dùng `proxyBeanMethods = false`.

**5. Nghĩ `@Qualifier` và `@Primary` ngang hàng.**
- *Sai*: "Nếu vừa có primary vừa có qualifier thì Spring báo lỗi mơ hồ."
- *Vì sao sai*: `@Qualifier` ở injection point luôn thắng; `@Primary` chỉ là mặc định khi không ai chỉ rõ.
- *Đúng*: "`@Qualifier` lọc trước, `@Primary` chỉ dùng khi vẫn còn nhiều ứng viên."

**6. Nghĩ prototype bean được hủy.**
- *Sai*: "`@PreDestroy` của prototype chạy khi context đóng."
- *Vì sao sai*: container không giữ tham chiếu tới prototype sau khi giao đi, nên không gọi destroy.
- *Đúng*: client tự giải phóng. Follow-up "làm sao dọn tài nguyên prototype?": client tự gọi, hoặc viết `DestructionAwareBeanPostProcessor` tùy chỉnh (phải tự giữ tham chiếu, dễ rò rỉ bộ nhớ).

**7. `@Autowired` field trong object tự `new`.**
- *Sai*: "Class có `@Autowired` thì field luôn được inject."
- *Vì sao sai*: chỉ object do container tạo mới được inject. Object `new` bằng tay có field `null`.
- *Đúng*: lấy object từ container (inject nó). Ngoại lệ hiếm: `@Configurable` kết hợp AspectJ weaving.

**8. `@PostConstruct` gọi method `@Transactional` hoặc `@Async`.**
- *Sai*: "Trong `@PostConstruct` gọi method có annotation thì annotation vẫn có tác dụng."
- *Vì sao sai*: proxy chưa được tạo và lời gọi là self-invocation.
- *Đúng*: dùng `ApplicationRunner` hoặc `ApplicationReadyEvent`.

**9. Class nằm ngoài package của `@SpringBootApplication`.**
- *Sai*: "Có `@Service` là Spring tìm thấy."
- *Vì sao sai*: component scan chỉ quét package của class main và package con.
- *Đúng*: đặt class main ở package gốc, hoặc khai báo thêm `@ComponentScan`/`scanBasePackages`.

**10. `@EventListener` gửi email trước khi commit.**
- *Sai*: "Publish event sau khi save là an toàn."
- *Vì sao sai*: listener mặc định chạy đồng bộ ngay lúc publish, trước khi transaction commit; nếu sau đó rollback thì email đã gửi.
- *Đúng*: dùng `@TransactionalEventListener(AFTER_COMMIT)`.

**11. Circular dependency xuất hiện sau khi nâng lên Boot 2.6.**
- *Sai*: "Bật `spring.main.allow-circular-references=true` là xong."
- *Vì sao sai*: chỉ giấu vấn đề thiết kế.
- *Đúng*: refactor tách service chung hoặc dùng event; tạm thời dùng `@Lazy`.

**12. Follow-up: "Bean được tạo theo thứ tự nào?"**
- *Sai*: "Theo `@Order`."
- *Vì sao sai*: `@Order` chỉ quyết định thứ tự trong collection inject và thứ tự listener/aspect.
- *Đúng*: "Theo đồ thị phụ thuộc: dependency được tạo trước. `@DependsOn` ép thứ tự khi không có phụ thuộc trực tiếp. `@Order` không quyết định thứ tự tạo bean."

**13. Follow-up: "Inject `ApplicationContext` vào bean được không?"**
- *Sai*: "Không được" hoặc "Được, cứ dùng `getBean` cho tiện."
- *Vì sao sai*: về kỹ thuật là được, nhưng dùng nó để tra bean khắp nơi là service locator.
- *Đúng*: "Được, qua constructor hoặc `ApplicationContextAware`, nhưng dùng làm service locator trong code nghiệp vụ là anti-pattern; nên inject dependency cụ thể hoặc `ObjectProvider`."

---

## Bài tập thực hành

1. **Quan sát lifecycle**: tạo bean `LifecycleDemo` như Phần 8.4, cộng thêm một `BeanPostProcessor` in tên bean ở before/after. Chạy ứng dụng, đóng context, đối chiếu thứ tự với sơ đồ. Thêm `@Scope("prototype")` và xác nhận `@PreDestroy` không chạy.
2. **Full mode và lite mode**: viết config gọi `a()` trong hai method `@Bean` khác nhau, in `System.identityHashCode`. So sánh `@Configuration` với `@Configuration(proxyBeanMethods = false)`. In `config.getClass()` để thấy class CGLIB.
3. **Prototype trong singleton**: tạo bean `@Scope("prototype") Counter`, inject vào singleton theo 3 cách (trực tiếp, `ObjectProvider`, scoped proxy). Gọi `increment()` rồi `get()` và giải thích kết quả của từng cách.
4. **Circular dependency**: tạo vòng A↔B bằng constructor và đọc lỗi; chuyển sang field và đọc lỗi của Boot 2.6+; sửa bằng `@Lazy`; cuối cùng refactor tách service C.
5. **Strategy với Map**: hiện thực `PaymentService` inject các `PaymentProcessor`, viết unit test không dùng Spring (truyền list thủ công vào constructor).
6. **TransactionalEventListener**: publish event trong method `@Transactional`, rồi ném exception sau khi publish; so sánh hành vi của `@EventListener` với `@TransactionalEventListener(AFTER_COMMIT)`.

---

## Tài liệu tham khảo

- Spring Framework Reference — Core Technologies (IoC container): https://docs.spring.io/spring-framework/reference/
- Spring Boot Reference Documentation: https://docs.spring.io/spring-boot/
- Spring Framework Javadoc (`BeanPostProcessor`, `ObjectProvider`, `TransactionalEventListener`): https://docs.spring.io/spring-framework/docs/current/javadoc-api/
- Spring Boot 2.6 Release Notes (circular references): https://github.com/spring-projects/spring-boot/wiki
- Microsoft Docs — Dependency injection in .NET: https://learn.microsoft.com/dotnet/core/extensions/dependency-injection
- Sách: "Spring in Action" (Craig Walls), "Pro Spring 6" (Apress)
