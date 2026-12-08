# 00. Cheatsheet .NET → Java / Spring

> Mức độ ưu tiên: ⭐⭐⭐ (đọc đầu tiên): Thời gian: 1–1.5 giờ
> Mục đích: dùng kiến thức .NET có sẵn làm "móc treo" cho kiến thức Java, đồng thời nắm rõ **những chỗ giống nhau về tên nhưng khác nhau về hành vi**. Đây là nơi dev chuyển nền tảng hay trả lời sai nhất.

## Mục lục
- [1. Ngôn ngữ](#1-ngôn-ngữ)
- [2. Collections & LINQ ↔ Stream](#2-collections--linq--stream)
- [3. Async & Concurrency](#3-async--concurrency)
- [4. Runtime: CLR ↔ JVM](#4-runtime-clr--jvm)
- [5. Web framework: ASP.NET Core ↔ Spring](#5-web-framework-aspnet-core--spring)
- [6. Data access: EF Core ↔ JPA/Hibernate](#6-data-access-ef-core--jpahibernate)
- [7. Build, package, tooling](#7-build-package-tooling)
- [8. Testing](#8-testing)
- [9. Top 15 chỗ dev .NET hay trả lời sai](#9-top-15-chỗ-dev-net-hay-trả-lời-sai)

---

## 1. Ngôn ngữ

| C# / .NET | Java | Ghi chú quan trọng |
|---|---|---|
| `namespace` | `package` | Java bắt buộc cấu trúc thư mục khớp với package |
| `using` | `import` | `import static` để import static member |
| `using (var x = ...)` / `using var` | `try (var x = ...) { }` (try-with-resources) | Đối tượng phải implement `AutoCloseable` (tương đương `IDisposable`) |
| `IDisposable` | `AutoCloseable` / `Closeable` | |
| `sealed class` | `final class` | Java 17 có thêm `sealed ... permits` (giới hạn class con, khác ý nghĩa) |
| `readonly` field | `final` field | |
| `const` | `static final` | Hằng compile-time của Java được inline giống `const` |
| `virtual` / `override` | Mọi method non-static, non-final, non-private **mặc định là virtual** | `@Override` chỉ là annotation để compiler kiểm tra |
| `struct` (value type) | **Không có** (trừ primitive). Project Valhalla (value class) vẫn đang phát triển | Mọi object Java đều nằm trên heap (JIT có thể tối ưu bằng escape analysis) |
| `int?` (Nullable) | `Integer` (wrapper, có thể null) | Unboxing `null` → `NullPointerException` |
| Nullable reference types (`string?`) | Không có ở mức ngôn ngữ | Dùng `Optional<T>` cho giá trị trả về, `@Nullable` annotation (JSpecify, Spring) |
| `record` | `record` (Java 16+) | Java record luôn immutable, không có `with` expression |
| `var` | `var` (Java 10+) | Chỉ dùng cho biến local |
| Property `{ get; set; }` | Getter/setter thủ công, Lombok `@Getter @Setter`, hoặc record | Java không có property |
| `event` / `delegate` | Functional interface + lambda, Observer pattern | `Func<T,R>` ↔ `Function<T,R>`, `Action<T>` ↔ `Consumer<T>`, `Predicate<T>` ↔ `Predicate<T>`, `Func<T>` ↔ `Supplier<T>` |
| Extension method | **Không có** | Dùng static utility class |
| Generics được giữ ở runtime (reified) | **Type erasure**: thông tin generic bị xóa khi chạy | Không làm được `new T()`, `T.class`, `instanceof List<String>` |
| `List<int>` | `List<Integer>` (phải box) | Generic Java không nhận primitive |
| Attribute `[Obsolete]` | Annotation `@Deprecated` | Annotation Java có `@Retention` và `@Target` |
| `nameof`, `typeof(T)` | `Foo.class`, không có `nameof` | |
| `is` pattern matching | `instanceof` pattern (Java 16+), switch pattern (Java 21) | |
| `switch` expression | `switch` expression với `->` (Java 14+) | |
| String interpolation `$"..."` | `String.format`, `"...".formatted()`, (String Templates preview ở 21–22 nhưng **đã bị rút lại**) | |
| `==` trên string so sánh nội dung | `==` so sánh **reference**! Phải dùng `.equals()` | ⚠️ Lỗi kinh điển |
| Exception: tất cả đều unchecked | Có **checked exception** (bắt buộc khai báo `throws` hoặc catch) | |
| `throw;` (giữ stack trace) | `throw e;` vẫn giữ stack trace gốc | Stack trace Java được ghi lúc **tạo** exception, không phải lúc throw |
| `ref` / `out` | **Không có**: Java luôn pass-by-value (giá trị của reference) | |
| Operator overloading | Không có | `BigDecimal` phải dùng `.add()`, `.compareTo()` |
| `decimal` | `BigDecimal` | So sánh bằng `compareTo`, **không** dùng `equals` (`2.0` khác `2.00` khi dùng equals) |
| `DateTime`, `DateTimeOffset` | `LocalDateTime`, `OffsetDateTime`, `ZonedDateTime`, `Instant` (java.time) | Tránh `java.util.Date` và `Calendar` |
| `object.GetHashCode()/Equals()` | `hashCode()/equals()` | Contract giống nhau |
| `ToString()` | `toString()` | |
| `lock (obj)` | `synchronized (obj)` | |

## 2. Collections & LINQ ↔ Stream

| .NET | Java |
|---|---|
| `List<T>` | `ArrayList<T>` (interface `List<T>`) |
| `LinkedList<T>` | `LinkedList<T>` |
| `Dictionary<K,V>` | `HashMap<K,V>` (interface `Map<K,V>`) |
| `SortedDictionary<K,V>` | `TreeMap<K,V>` |
| `HashSet<T>` | `HashSet<T>` |
| `SortedSet<T>` | `TreeSet<T>` |
| `Queue<T>` / `Stack<T>` | `ArrayDeque<T>` (dùng cho cả hai, **không** dùng class `Stack` cũ) |
| `PriorityQueue<T,P>` | `PriorityQueue<T>` (với Comparator) |
| `ConcurrentDictionary` | `ConcurrentHashMap` |
| `BlockingCollection<T>` | `BlockingQueue<T>` (`LinkedBlockingQueue`, `ArrayBlockingQueue`) |
| `ImmutableList` / `IReadOnlyList` | `List.of(...)`, `List.copyOf(...)`, `Collections.unmodifiableList(...)` |
| `IEnumerable<T>` | `Iterable<T>` / `Stream<T>` |
| `IComparer<T>` / `IComparable<T>` | `Comparator<T>` / `Comparable<T>` |

**LINQ → Stream API**

| LINQ | Stream |
|---|---|
| `Where` | `filter` |
| `Select` | `map` |
| `SelectMany` | `flatMap` |
| `OrderBy / ThenBy` | `sorted(Comparator.comparing(...).thenComparing(...))` |
| `GroupBy` | `collect(Collectors.groupingBy(...))` |
| `ToDictionary` | `collect(Collectors.toMap(k, v))` ⚠️ ném `IllegalStateException` khi trùng key nếu không truyền merge function |
| `ToList()` | `toList()` (Java 16+, trả list **không sửa được**) / `collect(Collectors.toList())` |
| `First()` / `FirstOrDefault()` | `findFirst()` trả `Optional<T>` |
| `Any` / `All` | `anyMatch` / `allMatch` |
| `Count` / `Sum` / `Average` | `count()`, `mapToInt(..).sum()`, `average()` |
| `Distinct` / `Take` / `Skip` | `distinct()` / `limit()` / `skip()` |
| `Aggregate` | `reduce` |
| `AsParallel()` (PLINQ) | `parallelStream()` (dùng `ForkJoinPool.commonPool()`) |

⚠️ Khác biệt lớn: **Stream chỉ dùng được một lần**. `IEnumerable` có thể enumerate nhiều lần, còn Stream đã chạy terminal operation thì gọi lại sẽ ném `IllegalStateException`. Ngoài ra không có `IQueryable`: Stream luôn chạy trong bộ nhớ, không dịch sang SQL.

## 3. Async & Concurrency

| .NET | Java |
|---|---|
| `Task<T>` | `CompletableFuture<T>` (hoặc `Future<T>`) |
| `async/await` | **Không có keyword**. Dùng chuỗi `thenApply/thenCompose`, hoặc **Virtual Threads** (Java 21) để viết code blocking kiểu tuần tự mà vẫn scale |
| `Task.WhenAll` / `WhenAny` | `CompletableFuture.allOf` / `anyOf` |
| `ContinueWith` | `thenApply` / `thenAccept` / `thenCompose` |
| `Task.Run` | `CompletableFuture.supplyAsync` / `executor.submit` |
| ThreadPool | `ExecutorService` / `ThreadPoolExecutor` (bạn tự tạo và quản lý) |
| `CancellationToken` | `Thread.interrupt()` / `Future.cancel(true)` (cơ chế hợp tác, cooperative) |
| `SemaphoreSlim` | `Semaphore` |
| `CountdownEvent` | `CountDownLatch` |
| `Interlocked` | `AtomicInteger`, `AtomicLong`, `LongAdder` |
| `ReaderWriterLockSlim` | `ReentrantReadWriteLock`, `StampedLock` |
| `AsyncLocal<T>` / `ThreadLocal<T>` | `ThreadLocal<T>`, `ScopedValue` (preview) |
| `IAsyncEnumerable` / Rx.NET | Project Reactor `Flux` (WebFlux) |
| `Channel<T>` | `BlockingQueue<T>` |

💡 Câu trả lời ăn điểm: *"Bên .NET, async/await giải phóng thread khi chờ I/O. Java truyền thống là thread-per-request blocking, nên muốn scale I/O thì phải dùng reactive (WebFlux). Từ Java 21, Virtual Threads giải quyết cùng bài toán đó ở tầng runtime: code vẫn viết blocking nhưng JVM tự unmount virtual thread khỏi carrier thread khi blocking I/O."*

## 4. Runtime: CLR ↔ JVM

| .NET | Java |
|---|---|
| CLR | JVM (HotSpot, OpenJ9, GraalVM) |
| IL / MSIL | Bytecode (`.class`) |
| Assembly (`.dll`) | JAR (`.jar`) |
| RyuJIT, Tiered compilation | C1 + C2 JIT, tiered compilation |
| ReadyToRun / NativeAOT | GraalVM Native Image, CDS/AppCDS, Project Leyden |
| GC: Workstation/Server, Gen 0/1/2, LOH | Young (Eden + Survivor) / Old gen; nhiều thuật toán GC để chọn: G1 (mặc định), ZGC, Shenandoah, Parallel, Serial |
| AppDomain / AssemblyLoadContext | ClassLoader |
| `dotnet-dump`, `dotnet-trace`, `dotnet-counters` | `jcmd`, `jstack`, `jmap`, JFR (Java Flight Recorder), JMC, VisualVM |
| `GC.Collect()` | `System.gc()` (chỉ là gợi ý, JVM có thể bỏ qua) |
| Finalizer | `finalize()` (deprecated for removal) → dùng `Cleaner` hoặc try-with-resources |

## 5. Web framework: ASP.NET Core ↔ Spring

| ASP.NET Core | Spring Boot |
|---|---|
| `Program.cs` / `WebApplication.CreateBuilder` | `@SpringBootApplication` + `SpringApplication.run` |
| Built-in DI `IServiceCollection` | Spring IoC Container (`ApplicationContext`) |
| `AddSingleton` | `@Scope("singleton")` (**mặc định** của Spring!) |
| `AddScoped` (per request) | `@RequestScope` (ít dùng, vì bean mặc định là singleton stateless) |
| `AddTransient` | `@Scope("prototype")` (⚠️ khác: Spring **không quản lý destroy** cho prototype) |
| Đăng ký service thủ công | Component scanning (`@Component`, `@Service`, `@Repository`) + `@Bean` |
| `IOptions<T>` | `@ConfigurationProperties` |
| `appsettings.json`, `appsettings.{Env}.json` | `application.yml`, `application-{profile}.yml` |
| `ASPNETCORE_ENVIRONMENT` | `spring.profiles.active` / `SPRING_PROFILES_ACTIVE` |
| Middleware | Servlet `Filter` (+ `HandlerInterceptor`) |
| Action Filter / `IActionFilter` | `HandlerInterceptor`, AOP `@Aspect` |
| `[ApiController]`, `ControllerBase` | `@RestController` |
| `[HttpGet("{id}")]` | `@GetMapping("/{id}")` |
| `[FromRoute]` / `[FromQuery]` / `[FromBody]` | `@PathVariable` / `@RequestParam` / `@RequestBody` |
| `IActionResult` / `ActionResult<T>` | `ResponseEntity<T>` |
| Model validation (DataAnnotations) | Bean Validation (`@Valid`, `@NotNull`, `@Size`...) |
| Exception middleware / `IExceptionHandler` | `@RestControllerAdvice` + `@ExceptionHandler` |
| `ProblemDetails` | `ProblemDetail` (Spring 6) |
| `HttpClient` / `IHttpClientFactory` | `RestClient` (6.1+), `WebClient`, `RestTemplate` (maintenance mode), OpenFeign |
| Health checks | Spring Boot Actuator `/actuator/health` |
| `ILogger<T>` | SLF4J `Logger` (+ Logback / Log4j2) |
| Polly | Resilience4j |
| `[Authorize]` | `@PreAuthorize`, `SecurityFilterChain` |
| Kestrel | Embedded Tomcat (mặc định) / Jetty / Undertow / Netty (WebFlux) |
| Minimal API | Functional endpoints (`RouterFunction`) |
| SignalR | WebSocket / STOMP |
| `IHostedService` / `BackgroundService` | `@Scheduled`, `ApplicationRunner`, `CommandLineRunner`, `SmartLifecycle` |
| MediatR | Không có bản chuẩn; `ApplicationEventPublisher` cho event nội bộ |

## 6. Data access: EF Core ↔ JPA/Hibernate

| EF Core | JPA / Hibernate / Spring Data |
|---|---|
| `DbContext` | `EntityManager` (persistence context) |
| Change tracker | Persistence context + **dirty checking** |
| `SaveChanges()` | `flush()`, tự động khi commit transaction |
| `AsNoTracking()` | `@Transactional(readOnly = true)`, DTO projection, `Session.setDefaultReadOnly` |
| `Include()` / `ThenInclude()` | `JOIN FETCH`, `@EntityGraph` |
| Lazy loading proxies (opt-in) | Lazy với `@OneToMany`/`@ManyToMany` theo mặc định; **`@ManyToOne`/`@OneToOne` mặc định EAGER** ⚠️ |
| `DbSet<T>` + LINQ | `JpaRepository<T, ID>` + derived query / `@Query` JPQL / Specification |
| Migrations (`dotnet ef`) | Flyway / Liquibase (**không** dùng `ddl-auto=update` trên production) |
| `[Timestamp]` / `RowVersion` | `@Version` (optimistic locking) |
| `TransactionScope` / `BeginTransaction` | `@Transactional` / `TransactionTemplate` |
| Dapper | `JdbcTemplate`, `JdbcClient` (6.1+), jOOQ, MyBatis |
| Connection pool tích hợp sẵn trong ADO.NET | HikariCP (mặc định của Spring Boot) |

## 7. Build, package, tooling

| .NET | Java |
|---|---|
| `.csproj` / MSBuild | `pom.xml` (Maven) / `build.gradle(.kts)` (Gradle) |
| NuGet | Maven Central |
| `dotnet restore/build/test/publish` | `mvn clean package`, `mvn test`, `./gradlew build` |
| `Directory.Packages.props` (central version) | Maven `<dependencyManagement>` / BOM, Gradle version catalog |
| Solution với nhiều project | Maven multi-module / Gradle multi-project |
| Visual Studio / Rider | IntelliJ IDEA |
| Roslyn analyzers | SpotBugs, PMD, Checkstyle, SonarQube, Error Prone |
| Source generators | Annotation processors (Lombok, MapStruct) |
| AutoMapper | MapStruct (sinh code lúc compile), ModelMapper |

## 8. Testing

| .NET | Java |
|---|---|
| xUnit / NUnit | JUnit 5 |
| `[Fact]` / `[Theory]` | `@Test` / `@ParameterizedTest` |
| Moq / NSubstitute | Mockito |
| FluentAssertions | AssertJ |
| `WebApplicationFactory` | `@SpringBootTest` + `MockMvc` / `WebTestClient` |
| Testcontainers for .NET | Testcontainers (bản gốc là Java) |

## 9. Top 15 chỗ dev .NET hay trả lời sai

1. **`==` với String**: so sánh reference. Dùng `equals()`.
2. **Bean mặc định là singleton**: đừng để state theo request trong field của `@Service`. Bên .NET bạn quen `AddScoped`, còn trong Spring gần như mọi bean đều singleton dùng chung giữa các thread, nên phải **stateless / thread-safe**.
3. **Không có async/await**: hiểu `CompletableFuture`, WebFlux và Virtual Threads.
4. **`@Transactional` dựa trên proxy**: self-invocation, private method, gọi từ thread khác đều không có transaction. Bên .NET `TransactionScope` gắn với ambient context nên không có chuyện này.
5. **Checked exception**: phải trả lời được quan điểm của mình về chúng và vì sao Spring bọc hết thành unchecked (`DataAccessException`).
6. **`@Transactional` chỉ rollback RuntimeException/Error theo mặc định**, checked exception thì **commit**!
7. **Type erasure**: không có `typeof(T)` ở runtime.
8. **`@ManyToOne` mặc định EAGER**: nguồn gốc của N+1. Nên đặt `fetch = LAZY` cho mọi quan hệ.
9. **Stream dùng một lần**, và không phải `IQueryable`.
10. **`Integer` cache -128..127**: `Integer a=127, b=127; a==b` là true, nhưng với 128 lại là false.
11. **`BigDecimal.equals` so sánh cả scale**: dùng `compareTo`.
12. **Pass-by-value**: Java không có `ref`. Gán lại tham số trong method không ảnh hưởng biến bên ngoài.
13. **`List.of()` immutable và không cho null**, `Arrays.asList()` có kích thước cố định nhưng `set` được.
14. **Prototype bean**: Spring không gọi destroy callback, và inject prototype vào singleton thì chỉ được tạo **một lần**.
15. **`Optional` không dùng làm field/parameter**: chỉ dùng làm kiểu trả về.
