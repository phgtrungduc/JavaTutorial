# 05.01. Spring Boot: Auto-configuration, cấu hình và vận hành

> Mức độ ưu tiên: ⭐⭐⭐ (rất hay hỏi) — Thời gian ôn đề xuất: 5–6 giờ

## Mục lục

- [Checklist kiến thức cần nắm](#checklist-kiến-thức-cần-nắm)
- [Phần 1: Spring Boot là gì, starter](#phần-1-spring-boot-là-gì-starter)
- [Phần 2: @SpringBootApplication](#phần-2-springbootapplication)
- [Phần 3: Auto-configuration hoạt động thế nào](#phần-3-auto-configuration-hoạt-động-thế-nào)
- [Phần 4: Viết custom starter](#phần-4-viết-custom-starter)
- [Phần 5: Externalized configuration và thứ tự ưu tiên property](#phần-5-externalized-configuration-và-thứ-tự-ưu-tiên-property)
- [Phần 6: Profiles](#phần-6-profiles)
- [Phần 7: @Value vs @ConfigurationProperties](#phần-7-value-vs-configurationproperties)
- [Phần 8: Actuator và Micrometer](#phần-8-actuator-và-micrometer)
- [Phần 9: Logging: SLF4J, Logback, MDC](#phần-9-logging-slf4j-logback-mdc)
- [Phần 10: Luồng khởi động SpringApplication.run](#phần-10-luồng-khởi-động-springapplicationrun)
- [Phần 11: Embedded server và graceful shutdown](#phần-11-embedded-server-và-graceful-shutdown)
- [Phần 12: Migration Boot 2 → 3](#phần-12-migration-boot-2--3)
- [Phần 13: GraalVM native image](#phần-13-graalvm-native-image)
- [Góc nhìn từ .NET](#góc-nhìn-từ-net)
- [Câu hỏi phỏng vấn thường gặp](#câu-hỏi-phỏng-vấn-thường-gặp)
- [Bẫy thường gặp & câu hỏi follow-up](#bẫy-thường-gặp--câu-hỏi-follow-up)
- [Bài tập thực hành](#bài-tập-thực-hành)
- [Tài liệu tham khảo](#tài-liệu-tham-khảo)

## Checklist kiến thức cần nắm

Sau khi học xong file này, bạn nên tự kiểm tra xem mình đã làm được những việc sau chưa:

- [ ] Giải thích được Spring Boot giải quyết những vấn đề gì so với Spring Framework thuần, và vì sao nói Boot "không phải framework mới".
- [ ] Giải thích được starter là gì, và cách Boot quản lý version thư viện qua BOM `spring-boot-dependencies` / `spring-boot-starter-parent`.
- [ ] Biết `@SpringBootApplication` gồm `@SpringBootConfiguration`, `@EnableAutoConfiguration`, `@ComponentScan`, và vì sao class main nên nằm ở package gốc.
- [ ] Mô tả được từng bước cách Boot nạp auto-configuration, và biết file `AutoConfiguration.imports` (Boot 2.7+, bắt buộc từ 3.0) đã thay `spring.factories`.
- [ ] Kể được các `@ConditionalOn...` phổ biến và giải thích vì sao auto-config "lùi lại" khi bạn tự định nghĩa bean.
- [ ] Biết debug auto-config bằng `--debug` (condition evaluation report) và `/actuator/conditions`.
- [ ] Tự viết được một custom starter gồm module autoconfigure và module starter, đặt tên đúng quy ước, có test bằng `ApplicationContextRunner`.
- [ ] Nhớ thứ tự ưu tiên các nguồn property (command line thắng biến môi trường, biến môi trường thắng file cấu hình...).
- [ ] Biết vị trí file cấu hình, `spring.config.import`, file theo profile, và YAML nhiều document.
- [ ] Dùng được profile: `spring.profiles.active`, `@Profile`, profile groups, `spring.config.activate.on-profile`.
- [ ] So sánh được `@Value` với `@ConfigurationProperties`: relaxed binding, an toàn kiểu, validation lúc khởi động, bind vào record.
- [ ] Biết các endpoint Actuator chính, cách bảo vệ chúng, và phân biệt được liveness với readiness probe trên Kubernetes.
- [ ] Dùng được Micrometer: Counter, Timer, Gauge, Observation API, tracing (thay cho Sleuth), và hiểu vấn đề cardinality của tag.
- [ ] Hiểu kiến trúc SLF4J + Logback, `logback-spring.xml`, MDC và vì sao MDC bị mất khi sang thread pool.
- [ ] Kể được các bước trong `SpringApplication.run()` và các event khởi động theo đúng thứ tự.
- [ ] Biết cấu hình embedded Tomcat (thread pool, connection) và cơ chế graceful shutdown, kể cả các thiết lập cần cho Kubernetes.
- [ ] Kể được các thay đổi lớn của Boot 3: Java 17, `javax.*` sang `jakarta.*`, Hibernate 6, Security 6... và có chiến lược migration.
- [ ] Giải thích được GraalVM native image: AOT, giả định "closed-world", và trade-off so với JVM.

---

## Phần 1: Spring Boot là gì, starter

### 1.1. Bài toán: dựng một ứng dụng Spring thuần mất bao nhiêu công?

Trước khi có Spring Boot, để có một REST API đơn giản kết nối PostgreSQL, bạn phải tự làm hàng loạt việc:

1. **Khai báo bean hạ tầng bằng tay**: `DataSource` với connection pool, `EntityManagerFactory`, `TransactionManager`, `DispatcherServlet`, `ObjectMapper` của Jackson, bộ chuyển đổi message HTTP... Mỗi thứ vài chục dòng XML hoặc Java config.
2. **Chọn version thư viện**: Spring 5.3.x đi với Hibernate bản nào, Jackson bản nào, Tomcat bản nào? Chọn lệch là gặp `NoSuchMethodError` lúc chạy.
3. **Đóng gói WAR và deploy lên Tomcat cài sẵn** trên server, cấu hình Tomcat riêng.
4. **Tự làm health check, metrics** để hệ thống giám sát biết ứng dụng còn sống.
5. **Tự xoay xở cấu hình theo môi trường** (dev, test, prod).

Phần lớn công sức này giống hệt nhau ở mọi dự án.

### 1.2. Spring Boot giải quyết thế nào

**Spring Boot** là một lớp "**opinionated**" (có sẵn quan điểm, tức là chọn sẵn mặc định hợp lý) xây trên Spring Framework, giúp tạo ứng dụng sẵn sàng chạy production một cách nhanh chóng. Tương ứng với từng vấn đề ở trên:

| Vấn đề với Spring thuần | Boot giải quyết bằng |
|---|---|
| Cấu hình XML/Java config dài dòng cho DataSource, MVC, Jackson... | **Auto-configuration**: tự đăng ký bean dựa trên thư viện có trên classpath và property bạn đặt |
| Chọn version thư viện tương thích nhau | **Dependency management**: BOM `spring-boot-dependencies` chốt sẵn một bộ version đã được kiểm thử cùng nhau |
| Deploy WAR lên Tomcat bên ngoài | **Embedded server**: Tomcat nằm trong ứng dụng, chạy bằng `java -jar` (fat jar / uber jar) |
| Health check, metrics phải tự làm | **Actuator** |
| Cấu hình theo môi trường | **Externalized configuration** và **profiles** |

Điểm quan trọng hay bị hỏi: **Boot không sinh code và không phải một framework mới.** Mọi thứ Boot làm chỉ là **đăng ký sẵn các bean Spring bình thường, có điều kiện**. Ví dụ `DataSource` mà Boot tạo cho bạn cũng chính là một `HikariDataSource` y như bạn tự khai báo bằng `@Bean`. Bạn khai báo bean của riêng mình thì Boot lùi lại (Phần 3).

> 💡 **Hình dung đời thường**: Spring Framework giống một bộ đồ nghề đầy đủ, nhưng bạn phải tự lắp từng món. Spring Boot giống một **căn hộ đã có nội thất cơ bản**: dọn vào ở được ngay, và nếu bạn không thích cái sofa có sẵn thì mang sofa của mình vào, cái cũ tự được dọn đi.

### 1.3. Starter

**Bài toán.** Muốn làm web REST, bạn cần Spring MVC, Jackson (để chuyển JSON), một web server, và đúng version của từng cái. Liệt kê từng dependency vừa dài vừa dễ sai.

**Starter** là một dependency "gom" (thường không chứa code gì), mà mục đích duy nhất là **kéo theo đúng bộ thư viện cần cho một tính năng**. Thêm một starter là có đủ.

| Starter | Kéo theo |
|---|---|
| `spring-boot-starter-web` | Spring MVC, Jackson, embedded Tomcat. Lưu ý: từ Boot 2.3 **không** còn kèm Bean Validation, phải thêm `spring-boot-starter-validation` |
| `spring-boot-starter-data-jpa` | Hibernate, Spring Data JPA, HikariCP, spring-jdbc |
| `spring-boot-starter-webflux` | WebFlux, Reactor Netty |
| `spring-boot-starter-security` | Spring Security |
| `spring-boot-starter-actuator` | Actuator, Micrometer |
| `spring-boot-starter-test` | JUnit 5, Mockito, AssertJ, Spring Test, JSONPath, Awaitility... |

Starter thường đi cặp với các auto-configuration tương ứng (nằm trong `spring-boot-autoconfigure`): starter đưa thư viện lên classpath, auto-config thấy thư viện đó thì đăng ký bean.

**Quản lý version.** Cách phổ biến nhất trong Maven là kế thừa `spring-boot-starter-parent`:

```xml
<parent>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-parent</artifactId>
    <version>3.3.5</version> <!-- ví dụ một bản 3.x -->
</parent>

<dependencies>
    <dependency>
        <groupId>org.springframework.boot</groupId>
        <artifactId>spring-boot-starter-web</artifactId>
        <!-- không cần ghi version: lấy từ BOM của Boot -->
    </dependency>
</dependencies>
```

**BOM (Bill of Materials)** là một file pom chỉ chứa danh sách "thư viện X dùng version Y". `spring-boot-starter-parent` kế thừa BOM `spring-boot-dependencies`, nên mọi thư viện phổ biến (Jackson, Hibernate, Tomcat, Kafka client...) đều đã được chốt version.

- Nếu dự án đã có parent riêng (ví dụ parent của công ty): import BOM `spring-boot-dependencies` trong `<dependencyManagement>` với `<scope>import</scope>`.
- Gradle: dùng plugin `org.springframework.boot` cùng `io.spring.dependency-management`, hoặc `platform(...)`.
- Muốn ghi đè version một thư viện: đặt property tương ứng (ví dụ `<jackson-bom.version>`). Nhưng cẩn thận: bạn đang phá bộ version mà Boot đã kiểm thử cùng nhau.

> 💡 **Liên hệ .NET**: starter giống một NuGet package kèm extension method `AddXxx()` (ví dụ `AddDbContext`, `AddAuthentication`). Khác biệt: trong .NET thêm package xong vẫn phải gọi `AddXxx()` thì mới có gì; trong Boot, **chỉ cần có jar trên classpath** là auto-config đã có thể kích hoạt.

**Khi phỏng vấn, trả lời gọn như sau:** *"Spring Boot xây trên Spring Framework, cung cấp auto-configuration dựa trên classpath và property, starter cùng BOM để quản lý version tương thích, embedded server để chạy bằng `java -jar`, externalized config và Actuator. Boot không sinh code; nó chỉ đăng ký sẵn các bean Spring bình thường có điều kiện, và lùi lại khi bạn tự khai báo bean. Starter là dependency gom các thư viện cho một tính năng, đi cặp với auto-config tương ứng."*

---

## Phần 2: @SpringBootApplication

### 2.1. Một annotation, ba vai trò

Ứng dụng Boot nào cũng bắt đầu bằng:

```java
@SpringBootApplication
public class OrderApplication {
    public static void main(String[] args) {
        SpringApplication.run(OrderApplication.class, args);
    }
}
```

`@SpringBootApplication` là annotation gộp, tương đương với:

```java
@SpringBootConfiguration   // = @Configuration, đánh dấu đây là config chính (test tìm nó để dựng context)
@EnableAutoConfiguration   // bật cơ chế auto-configuration
@ComponentScan(excludeFilters = {
    @Filter(type = FilterType.CUSTOM, classes = TypeExcludeFilter.class),
    @Filter(type = FilterType.CUSTOM, classes = AutoConfigurationExcludeFilter.class) })
public class OrderApplication { ... }
```

Giải thích từng phần:

1. **`@SpringBootConfiguration`**: thực chất là `@Configuration`, nên class main cũng có thể chứa method `@Bean`. Điểm đặc biệt: các test như `@SpringBootTest`, `@WebMvcTest` **tìm class này bằng cách đi ngược lên các package cha** của class test, rồi dùng nó làm cấu hình gốc để dựng context. Vì vậy mỗi ứng dụng chỉ nên có một class mang annotation này.

2. **`@EnableAutoConfiguration`**: bật cơ chế auto-configuration (Phần 3).

3. **`@ComponentScan`**: quét **package của class main và mọi package con**. Do đó class main nên nằm ở **package gốc** (ví dụ `com.example.order`), còn controller, service nằm ở `com.example.order.web`, `com.example.order.service`... Kèm theo là hai filter:
   - `AutoConfigurationExcludeFilter` ngăn các class auto-config bị quét như component thường. Lý do: auto-config phải đi qua cơ chế riêng để được **sắp thứ tự và đánh giá condition đúng lúc** (sau cấu hình của bạn). Nếu bị quét như component thường, chúng sẽ được xử lý quá sớm, và `@ConditionalOnMissingBean` cho kết quả sai.
   - `TypeExcludeFilter` cho phép test slice loại bớt các bean không liên quan.

### 2.2. Loại trừ một auto-configuration

Khi bạn không muốn một auto-config nào đó chạy (ví dụ có thư viện JDBC trên classpath nhưng ứng dụng không cần DataSource):

```java
@SpringBootApplication(exclude = DataSourceAutoConfiguration.class)
```

Hoặc trong file cấu hình: `spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration`.

> ⚠️ Lỗi kinh điển: đặt class main ở `com.example.order.app`, còn service ở `com.example.order.service`. `service` không phải package con của `app`, nên không được quét. Hậu quả: `NoSuchBeanDefinitionException`, hoặc controller không được đăng ký và mọi request trả 404.

**Khi phỏng vấn, trả lời gọn như sau:** *"`@SpringBootApplication` gộp ba annotation: `@SpringBootConfiguration` là một `@Configuration` mà test dùng để tìm cấu hình gốc, `@EnableAutoConfiguration` bật auto-config, và `@ComponentScan` quét package của class main cùng package con, có filter loại các class auto-config ra để chúng được xử lý đúng thứ tự. Vì vậy class main nên đặt ở package gốc. Muốn tắt một auto-config thì dùng `exclude` hoặc `spring.autoconfigure.exclude`."*

---

## Phần 3: Auto-configuration hoạt động thế nào

### 3.1. Bài toán: làm sao Boot "biết" phải tạo bean gì?

Bạn thêm `spring-boot-starter-data-jpa` và PostgreSQL driver, đặt `spring.datasource.url`, và ứng dụng tự có `DataSource`, `EntityManagerFactory`, `TransactionManager`. Bạn không viết một dòng cấu hình nào. Boot làm điều đó thế nào? Và nếu bạn tự khai báo `DataSource` của mình, sao Boot không tạo thêm một cái nữa?

Ý tưởng cốt lõi: Boot mang theo **hàng trăm class cấu hình** (auto-configuration class), mỗi class lo một mảng (DataSource, JPA, Jackson, Web MVC...). Mỗi class gắn **điều kiện**: "chỉ áp dụng nếu có class X trên classpath", "chỉ tạo bean này nếu người dùng chưa tự tạo". Lúc khởi động, Boot duyệt qua tất cả, giữ lại những class có điều kiện đúng.

### 3.2. Từng bước nạp auto-configuration

```
@EnableAutoConfiguration
   └─ @Import(AutoConfigurationImportSelector.class)   (DeferredImportSelector: xử lý SAU config của user)
         │
         ├─ 1. Đọc danh sách ứng viên từ:
         │      META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports
         │      (trong mọi jar trên classpath; Boot 3.x có ~150+ class)
         ├─ 2. Loại bỏ exclude (annotation + spring.autoconfigure.exclude)
         ├─ 3. Lọc nhanh bằng metadata biên dịch sẵn (spring-autoconfigure-metadata.properties)
         │      cho @ConditionalOnClass... -> không cần load class
         ├─ 4. Sắp xếp theo @AutoConfiguration(before/after), @AutoConfigureOrder
         └─ 5. Mỗi class được xử lý như @Configuration, condition đánh giá trên class và từng @Bean
```

Giải thích từng bước:

0. **Điểm khởi đầu.** `@EnableAutoConfiguration` import `AutoConfigurationImportSelector`. Đây là một **`DeferredImportSelector`**, nghĩa là nó được xử lý **sau** toàn bộ cấu hình của bạn (component scan, các class `@Configuration` của bạn). Chi tiết này cực kỳ quan trọng, sẽ giải thích ở 3.3.

1. **Đọc danh sách ứng viên.** Selector đọc file `META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports` trong **mọi jar** trên classpath. Mỗi dòng trong file là tên một class auto-config. Riêng jar `spring-boot-autoconfigure` của Boot 3.x đã liệt kê khoảng 150+ class.

2. **Loại bỏ những class bị exclude** (qua `exclude` của annotation hoặc property `spring.autoconfigure.exclude`).

3. **Lọc nhanh không cần nạp class.** Nạp hàng trăm class vào JVM chỉ để kiểm tra `@ConditionalOnClass` thì tốn thời gian. Vì vậy lúc build, Boot sinh sẵn file `spring-autoconfigure-metadata.properties` ghi lại điều kiện của từng auto-config. Lúc chạy, Boot đọc file này để loại sớm những class chắc chắn không thỏa (ví dụ thiếu class Kafka trên classpath thì bỏ luôn `KafkaAutoConfiguration`).

4. **Sắp xếp** theo `@AutoConfiguration(before = ..., after = ...)` và `@AutoConfigureOrder`. Ví dụ JPA auto-config phải chạy sau DataSource auto-config, vì nó cần bean `DataSource`.

5. **Xử lý từng class như một `@Configuration` bình thường.** Condition được đánh giá ở cấp class, rồi ở cấp từng method `@Bean`. Method nào thỏa điều kiện thì bean đó được đăng ký.

**Lịch sử thay đổi (hay hỏi):**
- **Boot 1.x đến 2.6**: danh sách auto-config đặt trong `META-INF/spring.factories`, dưới key `org.springframework.boot.autoconfigure.EnableAutoConfiguration`.
- **Boot 2.7**: giới thiệu file `META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports` (mỗi dòng một class) và annotation `@AutoConfiguration`. `spring.factories` vẫn được hỗ trợ cho mục đích này nhưng đã deprecated.
- **Boot 3.0**: **bỏ hỗ trợ** đăng ký auto-config qua `spring.factories`, **chỉ** dùng `AutoConfiguration.imports`. Lưu ý `spring.factories` vẫn được dùng cho những thứ khác: `ApplicationListener`, `EnvironmentPostProcessor`, `FailureAnalyzer`...

> ⚠️ Hệ quả thực tế: một thư viện nội bộ cũ đăng ký auto-config qua `spring.factories` sẽ **im lặng không chạy** sau khi nâng lên Boot 3. Không lỗi, chỉ là bean của thư viện đó không còn.

### 3.3. Nguyên tắc vàng: auto-config lùi lại khi bạn tự định nghĩa bean

Xem một auto-config thật (rút gọn ý tưởng):

```java
@AutoConfiguration(before = SqlInitializationAutoConfiguration.class)
@ConditionalOnClass({ DataSource.class, EmbeddedDatabaseType.class }) // chỉ khi có JDBC trên classpath
@ConditionalOnMissingBean(type = "io.r2dbc.spi.ConnectionFactory")
@EnableConfigurationProperties(DataSourceProperties.class)             // bind spring.datasource.*
public class DataSourceAutoConfiguration {

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnMissingBean(DataSource.class) // BẠN tự khai báo DataSource -> phần này lùi lại
    static class PooledDataSourceConfiguration { ... }
}
```

Đọc từng điều kiện:
- `@ConditionalOnClass({DataSource.class, EmbeddedDatabaseType.class})`: chỉ áp dụng khi có thư viện JDBC trên classpath.
- `@ConditionalOnMissingBean(type = "io.r2dbc.spi.ConnectionFactory")`: nếu ứng dụng đang dùng R2DBC (reactive) thì không tạo DataSource kiểu blocking.
- `@EnableConfigurationProperties(DataSourceProperties.class)`: bind các property `spring.datasource.*` vào một object.
- `@ConditionalOnMissingBean(DataSource.class)` trên class lồng bên trong: **nếu đã có bean `DataSource` nào trong context thì không tạo nữa.**

**Diễn biến từng bước khi bạn tự khai báo `DataSource`:**

1. Spring xử lý cấu hình của bạn trước: component scan tìm thấy class `@Configuration` của bạn, đăng ký `BeanDefinition` cho bean `DataSource` của bạn.
2. Sau đó (vì là `DeferredImportSelector`), Spring mới xử lý `DataSourceAutoConfiguration`.
3. Tới `@ConditionalOnMissingBean(DataSource.class)`, Spring kiểm tra registry: đã có definition kiểu `DataSource` (của bạn). Điều kiện **sai**, nên `PooledDataSourceConfiguration` bị bỏ qua.
4. Kết quả: ứng dụng có đúng một `DataSource` là của bạn. Các auto-config khác cần `DataSource` (JPA, JdbcTemplate) sẽ dùng bean của bạn.

Nếu thứ tự ngược lại (auto-config xử lý trước), ở bước 3 Spring chưa thấy bean của bạn, nên tạo thêm một `DataSource`, và ứng dụng có hai bean cùng kiểu. Đó là lý do **cấu hình của người dùng phải được xử lý trước**, và cơ chế `DeferredImportSelector` đảm bảo điều đó.

> 💡 **Liên hệ .NET**: ý tưởng giống `services.TryAddSingleton<IFoo, DefaultFoo>()`: "chỉ đăng ký nếu chưa ai đăng ký". Các thư viện .NET dùng `TryAdd...` để người dùng có thể ghi đè. Khác biệt là trong .NET thứ tự gọi trong `Program.cs` quyết định, còn Boot tự đảm bảo cấu hình của bạn luôn được xét trước.

### 3.4. Các condition hay dùng

Giải thích từng điều kiện:

- **`@ConditionalOnClass` / `@ConditionalOnMissingClass`**: class có (hoặc không có) trên classpath. Đây là điều kiện "thêm jar là có tính năng".
- **`@ConditionalOnBean` / `@ConditionalOnMissingBean`**: bean có (hoặc không có) trong context **tại thời điểm đánh giá**. Chỉ đáng tin trong auto-config (xem cảnh báo bên dưới).
- **`@ConditionalOnSingleCandidate`**: có đúng một bean của kiểu đó, hoặc có nhiều nhưng một cái là `@Primary`.
- **`@ConditionalOnProperty(prefix, name, havingValue, matchIfMissing)`**: property có giá trị phù hợp. `matchIfMissing = true` nghĩa là "không đặt property thì coi như bật".
- **`@ConditionalOnWebApplication(type = SERVLET/REACTIVE)`** / **`@ConditionalOnNotWebApplication`**: theo loại ứng dụng.
- **`@ConditionalOnResource`**: có một file resource.
- **`@ConditionalOnExpression`**: biểu thức SpEL đúng.
- **`@ConditionalOnJava`**: phiên bản Java.
- **`@ConditionalOnCloudPlatform`**: đang chạy trên Kubernetes, Cloud Foundry...
- **`@ConditionalOnThreading(Threading.VIRTUAL)`** (Boot 3.2+): khi bật virtual threads.

| Annotation | Điều kiện bằng lời |
|---|---|
| `@ConditionalOnClass` / `@ConditionalOnMissingClass` | Class có / không có trên classpath |
| `@ConditionalOnBean` / `@ConditionalOnMissingBean` | Bean có / không có trong context tại thời điểm đánh giá (chỉ đáng tin trong auto-config) |
| `@ConditionalOnSingleCandidate` | Có đúng một bean, hoặc một bean primary |
| `@ConditionalOnProperty(prefix, name, havingValue, matchIfMissing)` | Property có giá trị phù hợp |
| `@ConditionalOnWebApplication(type = SERVLET/REACTIVE)` / `@ConditionalOnNotWebApplication` | Loại ứng dụng |
| `@ConditionalOnResource` | Có file resource |
| `@ConditionalOnExpression` | Biểu thức SpEL đúng |
| `@ConditionalOnJava` | Phiên bản Java phù hợp |
| `@ConditionalOnCloudPlatform` | Chạy trên Kubernetes, Cloud Foundry... |
| `@ConditionalOnThreading(Threading.VIRTUAL)` | Boot 3.2+: khi bật virtual threads |

> ⚠️ `@ConditionalOnBean` / `@ConditionalOnMissingBean` đặt trong **cấu hình của chính ứng dụng** (không phải auto-config) là **không đáng tin**. Lý do: điều kiện được đánh giá theo những bean definition đã đăng ký *tại thời điểm đó*, mà thứ tự xử lý các class cấu hình của bạn không được đảm bảo. Hôm nay chạy đúng, mai thêm một class là sai.

### 3.5. Debug auto-configuration

Khi ứng dụng có (hoặc thiếu) một bean mà bạn không hiểu vì sao:

- **Chạy với `--debug`** (hoặc `debug=true` trong file cấu hình): Boot in ra **CONDITIONS EVALUATION REPORT** gồm bốn mục: *Positive matches* (auto-config nào được áp dụng, vì điều kiện nào đúng), *Negative matches* (cái nào bị bỏ, vì điều kiện nào sai), *Exclusions*, *Unconditional classes*.
- **Actuator**: `/actuator/conditions` (cùng nội dung report, xem lúc runtime), `/actuator/beans` (mọi bean), `/actuator/configprops` (các `@ConfigurationProperties` và giá trị), `/actuator/env` (các nguồn property).
- **Khi khởi động thất bại**: `FailureAnalyzer` in ra mô tả dễ đọc kèm mục "Action" gợi ý cách sửa, ví dụ: "Failed to configure a DataSource: 'url' attribute is not specified and no embedded datasource could be configured."

Một đoạn trích điển hình của report:

```
Positive matches:
-----------------
   DataSourceAutoConfiguration matched:
      - @ConditionalOnClass found required classes 'javax.sql.DataSource', ... (OnClassCondition)

Negative matches:
-----------------
   KafkaAutoConfiguration:
      Did not match:
         - @ConditionalOnClass did not find required class 'org.springframework.kafka.core.KafkaTemplate' (OnClassCondition)
```

Đọc: DataSource auto-config được áp dụng vì có class `javax.sql.DataSource`; Kafka auto-config bị bỏ vì không có `KafkaTemplate` trên classpath.

**Khi phỏng vấn, trả lời gọn như sau:** *"`@EnableAutoConfiguration` import `AutoConfigurationImportSelector`, một `DeferredImportSelector` nên được xử lý sau cấu hình của người dùng. Nó đọc danh sách class từ file `AutoConfiguration.imports` của mọi jar (từ Boot 3.0 không còn dùng `spring.factories` cho việc này), loại exclude, lọc nhanh bằng metadata biên dịch sẵn, sắp thứ tự theo before/after, rồi xử lý từng class như một `@Configuration` với các điều kiện như `@ConditionalOnClass`, `@ConditionalOnProperty`. Vì cấu hình của người dùng được xử lý trước, `@ConditionalOnMissingBean` giúp auto-config lùi lại khi bạn tự khai báo bean. Để debug tôi chạy `--debug` xem condition report hoặc dùng `/actuator/conditions`."*

---

## Phần 4: Viết custom starter

### 4.1. Bài toán

Công ty có thư viện `audit-client` dùng chung cho 30 microservice. Hiện tại service nào cũng phải tự viết class `@Configuration` để tạo `AuditClient`, đọc endpoint từ cấu hình, gắn metrics. 30 bản copy gần giống nhau, mỗi bản lệch một chút.

Mục tiêu: service nào cần audit chỉ việc **thêm một dependency** và đặt `acme.audit.endpoint` là có bean `AuditClient` được cấu hình sẵn, giống hệt cách Boot làm với DataSource. Đó là việc của một **custom starter**.

### 4.2. Cấu trúc hai module và quy ước đặt tên

```
acme-audit-spring-boot-autoconfigure/   <- code auto-config + class properties
acme-audit-spring-boot-starter/         <- pom rỗng, phụ thuộc autoconfigure + audit-client + các thư viện cần
```

- **Module autoconfigure** chứa logic: class auto-config, class properties, file `.imports`. Các dependency tùy chọn (ví dụ Micrometer, chỉ dùng nếu service có) được đánh dấu `<optional>true</optional>` để không bị kéo theo bắt buộc.
- **Module starter** gần như rỗng, chỉ khai báo dependency: module autoconfigure, `audit-client`, và các thư viện mà tính năng chắc chắn cần. Service chỉ thêm module này.

Tách hai module giúp ai muốn dùng auto-config mà tự chọn thư viện thì có thể chỉ phụ thuộc vào module autoconfigure.

**Quy ước đặt tên:** starter của bên thứ ba **không** được bắt đầu bằng `spring-boot`. Dùng `acme-spring-boot-starter` hoặc `acme-audit-spring-boot-starter`. Tiền tố `spring-boot-starter-*` dành riêng cho starter chính thức của Spring. Tương tự, đừng dùng namespace property của Boot (`server.*`, `spring.*`) cho property của bạn; dùng prefix riêng như `acme.audit.*`.

### 4.3. Từng bước viết starter

**Bước 1: class properties an toàn kiểu, có validation và giá trị mặc định.**

```java
@ConfigurationProperties(prefix = "acme.audit")
@Validated
public record AuditProperties(
        @NotBlank String endpoint,                 // bắt buộc, thiếu thì fail khi khởi động
        @DefaultValue("5s") Duration timeout,      // mặc định 5 giây
        @DefaultValue("true") boolean enabled) {}
```

**Bước 2: class auto-config với các điều kiện.**

```java
@AutoConfiguration
@ConditionalOnClass(AuditClient.class)       // chỉ khi thư viện audit-client có trên classpath
@ConditionalOnProperty(prefix = "acme.audit", name = "enabled", havingValue = "true", matchIfMissing = true)
@EnableConfigurationProperties(AuditProperties.class)
public class AuditAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean // cho phép service tự định nghĩa AuditClient của riêng nó
    public AuditClient auditClient(AuditProperties props, ObjectProvider<MeterRegistry> registry) {
        // ObjectProvider: nếu service có Micrometer thì gắn metrics, không có thì thôi
        return new AuditClient(props.endpoint(), props.timeout(), registry.getIfAvailable());
    }
}
```

Giải thích các điều kiện:
- `@ConditionalOnClass(AuditClient.class)`: an toàn nếu ai đó lỡ thêm module autoconfigure mà không có thư viện.
- `@ConditionalOnProperty(... matchIfMissing = true)`: mặc định bật; service đặt `acme.audit.enabled=false` để tắt.
- `@ConditionalOnMissingBean` trên `@Bean`: service tự khai báo `AuditClient` thì auto-config lùi lại.
- `@AutoConfiguration` đã mang sẵn `@Configuration(proxyBeanMethods = false)`.

**Bước 3: đăng ký auto-config.** Tạo file `src/main/resources/META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports`:

```
com.acme.audit.autoconfigure.AuditAutoConfiguration
```

> ⚠️ Không đặt class auto-config trong package mà service có thể component scan tới. Nếu bị quét như component thường, nó được xử lý sớm và `@ConditionalOnMissingBean` cho kết quả sai. Auto-config chỉ nên được nạp qua file `.imports`.

**Bước 4: metadata cho IDE.** Thêm `spring-boot-configuration-processor` (annotation processor, đánh `optional`). Lúc build nó sinh `META-INF/spring-configuration-metadata.json`, nhờ vậy IDE gợi ý và auto-complete `acme.audit.*` trong `application.yml`, kèm mô tả và giá trị mặc định.

**Bước 5: test bằng `ApplicationContextRunner`.** Đây là công cụ dựng một context nhỏ, rất nhanh, chỉ với những cấu hình bạn chỉ định, để kiểm tra từng kịch bản bật/tắt/ghi đè:

```java
class AuditAutoConfigurationTest {
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
        .withConfiguration(AutoConfigurations.of(AuditAutoConfiguration.class));

    @Test
    void createsClientWhenEndpointSet() {
        runner.withPropertyValues("acme.audit.endpoint=http://audit")
              .run(ctx -> assertThat(ctx).hasSingleBean(AuditClient.class));
    }

    @Test
    void backsOffWhenUserDefinesBean() {
        runner.withPropertyValues("acme.audit.endpoint=http://audit")
              .withBean(AuditClient.class, () -> mock(AuditClient.class))   // "người dùng" tự khai báo
              .run(ctx -> assertThat(ctx).hasSingleBean(AuditClient.class)); // vẫn chỉ một bean: auto-config đã lùi
    }

    @Test
    void disabledByProperty() {
        runner.withPropertyValues("acme.audit.enabled=false")
              .run(ctx -> assertThat(ctx).doesNotHaveBean(AuditClient.class));
    }
}
```

Ba test tương ứng ba hành vi cần đảm bảo: có cấu hình thì tạo bean, người dùng tự định nghĩa thì lùi lại, tắt bằng property thì không có bean.

> 💡 **Liên hệ .NET**: custom starter tương đương một thư viện NuGet có extension method `services.AddAcmeAudit(configuration)`, bên trong dùng `TryAddSingleton` và `services.AddOptions<AuditOptions>().BindConfiguration("Acme:Audit").ValidateOnStart()`. Khác biệt là service .NET vẫn phải gọi `AddAcmeAudit()`, còn với Boot chỉ cần thêm dependency.

**Khi phỏng vấn, trả lời gọn như sau:** *"Tôi tách hai module: `xxx-spring-boot-autoconfigure` chứa class `@AutoConfiguration` với `@ConditionalOnClass`, `@ConditionalOnProperty`, `@ConditionalOnMissingBean` trên từng bean, một record `@ConfigurationProperties` có validation, và file `AutoConfiguration.imports`; và `xxx-spring-boot-starter` chỉ gom dependency. Tên không bắt đầu bằng `spring-boot`, property dùng prefix riêng. Tôi thêm configuration processor để IDE gợi ý property, và test các kịch bản bật, tắt, ghi đè bằng `ApplicationContextRunner`."*

---

## Phần 5: Externalized configuration và thứ tự ưu tiên property

### 5.1. Bài toán: một artifact, nhiều môi trường

Bạn build một file jar duy nhất và chạy nó ở dev, staging, production. Mỗi nơi có URL database khác, mật khẩu khác, pool size khác. Bạn không muốn build lại cho từng môi trường, càng không muốn mật khẩu production nằm trong source code.

**Externalized configuration** (cấu hình bên ngoài) là cơ chế của Boot cho phép cùng một code đọc cấu hình từ **nhiều nguồn**: file trong jar, file cạnh jar, biến môi trường, tham số dòng lệnh... Khi cùng một property được đặt ở nhiều nguồn, **nguồn có độ ưu tiên cao hơn sẽ thắng**. Nhờ vậy file `application.yml` trong jar chứa giá trị mặc định, còn môi trường triển khai ghi đè những gì cần.

### 5.2. Thứ tự ưu tiên

Từ cao xuống thấp (rút gọn từ tài liệu Boot):

| # | Nguồn | Ghi chú |
|---|---|---|
| 1 | Devtools global settings (`~/.config/spring-boot`) | Chỉ khi có devtools |
| 2 | `@TestPropertySource`, `properties` của `@SpringBootTest`, `@DynamicPropertySource` | Trong test |
| 3 | **Tham số dòng lệnh** (`--server.port=9000`) | |
| 4 | `SPRING_APPLICATION_JSON` (JSON inline trong biến môi trường hoặc system property) | |
| 5 | ServletConfig/ServletContext init params, JNDI | |
| 6 | **Java System properties** (`-Dserver.port=9000`) | |
| 7 | **Biến môi trường của OS** (`SERVER_PORT=9000`) | |
| 8 | `RandomValuePropertySource` (`${random.uuid}`) | |
| 9 | **File cấu hình** (`application.properties`/`.yml`, thứ tự chi tiết bên dưới) | |
| 10 | `@PropertySource` trên `@Configuration` | Được thêm lúc context refresh, quá muộn cho `logging.*`, `spring.main.*` |
| 11 | Default properties (`SpringApplication.setDefaultProperties`) | |

Cách nhớ: **càng gần lúc chạy, càng "cụ thể" cho lần chạy đó, thì càng ưu tiên cao.** Tham số dòng lệnh là thứ người vận hành gõ cho đúng lần chạy này, nên thắng biến môi trường. Biến môi trường được đặt cho môi trường triển khai, nên thắng file đóng gói sẵn trong jar.

**Trong nhóm file cấu hình** (cao xuống thấp):
1. File theo profile **bên ngoài** jar (`./application-prod.yml`, `./config/application-prod.yml`).
2. File chung **bên ngoài** jar (`./application.yml`).
3. File theo profile **bên trong** jar (`classpath:application-prod.yml`).
4. File chung **bên trong** jar (`classpath:application.yml`).

Quy luật: bên ngoài thắng bên trong, theo profile thắng chung.

**Vị trí tìm file mặc định**: `classpath:/`, `classpath:/config/`, `./`, `./config/`, `./config/*/` (vị trí sau ghi đè vị trí trước). Đổi bằng `spring.config.location` hoặc `spring.config.additional-location`. Nếu cùng vị trí có cả `.properties` và `.yml` thì `.properties` thắng.

**Ví dụ diễn biến:** `application.yml` trong jar đặt `server.port: 8080`. Trên server, biến môi trường `SERVER_PORT=8081`. Người vận hành chạy `java -jar app.jar --server.port=9000`.
1. Boot nạp cả ba nguồn.
2. Tra `server.port`: nguồn ưu tiên cao nhất có giá trị là tham số dòng lệnh, nên lấy `9000`.
3. Nếu bỏ tham số dòng lệnh, giá trị là `8081` (biến môi trường). Nếu bỏ luôn biến môi trường, giá trị là `8080`.

> ⚠️ `@PropertySource` có ưu tiên rất thấp, và được thêm vào lúc context refresh, tức là **sau khi** hệ thống logging và `SpringApplication` đã được cấu hình. Đặt `logging.level.*` hay `spring.main.*` trong file nạp bằng `@PropertySource` sẽ không có tác dụng.

### 5.3. application.yml

```yaml
server:
  port: 8080
  shutdown: graceful

spring:
  application:
    name: order-service
  datasource:
    url: jdbc:postgresql://${DB_HOST:localhost}:5432/orders   # ${BIEN:mặc định}
    username: ${DB_USER}
    password: ${DB_PASSWORD}
    hikari:
      maximum-pool-size: 20
  jpa:
    open-in-view: false
  config:
    import: optional:file:./secrets.yml   # Boot 2.4+: nạp thêm nguồn cấu hình

app:
  order:
    max-items: 50
    payment-timeout: 10s                   # Duration: 10s, 500ms, 1m
    allowed-currencies: [VND, USD]

---  # multi-document: phần dưới chỉ áp dụng cho profile prod
spring:
  config:
    activate:
      on-profile: prod
  datasource:
    hikari:
      maximum-pool-size: 50
```

Giải thích các chỗ đáng chú ý:
- `${DB_HOST:localhost}`: **placeholder** lấy giá trị từ property hoặc biến môi trường `DB_HOST`, không có thì dùng `localhost`.
- `spring.config.import` (Boot 2.4+): nạp thêm nguồn cấu hình. Tiền tố `optional:` nghĩa là không có file thì bỏ qua, không lỗi.
- `10s`: Boot tự chuyển thành `Duration`. Các đơn vị: `ms`, `s`, `m`, `h`, `d`.
- Dấu `---`: tách file YAML thành **nhiều document**. Document thứ hai chỉ có hiệu lực khi profile `prod` được kích hoạt (nhờ `spring.config.activate.on-profile`), và ghi đè `maximum-pool-size` thành 50.

### 5.4. Relaxed binding

**Relaxed binding** (bind "nới lỏng") nghĩa là Boot chấp nhận nhiều cách viết tên cho cùng một property. `app.order.max-items` bind được từ:
- `app.order.maxItems` (camelCase),
- `app.order.max_items` (gạch dưới),
- biến môi trường `APP_ORDER_MAXITEMS`.

**Quy tắc đổi sang tên biến môi trường**: thay `.` bằng `_`, bỏ dấu `-`, viết hoa toàn bộ. Phần tử của list dùng chỉ số: `APP_ORDER_ALLOWEDCURRENCIES_0_=VND`.

Khuyến nghị: trong file cấu hình dùng **kebab-case** (`max-items`); trong `@Value` cũng nên dùng dạng chuẩn kebab-case, vì `@Value` chỉ hỗ trợ relaxed binding hạn chế.

> 💡 **Liên hệ .NET**: .NET dùng **hai gạch dưới** để thể hiện cấp lồng nhau trong biến môi trường: `App__Order__MaxItems`. Boot dùng một gạch dưới và bỏ dấu `-`: `APP_ORDER_MAXITEMS`.

### 5.5. Secrets

**Không commit mật khẩu vào `application.yml`.** Các lựa chọn, từ đơn giản tới chuyên nghiệp:
- Biến môi trường.
- Kubernetes Secret mount thành file, rồi `spring.config.import=configtree:/etc/secrets/` (mỗi file là một property, tên file là tên property).
- Vault (Spring Cloud Vault), AWS Secrets Manager / Parameter Store, Azure Key Vault.

Actuator `/env` và `/configprops` **che (sanitize)** giá trị. Từ Boot 3, mặc định **che tất cả giá trị** (`management.endpoint.env.show-values=never`), không chỉ những key có tên giống "password".

**Khi phỏng vấn, trả lời gọn như sau:** *"Boot đọc cấu hình từ nhiều nguồn và nguồn ưu tiên cao thắng: tham số dòng lệnh, rồi system property, rồi biến môi trường, rồi file cấu hình, cuối cùng là `@PropertySource` và default properties. Trong nhóm file, file bên ngoài jar thắng file trong jar, file theo profile thắng file chung. Nhờ vậy một artifact chạy được mọi môi trường. Relaxed binding cho phép `app.order.max-items` được đặt bằng biến môi trường `APP_ORDER_MAXITEMS`. Secret thì không bao giờ commit, tôi dùng biến môi trường, configtree từ Kubernetes Secret, hoặc Vault."*

---

## Phần 6: Profiles

### 6.1. Profile là gì

**Profile** là một nhãn đặt tên cho một nhóm cấu hình và bean, được bật theo môi trường. Ví dụ profile `prod` bật pool size lớn và lưu file lên S3, profile `dev` dùng H2 và lưu file ra ổ đĩa local.

Kích hoạt profile:

```bash
java -jar app.jar --spring.profiles.active=prod,eu
# hoặc
SPRING_PROFILES_ACTIVE=prod java -jar app.jar
```

Khác với .NET (mỗi lần chạy chỉ có một environment), **Boot cho phép nhiều profile cùng lúc** (`prod,eu`).

### 6.2. Profile ảnh hưởng tới đâu

1. **File cấu hình**: `application-{profile}.yml`, hoặc một document `---` có `spring.config.activate.on-profile` (Boot 2.4+, thay cho cú pháp `spring.profiles` cũ trong file).
2. **Bean**: `@Profile("prod")`, `@Profile("!prod")`, biểu thức với `&` và `|` (xem file `04-spring-core/01-ioc-di-bean.md`, Phần 10).
3. **Profile mặc định**: khi không bật profile nào, Boot dùng profile tên `default` (đổi bằng `spring.profiles.default`).

**Profile groups** (Boot 2.4+): gom nhiều profile nhỏ dưới một tên. Bật `prod` là bật cả ba:

```yaml
spring:
  profiles:
    group:
      prod: [proddb, prodmq, monitoring]
```

Ngoài ra `spring.profiles.include` để luôn bật thêm một số profile.

> ⚠️ Từ Boot 2.4, **không được** đặt `spring.profiles.active` (hay `spring.profiles.include`) bên trong một file hoặc document theo profile, ví dụ trong `application-prod.yml`. Boot báo lỗi khi khởi động. Lý do: profile quyết định file nào được nạp, nên để một file theo profile tự bật profile khác sẽ tạo vòng lặp khó đoán.

Trong test: `@ActiveProfiles("test")`.

### 6.3. Best practice

**Dùng profile cho môi trường, đừng dùng để phân nhánh logic nghiệp vụ.** Viết `if (env.acceptsProfiles("prod")) { tinhPhiKhac(); }` khiến hành vi ở dev và prod khác nhau, và lỗi chỉ lộ ra trên prod. Thay vào đó, đưa sự khác biệt vào **property** (`app.fee-rate`) và để profile chỉ đổi giá trị.

Tuân theo nguyên tắc 12-factor: **build một artifact một lần, chạy ở mọi môi trường, cấu hình nằm ở môi trường**.

**Khi phỏng vấn, trả lời gọn như sau:** *"Profile là nhãn bật một nhóm cấu hình và bean theo môi trường, kích hoạt bằng `spring.profiles.active`, có thể bật nhiều profile cùng lúc. Nó ảnh hưởng tới file `application-{profile}.yml` hoặc document có `spring.config.activate.on-profile`, và bean có `@Profile`. Boot 2.4+ có profile groups, và cấm đặt `spring.profiles.active` trong file theo profile. Tôi chỉ dùng profile cho khác biệt môi trường, còn khác biệt nghiệp vụ thì đưa vào property."*

---

## Phần 7: @Value vs @ConfigurationProperties

### 7.1. Bài toán: đọc cấu hình vào code

Bạn có nhóm cấu hình `app.order.*` gồm 4 giá trị, một trong số đó là nhóm con `retry`. Có hai cách đưa chúng vào code.

**Cách 1: `@Value`, lấy từng giá trị.**

```java
@Component
public class Pricing {
    @Value("${app.order.max-items:50}")         // mặc định 50 nếu không đặt
    private int maxItems;

    @Value("#{${app.discount-rate:0.1} * 100}") // SpEL: tính toán ngay trong annotation
    private double discountPercent;
}
```

Gọn cho một hai giá trị. Nhưng với 10 giá trị rải ở 5 class, tên property bị lặp dạng chuỗi ở khắp nơi, gõ sai một ký tự thì lỗi lúc chạy, và không có chỗ nào kiểm tra "pool size phải từ 1 đến 1000".

**Cách 2: `@ConfigurationProperties`, bind cả nhóm vào một object (khuyên dùng).**

```java
@ConfigurationProperties(prefix = "app.order")
@Validated
public record OrderProperties(
        @Min(1) @Max(1000) int maxItems,
        @NotNull Duration paymentTimeout,
        List<String> allowedCurrencies,
        Retry retry) {

    public record Retry(@DefaultValue("3") int maxAttempts,
                        @DefaultValue("200ms") Duration backoff) {}
}

@SpringBootApplication
@ConfigurationPropertiesScan // hoặc @EnableConfigurationProperties(OrderProperties.class)
public class OrderApplication { ... }

@Service
@RequiredArgsConstructor
public class OrderService {
    private final OrderProperties props; // inject như bean thường
}
```

**Kết quả** nếu ai đó đặt `app.order.max-items: 5000`: ứng dụng **không khởi động được**, với thông báo dạng "Binding to target ... failed: Property: app.order.maxItems, Value: 5000, Reason: must be less than or equal to 1000". Lỗi lộ ra ngay lúc deploy, thay vì một ngày nào đó trên production.

### 7.2. So sánh chi tiết

- **Phạm vi**: `@Value` lấy một giá trị; `@ConfigurationProperties` bind cả một cây có cấu trúc (lồng nhau, list, map).
- **Relaxed binding**: `@Value` hỗ trợ hạn chế (nên viết tên dạng kebab-case chuẩn); `@ConfigurationProperties` hỗ trợ đầy đủ.
- **Chuyển đổi kiểu**: `@ConfigurationProperties` hiểu `Duration` (`10s`), `DataSize` (`10MB`), enum, `List`, `Map`, object lồng nhau.
- **Validation**: `@ConfigurationProperties` + `@Validated` + annotation JSR-380 sẽ **fail khi khởi động** nếu cấu hình sai. `@Value` không có.
- **SpEL**: chỉ `@Value` có.
- **Metadata cho IDE**: `@ConfigurationProperties` + configuration processor cho gợi ý trong IDE.
- **Bất biến**: `@ConfigurationProperties` với record hoặc constructor binding cho object bất biến; `@Value` thường dùng với field injection.
- **Test**: object properties tạo trực tiếp bằng `new` trong unit test, rất dễ.

| Tiêu chí | `@Value` | `@ConfigurationProperties` |
|---|---|---|
| Phạm vi | Một giá trị | Một nhóm có cấu trúc (lồng nhau, list, map) |
| Relaxed binding | Hạn chế, nên dùng tên kebab-case chuẩn | Đầy đủ |
| An toàn kiểu, chuyển đổi kiểu | Cơ bản | Đầy đủ: `Duration`, `DataSize`, enum, `List`, `Map`, lồng nhau |
| Validation (`@Validated` + JSR-380) | Không có | Có, **fail khi khởi động** nếu cấu hình sai |
| SpEL | Có | Không |
| Metadata cho IDE | Không | Có (configuration processor) |
| Bất biến | Thường là field injection | Record hoặc constructor binding |
| Test | Khó hơn | Dễ: tạo object trực tiếp |

**Constructor binding trong Boot 3**: record, hoặc class chỉ có **một constructor**, được bind qua constructor tự động. `@ConstructorBinding` chỉ cần khi class có nhiều constructor (và annotation này đã chuyển sang package `org.springframework.boot.context.properties.bind`).

**Bind vào object của bên thứ ba**: `@ConfigurationProperties` cũng dùng được trên method `@Bean`, khi đó Boot bind property vào object do method trả về:

```java
@Bean
@ConfigurationProperties("app.datasource.reporting")
public HikariDataSource reportingDataSource() { return new HikariDataSource(); }
// app.datasource.reporting.jdbc-url, .maximum-pool-size... được set vào HikariDataSource
```

> 💡 **Liên hệ .NET**: `@ConfigurationProperties` + `@Validated` tương đương Options pattern: `services.AddOptions<OrderOptions>().BindConfiguration("App:Order").ValidateDataAnnotations().ValidateOnStart()`, rồi inject `IOptions<OrderOptions>`. Khác biệt: Boot inject thẳng object properties, không bọc trong `IOptions<T>`; và Boot thuần không có tương đương `IOptionsMonitor<T>` để reload lúc chạy (cần Spring Cloud).

**Khi phỏng vấn, trả lời gọn như sau:** *"`@Value` lấy từng giá trị và hỗ trợ SpEL, hợp cho một hai giá trị lẻ. Với cấu hình của ứng dụng tôi dùng `@ConfigurationProperties`, thường là record: bind cả nhóm có cấu trúc, relaxed binding đầy đủ, chuyển đổi kiểu như `Duration`, và kết hợp `@Validated` thì cấu hình sai làm ứng dụng fail ngay khi khởi động. Nó còn có metadata cho IDE, bất biến và dễ test. Trong Boot 3, record hay class một constructor được bind qua constructor tự động."*

---

## Phần 8: Actuator và Micrometer

### 8.1. Bài toán: ứng dụng trên production là một hộp đen

Ứng dụng đã chạy trên Kubernetes. Giờ cần trả lời những câu hỏi vận hành: ứng dụng còn sống không? Đã sẵn sàng nhận request chưa? Mỗi giây xử lý bao nhiêu đơn, độ trễ p99 là bao nhiêu? Đang có bao nhiêu connection DB? Muốn bật log DEBUG cho một package để điều tra mà không restart thì sao?

**Actuator** là module của Boot cung cấp sẵn các **endpoint** (đường dẫn HTTP hoặc JMX) để trả lời những câu hỏi đó. **Micrometer** là thư viện đo lường (metrics) mà Actuator dùng bên dưới.

### 8.2. Các endpoint của Actuator

| Endpoint | Chức năng |
|---|---|
| `/actuator/health` | Trạng thái (UP/DOWN/OUT_OF_SERVICE/UNKNOWN), tổng hợp từ các `HealthIndicator` (db, diskSpace, redis...) |
| `/actuator/health/liveness`, `/readiness` | Probe cho Kubernetes (mục 8.4) |
| `/actuator/info` | Thông tin build, git, java, os (các contributor bật/tắt được) |
| `/actuator/metrics`, `/actuator/metrics/{name}` | Metric của Micrometer |
| `/actuator/prometheus` | Metric theo định dạng Prometheus (cần `micrometer-registry-prometheus`) |
| `/actuator/env`, `/configprops` | Các nguồn property và giá trị (giá trị bị che) |
| `/actuator/beans`, `/conditions`, `/mappings` | Debug context: danh sách bean, condition report, danh sách URL mapping |
| `/actuator/loggers` | Xem và đổi log level lúc chạy (POST) |
| `/actuator/threaddump`, `/heapdump` | Chẩn đoán: dump thread, dump heap |
| `/actuator/shutdown` | Tắt ứng dụng (mặc định bị vô hiệu hóa) |

**Mặc định qua HTTP chỉ expose `health`** (từ Boot 2.5; trước đó gồm cả `info`). Muốn expose thêm thì cấu hình:

```yaml
management:
  endpoints:
    web:
      exposure:
        include: health,info,metrics,prometheus
  endpoint:
    health:
      show-details: when-authorized   # never | when-authorized | always
      probes:
        enabled: true                 # tự bật khi chạy trên Kubernetes
  server:
    port: 8081                        # tách port management, không public ra internet
  info:
    env:
      enabled: true                   # Boot 2.6+: contributor info.* từ env mặc định tắt
```

> ⚠️ **Bảo mật**: `heapdump` chứa toàn bộ bộ nhớ của ứng dụng, có thể gồm mật khẩu, token, dữ liệu khách hàng. `env` lộ cấu hình. `loggers` cho phép người khác đổi log level. Không bao giờ expose các endpoint này ra internet. Cách làm phổ biến: chạy Actuator trên **port riêng** (`management.server.port`) chỉ mở trong mạng nội bộ, và/hoặc đặt sau Spring Security.

### 8.3. Custom health indicator

Muốn `/actuator/health` phản ánh cả tình trạng của cổng thanh toán bên ngoài:

```java
@Component
public class PaymentGatewayHealth implements HealthIndicator {
    private final PaymentClient client;
    public PaymentGatewayHealth(PaymentClient client) { this.client = client; }

    @Override
    public Health health() {
        return client.ping()
            ? Health.up().withDetail("latencyMs", client.lastLatency()).build()
            : Health.down().withDetail("reason", "ping failed").build();
    }
}
```

Tên indicator lấy từ tên bean, bỏ hậu tố `HealthIndicator` nếu có (đặt tên class là `PaymentGatewayHealthIndicator` thì tên hiển thị là `paymentGateway`; với tên class như trên thì là `paymentGatewayHealth`), và nó xuất hiện như một thành phần trong `/actuator/health`. Nếu nó DOWN thì trạng thái tổng hợp cũng DOWN. Hãy cân nhắc kỹ có nên đưa indicator phụ thuộc dịch vụ ngoài vào probe của Kubernetes hay không (mục 8.4).

### 8.4. Liveness và readiness

Kubernetes hỏi ứng dụng hai câu hỏi khác nhau, và phản ứng khác nhau khi câu trả lời là "không":

- **Liveness probe**: "Ứng dụng còn sống không, hay đã treo cứng cần khởi động lại?" Nếu fail, Kubernetes **restart container**.
- **Readiness probe**: "Ứng dụng đã sẵn sàng nhận traffic chưa?" Nếu fail, Kubernetes **gỡ pod khỏi danh sách endpoint của Service** (không gửi request tới nữa), nhưng **không restart**.

> 💡 **Hình dung đời thường**: liveness giống hỏi "nhân viên có còn tỉnh không?", nếu ngất thì gọi cấp cứu (restart). Readiness giống tấm biển "Đang phục vụ / Tạm nghỉ" ở quầy: nhân viên vẫn khỏe nhưng đang bận việc khác hoặc chưa chuẩn bị xong, nên khách được chuyển sang quầy khác.

**Bẫy quan trọng: liveness không nên phụ thuộc database hay dịch vụ ngoài.** Diễn biến khi làm sai:
1. Database chập chờn 30 giây.
2. Liveness của **mọi pod** kiểm tra DB, đều fail.
3. Kubernetes restart **toàn bộ pod** cùng lúc.
4. Các pod khởi động lại, cùng lúc mở connection tới DB vốn đang yếu, làm DB quá tải thêm. Trong lúc khởi động, không pod nào phục vụ được request.
5. Sự cố nhỏ ở DB biến thành sự cố sập toàn bộ dịch vụ (**cascading failure**).

Restart ứng dụng không chữa được DB chập chờn. Liveness chỉ nên phản ánh trạng thái **nội tại** của ứng dụng. Readiness thì có thể (cân nhắc) phụ thuộc dependency quan trọng.

| | Liveness | Readiness |
|---|---|---|
| Câu hỏi | Ứng dụng còn sống không, có cần restart? | Ứng dụng sẵn sàng nhận traffic chưa? |
| Kubernetes làm gì khi fail | **Restart container** | **Gỡ khỏi endpoint của Service** (không route traffic) |
| Có nên phụ thuộc DB/dịch vụ ngoài? | **Không**: DB chết mà restart mọi pod sẽ gây cascading failure | Có thể, cân nhắc |
| Trạng thái trong Boot | `LivenessState.CORRECT` / `BROKEN` | `ReadinessState.ACCEPTING_TRAFFIC` / `REFUSING_TRAFFIC` |

**Boot tự cập nhật trạng thái theo lifecycle**: readiness chỉ chuyển sang `ACCEPTING_TRAFFIC` sau khi các runner chạy xong (`ApplicationReadyEvent`), và chuyển sang `REFUSING_TRAFFIC` khi bắt đầu shutdown. Bạn cũng có thể tự đổi, ví dụ khi phát hiện ứng dụng đang quá tải: `AvailabilityChangeEvent.publish(ctx, ReadinessState.REFUSING_TRAFFIC)`. Muốn readiness kiểm tra thêm DB: `management.endpoint.health.group.readiness.include=readinessState,db`.

### 8.5. Micrometer

**Micrometer** là "SLF4J cho metrics": bạn viết code đo lường với một API trung lập, còn metric được gửi tới backend nào (Prometheus, Datadog, New Relic, OTLP...) chỉ phụ thuộc vào thư viện registry bạn thêm vào. Đổi backend không phải sửa code.

**Các loại meter** (giải thích bằng ví dụ đặt hàng):
- **`Counter`**: chỉ tăng. Ví dụ "tổng số đơn đã đặt". Prometheus tính tốc độ (đơn/giây) từ counter.
- **`Gauge`**: giá trị tức thời, lên xuống được. Ví dụ "số đơn đang chờ trong hàng đợi".
- **`Timer`**: đo thời gian; ghi lại số lần, tổng thời gian, giá trị lớn nhất, và (tùy chọn) histogram để tính percentile. Ví dụ "thời gian checkout".
- **`DistributionSummary`**: giống Timer nhưng cho giá trị không phải thời gian. Ví dụ "giá trị đơn hàng".
- **`LongTaskTimer`**: đo tác vụ đang chạy dài (ví dụ job báo cáo đang chạy được bao lâu).

```java
@Service
public class CheckoutService {
    private final Counter ordersPlaced;
    private final Timer checkoutTimer;

    public CheckoutService(MeterRegistry registry, OrderQueue queue) {
        this.ordersPlaced = Counter.builder("orders.placed")
            .description("Số đơn đặt thành công")
            .tag("channel", "web")             // tag có cardinality thấp!
            .register(registry);
        this.checkoutTimer = Timer.builder("checkout.duration")
            .publishPercentileHistogram()      // để dùng histogram_quantile trên Prometheus
            .register(registry);
        Gauge.builder("orders.queue.size", queue, OrderQueue::size).register(registry);
    }

    public void checkout(Cart cart) {
        checkoutTimer.record(() -> {
            // ... xử lý
            ordersPlaced.increment();
        });
    }
}
```

Trên `/actuator/prometheus`, bạn sẽ thấy các dòng dạng `orders_placed_total{channel="web"} 1523.0` và các bucket của `checkout_duration_seconds`. (Micrometer đổi dấu chấm thành gạch dưới và thêm hậu tố theo quy ước của Prometheus.)

**Metric có sẵn không cần viết gì**: JVM (bộ nhớ, GC, thread), HTTP server (`http.server.requests`), HikariCP (connection đang dùng, đang chờ), Tomcat, Logback, cache...

**Cardinality: bẫy lớn nhất.** Mỗi **tổ hợp giá trị tag** là một **time series** riêng mà Prometheus phải lưu. Tag `channel` có 3 giá trị thì có 3 series. Nhưng nếu bạn thêm tag `userId` với 1 triệu người dùng, bạn vừa tạo 1 triệu series cho mỗi metric. Bộ nhớ của Prometheus bùng nổ và nó sập. **Không bao giờ** dùng `userId`, `orderId`, URL thô làm tag. Spring MVC dùng **URI template** (`/orders/{id}`) làm tag, không phải URL thật (`/orders/123`), chính vì lý do này.

**Observation và tracing (Boot 3):**
- **Observation API** (Micrometer 1.10+, Boot 3): một `Observation` ghi **cả metric (timer) và trace (span)** trong một lần đo. Annotation `@Observed` cần bean `ObservedAspect`.
- **Tracing**: Boot 3 dùng **Micrometer Tracing** (cầu nối tới Brave hoặc OpenTelemetry) thay cho **Spring Cloud Sleuth** (Sleuth không hỗ trợ Boot 3). Trace id và span id được tự đưa vào MDC, nên xuất hiện trong log (Phần 9).
- `@Timed` trên method cần bean `TimedAspect` (và `spring-boot-starter-aop`).

> 💡 **Liên hệ .NET**: Micrometer tương đương `System.Diagnostics.Metrics` (`Meter`, `Counter<T>`, `Histogram<T>`) kết hợp OpenTelemetry. Health check của Actuator tương đương `builder.Services.AddHealthChecks()` và `app.MapHealthChecks("/health")`, liveness/readiness làm bằng tag và filter.

**Khi phỏng vấn, trả lời gọn như sau:** *"Actuator cung cấp endpoint vận hành như health, metrics, prometheus, loggers, env, heapdump; mặc định qua HTTP chỉ expose health, và các endpoint nhạy cảm tôi đặt trên port management nội bộ hoặc sau Security. Liveness fail thì Kubernetes restart, readiness fail thì ngừng route traffic; liveness không được phụ thuộc DB để tránh restart hàng loạt. Micrometer là API metrics trung lập với Counter, Gauge, Timer; điều quan trọng nhất là giữ cardinality của tag thấp, không dùng userId hay URL thô. Boot 3 dùng Observation API và Micrometer Tracing thay cho Sleuth."*

---

## Phần 9: Logging: SLF4J, Logback, MDC

### 9.1. Kiến trúc: facade và implementation

**Bài toán.** Ứng dụng của bạn dùng hàng chục thư viện, mỗi thư viện lại dùng một hệ thống log khác nhau: Hibernate dùng JBoss Logging, thư viện cũ dùng Commons Logging (JCL), thư viện khác dùng `java.util.logging` (JUL) hay Log4j. Nếu không xử lý, log nằm rải rác, format khác nhau, cấu hình level ở năm chỗ.

Giải pháp là mô hình **facade**:
- **SLF4J** là một **API trung gian (facade)**: code chỉ gọi `log.info(...)` của SLF4J, không biết bên dưới là gì.
- **Logback** là **implementation** thực sự ghi log ra console, file, JSON. Đây là mặc định của Boot. Có thể đổi sang **Log4j2** bằng `spring-boot-starter-log4j2`.
- **Bridge**: các thư viện dùng JCL, JUL, Log4j được "bắc cầu" về SLF4J (`jcl-over-slf4j`, `jul-to-slf4j`, `log4j-to-slf4j`), nên mọi log đổ về một chỗ.

```
Code  ──▶  SLF4J API (facade)  ──▶  Logback (mặc định trong Boot)  ──▶ console / file / JSON
                                    hoặc Log4j2 (spring-boot-starter-log4j2)
Thư viện dùng JCL/JUL/Log4j ──▶ bridge (jcl-over-slf4j... / jul-to-slf4j / log4j-to-slf4j) ──▶ SLF4J
```

Boot tự cấu hình các bridge này. Riêng Spring Framework 5+ dùng `spring-jcl` (bridge Commons Logging riêng của Spring).

> 💡 **Liên hệ .NET**: SLF4J tương đương abstraction `Microsoft.Extensions.Logging` (`ILogger<T>`), còn Logback tương đương provider như Serilog, NLog.

### 9.2. Viết log đúng cách

```java
@Slf4j // Lombok sinh: private static final org.slf4j.Logger log = LoggerFactory.getLogger(...)
public class PaymentService {
    public void pay(Order o) {
        log.info("Paying order {} amount {}", o.id(), o.total()); // placeholder: không nối chuỗi khi level tắt
        if (log.isDebugEnabled()) {
            log.debug("Payload {}", expensiveToString(o));       // tránh tính toán tốn kém khi DEBUG tắt
        }
        try { ... }
        catch (Exception e) {
            log.error("Payment failed for order {}", o.id(), e);  // exception là tham số cuối, không cần {}
        }
    }
}
```

Ba thói quen cần có:
1. **Dùng placeholder `{}`, không nối chuỗi.** `log.debug("x=" + x)` luôn tạo chuỗi kể cả khi DEBUG đang tắt. Với `{}`, chuỗi chỉ được ghép khi level đó thực sự được ghi.
2. **Bọc `isDebugEnabled()`** khi *tham số* tốn kém để tính (như `expensiveToString`), vì placeholder chỉ tránh được việc ghép chuỗi chứ không tránh được việc tính tham số.
3. **Exception đặt ở tham số cuối, không cần `{}`** cho nó: SLF4J tự nhận ra và in cả stack trace.

### 9.3. Cấu hình

```yaml
logging:
  level:
    root: INFO
    com.example: DEBUG
    org.hibernate.SQL: DEBUG                    # in câu SQL
    org.hibernate.orm.jdbc.bind: TRACE          # Hibernate 6: in giá trị bind parameter
  file:
    name: logs/app.log
  pattern:
    console: "%d %-5level [%thread] [%X{traceId:-}] %logger{36} - %msg%n"
```

- Muốn cấu hình nâng cao bằng XML, đặt tên file là **`logback-spring.xml`** (thay vì `logback.xml`). Với tên này, Boot xử lý file sau khi `Environment` đã sẵn sàng, nên bạn dùng được `<springProfile>` (cấu hình theo profile) và `<springProperty>` (đọc property của Boot). Đặt tên `logback.xml` thì Logback nạp nó quá sớm, trước khi Boot kịp can thiệp.
- **Boot 3.4+** có **structured logging** tích hợp: `logging.structured.format.console=ecs` (hoặc `logstash`, `gelf`) để ghi log dạng JSON mà không cần encoder bên thứ ba.
- Đổi level lúc chạy: `POST /actuator/loggers/com.example` với body `{"configuredLevel":"DEBUG"}`.

### 9.4. MDC (Mapped Diagnostic Context)

**Bài toán.** Một request đi qua controller, service, repository, tạo ra 20 dòng log. Cùng lúc có 200 request khác. Khi điều tra một lỗi, làm sao lọc ra đúng 20 dòng của request đó?

**MDC** là một **map gắn với thread hiện tại (ThreadLocal)**, chứa thông tin ngữ cảnh như `correlationId`, `userId`, `traceId`. Logback có thể in giá trị MDC vào mọi dòng log (qua `%X{correlationId}` trong pattern), mà code ghi log không cần truyền gì.

```java
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class CorrelationIdFilter extends OncePerRequestFilter {
    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        String cid = Optional.ofNullable(req.getHeader("X-Correlation-Id"))
                             .orElse(UUID.randomUUID().toString());
        MDC.put("correlationId", cid);
        res.setHeader("X-Correlation-Id", cid);
        try {
            chain.doFilter(req, res);
        } finally {
            MDC.remove("correlationId"); // BẮT BUỘC: thread của pool được tái sử dụng
        }
    }
}
```

Với pattern `%X{correlationId}`, mọi dòng log trong request có dạng `... [c0ffee-123] OrderService - Placing order 42`. Lọc theo `c0ffee-123` là ra đủ 20 dòng.

**Ba bẫy của MDC:**

1. **Không xóa MDC.** Tomcat dùng thread pool: xử lý xong request A, thread được trả về pool rồi dùng cho request B. Nếu không `remove` trong `finally`, request B (nếu không có header) vẫn mang `correlationId` của A, và log của hai request bị trộn lẫn.

2. **Không tự truyền sang thread khác.** Vì MDC là ThreadLocal, code chạy trong `@Async`, `CompletableFuture`, executor tự tạo sẽ **không có** MDC của thread gọi. Diễn biến: request vào thread `http-nio-1` có `correlationId=abc`, gọi method `@Async` chạy trên thread `task-1`, log trong đó không có correlationId. Cách giải: một `TaskDecorator` sao chép `MDC.getCopyOfContextMap()` từ thread gọi sang thread chạy task (và xóa sau khi xong); hoặc dùng **Context Propagation** của Micrometer (`ContextSnapshot`); Boot 3.2+ có sẵn `ContextPropagatingTaskDecorator`.

3. **Reactor/WebFlux**: một request có thể nhảy qua nhiều thread, nên ThreadLocal không dùng trực tiếp được. Reactor 3.5+ kết hợp `Hooks.enableAutomaticContextPropagation()` (trong Boot: `spring.reactor.context-propagation=auto`) để tự khôi phục giá trị ThreadLocal (như MDC) từ Reactor Context mỗi khi chuyển thread.

> 💡 **Liên hệ .NET**: tương đương `ILogger.BeginScope(...)` hoặc `LogContext` của Serilog. Khác biệt quan trọng: scope của .NET dựa trên **`AsyncLocal`**, nên **tự đi theo qua `await`**. MDC của Java dựa trên **ThreadLocal**, nên **không** tự đi sang thread khác. Dev .NET hay bị bất ngờ ở điểm này.

**Khi phỏng vấn, trả lời gọn như sau:** *"Boot dùng SLF4J làm facade và Logback làm implementation mặc định, kèm bridge để log từ JCL, JUL, Log4j đổ về một chỗ. Tôi dùng placeholder `{}` thay vì nối chuỗi, và `logback-spring.xml` để dùng được `springProfile`. MDC là map ThreadLocal để gắn correlationId hay traceId vào mọi dòng log; phải xóa trong `finally` vì thread được tái sử dụng, và nó không tự sang thread khác, nên với `@Async` tôi dùng `TaskDecorator` hoặc context propagation của Micrometer; WebFlux thì bật automatic context propagation của Reactor."*

---

## Phần 10: Luồng khởi động SpringApplication.run

### 10.1. Vì sao cần biết?

Hiểu luồng khởi động giúp bạn trả lời các câu như: "Muốn chạy code khi ứng dụng sẵn sàng thì đặt ở đâu?", "Sao listener của `ApplicationStartingEvent` khai báo bằng `@Component` không bao giờ chạy?", "Web server được tạo lúc nào?", "Khi nào Kubernetes bắt đầu gửi traffic?".

### 10.2. Sơ đồ

```
SpringApplication.run(App.class, args)
 │
 ├─ new SpringApplication(App.class)
 │    ├─ Xác định WebApplicationType: SERVLET / REACTIVE / NONE (dựa trên classpath)
 │    ├─ Load BootstrapRegistryInitializer, ApplicationContextInitializer,
 │    │  ApplicationListener từ META-INF/spring.factories
 │    └─ Xác định main class
 │
 └─ run(args)
      ├─ 1. Tạo DefaultBootstrapContext; lấy SpringApplicationRunListeners
      ├─ 2. Phát ApplicationStartingEvent
      ├─ 3. Chuẩn bị Environment: property sources (command line, env, system props),
      │      chạy EnvironmentPostProcessor, load config data (application.yml, profile)
      │      -> ApplicationEnvironmentPreparedEvent (logging system được cấu hình ở đây)
      ├─ 4. In banner
      ├─ 5. Tạo ApplicationContext theo WebApplicationType
      │      (SERVLET -> AnnotationConfigServletWebServerApplicationContext)
      ├─ 6. prepareContext: gán Environment, chạy ApplicationContextInitializer
      │      -> ApplicationContextInitializedEvent; đăng ký main class làm bean source
      │      -> ApplicationPreparedEvent
      ├─ 7. refreshContext -> AbstractApplicationContext.refresh():
      │      ├─ invokeBeanFactoryPostProcessors (ConfigurationClassPostProcessor:
      │      │   component scan, @Import, auto-configuration -> BeanDefinition)
      │      ├─ registerBeanPostProcessors
      │      ├─ onRefresh() -> TẠO embedded web server (Tomcat)
      │      ├─ finishBeanFactoryInitialization -> tạo mọi singleton non-lazy
      │      └─ finishRefresh -> SmartLifecycle.start() (web server bắt đầu nhận kết nối),
      │                          ContextRefreshedEvent
      ├─ 8. afterRefresh (hook rỗng)
      ├─ 9. Phát ApplicationStartedEvent (+ LivenessState.CORRECT)
      ├─ 10. Gọi ApplicationRunner và CommandLineRunner (theo @Order)
      └─ 11. Phát ApplicationReadyEvent (+ ReadinessState.ACCEPTING_TRAFFIC)
         (Có lỗi bất kỳ bước nào -> ApplicationFailedEvent, FailureAnalyzer in báo cáo)
```

### 10.3. Giải thích từng giai đoạn

**Giai đoạn chuẩn bị (`new SpringApplication`)**: Boot nhìn classpath để đoán loại ứng dụng. Có Spring MVC và servlet thì là `SERVLET`; chỉ có WebFlux thì là `REACTIVE`; không có gì thì là `NONE` (ứng dụng console, batch). Nó cũng nạp các initializer và listener khai báo trong `META-INF/spring.factories`.

**Bước 1–2**: tạo bootstrap context và phát `ApplicationStartingEvent`, sự kiện sớm nhất. Lúc này chưa có `Environment`, chưa có `ApplicationContext`.

**Bước 3, chuẩn bị `Environment`**: gom tất cả nguồn property (tham số dòng lệnh, biến môi trường, system properties), chạy các `EnvironmentPostProcessor` (điểm mở rộng để thêm nguồn property tùy chỉnh), nạp file cấu hình theo profile. Xong thì phát `ApplicationEnvironmentPreparedEvent`, và **hệ thống logging được cấu hình ở đây** (vì cần đọc `logging.*` từ Environment). Đây là lý do `@PropertySource` không dùng được cho `logging.*`: nó chỉ được thêm ở bước 7, quá muộn.

**Bước 4–6**: in banner, tạo `ApplicationContext` đúng loại, chạy các `ApplicationContextInitializer`, đăng ký class main làm nguồn cấu hình, phát `ApplicationContextInitializedEvent` và `ApplicationPreparedEvent`.

**Bước 7, `refresh()`: phần lớn công việc nằm ở đây.** Nó chính là lifecycle container đã học ở file `04-spring-core/01-ioc-di-bean.md`:
- Chạy BeanFactoryPostProcessor, trong đó `ConfigurationClassPostProcessor` làm component scan, xử lý `@Import`, nạp auto-configuration, tạo ra toàn bộ `BeanDefinition`.
- Đăng ký BeanPostProcessor.
- `onRefresh()`: **tạo embedded web server** (Tomcat), nhưng chưa nhận kết nối.
- Tạo mọi singleton không lazy.
- `finishRefresh()`: gọi `SmartLifecycle.start()`, lúc này **web server mới bắt đầu nhận kết nối**; phát `ContextRefreshedEvent`.

**Bước 9**: phát `ApplicationStartedEvent`, liveness chuyển sang `CORRECT`.

**Bước 10**: gọi các `ApplicationRunner` và `CommandLineRunner` theo `@Order`.

**Bước 11**: phát `ApplicationReadyEvent`, readiness chuyển sang `ACCEPTING_TRAFFIC`. Kubernetes bắt đầu gửi traffic.

Nếu có lỗi ở bất kỳ bước nào: phát `ApplicationFailedEvent`, `FailureAnalyzer` in báo cáo dễ đọc, context đóng lại.

### 10.4. Những điểm hay bị hỏi

- **`ApplicationRunner` khác `CommandLineRunner`**: `ApplicationRunner` nhận `ApplicationArguments` đã được phân tích (phân biệt option `--name=value` và tham số thường), `CommandLineRunner` nhận mảng `String[]` thô. Cả hai đều chạy **sau khi context refresh xong**, **trước** `ApplicationReadyEvent`.

- **Runner chạy lâu sẽ trì hoãn readiness**: Kubernetes chưa gửi traffic tới khi runner xong. Điều này tốt cho việc warm-up (nạp cache trước khi nhận request), nhưng xấu nếu quá lâu, vượt ngưỡng `startupProbe`, khiến Kubernetes giết pod.

- **Listener cho event rất sớm** (`ApplicationStartingEvent`, `ApplicationEnvironmentPreparedEvent`) **không đăng ký được bằng `@Component`**, vì lúc đó `ApplicationContext` chưa tồn tại, không ai quét component cả. Phải đăng ký qua `META-INF/spring.factories` hoặc `SpringApplication.addListeners(...)`.

- **Đo thời gian khởi động**: dùng `ApplicationStartup` (ví dụ `BufferingApplicationStartup`) kết hợp endpoint `/actuator/startup` để thấy bước nào, bean nào tốn thời gian.

```java
public static void main(String[] args) {
    SpringApplication app = new SpringApplication(OrderApplication.class);
    app.setApplicationStartup(new BufferingApplicationStartup(2048)); // ghi lại các bước khởi động
    app.run(args);
}
```

**Khi phỏng vấn, trả lời gọn như sau:** *"`SpringApplication.run` xác định loại ứng dụng từ classpath, phát `ApplicationStartingEvent`, chuẩn bị Environment gồm nạp file cấu hình và cấu hình logging, tạo ApplicationContext, rồi `refresh()`: chạy BeanFactoryPostProcessor để component scan và nạp auto-config, đăng ký BeanPostProcessor, tạo embedded web server trong `onRefresh`, tạo singleton, rồi start web server. Sau đó phát `ApplicationStartedEvent`, chạy các runner, và cuối cùng `ApplicationReadyEvent` khi readiness chuyển sang nhận traffic. Listener cho event sớm phải đăng ký qua `spring.factories` vì lúc đó chưa có context."*

---

## Phần 11: Embedded server và graceful shutdown

### 11.1. Embedded server

**Bài toán cũ**: trước Boot, bạn cài Tomcat lên server, đóng gói ứng dụng thành file WAR, copy vào thư mục `webapps`. Version Tomcat và cấu hình Tomcat nằm ngoài source code, mỗi server một kiểu.

**Embedded server** đảo ngược điều đó: **Tomcat là một thư viện nằm bên trong ứng dụng**. Ứng dụng là một file jar tự chạy (`java -jar app.jar`), tự khởi động Tomcat của nó. Version và cấu hình server nằm trong source code, đi cùng ứng dụng. Mô hình này hợp hoàn hảo với container (Docker, Kubernetes).

- **Servlet stack**: **Tomcat** (mặc định), Jetty, Undertow. Đổi server bằng cách exclude `spring-boot-starter-tomcat` rồi thêm starter khác. Lưu ý: Boot 4 bỏ hỗ trợ Undertow vì Undertow chưa tương thích Servlet 6.1.
- **Reactive stack**: **Reactor Netty** (mặc định), Tomcat, Jetty, Undertow.
- **Đóng gói**: executable fat jar có cấu trúc `BOOT-INF/classes` (code của bạn), `BOOT-INF/lib` (các jar phụ thuộc), và một launcher (`JarLauncher`) biết cách đọc jar lồng trong jar. Vẫn build WAR được nếu cần deploy lên server ngoài (`SpringBootServletInitializer`).

**Cấu hình Tomcat quan trọng**, giải thích từng thông số:

```yaml
server:
  tomcat:
    threads:
      max: 200            # mặc định 200 worker thread
      min-spare: 10
    max-connections: 8192 # mặc định với NIO
    accept-count: 100     # hàng đợi khi hết connection
    connection-timeout: 20s
  max-http-request-header-size: 8KB
spring:
  threads:
    virtual:
      enabled: true       # Boot 3.2+ & Java 21: Tomcat dùng virtual thread cho request
```

- `threads.max`: số **worker thread** tối đa, tức số request được xử lý **đồng thời**. Mặc định 200.
- `max-connections`: số kết nối TCP Tomcat chấp nhận và giữ cùng lúc. Với connector NIO, một kết nối không cần chiếm thread khi nó đang rảnh (ví dụ keep-alive chờ request tiếp theo), nên con số này lớn hơn số thread nhiều.
- `accept-count`: khi đã đạt `max-connections`, các kết nối mới xếp hàng ở mức hệ điều hành, tối đa bao nhiêu. Vượt nữa thì bị từ chối.
- `spring.threads.virtual.enabled` (Boot 3.2+, Java 21): mỗi request chạy trên một **virtual thread** (thread nhẹ do JVM quản lý) thay vì thread trong pool 200, nên giới hạn "200 request đồng thời" gần như biến mất với tác vụ chủ yếu chờ I/O.

> 💡 **Hình dung đời thường**: Tomcat giống một ngân hàng. `max-connections` là số khách được vào sảnh, `threads.max` là số **quầy giao dịch** có nhân viên, `accept-count` là số người được đứng xếp hàng ngoài cửa khi sảnh đã đầy. Khách trong sảnh nhưng chưa có quầy trống thì ngồi chờ; ngoài cửa đầy thì khách mới bị từ chối.

### 11.2. Graceful shutdown

**Bài toán.** Kubernetes muốn xóa pod (deploy bản mới, scale down) nên gửi tín hiệu **SIGTERM**. Nếu ứng dụng tắt ngay lập tức, những request đang xử lý dở bị cắt ngang: khách nhận lỗi 502, đơn hàng có thể đang ghi dở. Mỗi lần deploy là một lần có lỗi.

Mong muốn: **ngừng nhận request mới, hoàn tất các request đang xử lý, rồi mới đóng ứng dụng.** Đó là **graceful shutdown** (tắt "nhẹ nhàng").

```yaml
server:
  shutdown: graceful                      # Boot 2.3+; từ Boot 3.4 graceful là MẶC ĐỊNH
spring:
  lifecycle:
    timeout-per-shutdown-phase: 30s       # mặc định 30s
```

**Trình tự khi `context.close()` được gọi** (do shutdown hook của JVM khi nhận SIGTERM):

1. Readiness chuyển sang `REFUSING_TRAFFIC`.
2. Các `SmartLifecycle` được `stop()` theo phase: web server **ngừng nhận kết nối mới**, rồi **chờ các request đang chạy hoàn tất**, tối đa `timeout-per-shutdown-phase`. Hết thời gian mà vẫn còn request thì chúng bị cắt.
3. Hủy các singleton: `@PreDestroy`, đóng connection pool DB, đóng Kafka consumer...

**Những điểm cần biết khi chạy trên Kubernetes:**

1. **Độ trễ khi gỡ endpoint.** Khi Kubernetes quyết định xóa pod, hai việc xảy ra **song song**: gửi SIGTERM cho pod, và cập nhật Service/Ingress để gỡ pod khỏi danh sách nhận traffic. Việc cập nhật cần thời gian lan tới mọi node và load balancer. Diễn biến khi không xử lý:
   1. Pod nhận SIGTERM, ngừng nhận kết nối mới ngay.
   2. Load balancer chưa biết pod đang tắt, vẫn gửi request tới.
   3. Các request đó bị từ chối, khách nhận lỗi.

   Cách giải: thêm **`preStop` hook** `sleep 5-10s` vào pod. Kubernetes chạy preStop **trước** khi gửi SIGTERM, nên ứng dụng vẫn phục vụ bình thường trong mấy giây đó, đủ để load balancer cập nhật xong.

2. **`terminationGracePeriodSeconds`** (mặc định 30 giây) là tổng thời gian Kubernetes chờ trước khi gửi **SIGKILL** (giết cứng). Nó phải **lớn hơn** thời gian preStop cộng `timeout-per-shutdown-phase`, nếu không ứng dụng bị giết giữa chừng khi đang chờ request hoàn tất.

3. **`kill -9` (SIGKILL) không có graceful shutdown nào cả**: JVM bị dừng ngay, không chạy shutdown hook.

4. **Executor tự tạo**: `ExecutorService` bạn tự tạo bằng tay phải tự shutdown trong `@PreDestroy`. `ThreadPoolTaskExecutor` của Spring có `setWaitForTasksToCompleteOnShutdown(true)` kết hợp `setAwaitTerminationSeconds(...)` để chờ task đang chạy.

```
Kubernetes xóa pod
  ├─▶ preStop: sleep 10s        (ứng dụng vẫn phục vụ, load balancer kịp gỡ pod)
  ├─▶ SIGTERM ─▶ readiness REFUSING ─▶ Tomcat ngừng nhận kết nối mới
  │              ─▶ chờ request đang chạy (tối đa 30s) ─▶ @PreDestroy, đóng pool
  └─▶ nếu quá terminationGracePeriodSeconds: SIGKILL
```

> 💡 **Liên hệ .NET**: Kestrel tương đương embedded Tomcat. Thời gian chờ khi tắt được điều khiển bởi `HostOptions.ShutdownTimeout` (mặc định 30 giây từ .NET 6), và `IHostApplicationLifetime.ApplicationStopping` tương đương các callback shutdown của Spring.

**Khi phỏng vấn, trả lời gọn như sau:** *"Boot nhúng Tomcat vào ứng dụng nên chạy bằng `java -jar`, hợp với container. Tomcat mặc định 200 worker thread, và từ Boot 3.2 với Java 21 có thể bật virtual thread. Graceful shutdown, mặc định từ Boot 3.4, khi nhận SIGTERM sẽ chuyển readiness sang từ chối traffic, ngừng nhận kết nối mới, chờ request đang chạy tới `timeout-per-shutdown-phase`, rồi hủy bean. Trên Kubernetes tôi thêm preStop sleep vài giây để load balancer kịp gỡ pod, và đặt `terminationGracePeriodSeconds` lớn hơn preStop cộng timeout để không bị SIGKILL giữa chừng."*

---

## Phần 12: Migration Boot 2 → 3

### 12.1. Vì sao đây là lần nâng cấp lớn

Phần lớn các lần nâng version Boot chỉ là sửa vài deprecation. Boot 3 thì khác vì hai thay đổi nền tảng:

1. **Java 17 là tối thiểu.** Boot 3 / Spring 6 yêu cầu Java 17+ (Boot 2.x hỗ trợ từ Java 8).
2. **Chuyển từ Java EE sang Jakarta EE 9/10.** Khi Oracle chuyển Java EE cho Eclipse Foundation, tên package `javax.*` không được dùng tiếp cho các phiên bản mới, nên mọi API được đổi sang `jakarta.*`. Ví dụ `javax.persistence` thành `jakarta.persistence`, `javax.servlet` thành `jakarta.servlet`, `javax.validation` thành `jakarta.validation`, `javax.annotation.PostConstruct` thành `jakarta.annotation.PostConstruct`. **Không** đổi: các package thuộc chính JDK như `javax.sql.DataSource`, `javax.crypto`.

Hệ quả của thay đổi thứ hai: **mọi thư viện bên thứ ba dùng các API này cũng phải có bản hỗ trợ Jakarta** (Hibernate 6, Tomcat 10, Jetty 11/12, EhCache 3 với classifier jakarta...). Một thư viện cũ dùng `javax.servlet` sẽ không chạy được.

### 12.2. Bảng thay đổi chính

| Thay đổi | Chi tiết |
|---|---|
| **Java 17 baseline** | Boot 3 / Spring 6 yêu cầu Java 17+ (Boot 2.x hỗ trợ Java 8) |
| **Jakarta EE 9/10** | `javax.persistence` → `jakarta.persistence`, `javax.servlet` → `jakarta.servlet`, `javax.validation` → `jakarta.validation`, `javax.annotation.PostConstruct` → `jakarta.annotation.PostConstruct`. **Không** đổi: `javax.sql.DataSource`, `javax.crypto` (thuộc JDK) |
| Thư viện bên thứ ba | Phải dùng bản hỗ trợ Jakarta (Hibernate 6, Tomcat 10, Jetty 11/12, EhCache 3 jakarta classifier...) |
| Hibernate 6 | Thay đổi HQL, hệ thống type, cách đặt tên sequence, bỏ `org.hibernate.type` cũ, ID generator mặc định |
| Đăng ký auto-config | Chỉ còn `AutoConfiguration.imports` |
| Property đổi tên | Ví dụ `spring.redis.*` → `spring.data.redis.*`; dùng `spring-boot-properties-migrator` (dependency runtime tạm thời) để log các property cũ |
| Spring MVC | **Trailing slash matching tắt mặc định** (`/orders/` không còn khớp `/orders`); `ResponseEntityExceptionHandler`, `ProblemDetail` |
| Observability | Micrometer Observation, Micrometer Tracing thay Spring Cloud Sleuth |
| Spring Security 6 | `WebSecurityConfigurerAdapter` đã bị xóa (deprecated từ 5.7), thay bằng bean `SecurityFilterChain`; `authorizeRequests` → `authorizeHttpRequests`; `antMatchers` → `requestMatchers` |
| `@ConstructorBinding` | Không cần cho class một constructor; chuyển package mới |
| Actuator | `/env`, `/configprops` che mọi giá trị theo mặc định |
| HTTP status | `HttpStatus` được thay bằng interface `HttpStatusCode` ở nhiều API (ví dụ `ResponseEntity.getStatusCode()`) |
| Native | Hỗ trợ GraalVM native image chính thức, có AOT engine |

Ba thay đổi hay gây lỗi âm thầm, nên nhấn mạnh khi phỏng vấn:
- **Trailing slash**: client đang gọi `/api/orders/` (có dấu `/` cuối) sẽ nhận 404 sau khi nâng cấp, dù code không đổi gì.
- **Auto-config qua `spring.factories`**: thư viện nội bộ cũ im lặng không còn tạo bean.
- **Hibernate 6**: một số câu HQL và cách sinh ID thay đổi hành vi, có thể chỉ lộ ra khi chạy với dữ liệu thật.

### 12.3. Chiến lược migration khuyên dùng

1. **Nâng lên Boot 2.7 mới nhất trước**, xử lý hết mọi cảnh báo deprecation. Boot 2.7 được thiết kế làm bước đệm: nhiều API mới của Boot 3 đã có sẵn ở 2.7.
2. **Nâng Java lên 17** (vẫn trên Boot 2.7).
3. **Nâng lên Boot 3.0** (rồi tiếp lên bản 3.x mới), dùng **OpenRewrite** recipe (`org.openrewrite.java.spring.boot3.UpgradeSpringBoot_3_0`) để tự động đổi `javax` sang `jakarta` và cập nhật các API.
4. **Thêm `spring-boot-properties-migrator` tạm thời**: lúc khởi động nó in ra property nào đã đổi tên, và tạm thời ánh xạ giúp. Gỡ ra sau khi sửa xong.
5. **Chạy toàn bộ test**, đặc biệt kiểm tra kỹ query Hibernate 6 và các URL có dấu `/` cuối.

**Khi phỏng vấn, trả lời gọn như sau:** *"Boot 3 yêu cầu Java 17 và chuyển sang Jakarta EE, nên mọi `javax.persistence`, `javax.servlet`, `javax.validation` thành `jakarta.*`, và thư viện bên thứ ba phải có bản hỗ trợ Jakarta. Các thay đổi khác: Hibernate 6, Security 6 bỏ `WebSecurityConfigurerAdapter`, auto-config chỉ đăng ký qua file `.imports`, trailing slash matching bị tắt, Micrometer Tracing thay Sleuth. Chiến lược của tôi là lên 2.7 và xử lý hết deprecation, lên Java 17, rồi dùng OpenRewrite để lên 3.x, thêm properties-migrator tạm thời, và chạy toàn bộ test."*

---

## Phần 13: GraalVM native image

### 13.1. Bài toán: JVM khởi động chậm và tốn RAM

Một ứng dụng Spring Boot trên JVM thường mất vài giây tới vài chục giây để khởi động và dùng vài trăm MB RAM. Với service chạy liên tục, điều này không sao. Nhưng với **serverless** (mỗi request có thể khởi động một instance mới), **scale-to-zero** (tắt hết khi không có tải, bật lại khi có request), hay **công cụ dòng lệnh**, vài giây khởi động là quá chậm.

**Native image** là kỹ thuật **biên dịch AOT (Ahead-Of-Time, biên dịch trước)** toàn bộ ứng dụng Java thành một **file thực thi native** cho hệ điều hành, không cần JVM lúc chạy. GraalVM phân tích toàn bộ code từ hàm `main`, chỉ giữ lại những gì có thể được dùng tới, và biên dịch thẳng ra mã máy.

### 13.2. Giả định "closed-world" và cái giá của nó

Để làm được điều đó, GraalVM dựa trên **closed-world assumption** (giả định thế giới đóng): **mọi class, method, resource mà ứng dụng sẽ dùng phải được biết tại thời điểm build**. Không có chuyện nạp class mới lúc chạy.

Vấn đề là Java truyền thống, và Spring nói riêng, dựa rất nhiều vào những thứ "động": **reflection** (gọi method theo tên lúc runtime), **dynamic proxy**, đọc **resource** theo đường dẫn, **serialization**. Phân tích tĩnh không thể biết trước những thứ này, nên chúng phải được khai báo tường minh dưới dạng "hint". Thêm vào đó, các quyết định như profile hay `@Conditional` bị **"đóng băng" tại thời điểm build**: bean nào tồn tại được quyết định lúc build, không đổi được lúc chạy.

| Ưu điểm | Nhược điểm |
|---|---|
| Khởi động cực nhanh (thường chục tới trăm mili giây) | Build lâu (vài phút), tốn nhiều RAM khi build |
| Bộ nhớ RSS thấp | Throughput đỉnh thường thấp hơn JVM có JIT (trừ khi dùng PGO của Oracle GraalVM) |
| Hợp serverless, scale-to-zero, CLI | **Closed-world**: reflection, dynamic proxy, resource, serialization phải biết trước lúc build |
| Image container nhỏ | Không nạp class động lúc chạy; profile và `@Conditional` bị "đóng băng" tại build time |
| | Debug và profiling khác JVM; một số thư viện chưa tương thích |

**Vì sao throughput thấp hơn?** JVM có **JIT compiler**: nó quan sát code chạy thực tế và tối ưu những đoạn "nóng" dựa trên dữ liệu thật. Native image biên dịch trước một lần, không có thông tin runtime đó. PGO (Profile-Guided Optimization) của Oracle GraalVM bù lại phần nào bằng cách thu thập profile từ một lần chạy thử.

### 13.3. Spring Boot 3 hỗ trợ thế nào: AOT processing

Spring Boot 3 hỗ trợ native image qua **AOT processing**. Lúc build, Spring **chạy thử phần phân tích context** của ứng dụng (đánh giá condition, tìm bean), rồi:
1. **Sinh code Java** tạo các bean definition một cách tường minh, thay cho việc quét classpath và dùng reflection lúc chạy.
2. **Sinh RuntimeHints**: các file cấu hình reflection, proxy, resource (reflect-config, proxy-config, resource-config) để GraalVM biết cần giữ lại những gì.

```bash
# Maven (cần GraalVM + native-maven-plugin; profile native có sẵn trong spring-boot-starter-parent)
./mvnw -Pnative native:compile
# Hoặc build container image native bằng Cloud Native Buildpacks, không cần cài GraalVM local
./mvnw -Pnative spring-boot:build-image
```

**Khai báo hint cho code của bạn dùng reflection** (Spring không tự biết):

```java
@Configuration
@ImportRuntimeHints(MyHints.class)
public class NativeConfig {}

class MyHints implements RuntimeHintsRegistrar {
    @Override
    public void registerHints(RuntimeHints hints, ClassLoader cl) {
        hints.reflection().registerType(LegacyDto.class, MemberCategory.values()); // cho phép reflection trên LegacyDto
        hints.resources().registerPattern("templates/*.txt");                        // giữ lại các file resource này
    }
}
```

Hoặc gọn hơn cho class dùng để bind JSON: `@RegisterReflectionForBinding(LegacyDto.class)`.

**Các lựa chọn khác để khởi động nhanh mà vẫn ở trên JVM:**
- **CDS/AppCDS** (Class Data Sharing): lưu sẵn dữ liệu class đã nạp để lần sau nạp nhanh hơn. Boot 3.3+ hỗ trợ giải nén jar theo cấu trúc thân thiện với CDS.
- **CRaC** (Coordinated Restore at Checkpoint): chụp lại trạng thái của JVM đang chạy (đã khởi động xong, đã warm-up) và khôi phục từ đó. Boot 3.2+ hỗ trợ.
- **Project Leyden** (JDK 24+): AOT cache tích hợp vào JDK.

> 💡 **Liên hệ .NET**: tương đương **Native AOT** của .NET 7+, với cùng loại hạn chế: reflection và code động bị giới hạn, cần trimming. Dev .NET đã quen với cảnh báo "trim-unsafe" sẽ thấy RuntimeHints rất quen thuộc.

**Khi phỏng vấn, trả lời gọn như sau:** *"Native image biên dịch AOT ứng dụng thành file thực thi không cần JVM, khởi động trong vài chục tới vài trăm mili giây và tốn ít RAM, hợp serverless, scale-to-zero và CLI. Cái giá là giả định closed-world: reflection, proxy, resource phải được khai báo lúc build, profile và condition bị đóng băng, build lâu, và mất JIT nên throughput đỉnh thường thấp hơn. Spring Boot 3 hỗ trợ bằng AOT processing, sinh code bean definition và RuntimeHints lúc build. Với service chạy lâu, tải ổn định, tôi vẫn chọn JVM, hoặc dùng CDS hay CRaC để cải thiện thời gian khởi động."*

---

## Góc nhìn từ .NET

Bảng đối chiếu nhanh:

| Spring Boot | ASP.NET Core | Ghi chú |
|---|---|---|
| `SpringApplication.run` | `WebApplication.CreateBuilder(args).Build().Run()` | |
| Auto-configuration | Không có tương đương "ma thuật"; .NET đăng ký tường minh `builder.Services.AddXxx()` | Boot ngầm định nhiều hơn |
| Starter | NuGet package + extension method `AddXxx()` | Custom starter tương đương thư viện có extension cho `IServiceCollection` |
| `@ConditionalOnMissingBean` | `services.TryAddSingleton<...>()` | Cùng ý tưởng "chỉ đăng ký nếu chưa có" |
| `application.yml` / `application-prod.yml` | `appsettings.json` / `appsettings.Production.json` | |
| Profile `spring.profiles.active` | `ASPNETCORE_ENVIRONMENT` / `DOTNET_ENVIRONMENT` | .NET một environment, Spring nhiều profile cùng lúc |
| Thứ tự property: command line > env > file | Mặc định: command line > env var > user secrets (dev) > appsettings.{Env}.json > appsettings.json | Rất giống |
| Biến môi trường `APP_ORDER_MAXITEMS` | `App__Order__MaxItems` (dấu `__`) | |
| `@ConfigurationProperties` + `@Validated` | `IOptions<T>` + `services.AddOptions<T>().BindConfiguration("...").ValidateDataAnnotations().ValidateOnStart()` | |
| `@RefreshScope` (Spring Cloud) | `IOptionsMonitor<T>` / `IOptionsSnapshot<T>` | Spring Boot thuần không reload config lúc chạy |
| Actuator health | Health Checks `MapHealthChecks("/health")` | |
| Liveness/Readiness | Health check tags + filter | |
| Micrometer | `System.Diagnostics.Metrics` + OpenTelemetry | |
| SLF4J + Logback | `ILogger<T>` + provider (Serilog, NLog) | SLF4J tương đương abstraction `Microsoft.Extensions.Logging` |
| MDC | `ILogger.BeginScope(...)`, Serilog `LogContext` | Scope của .NET dựa trên `AsyncLocal` nên tự đi qua `await`; MDC là ThreadLocal nên **không** |
| Embedded Tomcat | Kestrel | |
| Graceful shutdown | `HostOptions.ShutdownTimeout` (mặc định 30s từ .NET 6) | |
| GraalVM native image | Native AOT (.NET 7+) | Cùng hạn chế reflection/trimming |
| Spring Boot DevTools | `dotnet watch` / Hot Reload | |

Những khác biệt quan trọng nhất, cần nói được bằng lời:

**1. "Không đăng ký là không có" so với "có jar là có bean".** Dev .NET quen với việc mọi thứ phải được gọi `AddXxx()` trong `Program.cs`. Ở Boot, **thêm một jar vào classpath có thể kích hoạt cả một nhóm bean**. Ví dụ kinh điển: thêm `spring-boot-starter-security` (kể cả gián tiếp qua một dependency khác) thì toàn bộ endpoint bị khóa bằng basic auth, với mật khẩu sinh ngẫu nhiên in trong log. Vì vậy kỹ năng đọc condition report (`--debug`) quan trọng hơn nhiều so với bên .NET.

**2. Một environment so với nhiều profile.** .NET có đúng một `ASPNETCORE_ENVIRONMENT`. Boot cho phép bật đồng thời `prod,eu,kafka`, cộng thêm profile groups. Linh hoạt hơn, nhưng cũng dễ rối hơn nếu lạm dụng.

**3. Reload cấu hình.** `IOptionsMonitor<T>` của .NET cho phép đọc giá trị mới khi file cấu hình thay đổi mà không restart. Boot thuần bind cấu hình một lần lúc khởi động; muốn reload phải dùng Spring Cloud (`@RefreshScope`).

**4. MDC và AsyncLocal.** Log scope của .NET đi theo `await` một cách tự nhiên. MDC của Java gắn với thread, mất khi sang thread pool hoặc `@Async` (Phần 9.4).

---

## Câu hỏi phỏng vấn thường gặp

### Cơ bản

**Q1. Spring Boot khác Spring Framework thế nào?**
<details><summary>Đáp án</summary>

Spring Framework là phần lõi (IoC, AOP, MVC, data access); Spring Boot xây trên đó và cấu hình sẵn Spring theo quy ước, chứ không thay thế nó.

Boot bổ sung auto-configuration dựa trên classpath và property, starter cùng BOM quản lý version, embedded server để chạy bằng `java -jar`, externalized configuration và Actuator. Mọi thứ Boot tạo ra vẫn chỉ là bean Spring bình thường. Xem Phần 1.

**Điểm cộng**: nhấn mạnh "mặc định có quan điểm nhưng dễ ghi đè" nhờ `@ConditionalOnMissingBean`.

</details>

**Q2. `@SpringBootApplication` gồm những gì?**
<details><summary>Đáp án</summary>

Gồm `@SpringBootConfiguration` (một `@Configuration`), `@EnableAutoConfiguration` và `@ComponentScan`.

`@ComponentScan` quét package hiện tại và package con, có filter loại các class auto-config ra để chúng được xử lý đúng thứ tự. Vì vậy class main nên đặt ở package gốc. `@SpringBootConfiguration` còn là thứ mà test tìm để dựng context. Xem Phần 2.

**Điểm cộng**: giải thích vì sao auto-config không được để component scan quét tới.

</details>

**Q3. Starter là gì?**
<details><summary>Đáp án</summary>

Starter là một dependency gom các thư viện cần cho một tính năng, với version được quản lý bởi BOM `spring-boot-dependencies`.

Nó thường không có code, và đi cặp với auto-config tương ứng nằm trong `spring-boot-autoconfigure`: starter đưa thư viện lên classpath, auto-config thấy thư viện đó thì đăng ký bean. Xem Phần 1.3.

**Điểm cộng**: nhắc `spring-boot-starter-web` từ Boot 2.3 không còn kèm Bean Validation.

</details>

**Q4. Làm sao đổi port, đổi cấu hình theo môi trường?**
<details><summary>Đáp án</summary>

Đặt `server.port` trong `application.yml`, hoặc ghi đè bằng `--server.port=9000` hay biến môi trường `SERVER_PORT`.

Theo môi trường: dùng `application-{profile}.yml` kết hợp `spring.profiles.active`, hoặc đặt biến môi trường trong cấu hình triển khai. Nguồn ưu tiên cao hơn thắng, xem Phần 5.2.

**Điểm cộng**: nêu nguyên tắc build một artifact, cấu hình nằm ở môi trường (12-factor).

</details>

**Q5. `@Value` và `@ConfigurationProperties` khác nhau thế nào?**
<details><summary>Đáp án</summary>

`@Value` lấy từng giá trị và hỗ trợ SpEL; `@ConfigurationProperties` bind cả một nhóm có cấu trúc, an toàn kiểu, có relaxed binding đầy đủ và validation khi khởi động.

`@ConfigurationProperties` còn có metadata cho IDE, bất biến khi dùng record, và dễ test. Tôi dùng nó cho cấu hình ứng dụng, `@Value` chỉ cho giá trị lẻ. Xem Phần 7.

**Điểm cộng**: ví dụ cấu hình sai bị `@Validated` chặn ngay lúc khởi động.

</details>

**Q6. Actuator là gì? Kể vài endpoint.**
<details><summary>Đáp án</summary>

Actuator là module cung cấp endpoint vận hành cho production: health, info, metrics, prometheus, loggers, env, beans, conditions, mappings, threaddump, heapdump.

Mặc định qua HTTP chỉ expose `health`. Các endpoint nhạy cảm như `heapdump`, `env` phải được bảo vệ (port riêng, Spring Security). Xem Phần 8.

**Điểm cộng**: nêu dùng `/actuator/loggers` để đổi log level lúc chạy khi điều tra sự cố.

</details>

**Q7. Logging mặc định trong Boot là gì?**
<details><summary>Đáp án</summary>

SLF4J làm API (facade) và Logback làm implementation, kèm bridge đưa log từ JUL, JCL, Log4j về SLF4J.

Cấu hình bằng `logging.level.*` hoặc `logback-spring.xml`. Có thể đổi sang Log4j2 bằng starter tương ứng. Xem Phần 9.

**Điểm cộng**: giải thích vì sao nên đặt tên `logback-spring.xml` thay vì `logback.xml`.

</details>

### Trung cấp

**Q8. Auto-configuration hoạt động thế nào?**
<details><summary>Đáp án</summary>

`@EnableAutoConfiguration` import `AutoConfigurationImportSelector` (một `DeferredImportSelector`), đọc danh sách class từ `META-INF/spring/...AutoConfiguration.imports` của mọi jar, lọc exclude và condition, sắp thứ tự before/after, rồi đăng ký như các class cấu hình.

Vì nó được xử lý sau cấu hình của người dùng, `@ConditionalOnMissingBean` cho phép người dùng ghi đè bất kỳ bean nào. Diễn biến từng bước ở Phần 3.2 và 3.3.

**Điểm cộng**: nêu thay đổi từ `spring.factories` sang `AutoConfiguration.imports` ở 2.7/3.0, bước lọc nhanh bằng `spring-autoconfigure-metadata.properties`, và debug bằng `--debug`.

</details>

**Q9. Thứ tự ưu tiên property?**
<details><summary>Đáp án</summary>

Từ cao xuống: property của test, tham số dòng lệnh, `SPRING_APPLICATION_JSON`, system properties, biến môi trường, random, file cấu hình, `@PropertySource`, default properties.

Trong nhóm file: file theo profile bên ngoài jar, file chung bên ngoài jar, file theo profile trong jar, file chung trong jar. Bảng đầy đủ ở Phần 5.2.

**Điểm cộng**: `@PropertySource` không dùng được cho `logging.*` vì được thêm quá muộn, sau khi logging đã được cấu hình.

</details>

**Q10. Làm sao tắt một auto-config cụ thể?**
<details><summary>Đáp án</summary>

Dùng `@SpringBootApplication(exclude = X.class)` (hoặc `excludeName`), hoặc property `spring.autoconfigure.exclude`.

Cách khác: tự định nghĩa bean để auto-config lùi lại, hoặc đặt property tắt nếu auto-config có `@ConditionalOnProperty`. Xem Phần 2.2.

**Điểm cộng**: chọn cách phù hợp: muốn thay thế thì tự định nghĩa bean, muốn bỏ hẳn thì exclude.

</details>

**Q11. Liveness và readiness probe khác nhau thế nào?**
<details><summary>Đáp án</summary>

Liveness fail thì Kubernetes restart container; readiness fail thì Kubernetes ngừng route traffic tới pod.

Liveness không nên phụ thuộc DB hay dịch vụ ngoài, để tránh restart hàng loạt khi dependency chập chờn. Boot cung cấp `/actuator/health/liveness` và `/readiness`, cập nhật theo lifecycle: readiness nhận traffic sau `ApplicationReadyEvent`, từ chối khi bắt đầu shutdown. Xem Phần 8.4.

**Điểm cộng**: mô tả được kịch bản cascading failure khi liveness kiểm tra DB.

</details>

**Q12. MDC là gì? Vấn đề với thread pool?**
<details><summary>Đáp án</summary>

MDC là một map ThreadLocal để gắn ngữ cảnh như correlationId vào mọi dòng log.

Phải xóa trong `finally` vì thread được tái sử dụng cho request khác. MDC không tự truyền sang thread khác, nên với `@Async` hay executor cần `TaskDecorator` hoặc context propagation của Micrometer (`ContextPropagatingTaskDecorator` từ Boot 3.2). WebFlux cần automatic context propagation của Reactor. Xem Phần 9.4.

**Điểm cộng**: so sánh với `BeginScope` của .NET dựa trên `AsyncLocal` nên tự đi theo `await`.

</details>

**Q13. Mô tả các bước khởi động Spring Boot.**
<details><summary>Đáp án</summary>

Xác định loại ứng dụng, chuẩn bị Environment (nạp cấu hình, profile, cấu hình logging), tạo context, chạy initializer, refresh, phát started event, chạy runner, phát ready event.

Bên trong refresh: chạy BeanFactoryPostProcessor (component scan, auto-config), đăng ký BeanPostProcessor, `onRefresh` tạo web server, tạo singleton, rồi start lifecycle để web server nhận kết nối. Sơ đồ và giải thích ở Phần 10.

**Điểm cộng**: chỉ ra listener cho event sớm phải đăng ký qua `spring.factories` vì lúc đó chưa có context.

</details>

**Q14. Graceful shutdown hoạt động thế nào? Cấu hình gì cho Kubernetes?**
<details><summary>Đáp án</summary>

Bật `server.shutdown=graceful` (mặc định từ Boot 3.4) và đặt `spring.lifecycle.timeout-per-shutdown-phase`; khi nhận SIGTERM, readiness chuyển sang từ chối, web server ngừng nhận request mới, chờ request đang chạy, rồi hủy bean.

Với Kubernetes: thêm `preStop` sleep vài giây để endpoint kịp được gỡ khỏi load balancer, và đặt `terminationGracePeriodSeconds` lớn hơn preStop cộng timeout. Xem Phần 11.2.

**Điểm cộng**: giải thích vì sao cần preStop (việc gỡ endpoint và gửi SIGTERM chạy song song).

</details>

**Q15. Những thay đổi chính khi lên Boot 3?**
<details><summary>Đáp án</summary>

Java 17, `javax` sang `jakarta`, Hibernate 6, Spring Security 6 (bỏ `WebSecurityConfigurerAdapter`), auto-config chỉ qua file `.imports`, trailing slash matching bị tắt, Micrometer Observation/Tracing thay Sleuth, `ProblemDetail`, hỗ trợ native image.

Chiến lược: lên 2.7 trước và xử lý deprecation, lên Java 17, dùng OpenRewrite, thêm properties-migrator tạm thời. Xem Phần 12.

**Điểm cộng**: nêu các lỗi âm thầm cần kiểm tra (trailing slash, auto-config qua `spring.factories`, HQL Hibernate 6).

</details>

### Senior

**Q16. Thiết kế custom starter cho thư viện nội bộ.**
<details><summary>Đáp án</summary>

Tách hai module: `xxx-spring-boot-autoconfigure` chứa auto-config và properties, `xxx-spring-boot-starter` chỉ gom dependency.

Module autoconfigure có class `@AutoConfiguration` với `@ConditionalOnClass`, `@ConditionalOnMissingBean`, `@ConditionalOnProperty`; record `@ConfigurationProperties` có validation; file `.imports`; configuration processor. Test các kịch bản bật/tắt/ghi đè bằng `ApplicationContextRunner`. Tên không bắt đầu bằng `spring-boot-`, dùng `proxyBeanMethods = false`, dependency tùy chọn đánh `optional`. Xem Phần 4.

**Điểm cộng**: version starter theo version Boot, mặc định hợp lý không ép cấu hình, và cung cấp interface `Customizer` cho người dùng tinh chỉnh bean mà không phải thay hẳn.

</details>

**Q17. Thêm một dependency mới, app tự nhiên có hành vi lạ (ví dụ mọi endpoint yêu cầu login). Debug thế nào?**
<details><summary>Đáp án</summary>

Dependency mới (trực tiếp hoặc gián tiếp) đưa class lên classpath và kích hoạt `@ConditionalOnClass` của một auto-config nào đó.

Debug: `mvn dependency:tree` để tìm ai kéo thư viện vào, chạy `--debug` xem condition report (positive matches mới xuất hiện), `/actuator/conditions`, `/actuator/beans`. Xử lý: exclude dependency gián tiếp, exclude auto-config, hoặc tự định nghĩa bean. Xem Phần 3.5.

**Điểm cộng**: kể ví dụ cụ thể `spring-boot-starter-security` khóa mọi endpoint bằng basic auth với mật khẩu sinh ngẫu nhiên.

</details>

**Q18. Cấu hình secret cho app chạy trên Kubernetes?**
<details><summary>Đáp án</summary>

Mount Kubernetes Secret thành file và dùng `spring.config.import=configtree:/etc/secrets/`, hoặc đưa vào biến môi trường; tốt hơn nữa là dùng Vault, External Secrets Operator hoặc secret manager của cloud.

Không log secret; Actuator Boot 3 mặc định che mọi giá trị. Xoay vòng secret cần cơ chế reload (Spring Cloud Kubernetes/Vault với refresh) hoặc rolling restart. Xem Phần 5.5.

**Điểm cộng**: nêu rủi ro của biến môi trường (dễ lộ qua dump process, log khởi động) so với file mount.

</details>

**Q19. App khởi động chậm (40s). Bạn tối ưu thế nào?**
<details><summary>Đáp án</summary>

Đo trước khi sửa: `BufferingApplicationStartup` kết hợp `/actuator/startup` để biết bước nào, bean nào tốn thời gian.

Nguyên nhân phổ biến: component scan quá rộng, Hibernate validate schema hoặc khởi tạo metamodel lớn, Flyway migration, kết nối dịch vụ ngoài trong lúc khởi tạo bean, warm-up cache đồng bộ. Giải pháp: thu hẹp scan, exclude auto-config không dùng, lazy init có chọn lọc, chuyển warm-up sang chạy bất đồng bộ sau ready, CDS/AppCDS, CRaC, native image, tăng CPU request (JIT và GC song song lúc khởi động cần CPU). Xem Phần 10.4 và 13.

**Điểm cộng**: nhắc vấn đề CPU limit thấp trên Kubernetes làm khởi động chậm hơn hẳn.

</details>

**Q20. Metric có tag `userId` làm Prometheus quá tải. Giải thích và sửa.**
<details><summary>Đáp án</summary>

Mỗi tổ hợp giá trị tag là một time series; tag có cardinality cao như userId, orderId, URL thô tạo ra hàng triệu series và làm bộ nhớ Prometheus bùng nổ.

Sửa: bỏ tag cardinality cao, gom nhóm (hạng khách, vùng), dùng URI template; thông tin chi tiết từng người dùng đưa vào log hoặc trace. Có thể dùng `MeterFilter` để chặn hoặc giới hạn số giá trị tag (`MeterFilter.maximumAllowableTags`). Xem Phần 8.5.

**Điểm cộng**: phân biệt rõ vai trò của metric (tổng hợp), log và trace (chi tiết từng sự kiện).

</details>

**Q21. `@ConditionalOnMissingBean` trong config của chính app có vấn đề gì?**
<details><summary>Đáp án</summary>

Điều kiện được đánh giá theo những bean definition đã đăng ký tại thời điểm đó, mà thứ tự xử lý các class cấu hình của người dùng không được đảm bảo, nên kết quả không ổn định.

Chỉ nên dùng trong auto-configuration, vì auto-config được xử lý sau cấu hình người dùng và có thứ tự before/after rõ ràng. Xem Phần 3.4.

**Điểm cộng**: đề xuất thay bằng `@Profile`, `@ConditionalOnProperty`, hoặc đưa cấu hình đó vào một auto-config nội bộ.

</details>

**Q22. Trade-off của GraalVM native image? Khi nào dùng?**
<details><summary>Đáp án</summary>

Ưu điểm là khởi động nhanh, RAM thấp, image nhỏ, hợp serverless, scale-to-zero, CLI, sidecar; nhược điểm là build lâu, giả định closed-world, mất JIT nên throughput đỉnh thường thấp hơn, debug khó, profile cố định lúc build, một số thư viện chưa hỗ trợ.

Service chạy lâu với tải ổn định thường vẫn hợp JVM. Lựa chọn trung gian: CDS, CRaC. Xem Phần 13.

**Điểm cộng**: giải thích vì sao JIT cho throughput tốt hơn (tối ưu dựa trên dữ liệu chạy thật), và PGO bù lại phần nào.

</details>

**Q23. Làm sao reload cấu hình không restart?**
<details><summary>Đáp án</summary>

Boot thuần không hỗ trợ reload bean đã bind; cần Spring Cloud Config với `@RefreshScope` và `/actuator/refresh` (bean được tạo lại khi refresh), hoặc Spring Cloud Kubernetes để reload ConfigMap.

Cách khác là thiết kế đọc cấu hình động qua feature flag service (Unleash, LaunchDarkly). Log level thì đổi được lúc chạy qua `/actuator/loggers`. Ngược lại, cấu hình bất biến kết hợp rolling restart thường an toàn và dễ hiểu hơn.

**Điểm cộng**: chỉ ra rủi ro của reload: các instance có thể chạy với cấu hình khác nhau trong một khoảng thời gian.

</details>

**Q24. So sánh cấu hình Boot với ASP.NET Core Options pattern.**
<details><summary>Đáp án</summary>

Cả hai đều có nguồn cấu hình phân lớp (file, biến môi trường, dòng lệnh), bind vào object, và validation khi khởi động (`ValidateOnStart` tương đương `@Validated` với `@ConfigurationProperties`).

Khác: .NET có `IOptionsMonitor` reload sẵn, Boot cần Spring Cloud; biến môi trường .NET dùng `__`, Boot dùng `_` cùng relaxed binding; .NET có một environment, Boot có nhiều profile đồng thời và profile groups. Xem "Góc nhìn từ .NET".

**Điểm cộng**: nhắc Boot inject thẳng object properties, không bọc trong `IOptions<T>`.

</details>

---

## Bẫy thường gặp & câu hỏi follow-up

**1. Class main không ở package gốc.**
- *Câu trả lời sai hay gặp*: "Có `@RestController` là Spring tự tìm thấy."
- *Vì sao sai*: component scan chỉ quét package của class main và package con.
- *Trả lời đúng*: đặt class main ở package gốc; nếu không thì bean không được tạo, controller trả 404.

**2. `@PropertySource` với file YAML.**
- *Sai*: "Dùng `@PropertySource("classpath:extra.yml")` để nạp thêm cấu hình."
- *Vì sao sai*: `@PropertySource` mặc định không hỗ trợ YAML (cần `PropertySourceFactory` tùy chỉnh), và nó có ưu tiên thấp, nạp muộn.
- *Đúng*: dùng `spring.config.import`.

**3. Đặt `spring.profiles.active` trong `application-prod.yml`.**
- *Sai*: "File prod tự bật thêm profile `monitoring`."
- *Vì sao sai*: từ Boot 2.4, việc này gây lỗi khi khởi động.
- *Đúng*: dùng profile groups (`spring.profiles.group.prod`).

**4. Expose `/actuator/**` ra public.**
- *Sai*: "Expose hết cho tiện giám sát."
- *Vì sao sai*: lộ heapdump (chứa cả secret trong bộ nhớ), env, cho phép đổi log level.
- *Đúng*: chỉ expose những gì cần, chạy trên port management nội bộ, đặt sau Spring Security.

**5. Liveness kiểm tra DB.**
- *Sai*: "Liveness nên kiểm tra mọi dependency để biết app có khỏe không."
- *Vì sao sai*: DB chập chờn làm Kubernetes restart toàn bộ pod, gây cascading failure.
- *Đúng*: liveness chỉ phản ánh trạng thái nội tại; dependency (nếu cần) đưa vào readiness.

**6. Không xóa MDC.**
- *Sai*: "MDC gắn với request nên tự mất khi request kết thúc."
- *Vì sao sai*: MDC gắn với thread, mà thread được tái sử dụng.
- *Đúng*: luôn `MDC.remove` hoặc `MDC.clear` trong `finally`.

**7. Nghĩ `spring.factories` vẫn dùng được cho auto-config ở Boot 3.**
- *Sai*: "Thư viện cũ vẫn chạy bình thường sau khi nâng cấp."
- *Vì sao sai*: Boot 3 chỉ đọc `AutoConfiguration.imports`; auto-config đăng ký qua `spring.factories` im lặng không chạy.
- *Đúng*: chuyển sang file `.imports` và `@AutoConfiguration`.

**8. Quên `server.shutdown=graceful` (trước Boot 3.4).**
- *Sai*: "Spring tự đợi request xong rồi mới tắt."
- *Vì sao sai*: trước 3.4, mặc định là tắt ngay, request đang chạy bị cắt mỗi lần deploy.
- *Đúng*: bật graceful, đặt timeout, kết hợp preStop và `terminationGracePeriodSeconds` hợp lý.

**9. Trailing slash sau khi lên Boot 3.**
- *Sai*: "URL `/api/orders/` và `/api/orders` là một."
- *Vì sao sai*: Spring 6 tắt trailing slash matching mặc định.
- *Đúng*: sửa client, hoặc khai báo tường minh cả hai đường dẫn, hoặc dùng filter chuẩn hóa URL.

**10. `open-in-view` mặc định `true`.**
- *Sai*: "Để mặc định là ổn, Boot đã chọn sẵn."
- *Vì sao sai*: nó giữ `EntityManager` (và có thể connection) suốt request, cho phép lazy loading ẩn trong lúc serialize response, gây N+1 và giữ connection lâu. Boot in cảnh báo khi khởi động vì lý do này.
- *Đúng*: đặt `spring.jpa.open-in-view=false` cho REST API, fetch dữ liệu cần thiết trong tầng service.

**11. Follow-up: "Bean nào được tạo khi có hai auto-config cùng cung cấp `ObjectMapper`?"**
- *Sai*: "Spring báo lỗi hai bean cùng kiểu."
- *Vì sao sai*: mỗi auto-config đều có `@ConditionalOnMissingBean`, nên cái được xử lý trước thắng, cái sau lùi lại; thứ tự do before/after quyết định.
- *Đúng*: trả lời như trên, và thêm: muốn tinh chỉnh Jackson thì dùng `Jackson2ObjectMapperBuilderCustomizer` thay vì định nghĩa `ObjectMapper` mới, vì định nghĩa mới làm mất toàn bộ cấu hình mặc định của Boot.

**12. Follow-up: "`CommandLineRunner` ném exception thì sao?"**
- *Sai*: "Exception được log, ứng dụng vẫn chạy tiếp."
- *Vì sao sai*: runner là một phần của quá trình khởi động.
- *Đúng*: "Ứng dụng khởi động thất bại, phát `ApplicationFailedEvent`, context đóng và process thoát với exit code khác 0."

---

## Bài tập thực hành

1. **Condition report**: tạo ứng dụng web tối giản, chạy với `--debug`, tìm `DataSourceAutoConfiguration` trong negative matches; thêm H2 và JPA, chạy lại và thấy nó chuyển sang positive matches. Giải thích điều kiện nào đã thay đổi.
2. **Custom starter**: viết `greeting-spring-boot-starter` với `GreetingProperties` (record, có validation), `GreetingService` có `@ConditionalOnMissingBean`; test 3 kịch bản bằng `ApplicationContextRunner` như Phần 4.3.
3. **Thứ tự ưu tiên property**: đặt `app.message` ở `application.yml`, `application-dev.yml`, biến môi trường, tham số dòng lệnh; lần lượt bỏ từng nguồn và in giá trị để xác nhận thứ tự ở Phần 5.2.
4. **Actuator + Prometheus**: expose `/actuator/prometheus`, thêm Counter và Timer tùy chỉnh, chạy Prometheus bằng Docker và viết query `histogram_quantile` cho p95.
5. **Graceful shutdown**: tạo endpoint `/slow` sleep 10 giây; gửi request rồi `kill -TERM <pid>`; so sánh kết quả khi `server.shutdown=immediate` và `graceful`.
6. **MDC qua @Async**: chứng minh MDC bị mất ở thread async (log không có correlationId), rồi sửa bằng `TaskDecorator`.

---

## Tài liệu tham khảo

- Spring Boot Reference Documentation: https://docs.spring.io/spring-boot/
- Spring Boot — Creating Your Own Auto-configuration (trong reference docs): https://docs.spring.io/spring-boot/
- Spring Boot Release Notes & Migration Guides (2.7, 3.0, 3.4): https://github.com/spring-projects/spring-boot/wiki
- Micrometer Documentation: https://docs.micrometer.io/
- SLF4J Manual: https://www.slf4j.org/manual.html — Logback: https://logback.qos.ch/documentation.html
- GraalVM Native Image: https://www.graalvm.org/
- OpenRewrite Spring recipes: https://docs.openrewrite.org/
- Kubernetes — Configure Liveness, Readiness and Startup Probes: https://kubernetes.io/docs/
- Microsoft Docs — Configuration và Options pattern trong ASP.NET Core: https://learn.microsoft.com/aspnet/core/
