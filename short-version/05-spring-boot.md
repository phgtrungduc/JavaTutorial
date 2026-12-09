# Spring Boot: auto-configuration, cấu hình và vận hành (bản rút gọn)

> Đọc trong khoảng 45–60 phút. Bản đầy đủ: [01-spring-boot-auto-config.md](../05-spring-boot/01-spring-boot-auto-config.md). Code chạy thử: [05-spring-boot/examples/](../05-spring-boot/examples/) (xem [README](../05-spring-boot/examples/README.md)).
>
> Các lệnh `▶ Chạy thử` chạy từ **thư mục gốc repo**. Toàn bộ test của module: `mvn -q -f 05-spring-boot/examples/pom.xml test`.

## Mục lục

- [1. Spring Boot là gì, starter và BOM](#1-spring-boot-là-gì-starter-và-bom)
- [2. @SpringBootApplication](#2-springbootapplication)
- [3. Auto-configuration hoạt động thế nào](#3-auto-configuration-hoạt-động-thế-nào)
- [4. Các @Conditional và cách debug auto-config](#4-các-conditional-và-cách-debug-auto-config)
- [5. Viết custom starter](#5-viết-custom-starter)
- [6. Externalized configuration và thứ tự ưu tiên](#6-externalized-configuration-và-thứ-tự-ưu-tiên)
- [7. Profiles](#7-profiles)
- [8. @ConfigurationProperties vs @Value](#8-configurationproperties-vs-value)
- [9. Actuator, health probe và Micrometer](#9-actuator-health-probe-và-micrometer)
- [10. Logging và MDC](#10-logging-và-mdc)
- [11. Luồng khởi động SpringApplication.run](#11-luồng-khởi-động-springapplicationrun)
- [12. Graceful shutdown và những thay đổi của Boot 3](#12-graceful-shutdown-và-những-thay-đổi-của-boot-3)
- [Câu hỏi phỏng vấn hay gặp nhất](#câu-hỏi-phỏng-vấn-hay-gặp-nhất)
- [Bẫy kinh điển (tóm tắt)](#bẫy-kinh-điển-tóm-tắt)
- [Checklist trước buổi phỏng vấn](#checklist-trước-buổi-phỏng-vấn)

---

## 1. Spring Boot là gì, starter và BOM

Trước khi có Boot, dựng một REST API kết nối PostgreSQL bằng Spring thuần nghĩa là: tự khai báo hàng loạt bean hạ tầng (`DataSource`, `EntityManagerFactory`, `TransactionManager`, `DispatcherServlet`, `ObjectMapper`...), tự chọn version Hibernate, Jackson, Tomcat sao cho tương thích (chọn lệch là `NoSuchMethodError` lúc chạy), đóng gói WAR để deploy lên Tomcat cài sẵn, tự làm health check và tự xoay xở cấu hình theo môi trường. Phần lớn công sức này giống hệt nhau ở mọi dự án.

**Spring Boot** là một lớp "opinionated" (chọn sẵn mặc định hợp lý) xây trên Spring Framework, giải quyết từng vấn đề đó: **auto-configuration** tự đăng ký bean dựa trên thư viện có trên classpath; **BOM** chốt sẵn bộ version đã kiểm thử cùng nhau; **embedded server** để chạy bằng `java -jar`; **Actuator** cho health và metrics; **externalized configuration** và **profiles** cho nhiều môi trường.

Điểm hay bị hỏi: **Boot không sinh code và không phải framework mới.** Mọi thứ Boot làm chỉ là **đăng ký sẵn các bean Spring bình thường, có điều kiện**. `DataSource` Boot tạo cho bạn cũng là một `HikariDataSource` y như bạn tự khai báo; bạn khai báo bean của riêng mình thì Boot lùi lại.

**Starter** là một dependency "gom", thường không chứa code, mục đích duy nhất là **kéo theo đúng bộ thư viện cho một tính năng**. Ví dụ `spring-boot-starter-web` kéo Spring MVC, Jackson và Tomcat nhúng; `spring-boot-starter-data-jpa` kéo Hibernate, Spring Data JPA, HikariCP. Starter đưa thư viện lên classpath, còn auto-config tương ứng thấy thư viện đó thì đăng ký bean. (Lưu ý: từ Boot 2.3, starter web không còn kèm Bean Validation, phải thêm `spring-boot-starter-validation`.)

**BOM (Bill of Materials)** là một file pom chỉ chứa danh sách "thư viện X dùng version Y". Kế thừa `spring-boot-starter-parent` (hoặc import BOM `spring-boot-dependencies` khi dự án đã có parent riêng) thì bạn khai báo dependency **không cần ghi version**.

> 💡 Liên hệ .NET: starter giống NuGet package kèm extension `AddXxx()`. Khác biệt: .NET thêm package xong vẫn phải gọi `AddXxx()`, còn Boot **chỉ cần jar có trên classpath** là auto-config có thể kích hoạt.

**Trả lời phỏng vấn:** *"Spring Boot xây trên Spring Framework, cung cấp auto-configuration dựa trên classpath và property, starter cùng BOM để quản lý version tương thích, embedded server để chạy bằng java -jar, externalized config và Actuator. Boot không sinh code; nó chỉ đăng ký sẵn các bean Spring bình thường có điều kiện, và lùi lại khi bạn tự khai báo bean. Starter là dependency gom các thư viện cho một tính năng, đi cặp với auto-config tương ứng."*

📖 Chi tiết: [Phần 1 của bản full](../05-spring-boot/01-spring-boot-auto-config.md#phần-1-spring-boot-là-gì-starter)

---

## 2. @SpringBootApplication

`@SpringBootApplication` là annotation gộp ba vai trò:

1. **`@SpringBootConfiguration`**: thực chất là `@Configuration`, nên class main cũng chứa được `@Bean`. Điểm đặc biệt: các test như `@SpringBootTest`, `@WebMvcTest` **tìm class này bằng cách đi ngược lên các package cha** của class test, rồi dùng nó làm cấu hình gốc. Vì vậy mỗi ứng dụng chỉ nên có một class mang annotation này.
2. **`@EnableAutoConfiguration`**: bật cơ chế auto-configuration (mục 3).
3. **`@ComponentScan`**: quét **package của class main và mọi package con**. Kèm theo là filter `AutoConfigurationExcludeFilter` để các class auto-config **không** bị quét như component thường; chúng phải đi qua cơ chế riêng để được xử lý đúng thứ tự (sau cấu hình của bạn).

Từ ý thứ ba suy ra: **class main phải nằm ở package gốc** (ví dụ `com.example.order`), còn controller, service nằm ở các package con.

Muốn tắt một auto-config cụ thể: `@SpringBootApplication(exclude = DataSourceAutoConfiguration.class)`, hoặc property `spring.autoconfigure.exclude=...`.

> ⚠️ Bẫy: đặt class main ở `com.example.order.app`, còn service ở `com.example.order.service`. `service` không phải package con của `app` nên không được quét, dẫn tới `NoSuchBeanDefinitionException` hoặc controller không được đăng ký và mọi request trả 404.

**Trả lời phỏng vấn:** *"@SpringBootApplication gộp ba annotation: @SpringBootConfiguration là một @Configuration mà test dùng để tìm cấu hình gốc, @EnableAutoConfiguration bật auto-config, và @ComponentScan quét package của class main cùng package con, có filter loại các class auto-config ra để chúng được xử lý đúng thứ tự. Vì vậy class main nên đặt ở package gốc. Muốn tắt một auto-config thì dùng exclude hoặc spring.autoconfigure.exclude."*

📖 Chi tiết: [Phần 2 của bản full](../05-spring-boot/01-spring-boot-auto-config.md#phần-2-springbootapplication)

---

## 3. Auto-configuration hoạt động thế nào

**Bài toán:** bạn thêm `spring-boot-starter-data-jpa` và driver PostgreSQL, đặt `spring.datasource.url`, và ứng dụng tự có `DataSource`, `EntityManagerFactory`, `TransactionManager` mà bạn không viết dòng cấu hình nào. Boot làm thế nào? Và nếu bạn tự khai báo `DataSource`, sao Boot không tạo thêm một cái nữa?

Ý tưởng cốt lõi: Boot mang theo **hàng trăm class cấu hình** (auto-configuration class), mỗi class lo một mảng (DataSource, JPA, Jackson, Web MVC...) và gắn **điều kiện** ("chỉ áp dụng nếu có class X trên classpath", "chỉ tạo bean này nếu người dùng chưa tạo"). Lúc khởi động Boot duyệt qua tất cả và giữ lại những class có điều kiện đúng. Từng bước:

1. `@EnableAutoConfiguration` import `AutoConfigurationImportSelector`. Đây là một **`DeferredImportSelector`**, nghĩa là nó được xử lý **sau** toàn bộ cấu hình của bạn (component scan, các class `@Configuration` của bạn). Chi tiết này là chìa khóa của mọi thứ.
2. Selector đọc danh sách ứng viên từ file `META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports` trong **mọi jar** trên classpath, mỗi dòng là tên một class auto-config (riêng jar của Boot 3.x đã có khoảng 150+ class).
3. Loại những class bị exclude.
4. Lọc nhanh **không cần nạp class** nhờ file metadata `spring-autoconfigure-metadata.properties` sinh sẵn lúc build (ví dụ thiếu class Kafka trên classpath thì bỏ luôn `KafkaAutoConfiguration`), giúp khởi động nhanh hơn.
5. Sắp xếp theo `@AutoConfiguration(before = ..., after = ...)`; ví dụ JPA phải chạy sau DataSource vì cần bean `DataSource`.
6. Xử lý từng class như một `@Configuration` bình thường: đánh giá condition ở cấp class, rồi ở từng method `@Bean`.

**Nguyên tắc vàng: auto-config lùi lại khi bạn tự định nghĩa bean.** Xem ý tưởng rút gọn của một auto-config thật:

```java
@AutoConfiguration
@ConditionalOnClass({ DataSource.class, EmbeddedDatabaseType.class }) // chỉ khi có JDBC trên classpath
@EnableConfigurationProperties(DataSourceProperties.class)             // bind spring.datasource.*
public class DataSourceAutoConfiguration {

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnMissingBean(DataSource.class) // BẠN tự khai báo DataSource -> phần này lùi lại
    static class PooledDataSourceConfiguration { ... }
}
```

Diễn biến khi bạn tự khai báo `DataSource`: Spring xử lý cấu hình của bạn trước và đăng ký bean definition `DataSource` của bạn; sau đó (vì là deferred) mới xử lý `DataSourceAutoConfiguration`; tới `@ConditionalOnMissingBean(DataSource.class)` thì thấy đã có `DataSource`, điều kiện sai, phần tạo pool bị bỏ qua. Kết quả là đúng một `DataSource` của bạn, và JPA, JdbcTemplate dùng chính bean đó. Nếu thứ tự ngược lại, ứng dụng sẽ có hai `DataSource`.

**Lịch sử hay hỏi:** đến Boot 2.6, danh sách auto-config nằm trong `META-INF/spring.factories`. Boot 2.7 giới thiệu file `AutoConfiguration.imports` và annotation `@AutoConfiguration`. **Boot 3.0 bỏ hẳn** việc đăng ký auto-config qua `spring.factories` (file này vẫn dùng cho thứ khác như `ApplicationListener`, `EnvironmentPostProcessor`).

> ⚠️ Bẫy: thư viện nội bộ cũ đăng ký auto-config qua `spring.factories` sẽ **im lặng không chạy** sau khi nâng lên Boot 3. Không có lỗi nào, chỉ là bean của thư viện đó biến mất.

> 💡 Liên hệ .NET: `@ConditionalOnMissingBean` giống `services.TryAddSingleton<IFoo, DefaultFoo>()`. Khác biệt: ở .NET thứ tự gọi trong `Program.cs` quyết định, còn Boot tự đảm bảo cấu hình của bạn luôn được xét trước.

**Trả lời phỏng vấn:** *"@EnableAutoConfiguration import AutoConfigurationImportSelector, một DeferredImportSelector nên được xử lý sau cấu hình của người dùng. Nó đọc danh sách class từ file AutoConfiguration.imports của mọi jar, từ Boot 3.0 không còn dùng spring.factories cho việc này, loại exclude, lọc nhanh bằng metadata biên dịch sẵn, sắp thứ tự theo before/after, rồi xử lý từng class như một @Configuration với các điều kiện. Vì cấu hình của người dùng được xử lý trước, @ConditionalOnMissingBean giúp auto-config lùi lại khi bạn tự khai báo bean."*

▶ Chạy thử: `mvn -q -f 05-spring-boot/examples/pom.xml test -Dtest=AuditAutoConfigurationTest` — test kịch bản tạo bean, lùi lại khi người dùng tự khai báo, tắt bằng property; thử xóa `@ConditionalOnMissingBean` trong `AuditAutoConfiguration` để thấy test "lùi lại" fail.

📖 Chi tiết: [Phần 3 của bản full](../05-spring-boot/01-spring-boot-auto-config.md#phần-3-auto-configuration-hoạt-động-thế-nào)

---

## 4. Các @Conditional và cách debug auto-config

Các điều kiện hay gặp nhất, giải thích bằng lời:

- **`@ConditionalOnClass` / `@ConditionalOnMissingClass`**: class có (hoặc không có) trên classpath. Đây là cơ chế "thêm jar là có tính năng".
- **`@ConditionalOnBean` / `@ConditionalOnMissingBean`**: bean có (hoặc chưa có) trong context **tại thời điểm đánh giá**. Đây là cơ chế "người dùng ghi đè được".
- **`@ConditionalOnProperty(prefix, name, havingValue, matchIfMissing)`**: property có giá trị phù hợp; `matchIfMissing = true` nghĩa là không đặt property thì coi như bật.
- **`@ConditionalOnWebApplication(type = SERVLET/REACTIVE)`**: theo loại ứng dụng.
- Ngoài ra: `@ConditionalOnSingleCandidate`, `@ConditionalOnResource`, `@ConditionalOnExpression` (SpEL), `@ConditionalOnCloudPlatform`, `@ConditionalOnThreading(Threading.VIRTUAL)` (Boot 3.2+).

> ⚠️ Bẫy: dùng `@ConditionalOnMissingBean` trong **cấu hình của chính ứng dụng** (không phải auto-config). Điều kiện được đánh giá theo bean definition đã đăng ký tại thời điểm đó, mà thứ tự xử lý các class cấu hình của bạn không được đảm bảo, nên hôm nay đúng mai có thể sai. Chỉ dùng nó trong auto-config; trong app thì dùng `@Profile` hoặc `@ConditionalOnProperty`.

**Debug khi có (hoặc thiếu) một bean mà không hiểu vì sao:**

- Chạy với **`--debug`** (hoặc `debug=true`): Boot in **CONDITIONS EVALUATION REPORT** gồm *Positive matches* (auto-config nào được áp dụng, vì điều kiện nào đúng) và *Negative matches* (cái nào bị bỏ, vì điều kiện nào sai).
- Actuator: `/actuator/conditions` (cùng nội dung, xem lúc chạy), `/actuator/beans`, `/actuator/configprops`, `/actuator/env`.
- Khởi động thất bại thì `FailureAnalyzer` in mô tả dễ đọc kèm mục "Action" gợi ý cách sửa.

```
Negative matches:
   KafkaAutoConfiguration:
      Did not match:
         - @ConditionalOnClass did not find required class 'org.springframework.kafka.core.KafkaTemplate'
```

Một tình huống senior hay hỏi: thêm một dependency mới và đột nhiên mọi endpoint đòi đăng nhập. Nguyên nhân là dependency đó (trực tiếp hoặc gián tiếp) kéo Spring Security lên classpath, kích hoạt `@ConditionalOnClass` của security auto-config. Cách điều tra: `mvn dependency:tree` để tìm ai kéo vào, rồi `--debug` xem positive match mới xuất hiện.

**Trả lời phỏng vấn:** *"Các điều kiện chính là @ConditionalOnClass cho kiểu 'thêm jar là có tính năng', @ConditionalOnMissingBean cho phép người dùng ghi đè, và @ConditionalOnProperty để bật tắt bằng cấu hình. @ConditionalOnMissingBean chỉ đáng tin trong auto-config vì nó được xử lý sau cấu hình người dùng. Khi cần debug tôi chạy --debug xem condition evaluation report hoặc dùng /actuator/conditions, kết hợp mvn dependency:tree để biết thư viện nào đã kích hoạt auto-config."*

▶ Chạy thử: `mvn -q -f 05-spring-boot/examples/pom.xml spring-boot:run -Dspring-boot.run.arguments=--debug` — tìm `AuditAutoConfiguration` trong report; chạy thêm `--tutorial.audit.enabled=false` để thấy nó chuyển sang Negative matches kèm lý do.

📖 Chi tiết: [Phần 3 của bản full](../05-spring-boot/01-spring-boot-auto-config.md#phần-3-auto-configuration-hoạt-động-thế-nào) (mục 3.4, 3.5)

---

## 5. Viết custom starter

**Bài toán:** công ty có thư viện `audit-client` dùng cho 30 microservice, service nào cũng tự viết một class `@Configuration` gần giống nhau để tạo `AuditClient`. Mục tiêu: service chỉ cần **thêm một dependency** và đặt `acme.audit.endpoint` là có bean được cấu hình sẵn, giống cách Boot làm với DataSource.

Cấu trúc chuẩn gồm hai module: **`acme-audit-spring-boot-autoconfigure`** chứa class auto-config, class properties và file `.imports` (dependency tùy chọn như Micrometer đánh `optional`); **`acme-audit-spring-boot-starter`** gần như rỗng, chỉ gom dependency. Quy ước: tên starter bên thứ ba **không** bắt đầu bằng `spring-boot` (tiền tố đó dành cho starter chính thức), và property dùng prefix riêng như `acme.audit.*`.

```java
@AutoConfiguration
@ConditionalOnClass(AuditClient.class)       // chỉ khi thư viện có trên classpath
@ConditionalOnProperty(prefix = "acme.audit", name = "enabled", havingValue = "true", matchIfMissing = true)
@EnableConfigurationProperties(AuditProperties.class)
public class AuditAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean // service tự khai báo AuditClient thì auto-config lùi lại
    public AuditClient auditClient(AuditProperties props, ObjectProvider<MeterRegistry> registry) {
        return new AuditClient(props.endpoint(), props.timeout(), registry.getIfAvailable());
    }
}
```

Sau đó đăng ký class này trong `src/main/resources/META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports`, thêm `spring-boot-configuration-processor` để IDE gợi ý property, và test ba kịch bản (có cấu hình thì tạo bean, người dùng tự định nghĩa thì lùi lại, tắt bằng property thì không có bean) bằng **`ApplicationContextRunner`**, công cụ dựng một context nhỏ rất nhanh chỉ với cấu hình bạn chỉ định.

> ⚠️ Bẫy: đặt class auto-config trong package mà service component-scan tới. Khi đó nó bị xử lý như component thường, quá sớm, và `@ConditionalOnMissingBean` cho kết quả sai. Auto-config chỉ được nạp qua file `.imports`.

**Trả lời phỏng vấn:** *"Tôi tách hai module: xxx-spring-boot-autoconfigure chứa class @AutoConfiguration với @ConditionalOnClass, @ConditionalOnProperty, @ConditionalOnMissingBean trên từng bean, một record @ConfigurationProperties có validation, và file AutoConfiguration.imports; còn xxx-spring-boot-starter chỉ gom dependency. Tên không bắt đầu bằng spring-boot, property dùng prefix riêng. Tôi thêm configuration processor để IDE gợi ý property, và test các kịch bản bật, tắt, ghi đè bằng ApplicationContextRunner."*

▶ Chạy thử: xem `05-spring-boot/examples/src/main/java/com/tutorial/springboot/audit/` và file `.imports` trong `src/main/resources/META-INF/spring/` — package `audit` nằm ngoài vùng component scan của app, đúng cách một starter thật hoạt động.

📖 Chi tiết: [Phần 4 của bản full](../05-spring-boot/01-spring-boot-auto-config.md#phần-4-viết-custom-starter)

---

## 6. Externalized configuration và thứ tự ưu tiên

**Bài toán:** bạn build **một file jar** và chạy ở dev, staging, production; mỗi nơi có URL database, mật khẩu, pool size khác nhau. Không muốn build lại cho từng môi trường, càng không muốn mật khẩu production nằm trong source.

**Externalized configuration** cho phép cùng một code đọc cấu hình từ nhiều nguồn; khi một property được đặt ở nhiều nơi, **nguồn ưu tiên cao hơn thắng**. Thứ tự từ cao xuống thấp (rút gọn):

| # | Nguồn | Ví dụ |
|---|---|---|
| 1 | Property trong test | `@SpringBootTest(properties=...)`, `@DynamicPropertySource` |
| 2 | **Tham số dòng lệnh** | `--server.port=9000` |
| 3 | `SPRING_APPLICATION_JSON` | JSON inline trong biến môi trường |
| 4 | **Java system properties** | `-Dserver.port=9000` |
| 5 | **Biến môi trường OS** | `SERVER_PORT=9000` |
| 6 | **File cấu hình** | `application.yml`, `application-prod.yml` |
| 7 | `@PropertySource` | Nạp lúc context refresh, quá muộn cho `logging.*` |
| 8 | Default properties | `SpringApplication.setDefaultProperties` |

Cách nhớ: **càng gần lúc chạy, càng cụ thể cho lần chạy đó, càng ưu tiên cao.** Tham số dòng lệnh là thứ người vận hành gõ cho đúng lần chạy này nên thắng biến môi trường; biến môi trường được đặt cho môi trường triển khai nên thắng file đóng gói sẵn trong jar.

**Trong nhóm file cấu hình**: file **bên ngoài** jar thắng file **bên trong** jar, và file **theo profile** thắng file chung. Thứ tự: `./application-prod.yml` > `./application.yml` > `classpath:application-prod.yml` > `classpath:application.yml`.

Ví dụ: `application.yml` trong jar đặt `server.port: 8080`, server có biến môi trường `SERVER_PORT=8081`, người vận hành chạy `java -jar app.jar --server.port=9000`. Giá trị là `9000`; bỏ tham số dòng lệnh thì `8081`; bỏ luôn biến môi trường thì `8080`.

**Relaxed binding** cho phép nhiều cách viết tên cùng một property: `app.order.max-items` bind được từ `maxItems`, `max_items` hay biến môi trường `APP_ORDER_MAXITEMS` (quy tắc: `.` thành `_`, bỏ dấu `-`, viết hoa). Trong file cấu hình nên dùng kebab-case. File YAML còn hỗ trợ placeholder `${DB_HOST:localhost}` (lấy biến, không có thì dùng mặc định), `spring.config.import` để nạp thêm nguồn, và dấu `---` để tách nhiều document trong một file.

**Secret** không bao giờ commit vào `application.yml`. Lựa chọn: biến môi trường; Kubernetes Secret mount thành file rồi `spring.config.import=configtree:/etc/secrets/`; hoặc Vault, AWS Secrets Manager, Azure Key Vault. Từ Boot 3, `/actuator/env` mặc định che mọi giá trị.

> ⚠️ Bẫy: dùng `@PropertySource` để đặt `logging.level.*` hoặc nạp file YAML. `@PropertySource` có ưu tiên thấp, được thêm vào lúc context refresh (sau khi logging đã được cấu hình), và mặc định không đọc YAML. Muốn nạp thêm file thì dùng `spring.config.import`.

> 💡 Liên hệ .NET: .NET dùng hai gạch dưới cho cấp lồng nhau (`App__Order__MaxItems`), Boot dùng một gạch dưới và bỏ dấu `-` (`APP_ORDER_MAXITEMS`).

**Trả lời phỏng vấn:** *"Boot đọc cấu hình từ nhiều nguồn và nguồn ưu tiên cao thắng: tham số dòng lệnh, rồi system property, rồi biến môi trường, rồi file cấu hình, cuối cùng là @PropertySource và default properties. Trong nhóm file, file bên ngoài jar thắng file trong jar, file theo profile thắng file chung. Nhờ vậy một artifact chạy được mọi môi trường. Relaxed binding cho phép app.order.max-items được đặt bằng biến môi trường APP_ORDER_MAXITEMS. Secret thì tôi dùng biến môi trường, configtree từ Kubernetes Secret, hoặc Vault."*

▶ Chạy thử: `mvn -q -f 05-spring-boot/examples/pom.xml test -Dtest=PropertyPrecedenceTest` — cùng key `oms.max-order-qty` đặt qua 5 nguồn để thấy nguồn nào thắng; khi chạy app thật, mở `http://localhost:8080/actuator/env/oms.max-order-qty` để Boot chỉ rõ nguồn đã thắng.

📖 Chi tiết: [Phần 5 của bản full](../05-spring-boot/01-spring-boot-auto-config.md#phần-5-externalized-configuration-và-thứ-tự-ưu-tiên-property)

---

## 7. Profiles

**Profile** là một nhãn đặt tên cho một nhóm cấu hình và bean, bật theo môi trường: ví dụ `prod` dùng pool lớn và lưu file lên S3, `dev` dùng H2 và lưu file ra đĩa. Kích hoạt bằng `--spring.profiles.active=prod,eu` hoặc biến môi trường `SPRING_PROFILES_ACTIVE=prod`. Khác .NET (mỗi lần chạy một environment), **Boot cho phép nhiều profile cùng lúc**.

Profile ảnh hưởng tới ba chỗ: **file cấu hình** `application-{profile}.yml` hoặc một document `---` có `spring.config.activate.on-profile: prod`; **bean** có `@Profile("prod")` hay `@Profile("!prod")`; và **profile mặc định** tên `default` khi không bật profile nào. Từ Boot 2.4 có **profile groups**: `spring.profiles.group.prod: [proddb, prodmq, monitoring]`, bật `prod` là bật cả ba. Trong test dùng `@ActiveProfiles("test")`.

Best practice: **dùng profile cho khác biệt môi trường, không dùng để phân nhánh logic nghiệp vụ.** Viết `if (env.acceptsProfiles("prod")) tinhPhiKhac();` làm dev và prod chạy khác nhau, lỗi chỉ lộ ra trên prod. Hãy đưa khác biệt vào property (`app.fee-rate`) để profile chỉ đổi giá trị. Tinh thần 12-factor: build một artifact một lần, chạy mọi môi trường, cấu hình nằm ở môi trường.

> ⚠️ Bẫy: đặt `spring.profiles.active` (hay `include`) bên trong `application-prod.yml` để "tự bật thêm profile monitoring". Từ Boot 2.4 việc này làm ứng dụng báo lỗi khi khởi động, vì profile quyết định file nào được nạp, để file theo profile tự bật profile khác sẽ tạo vòng lặp. Dùng profile groups thay thế.

**Trả lời phỏng vấn:** *"Profile là nhãn bật một nhóm cấu hình và bean theo môi trường, kích hoạt bằng spring.profiles.active, có thể bật nhiều profile cùng lúc. Nó ảnh hưởng tới file application-{profile}.yml hoặc document có spring.config.activate.on-profile, và bean có @Profile. Boot 2.4+ có profile groups và cấm đặt spring.profiles.active trong file theo profile. Tôi chỉ dùng profile cho khác biệt môi trường, còn khác biệt nghiệp vụ thì đưa vào property."*

▶ Chạy thử: `mvn -q -f 05-spring-boot/examples/pom.xml test -Dtest=ProdProfileTest` — `@ActiveProfiles("prod")` lấy giá trị từ `application-prod.yml`; bỏ annotation đó để thấy giá trị trở về cấu hình chung.

📖 Chi tiết: [Phần 6 của bản full](../05-spring-boot/01-spring-boot-auto-config.md#phần-6-profiles)

---

## 8. @ConfigurationProperties vs @Value

Có hai cách đưa cấu hình vào code.

**`@Value`** lấy **từng giá trị một**: `@Value("${app.order.max-items:50}") int maxItems;` (sau dấu `:` là giá trị mặc định). Nó hỗ trợ SpEL nên tính toán được ngay trong annotation. Gọn cho một hai giá trị lẻ, nhưng với mười giá trị rải ở năm class thì tên property lặp dạng chuỗi khắp nơi, gõ sai một ký tự là lỗi lúc chạy, và không có chỗ nào kiểm tra "pool size phải từ 1 đến 1000".

**`@ConfigurationProperties`** bind **cả một nhóm có cấu trúc** vào một object (khuyên dùng cho cấu hình của ứng dụng):

```java
@ConfigurationProperties(prefix = "app.order")
@Validated
public record OrderProperties(
        @Min(1) @Max(1000) int maxItems,
        @NotNull Duration paymentTimeout,      // "10s" tự chuyển thành Duration
        List<String> allowedCurrencies) {}

@SpringBootApplication
@ConfigurationPropertiesScan   // hoặc @EnableConfigurationProperties(OrderProperties.class)
public class OrderApplication { ... }
```

Nếu ai đó đặt `app.order.max-items: 5000`, ứng dụng **không khởi động được**, với thông báo "Binding to target ... failed ... must be less than or equal to 1000". Lỗi lộ ra ngay lúc deploy thay vì một ngày nào đó trên production. Object properties được inject như bean thường, và trong unit test chỉ cần `new` trực tiếp.

| Tiêu chí | `@Value` | `@ConfigurationProperties` |
|---|---|---|
| Phạm vi | Một giá trị | Một nhóm có cấu trúc (lồng nhau, list, map) |
| Relaxed binding | Hạn chế, nên viết tên kebab-case chuẩn | Đầy đủ |
| Chuyển đổi kiểu | Cơ bản | Đầy đủ: `Duration`, `DataSize`, enum, object lồng nhau |
| Validation khi khởi động | Không có | Có, với `@Validated` + JSR-380 |
| SpEL | Có | Không |
| Gợi ý trong IDE | Không | Có (configuration processor) |
| Bất biến, dễ test | Thường là field injection | Record, tạo bằng `new` trong test |

Trong Boot 3, record hoặc class chỉ có **một constructor** được bind qua constructor tự động; `@ConstructorBinding` chỉ cần khi có nhiều constructor.

> 💡 Liên hệ .NET: tương đương Options pattern `AddOptions<T>().BindConfiguration(...).ValidateDataAnnotations().ValidateOnStart()`. Khác biệt: Boot inject thẳng object, không bọc trong `IOptions<T>`, và Boot thuần không có tương đương `IOptionsMonitor<T>` để reload lúc chạy (cần Spring Cloud).

**Trả lời phỏng vấn:** *"@Value lấy từng giá trị và hỗ trợ SpEL, hợp cho một hai giá trị lẻ. Với cấu hình của ứng dụng tôi dùng @ConfigurationProperties, thường là record: bind cả nhóm có cấu trúc, relaxed binding đầy đủ, chuyển đổi kiểu như Duration, và kết hợp @Validated thì cấu hình sai làm ứng dụng fail ngay khi khởi động. Nó còn có metadata cho IDE, bất biến và dễ test."*

▶ Chạy thử: xem `05-spring-boot/examples/src/main/java/com/tutorial/springboot/app/config/OmsProperties.java`, rồi chạy `PropertyPrecedenceTest` ở mục 6 — có kịch bản đặt giá trị sai làm ứng dụng không khởi động được.

📖 Chi tiết: [Phần 7 của bản full](../05-spring-boot/01-spring-boot-auto-config.md#phần-7-value-vs-configurationproperties)

---

## 9. Actuator, health probe và Micrometer

**Actuator** là module của Boot cung cấp sẵn các **endpoint** vận hành để trả lời câu hỏi: ứng dụng còn sống không, sẵn sàng nhận request chưa, độ trễ p99 bao nhiêu, đang dùng bao nhiêu connection DB, đổi log level lúc chạy thế nào. Endpoint chính: `/actuator/health` (tổng hợp từ các `HealthIndicator` như db, diskSpace), `/health/liveness` và `/health/readiness`, `/metrics`, `/prometheus`, `/env`, `/configprops`, `/beans`, `/conditions`, `/loggers` (đổi level bằng POST), `/threaddump`, `/heapdump`.

**Mặc định qua HTTP chỉ expose `health`.** Muốn thêm thì đặt `management.endpoints.web.exposure.include=health,info,metrics,prometheus`.

> ⚠️ Bẫy bảo mật: expose `/actuator/**` ra internet. `heapdump` chứa toàn bộ bộ nhớ ứng dụng (mật khẩu, token, dữ liệu khách hàng), `env` lộ cấu hình, `loggers` cho người khác đổi log level. Chỉ expose cái cần, chạy Actuator trên **port riêng** (`management.server.port`) chỉ mở trong mạng nội bộ và/hoặc đặt sau Spring Security.

**Liveness và readiness** là hai câu hỏi khác nhau của Kubernetes:

- **Liveness**: "ứng dụng còn sống không hay đã treo cứng?" Fail thì Kubernetes **restart container**.
- **Readiness**: "đã sẵn sàng nhận traffic chưa?" Fail thì Kubernetes **ngừng route traffic tới pod** nhưng không restart.

Boot tự cập nhật trạng thái theo vòng đời: readiness chỉ sang `ACCEPTING_TRAFFIC` sau khi các runner chạy xong (`ApplicationReadyEvent`), và sang `REFUSING_TRAFFIC` khi bắt đầu shutdown.

> ⚠️ Bẫy kinh điển: cho liveness kiểm tra database. DB chập chờn 30 giây làm liveness của **mọi pod** fail, Kubernetes restart toàn bộ pod cùng lúc, các pod khởi động lại đồng loạt mở connection vào DB đang yếu, sự cố nhỏ thành sập toàn dịch vụ (cascading failure). Restart ứng dụng không chữa được DB. Liveness chỉ phản ánh trạng thái nội tại; dependency quan trọng (nếu cần) đưa vào readiness.

**Micrometer** là "SLF4J cho metrics": bạn viết code đo lường với API trung lập, còn metric đi tới Prometheus, Datadog hay OTLP chỉ phụ thuộc thư viện registry bạn thêm vào. Các loại meter: **Counter** (chỉ tăng, ví dụ tổng số đơn), **Gauge** (giá trị tức thời, ví dụ số đơn trong hàng đợi), **Timer** (đo thời gian, có histogram để tính percentile). Boot có sẵn metric của JVM, HTTP server, HikariCP, Tomcat. Boot 3 dùng Observation API và **Micrometer Tracing** thay cho Spring Cloud Sleuth.

**Bẫy lớn nhất của metric là cardinality.** Mỗi **tổ hợp giá trị tag** là một time series riêng mà Prometheus phải lưu. Gắn tag `userId` với một triệu người dùng là một triệu series cho mỗi metric, Prometheus hết bộ nhớ. Không bao giờ dùng `userId`, `orderId`, URL thô làm tag; Spring MVC dùng URI template (`/orders/{id}`) chính vì lý do này. Chi tiết từng người dùng thuộc về log và trace.

**Trả lời phỏng vấn:** *"Actuator cung cấp endpoint vận hành như health, metrics, prometheus, loggers, env, heapdump; mặc định qua HTTP chỉ expose health, và các endpoint nhạy cảm tôi đặt trên port management nội bộ hoặc sau Security. Liveness fail thì Kubernetes restart, readiness fail thì ngừng route traffic; liveness không được phụ thuộc DB để tránh restart hàng loạt. Micrometer là API metrics trung lập với Counter, Gauge, Timer; quan trọng nhất là giữ cardinality của tag thấp, không dùng userId hay URL thô."*

▶ Chạy thử: `mvn -q -f 05-spring-boot/examples/pom.xml test -Dtest=ActuatorHealthTest` — health indicator tự viết DOWN thì trạng thái tổng hợp DOWN và HTTP 503; khi chạy app (`spring-boot:run`) mở `http://localhost:8080/actuator/health` để thấy component `exchangeConnection`.

📖 Chi tiết: [Phần 8 của bản full](../05-spring-boot/01-spring-boot-auto-config.md#phần-8-actuator-và-micrometer)

---

## 10. Logging và MDC

Boot dùng mô hình **facade**: code gọi API của **SLF4J**, còn **Logback** (mặc định) là implementation thật sự ghi log; các thư viện dùng JCL, JUL, Log4j được "bắc cầu" về SLF4J nên mọi log đổ về một chỗ. Ba thói quen cần có: dùng placeholder `log.info("Order {}", id)` thay vì nối chuỗi; bọc `isDebugEnabled()` khi tham số tốn kém để tính; đặt exception ở tham số cuối để in cả stack trace. Cấu hình XML nâng cao thì đặt tên **`logback-spring.xml`** (không phải `logback.xml`) để dùng được `<springProfile>`.

**MDC (Mapped Diagnostic Context)** giải quyết bài toán: 200 request chạy cùng lúc, mỗi request sinh 20 dòng log, làm sao lọc đúng 20 dòng của một request? MDC là một **map gắn với thread hiện tại (ThreadLocal)** chứa `correlationId`, `traceId`...; Logback in nó vào mọi dòng log qua `%X{correlationId}` mà code không cần truyền gì. Thường đặt trong một filter.

Hai bẫy của MDC: **phải xóa trong `finally`** vì thread của Tomcat được tái sử dụng (không xóa thì request sau mang correlationId của request trước); và MDC **không tự truyền sang thread khác** (`@Async`, `CompletableFuture`, executor tự tạo), phải dùng `TaskDecorator` sao chép context, hoặc `ContextPropagatingTaskDecorator` có sẵn từ Boot 3.2.

> 💡 Liên hệ .NET: `ILogger.BeginScope` dựa trên `AsyncLocal` nên tự đi theo qua `await`; MDC của Java dựa trên ThreadLocal nên **không** tự sang thread khác. Dev .NET hay bị bất ngờ ở điểm này.

**Trả lời phỏng vấn:** *"Boot dùng SLF4J làm facade và Logback làm implementation mặc định, kèm bridge để log từ các framework khác đổ về một chỗ. MDC là map ThreadLocal để gắn correlationId hay traceId vào mọi dòng log; phải xóa trong finally vì thread được tái sử dụng, và nó không tự sang thread khác, nên với @Async tôi dùng TaskDecorator hoặc context propagation của Micrometer."*

📖 Chi tiết: [Phần 9 của bản full](../05-spring-boot/01-spring-boot-auto-config.md#phần-9-logging-slf4j-logback-mdc)

---

## 11. Luồng khởi động SpringApplication.run

Hiểu luồng khởi động giúp trả lời: "muốn chạy code khi ứng dụng sẵn sàng thì đặt ở đâu?", "web server được tạo lúc nào?", "khi nào Kubernetes bắt đầu gửi traffic?". Các bước chính:

1. **`new SpringApplication`**: nhìn classpath để xác định loại ứng dụng (`SERVLET` nếu có Spring MVC, `REACTIVE` nếu chỉ có WebFlux, `NONE` nếu không có gì), nạp các initializer và listener khai báo trong `META-INF/spring.factories`.
2. Phát **`ApplicationStartingEvent`**, sự kiện sớm nhất; lúc này chưa có Environment, chưa có context.
3. **Chuẩn bị Environment**: gom các nguồn property (dòng lệnh, biến môi trường, system properties), nạp file cấu hình theo profile, rồi phát `ApplicationEnvironmentPreparedEvent`. **Hệ thống logging được cấu hình ở đây**, đó là lý do `@PropertySource` (nạp muộn ở bước 5) không dùng được cho `logging.*`.
4. In banner, tạo `ApplicationContext` đúng loại, chạy `ApplicationContextInitializer`.
5. **`refresh()`**, nơi phần lớn công việc diễn ra: chạy BeanFactoryPostProcessor (component scan, `@Import`, **nạp auto-configuration**, tạo mọi bean definition), đăng ký BeanPostProcessor, **`onRefresh()` tạo embedded Tomcat** (chưa nhận kết nối), tạo mọi singleton không lazy, rồi **`finishRefresh()` start web server** để bắt đầu nhận kết nối.
6. Phát **`ApplicationStartedEvent`**, liveness chuyển sang `CORRECT`.
7. Gọi các **`ApplicationRunner`** và **`CommandLineRunner`** theo `@Order`.
8. Phát **`ApplicationReadyEvent`**, readiness chuyển sang `ACCEPTING_TRAFFIC`: Kubernetes bắt đầu gửi traffic.

Lỗi ở bất kỳ bước nào thì phát `ApplicationFailedEvent` và `FailureAnalyzer` in báo cáo dễ đọc.

Những điểm hay hỏi: `ApplicationRunner` nhận tham số đã được phân tích (tách option `--name=value`), còn `CommandLineRunner` nhận `String[]` thô; cả hai chạy sau refresh, trước `ApplicationReadyEvent`. Runner chạy lâu sẽ **trì hoãn readiness**: tốt cho warm-up cache, nhưng quá lâu thì vượt `startupProbe` và pod bị giết. Runner ném exception thì ứng dụng **khởi động thất bại**, không chạy tiếp. Listener cho event rất sớm (`ApplicationStartingEvent`) **không đăng ký được bằng `@Component`** vì lúc đó chưa có context nào để quét; phải đăng ký qua `spring.factories` hoặc `SpringApplication.addListeners(...)`. Muốn đo bước nào tốn thời gian khởi động thì dùng `BufferingApplicationStartup` kết hợp `/actuator/startup`.

**Trả lời phỏng vấn:** *"SpringApplication.run xác định loại ứng dụng từ classpath, phát ApplicationStartingEvent, chuẩn bị Environment gồm nạp file cấu hình và cấu hình logging, tạo ApplicationContext, rồi refresh: chạy BeanFactoryPostProcessor để component scan và nạp auto-config, đăng ký BeanPostProcessor, tạo embedded web server trong onRefresh, tạo singleton, rồi start web server. Sau đó phát ApplicationStartedEvent, chạy các runner, và cuối cùng ApplicationReadyEvent khi readiness chuyển sang nhận traffic. Listener cho event sớm phải đăng ký qua spring.factories vì lúc đó chưa có context."*

▶ Chạy thử: `mvn -q -f 05-spring-boot/examples/pom.xml test -Dtest=StartupRunnersTest` — so `CommandLineRunner` (args thô) với `ApplicationRunner` (option đã tách) và thứ tự `@Order`; thử ném exception trong một runner để thấy ứng dụng dừng khởi động.

📖 Chi tiết: [Phần 10 của bản full](../05-spring-boot/01-spring-boot-auto-config.md#phần-10-luồng-khởi-động-springapplicationrun)

---

## 12. Graceful shutdown và những thay đổi của Boot 3

**Graceful shutdown.** Khi Kubernetes xóa pod, nó gửi **SIGTERM**. Nếu ứng dụng tắt ngay, request đang xử lý dở bị cắt, mỗi lần deploy là một lần khách nhận lỗi. Bật `server.shutdown=graceful` (mặc định từ Boot 3.4) và đặt `spring.lifecycle.timeout-per-shutdown-phase` (mặc định 30s). Khi nhận SIGTERM: readiness chuyển sang `REFUSING_TRAFFIC`, web server ngừng nhận kết nối mới và chờ request đang chạy xong (tối đa bằng timeout), rồi hủy bean (`@PreDestroy`, đóng connection pool).

Trên Kubernetes cần thêm hai thứ. **`preStop` hook `sleep 5-10s`**: việc gửi SIGTERM và việc gỡ pod khỏi load balancer diễn ra **song song**, nên nếu không chờ, load balancer vẫn gửi request tới pod đã ngừng nhận kết nối. Và **`terminationGracePeriodSeconds`** (mặc định 30s) phải **lớn hơn** preStop cộng timeout, nếu không ứng dụng bị SIGKILL giữa chừng. Nhớ rằng `kill -9` không có graceful shutdown nào cả.

**Boot 3 thay đổi gì** (hay hỏi khi bạn kể về migration): yêu cầu **Java 17**; chuyển từ `javax.*` sang **`jakarta.*`** (`jakarta.persistence`, `jakarta.servlet`, `jakarta.validation`; riêng package thuộc JDK như `javax.sql.DataSource` không đổi), kéo theo mọi thư viện bên thứ ba phải có bản hỗ trợ Jakarta; Hibernate 6; Spring Security 6 bỏ `WebSecurityConfigurerAdapter`, thay bằng bean `SecurityFilterChain`; auto-config **chỉ** đăng ký qua file `.imports`; **trailing slash matching bị tắt** (`/orders/` không còn khớp `/orders`); Micrometer Tracing thay Sleuth. Chiến lược: lên Boot 2.7 và xử lý hết deprecation, lên Java 17, rồi dùng OpenRewrite để lên 3.x, thêm `spring-boot-properties-migrator` tạm thời để biết property nào đã đổi tên, và chạy toàn bộ test.

**Trả lời phỏng vấn:** *"Graceful shutdown, mặc định từ Boot 3.4, khi nhận SIGTERM sẽ chuyển readiness sang từ chối traffic, ngừng nhận kết nối mới, chờ request đang chạy tới timeout-per-shutdown-phase, rồi hủy bean. Trên Kubernetes tôi thêm preStop sleep vài giây để load balancer kịp gỡ pod, và đặt terminationGracePeriodSeconds lớn hơn preStop cộng timeout. Với Boot 3, thay đổi lớn là Java 17 và javax sang jakarta; những lỗi âm thầm cần kiểm tra là trailing slash, auto-config qua spring.factories và HQL của Hibernate 6."*

📖 Chi tiết: [Phần 11](../05-spring-boot/01-spring-boot-auto-config.md#phần-11-embedded-server-và-graceful-shutdown) và [Phần 12 của bản full](../05-spring-boot/01-spring-boot-auto-config.md#phần-12-migration-boot-2--3)

---

## Câu hỏi phỏng vấn hay gặp nhất

**Q1. Spring Boot khác Spring Framework thế nào?**
<details><summary>Đáp án</summary>

Boot không phải framework mới mà là lớp xây trên Spring Framework, chọn sẵn mặc định để ứng dụng chạy được ngay.

Nó thêm auto-configuration theo classpath và property, starter cùng BOM quản lý version, embedded server, externalized config và Actuator. Mọi bean Boot tạo đều là bean Spring bình thường, đăng ký có điều kiện. Điểm cộng: nói rõ "Boot không sinh code, nó lùi lại khi bạn tự khai báo bean".

</details>

**Q2. `@SpringBootApplication` gồm những gì? Vì sao class main nên ở package gốc?**
<details><summary>Đáp án</summary>

Gồm `@SpringBootConfiguration`, `@EnableAutoConfiguration` và `@ComponentScan`.

`@ComponentScan` chỉ quét package của class main và package con, nên class main đặt sai chỗ thì bean không được tạo, controller trả 404. `@SpringBootConfiguration` còn là điểm mà test slice đi ngược lên package cha để tìm. Điểm cộng: biết filter `AutoConfigurationExcludeFilter` ngăn auto-config bị quét như component thường.

</details>

**Q3. Auto-configuration hoạt động thế nào?**
<details><summary>Đáp án</summary>

`@EnableAutoConfiguration` import `AutoConfigurationImportSelector`, một `DeferredImportSelector`, đọc danh sách class từ file `AutoConfiguration.imports` của mọi jar, lọc exclude và condition, sắp thứ tự before/after, rồi xử lý như các class `@Configuration`.

Vì được xử lý sau cấu hình của người dùng, `@ConditionalOnMissingBean` cho phép người dùng ghi đè bất kỳ bean nào. Điểm cộng: nêu thay đổi từ `spring.factories` sang `.imports` ở Boot 2.7/3.0, bước lọc nhanh bằng metadata biên dịch sẵn, và debug bằng `--debug`.

</details>

**Q4. Vì sao auto-config "lùi lại" khi bạn tự khai báo bean? `@ConditionalOnMissingBean` trong config của app có vấn đề gì?**
<details><summary>Đáp án</summary>

Vì cấu hình của người dùng được xử lý trước nhờ `DeferredImportSelector`, nên khi tới `@ConditionalOnMissingBean` của auto-config, bean của bạn đã có trong registry và điều kiện sai.

Trong cấu hình của chính ứng dụng thì thứ tự xử lý các class không được đảm bảo, nên `@ConditionalOnMissingBean` cho kết quả không ổn định. Điểm cộng: đề xuất thay bằng `@Profile`, `@ConditionalOnProperty`, hoặc đưa vào một auto-config nội bộ.

</details>

**Q5. Làm sao tắt một auto-config cụ thể?**
<details><summary>Đáp án</summary>

Dùng `@SpringBootApplication(exclude = X.class)` hoặc property `spring.autoconfigure.exclude`.

Cách khác: tự định nghĩa bean để auto-config lùi lại, hoặc đặt property tắt nếu auto-config có `@ConditionalOnProperty`. Điểm cộng: chọn đúng cách theo mục đích, muốn thay thế thì tự định nghĩa bean, muốn bỏ hẳn thì exclude.

</details>

**Q6. Thêm một dependency mới, tự nhiên mọi endpoint yêu cầu login. Debug thế nào?**
<details><summary>Đáp án</summary>

Dependency mới, trực tiếp hoặc gián tiếp, đã đưa Spring Security lên classpath và kích hoạt `@ConditionalOnClass` của security auto-config.

Dùng `mvn dependency:tree` tìm ai kéo thư viện vào, chạy `--debug` hoặc `/actuator/conditions` xem positive match mới. Xử lý: exclude dependency gián tiếp, exclude auto-config, hoặc tự cấu hình `SecurityFilterChain`. Điểm cộng: kể đúng hiện tượng basic auth với mật khẩu sinh ngẫu nhiên in ra log.

</details>

**Q7. Thứ tự ưu tiên property?**
<details><summary>Đáp án</summary>

Từ cao xuống: property của test, tham số dòng lệnh, `SPRING_APPLICATION_JSON`, system properties, biến môi trường, file cấu hình, `@PropertySource`, default properties.

Trong nhóm file: file theo profile bên ngoài jar, file chung bên ngoài jar, file theo profile trong jar, file chung trong jar. Điểm cộng: biết `@PropertySource` không dùng được cho `logging.*` vì nạp quá muộn, và dùng `/actuator/env/<key>` để xem nguồn nào đã thắng.

</details>

**Q8. `@Value` và `@ConfigurationProperties` khác nhau thế nào?**
<details><summary>Đáp án</summary>

`@Value` lấy từng giá trị và hỗ trợ SpEL; `@ConfigurationProperties` bind cả nhóm có cấu trúc vào object an toàn kiểu.

`@ConfigurationProperties` có relaxed binding đầy đủ, chuyển đổi `Duration`/`DataSize`, validation fail khi khởi động với `@Validated`, metadata cho IDE, bất biến khi dùng record và dễ test. Điểm cộng: so với Options pattern + `ValidateOnStart` của .NET.

</details>

**Q9. Profile dùng thế nào cho đúng?**
<details><summary>Đáp án</summary>

Kích hoạt bằng `spring.profiles.active` (nhiều profile cùng lúc được), ảnh hưởng tới file `application-{profile}.yml`, document có `spring.config.activate.on-profile`, và bean có `@Profile`.

Chỉ dùng profile cho khác biệt môi trường, khác biệt nghiệp vụ thì đưa vào property. Không đặt `spring.profiles.active` trong file theo profile (lỗi từ Boot 2.4), dùng profile groups. Điểm cộng: nhắc nguyên tắc 12-factor "build một lần, chạy mọi nơi".

</details>

**Q10. Liveness và readiness probe khác nhau thế nào?**
<details><summary>Đáp án</summary>

Liveness fail thì Kubernetes restart container; readiness fail thì Kubernetes ngừng route traffic tới pod.

Liveness không được phụ thuộc DB hay dịch vụ ngoài, để tránh restart hàng loạt khi dependency chập chờn. Boot cập nhật hai trạng thái theo vòng đời: readiness nhận traffic sau `ApplicationReadyEvent`, từ chối khi bắt đầu shutdown. Điểm cộng: mô tả được kịch bản cascading failure khi liveness kiểm tra DB.

</details>

**Q11. Actuator có rủi ro bảo mật gì?**
<details><summary>Đáp án</summary>

`heapdump` lộ toàn bộ bộ nhớ (secret, dữ liệu khách hàng), `env` lộ cấu hình, `loggers` cho phép đổi log level.

Mặc định HTTP chỉ expose `health`. Chỉ expose cái cần, chạy trên `management.server.port` nội bộ, đặt sau Spring Security; Boot 3 mặc định che mọi giá trị trong `/env`. Điểm cộng: tách port management để không bao giờ public ra internet.

</details>

**Q12. Metric có tag `userId` làm Prometheus quá tải. Giải thích và sửa.**
<details><summary>Đáp án</summary>

Mỗi tổ hợp giá trị tag là một time series; tag cardinality cao như userId, orderId, URL thô tạo ra hàng triệu series.

Sửa: bỏ tag cardinality cao, gom nhóm (hạng khách, vùng), dùng URI template; chi tiết từng người dùng đưa vào log hoặc trace. Có thể dùng `MeterFilter` để chặn. Điểm cộng: phân biệt vai trò metric (tổng hợp) với log và trace (chi tiết từng sự kiện).

</details>

**Q13. MDC là gì? Vấn đề với thread pool?**
<details><summary>Đáp án</summary>

MDC là map ThreadLocal để gắn ngữ cảnh như correlationId vào mọi dòng log.

Phải xóa trong `finally` vì thread được tái sử dụng; không tự truyền sang thread khác nên với `@Async` cần `TaskDecorator` hoặc `ContextPropagatingTaskDecorator` (Boot 3.2+). Điểm cộng: so sánh với `BeginScope` của .NET dựa trên `AsyncLocal` nên tự đi theo `await`.

</details>

**Q14. Mô tả các bước khởi động Spring Boot.**
<details><summary>Đáp án</summary>

Xác định loại ứng dụng, chuẩn bị Environment và logging, tạo context, refresh, phát started event, chạy runner, phát ready event.

Trong refresh: BeanFactoryPostProcessor làm component scan và nạp auto-config, đăng ký BeanPostProcessor, `onRefresh` tạo web server, tạo singleton, rồi start web server. Điểm cộng: listener cho event sớm phải đăng ký qua `spring.factories`, và runner chạy lâu trì hoãn readiness.

</details>

**Q15. Graceful shutdown hoạt động thế nào? Cấu hình gì cho Kubernetes?**
<details><summary>Đáp án</summary>

Bật `server.shutdown=graceful` (mặc định từ Boot 3.4) với `timeout-per-shutdown-phase`; nhận SIGTERM thì readiness từ chối, web server ngừng nhận request mới, chờ request đang chạy, rồi hủy bean.

Kubernetes cần `preStop` sleep vài giây và `terminationGracePeriodSeconds` lớn hơn preStop cộng timeout. Điểm cộng: giải thích vì sao cần preStop (gỡ endpoint và gửi SIGTERM chạy song song).

</details>

**Q16. Thiết kế custom starter cho thư viện nội bộ.**
<details><summary>Đáp án</summary>

Tách module `xxx-spring-boot-autoconfigure` (auto-config, properties, file `.imports`) và `xxx-spring-boot-starter` (chỉ gom dependency).

Auto-config dùng `@ConditionalOnClass`, `@ConditionalOnProperty`, `@ConditionalOnMissingBean` trên từng bean; properties là record có validation; test bằng `ApplicationContextRunner`; tên không bắt đầu bằng `spring-boot-`. Điểm cộng: cung cấp interface `Customizer` để người dùng tinh chỉnh bean mà không phải thay hẳn.

</details>

**Q17. Những thay đổi chính khi lên Boot 3?**
<details><summary>Đáp án</summary>

Java 17, `javax` sang `jakarta`, Hibernate 6, Security 6 bỏ `WebSecurityConfigurerAdapter`, auto-config chỉ qua `.imports`, trailing slash matching bị tắt, Micrometer Tracing thay Sleuth.

Chiến lược: lên 2.7 xử lý deprecation, lên Java 17, dùng OpenRewrite, thêm properties-migrator tạm thời, chạy toàn bộ test. Điểm cộng: nêu các lỗi âm thầm cần kiểm tra (trailing slash, auto-config qua `spring.factories`, HQL của Hibernate 6).

</details>

**Q18. App khởi động chậm 40 giây. Bạn tối ưu thế nào?**
<details><summary>Đáp án</summary>

Đo trước khi sửa: `BufferingApplicationStartup` kết hợp `/actuator/startup` để biết bước nào, bean nào tốn thời gian.

Nguyên nhân hay gặp: component scan quá rộng, Hibernate khởi tạo metamodel lớn, Flyway migration, gọi dịch vụ ngoài khi khởi tạo bean, warm-up cache đồng bộ. Giải pháp: thu hẹp scan, exclude auto-config không dùng, chuyển warm-up sang chạy sau ready, CDS/AppCDS, CRaC, native image. Điểm cộng: CPU limit thấp trên Kubernetes làm khởi động chậm hẳn vì JIT cần CPU.

</details>

---

## Bẫy kinh điển (tóm tắt)

1. **"Có `@RestController` là Spring tự tìm thấy."** Sai vì component scan chỉ quét package của class main và package con. Nói đúng: "Class main đặt ở package gốc, nếu không bean không được tạo và controller trả 404."

2. **"Thư viện cũ vẫn chạy bình thường sau khi lên Boot 3."** Sai vì Boot 3 chỉ đọc `AutoConfiguration.imports`; auto-config đăng ký qua `spring.factories` im lặng không chạy. Nói đúng: "Chuyển sang file `.imports` và `@AutoConfiguration`."

3. **"Dùng `@PropertySource("classpath:extra.yml")` để nạp thêm cấu hình."** Sai vì `@PropertySource` mặc định không đọc YAML, có ưu tiên thấp và nạp sau khi logging đã cấu hình. Nói đúng: "Dùng `spring.config.import`."

4. **"File prod tự bật thêm profile bằng `spring.profiles.active`."** Sai vì từ Boot 2.4 việc này gây lỗi khi khởi động. Nói đúng: "Dùng profile groups `spring.profiles.group.prod`."

5. **"Liveness nên kiểm tra mọi dependency."** Sai vì DB chập chờn làm Kubernetes restart toàn bộ pod, gây cascading failure. Nói đúng: "Liveness chỉ phản ánh trạng thái nội tại; dependency nếu cần thì đưa vào readiness."

6. **"Expose hết `/actuator/**` cho tiện giám sát."** Sai vì lộ heapdump chứa secret, lộ env, cho người khác đổi log level. Nói đúng: "Chỉ expose cái cần, port management nội bộ, đặt sau Spring Security."

7. **"Muốn chỉnh Jackson thì định nghĩa một `ObjectMapper` mới."** Sai vì bean mới làm auto-config lùi lại và mất toàn bộ cấu hình mặc định của Boot. Nói đúng: "Dùng `Jackson2ObjectMapperBuilderCustomizer` để tinh chỉnh."

8. **"`spring.jpa.open-in-view` mặc định `true` là ổn."** Sai vì nó giữ `EntityManager` (và có thể connection) suốt request, cho lazy loading ẩn lúc serialize response, gây N+1 và giữ connection lâu; Boot còn in cảnh báo khi khởi động. Nói đúng: "Đặt `false` cho REST API, fetch dữ liệu cần thiết trong tầng service."

---

## Checklist trước buổi phỏng vấn

- [ ] Giải thích được Boot giải quyết gì so với Spring thuần, và vì sao nói Boot "không sinh code, chỉ đăng ký bean có điều kiện".
- [ ] Giải thích được starter, BOM và cách quản lý version.
- [ ] Kể được ba thành phần của `@SpringBootApplication` và hậu quả khi class main không ở package gốc.
- [ ] Mô tả được từng bước nạp auto-configuration, vai trò của `DeferredImportSelector` và file `AutoConfiguration.imports` (thay `spring.factories` từ Boot 3).
- [ ] Giải thích được `@ConditionalOnClass`, `@ConditionalOnMissingBean`, `@ConditionalOnProperty`, và debug bằng `--debug` hay `/actuator/conditions`.
- [ ] Mô tả được cấu trúc một custom starter và cách test bằng `ApplicationContextRunner`.
- [ ] Nhớ thứ tự ưu tiên property (dòng lệnh > system property > biến môi trường > file) và quy luật trong nhóm file.
- [ ] Dùng đúng profile và profile groups, biết vì sao không phân nhánh nghiệp vụ theo profile.
- [ ] So sánh được `@Value` với `@ConfigurationProperties`, đặc biệt validation fail khi khởi động.
- [ ] Phân biệt được liveness với readiness, biết bảo vệ Actuator và giữ cardinality tag thấp.
- [ ] Kể được các bước của `SpringApplication.run` và thời điểm readiness chuyển sang nhận traffic.
- [ ] Giải thích được graceful shutdown cùng `preStop` và `terminationGracePeriodSeconds` trên Kubernetes.
