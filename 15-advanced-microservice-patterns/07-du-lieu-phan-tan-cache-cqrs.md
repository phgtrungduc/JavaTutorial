# 15.7. Dữ liệu phân tán: read model, cache, sharding và đối soát

> Mức độ ưu tiên: ⭐⭐⭐ (vòng system design và vòng "kể dự án" của Senior gần như chắc chắn chạm tới) — Thời gian ôn đề xuất: 7–8 giờ

## Mục lục

- [Checklist kiến thức cần nắm](#checklist-kiến-thức-cần-nắm)
- [Phần 1: Database per service và bài toán query xuyên service](#phần-1-database-per-service-và-bài-toán-query-xuyên-service)
- [Phần 2: Dựng read model từ event stream và những lỗi làm nó lệch âm thầm](#phần-2-dựng-read-model-từ-event-stream-và-những-lỗi-làm-nó-lệch-âm-thầm)
- [Phần 3: Rebuild read model và read-your-writes](#phần-3-rebuild-read-model-và-read-your-writes)
- [Phần 4: Cache nâng cao — chiến lược ghi và race condition của cache-aside](#phần-4-cache-nâng-cao--chiến-lược-ghi-và-race-condition-của-cache-aside)
- [Phần 5: Stampede, hot key, penetration, avalanche — chống ở mức production](#phần-5-stampede-hot-key-penetration-avalanche--chống-ở-mức-production)
- [Phần 6: Giữ state trong RAM cho hệ thống latency thấp](#phần-6-giữ-state-trong-ram-cho-hệ-thống-latency-thấp)
- [Phần 7: Sharding và partitioning dữ liệu](#phần-7-sharding-và-partitioning-dữ-liệu)
- [Phần 8: Đối soát dữ liệu (reconciliation) và trạng thái kẹt](#phần-8-đối-soát-dữ-liệu-reconciliation-và-trạng-thái-kẹt)
- [Phần 9: Data contracts và schema evolution giữa các service](#phần-9-data-contracts-và-schema-evolution-giữa-các-service)
- [Phần 10: Case study thực tế](#phần-10-case-study-thực-tế)
- [Góc nhìn từ .NET](#góc-nhìn-từ-net)
- [Câu hỏi phỏng vấn thường gặp](#câu-hỏi-phỏng-vấn-thường-gặp)
- [Bẫy thường gặp & câu hỏi follow-up](#bẫy-thường-gặp--câu-hỏi-follow-up)
- [Bài tập thực hành](#bài-tập-thực-hành)
- [Tài liệu tham khảo](#tài-liệu-tham-khảo)

> 📌 **Đọc trước**: file này giả định bạn đã nắm phần cơ bản về eventual consistency, CQRS, Event Sourcing ở [09-microservices/02 Phần 10](../09-microservices/02-messaging-distributed-transaction.md), và phần caching, sharding cơ bản ở [11-design-and-architecture/02 Phần 4 và Phần 6](../11-design-and-architecture/02-system-design.md). Outbox/CDC được đào sâu ở [02-outbox-inbox-cdc-nang-cao.md](02-outbox-inbox-cdc-nang-cao.md), vận hành Kafka ở [03-kafka-nang-cao-van-hanh.md](03-kafka-nang-cao-van-hanh.md). Ở đây chỉ nhắc lại vừa đủ để hiểu, rồi đi thẳng vào các sự cố production.

## Checklist kiến thức cần nắm

Sau khi học xong file này, bạn nên tự kiểm tra xem mình đã làm được những việc sau chưa:

- [ ] Giải thích được vì sao "database per service" làm cho một câu JOIN đơn giản trở thành bài toán kiến trúc, và so sánh được API composition với read model dựng từ event.
- [ ] Viết được một projector (consumer dựng read model) idempotent, xử lý được event đến trễ hoặc trùng bằng version.
- [ ] Kể được ít nhất ba lỗi làm read model lệch âm thầm: error handler nuốt lỗi, re-publish không có key, collection trong Redis tăng không giới hạn; và biết cách phòng từng lỗi.
- [ ] Mô tả được quy trình rebuild read model từ đầu bằng replay topic và blue/green projection (alias swap) mà không làm gián đoạn người đọc.
- [ ] Trình bày được ba cách đảm bảo read-your-writes khi read model trễ.
- [ ] Vẽ được timeline race condition kinh điển của cache-aside và nêu bốn cách giảm: xóa sau commit, delayed double delete, version, invalidation qua CDC; biết lease của Facebook giải quyết race này ra sao.
- [ ] Giải thích và code được single-flight, XFetch (probabilistic early expiration), stale-while-revalidate với Caffeine.
- [ ] Thiết kế được cache hai tầng L1 Caffeine + L2 Redis cho hot key, kèm cách invalidate L1 trên nhiều instance.
- [ ] Biết khi nào nên giữ toàn bộ state trong RAM, cách khởi động lại (snapshot + replay) và rủi ro của write-behind.
- [ ] Chọn được shard key, giải thích được logical shard ánh xạ vào physical shard giúp resharding dễ ra sao, và biết Vitess/Citus làm gì.
- [ ] Viết được DDL partition theo ngày trên PostgreSQL và giải thích vì sao drop partition tốt hơn `DELETE` hàng loạt.
- [ ] Thiết kế được job đối soát (nội bộ và với đối tác), job dọn trạng thái PENDING bị kẹt, và giải thích vì sao eventual consistency bắt buộc phải có "lưới an toàn" này.
- [ ] Kể đúng sự thật ít nhất ba case study: Facebook memcache leases, Instagram sharding, Discord lưu tin nhắn.

---

## Phần 1: Database per service và bài toán query xuyên service

### 1.1. Bài toán: một màn hình cần dữ liệu của ba service

Bạn làm cho một sàn thương mại điện tử đã tách microservices. Theo nguyên tắc **database per service** (mỗi service sở hữu database riêng, service khác không được đọc thẳng vào DB đó), dữ liệu nằm ở ba nơi:

- `order-service` (PostgreSQL): bảng `orders(id, customer_id, status, total, created_at)`.
- `customer-service` (PostgreSQL): bảng `customers(id, name, tier)`.
- `shipping-service` (MySQL): bảng `shipments(order_id, carrier, tracking_no, eta)`.

Đội CSKH (chăm sóc khách hàng) cần màn hình "Tra cứu đơn": lọc đơn theo tên khách, trạng thái giao hàng, sắp xếp theo ngày, phân trang 50 dòng. Khi còn monolith, đây là một câu SQL:

```sql
SELECT o.id, c.name, o.status, s.carrier, s.eta
FROM orders o
JOIN customers c ON c.id = o.customer_id
LEFT JOIN shipments s ON s.order_id = o.id
WHERE c.name ILIKE '%nguyen%' AND s.carrier = 'GHN'
ORDER BY o.created_at DESC
LIMIT 50;
```

Sau khi tách, không còn câu JOIN nào chạy được, vì ba bảng nằm ở ba database khác nhau, thậm chí ba loại DB khác nhau. Đây là cái giá trực tiếp của database per service: bạn được **tự chủ** (mỗi đội đổi schema, deploy, scale độc lập) nhưng mất **truy vấn xuyên dữ liệu**.

### 1.2. Cách làm ngây thơ và vì sao hỏng

**Cách 1: đọc trộm DB của service khác.** Đội CSKH xin một tài khoản read-only vào DB của `customer-service` và `shipping-service`. Chạy được ngay, nhưng bạn vừa tạo ra một "hợp đồng ngầm": ngày `customer-service` đổi tên cột `name` thành `full_name`, màn hình CSKH chết mà không ai được báo trước. Đây là lý do nguyên tắc database per service tồn tại.

**Cách 2: API composition ngây thơ.** Một **API composer** (service hoặc BFF, Backend For Frontend, đứng ra gọi nhiều service rồi ghép kết quả) làm như sau:

```java
// ❌ Ghép dữ liệu trong bộ nhớ — chạy được với 50 đơn, sập với bộ lọc thật
public List<OrderRow> search(String nameLike, String carrier) {
    List<Order> orders = orderClient.findRecent(10_000);              // (1) lấy 10.000 đơn gần nhất
    Map<Long, Customer> customers = customerClient.findByIds(ids(orders)); // (2) gọi batch
    Map<Long, Shipment> shipments = shippingClient.findByOrderIds(ids(orders));
    return orders.stream()
        .filter(o -> customers.get(o.customerId()).name().contains(nameLike)) // (3) lọc trong RAM
        .filter(o -> carrier.equals(shipments.get(o.id()).carrier()))
        .limit(50).map(...).toList();
}
```

Vấn đề nằm ở bước (3): điều kiện lọc thuộc về service khác. Bạn không biết phải lấy bao nhiêu đơn từ `order-service` để sau khi lọc còn đủ 50 dòng. Lấy 10.000 thì chậm và có thể vẫn thiếu; muốn "trang 2" thì càng tệ. Thêm nữa, độ khả dụng của màn hình bằng **tích** độ khả dụng của ba service: mỗi service 99,9% thì màn hình chỉ còn khoảng 99,7%, và latency bằng latency của service chậm nhất.

### 1.3. Giải pháp 1: API composition đúng chỗ

API composition **không xấu**, nó chỉ sai chỗ. Nó rất hợp với màn hình **chi tiết một đối tượng** ("xem đơn #123"): bạn biết chính xác id, gọi song song ba service, mỗi service trả một bản ghi.

```java
// ✅ API composition cho trang chi tiết: gọi song song, có timeout và fallback từng phần
public OrderDetail getDetail(long orderId) {
    var orderF    = CompletableFuture.supplyAsync(() -> orderClient.get(orderId), pool);
    var shipmentF = CompletableFuture.supplyAsync(() -> shippingClient.byOrder(orderId), pool)
                      .completeOnTimeout(Shipment.unknown(), 300, TimeUnit.MILLISECONDS) // shipping chậm: hiển thị "đang cập nhật"
                      .exceptionally(ex -> Shipment.unknown());
    Order order = orderF.join();                                   // đơn là bắt buộc: lỗi thì báo lỗi
    Customer customer = customerClient.get(order.customerId());    // phụ thuộc kết quả order nên gọi sau
    return OrderDetail.of(order, customer, shipmentF.join());
}
```

Điểm đáng chú ý: phần dữ liệu "phụ" (giao hàng) có timeout và giá trị mặc định, nên `shipping-service` chậm không kéo sập cả trang. Đây gọi là **graceful degradation** (xuống cấp nhẹ nhàng).

### 1.4. Giải pháp 2: read model dựng từ event stream (CQRS mức nhẹ)

Cho màn hình **tìm kiếm, lọc, sắp xếp, phân trang** trên dữ liệu của nhiều service, cách bền vững là dựng một **read model** (còn gọi **materialized view**, "bảng xem" đã được tính sẵn): một kho dữ liệu riêng chứa sẵn các dòng đã JOIN, do một service riêng (ví dụ `order-query-service`) cập nhật bằng cách nghe event từ cả ba service.

```
order-service    ──OrderCreated/OrderStatusChanged──▶ ┐
customer-service ──CustomerRenamed─────────────────▶ ├─ Kafka ─▶ order-query-service (projector)
shipping-service ──ShipmentUpdated──────────────────▶ ┘                    │
                                                                           ▼
                                                     Elasticsearch index "order_view"
                                                     { orderId, customerName, status, carrier, eta, createdAt }
                                                                           ▲
CSKH UI ──GET /orders/search?name=nguyen&carrier=GHN──────────────────────┘ (một truy vấn duy nhất)
```

Đọc sơ đồ từng bước:
1. Mỗi service ghi vào DB quan hệ của mình như bình thường, và phát event (đúng cách là qua outbox, xem [02-outbox-inbox-cdc-nang-cao.md](02-outbox-inbox-cdc-nang-cao.md)).
2. `order-query-service` có một **projector**: consumer nghe các topic, mỗi event cập nhật một phần của document `order_view`. Ví dụ `CustomerRenamed` thì cập nhật `customerName` trên mọi đơn của khách đó.
3. UI truy vấn thẳng Elasticsearch: lọc, full-text, sort, phân trang đều nhanh vì dữ liệu đã nằm phẳng trong một chỗ.

Chọn kho cho read model theo kiểu truy vấn: **Elasticsearch/OpenSearch** cho tìm kiếm và lọc tự do; **MongoDB** cho document lồng nhau đọc theo id; **Redis** cho dữ liệu cực nóng đọc theo key (ví dụ "10 đơn gần nhất của user"); hoặc đơn giản là **một bảng PostgreSQL phẳng** nếu truy vấn không quá phức tạp.

Cái giá phải trả: read model **eventually consistent**, nghĩa là nó trễ hơn dữ liệu gốc vài trăm mili giây đến vài giây (hoặc lâu hơn nếu consumer gặp sự cố). Và bạn có thêm một hệ thống phải vận hành. Phần 2 và 3 nói về những gì thực sự hỏng khi chạy read model ở production.

### 1.5. Trade-off và ai đang dùng

| | API composition | Read model từ event |
|---|---|---|
| Hợp với | Trang chi tiết một đối tượng, ít service | Tìm kiếm, lọc, báo cáo, list có phân trang |
| Độ mới dữ liệu | Mới nhất (đọc trực tiếp) | Trễ (eventual consistency) |
| Khả dụng | Phụ thuộc mọi service được gọi | Độc lập: service nguồn sập vẫn đọc được |
| Chi phí | Thấp, không thêm hạ tầng | Thêm kho dữ liệu, projector, quy trình rebuild |

**Ai đang dùng**: mô hình "ghi vào DB nguồn, đồng bộ sang Elasticsearch để tìm kiếm" là chuẩn phổ biến ở các sàn thương mại điện tử và hệ thống backoffice. Bản thân bài viết gốc về CQRS của Martin Fowler và tài liệu "Microservices Patterns" của Chris Richardson đều mô tả đúng hai pattern **API Composition** và **CQRS view** như hai lựa chọn cho query xuyên service.

> **Khi phỏng vấn, trả lời gọn như sau:** *"Database per service làm mất JOIN xuyên service, nên tôi chọn theo kiểu màn hình. Trang chi tiết một đối tượng thì dùng API composition: gọi song song, có timeout và fallback từng phần. Màn hình tìm kiếm, lọc, phân trang trên dữ liệu nhiều service thì dựng read model trong Elasticsearch hoặc Mongo, do một service riêng cập nhật từ event. Cái giá là eventual consistency và chi phí vận hành, nên tôi luôn chuẩn bị cách rebuild và đối soát read model."*

---

## Phần 2: Dựng read model từ event stream và những lỗi làm nó lệch âm thầm

### 2.1. Bài toán: read model "đúng 99,8%" và không ai biết

Read model ở Phần 1 chạy được ba tháng. Rồi một ngày CSKH phản ánh: "khách gọi lên nói đơn đã giao, nhưng màn hình vẫn ghi ĐANG GIAO". Kiểm tra thì thấy khoảng 0,2% đơn trong Elasticsearch có trạng thái khác với DB gốc. Không có alert nào kêu, log không có gì nổi bật. Đây là kiểu lỗi đáng sợ nhất của read model: **lệch âm thầm** (silent drift). Dưới đây là ba nguyên nhân hay gặp nhất, cùng cách phòng.

### 2.2. Lỗi 1: error handler nuốt lỗi, ack cả khi lỗi, không có DLT

Code projector thường được viết thế này:

```java
// ❌ Nuốt exception: offset vẫn được commit, event coi như đã xử lý
@KafkaListener(topics = "shipment-events", groupId = "order-view")
public void on(ShipmentUpdated e) {
    try {
        orderViewRepo.updateShipment(e.orderId(), e.carrier(), e.status());
    } catch (Exception ex) {
        log.error("update view failed", ex);   // log một dòng rồi đi tiếp
    }
}
```

Chuyện gì xảy ra khi Elasticsearch bị quá tải và trả lỗi 429 trong 30 giây? Mọi event trong 30 giây đó bị log rồi bỏ qua. Vì method kết thúc bình thường, Spring Kafka coi là thành công và commit offset. Event đó **không bao giờ được xử lý lại**.

Có một biến thể khó thấy hơn: bạn không nuốt lỗi, nhưng dùng `DefaultErrorHandler` mặc định của Spring Kafka. Theo tài liệu Spring Kafka, error handler mặc định thử lại một số lần (mặc định 10 lần giao, không chờ giữa các lần), sau đó **log lỗi và bỏ qua bản ghi** rồi đi tiếp. Nghĩa là mặc định vẫn là "mất event sau khi hết retry", chỉ chậm hơn một chút. Lần thử lại liên tiếp không có backoff cũng thường vô ích với lỗi kiểu quá tải.

**Cách đúng** có ba thành phần:
1. Không bắt exception trong listener (hoặc bắt rồi ném lại), để error handler thấy lỗi.
2. Retry có **backoff** (chờ tăng dần) cho lỗi tạm thời.
3. Hết retry thì đẩy bản ghi vào **DLT** (Dead Letter Topic, "topic thư chết": nơi chứa message xử lý thất bại để người hoặc job xử lý sau), và có **alert** trên số message vào DLT.

```java
@Configuration
class ProjectionErrorConfig {

    @Bean
    DefaultErrorHandler projectionErrorHandler(KafkaTemplate<Object, Object> template) {
        // Hết retry: publish bản ghi lỗi sang "<topic>-dlt" cùng partition, kèm header chứa exception
        var recoverer = new DeadLetterPublishingRecoverer(template,
                (rec, ex) -> new TopicPartition(rec.topic() + "-dlt", rec.partition()));

        // Thử 1s, 2s, 4s, 8s... tối đa ~1 phút rồi mới đẩy sang DLT
        var backOff = new ExponentialBackOffWithMaxRetries(6);
        backOff.setInitialInterval(1_000);
        backOff.setMultiplier(2.0);
        backOff.setMaxInterval(30_000);

        var handler = new DefaultErrorHandler(recoverer, backOff);
        // Lỗi dữ liệu (event hỏng) thì retry cũng vô ích: đi thẳng vào DLT
        handler.addNotRetryableExceptions(IllegalArgumentException.class,
                                          DeserializationException.class);
        return handler;   // Spring Boot tự gắn bean CommonErrorHandler này vào container factory
    }
}
```

Một điểm tinh tế: khi đẩy event sang DLT rồi đi tiếp, các event **sau** của cùng đơn hàng vẫn được áp dụng. Nếu event bị đẩy vào DLT là `ShipmentDelivered`, read model sẽ kẹt ở trạng thái cũ cho tới khi ai đó replay DLT. Vì vậy DLT không phải là "nơi để quên": cần dashboard, alert, và một công cụ replay. Với read model, cách an toàn hơn nữa là event mang **trạng thái đầy đủ** (xem 2.5) để event kế tiếp tự "chữa" event bị mất.

Retry non-blocking với `@RetryableTopic` và chi tiết DLT được trình bày ở [09-microservices/02 Phần 5.4–5.5](../09-microservices/02-messaging-distributed-transaction.md).

### 2.3. Lỗi 2: re-publish không có key làm mất thứ tự

Một pattern hay gặp: service A nghe event gốc, làm giàu thêm dữ liệu (enrich), rồi **publish lại** sang một topic mới cho read model.

```java
// ❌ Không có key: Kafka chọn partition theo sticky partitioner, hai event của cùng đơn có thể vào hai partition khác nhau
kafkaTemplate.send("order-enriched", enriched);

// ✅ Có key = orderId: mọi event của cùng đơn vào cùng partition, giữ đúng thứ tự
kafkaTemplate.send("order-enriched", String.valueOf(enriched.orderId()), enriched);
```

Kafka chỉ đảm bảo thứ tự **trong một partition**. Khi gửi không có key, các event của cùng một đơn bị rải ra nhiều partition, được nhiều consumer xử lý song song, và thứ tự áp dụng là ngẫu nhiên:

```
Thời gian →
Producer:   [PAID v2] ──▶ partition 0         [SHIPPED v3] ──▶ partition 2
Consumer P0 (đang chậm vì GC pause): ................ áp dụng PAID v2
Consumer P2:                                   áp dụng SHIPPED v3
Kết quả read model: PAID   ← sai, đơn thật đã SHIPPED
```

Khóa partition (key) đúng là điều kiện cần. Điều kiện đủ là projector phải **tự bảo vệ** bằng version, phòng khi thứ tự vẫn bị đảo vì lý do khác (replay DLT, hai topic nguồn khác nhau). Ý tưởng: mỗi event mang `version` tăng dần theo từng aggregate (tương đương `@Version` của bản ghi gốc); projector chỉ ghi nếu version mới lớn hơn version đang lưu.

```java
// Projector idempotent với MongoDB: chỉ cập nhật nếu event mới hơn bản đang có
public void apply(OrderStatusChanged e) {
    Query q = Query.query(Criteria.where("_id").is(e.orderId())
                                  .and("version").lt(e.version()));   // điều kiện "cũ hơn event"
    Update u = new Update().set("status", e.status())
                           .set("version", e.version())
                           .set("updatedAt", e.occurredAt());
    try {
        mongo.upsert(q, u, OrderView.class);
        // Không có document → upsert tạo mới. Có document cũ hơn → cập nhật.
    } catch (DuplicateKeyException ignore) {
        // Có document với version >= e.version: upsert cố tạo document mới trùng _id → lỗi duplicate.
        // Nghĩa là event này cũ hoặc trùng: bỏ qua là đúng.
    }
}
```

Cách viết này giải quyết cùng lúc hai việc: event **trùng** (at-least-once nên chắc chắn có trùng) và event **đến muộn**. Đây là cùng tư tưởng với idempotent consumer ở [09-microservices/02 Phần 6](../09-microservices/02-messaging-distributed-transaction.md), nhưng thay vì bảng `processed_messages`, ta dùng version ngay trên dữ liệu.

### 2.4. Lỗi 3: list hoặc collection trong Redis tăng không giới hạn

Màn hình "hoạt động gần đây của tôi" được dựng trong Redis bằng một list cho mỗi user:

```java
// ❌ Mỗi event đẩy thêm một phần tử, không bao giờ cắt
redis.opsForList().leftPush("activity:" + userId, json(e));
```

Sáu tháng sau, một tài khoản bot có 4 triệu phần tử trong list. Mỗi lần mở trang, code gọi `LRANGE activity:bot 0 -1` (lấy toàn bộ) để rồi chỉ hiển thị 20 dòng. Vì Redis thực thi lệnh trên một thread, lệnh O(N) này chặn mọi client khác vài trăm mili giây, cả cụm Redis chậm theo. Đây gọi là **big key**. Ngoài ra, bộ nhớ Redis tăng đều cho tới khi chạm `maxmemory` và policy eviction bắt đầu xóa những key quan trọng khác.

```java
// ✅ Giới hạn kích thước ngay khi ghi, đặt TTL, và chỉ đọc đúng số phần tử cần
redis.executePipelined((RedisCallback<Object>) conn -> {
    byte[] key = ("activity:" + userId).getBytes(StandardCharsets.UTF_8);
    conn.listCommands().lPush(key, json(e));
    conn.listCommands().lTrim(key, 0, 99);              // chỉ giữ 100 phần tử mới nhất
    conn.keyCommands().expire(key, 30 * 24 * 3600);     // user không hoạt động 30 ngày thì key tự mất
    return null;
});
List<String> latest = redis.opsForList().range("activity:" + userId, 0, 19); // chỉ lấy 20 phần tử
```

Quy tắc chung cho mọi read model trong Redis: **mọi collection phải có giới hạn kích thước và mọi key phải có TTL**, trừ khi bạn có lý do rõ ràng. Dùng `redis-cli --bigkeys` hoặc `MEMORY USAGE` định kỳ để phát hiện big key. Với sorted set (leaderboard) dùng `ZREMRANGEBYRANK` để cắt.

### 2.5. Event mang trạng thái đầy đủ: thuốc chữa nhiều bệnh

Có hai kiểu event:
- **Event dạng delta** (chỉ chứa thay đổi): `ShipmentStatusChanged{orderId, from: IN_TRANSIT, to: DELIVERED}`. Mất một event là read model sai vĩnh viễn.
- **Event-carried state transfer** (event chứa toàn bộ trạng thái hiện tại của đối tượng): `ShipmentSnapshot{orderId, status: DELIVERED, carrier, eta, version: 7}`. Mất event v6 cũng không sao, vì v7 chứa đủ mọi thứ; projector chỉ cần "ghi đè nếu version lớn hơn".

Với read model, kiểu thứ hai bền hơn nhiều, và nó còn cho phép dùng **compacted topic** để rebuild (Phần 3). Đổi lại, event to hơn, và bạn phải cẩn thận không đưa dữ liệu nhạy cảm vào event chỉ vì "tiện thì gửi luôn cả object".

### 2.6. Phát hiện lệch: đừng chờ CSKH báo

Ba công cụ nên có cho mọi read model quan trọng:
1. **Metric consumer lag** (độ trễ của consumer so với đầu topic) và **thời gian từ lúc event phát sinh tới lúc vào read model** (end-to-end freshness). Alert khi vượt ngưỡng.
2. **Metric số message vào DLT**, alert ngay khi lớn hơn 0 với read model quan trọng.
3. **Job đối soát mẫu** (sampling reconciliation): mỗi giờ lấy ngẫu nhiên 1.000 id, so trạng thái trong read model với API của service gốc, ghi metric tỷ lệ lệch. Chi tiết ở Phần 8.

> **Khi phỏng vấn, trả lời gọn như sau:** *"Read model hay lệch âm thầm vì ba lý do: listener nuốt exception hoặc error handler mặc định bỏ qua bản ghi sau khi hết retry nên offset vẫn được commit; re-publish không có key nên event cùng aggregate rải nhiều partition và mất thứ tự; và collection trong Redis không giới hạn thành big key. Tôi phòng bằng retry có backoff rồi DLT kèm alert, luôn gửi với key là aggregate id, projector idempotent theo version, event mang trạng thái đầy đủ, và mọi key Redis có giới hạn kích thước cùng TTL. Cuối cùng có job đối soát mẫu để đo tỷ lệ lệch thay vì chờ người dùng báo."*

---

## Phần 3: Rebuild read model và read-your-writes

### 3.1. Bài toán: phải dựng lại read model từ đầu

Có ba tình huống bắt buộc rebuild:
- Phát hiện bug trong projector đã chạy ba tuần, dữ liệu read model sai hàng loạt.
- Thêm trường mới vào màn hình (ví dụ `paymentMethod`), cần điền cho cả đơn cũ.
- Đổi kho: chuyển từ MongoDB sang Elasticsearch.

Cách ngây thơ: xóa index, reset offset của consumer group về đầu, cho chạy lại. Trong lúc chạy lại (có thể vài giờ với hàng trăm triệu event), màn hình CSKH trống hoặc thiếu dữ liệu. Và nếu topic chỉ giữ dữ liệu 7 ngày (retention mặc định của Kafka là 7 ngày), bạn **không còn** event cũ để replay.

### 3.2. Điều kiện tiên quyết: còn nguồn để replay

Trước khi nói đến kỹ thuật, phải trả lời: "dữ liệu gốc để dựng lại nằm ở đâu?". Có ba lựa chọn:
1. **Topic giữ vĩnh viễn** (`retention.ms=-1`): đơn giản nhưng tốn đĩa, và với dữ liệu cá nhân thì vướng quy định xóa dữ liệu.
2. **Compacted topic** (`cleanup.policy=compact`): Kafka chỉ giữ **bản ghi mới nhất cho mỗi key**, xóa các bản cũ hơn trong nền. Nếu event là event-carried state transfer (Phần 2.5), compacted topic chính là "bảng trạng thái hiện tại" của mọi đơn, và replay nó là đủ để dựng read model. Gửi một bản ghi có value `null` (gọi là **tombstone**) để xóa hẳn một key.
3. **Snapshot từ DB nguồn**: export toàn bộ bảng gốc (hoặc dùng chế độ snapshot ban đầu của Debezium, xem [02-outbox-inbox-cdc-nang-cao.md](02-outbox-inbox-cdc-nang-cao.md)), rồi nối tiếp bằng event từ thời điểm snapshot.

### 3.3. Blue/green projection: dựng bản mới song song, chuyển một phát

Ý tưởng giống blue/green deployment: bản cũ (blue) vẫn phục vụ người đọc, bản mới (green) được dựng song song, khi bản mới bắt kịp thì chuyển người đọc sang trong một thao tác nguyên tử.

```
                     ┌─ consumer group "order-view-v1" ──▶ index order_view_v1  ◀── alias "order_view" (người đọc)
topic (compacted) ───┤
                     └─ consumer group "order-view-v2" ──▶ index order_view_v2      (đang dựng, chưa ai đọc)
                        auto.offset.reset=earliest, đọc từ đầu

Khi lag của v2 ≈ 0:   alias "order_view": bỏ v1, thêm v2  (một request _aliases, nguyên tử)
Sau vài ngày ổn định: dừng group v1, xóa index v1
```

Các bước chi tiết:
1. Triển khai projector phiên bản mới với **consumer group mới** (`order-view-v2`) và `auto.offset.reset=earliest`. Group mới chưa có offset đã commit nên sẽ đọc từ đầu topic. Group cũ không bị ảnh hưởng.
2. Projector v2 ghi vào **index mới** `order_view_v2`. Trong lúc replay, nên tắt refresh và replica của index để ghi nhanh, xong bật lại.
3. Theo dõi lag của group v2. Khi lag gần 0, v2 đã bắt kịp hiện tại.
4. Đổi **alias** (tên ảo trỏ tới index thật) `order_view` từ v1 sang v2 bằng một request `POST _aliases` chứa cả `remove` và `add`. Elasticsearch thực hiện hai hành động này nguyên tử, người đọc không thấy khoảng trống.
5. Giữ v1 vài ngày để rollback bằng cách đổi alias ngược lại.

Với PostgreSQL làm read model, cách tương tự là dựng bảng `order_view_v2` rồi đổi tên bảng hoặc đổi view `CREATE OR REPLACE VIEW order_view AS SELECT * FROM order_view_v2` trong một transaction. Với Redis, dùng prefix key có version (`v2:order:123`) và đổi cấu hình prefix mà service đọc.

### 3.4. Read-your-writes: người vừa ghi phải thấy thứ mình vừa ghi

**Bài toán**: khách đổi địa chỉ giao hàng, bấm Lưu, trang chuyển về "Chi tiết đơn" đọc từ read model. Read model trễ 800 ms, nên khách thấy địa chỉ cũ, nghĩ là lưu lỗi, bấm sửa lại lần nữa, rồi gọi tổng đài. Người khác thấy dữ liệu trễ một giây thì không sao; **chính người vừa ghi** thấy dữ liệu cũ thì là lỗi trải nghiệm. Đảm bảo này gọi là **read-your-writes consistency**.

Ba cách, từ đơn giản tới chặt chẽ:

**Cách 1: trả dữ liệu từ write side cho chính người vừa ghi.** Response của lệnh ghi trả luôn object sau khi cập nhật. UI hiển thị object đó, không đọc lại read model ngay. Hoặc: trong một khoảng ngắn (ví dụ 5 giây) sau khi user ghi, các request đọc của user đó được định tuyến về write side (đánh dấu bằng cookie hoặc key trong Redis `recent-write:{userId}` có TTL 5 giây).

**Cách 2: UI optimistic.** UI cập nhật màn hình ngay theo dữ liệu người dùng vừa nhập (coi như đã thành công), rồi đồng bộ lại khi có phản hồi. Đây là cách các ứng dụng chat, mạng xã hội làm khi bạn gửi tin nhắn: tin hiện ngay với biểu tượng "đang gửi".

**Cách 3: version token.** Lệnh ghi trả về version mới của đối tượng. Client gửi kèm version đó khi đọc. Read side so version trong read model với version tối thiểu client yêu cầu; nếu read model chưa tới, nó hoặc chờ ngắn, hoặc fallback sang write side.

```java
@GetMapping("/orders/{id}")
public OrderView get(@PathVariable long id,
                     @RequestHeader(value = "X-Min-Version", required = false) Long minVersion) {
    OrderView view = viewRepo.findById(id).orElse(null);
    if (minVersion == null || (view != null && view.version() >= minVersion)) {
        return view;                                   // read model đã đủ mới
    }
    // Read model chưa bắt kịp lần ghi của chính client này: chờ tối đa 3 lần x 100 ms
    for (int i = 0; i < 3; i++) {
        sleepQuietly(100);
        view = viewRepo.findById(id).orElse(null);
        if (view != null && view.version() >= minVersion) return view;
    }
    return OrderView.from(orderClient.get(id));        // fallback: đọc thẳng write side
}
```

Cách 3 có một ưu điểm lớn: chỉ những request **thật sự cần** dữ liệu mới mới chịu chi phí, còn hàng nghìn request đọc khác vẫn đi read model bình thường. Đây cũng là tư tưởng của "causal consistency token" trong một số database phân tán.

**Trade-off**: cách 1 và 3 dồn thêm tải về write side, nên cần giới hạn (chỉ cho chính người ghi, chỉ trong cửa sổ ngắn). Cách 2 cần xử lý trường hợp ghi thất bại thì phải "hoàn tác" UI.

> **Khi phỏng vấn, trả lời gọn như sau:** *"Rebuild read model cần hai thứ: một nguồn để replay, thường là compacted topic chứa trạng thái đầy đủ hoặc snapshot từ DB, và quy trình blue/green: consumer group mới đọc từ đầu, ghi vào index mới, khi bắt kịp thì đổi alias nguyên tử, giữ bản cũ để rollback. Còn read-your-writes thì tôi chỉ đảm bảo cho chính người vừa ghi: trả dữ liệu từ write side trong response, UI optimistic, hoặc version token để read side biết khi nào phải chờ hay fallback về write side."*

---

## Phần 4: Cache nâng cao — chiến lược ghi và race condition của cache-aside

Phần cơ bản về bốn chiến lược cache và Spring Cache đã có ở [11-design-and-architecture/02 Phần 4](../11-design-and-architecture/02-system-design.md). Phần này đi sâu vào những gì phỏng vấn Senior hay đào: chiến lược nào mất dữ liệu khi nào, và race condition chính xác xảy ra ra sao.

### 4.1. Nhắc nhanh bốn chiến lược, nhìn từ góc độ "ai chịu trách nhiệm"

Hãy hình dung cache là **cuốn sổ tay** đặt trên bàn, còn database là **tủ hồ sơ** ở phòng bên.

- **Cache-aside**: bạn (ứng dụng) tự xem sổ tay; không có thì tự sang tủ hồ sơ lấy, chép vào sổ tay. Khi sửa hồ sơ, bạn sửa tủ rồi gạch trang tương ứng trong sổ. Ứng dụng nắm toàn quyền, cache "đứng bên cạnh".
- **Read-through**: bạn chỉ hỏi người thư ký giữ sổ tay; thư ký tự sang tủ lấy nếu sổ chưa có. Ví dụ: Caffeine `LoadingCache`, hoặc `@Cacheable` nhìn từ phía người gọi.
- **Write-through**: khi sửa, bạn đưa cho thư ký; thư ký ghi vào sổ **và** tủ rồi mới báo xong. Sổ luôn đúng, nhưng mỗi lần ghi chậm hơn.
- **Write-behind** (write-back): thư ký ghi vào sổ, báo "xong" ngay, cuối ngày mới mang cả xấp sang tủ. Ghi cực nhanh, gom được nhiều lần ghi thành một. Nhưng nếu thư ký ngất (process chết, node Redis mất điện) trước cuối ngày, **mọi thay đổi chưa mang sang đều mất**, dù client đã nhận "thành công".

Câu hỏi phỏng vấn hay gặp: "write-behind có dùng được cho số dư ví không?". Câu trả lời: **không**, nếu cache là nơi duy nhất giữ thay đổi chưa flush. Chỉ dùng write-behind khi mất vài giây dữ liệu là chấp nhận được (bộ đếm lượt xem, "last seen"), hoặc khi có một **journal bền** (log ghi xuống đĩa hoặc Kafka) được ghi đồng bộ trước khi báo thành công, lúc đó DB chỉ là bản sao được cập nhật trễ (Phần 6 nói kỹ).

### 4.2. Bài toán: race condition kinh điển của cache-aside

Trang chi tiết sản phẩm đọc giá qua cache-aside, TTL 1 giờ. Luồng ghi là "cập nhật DB rồi xóa cache". Admin đổi giá từ 100 sang 80 cho đợt khuyến mãi. Mười phút sau, một số khách vẫn thấy giá 100 và hệ thống tính tiền theo giá từ cache. Không có bug rõ ràng nào trong code. Chuyện gì đã xảy ra?

```
Thời gian →   (giá ban đầu = 100, cache đang trống vì vừa hết TTL)

Reader R:  miss cache ── SELECT price → 100 ──────────(GC pause 200 ms)──────────── SET cache=100 ✗
Writer W:                              UPDATE price=80 ─ COMMIT ─ DEL cache
                                                                    ▲
                                              xóa một cache đang trống, không có tác dụng gì

Kết quả: DB = 80, cache = 100, sai tới khi hết TTL 1 giờ.
```

Đọc timeline từng bước:
1. R miss cache, đọc DB được giá 100.
2. Trước khi R kịp ghi vào cache, nó bị chậm lại (GC pause, network chậm, thread bị lập lịch sau).
3. Trong lúc đó, W cập nhật DB thành 80, commit, rồi xóa cache. Nhưng cache lúc này đang **trống**, nên lệnh xóa không có tác dụng.
4. R tỉnh dậy, ghi giá trị **cũ** 100 vào cache. Giá trị sai này sống tới hết TTL.

Điều kiện để xảy ra: một lần đọc DB **bắt đầu trước** lần ghi, nhưng lần **set cache** của nó lại **kết thúc sau** lần xóa cache. Cửa sổ hẹp, nhưng với hàng nghìn request mỗi giây vào một key nóng, "hẹp" vẫn xảy ra hằng ngày. Đây đúng là vấn đề **stale set** mà Facebook mô tả trong bài báo memcache (Phần 10).

Có một biến thể do chính code gây ra, phổ biến hơn nhiều: **xóa cache trước khi commit**.

```
Writer W:  BEGIN ─ UPDATE price=80 ─ DEL cache ─────────────── COMMIT
Reader R:                                 miss ─ SELECT → 100 (chưa commit nên vẫn đọc bản cũ) ─ SET cache=100 ✗
```

Đây là chuyện xảy ra khi đặt `@CacheEvict` cùng `@Transactional` trên một method mà advice cache chạy bên trong transaction, hoặc khi gọi `redis.delete()` ở giữa method `@Transactional`. Cửa sổ ở đây rộng bằng **toàn bộ phần còn lại của transaction**, rộng hơn nhiều so với kịch bản đầu.

### 4.3. Giải pháp 1: xóa cache sau khi commit

Bước tối thiểu bắt buộc: chỉ xóa cache **sau khi** transaction đã commit thành công. Trong Spring, cách sạch nhất là phát một event trong transaction và nghe nó ở pha `AFTER_COMMIT`:

```java
@Service
class ProductService {
    private final ProductRepository repo;
    private final ApplicationEventPublisher events;

    @Transactional
    public void changePrice(long id, BigDecimal price) {
        Product p = repo.findById(id).orElseThrow();
        p.setPrice(price);
        events.publishEvent(new ProductChanged(id));   // chưa xử lý ngay, chờ transaction commit
    }
}

@Component
class ProductCacheInvalidator {
    private final StringRedisTemplate redis;

    // Chỉ chạy nếu transaction commit thành công; rollback thì không xóa (cũng không cần)
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void on(ProductChanged e) {
        redis.delete("product:" + e.id());
    }
}
```

Lưu ý: listener `AFTER_COMMIT` chạy khi transaction đã kết thúc. Nếu lệnh xóa Redis thất bại (Redis tạm mất kết nối), cache sẽ giữ giá trị cũ tới hết TTL. Vì vậy vẫn cần TTL làm lưới an toàn cuối cùng, và với dữ liệu quan trọng thì dùng invalidation qua CDC (4.6) để có retry tự động.

Cách này chặn được biến thể "xóa trước commit", nhưng **không** chặn được kịch bản stale set ở 4.2.

### 4.4. Giải pháp 2: delayed double delete

Ý tưởng: xóa cache sau commit, rồi **xóa thêm một lần nữa sau một khoảng trễ** đủ lớn để mọi reader "chậm" đã ghi xong giá trị cũ của chúng. Lần xóa thứ hai dọn sạch giá trị cũ đó.

```
Writer W:  UPDATE ─ COMMIT ─ DEL cache ────────── (chờ 500 ms) ────────── DEL cache lần 2 ✓
Reader R:     SELECT → 100 ───(chậm)─── SET cache=100 ✗
                                                                          ▲ bị dọn ở đây
```

```java
@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
public void on(ProductChanged e) {
    String key = "product:" + e.id();
    redis.delete(key);
    // Lần xóa thứ hai sau 500 ms, chạy trên scheduler riêng để không chặn thread request
    scheduler.schedule(() -> redis.delete(key), Instant.now().plusMillis(500));
}
```

**Giới hạn**: khoảng trễ là con số đoán. Reader bị GC pause 2 giây thì vẫn lọt. Lần xóa thứ hai nằm trong RAM của scheduler, process chết thì mất. Trong khoảng trễ đó người dùng vẫn có thể đọc giá trị cũ. Vì vậy delayed double delete là cách **giảm xác suất**, không phải đảm bảo.

### 4.5. Giải pháp 3: version — chỉ ghi vào cache nếu mới hơn

Cách chặt chẽ hơn: mỗi bản ghi có cột `version` (chính là `@Version` của JPA). Giá trị trong cache lưu kèm version. Lệnh set chỉ thành công nếu version mới **lớn hơn** version đang có trong cache. Vì kiểm tra và ghi phải nguyên tử, ta dùng một script Lua (Redis chạy cả script như một lệnh duy nhất, không xen lệnh khác vào giữa).

```java
// KEYS[1] = key cache; ARGV[1] = version mới; ARGV[2] = giá trị JSON; ARGV[3] = TTL giây
private static final RedisScript<Long> SET_IF_NEWER = RedisScript.of("""
    local cur = redis.call('HGET', KEYS[1], 'v')
    if cur and tonumber(cur) >= tonumber(ARGV[1]) then
        return 0                                   -- cache đang có bản mới hơn hoặc bằng: bỏ qua
    end
    redis.call('HSET', KEYS[1], 'v', ARGV[1], 'd', ARGV[2])
    redis.call('EXPIRE', KEYS[1], ARGV[3])
    return 1
    """, Long.class);

public void putIfNewer(Product p) {
    redis.execute(SET_IF_NEWER, List.of("product:" + p.getId()),
                  String.valueOf(p.getVersion()), toJson(p), "3600");
}
```

Nhưng lưu ý: version chỉ giúp khi luồng ghi **cập nhật** cache (đẩy bản mới với version mới vào cache) thay vì xóa. Nếu ghi xong lại xóa cache thì cache trống, reader chậm vẫn set được bản cũ (vì không còn gì để so). Do đó pattern kết hợp thường là: ghi DB, sau commit **put bản mới kèm version** vào cache bằng script trên; reader chậm mang version cũ sẽ bị script từ chối. Đây chính là cách tránh được vấn đề "hai writer cập nhật cache ngược thứ tự" vốn là lý do người ta khuyên "xóa thay vì cập nhật".

### 4.6. Giải pháp 4: invalidation qua CDC

Thay vì để code ứng dụng tự xóa cache (dễ quên, dễ có đường ghi nào đó bỏ sót như script SQL tay, job batch), ta cho **CDC** (Change Data Capture: đọc log thay đổi của DB, ví dụ WAL của PostgreSQL, binlog của MySQL, bằng Debezium) phát hiện mọi thay đổi đã commit và xóa cache tương ứng.

```
App ──UPDATE──▶ PostgreSQL ──WAL──▶ Debezium ──▶ topic "db.public.product" ──▶ cache-invalidator ──DEL──▶ Redis
```

Ưu điểm:
- **Chỉ thấy dữ liệu đã commit**, nên không bao giờ xóa trước commit.
- **Không bỏ sót đường ghi**: kể cả một DBA chạy `UPDATE` tay cũng kích hoạt invalidation.
- **Có retry**: invalidator là Kafka consumer, lỗi thì retry/DLT như Phần 2.
- Lần xóa đến trễ hơn commit một chút (vài chục đến vài trăm mili giây), nên tự nhiên đóng vai trò "lần xóa thứ hai" của delayed double delete.

Đây chính là cách Facebook làm ở quy mô lớn: bài báo memcache mô tả daemon **mcsqueal** đọc commit log của MySQL và phát lệnh xóa tới các cụm memcache. Chi tiết vận hành Debezium ở [02-outbox-inbox-cdc-nang-cao.md](02-outbox-inbox-cdc-nang-cao.md).

### 4.7. Trade-off, ai đang dùng, và bảng tóm tắt

| Cách | Chặn được | Không chặn được | Chi phí |
|---|---|---|---|
| Xóa sau commit | Xóa trước commit | Stale set của reader chậm | Rất thấp |
| Delayed double delete | Phần lớn stale set | Reader chậm hơn khoảng trễ; process chết giữa chừng | Thấp |
| Version (set-if-newer) | Stale set, ghi ngược thứ tự | Cần version trên mọi bản ghi | Trung bình |
| CDC invalidation | Bỏ sót đường ghi, xóa trước commit | Vẫn cần kết hợp TTL/version cho stale set | Cao (Debezium, Kafka) |
| Lease (kiểu Facebook) | Stale set và stampede | Cần cache server hỗ trợ hoặc tự hiện thực | Cao |

Quy tắc thực dụng: **luôn có TTL** làm lưới an toàn cuối cùng; **luôn xóa sau commit**; với dữ liệu ảnh hưởng tiền (giá, khuyến mãi) thì **đừng tính tiền theo cache**, chỉ hiển thị từ cache rồi đọc lại DB ở bước thanh toán.

> **Khi phỏng vấn, trả lời gọn như sau:** *"Cache-aside có race kinh điển: một reader đọc DB bản cũ, writer cập nhật DB và xóa cache, rồi reader mới ghi bản cũ vào cache, sai tới hết TTL. Biến thể hay gặp hơn là xóa cache trước khi transaction commit. Tôi luôn xóa sau commit bằng `@TransactionalEventListener(AFTER_COMMIT)`, giảm stale set bằng delayed double delete hoặc chặn hẳn bằng set-if-newer theo version qua Lua, và với hệ thống lớn thì invalidation qua CDC để không bỏ sót đường ghi. TTL luôn là lưới an toàn cuối, và dữ liệu tính tiền thì đọc lại từ DB."*

---

## Phần 5: Stampede, hot key, penetration, avalanche — chống ở mức production

Định nghĩa ba sự cố stampede, penetration, avalanche và cách chống bằng lock phân tán đã có ở [11-design-and-architecture/02 Phần 4.5](../11-design-and-architecture/02-system-design.md). Phần này đi vào các kỹ thuật mà lock phân tán không giải quyết tốt, cùng code chạy được.

### 5.1. Bài toán: flash sale 12h trưa

Sàn chạy flash sale lúc 12:00. Trang sản phẩm khuyến mãi nhận 40.000 request/giây trên 20 instance. Dữ liệu sản phẩm được cache trong Redis với TTL 60 giây, truy vấn DB để dựng lại mất 150 ms (join giá, tồn kho, khuyến mãi). Ba chuyện xảy ra:
1. Lúc 12:01:00 key hết hạn. Trong 150 ms dựng lại, khoảng 6.000 request cùng miss và cùng chạy truy vấn 150 ms vào DB. DB quá tải, truy vấn chậm thành 3 giây, càng nhiều request miss hơn: vòng xoáy chết (**stampede**).
2. Ngay cả khi không hết hạn, 40.000 request/giây vào **một key** đều dồn vào **một node** Redis Cluster (vì key được map vào đúng một hash slot). Node đó chạm giới hạn CPU và băng thông mạng trong khi các node khác rảnh (**hot key**).
3. Một bot quét `GET /products/{id}` với id ngẫu nhiên không tồn tại (**penetration**).

### 5.2. Single-flight (request coalescing) trong một JVM

**Single-flight** (còn gọi **request coalescing**, "gộp request"): khi nhiều request cùng cần một key đang không có trong cache, **chỉ một** request thật sự đi nạp, các request còn lại **chờ chung kết quả** của request đó. Giống như cả văn phòng cùng muốn đặt cơm: một người đi mua, những người khác chờ, chứ không phải 30 người cùng chạy xuống căng tin.

Lock phân tán (Redisson) cũng làm được việc này, nhưng mỗi request phải đi qua mạng để tranh lock. Single-flight trong JVM rẻ hơn nhiều và giảm số lần nạp từ "số request" xuống "số instance" (20 thay vì 6.000), đủ tốt cho đa số hệ thống.

```java
// Single-flight tối giản: mỗi key tại một thời điểm chỉ có một lần nạp đang chạy
public class SingleFlight<K, V> {
    private final ConcurrentHashMap<K, CompletableFuture<V>> inFlight = new ConcurrentHashMap<>();

    public V load(K key, Supplier<V> loader) {
        CompletableFuture<V> mine = new CompletableFuture<>();
        CompletableFuture<V> existing = inFlight.putIfAbsent(key, mine);
        if (existing != null) {
            return existing.join();                  // đã có người đi nạp: chờ chung kết quả
        }
        try {
            V v = loader.get();                      // mình là người duy nhất nạp
            mine.complete(v);
            return v;
        } catch (RuntimeException ex) {
            mine.completeExceptionally(ex);          // người đang chờ cũng nhận lỗi, không treo
            throw ex;
        } finally {
            inFlight.remove(key, mine);              // nạp xong thì gỡ để lần sau nạp mới
        }
    }
}
```

Trong thực tế bạn ít khi phải tự viết: **Caffeine** `AsyncLoadingCache` và `LoadingCache` đã tự gộp các lần nạp cùng key, và Spring `@Cacheable(sync = true)` cũng làm việc này trong một JVM.

> 💡 **Liên hệ .NET**: `HybridCache` của .NET 9 có sẵn tính năng chống stampede này (nhiều caller đồng thời cùng key chỉ chạy factory một lần). `IMemoryCache.GetOrCreateAsync` thì **không** đảm bảo, factory có thể chạy nhiều lần, giống `ConcurrentHashMap.get` rồi `put` ngây thơ bên Java.

### 5.3. Probabilistic early expiration (XFetch)

Single-flight vẫn để **một** request phải chờ 150 ms mỗi khi key hết hạn, và vẫn có một khoảnh khắc cache trống. Ý tưởng tốt hơn: **làm mới trước khi hết hạn**. Nhưng ai làm mới, lúc nào? Nếu mọi request đều làm mới khi "còn 5 giây là hết hạn" thì lại thành stampede sớm 5 giây.

Thuật toán **XFetch**, từ bài báo "Optimal Probabilistic Cache Stampede Prevention" (Vattani, Chierichetti, Lowenstein, VLDB 2015), trả lời bằng xác suất: mỗi request tự "tung xúc xắc" để quyết định có làm mới sớm hay không, và xác suất làm mới **tăng dần khi càng gần hạn**. Với hàng nghìn request, gần như chắc chắn có đúng một vài request làm mới sớm hơn một chút so với lúc hết hạn, những request khác vẫn đọc cache.

Công thức: lưu kèm giá trị hai thông tin `delta` (thời gian đã tốn để tính giá trị, ví dụ 150 ms) và `expiry` (thời điểm hết hạn). Mỗi lần đọc:

```
nếu  now − delta × beta × ln(random())  ≥  expiry   thì tự đứng ra tính lại
```

Vì `random()` nằm trong (0, 1] nên `ln(random())` âm, và `− delta × beta × ln(random())` là một khoảng thời gian dương ngẫu nhiên, thường nhỏ nhưng đôi khi lớn. Nghĩa là request "giả vờ" như đang ở tương lai một chút; càng gần `expiry` thì càng dễ vượt qua. `delta` lớn (tính lâu) thì làm mới sớm hơn, hợp lý vì tính lâu thì cần bắt đầu sớm. `beta` mặc định 1, lớn hơn 1 thì làm mới sớm hơn.

```java
record Entry<V>(V value, long deltaMs, long expiryEpochMs) {}

private static final double BETA = 1.0;

public V getXFetch(String key, Supplier<V> compute, Duration ttl) {
    Entry<V> e = cache.get(key);                            // đọc từ Redis/Caffeine, kèm delta và expiry
    long now = System.currentTimeMillis();
    if (e != null) {
        // 1 - nextDouble() nằm trong (0, 1] nên log không bao giờ là log(0)
        double rnd = 1.0 - ThreadLocalRandom.current().nextDouble();
        double gap = -e.deltaMs() * BETA * Math.log(rnd);   // khoảng "nhìn trước" ngẫu nhiên, luôn >= 0
        if (now + gap < e.expiryEpochMs()) {
            return e.value();                               // phần lớn request đi vào nhánh này
        }
    }
    // Cache trống, hoặc request này "trúng xúc xắc": tự tính lại
    long start = System.currentTimeMillis();
    V fresh = compute.get();
    long delta = System.currentTimeMillis() - start;
    // TTL thật trong Redis dài hơn expiry logic một chút, để request khác vẫn đọc được bản cũ trong lúc tính lại
    cache.put(key, new Entry<>(fresh, delta, now + ttl.toMillis()), ttl.plusSeconds(30));
    return fresh;
}
```

### 5.4. Stale-while-revalidate với Caffeine `refreshAfterWrite`

**Stale-while-revalidate** (trả bản cũ trong khi làm mới): khi dữ liệu "đến tuổi" làm mới, request vẫn nhận **ngay** giá trị cũ, còn việc nạp lại chạy **bất đồng bộ** ở nền. Không request nào phải chờ. Tên gọi lấy từ HTTP header `Cache-Control: stale-while-revalidate` (RFC 5861).

Caffeine có sẵn tính năng này qua `refreshAfterWrite`. Phân biệt hai tham số rất hay bị hỏi:
- `expireAfterWrite(10m)`: sau 10 phút entry **bị xóa**. Request tiếp theo phải chờ nạp lại (nhưng các request đồng thời cùng key được gộp).
- `refreshAfterWrite(1m)`: sau 1 phút entry **đủ điều kiện làm mới**. Request đầu tiên chạm vào nó sau mốc này nhận **giá trị cũ ngay**, đồng thời kích hoạt một lần nạp lại bất đồng bộ. Nếu không có ai đọc, không có làm mới nào (khác với job refresh định kỳ).

```java
@Configuration
@EnableCaching
class LocalCacheConfig {

    @Bean
    CacheManager cacheManager(ProductLoader loader) {
        CaffeineCacheManager mgr = new CaffeineCacheManager("product");
        mgr.setCaffeine(Caffeine.newBuilder()
                .maximumSize(50_000)                        // giới hạn số entry: chặn OOM
                .refreshAfterWrite(Duration.ofSeconds(30))  // sau 30 s: trả bản cũ + nạp lại ở nền
                .expireAfterWrite(Duration.ofMinutes(5))    // sau 5 phút không làm mới được (DB lỗi): xóa hẳn
                .recordStats());                            // để xuất hit rate ra Micrometer
        // refreshAfterWrite cần một CacheLoader để biết cách nạp lại ở nền
        mgr.setCacheLoader(key -> loader.load((Long) key));
        return mgr;
    }
}
```

Một lợi ích nữa: nếu lần làm mới ở nền **thất bại** (DB lỗi), Caffeine giữ nguyên giá trị cũ và thử lại ở lần đọc sau. Hệ thống tự chuyển sang chế độ "phục vụ dữ liệu cũ" khi DB sập, cho tới mốc `expireAfterWrite`. Với trang sản phẩm, hiển thị giá cũ 2 phút tốt hơn nhiều so với trang lỗi 500.

### 5.5. Hot key: L1 local cache + L2 Redis

Với một key nhận 40.000 request/giây, kể cả Redis cũng không phải chỗ để đọc mọi request: một node Redis xử lý được khoảng vài chục nghìn tới hơn 100.000 lệnh/giây tùy kích thước value, và value trang sản phẩm 20 KB × 40.000/giây = 800 MB/giây băng thông, vượt card mạng của nhiều máy.

Giải pháp chuẩn: **cache hai tầng**.
- **L1** (Level 1): cache **trong RAM của từng instance** (Caffeine), TTL rất ngắn (vài giây), kích thước nhỏ. Đọc mất vài trăm nano giây, không đi qua mạng.
- **L2** (Level 2): Redis dùng chung, TTL dài hơn.
- Request đọc L1 trước, miss thì đọc L2, miss nữa mới đọc DB.

Với 20 instance và L1 TTL 2 giây, Redis chỉ nhận khoảng 20 instance × 1 lần mỗi 2 giây = 10 request/giây cho key nóng đó, thay vì 40.000.

Vấn đề mới: khi dữ liệu thay đổi, **L1 trên 20 instance** đều giữ bản cũ. Cách giải: broadcast lệnh xóa qua **Redis Pub/Sub** (cơ chế gửi tin nhắn tới mọi subscriber đang nghe một channel; tin không được lưu lại, ai không nghe lúc đó thì mất), và chấp nhận TTL ngắn của L1 làm lưới an toàn cho những instance lỡ mất tin.

```java
@Component
public class TwoLevelProductCache {
    private final Cache<Long, ProductDto> l1 = Caffeine.newBuilder()
            .maximumSize(10_000)
            .expireAfterWrite(Duration.ofSeconds(2))       // TTL ngắn: lưới an toàn nếu lỡ tin xóa
            .build();
    private final RedisTemplate<String, ProductDto> redis;
    private final StringRedisTemplate pubsub;
    private final ProductRepository repo;

    // constructor bỏ qua cho gọn

    public ProductDto get(long id) {
        // L1: Caffeine.get(key, fn) tự gộp các lần nạp đồng thời cùng key trong JVM này (single-flight có sẵn)
        return l1.get(id, k -> {
            ProductDto v = redis.opsForValue().get("product:" + k);   // L2
            if (v != null) return v;
            ProductDto fromDb = repo.findById(k).map(ProductDto::from).orElseThrow();
            long ttl = 600 + ThreadLocalRandom.current().nextLong(120); // 10–12 phút, jitter chống avalanche
            redis.opsForValue().set("product:" + k, fromDb, Duration.ofSeconds(ttl));
            return fromDb;
        });
    }

    // Gọi sau commit (ví dụ từ @TransactionalEventListener hoặc consumer CDC)
    public void invalidate(long id) {
        redis.delete("product:" + id);                       // xóa L2
        pubsub.convertAndSend("cache-invalidate:product", String.valueOf(id)); // báo mọi instance xóa L1
    }

    // Được đăng ký với RedisMessageListenerContainer để nghe channel trên
    public void onInvalidate(String message) {
        l1.invalidate(Long.parseLong(message));
    }
}
```

Hai kỹ thuật bổ sung cho hot key:
- **Replicate key** (nhân bản key): ghi cùng giá trị vào `product:42#0` ... `product:42#9`; mỗi request đọc ngẫu nhiên một bản. Mười key rơi vào các hash slot khác nhau, nên tải được chia cho nhiều node Redis Cluster. Đổi lại, invalidate phải xóa cả mười.
- **Phát hiện hot key**: Redis có `redis-cli --hotkeys` (yêu cầu policy LFU); hoặc đếm ở phía client. Một số hệ thống tự động "đẩy" key lên L1 khi phát hiện nó nóng.

Spring Cache **không có sẵn** cache hai tầng: `CompositeCacheManager` chỉ chọn cache manager **đầu tiên** có cache trùng tên, nó không đọc lần lượt L1 rồi L2. Vì vậy hoặc tự viết như trên, hoặc tự implement interface `Cache` của Spring bọc hai tầng.

### 5.6. Penetration: bloom filter và cache null

Bot gửi id ngẫu nhiên không tồn tại. Cache null (lưu một giá trị đặc biệt "không có" với TTL ngắn, ví dụ 60 giây) chặn được khi bot gửi lặp lại cùng id, nhưng **không** chặn được khi mỗi id đều khác nhau, và còn làm Redis đầy rác.

**Bloom filter** là một mảng bit cùng vài hàm hash. Thêm phần tử: bật các bit tại vị trí hash. Kiểm tra: nếu có bit nào tắt thì phần tử **chắc chắn không có**; nếu mọi bit đều bật thì **có thể có** (có xác suất dương tính giả, có thể chỉnh ví dụ 1%). Với 10 triệu sản phẩm và tỉ lệ sai 1%, bloom filter chỉ tốn khoảng 12 MB. Không xóa được phần tử khỏi bloom filter thường, nên sản phẩm bị xóa vẫn "có thể có", chỉ tốn một lần đọc cache/DB.

```java
// Redisson RBloomFilter: dùng chung cho mọi instance, nằm trong Redis
RBloomFilter<Long> productIds = redisson.getBloomFilter("bf:product-ids");
productIds.tryInit(10_000_000L, 0.01);          // dự kiến 10 triệu phần tử, sai số 1%
// Khi tạo sản phẩm mới (sau commit): productIds.add(newId);
// Khởi tạo ban đầu: job nạp toàn bộ id hiện có

public ProductDto get(long id) {
    if (!productIds.contains(id)) {
        throw new ProductNotFoundException(id);  // chắc chắn không có: không chạm cache, không chạm DB
    }
    return twoLevelCache.get(id);
}
```

Nếu không muốn phụ thuộc Redis, Guava có `BloomFilter.create(Funnels.longFunnel(), expected, fpp)` nằm trong RAM từng instance.

### 5.7. Avalanche, TTL và eviction

**Avalanche** (nhiều key hết hạn cùng lúc, hoặc Redis sập): chống bằng **TTL jitter** (thêm một khoảng ngẫu nhiên vào TTL như code ở 5.5), L1 làm vùng đệm, circuit breaker trước DB, và Redis HA.

**Eviction** (đuổi bớt khi đầy bộ nhớ) là điều nhiều người quên cấu hình. Redis mặc định `maxmemory-policy noeviction`: khi đầy, mọi lệnh ghi bị **từ chối với lỗi**, ứng dụng bắt đầu ném exception khắp nơi. Với Redis dùng làm cache thuần, nên dùng `allkeys-lfu` (xóa key ít được dùng nhất, có từ Redis 4) hoặc `allkeys-lru`. Với Redis vừa làm cache vừa giữ dữ liệu không được mất (lock, session, rate limit counter), **tách thành hai instance** thay vì cố dùng `volatile-*`.

Caffeine dùng thuật toán **W-TinyLFU**, kết hợp tần suất và độ gần đây, cho hit rate thường tốt hơn LRU thuần. Luôn đặt `maximumSize` hoặc `maximumWeight`, vì cache không giới hạn trong JVM là một memory leak có tên đẹp.

### 5.8. Ai đang dùng

- Facebook dùng **lease** trong memcache để chống cả stale set lẫn thundering herd (Phần 10.1).
- Netflix **EVCache** (memcached được bọc thêm client, nhân bản dữ liệu qua nhiều availability zone) để đọc tại zone gần nhất và chịu được mất một zone.
- Discord viết các **data service** bằng Rust đứng trước database, thực hiện **request coalescing**: nhiều người cùng đọc một kênh hot thì chỉ một truy vấn đi xuống DB (Phần 10.3).
- .NET 9 đưa `HybridCache` (L1 + L2 + chống stampede) vào framework chính là vì pattern này quá phổ biến.

> **Khi phỏng vấn, trả lời gọn như sau:** *"Với stampede tôi dùng nhiều lớp: single-flight trong JVM (Caffeine hoặc `sync = true`) để mỗi instance chỉ nạp một lần, stale-while-revalidate bằng `refreshAfterWrite` để không request nào phải chờ, và XFetch nếu muốn làm mới sớm theo xác suất trên cache phân tán. Hot key thì thêm L1 Caffeine TTL vài giây trước Redis, invalidate L1 qua pub/sub, hoặc nhân bản key ra nhiều slot. Penetration chặn bằng bloom filter, avalanche bằng TTL jitter. Và luôn cấu hình eviction policy, vì Redis mặc định `noeviction` sẽ từ chối ghi khi đầy."*

---

## Phần 6: Giữ state trong RAM cho hệ thống latency thấp

### 6.1. Bài toán: sổ lệnh và số dư cần phản hồi dưới 1 ms

Một hệ thống khớp lệnh (matching engine) của sàn giao dịch, hoặc bộ kiểm tra hạn mức (risk check) trước khi đặt lệnh, phải xử lý hàng chục nghìn lệnh mỗi giây, mỗi lệnh phản hồi trong dưới một mili giây. Mỗi lệnh cần đọc và sửa: sổ lệnh (order book, danh sách lệnh mua bán đang chờ theo giá), số dư khả dụng của tài khoản, hạn mức.

Nếu mỗi lệnh làm `SELECT ... FOR UPDATE` rồi `UPDATE` vào PostgreSQL thì riêng một lượt đi về DB qua mạng đã tốn 0,5–2 ms, chưa kể lock contention khi nhiều lệnh cùng chạm một mã chứng khoán. Đặt Redis ở giữa cũng vẫn là một lượt mạng. Không cách nào đạt mục tiêu dưới 1 ms ổn định.

### 6.2. Giải pháp: state nằm trong RAM, ghi journal trước, DB cập nhật sau

Ý tưởng: toàn bộ state "nóng" (sổ lệnh, số dư khả dụng) nằm trong **bộ nhớ của process**, dưới dạng các object Java bình thường (`TreeMap` theo giá, `HashMap` theo tài khoản). Mọi lệnh được xử lý **tuần tự bởi một thread duy nhất** (single writer) nên không cần lock. Đây là kiến trúc mà Martin Fowler mô tả trong bài "The LMAX Architecture" (sàn LMAX ở London xử lý khoảng 6 triệu lệnh/giây trên một thread nghiệp vụ, theo bài viết đó).

Nhưng RAM mất khi process chết. Vì vậy cần ba thành phần:

1. **Journal** (nhật ký ghi trước): mọi lệnh đầu vào được ghi bền **trước** khi xử lý hoặc trước khi trả kết quả, ví dụ vào Kafka với `acks=all`, hoặc file append-only có `fsync`. Journal là **nguồn sự thật**, không phải DB.
2. **Snapshot định kỳ**: mỗi N phút, chụp toàn bộ state xuống đĩa/DB kèm **vị trí journal** tại thời điểm chụp (ví dụ offset Kafka).
3. **Write-behind theo lô xuống DB**: kết quả (lệnh đã khớp, số dư mới) được đẩy vào hàng đợi và một thread khác ghi xuống DB theo lô, phục vụ báo cáo và các service khác. DB trễ vài trăm mili giây so với RAM, và điều đó chấp nhận được vì DB không phải nguồn sự thật cho đường nóng.

Khi khởi động lại (crash hoặc deploy):

```
1. Nạp snapshot mới nhất         → state tại offset 8.200.000
2. Replay journal từ 8.200.001   → áp dụng lại 350.000 lệnh sau snapshot (xử lý y hệt lúc chạy thật)
3. Bắt kịp đầu journal           → mở cổng nhận lệnh mới
```

Điều kiện bắt buộc để replay cho ra đúng state: logic xử lý phải **tất định** (deterministic): cùng state + cùng chuỗi lệnh thì ra cùng kết quả. Không được gọi `System.currentTimeMillis()` hay `random()` bên trong logic; thời gian phải lấy từ timestamp được ghi sẵn trong lệnh ở journal.

### 6.3. Code: single writer + write-behind theo lô

```java
// Thread nghiệp vụ duy nhất: không lock, chỉ đọc/ghi HashMap trong RAM
public final class BalanceEngine {
    private final Map<Long, Account> accounts = new HashMap<>();             // state nóng
    private final BlockingQueue<BalanceChanged> outbox = new ArrayBlockingQueue<>(100_000);

    /** Gọi tuần tự từ một thread duy nhất (thread đọc Kafka journal). */
    public Result handle(ReserveCommand cmd, long journalOffset) {
        Account acc = accounts.get(cmd.accountId());
        if (acc == null || acc.available().compareTo(cmd.amount()) < 0) {
            return Result.rejected("INSUFFICIENT_BALANCE");
        }
        acc.reserve(cmd.amount());                                           // sửa state trong RAM
        acc.setLastOffset(journalOffset);
        // Đẩy kết quả cho writer nền; nếu hàng đợi đầy thì chặn: back-pressure thay vì mất dữ liệu
        putUninterruptibly(outbox, new BalanceChanged(acc.id(), acc.available(), acc.version(), journalOffset));
        return Result.accepted();
    }
}

// Writer nền: gom lô và ghi xuống DB, idempotent theo version
@Component
class BalanceBatchWriter {
    private final JdbcTemplate jdbc;

    void runLoop(BlockingQueue<BalanceChanged> outbox) {
        List<BalanceChanged> batch = new ArrayList<>(500);
        while (!Thread.currentThread().isInterrupted()) {
            BalanceChanged first = pollQuietly(outbox, 50, TimeUnit.MILLISECONDS);
            if (first == null) continue;
            batch.add(first);
            outbox.drainTo(batch, 499);                                      // lấy thêm tối đa 499 bản ghi đang chờ
            jdbc.batchUpdate("""
                UPDATE account_balance SET available = ?, version = ?
                WHERE account_id = ? AND version < ?
                """,                                                         // version < ?: ghi lại khi replay vẫn an toàn
                batch, batch.size(), (ps, c) -> {
                    ps.setBigDecimal(1, c.available()); ps.setLong(2, c.version());
                    ps.setLong(3, c.accountId());       ps.setLong(4, c.version());
                });
            batch.clear();
        }
    }
}
```

Ý nghĩa của điều kiện `version < ?`: sau khi crash, engine replay journal và sinh lại những `BalanceChanged` đã từng ghi xuống DB; câu UPDATE có điều kiện version giúp ghi trùng không làm hỏng dữ liệu.

### 6.4. Trade-off và giới hạn

- **Khởi động chậm**: state 20 GB mất vài phút để nạp snapshot và replay. Trong lúc đó service không nhận lệnh. Cách giảm: snapshot thường xuyên hơn; chạy một bản **hot standby** (bản dự phòng nóng) cũng đọc journal và giữ state song song, khi bản chính chết thì standby lên thay trong vài giây.
- **Rủi ro mất dữ liệu nếu làm sai thứ tự**: nếu trả "thành công" cho client **trước** khi lệnh nằm bền trong journal, crash sẽ làm mất lệnh mà client tưởng đã xong. Write-behind xuống DB thì được phép trễ, journal thì không.
- **Giới hạn bởi RAM một máy**: state phải vừa bộ nhớ. Muốn lớn hơn thì phải partition (mỗi engine giữ một nhóm mã chứng khoán hoặc một dải tài khoản), quay về bài toán sharding ở Phần 7.
- **GC**: heap hàng chục GB cần GC độ trễ thấp (ZGC, Shenandoah, xem phần JVM) và hạn chế tạo object rác trên đường nóng.
- **Phức tạp vận hành**: replay, snapshot, standby, đảm bảo logic tất định. Chỉ đáng làm khi yêu cầu latency thật sự cần. Với 95% hệ thống, DB + cache là đủ.

**Ai đang dùng**: LMAX (đã open-source thư viện **LMAX Disruptor**, một ring buffer để truyền dữ liệu giữa các thread với độ trễ rất thấp); nhiều matching engine của sàn giao dịch, hệ thống quản lý rủi ro thời gian thực, và game server dùng biến thể của mô hình "state trong RAM + journal + snapshot". Kafka Streams cũng theo tư tưởng tương tự: state store cục bộ (RocksDB) được phục hồi từ **changelog topic**.

> **Khi phỏng vấn, trả lời gọn như sau:** *"Khi cần latency dưới mili giây, tôi giữ state nóng trong RAM và xử lý bằng một thread duy nhất để khỏi lock. Nguồn sự thật là journal bền như Kafka `acks=all`, ghi trước khi trả kết quả; DB chỉ được cập nhật write-behind theo lô, idempotent theo version. Khởi động lại bằng snapshot kèm offset rồi replay phần journal sau đó, nên logic phải tất định. Cái giá là khởi động chậm, giới hạn bởi RAM và phức tạp vận hành, nên tôi chỉ dùng khi DB cộng cache không đáp ứng được."*

---

## Phần 7: Sharding và partitioning dữ liệu

Khái niệm range/hash/consistent hashing và cái giá của sharding đã có ở [11-design-and-architecture/02 Phần 6.3](../11-design-and-architecture/02-system-design.md). Phần này tập trung vào những quyết định khó khi thực sự làm.

### 7.1. Bài toán: ví điện tử 50 triệu tài khoản, một PostgreSQL không chịu nổi

Một ví điện tử có 50 triệu tài khoản, bảng `transactions` tăng 30 triệu dòng mỗi ngày, peak 15.000 giao dịch ghi mỗi giây. Đã dùng read replica cho đọc, đã tối ưu index, đã lên máy lớn nhất. Khả năng **ghi** của một primary là giới hạn cuối cùng. Phải chia dữ liệu ra nhiều database: **sharding**.

### 7.2. Chọn shard key: câu hỏi quan trọng nhất

**Shard key** là cột quyết định một dòng nằm ở shard nào. Chọn sai thì sửa cực kỳ đau. Ba câu hỏi để chọn:
1. **Truy vấn quan trọng nhất có chứa key này không?** Với ví điện tử, gần như mọi truy vấn là "của tài khoản X": số dư, lịch sử giao dịch. `account_id` là ứng viên tự nhiên.
2. **Dữ liệu cần nằm chung để transaction cục bộ có nằm cùng shard không?** Số dư và giao dịch của cùng tài khoản phải cùng shard, để trừ tiền và ghi giao dịch trong **một** transaction cục bộ. Đây gọi là **co-location** (đặt cùng chỗ).
3. **Phân bố có đều không?** Shard theo `country` thì một nước chiếm 80% dữ liệu. Shard theo `created_date` thì mọi lượt ghi mới dồn vào shard "hôm nay".

Còn chuyển tiền từ tài khoản A (shard 1) sang B (shard 3) thì sao? Đó là giao dịch xuyên shard, không thể nằm trong một transaction DB. Thiết kế phổ biến là chia thành hai bước có trạng thái trung gian (trừ A ghi "đang chuyển", rồi cộng B), chính là saga ở [09-microservices/02 Phần 8](../09-microservices/02-messaging-distributed-transaction.md), cộng thêm đối soát ở Phần 8 của file này.

### 7.3. Resharding: logical shard ánh xạ vào physical shard

Cách ngây thơ: `shard = hash(account_id) % 4`, bốn database. Một năm sau cần 8 database. `% 8` cho kết quả khác `% 4` với khoảng một nửa số key, nghĩa là phải di chuyển một nửa dữ liệu, và trong lúc di chuyển thì không biết key đang nằm ở đâu.

Cách mà Instagram mô tả trong bài "Sharding & IDs at Instagram" (2012): tạo sẵn **rất nhiều shard logic** (vài nghìn), rồi ánh xạ chúng vào **ít shard vật lý** (database server). Ở Instagram, mỗi shard logic là một **schema** PostgreSQL.

```
logical_shard = hash(account_id) % 4096        ← công thức KHÔNG BAO GIỜ đổi

Bảng ánh xạ (lưu trong config/DB nhỏ):
  logical 0    – 1023  → db-01
  logical 1024 – 2047  → db-02
  logical 2048 – 3071  → db-03
  logical 3072 – 4095  → db-04

Thêm db-05: chỉ cần chuyển nguyên vẹn, ví dụ, logical 768–1023 từ db-01 sang db-05, rồi sửa bảng ánh xạ.
```

Vì key không bao giờ đổi shard logic, resharding chỉ là **di chuyển nguyên khối** một số shard logic sang máy mới. Với PostgreSQL, di chuyển một schema có thể làm bằng replication (logical replication cho đúng các bảng đó), rồi chuyển con trỏ trong bảng ánh xạ khi bản sao đã bắt kịp. Đây cũng là tư tưởng của 16.384 hash slot trong Redis Cluster và của "keyspace ID range" trong Vitess.

Instagram còn nhúng **id shard logic vào chính ID**: ID 64 bit gồm 41 bit thời gian (mili giây), 13 bit id shard logic, 10 bit số tự tăng. Nhìn ID là biết dữ liệu nằm ở shard nào, không cần bảng tra cứu, và ID vẫn sắp xếp được theo thời gian.

```java
// Định tuyến đơn giản với AbstractRoutingDataSource của Spring
public class ShardRoutingDataSource extends AbstractRoutingDataSource {
    @Override
    protected Object determineCurrentLookupKey() {
        return ShardContext.currentPhysicalShard();     // "db-01"... do lớp service đặt vào ThreadLocal
    }
}

@Component
class ShardResolver {
    private static final int LOGICAL_SHARDS = 4096;
    private final ShardMapping mapping;                 // logical → physical, nạp từ config, có thể reload

    String physicalFor(long accountId) {
        int logical = Math.floorMod(Long.hashCode(accountId) * 0x9E3779B9, LOGICAL_SHARDS);
        return mapping.physicalOf(logical);
    }
}
// Lưu ý: ShardContext phải được đặt TRƯỚC khi transaction mở connection,
// tức là ngoài method @Transactional, nếu không connection đã lấy từ datasource mặc định.
```

### 7.4. Cross-shard query và hot shard

**Cross-shard query** (truy vấn không có shard key, ví dụ "100 giao dịch lớn nhất hôm nay trên toàn hệ thống"): phải gửi tới **mọi shard** (scatter), rồi gộp kết quả (gather). Với "top 100" phải lấy top 100 **từ mỗi shard** rồi gộp lại, không phải 100/N từ mỗi shard. Phân trang sâu (trang 500) càng tệ. Lời khuyên: các truy vấn kiểu này **không chạy trên shard OLTP**, mà chạy trên một read model hoặc data warehouse được dựng từ CDC của mọi shard (quay lại Phần 1).

**Hot shard**: một tài khoản doanh nghiệp lớn (ví dụ một ví tổng của đối tác thanh toán) nhận 2.000 giao dịch/giây một mình, làm shard chứa nó quá tải. Các cách xử lý:
- Nhờ bảng ánh xạ logical → physical, có thể **cô lập** shard logic chứa tài khoản đó lên một máy riêng.
- Với tài khoản tổng có số dư bị cập nhật liên tục, chia số dư thành **nhiều sub-account** (ví dụ 16 "ngăn"), mỗi giao dịch cộng vào một ngăn ngẫu nhiên, số dư thật bằng tổng các ngăn. Giống như mở nhiều quầy thu ngân thay vì một.
- Gom ghi theo lô trong RAM rồi ghi một lần (Phần 6).

### 7.5. Vitess và Citus: đừng tự viết nếu không cần

- **Vitess** (cho MySQL): ra đời ở YouTube khoảng năm 2010 để scale MySQL, sau đó open-source và là dự án tốt nghiệp (graduated) của CNCF. Ứng dụng kết nối tới **VTGate** như thể nó là một MySQL duy nhất; VTGate định tuyến câu SQL tới đúng shard dựa trên **vindex** (cách tính keyspace ID từ cột shard key). Các shard được đặt tên theo dải keyspace ID (ví dụ `-80`, `80-`), resharding là tách một dải thành hai và Vitess lo việc copy dữ liệu, bắt kịp thay đổi, rồi chuyển traffic. Slack, GitHub, Shopify (cho ứng dụng Shop) đã viết bài về việc dùng Vitess.
- **Citus** (extension cho PostgreSQL, Microsoft mua năm 2019 và là nền của Azure Cosmos DB for PostgreSQL): biến PostgreSQL thành cụm phân tán. Bạn khai báo `SELECT create_distributed_table('transactions', 'account_id');` và Citus chia bảng thành nhiều shard trên các worker node. Bảng nhỏ dùng chung (danh mục ngân hàng, tỷ giá) khai báo là **reference table**, được nhân bản tới mọi node để JOIN cục bộ. Các bảng phân tán theo cùng cột (`accounts`, `transactions` cùng theo `account_id`) được **co-locate** nên JOIN và transaction giữa chúng vẫn chạy cục bộ trên một node.

### 7.6. PostgreSQL native partitioning cho bảng theo thời gian

**Partitioning** khác sharding: dữ liệu vẫn nằm trong **một** database, nhưng một bảng lớn được chia thành nhiều bảng con (partition) về mặt vật lý. Ứng dụng vẫn truy vấn bảng cha như bình thường; PostgreSQL tự chọn partition liên quan (**partition pruning**).

**Bài toán**: bảng `transactions` 30 triệu dòng/ngày, chỉ cần giữ online 90 ngày. Job dọn dẹp chạy `DELETE FROM transactions WHERE created_at < now() - interval '90 days'` mỗi đêm, xóa 30 triệu dòng. Hậu quả: câu lệnh chạy hàng giờ, sinh lượng WAL khổng lồ làm replica trễ, để lại 30 triệu "dead tuple" khiến autovacuum chạy liên tục và bảng phình to (**bloat**).

**Giải pháp**: partition theo ngày, xóa dữ liệu cũ bằng cách **drop cả partition**, một thao tác metadata gần như tức thời, không sinh dead tuple.

```sql
-- Bảng cha: không chứa dữ liệu, chỉ định nghĩa cách chia
CREATE TABLE transactions (
    id          bigint        NOT NULL,
    account_id  bigint        NOT NULL,
    amount      numeric(19,4) NOT NULL,
    created_at  timestamptz   NOT NULL,
    PRIMARY KEY (id, created_at)          -- khóa chính/unique phải chứa cột partition key
) PARTITION BY RANGE (created_at);

-- Mỗi ngày một partition (thường tạo trước vài ngày bằng job hoặc extension pg_partman)
CREATE TABLE transactions_2026_12_09 PARTITION OF transactions
    FOR VALUES FROM ('2026-12-09') TO ('2026-12-10');
CREATE TABLE transactions_2026_12_10 PARTITION OF transactions
    FOR VALUES FROM ('2026-12-10') TO ('2026-12-11');

-- Index khai báo trên bảng cha sẽ tự tạo trên mọi partition
CREATE INDEX ON transactions (account_id, created_at DESC);

-- Dọn dữ liệu cũ: tách partition ra khỏi bảng cha rồi xóa (hoặc archive sang kho rẻ trước)
ALTER TABLE transactions DETACH PARTITION transactions_2026_09_10 CONCURRENTLY;  -- PostgreSQL 14+
DROP TABLE transactions_2026_09_10;
```

Những điểm hay bị hỏi:
- **Khóa chính và unique constraint phải chứa cột partition key.** Đó là lý do `PRIMARY KEY (id, created_at)` thay vì chỉ `id`. Muốn `id` duy nhất toàn cục thì dùng ID sinh toàn cục (Snowflake, UUIDv7) thay vì dựa vào constraint.
- **Truy vấn phải có điều kiện trên `created_at`** thì mới được partition pruning. Truy vấn "giao dịch của tài khoản X" không có khoảng thời gian sẽ quét index của **mọi** partition, nên API lịch sử giao dịch nên bắt buộc khoảng thời gian.
- **Quên tạo partition cho ngày mai** thì lệnh insert lỗi vì không có partition nào nhận. Cần job tạo trước nhiều ngày, có alert; hoặc một partition `DEFAULT` làm lưới an toàn (nhưng sau đó tạo partition trùng khoảng với dữ liệu đang nằm trong default sẽ phải di chuyển dữ liệu).
- Hibernate/JPA không cần biết gì về partition; với nó đó vẫn là bảng `transactions`.

### 7.7. Ai đang dùng

Instagram (logical shard trên PostgreSQL), YouTube/Slack/GitHub (Vitess), Shopify (pods: mỗi pod là một nhóm datastore độc lập chứa một tập shop, di chuyển shop giữa các pod bằng công cụ open-source Ghostferry), Discord (partition key là cặp kênh + bucket thời gian, Phần 10), Uber (Schemaless, Phần 10). Partition theo thời gian và drop partition cũ là thực hành phổ biến cho mọi bảng log, audit, giao dịch.

> **Khi phỏng vấn, trả lời gọn như sau:** *"Tôi chọn shard key theo truy vấn chính và nhu cầu co-location, ví dụ ví điện tử thì shard theo `account_id` để số dư và giao dịch cùng một shard, chuyển tiền xuyên shard thì làm saga và đối soát. Để resharding không đau, tôi dùng hàng nghìn shard logic ánh xạ vào vài shard vật lý như Instagram, thêm máy chỉ là chuyển nguyên khối vài shard logic. Truy vấn xuyên shard thì đẩy sang read model hoặc warehouse, hot shard thì cô lập hoặc chia sub-account. Nếu dùng sẵn được thì tôi chọn Vitess hoặc Citus thay vì tự viết, và với bảng theo thời gian thì partition theo ngày để xóa dữ liệu cũ bằng drop partition thay vì DELETE."*

---

## Phần 8: Đối soát dữ liệu (reconciliation) và trạng thái kẹt

### 8.1. Bài toán: vì sao hệ thống "đúng về thiết kế" vẫn lệch tiền

Bạn đã làm mọi thứ đúng: outbox, idempotent consumer, saga có compensation, retry, DLT. Vậy mà cuối tháng kế toán phát hiện 37 giao dịch nạp tiền mà ngân hàng đã trừ tiền khách nhưng ví không cộng. Vì sao?

Vì các cơ chế kể trên chỉ bảo vệ những **lỗi bạn đã lường trước**. Thực tế có vô số lỗi khác: một bản deploy có bug làm consumer bỏ qua một loại event trong 40 phút; một message vào DLT và không ai xử lý; ngân hàng trả timeout nhưng thực ra đã trừ tiền; một DBA sửa tay một bản ghi; đối tác gửi callback hai lần với hai mã khác nhau. **Eventual consistency nghĩa là "sẽ nhất quán nếu mọi thứ chạy đúng"**, và trong một hệ thống đủ lớn thì luôn có thứ không chạy đúng.

**Reconciliation** (đối soát) là quy trình **độc lập** so sánh dữ liệu giữa hai (hoặc nhiều) nguồn lẽ ra phải khớp nhau, phát hiện chênh lệch, và xử lý chúng. Nó là **lưới an toàn** cuối cùng, giống như cuối ngày thu ngân siêu thị đếm tiền trong két và so với tổng hóa đơn trên máy: không phải vì nghi ngờ thu ngân gian lận, mà vì sai sót là chắc chắn sẽ có.

### 8.2. Hai loại đối soát

**Đối soát nội bộ** (giữa các service của mình): ví dụ mọi đơn `PAID` trong `order-service` phải có một payment `SUCCEEDED` trong `payment-service` với cùng số tiền; mọi payment `SUCCEEDED` phải có bút toán tương ứng trong sổ cái (ledger). Có thể chạy thường xuyên (mỗi 15 phút cho dữ liệu gần đây).

**Đối soát với đối tác bên ngoài**: ngân hàng, cổng thanh toán, sở giao dịch, đơn vị vận chuyển gửi **file đối soát** (settlement file) cuối ngày hoặc cung cấp API tra cứu. Ví dụ:
- Ví điện tử: so file sao kê ngân hàng (các giao dịch nạp, rút) với bảng giao dịch của ví.
- Công ty chứng khoán: so kết quả khớp lệnh trong ngày từ sở giao dịch/trung tâm lưu ký với lệnh khớp ghi nhận trong hệ thống của mình trước giờ thanh toán bù trừ.
- Sàn thương mại điện tử: so số tiền cổng thanh toán đã chuyển về (sau khi trừ phí) với tổng các đơn đã thanh toán.

### 8.3. Thuật toán đối soát cơ bản

Mỗi bên được biến thành một danh sách bản ghi chuẩn hóa có cùng **khóa khớp** (matching key, thường là mã giao dịch tham chiếu mà mình gửi cho đối tác). Sau đó so ba loại chênh lệch:

```
Nội bộ (ví)                     Đối tác (file ngân hàng)
TX-001  500.000  SUCCESS        TX-001  500.000  SUCCESS     → khớp
TX-002  200.000  SUCCESS        TX-002  150.000  SUCCESS     → LỆCH SỐ TIỀN
TX-003  300.000  PENDING        TX-003  300.000  SUCCESS     → LỆCH TRẠNG THÁI (mình chưa biết họ đã trừ tiền)
TX-004  100.000  SUCCESS        (không có)                   → THIẾU PHÍA ĐỐI TÁC
(không có)                      TX-005  250.000  SUCCESS     → THIẾU PHÍA NỘI BỘ (ngân hàng đã trừ, mình không có record)
```

Mỗi loại có cách xử lý khác nhau, và **không phải loại nào cũng tự động sửa được**:
- **Lệch trạng thái với PENDING phía mình** (TX-003): thường tự động xử lý được, vì đối tác là nguồn sự thật về kết quả, ta cập nhật thành SUCCESS và cộng tiền (idempotent).
- **Thiếu phía đối tác** (TX-004): có thể đối tác gửi muộn (giao dịch lúc 23:59:58 rơi sang file ngày mai). Đưa vào danh sách chờ, đối soát lại ở kỳ sau; quá N kỳ thì chuyển cho người xử lý.
- **Lệch số tiền, thiếu phía nội bộ**: thường chuyển cho bộ phận vận hành xử lý thủ công, vì tự động sửa tiền khi không hiểu nguyên nhân là rất nguy hiểm.

Mọi kết quả đối soát được **lưu lại** (bảng `recon_break`: loại chênh lệch, hai bản ghi, trạng thái xử lý, ai xử lý), vì đây là dữ liệu kiểm toán.

### 8.4. Code: job đối soát theo lô với Spring

```java
@Component
class BankReconciliationJob {
    private final BankStatementParser parser;     // đọc file sao kê đã tải về (SFTP/API)
    private final TxRepository txRepo;
    private final ReconBreakRepository breaks;
    private final TxResolver resolver;

    // Chạy 02:00 mỗi ngày; trong cụm nhiều instance cần ShedLock để chỉ một instance chạy
    @Scheduled(cron = "0 0 2 * * *", zone = "Asia/Ho_Chi_Minh")
    @SchedulerLock(name = "bank-recon", lockAtMostFor = "PT2H")
    public void run() {
        LocalDate day = LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh")).minusDays(1);
        Map<String, BankLine> bank = parser.parse(day).stream()
                .collect(toMap(BankLine::reference, identity()));

        // Lấy giao dịch nội bộ của ngày D, mở rộng ±15 phút để tính tới lệch giờ giữa hai hệ thống
        try (Stream<Tx> internal = txRepo.streamByWindow(day.atStartOfDay().minusMinutes(15),
                                                          day.plusDays(1).atStartOfDay().plusMinutes(15))) {
            internal.forEach(tx -> {
                BankLine b = bank.remove(tx.reference());       // remove: phần còn lại cuối cùng là "thiếu phía nội bộ"
                if (b == null) {
                    if (tx.isOnDay(day)) breaks.save(ReconBreak.missingAtBank(tx));
                } else if (tx.amount().compareTo(b.amount()) != 0) {
                    breaks.save(ReconBreak.amountMismatch(tx, b));      // không tự sửa: chuyển vận hành
                } else if (tx.status() == PENDING && b.status() == BankStatus.SUCCESS) {
                    resolver.markSucceeded(tx.id(), b);                 // tự động, idempotent
                }
            });
        }
        bank.values().forEach(b -> breaks.save(ReconBreak.missingInternal(b)));
        // Metric để có alert: số break theo loại
    }
}
```

Một số điểm đáng chú ý trong code:
- **Cửa sổ thời gian mở rộng** ±15 phút: giao dịch tạo lúc 23:59:59 theo giờ của mình có thể nằm ở ngày hôm sau theo giờ của ngân hàng. Không có biên này, mỗi đêm bạn sẽ có vài "break" giả.
- **Đọc dạng stream**: không nạp hàng triệu entity vào RAM. Với khối lượng rất lớn, cả hai phía nên được đưa vào một bảng tạm và so bằng SQL `FULL OUTER JOIN` ngay trong DB.
- **`resolver.markSucceeded` phải idempotent**: job có thể chạy lại.

### 8.5. Đối soát dữ liệu lớn: so checksum theo bucket

Khi cần so hai kho có hàng trăm triệu bản ghi (ví dụ read model với DB gốc), so từng bản ghi là quá tốn. Kỹ thuật **so checksum theo bucket**: chia dữ liệu thành các nhóm (theo giờ tạo, hoặc theo `id % 1024`), tính cho mỗi nhóm `count` và một hash tổng hợp, so các nhóm trước; chỉ những nhóm lệch mới đi xuống so từng bản ghi. Giống như kiểm kho: đếm số thùng từng kệ trước, kệ nào lệch mới mở từng thùng.

```sql
-- Chạy trên cả hai phía (DB gốc và bản sao), rồi so kết quả theo bucket
SELECT date_trunc('hour', updated_at)                               AS bucket,
       count(*)                                                     AS cnt,
       sum(('x' || substr(md5(id::text || ':' || version), 1, 8))::bit(32)::bigint) AS checksum
FROM orders
WHERE updated_at >= :from AND updated_at < :to
GROUP BY 1;
```

Dùng `sum` của hash từng dòng (thay vì hash nối chuỗi) để kết quả không phụ thuộc thứ tự dòng. Ý tưởng tổng quát hơn là **Merkle tree** (cây hash: mỗi nút cha là hash của các nút con), được Cassandra dùng trong quá trình repair để tìm vùng dữ liệu lệch giữa các replica mà không phải gửi toàn bộ dữ liệu qua mạng.

### 8.6. Trạng thái "kẹt": PENDING quá lâu và job dọn dẹp

**Bài toán**: luồng nạp tiền gọi API ngân hàng. Request bị timeout sau 30 giây. Ta không biết ngân hàng đã trừ tiền hay chưa, nên giao dịch được để ở trạng thái `PENDING`. Nếu không có cơ chế nào quay lại xem, nó sẽ nằm `PENDING` mãi mãi, khách bị trừ tiền mà ví không cộng.

**Cách sai**: job "PENDING quá 30 phút thì chuyển FAILED". Nếu ngân hàng thật ra đã trừ tiền, bạn vừa đánh dấu thất bại một giao dịch thành công, và khách mất tiền.

**Cách đúng**: job dọn dẹp **hỏi lại nguồn sự thật** (gọi API tra cứu trạng thái của đối tác bằng mã tham chiếu) rồi mới quyết định. Chỉ khi đối tác trả lời chắc chắn "không tồn tại giao dịch này" hoặc "thất bại" thì mới chuyển FAILED và hoàn tác phía mình.

```java
@Scheduled(fixedDelay = 60_000)
@SchedulerLock(name = "pending-sweeper", lockAtMostFor = "PT5M")
public void sweepStuckTopups() {
    // Lấy theo lô, SKIP LOCKED để nhiều worker không xử lý trùng nếu sau này chạy song song
    List<Topup> stuck = jdbc.query("""
        SELECT * FROM topup
        WHERE status = 'PENDING' AND created_at < now() - interval '5 minutes'
        ORDER BY created_at
        LIMIT 200
        FOR UPDATE SKIP LOCKED
        """, topupMapper);   // lưu ý: cần chạy trong transaction để FOR UPDATE có tác dụng

    for (Topup t : stuck) {
        BankStatus s = bankClient.inquiry(t.reference());     // hỏi lại ngân hàng: nguồn sự thật
        switch (s) {
            case SUCCESS   -> topupService.complete(t.id());  // cộng tiền, idempotent
            case FAILED, NOT_FOUND -> topupService.fail(t.id());
            case PROCESSING -> {
                if (t.age().compareTo(Duration.ofHours(24)) > 0) {
                    alerts.raise("Topup kẹt >24h", t.reference());   // quá lâu: con người xử lý
                }
            }
        }
    }
}
```

Lưu ý thực tế: ở đây `FOR UPDATE` giữ lock suốt thời gian gọi API ngân hàng, nên thiết kế tốt hơn là đánh dấu "đang kiểm tra" rồi commit, hoặc giữ lô nhỏ. Mỗi trạng thái trung gian trong hệ thống (PENDING, RESERVED, PROCESSING) nên có một câu trả lời rõ cho câu hỏi: **"nếu nó nằm ở đây quá lâu thì ai sẽ đánh thức nó?"**

### 8.7. Trade-off và ai đang dùng

Đối soát tốn công: phải chuẩn hóa định dạng file của từng đối tác, xử lý múi giờ, phí, giao dịch đảo (reversal), hoàn tiền một phần. Nhưng trong lĩnh vực tài chính, đây **không phải lựa chọn**: kiểm toán và cơ quan quản lý yêu cầu nó.

- **Stripe** mô tả trong bài "Ledger: Stripe's system for tracking and validating money movement" một hệ thống sổ cái bất biến, ghi kép (double-entry), dùng để kiểm chứng rằng mọi dòng tiền đều được giải thích; các khoản chưa cân bằng được phát hiện và đưa ra xử lý. Đó chính là đối soát được nâng lên thành một nền tảng.
- **Airbnb** trong bài "Avoiding Double Payments in a Distributed Payments System" (2019) mô tả thư viện idempotency **Orpheus** để đạt eventual consistency giữa các service thanh toán, và tách rõ lỗi có thể retry với lỗi không thể retry, chính là lớp phòng ngừa đứng trước lớp đối soát.
- Mọi ngân hàng, công ty chứng khoán, ví điện tử đều có quy trình đối soát cuối ngày (end-of-day reconciliation) với đối tác.

> **Khi phỏng vấn, trả lời gọn như sau:** *"Eventual consistency chỉ đúng khi mọi thứ chạy đúng, nên tôi luôn có đối soát làm lưới an toàn: so định kỳ giữa các service nội bộ và với file hoặc API của đối tác theo mã tham chiếu, phân loại lệch trạng thái, lệch số tiền, thiếu một phía. Chỉ tự động sửa những loại có nguồn sự thật rõ ràng như PENDING mà đối tác báo thành công, còn lệch tiền thì đưa cho vận hành và lưu lại để kiểm toán. Với trạng thái kẹt, job dọn dẹp phải hỏi lại đối tác bằng API tra cứu trước khi kết luận, tuyệt đối không tự chuyển FAILED theo thời gian."*

---

## Phần 9: Data contracts và schema evolution giữa các service

Phần này chỉ nhắc ngắn, vì chi tiết về Schema Registry và các chế độ tương thích nằm ở [03-kafka-nang-cao-van-hanh.md](03-kafka-nang-cao-van-hanh.md).

**Bài toán**: `order-service` đổi trường `total` (số) thành object `{amount, currency}` và deploy. Ba service khác đang đọc topic `order-events`, bao gồm projector của read model, đồng loạt lỗi deserialize. Tệ hơn: các event cũ vẫn nằm trong topic, nên lần rebuild read model sau này (Phần 3) phải đọc được **cả hai định dạng**.

**Data contract** là thỏa thuận tường minh về schema của event/API giữa bên phát và bên nhận: trường nào, kiểu gì, bắt buộc hay không, ý nghĩa nghiệp vụ, và quy tắc thay đổi. Các nguyên tắc cốt lõi:
- **Chỉ thay đổi theo hướng tương thích**: thêm trường mới có giá trị mặc định, không xóa hay đổi kiểu trường cũ. Khi cần thay đổi phá vỡ, tạo **topic mới** hoặc **phiên bản event mới** (`OrderCreated.v2`) và chạy song song một thời gian.
- **Consumer phải "khoan dung"** (tolerant reader): bỏ qua trường lạ, có giá trị mặc định cho trường thiếu. Với Jackson, `FAIL_ON_UNKNOWN_PROPERTIES = false` (Spring Boot đã tắt sẵn cho `ObjectMapper` mà nó cấu hình).
- **Kiểm tra tự động**: Schema Registry (Avro/Protobuf) từ chối schema không tương thích ngay khi đăng ký; hoặc consumer-driven contract test (Spring Cloud Contract, Pact) chạy trong CI.
- **Event là API công khai**: đừng publish nguyên entity JPA ra topic. Mỗi lần đổi một cột DB sẽ thành thay đổi phá vỡ cho mọi consumer.

> **Khi phỏng vấn, trả lời gọn như sau:** *"Event giữa các service là một API công khai nên tôi quản lý bằng data contract: schema tường minh, chỉ thay đổi tương thích như thêm trường có mặc định, consumer bỏ qua trường lạ, và Schema Registry hoặc contract test chặn thay đổi phá vỡ ngay trong CI. Thay đổi phá vỡ thì làm topic hoặc phiên bản event mới chạy song song. Điều này đặc biệt quan trọng với read model, vì khi rebuild phải đọc được event cũ nằm trong topic từ nhiều năm trước."*

---

## Phần 10: Case study thực tế

Các case study dưới đây đều có bài viết gốc công khai (link ở phần Tài liệu tham khảo). Khi kể trong phỏng vấn, hãy nói đúng những gì bài viết mô tả, đừng thêm số liệu không chắc chắn.

### 10.1. Facebook — "Scaling Memcache at Facebook" (NSDI 2013)

**Bối cảnh**: Facebook dùng memcached làm cache-aside khổng lồ phía trước MySQL, phục vụ hàng tỷ request mỗi giây. Hai vấn đề đúng như Phần 4 và Phần 5: **stale set** (một client ghi giá trị cũ vào cache sau khi đã có invalidation) và **thundering herd** (một key nóng bị xóa, nhiều client cùng đi DB).

**Giải pháp: lease**. Khi client miss cache, memcached trao cho nó một **lease token** 64 bit gắn với key đó. Client đọc DB xong phải gửi kèm token khi set. Nếu trong lúc đó key bị xóa (vì dữ liệu đổi), memcached **vô hiệu hóa token**, và lệnh set mang token cũ bị từ chối. Đây chính là lời giải cho race ở 4.2: reader chậm không thể ghi đè giá trị cũ sau invalidation.

Lease cũng chống thundering herd: memcached chỉ phát token cho một key **tối đa một lần mỗi 10 giây**; các client khác miss trong khoảng đó được báo "chờ một chút rồi thử lại", và đến lúc thử lại thì thường client đầu đã nạp xong. Bài báo báo cáo cơ chế này giảm tốc độ truy vấn DB lúc đỉnh từ khoảng 17K/s xuống khoảng 1,3K/s cho tập key được đo. Ngoài ra, bài báo còn mô tả **mcsqueal**, daemon đọc commit log của MySQL để phát lệnh xóa cache, chính là "invalidation qua CDC" ở 4.6.

**Bài học khi kể**: lease = version token do cache cấp + single-flight ở mức cache server.

### 10.2. Instagram — sharding PostgreSQL bằng logical shard

Bài "Sharding & IDs at Instagram" (2012) mô tả: dữ liệu được chia thành **vài nghìn shard logic**, ánh xạ vào **ít shard vật lý** hơn nhiều; mỗi shard logic là một schema PostgreSQL. ID 64 bit được sinh **ngay trong PostgreSQL** bằng hàm PL/pgSQL, gồm 41 bit thời gian tính bằng mili giây (từ một epoch tự chọn), 13 bit id shard logic, 10 bit sequence (mod 1024, tức tối đa 1024 ID mỗi shard mỗi mili giây). Kết quả: ID sắp xếp được theo thời gian, biết ngay shard từ ID, không cần dịch vụ sinh ID riêng. Đây là ví dụ kinh điển cho Phần 7.3.

### 10.3. Discord — từ MongoDB tới Cassandra tới ScyllaDB

- **2017**, bài "How Discord Stores Billions of Messages": chuyển tin nhắn từ MongoDB sang Cassandra. Partition key là `(channel_id, bucket)`, trong đó bucket là một **cửa sổ thời gian cố định**, để một kênh hoạt động nhiều năm không tạo ra một partition khổng lồ. Đây là ví dụ đẹp về chọn shard key ghép với thời gian.
- **2023**, bài "How Discord Stores Trillions of Messages": cụm Cassandra đã lên 177 node chứa hàng nghìn tỷ tin nhắn, gặp vấn đề **hot partition** (một kênh/server lớn bị đọc dồn dập) và GC pause của JVM gây latency đuôi cao. Discord chuyển sang **ScyllaDB** (tương thích Cassandra, viết bằng C++, không có GC), và quan trọng không kém là xây các **data service** viết bằng Rust đứng giữa API và database, làm **request coalescing**: nhiều người cùng đọc một kênh thì chỉ một truy vấn xuống DB. Theo các nguồn đưa tin (InfoQ, ScyllaDB), cụm lớn nhất giảm từ 177 node Cassandra xuống 72 node ScyllaDB, và việc migrate dữ liệu mất khoảng 9 ngày.

**Bài học**: hot partition không được giải chỉ bằng đổi DB; lớp coalescing (Phần 5.2) mới là thứ bảo vệ DB khỏi các kênh nóng.

### 10.4. Uber — Schemaless

Bài "Designing Schemaless, Uber Engineering's Scalable Datastore Using MySQL" (2016) mô tả một datastore Uber tự xây **trên nền MySQL** khi PostgreSQL ban đầu không còn đáp ứng tăng trưởng dữ liệu chuyến đi. Schemaless là một kho append-only: mỗi "cell" được xác định bởi (row key, column name, ref key) và **không bao giờ bị sửa**, chỉ thêm phiên bản mới. Dữ liệu được shard cố định trên nhiều MySQL instance, và có cơ chế **trigger** để các service khác phản ứng với thay đổi, một dạng event stream từ chính kho dữ liệu. Bài học: dùng MySQL như một storage engine đơn giản, đẩy phức tạp (sharding, bất biến, thông báo thay đổi) lên lớp trên.

### 10.5. Netflix — EVCache

**EVCache** (Ephemeral Volatile Cache) là lớp cache phân tán của Netflix xây trên memcached, đã open-source. Điểm đáng nhớ: client tự **nhân bản ghi sang nhiều availability zone** và đọc ưu tiên từ zone gần nhất, nên mất một zone thì cache vẫn còn ở zone khác, tránh avalanche đổ dồn về các dịch vụ gốc. Đây là ví dụ cho việc coi cache là hạ tầng quan trọng phải có HA, không chỉ là "tối ưu thêm".

### 10.6. Shopify — pods và Ghostferry

Bài "A Pods Architecture To Allow Shopify To Scale" mô tả: Shopify chia nền tảng thành các **pod**, mỗi pod là một bộ datastore **độc lập hoàn toàn** (MySQL, Redis, memcached) chứa một tập shop; không có giao tiếp chéo giữa các pod, nên sự cố một pod không lan ra toàn hệ thống. Đây là sharding theo tenant (shop). Để cân bằng tải, Shopify di chuyển shop giữa các pod bằng **Ghostferry** (open-source): copy dữ liệu của một shop theo lô, đồng thời đọc binlog để bắt kịp thay đổi, rồi dừng ghi rất ngắn để cutover. Chính là quy trình "di chuyển shard logic" ở 7.3 làm ở cấp tenant.

### 10.7. YouTube — Vitess

Vitess được YouTube phát triển để scale MySQL khi lượng dữ liệu và kết nối vượt khả năng của sharding thủ công trong ứng dụng; sau đó open-source, và hiện là dự án graduated của CNCF, được Slack, GitHub và nhiều công ty khác dùng. Điểm cốt lõi để kể: ứng dụng thấy một "MySQL ảo" qua VTGate, còn sharding, resharding trực tuyến, connection pooling được Vitess lo.

### 10.8. Stripe và Airbnb — đối soát và idempotency trong thanh toán

Xem Phần 8.7. Khi kể, tóm gọn: Stripe biến đối soát thành một hệ thống sổ cái bất biến ghi kép để kiểm chứng mọi dòng tiền; Airbnb đầu tư vào idempotency (Orpheus) để giảm số lệch ngay từ đầu. Hai lớp này bổ sung cho nhau: **phòng ngừa** (idempotency) và **phát hiện** (reconciliation).

> **Khi phỏng vấn, trả lời gọn như sau:** *"Tôi hay lấy ba ví dụ. Facebook dùng lease trong memcache: token cấp khi miss, bị vô hiệu khi key bị xóa nên chặn stale set, và chỉ cấp mỗi 10 giây một lần nên chặn thundering herd. Instagram dùng hàng nghìn shard logic trên ít server PostgreSQL và nhúng shard id vào ID 64 bit, nên resharding chỉ là di chuyển schema. Discord chọn partition key là kênh cộng bucket thời gian để tránh partition khổng lồ, và khi gặp hot partition thì thêm lớp request coalescing trước DB khi chuyển sang ScyllaDB."*

---

## Góc nhìn từ .NET

Nếu bạn đến từ .NET, phần lớn khái niệm trong file này giống nhau, chỉ khác tên thư viện:

- **Cache trong process**: `IMemoryCache` của .NET tương ứng Caffeine (hoặc `ConcurrentMapCache` đơn giản) bên Java. Khác biệt quan trọng: `IMemoryCache` mặc định **không giới hạn kích thước** trừ khi bạn đặt `SizeLimit` và khai báo `Size` cho từng entry, còn Caffeine bạn nên luôn đặt `maximumSize`. `GetOrCreateAsync` của `IMemoryCache` **không** chống stampede; Caffeine `LoadingCache.get` thì có.
- **Cache phân tán**: `IDistributedCache` (với Redis: `AddStackExchangeRedisCache`) tương ứng `RedisCacheManager` của Spring. Cả hai đều là API thấp, cần tự lo serialization.
- **HybridCache (.NET 9)**: gom L1 (in-memory) + L2 (distributed) + chống stampede + tag-based invalidation vào một API. Bên Java **chưa có tương đương chính thức trong Spring**; bạn tự ghép Caffeine + Redis như Phần 5.5, hoặc dùng thư viện bên thứ ba. Đây là điểm hay được hỏi khi ứng viên nói mình từ .NET sang.
- **Sau commit thì xóa cache**: bên EF Core bạn có thể dùng `SaveChangesInterceptor.SavedChangesAsync` hoặc gọi sau `SaveChangesAsync()`/`transaction.CommitAsync()`. Bên Spring là `@TransactionalEventListener(phase = AFTER_COMMIT)`.
- **Consumer Kafka**: thư viện `Confluent.Kafka` trên .NET không có sẵn "error handler + DLT" như Spring Kafka; bạn thường tự viết vòng lặp retry và publish sang DLT, hoặc dùng MassTransit/KafkaFlow. Bên Spring, `DefaultErrorHandler` + `DeadLetterPublishingRecoverer` có sẵn nhưng **mặc định bỏ qua bản ghi sau khi hết retry**, cần cấu hình lại.
- **Sharding**: EF Core không có sharding tích hợp; thường dùng nhiều `DbContext` với connection string chọn theo tenant. Bên Java tương đương là `AbstractRoutingDataSource`, hoặc ShardingSphere-JDBC cho sharding trong suốt ở tầng JDBC.
- **Partitioning PostgreSQL**: hoàn toàn ở tầng DB, Npgsql/EF Core và Hibernate đều không cần biết.
- **Job đối soát**: Hangfire/Quartz.NET bên .NET tương ứng `@Scheduled` + ShedLock, hoặc Spring Batch cho đối soát khối lượng lớn (đọc file theo chunk, có restart).

---

## Câu hỏi phỏng vấn thường gặp

### Cơ bản

**Q1. Database per service gây ra vấn đề gì với truy vấn? Có những cách nào để giải quyết?**
<details><summary>Đáp án</summary>

Mỗi service sở hữu DB riêng nên không còn JOIN được dữ liệu của nhiều service trong một câu SQL. Có hai pattern chính: API composition (một composer gọi các service rồi ghép kết quả) và read model/CQRS view (một service riêng nghe event và dựng sẵn dữ liệu đã ghép trong một kho phù hợp như Elasticsearch).

API composition hợp với trang chi tiết một đối tượng; read model hợp với tìm kiếm, lọc, phân trang trên dữ liệu nhiều service, đổi lại eventual consistency. Đọc thẳng DB của service khác là cách sai vì tạo hợp đồng ngầm. Xem Phần 1.

Điểm cộng: nêu được vì sao API composition hỏng với bộ lọc thuộc service khác (không biết phải lấy bao nhiêu bản ghi để đủ một trang), và độ khả dụng là tích của các service.

</details>

**Q2. Write-behind khác write-through thế nào? Khi nào không được dùng write-behind?**
<details><summary>Đáp án</summary>

Write-through ghi cache và DB đồng bộ rồi mới trả kết quả; write-behind ghi cache, trả kết quả ngay, rồi ghi DB bất đồng bộ theo lô. Write-behind ghi nhanh hơn và gom được nhiều lần ghi, nhưng nếu cache hoặc process chết trước khi flush thì mất các thay đổi mà client đã được báo thành công.

Không dùng write-behind cho dữ liệu tiền tệ, số dư, đơn hàng, trừ khi có journal bền được ghi đồng bộ trước khi trả kết quả (lúc đó DB chỉ là bản sao trễ). Dùng được cho bộ đếm view, last-seen. Xem Phần 4.1 và Phần 6.

Điểm cộng: phân biệt "nơi giữ sự thật" với "nơi được cập nhật trễ".

</details>

**Q3. Cache penetration, stampede, avalanche khác nhau thế nào?**
<details><summary>Đáp án</summary>

Stampede: một key nóng hết hạn, nhiều request cùng miss và cùng đi DB. Penetration: request cho key không tồn tại nên luôn miss. Avalanche: nhiều key hết hạn cùng lúc hoặc cụm cache sập.

Chống stampede bằng single-flight, stale-while-revalidate, XFetch; penetration bằng bloom filter và cache null TTL ngắn; avalanche bằng TTL jitter, cache HA, L1 làm đệm và circuit breaker trước DB. Xem Phần 5.

Điểm cộng: nói được cache null không chặn được bot gửi id ngẫu nhiên khác nhau, nên cần bloom filter.

</details>

**Q4. Vì sao nên xóa dữ liệu cũ bằng drop partition thay vì DELETE?**
<details><summary>Đáp án</summary>

`DELETE` hàng chục triệu dòng chạy lâu, sinh nhiều WAL làm replica trễ, để lại dead tuple khiến bảng phình và autovacuum làm việc nặng. Drop (hoặc detach rồi drop) một partition là thao tác metadata gần như tức thời, giải phóng đĩa ngay, không sinh dead tuple.

Điều kiện: bảng được partition theo cột thời gian đúng với tiêu chí xóa, khóa chính chứa cột partition, và có job tạo partition trước. Xem Phần 7.6.

Điểm cộng: nhắc `DETACH PARTITION ... CONCURRENTLY` (PostgreSQL 14+) và pg_partman.

</details>

### Trung cấp

**Q5. Mô tả race condition của cache-aside và cách giảm.**
<details><summary>Đáp án</summary>

Reader miss cache, đọc DB được bản cũ, bị chậm; trong lúc đó writer cập nhật DB, commit và xóa cache (đang trống); reader tỉnh dậy ghi bản cũ vào cache, sai tới hết TTL. Biến thể phổ biến hơn là xóa cache trước khi transaction commit.

Cách giảm: luôn xóa sau commit (`@TransactionalEventListener(AFTER_COMMIT)`); delayed double delete; set-if-newer theo version bằng Lua; invalidation qua CDC để chỉ thấy dữ liệu đã commit và không bỏ sót đường ghi; TTL làm lưới an toàn. Facebook giải bằng lease. Xem Phần 4.

Điểm cộng: vẽ được timeline và giải thích vì sao delayed double delete chỉ giảm xác suất.

</details>

**Q6. `refreshAfterWrite` và `expireAfterWrite` của Caffeine khác nhau thế nào?**
<details><summary>Đáp án</summary>

`expireAfterWrite` xóa entry sau một khoảng thời gian; request sau đó phải chờ nạp lại. `refreshAfterWrite` đánh dấu entry đủ điều kiện làm mới; request đầu tiên chạm vào nó sau mốc này nhận giá trị cũ ngay và kích hoạt nạp lại bất đồng bộ.

Kết hợp cả hai cho stale-while-revalidate: refresh 30 giây, expire 5 phút. Khi DB lỗi, lần refresh thất bại thì giá trị cũ được giữ tới mốc expire. `refreshAfterWrite` cần một `CacheLoader`. Xem Phần 5.4.

Điểm cộng: nói được refresh chỉ xảy ra khi có người đọc, không phải job định kỳ.

</details>

**Q7. Projector của read model nhận event trùng và event đến sai thứ tự. Bạn xử lý thế nào?**
<details><summary>Đáp án</summary>

Trước hết gửi event với key là aggregate id để mọi event của cùng đối tượng vào cùng partition. Sau đó làm projector idempotent theo version: event mang version tăng dần, projector chỉ cập nhật nếu version mới lớn hơn version đang lưu (điều kiện trong câu update hoặc upsert).

Nếu event mang trạng thái đầy đủ (event-carried state transfer) thì mất hay đảo một event cũng tự được chữa bởi event sau. Xem Phần 2.3 và 2.5.

Điểm cộng: chỉ ra rằng key đúng là điều kiện cần, version là điều kiện đủ, vì replay DLT hay nhiều topic nguồn vẫn có thể đảo thứ tự.

</details>

**Q8. Làm sao đảm bảo người dùng thấy ngay thay đổi của chính họ khi read model trễ?**
<details><summary>Đáp án</summary>

Read-your-writes chỉ cần cho chính người vừa ghi. Ba cách: trả dữ liệu từ write side trong response (hoặc định tuyến đọc của user đó về write side trong vài giây); UI optimistic; version token: response của lệnh ghi trả version, client gửi kèm khi đọc, read side chờ ngắn hoặc fallback write side nếu read model chưa đủ mới.

Xem Phần 3.4.

Điểm cộng: nói được version token chỉ làm tăng tải write side cho đúng những request cần.

</details>

**Q9. Logical shard là gì và vì sao nó làm resharding dễ hơn?**
<details><summary>Đáp án</summary>

Chia dữ liệu thành rất nhiều shard logic cố định (ví dụ 4096) bằng `hash(key) % 4096`, rồi dùng bảng ánh xạ để đặt nhiều shard logic vào một server vật lý. Công thức key → shard logic không bao giờ đổi.

Khi thêm server, chỉ cần di chuyển nguyên khối một số shard logic (bằng replication) rồi cập nhật bảng ánh xạ, thay vì tính lại `% N` và di chuyển một nửa dữ liệu. Instagram làm vậy với schema PostgreSQL; Redis Cluster với 16384 slot; Vitess với dải keyspace ID. Xem Phần 7.3.

Điểm cộng: nhắc Instagram nhúng shard id vào ID 64 bit.

</details>

### Senior

**Q10. Thiết kế màn hình "Tra cứu đơn" cho CSKH với dữ liệu từ order, customer, shipping, payment; 200 triệu đơn; yêu cầu lọc tự do và dữ liệu trễ không quá 5 giây.**
<details><summary>Đáp án</summary>

Dựng read model trong Elasticsearch do `order-query-service` sở hữu. Bốn service phát event qua outbox, event-carried state transfer, key là `orderId` (event khách hàng key là `customerId`; projector cập nhật mọi đơn của khách bằng `update_by_query` hoặc lưu khách thành document riêng và denormalize trường cần lọc). Projector idempotent theo version, retry có backoff rồi DLT kèm alert. Topic nguồn là compacted để rebuild.

Vận hành: alias `order_view` trỏ tới index có version để rebuild blue/green; metric lag và độ trễ end-to-end với alert khi vượt 5 giây; job đối soát mẫu mỗi giờ so 1.000 đơn ngẫu nhiên với service gốc. Trang chi tiết một đơn dùng API composition để luôn mới. Sau khi CSKH sửa đơn, dùng version token để thấy ngay thay đổi. Xem Phần 1, 2, 3.

Điểm cộng: tính dung lượng index, chiến lược shard của Elasticsearch, và nêu rõ dữ liệu nhạy cảm (số điện thoại) cần che hoặc không đưa vào read model.

</details>

**Q11. Trang sản phẩm flash sale: 40.000 rps vào một sản phẩm, 20 instance, Redis Cluster, giá đổi đúng 12:00. Thiết kế cache.**
<details><summary>Đáp án</summary>

Hai tầng: L1 Caffeine trên mỗi instance, TTL 1–2 giây, `maximumSize`, tự gộp lần nạp; L2 Redis TTL có jitter. Redis chỉ nhận khoảng 10–20 rps cho key đó. Có thể replicate key thành N bản nếu L1 chưa đủ.

Giá đổi lúc 12:00: không dựa vào invalidation đúng giờ mà đưa thời điểm hiệu lực vào dữ liệu (giá khuyến mãi có `validFrom`, client hoặc server tự chọn giá theo thời gian), warm cache trước. Invalidation sau commit, phát qua pub/sub để xóa L1, TTL ngắn làm lưới an toàn. Stale-while-revalidate để không request nào chờ DB. Ở bước thanh toán luôn đọc giá và tồn kho từ nguồn sự thật, không từ cache. Xem Phần 4, 5.

Điểm cộng: tính băng thông (kích thước value × rps) để chứng minh vì sao cần L1, và nêu tồn kho flash sale cần cơ chế riêng (trừ nguyên tử trong Redis bằng Lua, đối soát với DB).

</details>

**Q12. Ví điện tử nạp tiền qua ngân hàng: thỉnh thoảng ngân hàng trừ tiền khách nhưng ví không cộng. Thiết kế để không bao giờ "mất tiền" của khách.**
<details><summary>Đáp án</summary>

Ba lớp. Phòng ngừa: mỗi giao dịch có mã tham chiếu duy nhất gửi cho ngân hàng, mọi thao tác cộng tiền idempotent theo mã này, callback và kết quả xử lý qua inbox. Khi timeout thì để PENDING, không kết luận FAILED.

Phát hiện gần thời gian thực: job sweeper quét PENDING quá 5 phút, gọi API tra cứu của ngân hàng rồi mới hoàn tất hoặc thất bại; quá 24 giờ thì alert cho người. Phát hiện cuối ngày: đối soát với file sao kê theo mã tham chiếu, phân loại lệch, tự động xử lý PENDING mà ngân hàng báo thành công, còn lệch số tiền và thiếu phía nội bộ thì chuyển vận hành, lưu bảng break để kiểm toán. Có metric số break mỗi ngày. Xem Phần 8.

Điểm cộng: nhắc cửa sổ thời gian ±15 phút quanh nửa đêm, và nguyên tắc "không bao giờ tự chuyển FAILED theo thời gian".

</details>

**Q13. Bảng giao dịch tăng 30 triệu dòng/ngày, PostgreSQL ghi đã sát giới hạn. Lộ trình của bạn?**
<details><summary>Đáp án</summary>

Bước 1: partition theo ngày để truy vấn có pruning, xóa dữ liệu cũ bằng drop partition, archive sang kho rẻ. Đọc chuyển sang replica và read model. Bước 2: giảm tải ghi bằng gom lô, bỏ index thừa. Bước 3: khi vẫn chạm giới hạn ghi thì sharding theo `account_id` (co-location số dư và giao dịch) với shard logic ánh xạ vào shard vật lý, ưu tiên Citus hoặc Vitess thay vì tự viết.

Đi kèm: ID toàn cục (Snowflake/UUIDv7), chuyển tiền xuyên shard bằng saga + đối soát, truy vấn xuyên shard đẩy sang warehouse qua CDC, xử lý hot shard bằng cô lập hoặc sub-account. Xem Phần 7.

Điểm cộng: nói rõ partitioning không tăng khả năng ghi của một primary, chỉ sharding mới làm được.

</details>

**Q14. Một service khớp lệnh cần latency dưới 1 ms. Bạn lưu state thế nào và khởi động lại ra sao?**
<details><summary>Đáp án</summary>

State trong RAM, một thread nghiệp vụ duy nhất, không lock. Lệnh đầu vào ghi bền vào journal (Kafka `acks=all` hoặc file có fsync) trước khi trả kết quả. Snapshot định kỳ kèm offset; DB cập nhật write-behind theo lô, idempotent theo version.

Khởi động: nạp snapshot, replay journal từ offset sau snapshot, logic tất định (thời gian lấy từ lệnh). Giảm downtime bằng hot standby cũng đọc journal. Giới hạn: RAM một máy (partition theo mã chứng khoán), GC (ZGC), độ phức tạp vận hành. Xem Phần 6.

Điểm cộng: nhắc LMAX architecture và Disruptor; giải thích vì sao gọi `System.currentTimeMillis()` trong logic làm replay sai.

</details>

---

## Bẫy thường gặp & câu hỏi follow-up

**1. "Tôi catch exception trong listener và log lại cho an toàn."**
- *Sai*: bắt mọi exception trong `@KafkaListener` để consumer "không bị kẹt".
- *Vì sao sai*: listener trả về bình thường nên offset được commit, event bị mất vĩnh viễn, read model lệch âm thầm.
- *Đúng*: để exception lan ra, cấu hình `DefaultErrorHandler` với backoff và `DeadLetterPublishingRecoverer`, alert trên DLT.

**2. "DefaultErrorHandler mặc định thì không mất message."**
- *Sai*: tin rằng Spring Kafka mặc định giữ message lỗi lại mãi.
- *Vì sao sai*: mặc định sau khi hết số lần thử nó log lỗi và bỏ qua bản ghi.
- *Đúng*: luôn cấu hình recoverer (DLT) tường minh và kiểm thử kịch bản lỗi.

**3. "Cập nhật cache khi ghi thì luôn mới hơn xóa cache."**
- *Sai*: ghi DB xong `SET` giá trị mới vào cache.
- *Vì sao sai*: hai writer đồng thời có thể set cache ngược thứ tự commit, cache giữ bản cũ tới hết TTL.
- *Đúng*: xóa sau commit; nếu muốn cập nhật thì dùng set-if-newer theo version.

**4. "@CacheEvict cùng @Transactional là đủ."**
- *Sai*: đặt hai annotation lên cùng method và tin rằng cache bị xóa sau khi dữ liệu đã lưu.
- *Vì sao sai*: tùy thứ tự advice, việc xóa có thể chạy trước commit; reader nạp lại bản cũ ngay trong khoảng hở.
- *Đúng*: xóa bằng `@TransactionalEventListener(AFTER_COMMIT)` hoặc qua CDC.

**5. "`sync = true` chống được stampede."**
- *Sai*: coi `@Cacheable(sync = true)` là giải pháp toàn diện.
- *Vì sao sai*: nó chỉ khóa trong một JVM; 20 instance vẫn có 20 lần nạp, và request vẫn phải chờ nạp.
- *Đúng*: kết hợp stale-while-revalidate, L1/L2, và nếu cần thì XFetch hoặc lock phân tán.

**6. "Job tự chuyển PENDING quá 30 phút thành FAILED."**
- *Sai*: kết luận thất bại dựa trên thời gian.
- *Vì sao sai*: đối tác có thể đã xử lý thành công; khách mất tiền.
- *Đúng*: hỏi lại nguồn sự thật bằng API tra cứu, chỉ kết luận khi có câu trả lời rõ, quá lâu thì đưa người xử lý.

**7. "Partition bảng là scale được ghi."**
- *Sai*: dùng partitioning để giải giới hạn ghi.
- *Vì sao sai*: mọi partition vẫn nằm trên cùng một primary, giới hạn CPU, I/O, WAL vẫn là của một máy.
- *Đúng*: partitioning giúp quản lý dữ liệu và pruning; muốn scale ghi phải sharding.

**8. "`hash(id) % N` là đủ cho sharding."**
- *Sai*: tính shard trực tiếp theo số server.
- *Vì sao sai*: đổi N thì phần lớn key đổi shard, phải di chuyển phần lớn dữ liệu.
- *Đúng*: shard logic cố định ánh xạ vào server vật lý, hoặc consistent hashing, hoặc dùng Vitess/Citus.

**9. Follow-up "Redis đầy bộ nhớ thì sao?"**
- *Sai*: "Redis tự xóa key cũ."
- *Vì sao sai*: mặc định `noeviction`, Redis từ chối lệnh ghi khi chạm `maxmemory`.
- *Đúng*: cấu hình `allkeys-lfu`/`allkeys-lru` cho Redis làm cache, tách instance cho dữ liệu không được mất, giới hạn kích thước collection và đặt TTL.

**10. Follow-up "Read model lệch thì rebuild thế nào nếu topic chỉ giữ 7 ngày?"**
- *Sai*: "Reset offset consumer về đầu là xong."
- *Vì sao sai*: event cũ hơn 7 ngày đã bị xóa; và rebuild tại chỗ làm màn hình trống trong lúc chạy.
- *Đúng*: thiết kế trước nguồn replay (compacted topic với event trạng thái đầy đủ, hoặc snapshot DB), rebuild blue/green vào index mới rồi đổi alias.

---

## Bài tập thực hành

1. **Read model lệch âm thầm**: dựng `order-service` (PostgreSQL) và `order-query-service` (MongoDB) với Kafka bằng Testcontainers. Viết listener nuốt exception, giả lập Mongo lỗi 30 giây (pause container), đếm số đơn lệch. Sau đó sửa bằng `DefaultErrorHandler` + backoff + DLT, chạy lại và chứng minh không còn lệch.
2. **Thứ tự và version**: gửi event không key vào topic 6 partition, consumer concurrency 6, quan sát read model sai trạng thái. Sửa bằng key `orderId` và upsert có điều kiện version như Phần 2.3.
3. **Rebuild blue/green**: với Elasticsearch, dựng `order_view_v1`, rồi viết projector v2 thêm một trường mới, consumer group mới đọc từ đầu topic compacted, đổi alias bằng `_aliases`. Kiểm tra API đọc không lỗi trong suốt quá trình.
4. **Tái hiện race cache-aside**: dùng hai thread và `CountDownLatch` để ép reader chậm ghi bản cũ sau khi writer xóa cache. Sau đó áp dụng lần lượt: xóa sau commit, delayed double delete, set-if-newer bằng Lua; đo số lần cache sai trong 10.000 lần chạy.
5. **Stampede lab**: một endpoint đọc qua cache với loader `Thread.sleep(150)`, bắn 2.000 request đồng thời bằng k6/Gatling khi key vừa hết hạn. Đếm số lần loader chạy với: không bảo vệ, `sync = true`, Caffeine `refreshAfterWrite`, XFetch.
6. **Partition theo ngày**: tạo bảng `transactions` partition theo ngày, nạp 50 triệu dòng giả, so thời gian và lượng WAL (`pg_current_wal_lsn()`) giữa `DELETE` 1 ngày dữ liệu và `DETACH` + `DROP` partition.
7. **Đối soát**: sinh hai file CSV (nội bộ và "ngân hàng") có cài sẵn các loại lệch ở Phần 8.3 và các giao dịch sát nửa đêm. Viết job phân loại break, lưu bảng `recon_break`, và job sweeper cho PENDING với một mock API tra cứu.

---

## Tài liệu tham khảo

- Rajesh Nishtala et al., "Scaling Memcache at Facebook", NSDI 2013: https://www.usenix.org/conference/nsdi13/technical-sessions/presentation/nishtala
- A. Vattani, F. Chierichetti, K. Lowenstein, "Optimal Probabilistic Cache Stampede Prevention", VLDB 2015: https://www.vldb.org/pvldb/vol8/p886-vattani.pdf
- Instagram Engineering, "Sharding & IDs at Instagram": https://instagram-engineering.com/sharding-ids-at-instagram-1cf5a71e5a5c
- Discord, "How Discord Stores Billions of Messages" (2017): https://discord.com/blog/how-discord-stores-billions-of-messages
- Discord, "How Discord Stores Trillions of Messages" (2023): https://discord.com/blog/how-discord-stores-trillions-of-messages
- InfoQ, "Discord Migrates Trillions of Messages from Cassandra to ScyllaDB": https://www.infoq.com/news/2023/06/discord-cassandra-scylladb/
- Uber Engineering, "Designing Schemaless, Uber Engineering's Scalable Datastore Using MySQL": https://www.uber.com/blog/schemaless-part-one-mysql-datastore/
- Netflix EVCache (GitHub): https://github.com/Netflix/EVCache
- Shopify Engineering, "A Pods Architecture To Allow Shopify To Scale": https://shopify.engineering/a-pods-architecture-to-allow-shopify-to-scale
- Shopify Ghostferry (GitHub): https://github.com/Shopify/ghostferry
- Vitess documentation: https://vitess.io/docs/
- Citus documentation: https://docs.citusdata.com/
- PostgreSQL Documentation — Table Partitioning: https://www.postgresql.org/docs/current/ddl-partitioning.html
- Stripe, "Ledger: Stripe's system for tracking and validating money movement": https://stripe.dev/blog/ledger-stripe-system-for-tracking-and-validating-money-movement
- Airbnb Engineering, "Avoiding Double Payments in a Distributed Payments System": https://medium.com/airbnb-engineering/avoiding-double-payments-in-a-distributed-payments-system-2981f6b070bb
- Martin Fowler, "The LMAX Architecture": https://martinfowler.com/articles/lmax.html
- Martin Fowler, "CQRS": https://martinfowler.com/bliki/CQRS.html
- Chris Richardson, microservices.io — API Composition và CQRS: https://microservices.io/patterns/data/api-composition.html , https://microservices.io/patterns/data/cqrs.html
- Spring for Apache Kafka Reference — Error Handling, DeadLetterPublishingRecoverer: https://docs.spring.io/spring-kafka/reference/
- Spring Framework Reference — Cache Abstraction: https://docs.spring.io/spring-framework/reference/integration/cache.html
- Caffeine Wiki — Refresh, Population, Eviction: https://github.com/ben-manes/caffeine/wiki
- Redis Documentation — Key eviction: https://redis.io/docs/latest/develop/reference/eviction/
- Microsoft Learn — HybridCache library in ASP.NET Core: https://learn.microsoft.com/aspnet/core/performance/caching/hybrid
- Sách: Martin Kleppmann, "Designing Data-Intensive Applications" — chương Partitioning và Derived Data
