# 05-spring-boot: code mẫu auto-configuration, cấu hình và vận hành

Module này minh họa các phần trong `01-spring-boot-auto-config.md` mà bạn chỉ thật sự hiểu khi tự chạy: một auto-configuration tự viết (đăng ký qua file `.imports`, có `@ConditionalOnClass` / `@ConditionalOnProperty` / `@ConditionalOnMissingBean`) được test bằng `ApplicationContextRunner`; `@ConfigurationProperties` dạng record có validation; profile và thứ tự ưu tiên property; `CommandLineRunner` / `ApplicationRunner`; `@EventListener` so với `@TransactionalEventListener`; health indicator tùy biến của Actuator; condition evaluation report.

Cấu trúc package có chủ đích:

- `com.tutorial.springboot.audit`: đóng vai một **thư viện/starter** của team platform (`AuditClient`, `AuditProperties`, `AuditAutoConfiguration`). Nó nằm **ngoài** package mà ứng dụng component-scan, và chỉ được nạp nhờ file `src/main/resources/META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports`, đúng cách một starter thật hoạt động.
- `com.tutorial.springboot.app`: ứng dụng `BootDemoApplication` dùng thư viện đó (web + actuator + JDBC + H2).

## Cách chạy

```bash
# Toàn bộ test (18 test)
mvn -q -f 05-spring-boot/examples/pom.xml test

# Một test class
mvn -q -f 05-spring-boot/examples/pom.xml test -Dtest=AuditAutoConfigurationTest

# Chạy ứng dụng thật (cổng 8080, dừng bằng Ctrl+C)
mvn -q -f 05-spring-boot/examples/pom.xml spring-boot:run

# Với profile prod và tham số dòng lệnh
mvn -q -f 05-spring-boot/examples/pom.xml spring-boot:run -Dspring-boot.run.arguments="--spring.profiles.active=prod --oms.max-order-qty=7"

# In CONDITIONS EVALUATION REPORT (auto-config nào bật, nào tắt, vì sao)
mvn -q -f 05-spring-boot/examples/pom.xml spring-boot:run -Dspring-boot.run.arguments=--debug
```

Khi ứng dụng đang chạy, mở:

- `http://localhost:8080/actuator/health`: thấy component `exchangeConnection` do mình viết.
- `http://localhost:8080/actuator/env/oms.max-order-qty`: Boot cho biết **nguồn nào** đã thắng (file nào, hay tham số dòng lệnh). Đây là công cụ tốt nhất để trả lời câu hỏi "sao property của tôi không ăn?".
- `http://localhost:8080/actuator/conditions`: báo cáo condition dạng JSON, giống `--debug`.
- `http://localhost:8080/actuator/configprops`: các `@ConfigurationProperties` đã bind.

(`application.yml` mở các endpoint này và bật `show-values: always` để học. Trên production không làm vậy.)

Trong IntelliJ: mở `pom.xml` gốc của repo, bấm Run cạnh `main` của `BootDemoApplication` hoặc cạnh tên test. Muốn thêm tham số thì sửa Run Configuration > Program arguments, ví dụ `--debug`.

> Nếu console Windows hiện tiếng Việt thành `?`, chạy `chcp 65001` trước. Chỉ là vấn đề hiển thị.

## Danh sách ví dụ

| File / Class | Minh họa gì | Liên kết Phần trong file .md | Lệnh chạy (`-Dtest=...`) |
|---|---|---|---|
| `audit/AuditAutoConfiguration` + file `.imports` | Auto-config tự viết với ba loại condition, `@EnableConfigurationProperties` | Phần 3 (3.3, 3.4), Phần 4 (4.3) | (được test bên dưới) |
| `audit/AuditProperties` | Record `@ConfigurationProperties` + `@Validated` + `@DefaultValue` | Phần 4 (4.3 Bước 1), Phần 7 | (được test bên dưới) |
| `audit/AuditAutoConfigurationTest` | `ApplicationContextRunner`: tạo bean / lùi lại khi người dùng tự khai báo / tắt bằng property / thiếu class (`FilteredClassLoader`) / thiếu endpoint thì fail khi khởi động | Phần 4 (4.3 Bước 5) | `AuditAutoConfigurationTest` |
| `app/AutoConfigReportTest` | Đọc `ConditionEvaluationReport` bằng code (dữ liệu của `--debug` và `/actuator/conditions`) | Phần 3 (3.2, 3.5) | `AutoConfigReportTest` |
| `app/config/OmsProperties` + `PropertyPrecedenceTest` | Cùng một key `oms.max-order-qty` qua 5 nguồn: default properties < `application.yml` < `application-prod.yml` < `-D` < `--tham-số`; giá trị sai thì ứng dụng không khởi động | Phần 5 (5.2), Phần 6, Phần 7 | `PropertyPrecedenceTest` |
| `app/ProdProfileTest` | `@ActiveProfiles("prod")` + `@SpringBootTest(properties=...)` thắng file profile | Phần 5.2, Phần 6 | `ProdProfileTest` |
| `app/runner/StartupRunners` + `StartupRunnersTest` | `CommandLineRunner` (args thô) vs `ApplicationRunner` (option đã tách), thứ tự `@Order` | Phần 10 | `StartupRunnersTest` |
| `app/events/*` + `ApplicationEventTest` | `@EventListener` chạy đồng bộ trong transaction (chạy cả khi rollback); `@TransactionalEventListener` AFTER_COMMIT / AFTER_ROLLBACK | `04-spring-core/01-ioc-di-bean.md`, Phần 11 | `ApplicationEventTest` |
| `app/health/*` + `ActuatorHealthTest` | Health indicator tùy biến; DOWN thì status tổng hợp DOWN và HTTP 503 | Phần 8 (8.2–8.4) | `ActuatorHealthTest` |
| `app/BootDemoApplication` | Ứng dụng chạy thật để xem actuator, `--debug`, profile | Phần 2, 5, 6, 8 | `spring-boot:run` |

## Thứ tự gợi ý và một thí nghiệm nổi bật cho mỗi ví dụ

1. **`AuditAutoConfigurationTest`**: xóa `@ConditionalOnMissingBean` trong `AuditAutoConfiguration` và xem test "lùi lại" fail. Đây là "nguyên tắc vàng" của auto-config (mục 3.3).
2. **`AutoConfigReportTest`** rồi **`spring-boot:run --debug`**: chạy thêm `--tutorial.audit.enabled=false` và tìm `AuditAutoConfiguration` trong mục "Negative matches" kèm lý do.
3. **`PropertyPrecedenceTest`**: đặt biến môi trường `OMS_MAX_ORDER_QTY=42` (PowerShell: `$env:OMS_MAX_ORDER_QTY=42`) rồi `spring-boot:run`, xem dòng `[CONFIG]`; thêm `--oms.max-order-qty=7` để thấy tham số dòng lệnh thắng biến môi trường.
4. **`ProdProfileTest`**: bỏ `@ActiveProfiles("prod")` và xem timeout, endpoint đổi về giá trị chung.
5. **`StartupRunnersTest`**: ném exception trong một runner để thấy ứng dụng dừng khởi động.
6. **`ApplicationEventTest`**: bỏ `@Transactional` trên `OrderService.placeOrder`, listener AFTER_COMMIT không bao giờ chạy nữa (trừ khi thêm `fallbackExecution = true`).
7. **`ActuatorHealthTest`**: đặt `management.endpoint.health.show-details=never` để thấy body chỉ còn `{"status":"UP"}`.

## Ghi chú

- Không dùng `spring-boot-configuration-processor`: từ JDK 23, `javac` không tự chạy annotation processor tìm thấy trên classpath nữa (phải cấu hình `annotationProcessorPaths` hoặc `-proc:full`). Với project thật, hãy thêm processor theo cách đó để IDE gợi ý `oms.*`, `tutorial.audit.*` trong `application.yml` (mục 4.3 Bước 4).
- Starter thật thường tách hai module (`xxx-spring-boot-autoconfigure` và `xxx-spring-boot-starter`, mục 4.2). Ở đây gộp vào một module cho gọn, nhưng tách package để giữ đúng tinh thần.
- Module này không chạy được bằng `java X.java` (source-file mode) vì cần thư viện Spring. Hãy chạy qua Maven hoặc IntelliJ.
