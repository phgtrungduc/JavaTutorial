# 11-design-and-architecture — code mẫu chạy được

Module này biến lý thuyết của chương 11 thành code **plain Java 21** (không Spring) đặt trong bối cảnh hệ thống giao dịch chứng khoán, gồm ba nhóm:

- **SOLID**: mỗi nguyên tắc có một bản *vi phạm* và một bản *đã sửa*, chạy cạnh nhau để thấy khác biệt.
- **Design patterns hay bị hỏi**: Strategy, Factory, Builder, Singleton (enum), Adapter, Decorator, Observer, Template Method, Chain of Responsibility (pre-trade check) và State (vòng đời lệnh).
- **Building block của system design**: token bucket rate limiter, LRU cache, consistent hashing có virtual node, bộ sinh ID kiểu Snowflake.

Mỗi class có `main` in ra các dòng `[KẾT QUẢ]`. Khối comment đầu mỗi file ghi rõ: minh họa điều gì, link tới Phần trong file `.md`, kết quả mong đợi và mục **"Thử chọc ngoáy"**. Phần logic có test JUnit 5 + AssertJ (43 test).

## Cách chạy

- **IntelliJ**: File > Open > chọn `pom.xml` ở thư mục gốc repo > Open as Project. Bấm nút Run cạnh `main` hoặc cạnh class/method test.
- **Maven** (chạy từ thư mục gốc repo):
  ```
  mvn -q -f 11-design-and-architecture/examples/pom.xml test
  mvn -q -f 11-design-and-architecture/examples/pom.xml compile exec:java -Dexec.mainClass=com.tutorial.design.patterns.behavioral.PreTradeCheckChainDemo
  ```
- **Source-file mode**: mọi class `main` đều tự chứa (không phụ thuộc class khác trong module), nên chạy thẳng được:
  ```
  java 11-design-and-architecture/examples/src/main/java/com/tutorial/design/systemdesign/ConsistentHashRing.java
  ```
- Tiếng Việt bị lỗi font trong terminal Windows? Chạy `chcp 65001` trước, và với `exec:java` thì đặt `MAVEN_OPTS=-Dstdout.encoding=UTF-8`.

## Danh sách ví dụ

Package gốc: `com.tutorial.design`. Lệnh chạy viết tắt: `exec <Class>` nghĩa là `mvn -q -f 11-design-and-architecture/examples/pom.xml compile exec:java -Dexec.mainClass=com.tutorial.design.<Class>`. File `01` là `01-solid-design-patterns-clean-code.md`, file `02` là `02-system-design.md`.

| File / Class | Minh họa gì | Phần trong file .md | Lệnh chạy |
|---|---|---|---|
| `solid/OpenClosedFeeDemo` | OCP + **Strategy**: tính phí giao dịch bằng `switch` (vi phạm) so với `FeePolicy` + `FeeService(List<FeePolicy>)`. Gói mới chỉ cần thêm class | 01 Phần 1.2, 5.1 | `exec solid.OpenClosedFeeDemo` |
| `solid/LiskovInterfaceSegregationDemo` | LSP + ISP: tài khoản phong tỏa kế thừa `Account` và ném exception khi rút tiền; sửa bằng role interface `Withdrawable` | 01 Phần 1.3, 1.4 | `exec solid.LiskovInterfaceSegregationDemo` |
| `solid/DependencyInversionDemo` | SRP + DIP: `GodOrderService` tự `new` SMS client, so với `PlaceOrderService` phụ thuộc port; test bằng fake/lambda | 01 Phần 1.1, 1.5, 7.2 | `exec solid.DependencyInversionDemo` |
| `patterns/creational/SingletonDemo` | Singleton cổ điển bị phá bằng reflection và serialization; enum singleton thì không | 01 Phần 3.1 | `exec patterns.creational.SingletonDemo` |
| `patterns/creational/OrderFactoryDemo` | Static factory method + simple factory tạo lệnh LO/MP/ATO; `sealed interface` + switch pattern matching | 01 Phần 3.2 | `exec patterns.creational.OrderFactoryDemo` |
| `patterns/creational/OrderBuilderDemo` | Builder cho lệnh bất biến, kiểm tra ràng buộc liên trường (GTD phải có giá và ngày) tại `build()` | 01 Phần 3.3 | `exec patterns.creational.OrderBuilderDemo` |
| `patterns/structural/AdapterDemo` | Bọc thư viện gateway "kiểu FIX" sau interface `ExchangeGateway`, dịch hai chiều | 01 Phần 4.1, 7.2 | `exec patterns.structural.AdapterDemo` |
| `patterns/structural/DecoratorDemo` | Xếp chồng Logging / Timing / Retry quanh việc gửi lệnh; thứ tự bọc quyết định ngữ nghĩa | 01 Phần 4.2, 4.3, 2.4 | `exec patterns.structural.DecoratorDemo` |
| `patterns/behavioral/ObserverDemo` | Sự kiện khớp lệnh tới risk / notification / audit; cô lập lỗi listener, `CopyOnWriteArrayList` | 01 Phần 5.2, 8.6 | `exec patterns.behavioral.ObserverDemo` |
| `patterns/behavioral/TemplateMethodDemo` | `final process()`: validate → reserve → send → hook, cho cổ phiếu và phái sinh | 01 Phần 5.3 | `exec patterns.behavioral.TemplateMethodDemo` |
| `patterns/behavioral/PreTradeCheckChainDemo` | **Chain of Responsibility**: halt → lô → biên độ trần/sàn → sức mua; in trace các bước đã chạy | 01 Phần 5.4 | `exec patterns.behavioral.PreTradeCheckChainDemo` |
| `patterns/behavioral/OrderStateDemo` | **State**: NEW → PARTIALLY_FILLED → FILLED / CANCELED, trạng thái cuối từ chối mọi thao tác | 01 Phần 5.1 (Strategy vs State), 5.6, 8.3 | `exec patterns.behavioral.OrderStateDemo` |
| `systemdesign/TokenBucketRateLimiter` | Token bucket với lazy refill, đồng hồ được tiêm vào để test; `Retry-After` | 02 Phần 7.2, 7.3, 9.2 | `exec systemdesign.TokenBucketRateLimiter` |
| `systemdesign/LruCache` | LRU bằng `LinkedHashMap(accessOrder=true)` + `removeEldestEntry` | 02 Phần 4.1, 4.6 | `exec systemdesign.LruCache` |
| `systemdesign/ConsistentHashRing` | Vòng hash MD5 + 150 virtual node/node; thêm node chỉ di chuyển ~1/N key, so với ~75% của `hash % N` | 02 Phần 6.3, 3.3 | `exec systemdesign.ConsistentHashRing` |
| `systemdesign/SnowflakeIdGenerator` | 41 bit thời gian / 10 bit worker / 12 bit sequence; giải mã ngược; chặn đồng hồ chạy lùi | 02 Phần 6.3, 9.1, 9.5 | `exec systemdesign.SnowflakeIdGenerator` |

Test (`src/test/java`, `mvn test`): `OpenClosedFeeDemoTest`, `LiskovInterfaceSegregationDemoTest`, `OrderBuilderDemoTest`, `CreationalPatternsTest` (enum vs singleton cổ điển khi serialize, factory), `DecoratorDemoTest` (gồm cả adapter), `PreTradeCheckChainDemoTest`, `OrderStateDemoTest` (gồm cả observer, template method), `TokenBucketRateLimiterTest`, `LruCacheTest`, `ConsistentHashRingTest`, `SnowflakeIdGeneratorTest`. Rate limiter và Snowflake được test bằng **đồng hồ giả** nên chạy tức thì và kết quả tất định, không cần `Thread.sleep`.

## Thứ tự gợi ý và một thí nghiệm "chọc ngoáy" nổi bật cho mỗi ví dụ

1. **OpenClosedFeeDemo**: viết thêm một `record ZeroFeePromo() implements FeePolicy` rồi thêm vào list. `FeeService` không phải sửa dòng nào.
2. **LiskovInterfaceSegregationDemo**: cho `PledgedAccount.withdraw` "lặng lẽ không làm gì" thay vì ném lỗi. Vẫn vi phạm LSP, và còn tệ hơn vì không ai biết.
3. **DependencyInversionDemo**: đổi tham số constructor thành class cụ thể `ConsoleSmsAdapter`. Vẫn có DI nhưng đã vi phạm DIP.
4. **SingletonDemo**: thêm `readResolve()` vào singleton cổ điển, đòn serialization hết tác dụng.
5. **OrderFactoryDemo**: thêm một loại lệnh vào `permits`, compiler chỉ ra mọi `switch` chưa xử lý.
6. **OrderBuilderDemo**: bỏ kiểm tra "GTD phải có giá" trong `build()`, lệnh sai lọt vào hệ thống.
7. **AdapterDemo**: viết `SimulatorGateway` cho môi trường dev, `OrderRouter` không đổi.
8. **DecoratorDemo**: đảo thứ tự thành `Retrying(Logging(base))`, log in ra cho từng lần thử.
9. **ObserverDemo**: bỏ try/catch trong `publish`, một listener lỗi chặn mọi listener phía sau.
10. **TemplateMethodDemo**: bỏ `final` ở `process()` và override quên `validate`, lệnh không kiểm tra vẫn được gửi.
11. **PreTradeCheckChainDemo**: quên gọi `chain.proceed()` trong một mắt xích, các kiểm tra sau bị bỏ qua và lệnh vượt sức mua lọt lưới. Đây là bug kinh điển khi viết Filter.
12. **OrderStateDemo**: thêm trạng thái `PENDING_CANCEL` mà không sửa class `Order`.
13. **TokenBucketRateLimiter**: bỏ `Math.min(capacity, ...)`, để lâu không gọi thì token tích vô hạn.
14. **LruCache**: đổi `accessOrder` thành `false`, cache thành FIFO.
15. **ConsistentHashRing**: đặt `VIRTUAL_NODES = 1` để thấy phân bố lệch hẳn.
16. **SnowflakeIdGenerator**: bỏ `synchronized` ở `nextId()`, kiểm tra trùng trong `main` sẽ báo có ID trùng.

## Ghi chú

- Code không dùng Spring để cơ chế lộ rõ. Mỗi file có ghi chú tương ứng trong Spring, ví dụ inject `List<FeePolicy>`, `@Order` cho chuỗi check, `ApplicationEventPublisher`/`@TransactionalEventListener`, Spring AOP như decorator tự sinh, Caffeine thay cho LRU tự viết.
- Các building block system design ở đây chạy trong **một JVM**. Bản phân tán (rate limiter trên Redis + Lua, Redis Cluster hash slot) được mô tả trong `02-system-design.md` Phần 7.3 và 6.3.
- Phần lazy singleton thread-safe (double-checked locking, holder idiom) có demo chạy ở `03-concurrency/examples` (`jmm/DoubleCheckedLockingDemo`).
