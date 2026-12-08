# 15.5. Xử lý đồng thời trong hệ phân tán: partitioning, single-writer, lease và fencing

> Mức độ ưu tiên: ⭐⭐⭐ (rất hay hỏi ở vòng system design cho Senior) — Thời gian ôn đề xuất: 7–8 giờ

## Mục lục

- [Checklist kiến thức cần nắm](#checklist-kiến-thức-cần-nắm)
- [Phần 1: Nhiều instance cùng sửa một bản ghi — năm cách xử lý](#phần-1-nhiều-instance-cùng-sửa-một-bản-ghi--năm-cách-xử-lý)
- [Phần 2: Partition affinity — gán mỗi key cho đúng một instance](#phần-2-partition-affinity--gán-mỗi-key-cho-đúng-một-instance)
- [Phần 3: Single-writer principle — một luồng duy nhất ghi state của một key](#phần-3-single-writer-principle--một-luồng-duy-nhất-ghi-state-của-một-key)
- [Phần 4: Chiếm slot bằng lease (heartbeat + TTL) và split-brain](#phần-4-chiếm-slot-bằng-lease-heartbeat--ttl-và-split-brain)
- [Phần 5: Fencing token và leader election đúng cách](#phần-5-fencing-token-và-leader-election-đúng-cách)
- [Phần 6: Sinh ID trong hệ phân tán](#phần-6-sinh-id-trong-hệ-phân-tán)
- [Phần 7: Giữ thứ tự sự kiện, xử lý sự kiện trùng và đến muộn](#phần-7-giữ-thứ-tự-sự-kiện-xử-lý-sự-kiện-trùng-và-đến-muộn)
- [Phần 8: Case study từ các hệ thống thật](#phần-8-case-study-từ-các-hệ-thống-thật)
- [Góc nhìn từ .NET](#góc-nhìn-từ-net)
- [Câu hỏi phỏng vấn thường gặp](#câu-hỏi-phỏng-vấn-thường-gặp)
- [Bẫy thường gặp & câu hỏi follow-up](#bẫy-thường-gặp--câu-hỏi-follow-up)
- [Bài tập thực hành](#bài-tập-thực-hành)
- [Tài liệu tham khảo](#tài-liệu-tham-khảo)

## Checklist kiến thức cần nắm

Sau khi học xong file này, bạn nên tự kiểm tra xem mình đã làm được những việc sau chưa:

- [ ] Mô tả được bằng timeline hiện tượng lost update và oversell khi nhiều instance cùng sửa một số dư hoặc tồn kho.
- [ ] So sánh được năm cách xử lý: pessimistic lock, optimistic lock (`@Version`), atomic conditional update, distributed lock, partitioning; và chọn đúng cách cho từng tình huống (ví điện tử, flash sale, sổ lệnh chứng khoán).
- [ ] Giải thích được partition affinity (sticky routing) và lợi ích "giữ state nóng trong RAM, không cần lock".
- [ ] Biết vì sao `Math.abs(key.hashCode()) % n` có thể ra số âm, và vì sao phải dùng `Math.floorMod`; biết `hashCode()` nào ổn định giữa các JVM và cái nào không.
- [ ] Giải thích được vấn đề của hash modulo khi số instance thay đổi, và cách consistent hashing (ring + virtual node), rendezvous hashing giảm lượng key bị di chuyển.
- [ ] Thiết kế được bảng gán key→instance tường minh lưu ở Redis/DB bằng `SETNX` kèm cache RAM, và biết xử lý khi instance chết.
- [ ] Phát biểu được single-writer principle (LMAX, actor model) và cài đặt được bộ "keyed executor" N worker trong Java, gán key atomic bằng `computeIfAbsent`.
- [ ] Nêu đúng các giới hạn của single-writer: head-of-line blocking, luồng "đi tắt" không qua worker, gán key không atomic.
- [ ] Cài đặt được cơ chế chiếm slot "worker-N" bằng `SET NX PX` + gia hạn định kỳ, và giải thích vì sao GC pause / network partition dẫn tới split-brain.
- [ ] Giải thích được fencing token (Kleppmann), cách cài bằng DB (`WHERE last_token <= ?`), và nhận ra producer epoch của Kafka là một dạng fencing.
- [ ] So sánh được leader election bằng etcd / ZooKeeper / Kubernetes Lease với tự chế bằng Redis; tóm tắt đúng cuộc tranh luận Redlock giữa Kleppmann và antirez.
- [ ] So sánh được UUIDv4, UUIDv7/ULID, Snowflake, ID nhúng ngày + instance, DB sequence với pooled optimizer; tự viết được Snowflake generator xử lý đồng hồ đi lùi.
- [ ] Biết cách dùng sequence number theo aggregate và giá trị tích lũy đơn điệu (ví dụ khối lượng khớp lũy kế) để bỏ qua sự kiện cũ, trùng hoặc đến muộn.
- [ ] Kể được ít nhất 4 case study thật: LMAX, Twitter Snowflake, Instagram IDs, Kubernetes leader election, Google Chubby, Orleans, Dynamo.

---

## Phần 1: Nhiều instance cùng sửa một bản ghi — năm cách xử lý

> File này giả định bạn đã nắm `@Version` và `SELECT ... FOR UPDATE` ở mức cơ bản (xem [07-data-access/01-jpa-hibernate.md, Phần 10](../07-data-access/01-jpa-hibernate.md#phần-10-optimistic-vs-pessimistic-locking)) và Redis lock / Redisson / ShedLock (xem [09-microservices/02-messaging-distributed-transaction.md, Phần 11](../09-microservices/02-messaging-distributed-transaction.md#phần-11-distributed-lock--redisredisson-shedlock)). Ở đây ta nhìn chúng từ góc độ **hệ phân tán nhiều instance** và so sánh với hướng thứ năm: partitioning.

### 1.1. Bài toán: ví điện tử chạy 4 instance

Một ví điện tử có service `wallet-service` chạy 4 instance sau load balancer. Tài khoản của chị Lan có số dư **1.000.000đ**. Trong cùng một giây, hai yêu cầu đến:
- Thanh toán QR 700.000đ (vào instance 1).
- Chuyển khoản 500.000đ (vào instance 3).

Code "bình thường" mà ai mới viết cũng sẽ viết:

```java
@Transactional
public void debit(long accountId, long amount) {
    Account acc = accountRepository.findById(accountId).orElseThrow();   // (1) đọc
    if (acc.getBalance() < amount) {                                     // (2) kiểm tra
        throw new InsufficientBalanceException();
    }
    acc.setBalance(acc.getBalance() - amount);                           // (3) ghi
}
```

Timeline khi hai instance chạy song song:

```
Thời gian   Instance 1 (QR 700k)                Instance 3 (CK 500k)
   t1       đọc balance = 1.000.000
   t2                                           đọc balance = 1.000.000
   t3       1.000.000 >= 700.000 → OK
   t4                                           1.000.000 >= 500.000 → OK
   t5       ghi balance = 300.000, commit
   t6                                           ghi balance = 500.000, commit   ← ghi đè!
Kết quả: ví đã chi ra 1.200.000đ từ số dư 1.000.000đ, mà số dư vẫn còn ghi 500.000đ.
Lẽ ra một trong hai giao dịch phải bị từ chối; hệ thống vừa "in ra" 700.000đ không có thật.
```

Đây là hai lỗi chồng lên nhau:
- **Lost update** (mất cập nhật): lần ghi ở t6 đè lên lần ghi ở t5 mà không ai biết.
- **Check-then-act race** (kiểm tra rồi hành động không nguyên tử): cả hai đều "kiểm tra đủ tiền" dựa trên một giá trị đã cũ. Với tồn kho, lỗi này có tên **oversell** (bán vượt số hàng đang có): flash sale 100 chiếc điện thoại nhưng bán ra 130 đơn.

Mấu chốt: `synchronized` hay `ReentrantLock` của Java **không cứu được**, vì chúng chỉ có tác dụng trong **một JVM**. Instance 1 và instance 3 là hai process trên hai máy, không chia sẻ bộ nhớ. Đây là điểm người chuyển từ app một instance sang microservices hay quên nhất.

> 💡 **Liên hệ .NET**: y hệt chuyện `lock (obj) { ... }` trong C#. Nó chỉ khóa trong một process. Scale ASP.NET Core lên 4 pod thì `lock` vô dụng cho dữ liệu dùng chung.

Có năm hướng giải quyết. Ta đi lần lượt, mỗi hướng kèm cơ chế và cái giá phải trả.

### 1.2. Cách 1: Pessimistic lock ở DB (`SELECT ... FOR UPDATE`)

Ý tưởng: "khóa trước, làm sau". Khi đọc dòng tài khoản, ta yêu cầu DB khóa dòng đó lại; transaction khác muốn đọc-để-sửa cùng dòng phải **xếp hàng chờ**.

```java
public interface AccountRepository extends JpaRepository<Account, Long> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)            // sinh: SELECT ... FOR UPDATE
    @Query("select a from Account a where a.id = :id")
    Optional<Account> findForUpdate(@Param("id") long id);
}
```

Timeline mới: ở t2 instance 3 bị chặn lại cho tới khi instance 1 commit ở t5. Khi được chạy tiếp, nó đọc số dư mới là 300.000đ, thấy không đủ 500.000đ và từ chối. Đúng.

Vì sao nó đúng **dù có nhiều instance**? Vì khóa nằm ở **DB**, là nơi duy nhất mà mọi instance cùng đi qua. DB đóng vai "trọng tài chung".

Cái giá:
- Mỗi giao dịch giữ một connection và một row lock suốt thời gian transaction. Với tài khoản "nóng" (ví của một merchant lớn nhận hàng nghìn thanh toán mỗi giây), mọi giao dịch xếp hàng nối đuôi nhau trên **một dòng**, throughput bị giới hạn bởi thời gian của một transaction.
- Nguy cơ **deadlock** khi chuyển tiền A→B và B→A cùng lúc (khóa theo thứ tự ngược nhau). Cách phòng: luôn khóa theo thứ tự id tăng dần.

### 1.3. Cách 2: Optimistic locking (`@Version`) + retry

Ý tưởng: "cứ làm, lúc ghi thì kiểm tra xem có ai chen ngang không". Thêm cột `version`; câu UPDATE có thêm `WHERE version = ?`. Nếu 0 dòng bị ảnh hưởng nghĩa là có người sửa trước, Hibernate ném `OptimisticLockException` (Spring dịch thành `ObjectOptimisticLockingFailureException`), và ta **retry toàn bộ transaction**:

```java
@Service
public class WalletFacade {
    private final WalletTxService tx;   // bean KHÁC, để @Retryable bọc ngoài @Transactional (tránh self-invocation)

    public WalletFacade(WalletTxService tx) { this.tx = tx; }

    @Retryable(retryFor = ObjectOptimisticLockingFailureException.class,
               maxAttempts = 5,
               backoff = @Backoff(delay = 20, multiplier = 2, random = true)) // jitter để các instance không retry cùng nhịp
    public void debit(long accountId, long amount) {
        tx.debit(accountId, amount);    // mỗi lần retry là một transaction mới, đọc lại version mới
    }
}
```

Cái giá: khi xung đột **hiếm** (mỗi người dùng tự sửa hồ sơ của mình) thì gần như miễn phí. Khi xung đột **dày** (100 request/giây vào cùng một ví merchant), phần lớn request thất bại rồi retry, retry lại thất bại, tạo ra "bão retry" tốn CPU và DB hơn cả pessimistic lock.

> 💡 **Liên hệ .NET**: đây chính là concurrency token của EF Core: `[Timestamp] public byte[] RowVersion` (SQL Server `rowversion`) hoặc `[ConcurrencyCheck]`, và exception `DbUpdateConcurrencyException`.

### 1.4. Cách 3: Atomic conditional update — gộp "kiểm tra" và "ghi" vào một câu SQL

Đây thường là lựa chọn tốt nhất cho số dư và tồn kho. Thay vì đọc lên Java, kiểm tra, rồi ghi xuống (ba bước, có khe hở giữa chúng), ta bảo DB làm cả ba trong **một câu lệnh**:

```sql
UPDATE account
SET    balance = balance - :amount
WHERE  id = :id AND balance >= :amount
```

DB đảm bảo một câu UPDATE trên một dòng là nguyên tử: nó khóa dòng, đánh giá điều kiện `balance >= :amount` trên **giá trị hiện tại** (không phải giá trị bạn đọc từ trước), rồi ghi. Kết quả trả về "số dòng bị ảnh hưởng": 1 là trừ thành công, 0 là không đủ tiền (hoặc không có tài khoản).

```java
public interface AccountRepository extends JpaRepository<Account, Long> {

    @Modifying(clearAutomatically = true)   // xóa persistence context vì entity trong RAM đã cũ
    @Query("""
           update Account a set a.balance = a.balance - :amount
           where a.id = :id and a.balance >= :amount
           """)
    int tryDebit(@Param("id") long id, @Param("amount") long amount);
}

@Service
public class WalletService {
    private final AccountRepository repo;
    public WalletService(AccountRepository repo) { this.repo = repo; }

    @Transactional
    public void debit(long accountId, long amount) {
        int updated = repo.tryDebit(accountId, amount);
        if (updated == 0) {
            throw new InsufficientBalanceException(accountId);
        }
        // ghi ledger entry trong CÙNG transaction để có lịch sử đối soát
    }
}
```

Áp vào timeline 1.1: instance 1 chạy UPDATE trước, số dư còn 300.000đ. Instance 3 chạy UPDATE sau (bị DB cho chờ vài micro giây vì dòng đang khóa), điều kiện `300.000 >= 500.000` sai, 0 dòng bị ảnh hưởng, báo không đủ tiền. Không cần retry, không cần lock ở tầng ứng dụng, thời gian giữ lock ngắn nhất có thể.

Giới hạn: chỉ dùng được khi quy tắc nghiệp vụ **diễn đạt được bằng một điều kiện SQL trên một dòng**. "Không cho số dư âm" thì được. "Tổng hạn mức chi tiêu trong ngày của mọi thẻ thuộc khách hàng không vượt 50 triệu, trừ khi là giao dịch nội bộ" thì khó nhét vào một câu UPDATE. Và nó vẫn dồn mọi giao dịch của một ví nóng vào một dòng DB, chỉ là mỗi lần giữ khóa rất ngắn.

### 1.5. Cách 4: Distributed lock (Redis/Redisson, ZooKeeper, etcd)

Khi tài nguyên cần bảo vệ **không nằm trong một DB** (ví dụ gọi API của ngân hàng đối tác, hoặc dữ liệu rải ở hai hệ thống), ta cần một khóa mà mọi instance cùng tôn trọng: distributed lock. Phần cơ bản (`SET NX PX`, Lua unlock, Redisson watchdog) đã có ở [09-microservices/02, Phần 11](../09-microservices/02-messaging-distributed-transaction.md#phần-11-distributed-lock--redisredisson-shedlock).

Điều quan trọng cần nhớ ở level Senior: distributed lock dựa trên **thời hạn** (TTL/lease). Khi process giữ khóa bị dừng lâu hơn thời hạn, khóa tự nhả và hai process cùng tưởng mình giữ khóa. Vì vậy distributed lock "trơn" chỉ an toàn cho mục đích **hiệu quả** (tránh làm trùng việc), còn cho mục đích **đúng đắn** phải kèm **fencing token** (Phần 5).

### 1.6. Cách 5: Partitioning — sắp xếp để không bao giờ có tranh chấp

Bốn cách trên đều chấp nhận rằng "nhiều instance sẽ cùng sửa một tài khoản" rồi tìm cách **điều phối** chúng. Cách thứ năm đặt câu hỏi ngược lại: *tại sao lại để hai instance cùng xử lý một tài khoản?*

Nếu ta quy định "mọi yêu cầu của tài khoản X luôn đi vào instance 2", thì instance 2 là nơi **duy nhất** sửa tài khoản X. Bên trong instance 2, nếu tiếp tục quy định "mọi yêu cầu của X do một thread duy nhất xử lý", thì không còn race nào cả: không cần lock, không cần retry, và state của X có thể nằm sẵn trong RAM (không phải đọc DB mỗi lần).

Hình dung đời thường: ngân hàng có 4 quầy giao dịch. Thay vì để khách nào cũng đến quầy nào cũng được (rồi bốn giao dịch viên phải gọi điện cho nhau xem "tài khoản này có ai đang sửa không"), ngân hàng quy định khách có số tài khoản tận cùng 0–2 vào quầy 1, 3–5 vào quầy 2... Mỗi quầy chỉ phục vụ "khách của mình", không cần phối hợp.

Đây là ý tưởng của Kafka partition key, của LMAX, của actor model (Akka, Orleans). Phần 2 và 3 đi sâu vào nó. Cái giá: phải giải quyết bài toán **định tuyến** (làm sao request của X đến đúng instance), **failover** (instance 2 chết thì ai lo cho X) và **hot key** (một tài khoản quá nóng không chia nhỏ được nữa).

### 1.7. Tóm tắt: khi nào dùng cái nào

| Tình huống | Lựa chọn hợp lý | Lý do |
|---|---|---|
| Người dùng sửa hồ sơ, xung đột hiếm, thao tác qua nhiều request (form) | Optimistic `@Version` | Không khóa, phát hiện ghi đè qua ETag/version |
| Trừ số dư, trừ tồn kho, quy tắc gói gọn trong một dòng | Atomic conditional update | Đúng, nhanh, không retry |
| Logic phức tạp, đọc nhiều dòng rồi mới quyết định, xung đột vừa phải | Pessimistic `FOR UPDATE` (khóa theo thứ tự cố định) | Dễ suy luận, DB làm trọng tài |
| Tài nguyên ngoài DB, cần "chỉ một nơi làm" | Distributed lock (+ fencing nếu cần đúng đắn) | Không có trọng tài chung nào khác |
| Throughput rất cao trên cùng tập key, state nóng (sổ lệnh, matching, ví merchant) | Partitioning + single-writer | Loại bỏ tranh chấp từ gốc |

> **Khi phỏng vấn, trả lời gọn như sau:** *"`synchronized` chỉ có tác dụng trong một JVM nên vô dụng khi có nhiều instance; trọng tài phải nằm ở chỗ chung là DB hoặc một hệ phối hợp. Với số dư và tồn kho tôi ưu tiên atomic conditional update `UPDATE ... SET balance = balance - ? WHERE id = ? AND balance >= ?` rồi kiểm tra số dòng bị ảnh hưởng. Xung đột hiếm thì `@Version` + retry ở bean bên ngoài; logic phức tạp thì `SELECT FOR UPDATE` khóa theo thứ tự cố định. Distributed lock tôi chỉ dùng cho tài nguyên ngoài DB và phải có fencing token nếu sai là hỏng dữ liệu. Còn khi throughput rất cao trên key nóng thì tôi partition theo key để mỗi key chỉ có một writer, loại bỏ tranh chấp từ gốc."*

---

## Phần 2: Partition affinity — gán mỗi key cho đúng một instance

### 2.1. Bài toán: sổ lệnh của sàn chứng khoán

Một hệ thống nhận lệnh chứng khoán giữ trong RAM, cho mỗi tài khoản, "sức mua" (buying power) và danh sách lệnh đang chờ. Mỗi lệnh mới phải kiểm tra sức mua, tạm giữ tiền, rồi gửi lên sàn. Lúc 9h15 mở cửa, có 20.000 lệnh/giây.

Nếu mỗi lệnh đều phải `SELECT ... FOR UPDATE` dòng tài khoản ở DB, DB sẽ là nút cổ chai. Nếu để state trong Redis, mỗi lệnh tốn vài round-trip mạng, và vẫn phải lock. Cách nhanh nhất là **state nằm ngay trong RAM của instance xử lý**, nhưng điều đó chỉ đúng khi **mọi lệnh của một tài khoản luôn về cùng một instance**. Nếu lệnh 1 của tài khoản A vào instance 1, lệnh 2 vào instance 2, hai instance có hai bản "sức mua" khác nhau, và hệ thống cho phép tiêu tiền hai lần.

Kỹ thuật "luôn gửi key X về cùng instance" có nhiều tên: **partition affinity**, **sticky routing**, **key-based routing**, **sharding** ở tầng ứng dụng. Các key thường dùng: account id, user id, custody account (tài khoản lưu ký), mã chứng khoán (symbol) cho matching engine.

Câu hỏi còn lại là: **hàm gán** key → instance trông như thế nào? Có bốn cách phổ biến.

### 2.2. Cách 1: Hash modulo — và hai cái bẫy kinh điển

Cách đơn giản nhất: `instance = hash(key) mod N`, với N là số instance.

```java
// SAI: có thể trả về số âm
int idx = Math.abs(accountId.hashCode()) % instanceCount;
```

**Bẫy 1: `Math.abs` có thể âm.** Kiểu `int` của Java có miền giá trị từ `-2^31` đến `2^31 - 1`. Giá trị `Integer.MIN_VALUE = -2^31` **không có số đối dương** trong miền `int`, nên `Math.abs(Integer.MIN_VALUE)` trả về chính `Integer.MIN_VALUE`, một số âm. Khi đó `idx` âm, và `instances.get(idx)` ném `IndexOutOfBoundsException`. Xác suất là 1/2^32 cho mỗi key, tưởng không bao giờ gặp, nhưng với hàng chục triệu key thì sớm muộn sẽ gặp, và lại gặp đúng một key cố định, lần nào cũng lỗi. Ví dụ nổi tiếng: `"polygenelubricants".hashCode() == Integer.MIN_VALUE`.

```java
// ĐÚNG: floorMod luôn trả về giá trị trong [0, n) khi n > 0
int idx = Math.floorMod(stableHash(accountId), instanceCount);
```

`Math.floorMod(a, n)` khác `a % n` ở chỗ: với `a` âm, toán tử `%` của Java trả về số âm (`-7 % 3 == -1`), còn `floorMod` trả về số không âm (`Math.floorMod(-7, 3) == 2`).

**Bẫy 2: `hashCode()` không phải lúc nào cũng ổn định giữa các JVM.** Hàm gán phải cho **cùng kết quả trên mọi instance và qua mọi lần restart**, nếu không gateway tính ra instance 1, còn instance 1 lại nghĩ key đó thuộc instance 3.
- `String.hashCode()` và `Long.hashCode()` được đặc tả cố định trong Javadoc, nên ổn định.
- `Object.hashCode()` mặc định (không override) và **`Enum.hashCode()`** dựa trên identity, khác nhau giữa các JVM. Dùng enum làm key phân vùng là bug.
- `record` tự sinh `hashCode()` từ các thành phần, nhưng thuật toán kết hợp **không được đặc tả**, có thể đổi giữa các phiên bản JDK.

Cách an toàn: tự hash trên **bytes** của key bằng thuật toán cố định (Murmur3, xxHash, CRC32...). Kafka cũng làm vậy: default partitioner dùng murmur2 trên bytes của key.

> 💡 **Liên hệ .NET**: còn nguy hiểm hơn. Trên .NET Core, `string.GetHashCode()` được **randomize theo từng process**, nên hai pod tính ra hai giá trị khác nhau cho cùng một chuỗi. Không bao giờ dùng nó để phân vùng.

**Bẫy 3: giả định instance được đánh số liên tục 0..N-1.** Hash modulo cần biết "tôi là instance số mấy" và "có tổng cộng bao nhiêu instance". Trên Kubernetes, `Deployment` cấp tên pod ngẫu nhiên (`wallet-7d9f-abcde`), không có số thứ tự. `StatefulSet` thì cho tên `wallet-0`, `wallet-1`... ổn định, nên hay được dùng cho kiểu kiến trúc này. Nếu tự gán số, bạn cần một cơ chế "chiếm số" (Phần 4).

**Vấn đề lớn nhất: khi N thay đổi, gần như mọi key đổi chỗ.** Với N = 4, key có hash 10 thuộc instance 2. Thêm một instance, N = 5, key đó sang instance 0. Tính chung, khi chuyển từ N sang N+1, chỉ khoảng 1/(N+1) số key giữ nguyên vị trí; khoảng **80% key phải di chuyển** khi tăng từ 4 lên 5. Với state trong RAM, "di chuyển" nghĩa là instance mới phải nạp lại state của các key đó, và trong lúc chuyển giao phải đảm bảo instance cũ ngừng xử lý chúng. Đó là lý do cần các hàm gán tốt hơn.

Kafka cũng có đúng vấn đề này: tăng số partition của topic thì `murmur2(key) % numPartitions` đổi, các message mới của cùng một key sẽ vào partition khác với message cũ, và thứ tự theo key bị phá vỡ trong giai đoạn chuyển tiếp.

### 2.3. Cách 2: Consistent hashing — vòng tròn và virtual node

**Consistent hashing** (băm nhất quán) giải quyết đúng vấn đề "thêm/bớt instance làm mọi key đổi chỗ".

Cơ chế, từng bước:
1. Tưởng tượng một vòng tròn các giá trị hash từ 0 đến 2^32 - 1 (gọi là **ring**).
2. Hash **tên mỗi instance** để đặt nó lên một điểm trên vòng.
3. Hash **key** để đặt key lên vòng. Key thuộc về instance **đầu tiên gặp được khi đi theo chiều kim đồng hồ** từ vị trí của key.
4. Thêm instance mới: nó chỉ "cướp" các key nằm giữa nó và instance liền trước nó. Mọi key khác giữ nguyên. Trung bình chỉ khoảng 1/(N+1) key phải di chuyển, thay vì 80%.

```
               0
          ●  inst-A
      k1 ·          · k2
   inst-C ●            ● inst-B
          · k3       ·
               ...
k1 → đi theo chiều kim đồng hồ → gặp inst-A
k2 → gặp inst-B ; k3 → gặp inst-C
Thêm inst-D giữa inst-B và inst-C: chỉ các key trong cung (B, D] chuyển từ C sang D.
```

**Virtual node**: chỉ có 3 điểm trên vòng thì các cung rất lệch nhau, một instance có thể ôm 60% key. Giải pháp: mỗi instance được đặt lên vòng **nhiều lần** (ví dụ 100–200 điểm, tên `inst-A#0`, `inst-A#1`...). Các cung nhỏ đi và phân bố đều hơn. Khi một instance chết, key của nó được chia đều cho **nhiều** instance còn lại, thay vì đổ hết sang một instance hàng xóm.

```java
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;

/** Consistent hash ring có virtual node. Bất biến sau khi tạo: muốn đổi thì tạo ring mới rồi swap reference. */
public final class ConsistentHashRing {
    private final NavigableMap<Long, String> ring = new TreeMap<>();

    public ConsistentHashRing(Collection<String> nodes, int virtualNodesPerNode) {
        for (String node : nodes) {
            for (int i = 0; i < virtualNodesPerNode; i++) {
                ring.put(hash(node + "#" + i), node);   // mỗi node xuất hiện nhiều lần trên vòng
            }
        }
    }

    public String nodeFor(String key) {
        if (ring.isEmpty()) throw new IllegalStateException("ring rỗng");
        long h = hash(key);
        Map.Entry<Long, String> e = ring.ceilingEntry(h);  // điểm đầu tiên >= h (đi theo chiều kim đồng hồ)
        return (e != null ? e : ring.firstEntry()).getValue(); // quá điểm cuối thì vòng về đầu
    }

    /** Hash ổn định giữa các JVM: lấy 8 byte đầu của MD5 (không dùng cho bảo mật, chỉ để phân bố đều). */
    private static long hash(String s) {
        try {
            byte[] d = MessageDigest.getInstance("MD5").digest(s.getBytes(StandardCharsets.UTF_8));
            long h = 0;
            for (int i = 0; i < 8; i++) h = (h << 8) | (d[i] & 0xFF);
            return h;
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
```

`TreeMap.ceilingEntry` tìm điểm gần nhất trong O(log n), nên tra cứu rất nhanh. Trong thực tế bạn sẽ dùng Murmur3 của Guava (`Hashing.murmur3_128()`) thay cho MD5 cho nhanh hơn; MD5 ở đây chỉ để ví dụ không cần thư viện.

**Ai đang dùng**: bài báo **Dynamo** của Amazon (SOSP 2007) mô tả việc phân vùng dữ liệu bằng consistent hashing với virtual node; Apache Cassandra dùng token ring (cấu hình `num_tokens` cho vnode); nhiều client Memcached dùng thuật toán Ketama, cũng là consistent hashing.

### 2.4. Cách 3: Rendezvous hashing (HRW) — đơn giản hơn ring

**Rendezvous hashing** (còn gọi **Highest Random Weight**, Thaler và Ravishankar, 1996) đạt cùng mục tiêu với ít code hơn: với mỗi key, tính `score = hash(key, node)` cho **từng** node, chọn node có score cao nhất.

```java
public static String rendezvous(String key, List<String> nodes) {
    String best = null;
    long bestScore = Long.MIN_VALUE;
    for (String node : nodes) {
        long score = murmur64(key + "|" + node);   // hash ổn định của cặp (key, node)
        if (score > bestScore) { bestScore = score; best = node; }
    }
    return best;
}
```

Vì sao nó cũng "ít di chuyển"? Thêm node mới D: key chỉ đổi chủ nếu score của D cao hơn tất cả node cũ, xác suất 1/(N+1). Bớt node B: chỉ các key mà B đang thắng mới phải tìm chủ mới (chính là node có score cao thứ nhì), key khác không bị ảnh hưởng.

Trade-off: tra cứu là O(N) vì phải tính score cho mọi node. Với vài chục instance thì không đáng kể và không cần virtual node. Với hàng nghìn node, ring (O(log n)) hợp hơn.

### 2.5. Cách 4: Bảng gán tường minh lưu ở Redis/DB

Hash nào cũng có nhược điểm chung: **không kiểm soát được** key nào đi đâu. Bạn không thể nói "tài khoản của quỹ đầu tư lớn này nặng quá, cho nó một instance riêng". Bảng gán tường minh giải quyết điều đó: lưu `key → instance` vào Redis hoặc DB.

Cơ chế "ai ghi trước thắng" bằng `SETNX` (SET if Not eXists):
1. Request đầu tiên của tài khoản A đến instance bất kỳ (ví dụ instance 3).
2. Instance 3 tính instance đề xuất (bằng hash hoặc "instance đang ít tải nhất"), rồi gọi `SET assign:A worker-1 NX`. 
3. Nếu thành công, A thuộc về worker-1 từ nay. Nếu thất bại, ai đó đã gán trước, đọc lại giá trị đã có. Hai instance cùng gán một lúc thì Redis đảm bảo chỉ một lệnh `NX` thắng, nên **không bao giờ có hai bản gán khác nhau**.
4. Kết quả được cache trong RAM (vì gán hiếm khi đổi), các lần sau không phải hỏi Redis.

```java
@Component
public class KeyAssignmentRegistry {
    private final StringRedisTemplate redis;
    private final List<String> workers;                       // danh sách worker hiện có, ví dụ worker-0..worker-3
    private final ConcurrentHashMap<String, String> localCache = new ConcurrentHashMap<>();

    public KeyAssignmentRegistry(StringRedisTemplate redis, @Value("${app.workers}") List<String> workers) {
        this.redis = redis;
        this.workers = List.copyOf(workers);
    }

    public String ownerOf(String accountId) {
        // computeIfAbsent: nhiều thread cùng hỏi một key thì chỉ một thread chạy lambda
        return localCache.computeIfAbsent(accountId, this::resolveFromRedis);
    }

    private String resolveFromRedis(String accountId) {
        String redisKey = "assign:" + accountId;
        String proposed = workers.get(Math.floorMod(stableHash(accountId), workers.size()));
        Boolean won = redis.opsForValue().setIfAbsent(redisKey, proposed);   // SET key value NX
        if (Boolean.TRUE.equals(won)) {
            return proposed;
        }
        return redis.opsForValue().get(redisKey);   // người khác đã gán trước: dùng kết quả của họ
    }

    /** Gọi khi admin chuyển key sang worker khác: phải xóa cache ở MỌI instance (ví dụ qua Redis pub/sub). */
    public void evict(String accountId) { localCache.remove(accountId); }

    /** Hash ổn định giữa các JVM. Trong thực tế có thể dùng Guava: Hashing.murmur3_32_fixed().hashString(s, UTF_8).asInt() */
    private static int stableHash(String s) {
        return s.hashCode();   // String.hashCode() được đặc tả cố định trong Javadoc nên dùng được
    }
}
```

(Ở ví dụ trên `String.hashCode()` được phép vì nó ổn định giữa các JVM; điều quan trọng là đã dùng `floorMod`. Thứ thực sự quyết định chủ sở hữu là giá trị đã ghi vào Redis, hash chỉ để đề xuất.)

Vấn đề cần trả lời được khi phỏng vấn:
- **Cache RAM cũ**: admin chuyển A từ worker-1 sang worker-2, nhưng instance 3 vẫn cache "A → worker-1" và tiếp tục gửi nhầm. Cần cơ chế phát tán thay đổi (pub/sub, version của bảng gán) và worker-1 phải **từ chối** request của key không còn thuộc mình (worker tự kiểm tra, không chỉ tin router).
- **Instance chết thì key của nó làm sao?** Có hai trường phái: (a) gán lại các key đó sang instance khác (phải di chuyển state); (b) giữ nguyên bảng gán theo **tên logic** "worker-1", và cho một process mới **kế thừa danh tính** worker-1. Cách (b) là nội dung của Phần 4, rất hay dùng vì không phải viết lại bảng gán.
- **Rebalancing**: khi thêm instance, các key cũ không tự chuyển sang. Phải có job chủ động chuyển một phần key, với quy trình "dừng nhận ở chủ cũ → chuyển state → bật ở chủ mới".

### 2.6. Kafka partition key: cùng một ý tưởng, được làm sẵn

Nếu yêu cầu đi qua Kafka, bạn được partition affinity "miễn phí": producer gửi message với key = accountId, Kafka đảm bảo mọi message cùng key vào **cùng một partition** (khi số partition không đổi), và mỗi partition chỉ được giao cho **một consumer** trong consumer group. Kết quả: mọi sự kiện của tài khoản A được một consumer xử lý tuần tự, đúng thứ tự gửi.

Khi consumer chết, Kafka **rebalance**: partition của nó được giao cho consumer khác, consumer mới đọc tiếp từ offset đã commit. Đây chính là "failover theo partition" đã được làm sẵn. Nhưng hãy nhớ: nếu consumer cũ chỉ bị treo (GC pause) chứ chưa chết, nó có thể tỉnh dậy và xử lý tiếp một batch trước khi biết mình đã mất partition. Đây là phiên bản Kafka của split-brain, và lý do consumer vẫn phải idempotent (xem Phần 7).

### 2.7. Trade-off và giới hạn của partition affinity

- **Hot key**: một key quá nóng (tài khoản market maker, mã cổ phiếu đang bị "đánh") dồn hết vào một instance, không chia nhỏ được. Muốn chia thì phải đổi mô hình nghiệp vụ (chia số dư thành nhiều "sub-bucket", gom lại định kỳ).
- **Truy vấn xuyên key** (chuyển tiền A→B khi A và B ở hai instance khác nhau) không còn là một thao tác cục bộ, phải dùng saga hoặc chuyển qua một "tài khoản trung gian".
- **Phức tạp vận hành**: thêm/bớt instance không còn là "scale ngang tự do" như service stateless.

> **Khi phỏng vấn, trả lời gọn như sau:** *"Partition affinity là gán mỗi key cố định cho một instance để state nóng nằm trong RAM và không cần lock. Hash modulo đơn giản nhưng phải dùng `Math.floorMod` với hash ổn định trên bytes, vì `Math.abs(Integer.MIN_VALUE)` vẫn âm và `hashCode` của enum khác nhau giữa các JVM; hơn nữa đổi N thì phần lớn key đổi chỗ. Consistent hashing với virtual node hoặc rendezvous hashing giảm số key di chuyển xuống khoảng 1/N. Khi cần kiểm soát, tôi dùng bảng gán tường minh với `SETNX` cho ai-gán-trước-thắng và cache RAM, kèm việc worker tự từ chối key không thuộc mình. Kafka partition key là cùng ý tưởng được làm sẵn, kể cả failover qua rebalance."*

---

## Phần 3: Single-writer principle — một luồng duy nhất ghi state của một key

### 3.1. Bài toán: đã định tuyến đúng instance, nhưng trong instance có 200 thread

Giả sử Phần 2 đã đưa mọi lệnh của tài khoản A về instance 2. Nhưng instance 2 là một Spring Boot app với Tomcat 200 thread và vài Kafka consumer thread. Hai lệnh của A đến cách nhau 1 ms vẫn có thể chạy trên hai thread khác nhau, và ta quay lại bài toán race, chỉ là ở quy mô một JVM.

Cách ngây thơ: bọc bằng `synchronized`.

```java
public class BuyingPowerService {
    private final Map<String, Account> accounts = new HashMap<>();

    public synchronized OrderResult place(Order o) {   // khóa TOÀN BỘ service
        Account a = accounts.get(o.accountId());
        ...
    }
}
```

Đúng, nhưng mọi tài khoản dùng chung một khóa: 20.000 lệnh/giây của 50.000 tài khoản xếp một hàng. Cải tiến: khóa theo từng tài khoản (`ConcurrentHashMap<String, ReentrantLock>`). Đỡ hơn, nhưng thread vẫn tranh nhau khóa, chuyển ngữ cảnh liên tục, và **thứ tự xử lý không được đảm bảo**: lệnh đến trước có thể lấy khóa sau.

### 3.2. Ý tưởng: thay vì khóa dữ liệu, giao dữ liệu cho một người duy nhất

**Single-writer principle** (nguyên tắc một người ghi), được Martin Thompson phát biểu trong bài blog "Single Writer Principle" (2011) và là nền tảng của LMAX: *mỗi mẩu dữ liệu chỉ được ghi bởi đúng một thread*. Các thread khác muốn thay đổi nó thì **gửi thông điệp** cho thread đó, không tự tay sửa.

Hệ quả:
- Không cần lock khi ghi state, vì không bao giờ có hai thread cùng ghi.
- Thứ tự xử lý chính là thứ tự thông điệp vào hàng đợi của thread đó, nên **giữ được thứ tự sự kiện** theo key.
- Dữ liệu của key nằm "nóng" trong cache CPU của một core, không bị đẩy qua lại giữa các core (hiện tượng cache line bouncing khi nhiều core cùng ghi một vùng nhớ).

Hình dung đời thường: một sổ tiết kiệm chỉ có **một** nhân viên được viết vào. Ai muốn nạp/rút thì đưa phiếu yêu cầu vào khay của nhân viên đó; nhân viên xử lý lần lượt từng phiếu. Không bao giờ có hai người cầm bút cùng viết vào một trang.

**Actor model** (Akka, Orleans) là cùng tư tưởng ở mức lập trình: mỗi actor có state riêng và một mailbox, xử lý từng message một. Bạn không bao giờ khóa state của actor.

### 3.3. Cài đặt: N worker thread, mỗi worker một hàng đợi, key dính vào worker

Thiết kế:
- Tạo N worker (ví dụ N = số core), mỗi worker là **một thread** với **một hàng đợi** riêng.
- Mỗi key được gán dính vào một worker. Mọi tác vụ của key đó đều được đẩy vào hàng đợi của worker ấy.
- Một worker phục vụ nhiều key, nhưng mỗi key chỉ có một worker.

```java
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

/**
 * Keyed single-writer executor: mọi tác vụ cùng key chạy TUẦN TỰ trên CÙNG một thread.
 * State của key chỉ được đọc/ghi bên trong tác vụ, nên không cần lock.
 */
public final class KeyedSingleWriterExecutor<K, S> implements AutoCloseable {

    private final ExecutorService[] workers;                    // mỗi phần tử: một thread + một hàng đợi
    private final ConcurrentHashMap<K, Integer> keyToWorker = new ConcurrentHashMap<>();
    private final AtomicInteger roundRobin = new AtomicInteger();
    private final Function<K, S> stateLoader;                   // nạp state lần đầu (từ DB/snapshot)
    private final ConcurrentHashMap<K, S> states = new ConcurrentHashMap<>(); // chỉ worker sở hữu key mới ghi

    public KeyedSingleWriterExecutor(int workerCount, int queueCapacity, Function<K, S> stateLoader) {
        this.stateLoader = stateLoader;
        this.workers = new ExecutorService[workerCount];
        for (int i = 0; i < workerCount; i++) {
            int id = i;
            workers[i] = new ThreadPoolExecutor(
                    1, 1, 0L, TimeUnit.MILLISECONDS,
                    new ArrayBlockingQueue<>(queueCapacity),     // hàng đợi CÓ GIỚI HẠN để có back-pressure
                    r -> Thread.ofPlatform().name("writer-" + id).unstarted(r),
                    new ThreadPoolExecutor.AbortPolicy());       // đầy hàng đợi thì từ chối, không âm thầm nuốt
        }
    }

    /** Gửi tác vụ cho key; trả về CompletableFuture để caller (HTTP thread) chờ kết quả. */
    public <R> CompletableFuture<R> submit(K key, Function<S, R> task) {
        int w = workerOf(key);
        return CompletableFuture.supplyAsync(() -> {
            S state = states.computeIfAbsent(key, stateLoader);  // chỉ thread "writer-w" chạm vào state này
            return task.apply(state);
        }, workers[w]);
    }

    /**
     * Gán key -> worker MỘT LẦN và ATOMIC. Nếu viết kiểu get() rồi put(), hai thread có thể
     * cùng thấy "chưa có", mỗi thread gán một worker khác nhau -> key có HAI writer.
     */
    private int workerOf(K key) {
        return keyToWorker.computeIfAbsent(key,
                k -> Math.floorMod(roundRobin.getAndIncrement(), workers.length));
        // Có thể thay bằng Math.floorMod(stableHash(k), workers.length) để không cần map,
        // nhưng gán theo round-robin + map cho phép phân bố đều hơn và chuyển key "nóng" sang worker riêng.
    }

    @Override
    public void close() {
        for (ExecutorService w : workers) w.shutdown();
    }
}
```

Dùng trong service:

```java
@Service
public class OrderEntryService {
    private final KeyedSingleWriterExecutor<String, AccountState> executor =
            new KeyedSingleWriterExecutor<>(Runtime.getRuntime().availableProcessors(), 10_000,
                                            this::loadAccountState);

    public CompletableFuture<OrderResult> place(Order order) {
        return executor.submit(order.accountId(), acc -> {
            // Đoạn này chạy trên đúng MỘT thread cho mỗi accountId: không lock, không race.
            if (acc.buyingPower() < order.notional()) {
                return OrderResult.rejected("Không đủ sức mua");
            }
            acc.reserve(order.notional());     // sửa state trong RAM
            // ghi event vào journal/outbox để bền vững (xem phần "Trade-off")
            return OrderResult.accepted(order.id());
        });
    }

    private AccountState loadAccountState(String accountId) { /* đọc từ DB/snapshot */ return new AccountState(); }
}
```

Giải thích hành vi:
- HTTP thread gọi `place` chỉ đẩy tác vụ vào hàng đợi rồi trả về `CompletableFuture`. Controller có thể trả `CompletableFuture<ResponseEntity<...>>` để Spring MVC xử lý bất đồng bộ.
- Hai lệnh của cùng tài khoản luôn đi vào cùng `writer-w`, chạy lần lượt theo thứ tự submit.
- `ArrayBlockingQueue` có giới hạn: khi worker không theo kịp, `submit` ném `RejectedExecutionException`. Đây là **back-pressure** (áp lực ngược): báo cho client "đang quá tải" thay vì để hàng đợi phình to tới khi hết RAM.

### 3.4. Ba giới hạn phải nói đúng khi phỏng vấn

**Giới hạn 1: Head-of-line blocking.** Một worker phục vụ nhiều key. Nếu tác vụ của key A chậm (ví dụ gọi DB mất 2 giây), mọi key khác chung worker đó phải chờ sau nó, dù chúng không liên quan gì đến A. Hiện tượng "xe đầu hàng chết máy, cả hàng phải chờ" này gọi là **head-of-line blocking** và được phân tích kỹ ở [04-work-queue-va-head-of-line-blocking.md](./04-work-queue-va-head-of-line-blocking.md). Quy tắc: tác vụ trong worker phải **ngắn và không blocking I/O**; I/O chậm thì đẩy ra ngoài và gửi kết quả trở lại dưới dạng một message mới.

**Giới hạn 2: Luồng "đi tắt" phá vỡ đảm bảo.** Single-writer chỉ đúng khi **mọi** thao tác ghi state của key đều đi qua worker. Kịch bản rất hay gặp trong code thật: lệnh đặt từ Kafka thì đi qua worker, nhưng API "hủy lệnh" khẩn cấp từ HTTP lại viết tắt:

```java
// SAI: luồng HTTP tự sửa state, "bảo vệ" bằng synchronized riêng
public synchronized void cancelUrgent(String accountId, String orderId) {
    AccountState acc = states.get(accountId);
    acc.release(orderId);   // chạy trên thread Tomcat, song song với writer thread của cùng accountId
}
```

`synchronized` ở đây khóa trên `this`, còn writer thread **không hề lấy khóa đó**. Hai thread vẫn cùng ghi `acc`, race y nguyên. Quy tắc: không có ngoại lệ, mọi thao tác ghi đều phải `submit` vào worker của key. Nếu "hủy lệnh" cần ưu tiên, thì làm hàng đợi ưu tiên **bên trong** worker, không phải đi đường vòng.

**Giới hạn 3: Gán key→worker phải atomic.** Code dưới đây trông vô hại:

```java
// SAI: check-then-act trên map
Integer w = keyToWorker.get(key);
if (w == null) {
    w = nextWorker();
    keyToWorker.put(key, w);
}
```

Hai thread cùng thấy `w == null` cho key A, thread 1 gán A→worker-0, thread 2 gán A→worker-3. Trong khoảnh khắc đó, hai tác vụ của A chạy trên hai worker khác nhau. `ConcurrentHashMap.computeIfAbsent` đảm bảo hàm tính chỉ chạy **một lần** cho mỗi key và mọi thread nhận cùng kết quả. (Lưu ý: hàm truyền vào `computeIfAbsent` phải ngắn và không được sửa chính map đó.)

Ngoài ba giới hạn trên còn một điều hiển nhiên nhưng hay bị quên: **state trong RAM sẽ mất khi process chết**. Hệ single-writer nghiêm túc luôn có **journal** (ghi mọi sự kiện đầu vào ra đĩa/Kafka trước hoặc ngay khi xử lý) và **snapshot** định kỳ để khi khởi động lại thì nạp snapshot rồi phát lại (replay) các sự kiện sau snapshot. Đây chính là event sourcing.

### 3.5. Ai đang dùng

- **LMAX Exchange**: bài "The LMAX Architecture" của Martin Fowler (2011) mô tả Business Logic Processor chạy **trên một thread duy nhất**, state hoàn toàn trong RAM, xử lý khoảng 6 triệu lệnh/giây; đầu vào/đầu ra đi qua **Disruptor**, một ring buffer không lock mà họ open-source. Độ bền đạt được nhờ journal đầu vào và snapshot định kỳ, khôi phục bằng replay.
- **Akka** (Cluster Sharding, Persistence): mỗi entity là một actor, được phân vào shard; Akka Persistence giả định mỗi `persistenceId` chỉ có một writer. Lightbend công bố case study PayPal dùng Akka/squbs xử lý hơn 1 tỷ giao dịch/ngày trên 8 VM (số liệu do Lightbend/PayPal công bố khoảng 2016–2017).
- **Microsoft Orleans**: grain mặc định xử lý từng request một (turn-based, không reentrant), nên code trong grain không cần lock. Xem Phần 8.
- **Kafka Streams**: mỗi stream task xử lý một partition trên một thread, state store cục bộ theo partition, cùng tư tưởng.

> **Khi phỏng vấn, trả lời gọn như sau:** *"Single-writer nghĩa là mỗi mẩu state chỉ được ghi bởi một thread, các thread khác gửi message cho nó; như vậy không cần lock và giữ được thứ tự theo key. Tôi cài bằng N worker, mỗi worker một thread và một hàng đợi có giới hạn, key được gán dính vào worker bằng `ConcurrentHashMap.computeIfAbsent` để việc gán là atomic. Ba giới hạn: nhiều key chung worker nên một tác vụ chậm gây head-of-line blocking, nên tác vụ phải ngắn và không blocking I/O; mọi luồng ghi đều phải đi qua worker, một API dùng `synchronized` riêng là vẫn race; và state trong RAM cần journal + snapshot để khôi phục. LMAX và actor model như Akka, Orleans là các ví dụ thực tế."*

---

## Phần 4: Chiếm slot bằng lease (heartbeat + TTL) và split-brain

### 4.1. Bài toán: instance chết thì ai lo cho các key của nó?

Ta có 4 worker logic: `worker-0` đến `worker-3`. Bảng gán (Phần 2.5) nói "tài khoản A thuộc worker-1". Mỗi worker logic còn gắn với những thứ "thuộc về danh tính" đó: offset Kafka của các partition nó đọc, file snapshot `snapshot-worker-1.bin`, bộ đếm sinh ID có `instanceIndex = 1` (Phần 6).

Process đang đóng vai worker-1 bị OOM và chết. Hai lựa chọn:
- (a) Gán lại toàn bộ key của worker-1 sang worker-0, 2, 3: phải sửa bảng gán, di chuyển state, xử lý từng key. Phức tạp.
- (b) Khởi động một process mới, cho nó **nhận lại danh tính worker-1**: đọc snapshot của worker-1, đọc tiếp offset của worker-1, sinh ID với index 1. Bảng gán không phải đổi một dòng nào. Failover không cần di chuyển dữ liệu.

Cách (b) đòi hỏi một cơ chế để các process **tranh nhau chiếm "tên"** worker-N, đảm bảo tại một thời điểm mỗi tên chỉ có một chủ, và khi chủ chết thì tên được nhả ra cho người khác. Đó là **lease** (hợp đồng thuê có thời hạn).

### 4.2. Cơ chế lease: chiếm bằng `SET NX PX`, giữ bằng heartbeat

**Lease** giống việc thuê một chỗ đậu xe có thời hạn 30 giây: bạn phải quay lại gia hạn trước khi hết hạn; nếu không quay lại (vì bạn đã đi mất), chỗ đó tự động thuộc về người khác. Không cần ai "tuyên bố bạn đã chết", thời gian tự làm việc đó.

Từng bước:
1. Khi khởi động, process thử chiếm lần lượt `slot:worker-0`, `slot:worker-1`... bằng `SET slot:worker-N <processId> NX PX 15000`. Slot đầu tiên chiếm được là danh tính của nó.
2. Mỗi 5 giây (bằng 1/3 TTL), process **gia hạn** (heartbeat): "nếu slot vẫn mang processId của tôi thì đặt lại TTL 15 giây". Phải kiểm tra chủ sở hữu và gia hạn **nguyên tử** bằng Lua, nếu không có thể gia hạn nhầm slot của người khác.
3. Process chết: không còn ai gia hạn, sau tối đa 15 giây key tự hết hạn. Process dự phòng (đang chờ, thử chiếm mỗi vài giây) chiếm được `slot:worker-1` và kế thừa danh tính.

```java
@Component
public class SlotLeaseManager implements SmartLifecycle {
    private static final Duration TTL = Duration.ofSeconds(15);
    private static final Duration RENEW_EVERY = Duration.ofSeconds(5);
    private static final RedisScript<Long> RENEW = RedisScript.of("""
            if redis.call('get', KEYS[1]) == ARGV[1] then
              return redis.call('pexpire', KEYS[1], ARGV[2])
            else
              return 0
            end
            """, Long.class);

    private final StringRedisTemplate redis;
    private final String processId = UUID.randomUUID().toString();   // định danh process, KHÔNG phải tên slot
    private final int maxSlots;
    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor();
    private volatile String mySlot;                 // ví dụ "worker-1"
    private volatile long leaseValidUntilNanos;     // hạn lease theo đồng hồ MONOTONIC của chính mình

    public SlotLeaseManager(StringRedisTemplate redis, @Value("${app.max-slots:4}") int maxSlots) {
        this.redis = redis;
        this.maxSlots = maxSlots;
    }

    @Override
    public void start() {
        scheduler.scheduleWithFixedDelay(this::tick, 0, RENEW_EVERY.toMillis(), TimeUnit.MILLISECONDS);
    }

    private void tick() {
        try {
            long requestStart = System.nanoTime();          // ghi lại TRƯỚC khi gọi Redis
            if (mySlot == null) {
                for (int i = 0; i < maxSlots; i++) {
                    Boolean ok = redis.opsForValue().setIfAbsent("slot:worker-" + i, processId, TTL);
                    if (Boolean.TRUE.equals(ok)) {
                        leaseValidUntilNanos = requestStart + TTL.toNanos();
                        mySlot = "worker-" + i;
                        onAcquired(mySlot);                  // nạp snapshot, offset... của danh tính này
                        return;
                    }
                }
            } else {
                Long ok = redis.execute(RENEW, List.of("slot:" + mySlot), processId, String.valueOf(TTL.toMillis()));
                if (ok != null && ok == 1L) {
                    leaseValidUntilNanos = requestStart + TTL.toNanos();
                } else {
                    stepDown("Mất slot " + mySlot + " (đã bị chiếm hoặc hết hạn)");
                }
            }
        } catch (Exception e) {
            // Không liên lạc được Redis: KHÔNG được coi như vẫn còn lease. Kiểm tra hạn ở isLeaseValid().
        }
    }

    /** Mọi thao tác ghi "nhân danh slot" phải hỏi hàm này trước. */
    public boolean isLeaseValid() {
        // Chừa biên an toàn 2s cho độ lệch tốc độ đồng hồ và độ trễ
        return mySlot != null && System.nanoTime() < leaseValidUntilNanos - Duration.ofSeconds(2).toNanos();
    }

    private void stepDown(String reason) {
        String old = mySlot;
        mySlot = null;
        onLost(old, reason);    // ngừng xử lý NGAY: dừng consumer, từ chối request của key thuộc slot
    }

    private void onAcquired(String slot) { /* ... */ }
    private void onLost(String slot, String reason) { /* ... */ }

    @Override public void stop() { scheduler.shutdownNow(); /* có thể chủ động DEL nếu còn là chủ */ }
    @Override public boolean isRunning() { return !scheduler.isShutdown(); }
}
```

Vài chi tiết đáng giải thích:
- **`processId` khác tên slot**: giá trị lưu trong key là "ai đang giữ", để Lua script so sánh. Nếu chỉ lưu `"worker-1"` thì process mới chiếm lại slot cũng lưu `"worker-1"`, và process cũ sống lại sẽ gia hạn nhầm thành công.
- **Hạn lease tính từ thời điểm gửi request** (`requestStart`), không phải lúc nhận phản hồi. Nếu phản hồi mất 3 giây mới về thì lease thực tế trên Redis đã trôi 3 giây.
- **Dùng `System.nanoTime()` chứ không dùng `System.currentTimeMillis()`**: `nanoTime` là đồng hồ đơn điệu (monotonic), không nhảy khi NTP chỉnh giờ hay khi admin đổi giờ hệ thống. `currentTimeMillis` là giờ "treo tường" (wall clock), có thể nhảy lùi hoặc tới.
- **Tự rút lui (self-fencing)**: khi không gia hạn được, process phải tự coi mình đã mất lease **trước khi** Redis cho người khác chiếm. Vì vậy `isLeaseValid` trừ đi một biên an toàn.

### 4.3. Vì sao vẫn có split-brain: GC pause và network partition

Nghe có vẻ chặt chẽ. Nhưng hãy xem timeline sau:

```
Thời gian (s)  Process P1 (đang là worker-1)          Redis              Process P2 (dự phòng)
   0           gia hạn OK, validUntil = 15
   2           kiểm tra isLeaseValid() → true
   2.001       bắt đầu ghi số dư tài khoản A...
   2.002       ===== GC pause (stop-the-world) 20 giây =====
  17                                                 slot hết hạn
  18                                                                    chiếm slot worker-1 OK
  18.5                                                                  nạp snapshot, ghi số dư A
  22           ===== tỉnh dậy =====
  22.001       ...tiếp tục câu lệnh ghi số dư A      ← P1 ghi đè lên dữ liệu P2 vừa ghi!
  22.5         tick(): gia hạn thất bại → stepDown
```

Ở giây 22, P1 **không hề biết** mình vừa bị dừng 20 giây. Đối với code của P1, dòng "kiểm tra lease" và dòng "ghi dữ liệu" nằm liền nhau; nó đã kiểm tra rồi, lease còn hợp lệ. Trong khoảng 22 → 22.5, **hai process cùng đóng vai worker-1**. Đây là **split-brain** (não chia đôi): hai nơi cùng tin mình là chủ và cùng ghi.

Các nguyên nhân khiến một process "biến mất" lâu hơn TTL mà không chết:
- **GC pause** dài (heap lớn, full GC). Với G1/ZGC hiện đại hiếm hơn nhiều nhưng không phải không thể.
- **Network partition**: P1 vẫn chạy bình thường nhưng mất kết nối tới Redis, trong khi vẫn kết nối được tới DB. Nó không gia hạn được, nhưng nếu không kiểm tra lease trước mỗi lần ghi, nó vẫn ghi DB.
- VM bị **live migration** hoặc bị hypervisor "cướp" CPU, container bị CPU throttling nặng, process bị `SIGSTOP`, laptop của dev ngủ đông...
- Thao tác I/O đồng bộ bị treo (đĩa chậm, page fault hàng loạt khi swap).

Kết luận quan trọng: **kiểm tra lease ở phía client không bao giờ đủ**, vì giữa "kiểm tra" và "ghi" luôn có một khe thời gian mà process có thể bị dừng tùy ý. Cái khe đó không đóng được bằng code phía client.

### 4.4. Lệch đồng hồ: đừng để hai máy so giờ với nhau

Một biến thể tự chế hay gặp: thay vì dùng TTL của Redis, mỗi instance ghi vào DB `last_heartbeat = now()` theo giờ **của chính nó**, và instance khác coi "worker-1 chết nếu `now() - last_heartbeat > 15s`" theo giờ **của nó**. Nếu đồng hồ máy P2 nhanh hơn máy P1 20 giây (NTP hỏng, VM vừa resume), P2 kết luận P1 đã chết dù P1 vừa heartbeat xong, và chiếm slot. Split-brain mà không cần GC pause nào.

Nguyên tắc:
- Thời hạn nên được đo bởi **một bên duy nhất**: TTL do Redis/etcd tự đếm, hoặc dùng giờ của DB (`now()` của DB trong cả ghi lẫn so sánh), như ShedLock với `usingDbTime()`.
- Phía client chỉ dùng **khoảng thời gian** đo bằng đồng hồ monotonic của chính nó (như `leaseValidUntilNanos` ở trên), không so sánh timestamp tuyệt đối giữa các máy. Thư viện leader election của Kubernetes (client-go) cũng làm như vậy: nó chỉ dựa trên thời điểm quan sát được bằng đồng hồ local, không tin timestamp ghi trong bản ghi Lease, và chịu được độ lệch giờ tuyệt đối nhưng không chịu được việc đồng hồ chạy nhanh/chậm khác nhau quá nhiều.

### 4.5. Trade-off

- TTL ngắn: failover nhanh, nhưng dễ "mất slot oan" khi có pause ngắn hoặc mạng chập chờn.
- TTL dài: ít mất oan, nhưng instance chết thì các key của nó ngừng phục vụ lâu hơn.
- Dù TTL bao nhiêu, split-brain vẫn có thể xảy ra. Lease cho bạn **tính sẵn sàng** (tự failover), còn **tính đúng đắn** phải được bảo vệ thêm ở tầng storage: fencing (Phần 5).

> **Khi phỏng vấn, trả lời gọn như sau:** *"Tôi cho process chiếm danh tính logic 'worker-N' bằng `SET NX PX` với giá trị là process id ngẫu nhiên, rồi gia hạn định kỳ bằng Lua script kiểm tra chủ sở hữu; process chết thì key hết hạn và process dự phòng kế thừa danh tính cùng snapshot, offset gắn với nó, không phải di chuyển dữ liệu. Process tự đo hạn lease bằng `nanoTime` tính từ lúc gửi request, trừ biên an toàn, và tự rút lui khi không gia hạn được. Nhưng GC pause hay network partition dài hơn TTL vẫn làm process cũ sống lại và ghi tiếp trong khi process mới đã chiếm slot, tức split-brain, vì giữa kiểm tra lease và ghi luôn có khe thời gian. Tôi không bao giờ để hai máy so timestamp với nhau để quyết định sống chết; và để đúng đắn tôi thêm fencing token kiểm tra ở storage."*

---

## Phần 5: Fencing token và leader election đúng cách

### 5.1. Bài toán: làm sao chặn "zombie" khi nó không biết mình là zombie?

Từ Phần 4, ta biết không thể ngăn process cũ **tin** rằng nó còn là chủ. Process cũ sau khi bị dừng gọi là **zombie** (xác sống): vẫn chạy, vẫn ghi, nhưng không còn quyền. Ta không sửa được niềm tin của zombie, nhưng có thể làm cho **storage từ chối** lời ghi của zombie.

Đây là lập luận chính của Martin Kleppmann trong bài "How to do distributed locking" (2016): một khóa/lease dựa trên thời gian, muốn an toàn, phải đi kèm **fencing token** (token rào chắn).

### 5.2. Cơ chế fencing token

1. Mỗi lần cấp lease/khóa, hệ thống cấp phát trả kèm một số **tăng nghiêm ngặt**: P1 chiếm được nhận token 33; khi P2 chiếm lại sau đó, nhận token 34.
2. Mọi lần ghi vào storage, client **gửi kèm token** của mình.
3. Storage ghi nhớ token lớn nhất từng thấy cho tài nguyên đó, và **từ chối** mọi lần ghi có token nhỏ hơn.

```
Thời gian  P1 (token 33)               Lock service       Storage (max token đã thấy)
  t1       chiếm lease → 33                                 
  t2       ===== GC pause =====
  t3                                    lease hết hạn
  t4                                    P2 chiếm → 34
  t5                                                        P2 ghi với 34: OK, max = 34
  t6       tỉnh dậy, ghi với 33                             33 < 34 → TỪ CHỐI
```

Mấu chốt: việc kiểm tra xảy ra **tại storage, nguyên tử với chính lần ghi**. Không còn khe thời gian giữa "kiểm tra" và "ghi" nữa, vì storage làm cả hai trong một thao tác. Zombie có thể bị dừng bao lâu cũng được, khi nó tỉnh dậy, lời ghi của nó vẫn bị chặn.

Hình dung đời thường: khi đổi ổ khóa nhà, chìa cũ (token 33) không mở được ổ mới (đã thấy chìa 34), dù người cầm chìa cũ vẫn tin chìa của mình dùng được.

### 5.3. Cài đặt fencing với DB

Bước 1: cấp token tăng dần. Có thể dùng chính Redis (`INCR`) ngay khi chiếm slot, hoặc tốt hơn là dùng DB để cấp token và chiếm lease **trong cùng một câu lệnh**:

```sql
CREATE TABLE slot_lease (
    slot_name      VARCHAR(64) PRIMARY KEY,
    owner_id       VARCHAR(64),
    fencing_token  BIGINT      NOT NULL DEFAULT 0,
    expires_at     TIMESTAMP   NOT NULL
);

-- Chiếm slot nếu đã hết hạn (hoặc của chính mình); token tăng 1 mỗi lần đổi chủ.
-- Dùng now() của DB để không phụ thuộc đồng hồ client.
UPDATE slot_lease
SET    owner_id = :me,
       fencing_token = fencing_token + 1,
       expires_at = now() + interval '15 seconds'
WHERE  slot_name = :slot
  AND  (expires_at < now() OR owner_id = :me)
RETURNING fencing_token;
```

Bước 2: mọi bảng mà worker ghi đều có cột lưu token của lần ghi cuối, và câu ghi kiểm tra token:

```sql
-- Bảng dữ liệu được bảo vệ
ALTER TABLE account_position ADD COLUMN last_fencing_token BIGINT NOT NULL DEFAULT 0;

UPDATE account_position
SET    buying_power = :bp,
       last_fencing_token = :token
WHERE  account_id = :id
  AND  last_fencing_token <= :token;   -- cho phép chính chủ ghi nhiều lần với cùng token
```

```java
@Repository
public class FencedPositionRepository {
    private final JdbcTemplate jdbc;
    public FencedPositionRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public void updateBuyingPower(String accountId, long buyingPower, long fencingToken) {
        int rows = jdbc.update("""
                UPDATE account_position
                SET buying_power = ?, last_fencing_token = ?
                WHERE account_id = ? AND last_fencing_token <= ?
                """, buyingPower, fencingToken, accountId, fencingToken);
        if (rows == 0) {
            // Có writer mới hơn đã ghi: mình là zombie. Ngừng xử lý toàn bộ slot, không retry.
            throw new FencedOutException("Token " + fencingToken + " đã lỗi thời cho " + accountId);
        }
    }
}
```

Ghi chú: điều kiện `<=` (không phải `<`) cho phép chủ hiện tại ghi nhiều lần. Nếu tài khoản chưa từng được ghi bởi writer mới, zombie vẫn ghi lọt cho tài khoản đó. Để chặt hơn, đặt kiểm tra token ở **một dòng chung** mà mọi lần ghi của slot đều chạm vào (ví dụ trong cùng transaction, `UPDATE slot_lease SET ... WHERE slot_name = ? AND fencing_token = ?` rồi mới ghi dữ liệu). Khi đó dòng `slot_lease` đóng vai "cửa chung": zombie với token cũ không qua được cửa.

> 💡 Cột `@Version` của optimistic locking là một họ hàng gần: cũng là "số tăng dần được kiểm tra nguyên tử tại storage". Khác ở chỗ version thuộc về **dữ liệu**, còn fencing token thuộc về **quyền làm chủ**.

### 5.4. Producer epoch của Kafka: fencing được làm sẵn

Kafka transactional producer là một ví dụ fencing có sẵn mà nhiều người dùng mà không để ý. Khi producer với `transactional.id = "worker-1"` gọi `initTransactions()`, transaction coordinator trên broker **tăng epoch** gắn với `transactional.id` đó. Nếu một producer cũ cùng `transactional.id` (zombie từ process trước) cố gửi hoặc commit, broker thấy epoch của nó nhỏ hơn và trả lỗi; phía client nhận `ProducerFencedException`.

Đây chính là lý do `transactional.id` nên **gắn với danh tính logic** (worker-1, hoặc partition đang xử lý) chứ không phải ngẫu nhiên mỗi lần khởi động: chỉ khi process mới dùng **cùng** `transactional.id` thì zombie mới bị chặn. Kết hợp với Phần 4, process kế thừa danh tính worker-1 cũng kế thừa `transactional.id` của nó, và tự động fence zombie.

### 5.5. Leader election: đừng tự chế nếu có sẵn hệ đồng thuận

**Leader election** (bầu chọn leader) là trường hợp riêng của lease: chỉ có một "slot" là "leader", ví dụ chỉ một instance được chạy job tính lãi cuối ngày, hoặc chỉ một instance được giữ kết nối FIX tới sàn.

Các công cụ đáng tin:
- **ZooKeeper**: client tạo **ephemeral sequential znode** (nút tạm, tự xóa khi session của client hết hạn, được đánh số tăng dần). Client có số nhỏ nhất là leader. ZooKeeper chạy giao thức đồng thuận (ZAB), và mỗi thay đổi có **zxid** tăng dần, có thể dùng làm fencing token. Apache Curator cung cấp sẵn `LeaderLatch`, `LeaderSelector`.
- **etcd**: có khái niệm **lease** gắn với key; mỗi key có **revision** tăng dần toàn cục, dùng được làm fencing token. etcd chạy Raft.
- **Kubernetes Lease API** (`coordination.k8s.io/v1`, object `Lease` với các trường `holderIdentity`, `leaseDurationSeconds`, `renewTime`, `leaseTransitions`): chính kube-controller-manager và kube-scheduler dùng nó để bầu leader. Thư viện client-go ghi rõ trong tài liệu rằng nó **không đảm bảo chỉ có một client đóng vai leader (tức là không có fencing)**: một leader bị pause để lease hết hạn thì replica khác sẽ lên thay trong khi leader cũ có thể vẫn đang chạy.
- **Google Chubby** (bài báo của Mike Burrows, OSDI 2006): dịch vụ khóa dựa trên Paxos. Chubby có khái niệm **sequencer**: chuỗi mô tả khóa kèm số thế hệ (generation), client chuyển sequencer cho server tài nguyên để kiểm tra, đúng bản chất fencing token. Với server không hỗ trợ sequencer, Chubby có cơ chế **lock-delay**: khi chủ khóa mất liên lạc, khóa không được cấp lại ngay mà chờ một khoảng (tối đa một phút), giảm (không loại bỏ) rủi ro zombie.

Trong hệ sinh thái Spring:
- **Spring Integration** có `LockRegistryLeaderInitiator`: dựng leader election trên bất kỳ `LockRegistry` nào (`JdbcLockRegistry`, `RedisLockRegistry`...). Khi được bầu làm leader, nó phát `OnGrantedEvent`, khi mất thì `OnRevokedEvent`; ngoài ra có các `LeaderInitiator` dựa trên ZooKeeper (Curator) và Hazelcast.
- **Spring Cloud Kubernetes** có module leader election, cũng dựa trên API leader của Spring Integration. Các bản cũ dùng ConfigMap làm khóa, các bản mới hỗ trợ Lease (`spring.cloud.kubernetes.leader.election.enabled=true`, mặc định `lease-duration` 15s, `renew-deadline` 10s, `retry-period` 2s). Kiểm tra tài liệu đúng phiên bản bạn dùng.

```java
@Configuration
public class LeaderConfig {

    @Bean
    public DefaultLockRepository lockRepository(DataSource ds) {
        DefaultLockRepository repo = new DefaultLockRepository(ds);   // dùng bảng INT_LOCK (script có trong spring-integration-jdbc)
        repo.setTimeToLive(15_000);                                    // lock hết hạn nếu không được làm mới
        return repo;
    }

    @Bean
    public JdbcLockRegistry lockRegistry(LockRepository repo) {
        return new JdbcLockRegistry(repo);
    }

    @Bean
    public LockRegistryLeaderInitiator leaderInitiator(LockRegistry registry) {
        return new LockRegistryLeaderInitiator(registry);   // role mặc định: "leader"
    }
}

@Component
class EndOfDayInterestJob {
    private volatile boolean leader;

    @EventListener
    public void onGranted(OnGrantedEvent e) { leader = true; }

    @EventListener
    public void onRevoked(OnRevokedEvent e) { leader = false; }   // ngừng NGAY mọi việc đang làm với vai leader

    @Scheduled(cron = "0 30 17 * * MON-FRI")
    public void run() {
        if (!leader) return;
        // Vẫn có thể là zombie! Các lần ghi quan trọng phải kèm fencing token hoặc idempotent.
    }
}
```

**So với tự chế bằng Redis**: Redis lock đơn (một master) không có đồng thuận; khi master chết và replica được đẩy lên (replication bất đồng bộ), khóa vừa cấp có thể **chưa kịp sao chép**, và client khác lấy được cùng khóa. ZooKeeper/etcd ghi qua đồng thuận đa số trước khi trả lời, nên không mất khóa theo kiểu đó, và cho sẵn số tăng dần làm fencing token. Nếu đã chạy trên Kubernetes, Lease API là lựa chọn ít tốn công vận hành nhất (không cần thêm hạ tầng), nhưng nhớ rằng nó **không** tự fencing.

### 5.6. Redlock và cuộc tranh luận Kleppmann vs antirez

**Redlock** là thuật toán do Salvatore Sanfilippo (antirez, tác giả Redis) đề xuất: lấy khóa trên N (thường là 5) Redis master **độc lập**, coi là thành công nếu lấy được ở đa số (ít nhất 3) trong thời gian ngắn hơn TTL.

Tóm tắt trung thực cuộc tranh luận năm 2016:
- **Kleppmann** ("How to do distributed locking"): Redlock (1) **không sinh fencing token**, nên không chặn được zombie sau GC pause; và (2) dựa vào giả định về thời gian (độ trễ mạng có giới hạn, pause có giới hạn, đồng hồ không nhảy), mà các giả định này có thể bị vi phạm trong thực tế, ví dụ đồng hồ một node Redis nhảy tới làm khóa hết hạn sớm. Kết luận của ông: nếu khóa chỉ để **hiệu quả** thì một Redis đơn là đủ và Redlock là thừa; nếu khóa để **đúng đắn** thì Redlock không đủ an toàn, hãy dùng hệ đồng thuận như ZooKeeper kèm fencing.
- **antirez** ("Is Redlock safe?"): phản bác rằng nếu storage đã có khả năng kiểm tra token tuyến tính thì nhiều khi bạn cũng không cần distributed lock mạnh; một giá trị ngẫu nhiên duy nhất của khóa cũng có thể dùng để kiểm tra kiểu compare-and-set; và Redlock chấp nhận giả định "hệ thống gần như đồng bộ" (đồng hồ chạy với tốc độ xấp xỉ đúng, không cần đồng bộ chính xác), khuyến nghị cấu hình để tránh đồng hồ nhảy.

Bạn không cần chọn phe khi phỏng vấn. Điều interviewer muốn nghe: *mọi khóa dựa trên lease đều có thể bị vi phạm do pause; muốn đúng đắn thì kiểm tra tại storage (fencing token, version, điều kiện nguyên tử), còn chọn Redis hay ZooKeeper là chuyện thứ yếu so với điều đó.*

### 5.7. Ai đang dùng

- Kubernetes control plane (kube-scheduler, kube-controller-manager) bầu leader bằng Lease.
- Kafka: controller epoch, producer epoch, leader epoch của partition đều là các dạng fencing token.
- Google Chubby: sequencer và lock-delay, được dùng bởi GFS và Bigtable để bầu master.
- HDFS NameNode HA dùng ZooKeeper để bầu active NameNode và có bước fencing (cấu hình `dfs.ha.fencing.methods`) để chặn NameNode cũ.

> **Khi phỏng vấn, trả lời gọn như sau:** *"Lease không ngăn được process cũ tin rằng nó vẫn là chủ, nên phải chặn ở storage bằng fencing token: mỗi lần cấp lease trả về một số tăng dần, client gửi kèm số đó khi ghi, storage từ chối mọi số nhỏ hơn số lớn nhất đã thấy, ví dụ `UPDATE ... WHERE last_fencing_token <= ?`. Producer epoch của Kafka là fencing có sẵn, nên `transactional.id` phải gắn với danh tính logic. Để bầu leader tôi dùng ZooKeeper/etcd hoặc Kubernetes Lease, trong Spring có `LockRegistryLeaderInitiator` hoặc Spring Cloud Kubernetes, thay vì tự chế trên Redis vì Redis replication bất đồng bộ có thể làm mất khóa. Về Redlock, Kleppmann chỉ ra nó không có fencing token và phụ thuộc giả định thời gian; kết luận thực dụng là khóa vì hiệu quả thì Redis là đủ, khóa vì đúng đắn thì phải có kiểm tra ở storage."*

---

## Phần 6: Sinh ID trong hệ phân tán

### 6.1. Bài toán: ID tự tăng của DB không còn đủ

Khi chỉ có một DB, `AUTO_INCREMENT`/`IDENTITY` là đủ. Nhưng trong hệ nhiều instance:
- Hệ single-writer ở Phần 3 xử lý lệnh trong RAM, muốn trả **số hiệu lệnh** cho khách ngay lập tức mà không chờ round-trip DB.
- Dữ liệu được shard ra nhiều DB, mỗi DB tự tăng sẽ trùng ID.
- ID cần được tạo ở client (offline) hoặc trước khi lưu, để dùng làm idempotency key.

Yêu cầu thường gặp với ID: **duy nhất toàn cục**, **sinh nhanh không cần phối hợp**, **gần như tăng theo thời gian** (để index B-tree không bị phân mảnh và để sắp xếp), **vừa trong 64 bit** (lưu `BIGINT`, nhẹ hơn 128 bit), và đôi khi **đọc được bằng mắt** (nhân viên vận hành đọc qua điện thoại).

### 6.2. UUIDv4 vs UUIDv7/ULID: chuyện của index B-tree

**UUIDv4** là 122 bit ngẫu nhiên. Ưu điểm: sinh ở bất cứ đâu, không cần phối hợp, xác suất trùng không đáng kể. Nhược điểm nằm ở DB:
- Index B-tree (và clustered index của InnoDB, nơi dữ liệu được sắp xếp vật lý theo primary key) thích key **tăng dần**: dòng mới luôn chèn vào trang cuối, trang đó luôn nóng trong RAM.
- UUID ngẫu nhiên khiến mỗi lần chèn rơi vào một trang **bất kỳ** của index. Hệ quả: page split liên tục, trang bị lấp đầy một nửa, buffer pool phải giữ toàn bộ index trong RAM mới nhanh, và tốc độ insert giảm mạnh khi bảng lớn.
- 128 bit thay vì 64 bit: mọi index phụ (secondary index lưu kèm primary key) đều phình to.

**UUIDv7** (chuẩn hóa trong RFC 9562, năm 2024) đặt **48 bit timestamp Unix tính bằng millisecond** ở đầu, phần còn lại là ngẫu nhiên (hoặc counter). ID sinh sau thì lớn hơn (trong cùng ms thì tùy cài đặt), nên chèn vào index gần như tuần tự, vẫn giữ được tính "sinh ở đâu cũng được". **ULID** là định dạng cộng đồng có trước, cùng ý tưởng (48 bit thời gian + 80 bit ngẫu nhiên), biểu diễn bằng Crockford Base32 26 ký tự.

Trong Java: JDK 21 chưa có hàm sinh UUIDv7 dựng sẵn (`UUID.randomUUID()` là v4). Bạn có thể dùng thư viện (ví dụ `com.github.f4b6a3:uuid-creator`), hoặc với Hibernate bản mới dùng `@UuidGenerator(style = UuidGenerator.Style.VERSION_7)` (kiểm tra Javadoc của phiên bản Hibernate bạn dùng). PostgreSQL 18 có hàm `uuidv7()`.

> 💡 **Liên hệ .NET**: .NET 9 có sẵn `Guid.CreateVersion7()`. Lưu ý thêm: SQL Server sắp xếp `uniqueidentifier` theo thứ tự byte riêng của nó (ưu tiên nhóm byte cuối), nên Guid v7 không tự động "tuần tự" trong SQL Server như trong PostgreSQL; đó là lý do SQL Server có `NEWSEQUENTIALID()`.

### 6.3. Twitter Snowflake: 64 bit, không cần phối hợp lúc sinh

Năm 2010, Twitter công bố **Snowflake** khi chuyển từ MySQL sang Cassandra và cần ID 64 bit, gần như sắp xếp theo thời gian, sinh với tốc độ cao mà không cần phối hợp. Cấu trúc 64 bit:

```
 1 bit  |        41 bit               |   10 bit      |   12 bit
 dấu=0  | ms kể từ epoch riêng        | worker id     | sequence trong cùng ms
```

- **41 bit timestamp** tính bằng ms kể từ một **epoch tùy chọn** (Twitter dùng mốc tháng 11/2010) thay vì 1970, để kéo dài tuổi thọ: 2^41 ms ≈ 69,7 năm.
- **10 bit worker id**: tối đa 1024 máy sinh ID (Twitter chia thành 5 bit datacenter + 5 bit worker).
- **12 bit sequence**: tối đa 4096 ID mỗi ms trên mỗi worker, tức khoảng 4 triệu ID/giây/worker.
- Vì timestamp nằm ở các bit cao, ID **gần như tăng theo thời gian** ("k-sorted": các ID sinh ở các máy khác nhau trong cùng khoảng thời gian có thể đan xen, nhưng sắp xếp theo ID xấp xỉ sắp xếp theo thời gian).

Hai vấn đề thật sự khó, cũng là câu hỏi follow-up chắc chắn gặp:
1. **Cấp worker id**: nếu hai process dùng cùng worker id, chúng sinh ra ID **trùng**. Worker id phải duy nhất, và đây chính là bài toán "chiếm slot" ở Phần 4: chiếm `slot:worker-N` bằng lease, lấy N làm worker id; hoặc lấy ordinal của StatefulSet; hoặc cấp qua ZooKeeper (Twitter ban đầu dùng ZooKeeper cho việc này). Và cũng giống Phần 4, nếu lease bị cướp khi process cũ còn sống, hai process cùng worker id trong một khoảng thời gian là sinh ID trùng.
2. **Đồng hồ đi lùi**: NTP chỉnh giờ lùi 50 ms. Nếu generator cứ thế sinh tiếp, nó sẽ lặp lại đúng các (timestamp, sequence) đã dùng, ra ID **trùng**. Cách xử lý: nhớ timestamp cuối cùng đã dùng; nếu giờ hiện tại nhỏ hơn thì chờ cho tới khi đồng hồ vượt qua (nếu lùi ít) hoặc từ chối sinh ID (nếu lùi nhiều).

```java
/**
 * Snowflake ID generator: 41 bit thời gian | 10 bit worker | 12 bit sequence.
 * Thread-safe bằng synchronized: đủ nhanh (hàng triệu ID/giây) vì đoạn găng cực ngắn.
 */
public final class SnowflakeIdGenerator {
    private static final long CUSTOM_EPOCH = 1_704_067_200_000L;   // 2024-01-01T00:00:00Z
    private static final int WORKER_BITS = 10;
    private static final int SEQUENCE_BITS = 12;
    private static final long MAX_WORKER_ID = (1L << WORKER_BITS) - 1;    // 1023
    private static final long SEQUENCE_MASK = (1L << SEQUENCE_BITS) - 1;  // 4095
    private static final long MAX_BACKWARD_MS = 5;                        // lùi tối đa 5ms thì chờ, quá thì báo lỗi

    private final long workerId;
    private long lastTimestamp = -1L;
    private long sequence = 0L;

    public SnowflakeIdGenerator(long workerId) {
        if (workerId < 0 || workerId > MAX_WORKER_ID) {
            throw new IllegalArgumentException("workerId phải trong [0, " + MAX_WORKER_ID + "]");
        }
        this.workerId = workerId;
    }

    public synchronized long nextId() {
        long now = currentMillis();

        if (now < lastTimestamp) {                         // đồng hồ đi lùi
            long drift = lastTimestamp - now;
            if (drift > MAX_BACKWARD_MS) {
                throw new IllegalStateException("Đồng hồ lùi " + drift + "ms, từ chối sinh ID để tránh trùng");
            }
            now = waitUntil(lastTimestamp);                // lùi ít: chờ đồng hồ đuổi kịp
        }

        if (now == lastTimestamp) {
            sequence = (sequence + 1) & SEQUENCE_MASK;
            if (sequence == 0) {                           // đã dùng hết 4096 số trong ms này
                now = waitUntil(lastTimestamp + 1);        // chờ sang ms tiếp theo
            }
        } else {
            sequence = 0;                                  // ms mới: reset sequence
        }

        lastTimestamp = now;
        return ((now - CUSTOM_EPOCH) << (WORKER_BITS + SEQUENCE_BITS))
                | (workerId << SEQUENCE_BITS)
                | sequence;
    }

    private long waitUntil(long target) {
        long now = currentMillis();
        while (now < target) {
            Thread.onSpinWait();                           // gợi ý CPU rằng ta đang busy-wait
            now = currentMillis();
        }
        return now;
    }

    private static long currentMillis() { return System.currentTimeMillis(); }
}
```

Giải thích:
- Ở đây buộc phải dùng `currentTimeMillis` (giờ treo tường) vì ID cần mang ý nghĩa thời gian thật; chính vì vậy mới phải tự phòng đồng hồ lùi.
- Generator chỉ nhớ `lastTimestamp` trong RAM. Nếu process **restart** đúng lúc đồng hồ vừa bị chỉnh lùi, nó không biết thời điểm cũ. Phòng thủ: khi khởi động, chờ một khoảng nhỏ, hoặc lưu "timestamp cao nhất đã dùng" định kỳ ra ngoài và không sinh ID trước mốc đó.
- Reset `sequence = 0` ở mỗi ms mới làm phần lớn ID có sequence 0; nếu dùng `id % số_shard` để chia dữ liệu thì phân bố sẽ lệch. Một số cài đặt bắt đầu sequence ở giá trị ngẫu nhiên vì lý do này.

**Ai đang dùng**:
- **Discord** dùng định dạng Snowflake cho mọi ID (user, channel, message), với epoch là giây đầu tiên của năm 2015; tài liệu API của họ mô tả 42 bit timestamp, 5 bit worker id nội bộ, 5 bit process id nội bộ và 12 bit increment.
- **Instagram** (bài "Sharding & IDs at Instagram", 2012): ID 64 bit gồm 41 bit thời gian (ms từ epoch riêng), **13 bit logical shard id** và 10 bit sequence (lấy từ sequence tự tăng của PostgreSQL rồi mod 1024). ID được sinh **ngay trong PostgreSQL** bằng một hàm PL/pgSQL trên từng schema (mỗi schema là một logical shard), nên không cần dịch vụ sinh ID riêng. Điểm hay: shard id nằm trong ID, nhìn ID là biết dữ liệu ở shard nào.

### 6.4. ID nhúng ngày và chỉ số instance: dễ đọc nhưng có giới hạn cứng

Một kiểu ID gặp nhiều trong hệ tài chính nội bộ là số **thập phân** đọc được bằng mắt, nhúng ngày giao dịch và chỉ số instance, ví dụ:

```
id = yyMMdd × 10^7 + counter × 10 + instanceIndex
```

Với ngày 09/12/2026, instance 3, counter 1234: `261209 × 10^7 + 1234 × 10 + 3 = 2612090012343`.

Đọc từ trái sang: `261209` là ngày, `001234` là counter, chữ số cuối `3` là instance. Mỗi instance tự tăng `counter` trong RAM (reset về 0 mỗi ngày), không cần phối hợp, vì chữ số cuối đã khác nhau giữa các instance.

Ưu điểm: nhân viên vận hành nhìn số lệnh là biết ngày và instance nào sinh ra, tra log rất nhanh; số vẫn vừa trong `long` (giá trị lớn nhất cỡ 10^13).

Giới hạn cứng phải nêu ra được:
- **Số instance tối đa = 10** (chỉ có một chữ số cho `instanceIndex`). Instance thứ 11 không có chỗ. Muốn thêm phải đổi định dạng (dành 2 chữ số), mà đổi định dạng ID là việc rất đau khi đã có dữ liệu.
- **Số ID mỗi ngày mỗi instance < 10^6**: `counter × 10` phải nhỏ hơn 10^7, tức counter tối đa 999.999. Vượt quá, counter tràn sang phần ngày và sinh ra ID của "ngày khác", có thể trùng. Generator phải chặn cứng ở 999.999 và báo lỗi.
- **Counter nằm trong RAM**: restart giữa ngày thì phải khôi phục counter (lưu định kỳ, hoặc khi khởi động `SELECT max(id)` của ngày hôm nay với instance của mình). Quên bước này là sinh ID trùng.
- **`instanceIndex` phải duy nhất**: lại là bài toán chiếm slot ở Phần 4. Hai process cùng nghĩ mình là instance 3 là trùng ID.
- **"Ngày" theo múi giờ nào và chuyển ngày lúc nào**: hệ chứng khoán có thể dùng "ngày giao dịch" chứ không phải ngày lịch; lệnh đặt lúc 23:59:59 và 00:00:01 thuộc hai ngày; đồng hồ lệch giữa các instance làm instance này đã sang ngày mới còn instance kia chưa.
- **Thứ tự**: ID tăng theo ngày, nhưng trong một ngày thì chỉ tăng theo từng instance, không tăng toàn cục.

### 6.5. DB sequence với hi/lo và pooled optimizer

Nếu vẫn muốn ID từ DB nhưng tránh round-trip mỗi lần sinh, dùng kỹ thuật **cấp phát theo dải**:
- **Hi/lo**: lấy một giá trị `hi` từ DB, tự sinh trong RAM các ID `hi × blockSize + lo` với `lo` từ 0 đến blockSize-1. Hết dải mới lấy `hi` tiếp theo.
- **Pooled optimizer** (mặc định của Hibernate khi `allocationSize > 1`): sequence trong DB tăng mỗi lần đúng bằng `allocationSize` (ví dụ 50), giá trị lấy về chính là biên của dải. Ưu điểm hơn hi/lo: hệ thống khác (script SQL, service khác) dùng thẳng `nextval` cũng không gây trùng. Chi tiết và cấu hình đã có ở [07-data-access/01-jpa-hibernate.md, mục 9.4](../07-data-access/01-jpa-hibernate.md#94-sequence--pooled-optimizer).

Với nhiều instance, mỗi instance giữ một dải riêng, nên ID **không tăng toàn cục theo thời gian** (instance 1 đang phát 101–150, instance 2 đang phát 151–200) và có khoảng trống khi restart. Đổi lại, chỉ cần DB, không cần cấp worker id, và DB đảm bảo không trùng.

### 6.6. Tóm tắt lựa chọn

| Cách | Kích thước | Cần phối hợp? | Sắp theo thời gian | Rủi ro chính |
|---|---|---|---|---|
| UUIDv4 | 128 bit | Không | Không | Phân mảnh index B-tree, to |
| UUIDv7 / ULID | 128 bit | Không | Gần đúng (theo ms) | To hơn 64 bit |
| Snowflake | 64 bit | Cấp worker id một lần | Gần đúng (k-sorted) | Trùng worker id, đồng hồ lùi |
| Nhúng ngày + instance | 64 bit (thập phân) | Cấp instance index | Theo ngày | Tối đa 10 instance, < 10^6 ID/ngày, khôi phục counter |
| DB sequence + pooled | 64 bit | Có (DB), mỗi dải một lần | Không toàn cục | Phụ thuộc DB, có khoảng trống |

> **Khi phỏng vấn, trả lời gọn như sau:** *"UUIDv4 sinh ở đâu cũng được nhưng ngẫu nhiên nên làm phân mảnh index B-tree; UUIDv7 hoặc ULID đặt timestamp ms ở đầu nên chèn gần tuần tự mà vẫn không cần phối hợp. Khi cần 64 bit tôi dùng Snowflake: 41 bit ms từ epoch riêng, 10 bit worker id, 12 bit sequence; hai điểm khó là cấp worker id duy nhất, thường bằng lease hoặc ordinal của StatefulSet, và đồng hồ đi lùi thì phải chờ hoặc từ chối sinh. ID nhúng ngày và instance index dễ đọc nhưng giới hạn cứng số instance và số ID mỗi ngày, lại phải khôi phục counter khi restart. Nếu chỉ cần DB thì sequence với pooled optimizer của Hibernate giảm round-trip mà DB vẫn đảm bảo không trùng."*

---

## Phần 7: Giữ thứ tự sự kiện, xử lý sự kiện trùng và đến muộn

### 7.1. Bài toán: execution report đến không theo thứ tự

Một lệnh mua 1.000 cổ phiếu được sàn khớp làm ba lần. Sàn gửi về ba **execution report** (báo cáo khớp lệnh), mỗi report mang **khối lượng khớp lũy kế** (cumulative quantity, `cumQty`):

```
Report #1: khớp 300, cumQty = 300
Report #2: khớp 500, cumQty = 800
Report #3: khớp 200, cumQty = 1000  (lệnh khớp hết, trạng thái FILLED)
```

Hệ thống nhận report qua nhiều đường (một gateway retry, hoặc một consumer bị rebalance và xử lý lại), và thực tế thứ tự đến là: #1, #3, #2, rồi #2 lần nữa (trùng).

Code ngây thơ:

```java
// SAI: ghi đè trạng thái bằng report vừa nhận
order.setCumQty(report.cumQty());
order.setStatus(report.status());
```

Kết quả sau khi xử lý #2 đến muộn: `cumQty = 800`, `status = PARTIALLY_FILLED`, trong khi thực tế lệnh đã khớp hết. Khách thấy lệnh "còn 200 chưa khớp", có thể đặt thêm lệnh, và đối soát cuối ngày lệch. Nếu code còn **cộng dồn** `filled += report.lastQty()` thì report trùng làm khối lượng khớp bị đếm hai lần.

### 7.2. Giải pháp 1: dùng giá trị tích lũy đơn điệu để nhận ra bản cũ

Quan sát: `cumQty` của một lệnh **chỉ có thể tăng** (một lệnh không thể "khớp ngược"). Một giá trị như vậy gọi là **đơn điệu** (monotonic). Với giá trị đơn điệu, quy tắc xử lý rất đơn giản: **chỉ chấp nhận report có `cumQty` lớn hơn giá trị hiện tại; nhỏ hơn hoặc bằng thì là report cũ hoặc trùng, bỏ qua**.

Quy tắc này giải quyết cả hai vấn đề cùng lúc:
- Report đến muộn (#2 với 800 sau #3 với 1000): 800 < 1000, bỏ qua.
- Report trùng (#2 lần hai): 800 < 1000 (hoặc = 800 nếu chưa có #3), bỏ qua. Xử lý trở nên **idempotent**.

Và nó phải được kiểm tra **nguyên tử tại storage**, giống hệt atomic conditional update ở Phần 1:

```java
@Repository
public class OrderFillRepository {
    private final JdbcTemplate jdbc;
    public OrderFillRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    /** @return true nếu report được áp dụng, false nếu là bản cũ/trùng */
    public boolean applyExecution(String orderId, long cumQty, BigDecimal avgPx, String status) {
        int rows = jdbc.update("""
                UPDATE orders
                SET    cum_qty = ?, avg_px = ?, status = ?
                WHERE  order_id = ? AND cum_qty < ?
                """, cumQty, avgPx, status, orderId, cumQty);
        return rows == 1;
    }
}
```

Lưu ý: **không** cộng dồn `lastQty` (khối lượng của riêng lần khớp này), mà ghi thẳng giá trị lũy kế. Cộng dồn đòi hỏi biết chính xác report nào đã xử lý; ghi giá trị lũy kế với điều kiện "lớn hơn" thì tự nhiên idempotent. Một trường hợp biên: report hủy lệnh (CANCELED) có thể đến với `cumQty` bằng giá trị hiện tại; khi đó cần thêm quy tắc chuyển trạng thái (ví dụ cho phép `cum_qty = ?` nếu trạng thái mới là trạng thái kết thúc hợp lệ).

### 7.3. Giải pháp 2: sequence number theo aggregate

Không phải lúc nào cũng có sẵn một giá trị đơn điệu trong nghiệp vụ. Cách tổng quát: **người phát sinh sự kiện** gắn cho mỗi sự kiện một **số thứ tự theo aggregate** (aggregate là thực thể nghiệp vụ mà sự kiện thuộc về, ví dụ một lệnh, một tài khoản): sự kiện thứ 1, 2, 3... của lệnh X.

Bên nhận lưu `last_applied_seq` cho mỗi aggregate và:
- Nhận `seq = last + 1`: áp dụng, tăng `last`.
- Nhận `seq <= last`: trùng hoặc cũ, bỏ qua.
- Nhận `seq > last + 1`: **có khoảng trống** (thiếu sự kiện ở giữa). Tùy nghiệp vụ: đệm lại chờ sự kiện thiếu (kèm timeout), hoặc chủ động gọi API lấy lại trạng thái đầy đủ ("resync").

Sequence number dễ sinh nhất khi người phát sinh là **single-writer** của aggregate đó (Phần 3): một thread duy nhất xử lý lệnh X thì chỉ cần `++seq` trong RAM. Nếu nhiều instance cùng phát sinh sự kiện cho X, việc đánh số lại trở thành bài toán đồng thuận. Đây là một lý do nữa khiến single-writer và partitioning thường đi cùng nhau.

Event sourcing dùng đúng cơ chế này khi ghi: bảng event có ràng buộc `UNIQUE(aggregate_id, version)`; hai writer cùng ghi version 6 cho một aggregate thì một bên vi phạm unique constraint, chính là optimistic concurrency.

### 7.4. Version vector: khi có nhiều nơi cùng ghi

Khi một dữ liệu được ghi ở **nhiều nơi độc lập** (nhiều datacenter, nhiều replica cùng nhận ghi như Dynamo), một số đếm duy nhất không đủ để biết bản nào mới hơn. **Version vector** (hay vector clock) lưu một bộ đếm cho **mỗi** nơi ghi, ví dụ `{DC1: 3, DC2: 1}`. So sánh hai vector:
- Mọi thành phần của A ≤ của B: A cũ hơn B, có thể bỏ A.
- Có thành phần A lớn hơn và có thành phần B lớn hơn: hai bản **đồng thời** (concurrent), xung đột thật, phải hợp nhất bằng logic nghiệp vụ (hoặc chấp nhận "last write wins" và mất dữ liệu).

Bài báo Dynamo mô tả việc dùng vector clock để phát hiện các phiên bản xung đột và để ứng dụng tự hòa giải (ví dụ hợp nhất giỏ hàng). Trong phần lớn hệ thống nghiệp vụ, cách tốt hơn là **tránh** nhiều nơi cùng ghi một aggregate (single-writer theo partition) để chỉ cần một sequence number.

### 7.5. Trade-off

- Sequence theo aggregate đòi hỏi bên phát sinh đánh số đúng, và bên nhận lưu state cho mỗi aggregate.
- Đệm chờ sự kiện thiếu làm tăng độ trễ và bộ nhớ; resync thì cần API trả trạng thái đầy đủ.
- "Last write wins" theo timestamp nghe tiện nhưng phụ thuộc đồng hồ (lại là lệch giờ ở Phần 4.4) và âm thầm làm mất cập nhật.

### 7.6. Ai đang dùng

- Giao thức FIX dùng `MsgSeqNum` ở tầng session để phát hiện thiếu/trùng message và yêu cầu gửi lại (`ResendRequest`); ở tầng nghiệp vụ, execution report mang `CumQty` và `LeavesQty`.
- Kafka đảm bảo thứ tự theo partition và gán offset tăng dần; idempotent producer dùng sequence number theo (producer id, partition) để broker loại bỏ bản gửi trùng.
- Amazon Dynamo (2007) dùng vector clock; các hệ event store dùng version theo stream.

> **Khi phỏng vấn, trả lời gọn như sau:** *"Sự kiện trùng và đến muộn là chắc chắn xảy ra, nên tôi không ghi đè trạng thái theo sự kiện vừa đến. Nếu nghiệp vụ có giá trị đơn điệu như khối lượng khớp lũy kế, tôi ghi bằng `UPDATE ... WHERE cum_qty < ?` để bản cũ và bản trùng tự bị bỏ qua, và ghi giá trị lũy kế chứ không cộng dồn. Nếu không, bên phát sinh gắn sequence number theo aggregate, bên nhận giữ `last_applied_seq`: nhỏ hơn thì bỏ, nhảy cóc thì đệm hoặc resync. Sequence dễ sinh nhất khi aggregate có một writer duy nhất; khi nhiều nơi cùng ghi mới cần version vector như Dynamo."*

---

## Phần 8: Case study từ các hệ thống thật

Phần này gom lại các ví dụ có thật, kiểm chứng được qua tài liệu công khai, để bạn trích dẫn khi phỏng vấn. Hãy nói "theo bài viết/bài báo X" thay vì khẳng định chi tiết nội bộ mà bạn không chắc.

### 8.1. LMAX Exchange: single-writer và Disruptor

LMAX là một sàn giao dịch tài chính ở London. Bài "The LMAX Architecture" của Martin Fowler (2011) mô tả: toàn bộ logic nghiệp vụ chạy trong **Business Logic Processor** trên **một thread**, mọi state ở RAM, không dùng DB trong đường xử lý nóng; hệ thống xử lý khoảng 6 triệu lệnh/giây trên một thread. Đầu vào được ghi journal và sao chép sang máy dự phòng trước khi xử lý, nên khi sập có thể replay. Giao tiếp giữa các giai đoạn dùng **Disruptor**, ring buffer không lock mà LMAX open-source. Bài học: một thread làm việc thuần trong RAM, không tranh chấp, nhanh hơn nhiều thread tranh nhau lock.

### 8.2. Twitter Snowflake, Instagram, Discord: ID 64 bit theo thời gian

Đã trình bày ở Phần 6.3. Điểm chung: timestamp ở bit cao để ID gần như sắp theo thời gian, phần định danh máy/shard ở giữa, sequence ở cuối. Instagram đáng chú ý vì sinh ID **ngay trong PostgreSQL** và nhúng logical shard id vào ID, nên định tuyến truy vấn theo ID không cần tra bảng.

### 8.3. Kubernetes leader election và Google Chubby: lease và fencing

Kubernetes dùng object `Lease` để bầu leader cho các thành phần control plane, và tài liệu client-go thừa nhận nó không cung cấp fencing. Chubby (Google, 2006) là dịch vụ khóa dựa trên Paxos, cung cấp **sequencer** (đúng bản chất fencing token) và **lock-delay** cho các server không kiểm tra sequencer. Bài học: ngay cả các hệ thống được thiết kế cẩn thận nhất cũng tách bạch "ai là leader" (lease) với "chặn leader cũ ghi" (fencing).

### 8.4. Microsoft Orleans: virtual actor

Orleans (Microsoft Research, được dùng cho các dịch vụ cloud của **Halo 4** và các bản Halo sau) giới thiệu **virtual actor**: actor (gọi là **grain**) luôn "tồn tại" về mặt logic; runtime tự kích hoạt nó trên một server khi có request và hủy kích hoạt khi rảnh. Lập trình viên không phải tự viết partition affinity hay failover: runtime định tuyến mọi lời gọi tới grain X về **một activation** duy nhất, và grain mặc định xử lý từng request một nên không cần lock.

Chi tiết đáng nói ở level Senior: Orleans đảm bảo "một activation" trong điều kiện bình thường, nhưng khi có sự cố thành viên cluster thì có thể tạm thời tồn tại hai activation của cùng grain. Vì vậy grain persistence dùng **ETag** (optimistic concurrency) khi ghi state: activation "thừa" ghi với ETag cũ sẽ bị từ chối (`InconsistentStateException`). Một lần nữa: single-writer cho hiệu năng, kiểm tra ở storage cho đúng đắn.

### 8.5. Akka tại PayPal

Lightbend công bố case study PayPal xây dựng **squbs** (framework trên Akka, đã open-source) và xử lý hơn 1 tỷ giao dịch/ngày chỉ với 8 VM, nhờ chuyển từ mô hình thread-per-request sang actor và Akka Streams có back-pressure. Con số do Lightbend/PayPal công bố (khoảng 2016–2017); hãy trích dẫn như vậy.

### 8.6. Amazon Dynamo: consistent hashing và vector clock

Bài báo "Dynamo: Amazon's Highly Available Key-value Store" (SOSP 2007) phân vùng dữ liệu bằng **consistent hashing với virtual node**, sao chép mỗi key lên N node kế tiếp trên ring (preference list), và dùng **vector clock** để phát hiện phiên bản xung đột. Lưu ý: DynamoDB (dịch vụ AWS ngày nay) là hệ thống khác, kế thừa ý tưởng nhưng kiến trúc khác bài báo; khi phỏng vấn nên nói "bài báo Dynamo" cho chính xác.

### 8.7. Bảng tổng hợp

| Hệ thống | Kỹ thuật chính trong file này |
|---|---|
| LMAX | Single-writer, state trong RAM, journal + replay, Disruptor |
| Twitter Snowflake / Discord / Instagram | ID 64 bit theo thời gian, worker/shard id trong ID |
| Kubernetes, Chubby, ZooKeeper, etcd | Lease, leader election, (Chubby/ZK/etcd) số tăng dần dùng làm fencing |
| Kafka | Partition key, rebalance, producer epoch (fencing), sequence chống trùng |
| Orleans, Akka | Actor/virtual actor, single-writer theo entity, ETag khi ghi |
| Dynamo, Cassandra | Consistent hashing + virtual node, vector clock (Dynamo) |

---

## Góc nhìn từ .NET

| Khái niệm Java/Spring | Tương đương .NET | Ghi chú |
|---|---|---|
| `synchronized`, `ReentrantLock` | `lock`, `Monitor`, `SemaphoreSlim` | Cả hai chỉ có tác dụng trong một process |
| `@Version` + `ObjectOptimisticLockingFailureException` | `[Timestamp] byte[] RowVersion` / `[ConcurrencyCheck]` + `DbUpdateConcurrencyException` | Cùng cơ chế `WHERE version = ?` |
| `@Lock(PESSIMISTIC_WRITE)` | `FromSqlRaw("... FOR UPDATE")` hoặc hint `UPDLOCK` trên SQL Server | EF Core không có annotation lock bi quan dựng sẵn |
| `@Modifying @Query("update ... where balance >= ?")` | `ExecuteUpdateAsync` (EF Core 7+) với `Where` | Kiểm tra số dòng trả về |
| Keyed single-writer bằng `ThreadPoolExecutor` 1 thread | `System.Threading.Channels` (một `Channel<T>` + một consumer task cho mỗi worker), TPL Dataflow `ActionBlock` | `BoundedChannelOptions` cho back-pressure |
| Akka | Akka.NET, **Orleans** | Orleans: virtual actor, grain mặc định không reentrant |
| Redisson / ShedLock | `RedLock.net`, `DistributedLock` (Medallion) | Cùng giới hạn: cần fencing để đúng đắn |
| `String.hashCode()` ổn định | `string.GetHashCode()` **ngẫu nhiên theo process** | .NET không được dùng `GetHashCode` để phân vùng |
| `UUID.randomUUID()` (v4), UUIDv7 qua thư viện/Hibernate | `Guid.NewGuid()` (v4), `Guid.CreateVersion7()` (.NET 9+) | SQL Server sắp `uniqueidentifier` theo thứ tự byte riêng |
| `LockRegistryLeaderInitiator`, Spring Cloud Kubernetes leader | Tự dùng `KubernetesClient` với Lease, hoặc thư viện leader election cộng đồng | .NET không có abstraction leader chuẩn trong framework |

Điểm khác đáng nhớ: Orleans là trường hợp hiếm mà hệ sinh thái .NET đi trước. Nếu bạn đã quen grain của Orleans, thì Akka Cluster Sharding phía JVM là thứ gần nhất, nhưng Akka yêu cầu bạn tự cấu hình sharding và split brain resolver, còn Orleans ẩn đi nhiều hơn. Từ năm 2022 Akka chuyển sang giấy phép Business Source License (BSL); bản fork mã nguồn mở là **Apache Pekko**.

---

## Câu hỏi phỏng vấn thường gặp

### Cơ bản

**Q1. Vì sao `synchronized` không chống được race khi service chạy nhiều instance?**
<details><summary>Đáp án</summary>

`synchronized` khóa trên monitor của một object trong heap của **một JVM**. Hai instance là hai process trên hai máy, không chia sẻ heap, nên mỗi instance có khóa riêng và không chặn được nhau.

Muốn chặn giữa các instance, trọng tài phải nằm ở chỗ chung: DB (row lock, điều kiện nguyên tử, version), hoặc hệ phối hợp (Redis, ZooKeeper, etcd), hoặc thiết kế để mỗi key chỉ do một instance xử lý (partitioning). Xem Phần 1.1.

Điểm cộng: nói thêm rằng ngay cả trong một instance, `synchronized` trên `this` không bảo vệ được dữ liệu nếu có luồng khác sửa dữ liệu đó mà không lấy cùng khóa.

</details>

**Q2. Atomic conditional update là gì, tại sao nó tốt hơn đọc-kiểm tra-ghi?**
<details><summary>Đáp án</summary>

Là gộp điều kiện nghiệp vụ vào chính câu UPDATE: `UPDATE account SET balance = balance - ? WHERE id = ? AND balance >= ?`, rồi kiểm tra số dòng bị ảnh hưởng (1 là thành công, 0 là không đủ). DB đánh giá điều kiện trên giá trị hiện tại và ghi trong cùng một thao tác nguyên tử, nên không có khe hở giữa kiểm tra và ghi.

So với đọc-kiểm tra-ghi: không lost update, không cần `FOR UPDATE` giữ khóa suốt transaction, không cần retry như `@Version`. Giới hạn là chỉ dùng được khi quy tắc gói được vào điều kiện trên một dòng. Xem Phần 1.4.

Điểm cộng: nhắc `@Modifying(clearAutomatically = true)` vì entity trong persistence context đã cũ sau câu update.

</details>

**Q3. Vì sao `Math.abs(key.hashCode()) % n` là bug?**
<details><summary>Đáp án</summary>

Vì `Math.abs(Integer.MIN_VALUE)` trả về chính `Integer.MIN_VALUE` (không có số đối dương trong miền `int`), nên kết quả modulo có thể âm và gây `IndexOutOfBoundsException`. Ví dụ `"polygenelubricants".hashCode()` bằng đúng `Integer.MIN_VALUE`. Dùng `Math.floorMod(hash, n)` luôn trả về giá trị trong `[0, n)`.

Ngoài ra `hashCode()` phải ổn định giữa các JVM: `String`, `Long` thì ổn định, còn `Object` mặc định và `Enum` thì không; `record` không đặc tả thuật toán. An toàn nhất là hash bytes của key bằng Murmur3. Xem Phần 2.2.

Điểm cộng: nói thêm hash modulo làm khoảng N/(N+1) key đổi chỗ khi thêm instance, nên cần consistent hashing.

</details>

**Q4. Sinh ID bằng UUIDv4 có vấn đề gì? UUIDv7 khác gì?**
<details><summary>Đáp án</summary>

UUIDv4 ngẫu nhiên hoàn toàn, nên mỗi lần insert rơi vào vị trí bất kỳ trong index B-tree: page split, trang lấp nửa, cần giữ cả index trong RAM, insert chậm dần khi bảng lớn; lại 128 bit làm mọi secondary index to hơn.

UUIDv7 (RFC 9562) đặt 48 bit timestamp ms ở đầu, nên ID sau lớn hơn ID trước (theo ms), chèn gần như tuần tự, vẫn sinh độc lập không cần phối hợp. ULID là định dạng cùng ý tưởng. Xem Phần 6.2.

Điểm cộng: nhắc Hibernate có `UuidGenerator.Style.VERSION_7`, PostgreSQL 18 có `uuidv7()`, .NET 9 có `Guid.CreateVersion7()`.

</details>

### Trung cấp

**Q5. So sánh optimistic locking, pessimistic locking và partitioning cho một ví merchant nhận 2.000 giao dịch/giây.**
<details><summary>Đáp án</summary>

Optimistic: với 2.000 giao dịch/giây vào một dòng, xung đột gần như mọi lần, retry chồng retry, throughput sụp. Pessimistic `FOR UPDATE`: đúng, nhưng mọi giao dịch xếp hàng trên một row lock, throughput bị chặn ở 1/(thời gian transaction), và giữ connection lâu. Atomic conditional update tốt hơn cả hai vì thời gian giữ khóa cực ngắn, nhưng vẫn là một dòng nóng.

Partitioning + single-writer: mọi giao dịch của ví đó về một instance, một thread, số dư trong RAM, ghi journal/batch xuống DB. Không tranh chấp, throughput cao nhất, nhưng phải giải quyết failover và độ bền. Một lựa chọn trung gian cho dòng nóng là chia số dư thành nhiều sub-account (bucket) và gom định kỳ. Xem Phần 1.7 và 3.

Điểm cộng: nhận ra rằng với ghi có (nhận tiền) thì không cần kiểm tra số dư, có thể ghi ledger append-only và tính tổng sau; chỉ ghi nợ mới cần kiểm tra.

</details>

**Q6. Consistent hashing giải quyết vấn đề gì? Virtual node để làm gì?**
<details><summary>Đáp án</summary>

Hash modulo làm gần như mọi key đổi chỗ khi số instance thay đổi. Consistent hashing đặt cả instance và key lên một vòng hash; key thuộc instance đầu tiên theo chiều kim đồng hồ. Thêm/bớt instance chỉ ảnh hưởng các key trong cung kề nó, trung bình khoảng 1/N số key.

Virtual node: mỗi instance được đặt nhiều điểm trên vòng để các cung đều nhau (tránh một instance ôm phần lớn key) và khi một instance chết thì tải của nó chia cho nhiều instance thay vì đổ hết sang một hàng xóm. Cài bằng `TreeMap.ceilingEntry`. Rendezvous hashing là phương án thay thế O(N), đơn giản, không cần vnode. Xem Phần 2.3–2.4.

Điểm cộng: trích dẫn bài báo Dynamo và Cassandra `num_tokens`.

</details>

**Q7. Cài đặt keyed single-writer executor thế nào? Có những bẫy gì?**
<details><summary>Đáp án</summary>

N worker, mỗi worker là `ThreadPoolExecutor` 1 thread với `ArrayBlockingQueue` có giới hạn; key được gán vào worker bằng `ConcurrentHashMap.computeIfAbsent` (hoặc `floorMod(stableHash, N)`), mọi tác vụ của key được submit vào worker đó và trả `CompletableFuture`.

Bẫy: (1) head-of-line blocking khi một tác vụ chậm chặn các key khác chung worker; (2) luồng HTTP nào đó sửa state trực tiếp với `synchronized` riêng thì vẫn race với worker; (3) gán key bằng `get` rồi `put` thì hai thread có thể gán một key vào hai worker; (4) hàng đợi không giới hạn thì OOM khi quá tải; (5) state trong RAM cần journal + snapshot. Xem Phần 3.3–3.4.

Điểm cộng: liên hệ LMAX, Kafka Streams task và actor mailbox.

</details>

**Q8. Fencing token là gì? Cho ví dụ cài bằng DB.**
<details><summary>Đáp án</summary>

Là số tăng nghiêm ngặt mà hệ cấp lease/khóa trả về mỗi lần cấp. Client gửi kèm khi ghi; storage nhớ token lớn nhất đã thấy và từ chối token nhỏ hơn. Nhờ kiểm tra diễn ra nguyên tử tại storage, process cũ bị GC pause tỉnh dậy ghi bằng token cũ sẽ bị chặn, dù nó không biết mình đã mất lease.

DB: khi chiếm slot, `UPDATE slot_lease SET owner = ?, fencing_token = fencing_token + 1 ... RETURNING fencing_token`; khi ghi dữ liệu, `UPDATE account_position SET ..., last_fencing_token = ? WHERE account_id = ? AND last_fencing_token <= ?`, 0 dòng nghĩa là mình là zombie. Xem Phần 5.2–5.3.

Điểm cộng: nhắc Kafka producer epoch (`ProducerFencedException`), zxid của ZooKeeper, revision của etcd, sequencer của Chubby đều là fencing token.

</details>

**Q9. Snowflake ID gồm những gì? Xử lý đồng hồ đi lùi thế nào?**
<details><summary>Đáp án</summary>

64 bit: 1 bit dấu, 41 bit ms từ epoch riêng (khoảng 69 năm), 10 bit worker id (1024 worker), 12 bit sequence (4096 ID/ms/worker). ID gần như sắp theo thời gian.

Đồng hồ lùi: generator nhớ `lastTimestamp`; nếu giờ hiện tại nhỏ hơn thì lùi ít (vài ms) chờ cho đồng hồ vượt qua, lùi nhiều thì ném lỗi chứ không sinh ID, vì sinh tiếp sẽ lặp lại (timestamp, sequence) đã dùng. Hết 4096 sequence trong một ms thì chờ sang ms sau. Worker id phải duy nhất, cấp bằng lease, ZooKeeper hoặc ordinal StatefulSet. Xem Phần 6.3.

Điểm cộng: chỉ ra restart đúng lúc đồng hồ lùi làm mất `lastTimestamp`, và trùng worker id do split-brain cũng sinh ID trùng.

</details>

### Senior

**Q10. Thiết kế: hệ nhận lệnh chứng khoán 6 instance, giữ sức mua của mỗi tài khoản trong RAM. Làm sao đảm bảo mỗi tài khoản chỉ được xử lý ở một nơi, và failover khi một instance chết?**
<details><summary>Đáp án</summary>

Định tuyến: lệnh vào Kafka với key = accountId, hoặc gateway tra bảng gán `accountId → worker-N` (Redis `SETNX` + cache RAM). Trong instance, keyed single-writer executor để mỗi tài khoản chạy trên một thread, không lock, giữ thứ tự.

Danh tính: 6 slot logic `worker-0..5`, process chiếm slot bằng lease (`SET NX PX` + gia hạn bằng Lua, hoặc Kubernetes Lease, hoặc StatefulSet ordinal). Mỗi slot gắn với partition Kafka, snapshot, `transactional.id`, instance index sinh ID. Instance chết thì process dự phòng chiếm slot, nạp snapshot, replay từ offset, bảng gán không đổi.

Đúng đắn: lease có thể bị vi phạm khi GC pause, nên mọi ghi ra ngoài phải fencing: Kafka producer epoch qua `transactional.id` cố định theo slot, DB ghi kèm `fencing_token`. Mỗi worker tự từ chối key không thuộc mình, tự rút lui khi không gia hạn được lease. Theo dõi: lag theo worker, thời gian failover, số lần bị fence. Xem Phần 2–5.

Điểm cộng: nêu hot account (market maker) cần worker riêng, và chuyển tiền giữa hai tài khoản khác worker cần saga.

</details>

**Q11. Đồng nghiệp đề xuất dùng Redisson lock để đảm bảo chỉ một instance trừ số dư của mỗi tài khoản. Bạn phản biện thế nào?**
<details><summary>Đáp án</summary>

Thứ nhất, số dư nằm trong DB, nên DB đã là trọng tài tốt hơn: atomic conditional update đúng tuyệt đối, ít round-trip hơn (không phải lấy/nhả khóa ở Redis) và không phụ thuộc thêm một hệ thống.

Thứ hai, Redis lock dựa trên lease: GC pause dài hơn thời hạn (watchdog cũng bị dừng) hoặc failover master-replica bất đồng bộ có thể làm hai instance cùng giữ khóa. Nếu sai nghĩa là mất tiền, lock "trơn" không đủ; phải có điều kiện ở storage (fencing token hoặc chính điều kiện `balance >= ?`). Mà đã có điều kiện ở storage thì lock chỉ còn tác dụng giảm xung đột.

Khi nào chấp nhận Redisson: tài nguyên ngoài DB (gọi API đối tác), mục tiêu là hiệu quả. Xem Phần 1.5 và 5.

Điểm cộng: tóm tắt đúng tranh luận Redlock (Kleppmann: không fencing, phụ thuộc giả định thời gian; antirez: hệ thống gần đồng bộ là giả định hợp lý).

</details>

**Q12. Thiết kế số hiệu lệnh: nhân viên cần đọc được ngày và instance, hệ có 4 instance, mỗi ngày tối đa 2 triệu lệnh. Đề xuất `yyMMdd × 10^7 + counter × 10 + instanceIndex` có ổn không?**
<details><summary>Đáp án</summary>

Tính giới hạn: phần thấp có 7 chữ số, chữ số cuối là instance, nên counter tối đa 999.999 mỗi instance mỗi ngày. 4 instance × 1 triệu = 4 triệu, đủ 2 triệu nếu tải chia đều; nhưng nếu một instance nhận 60% (hot partition) thì 1,2 triệu sẽ tràn. Tối đa 10 instance, đổi định dạng sau này rất đau.

Rủi ro khác: counter trong RAM phải khôi phục khi restart giữa ngày (lưu định kỳ hoặc `max(id)` của ngày theo instance); instance index phải duy nhất (lease + fencing, nếu không thì trùng ID); định nghĩa "ngày" (ngày giao dịch, múi giờ, thời điểm chuyển ngày, đồng hồ lệch giữa instance).

Đề xuất: dành 2 chữ số cho instance và 8 chữ số cho counter (vẫn vừa `long`), chặn cứng khi gần tràn với cảnh báo, hoặc dùng Snowflake làm khóa chính và sinh "mã hiển thị" dễ đọc riêng. Xem Phần 6.4.

Điểm cộng: tách "ID kỹ thuật" (khóa chính, Snowflake/UUIDv7) với "mã nghiệp vụ hiển thị" để đổi định dạng hiển thị không ảnh hưởng dữ liệu.

</details>

**Q13. Consumer nhận execution report từ Kafka, sau rebalance thấy report bị xử lý lại và có report đến muộn. Thiết kế xử lý cho đúng.**
<details><summary>Đáp án</summary>

Chấp nhận rằng at-least-once nghĩa là có trùng, và nhiều nguồn nghĩa là có đảo thứ tự. Không cộng dồn `lastQty`; ghi giá trị lũy kế đơn điệu với điều kiện nguyên tử: `UPDATE orders SET cum_qty = ?, status = ? WHERE order_id = ? AND cum_qty < ?`. Report cũ hoặc trùng tự bị bỏ qua (0 dòng), thao tác trở nên idempotent.

Với sự kiện không có giá trị đơn điệu: dùng sequence theo aggregate, lưu `last_applied_seq`, bỏ nếu nhỏ hơn, đệm hoặc resync nếu nhảy cóc. Dùng key Kafka = orderId để mọi report của một lệnh vào một partition. Trạng thái kết thúc (FILLED, CANCELED) cần ma trận chuyển trạng thái hợp lệ, không cho quay ngược. Xem Phần 7.

Điểm cộng: nói rằng consumer zombie sau rebalance vẫn có thể ghi một batch, và điều kiện nguyên tử ở DB chính là thứ bảo vệ khỏi nó.

</details>

**Q14. Bạn chạy trên Kubernetes và cần một job tính lãi chạy đúng một lần mỗi ngày trên một leader. Chọn gì và còn rủi ro gì?**
<details><summary>Đáp án</summary>

Chọn leader election dựa trên Kubernetes Lease (Spring Cloud Kubernetes leader election, hoặc `LockRegistryLeaderInitiator` với `JdbcLockRegistry` nếu muốn dựa vào DB), hoặc đơn giản là ShedLock nếu chỉ cần "mỗi lần kích hoạt chỉ một node chạy". Không cần dựng ZooKeeper riêng.

Rủi ro: client-go và các thư viện tương tự không đảm bảo fencing; leader bị pause có thể chạy tiếp sau khi leader mới đã lên. Vì vậy job phải idempotent: ghi kết quả theo khóa (ngày, tài khoản) với unique constraint hoặc `INSERT ... ON CONFLICT DO NOTHING`, đánh dấu "ngày đã tính" nguyên tử, hoặc kèm fencing token. Leader nhận `OnRevokedEvent` phải ngừng ngay. Xem Phần 5.5.

Điểm cộng: phân biệt "chỉ một node chạy" (hiệu quả) với "kết quả chỉ ghi một lần" (đúng đắn), và đảm bảo cái sau bằng storage.

</details>

---

## Bẫy thường gặp & câu hỏi follow-up

**1. "Đã có Redis lock nên không thể có hai instance cùng ghi."**
- *Sai*: "Lock có TTL và watchdog, nên chỉ một người giữ khóa."
- *Vì sao sai*: GC pause, network partition, failover Redis bất đồng bộ đều có thể làm khóa hết hạn hoặc mất trong khi người giữ cũ vẫn đang chạy và không biết.
- *Đúng*: "Lock dựa trên lease chỉ đảm bảo hiệu quả. Để đúng đắn, storage phải kiểm tra: fencing token, version hoặc điều kiện nguyên tử."

**2. `Math.abs(hashCode()) % n`.**
- *Sai*: "`Math.abs` đảm bảo kết quả không âm."
- *Vì sao sai*: `Math.abs(Integer.MIN_VALUE)` vẫn âm.
- *Đúng*: `Math.floorMod(stableHash(key), n)`, với hash ổn định giữa các JVM.

**3. Dùng enum hoặc object không override `hashCode` làm key phân vùng.**
- *Sai*: "`hashCode` nào cũng giống nhau trên mọi máy."
- *Vì sao sai*: `Enum.hashCode()` và `Object.hashCode()` dựa trên identity, khác nhau giữa các JVM và mỗi lần restart.
- *Đúng*: hash trên `name()` hoặc bytes của key bằng thuật toán cố định.

**4. Single-writer nhưng có "đường tắt".**
- *Sai*: "API hủy lệnh khẩn cấp dùng `synchronized` riêng là an toàn."
- *Vì sao sai*: writer thread không lấy khóa đó, hai thread vẫn cùng ghi state.
- *Đúng*: mọi thao tác ghi state của key đều submit vào worker của key; cần ưu tiên thì làm hàng đợi ưu tiên trong worker.

**5. Gán key vào worker bằng `get` rồi `put`.**
- *Sai*: "Map là `ConcurrentHashMap` nên an toàn."
- *Vì sao sai*: từng thao tác an toàn, nhưng chuỗi "kiểm tra rồi ghi" không nguyên tử; hai thread gán một key vào hai worker.
- *Đúng*: `computeIfAbsent`.

**6. Lease kiểm tra bằng giờ hệ thống của từng máy.**
- *Sai*: "Ghi `last_heartbeat = now()` của máy mình, máy khác so với `now()` của nó."
- *Vì sao sai*: đồng hồ lệch giữa các máy làm một máy kết luận máy kia đã chết dù vẫn sống.
- *Đúng*: để một bên duy nhất đếm thời hạn (TTL của Redis/etcd, hoặc `now()` của DB); phía client chỉ dùng khoảng thời gian đo bằng `nanoTime`.

**7. Follow-up: "Process tự kiểm tra lease ngay trước khi ghi thì đủ chưa?"**
- *Sai*: "Đủ, vì nếu mất lease thì nó không ghi."
- *Vì sao sai*: giữa lệnh kiểm tra và lệnh ghi process có thể bị dừng tùy ý lâu.
- *Đúng*: "Không đủ. Kiểm tra phải nguyên tử với lần ghi, tức là làm ở storage bằng fencing token."

**8. `transactional.id` ngẫu nhiên mỗi lần khởi động.**
- *Sai*: "Đặt `transactional.id = UUID.randomUUID()` cho khỏi trùng."
- *Vì sao sai*: broker chỉ fence producer cũ khi producer mới dùng **cùng** `transactional.id`; ID ngẫu nhiên làm mất cơ chế chặn zombie.
- *Đúng*: gắn `transactional.id` với danh tính logic (slot/partition), kế thừa khi failover.

**9. Snowflake không xử lý đồng hồ lùi.**
- *Sai*: "Timestamp luôn tăng nên ID luôn duy nhất."
- *Vì sao sai*: NTP có thể chỉnh lùi giờ; sinh tiếp sẽ lặp (timestamp, sequence).
- *Đúng*: nhớ `lastTimestamp`, lùi ít thì chờ, lùi nhiều thì từ chối; và đảm bảo worker id duy nhất.

**10. Cộng dồn khối lượng khớp từ từng report.**
- *Sai*: "`filled += report.lastQty()`."
- *Vì sao sai*: report trùng bị đếm hai lần; report đến muộn không xử lý được.
- *Đúng*: ghi `cumQty` với điều kiện `WHERE cum_qty < ?`, tự idempotent và bỏ được bản cũ.

**11. Tăng số partition Kafka "cho nhanh".**
- *Sai*: "Thêm partition không ảnh hưởng gì đến thứ tự."
- *Vì sao sai*: partition của key được tính `hash(key) % numPartitions`; đổi số partition làm message mới của cùng key vào partition khác, thứ tự theo key bị phá trong giai đoạn chuyển tiếp.
- *Đúng*: chọn số partition dư ngay từ đầu; nếu buộc phải tăng thì dừng ghi, xả hết, rồi mới tăng, hoặc chấp nhận và có cơ chế sequence ở consumer.

**12. Follow-up: "Kubernetes Lease có đảm bảo chỉ một leader không?"**
- *Sai*: "Có, Kubernetes đảm bảo."
- *Vì sao sai*: client-go ghi rõ không đảm bảo chỉ một client đóng vai leader (không có fencing); leader bị pause vẫn có thể chạy tiếp.
- *Đúng*: "Lease cho failover tự động; tính đúng đắn phải nhờ idempotency hoặc fencing ở storage."

**13. Follow-up: "Hash modulo khi thêm instance thì sao?"**
- *Sai*: "Chỉ key của instance mới bị ảnh hưởng."
- *Vì sao sai*: đổi N làm đổi kết quả modulo của phần lớn key (tăng 4 lên 5 thì khoảng 80% key đổi chỗ).
- *Đúng*: consistent hashing/rendezvous chỉ di chuyển khoảng 1/N key; hoặc giữ số "slot logic" cố định (ví dụ 64) và gán slot cho instance, giống số partition cố định của Kafka.

---

## Bài tập thực hành

1. **Tái hiện lost update và oversell**: dựng Spring Boot + PostgreSQL (Testcontainers), chạy 2 instance (hoặc 50 thread mô phỏng) cùng trừ một sản phẩm tồn kho 100 với code đọc-kiểm tra-ghi. Đếm số đơn bán ra. Sau đó sửa lần lượt bằng `FOR UPDATE`, `@Version` + `@Retryable`, atomic conditional update; đo throughput mỗi cách với 1 sản phẩm nóng và với 10.000 sản phẩm.
2. **Hash vs consistent hashing**: viết chương trình gán 1 triệu key cho 4 node bằng `floorMod`, consistent hashing (100 vnode), rendezvous. Thêm node thứ 5, đếm số key đổi chỗ và độ lệch tải giữa các node.
3. **Keyed single-writer**: cài `KeyedSingleWriterExecutor` ở Phần 3.3, viết test 100 thread gửi 1 triệu lệnh cho 1.000 tài khoản và kiểm tra số dư cuối khớp tuyệt đối mà không dùng lock. Sau đó thêm một tác vụ `Thread.sleep(2000)` cho một tài khoản và đo độ trễ của các tài khoản khác chung worker (head-of-line blocking).
4. **Split-brain lab**: cài `SlotLeaseManager` với TTL 5 giây. Chạy hai process; với process đang giữ slot, gửi `kill -STOP <pid>` 10 giây rồi `kill -CONT`. Quan sát cả hai cùng ghi vào bảng. Sau đó thêm fencing token như Phần 5.3 và xác nhận process cũ bị từ chối.
5. **Snowflake**: cài generator ở Phần 6.3, sinh 10 triệu ID trên 8 thread, kiểm tra không trùng và tăng đơn điệu theo từng thread. Giả lập đồng hồ lùi bằng cách inject `Clock` có thể chỉnh.
6. **Execution report**: viết consumer xử lý chuỗi report theo thứ tự ngẫu nhiên có trùng, áp dụng `WHERE cum_qty < ?`, kiểm tra trạng thái cuối luôn đúng với mọi hoán vị (property-based test với jqwik).

---

## Tài liệu tham khảo

- Martin Kleppmann — How to do distributed locking: https://martin.kleppmann.com/2016/02/08/how-to-do-distributed-locking.html
- Salvatore Sanfilippo (antirez) — Is Redlock safe?: http://antirez.com/news/101
- Redis — Distributed Locks with Redis (Redlock): https://redis.io/docs/latest/develop/use/patterns/distributed-locks/
- Martin Fowler — The LMAX Architecture: https://martinfowler.com/articles/lmax.html
- Martin Thompson — Single Writer Principle: https://mechanical-sympathy.blogspot.com/2011/09/single-writer-principle.html
- LMAX Disruptor: https://lmax-exchange.github.io/disruptor/
- Twitter Engineering — Announcing Snowflake: https://blog.x.com/engineering/en_us/a/2010/announcing-snowflake
- Instagram Engineering — Sharding & IDs at Instagram: https://instagram-engineering.com/sharding-ids-at-instagram-1cf5a71e5a5c
- Discord Developer Docs — Snowflakes: https://discord.com/developers/docs/reference#snowflakes
- RFC 9562 — Universally Unique IDentifiers (UUIDv7): https://www.rfc-editor.org/rfc/rfc9562
- Kubernetes — Leases: https://kubernetes.io/docs/concepts/architecture/leases/
- client-go leaderelection package: https://pkg.go.dev/k8s.io/client-go/tools/leaderelection
- Spring Cloud Kubernetes — Leader Election: https://docs.spring.io/spring-cloud-kubernetes/reference/leader-election.html
- Spring Integration — Leadership Event Handling / Distributed Locks: https://docs.spring.io/spring-integration/reference/
- Mike Burrows — The Chubby lock service for loosely-coupled distributed systems (OSDI 2006): https://research.google/pubs/the-chubby-lock-service-for-loosely-coupled-distributed-systems/
- DeCandia et al. — Dynamo: Amazon's Highly Available Key-value Store (SOSP 2007): https://www.allthingsdistributed.com/files/amazon-dynamo-sosp2007.pdf
- Microsoft Orleans documentation: https://learn.microsoft.com/dotnet/orleans/
- Lightbend case study — PayPal with Akka: https://www.lightbend.com/case-studies/paypal-blows-past-1-billion-transactions-per-day-using-just-8-vms-and-akka-scala-kafka-and-akka-streams
- Apache Kafka documentation (producer, transactions, consumer groups): https://kafka.apache.org/documentation/
- Hibernate ORM — `UuidGenerator` Javadoc: https://docs.hibernate.org/orm/7.0/javadocs/org/hibernate/annotations/UuidGenerator.html
- Sách: "Designing Data-Intensive Applications" (Martin Kleppmann) — chương 6 (Partitioning), 8 (The Trouble with Distributed Systems), 9 (Consistency and Consensus)
