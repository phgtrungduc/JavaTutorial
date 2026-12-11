# Spring Core: IoC, Bean, AOP và @Transactional — bản phân tích sâu

> Đọc trong khoảng 2,5–3 giờ. Bản đầy đủ: [01-ioc-di-bean.md](../04-spring-core/01-ioc-di-bean.md) và [02-aop-proxy-transaction.md](../04-spring-core/02-aop-proxy-transaction.md). Code chạy thử: [04-spring-core/examples/](../04-spring-core/examples/README.md). Mã nguồn trích trong file là **Spring Framework 6.2.19** (bản đi kèm Spring Boot 3.5.x mà repo đang dùng), lấy từ source jar trong `~/.m2`. Chỗ nào rút gọn đều ghi rõ.

Đây là file quan trọng nhất của vòng Spring. Gần như buổi phỏng vấn senior nào cũng có ít nhất một câu về vòng đời bean, constructor injection, self-invocation, propagation hoặc `UnexpectedRollbackException`. File chỉ giữ 13 chủ đề gần như chắc chắn bị hỏi, nhưng mỗi chủ đề đi tới tận mã nguồn để bạn trả lời được cả những câu follow-up "vì sao".

Cả file xoay quanh **một ý duy nhất**: *Spring đọc cấu hình thành bản vẽ, tạo bean theo một quy trình cố định, và ở cuối quy trình có thể thay bean của bạn bằng một proxy. Mọi "phép màu" như `@Transactional`, `@Async`, `@Cacheable` chỉ chạy khi lời gọi đi qua proxy đó.* Nửa đầu (mục 1–5) giải thích bean được tạo ra sao. Nửa sau (mục 6–13) giải thích proxy và transaction chạy ra sao. Nếu bạn nắm chắc ý này, phần lớn câu hỏi khó ở phía sau chỉ là hệ quả của nó.

## Mục lục

- [1. Container khởi động và vòng đời tạo bean](#1-container-khởi-động-và-vòng-đời-tạo-bean)
- [2. Dependency injection: 3 cách inject và cách Spring chọn bean](#2-dependency-injection-3-cách-inject-và-cách-spring-chọn-bean)
- [3. Bean scope và bài toán prototype trong singleton](#3-bean-scope-và-bài-toán-prototype-trong-singleton)
- [4. Circular dependency và three-level cache](#4-circular-dependency-và-three-level-cache)
- [5. Configuration full mode và lite mode](#5-configuration-full-mode-và-lite-mode)
- [6. AOP và proxy: JDK dynamic proxy, CGLIB, chuỗi interceptor](#6-aop-và-proxy-jdk-dynamic-proxy-cglib-chuỗi-interceptor)
- [7. Self-invocation: vì sao gọi nội bộ thì annotation không chạy](#7-self-invocation-vì-sao-gọi-nội-bộ-thì-annotation-không-chạy)
- [8. Transactional bên trong: interceptor, ThreadLocal và connection](#8-transactional-bên-trong-interceptor-threadlocal-và-connection)
- [9. Rollback rules: exception nào thì rollback](#9-rollback-rules-exception-nào-thì-rollback)
- [10. Propagation: đi từng loại bằng timeline connection](#10-propagation-đi-từng-loại-bằng-timeline-connection)
- [11. UnexpectedRollbackException](#11-unexpectedrollbackexception)
- [12. Isolation level và các anomaly](#12-isolation-level-và-các-anomaly)
- [13. Khi nào Transactional không chạy](#13-khi-nào-transactional-không-chạy)
- [Các câu hỏi nhanh](#các-câu-hỏi-nhanh)
- [Tự kiểm tra](#tự-kiểm-tra)

---

## 1. Container khởi động và vòng đời tạo bean

**Interviewer muốn kiểm tra gì.** Câu mở thường là "Mô tả lifecycle của một Spring bean" hoặc "`ApplicationContext` khởi động thế nào?". Người chỉ dùng Spring sẽ kể "constructor, `@PostConstruct`, `@PreDestroy`" rồi dừng. Người hiểu cơ chế sẽ nói được container đọc cấu hình thành bản vẽ (`BeanDefinition`) trước, rồi mới tạo từng bean qua ba pha: gọi constructor, inject dependency, khởi tạo. Họ cũng biết **proxy AOP được tạo ở pha nào**. Còn người từng debug production sẽ nhắc tới dòng log "not eligible for getting processed by all BeanPostProcessors", hay chuyện gọi method `@Transactional` trong `@PostConstruct` thì không có transaction. Mục này là nền cho mọi mục phía sau, nên đáng đọc chậm.

### 1.1. Bài toán cụ thể

**Trước hết, vì sao cần container?** Giả sử `OrderService` tự tạo dependency của nó bằng `private final PaymentGateway gateway = new StripeGateway();`. Cách viết này gây ba rắc rối. Muốn đổi sang VNPay thì phải sửa chính `OrderService`. Unit test sẽ gọi Stripe thật, vì không có chỗ nào để đưa mock vào. Và nếu mỗi class tự `new` một connection pool riêng thì không ai đóng chúng khi tắt ứng dụng.

**IoC (Inversion of Control, đảo ngược quyền điều khiển)** giải bài này bằng cách giao quyền tạo và nối các object cho một **container**. Class không tự tạo dependency nữa, quyền đó bị "đảo" sang container. **DI (Dependency Injection)** là cách hiện thực IoC phổ biến nhất: class chỉ **khai báo** nó cần gì (thường là tham số constructor), còn container **cung cấp** đúng thứ đó.

Giờ tới bài toán buộc bạn phải hiểu container bên trong. Xét một service quản lý đơn hàng:

```java
@Service
public class OrderService {
    private final OrderRepository repo;                 // constructor injection
    @Autowired private AuditService audit;              // field injection
    @Value("${order.max-qty}") private int maxQty;      // property

    public OrderService(OrderRepository repo) {
        this.repo = repo;
        System.out.println(audit + " " + maxQty);       // in ra "null 0"
    }

    @PostConstruct
    void warmUp() {
        importDefaultOrders();                          // method @Transactional của chính class
    }

    @Transactional
    public void importDefaultOrders() { /* ghi DB */ }
}
```

Có ba câu hỏi nghe rời rạc nhưng chung một gốc. Vì sao trong constructor, `audit` là `null` và `maxQty` là `0`? Vì sao `importDefaultOrders()` gọi từ `@PostConstruct` không có transaction? Và vì sao `context.getBean(OrderService.class).getClass()` in ra `OrderService$$SpringCGLIB$$0` chứ không phải `OrderService`? Cả ba đều trả lời được khi bạn biết container làm việc **theo thứ tự nào**, và đó là nội dung của 1.2.

### 1.2. Bên trong hoạt động thế nào — đi từng bước

Container làm việc theo hai giai đoạn lồng nhau. Giai đoạn A là khởi động cả container: đọc cấu hình, chuẩn bị công cụ, rồi tạo mọi bean. Giai đoạn B là quy trình tạo **một** bean, lặp lại cho từng bean bên trong giai đoạn A. Ta đi lần lượt.

**Cần nhớ:** `BeanDefinition`, `BeanFactoryPostProcessor`, `BeanPostProcessor`, ba pha instantiate / populate / initialize, và một ý: proxy AOP được tạo ở cuối bước khởi tạo bean, sau `@PostConstruct`.

**Câu trả lời ngắn mà interviewer chờ nghe: vòng đời một singleton bean có 8 bước theo đúng thứ tự sau.** Hãy thuộc danh sách này trước, phần còn lại của mục chỉ giải thích vì sao thứ tự lại như vậy:

1. **Gọi constructor** (instantiate). Constructor injection xảy ra ở đây.
2. **Inject field và setter, điền `@Value`** (populate).
3. **Gọi các callback "Aware"**: nếu bean implement `BeanNameAware`, `BeanFactoryAware`, `ApplicationContextAware`... thì được báo tên bean, container.
4. **Móc "trước khởi tạo" của các `BeanPostProcessor`**, trong đó có việc gọi `@PostConstruct`.
5. **`afterPropertiesSet()`** nếu bean implement `InitializingBean`.
6. **Init method tự khai báo** qua `@Bean(initMethod = "...")`.
7. **Móc "sau khởi tạo" của các `BeanPostProcessor`**: đây là chỗ bean có thể bị thay bằng **proxy**. Sau bước này bean được cất vào cache và sẵn sàng dùng.
8. **Khi đóng context**: `@PreDestroy`, rồi `DisposableBean.destroy()`, rồi `@Bean(destroyMethod = "...")`. Prototype bỏ qua bước này.

Một class dùng đủ các móc trên trông như sau. Số trong comment là số bước ở danh sách vừa rồi:

```java
@Component
public class LifecycleDemo implements BeanNameAware, InitializingBean, DisposableBean {
    private OrderRepository repo;

    public LifecycleDemo() { }                                        // (1) constructor
    @Autowired void setRepo(OrderRepository repo) { this.repo = repo; } // (2) setter injection
    @Override public void setBeanName(String name) { }                // (3) Aware
    @PostConstruct void postConstruct() { }                           // (4) do BPP gọi ở móc "trước khởi tạo"
    @Override public void afterPropertiesSet() { }                    // (5) InitializingBean
    // (6) initMethod chỉ khai báo được qua @Bean(initMethod = ...) nên không có ở đây
    // (7) không có code: auto-proxy creator chạy sau cùng, có thể trả về proxy thay cho object này
    @PreDestroy void preDestroy() { }                                 // (8a) khi đóng context
    @Override public void destroy() { }                               // (8b) DisposableBean
}
```

Đây cũng là câu trả lời cho câu hỏi "có mấy cách viết code khởi tạo và hủy bean": có **3 cách cho mỗi chiều**. Khởi tạo có `@PostConstruct`, `InitializingBean.afterPropertiesSet()` và `initMethod`. Hủy có `@PreDestroy`, `DisposableBean.destroy()` và `destroyMethod`. Thứ tự chạy của chúng đúng như thứ tự liệt kê. Phần follow-up ở 1.5 bàn nên chọn cách nào. Bây giờ ta đi vào bên trong để thấy vì sao thứ tự lại như vậy.

**Giai đoạn A: khởi động cả container. Spring đi qua 4 bước.**

**Bước 1 — Đọc cấu hình thành bản vẽ.** Chưa có object nào được tạo. Spring chỉ ghi lại cho mỗi bean một "bản vẽ" (*BeanDefinition*): class nào, scope gì, dùng constructor nào, method khởi tạo/hủy là gì. Trước khi "xây", Spring cho một nhóm object đặc biệt được sửa bản vẽ — gọi là *BeanFactoryPostProcessor* (BFPP). Việc quét `@ComponentScan`, `@Configuration`, `@Import` và nạp auto-configuration của Boot đều do một object trong nhóm này làm. Đây là khe **duy nhất** để sửa bản vẽ: thay `${...}` bằng giá trị thật, đánh dấu một bean là lazy, hay đăng ký thêm definition.

**Bước 2 — Dựng các trạm kiểm tra.** Spring tạo các *BeanPostProcessor* (BPP): mỗi cái là một trạm mà mọi bean tạo sau đó đều phải đi qua, và trạm được phép sửa bean hoặc thậm chí đổi bean thành object khác. Tiêm `@Autowired`/`@Value`, gọi `@PostConstruct`/`@PreDestroy`, bọc proxy cho `@Transactional` — tất cả xảy ra ở các trạm này.

⚠️ Hệ quả: bean nào bị tạo *trước* bước này (thường vì một BPP phụ thuộc vào nó) thì không qua đủ trạm → có thể mất `@Transactional` mà không báo lỗi (Sự cố 1, mục 1.4).

**Bước 3 — Tạo mọi singleton ngay lúc khởi động.** Spring duyệt mọi bản vẽ singleton không lazy và tạo từng bean (giai đoạn B bên dưới). Vì vậy thiếu bean hay sai cấu hình sẽ làm ứng dụng chết ngay lúc deploy, không đợi request đầu tiên (**fail-fast**).

**Bước 4 — Lỗi thì dọn dẹp.** Một bean lỗi là cả quá trình khởi động bị hủy, các bean đã tạo bị hủy theo thứ tự ngược — vì thế log lỗi khởi động hay có dòng `@PreDestroy` của bean chẳng liên quan.

> 📎 **Để tra mã nguồn (không cần thuộc):** bước 1 = `obtainFreshBeanFactory` + `invokeBeanFactoryPostProcessors` (class chính: `ConfigurationClassPostProcessor`); bước 2 = `registerBeanPostProcessors` — ba trạm chính: `AutowiredAnnotationBeanPostProcessor` (`@Autowired`, `@Value`), `CommonAnnotationBeanPostProcessor` (`@PostConstruct`, `@PreDestroy`, `@Resource`), `AnnotationAwareAspectJAutoProxyCreator` (tạo proxy); bước 3 = `finishBeanFactoryInitialization` → `preInstantiateSingletons`; bước 4 = khối `catch` → `destroyBeans`.

**Nếu muốn nhìn 4 bước này trong mã nguồn:** Mọi `ApplicationContext`, kể cả context mà Spring Boot tạo trong `SpringApplication.run`, đều khởi động qua cùng một method là `refresh()`. Method này là một **template method**: nó cố định thứ tự các bước, còn từng loại context có thể tùy biến một vài bước bên trong. Dưới đây là phần lõi, nguyên văn. Đây là phần để đối chiếu, không cần nhớ; chỉ cần nhận ra 4 dòng có comment tiếng Việt ứng với 4 bước ở trên:

```java
// AbstractApplicationContext.refresh() — Spring 6.2 (rút gọn: bỏ lock, StartupStep, phần finally)
prepareRefresh();
ConfigurableListableBeanFactory beanFactory = obtainFreshBeanFactory();   // tạo BeanFactory, nạp BeanDefinition ban đầu
prepareBeanFactory(beanFactory);
try {
    postProcessBeanFactory(beanFactory);
    // Invoke factory processors registered as beans in the context.
    invokeBeanFactoryPostProcessors(beanFactory);  // sửa/bổ sung bản vẽ; chưa có bean nghiệp vụ nào
    // Register bean processors that intercept bean creation.
    registerBeanPostProcessors(beanFactory);       // dựng các "trạm kiểm tra" mà mọi bean sẽ đi qua
    initMessageSource();
    initApplicationEventMulticaster();
    onRefresh();                                  // Boot: tạo embedded Tomcat ở đây
    registerListeners();
    // Instantiate all remaining (non-lazy-init) singletons.
    finishBeanFactoryInitialization(beanFactory); // tạo mọi singleton: giai đoạn B chạy ở đây
    finishRefresh();                              // start Lifecycle bean, publish ContextRefreshedEvent
}
catch (RuntimeException | Error ex) {
    destroyBeans();                               // hủy các singleton đã tạo để không rò tài nguyên
    cancelRefresh(ex);
    throw ex;
}
```

> 💡 **Hình dung đời thường**: xây một khu nhà. Kiến trúc sư vẽ toàn bộ bản vẽ trước (`BeanDefinition`). Ban thẩm định được phép sửa bản vẽ (BFPP). Sau đó mới tuyển các tổ kiểm tra chất lượng (BPP). Cuối cùng mới xây từng căn, và căn nào cũng phải đi qua tất cả các tổ kiểm tra đó.

**Giai đoạn B: tạo một bean.** Khi bước 3 xin bean `orderService`, Spring tra cache singleton trước. Chưa có thì nó ghi tên bean vào **danh sách "đang tạo"** (mục 4 sẽ dùng lại danh sách này để phát hiện vòng lặp), rồi gọi vào method tạo bean thật sự. Phần lõi của method đó, đã đánh số các bước để dễ theo dõi:

```java
// AbstractAutowireCapableBeanFactory.doCreateBean — Spring 6.2 (rút gọn)
instanceWrapper = createBeanInstance(beanName, mbd, args);        // (1) gọi constructor
Object bean = instanceWrapper.getWrappedInstance();
applyMergedBeanDefinitionPostProcessors(mbd, beanType, beanName); // (2) thu thập metadata @Autowired/@PostConstruct

boolean earlySingletonExposure = (mbd.isSingleton() && this.allowCircularReferences &&
        isSingletonCurrentlyInCreation(beanName));
if (earlySingletonExposure) {
    addSingletonFactory(beanName, () -> getEarlyBeanReference(beanName, mbd, bean)); // (3) tầng 3, mục 4
}
Object exposedObject = bean;
populateBean(beanName, mbd, instanceWrapper);                     // (4) field/setter injection, @Value
exposedObject = initializeBean(beanName, exposedObject, mbd);     // (5) Aware, init, BPP → có thể là PROXY
...
registerDisposableBeanIfNecessary(beanName, bean, mbd);          // (6) ghi nhớ để gọi destroy khi đóng
return exposedObject;
```

Đọc đoạn này, bạn sẽ thấy ba pha nổi tiếng hiện ra rõ ràng:

- **Instantiate (bước 1):** gọi constructor. Constructor injection xảy ra ở đây, vì dependency là tham số của constructor.
- **Populate (bước 4):** gán các field `@Autowired`, gọi setter `@Autowired`, điền giá trị `@Value`. Bước này chạy **sau** constructor, nên lúc constructor đang chạy thì các field này chưa có giá trị. Đó là câu trả lời cho câu hỏi đầu tiên ở 1.1: `audit` là `null`, `maxQty` là `0`.
- **Initialize (bước 5):** gọi các callback khởi tạo và cho mọi BPP xử lý bean. Kết quả của bước này là thứ được trả ra ngoài, và nó **có thể là một object khác** với object vừa `new`, cụ thể là một proxy.

Bước 2 và bước 3 là việc chuẩn bị. Bước 2 cho các BPP quét class trước để biết field nào cần inject, method nào là `@PostConstruct`. Bước 3 cất một "lối thoát" phòng khi có vòng lặp phụ thuộc, mục 4 sẽ giải thích kỹ. Bước 6 ghi nhớ bean để gọi destroy khi đóng context.

> 📎 **Để tra mã nguồn (không cần thuộc):** đường đi của lời xin bean: `getBean` → `doGetBean` → `getSingleton(name, factory)` (ghi tên vào `singletonsCurrentlyInCreation`) → `createBean` → `doCreateBean`. Ba pha: `createBeanInstance` (instantiate), `populateBean` (populate), `initializeBean` (initialize).

**Proxy ra đời ở đâu trong bước 5?** Nhìn vào bên trong bước initialize. Đoạn lõi chỉ có năm dòng, nhưng thứ tự của chúng quyết định rất nhiều hành vi bạn sẽ gặp:

```java
// AbstractAutowireCapableBeanFactory.initializeBean — Spring 6.2 (nguyên văn phần lõi)
invokeAwareMethods(beanName, bean);                                   // BeanNameAware, BeanFactoryAware...
Object wrappedBean = bean;
wrappedBean = applyBeanPostProcessorsBeforeInitialization(wrappedBean, beanName); // @PostConstruct chạy ở đây
invokeInitMethods(beanName, wrappedBean, mbd);                        // afterPropertiesSet(), initMethod
wrappedBean = applyBeanPostProcessorsAfterInitialization(wrappedBean, beanName);  // auto-proxy creator
return wrappedBean;
```

Mỗi BPP có hai móc: móc **before-init** chạy **trước** các init method, và móc **after-init** chạy **sau**. `@PostConstruct` thực chất được một BPP (trạm xử lý annotation chuẩn) gọi ở móc "before". Còn proxy được tạo ở móc "after", dòng gần cuối. Nghĩa là khi `@PostConstruct` chạy, proxy **chưa tồn tại**. Đây là câu trả lời cho câu hỏi thứ hai ở 1.1.

BPP tạo proxy ở móc "after" thường được gọi là **auto-proxy creator** — "trạm tạo proxy". Logic của nó như sau:

```java
// AbstractAutoProxyCreator — Spring 6.2 (rút gọn)
public Object postProcessAfterInitialization(Object bean, String beanName) {
    Object cacheKey = getCacheKey(bean.getClass(), beanName);
    if (this.earlyBeanReferences.remove(cacheKey) != bean) {   // đã bọc sớm vì vòng lặp thì thôi
        return wrapIfNecessary(bean, beanName, cacheKey);
    }
    return bean;
}

protected Object wrapIfNecessary(Object bean, String beanName, Object cacheKey) {
    ...
    // Create proxy if we have advice.
    Object[] specificInterceptors = getAdvicesAndAdvisorsForBean(bean.getClass(), beanName, null);
    if (specificInterceptors != DO_NOT_PROXY) {
        Object proxy = createProxy(bean.getClass(), beanName, specificInterceptors,
                new SingletonTargetSource(bean));
        return proxy;                     // từ giờ container giữ PROXY, không giữ object gốc
    }
    return bean;
}
```

Đọc theo hai method:

- **Method thứ hai hỏi một câu: bean này có cần proxy không?** Nó tìm các **advisor** khớp với bean. Advisor là cặp "điều kiện chọn method + đoạn code cần chèn vào", ví dụ "method có `@Transactional`" đi kèm "mở và đóng transaction" (mục 6 nói kỹ hơn). Nếu không advisor nào khớp, bean được trả về nguyên vẹn. Nếu có, nó tạo một proxy bọc bean gốc và trả proxy đó về. Từ lúc này container giữ proxy chứ không giữ object gốc nữa. Đây là câu trả lời cho câu hỏi thứ ba ở 1.1: `getClass()` in ra tên class CGLIB.
- **Method thứ nhất (móc after-init) có thêm một phép kiểm tra.** Nếu bean đã được bọc proxy **sớm** vì nằm trong vòng lặp phụ thuộc (mục 4), nó không bọc lần hai. Trường hợp bình thường thì bỏ qua dòng này.

> 📎 **Để tra mã nguồn (không cần thuộc):** hai móc của BPP là `postProcessBeforeInitialization` / `postProcessAfterInitialization`; trạm gọi `@PostConstruct` là `CommonAnnotationBeanPostProcessor`; trạm tạo proxy là `AbstractAutoProxyCreator` (lớp con trong Boot: `AnnotationAwareAspectJAutoProxyCreator`), với `wrapIfNecessary` → `getAdvicesAndAdvisorsForBean` → `createProxy`; danh sách bean đã bọc sớm là field `earlyBeanReferences`.

**Giờ đi qua `OrderService` ở 1.1 với giá trị thật.** Bảng dưới đây tổng hợp lại toàn bộ giai đoạn B cho đúng ví dụ đó, để bạn thấy từng câu hỏi ở 1.1 được trả lời ở bước nào:

| Bước | Spring đang làm gì | Trạng thái object | Giải thích |
|---|---|---|---|
| 1 | Gọi constructor: `new OrderService(repoProxy)` | `repo` đã có, `audit = null`, `maxQty = 0` | Constructor injection xảy ra ngay khi gọi constructor. Field injection chưa chạy nên `println` in `null 0`. |
| 2 | Các BPP quét class lấy metadata | Như trên | Trạm `@Autowired` ghi nhớ "field `audit` cần `@Autowired`, field `maxQty` cần `@Value`". Trạm annotation chuẩn ghi nhớ `warmUp` là `@PostConstruct`. |
| 3 | Cất "lối thoát" cho vòng lặp | Như trên | Cất một factory vào tầng 3 phòng khi có vòng lặp (mục 4). Việc này rẻ, chưa tạo gì. |
| 4 | Populate: trạm `@Autowired` điền field | `audit` = bean `AuditService`, `maxQty = 500` | Field/setter injection và `@Value` xảy ra ở đây. Đúng vậy: chính `@Autowired` cũng chỉ là việc của một BPP. |
| 5 | Gọi các Aware callback | Như trên | Nếu bean implement `BeanNameAware`, `BeanFactoryAware`... thì được báo tên bean, factory. |
| 6 | Các BPP chạy móc before-init | Như trên | Trạm annotation chuẩn gọi `warmUp()`. Bên trong, `this` là **object gốc**, chưa có proxy, nên `importDefaultOrders()` chạy **không có transaction**. |
| 7 | Gọi init method | Như trên | Gọi `InitializingBean.afterPropertiesSet()`, rồi `@Bean(initMethod=...)` nếu có. |
| 8 | Các BPP chạy móc after-init | Trả về `OrderService$$SpringCGLIB$$0` | Auto-proxy creator thấy method có `@Transactional` (có advisor khớp) nên tạo proxy bọc object gốc. |
| 9 | Cất bean vào cache singleton | Proxy nằm trong cache singleton | Từ giờ ai inject `OrderService` đều nhận **proxy**, và `getBean(...).getClass()` in tên class CGLIB. |
| Khi đóng | Hủy các singleton | | Gọi `@PreDestroy`, rồi `DisposableBean.destroy()`, rồi destroy-method, theo thứ tự ngược với thứ tự phụ thuộc. **Prototype không được gọi destroy**, vì container không giữ tham chiếu tới prototype sau khi giao đi. |

> 📎 **Để tra mã nguồn (không cần thuộc):** cột "Spring đang làm gì" theo thứ tự: `createBeanInstance`, `applyMergedBeanDefinitionPostProcessors`, `addSingletonFactory`, `populateBean` → `AutowiredAnnotationBeanPostProcessor.postProcessProperties`, `invokeAwareMethods`, `applyBeanPostProcessorsBeforeInitialization`, `invokeInitMethods`, `applyBeanPostProcessorsAfterInitialization` → `wrapIfNecessary`, `addSingleton` (vào `singletonObjects`), `destroySingletons`.

Chạy `BeanLifecycleTest`, bạn sẽ thấy đúng thứ tự này in ra console: `constructor → setter injection → BeanNameAware → BPP.postProcessBeforeInitialization → @PostConstruct → afterPropertiesSet → BPP.postProcessAfterInitialization → @PreDestroy → destroy`.

Có một chi tiết nhỏ trong output đó dễ làm bạn thắc mắc: BPP tự viết (không có `@Order`) lại chạy **trước** `@PostConstruct`, dù `@PostConstruct` cũng do một BPP gọi. Lý do là trạm gọi `@PostConstruct` thuộc nhóm BPP "nội bộ", và khi đăng ký BPP, Spring đưa nhóm nội bộ này xuống **cuối** danh sách.

> 📎 **Để tra mã nguồn (không cần thuộc):** `CommonAnnotationBeanPostProcessor` là BPP "nội bộ" vì implement `MergedBeanDefinitionPostProcessor`; việc sắp xếp nằm ở `PostProcessorRegistrationDelegate`.

### 1.3. Vì sao thiết kế như vậy — trade-off

**Vì sao tách "bản vẽ" (`BeanDefinition`) khỏi "ngôi nhà" (bean)?** Vì nhiều quyết định chỉ đưa ra được khi đã nhìn thấy **toàn bộ** cấu hình. Ví dụ `@ConditionalOnMissingBean` của Boot cần biết người dùng đã tự khai báo bean cùng loại chưa, trước khi quyết định có tạo bean mặc định hay không. `${db.url}` cần được thay bằng giá trị thật trước khi tạo `DataSource`. `@Profile` có thể loại bỏ cả một nhóm bean. Nếu Spring tạo bean ngay khi đọc thấy annotation thì không còn chỗ nào để làm những việc này. Cái giá là khởi động chậm hơn một chút, và mô hình khó hiểu hơn với người mới.

**Vì sao tạo mọi singleton ngay lúc khởi động (eager)?** Để **fail-fast**: thiếu bean, vòng lặp phụ thuộc, sai property thì ứng dụng không lên được ngay trên CI hoặc lúc deploy, thay vì nổ ở request đầu tiên trên production. Cái giá là thời gian khởi động. Nếu cần khởi động nhanh, Boot 2.2+ có `spring.main.lazy-initialization=true` để tạo bean khi lần đầu cần tới. Cách này hợp với môi trường dev hoặc serverless, nhưng lỗi cấu hình của một bean chỉ lộ khi có request chạm tới bean đó, và request đầu tiên sẽ chậm hơn.

**Vì sao proxy được tạo ở bước sau cùng (after-initialization) chứ không phải ngay sau constructor?** Vì proxy cần bọc một **object gốc đã hoàn chỉnh**: mọi dependency đã inject, init method đã chạy. Nếu bọc quá sớm, init method có thể chạy trên một bean mà các BPP khác chưa xử lý xong, ví dụ BPP bind `@ConfigurationProperties`. Cái giá là "lỗ hổng" ở bước 6: trong `@PostConstruct`, proxy chưa có. Ngoại lệ duy nhất là khi có vòng lặp phụ thuộc: khi đó proxy buộc phải được tạo **sớm**, ngay lúc bean khác xin tham chiếu (mục 4). Đó cũng là lý do móc after-init phải kiểm tra "bean này đã bọc sớm chưa" để không bọc lần hai.

**Vì sao mở rộng bằng BPP/BFPP thay vì viết cứng vào lõi container?** Vì nhờ vậy, các tính năng như `@Autowired`, `@PostConstruct`, `@Transactional`, `@Async`, `@ConfigurationProperties` đều được hiện thực *bên ngoài* lõi container, bằng chính các điểm móc này. Lõi container vì thế nhỏ và ổn định, còn tính năng mới chỉ là thêm BPP. Bạn cũng có thể tự viết BPP. `BeanLifecycleTest` có gợi ý thử trả về một object khác ở móc after-init, để thấy các bean khác nhận được chính object đó chứ không phải bean gốc.

**`BeanFactory` khác `ApplicationContext` thế nào?** `BeanFactory` là container tối giản: chỉ tạo bean một cách **lười** khi ai đó gọi `getBean`, và không tự đăng ký BPP. `ApplicationContext` mở rộng nó, thêm toàn bộ quy trình `refresh()` ở trên (tự phát hiện và đăng ký BFPP, BPP, tạo singleton sớm), cộng thêm event, i18n, `Environment` và profile. Trong thực tế bạn luôn dùng `ApplicationContext`. `BeanFactory` chỉ còn ý nghĩa như interface lõi.

> 💡 **Liên hệ .NET**: `builder.Services.AddScoped<...>()` tương ứng với giai đoạn "bản vẽ" (mỗi lần đăng ký tạo một `ServiceDescriptor`), còn `builder.Build()` tương ứng với `refresh()`. Có hai khác biệt. .NET tạo service một cách lười khi resolve lần đầu (trừ khi bật `ValidateOnBuild`), còn Spring tạo singleton ngay. Và .NET không có khái niệm BPP thay bean bằng proxy, nên không có "phép màu" kiểu `@Transactional`.

### 1.4. Khi chạy thật (production): lỗi hay gặp, triệu chứng, cách phát hiện, cách sửa

**Sự cố 1: `@Transactional` im lặng không chạy vì bean bị tạo quá sớm.** Triệu chứng là dữ liệu không rollback dù có exception, và chỉ xảy ra ở một service cụ thể nào đó. Log khởi động ở mức INFO có một dòng như sau:

```
Bean 'orderService' of type [com.example.OrderService] is not eligible for getting processed by all
BeanPostProcessors (for example: not eligible for auto-proxying)
```

Dòng log này nói rằng `orderService` đã được tạo trước khi đủ mặt các BPP, nên auto-proxy creator chưa kịp xử lý nó. Chuyện xảy ra như sau: có một BPP hoặc BFPP nào đó inject `OrderService`, trực tiếp hoặc bắc cầu qua bean khác. Để tạo BPP đó ở bước 2 của giai đoạn A (dựng trạm kiểm tra), Spring buộc phải tạo `OrderService` trước, vào lúc auto-proxy creator có thể còn chưa được đăng ký. Kết quả là `OrderService` không có proxy.

Để chẩn đoán, tìm dòng log trên rồi lần ngược xem BPP hoặc BFPP nào kéo `OrderService` vào. Xác nhận bằng `AopUtils.isAopProxy(ctx.getBean(OrderService.class))`: nếu trả `false` thì đúng là không có proxy. Cách sửa có hai hướng. Thứ nhất, BPP và BFPP không nên inject bean nghiệp vụ. Nếu buộc phải dùng, inject `ObjectProvider<OrderService>` hoặc đặt `@Lazy` để trì hoãn việc tạo. Thứ hai, method `@Bean` trả về BFPP phải là `static`. Nếu quên, Spring sẽ log một dòng INFO "*@Bean method ... is non-static and returns an object assignable to Spring's BeanFactoryPostProcessor interface*" để nhắc bạn.

**Sự cố 2: logic khởi động cần transaction lại nằm trong `@PostConstruct`.** Triệu chứng là dữ liệu mặc định nạp lúc khởi động bị lưu nửa vời khi có lỗi, hoặc gặp `LazyInitializationException` vì không có session Hibernate. Nguyên nhân chính là bước 6 trong bảng trace: lúc `@PostConstruct` chạy, `this` là object gốc và chưa có proxy, và lời gọi tới method `@Transactional` lại là gọi nội bộ (self-invocation, mục 7). Cách sửa: chuyển logic sang `ApplicationRunner`/`CommandLineRunner`, hoặc `@EventListener(ApplicationReadyEvent.class)` đặt ở một bean khác. Những móc này chạy sau khi context khởi động xong, lúc mọi proxy đã sẵn sàng. Một cách khác là dùng `TransactionTemplate` ngay trong `@PostConstruct`, vì nó mở transaction bằng code chứ không cần proxy.

**Sự cố 3: khởi động chậm mà không biết bean nào chậm.** Spring Boot 2.4+ có cơ chế `ApplicationStartup` để đo việc này. Chạy ứng dụng với `app.setApplicationStartup(new BufferingApplicationStartup(2048))` và bật endpoint `/actuator/startup`, bạn sẽ nhận được danh sách các bước `spring.beans.instantiate` kèm thời gian tạo của từng bean. Thủ phạm hay gặp là một bean gọi HTTP hoặc nạp cache lớn trong `@PostConstruct`. Hãy chuyển việc đó sang chạy bất đồng bộ sau `ApplicationReadyEvent`.

### 1.5. Chuỗi follow-up interviewer hay hỏi tiếp

**"IoC và DI khác nhau thế nào?"** IoC là nguyên lý: giao quyền tạo và điều phối object cho framework. DI là một kỹ thuật cụ thể để hiện thực nguyên lý đó, trong đó container đưa dependency vào object. IoC còn có những dạng khác: service locator (code tự gọi `context.getBean(...)`), template method hay callback (`JdbcTemplate` gọi lại `RowMapper` của bạn), hoặc event. Service locator bị coi là anti-pattern trong code nghiệp vụ, vì dependency bị giấu trong thân method thay vì lộ ra ở constructor. Cũng đừng nhầm DI với **Dependency Inversion Principle** (chữ D trong SOLID): DIP là nguyên lý thiết kế "phụ thuộc vào abstraction, không phụ thuộc vào implementation", còn DI là cơ chế đưa dependency vào.

**"Vì sao trong constructor, field `@Autowired` lại `null`?"** Vì field injection xảy ra ở pha populate, tức **sau** khi constructor đã chạy xong (bước 1 và bước 4 trong bảng). Đây là thêm một lý do để dùng constructor injection: dependency có sẵn ngay bên trong constructor.

**"Proxy AOP được tạo lúc nào, bởi ai?"** Ở móc after-init của `BeanPostProcessor`, bởi auto-proxy creator, tức là sau cả `@PostConstruct` và `afterPropertiesSet`. Nếu bean nằm trong một vòng lặp phụ thuộc thì proxy có thể được tạo sớm hơn, vào lúc một bean khác xin tham chiếu tới nó (mục 4). (Nói thêm được tên `AbstractAutoProxyCreator` / `postProcessAfterInitialization` thì là điểm cộng.)

**"`@PostConstruct`, `afterPropertiesSet`, init-method khác nhau gì? Nên dùng cái nào?"** Cả ba cùng một mục đích: chạy code khởi tạo sau khi đã inject xong. Chúng khác nhau ở nguồn gốc và thứ tự chạy. `@PostConstruct` là annotation chuẩn Jakarta, được BPP gọi ở pha before-init, nên chạy đầu tiên. Tiếp theo là `afterPropertiesSet()`, một interface của Spring, dùng nó thì code của bạn bị dính vào Spring. Cuối cùng là init-method, khai báo bên ngoài class (`@Bean(initMethod = ...)`), hợp với class thư viện mà bạn không sửa được. Code ứng dụng nên dùng `@PostConstruct`. Lưu ý Boot 3 dùng `jakarta.annotation.PostConstruct`, vì gói `javax.annotation` đã bị gỡ khỏi JDK từ Java 11.

**"BeanFactoryPostProcessor và BeanPostProcessor khác nhau thế nào? Cho ví dụ."** Khác nhau ở đối tượng mà chúng sửa. BFPP sửa **bản vẽ** (`BeanDefinition`), và chạy một lần trước khi bất kỳ bean thường nào được tạo. Ví dụ: BFPP thay các `${...}` bằng giá trị thật; BFPP xử lý `@Configuration`, `@ComponentScan`, `@Import` — cái này còn thuộc một biến thể của BFPP được phép đăng ký **thêm** definition mới. Còn BPP can thiệp vào **từng bean đã tạo**, quanh bước init, và được phép **trả về một object khác** thay cho bean. Ví dụ: trạm xử lý `@Autowired`, trạm gọi `@PostConstruct`, auto-proxy creator, trạm xử lý `@Async`. (Nói thêm được vài tên class cụ thể thì là điểm cộng: `PropertySourcesPlaceholderConfigurer`, `ConfigurationClassPostProcessor` — một `BeanDefinitionRegistryPostProcessor`, `AutowiredAnnotationBeanPostProcessor`.)

**"Vì sao method `@Bean` trả về BFPP nên là `static`?"** Vì BFPP phải được tạo ở bước 1 của giai đoạn A, rất sớm. Nếu method không static, Spring phải tạo instance của class `@Configuration` chứa nó trước thì mới gọi được method. Class config khi đó bị tạo lúc các BPP chưa được đăng ký, nên mọi `@Autowired`, `@Value`, `@PostConstruct` trong class config đó không được xử lý. Method `static` thì gọi được mà không cần instance, nên tránh được chuyện này.

**"Một bean ném exception trong `@PostConstruct` thì sao?"** Spring bọc exception đó thành `BeanCreationException`. `refresh()` bắt nó ở khối `catch`, hủy các singleton đã tạo (bạn sẽ thấy `@PreDestroy` của chúng chạy), rồi ném tiếp. Ứng dụng không khởi động được. Đây là hành vi fail-fast mong muốn chứ không phải lỗi.

**"Prototype bean có đi qua đủ lifecycle không?"** Có, từ constructor tới móc after-init, nên prototype vẫn có thể được bọc proxy. Nhưng prototype **không có destroy callback**: container tạo xong là giao cho người dùng và không giữ tham chiếu nữa. Nếu prototype giữ tài nguyên như file hay connection thì người dùng phải tự đóng.

### 1.6. Trả lời mẫu

**Bản 30 giây.** *"Khi `refresh()`, Spring đọc cấu hình thành `BeanDefinition`, cho các `BeanFactoryPostProcessor` sửa bản vẽ, đăng ký các `BeanPostProcessor`, rồi mới tạo mọi singleton. Với mỗi bean, nó gọi constructor, inject field và setter, gọi các Aware callback, chạy móc before-init của các BPP (trong đó có `@PostConstruct`), rồi `afterPropertiesSet` và init-method, và cuối cùng là móc after-init. Ở bước cuối này, auto-proxy creator thay bean bằng proxy nếu bean có `@Transactional` hay aspect. Khi đóng context thì chạy `@PreDestroy`, `destroy()`, destroy-method. Riêng prototype thì không được destroy."*

**Bản 2 phút.** *"Tôi chia làm hai giai đoạn. Giai đoạn đầu là của cả container, trong `refresh()`: đọc component scan, `@Configuration` và auto-config thành `BeanDefinition`, chạy các BFPP để sửa bản vẽ (ví dụ thay `${...}`, xử lý `@Import`), đăng ký các BPP, rồi tạo mọi singleton không lazy. Nhờ tạo sớm như vậy mà lỗi cấu hình lộ ra ngay lúc khởi động.*

*Giai đoạn thứ hai là của từng bean, qua ba pha. Instantiate gọi constructor, đây là chỗ constructor injection xảy ra. Populate làm field và setter injection, và việc này cũng do một BPP đảm nhận. Initialize gọi Aware, BPP before-init (có `@PostConstruct`), init method, rồi BPP after-init. Ở bước cuối, auto-proxy creator tìm advisor khớp với bean và trả về proxy CGLIB, nên container giữ proxy chứ không giữ object gốc.*

*Hiểu thứ tự này giải thích được ba hiện tượng thực tế. Trong constructor, field `@Autowired` còn null. Trong `@PostConstruct`, proxy chưa có nên gọi method `@Transactional` không có transaction, tôi dùng `ApplicationRunner` thay thế. Và bean nào bị một BPP phụ thuộc vào thì bị tạo quá sớm, mất proxy, log có dòng 'not eligible for auto-proxying'."*

▶ Chạy thử: `mvn -q -f 04-spring-core/examples/pom.xml test -Dtest=BeanLifecycleTest` — in đúng thứ tự constructor → setter → Aware → BPP before → `@PostConstruct` → `afterPropertiesSet` → BPP after → destroy; prototype không được gọi destroy.

📖 Bản full: [Phần 1](../04-spring-core/01-ioc-di-bean.md#phần-1-ioc-và-di-là-gì), [Phần 2](../04-spring-core/01-ioc-di-bean.md#phần-2-beanfactory-vs-applicationcontext), [Phần 8](../04-spring-core/01-ioc-di-bean.md#phần-8-bean-lifecycle-chi-tiết), [Phần 9](../04-spring-core/01-ioc-di-bean.md#phần-9-beanpostprocessor-vs-beanfactorypostprocessor)

---

## 2. Dependency injection: 3 cách inject và cách Spring chọn bean

**Interviewer muốn kiểm tra gì.** Câu "Có những kiểu injection nào, bạn chọn kiểu nào, vì sao?" gần như chắc chắn gặp. Trả lời "vì Spring khuyên dùng constructor injection" là mức dùng được. Mức hiểu cơ chế phải nêu được lý do kỹ thuật cụ thể: tính bất biến, bảo đảm của Java Memory Model, khả năng phát hiện vòng lặp. Câu nối tiếp thường là "có hai bean cùng kiểu thì Spring inject cái nào?". Interviewer muốn xem bạn có biết thứ tự `@Qualifier` → `@Primary` → tên, và có biết dùng `List<T>` hay `Map<String, T>` để làm Strategy pattern không.

### 2.1. Bài toán cụ thể

Xét một service đặt lệnh viết theo kiểu field injection:

```java
@Service
public class OrderService {
    @Autowired private OrderRepository repo;
    @Autowired private PaymentGateway gateway;       // có 2 implementation: VnpayGateway, MomoGateway
    @Autowired private RiskService risk;
    @Autowired private NotificationService notifier;
    @Autowired private PricingService pricing;
    @Autowired private AuditService audit;
    @Autowired private CustomerService customers;
    @Autowired private InventoryService inventory;   // 8 dependency, nhìn vẫn "gọn"
}
```

Đoạn code này để lộ ba vấn đề, lần lượt từ dễ thấy tới khó thấy. Thứ nhất, unit test phải dựng cả Spring context, hoặc dùng reflection (`ReflectionTestUtils.setField`) để đưa mock vào, vì class không có constructor nào nhận dependency. Thứ hai, ứng dụng không khởi động được, với lỗi `NoUniqueBeanDefinitionException: expected single matching bean but found 2: vnpayGateway,momoGateway`, vì Spring không biết chọn gateway nào. Thứ ba, khó thấy nhất: một class có 8 dependency là class đang làm quá nhiều việc, nhưng field injection làm nó trông vô hại.

### 2.2. Bên trong hoạt động thế nào — đi từng bước

**Cần nhớ:** 3 cách inject (constructor, setter, field), `@Qualifier`, `@Primary`, injection point, `NoUniqueBeanDefinitionException`, `ObjectProvider`.

**Spring có đúng 3 cách đưa dependency vào bean.** Đây là câu trả lời đầu tiên interviewer chờ nghe, nên hãy kể đủ cả ba trước khi bàn chuyện chọn cái nào. Cùng một dependency `OrderRepository`, ba cách viết như sau:

```java
// Cách 1 — Constructor injection: dependency là tham số constructor (khuyên dùng)
@Service
public class OrderService {
    private final OrderRepository repo;                 // final được
    public OrderService(OrderRepository repo) {         // 1 constructor duy nhất → không cần @Autowired (Spring 4.3+)
        this.repo = repo;
    }
}

// Cách 2 — Setter injection: Spring gọi setter có @Autowired sau khi đã new object
@Service
public class OrderService {
    private OrderRepository repo;                       // không final được
    @Autowired
    public void setRepo(OrderRepository repo) { this.repo = repo; }
}

// Cách 3 — Field injection: Spring gán thẳng vào field bằng reflection
@Service
public class OrderService {
    @Autowired private OrderRepository repo;            // không final, không có cách nào truyền mock ngoài reflection
}
```

**Dependency được đưa vào ở bước nào?** Ba cách này ứng với hai pha khác nhau của quy trình tạo bean ở mục 1. Constructor injection xảy ra ngay lúc tạo object (pha instantiate). Setter và field injection xảy ra sau đó, ở pha populate, do cùng một `BeanPostProcessor` thực hiện. Khác biệt về thời điểm này kéo theo mọi khác biệt về hệ quả:

| Kiểu | Xảy ra ở bước nào | Hệ quả |
|---|---|---|
| Constructor | Instantiate: Spring chọn constructor, resolve từng tham số rồi gọi `new`. Từ Spring 4.3, nếu class chỉ có một constructor thì không cần `@Autowired`. | Object sinh ra đã đủ dependency, và field khai báo được `final`. |
| Setter | Populate: trạm `@Autowired` (một BPP) gọi các setter có `@Autowired`. | Có một khoảng thời gian object đã tồn tại mà dependency còn `null`. |
| Field | Populate: cùng trạm đó gán thẳng vào field bằng reflection (`Field.setAccessible(true)`). | Giống setter, thêm nữa là ngoài reflection ra thì không có cách nào đưa dependency vào. |

> 📎 **Để tra mã nguồn (không cần thuộc):** instantiate = `createBeanInstance`; populate = `populateBean` → `AutowiredAnnotationBeanPostProcessor.postProcessProperties`.

**Spring chọn bean thế nào khi có nhiều ứng viên?** Với mỗi chỗ cần inject (gọi là **injection point**, ví dụ một tham số constructor), Spring làm hai bước.

Bước đầu là **lọc**. Spring tìm mọi bean khớp **kiểu**, có xét cả generic, nên `Repository<Order>` và `Repository<Customer>` được coi là hai kiểu khác nhau. Nếu injection point có `@Qualifier`, các ứng viên không khớp qualifier bị loại luôn ở bước này.

Bước thứ hai là **chọn**, chỉ chạy khi sau khi lọc vẫn còn nhiều hơn một ứng viên. Khi đó Spring xét lần lượt từng tiêu chí và dừng ngay khi có kết quả. Đoạn dưới đây giữ nguyên các comment gốc của Spring vì chúng đánh số rõ thứ tự:

```java
// DefaultListableBeanFactory.determineAutowireCandidate — Spring 6.2 (rút gọn, giữ nguyên các comment)
// Step 1: check primary candidate
String primaryCandidate = determinePrimaryCandidate(candidates, requiredType);
if (primaryCandidate != null) return primaryCandidate;          // có @Primary thì chọn luôn
// Step 2a: match bean name against declared dependency name
for (String beanName : candidates.keySet())
    if (matchesBeanName(beanName, descriptor.getDependencyName())) return beanName;  // tên field/tham số trùng tên bean
// Step 2b: match bean name against qualifier-suggested name
...
// Step 3: check highest priority candidate
String priorityCandidate = determineHighestPriorityCandidate(candidates, requiredType);  // @Priority cao nhất
...
// Step 4: pick unique default-candidate
...
```

Thứ tự ưu tiên vậy là: bean có `@Primary`, rồi bean có tên trùng với tên field hoặc tên tham số, rồi bean có `@Priority` cao nhất. Không tiêu chí nào quyết được thì Spring ném `NoUniqueBeanDefinitionException`.

> 📎 **Để tra mã nguồn (không cần thuộc):** bước lọc nằm trong `DefaultListableBeanFactory.doResolveDependency`; bước chọn là `determineAutowireCandidate`.

**Đi qua ví dụ với giá trị thật.** Có hai bean `vnpayGateway` và `momoGateway`, cùng implement `PaymentGateway`. Bảng dưới đây cho thấy kết quả với từng cách khai báo injection point:

| Injection point | Ứng viên sau khi lọc kiểu + qualifier | Bước quyết định | Kết quả |
|---|---|---|---|
| `PaymentGateway gateway` | `vnpayGateway`, `momoGateway` | Không có primary, tên `gateway` không khớp bean nào, không có `@Priority` | `NoUniqueBeanDefinitionException` |
| Như trên, `MomoGateway` có `@Primary` | 2 ứng viên | Step 1: primary | `momoGateway` |
| `@Qualifier("vnpayGateway") PaymentGateway gateway`, `MomoGateway` vẫn `@Primary` | Chỉ còn `vnpayGateway` (momo bị loại khi lọc qualifier) | Chỉ còn một, không cần xét tiếp | `vnpayGateway`: **`@Qualifier` thắng `@Primary`**, vì primary đã bị loại trước khi kịp được xét |
| `PaymentGateway momoGateway` (tên tham số), không có primary | 2 ứng viên | Step 2a: tên tham số khớp tên bean | `momoGateway` |
| `List<PaymentGateway> gateways` | Cả hai | Không cần chọn | List gồm cả hai, thứ tự theo `@Order`/`Ordered` |
| `Map<String, PaymentGateway> byName` | Cả hai | Không cần chọn | `{vnpayGateway=..., momoGateway=...}`, key là tên bean |

Dòng thứ ba là dòng hay bị hỏi nhất. `@Qualifier` thắng `@Primary` không phải vì có luật "qualifier ưu tiên hơn", mà vì hai thứ chạy ở hai bước khác nhau: qualifier lọc ở bước một, còn primary chỉ được xét ở bước hai, trong số ứng viên còn sót lại.

> ⚠️ Khớp theo tên tham số constructor (Step 2a) cần class được compile với cờ `-parameters`, để tên tham số được giữ lại trong bytecode. Spring 6.1 đã bỏ cơ chế đọc tên từ debug info, nên nếu bạn không dùng `spring-boot-starter-parent` (vốn bật sẵn cờ này) thì bước 2a âm thầm không chạy. Thứ tự "tên trước `@Priority`" như trên là của Spring 6.2. Các bản cũ xét `@Priority` trước tên.

**Bản sửa đúng** cho bài toán 2.1, dùng Lombok `@RequiredArgsConstructor` để sinh constructor cho mọi field `final`:

```java
@Service
@RequiredArgsConstructor
public class OrderService {
    private final OrderRepository repo;
    private final Map<String, PaymentGateway> gateways;   // Strategy: chọn theo phương thức thanh toán
    private final RiskService risk;

    public void pay(Order o) {
        PaymentGateway g = gateways.get(o.method() + "Gateway");   // "vnpayGateway" / "momoGateway"
        if (g == null) throw new IllegalArgumentException("Không hỗ trợ " + o.method());
        g.charge(o);
    }
}
```

Bản này giải cả ba vấn đề. Vì inject cả `Map` nên không còn chuyện "chọn một trong hai". Thêm cổng thanh toán mới chỉ cần thêm một `@Component` mới, còn `OrderService` không phải đổi dòng nào (đúng nguyên lý Open/Closed). Và test chỉ cần `new OrderService(mockRepo, Map.of("vnpayGateway", mockGw), mockRisk)`, không cần Spring.

### 2.3. Vì sao thiết kế như vậy — trade-off

**Vì sao constructor injection là lựa chọn mặc định?** Có năm lý do, và mỗi lý do đều có cơ sở kỹ thuật chứ không chỉ là "Spring khuyên":

1. **Bất biến và an toàn đa luồng.** Field `final` không ai gán lại được. Quan trọng hơn, **Java Memory Model** (JLS 17.5) bảo đảm rằng sau khi constructor kết thúc, mọi thread đều nhìn thấy đúng giá trị của các field `final`, không cần `volatile` hay `synchronized`. Singleton được hàng trăm thread request dùng chung, nên đây là lợi ích thật, không phải lý thuyết.
2. **Không có trạng thái "nửa vời".** Đã có object là có đủ dependency. Không có khoảnh khắc nào `repo == null` như với field injection.
3. **Test không cần Spring.** Chỉ cần `new OrderService(mock1, mock2)`, test chạy trong mili giây thay vì mất vài giây dựng context.
4. **Lộ code smell.** Constructor 8 tham số trông khó chịu, và đó là tín hiệu tốt: class đang vi phạm Single Responsibility, nên tách ra. Field injection giấu mất tín hiệu này.
5. **Vòng lặp phụ thuộc lộ ra ngay lúc khởi động**, kể cả khi bật `allow-circular-references` (mục 4).

Cái giá là constructor dài dòng nếu không có Lombok hoặc record, và không có cách gọn để inject dependency tùy chọn. Hai kiểu còn lại vẫn có chỗ dùng. **Setter injection** hợp với dependency **tùy chọn** có giá trị mặc định hợp lý, hoặc khi cần cấu hình lại sau khi tạo. **Field injection** chỉ nên dùng trong test class (`@Autowired MockMvc mvc`), nơi không ai tự `new` test class bằng tay.

**Vì sao `@Qualifier` thắng `@Primary`?** Vì hai annotation có ý nghĩa khác nhau. `@Primary` nghĩa là "dùng bean này làm mặc định khi người dùng không nói gì". `@Qualifier` nghĩa là "người dùng đã nói rõ muốn bean nào". Lời nói rõ ràng phải thắng giá trị mặc định. Về cơ chế, như đã thấy ở 2.2, qualifier lọc ứng viên **trước**, còn primary chỉ được xét trong số ứng viên còn lại.

**Dependency tùy chọn và lấy bean muộn.** Khi một dependency có thể không tồn tại, inject `Optional<T>` để nói "có thì dùng". Mạnh hơn là **`ObjectProvider<T>`**: thay vì inject bean, bạn inject một "người giữ chỗ", rồi gọi `getIfAvailable()`, `getIfUnique()` hoặc `getObject()` vào lúc thật sự cần. Nhờ trì hoãn được việc lấy bean, `ObjectProvider` giải được ba bài toán sẽ gặp ở các mục sau: lấy prototype mới mỗi lần (mục 3), phá vòng lặp phụ thuộc (mục 4), và tự lấy proxy của chính mình (mục 7).

> 💡 **Liên hệ .NET**: ASP.NET Core DI chỉ hỗ trợ constructor injection, nên với bạn đây là thói quen tự nhiên. `IEnumerable<IPaymentGateway>` tương ứng với `List<PaymentGateway>`, còn keyed services của .NET 8 (`[FromKeyedServices("vnpay")]`) tương ứng với `@Qualifier`. Khác biệt đáng nhớ: khi đăng ký trùng, .NET lấy cái **đăng ký sau cùng**, còn Spring báo lỗi `NoUniqueBeanDefinitionException`.

### 2.4. Khi chạy thật (production): lỗi hay gặp, triệu chứng, cách phát hiện, cách sửa

**Sự cố 1: thêm một thư viện, cả ứng dụng không khởi động.** Bạn thêm dependency một SDK, và SDK này tự đăng ký một bean `ObjectMapper` hoặc `RestTemplate` thứ hai. Log báo `APPLICATION FAILED TO START ... Parameter 0 of constructor in com.example.OrderService required a single bean, but 2 were found`, và Boot in luôn danh sách bean cùng nơi khai báo từng bean. Sửa bằng cách đánh dấu bean của bạn là `@Primary`, hoặc đặt `@Qualifier` tại các injection point cần bean cụ thể. Từ Spring 6.2 còn có `@Fallback`, ngược nghĩa với `@Primary`: bean được đánh dấu chỉ được chọn khi không còn ứng viên nào khác. Annotation này hợp cho bean mặc định của thư viện.

**Sự cố 2: Strategy map bị trùng key mà không ai biết.** Inject `Map<String, PaymentGateway>` là an toàn, vì key là tên bean, mà tên bean luôn duy nhất. Nhưng nếu bạn tự xây map theo `method()` của từng gateway bằng `Collectors.toMap`, và hai implementation cùng trả về "VNPAY", thì `toMap` ném `IllegalStateException: Duplicate key` ngay **lúc khởi động**. Đây là hành vi tốt, vì lỗi lộ ra trên CI. Đừng "sửa" bằng cách thêm merge function `(a, b) -> a`, vì như vậy ứng dụng sẽ âm thầm chọn sai một gateway.

**Sự cố 3: `NullPointerException` trong unit test của class dùng field injection.** Test viết `new OrderService()` rồi gọi method, và field `repo` là `null`. Đây không phải lỗi của Spring mà là dấu hiệu thiết kế. Chuyển sang constructor injection, compiler sẽ buộc bạn truyền đủ dependency ngay khi viết test.

### 2.5. Chuỗi follow-up interviewer hay hỏi tiếp

**"Từ Spring 4.3 có cần `@Autowired` trên constructor không?"** Không cần, nếu class chỉ có **một** constructor. Nếu có nhiều constructor thì phải đánh dấu cái Spring nên dùng. Không đánh dấu thì Spring tìm constructor không tham số, và báo lỗi nếu không có.

**"Field `final` thì liên quan gì đến thread-safety?"** Java Memory Model "đóng băng" (freeze) các field `final` ở cuối constructor. Nhờ đó, thread nào nhìn thấy tham chiếu tới object cũng thấy giá trị đã khởi tạo của các field `final`, với điều kiện object được publish đúng cách, tức là không để `this` lọt ra ngoài trong lúc constructor đang chạy. Field thường được gán bằng reflection sau khi tạo thì tự nó không có bảo đảm này. Trong thực tế, Spring publish singleton qua `ConcurrentHashMap` nên vẫn an toàn, nhưng `final` loại bỏ hẳn câu hỏi đó và còn chặn mọi lần gán lại.

**"`@Resource`, `@Inject` khác `@Autowired` thế nào?"** `@Inject` (chuẩn Jakarta) gần như tương đương `@Autowired`, chỉ thiếu tùy chọn `required=false`. `@Resource` (cũng chuẩn Jakarta) thì ngược thứ tự: tìm **theo tên trước**, rồi mới theo kiểu. Trong code Spring thuần, nếu dùng constructor injection thì không cần annotation nào cả.

**"Inject `List<T>` thì thứ tự thế nào? Rỗng thì sao?"** Thứ tự theo `@Order`, `Ordered` hoặc `@Priority`. Không có thì theo thứ tự đăng ký bean. Nếu không có bean nào, injection `List<T>` bắt buộc sẽ lỗi `NoSuchBeanDefinitionException`. Nếu danh sách có thể rỗng, dùng `ObjectProvider<T>.orderedStream()` hoặc `Optional<List<T>>`.

**"`@Primary` đặt trên cả hai bean thì sao?"** Spring báo `NoUniqueBeanDefinitionException: more than one 'primary' bean found among candidates`. `QualifierPrimaryTest` có gợi ý đúng thí nghiệm này.

**"Bạn có dùng `ApplicationContext.getBean()` trong code nghiệp vụ không?"** Không, vì đó là service locator: dependency bị giấu trong thân method, test khó, và lỗi chỉ lộ lúc chạy. Nếu cần lấy bean một cách động, tôi inject `ObjectProvider<T>` hoặc `Map<String, T>`.

### 2.6. Trả lời mẫu

**Bản 30 giây.** *"Có ba kiểu: constructor, setter và field injection. Tôi dùng constructor injection, thường qua `@RequiredArgsConstructor`. Lý do là field `final` thì bất biến và được Java Memory Model bảo đảm hiển thị đúng giữa các thread, object luôn đủ dependency, test chỉ cần `new` với mock, và constructor dài là tín hiệu class làm quá nhiều việc. Khi có nhiều bean cùng kiểu, `@Qualifier` lọc trước, rồi tới `@Primary`, rồi khớp theo tên. Cần tất cả thì tôi inject `List` hoặc `Map` để làm Strategy."*

**Bản 2 phút.** *"Về cơ chế, constructor injection xảy ra ngay lúc Spring gọi constructor. Setter và field injection xảy ra sau đó ở pha populate, do một `BeanPostProcessor` thực hiện bằng reflection. Vì vậy với field injection có một khoảng thời gian object đã tồn tại mà dependency còn null, còn với constructor thì không có khoảng đó.*

*Tôi chọn constructor vì năm lý do: `final` thì publish an toàn theo JMM, không có trạng thái nửa vời, unit test không cần context, constructor dài làm lộ vi phạm SRP, và vòng lặp phụ thuộc lộ ra ngay.*

*Khi có nhiều ứng viên, Spring tìm theo kiểu, có xét cả generic, rồi lọc theo `@Qualifier`. Còn nhiều hơn một thì Spring xét lần lượt `@Primary`, tên tham số, `@Priority`. Không quyết được thì ném `NoUniqueBeanDefinitionException`. Vì qualifier lọc trước nên nó luôn thắng primary. Trong thực tế tôi hay inject `Map<String, PaymentGateway>` để chọn cổng thanh toán theo key, thêm cổng mới chỉ cần thêm một `@Component`."*

▶ Chạy thử: `mvn -q -f 04-spring-core/examples/pom.xml test -Dtest=QualifierPrimaryTest` — thấy `NoUniqueBeanDefinitionException`, `@Qualifier` thắng `@Primary`, inject `List`/`Map`.

📖 Bản full: [Phần 4](../04-spring-core/01-ioc-di-bean.md#phần-4-các-kiểu-injection-constructor-setter-field), [Phần 5](../04-spring-core/01-ioc-di-bean.md#phần-5-autowired-qualifier-primary-và-nhiều-bean-cùng-type)

---

## 3. Bean scope và bài toán prototype trong singleton

**Interviewer muốn kiểm tra gì.** "Singleton bean có thread-safe không?" và "Inject prototype vào singleton thì sao?" là hai câu kinh điển. Câu đầu dò xem bạn có phân biệt được "chỉ có một instance" với "an toàn đa luồng" không, và đã từng gặp race condition do state nằm trong singleton chưa. Câu sau dò xem bạn có hiểu scope được áp dụng **vào lúc lấy bean**, chứ không phải lúc gọi method, và có biết ba cách giải cùng nhược điểm của từng cách không.

### 3.1. Bài toán cụ thể

Người từ .NET quen `AddScoped` (mỗi request một instance mới) hay vô tình viết service có state như sau:

```java
@Service
public class PriceService {
    private BigDecimal discount;                          // BUG: state dùng chung giữa mọi request
    public BigDecimal calc(Order o) {
        discount = lookupDiscount(o.customer());          // request A (khách VIP) ghi 20
        return o.total().subtract(discount);              // ...nhưng đọc ra 0 do request B vừa ghi đè
    }
}
```

Bài toán thứ hai tinh vi hơn. Phiếu lệnh `OrderTicket` được đánh dấu `@Scope("prototype")` với mong muốn mỗi khách một phiếu riêng, rồi được inject vào `TradingDesk` (một singleton) qua constructor. Kết quả trong `BeanScopeTest`: khách thứ hai nhận **đúng phiếu của khách thứ nhất**, trên đó vẫn còn dính lệnh của người trước.

### 3.2. Bên trong hoạt động thế nào — đi từng bước

**Scope là gì?** Scope quyết định container tạo bao nhiêu instance của một bean và giữ chúng bao lâu.

**Cần nhớ:** 6 scope (singleton, prototype, request, session, application, websocket), `ObjectProvider`, `@Lookup`, scoped proxy.

**Spring có 6 scope dựng sẵn: 2 scope dùng ở mọi loại ứng dụng, và 4 scope chỉ có trong ứng dụng web.** Đây là danh sách interviewer chờ bạn kể đủ, kèm cách khai báo của từng scope:

1. **`singleton`** (mặc định): một instance cho mỗi container. Không cần khai báo gì.
2. **`prototype`**: mỗi lần lấy bean (mỗi lần `getBean` hoặc mỗi lần được inject) là một instance mới.
3. **`request`**: một instance cho mỗi HTTP request, hết request thì bị hủy.
4. **`session`**: một instance cho mỗi HTTP session, ví dụ giỏ hàng của một người dùng đã đăng nhập.
5. **`application`**: một instance cho mỗi `ServletContext`. Gần giống singleton, khác ở chỗ nó gắn với web application và được cất làm attribute của `ServletContext`, nên nếu có nhiều container dùng chung một `ServletContext` thì chúng dùng chung instance này.
6. **`websocket`**: một instance cho mỗi phiên WebSocket (dùng với STOMP messaging).

```java
@Service                                    class PriceService { }       // (1) singleton: mặc định
@Component @Scope("prototype")              class OrderTicket { }        // (2) hoặc ConfigurableBeanFactory.SCOPE_PROTOTYPE
@Component @RequestScope                    class RequestAudit { }       // (3) = @Scope(value="request", proxyMode=TARGET_CLASS)
@Component @SessionScope                    class ShoppingCart { }       // (4)
@Component @ApplicationScope                class AppCounters { }        // (5)
@Component @Scope(scopeName = "websocket", proxyMode = ScopedProxyMode.TARGET_CLASS)
                                            class WsSessionState { }     // (6)
```

Ngoài 6 scope này, bạn có thể tự viết scope bằng cách implement interface `Scope` và đăng ký nó với container. Spring có sẵn một ví dụ là scope "thread" (mỗi thread một instance), nhưng scope này **không** được đăng ký mặc định. Trong phỏng vấn, hai scope bị hỏi sâu nhất là singleton và prototype, nên phần còn lại của mục tập trung vào chúng.

Mỗi lần ai đó xin một bean, code lấy bean của container rẽ theo một trong ba nhánh tùy scope:

- **Singleton:** tra cache singleton (một map tên → bean). Có rồi thì trả luôn, chưa có thì tạo, cất vào map rồi trả.
- **Prototype:** **mỗi lần gọi `getBean` lại tạo mới**, và không cất ở đâu cả.
- **Scope khác** (request, session): hỏi đối tượng `Scope` tương ứng. Ví dụ scope request tra `RequestContextHolder`, một ThreadLocal giữ HTTP request hiện tại, rồi lấy instance gắn với request đó.

> 📎 **Để tra mã nguồn (không cần thuộc):** việc rẽ nhánh nằm trong `AbstractBeanFactory.doGetBean`; cache singleton là field `singletonObjects`; scope request là class `RequestScope`.

Bảng tóm tắt:

| Scope | Số instance | Ai giữ tham chiếu | Destroy callback |
|---|---|---|---|
| `singleton` (mặc định) | 1 cho mỗi container. Khác Singleton pattern của GoF, vốn là 1 cho mỗi ClassLoader. | Container | Có |
| `prototype` | 1 cho mỗi lần `getBean`, hoặc mỗi lần **được inject** | Người nhận | **Không** |
| `request` / `session` | 1 cho mỗi HTTP request / session | Request / session | Có, khi request/session kết thúc |

**Vì sao `PriceService` tính sai?** Vì là singleton, chỉ có đúng một instance `PriceService`, và mọi thread Tomcat đang xử lý request đều dùng chung instance đó, kể cả field `discount` của nó. Bảng dưới đây là một thứ tự chạy có thể xảy ra khi hai request chen nhau:

| Thời điểm | Thread A (khách VIP, giảm 20) | Thread B (khách thường, giảm 0) | Giá trị field `discount` |
|---|---|---|---|
| t1 | `discount = 20` | | 20 |
| t2 | | `discount = 0` | 0 |
| t3 | `return total - discount` → trừ 0 | | 0 |
| t4 | | `return total - discount` → trừ 0 | 0 |

Thread A ghi 20 ở t1, nhưng chưa kịp đọc lại thì thread B đã ghi đè thành 0. Kết quả là khách VIP bị tính đủ giá. Lỗi này chỉ xuất hiện khi hai request chen nhau đúng trong khoảng vài micro giây, nên test đơn lẻ không bao giờ thấy. Cách sửa là dùng **biến cục bộ** (`BigDecimal discount = lookupDiscount(...)`). Mỗi lời gọi method có một stack frame riêng trên thread của nó, nên biến cục bộ không bao giờ bị thread khác nhìn thấy.

**Vì sao prototype trong singleton chỉ ra một instance?** Chìa khóa nằm ở chỗ "prototype" nghĩa là "mỗi lần **lấy** thì tạo mới", chứ không phải "mỗi lần **dùng** thì tạo mới". Hãy đếm xem `OrderTicket` được lấy bao nhiêu lần:

| Bước | Chuyện gì xảy ra |
|---|---|
| 1 | Lúc khởi động, container tạo `TradingDesk` (singleton). Để gọi constructor, nó cần tham số `OrderTicket`, nên gọi `getBean("orderTicket")`. Đây là prototype nên tạo mới: **phiếu #1**. |
| 2 | `TradingDesk` lưu phiếu #1 vào field `final`. Constructor của singleton chỉ chạy **một lần** trong cả đời ứng dụng. |
| 3 | Khách A gọi `desk.place(...)`, lệnh được ghi vào phiếu #1. |
| 4 | Khách B gọi `desk.place(...)`, vẫn là phiếu #1, còn dính lệnh của A. |

Phiếu chỉ được lấy đúng một lần ở bước 1, nên chỉ có một phiếu. Muốn mỗi khách một phiếu, `TradingDesk` phải **lấy lại** phiếu mỗi lần cần. Có ba cách làm điều đó. Hai cách đầu được viết trong đoạn code sau:

```java
// Cách 1 (khuyên dùng): ObjectProvider — inject "cách để lấy phiếu", không phải phiếu
@Service @RequiredArgsConstructor
class ProviderDesk {
    private final ObjectProvider<OrderTicket> tickets;
    void place(Order o) {
        OrderTicket t = tickets.getObject();      // mỗi lần gọi = một getBean = phiếu mới
        t.add(o);
    }
}

// Cách 2: @Lookup — Spring sinh class con CGLIB override method này thành getBean(...)
@Component
abstract class LookupDesk {
    @Lookup protected abstract OrderTicket newTicket();
    void place(Order o) { newTicket().add(o); }
}
```

Cách 1 thay vì inject phiếu, inject một `ObjectProvider` có khả năng lấy phiếu. Mỗi lần gọi `getObject()` là một lần `getBean`, nên được phiếu mới. Bạn có thể gặp hai biến thể cùng ý tưởng trong code cũ: `ObjectFactory<T>` (interface cha của `ObjectProvider`, chỉ có `getObject()`) và `jakarta.inject.Provider<T>` (chuẩn Jakarta, method `get()`). Cả ba đều là "inject cách lấy bean thay vì inject bean". Cách 2 khai báo một method abstract có `@Lookup`. Spring sinh một class con bằng CGLIB, override method đó để mỗi lần gọi là một lần `getBean`.

**Cách 3 là scoped proxy, và nó gần như luôn sai với prototype.** Khai báo `@Scope(value = "prototype", proxyMode = ScopedProxyMode.TARGET_CLASS)` thì singleton không nhận phiếu thật mà nhận một proxy. **Mỗi lần gọi method** trên proxy, proxy lại `getBean` để lấy target. Với prototype, điều đó nghĩa là `ticket.add(o)` rơi vào phiếu #2, còn `ticket.total()` ở ngay dòng sau lại rơi vào phiếu #3 hoàn toàn rỗng. Hai lời gọi liên tiếp trên "cùng một phiếu" thật ra chạm vào hai phiếu khác nhau.

Scoped proxy được sinh ra cho request scope và session scope. Ở đó, scope request tra instance theo request hiện tại, nên trong cùng một request, mọi lần gọi đều trỏ về cùng một instance. Đây chính là cách một bean request-scope được inject vào một controller singleton mà vẫn đúng.

### 3.3. Vì sao thiết kế như vậy — trade-off

**Vì sao singleton là mặc định?** Vì phần lớn bean (service, repository, controller) là stateless, nên một instance dùng chung là rẻ nhất: không phải tạo object mỗi request, không tạo rác cho GC, và proxy AOP chỉ phải tạo một lần. Cái giá là trách nhiệm giữ bean stateless bị đẩy sang lập trình viên. Spring chỉ bảo đảm việc **tạo** singleton là an toàn (tạo đúng một lần, có khóa), chứ không làm bean của bạn trở nên thread-safe.

**Vì sao container không destroy prototype?** Vì nó không giữ tham chiếu tới prototype. Nếu giữ lại để sau này gọi destroy, mọi prototype sẽ sống tới khi đóng context, và bộ nhớ sẽ rò tăng theo số lần `getBean`. Cái giá là prototype nào giữ tài nguyên thì phải tự đóng.

**Chọn cách giải nào?** `ObjectProvider` rõ ràng, không cần CGLIB, và dễ test (chỉ cần mock provider). `@Lookup` gọn cú pháp, nhưng class phải để CGLIB override được (không `final`), và không dùng được với bean tạo bằng method `@Bean`. Scoped proxy trong suốt với người dùng, nhưng mỗi lần gọi method là một lần tra container, và với prototype thì sai ngữ nghĩa như đã thấy.

> 💡 **Liên hệ .NET**: `AddSingleton`, `AddScoped`, `AddTransient` lần lượt ứng với singleton, request, prototype. Lỗi "captive dependency" của .NET (inject service scoped vào singleton, bị `ValidateScopes` chặn) chính là bài toán prototype trong singleton ở đây. Khác biệt là Spring **không** báo lỗi gì, nó im lặng đưa bạn một instance duy nhất.

### 3.4. Khi chạy thật (production): lỗi hay gặp, triệu chứng, cách phát hiện, cách sửa

**Sự cố 1: dữ liệu khách này lẫn sang khách kia khi tải cao.** Triệu chứng là báo cáo sai giá, gửi sai người nhận, chỉ vài lần trên hàng nghìn request, và không tái hiện được trên máy dev. Để chẩn đoán, tìm các field không `final` trong class `@Service`, `@Component`, `@Controller`. Một rule SonarQube hoặc ArchUnit đơn giản như "field của bean singleton phải `final`" sẽ bắt được phần lớn trường hợp. Để tái hiện, viết test bắn 100 thread song song bằng `ExecutorService` vào cùng một bean. Cách sửa: chuyển state vào biến cục bộ hoặc vào object truyền qua tham số. Nếu thật sự cần cache dùng chung thì dùng `ConcurrentHashMap` hoặc Caffeine.

**Sự cố 2: `IllegalStateException: No thread-bound request found` khi dùng bean request-scope.** Lỗi này xảy ra khi code chạy trên một thread khác (`@Async`, `CompletableFuture`, scheduler) gọi vào scoped proxy. `RequestContextHolder` là ThreadLocal, nên thread mới không có request nào. Sửa bằng cách lấy dữ liệu cần thiết (user id, tenant id) ra **trước** khi chuyển thread, rồi truyền qua tham số. Một cách khác là cấu hình `TaskDecorator` để sao chép context sang thread mới.

**Sự cố 3: rò tài nguyên do prototype giữ connection hoặc file.** Container không gọi `@PreDestroy` cho prototype, nên số file handle tăng dần cho tới khi gặp lỗi "Too many open files". Sửa bằng cách cho prototype implement `AutoCloseable` và dùng try-with-resources, hoặc đổi thiết kế để tài nguyên do một singleton quản lý.

### 3.5. Chuỗi follow-up interviewer hay hỏi tiếp

**"Singleton của Spring khác Singleton pattern thế nào?"** Singleton pattern của GoF là một instance cho mỗi ClassLoader, và chính class tự bảo đảm điều đó bằng constructor private. Singleton của Spring là một instance cho **mỗi container, mỗi bean definition**. Vì vậy hai method `@Bean` cùng trả về một class là hai singleton khác nhau, và hai context trong cùng một JVM thì có hai instance.

**"Singleton có thread-safe không?"** Không tự động. Bean stateless thì an toàn, và bean chỉ có các dependency `final` cũng được coi là stateless. Bean có field mutable thì không an toàn. Spring chỉ đồng bộ việc tạo bean.

**"Prototype bean có được bọc proxy `@Transactional` không?"** Có. Prototype vẫn đi qua móc after-init của các BPP (nơi tạo proxy), và mỗi instance prototype có proxy riêng.

**"Vì sao không dùng `@Scope("prototype")` cho mọi thứ để khỏi lo thread-safety?"** Vì nó chỉ đẩy vấn đề đi chỗ khác. Prototype inject vào singleton vẫn chỉ có một instance như đã thấy, tạo object mỗi lần lấy thì tốn kém, và mất destroy callback. Cách đúng là thiết kế bean stateless.

**"Request-scope bean inject vào singleton controller hoạt động thế nào?"** Spring Boot web tự dùng scoped proxy cho `@RequestScope`, vì annotation này mặc định có `proxyMode = TARGET_CLASS`. Controller giữ proxy. Mỗi lần gọi method, proxy hỏi scope request. Scope này lấy request hiện tại từ `RequestContextHolder` (một ThreadLocal) và trả về instance gắn với request đó, tạo mới nếu chưa có.

**"`ObjectProvider.getObject()` mỗi lần có chậm không?"** Với prototype, mỗi lần gọi là một `getBean`: tạo object và chạy lifecycle, tốn cỡ micro giây. Mức đó chấp nhận được với đa số nghiệp vụ. Nếu là đường xử lý nóng, chạy hàng chục nghìn lần mỗi giây, hãy cân nhắc tự `new` một object Java thuần, không cần là bean.

### 3.6. Trả lời mẫu

**Bản 30 giây.** *"Scope mặc định là singleton, một instance mỗi container, dùng chung cho mọi thread, nên bean phải stateless. Spring chỉ bảo đảm việc tạo bean là an toàn. Prototype thì tạo mới mỗi lần lấy, và container không gọi destroy. Nếu inject prototype vào singleton thì nó chỉ được lấy một lần lúc tạo singleton, nên thực chất vẫn dùng chung. Tôi giải bằng `ObjectProvider.getObject()` hoặc `@Lookup`. Scoped proxy lấy target mỗi lần gọi method, nên hợp với request và session scope chứ không hợp với prototype."*

**Bản 2 phút.** *"Khi lấy bean, singleton được tra và cất ở cache singleton của container, prototype thì mỗi lần `getBean` tạo mới và không ai cất, còn scope web thì hỏi đối tượng `Scope` tương ứng.*

*Từ đó có hai hệ quả. Thứ nhất, singleton được mọi thread dùng chung, nên field mutable là race condition. Ví dụ field `discount` bị request khác ghi đè giữa lúc ghi và lúc đọc, khách VIP bị tính đủ giá. Sửa bằng biến cục bộ. Thứ hai, inject prototype vào singleton qua constructor chỉ gọi `getBean` một lần, nên mọi khách dùng chung một phiếu. Tôi giải bằng `ObjectProvider<OrderTicket>` và gọi `getObject()` mỗi khi cần phiếu mới. `@Lookup` cũng được nhưng phụ thuộc CGLIB.*

*Scoped proxy thì mỗi lần gọi method lại `getBean`, nên `add()` và `total()` rơi vào hai phiếu khác nhau. Nó được thiết kế cho request scope, nơi `RequestContextHolder` bảo đảm cùng request thì cùng instance. Và vì dựa vào ThreadLocal nên nó không dùng được từ `@Async`."*

▶ Chạy thử: `mvn -q -f 04-spring-core/examples/pom.xml test -Dtest=BeanScopeTest` — inject prototype vào singleton chỉ ra 1 instance; sửa bằng `ObjectProvider` và `@Lookup`.

📖 Bản full: [Phần 7](../04-spring-core/01-ioc-di-bean.md#phần-7-bean-scope)

---

## 4. Circular dependency và three-level cache

**Interviewer muốn kiểm tra gì.** "Spring giải quyết circular dependency thế nào?" là câu senior kinh điển. Follow-up gần như luôn là "vì sao lại cần **ba** tầng cache, hai tầng không đủ sao?" và "vì sao constructor injection thì không cứu được?". Người hiểu thật sẽ nối được ba tầng cache với thời điểm tạo proxy AOP (mục 1), và biết vì sao từ Boot 2.6 vòng lặp bị cấm luôn.

### 4.1. Bài toán cụ thể

`OrderService` cần `RiskService` để kiểm tra hạn mức trước khi đặt lệnh. Ngược lại, `RiskService` cần `OrderService` để đếm số lệnh đang mở của khách. Hai bean phụ thuộc vòng vào nhau. Thêm một chi tiết quan trọng: `OrderService` có `@Transactional`, nên nó cần được bọc proxy.

```java
@Service class OrderService { @Autowired RiskService risk;   @Transactional public void place(...) {...} }
@Service class RiskService  { @Autowired OrderService orders; public void check(...) { orders.countOpen(...); } }
```

Trên Spring Framework thuần, đoạn này chạy được. Nhưng trên Spring Boot 2.6 trở lên, ứng dụng không khởi động, và Boot in ra một hình vẽ vòng lặp:

```
The dependencies of some of the beans in the application context form a cycle:
┌─────┐
|  orderService (field RiskService OrderService.risk)
↑     ↓
|  riskService (field OrderService RiskService.orders)
└─────┘
Action: Relying upon circular references is discouraged and they are prohibited by default.
```

Còn nếu viết bằng constructor injection thì kể cả Spring thuần cũng chết, với lỗi `BeanCurrentlyInCreationException: Error creating bean with name 'orderService': Requested bean is currently in creation: Is there an unresolvable circular reference?`

Vậy có ba câu hỏi cần trả lời: Spring thuần giải vòng lặp qua field bằng cách nào, vì sao cách đó không áp dụng được cho constructor, và Boot cấm bằng cơ chế gì.

### 4.2. Bên trong hoạt động thế nào — đi từng bước

**Ý tưởng cốt lõi: cho bean khác mượn một bean "chưa hoàn chỉnh".** Với field injection, `OrderService` được tạo bằng constructor trước, rồi mới inject field. Vậy ngay sau constructor, Spring đã có một object `OrderService` dùng được, dù field `risk` của nó còn `null`. Nếu `RiskService` cần `OrderService` trong lúc đó, Spring có thể đưa tạm object này ra. Tham chiếu tới một bean chưa tạo xong như vậy gọi là **early reference** (tham chiếu sớm). Để làm được, Spring cần chỗ cất những bean đang tạo dở, và đó là vai trò của ba tầng cache.

**Cần nhớ:** three-level cache, early reference, `BeanCurrentlyInCreationException`, `@Lazy`, `spring.main.allow-circular-references`.

**Trước khi vào cơ chế: Spring giải được vòng lặp trong trường hợp nào?** Interviewer hay hỏi câu này dưới dạng "Spring có giải được circular dependency không?", và câu trả lời đúng là "tùy trường hợp". Có 5 trường hợp cần phân biệt, và Spring chỉ tự giải được trường hợp đầu tiên:

1. **Hai singleton inject nhau qua field hoặc setter, trên Spring Framework thuần**: **giải được**, nhờ three-level cache (phần còn lại của 4.2).
   ```java
   @Service class A { @Autowired B b; }
   @Service class B { @Autowired A a; }      // Spring thuần: chạy được
   ```
2. **Như trường hợp 1, nhưng chạy trên Spring Boot 2.6 trở lên**: **không giải**, vì Boot tắt cơ chế này theo mặc định. Muốn bật lại thì đặt `spring.main.allow-circular-references=true`.
3. **Hai singleton inject nhau qua constructor**: **không bao giờ giải được**, ở mọi phiên bản, trừ khi đặt `@Lazy` tại một tham số.
   ```java
   @Service class A { A(B b) { } }
   @Service class B { B(A a) { } }           // BeanCurrentlyInCreationException
   ```
4. **Vòng lặp hỗn hợp** (A inject B qua field, B inject A qua constructor): **phụ thuộc bean nào được tạo trước**. Nếu Spring tạo A trước, A đã có object sau constructor nên cho B mượn được, và chạy được. Nếu tạo B trước, B cần A ngay trong constructor, A lại cần B lúc B chưa có object nào, nên lỗi. Thứ tự tạo bean không phải thứ bạn nên dựa vào, nên coi trường hợp này là lỗi.
5. **Có bean prototype trong vòng lặp**: **không giải được**, vì prototype không được cache nên không có gì để cho mượn.

Còn một trường hợp đặc biệt nữa là vòng lặp được phép nhưng một bean trong đó có `@Async`: ứng dụng vẫn không khởi động, với lỗi "injected into other beans in its raw version" (sự cố 1 ở 4.4). Cả 5 trường hợp đều quy về một câu hỏi: **vào lúc bean kia xin tham chiếu, đã có object nào để cho mượn chưa?** Ba tầng cache dưới đây là cách Spring trả lời câu hỏi đó.

Ba tầng cache là ba map nằm trong registry singleton của container, cùng một tập ghi tên các bean đang được tạo (danh sách "đang tạo" đã gặp ở mục 1). Đây là khai báo nguyên văn, comment tiếng Việt cho biết tầng nào là tầng nào:

```java
// DefaultSingletonBeanRegistry — Spring 6.2 (nguyên văn khai báo)
private final Map<String, Object> singletonObjects = new ConcurrentHashMap<>(256);        // tầng 1: bean hoàn chỉnh
private final Map<String, ObjectFactory<?>> singletonFactories = new ConcurrentHashMap<>(16); // tầng 3: factory tạo early reference
private final Map<String, Object> earlySingletonObjects = new ConcurrentHashMap<>(16);    // tầng 2: early reference đã tạo
private final Set<String> singletonsCurrentlyInCreation = ConcurrentHashMap.newKeySet(16); // bean đang tạo dở
```

Ý nghĩa của từng tầng:

- **Tầng 1 — bean hoàn chỉnh**: chứa bean đã tạo xong hoàn toàn. Đây là cache mà mọi lần `getBean` bình thường tra vào.
- **Tầng 2 — early reference đã tạo**: chứa early reference **đã được tạo ra** và đã đưa cho ít nhất một bean khác.
- **Tầng 3 — factory**: không chứa bean, mà chứa một lambda "khi nào cần thì gọi tôi để tạo early reference". Tầng này là chỗ khó hiểu nhất, và cũng là câu trả lời cho câu hỏi "vì sao cần ba tầng".

> 📎 **Để tra mã nguồn (không cần thuộc):** class `DefaultSingletonBeanRegistry`; tầng 1 = `singletonObjects`, tầng 2 = `earlySingletonObjects`, tầng 3 = `singletonFactories`; danh sách "đang tạo" = `singletonsCurrentlyInCreation`. Nói được ba tên map khi phỏng vấn là điểm cộng, không bắt buộc.

Khi ai đó xin một bean, Spring tra ba tầng theo thứ tự 1 → 2 → 3:

```java
// DefaultSingletonBeanRegistry.getSingleton(beanName, allowEarlyReference) — Spring 6.2 (rút gọn, bỏ phần khóa)
Object singletonObject = this.singletonObjects.get(beanName);                       // tầng 1
if (singletonObject == null && isSingletonCurrentlyInCreation(beanName)) {
    singletonObject = this.earlySingletonObjects.get(beanName);                     // tầng 2
    if (singletonObject == null && allowEarlyReference) {
        ObjectFactory<?> singletonFactory = this.singletonFactories.get(beanName);  // tầng 3
        if (singletonFactory != null) {
            singletonObject = singletonFactory.getObject();      // gọi getEarlyBeanReference → có thể tạo PROXY sớm
            this.singletonFactories.remove(beanName);
            this.earlySingletonObjects.put(beanName, singletonObject);   // chuyển lên tầng 2
        }
    }
}
return singletonObject;
```

Đọc đoạn này theo các nhánh:

- **Tầng 1 có bean thì trả luôn.** Đây là trường hợp của mọi bean bình thường đã tạo xong.
- **Tầng 1 chưa có, nhưng bean đang trong quá trình tạo**, thì đây chính là tình huống vòng lặp: có ai đó đang tạo bean này dở dang, và giữa chừng lại có người xin nó. Spring tra tầng 2 xem đã có early reference nào được tạo ra chưa.
- **Tầng 2 cũng chưa có** thì lấy factory ở tầng 3 ra và gọi nó. Kết quả được chuyển lên tầng 2, và factory bị xóa khỏi tầng 3. Nhờ vậy factory chỉ được gọi **đúng một lần**, và mọi bean khác xin sau đều nhận cùng một early reference từ tầng 2.

**Factory ở tầng 3 tạo ra cái gì?** Nó được đăng ký ở bước 3 trong đoạn mã tạo bean đã trích ở mục 1, ngay sau constructor. Khi được gọi, factory hỏi các BPP có hỗ trợ "tham chiếu sớm" xem có muốn bọc bean ngay bây giờ không. Auto-proxy creator là một BPP như thế. Nó chạy lại đúng logic "bean này có cần proxy không" ở mục 1, nên nếu bean cần proxy thì factory trả về **proxy**, còn không thì trả về object gốc.

> 📎 **Để tra mã nguồn (không cần thuộc):** dòng đăng ký là `addSingletonFactory(beanName, () -> getEarlyBeanReference(beanName, mbd, bean))`; nhóm BPP hỗ trợ tham chiếu sớm là `SmartInstantiationAwareBeanPostProcessor`; logic tái dùng là `wrapIfNecessary`.

**Trace ví dụ 4.1 trên Spring thuần (cho phép vòng lặp).** Gọi object gốc của `OrderService` là `O`, của `RiskService` là `R`, và proxy của `OrderService` là `P`. Bảng dưới theo dõi nội dung ba tầng sau mỗi bước:

| Bước | Hành động | Tầng 1 | Tầng 2 | Tầng 3 | Đang tạo |
|---|---|---|---|---|---|
| 1 | Xin `orderService`, đánh dấu đang tạo, gọi constructor → object gốc `O` (field `risk = null`) | | | | orderService |
| 2 | Cất factory của `O` vào tầng 3 | | | orderService→factory | orderService |
| 3 | Populate `O` thấy cần `riskService` → xin `riskService`, constructor → object `R` | | | orderService, riskService | cả hai |
| 4 | Populate `R` cần `orderService` → tra cache: tầng 1 không có, đang tạo → tầng 2 không có → tầng 3 có factory → gọi nó | | | | |
| 5 | Factory chạy: auto-proxy creator thấy `@Transactional`, tạo **proxy `P` bọc `O` sớm**, và ghi nhớ "`O` đã bọc sớm" | | orderService→`P` | riskService | cả hai |
| 6 | `R.orders = P`. `R` init xong (không cần proxy), vào tầng 1 | riskService→`R` | orderService→`P` | | orderService |
| 7 | Quay lại `O`: `O.risk = R`, chạy pha initialize. Ở móc after-init, auto-proxy creator thấy `O` đã bọc sớm nên **không bọc lần hai**, trả `O` | | | | |
| 8 | Cuối quy trình tạo bean, Spring kiểm tra: kết quả vẫn là `O` và tầng 2 có `P` → công bố `P`. Cất `P` vào tầng 1 | orderService→`P`, riskService→`R` | | | |

> 📎 **Để tra mã nguồn (không cần thuộc):** bước 2 = `addSingletonFactory`; bước 4 = `getSingleton("orderService", true)`; bước 5 = `getEarlyBeanReference(O)`, ghi vào `earlyBeanReferences`; bước 7 = `initializeBean` → `postProcessAfterInitialization`; bước 8 = phép so `exposedObject == bean` cuối `doCreateBean`.

Ba bước đáng chú ý nhất:

- **Bước 5** là lúc proxy được tạo **sớm**, ngay giữa lúc `O` còn chưa inject xong. Đây là ngoại lệ duy nhất của quy tắc "proxy tạo ở after-init" đã nói ở mục 1.
- **Bước 7** là lý do móc after-init có phép kiểm tra "đã bọc sớm chưa" (đã thấy ở mục 1). `O` đã được bọc ở bước 5 rồi, nên không bọc thêm lần nữa. Nếu bọc lần hai thì sẽ có hai proxy khác nhau cho cùng một bean.
- **Bước 8** bảo đảm thứ container công bố cuối cùng là **chính proxy `P`** mà `R` đang giữ, chứ không phải `O`.

Kết quả: `R` giữ proxy `P` của `OrderService`, nên khi `R` gọi `orders.place(...)` thì vẫn có transaction. Nếu không có cơ chế này, `R` sẽ giữ object gốc `O`, và mọi lời gọi từ `R` sang `OrderService` sẽ đi vòng qua transaction. Đó là lý do tầng 3 tồn tại.

**Vì sao constructor injection không cứu được?** Nhìn lại quy trình tạo bean ở mục 1: factory chỉ được cất vào tầng 3 **sau** pha instantiate, tức là sau khi constructor đã chạy xong và đã có object `O`. Với constructor injection, Spring phải có `RiskService` **trước khi** gọi được constructor của `OrderService`. Lúc đó chưa có `O`, nên cũng chưa có gì để cho mượn. Diễn biến cụ thể như sau. Spring bắt đầu tạo `orderService` và đánh dấu nó đang tạo. Để gọi constructor, nó cần `riskService`, nên đi tạo `riskService`. Constructor của `riskService` lại cần `orderService`. Spring tra cả ba tầng, đều trống, nên đi tạo `orderService` lần nữa. Lần này, phép kiểm tra trước khi tạo phát hiện tên `orderService` đã nằm trong tập "đang tạo":

```java
// DefaultSingletonBeanRegistry.beforeSingletonCreation — Spring 6.2 (nguyên văn)
if (!this.inCreationCheckExclusions.contains(beanName) && !this.singletonsCurrentlyInCreation.add(beanName)) {
    throw new BeanCurrentlyInCreationException(beanName);   // add trả false = tên đã có sẵn = đang tạo dở lần nữa
}
```

`Set.add` trả về `false` khi phần tử đã có sẵn, nên ở đây nó đóng vai một phép kiểm tra "bean này có đang được tạo dở không". Nếu đang tạo dở mà lại bị yêu cầu tạo tiếp thì chắc chắn là vòng lặp, và Spring ném `BeanCurrentlyInCreationException`.

Vòng lặp constructor không có thứ tự tạo nào giải được: muốn có `O` thì phải có `R` trước, và ngược lại. Ngoại lệ duy nhất là đặt `@Lazy` trên tham số constructor. Khi đó Spring không inject bean thật mà inject một **proxy lười** (tạo bằng CGLIB). Proxy này tạo được ngay mà không cần `orderService` tồn tại. Bean thật chỉ được tra vào lần đầu có ai gọi method trên proxy, lúc đó mọi bean đã tạo xong.

**Boot 2.6 cấm vòng lặp bằng cách nào?** Boot tắt cờ "cho phép vòng lặp" của container, theo property `spring.main.allow-circular-references`, mặc định là `false`. Nhìn lại bước 3 trong đoạn mã tạo bean ở mục 1: điều kiện để cất factory có kèm cờ này, nên giờ **không có factory nào được cất vào tầng 3**. Vòng lặp qua field vì vậy đi đúng con đường của vòng lặp qua constructor: ba tầng đều trống, dẫn tới `BeanCurrentlyInCreationException`. Sau đó `FailureAnalyzer` của Boot bắt exception này và vẽ hình vòng lặp như ở 4.1.

> 📎 **Để tra mã nguồn (không cần thuộc):** phép kiểm tra "đang tạo" là `DefaultSingletonBeanRegistry.beforeSingletonCreation`; Boot gọi `beanFactory.setAllowCircularReferences(false)`; điều kiện cất factory là biến `earlySingletonExposure = mbd.isSingleton() && this.allowCircularReferences && ...` trong `doCreateBean`.

### 4.3. Vì sao thiết kế như vậy — trade-off

**Vì sao không chỉ dùng hai tầng?** Giả sử chỉ có tầng 1 và tầng 2. Khi đó Spring không biết trước bean nào sẽ nằm trong vòng lặp, nên phải đặt sẵn early reference vào tầng 2 ngay sau constructor cho **mọi** bean, phòng khi cần. Nhưng early reference đúng phải là **proxy** nếu bean cần proxy (như đã thấy ở bước 5). Nghĩa là Spring phải tạo proxy sớm cho mọi bean, phá vỡ nguyên tắc "proxy chỉ tạo ở after-init, trên bean đã hoàn chỉnh". Tầng 3 giải quyết chuyện này bằng cách trì hoãn: nó chỉ cất một lambda, gần như không tốn gì, và **chỉ khi thật sự có vòng lặp** mới gọi lambda đó để tạo proxy sớm. Vòng lặp hiếm khi xảy ra, nên chi phí trung bình gần bằng không.

**Cái giá của việc tạo proxy sớm.** Chỉ những BPP hỗ trợ tham chiếu sớm mới tham gia được vào cơ chế này, và auto-proxy creator là một trong số đó. BPP nào bọc bean ở after-init mà **không** hỗ trợ early reference thì gây mâu thuẫn: bean khác đã giữ object gốc, giờ container lại muốn công bố một bản đã bọc khác. Spring phát hiện mâu thuẫn này và ném lỗi (sự cố 1 ở 4.4).

**Vì sao Boot cấm hẳn?** Vì vòng lặp gần như luôn là dấu hiệu trách nhiệm bị chia sai giữa các class. Việc Spring âm thầm giải nó bằng early reference chỉ che giấu vấn đề, và còn kéo theo rủi ro: bean B có thể dùng bean A khi A chưa khởi tạo xong (`@PostConstruct` của A chưa chạy). Cái giá là code cũ nâng cấp lên Boot 2.6 bị gãy. Lối thoát tạm thời là bật lại property.

**Thứ tự xử lý đúng khi gặp vòng lặp**, từ tốt nhất tới chữa cháy:

1. **Thiết kế lại**: tách phần dùng chung ra một service thứ ba, ví dụ `OpenOrderQuery`, mà cả `OrderService` và `RiskService` cùng phụ thuộc.
2. **Dùng event**: A publish event, B lắng nghe, nên A không cần biết tới B.
3. Đặt `@Lazy` tại injection point.
4. Inject `ObjectProvider<B>` và gọi `getObject()` khi cần.
5. Cuối cùng mới bật `allow-circular-references=true`.

### 4.4. Khi chạy thật (production): lỗi hay gặp, triệu chứng, cách phát hiện, cách sửa

**Sự cố 1: thêm `@Async` vào một bean trong vòng lặp, ứng dụng không khởi động.** Bối cảnh: một hệ thống cũ đang bật `allow-circular-references=true`. Ai đó thêm `@Async` vào một method của `OrderService`, và log báo:

```
BeanCurrentlyInCreationException: Error creating bean with name 'orderService': Bean with name 'orderService'
has been injected into other beans [riskService] in its raw version as part of a circular reference, but has
eventually been wrapped. This means that said other beans do not use the final version of the bean.
```

Thông báo này nói đúng điều đã xảy ra: `riskService` đã nhận phiên bản "thô" (raw, chưa bọc) của `orderService`, nhưng cuối cùng `orderService` lại bị bọc thành một object khác. Nguyên nhân là `@Async` được bọc bởi một BPP riêng ở after-init, và BPP này **không** tham gia cơ chế early reference. Vì vậy ở bước 5, factory trả về object gốc `O` cho `riskService`. Đến after-init, BPP của `@Async` lại bọc `O` thành một proxy mới. Spring phát hiện chuyện này ở phép kiểm tra cuối quy trình tạo bean (bước 8 của bảng trace: "kết quả cuối có còn là object đã cho mượn không"; thông báo trên là nguyên văn trong source 6.2). `@Transactional` không gây lỗi này vì auto-proxy creator có hỗ trợ early reference. Cách sửa đúng là phá vòng lặp. Tạm thời có thể đặt `@Lazy` tại injection point trong `RiskService`.

> 📎 **Để tra mã nguồn (không cần thuộc):** BPP của `@Async` là `AsyncAnnotationBeanPostProcessor`; phép kiểm tra là `exposedObject != bean` cuối `doCreateBean`.

**Sự cố 2: nâng cấp Boot 2.5 lên 2.6+ (hoặc lên 3.x) và gặp hình vòng lặp.** Đọc hình Boot vẽ để xác định cạnh nào là "sai hướng" về mặt nghiệp vụ, rồi tách ra. Đừng bật property toàn cục chỉ để qua CI. Nếu buộc phải tạm bật, hãy ghi một ticket kỹ thuật kèm danh sách các vòng lặp cần xử lý.

**Sự cố 3: `NullPointerException` trong `@PostConstruct` của B khi gọi A.** Khi vòng lặp được cho phép, B nhận early reference của A trước khi A inject xong. Nếu `@PostConstruct` của B gọi một method của A, và method đó dùng một field của A chưa được inject, thì gặp NPE. Đây là lý do thực tế thứ hai để cấm vòng lặp.

### 4.5. Chuỗi follow-up interviewer hay hỏi tiếp

**"Prototype bean bị vòng lặp thì sao?"** Không giải được trong mọi trường hợp. Prototype không được cache, nên không có early reference nào để cho mượn. Spring phát hiện vòng lặp qua một tập "prototype đang tạo" riêng và ném `BeanCurrentlyInCreationException`.

**"`@Lazy` phá vòng lặp constructor thế nào, có nhược điểm gì?"** Spring inject một proxy CGLIB thay cho bean thật, và proxy này không cần bean thật tồn tại vào lúc tạo. Nhược điểm có ba: lỗi cấu hình của bean thật chỉ lộ ra khi gọi lần đầu, tức mất fail-fast; mỗi lời gọi phải đi qua thêm một lớp tra cứu; và vòng lặp trong thiết kế vẫn còn nguyên. `CircularDependencyTest` có test cho thấy field được inject có class dạng `...$$SpringCGLIB$$...`.

**"Vì sao factory ở tầng 3 phải xóa sau khi gọi?"** Để early reference được tạo **đúng một lần**. Lần đầu gọi factory, kết quả được chuyển lên tầng 2. Mọi bean khác trong vòng lặp xin sau đó đều nhận cùng một object từ tầng 2. Nếu factory bị gọi hai lần, có thể sinh ra hai proxy khác nhau cho cùng một bean.

**"Khi cho phép vòng lặp, `@PostConstruct` của A chạy lúc nào so với B?"** B hoàn tất toàn bộ lifecycle, kể cả `@PostConstruct`, trước A, trong khi lúc đó A mới chỉ qua constructor. Đó là lý do B không nên dùng A bên trong `@PostConstruct`.

**"Sao Spring Framework không cấm luôn như Boot?"** Vì cần tương thích ngược với hàng triệu ứng dụng cũ (cấu hình XML, setter injection). Framework để mặc định là `true`. Boot, vốn định hình "cách làm đúng" cho ứng dụng mới, chọn `false`.

### 4.6. Trả lời mẫu

**Bản 30 giây.** *"Vòng lặp qua constructor không giải được, vì phải có B mới gọi được constructor của A và ngược lại, nên Spring ném `BeanCurrentlyInCreationException`. Vòng lặp qua field hoặc setter thì Spring giải bằng three-level cache: ngay sau constructor, nó cất một factory ở tầng 3. Khi bean khác xin, factory tạo early reference, có thể là proxy tạo sớm, rồi chuyển lên tầng 2. Tầng 3 tồn tại để chỉ tạo proxy sớm khi thật sự có vòng lặp. Từ Boot 2.6, vòng lặp bị cấm mặc định, và tôi phá vòng lặp bằng cách tách service hoặc dùng event."*

**Bản 2 phút.** *"Registry singleton có ba map: tầng 1 cho bean hoàn chỉnh, tầng 2 cho early reference đã tạo, và tầng 3 giữ một lambda biết cách tạo early reference. Ngay sau constructor, nếu cho phép vòng lặp thì Spring cất lambda này vào tầng 3. (Nói được tên ba map `singletonObjects`, `earlySingletonObjects`, `singletonFactories` thì là điểm cộng.)*

*Khi A inject field thấy cần B, và B lại cần A, Spring tra ba tầng và gọi lambda. Nếu A có `@Transactional` thì auto-proxy creator bọc A thành proxy ngay lúc đó, nên B giữ đúng proxy. Về sau, ở móc after-init của A, auto-proxy creator thấy A đã được bọc sớm nên không bọc lần hai, và container công bố chính proxy đó.*

*Hai tầng không đủ, vì muốn có early reference đúng thì phải tạo proxy sớm cho mọi bean. Tầng 3 trì hoãn việc đó tới khi thật cần. Constructor injection không cứu được vì factory chỉ được cất sau khi constructor chạy xong. Boot 2.6 đặt `spring.main.allow-circular-references=false`, nên không có factory nào được cất, và vòng lặp qua field cũng chết.*

*Trong thực tế tôi từng thấy vòng lặp cộng với `@Async` gây lỗi 'injected in its raw version', vì BPP của `@Async` không hỗ trợ early reference. Cách sửa đúng là tách phần dùng chung ra một service thứ ba."*

▶ Chạy thử: `mvn -q -f 04-spring-core/examples/pom.xml test -Dtest=CircularDependencyTest` — vòng constructor luôn lỗi; vòng field chạy trên Spring thuần nhưng bị Boot cấm; đọc thông báo `APPLICATION FAILED TO START` vẽ sẵn vòng lặp; `@Lazy` phá được vòng constructor.

📖 Bản full: [Phần 6](../04-spring-core/01-ioc-di-bean.md#phần-6-circular-dependency)

---

## 5. Configuration full mode và lite mode

**Interviewer muốn kiểm tra gì.** "`@Configuration` khác `@Component` chứa `@Bean` thế nào?" Câu hỏi nhỏ nhưng lộ ngay bạn có hiểu CGLIB làm gì với class cấu hình hay không. Follow-up hay gặp là "vì sao Boot dùng `proxyBeanMethods = false`?", và "vì sao proxy CGLIB ở đây chặn được lời gọi nội bộ, còn proxy `@Transactional` thì không?" (câu này nối sang mục 7).

### 5.1. Bài toán cụ thể

**Nền tảng trước: Spring có 3 cách khai báo bean.** Mục này nói về `@Configuration`, nên cần đặt nó đúng chỗ trong bức tranh chung:

1. **Đánh dấu class bằng stereotype annotation, để component scan tự tìm.** Có 4 stereotype: `@Component` (chung chung), `@Service` (tầng nghiệp vụ), `@Repository` (tầng truy cập dữ liệu, có thêm exception translation, xem Q2 ở cuối file), `@Controller` / `@RestController` (tầng web). Dùng cho class do bạn viết.
   ```java
   @Service public class OrderService { ... }
   ```
2. **Viết method `@Bean` trong một class cấu hình.** Dùng khi class không phải của bạn (`HikariDataSource`, client của một SDK), hoặc khi tạo bean cần logic riêng.
   ```java
   @Configuration
   public class AppConfig {
       @Bean public DataSource dataSource() { return new HikariDataSource(); }
   }
   ```
3. **Đăng ký bằng code hoặc cấu hình ngoài**: `context.registerBean(...)`, `@Import(SomeClass.class)`, hoặc file XML ở các hệ thống cũ. Ít gặp trong code ứng dụng, nhưng auto-configuration của Boot thực chất là một dạng của cách này (danh sách class cấu hình được nạp từ file trong jar).

Cách thứ 2 lại chia thành **2 chế độ**, và đó là nội dung của cả mục này. **Full mode** là khi method `@Bean` nằm trong class `@Configuration` (mặc định `proxyBeanMethods = true`). **Lite mode** là khi method `@Bean` nằm trong một `@Component` thường, một class không có annotation nào, hoặc trong `@Configuration(proxyBeanMethods = false)`. Hai chế độ chỉ khác nhau ở một chuyện: khi một method `@Bean` gọi method `@Bean` khác, bạn nhận lại bean có sẵn hay một object mới. Bài toán dưới đây cho thấy khác biệt đó đáng giá thế nào.

Xét một class cấu hình khai báo ba bean, trong đó hai bean sau gọi method của bean đầu:

```java
@Configuration
public class AppConfig {
    @Bean public DataSource dataSource() { return new HikariDataSource(cfg()); }
    @Bean public JdbcTemplate jdbcTemplate() { return new JdbcTemplate(dataSource()); }
    @Bean public NamedParameterJdbcTemplate namedJdbc() { return new NamedParameterJdbcTemplate(dataSource()); }
}
```

Nếu đọc theo Java thuần, `dataSource()` được gọi ba lần: một lần bởi container để tạo bean `dataSource`, và hai lần bên trong `jdbcTemplate()` và `namedJdbc()`. Ba lần gọi tạo ra ba connection pool, mỗi pool 10 connection, tức 30 connection tới DB thay vì 10. Thế nhưng với `@Configuration` thì thực tế chỉ có **một** pool.

Điều nguy hiểm là nếu ai đó đổi `@Configuration` thành `@Component` (hoặc thêm `proxyBeanMethods = false`), ứng dụng vẫn chạy bình thường. Chỉ là DB bắt đầu báo "too many connections", và hai `JdbcTemplate` đang dùng hai pool không phải bean, nên không ai đóng chúng khi tắt ứng dụng. Vậy `@Configuration` đã làm gì để biến ba lần gọi thành một pool?

### 5.2. Bên trong hoạt động thế nào — đi từng bước

**Spring thay class cấu hình của bạn bằng một class con.**

**Cần nhớ:** 3 cách khai báo bean (stereotype, `@Bean`, đăng ký bằng code), full mode / lite mode, `proxyBeanMethods = false`, CGLIB, nhận dependency qua tham số method `@Bean`.

Ở pha BFPP (bước 1 của giai đoạn A trong mục 1), BFPP xử lý cấu hình đánh dấu mỗi class `@Configuration` là "full". Rồi nó sinh ra một class con bằng CGLIB, `AppConfig$$SpringCGLIB$$0 extends AppConfig`, và sửa `BeanDefinition` để trỏ tới class con này. Vì vậy instance cấu hình mà Spring tạo ra thật sự là instance của class con. Class con override mọi method `@Bean`, và mỗi method override chuyển lời gọi vào một interceptor. Interceptor này phải phân biệt hai tình huống: container gọi method để tạo bean, hay một method `@Bean` khác gọi nó:

```java
// ConfigurationClassEnhancer.BeanMethodInterceptor.intercept — Spring 6.2 (rút gọn)
ConfigurableBeanFactory beanFactory = getBeanFactory(enhancedConfigInstance);
String beanName = BeanAnnotationHelper.determineBeanNameFor(beanMethod);
...
if (isCurrentlyInvokedFactoryMethod(beanMethod)) {
    // The factory is calling the bean method in order to instantiate and register the bean
    // (i.e. via a getBean() call) -> invoke the super implementation of the method to actually
    // create the bean instance.
    return cglibMethodProxy.invokeSuper(enhancedConfigInstance, beanMethodArgs);   // chạy thân method thật
}
return resolveBeanReference(beanMethod, beanMethodArgs, beanFactory, beanName);   // → beanFactory.getBean(beanName)
```

Đọc đoạn này theo hai nhánh:

- **Nhánh `if`: container đang gọi chính method này để tạo bean.** Interceptor chạy thân method thật của `AppConfig` (gọi lên lớp cha). Bean được tạo đúng một lần ở đây.
- **Nhánh còn lại: một method `@Bean` khác gọi vào.** Interceptor không chạy thân method, mà gọi `getBean(beanName)` để lấy bean đã có trong container. Nếu bean chưa có thì `getBean` sẽ tạo nó, và lần tạo đó lại rơi vào nhánh `if`.

**Trace ba lời gọi `dataSource()`:**

| Lời gọi | Ai gọi | Container có đang gọi đúng method này để tạo bean? | Kết quả |
|---|---|---|---|
| 1 | Container tạo bean `dataSource` | Có | Chạy thân method thật → pool #1, đăng ký làm bean |
| 2 | Thân `jdbcTemplate()` gọi `dataSource()` (thực chất `this.dataSource()`, mà `this` là class con) | Không (đang tạo `jdbcTemplate`, không phải `dataSource`) | `getBean("dataSource")` → pool #1 |
| 3 | Thân `namedJdbc()` gọi `dataSource()` | Không | pool #1 |

> 📎 **Để tra mã nguồn (không cần thuộc):** BFPP xử lý cấu hình = `ConfigurationClassPostProcessor` (method `enhanceConfigurationClasses`); class sinh class con = `ConfigurationClassEnhancer`; interceptor = `BeanMethodInterceptor`; phép kiểm tra nhánh = `isCurrentlyInvokedFactoryMethod`; hai nhánh = `invokeSuper` / `resolveBeanReference`.

**Lite mode thì khác hẳn.** Lite mode là khi `@Bean` nằm trong một `@Component` thường, hoặc trong `@Configuration(proxyBeanMethods = false)`. Khi đó không có class con nào, nên `this.dataSource()` chỉ là một lời gọi Java thuần: chạy thân method và tạo pool mới mỗi lần. `ConfigurationModeTest` cho thấy đúng con số: full mode có 1 pool, lite mode có 3 pool.

**Điểm mấu chốt khi so với proxy AOP.** Ở đây CGLIB **nâng cấp chính class cấu hình**, không có object target nào khác. Bên trong method `jdbcTemplate()`, `this` chính là instance của class con, nên gọi nội bộ `this.dataSource()` vẫn đi qua method override. Proxy AOP (mục 6, 7) thì khác: nó bọc một object target **riêng biệt**, và code của bạn chạy bên trong target đó, nên `this` là target, và gọi nội bộ sẽ thoát khỏi proxy. Hãy nhớ sự khác biệt này, vì nó là chìa khóa của mục 7.

### 5.3. Vì sao thiết kế như vậy — trade-off

**Vì sao có full mode?** Để bạn viết code cấu hình tự nhiên kiểu Java, như `new JdbcTemplate(dataSource())`, mà vẫn giữ đúng ngữ nghĩa singleton. Cái giá là phải sinh class con lúc khởi động (tốn thời gian và bộ nhớ metaspace). Class cấu hình cũng không được `final`, và method `@Bean` không được `private` hay `final`, vì CGLIB không override được những thứ đó. Ngoài ra, cơ chế này gây khó cho GraalVM native image, vì class con phải được sinh sẵn lúc build.

**Vì sao Boot dùng `proxyBeanMethods = false` cho hầu hết auto-configuration?** Boot có hàng trăm class auto-config. Bỏ CGLIB giúp khởi động nhanh hơn và thân thiện với native image. Đổi lại, các method `@Bean` của Boot không gọi lẫn nhau, mà nhận dependency qua **tham số method**.

**Khuyến nghị:** luôn nhận dependency qua tham số của method `@Bean`, ví dụ `@Bean JdbcTemplate jdbcTemplate(DataSource ds)`. Code viết như vậy đúng ở cả hai mode, không phụ thuộc CGLIB, và rõ ràng hơn về việc bean nào cần bean nào.

### 5.4. Khi chạy thật (production): lỗi hay gặp, triệu chứng, cách phát hiện, cách sửa

**Sự cố 1: số connection tới DB gấp đôi, gấp ba cấu hình.** Triệu chứng: DB báo gần chạm `max_connections`, metric `hikaricp_connections` cho thấy nhiều pool (`HikariPool-1`, `HikariPool-2`...) trong khi cấu hình chỉ có một. Để chẩn đoán, tìm các dòng log `HikariPool-N - Starting...` lúc khởi động để đếm số pool, rồi tìm class cấu hình dùng `proxyBeanMethods = false` hoặc `@Component` mà các method `@Bean` lại gọi nhau. Sửa bằng cách chuyển sang nhận dependency qua tham số.

**Sự cố 2: method `@Bean` là `static` mà lại gọi nhau.** Method `static` không override được, nên kể cả ở full mode, lời gọi cũng không bị chặn: mỗi lần gọi tạo một object mới. `ConfigurationModeTest` có gợi ý thí nghiệm đổi `pool()` thành `static` để thấy điều này. Chỉ dùng `static` cho method `@Bean` trả về BFPP (mục 1).

**Sự cố 3: `@Configuration` viết bằng Kotlin lỗi lúc khởi động.** Lỗi là `@Configuration class may not be final`, vì trong Kotlin class mặc định là `final`, và CGLIB không tạo được class con. Cần plugin `kotlin-spring` (thuộc nhóm all-open, tự mở các class có annotation Spring). Spring Initializr đã cấu hình sẵn plugin này.

### 5.5. Chuỗi follow-up interviewer hay hỏi tiếp

**"Gọi `dataSource()` trong lite mode thì object trả về có phải bean không?"** Không. Nó là một object thường: không được BPP xử lý, không có proxy, không có `@PreDestroy`, và không ai đóng pool khi tắt ứng dụng.

**"Full mode sinh class con lúc nào?"** Ở pha BFPP (bước 1 của giai đoạn A). BFPP xử lý cấu hình thay class trong bản vẽ bằng class con, trước khi bất kỳ bean thường nào được tạo. Bạn có thể kiểm tra bằng cách in `ctx.getBean(AppConfig.class).getClass()`, sẽ thấy `AppConfig$$SpringCGLIB$$0`.

**"Có nên luôn dùng `proxyBeanMethods = false`?"** Với code mới, nếu mọi method `@Bean` nhận dependency qua tham số thì nên, vì đó là lựa chọn nhanh hơn. Nếu codebase cũ có các method `@Bean` gọi nhau thì giữ mặc định, hoặc sửa hết sang tham số trước khi tắt.

**"`@Repository` khác `@Service` gì?"** Câu này hay được hỏi kèm vì cùng chủ đề khai báo bean. Các stereotype annotation chủ yếu khác nhau về ngữ nghĩa. Riêng `@Repository` có thêm **exception translation**: một BPP riêng bọc proxy quanh repository để dịch exception của JPA/Hibernate thành `DataAccessException` của Spring. (Nói thêm được tên BPP đó, `PersistenceExceptionTranslationPostProcessor`, thì là điểm cộng.)

### 5.6. Trả lời mẫu

**Bản 30 giây.** *"`@Configuration` mặc định chạy ở full mode: Spring sinh một class con CGLIB override mọi method `@Bean`. Nên khi một method `@Bean` gọi method `@Bean` khác, lời gọi đi vào method override và nhận lại singleton có sẵn. `@Component` hoặc `proxyBeanMethods = false` là lite mode, lời gọi là Java thuần nên tạo object mới. Tôi luôn nhận dependency qua tham số method `@Bean` để code đúng ở cả hai mode, giống cách Boot làm."*

**Bản 2 phút.** *"Ở pha BFPP, Spring thay class cấu hình bằng một class con CGLIB. Interceptor của từng method `@Bean` kiểm tra: nếu chính container đang gọi method này để tạo bean thì chạy thân method thật; còn nếu là lời gọi nội bộ từ một method `@Bean` khác thì `getBean(name)` trả về bean có sẵn. Vì vậy gọi `dataSource()` ba lần vẫn chỉ có một pool. Ở lite mode thì ra ba pool, trong đó hai cái không phải bean và không ai đóng.*

*Khác với proxy AOP, ở đây không có target riêng: chính instance cấu hình là class con, nên lời gọi nội bộ vẫn bị chặn. Còn proxy `@Transactional` bọc một target riêng, nên self-invocation thoát khỏi proxy.*

*Cái giá của full mode là phải sinh class bằng CGLIB lúc khởi động, class không được `final`, và khó cho native image. Vì vậy Boot dùng `proxyBeanMethods = false` và truyền dependency qua tham số."*

▶ Chạy thử: `mvn -q -f 04-spring-core/examples/pom.xml test -Dtest=ConfigurationModeTest` — full mode in class `$$SpringCGLIB$$` và chỉ có 1 pool, lite mode tạo 3 pool.

📖 Bản full: [Phần 3](../04-spring-core/01-ioc-di-bean.md#phần-3-khai-báo-bean-stereotype-annotation-configuration-và-bean)

---

## 6. AOP và proxy: JDK dynamic proxy, CGLIB, chuỗi interceptor

**Interviewer muốn kiểm tra gì.** Câu mở thường là "AOP là gì, Spring hiện thực AOP thế nào?" hoặc "JDK dynamic proxy khác CGLIB ra sao, Boot dùng cái nào?". Mức dùng được là kể đúng tên aspect, advice, pointcut. Mức hiểu cơ chế là nói được proxy do ai tạo, tạo lúc nào, lời gọi đi qua chuỗi interceptor ra sao, và vì sao Boot mặc định CGLIB. Mức production là biết `BeanNotOfRequiredTypeException`, biết method `final` bị bỏ qua, và biết đặt thứ tự aspect retry so với transaction.

### 6.1. Bài toán cụ thể

Giả sử yêu cầu là mọi method service phải đo thời gian, chạy trong transaction và kiểm tra quyền. Nếu viết tay, 2 dòng nghiệp vụ sẽ bị chôn giữa 15 dòng `getConnection / setAutoCommit(false) / try / commit / catch / rollback / finally / log`, và 50 method là 50 lần copy đoạn đó. Những thứ như log, transaction, phân quyền, cache, retry được gọi là **cross-cutting concerns** (mối quan tâm cắt ngang), vì chúng không thuộc về một class nào mà cắt ngang qua rất nhiều class.

**AOP (Aspect-Oriented Programming)** cho phép viết phần hạ tầng đó một lần, rồi khai báo "áp nó cho những method nào". Ví dụ một aspect đo thời gian cho mọi method có annotation `@Timed`:

```java
@Aspect @Component @Order(1)                               // thiếu @Component thì aspect không bao giờ chạy
public class TimingAspect {
    @Around("@annotation(com.example.Timed)")             // pointcut: method có @Timed
    public Object measure(ProceedingJoinPoint pjp) throws Throwable {
        long start = System.nanoTime();
        try {
            return pjp.proceed();                          // chạy tiếp chuỗi, NHỚ return kết quả
        } finally {
            log.info("{} took {} ms", pjp.getSignature().toShortString(), (System.nanoTime() - start) / 1_000_000);
        }
    }
}

@Service
public class QuoteService {
    @Timed @Transactional(readOnly = true)
    public BigDecimal bestPrice(String symbol) { ... }
}
```

Câu hỏi thật sự ở đây là: `QuoteService` đã compile xong, và không có dòng nào trong nó gọi tới `TimingAspect`. Vậy làm sao lời gọi `quoteService.bestPrice("VNM")` từ controller lại đi qua được cả aspect lẫn transaction?

### 6.2. Bên trong hoạt động thế nào — đi từng bước

**Trước hết là bộ từ vựng, gắn vào ví dụ trên.** Interviewer hay hỏi định nghĩa, nên bạn cần nói được từng từ.

**Cần nhớ:** aspect / pointcut / advice / advisor, 5 loại advice, JDK dynamic proxy vs CGLIB (3 quy tắc chọn), `spring.aop.proxy-target-class`, chuỗi interceptor và `proceed()`, `@Order` (nhỏ hơn = ngoài hơn).

- **Aspect** là class chứa logic cắt ngang, ở đây là `TimingAspect`.
- **Join point** là một điểm trong chương trình mà ta có thể chen logic vào. Với Spring AOP chỉ có một loại join point: **một lần thực thi method**, ví dụ lần gọi `bestPrice("VNM")`.
- **Pointcut** là bộ lọc chọn ra những join point cần can thiệp, giống mệnh đề `WHERE` trong SQL. Ở đây là `@annotation(Timed)`.
- **Advice** là đoạn code chạy tại join point, kèm thời điểm chạy. Ở đây là method `measure` với `@Around`.
- **Target** là object nghiệp vụ thật, còn **proxy** là object bọc bên ngoài để chặn lời gọi.
- **Advisor** là cặp (pointcut, advice) mà Spring dùng nội bộ.
- **Weaving** là việc gắn aspect vào target. Spring làm việc này lúc runtime, bằng cách tạo proxy.

Có năm loại advice. Cách dễ nhớ nhất là hình dung chúng là các vị trí trong một khối `try/catch/finally` bao quanh method gốc:

- `@Before` chạy trước method.
- `@AfterReturning` chạy sau khi method trả về bình thường, và đọc được kết quả.
- `@AfterThrowing` chạy khi method ném lỗi. Nó chỉ quan sát được, **không nuốt** được exception.
- `@After` luôn chạy, như khối `finally`.
- `@Around` bao trọn method, và tự quyết định có gọi `proceed()` hay không. Vì vậy chỉ `@Around` mới làm được retry, cache, hay sửa kết quả trả về.

Viết cả năm loại trong một aspect, cùng áp lên `QuoteService.bestPrice`, trông như sau. Dòng `@Pointcut` khai báo bộ lọc một lần rồi đặt tên cho nó, để năm advice dùng lại:

```java
@Aspect @Component
public class QuoteAudit {
    @Pointcut("execution(* com.example.QuoteService.bestPrice(..))")
    void bestPrice() {}                                                   // tên pointcut, thân rỗng

    @Before("bestPrice()")
    void before(JoinPoint jp) { log.info("gọi với {}", Arrays.toString(jp.getArgs())); }  // trước method

    @AfterReturning(pointcut = "bestPrice()", returning = "price")
    void ok(BigDecimal price) { log.info("giá = {}", price); }             // chỉ khi trả về bình thường

    @AfterThrowing(pointcut = "bestPrice()", throwing = "ex")
    void failed(Exception ex) { log.warn("lỗi {}", ex.toString()); }       // chỉ khi ném lỗi; không nuốt được

    @After("bestPrice()")
    void always() { log.info("xong"); }                                   // luôn chạy, như finally

    @Around("bestPrice()")
    Object around(ProceedingJoinPoint pjp) throws Throwable {             // bao trọn: tự gọi proceed()
        return pjp.proceed();
    }
}
```

Đi qua đoạn trên với một lần gọi thành công, thứ tự in ra là: phần trước `proceed()` của `@Around` → `@Before` → method thật → `@AfterReturning` → `@After` → phần sau `proceed()` của `@Around`. Nếu method ném lỗi thì `@AfterThrowing` thay chỗ cho `@AfterReturning`, còn `@After` vẫn chạy. Thứ tự này đúng cho các advice trong **cùng một aspect** từ Spring 5.2.7 trở đi; giữa các aspect khác nhau thì thứ tự do `@Order` quyết định (xem trace ở dưới).

**Spring chọn JDK proxy hay CGLIB theo 3 quy tắc.** Đây là câu hỏi gần như chắc chắn đi kèm, nên nói gọn trước khi đọc mã nguồn ở bước 1:

1. **Cấu hình yêu cầu proxy theo class** (`proxyTargetClass = true`, mà Spring Boot đặt sẵn qua `spring.aop.proxy-target-class=true`): dùng **CGLIB**, kể cả khi bean có interface.
2. **Bean không implement interface nào** (do bạn khai báo): dùng **CGLIB**, vì JDK proxy không có gì để implement.
3. **Bean có interface và không yêu cầu proxy theo class** (Spring Framework thuần, hoặc Boot với `proxy-target-class=false`): dùng **JDK dynamic proxy**.

Có một ngoại lệ nhỏ ở hai quy tắc đầu: nếu chính target là interface, là một JDK proxy khác, hoặc là lambda thì không tạo được class con, nên Spring quay về JDK proxy. Kết luận thực tế: **trên Spring Boot, gần như mọi bean được proxy đều là CGLIB.**

**Bước 1: proxy được tạo lúc khởi động.** Như đã thấy ở mục 1, ở móc after-init, auto-proxy creator duyệt mọi advisor có trong container. Mỗi method advice trong một class `@Aspect` trở thành một advisor, còn `@Transactional` thì đã có sẵn một advisor do Spring đăng ký. Nó giữ lại những advisor có pointcut khớp với ít nhất một method của `QuoteService`, rồi sắp xếp chúng theo `@Order`. Nếu có ít nhất một advisor thì tạo proxy. Loại proxy (JDK hay CGLIB) được chọn ở đoạn sau:

```java
// DefaultAopProxyFactory.createAopProxy — Spring 6.2 (nguyên văn)
if (config.isOptimize() || config.isProxyTargetClass() || !config.hasUserSuppliedInterfaces()) {
    Class<?> targetClass = config.getTargetClass();
    ...
    if (targetClass == null || targetClass.isInterface() ||
            Proxy.isProxyClass(targetClass) || ClassUtils.isLambdaClass(targetClass)) {
        return new JdkDynamicAopProxy(config);     // target là interface, JDK proxy, hoặc lambda: không tạo class con được
    }
    return new ObjenesisCglibAopProxy(config);     // trường hợp thường gặp: CGLIB
}
else {
    return new JdkDynamicAopProxy(config);         // có interface và không yêu cầu proxy theo class
}
```

Đọc theo điều kiện ở dòng đầu. Nếu cấu hình yêu cầu proxy theo class (`isProxyTargetClass()`), hoặc bean không có interface nào do người dùng khai báo, thì Spring dùng **CGLIB**, trừ vài trường hợp đặc biệt không tạo được class con (target tự nó là interface, là JDK proxy, hay là lambda). Ngược lại, tức bean có interface và không yêu cầu proxy theo class, thì dùng **JDK dynamic proxy**.

Boot đặt sẵn `spring.aop.proxy-target-class=true`, nên `isProxyTargetClass()` đúng, và gần như mọi bean đều thành **CGLIB proxy**, kể cả bean có interface. Kết quả thật trong `AopTimingTest`: `PricingEngine bean class = SimplePricingEngine$$SpringCGLIB$$0`, dù `SimplePricingEngine` có implement interface `PricingEngine`.

> 📎 **Để tra mã nguồn (không cần thuộc):** tìm advisor = `AbstractAutoProxyCreator.wrapIfNecessary` → `getAdvicesAndAdvisorsForBean` → `createProxy`; advisor có sẵn của `@Transactional` = `BeanFactoryTransactionAttributeSourceAdvisor`; chọn loại proxy = `DefaultAopProxyFactory.createAopProxy`.

**Hai cách để một object "đóng vai" một class khác.** JDK dynamic proxy và CGLIB giải cùng một bài toán: tạo ra một object mà người gọi tưởng là bean của họ, nhưng thật ra chặn được mọi lời gọi. Chúng khác nhau ở cách "đóng vai". JDK proxy tạo một class mới **implement cùng interface** với bean. CGLIB tạo một **class con** của chính class bean. Từ khác biệt đó sinh ra các khác biệt còn lại:

| | JDK dynamic proxy | CGLIB |
|---|---|---|
| Cơ chế | `java.lang.reflect.Proxy` sinh class `$Proxy139 implements PricingEngine`; mọi method chuyển vào một `InvocationHandler` | Sinh bytecode class con `SimplePricingEngine$$SpringCGLIB$$0 extends SimplePricingEngine`, override method để chuyển vào một interceptor trung tâm của proxy |
| Yêu cầu | Target **phải có interface**; chỉ chặn method của interface | Class không `final`; method không `final`/`private`/`static` |
| Inject theo class cụ thể | **Lỗi** `BeanNotOfRequiredTypeException`, vì bean là `$Proxy139`, không phải `SimplePricingEngine` | Được, vì proxy là class con |
| Tạo instance proxy | Gọi constructor của `$Proxy` | Dùng **Objenesis**, không gọi constructor của class bạn, nên field của instance proxy đều `null` (quan trọng ở mục 13) |

Dòng cuối cần giải thích thêm. **Objenesis** là một thư viện tạo được object mà không chạy constructor nào. Spring dùng nó vì constructor của class bạn có thể có tác dụng phụ hoặc đòi tham số, mà instance proxy chỉ là cái vỏ chuyển tiếp nên không cần constructor chạy. Hệ quả là mọi field trong instance proxy đều `null`. Bình thường điều này vô hại, nhưng mục 13 sẽ cho thấy nó gây NPE khó hiểu như thế nào.

> 📎 **Để tra mã nguồn (không cần thuộc):** `InvocationHandler` của Spring là `JdkDynamicAopProxy`; interceptor trung tâm của proxy CGLIB là `CglibAopProxy.DynamicAdvisedInterceptor`.

**Bước 2: lời gọi lúc runtime.** Controller gọi `quoteService.bestPrice("VNM")`. Biến `quoteService` thật ra trỏ tới proxy CGLIB, và method override của proxy chuyển lời gọi vào interceptor trung tâm:

```java
// CglibAopProxy.DynamicAdvisedInterceptor.intercept — Spring 6.2 (rút gọn)
target = targetSource.getTarget();                                           // object QuoteService THẬT, riêng biệt
List<Object> chain = this.advised.getInterceptorsAndDynamicInterceptionAdvice(method, targetClass);
if (chain.isEmpty()) {
    retVal = AopUtils.invokeJoinpointUsingReflection(target, method, argsToUse);   // không advice: gọi thẳng
} else {
    retVal = new ReflectiveMethodInvocation(proxy, target, method, args, targetClass, chain).proceed();
}
```

Đọc đoạn này từ trên xuống:

- **Dòng đầu lấy target.** Đây là object `QuoteService` thật, một object **riêng biệt** mà container đã tạo ở mục 1. Proxy không gọi `super.bestPrice()`, mà gọi method trên target này. Chi tiết nhỏ này chính là toàn bộ lời giải thích cho self-invocation ở mục 7.
- **Dòng thứ hai lấy chuỗi interceptor** áp lên method đang được gọi. Chuỗi được cache theo method, nên không phải tính lại mỗi lần.
- **Nếu chuỗi rỗng**, tức method này không có advice nào, proxy gọi thẳng method trên target.
- **Nếu chuỗi có phần tử**, proxy tạo một object "lời gọi" (method invocation) và gọi `proceed()` để chạy lần lượt các interceptor.

**Chuỗi interceptor chạy bằng cách nào?** Bằng đệ quy trong `proceed()`. Object "lời gọi" giữ một chỉ số cho biết đang ở interceptor thứ mấy:

```java
// ReflectiveMethodInvocation.proceed — Spring 6.2 (rút gọn)
// We start with an index of -1 and increment early.
if (this.currentInterceptorIndex == this.interceptorsAndDynamicMethodMatchers.size() - 1) {
    return invokeJoinpoint();                         // hết interceptor: gọi method thật trên target
}
Object interceptor = this.interceptorsAndDynamicMethodMatchers.get(++this.currentInterceptorIndex);
return ((MethodInterceptor) interceptor).invoke(this);   // interceptor tự gọi lại proceed() khi muốn đi tiếp
```

Mỗi lần `proceed()` được gọi, chỉ số tăng lên một và interceptor tiếp theo được gọi. Interceptor đó làm phần việc "trước", rồi tự gọi lại `proceed()` để đi tiếp vào trong. Khi đã hết interceptor, nó gọi method thật trên target. Sau đó kết quả trả ngược ra ngoài, qua từng interceptor theo thứ tự ngược lại, và mỗi interceptor làm phần việc "sau" của nó. Cơ chế này giống hệt middleware pipeline mà bạn đã quen.

> 📎 **Để tra mã nguồn (không cần thuộc):** object "lời gọi" là `ReflectiveMethodInvocation`; chỉ số là field `currentInterceptorIndex`; gọi target là `invokeJoinpoint()`.

**Trace với `bestPrice`.** Chuỗi có 3 phần tử. `[0]` là một interceptor phụ Spring tự thêm vào khi có aspect kiểu AspectJ. `[1]` là advice `@Around` của `TimingAspect`, có `@Order(1)` nên nằm ngoài. `[2]` là `TransactionInterceptor` — interceptor của `@Transactional`, mặc định có thứ tự thấp nhất nên nằm trong cùng:

| Bước | Chỉ số | Ai đang chạy | Làm gì |
|---|---|---|---|
| 1 | -1 → 0 | Interceptor phụ | Cất invocation hiện tại vào ThreadLocal để `pjp` dùng được, gọi `proceed()` |
| 2 | 0 → 1 | `TimingAspect.measure` | Ghi `start`, `pjp.proceed()` |
| 3 | 1 → 2 | `TransactionInterceptor` | Mở transaction read-only (mục 8), gọi `proceed()` |
| 4 | 2 = size-1 | Gọi target | `target.bestPrice("VNM")` chạy code thật |
| 5 | | trả ngược | `TransactionInterceptor` commit → `TimingAspect` log thời gian (đã gồm cả thời gian commit) → về controller |

> 📎 **Để tra mã nguồn (không cần thuộc):** interceptor phụ ở `[0]` là `ExposeInvocationInterceptor`; thứ tự mặc định của `TransactionInterceptor` là `Ordered.LOWEST_PRECEDENCE`.

Hình dung theo chiều đi vào:

```
Controller → proxy CGLIB → [Expose] → [TimingAspect @Order(1)] → [TransactionInterceptor] → target.bestPrice()
                                                ↑ ngoài cùng                ↑ trong cùng
```

Quy tắc thứ tự cần nhớ: `@Order` **nhỏ hơn thì nằm ngoài hơn**, tức vào trước và ra sau. Vì `TimingAspect` nằm ngoài transaction, thời gian nó đo đã bao gồm cả thời gian commit.

### 6.3. Vì sao thiết kế như vậy — trade-off

**Vì sao Spring AOP dùng proxy runtime thay vì sửa bytecode như AspectJ?** **AspectJ** là một framework AOP đầy đủ. Nó sửa trực tiếp bytecode của class, hoặc lúc compile (bằng compiler `ajc`), hoặc lúc nạp class (bằng một Java agent). Vì sửa ngay trong class nên AspectJ chặn được gần như mọi thứ: method private, constructor, phép gán field, object tự `new` ra, và cả lời gọi nội bộ. Spring AOP chọn proxy vì không cần compiler hay agent đặc biệt nào, cấu hình gần như bằng không, và đủ cho 95% nhu cầu (transaction, security, cache, log). Cái giá là nó chỉ chặn được lời gọi **từ bên ngoài đi vào qua proxy**, chỉ trên Spring bean, và chỉ trên method override được. Spring AOP mượn **cú pháp** của AspectJ (`@Aspect`, `execution(...)`, và dùng thư viện `aspectjweaver` để phân tích pointcut), nhưng không dùng cơ chế sửa bytecode của nó.

**Vì sao Boot 2.0+ mặc định CGLIB?** Với JDK proxy, chỉ cần một chỗ inject theo class cụ thể (`@Autowired SimplePricingEngine engine`) là đủ để ứng dụng gãy, vào ngày ai đó thêm `@Transactional` vào bean. Bean đột nhiên thành `$Proxy`, và chỗ inject kia ném `BeanNotOfRequiredTypeException`. CGLIB tránh được loại lỗi "thêm annotation ở chỗ này, gãy ở chỗ khác" đó. Cái giá là phải sinh class con, và class/method không được `final`. Muốn quay lại hành vi cũ thì đặt `spring.aop.proxy-target-class=false`.

**Vì sao dùng một chuỗi interceptor thay vì mỗi aspect một proxy?** Mỗi bean chỉ có một proxy, chứa danh sách advisor đã sắp xếp. Nhờ vậy không có cảnh proxy lồng proxy, thứ tự được điều khiển rõ ràng qua `@Order`, và vì chuỗi được cache theo method nên chi phí mỗi lời gọi chỉ là vài lời gọi method.

> 💡 **Liên hệ .NET**: cơ chế này giống Action Filter hay middleware của ASP.NET Core, nhưng filter chỉ bọc được action của controller. Gần hơn là `DispatchProxy` hoặc Castle DynamicProxy (dùng trong interceptor của Autofac). Chúng cũng là proxy runtime, và cũng không chặn được lời gọi nội bộ.

### 6.4. Khi chạy thật (production): lỗi hay gặp, triệu chứng, cách phát hiện, cách sửa

**Sự cố 1: retry không có tác dụng vì nằm bên trong transaction.** Một aspect retry (hoặc `@Retryable`) bắt `OptimisticLockException` rồi thử lại, nhưng lần thử nào cũng lỗi. Nguyên nhân là aspect retry nằm **trong** `TransactionInterceptor`, nên mọi lần thử đều dùng chung một transaction đã hỏng: transaction đã bị đánh dấu rollback-only, và persistence context vẫn giữ entity cũ. Để chẩn đoán, bật `logging.level.org.springframework.transaction.interceptor=TRACE`. Nếu chỉ thấy một dòng `Getting transaction for [...]` cho nhiều lần thử thì đúng là vậy. Cách sửa: retry phải nằm **ngoài** transaction, bằng cách đặt `@Order` nhỏ hơn cho aspect retry, hoặc đặt retry ở một bean gọi từ bên ngoài.

**Sự cố 2: `@Around` làm method trả về `null`.** Nếu bạn quên `return` và chỉ viết `pjp.proceed();`, caller sẽ nhận `null`. Với kiểu trả về primitive, lỗi sẽ là `AopInvocationException: Null return value from advice does not match primitive return type`. Còn nếu quên gọi `proceed()` hẳn thì method gốc không bao giờ chạy. Hãy viết unit test cho aspect với một bean giả để bắt các lỗi này.

**Sự cố 3: aspect không chạy với một method.** Kiểm tra theo thứ tự sau. Aspect có `@Component` không? `@Aspect` một mình không đăng ký bean. Pointcut có khớp không? Thử một pointcut rộng hơn như `execution(* com.example..*(..))`. Method có phải `final`, `private` hay `static` không? Lời gọi có phải self-invocation không (mục 7)? Bean có phải do Spring tạo không? Để debug nhanh, `AopUtils.isAopProxy(bean)` cho biết bean có phải proxy không, và `((Advised) bean).getAdvisors()` liệt kê các advisor đang áp lên bean.

### 6.5. Chuỗi follow-up interviewer hay hỏi tiếp

**"Tự viết JDK proxy thế nào?"** Gọi `Proxy.newProxyInstance(loader, new Class<?>[]{PricingEngine.class}, (proxy, method, args) -> { before(); try { return method.invoke(target, args); } finally { after(); } })`. Tham số cuối là một `InvocationHandler`: mọi lời gọi trên proxy đều đi vào đó, và bạn tự quyết định làm gì trước và sau khi gọi target. `ProxyTypeTest` có đúng ví dụ này và in ra `$Proxy138`. Nếu ép kiểu kết quả về class cụ thể thì sẽ gặp `ClassCastException`, vì proxy chỉ implement interface.

**"CGLIB có còn là thư viện ngoài không?"** Không. Spring đã đóng gói lại CGLIB trong package `org.springframework.cglib` từ lâu, nên không cần thêm dependency. Tên class proxy cũng đổi từ `$$EnhancerBySpringCGLIB$$<hash>` (Spring 5) sang `$$SpringCGLIB$$0` (Spring 6).

**"Pointcut `execution` và `@annotation` khác nhau thế nào? Nên dùng cái nào?"** `execution(public * com.example.service..*(..))` chọn method theo chữ ký và package. Cách này rộng và dễ áp nhầm vào method không mong muốn. `@annotation(Timed)` chỉ chọn method có annotation, nên tường minh hơn. Với aspect nghiệp vụ, dùng annotation an toàn hơn, vì người đọc code thấy ngay method nào bị can thiệp. Ngoài ra còn `within(...)` để chọn theo kiểu chứa method, và `bean(name)` để chọn theo tên bean (cú pháp riêng của Spring).

**"Có thể có nhiều proxy lồng nhau không?"** Thường là không, vì các advisor của auto-proxy creator được gộp vào cùng một proxy. Có những BPP độc lập, như BPP của `@Async` hay của method validation (`@Validated`), nhưng khi bean đã là proxy, chúng **thêm advisor vào proxy có sẵn** thay vì bọc thêm một lớp. Chỉ khi bean chưa là proxy, chúng mới tự tạo proxy.

**"Chi phí hiệu năng của proxy là bao nhiêu?"** Mỗi lời gọi tốn thêm vài lời gọi method và một object "lời gọi" cho chuỗi interceptor, cỡ vài chục tới vài trăm nano giây. Mức này không đáng kể so với một câu SQL tốn cỡ mili giây. Chi phí thật nằm ở **advice** (mở transaction, ghi log), không nằm ở proxy.

**"`@AfterThrowing` có nuốt được exception không?"** Không, nó chỉ quan sát, và exception vẫn lan ra ngoài. Muốn đổi hoặc nuốt exception thì phải dùng `@Around` với `try/catch` quanh `proceed()`.

### 6.6. Trả lời mẫu

**Bản 30 giây.** *"AOP tách các cross-cutting concern như transaction, log, security ra khỏi code nghiệp vụ: pointcut chọn method, advice là code chạy ở đó. Spring AOP hiện thực bằng proxy tạo lúc runtime, ở móc after-init của `BeanPostProcessor`. JDK proxy implement interface của bean, CGLIB sinh class con. Boot mặc định CGLIB để chỗ nào inject theo class cụ thể không bị gãy. Lời gọi vào proxy chạy qua chuỗi interceptor theo `@Order` rồi mới tới target, nên chỉ lời gọi đi từ ngoài vào qua proxy mới bị chặn."*

**Bản 2 phút.** *"Khi khởi động, auto-proxy creator ở bước after-init tìm mọi advisor có pointcut khớp với bean, gồm advisor từ các `@Aspect` và advisor có sẵn cho `@Transactional`, sắp theo `@Order`. Rồi Spring chọn loại proxy. Boot đặt `proxy-target-class=true` nên gần như luôn là CGLIB.*

*Lúc runtime, method override của proxy chuyển vào interceptor trung tâm, lấy target thật, lấy chuỗi interceptor cho method đó và gọi `proceed()`. Mỗi interceptor làm phần việc trước, gọi `proceed()` để đi tiếp, rồi làm phần việc sau. Interceptor cuối cùng gọi method trên target. Vì `@Order` nhỏ nằm ngoài, tôi luôn để retry ở ngoài transaction để mỗi lần thử là một transaction mới.*

*Giới hạn của cách này là CGLIB không chặn được method `final`, `private`, `static`, và cả hai loại proxy đều gọi một target riêng, nên lời gọi nội bộ trong class không đi qua proxy. Nếu cần chặn cả những chỗ đó thì phải dùng AspectJ weaving, nhưng cấu hình nặng hơn nhiều."*

▶ Chạy thử: `mvn -q -f 04-spring-core/examples/pom.xml test -Dtest=AopTimingTest` — aspect `@Around` đo thời gian qua `@Timed`, in tên class proxy, Boot dùng CGLIB kể cả khi có interface. Thêm `-Dtest=ProxyTypeTest`: JDK proxy tự viết bằng `Proxy.newProxyInstance`, `ProxyFactory` JDK vs CGLIB, CGLIB không chặn được method `final`.

📖 Bản full: [Phần 1](../04-spring-core/02-aop-proxy-transaction.md#phần-1-aop--khái-niệm-cốt-lõi), [Phần 2](../04-spring-core/02-aop-proxy-transaction.md#phần-2-viết-aspect-với-spring-aop), [Phần 3](../04-spring-core/02-aop-proxy-transaction.md#phần-3-jdk-dynamic-proxy-vs-cglib)

---

## 7. Self-invocation: vì sao gọi nội bộ thì annotation không chạy

**Interviewer muốn kiểm tra gì.** Đây là một trong những câu Spring **hay gặp nhất** ở vòng senior, và thường được hỏi dưới dạng đưa một đoạn code rồi hỏi "đoạn này có vấn đề gì?". Hiểu kỹ mục này là trả lời được cả một loạt câu: "vì sao `@Transactional` không chạy", "vì sao `@Async` không async", "vì sao `@Cacheable` không cache". Follow-up khó nhất là: "Boot dùng CGLIB, tức proxy là class con, vậy sao gọi qua `this` lại không vào method override?".

### 7.1. Bài toán cụ thể

Yêu cầu: import một danh sách đơn hàng, **mỗi đơn chạy trong một transaction riêng**, để đơn nào lỗi thì chỉ đơn đó bị rollback, các đơn khác vẫn được lưu.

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

Nhìn qua thì đúng. Nhưng chạy thật với ba đơn `VNM`, `BAD` (qty = 0) và `FPT`, `SelfInvocationTransactionTest` in ra: `self-invocation: DB có [BAD, FPT, VNM] (mong đợi [FPT, VNM]) -> lệnh BAD lọt vào DB!`. Đơn lỗi vẫn được lưu, và không có lỗi hay cảnh báo nào.

### 7.2. Bên trong hoạt động thế nào — đi từng bước

Nhớ lại mục 6: khi một bean có `@Transactional`, thứ Spring inject cho người khác dùng **không phải** object `OrderService` của bạn, mà là một **proxy** bọc bên ngoài nó. Trong bộ nhớ có hai object riêng biệt, và chỉ proxy mới biết mở, commit, rollback transaction. Object thật của bạn không biết gì về transaction cả.

**Cần nhớ:** self-invocation, proxy và target là hai object riêng, `this` = target, tách bean, `TransactionTemplate`.

```
   ┌──────────────────────────┐          ┌──────────────────────────┐
   │  Proxy (do Spring tạo)   │  ──────▶ │  OrderService (target)   │
   │  biết về @Transactional  │          │  object thật của bạn     │
   └──────────────────────────┘          └──────────────────────────┘
```

Giờ theo dõi lời gọi `orderService.importOrders(list)` từ controller, từng bước một:

| Bước | Đang ở đâu | Chuyện gì xảy ra |
|---|---|---|
| 1 | Controller | Biến `orderService` trỏ tới **proxy**. Lời gọi đi vào interceptor trung tâm của proxy (mục 6). |
| 2 | Proxy | Proxy lấy chuỗi interceptor cho `importOrders`. Method này không có `@Transactional`, nên chuỗi **rỗng**, và proxy gọi thẳng `importOrders` trên target bằng reflection. |
| 3 | Target, trong `importOrders` | Dòng `importOne(o)` thực chất là `this.importOne(o)`. Và `this` ở đây là **target**, không phải proxy. |
| 4 | Target, trong `importOne` | Đây là một lời gọi Java bình thường, nên không ai đọc annotation `@Transactional`, và không có transaction nào được mở. `save` chạy trong một transaction ngắn của riêng nó (implementation repository của Spring Data có `@Transactional` sẵn trên `save`), và transaction đó **commit ngay**. |
| 5 | Target, trong `importOne` | `qty <= 0` nên method ném exception. Nhưng đơn `BAD` đã được commit ở bước 4, nên không còn gì để rollback. |

Mấu chốt nằm ở bước 3. Khi đã vào bên trong target, mọi lời gọi qua `this` đều ở lại bên trong target, và proxy không hề biết chúng xảy ra:

```
Controller ──▶ Proxy.importOrders()  ──▶  target.importOrders()
                (chain rỗng,                      │
                 chuyển tiếp luôn)                └──▶ this.importOne()   (proxy không hề biết)
```

> 💡 **Hình dung đời thường**: proxy giống **lễ tân** của một công ty. Khách bên ngoài muốn gặp nhân viên thì phải qua lễ tân, lễ tân kiểm tra thẻ và ghi sổ (tức là chạy advice). Nhưng khi hai nhân viên *trong cùng phòng* nói chuyện với nhau, họ không đi ra ngoài qua lễ tân. Lễ tân không biết cuộc nói chuyện đó, nên không có kiểm tra, không có ghi sổ.

**"Nhưng CGLIB là class con, gọi `this` lẽ ra phải vào method override của proxy chứ?"** Đây là follow-up hay gặp nhất, và câu trả lời nằm ở dòng đầu tiên của interceptor trung tâm (đoạn mã ở mục 6): "lấy target". Proxy không gọi `super.importOrders()`. Nó lấy ra một object `OrderService` **riêng biệt**, chính là object mà container đã tạo ở mục 1 (bước 1 trong bảng trace của mục 1) và giao cho proxy giữ, rồi gọi method trên object đó. Code của bạn chạy bên trong target, nên `this` là target. Còn instance proxy (tạo bằng Objenesis, mọi field đều `null`) chỉ là một cái vỏ chuyển tiếp lời gọi, không chạy code nghiệp vụ nào. Kết quả vì vậy y hệt JDK proxy. Ngoại lệ duy nhất là `@Configuration` ở full mode (mục 5), nơi CGLIB nâng cấp chính class đó và không có target riêng.

> 📎 **Để tra mã nguồn (không cần thuộc):** dòng "lấy target" là `target = targetSource.getTarget()` trong `CglibAopProxy.DynamicAdvisedInterceptor.intercept`; nơi giữ target là `TargetSource` (bean singleton dùng `SingletonTargetSource`); gọi thẳng khi chuỗi rỗng là `AopUtils.invokeJoinpointUsingReflection`; repository mặc định của Spring Data JPA là `SimpleJpaRepository`.

### 7.3. Vì sao thiết kế như vậy — trade-off

**Vì sao proxy gọi một target riêng thay vì gọi `super`?** Có ba lý do thiết kế. Thứ nhất, cùng một cơ chế phải chạy được cho cả JDK proxy, mà JDK proxy chỉ implement interface, không có `super` nào để gọi. Thứ hai, như đã thấy ở mục 1, object gốc đã được tạo và khởi tạo đầy đủ **trước khi** proxy ra đời, nên proxy phải bọc lấy object có sẵn đó. Không có cách nào biến một object đã tồn tại thành instance của class con. Thứ ba, vì proxy chỉ giữ "nguồn lấy target" chứ không phải chính target, target có thể thay đổi theo thời gian: lấy từ pool, thay nóng, hoặc như scoped proxy ở mục 3, lấy target mới mỗi lần gọi. Cái giá chính của thiết kế này là self-invocation.

**Có 5 cách khắc phục self-invocation, xếp từ nên dùng nhất tới ít dùng nhất.** Cả năm cách đều chung một ý: làm sao cho lời gọi tới `importOne` đi **qua proxy**, hoặc bỏ hẳn sự phụ thuộc vào proxy. Trade-off của từng cách:

1. **Tách method sang một bean khác (nên dùng).** Lời gọi khi đó bắt buộc phải đi qua proxy của bean kia. Thiết kế cũng rõ ràng hơn: một class điều phối, một class xử lý từng đơn.
   ```java
   @Service @RequiredArgsConstructor
   public class OrderImportCoordinator {
       private final SingleOrderImporter importer;      // Spring inject PROXY vào đây
       public void importOrders(List<Order> orders) {
           for (Order o : orders) {
               try { importer.importOne(o); }            // đi qua proxy → REQUIRES_NEW có tác dụng
               catch (Exception e) { log.warn("Bỏ qua đơn {}", o.getId()); }
           }
       }
   }
   ```
2. **Dùng `TransactionTemplate`**, tức mở transaction bằng code thay vì bằng annotation. Cách này không phụ thuộc proxy, và ranh giới transaction hiện rõ ngay trong method.
   ```java
   TransactionTemplate tx = new TransactionTemplate(transactionManager);   // instance RIÊNG
   tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
   for (Order o : orders) {
       try { tx.executeWithoutResult(status -> importOne(o)); }
       catch (Exception e) { log.warn("Bỏ qua đơn {}", o.getId()); }
   }
   ```
   Lưu ý phải tạo một instance riêng như trên. Bean `TransactionTemplate` mà Boot cấu hình sẵn là singleton dùng chung, nên gọi `setPropagationBehavior` trên nó sẽ ảnh hưởng tới mọi chỗ khác đang dùng.
3. **Tự inject chính mình** qua `ObjectProvider<OrderService>`, rồi gọi `self.getObject().importOne(o)`. Thứ `getObject()` trả về là proxy, nên lời gọi đi qua proxy. Không inject thẳng `OrderService` vào chính nó được, vì đó là vòng lặp phụ thuộc và bị Boot cấm (mục 4); `@Lazy` cũng là một lựa chọn. Cách này chạy được, nhưng người đọc code sau dễ thấy khó hiểu.
   ```java
   @Service @RequiredArgsConstructor
   public class OrderService {
       private final ObjectProvider<OrderService> self;   // "cách lấy" bean, không phải bean → không thành vòng lặp
       public void importOrders(List<Order> orders) {
           for (Order o : orders) {
               try { self.getObject().importOne(o); }      // getObject() trả về PROXY → REQUIRES_NEW chạy
               catch (Exception e) { log.warn("Bỏ qua đơn {}", o.getId()); }
           }
       }
   }
   ```
4. **Dùng `AopContext.currentProxy()`**, sau khi bật `@EnableAspectJAutoProxy(exposeProxy = true)`. Method này trả về proxy đang xử lý lời gọi hiện tại (proxy cất nó vào một ThreadLocal khi `exposeProxy` bật). Code nghiệp vụ sẽ dính vào API của Spring AOP, nên ít dùng.
   ```java
   ((OrderService) AopContext.currentProxy()).importOne(o);   // ném IllegalStateException nếu chưa bật exposeProxy
   ```
5. **Dùng AspectJ weaving** (`@EnableTransactionManagement(mode = AdviceMode.ASPECTJ)` kèm agent hoặc compiler). Khi đó cả lời gọi nội bộ cũng chạy advice, nhưng cấu hình nặng, hiếm khi đáng.

**Mọi annotation chạy bằng proxy đều dính lỗi này**: `@Transactional`, `@Async`, `@Cacheable`, `@Retryable`, `@PreAuthorize`, `@CircuitBreaker` của Resilience4j, và aspect tự viết.

### 7.4. Khi chạy thật (production): lỗi hay gặp, triệu chứng, cách phát hiện, cách sửa

**Sự cố 1: dữ liệu "rác" lọt vào DB khi import.** Triệu chứng là bản ghi lỗi vẫn nằm trong DB, dù log báo "Bỏ qua đơn". Chẩn đoán theo từng bước:

1. Bật `logging.level.org.springframework.transaction.interceptor=TRACE` và `org.springframework.orm.jpa.JpaTransactionManager=DEBUG`.
2. Chạy lại và tìm dòng `Getting transaction for [...OrderService.importOne]`. Nếu **không có** dòng này, mà chỉ thấy `Creating new transaction with name [...SimpleJpaRepository.save]` cho mỗi đơn, thì đó là bằng chứng `importOne` không đi qua proxy.
3. Có thể xác nhận thêm bằng cách đặt breakpoint trong `importOne` và gọi `TransactionSynchronizationManager.isActualTransactionActive()`: kết quả là `false`.

Sửa bằng cách 1 hoặc cách 2 ở trên.

**Sự cố 2: bug bị "che đi" khi viết lại code.** Có một thí nghiệm gợi ý trong examples: trong bản lỗi, đổi thứ tự để kiểm tra `qty` **trước** rồi mới `save`. Test lại pass, với đúng 2 bản ghi. Nhưng bug vẫn còn nguyên (vẫn không có transaction), chỉ là không lộ ra nữa. Đây là lý do self-invocation hay lọt qua code review và test. Rule ArchUnit hoặc checklist review nên có mục "method `@Transactional` có bị gọi từ chính class của nó không".

**Sự cố 3: `@Async` "không async", `@Cacheable` không cache.** Triệu chứng là request chậm như chạy đồng bộ, hoặc cache hit rate bằng 0 trên metric. `AsyncSelfInvocationTest` cho thấy rõ sự khác biệt: gọi qua proxy thì in `caller = main, method chạy trên = task-1`, còn gọi nội bộ thì in `method chạy trên = main`. Cùng một gốc rễ, và cùng một cách sửa.

### 7.5. Chuỗi follow-up interviewer hay hỏi tiếp

**"Nếu `importOrders` cũng có `@Transactional` thì sao?"** Lời gọi vào `importOrders` đi qua proxy, nên mở transaction T1. Nhưng `importOne` vẫn được gọi nội bộ, không qua proxy, nên `REQUIRES_NEW` bị bỏ qua và mọi đơn đều chạy trong T1. Lúc này có hai khả năng. Nếu đơn `BAD` ném exception và bị `catch` trong vòng lặp, T1 không thấy exception nào nên **commit cả ba đơn**. Nếu không catch, T1 rollback **cả ba**. Không trường hợp nào đúng yêu cầu "mỗi đơn một transaction".

**"Vì sao không đánh dấu `importOne` là `private` cho gọn?"** `private` còn tệ hơn. Bean khác không gọi được method private, nên cách sửa "tách sang bean khác" không áp dụng được, và proxy cũng không override được method private.

**"Spring có cảnh báo self-invocation không?"** Không. Ở runtime không có cách nào phát hiện, vì lời gọi không hề đi qua Spring. IntelliJ Ultimate có inspection cảnh báo việc gọi method `@Transactional` từ cùng class.

**"Vì sao không dùng `AopContext.currentProxy()` cho nhanh?"** Vì phải bật `exposeProxy`, khiến mỗi lời gọi qua proxy đều ghi vào một ThreadLocal. Code nghiệp vụ phụ thuộc vào API của Spring AOP. Và nó chỉ chạy khi chính method hiện tại được gọi qua proxy. Tách bean rõ ràng hơn và dễ test hơn.

**"`TransactionTemplate` có nhược điểm gì so với `@Transactional`?"** Code dài hơn và trộn hạ tầng vào nghiệp vụ. Bù lại, ranh giới transaction tường minh, không có bẫy proxy, và bạn kiểm soát được kết quả (ví dụ gọi `status.setRollbackOnly()`). Nó hợp với batch, hoặc khi cần nhiều transaction nhỏ trong cùng một method.

### 7.6. Trả lời mẫu

**Bản 30 giây.** *"`@Transactional` chạy được là nhờ proxy bọc ngoài bean. Khi method A gọi method B trong cùng class, lời gọi đi qua `this`, tức object thật, không qua proxy, nên interceptor transaction không chạy. Điều này đúng cả với CGLIB, vì proxy gọi method trên một target riêng chứ không gọi `super`. Cách tốt nhất là tách B sang một bean khác, hoặc dùng `TransactionTemplate`. Lỗi này cũng xảy ra với `@Async`, `@Cacheable`, `@PreAuthorize`."*

**Bản 2 phút.** *"Lấy ví dụ `importOrders` gọi `importOne` có `REQUIRES_NEW` trong cùng class. Controller gọi `importOrders` qua proxy. Vì `importOrders` không có advice, proxy gọi thẳng `target.importOrders()`. Bên trong target, `importOne(o)` là `this.importOne(o)`, mà `this` là target, nên không có transaction. Mỗi `save` commit ngay trong transaction riêng của repository, và đơn lỗi vẫn nằm trong DB vì exception được ném sau `save`.*

*Câu hỏi hay gặp là CGLIB là class con thì sao. Proxy của Spring không gọi `super`, nó giữ một object target riêng và gọi method trên target đó. Lý do là target đã được tạo và khởi tạo xong trước khi proxy ra đời, và cùng cơ chế đó phải chạy được cho JDK proxy.*

*Tôi sửa bằng cách tách `SingleOrderImporter` thành một bean riêng. Nếu muốn ranh giới transaction tường minh thì dùng một `TransactionTemplate` riêng với `REQUIRES_NEW`. Để phát hiện lỗi này, tôi bật log TRACE của `TransactionInterceptor` và kiểm tra có dòng 'Getting transaction for' của method đó không."*

▶ Chạy thử: `mvn -q -f 04-spring-core/examples/pom.xml test -Dtest=SelfInvocationTransactionTest` — đúng ví dụ `importOrders/importOne`: bản lỗi lưu cả đơn hỏng (3 bản ghi), hai cách sửa chỉ lưu 2. Thêm: `-Dtest=AsyncSelfInvocationTest` cho thấy `@Async` gọi nội bộ chạy đồng bộ trên thread caller.

📖 Bản full: [Phần 4](../04-spring-core/02-aop-proxy-transaction.md#phần-4-self-invocation-problem)

---

## 8. Transactional bên trong: interceptor, ThreadLocal và connection

**Interviewer muốn kiểm tra gì.** "`@Transactional` hoạt động thế nào?" Mức dùng được là "Spring mở transaction, lỗi thì rollback". Mức hiểu cơ chế là nói được đường đi: proxy → `TransactionInterceptor` → `PlatformTransactionManager`, và connection được gắn vào một **ThreadLocal** nên các repository tự động dùng chung. Mức production là biết hệ quả của ThreadLocal (transaction không sang được thread khác), biết transaction giữ connection bao lâu, và biết nên đặt `@Transactional` ở tầng nào.

### 8.1. Bài toán cụ thể

Muốn `orderRepo.save()` và `stockRepo.decrease()` nằm trong cùng một transaction thì cả hai phải chạy trên **cùng một `Connection`**, vì transaction ở DB gắn với connection. Viết tay bằng JDBC, bạn phải làm như sau:

```java
Connection conn = dataSource.getConnection();
conn.setAutoCommit(false);
try {
    orderRepo.save(order, conn);                    // phải truyền conn
    stockRepo.decrease(order.productId(), conn);    // ...và truyền tiếp, kể cả sang repository lồng nhau
    conn.commit();
} catch (Exception e) { conn.rollback(); throw e; }
finally { conn.close(); }
```

Có hai vấn đề. Đoạn mở, commit, rollback, đóng bị lặp lại ở khắp nơi. Và `conn` phải được truyền qua tham số xuyên qua mọi tầng, kể cả sang những repository gọi lồng nhau. `@Transactional` giải cả hai. Phần mở và đóng transaction nằm trong một interceptor dùng chung (nhờ proxy, mục 6). Còn connection được cất vào một chỗ gắn với **thread hiện tại**, nên repository nào chạy trên thread đó cũng tự lấy ra được, không cần ai truyền.

> 💡 **Hình dung đời thường**: mỗi nhân viên ngân hàng (thread) có một ngăn kéo riêng (ThreadLocal). Khi bắt đầu phục vụ một khách (transaction), nhân viên bỏ một cuốn sổ giao dịch (connection) vào ngăn kéo của mình. Mọi thao tác sau đó (repository) cứ mở ngăn kéo của chính nhân viên đó là có đúng cuốn sổ, không cần ai đưa tận tay.

### 8.2. Bên trong hoạt động thế nào — đi từng bước

Ta sẽ đi theo lời gọi `orderService.placeOrder(order)` qua ba lớp: interceptor quyết định khi nào mở, commit, rollback; transaction manager lấy connection và cất nó đi; và một lớp ThreadLocal làm chỗ cất.

**Cần nhớ:** declarative vs programmatic, các thuộc tính của `@Transactional`, `TransactionInterceptor`, `PlatformTransactionManager` (`DataSourceTransactionManager` / `JpaTransactionManager`), ThreadLocal, `setAutoCommit(false)`.

**Spring có 2 cách quản lý transaction, và cả hai cuối cùng đều gọi cùng một transaction manager.** Interviewer hay mở đầu bằng câu "Spring quản lý transaction bằng những cách nào?":

1. **Declarative (khai báo)**: đặt `@Transactional` lên method hoặc class, Spring mở và đóng transaction qua proxy. Đây là cách dùng trong 95% code, và là chủ đề chính của mục này.
   ```java
   @Transactional
   public void placeOrder(Order o) { orderRepo.save(o); stockRepo.decrease(o.productId()); }
   ```
2. **Programmatic (viết bằng code)**: bạn tự mở transaction trong thân method. Có hai mức. Mức thường dùng là `TransactionTemplate`, nhận một lambda và tự commit hoặc rollback quanh nó. Mức thấp nhất là gọi thẳng `PlatformTransactionManager`.
   ```java
   // 2a. TransactionTemplate: commit nếu lambda chạy xong, rollback nếu lambda ném RuntimeException
   transactionTemplate.executeWithoutResult(status -> { orderRepo.save(o); stockRepo.decrease(o.productId()); });

   // 2b. PlatformTransactionManager trực tiếp: tự viết try/commit/rollback
   TransactionStatus status = txManager.getTransaction(new DefaultTransactionDefinition());
   try { orderRepo.save(o); txManager.commit(status); }
   catch (RuntimeException e) { txManager.rollback(status); throw e; }
   ```

Cách 2b chính là thứ mà proxy của cách 1 làm hộ bạn, như ta sẽ thấy ở lớp 1 bên dưới. Khi nào nên dùng cách 2 thay cho cách 1 được bàn ở mục 7 (tránh self-invocation) và Q8 cuối file.

**`@Transactional` có 6 nhóm thuộc tính.** Đây là những gì bạn có thể cấu hình, cùng giá trị mặc định của từng cái:

| Thuộc tính | Mặc định | Ý nghĩa | Mục giải thích |
|---|---|---|---|
| `propagation` | `REQUIRED` | Làm gì khi đã có hoặc chưa có transaction | 10 |
| `isolation` | `DEFAULT` (dùng mức của DB) | Thấy thay đổi của transaction song song tới đâu | 12 |
| `readOnly` | `false` | Gợi ý tối ưu cho transaction chỉ đọc | 8.5 |
| `timeout` (giây) | `-1` (dùng timeout của hệ thống bên dưới) | Hạn chót của transaction | 9.3 |
| `rollbackFor` / `noRollbackFor` (và bản `...ClassName`) | rỗng (chỉ rollback với `RuntimeException`, `Error`) | Exception nào thì rollback | 9 |
| `transactionManager` (alias `value`), `label` | rỗng (dùng manager mặc định) | Chọn transaction manager khi có nhiều DataSource | 8.4 |

```java
@Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED,
               readOnly = false, timeout = 5, rollbackFor = Exception.class,
               transactionManager = "reportTxManager")
public void exportReport() { ... }
```

Annotation đặt được ở cả class lẫn method. Đặt ở class thì áp cho mọi method của class; method có annotation riêng thì annotation của method **thay thế hoàn toàn** annotation của class cho method đó.

**Lớp 1: interceptor bao quanh method.** Controller gọi `orderService.placeOrder(order)`. Proxy chạy chuỗi interceptor như ở mục 6, tới `TransactionInterceptor`, và interceptor này gọi vào phần lõi xử lý transaction. Cấu trúc của nó là một khối `try/catch/finally` quen thuộc, chỉ khác là bao quanh lời gọi tới method của bạn:

```java
// TransactionAspectSupport.invokeWithinTransaction — Spring 6.2 (rút gọn, nhánh PlatformTransactionManager)
TransactionAttributeSource tas = getTransactionAttributeSource();
final TransactionAttribute txAttr = (tas != null ? tas.getTransactionAttribute(method, targetClass) : null); // đọc @Transactional (có cache)
final TransactionManager tm = determineTransactionManager(txAttr, targetClass);
...
TransactionInfo txInfo = createTransactionIfNecessary(ptm, txAttr, joinpointIdentification); // → tm.getTransaction()
Object retVal;
try {
    // This is an around advice: Invoke the next interceptor in the chain.
    retVal = invocation.proceedWithInvocation();      // chạy method của bạn
}
catch (Throwable ex) {
    // target invocation exception
    completeTransactionAfterThrowing(txInfo, ex);     // rollback hay commit tùy rollback rule (mục 9)
    throw ex;                                         // exception LUÔN được ném lại cho caller
}
finally {
    cleanupTransactionInfo(txInfo);
}
commitTransactionAfterReturning(txInfo);              // → tm.commit(status)
return retVal;
```

Đọc đoạn này theo trình tự:

- **Ba dòng đầu là chuẩn bị.** Spring đọc thuộc tính của `@Transactional` trên method (propagation, isolation, readOnly, rollback rule...), kết quả được cache theo method nên chỉ đọc một lần. Rồi nó xác định dùng transaction manager nào.
- **Dòng tạo transaction** gọi `tm.getTransaction()` để mở transaction, hoặc tham gia transaction đang có (mục 10).
- **Khối `try`** chạy method của bạn (đi tiếp vào chuỗi interceptor).
- **Nếu method ném exception**, khối `catch` **không** luôn luôn rollback, mà quyết định rollback hay commit tùy theo loại exception (mục 9). Sau đó exception luôn được ném lại cho caller.
- **Nếu method trả về bình thường**, transaction được commit.

> 📎 **Để tra mã nguồn (không cần thuộc):** phần lõi là `TransactionAspectSupport.invokeWithinTransaction`; bốn bước trên lần lượt là `createTransactionIfNecessary`, `proceedWithInvocation`, `completeTransactionAfterThrowing`, `commitTransactionAfterReturning`.

**Lớp 2: transaction manager lấy connection và cất vào thread.** Bên trong `tm.getTransaction()`, với `DataSourceTransactionManager` (dùng cho JDBC thuần), bước "bắt đầu transaction" làm ba việc: mượn một connection từ pool, tắt auto-commit, và gắn connection đó vào thread hiện tại:

```java
// DataSourceTransactionManager.doBegin — Spring 6.2 (rút gọn)
Connection newCon = obtainDataSource().getConnection();               // lấy từ HikariCP
txObject.setConnectionHolder(new ConnectionHolder(newCon), true);
...
if (con.getAutoCommit()) {
    txObject.setMustRestoreAutoCommit(true);                           // nhớ để bật lại khi trả connection
    con.setAutoCommit(false);                                          // từ giờ SQL không tự commit
}
...
// Bind the connection holder to the thread.
TransactionSynchronizationManager.bindResource(obtainDataSource(), txObject.getConnectionHolder());
```

Dòng `setAutoCommit(false)` là thứ biến một chuỗi câu SQL rời rạc thành một transaction: từ giờ mỗi câu SQL không tự commit nữa, mà chờ lệnh `commit()` hoặc `rollback()` cuối cùng. Dòng ngay trên nó ghi nhớ để bật lại auto-commit trước khi trả connection về pool, tránh để người mượn sau nhận một connection ở trạng thái lạ. Dòng cuối là quan trọng nhất: nó cất connection vào chỗ gắn với thread.

> 📎 **Để tra mã nguồn (không cần thuộc):** bước "bắt đầu transaction" là `DataSourceTransactionManager.doBegin`; ghi nhớ khôi phục auto-commit là `setMustRestoreAutoCommit(true)`; gắn vào thread là `TransactionSynchronizationManager.bindResource`.

**Lớp 3: chỗ cất là vài biến ThreadLocal.** Class giữ chỗ cất này tên là `TransactionSynchronizationManager`. Nghe có vẻ phức tạp, nhưng thực chất nó chỉ là một nhóm biến **ThreadLocal**. ThreadLocal là một loại biến mà mỗi thread có một bản giá trị riêng: thread A ghi vào thì thread B không thấy. Đây là phần khai báo nguyên văn:

```java
// TransactionSynchronizationManager — Spring 6.2 (nguyên văn khai báo, bỏ comment)
private static final ThreadLocal<Map<Object, Object>> resources = new NamedThreadLocal<>("Transactional resources");          // DataSource → connection
private static final ThreadLocal<Set<TransactionSynchronization>> synchronizations = new NamedThreadLocal<>("Transaction synchronizations"); // callback afterCommit...
private static final ThreadLocal<String> currentTransactionName = new NamedThreadLocal<>("Current transaction name");
private static final ThreadLocal<Boolean> currentTransactionReadOnly = new NamedThreadLocal<>("Current transaction read-only status");
private static final ThreadLocal<Integer> currentTransactionIsolationLevel = new NamedThreadLocal<>("Current transaction isolation level");
private static final ThreadLocal<Boolean> actualTransactionActive = new NamedThreadLocal<>("Actual transaction active");
```

Biến quan trọng nhất là dòng đầu — gọi nó là **map tài nguyên** của thread. Đó là một map có key là `DataSource` (hoặc `EntityManagerFactory` nếu dùng JPA), và value là một "holder" chứa connection hoặc `EntityManager`. Các biến còn lại ghi thông tin về transaction hiện tại: danh sách callback (như `afterCommit`), tên, có read-only không, isolation level nào, có đang thật sự mở transaction không.

**Repository tìm thấy connection bằng cách nào?** `JdbcTemplate` không gọi thẳng `dataSource.getConnection()`, mà đi qua một hàm tiện ích của Spring. Hàm này tra map tài nguyên của thread trước. Nếu thread hiện tại đã có connection gắn với `ds` thì dùng luôn connection đó. Nếu không có mới mượn một connection mới từ pool. Đó là toàn bộ "phép màu" giúp bạn không phải truyền `conn` qua tham số.

> 📎 **Để tra mã nguồn (không cần thuộc):** map tài nguyên là field `TransactionSynchronizationManager.resources`; danh sách callback là `synchronizations`; hàm tiện ích là `DataSourceUtils.getConnection(ds)`.

**Trace `placeOrder` trên thread `http-nio-8080-exec-1`.** Bảng dưới theo dõi nội dung map tài nguyên của thread đó qua từng bước:

| Bước | Ai | Map tài nguyên của thread exec-1 | Connection |
|---|---|---|---|
| 1 | `TransactionInterceptor` đọc thuộc tính `@Transactional` của `placeOrder` (propagation REQUIRED, isolation DEFAULT, readOnly false...), kết quả được cache theo method | trống | |
| 2 | `tm.getTransaction()`: chưa có transaction → lấy C1 từ pool, `setAutoCommit(false)`, gắn C1 vào thread | `{ds → C1}` | C1 mượn từ pool |
| 3 | `proceed()` → `target.placeOrder()` → `orderRepo.save()` | `{ds → C1}` | INSERT trên C1, chưa commit |
| 4 | `stockRepo.decrease()` | `{ds → C1}` | UPDATE trên C1 |
| 5a | Method trả về → `commit(status)` → `C1.commit()` | | |
| 5b | Hoặc ném `RuntimeException` → `rollback(status)` → `C1.rollback()`, rồi ném lại exception | | |
| 6 | Dọn dẹp: gỡ C1 khỏi thread, khôi phục `autoCommit = true`, `C1.close()` (trả về pool) | trống | C1 về pool |

Ở bước 3 và 4, hai repository khác nhau cùng tìm thấy C1 trong ngăn kéo của thread, nên INSERT và UPDATE nằm chung một transaction. Lưu ý ở bước 6, `C1.close()` không đóng connection thật mà chỉ trả nó về pool HikariCP.

**Với JPA thì sao?** Khi có `spring-boot-starter-data-jpa`, transaction manager mặc định là `JpaTransactionManager`. Ở bước 2, nó mở một `EntityManager` và cất **hai** thứ vào map tài nguyên: `EntityManager` với key là `EntityManagerFactory`, và connection bên dưới với key là `DataSource`. Log thật in ra dòng `Exposing JPA transaction as JDBC [...]` cho việc thứ hai. Nhờ cất cả hai, `JdbcTemplate` và Spring Data JPA dùng trong cùng một method sẽ chạy chung một transaction.

### 8.3. Vì sao thiết kế như vậy — trade-off

**Vì sao dùng ThreadLocal mà không truyền context một cách tường minh?** Để code nghiệp vụ và repository không phải biết gì về transaction, và để các thư viện bên thứ ba (Hibernate, JdbcTemplate, MyBatis) tham gia được mà không phải đổi API. Cái giá là transaction **gắn chặt với thread**. Code chạy trên thread khác (`@Async`, `CompletableFuture.runAsync`, `parallelStream`) sẽ mở "ngăn kéo" của thread đó và không thấy gì cả (mục 13). Với code reactive, nơi một request có thể nhảy qua nhiều thread, Spring không dùng ThreadLocal mà dùng `Context` của Reactor cùng `ReactiveTransactionManager`.

**Vì sao cần lớp trừu tượng `PlatformTransactionManager`?** Để cùng một `@Transactional` chạy được với nhiều công nghệ: JDBC (`DataSourceTransactionManager` hoặc `JdbcTransactionManager`), JPA (`JpaTransactionManager`), hay JTA (`JtaTransactionManager`, cho transaction phân tán XA). Đổi công nghệ lưu trữ không phải đổi code nghiệp vụ. Boot tự cấu hình transaction manager phù hợp và tự bật quản lý transaction qua auto-configuration, nên bạn không cần `@EnableTransactionManagement`.

**Vì sao đặt `@Transactional` ở tầng service?** Vì service là ranh giới của một use case. "Đặt lệnh" gồm nhiều lần gọi repository, và chúng phải cùng thành công hoặc cùng thất bại. Đặt ở repository thì mỗi lần gọi là một transaction riêng, mất tính nguyên tử. Đặt ở controller thì transaction kéo dài cả lúc validate input và serialize response, giữ connection lâu hơn cần thiết.

> 💡 **Liên hệ .NET**: `TransactionScope` cũng là một "ambient transaction" lưu theo luồng thực thi, giống ThreadLocal ở đây. Khác biệt lớn là `TransactionScope` chỉ commit khi bạn gọi `scope.Complete()`, còn Spring **commit mặc định** khi không có exception thuộc loại rollback lan ra. Còn `SaveChanges()` của EF Core tự gói một transaction riêng, giống `save()` của repository Spring Data có `@Transactional` riêng.

### 8.4. Khi chạy thật (production): lỗi hay gặp, triệu chứng, cách phát hiện, cách sửa

**Sự cố 1: pool cạn vì transaction giữ connection quá lâu.** Triệu chứng là lỗi `SQLTransientConnectionException: HikariPool-1 - Connection is not available, request timed out after 30000ms`, metric `hikaricp_connections_active` chạm mức tối đa, `hikaricp_connections_pending` tăng dần, trong khi DB lại đang rảnh. Để chẩn đoán, lấy thread dump bằng `jcmd <pid> Thread.print`. Bạn sẽ thấy nhiều thread đứng chờ ở `HikariPool.getConnection`, và vài thread khác đang ở trong method `@Transactional` mà lại gọi HTTP (đứng ở `SocketInputStream.read`). Những thread này giữ connection trong lúc chờ mạng. Bật thêm `spring.datasource.hikari.leak-detection-threshold=5000` để Hikari log stack trace của nơi giữ connection quá 5 giây. Cách sửa là đưa I/O chậm ra ngoài transaction (mục 13).

**Sự cố 2: dùng nhầm annotation.** IDE tự import `jakarta.transaction.Transactional` thay vì annotation của Spring. Spring vẫn hiểu annotation này, nhưng nó không có `readOnly`, `isolation`, `timeout`, và các thuộc tính rollback có tên khác (`rollbackOn`, `dontRollbackOn`). Kết quả là ai đó tìm mãi không thấy `readOnly`. Quy ước nên đặt ra: chỉ dùng `org.springframework.transaction.annotation.Transactional`, và có thể chặn bằng ArchUnit.

**Sự cố 3: có hai DataSource, transaction mở nhầm chỗ.** Ứng dụng có `primaryTxManager` cho DB chính và `reportTxManager` cho DB báo cáo. `@Transactional` không chỉ định manager nào nên dùng manager `@Primary`, trong khi repository lại thuộc DataSource báo cáo. Kết quả: transaction được mở trên DB chính, còn SQL chạy trên DB báo cáo ở chế độ auto-commit, và rollback không có tác dụng gì. Sửa bằng `@Transactional("reportTxManager")`, hoặc tự định nghĩa một annotation `@ReportTx` có meta-annotation chỉ định manager.

### 8.5. Chuỗi follow-up interviewer hay hỏi tiếp

**"Thuộc tính `@Transactional` có được đọc lại mỗi lần gọi không?"** Không. Spring cache kết quả theo cặp (method, target class). Nếu cả method và class đều có annotation thì annotation trên method thắng.

**"Repository của Spring Data có transaction riêng không?"** Có. Implementation mặc định của repository Spring Data JPA có `@Transactional(readOnly = true)` ở cấp class, và `@Transactional` trên các method ghi (`save`, `delete`...). Vì vậy gọi `repo.save()` khi không có transaction bên ngoài vẫn chạy trong một transaction ngắn của chính nó. Còn nếu có transaction bên ngoài thì nó tham gia vào (propagation REQUIRED).

**"`readOnly = true` thật sự làm gì?"** Với Hibernate, Spring chuyển session sang `FlushMode.MANUAL` và đặt chế độ read-only mặc định cho session. Nghĩa là Hibernate không flush, và không giữ bản chụp (snapshot) của entity để so sánh thay đổi khi dirty checking, nên tiết kiệm bộ nhớ và CPU khi đọc nhiều entity. Spring cũng có thể gọi `Connection.setReadOnly(true)` để driver và DB tối ưu. Ngoài ra, cờ này có thể dùng để định tuyến truy vấn sang read replica, qua một `AbstractRoutingDataSource` đọc `TransactionSynchronizationManager.isCurrentTransactionReadOnly()`. Lưu ý đây chỉ là **gợi ý để tối ưu**, không phải cơ chế bảo mật chặn ghi.

**"Muốn chạy code sau khi commit thì làm sao?"** Dùng `@TransactionalEventListener(phase = AFTER_COMMIT)`, hoặc đăng ký callback bằng `TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() { public void afterCommit() {...} })`. Callback này được cất chính trong ThreadLocal "danh sách callback" đã thấy ở trên.

**"`@Transactional` lấy connection vào lúc nào?"** Với `DataSourceTransactionManager`, connection được lấy ngay khi bắt đầu transaction, trước khi method chạy dòng đầu tiên. Với JPA/Hibernate cũng vậy theo mặc định: `EntityTransaction.begin()` phải gọi `setAutoCommit(false)` trên connection, nên connection bị lấy ngay đầu transaction. Hibernate chỉ hoãn được việc này nếu bạn cấu hình `hibernate.connection.provider_disables_autocommit=true` và pool đã đặt sẵn `auto-commit=false`. Hệ quả thực tế: một method `@Transactional` mà dòng đầu gọi HTTP mất 2 giây thì connection đã bị giữ suốt 2 giây đó.

### 8.6. Trả lời mẫu

**Bản 30 giây.** *"`@Transactional` được hiện thực bằng proxy. Proxy chuyển lời gọi cho `TransactionInterceptor`. Interceptor đọc thuộc tính transaction, chọn `PlatformTransactionManager`, gọi `getTransaction` để lấy connection, tắt auto-commit và gắn connection vào một ThreadLocal. Repository lấy connection từ đó nên tự động chung transaction. Method thành công thì commit, ném RuntimeException hoặc Error thì rollback, và exception luôn được ném lại."*

**Bản 2 phút.** *"Lõi của `TransactionInterceptor` là một khối try/catch quanh method của bạn. Nó lấy thuộc tính transaction đã cache, xác định transaction manager, mở hoặc tham gia transaction, rồi chạy method trong khối `try`. Nếu có exception thì nó quyết định rollback hay commit theo rollback rule rồi ném lại; nếu thành công thì commit. (Nói được tên method lõi `invokeWithinTransaction` thì là điểm cộng.)*

*Với JDBC, transaction manager lấy connection từ Hikari, gọi `setAutoCommit(false)` rồi gắn connection vào ThreadLocal của `TransactionSynchronizationManager`, key là `DataSource`. `JdbcTemplate` lấy connection qua một hàm tiện ích tra ThreadLocal đó trước, nên mọi câu SQL trên cùng thread dùng chung connection mà không ai phải truyền tham số. Với JPA thì nó gắn cả `EntityManager` lẫn connection.*

*Thiết kế này cho phép code nghiệp vụ không biết gì về transaction, nhưng cái giá là transaction gắn với thread: `@Async` hay `CompletableFuture` không chung transaction. Tôi đặt `@Transactional` ở tầng service, dùng đúng annotation của Spring, và giữ transaction ngắn, vì connection bị giữ từ đầu tới cuối method."*

📖 Bản full: [Phần 5](../04-spring-core/02-aop-proxy-transaction.md#phần-5-transactional-hoạt-động-thế-nào), [Phần 11](../04-spring-core/02-aop-proxy-transaction.md#phần-11-programmatic-transaction-transactiontemplate-platformtransactionmanager)

---

## 9. Rollback rules: exception nào thì rollback

**Interviewer muốn kiểm tra gì.** "`@Transactional` mặc định rollback với exception nào?" Nhiều người trả lời "mọi exception" và trượt. Interviewer muốn nghe ba ý: chỉ unchecked exception và `Error` mới rollback, còn checked exception thì **commit**; exception bị nuốt trong method thì cũng commit; và Spring chọn rule nào khi có nhiều `rollbackFor`/`noRollbackFor` cùng khớp.

### 9.1. Bài toán cụ thể

Xét một method đặt lệnh, ném một checked exception khi không đủ số dư:

```java
public class InsufficientBalanceException extends Exception { ... }     // checked

@Transactional
public void placeOrder(Order o) throws InsufficientBalanceException {
    repo.save(o);                                    // INSERT lệnh
    if (balance(o.account()) < o.amount())
        throw new InsufficientBalanceException();    // tưởng sẽ rollback...
}
```

`RollbackRuleTest` cho kết quả thật: `checked exception: còn 1 bản ghi -> đã COMMIT dù có lỗi`. Lệnh không đủ tiền vẫn nằm trong DB. Tệ hơn, caller lại nhận được exception "không đủ số dư", nên tin rằng không có gì được lưu.

### 9.2. Bên trong hoạt động thế nào — đi từng bước

**Ai quyết định rollback hay commit?**

**Cần nhớ:** mặc định chỉ rollback với `RuntimeException` và `Error`, `rollbackFor` / `noRollbackFor`, rule gần nhất trong cây kế thừa thắng, `setRollbackOnly()`.

**Có 5 quy tắc quyết định một method `@Transactional` kết thúc bằng commit hay rollback.** Thuộc năm quy tắc này là trả lời được gần như mọi câu hỏi về rollback; phần mã nguồn phía sau chỉ giải thích vì sao chúng đúng:

1. **Method ném `RuntimeException` (unchecked) hoặc `Error` → rollback.**
   ```java
   @Transactional void a() { repo.save(x); throw new IllegalStateException(); }   // rollback
   ```
2. **Method ném checked exception (kế thừa `Exception` nhưng không kế thừa `RuntimeException`) → commit**, dù exception vẫn bay ra cho caller. Đây là quy tắc làm nhiều người bất ngờ nhất.
   ```java
   @Transactional void b() throws IOException { repo.save(x); throw new IOException(); }   // COMMIT
   ```
3. **`rollbackFor` / `noRollbackFor` đổi quy tắc mặc định**, và khi nhiều rule cùng khớp thì rule có class **gần với exception nhất** trong cây kế thừa thắng.
   ```java
   @Transactional(rollbackFor = Exception.class)   // giờ IOException cũng rollback
   ```
4. **Exception bị `catch` bên trong method và không ném lại → commit**, vì interceptor chỉ thấy exception lan ra khỏi method.
   ```java
   @Transactional void c() { try { repo.save(x); risky(); } catch (Exception e) { log.error("", e); } }   // COMMIT
   ```
5. **Transaction đã bị đánh dấu rollback-only → rollback**, dù method kết thúc bình thường. Bạn tự đánh dấu bằng `setRollbackOnly()`, hoặc một method bên trong đã đánh dấu hộ (mục 11).
   ```java
   catch (Exception e) { TransactionAspectSupport.currentTransactionStatus().setRollbackOnly(); }   // nuốt lỗi nhưng vẫn rollback
   ```

Giờ ta xem mã nguồn để thấy năm quy tắc này đến từ đâu.

Ở mục 8 ta đã thấy khối `catch` trong lõi của `TransactionInterceptor`. Khối đó gọi một method ra quyết định, và method này **không** mặc định rollback:

```java
// TransactionAspectSupport.completeTransactionAfterThrowing — Spring 6.2 (rút gọn)
if (txInfo.transactionAttribute != null && txInfo.transactionAttribute.rollbackOn(ex)) {
    txInfo.getTransactionManager().rollback(txInfo.getTransactionStatus());   // exception khớp rule: rollback
}
else {
    // We don't roll back on this exception.
    // Will still roll back if TransactionStatus.isRollbackOnly() is true.
    txInfo.getTransactionManager().commit(txInfo.getTransactionStatus());     // không khớp: vẫn COMMIT
}
```

Chỉ có hai nhánh. Nếu phép kiểm tra "exception này có phải loại cần rollback không" trả `true` thì rollback. Nếu không thì **commit**, dù method vừa ném exception. Comment gốc của Spring cũng nhắc một ngoại lệ: nếu transaction đã bị đánh dấu rollback-only từ trước thì commit vẫn sẽ thành rollback (mục 11 xoay quanh đúng chuyện này). Vậy câu hỏi chuyển thành: phép kiểm tra đó trả `true` khi nào?

**Khi không khai báo gì**, phép kiểm tra mặc định chỉ có một dòng:

```java
// DefaultTransactionAttribute.rollbackOn — Spring 6.2 (nguyên văn)
public boolean rollbackOn(Throwable ex) {
    return (ex instanceof RuntimeException || ex instanceof Error);
}
```

Chỉ `RuntimeException` (unchecked exception) và `Error` mới rollback. `InsufficientBalanceException` kế thừa `Exception`, là checked exception, nên rơi vào nhánh commit. Đó là toàn bộ lời giải thích cho bài toán 9.1.

**Khi có `rollbackFor`/`noRollbackFor`**, Spring dùng một phiên bản phép kiểm tra biết đọc danh sách rule. Một exception có thể khớp nhiều rule cùng lúc, ví dụ `InsufficientBalanceException` khớp cả rule `Exception` lẫn rule của chính nó. Spring chọn rule **gần nhất** trong cây kế thừa, tức rule có class gần với class của exception nhất:

```java
// RuleBasedTransactionAttribute.rollbackOn — Spring 6.2 (nguyên văn phần lõi)
for (RollbackRuleAttribute rule : this.rollbackRules) {
    int depth = rule.getDepth(ex);                   // số bậc từ class của ex lên tới class trong rule; -1 nếu không khớp
    if (depth >= 0 && depth < deepest) { deepest = depth; winner = rule; }
}
// User superclass behavior (rollback on unchecked) if no rule matches.
if (winner == null) return super.rollbackOn(ex);
return !(winner instanceof NoRollbackRuleAttribute);
```

Đọc đoạn này:

- **Vòng lặp tính "độ sâu" (depth)** của từng rule, tức phải đi lên bao nhiêu bậc kế thừa từ class của exception mới gặp class trong rule. Depth 0 là chính class đó, depth 1 là class cha trực tiếp, và -1 là không khớp. Rule có depth nhỏ nhất thắng.
- **Không rule nào khớp** thì quay về hành vi mặc định ở trên (chỉ rollback với unchecked và `Error`).
- **Có rule thắng** thì rollback, trừ khi rule thắng là một rule `noRollbackFor`.

> 📎 **Để tra mã nguồn (không cần thuộc):** method ra quyết định là `TransactionAspectSupport.completeTransactionAfterThrowing`; phép kiểm tra là `TransactionAttribute.rollbackOn(ex)` — bản mặc định ở `DefaultTransactionAttribute`, bản đọc rule ở `RuleBasedTransactionAttribute`.

**Đi qua với `@Transactional(rollbackFor = Exception.class, noRollbackFor = InsufficientBalanceException.class)`:**

| Exception ném ra | Depth của rule `rollbackFor=Exception` | Depth của rule `noRollbackFor=InsufficientBalance` | Winner | Kết quả |
|---|---|---|---|---|
| `InsufficientBalanceException` | 1 (InsufficientBalance → Exception) | 0 (chính nó) | noRollback | **Commit** |
| `IOException` | 1 | -1 | rollbackFor | **Rollback** |
| `IllegalStateException` | 2 (→ RuntimeException → Exception) | -1 | rollbackFor | **Rollback** |
| Không có rule nào (chỉ `@Transactional`), ném `IOException` | | | null → mặc định | **Commit** (checked) |

**Bẫy thứ hai: nuốt exception.** Interceptor chỉ thấy được exception **lan ra khỏi method**. Nếu bạn viết `try { save(a); risky(); } catch (Exception e) { log.error(...); }` mà không ném lại, thì với interceptor, method đã chạy thành công. Nó gọi `commit`, và phần đã `save` được lưu. `RollbackRuleTest` in ra: `nuốt exception: còn 1 bản ghi`. Nếu bạn thật sự muốn nuốt exception nhưng vẫn rollback, hãy gọi `TransactionAspectSupport.currentTransactionStatus().setRollbackOnly()` trong khối `catch`.

### 9.3. Vì sao thiết kế như vậy — trade-off

**Vì sao checked exception lại commit?** Đây là di sản từ EJB (Enterprise JavaBeans), mô hình component "chính thống" của Java EE trước khi Spring ra đời. Spring sinh ra để thay EJB bằng một cách nhẹ hơn, nhưng giữ lại một số quy ước của nó để người chuyển sang không bị bất ngờ, và quy tắc rollback là một trong số đó. Trong quan niệm của EJB, checked exception là **lỗi nghiệp vụ dự kiến, phục hồi được** ("không đủ số dư", "hết hàng"), và có thể người gọi muốn giữ lại phần đã làm (ví dụ đã ghi log lần thử) rồi xử lý tiếp. Còn unchecked exception là **lỗi hệ thống** không lường trước, nên rollback. Cái giá là hành vi này làm hầu hết dev ngạc nhiên, nhất là dev .NET, vì C# không có checked exception. Có ba cách xử lý: đặt `rollbackFor = Exception.class` trên từng method; tạo một meta-annotation riêng như `@TxRollbackAll`; hoặc, **từ Spring 6.2**, đổi mặc định cho toàn ứng dụng bằng `@EnableTransactionManagement(rollbackOn = RollbackOn.ALL_EXCEPTIONS)`.

**Vì sao chọn rule "gần nhất" chứ không phải rule khai báo trước?** Để rule cụ thể luôn thắng rule tổng quát, bất kể bạn viết theo thứ tự nào. `noRollbackFor = InsufficientBalance` vẫn thắng `rollbackFor = Exception`, dù cả hai đều khớp.

**Còn `timeout` thì sao?** Thuộc tính này (tính bằng giây) đặt một deadline cho transaction. Spring kiểm tra deadline khi tạo `Statement` (bằng cách đặt `queryTimeout`) và ở một số điểm đồng bộ. Vì vậy nó **không ngắt** được code Java đang chạy vòng lặp hay đang chờ HTTP. Khi đã quá hạn, `TransactionTimedOutException` chỉ được ném ra ở thao tác DB kế tiếp.

### 9.4. Khi chạy thật (production): lỗi hay gặp, triệu chứng, cách phát hiện, cách sửa

**Sự cố 1: bản ghi dở dang sau lỗi đọc file.** Một job import ghi `ImportJob(status=RUNNING)`, rồi `Files.readAllLines` ném `IOException`. Vì `IOException` là checked exception nên transaction commit, và job kẹt ở trạng thái RUNNING mãi mãi. Để chẩn đoán, bật log DEBUG của transaction manager: bạn sẽ thấy `Initiating transaction commit` ngay sau exception, thay vì `Initiating transaction rollback`. Log TRACE của interceptor còn có dòng `Completing transaction for [...] after exception: java.io.IOException`. Sửa bằng `rollbackFor = Exception.class`, hoặc bọc `IOException` thành `UncheckedIOException`.

**Sự cố 2: `catch` quá rộng nuốt cả lỗi hạ tầng.** Code `catch (Exception e) { return Result.fail(); }` trong một method `@Transactional` biến lỗi DB (deadlock, vi phạm constraint) thành "thất bại nghiệp vụ", và commit phần đã ghi. Quy tắc: trong method transactional, chỉ `catch` những exception cụ thể mà bạn xử lý được. Còn lại hãy để chúng lan ra.

**Sự cố 3: lỗi xuất hiện lúc commit, nằm ngoài `try/catch` của bạn.** Với JPA, câu INSERT/UPDATE thường chỉ được gửi xuống DB (flush) vào lúc commit. Vì vậy lỗi vi phạm unique constraint, `DataIntegrityViolationException`, được ném ra **sau khi** method đã return, từ proxy. `try/catch` quanh `repo.save()` không bắt được nó. Muốn bắt ngay tại chỗ thì dùng `saveAndFlush()`, hoặc gọi `entityManager.flush()` bên trong khối `try`.

### 9.5. Chuỗi follow-up interviewer hay hỏi tiếp

**"`Error` (ví dụ `OutOfMemoryError`) có rollback không?"** Có, vì rule mặc định là `RuntimeException || Error`.

**"`rollbackFor` khai báo ở cả class và method thì sao?"** Annotation trên method **thay thế toàn bộ** annotation trên class cho method đó, không gộp lại. Vì vậy hãy khai báo lại đủ rule ở method.

**"Exception bị bọc trong exception khác thì Spring xét cái nào?"** Spring xét exception thực sự lan ra khỏi method, không xét `getCause()`. Ném một `RuntimeException` bọc `IOException` thì rollback.

**"Method trả về một `CompletableFuture` thất bại thì sao?"** Đoạn code chạy sau `proceed` trong lõi của `TransactionInterceptor` có xử lý trường hợp này: nếu giá trị trả về là một `Future` **đã hoàn thành** và thất bại với exception khớp rule thì nó gọi `setRollbackOnly()`. Nếu future chưa hoàn thành, transaction đã commit trước khi future kết thúc, vì transaction không đi theo future sang thread khác.

**"Làm sao biết method có đang chạy trong transaction thật không?"** Gọi `TransactionSynchronizationManager.isActualTransactionActive()`. `TxProbe` trong examples dùng đúng cách này để in "tx ĐANG MỞ [tên]".

### 9.6. Trả lời mẫu

**Bản 30 giây.** *"Mặc định Spring chỉ rollback với `RuntimeException` và `Error`. Checked exception vẫn commit, đây là di sản EJB, coi checked exception là lỗi nghiệp vụ phục hồi được. Tôi dùng `rollbackFor = Exception.class`, hoặc từ Spring 6.2 đặt `rollbackOn = ALL_EXCEPTIONS` cho toàn ứng dụng. Exception bị nuốt trong method thì interceptor không thấy, nên cũng commit."*

**Bản 2 phút.** *"Khi method ném exception, `TransactionInterceptor` hỏi thuộc tính transaction 'exception này có phải loại cần rollback không'. Đúng thì rollback, sai thì vẫn gọi commit. Exception luôn được ném lại cho caller, nên caller thấy lỗi trong khi dữ liệu vẫn được lưu, rất dễ hiểu lầm. Mặc định câu trả lời là `RuntimeException || Error`.*

*Khi có `rollbackFor`/`noRollbackFor`, Spring tính độ sâu trong cây kế thừa và chọn rule gần nhất, nên `noRollbackFor` một exception cụ thể sẽ thắng `rollbackFor = Exception`.*

*Có thêm hai bẫy. Một là nuốt exception: interceptor chỉ thấy exception lan ra; muốn nuốt mà vẫn rollback thì gọi `setRollbackOnly()`. Hai là lỗi flush lúc commit, nằm ngoài `try/catch` của bạn. Trong dự án, tôi dùng `rollbackFor = Exception.class` qua một meta-annotation chung để không ai quên."*

▶ Chạy thử: `mvn -q -f 04-spring-core/examples/pom.xml test -Dtest=RollbackRuleTest` — checked exception vẫn commit, `rollbackFor` sửa được, RuntimeException rollback, nuốt exception thì commit.

📖 Bản full: [Phần 8](../04-spring-core/02-aop-proxy-transaction.md#phần-8-rollback-rules-readonly-timeout)

---

## 10. Propagation: đi từng loại bằng timeline connection

**Interviewer muốn kiểm tra gì.** "REQUIRED, REQUIRES_NEW, NESTED khác nhau thế nào?" là câu gần như chắc chắn gặp ở vòng senior. Họ muốn bạn vẽ được ba thứ: có bao nhiêu **transaction vật lý**, bao nhiêu **connection**, và ai commit hay rollback cái gì. Follow-up giúp phân biệt người từng chạy production là "REQUIRES_NEW có rủi ro gì?" (câu trả lời: cạn pool) và "NESTED có dùng được với JPA không?".

### 10.1. Bài toán cụ thể

Method `transfer()` có `@Transactional`, và bên trong nó gọi `audit.record()` ở một bean khác, cũng có `@Transactional`. Khi `record()` bắt đầu chạy, thread **đã có sẵn** một transaction do `transfer()` mở. Vậy `record()` nên làm gì? Có ba lựa chọn: tham gia transaction đó (nếu chuyển tiền lỗi thì mất luôn bản ghi audit), mở một transaction riêng (audit sống sót dù chuyển tiền rollback), hay từ chối chạy. Yêu cầu kiểm toán ở đây là **mọi lần thử** chuyển tiền đều phải để lại dấu vết, kể cả lần thất bại.

**Propagation** là thuộc tính trả lời đúng câu hỏi đó: method transactional nên làm gì khi đã có, hoặc chưa có, transaction. Hai điều cần nhớ: propagation được khai báo trên method **được gọi**, và chỉ có tác dụng khi lời gọi đi qua proxy, tức là gọi sang bean khác (mục 7).

**Hai khái niệm nền cần phân biệt.** **Transaction vật lý** là transaction thật ở DB: chạy trên một connection, và kết thúc bằng đúng một lần `COMMIT` hoặc `ROLLBACK`. **Transaction logic** là phạm vi của từng method `@Transactional`. Nhiều phạm vi logic có thể cùng nằm trong một transaction vật lý. Quy tắc quan trọng nhất: chỉ phạm vi nào **mở** transaction vật lý mới được commit hay rollback thật. Phạm vi chỉ tham gia, nếu gặp lỗi, thì chỉ có thể **đánh dấu rollback-only**, tức ghi chú "transaction này hỏng rồi, đừng commit".

> 💡 **Hình dung đời thường**: transaction vật lý là **một chuyến xe**. REQUIRED: có xe đang chạy thì lên đi chung, chưa có thì gọi xe. Người gọi xe là người quyết định khi nào tới đích (commit); hành khách đi ké chỉ có thể bấm chuông báo "chuyến này hỏng rồi" (rollback-only). REQUIRES_NEW: cho chuyến hiện tại dừng bên đường (xe vẫn bị giữ ở đó), rồi gọi một xe khác cho riêng mình. NESTED: đi cùng xe, nhưng cắm một cột mốc để có thể quay lại đúng chỗ đó.

### 10.2. Bên trong hoạt động thế nào — đi từng bước

**Cần nhớ:** 7 loại propagation, `REQUIRED` / `REQUIRES_NEW` / `NESTED`, transaction vật lý vs logic, suspend / resume, savepoint, rollback-only.

**Spring có 7 loại propagation.** Cách dễ nhớ nhất là mỗi loại trả lời hai câu hỏi: "nếu **đã có** transaction thì làm gì?" và "nếu **chưa có** thì làm gì?". Khai báo trên method được gọi, ví dụ `@Transactional(propagation = Propagation.REQUIRES_NEW)`:

1. **`REQUIRED`** (mặc định): có rồi thì tham gia, chưa có thì tạo mới. Ví dụ: `placeOrder()` gọi `stockService.reserve()`, cả hai chung một transaction, lỗi ở đâu cũng rollback hết.
2. **`REQUIRES_NEW`**: luôn tạo transaction mới; nếu đang có thì tạm treo (suspend) transaction cũ cho tới khi xong. Ví dụ: ghi audit phải còn lại dù chuyển tiền thất bại.
3. **`NESTED`**: có rồi thì tạo một savepoint bên trong transaction đó, chưa có thì tạo mới như REQUIRED. Ví dụ: import 1.000 dòng, dòng lỗi chỉ rollback về savepoint của nó, cả file commit một lần.
4. **`MANDATORY`**: có rồi thì tham gia, chưa có thì **ném lỗi**. Ví dụ: `debitAccount()` chỉ hợp lệ khi đang nằm trong một giao dịch chuyển tiền.
5. **`SUPPORTS`**: có thì tham gia, không có thì chạy không transaction. Ví dụ: một method đọc dùng chung, không quan tâm có transaction hay không.
6. **`NOT_SUPPORTED`**: luôn chạy không transaction; nếu đang có thì suspend transaction cũ. Ví dụ: một tác vụ dài không cần transaction, không muốn bị kéo vào transaction của caller.
7. **`NEVER`**: luôn chạy không transaction; nếu đang có thì **ném lỗi**. Rất hiếm dùng.

Ba loại đầu là ba loại bị hỏi sâu nhất, và phần còn lại của mục đi vào bên trong chúng. Bảng tổng hợp cả bảy loại, kèm số connection, nằm ở cuối 10.2.

**Quyết định nằm ở đâu?** Khi interceptor gọi `tm.getTransaction()` (mục 8), lớp cha chung của mọi transaction manager kiểm tra thread hiện tại đã có transaction chưa. Nếu **đã có**, nó gọi vào nhánh "xử lý transaction đang có", và nhánh này rẽ tiếp theo propagation. Đọc lướt một lần để thấy mỗi loại propagation ứng với một nhánh:

```java
// AbstractPlatformTransactionManager.handleExistingTransaction — Spring 6.2 (rút gọn)
if (propagation == PROPAGATION_NEVER)
    throw new IllegalTransactionStateException("Existing transaction found for transaction marked with propagation 'never'");
if (propagation == PROPAGATION_NOT_SUPPORTED) {
    Object suspendedResources = suspend(transaction);              // gỡ khỏi ThreadLocal, chạy không transaction
    return prepareTransactionStatus(definition, null, false, ...);
}
if (propagation == PROPAGATION_REQUIRES_NEW) {
    SuspendedResourcesHolder suspendedResources = suspend(transaction);
    return startTransaction(definition, transaction, false, debugEnabled, suspendedResources);  // doBegin: connection MỚI
}
if (propagation == PROPAGATION_NESTED) {
    if (!isNestedTransactionAllowed()) throw new NestedTransactionNotSupportedException(...);
    if (useSavepointForNestedTransaction()) {
        DefaultTransactionStatus status = newTransactionStatus(definition, transaction, false, false, true, ...);
        status.createAndHoldSavepoint();                           // SAVEPOINT trên connection hiện tại
        return status;
    }
    ...
}
// PROPAGATION_REQUIRED, PROPAGATION_SUPPORTS, PROPAGATION_MANDATORY:
// regular participation in existing transaction.
logger.debug("Participating in existing transaction");
return prepareTransactionStatus(definition, transaction, false, newSynchronization, debugEnabled, null);  // newTransaction = false
```

Đọc theo từng nhánh:

- **NEVER**: đã có transaction mà method lại không được phép chạy trong transaction, nên ném lỗi ngay.
- **NOT_SUPPORTED**: **suspend** transaction hiện tại rồi chạy method mà không có transaction. Suspend nghĩa là tạm gỡ transaction (và connection của nó) ra khỏi ThreadLocal, cất sang một bên. Khi method xong, transaction được **resume**, tức gắn lại vào ThreadLocal. Với JPA, suspend gỡ cả `EntityManager` lẫn connection khỏi map tài nguyên của thread (mục 8).
- **REQUIRES_NEW**: suspend transaction hiện tại, rồi mở một transaction vật lý **mới** — chạy lại đúng bước "bắt đầu transaction" của mục 8, mượn một connection **mới** từ pool.
- **NESTED**: không mở transaction mới, mà tạo một **savepoint** trên connection hiện tại. Savepoint là một điểm đánh dấu bên trong transaction, có thể rollback về đó mà không hủy cả transaction.
- **REQUIRED, SUPPORTS, MANDATORY** (dòng cuối): chỉ tham gia vào transaction đang có. Cờ `newTransaction = false` ghi nhận rằng phạm vi này không phải người mở transaction, nên về sau nó không được commit hay rollback thật.

> 📎 **Để tra mã nguồn (không cần thuộc):** lớp cha chung là `AbstractPlatformTransactionManager`; nhánh "xử lý transaction đang có" là `handleExistingTransaction`; với JPA, suspend là `JpaTransactionManager.doSuspend`; REQUIRES_NEW đi qua `startTransaction` → `doBegin`; NESTED gọi `createAndHoldSavepoint`.

Còn khi thread **chưa** có transaction thì đơn giản hơn: MANDATORY ném `IllegalTransactionStateException("No existing transaction found for transaction marked with propagation 'mandatory'")`; REQUIRED, REQUIRES_NEW và NESTED đều tạo transaction mới; SUPPORTS, NOT_SUPPORTED và NEVER chạy không có transaction.

Giờ ta xem ba loại quan trọng nhất qua timeline connection.

**REQUIRED (mặc định): một transaction vật lý, một connection.** Ví dụ: `placeOrder()` lưu đơn, gọi `stockService.reserve()` rồi `paymentService.charge()`, và `charge()` ném lỗi "thẻ hết hạn". Cả ba method đều REQUIRED:

```
thời gian ─────────────────────────────────────────────────────────────────────────▶
C1  │ BEGIN ── INSERT order ── UPDATE stock ── (charge lỗi: mark rollback-only) ── ROLLBACK
    │ placeOrder [mở T1, newTransaction=true] ...................................... rollback thật
    │            reserve [tham gia, newTransaction=false]
    │                           charge [tham gia] ✗ → chỉ đánh dấu, ném tiếp
```

Đọc timeline: chỉ có một connection C1 và một transaction T1. `placeOrder()` mở T1, còn `reserve()` và `charge()` chỉ tham gia. Khi `charge()` lỗi, nó không phải người mở T1, nên bước rollback của transaction manager đi vào nhánh "chỉ tham gia" và chỉ đánh dấu rollback-only. Exception tiếp tục lan lên, và interceptor của `placeOrder()`, người mở T1, mới rollback thật. Kết quả: không có đơn nào, kho không bị trừ. Đúng điều ta muốn.

**REQUIRES_NEW: hai transaction vật lý, hai connection cùng lúc.** Quay lại bài toán audit ở 10.1:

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

Timeline của hai connection, và số connection đang bị mượn khỏi pool ở dòng dưới cùng:

```
C1  │ BEGIN T1 ───┐ suspend (C1 VẪN bị giữ, chỉ gỡ khỏi ThreadLocal) ┌ resume ── debit ── credit ✗ ── ROLLBACK T1
C2  │             └── BEGIN T2 ── INSERT audit ── COMMIT T2 ── trả C2 ┘
Pool│ 1 đang mượn │ 2 đang mượn ............................. │ 1 đang mượn ......................... │ 0
```

Đọc timeline từ trái sang phải. `transfer()` mở T1 trên C1. Khi gọi `record()`, T1 bị suspend. Chú ý: suspend **không** trả C1 về pool, C1 vẫn bị giữ, chỉ là tạm gỡ khỏi ThreadLocal. `record()` mở T2 trên một connection mới là C2, ghi audit và commit T2, rồi trả C2. Sau đó T1 được resume, tiếp tục `debit` và `credit`, và `credit` lỗi nên T1 rollback. Trong khoảng giữa, thread này giữ **hai** connection cùng lúc. Chi tiết này là gốc của sự cố 1 ở 10.4.

Kết quả: tiền không được chuyển, nhưng bản ghi audit vẫn còn. Log thật trong `PropagationTest` (test `auditThenFail`) đi đúng trình tự đó: `Suspending current transaction, creating new transaction with name [...InnerAuditService.requiresNew]` → `Committing JPA transaction` → `Resuming suspended transaction after completion of inner transaction` → `Initiating transaction rollback`, và DB còn lại `[INNER]`. Chiều ngược lại cũng đúng: nếu inner REQUIRES_NEW lỗi và outer `catch` exception đó, thì T2 rollback, còn T1 không biết gì về T2 nên commit bình thường, và DB còn lại `[OUTER]`.

**NESTED: một transaction vật lý, một connection, có savepoint.** Ví dụ: import 1.000 dòng, dòng nào lỗi thì bỏ qua, và cả file được commit một lần. `importRow` là NESTED ở một bean khác, còn `importAll` là REQUIRED và `catch` lỗi của từng dòng:

```
C1 │ BEGIN T1 ─ SAVEPOINT sp1 ─ INSERT r1 ─ RELEASE sp1 ─ SAVEPOINT sp2 ─ INSERT r2 ✗ ─ ROLLBACK TO sp2 ─ SAVEPOINT sp3 ─ INSERT r3 ─ ... ─ COMMIT T1
```

Mỗi lần gọi `importRow` tạo một savepoint trước khi ghi. Dòng 1 thành công nên savepoint được giải phóng. Dòng 2 lỗi nên chỉ rollback về `sp2`, tức chỉ hủy phần của dòng 2. Quan trọng là T1 **không** bị đánh dấu rollback-only, vì khi rollback, transaction manager xét "phạm vi này có giữ savepoint không" **trước**, và nếu có thì rollback về savepoint thay vì đánh dấu.

> 📎 **Để tra mã nguồn (không cần thuộc):** bước rollback là `AbstractPlatformTransactionManager.processRollback`; nhánh savepoint là `status.hasSavepoint()` → `rollbackToHeldSavepoint`; nhánh "chỉ tham gia" gọi `doSetRollbackOnly`. Nhưng hãy nhớ mặt trái: nếu sau đó `importAll` lỗi thì T1 rollback và **mọi dòng đều mất**, vì savepoint không bao giờ được commit riêng.

**Bảng tổng hợp bảy loại propagation:**

| Propagation | Đã có transaction | Chưa có | Số connection lúc cao điểm | Dùng cho |
|---|---|---|---|---|
| `REQUIRED` | Tham gia | Tạo mới | 1 | Hầu hết use case |
| `REQUIRES_NEW` | Suspend, tạo transaction vật lý mới | Tạo mới | **2** (C1 bị giữ trong lúc suspend) | Audit/log lỗi phải sống sót khi outer rollback |
| `NESTED` | Savepoint trên connection hiện tại | Tạo mới | 1 | Batch: dòng lỗi rollback riêng, commit một lần (JDBC) |
| `MANDATORY` | Tham gia | Ném `IllegalTransactionStateException` | 1 | Method chỉ hợp lệ trong transaction, như `debitAccount` |
| `SUPPORTS` | Tham gia | Chạy không transaction | 0–1 | Method đọc dùng chung, ít dùng |
| `NOT_SUPPORTED` | Suspend, chạy không transaction | Chạy không transaction | 1 bị giữ + có thể thêm 1 cho SQL auto-commit | Tác vụ dài không cần transaction (connection outer vẫn bị giữ) |
| `NEVER` | Ném lỗi | Chạy không transaction | 0–1 | Rất hiếm |

### 10.3. Vì sao thiết kế như vậy — trade-off

**REQUIRED là mặc định** vì đa số use case cần "tất cả hoặc không gì cả", và việc tham gia không tốn thêm connection nào. Cái giá là method bên trong không thể thất bại một cách độc lập: nó lỗi thì cả transaction phải rollback (mục 11).

**REQUIRES_NEW mua được sự độc lập, nhưng phải trả ba cái giá:**

1. **Mỗi request cần hai connection.** Dưới tải cao, điều này có thể làm cạn pool (phân tích ở 10.4).
2. **Có thể tự chặn chính mình ở DB.** T2 là một transaction khác, nên nó bị row lock của T1 chặn như mọi transaction lạ. Ví dụ T1 đã `UPDATE account WHERE id = 1`, rồi gọi một method REQUIRES_NEW cũng update dòng 1. T2 phải chờ T1 nhả lock, còn T1 thì đang chờ T2 chạy xong, và cả hai nằm trên **cùng một thread**. DB không nhận ra đây là deadlock, vì với nó chỉ là một session chờ một session khác theo một chiều. Vì vậy T2 cứ chờ cho tới khi hết lock timeout (`innodb_lock_wait_timeout` mặc định 50 giây trên MySQL).
3. **Dữ liệu "một nửa".** Inner đã commit trong khi outer rollback. Điều này chấp nhận được với audit, nhưng không chấp nhận được với một thao tác như "trừ tiền tài khoản A".

**NESTED rẻ hơn**, vì không tốn thêm connection, và vẫn giữ được tính nguyên tử ở mức cả batch. Nhưng nó phụ thuộc vào savepoint của JDBC. Với `JpaTransactionManager` dùng Hibernate, NESTED ném `NestedTransactionNotSupportedException: JpaDialect does not support savepoints - check your JPA provider's capabilities` (log thật trong `PropagationTest`). Lý do sâu xa là savepoint chỉ rollback được dữ liệu ở **connection**, không rollback được **persistence context** của Hibernate. Persistence context là bộ nhớ đệm chứa các entity mà Hibernate đang quản lý trong transaction. Sau khi rollback về savepoint, entity của dòng lỗi vẫn nằm trong bộ nhớ đó và có thể bị flush xuống DB lần nữa. Vì vậy trong thực tế NESTED được dùng với `DataSourceTransactionManager` hoặc `JdbcTransactionManager` (JdbcTemplate, MyBatis), và demo NESTED trong examples dùng đúng cách đó.

> ⚠️ Phụ thuộc phiên bản: Javadoc của `JpaTransactionManager` 6.2 ghi rằng cờ `nestedTransactionAllowed` hiện mặc định là `true` (lỗi ở trên đến từ lớp tích hợp Hibernate của Spring không cung cấp savepoint), và từ **Spring Framework 7.0** cờ này sẽ mặc định `false` như các transaction manager khác. Kết luận thực tế không đổi: đừng dùng NESTED với JPA.

> 💡 **Liên hệ .NET**: `TransactionScopeOption.Required` / `RequiresNew` / `Suppress` lần lượt tương ứng REQUIRED / REQUIRES_NEW / NOT_SUPPORTED. `TransactionScope` không có NESTED. Nếu muốn savepoint, EF Core 5+ có `CreateSavepoint()` / `RollbackToSavepoint()` để làm thủ công.

### 10.4. Khi chạy thật (production): lỗi hay gặp, triệu chứng, cách phát hiện, cách sửa

**Sự cố 1: "deadlock pool" với REQUIRES_NEW.** Đây là sự cố kinh điển nhất của REQUIRES_NEW, và nó xuất phát trực tiếp từ việc mỗi thread giữ hai connection cùng lúc. Xét một pool HikariCP có 10 connection, và 10 request tới đồng thời:

| Thời điểm | Chuyện gì xảy ra | Pool |
|---|---|---|
| t1 | 10 thread vào `transfer()`, mỗi thread mượn 1 connection cho T1 | 10/10 đang dùng, 0 rảnh |
| t2 | Cả 10 thread tới `audit.record()`, mỗi thread xin connection thứ hai cho T2 | 0 rảnh, 10 thread chờ |
| t3 | Connection chỉ được trả khi T1 xong; T1 chờ T2; T2 chờ connection | Không ai tiến lên |
| t4 = t2 + 30 giây (`connectionTimeout` mặc định) | Mỗi thread nhận `SQLTransientConnectionException: Connection is not available, request timed out after 30000ms`, T1 rollback | Trả hết |

Đọc bảng: ở t3, mười thread đều đang giữ một connection và chờ connection thứ hai, mà connection thứ hai chỉ có khi một thread nào đó trả connection thứ nhất. Không ai trả được, nên không ai tiến lên được, cho tới khi hết thời gian chờ 30 giây.

Triệu chứng là ứng dụng "treo" theo từng đợt 30 giây khi tải cao, trong khi test đơn lẻ không bao giờ thấy. Để chẩn đoán, lấy thread dump: mọi thread worker đều đứng ở `HikariPool.getConnection`, **bên trong** một frame `TransactionInterceptor`, nghĩa là chúng đang giữ sẵn một connection. Metric `hikaricp_connections_pending` bằng đúng số thread. Có thể tái hiện ngay trên máy bằng cách đặt `spring.datasource.hikari.maximum-pool-size=1` rồi chạy test REQUIRES_NEW (gợi ý có sẵn trong examples).

Cách sửa tốt nhất là bỏ REQUIRES_NEW khỏi đường xử lý nóng: ghi audit sau khi commit qua event, hoặc ghi vào bảng outbox trong cùng T1 (outbox là một bảng phụ chứa các bản ghi "cần xử lý sau"; vì nằm chung transaction nên không tốn connection thứ hai, và một tiến trình nền sẽ đọc bảng này để làm tiếp, mục 13.3 giải thích kỹ). Nếu buộc phải giữ REQUIRES_NEW, HikariCP đưa ra công thức kích thước pool để không bao giờ deadlock: `pool ≥ số_thread × (số_connection_lồng_nhau_tối_đa − 1) + 1`. Hoặc giới hạn số request xử lý đồng thời nhỏ hơn kích thước pool.

**Sự cố 2: `MANDATORY` giúp bắt bug sớm.** `debitAccount()` được khai báo MANDATORY. Một ngày, ai đó gọi nó trực tiếp từ một scheduled job không có transaction. Thay vì âm thầm trừ tiền mà không cộng tiền ở đâu cả, job ném `IllegalTransactionStateException` ngay trên môi trường dev. Đây là ví dụ propagation được dùng như một phép kiểm tra hợp đồng.

**Sự cố 3: tưởng propagation đang chạy, nhưng thật ra là self-invocation.** Method có REQUIRES_NEW, nhưng log DEBUG không hề có dòng `Suspending current transaction`. Hãy kiểm tra xem lời gọi có thật sự đi qua một bean khác không (mục 7).

### 10.5. Chuỗi follow-up interviewer hay hỏi tiếp

**"REQUIRES_NEW và NESTED khác nhau thế nào? Chọn theo tiêu chí gì?"** REQUIRES_NEW tạo một transaction vật lý mới trên connection mới, và commit độc lập: outer rollback thì phần của inner **vẫn còn**. NESTED tạo một savepoint trong cùng transaction, cùng connection: outer rollback thì phần của inner **mất theo**. Tiêu chí chọn là câu hỏi "phần của inner có phải sống sót khi outer rollback không?". Nếu có, như audit, dùng REQUIRES_NEW. Nếu không, mà chỉ cần inner lỗi không kéo outer chết theo, như batch, dùng NESTED.

**"Inner REQUIRES_NEW có thấy dữ liệu chưa commit của outer không?"** Không. T2 là một transaction khác trên một connection khác, và ở mức READ COMMITTED nó chỉ thấy dữ liệu đã commit. Nếu outer insert một đơn rồi gọi REQUIRES_NEW để đọc đơn đó, inner sẽ không tìm thấy. Còn nếu inner insert một dòng có foreign key trỏ tới dòng đó, T2 sẽ bị chặn hoặc lỗi.

**"Isolation hay readOnly khai báo trên method REQUIRED, khi được gọi từ một transaction khác, có tác dụng không?"** Không. Những thuộc tính này chỉ được áp dụng khi **bắt đầu** một transaction vật lý mới. Khi chỉ tham gia, chúng bị bỏ qua mà không báo gì. Nếu muốn Spring báo lỗi khi isolation không khớp, bật `transactionManager.setValidateExistingTransaction(true)`.

**"NOT_SUPPORTED có giải phóng connection của outer không?"** Không. Suspend chỉ gỡ connection khỏi ThreadLocal, còn connection của outer vẫn bị giữ cho tới khi outer kết thúc. Nếu muốn không giữ connection trong lúc làm một việc dài, phải thiết kế để việc đó chạy **bên ngoài** transaction của outer.

**"Method REQUIRED được gọi bởi một method không có `@Transactional` thì sao?"** Lúc đó chưa có transaction, nên REQUIRED tạo mới. Các loại propagation chỉ khác nhau rõ khi **đã có** transaction, trừ MANDATORY, NEVER và các loại chạy không transaction.

### 10.6. Trả lời mẫu

**Bản 30 giây.** *"Propagation quyết định method transactional làm gì khi đã có hoặc chưa có transaction. REQUIRED, loại mặc định, tham gia transaction đang có, nên inner lỗi thì cả transaction rollback. REQUIRES_NEW suspend transaction cũ và mở một transaction vật lý mới trên connection mới, commit độc lập, hợp cho audit, nhưng mỗi request cần hai connection nên có thể cạn pool. NESTED dùng savepoint trong cùng transaction: inner lỗi chỉ rollback về savepoint, nhưng outer rollback thì phần của inner cũng mất; và nó chỉ chạy với transaction manager kiểu JDBC."*

**Bản 2 phút.** *"Tôi phân biệt transaction vật lý, tức một connection với một lần commit, và transaction logic, là phạm vi của từng method. Khi đã có transaction, transaction manager rẽ nhánh theo propagation: REQUIRED, SUPPORTS, MANDATORY chỉ tham gia, không phải người mở, nên khi lỗi chỉ đánh dấu rollback-only; REQUIRES_NEW suspend, gỡ connection C1 khỏi ThreadLocal nhưng vẫn giữ nó, rồi mở transaction mới trên C2; NESTED tạo savepoint trên C1.*

*Ví dụ audit chuyển tiền: T2 commit bản ghi audit, T1 được resume, credit lỗi, T1 rollback, và audit vẫn còn.*

*Rủi ro tôi từng gặp là REQUIRES_NEW dưới tải: mọi thread giữ C1 và chờ C2, pool cạn, 30 giây sau hàng loạt lỗi `Connection is not available`. Tôi sửa bằng cách ghi audit qua outbox trong cùng transaction, hoặc sau commit. Ngoài ra T2 có thể bị row lock của chính T1 chặn. Còn NESTED thì không dùng được với Hibernate, vì savepoint không rollback được persistence context, nên tôi chỉ dùng nó với JdbcTemplate cho batch."*

▶ Chạy thử: `mvn -q -f 04-spring-core/examples/pom.xml test -Dtest=PropagationTest` — log `DEBUG` in rõ `Participating in existing transaction`, `Suspending current transaction`, `Resuming suspended transaction`; có cả NESTED rollback về savepoint và NESTED bị `JpaTransactionManager` từ chối.

📖 Bản full: [Phần 6](../04-spring-core/02-aop-proxy-transaction.md#phần-6-propagation)

---

## 11. UnexpectedRollbackException

**Interviewer muốn kiểm tra gì.** Đây là câu senior kinh điển, thường được đưa ra dưới dạng một stack trace: "bạn gặp `UnexpectedRollbackException: Transaction silently rolled back because it has been marked as rollback-only`, phân tích đi". Câu này kiểm tra xem bạn có thật sự hiểu transaction vật lý và transaction logic (mục 10) không, và có biết sửa theo **ý đồ nghiệp vụ** thay vì chỉ "thêm try/catch cho hết lỗi" không.

### 11.1. Bài toán cụ thể

```java
@Transactional
public String placeAndAudit() {                       // OuterOrderService
    repo.save(new TradeOrder("OUTER", 100));
    try {
        inner.required("INNER", true);                // REQUIRED, bean khác → cùng transaction vật lý; ném lỗi
    } catch (RuntimeException e) {
        log.warn("inner lỗi, kệ, đi tiếp");            // tưởng là "bỏ qua lỗi"
    }
    return "ok";
}   // lúc commit: ném UnexpectedRollbackException!
```

Người viết đoạn này nghĩ rằng "audit lỗi thì kệ, lệnh vẫn phải được lưu", nên đã `catch` exception của inner. Nhưng `PropagationTest` cho kết quả ngược lại: caller nhận `UnexpectedRollbackException`, và log ghi `REQUIRED: DB = [] -> mất cả lệnh OUTER dù đã catch lỗi`. Vì sao đã bắt lỗi rồi mà vẫn mất hết?

### 11.2. Bên trong hoạt động thế nào — đi từng bước

Ý chính có thể nói trong một câu: inner không sở hữu transaction, nên khi lỗi nó chỉ **đánh dấu** transaction chung là hỏng, và cái dấu đó vẫn còn nguyên dù outer đã `catch` exception.

**Cần nhớ:** `UnexpectedRollbackException`, rollback-only, transaction vật lý vs logic, dòng log "marking existing transaction as rollback-only".

Bảng dưới đây đi từng bước, kèm log thật từ `PropagationTest` để bạn đối chiếu khi gặp ngoài đời:

| Bước | Ai | Spring làm gì | Trạng thái T1 | Log thật (`PropagationTest`) |
|---|---|---|---|---|
| 1 | `placeAndAudit` | Chưa có transaction → mở T1, phạm vi này là **người mở** | Mở, C1 | `Creating new transaction with name [...OuterOrderService.placeAndAudit]` |
| 2 | `save(OUTER)` | Tham gia | INSERT trên C1 | `Participating in existing transaction` |
| 3 | `inner.required` | Đã có transaction, REQUIRED → tham gia, **không phải người mở** | | `Participating in existing transaction` |
| 4 | Inner ném `IllegalStateException` | Interceptor của inner thấy exception khớp rule rollback → gọi rollback → nhưng không có savepoint, không phải người mở → nhánh **chỉ tham gia** → chỉ đánh dấu | **rollback-only = true** | `Participating transaction failed - marking existing transaction as rollback-only` |
| 5 | Interceptor của inner | Ném lại exception | | |
| 6 | Outer `catch`, return bình thường | Interceptor của outer gọi commit | | `Initiating transaction commit` |
| 7 | Transaction manager | Thấy cờ rollback-only → rollback thật → ném `UnexpectedRollbackException` | Rollback | DB = `[]` |

> 📎 **Để tra mã nguồn (không cần thuộc):** bước 1 = `getTransaction` → `startTransaction` (`newTransaction=true`); bước 3 = `handleExistingTransaction` (`newTransaction=false`); bước 4 = `completeTransactionAfterThrowing` → `rollbackOn` → `tm.rollback(innerStatus)` → `processRollback` → `doSetRollbackOnly`; bước 6 = `commitTransactionAfterReturning` → `tm.commit(outerStatus)`.

Có hai bước quyết định: bước 4, nơi cờ được đặt, và bước 7, nơi cờ được đọc. Ta xem mã nguồn của từng bước.

**Bước 4: vì sao inner chỉ đánh dấu mà không rollback?** Khi interceptor của inner gọi rollback, bước rollback của transaction manager xét ba trường hợp theo thứ tự:

```java
// AbstractPlatformTransactionManager.processRollback — Spring 6.2 (rút gọn)
if (status.hasSavepoint()) {
    status.rollbackToHeldSavepoint();                 // NESTED: chỉ về savepoint
}
else if (status.isNewTransaction()) {
    doRollback(status);                               // người mở transaction: rollback thật
}
else {
    // Participating in larger transaction
    if (status.isLocalRollbackOnly() || isGlobalRollbackOnParticipationFailure()) {
        logger.debug("Participating transaction failed - marking existing transaction as rollback-only");
        doSetRollbackOnly(status);                    // chỉ đánh dấu, không rollback
    }
}
```

Đọc theo ba nhánh:

- **Có savepoint** (NESTED): rollback về savepoint, transaction chung không bị ảnh hưởng.
- **Là người mở transaction**: rollback thật trên connection.
- **Chỉ tham gia** (trường hợp của inner ở đây): không được rollback thật, nên chỉ đánh dấu. Cờ cấu hình `globalRollbackOnParticipationFailure` của transaction manager mặc định là `true`, nên việc đánh dấu luôn xảy ra. Đây cũng là dòng sinh ra log `Participating transaction failed - marking existing transaction as rollback-only`, từ khóa quan trọng nhất khi chẩn đoán.

**Bước 7: commit gặp cờ rollback-only thì làm gì?** Khi outer gọi `commit()`, Spring kiểm tra cờ. Có hai đường đi tùy loại transaction manager, và chúng sinh ra hai thông điệp hơi khác nhau:

```java
// AbstractPlatformTransactionManager.commit — Spring 6.2 (rút gọn)
if (!shouldCommitOnGlobalRollbackOnly() && defStatus.isGlobalRollbackOnly()) {
    processRollback(defStatus, true);   // → ném "Transaction rolled back because it has been marked as rollback-only"
    return;
}
processCommit(defStatus);               // → đọc isGlobalRollbackOnly(), gọi doCommit, rồi ném
                                        //   "Transaction silently rolled back because it has been marked as rollback-only"
```

- **Đường thứ nhất (khối `if`)** là của `DataSourceTransactionManager`. Spring phát hiện cờ ngay từ đầu, tự rollback, rồi ném exception với thông điệp *"Transaction rolled back because it has been marked as rollback-only"*.
- **Đường thứ hai (dòng commit cuối)** là của `JpaTransactionManager`. Lớp này khai báo "cứ commit dù đã bị đánh dấu, để JPA provider tự xử lý", nên bỏ qua khối `if` và đi thẳng xuống commit. Spring gọi `EntityTransaction.commit()` xuống Hibernate. Hibernate thấy transaction đã bị đánh dấu nên tự rollback. Sau đó Spring ném thông điệp quen thuộc *"Transaction silently rolled back because it has been marked as rollback-only"*. Vì đi đường này, log thật ở bước 6 vẫn in `Committing JPA transaction`, dù kết quả cuối cùng là rollback.

Cả hai thông điệp đều chứa cụm "marked as rollback-only". Đó là từ khóa để nhận diện loại lỗi này, bất kể bạn dùng transaction manager nào.

> 📎 **Để tra mã nguồn (không cần thuộc):** bước rollback là `AbstractPlatformTransactionManager.processRollback` (nhánh người mở dùng `isNewTransaction()`, nhánh tham gia dùng `isGlobalRollbackOnParticipationFailure()`); đường commit của JPA là `JpaTransactionManager` override `shouldCommitOnGlobalRollbackOnly()` → `processCommit`.

### 11.3. Vì sao thiết kế như vậy — trade-off

**Vì sao inner không được rollback thật?** Vì inner không sở hữu transaction vật lý. Nếu inner rollback C1 ngay giữa chừng, nó sẽ hủy luôn cả phần việc của outer mà outer không hề hay biết, rồi outer tiếp tục chạy SQL trên một transaction đã kết thúc. Đánh dấu là cách duy nhất để "người sở hữu" transaction tự ra quyết định.

**Vì sao vẫn đánh dấu, dù outer đã `catch` exception?** Vì mặc định `globalRollbackOnParticipationFailure = true`. Spring giả định rằng inner có thể đã ghi dở một phần (ví dụ đã `save` vài bản ghi trước khi lỗi), nên transaction chung không còn nhất quán nữa. Không có savepoint thì cũng không có cách nào hủy riêng phần của inner.

**Vì sao ném exception thay vì lặng lẽ rollback?** Vì caller của outer đã yêu cầu commit và đang tin rằng dữ liệu đã được lưu. Nếu Spring im lặng, API sẽ trả "thành công" cho người dùng trong khi không có gì được lưu cả. Exception này là cách Spring nói: "bạn muốn commit, nhưng commit đã **không** xảy ra".

> 💡 **Hình dung đời thường**: một hợp đồng cần nhiều người ký. Một người ký (inner) phát hiện vấn đề và đóng dấu "HỦY" lên hợp đồng. Người chủ trì (outer) không để ý, vẫn mang hợp đồng đi nộp. Phòng pháp chế (transaction manager) thấy dấu "HỦY" nên từ chối, và báo lại rằng hợp đồng không có hiệu lực.

### 11.4. Khi chạy thật (production): lỗi hay gặp, triệu chứng, cách phát hiện, cách sửa

**Sự cố 1: bắt `DataIntegrityViolationException` từ repository.** Đây là cách lỗi này hay xuất hiện nhất ngoài đời. Code muốn "thử insert, nếu trùng thì bỏ qua", nên viết `try { repo.saveAndFlush(x); } catch (DataIntegrityViolationException e) { /* đã tồn tại */ }` bên trong một method `@Transactional`. Vấn đề là `saveAndFlush` của repository Spring Data có `@Transactional` riêng, và nó tham gia vào transaction của bạn như một inner REQUIRED. Vì vậy exception đã kịp đánh dấu rollback-only trước khi tới khối `catch` của bạn. Cuối method gặp `UnexpectedRollbackException`, và mất hết những gì đã ghi. Cách sửa: kiểm tra tồn tại trước (`existsBy...`); hoặc dùng native query `INSERT ... ON CONFLICT DO NOTHING` (Postgres) hay `INSERT IGNORE` (MySQL); hoặc chạy thao tác đó trong một transaction riêng.

**Sự cố 2: chẩn đoán từ stack trace.** Khi thấy `UnexpectedRollbackException`, bật log `org.springframework.orm.jpa.JpaTransactionManager=DEBUG` (hoặc `org.springframework.jdbc.datasource.DataSourceTransactionManager` nếu dùng JDBC) và `org.springframework.transaction.interceptor=TRACE`. Tìm dòng `Participating transaction failed - marking existing transaction as rollback-only`. Dòng TRACE ngay phía trước nó, `Completing transaction for [X.method] after exception: ...`, chỉ ra đúng method và exception gốc. Exception gốc này thường đã bị `catch` và log ở mức WARN đâu đó phía trên.

**Cách sửa phụ thuộc vào ý đồ nghiệp vụ.** Trước khi sửa, hãy hỏi lại: khi inner lỗi, bạn muốn điều gì xảy ra?

- **Muốn mọi thứ cùng rollback**: đừng `catch` ở outer. Khi đó caller nhận đúng exception gốc (`IllegalStateException`), thay vì một exception khó hiểu. Đây là thí nghiệm gợi ý trong examples.
- **Muốn inner thất bại độc lập, outer vẫn commit**: cho inner dùng `REQUIRES_NEW` (nhớ rủi ro cạn pool) hoặc `NESTED` (nếu dùng JDBC). `PropagationTest` cho thấy với REQUIRES_NEW, DB còn lại `[OUTER]`.
- **Đó là lỗi nghiệp vụ dự kiến được**: kiểm tra điều kiện trước, thay vì dùng exception để điều khiển luồng. Hoặc khai báo `noRollbackFor` cho đúng loại exception đó trên inner.
- `setGlobalRollbackOnParticipationFailure(false)` trên transaction manager sẽ tắt việc đánh dấu. **Không khuyên dùng**, vì phần ghi dở của inner sẽ bị commit.

### 11.5. Chuỗi follow-up interviewer hay hỏi tiếp

**"Nếu inner ném checked exception (không khớp rule rollback) thì sao?"** Khi đó interceptor của inner gọi commit thay vì rollback. Inner không phải người mở transaction, nên lệnh commit này không làm gì cả, và cũng không đánh dấu gì. Outer `catch` exception rồi commit bình thường, không có `UnexpectedRollbackException`.

**"Inner tự `catch` exception của chính nó bên trong method thì sao?"** Interceptor của inner không thấy exception nào, nên không đánh dấu gì. Chỉ exception **lan ra khỏi proxy** mới kích hoạt việc đánh dấu. Ngoại lệ là khi exception đến từ một bean transactional khác mà inner gọi tới, như repository ở sự cố 1, vì interceptor của bean đó đã kịp đánh dấu.

**"Có cách nào kiểm tra transaction đã bị đánh dấu chưa?"** Có, gọi `TransactionAspectSupport.currentTransactionStatus().isRollbackOnly()` trong method transactional. Cách này hữu ích để log sớm, thay vì chờ tới lúc commit mới biết.

**"Vì sao lỗi này hay lọt qua unit test?"** Vì unit test thường mock các repository và service bên trong, không có transaction thật nên không có đánh dấu. Chỉ test tích hợp chạy với transaction manager thật mới thấy, ví dụ `@SpringBootTest` không gắn `@Transactional` ở test class. Gắn `@Transactional` ở test class còn tệ hơn: transaction của test được rollback ở cuối, nên không bao giờ đi tới bước commit để lộ lỗi.

**"`UnexpectedRollbackException` có giữ thông tin về exception gốc không?"** Không. Exception gốc đã bị outer nuốt, nên caller chỉ thấy `UnexpectedRollbackException` mà không có cause trỏ về lỗi thật. Đó là lý do phải dựa vào log để tìm.

### 11.6. Trả lời mẫu

**Bản 30 giây.** *"Một method REQUIRED bên trong ném RuntimeException. Vì nó chỉ tham gia transaction của outer, interceptor của nó không rollback thật mà đánh dấu transaction vật lý chung là rollback-only. Outer bắt exception, chạy tiếp và cố commit. Transaction manager thấy cờ nên rollback, và ném `UnexpectedRollbackException` để báo rằng commit không xảy ra. Cách sửa tùy nghiệp vụ: muốn rollback hết thì đừng bắt; muốn inner độc lập thì dùng REQUIRES_NEW hoặc NESTED; còn lỗi dự kiến thì kiểm tra trước."*

**Bản 2 phút.** *"Khi rollback, transaction manager xét ba nhánh: có savepoint thì rollback về savepoint; là người mở transaction thì rollback thật; còn lại là đang tham gia, và vì `globalRollbackOnParticipationFailure` mặc định bật nên nó chỉ đánh dấu rollback-only, log in ra 'Participating transaction failed - marking existing transaction as rollback-only'.*

*Lúc outer commit, `JpaTransactionManager` gọi commit xuống Hibernate, Hibernate rollback vì cờ, và Spring ném 'Transaction silently rolled back'. Với `DataSourceTransactionManager` thì `commit()` phát hiện cờ trước và tự rollback. Spring ném exception vì caller đã yêu cầu commit, im lặng tức là nói dối.*

*Trường hợp hay gặp nhất ngoài đời là bắt `DataIntegrityViolationException` từ `saveAndFlush`, vì repository cũng tham gia transaction. Trước khi sửa, tôi hỏi lại nghiệp vụ: cần nguyên tử thì bỏ `catch`; audit cần sống sót thì REQUIRES_NEW, có cân nhắc pool; batch JDBC thì NESTED; còn lỗi dự kiến thì kiểm tra trước thay vì dùng exception."*

▶ Chạy thử: `mvn -q -f 04-spring-core/examples/pom.xml test -Dtest=PropagationTest#innerRequiredLoi_outerCatch_unexpectedRollback` — log in `marking existing transaction as rollback-only`; bỏ `try/catch` trong `OuterOrderService.placeAndAudit` thì caller nhận lại lỗi gốc.

📖 Bản full: [Phần 9](../04-spring-core/02-aop-proxy-transaction.md#phần-9-unexpectedrollbackexception--rollback-only)

---

## 12. Isolation level và các anomaly

**Interviewer muốn kiểm tra gì.** "Giải thích dirty read, non-repeatable read, phantom read và isolation level tương ứng" là câu lý thuyết. Câu dùng để phân loại senior là "**lost update** thì isolation nào chặn được, bạn xử lý thế nào?" và "isolation mặc định của Postgres, MySQL là gì?". Interviewer muốn thấy bạn nối được lý thuyết ACID với kiểu code "đọc entity, sửa, save" mà bạn viết hằng ngày.

### 12.1. Bài toán cụ thể

Một tài khoản có số dư 1.000. Hai yêu cầu rút tiền đến cùng lúc, và mỗi yêu cầu chạy đoạn code sau:

```java
@Transactional
public void withdraw(long id, long amount) {
    Account a = repo.findById(id).orElseThrow();      // SELECT balance
    if (a.getBalance() < amount) throw new InsufficientFundsException();
    a.setBalance(a.getBalance() - amount);            // dirty checking → UPDATE lúc commit
}
```

Một yêu cầu rút 300, một yêu cầu rút 500, nên kết quả mong đợi là 200. Kết quả thật trên Postgres với cấu hình mặc định là **500**. Lần rút 300 "biến mất", và ngân hàng mất 300.

### 12.2. Bên trong hoạt động thế nào — đi từng bước

**Isolation là gì?** Isolation là chữ "I" trong ACID. Nó quy định một transaction được nhìn thấy thay đổi của các transaction đang chạy song song tới mức nào. Isolation càng chặt thì càng ít hiện tượng lạ, nhưng càng tốn chi phí.

**Cần nhớ:** dirty read / non-repeatable read / phantom read / lost update, bốn isolation level (+ `Isolation.DEFAULT` của Spring), MVCC, `@Version`, `SELECT ... FOR UPDATE` (`PESSIMISTIC_WRITE`).

Hãy xem chuyện gì xảy ra với bài toán 12.1 ở mức READ COMMITTED, mức mặc định của Postgres:

| Thời điểm | T1 (rút 300) | T2 (rút 500) | Giá trị trong DB |
|---|---|---|---|
| t1 | `SELECT balance` → 1.000 | | 1.000 |
| t2 | | `SELECT balance` → 1.000 | 1.000 |
| t3 | `UPDATE SET balance = 700`, COMMIT | | 700 |
| t4 | | `UPDATE SET balance = 500` (giá trị tính từ 1.000 cũ), COMMIT | **500** |

Đọc timeline: cả hai transaction cùng đọc 1.000 trước khi bên nào kịp ghi. T1 ghi 700 và commit. T2 vẫn đang cầm con số 1.000 cũ trong bộ nhớ, tính ra 500, rồi ghi đè lên 700. Kết quả là bản ghi của T1 bị xóa mất. Hiện tượng này gọi là **lost update**. READ COMMITTED không chặn được nó, vì T2 chỉ đọc dữ liệu đã commit, không vi phạm quy tắc nào của mức này.

**Bốn hiện tượng (anomaly) cần thuộc.** Các isolation level được định nghĩa dựa trên việc chúng chặn được những hiện tượng nào:

- **Dirty read**: đọc dữ liệu mà transaction khác **đã ghi nhưng chưa commit**. Ví dụ T1 đặt số dư về 0 nhưng chưa commit, T2 đọc thấy 0 và từ chối giao dịch, rồi T1 rollback. T2 đã quyết định dựa trên một con số chưa từng thật sự tồn tại.
- **Non-repeatable read**: trong cùng một transaction, đọc **cùng một dòng** hai lần mà ra hai giá trị khác nhau, vì giữa hai lần đọc có transaction khác sửa dòng đó và commit.
- **Phantom read**: chạy **cùng một truy vấn có điều kiện** hai lần, ví dụ `WHERE status = 'OPEN'`, mà lần hai xuất hiện thêm hoặc mất bớt dòng, vì transaction khác đã INSERT hoặc DELETE rồi commit.
- **Lost update**: hai transaction cùng đọc rồi cùng ghi, và bản ghi của bên này đè mất bản ghi của bên kia, như bảng trên.

**Chuẩn SQL định nghĩa 4 isolation level, và enum `Isolation` của Spring có 5 giá trị** (thêm `DEFAULT`). Xếp từ lỏng tới chặt, mỗi mức chặn thêm một hiện tượng so với mức trước:

1. **`DEFAULT`** (mặc định của Spring): không đặt gì, dùng mức mặc định của DB.
2. **`READ_UNCOMMITTED`**: thấy cả dữ liệu chưa commit của transaction khác, nên dirty read xảy ra được. Gần như không ai dùng; Postgres thậm chí coi mức này như READ COMMITTED.
3. **`READ_COMMITTED`**: chỉ thấy dữ liệu đã commit → chặn **dirty read**. Mỗi câu SELECT thấy trạng thái mới nhất đã commit tại thời điểm câu đó chạy.
4. **`REPEATABLE_READ`**: dòng đã đọc thì đọc lại vẫn ra đúng giá trị cũ → chặn thêm **non-repeatable read**.
5. **`SERIALIZABLE`**: kết quả như thể các transaction chạy lần lượt từng cái một → chặn thêm **phantom read** (và lost update).

```java
@Transactional(isolation = Isolation.REPEATABLE_READ)
public Report monthlyReport() { ... }     // hai lần đọc cùng một dòng trong method này luôn ra cùng giá trị
```

Bảng dưới tổng hợp mỗi isolation level chặn được hiện tượng nào:

| Level | Dirty read | Non-repeatable read | Phantom (chuẩn SQL) | Lost update kiểu 12.1 |
|---|---|---|---|---|
| `READ_UNCOMMITTED` | Có thể | Có thể | Có thể | Có thể |
| `READ_COMMITTED` | Chặn | Có thể | Có thể | **Có thể** |
| `REPEATABLE_READ` | Chặn | Chặn | Có thể theo chuẩn | Postgres: T2 bị lỗi `could not serialize access due to concurrent update`; MySQL InnoDB: **vẫn mất** (UPDATE đọc bản mới nhất nhưng giá trị đã tính sẵn từ snapshot cũ) |
| `SERIALIZABLE` | Chặn | Chặn | Chặn | Chặn (một bên lỗi hoặc bị khóa, phải retry) |

Cột cuối đáng đọc kỹ: ở cùng mức REPEATABLE_READ, Postgres và MySQL cho kết quả khác nhau với lost update. Vì vậy không thể chỉ dựa vào tên isolation level mà phải biết DB cụ thể hành xử ra sao.

**Mặc định của từng DB và của Spring.** PostgreSQL, Oracle và SQL Server mặc định **READ COMMITTED**. MySQL InnoDB mặc định **REPEATABLE READ**. Spring mặc định `Isolation.DEFAULT`, nghĩa là **dùng mặc định của DB**. Nếu bạn khai báo mức khác, ở bước "bắt đầu transaction" (mục 8) Spring sẽ gọi `con.setTransactionIsolation(...)` trên connection, và trả lại mức cũ khi transaction xong.

> 📎 **Để tra mã nguồn (không cần thuộc):** việc đặt isolation nằm ở `DataSourceUtils.prepareConnectionForTransaction`, được gọi trong `doBegin`.

Postgres và MySQL đều dùng **MVCC (Multi-Version Concurrency Control)**: DB giữ nhiều phiên bản của mỗi dòng, và mỗi transaction đọc theo một "ảnh chụp" (snapshot) dữ liệu của riêng nó. Nhờ vậy, ở mức REPEATABLE READ, thực tế hai DB này chặn được phần lớn phantom read khi đọc thường, chặt hơn những gì chuẩn SQL yêu cầu.

**Ba cách sửa lost update**, xếp theo thứ tự hay dùng:

```java
// 1. Update nguyên tử: DB tự tuần tự hóa trên row lock, không cần đọc trước
@Modifying @Query("update Account a set a.balance = a.balance - :amt where a.id = :id and a.balance >= :amt")
int withdraw(long id, long amt);                       // trả 0 nghĩa là không đủ tiền

// 2. Optimistic locking: thêm cột version
@Version private long version;                         // UPDATE ... SET balance=?, version=6 WHERE id=? AND version=5
                                                        // T2 cập nhật 0 dòng → ObjectOptimisticLockingFailureException → retry

// 3. Pessimistic locking: khóa dòng khi đọc
@Lock(LockModeType.PESSIMISTIC_WRITE) Optional<Account> findById(long id);   // SELECT ... FOR UPDATE, T2 chờ T1
```

Mỗi cách giải theo một hướng khác nhau:

- **Update nguyên tử** bỏ hẳn bước "đọc rồi tính trong Java". Phép trừ được làm ngay trong câu SQL, và DB tự xếp hàng hai câu UPDATE trên cùng một dòng nhờ row lock. Điều kiện `balance >= :amt` thay cho phép kiểm tra số dư. Nếu số dòng được cập nhật là 0 thì nghĩa là không đủ tiền.
- **Optimistic locking** ("lạc quan") cho phép cả hai cùng đọc, nhưng phát hiện xung đột lúc ghi. Mỗi dòng có thêm một cột `version`. Câu UPDATE chỉ thành công nếu `version` vẫn là giá trị đã đọc. T2 đọc version 5, nhưng T1 đã tăng nó lên 6, nên UPDATE của T2 khớp 0 dòng và Spring ném exception. T2 phải thử lại từ đầu.
- **Pessimistic locking** ("bi quan") khóa dòng ngay lúc đọc bằng `SELECT ... FOR UPDATE`. T2 phải chờ T1 commit xong rồi mới đọc được, và lúc đó nó đọc thấy giá trị mới là 700.

### 12.3. Vì sao thiết kế như vậy — trade-off

**Vì sao không luôn dùng SERIALIZABLE cho an toàn?** Vì nó đổi tính đúng đắn lấy thông lượng. Tùy DB, SERIALIZABLE hoặc dùng nhiều lock hơn, hoặc hủy nhiều transaction hơn (Postgres dùng kỹ thuật SSI, Serializable Snapshot Isolation: không khóa trước mà để các transaction chạy song song trên snapshot, theo dõi xem chúng có đọc và ghi chồng lên nhau theo kiểu không thể xếp thành một thứ tự tuần tự không, và nếu có thì hủy một bên bằng lỗi serialization). Vì vậy code **bắt buộc phải có retry**, và thông lượng giảm mạnh khi tải cao. Đa số hệ thống giữ READ COMMITTED, và xử lý các **điểm nóng** bằng locking tường minh.

**Optimistic hay pessimistic?** Optimistic (`@Version`) không giữ lock nào, hợp khi xung đột hiếm, ví dụ sửa hồ sơ khách hàng. Cái giá là phải retry, và người dùng đôi khi gặp thông báo "dữ liệu đã bị người khác sửa". Pessimistic (`FOR UPDATE`) hợp khi xung đột xảy ra thường xuyên trên cùng một dòng, ví dụ số dư ví đang nóng hay tồn kho trong flash sale. Cái giá là các thread phải chờ nhau, có nguy cơ deadlock, và transaction phải thật ngắn. Còn update nguyên tử là lựa chọn tốt nhất khi logic diễn đạt được bằng một câu SQL.

> 💡 **Liên hệ .NET**: `TransactionScope` mặc định là **Serializable**, còn Spring dùng mặc định của DB, thường là READ COMMITTED. Code chuyển từ .NET sang mà ngầm dựa vào Serializable sẽ đột nhiên có race condition. Trong EF Core, `[ConcurrencyCheck]` hoặc cột `rowversion` tương ứng với `@Version`.

### 12.4. Khi chạy thật (production): lỗi hay gặp, triệu chứng, cách phát hiện, cách sửa

**Sự cố 1: tồn kho âm trong flash sale.** Triệu chứng là số đơn bán ra lớn hơn số tồn kho, và log không có lỗi nào. Để chẩn đoán, tìm các đoạn code "đọc, kiểm tra, rồi ghi" trên cùng một dòng nóng. Tái hiện bằng test cho 50 thread cùng mua một sản phẩm chỉ còn 10. Sửa bằng một câu update nguyên tử `UPDATE product SET stock = stock - 1 WHERE id = ? AND stock > 0`, rồi kiểm tra số dòng được cập nhật.

**Sự cố 2: `@Version` gây lỗi hàng loạt khi tải cao.** `ObjectOptimisticLockingFailureException` tăng vọt trên một dòng nóng, ví dụ một bản ghi cấu hình chung hay số dư tài khoản tổng. Optimistic locking không hợp với chỗ xung đột liên tục, vì gần như lần nào cũng phải retry. Hãy chuyển sang update nguyên tử hoặc pessimistic, hoặc thiết kế lại (ghi theo sự kiện rồi cộng dồn sau).

**Sự cố 3: isolation đã khai báo nhưng không có tác dụng.** `@Transactional(isolation = SERIALIZABLE)` nằm trên một method được gọi từ một transaction READ COMMITTED có sẵn. Method này chỉ tham gia transaction cũ, nên isolation của nó **bị bỏ qua mà không báo gì** (mục 10). Bật `validateExistingTransaction` để lộ lỗi, hoặc đặt isolation ở method **mở** transaction.

### 12.5. Chuỗi follow-up interviewer hay hỏi tiếp

**"MVCC là gì?"** Multi-Version Concurrency Control: DB giữ nhiều phiên bản của cùng một dòng, và mỗi transaction đọc phiên bản phù hợp với snapshot của nó. Nhờ vậy **đọc không chặn ghi, và ghi không chặn đọc**. Ở READ COMMITTED, mỗi câu lệnh lấy một snapshot mới. Ở REPEATABLE READ, cả transaction dùng chung một snapshot lấy từ đầu.

**"`SELECT ... FOR UPDATE` khác `@Version` ở điểm nào khi có xung đột?"** `FOR UPDATE` làm T2 **chờ**, rồi đọc được giá trị mới (700) và tính đúng. `@Version` để T2 chạy tới cuối rồi mới **thất bại** lúc ghi, và bạn phải retry cả use case.

**"Lỗi optimistic lock có nên retry bằng `@Retryable` không?"** Có, nhưng retry phải nằm **ngoài** transaction (mục 6), để mỗi lần thử là một transaction mới, đọc lại dữ liệu mới. Retry bên trong transaction cũ chỉ lặp lại đúng lỗi đó.

**"Nên đặt isolation ở đâu?"** Ở method service mở transaction, và chỉ khi có lý do cụ thể; mặc định cứ để DB quyết định. Isolation được áp dụng cho **connection**, nên Spring phải đặt lại mức cũ trước khi trả connection về pool. Vì vậy đổi isolation thường xuyên có một chi phí nhỏ.

### 12.6. Trả lời mẫu

**Bản 30 giây.** *"Dirty read là đọc dữ liệu chưa commit, READ_COMMITTED chặn được. Non-repeatable read là đọc lại một dòng mà ra giá trị khác, REPEATABLE_READ chặn được. Phantom là chạy lại truy vấn mà thấy thêm dòng mới; theo chuẩn SQL chỉ SERIALIZABLE chặn, nhưng nhờ MVCC, ở REPEATABLE_READ thực tế đã chặn được phần lớn. Spring mặc định dùng isolation của DB: Postgres là READ COMMITTED, MySQL là REPEATABLE READ. Lost update thì READ_COMMITTED không chặn, tôi xử lý bằng update nguyên tử, `@Version` hoặc `SELECT FOR UPDATE`."*

**Bản 2 phút.** *"Lấy ví dụ rút tiền: hai transaction cùng đọc 1.000, một bên ghi 700, một bên ghi 500, kết quả là 500. Đó là lost update, và READ COMMITTED không chặn được vì mỗi bên chỉ đọc dữ liệu đã commit. Ở REPEATABLE READ, Postgres sẽ hủy bên thứ hai với lỗi serialization, nhưng MySQL vẫn để mất, nên không thể dựa vào isolation một cách mù quáng.*

*Tôi giữ mặc định READ COMMITTED và xử lý các điểm nóng một cách tường minh. Nếu diễn đạt được bằng một câu SQL thì dùng update nguyên tử có điều kiện. Xung đột hiếm thì dùng `@Version` kèm retry bên ngoài transaction. Xung đột dày thì dùng `PESSIMISTIC_WRITE` với transaction thật ngắn. Cần nhớ isolation chỉ áp dụng khi mở transaction mới: method REQUIRED tham gia transaction có sẵn thì isolation của nó bị bỏ qua."*

📖 Bản full: [Phần 7](../04-spring-core/02-aop-proxy-transaction.md#phần-7-isolation-level-và-các-hiện-tượng-đọc)

---

## 13. Khi nào Transactional không chạy

**Interviewer muốn kiểm tra gì.** "Transaction của tôi không rollback, vì sao?" là câu tổng hợp của cả nửa sau file này. Interviewer muốn thấy bạn có một **danh sách kiểm tra** xếp theo khả năng xảy ra, và hiểu gốc rễ của từng mục (proxy, rollback rule, ThreadLocal). Có hai điểm dùng để phân loại senior: method `final` gây **NullPointerException**, và code `@Async` hay thread khác chạy **trước khi commit**.

### 13.1. Bài toán cụ thể

```java
@Service
public class OrderService {
    private final OrderRepository repo;
    private final NotificationService notifier;          // có method @Async

    @Transactional
    public final void placeOrder(Order o) {              // (1) final
        repo.save(o);                                    // NullPointerException: repo là null?!
        notifier.sendConfirmationAsync(o.getId());       // (2) thread khác đọc đơn hàng
    }
}
```

Đoạn code này có hai lỗi độc lập. Lỗi (1): `NullPointerException` ở dòng `repo.save`, dù constructor injection chắc chắn đã gán `repo`. Lỗi (2), chỉ lộ ra sau khi bỏ `final`: thỉnh thoảng email xác nhận báo "order not found", và không tái hiện được trên máy dev.

### 13.2. Bên trong hoạt động thế nào — đi từng bước

**Cần nhớ:** danh sách kiểm tra 10 nguyên nhân (gốc rễ: proxy, rollback rule, ThreadLocal), method `final` + Objenesis → NPE, `@TransactionalEventListener(phase = AFTER_COMMIT)`, Transactional Outbox.

**Có 10 trường hợp `@Transactional` "không chạy" hoặc chạy không như mong đợi, chia theo 3 gốc rễ.** Đây là danh sách để đọc ra khi bị hỏi; mỗi dòng có một đoạn code tối thiểu gây ra lỗi. Phần phân tích sâu hai trường hợp khó nhất (số 4 và số 8) nằm ngay sau danh sách. Bảng ở cuối 13.2 liệt kê lại cùng các trường hợp này, nhưng xếp theo thứ tự **nên kiểm tra khi debug** (hay gặp nhất trước), gộp tách hơi khác (ví dụ gộp `private`/`static`/`final` thành một dòng) và kèm cách phát hiện nhanh, nên số thứ tự ở đó khác ở đây.

*Gốc rễ thứ nhất: lời gọi không đi qua proxy, hoặc không có proxy.*

1. **Self-invocation**: method gọi method `@Transactional` khác trong cùng class (mục 7).
   ```java
   public void importAll() { importOne(o); }        // this.importOne → bỏ qua proxy
   ```
2. **Bean không do Spring tạo**: bạn tự `new`, nên không có proxy nào bọc ngoài.
   ```java
   new OrderService(repo).placeOrder(o);             // object thường, @Transactional chỉ là chữ
   ```
3. **Method `private` hoặc `static`**: proxy không override được, Spring bỏ qua mà không báo.
   ```java
   @Transactional private void save(Order o) { ... }
   ```
4. **Method `final`**: không những không có transaction, mà còn gây NPE (phân tích ngay dưới).
   ```java
   @Transactional public final void placeOrder(Order o) { repo.save(o); }   // repo == null
   ```
5. **Gọi trong `@PostConstruct`**: lúc đó proxy chưa được tạo (mục 1).
   ```java
   @PostConstruct void init() { importDefaultOrders(); }
   ```
6. **Bean bị tạo quá sớm**, trước khi trạm tạo proxy sẵn sàng, thường vì một `BeanPostProcessor` phụ thuộc vào nó (mục 1, log "not eligible for auto-proxying").

*Gốc rễ thứ hai: rollback rule.*

7. **Checked exception, hoặc exception bị nuốt**: transaction commit thay vì rollback (mục 9).
   ```java
   @Transactional void a() throws IOException { repo.save(x); throw new IOException(); }   // commit
   ```

*Gốc rễ thứ ba: transaction gắn với thread (ThreadLocal), và các yếu tố bên ngoài.*

8. **Code chạy trên thread khác** (`@Async`, `CompletableFuture`, `parallelStream`): thread đó không thấy transaction của thread gọi, và có thể đọc dữ liệu trước khi commit (phân tích ngay dưới).
   ```java
   CompletableFuture.runAsync(() -> stockRepo.decrease(id));   // chạy ngoài transaction
   ```
9. **Dùng nhầm transaction manager** khi có nhiều DataSource: transaction mở trên DB này, SQL chạy trên DB kia (mục 8.4).
10. **DB hoặc annotation không đúng**: bảng MySQL dùng engine MyISAM (không hỗ trợ transaction), hoặc import nhầm `jakarta.transaction.Transactional` rồi tìm mãi không thấy `readOnly`, `isolation`.

**Lỗi (1): method `final` chạy trên chính instance proxy.** Để hiểu vì sao `repo` lại `null`, cần nhớ lại hai chi tiết từ mục 6: proxy CGLIB là class con, và instance proxy được tạo bằng Objenesis mà không chạy constructor. Ghép hai chi tiết đó với từ khóa `final`, ta có chuỗi sự kiện sau:

| Bước | Chuyện gì xảy ra |
|---|---|
| 1 | Spring tạo proxy CGLIB `OrderService$$SpringCGLIB$$0 extends OrderService` bằng **Objenesis**. Constructor không chạy, nên field `repo` và `notifier` của **instance proxy** đều là `null` (mục 6). |
| 2 | Bình thường điều này không sao: proxy override mọi method và chuyển lời gọi sang **target**, object có đầy đủ field. |
| 3 | Nhưng `placeOrder` là `final`, nên CGLIB không override được. Controller gọi `orderService.placeOrder(o)` trên proxy, và JVM chạy **bản gốc của method ngay trên instance proxy**. |
| 4 | Trong bản gốc, `this.repo` với `this` là proxy cho ra `null`, nên gặp **NPE**. Và tất nhiên cũng không có transaction nào. |

`ProxyTypeTest` cho thấy đúng hiện tượng này: interceptor chỉ thấy các method thường, không thấy method `final` (`các lời gọi interceptor thấy: [send] (thiếu 'version' vì method final)`). Đây là bẫy rất thật với **Kotlin**, nơi class và method mặc định đều là `final`. Cần plugin `kotlin-spring` (all-open) để tự mở chúng.

**Lỗi (2): transaction nằm trong ThreadLocal, thread khác không thấy.** `sendConfirmationAsync` có `@Async`, nên nó chạy trên một thread khác, với connection riêng. Còn đơn hàng vừa `save` vẫn nằm trong transaction chưa commit của thread request. Bảng dưới đây là một thứ tự chạy có thể xảy ra:

| Thời điểm | Thread `http-exec-1` (T1 trên C1) | Thread `task-1` (`@Async`, connection C2) |
|---|---|---|
| t1 | `INSERT order 42` (chưa commit) | |
| t2 | `sendConfirmationAsync(42)`: đẩy task vào queue, đi tiếp | |
| t3 | | Nhận task ngay, `SELECT * FROM orders WHERE id = 42` trên C2, READ COMMITTED: **không thấy** → "order not found" |
| t4 | Method return → COMMIT T1 | |

Thread `task-1` đọc đơn 42 ở t3, trước khi T1 commit ở t4, nên không thấy gì. Thread nào nhanh hơn sẽ quyết định kết quả, nên lỗi xuất hiện ngẫu nhiên. Còn một vấn đề nữa: nếu T1 rollback sau đó, email đã gửi đi không rút lại được. Cách sửa là chỉ khởi chạy việc async **sau khi commit**:

```java
@Transactional
public void placeOrder(Order o) {
    repo.save(o);
    events.publishEvent(new OrderPlaced(o.getId()));     // chưa làm gì ngay
}

@Component
class OrderNotifications {
    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)   // chạy sau COMMIT, trên thread khác
    void on(OrderPlaced e) { notifier.sendConfirmation(e.orderId()); }
}
```

Trong bản sửa, `placeOrder` chỉ publish một event. Listener có `@TransactionalEventListener(phase = AFTER_COMMIT)` nên Spring giữ event lại, và chỉ gọi listener sau khi T1 commit thành công. Nếu T1 rollback, listener không bao giờ chạy, nên không có email nào gửi nhầm. `@Async` đặt thêm trên listener để việc gửi email không làm chậm thread request.

**Danh sách kiểm tra đầy đủ**, theo thứ tự nên nghĩ tới. Mỗi dòng đều đã được giải thích ở một mục trước, cột "Gốc rễ" nhắc lại nguyên nhân:

| # | Nguyên nhân | Gốc rễ | Cách phát hiện nhanh |
|---|---|---|---|
| 1 | **Self-invocation** (mục 7) | Gọi qua `this`, không qua proxy | Log TRACE không có `Getting transaction for [X.method]` |
| 2 | **Checked exception** hoặc **exception bị nuốt** (mục 9) | Rollback rule mặc định; interceptor không thấy exception | Log DEBUG `Initiating transaction commit` ngay sau lỗi |
| 3 | **Bean không do Spring quản lý** (`new OrderService(...)`) | Không có proxy | `AopUtils.isAopProxy(bean)` = false |
| 4 | **Method `private`/`static`/`final`** | Proxy không override được; `final` còn gây NPE | Đọc chữ ký method; Spring bỏ qua im lặng |
| 5 | **Gọi trong `@PostConstruct`** (mục 1) | Proxy chưa có, và là self-invocation | |
| 6 | **Bean bị tạo quá sớm** (mục 1) | Không qua auto-proxy creator | Log "not eligible for auto-proxying" |
| 7 | **Thread khác** (`@Async`, `CompletableFuture`, `parallelStream`) | ThreadLocal | `isActualTransactionActive()` = false trong thread đó |
| 8 | **Nhiều transaction manager, dùng nhầm** (mục 8) | Transaction mở trên DataSource khác | Log tên manager |
| 9 | **DB không hỗ trợ transaction** (bảng MySQL MyISAM) | Engine | `SHOW TABLE STATUS` |
| 10 | **Import nhầm `jakarta.transaction.Transactional`** khi cần `readOnly`/`isolation` | Annotation khác | Đọc import |

**Còn method `protected` và package-private thì sao?** Câu trả lời đã đổi theo phiên bản. Từ **Spring 6.0**, cấu hình transaction mặc định tắt giới hạn "chỉ đọc `@Transactional` trên method public". Vì vậy method `protected` và package-private **có** transaction khi dùng CGLIB proxy. Trước Spring 6, chúng bị bỏ qua. `TransactionalLimitationsTest` in đúng điều đó: `private @Transactional -> transaction active = false`, `package-private @Transactional (Spring 6) -> transaction active = true`. Method `private` thì vẫn không chạy, vì CGLIB không override được method private.

> 📎 **Để tra mã nguồn (không cần thuộc):** `ProxyTransactionManagementConfiguration` tạo `new AnnotationTransactionAttributeSource(false)`, tức cờ `publicMethodsOnly = false`.

### 13.3. Vì sao thiết kế như vậy — trade-off

**Mọi mục trong danh sách đều là hệ quả của ba quyết định thiết kế đã phân tích.** Thứ nhất, **proxy runtime** thay vì sửa bytecode (mục 6): đơn giản, nhưng không chặn được lời gọi nội bộ, method `final`, method `private`. Thứ hai, **rollback rule kiểu EJB** (mục 9). Thứ ba, **ThreadLocal** để code không phải truyền connection (mục 8). Nếu thật sự cần transaction trên method private, method final, hay lời gọi nội bộ, phương án kỹ thuật là chuyển sang AspectJ mode, nhưng thường cách đúng là thiết kế lại code.

Vì sao Spring **bỏ qua im lặng** thay vì báo lỗi khi gặp `@Transactional` trên method `private` hoặc `final`? Vì annotation có thể nằm trên interface hoặc trên một class cha dùng chung, và vào lúc tạo proxy, Spring không phải lúc nào cũng xác định được ý định của người viết.

**Đừng làm I/O chậm trong transaction.** Ví dụ gọi HTTP sang cổng thanh toán mất 2 giây bên trong một method `@Transactional`. Có ba hậu quả. Connection bị giữ suốt 2 giây đó, nên chỉ vài chục request đồng thời là cạn pool, và cả những API không liên quan cũng bị treo. Row lock bị giữ lâu, làm các transaction khác phải chờ. Và các tác dụng phụ ra bên ngoài như email đã gửi thì không rollback được.

Pattern đúng gồm ba bước: chuẩn bị dữ liệu và gọi các hệ thống bên ngoài **trước**; mở một transaction **ngắn** chỉ để ghi DB; và làm những việc ra bên ngoài **sau khi commit**, bằng `AFTER_COMMIT` hoặc **Transactional Outbox**. Outbox nghĩa là trong cùng transaction, ghi thêm một bản ghi "cần gửi" vào một bảng outbox; một tiến trình khác đọc bảng đó và gửi đi. Vì bản ghi outbox nằm chung transaction với dữ liệu nghiệp vụ, hai thứ luôn cùng được lưu hoặc cùng mất.

Một điểm liên quan: `spring.jpa.open-in-view` mặc định là `true`, giữ `EntityManager` (và có thể cả connection) mở suốt cả request, kể cả lúc render response. Với REST API, nên đặt nó là `false`.

### 13.4. Khi chạy thật (production): lỗi hay gặp, triệu chứng, cách phát hiện, cách sửa

**Sự cố 1: NPE "không thể xảy ra" sau khi chuyển một service sang Kotlin.** Field chắc chắn đã được inject, stack trace chỉ vào dòng đầu tiên dùng field đó, và frame ngay phía trên là `OrderService$$SpringCGLIB$$0`. Frame đó là dấu hiệu method đang chạy trên instance proxy, đúng như lỗi (1) ở 13.2. Sửa bằng cách bỏ `final` (Java) hoặc thêm plugin `kotlin-spring` (Kotlin).

**Sự cố 2: consumer async thỉnh thoảng báo "order not found".** Để chẩn đoán, so timestamp trong log của thread async với dòng log `Committing` của transaction chính. Bạn sẽ thấy thread async đọc dữ liệu **trước** thời điểm commit vài mili giây. Sửa như ở 13.2. Nếu việc async bắt buộc phải chạy, kể cả khi ứng dụng sập ngay sau commit, hãy dùng Outbox thay vì event trong bộ nhớ, vì event trong bộ nhớ sẽ mất khi tiến trình chết.

**Sự cố 3: `LazyInitializationException` trong thread async.** Bạn truyền một entity có quan hệ lazy sang method `@Async`. Khi thread mới truy cập quan hệ đó, session Hibernate đã đóng hoặc không gắn với thread này. Sửa bằng cách truyền **id** sang thread khác rồi nạp lại entity trong transaction của thread đó, hoặc truyền một DTO đã nạp đủ dữ liệu.

### 13.5. Chuỗi follow-up interviewer hay hỏi tiếp

**"Đặt cả `@Async` và `@Transactional` trên cùng một method có được không?"** Được. Proxy đẩy việc sang thread mới trước, rồi transaction được mở **bên trong thread mới**, độc lập với caller. Caller không chờ kết quả, và không chung transaction.

**"Virtual threads của Java 21 có thay đổi chuyện transaction không lan sang thread khác không?"** Không. Mỗi virtual thread có ThreadLocal riêng, nên transaction vẫn gắn với thread đang chạy method. Thêm một lưu ý: transaction giữ connection, nên dù bạn chạy hàng nghìn virtual thread, số transaction chạy đồng thời vẫn bị giới hạn bởi kích thước pool.

**"Vì sao từ Spring 6 method `protected` chạy được với CGLIB, còn JDK proxy thì không?"** Vì JDK proxy chỉ chặn được method của interface, mà method của interface luôn là public. Còn CGLIB tạo class con, nên override được cả `protected` và package-private (class con được sinh ra trong cùng package). Vì vậy Spring 6 cho phép.

**"`@Transactional` đặt trên interface có chạy không?"** Với CGLIB (mặc định của Boot), Spring 6 vẫn tìm annotation trên interface khi xác định thuộc tính transaction, nên chạy được. Nhưng khuyến nghị chính thức là đặt trên class implement, để không phụ thuộc vào loại proxy.

**"Làm sao viết test bảo đảm một method thật sự có transaction?"** Gọi `TransactionSynchronizationManager.isActualTransactionActive()` bên trong method (như `TxProbe` làm). Hoặc viết test tích hợp kiểm tra kết quả trong DB sau khi có lỗi, như `SelfInvocationTransactionTest` đếm số bản ghi. Đừng gắn `@Transactional` lên test class khi cần kiểm tra commit thật.

### 13.6. Trả lời mẫu

**Bản 30 giây.** *"Tôi kiểm tra theo thứ tự. Gọi nội bộ trong cùng class thì không qua proxy. Exception là checked hoặc bị nuốt thì commit. Bean tự `new` thì không có proxy. Method private, static, final thì proxy không override được, trong đó final còn gây NPE vì method chạy trên instance proxy có field null. Gọi trong `@PostConstruct`, hoặc bean bị tạo sớm, cũng không có proxy. Ngoài ra transaction nằm trong ThreadLocal nên không lan sang `@Async` hay `CompletableFuture`, và code async có thể chạy trước khi commit; tôi dùng `@TransactionalEventListener(AFTER_COMMIT)` để xử lý."*

**Bản 2 phút.** *"Gần như mọi lý do đều quy về ba quyết định thiết kế.*

*Thứ nhất là proxy runtime: chỉ lời gọi đi qua proxy, trên method override được, mới có transaction. Vì vậy self-invocation, object tự `new`, method private, static, final, gọi trong `@PostConstruct`, và bean bị tạo trước auto-proxy creator đều không có transaction. Riêng `final` nguy hiểm nhất: CGLIB tạo instance proxy bằng Objenesis mà không chạy constructor, nên method final chạy code gốc trên chính proxy với field null, gây NPE. Từ Spring 6, method protected và package-private thì chạy được với CGLIB.*

*Thứ hai là rollback rule: checked exception và exception bị nuốt đều dẫn tới commit.*

*Thứ ba là ThreadLocal: thread khác không chung transaction. Thread async đọc dữ liệu trước khi commit sẽ không thấy gì, và rollback không thu hồi được email đã gửi. Tôi đưa việc async ra sau commit bằng `@TransactionalEventListener(AFTER_COMMIT)` hoặc Outbox. Ngoài ra tôi giữ transaction ngắn, không gọi HTTP bên trong, và tắt open-in-view."*

▶ Chạy thử: `mvn -q -f 04-spring-core/examples/pom.xml test -Dtest=TransactionalLimitationsTest` — `@Transactional` trên method `private` vô tác dụng, package-private có tác dụng từ Spring 6; thêm `final` vào `publicTx()` để thấy transaction biến mất. Thêm `-Dtest=AsyncSelfInvocationTest` để thấy `@Async` qua proxy chạy trên `task-1`.

📖 Bản full: [Phần 10](../04-spring-core/02-aop-proxy-transaction.md#phần-10-giới-hạn-của-transactional-private-final-thread-khác-async)

---

## Các câu hỏi nhanh

**Q1. `@Component` và `@Bean` khác nhau thế nào, khi nào dùng cái nào?** `@Component` (cùng các biến thể `@Service`, `@Repository`, `@Controller`) đặt trên class do bạn viết, để component scan tự phát hiện và đăng ký bean. `@Bean` đặt trên một method trong class cấu hình. Nó dùng khi class không phải của bạn (như `HikariDataSource` hay client của một SDK), hoặc khi việc tạo bean cần logic riêng (ví dụ chọn implementation theo property). Cả hai đều sinh ra `BeanDefinition` và đi qua cùng một lifecycle. Lưu ý: component scan chỉ quét package của class `@SpringBootApplication` và các package con của nó. Service đặt ở một package "anh em" sẽ không được quét, và gây `NoSuchBeanDefinitionException`.

**Q2. `@Repository` có gì khác `@Service`?** Ngoài khác biệt về ngữ nghĩa, `@Repository` còn được một BPP riêng bọc proxy (nói được tên `PersistenceExceptionTranslationPostProcessor` là điểm cộng). Proxy này dịch exception của JPA, Hibernate hay JDBC thành hệ exception `DataAccessException` của Spring (ví dụ `DataIntegrityViolationException`). Nhờ vậy tầng service chỉ cần bắt một loại exception thống nhất, không phụ thuộc vào công nghệ lưu trữ. `@Service` và `@Controller` không thêm hành vi nào ở tầng core (riêng `@Controller` được Spring MVC nhận diện làm handler).

**Q3. `@Lazy` dùng khi nào?** Đặt trên class: bean không được tạo lúc khởi động mà vào lần đầu được cần tới. Cách này giảm thời gian khởi động, nhưng bean đó mất tính fail-fast. Đặt tại injection point: Spring inject một proxy lười, và bean thật chỉ được tra vào lần đầu gọi method. Đây là cách phá vòng lặp constructor (mục 4). Còn `spring.main.lazy-initialization=true` áp lazy cho toàn bộ ứng dụng, hợp với môi trường dev hơn production.

**Q4. `@Profile` và `@Conditional` khác nhau thế nào?** `@Profile("prod")` là một trường hợp riêng của `@Conditional`: bean chỉ được đăng ký khi profile tương ứng đang bật. `@Conditional` tổng quát hơn, cho phép điều kiện bất kỳ, và Boot xây toàn bộ auto-configuration trên các biến thể của nó như `@ConditionalOnClass`, `@ConditionalOnMissingBean`, `@ConditionalOnProperty`. Điều kiện được đánh giá ở pha đọc `BeanDefinition`, trước khi tạo bean. Đó chính là một lý do cần tách bản vẽ khỏi bean (mục 1).

**Q5. `@EventListener` chạy đồng bộ hay bất đồng bộ?** Mặc định là **đồng bộ**: listener chạy trên cùng thread và trong cùng transaction với người publish, và nếu listener ném exception thì exception lan về người publish. Muốn chạy bất đồng bộ thì thêm `@Async` (và bật `@EnableAsync`). Muốn chạy sau khi commit thì dùng `@TransactionalEventListener`, mặc định có `phase = AFTER_COMMIT`. Lưu ý: nếu event được publish khi không có transaction nào, listener này mặc định **không chạy**, trừ khi đặt `fallbackExecution = true`.

**Q6. `FactoryBean` khác `BeanFactory` thế nào?** `BeanFactory` là container. `FactoryBean<T>` là một bean đặc biệt: container không dùng chính nó, mà gọi `getObject()` của nó để lấy bean thật. Nó dùng khi việc tạo object phức tạp. Ví dụ Spring Data dùng một `FactoryBean` riêng để sinh implementation cho interface repository của bạn. `getBean("x")` trả về object do factory tạo ra, còn `getBean("&x")` trả về chính factory.

**Q7. Executor mặc định của `@Async` trong Spring Boot là gì?** Boot tự cấu hình một `ThreadPoolTaskExecutor`, với thread tên `task-1`, `task-2`..., cấu hình qua `spring.task.execution.pool.*`. Từ Boot 3.2, nếu bật `spring.threads.virtual.enabled=true` thì executor dùng virtual thread. Nếu không có Boot, Spring rơi về `SimpleAsyncTaskExecutor`, executor tạo một thread mới cho mỗi task, rất nguy hiểm khi tải cao. Trong production nên khai báo một executor riêng, có giới hạn queue và đặt tên thread rõ ràng.

**Q8. Khi nào dùng `TransactionTemplate` thay cho `@Transactional`?** Khi cần ranh giới transaction tường minh bên trong một method: nhiều transaction nhỏ trong một vòng lặp batch, transaction chỉ bao một phần method, cần tránh self-invocation, hoặc cần transaction trong `@PostConstruct`. Luôn tạo một instance riêng nếu cần đổi propagation hay isolation, vì bean `TransactionTemplate` của Boot được dùng chung. Ở mức thấp hơn nữa là gọi trực tiếp `PlatformTransactionManager.getTransaction/commit/rollback`, nhưng hiếm khi cần.

**Q9. `@Order` có liên quan tới thứ tự khởi tạo bean không?** Không. `@Order` chỉ quyết định thứ tự phần tử trong `List<T>` được inject, thứ tự advisor trong proxy, và thứ tự listener. Thứ tự **khởi tạo** bean do đồ thị phụ thuộc quyết định: bean được inject vào bean khác sẽ được tạo trước. Muốn ép thứ tự giữa hai bean không inject nhau thì dùng `@DependsOn`, nhưng đó thường là dấu hiệu có một phụ thuộc ngầm cần làm rõ.

**Q10. Nên dùng `ApplicationContextAware` hay inject `ApplicationContext`?** Cả hai đều cho bean truy cập container, và inject `ApplicationContext` qua constructor gọn hơn. Nhưng nếu dùng nó để gọi `getBean` trong code nghiệp vụ thì đó là service locator. Hầu hết trường hợp nên inject `ObjectProvider<T>` hoặc `Map<String, T>` thay thế.

**Q11. Spring tắt ứng dụng thế nào (graceful shutdown)?** Khi JVM nhận SIGTERM, shutdown hook gọi `context.close()`. Context publish `ContextClosedEvent`, rồi dừng các `SmartLifecycle` theo từng phase. Trong đó web server ngừng nhận request mới; với `server.shutdown=graceful` (mặc định từ Boot 3.4), server chờ các request đang chạy hoàn tất, tối đa trong `spring.lifecycle.timeout-per-shutdown-phase`, mặc định 30 giây. Cuối cùng context destroy các singleton theo thứ tự ngược với thứ tự phụ thuộc. Prototype không được destroy.

**Q12. `@Cacheable` có những bẫy gì giống `@Transactional`?** Vì cùng chạy bằng proxy, gọi nội bộ thì không cache, và method `private` hay `final` cũng không cache. Ngoài ra có hai bẫy riêng. Key mặc định được sinh từ tham số, nên mọi method không tham số dùng chung một key. Và với cache trong bộ nhớ, mọi caller nhận về **cùng một object**, nên sửa object đó là sửa luôn dữ liệu nằm trong cache.

**Q13. Đặt `@Transactional(readOnly = true)` trên class service rồi ghi đè ở các method ghi có phải pattern tốt không?** Có, đó chính là cách repository mặc định của Spring Data JPA làm. Mặc định mọi method đều read-only (tắt flush và dirty checking, có thể định tuyến sang replica), còn các method ghi khai báo `@Transactional` riêng. Nhớ rằng annotation trên method thay thế hoàn toàn annotation trên class cho method đó, không gộp lại.

---

## Tự kiểm tra

Đọc từng câu, tự trả lời thành tiếng trong 1–2 phút, rồi mới mở mục tương ứng để so.

1. Kể 4 bước khởi động container và chỉ ra bước nào tạo bean nghiệp vụ; bean bị tạo trước bước 2 thì mất gì? → [mục 1.2](#12-bên-trong-hoạt-động-thế-nào--đi-từng-bước)
2. Vì sao trong constructor field `@Autowired` là `null`, và vì sao gọi method `@Transactional` trong `@PostConstruct` không có transaction? → [mục 1.2](#12-bên-trong-hoạt-động-thế-nào--đi-từng-bước)
3. BFPP khác BPP thế nào; vì sao `@Bean` trả về BFPP phải `static`; log "not eligible for auto-proxying" nghĩa là gì? → [mục 1.4](#14-khi-chạy-thật-production-lỗi-hay-gặp-triệu-chứng-cách-phát-hiện-cách-sửa)
4. Nêu năm lý do chọn constructor injection, mỗi lý do kèm cơ sở kỹ thuật. → [mục 2.3](#23-vì-sao-thiết-kế-như-vậy--trade-off)
5. Hai bean cùng kiểu, một `@Primary`, injection point có `@Qualifier` chỉ bean kia: Spring chọn bean nào, vì sao? → [mục 2.2](#22-bên-trong-hoạt-động-thế-nào--đi-từng-bước)
6. Vẽ timeline race condition của field `discount` trong singleton. → [mục 3.2](#32-bên-trong-hoạt-động-thế-nào--đi-từng-bước)
7. Inject prototype vào singleton: chuyện gì xảy ra, ba cách giải và vì sao scoped proxy sai với prototype? → [mục 3.2](#32-bên-trong-hoạt-động-thế-nào--đi-từng-bước)
8. Trace three-level cache với A có `@Transactional`; vì sao cần tầng 3? → [mục 4.2](#42-bên-trong-hoạt-động-thế-nào--đi-từng-bước)
9. Vì sao vòng lặp constructor không giải được, và Boot 2.6 cấm vòng lặp field bằng cơ chế nào? → [mục 4.2](#42-bên-trong-hoạt-động-thế-nào--đi-từng-bước)
10. `@Configuration` gọi `dataSource()` ba lần ra mấy pool? Lite mode thì sao? Vì sao CGLIB ở đây chặn được gọi nội bộ? → [mục 5.2](#52-bên-trong-hoạt-động-thế-nào--đi-từng-bước)
11. Proxy chọn JDK hay CGLIB theo điều kiện nào; vì sao Boot mặc định CGLIB? → [mục 6.2](#62-bên-trong-hoạt-động-thế-nào--đi-từng-bước)
12. Trace chuỗi interceptor (mỗi bước gọi `proceed()`) với một aspect `@Order(1)` và `TransactionInterceptor`; retry nên nằm trong hay ngoài transaction? → [mục 6.2](#62-bên-trong-hoạt-động-thế-nào--đi-từng-bước)
13. Giải thích ví dụ `importOrders/importOne` và vì sao CGLIB (class con) vẫn bị self-invocation. → [mục 7.2](#72-bên-trong-hoạt-động-thế-nào--đi-từng-bước)
14. Spring cất connection của transaction ở đâu, và vì sao hai repository khác nhau tự lấy được đúng connection đó mà không ai truyền tham số? → [mục 8.2](#82-bên-trong-hoạt-động-thế-nào--đi-từng-bước)
15. Với `rollbackFor = Exception.class, noRollbackFor = InsufficientBalanceException.class`, ném `InsufficientBalanceException` thì commit hay rollback? Vì sao? → [mục 9.2](#92-bên-trong-hoạt-động-thế-nào--đi-từng-bước)
16. Vẽ timeline connection của REQUIRED, REQUIRES_NEW, NESTED; nói rõ số connection và ai commit. → [mục 10.2](#102-bên-trong-hoạt-động-thế-nào--đi-từng-bước)
17. Giải thích "deadlock pool" với REQUIRES_NEW và cách phát hiện bằng thread dump. → [mục 10.4](#104-khi-chạy-thật-production-lỗi-hay-gặp-triệu-chứng-cách-phát-hiện-cách-sửa)
18. Phân tích `UnexpectedRollbackException` từng bước, kèm bốn cách sửa theo ý đồ nghiệp vụ. → [mục 11.2](#112-bên-trong-hoạt-động-thế-nào--đi-từng-bước)
19. Lost update ở READ COMMITTED: vẽ timeline và nêu ba cách sửa kèm trade-off. → [mục 12.2](#122-bên-trong-hoạt-động-thế-nào--đi-từng-bước)
20. Liệt kê ít nhất 8 lý do `@Transactional` "không chạy"; giải thích vì sao method `final` gây NPE và `@Async` đọc không thấy dữ liệu. → [mục 13.2](#132-bên-trong-hoạt-động-thế-nào--đi-từng-bước)

**Các câu "kể đủ danh sách"** — loại câu interviewer hay dùng để mở đầu, cần trả lời trôi chảy trong 30 giây:

21. Kể 8 bước vòng đời của một singleton bean theo đúng thứ tự, và 3 cách viết code khởi tạo / 3 cách viết code hủy. → [mục 1.2](#12-bên-trong-hoạt-động-thế-nào--đi-từng-bước)
22. Kể 6 scope dựng sẵn của Spring và cách khai báo từng scope. → [mục 3.2](#32-bên-trong-hoạt-động-thế-nào--đi-từng-bước)
23. Spring giải được circular dependency trong những trường hợp nào, không giải được trong những trường hợp nào? → [mục 4.2](#42-bên-trong-hoạt-động-thế-nào--đi-từng-bước)
24. Kể 3 cách khai báo bean, 4 stereotype annotation, và điều kiện để `@Bean` chạy ở full mode hay lite mode. → [mục 5.1](#51-bài-toán-cụ-thể)
25. Kể 5 loại advice và thứ tự chạy của chúng trong cùng một aspect; nêu 3 quy tắc chọn JDK proxy hay CGLIB. → [mục 6.2](#62-bên-trong-hoạt-động-thế-nào--đi-từng-bước)
26. Spring quản lý transaction bằng mấy cách? `@Transactional` có những thuộc tính nào, mặc định ra sao? → [mục 8.2](#82-bên-trong-hoạt-động-thế-nào--đi-từng-bước)
27. Kể 5 quy tắc quyết định commit hay rollback. → [mục 9.2](#92-bên-trong-hoạt-động-thế-nào--đi-từng-bước)
28. Kể 7 loại propagation, mỗi loại trả lời "đã có transaction thì sao, chưa có thì sao". → [mục 10.2](#102-bên-trong-hoạt-động-thế-nào--đi-từng-bước)
29. Kể 4 isolation level của chuẩn SQL và hiện tượng mà mỗi mức chặn thêm. → [mục 12.2](#122-bên-trong-hoạt-động-thế-nào--đi-từng-bước)
