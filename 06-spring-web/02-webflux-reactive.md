# 06.02. Spring WebFlux và Reactive Programming

> Mức độ ưu tiên: ⭐⭐ (hay hỏi ở công ty dùng reactive/microservice; luôn có câu so sánh với MVC và Virtual Threads) — Thời gian ôn đề xuất: 4–5 giờ

## Mục lục

- [Checklist kiến thức cần nắm](#checklist-kiến-thức-cần-nắm)
- [Phần 1: Reactive programming là gì, vì sao cần](#phần-1-reactive-programming-là-gì-vì-sao-cần)
- [Phần 2: Reactive Streams: Publisher, Subscriber, Subscription, backpressure](#phần-2-reactive-streams-publisher-subscriber-subscription-backpressure)
- [Phần 3: Project Reactor: Mono và Flux](#phần-3-project-reactor-mono-và-flux)
- [Phần 4: Operator hay dùng](#phần-4-operator-hay-dùng)
- [Phần 5: Xử lý lỗi, retry, timeout](#phần-5-xử-lý-lỗi-retry-timeout)
- [Phần 6: Cold vs Hot publisher](#phần-6-cold-vs-hot-publisher)
- [Phần 7: Schedulers, publishOn, subscribeOn](#phần-7-schedulers-publishon-subscribeon)
- [Phần 8: Threading model của WebFlux: Netty event loop](#phần-8-threading-model-của-webflux-netty-event-loop)
- [Phần 9: Không được block: BlockHound và cách bọc code blocking](#phần-9-không-được-block-blockhound-và-cách-bọc-code-blocking)
- [Phần 10: WebFlux: controller, functional endpoint, WebClient](#phần-10-webflux-controller-functional-endpoint-webclient)
- [Phần 11: Context thay cho ThreadLocal](#phần-11-context-thay-cho-threadlocal)
- [Phần 12: R2DBC](#phần-12-r2dbc)
- [Phần 13: WebFlux vs MVC vs Virtual Threads — khi nào chọn gì](#phần-13-webflux-vs-mvc-vs-virtual-threads--khi-nào-chọn-gì)
- [Phần 14: Testing và debug reactive](#phần-14-testing-và-debug-reactive)
- [Góc nhìn từ .NET](#góc-nhìn-từ-net)
- [Câu hỏi phỏng vấn thường gặp](#câu-hỏi-phỏng-vấn-thường-gặp)
- [Bẫy thường gặp & câu hỏi follow-up](#bẫy-thường-gặp--câu-hỏi-follow-up)
- [Bài tập thực hành](#bài-tập-thực-hành)
- [Tài liệu tham khảo](#tài-liệu-tham-khảo)

## Checklist kiến thức cần nắm

- [ ] Giải thích được vì sao mô hình thread-per-request lãng phí tài nguyên khi I/O chờ lâu.
- [ ] Kể được 4 interface của Reactive Streams và 4 signal `onSubscribe/onNext/onError/onComplete`.
- [ ] Giải thích được backpressure: `request(n)` hoạt động thế nào, và các chiến lược khi producer nhanh hơn consumer.
- [ ] Giải thích được câu "nothing happens until you subscribe", và phân biệt assembly time với subscription time.
- [ ] Phân biệt được `Mono` với `Flux`; `Mono.just` với `Mono.fromCallable` và `Mono.defer`.
- [ ] Chọn đúng giữa `map`, `flatMap`, `concatMap`, `flatMapSequential`.
- [ ] Dùng được `zip`, `switchIfEmpty` (và biết bẫy eager evaluation), `then`, `collectList`.
- [ ] Xử lý lỗi bằng `onErrorResume`, `onErrorReturn`, `onErrorMap`, `retryWhen(Retry.backoff(...))`, `timeout`.
- [ ] Phân biệt được cold và hot publisher; biết dùng `share()`, `cache()`, `Sinks`.
- [ ] Biết các Scheduler `parallel`, `boundedElastic`, `single`, `immediate`, và phân biệt `publishOn` với `subscribeOn`.
- [ ] Giải thích được Netty event loop chạy với rất ít thread, và vì sao block event loop là thảm họa.
- [ ] Dùng BlockHound để phát hiện blocking; bọc code blocking bằng `Mono.fromCallable(...).subscribeOn(boundedElastic())`.
- [ ] Giải thích được vì sao ThreadLocal không dùng được và Reactor `Context` thay thế thế nào cho MDC, security, transaction.
- [ ] So sánh được R2DBC với JPA.
- [ ] Đưa ra được khung quyết định chọn WebFlux, MVC hay MVC + Virtual Threads.
- [ ] Viết test bằng `StepVerifier`, `WebTestClient`, virtual time.
- [ ] Debug được bằng `checkpoint()`, `log()`, `Hooks.onOperatorDebug()`, ReactorDebugAgent.
- [ ] So sánh được với `Task`/async-await, Rx.NET và `IAsyncEnumerable` bên .NET.

---

## Phần 1: Reactive programming là gì, vì sao cần

### 1.1. Bài toán: thread-per-request lãng phí khi chờ I/O

Spring MVC truyền thống chạy theo mô hình **thread-per-request**: mỗi request giữ một thread từ đầu tới cuối. Khi code gọi DB hay gọi HTTP sang service khác, thread đó **bị block**: nó ngồi chờ, không làm gì, nhưng vẫn chiếm tài nguyên. Mỗi platform thread (thread thật của hệ điều hành) tốn khoảng 1MB bộ nhớ ảo cho stack trên Linux 64-bit, và hệ điều hành tốn chi phí chuyển đổi giữa các thread (context switch).

```
Thread-per-request (200 thread):
 T1: [CPU 2ms][======= chờ DB 100ms =======][CPU 1ms]
 T2: [CPU 2ms][======= chờ HTTP 300ms ==================][CPU 1ms]
 ...
 T200 bận → request 201 xếp hàng, dù CPU gần như rảnh
```

Đọc sơ đồ: mỗi request chỉ thực sự dùng CPU khoảng 3ms, phần còn lại (100–300ms) là chờ. Với pool 200 thread, khi cả 200 thread đều đang chờ, request thứ 201 phải xếp hàng, **dù CPU gần như không làm gì**. Muốn phục vụ nhiều request hơn, bạn phải tăng số thread, mà thread thì đắt.

**Ý tưởng của non-blocking**: thread không ngồi chờ I/O. Nó gửi yêu cầu I/O đi, đăng ký một callback ("khi có kết quả thì gọi tôi"), rồi đi phục vụ việc khác ngay. Khi dữ liệu về, callback chạy trên một thread đang rảnh. Nhờ vậy một số ít thread (xấp xỉ số core CPU) có thể phục vụ hàng chục nghìn kết nối đồng thời.

> 💡 **Hình dung đời thường**: thread-per-request giống một nhà hàng mà mỗi bồi bàn phục vụ trọn một bàn: nhận món, **đứng chờ ở bếp** cho tới khi món xong, mang ra. 200 bồi bàn đứng chờ ở bếp thì khách thứ 201 không ai phục vụ, dù bồi bàn chẳng làm gì. Non-blocking giống nhà hàng có vài bồi bàn: nhận món xong đưa phiếu vào bếp rồi đi phục vụ bàn khác ngay; khi bếp bấm chuông báo món xong, bồi bàn nào rảnh thì mang ra.

### 1.2. Reactive programming

**Reactive programming** là mô hình lập trình làm việc với **luồng dữ liệu bất đồng bộ** (asynchronous data streams) và sự **lan truyền thay đổi**, theo phong cách **khai báo** (declarative): bạn mô tả một "đường ống" (pipeline) các bước biến đổi dữ liệu, còn framework lo việc chạy khi nào và trên thread nào.

So sánh nhanh bằng ví dụ:

```java
// Imperative, blocking: mỗi dòng chờ dòng trước xong
User user = userClient.get(id);                 // thread bị block chờ HTTP
List<Order> orders = orderClient.recent(id);    // lại block
return new Dashboard(user, orders);

// Reactive: khai báo pipeline, không thread nào bị block
return Mono.zip(userClient.get(id), orderClient.recent(id).collectList())  // hai lời gọi chạy song song
           .map(t -> new Dashboard(t.getT1(), t.getT2()));
```

**Lợi ích:**
- Dùng tài nguyên hiệu quả với workload thiên về I/O (I/O-bound): downstream chậm, nhiều kết nối đồng thời, streaming, WebSocket, SSE, API gateway.
- **Backpressure**: consumer kiểm soát được tốc độ của producer (Phần 2).
- Kết hợp mạnh: gọi song song, timeout, retry, fallback chỉ bằng vài operator.

**Chi phí:**
- Khó học; code khó đọc với người mới.
- Stack trace khó debug (Phần 14).
- **Toàn bộ stack phải non-blocking**: driver DB, HTTP client, cache client... Chỉ một chỗ block là phá hỏng cả mô hình (Phần 8).
- ThreadLocal (MDC, SecurityContext, transaction) không dùng được theo cách cũ (Phần 11).

> ⚠️ Reactive **không làm một request đơn lẻ nhanh hơn**. Một query mất 100ms thì vẫn mất 100ms. Cái reactive mang lại là **khả năng mở rộng** (scalability) và độ ổn định dưới tải cao với ít tài nguyên hơn. Đây là điểm interviewer hay kiểm tra.

**Khi phỏng vấn, trả lời gọn như sau:** *"Với thread-per-request, mỗi request giữ một thread kể cả lúc chờ I/O, nên khi downstream chậm thì pool cạn dù CPU rảnh. Reactive là mô hình non-blocking, khai báo pipeline trên luồng dữ liệu bất đồng bộ, có backpressure; thread không chờ I/O mà đăng ký callback, nên vài thread phục vụ được hàng chục nghìn kết nối. Đổi lại code khó đọc, khó debug, toàn stack phải non-blocking và không dùng được ThreadLocal. Reactive không làm request nhanh hơn, nó tăng khả năng mở rộng."*

---

## Phần 2: Reactive Streams: Publisher, Subscriber, Subscription, backpressure

### 2.1. Đặc tả Reactive Streams

**Reactive Streams** (reactive-streams.org) là một đặc tả chung cho việc xử lý stream bất đồng bộ **có backpressure non-blocking**. Nó chỉ gồm 4 interface, và được đưa vào JDK 9 dưới dạng `java.util.concurrent.Flow`. Các thư viện Reactor (mà Spring dùng), RxJava 2+, Akka Streams, Mutiny đều tuân thủ, nên có thể kết nối với nhau.

```java
public interface Publisher<T> {
    void subscribe(Subscriber<? super T> s);
}

public interface Subscriber<T> {
    void onSubscribe(Subscription s); // nhận "kênh điều khiển"
    void onNext(T t);                 // 0..N phần tử
    void onError(Throwable t);        // kết thúc vì lỗi (terminal)
    void onComplete();                // kết thúc thành công (terminal)
}

public interface Subscription {
    void request(long n); // BACKPRESSURE: "tôi sẵn sàng nhận thêm n phần tử"
    void cancel();
}

public interface Processor<T, R> extends Subscriber<T>, Publisher<R> {}
```

Vai trò từng interface:
- **Publisher** là nguồn phát dữ liệu (ví dụ kết quả query DB, response HTTP).
- **Subscriber** là bên nhận, có 4 method callback gọi là **signal**: `onSubscribe` (đăng ký thành công, nhận về một Subscription), `onNext` (một phần tử mới), `onError` (kết thúc vì lỗi), `onComplete` (kết thúc bình thường).
- **Subscription** là "kênh điều khiển" giữa hai bên: Subscriber gọi `request(n)` để xin thêm n phần tử, hoặc `cancel()` để dừng.
- **Processor** vừa là Subscriber vừa là Publisher (một bước trung gian).

### 2.2. Giao thức giữa hai bên

```
Subscriber                         Publisher
    │ ────────── subscribe() ─────────▶ │
    │ ◀──────── onSubscribe(sub) ────── │
    │ ────────── request(2) ──────────▶ │
    │ ◀──────── onNext(a) ───────────── │
    │ ◀──────── onNext(b) ───────────── │   (không gửi quá số đã request)
    │ ────────── request(10) ─────────▶ │
    │ ◀──────── onNext(c) ───────────── │
    │ ◀──────── onComplete() ────────── │   (hoặc onError, sau đó không còn signal nào)
```

Đi từng bước:
1. Subscriber gọi `publisher.subscribe(this)`.
2. Publisher trả về một Subscription qua `onSubscribe`. **Chưa có dữ liệu nào chảy**.
3. Subscriber gọi `request(2)`: "tôi nhận được 2 phần tử".
4. Publisher gửi đúng tối đa 2 phần tử qua `onNext`, không hơn.
5. Xử lý xong, Subscriber xin thêm `request(10)`.
6. Publisher gửi phần tử `c` rồi hết dữ liệu, nên gọi `onComplete()`. Sau signal kết thúc (complete hoặc error), không còn signal nào nữa.

Quy tắc ngắn gọn: `onSubscribe onNext* (onError | onComplete)?`, nghĩa là một `onSubscribe`, rồi 0 hoặc nhiều `onNext`, rồi có thể có một signal kết thúc. Các signal phải được gửi **tuần tự** (không được gọi `onNext` đồng thời từ nhiều thread).

### 2.3. Backpressure

**Bài toán**: một consumer đọc Kafka với tốc độ 50.000 message/giây, nhưng chỉ ghi DB được 5.000 message/giây. Không có cơ chế kiểm soát, các message chưa xử lý chất đống trong buffer, bộ nhớ phình to, và cuối cùng là `OutOfMemoryError`.

**Backpressure** ("áp lực ngược") là cơ chế để **consumer báo cho producer biết nó xử lý được bao nhiêu**. Trong Reactive Streams, đó chính là `request(n)`: consumer chỉ xin thêm khi đã xử lý xong, và producer không bao giờ gửi quá số được xin.

> 💡 **Hình dung đời thường**: backpressure giống băng chuyền sushi có cảm biến. Đầu bếp (producer) chỉ đặt thêm đĩa khi khách (consumer) đã lấy bớt, chứ không làm liên tục cho tới khi đĩa rơi xuống đất.

Nhưng có những nguồn **không thể** chậm lại theo yêu cầu: sự kiện người dùng, tick thời gian, giá cổ phiếu (hot source, Phần 6). Với chúng, Reactor cung cấp các chiến lược:

```java
flux.onBackpressureBuffer(10_000)                    // buffer có giới hạn 10.000, tràn thì báo lỗi
    .onBackpressureBuffer(10_000, dropped -> log.warn("drop {}", dropped), BufferOverflowStrategy.DROP_OLDEST)
flux.onBackpressureDrop(item -> metrics.dropped())   // bỏ phần tử khi downstream chưa request
flux.onBackpressureLatest()                          // chỉ giữ phần tử mới nhất
flux.limitRate(100)                                  // request theo lô 100 (bổ sung khi đã tiêu thụ 75%)
```

- `onBackpressureBuffer(n)`: giữ tạm tối đa n phần tử; vượt thì báo lỗi, hoặc bỏ phần tử cũ nhất nếu chọn `DROP_OLDEST`.
- `onBackpressureDrop`: downstream chưa xin thì bỏ phần tử đi. Hợp với dữ liệu mất vài mẫu cũng không sao (metric).
- `onBackpressureLatest`: chỉ giữ phần tử mới nhất. Hợp với giá cổ phiếu, vị trí GPS: chỉ giá trị mới nhất có ý nghĩa.
- `limitRate(100)`: thay vì xin một lúc rất nhiều, xin theo lô 100, và xin lô tiếp khi đã dùng 75%. Giúp kiểm soát lượng dữ liệu "đang bay".

Lưu ý: backpressure **qua mạng** phụ thuộc giao thức. HTTP/TCP có flow control ở mức TCP window (người nhận đọc chậm thì người gửi tự chậm lại). RSocket hỗ trợ backpressure end-to-end ở mức ứng dụng. Với WebClient đọc body dạng `Flux`, Reactor Netty chỉ đọc thêm từ socket khi downstream request.

**Khi phỏng vấn, trả lời gọn như sau:** *"Reactive Streams có bốn interface: Publisher phát dữ liệu, Subscriber nhận qua bốn signal onSubscribe, onNext, onError, onComplete, Subscription là kênh điều khiển với request(n) và cancel, và Processor vừa nhận vừa phát. Nó có trong JDK 9 dưới tên Flow. Backpressure là consumer chỉ request số phần tử nó xử lý được, producer không gửi quá, tránh tràn bộ nhớ khi producer nhanh hơn. Với nguồn không chậm lại được thì dùng onBackpressureBuffer, Drop, Latest hoặc limitRate."*

---

## Phần 3: Project Reactor: Mono và Flux

**Project Reactor** là thư viện reactive mà Spring WebFlux dùng. Nó cung cấp hai kiểu Publisher chính:

- **`Mono<T>`** phát **0 hoặc 1** phần tử. Dùng cho một kết quả: tìm theo id, một lần gọi HTTP, lưu một bản ghi. `Mono<Void>` chỉ báo "đã xong" hoặc "lỗi", không có giá trị.
- **`Flux<T>`** phát **0 tới N** phần tử, có thể vô hạn. Dùng cho danh sách, stream sự kiện, SSE.

| | `Mono<T>` | `Flux<T>` |
|---|---|---|
| Số phần tử | 0 hoặc 1 | 0..N (có thể vô hạn) |
| Dùng cho | Một kết quả: tìm theo id, gọi HTTP, save | Danh sách, stream sự kiện, SSE |
| Gần giống | `CompletableFuture<T>` (nhưng lazy và hủy được) | `Stream<T>` bất đồng bộ có backpressure |
| `Mono<Void>` | Chỉ báo hoàn tất hoặc lỗi | |

### 3.1. "Nothing happens until you subscribe"

Đây là khái niệm quan trọng nhất và cũng là nguồn lỗi số một của người mới.

```java
Flux<Integer> pipeline = Flux.range(1, 5)
    .map(i -> {
        System.out.println("map " + i);
        return i * 2;
    }); // Assembly time: CHỈ xây dựng pipeline, chưa có gì chạy

pipeline.subscribe(v -> System.out.println("got " + v)); // Subscription time: bắt đầu chạy
```

Kết quả: dòng khai báo `pipeline` **không in gì cả**. Chỉ khi gọi `subscribe`, output mới xuất hiện, xen kẽ từng phần tử:

```
map 1
got 2
map 2
got 4
...
map 5
got 10
```

Có hai thời điểm cần phân biệt:
- **Assembly time** (lúc lắp ráp): khi bạn gọi `.map(...)`, `.flatMap(...)`, Reactor chỉ tạo các object mô tả pipeline, giống như viết công thức nấu ăn.
- **Subscription time** (lúc đăng ký): khi có ai đó `subscribe`, dữ liệu mới bắt đầu chảy qua pipeline, giống như bắt đầu nấu theo công thức.

Trong WebFlux, **framework subscribe** khi bạn trả `Mono`/`Flux` từ controller. Bạn gần như **không bao giờ tự gọi `subscribe()`** trong code server. Gọi `subscribe()` thủ công nghĩa là "fire and forget": pipeline chạy tách khỏi request, bạn mất kiểm soát lỗi, mất khả năng hủy và mất Context (Q21).

> 💡 **Liên hệ .NET**: đây là khác biệt lớn nhất với `Task`. Trong C#, `Task` là **eager/hot**: gọi `GetUserAsync()` là HTTP request đã được gửi đi ngay, dù bạn có `await` hay không. `Mono` là **lazy**: tạo ra mà không subscribe thì không có gì xảy ra; subscribe hai lần thì chạy hai lần.

### 3.2. Tạo Mono và Flux

```java
Mono<String> a = Mono.just("x");                      // giá trị CÓ SẴN (tính ngay lúc assembly)
Mono<String> b = Mono.empty();
Mono<String> c = Mono.error(new IllegalStateException("boom"));
Mono<User>   d = Mono.fromCallable(() -> blockingFind(id)); // lazy: chỉ chạy khi subscribe
Mono<User>   e = Mono.defer(() -> repo.findById(id));        // lazy: tạo Mono mới mỗi lần subscribe
Mono<Resp>   f = Mono.fromFuture(() -> asyncClient.call());  // từ CompletableFuture (truyền supplier để lazy)

Flux<Integer> g = Flux.just(1, 2, 3);
Flux<Integer> h = Flux.range(1, 100);
Flux<String>  i = Flux.fromIterable(List.of("a", "b"));
Flux<Long>    j = Flux.interval(Duration.ofSeconds(1));      // tick vô hạn, chạy trên Schedulers.parallel()
Flux<Event>   k = Flux.create(sink -> listener.onEvent(sink::next)); // nối API kiểu callback vào Flux
```

Ba cách tạo `Mono` hay bị hỏi so sánh:
- **`Mono.just(value)`**: giá trị đã được tính **ngay lúc assembly** (vì Java tính tham số trước khi gọi method). Chỉ dùng khi giá trị đã có sẵn.
- **`Mono.fromCallable(() -> ...)`**: chỉ chạy callable **khi subscribe**. Nếu callable ném exception, nó được chuyển thành signal `onError`. Dùng để bọc một lời gọi đồng bộ (thường kết hợp `subscribeOn`, Phần 9).
- **`Mono.defer(() -> ...)`**: chỉ gọi supplier **khi subscribe**, và supplier trả về một **Mono khác**. Mỗi lần subscribe tạo một Mono mới. Dùng khi hàm của bạn đã trả về Mono nhưng bạn muốn trì hoãn việc gọi nó.

**Bẫy kinh điển:**

```java
Mono<User> m  = Mono.just(callRemoteService());          // callRemoteService() CHẠY NGAY, đồng bộ, kể cả khi không ai subscribe
Mono<User> ok = Mono.fromCallable(this::callRemoteService); // chỉ chạy khi subscribe
```

Với dòng đầu, `callRemoteService()` chạy ngay trên thread hiện tại (có thể là event loop, gây block), và chạy kể cả khi không ai dùng kết quả. Tệ hơn, nếu sau đó bạn thêm `.retry(3)`, retry chỉ phát lại **cùng giá trị đã tính sẵn**, không gọi lại remote service.

**Khi phỏng vấn, trả lời gọn như sau:** *"Mono phát 0 hoặc 1 phần tử, Flux phát 0 tới N, cả hai là Publisher lazy. Khai báo chain chỉ là assembly; dữ liệu chỉ chạy khi có subscribe, và trong WebFlux framework subscribe giá trị trả về của controller, nên tôi không tự gọi subscribe trong code server. Mono.just tính giá trị ngay lúc assembly, fromCallable chạy khi subscribe và chuyển exception thành onError, defer tạo Mono mới mỗi lần subscribe. Bẫy hay gặp là Mono.just(callRemote()) chạy eager và retry không gọi lại."*

---

## Phần 4: Operator hay dùng

**Operator** là các method như `map`, `flatMap`, `filter` mà bạn nối vào Mono/Flux để tạo pipeline. Mỗi operator trả về một Mono/Flux mới bọc cái cũ.

### 4.1. Biến đổi: `map` và `flatMap`

```java
// map: biến đổi ĐỒNG BỘ 1-1 (hàm trả về giá trị thường)
Mono<String> name = userMono.map(User::name);

// flatMap: biến đổi BẤT ĐỒNG BỘ, mỗi phần tử → một Publisher, rồi "làm phẳng"
Mono<Order> order = userMono.flatMap(u -> orderClient.latestOrder(u.id())); // Mono<Order>, không phải Mono<Mono<Order>>
```

Quy tắc chọn rất đơn giản:
- Hàm của bạn trả về **giá trị thường** (`String`, `OrderDto`): dùng `map`.
- Hàm của bạn trả về **`Mono`/`Flux`** (gọi DB, gọi HTTP): dùng `flatMap` (hoặc biến thể). Nếu dùng `map` ở đây, bạn sẽ được `Mono<Mono<Order>>`, và Mono bên trong **không bao giờ được subscribe**, tức lời gọi HTTP không bao giờ chạy.

`flatMap` làm hai việc: subscribe vào Publisher bên trong (gọi là **inner publisher**), rồi đưa các phần tử của nó ra ngoài thành một luồng phẳng.

### 4.2. `flatMap` vs `concatMap` vs `flatMapSequential`

Với `Flux`, khi mỗi phần tử cần một lời gọi bất đồng bộ, có ba lựa chọn khác nhau về **song song** và **thứ tự**:

```java
Flux<Long> ids = Flux.just(1L, 2L, 3L);

ids.flatMap(id -> client.fetch(id));            // SONG SONG, thứ tự kết quả KHÔNG đảm bảo
ids.flatMap(id -> client.fetch(id), 8);         // giới hạn concurrency = 8 (mặc định 256)
ids.concatMap(id -> client.fetch(id));          // TUẦN TỰ: chờ inner trước xong mới subscribe inner sau; giữ thứ tự
ids.flatMapSequential(id -> client.fetch(id));  // song song nhưng PHÁT RA theo thứ tự nguồn (buffer kết quả về sớm)
```

Giả sử `fetch(1)` mất 300ms, `fetch(2)` mất 100ms, `fetch(3)` mất 200ms:
- **`flatMap`**: cả ba chạy cùng lúc; kết quả ra theo thứ tự hoàn thành: 2, 3, 1. Tổng khoảng 300ms.
- **`concatMap`**: chạy lần lượt; kết quả ra 1, 2, 3. Tổng khoảng 600ms.
- **`flatMapSequential`**: cả ba chạy cùng lúc, nhưng kết quả 2 và 3 về sớm được giữ lại cho tới khi 1 xong; ra 1, 2, 3. Tổng khoảng 300ms.

| Operator | Song song | Giữ thứ tự | Dùng khi |
|---|---|---|---|
| `flatMap` | Có (mặc định tới 256 inner cùng lúc) | Không | Nhiều lời gọi I/O độc lập, cần throughput |
| `concatMap` | Không | Có | Thao tác phải tuần tự (ghi theo thứ tự, bước sau phụ thuộc bước trước) |
| `flatMapSequential` | Có | Có | Cần cả tốc độ và thứ tự đầu ra |

> ⚠️ **Lỗi production hay gặp**: `flatMap` không giới hạn concurrency gọi downstream. Một Flux 10.000 phần tử sẽ bắn tới 256 request đồng thời sang service khác, làm sập dịch vụ phía sau hoặc làm cạn connection pool. **Luôn đặt tham số concurrency hợp lý**, ví dụ `flatMap(fn, 8)`.

### 4.3. Kết hợp nhiều nguồn

```java
// zip: chờ TẤT CẢ, kết hợp kết quả (các nguồn chạy song song) — giống Task.WhenAll
Mono<Dashboard> dash = Mono.zip(
        userClient.get(id),
        orderClient.recent(id).collectList(),
        loyaltyClient.points(id))
    .map(t -> new Dashboard(t.getT1(), t.getT2(), t.getT3()));

Flux<String> merged = Flux.merge(fluxA, fluxB);  // trộn theo thời gian đến, subscribe cả hai đồng thời
Flux<String> concat = Flux.concat(fluxA, fluxB); // hết A mới tới B
Mono<Void>   both   = Mono.when(saveA, saveB);   // chờ cả hai hoàn tất, bỏ giá trị
Mono<Resp>   fastest = Mono.firstWithValue(primary, replica); // nguồn nào có giá trị trước thì lấy
```

`Mono.zip` subscribe vào cả ba Mono cùng lúc, nên ba lời gọi chạy song song; tổng thời gian bằng lời gọi chậm nhất chứ không phải tổng ba lời gọi. Kết quả trả về là một `Tuple3`, lấy từng phần bằng `getT1()`, `getT2()`, `getT3()`.

> ⚠️ Hai hành vi của `zip` cần nhớ: nếu **một Mono rỗng**, zip **hoàn tất rỗng** (không phát giá trị, không báo lỗi), rất dễ bị bỏ sót; nếu **một Mono lỗi**, cả zip lỗi và các nguồn còn lại bị hủy.

### 4.4. Xử lý rỗng và giá trị mặc định

```java
Mono<User> user = repo.findById(id)
    .switchIfEmpty(Mono.error(new UserNotFoundException(id))); // rỗng → lỗi

Mono<Config> cfg = cache.get(key)
    .switchIfEmpty(Mono.defer(() -> loadFromDb(key)));         // dùng defer!

Mono<String> nameOrDefault = userMono.map(User::name).defaultIfEmpty("anonymous");
```

- `switchIfEmpty(other)`: nếu nguồn rỗng, chuyển sang Publisher khác.
- `defaultIfEmpty(value)`: nếu nguồn rỗng, phát một giá trị mặc định.

**Bẫy eager evaluation**: nếu bạn viết `switchIfEmpty(loadFromDb(key))`, Java **gọi `loadFromDb(key)` ngay lúc assembly** để tính tham số, bất kể cache có hit hay không. Nếu `loadFromDb` trả về một Mono lazy thuần túy thì chỉ tốn công tạo object. Nhưng nếu nó có side effect ngay khi được gọi (ghi log, tăng counter, gọi đồng bộ trước khi tạo Mono), side effect đó **luôn xảy ra**, kể cả khi cache hit. Bọc bằng `Mono.defer(() -> loadFromDb(key))` để chắc chắn chỉ gọi khi thật sự rỗng.

### 4.5. Lọc, gom, side effect

```java
flux.filter(o -> o.total().signum() > 0)
    .distinct(Order::id)
    .take(100)                         // lấy 100 phần tử rồi cancel upstream
    .skip(10)
    .buffer(50)                        // Flux<List<T>>: gom lô 50 phần tử, hợp để ghi batch
    .collectList()                     // Mono<List<T>> (cẩn thận với Flux vô hạn hoặc rất lớn)
    .doOnNext(list -> log.debug("batch {}", list.size())) // side effect, KHÔNG đổi dữ liệu
    .doOnError(e -> log.error("failed", e))
    .doFinally(signal -> metrics.done(signal));           // chạy khi complete/error/cancel

Mono<Void>  done    = repo.save(order).then();              // bỏ giá trị, chỉ báo hoàn tất
Mono<Order> after   = audit.log(order).thenReturn(order);   // làm xong việc khác rồi trả về order
Mono<Resp>  chained = repo.save(order).then(notify(order)); // nối tiếp: save xong mới subscribe notify
```

Các operator `doOnXxx` dùng cho **side effect** (log, metric): chúng nhìn thấy signal nhưng không thay đổi dữ liệu. `then()` dùng khi bạn chỉ quan tâm "đã xong" chứ không cần giá trị; `then(other)` nghĩa là "xong cái này rồi mới chạy cái kia".

Bẫy tương tự `switchIfEmpty`: trong `then(notify(order))`, method `notify(order)` cũng được gọi lúc assembly (để tạo Mono). Nếu `notify` trả về Mono lazy thì việc gửi thông báo thật vẫn chỉ xảy ra sau khi save xong. Nếu không chắc `notify` có lazy hay không, dùng `then(Mono.defer(() -> notify(order)))`.

**Khi phỏng vấn, trả lời gọn như sau:** *"Hàm trả giá trị thường thì dùng map, trả Mono hoặc Flux thì dùng flatMap, nếu dùng map sẽ được Mono lồng Mono và lời gọi bên trong không chạy. Với Flux, flatMap chạy song song mặc định tới 256 và không giữ thứ tự, concatMap tuần tự giữ thứ tự, flatMapSequential song song nhưng phát theo thứ tự nguồn. Tôi luôn giới hạn concurrency của flatMap để không quá tải downstream. Mono.zip gọi song song như Task.WhenAll, nhưng một nhánh rỗng thì cả zip rỗng. switchIfEmpty nên bọc fallback trong Mono.defer vì Java tính tham số ngay lúc assembly."*

---

## Phần 5: Xử lý lỗi, retry, timeout

### 5.1. Lỗi là một signal

Trong code reactive, bạn **không thể** bọc pipeline trong `try/catch`: exception không được ném ra theo stack thông thường, vì code thật sự chạy sau đó, có khi trên thread khác. Thay vào đó, lỗi là một **signal kết thúc** (`onError`) chảy dọc pipeline: sau `onError`, sequence kết thúc, không còn phần tử nào nữa. Bạn xử lý lỗi bằng các operator.

```java
Mono<Price> price = pricingClient.get(sku)
    .timeout(Duration.ofSeconds(2))                              // quá 2s không phản hồi → TimeoutException
    .retryWhen(Retry.backoff(3, Duration.ofMillis(200))          // retry 3 lần, backoff mũ + jitter mặc định
        .maxBackoff(Duration.ofSeconds(2))
        .filter(ex -> ex instanceof WebClientRequestException     // chỉ retry lỗi tạm thời
                   || ex instanceof TimeoutException)
        .onRetryExhaustedThrow((spec, signal) -> signal.failure())) // hết lượt retry thì ném lỗi gốc
    .onErrorMap(WebClientResponseException.NotFound.class,
                ex -> new SkuNotFoundException(sku))              // đổi loại exception
    .onErrorResume(TimeoutException.class,
                   ex -> cache.lastKnownPrice(sku))               // fallback bằng một Publisher khác
    .onErrorReturn(IllegalStateException.class, Price.UNKNOWN);   // fallback bằng giá trị tĩnh
```

Đọc pipeline trên theo luồng chạy:
1. Gọi pricing service; nếu sau 2 giây chưa có kết quả thì phát `TimeoutException`.
2. Nếu lỗi là lỗi kết nối hoặc timeout (lỗi tạm thời), retry tối đa 3 lần, khoảng chờ tăng dần từ 200ms (có thêm ngẫu nhiên, gọi là **jitter**, để nhiều client không retry cùng lúc), tối đa 2 giây. Lỗi khác (như 404) không retry.
3. Nếu là 404, đổi thành exception nghiệp vụ `SkuNotFoundException`.
4. Nếu vẫn timeout sau khi hết retry, lấy giá cuối cùng đã biết trong cache.
5. Nếu là `IllegalStateException`, trả về `Price.UNKNOWN`.

Bảng ánh xạ sang code imperative quen thuộc:

| Operator | Tương đương imperative |
|---|---|
| `onErrorReturn(value)` | `catch (E e) { return value; }` |
| `onErrorResume(e -> otherMono)` | `catch (E e) { return fallback(); }` |
| `onErrorMap(e -> new X(e))` | `catch (E e) { throw new X(e); }` |
| `doOnError(e -> log(e))` | `catch (E e) { log(e); throw e; }` |
| `doFinally(...)` / `using(...)` | `finally` / try-with-resources |
| `retry(n)` / `retryWhen(spec)` | vòng lặp retry |

### 5.2. Các lưu ý quan trọng

- **`retry` subscribe lại từ đầu.** Nghĩa là nguồn phải **lazy (cold)** để mỗi lần subscribe thực sự gọi lại, và thao tác phải **idempotent** để gọi lại không gây hậu quả (không trừ tiền hai lần). Với `Mono.just(callRemote())`, retry **không gọi lại remote**, vì giá trị đã tính sẵn từ lúc assembly.
- **Tránh `onErrorContinue`.** Nó có ngữ nghĩa phức tạp: chỉ hoạt động với các operator có hỗ trợ, và ảnh hưởng ngược lên upstream theo cách khó đoán. Tài liệu Reactor khuyên tránh. Muốn "lỗi phần tử nào bỏ qua phần tử đó", dùng `flatMap(x -> process(x).onErrorResume(e -> Mono.empty()))`: lỗi được xử lý ngay trong inner publisher của từng phần tử.
- **Exception ném trong lambda của `map`** được tự động chuyển thành signal `onError`. Nhưng lambda không cho ném **checked exception**; hãy bọc lại, ví dụ bằng `Exceptions.propagate(e)`.

> 💡 **Liên hệ .NET**: `retryWhen` tương ứng thư viện Polly; `timeout()` tương ứng `CancellationTokenSource(timeout)` hoặc `Task.WaitAsync(timeout)` (.NET 6+).

**Khi phỏng vấn, trả lời gọn như sau:** *"Trong reactive lỗi là signal onError kết thúc sequence, không dùng try catch được. Tôi dùng onErrorReturn cho giá trị mặc định, onErrorResume cho fallback bằng Publisher khác, onErrorMap để đổi sang exception nghiệp vụ, doOnError để log. Retry dùng retryWhen với Retry.backoff, có filter để chỉ retry lỗi tạm thời, kết hợp timeout. Retry subscribe lại từ đầu nên nguồn phải lazy và thao tác phải idempotent. Tôi tránh onErrorContinue, thay bằng onErrorResume bên trong flatMap."*

---

## Phần 6: Cold vs Hot publisher

### 6.1. Bài toán: vì sao gọi HTTP hai lần?

Một bug kinh điển của người mới:

```java
Mono<User> cold = webClient.get().uri("/users/1").retrieve().bodyToMono(User.class);
cold.subscribe(...); // HTTP call #1
cold.subscribe(...); // HTTP call #2  ← bất ngờ với người mới!
```

Biến `cold` không chứa "kết quả HTTP", mà chứa **công thức** để gọi HTTP. Mỗi lần subscribe là một lần thực hiện công thức, nên có hai request. Hiện tượng này dẫn tới phân biệt **cold** và **hot** publisher.

### 6.2. Hai loại publisher

- **Cold publisher** chỉ phát dữ liệu khi có subscriber, và **mỗi subscriber nhận toàn bộ sequence từ đầu**, bằng một lần thực thi riêng. Ví dụ: request của `WebClient`, `repo.findAll()`, `Flux.range`, `Mono.fromCallable`. Mỗi lần subscribe là một lần gọi mới.
- **Hot publisher** phát dữ liệu **bất kể có subscriber hay không**; subscriber đến sau **chỉ nhận dữ liệu từ lúc đăng ký**, những gì đã phát trước đó thì bỏ lỡ. Ví dụ: sự kiện chuột, giá cổ phiếu, `Sinks.many().multicast()`, một stream Kafka dùng chung.

> 💡 **Hình dung đời thường**: cold giống xem phim trên Netflix: mỗi người bấm play thì phim chạy từ đầu riêng cho người đó. Hot giống truyền hình trực tiếp: kênh phát liên tục, ai bật TV muộn thì xem từ đoạn đang phát, không xem lại được đoạn trước.

| | Cold | Hot |
|---|---|---|
| Khi nào phát dữ liệu | Khi có subscriber; mỗi subscriber nhận toàn bộ sequence từ đầu | Phát bất kể có subscriber hay không; subscriber đến sau chỉ nhận từ lúc đăng ký |
| Ví dụ | Request `WebClient`, `repo.findAll()`, `Flux.range`, `Mono.fromCallable` | Sự kiện chuột, giá cổ phiếu, `Sinks.many().multicast()`, Kafka stream dùng chung |
| Hình dung | Netflix: mỗi người xem từ đầu | Truyền hình trực tiếp |

### 6.3. Chia sẻ một nguồn cold

```java
Mono<User> cached = cold.cache();                   // gọi 1 lần, cache kết quả cho mọi subscriber sau
Mono<User> ttl    = cold.cache(Duration.ofMinutes(1)); // cache có thời hạn

Flux<Tick> shared = tickSource.share();             // hot: multicast, tự kết nối nguồn khi có subscriber đầu tiên,
                                                    // ngắt khi không còn subscriber nào
Flux<Tick> replay = tickSource.replay(10).autoConnect(); // subscriber mới nhận lại 10 phần tử gần nhất
```

- `cache()`: lần subscribe đầu tiên thực hiện gọi thật, các lần sau nhận lại kết quả đã lưu. Sửa được bug gọi HTTP hai lần ở trên.
- `share()`: biến nguồn thành hot, nhiều subscriber dùng chung một lần thực thi.
- `replay(n).autoConnect()`: như hot, nhưng subscriber mới được phát lại n phần tử gần nhất.

### 6.4. `Sinks`: phát dữ liệu từ code imperative

Khi bạn có sự kiện đến từ code bình thường (ví dụ một listener Kafka, một method được gọi khi đơn hàng được tạo) và muốn đẩy chúng vào một Flux cho nhiều client SSE, dùng **`Sinks`** (thay thế `Processor` cũ đã deprecated):

```java
Sinks.Many<OrderEvent> sink = Sinks.many().multicast().onBackpressureBuffer();
Flux<OrderEvent> events = sink.asFlux();     // các client SSE subscribe vào đây

public void onOrderCreated(OrderEvent e) {
    sink.emitNext(e, Sinks.EmitFailureHandler.busyLooping(Duration.ofMillis(50)));
    // hoặc sink.tryEmitNext(e) rồi tự kiểm tra EmitResult (lưu ý: emit đồng thời từ nhiều thread sẽ thất bại)
}
```

`emitNext` kèm `busyLooping(...)` nghĩa là nếu emit thất bại do một thread khác đang emit cùng lúc, thử lại liên tục trong tối đa 50ms. Sink không cho phép nhiều thread emit đồng thời (để tuân thủ quy tắc signal tuần tự của Reactive Streams).

> ⚠️ Một điểm dễ nhầm: `Mono.just(x)` trông có vẻ "hot" vì giá trị đã có sẵn. Nhưng về mặt Reactive Streams, nó vẫn phát lại cho mỗi subscriber. Điều quan trọng cần nhớ là **giá trị được tính lúc assembly**, không phải nó hot hay cold.

**Khi phỏng vấn, trả lời gọn như sau:** *"Cold publisher thực thi riêng cho mỗi subscriber, như một lần gọi WebClient hay query DB, nên subscribe hai lần là gọi hai lần. Hot publisher phát độc lập với subscriber, ai đến muộn thì mất dữ liệu cũ, như stream sự kiện. Muốn chia sẻ nguồn cold thì dùng cache để lưu kết quả, share để multicast, replay để phát lại vài phần tử gần nhất. Để đẩy sự kiện từ code imperative vào Flux cho nhiều client, tôi dùng Sinks.many().multicast()."*

---

## Phần 7: Schedulers, publishOn, subscribeOn

### 7.1. Code reactive chạy trên thread nào?

Reactor **không ép buộc mô hình concurrency** nào. Mặc định, code chạy trên **thread đã gọi `subscribe()`**, hoặc trên **thread phát ra signal** (ví dụ khi response HTTP về, các operator phía sau chạy trên thread Netty đã nhận response). Muốn đổi thread, bạn dùng **Scheduler** (bộ lập lịch, về bản chất là một thread pool) kết hợp với `publishOn` hoặc `subscribeOn`.

### 7.2. Các Scheduler có sẵn

- **`Schedulers.immediate()`**: chạy ngay trên thread hiện tại. Mặc định, hay dùng trong test.
- **`Schedulers.single()`**: một thread duy nhất được dùng lại. Cho tác vụ nhẹ cần tuần tự.
- **`Schedulers.parallel()`**: số thread bằng số core CPU. Dành cho **tác vụ CPU-bound, không bao giờ block**. `Flux.interval` chạy trên scheduler này.
- **`Schedulers.boundedElastic()`**: tối đa 10 × số core thread (mặc định), mỗi thread có hàng đợi giới hạn (mặc định 100.000 task), thread rảnh bị thu hồi sau 60 giây. Dành cho **bọc code blocking** (JDBC, file I/O, SDK cũ). "Bounded" (có giới hạn) là điểm quan trọng: dù code blocking có bùng nổ, số thread vẫn bị chặn.
- **`Schedulers.fromExecutorService(...)`**: dùng executor của bạn khi cần kiểm soát riêng.
- **`Schedulers.elastic()`**: **đã bị xóa** ở Reactor 3.5, vì nó tạo thread không giới hạn, dễ làm sập ứng dụng.

| Scheduler | Đặc điểm | Dùng cho |
|---|---|---|
| `Schedulers.immediate()` | Thread hiện tại | Mặc định / test |
| `Schedulers.single()` | Một thread dùng lại | Tác vụ nhẹ cần tuần tự |
| `Schedulers.parallel()` | Số thread = số core CPU | CPU-bound, không block |
| `Schedulers.boundedElastic()` | Tối đa 10 × số core thread, hàng đợi 100.000 task mỗi thread, thu hồi thread rảnh sau 60s | Bọc code blocking (JDBC, file I/O, SDK cũ) |
| `Schedulers.fromExecutorService(...)` | Executor của bạn | Kiểm soát riêng |
| `Schedulers.elastic()` | Đã bị xóa ở Reactor 3.5 vì không giới hạn thread | Không dùng |

Reactor 3.6+ chạy trên Java 21 có thể cấu hình `boundedElastic` dùng virtual threads, bằng system property `reactor.schedulers.defaultBoundedElasticOnVirtualThreads=true`.

### 7.3. `publishOn` và `subscribeOn`

Đây là cặp câu hỏi rất hay gặp. Ví dụ:

```java
Flux.range(1, 3)                                  // nguồn
    .map(i -> log("map1", i))                     // chạy trên thread của subscribeOn: boundedElastic
    .publishOn(Schedulers.parallel())             // TỪ ĐÂY TRỞ XUỐNG đổi sang parallel
    .map(i -> log("map2", i))                     // parallel
    .subscribeOn(Schedulers.boundedElastic())     // ảnh hưởng NGUỒN (lúc subscribe), vị trí đặt không quan trọng
    .subscribe(i -> log("sub", i));               // parallel
```

Output (tên thread có thể khác số thứ tự):

```
[boundedElastic-1] map1 1
[parallel-1] map2 1
[parallel-1] sub 1
[boundedElastic-1] map1 2
...
```

Giải thích:
- **`subscribeOn(scheduler)`** quyết định thread thực hiện việc **subscribe**, tức là thread mà **nguồn** bắt đầu phát dữ liệu. Ảnh hưởng của nó lan từ nguồn xuống cho tới `publishOn` gần nhất. **Vị trí đặt trong chain không quan trọng** (ở ví dụ, nó đặt gần cuối nhưng vẫn tác động lên nguồn). Nếu có nhiều `subscribeOn`, cái **gần nguồn nhất** thắng. Dùng khi nguồn là code blocking, ví dụ `fromCallable` bọc JDBC.
- **`publishOn(scheduler)`** chuyển các operator **phía sau nó** sang thread của scheduler đó. **Vị trí quan trọng**, và có thể dùng nhiều lần để đổi thread nhiều lần. Dùng khi muốn đẩy phần xử lý nặng sang pool khác sau khi đã nhận được dữ liệu.

> 💡 **Hình dung đời thường**: hãy nghĩ pipeline như một dây chuyền nhà máy. `subscribeOn` quyết định **ai bật máy ở đầu dây chuyền** (dù bạn dán tờ giấy chỉ định ở đâu trên dây chuyền thì người đó vẫn đứng ở đầu). `publishOn` giống một **trạm chuyển giao** đặt ở giữa dây chuyền: từ trạm đó trở đi, một đội công nhân khác tiếp quản.

| | `subscribeOn` | `publishOn` |
|---|---|---|
| Ảnh hưởng | Thread thực hiện subscribe và phát dữ liệu từ nguồn (tới `publishOn` gần nhất phía dưới) | Thread thực thi các operator phía sau nó |
| Vị trí trong chain | Không quan trọng; nhiều `subscribeOn` thì cái gần nguồn nhất thắng | Quan trọng; có thể đổi thread nhiều lần |
| Dùng khi | Nguồn là code blocking (`fromCallable` bọc JDBC) | Chuyển xử lý nặng sang pool khác sau khi nhận dữ liệu |

**`ParallelFlux`**: muốn xử lý CPU-bound thực sự song song trên nhiều core, dùng `flux.parallel(4).runOn(Schedulers.parallel()).map(...).sequential()`. Flux được chia thành 4 "rail" (đường ray), mỗi rail chạy trên một thread, cuối cùng gộp lại.

**Khi phỏng vấn, trả lời gọn như sau:** *"Mặc định Reactor chạy trên thread đã subscribe hoặc thread phát signal, ví dụ thread Netty. parallel có số thread bằng số core cho việc CPU-bound không block; boundedElastic có giới hạn thread và hàng đợi, dùng để bọc code blocking; elastic cũ đã bị xóa vì không giới hạn. subscribeOn quyết định thread phát dữ liệu từ nguồn, đặt ở đâu cũng được, cái gần nguồn nhất thắng; publishOn chuyển thread cho các operator phía sau nó, vị trí quan trọng. Bọc JDBC thì dùng fromCallable cộng subscribeOn boundedElastic."*

---

## Phần 8: Threading model của WebFlux: Netty event loop

### 8.1. Event loop là gì

Spring WebFlux mặc định chạy trên **Reactor Netty** thay vì Tomcat. Netty dùng mô hình **event loop**:

```
                    ┌────────────────────────────────────────────┐
  Kết nối TCP  ───▶ │ Boss/acceptor  ─▶ Event loop group          │
  (10.000 conn)     │                  reactor-http-nio-1 ┐      │
                    │                  reactor-http-nio-2 │ ≈ số │
                    │                  reactor-http-nio-3 │ core │
                    │                  reactor-http-nio-4 ┘      │
                    └────────────────────────────────────────────┘
  Mỗi event loop thread: vòng lặp vô hạn
     select() sự kiện I/O sẵn sàng → chạy handler (decode, controller pipeline, encode) → tiếp tục
```

Đọc sơ đồ:
1. Một thread "acceptor" nhận kết nối TCP mới và giao cho một trong các event loop thread.
2. Có rất ít event loop thread: Reactor Netty mặc định dùng `max(số CPU, 4)` worker thread (cấu hình bằng system property `reactor.netty.ioWorkerCount`). Thread của chúng có tên `reactor-http-nio-N`.
3. Mỗi kết nối được **gắn cố định** với một event loop. Một event loop phục vụ hàng nghìn kết nối.
4. Mỗi event loop là một vòng lặp vô hạn: hỏi hệ điều hành "kết nối nào có dữ liệu sẵn sàng?" (`select()`), chạy handler cho kết nối đó (giải mã request, chạy pipeline của controller, mã hóa response), rồi quay lại hỏi tiếp.
5. Mọi code trong pipeline của bạn (controller, operator) **mặc định chạy trên event loop thread** đó.

### 8.2. Vì sao block event loop là thảm họa

Event loop chỉ hoạt động tốt nếu mỗi handler chạy **rất nhanh** rồi trả lại quyền điều khiển. Nếu code của bạn block 100ms (gọi JDBC chẳng hạn), **mọi kết nối khác trên event loop đó đứng im 100ms**. Với 4 event loop, chỉ cần 4 request đồng thời gọi code blocking là **toàn bộ server tê liệt**.

So sánh với MVC: Tomcat có 200 thread, một thread block chỉ ảnh hưởng đúng một request đó. WebFlux đánh đổi sự an toàn này để lấy hiệu quả: ít thread nhưng phải tuyệt đối không block.

> 💡 **Hình dung đời thường**: event loop giống một nhân viên tổng đài phục vụ hàng nghìn cuộc gọi bằng cách chuyển qua lại rất nhanh, mỗi cuộc vài giây. Nếu nhân viên đó nhấc máy một cuộc rồi nói "chờ tôi tra hồ sơ 5 phút" và đứng chờ luôn, thì hàng nghìn cuộc gọi khác đều bị treo.

**Những thứ block thường gặp:**
- JDBC, JPA/Hibernate.
- `RestTemplate`, `RestClient` (đều là blocking).
- `Thread.sleep`, `Future.get()`, `CompletableFuture.join()`, `Mono.block()`.
- File I/O bằng `java.io`.
- SDK cloud phiên bản cũ.
- `synchronized` có tranh chấp kéo dài.
- Logging đồng bộ ghi file chậm.
- `UUID.randomUUID()` khi nguồn entropy cạn (hiếm gặp trên Linux hiện đại).

Nếu bạn gọi `block()` trên một thread non-blocking của Reactor, Reactor phát hiện và ném lỗi ngay: `IllegalStateException: block()/blockFirst()/blockLast() are blocking, which is not supported in thread reactor-http-nio-2`. Đáng tiếc là các lời gọi blocking khác (JDBC, `Thread.sleep`) không bị phát hiện tự động như vậy, nên cần BlockHound (Phần 9).

**Khi phỏng vấn, trả lời gọn như sau:** *"WebFlux chạy trên Reactor Netty với số event loop thread rất ít, mặc định max của số CPU và 4. Mỗi kết nối gắn với một event loop, và code pipeline mặc định chạy trên chính thread đó. Block event loop 100ms là mọi kết nối trên loop đó đứng 100ms, chỉ vài request blocking là cả server tê liệt, khác với MVC nơi một thread block chỉ ảnh hưởng một request. Những thứ hay block là JDBC, JPA, RestTemplate, Thread.sleep, Future.get, block()."*

---

## Phần 9: Không được block: BlockHound và cách bọc code blocking

### 9.1. Bọc code blocking

Đôi khi bạn bắt buộc phải gọi code blocking trong ứng dụng WebFlux: một DAO JDBC cũ, một SDK chưa có bản reactive. Cách đúng là **chuyển nó sang `boundedElastic`** để không chạy trên event loop:

```java
@Service
@RequiredArgsConstructor
public class LegacyReportService {
    private final LegacyJdbcDao dao; // blocking

    public Mono<Report> getReport(long id) {
        return Mono.fromCallable(() -> dao.loadReport(id))     // lazy, chỉ chạy khi subscribe
                   .subscribeOn(Schedulers.boundedElastic());  // chạy trên pool dành cho blocking
    }

    public Flux<Row> streamRows() {
        return Flux.defer(() -> Flux.fromIterable(dao.loadAll()))
                   .subscribeOn(Schedulers.boundedElastic());
    }
}
```

Hai thành phần đều cần thiết:
- `Mono.fromCallable(...)` đảm bảo lời gọi blocking chỉ chạy **khi subscribe**, không chạy ngay lúc assembly (nếu dùng `Mono.just(dao.loadReport(id))` thì nó chạy ngay trên event loop).
- `.subscribeOn(Schedulers.boundedElastic())` đảm bảo việc subscribe, tức là việc chạy callable, diễn ra trên một thread của boundedElastic thay vì event loop.

> ⚠️ Đây là **lối thoát hiểm**, không phải kiến trúc. Nếu phần lớn code của bạn là blocking, dùng WebFlux chỉ thêm phức tạp mà không có lợi ích gì: bạn mất tính dễ đọc của imperative, lại vẫn bị giới hạn bởi số thread của boundedElastic. Trong trường hợp đó, hãy dùng **MVC (kèm virtual threads)**.

### 9.2. BlockHound

**BlockHound** (thư viện của dự án Reactor) là một Java agent phát hiện lời gọi blocking trên các thread được đánh dấu non-blocking (thread của `Schedulers.parallel()`, `single()`, event loop của Netty) và ném lỗi ngay khi gặp.

```java
// Thường bật trong test
@BeforeAll
static void setup() {
    BlockHound.install();
}

@Test
void detectsBlocking() {
    Mono.delay(Duration.ofMillis(1))            // chạy trên parallel scheduler
        .doOnNext(x -> {
            try { Thread.sleep(10); } catch (InterruptedException e) { throw new RuntimeException(e); }
        })
        .as(StepVerifier::create)
        .expectErrorMatches(e -> e instanceof BlockingOperationError)
        .verify();
}
```

Kết quả: `Mono.delay` phát tín hiệu trên thread `parallel-N`; khi lambda gọi `Thread.sleep`, BlockHound phát hiện lời gọi blocking trên thread non-blocking và ném `BlockingOperationError`. Test pass vì ta mong đợi đúng lỗi đó. Trong test thật, bạn chạy các test endpoint bình thường với BlockHound bật; nếu có code nào vô tình block, test sẽ fail và chỉ ra chỗ block.

Cách dùng:
- Thêm dependency `io.projectreactor.tools:blockhound` (và `blockhound-junit-platform` để tự cài cho JUnit).
- Từ JDK 13+, cần thêm JVM flag `-XX:+AllowRedefinitionToAddDeleteMethods`.
- Có thể cho phép (whitelist) một số lời gọi chấp nhận được: `BlockHound.builder().allowBlockingCallsInside("com.x.Class", "method")`.
- **Không bật ở production** vì có overhead.

**Khi phỏng vấn, trả lời gọn như sau:** *"Nếu buộc phải gọi code blocking trong WebFlux, tôi bọc bằng Mono.fromCallable để nó lazy, cộng subscribeOn boundedElastic để nó chạy trên pool dành cho blocking thay vì event loop. Nhưng đó chỉ là lối thoát; nếu phần lớn code là blocking thì nên dùng MVC với virtual threads. Để phát hiện blocking vô tình, tôi bật BlockHound trong test: nó là Java agent ném lỗi khi có lời gọi blocking trên thread non-blocking. Không bật ở production."*

---

## Phần 10: WebFlux: controller, functional endpoint, WebClient

### 10.1. Annotated controller (giống MVC)

Tin tốt cho người đã biết MVC: WebFlux hỗ trợ cùng kiểu controller với annotation. Khác biệt chính là kiểu trả về là `Mono`/`Flux`.

```java
@RestController
@RequestMapping("/api/orders")
@RequiredArgsConstructor
public class OrderController {
    private final OrderService service;

    @GetMapping("/{id}")
    public Mono<ResponseEntity<OrderDto>> get(@PathVariable String id) {
        return service.find(id)
            .map(ResponseEntity::ok)                          // có giá trị → 200
            .defaultIfEmpty(ResponseEntity.notFound().build()); // rỗng → 404
    }

    @GetMapping
    public Flux<OrderDto> list(@RequestParam(defaultValue = "20") int limit) {
        return service.findRecent().take(limit); // JSON array, Jackson encode
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Mono<OrderDto> create(@Valid @RequestBody Mono<CreateOrderRequest> body) { // body cũng có thể là Mono
        return body.flatMap(service::create);
    }

    // Server-Sent Events: stream vô hạn
    @GetMapping(path = "/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<ServerSentEvent<OrderEvent>> events() {
        return service.events()
            .map(e -> ServerSentEvent.builder(e).event("order").id(e.id()).build());
    }
}
```

Giải thích:
- `get`: `service.find(id)` trả `Mono<OrderDto>`; nếu có giá trị thì `map` thành `200 OK`, nếu rỗng thì `defaultIfEmpty` trả `404`. Đây là cách xử lý "không tìm thấy" phổ biến trong reactive.
- `list`: trả `Flux`; `take(limit)` lấy đủ số phần tử rồi hủy phần còn lại của nguồn.
- `create`: body có thể nhận dạng `Mono<CreateOrderRequest>`; ta dùng `flatMap` để gọi service khi body đã được đọc xong.
- `events`: **SSE (Server-Sent Events)** là chuẩn HTTP cho phép server đẩy liên tục các sự kiện xuống client qua một kết nối giữ mở. Trả `Flux` với `text/event-stream`, mỗi phần tử được gửi đi ngay khi có.

Khác biệt so với MVC:
- Không có `HttpServletRequest` (vì không chạy trên Servlet); dùng `ServerWebExchange`, `ServerHttpRequest`.
- Filter là `WebFilter` thay cho Servlet `Filter`.
- Xử lý exception vẫn dùng `@ControllerAdvice`/`@ExceptionHandler` (handler có thể trả `Mono`), và ProblemDetail được hỗ trợ.
- Trả `Flux<T>` với `application/json` thì Jackson gom lại thành một mảng JSON; với `application/x-ndjson` hoặc `text/event-stream` thì từng phần tử được stream ra ngay.

### 10.2. Functional endpoint

Ngoài annotation, WebFlux có kiểu **functional endpoint**: khai báo route bằng code và xử lý bằng các hàm "handler".

```java
@Configuration
public class OrderRoutes {
    @Bean
    RouterFunction<ServerResponse> routes(OrderHandler h) {
        return RouterFunctions.route()
            .path("/api/v2/orders", b -> b
                .GET("/{id}", h::get)
                .POST("", h::create))
            .build();
    }
}

@Component
@RequiredArgsConstructor
class OrderHandler {
    private final OrderService service;

    Mono<ServerResponse> get(ServerRequest req) {
        return service.find(req.pathVariable("id"))
            .flatMap(o -> ServerResponse.ok().bodyValue(o))
            .switchIfEmpty(ServerResponse.notFound().build());
    }

    Mono<ServerResponse> create(ServerRequest req) {
        return req.bodyToMono(CreateOrderRequest.class)
            .flatMap(service::create)
            .flatMap(o -> ServerResponse.created(URI.create("/api/v2/orders/" + o.id())).bodyValue(o));
    }
}
```

Ưu điểm: toàn bộ routing nằm ở một chỗ, dễ đọc, không dựa vào annotation và reflection. Spring MVC cũng có functional endpoint (`RouterFunction<ServerResponse>` phiên bản servlet) từ 5.2.

> 💡 **Liên hệ .NET**: functional endpoint rất giống **Minimal APIs** của ASP.NET Core (`app.MapGet("/orders/{id}", handler)`).

### 10.3. WebClient

```java
@Bean
WebClient inventoryWebClient(WebClient.Builder builder) {
    HttpClient http = HttpClient.create()
        .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, 2_000)   // timeout kết nối
        .responseTimeout(Duration.ofSeconds(5));              // timeout chờ response
    return builder.baseUrl("http://inventory")
        .clientConnector(new ReactorClientHttpConnector(http))
        .build();
}

public Mono<Stock> stock(String sku) {
    return webClient.get().uri("/stocks/{sku}", sku)
        .retrieve()
        .onStatus(HttpStatusCode::is4xxClientError,
                  resp -> resp.bodyToMono(String.class).map(body -> new InventoryException(body)))
        .bodyToMono(Stock.class);
}
```

`WebClient` là HTTP client non-blocking. Cấu hình timeout ở tầng Reactor Netty (`HttpClient`). `onStatus` cho phép đổi các response 4xx thành exception nghiệp vụ, kèm nội dung body lỗi.

> ⚠️ Bẫy: dùng `exchangeToMono` (API mức thấp hơn, cho bạn toàn quyền xử lý response) mà không tiêu thụ hoặc giải phóng body thì connection không được trả về pool, gây **rò rỉ connection**. `retrieve()` an toàn hơn vì tự lo việc này.

**Khi phỏng vấn, trả lời gọn như sau:** *"WebFlux hỗ trợ controller annotation giống MVC nhưng trả về Mono hoặc Flux; không tìm thấy thì dùng defaultIfEmpty trả 404, stream thì trả Flux với text/event-stream để làm SSE. Không có HttpServletRequest mà là ServerWebExchange, filter là WebFilter, exception vẫn xử lý bằng ControllerAdvice. Ngoài ra có functional endpoint với RouterFunction, giống Minimal APIs. WebClient là client non-blocking, tôi cấu hình connect và response timeout, ưu tiên retrieve thay vì exchangeToMono để tránh rò rỉ connection."*

---

## Phần 11: Context thay cho ThreadLocal

### 11.1. Bài toán: ThreadLocal không còn đáng tin

Trong Spring MVC, rất nhiều thứ dựa vào `ThreadLocal` vì một request luôn chạy trên một thread: MDC (để mỗi dòng log có correlation id), `SecurityContextHolder` (user hiện tại), `TransactionSynchronizationManager` (transaction hiện tại).

Trong reactive, giả định đó sụp đổ theo hai chiều:
- **Một request đi qua nhiều thread**: bắt đầu trên event loop, chuyển sang boundedElastic để gọi JDBC, quay lại event loop khi response HTTP về.
- **Một thread phục vụ xen kẽ nhiều request**: event loop chạy một đoạn của request A, rồi một đoạn của request B, rồi lại A.

Hệ quả: đọc ThreadLocal ở giữa pipeline có thể được giá trị **của request khác**, hoặc rỗng. Log in sai correlation id, hoặc tệ hơn là lấy nhầm user.

### 11.2. Reactor `Context`

**Reactor `Context`** là một map bất biến (immutable) gắn với **subscription**, chứ không gắn với thread. Dù pipeline nhảy qua bao nhiêu thread, mọi operator trong cùng một subscription đều thấy cùng một Context.

Điểm hơi ngược trực giác: Context lan truyền **từ dưới lên** (từ subscriber về phía nguồn), vì nó được gắn vào lúc subscribe, mà subscribe đi từ cuối chain ngược lên đầu. Do đó bạn **ghi** Context ở cuối chain (`contextWrite`), và **đọc** nó ở các operator phía trên.

```java
Mono<String> greeting = Mono.deferContextual(ctx ->
        Mono.just("Hello " + ctx.getOrDefault("user", "anonymous")))
    .contextWrite(Context.of("user", "duc")); // ghi context: đặt ở CUỐI chain (phía subscriber)

// WebFilter đặt correlation id vào Context cho mọi request
@Component
public class CorrelationWebFilter implements WebFilter {
    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        String cid = Optional.ofNullable(exchange.getRequest().getHeaders().getFirst("X-Correlation-Id"))
                             .orElseGet(() -> UUID.randomUUID().toString());
        return chain.filter(exchange).contextWrite(Context.of("correlationId", cid));
    }
}
```

Kết quả: subscribe vào `greeting` sẽ nhận `"Hello duc"`. Nếu bỏ dòng `contextWrite`, kết quả là `"Hello anonymous"`. Trong `CorrelationWebFilter`, `contextWrite` được gắn vào chain của **toàn bộ request**, nên mọi code ở controller, service phía trên đều đọc được `correlationId` bằng `deferContextual`.

> 💡 **Hình dung đời thường**: ThreadLocal giống tờ giấy ghi chú dán trên bàn của nhân viên; khi công việc được chuyển qua nhiều bàn, tờ giấy ở lại bàn cũ. Reactor Context giống phiếu theo dõi được kẹp vào chính hồ sơ: hồ sơ đi tới bàn nào thì phiếu đi theo tới đó.

### 11.3. Spring tích hợp sẵn

- **Security**: Spring Security reactive lưu user hiện tại trong Reactor Context, đọc bằng `ReactiveSecurityContextHolder.getContext()` (trả về `Mono<SecurityContext>`).
- **Transaction**: `@Transactional` hoạt động trên method trả `Mono`/`Flux` khi có `ReactiveTransactionManager` (R2DBC, MongoDB reactive). Hoặc dùng `TransactionalOperator` để quản lý bằng code. Transaction được gắn vào Context, không phải ThreadLocal.
- **MDC và tracing**: từ Reactor 3.5, kết hợp thư viện **Micrometer Context Propagation**. Bật `Hooks.enableAutomaticContextPropagation()` (với Boot 3.2+: `spring.reactor.context-propagation=auto`) để các giá trị ThreadLocal đã đăng ký (MDC, trace id) được **tự động khôi phục** quanh mỗi operator từ Context. Nhờ vậy code log thông thường vẫn in đúng trace id.

> 💡 **Liên hệ .NET**: Reactor Context đóng vai trò của `AsyncLocal<T>`. Khác biệt: `AsyncLocal` tự động chảy theo `await` mà bạn không phải làm gì; trong Java, ThreadLocal không tự chảy qua reactive, nên phải dùng Context hoặc bật context propagation.

**Khi phỏng vấn, trả lời gọn như sau:** *"Trong reactive một request đi qua nhiều thread và một thread phục vụ xen kẽ nhiều request, nên ThreadLocal như MDC hay SecurityContextHolder không đáng tin. Reactor Context là map bất biến gắn với subscription, lan từ subscriber lên nguồn, nên ghi bằng contextWrite ở cuối chain, thường trong một WebFilter, và đọc bằng deferContextual. Spring Security reactive dùng ReactiveSecurityContextHolder, transaction reactive gắn vào Context, còn MDC và tracing thì bật automatic context propagation của Micrometer, Boot 3.2 có property spring.reactor.context-propagation=auto."*

---

## Phần 12: R2DBC

### 12.1. Vì sao cần R2DBC

JDBC, nền tảng của JPA/Hibernate, là API **blocking**: mỗi lần query, thread chờ cho tới khi DB trả kết quả. Dùng JDBC trong WebFlux là block event loop (Phần 8). **R2DBC (Reactive Relational Database Connectivity)** là đặc tả SPI **non-blocking** cho database quan hệ. Có driver cho PostgreSQL, MySQL/MariaDB, SQL Server, Oracle, H2.

### 12.2. Spring Data R2DBC

```java
@Table("orders")
public record OrderEntity(@Id Long id, Long customerId, BigDecimal total, Instant createdAt) {}

public interface OrderRepository extends ReactiveCrudRepository<OrderEntity, Long> {
    Flux<OrderEntity> findByCustomerId(Long customerId);       // derived query giống Spring Data JPA

    @Query("SELECT * FROM orders WHERE total > :min ORDER BY created_at DESC LIMIT :limit")
    Flux<OrderEntity> findLarge(BigDecimal min, int limit);
}

@Service
@RequiredArgsConstructor
public class OrderService {
    private final OrderRepository repo;
    private final DatabaseClient db; // viết SQL tự do, linh hoạt

    @Transactional // dùng R2dbcTransactionManager (Boot tự cấu hình)
    public Mono<OrderEntity> place(OrderEntity o) {
        return repo.save(o)
            .flatMap(saved -> db.sql("UPDATE customers SET order_count = order_count + 1 WHERE id = :id")
                .bind("id", saved.customerId())
                .fetch().rowsUpdated()
                .thenReturn(saved));   // update xong thì trả về đơn đã lưu
    }
}
```

```yaml
spring:
  r2dbc:
    url: r2dbc:postgresql://localhost:5432/orders
    username: app
    password: secret
    pool:
      max-size: 20
```

Giải thích `place`: lưu đơn hàng, sau khi lưu xong thì tăng `order_count` của khách hàng bằng SQL tự viết, rồi trả về đơn đã lưu. Cả hai thao tác nằm trong một transaction reactive: nếu update lỗi, insert cũng bị rollback.

### 12.3. R2DBC so với JPA

Đây là điểm quan trọng nhất: **Spring Data R2DBC không phải ORM đầy đủ**.
- **Không có quan hệ** như `@OneToMany`, `@ManyToOne`, không lazy loading, không cascade. Mỗi entity ánh xạ đơn giản một bảng; muốn lấy đơn hàng kèm dòng hàng, bạn tự viết query join hoặc gọi hai query rồi ghép.
- **Không có persistence context**, không dirty checking (tự phát hiện field thay đổi để update), không cache cấp 1/cấp 2. Muốn update phải gọi `save` tường minh.
- Migration bằng Flyway/Liquibase vẫn chạy qua JDBC, nên bạn cần thêm driver JDBC chỉ để chạy migration.
- Hệ sinh thái nhỏ và ít trưởng thành hơn.
- Một lựa chọn khác là **Hibernate Reactive** (ORM reactive dựa trên Vert.x), không phải R2DBC.

| | JPA/Hibernate (JDBC) | Spring Data R2DBC |
|---|---|---|
| Blocking | Có | Không |
| ORM đầy đủ (quan hệ, lazy loading, cascade) | Có | Không, mapping đơn giản một bảng, quan hệ phải tự join/query |
| Persistence context, dirty checking, cache cấp 1/2 | Có | Không |
| Migration Flyway/Liquibase | Native | Chạy qua JDBC (cần thêm driver JDBC) |
| Hệ sinh thái, độ trưởng thành | Rất lớn | Nhỏ hơn |
| Hibernate Reactive | Không áp dụng | Lựa chọn khác: ORM reactive dựa Vert.x, không phải R2DBC |

> 💡 **Liên hệ .NET**: bên .NET, EF Core có API async đầy đủ (`ToListAsync`) mà vẫn là ORM hoàn chỉnh. Java không có thứ tương đương: JPA thì blocking, R2DBC thì non-blocking nhưng không phải ORM đầy đủ. Đây là lý do dev .NET thường thấy lựa chọn ở Java khó xử hơn.

**Khi phỏng vấn, trả lời gọn như sau:** *"R2DBC là SPI non-blocking cho DB quan hệ, vì JDBC blocking không dùng được trong WebFlux. Spring Data R2DBC có repository giống JPA nhưng không phải ORM đầy đủ: không có quan hệ, lazy loading, cascade, persistence context hay dirty checking, quan hệ phải tự join. Transaction dùng R2dbcTransactionManager với @Transactional trên method trả Mono. Tôi chỉ chọn R2DBC khi đã reactive end-to-end và mô hình dữ liệu đơn giản; domain phức tạp nhiều quan hệ thì JPA với MVC hiệu quả hơn về năng suất."*

---

## Phần 13: WebFlux vs MVC vs Virtual Threads — khi nào chọn gì

Đây là câu hỏi gần như chắc chắn xuất hiện, và là nơi bạn thể hiện tư duy senior: không phải "cái nào tốt hơn" mà là "cái nào phù hợp với bài toán nào".

### 13.1. Bảng so sánh

| Tiêu chí | Spring MVC (platform threads) | Spring MVC + Virtual Threads (Java 21, Boot 3.2+) | Spring WebFlux |
|---|---|---|---|
| Mô hình code | Imperative, blocking | Imperative, blocking (nhưng rẻ) | Reactive, non-blocking |
| Độ dễ đọc/debug | Cao | Cao | Thấp hơn |
| Concurrency với tải I/O | Giới hạn bởi pool (khoảng 200) | Rất cao (hàng chục, hàng trăm nghìn virtual thread) | Rất cao |
| Thư viện | JDBC/JPA, mọi thứ | JDBC/JPA, mọi thứ (lưu ý pinning) | Cần driver reactive (R2DBC, reactive Mongo/Redis, WebClient) |
| Backpressure | Không | Không (phải tự giới hạn bằng semaphore...) | Có sẵn |
| Streaming (SSE, WebSocket, stream lớn) | Hạn chế (async servlet) | Làm được nhưng không có operator | Rất tốt |
| Kết hợp (song song, timeout, retry, race) | Thủ công (`CompletableFuture`) | Thủ công / Structured Concurrency (preview) | Operator phong phú |
| ThreadLocal | Hoạt động | Hoạt động (cẩn thận bộ nhớ khi hàng triệu thread) | Không, dùng Context |

### 13.2. Virtual Threads có "giết" reactive không?

**Virtual thread** (JEP 444, Java 21) là thread nhẹ do JVM quản lý, chạy trên một số ít platform thread gọi là **carrier thread**. Điểm mấu chốt: khi một virtual thread block I/O (gọi JDBC, gọi HTTP), JVM **"unmount"** nó khỏi carrier thread, và carrier đi chạy virtual thread khác. Khi I/O xong, virtual thread được "mount" lại lên một carrier để chạy tiếp.

Nói cách khác, virtual threads làm cho **blocking trở nên rẻ**: bạn vẫn viết code imperative đơn giản (`User u = repo.findById(id)`), nhưng bên dưới JVM làm đúng điều mà reactive làm thủ công: không để thread thật ngồi chờ. Với Boot 3.2+, chỉ cần `spring.threads.virtual.enabled=true`. Với phần lớn ứng dụng CRUD/microservice thiên về I/O, MVC + virtual threads đạt khả năng mở rộng gần như reactive.

> 💡 **Hình dung đời thường**: quay lại ví dụ nhà hàng. Virtual threads giống việc mỗi bàn có một "phiếu phục vụ" riêng (virtual thread), còn bồi bàn thật (carrier) chỉ có vài người. Khi một phiếu phải chờ bếp, bồi bàn kẹp phiếu lên giá và đi xử lý phiếu khác; bếp xong thì bồi bàn nào rảnh lấy phiếu xuống làm tiếp. Bạn vẫn viết quy trình phục vụ tuần tự cho từng bàn, nhưng không ai phải đứng chờ.

**Reactive vẫn có lợi thế khi:**
- Cần **backpressure** và xử lý stream: Kafka stream, SSE, WebSocket, gateway chuyển tiếp dữ liệu lớn.
- Pipeline kết hợp phức tạp: fan-out ra nhiều service, lấy kết quả nhanh nhất, timeout từng nhánh, retry, rate limit.
- Hệ thống đã reactive end-to-end. Ví dụ Spring Cloud Gateway được xây trên WebFlux (dù nay đã có thêm biến thể Server MVC).

**Lưu ý với virtual threads:**
- **Pinning** ("bị ghim"): trong Java 21–23, nếu virtual thread block **bên trong khối `synchronized`**, nó bị ghim vào carrier thread, không unmount được, mất lợi ích. Nếu mọi carrier đều bị ghim, ứng dụng có thể deadlock. **Java 24 (JEP 491)** đã giải quyết pinning với `synchronized`. Native call/JNI vẫn gây pin.
- **Không pool virtual thread.** Chúng rẻ đến mức tạo mới cho mỗi task. Muốn giới hạn truy cập tài nguyên (connection DB), dùng pool connection hoặc semaphore. Lưu ý **nút cổ chai chuyển từ thread sang connection pool**: 10.000 virtual thread cùng gọi DB thì vẫn chỉ có 20 connection.
- Tác vụ CPU-bound **không nhanh hơn**; virtual thread chỉ giúp khi chờ I/O.

### 13.3. Khung quyết định khi phỏng vấn

1. CRUD, dùng JPA, team quen imperative: chọn **MVC**, thêm **virtual threads** nếu dùng Java 21 và tải I/O cao.
2. Streaming, gateway, nhiều kết nối dài, cần backpressure, hoặc stack reactive đã có sẵn: chọn **WebFlux**.
3. **Không trộn**: WebFlux mà gọi JDBC khắp nơi là tệ nhất của cả hai thế giới: phức tạp của reactive cộng giới hạn của blocking.

**Khi phỏng vấn, trả lời gọn như sau:** *"Với CRUD dùng JPA và team quen imperative, tôi chọn MVC, và nếu Java 21 thì bật virtual threads: blocking trở nên rẻ vì JVM unmount virtual thread khi chờ I/O, nên concurrency gần bằng reactive mà code vẫn đơn giản. WebFlux đáng giá khi cần streaming như SSE, WebSocket, gateway, cần backpressure, hoặc composition phức tạp, và toàn stack có driver non-blocking. Với virtual threads cần nhớ pinning trong synchronized trước Java 24, và nút cổ chai chuyển sang connection pool. Tôi không bao giờ dùng WebFlux mà gọi JDBC khắp nơi."*

---

## Phần 14: Testing và debug reactive

### 14.1. StepVerifier

Bạn không thể test Mono/Flux bằng cách gọi rồi `assertEquals` (vì chúng lazy và có thể bất đồng bộ). **`StepVerifier`** (thư viện `reactor-test`) subscribe vào publisher và kiểm tra lần lượt từng signal:

```java
@Test
void zipCombinesResults() {
    Mono<String> result = Mono.zip(Mono.just("a"), Mono.just("b")).map(t -> t.getT1() + t.getT2());

    StepVerifier.create(result)
        .expectNext("ab")          // mong đợi phần tử "ab"
        .verifyComplete();         // rồi complete; verify() mới thực sự subscribe
}

@Test
void errorIsMapped() {
    StepVerifier.create(service.find("missing"))
        .expectError(OrderNotFoundException.class)
        .verify();
}

@Test
void virtualTimeForDelays() {
    // Không phải chờ 1 giờ thật: dùng virtual time
    StepVerifier.withVirtualTime(() -> Flux.interval(Duration.ofMinutes(30)).take(2))
        .expectSubscription()
        .thenAwait(Duration.ofHours(1))   // "tua nhanh" đồng hồ ảo 1 giờ
        .expectNext(0L, 1L)
        .verifyComplete();
}
```

**Virtual time** thay đồng hồ thật bằng đồng hồ ảo, nên test có `Flux.interval(30 phút)` chạy xong trong mili giây. Lưu ý publisher phải được tạo **bên trong** lambda truyền cho `withVirtualTime`, để nó dùng scheduler ảo.

Công cụ khác:
- `TestPublisher`: giả lập một publisher, chủ động phát phần tử hoặc lỗi theo ý bạn.
- `PublisherProbe`: kiểm tra một nhánh có được subscribe hay không, ví dụ xác nhận `switchIfEmpty` thực sự chạy fallback.

**`WebTestClient`** dùng cho integration test WebFlux (cũng dùng được cho MVC):

```java
@WebFluxTest(OrderController.class)
class OrderControllerTest {
    @Autowired WebTestClient client;
    @MockitoBean OrderService service; // Boot 3.4+ (thay @MockBean đã deprecated)

    @Test
    void returns404() {
        when(service.find("x")).thenReturn(Mono.empty());
        client.get().uri("/api/orders/x").exchange().expectStatus().isNotFound();
    }
}
```

### 14.2. Debug

**Bài toán**: khi pipeline reactive lỗi, stack trace thường chỉ toàn frame nội bộ của Reactor (`FluxMap$MapSubscriber.onNext`, `MonoFlatMap...`), không cho biết operator nào được **lắp ráp** ở dòng nào trong code của bạn. Lý do: lúc lỗi xảy ra (subscription time), stack phản ánh đường đi của signal, chứ không phải nơi bạn viết `.map(...)` (assembly time).

Các công cụ:
- **`log()`**: `flux.log("orders")` in ra mọi signal đi qua điểm đó (onSubscribe, request, onNext, onError, cancel). Rất hữu ích để thấy request/cancel bất thường. Chi phí thấp đến vừa, chỉ dùng khi debug.
- **`checkpoint("mô tả")`**: đánh dấu một điểm trong chain; lỗi đi qua điểm đó sẽ được kèm mô tả, giúp biết lỗi đi qua đâu. Chi phí thấp, dùng được ở production.
- **`Hooks.onOperatorDebug()`**: ghi lại stack trace lúc assembly cho **mọi** operator. Thông tin đầy đủ nhất nhưng **rất đắt**, chỉ dùng ở máy local.
- **ReactorDebugAgent** (thư viện `reactor-tools`): một Java agent sửa bytecode để thêm thông tin assembly, chi phí thấp hơn nhiều. Chấp nhận được ở production. Boot tự khởi tạo khi `reactor-tools` có trên classpath (`spring.reactor.debug-agent.enabled`).
- **`doOnNext/doOnError/doOnCancel`**: log có chọn lọc.
- **Metrics**: Micrometer, ví dụ `.name("x").tap(Micrometer.metrics(registry))`.

| Công cụ | Cách dùng | Chi phí |
|---|---|---|
| `log()` | `flux.log("orders")` in mọi signal | Thấp đến vừa, chỉ khi debug |
| `checkpoint("mô tả")` | Đánh dấu điểm trong chain; lỗi đi qua sẽ kèm mô tả | Thấp, dùng được ở production |
| `Hooks.onOperatorDebug()` | Ghi stack trace lúc assembly cho mọi operator | Rất đắt, chỉ dùng local |
| ReactorDebugAgent (`reactor-tools`) | Java agent thêm thông tin assembly vào bytecode | Chấp nhận được ở production |
| `doOnNext/doOnError/doOnCancel` | Log có chọn lọc | Tùy lượng log |
| Metrics | `.name("x").tap(Micrometer.metrics(registry))` | Thấp |

```java
return orderRepo.findById(id)
    .checkpoint("order lookup")                     // xuất hiện trong trace khi lỗi
    .flatMap(o -> paymentClient.charge(o))
    .checkpoint("payment charge", true);            // forceStackTrace = true: ghi stack thật (đắt hơn)
```

**Lỗi phổ biến nhất khi debug: "Code của tôi không chạy".** Nguyên nhân gần như luôn là quên subscribe, hoặc tạo Mono rồi bỏ đi, không nối vào chain được trả về:

```java
public Mono<Void> process(Order o) {
    auditService.log(o);              // TẠO Mono nhưng không ai subscribe → không chạy!
    return repo.save(o).then();
}
// Đúng:
public Mono<Void> process(Order o) {
    return auditService.log(o).then(repo.save(o)).then();
}
```

Ở phiên bản sai, `auditService.log(o)` trả về một Mono, nhưng Mono đó bị bỏ đi: không ai subscribe, nên không có audit nào được ghi, và không có lỗi nào xuất hiện. Phiên bản đúng nối nó vào chain trả về, nên khi framework subscribe chain, audit được ghi trước rồi mới save.

**Khi phỏng vấn, trả lời gọn như sau:** *"Tôi test bằng StepVerifier, kiểm tra từng signal expectNext, expectError, verifyComplete, và dùng withVirtualTime để test delay mà không phải chờ thật; integration test thì dùng WebTestClient. Debug khó vì stack trace phản ánh lúc subscription chứ không phải lúc assembly. Tôi đặt checkpoint ở các ranh giới quan trọng, bật ReactorDebugAgent vì chi phí thấp dùng được production, dùng log() để xem chuỗi signal, còn Hooks.onOperatorDebug chỉ dùng local. Lỗi phổ biến nhất là tạo Mono mà không nối vào chain trả về nên nó không bao giờ chạy."*

---

## Góc nhìn từ .NET

| Java / Reactor | .NET | Ghi chú |
|---|---|---|
| `Mono<T>` | `Task<T>` / `ValueTask<T>` | Khác: `Task` hot/eager (đã chạy khi tạo), `Mono` lazy (chạy khi subscribe), subscribe 2 lần chạy 2 lần |
| `Flux<T>` | `IAsyncEnumerable<T>` (pull-based) / `IObservable<T>` (Rx.NET, push-based) | Flux là push có backpressure qua `request(n)`, kiểu "push-pull" |
| `flatMap` / `map` | `await` rồi gọi tiếp / `Select` | async/await cho phép .NET viết non-blocking theo phong cách imperative |
| `Mono.zip(a, b)` | `Task.WhenAll(a, b)` | |
| `Mono.firstWithValue` | `Task.WhenAny` (gần giống) | |
| `timeout()` | `CancellationTokenSource(timeout)` / `Task.WaitAsync(timeout)` (.NET 6+) | |
| `retryWhen` | Polly | |
| `cancel()` khi client ngắt kết nối | `CancellationToken` (`HttpContext.RequestAborted`) | Reactor tự lan truyền cancel; .NET phải truyền token thủ công |
| Reactor `Context` | `AsyncLocal<T>` | `AsyncLocal` tự chảy qua `await`; ThreadLocal của Java không chảy qua reactive |
| `Schedulers.boundedElastic()` | `Task.Run` (ThreadPool) | Bọc code blocking |
| `block()` trong event loop | `.Result` / `.Wait()` gây thread pool starvation, deadlock (ASP.NET cũ có SynchronizationContext) | Cùng bài học: "async all the way" |
| Netty event loop | Kestrel (trước dùng libuv, nay dùng sockets + thread pool) | ASP.NET Core vốn async mặc định |
| `Sinks.many()` | `Channel<T>` / `Subject<T>` (Rx.NET) | |
| WebFlux vs MVC | Không có chia đôi: ASP.NET Core một stack, async-first | Virtual threads gần với trải nghiệm .NET hơn |
| R2DBC | EF Core async (`ToListAsync`), vẫn là ORM đầy đủ | Java: JPA blocking, R2DBC không phải ORM đầy đủ |

**Khác biệt 1: cú pháp so với thư viện.** `async/await` của C# là **cú pháp**: compiler biến method thành state machine, code nhìn như imperative nhưng chạy non-blocking. Java không có cú pháp này, nên phải chọn giữa (a) **reactive**, tức một thư viện với operator, viết theo kiểu chuỗi hàm; hoặc (b) **virtual threads**, tức viết blocking bình thường và để JVM lo việc unmount. Với dev .NET, virtual threads cho cảm giác gần với async/await nhất, nhưng cơ chế nằm ở runtime chứ không phải compiler.

**Khác biệt 2: eager và lazy.** Đây là chỗ dev .NET hay vấp nhất. `var t = GetUserAsync();` trong C# đã gửi request đi ngay. `Mono<User> m = getUser();` trong Java chưa làm gì cả cho tới khi được subscribe, và subscribe hai lần là gửi hai request. Hãy luôn tự hỏi "ai sẽ subscribe cái Mono này?".

**Khác biệt 3: cancellation.** Trong .NET bạn phải truyền `CancellationToken` qua từng lớp. Trong Reactor, khi client ngắt kết nối hoặc một `timeout` kích hoạt, signal `cancel` tự lan ngược lên toàn bộ pipeline và hủy các lời gọi đang chạy (nếu driver hỗ trợ), không cần truyền gì thủ công.

---

## Câu hỏi phỏng vấn thường gặp

### Cơ bản

**Q1. Reactive programming là gì? Lợi ích?**
<details><summary>Đáp án</summary>

Là mô hình lập trình non-blocking với luồng dữ liệu bất đồng bộ, khai báo pipeline và có backpressure; lợi ích chính là phục vụ nhiều kết nối đồng thời với ít thread.

Thread không ngồi chờ I/O mà đăng ký callback rồi đi làm việc khác, nên ổn định dưới tải I/O cao. Ngoài ra kết hợp mạnh (song song, timeout, retry chỉ bằng operator) và có backpressure. Đổi lại khó học, khó debug, toàn stack phải non-blocking. Xem Phần 1.

**Điểm cộng**: nói rõ reactive không làm một request nhanh hơn, nó tăng khả năng mở rộng.

</details>

**Q2. `Mono` và `Flux` khác nhau thế nào?**
<details><summary>Đáp án</summary>

`Mono` phát 0 hoặc 1 phần tử, `Flux` phát 0 tới N phần tử (có thể vô hạn).

Cả hai đều là `Publisher`, lazy (chỉ chạy khi subscribe), và kết thúc bằng complete hoặc error. `Mono` dùng cho một kết quả (tìm theo id, gọi HTTP), `Flux` cho danh sách hoặc stream sự kiện. `Mono<Void>` chỉ báo hoàn tất. Xem Phần 3.

**Điểm cộng**: so sánh `Mono` với `CompletableFuture` (Mono lazy và hủy được) và với `Task` của .NET (Task eager).

</details>

**Q3. Bốn interface của Reactive Streams là gì?**
<details><summary>Đáp án</summary>

`Publisher`, `Subscriber`, `Subscription`, `Processor`.

`Publisher` có `subscribe`; `Subscriber` nhận bốn signal `onSubscribe`, `onNext`, `onError`, `onComplete`; `Subscription` có `request(n)` và `cancel`; `Processor` vừa là Subscriber vừa là Publisher. Có trong JDK 9 dưới dạng `java.util.concurrent.Flow`. Xem Phần 2.

**Điểm cộng**: nêu quy tắc `onSubscribe onNext* (onError | onComplete)?` và việc signal phải tuần tự.

</details>

**Q4. Backpressure là gì?**
<details><summary>Đáp án</summary>

Là cơ chế consumer báo cho producer biết nó xử lý được bao nhiêu, qua `request(n)`, để producer không gửi quá và làm tràn bộ nhớ.

Ví dụ đọc Kafka 50.000 msg/s nhưng ghi DB chỉ 5.000/s: không có backpressure thì buffer phình tới OOM. Với nguồn không thể chậm lại (sự kiện, tick), dùng `onBackpressureBuffer` (có giới hạn), `onBackpressureDrop`, `onBackpressureLatest`, hoặc `limitRate`. Xem Phần 2.3.

**Điểm cộng**: biết backpressure qua mạng phụ thuộc giao thức (TCP flow control, RSocket end-to-end).

</details>

**Q5. `map` và `flatMap` khác nhau thế nào?**
<details><summary>Đáp án</summary>

`map` dùng khi hàm biến đổi trả về giá trị thường (đồng bộ, 1-1); `flatMap` dùng khi hàm trả về `Publisher` (gọi I/O bất đồng bộ).

`flatMap` subscribe vào inner publisher và làm phẳng kết quả; với Flux thì các inner chạy song song và không giữ thứ tự. Dùng `map` với hàm trả Mono sẽ cho ra `Mono<Mono<T>>` và Mono bên trong không bao giờ được subscribe. Xem Phần 4.1.

**Điểm cộng**: nhắc tham số concurrency của `flatMap` và các biến thể `concatMap`, `flatMapSequential`.

</details>

**Q6. "Nothing happens until you subscribe" nghĩa là gì?**
<details><summary>Đáp án</summary>

Nghĩa là khai báo chain chỉ là lắp ráp (assembly) pipeline; dữ liệu chỉ chảy khi có subscriber.

Trong WebFlux, framework subscribe giá trị trả về của controller. Hệ quả: một Mono được tạo ra mà không nối vào chain trả về sẽ không bao giờ chạy, và không có lỗi nào báo cho bạn. Xem Phần 3.1 và 14.2.

**Điểm cộng**: phân biệt assembly time với subscription time, và giải thích vì sao không tự gọi `subscribe()` trong code server.

</details>

**Q7. Vì sao không được gọi code blocking trong WebFlux?**
<details><summary>Đáp án</summary>

Vì WebFlux chạy trên rất ít event loop thread (xấp xỉ số core); block một thread làm mọi kết nối trên loop đó đứng im.

Chỉ vài lời gọi blocking đồng thời là cả server ngừng phản hồi. Phải dùng driver non-blocking (R2DBC, WebClient...), hoặc bọc code blocking bằng `Mono.fromCallable(...).subscribeOn(Schedulers.boundedElastic())`. Xem Phần 8 và 9.

**Điểm cộng**: so sánh với MVC (200 thread, một thread block chỉ ảnh hưởng một request) và nhắc BlockHound.

</details>

### Trung cấp

**Q8. `flatMap`, `concatMap`, `flatMapSequential` khác nhau thế nào?**
<details><summary>Đáp án</summary>

`flatMap` chạy song song (mặc định tới 256) và không giữ thứ tự; `concatMap` chạy tuần tự và giữ thứ tự; `flatMapSequential` chạy song song nhưng phát kết quả theo thứ tự nguồn.

`flatMapSequential` giữ tạm các kết quả về sớm cho tới khi các kết quả trước đó xong. Chọn `flatMap` cho throughput, `concatMap` khi thao tác phải tuần tự, `flatMapSequential` khi cần cả hai. Luôn cân nhắc tham số concurrency của `flatMap` để không quá tải downstream. Xem Phần 4.2.

**Điểm cộng**: kể sự cố thực tế khi `flatMap` không giới hạn làm cạn connection pool của service phía sau.

</details>

**Q9. `publishOn` và `subscribeOn` khác nhau thế nào?**
<details><summary>Đáp án</summary>

`subscribeOn` quyết định thread thực hiện subscribe và phát dữ liệu từ nguồn, vị trí đặt không quan trọng; `publishOn` chuyển thread cho các operator phía sau nó, vị trí quan trọng.

Nhiều `subscribeOn` thì cái gần nguồn nhất thắng; `publishOn` có thể dùng nhiều lần để đổi thread nhiều lần. Bọc code blocking: `fromCallable(...).subscribeOn(boundedElastic())`. Chuyển xử lý nặng sau khi nhận dữ liệu: `publishOn(parallel())`. Xem Phần 7.3.

**Điểm cộng**: giải thích bằng ví dụ log tên thread.

</details>

**Q10. Cold và hot publisher khác nhau thế nào? Cho ví dụ.**
<details><summary>Đáp án</summary>

Cold publisher thực thi riêng cho mỗi subscriber từ đầu; hot publisher phát độc lập với subscriber, ai đến muộn thì mất dữ liệu cũ.

Cold: request WebClient, query DB. Hot: sự kiện, `Sinks.many().multicast()`, nguồn sau `share()`. Muốn chia sẻ một nguồn cold: `cache()`, `share()`, `replay()`. Xem Phần 6.

**Điểm cộng**: nêu bẫy subscribe hai lần vào Mono của WebClient gây hai HTTP call.

</details>

**Q11. `Mono.just` vs `Mono.fromCallable` vs `Mono.defer`?**
<details><summary>Đáp án</summary>

`just` tính giá trị ngay lúc assembly (eager); `fromCallable` chạy callable khi subscribe (lazy); `defer` tạo Publisher mới mỗi lần subscribe (lazy).

`fromCallable` chuyển exception của callable thành `onError`, dùng để bọc lời gọi đồng bộ. `defer` dùng khi hàm của bạn đã trả về Mono nhưng muốn trì hoãn việc gọi. Retry chỉ có ý nghĩa với nguồn lazy: `Mono.just(callRemote()).retry(3)` không gọi lại remote. Xem Phần 3.2.

**Điểm cộng**: chỉ ra `Mono.just(blockingCall())` còn chạy blocking ngay trên event loop.

</details>

**Q12. Bẫy của `switchIfEmpty`?**
<details><summary>Đáp án</summary>

Tham số của nó được Java đánh giá ngay lúc assembly, nên `switchIfEmpty(loadFromDb())` luôn gọi `loadFromDb()`, kể cả khi nguồn không rỗng.

Nếu `loadFromDb()` chỉ tạo một Mono lazy thì chỉ tốn công tạo object; nhưng nếu nó có side effect hoặc tốn kém ngay khi gọi, side effect đó luôn xảy ra. Dùng `switchIfEmpty(Mono.defer(() -> loadFromDb()))`. Xem Phần 4.4.

**Điểm cộng**: nêu bẫy tương tự với `then(...)` và cách kiểm tra bằng `PublisherProbe`.

</details>

**Q13. Xử lý lỗi và retry trong Reactor thế nào?**
<details><summary>Đáp án</summary>

Dùng `onErrorReturn`, `onErrorResume`, `onErrorMap`, `doOnError`; retry bằng `retryWhen(Retry.backoff(n, minBackoff).filter(...))` cho lỗi tạm thời; kết hợp `timeout()`.

Lỗi là signal kết thúc, không dùng try/catch quanh pipeline được. Retry subscribe lại từ đầu nên nguồn phải lazy và thao tác phải idempotent. Tránh `onErrorContinue`; muốn bỏ qua phần tử lỗi thì dùng `onErrorResume` bên trong `flatMap`. Xem Phần 5.

**Điểm cộng**: nhắc jitter trong backoff và việc chỉ retry lỗi tạm thời bằng `filter`.

</details>

**Q14. Làm sao truyền correlation id/security context trong WebFlux?**
<details><summary>Đáp án</summary>

Dùng Reactor `Context` thay cho ThreadLocal, vì request nhảy qua nhiều thread.

Ghi bằng `contextWrite` trong một `WebFilter`, đọc bằng `deferContextual`. Spring Security dùng `ReactiveSecurityContextHolder`. MDC và tracing dùng Micrometer Context Propagation kết hợp `Hooks.enableAutomaticContextPropagation()` (Boot 3.2+: `spring.reactor.context-propagation=auto`). Xem Phần 11.

**Điểm cộng**: giải thích vì sao Context lan từ subscriber lên nguồn nên phải ghi ở cuối chain.

</details>

**Q15. R2DBC là gì? So với JPA?**
<details><summary>Đáp án</summary>

R2DBC là SPI non-blocking cho database quan hệ; Spring Data R2DBC có repository giống JPA nhưng không phải ORM đầy đủ.

Không có quan hệ (`@OneToMany`...), lazy loading, cascade, persistence context, dirty checking, cache cấp 1. Phù hợp khi đã reactive end-to-end và mô hình dữ liệu đơn giản; domain phức tạp thì JPA hiệu quả hơn. Xem Phần 12.

**Điểm cộng**: nhắc Hibernate Reactive như một lựa chọn khác, và việc migration vẫn cần driver JDBC.

</details>

### Senior

**Q16. Khi nào chọn WebFlux thay MVC? Virtual Threads thay đổi quyết định này thế nào?**
<details><summary>Đáp án</summary>

Chọn WebFlux cho streaming, gateway, hàng chục nghìn kết nối dài, cần backpressure, composition phức tạp, và khi toàn stack có driver non-blocking; còn lại (CRUD, JPA, team imperative) chọn MVC. Virtual threads làm blocking rẻ nên thu hẹp lý do chọn WebFlux.

Với Java 21 và Boot 3.2 (`spring.threads.virtual.enabled=true`), MVC đạt concurrency cao với tải I/O mà code vẫn đơn giản, nên WebFlux chỉ còn lợi thế rõ ở streaming, backpressure và composition. Lưu ý với virtual threads: pinning trong `synchronized` trước Java 24, và nút cổ chai chuyển sang connection pool. Xem Phần 13.

**Điểm cộng**: nhắc chi phí bảo trì, tuyển dụng, debug của reactive, và nhấn mạnh phải đo đạc trước khi chọn.

</details>

**Q17. Một service WebFlux đột nhiên latency tăng vọt dưới tải dù CPU thấp. Điều tra thế nào?**
<details><summary>Đáp án</summary>

Nghi ngờ đầu tiên là có lời gọi blocking trên event loop; tôi lấy thread dump và chạy test với BlockHound.

Trong thread dump, xem các thread `reactor-http-nio-*` có đang BLOCKED/WAITING trong JDBC, socket read, `Thread.sleep`, hay lock không. Kiểm tra thêm: `flatMap` không giới hạn làm cạn connection pool downstream (thread chờ pool), hàng đợi `boundedElastic` đầy, logging đồng bộ, GC. Sửa: thay bằng client non-blocking, bọc blocking bằng `boundedElastic`, giới hạn concurrency, thêm metric cho scheduler (`Schedulers.enableMetrics()` đã deprecated, dùng `Micrometer.timedScheduler` của `reactor-core-micrometer`). Xem Phần 8 và 9.

**Điểm cộng**: lập luận từ triệu chứng: CPU thấp mà chậm nghĩa là đang chờ, và với event loop thì chờ là thảm họa.

</details>

**Q18. Thiết kế endpoint SSE đẩy cập nhật đơn hàng cho hàng nghìn client.**
<details><summary>Đáp án</summary>

Một nguồn sự kiện (Kafka hoặc Redis pub-sub) được biến thành một Flux hot dùng chung, mỗi endpoint lọc theo user, thêm heartbeat, và xử lý client chậm bằng chiến lược backpressure.

Chi tiết: dùng `share()` hoặc `Sinks.many().multicast().directBestEffort()` để client chậm không làm chậm client khác; endpoint `filter` theo user rồi map thành `ServerSentEvent`; `merge` thêm heartbeat bằng `Flux.interval` để giữ kết nối qua proxy; client chậm dùng `onBackpressureLatest` hoặc drop; dọn dẹp khi client ngắt bằng `doOnCancel`. Scale ngang: mỗi instance tự subscribe Kafka/Redis, không bắt buộc sticky session. Giới hạn số kết nối mỗi instance và cấu hình timeout của load balancer. Xem Phần 6.4 và 10.1.

**Điểm cộng**: giải thích vì sao heartbeat cần thiết (proxy đóng kết nối idle).

</details>

**Q19. Gọi 3 service song song, service nào chậm quá 1s thì dùng giá trị mặc định, tổng thời gian tối đa 2s.**
<details><summary>Đáp án</summary>

Mỗi nhánh có `timeout(1s)` kèm `onErrorResume` trả giá trị mặc định, gộp bằng `Mono.zip`, và đặt `timeout(2s)` cho cả khối.

```java
Mono<A> a = clientA.get(id).timeout(Duration.ofSeconds(1)).onErrorResume(e -> Mono.just(A.DEFAULT));
Mono<B> b = clientB.get(id).timeout(Duration.ofSeconds(1)).onErrorResume(e -> Mono.just(B.DEFAULT));
Mono<C> c = clientC.get(id).timeout(Duration.ofSeconds(1)).onErrorResume(e -> Mono.just(C.DEFAULT));

return Mono.zip(a, b, c)
    .map(t -> new Aggregate(t.getT1(), t.getT2(), t.getT3()))
    .timeout(Duration.ofSeconds(2));
```

Lưu ý: nếu một nhánh hoàn tất rỗng thì cả zip rỗng, nên thêm `defaultIfEmpty` cho từng nhánh. Timeout tổng sẽ hủy các nhánh còn đang chạy nhờ cancel lan truyền. Xem Phần 4.3 và 5.

**Điểm cộng**: test bằng `StepVerifier.withVirtualTime` để không phải chờ thật.

</details>

**Q20. Có thể dùng `@Transactional` trong WebFlux không? Hoạt động thế nào?**
<details><summary>Đáp án</summary>

Có, với `ReactiveTransactionManager` (R2DBC, MongoDB reactive) trên method trả `Mono`/`Flux`; transaction gắn vào Reactor Context thay vì ThreadLocal.

Commit khi publisher complete, rollback khi error (theo rollback rules), và cancel cũng dẫn tới rollback (hành vi mặc định từ Spring 5.3). Không dùng được với JPA/JDBC blocking. Muốn quản lý bằng code thì dùng `TransactionalOperator`. Xem Phần 11.3 và 12.2.

**Điểm cộng**: giải thích vì sao `@Transactional` kiểu cũ dựa trên ThreadLocal không thể hoạt động khi pipeline nhảy thread.

</details>

**Q21. Vì sao không nên gọi `subscribe()` thủ công trong code service?**
<details><summary>Đáp án</summary>

Vì pipeline bị tách khỏi chain chính: mất xử lý lỗi, mất Context, không bị hủy khi request hủy, không có backpressure với caller, và khó test.

Lỗi trong pipeline tách rời chỉ được log bởi `onErrorDropped`. Security context và trace id không có. Nếu thực sự cần fire-and-forget, dùng message queue; hoặc nối vào chain bằng `then`/`Mono.when`; hoặc ít nhất `subscribe` với error handler và scheduler rõ ràng. Xem Phần 3.1.

**Điểm cộng**: phân biệt "quên subscribe" (code không chạy) với "tự subscribe" (code chạy mất kiểm soát), hai lỗi đối xứng.

</details>

**Q22. Debug một lỗi reactive mà stack trace không chỉ ra code của bạn.**
<details><summary>Đáp án</summary>

Đặt `checkpoint()` ở các ranh giới quan trọng, bật ReactorDebugAgent, dùng `log()` để xem chuỗi signal, và tái hiện bằng `StepVerifier`.

ReactorDebugAgent (`reactor-tools`) chi phí thấp, dùng được ở production. Ở local có thể bật `Hooks.onOperatorDebug()` để có stack assembly đầy đủ. `log()` giúp phát hiện request hoặc cancel bất thường. Ghi log có correlation id qua context propagation để nối các dòng log của cùng request. Xem Phần 14.2.

**Điểm cộng**: giải thích nguyên nhân gốc: stack trace phản ánh subscription time chứ không phải assembly time.

</details>

**Q23. Migrate service MVC + JPA sang WebFlux — bạn tư vấn thế nào?**
<details><summary>Đáp án</summary>

Trước hết hỏi vấn đề thực sự là gì và đo đạc; thường câu trả lời là không migrate toàn bộ, mà thử virtual threads trước vì rẻ và ít rủi ro.

Tối ưu pool, timeout, cache trước. Nếu thật sự cần WebFlux: phải thay JPA (R2DBC hoặc Hibernate Reactive), chuyển mọi client sang non-blocking, đào tạo team, viết lại test, chuyển ThreadLocal sang Context. Có thể dùng WebClient ngay trong MVC cho phần gọi song song mà không cần đổi toàn bộ stack. Xem Phần 13.

**Điểm cộng**: nêu chi phí ẩn của migration: R2DBC không phải ORM đầy đủ nên domain phức tạp phải viết lại nhiều.

</details>

**Q24. So sánh Reactor với async/await của C#.**
<details><summary>Đáp án</summary>

Cùng mục tiêu non-blocking, nhưng async/await là cú pháp của compiler với `Task` eager, còn Reactor là thư viện operator với publisher lazy, có backpressure và cancel tự lan truyền.

C# compiler sinh state machine nên code nhìn như imperative. Reactor có nhiều operator cho stream. `AsyncLocal` của .NET tự chảy qua `await`, còn Java cần Reactor Context. Virtual threads của Java 21 mang lại trải nghiệm gần async/await (viết blocking, JVM lo phần non-blocking), nhưng bằng runtime chứ không bằng compiler. Xem Góc nhìn từ .NET.

**Điểm cộng**: nêu bài học chung "async all the way": `block()` trong Reactor giống `.Result` trong .NET.

</details>

---

## Bẫy thường gặp & câu hỏi follow-up

1. **Gọi `block()` trong WebFlux.**
   - *Câu trả lời sai*: "Cần kết quả ngay thì gọi block() cho đơn giản."
   - *Vì sao sai*: trên event loop Reactor ném `IllegalStateException`; ở chỗ khác thì làm đứng thread non-blocking.
   - *Trả lời đúng*: "Nối tiếp bằng `flatMap`/`then`, để framework subscribe."

2. **`Mono.just(expensiveCall())`.**
   - *Vì sao sai*: `expensiveCall()` chạy ngay lúc assembly, có thể block event loop, và retry không gọi lại.
   - *Trả lời đúng*: "Dùng `Mono.fromCallable` hoặc `Mono.defer` để lazy."

3. **Tạo Mono rồi không nối vào chain.**
   - *Câu trả lời sai*: "Đã gọi `auditService.log(o)` rồi mà."
   - *Vì sao sai*: Mono không được subscribe thì không chạy.
   - *Trả lời đúng*: "Nối vào chain trả về bằng `then`/`flatMap`."

4. **`flatMap` không giới hạn concurrency.**
   - *Vì sao sai*: có thể bắn tới 256 request đồng thời, quá tải downstream.
   - *Trả lời đúng*: "Đặt concurrency, ví dụ `flatMap(fn, 8)`."

5. **Subscribe nhiều lần vào cold Mono.**
   - *Vì sao sai*: mỗi subscribe là một lần gọi HTTP/DB mới.
   - *Trả lời đúng*: "Dùng `cache()` khi cần dùng lại kết quả."

6. **Dùng ThreadLocal/MDC trực tiếp.**
   - *Vì sao sai*: request nhảy thread, thread phục vụ xen kẽ nhiều request, giá trị sai hoặc mất.
   - *Trả lời đúng*: "Dùng Reactor Context và automatic context propagation."

7. **Dùng JPA trong WebFlux.**
   - *Vì sao sai*: JDBC blocking làm đứng event loop.
   - *Trả lời đúng*: "Dùng R2DBC, hoặc nếu phải dùng JPA thì chọn MVC."

8. **`zip` với một nhánh rỗng.**
   - *Vì sao sai*: cả zip hoàn tất rỗng một cách âm thầm.
   - *Trả lời đúng*: "Thêm `defaultIfEmpty` cho từng nhánh."

9. **`collectList()` trên Flux rất lớn hoặc vô hạn.**
   - *Vì sao sai*: gom hết vào bộ nhớ gây OOM, hoặc không bao giờ kết thúc với Flux vô hạn.
   - *Trả lời đúng*: "Xử lý theo lô bằng `buffer(n)`, hoặc stream trực tiếp."

10. **`exchangeToMono` không tiêu thụ body.**
    - *Vì sao sai*: connection không được trả về pool, rò rỉ connection.
    - *Trả lời đúng*: "Ưu tiên `retrieve()`, hoặc luôn tiêu thụ/giải phóng body."

11. **"WebFlux nhanh hơn MVC trong mọi trường hợp."**
    - *Vì sao sai*: với tác vụ CPU-bound hoặc tải thấp, WebFlux không có lợi, chỉ thêm phức tạp.
    - *Trả lời đúng*: "WebFlux tăng khả năng mở rộng khi tải I/O cao, không làm request nhanh hơn."

**Câu hỏi follow-up hay gặp**:
- "Netty có bao nhiêu thread?" Reactor Netty mặc định dùng `max(số CPU, 4)` worker thread.
- "Client đóng tab giữa chừng thì sao?" Netty phát hiện ngắt kết nối, signal `cancel` lan ngược lên upstream và hủy query/HTTP call đang chạy (nếu driver hỗ trợ); dùng `doOnCancel` để dọn dẹp.
- "Spring MVC có trả `Mono` được không?" Được; MVC chuyển nó thành async servlet request (qua `ReactiveAdapterRegistry`), nhưng phần còn lại vẫn là servlet stack.

---

## Bài tập thực hành

1. **Thứ tự và thread**: viết pipeline `Flux.range(1,10)` với `map` in tên thread; thử `subscribeOn`, `publishOn` ở các vị trí khác nhau và giải thích output.
2. **flatMap vs concatMap**: gọi một endpoint giả có delay ngẫu nhiên (WireMock hoặc `Mono.delay`) cho 20 id; đo thời gian và thứ tự kết quả với `flatMap`, `flatMap(…, 4)`, `concatMap`, `flatMapSequential`.
3. **Cold/hot**: chứng minh subscribe 2 lần vào Mono của WebClient gây 2 request (đếm request ở server giả); sửa bằng `cache()`. Viết `Sinks.many().multicast()` và cho 2 subscriber tham gia ở hai thời điểm khác nhau.
4. **BlockHound**: viết test WebFlux có endpoint vô tình gọi `Thread.sleep`/JDBC; bật BlockHound để phát hiện; sửa bằng `boundedElastic`.
5. **Aggregator**: endpoint gọi song song 3 service với timeout từng nhánh, fallback, và timeout tổng; test bằng `StepVerifier.withVirtualTime`.
6. **So sánh tải**: cùng một endpoint gọi downstream chậm 200ms, triển khai bằng MVC (platform threads), MVC + virtual threads, WebFlux; đo throughput và latency bằng k6 hoặc Gatling với 1000 user đồng thời; ghi nhận kết quả và giải thích.

---

## Tài liệu tham khảo

- Project Reactor Reference Guide: https://projectreactor.io/docs
- Reactive Streams Specification: https://www.reactive-streams.org/
- Spring Framework Reference — Web on Reactive Stack (WebFlux): https://docs.spring.io/spring-framework/reference/
- Spring Data R2DBC: https://docs.spring.io/spring-data/relational/reference/ — R2DBC: https://r2dbc.io/
- BlockHound: https://github.com/reactor/BlockHound
- JEP 444 Virtual Threads: https://openjdk.org/jeps/444 — JEP 491 Synchronize Virtual Threads without Pinning: https://openjdk.org/jeps/491
- Reactor Netty Reference: https://projectreactor.io/docs
- Micrometer Context Propagation: https://docs.micrometer.io/
- Microsoft Docs — Asynchronous programming with async and await: https://learn.microsoft.com/dotnet/csharp/asynchronous-programming/
