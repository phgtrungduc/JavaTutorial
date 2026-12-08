# 15.1. Idempotency và retry an toàn

> Mức độ ưu tiên: ⭐⭐⭐ (rất hay hỏi ở vòng system design và vòng senior, đặc biệt với hệ thống thanh toán, đặt lệnh, đặt vé) — Thời gian ôn đề xuất: 6–8 giờ

## Mục lục

- [Checklist kiến thức cần nắm](#checklist-kiến-thức-cần-nắm)
- [Phần 1: Bài toán gốc, timeout không có nghĩa là thất bại](#phần-1-bài-toán-gốc-timeout-không-có-nghĩa-là-thất-bại)
- [Phần 2: Idempotency key cho API theo kiểu Stripe](#phần-2-idempotency-key-cho-api-theo-kiểu-stripe)
- [Phần 3: Những thiết kế idempotency sai phổ biến](#phần-3-những-thiết-kế-idempotency-sai-phổ-biến)
- [Phần 4: Implement bằng Spring Boot 3](#phần-4-implement-bằng-spring-boot-3)
- [Phần 5: Idempotency end-to-end xuống các tầng dưới](#phần-5-idempotency-end-to-end-xuống-các-tầng-dưới)
- [Phần 6: Trạng thái UNKNOWN và đối soát](#phần-6-trạng-thái-unknown-và-đối-soát)
- [Phần 7: Idempotent consumer nâng cao](#phần-7-idempotent-consumer-nâng-cao)
- [Phần 8: Retry an toàn, backoff và jitter](#phần-8-retry-an-toàn-backoff-và-jitter)
- [Phần 9: Retry storm và retry amplification](#phần-9-retry-storm-và-retry-amplification)
- [Phần 10: Resilience4j Retry đúng cách](#phần-10-resilience4j-retry-đúng-cách)
- [Góc nhìn từ .NET](#góc-nhìn-từ-net)
- [Câu hỏi phỏng vấn thường gặp](#câu-hỏi-phỏng-vấn-thường-gặp)
- [Bẫy thường gặp & câu hỏi follow-up](#bẫy-thường-gặp--câu-hỏi-follow-up)
- [Bài tập thực hành](#bài-tập-thực-hành)
- [Tài liệu tham khảo](#tài-liệu-tham-khảo)

## Checklist kiến thức cần nắm

Sau khi học xong file này, bạn nên tự kiểm tra xem mình đã làm được những việc sau chưa:

- [ ] Giải thích được bằng một kịch bản cụ thể vì sao "timeout" không có nghĩa là "thất bại", và vì sao bên gọi không bao giờ tự biết chắc kết quả khi mạng đứt giữa chừng.
- [ ] Định nghĩa được idempotency theo nghĩa toán học và theo nghĩa thực dụng của API ("gọi N lần, tác động lên hệ thống như gọi 1 lần, và nhận cùng một câu trả lời").
- [ ] Thiết kế được một idempotency key layer kiểu Stripe: client sinh key, server lưu `{trạng thái, request fingerprint, response}`, xử lý đúng 4 tình huống: key mới, key đang PROCESSING, key đã COMPLETED, key trùng nhưng body khác.
- [ ] Nhớ các mã trạng thái mà IETF draft "The Idempotency-Key HTTP Header Field" đề xuất: 400 khi thiếu key, 409 khi request trước còn đang xử lý, 422 khi dùng lại key với payload khác.
- [ ] Chỉ ra được ít nhất 4 thiết kế sai phổ biến (khóa key rồi không nhả khi lỗi, trả lỗi "duplicate" cho request trùng, bỏ qua khi key rỗng, coi timeout là FAILED) và hậu quả của từng cái.
- [ ] Tự viết được idempotency filter trong Spring Boot 3 dùng bảng DB có unique constraint hoặc Redis `SET NX`, xử lý được race khi 2 request trùng đến cùng lúc và trường hợp server chết giữa chừng.
- [ ] Giải thích được vì sao idempotency chỉ ở cổng API là chưa đủ, và biết truyền tính idempotent xuống dưới bằng deterministic ID, natural key, unique constraint, upsert.
- [ ] Thiết kế được trạng thái UNKNOWN và job đối soát (reconciliation) khi gọi hệ thống bên ngoài bị timeout.
- [ ] Nêu được các vấn đề nâng cao của idempotent consumer: eventId phải tất định, side effect ra ngoài DB, version check khi sai thứ tự, thao tác cộng dồn, cửa sổ chống trùng.
- [ ] Phân biệt được method HTTP nào retry an toàn, lỗi nào nên retry và lỗi nào tuyệt đối không.
- [ ] Viết được công thức exponential backoff với full jitter và giải thích vì sao thiếu jitter thì các client retry "đồng loạt".
- [ ] Tính được retry amplification (3 tầng × 3 lần thử = 27 lần) và đề xuất được retry budget, chỉ retry ở một tầng.
- [ ] Cấu hình được Resilience4j Retry đúng cách: chọn exception được retry, backoff có jitter, thứ tự với CircuitBreaker và `@Transactional`, tránh bẫy self-invocation.
- [ ] Kể được các ví dụ thực tế: Stripe `Idempotency-Key`, AWS EC2 `ClientToken`, Amazon Builders' Library, Adyen `idempotency-key`, PayPal `PayPal-Request-Id`, FIX `ClOrdID`.

---

## Phần 1: Bài toán gốc, timeout không có nghĩa là thất bại

### 1.1. Bài toán: khách hàng bị trừ tiền hai lần

Hãy tưởng tượng một ứng dụng ví điện tử. Người dùng bấm "Thanh toán 500.000đ" cho một đơn hàng. Luồng đi như sau:

```
App di động ──► API Gateway ──► payment-service ──► core-banking (hệ thống lõi ngân hàng)
```

`payment-service` được viết rất "bình thường":

```java
@PostMapping("/payments")
public PaymentResponse pay(@RequestBody PaymentRequest req) {
    // Gọi sang core banking để trừ tiền, timeout 3 giây
    BankResult result = bankClient.debit(req.accountId(), req.amount());
    Payment p = paymentRepository.save(Payment.success(req, result.txnRef()));
    return PaymentResponse.from(p);
}
```

Một hôm, core banking chậm do đang chạy batch cuối ngày. Diễn biến từng bước:

1. Lúc 10:00:00.000 app gửi `POST /payments` với số tiền 500.000đ.
2. `payment-service` gọi `bankClient.debit(...)`. Core banking nhận được lệnh, **trừ tiền thành công** lúc 10:00:02.900, và bắt đầu gửi response về.
3. Nhưng response bị chậm trên đường về (mạng nghẽn, GC pause, load balancer...). Đến 10:00:03.000, `payment-service` hết 3 giây chờ, ném `SocketTimeoutException`, trả `500` cho app.
4. App hiện "Thanh toán thất bại, vui lòng thử lại". Người dùng bấm lại.
5. Lần này mọi thứ nhanh, core banking trừ thêm 500.000đ nữa.

Kết quả: khách bị trừ **1.000.000đ** cho một đơn hàng 500.000đ. Sáng hôm sau tổng đài nhận khiếu nại, đội vận hành phải tra log thủ công và hoàn tiền.

Điều đáng sợ là **không có dòng code nào "sai" theo nghĩa thông thường**. Mọi thứ đều chạy đúng như được viết. Lỗi nằm ở một giả định ngầm: "nếu tôi không nhận được câu trả lời thì việc đó chưa xảy ra".

### 1.2. Bản chất: ba kết quả chứ không phải hai

Khi gọi một hàm trong cùng process, chỉ có hai khả năng: hàm trả về (thành công) hoặc ném exception (thất bại). Khi gọi qua mạng, có **ba** khả năng:

1. **Thành công**: nhận được response 2xx.
2. **Thất bại rõ ràng**: nhận được response lỗi, ví dụ 400 "số dư không đủ", hoặc kết nối bị từ chối ngay (`Connection refused`, nghĩa là request chắc chắn chưa đi tới server).
3. **Không biết (unknown outcome)**: timeout, connection reset giữa chừng, server trả 502/504 từ một proxy ở giữa. Request **có thể** chưa tới nơi, **có thể** đã tới và đang xử lý, **có thể** đã xử lý xong và chỉ có response bị mất.

Hãy xem ba thời điểm mạng có thể đứt:

```
Client                        Server
  │ ── request ──X                    (a) mất trên đường đi: server chưa làm gì
  │
  │ ── request ──────────────► │
  │                            │ xử lý... (b) server chết giữa chừng: làm được một nửa?
  │
  │ ── request ──────────────► │
  │                            │ xử lý xong, ghi DB, commit
  │                X── response│      (c) mất trên đường về: server ĐÃ làm xong
  │
  ▼ Cả ba trường hợp, client đều chỉ thấy cùng một thứ: TIMEOUT
```

Ở phía client, ba trường hợp này **trông giống hệt nhau**. Không có cách nào phân biệt chỉ bằng thông tin client đang có. Đây là một dạng của bài toán kinh điển **Two Generals' Problem**: qua một kênh truyền không tin cậy, hai bên không bao giờ đạt được sự chắc chắn tuyệt đối rằng bên kia đã nhận được thông điệp.

Một phép so sánh đời thường: bạn chuyển khoản qua ứng dụng ngân hàng, màn hình quay mãi rồi báo "Hết thời gian chờ". Bạn có chuyển lại không? Người cẩn thận sẽ **kiểm tra lịch sử giao dịch** trước. Đó chính là hai chiến lược ta sẽ học: hoặc làm cho việc "chuyển lại" trở nên vô hại (idempotency), hoặc "hỏi lại xem chuyện gì đã xảy ra" (reconciliation).

### 1.3. Hai cách ngây thơ và vì sao cả hai đều hỏng

**Cách ngây thơ 1: "Timeout thì coi như thất bại, cho retry."** Như kịch bản 1.1, dẫn tới làm hai lần (double charge, đặt lệnh trùng, gửi hai kiện hàng).

**Cách ngây thơ 2: "Timeout thì coi như thất bại, KHÔNG retry, báo lỗi cho người dùng."** Nghe có vẻ an toàn hơn, nhưng thực ra cũng sai: trong trường hợp (c), tiền đã bị trừ nhưng hệ thống của bạn ghi nhận giao dịch là FAILED. Khách mất tiền mà đơn hàng không được giao, và hệ thống của bạn lệch sổ với ngân hàng. Bạn chỉ đổi lỗi "làm hai lần" thành lỗi "làm rồi mà không biết".

**Cách ngây thơ 3: "Tăng timeout lên 60 giây."** Giảm xác suất chứ không loại bỏ vấn đề. Mạng vẫn có thể đứt sau khi server xử lý xong. Timeout dài còn làm cạn thread pool khi hệ thống phía sau chậm.

Bài học cốt lõi: **trong hệ thống phân tán, retry là không thể tránh** (app sẽ retry, gateway có thể retry, người dùng sẽ bấm lại, message broker sẽ giao lại). Vì vậy câu hỏi đúng không phải là "làm sao để không bao giờ retry" mà là "làm sao để retry trở nên vô hại".

### 1.4. Giải pháp: idempotency

**Idempotent** (tạm dịch: lũy đẳng) là tính chất của một thao tác mà thực hiện nhiều lần cho cùng kết quả như thực hiện một lần. Trong toán học: `f(f(x)) = f(x)`. Ví dụ đời thường:
- Nút "gọi thang máy": bấm 1 lần hay 10 lần, thang máy vẫn chỉ đến một lần. Đây là thao tác idempotent.
- Nút "cho thêm 1 ly trà sữa vào giỏ": bấm 10 lần là 10 ly. Không idempotent.

Trong ngữ cảnh API, ta dùng định nghĩa thực dụng hơn, gồm hai vế:
1. **Về tác động (side effect)**: gọi N lần, trạng thái hệ thống thay đổi như gọi đúng 1 lần.
2. **Về câu trả lời**: các lần gọi lặp lại nhận được câu trả lời **tương đương về ý nghĩa** với lần đầu (Amazon gọi là "semantically equivalent response"). Vế này hay bị bỏ quên, và Phần 3 sẽ cho thấy vì sao quên nó cũng gây hỏng.

Một số thao tác **tự nhiên** đã idempotent:
- `UPDATE account SET status = 'LOCKED' WHERE id = 42`: chạy bao nhiêu lần cũng vậy.
- `DELETE FROM cart_item WHERE id = 7`: lần thứ hai không xóa thêm gì.
- `PUT /users/42` với toàn bộ object: ghi đè cùng một giá trị.

Còn những thao tác "tạo mới" và "cộng dồn" thì không tự nhiên idempotent:
- `INSERT INTO payment ...` với id tự tăng: mỗi lần chạy tạo một dòng mới.
- `UPDATE account SET balance = balance - 500000`: mỗi lần chạy trừ thêm.
- `POST /orders`: mỗi lần tạo một đơn mới.

Mà chính những thao tác này lại là thao tác quan trọng nhất (trừ tiền, đặt lệnh, tạo đơn). Phần còn lại của tài liệu là các kỹ thuật **biến chúng thành idempotent**.

### 1.5. Ai đang dùng

Mọi hệ thống thanh toán nghiêm túc đều xuất phát từ đúng bài toán này. Stripe, trong bài blog "Designing robust and predictable APIs with idempotency" (Brandur Leach, 2017), mô tả chính xác ba vị trí mạng có thể đứt như sơ đồ 1.2 và lấy đó làm lý do thiết kế header `Idempotency-Key`. Amazon Builders' Library có hẳn bài "Making retries safe with idempotent APIs" bắt đầu từ cùng câu hỏi: "nếu client không nhận được response thì có nên gọi lại không?".

> **Khi phỏng vấn, trả lời gọn như sau:** *"Gọi qua mạng có ba kết quả chứ không phải hai: thành công, thất bại rõ ràng, và không biết. Timeout thuộc loại thứ ba: request có thể chưa tới, đang xử lý, hoặc đã xử lý xong mà mất response, và client không phân biệt được. Coi timeout là thất bại rồi retry thì có thể trừ tiền hai lần; coi là thất bại rồi không retry thì có thể mất dấu một giao dịch đã thành công. Vì retry là không tránh được, tôi thiết kế để retry vô hại bằng idempotency, và với hệ thống ngoài thì có thêm trạng thái UNKNOWN cùng cơ chế đối soát."*

---

## Phần 2: Idempotency key cho API theo kiểu Stripe

### 2.1. Bài toán: làm sao server nhận ra "đây là lần gửi lại"?

Quay lại kịch bản 1.1. Lần bấm thứ hai của người dùng gửi lên `POST /payments {orderId: 1001, amount: 500000}`. Với server, đây có phải lần gửi lại không? Có thể **không**: người dùng hoàn toàn có thể muốn trả hai lần 500.000đ cho hai lý do khác nhau (ví dụ nạp tiền điện thoại hai lần cùng mệnh giá). Server **không thể đoán** ý định chỉ dựa vào nội dung request.

Cách ngây thơ là "chống trùng theo nội dung": nếu trong 5 phút có hai request cùng `accountId` và `amount` thì bỏ request sau. Cách này vừa chặn nhầm giao dịch hợp lệ, vừa bỏ sót khi retry đến sau 5 phút.

Người duy nhất biết "đây là cùng một ý định" là **client**. Vì vậy client phải **đặt tên** cho ý định đó.

### 2.2. Cơ chế: client sinh key, server ghi nhớ

**Idempotency key** là một chuỗi ngẫu nhiên đủ dài (thường là UUID v4) do client sinh ra **một lần cho mỗi ý định nghiệp vụ**, và gửi kèm trong header ở **mọi lần thử** của cùng ý định đó:

```http
POST /v1/payments HTTP/1.1
Idempotency-Key: 8e03978e-40d5-43e8-bc93-6894a57f9324
Content-Type: application/json

{"orderId": 1001, "amount": 500000, "currency": "VND"}
```

Điểm mấu chốt: key được sinh ra **khi người dùng bắt đầu ý định** (mở màn hình thanh toán, bấm nút lần đầu) chứ không phải mỗi lần gửi HTTP. Nếu app sinh key mới trong mỗi lần retry, toàn bộ cơ chế vô nghĩa.

Phía server lưu, cho mỗi key, một bản ghi gồm:

| Trường | Ý nghĩa |
|---|---|
| `scope` | Key thuộc về ai (user, merchant, API key). Hai merchant khác nhau vô tình dùng cùng UUID thì không được dính nhau. |
| `key` | Giá trị client gửi. |
| `request_hash` | "Dấu vân tay" (fingerprint) của request: hash SHA-256 của method + path + body. Dùng để phát hiện dùng lại key cho một request khác. |
| `status` | `PROCESSING` (đang xử lý) hoặc `COMPLETED` (đã có kết quả cuối cùng). |
| `response` | Status code + body của lần xử lý đầu tiên, để trả lại y nguyên cho các lần thử sau. |
| `locked_until` | Thời hạn "giữ chỗ" của lần đang xử lý (lease), phòng khi server chết giữa chừng. |
| `expires_at` | TTL: sau thời gian này key được xóa. |

### 2.3. Bốn tình huống server phải xử lý

Khi một request có `Idempotency-Key` đến, server rơi vào đúng một trong bốn nhánh:

**Nhánh 1: key chưa từng thấy.** Server ghi bản ghi `PROCESSING` (một cách nguyên tử, xem Phần 4), thực thi nghiệp vụ, rồi lưu response và chuyển sang `COMPLETED`. Trả response bình thường.

**Nhánh 2: key đã có, đang `PROCESSING`.** Nghĩa là lần thử trước vẫn đang chạy (thường gặp khi client timeout sớm rồi retry ngay trong khi server vẫn đang xử lý). Server **không được** chạy lại nghiệp vụ. Trả `409 Conflict` kèm header `Retry-After` để client thử lại sau. IETF draft đề xuất đúng mã 409 cho tình huống này. Một số API chọn chờ (block) cho đến khi lần đầu xong rồi trả kết quả, hoặc trả `202 Accepted`; quan trọng là **không thực thi lần hai**.

**Nhánh 3: key đã có, `COMPLETED`, và `request_hash` khớp.** Đây là retry hợp lệ. Server trả lại **đúng response đã lưu** (cùng status code, cùng body, ví dụ cùng `paymentId`). Stripe còn gắn thêm header `Idempotent-Replayed: true` để client biết đây là bản phát lại.

**Nhánh 4: key đã có nhưng `request_hash` khác.** Client đã dùng lại key cho một request khác (lỗi lập trình phía client, ví dụ hard-code key). Server trả `422 Unprocessable Content` và **không** trả kết quả cũ. Amazon lập luận trong Builders' Library: an toàn nhất là giả định khách hàng muốn một kết quả khác, nên coi đó là lỗi validation chứ không phải request trùng.

Sơ đồ cho kịch bản 1.1 sau khi có idempotency key:

```
App                         payment-service                    idempotency store     core-banking
 │ POST /payments, Key=K1 ─►│                                         │                    │
 │                          │── claim K1 (PROCESSING) ───────────────►│ OK, key mới        │
 │                          │── debit(500k, ref=K1) ─────────────────────────────────────►│ trừ tiền
 │   (timeout 3s)           │                                         │                    │
 │◄─ timeout ───────────────│   ... vẫn đang chờ bank ...             │                    │
 │                          │◄────────────────────────────────────────────── OK txn=T9 ──│
 │                          │── save COMPLETED, response={id:P1} ────►│                    │
 │                          │                                         │                    │
 │ POST /payments, Key=K1 ─►│ (người dùng bấm lại, CÙNG key)          │                    │
 │                          │── claim K1 ────────────────────────────►│ đã có, COMPLETED   │
 │                          │                                         │ hash khớp          │
 │◄─ 201 {id:P1} ───────────│   trả lại response cũ, KHÔNG gọi bank   │                    │
```

Nếu người dùng bấm lại **trong lúc** server vẫn đang chờ bank, nhánh 2 xảy ra: app nhận 409, chờ vài giây rồi thử lại, lần sau sẽ rơi vào nhánh 3.

### 2.4. Các quyết định thiết kế quan trọng

**Key scope theo ai?** Luôn gắn key với danh tính đã xác thực: khóa chính là `(scope_id, key)` chứ không chỉ `key`. Nếu không, hai khách hàng vô tình (hoặc cố ý) dùng chung một key sẽ nhận được response của nhau, đó là một lỗ hổng rò rỉ dữ liệu. Adyen ghi rõ key của họ được scope theo company account.

**TTL bao lâu?** Key không thể lưu mãi (tốn chỗ, và key cũ có thể va chạm với key mới). Stripe (API v1) cho phép xóa key sau khi key đã ít nhất 24 giờ tuổi; Adyen giữ key 7 đến 14 ngày. Quy tắc chọn: **TTL phải dài hơn khoảng thời gian tối đa mà một lần retry có thể đến**. Nếu app có hàng đợi offline gửi lại sau 3 ngày, TTL 24 giờ là quá ngắn.

**Fingerprint tính trên cái gì?** Thường là method + path + body. Cẩn thận với JSON: `{"a":1,"b":2}` và `{"b":2,"a":1}` cùng ý nghĩa nhưng khác byte. Có hai lựa chọn: hash raw bytes (đơn giản, yêu cầu client gửi lại y hệt byte, thường đúng vì client retry cùng một object đã serialize), hoặc chuẩn hóa (canonicalize) JSON rồi mới hash. IETF draft cho phép fingerprint chỉ phủ một phần payload, với hệ quả là các request chỉ khác nhau ở phần ngoài fingerprint sẽ bị coi là trùng.

**Lưu response nào?** Stripe API v1 lưu kết quả **sau khi endpoint đã bắt đầu thực thi**, kể cả lỗi 500. Nhưng nếu request bị từ chối ở bước validation, hoặc đụng với một request khác đang chạy đồng thời, Stripe **không lưu**, vì chưa có gì được thực thi, nên client được phép retry với cùng key. Nguyên tắc tổng quát: **chỉ "đóng băng" kết quả khi kết quả đó là cuối cùng**; nếu chắc chắn chưa có side effect nào xảy ra, hãy nhả key để client retry được.

**Key bắt buộc hay tùy chọn?** Với endpoint "nguy hiểm" (trừ tiền, đặt lệnh), nên **bắt buộc**: thiếu key thì trả `400 Bad Request`, đúng như IETF draft đề xuất cho operation được tài liệu hóa là yêu cầu key.

**Method nào cần key?** Chủ yếu là `POST` (và `PATCH` nếu không idempotent). Stripe nói rõ: mọi `POST` đều nhận idempotency key, còn gửi key với `GET` và `DELETE` thì không có tác dụng vì chúng đã idempotent theo định nghĩa.

### 2.5. Trade-off và giới hạn

- **Thêm một lần đọc/ghi** vào store cho mỗi request ghi. Thường chấp nhận được với API thanh toán (vài ms so với hàng trăm ms gọi ngân hàng).
- **Store idempotency trở thành phụ thuộc quan trọng**: store chết thì endpoint ghi phải dừng (fail closed), vì chạy mà không chống trùng còn nguy hiểm hơn.
- **Chỉ bảo vệ được trong phạm vi TTL**: retry đến sau khi key hết hạn sẽ được xử lý như request mới.
- **Không tự giải quyết được tầng dưới**: nếu `payment-service` timeout khi gọi bank, idempotency key ở cổng API không giúp biết bank đã trừ hay chưa. Cần Phần 5 và Phần 6.
- **Phụ thuộc vào client làm đúng**: client sinh key mới mỗi lần retry thì server không cứu được.

### 2.6. Ai đang dùng

- **Stripe**: header `Idempotency-Key`, key tối đa 255 ký tự, khuyến nghị UUID v4; so sánh tham số với request gốc và báo lỗi nếu khác; header `Idempotent-Replayed` trên response phát lại. Bài blog của Brandur Leach và bài "Implementing Stripe-like Idempotency Keys in Postgres" trên blog cá nhân của ông là tài liệu thiết kế rất đáng đọc.
- **AWS EC2**: tham số `ClientToken` trên các API như `RunInstances`. AWS CLI và SDK tự sinh `ClientToken` nếu bạn không truyền và dùng lại nó khi retry. Gọi lại với cùng token nhưng tham số khác thì nhận lỗi `IdempotentParameterMismatch`.
- **Adyen**: header `idempotency-key`, tối đa 64 ký tự, giữ 7 đến 14 ngày, scope theo company account; nếu hai request cùng key đến đồng thời thì một cái được xử lý, cái kia nhận lỗi tạm thời (transient error) để retry sau.
- **PayPal**: header `PayPal-Request-Id` trên các REST API tạo giao dịch; thời gian lưu khác nhau tùy API, cần xem tài liệu từng API.
- **IETF**: draft "The Idempotency-Key HTTP Header Field" của nhóm HTTPAPI đang chuẩn hóa header này (vẫn là Internet-Draft, chưa phải RFC tại thời điểm viết), định nghĩa 400 / 409 / 422 như trên.

> **Khi phỏng vấn, trả lời gọn như sau:** *"Server không thể đoán hai request giống nhau có phải là một ý định hay không, nên client phải sinh một idempotency key, thường là UUID, một lần cho mỗi ý định và gửi lại ở mọi lần retry. Server lưu key theo scope của user, kèm hash của request, trạng thái PROCESSING/COMPLETED và response. Key mới thì xử lý; đang PROCESSING thì trả 409 để client thử lại sau; đã COMPLETED và hash khớp thì trả lại đúng response cũ; hash khác thì trả 422. Key có TTL, ví dụ Stripe tối thiểu 24 giờ, và chỉ đóng băng kết quả khi nghiệp vụ đã thực sự bắt đầu chạy."*

---

## Phần 3: Những thiết kế idempotency sai phổ biến

Phần này đi qua những thiết kế mà rất nhiều team đã viết (và nhiều ứng viên trả lời trong phỏng vấn). Mỗi cái trông có vẻ đúng, nhưng có một kịch bản cụ thể làm nó hỏng.

### 3.1. Sai lầm 1: `SET key NX` rồi không bao giờ nhả khi downstream lỗi

**Code:**

```java
public PaymentResponse pay(String idemKey, PaymentRequest req) {
    // "Khóa" key trong 24 giờ. Nếu đã tồn tại thì coi là trùng.
    Boolean first = redis.opsForValue().setIfAbsent("idem:" + idemKey, "1", Duration.ofHours(24));
    if (!Boolean.TRUE.equals(first)) {
        throw new DuplicateRequestException();   // còn mắc thêm sai lầm 2, xem dưới
    }
    BankResult r = bankClient.debit(req.accountId(), req.amount());  // có thể ném exception
    return PaymentResponse.from(paymentRepository.save(Payment.success(req, r.txnRef())));
}
```

**Kịch bản hỏng:** bank trả `503 Service Unavailable` ngay lập tức (bank đang bảo trì, **chắc chắn** chưa trừ tiền). Method ném exception, client nhận 500. Client retry đúng quy tắc với cùng key, nhưng key đã nằm trong Redis 24 giờ, nên mọi lần retry đều nhận "duplicate". Giao dịch **không bao giờ** thực hiện được, dù lỗi chỉ là tạm thời. Người dùng buộc phải tạo ý định mới (key mới), và lúc đó ta mất luôn sự bảo vệ mà key mang lại.

**Vì sao sai:** key bị dùng như một "khóa một chiều", không phân biệt "đã xử lý xong" với "đã thử và thất bại mà chưa có side effect".

**Đúng:** lưu trạng thái tường minh. Khi lỗi xảy ra **trước khi có side effect** (validation, downstream từ chối rõ ràng, exception trước khi gọi ra ngoài), xóa bản ghi để client retry được. Khi lỗi là cuối cùng (ví dụ "số dư không đủ" là kết quả nghiệp vụ hợp lệ), lưu response lỗi đó như một kết quả COMPLETED.

### 3.2. Sai lầm 2: trả lỗi "duplicate" cho request trùng thay vì kết quả cũ

**Code:** chính đoạn `throw new DuplicateRequestException()` ở trên, trả về `409 Duplicate request`.

**Kịch bản hỏng:** quay lại kịch bản 1.1. Lần đầu bank trừ tiền thành công nhưng response tới app bị timeout. App retry với cùng key, nhận `409 Duplicate`. App hiểu thế nào? Nó **vẫn không biết** lần đầu thành công hay thất bại. Thông báo "duplicate" chỉ nói "tôi đã thấy key này", không nói "kết quả là gì". App có `paymentId` không? Không. Có nên hiện "thành công" không? Không biết. Ta đã chống được trừ tiền hai lần, nhưng **vế thứ hai của idempotency (câu trả lời tương đương)** bị vi phạm, và client lại rơi vào trạng thái unknown.

**Vì sao sai:** mục đích của retry là **lấy được kết quả**, không chỉ là tránh làm hai lần. Amazon nhấn mạnh điều này trong Builders' Library: trả một lỗi kiểu `ResourceAlreadyExists` là kém hơn, vì nó gây hiểu nhầm cho bên gọi về việc tài nguyên có phải do chính request này tạo ra không.

**Đúng:** với key đã COMPLETED và hash khớp, trả lại **chính response đã lưu** (201 với `paymentId = P1`). Chỉ trả 409 khi lần đầu **còn đang chạy**, và khi đó 409 có nghĩa "chờ chút rồi hỏi lại", không phải "bị từ chối".

### 3.3. Sai lầm 3: bỏ qua kiểm tra khi key rỗng hoặc thiếu

**Code:**

```java
String key = request.getHeader("Idempotency-Key");
if (key == null || key.isBlank()) {
    return chain.proceed();      // "không có key thì thôi, xử lý bình thường"
}
```

**Kịch bản hỏng:** một phiên bản app mới bị bug, không gửi header. Hoặc một đối tác tích hợp quên đọc tài liệu. Mọi request của họ đi qua mà không có bảo vệ, và không ai phát hiện cho đến khi có khách bị trừ tiền hai lần. Tệ hơn, nếu mobile app gửi `Idempotency-Key: ""` (chuỗi rỗng do biến chưa khởi tạo) và server **không** bỏ qua mà lưu key rỗng, thì tất cả request từ user đó dùng chung key `""`, giao dịch thứ hai trở đi đều nhận lại response của giao dịch đầu tiên. Cả hai cách xử lý "key rỗng" đều có thể sai.

**Đúng:** với endpoint bắt buộc idempotent, thiếu key hoặc key rỗng thì trả `400`. Validate định dạng key (độ dài tối thiểu/tối đa, ký tự hợp lệ, hoặc đúng định dạng UUID) để bắt lỗi client sớm.

### 3.4. Sai lầm 4: coi timeout của downstream là FAILED

**Code:**

```java
try {
    bankClient.debit(...);
    record.complete(201, successBody);
} catch (SocketTimeoutException e) {
    paymentRepository.save(payment.markFailed("timeout"));   // ghi nhận thất bại
    record.complete(500, "{\"error\":\"payment failed\"}");   // đóng băng kết quả "thất bại"
}
```

**Kịch bản hỏng:** bank thực ra đã trừ tiền (trường hợp (c) ở Phần 1). Hệ thống ghi payment FAILED, idempotency record trả "payment failed" cho mọi lần retry. Khách hàng thấy thất bại, đơn hàng bị hủy, nhưng tiền đã mất. Cuối ngày, file đối soát của bank có một giao dịch mà hệ thống của ta không có. Đội vận hành phải xử lý thủ công.

**Vì sao sai:** timeout là **unknown**, không phải **failed**. Ghi FAILED là khẳng định một điều ta không biết.

**Đúng:** ghi trạng thái `UNKNOWN` (hoặc `PENDING_CONFIRMATION`), trả cho client một response trung thực như `202 Accepted` kèm trạng thái "đang xác nhận", và để cơ chế đối soát xác định kết quả thật (Phần 6). Lần gọi bank phải mang một ID tất định để bank tự chống trùng nếu ta gửi lại (Phần 5).

### 3.5. Sai lầm 5: check-then-act không nguyên tử

**Code:**

```java
if (idemRepo.findByKey(key).isEmpty()) {     // (1) kiểm tra
    idemRepo.save(new IdemRecord(key, PROCESSING));  // (2) ghi
    process(...);
}
```

**Kịch bản hỏng:** app retry rất nhanh (hoặc user double-click), hai request cùng key đến hai instance khác nhau cách nhau 2ms. Cả hai cùng chạy (1), cùng thấy chưa có, cùng chạy (2) và cùng `process`. Trừ tiền hai lần. Đây là lỗi race condition kinh điển kiểu **check-then-act**.

**Đúng:** "kiểm tra và giữ chỗ" phải là **một thao tác nguyên tử** do storage đảm bảo: `INSERT` với unique constraint (`ON CONFLICT DO NOTHING`), hoặc Redis `SET key value NX`. Không bao giờ dùng `synchronized` hay lock trong JVM, vì có nhiều instance.

### 3.6. Sai lầm 6: idempotency record và dữ liệu nghiệp vụ lệch nhau

**Kịch bản:** nghiệp vụ commit vào PostgreSQL thành công, nhưng ngay trước khi cập nhật record trong Redis sang COMPLETED thì pod bị kill (deploy, OOM). Record kẹt ở PROCESSING. Hết lease, một lần retry chiếm lại key và **chạy lại nghiệp vụ**, tạo payment thứ hai.

**Vì sao xảy ra:** hai bước ghi (nghiệp vụ và idempotency record) nằm ở hai hệ thống khác nhau, không có transaction chung. Đây là một dạng của dual-write problem (xem Phần 9 file `../09-microservices/02-messaging-distributed-transaction.md`).

**Đúng:** có hai hướng, thường kết hợp:
1. Lưu idempotency record **cùng database và cùng transaction** với dữ liệu nghiệp vụ (cách của Stripe: Brandur mô tả việc dùng chính PostgreSQL và các "atomic phase").
2. Phòng thủ nhiều lớp: chính bảng nghiệp vụ cũng có unique constraint trên key (ví dụ `payment.client_request_id`), nên dù tầng cổng có lọt, DB vẫn chặn (Phần 5).

### 3.7. Tóm tắt

| Thiết kế sai | Hậu quả | Cách đúng |
|---|---|---|
| `SET NX` rồi không nhả khi lỗi | Lỗi tạm thời thành lỗi vĩnh viễn, client không retry được | Trạng thái tường minh, nhả key khi chưa có side effect |
| Trả "duplicate" thay vì response cũ | Client vẫn không biết kết quả | Replay response đã lưu |
| Bỏ qua khi thiếu/rỗng key | Mất bảo vệ âm thầm hoặc mọi request dùng chung key `""` | 400 + validate định dạng |
| Timeout coi là FAILED | Tiền mất mà hệ thống ghi thất bại | Trạng thái UNKNOWN + đối soát |
| Check-then-act | Race, xử lý hai lần | INSERT unique / `SET NX` nguyên tử |
| Record và nghiệp vụ ở hai nơi | Kẹt PROCESSING, chạy lại sau khi đã commit | Cùng transaction, hoặc unique constraint ở bảng nghiệp vụ |

> **Khi phỏng vấn, trả lời gọn như sau:** *"Lỗi hay gặp nhất là dùng `SET NX` như khóa một chiều: downstream lỗi tạm thời mà không nhả key thì client không bao giờ retry được. Lỗi thứ hai là trả 'duplicate' cho request trùng, trong khi client retry chính là để lấy kết quả, nên phải trả lại response cũ. Thứ ba là coi timeout của downstream là thất bại, trong khi đó là trạng thái không biết, phải ghi UNKNOWN và đối soát. Ngoài ra phải giữ chỗ key bằng thao tác nguyên tử, bắt buộc key ở endpoint nguy hiểm, và nên để record idempotency cùng transaction với nghiệp vụ hoặc có thêm unique constraint ở bảng nghiệp vụ."*

---

## Phần 4: Implement bằng Spring Boot 3

### 4.1. Bài toán: một lớp idempotency dùng chung cho nhiều endpoint

Hệ thống có nhiều endpoint ghi nguy hiểm: `POST /v1/payments`, `POST /v1/orders`, `POST /v1/transfers`. Ta không muốn mỗi controller tự viết logic idempotency (dễ quên, mỗi nơi sai một kiểu). Mục tiêu: viết **một lần** ở tầng web, áp dụng cho mọi endpoint được cấu hình, giống như một middleware.

Ta sẽ làm theo thứ tự:
1. Bảng DB và repository với các thao tác nguyên tử.
2. Một `Filter` thực hiện 4 nhánh của Phần 2.3.
3. Phân tích race khi 2 request trùng đến cùng lúc.
4. Phiên bản Redis, và khi nào chọn cái nào.

### 4.2. Bảng lưu trữ (PostgreSQL)

```sql
CREATE TABLE idempotency_record (
    scope_id         VARCHAR(64)  NOT NULL,   -- user/merchant đã xác thực
    idem_key         VARCHAR(255) NOT NULL,   -- giá trị header Idempotency-Key
    request_hash     CHAR(64)     NOT NULL,   -- SHA-256 hex của method + path + body
    status           VARCHAR(16)  NOT NULL,   -- PROCESSING | COMPLETED
    response_status  INT,
    response_body    TEXT,
    locked_until     TIMESTAMPTZ  NOT NULL,   -- lease của lần đang xử lý
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    expires_at       TIMESTAMPTZ  NOT NULL,   -- TTL
    PRIMARY KEY (scope_id, idem_key)          -- unique constraint là "trọng tài" chống race
);
CREATE INDEX idx_idem_expires ON idempotency_record (expires_at);  -- cho job dọn dẹp
```

Khóa chính `(scope_id, idem_key)` là phần quan trọng nhất của toàn bộ thiết kế. Nó biến bài toán "hai request cùng lúc" thành việc của database: database đảm bảo chỉ một `INSERT` thắng. Một job định kỳ chạy `DELETE FROM idempotency_record WHERE expires_at < now()` (theo lô nhỏ, hoặc dùng partition theo ngày rồi drop partition cũ) để thực hiện TTL.

### 4.3. Repository với các thao tác nguyên tử

Dùng `JdbcTemplate` để kiểm soát chính xác câu SQL (JPA `save()` không cho ta `ON CONFLICT DO NOTHING`):

```java
@Repository
public class IdempotencyRepository {

    private final JdbcTemplate jdbc;

    public IdempotencyRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Thử "giữ chỗ" key. Trả về true nếu request này là người đầu tiên.
     * ON CONFLICT DO NOTHING: nếu key đã tồn tại thì không làm gì, không ném lỗi,
     * không làm hỏng transaction (khác với bắt DataIntegrityViolationException).
     * Chạy ngoài @Transactional nên auto-commit ngay: request khác thấy được bản ghi lập tức.
     */
    public boolean tryClaim(String scope, String key, String hash, Duration lease, Duration ttl) {
        int rows = jdbc.update("""
            INSERT INTO idempotency_record
                (scope_id, idem_key, request_hash, status, locked_until, expires_at)
            VALUES (?, ?, ?, 'PROCESSING', now() + ?::interval, now() + ?::interval)
            ON CONFLICT (scope_id, idem_key) DO NOTHING
            """, scope, key, hash, lease.toSeconds() + " seconds", ttl.toSeconds() + " seconds");
        return rows == 1;
    }

    public Optional<IdempotencyRecord> find(String scope, String key) {
        return jdbc.query("""
            SELECT request_hash, status, response_status, response_body,
                   locked_until < now() AS lease_expired
            FROM idempotency_record WHERE scope_id = ? AND idem_key = ?
            """,
            (rs, i) -> new IdempotencyRecord(
                rs.getString("request_hash"),
                rs.getString("status"),
                (Integer) rs.getObject("response_status"),
                rs.getString("response_body"),
                rs.getBoolean("lease_expired")),
            scope, key).stream().findFirst();
    }

    /** Lưu kết quả cuối cùng. Từ giờ mọi retry sẽ nhận lại đúng response này. */
    public void complete(String scope, String key, int status, String body) {
        jdbc.update("""
            UPDATE idempotency_record
            SET status = 'COMPLETED', response_status = ?, response_body = ?
            WHERE scope_id = ? AND idem_key = ?
            """, status, body, scope, key);
    }

    /** Nhả key khi chắc chắn chưa có side effect, để client retry được (tránh sai lầm 3.1). */
    public void release(String scope, String key) {
        jdbc.update("""
            DELETE FROM idempotency_record
            WHERE scope_id = ? AND idem_key = ? AND status = 'PROCESSING'
            """, scope, key);
    }

    /**
     * Chiếm lại một key kẹt PROCESSING do server trước chết giữa chừng.
     * Điều kiện locked_until < now() nằm trong WHERE nên chỉ một request chiếm được.
     */
    public boolean tryTakeOver(String scope, String key, String hash, Duration lease) {
        return jdbc.update("""
            UPDATE idempotency_record SET locked_until = now() + ?::interval
            WHERE scope_id = ? AND idem_key = ? AND request_hash = ?
              AND status = 'PROCESSING' AND locked_until < now()
            """, lease.toSeconds() + " seconds", scope, key, hash) == 1;
    }
}

public record IdempotencyRecord(String requestHash, String status, Integer responseStatus,
                                String responseBody, boolean leaseExpired) {
    boolean completed() { return "COMPLETED".equals(status); }
}
```

Chú ý cách tính "lease hết hạn" ngay trong SQL bằng `now()` của database, thay vì so sánh với giờ của JVM. Nhiều instance có đồng hồ lệch nhau vài trăm ms; dùng một nguồn thời gian duy nhất tránh được cả lớp lỗi đó.

### 4.4. Đọc body hai lần: wrapper cho request

Filter cần đọc body để tính hash, rồi controller cũng cần đọc body. Nhưng `InputStream` của servlet chỉ đọc được **một lần**. `ContentCachingRequestWrapper` có sẵn của Spring không giải quyết được, vì nó chỉ cache **trong lúc** ai đó đọc, tức là khi controller đã chạy, quá muộn để tính hash. Ta viết một wrapper đọc trước toàn bộ body:

```java
/** Đọc toàn bộ body vào bộ nhớ một lần, cho phép đọc lại nhiều lần. Chỉ dùng cho body nhỏ (JSON). */
class CachedBodyRequest extends HttpServletRequestWrapper {

    private final byte[] body;

    CachedBodyRequest(HttpServletRequest request) throws IOException {
        super(request);
        this.body = request.getInputStream().readAllBytes();
    }

    byte[] body() { return body; }

    @Override
    public ServletInputStream getInputStream() {
        ByteArrayInputStream in = new ByteArrayInputStream(body);
        return new ServletInputStream() {
            @Override public boolean isFinished() { return in.available() == 0; }
            @Override public boolean isReady() { return true; }
            @Override public void setReadListener(ReadListener listener) {
                throw new UnsupportedOperationException();
            }
            @Override public int read() { return in.read(); }
        };
    }

    @Override
    public BufferedReader getReader() {
        return new BufferedReader(new InputStreamReader(getInputStream(), StandardCharsets.UTF_8));
    }
}
```

Phía response, Spring có sẵn `ContentCachingResponseWrapper`: nó giữ body trong bộ nhớ để ta đọc ra lưu vào DB, rồi ta phải gọi `copyBodyToResponse()` để thực sự gửi cho client. Quên gọi hàm này thì client nhận body rỗng.

### 4.5. Filter thực hiện 4 nhánh

```java
@Component   // OncePerRequestFilter đăng ký kiểu này có order thấp nhất → chạy SAU
             // filter chain của Spring Security, nên SecurityContext đã có user để làm scope.
public class IdempotencyFilter extends OncePerRequestFilter {

    private static final String HEADER = "Idempotency-Key";
    private static final Duration LEASE = Duration.ofSeconds(30);   // > thời gian xử lý tối đa của 1 request
    private static final Duration TTL = Duration.ofHours(24);
    private static final Pattern KEY_FORMAT = Pattern.compile("^[A-Za-z0-9-]{16,255}$");

    private final IdempotencyRepository repo;

    public IdempotencyFilter(IdempotencyRepository repo) {
        this.repo = repo;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest req) {
        // Chỉ áp dụng cho POST trên các endpoint nguy hiểm. GET/PUT/DELETE đã idempotent.
        String uri = req.getRequestURI();
        return !"POST".equals(req.getMethod())
                || !(uri.startsWith("/v1/payments") || uri.startsWith("/v1/orders"));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest rawReq, HttpServletResponse res,
                                    FilterChain chain) throws ServletException, IOException {
        String key = rawReq.getHeader(HEADER);
        // Sai lầm 3.3: thiếu hoặc rỗng → 400, không lặng lẽ cho qua
        if (key == null || !KEY_FORMAT.matcher(key).matches()) {
            writeJson(res, 400, "{\"error\":\"Idempotency-Key header is required\"}");
            return;
        }
        String scope = currentScope();   // key luôn gắn với danh tính đã xác thực
        CachedBodyRequest req = new CachedBodyRequest(rawReq);
        String hash = sha256(req.getMethod() + " " + req.getRequestURI() + "\n", req.body());

        // ===== Nhánh 1: thử giữ chỗ một cách nguyên tử =====
        boolean owner = repo.tryClaim(scope, key, hash, LEASE, TTL);

        if (!owner) {
            IdempotencyRecord existing = repo.find(scope, key).orElse(null);
            if (existing == null) {
                // Hiếm: bản ghi vừa bị release giữa hai câu lệnh. Bảo client thử lại.
                conflict(res);
                return;
            }
            // ===== Nhánh 4: cùng key, khác request → 422 =====
            if (!existing.requestHash().equals(hash)) {
                writeJson(res, 422, "{\"error\":\"Idempotency-Key reused with a different request\"}");
                return;
            }
            // ===== Nhánh 3: đã xong → phát lại đúng response cũ =====
            if (existing.completed()) {
                res.setHeader("Idempotent-Replayed", "true");
                writeJson(res, existing.responseStatus(), existing.responseBody());
                return;
            }
            // ===== Nhánh 2: đang xử lý =====
            if (!existing.leaseExpired() || !repo.tryTakeOver(scope, key, hash, LEASE)) {
                conflict(res);
                return;
            }
            // Lease hết hạn và ta chiếm được: server trước đã chết giữa chừng.
            // Chạy lại CHỈ an toàn nếu nghiệp vụ bên dưới tự idempotent (Phần 5).
        }

        // ===== Ta là "chủ" của key: thực thi nghiệp vụ =====
        ContentCachingResponseWrapper wrapped = new ContentCachingResponseWrapper(res);
        try {
            chain.doFilter(req, wrapped);
        } catch (IOException | ServletException | RuntimeException e) {
            // Exception bay ra tới filter: không có response hợp lệ để đóng băng.
            // Nhả key để client retry (an toàn vì nghiệp vụ dùng deterministic ID xuống dưới).
            repo.release(scope, key);
            throw e;
        }

        int status = wrapped.getStatus();
        if (isFinal(status)) {
            String body = new String(wrapped.getContentAsByteArray(), StandardCharsets.UTF_8);
            repo.complete(scope, key, status, body);
        } else {
            repo.release(scope, key);
        }
        wrapped.copyBodyToResponse();   // BẮT BUỘC, nếu không client nhận body rỗng
    }

    /**
     * Kết quả nào được "đóng băng"?
     * - 2xx: thành công.
     * - 4xx nghiệp vụ (ví dụ 422 số dư không đủ): là kết quả cuối, retry cũng ra vậy.
     * - 5xx, 408, 409, 429: lỗi tạm thời → nhả key cho client retry.
     */
    private boolean isFinal(int status) {
        return (status >= 200 && status < 300)
                || (status >= 400 && status < 500 && status != 408 && status != 409 && status != 429);
    }

    private void conflict(HttpServletResponse res) throws IOException {
        res.setHeader(HttpHeaders.RETRY_AFTER, "2");
        writeJson(res, 409, "{\"error\":\"A request with this Idempotency-Key is in progress\"}");
    }

    private static String currentScope() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated()) {
            throw new AccessDeniedException("Idempotent endpoints require authentication");
        }
        return auth.getName();
    }

    private static String sha256(String prefix, byte[] body) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            md.update(prefix.getBytes(StandardCharsets.UTF_8));
            md.update(body);
            return HexFormat.of().formatHex(md.digest());   // HexFormat có từ Java 17
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void writeJson(HttpServletResponse res, int status, String body) throws IOException {
        res.setStatus(status);
        res.setContentType(MediaType.APPLICATION_JSON_VALUE);
        res.getOutputStream().write(body.getBytes(StandardCharsets.UTF_8));
    }
}
```

Đi qua hành vi của filter với vài kịch bản:

- **Lần gọi đầu, thành công**: `tryClaim` trả `true`, controller chạy, trả 201. Filter lưu `COMPLETED, 201, {"id":"P1",...}` rồi gửi response cho client.
- **Retry sau khi mất response**: `tryClaim` trả `false`, `find` thấy `COMPLETED` và hash khớp, filter trả 201 với đúng body cũ, kèm `Idempotent-Replayed: true`. Controller **không chạy**, bank **không bị gọi**.
- **Lần đầu gặp lỗi 503 từ bank** (controller map thành 503): `isFinal(503)` là `false`, filter `release` key. Client retry với cùng key, lần này rơi vào nhánh 1, xử lý bình thường. Đã sửa được sai lầm 3.1.
- **Lần đầu bị từ chối "số dư không đủ" (422)**: đây là kết quả nghiệp vụ cuối cùng, được đóng băng. Client retry cùng key vẫn nhận 422. Nếu người dùng nạp thêm tiền rồi thanh toán lại, đó là **ý định mới**, app phải sinh key mới.
- **Body khác, cùng key**: 422 "reused with a different request".

Một chi tiết tinh tế: nếu bank **timeout** thì controller trả gì? Không nên trả 5xx, vì 5xx làm filter nhả key, và retry kế tiếp sẽ gọi bank lần nữa trong khi lần trước có thể đã thành công. Controller nên trả `202 Accepted` với trạng thái payment `UNKNOWN`, được đóng băng như một kết quả cuối, và để Phần 6 lo việc xác định kết quả thật. Khi đó, thay vì phát lại nguyên văn body cũ (luôn ghi "UNKNOWN"), một thiết kế tốt hơn là chỉ lưu `paymentId` và khi phát lại thì đọc **trạng thái hiện tại** của payment. AWS mô tả đúng hành vi này với EC2: gọi lại `RunInstances` cùng `ClientToken` trả về cùng instance ID nhưng với trạng thái mới nhất (ví dụ từ `pending` sang `running`).

> 💡 **Liên hệ .NET**: filter này tương đương một ASP.NET Core **middleware** (`app.Use(async (ctx, next) => ...)`) hoặc một `IAsyncActionFilter`. `ContentCachingResponseWrapper` giống kỹ thuật thay `context.Response.Body` bằng một `MemoryStream` rồi copy sang stream gốc, còn `CachedBodyRequest` tương đương `HttpRequest.EnableBuffering()`. ASP.NET Core có sẵn `EnableBuffering()` nên không cần tự viết wrapper.

### 4.6. Race: hai request trùng đến cùng lúc

Đây là câu follow-up gần như chắc chắn trong phỏng vấn. Giả sử người dùng double-click, request A và B cùng key K1 đến hai pod khác nhau, cách nhau 1ms:

```
Pod 1 (request A)                     PostgreSQL                          Pod 2 (request B)
  │ INSERT K1 ... ON CONFLICT ───────►│                                        │
  │                                   │ A giữ "quyền" với giá trị khóa K1      │
  │                                   │◄─────── INSERT K1 ... ON CONFLICT ─────│
  │                                   │   (nếu A chưa commit, B phải chờ)      │
  │◄─ 1 row (auto-commit) ────────────│                                        │
  │                                   │── 0 row (conflict) ───────────────────►│
  │ chạy nghiệp vụ...                 │                                        │ SELECT K1 → PROCESSING,
  │                                   │                                        │ lease còn hạn → 409
  │ UPDATE K1 → COMPLETED ───────────►│                                        │
```

Diễn giải từng bước:
1. Cả hai cùng gửi `INSERT ... ON CONFLICT DO NOTHING`. PostgreSQL dùng unique index để phân xử: request nào chèn trước thì giữ "quyền" với giá trị khóa đó.
2. Request còn lại, nếu đến khi transaction của A chưa commit, sẽ **chờ**, vì PostgreSQL chưa biết A sẽ commit hay rollback. Vì `tryClaim` chạy auto-commit (không nằm trong `@Transactional` nào), A commit ngay sau câu INSERT, nên B chỉ chờ rất ngắn.
3. B nhận `0 row`, đọc bản ghi, thấy `PROCESSING`, trả 409. Client của B chờ theo `Retry-After` rồi gọi lại, lúc đó rơi vào nhánh 3 và nhận response của A.

Vì sao **không được** đặt `tryClaim` trong cùng transaction dài với nghiệp vụ? Nếu làm vậy, B sẽ bị chặn ở câu INSERT suốt thời gian A gọi bank (vài giây), giữ một connection DB trong lúc chờ. Với nhiều request trùng, pool connection cạn nhanh. Giữ chỗ phải là một transaction ngắn, độc lập.

Còn trường hợp **A chết giữa chừng** (pod bị kill sau khi gọi bank nhưng trước khi `complete`)? Bản ghi kẹt ở `PROCESSING`. Sau 30 giây (hết lease), retry kế tiếp gọi `tryTakeOver` và chạy lại nghiệp vụ. Lần chạy lại này **sẽ gọi bank lần hai**. Đây là lý do lớp idempotency ở cổng không bao giờ là lớp duy nhất: lần gọi bank phải mang một ID tất định (ví dụ suy ra từ chính idempotency key) để bank tự nhận ra trùng. Phần 5 bàn kỹ.

### 4.7. Phiên bản Redis

Redis phù hợp khi hệ thống đã có Redis và muốn độ trễ thấp, hoặc khi dữ liệu nghiệp vụ không nằm trong một DB quan hệ dùng chung. Thao tác nguyên tử tương ứng là `SET key value NX PX ttl`, trong Spring Data Redis là `setIfAbsent(key, value, timeout)`:

```java
@Component
public class RedisIdempotencyStore {

    private final StringRedisTemplate redis;
    private final ObjectMapper json;

    // Xóa key CHỈ KHI value vẫn đúng là bản mình đã ghi (chứa owner token riêng),
    // tránh xóa nhầm key mà request khác đã chiếm lại sau khi lease của mình hết hạn.
    private static final RedisScript<Long> RELEASE_IF_OWNER = RedisScript.of("""
        if redis.call('GET', KEYS[1]) == ARGV[1] then
            return redis.call('DEL', KEYS[1])
        end
        return 0
        """, Long.class);

    public RedisIdempotencyStore(StringRedisTemplate redis, ObjectMapper json) {
        this.redis = redis;
        this.json = json;
    }

    /** Trả về value đã ghi (dùng làm "bằng chứng sở hữu") nếu giữ chỗ thành công. */
    public Optional<String> tryClaim(String scope, String key, String hash) throws JsonProcessingException {
        String value = json.writeValueAsString(Map.of(
                "status", "PROCESSING", "hash", hash, "owner", UUID.randomUUID().toString()));
        // Lease ngắn 30s: nếu pod chết, key tự hết hạn thay vì bị khóa 24h
        Boolean ok = redis.opsForValue().setIfAbsent(redisKey(scope, key), value, Duration.ofSeconds(30));
        return Boolean.TRUE.equals(ok) ? Optional.of(value) : Optional.empty();
    }

    /** Ghi kết quả cuối với TTL dài (24h), ghi đè bản PROCESSING. */
    public void complete(String scope, String key, String hash, int status, String body)
            throws JsonProcessingException {
        String value = json.writeValueAsString(
                Map.of("status", "COMPLETED", "hash", hash, "code", status, "body", body));
        redis.opsForValue().set(redisKey(scope, key), value, Duration.ofHours(24));
    }

    public void release(String scope, String key, String claimedValue) {
        redis.execute(RELEASE_IF_OWNER, List.of(redisKey(scope, key)), claimedValue);
    }

    private static String redisKey(String scope, String key) {
        return "idem:" + scope + ":" + key;
    }
}
```

Lưu ý quan trọng về TTL: bản ghi `PROCESSING` có TTL ngắn (đóng vai trò lease), bản ghi `COMPLETED` có TTL dài. Nếu đặt TTL 24 giờ ngay từ lúc giữ chỗ, một request chết giữa chừng sẽ khóa key suốt 24 giờ, quay lại sai lầm 3.1. Ngược lại, nếu nghiệp vụ chạy lâu hơn lease, key hết hạn giữa chừng và một retry có thể chạy song song; vì thế lease phải lớn hơn tổng timeout của request (hoặc được gia hạn định kỳ).

### 4.8. Trade-off: DB hay Redis?

Tóm tắt các điểm đã phân tích:

| Tiêu chí | Bảng DB (PostgreSQL/MySQL) | Redis |
|---|---|---|
| Cùng transaction với nghiệp vụ | Được, nếu cùng DB (lợi thế lớn nhất) | Không |
| Độ bền | Bền như dữ liệu nghiệp vụ | Phụ thuộc cấu hình persistence; replication bất đồng bộ nên failover có thể mất key vừa ghi |
| Độ trễ | Vài ms | Dưới 1 ms |
| TTL | Phải có job dọn hoặc partition theo ngày | Có sẵn |
| Phù hợp | Thanh toán, tiền, lệnh: ưu tiên đúng tuyệt đối | Tải rất cao, đã có lớp chống trùng khác ở dưới |

Quan điểm thực dụng: với nghiệp vụ tiền bạc, dùng DB (hoặc ít nhất có unique constraint trong DB nghiệp vụ làm lớp cuối). Redis là lớp tăng tốc, không phải lớp bảo đảm duy nhất.

### 4.9. Biến thể: idempotency ở tầng service thay vì filter

Filter có ưu điểm dùng chung, nhưng record idempotency và dữ liệu nghiệp vụ nằm ở hai transaction khác nhau (sai lầm 3.6). Nếu muốn chúng **cùng transaction**, đưa phần "hoàn tất" xuống service:

```java
@Service
public class PaymentService {

    private final TransactionTemplate tx;
    private final PaymentRepository paymentRepository;
    private final IdempotencyRepository idempotencyRepository;
    // constructor bỏ qua cho gọn

    public PaymentResult recordSuccess(String scope, String idemKey, PaymentCommand cmd, String bankRef) {
        // Ghi payment VÀ chuyển idempotency record sang COMPLETED trong CÙNG một transaction:
        // không bao giờ có trạng thái "payment đã commit mà record vẫn PROCESSING".
        return tx.execute(status -> {
            Payment p = paymentRepository.save(Payment.success(cmd, idemKey, bankRef));
            idempotencyRepository.complete(scope, idemKey, 201, toJson(p));
            return PaymentResult.of(p);
        });
    }
}
```

Đây là ý tưởng "atomic phase" trong bài viết "Implementing Stripe-like Idempotency Keys in Postgres" của Brandur Leach: chia request thành các pha, mỗi pha là một transaction DB, và ghi kèm "recovery point" để khi retry thì tiếp tục từ pha đã xong thay vì chạy lại từ đầu. Các lời gọi ra ngoài (sang bank, gửi email) nằm **giữa** các pha, không nằm trong transaction, và phải tự idempotent.

### 4.10. Ai đang dùng

- Stripe: theo bài viết của Brandur Leach (kỹ sư Stripe vào thời điểm viết), cách tiếp cận dùng PostgreSQL làm nơi lưu idempotency key, với atomic phase và recovery point như trên.
- Các cổng thanh toán như Adyen mô tả rõ hành vi khi hai request cùng key đến đồng thời: một request được xử lý, request kia nhận lỗi tạm thời và được khuyên retry với cùng key theo exponential backoff. Đó chính là nhánh 2 của filter trên.
- Với Java/Spring, phần lớn team tự viết lớp này, vì quy tắc "lỗi nào đóng băng, lỗi nào nhả" phụ thuộc nghiệp vụ.

> **Khi phỏng vấn, trả lời gọn như sau:** *"Tôi làm một filter cho các POST nguy hiểm, chạy sau Spring Security để lấy user làm scope. Filter đọc body, tính SHA-256, rồi giữ chỗ key bằng `INSERT ... ON CONFLICT DO NOTHING` trên khóa chính (scope, key) trong một transaction ngắn auto-commit, nên khi hai request trùng đến cùng lúc thì database đảm bảo chỉ một cái thắng, cái kia nhận 409. Request thắng chạy nghiệp vụ, đóng băng response nếu là kết quả cuối (2xx, 4xx nghiệp vụ) hoặc nhả key nếu là lỗi tạm thời. Bản ghi PROCESSING có lease để chiếm lại khi server chết, nhưng vì chạy lại có thể gọi downstream lần hai, tôi luôn truyền ID tất định xuống dưới và có unique constraint ở bảng nghiệp vụ. Redis `SET NX PX` cũng được, nhưng tôi coi nó là lớp tăng tốc chứ không phải lớp đảm bảo cuối cho nghiệp vụ tiền."*

---

## Phần 5: Idempotency end-to-end xuống các tầng dưới

### 5.1. Bài toán: cổng API idempotent nhưng hệ thống vẫn làm hai lần

Xét một hệ thống đặt lệnh chứng khoán:

```
Mobile app ──► order-api ──► order-service ──► exchange-gateway ──► Sở giao dịch (qua giao thức FIX)
```

`order-api` đã có idempotency key như Phần 4. Một hôm, `exchange-gateway` gửi lệnh "Mua 1.000 cổ phiếu ABC giá 25.000" sang sở, chờ xác nhận thì kết nối chập chờn, timeout. `order-service` có retry 2 lần (cấu hình Resilience4j), và mỗi lần retry, `exchange-gateway` lại sinh một **mã lệnh mới** để gửi sang sở:

```java
// exchange-gateway: mỗi lần gọi sinh một ID mới
public void send(Order order) {
    String clOrdId = UUID.randomUUID().toString();   // ← vấn đề nằm ở đây
    fixSession.send(newOrderSingle(clOrdId, order));
}
```

Kết quả: sở nhận 3 lệnh với 3 mã khác nhau. Với sở, đó là 3 lệnh hợp lệ hoàn toàn độc lập. Khách hàng mua 3.000 cổ phiếu thay vì 1.000. Idempotency key ở cổng API **không giúp gì**, vì sự trùng lặp sinh ra **ở giữa** hệ thống, do retry nội bộ.

### 5.2. Nguyên tắc: định danh của ý định phải đi xuyên suốt

Giải pháp là một nguyên tắc đơn giản: **mỗi ý định nghiệp vụ có một định danh, sinh ra một lần ở đầu chuỗi, và mọi tầng bên dưới dùng định danh đó (hoặc thứ suy ra tất định từ nó) khi gọi tiếp**. Mỗi tầng có thể tự chống trùng dựa trên định danh đó.

Có bốn kỹ thuật, thường dùng kết hợp:

**Kỹ thuật 1: Deterministic ID (ID tất định).** Thay vì sinh ID ngẫu nhiên tại thời điểm gửi, sinh ID **một lần** và **lưu lại**, hoặc tính ra từ dữ liệu không đổi. "Tất định" nghĩa là: cùng một ý định thì luôn ra cùng một ID, dù tính bao nhiêu lần. Ví dụ:
- Lưu `clOrdId` vào bản ghi order ngay khi tạo order; mọi lần gửi lại đều đọc từ DB ra.
- Hoặc suy ra bằng hàm băm: UUID name-based (v3/v5) của chuỗi `"order:" + accountId + ":" + requestKey`.

**Kỹ thuật 2: Natural key (khóa tự nhiên).** Dùng thuộc tính nghiệp vụ vốn đã duy nhất: một hóa đơn chỉ thanh toán một lần thì `invoice_id` là natural key của payment; mỗi ngày chỉ trả lãi một lần cho một tài khoản thì `(account_id, interest_date)` là natural key của bút toán trả lãi.

**Kỹ thuật 3: Unique constraint.** Đặt ràng buộc unique trong DB trên deterministic ID hoặc natural key. Đây là "lưới an toàn cuối cùng": mọi tầng phía trên có sai sót gì, DB vẫn từ chối dòng thứ hai.

**Kỹ thuật 4: Upsert / conditional write.** Thay `INSERT` bằng "chèn nếu chưa có" (`INSERT ... ON CONFLICT DO NOTHING` trong PostgreSQL, `INSERT IGNORE` hoặc `ON DUPLICATE KEY UPDATE` trong MySQL, `MERGE` trong Oracle/SQL Server), và thay cập nhật tương đối bằng cập nhật có điều kiện (`UPDATE ... SET status = 'SENT' WHERE id = ? AND status = 'NEW'`).

### 5.3. Sửa ví dụ đặt lệnh

**Bước 1:** order-service tạo order với `client_order_id` sinh một lần, có unique constraint, gắn với idempotency key của request gốc:

```sql
CREATE TABLE orders (
    id               BIGSERIAL PRIMARY KEY,
    account_id       VARCHAR(32)  NOT NULL,
    request_key      VARCHAR(255) NOT NULL,     -- idempotency key từ client
    client_order_id  VARCHAR(36)  NOT NULL,     -- ID gửi sang sở, sinh MỘT lần
    symbol           VARCHAR(16)  NOT NULL,
    side             VARCHAR(4)   NOT NULL,
    qty              INT          NOT NULL,
    price            NUMERIC(18,2) NOT NULL,
    status           VARCHAR(16)  NOT NULL,     -- NEW, SENT, UNKNOWN, ACCEPTED, REJECTED
    CONSTRAINT uq_order_request   UNIQUE (account_id, request_key),
    CONSTRAINT uq_client_order_id UNIQUE (client_order_id)
);
```

```java
@Service
public class OrderService {

    private final JdbcTemplate jdbc;
    private final ExchangeGateway gateway;

    public OrderService(JdbcTemplate jdbc, ExchangeGateway gateway) {
        this.jdbc = jdbc;
        this.gateway = gateway;
    }

    public Order place(String accountId, String requestKey, PlaceOrderCommand cmd) {
        // Deterministic: cùng (accountId, requestKey) luôn ra cùng clientOrderId.
        // UUID.nameUUIDFromBytes tạo UUID name-based (version 3, dựa trên MD5).
        String clientOrderId = UUID.nameUUIDFromBytes(
                ("order:" + accountId + ":" + requestKey).getBytes(StandardCharsets.UTF_8)).toString();

        // Upsert: lần thứ hai (retry) không tạo dòng mới
        jdbc.update("""
            INSERT INTO orders (account_id, request_key, client_order_id, symbol, side, qty, price, status)
            VALUES (?, ?, ?, ?, ?, ?, ?, 'NEW')
            ON CONFLICT (account_id, request_key) DO NOTHING
            """, accountId, requestKey, clientOrderId, cmd.symbol(), cmd.side(), cmd.qty(), cmd.price());

        Order order = findByRequestKey(accountId, requestKey);
        if (order.status() == OrderStatus.NEW) {
            // Gửi với clientOrderId đã lưu. Nếu sau này phải gửi lại (ví dụ trạng thái UNKNOWN),
            // vẫn dùng CÙNG clientOrderId → sở tự chống trùng.
            gateway.send(order);
        }
        return order;
    }
}
```

**Bước 2:** `exchange-gateway` không sinh ID nữa mà dùng `order.clientOrderId()`. Trong giao thức FIX (giao thức chuẩn của ngành chứng khoán), trường `ClOrdID` (tag 11) do bên gửi lệnh gán và phải duy nhất trong phạm vi quy định (thường là trong phiên/ngày giao dịch); phía nhận dùng nó để phát hiện lệnh trùng và có thể từ chối với lý do "Duplicate Order" (`OrdRejReason = 6`). FIX còn có cờ `PossResend` (tag 97) báo rằng "tin này có thể là bản gửi lại của một tin đã gửi trước đó", để phía nhận kiểm tra `ClOrdID` trước khi xử lý. Nói cách khác, **ngành chứng khoán đã thiết kế idempotency vào giao thức từ lâu**, và bug ở 5.1 là do ta không tận dụng nó.

Sau khi sửa, ba lần retry gửi sang sở cùng một `ClOrdID`. Sở chấp nhận lần đầu, từ chối hoặc bỏ qua hai lần sau. Khách hàng chỉ mua 1.000 cổ phiếu.

### 5.4. Thao tác cộng dồn: biến "+=" thành "chèn bút toán có khóa"

Thao tác khó làm idempotent nhất là cộng dồn: `balance = balance - 500000`. Cách làm chuẩn trong hệ thống tài chính là **không cập nhật số dư một cách "trần trụi"**, mà ghi **bút toán** (ledger entry) có khóa duy nhất, và chỉ cập nhật số dư khi bút toán thực sự được chèn, trong cùng transaction:

```sql
CREATE TABLE ledger_entry (
    id            BIGSERIAL PRIMARY KEY,
    account_id    VARCHAR(32)   NOT NULL,
    amount        NUMERIC(18,2) NOT NULL,      -- âm là ghi nợ, dương là ghi có
    source_ref    VARCHAR(100)  NOT NULL,      -- deterministic, ví dụ "payment:P1"
    CONSTRAINT uq_ledger_source UNIQUE (account_id, source_ref)
);
```

```java
@Transactional
public void debit(String accountId, BigDecimal amount, String sourceRef) {
    int inserted = jdbc.update("""
        INSERT INTO ledger_entry (account_id, amount, source_ref) VALUES (?, ?, ?)
        ON CONFLICT (account_id, source_ref) DO NOTHING
        """, accountId, amount.negate(), sourceRef);
    if (inserted == 0) {
        return;   // bút toán này đã được ghi trước đó → không trừ lần hai
    }
    // Chỉ cập nhật số dư khi bút toán thực sự được chèn, trong CÙNG transaction
    int ok = jdbc.update("""
        UPDATE account SET balance = balance - ? WHERE id = ? AND balance >= ?
        """, amount, accountId, amount);
    if (ok == 0) {
        throw new InsufficientBalanceException(accountId);   // RuntimeException → rollback cả bút toán
    }
}
```

`balance = balance - ?` giờ được "bảo vệ" bởi bút toán có unique key: muốn chạy dòng UPDATE thì phải chèn được bút toán, mà bút toán với cùng `source_ref` chỉ chèn được một lần. Thêm một lợi ích: bảng ledger là lịch sử đầy đủ, dùng được cho đối soát ở Phần 6.

### 5.5. Idempotency end-to-end trông như thế nào

```
Client ──(Idempotency-Key: K1)──► API ──► Service ──(clientOrderId = f(K1))──► Đối tác
   │                               │         │                                    │
   │ key sinh 1 lần/ý định         │         │ orders UNIQUE(account, K1)         │ đối tác chống trùng
   │ gửi lại ở mọi lần retry       │         │ ledger UNIQUE(source_ref)          │ theo clientOrderId
   │                               │ idempotency_record (scope, K1)               │
```

Mỗi mũi tên có cơ chế chống trùng của riêng nó, và các cơ chế được "nối" với nhau bằng một định danh xuất phát từ K1. Đây là tinh thần của "end-to-end argument" kinh điển trong thiết kế hệ thống (Saltzer, Reed, Clark): một đảm bảo chỉ thực sự đúng khi được kiểm tra ở hai đầu mút; cơ chế ở các tầng giữa chỉ giúp tối ưu.

### 5.6. Trade-off và giới hạn

- **Phụ thuộc vào đối tác**: deterministic ID chỉ có tác dụng nếu hệ thống nhận thực sự kiểm tra trùng. Một số API đối tác cũ không có. Khi đó phải dùng Phần 6 (hỏi lại trước khi gửi lại).
- **Phạm vi duy nhất của đối tác**: nếu đối tác chỉ đảm bảo ID duy nhất trong ngày, gửi lại hôm sau với cùng ID có thể không được chống trùng. Phải đọc kỹ đặc tả.
- **Unique constraint phải được xử lý như "đã xong"**: khi constraint bắn, code không được trả 500. Dùng `ON CONFLICT DO NOTHING` và kiểm tra số dòng là sạch nhất (lý do xem cảnh báo về PostgreSQL ở Phần 6.2 file `../09-microservices/02-messaging-distributed-transaction.md`).
- **ID suy ra từ hash**: UUID v3/v5 là tất định nhưng dễ đoán nếu đầu vào dễ đoán. Không dùng làm thứ cần bí mật.

### 5.7. Ai đang dùng

- **AWS EC2**: theo Builders' Library, AWS CLI và SDK tự sinh `ClientToken` nếu caller không truyền và dùng lại nó ở các lần retry, nên retry trong SDK không tạo thêm instance. Đây chính là deterministic ID được sinh ở tầng thấp nhất có thể.
- **Giao thức FIX** trong ngành chứng khoán: `ClOrdID`, `PossResend`, `OrdRejReason = 6 (Duplicate Order)` như trên.
- **Chuẩn thanh toán ISO 20022** có trường định danh `EndToEndId` do bên khởi tạo gán và đi theo giao dịch qua toàn bộ chuỗi các ngân hàng.
- **Kafka idempotent producer** là một ví dụ ở tầng hạ tầng: producer ID + sequence number giúp broker loại bản ghi trùng do producer retry (xem Phần 2.7 file `../09-microservices/02-messaging-distributed-transaction.md`).

> **Khi phỏng vấn, trả lời gọn như sau:** *"Idempotency ở cổng API là chưa đủ, vì retry nội bộ giữa các service vẫn có thể tạo trùng. Tôi để mỗi ý định có một định danh sinh một lần ở đầu chuỗi, rồi mọi tầng dùng định danh đó hoặc ID suy ra tất định từ nó. Ví dụ gửi lệnh sang sở thì `ClOrdID` được sinh lúc tạo order và lưu lại, mọi lần gửi lại đều dùng cùng ID nên sở tự chống trùng. Trong DB tôi đặt unique constraint trên natural key hoặc deterministic ID và dùng upsert; thao tác cộng dồn số dư thì chuyển thành chèn bút toán có khóa duy nhất rồi mới cập nhật số dư trong cùng transaction. Như vậy mỗi bước tự idempotent, không phụ thuộc lớp phía trên."*

---

## Phần 6: Trạng thái UNKNOWN và đối soát

### 6.1. Bài toán: đối tác không chống trùng, và ta không biết kết quả

Một hệ thống thanh toán gọi API "chi hộ" (payout) của một ngân hàng đối tác để chuyển 20.000.000đ vào tài khoản người nhận. API của đối tác khá cũ: có nhận mã tham chiếu `partnerRef` từ phía ta, nhưng tài liệu không cam kết chống trùng, và chỉ có thêm một API tra cứu `GET /transfers?ref=...`. Một lần gọi bị timeout sau 10 giây.

Câu hỏi: hệ thống nên làm gì **ngay lúc này**, và **sau đó**?

### 6.2. Cách ngây thơ và vì sao hỏng

**Ngây thơ 1: retry ngay.** Nếu lần đầu đã thành công và đối tác không chống trùng, người nhận nhận 40.000.000đ. Với tiền, đây là lỗi không chấp nhận được và rất khó đòi lại.

**Ngây thơ 2: đánh dấu FAILED.** Như sai lầm 3.4: tiền đã đi mà hệ thống ghi thất bại, có thể còn hoàn tiền lại cho người gửi. Mất tiền hai đầu.

**Ngây thơ 3: giữ transaction DB mở trong lúc chờ đối tác.** Một số code đặt lời gọi HTTP bên trong `@Transactional` để "nếu lỗi thì rollback". Nhưng rollback DB **không rollback được** việc đối tác đã chuyển tiền; còn connection DB bị giữ suốt 10 giây chờ (xem Phần 10.4 file `../04-spring-core/02-aop-proxy-transaction.md`).

### 6.3. Giải pháp: máy trạng thái có UNKNOWN và một tiến trình đối soát

Ý tưởng: **thừa nhận sự không chắc chắn một cách tường minh** trong mô hình dữ liệu, rồi giao cho một tiến trình riêng nhiệm vụ biến "không biết" thành "biết".

Máy trạng thái (state machine) của một lệnh chi hộ:

```
            gửi đi                  đối tác trả OK
  NEW ───────────────► SENDING ─────────────────────► SUCCEEDED
                          │
                          │ đối tác trả lỗi rõ ràng (4xx nghiệp vụ, hoặc connection refused)
                          ├────────────────────────────────────────► FAILED
                          │
                          │ timeout / 5xx mơ hồ / connection reset
                          ▼
                       UNKNOWN ──(job đối soát hỏi lại đối tác)──► SUCCEEDED | FAILED
                          │
                          └──(quá N lần không xác định được)─────► MANUAL_REVIEW (người xử lý)
```

Các bước cụ thể:

1. **Trước khi gọi**, ghi lệnh với trạng thái `SENDING` và `partnerRef` (deterministic, sinh một lần) vào DB, commit. Bước này đảm bảo dù process chết ngay sau khi gửi, ta vẫn có dấu vết "có thể đã gửi".
2. **Gọi đối tác ngoài transaction.**
3. **Phân loại kết quả**: thành công thì `SUCCEEDED`; lỗi rõ ràng là chưa xảy ra gì thì `FAILED`; còn lại (timeout, reset, 502/504) thì `UNKNOWN`. Response cho client là trạng thái thật: "đang xác nhận".
4. **Job đối soát** chạy định kỳ, lấy các lệnh `UNKNOWN` (và cả `SENDING` quá lâu, phòng process chết ở bước 2), gọi API tra cứu của đối tác bằng `partnerRef`:
   - Tìm thấy và thành công → `SUCCEEDED`.
   - Tìm thấy và thất bại → `FAILED`.
   - **Không tìm thấy** → cẩn thận: có thể request vẫn đang "bay" hoặc đang xếp hàng bên đối tác. Chỉ kết luận `FAILED` (hoặc gửi lại với cùng `partnerRef`) khi đã qua một "cửa sổ an toàn" đủ dài, theo cam kết của đối tác.
5. **Hết số lần thử** → chuyển `MANUAL_REVIEW`, bắn cảnh báo cho đội vận hành. Không tự động đoán.

### 6.4. Code

```java
public enum PayoutStatus { NEW, SENDING, SUCCEEDED, FAILED, UNKNOWN, MANUAL_REVIEW }

@Service
public class PayoutService {

    private final PayoutRepository repo;
    private final PartnerBankClient partner;

    public PayoutService(PayoutRepository repo, PartnerBankClient partner) {
        this.repo = repo;
        this.partner = partner;
    }

    public Payout execute(long payoutId) {
        // (1) Ghi SENDING trước khi gọi, commit ngay. Điều kiện status = 'NEW' trong WHERE
        //     đảm bảo chỉ một thread chuyển được sang SENDING (chống gửi song song).
        if (repo.transition(payoutId, PayoutStatus.NEW, PayoutStatus.SENDING) == 0) {
            return repo.findById(payoutId).orElseThrow();   // người khác đã/đang xử lý
        }
        Payout p = repo.findById(payoutId).orElseThrow();

        // (2) Gọi đối tác NGOÀI transaction
        try {
            PartnerResult r = partner.transfer(p.partnerRef(), p.toAccount(), p.amount());
            repo.markResult(payoutId, r.succeeded() ? PayoutStatus.SUCCEEDED : PayoutStatus.FAILED, r.code());
        } catch (PartnerRejectedException e) {
            // Đối tác trả lỗi nghiệp vụ rõ ràng (tài khoản không tồn tại...) → chắc chắn chưa chuyển
            repo.markResult(payoutId, PayoutStatus.FAILED, e.code());
        } catch (ResourceAccessException e) {
            // RestClient/RestTemplate bọc lỗi I/O (timeout, connection reset) trong ResourceAccessException.
            // Không biết đối tác đã chuyển hay chưa → UNKNOWN, KHÔNG retry ở đây.
            repo.markResult(payoutId, PayoutStatus.UNKNOWN, "IO_ERROR");
        }
        return repo.findById(payoutId).orElseThrow();
    }
}
```

> Lưu ý: "connection refused" cũng xuất hiện dưới dạng `ResourceAccessException`, và về lý thuyết đó là trường hợp chắc chắn chưa gửi. Nếu muốn tách riêng, kiểm tra `getCause()` là `ConnectException`. Trong nghi ngờ, xếp vào UNKNOWN: đối soát thêm một lần tốn ít hơn nhiều so với đoán sai.

Job đối soát:

```java
@Component
public class PayoutReconciler {

    private static final Duration SAFE_WINDOW = Duration.ofMinutes(30);  // theo cam kết của đối tác
    private static final int MAX_ATTEMPTS = 10;

    private final PayoutRepository repo;
    private final PartnerBankClient partner;

    public PayoutReconciler(PayoutRepository repo, PartnerBankClient partner) {
        this.repo = repo;
        this.partner = partner;
    }

    // Chạy mỗi phút. Nhiều instance → cần ShedLock hoặc FOR UPDATE SKIP LOCKED để không chạy trùng
    // (xem Phần 11.5 file ../09-microservices/02-messaging-distributed-transaction.md).
    @Scheduled(fixedDelay = 60_000)
    public void reconcile() {
        // Lấy UNKNOWN, và SENDING quá 2 phút (process có thể đã chết giữa bước gửi và bước ghi kết quả)
        for (Payout p : repo.findPendingConfirmation(Duration.ofMinutes(2), 100)) {
            Optional<PartnerTransfer> remote;
            try {
                remote = partner.findByRef(p.partnerRef());   // API tra cứu: GET là idempotent, retry thoải mái
            } catch (ResourceAccessException e) {
                continue;   // đối tác vẫn chưa ổn, lần sau thử lại
            }

            if (remote.isPresent()) {
                repo.markResult(p.id(), remote.get().succeeded() ? PayoutStatus.SUCCEEDED : PayoutStatus.FAILED,
                        remote.get().code());
            } else if (p.sentAt().plus(SAFE_WINDOW).isBefore(Instant.now())) {
                // Quá cửa sổ an toàn mà đối tác vẫn không có giao dịch → coi như chưa từng tới.
                // Tùy chính sách: FAILED (rồi hoàn tiền cho người gửi), hoặc gửi lại với CÙNG partnerRef.
                repo.markResult(p.id(), PayoutStatus.FAILED, "NOT_FOUND_AFTER_WINDOW");
            } else if (repo.incrementReconcileAttempts(p.id()) >= MAX_ATTEMPTS) {
                repo.markResult(p.id(), PayoutStatus.MANUAL_REVIEW, "GAVE_UP");
                // alert cho đội vận hành
            }
        }
    }
}
```

### 6.5. Đối soát cuối ngày: lưới an toàn thứ hai

Job ở trên là **đối soát theo thời gian thực** (từng giao dịch). Các hệ thống tài chính còn có **đối soát theo lô** (batch reconciliation), thường cuối ngày: đối tác gửi một file (hoặc cung cấp API) liệt kê mọi giao dịch trong ngày, và ta so khớp với sổ của mình.

Kết quả so khớp chia làm ba nhóm:
1. **Khớp (matched)**: có ở cả hai bên, cùng số tiền, cùng trạng thái. Không làm gì.
2. **Chỉ có ở phía ta**: ta ghi SUCCEEDED mà đối tác không có. Có thể ta ghi sai, hoặc giao dịch của đối tác bị chuyển sang ngày sau (lệch giờ chốt sổ, cut-off time).
3. **Chỉ có ở phía đối tác**: đối tác đã chuyển tiền mà ta không ghi nhận, đúng loại lỗi do "timeout coi là FAILED" sinh ra.

Nhóm 2 và 3 đi vào một hàng đợi ngoại lệ (exception queue) để người xử lý. Mục tiêu của thiết kế tốt là làm cho hàng đợi này **gần như rỗng**: idempotency và đối soát thời gian thực đã xử lý hầu hết, đối soát cuối ngày chỉ là lưới an toàn cuối.

Phép so sánh: đối soát giống việc cuối tháng bạn đối chiếu sao kê thẻ tín dụng với danh sách chi tiêu tự ghi. Phần lớn khớp; vài dòng lệch là chỗ cần gọi tổng đài.

```java
public record ReconResult(List<String> matched, List<String> onlyOurs, List<String> onlyTheirs,
                          List<String> amountMismatch) { }

public ReconResult reconcile(Map<String, BigDecimal> ours, Map<String, BigDecimal> theirs) {
    List<String> matched = new ArrayList<>(), onlyOurs = new ArrayList<>(),
                 onlyTheirs = new ArrayList<>(), mismatch = new ArrayList<>();
    ours.forEach((ref, amount) -> {
        BigDecimal other = theirs.get(ref);
        if (other == null) onlyOurs.add(ref);
        else if (other.compareTo(amount) != 0) mismatch.add(ref);   // BigDecimal: dùng compareTo, không dùng equals
        else matched.add(ref);
    });
    theirs.keySet().stream().filter(ref -> !ours.containsKey(ref)).forEach(onlyTheirs::add);
    return new ReconResult(matched, onlyOurs, onlyTheirs, mismatch);
}
```

Khóa để so khớp chính là `partnerRef` tất định của Phần 5. Không có khóa chung, đối soát phải ghép theo (số tiền, thời gian, tài khoản), vừa chậm vừa dễ nhầm.

### 6.6. Trade-off và giới hạn

- **Trải nghiệm người dùng**: người dùng thấy "đang xử lý" thay vì "thành công" ngay. Cần thiết kế UI và thông báo (push notification khi có kết quả).
- **Độ phức tạp vận hành**: thêm job, thêm trạng thái, thêm dashboard theo dõi số giao dịch UNKNOWN. Số này tăng đột biến là dấu hiệu đối tác có sự cố.
- **Phụ thuộc API tra cứu của đối tác**: không có API tra cứu thì chỉ còn đối soát file cuối ngày, nghĩa là giao dịch có thể "treo" đến hôm sau.
- **Hành động bù trừ (compensation)**: khi đối soát phát hiện lệch, việc sửa thường là một giao dịch bù (hoàn tiền, ghi điều chỉnh), không phải "sửa dòng cũ", để giữ lịch sử kiểm toán.

### 6.7. Ai đang dùng

- Mọi ngân hàng và tổ chức thanh toán đều có quy trình đối soát với tổ chức thẻ, với cổng thanh toán, với đối tác chi hộ; đây là yêu cầu vận hành cơ bản của ngành, không phải lựa chọn.
- Các cổng thanh toán như Stripe và Adyen cung cấp báo cáo đối soát (reconciliation/settlement report) để merchant so khớp với sổ của mình, và dùng webhook để báo kết quả cuối của các giao dịch bất đồng bộ.
- Amazon Builders' Library (bài về idempotent API) mô tả trường hợp request đến muộn sau khi tài nguyên đã thay đổi trạng thái, và cách EC2 chọn tôn trọng hợp đồng idempotent ban đầu, trả về trạng thái hiện tại của tài nguyên. Đây là cùng tinh thần "hỏi lại trạng thái thật" của đối soát.

> **Khi phỏng vấn, trả lời gọn như sau:** *"Khi gọi hệ thống ngoài bị timeout, tôi không đánh dấu thất bại và không retry mù, mà chuyển giao dịch sang UNKNOWN. Trước khi gọi tôi đã ghi SENDING kèm một mã tham chiếu tất định và commit, nên dù process chết vẫn còn dấu vết. Một job đối soát định kỳ hỏi lại đối tác bằng mã tham chiếu: tìm thấy thì cập nhật theo kết quả thật, không thấy thì chờ qua cửa sổ an toàn rồi mới kết luận hoặc gửi lại với cùng mã, quá số lần thì chuyển cho người xử lý. Cuối ngày còn có đối soát theo lô với file của đối tác, chia thành khớp, chỉ có phía ta, chỉ có phía họ. Lời gọi ra ngoài luôn nằm ngoài transaction DB."*

---

## Phần 7: Idempotent consumer nâng cao

Phần cơ bản (vì sao at-least-once chắc chắn sinh trùng, bảng `processed_message`, `INSERT ... ON CONFLICT DO NOTHING`, Inbox pattern) đã có ở **Phần 6 file [`../09-microservices/02-messaging-distributed-transaction.md`](../09-microservices/02-messaging-distributed-transaction.md)**. Hãy đọc phần đó trước. Ở đây ta đi vào những kịch bản mà bảng processed-message **một mình không đủ**.

### 7.1. Bài toán 1: dedupe theo eventId nhưng eventId không tất định

**Kịch bản:** `payment-service` publish event `PaymentSucceeded` sau khi commit. Code publish như sau:

```java
// Sau khi commit payment
kafkaTemplate.send("payments", new PaymentSucceeded(UUID.randomUUID().toString(), paymentId, amount));
```

Một lần, `send` bị timeout (broker chậm), code bắt lỗi và gửi lại, **tạo event mới với UUID mới**. Consumer `loyalty-service` có bảng processed-message đầy đủ, nhưng nhận hai event với hai `eventId` khác nhau, coi là hai sự kiện độc lập, và cộng điểm thưởng hai lần.

**Vì sao hỏng:** dedupe theo eventId chỉ đúng khi **cùng một sự kiện nghiệp vụ luôn mang cùng eventId**, dù được publish bao nhiêu lần. Sinh UUID tại thời điểm gửi phá vỡ điều đó.

**Cách đúng:**
- Với Transactional Outbox, eventId là khóa chính của dòng outbox, sinh **một lần** khi ghi outbox cùng transaction với nghiệp vụ. Relay có gửi lại bao nhiêu lần, eventId vẫn vậy.
- Hoặc suy eventId tất định từ nghiệp vụ: `"PaymentSucceeded:" + paymentId`. Một payment chỉ thành công một lần, nên chuỗi này là duy nhất cho sự kiện đó.
- Phòng thủ thêm ở consumer: dedupe theo **business key** thay vì (hoặc cùng với) eventId. `loyalty-service` đặt unique constraint trên `(payment_id)` ở bảng `loyalty_point_grant`: mỗi payment chỉ được cộng điểm một lần, bất kể event đến bao nhiêu lần với eventId gì.

### 7.2. Bài toán 2: side effect nằm ngoài database

**Kịch bản:** consumer `refund-service` nhận event `OrderCancelled`, gọi API hoàn tiền của cổng thanh toán, rồi ghi `processed_message`:

```java
@KafkaListener(topics = "orders.cancelled", groupId = "refund-service")
@Transactional
public void handle(OrderCancelled e) {
    if (processed.tryInsert("refund-service", e.eventId()) == 0) return;
    paymentGateway.refund(e.paymentId(), e.amount());   // gọi HTTP ra ngoài
    refundRepository.save(Refund.of(e));
}
```

Gọi `refund` thành công, nhưng ngay sau đó pod bị kill trước khi transaction commit. Transaction DB rollback, kể cả dòng `processed_message`. Kafka giao lại event (offset chưa commit). Lần này `tryInsert` thành công (vì dòng trước đã rollback), và `refund` được gọi **lần hai**. Khách được hoàn tiền hai lần.

**Vì sao hỏng:** bảng processed-message chỉ bảo vệ được những gì **nằm trong cùng transaction DB** với nó. Một lời gọi HTTP ra ngoài không rollback được.

**Cách đúng:** đưa idempotency xuống lời gọi ra ngoài, đúng tinh thần Phần 5:

```java
// eventId tất định → dùng làm Idempotency-Key khi gọi cổng thanh toán.
// Gọi lại bao nhiêu lần, cổng thanh toán cũng chỉ hoàn tiền một lần.
paymentGateway.refund(e.paymentId(), e.amount(), /* idempotencyKey */ "refund:" + e.orderId());
```

Với những side effect không có cơ chế idempotency (ví dụ gửi SMS qua nhà cung cấp không hỗ trợ key), có hai lựa chọn: chấp nhận khả năng trùng (một SMS trùng thường vô hại), hoặc ghi "ý định gửi" vào DB (outbox) trong transaction rồi để một worker gửi, ghi nhận đã gửi, và chấp nhận rằng crash giữa "gửi" và "ghi nhận" vẫn có thể gây trùng hiếm hoi. Không có cách nào đạt "exactly-once" thật sự với hệ thống ngoài không hợp tác; điều ta làm được là **at-least-once + idempotent** ở phía nhận.

### 7.3. Bài toán 3: event đến sai thứ tự

**Kịch bản:** `inventory-service` publish `StockChanged{sku, qty}` mỗi khi tồn kho thay đổi. Hai event liên tiếp: v5 `qty=10`, rồi v6 `qty=7`. Do retry ở producer hoặc do partition key không đúng, consumer `search-service` nhận v6 trước, v5 sau. Kết quả cuối trong search: `qty=10`, sai.

Bảng processed-message không giúp gì: cả hai event đều mới, đều được xử lý. Vấn đề không phải trùng mà là **cũ đè mới**.

**Cách đúng: version check (kiểm tra phiên bản).** Mỗi event mang version tăng dần của đối tượng (thường là cột `@Version` của aggregate ở phía producer). Consumer chỉ áp dụng khi version mới lớn hơn version đang có:

```java
@Modifying
@Query(value = """
    INSERT INTO product_search (sku, qty, version) VALUES (:sku, :qty, :version)
    ON CONFLICT (sku) DO UPDATE
       SET qty = EXCLUDED.qty, version = EXCLUDED.version
       WHERE product_search.version < EXCLUDED.version
    """, nativeQuery = true)
int upsertIfNewer(@Param("sku") String sku, @Param("qty") int qty, @Param("version") long version);
```

Câu lệnh này xử lý được ba tình huống trong một lần: chưa có dòng thì chèn; event mới hơn thì cập nhật; event cũ hơn **hoặc trùng** thì không làm gì (vì `version < version` là false). Nghĩa là version check vừa chống trùng, vừa chống sai thứ tự, mà không cần bảng processed-message. Điều kiện để dùng: event phải mang **trạng thái đầy đủ** (state-carrying, "tồn kho bây giờ là 7") chứ không phải **delta** ("giảm 3").

### 7.4. Bài toán 4: event dạng delta và thao tác cộng dồn

Nếu event là delta (`PointsEarned{userId, +100}`), version check không áp dụng được, vì không có "trạng thái mới nhất" để so. Cách làm giống Phần 5.4: ghi mỗi delta thành một dòng có khóa duy nhất theo nguồn, và chỉ cộng tổng khi dòng được chèn:

```sql
CREATE TABLE point_transaction (
    user_id     VARCHAR(32) NOT NULL,
    source_ref  VARCHAR(100) NOT NULL,   -- ví dụ "payment:P1", tất định theo nghiệp vụ
    points      INT NOT NULL,
    PRIMARY KEY (user_id, source_ref)
);
```

Đây là lý do nhiều hệ thống tài chính thiết kế dữ liệu dạng **ledger / append-only** ngay từ đầu: idempotency trở thành "chèn nếu chưa có", vốn rất dễ làm đúng.

### 7.5. Bài toán 5: cửa sổ chống trùng ngắn hơn cửa sổ giao lại

**Kịch bản:** bảng `processed_message` được dọn các dòng cũ hơn 3 ngày cho nhẹ. Một tuần sau, đội vận hành phát hiện một loạt message trong Dead Letter Topic (DLT) bị lỗi do bug đã sửa, và **replay** toàn bộ DLT về topic chính. Trong số đó có những message đã được xử lý thành công trước khi rơi vào DLT ở một lần giao khác. Dòng processed-message của chúng đã bị dọn, nên chúng được xử lý lần hai.

Tương tự: reset offset của consumer group về một tuần trước để xử lý lại sau sự cố.

**Quy tắc:** thời gian giữ dữ liệu chống trùng phải **dài hơn khoảng thời gian tối đa mà một message có thể được giao lại**, tính cả các thao tác thủ công như replay DLT, reset offset. Với dữ liệu quan trọng, dựa vào unique constraint trên business key (tồn tại mãi cùng dữ liệu nghiệp vụ) thay vì một bảng processed-message có TTL.

### 7.6. Bài toán 6: hai bản trùng được xử lý song song

Sau một lần rebalance, consumer cũ chưa kịp dừng hẳn mà consumer mới đã nhận partition, nên cùng một message có thể đang được xử lý ở hai nơi **cùng lúc**. Kiểm tra kiểu `if (!processed.exists(id)) { ...; processed.save(id); }` sẽ để lọt cả hai (check-then-act, giống sai lầm 3.5). Cách đúng vẫn là "chèn trước, xử lý sau" trong cùng transaction: bản thứ hai sẽ bị chặn ở câu INSERT cho tới khi bản thứ nhất commit, rồi nhận 0 dòng.

### 7.7. Tóm tắt các kỹ thuật

| Tình huống | Bảng processed-message đủ chưa? | Kỹ thuật bổ sung |
|---|---|---|
| Broker giao lại cùng message | Đủ | |
| Producer publish lại với eventId mới | Không | eventId tất định (outbox), dedupe theo business key |
| Side effect ra ngoài (HTTP, email) | Không | Truyền idempotency key xuống, outbox cho side effect |
| Sai thứ tự | Không | Version check với upsert có điều kiện |
| Event dạng delta | Có, nhưng mong manh | Ledger có khóa duy nhất theo nguồn |
| Replay sau nhiều ngày | Không, nếu TTL ngắn | TTL dài hơn cửa sổ replay, unique business key |
| Hai bản xử lý song song | Đủ nếu "chèn trước" | Không check-then-act |

### 7.8. Ai đang dùng

- Kafka Streams và Kafka transaction đạt exactly-once cho luồng **Kafka → Kafka**; khi có side effect ra ngoài Kafka (DB, HTTP), tài liệu và cộng đồng Kafka đều khuyến nghị consumer idempotent như trên.
- MassTransit và NServiceBus bên .NET có sẵn inbox/outbox; Spring Modulith có event publication registry cho phía outbox. Không framework nào giải quyết hộ side effect ra hệ thống ngoài: đó vẫn là việc của thiết kế nghiệp vụ.

> **Khi phỏng vấn, trả lời gọn như sau:** *"Bảng processed-message chỉ là lớp cơ bản. Tôi bảo đảm eventId tất định bằng cách sinh nó cùng dòng outbox, vì nếu producer gửi lại với UUID mới thì dedupe theo id vô dụng; với nghiệp vụ quan trọng tôi dedupe thêm theo business key bằng unique constraint. Side effect ra ngoài DB như gọi API hoàn tiền thì bảng processed-message không bảo vệ được vì không rollback được, nên tôi truyền eventId làm idempotency key xuống đối tác. Với event mang trạng thái, tôi dùng version check trong câu upsert để vừa chống trùng vừa chống sai thứ tự; event dạng delta thì ghi ledger có khóa duy nhất. Cuối cùng, thời gian giữ dữ liệu chống trùng phải dài hơn cửa sổ có thể replay."*

---

## Phần 8: Retry an toàn, backoff và jitter

### 8.1. Bài toán: retry "cho chắc" làm mọi thứ tệ hơn

Một service gọi sang `pricing-service` với code retry tự viết:

```java
for (int i = 0; i < 5; i++) {
    try {
        return pricingClient.getPrice(sku);
    } catch (Exception e) {
        Thread.sleep(100);   // chờ cố định 100ms rồi thử lại
    }
}
throw new PricingUnavailableException();
```

Đoạn code có ba vấn đề, mỗi vấn đề ứng với một câu hỏi phải trả lời trước khi retry:

1. **Retry cái gì?** `catch (Exception e)` bắt mọi lỗi, kể cả `400 Bad Request` do sku sai định dạng. Lỗi đó retry 100 lần vẫn sai, chỉ tốn tài nguyên.
2. **Có an toàn để retry không?** Ở đây `getPrice` là GET nên an toàn. Nhưng nếu ai đó copy đoạn này sang `orderClient.placeOrder(...)` (POST không có idempotency key), mỗi lần retry sau timeout có thể tạo thêm một đơn.
3. **Retry lúc nào?** Chờ cố định 100ms. Khi `pricing-service` quá tải và 2.000 request cùng lỗi một lúc, cả 2.000 request cùng retry sau đúng 100ms, tạo thành từng "đợt sóng" dồn dập đập vào một service đang yếu.

### 8.2. Retry cái gì: phân loại lỗi

Quy tắc chung: **chỉ retry lỗi tạm thời (transient), và chỉ khi thao tác an toàn để lặp lại**.

| Loại lỗi | Ví dụ | Retry? |
|---|---|---|
| Không kết nối được | `ConnectException` (connection refused), DNS lỗi tạm | Có. Request chắc chắn chưa tới server, kể cả POST cũng an toàn |
| Timeout, connection reset | `SocketTimeoutException` | Chỉ khi thao tác idempotent (GET/PUT/DELETE, hoặc POST có idempotency key) |
| Server quá tải, tạm thời | `503 Service Unavailable`, `502`, `504` | Có (nếu idempotent), có backoff; tôn trọng `Retry-After` nếu có |
| Bị giới hạn tốc độ | `429 Too Many Requests` | Có, nhưng phải chờ theo `Retry-After`, không retry ngay |
| Lỗi client | `400`, `401`, `403`, `404`, `422` | Không. Retry vẫn ra kết quả y hệt |
| Lỗi nghiệp vụ | "số dư không đủ", "mã giảm giá hết hạn" | Không bao giờ |
| `500 Internal Server Error` | Bug, NPE ở server | Thường không, hoặc tối đa 1 lần; bug thì retry không sửa được |

Về method HTTP: RFC 9110 định nghĩa GET, HEAD, OPTIONS, TRACE là **safe** (không thay đổi trạng thái), và PUT, DELETE cùng các safe method là **idempotent**. POST và PATCH thì không. RFC cũng nói client có thể tự động retry một request nếu biết method của nó là idempotent. Nhưng hãy nhớ đây là **hợp đồng ngữ nghĩa**, không phải bảo đảm kỹ thuật: một `PUT /accounts/1/balance {"delta": 100}` do ai đó thiết kế sai vẫn không idempotent dù là PUT. Ngược lại, POST có idempotency key thì retry an toàn.

### 8.3. Retry lúc nào: exponential backoff

**Exponential backoff** (lùi theo cấp số nhân): mỗi lần thất bại, thời gian chờ trước lần thử tiếp theo tăng gấp đôi (hoặc nhân hệ số khác), có giới hạn trên (cap):

```
wait = min(cap, base * 2^attempt)
base = 100ms, cap = 5s  →  100ms, 200ms, 400ms, 800ms, 1.6s, 3.2s, 5s, 5s...
```

Ý tưởng: lỗi thoáng qua thì retry sớm là đủ; lỗi kéo dài thì càng về sau càng chờ lâu, cho server thời gian hồi phục. Giống khi gọi điện cho một người đang bận: lần đầu gọi lại sau 1 phút, lần sau 5 phút, lần sau nữa 30 phút, chứ không bấm gọi liên tục.

Nhưng exponential backoff **một mình vẫn chưa đủ**. Nếu 2.000 client cùng thất bại lúc T, tất cả cùng retry lúc T+100ms, rồi cùng lúc T+300ms, T+700ms... Các đợt sóng thưa dần nhưng **mỗi đợt vẫn dồn 2.000 request vào cùng một thời điểm**.

### 8.4. Jitter: làm các lần retry "lệch pha" nhau

**Jitter** là thêm yếu tố ngẫu nhiên vào thời gian chờ để các client không retry đồng loạt. Bài viết "Exponential Backoff And Jitter" của Marc Brooker trên AWS Architecture Blog (2015) đã mô phỏng và so sánh các biến thể:

```
Không jitter:        sleep = min(cap, base * 2^attempt)
Full jitter:         sleep = random(0, min(cap, base * 2^attempt))
Equal jitter:        temp = min(cap, base * 2^attempt); sleep = temp/2 + random(0, temp/2)
Decorrelated jitter: sleep = min(cap, random(base, previousSleep * 3))
```

Kết luận của bài viết: phiên bản không jitter tệ nhất rõ rệt; **full jitter** và **decorrelated jitter** cho tổng số lần gọi và thời gian hoàn thành tốt nhất; equal jitter kém hơn một chút. Full jitter là lựa chọn mặc định hợp lý vì đơn giản.

Hình dung với 2.000 client, attempt thứ 3 (cửa sổ 800ms):

```
Không jitter:   |██████████████████████████|                         ← 2.000 request trong 1ms
                T+700ms

Full jitter:    |▂▃▂▃▂▂▃▂▃▂▂▃▂▃▂▂▃▂▃▂▂▃▂▃▂▂▃▂▃▂▂▃▂▃▂▂▃▂▃▂▂▃▂▃▂|    ← 2.000 request rải đều trong 800ms
                T                                           T+800ms
```

Code full jitter (Java 17+):

```java
public final class Backoff {
    private Backoff() {}

    /** Full jitter: chờ ngẫu nhiên trong [0, min(cap, base * 2^attempt)]. attempt bắt đầu từ 0. */
    public static Duration fullJitter(int attempt, Duration base, Duration cap) {
        long exp = base.toMillis() * (1L << Math.min(attempt, 30));   // chặn để không tràn số
        long upper = Math.min(cap.toMillis(), exp);
        return Duration.ofMillis(ThreadLocalRandom.current().nextLong(upper + 1));
    }
}
```

Amazon Builders' Library ("Timeouts, retries, and backoff with jitter") còn khuyên thêm jitter vào **mọi** tác vụ định kỳ (cron, job dọn dẹp, refresh cache), không chỉ retry: nếu 1.000 instance cùng refresh cache lúc 00:00:00, đó cũng là một cơn bão tự tạo ra.

### 8.5. Retry trong giới hạn thời gian của người gọi

Một chi tiết hay bị bỏ qua: tổng thời gian của tất cả các lần thử phải nằm trong **deadline** của người gọi. Nếu API gateway timeout sau 5 giây, mà service bên trong retry 3 lần với timeout 3 giây mỗi lần, thì lần thử thứ hai và thứ ba là vô ích: client đã bỏ đi, nhưng service vẫn tiêu tốn tài nguyên (và có thể vẫn tạo side effect). Cách làm tốt là truyền deadline xuống (gRPC có sẵn deadline propagation; với HTTP thì tự truyền qua header) và dừng retry khi không còn đủ thời gian.

### 8.6. Ai đang dùng

- **AWS SDK** dùng exponential backoff có jitter làm chiến lược retry mặc định, và chỉ retry các lỗi được phân loại là có thể retry (throttling, lỗi tạm thời).
- **gRPC** có retry policy khai báo trong service config với các trường `maxAttempts`, `initialBackoff`, `maxBackoff`, `backoffMultiplier`, `retryableStatusCodes`; độ trễ được ngẫu nhiên hóa.
- **Google Cloud client libraries** và tài liệu Google Cloud đều khuyến nghị "truncated exponential backoff" có jitter.

> **Khi phỏng vấn, trả lời gọn như sau:** *"Tôi chỉ retry lỗi tạm thời như connection refused, 502/503/504, 429 theo Retry-After, và timeout thì chỉ khi thao tác idempotent: GET, PUT, DELETE, hoặc POST có idempotency key. Lỗi 4xx và lỗi nghiệp vụ không bao giờ retry. Khoảng chờ dùng exponential backoff có giới hạn trên, cộng full jitter, tức chờ ngẫu nhiên từ 0 đến min(cap, base nhân 2 mũ attempt), vì không có jitter thì mọi client retry đồng loạt thành từng đợt sóng. Tổng thời gian retry phải nằm trong deadline của người gọi, nếu không chỉ tốn tài nguyên vô ích."*

---

## Phần 9: Retry storm và retry amplification

### 9.1. Bài toán: một sự cố nhỏ thành sập toàn hệ thống

Một hệ thống thương mại điện tử có chuỗi gọi ba tầng, và **mỗi tầng** đều được cấu hình "retry 3 lần" (tức tối đa 3 lần thử) vì team nào cũng nghĩ "retry cho chắc":

```
API Gateway (3 lần) ──► order-service (3 lần) ──► inventory-service (3 lần) ──► Database
```

Database chậm lại vì một câu query nặng. `inventory-service` timeout khi gọi DB. Đếm số lần gọi xuống DB cho **một** request của người dùng:

- `inventory-service` thử 3 lần gọi DB.
- `order-service` thấy `inventory-service` lỗi, thử lại 3 lần, mỗi lần `inventory-service` lại thử DB 3 lần: 3 × 3 = 9.
- Gateway thấy `order-service` lỗi, thử lại 3 lần: 3 × 3 × 3 = **27 lần gọi DB** cho một request.

Database đang yếu vì tải tăng, giờ nhận gấp 27 lần tải. Nó không bao giờ hồi phục được, vì càng chậm thì càng nhiều retry. Hiện tượng này gọi là **retry amplification** (khuếch đại do retry), và khi nó lan khắp hệ thống thì gọi là **retry storm** (cơn bão retry). Amazon Builders' Library đưa ra con số còn đáng sợ hơn: với một stack sâu 5 tầng, mỗi tầng thử 3 lần, tải lên database có thể tăng **243 lần** (3^5).

Thêm một cạm bẫy: nhiều tầng retry mà **không ai biết**. Thư viện HTTP client có thể có retry mặc định; service mesh (Istio/Envoy) có thể được cấu hình retry ở sidecar; SDK của cloud có retry riêng; cộng thêm Resilience4j trong code và app di động tự retry. Năm tầng retry chồng lên nhau là chuyện có thật.

### 9.2. Cách ngây thơ: giảm số lần retry ở mỗi tầng

Giảm từ 3 xuống 2 thì 2^3 = 8, vẫn gấp 8 lần. Bản chất vấn đề là **phép nhân**, không phải con số ở từng tầng.

### 9.3. Giải pháp 1: chỉ retry ở một tầng

Amazon Builders' Library khuyến nghị trực tiếp: **retry ở một điểm duy nhất trong stack**. Thường chọn:
- Tầng **gần lỗi nhất** (ngay phía trên dependency hay lỗi tạm thời), vì nó biết rõ nhất lỗi nào là tạm thời và thao tác có idempotent không; các tầng trên không retry.
- Hoặc tầng **ngoài cùng** (client), khi các tầng trong rẻ và mọi thao tác đều idempotent.

Để các tầng phối hợp, tầng dưới nên báo cho tầng trên "đừng retry nữa". Sách Google SRE (chương "Handling Overload") mô tả việc dùng một mã lỗi riêng kiểu "overloaded; don't retry" để khi tầng dưới đã retry và vẫn thất bại, tầng trên không retry chồng lên. Với HTTP, có thể quy ước: tầng dưới đã retry hết thì trả `503` kèm header tùy chỉnh (ví dụ `X-Retry-Exhausted: true`), và tầng trên cấu hình không retry khi thấy header đó.

### 9.4. Giải pháp 2: retry budget

**Retry budget** (ngân sách retry) giới hạn retry theo **tỷ lệ** thay vì theo từng request: "số lần retry không được vượt quá 10% số request thành công gần đây". Khi hệ thống khỏe, 10% là thừa cho lỗi lẻ tẻ. Khi hệ thống sập và 100% request lỗi, budget cạn ngay, gần như không retry nữa, nên tải lên dependency chỉ tăng tối đa khoảng 10% thay vì gấp 3 hay 27 lần.

Cài đặt phổ biến là **token bucket**: mỗi request thành công nạp thêm một phần token, mỗi lần retry tiêu một token, hết token thì không retry.

```java
/** Retry budget đơn giản: retry tối đa ~10% số lần thành công, giữ tối đa 100 token. */
public final class RetryBudget {
    private static final double TOKEN_PER_SUCCESS = 0.1;
    private static final double MAX_TOKENS = 100;
    private double tokens = MAX_TOKENS;

    public synchronized void onSuccess() {
        tokens = Math.min(MAX_TOKENS, tokens + TOKEN_PER_SUCCESS);
    }

    /** Gọi trước mỗi lần retry. false nghĩa là hết ngân sách: trả lỗi luôn, không retry. */
    public synchronized boolean tryAcquireRetry() {
        if (tokens >= 1) {
            tokens -= 1;
            return true;
        }
        return false;
    }
}
```

Ví dụ thực tế:
- **AWS SDK**: Builders' Library cho biết AWS đã thêm cơ chế giới hạn retry cục bộ bằng token bucket vào AWS SDK từ năm 2016.
- **gRPC**: service config có `retryThrottling` với `maxTokens` và `tokenRatio`: mỗi lần lỗi trừ token, mỗi lần thành công cộng `tokenRatio`, và chỉ cho retry khi số token còn trên một ngưỡng.
- **Finagle** (thư viện RPC của Twitter) có `RetryBudget`; **Envoy** có `retry_budget` tính theo phần trăm số request đang hoạt động.
- **Google SRE book** đề xuất cả giới hạn mỗi request (tối đa 3 lần thử) lẫn giới hạn mỗi client (tỷ lệ retry dưới 10%).

### 9.5. Giải pháp 3: kết hợp với circuit breaker

Retry budget giới hạn **lượng** retry; **circuit breaker** (cầu dao) thì ngắt hẳn việc gọi khi tỷ lệ lỗi vượt ngưỡng, trả lỗi ngay (fail fast) trong một khoảng thời gian, rồi thử lại vài request để xem dependency đã hồi phục chưa. Hai cơ chế bổ sung cho nhau: retry xử lý lỗi lẻ tẻ, circuit breaker xử lý sự cố kéo dài. Chi tiết circuit breaker nằm ở file khác của thư mục microservices; ở đây chỉ cần nhớ thứ tự lồng nhau ở Phần 10.

### 9.6. Trade-off

- Retry ở một tầng nghĩa là các tầng khác phải **chấp nhận trả lỗi** sớm hơn; cần thống nhất toàn tổ chức (thường qua thư viện client dùng chung hoặc cấu hình mesh).
- Retry budget làm tỷ lệ lỗi người dùng thấy tăng lên khi có sự cố, đổi lại hệ thống hồi phục nhanh hơn. Đây là đánh đổi có chủ đích: thà 30% request lỗi trong 2 phút còn hơn 100% lỗi trong 30 phút.
- Retry, kể cả khi đúng, luôn làm **tăng độ trễ đuôi** (tail latency): request phải retry có thời gian gấp nhiều lần bình thường.

> **Khi phỏng vấn, trả lời gọn như sau:** *"Retry ở nhiều tầng nhân lên theo cấp số nhân: 3 tầng mỗi tầng 3 lần thử là 27 lần gọi xuống dưới cho một request, Amazon tính ví dụ 5 tầng ra 243 lần, nên một dependency đang yếu sẽ bị đè chết thay vì hồi phục. Tôi xử lý bằng cách chỉ retry ở một tầng, thường là tầng ngay trên dependency, các tầng khác không retry, và tầng dưới báo cho tầng trên khi đã retry hết. Thêm retry budget kiểu token bucket để tổng số retry không vượt khoảng 10% số request, như AWS SDK, gRPC retry throttling hay Envoy đã làm. Cuối cùng là circuit breaker để fail fast khi sự cố kéo dài, và kiểm tra cả các tầng retry ẩn như HTTP client, service mesh, SDK."*

---

## Phần 10: Resilience4j Retry đúng cách

### 10.1. Bài toán: annotation có mà như không

Một team thêm Resilience4j để retry lời gọi sang đối tác, viết như sau:

```java
@Service
public class QuoteService {

    public Quote getQuote(String symbol) {
        // ... validate ...
        return fetchFromPartner(symbol);            // gọi nội bộ: this.fetchFromPartner(...)
    }

    @Retry(name = "partner")                        // annotation nằm trên method được gọi nội bộ
    public Quote fetchFromPartner(String symbol) {
        return partnerClient.getQuote(symbol);
    }
}
```

Trên môi trường test, đối tác lỗi một lần là request thất bại ngay, không hề retry. Log không có dòng nào của Resilience4j. Team mất nửa ngày để tìm ra nguyên nhân.

### 10.2. Vì sao hỏng: self-invocation

`@Retry`, `@CircuitBreaker`, `@Bulkhead`, `@RateLimiter`, `@TimeLimiter` của Resilience4j (module `resilience4j-spring-boot3`) đều hoạt động bằng **Spring AOP**: Spring tạo một proxy bọc ngoài bean, và chỉ những lời gọi **đi qua proxy** mới bị aspect chặn. Lời gọi `this.fetchFromPartner()` từ bên trong cùng class đi thẳng vào object thật, bỏ qua proxy, nên annotation không có tác dụng. Đây đúng là **self-invocation problem** đã phân tích kỹ ở Phần 4 file [`../04-spring-core/02-aop-proxy-transaction.md`](../04-spring-core/02-aop-proxy-transaction.md), cùng bản chất với `@Transactional`, `@Async`, `@Cacheable`.

Ngoài ra, để các annotation này chạy, ứng dụng Spring Boot 3 cần có AOP trên classpath (dependency `spring-boot-starter-aop` đi kèm `resilience4j-spring-boot3`). Thiếu AOP thì annotation cũng im lặng không làm gì.

**Cách sửa:** tách method có annotation ra một bean riêng (cách sạch nhất), hoặc không dùng annotation mà dùng API lập trình của Resilience4j (`Retry.decorateSupplier(...)`), vốn không phụ thuộc proxy.

### 10.3. Cấu hình đúng

```yaml
resilience4j:
  retry:
    instances:
      partner:
        max-attempts: 3                     # TỔNG số lần thử, gồm cả lần đầu (không phải "3 lần retry")
        wait-duration: 200ms                # khoảng chờ cơ sở
        enable-exponential-backoff: true
        exponential-backoff-multiplier: 2
        exponential-max-wait-duration: 2s   # cap
        enable-randomized-wait: true        # jitter
        randomized-wait-factor: 0.5         # khoảng chờ dao động ±50% quanh giá trị exponential
        retry-exceptions:                   # CHỈ retry những lỗi tạm thời này
          - org.springframework.web.client.ResourceAccessException   # lỗi I/O: connect refused, timeout
          - org.springframework.web.client.HttpServerErrorException$ServiceUnavailable
          - org.springframework.web.client.HttpServerErrorException$BadGateway
          - org.springframework.web.client.HttpServerErrorException$GatewayTimeout
        ignore-exceptions:                  # không bao giờ retry
          - org.springframework.web.client.HttpClientErrorException
          - com.example.partner.BusinessRejectedException
```

Vài điểm cần hiểu thay vì chép:
- `max-attempts` tính **cả lần gọi đầu tiên**. `max-attempts: 3` nghĩa là 1 lần gọi + 2 lần retry.
- `retry-exceptions` là danh sách trắng: khi đã khai báo, chỉ exception thuộc danh sách (hoặc lớp con) mới được retry. Đây là cách an toàn hơn danh sách đen, vì lỗi mới phát sinh sẽ mặc định không retry.
- Resilience4j so khớp theo **kiểu của exception được ném ra**, không theo `cause`. `RestClient`/`RestTemplate` bọc cả `ConnectException` lẫn `SocketTimeoutException` trong `ResourceAccessException`, nên khai báo `java.net.ConnectException` sẽ không bao giờ khớp. Instance `partner` ở đây là lời gọi đọc (GET báo giá) nên retry cả timeout là được. Với POST không idempotent, chỉ muốn retry khi "chắc chắn chưa gửi", hãy dùng thuộc tính `retry-exception-predicate` trỏ tới một class `Predicate<Throwable>` tự viết, kiểm tra `getCause() instanceof ConnectException`.
- Randomized wait của Resilience4j là jitter quanh giá trị trung tâm (kiểu "±factor"), không phải đúng công thức full jitter. Nếu muốn full jitter, tự cung cấp `IntervalFunction`:

```java
@Configuration
public class RetryConfigCustom {

    @Bean
    public RetryConfigCustomizer partnerFullJitter() {
        // IntervalFunction là functional interface: nhận số thứ tự lần thử (bắt đầu từ 1), trả về ms phải chờ
        IntervalFunction fullJitter = attempt -> {
            long upper = Math.min(2_000L, 200L * (1L << Math.min(attempt - 1, 20)));
            return ThreadLocalRandom.current().nextLong(upper + 1);
        };
        return RetryConfigCustomizer.of("partner", builder -> builder.intervalFunction(fullJitter));
    }
}
```

(Khi tự cung cấp `intervalFunction` thì bỏ các thuộc tính backoff/randomized trong YAML cho instance đó, để tránh hai cấu hình chồng nhau gây lỗi khởi động hoặc khó đoán.)

### 10.4. Thứ tự lồng nhau với CircuitBreaker và @Transactional

Khi đặt nhiều annotation Resilience4j trên cùng một method, thứ tự mặc định từ ngoài vào trong là:

```
Retry ( CircuitBreaker ( RateLimiter ( TimeLimiter ( Bulkhead ( method ) ) ) ) )
```

Retry nằm ngoài cùng: mỗi lần thử đi qua circuit breaker. Khi breaker mở, nó ném `CallNotPermittedException` ngay; nếu exception này nằm trong danh sách retry thì Retry sẽ thử lại vô ích vài lần nữa, nên hãy để nó **không** được retry (danh sách trắng ở trên đã tự loại nó). Thứ tự có thể đổi bằng các thuộc tính như `resilience4j.retry.retry-aspect-order` và `resilience4j.circuitbreaker.circuit-breaker-aspect-order`, nhưng hầu hết trường hợp nên giữ mặc định.

Với `@Transactional`: **retry phải nằm ngoài transaction**. Nếu transaction bọc ngoài retry, cả ba lần thử chạy trong cùng một transaction: lần thử đầu thất bại có thể đã đánh dấu transaction rollback-only, hoặc để lại thay đổi dở dang, và các lần thử sau chạy trên trạng thái bẩn. Cách đơn giản nhất để không phải nhớ thứ tự aspect: đặt `@Retry` ở một bean bên ngoài, gọi sang bean khác có `@Transactional`. Mỗi lần thử là một transaction mới, sạch.

Và nhớ quy tắc của Phần 6: **không gọi HTTP ra ngoài bên trong transaction DB**.

### 10.5. Bẫy: retry POST đặt lệnh mà không có idempotency key

```java
@Retry(name = "exchange")                    // max-attempts: 3, retry cả SocketTimeoutException
public OrderAck submit(Order order) {
    return exchangeClient.post("/orders", order);   // POST, không có Idempotency-Key, không có ClOrdID cố định
}
```

Lần gọi đầu đến được sàn và được khớp, nhưng response bị timeout. Resilience4j thấy `SocketTimeoutException` nằm trong danh sách retry, gọi lại. Sàn nhận một lệnh mới hoàn toàn. Sau 3 lần thử, khách hàng có thể có 3 lệnh. Annotation `@Retry` **không biết gì** về ngữ nghĩa nghiệp vụ; nó chỉ lặp lại lời gọi.

**Cách đúng**, chọn một trong hai:
1. Làm cho lời gọi idempotent trước (truyền `clientOrderId`/idempotency key tất định như Phần 5), rồi mới retry timeout.
2. Hoặc không retry timeout cho POST: chỉ retry `ConnectException` (chắc chắn chưa gửi), còn timeout thì chuyển trạng thái UNKNOWN và để đối soát xử lý (Phần 6).

### 10.6. Fallback

`@Retry(name = "partner", fallbackMethod = "quoteFallback")` gọi method fallback khi hết số lần thử. Method fallback phải nằm trong cùng class, cùng kiểu trả về, cùng danh sách tham số và thêm một tham số cuối là exception:

```java
public Quote quoteFallback(String symbol, Throwable t) {
    return quoteCache.lastKnown(symbol).orElseThrow(() -> new QuoteUnavailableException(symbol, t));
}
```

Cẩn thận: fallback cho **thao tác ghi** (trả về "thành công giả") là nguy hiểm. Fallback hợp lý cho đọc (giá cuối cùng đã biết, dữ liệu cache), còn với ghi thì fallback nên là trả lỗi rõ ràng hoặc chuyển trạng thái UNKNOWN.

### 10.7. Lựa chọn khác trong hệ sinh thái Spring

- **Spring Retry** (`@Retryable`, `@Recover`, cần `@EnableRetry`): thư viện lâu đời, cũng dựa trên AOP proxy nên có cùng bẫy self-invocation.
- **Spring Framework 7** (đi kèm Spring Boot 4) đưa một phần chức năng retry vào core, với `@Retryable` trong package `org.springframework.resilience.annotation` (bật bằng `@EnableResilientMethods`) và hỗ trợ backoff có jitter. Nếu dự án đã lên Spring Boot 4, nên xem tài liệu chính thức trước khi thêm thư viện ngoài.
- Dù dùng thư viện nào, các nguyên tắc ở Phần 8 và 9 không đổi: danh sách trắng exception, backoff có jitter, chỉ retry ở một tầng, chỉ retry thao tác idempotent.

> **Khi phỏng vấn, trả lời gọn như sau:** *"Annotation `@Retry` của Resilience4j chạy bằng Spring AOP nên gọi nội bộ trong cùng class sẽ không retry; tôi đặt nó ở bean riêng hoặc dùng API lập trình. Tôi cấu hình `retry-exceptions` dạng danh sách trắng chỉ gồm lỗi tạm thời, `max-attempts` nhớ là tính cả lần đầu, exponential backoff có cap và jitter. Retry mặc định nằm ngoài CircuitBreaker, và `CallNotPermittedException` không được retry. Retry phải nằm ngoài `@Transactional` để mỗi lần thử là transaction mới. Và tuyệt đối không retry timeout của một POST đặt lệnh hay trừ tiền nếu lời gọi đó chưa có idempotency key hoặc ID tất định."*

---

## Góc nhìn từ .NET

Bảng đối chiếu nhanh, sau đó là những khác biệt cần nói được bằng lời:

| Chủ đề | Java / Spring | .NET |
|---|---|---|
| Middleware idempotency | `OncePerRequestFilter` hoặc `HandlerInterceptor`, tự viết | Middleware hoặc `IAsyncActionFilter`, tự viết hoặc dùng thư viện cộng đồng; ASP.NET Core không có sẵn |
| Đọc body nhiều lần | Tự viết wrapper; `ContentCachingRequestWrapper` chỉ cache khi đã đọc | `HttpRequest.EnableBuffering()` |
| Bắt lỗi unique constraint | `DataIntegrityViolationException` / `DuplicateKeyException` | `DbUpdateException` (EF Core) bọc lỗi của provider, ví dụ `PostgresException` với SqlState `23505` |
| Upsert | Native query `ON CONFLICT`, `MERGE` | Raw SQL, hoặc thư viện mở rộng EF Core; EF Core không có upsert dựng sẵn |
| Retry, circuit breaker | Resilience4j, Spring Retry, Spring Framework 7 `@Retryable` | Polly (v8: `ResiliencePipeline`), `Microsoft.Extensions.Http.Resilience` |
| Backoff có jitter | Resilience4j `enable-randomized-wait` hoặc `IntervalFunction` tự viết | Polly v8 `RetryStrategyOptions { BackoffType = DelayBackoffType.Exponential, UseJitter = true }` |
| Retry gắn vào HTTP client | Tự bọc quanh `RestClient`, hoặc qua annotation trên service | `AddStandardResilienceHandler()` trên `IHttpClientBuilder` |
| Inbox/Outbox cho consumer | Tự viết, Spring Modulith cho outbox | MassTransit, NServiceBus có sẵn |

**1. Cơ chế gắn retry khác nhau dẫn tới bẫy khác nhau.** Bên .NET, retry thường gắn vào `HttpClient` qua `IHttpClientFactory` và `DelegatingHandler`, nên không có bẫy self-invocation: mọi lời gọi HTTP qua client đó đều được bọc. Bên Spring, retry thường gắn vào method của bean qua AOP, nên gọi nội bộ thì mất retry. Ngược lại, vì .NET bọc ở tầng HTTP client, rất dễ vô tình retry **mọi** request, kể cả POST. `Microsoft.Extensions.Http.Resilience` có tùy chọn để tắt retry cho method không an toàn (`DisableForUnsafeHttpMethods()`); hãy kiểm tra cấu hình thay vì giả định.

**2. Polly và Resilience4j cùng triết lý.** Dev .NET đã quen Polly sẽ thấy Resilience4j rất giống: retry, circuit breaker, timeout, bulkhead, rate limiter, kết hợp theo pipeline. Khác biệt chủ yếu là Polly dùng builder trong code là chính, còn Resilience4j trong Spring Boot thiên về cấu hình YAML cộng annotation.

**3. Idempotency key là chuyện thiết kế, không phụ thuộc nền tảng.** Toàn bộ Phần 2 đến Phần 7 áp dụng y hệt cho .NET. Điểm duy nhất khác là chi tiết kỹ thuật: cách bắt lỗi unique constraint, cách đọc body, cách đăng ký middleware.

---

## Câu hỏi phỏng vấn thường gặp

### Cơ bản

**Q1. Idempotent là gì? Cho ví dụ thao tác idempotent và không idempotent.**
<details><summary>Đáp án</summary>

Idempotent là thực hiện nhiều lần cho cùng kết quả như thực hiện một lần. Với API, nghĩa là gọi N lần thì trạng thái hệ thống thay đổi như gọi một lần, và các lần lặp nhận câu trả lời tương đương.

Ví dụ idempotent: `UPDATE ... SET status = 'PAID'`, `DELETE` theo id, `PUT` ghi đè toàn bộ object. Không idempotent: `INSERT` với id tự tăng, `balance = balance - 100`, `POST /orders`. Xem Phần 1.4.

Điểm cộng: nói được vế thứ hai (câu trả lời tương đương), không chỉ vế side effect.

</details>

**Q2. Vì sao timeout không có nghĩa là thất bại?**
<details><summary>Đáp án</summary>

Vì timeout chỉ cho biết client không nhận được response kịp, không cho biết server đã làm gì. Request có thể mất trên đường đi, server có thể đang xử lý, hoặc đã xử lý xong và response bị mất trên đường về. Ba trường hợp trông giống hệt nhau từ phía client.

Hệ quả: coi timeout là thất bại rồi retry có thể làm hai lần; coi là thất bại rồi không retry có thể mất dấu giao dịch đã thành công. Xem Phần 1.2.

Điểm cộng: liên hệ Two Generals' Problem và phân biệt connection refused (chắc chắn chưa gửi) với timeout.

</details>

**Q3. Method HTTP nào idempotent? POST có retry được không?**
<details><summary>Đáp án</summary>

Theo RFC 9110, GET, HEAD, OPTIONS, TRACE là safe, còn PUT, DELETE và các safe method là idempotent. POST và PATCH không idempotent.

POST retry được an toàn khi có idempotency key mà server tôn trọng, hoặc khi lỗi là connection refused (request chắc chắn chưa tới server). Xem Phần 8.2.

Điểm cộng: nói rằng idempotency của method là hợp đồng ngữ nghĩa; một PUT thiết kế kiểu "cộng thêm delta" vẫn không idempotent.

</details>

**Q4. Idempotency key do ai sinh, sinh khi nào?**
<details><summary>Đáp án</summary>

Client sinh, thường là UUID v4, **một lần cho mỗi ý định nghiệp vụ** (ví dụ khi người dùng bắt đầu thanh toán), và gửi lại cùng key ở mọi lần retry của ý định đó. Server không tự sinh được vì server không biết hai request giống nhau có phải cùng một ý định không.

Sinh key mới ở mỗi lần retry thì cơ chế vô nghĩa. Xem Phần 2.2.

Điểm cộng: nhắc AWS SDK tự sinh `ClientToken` và dùng lại khi retry, một ví dụ sinh key ở tầng thấp nhất.

</details>

### Trung cấp

**Q5. Server nên trả gì khi nhận request trùng key?**
<details><summary>Đáp án</summary>

Tùy trạng thái: lần đầu đang xử lý thì 409 kèm `Retry-After`; đã xong và payload khớp thì trả lại đúng response đã lưu (cùng status, cùng body); payload khác thì 422. Đây cũng là các mã IETF draft "The Idempotency-Key HTTP Header Field" đề xuất, cùng với 400 khi thiếu key.

Không trả lỗi "duplicate" cho request đã xong, vì client retry chính là để lấy kết quả. Xem Phần 2.3 và 3.2.

Điểm cộng: nhắc header `Idempotent-Replayed` của Stripe và lập luận "semantically equivalent response" của Amazon.

</details>

**Q6. Làm sao xử lý hai request cùng key đến cùng lúc ở hai instance?**
<details><summary>Đáp án</summary>

Dùng thao tác "kiểm tra và giữ chỗ" nguyên tử do storage đảm bảo: `INSERT ... ON CONFLICT DO NOTHING` trên khóa chính (scope, key), hoặc Redis `SET key value NX PX ttl`. Chỉ một request chèn được, request còn lại thấy bản ghi PROCESSING và nhận 409.

Không dùng check-then-act (SELECT rồi INSERT) và không dùng lock trong JVM. Câu INSERT giữ chỗ nên là transaction ngắn auto-commit, không nằm trong transaction dài của nghiệp vụ, để request kia không bị chặn lâu. Xem Phần 4.6.

Điểm cộng: nói về lease cho bản ghi PROCESSING và rủi ro chạy lại nghiệp vụ khi chiếm lại key.

</details>

**Q7. Khi downstream lỗi, có nên giữ key ở trạng thái đã xử lý không?**
<details><summary>Đáp án</summary>

Tùy loại lỗi. Lỗi xảy ra khi chắc chắn chưa có side effect (validation, 503 trả ngay, connection refused) thì nhả key để client retry được. Lỗi nghiệp vụ là kết quả cuối (số dư không đủ) thì đóng băng. Timeout thì không nhả, cũng không ghi thất bại, mà ghi UNKNOWN và đối soát.

Stripe API v1 chỉ lưu kết quả khi endpoint đã bắt đầu thực thi; lỗi validation hoặc xung đột đồng thời thì không lưu, client retry được. Xem Phần 3.1.

Điểm cộng: chỉ ra bug "SET NX rồi không bao giờ xóa" biến lỗi tạm thời thành lỗi vĩnh viễn.

</details>

**Q8. Exponential backoff với jitter là gì, vì sao cần jitter?**
<details><summary>Đáp án</summary>

Exponential backoff tăng thời gian chờ theo cấp số nhân, có giới hạn trên. Jitter thêm ngẫu nhiên để các client không retry cùng lúc. Full jitter: `sleep = random(0, min(cap, base * 2^attempt))`.

Không có jitter, hàng nghìn client lỗi cùng lúc sẽ retry cùng lúc theo từng đợt, đè lên server đang yếu. Bài "Exponential Backoff And Jitter" trên AWS Architecture Blog cho thấy full jitter và decorrelated jitter tốt nhất. Xem Phần 8.4.

Điểm cộng: nói thêm jitter cho cả job định kỳ, và tổng thời gian retry phải nằm trong deadline.

</details>

**Q9. `@Retry` của Resilience4j không chạy, có thể vì sao?**
<details><summary>Đáp án</summary>

Thường gặp nhất: gọi nội bộ trong cùng class (self-invocation), lời gọi không qua proxy AOP. Tiếp theo: thiếu AOP trên classpath, tên instance không khớp cấu hình, exception ném ra không nằm trong `retry-exceptions` (ví dụ khai báo `ConnectException` nhưng thực tế nhận `ResourceAccessException` bọc nó), method không public hoặc bean không do Spring quản lý.

Cách sửa: tách sang bean khác hoặc dùng API lập trình của Resilience4j. Xem Phần 10.2 và 10.3.

Điểm cộng: liên hệ cùng bản chất với `@Transactional` không chạy khi self-invocation.

</details>

### Senior

**Q10. Thiết kế API thanh toán sao cho client retry an toàn tuyệt đối, kể cả khi server chết giữa chừng.**
<details><summary>Đáp án</summary>

Ba lớp. Lớp cổng: bắt buộc `Idempotency-Key`, lưu (scope, key, request hash, trạng thái, response) trong DB, giữ chỗ bằng INSERT nguyên tử, 409 khi đang xử lý, phát lại response khi đã xong, 422 khi payload khác, TTL ít nhất 24 giờ. Lớp nghiệp vụ: bảng payment có unique constraint trên (merchant, idempotency key), record idempotency cập nhật cùng transaction với payment. Lớp downstream: gửi sang ngân hàng mã tham chiếu tất định suy ra từ key để ngân hàng chống trùng.

Server chết giữa chừng: bản ghi kẹt PROCESSING có lease; hết lease thì retry chiếm lại và chạy lại, an toàn nhờ hai lớp dưới. Timeout khi gọi ngân hàng thì ghi UNKNOWN, trả 202, job đối soát hỏi lại bằng mã tham chiếu; cuối ngày đối soát file. Xem Phần 2 đến Phần 6.

Điểm cộng: nhắc atomic phase và recovery point theo bài viết của Brandur Leach, và phát lại trạng thái hiện tại của tài nguyên thay vì body cũ (như EC2).

</details>

**Q11. Gọi API chi hộ của ngân hàng đối tác bị timeout. Đối tác không cam kết chống trùng. Bạn làm gì?**
<details><summary>Đáp án</summary>

Không retry ngay, không ghi FAILED. Trước khi gọi đã ghi SENDING kèm mã tham chiếu tất định và commit. Timeout thì chuyển UNKNOWN, báo người dùng "đang xác nhận". Job đối soát hỏi lại đối tác bằng mã tham chiếu: có thì cập nhật theo kết quả thật; không có thì chờ qua cửa sổ an toàn rồi mới kết luận chưa gửi và gửi lại (với cùng mã) hoặc hoàn tiền; quá số lần thì chuyển cho người xử lý. Cuối ngày đối soát theo lô để bắt các ca lệch còn sót.

Đồng thời đề nghị đối tác bổ sung idempotency theo mã tham chiếu; đó là giải pháp gốc. Xem Phần 6.

Điểm cộng: chỉ ra "không tìm thấy" chưa chắc là "chưa gửi", vì request có thể vẫn đang trên đường hoặc trong hàng đợi của đối tác.

</details>

**Q12. Sau một sự cố database, toàn bộ hệ thống sập 40 phút dù DB chỉ chậm 2 phút. Bạn nghi điều gì và sửa thế nào?**
<details><summary>Đáp án</summary>

Nghi retry storm. Kiểm tra số tầng retry: gateway, các service, HTTP client, service mesh, SDK, app di động. Nếu 3 tầng mỗi tầng 3 lần thử thì DB nhận gấp 27 lần tải khi nó đang yếu, càng chậm càng nhiều retry, không hồi phục được. Không có jitter thì retry còn dồn thành đợt.

Sửa: chỉ retry ở một tầng (gần dependency nhất), tầng dưới báo "đã retry hết, đừng retry nữa", thêm retry budget kiểu token bucket (retry dưới khoảng 10% request), backoff có jitter, circuit breaker để fail fast, timeout theo deadline. Xem Phần 9.

Điểm cộng: dẫn con số 243 lần của Amazon Builders' Library và kinh nghiệm retry budget trong gRPC, Envoy, Google SRE book.

</details>

**Q13. Consumer Kafka đã có bảng processed-message nhưng vẫn hoàn tiền hai lần. Các khả năng?**
<details><summary>Đáp án</summary>

Một: producer publish lại với eventId mới (sinh UUID lúc gửi), nên dedupe theo id không bắt được; sửa bằng eventId sinh cùng dòng outbox hoặc suy ra từ nghiệp vụ, và dedupe thêm theo business key. Hai: lời gọi API hoàn tiền nằm ngoài DB, crash sau khi gọi mà trước khi commit thì bản ghi processed bị rollback, lần giao lại gọi API lần nữa; sửa bằng truyền eventId làm idempotency key cho cổng thanh toán. Ba: bảng processed bị dọn quá sớm rồi có replay DLT hoặc reset offset. Bốn: check-then-act thay vì chèn trước trong cùng transaction.

Xem Phần 7.

Điểm cộng: nêu version check cho event mang trạng thái và ledger có khóa duy nhất cho event dạng delta.

</details>

**Q14. Có nên để API Gateway hoặc service mesh tự retry mọi request không?**
<details><summary>Đáp án</summary>

Không nên mặc định. Gateway và mesh không biết ngữ nghĩa nghiệp vụ: retry POST không có idempotency key sau timeout có thể tạo trùng. Chúng còn thêm một tầng retry vào phép nhân amplification.

Hợp lý là chỉ cho mesh retry các lỗi chắc chắn chưa tới upstream (connect failure, refused stream) hoặc method idempotent, có retry budget, và thống nhất toàn hệ thống tầng nào chịu trách nhiệm retry. Xem Phần 9.1 và 9.3.

Điểm cộng: nhắc kiểm tra retry mặc định ẩn của HTTP client và SDK.

</details>

---

## Bẫy thường gặp & câu hỏi follow-up

**1. "Tôi dùng Redis `SET NX` để chống trùng là xong."**
- (a) Sai: "SET NX key 24 giờ, có rồi thì báo duplicate."
- (b) Vì sao sai: downstream lỗi tạm thời thì key vẫn bị khóa, client không retry được; request trùng nhận "duplicate" chứ không nhận kết quả; Redis failover có thể mất key; không lưu hash nên không phát hiện dùng lại key cho request khác.
- (c) Đúng: lưu trạng thái + hash + response, lease ngắn cho PROCESSING, nhả key khi chưa có side effect, phát lại response, và có unique constraint ở DB nghiệp vụ làm lớp cuối.

**2. "Request trùng thì trả 409 Duplicate."**
- (a) Sai: trả lỗi cho mọi request trùng.
- (b) Vì sao sai: client retry vì không biết kết quả; trả lỗi thì client vẫn không biết. 409 chỉ đúng khi lần đầu còn đang chạy.
- (c) Đúng: đã COMPLETED thì phát lại response cũ; đang PROCESSING mới 409 kèm `Retry-After`.

**3. "Timeout thì đánh dấu FAILED và hoàn tiền."**
- (a) Sai: coi timeout là thất bại.
- (b) Vì sao sai: downstream có thể đã thực hiện xong; hoàn tiền nữa thì mất tiền hai đầu.
- (c) Đúng: UNKNOWN, hỏi lại bằng mã tham chiếu tất định, đối soát; chỉ kết luận khi có thông tin.

**4. "Cứ thêm `@Retry` cho chắc."**
- (a) Sai: đặt `@Retry` lên mọi lời gọi ra ngoài, retry mọi exception.
- (b) Vì sao sai: retry lỗi 4xx và lỗi nghiệp vụ là vô ích; retry POST không idempotent tạo trùng; mỗi tầng một retry gây amplification.
- (c) Đúng: danh sách trắng lỗi tạm thời, chỉ retry thao tác idempotent, chỉ retry ở một tầng, có backoff + jitter và retry budget.

**5. "`max-attempts: 3` là retry 3 lần."**
- (a) Sai: nghĩ tổng cộng có 4 lần gọi.
- (b) Vì sao sai: trong Resilience4j `max-attempts` tính cả lần đầu.
- (c) Đúng: `max-attempts: 3` = 1 lần gọi + 2 lần retry. Tính amplification theo tổng số lần thử.

**6. "Đã có idempotency key ở API Gateway nên các service bên trong không cần."**
- (a) Sai: chống trùng chỉ ở cổng.
- (b) Vì sao sai: retry nội bộ giữa service, consumer nhận message trùng, job chạy lại đều sinh trùng ở giữa hệ thống; cổng không thấy những lần đó.
- (c) Đúng: idempotency end-to-end với deterministic ID, unique constraint, upsert ở mỗi tầng (Phần 5).

**7. Follow-up: "Nếu idempotency key hết hạn rồi client mới retry thì sao?"**
- (a) Sai: "Không sao, vẫn chống trùng."
- (b) Vì sao sai: key hết hạn thì request được xử lý như mới, trừ khi có lớp chống trùng khác.
- (c) Đúng: chọn TTL dài hơn cửa sổ retry tối đa của client; giữ unique constraint trên key trong bảng nghiệp vụ (tồn tại lâu dài) để chặn tiếp; công bố TTL trong tài liệu API như IETF draft khuyến nghị.

**8. Follow-up: "Body hash khác nhau chỉ vì thứ tự field JSON thì sao?"**
- (a) Sai: "Hash raw bytes là đủ, không bao giờ có vấn đề."
- (b) Vì sao sai: nếu client serialize lại object khi retry bằng thư viện không giữ thứ tự, hash khác và nhận 422 oan.
- (c) Đúng: hoặc yêu cầu client gửi lại y nguyên byte (thường đúng nếu retry cùng request đã build), hoặc canonicalize JSON trước khi hash, hoặc hash trên các trường nghiệp vụ đã parse.

**9. Follow-up: "Retry đặt trong method `@Transactional` được không?"**
- (a) Sai: "Được, retry bên trong transaction cho gọn."
- (b) Vì sao sai: các lần thử dùng chung một transaction đã có thể bị đánh dấu rollback-only hoặc chứa thay đổi dở dang.
- (c) Đúng: retry bọc ngoài transaction, mỗi lần thử là transaction mới; và không gọi HTTP ra ngoài trong transaction.

---

## Bài tập thực hành

1. **Tái hiện double charge**: viết một service Spring Boot giả lập "bank" với độ trễ ngẫu nhiên 0–5 giây, và một `payment-service` gọi sang với timeout 3 giây. Viết client retry khi timeout. Đếm số lần "bank" trừ tiền sau 100 thanh toán. Sau đó thêm idempotency filter như Phần 4 và mã tham chiếu tất định như Phần 5, đếm lại.
2. **Race test**: dùng `ExecutorService` bắn 20 request cùng một `Idempotency-Key` đồng thời vào filter (PostgreSQL qua Testcontainers). Kiểm chứng: đúng 1 request chạy nghiệp vụ, các request khác nhận 409 hoặc response phát lại. Thay `INSERT ... ON CONFLICT` bằng check-then-act và quan sát lỗi.
3. **Crash giữa chừng**: trong controller, sau khi gọi "bank" thành công thì `System.exit(1)` với xác suất 30%. Khởi động lại, để client retry sau khi hết lease. Kiểm chứng rằng nhờ mã tham chiếu tất định, "bank" không trừ tiền lần hai.
4. **UNKNOWN và đối soát**: cài máy trạng thái ở Phần 6, giả lập đối tác timeout 20% số lần (nhưng vẫn xử lý thành công), chạy job đối soát và kiểm chứng mọi giao dịch cuối cùng về đúng trạng thái. Viết thêm đối soát cuối ngày so sánh bảng của mình với một "file" của đối tác.
5. **Jitter simulation**: mô phỏng 1.000 client cùng lỗi tại một thời điểm, retry tối đa 5 lần với (a) chờ cố định, (b) exponential không jitter, (c) full jitter. Vẽ histogram số request theo từng khoảng 50ms và so sánh đỉnh tải.
6. **Retry amplification**: dựng 3 service gọi nối tiếp, mỗi service có Resilience4j `max-attempts: 3`. Cho service cuối luôn lỗi 503, đếm số lần nó bị gọi cho một request. Sau đó chỉ giữ retry ở một tầng, thêm retry budget, đếm lại.
7. **Self-invocation**: viết lại ví dụ Phần 10.1, xác nhận retry không chạy, rồi sửa bằng hai cách (tách bean, dùng `Retry.decorateSupplier`).

---

## Tài liệu tham khảo

- Stripe API Reference — Idempotent requests: https://docs.stripe.com/api/idempotent_requests
- Stripe Blog — Designing robust and predictable APIs with idempotency (Brandur Leach): https://stripe.com/blog/idempotency
- Brandur Leach — Implementing Stripe-like Idempotency Keys in Postgres: https://brandur.org/idempotency-keys
- IETF HTTPAPI WG — The Idempotency-Key HTTP Header Field (Internet-Draft): https://datatracker.ietf.org/doc/draft-ietf-httpapi-idempotency-key-header/
- Amazon Builders' Library — Making retries safe with idempotent APIs: https://aws.amazon.com/builders-library/making-retries-safe-with-idempotent-APIs/
- Amazon Builders' Library — Timeouts, retries, and backoff with jitter: https://aws.amazon.com/builders-library/timeouts-retries-and-backoff-with-jitter/
- AWS Architecture Blog — Exponential Backoff And Jitter (Marc Brooker): https://aws.amazon.com/blogs/architecture/exponential-backoff-and-jitter/
- Amazon EC2 — Ensuring idempotency in Amazon EC2 API requests: https://docs.aws.amazon.com/ec2/latest/devguide/ec2-api-idempotency.html
- Adyen Docs — API idempotency: https://docs.adyen.com/development-resources/api-idempotency/
- PayPal Developer — API requests (`PayPal-Request-Id`): https://developer.paypal.com/api/rest/requests/
- RFC 9110 — HTTP Semantics, mục 9.2 (Safe và Idempotent Methods): https://www.rfc-editor.org/rfc/rfc9110
- Google SRE Book — Handling Overload và Addressing Cascading Failures: https://sre.google/sre-book/handling-overload/ và https://sre.google/sre-book/addressing-cascading-failures/
- gRPC — Retry design (gRFC A6) và retry guide: https://github.com/grpc/proposal/blob/master/A6-client-retries.md , https://grpc.io/docs/guides/retry/
- Resilience4j Documentation — Retry, Getting started with Spring Boot 3: https://resilience4j.readme.io/docs/retry , https://resilience4j.readme.io/docs/getting-started-3
- FIX Trading Community — FIX Protocol specification (`ClOrdID`, `PossResend`, `OrdRejReason`): https://www.fixtrading.org/standards/
- Polly (.NET) — Retry strategy: https://www.pollydocs.org/strategies/retry.html
- Bài liên quan trong repo: [`../09-microservices/02-messaging-distributed-transaction.md`](../09-microservices/02-messaging-distributed-transaction.md) (Phần 6: Idempotent consumer, Phần 9: Outbox), [`../04-spring-core/02-aop-proxy-transaction.md`](../04-spring-core/02-aop-proxy-transaction.md) (Phần 4: Self-invocation)
