# 06-spring-web: code mẫu

Module này là **một app Spring MVC** (Tomcat) mô phỏng API đặt lệnh chứng khoán, cộng **một bộ test Reactor/WebClient** cho phần WebFlux. Toàn bộ ví dụ được viết thành test JUnit có assertion và in dòng `[KẾT QUẢ]`, nên cách học hiệu quả nhất là: chạy test, đọc output, rồi làm các thí nghiệm "Thử chọc ngoáy" ghi ở đầu mỗi file và chạy lại.

```bash
# Chạy toàn bộ test của module (khoảng 40 test)
mvn -q -f 06-spring-web/examples/pom.xml test

# Chạy một class
mvn -q -f 06-spring-web/examples/pom.xml test -Dtest=FilterInterceptorOrderTest

# Chạy app thật trên cổng 8080 (Ctrl+C để dừng)
mvn -f 06-spring-web/examples/pom.xml spring-boot:run
```

Trong IntelliJ: mở `pom.xml` ở thư mục gốc repo (Open as Project), rồi bấm nút Run xanh cạnh tên class test hoặc cạnh `main` của `WebExamplesApplication`.

## Vì sao một module, không tách hai app MVC và WebFlux

MVC và WebFlux là hai stack server khác nhau (Servlet/Tomcat với thread-per-request, và Netty với event loop). Trộn cả hai server trong một app thì không được, nên có hai cách: tách thành hai app, hoặc giữ một app MVC và học Reactor bằng test. Module này chọn cách thứ hai vì:

- Phần lớn câu hỏi phỏng vấn về WebFlux thực chất là câu hỏi về **Reactor**: lazy, cold/hot, `flatMap` vs `concatMap`, backpressure, `publishOn`/`subscribeOn`, vì sao không được `block()`. Những thứ này test bằng `StepVerifier` rõ ràng hơn nhiều so với gọi HTTP vào một controller WebFlux.
- Thêm `spring-boot-starter-webflux` vào app có sẵn `starter-web` **không** biến app thành WebFlux: Spring Boot thấy cả hai thì chọn MVC (servlet). Starter WebFlux ở đây chỉ để có `WebClient` + Reactor. Đây cũng là tình huống thật hay gặp: app MVC dùng `WebClient` để gọi service khác. `application.yml` ghi rõ `spring.main.web-application-type: servlet` để bạn thấy điều đó.
- Một module thì một lệnh `mvn test` chạy hết, không phải nhớ hai cổng, hai app.

Nhược điểm: không có ví dụ controller WebFlux / functional endpoint / Netty event loop chạy thật. Phần đó đọc trong `02-webflux-reactive.md`, Phần 8 và 10.

## Danh sách ví dụ

Code chính nằm ở `src/main/java/com/tutorial/web`, test ở `src/test/java/com/tutorial/web`.

| File / Class | Minh họa gì | Phần trong file .md | Lệnh chạy |
|---|---|---|---|
| `order/OrderController` | REST controller: `POST` trả 201 + `Location`, `GET /{id}`, hủy lệnh bằng sub-resource, phân trang, 202 Accepted | 01, Phần 3, 4, 7.1 | `spring-boot:run` + curl bên dưới |
| `order/PlaceOrderRequest`, `validation/LotSize` | `@Valid` + constraint có sẵn + custom constraint "bội số lô 100" | 01, Phần 5.1, 5.4 | (dùng trong `ValidationTest`) |
| `error/GlobalExceptionHandler` | `@RestControllerAdvice` kế thừa `ResponseEntityExceptionHandler`, trả `ProblemDetail` (RFC 9457) cho 400/404/409/422/500 | 01, Phần 6 | (dùng trong `OrderApiTest`) |
| `order/OrderService` | Idempotency-Key bằng `computeIfAbsent`, pagination có whitelist sort, giới hạn size | 01, Phần 7.3, 7.5, 7.6 | (dùng trong các test) |
| `pipeline/RequestIdFilter`, `TimingInterceptor`, `WebConfig` | Filter vs HandlerInterceptor: vị trí, thứ tự, interceptor biết handler, body đã ghi trước `postHandle` | 01, Phần 1.3, 2 | `-Dtest=FilterInterceptorOrderTest` |
| `mvc/OrderApiTest` | Status code đúng (201/404/409/400/500/202), ProblemDetail, pagination | 01, Phần 4, 6, 7.5 | `-Dtest=OrderApiTest` |
| `mvc/ValidationTest` | 400 do validation vs 400 do JSON hỏng, 415 sai Content-Type, danh sách field lỗi | 01, Phần 5, 6.2 | `-Dtest=ValidationTest` |
| `mvc/IdempotencyTest` | Retry không key thì đặt trùng lệnh; cùng key thì trả lại lệnh cũ; khác body thì 422; 16 thread song song chỉ tạo một lệnh | 01, Phần 7.2, 7.3 | `-Dtest=IdempotencyTest` |
| `mvc/FilterInterceptorOrderTest` | In và assert thứ tự Filter, Interceptor, Controller khi thành công / khi exception / khi body sai | 01, Phần 1.3, 2 | `-Dtest=FilterInterceptorOrderTest` |
| `mvc/ContentNegotiationTest` | Cùng endpoint trả JSON hoặc XML theo `Accept`; `text/csv` thì 406 | 01, Phần 1.5 | `-Dtest=ContentNegotiationTest` |
| `reactor/MonoFluxBasicsTest` | Lazy (`just` vs `fromCallable`), cold vs `cache()`, `map` vs `flatMap`, `flatMap` vs `concatMap` (virtual time), lỗi/retry/timeout | 02, Phần 3, 4, 5, 6, 14.1 | `-Dtest=MonoFluxBasicsTest` |
| `reactor/BackpressureTest` | `request(n)`, `limitRate` (10, 8, 8...), `onBackpressureDrop`, buffer có giới hạn tràn thì lỗi overflow | 02, Phần 2.2, 2.3 | `-Dtest=BackpressureTest` |
| `reactor/SchedulersAndBlockingTest` | `publishOn` vs `subscribeOn` (in tên thread), `block()` trên thread non-blocking bị Reactor chặn, bọc code blocking đúng cách | 02, Phần 7, 8.2, 9.1 | `-Dtest=SchedulersAndBlockingTest` |
| `reactor/WebClientCallsMvcServerTest` | `WebClient` gọi chính server MVC (cổng ngẫu nhiên): POST rồi GET theo `Location`, 404 thành exception, `Mono.zip` gọi song song | 02, Phần 10.3; 01, Phần 11 | `-Dtest=WebClientCallsMvcServerTest` |

("01" = `01-spring-mvc-rest-api.md`, "02" = `02-webflux-reactive.md`.)

## Gọi thử bằng curl

Chạy `mvn -f 06-spring-web/examples/pom.xml spring-boot:run`, rồi ở terminal khác (Git Bash):

```bash
# 1. Đặt lệnh: 201 + Location. Chạy lại đúng lệnh này (cùng key) -> cùng id, Idempotent-Replayed: true
curl -i -X POST localhost:8080/api/v1/orders -H 'Content-Type: application/json' \
     -H 'Idempotency-Key: 7f9c-001' \
     -d '{"symbol":"FPT","side":"BUY","quantity":200,"price":120000}'

# 2. Cùng key nhưng đổi quantity -> 422
curl -i -X POST localhost:8080/api/v1/orders -H 'Content-Type: application/json' \
     -H 'Idempotency-Key: 7f9c-001' \
     -d '{"symbol":"FPT","side":"BUY","quantity":300,"price":120000}'

# 3. Đọc lệnh dạng JSON rồi dạng XML (content negotiation)
curl localhost:8080/api/v1/orders/1
curl -H 'Accept: application/xml' localhost:8080/api/v1/orders/1

# 4. 404 dạng ProblemDetail (Content-Type: application/problem+json)
curl -i localhost:8080/api/v1/orders/999

# 5. Validation: quantity 150 không chẵn lô 100 -> 400 kèm danh sách field lỗi
curl -i -X POST localhost:8080/api/v1/orders -H 'Content-Type: application/json' \
     -d '{"symbol":"fpt","side":"BUY","quantity":150,"price":120000}'

# 6. Hủy hai lần: lần 1 200, lần 2 409 Conflict
curl -i -X POST localhost:8080/api/v1/orders/1/cancellation
curl -i -X POST localhost:8080/api/v1/orders/1/cancellation

# 7. Phân trang + sort; sort theo field ngoài whitelist -> 400
curl 'localhost:8080/api/v1/orders?page=0&size=5&sort=price,desc'
curl -i 'localhost:8080/api/v1/orders?sort=password,asc'

# 8. Correlation id do filter gắn: gửi X-Request-Id thì nhận lại đúng giá trị đó
curl -i -H 'X-Request-Id: req-42' localhost:8080/api/v1/orders/1
```

Mỗi request, console của app in các dòng `[TRACE] FILTER before ... -> INTERCEPTOR preHandle ... -> CONTROLLER ... -> INTERCEPTOR postHandle committed=true -> ...`. Dòng `committed=true` là bằng chứng body JSON đã được ghi xong **trước** `postHandle`.

## Thứ tự gợi ý và thí nghiệm nổi bật nhất

1. **`OrderApiTest`**: đổi `ResponseEntity.created(location)` thành `ResponseEntity.ok(...)` trong `OrderController#place`, xem test 201 đỏ.
2. **`ValidationTest`**: bỏ `@Valid` trong `OrderController#place`, quantity 150 lọt qua với 201. Spring không tự validate như `[ApiController]` của ASP.NET Core.
3. **`FilterInterceptorOrderTest`**: comment dòng `addInterceptor` trong `WebConfig`, mọi dòng INTERCEPTOR biến mất (interceptor phải đăng ký tường minh, filter `@Component` thì tự chạy).
4. **`ContentNegotiationTest`**: xóa dependency `jackson-dataformat-xml` trong pom, `Accept: application/xml` chuyển thành 406.
5. **`IdempotencyTest`**: thay `computeIfAbsent` bằng "containsKey rồi put" có `Thread.sleep(5)` ở giữa, test song song sẽ thấy nhiều id (race check-then-act; kết quả có thể khác mỗi lần).
6. **`MonoFluxBasicsTest`**: bỏ `.cache()`, "gọi API" chạy hai lần. Đây chính là lý do WebClient bị gọi HTTP hai lần khi subscribe hai lần.
7. **`BackpressureTest`**: đổi `limitRate(10)` thành `limitRate(10, 0)`, các lần request thành 10, 10, 10 thay vì 10, 8, 8.
8. **`SchedulersAndBlockingTest`**: thêm `.subscribeOn(Schedulers.single())` vào cuối chuỗi `publishOn`, bước đầu đổi sang thread `single-1`.
9. **`WebClientCallsMvcServerTest`**: thêm `Thread.sleep(500)` vào controller, so thời gian `Mono.zip` (song song) với `flatMap` nối tiếp.

Ghi chú: module này phụ thuộc Spring nên không chạy file lẻ bằng `java X.java` được; hãy chạy qua Maven hoặc IntelliJ.
