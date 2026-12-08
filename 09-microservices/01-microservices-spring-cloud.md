# 09.1. Microservices & Spring Cloud

> Mức độ ưu tiên: ⭐⭐⭐ (rất hay hỏi ở vòng Senior) — Thời gian ôn đề xuất: 6–8 giờ

## Mục lục

- [Checklist kiến thức cần nắm](#checklist-kiến-thức-cần-nắm)
- [Phần 1: Monolith vs Microservices](#phần-1-monolith-vs-microservices)
- [Phần 2: Cách chia service — DDD Bounded Context](#phần-2-cách-chia-service--ddd-bounded-context)
- [Phần 3: Bản đồ Spring Cloud](#phần-3-bản-đồ-spring-cloud)
- [Phần 4: API Gateway — Spring Cloud Gateway](#phần-4-api-gateway--spring-cloud-gateway)
- [Phần 5: Service Discovery — Eureka và Kubernetes Service](#phần-5-service-discovery--eureka-và-kubernetes-service)
- [Phần 6: Config Server & externalized configuration](#phần-6-config-server--externalized-configuration)
- [Phần 7: Load balancing phía client & OpenFeign](#phần-7-load-balancing-phía-client--openfeign)
- [Phần 8: Resilience với Resilience4j](#phần-8-resilience-với-resilience4j)
- [Phần 9: Observability — tracing, logging, metrics](#phần-9-observability--tracing-logging-metrics)
- [Phần 10: Giao tiếp giữa service — sync vs async, REST vs gRPC](#phần-10-giao-tiếp-giữa-service--sync-vs-async-rest-vs-grpc)
- [Phần 11: API versioning](#phần-11-api-versioning)
- [Góc nhìn từ .NET](#góc-nhìn-từ-net)
- [Câu hỏi phỏng vấn thường gặp](#câu-hỏi-phỏng-vấn-thường-gặp)
- [Bẫy thường gặp & câu hỏi follow-up](#bẫy-thường-gặp--câu-hỏi-follow-up)
- [Bài tập thực hành](#bài-tập-thực-hành)
- [Tài liệu tham khảo](#tài-liệu-tham-khảo)

## Checklist kiến thức cần nắm

- [ ] Trình bày được trade-off giữa monolith và microservices, và nêu được ít nhất 4 trường hợp **không nên** dùng microservices.
- [ ] Giải thích được modular monolith là gì và vì sao nó thường là bước đi đúng trước khi tách microservices.
- [ ] Dùng được các khái niệm bounded context, ubiquitous language, context map để lập luận cách chia service.
- [ ] Giải thích được "database per service" và hệ quả của nó: không JOIN chéo service, phải chấp nhận eventual consistency.
- [ ] Cấu hình được route, predicate, filter trong Spring Cloud Gateway, và biết vì sao bản truyền thống chạy trên WebFlux/Netty nên không được viết code blocking trong filter.
- [ ] Phân biệt được client-side discovery (Eureka) và server-side discovery (Kubernetes Service, kube-proxy).
- [ ] Biết Spring Cloud Config Server, cách client nạp config bằng `spring.config.import`, và cách refresh config (`@RefreshScope`, Spring Cloud Bus) cùng rủi ro của nó.
- [ ] Biết Ribbon đã bị thay bằng Spring Cloud LoadBalancer, và `@LoadBalanced` làm gì với RestTemplate/WebClient/RestClient.
- [ ] Viết được một Feign client có timeout, error decoder và fallback hợp lý.
- [ ] Vẽ được state machine của circuit breaker (CLOSED, OPEN, HALF_OPEN) và giải thích được sliding window.
- [ ] Giải thích được retry + exponential backoff + jitter, và vì sao retry bắt buộc phải đi kèm idempotency.
- [ ] Phân biệt được rate limiter, bulkhead (semaphore và thread pool) và time limiter: mỗi cái bảo vệ khỏi điều gì.
- [ ] Biết thứ tự các decorator của Resilience4j trong Spring Boot và hệ quả của thứ tự đó.
- [ ] Biết Spring Cloud Sleuth không còn dùng được ở Boot 3, được thay bằng Micrometer Tracing + OpenTelemetry/Brave.
- [ ] Giải thích được trace id, span id, header W3C `traceparent`, MDC và correlation id.
- [ ] Biết các stack log/metric phổ biến (ELK/EFK, Prometheus + Grafana) và các bộ metric quan trọng (RED, USE).
- [ ] So sánh được sync và async, REST và gRPC, và biết khi nào chọn cái nào.
- [ ] Biết các chiến lược API versioning và các nguyên tắc giữ backward compatibility.

---

## Phần 1: Monolith vs Microservices

### 1.1. Bài toán: một ứng dụng lớn dần và bắt đầu "đau"

Giả sử công ty bạn có một hệ thống bán hàng viết bằng Spring Boot. Ban đầu chỉ có 5 dev, mọi thứ nằm trong một project: đặt hàng, kho, thanh toán, giao hàng. Build ra một file `shop.jar`, chạy một process, dùng một database PostgreSQL. Mọi thứ rất nhanh và đơn giản: module đặt hàng muốn trừ kho thì gọi thẳng `inventoryService.decrease(...)`, một method call bình thường trong cùng JVM, và bọc cả hai thao tác trong một `@Transactional` là xong.

Ba năm sau, công ty có 60 dev chia thành 8 team. Bắt đầu xuất hiện những cơn đau:
- Team thanh toán sửa một dòng code cũng phải chờ cả 8 team "đóng băng code" để release chung một lần mỗi hai tuần.
- Ngày Black Friday, chỉ module tìm kiếm sản phẩm bị quá tải, nhưng muốn scale thì phải nhân bản cả khối `shop.jar` nặng 300 MB.
- Một lỗi memory leak trong module xuất báo cáo làm sập luôn cả chức năng đặt hàng, vì chúng chạy chung một process.

Đây là lúc người ta bắt đầu nói tới microservices.

### 1.2. Định nghĩa: hai kiểu kiến trúc

**Monolith** (kiến trúc "khối liền") là ứng dụng mà toàn bộ chức năng được đóng gói thành **một đơn vị triển khai duy nhất** (một file jar/war), chạy trong một process và thường dùng chung một database. Các module gọi nhau bằng method call trong cùng JVM, nhanh cỡ nano giây và không bao giờ "rớt mạng".

**Microservices** là cách chia hệ thống thành nhiều service nhỏ. Mỗi service:
1. **Deploy độc lập**: team thanh toán có thể release `payment-service` lúc 3 giờ chiều mà không cần hỏi ai.
2. **Sở hữu dữ liệu riêng**: `payment-service` có database riêng, service khác không được đọc thẳng bảng của nó.
3. **Giao tiếp qua mạng**: bằng HTTP, gRPC hoặc message broker (Kafka, RabbitMQ).
4. **Được tổ chức quanh một năng lực nghiệp vụ** (**business capability**), ví dụ "thanh toán", "giao hàng", chứ không phải quanh một tầng kỹ thuật.

Từ khóa quan trọng nhất của microservices **không phải là "nhỏ"** mà là **independently deployable** (triển khai độc lập được). Nếu muốn deploy service A mà bắt buộc phải deploy cùng service B, thì bạn đang có một **distributed monolith** (monolith phân tán): vẫn phải release đồng bộ như monolith, nhưng lại gánh thêm toàn bộ chi phí của hệ phân tán. Đó là kết quả tệ hơn cả monolith.

> 💡 **Hình dung đời thường**: monolith giống một **nhà hàng nhỏ** nơi một bếp làm hết mọi món. Ra lệnh cho nhau chỉ cần nói một câu, rất nhanh. Microservices giống một **khu ẩm thực** với nhiều quầy riêng: quầy phở, quầy cơm, quầy nước. Mỗi quầy tự mở cửa, tự đóng cửa, tự nhập nguyên liệu (dữ liệu riêng). Muốn phối hợp thì phải gửi phiếu qua lại (gọi qua mạng), chậm hơn và có thể thất lạc phiếu. Đổi lại, quầy phở đông khách thì chỉ cần thêm người cho quầy phở.

### 1.3. Trade-off: được gì và mất gì

Mỗi lợi ích của microservices đều đi kèm một cái giá. Hãy đi qua từng cặp quan trọng nhất.

**Scale.** Với monolith, bạn chỉ có thể scale cả khối. Với microservices, bạn scale riêng service đang nóng (ví dụ `search-service` chạy 20 instance, `report-service` chạy 1). Nhưng lưu ý: monolith stateless vẫn scale ngang tốt sau load balancer. Lợi ích thật là scale *có chọn lọc*, không phải "monolith không scale được".

**Transaction.** Trong monolith, đặt hàng và trừ kho nằm trong một database, một `@Transactional` là đủ để đảm bảo ACID (hoặc cả hai cùng thành công, hoặc cả hai cùng rollback). Khi tách thành `order-service` và `inventory-service` với hai database riêng, không còn transaction chung nữa. Bạn phải dùng **Saga**, **Outbox** và chấp nhận **eventual consistency** (dữ liệu sẽ nhất quán *sau một khoảng thời gian*, chứ không ngay lập tức). Phần này được giải thích kỹ ở file `02-messaging-distributed-transaction.md`.

**Gọi giữa các module.** Method call trong JVM mất vài nano giây và không bao giờ lỗi vì mạng. Network call mất vài mili giây, có thể timeout, có thể bị lỗi giữa chừng mà bạn không biết bên kia đã xử lý xong chưa. Đây là nguồn gốc của cả Phần 8 (resilience).

**Tổ chức team.** **Conway's law** (định luật Conway) phát biểu rằng kiến trúc hệ thống sẽ phản ánh cấu trúc giao tiếp của tổ chức. Microservices hợp với nhiều team độc lập, mỗi team sở hữu vài service. Với một team 5 người, chia 20 service chỉ tạo thêm việc.

**Debug và test.** Monolith có stack trace đầy đủ, integration test dễ. Microservices cần **distributed tracing** để biết request đi qua những đâu, và cần **contract test** để đảm bảo service này không làm vỡ service kia.

Bảng tóm tắt để ôn nhanh:

| Tiêu chí | Monolith | Microservices |
|---|---|---|
| Độ phức tạp vận hành | Thấp: một artifact, một pipeline | Cao: N pipeline, discovery, tracing, có thể cả service mesh |
| Tốc độ phát triển giai đoạn đầu | Nhanh vì không phải dựng hạ tầng | Chậm vì phải dựng gateway, discovery, CI/CD cho từng service |
| Scale | Phải scale cả khối | Scale riêng từng service đang nóng |
| Transaction | ACID cục bộ, `@Transactional` là đủ | Phân tán: cần Saga, Outbox, chấp nhận eventual consistency |
| Gọi giữa module | Method call, cỡ nano giây, không lỗi mạng | Network call, cỡ mili giây, có thể lỗi hoặc timeout |
| Refactor xuyên module | Dễ, IDE đổi tên một phát là xong | Khó, phải thương lượng contract giữa các team và versioning |
| Độc lập công nghệ | Một stack chung | Mỗi service có thể dùng stack khác |
| Cô lập lỗi | Một memory leak có thể sập cả ứng dụng | Cô lập tốt hơn, nếu có cơ chế resilience |
| Tổ chức team | Hợp team nhỏ | Hợp nhiều team độc lập (Conway's law) |
| Testing | Integration test dễ | Cần contract test, môi trường test phức tạp |
| Debug | Có stack trace đầy đủ | Cần distributed tracing |

Một tài liệu kinh điển nên nhắc khi phỏng vấn là "**8 fallacies of distributed computing**" (8 ngộ nhận về hệ phân tán): mạng luôn tin cậy, độ trễ bằng 0, băng thông vô hạn, mạng an toàn, topology không đổi, chỉ có một admin, chi phí truyền tải bằng 0, mạng đồng nhất. Mỗi ngộ nhận này sẽ "cắn" bạn khi chuyển từ monolith sang microservices.

### 1.4. Khi nào KHÔNG nên dùng microservices

Đây là câu senior hay bị hỏi. Trả lời "luôn nên dùng microservices" là điểm trừ lớn, vì nó cho thấy bạn chưa từng trả giá cho hệ phân tán. Các trường hợp nên tránh:

1. **Team nhỏ** (dưới khoảng 10–15 dev). Chi phí vận hành vượt quá lợi ích. Martin Fowler gọi khoản chi phí phụ trội này là "**Microservice Premium**".
2. **Domain chưa rõ ràng** (startup, sản phẩm mới). Nếu vẽ sai ranh giới service, sửa lại rất đắt vì phải di chuyển dữ liệu và thay đổi contract giữa các team. Fowler khuyên "**MonolithFirst**": bắt đầu bằng monolith, tách sau khi đã hiểu domain.
3. **Chưa có nền tảng DevOps**: chưa có CI/CD tự động, chưa có container orchestration, chưa có log tập trung và monitoring. Khi đó đừng làm, vì bạn sẽ không vận hành nổi 20 service.
4. **Yêu cầu nhất quán mạnh (strong consistency) xuyên nhiều thực thể**, ví dụ lõi hệ thống kế toán. Chia ra sẽ buộc phải dùng Saga rất phức tạp cho những thứ vốn chỉ cần một transaction.
5. **Yêu cầu độ trễ cực thấp**: mỗi bước nhảy mạng (hop) thêm độ trễ và thêm một điểm có thể lỗi.
6. **Lý do là "vì công nghệ đang hot"** hoặc "để CV đẹp".

### 1.5. Modular Monolith: con đường ở giữa

**Bài toán.** Nếu không tách microservices thì có phải chấp nhận một "cục bùn lớn" (big ball of mud), nơi module nào cũng gọi lung tung vào module khác không? Không. Có một lựa chọn ở giữa.

**Modular monolith** là ứng dụng vẫn **deploy thành một đơn vị duy nhất**, nhưng code bên trong được chia thành các **module có ranh giới rõ ràng**. Mỗi module chỉ lộ ra một API công khai (một interface/facade hoặc event), và **không được truy cập trực tiếp vào bảng dữ liệu của module khác**.

```
order-app.jar
├── order/        (API công khai: OrderFacade; nội bộ: entity, repository)
├── inventory/    (API công khai: InventoryFacade)
├── payment/
└── shared/       (chỉ chứa vài kiểu dữ liệu chung tối thiểu)
```

Ranh giới "trên giấy" thì ai cũng vẽ được, nhưng sau vài tháng sẽ có người lén import class nội bộ của module khác. Vì vậy cần **ép buộc** ranh giới bằng công cụ. Trong Java có các cách:

1. **Package-private**: class nội bộ không để `public`, chỉ facade là `public`. Code ở package khác không thể dùng class nội bộ.
2. **Maven/Gradle multi-module**: module `order` đơn giản là không khai báo dependency tới `inventory-internal`, nên không compile được nếu import nhầm.
3. **JPMS** (Java Platform Module System, file `module-info.java`): chỉ `exports` những package được phép dùng.
4. **ArchUnit**: thư viện viết *test kiến trúc*, ví dụ "class trong `..order..` không được phụ thuộc `..inventory.internal..`". Vi phạm thì test fail, build fail.
5. **Spring Modulith**: dự án chính thức của Spring. Nó coi mỗi package con trực tiếp của package gốc là một module, kiểm tra cấu trúc module, cung cấp `@ApplicationModuleListener` để các module giao tiếp qua event, và có **event publication registry** (lưu event bền vững vào DB, giống outbox nhưng trong cùng process) để event không bị mất khi ứng dụng sập.

```java
// Test kiến trúc với Spring Modulith:
// build sẽ fail nếu có module phụ thuộc vòng, hoặc module này truy cập class nội bộ của module kia
class ModularityTests {
    @Test
    void verifyModularity() {
        ApplicationModules.of(OrderApplication.class).verify();
    }
}
```

Lợi ích của modular monolith: bạn **giữ được ACID** (vẫn một database, vẫn `@Transactional`), refactor vẫn dễ, và khi thật sự cần tách một module ra thành service thì ranh giới đã sẵn sàng.

> 💡 **Liên hệ .NET**: trong .NET bạn làm điều tương tự bằng cách chia solution thành nhiều project và kiểm soát project reference, dùng `internal` (gần giống package-private nhưng theo assembly), và viết test kiến trúc bằng NetArchTest hoặc ArchUnitNET.

### 1.6. Strangler Fig: di chuyển dần từ monolith

**Bài toán.** Bạn có monolith 10 năm tuổi và quyết định tách. Viết lại toàn bộ từ đầu ("big bang rewrite") gần như luôn thất bại: mất 2 năm, trong lúc đó nghiệp vụ cũ vẫn thay đổi, và ngày chuyển đổi là một canh bạc.

**Ý tưởng.** **Strangler Fig** (cây đa bóp cổ, một loài cây mọc bám quanh cây chủ rồi dần thay thế nó) là cách tách *từng phần một*. Bạn đặt một gateway/proxy trước monolith, rồi viết lại từng chức năng thành service mới và chuyển route dần dần:

```
            ┌────────────── API Gateway / Proxy ──────────────┐
 Client ──▶ │  /orders/**  ──▶ order-service (mới)            │
            │  /**         ──▶ legacy monolith                │
            └─────────────────────────────────────────────────┘
```

Giải thích sơ đồ: mọi request của client đi vào gateway. Những đường dẫn bắt đầu bằng `/orders/` đã được viết lại, nên gateway chuyển chúng sang `order-service` mới. Tất cả các đường dẫn còn lại vẫn đi vào monolith cũ. Mỗi sprint, bạn chuyển thêm một nhóm route. Đến khi monolith không còn route nào, bạn tắt nó đi.

Đi kèm thường có **Anti-Corruption Layer** (ACL, "lớp chống ô nhiễm"): một lớp adapter dịch mô hình dữ liệu của hệ thống cũ sang mô hình mới, để những thiết kế lỗi thời của monolith không "lây" sang service mới.

**Khi phỏng vấn, trả lời gọn như sau:** *"Đặc điểm cốt lõi của microservices là triển khai độc lập và mỗi service sở hữu dữ liệu riêng, chứ không phải kích thước nhỏ. Đổi lại, ta phải trả giá bằng độ phức tạp vận hành, lỗi mạng và mất transaction ACID xuyên service. Tôi không chọn microservices khi team nhỏ, domain chưa rõ hoặc chưa có nền tảng DevOps; khi đó modular monolith với ranh giới được ép bằng Spring Modulith hoặc ArchUnit là lựa chọn tốt hơn. Khi cần tách, tôi dùng Strangler Fig để chuyển route dần thay vì viết lại toàn bộ."*

---

## Phần 2: Cách chia service — DDD Bounded Context

### 2.1. Bài toán: chia sai thì đắt hơn không chia

Một team mới chuyển sang microservices thường chia theo tầng kỹ thuật, kiểu `user-db-service`, `validation-service`, `notification-service`. Kết quả: thêm một trường "mã giảm giá" vào đơn hàng phải sửa cả ba service, deploy cả ba cùng lúc. Đó chính là distributed monolith.

Câu hỏi đúng là: **ranh giới service nên nằm ở đâu?** Công cụ tốt nhất để trả lời là **DDD** (Domain-Driven Design, thiết kế hướng nghiệp vụ), cụ thể là khái niệm bounded context.

### 2.2. Bounded context và ubiquitous language

Hãy xét từ "Product" (sản phẩm) trong một công ty thương mại điện tử:
- Với **team Catalog**, Product là mô tả, hình ảnh, giá niêm yết.
- Với **team Inventory**, Product là mã SKU và số lượng tồn ở từng kho.
- Với **team Shipping**, Product là cân nặng và kích thước để tính phí vận chuyển.

Nếu cố tạo một class `Product` chung cho cả ba, class đó sẽ phình ra 50 field, và mỗi lần team này sửa thì team kia lo vỡ.

**Bounded context** (ngữ cảnh có ranh giới) là một vùng mà bên trong nó, một mô hình (model) và một bộ từ vựng có **nghĩa nhất quán**. Catalog, Inventory, Shipping là ba bounded context khác nhau, mỗi context có class `Product` riêng, chỉ chứa những gì context đó cần. **Không chia sẻ entity `Product` chung.**

**Ubiquitous language** (ngôn ngữ chung) là bộ từ vựng mà dev và người làm nghiệp vụ **trong cùng một context** dùng chung, cả khi nói chuyện lẫn khi đặt tên trong code. Trong context Shipping, nếu nghiệp vụ nói "kiện hàng" thì code có class `Parcel`, không phải `Item` hay `Box`.

### 2.3. Nguyên tắc chia service

1. **Chia theo năng lực nghiệp vụ, không theo tầng kỹ thuật.** Sai: `user-db-service`, `validation-service`. Đúng: `ordering`, `billing`, `shipping`, `catalog`.
2. **Một bounded context thường tương ứng với một service** (đôi khi vài service). Ngược lại, **một service không nên trải ra nhiều bounded context**.
3. **High cohesion, loose coupling** (gắn kết cao bên trong, phụ thuộc lỏng bên ngoài): những thứ hay thay đổi cùng nhau nên nằm cùng một service.
4. **Database per service**: mỗi service sở hữu dữ liệu của mình, service khác chỉ truy cập qua API hoặc event. Nếu hai service đọc chung một bảng, đó là **coupling ẩn**: đổi tên một cột là vỡ service kia, và bạn mất khả năng deploy độc lập.
5. **Không có kích thước chuẩn.** Không có con số "bao nhiêu dòng code là một microservice". Ranh giới do nghiệp vụ quyết định.

> ⚠️ "Database per service" không nhất thiết là mỗi service một database server. Mức tối thiểu chấp nhận được là mỗi service một **schema riêng với user DB riêng** trên cùng server (để tiết kiệm chi phí), miễn là không service nào truy cập chéo vào schema của service khác.

### 2.4. Context Map: các context quan hệ với nhau thế nào

Các bounded context không sống cô lập; chúng phải trao đổi dữ liệu. **Context map** là bản đồ mô tả mối quan hệ giữa các context. Một vài kiểu quan hệ cần biết:

- **Customer–Supplier**: context phía trên (**upstream**, nơi cung cấp dữ liệu) phục vụ context phía dưới (**downstream**, nơi tiêu thụ). Upstream có cân nhắc nhu cầu của downstream khi thay đổi API.
- **Conformist**: downstream chấp nhận dùng nguyên mô hình của upstream, không dịch gì cả. Thường xảy ra khi upstream là hệ thống lớn không quan tâm tới bạn.
- **Anti-Corruption Layer (ACL)**: downstream viết một lớp adapter để dịch mô hình của upstream sang mô hình của mình, giữ cho mô hình nội bộ sạch sẽ.
- **Open Host Service / Published Language**: upstream công bố một API hoặc định dạng chuẩn, ví dụ schema event được version hóa, để nhiều downstream cùng dùng.
- **Shared Kernel**: hai context chia sẻ một phần mô hình nhỏ. Cần cẩn thận vì làm tăng coupling.
- **Separate Ways**: hai context không tích hợp gì với nhau.

| Pattern | Ý nghĩa ngắn |
|---|---|
| Customer–Supplier | Upstream cung cấp, downstream yêu cầu; upstream có tính tới nhu cầu của downstream |
| Conformist | Downstream chấp nhận nguyên mô hình của upstream |
| Anti-Corruption Layer | Downstream dịch mô hình của upstream sang mô hình của mình qua một adapter |
| Open Host Service / Published Language | Upstream công bố API hoặc định dạng chuẩn (ví dụ schema event) |
| Shared Kernel | Hai context dùng chung một phần mô hình nhỏ, phải cẩn thận vì tăng coupling |
| Separate Ways | Hai context không tích hợp |

### 2.5. Dấu hiệu bạn đã chia sai

- Hai service **luôn phải deploy cùng nhau**.
- Một request của người dùng gây ra chuỗi 5–6 call đồng bộ qua lại giữa các service (gọi là **chatty**, "nói nhiều").
- Service A thường xuyên cần dữ liệu của B để làm bất kỳ việc gì. Khi đó có thể nên gộp A và B, hoặc để A giữ một bản sao dữ liệu cần thiết (đồng bộ qua event).
- Thay đổi một tính năng phải sửa nhiều service.

**Khi phỏng vấn, trả lời gọn như sau:** *"Tôi chia service theo bounded context của DDD, tức là theo năng lực nghiệp vụ, không theo tầng kỹ thuật. Mỗi context có mô hình và ngôn ngữ riêng, nên Product của Catalog và Product của Inventory là hai class khác nhau. Mỗi service sở hữu dữ liệu riêng, service khác chỉ đi qua API hoặc event. Dấu hiệu chia sai là các service phải deploy cùng nhau hoặc gọi nhau đồng bộ liên tục; khi đó tôi xem xét gộp lại hoặc replicate dữ liệu qua event."*

---

## Phần 3: Bản đồ Spring Cloud

### 3.1. Bài toán: những vấn đề chỉ xuất hiện khi hệ thống phân tán

Khi chỉ có một monolith, bạn không cần quan tâm tới những câu hỏi sau. Nhưng khi có 20 service, chúng xuất hiện ngay:
1. Client gọi vào đâu? Không lẽ client phải biết địa chỉ của 20 service? (cần **API Gateway**)
2. `order-service` muốn gọi `payment-service`, nhưng `payment-service` đang chạy 3 instance với IP thay đổi liên tục. Gọi IP nào? (cần **service discovery** và **load balancing**)
3. 20 service, mỗi service 3 môi trường. Quản lý config ở đâu? (cần **config tập trung**)
4. `payment-service` chậm thì `order-service` có bị kéo sập theo không? (cần **circuit breaker**, **retry**, **timeout**)
5. Một request đi qua 6 service và bị chậm. Chậm ở đâu? (cần **distributed tracing**)

**Spring Cloud** là tập hợp các dự án con của Spring, mỗi dự án giải quyết một trong các vấn đề trên.

### 3.2. Release train và BOM

Spring Cloud có rất nhiều dự án con, mỗi dự án có version riêng. Để bạn không phải tự dò version nào hợp với version nào, Spring Cloud phát hành theo **release train**: một "chuyến tàu" gom các version tương thích với nhau, đặt tên theo năm (2022.0 "Kilburn", 2023.0 "Leyton", 2024.0 "Moorgate"...). Mỗi train tương thích với một dải version Spring Boot.

Bạn luôn import **BOM** (Bill of Materials, file pom chỉ chứa danh sách version) của train, rồi khai báo các starter mà không cần ghi version:

```xml
<dependencyManagement>
  <dependencies>
    <dependency>
      <groupId>org.springframework.cloud</groupId>
      <artifactId>spring-cloud-dependencies</artifactId>
      <version>${spring-cloud.version}</version> <!-- ví dụ 2023.0.x cho Boot 3.2/3.3 -->
      <type>pom</type>
      <scope>import</scope>
    </dependency>
  </dependencies>
</dependencyManagement>
```

> ⚠️ Luôn kiểm tra bảng tương thích Boot/Cloud trên trang spring.io/projects/spring-cloud. Dùng sai cặp version Boot và Cloud là lỗi khởi động rất hay gặp (ứng dụng báo lỗi kiểu `ClassNotFoundException` hoặc không tương thích ngay lúc start).

> 💡 **Liên hệ .NET**: BOM giống như cơ chế **Central Package Management** (`Directory.Packages.props`) của NuGet: một chỗ khai báo version cho cả nhóm package.

### 3.3. Bản đồ: vấn đề nào, dùng gì

| Vấn đề | Spring Cloud / thư viện | Lựa chọn thay thế khi chạy trên Kubernetes |
|---|---|---|
| API Gateway | Spring Cloud Gateway | Ingress (NGINX), Gateway API, Istio |
| Service discovery | Eureka, Consul, Zookeeper | Kubernetes Service + DNS (CoreDNS) |
| Config tập trung | Spring Cloud Config Server | ConfigMap/Secret, Spring Cloud Kubernetes |
| Load balancing phía client | Spring Cloud LoadBalancer | kube-proxy, service mesh |
| HTTP client khai báo bằng interface | OpenFeign | Vẫn dùng, hoặc HTTP Interface (`@HttpExchange`) |
| Circuit breaker | Spring Cloud CircuitBreaker + Resilience4j | Istio outlier detection |
| Tracing | Micrometer Tracing | Vẫn dùng, kèm OpenTelemetry Collector |
| Trừu tượng hóa messaging | Spring Cloud Stream | Không có tương đương trực tiếp |

Cột cuối cùng quan trọng: khi chạy trên Kubernetes, nhiều vấn đề đã được nền tảng giải quyết, nên bạn không cần toàn bộ Spring Cloud. Ví dụ Kubernetes đã có discovery qua DNS, nên Eureka thường thừa (xem Phần 5.4).

### 3.4. Những thay đổi lịch sử cần biết

Interviewer hay hỏi để kiểm tra kiến thức của bạn có cập nhật không:
- Bộ thư viện Netflix gồm **Hystrix** (circuit breaker), **Ribbon** (load balancer phía client) và **Zuul 1** (gateway) đã chuyển sang chế độ bảo trì và **bị loại khỏi Spring Cloud từ train 2020.0**. Chúng được thay lần lượt bằng **Resilience4j**, **Spring Cloud LoadBalancer** và **Spring Cloud Gateway**.
- **Spring Cloud Sleuth** (tracing) không hỗ trợ Spring Boot 3; được thay bằng **Micrometer Tracing**.
- **Eureka** (cũng của Netflix) thì **vẫn được duy trì** trong Spring Cloud Netflix.

Nếu trong phỏng vấn bạn đề xuất Hystrix hay Zuul cho dự án mới, interviewer sẽ đánh giá kiến thức của bạn đã cũ.

**Khi phỏng vấn, trả lời gọn như sau:** *"Spring Cloud là tập các dự án giải quyết bài toán hệ phân tán: Gateway cho điểm vào, Eureka hoặc Kubernetes DNS cho discovery, Config Server cho config tập trung, LoadBalancer và OpenFeign cho gọi service, Resilience4j cho circuit breaker, Micrometer Tracing cho tracing. Bộ Netflix Hystrix, Ribbon, Zuul đã bị loại từ train 2020.0, còn Sleuth không chạy với Boot 3. Trên Kubernetes tôi chỉ dùng những phần nền tảng chưa có, thường là Gateway, Feign hoặc HTTP Interface, Resilience4j và Micrometer."*

---

## Phần 4: API Gateway — Spring Cloud Gateway

### 4.1. Bài toán: client không nên biết 20 địa chỉ

Giả sử app mobile cần hiển thị màn hình "chi tiết đơn hàng". Không có gateway, app phải tự gọi `order-service`, `payment-service`, `shipping-service` ở ba địa chỉ khác nhau, và mỗi service phải tự kiểm tra JWT, tự cấu hình CORS, tự giới hạn tần suất gọi. Khi bạn tách `order-service` thành hai service, bạn phải phát hành lại app mobile. Rất tệ.

**API Gateway** là **một điểm vào duy nhất** đứng trước tất cả các service. Client chỉ biết một địa chỉ, ví dụ `https://api.shop.com`. Gateway nhìn đường dẫn và chuyển (route) request tới service nội bộ phù hợp.

Ngoài routing, gateway là nơi hợp lý để đặt các **cross-cutting concern** (những việc chung cho mọi request):
- **Xác thực**: validate JWT một lần ở cửa.
- **Rate limiting**: giới hạn mỗi user bao nhiêu request mỗi giây.
- CORS, viết lại request/response, ghi log, gắn **correlation id** (id để nối log của một request qua nhiều service).
- **Ẩn cấu trúc nội bộ**: client không biết phía sau có bao nhiêu service.
- **Gom API**: pattern **BFF** (Backend For Frontend) là mỗi loại client (web, mobile) có một gateway riêng, trả về đúng dữ liệu client đó cần.

> ⚠️ Gateway **không nên** chứa business logic. Một gateway "béo", chứa đủ thứ quy tắc nghiệp vụ, sẽ trở thành một monolith mới mà mọi team đều phải sửa. Thêm nữa, gateway là điểm lỗi duy nhất (single point of failure), nên phải chạy nhiều instance.

> 💡 **Hình dung đời thường**: gateway giống **quầy lễ tân của tòa nhà văn phòng**. Khách chỉ cần biết địa chỉ tòa nhà. Lễ tân kiểm tra giấy tờ (xác thực), không cho một người vào quá nhiều lần (rate limit), rồi chỉ đường lên đúng tầng (routing). Nhưng lễ tân không làm hộ công việc của các phòng ban (không chứa business logic).

### 4.2. Kiến trúc của Spring Cloud Gateway

Spring Cloud Gateway bản truyền thống được xây trên **Spring WebFlux + Reactor Netty**, tức là mô hình **non-blocking**. Nói nôm na: thay vì mỗi request giữ riêng một thread trong suốt thời gian chờ service phía sau trả lời (như Tomcat), Netty dùng một số ít thread gọi là **event loop** để xử lý hàng nghìn request. Khi một request phải chờ, thread không đứng chờ mà chuyển sang làm việc khác.

Hệ quả thực tế rất quan trọng:
1. **Không thêm `spring-boot-starter-web`** (Servlet/Tomcat) vào cùng project với gateway. Hai mô hình xung đột và ứng dụng sẽ lỗi khi khởi động.
2. **Không gọi code blocking trong filter**, ví dụ JDBC, `RestTemplate`, hay `.block()`. Vì chỉ có vài thread event loop, một filter chặn thread 200 ms sẽ làm nghẽn hàng trăm request khác.
3. Từ Spring Cloud 2023.0 có thêm biến thể **Gateway Server MVC** chạy trên Servlet (hợp với virtual threads của Java 21). Tuy vậy biến thể WebFlux vẫn phổ biến nhất.

Luồng xử lý một request:

```
Request ─▶ Gateway Handler Mapping ─▶ Filter chain (pre) ─▶ Proxy tới service ─▶ Filter chain (post) ─▶ Response
           (tìm route có predicate khớp)
```

Giải thích từng bước:
1. Request đi vào **Gateway Handler Mapping**. Thành phần này duyệt danh sách route, tìm route có predicate khớp với request (ví dụ đường dẫn bắt đầu bằng `/api/orders/`).
2. Request đi qua chuỗi filter ở **pha "pre"** (trước khi gửi đi): thêm header, kiểm tra rate limit, bỏ bớt tiền tố đường dẫn...
3. Gateway gửi (proxy) request tới service đích.
4. Response quay về và đi qua chuỗi filter ở **pha "post"**: thêm header vào response, ghi log thời gian...
5. Response trả về client.

Ba khái niệm cần nắm:
- **Route**: một quy tắc định tuyến, gồm id, URI đích, danh sách predicate và danh sách filter.
- **Predicate**: điều kiện để request khớp với route, ví dụ `Path`, `Host`, `Method`, `Header`, `Query`, `After` (sau thời điểm), `Weight` (chia traffic theo tỉ lệ, dùng cho canary).
- **Filter**: đoạn xử lý request/response. Có hai loại: `GatewayFilter` áp dụng cho một route cụ thể, và `GlobalFilter` áp dụng cho mọi route.

> 💡 **Liên hệ .NET**: Spring Cloud Gateway tương đương **YARP** (Yet Another Reverse Proxy) hoặc Ocelot. Filter của gateway giống middleware của ASP.NET Core, nhưng phải viết theo kiểu reactive với `Mono`/`Flux` chứ không phải `async/await`.

### 4.3. Cấu hình route bằng YAML

```yaml
spring:
  cloud:
    gateway:
      routes:
        - id: order-service
          uri: lb://order-service          # lb:// = tra tên trong discovery, rồi chọn instance qua Spring Cloud LoadBalancer
          predicates:
            - Path=/api/orders/**
          filters:
            - StripPrefix=1                 # bỏ đoạn đầu "/api" trước khi forward
            - name: CircuitBreaker
              args:
                name: orderCB
                fallbackUri: forward:/fallback/orders
            - name: RequestRateLimiter      # dùng Redis, thuật toán token bucket
              args:
                redis-rate-limiter.replenishRate: 100   # số token nạp thêm mỗi giây
                redis-rate-limiter.burstCapacity: 200   # dung lượng tối đa của bucket
                key-resolver: "#{@userKeyResolver}"
            - name: Retry
              args:
                retries: 3
                methods: GET                # chỉ retry method idempotent
                statuses: BAD_GATEWAY,SERVICE_UNAVAILABLE
```

Đọc cấu hình trên theo một request cụ thể `GET /api/orders/42`:
1. Predicate `Path=/api/orders/**` khớp, nên route `order-service` được chọn.
2. `StripPrefix=1` bỏ đoạn đầu tiên của đường dẫn, request gửi đi thành `/orders/42`.
3. `RequestRateLimiter` kiểm tra trong Redis xem user này còn token không. Thuật toán **token bucket** hình dung như một xô chứa tối đa 200 token, mỗi giây được nạp thêm 100 token; mỗi request lấy đi một token; hết token thì request bị từ chối với HTTP 429. Nhờ dung lượng xô lớn hơn tốc độ nạp, user có thể "bùng nổ" ngắn hạn tới 200 request.
4. `uri: lb://order-service` nghĩa là gateway hỏi discovery xem `order-service` có những instance nào, rồi chọn một instance để gửi.
5. Nếu service trả 502 hoặc 503, filter `Retry` thử lại tối đa 3 lần, nhưng chỉ với `GET` vì `GET` là idempotent (gọi nhiều lần không gây tác dụng phụ).
6. Nếu circuit breaker `orderCB` đang mở, request được chuyển sang `/fallback/orders` thay vì gọi service.

> ⚠️ Tên property phụ thuộc phiên bản: từ Spring Cloud 2025.0, prefix được tổ chức lại thành `spring.cloud.gateway.server.webflux.*` (prefix cũ vẫn hoạt động nhưng có cảnh báo deprecated). Ở các train 2022.0–2024.0, prefix là `spring.cloud.gateway.*` như ví dụ trên.

### 4.4. Viết GlobalFilter thêm correlation id

Tình huống: bạn muốn mọi request đi vào hệ thống đều có một header `X-Correlation-Id`, để khi tra log có thể nối log của tất cả service liên quan tới cùng một request. Nếu client đã gửi id thì dùng lại, nếu chưa thì gateway sinh mới.

```java
@Component
public class CorrelationIdFilter implements GlobalFilter, Ordered {
    private static final String HEADER = "X-Correlation-Id";

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        // Lấy correlation id client gửi lên, nếu không có thì sinh mới
        String cid = Optional.ofNullable(exchange.getRequest().getHeaders().getFirst(HEADER))
                .orElse(UUID.randomUUID().toString());

        // Request trong WebFlux là bất biến, muốn thêm header phải "mutate" ra bản mới
        ServerHttpRequest mutated = exchange.getRequest().mutate()
                .header(HEADER, cid)          // forward xuống service phía sau
                .build();

        return chain.filter(exchange.mutate().request(mutated).build())
                // .then(...) chạy SAU KHI chuỗi filter và service đã xử lý xong: đây là pha "post"
                .then(Mono.fromRunnable(() ->
                        // trả correlation id về client để họ báo lỗi kèm id, ta tra log dễ dàng
                        exchange.getResponse().getHeaders().add(HEADER, cid)));
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE;   // chạy đầu tiên, để các filter sau đều thấy header
    }
}

@Configuration
class RateLimitConfig {
    // Rate limit theo user. Ở đây lấy từ header cho đơn giản; thực tế nên lấy từ JWT principal
    @Bean
    KeyResolver userKeyResolver() {
        return exchange -> Mono.justOrEmpty(exchange.getRequest().getHeaders().getFirst("X-User-Id"))
                .defaultIfEmpty("anonymous");
    }
}
```

Kết quả: client gọi không kèm header sẽ nhận về response có `X-Correlation-Id: 3f2a...`; mọi service phía sau đều nhận được cùng giá trị đó trong request. `KeyResolver` quyết định "bucket" của rate limiter: mỗi giá trị `X-User-Id` có một xô token riêng, còn request không có header thì dùng chung xô `anonymous`.

### 4.5. Gateway và bảo mật

Pattern phổ biến:
1. Gateway đóng vai **OAuth2 Resource Server**: nó validate JWT bằng bộ khóa công khai (**JWKS**) lấy từ Authorization Server như Keycloak.
2. Nếu gateway đóng vai OAuth2 client (ví dụ đăng nhập kiểu BFF), filter `TokenRelay` chuyển tiếp access token xuống service phía sau.
3. Service phía sau **vẫn nên validate token** lần nữa. Đây là nguyên tắc **zero-trust**: không tin tưởng mù quáng rằng request đã vào được mạng nội bộ thì là hợp lệ.

**Khi phỏng vấn, trả lời gọn như sau:** *"API Gateway là điểm vào duy nhất, lo routing và các việc chung như xác thực JWT, rate limiting, CORS, correlation id, nhưng không chứa business logic. Spring Cloud Gateway bản truyền thống chạy trên WebFlux và Netty, nên tuyệt đối không được gọi code blocking trong filter vì sẽ làm nghẽn event loop. Một route gồm predicate để khớp request và filter để biến đổi request, response. Gateway phải chạy nhiều instance vì là điểm lỗi duy nhất, và service phía sau vẫn nên validate token theo nguyên tắc zero-trust."*

---

## Phần 5: Service Discovery — Eureka và Kubernetes Service

### 5.1. Bài toán: địa chỉ của service thay đổi liên tục

Trong monolith hay hệ thống cũ, bạn ghi cứng địa chỉ `http://10.0.1.15:8080` vào file config. Trong môi trường cloud thì không làm vậy được:
- `payment-service` được autoscale từ 2 lên 6 instance lúc cao điểm, rồi giảm về 2.
- Container bị restart và nhận IP mới.
- Instance chết thì cần bị loại khỏi danh sách ngay.

**Service discovery** giải quyết bài toán này bằng một **registry** (sổ đăng ký): một nơi lưu "tên service → danh sách các instance đang sống". Thay vì biết IP, `order-service` chỉ cần biết tên `payment-service`.

> 💡 **Hình dung đời thường**: registry giống **danh bạ nội bộ của công ty**. Nhân viên mới vào thì ghi tên vào danh bạ (register), nghỉ việc thì bị xóa. Bạn muốn gọi "phòng kế toán" thì tra danh bạ chứ không cần nhớ số máy lẻ của từng người.

### 5.2. Hai kiểu: client-side và server-side discovery

Có hai cách tổ chức, khác nhau ở chỗ **ai** là người chọn instance:

```
Client-side (Eureka):
  order-service ──(1) hỏi registry──▶ Eureka Server
                ◀─(2) danh sách IP──
                ──(3) tự chọn instance (LoadBalancer) và gọi trực tiếp──▶ payment-service#2

Server-side (Kubernetes):
  order-service ──▶ http://payment-service (DNS → ClusterIP) ──kube-proxy/iptables/IPVS──▶ pod bất kỳ
```

**Client-side discovery (Eureka)**, đi theo sơ đồ trên:
1. `order-service` hỏi Eureka Server: "`payment-service` đang có những instance nào?"
2. Eureka trả về danh sách IP:port.
3. Thư viện load balancer **nằm ngay trong `order-service`** tự chọn một instance (ví dụ theo round-robin) và gọi thẳng tới instance đó.

**Server-side discovery (Kubernetes)**:
1. `order-service` chỉ gọi `http://payment-service`, không biết gì thêm.
2. DNS của cluster (CoreDNS) phân giải tên này ra một IP ảo gọi là **ClusterIP**.
3. **kube-proxy** trên mỗi node (dùng iptables hoặc IPVS) chuyển kết nối tới một pod bất kỳ đang ở trạng thái sẵn sàng. Logic chọn instance nằm ở **hạ tầng**, ứng dụng không cần thư viện gì.

| | Client-side (Eureka) | Server-side (K8s Service) |
|---|---|---|
| Ai chọn instance | Thư viện nằm trong ứng dụng | Hạ tầng (kube-proxy) |
| Phụ thuộc ngôn ngữ | Mỗi ngôn ngữ cần một client library | Không phụ thuộc, ứng dụng chỉ gọi tên DNS |
| Thuật toán load balancing | Linh hoạt: theo zone, theo trọng số... | Đơn giản, thường ngẫu nhiên hoặc round-robin ở mức connection |
| Thành phần phải vận hành | Phải tự chạy cụm Eureka Server | Có sẵn trong Kubernetes |

### 5.3. Eureka hoạt động thế nào

Vòng đời của một instance trong Eureka:
1. **Register**: khi `payment-service` khởi động, nó tự đăng ký tên và địa chỉ của mình với Eureka Server.
2. **Heartbeat (renew)**: cứ mặc định **30 giây** một lần, instance gửi "tôi còn sống" tới server.
3. **Evict**: nếu server không nhận được heartbeat trong khoảng **lease expiration**, mặc định **90 giây**, nó xóa instance khỏi registry.
4. **Client cache**: mỗi client giữ một bản sao registry trong bộ nhớ và **lấy phần thay đổi (delta) mỗi 30 giây**.

Hệ quả của bước 3 và 4: từ lúc một instance chết đến lúc mọi client biết, có thể mất tới vài chục giây hoặc hơn. Trong khoảng đó client vẫn có thể gọi vào instance đã chết. Vì vậy **vẫn bắt buộc phải có retry và circuit breaker**, discovery không thay thế được chúng.

**Self-preservation mode** (chế độ tự bảo vệ): nếu số heartbeat nhận được đột ngột giảm dưới một ngưỡng (mặc định 85% so với kỳ vọng), Eureka **ngừng evict** instance. Lý do: khi rất nhiều instance cùng "biến mất" một lúc, khả năng cao là mạng giữa Eureka và các instance gặp sự cố, chứ không phải tất cả instance cùng chết. Xóa hết lúc đó sẽ làm cả hệ thống không gọi được nhau.

Điều này cho thấy Eureka chọn **AP** trong định lý **CAP** (khi có phân mảnh mạng, hệ thống phân tán phải chọn giữa nhất quán *Consistency* và sẵn sàng *Availability*): Eureka thà trả về danh sách hơi cũ còn hơn không trả gì.

```java
@SpringBootApplication
@EnableEurekaServer       // biến ứng dụng này thành Eureka Server
public class DiscoveryServerApplication { ... }
```

```yaml
# Phía client: chỉ cần thêm starter spring-cloud-starter-netflix-eureka-client
spring:
  application:
    name: order-service          # tên này chính là tên được đăng ký trong registry
eureka:
  client:
    service-url:
      defaultZone: http://eureka1:8761/eureka/,http://eureka2:8761/eureka/   # cụm 2 server
  instance:
    prefer-ip-address: true      # đăng ký bằng IP thay vì hostname
```

**Nếu Eureka Server chết thì sao?** Client vẫn dùng registry đã cache trong bộ nhớ, nên vẫn gọi được các instance đã biết. Chỉ là instance mới khởi động sẽ không đăng ký được và không ai biết tới nó. Vì vậy production chạy cụm nhiều Eureka Server, chúng sao chép registry cho nhau (**peer replication**).

### 5.4. Trên Kubernetes có cần Eureka không?

Thường là **không**. Kubernetes Service cùng CoreDNS đã cung cấp discovery, và **readiness probe** (kiểm tra pod đã sẵn sàng nhận traffic chưa) quyết định pod nào được nhận request. Nếu thêm Eureka, bạn có **hai nguồn sự thật** về việc instance nào còn khỏe, và chúng có thể mâu thuẫn nhau.

Nếu vẫn muốn code dùng `DiscoveryClient` của Spring, có thể dùng **Spring Cloud Kubernetes** để nó đọc trực tiếp từ Kubernetes API.

Lý do hợp lý để giữ Eureka:
- Hệ thống **hybrid**: một phần chạy ngoài Kubernetes (VM, on-premise).
- Cần load balancing phía client tinh vi mà kube-proxy không làm được (theo zone, theo trọng số).

**Khi phỏng vấn, trả lời gọn như sau:** *"Service discovery là registry ánh xạ tên service sang danh sách instance đang sống. Eureka là client-side discovery: instance tự đăng ký và gửi heartbeat 30 giây một lần, server xóa instance sau 90 giây không có heartbeat, client cache registry và tự chọn instance. Eureka thiên về AP và có self-preservation để không xóa nhầm khi lỗi mạng. Trên Kubernetes tôi thường dùng Service và DNS, discovery phía server, nên không cần Eureka trừ khi hệ thống hybrid."*

---

## Phần 6: Config Server & externalized configuration

### 6.1. Bài toán: 20 service × 3 môi trường = 60 file config

Mỗi service có `application.yml` cho dev, staging, prod. Muốn đổi URL của Kafka cho cả hệ thống, bạn phải sửa 20 repo và build lại 20 artifact. Muốn biết ai đổi timeout của `payment-service` hôm qua thì không có lịch sử.

**Externalized configuration** (cấu hình đặt bên ngoài) là nguyên tắc tách config ra khỏi artifact: cùng một file jar chạy được ở mọi môi trường, chỉ khác config được nạp vào. Đây là một trong **12-factor app** (12 nguyên tắc xây ứng dụng cloud-native).

### 6.2. Spring Cloud Config Server

**Spring Cloud Config Server** là một service trung tâm phục vụ config cho các service khác. Config được lưu ở một **backend**, phổ biến nhất là một Git repo (cũng hỗ trợ Vault, JDBC, filesystem). Lưu trong Git cho bạn lịch sử thay đổi, review qua pull request, và rollback dễ dàng.

Client lấy config theo bộ ba `{application}/{profile}/{label}`: tên ứng dụng, profile (dev/prod), và label (thường là nhánh Git).

```java
@SpringBootApplication
@EnableConfigServer
public class ConfigServerApplication { ... }
```

```yaml
# Config Server: đọc config từ Git repo
spring:
  cloud:
    config:
      server:
        git:
          uri: https://git.example.com/config-repo
          default-label: main
```

```yaml
# Client (Boot 2.4+ / Boot 3): dùng spring.config.import, KHÔNG còn bootstrap.yml mặc định
spring:
  application:
    name: order-service
  config:
    import: "optional:configserver:http://config-server:8888"
```

Với cấu hình client trên, khi `order-service` khởi động với profile `prod`, nó hỏi Config Server và nhận về nội dung các file như `order-service-prod.yml`, `order-service.yml`, `application.yml` trong repo. Tiền tố `optional:` nghĩa là nếu Config Server không phản hồi thì ứng dụng vẫn khởi động bằng config cục bộ, thay vì báo lỗi.

> ⚠️ Khác biệt phiên bản: Spring Boot 2.3 trở về trước dùng file `bootstrap.yml` (một "bootstrap context" được nạp trước context chính để lấy config từ server). Từ Boot 2.4, cách khuyến nghị là `spring.config.import`. Muốn dùng lại kiểu bootstrap cũ phải thêm dependency `spring-cloud-starter-bootstrap`.

### 6.3. Refresh config không cần restart

**Bài toán**: bạn muốn tăng `read-timeout` của `payment-service` từ 2 giây lên 3 giây ngay lập tức, không muốn restart.

Spring Cloud cung cấp cơ chế refresh:
1. Bạn commit thay đổi vào Git repo config.
2. Gọi `POST /actuator/refresh` vào một instance. Spring tải lại `Environment` (tập hợp các property).
3. Các bean `@ConfigurationProperties` được **gán lại giá trị** (rebind) theo config mới.
4. Các bean được đánh dấu **`@RefreshScope`** bị hủy. Thực ra thứ được inject vào chỗ khác là một proxy; bean thật phía sau proxy sẽ được tạo lại ở lần truy cập kế tiếp, với giá trị config mới.
5. Để không phải gọi refresh vào từng instance, dùng **Spring Cloud Bus** (truyền sự kiện qua Kafka hoặc RabbitMQ): gọi `POST /actuator/busrefresh` một lần, sự kiện refresh được phát tới mọi instance.

```java
@RestController
@RefreshScope   // bean này được tạo lại sau khi refresh, nên đọc được giá trị mới
class PricingController {
    @Value("${pricing.discount-percent}")
    private int discountPercent;
}
```

> ⚠️ Refresh **không** thay đổi được mọi thứ. Ví dụ kích thước connection pool của `DataSource` đã được khởi tạo thì không đổi theo. Ngoài ra, trong lúc sự kiện đang lan truyền, các instance có thể chạy với config khác nhau, và một config sai được áp dụng tức thì cho cả cụm. Vì vậy nhiều team chọn **immutable config**: đổi config đồng nghĩa với rolling restart, dễ kiểm soát và dễ rollback hơn.

> 💡 **Liên hệ .NET**: `@ConfigurationProperties` gần với Options pattern (`IOptions<T>`), còn khả năng reload gần với `IOptionsMonitor<T>` / `IOptionsSnapshot<T>` khi provider hỗ trợ reload. Azure App Configuration đóng vai trò tương tự Config Server.

### 6.4. Secrets

**Không bao giờ để secret (mật khẩu, API key) dạng plain text trong Git.** Các lựa chọn:
- **HashiCorp Vault**, tích hợp qua Spring Cloud Vault.
- **Kubernetes Secret**, kết hợp External Secrets Operator hoặc Sealed Secrets để không lưu secret thô trong Git.
- **Secret manager của cloud** (AWS Secrets Manager, Azure Key Vault, GCP Secret Manager).
- Config Server hỗ trợ lưu giá trị mã hóa dạng `{cipher}...`, server giải mã trước khi trả cho client.

**Khi phỏng vấn, trả lời gọn như sau:** *"Config Server phục vụ config tập trung, thường từ một Git repo nên có lịch sử và review. Từ Boot 2.4, client nạp config bằng `spring.config.import` thay cho `bootstrap.yml`. Refresh nóng làm được qua `/actuator/refresh` hoặc Spring Cloud Bus, khi đó `@ConfigurationProperties` được rebind và bean `@RefreshScope` được tạo lại. Nhưng refresh không đổi được mọi thứ và dễ gây trạng thái không nhất quán, nên tôi thường ưu tiên immutable config với rolling restart. Secret thì để ở Vault hoặc secret manager, không để trong Git."*

---

## Phần 7: Load balancing phía client & OpenFeign

### 7.1. Bài toán: gọi service khác bằng tên

Discovery cho bạn danh sách instance. Nhưng ai sẽ chọn instance nào để gọi, và làm sao viết code gọi HTTP gọn gàng? Đây là việc của hai thành phần: **Spring Cloud LoadBalancer** (chọn instance) và **OpenFeign** hoặc **HTTP Interface** (viết client gọn).

### 7.2. Spring Cloud LoadBalancer và `@LoadBalanced`

**Spring Cloud LoadBalancer** là thư viện load balancing phía client, thay thế Ribbon. Thuật toán mặc định là **round-robin** (lần lượt từng instance); ngoài ra có `RandomLoadBalancer`, hỗ trợ ưu tiên cùng zone, kiểm tra sức khỏe, và cache danh sách instance (với production nên dùng Caffeine cache thay cho cache mặc định).

Cách dùng: đánh dấu builder của HTTP client bằng `@LoadBalanced`. Khi đó Spring gắn thêm một interceptor vào client. Interceptor này nhìn thấy URL `http://payment-service/payments`, hiểu `payment-service` là **tên service chứ không phải hostname**, hỏi discovery lấy danh sách instance, chọn một instance, rồi thay thành `http://10.0.3.7:8080/payments` trước khi gửi.

```java
@Configuration
class HttpClientConfig {
    // @LoadBalanced: interceptor thay "http://payment-service" bằng IP:port của một instance thật
    @Bean
    @LoadBalanced
    RestClient.Builder restClientBuilder() {     // RestClient có từ Spring Framework 6.1 (Boot 3.2)
        return RestClient.builder();
    }

    @Bean
    @LoadBalanced
    WebClient.Builder webClientBuilder() {
        return WebClient.builder();
    }
}

@Service
class PaymentGateway {
    private final RestClient client;

    PaymentGateway(RestClient.Builder builder) {          // inject builder đã @LoadBalanced
        this.client = builder.baseUrl("http://payment-service").build();
    }

    PaymentResponse charge(PaymentRequest req) {
        return client.post().uri("/payments").body(req).retrieve().body(PaymentResponse.class);
    }
}
```

> ⚠️ Nếu bạn tự tạo client bằng `RestClient.create()` hoặc `new RestTemplate()`, client đó **không** có interceptor của `@LoadBalanced`, và cũng **không** có tracing/metrics tự động của Spring Boot (xem Phần 9). Luôn inject builder do Spring cung cấp.

### 7.3. OpenFeign: khai báo interface, Spring lo phần còn lại

**Bài toán.** Code gọi HTTP bằng tay lặp đi lặp lại: dựng URL, gắn header, serialize body, kiểm tra status, deserialize response. **OpenFeign** là **declarative HTTP client** (HTTP client khai báo): bạn chỉ viết một interface với các annotation giống Spring MVC, Spring tự sinh phần cài đặt.

**Cơ chế bên trong, từng bước:**
1. `@EnableFeignClients` quét các interface có `@FeignClient` và đăng ký một factory bean cho mỗi interface.
2. Factory bean tạo ra một **JDK dynamic proxy** cài đặt interface đó (proxy là object do Java sinh lúc runtime, chặn mọi lời gọi method).
3. Khi bạn gọi `inventoryClient.getStock("SKU-1")`, proxy đọc annotation `@GetMapping("/inventory/{sku}")` và `@PathVariable` để dựng request `GET /inventory/SKU-1`.
4. Body được encode bằng `HttpMessageConverter` của Spring (thường là Jackson sang JSON).
5. Tên `inventory-service` được đưa qua Spring Cloud LoadBalancer để chọn instance.
6. Request được gửi bằng HTTP client bên dưới, response được decode về `InventoryDto`.

```java
@SpringBootApplication
@EnableFeignClients
public class OrderApplication { ... }

@FeignClient(name = "inventory-service",               // tên trong discovery, tự tích hợp LoadBalancer
             fallbackFactory = InventoryFallbackFactory.class)
public interface InventoryClient {
    @GetMapping("/inventory/{sku}")
    InventoryDto getStock(@PathVariable("sku") String sku);

    @PostMapping("/inventory/reservations")
    ReservationDto reserve(@RequestBody ReserveRequest request,
                           @RequestHeader("Idempotency-Key") String idempotencyKey);
}

@Component
class InventoryFallbackFactory implements FallbackFactory<InventoryClient> {
    @Override
    public InventoryClient create(Throwable cause) {   // nhận được nguyên nhân lỗi, tiện log và phân loại
        return new InventoryClient() {
            @Override
            public InventoryDto getStock(String sku) {
                // Fallback cho thao tác ĐỌC: trả giá trị "không rõ" thay vì làm sập cả luồng
                return InventoryDto.unknown(sku);
            }
            @Override
            public ReservationDto reserve(ReserveRequest r, String key) {
                // Fallback cho thao tác GHI: KHÔNG giả vờ thành công, ném lỗi nghiệp vụ rõ ràng
                throw new InventoryUnavailableException(cause);
            }
        };
    }
}
```

Hãy chú ý sự khác biệt giữa hai fallback. Với thao tác đọc tồn kho, trả "không rõ" là chấp nhận được: giao diện có thể hiển thị "liên hệ để biết tình trạng hàng". Nhưng với thao tác giữ hàng, nếu fallback trả về "giữ hàng thành công" trong khi thực tế không giữ được, bạn sẽ bán món hàng không có thật. Fallback cho thao tác ghi phải báo lỗi rõ ràng.

```yaml
spring:
  cloud:
    openfeign:
      circuitbreaker:
        enabled: true              # phải bật thì fallback mới hoạt động (dùng Spring Cloud CircuitBreaker)
      client:
        config:
          default:                 # áp dụng cho mọi Feign client
            connect-timeout: 2000
            read-timeout: 3000
          inventory-service:       # ghi đè riêng cho client này
            read-timeout: 1500
            logger-level: basic
```

Những điểm cần nhớ về Feign:
- Feign **mặc định không retry** (`Retryer.NEVER_RETRY`), trừ khi bạn cấu hình một `Retryer` khác.
- Viết một **`ErrorDecoder`** tùy biến để chuyển HTTP 4xx/5xx thành exception nghiệp vụ có ý nghĩa (ví dụ 404 thành `ProductNotFoundException`).
- Lỗi kinh điển ở các bản cũ: viết `@PathVariable` không kèm tên (`@PathVariable String sku`) khi code không được compile với cờ `-parameters`, nên Feign không biết tên tham số là gì. Ghi rõ `@PathVariable("sku")` là an toàn nhất.

> 💡 **Liên hệ .NET**: OpenFeign gần như y hệt thư viện **Refit**: khai báo interface kèm attribute `[Get("/inventory/{sku}")]`, thư viện sinh phần cài đặt. Cũng có thể so với typed client của `HttpClientFactory`.

### 7.4. HTTP Interface: lựa chọn cho dự án mới

Spring Cloud OpenFeign đã chuyển sang trạng thái **feature-complete** (chỉ sửa lỗi, không thêm tính năng mới). Spring khuyến nghị cân nhắc **HTTP Interface** (`@HttpExchange`) có sẵn trong Spring Framework 6 cho dự án mới. Ý tưởng giống hệt Feign nhưng là tính năng lõi của Spring, chạy trên `RestClient` hoặc `WebClient`:

```java
public interface InventoryApi {
    @GetExchange("/inventory/{sku}")
    InventoryDto getStock(@PathVariable String sku);
}

@Bean
InventoryApi inventoryApi(RestClient.Builder lbBuilder) {   // builder đã @LoadBalanced
    RestClient rc = lbBuilder.baseUrl("http://inventory-service").build();
    return HttpServiceProxyFactory.builderFor(RestClientAdapter.create(rc))
            .build().createClient(InventoryApi.class);
}
```

Khác với Feign, HTTP Interface không tự tích hợp circuit breaker hay fallback qua annotation trên interface; bạn bọc thêm bằng Resilience4j ở tầng service (Phần 8).

**Khi phỏng vấn, trả lời gọn như sau:** *"Spring Cloud LoadBalancer thay Ribbon, chọn instance theo round-robin mặc định. Đánh dấu builder của RestClient hay WebClient bằng `@LoadBalanced` thì interceptor sẽ thay tên service bằng địa chỉ instance thật. OpenFeign cho phép khai báo interface với annotation kiểu Spring MVC, Spring tạo JDK dynamic proxy dựng request, chọn instance và decode response. Feign mặc định không retry, cần cấu hình timeout và error decoder; fallback cho thao tác ghi không được giả vờ thành công. Với dự án mới tôi cân nhắc HTTP Interface của Spring 6 vì OpenFeign đã feature-complete."*

---

## Phần 8: Resilience với Resilience4j

> Đây là phần được hỏi nhiều nhất trong chủ đề microservices ở vòng senior. Interviewer thường hỏi "service B chậm thì service A bị gì, bạn làm gì?", rồi đào sâu vào circuit breaker, retry, bulkhead.

### 8.1. Bài toán: cascading failure, một service chậm kéo sập cả hệ thống

Xét chuỗi gọi đồng bộ:

```
Client ─▶ A ─▶ B ─▶ C (đột nhiên chậm 30 giây mỗi request)
```

Giả sử C bị chậm (DB của C bị khóa bảng chẳng hạn) và A, B không cấu hình timeout. Diễn biến:
1. Mỗi request từ B gọi sang C phải chờ 30 giây. Trong lúc chờ, một thread của B bị giữ.
2. B có thread pool 200 thread (Tomcat mặc định). Sau vài giây, cả 200 thread đều đang chờ C. Request mới vào B phải xếp hàng, B trở nên chậm.
3. Bây giờ đến lượt A: thread của A chờ B, pool của A cạn dần, A cũng chậm.
4. Người dùng thấy toàn bộ hệ thống treo, dù chỉ có C gặp sự cố.

Hiện tượng lỗi lan dây chuyền này gọi là **cascading failure**. Một điểm phản trực giác: **service chậm còn nguy hiểm hơn service chết**. Service chết thì kết nối bị từ chối ngay, caller nhận lỗi trong vài mili giây và giải phóng thread. Service chậm thì giữ thread của caller rất lâu.

> 💡 **Hình dung đời thường**: hình dung một **quầy giao dịch ngân hàng có 10 nhân viên**. Mỗi nhân viên phải gọi điện sang hội sở để xác minh. Hội sở bỗng nghe máy rất chậm, mỗi cuộc gọi 30 phút. Chỉ sau vài phút, cả 10 nhân viên đều cầm máy chờ, hàng khách dài ra tận cửa, dù ngân hàng chẳng có sự cố gì. Các cơ chế resilience là những quy tắc kiểu "chờ quá 1 phút thì cúp máy" (timeout), "hội sở lỗi liên tục thì tạm ngưng gọi" (circuit breaker), "tối đa 3 nhân viên được gọi hội sở cùng lúc" (bulkhead).

**Resilience4j** là thư viện resilience phổ biến nhất trong hệ sinh thái Spring hiện nay. Nó nhẹ, theo phong cách functional, các module tách rời nhau: `CircuitBreaker`, `Retry`, `RateLimiter`, `Bulkhead`, `TimeLimiter`, `Cache`. Bản 1.x phụ thuộc thư viện Vavr; bản 2.x yêu cầu Java 17 và gần như không phụ thuộc thư viện ngoài.

> 💡 **Liên hệ .NET**: Resilience4j tương đương **Polly** (hoặc `Microsoft.Extensions.Http.Resilience`, xây trên Polly v8). Các khái niệm map gần như 1-1: retry, circuit breaker, timeout, rate limiter, bulkhead (Polly gọi là concurrency limiter).

### 8.2. Circuit Breaker

**Ý tưởng.** Nếu biết chắc C đang lỗi, thì gọi tiếp vào C chỉ tốn thời gian của mình và làm C khó hồi phục hơn. Tốt hơn là **fail fast**: từ chối ngay lập tức, trả lỗi hoặc fallback trong vài micro giây, rồi thỉnh thoảng thử lại xem C đã khỏe chưa.

Tên gọi lấy từ **cầu dao điện**: khi dòng điện quá tải, cầu dao "nhảy" để ngắt mạch, bảo vệ thiết bị. Sau khi sửa xong, bạn đóng cầu dao lại.

**Cơ chế: một máy trạng thái (state machine) với ba trạng thái chính.**

```
            failure rate >= threshold
   ┌────────┐  (trong sliding window)   ┌──────┐
   │ CLOSED │ ────────────────────────▶ │ OPEN │  ← mọi call bị từ chối ngay
   └────────┘                           └──────┘    (CallNotPermittedException)
       ▲                                    │
       │ các call thử thành công            │ hết waitDurationInOpenState
       │ (failure rate < threshold)         ▼
       │                              ┌───────────┐
       └───────────────────────────── │ HALF_OPEN │ cho phép N call thử
                                      └───────────┘
                     các call thử thất bại ──▶ quay lại OPEN
```

Đi theo sơ đồ từng bước:
1. **CLOSED** (mạch đóng, trạng thái bình thường): mọi call được đi qua. Circuit breaker ghi lại kết quả của từng call (thành công, thất bại, chậm) vào một **sliding window** (cửa sổ trượt chứa các call gần nhất).
2. Khi **tỉ lệ lỗi** trong cửa sổ vượt ngưỡng `failureRateThreshold` (ví dụ 50%), mạch chuyển sang **OPEN**.
3. **OPEN** (mạch mở): mọi call bị từ chối ngay, không hề gọi xuống C, và ném `CallNotPermittedException`. Nếu có fallback, fallback chạy. C được "nghỉ ngơi" để hồi phục.
4. Sau thời gian `waitDurationInOpenState` (ví dụ 10 giây), mạch chuyển sang **HALF_OPEN** (mạch nửa mở).
5. **HALF_OPEN**: chỉ cho phép một số lượng nhỏ call thử (`permittedNumberOfCallsInHalfOpenState`, ví dụ 3). Nếu tỉ lệ lỗi của các call thử dưới ngưỡng, mạch quay về **CLOSED**. Nếu vẫn lỗi, mạch quay lại **OPEN** và chờ thêm một chu kỳ.

Ngoài ba trạng thái chính, Resilience4j có thêm các trạng thái đặc biệt: `DISABLED` (luôn cho qua, không ghi nhận), `FORCED_OPEN` (luôn từ chối, dùng khi vận hành muốn chủ động ngắt), `METRICS_ONLY` (chỉ ghi số liệu, không bao giờ mở mạch).

**Các tham số quan trọng, và vì sao cần chúng:**

- **Sliding window**: có hai loại. `COUNT_BASED` tính trên N call gần nhất (ví dụ 20 call). `TIME_BASED` tính trên các call trong N giây gần nhất. Count-based dễ hiểu; time-based hợp với lưu lượng thay đổi mạnh.
- **`minimumNumberOfCalls`**: chưa đủ số call tối thiểu thì chưa tính tỉ lệ lỗi. Không có tham số này, call đầu tiên trong ngày bị lỗi sẽ cho tỉ lệ 1/1 = 100% và mạch mở ngay, rất vô lý.
- **`slowCallRateThreshold` + `slowCallDurationThreshold`**: call chạy lâu hơn `slowCallDurationThreshold` (ví dụ 2 giây) được tính là "call chậm". Khi tỉ lệ call chậm vượt ngưỡng, mạch cũng mở. Tham số này chính là thứ bảo vệ bạn khỏi kịch bản "service chậm" ở 8.1, vốn không ném lỗi nên không làm tăng tỉ lệ lỗi.
- **`recordExceptions` / `ignoreExceptions`**: quyết định exception nào được tính là lỗi. **Lỗi nghiệp vụ** (400, validation sai, hết hàng) không có nghĩa là C bị hỏng, nên **không được làm mở mạch**. Chỉ tính lỗi hạ tầng: timeout, 5xx, `IOException`.

Cấu hình đầy đủ cho một dependency `inventory` (cấu hình cho retry, bulkhead, rate limiter, time limiter sẽ được giải thích ở các mục sau):

```yaml
resilience4j:
  circuitbreaker:
    instances:
      inventory:
        sliding-window-type: COUNT_BASED
        sliding-window-size: 20                 # xét 20 call gần nhất
        minimum-number-of-calls: 10             # cần ít nhất 10 call mới tính tỉ lệ
        failure-rate-threshold: 50              # %: lỗi từ 50% trở lên thì mở mạch
        slow-call-duration-threshold: 2s        # call lâu hơn 2s là "chậm"
        slow-call-rate-threshold: 80            # 80% call chậm cũng mở mạch
        wait-duration-in-open-state: 10s        # mở mạch 10s rồi mới thử lại
        permitted-number-of-calls-in-half-open-state: 3
        automatic-transition-from-open-to-half-open-enabled: true
        record-exceptions:
          - java.io.IOException
          - java.util.concurrent.TimeoutException
        ignore-exceptions:
          - com.example.BusinessException       # lỗi nghiệp vụ không tính
  retry:
    instances:
      inventory:
        max-attempts: 3                         # tính cả lần gọi đầu, tức là retry tối đa 2 lần
        wait-duration: 200ms
        enable-exponential-backoff: true
        exponential-backoff-multiplier: 2
        enable-randomized-wait: true            # jitter
        randomized-wait-factor: 0.5
        retry-exceptions:
          - java.io.IOException
  bulkhead:
    instances:
      inventory:
        max-concurrent-calls: 20
        max-wait-duration: 0
  ratelimiter:
    instances:
      inventory:
        limit-for-period: 50
        limit-refresh-period: 1s
        timeout-duration: 0
  timelimiter:
    instances:
      inventory:
        timeout-duration: 2s
        cancel-running-future: true
```

Đọc phần circuit breaker theo một tình huống: trong 20 call gần nhất có 12 call bị `IOException`. Đã đủ 10 call tối thiểu, tỉ lệ lỗi là 60% vượt ngưỡng 50%, nên mạch mở. Trong 10 giây tiếp theo, mọi call vào `inventory` bị từ chối ngay. Sau 10 giây mạch tự chuyển sang HALF_OPEN (nhờ `automatic-transition...`), cho 3 call thử. Nếu cả 3 thành công, mạch đóng lại.

> ⚠️ Việc bật đồng thời `enable-exponential-backoff` và `enable-randomized-wait` qua property có hỗ trợ khác nhau giữa các phiên bản Resilience4j (bản cũ báo lỗi khi bật cả hai). Để chắc chắn, có thể cấu hình bằng code với `IntervalFunction.ofExponentialRandomBackoff(...)`.

### 8.3. Dùng annotation và thứ tự áp dụng

```java
@Service
public class InventoryService {
    private final InventoryClient client;

    public InventoryService(InventoryClient client) { this.client = client; }

    // Các annotation này hoạt động qua Spring AOP proxy, nên self-invocation sẽ KHÔNG áp dụng
    @CircuitBreaker(name = "inventory", fallbackMethod = "stockFallback")
    @Retry(name = "inventory")
    @Bulkhead(name = "inventory")
    public InventoryDto getStock(String sku) {
        return client.getStock(sku);
    }

    // Fallback phải cùng kiểu trả về, cùng danh sách tham số, và thêm một tham số exception ở cuối.
    // Resilience4j chọn fallback có kiểu exception khớp gần nhất.
    private InventoryDto stockFallback(String sku, CallNotPermittedException ex) {
        return InventoryDto.unknown(sku);       // trường hợp mạch đang mở
    }
    private InventoryDto stockFallback(String sku, Throwable ex) {
        return InventoryDto.unknown(sku);       // mọi lỗi khác
    }
}
```

> ⚠️ Giống hệt `@Transactional`, các annotation của Resilience4j chạy bằng **AOP proxy**. Nếu một method khác trong cùng class gọi `this.getStock(...)`, lời gọi không đi qua proxy và **không có circuit breaker, không có retry**. Method `private` hay class không phải Spring bean cũng không được áp dụng. Xem file `04-spring-core/02-aop-proxy-transaction.md`, Phần 4.

**Thứ tự áp dụng mặc định** khi một method có nhiều annotation, tính từ ngoài vào trong:

```
Retry ( CircuitBreaker ( RateLimiter ( TimeLimiter ( Bulkhead ( function ) ) ) ) )
```

Giải thích ý nghĩa thứ tự này:
1. **Retry bọc ngoài cùng**, nên mỗi lần retry là một lần đi qua toàn bộ chuỗi bên trong, kể cả CircuitBreaker.
2. Hệ quả tốt: circuit breaker ghi nhận từng lần thử riêng lẻ, nên phản ứng nhanh khi dependency lỗi.
3. Hệ quả cần xử lý: khi mạch đã mở, mỗi lần retry nhận ngay `CallNotPermittedException`. Retry exception này là vô nghĩa, nên hãy cấu hình Retry **không retry** `CallNotPermittedException` (ví dụ đưa vào `ignore-exceptions` của retry).
4. Nếu đảo ngược, đặt CircuitBreaker bọc ngoài Retry, thì cả chuỗi 3 lần thử chỉ được circuit breaker tính là một kết quả, mạch phản ứng chậm hơn.

Có thể đổi thứ tự bằng các property như `resilience4j.circuitbreaker.circuitBreakerAspectOrder`, `resilience4j.retry.retryAspectOrder`... Lưu ý `@TimeLimiter` chỉ áp dụng cho method trả về `CompletableFuture`/`CompletionStage` hoặc kiểu reactive, vì nó cần một `Future` để hủy.

### 8.4. Retry, exponential backoff và jitter

**Bài toán.** Rất nhiều lỗi mạng là **transient** (thoáng qua): một gói tin bị rớt, một instance đang restart, một lần GC dài. Thử lại sau một chút thường thành công. Nhưng retry sai cách có thể biến một sự cố nhỏ thành thảm họa.

**Exponential backoff** (chờ tăng theo cấp số nhân): khoảng chờ giữa các lần thử là `base * multiplier^n`, ví dụ 200 ms, 400 ms, 800 ms. Lý do: nếu dependency đang quá tải, retry dồn dập ngay lập tức chỉ làm nó quá tải hơn; chờ lâu dần cho nó thời gian hồi phục.

**Jitter** (thêm ngẫu nhiên): giả sử 1000 client cùng gặp lỗi ở thời điểm t = 0. Nếu tất cả cùng chờ đúng 200 ms rồi retry, thì ở t = 200 ms dependency nhận một "cơn sóng" 1000 request cùng lúc, lại sập, rồi ở t = 600 ms lại một cơn sóng nữa. Hiện tượng này gọi là **thundering herd** (đàn trâu giẫm đạp). Thêm một khoảng ngẫu nhiên vào thời gian chờ sẽ rải đều các lần retry. Bài viết "Exponential Backoff And Jitter" trên AWS Architecture Blog phân tích kiểu "full jitter": `sleep = random(0, min(cap, base * 2^attempt))`.

**Chỉ retry khi thỏa mãn cả hai điều kiện:**
1. Lỗi là **transient**: timeout, 503, connection reset. **Không retry** 400, 401, 404, vì thử lại bao nhiêu lần cũng vẫn sai.
2. Thao tác là **idempotent** (thực hiện nhiều lần cho kết quả như một lần): GET, PUT, DELETE theo đúng ngữ nghĩa HTTP. Với POST, phải có **idempotency key**: client gửi kèm một id duy nhất cho thao tác, server lưu lại id đã xử lý và bỏ qua lần gửi trùng.

Ví dụ về hậu quả khi vi phạm điều kiện 2: `POST /orders` bị timeout sau 3 giây. Thực ra server đã tạo đơn xong, chỉ có response bị chậm. Client retry, server tạo thêm một đơn nữa. Khách hàng bị trừ tiền hai lần.

**Retry storm (retry amplification)**: A retry 3 lần khi gọi B, B retry 3 lần khi gọi C. Khi C lỗi, mỗi request của người dùng biến thành 3 × 3 = 9 request vào C. Thêm một tầng nữa là 27. Dependency đang yếu bị đánh gục hẳn. Nguyên tắc:
- Chỉ retry ở **một tầng** (thường là tầng gần client nhất hoặc tầng gọi trực tiếp dependency).
- Dùng **retry budget**: giới hạn tỉ lệ request được phép retry (ví dụ không quá 10% tổng lưu lượng).
- Kết hợp circuit breaker để dừng retry khi dependency đã chết hẳn.

**Timeout budget / deadline propagation**: timeout của tầng ngoài phải lớn hơn tổng (timeout × số lần thử) của tầng trong. Nếu gateway timeout 5 giây, nhưng service bên trong retry 3 lần, mỗi lần chờ 3 giây, thì gateway đã trả lỗi cho người dùng từ lâu trong khi service bên trong vẫn đang retry vô ích, phí tài nguyên.

### 8.5. Rate Limiter, Bulkhead, Time Limiter

Ba pattern này hay bị nhầm với nhau. Hãy phân biệt bằng câu hỏi "**nó giới hạn cái gì?**".

**Rate Limiter** giới hạn **tần suất**: tối đa N call trong mỗi đơn vị thời gian. Resilience4j cấp `limitForPeriod` "giấy phép" mỗi chu kỳ `limitRefreshPeriod`. Dùng để bảo vệ downstream khỏi bị gọi quá nhiều, hoặc để tuân thủ quota của API bên thứ ba (ví dụ nhà cung cấp SMS chỉ cho 50 request/giây).

**Bulkhead** giới hạn **số call đồng thời** (đang chạy cùng một lúc). Tên gọi lấy từ **vách ngăn của tàu thủy**: thân tàu được chia thành nhiều khoang kín, một khoang thủng thì nước chỉ tràn vào khoang đó, tàu không chìm. Ví dụ: service gọi ba dependency X, Y, Z, mỗi dependency có một bulkhead 20 call đồng thời. Khi X chậm, X chỉ chiếm hết 20 "chỗ" của riêng nó; request tới Y và Z vẫn được phục vụ bình thường.

Resilience4j có hai loại bulkhead:
- **`SemaphoreBulkhead`**: dùng semaphore đếm số call đang chạy, call chạy luôn trên thread của người gọi. Đơn giản, phổ biến.
- **`ThreadPoolBulkhead`**: mỗi dependency có một thread pool riêng, call chạy trên pool đó và trả về `CompletableFuture`. Cô lập mạnh hơn nhưng tốn thread.

**Time Limiter** đảm bảo **không chờ vô hạn**: hủy `Future` sau `timeoutDuration`.

**Vì sao rate limiter không thay được bulkhead?** Xét một dependency phản hồi chậm 10 giây, với lưu lượng 10 request/giây. Rate limiter thấy 10 request/giây, dưới ngưỡng, nên cho qua hết. Nhưng mỗi request kéo dài 10 giây, nên số call đồng thời là khoảng 10 × 10 = 100. Bulkhead với giới hạn 20 sẽ chặn ở call thứ 21; rate limiter thì không.

| Pattern | Giới hạn cái gì | Cơ chế trong Resilience4j |
|---|---|---|
| Rate Limiter | Số call trong mỗi đơn vị thời gian, để bảo vệ downstream hoặc tuân thủ quota | Cấp `limitForPeriod` giấy phép mỗi `limitRefreshPeriod` |
| Bulkhead | Số call chạy đồng thời, để một dependency chậm không chiếm hết tài nguyên | `SemaphoreBulkhead` (chạy trên thread gọi) hoặc `ThreadPoolBulkhead` (pool riêng, trả `CompletableFuture`) |
| Time Limiter | Thời gian chờ tối đa cho một call | Hủy `Future` sau `timeoutDuration` |

> ⚠️ Với **virtual threads** (Java 21), thread không còn là tài nguyên khan hiếm, nên kịch bản "cạn thread pool" ở 8.1 ít xảy ra hơn. Nhưng bulkhead dạng semaphore **vẫn cần**: nó bảo vệ **downstream** khỏi bị dồn quá nhiều call, và bảo vệ những tài nguyên hữu hạn khác như connection pool của DB.

### 8.6. Timeout ở mọi nơi

Không có timeout là nguyên nhân số một của cascading failure. Danh sách timeout cần kiểm tra trong một service Spring Boot:
1. **HTTP client**: connect timeout (thời gian thiết lập kết nối) và read/response timeout (thời gian chờ dữ liệu trả về), cho RestClient, WebClient, Feign.
2. **Connection pool**: thời gian chờ để lấy được một connection. HikariCP có `connectionTimeout` mặc định 30 giây, thường quá dài cho một API cần trả lời trong 1 giây.
3. **DB query timeout**: `jakarta.persistence.query.timeout` hoặc `@Transactional(timeout = ...)`.
4. **Kafka producer**: `delivery.timeout.ms`, `request.timeout.ms`.
5. **Gateway route timeout**: `spring.cloud.gateway.httpclient.response-timeout`.

**Khi phỏng vấn, trả lời gọn như sau:** *"Service chậm nguy hiểm hơn service chết vì nó giữ thread của caller, gây cascading failure. Tôi đặt timeout ở mọi call, dùng circuit breaker để fail fast khi tỉ lệ lỗi hoặc tỉ lệ call chậm vượt ngưỡng, với các trạng thái CLOSED, OPEN, HALF_OPEN. Retry chỉ cho lỗi transient và thao tác idempotent hoặc có idempotency key, kèm exponential backoff và jitter, và chỉ retry ở một tầng để tránh retry storm. Bulkhead giới hạn số call đồng thời cho từng dependency để một dependency chậm không chiếm hết tài nguyên. Lưu ý các annotation của Resilience4j chạy qua AOP proxy nên cũng dính lỗi self-invocation."*

---

## Phần 9: Observability — tracing, logging, metrics

### 9.1. Bài toán: "hệ thống chậm", nhưng chậm ở đâu?

Người dùng báo: "Đặt hàng mất 8 giây". Request đó đi qua gateway, `order-service`, `inventory-service`, `payment-service`, rồi phát event sang Kafka. Mỗi service có log riêng trên các pod khác nhau. Bạn mở log của từng service, nhưng không biết dòng log nào thuộc về request của người dùng đó.

**Observability** (khả năng quan sát) là khả năng trả lời câu hỏi "chuyện gì đang xảy ra bên trong hệ thống" chỉ bằng dữ liệu nó phát ra. Có ba "trụ cột":

- **Logs** trả lời "chuyện gì đã xảy ra, chi tiết ra sao". Đường đi điển hình: Logback/Log4j2 ghi log, Filebeat hoặc Fluent Bit thu thập, đẩy vào Elasticsearch/OpenSearch/Loki, xem bằng Kibana/Grafana.
- **Metrics** trả lời "hệ thống có đang khỏe không, xu hướng thế nào". Micrometer đo, Prometheus thu thập, Grafana vẽ biểu đồ, Alertmanager cảnh báo.
- **Traces** trả lời "request đi qua những đâu, chậm ở bước nào". Micrometer Tracing ghi nhận, gửi qua OpenTelemetry/Zipkin, xem bằng Jaeger/Tempo/Zipkin.

| Trụ cột | Trả lời câu hỏi | Công cụ điển hình |
|---|---|---|
| Logs | Chuyện gì đã xảy ra, chi tiết | Logback/Log4j2 → Filebeat/Fluent Bit → Elasticsearch/OpenSearch/Loki → Kibana/Grafana |
| Metrics | Hệ thống có khỏe không, xu hướng ra sao | Micrometer → Prometheus → Grafana, Alertmanager |
| Traces | Request đi qua đâu, chậm ở đâu | Micrometer Tracing → OpenTelemetry/Zipkin → Jaeger/Tempo/Zipkin |

### 9.2. Distributed tracing

**Khái niệm, giải thích qua ví dụ đặt hàng:**
- **Trace**: toàn bộ hành trình của một request đặt hàng, từ gateway tới tận Kafka consumer. Mỗi trace có một **`traceId`** duy nhất, được truyền theo request qua mọi service.
- **Span**: một đơn vị công việc trong trace, ví dụ "gateway gọi `order-service`", "`order-service` chạy câu SQL insert", "`order-service` gọi `payment-service`". Mỗi span có `spanId`, `parentSpanId` (span cha), thời điểm bắt đầu và kết thúc, và các tag. Các span xếp thành cây, nên bạn nhìn thấy ngay bước nào chiếm 7 trong 8 giây.
- **Context propagation** (truyền ngữ cảnh): để service sau biết mình thuộc trace nào, service trước phải gửi `traceId` và `spanId` hiện tại qua header. Chuẩn hiện nay là **W3C Trace Context**, header có dạng:
  ```
  traceparent: 00-<traceId 32 ký tự hex>-<spanId 16 ký tự hex>-<flags>
  ```
  Chuẩn cũ của Zipkin là **B3** (header `X-B3-TraceId`, `X-B3-SpanId`...).
- **Sampling** (lấy mẫu): ở production lưu lượng lớn, ghi trace cho 100% request rất tốn kém. Spring Boot mặc định sampling probability là 0.1, tức chỉ ghi khoảng 10% request.

**Thay đổi từ Boot 2 sang Boot 3** (hay hỏi):

| Boot 2.x | Boot 3.x |
|---|---|
| Dùng Spring Cloud Sleuth | Dùng Micrometer Tracing, một lớp facade (giao diện chung) |
| Tự động có traceId trong log | Vẫn có, qua MDC với key `traceId`, `spanId` |
| Chọn Brave hoặc OTel (OTel ở dạng incubator của Sleuth) | Chọn bridge: `micrometer-tracing-bridge-brave` hoặc `micrometer-tracing-bridge-otel` |

"Bridge" nghĩa là: code của bạn và của Spring chỉ nói chuyện với API của Micrometer Tracing, còn bridge nối API đó với một thư viện tracing thật bên dưới (Brave của Zipkin hoặc OpenTelemetry). Đổi thư viện bên dưới không cần sửa code.

Cấu hình tối thiểu cho Boot 3 với OpenTelemetry và exporter OTLP:

```xml
<dependency>
  <groupId>org.springframework.boot</groupId>
  <artifactId>spring-boot-starter-actuator</artifactId>
</dependency>
<dependency>
  <groupId>io.micrometer</groupId>
  <artifactId>micrometer-tracing-bridge-otel</artifactId>
</dependency>
<dependency>
  <groupId>io.opentelemetry</groupId>
  <artifactId>opentelemetry-exporter-otlp</artifactId>
</dependency>
```

```yaml
management:
  tracing:
    sampling:
      probability: 1.0     # dev: ghi 100%; prod chọn mức phù hợp với lưu lượng
  otlp:
    tracing:
      endpoint: http://otel-collector:4318/v1/traces
logging:
  pattern:
    # in tên ứng dụng, traceId, spanId vào mỗi dòng log
    level: "%5p [${spring.application.name:},%X{traceId:-},%X{spanId:-}]"
```

Kết quả: mỗi dòng log có dạng `INFO [order-service,4bf92f3577b34da6a3ce929d0e0e4736,00f067aa0ba902b7] ...`. Khi người dùng báo lỗi kèm traceId, bạn tìm theo traceId đó trong hệ thống log và thấy log của mọi service liên quan.

**Instrumentation tự động** (tự động tạo span mà không cần viết code) áp dụng cho:
- `RestTemplate`/`RestClient`/`WebClient` **được tạo từ builder do Spring Boot cung cấp**. Phải inject `RestClient.Builder`, không dùng `RestClient.create()`.
- Spring MVC và WebFlux phía server.
- `@KafkaListener` và `KafkaTemplate`, khi bật observation.
- JDBC, qua thư viện bổ sung như datasource-micrometer.

Lựa chọn khác là **OpenTelemetry Java agent** (chạy với `-javaagent:opentelemetry-javaagent.jar`): nó instrument bằng cách sửa bytecode lúc nạp class, không cần sửa code, phủ được rất nhiều thư viện. Từ khoảng Boot 3.4/3.5 còn có OpenTelemetry Spring Boot starter chính thức của dự án OTel.

**Async và mất context.** Trace context được lưu trong **ThreadLocal** (biến gắn với từng thread). Khi công việc chuyển sang thread khác, qua `@Async`, `CompletableFuture`, hoặc executor bạn tự tạo, thread mới không có ThreadLocal đó nên span bị "đứt", log mất traceId. Giải pháp:
- Dùng executor do Spring Boot cấu hình, kèm `ContextPropagatingTaskDecorator` (Boot 3.2+), để copy context sang thread mới.
- Hoặc dùng `ContextSnapshot` của thư viện Micrometer Context Propagation.
- Với Reactor, bật `Hooks.enableAutomaticContextPropagation()`.

> 💡 **Liên hệ .NET**: trong .NET, span tương ứng `System.Diagnostics.Activity`, và .NET dùng W3C `traceparent` làm mặc định. Khác biệt đáng chú ý: `Activity.Current` dựa trên `AsyncLocal`, tự chảy theo `async/await`, nên bạn ít gặp chuyện mất context hơn so với ThreadLocal của Java.

### 9.3. Correlation ID và MDC

**Correlation id** là một id (nghiệp vụ hoặc kỹ thuật) được truyền xuyên suốt các service để nối log của cùng một yêu cầu. Bạn có thể dùng chính traceId làm correlation id, hoặc dùng một id riêng (như `X-Correlation-Id` ở Phần 4.4) nếu muốn id đó tồn tại cả ở những hệ thống không có tracing.

**MDC** (Mapped Diagnostic Context) của SLF4J là một map lưu trong ThreadLocal. Bạn đặt `MDC.put("correlationId", "abc")`, và pattern log `%X{correlationId}` sẽ in giá trị đó ra trong **mọi dòng log** của thread hiện tại, không cần truyền tham số qua từng method.

```java
@Component
public class CorrelationIdServletFilter extends OncePerRequestFilter {
    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        String cid = Optional.ofNullable(req.getHeader("X-Correlation-Id"))
                .orElse(UUID.randomUUID().toString());
        MDC.put("correlationId", cid);        // từ đây mọi log trên thread này đều có cid
        res.setHeader("X-Correlation-Id", cid);
        try {
            chain.doFilter(req, res);
        } finally {
            MDC.remove("correlationId");   // BẮT BUỘC: thread pool tái sử dụng thread, quên xóa sẽ rò cid sang request khác
        }
    }
}
```

Vì sao `MDC.remove` trong `finally` là bắt buộc? Tomcat dùng thread pool. Thread số 7 xử lý request A xong sẽ được dùng lại cho request B. Nếu không xóa MDC, những dòng log đầu tiên của request B (trước khi filter đặt giá trị mới, hoặc ở những luồng không đi qua filter) sẽ mang correlation id của request A. Khi điều tra sự cố, bạn sẽ bị dẫn sai hướng.

> 💡 **Liên hệ .NET**: MDC tương đương `ILogger.BeginScope(...)` hoặc `LogContext.PushProperty(...)` của Serilog.

### 9.4. Centralized logging

Nguyên tắc ghi log trong hệ microservices:
1. **Ghi log ra stdout dạng structured JSON** (theo 12-factor). Container runtime gom stdout lại; agent đọc và đẩy đi. JSON giúp tìm kiếm theo trường (`traceId`, `level`, `orderId`) thay vì grep chuỗi. Từ **Boot 3.4** có hỗ trợ structured logging sẵn: `logging.structured.format.console=ecs` (hoặc `logstash`, `gelf`).
2. **Agent** (Filebeat, Fluent Bit) thu log từ container, có thể qua Logstash để biến đổi, rồi vào Elasticsearch, xem bằng Kibana. Các biến thể: **EFK** (dùng Fluentd), **PLG** (Promtail/Alloy + Loki + Grafana).
3. **Không log dữ liệu nhạy cảm**: mật khẩu, số thẻ, token. Che (mask) thông tin cá nhân (PII).
4. **Dùng log level đúng**: ERROR dành cho lỗi cần người can thiệp. Không log lặp lại stack trace ở mọi tầng; log một lần ở nơi thực sự xử lý exception.

### 9.5. Metrics với Micrometer, Prometheus, Grafana

**Micrometer** là facade đo lường của Spring (giống SLF4J nhưng cho metrics): bạn đo bằng API của Micrometer, và nó xuất ra định dạng của hệ thống bạn chọn (Prometheus, Datadog...).

```yaml
management:
  endpoints:
    web:
      exposure:
        include: health,info,prometheus,metrics
  metrics:
    tags:
      application: ${spring.application.name}   # gắn tên ứng dụng vào mọi metric
    distribution:
      percentiles-histogram:
        http.server.requests: true    # xuất histogram để Prometheus tính p95/p99 bằng histogram_quantile
```

Prometheus hoạt động theo mô hình **pull**: nó định kỳ gọi (scrape) endpoint `/actuator/prometheus` của từng instance để lấy số liệu.

**Nên đo gì?** Hai phương pháp phổ biến:
- **RED** (cho service): **R**ate (số request mỗi giây), **E**rrors (tỉ lệ lỗi), **D**uration (độ trễ, xem theo p50/p95/p99).
- **USE** (cho tài nguyên): **U**tilization (mức sử dụng), **S**aturation (mức bão hòa, ví dụ hàng đợi dài bao nhiêu), **E**rrors. Áp dụng cho CPU, bộ nhớ, connection pool, thread pool.
- Thêm các metric riêng: JVM (heap, thời gian GC pause, số thread), HikariCP (số connection đang dùng, số request đang chờ connection), Resilience4j (trạng thái circuit breaker).

Ví dụ metric nghiệp vụ tự định nghĩa:

```java
@Service
class OrderMetrics {
    private final Counter ordersCreated;
    private final Timer paymentTimer;

    OrderMetrics(MeterRegistry registry) {
        // Counter: chỉ tăng, ví dụ tổng số đơn đã tạo
        this.ordersCreated = Counter.builder("orders.created").tag("channel", "web").register(registry);
        // Timer: đo thời gian; publishPercentileHistogram để tính p95/p99 phía Prometheus
        this.paymentTimer = Timer.builder("payment.duration").publishPercentileHistogram().register(registry);
    }
    void onOrderCreated() { ordersCreated.increment(); }
    <T> T timePayment(Supplier<T> call) { return paymentTimer.record(call); }
}
```

> ⚠️ **High cardinality**: không bao giờ dùng `userId`, `orderId` hay URL chứa id chưa được template hóa làm tag. Mỗi giá trị tag khác nhau tạo ra một **time series** riêng trong Prometheus; một triệu user là một triệu time series, đủ làm sập Prometheus. Tag chỉ nên có số giá trị nhỏ và hữu hạn (kênh bán, mã trạng thái HTTP, tên endpoint dạng template).

**Observation API** (Micrometer, Boot 3): bạn instrument một lần bằng `Observation.createNotStarted("order.place", registry).observe(() -> ...)`, và nó sinh ra **cả metric lẫn span**. Đây là lý do Boot 3 thống nhất metrics và tracing dưới Micrometer.

### 9.6. Health check

Actuator cung cấp `/actuator/health` với hai nhóm **liveness** (ứng dụng còn sống không, nếu không thì Kubernetes restart pod) và **readiness** (ứng dụng sẵn sàng nhận traffic chưa, nếu không thì Kubernetes tạm không gửi request tới pod). Chi tiết xem file 12-build-devops.

> ⚠️ **Không đưa health của dependency bên ngoài vào liveness**, ví dụ DB hay service khác. Nếu DB chập chờn, liveness của mọi pod cùng fail, Kubernetes restart hàng loạt pod cùng lúc, và sự cố nhỏ của DB biến thành sự cố toàn hệ thống. Dependency nếu cần thì đưa vào readiness.

**Khi phỏng vấn, trả lời gọn như sau:** *"Observability có ba trụ cột: log để biết chi tiết, metric để biết sức khỏe và xu hướng, trace để biết request chậm ở đâu. Ở Boot 3, Sleuth được thay bằng Micrometer Tracing với bridge Brave hoặc OpenTelemetry, context được truyền qua header W3C `traceparent` và traceId được đưa vào MDC để in trong log. Log ghi dạng JSON ra stdout, gom về hệ thống tập trung; metric theo RED cho service và USE cho tài nguyên, tránh tag high cardinality. Khi chuyển thread phải chủ động truyền context, và khi dùng MDC phải xóa trong `finally`."*

---

## Phần 10: Giao tiếp giữa service — sync vs async, REST vs gRPC

### 10.1. Bài toán: gọi trực tiếp hay gửi tin nhắn?

Khi khách đặt hàng xong, `order-service` cần báo cho `shipping-service` chuẩn bị giao hàng và `notification-service` gửi email. Có hai cách:
1. **Đồng bộ (synchronous)**: `order-service` gọi HTTP sang từng service và chờ trả lời rồi mới phản hồi khách.
2. **Bất đồng bộ (asynchronous)**: `order-service` phát một event `OrderPlaced` lên Kafka rồi phản hồi khách ngay. `shipping-service` và `notification-service` tự đọc event và xử lý khi chúng sẵn sàng.

### 10.2. Sync vs Async

Khác biệt cốt lõi là **coupling về thời gian**: với gọi đồng bộ, B **phải đang sống** đúng lúc A gọi. Nếu `notification-service` đang deploy lại, việc đặt hàng bị lỗi theo, dù gửi email chẳng liên quan gì tới việc đặt hàng thành công. Với message broker, broker giữ message lại; `notification-service` sống lại thì đọc tiếp, không mất gì.

Đổi lại, async phức tạp hơn: bạn phải lo thứ tự message, message bị gửi trùng, message lỗi phải đưa vào **DLQ** (dead letter queue, hàng đợi chứa message xử lý thất bại), và dữ liệu chỉ nhất quán sau một khoảng thời gian. Chi tiết ở file `02-messaging-distributed-transaction.md`.

| | Synchronous (REST, gRPC) | Asynchronous (Kafka, RabbitMQ) |
|---|---|---|
| Coupling về thời gian | Có: B phải sống khi A gọi | Không: broker giữ message cho tới khi B đọc |
| Độ trễ phản hồi | Có kết quả ngay | Kết quả đến sau (eventual) |
| Độ đơn giản | Dễ hiểu, dễ debug | Phức tạp hơn: thứ tự, message trùng, DLQ |
| Phù hợp với | Truy vấn cần kết quả ngay, UI đang chờ | Command/event, xử lý nền, một event cho nhiều consumer |
| Lỗi lan truyền | Dễ cascading failure nếu thiếu resilience | Cô lập tốt, broker đóng vai bộ đệm tự nhiên (backpressure) |

Nguyên tắc thực tế: **truy vấn (query) thì đồng bộ, còn command/event thì bất đồng bộ** khi có thể. Hạn chế chuỗi gọi đồng bộ sâu, vì availability nhân với nhau: nếu A gọi đồng bộ 5 service, mỗi service có availability 99.9%, thì availability của A xấp xỉ 0.999^5 ≈ 99.5%. Nghe chênh ít, nhưng 99.9% tương đương khoảng 8,8 giờ downtime mỗi năm, còn 99.5% là khoảng 44 giờ.

### 10.3. REST vs gRPC

**REST** dùng JSON qua HTTP. Ai cũng biết, trình duyệt gọi được, debug bằng curl hay Postman.

**gRPC** là framework RPC (gọi hàm từ xa) của Google:
1. Bạn định nghĩa contract trong file `.proto` (Protocol Buffers), ví dụ `rpc GetStock(StockRequest) returns (StockReply)`.
2. Công cụ sinh code client và server cho nhiều ngôn ngữ từ cùng file `.proto`.
3. Dữ liệu được mã hóa **nhị phân** (binary), nhỏ và parse nhanh hơn JSON.
4. Chạy bắt buộc trên **HTTP/2**, hỗ trợ streaming hai chiều trên một kết nối.

Một điểm senior cần biết: gRPC giữ **kết nối HTTP/2 lâu dài** và gửi nhiều request trên cùng kết nối. Load balancer tầng 4 (L4, chỉ cân bằng ở mức kết nối TCP) như kube-proxy sẽ gắn cả kết nối vào một pod, nên mọi request dồn vào một pod trong khi các pod khác rảnh. Cần load balancer tầng 7 (L7) hiểu gRPC (Envoy, Istio) hoặc load balancing phía client.

| | REST (JSON/HTTP) | gRPC |
|---|---|---|
| Transport | HTTP/1.1 hoặc HTTP/2 | Bắt buộc HTTP/2 |
| Payload | JSON dạng text, dễ đọc | Protocol Buffers nhị phân, nhỏ, parse nhanh |
| Contract | OpenAPI, không bắt buộc | File `.proto` bắt buộc, sinh code client/server |
| Streaming | Hạn chế (SSE, WebSocket) | Unary, server streaming, client streaming, bidirectional |
| Trình duyệt | Hỗ trợ tự nhiên | Cần gRPC-Web và một proxy |
| Debug | curl, Postman | grpcurl và công cụ chuyên dụng |
| Load balancing | L7 thông thường là đủ | Kết nối HTTP/2 lâu dài, cần L7 LB hiểu gRPC hoặc LB phía client |
| Phù hợp | API công khai, CRUD, tích hợp bên thứ ba | Giao tiếp nội bộ hiệu năng cao, đa ngôn ngữ, streaming |

Trong Java: dùng grpc-java kèm plugin protobuf để sinh code. Spring có dự án **Spring gRPC** (còn mới); trước đó cộng đồng dùng `grpc-spring-boot-starter` (của net.devh).

> 💡 **Liên hệ .NET**: ASP.NET Core có gRPC tích hợp sẵn (`Grpc.AspNetCore`). Cùng một file `.proto` có thể dùng chung giữa service Java và service .NET, đây là ưu điểm lớn của gRPC trong hệ đa ngôn ngữ.

Ngoài ra còn có **GraphQL** (Spring for GraphQL): client tự chọn các trường cần lấy trong một truy vấn. Thường đặt ở tầng BFF để phục vụ frontend, ít dùng cho giao tiếp nội bộ giữa service.

**Khi phỏng vấn, trả lời gọn như sau:** *"Gọi đồng bộ đơn giản nhưng tạo coupling về thời gian và dễ gây cascading failure; availability của chuỗi gọi đồng bộ là tích các availability. Tôi dùng đồng bộ cho truy vấn cần kết quả ngay, và event bất đồng bộ cho command hoặc thông báo, chấp nhận eventual consistency. Giữa các service nội bộ cần hiệu năng cao hoặc streaming tôi cân nhắc gRPC, nhưng phải lưu ý gRPC dùng kết nối HTTP/2 lâu dài nên cần load balancer L7 hoặc LB phía client. REST vẫn là lựa chọn mặc định cho API công khai."*

---

## Phần 11: API versioning

### 11.1. Bài toán: thay đổi API mà không làm vỡ client

`order-service` có API `GET /orders/{id}` trả về trường `customerName`. Team quyết định tách thành `firstName` và `lastName`. Nếu đổi thẳng, app mobile phiên bản cũ (mà người dùng chưa cập nhật) sẽ hiển thị trống, hoặc tệ hơn là crash. Trong microservices, bạn không kiểm soát được thời điểm các client cập nhật, nên phải có chiến lược versioning.

### 11.2. Các chiến lược versioning

1. **URI path**: `/api/v1/orders`. Rõ ràng nhất, gateway route theo version rất dễ, cache dễ. Nhược điểm theo lý thuyết REST: cùng một resource lại có nhiều URI.
2. **Query param**: `/orders?version=1`. Đơn giản nhưng dễ bị quên, và làm cache phức tạp hơn.
3. **Header tùy biến**: `X-API-Version: 1`. URI sạch, nhưng khó test bằng trình duyệt.
4. **Media type (content negotiation)**: `Accept: application/vnd.company.order.v1+json`. Đúng tinh thần REST nhất, nhưng phức tạp nhất.

| Cách | Ví dụ | Ưu điểm | Nhược điểm |
|---|---|---|---|
| URI path | `/api/v1/orders` | Rõ ràng, dễ route ở gateway, dễ cache | Theo lý thuyết thì "không RESTful" vì resource đổi URI |
| Query param | `/orders?version=1` | Đơn giản | Dễ bị bỏ quên, cache phức tạp |
| Header tùy biến | `X-API-Version: 1` | URI sạch | Khó test bằng trình duyệt |
| Media type | `Accept: application/vnd.company.order.v1+json` | Đúng lý thuyết REST nhất | Phức tạp nhất |

Phổ biến nhất trong thực tế là **URI path cho major version**.

Về hỗ trợ của framework: **Spring Framework 7 (Boot 4)** bổ sung hỗ trợ API versioning chính thức (thuộc tính `version` trên `@RequestMapping`, cấu hình qua `ApiVersionStrategy`). Ở **Spring 6** bạn phải tự làm qua path, hoặc qua điều kiện `headers`/`produces`:

```java
@RestController
@RequestMapping("/api/v1/orders")
class OrderControllerV1 { /* ... */ }

// Phân biệt version theo header với Spring 6:
// chỉ request có header X-API-Version=2 mới khớp vào method này
@GetMapping(value = "/api/orders/{id}", headers = "X-API-Version=2")
OrderV2Dto getV2(@PathVariable Long id) { /* ... */ return null; }
```

### 11.3. Nguyên tắc backward compatibility

Versioning là phương án cuối. Tốt nhất là **thay đổi sao cho không phải tăng version**.

**Thay đổi tương thích** (không làm vỡ client cũ, không cần tăng major version):
- Thêm field mới, không bắt buộc, vào response.
- Thêm endpoint mới.
- Thêm giá trị mới cho enum. Cẩn thận: client deserialize chặt có thể lỗi khi gặp giá trị lạ.

**Thay đổi phá vỡ** (breaking change):
- Đổi tên hoặc xóa field.
- Đổi kiểu dữ liệu của field.
- Đổi ngữ nghĩa (ví dụ `amount` trước tính bằng VND, nay tính bằng USD).
- Thêm field **bắt buộc** vào request.

Các kỹ thuật giữ tương thích:
1. **Tolerant Reader** (theo **Postel's law**: "nghiêm khắc với thứ mình gửi đi, dễ dãi với thứ mình nhận về"): client bỏ qua những field nó không biết. Jackson trong Spring Boot mặc định đặt `FAIL_ON_UNKNOWN_PROPERTIES = false`, nên đã là tolerant reader sẵn.
2. **Expand and Contract** (còn gọi là parallel change), áp dụng cho ví dụ `customerName` ở 11.1:
   - *Expand*: thêm `firstName`, `lastName`, nhưng vẫn giữ `customerName`.
   - *Migrate*: chờ các client chuyển sang dùng trường mới.
   - *Contract*: khi không còn ai dùng `customerName`, xóa nó.
3. Hỗ trợ song song version N và N-1, công bố lịch deprecation qua header `Deprecation` và `Sunset`.
4. **Consumer-Driven Contract testing** (Spring Cloud Contract, Pact): consumer viết ra "tôi cần API trả về những gì", producer chạy các contract đó trong CI để đảm bảo không phá consumer. Xem thêm file `10-testing/01-testing-junit-mockito-spring.md`.

**Khi phỏng vấn, trả lời gọn như sau:** *"Tôi dùng version trong URI path cho major version vì rõ ràng và dễ route ở gateway. Nhưng ưu tiên lớn nhất là thay đổi tương thích ngược để không phải tăng version: chỉ thêm field optional, client là tolerant reader, và dùng expand-contract khi phải đổi tên field. Khi buộc phải có version mới thì chạy song song N và N-1, có lịch deprecation, và dùng consumer-driven contract test để không vô tình phá client."*

---

## Góc nhìn từ .NET

| Khái niệm Java/Spring | Tương đương .NET | Ghi chú khác biệt |
|---|---|---|
| Spring Cloud Gateway | YARP (Yet Another Reverse Proxy), Ocelot | YARP chạy trên Kestrel, cấu hình route/cluster tương tự |
| Eureka | Consul, Steeltoe Discovery | Steeltoe là dự án .NET tích hợp hệ sinh thái Spring Cloud, dùng được Eureka và Config Server |
| Spring Cloud Config | Azure App Configuration, các `IConfiguration` provider | `IOptionsMonitor<T>` reload config, gần với `@RefreshScope`/`@ConfigurationProperties` |
| Spring Cloud LoadBalancer | `Microsoft.Extensions.ServiceDiscovery`, YARP load balancing | Cùng ý tưởng chọn instance phía client |
| OpenFeign / HTTP Interface | Refit, typed client của `HttpClientFactory` | Refit gần như y hệt Feign: interface kèm attribute |
| Resilience4j | Polly / `Microsoft.Extensions.Http.Resilience` | Polly v8 dùng "resilience pipeline"; retry, circuit breaker, timeout, rate limiter, bulkhead (concurrency limiter) tương ứng 1-1 |
| Micrometer Metrics | `System.Diagnostics.Metrics`, OpenTelemetry .NET | Cùng mô hình counter, histogram |
| Micrometer Tracing | `System.Diagnostics.Activity` + OpenTelemetry | `Activity` tương ứng span; .NET dùng W3C `traceparent` mặc định |
| MDC (SLF4J) | `ILogger.BeginScope`, Serilog `LogContext` | Cùng mục đích gắn ngữ cảnh vào mọi dòng log |
| Spring Boot Actuator | ASP.NET Core Health Checks | Ví dụ `MapHealthChecks("/health/live")` |
| Spring Modulith, ArchUnit | Project reference, NetArchTest/ArchUnitNET | .NET không có dự án tương đương trực tiếp Spring Modulith |
| .NET Aspire | Không có tương đương trực tiếp | Aspire lo orchestration lúc dev và telemetry; phía Spring dùng Docker Compose support (Boot 3.1+) và Testcontainers |

Những khác biệt dễ nhầm nhất khi chuyển từ .NET sang:

**Resilience gắn vào đâu.** Trong .NET, Polly thường được gắn thẳng vào pipeline của `HttpClient` (ví dụ `AddStandardResilienceHandler()`), hoặc bạn gọi pipeline trực tiếp, nên không có chuyện "annotation không chạy". Trong Spring, cách phổ biến là annotation `@CircuitBreaker`, `@Retry` dựa trên **AOP proxy**, nên dính đúng những giới hạn của proxy: gọi nội bộ trong cùng class (self-invocation), method `private`, object không phải bean đều không được bảo vệ. Đây là bẫy mà dev .NET hay mắc.

**Gateway là reactive.** Spring Cloud Gateway bản WebFlux là reactive: filter phải trả về `Mono<Void>`, mọi xử lý phải non-blocking. Khác hẳn middleware ASP.NET Core viết bằng `async/await`, nơi code "trông như đồng bộ" mà vẫn không chặn thread. Một lời gọi JDBC trong filter của gateway có thể làm nghẽn cả gateway.

**Truyền context qua thread.** `Activity.Current` của .NET chảy theo `async/await` nhờ `AsyncLocal`. Java dùng ThreadLocal, nên khi chuyển sang thread khác (`@Async`, executor) phải chủ động truyền context, nếu không trace bị đứt và MDC mất giá trị.

---

## Câu hỏi phỏng vấn thường gặp

### Cơ bản

**Q1. Microservices là gì? Đặc điểm quan trọng nhất?**
<details><summary>Đáp án</summary>

Microservices là kiến trúc chia hệ thống thành nhiều service tổ chức quanh năng lực nghiệp vụ; đặc điểm quan trọng nhất là **mỗi service deploy độc lập được** và sở hữu dữ liệu riêng.

Các service giao tiếp với nhau qua mạng (HTTP, gRPC, message). Kích thước "nhỏ" chỉ là hệ quả, không phải mục tiêu. Nếu hai service luôn phải deploy cùng nhau, hoặc dùng chung database, thì chúng không còn độc lập và hệ thống trở thành distributed monolith. Xem Phần 1.2.

Điểm cộng: nhắc tới Conway's law (kiến trúc phản ánh cấu trúc giao tiếp của tổ chức) và gọi tên "distributed monolith" như một anti-pattern.

</details>

**Q2. Ưu nhược điểm của microservices so với monolith?**
<details><summary>Đáp án</summary>

Ưu điểm là scale và deploy độc lập, cô lập lỗi, team tự chủ; nhược điểm là phức tạp vận hành, lỗi mạng và mất transaction ACID xuyên service.

Chi tiết hơn: microservices cho phép scale riêng service đang nóng, mỗi team release theo nhịp riêng, có thể dùng công nghệ khác nhau. Cái giá phải trả là mạng không tin cậy, debug cần distributed tracing, giao dịch phải dùng Saga và chấp nhận eventual consistency, chi phí hạ tầng cao hơn, và test phức tạp hơn (cần contract test). Bảng đầy đủ ở Phần 1.3.

Điểm cộng: nêu "8 fallacies of distributed computing" (mạng luôn tin cậy, độ trễ bằng 0, băng thông vô hạn...) để cho thấy bạn hiểu vì sao hệ phân tán khó.

</details>

**Q3. API Gateway dùng để làm gì?**
<details><summary>Đáp án</summary>

API Gateway là điểm vào duy nhất của hệ thống: định tuyến request tới service nội bộ và xử lý các việc chung như xác thực, rate limiting, CORS, correlation id.

Nó còn lo SSL termination, ghi log, gom dữ liệu cho từng loại client (pattern BFF), và ẩn cấu trúc nội bộ để client không phụ thuộc vào cách bạn chia service. Xem Phần 4.

Điểm cộng: nói rõ gateway không được chứa business logic; gateway là single point of failure nên phải chạy nhiều instance; Spring Cloud Gateway chạy trên Netty/WebFlux nên không được chặn event loop bằng code blocking.

</details>

**Q4. Service discovery là gì? Eureka hoạt động thế nào?**
<details><summary>Đáp án</summary>

Service discovery là cơ chế tìm địa chỉ của các instance đang sống theo tên service; Eureka là một registry kiểu client-side.

Cơ chế Eureka: instance tự đăng ký khi khởi động và gửi heartbeat mặc định 30 giây một lần; server xóa instance sau 90 giây không nhận được heartbeat; client cache registry trong bộ nhớ, cập nhật delta mỗi 30 giây, rồi tự chọn instance để gọi. Eureka có self-preservation mode: khi heartbeat giảm đột ngột, nó ngừng xóa instance vì nghi là lỗi mạng. Như vậy Eureka thiên về AP trong CAP. Xem Phần 5.3.

Điểm cộng: trên Kubernetes thường dùng Service và DNS (discovery phía server) thay cho Eureka; nếu Eureka chết, client vẫn dùng được registry đã cache.

</details>

**Q5. OpenFeign là gì? Nó hoạt động thế nào bên trong?**
<details><summary>Đáp án</summary>

OpenFeign là HTTP client khai báo: bạn viết interface với annotation kiểu Spring MVC, Spring sinh JDK dynamic proxy để thực hiện lời gọi HTTP.

Bên trong: `@EnableFeignClients` quét các interface `@FeignClient` và đăng ký `FeignClientFactoryBean`; factory này tạo JDK dynamic proxy. Khi bạn gọi method, proxy đọc `@GetMapping`, `@PathVariable`... để dựng request, encode body bằng `HttpMessageConverter`, chọn instance qua Spring Cloud LoadBalancer, gửi bằng HTTP client bên dưới, rồi decode response. Xem Phần 7.3.

Điểm cộng: biết Feign mặc định không retry, phải cấu hình timeout và `ErrorDecoder`, và Spring khuyến nghị HTTP Interface (`@HttpExchange`) cho code mới vì OpenFeign đã feature-complete.

</details>

**Q6. Circuit breaker là gì? Các trạng thái?**
<details><summary>Đáp án</summary>

Circuit breaker là pattern ngừng gọi vào một dependency đang lỗi để fail fast, với ba trạng thái CLOSED, OPEN, HALF_OPEN.

CLOSED là bình thường, mọi call đi qua và được ghi nhận vào sliding window. Khi tỉ lệ lỗi (hoặc tỉ lệ call chậm) vượt ngưỡng, mạch chuyển OPEN: mọi call bị từ chối ngay. Sau `waitDurationInOpenState`, mạch chuyển HALF_OPEN và cho vài call thử; thành công thì về CLOSED, thất bại thì quay lại OPEN. Sơ đồ và giải thích ở Phần 8.2.

Điểm cộng: nhắc `minimumNumberOfCalls` (tránh mở mạch vì 1/1 call lỗi), slow call threshold (bảo vệ khỏi service chậm), không tính lỗi nghiệp vụ vào tỉ lệ lỗi, và fallback cho thao tác ghi không được giả vờ thành công.

</details>

**Q7. Spring Cloud Sleuth còn dùng được ở Boot 3 không?**
<details><summary>Đáp án</summary>

Không. Sleuth chỉ hỗ trợ Spring Boot 2.x; ở Boot 3 tracing được làm bằng **Micrometer Tracing**.

Micrometer Tracing là một facade, bên dưới chọn bridge Brave hoặc OpenTelemetry, và exporter như Zipkin hoặc OTLP. traceId và spanId vẫn tự động được đưa vào MDC để in trong log. Observation API của Micrometer thống nhất việc sinh metric và span từ một lần instrument. Xem Phần 9.2.

Điểm cộng: nhắc OpenTelemetry Java agent như một lựa chọn instrument không cần sửa code, và việc phải dùng builder do Spring cung cấp để được instrument tự động.

</details>

**Q8. Database per service nghĩa là gì? Tại sao?**
<details><summary>Đáp án</summary>

Mỗi service sở hữu schema hoặc database riêng, service khác không được truy cập trực tiếp mà chỉ đi qua API hoặc event.

Lý do: giữ coupling lỏng (đổi schema không làm vỡ service khác), deploy độc lập, chọn loại DB phù hợp cho từng service (polyglot persistence), cô lập tải. Hệ quả: không JOIN chéo service được, nên phải dùng API composition hoặc dựng read model kiểu CQRS; không có transaction ACID xuyên service, nên phải dùng Saga và Outbox.

Điểm cộng: mức tối thiểu chấp nhận được là schema riêng trên cùng server với user DB riêng để giảm chi phí, miễn là không truy cập chéo.

</details>

### Trung cấp

**Q9. Khi nào KHÔNG nên dùng microservices?**
<details><summary>Đáp án</summary>

Khi team nhỏ, domain chưa rõ, chưa có nền tảng DevOps và observability, hoặc không có nhu cầu thật về scale và deploy độc lập; khi đó modular monolith là lựa chọn tốt hơn.

Các trường hợp khác: yêu cầu strong consistency chặt chẽ xuyên nhiều thực thể, yêu cầu độ trễ cực thấp, hoặc lý do chỉ là "công nghệ đang hot". Xem Phần 1.4.

Điểm cộng: kể một tình huống thực tế kiểu "team 5 dev chia 20 service rồi phải gộp lại"; nhắc khái niệm "Microservice Premium" và lời khuyên "MonolithFirst" của Martin Fowler.

</details>

**Q10. Modular monolith khác monolith truyền thống thế nào?**
<details><summary>Đáp án</summary>

Modular monolith vẫn deploy thành một đơn vị, nhưng có ranh giới module rõ ràng được ép buộc bằng công cụ, và các module chỉ giao tiếp qua API hoặc event công khai.

Mỗi module sở hữu dữ liệu của mình (schema riêng hoặc các bảng có owner rõ ràng). Ranh giới được ép bằng package-private, Maven/Gradle multi-module, JPMS, ArchUnit hoặc Spring Modulith (`ApplicationModules.verify()`). Monolith truyền thống thì module nào cũng có thể gọi thẳng vào nội bộ module khác. Xem Phần 1.5.

Điểm cộng: modular monolith là bước trung gian giúp việc tách service sau này rẻ hơn; Spring Modulith có event publication registry lưu event bền vững để không mất event.

</details>

**Q11. Retry nên cấu hình thế nào cho đúng?**
<details><summary>Đáp án</summary>

Chỉ retry lỗi transient, chỉ với thao tác idempotent hoặc có idempotency key, giới hạn 2–3 lần, có exponential backoff và jitter.

Thêm vào đó: chỉ retry ở một tầng, kết hợp circuit breaker để dừng retry khi dependency đã chết, và đảm bảo tổng thời gian retry nằm trong timeout budget của caller. Không retry lỗi 4xx vì thử lại vẫn sai. Xem Phần 8.4.

Điểm cộng: giải thích retry amplification (3 tầng mỗi tầng 3 lần thành 27 request) và thundering herd (vì sao cần jitter).

</details>

**Q12. Bulkhead khác Rate Limiter thế nào?**
<details><summary>Đáp án</summary>

Rate limiter giới hạn **tần suất** (N call mỗi giây), còn bulkhead giới hạn **số call đang chạy đồng thời**.

Ví dụ: dependency phản hồi chậm 10 giây, lưu lượng 10 request/giây. Rate limiter thấy 10 request/giây là hợp lệ nên cho qua, nhưng số call đồng thời lên tới khoảng 100. Bulkhead giới hạn 20 sẽ chặn ngay từ call thứ 21. Resilience4j có `SemaphoreBulkhead` (chạy trên thread gọi) và `ThreadPoolBulkhead` (pool riêng). Xem Phần 8.5.

Điểm cộng: nhắc rằng với virtual threads, bulkhead dạng semaphore vẫn cần để bảo vệ downstream và connection pool.

</details>

**Q13. Thứ tự Retry và CircuitBreaker nên thế nào?**
<details><summary>Đáp án</summary>

Mặc định trong Resilience4j, Retry bọc ngoài CircuitBreaker, và đó thường là thứ tự hợp lý.

Vì Retry ở ngoài, mỗi lần thử đều được circuit breaker ghi nhận nên mạch phản ứng nhanh. Khi mạch mở, các lần retry nhận ngay `CallNotPermittedException`, nên cần cấu hình Retry không retry exception này. Nếu đặt CircuitBreaker ở ngoài Retry, cả chuỗi 3 lần thử chỉ tính là một kết quả và mạch phản ứng chậm hơn. Thứ tự đầy đủ: `Retry(CircuitBreaker(RateLimiter(TimeLimiter(Bulkhead(function)))))`. Xem Phần 8.3.

Điểm cộng: biết có thể đổi thứ tự qua các property `...AspectOrder`, và `@TimeLimiter` chỉ áp dụng cho method trả về `CompletableFuture` hoặc kiểu reactive.

</details>

**Q14. Làm sao truyền trace context qua Kafka hoặc `@Async`?**
<details><summary>Đáp án</summary>

Với Kafka, bật observation cho template và listener để context đi trong header `traceparent`; với `@Async`, dùng task decorator để copy context sang thread mới.

Cụ thể với Kafka: `spring.kafka.template.observation-enabled=true` và `spring.kafka.listener.observation-enabled=true`; Micrometer Tracing sẽ ghi context vào header khi gửi và đọc ra khi nhận. Với `@Async`/executor: dùng `ContextPropagatingTaskDecorator` (Boot 3.2+) hoặc `ContextSnapshot` của Micrometer Context Propagation để copy ThreadLocal. Với Reactor: `Hooks.enableAutomaticContextPropagation()`.

Điểm cộng: giải thích gốc rễ vấn đề là context nằm trong ThreadLocal, nên đổi thread là mất; và executor tự tạo bằng `new` sẽ không được Spring gắn decorator.

</details>

**Q15. Config Server refresh hoạt động thế nào? Có rủi ro gì?**
<details><summary>Đáp án</summary>

Gọi `/actuator/refresh` thì `ContextRefresher` tải lại `Environment`, rebind các bean `@ConfigurationProperties` và tạo lại các bean `@RefreshScope`; Spring Cloud Bus lan truyền việc này tới mọi instance.

Chi tiết: sau khi tải lại, Spring phát `EnvironmentChangeEvent`; bean `@RefreshScope` thực chất được inject dưới dạng proxy, bean thật phía sau bị hủy và được tạo lại ở lần truy cập tiếp theo. Rủi ro: trong lúc lan truyền, các instance chạy config khác nhau; bean không thuộc refresh scope sẽ không đổi; và một config sai được áp dụng tức thì cho cả cụm. Xem Phần 6.3.

Điểm cộng: nói rằng nhiều team chọn immutable config cộng rolling restart vì dễ kiểm soát và rollback hơn.

</details>

**Q16. REST hay gRPC cho giao tiếp nội bộ?**
<details><summary>Đáp án</summary>

gRPC khi cần hiệu năng cao, payload nhiều, streaming hoặc đa ngôn ngữ với contract chặt; REST khi cần đơn giản, dễ debug, hoặc có client là trình duyệt và bên thứ ba.

gRPC dùng Protocol Buffers nhị phân trên HTTP/2 và sinh code từ file `.proto`. Nhưng vì kết nối HTTP/2 được giữ lâu dài và nhiều request đi trên cùng kết nối, load balancer L4 không phân tán đều được; cần load balancer L7 (Envoy, Istio) hoặc load balancing phía client. Xem Phần 10.3.

Điểm cộng: nêu được vấn đề load balancing của gRPC trên Kubernetes, vì đây là chi tiết thường chỉ người từng vận hành mới biết.

</details>

**Q17. API versioning bạn chọn cách nào?**
<details><summary>Đáp án</summary>

Tôi dùng URI path cho major version vì rõ ràng, dễ route ở gateway và dễ cache, nhưng ưu tiên giữ tương thích ngược để hạn chế phải tăng version.

Giữ tương thích bằng cách chỉ thêm field optional, client là tolerant reader, đổi tên field theo kiểu expand-contract. Khi buộc phải có version mới thì hỗ trợ song song N và N-1, công bố lịch deprecation (header `Deprecation`, `Sunset`), và chạy contract test. Xem Phần 11.

Điểm cộng: biết Spring Framework 7 (Boot 4) có hỗ trợ versioning chính thức, còn ở Spring 6 phải tự làm qua path hoặc điều kiện `headers`.

</details>

### Senior

**Q18. Thiết kế resilience cho luồng checkout gọi Inventory, Payment, Shipping.**
<details><summary>Đáp án</summary>

Inventory và Payment gọi đồng bộ với timeout chặt và circuit breaker, Shipping chuyển sang bất đồng bộ qua event, toàn bộ luồng là một Saga có compensating action.

Chi tiết từng dependency:
- **Inventory reserve**: gọi đồng bộ, timeout 1–2 giây, circuit breaker, retry tối đa 2 lần kèm idempotency key để retry không giữ hàng hai lần.
- **Payment**: gọi đồng bộ với timeout chặt, **không retry mù quáng** vì có rủi ro trừ tiền hai lần; dùng idempotency key phía nhà cung cấp thanh toán. Nếu timeout mà không rõ kết quả, đánh dấu đơn `PAYMENT_PENDING` và đối soát (reconcile) sau bằng job hoặc callback.
- **Shipping**: bất đồng bộ qua event `OrderPaid`, không chặn checkout.
- Mỗi dependency có bulkhead riêng. Có fallback cho dữ liệu đọc phụ (giá gợi ý, sản phẩm liên quan), nhưng thao tác ghi thì báo lỗi rõ ràng.
- Toàn bộ là một Saga: thanh toán thất bại thì nhả hàng đã giữ; có lỗi sau khi thanh toán thì hoàn tiền.
- Observability: trace xuyên luồng, metric tỉ lệ checkout thành công, cảnh báo theo SLO.

Điểm cộng: nhấn mạnh trạng thái "không rõ kết quả" (timeout ở payment) và cách xử lý bằng reconcile; đây là chỗ phân biệt người từng làm thật.

</details>

**Q19. Hệ thống đang bị cascading failure, bạn xử lý ra sao (cả tức thời và lâu dài)?**
<details><summary>Đáp án</summary>

Tức thời: tìm service gốc, giảm tải và cắt bớt lưu lượng để hệ thống hồi lại; lâu dài: bổ sung timeout, circuit breaker, bulkhead và giảm phụ thuộc đồng bộ.

Tức thời: xác định service gốc bằng tracing và metric (latency tăng vọt, thread pool hoặc connection pool cạn); giảm tải bằng rate limit ở gateway, tắt tính năng không thiết yếu bằng feature flag, load shedding (trả 503 sớm thay vì để request xếp hàng); scale service gốc nếu do thiếu tài nguyên; rollback nếu sự cố bắt đầu sau một lần deploy.

Lâu dài: timeout ở mọi call, circuit breaker, bulkhead, retry budget, chuyển những phần không cần đồng bộ sang event, capacity planning, chaos testing, SLO và cảnh báo theo burn rate.

Điểm cộng: giải thích được vì sao service chậm nguy hiểm hơn service chết (nó giữ thread của caller).

</details>

**Q20. Bạn có dùng Eureka khi chạy trên Kubernetes không? Vì sao?**
<details><summary>Đáp án</summary>

Thường là không, vì Kubernetes Service, DNS và readiness probe đã đủ cho discovery, còn thêm Eureka sẽ tạo ra hai nguồn sự thật về health.

Nếu cần `DiscoveryClient` hoặc đọc config từ ConfigMap, tôi dùng Spring Cloud Kubernetes. Tôi chỉ giữ Eureka khi hệ thống hybrid (một phần ngoài Kubernetes) hoặc cần load balancing phía client tinh vi như theo zone hay trọng số. Xem Phần 5.4.

Điểm cộng: nhắc service mesh (Istio, Linkerd) có thể đảm nhận cả retry, mTLS, circuit breaking ở tầng hạ tầng; khi dùng mesh phải tránh retry trùng ở cả mesh và ứng dụng.

</details>

**Q21. Làm sao chia một monolith lớn thành microservices?**
<details><summary>Đáp án</summary>

Xác định bounded context, modular hóa ngay trong monolith trước, rồi tách dần từng context bằng Strangler Fig; phần khó nhất là tách dữ liệu.

Các bước:
1. Dùng event storming và DDD để xác định bounded context.
2. Modular hóa trong monolith trước: ranh giới package, tách schema.
3. Chọn context ít phụ thuộc mà có giá trị cao (thay đổi nhiều hoặc cần scale riêng) để tách đầu tiên.
4. Dùng Strangler Fig: gateway chuyển route dần; Anti-Corruption Layer cô lập mô hình cũ.
5. Tách dữ liệu: trong giai đoạn chuyển tiếp, đồng bộ dữ liệu bằng CDC hoặc event, rồi mới chuyển quyền sở hữu dữ liệu sang service mới.
6. Dựng nền tảng trước: CI/CD, observability, contract test.

Điểm cộng: nhấn mạnh tránh "tách code nhưng vẫn chung DB", vì đó chính là distributed monolith.

</details>

**Q22. Một request chậm p99 tăng từ 200ms lên 3s, bạn điều tra thế nào?**
<details><summary>Đáp án</summary>

Đi từ metric để khoanh vùng, sang trace để thấy bước chậm, rồi log và metric tài nguyên để tìm nguyên nhân.

Các bước:
- Dashboard RED: tăng ở endpoint nào, instance nào, bắt đầu từ khi nào (có trùng một lần deploy không?).
- Xem các trace mẫu ở p99: span nào chiếm thời gian (DB, HTTP gọi downstream, hay chờ lấy connection).
- Metric tài nguyên: số request đang chờ connection của HikariCP, thread pool, thời gian GC pause, CPU bị throttling trong container.
- Tra log theo traceId của các request chậm.
- Nguyên nhân hay gặp: N+1 query, thiếu index khi dữ liệu tăng, pool cạn vì transaction dài, downstream chậm mà không có timeout, GC do memory leak, "hàng xóm ồn ào" (noisy neighbor) trên cùng node.

Điểm cộng: nhắc exemplar (liên kết một điểm metric với một trace cụ thể) và profiling liên tục bằng async-profiler hoặc JFR.

</details>

**Q23. Gateway Spring Cloud Gateway bị nghẽn khi tải cao, nguyên nhân phổ biến?**
<details><summary>Đáp án</summary>

Nguyên nhân phổ biến nhất là có code blocking trong filter (JDBC, `RestTemplate`, `block()`) làm nghẽn event loop của Netty.

Các nguyên nhân khác: ghi log đồng bộ quá nhiều; rate limiter Redis chậm; chưa cấu hình connection pool của HttpClient phía gateway; body lớn bị buffer toàn bộ (ví dụ khi dùng `ModifyRequestBody`). Giải pháp: chuyển sang API reactive, phần buộc phải blocking thì đẩy sang `publishOn(Schedulers.boundedElastic())`, và dùng BlockHound ở môi trường test để phát hiện lời gọi blocking.

Điểm cộng: giải thích được vì sao chỉ một filter blocking cũng ảnh hưởng tới mọi request: event loop chỉ có số ít thread dùng chung cho tất cả.

</details>

**Q24. Observability của bạn cho một hệ 30 service gồm những gì?**
<details><summary>Đáp án</summary>

Log JSON có traceId, metric theo RED và USE, tracing bằng OpenTelemetry, cảnh báo theo SLO, và liên kết được ba thứ đó với nhau.

Cụ thể: log JSON có traceId/spanId, qua Fluent Bit vào OpenSearch hoặc Loki; Micrometer xuất metric cho Prometheus, Grafana có dashboard RED theo service và USE theo hạ tầng; tracing qua OpenTelemetry Collector vào Tempo hoặc Jaeger với sampling (tail-based sampling ở collector để giữ lại trace lỗi hoặc chậm); cảnh báo theo SLO dựa trên error budget burn rate qua Alertmanager; liên kết log, metric, trace bằng exemplar và traceId trong log.

Điểm cộng: chủ động nói về kiểm soát cardinality và chi phí lưu trữ, vì đây là vấn đề thật khi hệ thống lớn.

</details>

**Q25. Vì sao "distributed monolith" tệ hơn monolith?**
<details><summary>Đáp án</summary>

Vì nó gánh toàn bộ chi phí của hệ phân tán mà không nhận được lợi ích nào của microservices.

Chi phí vẫn phải trả: mạng, độ trễ, lỗi từng phần, vận hành nhiều service. Lợi ích thì không có: vẫn phải deploy đồng bộ, vẫn chung database, một thay đổi vẫn lan ra nhiều service. Dấu hiệu nhận biết: shared database, shared library chứa domain model, chuỗi gọi đồng bộ dài, mỗi lần release phải phối hợp nhiều team.

Điểm cộng: đề xuất hướng thoát: gộp các service luôn đi cùng nhau, hoặc tách dữ liệu và chuyển sang giao tiếp bằng event.

</details>

---

## Bẫy thường gặp & câu hỏi follow-up

1. **"Microservices giúp scale tốt hơn."**
   - (a) Câu trả lời sai hay gặp: "Monolith không scale được, nên phải chuyển sang microservices."
   - (b) Vì sao sai: monolith stateless vẫn scale ngang tốt sau load balancer. Interviewer sẽ hỏi ngay "monolith không scale ngang được à?".
   - (c) Trả lời đúng: lợi ích thật là scale *có chọn lọc* (chỉ scale phần nóng) và scale *tổ chức* (nhiều team làm song song, release độc lập).

2. **Fallback trả dữ liệu giả cho thao tác ghi.**
   - (a) Sai: viết fallback cho `charge()` trả về "SUCCESS" để "hệ thống không báo lỗi".
   - (b) Vì sao sai: khách tưởng đã thanh toán trong khi tiền chưa bị trừ; dữ liệu sai lệch không thể tự sửa.
   - (c) Đúng: fallback chỉ dùng cho thao tác đọc (giá trị mặc định, dữ liệu cache). Thao tác ghi phải báo lỗi rõ ràng, hoặc chuyển sang trạng thái chờ và xử lý sau.

3. **Annotation Resilience4j "không chạy".**
   - (a) Sai: "Chắc cấu hình YAML sai."
   - (b) Vì sao sai: nguyên nhân phổ biến nhất là self-invocation (gọi method trong cùng class), method `private`, hoặc class không phải Spring bean, giống hệt bẫy `@Transactional`.
   - (c) Đúng: giải thích annotation chạy qua AOP proxy, chỉ lời gọi từ bên ngoài đi qua proxy mới được áp dụng; cách sửa là tách method sang bean khác.

4. **Retry POST không có idempotency key.**
   - (a) Sai: "Bật retry 3 lần cho mọi request là an toàn hơn."
   - (b) Vì sao sai: request có thể đã được xử lý xong và chỉ có response bị timeout; retry tạo đơn trùng hoặc trừ tiền hai lần.
   - (c) Đúng: chỉ retry thao tác idempotent; với POST phải có idempotency key để server nhận diện và bỏ qua lần gửi trùng.

5. **Timeout lồng nhau sai.**
   - (a) Sai: gateway timeout 5 giây, còn service bên trong retry 3 lần × 3 giây.
   - (b) Vì sao sai: gateway đã trả lỗi cho người dùng, nhưng service bên trong vẫn tiếp tục retry vô ích, tốn tài nguyên và tăng tải cho dependency.
   - (c) Đúng: timeout tầng ngoài phải lớn hơn tổng thời gian thử của tầng trong; lý tưởng là truyền deadline xuống các tầng dưới.

6. **Đưa DB check vào liveness probe.**
   - (a) Sai: "Liveness kiểm tra cả DB cho chắc."
   - (b) Vì sao sai: DB chập chờn làm liveness của mọi pod fail cùng lúc, Kubernetes restart hàng loạt pod, sự cố nhỏ thành sự cố lớn.
   - (c) Đúng: liveness chỉ kiểm tra chính ứng dụng còn sống; dependency nếu cần thì đưa vào readiness.

7. **Kiến thức đã cũ.**
   - (a) Sai: nói Sleuth vẫn dùng được với Boot 3, hoặc đề xuất Hystrix, Ribbon, Zuul cho dự án mới.
   - (b) Vì sao sai: bộ Netflix này đã bị loại từ Spring Cloud 2020.0, Sleuth không hỗ trợ Boot 3.
   - (c) Đúng: Resilience4j, Spring Cloud LoadBalancer, Spring Cloud Gateway, Micrometer Tracing.

8. **Tự tạo HTTP client bằng `RestClient.create()` hoặc `new RestTemplate()`.**
   - (a) Sai: "Tạo client ở đâu cũng như nhau."
   - (b) Vì sao sai: client tự tạo không có interceptor của `@LoadBalanced`, cũng không có tracing và metrics tự động.
   - (c) Đúng: inject builder do Spring Boot cung cấp (`RestClient.Builder`, `WebClient.Builder`) rồi build.

9. **Quên `MDC.remove`.**
   - (a) Sai: chỉ `MDC.put` mà không xóa.
   - (b) Vì sao sai: thread pool tái sử dụng thread, correlation id của request cũ rò sang log của request mới, làm sai lệch việc điều tra.
   - (c) Đúng: luôn xóa trong khối `finally`.

10. **Tag metric high cardinality.**
    - (a) Sai: gắn `userId` hoặc URL thô chứa id làm tag "để dễ lọc".
    - (b) Vì sao sai: mỗi giá trị tag tạo một time series, số time series bùng nổ, Prometheus sập.
    - (c) Đúng: tag chỉ chứa giá trị hữu hạn (endpoint dạng template, mã trạng thái); muốn xem theo user thì dùng log hoặc trace.

11. **Follow-up "nếu Eureka server chết thì sao?"**
    - (a) Sai: "Cả hệ thống không gọi được nhau."
    - (b) Vì sao sai: client cache registry cục bộ.
    - (c) Đúng: client vẫn gọi được các instance đã biết, chỉ là instance mới không đăng ký được; production chạy cụm Eureka với peer replication.

12. **Follow-up "circuit breaker mở thì người dùng thấy gì?"**
    - (a) Sai: "Người dùng thấy lỗi 500."
    - (b) Vì sao sai: như vậy là chưa thiết kế trải nghiệm khi có sự cố.
    - (c) Đúng: thiết kế degrade có chủ đích: ẩn phần gợi ý, hiển thị dữ liệu cache, thông báo thử lại sau, hoặc nhận yêu cầu vào hàng đợi để xử lý sau.

---

## Bài tập thực hành

1. **Gateway + 2 service**: dựng Spring Cloud Gateway với route `/api/orders/**` và `/api/inventory/**` tới hai service qua Eureka (`lb://`). Thêm `CorrelationIdFilter` ở Phần 4.4, kiểm tra header xuất hiện trong log của cả hai service.
2. **Circuit breaker thực nghiệm**: inventory-service có endpoint `/slow?ms=3000` và `/fail`. Order-service gọi qua Feign với Resilience4j. Bắn tải bằng `hey` hoặc JMeter, quan sát `/actuator/circuitbreakers` và metric `resilience4j_circuitbreaker_state` chuyển CLOSED → OPEN → HALF_OPEN.
3. **Retry storm**: dựng chuỗi A → B → C, mỗi tầng retry 3 lần. Đếm số request C nhận được khi C lỗi. Sau đó chỉ để retry ở A và so sánh.
4. **Tracing end-to-end**: thêm Micrometer Tracing và OTLP exporter, chạy Jaeger hoặc Zipkin bằng Docker Compose, xem trace xuyên Gateway → Order → Inventory → Kafka consumer.
5. **Bulkhead**: viết test chứng minh khi dependency X chậm, request tới dependency Y vẫn được phục vụ nhờ bulkhead riêng.
6. **Modular monolith**: tạo ứng dụng với 3 module `order`, `inventory`, `payment`, viết test Spring Modulith `verify()` và ArchUnit; cố tình vi phạm ranh giới để thấy test fail.

---

## Tài liệu tham khảo

- Spring Cloud: https://spring.io/projects/spring-cloud
- Spring Cloud Gateway, OpenFeign, Netflix, Config, LoadBalancer docs: https://docs.spring.io/spring-cloud/
- Spring Modulith: https://spring.io/projects/spring-modulith
- Resilience4j: https://resilience4j.readme.io/
- Micrometer & Micrometer Tracing: https://micrometer.io/
- OpenTelemetry: https://opentelemetry.io/
- Spring Boot Reference (Actuator, Observability): https://docs.spring.io/spring-boot/
- Martin Fowler — Microservices, MonolithFirst, Strangler Fig: https://martinfowler.com/
- Sam Newman — *Building Microservices* (2nd ed.), *Monolith to Microservices*
- Chris Richardson — *Microservices Patterns*; https://microservices.io/
- Michael Nygard — *Release It!* (circuit breaker, bulkhead, stability patterns)
- Eric Evans — *Domain-Driven Design*; Vaughn Vernon — *Implementing Domain-Driven Design*
- gRPC: https://grpc.io/
