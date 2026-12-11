# Spring Boot — bản phân tích sâu

> **Cách dùng file này.** Bản này chỉ giữ những chủ đề gần như chắc chắn bị hỏi ở vòng senior về Spring Boot, nhưng mỗi chủ đề được mổ xẻ tới tận gốc: bài toán thật, bên trong chạy từng bước (kèm trích mã nguồn Spring Boot / Spring Framework / Tomcat), vì sao thiết kế như vậy, sự cố production, chuỗi câu hỏi đào sâu kèm đáp án, và câu trả lời mẫu. Đọc xong một chủ đề là đủ để trả lời, không cần mở thêm tài liệu.
>
> Phiên bản mục tiêu: **Spring Boot 3.5** (Spring Framework 6.2, Tomcat 10.1, Java 17+). Mã nguồn được trích nguyên văn (có chỗ rút gọn, đều ghi rõ) từ source jar `spring-boot-3.5.16`, `spring-boot-autoconfigure-3.5.16`, `spring-context-6.2.19`, `tomcat-embed-core-10.1.55`. Các đoạn log và kết quả in ra là **chạy thật** trên module [`05-spring-boot/examples`](../05-spring-boot/examples/) (xem [README](../05-spring-boot/examples/README.md)); lệnh `▶ Chạy thử` chạy từ thư mục gốc repo. Bản đầy đủ: [01-spring-boot-auto-config.md](../05-spring-boot/01-spring-boot-auto-config.md).

## Mục lục

- [1. Auto-configuration bên trong: từ @SpringBootApplication tới @ConditionalOnMissingBean](#1-auto-configuration-bên-trong-từ-springbootapplication-tới-conditionalonmissingbean)
- [2. Các @Conditional và cách đọc condition evaluation report](#2-các-conditional-và-cách-đọc-condition-evaluation-report)
- [3. Viết custom starter](#3-viết-custom-starter)
- [4. SpringApplication.run() đi từng bước](#4-springapplicationrun-đi-từng-bước)
- [5. Externalized configuration: thứ tự ưu tiên, relaxed binding, profiles và config data](#5-externalized-configuration-thứ-tự-ưu-tiên-relaxed-binding-profiles-và-config-data)
- [6. @ConfigurationProperties vs @Value](#6-configurationproperties-vs-value)
- [7. Embedded Tomcat: thread pool, max-connections, accept-count](#7-embedded-tomcat-thread-pool-max-connections-accept-count)
- [8. Actuator và probe liveness/readiness trên Kubernetes](#8-actuator-và-probe-livenessreadiness-trên-kubernetes)
- [9. Graceful shutdown](#9-graceful-shutdown)
- [Các câu hỏi nhanh](#các-câu-hỏi-nhanh)
- [Tự kiểm tra](#tự-kiểm-tra)

---

## 1. Auto-configuration bên trong: từ @SpringBootApplication tới @ConditionalOnMissingBean

**Interviewer muốn kiểm tra gì.** Câu mở gần như luôn là *"Auto-configuration hoạt động thế nào?"* hoặc *"Tôi tự khai báo `DataSource` thì sao Boot không tạo thêm một cái nữa?"*. Câu trả lời có ba tầng, và interviewer nghe xem bạn dừng ở tầng nào:

- Tầng "dùng được": bạn nói "Boot nhìn classpath rồi tạo bean". Đúng, nhưng ai cũng nói được.
- Tầng "hiểu cơ chế": bạn giải thích được auto-config được nạp **muộn hơn** cấu hình của bạn (nhờ một loại selector đặc biệt tên `DeferredImportSelector`), danh sách auto-config nằm trong file `AutoConfiguration.imports`, và điều kiện như `@ConditionalOnMissingBean` được kiểm tra trên **bean definition** (bản mô tả bean) chứ không phải trên bean đã tạo.
- Tầng "từng debug production": bạn kể được khi nào `@ConditionalOnMissingBean` cho kết quả sai, và biết mở report nào để chứng minh.

### 1.1. Bài toán cụ thể

Service đặt lệnh (`order-service`) dùng `spring-boot-starter-jdbc` và driver PostgreSQL. Chỉ cần đặt `spring.datasource.url`, ứng dụng đã có một `HikariDataSource`, một `JdbcTemplate`, một `DataSourceTransactionManager`. Không ai viết dòng `@Bean` nào.

Rồi team cần đọc từ read replica, nên tự khai báo:

```java
@Configuration
class DbConfig {
    @Bean
    DataSource myDataSource() {              // DataSource định tuyến primary/replica của team
        HikariDataSource ds = new HikariDataSource();
        ds.setJdbcUrl("jdbc:h2:mem:mine");
        return ds;
    }
}
```

Kết quả: ứng dụng có **đúng một** `DataSource` là `myDataSource`, và `JdbcTemplate` của Boot dùng luôn bean đó. Câu hỏi phỏng vấn nằm ở đây: Boot "biết" bạn đã khai báo bằng cách nào, và cái gì đảm bảo nó biết điều đó **trước** khi định tạo pool của nó? Nếu thứ tự ngược lại, bạn sẽ có hai `DataSource`, và mọi chỗ inject `DataSource` nổ `NoUniqueBeanDefinitionException` (lỗi "tìm thấy nhiều hơn một bean khớp kiểu").

Tôi đã chạy đúng kịch bản trên với Boot 3.5.16 và bật cờ `--debug`. Cờ này làm Boot in ra một bản báo cáo, cho từng auto-config, rằng nó được áp dụng hay bị bỏ và vì sao (mục 2 sẽ nói kỹ cách đọc). Dòng liên quan tới `DataSource` như sau:

```
[DS] [myDataSource]

   DataSourceAutoConfiguration.PooledDataSourceConfiguration:
      Did not match:
         - @ConditionalOnMissingBean (types: javax.sql.DataSource,javax.sql.XADataSource; SearchStrategy: all) found beans of type 'javax.sql.DataSource' myDataSource (OnBeanCondition)
```

Đọc dòng này: `PooledDataSourceConfiguration` (phần auto-config tạo pool Hikari) **không được áp dụng**, vì điều kiện `@ConditionalOnMissingBean` tìm kiểu `DataSource` và đã thấy bean `myDataSource`. Phần còn lại của chủ đề giải thích dòng log này ra đời thế nào.

### 1.2. Bên trong hoạt động thế nào — đi từng bước

Để trả lời "vì sao Boot luôn thấy bean của bạn trước", ta đi theo đúng trình tự Spring xử lý từ annotation trên class main cho tới lúc bean được tạo. Có sáu bước, và mấu chốt nằm ở **thứ tự** giữa chúng.

**Cần nhớ:** `@SpringBootApplication`, `@EnableAutoConfiguration`, file `AutoConfiguration.imports`, `@ConditionalOnMissingBean`, `DeferredImportSelector` (loại import "hoãn lại", chạy sau cấu hình của bạn), và một ý: điều kiện được kiểm tra trên bean definition, không phải trên bean thật.

**Bước 0: `@SpringBootApplication` thật ra là ba annotation gộp lại.** Bạn chỉ viết một annotation lên class main, nhưng nó là cách viết tắt của ba thứ, mỗi thứ lo một việc:

- `@SpringBootConfiguration`: chính là `@Configuration`, thêm vai trò "mốc" để `@SpringBootTest` tìm ra cấu hình gốc.
- `@EnableAutoConfiguration`: thực chất là một `@Import` trỏ tới một **selector** của auto-config. Đây là "cửa vào" của toàn bộ auto-config, và các bước sau xoay quanh nó.
- `@ComponentScan`: không ghi `basePackages`, nên nó quét **package chứa class main và mọi package con**. Đó là lý do class main thường đặt ở package gốc của project.

`@ComponentScan` này còn kèm một filter đặc biệt: nó loại khỏi việc quét những class auto-config, tức là class có `@AutoConfiguration` (hoặc có tên trong file `.imports`). Lý do là auto-config phải đi một đường riêng (bước 3) để được xử lý **sau** cấu hình của bạn. Nếu lỡ bị quét như component thường, nó sẽ bị xử lý lẫn lộn cùng lúc với cấu hình của bạn và mất đảm bảo thứ tự.

**Nếu muốn nhìn trong mã nguồn** (trích `SpringBootApplication.java`, rút gọn; phần để đối chiếu, không cần nhớ):

```java
@SpringBootConfiguration          // = @Configuration, và là "mốc" để @SpringBootTest tìm cấu hình gốc
@EnableAutoConfiguration          // = @Import(AutoConfigurationImportSelector.class) (+ @AutoConfigurationPackage)
@ComponentScan(excludeFilters = { @Filter(type = FilterType.CUSTOM, classes = TypeExcludeFilter.class),
		@Filter(type = FilterType.CUSTOM, classes = AutoConfigurationExcludeFilter.class) })
public @interface SpringBootApplication { ... }
```

> 📎 **Để tra mã nguồn (không cần thuộc):** selector của auto-config là `AutoConfigurationImportSelector`; filter loại auto-config khỏi scan là `AutoConfigurationExcludeFilter` (filter còn lại, `TypeExcludeFilter`, dùng cho test slice); `@EnableAutoConfiguration` còn kèm `@AutoConfigurationPackage` để ghi nhớ package gốc.

**Bước 1: mọi thứ diễn ra trong `refresh()`, trước khi có bean nào.** Khi `SpringApplication.run()` gọi `refresh()` (xem mục 4), một trong những việc đầu tiên là chạy một *BeanFactoryPostProcessor* đặc biệt: thành phần được Spring gọi để thêm hoặc sửa danh sách bean definition trước khi bean nào được tạo (bước 1 trong file Spring Core). Nó lấy class main làm điểm xuất phát rồi đọc dần các annotation: `@ComponentScan`, `@Import`, `@Bean`...

Điểm cần nắm: ở giai đoạn này **chưa có bean nào được tạo**. Spring chỉ đang lập danh sách **bean definition**, tức là các bản mô tả kiểu "sẽ có một bean tên X, kiểu Y, tạo bằng method Z". Mọi điều kiện của auto-config cũng được kiểm tra trên danh sách này.

**Bước 2: Spring xử lý cấu hình của bạn trước, gác auto-config sang một bên.** Đây là bước quyết định thứ tự. Một **selector** là class trả về danh sách tên class cần import thêm. Selector loại thường được gọi ngay khi gặp `@Import`. Còn selector loại **deferred** (`DeferredImportSelector`, "hoãn lại") thì chỉ được ghi vào một danh sách chờ, và danh sách chờ chỉ được xử lý **sau khi** mọi class cấu hình đã đọc xong. Selector của auto-config thuộc loại deferred. Ghép lại, trình tự là:

1. Spring gặp `@EnableAutoConfiguration` trên class main. Vì selector là loại deferred, nó **chỉ ghi nhớ**, chưa đọc auto-config nào.
2. Spring tiếp tục quét component và xử lý mọi class `@Configuration` của bạn, kể cả những class tìm thấy qua scan, đệ quy tới hết.
3. Chỉ khi toàn bộ cây cấu hình của bạn đã duyệt xong, Spring mới xử lý danh sách chờ: gọi selector để lấy danh sách auto-config.

Nhờ vậy, auto-config luôn được xếp **sau** cấu hình của bạn, bất kể bạn đặt class cấu hình ở đâu.

**Nếu muốn nhìn bước này trong mã nguồn** (trích Spring 6.2.19, rút gọn; phần để đối chiếu, không cần nhớ). Hàm đọc cấu hình có một vòng lặp xử lý class cấu hình, và một dòng xử lý danh sách chờ nằm **sau** vòng lặp:

```java
public void parse(Set<BeanDefinitionHolder> configCandidates) {
    for (BeanDefinitionHolder holder : configCandidates) {
        ...
        configClass = parse(annotatedBeanDef, holder.getBeanName()); // xử lý class main: @ComponentScan, @Import, @Bean...
        ...
    }
    this.deferredImportSelectorHandler.process();   // CHỈ SAU KHI duyệt xong tất cả mới xử lý danh sách chờ
}
```

Còn đây là chỗ một selector loại deferred bị đưa vào danh sách chờ khi gặp `@Import`:

```java
if (selector instanceof DeferredImportSelector deferredImportSelector) {
    this.deferredImportSelectorHandler.handle(configClass, deferredImportSelector); // chỉ ghi nhớ, chưa chạy
}
```

> 📎 **Để tra mã nguồn (không cần thuộc):** BeanFactoryPostProcessor ở bước 1 là `ConfigurationClassPostProcessor`, nó giao việc đọc annotation cho `ConfigurationClassParser`; đoạn trên là `ConfigurationClassParser.parse` và `processImports`; danh sách chờ là `deferredImportSelectorHandler`; `AutoConfigurationImportSelector` khai báo `implements DeferredImportSelector`.

**Bước 3: selector đọc danh sách ứng viên và lọc thô.** Khi đến lượt, selector phải trả lời câu hỏi "có những auto-config nào cần xét?". Nó chạy một dây chuyền lọc:

- **Lấy ứng viên.** Đọc **mọi** file `META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports` có trên classpath. Mỗi jar có thể mang một file như vậy, mỗi dòng là tên một class auto-config. Riêng jar `spring-boot-autoconfigure-3.5.16.jar` đã có **156 dòng**, thêm actuator thì thêm hàng chục nữa. (Nếu đặt `spring.boot.enableautoconfiguration=false` thì dừng ngay, không có auto-config nào.)
- **Bỏ những gì bạn đã exclude** (qua `exclude=...` hoặc property `spring.autoconfigure.exclude`). Nếu bạn exclude một class không phải auto-config, Boot ném lỗi ngay, để bắt lỗi gõ nhầm tên.
- **Lọc thô bằng metadata.** Đây là bước tối ưu khởi động, giải thích ngay bên dưới.
- **Ghi lại kết quả** vào report, để sau này `--debug` in ra được.

Vì sao cần lọc thô? Muốn biết một auto-config có điều kiện gì, cách thông thường là nạp class đó vào JVM rồi đọc annotation. Làm vậy với hơn 150 class, phần lớn sẽ bị loại, là phí thời gian khởi động. Nên lúc build, Boot sinh sẵn một **file metadata**, ghi điều kiện `@ConditionalOnClass`, `@ConditionalOnWebApplication`, `@ConditionalOnBean` của từng auto-config dưới dạng chuỗi văn bản. Bước lọc thô chỉ đọc file này. Ví dụ classpath không có `org.springframework.kafka.core.KafkaTemplate` thì `KafkaAutoConfiguration` bị loại luôn mà **không cần nạp class đó vào JVM**.

**Nếu muốn nhìn dây chuyền này trong mã nguồn** (Boot 3.5.16, nguyên văn; phần để đối chiếu, không cần nhớ):

```java
protected AutoConfigurationEntry getAutoConfigurationEntry(AnnotationMetadata annotationMetadata) {
    if (!isEnabled(annotationMetadata)) {                       // spring.boot.enableautoconfiguration=false -> tắt hết
        return EMPTY_ENTRY;
    }
    AnnotationAttributes attributes = getAttributes(annotationMetadata);
    List<String> configurations = getCandidateConfigurations(annotationMetadata, attributes); // đọc file .imports
    configurations = removeDuplicates(configurations);
    Set<String> exclusions = getExclusions(annotationMetadata, attributes);  // exclude=..., spring.autoconfigure.exclude
    checkExcludedClasses(configurations, exclusions);           // exclude một class KHÔNG phải auto-config -> ném lỗi
    configurations.removeAll(exclusions);
    configurations = getConfigurationClassFilter().filter(configurations);   // lọc nhanh bằng metadata, không nạp class
    fireAutoConfigurationImportEvents(configurations, exclusions);            // ghi vào condition evaluation report
    return new AutoConfigurationEntry(configurations, exclusions);
}
```

> 📎 **Để tra mã nguồn (không cần thuộc):** đoạn trên là `AutoConfigurationImportSelector.getAutoConfigurationEntry`; đọc file `.imports` là `getCandidateConfigurations`; kiểm tra exclude sai tên là `checkExcludedClasses`; lọc thô là `getConfigurationClassFilter().filter(...)`; file metadata là `META-INF/spring-autoconfigure-metadata.properties`.

**Bước 4: sắp thứ tự giữa các auto-config.** Danh sách còn lại sau khi lọc cần được sắp xếp, vì có auto-config phụ thuộc vào kết quả của auto-config khác. Boot sắp theo ba lớp: đầu tiên theo bảng chữ cái (để kết quả luôn ổn định giữa các lần chạy), rồi theo `@AutoConfigureOrder` (thứ tự thô bằng số), cuối cùng áp các ràng buộc `@AutoConfiguration(before = ..., after = ...)`.

Ràng buộc `after` là cái hay gặp nhất. Ví dụ `JdbcTemplateAutoConfiguration` khai báo `after = DataSourceAutoConfiguration.class`. Lý do: nó có điều kiện `@ConditionalOnSingleCandidate(DataSource.class)`, nghĩa là "chỉ tạo `JdbcTemplate` khi có đúng một `DataSource`". Điều kiện này chỉ trả lời đúng được khi bean definition `DataSource` (của bạn hoặc của Boot) đã được đăng ký trước đó.

> 📎 **Để tra mã nguồn (không cần thuộc):** việc sắp xếp nằm ở cuối `AutoConfigurationImportSelector.AutoConfigurationGroup.selectImports`, gọi `sortAutoConfigurations(...)`.

**Bước 5: đăng ký bean definition theo đúng thứ tự, kiểm tra điều kiện ngay lúc đăng ký.** Sau khi đọc xong, Spring có một danh sách class cấu hình đã xếp thứ tự: của bạn trước, auto-config sau. Nó duyệt danh sách đó **lần lượt**. Với mỗi class, rồi mỗi method `@Bean` bên trong, nó hỏi bộ đánh giá điều kiện: "có nên bỏ qua cái này không?".

Điều kiện kiểu "đã có bean chưa" phải được hỏi đúng lúc, không sớm hơn. Spring có hai pha đánh giá điều kiện: pha **đọc cấu hình** (lúc đọc class cấu hình) và pha **đăng ký bean** (lúc đăng ký từng bean definition). Điều kiện đứng sau `@ConditionalOnBean` và `@ConditionalOnMissingBean` khai báo rõ là chỉ muốn được hỏi ở pha sau, vì ở pha đọc cấu hình danh sách bean còn chưa đầy đủ. Kết quả là câu hỏi "đã có bean `DataSource` chưa?" được trả lời bằng cách **tra registry bean definition tại đúng thời điểm đó**, không tạo bean nào. Registry ở đây là danh sách các bean definition đã đăng ký tới lúc ấy.

**Nếu muốn nhìn trong mã nguồn** (phần để đối chiếu, không cần nhớ), class đứng sau hai annotation này khai báo pha của nó như sau:

```java
class OnBeanCondition extends FilteringSpringBootCondition implements ConfigurationCondition {
    @Override
    public ConfigurationPhase getConfigurationPhase() {
        return ConfigurationPhase.REGISTER_BEAN;   // chỉ đánh giá lúc đăng ký bean, khi registry đã có cấu hình của bạn
    }
```

> 📎 **Để tra mã nguồn (không cần thuộc):** vòng duyệt đăng ký là `ConfigurationClassBeanDefinitionReader.loadBeanDefinitions`, câu hỏi "có bỏ qua không" là `conditionEvaluator.shouldSkip(...)`; class đứng sau `@ConditionalOnBean`/`@ConditionalOnMissingBean` là `OnBeanCondition`; hai pha là `ConfigurationPhase.PARSE_CONFIGURATION` và `ConfigurationPhase.REGISTER_BEAN`.

**Ghép tất cả lại cho kịch bản ở 1.1.** Bảng dưới theo dõi registry qua từng bước, với app có `DbConfig.myDataSource()`. Hãy để ý cột giữa: nó cho thấy vào lúc auto-config hỏi, bean của bạn đã nằm sẵn trong registry.

| Bước | Registry bean definition kiểu `DataSource` | Giải thích |
|---|---|---|
| 1. Đọc class main | (trống) | Gặp `@EnableAutoConfiguration`, selector bị **gác lại**. |
| 2. Component scan thấy `DbConfig` | (chưa, mới đọc) | `DbConfig` được ghi nhận là class cấu hình, `myDataSource()` là một bean method. |
| 3. Xử lý danh sách chờ: gọi selector auto-config | (chưa) | Đọc 156+ ứng viên, lọc, sắp thứ tự; `DataSourceAutoConfiguration` qua được vì có `javax.sql.DataSource` trên classpath. |
| 4. Đăng ký definition của `DbConfig` | `myDataSource` | Class của bạn nằm trước trong danh sách, definition của bạn vào registry trước. |
| 5. Đăng ký definition của `DataSourceAutoConfiguration` | `myDataSource` | Phần tạo pool (`PooledDataSourceConfiguration`) có `@ConditionalOnMissingBean(DataSource.class)`: tra registry thấy `myDataSource`, điều kiện **sai**, cả class lồng bị bỏ qua. |
| 6. Đăng ký definition của `JdbcTemplateAutoConfiguration` | `myDataSource` | `@ConditionalOnSingleCandidate(DataSource.class)` đúng (đúng một ứng viên), `JdbcTemplate` được đăng ký và sẽ inject `myDataSource`. |
| 7. Tạo mọi singleton | | Bây giờ mới tạo bean thật. Chỉ có một pool. |

Nếu bước 4 và 5 đổi chỗ, bước 5 sẽ không thấy gì trong registry và đăng ký thêm `dataSource` của Boot. Toàn bộ "phép màu lùi lại" chỉ là **thứ tự xử lý cộng một câu tra registry**.

> 💡 Hình dung đời thường: bạn và nhà hàng cùng chuẩn bị tiệc. Nhà hàng có quy tắc "món nào khách tự mang tới thì bếp không nấu". Muốn quy tắc đó hoạt động, nhà hàng phải **đợi kiểm xong đồ khách mang tới** rồi mới lên thực đơn. `DeferredImportSelector` chính là "đợi kiểm xong đồ khách".

> 💡 Liên hệ .NET: `@ConditionalOnMissingBean` giống `services.TryAddSingleton<IFoo, DefaultFoo>()`. Khác biệt quan trọng nằm ở thứ tự. Ở .NET, thứ tự dòng trong `Program.cs` quyết định ai thắng: nếu bạn gọi `AddXxx()` của thư viện trước rồi mới `AddSingleton` của mình, thì `TryAdd` của thư viện đã đăng ký xong và vẫn thắng. Boot thì tự đảm bảo cấu hình của bạn luôn được xét trước, bất kể bạn viết ở đâu.

### 1.3. Vì sao thiết kế như vậy — trade-off

**Vì sao điều kiện xét trên bean definition, không phải bean thật?** Vì lúc quyết định "có đăng ký bean này không", chưa bean nào được tạo. Tạo bean để kiểm tra sẽ kéo theo khởi tạo dây chuyền (kết nối DB, mở pool) chỉ để rồi vứt đi. Cái giá: Spring phải **đoán kiểu** của bean từ definition. Với `@Bean`, kiểu được đoán từ **kiểu trả về khai báo của method**. Nếu bạn viết `@Bean Object myDataSource()` hoặc trả về một interface quá chung, `@ConditionalOnMissingBean(DataSource.class)` không nhận ra và Boot tạo thêm pool. Quy tắc: kiểu trả về của `@Bean` khai báo **cụ thể nhất có thể**.

**Vì sao dùng `DeferredImportSelector` thay vì bắt người dùng đặt `@Order`?** Vì người dùng không phải nghĩ gì cả: mọi auto-config luôn chạy sau, bất kể cấu hình của người dùng nằm ở đâu. Cái giá: trong **cấu hình của chính ứng dụng** không có đảm bảo thứ tự tương tự, nên `@ConditionalOnMissingBean` đặt trong app config là không đáng tin (xem 1.4, đã chạy thử).

**Vì sao lọc bằng file metadata?** Với hơn 150 ứng viên, nạp từng class để đọc annotation sẽ tốn thời gian khởi động, và tốn cả **metaspace** (vùng nhớ JVM dùng để chứa thông tin class đã nạp) cho những class rồi sẽ bị loại. Đọc một file properties sinh sẵn rẻ hơn nhiều. Cái giá là metadata phải được sinh lúc build, bằng annotation processor `spring-boot-autoconfigure-processor`. Nếu thiếu file này, kết quả vẫn đúng, chỉ là khởi động chậm hơn.

**Vì sao Boot 2.7/3.0 chuyển từ `spring.factories` sang `AutoConfiguration.imports`?** `spring.factories` là một file key-value dùng chung cho nhiều mục đích: đăng ký listener, initializer, failure analyzer, và cả auto-config. Danh sách auto-config trong đó là một dòng rất dài nối bằng dấu `\`, rất dễ hỏng khi sửa tay. File `.imports` thì chỉ làm một việc, mỗi dòng một class, dễ đọc và dễ xử lý khi build ứng dụng native (AOT). Boot 2.7 đọc cả hai nơi; **Boot 3.0 bỏ hẳn** việc đọc auto-config từ `spring.factories`.

Lưu ý `spring.factories` không biến mất. Nó vẫn là nơi đăng ký `ApplicationListener`, `ApplicationContextInitializer`, `EnvironmentPostProcessor`, `FailureAnalyzer`, tức những thứ cần chạy trước khi có context (mục 4 giải thích vì sao).

> ⚠️ Phụ thuộc phiên bản: Boot 2.6 trở về trước chỉ đọc `spring.factories`; Boot 2.7 đọc cả hai; Boot 3.x **chỉ** đọc `AutoConfiguration.imports`. Thư viện nội bộ phải phát hành bản mới khi service nâng lên Boot 3.

**Phương án thay thế: không dùng auto-config.** Bạn có thể `@SpringBootApplication(exclude = ...)` từng cái hoặc dùng `@ImportAutoConfiguration` chọn đích danh (test slice như `@WebMvcTest` làm đúng như vậy). Đổi lại bạn tự chịu trách nhiệm cấu hình. Hợp lý khi một auto-config gây hại (ví dụ thư viện kéo theo `DataSource` mà service không có DB).

### 1.4. Khi chạy thật (production): lỗi hay gặp, triệu chứng, cách phát hiện, cách sửa

**Sự cố 1: "bean mặc định" viết trong app config tự nhiên thành hai bean.** Team viết một fallback trong chính ứng dụng, mong "chỉ dùng khi không ai khai báo `FeePolicy`":

```java
@Configuration
class AFallbackConfig {
    @Bean
    @ConditionalOnMissingBean(FeePolicy.class)
    FeePolicy defaultFee() { return new FeePolicy() {}; }
}

@Configuration
class BCustomConfig {
    @Bean
    FeePolicy vipFee() { return new FeePolicy() {}; }
}
```

Tôi chạy thử trên Boot 3.5.16 và in ra các bean kiểu `FeePolicy`: kết quả là `[FEE] [defaultFee, vipFee]`, tức **hai bean**. Sau đó tôi chỉ đổi tên class fallback thành `ZFallbackConfig`, không sửa một dòng logic nào, và kết quả thành `[FEE] [vipFee]`.

Lý do nằm ở bước 5 phía trên. Các class cấu hình của **chính ứng dụng** được xử lý theo thứ tự component scan tìm thấy, mà trên thực tế là thứ tự tên file trong package. `AFallbackConfig` đứng trước theo bảng chữ cái, nên lúc điều kiện của nó được hỏi, registry chưa có `vipFee`, và điều kiện "chưa có `FeePolicy`" trả lời đúng. Auto-config được Boot xếp ra sau tất cả; class trong app thì không ai xếp hộ.

- **Triệu chứng:** sau một lần refactor đổi tên hay chuyển package, ứng dụng không khởi động với `NoUniqueBeanDefinitionException: expected single matching bean but found 2: defaultFee,vipFee`, hoặc tệ hơn là chạy với bean sai mà không lỗi (nếu có `@Primary` ở đâu đó).
- **Cách sửa:** trong app config, chọn bean bằng điều kiện không phụ thuộc thứ tự: `@ConditionalOnProperty`, `@Profile`, hoặc inject `ObjectProvider<FeePolicy>` và `getIfAvailable(DefaultFee::new)`. Nếu thật sự cần "lùi lại", đưa fallback vào một auto-config nội bộ (đăng ký qua `.imports`) để nó được xử lý sau.

**Sự cố 2: nâng Boot 3, một tính năng của thư viện nội bộ biến mất, không có lỗi nào.** Thư viện cũ đăng ký auto-config trong `META-INF/spring.factories` với key `org.springframework.boot.autoconfigure.EnableAutoConfiguration`. Boot 3 không đọc key này nữa.

- **Triệu chứng:** hoặc `NoSuchBeanDefinitionException` ở chỗ inject bean của thư viện, hoặc tệ hơn, tính năng tùy chọn (audit, metrics) lặng lẽ tắt.
- **Phát hiện:** chạy `--debug`. Một auto-config bị loại bởi điều kiện sẽ nằm trong *Negative matches* kèm lý do; còn auto-config **không có tên ở bất kỳ mục nào** (cả positive lẫn negative) nghĩa là nó **chưa bao giờ được đọc**: dấu hiệu của đăng ký sai chỗ.
- **Sửa:** chuyển sang file `META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports` và đánh dấu class bằng `@AutoConfiguration`.

**Sự cố 3: package của thư viện trùng với package gốc của service.** Công ty đặt mọi thứ dưới `com.acme`, nên `@SpringBootApplication` ở `com.acme.OrderApplication` quét luôn cả `com.acme.audit.autoconfigure` của thư viện. Ở bước 0 ta đã thấy `@ComponentScan` có một filter loại class auto-config khỏi scan. Nhưng filter này chỉ nhận ra class **ngoài** có `@AutoConfiguration`; class `@Configuration` **lồng bên trong** thì lọt qua.

Tôi chạy thử: một class `@AutoConfiguration` (không có trong `.imports`) chứa `static class Inner` có `@Configuration`, đặt trong package được quét. Kết quả in ra `[OUTER] false [INNER] true`. Nghĩa là bean của class ngoài không được tạo, nhưng bean của class lồng **lại được tạo** như component thường. Nó bỏ qua toàn bộ điều kiện của class ngoài và bị xử lý cùng lúc với cấu hình của bạn, nên mất luôn đảm bảo thứ tự.

- **Triệu chứng:** bean của thư viện xuất hiện dù đã tắt bằng property, hoặc trùng bean.
- **Sửa:** package của auto-config không nằm dưới package gốc của bất kỳ service nào (ví dụ `com.acme.platform.audit.autoconfigure` trong khi service ở `com.acme.order`), hoặc service thu hẹp phạm vi scan. Ví dụ trong repo này cố ý đặt `com.tutorial.springboot.audit` ngoài `com.tutorial.springboot.app` vì lý do đó.

### 1.5. Chuỗi follow-up interviewer hay hỏi tiếp

**Hỏi: `DeferredImportSelector` khác `ImportSelector` thường ở điểm nào?**
Đáp: Khác nhau ở thời điểm được gọi. `ImportSelector` thường được gọi **ngay** khi parser gặp `@Import`, nên các class nó trả về được xử lý xen giữa cấu hình của người dùng. `DeferredImportSelector` thì được gọi **sau khi mọi class `@Configuration` đã đọc xong**, ở bước xử lý danh sách chờ (bước 2, 1.2). Ngoài ra nó có khái niệm nhóm (`Group`): kết quả của nhiều selector được gom vào một nhóm rồi sắp thứ tự chung. Auto-config dùng chính cơ chế này để áp before/after trên toàn bộ danh sách auto-config (nói thêm được tên nhóm `AutoConfigurationGroup` thì là điểm cộng).

**Hỏi: `@ConditionalOnMissingBean` không ghi kiểu thì so với cái gì?**
Đáp: Khi đặt trên method `@Bean` mà không ghi gì, nó lấy **kiểu trả về của chính method đó**. Ví dụ `@Bean @ConditionalOnMissingBean public AuditClient auditClient(...)` nghĩa là "chỉ tạo nếu chưa có bean nào kiểu `AuditClient`". Ngoài kiểu, bạn còn lọc được theo `name`, theo `annotation`, và chọn phạm vi tìm bằng `search`: `SearchStrategy.ALL` tìm cả context cha, `CURRENT` chỉ tìm trong context hiện tại. Report luôn in rõ hai thông tin này, dạng `types: ...; SearchStrategy: all`.

**Hỏi: Làm sao một auto-config chạy sau auto-config khác?**
Đáp: Dùng `@AutoConfiguration(after = DataSourceAutoConfiguration.class)` hoặc `before = ...`; nếu chỉ cần thứ tự thô thì có `@AutoConfigureOrder`. Bạn cần nó khi điều kiện của mình phụ thuộc vào bean definition do auto-config kia đăng ký, ví dụ `@ConditionalOnBean(DataSource.class)`. Có hai lưu ý. Thứ nhất, `@Order` **không** có tác dụng với auto-config. Thứ hai, before/after chỉ có nghĩa giữa các auto-config với nhau; không có cách nào đặt một auto-config "trước cấu hình người dùng".

**Hỏi: Muốn chỉnh `ObjectMapper` của Boot thì có nên tự khai báo `@Bean ObjectMapper`?**
Đáp: Không nên, nếu bạn chỉ muốn chỉnh vài tùy chọn. Bean của bạn làm `JacksonAutoConfiguration` lùi lại **hoàn toàn**, và bạn mất theo mọi thứ nó đã làm: module `JavaTimeModule` cho kiểu ngày giờ, các property `spring.jackson.*`, các cấu hình mặc định khác. Boot cung cấp **customizer** cho đúng nhu cầu này: một bean nhỏ nhận object Boot đã dựng và chỉnh thêm vài chỗ. Ví dụ `Jackson2ObjectMapperBuilderCustomizer`, `WebServerFactoryCustomizer`, `RestClientCustomizer`; còn Hikari thì chỉnh qua property `spring.datasource.hikari.*`. Quy tắc dễ nhớ: muốn **thay thế** thì khai báo bean; muốn **tinh chỉnh** thì dùng customizer hoặc property.

**Hỏi: Tắt một auto-config bằng những cách nào, khác nhau ra sao?**
Đáp: Có bốn cách, khác nhau ở chỗ bạn sửa code hay sửa cấu hình:

1. `@SpringBootApplication(exclude = X.class)` (hoặc `excludeName` nếu class không có trên classpath lúc compile). Cách này sửa code, áp dụng cho mọi môi trường.
2. Property `spring.autoconfigure.exclude`. Tiện để tắt riêng cho một môi trường mà không phải build lại.
3. Nếu auto-config có `@ConditionalOnProperty` thì đặt property đó thành giá trị tắt.
4. Tự khai báo bean của bạn để auto-config lùi lại (chỉ thay đúng bean đó).

Với hai cách đầu, nếu bạn exclude một class không phải auto-config, Boot ném `IllegalStateException` ngay lúc khởi động để bắt lỗi gõ nhầm tên.

**Hỏi: Có bao nhiêu auto-config, và chúng có làm khởi động chậm không?**
Đáp: Jar `spring-boot-autoconfigure` 3.5.16 liệt kê 156 class, actuator thêm nhiều nữa. Trong app ví dụ (web + actuator + jdbc), report ghi nhận **492** chỗ có điều kiện (tính cả class, class lồng và method `@Bean`), trong đó 193 khớp đầy đủ. Phần lớn bị loại ngay ở bước lọc bằng metadata, nên rất rẻ. Thứ làm khởi động chậm thường là việc **bên trong** bean, như Hibernate dựng metamodel, Flyway chạy migration, hay kết nối dịch vụ ngoài, chứ không phải bản thân việc đánh giá điều kiện.

**Hỏi: Điều kiện `@ConditionalOnClass(KafkaTemplate.class)` viết bằng class literal, nếu class đó không có trên classpath thì sao không nổ `NoClassDefFoundError`?**
Đáp: Vì Spring đọc annotation của class cấu hình bằng **ASM**, một thư viện đọc file bytecode như đọc dữ liệu thô, không nạp class vào JVM. Trong bytecode, tham chiếu `KafkaTemplate.class` trong annotation chỉ là một chuỗi tên, nên đọc nó không cần class đó tồn tại. Vậy ở cấp class thì an toàn. Nhưng nếu một method `@Bean` có **kiểu tham số hoặc kiểu trả về** là class có thể vắng mặt, thì lúc Spring dùng reflection để xem method đó, JVM phải nạp kiểu ấy và sẽ nổ. Đó là lý do auto-config của Boot hay đặt phần phụ thuộc tùy chọn vào một **class `@Configuration` lồng** có `@ConditionalOnClass` riêng: class lồng bị loại thì method bên trong không bao giờ bị đụng tới.

### 1.6. Trả lời mẫu

- **Bản 30 giây.** "`@EnableAutoConfiguration` import một selector loại `DeferredImportSelector`, nên nó chỉ chạy sau khi Spring đã parse xong toàn bộ cấu hình của tôi. Nó đọc danh sách class từ các file `AutoConfiguration.imports` trên classpath, loại exclude, lọc nhanh bằng metadata, sắp theo before/after, rồi đăng ký từng class như một `@Configuration` có điều kiện. Vì bean definition của tôi đã nằm sẵn trong registry, `@ConditionalOnMissingBean` của auto-config thấy nó và lùi lại."

- **Bản 2 phút.** "Mọi thứ xảy ra trong `refresh()`, ở bước `BeanFactoryPostProcessor`, khi chưa có bean nào được tạo mà chỉ có bean definition. Spring bắt đầu từ class main: component scan, xử lý các class `@Configuration` của tôi. Khi gặp `@Import` trỏ tới selector của auto-config, vì đây là `DeferredImportSelector` nên nó chỉ ghi nhớ; đọc xong toàn bộ cấu hình của tôi mới gọi. Selector đọc file `META-INF/spring/...AutoConfiguration.imports` của mọi jar (Boot 3.5 có khoảng 156 class trong jar autoconfigure), loại exclude, dùng một file metadata sinh lúc build để loại những class thiếu dependency mà không cần nạp class, rồi sắp theo `@AutoConfiguration(after/before)`. Sau đó bean definition được đăng ký theo thứ tự: của tôi trước, auto-config sau, và điều kiện bean được đánh giá ở pha đăng ký bean bằng cách tra registry. Ví dụ tôi tự khai báo `DataSource` thì phần auto-config tạo pool bị bỏ, `--debug` in rõ 'found beans of type DataSource myDataSource'. Cái giá là điều kiện xét trên definition nên kiểu trả về của `@Bean` phải cụ thể, và `@ConditionalOnMissingBean` trong cấu hình của chính app thì phụ thuộc thứ tự quét, tôi từng thấy nó tạo hai bean chỉ vì đổi tên class. Khi nâng Boot 3 cũng phải chuyển auto-config nội bộ từ `spring.factories` sang file `.imports`, nếu không nó im lặng biến mất."

▶ Chạy thử: `mvn -q -f 05-spring-boot/examples/pom.xml test -Dtest=AuditAutoConfigurationTest` — kịch bản tạo bean, lùi lại khi người dùng tự khai báo, tắt bằng property, thiếu class (`FilteredClassLoader`); thử xóa `@ConditionalOnMissingBean` trong [`AuditAutoConfiguration`](../05-spring-boot/examples/src/main/java/com/tutorial/springboot/audit/AuditAutoConfiguration.java) để thấy test "lùi lại" fail.
📖 Bản full: [Phần 2: @SpringBootApplication](../05-spring-boot/01-spring-boot-auto-config.md#phần-2-springbootapplication), [Phần 3: Auto-configuration hoạt động thế nào](../05-spring-boot/01-spring-boot-auto-config.md#phần-3-auto-configuration-hoạt-động-thế-nào)

---

## 2. Các @Conditional và cách đọc condition evaluation report

**Interviewer muốn kiểm tra gì.** Câu hỏi thường ở dạng tình huống: *"Bean X không được tạo (hoặc tự nhiên xuất hiện), bạn điều tra thế nào?"*, *"Thêm một dependency xong, mọi endpoint bắt đăng nhập, vì sao?"*. Người hỏi muốn nghe ba thứ. Một là bạn biết **công cụ**: cờ `--debug` và endpoint `/actuator/conditions`. Hai là bạn biết **đọc** báo cáo mà công cụ đó in ra, phân biệt điều kiện đặt trên class với điều kiện đặt trên method, hiểu dòng "Ancestor did not match". Ba là bạn nắm chính xác ngữ nghĩa từng điều kiện, nhất là `@ConditionalOnProperty` với tham số `matchIfMissing`, chỗ rất nhiều người hiểu sai.

### 2.1. Bài toán cụ thể

Team platform phát hành thư viện audit. Một service báo "không thấy audit log nào trên staging". Code không đổi, chỉ có file cấu hình staging. Bạn cần chỉ ra **auto-config audit có chạy không, nếu không thì điều kiện nào sai**, trong vòng năm phút, không đọc code thư viện.

### 2.2. Bên trong hoạt động thế nào — đi từng bước

Để điều tra nhanh như vậy, bạn cần một thứ: bản báo cáo mà Boot ghi lại cho từng quyết định auto-config, gọi là **condition evaluation report**. Phần này giải thích report đến từ đâu, cách đọc nó, rồi ngữ nghĩa chính xác của từng loại điều kiện.

**Cần nhớ:** `--debug` và `/actuator/conditions` (hai cách xem report), `/actuator/env/{key}` (tìm nguồn của property), `@ConditionalOnClass`, `@ConditionalOnProperty` cùng tham số `matchIfMissing`, và `FailureAnalyzer` (báo cáo khi khởi động hỏng).

**Trước hết, có những loại `@Conditional` nào?** Gốc của mọi thứ là annotation `@Conditional(XxxCondition.class)` của Spring Framework: bạn trỏ nó tới một class trả lời "đúng/sai", và Spring chỉ đăng ký class cấu hình hoặc method `@Bean` khi câu trả lời là đúng. Spring Framework chỉ có một ứng dụng sẵn của cơ chế này là `@Profile` (thật ra `@Profile` chính là một `@Conditional` bên dưới). Boot dựng thêm cả một họ annotation `@ConditionalOnXxx` viết sẵn cho các câu hỏi hay gặp. Khi interviewer hỏi "kể các loại conditional", hãy kể theo **sáu nhóm**, mỗi nhóm trả lời một câu hỏi khác nhau:

1. **Theo classpath: "thư viện có mặt không?"** `@ConditionalOnClass` / `@ConditionalOnMissingClass`. Đây là cơ chế đứng sau câu "thêm jar là có tính năng".
   ```java
   @AutoConfiguration
   @ConditionalOnClass(KafkaTemplate.class)          // không có spring-kafka trên classpath -> bỏ cả class
   class KafkaAutoConfiguration { ... }
   ```
2. **Theo bean: "đã có ai khai báo bean này chưa?"** `@ConditionalOnBean` / `@ConditionalOnMissingBean` / `@ConditionalOnSingleCandidate`. Dùng để người dùng ghi đè bean mặc định.
   ```java
   @Bean
   @ConditionalOnMissingBean                         // service tự khai báo ObjectMapper -> bean này lùi lại
   ObjectMapper jacksonObjectMapper(...) { ... }
   ```
3. **Theo property: "cấu hình có bật tính năng không?"** `@ConditionalOnProperty` (và `@ConditionalOnBooleanProperty` từ Boot 3.5). Dùng làm công tắc bật/tắt.
   ```java
   @ConditionalOnProperty(prefix = "tutorial.audit", name = "enabled", havingValue = "true", matchIfMissing = true)
   ```
4. **Theo loại ứng dụng: "đây có phải web app không?"** `@ConditionalOnWebApplication(type = SERVLET | REACTIVE)` / `@ConditionalOnNotWebApplication`.
   ```java
   @ConditionalOnWebApplication(type = Type.SERVLET) // chỉ cấu hình DispatcherServlet khi là ứng dụng Servlet
   ```
5. **Theo môi trường chạy: "đang chạy ở đâu, trên Java nào?"** `@ConditionalOnCloudPlatform(KUBERNETES)`, `@ConditionalOnJava(JavaVersion.SEVENTEEN)`, `@ConditionalOnThreading(Threading.VIRTUAL)`, `@ConditionalOnResource(resources = "classpath:banner.txt")`.
6. **Tự do: "điều kiện không có sẵn annotation nào"**. `@ConditionalOnExpression("${a} and ${b}")` (biểu thức SpEL), hoặc tự viết class điều kiện và gắn bằng `@Conditional(MyCondition.class)` (follow-up ở 2.5 hướng dẫn cách viết).

Bốn nhóm đầu là thứ bạn gặp hằng ngày và phải giải thích được ngữ nghĩa chính xác (phần "Ngữ nghĩa chính xác" bên dưới đi sâu từng cái). Hai nhóm cuối chỉ cần kể được tên và ví dụ.

> 💡 Liên hệ .NET: ASP.NET Core không có cơ chế "đăng ký có điều kiện" khai báo bằng attribute như vậy; bạn viết `if (builder.Environment.IsDevelopment()) ...` hoặc `TryAdd...` bằng code. Boot đưa các câu `if` đó vào annotation, nhờ vậy mới in được report giải thích từng quyết định.

**Report được tạo ra thế nào?** Mỗi điều kiện của Boot sau khi đánh giá xong đều ghi kết quả vào một object report chung của context. Kết quả gồm hai phần: đúng hay sai, và một câu giải thích bằng chữ. Selector ở mục 1 cũng ghi vào đó các class bị exclude và bị lọc thô. Có hai cách để xem report này:

- Bật `debug=true` (hoặc chạy với `--debug`): Boot in toàn bộ report ra log khi khởi động. Nếu ứng dụng khởi động **thất bại** mà bạn chưa bật debug, Boot chỉ in một dòng nhắc: "To display the condition evaluation report re-run your application with 'debug' enabled."
- Gọi `/actuator/conditions` lúc ứng dụng đang chạy: trả về đúng dữ liệu đó dưới dạng JSON.

> 📎 **Để tra mã nguồn (không cần thuộc):** lớp cha chung của điều kiện Boot là `SpringBootCondition`; object report là `ConditionEvaluationReport`; mỗi kết quả là một `ConditionOutcome`. Tên trong ngoặc cuối mỗi dòng report (`OnClassCondition`, `OnBeanCondition`, `OnPropertyCondition`) là class cài đặt của từng annotation.

**Đọc một report thật.** Tôi chạy app ví dụ với `--debug --tutorial.audit.enabled=false` (Boot 3.5.16), tức là cố ý tắt thư viện audit. Report có bốn mục, trích ra như sau:

```
============================
CONDITIONS EVALUATION REPORT
============================

Positive matches:
-----------------
   DataSourceAutoConfiguration matched:
      - @ConditionalOnClass found required classes 'javax.sql.DataSource', 'org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType' (OnClassCondition)
      - @ConditionalOnMissingBean (types: io.r2dbc.spi.ConnectionFactory; SearchStrategy: all) did not find any beans (OnBeanCondition)

   DataSourceConfiguration.Hikari matched:
      - @ConditionalOnClass found required class 'com.zaxxer.hikari.HikariDataSource' (OnClassCondition)
      - @ConditionalOnProperty (spring.datasource.type=com.zaxxer.hikari.HikariDataSource) matched (OnPropertyCondition)
      - @ConditionalOnMissingBean (types: javax.sql.DataSource; SearchStrategy: all) did not find any beans (OnBeanCondition)

   ApplicationAvailabilityAutoConfiguration#applicationAvailability matched:
      - @ConditionalOnMissingBean (types: org.springframework.boot.availability.ApplicationAvailability; SearchStrategy: all) did not find any beans (OnBeanCondition)

Negative matches:
-----------------
   com.tutorial.springboot.audit.AuditAutoConfiguration:
      Did not match:
         - @ConditionalOnProperty (tutorial.audit.enabled=true) found different value in property 'enabled' (OnPropertyCondition)
      Matched:
         - @ConditionalOnClass found required class 'com.tutorial.springboot.audit.AuditClient' (OnClassCondition)

   AuditAutoConfiguration.AuthenticationAuditConfiguration:
      Did not match:
         - @ConditionalOnClass did not find required class 'org.springframework.security.authentication.event.AbstractAuthenticationEvent' (OnClassCondition)
         - Ancestor org.springframework.boot.actuate.autoconfigure.audit.AuditAutoConfiguration did not match (ConditionEvaluationReport.AncestorsMatchedCondition)

Exclusions:
-----------
    None

Unconditional classes:
----------------------
    org.springframework.boot.autoconfigure.context.ConfigurationPropertiesAutoConfiguration
    ...
```

Hãy đọc theo từng khối. Ở *Positive matches*, `DataSourceAutoConfiguration` được áp dụng vì có class `DataSource` trên classpath và chưa có ai khai báo `ConnectionFactory` của R2DBC. Ở *Negative matches*, `AuditAutoConfiguration` bị loại: điều kiện về class thì đúng (có `AuditClient`), nhưng điều kiện property thì sai vì ta đã đặt `enabled=false`. Mục tiếp theo, `AuditAutoConfiguration.AuthenticationAuditConfiguration`, là một class lồng thuộc auto-config audit **của Actuator** (để ý package `org.springframework.boot.actuate...` trong dòng Ancestor, không phải thư viện audit của ta). Nó bị loại vì hai lý do: thiếu class Spring Security, và dòng "Ancestor ... did not match" cho biết class bao ngoài của nó cũng đã bị loại.

Bảng dưới tóm tắt cách đọc các mẫu dòng bạn sẽ gặp:

| Bạn thấy | Nghĩa là |
|---|---|
| `Tên matched:` trong *Positive matches* | Mọi điều kiện của class (hoặc method) đều đúng; bean definition đã được đăng ký. |
| `Tên#method matched` | Đây là điều kiện ở **cấp method `@Bean`** (`#applicationAvailability`), không phải cả class. |
| `Ngoài.Trong` (`DataSourceConfiguration.Hikari`) | Class `@Configuration` lồng. Class lồng chỉ có hiệu lực nếu class ngoài cũng khớp. |
| *Negative* có cả `Did not match` và `Matched` | Chỉ cần **một** điều kiện sai là bị loại; mục `Matched` cho biết các điều kiện còn lại vẫn đúng, giúp bạn biết chỉ cần sửa điều kiện nào. |
| `Ancestor ... did not match` | Class này bị loại vì **class bao ngoài** đã bị loại; đừng mất công sửa điều kiện của chính nó. |
| `found different value in property 'enabled'` | Property có giá trị nhưng khác `havingValue`. Khác với `did not find property` (property không tồn tại và `matchIfMissing=false`). |
| `(types: ...; SearchStrategy: all)` | Điều kiện bean tìm theo kiểu nào, có tìm cả context cha không. |
| *Exclusions* | Bị loại bằng `exclude` / `spring.autoconfigure.exclude`. |
| *Unconditional classes* | Auto-config không có điều kiện cấp class, luôn được áp dụng. |
| Không có tên ở đâu cả | Auto-config **chưa bao giờ được đọc**: sai file `.imports`, còn dùng `spring.factories`, hoặc jar không có trên classpath. |

Quay lại bài toán 2.1. Report của staging có dòng `found different value in property 'enabled'`, nghĩa là có ai đó đã đặt `tutorial.audit.enabled` thành một giá trị khác `true`. Bước tiếp theo là tìm **nguồn nào** đặt nó. Endpoint `GET /actuator/env/tutorial.audit.enabled` trả về mọi nguồn cấu hình có chứa key đó, ví dụ nguồn `systemEnvironment` đến từ biến `TUTORIAL_AUDIT_ENABLED=false` trong manifest Kubernetes. Chỉ hai lệnh, không cần đọc một dòng code thư viện nào.

**Ngữ nghĩa chính xác của các điều kiện hay dùng.** Đọc được report rồi, bạn còn cần biết chính xác mỗi điều kiện kiểm tra cái gì, vì nhiều lỗi đến từ hiểu sai nửa vời:

- **`@ConditionalOnClass` / `@ConditionalOnMissingClass`**: đúng khi class có (hoặc không có) trên classpath. Đây là cơ chế đứng sau câu "thêm jar là có tính năng".
- **`@ConditionalOnBean` / `@ConditionalOnMissingBean`**: đúng khi đã có (hoặc chưa có) **bean definition** khớp, **tại đúng thời điểm đánh giá**. Như mục 1 đã phân tích, chỉ trong auto-config thời điểm đó mới được đảm bảo là "sau cấu hình người dùng", nên chỉ ở đó điều kiện này mới đáng tin.
- **`@ConditionalOnSingleCandidate(X.class)`**: đúng khi có đúng một bean kiểu X, hoặc có nhiều nhưng một cái được đánh dấu `@Primary`. Auto-config dùng nó khi cần inject X mà không bị mơ hồ, như `JdbcTemplate` cần biết dùng `DataSource` nào.
- **`@ConditionalOnProperty(prefix, name, havingValue, matchIfMissing)`**: đây là điều kiện dễ hiểu sai nhất, nên tách từng trường hợp:
  - Nếu **không** ghi `havingValue`: điều kiện đúng khi property tồn tại và giá trị **khác `false`**.
  - Nếu ghi `havingValue = "true"`: giá trị phải bằng đúng chuỗi đó (không phân biệt hoa thường).
  - Nếu property không được đặt: điều kiện sai, trừ khi có `matchIfMissing = true`.

  Boot 3.5 thêm **`@ConditionalOnBooleanProperty`** viết gọn hơn cho cờ boolean (report đầy đủ của app ví dụ có dòng `@ConditionalOnBooleanProperty (spring.aop.auto=true) matched`).
- **`@ConditionalOnWebApplication(type = SERVLET)`** / `@ConditionalOnNotWebApplication`: dựa vào loại ứng dụng mà `SpringApplication` đã đoán từ classpath (mục 4, bước 0).
- Còn một số điều kiện ít gặp hơn: **`@ConditionalOnExpression`** (biểu thức SpEL), **`@ConditionalOnResource`** (có file tài nguyên), **`@ConditionalOnJava`** (phiên bản Java), **`@ConditionalOnCloudPlatform`** (ví dụ đang chạy trên `KUBERNETES`), **`@ConditionalOnThreading(Threading.VIRTUAL)`** (đang bật virtual thread, Boot 3.2+).

**Khi ứng dụng không khởi động được thì đọc gì?** Report điều kiện giải thích vì sao bean có hay không có. Còn khi khởi động hỏng hẳn, Boot có một cơ chế khác là **`FailureAnalyzer`**: nó nhận exception, nhận ra các lỗi quen thuộc và in một báo cáo ngắn dễ đọc thay vì một stack trace dài. Ví dụ thật khi chạy app với `--oms.max-order-qty=0` (giá trị vi phạm ràng buộc `@Min(1)`):

```
***************************
APPLICATION FAILED TO START
***************************

Description:

Binding to target com.tutorial.springboot.app.config.OmsProperties failed:

    Property: oms.maxOrderQty
    Value: "0"
    Origin: "oms.max-order-qty" from property source "commandLineArgs"
    Reason: must be greater than or equal to 1

Action:

Update your application's configuration
```

Báo cáo nói rõ bốn điều: property nào (`oms.maxOrderQty`), giá trị gì (`"0"`), vi phạm ràng buộc nào (phải lớn hơn hoặc bằng 1), và quan trọng nhất là dòng `Origin`: giá trị sai **đến từ nguồn nào**, ở đây là tham số dòng lệnh. Khi cùng một property có thể được đặt ở năm, sáu nơi (mục 5), dòng này tiết kiệm cho bạn rất nhiều thời gian. Đó là kỹ năng đọc log mà interviewer muốn thấy.

### 2.3. Vì sao thiết kế như vậy — trade-off

**Vì sao mỗi điều kiện tự sinh câu giải thích?** Mỗi điều kiện không chỉ trả về đúng/sai mà trả về một kết quả kèm câu giải thích. Lý do: auto-config là "phép màu", và phép màu không debug được thì không ai dám dùng trên production. Boot chấp nhận tốn thêm một chút bộ nhớ để giữ report trong context, đổi lại mọi quyết định đều truy vết được. So với .NET, nơi `TryAdd` không để lại dấu vết gì, đây là điểm mạnh thật sự của Boot.

**Vì sao `@ConditionalOnProperty` mặc định không coi "property vắng mặt" là đúng?** Vì nguyên tắc an toàn mặc định: tính năng chỉ bật khi được yêu cầu rõ ràng. Thư viện nào muốn "mặc định bật" phải nói rõ bằng `matchIfMissing = true`. Cái giá là người dùng phải đọc tài liệu mới biết mặc định là bật hay tắt; khi không chắc, `/actuator/conditions` trả lời được.

**Vì sao điều kiện bean chỉ nên dùng trong auto-config?** Như đã phân tích ở mục 1, chỉ auto-config được đảm bảo xử lý sau cấu hình người dùng. Trong cấu hình của chính ứng dụng, hãy dùng `@Profile` hoặc `@ConditionalOnProperty`. Hai điều kiện này chỉ đọc Environment (tập hợp mọi nguồn cấu hình), mà Environment đã hoàn chỉnh từ trước khi Spring bắt đầu parse class cấu hình, nên kết quả không phụ thuộc thứ tự.

### 2.4. Khi chạy thật (production): lỗi hay gặp, triệu chứng, cách phát hiện, cách sửa

**Sự cố 1: thêm thư viện, mọi endpoint đòi đăng nhập.** Một dependency mới, ví dụ một SDK nội bộ, kéo theo `spring-security-core` và `spring-security-web` một cách gián tiếp (bạn không khai báo, nhưng SDK phụ thuộc vào chúng). Lúc này `SecurityAutoConfiguration` và `UserDetailsServiceAutoConfiguration` thấy class Security trên classpath nên điều kiện `@ConditionalOnClass` thành đúng. Boot liền dựng một chuỗi filter bảo mật mặc định, yêu cầu xác thực cho mọi request, và tạo sẵn user tên `user` với mật khẩu sinh ngẫu nhiên.

- **Triệu chứng:** mọi API trả **401**, và log khởi động có dòng `Using generated security password: 3f2a...`.
- **Chẩn đoán:** chạy `mvn dependency:tree -Dincludes=org.springframework.security` để thấy dependency nào kéo Security vào. Chạy `--debug` sẽ thấy các auto-config security mới xuất hiện ở *Positive matches*.
- **Sửa:** nếu service không cần security, loại dependency gián tiếp đó bằng `<exclusions>`. Nếu cần, tự khai báo bean `SecurityFilterChain` của bạn, và auto-config sẽ lùi lại.

**Sự cố 2: "property tôi đặt rồi mà điều kiện vẫn sai".** Hai nguyên nhân hay gặp: biến môi trường gõ sai dạng, ví dụ `TUTORIAL_AUDIT-ENABLED` (có dấu gạch ngang, mục 5 giải thích quy tắc đúng); hoặc property nằm trong file `application-stg.yml` nhưng profile thật đang chạy tên là `staging`, nên file đó không bao giờ được nạp. Cả hai trường hợp report đều nói `did not find property 'enabled'`. Cách chẩn đoán: gọi `/actuator/env/tutorial.audit.enabled`; nếu không có nguồn nào chứa key đó thì hoặc tên sai, hoặc file không được nạp. Rồi xem dòng log khởi động `The following 1 profile is active: "staging"` để biết profile thật.

**Sự cố 3: bật `debug=true` trên production.** Report rất dài (app ví dụ nhỏ cũng ra 1.700 dòng log), và cờ này còn bật DEBUG cho một số logger lõi. Trên production, hãy dùng `/actuator/conditions` thay thế, đặt trên port quản trị nội bộ để không lộ ra ngoài.

### 2.5. Chuỗi follow-up interviewer hay hỏi tiếp

**Hỏi: `--debug` và `logging.level.root=debug` khác nhau thế nào?**
Đáp: `--debug` (hoặc `debug=true`) chỉ bật DEBUG cho một nhóm logger lõi (web container, Hibernate, Boot) và **in condition evaluation report**; code của bạn vẫn log ở mức INFO. Còn `logging.level.root=debug` bật DEBUG cho mọi thứ, ồn hơn nhiều, nhưng lại không in report theo cách gọn như vậy.

**Hỏi: Viết một điều kiện tùy biến thế nào?**
Đáp: Bạn kế thừa `SpringBootCondition` và cài method `getMatchOutcome(...)`. Method này trả về `ConditionOutcome.match(...)` hoặc `noMatch(...)` kèm một câu giải thích; câu đó chính là dòng sẽ hiện trong report. Sau đó gắn điều kiện bằng `@Conditional(MyCondition.class)`, hoặc tạo một annotation riêng mang sẵn `@Conditional` đó cho dễ đọc. Nếu cần gộp nhiều điều kiện theo logic OR ("chỉ cần một cái đúng"), kế thừa `AnyNestedCondition`. Chính điều kiện chọn pool của `DataSourceAutoConfiguration` trong report đầy đủ là một `AnyNestedCondition`, và report in kết quả dạng "1 matched 1 did not".

**Hỏi: Điều kiện đặt trên class và trên method `@Bean` khác gì?**
Đáp: Điều kiện trên class mà sai thì **toàn bộ** method `@Bean` và class lồng bên trong bị bỏ; report ghi "Ancestor ... did not match" cho các class lồng. Điều kiện trên method chỉ ảnh hưởng đúng bean đó. Vì vậy auto-config thường chia như sau: `@ConditionalOnClass` đặt ở cấp class, vì nó rẻ và được lọc sớm bằng metadata; `@ConditionalOnMissingBean` đặt ở cấp method, để người dùng ghi đè được từng bean riêng lẻ.

**Hỏi: Ngoài conditions, Actuator còn endpoint nào giúp debug cấu hình?**
Đáp: Có bốn endpoint tôi hay dùng:

- `/actuator/beans`: mọi bean trong context và chúng phụ thuộc vào bean nào.
- `/actuator/configprops`: mọi class `@ConfigurationProperties` đã bind, kèm giá trị.
- `/actuator/env` và `/actuator/env/{key}`: các nguồn cấu hình, và với một key cụ thể thì nguồn nào đang thắng.
- `/actuator/startup`: thời gian của từng bước khởi động (cần bật `BufferingApplicationStartup`, xem mục 4).

Lưu ý từ Boot 3, `env` và `configprops` mặc định che giá trị thành `******` (cấu hình `show-values: never`), để không lộ mật khẩu.

**Hỏi: Trong test, làm sao kiểm tra điều kiện mà không dựng cả ứng dụng?**
Đáp: Có hai cách. Cách thứ nhất là `ApplicationContextRunner` (mục 3), dựng một context nhỏ cho từng kịch bản. Cách thứ hai, khi đã có `@SpringBootTest`, là lấy report bằng `ConditionEvaluationReport.get(context.getBeanFactory())` rồi assert một auto-config có khớp đầy đủ không. `AutoConfigReportTest` trong ví dụ làm đúng như vậy và in ra `OnClassCondition : @ConditionalOnClass found required class 'com.tutorial.springboot.audit.AuditClient'`.

### 2.6. Trả lời mẫu

- **Bản 30 giây.** "Các điều kiện chính là `@ConditionalOnClass` cho 'thêm jar là có tính năng', `@ConditionalOnMissingBean` để người dùng ghi đè, `@ConditionalOnProperty` để bật tắt bằng cấu hình. Mỗi điều kiện ghi kết quả kèm lý do vào condition evaluation report; tôi xem bằng `--debug` hoặc `/actuator/conditions`, rồi dùng `/actuator/env/{key}` để biết property đến từ nguồn nào."

- **Bản 2 phút.** "Khi một bean không được tạo, tôi chạy `--debug` và tìm tên auto-config. Positive matches là áp dụng, Negative matches là bị loại kèm điều kiện nào sai và điều kiện nào vẫn đúng; tên dạng `A.B` là class lồng, `A#b` là method `@Bean`, và 'Ancestor did not match' nghĩa là bị loại vì class bao ngoài. Nếu tên không xuất hiện ở đâu thì auto-config chưa từng được đọc, thường do còn đăng ký trong `spring.factories` sau khi lên Boot 3. Với điều kiện property, tôi phân biệt 'did not find property' với 'found different value', rồi hỏi `/actuator/env/{key}` để thấy nguồn nào thắng. Ví dụ hay gặp: thêm một SDK làm Spring Security lên classpath, mọi endpoint trả 401 và log in generated password; `mvn dependency:tree` chỉ ra ai kéo vào, report chỉ ra auto-config security mới khớp. Điều kiện bean tôi chỉ dùng trong auto-config, vì trong cấu hình của app thứ tự xử lý không được đảm bảo."

▶ Chạy thử: `mvn -q -f 05-spring-boot/examples/pom.xml test -Dtest=AutoConfigReportTest` (đọc report bằng code); `mvn -q -f 05-spring-boot/examples/pom.xml spring-boot:run -Dspring-boot.run.arguments="--debug --tutorial.audit.enabled=false"` rồi tìm `AuditAutoConfiguration` trong *Negative matches*.
📖 Bản full: [3.4. Các condition hay dùng](../05-spring-boot/01-spring-boot-auto-config.md#34-các-condition-hay-dùng), [3.5. Debug auto-configuration](../05-spring-boot/01-spring-boot-auto-config.md#35-debug-auto-configuration)

---

## 3. Viết custom starter

**Interviewer muốn kiểm tra gì.** Câu hỏi thường là *"Công ty có thư viện dùng chung cho 30 service, bạn đóng gói nó thế nào cho tiện?"*. Mục 1 và 2 nhìn auto-config từ phía người dùng; câu này kiểm tra bạn có hiểu nó **từ phía người viết** hay không: chia module thế nào, đặt điều kiện ở đâu, thiết kế property ra sao, và **test thế nào**. Ở mức senior, interviewer chờ nghe bạn nhắc tới `ApplicationContextRunner` để test, dependency `optional`, interface customizer, và quy ước đặt tên.

### 3.1. Bài toán cụ thể

Thư viện `audit-client` gửi audit event tới một service trung tâm. Hiện 30 microservice mỗi nơi tự viết một class `@Configuration` để tạo `AuditClient`, đọc endpoint, gắn metrics. Ba mươi bản copy, mỗi bản lệch một chút: chỗ quên timeout, chỗ hard-code endpoint của staging. Mục tiêu đặt ra có ba ý:

- Service chỉ cần **thêm một dependency** và đặt `acme.audit.endpoint`, giống cách Boot làm với `DataSource`.
- Service nào muốn tự cấu hình thì vẫn ghi đè được.
- Thiếu endpoint thì **fail ngay khi khởi động**, chứ không phải đợi tới lúc gửi audit đầu tiên trên production.

### 3.2. Bên trong hoạt động thế nào — đi từng bước

Một starter thực chất là một auto-config (như mục 1) do bạn tự viết, cộng với một gói dependency tiện lợi. Phần này đi qua cách tổ chức và năm bước để viết một starter cho bài toán trên.

**Cần nhớ:** `@AutoConfiguration` + file `.imports`, ba lớp điều kiện (`@ConditionalOnClass`, `@ConditionalOnProperty`, `@ConditionalOnMissingBean`), `ObjectProvider` cho dependency tùy chọn, interface customizer, và `ApplicationContextRunner` để test.

**Cấu trúc hai module.** Boot tự tổ chức các starter chính thức theo quy ước này, và bạn nên theo:

```
acme-audit-spring-boot-autoconfigure/   <- class @AutoConfiguration, record properties, file .imports
                                           (dependency tùy chọn như micrometer đánh <optional>true</optional>)
acme-audit-spring-boot-starter/         <- pom gần như rỗng: phụ thuộc autoconfigure + audit-client + thư viện bắt buộc
```

Module `autoconfigure` chứa toàn bộ logic. Module `starter` gần như không có code; nó chỉ tồn tại để service thêm **một** dependency là kéo về đủ bộ thư viện cần thiết. Mục 3.3 sẽ nói vì sao tách như vậy.

Về đặt tên, có hai quy ước. Tên starter của bên thứ ba **không** bắt đầu bằng `spring-boot-`, vì tiền tố `spring-boot-starter-*` dành riêng cho starter chính thức; thay vào đó đặt tên mình lên trước, như `acme-audit-spring-boot-starter`. Và property dùng namespace riêng (`acme.audit.*`), không chen vào `spring.*` hay `server.*` của Boot.

**Bước 1: khai báo properties có kiểu, có validation, có giá trị mặc định.** Thay vì đọc từng property rời rạc bằng `@Value`, ta gom chúng vào một record. Đoạn dưới giống `AuditProperties` trong ví dụ, chỉ đổi prefix:

```java
@ConfigurationProperties(prefix = "acme.audit")
@Validated
public record AuditProperties(
        @NotBlank String endpoint,              // thiếu -> fail khi khởi động
        @DefaultValue("5s") Duration timeout,   // "800ms", "5s" tự chuyển thành Duration
        @DefaultValue("true") boolean enabled) {}
```

Ba annotation trên các field làm ba việc khác nhau. `@NotBlank` (cùng với `@Validated` trên record) khiến Boot kiểm tra giá trị ngay lúc bind; thiếu endpoint là ứng dụng không khởi động được, đúng mục tiêu thứ ba. `@DefaultValue` cho giá trị mặc định khi service không đặt. Còn kiểu `Duration` cho phép viết `"800ms"` hay `"5s"` trong file cấu hình và Boot tự chuyển đổi. Mục 6 đi sâu hơn vào `@ConfigurationProperties`.

**Bước 2: viết class auto-config với ba lớp điều kiện.** Mỗi lớp điều kiện trả lời một câu hỏi: thư viện có mặt không, service có muốn tắt không, service có tự khai báo bean chưa.

```java
@AutoConfiguration                                   // = @Configuration(proxyBeanMethods = false) + ordering
@ConditionalOnClass(AuditClient.class)               // lớp 1: thư viện phải có trên classpath
@ConditionalOnProperty(prefix = "acme.audit", name = "enabled", havingValue = "true", matchIfMissing = true) // lớp 2: tắt được
@EnableConfigurationProperties(AuditProperties.class)
public class AuditAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean                        // lớp 3: service tự khai báo AuditClient thì lùi lại
    public AuditClient auditClient(AuditProperties props,
                                   ObjectProvider<MeterRegistry> registry,               // có Micrometer thì dùng, không có cũng không sao
                                   ObjectProvider<AuditClientCustomizer> customizers) {  // cho phép tinh chỉnh mà không phải thay hẳn
        AuditClient client = new AuditClient(props.endpoint(), props.timeout(), registry.getIfAvailable());
        customizers.orderedStream().forEach(c -> c.customize(client));
        return client;
    }
}
```

Đi qua các dòng quan trọng:

- `@AutoConfiguration` thay cho `@Configuration`. Nó tắt cơ chế proxy cho method `@Bean` (không cần ở đây, và tắt thì khởi động nhanh hơn), đồng thời cho phép khai báo `before`/`after`.
- Hai điều kiện ở cấp class quyết định **cả** auto-config có chạy không. `@ConditionalOnClass` bảo vệ trường hợp thư viện không có trên classpath. `@ConditionalOnProperty` với `matchIfMissing = true` nghĩa là mặc định bật, nhưng service đặt `acme.audit.enabled=false` là tắt được.
- `@ConditionalOnMissingBean` đặt ở **cấp method**, không ghi kiểu, nên nó so với kiểu trả về `AuditClient`. Service tự khai báo `AuditClient` thì bean này lùi lại.
- Hai tham số kiểu `ObjectProvider` là cách xin bean "nếu có". `registry.getIfAvailable()` trả về `MeterRegistry` khi service có Micrometer và trả `null` khi không có, thay vì làm context lỗi. `customizers.orderedStream()` lấy mọi bean `AuditClientCustomizer` mà service khai báo (có thể là không cái nào) và gọi lần lượt theo `@Order`.

**Bước 3: đăng ký auto-config với Boot.** Viết class xong thì Boot vẫn chưa biết tới nó. Bạn phải ghi tên class vào file `src/main/resources/META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports`, mỗi dòng một class. Đây chính là file mà selector đọc ở bước 3 mục 1:

```
com.acme.audit.autoconfigure.AuditAutoConfiguration
```

**Bước 4: sinh metadata để IDE gợi ý property.** Thêm `spring-boot-configuration-processor` làm annotation processor. Lúc build, nó đọc record properties và sinh file `META-INF/spring-configuration-metadata.json`. IDE đọc file này để gợi ý `acme.audit.*` kèm kiểu dữ liệu và giá trị mặc định khi người dùng gõ cấu hình. Một lưu ý từ README của ví dụ: từ JDK 23, `javac` không còn tự chạy các processor tìm thấy trên classpath, nên phải khai báo processor trong `annotationProcessorPaths` của Maven, hoặc dùng cờ `-proc:full`.

**Bước 5: test từng kịch bản bằng `ApplicationContextRunner`.** Đây là bước người ta hay bỏ qua nhất, và cũng là bước interviewer muốn nghe nhất. `ApplicationContextRunner` dựng một "mini context" trong vài mili giây, chỉ chứa auto-config bạn chỉ định, không cần `@SpringBootTest`. Mỗi lần `run` là một context mới, nên bạn dễ dàng tạo các kịch bản loại trừ nhau. Trích từ `AuditAutoConfigurationTest` của ví dụ (rút gọn):

```java
private final ApplicationContextRunner runner = new ApplicationContextRunner()
        .withConfiguration(AutoConfigurations.of(AuditAutoConfiguration.class));

@Test void luiLai_khiNguoiDungTuKhaiBaoBean() {
    AuditClient custom = new AuditClient("http://custom", Duration.ofSeconds(1));
    runner.withPropertyValues("tutorial.audit.endpoint=http://audit")
          .withBean(AuditClient.class, () -> custom)                     // "service" tự khai báo
          .run(ctx -> {
              assertThat(ctx).hasSingleBean(AuditClient.class);
              assertThat(ctx.getBean(AuditClient.class)).isSameAs(custom); // bean của service thắng
          });
}

@Test void khongCoThuVienTrenClasspath_thiKhongTao() {
    runner.withPropertyValues("tutorial.audit.endpoint=http://audit")
          .withClassLoader(new FilteredClassLoader(AuditClient.class))   // giả lập thiếu jar
          .run(ctx -> assertThat(ctx).doesNotHaveBean(AuditClient.class));
}

@Test void thieuEndpoint_contextFailNgayLucKhoiDong() {
    runner.run(ctx -> assertThat(ctx).hasFailed());   // nguyên nhân gốc: lỗi validation lúc bind
}
```

Ba test trên minh họa ba công cụ của runner. `withBean(...)` giả lập service tự khai báo bean, để kiểm tra auto-config có lùi lại không. `withClassLoader(new FilteredClassLoader(...))` giả lập classpath thiếu một class, để kiểm tra `@ConditionalOnClass`. Còn `hasFailed()` kiểm tra rằng context **không dựng được** khi cấu hình sai, tức là validation thực sự chặn khởi động.

Test cuối khi chạy thật in ra: `thiếu endpoint -> Error creating bean with name 'tutorial.audit-com.tutorial.springboot.audit.AuditProperties': Could not bind properties to 'AuditProperties' : prefix=tutorial.audit, ignoreInvalidFields=false, ignoreUnknownFields=true`. Để ý tên bean có dạng `<prefix>-<tên class đầy đủ>`: đó là cách `@EnableConfigurationProperties` đặt tên cho bean properties, và biết điều này giúp bạn nhận ra lỗi binding ngay khi đọc log.

**Ma trận test tối thiểu.** Gom lại, một starter nên có ít nhất năm kịch bản sau:

| Kịch bản | Cấu hình test | Kỳ vọng |
|---|---|---|
| Mặc định | có `endpoint` | có đúng một `AuditClient`, timeout = 5s |
| Ghi đè | `withBean(AuditClient.class, ...)` | vẫn một bean, chính là bean của "service" |
| Tắt | `acme.audit.enabled=false` | không có bean |
| Thiếu thư viện | `FilteredClassLoader(AuditClient.class)` | không có bean, không lỗi |
| Cấu hình sai | thiếu `endpoint` | context **fail** vì lỗi validation lúc bind |

> 📎 **Để tra mã nguồn (không cần thuộc):** exception gốc khi validation lúc bind thất bại là `BindValidationException`, được bọc trong `ConfigurationPropertiesBindException`.

### 3.3. Vì sao thiết kế như vậy — trade-off

**Vì sao tách hai module?** Module autoconfigure chứa logic, và đánh dấu các dependency tùy chọn là `optional`. Dependency `optional` có mặt lúc compile module này nhưng **không** bị kéo theo sang service dùng nó. Nhờ vậy, ai muốn tự chọn thư viện (ví dụ dùng một HTTP client khác) chỉ cần phụ thuộc module autoconfigure. Module starter là "gói tiện lợi" kéo đúng bộ thư viện mặc định. Cái giá là thêm một artifact phải phát hành. Với thư viện nội bộ nhỏ, gộp lại một module vẫn chấp nhận được; ví dụ trong repo này gộp một module nhưng tách package.

**Vì sao dùng `ObjectProvider` thay vì inject thẳng `MeterRegistry`?** Nếu inject thẳng mà service không có Micrometer, Spring không tìm được bean để truyền vào và context fail. `ObjectProvider.getIfAvailable()` biến dependency thành tùy chọn, mà không cần viết thêm một class cấu hình lồng có `@ConditionalOnBean` chỉ để xử lý trường hợp này.

**Vì sao cung cấp interface customizer?** Không có customizer thì service muốn đổi một tùy chọn nhỏ phải thay **cả** bean, và mất luôn phần cấu hình mặc định lẫn metrics; đúng cái bẫy `ObjectMapper` ở mục 1. Customizer chia việc rõ ràng: auto-config giữ quyền "dựng" bean, service chỉ "tinh chỉnh" thêm.

**Vì sao đặt validation trong record properties?** Để fail-fast: lỗi cấu hình lộ ra ngay trong pipeline deploy (pod không lên được, readiness không bao giờ đạt, bản deploy bị dừng) thay vì thành lỗi runtime nhiều giờ sau, khi audit đầu tiên được gửi.

### 3.4. Khi chạy thật (production): lỗi hay gặp, triệu chứng, cách phát hiện, cách sửa

**Sự cố 1: thêm starter mà không có tác dụng gì.** Service thêm dependency nhưng không có bean nào được tạo, cũng không có lỗi. Nguyên nhân hay gặp là file `.imports` đặt sai đường dẫn (thiếu thư mục `spring/`, gõ sai tên file), hoặc thư viện vẫn đăng ký qua `spring.factories` mà service đã lên Boot 3. Cách phát hiện: chạy `--debug` và tìm tên auto-config; nếu nó **không xuất hiện ở mục nào**, Boot chưa bao giờ đọc tới nó. Kiểm tra file có thật trong jar không bằng `jar tf acme-audit-spring-boot-autoconfigure.jar | grep imports`.

**Sự cố 2: auto-config chạy hai lần, hoặc sinh trùng bean.** Nguyên nhân là class auto-config (hoặc class lồng của nó) nằm trong package mà component scan của service quét tới, như sự cố 3 ở mục 1 đã chạy thử. Cách sửa: đặt auto-config ở một package riêng, không nằm dưới package gốc của bất kỳ service nào.

**Sự cố 3: `ClassNotFoundException` hoặc `NoClassDefFoundError` khi service không có dependency tùy chọn.** Ví dụ method `@Bean` có tham số kiểu `MeterRegistry`, trong khi service không dùng Micrometer. Như follow-up cuối mục 1 đã giải thích, Spring phải nạp kiểu tham số khi xem method bằng reflection, nên nổ. Cách sửa: lấy dependency qua `ObjectProvider`, hoặc chuyển phần đó vào một class `@Configuration` lồng có `@ConditionalOnClass(MeterRegistry.class)`. Để lỗi này không lọt tới production, thêm một test dùng `FilteredClassLoader(MeterRegistry.class)` vào CI.

### 3.5. Chuỗi follow-up interviewer hay hỏi tiếp

**Hỏi: Vì sao không chỉ viết một class `@Configuration` rồi bảo service `@Import` nó?**
Đáp: Được, nhưng mất ba thứ. Thứ nhất, service phải nhớ import, giống bên .NET phải nhớ gọi `AddXxx()`. Thứ hai, class đó được xử lý cùng lúc với cấu hình của service, nên `@ConditionalOnMissingBean` bên trong không còn đáng tin (mục 1, sự cố 1). Thứ ba, nó không xếp thứ tự before/after được với các auto-config khác, ví dụ khi cần chạy sau `DataSourceAutoConfiguration`.

**Hỏi: Starter cần chạy sau auto-config của Boot (ví dụ cần `DataSource`) thì khai báo thế nào?**
Đáp: Khai báo `@AutoConfiguration(after = DataSourceAutoConfiguration.class)`, kèm điều kiện `@ConditionalOnSingleCandidate(DataSource.class)` hoặc `@ConditionalOnBean(DataSource.class)`. Nếu thiếu `after`, có thể auto-config của bạn được đánh giá trước khi definition `DataSource` của Boot được đăng ký, và điều kiện trả lời sai là "chưa có".

**Hỏi: Muốn tắt starter trong một test cụ thể?**
Đáp: Có ba cách tùy mục đích. Tắt hẳn bằng property: `@SpringBootTest(properties = "acme.audit.enabled=false")`. Loại auto-config ra: `spring.autoconfigure.exclude=com.acme...AuditAutoConfiguration`. Hoặc giữ nguyên nhưng thay bean thật bằng mock: `@MockitoBean AuditClient` (Spring 6.2+, thay cho `@MockBean` đã deprecated từ Boot 3.4).

**Hỏi: `ApplicationContextRunner` khác `@SpringBootTest` thế nào?**
Đáp: `@SpringBootTest` dựng **cả ứng dụng**: mọi auto-config trên classpath, cả component scan, rồi cache context để dùng lại giữa các test. Nó chậm, và khó tạo các kịch bản loại trừ nhau như "có class" và "không có class" trong cùng một lớp test. `ApplicationContextRunner` thì dựng một context **mới cho mỗi lần `run`**, chỉ với cấu hình bạn chỉ định, và cho phép đổi property, classloader, bean người dùng ở từng test. Nó nhanh (mili giây) và cô lập. Có thêm biến thể `WebApplicationContextRunner` khi cần kiểm tra các điều kiện web.

**Hỏi: Làm sao cho IDE gợi ý property của starter, kể cả mô tả?**
Đáp: Thêm `spring-boot-configuration-processor`. Javadoc bạn viết trên field hoặc record component sẽ trở thành mô tả trong file `spring-configuration-metadata.json`, và IDE hiển thị nó khi gợi ý. Muốn hơn nữa, bổ sung file `additional-spring-configuration-metadata.json` để gợi ý danh sách giá trị hợp lệ, hoặc đánh dấu một property là deprecated kèm tên property thay thế.

### 3.6. Trả lời mẫu

- **Bản 30 giây.** "Tôi tách module autoconfigure chứa class `@AutoConfiguration`, record `@ConfigurationProperties` có validation và file `AutoConfiguration.imports`, và module starter chỉ gom dependency. Auto-config có `@ConditionalOnClass` ở cấp class, `@ConditionalOnProperty` để tắt, `@ConditionalOnMissingBean` trên từng bean để service ghi đè. Tôi test các kịch bản bật, tắt, ghi đè, thiếu class, cấu hình sai bằng `ApplicationContextRunner`."

- **Bản 2 phút.** "Mục tiêu là service chỉ thêm dependency và đặt property. Module autoconfigure có record properties với `@Validated`, `@NotBlank` cho endpoint và `@DefaultValue` cho timeout, nên cấu hình sai là pod không lên được ngay trong lúc deploy. Class auto-config có ba lớp điều kiện: `@ConditionalOnClass` để an toàn khi thiếu thư viện, `@ConditionalOnProperty(matchIfMissing = true)` để mặc định bật nhưng tắt được, và `@ConditionalOnMissingBean` trên từng `@Bean` để service tự khai báo thì auto-config lùi lại. Dependency tùy chọn như Micrometer tôi lấy qua `ObjectProvider`, và cung cấp interface customizer để service chỉnh một tùy chọn mà không phải thay cả bean. Đăng ký qua file `.imports`, đặt ở package không trùng package gốc của service để không bị component scan. Tên artifact không bắt đầu bằng `spring-boot-`. Test bằng `ApplicationContextRunner` với một ma trận năm kịch bản, trong đó `FilteredClassLoader` giả lập thiếu jar."

▶ Chạy thử: `mvn -q -f 05-spring-boot/examples/pom.xml test -Dtest=AuditAutoConfigurationTest`; xem package [`audit/`](../05-spring-boot/examples/src/main/java/com/tutorial/springboot/audit/) và file [`.imports`](../05-spring-boot/examples/src/main/resources/META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports).
📖 Bản full: [Phần 4: Viết custom starter](../05-spring-boot/01-spring-boot-auto-config.md#phần-4-viết-custom-starter)

---

## 4. SpringApplication.run() đi từng bước

**Interviewer muốn kiểm tra gì.** Câu hỏi thường là *"Điều gì xảy ra khi gọi `SpringApplication.run`?"*, hoặc hỏi gián tiếp: *"Muốn chạy code khi ứng dụng sẵn sàng thì đặt ở đâu?"*, *"Web server bắt đầu nhận kết nối lúc nào?"*, *"Sao listener `ApplicationStartingEvent` của tôi không bao giờ chạy?"*. Mọi câu này đều kiểm tra một thứ: bạn có hình dung được **trục thời gian** khởi động hay không. Cụ thể là biết rằng cấu hình (Environment) được chuẩn bị trước khi có context, logging được cấu hình từ rất sớm, auto-config chạy bên trong `refresh()`, và runner chạy xong thì ứng dụng mới báo sẵn sàng nhận traffic.

### 4.1. Bài toán cụ thể

Service đặt lệnh cần nạp danh mục mã chứng khoán (vài trăm nghìn dòng) vào cache trước khi nhận lệnh. Ba lập trình viên đề xuất ba chỗ: `@PostConstruct` trong bean cache, một `CommandLineRunner`, và `@EventListener(ApplicationReadyEvent.class)`. Trên Kubernetes, chọn sai chỗ thì hoặc pod nhận lệnh khi cache còn rỗng (lệnh bị từ chối "mã không tồn tại"), hoặc pod bị giết vì khởi động quá lâu. Muốn chọn đúng phải biết chính xác thứ tự các bước.

### 4.2. Bên trong hoạt động thế nào — đi từng bước

Toàn bộ quá trình khởi động nằm gọn trong một method, `SpringApplication.run`. Nắm thứ tự các bước của nó một lần là có ngay "bản đồ" cho mọi câu hỏi ở trên.

**Cần nhớ:** Environment được chuẩn bị trước khi có context, `refresh()` là nơi bean ra đời, `ApplicationStartedEvent` (liveness đúng) → runner (`ApplicationRunner`/`CommandLineRunner`) → `ApplicationReadyEvent` (readiness đúng), và sáu chỗ chạy code khởi động xếp theo thời điểm (`@PostConstruct` → `SmartInitializingSingleton` → `SmartLifecycle` → `ContextRefreshedEvent` → runner → `ApplicationReadyEvent`).

Nhìn tổng thể, khởi động có ba khối: trước `refresh()` là chuẩn bị (cấu hình, tạo context rỗng), `refresh()` là lúc bean được tạo, và sau đó là các bước "báo cáo trạng thái" cùng runner.

**Đi qua từng bước.** Mỗi bước nói nó làm gì và bạn cần rút ra điều gì.

- **Bước 0, `new SpringApplication(...)`** (chạy trước cả method `run`). Boot đoán loại ứng dụng từ classpath: có Spring MVC và Servlet thì là `SERVLET`, chỉ có WebFlux thì là `REACTIVE`, còn lại là `NONE`. Nó cũng nạp các `ApplicationListener` (code nghe các event khởi động dưới đây) và `ApplicationContextInitializer` (code được gọi một lần để chỉnh context vừa tạo, trước khi nạp bean nào) khai báo trong `spring.factories`. Hai loại này phải khai báo trong file đó vì lúc này chưa có context để component scan tìm ra chúng. Hệ quả: chỉ cần thêm `spring-boot-starter-web` là đổi luôn loại context.
- **Bước 1, báo "đang khởi động".** Đây là event sớm nhất, `ApplicationStartingEvent`. Lúc này chưa có cấu hình, chưa có context, nên một listener viết dưới dạng `@Component` **không thể** nghe được event này: bean của nó chưa tồn tại.
- **Bước 2, chuẩn bị Environment.** Boot tạo Environment và thêm vào các nguồn cấu hình có sẵn: tham số dòng lệnh, biến môi trường, system properties. Rồi nó phát `ApplicationEnvironmentPreparedEvent`. Hai việc quan trọng xảy ra khi xử lý event này, theo đúng thứ tự:
  1. Nạp `application.yml`, các file theo profile và `spring.config.import` (cơ chế "config data", mục 5).
  2. Cấu hình hệ thống logging, dựa trên cấu hình vừa nạp.

  Hệ quả: logging được cấu hình **ở đây**, trước khi có bean nào. Vì vậy đặt `logging.*` trong một file nạp bằng `@PropertySource` sẽ không có tác dụng, vì file đó chỉ được đọc ở bước 5, quá muộn.
- **Bước 3, tạo context rỗng đúng loại.** Với `SERVLET`, đó là loại context biết cách dựng web server nhúng.
- **Bước 4, chuẩn bị context.** Gắn Environment vào context, chạy các initializer, đăng ký class main làm điểm xuất phát cho cấu hình, và áp các cờ `spring.main.*` như `allow-bean-definition-overriding`, `allow-circular-references`, `lazy-initialization`. Phát `ApplicationContextInitializedEvent` rồi `ApplicationPreparedEvent`. Một điều nên nhớ: trong Boot, việc **ghi đè bean definition mặc định bị tắt**, nên hai bean trùng tên là lỗi khởi động chứ không phải cái sau đè cái trước.
- **Bước 5, `refresh()`.** Đây là phần của Spring Framework, nơi mọi bean ra đời (4 bước trong file Spring Core). Theo thứ tự:
  1. Các `BeanFactoryPostProcessor` chạy: component scan và nạp auto-config thành bean definition (toàn bộ mục 1).
  2. Đăng ký các `BeanPostProcessor`, những trạm sẽ bọc proxy cho bean ở bước sau.
  3. **Tạo** Tomcat nhúng, nhưng chưa nhận kết nối.
  4. Tạo mọi singleton không lazy. `@PostConstruct` của bạn chạy ở đây.
  5. Start các bean có vòng đời (`SmartLifecycle`); trong đó có một bean chuyên **start** Tomcat. Phát `ServletWebServerInitializedEvent` và `ContextRefreshedEvent`.

  Hệ quả quan trọng: từ cuối bước 5, port đã mở và **có thể nhận request**, dù runner còn chưa chạy.
- **Bước 6, báo "đã khởi động".** Phát `ApplicationStartedEvent` và đặt liveness thành `CORRECT`. Vì liveness đúng từ trước khi runner chạy, một runner chạy lâu sẽ không làm Kubernetes tưởng ứng dụng chết, miễn là probe trỏ đúng chỗ (sự cố 1 ở 4.4).
- **Bước 7, chạy runner.** Lấy mọi bean `ApplicationRunner` và `CommandLineRunner`, sắp theo `@Order`, rồi gọi **lần lượt trên thread main**. Runner nào ném exception thì đi vào nhánh xử lý lỗi khởi động (phát `ApplicationFailedEvent`, `FailureAnalyzer` in báo cáo), và ứng dụng **không khởi động**. Mọi lỗi từ bước 1 tới bước 7 đều đi chung nhánh này.
- **Bước 8, báo "sẵn sàng".** Phát `ApplicationReadyEvent` và đặt readiness thành `ACCEPTING_TRAFFIC`. Nếu dùng readiness probe, Kubernetes chỉ bắt đầu gửi traffic từ đây.

Bước 6 và bước 8 làm nhiều hơn việc phát event: chúng còn **đổi trạng thái sẵn sàng** của ứng dụng. Hai trạng thái này là **liveness** (ứng dụng còn sống, không cần khởi động lại) và **readiness** (ứng dụng sẵn sàng nhận request). Chúng chính là thứ mà probe của Kubernetes hỏi tới (mục 8). Điểm mấu chốt: liveness bật ở bước 6, **trước** runner; readiness bật ở bước 8, **sau** runner.

> 📎 **Để tra mã nguồn (không cần thuộc):** tên method của từng bước trong `run`: (1) `listeners.starting`, (2) `prepareEnvironment`, (3) `createApplicationContext`, (4) `prepareContext`, (5) `refreshContext`, (6) `listeners.started`, (7) `callRunners`, (8) `listeners.ready`; nhánh lỗi là `handleRunFailure`. Ở bước 2, listener nạp file là `EnvironmentPostProcessorApplicationListener` → `ConfigDataEnvironmentPostProcessor`, listener cấu hình logging là `LoggingApplicationListener`. Context ở bước 3 là `AnnotationConfigServletWebServerApplicationContext`. Năm bước con của bước 5 lần lượt là `invokeBeanFactoryPostProcessors`, `registerBeanPostProcessors`, `onRefresh`, `finishBeanFactoryInitialization`, `finishRefresh` (bean start Tomcat là `WebServerStartStopLifecycle`). Người đổi trạng thái liveness/readiness ở bước 6 và 8 là `EventPublishingRunListener`.

Tóm tắt các event và hệ quả trên một bảng:

| Bước | Event phát ra | Điều rút ra |
|---|---|---|
| 1. Báo đang khởi động | `ApplicationStartingEvent` | Listener `@Component` không nghe được. |
| 2. Chuẩn bị Environment | `ApplicationEnvironmentPreparedEvent` | Cấu hình được nạp và logging được cấu hình ở đây. |
| 4. Chuẩn bị context | `ApplicationContextInitializedEvent`, `ApplicationPreparedEvent` | Hai bean trùng tên là lỗi khởi động. |
| 5. `refresh()` | `ServletWebServerInitializedEvent`, `ContextRefreshedEvent` | Bean được tạo; cuối bước, Tomcat đã nhận kết nối. |
| 6. Báo đã khởi động | `ApplicationStartedEvent`, liveness `CORRECT` | Runner chậm không làm liveness fail. |
| 7. Chạy runner | | Runner ném lỗi thì ứng dụng không khởi động. |
| 8. Báo sẵn sàng | `ApplicationReadyEvent`, readiness `ACCEPTING_TRAFFIC` | Traffic qua readiness probe bắt đầu vào. |

**Nếu muốn nhìn các bước này trong mã nguồn:** đây là phần để đối chiếu, không cần nhớ; các số (1) đến (8) ở comment ứng với các bước ở trên (trích `SpringApplication.run`, Boot 3.5.16, rút gọn: bỏ phần đo thời gian và log):

```java
public ConfigurableApplicationContext run(String... args) {
    DefaultBootstrapContext bootstrapContext = createBootstrapContext();
    ConfigurableApplicationContext context = null;
    SpringApplicationRunListeners listeners = getRunListeners(args);      // từ spring.factories
    listeners.starting(bootstrapContext, this.mainApplicationClass);       // (1) ApplicationStartingEvent
    try {
        ApplicationArguments applicationArguments = new DefaultApplicationArguments(args);
        ConfigurableEnvironment environment = prepareEnvironment(listeners, bootstrapContext, applicationArguments); // (2)
        Banner printedBanner = printBanner(environment);
        context = createApplicationContext();                              // (3) đúng loại theo WebApplicationType
        prepareContext(bootstrapContext, context, environment, listeners, applicationArguments, printedBanner); // (4)
        refreshContext(context);                                           // (5) AbstractApplicationContext.refresh()
        afterRefresh(context, applicationArguments);
        listeners.started(context, startup.timeTakenToStarted());          // (6) ApplicationStartedEvent + Liveness CORRECT
        callRunners(context, applicationArguments);                        // (7) ApplicationRunner / CommandLineRunner
    }
    catch (Throwable ex) {
        throw handleRunFailure(context, ex, listeners);                    // ApplicationFailedEvent + FailureAnalyzer
    }
    try {
        if (context.isRunning()) {
            listeners.ready(context, startup.ready());                     // (8) ApplicationReadyEvent + Readiness ACCEPTING_TRAFFIC
        }
    }
    catch (Throwable ex) {
        throw handleRunFailure(context, ex, null);
    }
    return context;
}
```

Để ý cấu trúc hai khối `try`: mọi lỗi từ (1) tới (7), kể cả runner, đều đi vào nhánh xử lý lỗi và làm ứng dụng dừng; còn bước (8) nằm trong khối `try` riêng. Và đây là chỗ bước (6), (8) đổi trạng thái sẵn sàng (nguyên văn):

```java
public void started(ConfigurableApplicationContext context, Duration timeTaken) {
    context.publishEvent(new ApplicationStartedEvent(this.application, this.args, context, timeTaken));
    AvailabilityChangeEvent.publish(context, LivenessState.CORRECT);             // "tôi còn sống"
}
public void ready(ConfigurableApplicationContext context, Duration timeTaken) {
    context.publishEvent(new ApplicationReadyEvent(this.application, this.args, context, timeTaken));
    AvailabilityChangeEvent.publish(context, ReadinessState.ACCEPTING_TRAFFIC); // "gửi request cho tôi được rồi"
}
```

**Kiểm chứng bằng log thật.** Tôi chạy app ví dụ với `debug` để thấy cả dòng log khi trạng thái thay đổi. Đoạn log dưới cho thấy đúng thứ tự 6 → 7 → 8:

```
INFO  [main] BootDemoApplication : Started BootDemoApplication in 28.227 seconds (process running for 29.58)
DEBUG [main] ApplicationAvailabilityBean : Application availability state LivenessState changed to CORRECT
[RUNNER 1] CommandLineRunner args thô = [--debug, --spring.main.web-application-type=none, --tutorial.audit.enabled=false]
[CONFIG] OmsProperties[exchange=HOSE, maxOrderQty=500000, orderTimeout=PT3S, symbols=[VNM, FPT, HPG]]
[RUNNER 2] ApplicationRunner option names = [tutorial.audit.enabled, debug, spring.main.web-application-type], symbol = null, non-option = []
DEBUG [main] ApplicationAvailabilityBean : Application availability state ReadinessState changed to ACCEPTING_TRAFFIC
```

Đọc từ trên xuống: dòng `Started ... in 28.227 seconds` là bước 6, ngay sau đó liveness chuyển sang `CORRECT`. Tiếp theo là hai runner (bước 7) chạy trên thread `main`. Chỉ khi cả hai xong, readiness mới chuyển sang `ACCEPTING_TRAFFIC` (bước 8).

Hai runner cũng cho thấy khác biệt giữa hai loại. `CommandLineRunner` nhận mảng `String[]` thô, nguyên văn như dòng lệnh. `ApplicationRunner` nhận object `ApplicationArguments`, trong đó các option dạng `--name=value` đã được tách riêng khỏi tham số thường, nên bạn hỏi được `getOptionNames()` như dòng `[RUNNER 2]`.

**Có sáu chỗ để "chạy code lúc khởi động", xếp theo thời điểm.** Câu "muốn chạy code khi ứng dụng khởi động thì đặt ở đâu?" là câu hỏi liệt kê kinh điển, và câu trả lời tốt là đặt từng chỗ lên trục 8 bước vừa vẽ. Từ sớm tới muộn:

1. **Khởi tạo của từng bean** (bước 5, lúc bean đó được tạo): `@PostConstruct`, hoặc cài `InitializingBean.afterPropertiesSet()`, hoặc `@Bean(initMethod = "init")`. Ba cách này cùng một thời điểm, chỉ khác cách viết. Lúc này các bean khác có thể chưa được tạo xong.
   ```java
   @Component class SymbolCache {
       @PostConstruct void init() { /* chỉ việc nhẹ, chỉ dùng dependency đã inject */ }
   }
   ```
2. **Sau khi mọi singleton đã tạo xong** (cuối bước 5, trước khi Tomcat start): cài `SmartInitializingSingleton`. Hợp khi cần nhìn thấy **toàn bộ** bean, ví dụ quét mọi bean có một annotation riêng để đăng ký vào một registry.
   ```java
   @Component class HandlerRegistry implements SmartInitializingSingleton {
       public void afterSingletonsInstantiated() { /* mọi singleton đã có */ }
   }
   ```
3. **Thành phần có vòng đời start/stop** (cuối bước 5, cùng lúc Tomcat start): cài `SmartLifecycle`, Spring gọi `start()` theo phase và gọi `stop()` khi tắt (mục 9). Hợp cho thứ "chạy nền suốt đời ứng dụng" như consumer, poller.
   ```java
   @Component class FixSessionLifecycle implements SmartLifecycle {
       public void start() { /* mở phiên FIX */ }   public void stop() { /* đóng phiên */ }
       public boolean isRunning() { ... }
   }
   ```
4. **Khi context refresh xong** (cuối bước 5): `@EventListener(ContextRefreshedEvent.class)`. Đây là event của Spring Framework, có thể phát nhiều lần (follow-up 4.5), nên ít dùng trong ứng dụng Boot.
5. **Runner** (bước 7): `ApplicationRunner` hoặc `CommandLineRunner`, như ví dụ ở trên. Mọi bean đã hoàn chỉnh, readiness chưa bật.
   ```java
   @Component @Order(1) class WarmUp implements ApplicationRunner {
       public void run(ApplicationArguments args) { cache.loadAll(); }   // ném exception -> ứng dụng không khởi động
   }
   ```
6. **Khi ứng dụng đã sẵn sàng** (sau bước 8): `@EventListener(ApplicationReadyEvent.class)`. Traffic đã có thể vào.
   ```java
   @EventListener(ApplicationReadyEvent.class)
   void notifyOps() { slack.send("order-service up"); }
   ```

Quy tắc chọn rất gọn: việc chỉ liên quan tới **một bean** dùng số 1; việc cần **mọi bean** nhưng phải xong trước khi nhận traffic dùng số 5; việc **không bắt buộc** dùng số 6. Bảng dưới áp quy tắc này vào bài toán 4.1.

> 💡 Liên hệ .NET: số 5 tương đương `IHostedService.StartAsync` chạy trước khi host báo sẵn sàng; số 6 tương đương `IHostApplicationLifetime.ApplicationStarted`; số 1 không có bản tương ứng trực tiếp vì DI của .NET không có hook khởi tạo cho từng service.

**Áp vào bài toán 4.1.** Giờ đặt ba đề xuất của ba lập trình viên lên trục thời gian vừa vẽ:

| Chỗ đặt warm-up | Khi nào chạy | Hệ quả |
|---|---|---|
| `@PostConstruct` | Bước 5, giữa lúc tạo singleton | Chặn tạo các bean khác; bean có thể chưa có proxy (`@Transactional` trên chính nó không áp dụng khi tự gọi); lỗi ở đây làm hỏng `refresh`. Không nên cho việc nặng. |
| `CommandLineRunner`/`ApplicationRunner` | Bước 7 | Mọi bean đã sẵn sàng, có proxy; readiness **chưa** bật nên Kubernetes chưa gửi traffic. **Đúng chỗ** cho warm-up bắt buộc. Cái giá: kéo dài thời gian khởi động. |
| `@EventListener(ApplicationReadyEvent.class)` | Sau bước 8 | Readiness đã bật, traffic đã vào khi cache còn rỗng. Chỉ hợp cho việc **không bắt buộc** (gửi thông báo, warm-up không quan trọng chạy async). |

Kết luận cho bài toán: warm-up cache bắt buộc đặt trong `ApplicationRunner`. Đó là chỗ duy nhất vừa có đủ bean hoàn chỉnh, vừa chưa nhận traffic. Việc còn lại là cấu hình probe sao cho Kubernetes chờ đủ lâu, sẽ bàn ở 4.4.

### 4.3. Vì sao thiết kế như vậy — trade-off

**Vì sao Environment được chuẩn bị trước cả context?** Vì rất nhiều quyết định ở các bước sau phụ thuộc cấu hình: profile nào đang bật, tạo loại context nào, logging ở mức nào, có lazy init không. Context cũng cần Environment hoàn chỉnh để đánh giá `@Profile` và `@ConditionalOnProperty`. Cái giá là những nguồn nạp muộn, như `@PropertySource`, không ảnh hưởng được các quyết định sớm này.

**Vì sao web server được tạo giữa `refresh()` nhưng chỉ start ở cuối `refresh()`?** Tạo sớm để những bean cần thông tin của server (ví dụ `ServletContext`) có cái để dùng khi chúng được tạo. Start muộn để không nhận request trong lúc singleton còn đang được tạo dở. Cái giá: trong khoảng từ cuối bước 5 tới bước 8, port đã mở nhưng readiness chưa bật. Nếu hệ thống của bạn chỉ kiểm tra "port có mở không" thay vì dùng readiness probe, traffic có thể vào khi runner chưa xong.

**Vì sao tách `ApplicationStartedEvent` và `ApplicationReadyEvent`?** Để tạo ra một khoảng thời gian "context đã sống nhưng chưa nhận traffic" dành cho runner. Trong khoảng đó liveness đã đúng (đừng khởi động lại tôi) nhưng readiness chưa đúng (đừng gửi request cho tôi). Hai trạng thái này ánh xạ thẳng sang hai loại probe của Kubernetes.

**Vì sao runner chạy tuần tự trên thread main?** Vì đơn giản, đảm bảo đúng thứ tự `@Order`, và lỗi của runner chặn được khởi động (fail-fast). Nếu cần chạy song song, bạn tự dùng một executor bên trong runner.

### 4.4. Khi chạy thật (production): lỗi hay gặp, triệu chứng, cách phát hiện, cách sửa

**Sự cố 1: pod bị Kubernetes giết liên tục khi deploy (`CrashLoopBackOff`).** Bối cảnh: runner warm-up mất 90 giây. Manifest chỉ có `livenessProbe` với `initialDelaySeconds: 60`, và probe trỏ vào `/actuator/health` tổng hợp chứ không phải `/actuator/health/liveness`. Health tổng hợp gộp cả trạng thái DB và các health indicator tự viết. Chuỗi sự kiện diễn ra thế này:

1. Cả cluster cùng khởi động lại, DB quá tải nên phản hồi chậm, phần `db` của health trả DOWN.
2. Endpoint health tổng hợp vì thế trả HTTP 503.
3. Liveness probe fail ba lần liên tiếp, Kubernetes kết luận container đã chết và khởi động lại nó.
4. Container mới lại warm-up từ đầu, lại bị giết. Vòng lặp không bao giờ thoát.

- **Phát hiện:** `kubectl describe pod` cho thấy `Liveness probe failed: HTTP probe failed with statuscode: 503` rồi `Killing container`; log ứng dụng thì dừng giữa chừng runner.
- **Sửa:** dùng `startupProbe` riêng cho giai đoạn khởi động dài, đặt sao cho `failureThreshold × periodSeconds` lớn hơn thời gian khởi động tối đa. Trỏ liveness vào `/actuator/health/liveness` và readiness vào `/actuator/health/readiness` (mục 8 giải thích vì sao liveness không được phụ thuộc DB).

**Sự cố 2: listener cho `ApplicationStartingEvent` hoặc `ApplicationEnvironmentPreparedEvent` không bao giờ chạy.** Listener được viết dạng `@Component implements ApplicationListener<ApplicationEnvironmentPreparedEvent>`. Vấn đề là bean chỉ được tạo ở bước 5, còn event đã phát từ bước 1 và 2. Cách sửa là đăng ký listener theo cách không cần context: khai báo trong `META-INF/spring.factories` với key `org.springframework.context.ApplicationListener`, hoặc gọi `app.addListeners(...)` trước `run`. Nếu mục đích thật là thêm một nguồn property tùy biến, hãy viết `EnvironmentPostProcessor`, cũng đăng ký qua `spring.factories`.

**Sự cố 3: khởi động mất 40 giây, không biết vì sao.** Nguyên tắc là đo trước khi đoán. Gọi `app.setApplicationStartup(new BufferingApplicationStartup(2048))` trước `run`, rồi gọi `/actuator/startup`: bạn sẽ thấy từng bước khởi động kèm thời gian, kể cả từng bean (sự kiện `spring.beans.instantiate`). Thủ phạm hay gặp: Hibernate dựng metamodel cho nhiều entity, Flyway chạy migration, gọi dịch vụ ngoài trong `@PostConstruct`, component scan quá rộng. Và một thủ phạm hay bị bỏ qua: **CPU limit thấp** trên Kubernetes, vì lúc khởi động JVM cần nhiều CPU để nạp class và biên dịch JIT.

### 4.5. Chuỗi follow-up interviewer hay hỏi tiếp

**Hỏi: `ApplicationRunner` và `CommandLineRunner` khác nhau thế nào? Thứ tự giữa chúng?**
Đáp: Chúng khác nhau ở tham số nhận vào. `ApplicationRunner.run(ApplicationArguments)` nhận object đã phân tích sẵn, có `getOptionNames()`, `getOptionValues("symbol")`, `getNonOptionArgs()`. `CommandLineRunner.run(String...)` nhận mảng thô. Về thứ tự, nhiều người tưởng "mọi `ApplicationRunner` chạy trước", nhưng không phải: cả hai được gom chung vào một danh sách rồi sắp bằng `@Order` hoặc `Ordered`. Ví dụ trong repo đặt `@Order(1)` cho `CommandLineRunner` và nó chạy trước.

**Hỏi: `ContextRefreshedEvent` và `ApplicationReadyEvent` khác nhau thế nào, nên nghe cái nào?**
Đáp: `ContextRefreshedEvent` là event của Spring Framework, phát ở cuối `refresh()`, tức **trước** runner. Nó còn có thể phát **nhiều lần**, ví dụ mỗi context con refresh lại phát một lần. `ApplicationReadyEvent` là của Boot, phát đúng một lần sau khi runner chạy xong, khi ứng dụng thật sự sẵn sàng. Logic kiểu "làm gì đó khi ứng dụng sẵn sàng" nên nghe `ApplicationReadyEvent`.

**Hỏi: Runner ném exception thì sao? Còn listener `ApplicationReadyEvent` ném exception?**
Đáp: Runner chạy bên trong phần khởi động có bắt lỗi, nên exception của nó đi vào nhánh xử lý lỗi khởi động: phát `ApplicationFailedEvent`, `FailureAnalyzer` in báo cáo, context đóng lại, `run` ném lại exception và ứng dụng thoát. Listener `ApplicationReadyEvent` nằm trong một khối bắt lỗi riêng, nhưng khối đó cũng đi vào cùng nhánh xử lý lỗi, nên ứng dụng cũng dừng. Vì vậy những việc không bắt buộc chạy sau ready nên tự bắt lỗi, đừng để một lỗi gửi thông báo kéo sập cả service.

**Hỏi: Lazy initialization (`spring.main.lazy-initialization=true`) giúp gì, hại gì?**
Đáp: Khi bật, bean chỉ được tạo vào lần đầu có ai dùng tới, nên khởi động nhanh hơn rõ rệt. Cái giá là lỗi cấu hình, như bean thiếu dependency hay cấu hình sai, không lộ ra lúc khởi động nữa mà lộ ra ở **request đầu tiên** trên production; request đầu tiên cũng chậm hơn. Nó hợp cho môi trường dev. Trên production thường tắt, hoặc chỉ đánh `@Lazy` cho vài bean nặng mà hiếm dùng.

**Hỏi: Đăng ký `ApplicationListener` cho event sớm bằng cách nào? Vì sao `spring.factories` vẫn còn ở Boot 3?**
Đáp: Đăng ký trong `META-INF/spring.factories` với key `org.springframework.context.ApplicationListener`, hoặc gọi `SpringApplication.addListeners` trước `run`. Boot 3 chỉ bỏ việc dùng `spring.factories` để **đăng ký auto-config**. Các điểm mở rộng hoạt động trước khi có context (listener, `ApplicationContextInitializer`, `EnvironmentPostProcessor`, `FailureAnalyzer`) vẫn dùng nó, vì lúc chúng cần được tìm thấy thì chưa có context nào để component scan cả.

**Hỏi: Khi nào Tomcat thật sự nhận kết nối, và có nguy cơ gì?**
Đáp: Ở cuối `refresh()` (cuối bước 5), tức là trước khi runner chạy. Nếu load balancer chỉ kiểm tra port có mở không, request có thể vào khi runner chưa xong việc warm-up. Trên Kubernetes, readiness probe trỏ vào `/actuator/health/readiness` giải quyết được chuyện này, vì readiness chỉ bật ở bước 8.

### 4.6. Trả lời mẫu

- **Bản 30 giây.** "`run` phát `ApplicationStartingEvent`, chuẩn bị Environment (nạp file cấu hình, profile, rồi cấu hình logging), tạo context đúng loại, rồi `refresh()`: component scan và auto-config tạo bean definition, tạo embedded Tomcat, tạo singleton, start Tomcat. Sau đó `ApplicationStartedEvent` với liveness `CORRECT`, chạy các runner theo `@Order`, cuối cùng `ApplicationReadyEvent` với readiness `ACCEPTING_TRAFFIC`."

- **Bản 2 phút.** "Tôi chia thành ba giai đoạn. Trước context: `SpringApplication` đoán loại ứng dụng từ classpath, phát `ApplicationStartingEvent`, rồi chuẩn bị Environment; trong lúc xử lý `ApplicationEnvironmentPreparedEvent`, Boot nạp `application.yml` và file theo profile, rồi mới cấu hình logging. Vì thế listener cho các event này không thể là `@Component`, và `logging.*` trong `@PropertySource` vô tác dụng. Giai đoạn `refresh()`: một `BeanFactoryPostProcessor` làm component scan và nạp auto-config thành bean definition, Tomcat được tạo, singleton được tạo (`@PostConstruct` chạy ở đây), cuối cùng Tomcat được start. Sau refresh: `ApplicationStartedEvent` và liveness đúng, runner chạy tuần tự trên thread main, rồi `ApplicationReadyEvent` và readiness nhận traffic. Ứng dụng thực tế: warm-up cache bắt buộc tôi đặt trong `ApplicationRunner`, vì bean đã có proxy và Kubernetes chưa gửi traffic; kèm `startupProbe` đủ dài để pod không bị giết. Việc không bắt buộc thì nghe `ApplicationReadyEvent` và chạy async."

▶ Chạy thử: `mvn -q -f 05-spring-boot/examples/pom.xml test -Dtest=StartupRunnersTest` — so [`StartupRunners`](../05-spring-boot/examples/src/main/java/com/tutorial/springboot/app/runner/StartupRunners.java): `CommandLineRunner` (args thô) với `ApplicationRunner` (option đã tách), thứ tự `@Order`; thử ném exception trong một runner để thấy ứng dụng dừng khởi động.
📖 Bản full: [Phần 10: Luồng khởi động SpringApplication.run](../05-spring-boot/01-spring-boot-auto-config.md#phần-10-luồng-khởi-động-springapplicationrun)

---

## 5. Externalized configuration: thứ tự ưu tiên, relaxed binding, profiles và config data

**Interviewer muốn kiểm tra gì.** Câu hỏi thường là *"Một property đặt ở nhiều nơi thì cái nào thắng?"*, *"Làm sao một artifact chạy được dev, staging, prod?"*, *"Secret để ở đâu?"*. Người hỏi muốn nghe bạn nhớ **thứ tự ưu tiên** và hiểu **vì sao** nó như vậy. Họ cũng muốn biết bạn nắm quy tắc đổi tên property sang biến môi trường (gọi là **relaxed binding**), biết các tính năng cấu hình từ Boot 2.4 như profile group và `spring.config.import`. Và quan trọng nhất: khi một property "không ăn", bạn điều tra thế nào.

### 5.1. Bài toán cụ thể

Service đặt lệnh có giới hạn khối lượng mỗi lệnh `oms.max-order-qty`. Giá trị mặc định nằm trong `application.yml` trong jar (500.000), môi trường prod chặt hơn (100.000), và đôi khi đội vận hành cần hạ khẩn cấp cho một lần chạy. Cùng một file jar phải chạy ở mọi môi trường, không build lại, không có mật khẩu DB trong git. Một ngày, đội vận hành đặt biến môi trường để hạ giới hạn nhưng service vẫn chạy với giá trị cũ. Ai sai?

### 5.2. Bên trong hoạt động thế nào — đi từng bước

Để trả lời "ai sai", trước hết cần hiểu Spring lưu cấu hình thế nào và tra cứu ra sao. Sau đó là hai chủ đề hay gây lỗi: cách viết tên property trong biến môi trường, và profile.

**Cần nhớ:** thứ tự ưu tiên các nguồn (dòng lệnh > system property > biến môi trường > file), năm vị trí file mặc định (`./config/` thắng `classpath:`), relaxed binding, `spring.profiles.active` (sáu cách bật) và profile group, `spring.config.import`, `/actuator/env/{key}`.

**Environment là một danh sách có thứ tự các nguồn cấu hình.** Mỗi nơi có thể chứa property (tham số dòng lệnh, biến môi trường, một file yml...) được Spring bọc thành một **`PropertySource`**. Environment giữ các `PropertySource` này trong một danh sách có thứ tự. Khi code hỏi `environment.getProperty("oms.max-order-qty")`, Spring duyệt danh sách **từ đầu** và trả về giá trị của nguồn **đầu tiên** có key đó; các nguồn phía sau không được nhìn tới nữa. Vậy "thứ tự ưu tiên" mà mọi người hay nhắc chính là thứ tự trong danh sách này. Rút gọn từ tài liệu Boot, từ cao xuống thấp:

| # | Nguồn | Ví dụ |
|---|---|---|
| 1 | Thuộc tính trong test | `@TestPropertySource`, `@DynamicPropertySource`, `@SpringBootTest(properties=...)` |
| 2 | **Tham số dòng lệnh** | `--oms.max-order-qty=7` |
| 3 | `SPRING_APPLICATION_JSON` | `SPRING_APPLICATION_JSON='{"oms":{"max-order-qty":7}}'` |
| 4 | ServletConfig / ServletContext init params, JNDI | hiếm dùng |
| 5 | **Java system properties** | `-Doms.max-order-qty=7` |
| 6 | **Biến môi trường OS** | `OMS_MAX_ORDER_QTY=7` |
| 7 | `random.*` | `${random.uuid}` |
| 8 | **File cấu hình (config data)** | xem thứ tự trong nhóm bên dưới |
| 9 | `@PropertySource` trên `@Configuration` | nạp lúc `refresh()` |
| 10 | Default properties | `SpringApplication.setDefaultProperties(...)` |

Có một quy luật giúp nhớ bảng này: nguồn nào **càng gần lúc chạy và càng cụ thể** thì càng ưu tiên. File trong jar là mặc định lúc build; biến môi trường do môi trường đặt; tham số dòng lệnh là thứ người vận hành gõ cho đúng lần chạy đó, nên nó thắng.

**Bên trong nhóm file cấu hình (dòng 8) cũng có thứ tự riêng.** Từ cao xuống thấp:

1. File theo profile nằm **bên ngoài** jar, như `./config/application-prod.yml` hoặc `./application-prod.yml`.
2. File chung nằm bên ngoài jar.
3. File theo profile nằm **trong** jar, như `classpath:application-prod.yml`.
4. File chung nằm trong jar.

**Boot tìm file `application.*` ở đúng năm vị trí mặc định.** "Bên trong jar" và "bên ngoài jar" ở trên cụ thể là năm thư mục sau, xếp từ **thấp lên cao** (vị trí sau thắng vị trí trước):

1. `classpath:/` — gốc classpath, tức `src/main/resources/` sau khi build vào jar.
2. `classpath:/config/` — thư mục `config/` trong classpath.
3. `./` — thư mục hiện tại lúc chạy `java -jar` (working directory, không phải thư mục chứa jar).
4. `./config/` — thư mục `config/` cạnh chỗ chạy.
5. `./config/*/` — mỗi thư mục con một cấp của `./config/`, ví dụ `./config/db/application.yml`. Tiện khi Kubernetes mount nhiều ConfigMap thành nhiều thư mục.

Nhờ vậy người vận hành chỉ cần đặt một file `config/application.yml` cạnh jar là ghi đè được cấu hình đóng gói sẵn, không cần build lại. Muốn đổi danh sách này thì dùng `spring.config.location` hoặc `spring.config.additional-location` (follow-up ở 5.5).

Thêm hai quy tắc nhỏ: cùng một vị trí mà có cả `.properties` lẫn `.yml` thì `.properties` thắng. Và khi bật nhiều profile, ví dụ `prod,eu`, nếu hai file trùng key thì profile **đứng sau** trong danh sách thắng.

**Kiểm chứng bằng một trace thật.** `PropertyPrecedenceTest` (Boot 3.5.16) đặt cùng một key `oms.max-order-qty` ở nhiều nguồn, mỗi bước thêm một nguồn ưu tiên cao hơn, rồi in ra giá trị thật sự được bind:

| Bước | Nguồn được thêm | Giá trị bind vào `OmsProperties` | Giải thích |
|---|---|---|---|
| 1 | default properties `oms.max-order-qty=1` + `application.yml` (500000) | **500000** | Default properties ở cuối danh sách, thua file trong jar. In ra: `yml thắng default properties: 500000`. |
| 2 | + profile `prod` (`application-prod.yml`: 100000) | **100000** | File theo profile thắng file chung. Key không có trong file prod (`exchange=HOSE`, `symbols`) **giữ giá trị chung**: profile chỉ ghi đè, không thay cả file. |
| 3 | + `-Doms.max-order-qty=200000` | **200000** | System property thắng mọi file cấu hình. |
| 4 | + `--oms.max-order-qty=300000` | **300000** | Tham số dòng lệnh thắng system property. In ra: `--tham-số thắng -D và file: 300000`. |
| 5 | `--oms.max-order-qty=0` | (không khởi động) | Validation `@Min(1)` chặn; báo `Origin: "oms.max-order-qty" from property source "commandLineArgs"` (mục 2). |

Bước 2 đáng để ý nhất: file profile không thay thế cả file chung, nó chỉ ghi đè những key nó có. Đó là lý do bạn chỉ cần đặt vào `application-prod.yml` những gì khác biệt.

**Relaxed binding: cùng một property có nhiều cách viết.** Đây là phần trả lời trực tiếp cho bài toán 5.1. Biến môi trường trên Linux không cho dùng dấu chấm và dấu gạch ngang trong tên, nên Boot phải có quy tắc chuyển đổi. Với `@ConfigurationProperties`, property `oms.max-order-qty` bind được vào field `maxOrderQty` từ bất kỳ dạng nào sau đây:

- `oms.max-order-qty` (kebab-case, dạng chuẩn nên dùng trong file),
- `oms.maxOrderQty`,
- `oms.max_order_qty`,
- và biến môi trường `OMS_MAXORDERQTY`.

Quy tắc đổi sang biến môi trường gồm ba thao tác: **thay `.` bằng `_`, bỏ hẳn dấu `-`, viết hoa toàn bộ**. Phần tử của list thì dùng chỉ số làm một đoạn tên. Tôi đã kiểm chứng bằng một app nhỏ có record `@ConfigurationProperties("shop") record Shop(int maxItems, List<String> currencies)`, chạy cùng các biến môi trường `SHOP_MAXITEMS=7 SHOP_CURRENCIES_0=VND SHOP_CURRENCIES_1=USD`. Kết quả in ra `Shop[maxItems=7, currencies=[VND, USD]]`: `max-items` thành `MAXITEMS`, và list `currencies` được ghép từ `_0`, `_1`.

> 💡 Liên hệ .NET: .NET dùng **hai** gạch dưới cho cấp lồng nhau (`Oms__MaxOrderQty`). Boot dùng **một** gạch dưới cho dấu chấm và **bỏ** dấu gạch ngang (`OMS_MAXORDERQTY`). Dev .NET hay viết `OMS__MAX_ORDER_QTY` và không hiểu vì sao không ăn.

**Profiles và config data (Boot 2.4+).** Profile là một cái nhãn: bật nhãn `prod` thì một nhóm cấu hình và bean gắn với `prod` có hiệu lực. Bạn bật nó bằng `--spring.profiles.active=prod` hoặc biến môi trường `SPRING_PROFILES_ACTIVE=prod`.

**Có sáu cách bật profile, và chúng tuân theo đúng bảng ưu tiên ở trên.** Lý do: `spring.profiles.active` cũng chỉ là một property, nên nguồn nào ưu tiên cao hơn thì thắng. Liệt kê từ cách hay dùng nhất:

1. **Biến môi trường** (cách chuẩn trên Kubernetes/Docker):
   ```yaml
   env:
     - name: SPRING_PROFILES_ACTIVE
       value: prod
   ```
2. **Tham số dòng lệnh**: `java -jar app.jar --spring.profiles.active=prod,eu`.
3. **System property**: `java -Dspring.profiles.active=prod -jar app.jar`.
4. **Trong `application.yml`** (file chung, không theo profile): `spring.profiles.active: dev`. Hay dùng để đặt profile mặc định cho máy dev; môi trường thật ghi đè bằng cách 1 hoặc 2.
5. **Bằng code, trước `run`**: thêm profile "luôn bật" bất kể cấu hình.
   ```java
   SpringApplication app = new SpringApplication(OrderApplication.class);
   app.setAdditionalProfiles("oms");          // hoặc new SpringApplicationBuilder(...).profiles("oms")
   app.run(args);
   ```
6. **Trong test**: `@ActiveProfiles("prod")` trên class test (ví dụ `ProdProfileTest` trong repo).

Hai chi tiết đi kèm. Khi không có profile nào được bật, Boot dùng profile tên `default` (đổi được bằng `spring.profiles.default`). Và profile thêm bằng `setAdditionalProfiles` được **cộng thêm** vào danh sách active, không bị `spring.profiles.active` thay thế.

Bật rồi thì profile ảnh hưởng ba chỗ:

- File `application-{profile}.yml` được nạp thêm.
- Trong một file yml có nhiều "document" (ngăn cách bằng dòng `---`), document nào có `spring.config.activate.on-profile` khớp thì được dùng.
- Bean có `@Profile("prod")` chỉ được tạo khi profile đó bật.

Ví dụ dưới là một file gom nhiều document, kèm vài tính năng config data của Boot 2.4+:

```yaml
spring:
  application:
    name: order-service
  config:
    import: optional:configtree:/etc/secrets/     # mỗi file trong thư mục là một property (Kubernetes Secret)
  profiles:
    group:
      prod: [proddb, monitoring]                  # bật prod là bật cả proddb, monitoring
oms:
  max-order-qty: 500000
---
spring:
  config:
    activate:
      on-profile: prod                            # document này chỉ có hiệu lực khi profile prod active
oms:
  max-order-qty: 100000
```

Đọc file này theo ba ý:

- **`spring.config.import`** nạp thêm một nguồn cấu hình ngay trong lúc đọc file. Nguồn có thể là `file:`, `classpath:`, `configtree:`, hoặc nguồn do thư viện cung cấp như `configserver:` của Spring Cloud Config hay Vault. Riêng `configtree:` trỏ tới một thư mục mà **mỗi file là một property**: tên file là key, nội dung file là giá trị. Đây đúng là cách Kubernetes mount một Secret thành thư mục. Tiền tố `optional:` nghĩa là thư mục không tồn tại thì bỏ qua, không báo lỗi. Lưu ý giá trị trong nguồn được import **thắng** giá trị trong file khai báo import.
- **Profile group** (`spring.profiles.group.prod`) gom nhiều profile nhỏ dưới một tên. Trong ví dụ, bật `prod` là bật luôn `proddb` và `monitoring`. Group chỉ được khai báo trong file **không** theo profile.
- Document thứ hai có `on-profile: prod`, nên giá trị `100000` chỉ có hiệu lực khi profile `prod` bật; nếu không, giá trị `500000` ở document đầu được dùng.

Một quy tắc mới từ Boot 2.4 hay làm hỏng cấu hình cũ: đặt `spring.profiles.active` hoặc `spring.profiles.include` **bên trong file hoặc document theo profile** là **lỗi khởi động**. Lý do: profile quyết định file nào được nạp, nên nếu một file theo profile lại được phép bật thêm profile khác, việc nạp file sẽ thành một vòng lặp khó đoán. Muốn "bật prod là bật thêm monitoring" thì dùng profile group.

> 📎 **Để tra mã nguồn (không cần thuộc):** exception của lỗi này là `InvalidConfigDataPropertyException`; việc nạp file cấu hình do `ConfigDataEnvironmentPostProcessor` đảm nhận (bước 2 mục 4).

**Điều tra "property không ăn".** Công cụ quan trọng nhất của chủ đề này là `GET /actuator/env/oms.max-order-qty`. Nó trả về giá trị đang thắng, kèm **mọi** nguồn có chứa key đó, theo đúng thứ tự ưu tiên. Tên nguồn trông như `commandLineArgs`, `systemProperties`, `systemEnvironment`, hay `Config resource 'class path resource [application-prod.yml]' via location 'optional:classpath:/'`. Nhìn danh sách này là biết ngay ai đang ghi đè ai. Từ Boot 3, giá trị bị che thành `******`, trừ khi bạn đặt `management.endpoint.env.show-values` (ví dụ `when-authorized`, chỉ hiện cho người đã xác thực).

### 5.3. Vì sao thiết kế như vậy — trade-off

**Vì sao thứ tự như vậy?** Quy luật đã nói ở trên: **càng gần lúc chạy và càng cụ thể cho lần chạy, càng ưu tiên cao.** Tham số dòng lệnh là thứ người vận hành gõ cho đúng lần chạy này. Biến môi trường được đặt cho cả một môi trường triển khai. File trong jar là mặc định chung cho mọi nơi. Thiết kế này phục vụ nguyên tắc **12-factor**: build một lần, còn cấu hình thuộc về môi trường. Cái giá là một giá trị có thể bị ghi đè ở năm chỗ khác nhau, nên bắt buộc phải có công cụ truy vết như `/actuator/env`.

**Vì sao `@PropertySource` có ưu tiên thấp và được nạp "muộn"?** Vì nó là cơ chế của Spring Framework, không phải của Boot. Nó chỉ được xử lý khi Spring đọc class cấu hình, tức là bên trong `refresh()` (bước 5 mục 4). Lúc đó logging và các quyết định sớm của `SpringApplication` đều đã xong. Nó cũng không đọc được YAML nếu không viết thêm code. Cách thay thế là `spring.config.import`, được xử lý cùng các file cấu hình ngay từ bước 2.

**Vì sao cần relaxed binding?** Biến môi trường trên Linux không chứa được dấu `.` và `-` một cách tiện lợi, và mỗi nền tảng lại có thói quen đặt tên riêng. Relaxed binding cho phép code chỉ dùng một tên chuẩn duy nhất mà vẫn nhận được giá trị từ mọi nguồn. Cái giá là `@Value` chỉ hỗ trợ một phần: bạn phải viết đúng tên chuẩn kebab-case trong `@Value` thì mới khớp được biến môi trường.

**Vì sao Boot 2.4 viết lại cơ chế nạp file?** Cơ chế cũ cho phép file theo profile bật profile khác, `spring.profiles.include` đặt ở đâu cũng được, nên thứ tự nạp rất khó đoán. Cơ chế mới (gọi là **config data**) xử lý tuần tự và rõ ràng, có thêm `spring.config.import` và `on-profile`. Cái giá là phải sửa cấu hình cũ khi nâng cấp. Boot 2.4 có cờ tạm `spring.config.use-legacy-processing=true` để giữ cách cũ, nhưng cờ này đã bị xóa ở Boot 3.

**Profile dùng cho môi trường, không dùng cho nghiệp vụ.** Đừng viết `if (env.acceptsProfiles(Profiles.of("prod"))) tinhPhiKhac();`. Làm vậy khiến dev và prod chạy hai nhánh code khác nhau, và lỗi của nhánh prod chỉ lộ ra trên prod. Hãy đưa khác biệt vào một property (ví dụ `oms.fee-rate`), code chạy giống nhau ở mọi nơi, profile chỉ đổi giá trị.

### 5.4. Khi chạy thật (production): lỗi hay gặp, triệu chứng, cách phát hiện, cách sửa

**Sự cố 1 (chính là bài toán 5.1): biến môi trường không ăn.** Đội vận hành đặt `OMS_MAX_ORDER_QTY=50000` nhưng service vẫn dùng 100000.

- **Chẩn đoán:** gọi `/actuator/env/oms.max-order-qty` thấy nguồn đang thắng là `commandLineArgs`, giá trị 100000. Hóa ra từ một đợt trước, ai đó đã đặt `--oms.max-order-qty=100000` trong phần `args` của Deployment. Tham số dòng lệnh thắng biến môi trường, đúng như bảng ở 5.2. Câu trả lời cho "ai sai" là: không ai sai về giá trị, chỉ là cấu hình đang nằm ở hai nơi.
- **Một biến thể của sự cố này:** biến được viết `OMS__MAX_ORDER_QTY` theo thói quen .NET. Khi đó trong danh sách nguồn của `/actuator/env` không hề có `systemEnvironment`, vì Boot không nhận ra tên đó.
- **Sửa và phòng:** quy ước mỗi loại cấu hình chỉ đặt ở một chỗ (ví dụ chỉ dùng ConfigMap và biến môi trường, không dùng `args`), và kiểm tra bằng `/actuator/env` sau mỗi lần deploy.

**Sự cố 2: nâng Boot xong, ứng dụng không khởi động vì `application-prod.yml` có dòng `spring.profiles.active: prod,monitoring`.** Log báo: `Property 'spring.profiles.active' imported from location 'class path resource [application-prod.yml]' is invalid in a profile specific resource`. Đây đúng là quy tắc Boot 2.4 ở trên: file theo profile không được bật profile. Cách sửa: chuyển sang khai báo `spring.profiles.group.prod: [monitoring]` trong `application.yml`.

**Sự cố 3: mật khẩu DB lọt ra ngoài.** Hai đường lộ hay gặp: có người mở `/actuator/env` ra internet với `show-values: always` "để debug", hoặc commit file `application-prod.yml` chứa mật khẩu vào git. Cách phòng: secret không bao giờ nằm trong git; đưa vào ứng dụng bằng biến môi trường lấy từ Kubernetes Secret, bằng `configtree:`, hoặc qua Vault / AWS Secrets Manager. Actuator thì chạy trên port quản trị nội bộ (mục 8).

### 5.5. Chuỗi follow-up interviewer hay hỏi tiếp

**Hỏi: Biến môi trường và system property, cái nào thắng? Vì sao bạn cần nhớ điều này?**
Đáp: System property (`-D`) thắng biến môi trường. Điều này đáng nhớ vì trong container, biến `JAVA_TOOL_OPTIONS` hoặc `JAVA_OPTS` hay chứa sẵn vài `-D...` do image gốc đặt. Những giá trị đó có thể âm thầm thắng biến môi trường bạn đặt trong manifest, và bạn sẽ không hiểu vì sao.

**Hỏi: `spring.config.location` và `spring.config.additional-location` khác nhau thế nào?**
Đáp: `spring.config.location` **thay thế** toàn bộ các vị trí tìm file mặc định (`classpath:/`, `classpath:/config/`, `./`, `./config/`, `./config/*/`), nên dùng nhầm có thể làm mất luôn `application.yml` trong jar. `additional-location` thì **thêm** vị trí, và vị trí thêm vào có ưu tiên cao hơn các vị trí mặc định. Cả hai phải được đặt từ sớm, qua tham số dòng lệnh, biến môi trường hoặc system property. Đặt trong `application.yml` thì vô nghĩa, vì lúc đọc được dòng đó Boot đã đang đọc file rồi.

**Hỏi: Nhiều profile `prod,eu` cùng đặt một key thì sao? Và `@Profile("!prod")` nghĩa là gì?**
Đáp: Profile đứng **sau** trong danh sách active thắng, ở đây là `eu`. `@Profile("!prod")` nghĩa là bean chỉ được tạo khi `prod` **không** bật; `@Profile` hỗ trợ biểu thức với `&`, `|`, `!`. Còn khi không bật profile nào, Boot dùng một profile tên `default`, nên file `application-default.yml` sẽ có hiệu lực.

**Hỏi: Cấu hình có tự reload khi thay đổi không?**
Đáp: Với Boot thuần thì **không**. Property được đọc lúc khởi động, và `@ConfigurationProperties` chỉ bind một lần. Muốn reload lúc đang chạy thì cần Spring Cloud: `@RefreshScope` kết hợp `/actuator/refresh`, hoặc Spring Cloud Kubernetes theo dõi ConfigMap. Trên Kubernetes, cách phổ biến và an toàn hơn là đổi ConfigMap rồi rolling restart, vì mọi pod chạy cùng một cấu hình và không có trạng thái "nửa cũ nửa mới".

**Hỏi: Secret trên Kubernetes nên đưa vào Boot bằng cách nào?**
Đáp: Có hai cách gốc. Cách một là biến môi trường lấy từ `secretKeyRef`: đơn giản, nhưng giá trị nằm trong `/proc/<pid>/environ` và dễ bị in ra khi ai đó dump biến môi trường. Cách hai là mount Secret thành thư mục rồi dùng `spring.config.import=configtree:/etc/secrets/`; mỗi file là một property, ví dụ file tên `spring.datasource.password`. Mức cao hơn nữa là Vault hoặc Secrets Manager qua Spring Cloud, có cả xoay vòng mật khẩu định kỳ.

**Hỏi: `${DB_HOST:localhost}` trong YAML hoạt động thế nào?**
Đáp: Placeholder được resolve qua chính Environment, nên `DB_HOST` có thể đến từ bất kỳ nguồn nào: biến môi trường, `-D`, tham số dòng lệnh. Không nguồn nào có thì dùng giá trị sau dấu `:`, ở đây là `localhost`. Nếu thiếu mà cũng không có mặc định, bạn nhận lỗi `Could not resolve placeholder` vào lúc bean cần giá trị đó được tạo.

### 5.6. Trả lời mẫu

- **Bản 30 giây.** "Environment là danh sách property source có thứ tự, nguồn đầu tiên có key thắng. Từ cao xuống: tham số dòng lệnh, `SPRING_APPLICATION_JSON`, system property, biến môi trường, rồi file cấu hình (bên ngoài jar thắng trong jar, theo profile thắng chung), cuối cùng `@PropertySource` và default properties. Relaxed binding cho phép `oms.max-order-qty` đặt bằng `OMS_MAXORDERQTY`. Khi property không ăn, tôi hỏi `/actuator/env/{key}` để thấy nguồn nào thắng."

- **Bản 2 phút.** "Mục tiêu là một artifact cho mọi môi trường. Boot xếp các nguồn theo quy luật càng gần lúc chạy càng ưu tiên: tham số dòng lệnh thắng system property, thắng biến môi trường, thắng file. Trong nhóm file, file bên ngoài thắng file trong jar và file theo profile chỉ ghi đè những key nó khai báo. Tôi từng gặp ca đội vận hành đặt biến môi trường mà không ăn; `/actuator/env/oms.max-order-qty` chỉ ra nguồn thắng là `commandLineArgs` do một `args` cũ trong Deployment. Biến môi trường phải theo quy tắc thay dấu chấm bằng gạch dưới, bỏ gạch ngang, viết hoa, khác .NET dùng hai gạch dưới. Từ Boot 2.4, profile groups thay cho việc bật profile trong file profile (giờ là lỗi khởi động), `spring.config.import` thay `@PropertySource` vì nó được nạp từ đầu, trước logging. Secret tôi mount từ Kubernetes Secret bằng `configtree:` hoặc dùng Vault; profile chỉ để đổi giá trị theo môi trường, không phân nhánh nghiệp vụ."

▶ Chạy thử: `mvn -q -f 05-spring-boot/examples/pom.xml test -Dtest=PropertyPrecedenceTest` (cùng key qua 5 nguồn) và `-Dtest=ProdProfileTest` (`@ActiveProfiles("prod")`); khi chạy app, mở `http://localhost:8080/actuator/env/oms.max-order-qty`. Cấu hình: [`application.yml`](../05-spring-boot/examples/src/main/resources/application.yml), [`application-prod.yml`](../05-spring-boot/examples/src/main/resources/application-prod.yml).
📖 Bản full: [Phần 5: Externalized configuration](../05-spring-boot/01-spring-boot-auto-config.md#phần-5-externalized-configuration-và-thứ-tự-ưu-tiên-property), [Phần 6: Profiles](../05-spring-boot/01-spring-boot-auto-config.md#phần-6-profiles)

---

## 6. @ConfigurationProperties vs @Value

**Interviewer muốn kiểm tra gì.** Đây là câu so sánh quen thuộc, ai cũng trả lời được "cái này gom nhóm, cái kia lẻ tẻ". Ở mức senior, bạn được đánh giá qua bốn điểm sâu hơn: binding xảy ra **khi nào** và **do ai** làm; validation chạy trong điều kiện nào; record bind giá trị thiếu ra sao (đặc biệt record lồng bị `null`); và khi **gõ sai tên key** thì hai cách phản ứng khác nhau thế nào (một bên fail khi khởi động, một bên im lặng).

### 6.1. Bài toán cụ thể

Service đặt lệnh có bộ cấu hình rủi ro: `oms.exchange`, `oms.max-order-qty` (hợp lệ từ 1 đến 1.000.000), `oms.order-timeout`, `oms.symbols`. Phiên bản đầu đọc chúng bằng `@Value` rải rác ở năm class. Một lần deploy, có người gõ `max-order-qty: 0` vì tưởng 0 nghĩa là "không giới hạn". Kết quả: mọi lệnh bị từ chối vì vượt hạn mức, và 20 phút sau mới phát hiện, khi khách hàng gọi tổng đài. Mục tiêu đặt ra: cấu hình sai thì **pod không lên được**, để lỗi bị chặn trong pipeline deploy chứ không lọt tới production.

### 6.2. Bên trong hoạt động thế nào — đi từng bước

Hai cơ chế này khác nhau từ gốc: `@Value` xử lý **từng chuỗi một** lúc inject, còn `@ConfigurationProperties` bind **cả một cây** cấu hình vào một object rồi mới kiểm tra. Ta xem từng cái.

**Cần nhớ:** ba cách đọc cấu hình (`@Value`, `@ConfigurationProperties`, `Environment`), `@ConfigurationProperties` + `@Validated` (cấu hình sai thì không khởi động), constructor binding với record (khác JavaBean binding qua setter), `@DefaultValue`, và khác biệt khi gõ sai tên key (`@Value` fail, `@ConfigurationProperties` im lặng).

**Có ba cách đọc cấu hình trong code, và câu hỏi "so sánh" thật ra là chọn giữa ba cách này.** Cả ba đều đọc từ cùng một Environment (mục 5), nên thứ tự ưu tiên nguồn là như nhau; chúng chỉ khác ở việc đọc từng giá trị hay cả nhóm, và có kiểm tra gì không:

1. **`@Value`: đọc từng giá trị lẻ, inject vào field hoặc tham số constructor.**
   ```java
   @Service class FeeService {
       FeeService(@Value("${oms.fee-rate:0.0015}") BigDecimal feeRate) { ... }   // sau dấu ':' là giá trị mặc định
   }
   ```
2. **`@ConfigurationProperties`: bind cả một nhóm key cùng prefix vào một object có kiểu.**
   ```java
   @ConfigurationProperties("oms")
   record OmsProperties(String exchange, int maxOrderQty) {}
   // nơi dùng: OrderService(OmsProperties props) { props.maxOrderQty() ... }
   ```
3. **Inject thẳng `Environment` và hỏi bằng code** (lúc chạy, theo tên động).
   ```java
   @Component class LimitLookup {
       private final Environment env;
       LimitLookup(Environment env) { this.env = env; }
       int limitFor(String exchange) {
           return env.getProperty("oms.limits." + exchange, Integer.class, 500_000);  // tên key ghép lúc chạy
       }
   }
   ```

Cách 3 hợp khi tên key chỉ biết lúc chạy, hoặc trong code hạ tầng (ví dụ một `EnvironmentPostProcessor`); nhược điểm là tên key nằm rải rác dưới dạng chuỗi và không có kiểm tra gì. Phần còn lại của mục này so sánh kỹ cách 1 và cách 2, vì đó là thứ interviewer hỏi.

> 💡 Liên hệ .NET: cách 1 gần với `configuration["Oms:FeeRate"]` inject vào từng chỗ, cách 2 là Options pattern `IOptions<OmsOptions>`, cách 3 là inject `IConfiguration` rồi gọi `GetValue<int>(...)`.

**`@Value`: tra từng chuỗi lúc inject.** Với `@Value("${oms.max-order-qty:500000}") int maxQty;`, việc xử lý diễn ra lúc Spring inject vào bean, do chính trạm `BeanPostProcessor` xử lý `@Autowired` đảm nhận. Spring làm ba việc: tra placeholder `${...}` trong Environment; nếu không có thì lấy phần sau dấu `:` làm mặc định; rồi chuyển chuỗi thành kiểu đích (`int`). Ngoài placeholder, `@Value` còn nhận biểu thức **SpEL** viết trong `#{...}`, ví dụ `#{${oms.fee-rate} * 100}`. Điểm mấu chốt cho bài toán: ngoài việc chuyển kiểu, không có ràng buộc nào cả. `0` là một `int` hợp lệ, nên nó lọt qua.

**`@ConfigurationProperties`: bind cả cây rồi mới kiểm tra.** Ở đây bạn khai báo một record mô tả toàn bộ nhóm cấu hình, kèm ràng buộc. Record trong ví dụ:

```java
@ConfigurationProperties(prefix = "oms")
@Validated
public record OmsProperties(
        @NotBlank String exchange,
        @Min(1) @Max(1_000_000) int maxOrderQty,
        Duration orderTimeout,
        @NotEmpty List<String> symbols) {}
```

Record này cần được đăng ký thành bean, bằng một trong hai cách: `@ConfigurationPropertiesScan` (quét package giống component scan) hoặc `@EnableConfigurationProperties(OmsProperties.class)` (đăng ký đích danh). Cả hai đều đặt tên bean dạng `<prefix>-<tên class đầy đủ>`, ví dụ `oms-com.tutorial.springboot.app.config.OmsProperties`.

**Tổng cộng có bốn cách biến một class `@ConfigurationProperties` thành bean.** Chúng khác nhau ở chỗ ai quét và có dùng được constructor binding (cách record dùng) hay không:

1. **`@ConfigurationPropertiesScan`** trên class main: quét package, tự đăng ký mọi class có `@ConfigurationProperties`. Hợp cho code ứng dụng.
   ```java
   @SpringBootApplication
   @ConfigurationPropertiesScan          // quét package của class main và package con
   public class OrderApplication { ... }
   ```
2. **`@EnableConfigurationProperties(X.class)`** trên một class cấu hình: đăng ký đích danh. Hợp cho auto-config và starter (như bước 2 mục 3), vì không phụ thuộc scan tới đâu.
3. **`@ConfigurationProperties` đặt trên method `@Bean`**: bind vào object do bạn `new`, kể cả class của thư viện bên thứ ba mà bạn không sửa được (ví dụ ở follow-up 6.5).
   ```java
   @Bean @ConfigurationProperties("app.datasource.reporting")
   HikariDataSource reportingDs() { return new HikariDataSource(); }   // Boot bind qua setter của Hikari
   ```
4. **`@Component` cùng `@ConfigurationProperties` trên class**: chạy được, nhưng bean được tạo như component thường nên **chỉ bind được qua setter**; record hoặc class bất biến sẽ không bind được.

Bốn cách trên dẫn tới **hai kiểu binding**. **Constructor binding**: Boot gọi constructor với các giá trị tìm được, object bất biến; đây là kiểu của record trong ví dụ, và chỉ hoạt động với cách 1, 2. **JavaBean binding**: Boot tạo object bằng constructor không tham số rồi gọi setter cho từng property; đây là kiểu cũ, chạy với cả bốn cách:

```java
@ConfigurationProperties("oms")
@Validated
public class OmsSettings {                 // JavaBean binding: cần constructor rỗng + getter/setter
    @Min(1) private int maxOrderQty = 500_000;   // giá trị khởi tạo field = giá trị mặc định
    public int getMaxOrderQty() { return maxOrderQty; }
    public void setMaxOrderQty(int v) { this.maxOrderQty = v; }
}
```

So với record, kiểu JavaBean dài hơn và object có thể bị sửa sau khi bind (ai cũng gọi được setter), nhưng đặt giá trị mặc định rất tự nhiên (gán ngay ở field). Code mới trên Boot 3 nên ưu tiên record.

Khi bean được tạo, chuyện gì xảy ra? Bảng dưới đi qua năm bước, cột cuối theo dõi trường hợp chạy với `--oms.max-order-qty=0`:

| Bước | Việc | Ví dụ với `--oms.max-order-qty=0` |
|---|---|---|
| 1 | Boot thấy record có một constructor → **constructor binding** (từ Boot 3 không cần `@ConstructorBinding` khi chỉ có một constructor). | |
| 2 | Bộ binder của Boot duyệt từng tham số, tìm property `oms.exchange`, `oms.max-order-qty`... qua mọi property source, áp dụng relaxed binding. | Tìm thấy `oms.max-order-qty = "0"` trong `commandLineArgs`. |
| 3 | Chuyển kiểu: `"3s"` → `Duration.ofSeconds(3)`, `"[VNM, FPT]"` → `List`, `"10MB"` → `DataSize`, chuỗi → enum. | `"0"` → `0`. |
| 4 | Vì có `@Validated` và có Hibernate Validator trên classpath (`spring-boot-starter-validation`), Boot chạy Bean Validation trên object vừa bind. | `@Min(1)` vi phạm. |
| 5 | Vi phạm → ném lỗi validation → context fail → `FailureAnalyzer` in báo cáo. | `Property: oms.maxOrderQty, Value: "0", Origin: ... "commandLineArgs", Reason: must be greater than or equal to 1` (đã chạy thật, mục 2). |

> 📎 **Để tra mã nguồn (không cần thuộc):** trạm xử lý `@Value` ở trên là `AutowiredAnnotationBeanPostProcessor`; bộ binder ở bước 2 là class `Binder`; lỗi ở bước 5 là `BindValidationException` bọc trong `ConfigurationPropertiesBindException`.

Điểm khác biệt quyết định nằm ở bước 4 và 5: có một bước kiểm tra nghiệp vụ chạy ngay khi khởi động, và lỗi ở đó làm ứng dụng dừng. Bước 2 cũng đáng chú ý: **constructor binding** nghĩa là Boot gọi constructor của record với các giá trị tìm được, thay vì tạo object rỗng rồi gọi setter. Vì vậy object properties là bất biến.

**Thiếu giá trị thì sao?** Với constructor binding, tham số nào không có property khớp sẽ nhận `null`, hoặc `0`/`false` nếu là kiểu nguyên thủy, trừ khi có `@DefaultValue("5s")`. Bẫy hay gặp là **record lồng**, ví dụ tham số `Retry retry`: nếu môi trường không có key nào dưới `oms.retry.*`, thì cả `retry` là `null`, chứ không phải một object `Retry` với giá trị mặc định bên trong. Muốn luôn có một instance, đặt `@DefaultValue Retry retry` (annotation không kèm giá trị). Thêm một chi tiết: ràng buộc validation bên trong object lồng chỉ được kiểm tra khi field lồng có `@Valid`.

**Gõ sai tên key thì hai cơ chế phản ứng ngược nhau.** Đây là điểm ít người để ý nhất, nên đáng đọc kỹ bảng dưới:

| Tình huống | `@Value("${oms.max-order-qty}")` | `@ConfigurationProperties("oms")` |
|---|---|---|
| YAML viết nhầm `max-order-qtyy: 100` | **Fail khi khởi động**: `Could not resolve placeholder 'oms.max-order-qty'` (nếu không có mặc định). | **Im lặng**: key lạ bị bỏ qua (`ignoreUnknownFields=true`, như dòng log ở mục 3), field nhận giá trị mặc định/0. Chỉ bị chặn nếu có ràng buộc (`@Min(1)`, `@NotNull`). |
| Giá trị sai kiểu `max-order-qty: abc` | Fail khi khởi động (chuyển kiểu lỗi). | Fail khi khởi động (`ignoreInvalidFields=false`). |
| Giá trị sai nghiệp vụ `0` | **Chấp nhận**. | Bị chặn nếu có `@Min(1)` + `@Validated`. |

Dòng đầu là chỗ bất ngờ. `@Value` đòi đúng một key cụ thể, nên key không tồn tại là lỗi ngay. `@ConfigurationProperties` thì nhận cả nhóm `oms.*`, gặp key lạ như `max-order-qtyy` thì bỏ qua, và field `maxOrderQty` không nhận được gì. Nếu không có ràng buộc nào, ứng dụng chạy bình thường với giá trị 0. Đó là lý do validation là phần **bắt buộc** khi dùng `@ConfigurationProperties`, không phải "thêm cho đẹp".

### 6.3. Vì sao thiết kế như vậy — trade-off

Trước khi bàn lý do, đây là bảng so sánh tổng hợp những gì đã thấy ở 6.2:

| Tiêu chí | `@Value` | `@ConfigurationProperties` |
|---|---|---|
| Phạm vi | Một giá trị, tên lặp dạng chuỗi khắp nơi | Một cây có cấu trúc (lồng nhau, list, map), khai báo một chỗ |
| Relaxed binding | Hạn chế: phải viết tên chuẩn kebab-case trong annotation | Đầy đủ |
| Chuyển kiểu | Cơ bản | `Duration`, `DataSize`, `Period`, enum, list, map, object lồng |
| Validation khi khởi động | Không | Có (`@Validated` + JSR-380) |
| SpEL | Có | Không |
| Gợi ý IDE | Không | Có (configuration processor) |
| Bất biến, dễ test | Thường là field injection | Record, `new` trực tiếp trong unit test |
| Hiện trong `/actuator/configprops` | Không | Có |

**Vì sao `@ConfigurationProperties` không hỗ trợ SpEL?** Vì nó được thiết kế là binding dữ liệu thuần: từ cấu hình tới object, không có code thực thi xen giữa. Nhờ vậy có metadata tĩnh cho IDE, và có thể xử lý sớm khi build ứng dụng native (AOT). SpEL là code chạy lúc runtime, không phân tích tĩnh được. Nếu cần tính toán, hãy viết thành method trong record, ví dụ `maxNotional()` tính từ hai field.

**Vì sao mặc định bỏ qua key lạ (`ignoreUnknownFields=true`)?** Vì cùng một prefix có thể được nhiều phiên bản ứng dụng hoặc thư viện đọc. Một key thừa, của phiên bản mới hơn hoặc của tính năng đã bỏ, không nên làm sập ứng dụng. Cái giá là lỗi gõ sai tên bị im lặng. Bù lại bằng hai thứ: validation chặn giá trị vô lý, và metadata cho IDE (IDE gạch vàng những key không tồn tại).

**Khi nào vẫn dùng `@Value`?** Khi chỉ cần một hai giá trị lẻ ở chỗ không phải cấu hình nghiệp vụ, hoặc khi thật sự cần SpEL. Còn cấu hình nghiệp vụ và cấu hình của thư viện thì luôn dùng `@ConfigurationProperties`.

> 💡 Liên hệ .NET: tương đương `services.AddOptions<OmsOptions>().BindConfiguration("Oms").ValidateDataAnnotations().ValidateOnStart()`. Có ba khác biệt. Boot inject thẳng object, không bọc trong `IOptions<T>`. Validation chạy ngay khi tạo bean, nên mặc định đã là "validate on start". Và Boot thuần không có thứ tương đương `IOptionsMonitor<T>` để reload lúc chạy.

### 6.4. Khi chạy thật (production): lỗi hay gặp, triệu chứng, cách phát hiện, cách sửa

**Sự cố 1 (bài toán 6.1): giá trị sai về nghiệp vụ lọt qua `@Value`.** Cách sửa là chuyển sang record `@ConfigurationProperties` có `@Min`/`@Max`. Sau đó, một lần deploy với giá trị sai sẽ làm pod mới không lên được (`CrashLoopBackOff`). Rolling update tự dừng lại vì pod mới không bao giờ sẵn sàng, và các pod bản cũ vẫn tiếp tục phục vụ. Lỗi chuyển từ "khách hàng phát hiện" sang "pipeline phát hiện".

**Sự cố 2: đã có `@Validated` mà không validate gì cả.** Nguyên nhân là thiếu `spring-boot-starter-validation`. Từ Boot 2.3, starter web không còn kèm Hibernate Validator (thư viện thực thi các ràng buộc như `@Min`). Không có thư viện nào thực thi, Boot lặng lẽ bỏ qua validation. Kiểm tra bằng `mvn dependency:tree | grep hibernate-validator`. Một biến thể khác: object lồng không có `@Valid`, nên ràng buộc bên trong nó không được kiểm tra.

**Sự cố 3: `NullPointerException` ở `props.retry().maxAttempts()`.** Đây là bẫy record lồng ở 6.2: YAML của môi trường đó không có key nào dưới `oms.retry`, nên `retry()` trả về `null`. Cách sửa: đặt `@DefaultValue Retry retry` để luôn có object với giá trị mặc định, hoặc `@NotNull @Valid Retry retry` để thiếu cấu hình là fail ngay khi khởi động.

### 6.5. Chuỗi follow-up interviewer hay hỏi tiếp

**Hỏi: `@ConfigurationPropertiesScan` và `@EnableConfigurationProperties` khác nhau thế nào?**
Đáp: `@ConfigurationPropertiesScan` quét package, giống component scan, để tìm mọi class có `@ConfigurationProperties`; nó hợp cho code ứng dụng. `@EnableConfigurationProperties(X.class)` đăng ký đích danh từng class; nó hợp cho auto-config và starter, vì không phụ thuộc việc scan tới đâu. Có một bẫy: nếu bạn đánh `@Component` lên class properties, Spring tạo nó như bean thường và chỉ bind được qua setter. Constructor binding (cách record dùng) **chỉ** hoạt động khi class được đăng ký bằng một trong hai cách trên.

**Hỏi: Bind cấu hình vào object của thư viện bên thứ ba (không sửa được class)?**
Đáp: Đặt `@ConfigurationProperties` lên chính method `@Bean`: `@Bean @ConfigurationProperties("app.datasource.reporting") HikariDataSource reportingDs() { return new HikariDataSource(); }`. Method trả về một object rỗng, rồi Boot bind `app.datasource.reporting.jdbc-url`, `app.datasource.reporting.maximum-pool-size`... vào object đó qua setter của nó.

**Hỏi: `@Value` có relaxed binding không?**
Đáp: Có, nhưng hạn chế. Nếu trong `@Value` bạn viết tên ở dạng **chuẩn** (kebab-case, chữ thường, như `${oms.max-order-qty}`), Boot vẫn khớp được `OMS_MAXORDERQTY` từ biến môi trường hay `oms.maxOrderQty` trong file. Nhưng nếu viết `${oms.maxOrderQty}` trong `@Value`, thì không có gì đảm bảo nó khớp.

**Hỏi: Có dùng `@ConfigurationProperties` cho `Map<String, X>` được không? Ví dụ cấu hình theo từng sàn.**
Đáp: Được. Khai báo `Map<String, ExchangeLimits> exchanges`, và YAML viết `oms.exchanges.HOSE.max-qty: 500000`, trong đó `HOSE` thành key của map. Có hai lưu ý. Nếu key map chứa ký tự đặc biệt như dấu chấm hay `/`, phải bọc trong `"[...]"` ở YAML, nếu không nó bị hiểu là một cấp lồng. Và map được bind **gộp** từ nhiều nguồn: key ở file chung và key ở file profile cùng có mặt trong map, chứ không phải nguồn ưu tiên cao thay thế cả map.

**Hỏi: Validation của properties chạy lúc nào so với `@PostConstruct` của bean khác?**
Đáp: Validation chạy ngay khi bean properties được tạo, tức là khi bean đầu tiên cần nó được tạo, hoặc muộn nhất là ở bước tạo mọi singleton trong `refresh()`. Vì bean phụ thuộc luôn được tạo sau, mọi bean dùng nó đều nhận được object đã hợp lệ. Và lỗi validation làm `refresh()` thất bại trước khi Tomcat bắt đầu nhận kết nối, nên không có request nào chạy với cấu hình sai.

### 6.6. Trả lời mẫu

- **Bản 30 giây.** "`@Value` resolve từng placeholder lúc inject, hỗ trợ SpEL, hợp cho một hai giá trị lẻ. Cấu hình của ứng dụng tôi dùng record `@ConfigurationProperties`: bind cả cây với relaxed binding và chuyển kiểu `Duration`, `DataSize`, và kèm `@Validated` thì cấu hình sai làm ứng dụng không khởi động, báo rõ property, giá trị và nguồn."

- **Bản 2 phút.** "Khác biệt cốt lõi là `@Value` chỉ chuyển kiểu, còn `@ConfigurationProperties` là binding có cấu trúc kèm validation. Với record một constructor, Boot 3 tự constructor binding: tìm từng tham số qua mọi property source, chuyển `3s` thành `Duration`, rồi chạy Bean Validation nếu có `@Validated` và Hibernate Validator trên classpath. Giá trị `0` cho `@Min(1)` làm context fail với báo cáo 'Property oms.maxOrderQty, Value 0, Origin commandLineArgs', nên lỗi nằm trong pipeline deploy, không phải trên production. Cần biết hai bẫy: key gõ sai bị bỏ qua im lặng vì `ignoreUnknownFields` mặc định true, nên validation là bắt buộc; và record lồng không có key nào thì là null, dùng `@DefaultValue` rỗng hoặc `@NotNull @Valid`. Ngoài ra nó bất biến, test bằng `new`, có gợi ý IDE và hiện trong `/actuator/configprops`. `@Value` tôi chỉ dùng cho giá trị lẻ hoặc khi cần SpEL."

▶ Chạy thử: xem [`OmsProperties`](../05-spring-boot/examples/src/main/java/com/tutorial/springboot/app/config/OmsProperties.java) và [`AuditProperties`](../05-spring-boot/examples/src/main/java/com/tutorial/springboot/audit/AuditProperties.java); `mvn -q -f 05-spring-boot/examples/pom.xml test -Dtest=PropertyPrecedenceTest` có kịch bản `--oms.max-order-qty=0` làm ứng dụng không khởi động.
📖 Bản full: [Phần 7: @Value vs @ConfigurationProperties](../05-spring-boot/01-spring-boot-auto-config.md#phần-7-value-vs-configurationproperties)

---

## 7. Embedded Tomcat: thread pool, max-connections, accept-count

**Interviewer muốn kiểm tra gì.** Câu hỏi có thể là *"Tomcat mặc định xử lý được bao nhiêu request đồng thời?"*, *"Khi quá tải thì request bị từ chối ở đâu?"*, hoặc tình huống *"Latency tăng vọt, CPU thấp, bạn nghĩ gì?"*. Trả lời "200 thread" là đủ ở tầng dùng được. Ở mức senior, bạn phải phân biệt được **ba chỗ request có thể phải chờ**: chờ thread trong pool, chờ trong hàng đợi task của Tomcat, và chờ trong hàng đợi kết nối của hệ điều hành. Bạn cũng cần biết các con số mặc định, biết `accept-count` **không** phải "hàng đợi khi hết thread" như nhiều người nghĩ, và nối được câu chuyện sang connection pool của DB.

### 7.1. Bài toán cụ thể

Service đặt lệnh gọi sang gateway của sàn để kiểm tra hạn mức. Bình thường mỗi request mất 50 ms. Lúc 9h15 (mở phiên), gateway chậm, mỗi lời gọi mất 5 giây. Dashboard cho thấy: CPU 15%, latency p99 từ 80 ms lên 40 giây, rồi client bắt đầu báo `connect timed out`. Không có exception nào trong log ứng dụng. Chuyện gì đang xảy ra trong Tomcat?

### 7.2. Bên trong hoạt động thế nào — đi từng bước

Để trả lời câu hỏi đó, cần biết một request đi qua những chặng nào trong Tomcat trước khi tới code của bạn, và mỗi chặng có giới hạn bao nhiêu.

**Cần nhớ:** ba con số mặc định `threads.max` = 200, `max-connections` = 8192, `accept-count` = 100; hàng đợi task không giới hạn; và ý "Tomcat tạo thêm thread trước, hết quyền tạo mới xếp hàng".

**Trước hết: Boot có bốn web server nhúng, Tomcat chỉ là mặc định.** "Nhúng" (embedded) nghĩa là web server là một thư viện nằm trong ứng dụng, được Boot khởi tạo bằng code (bước 5 mục 4), thay vì ứng dụng được deploy vào một server cài sẵn. Starter nào có mặt trên classpath thì server đó được dùng:

1. **Tomcat** (`spring-boot-starter-tomcat`): mặc định, được `spring-boot-starter-web` kéo theo. Cấu hình qua `server.tomcat.*`.
2. **Jetty** (`spring-boot-starter-jetty`): thay cho Tomcat trong ứng dụng Servlet. Cấu hình qua `server.jetty.*`.
3. **Undertow** (`spring-boot-starter-undertow`): vẫn hỗ trợ ở Boot 3.5, bị bỏ ở Boot 4 (follow-up 7.5).
4. **Reactor Netty** (`spring-boot-starter-reactor-netty`): mặc định của WebFlux (`spring-boot-starter-webflux`), mô hình event loop, không phải thread-per-request.

Đổi Tomcat sang Jetty chỉ là đổi dependency, không sửa dòng code nào:

```xml
<dependency>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-web</artifactId>
    <exclusions>
        <exclusion>                                   <!-- bỏ Tomcat mà starter web kéo theo -->
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-starter-tomcat</artifactId>
        </exclusion>
    </exclusions>
</dependency>
<dependency>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-jetty</artifactId>   <!-- auto-config thấy Jetty trên classpath -> tạo Jetty -->
</dependency>
```

Cơ chế đứng sau đúng là `@ConditionalOnClass` của mục 2: auto-config của web server có một nhánh cho mỗi server, nhánh nào thấy class của server đó trên classpath thì khớp. Thuộc tính chung như `server.port`, `server.shutdown` áp dụng cho mọi server; thread pool và hàng đợi thì mỗi server một kiểu. Phần còn lại của mục này nói về Tomcat vì đó là thứ bạn chạy trên production nếu không đổi gì.

**Đường đi của một kết nối qua connector NIO của Tomcat.** Connector là phần của Tomcat nhận kết nối mạng; loại mặc định (Boot 3.5, Tomcat 10.1) là **NIO**, tức dùng I/O không chặn: một thread có thể theo dõi nhiều kết nối cùng lúc. Một kết nối đi qua bốn chặng:

1. **Backlog của hệ điều hành.** Kernel hoàn tất bắt tay TCP và để kết nối mới vào một hàng đợi, chờ ứng dụng nhận. Độ dài hàng đợi này là `accept-count`.
2. **Acceptor thread.** Một thread của Tomcat gọi `accept()` để nhận kết nối từ backlog, và đếm số kết nối đang giữ. Đạt `max-connections` thì nó ngừng nhận.
3. **Poller thread.** Theo dõi mọi kết nối đang mở bằng **selector** của NIO (cơ chế hỏi hệ điều hành "kết nối nào vừa có dữ liệu?"). Kết nối nào có request mới thì Poller đóng gói thành một task.
4. **Worker pool.** Task được đưa vào hàng đợi task của pool, rồi một worker thread (tên dạng `http-nio-8080-exec-N`) lấy ra và chạy code của bạn.

```
Client ──TCP──▶ [Backlog OS: accept-count=100] ──accept()──▶ Acceptor thread
                                                               │ (đếm kết nối, tối đa max-connections=8192)
                                                               ▼
                                                         Poller thread (NIO selector: kết nối nào có dữ liệu?)
                                                               │ có request → tạo task
                                                               ▼
                                   [Hàng đợi task: không giới hạn] ──▶ Worker pool "http-nio-8080-exec-N"
                                                                       (min-spare=10, threads.max=200)
```

Mỗi chặng có một giới hạn, và Boot cho phép chỉnh qua property. Các con số mặc định dưới đây tôi đã kiểm tra trong source của Boot 3.5.16 và Tomcat 10.1.55:

| Thuộc tính Boot | Mặc định | Ý nghĩa |
|---|---|---|
| `server.tomcat.threads.max` | 200 | Số worker thread tối đa = số request **đang được xử lý** đồng thời. |
| `server.tomcat.threads.min-spare` | 10 | Số thread luôn giữ sẵn. |
| `server.tomcat.threads.max-queue-capacity` | `Integer.MAX_VALUE` | Sức chứa hàng đợi task khi mọi thread đều bận: thực tế **không giới hạn**. |
| `server.tomcat.max-connections` | 8192 | Số kết nối TCP Tomcat nhận và giữ cùng lúc (cả kết nối đang xử lý, đang chờ trong hàng đợi, và keep-alive đang rảnh). |
| `server.tomcat.accept-count` | 100 | Độ dài backlog của **hệ điều hành** cho kết nối mới, dùng khi Tomcat đã đạt `max-connections` và ngừng gọi `accept()`. |
| `server.tomcat.connection-timeout` | không đặt → Tomcat dùng 60 s | Thời gian chờ dữ liệu request sau khi kết nối. |

> 📎 **Để tra mã nguồn (không cần thuộc):** giá trị mặc định nằm ở `ServerProperties` (Boot) và `AbstractEndpoint` (Tomcat); hàng đợi task là class `TaskQueue` của Tomcat; task được Poller tạo ra là `SocketProcessor`.

Hai con số cần để ý nhất là hàng đợi task "không giới hạn" và `max-connections` lớn gấp 40 lần số thread. Cả hai sẽ giải thích triệu chứng ở bài toán 7.1. Nhưng trước đó còn một câu hỏi: khi request tới, pool tạo thêm thread hay cho request vào hàng đợi?

**Pool của Tomcat tạo thêm thread trước, hết quyền tạo mới xếp hàng.** Điều này ngược với `ThreadPoolExecutor` chuẩn của JDK. Pool chuẩn hoạt động như sau: khi số thread đã bằng **core** (số thread tối thiểu), task mới được cho vào hàng đợi; chỉ khi hàng đợi **đầy** mới tạo thêm thread vượt core. Với hàng đợi không giới hạn, pool chuẩn sẽ không bao giờ vượt core. Tomcat vẫn dùng `ThreadPoolExecutor`, nhưng thay hàng đợi bằng một hàng đợi của riêng nó, viết lại thao tác "đưa task vào hàng". Mẹo nằm ở chỗ `ThreadPoolExecutor` hiểu "đưa vào hàng thất bại" là "hàng đợi đầy, hãy tạo thread mới". Hàng đợi của Tomcat xét ba trường hợp:

- **Đã đủ 200 thread:** không thể tạo thêm, nên cho vào hàng đợi thật.
- **Còn thread rảnh** (số task đã nộp không vượt số thread): cho vào hàng, sẽ có thread rảnh lấy ngay, không cần tạo mới.
- **Mọi thread đều bận nhưng chưa tới 200:** báo "thất bại" dù hàng đợi chẳng hề đầy. `ThreadPoolExecutor` bị "lừa" và tạo thêm một thread.

Kết quả là pool lớn dần tới 200 thread trước, chỉ khi hết quyền tạo thread mới bắt đầu xếp hàng. Lý do thiết kế: với web server, bắt request ngồi chờ trong khi vẫn còn có thể tạo thread để xử lý ngay là tăng latency vô ích.

**Nếu muốn nhìn trong mã nguồn** (Tomcat 10.1.55, nguyên văn; phần để đối chiếu, không cần nhớ). Comment gốc tiếng Anh của từng nhánh ứng với ba trường hợp trên:

```java
public boolean offer(Runnable o) {
    // we can't do any checks
    if (parent == null) {
        return super.offer(o);
    }
    // we are maxed out on threads, simply queue the object
    if (parent.getPoolSizeNoLock() == parent.getMaximumPoolSize()) {
        return super.offer(o);
    }
    // we have idle threads, just add it to the queue
    if (parent.getSubmittedCount() <= parent.getPoolSizeNoLock()) {
        return super.offer(o);
    }
    // if we have less threads than maximum force creation of a new thread
    if (parent.getPoolSizeNoLock() < parent.getMaximumPoolSize()) {
        return false;      // trả false -> ThreadPoolExecutor tưởng hàng đợi đầy -> tạo thread mới
    }
    // if we reached here, we need to add it to the queue
    return super.offer(o);
}
```

> 📎 **Để tra mã nguồn (không cần thuộc):** đoạn trên là method `offer` của class `TaskQueue` (Tomcat); trường hợp "báo thất bại" là nhánh `return false`.

**Trace bài toán 7.1.** Giờ ghép các chặng lại với số liệu của bài toán. Giả sử có 100 request/giây, mỗi request giữ thread 5 giây vì gateway chậm. Sức xử lý tối đa là 200 thread chia 5 giây, tức **40 request/giây**. Mỗi giây có 60 request vào mà không được xử lý kịp. Theo dõi chúng dồn đi đâu:

| Thời điểm | Worker bận | Hàng đợi task | Kết nối Tomcat giữ | Backlog OS | Client thấy gì |
|---|---|---|---|---|---|
| t = 0 s | 10 → tăng dần | 0 | nhỏ | 0 | Bình thường. |
| t ≈ 2 s | **200** (đạt max) | bắt đầu tăng | ~200 | 0 | Request mới vào hàng đợi, latency bắt đầu tăng. Không có lỗi. |
| t = 60 s | 200 | ~3.600 | ~3.800 | 0 | Request mới phải chờ ~3.600/40 = 90 s trong hàng đợi. Client có timeout 10 s đã bỏ cuộc, nhưng Tomcat **vẫn** sẽ xử lý request đó khi tới lượt (việc vô ích). |
| t ≈ 135 s | 200 | ~8.000 | **8192** (đạt max) | bắt đầu đầy | Acceptor đứng chờ có chỗ trống, không gọi `accept()` nữa. Kernel vẫn hoàn tất bắt tay TCP và giữ kết nối trong backlog. |
| t ≈ 137 s | 200 | ~8.000 | 8192 | **100** (đầy) | Kernel bỏ qua gói bắt tay của kết nối mới (Linux mặc định `tcp_abort_on_overflow=0`, không gửi RST): client thấy timeout (`connect timed out` hoặc read timeout tùy lúc); trên một số OS/cấu hình là `connection refused`. |

> 📎 **Để tra mã nguồn (không cần thuộc):** chỗ Acceptor đứng chờ khi đủ `max-connections` là `countUpOrAwaitConnection()` trong `AbstractEndpoint`.

Bảng cho thấy hàng đợi lấp đầy theo đúng thứ tự từ trong ra ngoài: thread trước, rồi hàng đợi task, rồi giới hạn kết nối, cuối cùng mới tới backlog của hệ điều hành. Một chi tiết ở dòng t = 60 s rất đáng nhớ: client đã bỏ cuộc sau 10 giây, nhưng request của nó vẫn nằm trong hàng đợi, và Tomcat vẫn sẽ tốn 5 giây thread để xử lý một request không còn ai chờ kết quả.

Kết luận cho bài toán, trả lời từng triệu chứng:

- **Không có exception trong log** vì không có gì "lỗi" cả. Mọi request đều đang chờ, chỉ là chờ rất lâu.
- **CPU thấp** vì 200 thread đều đang chờ gateway trả lời, không tính toán gì.
- **Latency tăng vọt** là biểu hiện chính của quá tải, vì hàng đợi task không giới hạn.
- **`connect timed out` chỉ xuất hiện ở cuối**, khi cả 8192 kết nối và 100 chỗ backlog đều đầy. Việc "từ chối request" chỉ xảy ra ở **tầng TCP**, không phải trong Tomcat.

> 💡 Hình dung đời thường: ngân hàng có 200 quầy giao dịch (worker thread). Khách vào sảnh lấy số và ngồi chờ (hàng đợi task); sảnh rất rộng. Sảnh chứa tối đa 8192 người (max-connections); đầy thì bảo vệ đóng cửa, khách mới phải đứng xếp hàng ngoài vỉa hè, tối đa 100 người (accept-count). Vỉa hè do "thành phố" quản lý, tức là hệ điều hành, không phải ngân hàng. Vỉa hè cũng đầy thì khách đến sau đứng chờ mãi không ai mở cửa, rồi bỏ về (timeout).

### 7.3. Vì sao thiết kế như vậy — trade-off

**Vì sao `max-connections` (8192) lớn hơn nhiều so với `threads.max` (200)?** Vì với NIO, một kết nối **đang rảnh** không chiếm thread nào. Kết nối rảnh là chuyện rất thường: trình duyệt giữ kết nối keep-alive giữa hai request, hay client mạng chậm chưa gửi xong header. Những kết nối đó chỉ được Poller theo dõi; worker thread chỉ được giao việc khi thật sự có dữ liệu cần xử lý. Nhờ vậy 200 thread phục vụ được hàng nghìn client giữ kết nối lâu. Cái giá là các kết nối đang chờ trong hàng đợi task cũng chiếm chỗ trong con số 8192, như trace ở trên cho thấy.

**Vì sao hàng đợi task không giới hạn?** Tomcat chọn ưu tiên "không từ chối request", và đặt giới hạn ở `max-connections`, vì mỗi kết nối mới là thứ tốn tài nguyên thật (file descriptor, bộ đệm). Cái giá: khi quá tải kéo dài, latency tăng không giới hạn, và server làm việc vô ích cho những client đã bỏ đi. Có hai hướng thay thế. Hướng trực tiếp là đặt `threads.max-queue-capacity` nhỏ để từ chối sớm. Hướng tốt hơn là sửa gốc: đặt timeout và circuit breaker (ví dụ Resilience4j) cho lời gọi ra ngoài, để thread không bị giữ 5 giây ngay từ đầu, kết hợp rate limit ở gateway. **Circuit breaker** ("cầu dao") đếm tỷ lệ lời gọi lỗi hoặc chậm; vượt ngưỡng thì nó "ngắt" và trả lỗi ngay lập tức trong một khoảng thời gian, không gọi sang dịch vụ đang ốm nữa. **Bulkhead** ("vách ngăn" trên tàu) giới hạn số lời gọi đồng thời tới một dịch vụ, ví dụ tối đa 20 trong 200 thread, để một dịch vụ chậm không chiếm hết toàn bộ thread. Hai mẫu này sẽ được nhắc lại ở 7.4.

**Vì sao không tăng `threads.max` lên 2000 cho xong?** Có hai lý do. Thứ nhất, mỗi thread thường (platform thread) tốn bộ nhớ cho stack (mặc định đặt trước khoảng 1 MB không gian địa chỉ, phần dùng thật nhỏ hơn) và tốn chi phí chuyển ngữ cảnh khi CPU đổi qua lại giữa các thread. Thứ hai, quan trọng hơn: thêm thread chỉ chuyển nút thắt sang chỗ khác, như pool kết nối DB (Hikari mặc định `maximum-pool-size=10`) hay chính gateway phía sau. 2000 thread tranh nhau 10 connection DB thì 1990 thread ngồi chờ connection.

**Virtual threads (Boot 3.2+, Java 21+).** Đặt `spring.threads.virtual.enabled=true` thì Tomcat chạy mỗi request trên một **virtual thread**: thread nhẹ do JVM quản lý, khi chờ I/O thì nhả thread hệ điều hành bên dưới cho việc khác. Khi đó `threads.max` không còn tác dụng; chính Javadoc của Boot ghi "Doesn't have an effect if virtual threads are enabled". Cách này rất hợp cho tải chủ yếu là chờ I/O như bài toán 7.1. Nhưng có hai cái giá:

- Không còn giới hạn tự nhiên 200 nữa, nên tài nguyên phía sau (DB pool, API đối tác) phải tự giới hạn bằng semaphore hoặc bulkhead, nếu không bạn sẽ dội hàng nghìn request vào chúng.
- Trên Java 21 đến 23, nếu I/O nằm bên trong khối `synchronized`, virtual thread bị **pin** (dính chặt) vào thread hệ điều hành mang nó và không nhả ra được, mất lợi ích. JDK 24 đã khắc phục phần lớn vấn đề này qua JEP 491.

### 7.4. Khi chạy thật (production): lỗi hay gặp, triệu chứng, cách phát hiện, cách sửa

**Sự cố 1 (bài toán 7.1): dịch vụ phía sau chậm làm cạn thread pool.**

- **Phát hiện:** lấy thread dump bằng `jcmd <pid> Thread.print` hoặc `/actuator/threaddump`. Bạn sẽ thấy gần như cả 200 thread `http-nio-8080-exec-*` cùng đứng ở một chỗ: trạng thái `RUNNABLE` ở frame đọc socket của HTTP client (đang chờ đọc phản hồi từ gateway), hoặc `TIMED_WAITING` với cùng một stack. Về metric, `tomcat.threads.busy` bằng `tomcat.threads.config.max`. Lưu ý Boot chỉ xuất metric thread của Tomcat khi bật `server.tomcat.mbeanregistry.enabled=true`.
- **Sửa:** đặt connect timeout và read timeout cho HTTP client, vì nhiều client mặc định **không có** timeout. Thêm circuit breaker và bulkhead cho lời gọi gateway, để khi gateway chậm thì request fail nhanh thay vì chiếm thread.

**Sự cố 2: 200 thread tranh nhau 10 connection DB.**

- **Triệu chứng:** log có dòng `HikariPool-1 - Connection is not available, request timed out after 30000ms` (exception `SQLTransientConnectionException`), và latency nhảy theo bậc 30 giây, đúng bằng thời gian chờ connection tối đa. Thread dump cho thấy nhiều thread đứng chờ ở bước xin connection của Hikari.
- **Chẩn đoán:** metric `hikaricp.connections.pending` (số thread đang chờ connection) lớn hơn 0 kéo dài, trong khi `hikaricp.connections.active` đã chạm max.
- **Sửa:** tìm các transaction giữ connection quá lâu, ví dụ gọi HTTP bên trong `@Transactional`, hoặc `open-in-view=true` giữ connection suốt cả request, rồi rút ngắn chúng. Chỉ tăng pool sau khi đã sửa những chỗ đó, và tính sao cho số pod nhân kích thước pool không vượt `max_connections` của DB.

> 📎 **Để tra khi đọc thread dump (không cần thuộc):** frame đọc socket ở sự cố 1 thường là `SocketInputStream.read` hoặc `NioSocketImpl.read`; frame chờ connection ở sự cố 2 là `HikariPool.getConnection`.

**Sự cố 3: load balancer thỉnh thoảng trả 502/504 dù ứng dụng không quá tải.** Nguyên nhân thường là timeout keep-alive giữa hai bên bị lệch. Load balancer giữ kết nối rảnh tới Tomcat lâu hơn Tomcat chịu giữ (`keep-alive-timeout` của Tomcat mặc định bằng `connection-timeout`). Tomcat đóng kết nối trước, nhưng load balancer chưa biết, vẫn gửi request vào kết nối đã đóng và nhận lỗi. Cách sửa: đặt timeout keep-alive của Tomcat **lớn hơn** idle timeout của load balancer, để bên đóng trước luôn là load balancer.

### 7.5. Chuỗi follow-up interviewer hay hỏi tiếp

**Hỏi: Vậy `accept-count` có phải "số request được xếp hàng khi hết 200 thread" không?**
Đáp: Không. Đây là hiểu lầm rất phổ biến, một phần vì Javadoc của Boot viết "when all possible request processing threads are in use", câu vốn chỉ đúng với connector BIO đời cũ (mỗi kết nối một thread). Với NIO, khi hết thread, request xếp hàng trong hàng đợi task của Tomcat. Còn `accept-count` là độ dài backlog của socket ở tầng hệ điều hành, và chỉ được dùng tới khi Tomcat đã đạt `max-connections` và ngừng gọi `accept()`.

**Hỏi: Tomcat mặc định xử lý bao nhiêu request đồng thời, và throughput tối đa là bao nhiêu?**
Đáp: Xử lý đồng thời 200 request. Throughput tối đa xấp xỉ số thread chia cho thời gian xử lý trung bình, theo **định luật Little** (số việc đang làm = tốc độ đến × thời gian mỗi việc). Mỗi request 50 ms thì được khoảng 4.000 request/giây, nếu CPU đủ; mỗi request 5 giây thì chỉ còn 40. Vậy thứ quyết định throughput là thời gian chờ I/O, không phải số thread.

**Hỏi: Nên đặt `threads.max` bao nhiêu?**
Đáp: Phải đo, không đoán. Với tải nặng về tính toán (CPU-bound), số thread nên gần số core, vì thêm thread chỉ làm CPU tốn công chuyển qua lại. Với tải chủ yếu chờ I/O, có thể lớn hơn, nhưng sẽ bị chặn bởi tài nguyên phía sau như DB pool hay API đối tác. Thực tế tôi thường giữ 200 và xử lý bằng timeout, bulkhead, cỡ pool DB phù hợp; hoặc chuyển sang virtual threads.

**Hỏi: Đổi Tomcat sang Jetty/Undertow thế nào? Reactive thì sao?**
Đáp: Loại `spring-boot-starter-tomcat` ra khỏi `spring-boot-starter-web` bằng exclusion, rồi thêm `spring-boot-starter-jetty`. Undertow thì đã bị bỏ ở Boot 4 vì chưa hỗ trợ Servlet 6.1. Còn WebFlux mặc định chạy trên **Reactor Netty**, mô hình khác hẳn: một số ít thread event loop (thường bằng số core) xử lý mọi kết nối. Vì thế code không bao giờ được chặn trên event loop; một lời gọi chặn là cả server đứng theo.

**Hỏi: Fat jar của Boot chạy Tomcat nhúng thế nào?**
Đáp: File jar của Boot có `BOOT-INF/classes` chứa code của bạn và `BOOT-INF/lib` chứa nguyên các jar phụ thuộc, nằm lồng bên trong. `Main-Class` trong manifest là một launcher của Boot (`JarLauncher`, nói thêm được thì là điểm cộng), không phải class main của bạn. Launcher tạo một classloader biết đọc jar lồng trong jar, rồi mới gọi `main` của bạn (ghi ở `Start-Class`). Tomcat chỉ là một thư viện trong `BOOT-INF/lib`, được một factory của Boot khởi tạo giữa `refresh()` (bước 5 mục 4).

**Hỏi: Ngoài fat jar, đóng gói và chạy một ứng dụng Boot còn những cách nào?**
Đáp: Có năm cách, khác nhau ở chỗ web server nằm ở đâu và image được tạo ra thế nào:

1. **Fat jar chạy bằng `java -jar`** (mặc định, như câu trên): `mvn package` qua `spring-boot-maven-plugin` sinh jar có Tomcat nhúng bên trong.
2. **File WAR deploy vào Tomcat cài sẵn** (kiểu truyền thống): đổi `<packaging>war</packaging>`, cho class main kế thừa `SpringBootServletInitializer`, và đánh dấu `spring-boot-starter-tomcat` là `provided` để không đóng Tomcat vào WAR. Lúc này server bên ngoài gọi vào ứng dụng, không phải ngược lại.
   ```java
   @SpringBootApplication
   public class OrderApplication extends SpringBootServletInitializer { ... }   // điểm vào khi deploy WAR
   ```
3. **Layered jar cho Docker**: fat jar mặc định đã chia lớp (dependency, loader, snapshot-dependency, application). Giải nén theo lớp bằng `java -Djarmode=tools -jar app.jar extract --layers --launcher` (Boot 3.3+) rồi `COPY` từng lớp trong Dockerfile. Lớp dependency ít đổi nên được Docker cache lại; mỗi lần build chỉ lớp `application` vài trăm KB thay đổi, thay vì cả jar 80 MB.
4. **Cloud Native Buildpacks**: `mvn spring-boot:build-image` sinh thẳng image OCI, không cần viết Dockerfile; buildpack tự chọn JRE, tự chia lớp, tự đặt cấu hình bộ nhớ JVM.
5. **GraalVM native image**: `mvn -Pnative native:compile` biên dịch trước (AOT) thành file thực thi gốc, khởi động tính bằng mili giây và tốn ít bộ nhớ. Cái giá: build lâu, reflection và proxy động phải được khai báo trước (Boot sinh phần lớn hint này), một số thư viện chưa tương thích.

Trên Kubernetes, cách 3 hoặc 4 là phổ biến nhất; cách 2 chỉ còn gặp ở hệ thống cũ chạy nhiều ứng dụng trong một Tomcat chung.

### 7.6. Trả lời mẫu

- **Bản 30 giây.** "Tomcat NIO mặc định có 200 worker thread, giữ tối đa 8192 kết nối, và backlog của OS là 100. Hết thread thì request xếp hàng trong hàng đợi task không giới hạn, nên quá tải trước hết là latency tăng; chỉ khi đủ 8192 kết nối và backlog đầy thì kết nối mới bị timeout hoặc refused ở tầng TCP. Throughput xấp xỉ số thread chia thời gian xử lý."

- **Bản 2 phút.** "Tomcat có ba lớp: backlog của OS (`accept-count` 100), Acceptor nhận kết nối tới `max-connections` 8192, và pool worker 200 thread. Hàng đợi của pool Tomcat 'giả vờ đầy' khi mọi thread bận để ép pool tạo thread tới max trước rồi mới xếp hàng (nói được tên `TaskQueue` thì là điểm cộng), và hàng đợi mặc định không giới hạn. Vì vậy khi dịch vụ phía sau chậm, ví dụ 5 giây, throughput rơi xuống 40 request/giây, hàng đợi phình ra, latency lên hàng chục giây mà log không có lỗi, CPU thấp; client bỏ cuộc nhưng Tomcat vẫn xử lý request đó. Đến khi đủ 8192 kết nối thì Acceptor dừng, backlog 100 đầy, client mới thấy connect timeout. Tôi chẩn đoán bằng thread dump và metric `tomcat.threads.busy`, và sửa ở gốc: timeout, circuit breaker, bulkhead cho lời gọi ra ngoài, chứ không tăng thread vô tội vạ vì nút thắt sẽ chuyển sang pool DB 10 connection của Hikari. Với Java 21 tôi cân nhắc virtual threads, nhưng khi đó phải tự giới hạn truy cập tài nguyên phía sau."

📖 Bản full: [11.1. Embedded server](../05-spring-boot/01-spring-boot-auto-config.md#111-embedded-server)

---

## 8. Actuator và probe liveness/readiness trên Kubernetes

**Interviewer muốn kiểm tra gì.** Câu hỏi kinh điển: *"Liveness và readiness khác nhau thế nào? Liveness có nên kiểm tra database không?"*. Ba tầng câu trả lời:

- Tầng dùng được: "liveness fail thì Kubernetes restart container, readiness fail thì ngừng gửi traffic tới pod".
- Tầng cơ chế: Boot quản lý hai trạng thái này thế nào, mỗi endpoint probe kiểm tra những gì, và trạng thái đổi vào lúc nào.
- Tầng production: kể được kịch bản **lỗi dây chuyền** (cascading failure) khi liveness phụ thuộc DB, và biết cách bảo vệ Actuator khỏi bị lộ.

### 8.1. Bài toán cụ thể

Cụm 12 pod `order-service`. Manifest cũ dùng `/actuator/health` cho cả liveness lẫn readiness. Endpoint health tổng hợp này gộp nhiều thành phần, trong đó có `db` và `exchangeConnection`: một health indicator tự viết, kiểm tra phiên kết nối FIX tới sàn (giống ví dụ trong repo). Một buổi sáng, sàn ngắt phiên FIX 40 giây để bảo trì. Trong 40 giây đó, `exchangeConnection` báo DOWN, health tổng hợp báo DOWN, và Kubernetes restart cả 12 pod cùng lúc. Khi khởi động lại, 12 pod đồng loạt mở kết nối DB và đăng nhập lại FIX; sàn từ chối vì đăng nhập dồn dập. Một sự cố 40 giây thành 15 phút ngừng dịch vụ.

### 8.2. Bên trong hoạt động thế nào — đi từng bước

Mục 4 đã cho thấy Boot đổi trạng thái liveness và readiness trong lúc khởi động. Phần này nhìn lại hai trạng thái đó một cách đầy đủ, rồi xem chúng được đưa ra ngoài cho Kubernetes thế nào.

**Cần nhớ:** Actuator có hai công tắc cho mỗi endpoint (access: được phép; exposure: được mở ra HTTP, mặc định chỉ `health`), ba loại probe (liveness → restart, readiness → gỡ traffic, startup → chờ khởi động), `/actuator/health/liveness` và `/actuator/health/readiness` (hai health group, mặc định không gồm DB), `startupProbe`, `AvailabilityChangeEvent` để tự đổi trạng thái, và `management.server.port` + `management.endpoints.web.exposure.include` để giấu Actuator.

**Actuator là gì, có những endpoint nào?** Actuator là module của Boot mở ra các **endpoint quản trị** để nhìn vào bên trong ứng dụng đang chạy: sức khỏe, metric, cấu hình, bean, log level. Thêm một dependency là có:

```xml
<dependency>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-actuator</artifactId>
</dependency>
```

Mỗi endpoint có một id và mặc định nằm dưới đường dẫn `/actuator/{id}`. Interviewer hay hỏi "kể vài endpoint của Actuator"; nên kể theo **bốn nhóm công dụng**:

1. **Sức khỏe và thông tin**: `health` (tổng hợp mọi health indicator, và các group như `health/liveness`), `info` (phiên bản build, git commit).
2. **Đo đạc**: `metrics` (xem từng metric, ví dụ `/actuator/metrics/http.server.requests`), `prometheus` (xuất toàn bộ metric theo định dạng Prometheus, cần `micrometer-registry-prometheus`).
3. **Soi cấu hình và cấu trúc**: `env` và `env/{key}` (mục 5), `configprops` (mục 6), `beans`, `conditions` (mục 2), `mappings` (mọi URL đã map tới controller nào), `startup` (mục 4), `scheduledtasks`.
4. **Chẩn đoán và can thiệp lúc chạy**: `threaddump` (mục 7), `heapdump`, `loggers` (xem và **đổi** log level), `shutdown` (tắt ứng dụng bằng một request POST).

Có hai lớp "công tắc" cho mỗi endpoint, và nhầm hai lớp này là lỗi hay gặp. Lớp thứ nhất là **access** (Boot 3.4+, thay cho `enabled` cũ): endpoint có tồn tại và cho làm gì, đặt bằng `management.endpoint.{id}.access` với giá trị `none`, `read-only` hoặc `unrestricted`; mọi endpoint mặc định được phép, trừ hai endpoint nguy hiểm nhất mặc định `none`: `shutdown`, và `heapdump` (từ Boot 3.5; ở 3.4 nó vẫn mặc định được phép). Lớp thứ hai là **exposure**: endpoint có được mở ra qua HTTP (hoặc JMX) không; mặc định **chỉ `health`** được mở qua HTTP. Vì vậy thêm Actuator xong mà gọi `/actuator/env` bị 404 là bình thường, phải thêm nó vào exposure:

```yaml
management:
  endpoints:
    web:
      exposure:
        include: health,info,prometheus   # chỉ mở đúng những gì cần
  server:
    port: 8081                            # Actuator chạy trên port riêng, không đi qua Ingress
```

> 💡 Liên hệ .NET: `health` tương đương `app.MapHealthChecks("/healthz")` cùng `AddHealthChecks()`; `metrics`/`prometheus` tương đương `System.Diagnostics.Metrics` cộng exporter OpenTelemetry. Khác biệt là Actuator gom tất cả vào một module với cơ chế bật/mở thống nhất.

Phần còn lại của mục tập trung vào `health`, vì đó là endpoint mà Kubernetes gọi liên tục và là chỗ gây sự cố lớn nhất.

**Kubernetes có ba loại probe, mỗi loại một câu hỏi.** Probe là việc kubelet định kỳ "hỏi thăm" container. Ba loại:

1. **`livenessProbe`**: "container còn sống không?" Fail liên tiếp `failureThreshold` lần thì Kubernetes **restart container**.
2. **`readinessProbe`**: "có nên gửi traffic tới pod này không?" Fail thì pod bị **gỡ khỏi Service** (không nhận request), nhưng không bị restart; pass lại thì được đưa vào lại.
3. **`startupProbe`**: "đã khởi động xong chưa?" Chỉ chạy lúc khởi động; trong lúc nó chưa pass, hai probe kia chưa chạy.

Mỗi probe kiểm tra bằng một trong vài cách: `httpGet` (mã 200–399 là pass), `tcpSocket` (mở được kết nối là pass), `exec` (chạy lệnh trong container, mã thoát 0 là pass), hoặc `grpc`. Với Boot, luôn dùng `httpGet` trỏ vào endpoint health; `tcpSocket` chỉ biết port đã mở, mà port mở từ trước khi runner chạy xong (sự cố 3 ở 8.4).

**Hai trạng thái do Boot quản lý.** Boot có một bean tên `ApplicationAvailability`, giữ hai giá trị trả lời hai câu hỏi khác nhau:

- `LivenessState` (`CORRECT` hoặc `BROKEN`) trả lời: "bên trong ứng dụng còn ổn không, hay đã hỏng tới mức phải khởi động lại?"
- `ReadinessState` (`ACCEPTING_TRAFFIC` hoặc `REFUSING_TRAFFIC`) trả lời: "lúc này có nên gửi request tới không?"

Hai giá trị này đổi khi có ai đó phát `AvailabilityChangeEvent`. Boot tự phát event này ở các mốc của vòng đời, như đã thấy trong source ở mục 4 và sẽ thấy ở mục 9:

| Thời điểm | Liveness | Readiness |
|---|---|---|
| Đang `refresh()`, runner chưa chạy | (chưa có) | (chưa có) |
| `ApplicationStartedEvent` (sau refresh) | `CORRECT` | |
| Runner chạy xong, `ApplicationReadyEvent` | | `ACCEPTING_TRAFFIC` |
| Bắt đầu shutdown (bước đầu tiên khi đóng context, mục 9) | | `REFUSING_TRAFFIC` |
| Ứng dụng tự phát hiện vấn đề | `AvailabilityChangeEvent.publish(ctx, LivenessState.BROKEN)` | `AvailabilityChangeEvent.publish(ctx, ReadinessState.REFUSING_TRAFFIC)` |

Dòng cuối cho thấy code của bạn cũng có thể tự phát event, ví dụ báo `BROKEN` khi phát hiện ứng dụng hỏng không tự hồi phục được (sự cố 3 ở 8.4).

**Health group: mỗi probe kiểm tra những gì.** `/actuator/health` gộp kết quả của **mọi** health indicator: DB, ổ đĩa, các indicator tự viết. Một **health group** là một tập con có tên của các indicator đó, có endpoint riêng. Boot tạo sẵn hai group cho probe:

- Group `liveness`, ở `/actuator/health/liveness`, chỉ gồm `livenessState`.
- Group `readiness`, ở `/actuator/health/readiness`, chỉ gồm `readinessState`.

Điểm mấu chốt cho bài toán 8.1: hai group này **không** gồm `db` hay indicator tự viết như `exchangeConnection`.

> 📎 **Để tra mã nguồn (không cần thuộc):** hai group được tạo trong `AvailabilityProbesHealthEndpointGroups`, dòng `getOrCreateProbeGroup(addAdditionalPaths, LIVENESS, "/livez", "livenessState")`: group liveness được tạo với đúng một thành phần.

**Khi nào hai group này tồn tại?** Chúng không phải lúc nào cũng có. Boot quyết định theo thứ tự ưu tiên: nếu bạn đặt property `management.endpoint.health.probes.enabled` thì giá trị đó quyết định luôn. Nếu không đặt, Boot kiểm tra xem có đang chạy trên Kubernetes không; có thì tự bật. Các trường hợp còn lại thì tắt. Boot nhận ra Kubernetes nhờ các biến môi trường `KUBERNETES_SERVICE_HOST` và `KUBERNETES_SERVICE_PORT` mà Kubernetes tự đặt cho mọi pod. Vì vậy chạy ở máy local bạn sẽ không thấy hai endpoint này, trừ khi đặt `management.endpoint.health.probes.enabled=true`.

**Nếu muốn nhìn trong mã nguồn** (trích `AvailabilityProbesAutoConfiguration.ProbesCondition`, rút gọn; phần để đối chiếu, không cần nhớ):

```java
ConditionOutcome outcome = onProperty(environment, message, "management.endpoint.health.probes.enabled");
if (outcome != null) return outcome;
...
if (CloudPlatform.getActive(environment) == CloudPlatform.KUBERNETES) {
    return ConditionOutcome.match(message.because("running on Kubernetes"));   // tự bật trên Kubernetes
}
...
return ConditionOutcome.noMatch(message.because("not running on a supported cloud platform"));
```

Thêm một tùy chọn hữu ích: `management.endpoint.health.probes.add-additional-paths=true` mở thêm `/livez` và `/readyz` trên **port chính** của ứng dụng. Nó có ích khi Actuator chạy ở port riêng, vì probe nên kiểm tra chính port đang phục vụ traffic.

**Kubernetes đọc kết quả qua mã HTTP.** Trạng thái `UP` trả về 200; `DOWN` hoặc `OUT_OF_SERVICE` trả về **503**, và Kubernetes coi 503 là probe fail. Test `ActuatorHealthTest` trong ví dụ xác nhận điều này: cho indicator `exchangeConnection` báo DOWN thì `/actuator/health` trả 503 kèm `"reason": "FIX session lost"`.

**Manifest Kubernetes đúng.** Ghép lại, cấu hình probe nên như sau:

```yaml
startupProbe:                      # chỉ chạy lúc khởi động; liveness/readiness chờ nó thành công
  httpGet: { path: /actuator/health/liveness, port: 8080 }
  periodSeconds: 5
  failureThreshold: 30             # cho phép tới 150 s khởi động (warm-up trong runner)
livenessProbe:
  httpGet: { path: /actuator/health/liveness, port: 8080 }
  periodSeconds: 10
  failureThreshold: 3
readinessProbe:
  httpGet: { path: /actuator/health/readiness, port: 8080 }
  periodSeconds: 5
  failureThreshold: 3
```

Ba probe có ba vai trò. `startupProbe` chỉ chạy trong giai đoạn khởi động, và trong lúc nó chưa thành công thì Kubernetes chưa chạy hai probe kia; với `failureThreshold: 30` và `periodSeconds: 5`, ứng dụng có tới 150 giây để khởi động. Sau đó `livenessProbe` quyết định có restart không, còn `readinessProbe` quyết định có gửi traffic không, mỗi cái trỏ vào đúng group của nó.

**Trace lại bài toán 8.1 với cấu hình đúng.** Sàn ngắt FIX, `exchangeConnection` báo DOWN. `/actuator/health` tổng hợp trả 503, và dashboard báo động, đúng như mong muốn. Nhưng `/actuator/health/liveness` vẫn trả 200, vì nó chỉ nhìn `livenessState`, vẫn là `CORRECT`. Kết quả: **không pod nào bị restart**.

Nếu bạn muốn pod ngừng nhận lệnh trong lúc mất FIX, hãy đưa `exchangeConnection` vào group readiness: `management.endpoint.health.group.readiness.include=readinessState,exchangeConnection`. Khi đó Kubernetes tạm gỡ pod khỏi Service trong lúc mất kết nối, rồi tự đưa lại khi kết nối hồi phục, và **không** restart gì cả.

### 8.3. Vì sao thiết kế như vậy — trade-off

**Vì sao tách hai probe?** Vì hai phản ứng khác nhau chữa hai loại vấn đề khác nhau. Restart chỉ chữa được lỗi **bên trong** process: deadlock, hết heap không hồi phục, trạng thái nội bộ bị hỏng. Lỗi **bên ngoài** như DB chậm hay sàn ngắt kết nối thì restart không chữa được, mà còn làm tệ hơn: mất cache, mất các kết nối đang có, và tạo ra "bão" kết nối khi mọi pod khởi động lại cùng lúc, đúng như bài toán 8.1.

**Vì sao mặc định cả liveness lẫn readiness đều không gồm `db`?** Với liveness thì lý do chính là kịch bản trên. Với readiness, việc đưa một dependency vào cần cân nhắc. Nếu **mọi** pod cùng phụ thuộc một DB và DB chết, readiness sẽ đưa toàn bộ pod ra khỏi Service. Client khi đó nhận 503 từ load balancer, thay vì một thông báo lỗi có ý nghĩa từ ứng dụng. Vì vậy nhiều team không đưa dependency dùng chung vào readiness, chỉ đưa những thứ riêng của từng pod, như "đang warm-up" hay "đang quá tải".

**Vì sao mặc định chỉ expose `health` qua HTTP?** Vì Actuator có những endpoint nguy hiểm. `heapdump` tải về toàn bộ bộ nhớ của JVM, gồm cả token, mật khẩu, dữ liệu khách hàng. `env` và `configprops` lộ cấu hình. `loggers` cho phép đổi log level bằng một request POST. `threaddump` lộ cấu trúc bên trong. Nguyên tắc an toàn mặc định là chỉ mở cái cần. Cái giá là bạn phải cấu hình `management.endpoints.web.exposure.include` một cách có chủ đích.

### 8.4. Khi chạy thật (production): lỗi hay gặp, triệu chứng, cách phát hiện, cách sửa

**Sự cố 1 (bài toán 8.1): mọi pod cùng bị restart dây chuyền.** Triệu chứng: `kubectl get pods` cho thấy cột `RESTARTS` tăng đồng loạt trên mọi pod, và `kubectl describe pod` có dòng `Liveness probe failed: HTTP probe failed with statuscode: 503`. Cách sửa: trỏ liveness vào `/actuator/health/liveness`; nếu thật sự cần phản ứng với dependency thì đưa nó vào readiness; thêm `startupProbe` cho giai đoạn khởi động.

**Sự cố 2: Actuator lộ ra internet.** Có người đặt `exposure.include=*` trên chính port 8080, port đi qua Ingress ra ngoài. Ai cũng tải được `/actuator/heapdump`, một file vài GB chứa token. (Trên Boot 3.5, `heapdump` mặc định có access `none` nên riêng `exposure.include=*` chưa đủ để lộ nó; nhưng trên Boot 3.4 trở về trước, hoặc khi ai đó đặt thêm `management.endpoint.heapdump.access=unrestricted` "để debug", thì đúng là lộ. Còn `env`, `beans`, `loggers` vẫn lộ ngay trên mọi phiên bản.) Cách sửa gồm bốn việc:

- Chạy Actuator trên port riêng bằng `management.server.port=8081`. Port này không đi qua Ingress, chỉ mở trong cluster cho Prometheus và probe.
- Chỉ expose những endpoint tối thiểu: `health,info,prometheus`.
- Nếu buộc phải dùng chung port, đặt Actuator sau Spring Security.
- Boot 3 mặc định che giá trị trong `env` và `configprops`; đừng bật `show-values: always` trên production.

**Sự cố 3: pod nhận traffic khi chưa sẵn sàng, hoặc bị deadlock mà không ai phát hiện.** Đây là hai mặt ngược nhau của việc chọn probe sai. Nếu probe chỉ kiểm tra TCP (`tcpSocket`), nó pass ngay khi Tomcat mở port, tức là trước khi runner chạy xong (mục 4). Ngược lại, một ứng dụng đang bị deadlock vẫn trả lời `/actuator/health/liveness` bình thường, vì endpoint đó chạy trên một thread khác và chỉ đọc một biến trạng thái. Liveness của Boot không tự phát hiện được deadlock. Nếu bạn có cách phát hiện trạng thái hỏng, ví dụ một watchdog thấy consumer xử lý lệnh không tiến triển suốt 5 phút, hãy chủ động gọi `AvailabilityChangeEvent.publish(ctx, LivenessState.BROKEN)` để Kubernetes restart pod.

### 8.5. Chuỗi follow-up interviewer hay hỏi tiếp

**Hỏi: `startupProbe` để làm gì khi đã có liveness?**
Đáp: Trong lúc `startupProbe` chưa thành công, Kubernetes **không** chạy liveness và readiness. Nhờ vậy bạn cho phép ứng dụng khởi động lâu (warm-up, migration) mà không phải đặt `initialDelaySeconds` của liveness thật lớn. `initialDelaySeconds` là một con số cố định: đặt nhỏ thì lần khởi động nào chậm hơn dự kiến sẽ bị giết, đặt lớn thì lần khởi động nào nhanh cũng phải đợi hết khoảng đó liveness mới bắt đầu kiểm tra, nên chậm phát hiện treo. `startupProbe` thì kết thúc ngay khi ứng dụng lên xong.

**Hỏi: Viết health indicator tùy biến thế nào, và lưu ý gì?**
Đáp: Tạo một bean cài interface `HealthIndicator`, trả về `Health.up()` hoặc `Health.down()`, có thể kèm `.withDetail(...)` để giải thích. Tên thành phần trong kết quả health lấy từ tên bean, bỏ hậu tố `HealthIndicator`: bean `exchangeConnectionHealthIndicator` hiện ra là `exchangeConnection`. Lưu ý quan trọng: health được gọi rất thường xuyên (mỗi lần probe, mỗi lần Prometheus thu thập), nên kiểm tra phải **nhanh và có timeout**. Một kiểm tra chậm sẽ làm chính probe bị timeout và fail.

**Hỏi: `show-details` nên đặt thế nào?**
Đáp: Trên production đặt `management.endpoint.health.show-details=when-authorized` hoặc `never`. Đặt `always` sẽ lộ thông tin hạ tầng như tên DB, phiên bản, đường dẫn ổ đĩa cho bất kỳ ai gọi. Probe chỉ cần mã HTTP, không cần chi tiết.

**Hỏi: Actuator liên quan Micrometer thế nào? Bẫy lớn nhất của metric là gì?**
Đáp: Micrometer là thư viện đo metric, giống một lớp trừu tượng cho các hệ thống giám sát. Actuator dựng sẵn `MeterRegistry` và một loạt metric có sẵn: JVM, HTTP server (`http.server.requests`), Hikari, Tomcat. Thêm `micrometer-registry-prometheus` là có endpoint `/actuator/prometheus` cho Prometheus đọc. Bẫy lớn nhất là **cardinality**, tức số lượng chuỗi số liệu riêng biệt. Mỗi tổ hợp giá trị tag tạo ra một chuỗi (time series) riêng, nên một tag như `userId` hay URL thô sẽ tạo hàng triệu chuỗi và làm Prometheus hết bộ nhớ. Đó là lý do `http.server.requests` ghi theo URI template như `/orders/{id}`, không ghi URL thật.

**Hỏi: Đổi log level lúc chạy mà không restart được không?**
Đáp: Được, bằng `POST /actuator/loggers/com.acme.order` với body `{"configuredLevel":"DEBUG"}`, với điều kiện endpoint `loggers` đã được expose. Cũng chính vì nó có quyền thay đổi như vậy mà `loggers` không bao giờ được để public.

### 8.6. Trả lời mẫu

- **Bản 30 giây.** "Liveness fail thì Kubernetes restart container, readiness fail thì gỡ pod khỏi Service mà không restart. Boot quản lý hai trạng thái này: liveness `CORRECT` sau khi refresh xong, readiness `ACCEPTING_TRAFFIC` sau khi runner chạy xong, và `REFUSING_TRAFFIC` khi bắt đầu shutdown. Group liveness/readiness mặc định không gồm DB, và liveness không bao giờ nên phụ thuộc dependency ngoài."

- **Bản 2 phút.** "Hai probe trả lời hai câu hỏi khác nhau: restart có chữa được không, và có nên gửi traffic không. Boot có `ApplicationAvailability` với `LivenessState` và `ReadinessState`, đổi qua `AvailabilityChangeEvent` theo vòng đời, và tự tạo hai health group `liveness`, `readiness` khi phát hiện chạy trên Kubernetes. Hai group chỉ gồm trạng thái nội tại, không gồm `db` hay health indicator tự viết. Tôi từng thấy hậu quả khi probe trỏ vào `/actuator/health` tổng hợp: sàn ngắt kết nối 40 giây, mọi pod bị restart cùng lúc, đăng nhập lại dồn dập và sự cố kéo dài 15 phút. Cấu hình đúng: liveness và readiness trỏ đúng group, `startupProbe` cho giai đoạn warm-up, dependency riêng của pod mới đưa vào readiness. Actuator chạy trên `management.server.port` nội bộ, chỉ expose `health`, `info`, `prometheus`; `heapdump`, `env`, `loggers` không bao giờ public."

▶ Chạy thử: `mvn -q -f 05-spring-boot/examples/pom.xml test -Dtest=ActuatorHealthTest` — [`ExchangeConnectionHealthIndicator`](../05-spring-boot/examples/src/main/java/com/tutorial/springboot/app/health/ExchangeConnectionHealthIndicator.java) DOWN thì health tổng hợp DOWN và HTTP 503; chạy app với `--management.endpoint.health.probes.enabled=true` rồi so `http://localhost:8080/actuator/health` với `/actuator/health/liveness`.
📖 Bản full: [Phần 8: Actuator và Micrometer](../05-spring-boot/01-spring-boot-auto-config.md#phần-8-actuator-và-micrometer), [8.4. Liveness và readiness](../05-spring-boot/01-spring-boot-auto-config.md#84-liveness-và-readiness)

---

## 9. Graceful shutdown

**Interviewer muốn kiểm tra gì.** Câu hỏi thường là *"Mỗi lần deploy, khách hàng lại gặp vài lỗi 502. Vì sao, sửa thế nào?"*. Ba tầng câu trả lời:

- Tầng dùng được: "bật `server.shutdown=graceful`".
- Tầng cơ chế: biết trình tự các việc trong `context.close()` (đổi readiness, dừng các thành phần theo thứ tự, hủy bean) và timeout của từng bước.
- Tầng production: hiểu **cuộc đua** giữa việc Kubernetes gửi tín hiệu tắt (SIGTERM) cho pod và việc gỡ pod khỏi load balancer; biết dùng `preStop`, `terminationGracePeriodSeconds`; và biết bẫy "PID 1" trong Docker.

### 9.1. Bài toán cụ thể

Mỗi lần rolling update `order-service` (12 pod), monitoring ghi nhận 30 đến 80 lỗi 502 trong một phút. Tệ hơn, có vài lệnh đặt "mất tích": client nhận lỗi, nhưng lệnh đã được ghi vào DB một nửa. Bản ghi order có, còn bản ghi giữ tiền thì không, vì transaction thứ hai bị cắt ngang giữa chừng. Khi chạy ổn định, ứng dụng không có bug nào; lỗi chỉ xuất hiện đúng lúc pod bị tắt.

### 9.2. Bên trong hoạt động thế nào — đi từng bước

"Graceful shutdown" (tắt êm) nghĩa là khi được yêu cầu tắt, ứng dụng ngừng nhận việc mới nhưng làm cho xong những request đang dở, rồi mới thoát. Phần này đi qua cấu hình, trình tự Spring tắt từng thứ, và cuối cùng là lý do vì sao chỉ bật graceful vẫn chưa đủ trên Kubernetes.

**Cần nhớ:** `server.shutdown=graceful`, `spring.lifecycle.timeout-per-shutdown-phase`, thứ tự dọn dẹp (`ContextClosedEvent` → `SmartLifecycle.stop` → `@PreDestroy`/`destroyMethod`), SIGTERM (tắt êm) khác SIGKILL (giết ngay), `preStop` và `terminationGracePeriodSeconds`, bẫy PID 1 trong Docker.

**Cấu hình.** Từ Boot 3.4, graceful đã là mặc định; trong `ServerProperties` của 3.5.16 có dòng `private Shutdown shutdown = Shutdown.GRACEFUL;`. Viết tường minh thì như sau:

```yaml
server:
  shutdown: graceful                       # trước 3.4 mặc định là immediate
spring:
  lifecycle:
    timeout-per-shutdown-phase: 30s        # mặc định 30s
```

> ⚠️ Phụ thuộc phiên bản: Boot 2.3 đến 3.3 mặc định `server.shutdown=immediate`, phải bật tay; từ Boot 3.4 mặc định `graceful`. Phỏng vấn mà nói "mặc định là immediate" hay "mặc định là graceful" đều nên kèm phiên bản.

`timeout-per-shutdown-phase` là thời gian tối đa Spring chờ cho **mỗi nhóm** thành phần dừng lại (khái niệm "phase" giải thích ngay dưới). Hết thời gian mà request chưa xong thì bị cắt.

**Chuỗi sự kiện khi nhận SIGTERM.** SIGTERM là tín hiệu hệ điều hành gửi để yêu cầu process tắt (Kubernetes gửi nó khi xóa pod). Khi nhận SIGTERM, JVM chạy các **shutdown hook**, tức những đoạn code đã đăng ký trước để chạy lúc JVM tắt. Boot đăng ký một hook như vậy, và hook này gọi `context.close()`. Với ứng dụng web, việc đóng context đi qua ba bước, theo thứ tự có chủ đích:

1. **Chuyển readiness sang `REFUSING_TRAFFIC`**, trước cả khi dừng bất cứ thứ gì, để báo ra ngoài rằng đừng gửi request mới nữa.
2. **Dừng các thành phần có vòng đời theo phase.** Những bean có vòng đời start/stop (cài `SmartLifecycle`, như web server, Kafka consumer, scheduler) được gán một số **phase**. Lúc khởi động, phase thấp start trước; lúc tắt thì ngược lại, phase cao dừng trước. Nhờ vậy thứ phụ thuộc vào thứ khác sẽ dừng trước thứ nó phụ thuộc. Graceful shutdown của web server là một thành phần như vậy, và khi tới lượt nó làm đúng hai việc của "tắt êm":
   - **Đóng connector**, tức là ngừng nhận kết nối mới. Từ lúc này, kết nối mới tới port bị từ chối.
   - **Chờ các request đang xử lý chạy xong.** Nếu tất cả xong, log ghi `Graceful shutdown complete`. Nếu bị cắt ngang do hết thời gian, log ghi `Graceful shutdown aborted with one or more requests still active`.
3. **Hủy bean**: chạy các method `@PreDestroy` và `DisposableBean`, đóng Hikari pool (log `HikariPool-1 - Shutdown initiated...`), đóng Kafka producer. Vì bước này đến **sau** khi request đã xong, request đang chạy không bị mất connection DB giữa chừng. Web server bị hủy hẳn ở cuối cùng.

Trước khi bắt đầu chờ ở bước 2, Boot in dòng `Commencing graceful shutdown. Waiting for active requests to complete`; thấy dòng này trong log là biết graceful shutdown đã bắt đầu. Nếu sau `timeout-per-shutdown-phase` vẫn còn request, Spring thôi chờ phase đó, Tomcat bị dừng và các request còn lại bị cắt.

**Có bốn chỗ để chạy code dọn dẹp khi tắt, xếp theo thời điểm.** Đây là câu đối xứng với "sáu chỗ chạy code khởi động" ở mục 4, và nên trả lời bằng cách đặt từng chỗ vào ba bước vừa kể:

1. **Nghe `ContextClosedEvent`** (đầu bước 2, trước khi dừng thành phần nào): mọi bean còn nguyên, web server còn đang phục vụ request dở.
   ```java
   @EventListener(ContextClosedEvent.class)
   void onClosing() { log.info("bắt đầu tắt"); }   // ví dụ: báo service discovery gỡ mình ra
   ```
2. **`SmartLifecycle.stop()`** (bước 2, theo phase, phase cao dừng trước): dành cho thành phần chạy nền như consumer, poller. Graceful shutdown của web server cũng nằm ở đây.
3. **`@PreDestroy`**, hoặc cài `DisposableBean.destroy()` (bước 3, lúc hủy bean): đóng tài nguyên của riêng bean đó. Spring hủy bean theo thứ tự **ngược** với phụ thuộc: bean A dùng bean B thì A bị hủy trước, nên trong `@PreDestroy` của A vẫn gọi được B.
   ```java
   @Component class AuditBuffer {
       @PreDestroy void flush() { sender.sendRemaining(); }   // xả nốt audit còn trong bộ đệm
   }
   ```
4. **`@Bean(destroyMethod = "...")`** (bước 3): cho object của thư viện mà bạn không gắn annotation được. Mặc định Spring **tự suy ra**: nếu object có method public `close()` hoặc `shutdown()` thì gọi nó, nên `HikariDataSource` hay Kafka producer được đóng mà bạn không viết gì.

Còn chiều ngược lại, **có những cách nào kích hoạt việc tắt?** Gửi SIGTERM (Kubernetes, `docker stop`, `kill <pid>`), nhấn Ctrl+C (SIGINT), code gọi `context.close()` hoặc `SpringApplication.exit(context)` (trả về mã thoát), hoặc gọi `POST /actuator/shutdown` (mặc định bị tắt, xem mục 8). Cả bốn đều đi qua cùng trình tự ba bước ở trên. Riêng SIGKILL (`kill -9`) thì không đi qua bước nào (follow-up ở 9.5).

**Nếu muốn nhìn các bước này trong mã nguồn** (Boot 3.5.16, nguyên văn; phần để đối chiếu, không cần nhớ). Đây là chỗ đóng context của ứng dụng web, với bước 1 ở dòng đầu:

```java
protected void doClose() {
    if (isActive()) {
        AvailabilityChangeEvent.publish(this, ReadinessState.REFUSING_TRAFFIC);   // (1) readiness từ chối
    }
    super.doClose();      // (2) ContextClosedEvent -> stop SmartLifecycle theo phase -> (3) destroy beans
    WebServer webServer = this.webServer;
    if (webServer != null) {
        webServer.destroy();
    }
}
```

Còn đây là phần tắt êm của Tomcat, chạy khi tới lượt ở bước 2:

```java
private void doShutdown(GracefulShutdownCallback callback, CountDownLatch shutdownUnderway) {
    try {
        List<Connector> connectors = getConnectors();
        connectors.forEach(this::close);          // đóng connector: ngừng nhận kết nối mới
        shutdownUnderway.countDown();
        awaitInactiveOrAborted();                 // chờ tới khi không còn request đang xử lý (hoặc bị abort khi hết timeout)
        if (this.aborted) {
            logger.info("Graceful shutdown aborted with one or more requests still active");
            callback.shutdownComplete(GracefulShutdownResult.REQUESTS_ACTIVE);
        }
        else {
            logger.info("Graceful shutdown complete");
            callback.shutdownComplete(GracefulShutdownResult.IDLE);
        }
    }
    finally {
        shutdownUnderway.countDown();
    }
}
```

> 📎 **Để tra mã nguồn (không cần thuộc):** shutdown hook của Boot là `SpringApplicationShutdownHook`; đoạn đầu là `ServletWebServerApplicationContext.doClose`; thành phần graceful của web server là bean `WebServerGracefulShutdownLifecycle` (phase `SmartLifecycle.DEFAULT_PHASE - 1024`); đoạn thứ hai là `org.springframework.boot.web.embedded.tomcat.GracefulShutdown.doShutdown`, bước chờ là `awaitInactiveOrAborted`.

**Cuộc đua trên Kubernetes.** Tới đây có vẻ đã đủ: ngừng nhận mới, làm xong việc cũ. Nhưng trên Kubernetes còn một vấn đề nằm ngoài ứng dụng. Khi Kubernetes quyết định xóa một pod, hai việc xảy ra **song song**, không chờ nhau:

- (a) kubelet (tác tử của Kubernetes trên mỗi node) chạy hook `preStop` nếu có, rồi gửi SIGTERM cho container.
- (b) control plane gỡ pod khỏi danh sách địa chỉ của Service (EndpointSlice). Sau đó kube-proxy trên từng node và Ingress controller mới lần lượt cập nhật luật định tuyến của mình. Việc lan truyền này mất từ vài trăm mili giây tới vài giây.

Vấn đề nằm ở chỗ (a) thường xong trước (b). Ứng dụng nhận SIGTERM và đóng connector ngay, trong khi ở đâu đó trong cluster, luật định tuyến cũ vẫn đang gửi request tới pod này. Hai timeline dưới đây so sánh trường hợp không có và có `preStop`.

**Timeline không có `preStop`** (đây là nguồn gốc của các lỗi 502 trong 9.1):

| Thời điểm | Pod | Load balancer / kube-proxy | Kết quả |
|---|---|---|---|
| t = 0 | Nhận SIGTERM, readiness `REFUSING`, Tomcat **đóng connector** ngay | Vẫn còn pod trong danh sách | |
| t = 0 → 2 s | Không nhận kết nối mới; request đang chạy tiếp tục | Vẫn gửi request mới tới pod | Request mới bị từ chối kết nối → **502** |
| t = 2 s | | Đã gỡ pod | Hết lỗi |

Trong khoảng 2 giây đó, pod đã đóng cửa nhưng load balancer chưa biết, nên request mới gửi tới đều bị từ chối. Graceful shutdown không cứu được trường hợp này, vì nó chỉ bảo vệ request **đã vào** pod.

Cách sửa là làm cho (a) chậm lại: thêm một hook `preStop` chỉ để ngủ vài giây. Trong lúc ngủ, ứng dụng chưa nhận SIGTERM nên vẫn phục vụ bình thường, còn cluster có đủ thời gian gỡ pod khỏi định tuyến.

**Timeline có `preStop: sleep 10` và cấu hình đúng:**

| Thời điểm | Pod | Load balancer | Kết quả |
|---|---|---|---|
| t = 0 | `preStop` đang ngủ; ứng dụng **vẫn phục vụ bình thường** | Bắt đầu gỡ pod | Request vẫn được phục vụ |
| t ≈ 2 s | Phục vụ nốt vài request cuối | Đã gỡ xong, không gửi request mới | |
| t = 10 s | Nhận SIGTERM: readiness `REFUSING`, đóng connector, chờ request đang chạy | | Không có request mới nào bị từ chối |
| t = 10 → 40 s (tối đa) | Request đang chạy xong; `@PreDestroy`, đóng pool | | Transaction hoàn tất trọn vẹn |
| t = `terminationGracePeriodSeconds` | Nếu còn sống: **SIGKILL** | | Đặt grace period > 10 + 30 + dư, ví dụ 60 s |

```yaml
spec:
  terminationGracePeriodSeconds: 60      # mặc định 30: nhỏ hơn preStop + timeout là bị SIGKILL giữa chừng
  containers:
    - name: order-service
      lifecycle:
        preStop:
          exec:
            command: ["sh", "-c", "sleep 10"]   # Kubernetes 1.30+ có thể dùng action sleep gốc
```

Con số `terminationGracePeriodSeconds` là tổng thời gian Kubernetes chờ, tính từ lúc bắt đầu chạy `preStop`. Hết thời gian này mà container còn sống thì nó bị **SIGKILL**, tức là bị giết ngay, không có shutdown hook nào chạy. Vì vậy nó phải lớn hơn tổng `preStop` (10 giây) cộng timeout của Spring (30 giây), cộng thêm khoảng dư. Mặc định 30 giây là không đủ cho cấu hình này.

> 💡 Hình dung đời thường: quán ăn sắp đóng cửa. Cách sai: tắt đèn, khóa cửa ngay, trong khi biển "Đang mở cửa" trên ứng dụng giao đồ ăn vẫn còn hiện thêm vài phút, nên khách mới tới đập cửa. Cách đúng: gỡ biển trên ứng dụng trước (preStop), đợi vài phút cho không còn khách mới, rồi mới khóa cửa và phục vụ nốt những bàn đang ăn (graceful), sau đó dọn dẹp (destroy beans). Chủ nhà cho tối đa một giờ (grace period), quá giờ là cắt điện (SIGKILL).

### 9.3. Vì sao thiết kế như vậy — trade-off

**Vì sao đóng connector (từ chối kết nối mới) thay vì tiếp tục nhận?** Vì nếu vẫn nhận request mới, sẽ không bao giờ có lúc "hết việc" để tắt; và một pod đang tắt không nên nhận thêm việc dài. Cái giá là phải có `preStop` để che khoảng trễ của load balancer, vì Spring không có cách nào biết khi nào load balancer cập nhật xong.

**Vì sao có timeout?** Vì một request treo (ví dụ gọi dịch vụ ngoài không có timeout) không được phép chặn việc tắt mãi mãi; đằng nào Kubernetes cũng sẽ SIGKILL. Timeout cho ứng dụng cơ hội tự dừng có trật tự, đóng pool và ghi nốt log, trước khi bị giết.

**Vì sao Boot 3.4 đổi mặc định sang graceful?** Vì gần như mọi ứng dụng chạy trên Kubernetes hay các nền tảng điều phối tương tự đều cần nó, và mặc định `immediate` cũ là nguyên nhân phổ biến của lỗi khi deploy. Cái giá là tắt chậm hơn khi có request dài (tối đa bằng timeout), điều không đáng kể trong test hay dev.

**Graceful shutdown không thay được idempotency.** Dù cấu hình hoàn hảo, SIGKILL, bị giết do hết bộ nhớ (OOM kill), hay node mất điện vẫn cắt ngang request. "Lệnh mất tích" trong 9.1 phải được giải quyết ở tầng thiết kế: gói cả nghiệp vụ trong một transaction để không bao giờ ghi một nửa, dùng **idempotency key** (mã duy nhất cho mỗi yêu cầu) để client retry an toàn mà không tạo lệnh trùng, và dùng mẫu outbox để phát sự kiện.

### 9.4. Khi chạy thật (production): lỗi hay gặp, triệu chứng, cách phát hiện, cách sửa

**Sự cố 1 (bài toán 9.1): lỗi 502 mỗi lần deploy.** Dấu hiệu nhận biết: lỗi tập trung đúng lúc rolling update, và log ứng dụng có dòng `Commencing graceful shutdown` ngay khi pod chuyển sang trạng thái Terminating (tức không có khoảng chờ nào trước SIGTERM). Cách sửa: thêm `preStop` ngủ 5 đến 10 giây, và đặt grace period đủ lớn.

**Sự cố 2: không bao giờ thấy log `Commencing graceful shutdown`, và pod luôn mất đúng 30 giây mới tắt.** Nguyên nhân kinh điển nằm ở Dockerfile. Nếu viết `ENTRYPOINT java -jar app.jar` (dạng **shell form**, không có ngoặc vuông), hoặc chạy qua script `start.sh` mà không có `exec`, thì process đầu tiên trong container (PID 1) là `sh` chứ không phải `java`. `sh` **không chuyển tiếp SIGTERM** cho JVM. JVM không biết mình sắp bị tắt; sau 30 giây (grace period mặc định) Kubernetes SIGKILL cả container, và không shutdown hook nào được chạy. Cách sửa: dùng exec form `ENTRYPOINT ["java", "-jar", "/app/app.jar"]`, hoặc viết `exec java ...` trong script để `java` thay chỗ shell. Kiểm tra bằng `kubectl exec <pod> -- ps -o pid,comm`: `java` phải là PID 1.

**Sự cố 3: log báo `Graceful shutdown aborted with one or more requests still active`.** Nghĩa là có request chạy lâu hơn `timeout-per-shutdown-phase`, ví dụ export file lớn, long polling, hay SSE (server đẩy sự kiện qua một kết nối mở lâu). Cách sửa: tăng timeout (kèm tăng grace period tương ứng), hoặc tách tác vụ dài ra một job nền có checkpoint để chạy tiếp được.

Một biến thể của sự cố này: task `@Async` hoặc task trong một `ExecutorService` tự tạo bị cắt ngang khi tắt, vì không ai chờ chúng. Với executor tự khai báo, dùng `ThreadPoolTaskExecutor` và đặt `setWaitForTasksToCompleteOnShutdown(true)` cùng `setAwaitTerminationSeconds(...)`. Với executor mặc định của Boot, đặt `spring.task.execution.shutdown.await-termination=true`.

### 9.5. Chuỗi follow-up interviewer hay hỏi tiếp

**Hỏi: `kill -9` thì graceful shutdown có chạy không?**
Đáp: Không. SIGKILL dừng process ngay lập tức ở tầng hệ điều hành, JVM không có cơ hội chạy shutdown hook nào. Graceful shutdown chỉ áp dụng khi process nhận SIGTERM, SIGINT (nhấn Ctrl+C), hoặc khi code gọi `context.close()` hay `SpringApplication.exit()`.

**Hỏi: Readiness chuyển `REFUSING_TRAFFIC` lúc shutdown có tác dụng gì, nếu connector cũng đóng ngay sau đó?**
Đáp: Trong mô hình Kubernetes chuẩn, việc gỡ pod khỏi Service đã được kích hoạt bởi chính việc xóa pod, không cần chờ readiness. Readiness `REFUSING` có ích cho các cơ chế khác dựa vào health check: load balancer nằm ngoài cluster, hay service discovery như Eureka hoặc Consul. Nó cũng có ích cho chính ứng dụng: một component có thể nghe `AvailabilityChangeEvent` để ngừng lấy việc mới từ queue. Nhưng vì nó không thay được việc gỡ khỏi định tuyến, bạn không thể bỏ `preStop` chỉ vì đã có readiness.

**Hỏi: Kafka consumer và scheduled job khi shutdown thì sao?**
Đáp: Listener container của Spring Kafka là một `SmartLifecycle`, nên được dừng trong bước dừng theo phase ở trên: nó ngừng poll message mới, chờ batch hiện tại xử lý xong, rồi commit offset (tùy cấu hình). Còn `@Scheduled` chạy trên `ThreadPoolTaskScheduler`, được shutdown ở bước hủy bean; tác vụ đang chạy có thể bị interrupt, trừ khi bạn cấu hình cho nó chờ. Dù sao, consumer vẫn nên được thiết kế idempotent để chịu được việc một message bị xử lý lại khi bị cắt ngang.

**Hỏi: `timeout-per-shutdown-phase` là tổng thời gian tắt?**
Đáp: Không. Đó là thời gian chờ **cho mỗi phase**. Nếu nhiều phase cùng phải chờ, tổng thời gian tắt có thể lớn hơn, chưa kể thời gian hủy bean. Vì vậy grace period của Kubernetes cần có khoảng dư, và tốt nhất là đo thời gian tắt thật trên môi trường staging.

**Hỏi: .NET có tương đương không?**
Đáp: Có. .NET có `IHostApplicationLifetime.ApplicationStopping` để nghe sự kiện bắt đầu tắt, và `HostOptions.ShutdownTimeout` (mặc định 30 giây từ .NET 6). Kestrel cũng ngừng nhận kết nối mới rồi chờ request đang chạy. Bài toán `preStop` trên Kubernetes thì giống hệt, vì nó nằm ngoài ứng dụng.

### 9.6. Trả lời mẫu

- **Bản 30 giây.** "Graceful shutdown, mặc định từ Boot 3.4, khi nhận SIGTERM sẽ chuyển readiness sang `REFUSING_TRAFFIC`, Tomcat đóng connector để ngừng nhận kết nối mới, chờ request đang chạy tối đa `timeout-per-shutdown-phase` (30 s), rồi hủy bean và đóng pool. Trên Kubernetes tôi thêm `preStop sleep` vài giây vì việc gỡ pod khỏi load balancer chạy song song với SIGTERM, và đặt `terminationGracePeriodSeconds` lớn hơn preStop cộng timeout."

- **Bản 2 phút.** "Lỗi 502 khi deploy thường do hai nguyên nhân. Thứ nhất là cuộc đua: Kubernetes gửi SIGTERM và gỡ pod khỏi EndpointSlice cùng lúc, nhưng kube-proxy và Ingress cần vài giây để cập nhật; nếu pod đóng connector ngay, request trong mấy giây đó bị từ chối. `preStop sleep 10` cho pod tiếp tục phục vụ trong lúc load balancer cập nhật, sau đó SIGTERM mới tới. Thứ hai là ứng dụng không tắt có trật tự: tôi bật `server.shutdown=graceful`, khi đó việc đóng context trước hết chuyển readiness sang `REFUSING`, rồi thành phần graceful của web server đóng connector và chờ request đang chạy tới timeout, log 'Graceful shutdown complete' hoặc 'aborted', rồi `@PreDestroy` và đóng Hikari. `terminationGracePeriodSeconds` phải lớn hơn preStop cộng timeout, nếu không SIGKILL cắt ngang. Một bẫy hay gặp là Dockerfile dùng shell form khiến `sh` là PID 1 và nuốt SIGTERM, JVM không bao giờ biết mình bị tắt. Cuối cùng, graceful không thay được idempotency: OOM kill hay mất node vẫn cắt request, nên nghiệp vụ quan trọng cần idempotency key và một transaction trọn vẹn."

📖 Bản full: [11.2. Graceful shutdown](../05-spring-boot/01-spring-boot-auto-config.md#112-graceful-shutdown)

---

## Các câu hỏi nhanh

**1. Spring Boot khác Spring Framework thế nào?**
Boot không phải một framework mới, mà là một lớp xây trên Spring Framework, mang sẵn các lựa chọn mặc định hợp lý ("opinionated"). Nó thêm năm thứ: auto-configuration dựa theo classpath và property; starter cùng BOM để quản lý phiên bản; web server nhúng để chạy bằng `java -jar`; cơ chế cấu hình từ bên ngoài (mục 5); và Actuator. Mọi bean Boot tạo ra đều là bean Spring bình thường, chỉ được đăng ký có điều kiện. Boot không sinh code, và luôn lùi lại khi bạn tự khai báo bean.

**2. Starter và BOM là gì?**
Starter là một dependency "gom", hầu như không có code, chỉ để kéo đúng bộ thư viện cho một tính năng. Ví dụ `spring-boot-starter-web` kéo Spring MVC, Jackson, Tomcat nhúng. Cơ chế phối hợp là: starter đưa thư viện lên classpath, và auto-config tương ứng thấy thư viện thì đăng ký bean. Còn BOM (bill of materials, ở đây là `spring-boot-dependencies`, dùng qua `spring-boot-starter-parent` hoặc import) chốt một bộ phiên bản thư viện đã được kiểm thử cùng nhau. Nhờ BOM, bạn khai báo dependency không cần ghi version, và tránh được `NoSuchMethodError` do hai thư viện lệch phiên bản. Lưu ý từ Boot 2.3, starter web không kèm Bean Validation nữa, phải thêm `spring-boot-starter-validation`.

**3. Vì sao class main phải đặt ở package gốc?**
Vì nhiều cơ chế lấy package của class main làm điểm bắt đầu. `@ComponentScan` trong `@SpringBootApplication` quét package đó và các package con. Việc quét entity JPA và repository Spring Data mặc định cũng bắt đầu từ đó (qua `@AutoConfigurationPackage`). Nếu đặt main ở `com.acme.order.app`, thì `com.acme.order.service` nằm ngoài phạm vi quét: bạn gặp `NoSuchBeanDefinitionException`, hoặc controller không được đăng ký và mọi request trả 404. Test cũng dựa vào vị trí này: `@SpringBootTest` và `@WebMvcTest` đi ngược lên các package cha để tìm class có `@SpringBootConfiguration`.

**4. Những thay đổi chính khi lên Boot 3?**
Thay đổi lớn nhất là chuyển từ Java EE sang **Jakarta EE 9/10**: các package `javax.persistence`, `javax.servlet`, `javax.validation`, `javax.annotation.PostConstruct` đổi thành `jakarta.*`. Package thuộc JDK như `javax.sql.DataSource` thì giữ nguyên. Hệ quả là mọi thư viện bên thứ ba cũng phải có bản dùng Jakarta. Ngoài ra:

- Java 17 là tối thiểu.
- Hibernate 6; Spring Security 6 bỏ `WebSecurityConfigurerAdapter`, thay bằng bean `SecurityFilterChain`.
- Auto-config chỉ được đăng ký qua file `.imports` (mục 1).
- Khớp URL có dấu `/` cuối bị tắt: `/orders/` không còn khớp `/orders`.
- Actuator che giá trị trong `env` và `configprops`.
- Observability chuyển sang Micrometer Observation và Micrometer Tracing (câu 6).

**5. Chiến lược migration Boot 2 → 3?**
Đi từng bước nhỏ. Đầu tiên lên Boot 2.7 mới nhất và xử lý hết cảnh báo deprecation; 2.7 là bước đệm, đã hỗ trợ file `.imports` và nhiều API mới. Lên Java 17 trong khi vẫn ở 2.7. Sau đó dùng OpenRewrite (recipe `UpgradeSpringBoot_3_0`) để tự động đổi `javax` sang `jakarta` và cập nhật API, kèm tạm thời `spring-boot-properties-migrator` để nó log ra các property đã đổi tên (ví dụ `spring.redis.*` thành `spring.data.redis.*`). Cuối cùng chạy toàn bộ test, và kiểm tra kỹ ba lỗi âm thầm, tức là không báo lỗi gì: URL có dấu `/` cuối, auto-config nội bộ còn nằm trong `spring.factories`, và HQL cùng cách sinh ID của Hibernate 6.

**6. Observability trong Boot 3 thay đổi thế nào?**
Spring Cloud Sleuth bị thay bằng **Micrometer Tracing**, có cầu nối sang Brave hoặc OpenTelemetry. Spring 6 gắn đo đạc vào code bằng **Observation API**, với ý tưởng một lần đo sinh ra cả metric (timer) lẫn span (một đoạn trong trace). Mặc định chỉ lấy mẫu 10% trace (`management.tracing.sampling.probability=0.1`), và trace được lan truyền giữa các service theo chuẩn W3C (header `traceparent`). `traceId` và `spanId` được đưa vào MDC để in ra trong log, nhờ vậy log, metric và trace nối được với nhau.

**7. Logging trong Boot: SLF4J, Logback và MDC?**
Code của bạn gọi SLF4J, một lớp giao diện chung (facade); Logback là thư viện thực thi mặc định đứng sau. Log từ các thư viện dùng JCL, JUL hay Log4j cũng được bắc cầu về SLF4J. Vài thói quen nên có: dùng placeholder `log.info("Order {}", id)` thay vì nối chuỗi; đặt exception ở tham số cuối để log in cả stack trace; cấu hình nâng cao trong `logback-spring.xml` (tên này mới dùng được `<springProfile>`).

MDC là một map gắn với thread (dựa trên **ThreadLocal**), dùng để đính `correlationId` hay `traceId` vào mọi dòng log của một request. Có hai bẫy. Một là phải xóa MDC trong `finally`, vì thread của Tomcat được tái sử dụng cho request sau. Hai là MDC không tự đi theo sang thread khác (`@Async`, `CompletableFuture`); cần `TaskDecorator` hoặc `ContextPropagatingTaskDecorator` (Boot 3.2+). Khác với .NET, nơi `BeginScope` dựa trên `AsyncLocal` nên tự đi theo `await`.

**8. Metric có tag `userId` làm Prometheus quá tải, vì sao?**
Vì mỗi tổ hợp giá trị tag là một time series riêng mà Prometheus phải lưu; một triệu user nghĩa là một triệu series cho mỗi metric. Đừng dùng `userId`, `orderId` hay URL thô làm tag. Hãy dùng tag có ít giá trị (loại khách hàng, sàn, URI template `/orders/{id}`), và để chi tiết của từng sự kiện cho log và trace. Có thể chặn từ gốc bằng `MeterFilter`, ví dụ `maximumAllowableTags`.

**9. `spring.jpa.open-in-view` là gì, vì sao nên tắt?**
Mặc định nó là `true`. Khi đó Boot đăng ký một interceptor giữ `EntityManager` mở suốt cả request, để lazy loading vẫn chạy được ngay cả lúc controller serialize object ra JSON. Boot in cảnh báo khi khởi động nếu bạn không đặt rõ giá trị. Có hai hệ quả xấu: query bị chạy ngầm ở ngoài tầng service, dễ sinh lỗi N+1; và connection DB có thể bị giữ lâu hơn cần thiết, góp phần làm cạn pool (sự cố 2 mục 7). Với REST API, nên đặt `false` và lấy đủ dữ liệu ngay trong service, bằng fetch join, entity graph hoặc DTO projection.

> 📎 **Để tra mã nguồn (không cần thuộc):** interceptor đó là `OpenEntityManagerInViewInterceptor`.

**10. Lazy initialization và các cách làm khởi động nhanh hơn?**
Luôn đo trước, bằng `BufferingApplicationStartup` và `/actuator/startup`. Sau đó có các hướng, từ dễ tới khó:

- Thu hẹp component scan, exclude các auto-config không dùng.
- Chuyển những warm-up không bắt buộc ra sau `ApplicationReadyEvent`.
- Bật `spring.main.lazy-initialization` cho môi trường dev (trên prod nó đẩy lỗi cấu hình sang request đầu tiên).
- Class Data Sharing (CDS: lưu sẵn dữ liệu class đã nạp để lần sau nạp nhanh hơn; Boot 3.3+ hỗ trợ giải nén jar để dùng CDS), CRaC (chụp lại trạng thái JVM đã khởi động và phục hồi), hoặc GraalVM native image (khởi động tính bằng mili giây, đổi lại build lâu và hạn chế reflection).

Trên Kubernetes, đừng quên CPU limit: đặt thấp quá thì khởi động chậm hẳn, vì nạp class và biên dịch JIT lúc đầu cần nhiều CPU.

**11. Danh sách (list) đặt ở nhiều nguồn có được gộp không?**
Không. Với `List`, nguồn ưu tiên cao hơn **thay toàn bộ** list: file prod khai báo `symbols: [VNM]` thì list chỉ còn đúng một phần tử, không cộng thêm vào list trong file chung. Với `Map` thì ngược lại, các key từ nhiều nguồn được **gộp**, key nào trùng thì nguồn ưu tiên cao thắng. Đây là chỗ hay gây bất ngờ khi tách cấu hình theo profile.

**12. `@SpringBootTest` và test slice (`@WebMvcTest`, `@DataJpaTest`) liên quan gì tới auto-config?**
`@SpringBootTest` dựng toàn bộ ứng dụng với mọi auto-config. Test slice thì chỉ dựng "một lát" của ứng dụng. Nó dùng `@ImportAutoConfiguration` để chỉ bật một tập auto-config liên quan; ví dụ `@WebMvcTest` có MVC, Jackson, validation nhưng không có DataSource. Nó cũng dùng một filter loại trừ để component scan chỉ lấy controller, advice, converter (filter này nằm sẵn trong `@ComponentScan` của `@SpringBootApplication`, xem đoạn mã ở bước 0 mục 1). Nhờ vậy test nhanh hơn và cô lập hơn; bean nằm ngoài lát đó phải được mock bằng `@MockitoBean`.

**13. Hai bean trùng tên thì sao?**
Boot mặc định đặt `spring.main.allow-bean-definition-overriding=false`, khác với Spring Framework thuần vốn cho phép. Vì vậy hai bean definition cùng tên làm ứng dụng không khởi động, với `BeanDefinitionOverrideException`, và FailureAnalyzer gợi ý đổi tên hoặc bật overriding. Đây là chủ đích: ngày trước, việc bean sau âm thầm ghi đè bean trước từng gây ra những lỗi rất khó tìm. Theo cùng tinh thần, từ Boot 2.6, vòng phụ thuộc giữa các bean (circular reference) cũng bị cấm mặc định (`spring.main.allow-circular-references=false`).

**14. Viết `EnvironmentPostProcessor` khi nào?**
Khi cần thêm hoặc sửa nguồn cấu hình **trước** khi context được tạo. Ví dụ: giải mã các property được lưu ở dạng mã hóa, hoặc nạp cấu hình từ một hệ thống nội bộ chưa có loader riêng. Nó chạy trong lúc xử lý `ApplicationEnvironmentPreparedEvent` (bước 2 mục 4), nên phải đăng ký trong `META-INF/spring.factories` với key `org.springframework.boot.env.EnvironmentPostProcessor`, vì lúc đó chưa có context để quét bean. Nếu bạn đang thêm một loại nguồn cấu hình hoàn toàn mới, Boot 2.4+ khuyến khích viết cặp `ConfigDataLocationResolver` và `ConfigDataLoader`, để người dùng nạp nó qua `spring.config.import` như mọi nguồn khác.

---

## Tự kiểm tra

Hãy tự trả lời thành tiếng từng câu, rồi mở mục tương ứng để đối chiếu.

1. Vì sao tự khai báo `DataSource` thì Boot không tạo thêm? Kể đúng thứ tự Spring xử lý cấu hình của bạn và auto-config, và vai trò của `DeferredImportSelector`. → [1.2](#12-bên-trong-hoạt-động-thế-nào--đi-từng-bước)
2. Từ file `.imports` tới danh sách auto-config cuối cùng, Boot lọc qua những bước nào? Vì sao có bước lọc bằng metadata mà không nạp class? → [1.2](#12-bên-trong-hoạt-động-thế-nào--đi-từng-bước)
3. Vì sao `@ConditionalOnMissingBean` trong cấu hình của app có thể tạo hai bean? Bạn đã thấy ví dụ nào? → [1.4](#14-khi-chạy-thật-production-lỗi-hay-gặp-triệu-chứng-cách-phát-hiện-cách-sửa)
4. Vì sao kiểu trả về của method `@Bean` phải khai báo cụ thể? → [1.3](#13-vì-sao-thiết-kế-như-vậy--trade-off)
5. Nâng Boot 3, thư viện nội bộ mất bean mà không có lỗi: vì sao, phát hiện bằng report thế nào? → [1.4](#14-khi-chạy-thật-production-lỗi-hay-gặp-triệu-chứng-cách-phát-hiện-cách-sửa)
6. Đọc một mục Negative match: "Ancestor did not match", "found different value", "did not find property" nghĩa là gì? → [2.2](#22-bên-trong-hoạt-động-thế-nào--đi-từng-bước)
7. Thêm dependency, mọi endpoint trả 401: chẩn đoán từng bước. → [2.4](#24-khi-chạy-thật-production-lỗi-hay-gặp-triệu-chứng-cách-phát-hiện-cách-sửa)
8. Thiết kế starter cho thư viện audit và ma trận test bằng `ApplicationContextRunner`. → [3.2](#32-bên-trong-hoạt-động-thế-nào--đi-từng-bước)
9. Kể các bước của `SpringApplication.run`, event nào phát ở đâu, logging được cấu hình lúc nào. → [4.2](#42-bên-trong-hoạt-động-thế-nào--đi-từng-bước)
10. Warm-up cache bắt buộc nên đặt ở `@PostConstruct`, runner hay `ApplicationReadyEvent`? Vì sao? → [4.2](#42-bên-trong-hoạt-động-thế-nào--đi-từng-bước)
11. Vì sao listener `ApplicationEnvironmentPreparedEvent` khai báo bằng `@Component` không chạy? → [4.4](#44-khi-chạy-thật-production-lỗi-hay-gặp-triệu-chứng-cách-phát-hiện-cách-sửa)
12. Thứ tự ưu tiên property, quy luật trong nhóm file, và cách tìm nguồn đang thắng. → [5.2](#52-bên-trong-hoạt-động-thế-nào--đi-từng-bước)
13. `oms.max-order-qty` viết thành biến môi trường thế nào? Dev .NET hay viết sai ra sao? → [5.2](#52-bên-trong-hoạt-động-thế-nào--đi-từng-bước)
14. Vì sao không được đặt `spring.profiles.active` trong `application-prod.yml`, và thay bằng gì? → [5.4](#54-khi-chạy-thật-production-lỗi-hay-gặp-triệu-chứng-cách-phát-hiện-cách-sửa)
15. Key gõ sai trong YAML: `@Value` và `@ConfigurationProperties` phản ứng khác nhau thế nào? → [6.2](#62-bên-trong-hoạt-động-thế-nào--đi-từng-bước)
16. `@Validated` có rồi mà không validate: hai nguyên nhân. → [6.4](#64-khi-chạy-thật-production-lỗi-hay-gặp-triệu-chứng-cách-phát-hiện-cách-sửa)
17. Tomcat quá tải: request chờ ở đâu, khi nào thật sự bị từ chối, `accept-count` dùng lúc nào? → [7.2](#72-bên-trong-hoạt-động-thế-nào--đi-từng-bước)
18. Dịch vụ phía sau chậm 5 giây, latency tăng vọt mà CPU thấp: chẩn đoán và sửa. → [7.4](#74-khi-chạy-thật-production-lỗi-hay-gặp-triệu-chứng-cách-phát-hiện-cách-sửa)
19. Liveness có nên kiểm tra DB không? Kể kịch bản cascading failure và cấu hình probe đúng. → [8.2](#82-bên-trong-hoạt-động-thế-nào--đi-từng-bước)
20. Lỗi 502 mỗi lần deploy: giải thích cuộc đua SIGTERM/load balancer, `preStop`, grace period, và bẫy PID 1. → [9.2](#92-bên-trong-hoạt-động-thế-nào--đi-từng-bước)
