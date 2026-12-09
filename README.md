# 🎯 Lộ trình ôn phỏng vấn Senior Java / Spring Developer

> Dành cho: dev chuyển từ .NET sang Java, đã code Java khoảng 1 năm, cần **hệ thống hóa kiến thức** để phỏng vấn vị trí **Senior**.
> Phiên bản mục tiêu: **Java 17/21 (LTS), Spring Boot 3.x, Spring Framework 6, Hibernate 6**.

---

## 1. Interviewer kỳ vọng gì ở một Senior Java?

Một Senior không bị đánh giá ở việc *thuộc định nghĩa*, mà ở việc:

| Tiêu chí | Junior/Mid trả lời | Senior trả lời |
|---|---|---|
| **Cơ chế** | "`@Transactional` để mở transaction" | "Spring tạo proxy (JDK/CGLIB) quanh bean, `TransactionInterceptor` mở transaction qua `PlatformTransactionManager`, nên gọi nội bộ `this.method()` không qua proxy và sẽ không có transaction" |
| **Trade-off** | "Dùng microservices cho dễ scale" | "Microservices đổi độ phức tạp code lấy độ phức tạp vận hành: network, distributed transaction, observability. Team nhỏ thì modular monolith hợp lý hơn" |
| **Kinh nghiệm production** | Lý thuyết GC | "Từng gặp p99 latency tăng do Full GC, đọc GC log thấy old gen đầy vì cache không giới hạn, đã chuyển sang Caffeine có maximumSize" |
| **Thiết kế** | Vẽ được class | Thiết kế hệ thống, ước lượng tải, chỉ ra bottleneck, cách scale |
| **Dẫn dắt** | Làm task được giao | Review code, mentor, ra quyết định kỹ thuật, nói chuyện với BA/PO |

👉 Khi ôn mỗi chủ đề, luôn tự hỏi 3 câu: **Nó hoạt động bên trong ra sao? Khi nào KHÔNG nên dùng? Mình đã gặp lỗi gì với nó?**

---

## 2. Cấu trúc thư mục

> ⏱️ **Ít thời gian?** Đọc [short-version/](short-version/): bản rút gọn chỉ gồm các chủ đề cốt lõi Java và Spring (01–08), mỗi khái niệm có link nhảy về đúng Phần trong bản đầy đủ khi cần đào sâu.

| # | Thư mục / File | Nội dung | Ưu tiên |
|---|---|---|---|
| 00 | [00-dotnet-to-java-cheatsheet.md](00-dotnet-to-java-cheatsheet.md) | Bảng ánh xạ .NET ↔ Java: đọc **đầu tiên** | ⭐⭐⭐ |
| 01 | [01-java-core/](01-java-core/) | OOP, Collections, Generics, Exceptions, Java 8 → 21 | ⭐⭐⭐ |
| 02 | [02-jvm/](02-jvm/) | Bộ nhớ, GC, class loading, JIT, tuning, troubleshooting | ⭐⭐⭐ |
| 03 | [03-concurrency/](03-concurrency/) | Thread, JMM, lock, Executor, CompletableFuture, Virtual Threads | ⭐⭐⭐ |
| 04 | [04-spring-core/](04-spring-core/) | IoC/DI, bean lifecycle, AOP, proxy, `@Transactional` | ⭐⭐⭐ |
| 05 | [05-spring-boot/](05-spring-boot/) | Auto-configuration, config, profiles, Actuator | ⭐⭐⭐ |
| 06 | [06-spring-web/](06-spring-web/) | Spring MVC, REST, validation, exception handling, WebFlux | ⭐⭐⭐ |
| 07 | [07-data-access/](07-data-access/) | JPA/Hibernate, N+1, Spring Data, SQL, index | ⭐⭐⭐ |
| 08 | [08-spring-security/](08-spring-security/) | Filter chain, JWT, OAuth2/OIDC, OWASP | ⭐⭐ |
| 09 | [09-microservices/](09-microservices/) | Spring Cloud, resilience, Kafka, Saga, Outbox | ⭐⭐⭐ |
| 10 | [10-testing/](10-testing/) | JUnit 5, Mockito, Spring test slices, Testcontainers | ⭐⭐ |
| 11 | [11-design-and-architecture/](11-design-and-architecture/) | SOLID, design patterns, Clean/Hexagonal, System Design | ⭐⭐⭐ |
| 12 | [12-build-devops/](12-build-devops/) | Maven/Gradle, Docker, Kubernetes, CI/CD | ⭐⭐ |
| 13 | [13-senior-soft-skills/](13-senior-soft-skills/) | Behavioral, kể dự án theo STAR, câu hỏi ngược | ⭐⭐⭐ |
| 15 | [15-advanced-microservice-patterns/](15-advanced-microservice-patterns/) | **Bài toán microservice kinh điển ở công ty lớn**: idempotency key, outbox/inbox/CDC, Kafka khi vận hành thật, work queue & head-of-line blocking, partitioning/lease/fencing, resilience & chịu tải, cache/read model/đối soát. Mỗi phần đi từ *bài toán → giải pháp → lý thuyết → công ty nào đang dùng* | ⭐⭐⭐ |

### Danh sách file chi tiết

```
JavaTutorial/
├── README.md                                   ← bạn đang ở đây
├── pom.xml                                     ← project Maven gốc gom code mẫu của mọi thư mục
├── 00-dotnet-to-java-cheatsheet.md             (mỗi thư mục chủ đề còn có examples/ chứa code mẫu chạy được)
├── 01-java-core/
│   ├── 01-oop-va-ngon-ngu-co-ban.md
│   ├── 02-collections-framework.md
│   ├── 03-generics-exceptions.md
│   └── 04-java8-den-21-features.md
├── 02-jvm/
│   ├── 01-jvm-memory-gc.md
│   └── 02-classloading-jit-tuning.md
├── 03-concurrency/
│   ├── 01-thread-co-ban-va-dong-bo.md
│   ├── 02-java-memory-model-locks-atomic.md
│   ├── 03-executor-completablefuture.md
│   └── 04-concurrent-collections-virtual-threads.md
├── 04-spring-core/
│   ├── 01-ioc-di-bean.md
│   └── 02-aop-proxy-transaction.md
├── 05-spring-boot/
│   └── 01-spring-boot-auto-config.md
├── 06-spring-web/
│   ├── 01-spring-mvc-rest-api.md
│   └── 02-webflux-reactive.md
├── 07-data-access/
│   ├── 01-jpa-hibernate.md
│   └── 02-spring-data-sql-database.md
├── 08-spring-security/
│   └── 01-spring-security-jwt-oauth2.md
├── 09-microservices/
│   ├── 01-microservices-spring-cloud.md
│   └── 02-messaging-distributed-transaction.md
├── 10-testing/
│   └── 01-testing-junit-mockito-spring.md
├── 11-design-and-architecture/
│   ├── 01-solid-design-patterns-clean-code.md
│   └── 02-system-design.md
├── 12-build-devops/
│   └── 01-maven-gradle-docker-k8s-cicd.md
├── 13-senior-soft-skills/
│   └── 01-behavioral-va-kinh-nghiem-du-an.md
└── 15-advanced-microservice-patterns/          ← bài toán kinh điển cho hệ thống lớn, phức tạp
    ├── 01-idempotency-va-retry-an-toan.md       (idempotency key, trạng thái UNKNOWN, đối soát, retry storm)
    ├── 02-outbox-inbox-cdc-nang-cao.md          (dual-write, outbox SKIP LOCKED, Debezium, inbox, effectively-once)
    ├── 03-kafka-nang-cao-van-hanh.md            (consumer lag, rebalance storm, hot partition, EOS, schema evolution)
    ├── 04-work-queue-va-head-of-line-blocking.md (Kafka làm work queue, Parallel Consumer, share groups, RabbitMQ/SQS, Temporal)
    ├── 05-dong-thoi-phan-tan-partitioning-lease.md (sticky routing, single-writer, lease, fencing token, Snowflake ID)
    ├── 06-resilience-va-chiu-tai.md             (timeout budget, bulkhead sizing, load shedding, rate limit phân tán)
    └── 07-du-lieu-phan-tan-cache-cqrs.md        (read model, cache stampede, hot key, sharding, reconciliation)
```

Mỗi file đều theo cùng một khung:
1. **Checklist kiến thức** (tick `[x]` khi đã nắm chắc)
2. **Lý thuyết cốt lõi** kèm code
3. **Góc nhìn từ .NET**
4. **Câu hỏi phỏng vấn**: Cơ bản / Trung cấp / Senior, đáp án ẩn trong `<details>`, cứ tự trả lời trước rồi mới mở ra xem
5. **Bẫy thường gặp & follow-up**
6. **Bài tập thực hành**
7. **Tài liệu tham khảo**

> 💡 Mở bằng VS Code (Ctrl+Shift+V để preview) hoặc IntelliJ để thấy các khối `<details>` thu gọn được.

### Code mẫu để chạy thử và "chọc ngoáy"

Đọc lý thuyết xong thì nên chạy code để thấy tận mắt. Mỗi thư mục chủ đề (trừ 13) có thư mục con **`examples/`**. Đó là một module Maven gồm các ví dụ nhỏ, mỗi ví dụ minh họa một khái niệm trong file `.md` cùng thư mục, ví dụ race condition, `volatile`, self-invocation `@Transactional`, N+1, circuit breaker... Đầu mỗi file có comment ghi rõ: ví dụ minh họa điều gì, liên kết tới Phần nào trong file `.md`, cách chạy, kết quả mong đợi, và mục **"Thử chọc ngoáy"** gợi ý những chỗ nên sửa để xem kết quả thay đổi ra sao. File `examples/README.md` của từng thư mục liệt kê các ví dụ và thứ tự nên chạy.

Yêu cầu: JDK 21 trở lên và Maven 3.9 trở lên. Các ví dụ dùng **Spring Boot 3.5** và H2 in-memory, nên không cần cài database, Kafka hay Redis.

- **Trong IntelliJ**: chọn *File → Open*, chọn file `pom.xml` ở thư mục gốc rồi *Open as Project*. Sau đó bấm nút ▶ cạnh hàm `main` hoặc cạnh test.
- **Bằng dòng lệnh**:
  ```bash
  mvn -q test                                    # build và chạy test của tất cả module
  mvn -q -f 07-data-access/examples/pom.xml test # chỉ một module
  ```

---

## 3. Lịch ôn đề xuất

### Phương án A: 4 tuần (khuyên dùng)

| Tuần | Ngày | Chủ đề | Output cần có |
|---|---|---|---|
| **1: Nền tảng Java** | 1 | 00-cheatsheet + 01/01 OOP | Giải thích được equals/hashCode, immutability |
| | 2 | 01/02 Collections | Vẽ được HashMap internals trên giấy |
| | 3 | 01/03 Generics, Exceptions + 01/04 Java 8–21 | Viết stream groupingBy không cần tra |
| | 4 | 02/01 JVM memory, GC | Phân biệt G1 / ZGC, kể được 1 ca memory leak |
| | 5 | 02/02 Class loading, JIT, troubleshooting | Biết dùng jstack/jcmd/JFR |
| | 6–7 | 03/01 + 03/02 Thread, JMM, lock | Giải thích happens-before, volatile |
| **2: Concurrency + Spring Core** | 8 | 03/03 Executor, CompletableFuture | Giải thích ThreadPoolExecutor nhận task thế nào |
| | 9 | 03/04 Concurrent collections, Virtual Threads | Biết pinning là gì |
| | 10–11 | 04/01 IoC, DI, bean lifecycle | Vẽ lifecycle bean từ đầu đến cuối |
| | 12–13 | 04/02 AOP, proxy, `@Transactional` | Trả lời trôi chảy 7 propagation + self-invocation |
| | 14 | 05/01 Spring Boot auto-config | Tự viết được 1 custom starter nhỏ |
| **3: Web + Data + Security** | 15 | 06/01 Spring MVC, REST | Vẽ DispatcherServlet flow |
| | 16 | 06/02 WebFlux (đọc lướt nếu JD không yêu cầu) | So sánh WebFlux vs Virtual Threads |
| | 17–18 | 07/01 JPA/Hibernate | Giải được N+1 bằng 3 cách |
| | 19 | 07/02 Spring Data, SQL, index | Giải thích composite index, EXPLAIN |
| | 20 | 08/01 Security, JWT, OAuth2 | Vẽ security filter chain + OAuth2 Auth Code flow |
| | 21 | 10/01 Testing | Phân biệt `@SpringBootTest` và test slice |
| **4: Kiến trúc + Mock interview** | 22 | 09/01 Microservices, Spring Cloud | Giải thích circuit breaker states |
| | 23 | 09/02 Kafka, Saga, Outbox | Vẽ Outbox pattern |
| | 24 | 11/01 SOLID, design patterns | Chỉ ra 5 pattern Spring dùng |
| | 25–26 | 11/02 System design | Tự giải 2 đề trong 45 phút, nói thành tiếng |
| | 27 | 12/01 DevOps + 13/01 Soft skills | Chuẩn bị 5 câu chuyện STAR, tập pitch dự án 3 phút |
| | 28 | **Mock interview**: lấy ngẫu nhiên 30 câu ⭐⭐⭐ trong các file | Ghi lại câu trả lời còn yếu → ôn lại |
| **5 (nâng cao, nên có nếu ứng tuyển công ty lớn)** | 29 | 15/01 Idempotency + 15/02 Outbox/Inbox | Thiết kế được API thanh toán chống trừ tiền 2 lần |
| | 30 | 15/03 Kafka vận hành + 15/04 Work queue | Giải thích vì sao Kafka làm work queue bị lag và 3 cách xử lý |
| | 31 | 15/05 Partitioning, lease, fencing | Vẽ được kịch bản split-brain và cách fencing token chặn nó |
| | 32 | 15/06 Resilience + 15/07 Cache, read model | Tính được size thread pool/connection pool bằng Little's Law |

### Phương án B: 1 tuần (gấp)
Chỉ đọc mục **Checklist** + phần **câu hỏi Senior** + **Bẫy thường gặp** của các file ⭐⭐⭐, theo thứ tự:
`00 → 04 → 07/01 → 03 → 01/02 → 02/01 → 05 → 06/01 → 09 → 15/01 → 15/04 → 11/02 → 13`

---

## 4. Top 40 câu hỏi "chắc chắn gặp" (tự kiểm tra nhanh)

Trả lời được trơn tru ≥ 35/40 câu là đã sẵn sàng. Câu nào bí thì mở file tương ứng.

> Ký hiệu `→ 03/04` nghĩa là đáp án nằm ở **thư mục 03, file số 04**, tức `03-concurrency/04-concurrent-collections-virtual-threads.md`.

#### Java Core & JVM

1. `equals()` và `hashCode()`: contract là gì, chuyện gì xảy ra nếu chỉ override một cái? → 01/01
2. Vì sao `String` immutable? String pool hoạt động thế nào? → 01/01
3. HashMap hoạt động bên trong ra sao (hash, bucket, collision, treeify, resize)? → 01/02
4. `ArrayList` và `LinkedList`: chọn cái nào, vì sao thực tế gần như luôn chọn `ArrayList`? → 01/02
5. Checked và unchecked exception, quan điểm của bạn? → 01/03
6. Type erasure là gì, PECS là gì? → 01/03
7. Stream: lazy evaluation, `map` khác `flatMap`, parallel stream có rủi ro gì? → 01/04
8. Cấu trúc bộ nhớ JVM, Metaspace khác PermGen ra sao? → 02/01
9. G1 và ZGC khác nhau thế nào, bạn chọn GC dựa trên tiêu chí gì? → 02/01
10. Memory leak trong Java có thể xảy ra không? Cho ví dụ và cách điều tra. → 02/01, 02/02
11. Service bị CPU 100% trên production, bạn xử lý thế nào? → 02/02

#### Concurrency

12. `volatile` đảm bảo gì và không đảm bảo gì? → 03/02
13. `synchronized` và `ReentrantLock` khác nhau thế nào? → 03/02
14. Happens-before là gì? → 03/02
15. Giải thích các tham số của `ThreadPoolExecutor` và luồng xử lý khi submit task. → 03/03
16. `CompletableFuture`: `thenApply` khác `thenCompose` ra sao, executor mặc định là gì? → 03/03
17. `ConcurrentHashMap` ở Java 8 hoạt động thế nào? → 03/04
18. Virtual Threads là gì, khi nào không nên dùng? → 03/04

#### Spring

19. IoC/DI là gì, vì sao nên dùng constructor injection? → 04/01
20. Mô tả lifecycle của một bean. → 04/01
21. Các bean scope, inject prototype vào singleton thì sao? → 04/01
22. Spring giải quyết circular dependency thế nào? → 04/01
23. AOP trong Spring hoạt động ra sao, JDK proxy và CGLIB khác nhau thế nào? → 04/02
24. Vì sao `@Transactional` không chạy khi gọi method trong cùng class? → 04/02
25. Các propagation, phân biệt `REQUIRED`, `REQUIRES_NEW`, `NESTED`. → 04/02
26. `@Transactional` mặc định rollback với exception nào? → 04/02
27. Auto-configuration của Spring Boot hoạt động thế nào? → 05/01
28. Luồng xử lý một request trong Spring MVC (DispatcherServlet). → 06/01
29. Filter, Interceptor và AOP khác nhau thế nào? → 06/01
30. Xử lý exception toàn cục trong REST API ra sao? → 06/01

#### Data & Security

31. N+1 problem là gì, giải quyết bằng những cách nào? → 07/01
32. `LazyInitializationException` từ đâu ra, Open Session In View là gì? → 07/01
33. Optimistic và pessimistic locking, khi nào dùng cái nào? → 07/01
34. Index: composite index, quy tắc leftmost prefix, khi nào index không được dùng? → 07/02
35. Spring Security filter chain, luồng xác thực bằng JWT? → 08/01

#### Kiến trúc

36. Circuit breaker hoạt động thế nào (các trạng thái)? → 09/01
37. Đảm bảo nhất quán dữ liệu giữa các microservice ra sao (Saga, Outbox)? → 09/02
38. Kafka đảm bảo thứ tự message thế nào, exactly-once là gì? → 09/02
39. Thiết kế hệ thống chịu 10k TPS. → 11/02
40. Kể về quyết định kỹ thuật khó nhất bạn từng đưa ra. → 13/01

#### Bonus: microservice nâng cao (công ty lớn hay hỏi)

41. Client gọi API thanh toán bị timeout rồi retry, làm sao không trừ tiền 2 lần? Request trùng nên trả về gì? → 15/01
42. Vì sao không được "ghi DB xong rồi gửi Kafka"? Outbox làm relay chạy nhiều instance thế nào mà không gửi trùng hay sai thứ tự? → 15/02
43. Consumer lag tăng liên tục, bạn điều tra theo những bước nào? → 15/03
44. Dùng Kafka làm work queue, một job chạy 30 giây thì chuyện gì xảy ra? Giải quyết thế nào, khi nào nên đổi sang RabbitMQ/SQS/Temporal? → 15/04
45. Hai instance cùng nghĩ mình là chủ của một tài khoản (split-brain). Lease và fencing token giải quyết ra sao? → 15/05
46. Một dependency bị chậm (không chết) kéo sập cả hệ thống như thế nào? Timeout, bulkhead, load shedding đặt ra sao? → 15/06
47. Cache stampede và hot key là gì, xử lý thế nào? → 15/07
48. Read model dựng từ event bị lệch so với dữ liệu gốc, phát hiện và sửa thế nào? → 15/07

---

## 5. Mẹo khi đi phỏng vấn

1. **Trả lời theo cấu trúc**: *định nghĩa ngắn → cơ chế → ví dụ thực tế / trade-off*. Đừng lan man.
2. **Tận dụng background .NET**: "Bên .NET mình dùng EF Core, `DbContext` tương đương persistence context; khác biệt là..." Câu trả lời kiểu này cho thấy bạn có chiều sâu đa nền tảng, đó là một **điểm cộng**, không phải điểm trừ.
3. **Không biết thì nói không biết**, rồi suy luận thành tiếng: "Mình chưa dùng X, nhưng nếu nó hoạt động theo kiểu Y thì mình đoán..."
4. **Luôn có số liệu** khi kể dự án: TPS, latency, số service, kích thước team, mức cải thiện (%).
5. **Hỏi lại để làm rõ** đề system design trước khi vẽ.
6. Chuẩn bị **2–3 câu chuyện production incident** để dùng lại cho nhiều câu hỏi.
