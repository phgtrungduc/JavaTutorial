# 04-spring-core: code mẫu IoC/DI, AOP, proxy và @Transactional

Module này biến các phần "chạy lên mới thấy" trong `01-ioc-di-bean.md` và `02-aop-proxy-transaction.md` thành test JUnit có assertion. Mỗi test class là một chủ đề: đọc khối Javadoc đầu file (minh họa gì, kết quả mong đợi, "thử chọc ngoáy"), chạy, rồi sửa code theo gợi ý và chạy lại để xem kết quả thay đổi.

Có hai nhóm:

- `container/` (trong `src/test/java/com/tutorial/springcore/container`): Spring Core **thuần**, dựng container bằng `new AnnotationConfigApplicationContext(...)`, không có Spring Boot. Nhanh, và cho thấy container không cần "phép màu" nào của Boot. Các bean demo là static nested class bên trong chính test class, nên mọi thứ nằm trong một file.
- `app/`: một ứng dụng Spring Boot nhỏ (`SpringCoreDemoApplication`, JPA + H2 in-memory) cho AOP, `@Transactional`, `@Async`. Code nghiệp vụ ở `src/main/java/com/tutorial/springcore/app`, test `@SpringBootTest` ở `src/test/java/com/tutorial/springcore/app`.

## Cách chạy

```bash
# Toàn bộ test của module (khoảng 40 test, dưới 1 phút)
mvn -q -f 04-spring-core/examples/pom.xml test

# Một test class
mvn -q -f 04-spring-core/examples/pom.xml test -Dtest=SelfInvocationTransactionTest

# Một test method
mvn -q -f 04-spring-core/examples/pom.xml test -Dtest=PropagationTest#innerRequiredLoi_outerCatch_unexpectedRollback

# Chạy ứng dụng Boot: in ra class name của proxy rồi tự tắt (không có web server)
mvn -q -f 04-spring-core/examples/pom.xml spring-boot:run
```

Trong IntelliJ: mở `pom.xml` gốc của repo (File > Open > chọn `pom.xml` > Open as Project), rồi bấm nút Run màu xanh cạnh tên test class hoặc test method.

Các test transaction bật log `DEBUG` cho `JpaTransactionManager` (trong `src/main/resources/application.properties`), nên console in rõ từng bước: `Creating new transaction ... PROPAGATION_REQUIRES_NEW`, `Participating in existing transaction`, `Suspending current transaction`, `marking existing transaction as rollback-only`, `Committing` / `Initiating transaction rollback`. Đọc log này song song với Phần 6 và Phần 9 của file `02` là cách học nhanh nhất.

> Nếu console Windows hiện tiếng Việt thành dấu `?`, chạy `chcp 65001` trước khi chạy Maven. Đây chỉ là vấn đề hiển thị của terminal, không ảnh hưởng kết quả test.

## Danh sách ví dụ

| File / Class | Minh họa gì | Liên kết Phần trong file .md | Lệnh chạy (`-Dtest=...`) |
|---|---|---|---|
| `container/BeanScopeTest` | Inject prototype vào singleton chỉ ra 1 instance; sửa bằng `ObjectProvider` và `@Lookup` (CGLIB) | `01-ioc-di-bean.md`, Phần 7 (7.3) | `BeanScopeTest` |
| `container/BeanLifecycleTest` | Thứ tự constructor → setter → Aware → BPP before → `@PostConstruct` → `afterPropertiesSet` → BPP after → `@PreDestroy` → `destroy`; prototype không được gọi destroy | `01`, Phần 8 (8.2–8.5), Phần 9 | `BeanLifecycleTest` |
| `container/ConfigurationModeTest` | `@Configuration` full mode (class con `$$SpringCGLIB$$`, 1 pool) vs lite mode (gọi `@Bean` method tạo 3 pool) | `01`, Phần 3 (3.3) | `ConfigurationModeTest` |
| `container/QualifierPrimaryTest` | `NoUniqueBeanDefinitionException`, `@Primary`, `@Qualifier` thắng `@Primary`, inject `List`/`Map` | `01`, Phần 5 (5.1–5.3) | `QualifierPrimaryTest` |
| `container/CircularDependencyTest` | Vòng constructor luôn lỗi; vòng field chạy trên Spring thuần nhưng bị Boot 2.6+ cấm; `allow-circular-references`; `@Lazy` | `01`, Phần 6 | `CircularDependencyTest` |
| `container/ProxyTypeTest` | JDK proxy tự viết bằng `Proxy.newProxyInstance`; `ProxyFactory` JDK vs CGLIB; CGLIB không chặn được method `final` | `02-aop-proxy-transaction.md`, Phần 3 | `ProxyTypeTest` |
| `app/AopTimingTest` + `app/aop/*` | Aspect `@Around` đo thời gian qua annotation `@Timed`; tên class proxy; self-invocation làm aspect không chạy; Boot dùng CGLIB kể cả khi có interface | `02`, Phần 2, 3.4, 4 | `AopTimingTest` |
| `app/SelfInvocationTransactionTest` + `app/tx/selfinvocation/*` | **Đúng ví dụ `importOrders/importOne` REQUIRES_NEW**: bản lỗi lưu cả đơn hỏng (3 bản ghi), hai cách sửa (tách bean, `TransactionTemplate` riêng) chỉ lưu 2 | `02`, Phần 4 | `SelfInvocationTransactionTest` |
| `app/RollbackRuleTest` + `app/tx/rollback/*` | Checked exception vẫn COMMIT; `rollbackFor`; RuntimeException rollback; nuốt exception thì commit | `02`, Phần 8 (8.1) | `RollbackRuleTest` |
| `app/PropagationTest` + `app/tx/propagation/*` | REQUIRED lỗi bị outer catch → `UnexpectedRollbackException`; REQUIRES_NEW độc lập hai chiều; NESTED rollback về savepoint; NESTED trên `JpaTransactionManager` bị từ chối | `02`, Phần 6, Phần 9 | `PropagationTest` |
| `app/TransactionalLimitationsTest` + `app/tx/visibility/*` | `@Transactional` trên method `private` vô tác dụng; package-private có tác dụng từ Spring 6 | `02`, Phần 10 (10.1) | `TransactionalLimitationsTest` |
| `app/AsyncSelfInvocationTest` + `app/async/*` | `@Async` gọi qua proxy chạy trên `task-N`; gọi nội bộ chạy đồng bộ trên thread caller | `02`, Phần 4, Phần 10 (10.2) | `AsyncSelfInvocationTest` |
| `app/SpringCoreDemoApplication` | Ứng dụng Boot; `CommandLineRunner` in class name của các bean proxy | `01`, 8.5; `02`, Phần 3 | `spring-boot:run` |

## Thứ tự gợi ý và một thí nghiệm nổi bật cho mỗi ví dụ

1. **`BeanScopeTest`**: bỏ `@Scope("prototype")` trên `OrderTicket` và xem hai test "đúng" cũng fail theo.
2. **`BeanLifecycleTest`**: trả về một object khác trong `postProcessAfterInitialization`, rồi lấy bean ra in `getClass()`: đó chính là cơ chế Spring thay bean gốc bằng proxy.
3. **`ConfigurationModeTest`**: đổi `pool()` của `FullConfig` thành `static` và đếm lại số pool.
4. **`QualifierPrimaryTest`**: đặt `@Primary` lên cả hai gateway để thấy lỗi "more than one 'primary' bean".
5. **`CircularDependencyTest`**: đọc thông điệp `APPLICATION FAILED TO START` mà Boot in ra, nó vẽ sẵn vòng lặp giữa hai bean.
6. **`ProxyTypeTest`**: ép kiểu JDK proxy về class cụ thể `(VpsOrderGateway) proxy` để gặp `ClassCastException` kinh điển.
7. **`AopTimingTest`**: đặt `spring.aop.proxy-target-class=false` trong `application.properties`, `PricingEngine` chuyển thành JDK proxy.
8. **`SelfInvocationTransactionTest`** (quan trọng nhất cho phỏng vấn): trong `BrokenOrderImportService`, kiểm tra `qty` trước rồi mới `save`; test "lỗi" ra 2 bản ghi, che mất bug. Đây là lý do lỗi này hay lọt qua code review.
9. **`RollbackRuleTest`**: cho `InsufficientBalanceException` kế thừa `RuntimeException`, test đầu chuyển thành 0 bản ghi.
10. **`PropagationTest`**: bỏ try/catch trong `OuterOrderService.placeAndAudit`, caller nhận lại lỗi gốc thay vì `UnexpectedRollbackException`. Hoặc đặt `spring.datasource.hikari.maximum-pool-size=1` để thấy REQUIRES_NEW treo vì hết connection.
11. **`TransactionalLimitationsTest`**: thêm `final` vào `publicTx()` và xem transaction biến mất.
12. **`AsyncSelfInvocationTest`**: bỏ `@EnableAsync` và xem cả hai lời gọi cùng chạy trên thread caller.

## Ghi chú kỹ thuật

- **NESTED và JPA**: với `JpaTransactionManager` + Hibernate (mặc định khi dùng `spring-boot-starter-data-jpa`), `Propagation.NESTED` ném `NestedTransactionNotSupportedException: JpaDialect does not support savepoints`. Vì vậy demo NESTED dùng `DataSourceTransactionManager` + `JdbcTemplate` (xem `NestedSavepointService`). Khi viết demo này, bản nháp đầu tiên đã pass nhầm vì outer `catch (RuntimeException e)` nuốt luôn lỗi đó; test `nestedTrenJpaTransactionManager_khongHoTroSavepoint` giữ lại bài học ấy.
- Các test transaction **không** gắn `@Transactional` ở test class, vì cần commit thật để đếm bản ghi. Mỗi test tự xóa dữ liệu trong `@BeforeEach`.
- Các test `@SpringBootTest` dùng chung một cấu hình nên Spring chỉ dựng context một lần (context caching, xem `10-testing`).
- Khối `container/` không chạy được bằng `java X.java` (source-file mode) vì cần thư viện Spring trên classpath. Hãy chạy qua Maven hoặc IntelliJ.
