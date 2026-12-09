# Bản rút gọn: Java & Spring cốt lõi

Thư mục này dành cho lúc **không còn nhiều thời gian**. Nó chỉ gồm các chủ đề cốt lõi về **Java** và **Spring**, tức những phần gần như buổi phỏng vấn Senior Java nào cũng hỏi. Mỗi file được chắt lọc từ bản đầy đủ: giữ lại khái niệm hay bị hỏi nhất, cơ chế cốt lõi, bẫy kinh điển và câu trả lời mẫu. Phần lịch sử, chi tiết hiếm gặp, bài tập và các biến thể phụ đã được bỏ đi.

Bản rút gọn ngắn vì **chọn lọc**, chứ không viết cụt. Mỗi khái niệm vẫn được giải thích bằng câu đầy đủ, theo mạch: vấn đề → cơ chế → bẫy → câu trả lời phỏng vấn. Khi muốn đào sâu một mục, bấm link **📖 Chi tiết** để nhảy tới đúng Phần đó trong bản đầy đủ. Muốn xem tận mắt thì chạy ví dụ ở dòng **▶ Chạy thử** (xem cách chạy trong [README gốc](../README.md#code-mẫu-để-chạy-thử-và-chọc-ngoáy)).

## Có gì trong bản rút gọn

| # | File | Nội dung chính |
|---|---|---|
| 01 | [01-java-core.md](01-java-core.md) | equals/hashCode, String, HashMap bên trong, Collections, Generics, Exceptions, Stream/Optional, record/sealed |
| 02 | [02-jvm.md](02-jvm.md) | Vùng nhớ, GC và cách chọn GC, memory leak, OOM, troubleshoot bằng heap dump / thread dump |
| 03 | [03-concurrency.md](03-concurrency.md) | Race condition, synchronized/volatile/JMM, Atomic, Lock, thread pool, CompletableFuture, ConcurrentHashMap, virtual threads |
| 04 | [04-spring-core.md](04-spring-core.md) | IoC/DI, bean scope và lifecycle, AOP và proxy, **self-invocation**, `@Transactional` (propagation, rollback, isolation) |
| 05 | [05-spring-boot.md](05-spring-boot.md) | Auto-configuration hoạt động thế nào, starter, thứ tự ưu tiên cấu hình, profiles, Actuator |
| 06 | [06-spring-web.md](06-spring-web.md) | Luồng request của DispatcherServlet, REST, validation, xử lý lỗi, filter vs interceptor, WebFlux cốt lõi |
| 07 | [07-data-access.md](07-data-access.md) | Persistence context, dirty checking, lazy loading, **N+1**, optimistic/pessimistic lock, isolation, Spring Data |
| 08 | [08-spring-security.md](08-spring-security.md) | Filter chain, authentication vs authorization, JWT, OAuth2/OIDC, 401 vs 403, CSRF/CORS |

## Không có trong bản rút gọn (ôn ở bản đầy đủ)

Những chủ đề sau **vẫn rất quan trọng với vị trí senior**, nhưng cần đọc bản đầy đủ vì phải hiểu sâu mới trả lời được follow-up:

- [00-dotnet-to-java-cheatsheet.md](../00-dotnet-to-java-cheatsheet.md): nên đọc lướt trước tiên, mất khoảng 20 phút.
- [09-microservices/](../09-microservices/) và [15-advanced-microservice-patterns/](../15-advanced-microservice-patterns/): resilience, Kafka, Saga, Outbox, idempotency.
- [10-testing/](../10-testing/): JUnit, Mockito, test slices.
- [11-design-and-architecture/](../11-design-and-architecture/): SOLID, design patterns, system design.
- [12-build-devops/](../12-build-devops/): Maven, Docker, Kubernetes, CI/CD.
- [13-senior-soft-skills/](../13-senior-soft-skills/): kể chuyện theo STAR, câu hỏi behavioral.
- `14-du-an-oms/`: trình bày dự án. **Phần này bắt buộc phải ôn**, vì interviewer sẽ đào sâu dự án của bạn.

## Lịch ôn gợi ý (khoảng 3 ngày)

| Ngày | Đọc | Ghi chú |
|---|---|---|
| 1 | 04 Spring Core → 07 Data Access → 05 Spring Boot | Ba file hay bị hỏi sâu nhất ở vòng Spring. Chạy thử ví dụ self-invocation và N+1. |
| 2 | 03 Concurrency → 01 Java Core → 02 JVM | Concurrency là chỗ phân biệt senior với mid. Chạy thử race condition và thread pool. |
| 3 | 06 Spring Web → 08 Security → tự trả lời phần "Câu hỏi phỏng vấn" của cả 8 file | Câu nào trả lời vấp thì bấm 📖 để đọc lại bản đầy đủ. |

Cách dùng hiệu quả nhất: với mỗi câu hỏi, **tự nói câu trả lời thành tiếng trước** rồi mới mở `Đáp án`. Đọc một câu trả lời thấy "à hiểu rồi" khác rất xa với nói trôi chảy được trước mặt interviewer.
