# 11.2. System Design cho Senior Java Developer

> Mức độ ưu tiên: ⭐⭐⭐ (vòng thiết kế hệ thống gần như bắt buộc ở Senior) — Thời gian ôn đề xuất: 8–12 giờ

## Mục lục

- [Checklist kiến thức cần nắm](#checklist-kiến-thức-cần-nắm)
- [Phần 1: Framework trả lời trong 45 phút](#phần-1-framework-trả-lời-trong-45-phút)
- [Phần 2: Back-of-the-envelope estimation](#phần-2-back-of-the-envelope-estimation)
- [Phần 3: Scalability & Load Balancer](#phần-3-scalability--load-balancer)
- [Phần 4: Caching](#phần-4-caching)
- [Phần 5: CAP, PACELC & consistency models](#phần-5-cap-pacelc--consistency-models)
- [Phần 6: Database scaling](#phần-6-database-scaling)
- [Phần 7: Rate limiting](#phần-7-rate-limiting)
- [Phần 8: Idempotency key, CDN, Message Queue](#phần-8-idempotency-key-cdn-message-queue)
- [Phần 9: Đề thường gặp và lời giải tóm tắt](#phần-9-đề-thường-gặp-và-lời-giải-tóm-tắt)
- [Phần 10: Thiết kế hệ thống chịu 10k TPS với Spring Boot](#phần-10-thiết-kế-hệ-thống-chịu-10k-tps-với-spring-boot)
- [Góc nhìn từ .NET](#góc-nhìn-từ-net)
- [Câu hỏi phỏng vấn thường gặp](#câu-hỏi-phỏng-vấn-thường-gặp)
- [Bẫy thường gặp & câu hỏi follow-up](#bẫy-thường-gặp--câu-hỏi-follow-up)
- [Bài tập thực hành](#bài-tập-thực-hành)
- [Tài liệu tham khảo](#tài-liệu-tham-khảo)

## Checklist kiến thức cần nắm

- [ ] Thuộc framework 7 bước trả lời một đề system design và biết phân bổ thời gian cho buổi 45 phút.
- [ ] Ước lượng nhanh được QPS, dung lượng lưu trữ và băng thông từ số người dùng hoạt động mỗi ngày (DAU), và nhớ các con số latency cơ bản.
- [ ] Giải thích được khác biệt giữa scale dọc và scale ngang, và vì sao ứng dụng phải stateless mới scale ngang được.
- [ ] Phân biệt load balancer L4 và L7, biết các thuật toán phân tải (round robin, least connections, consistent hashing) và cơ chế health check.
- [ ] Mô tả được bốn chiến lược cache: cache-aside, read-through, write-through, write-behind, kèm ưu nhược điểm.
- [ ] Dùng được Spring Cache (`@Cacheable`, `@CachePut`, `@CacheEvict`) với Redis, cấu hình TTL và serialization, và biết bẫy self-invocation.
- [ ] Giải thích được bài toán cache invalidation, cùng ba sự cố cache stampede, penetration, avalanche và cách chống từng loại.
- [ ] Phát biểu CAP theorem đúng nghĩa (không phải "chọn 2 trong 3" máy móc) và giải thích PACELC.
- [ ] Phân biệt các mô hình nhất quán: strong, eventual, causal, read-your-writes, monotonic reads.
- [ ] Mô tả được các kiểu replication (leader-follower, multi-leader, leaderless) và hệ quả của replication lag.
- [ ] Phân biệt partitioning với sharding; biết chọn shard key, nhận diện hot spot, hiểu consistent hashing và bài toán resharding.
- [ ] Giải thích và so sánh được năm thuật toán rate limiting: token bucket, leaky bucket, fixed window, sliding window log, sliding window counter.
- [ ] Thiết kế được cơ chế idempotency key cho API thanh toán.
- [ ] Giải thích CDN, push vs pull, và các cache header.
- [ ] Giải được các đề kinh điển: URL shortener, rate limiter, notification, order/payment, chat.
- [ ] Trình bày được thiết kế 10k TPS với Spring Boot có con số cụ thể: thread và virtual thread, connection pool, DB, cache, xử lý bất đồng bộ.

---

## Phần 1: Framework trả lời trong 45 phút

**Bài toán.** Đề system design thường rất mở: "Thiết kế một URL shortener", "Thiết kế hệ thống chịu 10k TPS". Không có đáp án đúng duy nhất. Ứng viên yếu thường lao vào vẽ ngay một sơ đồ đầy microservices và Kafka, rồi bị interviewer hỏi "hệ thống có bao nhiêu người dùng?" và không trả lời được. Interviewer **không tìm đáp án đúng**; họ đánh giá **cách bạn suy nghĩ**: có làm rõ yêu cầu không, có đưa ra trade-off không, giao tiếp có mạch lạc không, có đào sâu đúng chỗ khó không.

**Ý tưởng.** Đi theo một khung cố định gồm 7 bước. Khung này giúp bạn không quên bước quan trọng, và cho interviewer thấy bạn làm việc có phương pháp.

Các bước, giải thích từng bước:
1. **Requirements (khoảng 5 phút).** Làm rõ **functional requirements** (tính năng cốt lõi, và chủ động thu hẹp phạm vi: "trong buổi này mình tập trung vào tạo link và redirect, bỏ qua quản lý tài khoản") và **non-functional requirements** (yêu cầu phi chức năng: quy mô, latency, availability, consistency, durability).
2. **Estimation (3–5 phút).** Từ DAU tính ra QPS trung bình và đỉnh, tỉ lệ đọc/ghi, dung lượng lưu trữ cho 5 năm, băng thông. Con số này quyết định thiết kế: 100 QPS và 100k QPS là hai bài toán khác hẳn nhau.
3. **API design (3–5 phút).** Các endpoint chính, request/response, có cần idempotency không, phân trang thế nào.
4. **Data model (5 phút).** Các entity và quan hệ, chọn SQL hay NoSQL, khóa chính, index, shard key nếu cần.
5. **High-level design (10 phút).** Vẽ các khối: client, load balancer, service, cache, DB, queue. Đi qua **luồng chính** bằng lời ("người dùng gửi request tạo link, đi qua LB tới service, service sinh code, lưu DB...").
6. **Deep dive (10–15 phút).** Đào sâu 1–2 thành phần khó nhất. Interviewer thường chọn chỗ này; nếu họ không chọn, bạn chủ động đề xuất.
7. **Bottleneck & wrap-up (5 phút).** Chỉ ra **single point of failure** (thành phần mà chết là cả hệ thống chết), hot spot, cách giám sát, hướng mở rộng tương lai.

| Bước | Thời gian | Việc cần làm |
|---|---|---|
| 1. Requirements | 5 phút | Làm rõ tính năng cốt lõi và giới hạn phạm vi; yêu cầu phi chức năng (quy mô, latency, availability, consistency, durability). |
| 2. Estimation | 3–5 phút | Từ DAU tính QPS trung bình và đỉnh, tỉ lệ đọc/ghi, dung lượng 5 năm, băng thông. |
| 3. API design | 3–5 phút | Endpoint chính, request/response, idempotency, phân trang. |
| 4. Data model | 5 phút | Entity, quan hệ, chọn SQL/NoSQL, khóa, index, shard key. |
| 5. High-level design | 10 phút | Vẽ client, LB, service, cache, DB, queue; đi qua luồng chính bằng lời. |
| 6. Deep dive | 10–15 phút | Đào sâu 1–2 thành phần khó nhất (thường interviewer chọn). |
| 7. Bottleneck & wrap-up | 5 phút | Single point of failure, hot spot, giám sát, mở rộng tương lai. |

### 1.1. Câu hỏi làm rõ nên hỏi

Đây là danh sách câu hỏi bạn nên thuộc lòng để mở đầu:
- **Ai là người dùng? Bao nhiêu DAU/MAU? Tốc độ tăng trưởng?** (DAU: daily active users, số người dùng hoạt động mỗi ngày; MAU: theo tháng.)
- **Tính năng nào là bắt buộc trong buổi này?** Hỏi câu này để chủ động thu hẹp phạm vi, tránh ôm đồm.
- **Hệ thống đọc nhiều hay ghi nhiều?** Đọc nhiều thì cache và read replica là trọng tâm; ghi nhiều thì phải nghĩ tới batch, queue, sharding.
- **Yêu cầu latency?** Thường nói theo **p99**: 99% request phải nhanh hơn ngưỡng này. **Availability bao nhiêu?** 99.9% ("ba số 9") tương đương khoảng 8.76 giờ downtime mỗi năm; 99.99% ("bốn số 9") chỉ còn khoảng 52.6 phút mỗi năm. Mỗi số 9 thêm vào làm chi phí tăng đáng kể.
- **Consistency: có chấp nhận dữ liệu cũ vài giây không?** Thanh toán thì không; news feed thì có.
- **Dữ liệu giữ bao lâu? Có yêu cầu đa vùng địa lý không?**

### 1.2. Non-functional requirements — từ khóa

Khi liệt kê yêu cầu phi chức năng, hãy nhớ các từ khóa sau và hiểu nghĩa của chúng:
- **Scalability**: khả năng chịu tải tăng lên bằng cách thêm tài nguyên.
- **Availability**: tỉ lệ thời gian hệ thống phục vụ được.
- **Reliability**: hệ thống chạy đúng, kể cả khi có lỗi thành phần.
- **Latency**: thời gian xử lý một request. **Throughput**: số request xử lý được mỗi giây.
- **Consistency**: mọi người đọc có thấy cùng dữ liệu mới nhất không.
- **Durability**: dữ liệu đã ghi thì không mất.
- **Security**, **observability** (khả năng quan sát: log, metric, trace), **cost**, **maintainability**.

### 1.3. Lời khuyên giao tiếp

- **Nói to suy nghĩ của bạn**, và với mỗi quyết định quan trọng, nêu **ít nhất hai phương án và lý do chọn**. "Tôi có thể dùng hash hoặc counter để sinh code; tôi chọn counter vì không có va chạm."
- **Bắt đầu đơn giản** (một server, một DB), rồi scale dần theo bottleneck. Đừng nhảy ngay vào 20 microservice.
- **Dùng con số để biện minh.** Ví dụ: "10k QPS đọc, một Redis node xử lý được từ hàng chục nghìn tới hơn 100k ops/s tùy lệnh, nên một cụm Redis nhỏ là đủ."
- **Thừa nhận trade-off và rủi ro.** Không có thiết kế hoàn hảo; nói "cách này đánh đổi X lấy Y" cho thấy bạn hiểu sâu.

**Khi phỏng vấn, trả lời gọn như sau** (câu mở đầu cho mọi đề): *"Trước khi vẽ, cho tôi làm rõ vài điểm: người dùng là ai, bao nhiêu DAU, tính năng nào bắt buộc trong buổi này, hệ thống đọc nhiều hay ghi nhiều, yêu cầu latency và availability bao nhiêu, có chấp nhận dữ liệu cũ vài giây không. Sau đó tôi sẽ ước lượng tải, phác API và data model, vẽ kiến trúc tổng thể, rồi đi sâu vào phần khó nhất."*

---

## Phần 2: Back-of-the-envelope estimation

**Bài toán.** "Back-of-the-envelope" nghĩa là tính nhẩm nhanh trên mặt sau phong bì. Mục tiêu không phải chính xác, mà là biết **bậc độ lớn**: hệ thống cần 1 server hay 100 server, dữ liệu là GB hay PB. Con số này dẫn dắt mọi quyết định sau đó, và interviewer đánh giá cao việc bạn tính nhanh, tự tin.

### 2.1. Công thức nhanh

- 1 ngày có 86,400 giây, làm tròn thành **10^5 giây** để tính nhẩm (sai số khoảng 15%, chấp nhận được).
- **QPS trung bình** = số request mỗi ngày ÷ 10^5.
- **QPS đỉnh** ≈ 2–3 lần trung bình, tùy mẫu lưu lượng. Flash sale có thể gấp 10 lần trở lên.
- **Dung lượng** = số bản ghi mỗi ngày × kích thước mỗi bản ghi × 365 × số năm × hệ số replication (thường 3).

**Ví dụ tính từng bước.** Hệ thống có 10 triệu DAU, mỗi người trung bình 20 request đọc và 2 request ghi mỗi ngày.
1. Đọc: 10M × 20 = 200 triệu request/ngày. Chia 10^5 được **2,000 QPS trung bình**, đỉnh khoảng **6,000**.
2. Ghi: 10M × 2 = 20 triệu/ngày, chia 10^5 được **200 QPS**, đỉnh khoảng **600**.
3. Mỗi bản ghi 1 KB: 20 triệu × 1 KB = 20 GB/ngày, nhân 365 được khoảng **7.3 TB/năm** (chưa tính replication).

Kết luận rút ra: tỉ lệ đọc/ghi 10:1 nên cache sẽ hiệu quả; 600 QPS ghi một PostgreSQL tốt xử lý được; 7.3 TB/năm thì sau vài năm cần nghĩ tới partition hoặc archive.

### 2.2. Lũy thừa của 2

Để đổi đơn vị nhanh:

| Lũy thừa | Xấp xỉ |
|---|---|
| 2^10 | 1 nghìn (KB) |
| 2^20 | 1 triệu (MB) |
| 2^30 | 1 tỷ (GB) |
| 2^40 | 1 nghìn tỷ (TB) |

### 2.3. Latency numbers

Bảng dưới đây là **bậc độ lớn**, theo bảng phổ biến của Jeff Dean / Peter Norvig, được cập nhật dần theo phần cứng. Không cần nhớ chính xác, chỉ cần nhớ **tương quan**.

| Thao tác | Xấp xỉ |
|---|---|
| L1 cache reference | ~1 ns |
| Main memory reference | ~100 ns |
| Đọc 1 MB tuần tự từ RAM | bậc chục micro giây |
| SSD random read | ~16–150 µs |
| Round trip trong cùng datacenter | ~0.5 ms |
| Đọc 1 MB tuần tự từ SSD | bậc trăm µs đến 1 ms |
| Disk seek (HDD) | ~10 ms |
| Round trip xuyên lục địa (ví dụ Mỹ ↔ châu Âu) | ~100–150 ms |

Ý nghĩa thực tế:
- Bộ nhớ nhanh hơn mạng **nhiều bậc**. Đó là lý do cache trong RAM (Redis, Caffeine) hiệu quả.
- Một network call trong vòng lặp là thảm họa: 1,000 lần lặp × 0.5 ms = 0.5 giây chỉ để chờ mạng.
- Tránh round trip xuyên vùng địa lý trong luồng đồng bộ: một lần gọi đã mất 100 ms trở lên.

> 💡 **Hình dung đời thường**: nếu đọc L1 cache mất 1 giây, thì đọc RAM mất gần 2 phút, một round trip trong datacenter mất gần 6 ngày, và một round trip xuyên lục địa mất khoảng 3–5 năm.

---

## Phần 3: Scalability & Load Balancer

### 3.1. Vertical vs Horizontal

**Bài toán.** Server của bạn đang chạy 80% CPU và lượng người dùng tiếp tục tăng. Có hai hướng.

**Vertical scaling (scale up)**: thay bằng máy mạnh hơn, nhiều CPU và RAM hơn. Ưu điểm là đơn giản, không phải sửa code. Nhược điểm: phần cứng có giới hạn, chi phí tăng **phi tuyến** (máy gấp đôi sức mạnh thường đắt hơn gấp đôi), và vẫn chỉ có một máy, tức một **single point of failure** (SPOF).

**Horizontal scaling (scale out)**: thêm nhiều máy và chia tải giữa chúng. Gần như không giới hạn và chịu lỗi tốt hơn (một máy chết, các máy khác gánh). Đổi lại phức tạp hơn: ứng dụng phải stateless, cần load balancer, dữ liệu phải phân tán.

| | Vertical (scale up) | Horizontal (scale out) |
|---|---|---|
| Cách làm | Thay máy mạnh hơn (CPU, RAM). | Thêm máy. |
| Giới hạn | Giới hạn phần cứng, chi phí tăng phi tuyến. | Gần như không giới hạn. |
| Độ phức tạp | Thấp, không đổi code. | Cần stateless, load balancer, dữ liệu phân tán. |
| Availability | Một máy là single point of failure. | Chịu lỗi tốt hơn. |

**Thực tế:** scale up DB trước (rẻ về công sức, vì scale ngang DB rất phức tạp), và scale out tầng ứng dụng (dễ, vì ứng dụng có thể làm stateless).

### 3.2. Stateless

**Bài toán.** Bạn có 3 instance sau load balancer. Người dùng đăng nhập ở instance 1, session lưu trong bộ nhớ của instance 1. Request tiếp theo LB gửi sang instance 2, instance 2 không có session, người dùng bị đá ra trang đăng nhập.

**Ý tưởng.** Ứng dụng **stateless** là ứng dụng không giữ trạng thái của người dùng giữa các request trong bộ nhớ hay đĩa của chính nó. Khi đó **request bất kỳ được phục vụ bởi instance bất kỳ**, và bạn thêm hay bớt instance tự do mà không mất gì.

Cách đạt stateless trong Spring:
- **Session**: không lưu trong `HttpSession` bộ nhớ. Dùng **JWT** (trạng thái nằm trong token phía client), hoặc **Spring Session** với Redis (session lưu ở Redis dùng chung).
- **File upload**: không lưu trên disk local của instance. Dùng **object storage** như S3 hoặc MinIO.
- **Cache cục bộ** không được là nguồn sự thật; nó chỉ là bản sao, chấp nhận có thể lệch giữa các instance.
- **Scheduled job** chỉ nên chạy trên một node: dùng **ShedLock** để các instance tranh một khóa trong DB, chỉ instance giành được khóa mới chạy.
- **Sticky session** (LB luôn gửi một người dùng tới cùng một instance) chỉ là giải pháp tạm: tải phân phối lệch, và khi node chết thì người dùng trên node đó mất session.

> 💡 **Liên hệ .NET**: tương tự ASP.NET Core dùng `IDistributedCache` để lưu session, và cần cấu hình Data Protection key dùng chung khi chạy nhiều instance.

### 3.3. Load Balancer

**Load balancer (LB)** đứng trước các instance và chia request cho chúng. Có hai loại chính, phân biệt theo tầng trong mô hình mạng OSI mà LB "hiểu" được.

**L4 (tầng transport)** chỉ nhìn vào IP và port (tầng TCP/UDP). Nó không mở gói tin HTTP ra xem, nên **rất nhanh**, nhưng không thể định tuyến theo URL. Ví dụ: AWS NLB, LVS.

**L7 (tầng application)** hiểu HTTP: nhìn được URL, header, cookie, method. Nhờ vậy nó làm được nhiều việc: định tuyến theo path (`/api/orders` tới order service), **SSL termination** (giải mã HTTPS tại LB để các service phía sau không phải làm), rewrite URL, rate limit, xác thực. Đổi lại tốn tài nguyên hơn vì phải parse HTTP. Ví dụ: AWS ALB, NGINX, HAProxy (làm được cả L4 và L7), Envoy, Spring Cloud Gateway.

| | L4 (transport) | L7 (application) |
|---|---|---|
| Quyết định dựa trên | IP, port. | URL, header, cookie, method. |
| Hiệu năng | Rất cao. | Thấp hơn vì phải parse HTTP. |
| Tính năng | Đơn giản. | Routing theo path, SSL termination, rewrite, rate limit, auth. |
| Ví dụ | AWS NLB, LVS. | AWS ALB, NGINX, HAProxy (cả L4/L7), Envoy, Spring Cloud Gateway. |

**Thuật toán phân tải:**
- **Round robin / weighted round robin**: lần lượt từng server; có trọng số nếu server mạnh yếu khác nhau.
- **Least connections / least response time**: gửi tới server đang ít kết nối nhất hoặc phản hồi nhanh nhất. Tốt khi thời gian xử lý các request chênh lệch nhiều (round robin có thể dồn nhiều request nặng vào một server).
- **IP hash**: băm IP client để luôn về cùng server (một dạng sticky).
- **Consistent hashing**: dùng khi muốn cùng một key luôn về cùng node (cache, shard) và khi thêm bớt node chỉ xáo trộn ít key. Giải thích kỹ ở Phần 6.3.
- **Power of two choices**: chọn ngẫu nhiên 2 server, rồi gửi tới server ít tải hơn trong hai. Đơn giản mà hiệu quả gần bằng least connections, không cần biết trạng thái toàn bộ cụm.

**Health check.** LB phải biết server nào còn sống:
- **Active**: LB định kỳ gọi một endpoint, ví dụ `/actuator/health/readiness` của Spring Boot.
- **Passive**: LB quan sát response thật; server trả lỗi liên tục thì bị đánh dấu hỏng.

Bản thân LB cũng không được là SPOF: chạy **active-passive với virtual IP** (một LB chính, một LB dự phòng tiếp quản IP khi LB chính chết), hoặc dùng managed LB của cloud. Với hệ thống đa vùng, dùng **DNS load balancing** (GeoDNS) để người dùng được trỏ tới vùng gần nhất.

**Khi phỏng vấn, trả lời gọn như sau:** *"Tôi scale tầng ứng dụng theo chiều ngang, điều kiện là ứng dụng stateless: session để ở Redis qua Spring Session hoặc dùng JWT, file lên object storage, job định kỳ dùng ShedLock. Phía trước là load balancer L7 để route theo path và terminate TLS, thuật toán least connections nếu request nặng nhẹ chênh lệch, health check gọi readiness endpoint. Database thì scale dọc trước vì scale ngang DB phức tạp hơn nhiều."*

---

## Phần 4: Caching

**Bài toán.** Trang chi tiết sản phẩm được xem 5,000 lần mỗi giây, mỗi lần chạy 3 query vào PostgreSQL. Dữ liệu sản phẩm thì vài giờ mới đổi một lần. Bạn đang bắt DB làm lại cùng một việc 15,000 lần mỗi giây để ra cùng một kết quả.

**Ý tưởng.** **Cache** là nơi lưu tạm kết quả đã tính, đặt ở chỗ đọc nhanh hơn (thường là RAM), để lần sau không phải tính lại. Đổi lại, dữ liệu trong cache có thể **cũ** so với nguồn thật, và toàn bộ cái khó của caching nằm ở việc quản lý độ cũ đó.

> 💡 **Hình dung đời thường**: cache giống **cuốn sổ tay ghi số điện thoại hay gọi**. Thay vì mỗi lần lại tra danh bạ dày (database), bạn ghi sẵn vài số hay dùng vào sổ. Nhanh hơn nhiều, nhưng nếu bạn bè đổi số mà bạn không sửa sổ thì sẽ gọi nhầm.

### 4.1. Các tầng cache

Một request có thể gặp cache ở nhiều tầng, từ gần người dùng nhất tới gần DB nhất:

```
Browser cache → CDN → API Gateway cache → Application local cache (Caffeine) → Distributed cache (Redis) → DB buffer pool
```

Hai tầng mà dev Java trực tiếp làm việc:
- **Local cache (in-process)**, ví dụ **Caffeine**: cache nằm ngay trong heap của JVM. Nhanh nhất vì không qua mạng. Nhưng mỗi instance có một bản riêng, nên các instance có thể không nhất quán với nhau, và nó tốn heap.
- **Distributed cache**, ví dụ **Redis**: một cụm server cache dùng chung cho mọi instance. Mọi instance thấy cùng dữ liệu. Phải qua mạng, nhưng vẫn nhanh (dưới 1 ms trong cùng datacenter).
- **Two-level cache** (L1 Caffeine + L2 Redis): đọc L1 trước, miss thì đọc Redis, miss nữa mới vào DB. Dùng cho những key cực nóng để giảm tải cho Redis. Khó khăn là invalidation L1 trên mọi instance; thường giải quyết bằng Redis pub/sub (khi dữ liệu đổi, phát một message để mọi instance xóa L1).

### 4.2. Bốn chiến lược

Chiến lược cache trả lời câu hỏi: **ai** đọc ghi cache, **khi nào**, và cache với DB đồng bộ với nhau thế nào.

**Cache-aside (lazy loading)** là phổ biến nhất. Ứng dụng tự quản lý cache:

```
Đọc:  app → cache? hit → trả về
                    miss → đọc DB → ghi vào cache (TTL) → trả về
Ghi:  app → ghi DB → XÓA cache (không update)
```

Giải thích luồng:
1. Khi đọc, ứng dụng hỏi cache trước. Có (**hit**) thì trả về luôn.
2. Không có (**miss**) thì đọc DB, ghi kết quả vào cache kèm **TTL** (time-to-live, thời gian sống, hết hạn thì cache tự xóa), rồi trả về.
3. Khi ghi, ứng dụng ghi DB rồi **xóa** key trong cache. Lần đọc sau sẽ miss và nạp lại giá trị mới.

**Vì sao xóa cache thay vì cập nhật cache khi ghi?** Đây là câu hỏi hay gặp. Xét hai request ghi đồng thời cùng một sản phẩm:
1. Request A ghi DB giá = 100.
2. Request B ghi DB giá = 200. DB giờ là 200.
3. Request B cập nhật cache = 200.
4. Request A (chậm hơn một chút) cập nhật cache = 100.

Cache giữ 100, DB là 200, và sai lệch này kéo dài tới khi hết TTL. Nếu thay bằng **xóa** cache, cả hai request đều chỉ xóa, lần đọc sau nạp giá trị đúng từ DB.

Xóa vẫn còn một cửa sổ race nhỏ: một request đọc lấy giá trị cũ từ DB, rồi đúng lúc đó một request ghi cập nhật DB và xóa cache, sau đó request đọc mới ghi giá trị cũ vào cache. Cửa sổ này rất hẹp và được giảm bằng TTL ngắn, hoặc kỹ thuật **delayed double delete** (xóa cache, ghi DB, đợi một chút rồi xóa cache thêm lần nữa).

**Read-through**: ứng dụng chỉ nói chuyện với cache; khi miss, **chính cache** tự nạp dữ liệu từ DB (thông qua một hàm loader được cấu hình sẵn). Ví dụ Caffeine `LoadingCache`. Spring `@Cacheable`, nhìn từ góc độ người gọi method, cũng hoạt động giống read-through.

**Write-through**: khi ghi, ứng dụng ghi vào cache, và cache **đồng bộ** ghi xuống DB trước khi trả về. Dữ liệu trong cache luôn mới. Nhược điểm: ghi chậm hơn (phải ghi hai nơi), và cache chứa cả dữ liệu ít khi được đọc.

**Write-behind (write-back)**: khi ghi, ứng dụng ghi vào cache và **trả về ngay**; cache ghi xuống DB **bất đồng bộ**, gom theo lô (batch). Ghi rất nhanh và giảm số lần ghi DB. Nhưng **có rủi ro mất dữ liệu** nếu cache chết trước khi kịp ghi xuống. Chỉ dùng cho dữ liệu chấp nhận mất một ít như bộ đếm lượt xem, analytics.

| Chiến lược | Độ mới dữ liệu | Hiệu năng đọc | Hiệu năng ghi | Rủi ro |
|---|---|---|---|---|
| Cache-aside | Có thể cũ tới hết TTL. | Tốt sau khi cache đã "ấm". | Bình thường. | Lần miss đầu chậm; có cửa sổ race nhỏ. |
| Read-through | Như cache-aside. | Tốt. | Không áp dụng (chỉ nói về đọc). | Phụ thuộc thư viện cache. |
| Write-through | Luôn mới. | Tốt. | Chậm hơn vì ghi hai nơi. | Cache chứa dữ liệu thừa ít đọc. |
| Write-behind | Mới trong cache. | Tốt. | Rất nhanh. | Mất dữ liệu nếu cache chết trước khi flush. |

### 4.3. Spring Cache

**Spring Cache** là một lớp trừu tượng: bạn đánh annotation lên method, Spring lo việc đọc ghi cache, và bạn chọn nơi lưu (Redis, Caffeine...) bằng cấu hình. Cơ chế bên dưới là **proxy**, giống `@Transactional`: lời gọi đi vào proxy, proxy kiểm tra cache rồi mới quyết định có gọi method thật hay không.

Ba annotation chính:
- **`@Cacheable`**: trước khi chạy method, kiểm tra cache theo key. Có thì trả luôn, **không chạy method**. Không có thì chạy method rồi lưu kết quả.
- **`@CachePut`**: **luôn chạy method**, rồi ghi kết quả vào cache. Dùng khi cập nhật.
- **`@CacheEvict`**: xóa entry khỏi cache (hoặc xóa tất cả với `allEntries = true`).

```java
@SpringBootApplication
@EnableCaching                       // bật cơ chế cache (tạo proxy cho các bean có annotation cache)
public class App { }

@Service
public class ProductService {
    private final ProductRepository repo;
    public ProductService(ProductRepository repo) { this.repo = repo; }

    // Key là #id, entry trong Redis có dạng "products::42". unless: không cache kết quả null
    @Cacheable(cacheNames = "products", key = "#id", unless = "#result == null")
    public ProductDto findById(Long id) {
        return repo.findById(id).map(ProductDto::from).orElse(null);
    }

    // Luôn chạy method và cập nhật cache bằng kết quả trả về
    @CachePut(cacheNames = "products", key = "#result.id()")
    @Transactional
    public ProductDto update(Long id, UpdateProductRequest req) {
        Product p = repo.findById(id).orElseThrow();
        p.apply(req);
        return ProductDto.from(p);
    }

    // Xóa cache; beforeInvocation = false (mặc định): chỉ xóa nếu method không ném exception
    @CacheEvict(cacheNames = "products", key = "#id")
    @Transactional
    public void delete(Long id) { repo.deleteById(id); }

    // sync = true: khi miss, chỉ một thread được load cho cùng key (trong một JVM), giảm stampede cục bộ
    @Cacheable(cacheNames = "hotProducts", key = "#categoryId", sync = true)
    public List<ProductDto> topProducts(Long categoryId) { return List.of(); }
}
```

Kết quả khi chạy: lần đầu gọi `findById(42)`, method chạy và query DB, kết quả lưu vào key `products::42`. Những lần sau trong vòng TTL, method **không chạy**, bạn sẽ không thấy câu SQL nào trong log.

Cấu hình Redis làm nơi lưu cache:

```yaml
spring:
  cache:
    type: redis
    redis:
      time-to-live: 10m           # TTL mặc định cho mọi cache
      cache-null-values: false
  data:
    redis:
      host: redis
      port: 6379
```

Tùy chỉnh TTL riêng cho từng cache và dùng JSON thay cho JDK serialization:

```java
@Configuration
class CacheConfig {
    // TTL khác nhau theo cache + serialize JSON thay vì JDK serialization (mặc định)
    @Bean
    RedisCacheManagerBuilderCustomizer cacheCustomizer() {
        var json = RedisSerializationContext.SerializationPair
                .fromSerializer(new GenericJackson2JsonRedisSerializer());
        return builder -> builder
                .cacheDefaults(RedisCacheConfiguration.defaultCacheConfig()
                        .entryTtl(Duration.ofMinutes(10))
                        .serializeValuesWith(json))
                .withCacheConfiguration("hotProducts",            // cache nóng: TTL ngắn 30 giây
                        RedisCacheConfiguration.defaultCacheConfig()
                                .entryTtl(Duration.ofSeconds(30)).serializeValuesWith(json));
    }
}
```

**Bẫy của Spring Cache** (rất hay bị hỏi):
- **Self-invocation**: gọi `this.findById()` từ một method khác trong cùng class thì không đi qua proxy, nên **không có cache**. Đây là cùng một bẫy với `@Transactional` (xem file `04-spring-core/02-aop-proxy-transaction.md`, Phần 4).
- **Serializer mặc định của Redis là JDK serialization**: class phải implement `Serializable`, dữ liệu trong Redis đọc không được bằng mắt, và khi bạn đổi cấu trúc class thì đọc lại dữ liệu cũ có thể lỗi. Nên cấu hình JSON như trên.
- **`@CacheEvict` kết hợp `@Transactional`**: tùy thứ tự advice, việc xóa cache có thể chạy **trước khi transaction commit**. Trong khoảng hở đó, một request khác miss cache, đọc DB (vẫn là giá trị cũ vì chưa commit), rồi nạp lại giá trị cũ vào cache. Cách xử lý: cho cache manager "biết transaction" để chỉ evict sau commit (`TransactionAwareCacheManagerProxy`, hoặc `RedisCacheManager.builder(...).transactionAware()`), hoặc evict trong một `@TransactionalEventListener(AFTER_COMMIT)`.
- **Cache JPA entity** (thường chứa lazy proxy của Hibernate) sẽ lỗi khi serialize. Hãy cache DTO.
- **`sync = true` chỉ khóa trong một JVM**, không phải khóa phân tán. Với 10 instance, vẫn có thể có 10 lần load đồng thời.
- **Key mặc định** sinh từ tham số. Method không có tham số dùng `SimpleKey.EMPTY`, nên hai method không tham số khác nhau mà dùng chung tên cache sẽ ghi đè lên nhau.

> 💡 **Liên hệ .NET**: Spring Cache tương ứng `IMemoryCache`/`IDistributedCache` của ASP.NET Core, nhưng điểm khác là Spring dùng annotation khai báo, còn .NET thường gọi API tường minh. `HybridCache` (.NET 9) gom L1 + L2 và chống stampede sẵn, tương tự việc bạn tự ghép Caffeine + Redis bên Java.

### 4.4. Cache invalidation

Câu nói nổi tiếng của Phil Karlton: *"There are only two hard things in Computer Science: cache invalidation and naming things."* **Cache invalidation** là bài toán làm cho cache không còn giữ dữ liệu sai sau khi nguồn thật thay đổi. Các chiến lược, từ đơn giản tới phức tạp:
- **TTL**: đơn giản nhất. Chấp nhận dữ liệu cũ tối đa bằng TTL. Là lưới an toàn cho mọi chiến lược khác.
- **Xóa tường minh khi ghi** (explicit eviction), như cache-aside.
- **Invalidation theo sự kiện** (event-driven): service sở hữu dữ liệu phát event (qua Kafka, hoặc qua **CDC**, Change Data Capture, tức đọc log thay đổi của DB), các service khác nghe event và xóa cache tương ứng.
- **Versioned keys**: key kèm số phiên bản như `product:42:v7`. Khi dữ liệu đổi, tăng version lên `v8`; key cũ không ai đọc nữa và tự hết hạn. Không cần xóa.
- **Local cache trên nhiều instance**: broadcast lệnh xóa qua Redis pub/sub, hoặc chấp nhận TTL ngắn.

### 4.5. Cache stampede, penetration, avalanche

Ba sự cố này có tên gần giống nhau nên hay bị nhầm. Cả ba đều có chung hậu quả: **tải dồn thẳng vào DB** khiến DB sập.

**Cache stampede** (còn gọi thundering herd, hoặc hot key expiry). Một key cực nóng, ví dụ trang chủ, được 10,000 request/giây đọc. Đúng lúc key hết hạn, cả 10,000 request cùng miss, và cả 10,000 cùng chạy query nặng vào DB để nạp lại cùng một giá trị.

Cách chống:
- **Mutex/lock khi rebuild**: chỉ một request được nạp lại, các request khác chờ hoặc nhận giá trị cũ.
- `sync = true` của Spring (chỉ có tác dụng trong một JVM).
- **Refresh-ahead / early recompute**: làm mới key **trước khi** nó hết hạn. Thuật toán XFetch làm việc này theo xác suất: càng gần hạn, xác suất một request tự đứng ra làm mới càng cao.
- Với key cực nóng: không đặt TTL, và làm mới chủ động bằng job nền.

**Cache penetration.** Request hỏi một key **không tồn tại** trong DB, thường là tấn công có chủ đích như `GET /products/-1` lặp lại liên tục. Vì DB không có, cache không bao giờ được nạp, nên request nào cũng miss và cũng vào DB.

Cách chống:
- **Cache cả kết quả rỗng/null** với TTL ngắn.
- **Bloom filter**: một cấu trúc dữ liệu rất nhỏ gọn trả lời câu hỏi "key này **chắc chắn không** tồn tại" hoặc "**có thể** tồn tại". Đặt trước cache để chặn ngay các key chắc chắn không có.
- **Validate input** (id âm thì trả 400 ngay).

**Cache avalanche.** **Nhiều key hết hạn cùng lúc** (ví dụ lúc warm-up bạn nạp 1 triệu key cùng TTL 10 phút, 10 phút sau tất cả cùng hết hạn), hoặc cả cụm Redis sập. Toàn bộ tải đổ vào DB.

Cách chống:
- **TTL ngẫu nhiên**: TTL = giá trị cơ bản + một khoảng ngẫu nhiên (**jitter**), để các key hết hạn rải rác.
- **Redis HA** (Sentinel hoặc Cluster).
- **Circuit breaker** và rate limit phía trước DB.
- Local cache làm dự phòng.
- Warm-up có kiểm soát.

| Vấn đề | Mô tả | Giải pháp |
|---|---|---|
| **Stampede** (thundering herd, hot key expiry) | Một key cực nóng hết hạn, hàng nghìn request cùng miss và cùng đánh vào DB. | Lock khi rebuild (một request nạp, các request khác chờ hoặc nhận giá trị cũ); `sync=true` (cục bộ); refresh-ahead/early recompute (XFetch); không đặt TTL cho key cực nóng và làm mới chủ động. |
| **Penetration** | Request cho key không tồn tại (thường là tấn công `id=-1`), luôn miss, luôn vào DB. | Cache giá trị rỗng với TTL ngắn; Bloom filter chặn key chắc chắn không tồn tại; validate input. |
| **Avalanche** | Nhiều key hết hạn cùng lúc hoặc Redis sập, DB bị dồn tải. | TTL ngẫu nhiên (base + jitter); Redis HA (Sentinel/Cluster); circuit breaker + rate limit vào DB; local cache dự phòng; warm-up có kiểm soát. |

Ví dụ code chống stampede bằng khóa phân tán (Redisson) kết hợp double-check và TTL có jitter:

```java
// Chống stampede đơn giản bằng Redisson lock (phân tán) + double-check
public ProductDto getWithLock(Long id) {
    String key = "product:" + id;
    ProductDto cached = redis.get(key);
    if (cached != null) return cached;                       // hit: trả ngay

    RLock lock = redisson.getLock("lock:" + key);
    try {
        // chờ tối đa 200 ms để lấy lock; lock tự nhả sau 5 giây phòng trường hợp node chết
        if (lock.tryLock(200, 5_000, TimeUnit.MILLISECONDS)) {
            try {
                cached = redis.get(key);                 // double-check: có thể thread khác vừa nạp xong
                if (cached != null) return cached;
                ProductDto fresh = loadFromDb(id);
                long ttl = 600 + ThreadLocalRandom.current().nextInt(120);   // 10–12 phút: jitter chống avalanche
                redis.set(key, fresh, Duration.ofSeconds(ttl));
                return fresh;
            } finally { lock.unlock(); }
        }
        return loadFromDb(id);   // không lấy được lock: fallback (hoặc trả stale, hoặc chờ ngắn rồi đọc lại cache)
    } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        throw new IllegalStateException(e);
    }
}
```

Với 10,000 request cùng miss: một request lấy được lock và query DB; những request còn lại hoặc chờ rồi đọc được giá trị vừa nạp ở bước double-check, hoặc hết 200 ms thì fallback. DB chỉ nhận một số ít query thay vì 10,000.

**Khi phỏng vấn, trả lời gọn như sau:** *"Stampede là một key nóng hết hạn và hàng nghìn request cùng nạp lại, chống bằng lock khi rebuild hoặc làm mới trước khi hết hạn. Penetration là request cho key không tồn tại nên luôn miss, chống bằng cache giá trị rỗng TTL ngắn và Bloom filter. Avalanche là nhiều key cùng hết hạn hoặc Redis sập, chống bằng TTL có jitter, Redis HA và circuit breaker bảo vệ DB."*

### 4.6. Redis cần biết cho system design

- **Xử lý lệnh trên một thread** (từ Redis 6 có thêm I/O threads cho phần đọc ghi mạng, nhưng thực thi lệnh vẫn đơn luồng). Hệ quả: một lệnh O(N) như `KEYS *` trên hàng triệu key sẽ **chặn mọi client** khác. Dùng `SCAN` để duyệt từng phần.
- **Cấu trúc dữ liệu**: String, Hash, List, Set, **Sorted Set** (leaderboard, sliding window rate limit), Stream, **HyperLogLog** (đếm số phần tử khác nhau một cách xấp xỉ với rất ít bộ nhớ), Bitmap, Geo.
- **Persistence**: **RDB** (chụp snapshot định kỳ), **AOF** (ghi log mọi lệnh ghi), hoặc kết hợp cả hai.
- **HA**: **Sentinel** (giám sát và tự failover cho mô hình master-replica), **Redis Cluster** (chia dữ liệu thành 16384 hash slot, tự động sharding ra nhiều node).
- **Replication bất đồng bộ**: master trả lời client trước khi replica nhận được dữ liệu, nên khi failover có thể **mất những lần ghi gần nhất**. Đừng coi Redis là nơi lưu dữ liệu không được mất.
- **Eviction policy** khi đầy bộ nhớ: `allkeys-lru`, `volatile-lru`, `allkeys-lfu`, `noeviction`... (LRU: xóa key lâu không dùng nhất; LFU: xóa key ít dùng nhất; `noeviction`: từ chối ghi.)
- **Hot key**: một key quá nóng dồn hết vào một shard. Giải: thêm local cache L1, hoặc nhân bản key thành `key#1..N` rồi đọc ngẫu nhiên một bản.
- **Big key**: value cỡ MB làm chậm mạng và chặn thread xử lý. Giải: chia nhỏ.

---

## Phần 5: CAP, PACELC & consistency models

### 5.1. CAP theorem

**Bài toán.** Bạn có database chạy trên hai node ở hai datacenter, dữ liệu được sao chép qua lại. Đột nhiên đường mạng giữa hai datacenter bị đứt. Mỗi node vẫn sống, vẫn có client gửi request tới. Một client gửi lệnh ghi vào node A. Ngay sau đó một client khác đọc từ node B. Node B nên làm gì?
- **Lựa chọn 1**: từ chối trả lời (hoặc báo lỗi), vì nó không chắc mình có dữ liệu mới nhất. Hệ thống **nhất quán** nhưng **không sẵn sàng**.
- **Lựa chọn 2**: trả về dữ liệu nó đang có, dù có thể cũ. Hệ thống **sẵn sàng** nhưng **không nhất quán**.

Không có lựa chọn thứ ba. Đó chính là nội dung của định lý CAP.

**Phát biểu.** Trong hệ thống phân tán, khi xảy ra **network partition** (P, mạng bị chia cắt khiến các node không liên lạc được với nhau), hệ thống phải chọn một trong hai:
- **Consistency (C)**: mọi lần đọc đều thấy lần ghi mới nhất, hoặc nhận lỗi. Chữ C trong CAP mang nghĩa rất chặt, gọi là **linearizability**.
- **Availability (A)**: mọi request tới một node còn sống đều nhận được response (không phải lỗi), nhưng có thể không phải dữ liệu mới nhất.

**Hiểu đúng** (đây là chỗ phân biệt ứng viên senior):
- **P không phải là một lựa chọn.** Mạng chắc chắn sẽ có lúc bị chia cắt. Câu hỏi thực chất là: **khi partition xảy ra**, bạn chọn C hay A.
- Vì vậy cách nói "chọn 2 trong 3" là gây hiểu lầm, và khái niệm "hệ thống CA" không có nghĩa với hệ phân tán thật. Nó chỉ đúng với hệ thống một node (không có mạng để mà chia cắt).
- **C trong CAP khác C trong ACID.** C của ACID nghĩa là dữ liệu luôn thỏa ràng buộc toàn vẹn (khóa ngoại, check constraint). C của CAP nghĩa là mọi node thấy cùng dữ liệu mới nhất.
- Lựa chọn có thể **khác nhau theo từng thao tác** trong cùng một hệ thống: thanh toán chọn C, xem danh mục sản phẩm chọn A.

Ví dụ thường nêu: ZooKeeper, etcd, HBase thiên về **CP**; Cassandra, DynamoDB (cấu hình mặc định), Eureka thiên về **AP**. Cassandra cho phép tinh chỉnh theo từng truy vấn bằng **consistency level** (ví dụ `QUORUM` thì cần đa số node đồng ý, `ONE` thì chỉ cần một node).

> 💡 **Hình dung đời thường**: hai chi nhánh ngân hàng cùng quản lý một tài khoản, đường dây liên lạc giữa hai chi nhánh bị đứt. Khách đến chi nhánh B hỏi số dư. Nhân viên B có thể nói "xin lỗi, hệ thống đang gián đoạn, vui lòng quay lại sau" (chọn C), hoặc đọc số dư theo sổ của mình dù có thể chi nhánh A vừa có giao dịch (chọn A).

### 5.2. PACELC

CAP chỉ nói về lúc có partition, nhưng phần lớn thời gian mạng vẫn bình thường. **PACELC** (do Daniel Abadi đề xuất) mở rộng CAP:
- **If Partition (P)**: chọn **A** hoặc **C** (như CAP).
- **Else (E)**, tức lúc bình thường: chọn **Latency (L)** hoặc **Consistency (C)**.

Ý nghĩa của vế sau: ngay cả khi mạng ổn, muốn mọi node nhất quán thì mỗi lần ghi phải **chờ** sao chép đồng bộ tới các node khác, tốn latency. Muốn nhanh thì trả lời ngay, chấp nhận các node lệch nhau một chút.

| Hệ thống | PACELC |
|---|---|
| Cassandra, DynamoDB | PA/EL (partition thì chọn sẵn sàng, bình thường thì chọn latency thấp). |
| HBase, BigTable | PC/EC (luôn ưu tiên nhất quán). |
| MongoDB (mặc định) | PA/EC (thường được xếp như vậy; thực tế phụ thuộc write concern và read concern). |
| PostgreSQL replication đồng bộ | PC/EC. |

### 5.3. Consistency models (từ mạnh đến yếu)

**Consistency model** (mô hình nhất quán) là "hợp đồng" giữa hệ thống và người dùng về việc khi đọc thì thấy dữ liệu gì. Mô hình càng mạnh thì càng dễ lập trình nhưng càng chậm và khó scale. Đi từ mạnh tới yếu:

- **Linearizability (strong consistency)**: mọi thao tác trông như xảy ra **tức thời tại một thời điểm**, theo đúng thứ tự thời gian thực. Ghi xong là mọi người đọc sau đó đều thấy. Ví dụ: hệ single-leader đọc từ leader, etcd.
- **Sequential consistency**: mọi node thấy các thao tác theo **cùng một thứ tự**, nhưng thứ tự đó không nhất thiết khớp với thời gian thực.
- **Causal consistency**: các thao tác có **quan hệ nhân quả** được mọi người thấy đúng thứ tự. Ví dụ: một bình luận trả lời phải xuất hiện sau bình luận gốc. Các thao tác không liên quan có thể thấy theo thứ tự khác nhau.
- **Read-your-writes**: người dùng **luôn thấy những gì chính mình vừa ghi**. Người khác có thể thấy chậm hơn. Ví dụ: sau khi ghi, đọc từ leader trong một khoảng thời gian.
- **Monotonic reads**: người dùng **không bao giờ thấy dữ liệu "lùi về quá khứ"** giữa các lần đọc liên tiếp (lần đọc sau không cũ hơn lần đọc trước). Ví dụ: gắn mỗi user với một replica cố định.
- **Eventual consistency**: nếu ngừng ghi, **cuối cùng** mọi bản sao sẽ hội tụ về cùng giá trị. Không hứa khi nào. Ví dụ: DNS, cache, read replica.

| Model | Đảm bảo | Ví dụ |
|---|---|---|
| **Linearizability (strong)** | Mọi thao tác như xảy ra tức thời tại một điểm, theo thứ tự thời gian thực. | Single-leader đọc từ leader, etcd. |
| **Sequential** | Mọi node thấy cùng một thứ tự, không nhất thiết theo thời gian thực. | |
| **Causal** | Thao tác có quan hệ nhân quả được thấy đúng thứ tự. | Trả lời bình luận hiện sau bình luận gốc. |
| **Read-your-writes** | Người dùng luôn thấy dữ liệu chính mình vừa ghi. | Đọc từ leader một khoảng thời gian sau khi ghi. |
| **Monotonic reads** | Không thấy dữ liệu "lùi về quá khứ" giữa các lần đọc. | Gắn user với một replica. |
| **Eventual** | Nếu ngừng ghi, cuối cùng các bản sao hội tụ. | DNS, cache, read replica. |

**Áp dụng với Spring + read replica.** Một kỹ thuật phổ biến là định tuyến các transaction chỉ đọc (`@Transactional(readOnly = true)`) sang replica, còn transaction ghi sang primary, bằng `AbstractRoutingDataSource`:

```java
// Định tuyến primary/replica theo cờ readOnly của transaction hiện tại
public class ReadWriteRoutingDataSource extends AbstractRoutingDataSource {
    @Override
    protected Object determineCurrentLookupKey() {
        return TransactionSynchronizationManager.isCurrentTransactionReadOnly() ? "replica" : "primary";
    }
}
// Lưu ý: cần bọc trong LazyConnectionDataSourceProxy để connection được lấy SAU khi
// transaction đã đánh dấu readOnly, nếu không key được quyết định quá sớm.
```

Vì sao cần `LazyConnectionDataSourceProxy`? Khi transaction bắt đầu, Spring lấy connection **ngay lập tức**, có khi trước cả khi cờ readOnly được thiết lập, nên `determineCurrentLookupKey()` luôn thấy "không phải readOnly" và mọi thứ đi vào primary. Proxy này hoãn việc lấy connection thật cho tới câu SQL đầu tiên, lúc đó cờ đã có.

> ⚠️ **Bẫy read-your-writes**: người dùng vừa cập nhật hồ sơ (ghi vào primary), trang chuyển hướng sang trang xem hồ sơ (đọc từ replica). Replica chưa kịp sao chép, người dùng thấy dữ liệu cũ và nghĩ thao tác "bị mất". Cách xử lý: với những thao tác đọc ngay sau khi ghi của chính người dùng, đọc từ primary.

**Khi phỏng vấn, trả lời gọn như sau:** *"CAP nói khi có network partition, hệ phân tán phải chọn giữa trả dữ liệu mới nhất hoặc báo lỗi, tức consistency, và luôn trả lời dù dữ liệu có thể cũ, tức availability. Partition là điều chắc chắn xảy ra nên không phải lựa chọn, và chữ C ở đây khác C của ACID. PACELC bổ sung: lúc bình thường vẫn phải đánh đổi giữa latency và consistency. Trong thực tế tôi chọn theo từng use case: thanh toán cần strong, catalog chấp nhận eventual, còn dữ liệu người dùng vừa ghi thì cần read-your-writes."*

---

## Phần 6: Database scaling

### 6.1. Trình tự scale DB thực dụng

**Bài toán.** DB bắt đầu chậm. Phản xạ của nhiều người là "shard đi". Nhưng sharding là thay đổi đắt nhất và khó quay lại nhất. Ứng viên senior được kỳ vọng biết **thứ tự** các bước, từ rẻ đến đắt:

1. **Tối ưu query**: thêm index đúng, chỉnh connection pool, bỏ N+1 query. Bước này thường cho kết quả lớn nhất với chi phí nhỏ nhất.
2. **Thêm cache** phía trước DB.
3. **Scale up**: máy DB lớn hơn.
4. **Read replica** để gánh tải đọc.
5. **Partitioning trong một DB**: chia bảng lớn theo thời gian.
6. **Tách DB theo service/chức năng** (vertical partitioning theo domain): bảng đơn hàng một DB, bảng người dùng một DB.
7. **Sharding** (chia ngang dữ liệu ra nhiều DB): làm cuối cùng, vì phức tạp nhất.

### 6.2. Replication

**Replication** (sao chép) là giữ **cùng một dữ liệu** trên nhiều node. Mục đích: tăng khả năng đọc (nhiều node cùng phục vụ đọc), chịu lỗi (một node chết vẫn còn bản khác), và đặt dữ liệu gần người dùng. Có ba mô hình:

**Leader–follower** (còn gọi master–slave, primary–replica): mọi lệnh ghi vào **một** leader; leader gửi thay đổi sang các follower; đọc có thể từ follower. Đơn giản và phổ biến nhất. Nhược điểm: leader là điểm nghẽn ghi, và follower có độ trễ so với leader (**replication lag**).

**Multi-leader**: nhiều node cùng nhận ghi, thường mỗi vùng địa lý một leader. Người dùng ghi vào leader gần mình nên nhanh. Nhược điểm lớn: hai leader có thể nhận hai lệnh ghi mâu thuẫn trên cùng dữ liệu, và phải có cơ chế giải quyết xung đột.

**Leaderless** (kiểu Dynamo, như Cassandra): client ghi và đọc trên **nhiều node cùng lúc**. Nguyên tắc **quorum**: với N bản sao, ghi thành công khi W node xác nhận, đọc hỏi R node; nếu **W + R > N** thì tập node đọc và tập node ghi chắc chắn giao nhau ít nhất một node, nên đọc luôn thấy được bản ghi mới nhất. Chịu lỗi rất tốt và tinh chỉnh được độ nhất quán, nhưng phức tạp (cần thêm cơ chế **read repair** để sửa bản sao cũ khi phát hiện lúc đọc, và **hinted handoff** để node khác giữ hộ dữ liệu cho node đang chết).

| Kiểu | Mô tả | Ưu/nhược |
|---|---|---|
| Leader–follower (master–slave) | Ghi vào leader, đọc từ follower. | Đơn giản; leader là điểm nghẽn ghi; có replication lag. |
| Multi-leader | Nhiều node nhận ghi (thường đa vùng). | Ghi gần người dùng; phải giải quyết xung đột ghi. |
| Leaderless (Dynamo-style) | Ghi/đọc vào nhiều node với quorum W + R > N. | Chịu lỗi tốt, consistency tinh chỉnh được; phức tạp (read repair, hinted handoff). |

**Đồng bộ hay bất đồng bộ?**
- **Synchronous replication**: leader chờ follower xác nhận rồi mới báo client "ghi xong". Không mất dữ liệu khi leader chết, nhưng ghi chậm và nếu follower chậm hoặc chết thì leader bị kẹt theo.
- **Asynchronous**: leader báo xong ngay, gửi sang follower sau. Nhanh, nhưng khi leader chết có thể **mất những lần ghi gần nhất** chưa kịp sao chép.
- **Semi-synchronous**: ít nhất một follower đồng bộ, còn lại bất đồng bộ. Cân bằng giữa hai bên.

**Failover** (chuyển đổi khi leader chết) gồm ba bước: phát hiện leader chết, bầu leader mới, chuyển client sang leader mới. Rủi ro lớn nhất là **split brain**: leader cũ chưa thật sự chết (chỉ bị cô lập mạng) và cả hai node cùng nghĩ mình là leader, cùng nhận ghi, dữ liệu rẽ nhánh.

### 6.3. Partitioning vs Sharding

Hai từ này hay bị dùng lẫn. Trong ngữ cảnh phỏng vấn, cách hiểu phổ biến:
- **Partitioning** (thường hiểu là trong **một** DB instance): chia một bảng lớn thành nhiều phần nhỏ về mặt vật lý. PostgreSQL có **declarative partitioning** theo range, list hoặc hash. Ví dụ bảng `orders` partition theo tháng: query có điều kiện thời gian chỉ quét partition liên quan, và xóa dữ liệu cũ chỉ cần `DROP` cả partition thay vì `DELETE` hàng triệu dòng.
- **Sharding**: chia dữ liệu ra **nhiều DB instance**, mỗi **shard** chứa một tập con các hàng. Mỗi shard là một DB độc lập. Đây là cách duy nhất để scale **khả năng ghi** vượt quá một máy.

**Chiến lược chọn shard.** **Shard key** là cột dùng để quyết định một hàng nằm ở shard nào.

- **Range** (theo khoảng id hay thời gian): `id 1–1M` ở shard 1, `1M–2M` ở shard 2. Range query hiệu quả. Nhưng dễ **hot spot**: dữ liệu mới luôn dồn vào shard cuối cùng, shard đó quá tải còn các shard cũ nhàn rỗi.
- **Hash** (`hash(key) % N`): phân bố đều. Nhưng range query phải hỏi mọi shard, và khi đổi N (thêm shard) thì gần như mọi key đều đổi chỗ, phải di chuyển gần hết dữ liệu.
- **Consistent hashing**: giải quyết vấn đề đổi N (giải thích ngay bên dưới). Thêm hay bớt node chỉ phải di chuyển khoảng 1/N dữ liệu.
- **Directory/lookup**: một bảng tra cứu "key này ở shard nào". Rất linh hoạt (di chuyển một tenant sang shard khác chỉ cần sửa bảng), nhưng bảng tra cứu có thể thành điểm nghẽn hoặc SPOF.
- **Theo tenant hoặc vùng địa lý**: cô lập tốt, tuân thủ được quy định lưu dữ liệu theo vùng. Nhưng một tenant khổng lồ có thể làm lệch tải.

**Consistent hashing hoạt động thế nào?**
1. Tưởng tượng một vòng tròn các giá trị hash từ 0 tới giá trị lớn nhất.
2. Mỗi node được hash ra một vị trí trên vòng.
3. Mỗi key cũng được hash ra một vị trí; key thuộc về **node đầu tiên gặp được khi đi theo chiều kim đồng hồ**.
4. Khi thêm một node mới, nó chỉ "cướp" các key nằm giữa nó và node đứng trước nó. Các key khác giữ nguyên chỗ.
5. Để phân bố đều hơn, mỗi node thật được đặt ở nhiều vị trí trên vòng, gọi là **virtual nodes**.

```
            Node A
          /        \
   key3 •            • key1   → key1 đi theo chiều kim đồng hồ gặp Node B trước
        |            |
   Node C            Node B
          \        /
            • key2              → key2 thuộc Node C
```

| Chiến lược | Ưu | Nhược |
|---|---|---|
| Range (theo id/thời gian) | Range query hiệu quả. | Hot spot: dữ liệu mới dồn vào shard cuối. |
| Hash (`hash(key) % N`) | Phân bố đều. | Range query phải quét mọi shard; đổi N phải di chuyển gần hết dữ liệu. |
| Consistent hashing (vòng hash + virtual nodes) | Thêm/bớt node chỉ di chuyển khoảng 1/N dữ liệu. | Phức tạp hơn. |
| Directory/lookup | Linh hoạt, di chuyển tenant dễ. | Bảng lookup là điểm nghẽn hoặc SPOF. |
| Theo tenant/geo | Cô lập, tuân thủ quy định dữ liệu theo vùng. | Tenant lớn gây lệch tải. |

**Chọn shard key tốt:** cardinality cao (nhiều giá trị khác nhau), phân bố đều, và **phần lớn query đều chứa shard key**. Nếu query không có shard key, hệ thống phải hỏi mọi shard rồi gộp kết quả (gọi là **scatter-gather**), rất chậm. Ví dụ: chat shard theo `conversation_id` (mọi tin nhắn của một cuộc hội thoại nằm cùng shard); e-commerce shard theo `customer_id` hoặc `order_id`.

**Cái giá của sharding:**
- JOIN giữa các shard gần như không làm được trong DB.
- Transaction xuyên shard trở thành transaction phân tán.
- Unique constraint toàn cục không còn được DB đảm bảo.
- Cần cơ chế sinh **ID toàn cục** (Snowflake ID, UUIDv7), không dùng auto-increment của từng DB được.
- **Resharding** (đổi số shard) rất đau.
- **Hot shard**: ví dụ "celebrity problem", một người nổi tiếng có hàng chục triệu follower làm shard chứa họ quá tải.
- Vận hành backup, migration trên nhiều DB.

Công cụ trong hệ sinh thái Java: Apache ShardingSphere (lớp proxy ở tầng JDBC), Vitess (cho MySQL), Citus (cho PostgreSQL); hoặc chọn sẵn một DB phân tán như CockroachDB, YugabyteDB, Cassandra, DynamoDB, MongoDB sharded.

### 6.4. Chọn SQL hay NoSQL

| Cần | Chọn |
|---|---|
| Transaction ACID, quan hệ phức tạp, query ad-hoc (truy vấn tùy ý không biết trước). | SQL (PostgreSQL, MySQL). |
| Lượng ghi rất lớn, schema đơn giản, truy cập theo key, scale ngang dễ. | Wide-column / key-value (Cassandra, DynamoDB). |
| Document có cấu trúc linh hoạt. | MongoDB. |
| Tìm kiếm full-text. | Elasticsearch/OpenSearch. |
| Quan hệ đồ thị (mạng xã hội, gợi ý). | Neo4j. |
| Dữ liệu chuỗi thời gian (metric, IoT). | TimescaleDB, InfluxDB, Prometheus. |

Câu trả lời mang tính senior: *"Bắt đầu với PostgreSQL trừ khi có lý do rõ ràng."* PostgreSQL xử lý được rất nhiều tải khi tối ưu đúng, lại có JSONB cho dữ liệu bán cấu trúc, full-text search cơ bản và partitioning. Chọn NoSQL nên xuất phát từ một nhu cầu cụ thể (lượng ghi khổng lồ, mô hình truy cập theo key), không phải vì "NoSQL scale tốt hơn".

**Khi phỏng vấn, trả lời gọn như sau:** *"Khi DB chậm, tôi đi từ rẻ đến đắt: tối ưu query và index, thêm cache, scale up, thêm read replica cho tải đọc, partition bảng lớn theo thời gian, tách DB theo domain, và cuối cùng mới shard. Replication tăng khả năng đọc và chịu lỗi nhưng không tăng khả năng ghi; sharding mới tăng được ghi, đổi lại mất JOIN và transaction xuyên shard. Shard key phải có cardinality cao, phân bố đều và có mặt trong phần lớn query; tôi tránh range theo timestamp vì dễ hot spot, và dùng consistent hashing để thêm node chỉ phải di chuyển khoảng 1/N dữ liệu."*

---

## Phần 7: Rate limiting

### 7.1. Mục đích

**Bài toán.** Một client viết sai vòng lặp và gọi API của bạn 5,000 lần mỗi giây. Hoặc một bot thử mật khẩu trên endpoint `/login`. Hoặc một tenant lớn chiếm hết tài nguyên khiến các tenant khác chậm. Không có giới hạn, một người dùng có thể làm sập dịch vụ cho tất cả.

**Ý tưởng.** **Rate limiting** giới hạn số request một đối tượng (user, IP, API key) được gửi trong một khoảng thời gian. Mục đích:
- Chống lạm dụng và tấn công từ chối dịch vụ (DoS).
- Bảo vệ hệ thống phía sau (downstream) khỏi quá tải.
- Công bằng giữa các tenant.
- Kiểm soát chi phí (ví dụ API gọi tới dịch vụ trả phí).
- Thực thi gói dịch vụ (gói Free 100 request/phút, gói Pro 10,000).

Khi vượt giới hạn, trả về **HTTP 429 Too Many Requests** kèm header `Retry-After` (bao lâu nữa thì thử lại), và thường kèm `X-RateLimit-Limit`, `X-RateLimit-Remaining`, `X-RateLimit-Reset` (hoặc các header chuẩn hóa `RateLimit`/`RateLimit-Policy` theo IETF draft).

### 7.2. Thuật toán

Có năm thuật toán kinh điển. Interviewer thường yêu cầu giải thích và so sánh.

**Token bucket (thùng token)**

```
Bucket dung lượng B, nạp r token/giây. Mỗi request lấy 1 token; hết token → từ chối.
```

Cơ chế từng bước:
1. Mỗi user có một "thùng" chứa tối đa B token, ban đầu đầy.
2. Token được nạp thêm với tốc độ đều r token mỗi giây, nhưng không vượt quá B.
3. Mỗi request phải lấy 1 token. Còn token thì cho qua; hết thì từ chối.

Đặc điểm: cho phép **burst** (một loạt request dồn dập) tới B request, trong khi tốc độ trung bình dài hạn vẫn là r. Bộ nhớ rất nhỏ: chỉ cần lưu số token hiện tại và thời điểm nạp lần cuối. Được dùng bởi Spring Cloud Gateway `RedisRateLimiter`, Bucket4j, AWS API Gateway, Guava `RateLimiter` (một biến thể).

> 💡 **Hình dung đời thường**: token bucket giống **vé xe buýt trả trước**: mỗi ngày bạn được cấp thêm vài vé, tích tối đa 10 vé. Hôm nào cần đi nhiều, bạn dùng một lúc cả 10 vé (burst), nhưng tính trung bình thì không đi quá số vé được cấp.

**Leaky bucket (thùng rò)**

```
Request vào hàng đợi (bucket) dung lượng B, được xử lý (rò ra) với tốc độ cố định r. Đầy → từ chối.
```

Request được đưa vào một hàng đợi, và được lấy ra xử lý với tốc độ cố định như nước rò qua lỗ thủng đáy thùng. Thùng đầy thì request mới bị từ chối. Đặc điểm: output **đều đặn**, làm mượt traffic, không có burst ở đầu ra. Phù hợp khi hệ thống phía sau cần tốc độ ổn định, ví dụ gửi SMS qua nhà mạng chỉ cho phép N tin mỗi giây.

**Fixed window counter (đếm theo cửa sổ cố định)**

```
Đếm request trong khung cố định (ví dụ mỗi phút: key = user:12:2026-12-07T10:05). Vượt N → từ chối.
```

Mỗi phút là một "cửa sổ", có một bộ đếm riêng. Đơn giản nhất: Redis `INCR` key của phút hiện tại rồi `EXPIRE`. Nhược điểm nổi tiếng là **burst ở biên cửa sổ**: với giới hạn N/phút, user gửi N request ở giây cuối của phút 10:05 và N request ở giây đầu của phút 10:06. Cả hai cửa sổ đều hợp lệ, nhưng thực tế có **2N request trong khoảng 1 giây**.

**Sliding window log (log cửa sổ trượt)**

Lưu **timestamp của từng request** (thường trong Redis Sorted Set). Mỗi request mới: xóa các timestamp cũ hơn một cửa sổ (ví dụ cũ hơn 60 giây), đếm số còn lại, nếu dưới N thì cho qua và thêm timestamp mới. Chính xác tuyệt đối, nhưng tốn bộ nhớ O(số request), với user gửi nhiều thì rất tốn.

**Sliding window counter (bộ đếm cửa sổ trượt)**

Kết hợp hai cách trên: chỉ lưu bộ đếm của cửa sổ hiện tại và cửa sổ trước, rồi **ước lượng** số request trong 60 giây gần nhất bằng cách lấy trọng số theo phần chồng lấn:

```
ước lượng = count(cửa sổ hiện tại) + count(cửa sổ trước) × tỉ lệ phần cửa sổ trước còn nằm trong 60 giây gần nhất
```

Ví dụ tính: giới hạn 100/phút. Bây giờ là giây thứ 15 của phút hiện tại, tức đã đi được 25% phút. Phút trước có 80 request, phút này đã có 30. Cửa sổ 60 giây gần nhất gồm 15 giây của phút này và 45 giây cuối (75%) của phút trước. Ước lượng = 30 + 80 × 0.75 = **90**, nhỏ hơn 100, nên cho qua. Bộ nhớ O(1), đủ chính xác cho đa số trường hợp (giả định request phút trước phân bố đều).

| Thuật toán | Burst | Bộ nhớ | Chính xác | Ghi chú |
|---|---|---|---|---|
| Token bucket | Cho phép burst tới B. | O(1). | Tốt. | Phổ biến nhất. |
| Leaky bucket | Làm mượt, không burst đầu ra. | O(B) cho hàng đợi. | Tốt. | Output đều đặn. |
| Fixed window | Có thể gấp đôi ở biên cửa sổ. | O(1). | Kém ở biên. | Đơn giản nhất. |
| Sliding log | Không. | O(N), N là số request. | Chính xác. | Tốn bộ nhớ. |
| Sliding counter | Hạn chế. | O(1). | Xấp xỉ tốt. | Cân bằng giữa các tiêu chí. |

### 7.3. Rate limiter phân tán với Redis

**Bài toán.** Có 10 instance ứng dụng. Nếu mỗi instance tự đếm trong bộ nhớ, user gửi request rải đều 10 instance sẽ được gấp 10 lần giới hạn. Bộ đếm phải nằm ở chỗ dùng chung, thường là Redis.

Nhưng đặt ở Redis vẫn chưa đủ: nếu ứng dụng làm "đọc số token, tính toán, ghi lại" bằng ba lệnh riêng, hai instance có thể cùng đọc "còn 1 token", cùng cho qua, cùng ghi "còn 0". Đó là race condition. Thao tác phải **nguyên tử**. Cách chuẩn là dùng **Lua script**: Redis chạy toàn bộ script như một lệnh duy nhất, không lệnh nào chen vào giữa.

```lua
-- Token bucket. KEYS[1]=key; ARGV: capacity, refill_per_sec, now_ms, requested
local capacity = tonumber(ARGV[1])
local rate     = tonumber(ARGV[2])
local now      = tonumber(ARGV[3])
local req      = tonumber(ARGV[4])

local data   = redis.call('HMGET', KEYS[1], 'tokens', 'ts')
local tokens = tonumber(data[1]) or capacity      -- lần đầu: thùng đầy
local ts     = tonumber(data[2]) or now

-- nạp token theo thời gian trôi qua kể từ lần cuối, không vượt quá capacity
tokens = math.min(capacity, tokens + (now - ts) / 1000 * rate)
local allowed = tokens >= req
if allowed then tokens = tokens - req end

redis.call('HSET', KEYS[1], 'tokens', tokens, 'ts', now)
redis.call('PEXPIRE', KEYS[1], math.ceil(capacity / rate * 1000) * 2)   -- tự dọn key không dùng
return allowed and 1 or 0
```

Lưu ý về thời gian: script dùng `now` truyền từ ứng dụng. Nếu đồng hồ các instance lệch nhau, kết quả lệch theo. Có thể dùng thời gian từ một nguồn duy nhất (lệnh Redis `TIME`), hoặc chấp nhận độ lệch nhỏ.

Thư viện trong Java:
- **Bucket4j**: token bucket, hỗ trợ lưu trạng thái trên Redis, Hazelcast, JCache.
- **Resilience4j `RateLimiter`**: chỉ giới hạn **cục bộ trong một instance**, không phân tán.
- **Spring Cloud Gateway `RequestRateLimiter`**: dùng `RedisRateLimiter` (token bucket trên Redis).

**Đặt rate limit ở đâu?** Thường ở hai lớp: ở **gateway** (theo IP, API key, user) để chặn sớm, và ở **service** cho những tài nguyên đắt (ví dụ endpoint xuất báo cáo).

**Khi Redis lỗi thì sao?** Phải quyết định trước:
- **Fail-open**: cho request đi qua, ưu tiên availability.
- **Fail-closed**: chặn request, ưu tiên bảo vệ hệ thống.

Tùy nghiệp vụ, nhưng phổ biến là fail-open kết hợp một limiter cục bộ dự phòng trong từng instance (giới hạn lỏng hơn nhưng vẫn có).

**Khi phỏng vấn, trả lời gọn như sau:** *"Tôi thường chọn token bucket vì cho phép burst hợp lý mà vẫn giữ tốc độ trung bình, bộ nhớ O(1). Fixed window đơn giản nhưng có lỗi biên cho phép gấp đôi giới hạn; sliding log chính xác nhưng tốn bộ nhớ; sliding counter là xấp xỉ tốt. Khi chạy nhiều instance, bộ đếm phải ở Redis và thao tác đọc-tính-ghi phải nguyên tử bằng Lua script. Vượt giới hạn thì trả 429 kèm `Retry-After`, và tôi quyết định trước fail-open hay fail-closed khi Redis lỗi."*

---

## Phần 8: Idempotency key, CDN, Message Queue

### 8.1. Idempotency key

**Bài toán.** Client gửi `POST /payments` để thanh toán 500 nghìn. Server xử lý xong, trừ tiền thành công, nhưng response bị mất trên đường về do mạng chập chờn. Phía client chỉ thấy timeout. Client không biết server đã trừ tiền hay chưa. Nếu retry, khách có thể **bị trừ tiền hai lần**. Nếu không retry, có thể giao dịch chưa hề xảy ra.

**Ý tưởng.** Một thao tác là **idempotent** nếu thực hiện nhiều lần cho kết quả giống như thực hiện một lần. `GET`, `PUT`, `DELETE` theo thiết kế là idempotent; `POST` thì không. **Idempotency key** biến một `POST` thành idempotent: client gắn một mã duy nhất cho mỗi thao tác logic, server dùng mã đó để nhận ra request lặp lại và trả lại kết quả cũ thay vì xử lý lại.

Cơ chế từng bước (theo cách Stripe áp dụng và theo IETF draft về header `Idempotency-Key`):
1. Client sinh một UUID cho mỗi thao tác logic (một lần bấm "Thanh toán"), gửi kèm header `Idempotency-Key: <uuid>`. Khi retry, client **dùng lại đúng key đó**.
2. Server lưu một bản ghi gồm `(key, user, request_hash, status, response)`.
3. Với request mới: server insert key với trạng thái `PROCESSING`, cột key có **unique constraint** nên chỉ một request insert được. Sau đó xử lý, lưu response và chuyển sang `COMPLETED`.
4. Với request trùng key:
   - Nếu `COMPLETED`: trả lại đúng response đã lưu. Không trừ tiền lần nữa.
   - Nếu `PROCESSING`: request đầu vẫn đang chạy, trả `409 Conflict` (hoặc chờ).
   - Nếu cùng key nhưng body khác (hash khác): client dùng sai key, trả `422` hoặc `400`.
5. Bản ghi hết hạn sau một thời gian, ví dụ 24 giờ.

```java
@RestController
@RequestMapping("/payments")
class PaymentController {
    private final IdempotencyStore store;
    private final PaymentService paymentService;

    PaymentController(IdempotencyStore store, PaymentService paymentService) {
        this.store = store; this.paymentService = paymentService;
    }

    @PostMapping
    ResponseEntity<PaymentResponse> pay(@RequestHeader("Idempotency-Key") String key,
                                        @RequestBody @Valid PaymentRequest req,
                                        Principal user) {
        String scope = user.getName() + ":" + key;           // key theo user, tránh va chạm giữa các user
        String hash = req.fingerprint();                      // hash nội dung request

        // tryStart: INSERT ... (status=PROCESSING) ON CONFLICT DO NOTHING → true nếu mình là người đầu tiên
        if (!store.tryStart(scope, hash)) {
            IdempotencyRecord rec = store.get(scope);
            if (!rec.requestHash().equals(hash))
                return ResponseEntity.unprocessableEntity().build();     // tái dùng key cho request khác
            if (rec.isProcessing())
                return ResponseEntity.status(HttpStatus.CONFLICT).build(); // request đầu đang xử lý
            return ResponseEntity.status(rec.httpStatus()).body(rec.response()); // trả kết quả cũ
        }
        try {
            PaymentResponse res = paymentService.charge(req, key);  // truyền key xuống payment provider
            store.complete(scope, 201, res);
            return ResponseEntity.status(201).body(res);
        } catch (RuntimeException e) {
            store.release(scope);   // lỗi có thể retry: xóa để client thử lại (tùy loại lỗi)
            throw e;
        }
    }
}
```

Kết quả: client gửi cùng key ba lần, chỉ lần đầu thật sự trừ tiền; hai lần sau nhận lại đúng response `201` của lần đầu.

Idempotency cần **xuyên suốt cả chuỗi**: truyền key xuống nhà cung cấp thanh toán (đa số đều hỗ trợ), consumer của message queue cũng phải idempotent, và dùng Outbox cho event.

### 8.2. CDN

**Bài toán.** Server ở Singapore, người dùng ở Hà Nội, TP.HCM, và cả ở Mỹ. Mỗi lần tải trang, trình duyệt kéo về hàng chục file ảnh, JS, CSS từ Singapore. Người dùng ở Mỹ chờ lâu, và server gốc tốn băng thông phục vụ những file y hệt nhau hàng triệu lần.

**Ý tưởng.** **CDN (Content Delivery Network)** là mạng lưới server đặt ở rất nhiều nơi trên thế giới (gọi là **edge**). Nội dung tĩnh (ảnh, JS, CSS, video), và cả nội dung động có thể cache, được lưu bản sao ở edge gần người dùng. Người dùng tải từ edge gần nhất thay vì từ server gốc (**origin**), nên latency giảm và origin đỡ tải.

Hai kiểu nạp nội dung:
- **Pull CDN** (phổ biến): edge lấy file từ origin ở lần đầu có người yêu cầu (miss), rồi giữ lại cho các lần sau.
- **Push CDN**: bạn chủ động đẩy nội dung lên CDN trước. Hợp với file lớn, ít thay đổi.

Điều khiển cache bằng HTTP header:
- `Cache-Control: public, max-age=31536000, immutable` cho file có hash trong tên (cache một năm, không bao giờ cần kiểm tra lại).
- `ETag`, `Last-Modified` để trình duyệt hoặc CDN hỏi lại "file có đổi chưa" mà không phải tải lại toàn bộ.

Invalidation: thay vì yêu cầu CDN xóa cache (purge), hãy **đặt tên file có version hoặc hash** (`app.3f9a2c.js`). Đổi nội dung thì đổi tên, tự nhiên là file mới. Về bảo mật: dùng **signed URL** cho nội dung riêng tư; CDN còn giúp chống DDoS và thường có sẵn WAF (Web Application Firewall).

Trong Spring: `ResourceHttpRequestHandler` kết hợp `CacheControl`, và `VersionResourceResolver` để tự chèn content hash vào URL của tài nguyên tĩnh.

### 8.3. Message queue trong system design

**Message queue** (Kafka, RabbitMQ...) xuất hiện trong gần như mọi bài system design. Dùng khi:
- **Tách xử lý chậm khỏi luồng request**: gửi email, xử lý ảnh. Request trả về ngay, việc nặng làm sau.
- **Hấp thụ đỉnh tải**: request dồn vào queue, consumer xử lý theo tốc độ hệ thống chịu được.
- **Fan-out**: một sự kiện, nhiều bên cùng nhận.
- **Giao tiếp bất đồng bộ giữa các service**, giảm phụ thuộc trực tiếp.

Những điều cần cân nhắc và nên chủ động nói: thứ tự message (ordering), message bị gửi trùng (consumer phải idempotent), **DLQ** (Dead Letter Queue, nơi chứa message xử lý thất bại nhiều lần), giám sát **consumer lag** (consumer chậm hơn producer bao nhiêu), và backpressure. Chi tiết về Kafka và RabbitMQ xem file 09.2.

**Khi phỏng vấn, trả lời gọn như sau** (cho idempotency): *"Với API thanh toán, client sinh một idempotency key cho mỗi thao tác và dùng lại khi retry. Server insert key với trạng thái processing dưới unique constraint, nên chỉ một request được xử lý; xong thì lưu response. Request trùng key nhận lại response cũ, đang xử lý thì trả 409, khác body thì trả 422. Key phải được truyền tiếp xuống payment provider và consumer phía sau cũng phải idempotent."*

---

## Phần 9: Đề thường gặp và lời giải tóm tắt

Mỗi đề dưới đây được trình bày theo framework ở Phần 1: yêu cầu, ước lượng, API, data model, kiến trúc tổng thể, rồi các điểm đào sâu. Mục tiêu không phải học thuộc lời giải, mà là thấy cách các khối kiến thức ở Phần 3–8 được lắp vào một bài toán cụ thể.

### 9.1. URL Shortener (TinyURL, bit.ly)

**Requirements.** Functional: tạo short URL từ long URL; truy cập short URL thì redirect sang long URL; tùy chọn custom alias, thời hạn hết hạn, thống kê click. Non-functional: đọc nhiều hơn ghi rất nhiều (khoảng 100:1), redirect phải nhanh, availability cao, và tùy yêu cầu thì short code không được đoán ra.

**Estimation.** 100 triệu URL mới mỗi tháng. Một tháng khoảng 2.6 triệu giây, nên ghi khoảng 40 lần/giây. Đọc gấp 100 lần, khoảng 4,000/giây. Trong 5 năm: 100M × 12 × 5 = 6 tỷ URL; mỗi bản ghi khoảng 500 byte, tổng khoảng 3 TB. Kết luận: tải ghi rất nhẹ, tải đọc vừa phải, dữ liệu vài TB. Trọng tâm là đọc nhanh, nên cache là chìa khóa.

**Độ dài code.** Dùng **Base62** (26 chữ thường + 26 chữ hoa + 10 chữ số = 62 ký tự). Với 7 ký tự: 62^7 ≈ 3.5 nghìn tỷ tổ hợp, dư sức cho 6 tỷ URL.

**API.**
```
POST /api/v1/urls   {longUrl, customAlias?, expireAt?}  → 201 {shortUrl}
GET  /{code}        → 301/302 Location: longUrl
```

**301 hay 302?** Đây là câu hỏi follow-up kinh điển:
- **301 (Moved Permanently)**: trình duyệt cache lại chuyển hướng, lần sau không hỏi server nữa. Giảm tải, nhưng **mất khả năng thống kê click**.
- **302 (Found, chuyển hướng tạm thời)**: mọi click đều qua server, nên **đếm được**. Nếu yêu cầu có thống kê thì chọn 302.

**Sinh code — các phương án** (nêu cả ba rồi chọn):
1. **Hash** URL (MD5 hoặc SHA-256) rồi lấy 7 ký tự đầu (sau khi encode Base62). Vấn đề: hai URL khác nhau có thể ra cùng 7 ký tự (**va chạm**), phải kiểm tra trong DB và thử lại với biến thể khác.
2. **Counter + Base62**: dùng một ID tăng dần, encode sang Base62. **Không bao giờ va chạm.** Cần một bộ sinh ID phân tán: cấp **range** cho mỗi instance (mỗi instance lấy trước một block 1,000 ID từ DB, ZooKeeper hoặc Redis `INCRBY`, dùng hết mới xin block mới), hoặc dùng Snowflake. Nhược điểm: code tuần tự nên đoán được link của người khác; khắc phục bằng cách xáo trộn ID qua một phép biến đổi một-một (bijective mapping) hoặc mã hóa trước khi encode.
3. **Key Generation Service**: sinh sẵn hàng loạt key ngẫu nhiên chưa dùng, lưu vào kho, cấp phát khi có yêu cầu.

**Data model.** `url(code PK, long_url, user_id, created_at, expire_at)`. Truy cập hoàn toàn theo key, nên key-value store (DynamoDB, Cassandra) rất hợp; PostgreSQL với `code` làm khóa chính cũng đủ ở quy mô này.

**High-level.**
```
Client → CDN/LB → Shortener Service (stateless, Spring Boot) → Redis (code → longUrl, cache-aside) → DB
                                         └─▶ Kafka (click events) → Analytics consumer → ClickHouse/OLAP
```

Luồng redirect: request `GET /abc1234` vào service, service tra Redis; hit thì trả 302 ngay; miss thì đọc DB rồi nạp cache. Song song, service bắn một click event vào Kafka (không chờ), consumer analytics ghi sang kho OLAP như ClickHouse.

**Deep dive.**
- Cache hit rate rất cao vì quy luật 80/20: một số ít URL nóng chiếm phần lớn lượt truy cập.
- **Bloom filter** chống penetration với các code không tồn tại.
- Rate limit API tạo URL để chống spam.
- Kiểm tra URL độc hại (phishing, malware) khi tạo.
- Analytics bất đồng bộ qua Kafka để không làm chậm redirect.

### 9.2. Rate Limiter (thiết kế như một dịch vụ/thành phần)

**Requirements.** Giới hạn theo user, IP hoặc API key; hỗ trợ nhiều luật (100 request/phút/user nói chung, 10 request/giây/IP cho `/login`); độ trễ thêm vào rất thấp (dưới 1–2 ms); chạy phân tán trên nhiều instance; chịu lỗi.

**Thiết kế:**
- **Vị trí**: middleware ở API Gateway, hoặc thư viện nhúng trong từng service.
- **Luật** lưu trong config hoặc DB, được cache trong bộ nhớ và reload định kỳ, để không phải đọc DB mỗi request.
- **Bộ đếm** trong Redis Cluster, thuật toán token bucket hoặc sliding window counter, viết bằng Lua script để nguyên tử (Phần 7.3).
- Vượt giới hạn trả **429** kèm header.
- Redis lỗi thì **fail-open**, kèm limiter cục bộ dự phòng.
- **Đa vùng**: mỗi vùng một Redis, chấp nhận giới hạn toàn cầu chỉ là xấp xỉ, hoặc đồng bộ bộ đếm giữa các vùng bất đồng bộ.
- **Tối ưu**: mỗi instance xin trước một phần quota (local pre-allocation) và đếm trong bộ nhớ, chỉ thỉnh thoảng đồng bộ với Redis, để giảm số round trip.

### 9.3. Notification System

**Requirements.** Gửi push (qua APNs của Apple, FCM của Google), SMS, email. Hai loại: **transactional** (OTP, xác nhận đơn, phải nhanh) và **marketing** (gửi hàng loạt, chấp nhận chậm). Có độ ưu tiên; không gửi trùng; tôn trọng tùy chọn người dùng (opt-out); rate limit; theo dõi trạng thái gửi; retry khi lỗi.

**High-level.**
```
Service khác ──▶ Notification API ──▶ validate, preference, template, dedupe
                                         │
                       Kafka topics theo kênh & ưu tiên (notif.sms.high, notif.email.low...)
                                         │
              ┌────────────┬─────────────┴──────────┐
         SMS workers   Email workers           Push workers ──▶ provider (Twilio, SES, FCM, APNs)
              │                                      │
              └──────── status store (delivery log) ◀┘ ──▶ retry topic / DLQ
```

Giải thích luồng: các service khác gọi Notification API. API kiểm tra dữ liệu, kiểm tra tùy chọn của người nhận (họ có tắt loại thông báo này không), render template, loại bỏ trùng lặp, rồi đẩy vào Kafka topic tương ứng với kênh và độ ưu tiên. Worker của từng kênh đọc topic, gọi nhà cung cấp, ghi kết quả vào status store. Lỗi thì đẩy sang retry topic, lỗi quá nhiều lần thì vào DLQ.

**Điểm đào sâu:**
- **Tách topic theo ưu tiên**: OTP không bị kẹt sau một chiến dịch marketing 10 triệu email. Đây là ý quan trọng nhất của đề này.
- **Idempotency**: mỗi thông báo có `notification_id`; dedupe trước khi gửi bằng Redis `SET NX` có TTL hoặc bảng có unique constraint.
- **Retry với backoff** khi provider lỗi; circuit breaker cho từng provider; failover sang provider dự phòng.
- **Rate limit** theo provider (họ có quota) và theo người dùng (không spam).
- Template và đa ngôn ngữ; lịch gửi theo múi giờ người nhận; **quiet hours** (không gửi marketing lúc nửa đêm).
- **Tracking**: provider gọi webhook về để cập nhật trạng thái delivered, opened.

### 9.4. Order / Payment System

**Requirements.** Đặt hàng, giữ hàng trong kho (inventory), thanh toán qua cổng bên ngoài, theo dõi trạng thái đơn. Ràng buộc quan trọng: **không bán quá tồn kho** (oversell), **không trừ tiền hai lần**, audit đầy đủ.

**Thiết kế:**
- Ba service: Order, Inventory, Payment, mỗi service một DB riêng (PostgreSQL, vì cần ACID trong phạm vi từng service).
- **Saga** (chuỗi transaction cục bộ, mỗi bước có hành động bù trừ khi thất bại), dạng orchestration cho luồng thanh toán: tạo đơn trạng thái `PENDING`, giữ hàng (có TTL, quá hạn tự nhả), thanh toán, rồi xác nhận đơn hoặc chạy bù trừ (nhả hàng, hủy đơn).
- **Outbox** cho mọi event, consumer idempotent.
- **Idempotency key** cho API đặt hàng và cho lời gọi tới payment provider.

**Chống oversell** (ba cách, tùy quy mô):
- **Câu UPDATE nguyên tử ở DB**: `UPDATE inventory SET available = available - :q WHERE sku = :sku AND available >= :q`, rồi kiểm tra số dòng được cập nhật. Bằng 0 nghĩa là không đủ hàng. Điều kiện `available >= :q` và phép trừ nằm trong cùng một câu lệnh nên không có race condition.
- **Optimistic locking** với `@Version`.
- **Flash sale**: trừ tồn kho trong Redis bằng Lua (kiểm tra rồi `DECRBY` trong một script), xếp đơn vào Kafka, ghi DB bất đồng bộ, và đối soát sau sự kiện.

**Payment:**
- **State machine**: `CREATED → AUTHORIZED → CAPTURED → REFUNDED/FAILED`.
- **Timeout không rõ kết quả**: chuyển sang trạng thái `UNKNOWN`, rồi truy vấn lại provider hoặc chờ webhook. **Không retry mù quáng.** Có **reconciliation job** (đối soát) hằng ngày, so khớp với báo cáo của provider.
- **Ledger** theo nguyên tắc **bút toán kép** (double-entry: mỗi giao dịch ghi một bên nợ và một bên có, tổng luôn cân bằng), chỉ append, không update hay delete.
- Tiền dùng `BigDecimal` hoặc số nguyên theo đơn vị nhỏ nhất (cent), **không dùng `double`** (sai số dấu phẩy động).
- **Webhook** từ payment provider: xác thực chữ ký, xử lý idempotent, chịu được việc webhook đến sai thứ tự.

### 9.5. Chat System (WhatsApp/Messenger đơn giản)

**Requirements.** Chat 1-1 và nhóm, trạng thái online (presence), lịch sử tin nhắn, trạng thái đã gửi/đã nhận/đã đọc, push notification khi người nhận offline. Latency thấp, giữ đúng thứ tự tin nhắn trong một cuộc hội thoại.

**Giao thức.** **WebSocket** cho kết nối hai chiều tồn tại lâu dài (server chủ động đẩy tin xuống client được); long polling là phương án dự phòng. Trong Spring: `spring-boot-starter-websocket` (với STOMP) hoặc WebSocket của WebFlux. Với số kết nối rất lớn, ưu tiên mô hình non-blocking (Netty) hoặc virtual threads, vì giữ hàng trăm nghìn kết nối bằng platform thread là không khả thi.

**High-level.**
```
Client ◀══WebSocket══▶ Chat Gateway (stateful: giữ kết nối) ──▶ Session registry (Redis: userId → gatewayId)
                              │ gửi tin
                              ▼
                        Chat Service ──▶ Message store (Cassandra/ScyllaDB, partition key = conversation_id,
                              │                         clustering = message_id theo thời gian)
                              ▼
                     Kafka / Redis Pub/Sub ──▶ Gateway đang giữ kết nối của người nhận ──▶ đẩy tới client
                              │
                              └──▶ người nhận offline → Notification service (push)
```

Luồng gửi tin từ A tới B:
1. A gửi tin qua WebSocket tới Gateway 1 (gateway đang giữ kết nối của A).
2. Gateway 1 chuyển cho Chat Service. Chat Service lưu tin vào message store.
3. Chat Service tra session registry: B đang kết nối ở Gateway 3.
4. Chat Service phát tin qua Kafka/Redis Pub/Sub tới Gateway 3.
5. Gateway 3 đẩy tin xuống B qua WebSocket. Nếu B offline, gửi push notification.

**Điểm đào sâu:**
- Gateway là **stateful** (mỗi gateway giữ kết nối của một nhóm người dùng), nên cần **session registry** để biết gửi tin tới node nào. Khi node chết, client tự reconnect tới node khác và registry được cập nhật.
- **Message ID**: dùng Snowflake (sắp xếp được theo thời gian) hoặc sequence theo từng conversation, để đảm bảo thứ tự. Client hiển thị theo ID chứ không theo thời điểm nhận.
- **Gửi tin idempotent**: client gửi kèm `client_msg_id`; khi retry, server nhận ra tin trùng. Luồng xác nhận: server lưu xong thì ack "sent", giao tới người nhận thì "delivered", người nhận mở xem thì "read".
- **Nhóm**: nhóm nhỏ dùng **fan-out on write** (ghi tin vào hộp thư của từng thành viên); nhóm rất lớn hoặc kênh dùng **fan-out on read** (lưu một bản, thành viên tự kéo về khi đọc).
- **Presence**: client gửi heartbeat định kỳ, lưu trong Redis với TTL (hết TTL nghĩa là offline); thông báo thay đổi trạng thái cho bạn bè đang online, có giới hạn tần suất.
- **Đồng bộ đa thiết bị**: mỗi thiết bị nhớ "message id cuối cùng đã thấy", khi kết nối lại thì kéo phần còn thiếu.
- Mã hóa đầu cuối (Signal protocol) là chủ đề mở rộng nếu interviewer hỏi thêm.

---

## Phần 10: Thiết kế hệ thống chịu 10k TPS với Spring Boot

Đây là câu hỏi rất hay gặp ở thị trường Việt Nam. Câu trả lời tốt phải có **con số, phân tích bottleneck, và các lớp tối ưu cụ thể**, không chỉ là "dùng microservices + Kafka". **TPS** (transactions per second) ở đây hiểu là số request/giao dịch mỗi giây.

### 10.1. Làm rõ trước

Đừng vội thiết kế. "10k TPS" có thể là hai bài toán khác hẳn nhau:
- **Đọc hay ghi? Tỉ lệ bao nhiêu?** 10k đọc từ cache là chuyện nhẹ; 10k ghi có transaction vào một DB là thách thức thật.
- **Trung bình hay đỉnh?** Kéo dài cả ngày hay chỉ burst vài phút (flash sale)?
- **Latency mục tiêu** là bao nhiêu (ví dụ p99 < 200 ms)?
- **Mỗi request nặng cỡ nào**: payload lớn không, bao nhiêu query, gọi bao nhiêu service khác?
- **Yêu cầu consistency**: thanh toán hay xem sản phẩm?

### 10.2. Tính toán sơ bộ (Little's Law)

**Little's Law** là công thức đơn giản nhưng rất mạnh trong capacity planning:

```
L = λ × W
L: số request đang được xử lý đồng thời
λ: throughput (request mỗi giây)
W: thời gian xử lý mỗi request
```

> 💡 **Hình dung đời thường**: một quán cà phê có 60 khách vào mỗi giờ, mỗi khách ngồi trung bình 30 phút (0.5 giờ). Trung bình trong quán luôn có 60 × 0.5 = 30 khách, nên quán cần ít nhất 30 chỗ ngồi.

Áp dụng:
- 10,000 request/giây × 0.05 giây (50 ms mỗi request) = **500 request đồng thời** trên toàn cụm.
- Nếu mỗi request giữ connection DB 10 ms: 10,000 × 0.01 = **100 connection DB đang bận** đồng thời, ở mức trung bình.

**Tầng ứng dụng.** Một instance Spring Boot MVC (Tomcat) có thread pool mặc định `server.tomcat.threads.max=200`. Với 50 ms mỗi request, về lý thuyết một instance xử lý được 200 / 0.05 = khoảng 4,000 request/giây nếu CPU không phải nút thắt. Thực tế phụ thuộc vào CPU dành cho serialize JSON, logic nghiệp vụ, GC. Giả sử load test đo được khoảng 1,500–2,500 request/giây mỗi instance, thì cần khoảng **5–8 instance**. Cộng dư N+2 để chịu lỗi và để rolling deploy (lúc deploy có instance tạm ngừng), tổng khoảng **8–10 instance** sau load balancer.

> ⚠️ Đừng đưa con số tuyệt đối như chân lý. Luôn nói rõ: "đây là giả định, tôi sẽ xác nhận bằng load test với Gatling, k6 hoặc JMeter".

**Tầng DB.**
- Một node PostgreSQL có thể đạt từ hàng nghìn tới vài chục nghìn query đơn giản mỗi giây tùy phần cứng và query. Nhưng **ghi có transaction, có index, phải fsync xuống đĩa** thì thấp hơn nhiều. 10k ghi/giây vào một bảng là thách thức thật, cần batch, partition, hoặc xử lý bất đồng bộ.
- **Connection**: trong PostgreSQL mỗi connection là một process riêng, vài trăm connection đã nặng. 10 instance × pool Hikari 20 = 200 connection, chấp nhận được. Nhưng 50 instance × 50 = 2,500 connection sẽ làm DB quá tải. Khi đó dùng **PgBouncer** (một connection pooler đứng giữa ứng dụng và DB, chế độ transaction pooling cho nhiều client dùng chung ít connection thật) và giữ pool nhỏ ở ứng dụng.
- Công thức khởi điểm từ wiki của HikariCP: `connections ≈ (core_count × 2) + effective_spindle_count`, tính theo số core của **DB server**. Điều phản trực giác: **pool nhỏ thường nhanh hơn pool lớn**, vì DB với quá nhiều connection đồng thời sẽ tốn thời gian chuyển ngữ cảnh và tranh chấp khóa.

### 10.3. Kiến trúc đề xuất

```
                         ┌──────── CDN (static, cacheable GET) ────────┐
Client ──▶ DNS ──▶ L7 Load Balancer / API Gateway (rate limit, auth, TLS termination)
                                     │
                  ┌──────────────────┼──────────────────┐
             App instance 1 ... App instance N  (Spring Boot, stateless, K8s + HPA)
                  │  L1 cache (Caffeine)                │
                  ├──────────▶ Redis Cluster (L2 cache, rate limit, idempotency, session)
                  ├──────────▶ PostgreSQL primary (ghi) ──replication──▶ read replicas (đọc)
                  │               ▲ PgBouncer
                  └──────────▶ Kafka (ghi bất đồng bộ, event) ──▶ consumers (batch insert, notification, analytics)
```

Đọc sơ đồ từ trái sang phải: request đi qua DNS tới load balancer/API gateway (rate limit, xác thực, giải mã TLS). Nội dung tĩnh do CDN phục vụ. Gateway chia tải cho N instance Spring Boot stateless chạy trên Kubernetes, tự co giãn bằng **HPA** (Horizontal Pod Autoscaler). Mỗi instance có cache L1 (Caffeine), dùng chung Redis Cluster làm cache L2 và lưu trạng thái rate limit, idempotency, session. Ghi vào PostgreSQL primary qua PgBouncer, đọc từ read replica. Những việc không cần làm ngay thì đẩy vào Kafka để consumer xử lý sau.

### 10.4. Các lớp tối ưu

**1. Tầng web/ứng dụng**
- Stateless, scale ngang, HPA theo CPU hoặc theo số request mỗi giây.
- **Virtual threads** (Java 21, Spring Boot 3.2+, bật bằng `spring.threads.virtual.enabled=true`): mỗi request chạy trên một virtual thread, không còn bị giới hạn bởi 200 platform thread khi các thread chủ yếu ngồi chờ I/O. Nhưng nhớ rằng virtual threads **không làm DB nhanh hơn**: nút thắt chỉ chuyển sang connection pool. Cẩn thận hiện tượng **pinning** (virtual thread bị "ghim" vào platform thread khi chờ I/O bên trong khối `synchronized`), vấn đề này đã được cải thiện ở JDK 24 với JEP 491.
- Hoặc dùng **WebFlux** (reactive) nếu đội đã quen và toàn bộ stack là non-blocking (R2DBC, WebClient). Phức tạp hơn để viết và debug.
- JSON: tái sử dụng một `ObjectMapper` (Spring Boot đã làm sẵn), tránh serialize object lớn không cần thiết.
- Giảm việc trên đường đi nóng: không ghi log đồng bộ quá nhiều (dùng async appender), không gọi service ngoài khi không cần.
- JVM: heap phù hợp với giới hạn container (`-XX:MaxRAMPercentage`), dùng G1 (mặc định) hoặc ZGC Generational (JDK 21+) cho latency thấp; theo dõi thời gian GC pause.
- Timeout, circuit breaker, bulkhead cho mọi lời gọi ra ngoài.

**2. Caching**
- Đọc: cache-aside với Redis; L1 Caffeine cho dữ liệu cực nóng và ít đổi (cấu hình, danh mục). Mục tiêu hit rate trên 90%, để DB chỉ nhận vài trăm tới khoảng 1k QPS đọc.
- Chống stampede và avalanche (TTL có jitter, lock khi rebuild).
- HTTP cache và CDN cho các GET công khai.

**3. Database**
- Index đúng cho các query nóng; kiểm tra bằng `EXPLAIN ANALYZE`; bỏ N+1 (fetch join, `@EntityGraph`, batch fetching qua `hibernate.default_batch_fetch_size`).
- Read replica cho đọc: `@Transactional(readOnly = true)` + routing datasource (Phần 5.3).
- Ghi: bật **JDBC batch** (`hibernate.jdbc.batch_size`, `order_inserts=true`). Lưu ý `GenerationType.IDENTITY` **vô hiệu hóa batch insert** của Hibernate (vì Hibernate phải insert từng dòng để lấy id do DB sinh), nên dùng `SEQUENCE` với pooled optimizer hoặc UUID. Giữ transaction ngắn; không gọi HTTP trong transaction.
- Partition bảng lớn theo thời gian; archive dữ liệu cũ.
- Khi một primary không đủ sức ghi: shard theo key nghiệp vụ, hoặc chuyển phần ghi khối lượng lớn sang store phù hợp hơn (ví dụ Cassandra cho log, event).
- Tắt OSIV (`spring.jpa.open-in-view=false`).

**4. Bất đồng bộ hóa**
- Những việc không cần trả kết quả ngay (gửi email, cập nhật thống kê, ghi audit, đánh index cho search) đẩy sang Kafka.
- Nếu 10k là **ghi** và nghiệp vụ chấp nhận eventual consistency: API nhận request, validate, ghi vào Kafka (`acks=all`), trả `202 Accepted` kèm id. Consumer gom lô (ví dụ 500 bản ghi một lần) và batch insert vào DB. Client theo dõi trạng thái qua id. Kafka hấp thụ đỉnh tải, còn consumer ghi theo tốc độ DB chịu được.
- Dùng Outbox nếu cần ghi DB và phát event một cách nguyên tử.

**5. Bảo vệ hệ thống**
- Rate limit ở gateway. **Load shedding**: khi quá tải thì trả 503 sớm cho một phần request, thay vì nhận hết rồi để latency của mọi request bùng nổ.
- Graceful shutdown (`server.shutdown=graceful`) để rolling deploy không làm rớt request đang xử lý.
- Readiness probe đúng để load balancer không gửi traffic vào pod chưa sẵn sàng. JVM vừa khởi động thì JIT chưa tối ưu code (chưa "warm-up"), có thể cân nhắc chạy warm-up trước khi báo ready.

**6. Observability & kiểm chứng**
- Metric **RED** (Rate, Errors, Duration) theo từng endpoint, đặc biệt p99; số thread đang chờ connection trong HikariCP (pending); GC; Kafka consumer lag; Redis hit rate.
- Load test trên môi trường giống production, tăng dần tới 1.5–2 lần mục tiêu để tìm điểm gãy; chaos test (giết pod, làm chậm DB).
- Capacity planning: xác định số instance, số node cần cho đỉnh dự kiến.

### 10.5. Ví dụ cấu hình Spring Boot tham khảo

```yaml
server:
  shutdown: graceful
  tomcat:
    threads:
      max: 200                    # bỏ qua nếu dùng virtual threads
    accept-count: 100             # hàng đợi kết nối khi mọi thread bận
    connection-timeout: 5s
spring:
  threads:
    virtual:
      enabled: true               # Java 21 + Boot 3.2+
  lifecycle:
    timeout-per-shutdown-phase: 20s
  datasource:
    hikari:
      maximum-pool-size: 20       # nhỏ và đo đạc; nhân với số instance để kiểm tra giới hạn DB
      connection-timeout: 2000    # ms: fail nhanh thay vì chờ 30s mặc định
      max-lifetime: 1800000
  jpa:
    open-in-view: false
    properties:
      hibernate:
        jdbc:
          batch_size: 50
        order_inserts: true
        order_updates: true
        default_batch_fetch_size: 100
  data:
    redis:
      timeout: 200ms
```

Vài dòng đáng giải thích: `connection-timeout: 2000` cho Hikari nghĩa là nếu sau 2 giây vẫn không lấy được connection thì ném exception ngay, thay vì để request treo 30 giây (mặc định) làm thread bị chiếm. Redis `timeout: 200ms` cũng theo tinh thần "fail nhanh": cache chậm thì bỏ qua cache, đừng để cả request chậm theo.

### 10.6. Cách trình bày trong 5 phút

**Khi phỏng vấn, trả lời gọn như sau:** *"Tôi sẽ làm rõ 10k là đọc hay ghi. Giả sử 9k đọc, 1k ghi, p99 200 ms. Theo Little's Law với 50 ms mỗi request, có khoảng 500 request đồng thời; mỗi instance Spring Boot với virtual threads xử lý cỡ 1.5–2k request/giây theo load test, nên cần 8 instance, chạy 10 cho dư. Đọc qua Redis cache-aside với hit rate 90%, DB chỉ còn khoảng 900 QPS đọc, đặt lên 2 read replica. 1k ghi/giây vào PostgreSQL primary với transaction ngắn, batch, PgBouncer. Các side effect đẩy qua Kafka bằng Outbox. Gateway rate limit theo user, circuit breaker cho downstream. Giám sát p99, connection pool, consumer lag; load test gấp đôi tải trước khi go-live. Nếu ghi tăng lên 10k/giây, tôi chuyển sang mô hình nhận vào Kafka, trả 202, consumer batch insert, hoặc shard theo customerId."*

---

## Góc nhìn từ .NET

Kiến thức system design phần lớn độc lập với ngôn ngữ, nên kinh nghiệm .NET của bạn dùng được gần như nguyên vẹn. Chỉ có vài điểm khác biệt đáng nói.

**Mô hình thread là khác biệt quan trọng nhất khi nói về 10k TPS.** Dev .NET quen `async/await` từ lâu, nên tư duy "không chặn thread khi chờ I/O" là tự nhiên: Kestrel phục vụ rất nhiều request đồng thời với ít thread. Trong Java truyền thống (Spring MVC trên Tomcat), mỗi request chiếm trọn một platform thread từ đầu tới cuối, kể cả lúc chỉ ngồi chờ DB trả lời; vì vậy thread pool 200 là một giới hạn thật. Virtual threads (Java 21) là bước ngoặt: bạn viết code blocking bình thường nhưng JVM tự "nhả" thread thật khi chờ I/O, đạt hiệu quả tương tự `async/await` mà không phải đổi code. Hãy nhắc điều này trong phỏng vấn, nó cho thấy bạn hiểu cả hai thế giới.

**Rate limiting có sẵn trong .NET.** Từ .NET 7, `System.Threading.RateLimiting` và middleware rate limiting của ASP.NET Core cung cấp sẵn token bucket, fixed window, sliding window và concurrency limiter. Bên Java bạn dùng thư viện ngoài (Bucket4j, Resilience4j) hoặc làm ở gateway.

**Cache hai tầng.** `HybridCache` (.NET 9) gom L1 + L2 và chống stampede tích hợp. Bên Java chưa có thứ tương đương chuẩn trong Spring; bạn tự ghép Caffeine + Redis.

| Java / Spring | .NET | Ghi chú |
|---|---|---|
| Spring Cache `@Cacheable` | `IMemoryCache`, `IDistributedCache`, `HybridCache` (.NET 9), Output caching | `HybridCache` có L1+L2 và chống stampede tích hợp, tương tự tự ghép Caffeine + Redis. |
| Caffeine | `MemoryCache` | Cache trong process. |
| Spring Data Redis / Lettuce | StackExchange.Redis | Client Redis. |
| Bucket4j / Resilience4j RateLimiter | `System.Threading.RateLimiting` (.NET 7+), rate limiting middleware của ASP.NET Core | .NET có sẵn token bucket, fixed window, sliding window, concurrency limiter. |
| Spring Session Redis | Distributed session với `IDistributedCache` | Session dùng chung giữa các instance. |
| `AbstractRoutingDataSource` | Hai `DbContext` hoặc hai connection string cho primary/replica | Định tuyến đọc/ghi. |
| Tomcat thread pool / virtual threads | Kestrel + thread pool + `async/await` | .NET không bị nghẽn thread khi I/O nhờ async/await; Java đạt hiệu quả tương tự bằng virtual threads mà không đổi code blocking. |
| HikariCP | Connection pooling của ADO.NET (tích hợp trong provider, ví dụ Npgsql) | Java cấu hình pool tường minh hơn. |
| WebSocket STOMP | SignalR | SignalR có backplane Redis để scale out, giống session registry + pub/sub. |

---

## Câu hỏi phỏng vấn thường gặp

### Cơ bản

**Q1. Vertical và horizontal scaling khác nhau thế nào?**
<details><summary>Đáp án</summary>

Vertical là tăng tài nguyên cho một máy; horizontal là thêm máy và chia tải.

Vertical đơn giản, không đổi code, nhưng có giới hạn phần cứng, chi phí tăng phi tuyến và vẫn là single point of failure. Horizontal gần như không giới hạn và chịu lỗi tốt, nhưng đòi hỏi ứng dụng stateless, có load balancer và dữ liệu phân tán. Thực tế: tầng ứng dụng web scale ngang; DB thường scale dọc trước rồi mới thêm replica hoặc shard. Xem Phần 3.1.

**Điểm cộng:** nói được vì sao DB khó scale ngang hơn ứng dụng: DB giữ trạng thái, chia ra nhiều node phải giải quyết nhất quán, JOIN và transaction xuyên node.

</details>

**Q2. Vì sao ứng dụng phải stateless để scale ngang?**
<details><summary>Đáp án</summary>

Để request bất kỳ được phục vụ bởi instance bất kỳ, và thêm hay bớt instance không làm mất dữ liệu của người dùng.

Nếu session nằm trong bộ nhớ của instance 1, request tiếp theo rơi vào instance 2 sẽ không thấy session. Cách làm: session đưa vào Redis (Spring Session) hoặc dùng JWT; file upload đưa lên object storage; job định kỳ chỉ chạy một nơi nhờ ShedLock. Sticky session chỉ là giải pháp tạm vì tải lệch và mất session khi node chết.

**Điểm cộng:** nhắc rằng local cache vẫn được dùng nhưng chỉ là bản sao, không phải nguồn sự thật.

</details>

**Q3. Cache-aside hoạt động thế nào? Vì sao khi ghi nên xóa cache thay vì cập nhật?**
<details><summary>Đáp án</summary>

Đọc thì hỏi cache trước, miss mới đọc DB rồi nạp cache; ghi thì ghi DB rồi xóa cache. Xóa an toàn hơn cập nhật vì tránh được race giữa hai request ghi đồng thời.

Nếu cập nhật cache, hai request ghi có thể cập nhật cache theo thứ tự ngược với thứ tự ghi DB, làm cache giữ giá trị cũ cho tới hết TTL. Xóa thì lần đọc sau luôn nạp giá trị mới từ DB. Vẫn còn một cửa sổ race nhỏ (đọc giá trị cũ từ DB rồi ghi vào cache sau khi đã xóa), nên TTL đóng vai trò lưới an toàn. Ví dụ từng bước ở Phần 4.2.

**Điểm cộng:** nhắc kỹ thuật delayed double delete để thu hẹp cửa sổ race.

</details>

**Q4. `@Cacheable`, `@CachePut`, `@CacheEvict` khác nhau thế nào?**
<details><summary>Đáp án</summary>

`@Cacheable` trả từ cache nếu có và không chạy method; `@CachePut` luôn chạy method rồi ghi kết quả vào cache; `@CacheEvict` xóa entry (hoặc xóa hết với `allEntries = true`).

Cả ba hoạt động qua proxy giống `@Transactional`, nên bị ảnh hưởng bởi self-invocation: gọi `this.findById()` trong cùng class sẽ không có cache. Mặc định `@CacheEvict` chỉ xóa nếu method không ném exception (`beforeInvocation = false`).

**Điểm cộng:** nêu thêm `sync = true` để giảm stampede trong một JVM, và cảnh báo cấu hình serializer JSON thay cho JDK serialization mặc định.

</details>

**Q5. CAP theorem là gì?**
<details><summary>Đáp án</summary>

Khi có network partition, hệ phân tán phải chọn giữa consistency (trả dữ liệu mới nhất hoặc báo lỗi) và availability (luôn trả lời, có thể dữ liệu cũ).

Partition là điều chắc chắn xảy ra nên không phải lựa chọn; "chọn 2 trong 3" là cách nói gây hiểu lầm và "hệ CA" không có nghĩa trong hệ phân tán. C trong CAP là linearizability, khác C trong ACID. Lựa chọn có thể khác nhau theo từng thao tác. Xem Phần 5.1.

**Điểm cộng:** nêu PACELC: lúc không có partition vẫn phải đánh đổi giữa latency và consistency.

</details>

**Q6. Load balancer L4 và L7 khác nhau thế nào?**
<details><summary>Đáp án</summary>

L4 quyết định dựa trên IP và port, rất nhanh nhưng không hiểu HTTP; L7 hiểu HTTP nên route được theo path, header, cookie, nhưng tốn tài nguyên hơn.

L7 làm được SSL termination, rewrite, rate limit, xác thực. Ví dụ L4: AWS NLB; L7: AWS ALB, NGINX, Envoy, Spring Cloud Gateway. Hệ thống lớn thường dùng cả hai: L4 phía trước chịu lượng kết nối lớn, L7 phía sau định tuyến chi tiết.

**Điểm cộng:** nhắc LB cũng phải HA (active-passive với virtual IP hoặc managed LB) và nêu các thuật toán như least connections, power of two choices.

</details>

**Q7. CDN là gì? Khi nào dùng?**
<details><summary>Đáp án</summary>

CDN là mạng lưới server edge đặt ở nhiều nơi, cache nội dung gần người dùng để giảm latency và giảm tải cho server gốc.

Dùng cho static asset (ảnh, JS, CSS), media, và nội dung công khai có thể cache. Điều khiển bằng header `Cache-Control`, `ETag`. Invalidation tốt nhất là đặt tên file có hash, đổi nội dung thì đổi tên, thay vì purge. Pull CDN lấy từ origin khi miss lần đầu; push CDN thì bạn chủ động đẩy lên.

**Điểm cộng:** nêu signed URL cho nội dung riêng tư và vai trò chống DDoS, WAF của CDN.

</details>

**Q8. Idempotency key là gì?**
<details><summary>Đáp án</summary>

Là một mã duy nhất do client sinh cho mỗi thao tác logic và gửi kèm request, giúp server nhận ra request lặp lại và trả lại kết quả cũ thay vì xử lý lại.

Nhờ đó retry trở nên an toàn cho các thao tác vốn không idempotent như `POST /payments`. Server lưu key dưới unique constraint với trạng thái processing, xử lý xong thì lưu response. Request trùng key nhận lại response cũ; đang xử lý thì 409; cùng key khác body thì 422. Chi tiết ở Phần 8.1.

**Điểm cộng:** nhấn mạnh key phải được truyền xuyên suốt, xuống cả payment provider, và consumer phía sau cũng phải idempotent.

</details>

### Trung cấp

**Q9. Cache stampede, penetration, avalanche là gì và chống thế nào?**
<details><summary>Đáp án</summary>

Stampede là một key nóng hết hạn và rất nhiều request cùng nạp lại; penetration là request cho key không tồn tại nên luôn miss; avalanche là nhiều key cùng hết hạn hoặc cả cache sập.

Cách chống:
- Stampede: lock khi rebuild (single-flight), `sync = true` cục bộ, refresh-ahead.
- Penetration: cache giá trị null với TTL ngắn, Bloom filter, validate input.
- Avalanche: TTL có jitter, Redis HA, circuit breaker bảo vệ DB, local cache dự phòng.

Bảng và code ở Phần 4.5.

**Điểm cộng:** chỉ ra `sync = true` của Spring chỉ khóa trong một JVM, nên với nhiều instance cần khóa phân tán như Redisson.

</details>

**Q10. So sánh token bucket, leaky bucket, sliding window.**
<details><summary>Đáp án</summary>

Token bucket cho phép burst tới dung lượng thùng và giữ tốc độ trung bình theo tốc độ nạp; leaky bucket làm mượt output với tốc độ cố định; sliding window đếm theo cửa sổ trượt để tránh lỗi biên của fixed window.

Chi tiết: fixed window đơn giản nhưng có thể cho gấp đôi giới hạn ở biên cửa sổ; sliding log chính xác nhưng tốn bộ nhớ O(số request); sliding counter xấp xỉ tốt với bộ nhớ O(1). Khi phân tán, dùng Redis + Lua script để thao tác nguyên tử. Xem Phần 7.2 và 7.3.

**Điểm cộng:** giải thích được ví dụ tính sliding counter (30 + 80 × 0.75 = 90) và nói khi nào chọn leaky bucket (downstream cần tốc độ đều như nhà mạng SMS).

</details>

**Q11. Replication và sharding khác nhau thế nào?**
<details><summary>Đáp án</summary>

Replication sao chép **cùng dữ liệu** sang nhiều node; sharding chia **dữ liệu khác nhau** sang nhiều node.

Replication tăng khả năng đọc và chịu lỗi, nhưng không tăng khả năng ghi (với single leader, mọi lệnh ghi vẫn vào một node). Sharding tăng khả năng ghi và dung lượng, đổi lại mất JOIN và transaction xuyên shard. Thực tế thường kết hợp: mỗi shard có replica riêng.

**Điểm cộng:** nhắc replication lag và hệ quả read-your-writes khi đọc từ replica.

</details>

**Q12. Chọn shard key thế nào?**
<details><summary>Đáp án</summary>

Chọn cột có cardinality cao, phân bố đều, và xuất hiện trong phần lớn các query.

Nếu query không chứa shard key, hệ thống phải hỏi mọi shard (scatter-gather). Tránh hot spot: không dùng timestamp tăng dần với range sharding vì dữ liệu mới dồn vào một shard. Ví dụ tốt: `customer_id` cho đơn hàng, `conversation_id` cho chat.

**Điểm cộng:** nhắc celebrity problem và hot tenant: tách riêng tenant lớn hoặc chia nhỏ key nóng.

</details>

**Q13. Consistent hashing giải quyết vấn đề gì?**
<details><summary>Đáp án</summary>

Nó giải quyết việc khi thêm hay bớt node, gần như mọi key phải đổi chỗ nếu dùng `hash % N`.

Consistent hashing đặt cả node và key lên một vòng hash; mỗi key thuộc về node đầu tiên gặp được theo chiều kim đồng hồ. Thêm một node chỉ lấy đi các key nằm giữa nó và node đứng trước, nên chỉ khoảng 1/N số key phải di chuyển. Virtual nodes (mỗi node thật có nhiều vị trí trên vòng) giúp phân bố đều hơn. Được dùng trong Cassandra, DynamoDB, client sharding của Redis, load balancer.

**Điểm cộng:** giải thích bằng ví dụ số: với `hash % N` khi tăng N từ 4 lên 5, khoảng 80% key đổi chỗ; với consistent hashing chỉ khoảng 20%.

</details>

**Q14. Read replica gây vấn đề gì? Giải quyết?**
<details><summary>Đáp án</summary>

Vấn đề chính là replication lag: replica chậm hơn primary, nên người dùng có thể không thấy dữ liệu chính mình vừa ghi, hoặc lần đọc sau thấy dữ liệu cũ hơn lần đọc trước.

Hai hiện tượng đó vi phạm read-your-writes và monotonic reads. Cách giải quyết: đọc từ primary trong một khoảng thời gian sau khi người dùng ghi, hoặc cho những thao tác quan trọng; gắn session của người dùng với một replica cố định; theo dõi lag và loại bỏ replica có lag cao khỏi pool đọc.

**Điểm cộng:** nhắc chi tiết kỹ thuật trong Spring: `AbstractRoutingDataSource` phải bọc trong `LazyConnectionDataSourceProxy` thì định tuyến theo `readOnly` mới đúng.

</details>

**Q15. Thiết kế URL shortener: sinh short code thế nào?**
<details><summary>Đáp án</summary>

Tôi ưu tiên counter phân tán kết hợp Base62: mỗi instance được cấp một range ID để tránh va chạm và tránh nghẽn, 7 ký tự đủ cho khoảng 3.5 nghìn tỷ URL.

Phương án thay thế là hash URL rồi lấy 7 ký tự, nhưng phải xử lý va chạm. Nếu yêu cầu code không đoán được, xáo trộn ID bằng một phép hoán vị khả nghịch trước khi encode. Redirect dùng 302 nếu cần thống kê click. Lời giải đầy đủ ở Phần 9.1.

**Điểm cộng:** nêu Bloom filter chống penetration và analytics bất đồng bộ qua Kafka để không làm chậm redirect.

</details>

**Q16. Vì sao `@Transactional` + `@CacheEvict` có thể gây cache cũ?**
<details><summary>Đáp án</summary>

Vì việc xóa cache có thể chạy trước khi transaction commit, và trong khoảng hở đó một request khác nạp lại giá trị cũ vào cache.

Từng bước: cache bị xóa; request B miss cache và đọc DB; DB vẫn trả giá trị cũ vì transaction của request A chưa commit; B ghi giá trị cũ vào cache; A commit. Cache giữ giá trị cũ tới hết TTL. Cách xử lý: cache manager transaction-aware (chỉ evict sau commit), evict trong `@TransactionalEventListener(AFTER_COMMIT)`, và TTL làm lưới an toàn.

**Điểm cộng:** nêu tên cụ thể `TransactionAwareCacheManagerProxy` hoặc `RedisCacheManager.builder(...).transactionAware()`.

</details>

### Senior

**Q17. Thiết kế hệ thống chịu 10k TPS với Spring Boot.**
<details><summary>Đáp án</summary>

Làm rõ đọc/ghi và latency, dùng Little's Law tính concurrency, rồi thiết kế theo từng lớp: ứng dụng stateless scale ngang, cache nhiều tầng, DB tối ưu, bất đồng bộ hóa, bảo vệ hệ thống, observability.

Các ý chính (chi tiết ở Phần 10): stateless + scale ngang + HPA; virtual threads; cache nhiều tầng với hit rate cao; DB tối ưu index, read replica, batch, PgBouncer, partition hoặc shard khi cần; async qua Kafka cho phần không cần đồng bộ và để hấp thụ đỉnh ghi; rate limit, circuit breaker, load shedding; giám sát; load test để xác nhận con số. Có sẵn bài nói 5 phút ở Phần 10.6.

**Điểm cộng:** nói rõ con số chỉ là giả định cần đo, và chỉ ra bottleneck thật thường là DB và connection pool, không phải Tomcat.

</details>

**Q18. Thiết kế hệ thống flash sale bán 1,000 sản phẩm cho 1 triệu người cùng lúc.**
<details><summary>Đáp án</summary>

Ý tưởng cốt lõi là chặn đại đa số request ở các lớp ngoài và trong Redis, để chỉ khoảng 1,000 request thành công đi tới DB.

Các lớp:
- Tĩnh hóa trang sản phẩm qua CDN; nút mua chỉ mở đúng giờ (token phát từ server).
- Gateway rate limit theo user, chặn bot (captcha).
- Tồn kho nằm trong Redis: Lua script kiểm tra và giảm nguyên tử; hết hàng trả "sold out" ngay. Đa số request kết thúc ở đây, không chạm DB.
- Request thành công ghi vào Kafka; consumer tạo đơn trong DB với tốc độ kiểm soát; mỗi user một đơn (Redis `SET NX` kèm unique constraint ở DB).
- Đơn không thanh toán trong N phút thì hoàn tồn kho (delayed message hoặc TTL).
- Đối soát Redis với DB sau sự kiện. Chuẩn bị trước: warm cache, scale trước, load test.

**Điểm cộng:** nói về chống oversell nhiều lớp (Redis Lua là lớp chính, câu UPDATE có điều kiện ở DB là lớp bảo vệ cuối) và về trải nghiệm người dùng khi bị từ chối.

</details>

**Q19. Thiết kế hệ thống thanh toán đảm bảo không trừ tiền hai lần.**
<details><summary>Đáp án</summary>

Kết hợp idempotency key xuyên suốt, state machine có unique constraint, xử lý trạng thái không rõ bằng truy vấn lại thay vì retry mù quáng, và đối soát định kỳ.

Chi tiết:
- Idempotency key ở API và truyền xuống payment provider.
- State machine thanh toán lưu trong DB với unique constraint.
- Timeout thì chuyển trạng thái `UNKNOWN`, truy vấn lại provider hoặc chờ webhook.
- Webhook xác thực chữ ký và xử lý idempotent.
- Ledger double-entry, append-only.
- Reconciliation hằng ngày với báo cáo của provider.
- Outbox cho event; audit đầy đủ.

**Điểm cộng:** giải thích vì sao retry mù quáng nguy hiểm: timeout không có nghĩa là thất bại, có thể provider đã trừ tiền rồi.

</details>

**Q20. Thiết kế chat system: làm sao gửi tin tới người nhận đang kết nối ở server khác?**
<details><summary>Đáp án</summary>

Dùng session registry để biết người nhận đang kết nối ở gateway nào, và một kênh giữa các node để chuyển tin tới gateway đó.

Session registry thường là Redis (`userId → gateway node`). Kênh giữa các node có thể là Redis Pub/Sub, Kafka (topic hoặc partition theo gateway), hoặc gọi trực tiếp node. Gateway nhận tin từ kênh và đẩy xuống client qua WebSocket. Người nhận offline thì lưu lại và gửi push notification. Tin nhắn lưu trong Cassandra, partition theo conversation, message ID tăng theo thời gian để giữ thứ tự; `client_msg_id` giúp idempotent khi gửi lại. Xem Phần 9.5.

**Điểm cộng:** nói về fan-out on write và on read cho nhóm lớn, và cách đồng bộ đa thiết bị bằng "last seen message id".

</details>

**Q21. Khi Redis cache chết hoàn toàn, hệ thống của bạn phản ứng thế nào?**
<details><summary>Đáp án</summary>

Nếu không chuẩn bị, toàn bộ tải đổ vào DB và DB sập theo (avalanche); vì vậy phải chuẩn bị nhiều lớp phòng thủ từ trước.

Các lớp:
- Redis HA (Sentinel hoặc Cluster, trải trên nhiều availability zone).
- Timeout ngắn cho Redis client để request không bị treo khi Redis chết.
- Circuit breaker quanh cache, fallback sang L1 local cache.
- Rate limit và load shedding để bảo vệ DB.
- Tắt các tính năng không thiết yếu bằng feature flag.
- Khi Redis hồi phục, warm-up dần dần để tránh stampede.

**Điểm cộng:** nhấn mạnh nguyên tắc "cache là tối ưu, không phải phụ thuộc bắt buộc": hệ thống phải chạy được (chậm hơn) khi không có cache.

</details>

**Q22. Strong consistency hay eventual consistency cho từng phần của e-commerce?**
<details><summary>Đáp án</summary>

Chọn theo từng use case, không chọn một mức cho cả hệ thống.

Strong: thanh toán, trừ tồn kho khi đặt hàng, số dư ví. Eventual: danh mục sản phẩm, đánh giá, gợi ý, số lượt xem, search index, thông báo. Read-your-writes: giỏ hàng và đơn vừa đặt của chính người dùng (họ phải thấy ngay, người khác thấy chậm cũng được).

**Điểm cộng:** giải thích chi phí của strong consistency (latency, khó scale) để biện minh vì sao không dùng nó cho mọi thứ.

</details>

**Q23. Làm sao sinh ID duy nhất toàn cục trong hệ phân tán?**
<details><summary>Đáp án</summary>

Có nhiều cách, chọn theo yêu cầu về khả năng sắp xếp, kích thước và tính đoán được.

Các phương án:
- **UUIDv4**: ngẫu nhiên, không sắp xếp được, làm index B-tree phân mảnh vì insert vào vị trí ngẫu nhiên.
- **UUIDv7** (RFC 9562): có timestamp ở đầu nên sắp xếp được theo thời gian, thân thiện với index.
- **Snowflake**: 64-bit gồm timestamp + machine id + sequence; cần quản lý machine id và nhạy cảm với lệch đồng hồ.
- **DB sequence cấp phát theo block** (pooled optimizer của Hibernate).
- **Ticket server**: một server chuyên cấp ID.

**Điểm cộng:** giải thích vì sao UUIDv4 làm chậm insert trên B-tree index (page split, cache kém) và vì sao UUIDv7 khắc phục được.

</details>

**Q24. Hệ thống chậm dần khi dữ liệu tăng lên vài trăm triệu dòng, bạn làm gì?**
<details><summary>Đáp án</summary>

Đo trước rồi mới sửa, và đi từ rẻ đến đắt: tối ưu query, partition và archive, tách tải đọc, cuối cùng mới shard.

Các bước:
1. Tìm query chậm bằng `pg_stat_statements` và `EXPLAIN ANALYZE`.
2. Index phù hợp: composite, covering, partial index.
3. Tránh `OFFSET` lớn, chuyển sang keyset pagination (`WHERE id > :lastId`).
4. Partition theo thời gian và archive dữ liệu cũ.
5. Đưa báo cáo sang read replica hoặc sang OLAP/data warehouse.
6. Thêm cache; cân nhắc denormalize hoặc CQRS read model.
7. Cuối cùng mới shard.

**Điểm cộng:** giải thích vì sao `OFFSET 1000000` chậm: DB vẫn phải đọc và bỏ qua một triệu dòng.

</details>

**Q25. Bạn sẽ giám sát gì cho hệ thống 10k TPS và đặt SLO thế nào?**
<details><summary>Đáp án</summary>

Định nghĩa SLI từ góc nhìn người dùng (tỉ lệ thành công, latency p99), đặt SLO cho chúng, cảnh báo theo tốc độ tiêu hao error budget, và có metric hỗ trợ để tìm nguyên nhân.

**SLI** (Service Level Indicator) là chỉ số đo được, ví dụ tỉ lệ request thành công và latency p99 theo endpoint quan trọng. **SLO** (Service Level Objective) là mục tiêu cho SLI, ví dụ 99.9% request thành công và p99 < 300 ms trong 30 ngày. Phần 0.1% còn lại là **error budget**. Cảnh báo theo **burn rate** (tốc độ tiêu hao error budget), cả nhanh lẫn chậm. Metric hỗ trợ: RPS, error rate, saturation (CPU, heap, GC, HikariCP pending, thread), Redis hit rate và latency, Kafka lag, DB replication lag. Kèm dashboard và distributed tracing.

**Điểm cộng:** giải thích vì sao cảnh báo theo burn rate tốt hơn cảnh báo theo ngưỡng cứng: ít báo động giả mà vẫn bắt được sự cố nghiêm trọng sớm.

</details>

---

## Bẫy thường gặp & câu hỏi follow-up

1. **Nhảy vào vẽ kiến trúc ngay.**
   - (a) Sai: vừa nghe đề đã vẽ microservices, Kafka, Redis.
   - (b) Vì sao sai: chưa biết quy mô và yêu cầu thì mọi lựa chọn đều là đoán; interviewer đánh giá cách suy nghĩ chứ không phải sơ đồ.
   - (c) Đúng: hỏi yêu cầu, ước lượng tải, rồi mới thiết kế theo framework 7 bước.

2. **"Dùng microservices + Kafka + Kubernetes" cho mọi đề.**
   - (a) Sai: liệt kê công nghệ thời thượng mà không giải thích.
   - (b) Vì sao sai: mỗi công nghệ thêm độ phức tạp; không có lý do thì là golden hammer.
   - (c) Đúng: bắt đầu đơn giản, mỗi thành phần thêm vào phải gắn với một bottleneck hoặc yêu cầu cụ thể.

3. **"CAP: chọn 2 trong 3", hoặc nói hệ thống là "CA".**
   - (a) Sai: coi P là một lựa chọn.
   - (b) Vì sao sai: partition chắc chắn xảy ra trong hệ phân tán; "CA" chỉ đúng với một node.
   - (c) Đúng: khi partition, chọn C hay A; bổ sung PACELC cho lúc bình thường.

4. **Cache không có chiến lược invalidation.**
   - (a) Sai: "thêm Redis cache là xong".
   - (b) Vì sao sai: follow-up chắc chắn là "dữ liệu thay đổi thì sao?", và không trả lời được là mất điểm.
   - (c) Đúng: nêu cách xóa khi ghi, TTL làm lưới an toàn, và invalidation theo event nếu nhiều service.

5. **Không nhắc idempotency.**
   - (a) Sai: thiết kế có retry, message queue, thanh toán mà không nói gì về xử lý trùng.
   - (b) Vì sao sai: retry và at-least-once delivery chắc chắn tạo ra request/message trùng.
   - (c) Đúng: idempotency key cho API, consumer idempotent, unique constraint làm lớp cuối.

6. **Tăng connection pool lên 500 để chịu tải.**
   - (a) Sai: "nhiều request thì tăng pool cho nhiều connection".
   - (b) Vì sao sai: DB với quá nhiều connection đồng thời tốn thời gian chuyển ngữ cảnh và tranh chấp khóa, chậm đi chứ không nhanh lên; nhân với số instance còn vượt giới hạn DB.
   - (c) Đúng: pool nhỏ, đo đạc, theo công thức của HikariCP; dùng PgBouncer khi có nhiều instance.

7. **Tin rằng virtual threads làm mọi thứ nhanh hơn.**
   - (a) Sai: "bật virtual threads là chịu được 10k TPS".
   - (b) Vì sao sai: virtual threads chỉ giúp khi nghẽn do thread phải chờ I/O; không giúp với tác vụ nặng CPU hay DB chậm, và nút thắt sẽ chuyển sang connection pool.
   - (c) Đúng: giải thích rõ phạm vi tác dụng và nhắc pinning.

8. **Dùng fixed window rate limit mà không biết vấn đề biên cửa sổ.**
   - (a) Sai: chọn fixed window vì đơn giản và dừng ở đó.
   - (b) Vì sao sai: có thể cho gấp đôi giới hạn trong khoảng một giây quanh biên.
   - (c) Đúng: nêu nhược điểm và đề xuất token bucket hoặc sliding window counter.

9. **Sharding quá sớm.**
   - (a) Sai: DB chậm là đề xuất shard ngay.
   - (b) Vì sao sai: sharding đắt nhất và khó quay lại nhất; follow-up là "trước khi shard bạn đã thử gì?".
   - (c) Đúng: đi theo trình tự ở Phần 6.1.

10. **Dùng 301 cho URL shortener.**
    - (a) Sai: chọn 301 vì "permanent".
    - (b) Vì sao sai: trình duyệt cache chuyển hướng nên không đếm được click; interviewer sẽ hỏi "làm sao đếm click?".
    - (c) Đúng: 302 nếu cần thống kê, 301 nếu ưu tiên giảm tải và không cần thống kê.

11. **Không tính tới hot key hoặc hot partition.**
    - (a) Sai: giả định tải phân bố đều.
    - (b) Vì sao sai: người nổi tiếng, sản phẩm flash sale dồn tải vào một key hay một shard.
    - (c) Đúng: local cache L1, nhân bản key, tách riêng tenant lớn.

12. **Không trả lời được "nếu traffic tăng 10 lần thì thành phần nào gãy đầu tiên?".**
    - (a) Sai: "thêm server là được".
    - (b) Vì sao sai: tầng ứng dụng stateless dễ scale; cái gãy trước là các thành phần có trạng thái.
    - (c) Đúng: liệt kê theo thứ tự, thường là DB ghi, rồi connection, rồi cache hot key, rồi partition của broker.

13. **Đưa con số benchmark như chân lý.**
    - (a) Sai: "một instance Spring Boot chịu được 5,000 TPS".
    - (b) Vì sao sai: con số phụ thuộc phần cứng, logic, payload; interviewer có thể hỏi vặn nguồn.
    - (c) Đúng: luôn nói "đây là giả định, tôi sẽ xác nhận bằng load test".

---

## Bài tập thực hành

1. **Spring Cache + Redis**: xây API `GET /products/{id}` với `@Cacheable` lưu trên Redis, TTL riêng theo cache, serializer JSON. Viết test chứng minh self-invocation không cache. Đo latency có và không có cache bằng k6.
2. **Cache stampede**: cho một key nóng hết hạn rồi bắn 1,000 request đồng thời; đếm số query vào DB. Áp dụng `sync=true`, rồi khóa Redisson, so sánh kết quả.
3. **Rate limiter**: cài đặt token bucket bằng Redis Lua (như Phần 7.3) dưới dạng `HandlerInterceptor`, trả 429 kèm `Retry-After`. Viết test với 3 instance chạy song song (Testcontainers Redis).
4. **Idempotency key**: cài đặt `POST /payments` với bảng `idempotency_record`; test gửi đồng thời hai request cùng key, và gửi cùng key nhưng khác body.
5. **URL shortener mini**: Spring Boot + PostgreSQL + Redis, sinh code bằng sequence cấp theo block + Base62, redirect 302, đẩy click event vào Kafka.
6. **Load test 10k TPS (thu nhỏ)**: chạy ứng dụng với Tomcat thread mặc định và với virtual threads, endpoint gọi DB có độ trễ giả lập 50 ms; quan sát throughput, HikariCP pending, p99 khi tăng tải. Rút ra nút thắt.

---

## Tài liệu tham khảo

- Martin Kleppmann — *Designing Data-Intensive Applications* (O'Reilly) — tài liệu số 1 cho replication, partitioning, consistency
- Alex Xu — *System Design Interview – An Insider's Guide* (Vol. 1 & 2)
- Spring Framework Reference — Cache Abstraction: https://docs.spring.io/spring-framework/reference/
- Spring Boot Reference (Caching, Redis, Virtual threads): https://docs.spring.io/spring-boot/
- Spring Data Redis: https://docs.spring.io/spring-data/redis/reference/
- Redis documentation: https://redis.io/docs/
- HikariCP wiki "About Pool Sizing": https://github.com/brettwooldridge/HikariCP/wiki
- Bucket4j: https://bucket4j.com/
- Stripe API docs — Idempotent requests: https://docs.stripe.com/
- AWS Architecture Blog — Exponential Backoff And Jitter: https://aws.amazon.com/blogs/architecture/
- Google SRE Book (SLO, load shedding, cascading failures): https://sre.google/books/
- RFC 9562 (UUIDv7): https://www.rfc-editor.org/
- The System Design Primer: https://github.com/donnemartin/system-design-primer
