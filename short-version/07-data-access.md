# Data Access (JPA, Hibernate, Spring Data, SQL) — bản phân tích sâu

> Bản này ít chủ đề nhưng mỗi chủ đề được mổ xẻ tới tận cơ chế: câu SQL thật Hibernate in ra, mã nguồn thật của Hibernate/Spring, timeline hai transaction, và chuỗi câu hỏi follow-up kèm đáp án. Đọc khoảng 2,5–3 giờ. Bản đầy đủ: [JPA & Hibernate](../07-data-access/01-jpa-hibernate.md), [Spring Data, SQL & Database](../07-data-access/02-spring-data-sql-database.md). Code chạy thử: [07-data-access/examples](../07-data-access/examples/README.md).

**Phiên bản làm mốc**: Spring Boot 3.5 (Spring Framework 6.2, Spring Data JPA 3.5, **Hibernate ORM 6.6**, HikariCP 6.3), Java 21. Mọi log SQL trong file này là log **thật** chạy từ module `07-data-access/examples` (H2 in-memory, nên cú pháp phân trang là `offset ? rows fetch first ? rows only`; trên PostgreSQL/MySQL bạn sẽ thấy `limit ?`). Mã nguồn trích từ source jar của đúng các phiên bản trên.

Vì sao mảng này bị hỏi sâu nhất ở vòng senior? Vì lỗi data access là lỗi production đắt nhất và **không lộ ra trên máy dev**: N+1 chỉ chậm khi dữ liệu nhiều, lost update chỉ xảy ra khi hai request trùng nhau vài mili giây, pool cạn chỉ xảy ra dưới tải. Interviewer biết điều đó, nên họ không hỏi "annotation này làm gì" mà hỏi "chuyện gì xảy ra bên dưới khi...". Gần như mọi câu trả lời JPA đều quy về **một khái niệm trung tâm là persistence context**, nên file bắt đầu từ đó.

Mọi lệnh "Chạy thử" chạy từ thư mục gốc repo, dạng `mvn -q -f 07-data-access/examples/pom.xml test -Dtest=<TênTest>`; test bật log SQL nên bạn thấy từng câu lệnh. Trên Windows nếu dấu tiếng Việt bị vỡ, đặt `$env:MAVEN_OPTS="-Dstdout.encoding=UTF-8"` trước.

## Mục lục

- [1. Persistence context, trạng thái entity, dirty checking và flush](#1-persistence-context-trạng-thái-entity-dirty-checking-và-flush)
- [2. save(): persist hay merge](#2-save-persist-hay-merge)
- [3. Lazy loading, LazyInitializationException và Open Session In View](#3-lazy-loading-lazyinitializationexception-và-open-session-in-view)
- [4. N+1 và bốn cách sửa](#4-n1-và-bốn-cách-sửa)
- [5. ID generation và batch insert](#5-id-generation-và-batch-insert)
- [6. Optimistic vs pessimistic locking](#6-optimistic-vs-pessimistic-locking)
- [7. Transaction isolation, các anomaly và MVCC](#7-transaction-isolation-các-anomaly-và-mvcc)
- [8. Index và EXPLAIN](#8-index-và-explain)
- [9. Connection pool HikariCP](#9-connection-pool-hikaricp)
- [10. Spring Data repository được tạo ra thế nào](#10-spring-data-repository-được-tạo-ra-thế-nào)
- [Các câu hỏi nhanh](#các-câu-hỏi-nhanh)
- [Tự kiểm tra](#tự-kiểm-tra)

---

## 1. Persistence context, trạng thái entity, dirty checking và flush

**Interviewer muốn kiểm tra gì.** Câu mở thường là *"Tại sao sửa entity mà không gọi `save()` vẫn lưu xuống DB?"* hoặc *"Flush khác commit thế nào?"*. Người chỉ biết dùng sẽ nói "vì có `@Transactional`". Người hiểu cơ chế sẽ nói về identity map, snapshot, và thời điểm flush. Người từng debug production sẽ kể thêm: transaction load 50.000 entity bị chậm và OOM vì dirty checking, hay lỗi unique constraint khó hiểu vì thứ tự SQL khi flush không giống thứ tự code.

### 1.1. Bài toán cụ thể

Hệ thống quản lý lệnh chứng khoán có service sau:

```java
@Transactional
public void deposit(Long accountId, BigDecimal amount) {
    Account acc = accountRepository.findById(accountId).orElseThrow();
    acc.deposit(amount);          // chỉ là balance = balance.add(amount) trong Java
    // không gọi save()
}
```

Sau khi method chạy xong, DB có số dư mới. Một đồng nghiệp copy đoạn này sang một job khác **không có `@Transactional`**, và số dư không đổi, không có lỗi nào. Một đồng nghiệp khác thêm `@Transactional(readOnly = true)` cho "an toàn", và số dư cũng không đổi. Một job đối soát đêm load toàn bộ 2 triệu giao dịch trong một transaction để "sửa vài dòng", chạy 40 phút rồi chết vì `OutOfMemoryError`. Cả bốn hiện tượng có chung một lời giải: **persistence context** và cách Hibernate quyết định khi nào sinh SQL.

### 1.2. Bên trong hoạt động thế nào — đi từng bước

Cả bốn hiện tượng ở trên chỉ giải thích được khi bạn biết Hibernate đang giữ gì trong bộ nhớ trong lúc transaction chạy, và nó quyết định sinh SQL vào lúc nào. Ta đi lần lượt: cấu trúc dữ liệu trước, rồi tới cách nó phát hiện thay đổi, rồi tới thời điểm ghi xuống DB.

**Cần nhớ:** persistence context, bốn trạng thái entity (transient/managed/detached/removed), snapshot, dirty checking, flush (mode `AUTO` mặc định, `readOnly` là `MANUAL`), và một ý: khi flush, Hibernate chạy INSERT → UPDATE → DELETE, không theo thứ tự code.

**Persistence context là một cái map, không hơn.** Mỗi `EntityManager` (trong Hibernate gọi là `Session`) giữ riêng một persistence context. Bên trong, nó là một cái map: key là cặp **(class entity, id)**, value là object entity tương ứng. Người ta gọi kiểu cấu trúc này là **identity map**, vì nó đảm bảo mỗi row trong DB chỉ có một object đại diện.

Bên cạnh map đó, Hibernate giữ thêm cho mỗi entity đang quản lý một tờ "hồ sơ": entity đang ở trạng thái nào, version bao nhiêu, và quan trọng nhất là một mảng chép lại giá trị của mọi thuộc tính **ngay lúc entity được load lên**. Bản chép này gọi là **snapshot**, và nó là nguyên liệu cho mọi thứ "tự động" mà bạn thấy ở JPA.

**Nếu muốn nhìn hai cấu trúc này trong mã nguồn:** đây là khai báo thật trong Hibernate 6.6, phần để đối chiếu, không cần nhớ:

```java
// org.hibernate.engine.internal.StatefulPersistenceContext (Hibernate 6.6, rút gọn)
private HashMap<EntityKey, EntityHolderImpl> entitiesByKey;   // identity map: (class, id) -> entity đang được quản lý
private EntityEntryContext entityEntryContext;                // entity -> "hồ sơ" (trạng thái, snapshot, version...)
```

> 📎 **Để tra mã nguồn (không cần thuộc):** class giữ persistence context là `StatefulPersistenceContext`; key của map là `EntityKey`; "hồ sơ" là `EntityEntry`, snapshot nằm ở field `loadedState` (một `Object[]`). Trong heap dump bạn sẽ thấy đúng các tên này.

Từ hai cấu trúc này, Hibernate có được bốn tính năng:
1. **Identity guarantee (một row, một object).** Trong cùng một persistence context, một row chỉ ứng với đúng một object Java, nên `em.find(Account.class, 1L) == em.find(Account.class, 1L)` trả về `true`.
2. **First-level cache.** Lần `find` thứ hai với cùng id chỉ tra map và không gửi SQL nào. Cache này luôn bật và không tắt được. Có một giới hạn hay bị hỏi: chỉ tra **theo id** mới được hưởng. Một câu JPQL luôn chạy SQL thật; chỉ là khi dựng kết quả, row nào đã có object trong map thì Hibernate trả lại object cũ, không ghi đè lên thay đổi bạn đang sửa dở.
3. **Change tracking.** Có snapshot để so, Hibernate biết chính xác bạn đã sửa thuộc tính nào.
4. **Write-behind (ghi sau).** Thay đổi không được ghi xuống DB ngay khi bạn gọi setter. Chúng được gom lại, và chỉ tới lúc **flush** Hibernate mới sinh SQL.

**Bốn trạng thái của entity.** Có map rồi thì câu hỏi tiếp theo là: object của bạn có đang nằm trong map hay không? Câu trả lời quyết định việc sửa field có được lưu hay không:

| Trạng thái | Nghĩa là | Sửa field có tự lưu không? |
|---|---|---|
| **Transient** | Vừa `new`, chưa nằm trong map nào | Không, Hibernate không biết nó tồn tại |
| **Managed** | Đang nằm trong map (sau `persist()` hoặc load từ DB) | Có, dirty checking sẽ phát hiện khi flush |
| **Detached** | Từng managed nhưng context đã đóng, hoặc bị `clear()`/`detach()` | Không, phải `merge()` |
| **Removed** | Đã gọi `remove()`, đang chờ DELETE khi flush | Không áp dụng |

**Method nào đưa entity từ trạng thái này sang trạng thái kia?** Bảng trên chỉ nói mỗi trạng thái nghĩa là gì; interviewer thường hỏi tiếp "gọi gì thì entity đổi trạng thái". Đoạn code dưới đi qua đủ bốn trạng thái theo đúng thứ tự một entity hay trải qua, mỗi dòng ghi chú trạng thái **sau** khi dòng đó chạy:

```java
Account acc = new Account("ACC-009", new BigDecimal("100.00")); // TRANSIENT: chỉ là object Java, map chưa biết
em.persist(acc);              // MANAGED: được đặt vào map (với SEQUENCE thì đã có id, INSERT chờ tới flush)
acc.deposit(new BigDecimal("50.00"));   // vẫn MANAGED: flush sẽ tự sinh UPDATE
em.detach(acc);               // DETACHED: gỡ khỏi map (em.clear() gỡ tất cả; đóng EntityManager cũng vậy)
acc.deposit(new BigDecimal("10.00"));   // không ai theo dõi: thay đổi này KHÔNG được lưu
Account managed = em.merge(acc);        // merge trả về bản MANAGED khác; acc vẫn DETACHED (mục 2)
em.remove(managed);           // REMOVED: DELETE nằm chờ tới flush
em.persist(managed);          // gọi persist lên entity REMOVED thì nó quay lại MANAGED, huỷ DELETE đang chờ
```

Đọc từng bước: `persist` và `merge` là hai cửa **vào** map (khác nhau thế nào là chủ đề của mục 2); `detach`, `clear` và việc đóng `EntityManager` (trong Spring là lúc transaction kết thúc) là ba cửa **ra**; `remove` chỉ chạy được trên entity managed, nên muốn xoá entity detached phải `merge` trước. Ngoài ra, mọi entity bạn **load** bằng `find`, `getReference` hay một câu JPQL đều vào thẳng trạng thái managed. Khi không chắc một object đang ở trạng thái nào, gọi `em.contains(obj)`: `true` nghĩa là managed. So với EF Core, bốn trạng thái này tương ứng `Added`/`Unchanged`/`Modified` (managed), `Detached` và `Deleted`; điểm khác là JPA không có trạng thái "Modified" riêng, vì "đã sửa hay chưa" chỉ được tính ra lúc flush bằng snapshot.

**Dirty checking: đi từng bước với giá trị thật.** "Dirty" nghĩa là "đã bị sửa so với lúc load", và **dirty checking** là việc Hibernate đi tìm những entity như vậy. Bảng dưới theo dõi test `PersistenceContextTest.dirtyChecking_...`: tài khoản id=1 đang có balance 1000.00, version 0, và ta nạp thêm 500. Hãy để ý cột SQL: suốt bước 2 và 3 không có câu ghi nào.

| Bước | Code | Persistence context | SQL thật |
|---|---|---|---|
| 1 | Transaction bắt đầu | Map rỗng | (Spring lấy connection, `setAutoCommit(false)`) |
| 2 | `em.find(Account.class, 1L)` | Map có `(Account,1) → acc`; snapshot = `["ACC-001", 1000.00, 0]` | `select a1_0.id,a1_0.account_no,a1_0.balance,a1_0.version from accounts a1_0 where a1_0.id=?` |
| 3 | `acc.deposit(500)` | Object có balance 1500.00; snapshot vẫn 1000.00 | Không có SQL nào |
| 4 | Method kết thúc, Spring gọi commit | Hibernate flush: so `[ACC-001, 1500.00, 0]` với `[ACC-001, 1000.00, 0]` → thuộc tính `balance` bẩn | `update accounts set account_no=?,balance=?,version=? where id=? and version=?` |
| 5 | Commit JDBC | Context đóng, `acc` thành detached | `COMMIT` |

Câu UPDATE ở bước 4 có hai chi tiết đáng để ý:
- **Nó cập nhật mọi cột**, kể cả `account_no` dù không đổi. Lý do là mặc định Hibernate dựng sẵn **một** câu UPDATE cố định cho mỗi loại entity lúc khởi động rồi dùng lại mãi, thay vì mỗi lần flush lại dựng câu mới chỉ chứa cột thay đổi. Nếu bảng rất rộng và bạn muốn chỉ update cột bị sửa, đặt annotation `@DynamicUpdate` lên entity.
- **Nó có thêm `and version=?`**, vì `Account` có field `@Version`. Đây là optimistic locking, sẽ bàn ở [mục 6](#6-optimistic-vs-pessimistic-locking).

Phép so sánh ở bước 4 thực sự trông thế nào? Khi flush, với từng entity, Hibernate đọc ra hai mảng: giá trị các thuộc tính **ngay bây giờ** trên object, và snapshot lúc load. Nó so hai mảng từng phần tử và lấy ra danh sách vị trí các thuộc tính khác nhau. Nếu danh sách không rỗng, Hibernate ghi một "việc cần làm: UPDATE entity này" rồi xếp vào hàng đợi chờ thực thi. Có một ngoại lệ: entity không có snapshot (như entity read-only, sẽ gặp ngay bên dưới) thì bỏ qua hẳn bước so sánh.

**Nếu muốn nhìn phép so sánh này trong mã nguồn** (để đối chiếu, không cần nhớ):

```java
// org.hibernate.event.internal.DefaultFlushEntityEventListener#performDirtyCheck (Hibernate 6.6, rút gọn)
final Object[] values = event.getPropertyValues();        // giá trị hiện tại đọc từ object
final Object[] loadedState = entry.getLoadedState();      // snapshot lúc load
if ( loadedState != null ) {                              // không có snapshot (read-only) thì bỏ qua
    // dirty check against the usual snapshot of the entity
    dirtyProperties = persister.findDirty( values, loadedState, entity, session );   // so từng phần tử
}
```

> 📎 **Để tra mã nguồn (không cần thuộc):** phép so nằm trong `DefaultFlushEntityEventListener#performDirtyCheck` → `persister.findDirty`; "việc cần UPDATE" là một `EntityUpdateAction`.

Điều quan trọng nhất cần rút ra: lúc flush, Hibernate **duyệt mọi entity managed** trong context chứ không chỉ cái bạn sửa, vì nó không có cách nào biết trước cái nào bị sửa. Load 50.000 entity thì mỗi lần flush là 50.000 lần so mảng. Bộ nhớ cũng tốn gấp đôi, vì mỗi entity có thêm một bản snapshot đi kèm. Đây chính là gốc của sự cố OOM trong job đối soát ở mục 1.1.

**Flush là gì và khi nào xảy ra?** Flush là việc **gửi các câu INSERT/UPDATE/DELETE đang chờ xuống DB, nhưng chưa commit**. Sau flush, transaction vẫn đang mở và vẫn rollback được; transaction khác (ở mức READ COMMITTED trở lên) chưa thấy gì cả. Ở chế độ mặc định `FlushModeType.AUTO`, flush xảy ra vào bốn thời điểm:
1. **Ngay trước khi commit.**
2. **Trước một câu JPQL/HQL đụng tới bảng đang có thay đổi chưa flush.** Hibernate xem câu query đụng tới những bảng nào (tập bảng này gọi là **query space**), và chỉ flush nếu có việc đang chờ trên chính các bảng đó. Mục đích là để câu query thấy được những gì bạn vừa sửa trong cùng transaction.
3. **Trước một native query** (SQL tự viết), khi Hibernate chạy dưới dạng JPA như trong Spring.
4. **Khi bạn gọi tường minh** `em.flush()`, `repository.flush()` hoặc `saveAndFlush()`.

**Có bốn flush mode, và mỗi cái thay đổi danh sách thời điểm trên.** JPA chuẩn chỉ định nghĩa hai giá trị (`FlushModeType.AUTO`, `FlushModeType.COMMIT`); Hibernate thêm hai giá trị nữa trong enum `FlushMode` của riêng nó. Bạn ít khi tự đặt, nhưng cần biết vì `readOnly = true` ngầm đổi sang một trong số này (xem bên dưới):
1. **`AUTO`** (mặc định): flush trước commit, và trước những query cần thấy thay đổi đang chờ, đúng như bốn thời điểm vừa kể.
2. **`COMMIT`**: chỉ flush lúc commit, không flush trước query. Query trong cùng transaction có thể **không thấy** thay đổi bạn vừa sửa, đổi lại bớt được những lần flush giữa chừng.
3. **`MANUAL`** (chỉ Hibernate): không bao giờ tự flush, kể cả lúc commit; chỉ flush khi có người gọi `flush()`. Đây là mode mà Spring đặt cho transaction `readOnly`.
4. **`ALWAYS`** (chỉ Hibernate): flush trước **mọi** query, kể cả query không đụng bảng có thay đổi. Đúng nhất nhưng tốn nhất.

```java
em.setFlushMode(FlushModeType.COMMIT);                         // API JPA: chỉ có AUTO và COMMIT
em.unwrap(Session.class).setHibernateFlushMode(FlushMode.MANUAL); // API Hibernate: thêm MANUAL, ALWAYS
```

Dòng đầu đổi flush mode cho cả `EntityManager` qua API chuẩn; dòng hai phải "mở lớp vỏ" JPA bằng `unwrap` để lấy `Session` của Hibernate, vì `MANUAL` và `ALWAYS` không có trong JPA. Với EF Core, bạn có thể hình dung mọi thứ luôn chạy như `MANUAL`: không có gì xuống DB cho tới khi bạn gọi `SaveChanges()`.

Log thật dưới đây chứng minh điểm 2 và 3. Thí nghiệm dùng entity `Coupon` có id sinh bằng SEQUENCE. Hãy theo dõi câu `insert` xuất hiện ở đâu:

```
em.persist(new Coupon("A1"))
  Hibernate: select next value for coupon_seq          <- chỉ lấy id, CHƯA insert
em.createQuery("select count(c) from Coupon c")
  Hibernate: insert into coupons (code,id) values (?,?) <- AUTO flush vì query đụng bảng coupons
  Hibernate: select count(c1_0.id) from coupons c1_0    -> 1
em.persist(new Coupon("A2"))
em.createQuery("select count(o) from TradeOrder o")
  Hibernate: select count(to1_0.id) from trade_orders to1_0   <- KHÔNG flush: bảng khác
em.createNativeQuery("select count(*) from coupons")
  Hibernate: insert into coupons (code,id) values (?,?) <- native query: flush hết
  Hibernate: select count(*) from coupons               -> 2
```

Ba điểm đọc được từ log. `persist` chỉ lấy id từ sequence, chưa INSERT gì. Câu đếm `Coupon` đụng đúng bảng `coupons` đang có thay đổi chờ, nên Hibernate flush trước. Câu đếm `TradeOrder` đụng bảng khác, nên coupon A2 vẫn nằm chờ. Nhưng câu native SQL thì kéo A2 xuống ngay.

Vì sao native query lại flush toàn bộ? Vì đó là SQL bạn tự viết, Hibernate không phân tích nó để biết nó đụng bảng nào, nên để an toàn nó flush hết. Quy tắc cụ thể: chỉ khi đang có transaction thì mới tính chuyện flush. Flush mode `ALWAYS` thì luôn flush. Flush mode `AUTO` (mặc định) thì flush **nếu Hibernate được khởi động theo chuẩn JPA**. Spring Boot luôn khởi động theo kiểu JPA, nên trong Spring native query luôn tự flush. Nếu bạn dùng Hibernate "thuần" (API `Session` gốc) thì không có hành vi này.

**Nếu muốn nhìn quy tắc này trong mã nguồn** (để đối chiếu, không cần nhớ):

```java
// org.hibernate.query.sql.internal.NativeQueryImpl#shouldFlush (Hibernate 6.6)
if ( getSession().isTransactionInProgress() ) {
    FlushMode effectiveFlushMode = getHibernateFlushMode();
    if ( effectiveFlushMode == null ) {
        effectiveFlushMode = getSession().getHibernateFlushMode();
    }
    if ( effectiveFlushMode == FlushMode.ALWAYS ) {
        return true;
    }
    if ( effectiveFlushMode == FlushMode.AUTO ) {
        return getSession().getFactory().getSessionFactoryOptions().isJpaBootstrap();   // Spring: luôn true
    }
}
return false;
```

**Thứ tự SQL khi flush không theo thứ tự bạn gọi.** Đây là điểm làm nhiều người bất ngờ nhất. Mọi thao tác chờ flush (insert entity này, update entity kia, xoá entity nọ) được Hibernate gom vào một **hàng đợi thao tác**. Khi flush, hàng đợi này không chạy theo thứ tự bạn gọi method, mà chạy **theo loại thao tác**, theo một thứ tự cố định (comment gốc trong mã nguồn Hibernate 6.6 ghi rõ *"The order of these operations is very important"*). Bỏ qua các loại liên quan tới collection, bạn chỉ cần nhớ: **INSERT → UPDATE → thao tác collection → DELETE**. DELETE luôn chạy cuối cùng, dù bạn gọi `remove()` trước.

> 📎 **Để tra mã nguồn (không cần thuộc):** hàng đợi là `ActionQueue`, thứ tự khai báo trong enum `ActionQueue.OrderedActions`: `OrphanCollectionRemoveAction → OrphanRemovalAction → EntityInsertAction → EntityUpdateAction → QueuedOperationCollectionAction → CollectionRemoveAction → CollectionUpdateAction → CollectionRecreateAction → EntityDeleteAction`.

Hệ quả kinh điển là ví dụ sau, với cột `code` có unique constraint:

```java
tx: em.remove(em.find(Coupon.class, id));   // xoá coupon SALE10
    em.persist(new Coupon("SALE10"));         // thêm coupon mới cùng mã (cột unique)
```
```
Hibernate: select c1_0.id,c1_0.code from coupons c1_0 where c1_0.id=?
Hibernate: insert into coupons (code,id) values (?,?)        <- INSERT chạy TRƯỚC, DELETE chưa kịp chạy
SQL Error: 23505, SQLState: 23505
Unique index or primary key violation: "... ON PUBLIC.COUPONS(CODE ...) VALUES ( /* 3 */ 'SALE10' )"
-> org.springframework.dao.DataIntegrityViolationException: could not execute statement ...
```

Bạn gọi `remove` trước, `persist` sau, nhưng log cho thấy INSERT được gửi đi trước. Lúc đó row `SALE10` cũ vẫn còn trong DB, nên INSERT vi phạm unique và transaction đổ. Câu DELETE không bao giờ được gửi. Có hai cách sửa: gọi `em.flush()` ngay sau `remove` để ép DELETE chạy trước, hoặc tốt hơn là đổi thiết kế, cập nhật row cũ thay vì xoá rồi thêm lại.

**`readOnly = true` thật ra làm gì?** Nhiều người nghĩ đây là "chế độ chỉ đọc" theo nghĩa bị chặn ghi. Thực tế Spring làm ba việc cụ thể, và mỗi việc có một hệ quả:
1. **Đổi flush mode sang `FlushMode.MANUAL`, nên không flush khi commit.** `MANUAL` nghĩa là "chỉ flush khi có người gọi `flush()` bằng tay". Commit không gọi, nên mọi thay đổi trên entity bị bỏ qua lặng lẽ, không lỗi, không log. Test `readOnlyTransaction_...` cho thấy balance trong DB vẫn là 1000.00. Đây là hiện tượng thứ ba ở mục 1.1.
2. **Cho session ở chế độ read-only, nên không giữ snapshot.** Mọi entity load ra trong session này đều là read-only. Với entity read-only, Hibernate không chép snapshot, nên tiết kiệm được phần bộ nhớ dành cho snapshot và bỏ hẳn dirty checking. Đây là lợi ích hiệu năng thật của `readOnly`.
3. **Báo cho DB biết.** Spring còn gọi `Connection.setReadOnly(true)` trên connection JDBC. Driver có thể biến lời báo này thành một transaction read-only thật ở phía DB; PostgreSQL khi đó từ chối câu ghi với lỗi *"cannot execute UPDATE in a read-only transaction"*. Một số hệ thống còn dùng cờ này để định tuyến truy vấn sang replica đọc.

**Nếu muốn nhìn việc 1 và 2 trong mã nguồn** (để đối chiếu, không cần nhớ):

```java
// org.springframework.orm.jpa.vendor.HibernateJpaDialect#prepareFlushMode (Spring 6.2)
if (readOnly) {
    // We should suppress flushing for a read-only transaction.
    if (!flushMode.equals(FlushMode.MANUAL)) {
        session.setHibernateFlushMode(FlushMode.MANUAL);   // việc 1
        return flushMode;
    }
}
// ... và trong beginTransaction, với transaction cục bộ:
if (definition.isReadOnly()) {
    session.setDefaultReadOnly(true);                      // việc 2
}
```

> 📎 **Để tra mã nguồn (không cần thuộc):** việc 1 và 2 nằm trong `HibernateJpaDialect` (`prepareFlushMode`, `beginTransaction` → `session.setDefaultReadOnly(true)`); việc 3 nằm trong `DataSourceUtils.prepareConnectionForTransaction`.

**Bulk update đi vòng qua persistence context.** "Bulk update" là câu UPDATE tác động nhiều row một lúc, viết bằng JPQL như `@Modifying @Query("update TradeOrder o set o.status = :to where o.status = :from")`. Hibernate dịch nó thành đúng một câu `update trade_orders to1_0 set status=? where to1_0.status=?` và gửi thẳng xuống DB, không đi qua map hay snapshot nào. Hệ quả là persistence context không hề biết row đã đổi:
- Entity đã load từ trước vẫn giữ giá trị cũ. Log thật: *"bulk update 1 dòng; entity trong bộ nhớ vẫn thấy status = NEW"*.
- `@Version` không tăng, nên optimistic locking không bảo vệ được.
- Callback `@PreUpdate` và auditing (`@LastModifiedDate`...) không chạy, vì chúng gắn với vòng đời entity.

Cách phòng: dùng `@Modifying(clearAutomatically = true, flushAutomatically = true)`. `flushAutomatically` flush những thay đổi đang chờ **trước** khi chạy bulk update, để chúng không bị lẫn; `clearAutomatically` xoá sạch context **sau** đó, để lần đọc tiếp theo phải lấy dữ liệu mới từ DB.

> 💡 Hình dung đời thường: dirty checking giống nhân viên khách sạn chụp ảnh căn phòng lúc bạn nhận phòng. Lúc trả phòng họ cầm ảnh so từng món; món nào khác ảnh thì ghi vào hoá đơn. Bạn không cần báo "tôi đã dời cái ghế". Cái giá là họ phải so **cả phòng**, kể cả món bạn không động vào; phòng có 50.000 món thì trả phòng rất lâu.

> 💡 Liên hệ .NET: persistence context tương đương `ChangeTracker` của EF Core (identity map + giá trị gốc + `DetectChanges()`). Khác biệt lớn: EF chỉ ghi khi bạn gọi `SaveChanges()`, còn JPA **tự flush khi commit** và trước query liên quan.

### 1.3. Vì sao thiết kế như vậy — trade-off

- **Vì sao ghi sau (write-behind) thay vì ghi ngay?** Gom thay đổi lại tới lúc flush mang về ba lợi ích. Một, nhiều lần sửa cùng một entity chỉ sinh ra một câu UPDATE. Hai, các INSERT/UPDATE được gom thành JDBC batch. Ba, Hibernate sắp xếp được thứ tự SQL để không vi phạm khoá ngoại: INSERT cha trước con, DELETE con trước cha. Cái giá là lỗi constraint nổ ra lúc flush hoặc commit, chứ không ở dòng code gây ra nó, nên stack trace khó lần hơn; và thứ tự SQL không khớp thứ tự code.
- **Vì sao dùng snapshot thay vì để setter tự báo thay đổi?** Vì snapshot hoạt động với POJO bình thường, không bắt entity kế thừa class nào hay gọi API đặc biệt nào. Cái giá là bộ nhớ gấp đôi, và mỗi lần flush tốn chi phí so sánh tỉ lệ với (số entity × số thuộc tính). Phương án thay thế là **bytecode enhancement**: plugin `hibernate-enhance-maven-plugin` (bật `enableDirtyTracking`) sửa bytecode của entity lúc build, để mỗi setter tự đánh dấu thuộc tính bị sửa, và lúc flush không cần so mảng nữa. Ít đội dùng cách này vì nó thêm một bước build và khó debug.
- **Vì sao thứ tự INSERT → UPDATE → DELETE?** INSERT trước để entity mới có mặt khi các UPDATE trỏ khoá ngoại tới nó; DELETE cuối để những UPDATE gỡ tham chiếu (set FK về null) chạy trước khi xoá row được tham chiếu. Thứ tự này đúng cho đa số trường hợp khoá ngoại, và cái giá là trường hợp unique constraint như ví dụ coupon.
- **Vì sao AUTO chỉ flush khi query đụng bảng liên quan?** Flush mỗi lần query (`FlushMode.ALWAYS`) đúng nhưng tốn: mỗi lần flush là một vòng dirty checking toàn bộ context. AUTO là điểm cân bằng: đúng ngữ nghĩa ("query thấy được thay đổi của chính transaction") mà ít flush thừa.

### 1.4. Khi chạy thật (production): lỗi hay gặp, triệu chứng, cách phát hiện, cách sửa

**Sự cố 1: job lớn chậm dần rồi chết vì OOM.**
- *Triệu chứng.* Job import hoặc đối soát chạy càng lúc càng chậm, heap tăng đều theo số bản ghi đã xử lý, cuối cùng ném `OutOfMemoryError: Java heap space`. Mở heap dump ra thấy hàng triệu object `EntityEntry` và `Object[]`, tức là "hồ sơ" và snapshot của entity (đây là chỗ hiếm hoi tên class nội bộ có ích: nó là thứ bạn tìm trong heap dump).
- *Nguyên nhân.* Mọi entity đã load đều nằm lại trong persistence context cho tới hết transaction. Mỗi lần flush, kể cả AUTO flush trước mỗi câu query, lại phải duyệt toàn bộ đống đó, nên càng về sau mỗi bước càng chậm.
- *Cách phát hiện.* Bật `hibernate.generate_statistics=true` rồi xem log "Session Metrics", trong đó có số entity và thời gian flush. Lấy heap dump bằng `jcmd <pid> GC.heap_dump`.
- *Cách sửa.* Chia lô: cứ khoảng 50–500 bản ghi thì gọi `em.flush(); em.clear();` để đẩy thay đổi xuống và dọn sạch context. Với job chỉ ghi, dùng `StatelessSession` của Hibernate (session không có persistence context) hoặc `JdbcTemplate.batchUpdate`. Với job chỉ đọc, dùng `readOnly = true` hoặc đọc dạng stream bằng projection.

**Sự cố 2: "sửa mà không lưu".**
- *Triệu chứng.* Không có lỗi nào, nhưng log cũng không có câu UPDATE nào.
- *Ba nguyên nhân hay gặp.* Thứ nhất, method không thực sự chạy trong transaction: hoặc quên annotation, hoặc gọi nội bộ kiểu `this.method()` nên lời gọi không đi qua proxy `@Transactional`. Thứ hai, transaction đang `readOnly`. Thứ ba, entity đã detached: lấy từ cache, từ một transaction trước, hoặc sau một lần `clear()`.
- *Cách phát hiện.* Bật `logging.level.org.springframework.orm.jpa.JpaTransactionManager=DEBUG` để thấy dòng "Creating new transaction ... readOnly" và "Committing". Gọi `em.contains(entity)` để biết entity còn managed không.

**Sự cố 3: dữ liệu "cũ" sau bulk update, rồi bị ghi đè ngược.**
- *Triệu chứng.* Gọi `bulkUpdateStatus` xong, đọc lại entity trong cùng transaction vẫn thấy giá trị cũ. Tệ hơn, nếu entity đó bị sửa một field khác, flush cuối transaction sẽ sinh câu UPDATE mọi cột (như đã thấy ở trên) và **ghi đè ngược** giá trị cũ xuống DB, xoá mất kết quả bulk update.
- *Cách sửa.* Bật `clearAutomatically = true`, hoặc chạy bulk update trong một transaction riêng, trước khi load entity.

### 1.5. Chuỗi follow-up interviewer hay hỏi tiếp

**Hỏi: `find()` hai lần cùng id thì mấy câu SQL? Còn chạy JPQL `where id = :id` hai lần?**
`find()` hai lần chỉ ra một câu SELECT, vì lần hai tra thẳng map (log thật: *"a1 == a2: true, số câu SQL = 1"*). JPQL thì chạy SQL cả hai lần, vì first-level cache chỉ tra theo id. Nhưng có một điểm tinh tế: khi dựng kết quả lần hai, Hibernate thấy `(Account,1)` đã có trong map, nên nó trả lại đúng object cũ và **bỏ qua** giá trị vừa đọc từ DB. Test `IsolationLevelTest` cho thấy hậu quả: *"JPA + READ COMMITTED: lần 1 = 1000.00, lần 2 = 1000.00 (DB đã là 2000!)"*. Tức là DB đã có giá trị mới do transaction khác commit, câu SQL cũng đã đọc được nó, nhưng persistence context vẫn che mất. Muốn thấy giá trị mới, bạn phải gọi `em.refresh(entity)`.

**Hỏi: Flush khác commit thế nào? Sau flush transaction khác có thấy dữ liệu không?**
Flush gửi SQL xuống DB trong transaction hiện tại; commit kết thúc transaction và làm thay đổi bền vững, hiển thị với người khác. Sau flush, transaction khác ở READ COMMITTED trở lên **không** thấy, vì chưa commit; nhưng row đã bị khoá ghi, nên transaction khác UPDATE cùng row sẽ phải chờ. Flush lỗi (vi phạm constraint) thì transaction vẫn rollback được toàn bộ.

**Hỏi: `readOnly = true` có ngăn ghi xuống DB không?**
Không phải cơ chế bảo vệ. Nó đặt `FlushMode.MANUAL` nên dirty checking không chạy khi commit, và entity load ra không có snapshot. Nhưng bạn vẫn có thể gọi `em.flush()` thủ công, hoặc chạy `JdbcTemplate.update(...)`. Spring cũng gọi `Connection.setReadOnly(true)`; có chặn được ghi ở tầng DB hay không là tuỳ driver và DB (PostgreSQL chặn, một số DB coi là gợi ý). Hãy coi `readOnly` là tối ưu hiệu năng và tài liệu hoá ý định.

**Hỏi: Tại sao xoá rồi thêm cùng unique key trong một transaction lại lỗi?**
Vì khi flush, hàng đợi thao tác của Hibernate luôn chạy INSERT trước DELETE, bất kể thứ tự gọi. INSERT gặp row cũ vẫn còn nên vi phạm unique. Sửa bằng `flush()` sau `remove()`, hoặc đổi thiết kế sang cập nhật row cũ.

**Hỏi: Load 100.000 entity để xử lý thì nên làm gì?**
Nguyên tắc là không giữ cả 100.000 entity trong một context. Tuỳ việc mà chọn cách:
- Nếu phải sửa entity: chia lô, cứ mỗi lô gọi `flush()` rồi `clear()`.
- Nếu chỉ đọc: dùng projection/DTO, vì DTO không đi vào context nên không có snapshot; hoặc đọc dạng `Stream<T>` với fetch size phù hợp và `clear()` định kỳ.
- Nếu là ghi hàng loạt: dùng `StatelessSession` hoặc JDBC batch.

Một lưu ý: sau `clear()`, mọi entity cũ thành detached. Nếu lô sau cần trỏ khoá ngoại tới chúng, hãy lấy tham chiếu mới bằng `getReference()` thay vì dùng lại object cũ.

**Hỏi: Persistence context trong Spring sống bao lâu, và `EntityManager` inject vào singleton có an toàn không khi 100 request song song?**
Mặc định nó sống theo transaction: được tạo khi transaction bắt đầu và đóng khi commit hoặc rollback. Ngoại lệ là khi bật OSIV, nó sống suốt cả request ([mục 3](#3-lazy-loading-lazyinitializationexception-và-open-session-in-view)). Còn chuyện thread-safe: `EntityManager` thật **không** thread-safe, nhưng thứ bạn được inject qua `@PersistenceContext` không phải `EntityManager` thật. Đó là một **proxy dùng chung**. Mỗi khi bạn gọi method trên proxy, nó tra một chỗ lưu dựa trên `ThreadLocal` (biến mà mỗi thread có bản riêng) để tìm `EntityManager` thật gắn với transaction của thread hiện tại, rồi chuyển lời gọi sang đó. Vì vậy 100 request song song là 100 `EntityManager` thật khác nhau, dù cùng đi qua một proxy. (Nói thêm được tên `SharedEntityManagerCreator` — nơi tạo proxy — và `TransactionSynchronizationManager` — chỗ lưu theo thread — thì là điểm cộng.)

**Hỏi: Dirty checking có so sánh collection không? Thêm phần tử vào `order.getExecutions()` thì sao?**
Collection không đi theo cơ chế snapshot. Hibernate thay `List`/`Set` của bạn bằng wrapper riêng của nó (gặp lại ở [mục 3](#3-lazy-loading-lazyinitializationexception-và-open-session-in-view)), và wrapper này tự bật cờ "đã bị sửa" mỗi khi bạn `add` hay `remove`, nên lúc flush không cần so từng phần tử. Khi flush, collection bị sửa sinh ra một thao tác cập nhật collection trong hàng đợi. Nhưng với `@OneToMany(mappedBy = "order")`, cột khoá ngoại thuộc về phía `Execution` (phía **owning**, tức phía thực sự giữ cột FK), nên Hibernate ghi theo giá trị `Execution.order`, không theo nội dung list. Thêm vào list mà quên `execution.setOrder(order)` thì cột FK không được ghi. Đó là lý do người ta viết helper `addExecution()` để set cả hai phía cùng lúc.

> 📎 **Để tra mã nguồn (không cần thuộc):** wrapper collection là `PersistentBag` (cho `List`) và `PersistentSet` (cho `Set`); thao tác cập nhật collection là `CollectionUpdateAction`.

### 1.6. Trả lời mẫu

**Bản 30 giây.** *"Mỗi EntityManager giữ một persistence context, về bản chất là một cái map từ cặp class và id tới object entity, và trong Spring nó sống theo transaction. Lúc load entity, Hibernate chụp lại giá trị các thuộc tính làm snapshot. Tới lúc flush, nó so từng entity đang quản lý với snapshot, cái nào khác thì sinh UPDATE. Vì vậy sửa entity managed thì không cần gọi save. Flush chỉ là gửi SQL xuống, chưa phải commit; mặc định nó xảy ra trước commit, trước câu JPQL đụng bảng vừa sửa, và trước native query. Còn readOnly thì đặt FlushMode.MANUAL, nên mọi thay đổi bị bỏ qua lặng lẽ."*

**Bản 2 phút.** *"Mỗi EntityManager giữ một persistence context. Bên trong nó là một map từ class và id tới entity, và mỗi entity có một bản ghi chú riêng, trong đó giữ snapshot giá trị lúc load. Nhờ vậy mà có ba thứ: một row chỉ ứng với một object, find theo id lần hai không cần SQL, và dirty checking.*

*Lấy ví dụ: tôi findById một tài khoản đang có 1000 rồi nạp thêm 500. Suốt lúc đó không có câu SQL nào. Tới khi commit, Hibernate flush, so 1500 với snapshot 1000, thấy khác nên sinh `update accounts set ... where id=? and version=?`.*

*Kiểu ghi sau như vậy có lợi là gom được batch và sắp được thứ tự SQL, nhưng có hai cái giá. Một là chi phí: flush phải duyệt mọi entity đang quản lý, nên job load vài trăm nghìn entity sẽ chậm dần rồi OOM; tôi xử lý bằng flush và clear theo lô, hoặc dùng projection. Hai là thứ tự: khi flush, Hibernate chạy INSERT trước, rồi UPDATE, rồi collection, DELETE luôn cuối cùng. Nên nếu xoá rồi thêm lại cùng một unique key trong một transaction, INSERT sẽ đụng row cũ và lỗi, trừ khi tôi flush ngay sau remove.*

*Thêm vài chi tiết hay bị hỏi. Ở chế độ AUTO, Hibernate chỉ flush trước những query đụng tới bảng có thay đổi, riêng native query thì flush hết vì nó không phân tích SQL tự viết. readOnly=true khiến Spring đặt FlushMode.MANUAL và cho session ở chế độ read-only, nên không có snapshot, không dirty checking; đó là tối ưu hiệu năng chứ không phải cơ chế chặn ghi. Cuối cùng, bulk update bằng @Modifying đi thẳng xuống DB, bỏ qua context, nên tôi luôn bật clearAutomatically để không đọc phải dữ liệu cũ."*

▶ Chạy thử: `mvn -q -f 07-data-access/examples/pom.xml test -Dtest=PersistenceContextTest` — first-level cache (1 SELECT cho 2 lần find), sửa field không `save()` vẫn ra UPDATE, `readOnly` không flush, detached/merge, bulk update làm entity "cũ". Thêm `-Dtest=IsolationLevelTest` để thấy first-level cache che thay đổi của transaction khác.

📖 Bản full: [Phần 2](../07-data-access/01-jpa-hibernate.md#phần-2-entity-lifecycle) và [Phần 3](../07-data-access/01-jpa-hibernate.md#phần-3-persistence-context-first-level-cache-dirty-checking-flush)

---

## 2. save(): persist hay merge

**Interviewer muốn kiểm tra gì.** *"`persist` khác `merge` thế nào? `save()` của Spring Data gọi cái nào?"* Câu này lọc rất nhanh: người chỉ dùng nói "save là insert hoặc update". Người hiểu cơ chế nói được `isNew()` dựa vào gì và `merge` trả về object khác. Người từng gặp production kể được chuyện import một triệu bản ghi có id tự gán bị chậm gấp đôi vì mỗi `save()` kèm một SELECT.

### 2.1. Bài toán cụ thể

Hệ thống hoá đơn dùng mã hoá đơn do nghiệp vụ sinh (`INV-2024-000123`) làm khoá chính, không có `@Version`. Job nhập hoá đơn từ file gọi `invoiceRepository.saveAll(list)` cho 1 triệu dòng. Trên log, mỗi INSERT đều đi kèm một SELECT trước nó, thời gian chạy gấp đôi dự kiến và DB chịu gấp đôi số round-trip. Ở một chỗ khác, controller nhận JSON `PUT /accounts/1`, map thành `Account` rồi `save()`, sau đó code sửa thêm field trên biến cũ và thắc mắc vì sao không lưu.

### 2.2. Bên trong hoạt động thế nào — đi từng bước

Cả hai hiện tượng ở 2.1 đều bắt nguồn từ chỗ `save()` của Spring Data không phải một thao tác JPA, mà là một lớp bọc chọn giữa **hai** thao tác JPA rất khác nhau. Nên trước hết cần hiểu hai thao tác đó.

**Cần nhớ:** `persist`, `merge`, `isNew` (id null hoặc version null là "mới"), `Persistable`, `getReferenceById`, `CascadeType` / `orphanRemoval`.

**JPA có hai cách đưa object vào persistence context, và chúng khác nhau về bản chất:**
- **`persist(entity)` dành cho entity mới.** Nó lấy **chính object** bạn truyền vào và đặt vào map của persistence context, từ đó object này thành managed. Method trả về `void`, vì không cần trả gì: object của bạn chính là object được quản lý. Nếu bạn lỡ truyền vào một entity detached (đã có id, từng thuộc context khác), Hibernate báo lỗi *"detached entity passed to persist"*.
- **`merge(entity)` dành cho entity detached.** Nó làm ba bước. Đầu tiên, tìm trong context xem đã có object managed nào cùng id chưa; nếu chưa, nó **SELECT** từ DB để lấy (nếu DB cũng không có row đó, nó coi là entity mới và chuẩn bị INSERT). Tiếp theo, nó **chép toàn bộ giá trị** từ object bạn truyền vào sang object managed kia. Cuối cùng, nó **trả về object managed**. Object bạn truyền vào thì vẫn detached như cũ, không ai theo dõi nó.

Spring Data không cho bạn chọn mà chỉ có một method `save()`, và tự quyết định gọi cái nào: entity "mới" thì `persist` và trả về chính object; không mới thì `merge` và trả về object khác. Đoạn mã nguồn ngắn tới mức đọc là hiểu ngay:

```java
// org.springframework.data.jpa.repository.support.SimpleJpaRepository (Spring Data JPA 3.5)
@Transactional
public <S extends T> S save(S entity) {
    Assert.notNull(entity, ENTITY_MUST_NOT_BE_NULL);
    if (entityInformation.isNew(entity)) {
        entityManager.persist(entity);
        return entity;
    } else {
        return entityManager.merge(entity);
    }
}
```

Mọi thứ xoay quanh câu hỏi `isNew(entity)`. Vậy Spring Data dựa vào đâu để biết một entity là "mới"? Nó không hỏi DB, mà nhìn vào hai field version và id, theo thứ tự ưu tiên:
- **Nếu entity có `@Version` kiểu wrapper** (`Long`, `Integer`), Spring Data chỉ nhìn version: **version null nghĩa là mới**. Lý do là Hibernate luôn gán version (bắt đầu từ 0) khi persist, nên một entity từng được lưu thì không bao giờ có version null.
- **Nếu không có `@Version`, hoặc version là kiểu primitive** (`long`, `int` mặc định là 0, không bao giờ null nên không dùng làm tín hiệu được), nó quay về nhìn id: **id null là mới**, hoặc id bằng 0 nếu id là kiểu primitive.

**Nếu muốn nhìn hai quy tắc này trong mã nguồn** (để đối chiếu, không cần nhớ):

```java
// JpaMetamodelEntityInformation#isNew (Spring Data JPA 3.5)
if (versionAttribute.isEmpty()
        || versionAttribute.map(Attribute::getJavaType).map(Class::isPrimitive).orElse(false)) {
    return super.isNew(entity);              // không có @Version (hoặc version kiểu primitive) -> xét id
}
BeanWrapper wrapper = new DirectFieldAccessFallbackBeanWrapper(entity);
return versionAttribute.map(it -> wrapper.getPropertyValue(it.getName()) == null).orElse(true);  // version null = mới

// AbstractEntityInformation#isNew (Spring Data Commons 3.5)
if (!idType.isPrimitive()) {
    return id == null;                       // id kiểu wrapper: null nghĩa là mới
}
if (id instanceof Number n) {
    return n.longValue() == 0L;              // id primitive: 0 nghĩa là mới
}
```

Đây là lý do `Account` trong ví dụ khai báo `Long version` chứ không phải `long`. Và đây cũng là gốc của bẫy đầu tiên ở 2.1: hoá đơn dùng mã nghiệp vụ làm id, nên id **luôn có giá trị** ngay từ lúc `new`, và Spring Data luôn kết luận "không mới".

**Trace bẫy ID tự gán.** Bảng dưới là log thật với entity `Invoice` có `@Id String invoiceNo` và không có `@Version`. Để ý câu SELECT ở bước 3, đó là câu thừa:

| Bước | Diễn biến | SQL thật |
|---|---|---|
| 1 | `invoices.save(new Invoice("INV-001", 100))` | |
| 2 | `isNew()`: không có version, id = "INV-001" khác null → **không mới** → `merge` | |
| 3 | `merge` không thấy `(Invoice,"INV-001")` trong context → SELECT | `select i1_0.invoice_no,i1_0.amount from invoices i1_0 where i1_0.invoice_no=?` |
| 4 | DB không có row → Hibernate coi là entity mới, tạo bản managed, copy state | |
| 5 | Commit → flush | `insert into invoices (amount,invoice_no) values (?,?)` |

Kết quả cuối cùng vẫn đúng (row được INSERT), nhưng mỗi bản ghi tốn thêm một SELECT chỉ để phát hiện ra điều bạn đã biết sẵn: đây là hoá đơn mới. Một triệu dòng là một triệu SELECT thừa. Có hai cách sửa:
- **Implement `Persistable<ID>`** trên entity để tự trả lời `isNew()`. Cách làm thường gặp là thêm một cờ `@Transient boolean isNew = true` (`@Transient` để cờ không bị lưu xuống DB), rồi tắt cờ trong callback `@PostLoad` và `@PostPersist`, tức là sau khi entity được load lên hoặc vừa được lưu.
- **Thêm `@Version Long version`.** Lúc mới tạo version là null, nên Spring Data nhận ra là mới mà không cần nhìn id.

**Trace merge với entity detached.** Bẫy thứ hai ở 2.1 là chuyện object trả về. Đoạn dưới lấy từ test `PersistenceContextTest.detachedEntity_...`:

```java
Account detached = accounts.findById(id).orElseThrow();  // transaction riêng của findById đã đóng -> detached
detached.deposit(new BigDecimal("200.00"));                // không ai theo dõi, DB vẫn 1000.00
Account merged = accounts.save(detached);                  // version = 0 != null -> merge
// log: select ... from accounts where id=?   (merge load bản managed)
//      update accounts set account_no=?,balance=?,version=? where id=? and version=?
// [KẾT QUẢ] sau merge: balance DB = 1200.00, merged == detached: false
```

Đi theo từng dòng: `findById` chạy trong transaction riêng của nó, transaction đóng ngay khi method trả về, nên `detached` ra đời đã ở trạng thái detached. Nạp tiền vào nó không sinh SQL nào vì không ai theo dõi. Khi `save`, version đang là 0 (khác null) nên Spring Data chọn `merge`: Hibernate SELECT để có bản managed, chép balance 1200 sang, rồi flush ra UPDATE. Kết quả DB đúng.

Nhưng dòng cuối mới là điểm cần nhớ: `merged == detached` là `false`. Object được quản lý là `merged`, còn `detached` vẫn bị bỏ ngoài. Nếu sau đó bạn tiếp tục sửa `detached` trong cùng transaction, thay đổi đó không được lưu. Vì vậy hãy luôn viết `account = repo.save(account)` để biến của bạn trỏ vào đúng object managed.

**`findById` khác `getReferenceById` thế nào?** Đây là một cặp hay bị hỏi kèm. `findById` chạy SELECT ngay (hoặc lấy từ first-level cache nếu đã có). `getReferenceById` (trong JPA là `em.getReference`) thì **không chạy SQL nào**. Nó chỉ trả về một **proxy**, tức một object giả đứng thay chỗ entity, chỉ biết mỗi id (cơ chế proxy sẽ giải thích kỹ ở [mục 3](#3-lazy-loading-lazyinitializationexception-và-open-session-in-view)). Log thật từ `LazyLoadingTest`: *"class thật của reference: com.tutorial.dataaccess.domain.Account$HibernateProxy, đã khởi tạo? false, số câu SQL = 0"*. Chỉ khi gọi `getAccountNo()` thì mới ra một câu SELECT.

Công dụng chính của nó là gán khoá ngoại. Khi tạo lệnh mới, bạn chỉ cần `account_id` để ghi vào bảng lệnh, không cần biết gì khác về tài khoản. Viết `order.setAccount(accountRepository.getReferenceById(accountId))` thì Hibernate chỉ INSERT lệnh, không tốn SELECT tài khoản. Cái giá là nếu id không tồn tại, lỗi không lộ ra ngay: nó chỉ xuất hiện khi proxy được khởi tạo (`EntityNotFoundException`), hoặc khi DB kiểm tra khoá ngoại lúc INSERT.

**Cascade: khi persist/merge/remove cha, thao tác có lan sang con không?** Tới giờ ta mới nói `persist` và `merge` trên **một** entity. Nhưng `TradeOrder` có danh sách `executions`; persist lệnh thì các lần khớp mới tạo có được persist theo không? Mặc định là **không**: JPA không lan thao tác nào qua quan hệ, trừ khi bạn khai báo `cascade` trên annotation quan hệ. **Có sáu kiểu cascade (`CascadeType`), mỗi kiểu ứng với một thao tác của `EntityManager`:**
1. **`PERSIST`**: `persist(cha)` thì persist luôn các con mới.
2. **`MERGE`**: `merge(cha)` thì merge luôn các con; đây là thứ làm `save()` một **aggregate** detached (một cụm cha và các con luôn được lưu cùng nhau, như lệnh và các lần khớp) lưu được cả con.
3. **`REMOVE`**: `remove(cha)` thì remove luôn các con.
4. **`REFRESH`**: `refresh(cha)` thì đọc lại cả con từ DB.
5. **`DETACH`**: `detach(cha)` thì gỡ cả con khỏi persistence context.
6. **`ALL`**: gồm cả năm kiểu trên.

Đi kèm cascade còn một cờ riêng hay bị hỏi chung là **`orphanRemoval = true`**: con bị gỡ khỏi collection của cha (trở thành "mồ côi") thì bị DELETE, dù cha vẫn còn. Mapping thật trong module:

```java
// TradeOrder.java (module ví dụ)
@OneToMany(mappedBy = "order", cascade = CascadeType.ALL, orphanRemoval = true)
private List<Execution> executions = new ArrayList<>();

@ManyToOne(fetch = FetchType.LAZY)        // KHÔNG cascade: lưu lệnh không được phép tạo/xoá tài khoản
private Account account;
```

Đọc mapping này: lệnh **sở hữu** các lần khớp của nó (một lần khớp không có nghĩa khi đứng một mình), nên `ALL` cộng `orphanRemoval` là hợp lý: persist lệnh thì lần khớp mới được INSERT theo, xoá lệnh thì lần khớp bị xoá theo, `order.getExecutions().remove(e)` thì `e` bị DELETE. Ngược lại, tài khoản là dữ liệu sống độc lập, nên quan hệ `account` không có cascade nào. Quy tắc tóm gọn: **cascade đi từ cha xuống con trong một aggregate (`@OneToMany` composition), không bao giờ đi ngược lên qua `@ManyToOne`**. Sự cố 2 ở 2.4 là hậu quả cụ thể khi vi phạm quy tắc này. Với EF Core, khái niệm gần nhất là cascade delete cấu hình qua `OnDelete(DeleteBehavior.Cascade)`, nhưng EF tự đưa con mới vào change tracker khi bạn `Add(cha)`, còn JPA thì phải khai `PERSIST` mới làm vậy.

### 2.3. Vì sao thiết kế như vậy — trade-off

- **Vì sao `merge` trả về object khác thay vì biến chính object truyền vào thành managed?** Vì identity guarantee: context có thể **đã có** một object managed cho id đó. Nếu biến object truyền vào thành managed, context sẽ có hai object cho cùng một row. Copy state vào bản managed duy nhất giữ được bất biến "một row, một object". Cái giá là API dễ dùng sai.
- **Vì sao Spring Data đoán `isNew` qua id/version thay vì hỏi DB?** Hỏi DB mỗi lần `save()` tốn một round-trip cho trường hợp phổ biến nhất (id do DB/sequence sinh). Quy ước "id null là mới" miễn phí và đúng cho 95% entity. Cái giá rơi vào entity id tự gán, và Spring Data đưa lối thoát là `Persistable`.
- **`save()` hay gọi `persist`/`merge` trực tiếp?** `save()` tiện nhưng che mất ý định. Một số đội (theo khuyến nghị của Vlad Mihalcea) dùng repository tuỳ biến chỉ có `persist()` và `merge()` để không bao giờ vô tình merge entity mới. Với entity đang managed, gọi `save()` là thừa: nó đi nhánh `merge`, thấy entity đã có trong context nên không SELECT, nhưng vẫn tốn chi phí copy state và làm người đọc tưởng cần thiết.

### 2.4. Khi chạy thật (production): lỗi hay gặp, triệu chứng, cách phát hiện, cách sửa

**Sự cố 1: import chậm gấp đôi.**
- *Triệu chứng.* Số câu SQL gấp đôi số bản ghi; ngay trước mỗi INSERT là một SELECT theo khoá chính.
- *Cách phát hiện.* Bật `spring.jpa.show-sql` cho một lô nhỏ và đọc log. Hoặc dùng Hibernate Statistics, so tổng số câu SQL đã chạy với số entity được insert: nếu số đầu gấp đôi số sau thì gần như chắc chắn là bẫy này.
- *Cách sửa.* Implement `Persistable`, thêm `@Version`, hoặc gọi thẳng `em.persist()` cho luồng import.

> 📎 **Để tra mã nguồn (không cần thuộc):** hai con số đó là `Statistics.getPrepareStatementCount()` và `Statistics.getEntityInsertCount()`.

**Sự cố 2: "detached entity passed to persist".**
- *Triệu chứng.* Lưu một entity có quan hệ thì nhận `PersistentObjectException` (Spring bọc lại thành `InvalidDataAccessApiUsageException`).
- *Nguyên nhân thường gặp.* Client gửi JSON kèm `account: {id: 5}`, Jackson dựng ra một object `Account` có sẵn id. Nếu quan hệ được đánh `CascadeType.PERSIST` (hoặc `ALL`), lời gọi `persist` lan sang object `Account` này. Mà `persist` không nhận object đã có id, nên nổ lỗi.
- *Cách sửa.* Gán quan hệ bằng `getReferenceById(5)` thay vì dùng object dựng từ JSON. Và đừng đặt cascade `PERSIST`/`ALL` trên `@ManyToOne` trỏ tới dữ liệu tham chiếu như tài khoản hay danh mục: lưu một lệnh không bao giờ nên kéo theo việc tạo tài khoản.

**Sự cố 3: PUT ghi đè dữ liệu bằng null.**
- *Nguyên nhân.* Controller nhận DTO thiếu vài field, map thành entity rồi `save()`. Entity này có id nên đi nhánh `merge`, mà `merge` chép **mọi** thuộc tính, kể cả những field đang null vì client không gửi. Dữ liệu thật bị đè bằng null.
- *Cách sửa.* Load entity managed từ DB, chỉ set những field được phép sửa, phần còn lại để dirty checking lo. Kiểm tra thêm version client gửi lên để không ghi đè thay đổi của người khác.

### 2.5. Chuỗi follow-up interviewer hay hỏi tiếp

**Hỏi: Entity đang managed thì có cần gọi `save()` không?**
Không. Dirty checking lo việc đó khi flush. Gọi `save()` đi nhánh `merge`, thấy entity đã ở trong context nên trả về chính nó; vô hại nhưng thừa. Ngoại lệ: muốn có id ngay hoặc muốn lỗi constraint nổ sớm thì dùng `saveAndFlush()`.

**Hỏi: `merge` một entity detached mà DB đã bị người khác sửa thì sao?**
Phụ thuộc vào việc entity có `@Version` hay không. Nếu có, merge SELECT ra bản managed mang version mới hơn (vì người kia đã sửa và tăng version). Hibernate so version của object detached với version đó, thấy lệch nên ném `OptimisticLockException` (Spring bọc thành `ObjectOptimisticLockingFailureException`). Nếu không có `@Version`, merge chép đè lặng lẽ và thay đổi của người kia mất luôn. Hiện tượng này gọi là **lost update**, bàn kỹ ở [mục 6](#6-optimistic-vs-pessimistic-locking).

**Hỏi: `getReferenceById` với id không tồn tại thì sao?**
Không lỗi ngay, vì không có SQL. Lỗi xuất hiện khi chạm vào thuộc tính của proxy (`EntityNotFoundException: Unable to find ... with id ...`), hoặc khi INSERT bản ghi con vi phạm khoá ngoại. Vì vậy chỉ dùng khi bạn tin id hợp lệ (đã kiểm tra quyền/tồn tại ở chỗ khác) hoặc chấp nhận để DB bắt lỗi FK.

**Hỏi: Vì sao `isNew` dựa vào version trước id?**
Vì version là tín hiệu chính xác hơn: entity id tự gán vẫn có version null lúc mới tạo, và Hibernate tự đặt version (0) khi persist. Có version thì entity id tự gán không bị SELECT thừa. Nếu version là `long` primitive (mặc định 0, không bao giờ null) thì Spring Data bỏ qua version và quay về xét id.

**Hỏi: `saveAll()` có batch không?**
Không tự nó. Mã nguồn `saveAll` chỉ là vòng `for` gọi `save()` từng phần tử. Có batch hay không phụ thuộc cấu hình `hibernate.jdbc.batch_size` và chiến lược sinh id ([mục 5](#5-id-generation-và-batch-insert)).

### 2.6. Trả lời mẫu

**Bản 30 giây.** *"persist dành cho entity mới: nó biến chính object bạn đưa vào thành managed và không trả gì. merge dành cho entity detached: nó tìm hoặc SELECT bản managed cùng id, chép dữ liệu sang đó rồi trả về bản managed, còn object bạn đưa vào vẫn detached. save() của Spring Data chọn giữa hai cái này dựa vào isNew: có @Version thì version null là mới, không có thì id null là mới. Hệ quả là phải luôn dùng giá trị trả về của save, và entity tự gán id sẽ tốn thêm một câu SELECT mỗi lần lưu."*

**Bản 2 phút.** *"save() trong SimpleJpaRepository thực ra chỉ là một câu if. Nó hỏi isNew: nếu entity có @Version kiểu wrapper thì version null là mới, còn không thì id null hoặc bằng 0 là mới. Mới thì gọi persist, chính object đó thành managed. Không mới thì gọi merge: Hibernate tìm bản managed cùng id, chưa có thì SELECT, chép dữ liệu sang và trả về bản managed đó. Merge buộc phải trả object khác vì persistence context có thể đã giữ một object cho id đó rồi, mà một row chỉ được có một object.*

*Tôi từng gặp hai bẫy từ chỗ này. Bẫy thứ nhất là quên dùng giá trị trả về: code sửa tiếp trên object detached nên thay đổi không được lưu. Bẫy thứ hai là entity tự gán id, ví dụ mã hoá đơn: id luôn có giá trị nên isNew luôn trả false, mỗi lần save là một SELECT rồi mới INSERT, import một triệu dòng thành hai triệu câu SQL. Tôi sửa bằng cách implement Persistable hoặc thêm @Version. Ngoài ra, khi chỉ cần gán khoá ngoại, tôi dùng getReferenceById để có một proxy mà không tốn câu SELECT nào."*

▶ Chạy thử: `mvn -q -f 07-data-access/examples/pom.xml test -Dtest=PersistenceContextTest` (detached/merge: `merged == detached: false`) và `-Dtest=LazyLoadingTest` (proxy `Account$HibernateProxy` của `getReferenceById`, 0 câu SQL tới khi gọi getter).

📖 Bản full: [Phần 4](../07-data-access/01-jpa-hibernate.md#phần-4-persist-vs-merge-save-của-spring-data)

---

## 3. Lazy loading, LazyInitializationException và Open Session In View

**Interviewer muốn kiểm tra gì.** *"FetchType mặc định là gì? `LazyInitializationException` xảy ra khi nào, sửa thế nào?"* rồi thường hỏi tiếp *"Open Session In View là gì, nên bật hay tắt?"*. Họ muốn nghe bạn giải thích **proxy** hoạt động ra sao (cái gì thay chỗ entity thật, khi nào nó chạy SQL), và quan trọng hơn là bạn sửa lỗi đúng cách (fetch có chủ đích) chứ không phải "đổi sang EAGER cho hết lỗi".

### 3.1. Bài toán cụ thể

API `GET /orders/{id}` trả về lệnh kèm danh sách lần khớp. Service:

```java
@Transactional(readOnly = true)
public TradeOrder getOrder(Long id) {
    return orderRepository.findById(id).orElseThrow();   // transaction đóng khi return
}
// controller trả TradeOrder ra, Jackson gọi getExecutions() để serialize
```

Trên máy dev chạy bình thường. Một bạn trong team đặt `spring.jpa.open-in-view=false` theo khuyến nghị, và API này nổ `LazyInitializationException`. Bạn khác "sửa" bằng `@OneToMany(fetch = EAGER)`; hết lỗi ở đây, nhưng màn hình danh sách 500 lệnh (vốn không cần executions) chậm hẳn đi. Muốn sửa đúng phải hiểu lazy loading được hiện thực thế nào.

### 3.2. Bên trong hoạt động thế nào — đi từng bước

"Lazy" nghĩa là chưa load quan hệ ngay, chờ tới lúc bạn thật sự dùng. Câu hỏi then chốt là: trong lúc chờ, field `account` hay `executions` chứa cái gì, và cái đó cần gì để tự load được về sau? Trả lời được câu này thì `LazyInitializationException` và OSIV đều trở nên hiển nhiên.

**Cần nhớ:** LAZY/EAGER mặc định, proxy, `LazyInitializationException`, Open Session In View (`spring.jpa.open-in-view`), `JOIN FETCH` / `@EntityGraph`.

**Mặc định của JPA (phải thuộc lòng).** Quy tắc dễ nhớ theo đuôi tên annotation: quan hệ kết thúc bằng **One** (`@ManyToOne`, `@OneToOne`) mặc định là **EAGER**, tức load ngay; quan hệ kết thúc bằng **Many** (`@OneToMany`, `@ManyToMany`) mặc định là **LAZY**. Trong code mẫu, `TradeOrder.account` được chủ động đặt `fetch = FetchType.LAZY` để đi ngược mặc định (lý do ở 3.3).

**Có hai FetchType và bốn loại quan hệ, nên phải thuộc bốn mặc định:**

```java
@ManyToOne                 private Account account;        // mặc định EAGER  (đuôi "One")
@OneToOne                  private Profile profile;        // mặc định EAGER  (đuôi "One")
@OneToMany(mappedBy = "order") private List<Execution> executions; // mặc định LAZY (đuôi "Many")
@ManyToMany                private Set<Tag> tags;          // mặc định LAZY   (đuôi "Many")
@Basic                     private String symbol;          // cột thường: mặc định EAGER (lazy cần bytecode enhancement, xem 3.5)

@ManyToOne(fetch = FetchType.LAZY) private Account account; // cách viết khuyến nghị: tự đặt LAZY cho quan hệ "One"
```

Bốn dòng đầu là bốn loại quan hệ với mặc định của chúng; dòng `@Basic` nhắc rằng cột thường cũng có FetchType nhưng gần như luôn được load cùng entity; dòng cuối là cách bạn sẽ viết trong code thật. Cần phân biệt rõ: **FetchType chỉ trả lời câu hỏi "load lúc nào"** (ngay hay khi chạm vào), còn **"load bằng câu SQL nào"** (JOIN trong cùng câu, query riêng, hay gom theo lô) là chuyện của cách bạn viết query, chủ đề của mục 4. So với EF Core thì ngược lại hẳn: EF không load navigation nào cả trừ khi bạn `Include()` hoặc bật lazy-loading proxies; JPA thì có quan hệ load ngay theo mặc định.

**Với quan hệ đơn như `@ManyToOne`, chỗ trống được lấp bằng một proxy.** Khi load một `TradeOrder`, Hibernate đọc được cột `account_id = 1` trong row, nhưng không load `Account`. Thay vào đó, nó gán vào field `account` một **proxy**: một object "đóng thế" cho `Account`. Cụ thể, proxy là một class con của `Account` được sinh ra lúc chạy bằng thư viện sinh bytecode ByteBuddy (nên tên class có dạng `Account$HibernateProxy`). Proxy chỉ biết hai thứ: id của tài khoản, và tham chiếu tới Session đã tạo ra nó. Vì là class con, nó override mọi method của `Account`, nên mỗi lời gọi method trên proxy đều bị chặn lại và đi qua hai bước kiểm tra:

- **Bước 1: có phải lời gọi lấy id không?** Nếu proxy chưa được khởi tạo mà bạn gọi đúng method lấy id (`getId()`), nó trả id luôn, vì id đã có sẵn trong proxy, không cần hỏi DB.
- **Bước 2: mọi method khác thì phải khởi tạo proxy.** `getAccountNo()`, `getBalance()`... đều cần dữ liệu thật. Lúc khởi tạo, proxy kiểm tra Session của nó: nếu proxy không còn gắn với Session nào, hoặc Session đã đóng, nó ném `LazyInitializationException`. Chỉ khi Session còn mở, nó mới chạy SELECT theo id, giữ object `Account` thật vừa load làm "đích", và từ đó mọi lời gọi được chuyển sang đích này. (Có thêm một lối tắt nguy hiểm là `hibernate.enable_lazy_load_no_trans`, bàn ở bảng 3.4.)

Điều cần rút ra: **proxy tự load được chỉ khi Session đã tạo ra nó còn mở**. Trong Spring, Session sống theo transaction, nên ra khỏi transaction là proxy hết đường load.

**Nếu muốn nhìn hai bước này trong mã nguồn** (để đối chiếu, không cần nhớ). Bước 1:

```java
// org.hibernate.proxy.pojo.BasicLazyInitializer#invoke (Hibernate 6.6, rút gọn)
if ( params == 0 ) {
    ...
    else if ( isUninitialized() && method.equals( getIdentifierMethod ) ) {
        return getIdentifier();          // getId() trả id ngay, KHÔNG chạy SQL
    }
}
// các method khác -> getImplementation() -> initialize()
```

Bước 2, ba nhánh theo đúng thứ tự đã kể: lối tắt `enable_lazy_load_no_trans`, hai trường hợp ném exception, rồi mới tới SELECT:

```java
// org.hibernate.proxy.AbstractLazyInitializer#initialize (Hibernate 6.6, rút gọn)
if ( !initialized ) {
    if ( allowLoadOutsideTransaction ) {          // hibernate.enable_lazy_load_no_trans
        permissiveInitialization();
    }
    else if ( session == null ) {
        throw new LazyInitializationException( "Could not initialize proxy ["
                + entityName + "#" + id + "] - no session" );
    }
    else if ( !session.isOpenOrWaitingForAutoClose() ) {
        throw new LazyInitializationException( "Could not initialize proxy ["
                + entityName + "#" + id + "] - the owning session was closed" );
    }
    ...
    else {
        target = session.immediateLoad( entityName, id );   // SELECT ... where id=?
        initialized = true;
    }
}
```

**Với collection, chỗ trống được lấp bằng một wrapper.** Field `executions` lúc chạy không phải `ArrayList` mà là một **wrapper collection** của Hibernate, cũng implement `List`. Ban đầu nó rỗng và đánh dấu "chưa khởi tạo". Khi bạn gọi `size()`, `iterator()` hay `get()`, nó tự khởi tạo bằng cách chạy `select ... from executions where order_id=?` và đổ dữ liệu vào. Cũng như proxy, việc này cần Session còn mở; nếu Session đã đóng, nó ném lỗi với thông điệp *"could not initialize proxy - no Session"*.

> 📎 **Để tra mã nguồn (không cần thuộc):** chặn lời gọi trên proxy: `BasicLazyInitializer#invoke`; khởi tạo proxy: `AbstractLazyInitializer#initialize` → `session.immediateLoad`; wrapper collection cho `List` là `PersistentBag`, khởi tạo qua `AbstractPersistentCollection#initialize`.

**Trace lỗi bằng log thật từ `LazyLoadingTest`.** Bảng dưới tái hiện đúng tình huống ở 3.1: load trong transaction, dùng ngoài transaction.

| Bước | Code | Trạng thái | SQL / kết quả thật |
|---|---|---|---|
| 1 | `tx.execute(s -> orders.findById(id))` | Transaction mở, Session mở | `select to1_0.id,to1_0.account_id,...,to1_0.symbol from trade_orders to1_0 where to1_0.id=?` |
| 2 | Transaction commit, trả về `order` | Session đóng; `order` detached; `executions` là wrapper chưa khởi tạo | `[INFO] executions đã được khởi tạo chưa? false` |
| 3 | `order.getExecutions().size()` | Wrapper cần Session để chạy SQL, Session đã đóng | `LazyInitializationException: failed to lazily initialize a collection of role: com.tutorial.dataaccess.domain.TradeOrder.executions: could not initialize proxy - no Session` |

Nếu làm cùng thao tác đó **trong** transaction thì mọi thứ chạy bình thường, đổi lại tốn thêm một câu SQL: *"trong transaction: 1 execution, số câu SQL = 2 (1 lệnh + 1 lazy load)"*.

Vì proxy là class con của entity, entity phải thoả ba ràng buộc: class **không được `final`**, các method **không được `final`** (nếu không ByteBuddy không override được để chặn lời gọi), và phải có constructor không tham số, ít nhất là `protected`.

**Vậy tại sao ví dụ ở 3.1 lại chạy được trên máy dev?** Vì Spring Boot mặc định bật **Open Session In View (OSIV)**: một pattern giữ `EntityManager` mở **suốt cả HTTP request**, không chỉ trong transaction. Mặc định này (`spring.jpa.open-in-view=true`) gây tranh cãi tới mức Spring Boot in một cảnh báo lúc khởi động (nguyên văn trong Spring Boot 3.5):

```
spring.jpa.open-in-view is enabled by default. Therefore, database queries may be performed
during view rendering. Explicitly configure spring.jpa.open-in-view to disable this warning
```

Cơ chế là một interceptor của Spring MVC chạy trước và sau mỗi request. Trước khi controller chạy, interceptor tạo sẵn một `EntityManager` và "gắn" nó vào thread đang xử lý request, thông qua chỗ lưu theo thread đã gặp ở mục 1.5. Nó chỉ gỡ ra và đóng lại sau khi response đã ghi xong.

Hệ quả nối tiếp nhau như sau. Khi service `@Transactional` chạy, `JpaTransactionManager` thấy thread đã có sẵn EntityManager nên **dùng lại** nó thay vì tạo mới. Transaction commit xong, EntityManager đó **vẫn mở**, vì người sở hữu nó là interceptor chứ không phải transaction. Nên khi Jackson gọi `getExecutions()` để serialize, wrapper vẫn tìm thấy Session còn mở và chạy được SQL. Chỉ có điều câu SQL này chạy ở chế độ auto-commit, **ngoài mọi transaction**. Đó là lý do ví dụ ở 3.1 "chạy bình thường" trên một project Boot mặc định, và nổ ngay khi tắt OSIV.

**Nếu muốn nhìn interceptor này trong mã nguồn** (để đối chiếu, không cần nhớ):

```java
// org.springframework.orm.jpa.support.OpenEntityManagerInViewInterceptor#preHandle (Spring 6.2, rút gọn)
EntityManagerFactory emf = obtainEntityManagerFactory();
if (TransactionSynchronizationManager.hasResource(emf)) {
    // đã có EntityManager gắn thread: chỉ đánh dấu tham gia
} else {
    EntityManager em = createEntityManager();
    EntityManagerHolder emHolder = new EntityManagerHolder(em);
    TransactionSynchronizationManager.bindResource(emf, emHolder);   // gắn EM vào thread cho cả request
}
// afterCompletion(): unbindResource rồi đóng EntityManager
```

> 📎 **Để tra mã nguồn (không cần thuộc):** interceptor là `OpenEntityManagerInViewInterceptor` (`preHandle` gắn, `afterCompletion` gỡ và đóng); chỗ lưu theo thread là `TransactionSynchronizationManager` (`bindResource` / `unbindResource`).

### 3.3. Vì sao thiết kế như vậy — trade-off

- **Vì sao quan hệ "One" mặc định EAGER?** Đây là di sản của JPA 1.0: hồi đó proxy cho quan hệ đơn chỉ là tính năng tuỳ chọn của nhà cung cấp, nên spec chọn EAGER cho chắc ăn. Ngày nay đó bị coi là một mặc định tồi, vì hai lý do. Thứ nhất, EAGER được quyết định ở mức mapping, nên nó áp dụng cho **mọi** chỗ load entity và **không tắt được** trong một câu query cụ thể. Thứ hai, nó gây N+1 ngầm: JPQL `select c from Comment c`, với `@ManyToOne Post post` để EAGER, sẽ chạy thêm một SELECT cho mỗi post khác nhau, dù code không có vòng lặp nào. Best practice là **đặt mọi quan hệ về LAZY**, rồi mỗi use case tự fetch chủ động thứ nó cần ([mục 4](#4-n1-và-bốn-cách-sửa)).
- **Vì sao dùng proxy thay vì để null?** Proxy cho phép gọi `order.getAccount().getId()` mà không chạy SQL, và cho phép gán khoá ngoại bằng `getReference`. Nhưng proxy cũng có cái giá. `getClass()` trả về class proxy chứ không phải `Account`, nên `equals` nào so `getClass()` sẽ cho kết quả sai; hãy dùng `Hibernate.getClass()` hoặc `instanceof`. Với kế thừa, `instanceof` cũng có thể sai, vì proxy được sinh từ lớp cha nên không phải instance của lớp con thật. Và entity không được `final`.
- **Vì sao `@OneToOne(mappedBy)` khai LAZY mà vẫn load ngay?** Phía `mappedBy` là phía không giữ cột khoá ngoại. Khi load nó, Hibernate không biết row bên kia có tồn tại hay không, trong khi nó buộc phải chọn giữa gán `null` hoặc gán proxy. Muốn biết thì phải query, mà đã query thì lazy mất ý nghĩa. Cách thoát là dùng `@MapsId` (hai bảng dùng chung khoá chính) và chỉ map phía owning, hoặc bật bytecode enhancement.
- **OSIV: đổi sự tiện lợi lấy tài nguyên.** OSIV giúp người mới không gặp exception, và view server-side (Thymeleaf) được truy cập quan hệ tự do. Cái giá là connection bị giữ lâu, N+1 ẩn ở tầng serialize, và query chạy ngoài transaction. Với REST API, tôi luôn tắt (`spring.jpa.open-in-view=false`).

### 3.4. Khi chạy thật (production): lỗi hay gặp, triệu chứng, cách phát hiện, cách sửa

**Sự cố 1: pool connection cạn vì OSIV.**
- *Triệu chứng.* Dưới tải, log đầy dòng `HikariPool-1 - Connection is not available, request timed out after 30000ms (total=10, active=10, idle=0, waiting=37)`, nghĩa là cả 10 connection đều đang bận và 37 thread đang xếp hàng chờ. Lạ ở chỗ CPU của DB lại thấp, tức DB không hề bận.
- *Nguyên nhân.* Request lazy-load một lần ở controller, và từ lúc đó **connection bị giữ tới hết request**, vì với cấu hình mặc định Spring chỉ trả connection khi EntityManager đóng. Nếu sau đó controller gọi HTTP sang một service khác mất 2 giây, connection nằm chết suốt 2 giây đó. Pool 10 connection, mỗi request giữ 2 giây, thì trần của cả hệ thống chỉ còn 5 request/giây.
- *Cách phát hiện.* Metric `hikaricp_connections_active` luôn sát giá trị max, và `hikaricp_connections_usage_seconds` (thời gian mỗi lần mượn connection) dài bất thường. Lấy thread dump sẽ thấy các thread đang giữ connection lại đứng chờ ở `SocketInputStream.read` của HTTP client, không phải ở JDBC.
- *Cách sửa.* Tắt OSIV, fetch đủ dữ liệu trong service, và map sang DTO trước khi rời transaction.

**Sự cố 2: N+1 ẩn lúc serialize.**
- *Triệu chứng.* Endpoint trả 200 phần tử chạy tới 201 câu SQL, trong khi code service chỉ có một `findAll`. Những câu còn lại phát sinh bên trong Jackson, lúc nó duyệt quan hệ lazy để ghi JSON (OSIV đang bật nên không ai báo lỗi).
- *Cách phát hiện.* Ghi log SQL kèm trace id của request (qua MDC), hoặc xem APM: các span SQL nằm **sau** span của service.
- *Cách sửa.* DTO projection hoặc `@EntityGraph`.

**Sự cố 3: `LazyInitializationException` trong `@Async` hoặc thread pool.** Entity được truyền sang một thread khác, mà Session gắn theo thread nên thread mới không có Session nào. Cách sửa là truyền **id** sang thread kia rồi load lại trong transaction của chính thread đó, hoặc truyền DTO.

Tổng hợp lại, đây là các cách người ta hay dùng để "chữa" `LazyInitializationException`, cái nào đúng cái nào sai:

| Cách | Đánh giá | Vì sao |
|---|---|---|
| JOIN FETCH / `@EntityGraph` trong query của use case | Đúng | Dữ liệu cần dùng có sẵn trước khi Session đóng, một câu SQL |
| Map sang DTO ngay trong service (trong transaction) | Đúng, sạch nhất | Tầng web không còn biết gì về lazy loading |
| `Hibernate.initialize(order.getExecutions())` trong service | Chấp nhận được | Đúng nhưng vẫn là một query riêng; dễ thành N+1 trong vòng lặp |
| Đổi sang `EAGER` | Sai | Hết lỗi ở đây nhưng load thừa và N+1 ở mọi chỗ khác |
| `hibernate.enable_lazy_load_no_trans=true` | Sai | Mỗi lần lazy load mở Session + connection tạm, ngoài transaction: N+1 tệ hơn, dữ liệu không nhất quán |
| Bật lại OSIV | Sai cho REST API | Che lỗi bằng cách giữ connection suốt request |

### 3.5. Chuỗi follow-up interviewer hay hỏi tiếp

**Hỏi: Gọi `order.getAccount().getId()` có chạy SQL không?**
Không. Proxy đã biết sẵn id (Hibernate đọc từ cột `account_id` lúc load lệnh), và như bước 1 ở 3.2, lời gọi getter định danh được trả lời ngay mà không khởi tạo proxy. Gọi `getAccountNo()` thì có SQL. Cẩn thận với một ngoại lệ ngầm: nếu bạn tự viết `toString()` hay `equals()` mà chạm vào field khác ngoài id, gọi chúng sẽ khởi tạo proxy.

**Hỏi: Tại sao entity JPA không nên là `final` hay `record`?**
Vì lazy loading cần sinh class con (proxy) override các method để chặn lời gọi, và `final` class hay `final` method khiến việc này không làm được. `record` còn thêm hai vấn đề: nó bất biến, trong khi dirty checking dựa vào việc bạn sửa được entity; và nó không có constructor không tham số, trong khi Hibernate cần tạo object rỗng trước rồi mới set từng field. Record rất hợp làm **DTO projection** và `@Embeddable` (từ Hibernate 6.2), nhưng không hợp làm entity.

**Hỏi: OSIV bật thì query trong controller chạy trong transaction nào?**
Không trong transaction nào cả. EntityManager vẫn mở nhưng transaction đã commit, nên JDBC chạy ở chế độ auto-commit, mỗi câu SQL tự là một transaction riêng. Hệ quả là hai lần lazy load liên tiếp có thể thấy hai trạng thái dữ liệu khác nhau. Và nếu bạn sửa entity trong controller, sẽ không có flush nào lưu nó, trừ khi sau đó có một transaction khác dùng lại chính EntityManager đó và flush luôn thay đổi này; đây là một nguồn bug rất khó hiểu.

**Hỏi: Tắt OSIV thì có hệ quả gì cần chuẩn bị?**
Mọi chỗ đang dựa vào lazy loading ngoài service sẽ nổ `LazyInitializationException`. Đó là điều tốt: nó chỉ ra chính xác chỗ fetch chưa đủ. Cách chuyển an toàn: tắt ở môi trường test trước, chạy integration test, sửa từng chỗ bằng EntityGraph/DTO.

**Hỏi: `FetchType.LAZY` trên thuộc tính thường (`@Basic(fetch = LAZY)` cho cột BLOB) có tác dụng không?**
Mặc định là không, Hibernate vẫn load cột đó cùng với entity. Lý do: field thường không thể thay bằng proxy như quan hệ, nên muốn lazy cho thuộc tính cơ bản thì phải dùng **bytecode enhancement**, tức để plugin `hibernate-enhance-maven-plugin` (bật `enableLazyInitialization`) sửa bytecode của entity lúc build để chặn getter. Phương án thực dụng hơn: tách cột lớn ra một entity riêng, nối bằng quan hệ `@OneToOne` hoặc `@ManyToOne` lazy; hoặc dùng projection không select cột đó.

**Hỏi: `@EntityGraph` kiểu FETCH và LOAD khác gì?**
Khác ở cách đối xử với những thuộc tính **không** nằm trong graph. Với `EntityGraphType.FETCH` (mặc định của Spring Data), thuộc tính trong graph được fetch, còn mọi thuộc tính ngoài graph bị coi là LAZY. Với `LOAD`, thuộc tính ngoài graph giữ nguyên FetchType khai báo trong mapping. Nếu bạn đã đặt mọi quan hệ về LAZY thì hai kiểu cho kết quả như nhau; khác biệt chỉ lộ ra khi mapping còn quan hệ EAGER.

### 3.6. Trả lời mẫu

**Bản 30 giây.** *"Mặc định @ManyToOne và @OneToOne là EAGER, còn collection là LAZY. Tôi đặt hết về LAZY, vì EAGER không tắt được trong từng query và hay gây N+1 ngầm. Với quan hệ đơn, Hibernate đặt vào đó một proxy là class con sinh bằng ByteBuddy; với collection thì là một wrapper collection của Hibernate. Chạm vào chúng thì chúng mới chạy SQL, và việc đó cần Session còn mở; nếu transaction đã đóng thì ra LazyInitializationException. Cách sửa đúng là fetch đủ bằng JOIN FETCH hay EntityGraph, hoặc map sang DTO ngay trong service. Spring Boot bật Open Session In View mặc định nên che mất lỗi này, và tôi luôn tắt nó."*

**Bản 2 phút.** *"Khi load một TradeOrder, Hibernate không load tài khoản mà gán vào field account một proxy, class Account$HibernateProxy, chỉ biết id. Còn executions là một wrapper collection chưa khởi tạo. Gọi getId trên proxy thì nó trả id ngay; gọi getter khác thì nó phải tự khởi tạo: nếu Session còn mở thì chạy SELECT, nếu Session đã đóng thì ném LazyInitializationException với chữ 'no Session'. Trong Spring, Session sống theo transaction, nên trả entity ra controller rồi mới chạm quan hệ lazy là lỗi.*

*Spring Boot che lỗi này bằng Open Session In View, bật mặc định. Một interceptor gắn EntityManager vào thread suốt request, nên lazy load ở controller vẫn chạy được. Nhưng nó chạy ở auto-commit, ngoài transaction, và connection bị giữ tới hết request. Tôi từng thấy pool 10 connection cạn sạch chỉ vì mỗi request lazy-load xong lại gọi HTTP sang service khác mất 2 giây.*

*Nên cách tôi làm là: tắt OSIV, để mọi quan hệ LAZY, và mỗi use case tự quyết định cần fetch gì. Cần entity để sửa thì dùng EntityGraph hoặc JOIN FETCH; chỉ để hiển thị thì dùng DTO projection. Còn đổi sang EAGER hay bật enable_lazy_load_no_trans chỉ là chữa triệu chứng, và sinh ra N+1 ở chỗ khác."*

▶ Chạy thử: `mvn -q -f 07-data-access/examples/pom.xml test -Dtest=LazyLoadingTest` — tái hiện `LazyInitializationException` ngoài transaction (module đặt `open-in-view=false`), cùng thao tác trong transaction ra 2 câu SQL, và proxy của `getReferenceById`.

📖 Bản full: [Phần 6](../07-data-access/01-jpa-hibernate.md#phần-6-fetchtype-lazyinitializationexception-open-session-in-view)

---

## 4. N+1 và bốn cách sửa

**Interviewer muốn kiểm tra gì.** Đây là câu JPA **hay bị hỏi nhất**: *"N+1 là gì, phát hiện và sửa thế nào?"*. Ai cũng kể được JOIN FETCH. Điểm phân loại senior nằm ở follow-up: JOIN FETCH collection kèm phân trang thì sao (`HHH90003004`), fetch hai collection thì sao (`MultipleBagFetchException`), `batch_size` khác JOIN FETCH ở đâu, và khi nào bỏ entity để dùng DTO.

### 4.1. Bài toán cụ thể

Màn hình "Lệnh trong ngày" hiển thị mỗi lệnh kèm tổng khối lượng đã khớp:

```java
List<TradeOrder> orders = orderRepository.findAll();               // 1 query
for (TradeOrder o : orders) {
    int filled = o.getExecutions().stream().mapToInt(Execution::getQuantity).sum();  // mỗi lệnh 1 query
}
```

Máy dev có 10 lệnh: 11 câu SQL, vài mili giây, không ai để ý. Production có 2.000 lệnh mỗi ngày: 2.001 câu SQL. Mỗi round-trip tới DB chỉ khoảng 0,5–1 ms, nhưng nhân lên là 1–2 giây chỉ để chờ mạng, chưa kể mỗi câu chiếm connection. Số câu SQL tăng **tuyến tính theo dữ liệu**, nên không test nào trên dữ liệu nhỏ bắt được.

### 4.2. Bên trong hoạt động thế nào — đi từng bước

Mục 3 đã cho thấy mỗi collection lazy tự chạy một câu SELECT khi bị chạm vào. N+1 chỉ là hệ quả tự nhiên của điều đó khi bạn chạm vào collection của **từng phần tử** trong một danh sách. Ta xem hiện tượng trước, rồi đi qua bốn cách sửa, mỗi cách đánh đổi một thứ khác nhau.

**Cần nhớ:** N+1, `JOIN FETCH`, `@EntityGraph`, `@BatchSize` / `default_batch_fetch_size`, DTO projection, và hai bẫy: phân trang kèm fetch collection, `MultipleBagFetchException`.

**Có bốn cách sửa N+1, chia làm ba hướng.** Trước khi đi sâu, đây là danh sách để bạn trả lời được ngay câu "kể các cách sửa", mỗi cách một dòng code; phần dưới sẽ cho xem SQL thật và giới hạn của từng cách:
1. **`JOIN FETCH` trong JPQL**: lấy cha và con trong một câu. `@Query("select o from TradeOrder o left join fetch o.executions")`
2. **`@EntityGraph`**: khai báo cần fetch gì, không phải viết JPQL, gắn được lên derived query. `@EntityGraph(attributePaths = "executions") List<TradeOrder> findByStatus(Status s);`
3. **Batch fetching**: không sửa query nào, Hibernate gom các lần lazy load thành `where order_id in (...)`. `spring.jpa.properties.hibernate.default_batch_fetch_size=50` hoặc `@BatchSize(size = 50)` trên collection.
4. **DTO projection**: không dùng entity nữa, chỉ select đúng cột cần. `select new com.x.OrderSummary(o.id, o.symbol, count(e)) from TradeOrder o left join o.executions e group by ...`

Cách 1 và 2 cùng một bản chất (một câu LEFT JOIN, nên chung hai bẫy ở cuối mục), cách 3 giảm N câu xuống N/size câu, cách 4 loại bỏ hẳn khả năng lazy load. Còn "đổi sang `FetchType.EAGER`" **không** phải là một cách sửa: như mục 3 đã nói, EAGER trên một câu JPQL vẫn sinh N query phụ.

**Hiện tượng.** Log thật từ `NPlusOneTest`, với 10 lệnh, mỗi lệnh có 3 lần khớp:

```
===== N+1: findAll() rồi duyệt executions =====
Hibernate: select to1_0.id,to1_0.account_id,to1_0.price,to1_0.quantity,to1_0.side,to1_0.status,to1_0.symbol from trade_orders to1_0
Hibernate: select e1_0.order_id,e1_0.id,e1_0.price,e1_0.quantity from executions e1_0 where e1_0.order_id=?
Hibernate: select e1_0.order_id,e1_0.id,e1_0.price,e1_0.quantity from executions e1_0 where e1_0.order_id=?
... (lặp đúng 10 lần)
[KẾT QUẢ] 10 lệnh, 30 executions, số câu SQL = 11 (1 + N = 1 + 10)
```

Câu đầu tiên là "1": lấy danh sách lệnh. Mười câu sau là "N": mỗi vòng lặp chạm vào `executions` của một lệnh, wrapper collection của lệnh đó tự khởi tạo bằng một câu SELECT riêng. Hibernate không biết rằng lát nữa bạn sẽ chạm vào cả 10 cái, nên nó không gom lại.

**Cách 1: JOIN FETCH, lấy cha và con trong cùng một câu.** Chữ `fetch` sau `join` báo cho Hibernate: không chỉ JOIN để lọc, mà dùng luôn dữ liệu bảng con để khởi tạo collection.

```java
@Query("select o from TradeOrder o left join fetch o.executions")
List<TradeOrder> findAllWithExecutions();
```
```
Hibernate: select to1_0.id,to1_0.account_id,e1_0.order_id,e1_0.id,e1_0.price,e1_0.quantity,to1_0.price,
           to1_0.quantity,to1_0.side,to1_0.status,to1_0.symbol
           from trade_orders to1_0 left join executions e1_0 on to1_0.id=e1_0.order_id
[KẾT QUẢ] 10 lệnh (không bị nhân bản thành 30 dòng), 30 executions, số câu SQL = 1
```

Một chi tiết hay bị hỏi: kết quả JOIN từ DB có 30 dòng, vì mỗi lệnh lặp lại 3 lần, một lần cho mỗi lần khớp. Nhưng list trả về chỉ có 10 phần tử. Đó là vì **Hibernate 6 tự loại trùng entity gốc**. Ở Hibernate 5 bạn phải tự viết `select distinct` để có kết quả này.

**Cách 2: `@EntityGraph`, khai báo cần fetch gì mà không viết JPQL.** Cách này rất hợp với derived query (method mà Spring Data tự sinh query từ tên, như `findByStatus`), vì ở đó bạn không có chỗ để viết `join fetch`:

```java
@EntityGraph(attributePaths = "executions")
List<TradeOrder> findByStatus(Status status);
```
```
Hibernate: select ... from trade_orders to1_0 left join executions e1_0 on to1_0.id=e1_0.order_id where to1_0.status=?
[KẾT QUẢ] 10 lệnh, 30 executions, số câu SQL = 1
```

Nhìn câu SQL sinh ra sẽ thấy bên dưới vẫn là LEFT JOIN, nên `@EntityGraph` chịu đúng những giới hạn của JOIN FETCH (hai bẫy ở cuối mục này).

**Cách 3: batch fetching, không bỏ câu phụ mà gom chúng lại.** Bật bằng cấu hình toàn cục `spring.jpa.properties.hibernate.default_batch_fetch_size=5`, hoặc đặt `@BatchSize(size = 5)` trên từng collection. Ý tưởng: khi phải khởi tạo collection của một lệnh, Hibernate nhìn quanh persistence context, thấy còn những lệnh khác cũng đang có collection chưa khởi tạo, nên tiện tay khởi tạo luôn tối đa 4 cái nữa trong cùng một câu `where order_id in (...)`. Điểm mạnh là bạn **không cần sửa query nào**. Log thật từ `BatchFetchSizeTest`, vẫn đúng đoạn code `findAll()` cộng vòng lặp như lúc đầu:

```
Hibernate: select ... from trade_orders to1_0
Hibernate: select e1_0.order_id,e1_0.id,e1_0.price,e1_0.quantity from executions e1_0 where e1_0.order_id in (?,?,?,?,?)
Hibernate: select e1_0.order_id,e1_0.id,e1_0.price,e1_0.quantity from executions e1_0 where e1_0.order_id in (?,?,?,?,?)
[KẾT QUẢ] 10 lệnh, 20 executions, số câu SQL = 3 (1 + 10/5)
```

Vòng lặp chạm lệnh 1, Hibernate khởi tạo luôn lệnh 1 đến 5; vòng lặp tới lệnh 6, nó khởi tạo lệnh 6 đến 10. Tổng số câu là 1 + ⌈N / size⌉ (⌈ ⌉ là làm tròn lên). Với N = 2.000 lệnh và size 50, giá trị hay dùng ngoài thực tế, số câu giảm từ 2.001 xuống 41.

> ⚠️ Trên PostgreSQL, Hibernate 6 có thể bind cả danh sách id thành một tham số mảng (`where order_id = any(?)`) thay vì `in (?,?,...)`; ý nghĩa như nhau, chỉ khác hình dạng SQL trong log, tuỳ dialect.

**Cách 4: DTO projection, không dùng entity nữa.** Màn hình "Lệnh trong ngày" chỉ hiển thị, không sửa gì. Vậy không cần entity, chỉ cần đúng mấy con số. Ta query thẳng ra một DTO và để DB tự làm phép tổng hợp bằng `group by`. Cú pháp `select new <tên class đầy đủ>(...)` bảo Hibernate gọi constructor của DTO cho mỗi dòng kết quả:

```java
@Query("""
       select new com.tutorial.dataaccess.repository.OrderSummary(o.id, o.symbol, o.quantity, count(e))
       from TradeOrder o left join o.executions e
       group by o.id, o.symbol, o.quantity
       order by o.id
       """)
List<OrderSummary> findSummaries();
```
```
Hibernate: select to1_0.id,to1_0.symbol,to1_0.quantity,count(e1_0.id) from trade_orders to1_0
           left join executions e1_0 on to1_0.id=e1_0.order_id group by to1_0.id,to1_0.symbol,to1_0.quantity order by to1_0.id
[KẾT QUẢ] 25 summary, số câu SQL = 1, entity dựng = 0
```

Dòng cuối của log nói lên tất cả: `entity dựng = 0`. Không có entity thì không có snapshot, không có proxy, không có collection lazy nào. N+1 **không thể xảy ra** vì không còn gì để lazy load.

Bốn cách trên giải được bài toán cơ bản. Nhưng JOIN FETCH (và `@EntityGraph`) có hai cái bẫy mà interviewer rất thích hỏi tiếp.

**Bẫy 1: JOIN FETCH collection kèm phân trang.** Thí nghiệm thật: có 6 lệnh, mỗi lệnh 2 lần khớp. Gọi `Page<TradeOrder> pageWithExecutions(PageRequest.of(0, 3))` để lấy trang đầu cỡ 3, với query `select o from TradeOrder o left join fetch o.executions`:

```
WARN  org.hibernate.orm.query : HHH90003004: firstResult/maxResults specified with collection fetch; applying in memory
Hibernate: select to1_0.id,...,e1_0.order_id,e1_0.id,... from trade_orders to1_0 left join executions e1_0 on to1_0.id=e1_0.order_id
Hibernate: select count(to1_0.id) from trade_orders to1_0
[LAB] page size = 3, total = 6
```

Kết quả trả về đúng (3 lệnh, tổng 6), nhưng hãy nhìn câu SELECT: nó **không có `fetch first`/`limit`** nào cả. Câu WARN ngay phía trên giải thích: *"applying in memory"*, tức phân trang được làm trong RAM.

Vì sao Hibernate không để DB cắt? Vì `LIMIT` của DB cắt theo **dòng** của kết quả JOIN, không theo lệnh. Nếu DB cắt `LIMIT 3`, ba dòng đầu có thể là 2 lần khớp của lệnh 1 và 1 lần khớp của lệnh 2. Lệnh 2 khi đó bị cụt mất một phần collection, một kết quả sai mà không ai phát hiện. Để chắc chắn đúng, Hibernate bỏ LIMIT, tải **toàn bộ** kết quả về RAM rồi mới đếm lấy 3 lệnh.

Với 6 lệnh thì vô hại. Với 2 triệu lệnh thì mỗi lần ai đó mở trang 1, ứng dụng tải 2 triệu lệnh kèm toàn bộ executions về heap, rồi OOM. Bạn có thể biến cảnh báo này thành lỗi để bắt từ lúc dev: đặt `spring.jpa.properties.hibernate.query.fail_on_pagination_over_collection_fetch=true` (có từ Hibernate 5.2.13, mặc định `false`).

Cách sửa chuẩn gồm **hai bước**: phân trang trên id của bảng cha trước (không JOIN, nên LIMIT đúng), rồi fetch đầy đủ theo danh sách id đó:

```java
@Query(value = "select o.id from TradeOrder o where o.status = :s",
       countQuery = "select count(o) from TradeOrder o where o.status = :s")
Page<Long> findIdPage(@Param("s") Status s, Pageable pageable);          // LIMIT đúng trên bảng cha

@Query("select o from TradeOrder o left join fetch o.executions where o.id in :ids")
List<TradeOrder> findWithExecutions(@Param("ids") Collection<Long> ids); // fetch đủ, rồi sắp lại theo thứ tự ids
```

Câu thứ hai dùng `where o.id in :ids` nên không cần phân trang nữa. Chỉ có một việc phải tự làm: kết quả `in` không giữ thứ tự, nên bạn sắp lại theo thứ tự của danh sách id.

Còn một cách đơn giản hơn: phân trang bình thường, không JOIN FETCH, và để `default_batch_fetch_size` lo phần collection. Log thật từ `BatchFetchSizeTest` cho trang 1 cỡ 5 gồm ba câu: `select ... order by to1_0.id offset ? rows fetch first ? rows only` (phân trang làm ở DB), `select count(...)` để đếm tổng, rồi đúng **một** câu `where e1_0.order_id in (?,?,?,?,?)` lấy executions cho cả 5 lệnh.

Lưu ý: JOIN FETCH quan hệ **đơn** (`@ManyToOne`, ví dụ `join fetch o.account`) kèm phân trang thì **không** có vấn đề gì, vì mỗi lệnh chỉ có một tài khoản, JOIN không làm tăng số dòng.

**Bẫy 2: JOIN FETCH hai collection kiểu `List` cùng lúc.** Thí nghiệm thật với entity `Post` có hai collection: `List<PostComment> comments` và `List<PostTag> tags`:

```
select p from Post p left join fetch p.comments left join fetch p.tags
-> java.lang.IllegalArgumentException
   | root org.hibernate.loader.MultipleBagFetchException: cannot simultaneously fetch multiple bags:
     [com.tutorial.dataaccess.lab.Post.comments, com.tutorial.dataaccess.lab.Post.tags]
```

Để hiểu lỗi này cần hai khái niệm.

Thứ nhất, **bag** là tên Hibernate gọi một collection không có thứ tự và cho phép phần tử trùng. Mọi field `List` không có `@OrderColumn` đều được Hibernate coi là bag.

Thứ hai, JOIN hai collection cùng lúc tạo ra **tích Descartes**: mỗi comment được ghép với mọi tag. Một post có 50 comment và 20 tag sẽ sinh ra 50 × 20 = 1.000 dòng. Khi dựng lại collection từ 1.000 dòng này, Hibernate phải loại trùng. Nhưng bag cho phép trùng, nên Hibernate không phân biệt được một comment xuất hiện nhiều lần là vì "nó thật sự lặp trong list" hay vì "nó bị JOIN nhân lên với tag". Không thể dựng đúng, nên Hibernate từ chối ngay từ đầu.

Đổi sang `Set` thì hết exception, vì set vốn không có phần tử trùng nên loại trùng an toàn. Nhưng **tích Descartes vẫn còn nguyên**: DB vẫn gửi về 1.000 dòng cho 70 bản ghi thật. Cách đúng là fetch mỗi collection bằng một query riêng trong cùng transaction: query 1 `join fetch p.comments`, query 2 `join fetch p.tags where p in :posts`. Vì cùng persistence context, query 2 trả về đúng các object `Post` đã có (identity map ở mục 1), và Hibernate chỉ việc lấp thêm collection `tags` vào chúng. Hoặc đơn giản là dùng batch fetching.

**Làm sao phát hiện N+1?** Vì N+1 không gây lỗi mà chỉ chậm, bạn phải chủ động đếm:
- Ở môi trường dev, bật log `org.hibernate.SQL=DEBUG` (hoặc `spring.jpa.show-sql`) và nhìn xem có chuỗi câu giống hệt nhau không.
- Bật `hibernate.generate_statistics=true` để có số câu SQL của mỗi Session.
- Cách chắc nhất là viết test **assert số câu SQL** (như `SqlStats` trong module, hoặc thư viện datasource-proxy), để CI báo đỏ ngay khi có người vô tình tạo N+1.
- Ở production, xem APM: một trace có hàng trăm span SQL giống nhau, chỉ khác tham số.

### 4.3. Vì sao thiết kế như vậy — trade-off

Bảng dưới tóm tắt bốn cách vừa đi qua, đặt cạnh nhau để thấy mỗi cách đánh đổi gì:

| Cách | Số SQL | Phân trang | Chi phí / giới hạn | Hợp khi |
|---|---|---|---|---|
| JOIN FETCH | 1 | Sai với collection (cắt trong RAM) | Dữ liệu cha lặp lại trên mỗi dòng con; một collection mỗi query | Cần entity để sửa, kèm một collection, không phân trang |
| `@EntityGraph` | 1 | Như JOIN FETCH | Như JOIN FETCH; gắn được vào derived query | Như trên, muốn tránh viết JPQL |
| Batch fetch size | 1 + ⌈N/size⌉ | Đúng | Vẫn nhiều hơn 1 câu; câu `in` dài | Lưới an toàn toàn cục, dự án nhiều code cũ, phân trang + collection |
| DTO projection | 1 | Đúng | Không dùng được để sửa dữ liệu; phải viết query | Màn hình chỉ đọc, báo cáo, API danh sách |

Vì sao JPA không tự "thông minh" gom hết cho bạn? Vì Hibernate không biết trước bạn sẽ chạm vào quan hệ nào. Lazy theo từng phần tử là mặc định an toàn về bộ nhớ, vì nó không bao giờ load thứ bạn không dùng; cái giá là nguy cơ N+1. Mỗi cách sửa ở trên thực chất là bạn cung cấp thêm cho Hibernate thông tin "use case này cần những gì". Nguyên tắc tôi dùng: **entity để thay đổi dữ liệu, DTO để hiển thị**, và bật `default_batch_fetch_size` (ví dụ 50) ngay từ đầu dự án như lưới an toàn.

### 4.4. Khi chạy thật (production): lỗi hay gặp, triệu chứng, cách phát hiện, cách sửa

**Sự cố 1: API chậm dần theo thời gian mà không ai đụng vào code.**
- *Triệu chứng.* p95 (thời gian mà 95% request nhanh hơn) của `GET /orders` tăng dần từ 50 ms lên 3 giây trong vài tháng, không có lần deploy nào liên quan. CPU của DB không cao, nhưng số query mỗi giây rất lớn. Đây là dấu hiệu điển hình: dữ liệu tăng, số câu SQL tăng theo.
- *Cách phát hiện.* Mở trace của một request trong APM, thấy 1 + N span SQL giống hệt nhau chỉ khác tham số. Hoặc bật tạm `hibernate.generate_statistics` và đọc dòng "N JDBC statements executed".
- *Cách sửa.* Dùng EntityGraph hoặc DTO cho endpoint đó, rồi thêm test assert số câu SQL để nó không quay lại.

**Sự cố 2: mở trang 1 mà OOM.**
- *Triệu chứng.* Chỉ gọi trang đầu tiên của một danh sách mà heap tăng vọt, và log có mã `HHH90003004`.
- *Nguyên nhân.* JOIN FETCH collection kèm `Pageable`, đúng bẫy 1 ở trên.
- *Cách phòng và sửa.* Bật `fail_on_pagination_over_collection_fetch=true`, và grep log production tìm `HHH90003004` để bắt những chỗ đang âm thầm phân trang trong RAM. Sửa bằng phân trang id hai bước hoặc batch fetch size.

**Sự cố 3: query trả hàng chục nghìn dòng cho vài trăm entity.**
- *Triệu chứng.* Một query JOIN FETCH chậm, và lưu lượng mạng từ DB lớn bất thường so với lượng dữ liệu thật.
- *Nguyên nhân.* Tích Descartes khi fetch nhiều collection cùng lúc, thường do ai đó đã đổi `List` sang `Set` để "sửa" `MultipleBagFetchException`.
- *Cách sửa.* Tách thành một query cho mỗi collection.

### 4.5. Chuỗi follow-up interviewer hay hỏi tiếp

**Hỏi: N+1 có xảy ra với `@ManyToOne` không?**
Có, theo hai cách. Cách thứ nhất dễ thấy: quan hệ là LAZY, bạn duyệt list lệnh và gọi `order.getAccount().getAccountNo()`, nên mỗi tài khoản khác nhau tốn một SELECT. Cách thứ hai khó thấy hơn: quan hệ để EAGER theo mặc định, và bạn chạy một câu JPQL không JOIN tới nó. Hibernate chạy câu chính xong, rồi phải chạy thêm một SELECT cho mỗi tài khoản khác nhau để thoả yêu cầu EAGER. Cách thứ hai nguy hiểm hơn, vì trong code không có vòng lặp nào để bạn nghi ngờ.

**Hỏi: `findById` với `@ManyToOne` EAGER thì có N+1 không?**
Không. Khi tải theo id (`em.find`), Hibernate tự sinh câu SQL nên nó thực hiện EAGER bằng một JOIN ngay trong câu SELECT đó. N+1 ngầm chỉ xuất hiện khi tải bằng JPQL hay Criteria, vì lúc đó **chính câu query bạn viết** quyết định có JOIN hay không; nếu bạn không JOIN, Hibernate đành bù bằng các query phụ.

**Hỏi: Tại sao JOIN FETCH kèm phân trang lại phải cắt trong RAM?**
Vì `LIMIT` cắt theo dòng của kết quả sau JOIN, không cắt theo entity cha. Một lệnh có 3 lần khớp chiếm 3 dòng, nên `LIMIT 10` có thể chỉ chứa 4 lệnh, và lệnh cuối bị cụt collection. Để đảm bảo collection luôn đầy đủ, Hibernate bỏ LIMIT, tải hết về rồi tự cắt, kèm cảnh báo `HHH90003004`.

**Hỏi: Sửa `MultipleBagFetchException` bằng cách đổi sang `Set` có ổn không?**
Hết exception nhưng không hết vấn đề, vì tích Descartes vẫn sinh M × K dòng. Collection nhỏ thì chấp nhận được; collection lớn thì nên tách query hoặc dùng batch fetching. Ngoài ra `Set` còn đòi entity con có `equals`/`hashCode` viết đúng, một chủ đề dễ sai riêng của nó.

**Hỏi: `default_batch_fetch_size` nên đặt bao nhiêu?**
Thường trong khoảng 16–100. Quá nhỏ thì vẫn còn nhiều query. Quá lớn thì câu `in` rất dài, và DB có giới hạn số tham số: Oracle cho tối đa 1.000 phần tử trong `IN`, SQL Server khoảng 2.100 tham số mỗi câu. Tôi hay dùng 50.

**Hỏi: DTO projection có nhược điểm gì?**
Có ba nhược điểm. Không sửa được dữ liệu qua DTO, vì nó không được persistence context quản lý. Phải viết và bảo trì một query riêng cho mỗi màn hình. Và cú pháp `select new` trong JPQL đòi tên class đầy đủ cả package, khá dài dòng. Bù lại, nó nhanh nhất và không bao giờ gây lazy loading. Spring Data còn có **interface projection**: bạn khai một interface chỉ có các getter cần dùng, Spring tự sinh câu select đúng những cột đó (xem [mục 10](#10-spring-data-repository-được-tạo-ra-thế-nào)).

**Hỏi: Làm sao đảm bảo team không đưa N+1 vào code mới?**
Tôi dựa vào bốn lớp phòng thủ. Một là integration test đếm số câu SQL cho các endpoint quan trọng, dùng Hibernate Statistics (như `SqlStats` trong module) hoặc bộ đếm của thư viện datasource-proxy (`QueryCountHolder`). Hai là tắt OSIV, để mọi lazy loading ngoài service nổ lỗi ngay chứ không âm thầm chạy. Ba là bật `default_batch_fetch_size` làm lưới an toàn cho những chỗ lọt lưới. Bốn là review mapping, không cho phép quan hệ EAGER.

### 4.6. Trả lời mẫu

**Bản 30 giây.** *"N+1 là khi bạn chạy một query lấy danh sách cha, rồi lại tốn thêm N query nữa để lấy con, vì duyệt quan hệ lazy của từng phần tử; nó cũng xảy ra ngầm với @ManyToOne EAGER khi chạy JPQL. Tôi phát hiện bằng log SQL, Hibernate statistics, và test assert số câu SQL. Cần entity thì tôi sửa bằng JOIN FETCH hoặc EntityGraph; màn hình chỉ đọc thì dùng DTO projection; và tôi luôn bật default_batch_fetch_size làm lưới an toàn. Có hai bẫy phải nhớ: JOIN FETCH collection kèm phân trang sẽ bị cắt trong RAM với cảnh báo HHH90003004, và fetch hai List cùng lúc sẽ ném MultipleBagFetchException."*

**Bản 2 phút.** *"Lấy ví dụ findAll 10 lệnh rồi duyệt executions: log ra một câu select trade_orders và mười câu select executions where order_id=?, vì collection của mỗi lệnh tự khởi tạo riêng khi bị chạm tới. Có bốn cách sửa, trong đó hai cách đầu cùng bản chất.*

*Hướng thứ nhất là JOIN FETCH hoặc EntityGraph, gom tất cả về một câu LEFT JOIN, và Hibernate 6 tự loại trùng entity gốc. Nhưng nếu kèm Pageable thì LIMIT cắt theo dòng JOIN sẽ làm cụt collection, nên Hibernate bỏ LIMIT, tải hết về rồi cắt trong RAM, kèm log HHH90003004. Tôi bật fail_on_pagination_over_collection_fetch để biến cảnh báo đó thành lỗi, và sửa bằng cách phân trang trên id trước rồi fetch theo danh sách id. Còn JOIN FETCH hai List cùng lúc thì ra MultipleBagFetchException vì tích Descartes; đổi sang Set chỉ giấu vấn đề đi, nên tôi tách thành hai query.*

*Hướng thứ hai là default_batch_fetch_size. Không phải sửa query nào: Hibernate tự gom các lần lazy load thành where order_id in (...), còn khoảng 1 + N/size câu, và phân trang vẫn làm ở DB. Tôi bật giá trị 50 ngay từ đầu dự án.*

*Hướng thứ ba, cho màn hình chỉ đọc, là DTO projection với select new và group by: một câu duy nhất, không có entity nào, nên không thể có lazy loading. Cuối cùng, để N+1 không quay lại, tôi có test assert số câu SQL và tắt OSIV."*

▶ Chạy thử: `mvn -q -f 07-data-access/examples/pom.xml test -Dtest=NPlusOneTest` — 11 câu SQL khi duyệt lazy, JOIN FETCH và `@EntityGraph` còn 1. Thêm `-Dtest=BatchFetchSizeTest` (batch size 5: còn 3 câu, phân trang vẫn đúng) và `-Dtest=ProjectionAndPagingTest` (DTO `select new`, 0 entity).

📖 Bản full: [Phần 7](../07-data-access/01-jpa-hibernate.md#phần-7-n1-problem-và-cách-giải)

---

## 5. ID generation và batch insert

**Interviewer muốn kiểm tra gì.** *"IDENTITY và SEQUENCE khác gì? Vì sao bật `batch_size` mà vẫn không batch?"* Câu này phân biệt người thuộc cấu hình với người hiểu persistence context: lời giải nằm ở việc identity map **cần id ngay lúc `persist()`**. Follow-up hay gặp: pooled optimizer cấp id thế nào, `allocationSize` lệch `INCREMENT BY` thì sao, MySQL không có sequence thì làm gì.

### 5.1. Bài toán cụ thể

Job đồng bộ giá cuối ngày ghi 100.000 bản ghi `MarketTick` bằng `saveAll()`. Đội đã đặt `spring.jpa.properties.hibernate.jdbc.batch_size=50`, nhưng log vẫn thấy 100.000 câu INSERT riêng lẻ, job chạy 4 phút. Entity dùng `@GeneratedValue(strategy = GenerationType.IDENTITY)` vì "MySQL quen thế". Đổi sang SEQUENCE trên PostgreSQL, cùng job còn khoảng 10 giây.

### 5.2. Bên trong hoạt động thế nào — đi từng bước

Câu hỏi của mục này là: ai sinh ra id, và sinh vào lúc nào so với câu INSERT? Thời điểm đó quyết định Hibernate có gom được INSERT thành batch hay không.

**Cần nhớ:** `IDENTITY` vs `SEQUENCE`, `allocationSize` (phải khớp `INCREMENT BY`), pooled optimizer, `hibernate.jdbc.batch_size`, `order_inserts`.

**Có năm chiến lược sinh id (`GenerationType`):**
- **`IDENTITY`**: dùng cột tự tăng của DB (`AUTO_INCREMENT` trên MySQL, `GENERATED ... AS IDENTITY` trên PostgreSQL). DB sinh id **trong lúc chạy INSERT**, nên phải INSERT xong mới biết id.
- **`SEQUENCE`**: lấy id từ một **sequence**, tức một bộ đếm độc lập trong DB, mỗi lần gọi `nextval` trả về số tiếp theo. Id có được **trước khi INSERT**.
- **`UUID`** (`GenerationType.UUID`, có từ JPA 3.1): sinh ngay trong Java, không cần hỏi DB.
- **`TABLE`**: giả lập sequence bằng một bảng đếm, mỗi lần lấy id phải khoá dòng đếm. Chậm và gây tranh chấp giữa các transaction, nên tránh.
- **`AUTO`**: để Hibernate tự chọn. Hibernate 6 chọn SEQUENCE cho id kiểu số, mặc định mỗi entity một sequence riêng tên `<entity>_SEQ`, bước nhảy 50. Trên DB không có sequence như MySQL, Hibernate **giả lập sequence bằng bảng**, tức là quay về đúng chi phí của `TABLE`.

Trong code, năm chiến lược trên chỉ khác nhau ở tham số `strategy` (và kiểu của field id):

```java
@Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;   // DB sinh lúc INSERT
@Id @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "tick_seq")
@SequenceGenerator(name = "tick_seq", sequenceName = "tick_seq", allocationSize = 50)
private Long id;                                                            // lấy từ sequence trước INSERT
@Id @GeneratedValue(strategy = GenerationType.UUID) private UUID id;        // sinh trong Java
@Id @GeneratedValue(strategy = GenerationType.TABLE) private Long id;       // bảng đếm, tránh dùng
@Id @GeneratedValue private Long id;                                        // AUTO (mặc định khi không ghi strategy)
@Id private String invoiceNo;                                               // không @GeneratedValue: id tự gán (mục 2)
```

Dòng cuối không phải một `GenerationType` mà là trường hợp thứ sáu hay gặp: không có `@GeneratedValue`, ứng dụng tự gán id (mã nghiệp vụ), chính là bẫy `isNew()` ở mục 2. Với người từ .NET: EF Core với SQL Server mặc định dùng cột IDENTITY cho khoá `int`, nhưng EF vẫn gom được INSERT vì nó dùng `OUTPUT INSERTED.Id` trong một lệnh nhiều dòng; Hibernate thì không làm vậy, nên lựa chọn chiến lược id ở JPA ảnh hưởng tới batch nhiều hơn hẳn.

**Vì sao IDENTITY làm mất batch insert?** Hãy nhớ lại mục 1: persistence context là một map với key `(class, id)`. Ngay khi `persist()` trả về, entity phải đã nằm trong map, nghĩa là Hibernate **cần id ngay lúc đó**. Với SEQUENCE thì dễ, cứ lấy id trước rồi để INSERT chờ tới flush. Nhưng với IDENTITY, id chỉ có sau khi INSERT chạy xong. Hibernate không còn cách nào khác ngoài **chạy INSERT ngay trong `persist()`**. Cụ thể, việc INSERT của entity IDENTITY được đánh dấu là "early insert", tức chèn sớm, không chờ flush. Khi một việc INSERT được đưa vào hàng đợi thao tác, Hibernate rẽ hai nhánh:
- **Nếu là IDENTITY (chèn sớm).** Hibernate chạy ngay những INSERT khác đang chờ (để giữ đúng thứ tự), rồi chạy luôn INSERT này, đọc id DB vừa sinh qua `getGeneratedKeys()` của JDBC, và đặt entity vào map với id đó.
- **Nếu là SEQUENCE hoặc UUID.** Id đã có từ trước, nên INSERT chỉ được thêm vào danh sách chờ. Tới lúc flush, cả danh sách được gửi đi một lượt, và đó là lúc batch phát huy tác dụng.

**Nếu muốn nhìn hai nhánh này trong mã nguồn** (để đối chiếu, không cần nhớ):

```java
// org.hibernate.action.internal.EntityIdentityInsertAction (Hibernate 6.6)
public boolean isEarlyInsert() {
    return !isDelayed;
}

// org.hibernate.engine.spi.ActionQueue#addResolvedEntityInsertAction (Hibernate 6.6, rút gọn)
if ( insert.isEarlyInsert() ) {
    LOG.trace( "Executing insertions before resolved early-insert" );
    executeInserts();
    LOG.debug( "Executing identity-insert immediately" );
    execute( insert );                     // INSERT chạy NGAY trong persist(), lấy id từ getGeneratedKeys()
}
else {
    insertions.add( insert );              // SEQUENCE/UUID: xếp hàng, chờ flush để gom batch
}
```

> 📎 **Để tra mã nguồn (không cần thuộc):** việc INSERT của IDENTITY là `EntityIdentityInsertAction` (`isEarlyInsert()`); nhánh rẽ nằm ở `ActionQueue#addResolvedEntityInsertAction`; danh sách chờ là field `insertions`.

Với IDENTITY, mỗi `persist()` là một INSERT gửi đi ngay, từng câu một, nên tới lúc flush không còn gì để gom. Kết quả thật từ `BatchInsertTest`, dù đã bật `batch_size=50` và `order_inserts=true`: **`IDENTITY: 100 insert, 100 statement`**. Lưu ý giới hạn này chỉ áp cho INSERT: UPDATE và DELETE của entity IDENTITY vẫn batch được bình thường, vì lúc đó entity đã có id.

**SEQUENCE với pooled optimizer: đi từng bước với giá trị thật.** SEQUENCE giải quyết được chuyện batch, nhưng nếu mỗi id lại gọi `nextval` một lần thì vẫn tốn một round-trip cho mỗi entity, chỉ là chuyển từ INSERT sang SELECT. Hibernate tránh điều đó bằng một **optimizer**. Ta xem mapping của `MarketTick` trước:

```java
@Id
@GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "tick_seq")
@SequenceGenerator(name = "tick_seq", sequenceName = "tick_seq", allocationSize = 50)
private Long id;
// Hibernate tạo: create sequence tick_seq start with 1 increment by 50
```

Hai con số cần khớp nhau: `allocationSize = 50` trong Java và `increment by 50` của sequence trong DB. Ý tưởng là mỗi lần gọi `nextval`, sequence nhảy 50 đơn vị, và Hibernate coi như mình vừa "giữ chỗ" được 50 id. Nó tự cấp phát 50 id đó trong bộ nhớ, hết mới gọi DB lần nữa. Cách cấp phát này gọi là **pooled optimizer**.

Optimizer giữ hai con số: **biên trên** là giá trị sequence trả về gần nhất (đầu cuối của dải đang giữ), và **id kế tiếp** là id sẽ cấp lần tới. Mỗi lần cần id, nó rơi vào một trong ba trường hợp:
- **Lần đầu tiên.** Gọi `nextval`. Nếu giá trị nhận về chính là giá trị khởi đầu của sequence, nó cấp luôn số đó; còn không, nó lùi lại `allocationSize − 1` để có đầu dải.
- **Dải hiện tại đã cấp hết** (id kế tiếp vượt biên trên). Gọi `nextval` lấy biên trên mới, rồi lùi 49 để ra đầu dải mới.
- **Còn lại** thì không gọi DB: trả id kế tiếp rồi tăng nó lên 1, hoàn toàn trong bộ nhớ.

Áp vào sequence `start with 1 increment by 50` và cần 100 id:

| Lần cần id | `nextval` trả về | Biên trên | Dải id được cấp | Ghi chú |
|---|---|---|---|---|
| id thứ 1 | 1 | 1 | 1 | Lần đầu, giá trị bằng giá trị khởi đầu nên dải chỉ là chính nó |
| id thứ 2 | 51 | 51 | 2 … 51 | đầu dải = 51 − 49 = 2; cấp tiếp trong bộ nhớ tới 51 |
| id thứ 52 | 101 | 101 | 52 … 101 | đầu dải = 101 − 49 = 52 |

**Nếu muốn nhìn ba trường hợp này trong mã nguồn** (để đối chiếu, không cần nhớ; `hiValue` là biên trên, `value` là id kế tiếp):

```java
// org.hibernate.id.enhanced.PooledOptimizer#generate (Hibernate 6.6, rút gọn)
if ( generationState.hiValue == null ) {                       // lần đầu tiên
    generationState.hiValue = callback.getNextValue();
    // the call to obtain next-value just gave us the initialValue
    if ( ( initialValue == -1 && generationState.hiValue.lt( incrementSize ) )
            || generationState.hiValue.eq( initialValue ) ) {
        generationState.value = generationState.hiValue.copy();
    }
    else {
        generationState.value = generationState.hiValue.copy().subtract( incrementSize - 1 );
    }
}
else if ( generationState.value.gt( generationState.hiValue ) ) {   // dải đã cấp hết
    generationState.hiValue = callback.getNextValue();
    generationState.value = generationState.hiValue.copy().subtract( incrementSize - 1 );
}
return generationState.value.makeValueThenIncrement();         // cấp trong bộ nhớ
```

> 📎 **Để tra mã nguồn (không cần thuộc):** `PooledOptimizer#generate`; biên trên là `hiValue`, id kế tiếp là `value`.

Kết quả: đúng 3 lần gọi sequence cho 100 id. Log thật khớp hoàn toàn: **`SEQUENCE: trước flush 3 statement (chỉ gọi sequence), sau flush 4 statement cho 100 insert`**. Trước flush chỉ có 3 câu `nextval`, mọi INSERT đang nằm chờ. Sau flush thêm đúng một statement nữa: câu `insert into market_ticks ...` được prepare một lần, rồi gửi đi bằng `executeBatch()` hai lần, mỗi lần 50 dòng. Từ 100 round-trip với IDENTITY, giờ còn khoảng 5.

Vì sao nhiều instance ứng dụng dùng chung một sequence mà không bao giờ trùng id? Vì mỗi `nextval` là một thao tác nguyên tử ở DB, nên mỗi instance nhận một biên trên khác nhau. Ví dụ instance A nhận 51 thì giữ dải 2–51, instance B gọi ngay sau nhận 101 thì giữ dải 52–101. Sequence là nguồn sự thật duy nhất; dải trong bộ nhớ của mỗi instance chỉ là phần nó đã "giữ chỗ".

**Có id trước rồi, còn phải bật gì để batch thật sự?** Cần ba thứ: kích thước batch, sắp xếp thứ tự, và tham số của driver.

```properties
spring.jpa.properties.hibernate.jdbc.batch_size=50
spring.jpa.properties.hibernate.order_inserts=true    # xếp INSERT cùng bảng cạnh nhau để batch không bị cắt
spring.jpa.properties.hibernate.order_updates=true
# Driver gộp batch thành câu multi-row thật sự:
#   PostgreSQL: jdbc:postgresql://.../db?reWriteBatchedInserts=true
#   MySQL:      jdbc:mysql://.../db?rewriteBatchedStatements=true
```

Vì sao cần `order_inserts`? Giả sử bạn lưu 50 lệnh, mỗi lệnh có 2 lần khớp. Thứ tự các INSERT trong hàng đợi sẽ là `order, exec, exec, order, exec, exec...`. JDBC batch chỉ gom được những câu **cùng một câu SQL và nằm liền nhau**, nên mỗi lần chuyển từ bảng này sang bảng kia là một batch mới, chỉ chứa 1–2 dòng. `order_inserts` sắp lại hàng đợi thành 50 INSERT `trade_orders` liền nhau rồi 100 INSERT `executions` liền nhau, nên mỗi nhóm thành batch đầy đủ.

Còn tham số của driver thì sao? Bản thân JDBC batch chỉ gửi nhiều câu trong một lượt mạng; DB vẫn phân tích và chạy từng câu một. Tham số `reWriteBatchedInserts` (PostgreSQL) hay `rewriteBatchedStatements` (MySQL) cho phép driver viết lại cả batch thành **một** câu `INSERT ... VALUES (...),(...),...`, nên DB chỉ phải xử lý một câu.

Cuối cùng, job lớn vẫn phải `flush()` + `clear()` theo lô, với kích thước lô bằng `batch_size`, để persistence context không phình ra ([mục 1](#1-persistence-context-trạng-thái-entity-dirty-checking-và-flush)).

### 5.3. Vì sao thiết kế như vậy — trade-off

- **Vì sao Hibernate không chờ tới flush mới INSERT entity IDENTITY?** Vì quá nhiều thứ cần id ngay sau `persist()`: key của identity map, `equals`/`hashCode` nếu viết dựa trên id, các quan hệ trỏ tới entity mới, và đơn giản là code gọi `getId()` ngay sau đó. Không có id thì entity không có chỗ trong map. Hibernate 6 có khái niệm "delayed identity insert" (hoãn INSERT của IDENTITY), nhưng chỉ dùng trong vài tình huống hẹp như khi gọi ngoài transaction, không giải quyết được bài toán batch.
- **Vì sao `allocationSize` bắt buộc phải khớp `INCREMENT BY`?** Vì pooled optimizer giả định mỗi `nextval` giữ chỗ đúng `allocationSize` id. Xét trường hợp lệch: sequence chỉ tăng 1, còn `allocationSize = 50`. Instance A gọi `nextval` được 100, coi đó là biên trên và tự cấp dải 51–100. Instance B gọi ngay sau được 101, tự cấp dải 52–101. Hai dải chồng lên nhau ở đoạn 52–100, nên sớm muộn sẽ **trùng khoá chính**. Hibernate 6 kiểm tra độ lệch này lúc khởi động và mặc định ném `MappingException` (cấu hình `hibernate.id.sequence.increment_size_mismatch_strategy`, mặc định `EXCEPTION`).
- **Cái giá của pooled là id có khoảng trống.** Restart ứng dụng làm mất phần dải chưa dùng hết. Rollback cũng không trả lại các số đã lấy. Vì vậy đừng dùng id làm số thứ tự liên tục cho nghiệp vụ; nếu số hoá đơn bắt buộc liên tục, hãy dùng một bảng đếm riêng có khoá.
- **UUID** không cần DB, sinh được ở bất kỳ đâu, và batch được. Cái giá đầu tiên là 16 byte thay vì 8. Cái giá lớn hơn nằm ở **UUID v4**, loại hoàn toàn ngẫu nhiên: mỗi id mới rơi vào một vị trí bất kỳ trong index B-tree, khiến DB phải chẻ trang liên tục (page split) và index bị phân mảnh. Điều này đặc biệt tệ với InnoDB của MySQL, nơi bản thân bảng được lưu thành B-tree theo khoá chính ([mục 8](#8-index-và-explain)). Nếu cần sinh id ở ứng dụng, dùng UUID v7 hoặc TSID, hai loại tăng dần theo thời gian.
- **MySQL không có sequence thì sao?** Với tải thường, dùng IDENTITY là ổn. Với import lớn, dùng `JdbcTemplate.batchUpdate` kèm `rewriteBatchedStatements=true`, hoặc sinh id ở ứng dụng (TSID, UUID v7) để Hibernate batch được.

### 5.4. Khi chạy thật (production): lỗi hay gặp, triệu chứng, cách phát hiện, cách sửa

**Sự cố 1: "đã bật batch mà vẫn không batch".** Triệu chứng là số câu INSERT bằng đúng số bản ghi. Hãy kiểm tra lần lượt năm khả năng, từ hay gặp nhất:
1. Entity có đang dùng IDENTITY không? Nếu có thì batch insert không bao giờ xảy ra, như đã giải thích ở trên.
2. `hibernate.jdbc.batch_size` có thật sự được nạp không? Trong Spring Boot, thuộc tính Hibernate phải có tiền tố `spring.jpa.properties.`; viết thiếu thì Spring bỏ qua mà không báo gì.
3. Bật `logging.level.org.hibernate.engine.jdbc.batch=DEBUG` để xem batch có thực sự được thực thi không, và mỗi batch bao nhiêu dòng.
4. Có đang ghi xen kẽ nhiều bảng mà thiếu `order_inserts` không? Khi đó batch có chạy, nhưng mỗi batch chỉ 1–2 dòng.
5. Driver đã bật tham số rewrite chưa? Nếu chưa, phía ứng dụng thấy batch nhưng DB vẫn nhận từng câu riêng; xem log phía DB để chắc chắn.

**Sự cố 2: trùng khoá chính sau khi migrate schema.**
- *Triệu chứng.* Thỉnh thoảng, ngẫu nhiên, gặp lỗi `duplicate key value violates unique constraint "xxx_pkey"`.
- *Nguyên nhân.* Ai đó tạo sequence bằng Flyway với `INCREMENT BY 1`, trong khi entity khai `allocationSize = 50`, và lại tắt bước kiểm tra lúc khởi động. Đây đúng là kịch bản hai dải id chồng nhau ở 5.3.
- *Cách sửa.* Đồng bộ hai con số, giữ chế độ kiểm tra `EXCEPTION`. Thêm một điều hay quên: sau khi import dữ liệu thủ công có sẵn id, phải `setval` sequence lên vượt `max(id)` của bảng.

**Sự cố 3: hàng nghìn câu `select nextval`.** Triệu chứng là mỗi INSERT đi kèm một câu gọi sequence. Nguyên nhân là `allocationSize = 1`, thường do copy cấu hình cũ hoặc do sequence trong DB đang tăng 1. Sửa bằng cách tăng **cả hai bên** lên 50.

### 5.5. Chuỗi follow-up interviewer hay hỏi tiếp

**Hỏi: Tại sao IDENTITY không batch được INSERT nhưng vẫn batch được UPDATE?**
INSERT phải chạy ngay trong `persist()` để lấy id cho identity map, nên mỗi INSERT là một round-trip riêng. UPDATE xảy ra lúc flush khi entity đã có id, nên các UPDATE được xếp hàng và gom batch bình thường.

**Hỏi: `saveAll()` có tự batch không?**
Không tự nó. `saveAll` chỉ là một vòng lặp gọi `save()` cho từng phần tử. Với id SEQUENCE, mỗi `save()` gọi `persist()`, xếp một việc INSERT vào hàng đợi, và batch xảy ra lúc flush nhờ cấu hình `jdbc.batch_size`. Còn một điểm hay bị bỏ qua: `saveAll` chạy trong một transaction duy nhất (vì `SimpleJpaRepository` có `@Transactional`), nên mọi entity cùng nằm trong một persistence context. Với 1 triệu phần tử, bạn vẫn phải tự chia lô.

**Hỏi: Pooled và hi/lo khác nhau thế nào?**
Cả hai đều cấp phát cả dải id cho mỗi lần gọi DB, nhưng khác ở cách diễn giải giá trị sequence. Hi/lo kiểu cũ lấy giá trị sequence **nhân** với kích thước khối để ra dải id, nên giá trị lưu trong sequence (`hi`) không phải là id thật. Nếu một công cụ khác (script SQL, ứng dụng khác) ghi vào bảng bằng cách gọi `nextval` trực tiếp, nó sẽ nhận một số trùng với id Hibernate đã cấp. Pooled thì dùng **chính** giá trị sequence làm biên trên của dải, nên ai gọi `nextval` cũng nhận một số chưa thuộc dải của ai, an toàn cho cả client không biết gì về Hibernate. Hibernate mặc định dùng pooled khi `allocationSize > 1`.

**Hỏi: `rewriteBatchedStatements` làm gì mà nhanh thêm nhiều thế?**
Không có nó, MySQL Connector/J gửi batch 50 câu trong một lượt mạng, nhưng vẫn là 50 câu lệnh riêng: DB phân tích và thực thi 50 lần. Có nó, driver viết lại cả batch thành một câu `INSERT ... VALUES (...),(...),...` duy nhất, nên DB chỉ làm việc một lần. Với PostgreSQL, driver pgjdbc làm điều tương tự khi bật `reWriteBatchedInserts=true`.

**Hỏi: Insert 10 triệu dòng thì JPA có phải lựa chọn tốt không?**
Thường là không. Dù đã batch, mỗi entity vẫn phải đi qua persistence context, các event listener và dirty checking. `JdbcTemplate.batchUpdate`, `StatelessSession`, hoặc công cụ nạp dữ liệu của chính DB (`COPY` của PostgreSQL, `LOAD DATA` của MySQL) nhanh hơn cỡ một bậc. JPA hợp với nghiệp vụ mỗi transaction ghi vài chục dòng.

### 5.6. Trả lời mẫu

**Bản 30 giây.** *"Persistence context cần có id ngay lúc persist, vì id là key của identity map. Với IDENTITY, id chỉ có sau khi INSERT chạy, nên Hibernate buộc phải INSERT ngay trong persist, từng câu một, và batch insert mất tác dụng. Tôi dùng SEQUENCE với pooled optimizer, để allocationSize khớp INCREMENT BY: một lần nextval cấp được 50 id trong bộ nhớ, còn INSERT thì được để dành tới lúc flush. Sau đó tôi bật jdbc.batch_size, order_inserts, tham số rewrite của driver, và flush/clear theo lô."*

**Bản 2 phút.** *"Trong Hibernate 6, persist một entity IDENTITY sẽ tạo ra một action đánh dấu là early insert, và hàng đợi action chạy nó ngay lập tức để lấy id qua getGeneratedKeys. Module ví dụ của tôi đo được 100 insert là đúng 100 statement, dù đã bật batch_size 50.*

*Với SEQUENCE và allocationSize 50 thì khác hẳn. Pooled optimizer gọi nextval lần đầu được 1; lần hai được 51 và tự cấp các id từ 2 đến 51 trong bộ nhớ; lần ba được 101. Tổng cộng 3 lần gọi sequence cho 100 id. INSERT thì nằm chờ trong hàng đợi tới lúc flush rồi đi thành 2 batch, mỗi batch 50 dòng. Hai instance dùng chung sequence cũng không trùng id, vì mỗi lần nextval giữ chỗ một dải riêng; điều kiện là INCREMENT BY phải bằng allocationSize, và Hibernate 6 kiểm tra điều này lúc khởi động, mặc định ném lỗi nếu lệch. Cái giá phải chấp nhận là id có khoảng trống sau mỗi lần restart.*

*Ngoài chiến lược id, tôi bật order_inserts để các INSERT cùng bảng nằm liền nhau, thêm reWriteBatchedInserts hoặc rewriteBatchedStatements để driver gộp thành một câu nhiều dòng, và flush/clear sau mỗi lô. Còn trên MySQL, nơi không có sequence, import lớn thì tôi dùng JdbcTemplate.batchUpdate hoặc sinh id kiểu TSID ở ứng dụng."*

▶ Chạy thử: `mvn -q -f 07-data-access/examples/pom.xml test -Dtest=BatchInsertTest` — `saveAll` 100 dòng: IDENTITY ra 100 statement, SEQUENCE pooled + batch size ra 4 statement.

📖 Bản full: [Phần 9](../07-data-access/01-jpa-hibernate.md#phần-9-id-generation--batch-insertupdate)

---

## 6. Optimistic vs pessimistic locking

**Interviewer muốn kiểm tra gì.** Thường mở bằng một bài toán: *"Hai request cùng trừ tiền một tài khoản, làm sao để không mất tiền?"*. Họ muốn thấy bạn (1) gọi đúng tên hiện tượng là **lost update** và vẽ được timeline, (2) giải thích `@Version` biến thành SQL gì, (3) biết retry đúng chỗ, (4) biết khi nào khoá bi quan, cái giá của nó (chờ, timeout, deadlock), và (5) biết lựa chọn thứ ba là atomic update.

### 6.1. Bài toán cụ thể

Tài khoản có 1.000. Request A nạp 500, request B rút 200, chạy gần như đồng thời. Code "hiển nhiên đúng":

```java
@Transactional
public void deposit(Long id, BigDecimal amount) {
    CashWallet w = walletRepository.findById(id).orElseThrow();  // đọc
    w.deposit(amount);                                             // tính trong Java
}                                                                  // ghi khi commit
```

Kết quả cuối phải là 1.300. Thực tế, log thật từ `OptimisticLockingTest` (entity `CashWallet` không có `@Version`): **`Không @Version: số dư cuối = 800.00 (đúng ra phải 1300) -> LOST UPDATE`**. Khoản nạp 500 biến mất, không có exception nào, không dòng log lỗi nào. Đây là loại bug đối soát cuối ngày mới phát hiện.

### 6.2. Bên trong hoạt động thế nào — đi từng bước

Muốn chọn đúng cách chống, trước hết phải thấy chính xác tiền "biến mất" ở bước nào. Ta vẽ timeline của hai transaction, rồi lần lượt xem ba cách chặn: kiểm tra lúc ghi (optimistic), khoá lúc đọc (pessimistic), và gộp đọc-ghi vào một câu (atomic update).

**Cần nhớ:** lost update, `@Version`, `ObjectOptimisticLockingFailureException`, `@Lock(PESSIMISTIC_WRITE)` (tức `SELECT ... FOR UPDATE`), `LockModeType`, `SKIP LOCKED`, atomic update.

**Có ba cách chống lost update, khác nhau ở chỗ chặn xung đột vào lúc nào:**
1. **Optimistic locking**: không khoá gì khi đọc, kiểm tra lúc ghi. `@Version private Long version;` → `update ... where id=? and version=?`
2. **Pessimistic locking**: khoá row ngay lúc đọc tới khi commit. `@Lock(LockModeType.PESSIMISTIC_WRITE)` → `select ... for update`
3. **Atomic conditional update**: không đọc lên Java, để DB tính trong một câu. `update stock set qty = qty - 1 where id = ? and qty > 0`

Ba cách này không loại trừ nhau; phần dưới đi qua từng cách bằng timeline thật, và bảng ở 6.3 so sánh khi nào dùng cách nào.

**Timeline lost update, khi không có cơ chế khoá nào:**

| t | Transaction A (nạp 500) | Transaction B (rút 200) | Giá trị trong DB |
|---|---|---|---|
| t1 | `select ... where id=?` → 1000 | | 1000 |
| t2 | | `select ... where id=?` → 1000 | 1000 |
| t3 | tính 1000 + 500 = 1500; commit: `update cash_wallets set balance=1500,owner=? where id=?` | | 1500 |
| t4 | | tính 1000 − 200 = 800; commit: `update cash_wallets set balance=800,owner=? where id=?` | **800** |

Vấn đề nằm ở t4: B ghi đè kết quả của A, vì B tính toán trên giá trị 1000 mà nó đọc từ t2, lúc đó đã cũ. Để ý rằng câu UPDATE ghi một **giá trị cụ thể** (`balance=800`) do Java tính sẵn, chứ không phải "trừ 200 từ giá trị hiện tại". Ở mức isolation READ COMMITTED (mặc định của PostgreSQL), DB không có lý do gì để chặn: từng câu một đều hợp lệ. Lỗi nằm ở khoảng hở giữa lúc đọc và lúc ghi.

**Cách 1: optimistic locking, kiểm tra lúc ghi.** "Optimistic" (lạc quan) nghĩa là giả định xung đột hiếm khi xảy ra, nên không khoá gì khi đọc, chỉ kiểm tra lúc ghi xem có ai sửa chen vào không. Công cụ là một cột version:

```java
@Version
private Long version;
```

Có field này, Hibernate tự làm hai việc trong mọi câu UPDATE: tăng version lên 1, và chỉ cho UPDATE nếu version trong DB vẫn bằng version lúc đọc. Log thật: `update accounts set account_no=?,balance=?,version=? where id=? and version=?`. Mấu chốt là sau câu UPDATE, Hibernate kiểm tra **số row bị ảnh hưởng**. Chạy lại cùng timeline với `@Version`:

| t | Transaction A | Transaction B | DB (balance, version) |
|---|---|---|---|
| t1 | đọc (1000, v0) | | (1000, 0) |
| t2 | | đọc (1000, v0) | (1000, 0) |
| t3 | `update ... set balance=1500, version=1 where id=1 and version=0` → **1 row** → commit | | (1500, 1) |
| t4 | | `update ... set balance=800, version=1 where id=1 and version=0` → **0 row** | (1500, 1) |
| t5 | | Hibernate thấy 0 row → ném exception optimistic lock → rollback | (1500, 1) |

Ở t4, B vẫn tưởng version là 0, nhưng trong DB version đã là 1, nên điều kiện `version=0` không khớp row nào. UPDATE ra 0 row nghĩa là "có người đã sửa row này sau khi tôi đọc", và Hibernate biến điều đó thành exception. Còn nếu B chạy UPDATE lúc A **chưa** commit thì sao? Khi đó câu UPDATE của B phải **chờ khoá row** mà A đang giữ; khi A commit, DB đánh giá lại điều kiện trên bản mới nhất (version = 1) và kết quả vẫn là 0 row. Kết quả thật: *"B bị từ chối: ObjectOptimisticLockingFailureException"* và *"Có @Version: Account{... balance=1500.00, version=1} -> khoản nạp của A được bảo toàn"*. Thông điệp lỗi thật:

```
org.springframework.orm.ObjectOptimisticLockingFailureException:
  Row was updated or deleted by another transaction (or unsaved-value mapping was incorrect):
  [com.tutorial.dataaccess.domain.Account#1]
```

Cùng một lỗi nhưng mang ba tên qua ba tầng: Hibernate ném một exception riêng của nó, JPA bọc thành `OptimisticLockException`, và Spring dịch tiếp thành `ObjectOptimisticLockingFailureException` (lớp con của `OptimisticLockingFailureException`). Trong code Spring, bạn bắt cái cuối, và đó cũng là tên cần nói khi phỏng vấn.

> 📎 **Để tra mã nguồn (không cần thuộc):** exception gốc của Hibernate là `StaleObjectStateException`.

**Bắt được lỗi rồi thì làm gì?** Có hai lựa chọn: **chạy lại toàn bộ transaction** (đọc lại dữ liệu mới rồi tính lại), hoặc trả **409 Conflict** để người dùng tự quyết. Nếu chọn retry, điều quan trọng là retry phải nằm **ngoài** transaction, để mỗi lần thử là một transaction mới tinh:

```java
@Service
class AccountFacade {                       // KHÔNG @Transactional
    private final AccountTxService tx;

    @Retryable(retryFor = ObjectOptimisticLockingFailureException.class,
               maxAttempts = 3, backoff = @Backoff(delay = 50, multiplier = 2))
    public void withdraw(Long id, BigDecimal amount) {
        tx.withdraw(id, amount);           // bean khác, có @Transactional -> mỗi lần thử là transaction mới
    }
}
```

Cấu trúc ở đây là hai bean: `AccountFacade` không có transaction và mang `@Retryable` (của thư viện Spring Retry); nó gọi sang `AccountTxService`, bean có `@Transactional`. Mỗi lần thử đi qua proxy của bean bên trong, nên mở một transaction mới, đọc lại số dư mới nhất. Log thật của module: *"lần 1 xung đột version, thử lại từ đầu..."*, rồi một lượt SELECT mới, UPDATE mới, và cuối cùng *"Sau 2 lần thử: số dư = 1300.00 (1000 + 500 - 200)"*.

Vì sao retry bên trong cùng transaction là vô nghĩa? Vì ba thứ đều đã hỏng: entity vẫn cầm version cũ; persistence context vẫn giữ object cũ, nên đọc lại cũng nhận đúng object đó (mục 1.5); và transaction đã bị Spring đánh dấu **rollback-only**, tức chỉ còn đường rollback, không commit được nữa.

**Chống lost update qua nhiều request.** Đây là tình huống mà chỉ optimistic locking giải được. Người dùng mở form (GET), sửa trong 5 phút, rồi bấm lưu (PUT). Không có khoá DB nào giữ được 5 phút qua hai request khác nhau. Cách làm là cho version đi một vòng qua client: server trả `version` kèm dữ liệu (trong DTO, hoặc header `ETag: "5"`); client gửi lại nó khi lưu (header `If-Match: "5"`); server so với version hiện tại, lệch thì trả `409 Conflict` hoặc `412 Precondition Failed`.

**Cách 2: pessimistic locking, khoá ngay lúc đọc.** "Pessimistic" (bi quan) nghĩa là giả định xung đột sẽ xảy ra, nên khoá row ngay khi đọc để không ai chen vào được. Trong Spring Data, bạn khai báo bằng `@Lock`, và Hibernate thêm `for update` vào câu SELECT:

```java
@Lock(LockModeType.PESSIMISTIC_WRITE)
@Query("select a from Account a where a.id = :id")
Optional<Account> findForUpdate(@Param("id") Long id);
```

Timeline thật từ `PessimisticLockingTest`, hai thread cùng thao tác trên một tài khoản. Hãy để ý t4: B được đọc **sau khi** A đã commit, nên thấy 1500 chứ không phải 1000.

| t | Thread A | Thread B | Log thật |
|---|---|---|---|
| t1 | `select ... where a1_0.id=? for update` → khoá row | | `[A] đã khoá row, balance = 1000.00` |
| t2 | (đang xử lý) | `select ... for update` → **bị chặn** | `[B] xin khoá cùng row...` |
| t3 | nạp 500, commit → nhả khoá | | `[A] nạp 500, commit -> nhả lock` + `update accounts ...` |
| t4 | | được khoá, đọc **bản mới nhất** | `[B] có lock sau 603 ms, balance thấy được = 1500.00` |
| t5 | | rút 200, commit | `số dư cuối = 1300.00 (1000 + 500 - 200)` |

Khác với optimistic, ở đây không ai thất bại và không ai phải retry; B chỉ việc chờ. Cái giá phải trả chính là thời gian chờ đó. Một vài biến thể và chi tiết bạn nên biết:
- **`PESSIMISTIC_READ`** là khoá chia sẻ (`for share` trên PostgreSQL và MySQL 8): nhiều người đọc cùng giữ được một lúc, nhưng người muốn ghi phải chờ tất cả nhả ra.
- **Hint `jakarta.persistence.lock.timeout`** điều khiển chuyện chờ. Giá trị `0` được dịch thành `NOWAIT`: không chờ, row đang bị khoá thì lỗi ngay. Giá trị `-2` được dịch thành `SKIP LOCKED`: bỏ qua những row đang bị khoá, chỉ lấy row còn trống. Giá trị dương thì tuỳ DB: Oracle có cú pháp `for update wait 5`, còn PostgreSQL và H2 không có cú pháp chờ N giây trong câu SQL, nên thời gian chờ do cấu hình của DB quyết định.
- **Mặc định mỗi DB chờ bao lâu rất khác nhau.** PostgreSQL chờ **vô hạn** nếu bạn không đặt `lock_timeout`; khi có đặt và hết hạn, nó báo *"canceling statement due to lock timeout"* (SQLState `55P03`). MySQL InnoDB chờ theo `innodb_lock_wait_timeout`, mặc định **50 giây**, rồi báo lỗi 1205 *"Lock wait timeout exceeded; try restarting transaction"*. H2 chỉ chờ khoảng 1–2 giây. Ở tầng Spring, mọi lỗi này được dịch thành một lớp con của `PessimisticLockingFailureException`, thường là `CannotAcquireLockException`.

**Tổng hợp: JPA có sáu lock mode (`LockModeType`) đáng nhớ, ba optimistic và ba pessimistic.** `PESSIMISTIC_WRITE` và `PESSIMISTIC_READ` vừa gặp ở trên chỉ là hai trong số đó; interviewer hay hỏi "còn những mode nào nữa". Bạn truyền chúng qua `@Lock` trên method repository, hoặc `em.find(Account.class, id, LockModeType.X)`, hoặc `em.lock(entity, LockModeType.X)`:
1. **`NONE`** (mặc định): không khoá gì thêm; nếu entity có `@Version` thì UPDATE vẫn kiểm tra version như thường.
2. **`OPTIMISTIC`** (tên cũ `READ`): kiểm tra version ngay cả khi bạn **chỉ đọc** entity. Lúc commit, Hibernate chạy thêm `select version from accounts where id=?`; version đã đổi thì ném lỗi optimistic lock. Dùng khi quyết định của bạn dựa trên một entity mà bạn không sửa. Hai mode optimistic đều đòi entity có `@Version`.
3. **`OPTIMISTIC_FORCE_INCREMENT`** (tên cũ `WRITE`): tăng version của entity lúc commit dù bạn không sửa field nào của nó. Dùng để "khoá" cả một aggregate qua entity gốc (gặp lại ở 6.5).
4. **`PESSIMISTIC_READ`**: khoá chia sẻ, `select ... for share`.
5. **`PESSIMISTIC_WRITE`**: khoá độc quyền, `select ... for update`.
6. **`PESSIMISTIC_FORCE_INCREMENT`**: `for update` và tăng version luôn, để cả những luồng chỉ dùng optimistic cũng thấy có người đã ghi.

```java
@Lock(LockModeType.OPTIMISTIC)                       // chỉ đọc tỷ giá, nhưng muốn chắc nó không đổi tới lúc commit
Optional<FxRate> findByCurrency(String currency);

Account acc = em.find(Account.class, 1L, LockModeType.PESSIMISTIC_WRITE);   // select ... for update
em.lock(order, LockModeType.OPTIMISTIC_FORCE_INCREMENT);                   // tăng version của lệnh khi commit
```

Ví dụ đầu: tính phí theo tỷ giá, bạn không sửa tỷ giá nhưng nếu ai đó đổi nó giữa chừng thì phép tính sai; `OPTIMISTIC` biến tình huống đó thành exception lúc commit. Ví dụ hai là cách viết `FOR UPDATE` không qua Spring Data. Ví dụ ba dùng khi bạn sửa các lần khớp con nhưng muốn version của lệnh cha cũng tăng, để người đang cầm version cũ của lệnh bị từ chối.

`SKIP LOCKED` có một ứng dụng kinh điển: **hàng đợi job với nhiều worker**. Mỗi worker chạy `select * from jobs where status='NEW' order by id limit 10 for update skip locked`. Worker đầu khoá 10 job đầu; worker thứ hai bỏ qua 10 job đang bị khoá và lấy 10 job tiếp theo. Không ai lấy trùng, và không ai phải chờ ai.

**Khoá thì có thể deadlock.** Deadlock là khi hai transaction mỗi bên giữ một khoá và chờ khoá bên kia đang giữ, nên không bên nào đi tiếp được. Ví dụ kinh điển là chuyển tiền ngược chiều: T1 chuyển từ tài khoản 1 sang 2, đồng thời T2 chuyển từ 2 sang 1.

| t | T1 | T2 |
|---|---|---|
| t1 | `update account set balance=balance-100 where id=1` → khoá row 1 | |
| t2 | | `update account set balance=balance-50 where id=2` → khoá row 2 |
| t3 | `update ... where id=2` → **chờ T2** | |
| t4 | | `update ... where id=1` → **chờ T1** → vòng tròn |
| t5 | DB phát hiện chu trình trong đồ thị chờ (wait-for graph), rollback một bên làm "nạn nhân" | |

DB không để hai bên chờ nhau mãi. Nó vẽ ra một đồ thị "ai đang chờ ai", thấy có vòng tròn thì chọn một transaction làm "nạn nhân" và rollback nó, để bên kia đi tiếp. MySQL InnoDB phát hiện ngay lập tức (khi `innodb_deadlock_detect=ON`, mặc định) và báo `ERROR 1213 (40001): Deadlock found when trying to get lock; try restarting transaction`. PostgreSQL chờ hết `deadlock_timeout` (mặc định 1 giây) rồi mới kiểm tra, và báo `ERROR: deadlock detected` (SQLState `40P01`).

Cách phòng tốt nhất là **khoá theo thứ tự nhất quán**. Ví dụ, quy ước luôn khoá tài khoản có id nhỏ hơn trước, bất kể tiền chuyển theo chiều nào. Khi đó T2 cũng phải xin khoá row 1 trước; nếu T1 đang giữ nó thì T2 chỉ chờ, không giữ gì trong tay, nên không thể có vòng tròn.

**Cách 3: atomic conditional update, gộp đọc và ghi vào một câu.** Với một "hot row", tức row bị rất nhiều transaction tranh nhau như tồn kho trong đợt flash sale, cả hai cách trên đều tốn: optimistic thì retry liên miên, pessimistic thì xếp hàng dài. Cách gọn nhất là đừng đọc lên Java nữa, mà để DB làm trọn phép tính trong một câu:

```sql
update stock set qty = qty - 1 where product_id = ? and qty > 0
```

So câu này với timeline lost update ở đầu mục: thay vì ghi một con số Java tính sẵn, câu lệnh nói "trừ 1 từ giá trị **hiện tại**, nếu còn hàng". DB thực hiện phép tính đó trên giá trị mới nhất, trong lúc đang giữ khoá row, ngay trong một câu lệnh. Không còn khoảng hở giữa đọc và ghi, không cần retry, và khoá chỉ giữ trong thời gian chạy đúng một câu. Bạn chỉ cần kiểm tra số row bị ảnh hưởng: 1 là thành công, 0 là hết hàng. Trong Spring Data, khai báo bằng `@Modifying @Query(...) int decrement(...)` để nhận về con số đó.

### 6.3. Vì sao thiết kế như vậy — trade-off

Bảng dưới đặt ba cách cạnh nhau:

| | Optimistic (`@Version`) | Pessimistic (`FOR UPDATE`) | Atomic update |
|---|---|---|---|
| Khoá DB | Không (chỉ row lock trong lúc UPDATE) | Giữ từ lúc đọc tới commit | Chỉ trong câu lệnh |
| Khi xung đột | Một bên thất bại, phải retry hoặc báo 409 | Bên sau chờ | Không có xung đột logic |
| Hợp khi | Xung đột hiếm; cần chống lost update qua nhiều request | Xung đột thường xuyên, logic đọc-tính-ghi phức tạp | Phép tính đơn giản biểu diễn được bằng SQL |
| Rủi ro | Retry storm khi xung đột nhiều | Throughput giảm, chờ lâu, deadlock | Logic nghiệp vụ phải nằm trong SQL |

Vì sao optimistic là lựa chọn mặc định tốt? Vì đa số entity hiếm khi bị hai người sửa cùng lúc. Không khoá thì không bao giờ phải chờ, không bao giờ deadlock, và hệ thống scale tốt. Nhưng điều đó đảo ngược trên hot row, chẳng hạn một tài khoản nhận hàng trăm giao dịch mỗi giây: tỉ lệ xung đột cao tới mức các transaction retry liên tục, tốn hơn cả xếp hàng chờ khoá. Khi đó pessimistic hoặc atomic update mới là lựa chọn đúng.

### 6.4. Khi chạy thật (production): lỗi hay gặp, triệu chứng, cách phát hiện, cách sửa

**Sự cố 1: lỗi optimistic lock tăng đột biến.**
- *Triệu chứng.* Giờ cao điểm, log đầy `ObjectOptimisticLockingFailureException`, người dùng nhận 409 hoặc 500.
- *Cách phát hiện.* Đếm số lỗi theo entity id. Thường bạn sẽ thấy lỗi dồn vào vài hot row như tài khoản tổng hay bộ đếm.
- *Cách sửa.* Với xung đột ngẫu nhiên rải rác, retry có backoff (chờ tăng dần) kèm jitter (thêm chút ngẫu nhiên để các bên không retry cùng lúc). Với hot row, đổi sang atomic update, hoặc tách row, ví dụ chia số dư thành nhiều "bucket" rồi cộng lại khi đọc.

**Sự cố 2: request treo hàng chục giây.**
- *Triệu chứng.* Endpoint dùng `findForUpdate` thỉnh thoảng chậm đúng 50 giây rồi lỗi (MySQL), hoặc treo không bao giờ xong (PostgreSQL). Hai con số này chính là timeout mặc định đã nói ở trên.
- *Nguyên nhân.* Một transaction nào đó giữ khoá rồi gọi HTTP chậm, hoặc bị kẹt, khiến mọi người khác xếp hàng sau nó.
- *Cách phát hiện.* Trên PostgreSQL, truy vấn `select pid, wait_event_type, state, query from pg_stat_activity` kèm `pg_locks`, và dùng `pg_blocking_pids(pid)` để biết ai đang chặn ai. Trên MySQL, xem `performance_schema.data_lock_waits`.
- *Cách sửa.* Đặt `lock_timeout` hoặc `innodb_lock_wait_timeout` ngắn cho ứng dụng, và không bao giờ gọi I/O ra ngoài trong một transaction đang giữ khoá.

**Sự cố 3: deadlock lặp đi lặp lại.**
- *Cách phát hiện.* Trên MySQL, chạy `SHOW ENGINE INNODB STATUS`; mục LATEST DETECTED DEADLOCK cho biết hai câu lệnh và hai khoá liên quan. Bật `innodb_print_all_deadlocks=ON` để mọi deadlock đều được ghi log. Trên PostgreSQL, đọc log server, nơi in đủ cả hai câu lệnh.
- *Cách sửa.* Khoá theo thứ tự nhất quán. Đảm bảo có index cho điều kiện `where` của câu UPDATE, vì thiếu index thì InnoDB phải khoá cả một dải row thay vì đúng một row, làm tăng khả năng đụng nhau. Và retry transaction nạn nhân ở tầng ngoài.

### 6.5. Chuỗi follow-up interviewer hay hỏi tiếp

**Hỏi: `@Version` có tăng khi chỉ thay đổi collection con không?**
Phụ thuộc vào việc collection đó có phải phía owning (phía giữ cột khoá ngoại) hay không. Thí nghiệm thật trên Hibernate 6.6 cho hai kết quả khác nhau:
- Với `@OneToMany` **một chiều** (collection là phía owning, khai `@JoinColumn`), thêm một con sinh ra `update vparent set version=? where id=? and version=?`, và version của cha tăng lên 1. Lý do là collection thuộc về cha, nên sửa collection được coi là sửa cha.
- Với `@OneToMany(mappedBy)`, version của cha vẫn là 0, vì thay đổi thật sự nằm ở cột khoá ngoại trên entity **con**.

Nếu muốn coi cha và các con như một khối (aggregate) và mọi thay đổi bên trong đều tăng version cha, hãy load cha với `LockModeType.OPTIMISTIC_FORCE_INCREMENT`. Theo chiều ngược lại, `@OptimisticLock(excluded = true)` loại một thuộc tính ra khỏi việc tăng version.

**Hỏi: Bulk update có tăng version không?**
Không. `@Modifying @Query("update ...")` là câu lệnh bạn tự viết, và Hibernate không thêm gì vào đó (ngoại trừ cú pháp riêng của HQL `update versioned ...`). Bạn phải tự viết `set version = version + 1`. Nếu quên, những luồng khác đang cầm version cũ vẫn ghi đè được mà optimistic lock không phát hiện ra.

**Hỏi: Pessimistic lock ngoài transaction thì sao?**
Không có tác dụng, và JPA sẽ ném `TransactionRequiredException`. Lý do nằm ở DB: khoá row gắn với transaction. Ở chế độ auto-commit, câu `SELECT ... FOR UPDATE` tự là một transaction, nên nó commit và nhả khoá ngay khi chạy xong.

**Hỏi: Đặt `@Retryable` cùng method với `@Transactional` có được không?**
Không ổn. Khi đó có hai proxy lồng nhau và thứ tự giữa chúng không rõ ràng. Nếu transaction nằm ngoài retry, mọi lần thử đều chạy trong cùng một transaction đã bị đánh dấu rollback-only, với persistence context đang cầm entity cũ, nên retry bao nhiêu lần cũng thất bại. Hãy tách thành hai bean: retry ở bean ngoài, transaction ở bean trong.

**Hỏi: Đã dùng `FOR UPDATE` thì còn cần `@Version` không?**
Vẫn nên có. `FOR UPDATE` chỉ bảo vệ những luồng gọi đúng `findForUpdate`. Một luồng khác dùng `findById` rồi ghi vẫn có thể gây lost update, và chỉ version mới bắt được nó. Ngoài ra, version là cơ chế duy nhất xử lý được xung đột qua nhiều request.

**Hỏi: Hàng chục worker cùng lấy job từ một bảng, làm sao để không lấy trùng và không chờ nhau?**
Dùng `select ... for update skip locked limit N` trong một transaction ngắn: lấy job, đánh dấu `PROCESSING` rồi commit ngay. Xử lý job ở ngoài transaction, xong thì cập nhật `DONE`. Nếu không có `SKIP LOCKED`, mọi worker cùng tranh mấy row đầu tiên và xếp hàng chờ nhau. Tính năng này có trên PostgreSQL 9.5+, MySQL 8.0+ và Oracle.

### 6.6. Trả lời mẫu

**Bản 30 giây.** *"Lost update là khi hai transaction cùng đọc một giá trị rồi cùng ghi, và bên ghi sau đè mất kết quả của bên trước. Cách đầu tiên tôi dùng là optimistic với @Version: Hibernate sinh update ... where id=? and version=?, nếu ra 0 row thì ném exception, Spring dịch thành ObjectOptimisticLockingFailureException; tôi retry cả transaction từ một bean bên ngoài, hoặc trả 409. Nó còn chống được xung đột qua nhiều request nhờ đưa version vào DTO hay ETag. Với hot row thì tôi dùng pessimistic, tức SELECT FOR UPDATE; đổi lại phải chờ, nên cần đặt timeout và khoá theo thứ tự để tránh deadlock. Còn phép tính đơn giản như trừ tồn kho thì atomic update có điều kiện là tốt nhất."*

**Bản 2 phút.** *"Lấy ví dụ số dư 1000, A nạp 500, B rút 200. Cả hai cùng đọc 1000, rồi lần lượt ghi 1500 và 800, kết quả cuối là 800. Module ví dụ của tôi tái hiện đúng con số đó.*

*Thêm @Version thì câu UPDATE thành set ..., version=1 where id=1 and version=0. A cập nhật được 1 row, B được 0 row; Hibernate ném exception, Spring dịch thành ObjectOptimisticLockingFailureException. Tôi retry bằng @Retryable đặt ở một bean không có transaction, bean đó gọi sang bean có @Transactional, để mỗi lần thử là một transaction mới, đọc lại dữ liệu mới; retry trong cùng transaction là vô ích. Với form người dùng mở ra sửa lâu, version đi qua ETag và If-Match.*

*Khi xung đột nhiều thì retry còn tốn hơn chờ, nên tôi chuyển sang @Lock PESSIMISTIC_WRITE: B bị chặn tới khi A commit, rồi đọc được bản mới nhất, không ai phải retry. Cái giá là chờ khoá: PostgreSQL mặc định chờ vô hạn, MySQL chờ 50 giây. Nên tôi đặt lock timeout, giữ transaction ngắn, và luôn khoá theo thứ tự id tăng dần để tránh deadlock; transaction bị chọn làm nạn nhân deadlock thì retry.*

*Cuối cùng, cho hàng đợi job tôi dùng SKIP LOCKED, còn cho trừ tồn kho tôi dùng update qty = qty - 1 where qty > 0 rồi kiểm tra số row bị ảnh hưởng."*

▶ Chạy thử: `mvn -q -f 07-data-access/examples/pom.xml test -Dtest=OptimisticLockingTest` — lost update 800 thay vì 1300, `@Version` chặn nó, retry đúng cách ra 1300. Thêm `-Dtest=PessimisticLockingTest`: B bị chặn khoảng 600 ms rồi đọc số dư mới nhất.

📖 Bản full: [Phần 10](../07-data-access/01-jpa-hibernate.md#phần-10-optimistic-vs-pessimistic-locking) và [Deadlock](../07-data-access/02-spring-data-sql-database.md#phần-13-deadlock-trong-db)

---

## 7. Transaction isolation, các anomaly và MVCC

**Interviewer muốn kiểm tra gì.** *"Có những mức isolation nào, mỗi mức chặn hiện tượng gì? Mặc định của PostgreSQL/MySQL là gì?"* Thuộc bảng 4×3 chỉ là mức "dùng được". Mức "hiểu cơ chế" là giải thích MVCC: snapshot được lấy lúc nào, vì sao reader không chặn writer. Mức "từng debug production" là biết **lost update vẫn xảy ra ở REPEATABLE READ của MySQL**, write skew không row lock nào chặn được, và PostgreSQL SERIALIZABLE bắt buộc phải retry.

### 7.1. Bài toán cụ thể

Cùng một service chuyển khoản viết bằng Spring, `@Transactional` mặc định, chạy đúng trên PostgreSQL nhưng sinh chênh lệch số dư trên môi trường dùng MySQL; hoặc ngược lại, lên PostgreSQL với `REPEATABLE READ` thì bắt đầu xuất hiện lỗi `could not serialize access due to concurrent update` mà trên MySQL chưa từng thấy. Lý do: `@Transactional` mặc định dùng `Isolation.DEFAULT`, tức **mức mặc định của DB**, và mỗi DB hiện thực cùng một tên mức theo cách khác nhau.

### 7.2. Bên trong hoạt động thế nào — đi từng bước

Isolation (mức cô lập) trả lời câu hỏi: trong lúc transaction của tôi đang chạy, tôi thấy được bao nhiêu thay đổi của các transaction khác? Mức càng cao thì càng ít thấy, càng an toàn, nhưng càng tốn. Để hiểu mỗi mức chặn được gì, trước hết cần biết những **anomaly** (hiện tượng sai) có thể xảy ra. Ta đi qua từng cái bằng timeline, cùng dùng bảng tài khoản id=1, balance 1000.

**Cần nhớ:** bốn mức isolation và mặc định (MySQL: REPEATABLE READ, PostgreSQL: READ COMMITTED), MVCC và snapshot, consistent read vs current read, write skew.

**Có năm anomaly cần biết, và bốn mức isolation.** Đây là hai danh sách interviewer chờ bạn kể ra trước tiên; phần còn lại của mục giải thích từng cái bằng timeline:
1. **Dirty read**: đọc phải dữ liệu người khác **chưa commit**.
2. **Non-repeatable read**: đọc lại **cùng một dòng**, ra giá trị khác.
3. **Phantom read**: chạy lại **cùng một điều kiện**, có dòng mới xuất hiện hoặc biến mất.
4. **Lost update**: hai bên cùng đọc rồi cùng ghi, bên sau đè mất kết quả bên trước.
5. **Write skew**: hai bên ghi **hai dòng khác nhau** dựa trên cùng một điều kiện đã đọc, gộp lại thì vi phạm quy tắc nghiệp vụ.

Ba anomaly đầu là thứ chuẩn SQL dùng để định nghĩa bốn mức isolation, từ lỏng tới chặt: **READ UNCOMMITTED, READ COMMITTED, REPEATABLE READ, SERIALIZABLE**. Hai anomaly sau không có trong định nghĩa chuẩn, và chính chúng là chỗ các DB cư xử khác nhau. Trong Spring, bạn chọn mức bằng enum `Isolation`, có thêm giá trị thứ năm là `DEFAULT`:

```java
@Transactional                                           // = Isolation.DEFAULT: không đụng vào connection, dùng mặc định của DB
@Transactional(isolation = Isolation.READ_COMMITTED)
@Transactional(isolation = Isolation.REPEATABLE_READ)
@Transactional(isolation = Isolation.SERIALIZABLE)       // (READ_UNCOMMITTED cũng có nhưng gần như không ai dùng)
```

Dòng đầu là lý do của bài toán ở 7.1: không ghi gì nghĩa là "theo DB", nên cùng một code chạy ở REPEATABLE READ trên MySQL nhưng READ COMMITTED trên PostgreSQL. Với EF Core, tương đương là `Database.BeginTransaction(IsolationLevel.RepeatableRead)` hoặc `TransactionScope`, và SQL Server mặc định cũng là READ COMMITTED.

**Dirty read: đọc phải dữ liệu chưa commit.** T1 đọc được giá trị T2 vừa ghi nhưng chưa commit; sau đó T2 rollback, và T1 đã dùng một con số chưa từng tồn tại:

| t | T1 | T2 |
|---|---|---|
| t1 | | `update accounts set balance=2000 where id=1` (chưa commit) |
| t2 | `select balance` → **2000** (chỉ ở READ UNCOMMITTED) | |
| t3 | | `rollback` |
| t4 | T1 đã dùng giá trị 2000 chưa từng tồn tại | |

**Non-repeatable read: cùng một dòng, đọc hai lần ra hai giá trị.** Kết quả thật từ `IsolationLevelTest`, dùng JDBC thuần trên H2 (không qua JPA, để persistence context không xen vào). Một connection đọc số dư hai lần; giữa hai lần, một connection khác chạy `update accounts set balance = 2000` và commit:

```
[KẾT QUẢ] READ COMMITTED: lần 1 = 1000.00, lần 2 = 2000.00 -> non-repeatable read
[KẾT QUẢ] REPEATABLE READ: lần 1 = 1000.00, lần 2 = 1000.00 -> đọc trên snapshot
```

Ở READ COMMITTED, lần đọc thứ hai thấy ngay giá trị mới. Ở REPEATABLE READ, cả hai lần đều thấy 1000, vì transaction đọc trên một "ảnh chụp" cố định (cơ chế snapshot sẽ giải thích ngay bên dưới).

**Phantom read: cùng một điều kiện, tập dòng trả về thay đổi.** Khác non-repeatable read ở chỗ không phải giá trị của một dòng đổi, mà là có dòng **mới xuất hiện** (như "bóng ma"):

| t | T1 | T2 |
|---|---|---|
| t1 | `select count(*) from orders where status='NEW'` → 5 | |
| t2 | | `insert into orders (..., status) values (..., 'NEW')`; commit |
| t3 | `select count(*) ... where status='NEW'` → **6** | |

**Lost update: bên ghi sau đè mất kết quả bên trước.** Đã có timeline đầy đủ ở [mục 6](#6-optimistic-vs-pessimistic-locking).

**Write skew: mỗi bên ghi một dòng khác nhau, nhưng gộp lại thì vi phạm quy tắc.** Đây là anomaly tinh vi nhất. Bệnh viện có quy định "ca đêm luôn có ít nhất một bác sĩ trực", và hiện có hai người trực là An và Bình. Cả hai cùng xin nghỉ một lúc:

| t | T1 (An xin nghỉ) | T2 (Bình xin nghỉ) |
|---|---|---|
| t1 | `select count(*) from on_call where shift=1 and active` → 2 | |
| t2 | | `select count(*) ...` → 2 |
| t3 | 2 > 1 nên được nghỉ: `update on_call set active=false where doctor='An'`; commit | |
| t4 | | 2 > 1 nên được nghỉ: `update on_call set active=false where doctor='Bình'`; commit |
| t5 | Không còn ai trực | |

Mỗi transaction tự nó đều đúng: thấy có 2 người trực nên cho 1 người nghỉ. Nhưng gộp lại thì không còn ai. Vì hai bên sửa hai dòng khác nhau, không ai ghi đè ai, nên cả khoá row lẫn `@Version` đều không thấy xung đột nào.

**Bảng chuẩn SQL.** Chuẩn SQL định nghĩa bốn mức isolation theo việc mỗi mức **cho phép** anomaly nào xảy ra. Lưu ý bảng này chỉ nói về ba anomaly đầu; lost update và write skew không có trong định nghĩa chuẩn, và cách mỗi DB xử lý chúng là chỗ bị hỏi nhiều nhất (xem tiếp bên dưới):

| Isolation | Dirty read | Non-repeatable read | Phantom read |
|---|---|---|---|
| READ UNCOMMITTED | Có thể | Có thể | Có thể |
| READ COMMITTED | Không | Có thể | Có thể |
| REPEATABLE READ | Không | Không | Có thể (theo chuẩn) |
| SERIALIZABLE | Không | Không | Không |

**Mặc định của từng DB phải thuộc:** **MySQL InnoDB dùng REPEATABLE READ**; **PostgreSQL, Oracle và SQL Server dùng READ COMMITTED**. Một chi tiết nhỏ: PostgreSQL chấp nhận cú pháp READ UNCOMMITTED nhưng thực chất chạy như READ COMMITTED, nên trên PostgreSQL không bao giờ có dirty read.

**MVCC: DB hiện thực isolation thế nào?** Cách ngây thơ nhất để cô lập là khoá: ai đang ghi một dòng thì mọi người muốn đọc dòng đó phải chờ. Cách này đúng nhưng chậm. Các DB hiện đại dùng **MVCC** (Multi-Version Concurrency Control, kiểm soát đồng thời bằng nhiều phiên bản): thay vì ghi đè, DB giữ **nhiều phiên bản** của mỗi dòng. Mỗi câu đọc nhìn qua một **snapshot**, về bản chất là danh sách các transaction đã commit tính tới một thời điểm, và chỉ chọn phiên bản nào do những transaction đó tạo ra. Hai DB phổ biến cất các phiên bản ở hai chỗ khác nhau:

- **PostgreSQL cất mọi phiên bản ngay trong bảng.** Mỗi phiên bản của một dòng gọi là một **tuple**, và mang hai cột ẩn: `xmin` là transaction đã tạo ra nó, `xmax` là transaction đã xoá hoặc thay thế nó. UPDATE không sửa tại chỗ mà **ghi một tuple mới**, rồi điền `xmax` vào tuple cũ. Một tuple "nhìn thấy được" với snapshot của bạn nếu transaction `xmin` đã commit trước snapshot, còn transaction `xmax` (nếu có) thì chưa. Những tuple cũ không còn snapshot nào cần tới gọi là **dead tuple**, và được tiến trình `VACUUM` (chạy tự động qua autovacuum) dọn đi.
- **MySQL InnoDB chỉ giữ bản mới nhất trong bảng.** Các phiên bản cũ được dựng lại khi cần từ **undo log**, một nhật ký ghi lại cách "hoàn tác" từng thay đổi, nối với nhau thành chuỗi. Snapshot trong InnoDB được gọi là **read view**.

Vậy các mức isolation khác nhau ở đâu? Phần lớn khác biệt nằm ở **thời điểm lấy snapshot**:
- **READ COMMITTED lấy snapshot mới cho mỗi câu lệnh.** Câu SELECT sau sẽ thấy dữ liệu vừa được commit sau câu trước, và đó chính là non-repeatable read.
- **REPEATABLE READ dùng một snapshot cho cả transaction.** PostgreSQL chụp lúc câu lệnh đầu tiên; InnoDB chụp lúc câu đọc thông thường đầu tiên. Vì mọi câu đọc đều nhìn cùng một snapshot, trên PostgreSQL không có cả phantom: REPEATABLE READ của PostgreSQL thực chất là **Snapshot Isolation**, chặt hơn yêu cầu của chuẩn.

Hệ quả lớn nhất của MVCC: **người đọc không chặn người ghi, người ghi không chặn người đọc**, vì người đọc cứ việc đọc phiên bản cũ. Chỉ khi hai transaction cùng **ghi** một dòng thì mới phải chờ nhau.

**Bẫy của InnoDB REPEATABLE READ: consistent read và current read.** Đây là chỗ khiến cùng một đoạn code đúng trên PostgreSQL mà sai trên MySQL (bài toán ở 7.1). InnoDB có hai kiểu đọc khác nhau. **Consistent read** là kiểu đọc của SELECT thường: đọc từ snapshot. **Current read** là kiểu đọc của UPDATE, DELETE và `SELECT ... FOR UPDATE`: đọc bản **mới nhất đã commit**, và khoá nó lại. Theo dõi `qty` qua đoạn sau:

```sql
-- T1                                          -- T2
START TRANSACTION;
SELECT qty FROM stock WHERE id=1;   -- 10  (lấy read view)
                                               UPDATE stock SET qty=5 WHERE id=1; COMMIT;
SELECT qty FROM stock WHERE id=1;   -- vẫn 10 (consistent read: đọc snapshot)
UPDATE stock SET qty = qty - 1 WHERE id=1;    -- current read: đọc bản MỚI NHẤT đã commit = 5 → 4
SELECT qty FROM stock WHERE id=1;   -- 4  (dòng do chính T1 sửa)
```

Trong đoạn này, câu UPDATE tự tính `qty - 1` trên bản mới nhất (5) nên ra 4, kết quả đúng. Nhưng nếu ứng dụng làm theo kiểu "đọc lên Java, tính, ghi xuống": đọc được 10 từ snapshot, tính trong Java `10 − 1 = 9`, rồi `UPDATE stock SET qty = 9`, thì thay đổi của T2 bị ghi đè hoàn toàn. Đó là **lost update xảy ra ngay ở REPEATABLE READ**, và InnoDB không báo gì cả.

PostgreSQL REPEATABLE READ xử lý tình huống này khác hẳn. Khi T1 định UPDATE một dòng đã bị transaction khác sửa sau thời điểm snapshot của T1, PostgreSQL từ chối với lỗi `ERROR: could not serialize access due to concurrent update` (SQLState `40001`). Dữ liệu không mất, nhưng ứng dụng phải retry. Đây chính là hai hiện tượng ngược chiều ở 7.1.

InnoDB còn một cơ chế riêng để chặn phantom ở REPEATABLE READ, gọi là **next-key lock**: khi bạn khoá một dòng bằng locking read, InnoDB khoá cả dòng đó lẫn **khoảng trống** đứng trước nó trong index (phần khoá khoảng trống gọi là **gap lock**). Ví dụ `SELECT ... FOR UPDATE WHERE age BETWEEN 10 AND 20` sẽ chặn luôn người khác INSERT một dòng `age = 15`, dù dòng đó chưa tồn tại. Cái giá là gap lock khoá rộng hơn bạn tưởng, và là nguồn deadlock khó hiểu phổ biến nhất trên MySQL.

**SERIALIZABLE, mức cao nhất.** Mỗi DB lại hiện thực theo một cách:
- **PostgreSQL dùng SSI** (Serializable Snapshot Isolation). Nó vẫn chạy trên MVCC như REPEATABLE READ, nhưng theo dõi thêm quan hệ "ai đọc cái mà ai ghi" giữa các transaction. Khi phát hiện một mẫu phụ thuộc nguy hiểm, như write skew ở ví dụ bác sĩ, nó huỷ một bên với lỗi `could not serialize access due to read/write dependencies among transactions` (`40001`).
- **MySQL thì biến mọi SELECT thường thành `SELECT ... FOR SHARE`**, tức đọc cũng phải lấy khoá chia sẻ. Ví dụ bác sĩ khi đó sẽ thành chờ khoá hoặc deadlock, thay vì ra dữ liệu sai.

**Spring đặt isolation thế nào?** Khi bạn viết `@Transactional(isolation = Isolation.REPEATABLE_READ)`, lời gọi đi từ `JpaTransactionManager` xuống tới một hàm tiện ích chạm thẳng vào connection JDBC. Việc nó làm rất đơn giản. Nếu bạn để `Isolation.DEFAULT`, Spring không động gì vào connection, và bạn nhận mức mặc định của DB. Nếu bạn chỉ định một mức khác với mức connection đang có, Spring nhớ lại mức cũ rồi gọi `setTransactionIsolation`. Vì connection được dùng lại qua pool, khi transaction kết thúc Spring phải đặt lại mức cũ, nếu không request sau mượn phải connection này sẽ chạy ở mức isolation không mong muốn.

**Nếu muốn nhìn đoạn này trong mã nguồn** (để đối chiếu, không cần nhớ):

```java
// org.springframework.jdbc.datasource.DataSourceUtils (Spring 6.2, rút gọn)
if (isolationLevel != TransactionDefinition.ISOLATION_DEFAULT) {
    int currentIsolation = con.getTransactionIsolation();
    if (currentIsolation != isolationLevel) {
        previousIsolationLevel = currentIsolation;
        con.setTransactionIsolation(isolationLevel);
    }
}
// khi kết thúc transaction, resetConnectionAfterTransaction đặt lại mức cũ trước khi trả connection về pool
```

> 📎 **Để tra mã nguồn (không cần thuộc):** đường đi: `JpaTransactionManager` → `HibernateJpaDialect.beginTransaction` → `DataSourceUtils.prepareConnectionForTransaction`; đặt lại khi kết thúc: `DataSourceUtils.resetConnectionAfterTransaction`.

**Ở tầng JPA còn thêm một lớp "isolation" nữa.** Chạy lại thí nghiệm non-repeatable read nhưng qua JPA, kết quả thật: *"JPA + READ COMMITTED: lần 1 = 1000.00, lần 2 = 1000.00 (DB đã là 2000!)"*. Lần `find` thứ hai lấy object từ persistence context, không xuống DB. Nên dù DB đang ở READ COMMITTED, với những entity đã load, code của bạn thấy hành vi giống REPEATABLE READ. Muốn thấy dữ liệu mới, bạn phải gọi `em.refresh()`.

> 💡 Hình dung đời thường: MVCC giống Google Docs có lịch sử phiên bản. Người đang đọc bản lúc 9h vẫn đọc tiếp dù có người lưu bản 9h05. READ COMMITTED là mỗi lần nhìn lại tài liệu thì tải bản mới nhất; REPEATABLE READ là cầm bản in lúc 9h đọc tới cuối buổi.

### 7.3. Vì sao thiết kế như vậy — trade-off

- **Vì sao không luôn dùng SERIALIZABLE cho chắc?** Vì nó đúng nhất nhưng cũng đắt nhất. Trên PostgreSQL, SSI phải theo dõi phụ thuộc giữa các transaction và huỷ transaction mỗi khi nghi ngờ, kể cả những lần nghi nhầm. Vì vậy ứng dụng **bắt buộc** phải có retry, và throughput giảm rõ khi tranh chấp cao. Trên MySQL, SERIALIZABLE biến mọi câu đọc thành lấy khoá, làm giảm mạnh khả năng chạy song song. Phần lớn hệ thống chọn READ COMMITTED, rồi bảo vệ những chỗ nhạy cảm bằng khoá có chủ đích: `FOR UPDATE`, `@Version`, hoặc atomic update.
- **Vì sao PostgreSQL mặc định READ COMMITTED còn MySQL lại là REPEATABLE READ?** Một phần do lịch sử. MySQL từng replicate bằng cách ghi lại **câu lệnh** SQL vào binlog (statement-based) rồi chạy lại trên replica. Để replica ra đúng kết quả như master, các câu lệnh phải chạy như thể tuần tự, và điều đó cần REPEATABLE READ cùng gap lock. Ngày nay binlog thường ở dạng ROW (ghi lại chính các dòng đã đổi), nên nhiều hệ thống chuyển MySQL sang READ COMMITTED để bớt gap lock và deadlock.
- **Cái giá của MVCC.** Một transaction chạy lâu buộc DB giữ lại mọi phiên bản cũ mà snapshot của nó có thể cần. Trên PostgreSQL, VACUUM không được dọn những dead tuple đó, nên bảng và index **phình ra** (gọi là bloat) và query chậm dần. Trên InnoDB, undo log dài ra, và mỗi consistent read phải lần ngược qua nhiều phiên bản hơn mới tới được bản cần đọc.

### 7.4. Khi chạy thật (production): lỗi hay gặp, triệu chứng, cách phát hiện, cách sửa

**Sự cố 1: tồn kho bị lệch, thậm chí âm, trên MySQL.**
- *Triệu chứng.* Đối soát thấy tồn kho lệch so với tổng số đơn, nhưng không có exception nào.
- *Nguyên nhân.* Code đọc lên Java, tính, rồi ghi xuống, chạy ở REPEATABLE READ: đọc giá trị cũ từ snapshot rồi ghi đè lên thay đổi của người khác, đúng như bẫy consistent read ở trên.
- *Cách phát hiện.* Tìm những đoạn code kiểu `entity.setQty(entity.getQty() - n)` trên dữ liệu bị nhiều người tranh nhau, mà entity lại không có `@Version`.
- *Cách sửa.* Atomic update, `@Version`, hoặc `FOR UPDATE`.

**Sự cố 2: bảng PostgreSQL phình to vì một transaction bị treo.**
- *Triệu chứng.* Một bảng 2 GB phình lên 40 GB, query chậm dần, autovacuum chạy liên tục mà dung lượng không giảm.
- *Cách phát hiện.* Chạy `select pid, state, xact_start, query from pg_stat_activity where state = 'idle in transaction' order by xact_start;` để tìm những phiên đã mở transaction nhưng không làm gì. Thường bạn sẽ thấy một transaction mở từ hôm qua, do code mở transaction rồi đi chờ I/O, hoặc do một công cụ BI ai đó quên đóng. Chừng nào nó còn mở, VACUUM không được dọn mọi phiên bản cũ kể từ thời điểm đó.
- *Cách sửa.* Kill phiên đó, đặt `idle_in_transaction_session_timeout` để DB tự cắt những phiên như vậy, và sửa code để transaction luôn ngắn.

**Sự cố 3: lỗi 40001 xuất hiện sau khi nâng isolation.** Sau khi đặt `Isolation.REPEATABLE_READ` hoặc `SERIALIZABLE` trên PostgreSQL, bắt đầu thấy `CannotAcquireLockException` hoặc `ConcurrencyFailureException` với SQLState `40001`. Đây là hành vi được thiết kế, không phải bug: ở các mức này, DB từ chối thay vì để dữ liệu sai, và ứng dụng phải có retry cả transaction (đặt `@Retryable` ở bean ngoài, như mục 6).

### 7.5. Chuỗi follow-up interviewer hay hỏi tiếp

**Hỏi: REPEATABLE READ có chặn phantom không?**
Theo chuẩn SQL thì không bắt buộc phải chặn. Nhưng thực tế từng DB làm khác chuẩn. PostgreSQL REPEATABLE READ là snapshot isolation, nên không có phantom. InnoDB thì chia hai trường hợp: SELECT thường đọc từ snapshot nên không thấy phantom; còn locking read (`FOR UPDATE`, UPDATE, DELETE) dùng next-key lock để chặn người khác INSERT vào khoảng đang khoá. Dù vậy InnoDB vẫn có một ca biên: T2 chèn một dòng và commit sau khi T1 đã lấy snapshot; T1 chạy một câu UPDATE trúng dòng đó (UPDATE là current read nên thấy nó); sau đó T1 SELECT lại thì thấy dòng đó xuất hiện, vì giờ nó là dòng do chính T1 sửa.

**Hỏi: Ở READ COMMITTED, chống lost update thế nào?**
Có ba cách: atomic update (`set qty = qty - 1`), `SELECT ... FOR UPDATE` trước khi tính, hoặc `@Version`. Còn nâng isolation lên REPEATABLE READ thì chỉ giúp được trên PostgreSQL (bạn nhận lỗi 40001 thay vì mất dữ liệu), không giúp gì trên MySQL.

**Hỏi: Chống write skew thế nào nếu không muốn dùng SERIALIZABLE?**
Ý tưởng chung là biến một xung đột "ngầm" thành xung đột trên **cùng một dòng**, để khoá bình thường bắt được. Có ba cách. Một là khoá chính tập dòng đang được kiểm tra: cả hai transaction đều chạy `select ... from on_call where shift=1 for update`; bên sau phải chờ, và khi được đi tiếp thì đếm lại chỉ còn 1, nên không cho nghỉ. Hai là "vật chất hoá" xung đột bằng một dòng đại diện: ví dụ bảng `shifts` có một dòng cho ca 1, và mọi thay đổi liên quan tới ca phải khoá dòng đó trước. Ba là dùng ràng buộc của DB, nếu quy tắc biểu diễn được bằng constraint.

**Hỏi: `@Transactional(isolation = ...)` có tác dụng với transaction đang chạy không?**
Không. Isolation chỉ được áp dụng lúc **bắt đầu** một transaction mới. Propagation mặc định của `@Transactional` là `REQUIRED`, nghĩa là "đã có transaction thì tham gia vào, chưa có thì mở mới". Một method `REQUIRED` tham gia vào transaction có sẵn sẽ chạy ở mức của transaction bên ngoài, và Spring im lặng bỏ qua khai báo của bạn (chỉ báo lỗi nếu bật `validateExistingTransaction`). Muốn có mức riêng thì phải mở transaction mới bằng `REQUIRES_NEW`, với cái giá là chiếm thêm một connection ([mục 9](#9-connection-pool-hikaricp)).

**Hỏi: Đọc ở READ COMMITTED qua JPA có luôn thấy dữ liệu mới không?**
Không, với những entity đã nằm trong persistence context. `find` lấy thẳng từ map; JPQL thì có đọc dòng mới từ DB nhưng Hibernate vẫn giữ object cũ. Phải gọi `refresh()` hoặc `clear()`. Đây cũng là lý do thí nghiệm isolation bằng JPA rất dễ cho ra kết luận sai.

**Hỏi: Vì sao transaction dài lại có hại với DB dùng MVCC?**
Vì snapshot của nó có thể cần tới mọi phiên bản cũ kể từ lúc nó bắt đầu, nên DB không được phép dọn chúng: PostgreSQL thì bảng phình (bloat), InnoDB thì undo log dài ra. Ngoài ra, transaction dài còn giữ khoá ghi lâu, và giữ một connection không trả về pool.

### 7.6. Trả lời mẫu

**Bản 30 giây.** *"Có bốn mức isolation, mức sau chặn thêm một hiện tượng so với mức trước: dirty read, non-repeatable read, rồi phantom. MySQL InnoDB mặc định REPEATABLE READ; PostgreSQL, Oracle và SQL Server mặc định READ COMMITTED; còn Isolation.DEFAULT của Spring nghĩa là dùng mặc định của DB. Các DB này đều dùng MVCC: READ COMMITTED lấy snapshot mới cho mỗi câu lệnh, REPEATABLE READ dùng một snapshot cho cả transaction, nên người đọc không chặn người ghi. Bẫy lớn nhất là InnoDB REPEATABLE READ: SELECT đọc snapshot nhưng UPDATE đọc bản mới nhất, nên kiểu đọc lên Java tính rồi ghi xuống vẫn bị lost update. Còn write skew thì phải dùng SERIALIZABLE hoặc khoá một điều kiện chung."*

**Bản 2 phút.** *"Tôi tách hai lớp: tên các mức trong chuẩn SQL, và cách từng DB hiện thực chúng bằng MVCC. PostgreSQL cất nhiều phiên bản của một dòng ngay trong bảng, đánh dấu bằng xmin và xmax, rồi VACUUM dọn phiên bản cũ; InnoDB chỉ giữ bản mới nhất và dựng lại bản cũ từ undo log. READ COMMITTED lấy snapshot mới cho mỗi câu nên có non-repeatable read; REPEATABLE READ giữ một snapshot nên đọc lại vẫn thấy giá trị cũ.*

*Khác biệt quan trọng nằm ở lúc ghi. PostgreSQL REPEATABLE READ phát hiện dòng đã bị sửa sau snapshot của mình và ném lỗi 40001, buộc ứng dụng retry. InnoDB thì để UPDATE đọc bản mới nhất, nên kiểu đọc được 10, tính ra 9 trong Java, rồi ghi 9 sẽ đè mất thay đổi của người khác mà không có lỗi gì. Write skew, như ví dụ hai bác sĩ cùng xin nghỉ khi chỉ còn hai người trực, thì không có ai ghi đè cùng dòng, nên chỉ SERIALIZABLE của PostgreSQL hoặc khoá có chủ đích mới chặn được.*

*Trong thực tế tôi giữ READ COMMITTED, dùng atomic update, @Version hoặc FOR UPDATE cho những chỗ nhạy cảm, có retry cho lỗi 40001, và giữ transaction ngắn vì transaction dài làm phình bảng. Ở tầng JPA thì nhớ thêm là persistence context có thể che mất thay đổi mới, muốn thấy phải refresh."*

▶ Chạy thử: `mvn -q -f 07-data-access/examples/pom.xml test -Dtest=IsolationLevelTest` — non-repeatable read ở READ COMMITTED, REPEATABLE READ đọc snapshot, và first-level cache của JPA "che" thay đổi của transaction khác.

📖 Bản full: [Phần 12](../07-data-access/02-spring-data-sql-database.md#phần-12-transaction-isolation-trong-db-thực-tế)

---

## 8. Index và EXPLAIN

**Interviewer muốn kiểm tra gì.** *"Index hoạt động thế nào? Composite index `(a, b, c)` dùng được cho truy vấn nào?"* rồi *"Query chậm thì bạn làm gì?"*. Họ muốn thấy bạn hình dung được B+tree (vì sao lùn, vì sao leaf sắp xếp quan trọng), áp dụng đúng quy tắc leftmost prefix với cột khoảng, biết covering index, và đọc được EXPLAIN chứ không đoán.

### 8.1. Bài toán cụ thể

Màn hình "Lệnh chờ khớp của khách hàng" chạy:

```sql
SELECT id, symbol, quantity, created_at FROM trade_orders
WHERE customer_id = 42 AND status = 'NEW' AND created_at >= '2024-06-01'
ORDER BY created_at DESC LIMIT 20;
```

Bảng 50 triệu dòng, query mất 4 giây. Đội đã có index trên `status` và một index trên `created_at` riêng lẻ, nhưng optimizer không dùng cái nào (status `NEW` chiếm 30% bảng). Một người đề xuất thêm index cho từng cột còn lại. Cách đúng là một composite index thiết kế theo đúng hình dạng câu query.

### 8.2. Bên trong hoạt động thế nào — đi từng bước

Để biết vì sao index trên `status` vô dụng còn một composite index lại giải được bài toán, cần hình dung index nằm trên đĩa trông ra sao. Mọi quy tắc "cột nào trước, cột nào sau" đều suy ra được từ đó.

**Cần nhớ:** B+tree, composite index và quy tắc leftmost prefix, covering index, clustered vs secondary, `EXPLAIN (ANALYZE)`, sargable.

**Câu "có những loại index nào" có hai cách trả lời, và nên nói cả hai.** Cách thứ nhất phân loại theo **cấu trúc dữ liệu** bên dưới, tức index được cất trên đĩa ra sao; cách thứ hai phân loại theo **cách bạn định nghĩa** index (trên cột nào, ràng buộc gì). Một index cụ thể luôn có một thuộc tính ở mỗi cách, ví dụ "một B-tree, unique, composite".

Theo cấu trúc dữ liệu, có năm loại hay gặp:
1. **B-tree (B+tree)**: mặc định của PostgreSQL và InnoDB, phục vụ `=`, khoảng, `ORDER BY`, `LIKE 'abc%'`. Gần như mọi index bạn tạo là loại này; phần lớn mục này nói về nó.
2. **Hash**: chỉ phục vụ `=`. PostgreSQL có (`USING hash`); InnoDB không cho tạo, chỉ tự dùng nội bộ (adaptive hash index).
3. **GIN** (PostgreSQL): index "ngược", mỗi phần tử trỏ về các dòng chứa nó; dùng cho cột mảng, `jsonb` (`@>`), full-text search. MySQL có `FULLTEXT` cho mục đích tìm kiếm văn bản.
4. **GiST / SP-GiST** (PostgreSQL): cho dữ liệu hình học, khoảng (range), tìm gần đúng; MySQL có `SPATIAL` index (R-tree) cho dữ liệu địa lý.
5. **BRIN** (PostgreSQL): chỉ lưu min/max cho mỗi khối trang, cực nhỏ, hợp với bảng rất lớn mà dữ liệu tăng theo thời gian (log, sự kiện).

Theo cách định nghĩa, có sáu khái niệm cần gọi đúng tên, cả sáu đều được giải thích kỹ ở phần dưới:
1. **Unique index**: không cho hai dòng trùng giá trị; khoá chính và ràng buộc `UNIQUE` được DB hiện thực bằng chính loại này.
2. **Composite index**: index trên nhiều cột, tuân theo quy tắc leftmost prefix.
3. **Covering index**: index chứa đủ mọi cột query cần, nên không phải đọc bảng.
4. **Partial index** (PostgreSQL): chỉ index những dòng thoả một điều kiện.
5. **Expression / functional index**: index trên một biểu thức như `LOWER(email)`.
6. **Clustered và secondary (non-clustered)**: clustered index là index mà lá chứa luôn dòng dữ liệu, nên bảng được sắp theo nó (InnoDB: chính là khoá chính); secondary là mọi index khác.

```sql
CREATE UNIQUE INDEX ux_accounts_no     ON accounts (account_no);                        -- unique
CREATE INDEX ix_orders_cust_status_dt  ON trade_orders (customer_id, status, created_at); -- composite
CREATE INDEX ix_orders_cover           ON trade_orders (customer_id, status) INCLUDE (symbol); -- covering (PostgreSQL 11+)
CREATE INDEX ix_orders_open            ON trade_orders (customer_id) WHERE status = 'NEW';     -- partial (PostgreSQL)
CREATE INDEX ix_users_email_lower      ON users (LOWER(email));                          -- expression
CREATE INDEX ix_events_payload         ON events USING gin (payload);                    -- GIN cho jsonb (PostgreSQL)
CREATE INDEX ix_logs_created_brin      ON logs USING brin (created_at);                  -- BRIN (PostgreSQL)
```

Năm câu đầu đều tạo B-tree (không ghi `USING` thì mặc định là B-tree), chỉ khác cách định nghĩa; hai câu cuối đổi hẳn cấu trúc dữ liệu. Phía JPA, bạn khai index bằng `@Table(indexes = @Index(name = "...", columnList = "customer_id, status, created_at"))`, nhưng annotation này chỉ có tác dụng khi Hibernate tự sinh schema; ở production index nên nằm trong migration Flyway/Liquibase. Người từ SQL Server cần chú ý một khác biệt: SQL Server cho bạn chọn clustered index tuỳ ý, còn InnoDB luôn cluster theo khoá chính và PostgreSQL không có clustered index thường trực (lệnh `CLUSTER` chỉ sắp lại bảng một lần).

**Index là một cây B+tree.** Loại index mặc định của cả PostgreSQL lẫn InnoDB là B+tree, một cây luôn cân bằng (mọi lá cách gốc cùng số tầng). Mỗi nút của cây là một **trang** trên đĩa, tức một khối có kích thước cố định mà DB đọc/ghi một lần:

```
                         [ 50 | 100 ]                       ← root (1 trang)
              /               |              \
      [10|20|30]          [60|70|80]        [120|150]       ← internal (vài trăm–hơn nghìn key mỗi trang)
       /  |  |  \           ...                ...
   leaf ↔ leaf ↔ leaf ↔ leaf ↔ leaf ↔ ...                    ← leaf: key đã SẮP XẾP + con trỏ tới row, liên kết đôi
```

Đi thử một lần tìm `customer_id = 70`. Bắt đầu ở root: 70 nằm giữa 50 và 100, nên đi xuống nhánh giữa. Tới nút internal `[60|70|80]`, đi tiếp xuống lá chứa các entry 70. Đến lá rồi thì đọc sang phải chừng nào còn gặp 70. Mỗi bước xuống là đọc một trang (InnoDB 16 KB, PostgreSQL 8 KB).

Vì sao cây này nhanh? Vì nó rất "lùn". Một trang chứa được hàng trăm tới hơn nghìn key, nên mỗi tầng nhân số nhánh lên hàng trăm lần. Chỉ **3–4 tầng là đủ cho hàng tỷ dòng**. Tìm một dòng trong 50 triệu dòng chỉ tốn khoảng 4 lần đọc trang, mà các tầng trên lại gần như luôn nằm sẵn trong bộ nhớ.

Điều quan trọng nhất của B+tree là **lá được sắp xếp theo key và nối với nhau** thành một chuỗi. Nhờ vậy, một khi đã tìm được điểm bắt đầu, DB chỉ việc đọc tuần tự sang bên cạnh. Đó là lý do B+tree phục vụ được:
- so sánh bằng `=`, và so sánh khoảng `<`, `>`, `BETWEEN`: tìm điểm đầu rồi đọc tới điểm cuối;
- `ORDER BY`: đọc lá theo thứ tự là đã có kết quả sắp xếp sẵn, đọc ngược là có `DESC`;
- `LIKE 'abc%'`: tiền tố cố định chính là một khoảng (mọi chuỗi từ `abc` tới trước `abd`).

Nhưng nó không phục vụ được `LIKE '%abc'`, vì không biết bắt đầu đọc từ đâu trong cây.

**InnoDB và PostgreSQL cất bảng khác nhau.** Trong InnoDB, **bản thân bảng chính là một B+tree sắp theo primary key** (gọi là **clustered index**), và lá của nó chứa toàn bộ dòng dữ liệu. Các index khác (secondary index) không trỏ tới vị trí vật lý, mà chứa giá trị khoá chính; nên tra qua secondary index thực chất là tra hai cây: tìm khoá chính trong secondary index, rồi dùng khoá chính tra tiếp trong clustered index. PostgreSQL thì cất bảng dạng **heap**, một đống dòng không theo thứ tự nào, và mọi index đều trỏ thẳng tới vị trí vật lý của tuple trong heap.

**Composite index và quy tắc leftmost prefix.** Composite index là index trên nhiều cột. Index `(customer_id, status, created_at)` được sắp theo `customer_id` trước; trong cùng một `customer_id` thì sắp theo `status`; trong cùng một `status` thì sắp theo `created_at`. Nó giống một cuốn danh bạ sắp theo (họ, tên đệm, tên): tìm theo họ thì nhanh, theo họ cộng tên đệm cũng nhanh, nhưng **chỉ biết tên** thì phải lật cả cuốn. Quy tắc "chỉ dùng được index khi điều kiện bắt đầu từ cột trái nhất" gọi là **leftmost prefix**. Bảng dưới áp quy tắc này vào từng dạng điều kiện; "seek" nghĩa là nhảy thẳng tới đúng vị trí trong cây thay vì quét:

| Điều kiện | Seek được bằng index? | Giải thích |
|---|---|---|
| `customer_id = ?` | Có | Cột trái nhất |
| `customer_id = ? AND status = ?` | Có | Tiền tố liên tục |
| `customer_id = ? AND status = ? AND created_at >= ?` | Có, cả ba cột | Hai cột bằng rồi một cột khoảng ở cuối: các entry thoả mãn nằm **liền nhau** |
| `customer_id = ? AND status = ? ORDER BY created_at DESC` | Có, và **không cần sort** | Trong cùng (customer, status), leaf đã sắp theo `created_at` |
| `status = ?` | Không (thông thường) | Thiếu cột đầu; các dòng `NEW` rải khắp cây. MySQL 8.0.13+ có skip scan trong vài trường hợp hẹp |
| `customer_id = ? AND created_at >= ?` | Một phần | Seek bằng `customer_id`, `created_at` chỉ lọc sau vì `status` ở giữa bị bỏ trống |
| `customer_id > ? AND status = ?` | Chỉ cột đầu | Sau cột khoảng, các cột sau không còn liền nhau |

Hai dòng cuối bảng là chỗ hay bị hỏi nhất. Khi cột ở giữa bị bỏ trống, hoặc khi gặp một so sánh khoảng, các entry thoả mãn không còn nằm liền nhau trong lá nữa, nên DB chỉ seek được tới đó, phần còn lại phải đọc rồi lọc.

Từ đó rút ra quy tắc thiết kế: **đặt các cột so sánh bằng trước, cột so sánh khoảng hoặc cột ORDER BY sau cùng**. Thêm một hệ quả: index `(a, b)` đã phục vụ được truy vấn chỉ theo `a`, nên đừng tạo thêm index `(a)` riêng. Với câu ở 8.1, index đúng là `(customer_id, status, created_at)`. Module ví dụ có một migration áp dụng đúng quy tắc này: `CREATE INDEX idx_trade_orders_status_id ON trade_orders (status, id);`, trong đó `status` dùng để lọc bằng, còn `id` dùng để sắp xếp.

**Covering index: khi index đủ cột thì không cần đọc bảng.** Bình thường, tìm xong trong index, DB còn phải sang bảng lấy những cột còn lại. Nếu index đã chứa **mọi cột** mà query cần, DB trả kết quả chỉ từ index. Trong EXPLAIN, MySQL hiện `Using index`, PostgreSQL hiện `Index Only Scan`. Câu ở 8.1 cần thêm `symbol` và `quantity`; PostgreSQL 11+ cho phép đính thêm chúng vào lá của index mà không tham gia sắp xếp: `CREATE INDEX ... ON trade_orders (customer_id, status, created_at) INCLUDE (symbol, quantity)`. Đây cũng là lý do cụ thể khiến `select *` hại hiệu năng: không index nào cover được mọi cột.

**Đọc EXPLAIN.** Đoán xem query có dùng index không thì vô ích; EXPLAIN cho bạn thấy kế hoạch thực thi (plan) mà DB thật sự chọn. Plan là một cây các bước, và bạn **đọc từ trong ra ngoài**: dòng thụt vào sâu nhất chạy trước, kết quả của nó đi lên dòng cha. Đây là ví dụ minh hoạ trên PostgreSQL, sau khi đã tạo index đúng:

```
EXPLAIN (ANALYZE, BUFFERS) SELECT ... (câu ở 8.1)

Limit  (cost=0.56..41.20 rows=20 width=40) (actual time=0.040..0.110 rows=20 loops=1)
  ->  Index Scan Backward using idx_orders_cust_status_created on trade_orders
        (cost=0.56..2450.11 rows=1205 width=40) (actual time=0.038..0.104 rows=20 loops=1)
        Index Cond: ((customer_id = 42) AND (status = 'NEW') AND (created_at >= '2024-06-01'))
        Buffers: shared hit=24
Planning Time: 0.180 ms
Execution Time: 0.130 ms
```

Đọc plan này từ dòng trong cùng ra:
- **`Index Scan Backward using idx_orders_cust_status_created`** chạy trước. DB seek vào index bằng cả ba điều kiện (dòng `Index Cond` liệt kê đủ ba), rồi đọc lá theo chiều ngược của `created_at`, nên có ngay thứ tự `DESC` mà không cần bước sort nào.
- **`Limit`** ở ngoài nhận kết quả và dừng sau 20 dòng. Vì dữ liệu đã có thứ tự, DB không phải đọc hết khoảng 1205 dòng (theo ước tính) thoả điều kiện.
- **`cost=0.56..41.20`** là chi phí **ước tính** của planner, dạng "chi phí để ra dòng đầu..tổng chi phí". Đơn vị là tương đối, không phải mili giây.
- **`actual time`** là thời gian **thật**, chỉ có khi chạy với `ANALYZE`.
- **`rows=1205`** là số dòng planner **ước tính**, để so với `actual rows`. Nếu hai con số lệch nhau hàng chục lần, thống kê của bảng đã cũ, và planner dễ chọn sai plan; chạy `ANALYZE trade_orders` để cập nhật.
- **`Buffers: shared hit=24`** nghĩa là chỉ đọc 24 trang, và cả 24 đều có sẵn trong bộ nhớ đệm.

Khi đọc plan của một query chậm, có bốn dấu hiệu xấu cần tìm: `Seq Scan` (quét tuần tự cả bảng) trên một bảng lớn; `Sort Method: external merge Disk`, tức sort không đủ bộ nhớ phải tràn xuống đĩa; `Rows Removed by Filter` rất lớn, tức đọc rất nhiều rồi vứt gần hết; và `Nested Loop` với `loops` lên tới hàng trăm nghìn.

Trên MySQL, `EXPLAIN` in ra dạng bảng, mỗi dòng một bảng tham gia query. Xem bốn cột:
- **`type`** cho biết cách truy cập, từ tốt tới tệ: `const`, `eq_ref`, `ref`, `range`, rồi `index` (quét **toàn bộ** index) và tệ nhất là `ALL` (**quét toàn bộ bảng**).
- **`key`** là index thực sự được dùng.
- **`rows`** là số dòng ước tính phải đọc.
- **`Extra`**: `Using index` là tốt (covering index); `Using filesort` và `Using temporary` thường là dấu hiệu xấu (phải sort hoặc tạo bảng tạm).

Từ MySQL 8.0.18 có thêm `EXPLAIN ANALYZE` với thời gian thật.

> ⚠️ `EXPLAIN ANALYZE` **thực sự chạy câu lệnh**. Với UPDATE/DELETE, bọc trong `BEGIN; ... ROLLBACK;`.

### 8.3. Vì sao thiết kế như vậy — trade-off

- **Vì sao dùng B+tree mà không dùng hash?** Hash chỉ phục vụ được so sánh bằng. B+tree phục vụ cả so sánh khoảng, sắp xếp và tiền tố, với chi phí O(log n), mà cơ số của log ở đây rất lớn vì mỗi nút có hàng trăm nhánh con (gọi là **fan-out**). Đĩa và bộ nhớ đệm đều đọc theo từng trang, nên một cây "lùn và béo", mỗi trang nhét được nhiều key nhất có thể, là cấu trúc tối ưu cho số lần đọc trang.
- **Index không miễn phí.** Mỗi INSERT, UPDATE hay DELETE phải cập nhật **mọi** index liên quan. Một bảng ghi nhiều mà có 10 index thì mỗi INSERT là 11 lần ghi cây: một cho bảng, mười cho index. Index còn chiếm đĩa và chiếm chỗ trong **buffer pool** (vùng bộ nhớ DB dùng để giữ các trang hay đọc). Index trên cột có ít giá trị khác nhau như `is_deleted` hay `gender` thường vô ích, vì mỗi giá trị khớp với phần lớn bảng. PostgreSQL có **partial index** cho trường hợp này: chỉ index một phần bảng, ví dụ `... WHERE deleted = false`.
- **Khoá chính trong InnoDB nên nhỏ và tăng dần.** Vì secondary index chứa giá trị khoá chính, khoá chính lớn làm mọi index phình theo. Khoá chính ngẫu nhiên như UUID v4 thì mỗi dòng mới chèn vào một chỗ bất kỳ giữa cây, khiến trang bị đầy giữa chừng và phải chẻ đôi (**page split**), lâu dần index bị phân mảnh. UUID v7 hay TSID tăng dần theo thời gian, nên dòng mới luôn chèn vào cuối cây.
- **Khi nào optimizer bỏ qua index dù có sẵn?** Có bốn trường hợp hay gặp. Thứ nhất, cột bị bọc trong hàm, như `WHERE DATE(created_at) = '2024-06-01'`: index sắp theo `created_at` chứ không theo `DATE(created_at)`. Hãy viết lại thành khoảng `created_at >= '2024-06-01' AND created_at < '2024-06-02'`; điều kiện viết sao cho dùng được index như vậy gọi là **sargable**. Thứ hai, ép kiểu ngầm, ví dụ so cột `varchar` với một số. Thứ ba, `LIKE '%x%'`. Thứ tư, optimizer ước tính query trả về phần lớn bảng; khi đó quét cả bảng thật sự rẻ hơn, vì đọc tuần tự nhanh hơn nhảy qua lại giữa index và bảng.

### 8.4. Khi chạy thật (production): lỗi hay gặp, triệu chứng, cách phát hiện, cách sửa

**Sự cố 1: query nhanh trên staging nhưng chậm trên production.** Đi theo bốn bước:
1. **Tìm đúng query cần sửa.** Dùng `pg_stat_statements` trên PostgreSQL, hoặc slow query log trên MySQL (ngưỡng đặt bằng `long_query_time`). Xếp ưu tiên theo **tổng thời gian**, tức thời gian mỗi lần nhân số lần chạy, chứ không chỉ nhìn câu chậm nhất: một câu 50 ms chạy một triệu lần mỗi ngày quan trọng hơn một câu 10 giây chạy một lần.
2. **Lấy câu đó với tham số thật.** Plan phụ thuộc vào giá trị: `status='NEW'` chiếm 30% bảng sẽ có plan khác hẳn `status='CANCELLED'` chỉ chiếm 0,1%.
3. **Chạy `EXPLAIN (ANALYZE, BUFFERS)`.**
4. **Tìm bước tốn nhất trong plan**, và so số dòng ước tính với số dòng thật.

Cách sửa thường là tạo index theo đúng hình dạng query, hoặc chạy `ANALYZE` nếu thống kê đã cũ.

**Sự cố 2: JOIN hoặc DELETE chậm trên PostgreSQL vì thiếu index cho khoá ngoại.** PostgreSQL **không tự tạo index cho cột khoá ngoại** (MySQL InnoDB thì tự tạo). Khi xoá một dòng `trade_orders`, DB phải kiểm tra xem còn dòng nào trong `executions` trỏ tới nó qua `executions.order_id` không. Không có index trên cột đó thì mỗi dòng bị xoá là một lần quét toàn bộ bảng con. Cách sửa: tạo index cho các cột khoá ngoại được dùng để JOIN hoặc bị kiểm tra khi xoá.

**Sự cố 3: thêm index làm ghi chậm đi.** Sau khi thêm 3 index để tối ưu báo cáo, API ghi chậm đi 30%. Trước hết, tìm index thừa, ví dụ index này là tiền tố của index khác. Nếu báo cáo thật sự cần nhiều index, cân nhắc chuyển báo cáo sang một replica có bộ index riêng. Và khi tạo index trên bảng lớn đang chạy production, dùng `CREATE INDEX CONCURRENTLY` (PostgreSQL) để không khoá ghi trong suốt thời gian tạo.

### 8.5. Chuỗi follow-up interviewer hay hỏi tiếp

**Hỏi: Có index `(a, b)`, query `WHERE b = ?` có dùng được không?**
Thông thường là không seek được, vì index sắp theo `a` trước, nên các giá trị `b` nằm rải rác dưới mọi giá trị `a`. Optimizer vẫn có thể chọn quét toàn bộ index, cách này rẻ hơn quét bảng nếu index chứa đủ cột cho query. MySQL 8.0.13+ còn có **skip scan**: khi `a` chỉ có rất ít giá trị khác nhau, nó lần lượt seek `(a1, b)`, `(a2, b)`... cho từng giá trị của `a`. Nhưng nếu truy vấn theo `b` là phổ biến, hãy tạo một index bắt đầu bằng `b`.

**Hỏi: Thứ tự cột trong composite index chọn thế nào?**
Ưu tiên theo hình dạng của query: cột so sánh bằng đứng trước, cột khoảng hoặc cột ORDER BY đứng sau cùng. Trong nhóm cột so sánh bằng, cột nào hay được dùng một mình thì đưa lên đầu, để index phục vụ được cả những query chỉ lọc theo cột đó. Độ chọn lọc (selectivity, tức một giá trị lọc được bao nhiêu phần trăm bảng) chỉ là tiêu chí phụ. Một index thiết kế tốt phục vụ được nhiều query khác nhau thông qua các tiền tố của nó.

**Hỏi: Vì sao query `WHERE LOWER(email) = ?` không dùng index trên `email`?**
Vì index lưu giá trị `email` gốc theo thứ tự đã sắp, còn `LOWER(email)` là một giá trị khác mà DB phải tính lại cho từng dòng. Sửa bằng **expression index**, tức index trên chính biểu thức: `CREATE INDEX ON users (LOWER(email))` trên PostgreSQL (MySQL 8.0.13+ có tính năng tương tự gọi là functional index). Hoặc lưu sẵn một cột email đã chuẩn hoá về chữ thường.

**Hỏi: `OFFSET 100000` chậm vì sao, và keyset pagination giúp gì?**
`LIMIT 20 OFFSET 100000` buộc DB đọc 100.000 dòng rồi vứt đi, chỉ để trả 20 dòng sau đó, nên trang càng sâu càng chậm. **Keyset pagination** thay OFFSET bằng điều kiện "lấy những dòng đứng sau dòng cuối cùng tôi đã thấy": `WHERE (created_at, id) < (:lastCreatedAt, :lastId) ORDER BY created_at DESC, id DESC LIMIT 20`. Với index `(created_at, id)`, đó chỉ là một lần seek, nên trang 1 hay trang 5.000 đều nhanh như nhau. Cái giá là không nhảy thẳng tới trang bất kỳ được, chỉ đi tới trang kế. Module có ví dụ: `findTop5ByIdGreaterThanOrderByIdAsc`.

**Hỏi: `cost` trong EXPLAIN của PostgreSQL có phải là mili giây?**
Không. Đó là đơn vị chi phí tương đối của planner, quy ước đọc một trang tuần tự bằng 1.0, và chỉ dùng để so các plan với nhau. Thời gian thật chỉ xuất hiện ở `actual time`, khi bạn chạy `EXPLAIN ANALYZE`.

**Hỏi: Có nên tạo index cho mọi cột hay xuất hiện trong WHERE?**
Không. Nhiều index trên từng cột riêng lẻ thường thua một composite index đúng hình dạng query, mà mỗi index lại thêm chi phí ghi và bộ nhớ. Tôi bắt đầu từ những query quan trọng nhất, xếp theo tổng thời gian, thiết kế composite index cho chúng, rồi định kỳ tìm những index không ai dùng (`pg_stat_user_indexes.idx_scan = 0`) để xoá.

### 8.6. Trả lời mẫu

**Bản 30 giây.** *"Index mặc định là B+tree, một cây cân bằng chỉ 3–4 tầng, với các lá được sắp xếp và nối với nhau, nên nó phục vụ được so sánh bằng, so sánh khoảng, ORDER BY và LIKE có tiền tố. Composite index tuân theo leftmost prefix: chỉ seek được khi điều kiện bắt đầu từ cột trái nhất và liên tục, và gặp một cột so sánh khoảng thì các cột sau đó không seek được nữa. Vì vậy tôi đặt cột so sánh bằng trước, cột khoảng sau cùng. Covering index chứa đủ cột nên không cần đọc bảng. Index sẽ bị bỏ qua khi cột bị bọc trong hàm, bị ép kiểu, hay LIKE bắt đầu bằng wildcard; và index nào cũng có chi phí khi ghi. Khi query chậm, tôi chạy EXPLAIN ANALYZE với tham số thật chứ không đoán."*

**Bản 2 phút.** *"Lấy ví dụ query lệnh chờ khớp: lọc theo customer_id, status, created_at lớn hơn một ngày, rồi order by created_at desc limit 20, trên bảng 50 triệu dòng. Index đơn trên status gần như vô dụng vì NEW chiếm 30% bảng. Tôi tạo composite index (customer_id, status, created_at). Hai cột so sánh bằng đứng trước nên mọi entry thoả điều kiện nằm liền nhau trong lá; cột khoảng đứng cuối vừa dùng để seek, vừa cho sẵn thứ tự. Kết quả EXPLAIN là Index Scan Backward, không có bước Sort, đọc khoảng 24 trang thay vì quét cả bảng. Nếu thêm INCLUDE các cột được select, nó thành Index Only Scan.*

*Khi đọc plan, tôi đọc từ trong ra, tìm Seq Scan trên bảng lớn, sort tràn đĩa, Rows Removed by Filter lớn, và so số dòng ước tính với số dòng thật; lệch nhiều thì chạy ANALYZE. Tôi cũng luôn nhớ chi phí: mỗi index làm chậm thao tác ghi; PostgreSQL không tự tạo index cho khoá ngoại; InnoDB cần khoá chính nhỏ và tăng dần nên tôi tránh UUID v4. Còn chọn query nào để tối ưu thì tôi lấy từ pg_stat_statements, xếp theo tổng thời gian."*

📖 Bản full: [Phần 10](../07-data-access/02-spring-data-sql-database.md#phần-10-index--b-tree-composite-covering) và [Phần 11](../07-data-access/02-spring-data-sql-database.md#phần-11-explain-và-tối-ưu-query)

---

## 9. Connection pool HikariCP

**Interviewer muốn kiểm tra gì.** *"Pool size đặt bao nhiêu? Gặp `Connection is not available, request timed out after 30000ms` thì làm gì?"* Câu trả lời "tăng pool lên 100" là tín hiệu xấu. Họ muốn thấy bạn hiểu pool là **giới hạn có chủ đích** (DB chỉ chạy song song được vài chục câu), biết các nguyên nhân thật làm pool cạn (transaction dài, I/O chậm trong transaction, `REQUIRES_NEW`, OSIV, leak), và biết chẩn đoán bằng metric và leak detection.

### 9.1. Bài toán cụ thể

Service đặt lệnh chạy ổn ở 50 request/giây. Một hôm đối tác chấm điểm rủi ro chậm từ 50 ms lên 3 giây. Trong vòng một phút, **mọi** API của service (kể cả API chỉ đọc không liên quan) trả lỗi sau đúng 30 giây:

```
HikariPool-1 - Connection is not available, request timed out after 30000ms
  (total=10, active=10, idle=0, waiting=87)
```

Điều khó hiểu là DB hoàn toàn rảnh, CPU chỉ 5%. Nguyên nhân nằm ở đoạn code này:

```java
@Transactional
public void placeOrder(OrderRequest req) {
    Account acc = accountRepository.findById(req.accountId()).orElseThrow(); // lấy connection từ đây
    RiskScore score = riskClient.check(req);                                   // HTTP 3 giây, vẫn cầm connection
    orderRepository.save(new TradeOrder(...));
}                                                                              // trả connection khi commit
```

### 9.2. Bên trong hoạt động thế nào — đi từng bước

Để hiểu vì sao một dịch vụ bên ngoài chậm lại kéo sập cả những API không liên quan, cần biết pool cho mượn connection thế nào, và cái gì xảy ra khi hết connection để cho mượn.

**Cần nhớ:** HikariCP, `maximum-pool-size`, `connection-timeout`, `max-lifetime`, `leak-detection-threshold`, và một ý: `REQUIRES_NEW` cần connection thứ hai.

**Vì sao cần pool?** Mở một connection DB mới rất tốn: phải bắt tay TCP, bắt tay TLS, xác thực, và với PostgreSQL còn phải tạo hẳn một process mới phía server. Tổng cộng từ vài tới vài chục mili giây, quá đắt nếu mỗi request làm một lần. **Connection pool** giải quyết bằng cách giữ sẵn một số connection đã mở. Request **mượn** một connection bằng `getConnection()`, dùng xong thì gọi `close()`. Nhưng connection bạn nhận được thực chất là một proxy bọc ngoài connection thật, nên `close()` không đóng gì cả mà chỉ trả connection về pool. HikariCP là pool mặc định của Spring Boot.

**Một lần mượn đi qua những bước nào?** Hikari chạy một vòng lặp:
- **Cố lấy một connection rảnh.** Nếu không có cái nào rảnh, thread **đứng chờ** tối đa `connectionTimeout` (mặc định 30 giây) để ai đó trả lại. Hết giờ mà vẫn không có thì thoát vòng lặp.
- **Lấy được rồi nhưng connection có thể đã chết.** Nếu nó bị đánh dấu loại bỏ, hoặc đã nằm rảnh khá lâu và kiểm tra thấy không còn sống, Hikari đóng nó, trừ đi thời gian đã chờ, rồi quay lại mượn cái khác.
- **Connection tốt.** Hikari ghi metric, bật một bộ hẹn giờ cho leak detection (giải thích bên dưới), rồi trả về proxy connection.
- **Sau vòng lặp**: hết thời gian chờ mà không mượn được, Hikari ném exception.

**Nếu muốn nhìn vòng lặp này trong mã nguồn** (để đối chiếu, không cần nhớ):

```java
// com.zaxxer.hikari.pool.HikariPool#getConnection (HikariCP 6.3, rút gọn)
do {
    var poolEntry = connectionBag.borrow(timeout, MILLISECONDS);   // chờ tối đa connectionTimeout
    if (poolEntry == null) {
        break; // We timed out... break and throw exception
    }
    final var now = currentTime();
    if (poolEntry.isMarkedEvicted()
            || (elapsedMillis(poolEntry.lastAccessed, now) > aliveBypassWindowMs && isConnectionDead(poolEntry.connection))) {
        closeConnection(poolEntry, ...);                           // connection chết: bỏ, mượn cái khác
        timeout = hardTimeout - elapsedMillis(startTime);
    }
    else {
        metricsTracker.recordBorrowStats(poolEntry, startTime);
        return poolEntry.createProxyConnection(leakTaskFactory.schedule(poolEntry)); // hẹn giờ leak detection
    }
} while (timeout > 0L);
metricsTracker.recordBorrowTimeoutStats(startTime);
throw createTimeoutException(startTime);
```

> 📎 **Để tra mã nguồn (không cần thuộc):** `HikariPool#getConnection` → `connectionBag.borrow`; hẹn giờ leak detection: `leakTaskFactory.schedule`; exception tạo trong `createTimeoutException`; giá trị mặc định ở bảng dưới đọc từ `HikariConfig`.

Exception ném ra là `SQLTransientConnectionException` với thông điệp *"... Connection is not available, request timed out after Nms (total=, active=, idle=, waiting=)"*. Bốn con số trong ngoặc là manh mối chẩn đoán đầu tiên: `total` là tổng số connection trong pool, `active` là số đang bị mượn, `idle` là số đang rảnh, `waiting` là số thread đang xếp hàng chờ. Như ở 9.1, `active=10, idle=0` nghĩa là cả 10 connection đều đang bị **giữ**; pool cạn vì người mượn không trả, chứ không phải vì DB chậm.

**Các giá trị mặc định cần biết** (HikariCP 6.3):

| Tham số (`spring.datasource.hikari.*`) | Mặc định | Ý nghĩa và lưu ý |
|---|---|---|
| `maximum-pool-size` | 10 | Trần số connection |
| `minimum-idle` | bằng `maximum-pool-size` | Hikari khuyên để pool cố định kích thước |
| `connection-timeout` | 30.000 ms | Thời gian chờ mượn; tối thiểu 250 ms |
| `idle-timeout` | 600.000 ms (10 phút) | Chỉ có tác dụng khi `minimum-idle` nhỏ hơn max |
| `max-lifetime` | 1.800.000 ms (30 phút) | Phải **ngắn hơn** timeout phía DB/firewall/load balancer vài phút |
| `keepalive-time` | 120.000 ms (2 phút) ở bản 6.x | Ping connection rảnh để không bị cắt ngầm |
| `leak-detection-threshold` | 0 (tắt) | Bật thì tối thiểu 2.000 ms, nhỏ hơn thì bị tự tắt |

**Trong file cấu hình thật, các tham số trên trông thế nào?** Bảng chỉ liệt kê mặc định; dưới đây là một cấu hình điển hình cho một service REST chịu tải, kèm lý do của từng con số:

```yaml
spring:
  datasource:
    hikari:
      maximum-pool-size: 10            # tính từ số core DB server × số instance, KHÔNG theo số thread
      minimum-idle: 10                 # = max: pool cố định, không phải mở connection lúc đang bận
      connection-timeout: 3000         # 3 giây thay vì 30: thất bại nhanh, không dồn hàng đợi thread
      max-lifetime: 1500000            # 25 phút: ngắn hơn timeout của DB/firewall (ví dụ 30 phút)
      keepalive-time: 120000           # ping connection rảnh mỗi 2 phút để firewall không cắt ngầm
      leak-detection-threshold: 60000  # cảnh báo connection bị giữ quá 60 giây, kèm stack trace chỗ mượn
  jpa:
    open-in-view: false                # OSIV giữ connection suốt request (mục 3)
```

Mỗi dòng ứng với một sự cố ở 9.4: `connection-timeout` ngắn để lỗi pool cạn lộ ra trong vài giây thay vì treo 30 giây; `max-lifetime` và `keepalive-time` chống "Communications link failure" buổi sáng; `leak-detection-threshold` chỉ ra chỗ giữ connection quá lâu; tắt OSIV loại bỏ một nguồn giữ connection phổ biến. Với .NET, pool nằm sẵn trong ADO.NET và cấu hình bằng connection string (`Max Pool Size=100` là mặc định của SqlClient); Java tách pool thành một thư viện riêng, nên mới có cả một nhóm tham số như thế này.

**Pool cạn vì `REQUIRES_NEW`: thí nghiệm thật.** Ngoài I/O chậm, có một cách làm cạn pool rất khó nhận ra. `REQUIRES_NEW` là kiểu propagation buộc Spring mở một transaction **mới, độc lập** cho method bên trong, kể cả khi đang có transaction bên ngoài. Thí nghiệm: pool chỉ 1 connection, `connection-timeout=2000`, transaction ngoài gọi một transaction `REQUIRES_NEW` bên trong:

```java
outer.executeWithoutResult(s -> {               // transaction ngoài: đang giữ connection duy nhất
    invoices.count();
    inner.executeWithoutResult(s2 -> invoices.count());   // REQUIRES_NEW: treo transaction ngoài, xin connection THỨ HAI
});
```
```
ERROR o.h.engine.jdbc.spi.SqlExceptionHelper : HikariPool-1 - Connection is not available,
      request timed out after 2005ms (total=1, active=1, idle=0, waiting=0)
[LAB] sau 2181 ms: org.springframework.transaction.CannotCreateTransactionException: Could not open JPA EntityManager for transaction
[LAB root] java.sql.SQLTransientConnectionException: HikariPool-1 - Connection is not available, request timed out after 2005ms (total=1, active=1, idle=0, waiting=0)
```

Chuyện gì đã xảy ra? Transaction ngoài đang cầm connection duy nhất. Khi vào `REQUIRES_NEW`, Spring **không trả** connection đó về pool mà chỉ tạm "treo" transaction ngoài lại, rồi xin pool một connection **thứ hai** cho transaction mới. Pool không còn cái nào, nên chờ 2 giây rồi báo lỗi. Thông điệp cho thấy rõ: `total=1, active=1`, và người đang giữ connection đó lại chính là thread đang chờ.

Nói cách khác, mỗi luồng đi qua method này cần **hai** connection cùng lúc. Ở production với pool 10, hãy hình dung 10 request đồng thời vào method này: cả 10 đều đang giữ connection ngoài và cùng chờ connection thứ hai. Không ai trả, nên tất cả chờ đủ 30 giây rồi cùng lỗi. Đây là **deadlock của pool**, và DB hoàn toàn không biết gì vì nó xảy ra trong ứng dụng. Wiki của HikariCP đưa ra công thức kích thước tối thiểu để tránh: `pool size ≥ Tn × (Cm − 1) + 1`, trong đó `Tn` là số thread tối đa và `Cm` là số connection tối đa một thread giữ cùng lúc. Với 10 thread mỗi thread giữ 2 connection, cần ít nhất 10 × 1 + 1 = 11.

**Leak detection: tìm code mượn mà không trả.** "Leak" ở đây là connection được mượn nhưng không bao giờ được trả, hoặc bị giữ quá lâu. Bật `leak-detection-threshold=60000`, và mỗi lần cho mượn, Hikari hẹn một bộ đếm giờ (bước "connection tốt" trong vòng lặp ở trên). Nếu sau 60 giây connection vẫn chưa được trả, Hikari ghi log `Connection leak detection triggered for <conn> on thread <tên thread>, stack trace follows`, kèm một `java.lang.Exception: Apparent connection leak detected` mang **stack trace tại đúng chỗ đã mượn**. Đây là cách nhanh nhất để tìm ra đoạn code có lỗi, ví dụ một chỗ gọi `dataSource.getConnection()` mà không đặt trong try-with-resources.

**Vậy pool nên to bao nhiêu?** Giới hạn thật nằm ở DB chứ không ở ứng dụng. Một DB server 8 core chỉ thực sự chạy song song được khoảng 8 câu lệnh dùng CPU, cộng thêm một ít cho những câu đang chờ đĩa. Thêm connection vượt quá mức đó không làm DB làm được nhiều việc hơn, chỉ làm các câu lệnh tranh nhau CPU, khoá và bộ nhớ đệm nhiều hơn. Wiki HikariCP (trang "About Pool Sizing") đưa công thức khởi điểm: `connections = (core_count × 2) + effective_spindle_count`, trong đó `core_count` là số core của **DB server** và `effective_spindle_count` là số ổ đĩa có thể làm việc song song. Từ con số khởi điểm đó, đo rồi chỉnh. Và luôn nhân với số instance: 20 pod, mỗi pod pool 10, là 200 connection, phải nhỏ hơn `max_connections` của DB (PostgreSQL mặc định chỉ 100). Khi có hàng trăm pod, hãy đặt một proxy pool phía DB như PgBouncer hay RDS Proxy.

### 9.3. Vì sao thiết kế như vậy — trade-off

- **Vì sao pool nhỏ lại nhanh hơn?** Hãy so hai trường hợp với 1.000 request đồng thời. Với 10 connection, 990 request xếp hàng **trong ứng dụng**, một việc rất rẻ, còn 10 câu lệnh chạy trên DB mà không phải tranh nhau gì. Với 1.000 connection, cả 1.000 câu cùng tranh CPU, khoá và bộ nhớ đệm trên DB; mỗi câu chậm đi, và tổng thông lượng còn giảm. Pool đóng vai trò **cái van** bảo vệ DB. Điều này càng quan trọng với virtual threads: hàng nghìn virtual thread vẫn nên chia nhau một pool nhỏ, đừng tăng pool theo số thread.
- **Vì sao `connection-timeout` 30 giây là quá dài cho một API?** Vì người dùng không chờ tới 30 giây, trong khi suốt thời gian đó thread bị giữ và hàng đợi cứ dồn lên. Nhiều đội đặt 2–5 giây để thất bại nhanh (fail fast) và để circuit breaker kịp phát hiện sự cố. Cái giá là với một đợt tải tăng vọt ngắn, lỗi sẽ lộ ra sớm hơn.
- **Vì sao `max-lifetime` phải ngắn hơn timeout phía DB?** Firewall, load balancer, hay chính DB (MySQL có `wait_timeout`) có thể âm thầm cắt một connection đã mở quá lâu. Hikari không biết chuyện đó, nên request nào mượn phải connection đã chết sẽ gặp lỗi `Communications link failure`. Hikari tự đóng và thay mới mỗi connection khi nó đạt `max-lifetime` (cộng thêm chút ngẫu nhiên để các connection không bị thay cùng lúc). Đặt `max-lifetime` ngắn hơn timeout của hạ tầng nghĩa là Hikari luôn chủ động thay trước khi bị cắt.

### 9.4. Khi chạy thật (production): lỗi hay gặp, triệu chứng, cách phát hiện, cách sửa

**Sự cố 1: I/O chậm bên trong transaction (bài toán ở 9.1).**
- *Triệu chứng.* `active` bằng max, `waiting` tăng vọt, DB thì rảnh. Thời gian mỗi lần giữ connection (metric `hikaricp_connections_usage_seconds`) tăng đúng theo độ trễ của dịch vụ bên ngoài.
- *Cách phát hiện.* Lấy thread dump bằng `jcmd <pid> Thread.print`. Bạn sẽ thấy hàng chục thread đang đứng ở `SocketInputStream.read` của HTTP client, và nhìn xuống dưới trong stack thì thấy chúng nằm **bên trong** `TransactionInterceptor`, tức là đang ở giữa một transaction.
- *Cách sửa.* Gọi dịch vụ ngoài **trước** khi mở transaction: tách method để transaction chỉ bọc phần ghi DB. Đặt timeout cho HTTP client. Tắt OSIV.

**Sự cố 2: deadlock của pool vì `REQUIRES_NEW`.**
- *Triệu chứng.* Dưới tải, các request đồng loạt chờ đúng bằng `connection-timeout` rồi lỗi, sau đó hệ thống tự hồi phục khi tải giảm. Thread dump cho thấy các thread đang đứng trong `HikariPool.getConnection`, mà phía dưới stack của chúng vẫn còn một transaction đang mở.
- *Cách sửa.* Tránh `REQUIRES_NEW` trên những đường xử lý nóng. Ví dụ, nếu dùng nó để ghi audit log, hãy chuyển sang ghi sau khi commit bằng `@TransactionalEventListener`, hoặc đẩy vào hàng đợi. Nếu bắt buộc giữ, đặt kích thước pool theo công thức `Tn × (Cm − 1) + 1`.

**Sự cố 3: "Communications link failure" vào mỗi buổi sáng.**
- *Triệu chứng.* Request đầu tiên sau một đêm vắng khách bị lỗi, còn các request sau thì bình thường.
- *Nguyên nhân.* Firewall cắt những connection rảnh quá 1 giờ, trong khi `max-lifetime` hoặc `keepalive-time` không được đặt cho phù hợp.
- *Cách sửa.* Đặt `max-lifetime` nhỏ hơn timeout của hạ tầng, và giữ `keepalive-time` để Hikari định kỳ "ping" các connection rảnh.

**Theo dõi gì trên dashboard?** Spring Boot Actuator tự đăng ký các metric của Hikari qua Micrometer. Sáu metric nên có:
- `hikaricp_connections_active` và `hikaricp_connections_idle`: số connection đang bận và đang rảnh.
- `hikaricp_connections_pending`: số thread đang chờ mượn.
- `hikaricp_connections_timeout_total`: tổng số lần chờ quá hạn.
- `hikaricp_connections_acquire_seconds`: mất bao lâu để mượn được.
- `hikaricp_connections_usage_seconds`: mỗi lần mượn giữ bao lâu.

Đặt cảnh báo khi `pending > 0` kéo dài, hoặc khi `timeout_total` tăng.

### 9.5. Chuỗi follow-up interviewer hay hỏi tiếp

**Hỏi: Thấy lỗi hết connection, việc đầu tiên bạn làm là gì?**
Tôi đọc bốn con số trong thông điệp lỗi và đối chiếu với metric. Nếu `active` bằng max mà DB lại rảnh, thì vấn đề là connection bị **giữ** quá lâu, chứ không phải thiếu connection. Bước tiếp theo là xem `usage_seconds` để biết mỗi lần giữ bao lâu, và lấy thread dump để biết các thread đang giữ connection làm gì. Theo kinh nghiệm, nguyên nhân hay gặp theo thứ tự là: transaction dài hoặc gọi I/O bên trong transaction, OSIV, `REQUIRES_NEW` lồng nhau, leak, rồi query chậm hoặc chờ khoá. Trường hợp pool thật sự quá nhỏ là hiếm nhất.

**Hỏi: Transaction của Spring lấy connection lúc nào và trả lúc nào?**
Với `JpaTransactionManager`, connection được lấy ngay khi transaction bắt đầu, vì Spring cần đặt `autoCommit=false`, isolation và read-only lên connection trước khi chạy gì. Connection được trả khi commit hoặc rollback xong. Hệ quả là **toàn bộ** thân method `@Transactional` đều giữ connection, kể cả những đoạn không đụng tới DB. Đó là lý do gọi I/O bên ngoài trong transaction lại tốn kém như vậy.

**Hỏi: Dùng virtual threads thì có nên tăng pool không?**
Không tăng theo số thread. Virtual threads giúp phục vụ hàng nghìn request đồng thời mà không tốn thread của hệ điều hành, nhưng DB vẫn chỉ xử lý song song được chừng ấy câu lệnh. Pool nhỏ lúc này đóng vai trò giới hạn số việc chạy đồng thời, giống một semaphore, để bảo vệ DB. Một lưu ý riêng cho Java 21: code `synchronized` bao quanh I/O sẽ khiến virtual thread bị "ghim" (pinning) vào thread hệ điều hành, mất lợi ích của virtual thread; Java 24 trở đi đã bỏ hạn chế này.

**Hỏi: Đặt `minimum-idle` nhỏ hơn max thì được gì?**
Được tiết kiệm connection phía DB khi tải thấp. Nhưng khi tải tăng đột ngột, pool phải mở connection mới đúng vào lúc bận nhất, gây trễ. Vì vậy Hikari khuyến nghị pool kích thước cố định (`minimum-idle` bằng max, cũng là mặc định) cho dịch vụ phải chịu tải.

**Hỏi: Nhiều instance dùng chung một PostgreSQL thì tính pool thế nào?**
Tổng `số instance × maximum-pool-size`, cộng thêm các ứng dụng khác và công cụ quản trị, phải nhỏ hơn `max_connections`. Autoscaling khiến tổng này thay đổi liên tục, nên khi số pod lớn, hãy đặt PgBouncer ở chế độ transaction pooling phía DB (mỗi connection thật chỉ bị chiếm trong thời gian một transaction), và giữ pool phía ứng dụng nhỏ.

**Hỏi: Bật leak detection có làm chậm ứng dụng không?**
Rất ít. Mỗi lần mượn chỉ thêm một tác vụ hẹn giờ, và tác vụ đó bị huỷ khi connection được trả. Ngưỡng nên đặt lớn hơn thời gian giữ hợp lệ dài nhất, ví dụ 30–60 giây, để không báo nhầm cho các job dài. Lưu ý nó chỉ ghi log cảnh báo, không tự đóng connection.

### 9.6. Trả lời mẫu

**Bản 30 giây.** *"HikariCP là pool mặc định của Spring Boot, mặc định 10 connection, chờ mượn tối đa 30 giây, và max-lifetime 30 phút, con số này phải ngắn hơn timeout phía DB. Pool to hơn không làm nhanh hơn, vì DB chỉ chạy song song được theo số core. Tôi bắt đầu từ số core của DB server nhân hai cộng số đĩa, nhân với số instance thì phải dưới max_connections, rồi đo và chỉnh. Khi gặp lỗi 'Connection is not available' mà active bằng max, tôi đi tìm chỗ giữ connection quá lâu: I/O chậm trong transaction, OSIV, REQUIRES_NEW lồng nhau, hay leak. Tôi không tăng pool ngay."*

**Bản 2 phút.** *"Mỗi lần mượn, Hikari lấy một connection rảnh, nếu không có thì chờ tối đa connectionTimeout; nó kiểm tra connection còn sống nếu đã rảnh lâu, và bật hẹn giờ cho leak detection. Hết thời gian chờ thì nó ném SQLTransientConnectionException kèm bốn số total, active, idle, waiting, và đó là manh mối đầu tiên của tôi.*

*Tôi từng thấy cả một service sập vì một method @Transactional gọi HTTP sang dịch vụ chấm điểm rủi ro. Dịch vụ đó chậm lên 3 giây, nên mỗi request giữ connection 3 giây, và 10 connection chỉ phục vụ được khoảng 3 request mỗi giây. Mọi API khác, kể cả API chỉ đọc, đều chờ 30 giây rồi lỗi, trong khi DB thì rảnh. Cách sửa là gọi HTTP trước khi mở transaction.*

*Bẫy thứ hai là REQUIRES_NEW: nó treo transaction ngoài nhưng không trả connection, nên mỗi luồng cần hai connection cùng lúc. Tôi đã tái hiện với pool 1 connection là timeout ngay; ở production, dưới tải, nó thành deadlock của pool.*

*Về kích thước, pool là cái van bảo vệ DB, kể cả khi dùng virtual threads. Nên tôi giữ pool nhỏ, đặt connection-timeout ngắn để thất bại nhanh, bật leak-detection-threshold, và theo dõi pending, usage, timeout qua Micrometer."*

📖 Bản full: [Phần 8](../07-data-access/02-spring-data-sql-database.md#phần-8-hikaricp--connection-pool-tuning)

---

## 10. Spring Data repository được tạo ra thế nào

**Interviewer muốn kiểm tra gì.** *"Bạn chỉ viết interface, vậy implementation ở đâu ra?"* và *"`findByStatusAndCreatedAtAfter` thành SQL bằng cách nào?"*. Mức hiểu cơ chế là nói được: proxy, `SimpleJpaRepository`, chuỗi interceptor, derived query được phân tích lúc khởi động. Mức production là biết các bẫy: `deleteBy` derived load từng entity, `@Modifying` bỏ qua persistence context, transaction mặc định `readOnly` của repository.

### 10.1. Bài toán cụ thể

Một dev mới sửa tên field `status` thành `orderStatus` trong entity và quên đổi tên method `findByStatus` trong repository; ứng dụng **không khởi động được**. Một dev khác viết `deleteByCreatedAtBefore(cutoff)` để dọn 2 triệu bản ghi cũ; job chạy 2 giờ và tốn vài GB heap. Một người khác thắc mắc vì sao gọi `repository.findAll()` từ một method không có `@Transactional` vẫn chạy trong transaction. Cả ba đều giải thích được khi biết repository được tạo ra thế nào.

### 10.2. Bên trong hoạt động thế nào — đi từng bước

Bạn chỉ viết một interface, nhưng lúc chạy lại có một object thật để gọi. Câu hỏi của mục này là object đó được dựng thế nào, và một lời gọi method đi qua những tầng nào trước khi thành SQL. Biết được điều đó thì cả ba hiện tượng ở 10.1 đều có lời giải.

**Cần nhớ:** `JpaRepository` và cây interface của nó, JDK dynamic proxy, `SimpleJpaRepository`, derived query (phân tích lúc khởi động), `@Query` / `@Modifying`, projection, và một ý: repository mặc định `@Transactional(readOnly = true)`.

**Bạn kế thừa interface nào? Cây repository có sáu tầng.** Trước khi hỏi "implementation ở đâu ra", cần biết bạn đang khai báo cái gì. Spring Data 3.x có các interface sau, mỗi tầng thêm một nhóm method:
1. **`Repository<T, ID>`**: interface đánh dấu, không có method nào. Kế thừa nó khi bạn chỉ muốn lộ ra đúng vài method tự khai báo.
2. **`CrudRepository<T, ID>`**: CRUD cơ bản: `save`, `saveAll`, `findById`, `existsById`, `findAll`, `count`, `deleteById`, `delete`...; các method trả nhiều phần tử trả về `Iterable`.
3. **`ListCrudRepository<T, ID>`** (từ 3.0): như trên nhưng trả về `List` thay cho `Iterable`.
4. **`PagingAndSortingRepository<T, ID>`**: `findAll(Sort)` và `findAll(Pageable)`; từ 3.0 **không còn** kế thừa `CrudRepository` (bẫy ở 10.5).
5. **`ListPagingAndSortingRepository<T, ID>`** (từ 3.0): như trên nhưng trả `List`.
6. **`JpaRepository<T, ID>`**: gộp tầng 3 và 5, thêm các method riêng của JPA: `flush`, `saveAndFlush`, `saveAllAndFlush`, `deleteAllInBatch`, `getReferenceById`, và cả Query by Example.

```java
public interface TradeOrderRepository extends JpaRepository<TradeOrder, Long> {   // cách phổ biến nhất (module dùng đúng cách này)
    List<TradeOrder> findByStatus(Status status);                                   // + method tự khai báo
}
interface AuditReadOnlyRepo extends Repository<AuditEvent, Long> {                  // chỉ lộ ra đúng 2 method, không có save/delete
    Optional<AuditEvent> findById(Long id);
    List<AuditEvent> findTop10ByOrderByIdDesc();
}
```

Cách thứ nhất cho bạn toàn bộ CRUD miễn phí; cách thứ hai dùng khi muốn repository chỉ-đọc thật sự, vì method nào không khai báo thì không tồn tại để ai gọi nhầm. Cả hai cùng được dựng bằng cơ chế proxy bên dưới. So với EF Core, `JpaRepository` gần với một `DbSet<T>` được bọc sẵn thành repository, nhưng ở EF bạn tự viết repository (hoặc dùng thẳng `DbSet`), còn Spring Data **sinh** implementation từ interface.

**Có bảy cách viết query trong Spring Data JPA**, từ ít code tới nhiều quyền kiểm soát:
1. **Derived query**: suy ra từ tên method. `List<TradeOrder> findBySymbolAndStatusOrderByIdDesc(String symbol, Status status);`
2. **`@Query` với JPQL**: `@Query("select o from TradeOrder o where o.quantity > :q") List<TradeOrder> big(@Param("q") int q);`
3. **`@Query` native SQL**: `@Query(value = "select * from trade_orders where symbol = ?1", nativeQuery = true)`; dùng khi cần cú pháp riêng của DB (window function, `for update skip locked`...).
4. **Named query**: `@NamedQuery(name = "TradeOrder.findOpen", query = "...")` đặt trên entity; Spring Data tự ghép theo tên method `findOpen`. Ít dùng ngày nay.
5. **Specification (Criteria API)**: ghép điều kiện động lúc chạy, cho màn hình tìm kiếm nhiều bộ lọc tuỳ chọn (xem "Các câu hỏi nhanh").
6. **Query by Example**: truyền một entity mẫu, field nào khác null thành điều kiện. `orders.findAll(Example.of(probe))`.
7. **Custom implementation (fragment)**: tự viết bằng `EntityManager`, `JdbcTemplate` hoặc Querydsl/jOOQ khi các cách trên không đủ (10.5).

Với derived query, phần sau `By` ghép từ **tên thuộc tính** và **từ khoá**. Những từ khoá hay dùng nhất: `And`, `Or`, `Between`, `LessThan`/`GreaterThanEqual`, `Before`/`After`, `Like`/`Containing`/`StartingWith`, `In`, `IsNull`/`IsNotNull`, `True`/`False`, `IgnoreCase`, `OrderBy...Asc/Desc`, cùng tiền tố `Top5`/`First`/`Distinct`. Ví dụ `findByStatusInAndCreatedAtBetween(List<Status> s, Instant from, Instant to)` thành `where status in (...) and created_at between ? and ?`. Phần còn lại của mục này giải thích interface bạn viết biến thành object chạy được như thế nào, và tên method biến thành SQL ra sao.

**Lúc khởi động, Spring Data dựng một proxy cho mỗi interface.** Spring Boot tự bật `@EnableJpaRepositories` và quét package của ứng dụng để tìm những interface kế thừa `Repository` (log thật: *"Bootstrapping Spring Data JPA repositories in DEFAULT mode. ... Found 5 JPA repository interfaces."*). Với mỗi interface, nó đăng ký một factory chuyên tạo bean repository, và factory này lắp ráp object thật như một dây chuyền:
1. **Tạo target.** Với JPA, target là một object `SimpleJpaRepository`, class có sẵn trong Spring Data chứa code thật cho mọi method CRUD (`save`, `findById`, `findAll`, `delete`...).
2. **Dựng một proxy bọc target**, và khai báo proxy sẽ implement chính interface của bạn. Nhờ vậy bean có kiểu `TradeOrderRepository` dù bạn chưa từng viết class nào implement nó.
3. **Gắn các interceptor theo thứ tự.** Mỗi lời gọi method trên proxy sẽ đi lần lượt qua chúng:
   - trạm **dịch exception**: đổi exception của JPA thành `DataAccessException` của Spring;
   - trạm **transaction**: đọc các `@Transactional` khai báo trên `SimpleJpaRepository`;
   - trạm cho **default method** của interface;
   - trạm **query method**: lo những method bạn tự khai báo (có `@Query` hoặc suy ra từ tên);
   - trạm **chuyển tiếp**: chuyển lời gọi CRUD sang `SimpleJpaRepository` (hoặc sang code tuỳ biến của bạn).
4. **Sinh proxy.** Vì proxy dựng theo interface, đây là JDK dynamic proxy.

**Nếu muốn nhìn dây chuyền này trong mã nguồn** (để đối chiếu, không cần nhớ):

```java
// org.springframework.data.repository.core.support.RepositoryFactorySupport#getRepository (Spring Data Commons 3.5, rút gọn)
Object target = getTargetRepository(information);          // với JPA: new SimpleJpaRepository(entityInformation, em)
...
ProxyFactory result = new ProxyFactory();
result.setTarget(target);
result.setInterfaces(repositoryInterface, Repository.class, TransactionalProxy.class);
...
postProcessors.forEach(processor -> processor.postProcess(result, information));   // thêm advice dịch exception + TransactionInterceptor
if (DefaultMethodInvokingMethodInterceptor.hasDefaultMethods(repositoryInterface)) {
    result.addAdvice(new DefaultMethodInvokingMethodInterceptor());                 // default method trong interface
}
result.addAdvice(new QueryExecutorMethodInterceptor(information, getProjectionFactory(), queryLookupStrategy,
        namedQueries, queryPostProcessors, methodInvocationListeners));             // method query: @Query, derived
result.addAdvice(
        new ImplementationMethodExecutionInterceptor(information, compositionToUse, methodInvocationListeners)); // CRUD, custom impl
T repository = (T) result.getProxy(classLoader);           // JDK dynamic proxy
```

**Một lời gọi đi qua những tầng nào?** Khi service gọi `orders.findByStatus(NEW)`:

```
proxy (TradeOrderRepository)
  → trạm dịch exception        (bắt PersistenceException → DataAccessException)
    → trạm transaction          (tìm @Transactional cho method; query method tự khai báo thì không có)
      → trạm query method       (method này có query đã chuẩn bị sẵn từ lúc khởi động → chạy luôn)
         SQL: select ... from trade_orders to1_0 left join executions e1_0 on ... where to1_0.status=?
```

`findByStatus` là method bạn tự khai báo, nên trạm query method có sẵn một query đã chuẩn bị cho nó và thực thi luôn; lời gọi không bao giờ tới `SimpleJpaRepository`. (Câu SQL có `left join executions` vì method này trong module có gắn `@EntityGraph`.)

Còn với `orders.save(order)` thì khác: trạm query method không có query nào cho `save`, nên cho lời gọi đi tiếp xuống trạm chuyển tiếp, rồi tới `SimpleJpaRepository.save`, chính là đoạn code chọn persist hay merge ở mục 2. Method này có `@Transactional` riêng, không phải readOnly.

> 📎 **Để tra mã nguồn (không cần thuộc):** factory là `JpaRepositoryFactoryBean`, lắp ráp trong `RepositoryFactorySupport#getRepository`. Hai trạm đầu do `TransactionalRepositoryFactoryBeanSupport` đăng ký qua hai post-processor: `PersistenceExceptionTranslationRepositoryProxyPostProcessor` (→ `PersistenceExceptionTranslationInterceptor`) và `TransactionalRepositoryProxyPostProcessor` (→ `TransactionInterceptor`). Trạm query method là `QueryExecutorMethodInterceptor` (query suy ra từ tên là một `PartTreeJpaQuery`); trạm chuyển tiếp là `ImplementationMethodExecutionInterceptor`.

**Transaction mặc định của repository.** Đây là lời giải cho hiện tượng thứ ba ở 10.1. `SimpleJpaRepository` được đánh `@Transactional(readOnly = true)` ở mức class, còn các method ghi (`save`, `delete`, `flush`...) được đánh `@Transactional` riêng (không readOnly). Vì vậy các method **kế thừa** như `findAll()`, dù được gọi từ chỗ không có transaction, vẫn chạy trong một transaction readOnly ngắn do chính repository mở ra.

Nhưng có một ngoại lệ hay bị bỏ qua: các **query method bạn tự khai báo** trong interface (derived query, `@Query`) **không** thừa hưởng cấu hình đó, vì annotation nằm trên class `SimpleJpaRepository` chứ không nằm trên interface của bạn. Nếu chính method không có `@Transactional`, nó chạy trong transaction của người gọi, hoặc không trong transaction nào cả. Còn khi service đã có transaction, mọi method repository đều tham gia vào transaction đó (propagation `REQUIRED`).

**Derived query được phân tích thế nào?** "Derived query" là query Spring Data tự suy ra từ tên method. Trạm query method chuẩn bị query cho mọi method **ngay lúc khởi động**, theo chiến lược mặc định `CREATE_IF_NOT_FOUND`, gồm ba bước ưu tiên: nếu method có `@Query` thì dùng nó; nếu không, tìm named query tên `TradeOrder.findByStatus`; nếu vẫn không có, **suy ra từ tên method**.

Khi suy ra từ tên, việc đầu tiên là nhận dạng tiền tố. Tên method phải bắt đầu bằng một động từ thuộc bốn nhóm (tìm: `find`, `read`, `get`, `query`, `search`, `stream`; đếm: `count`; kiểm tra tồn tại: `exists`; xoá: `delete`, `remove`), có thể kèm một đoạn ở giữa bắt đầu bằng chữ hoa (như `Top5`, `Distinct`), và kết thúc phần tiền tố bằng `By`. Nhóm động từ quyết định loại query; phần sau `By` là điều kiện.

**Nếu muốn nhìn quy tắc tiền tố trong mã nguồn** (một biểu thức chính quy, để đối chiếu, không cần nhớ):

```java
// org.springframework.data.repository.query.parser.PartTree (Spring Data Commons 3.5)
private static final String QUERY_PATTERN = "find|read|get|query|search|stream";
private static final String COUNT_PATTERN = "count";
private static final String EXISTS_PATTERN = "exists";
private static final String DELETE_PATTERN = "delete|remove";
private static final Pattern PREFIX_TEMPLATE = Pattern.compile( //
        "^(" + QUERY_PATTERN + "|" + COUNT_PATTERN + "|" + EXISTS_PATTERN + "|" + DELETE_PATTERN + ")((\\p{Lu}.*?))??By");
```

Ta theo dõi Spring Data phân tích method `findTop5ByIdGreaterThanOrderByIdAsc(Long lastSeenId)` (có trong module):

| Bước | Phần tên | Kết quả |
|---|---|---|
| 1 | Khớp mẫu tiền tố: `find` + `Top5` + `By` | Loại query: SELECT; giới hạn 5 dòng |
| 2 | Phần còn lại tách tại `OrderBy`: `IdGreaterThan` | Tách theo `Or` rồi `And`: một điều kiện trên thuộc tính `id`, toán tử "lớn hơn" |
| 3 | `IdAsc` | Sắp xếp `id` tăng dần |
| 4 | Kiểm tra `id` có trong `TradeOrder` | Có; nếu không thì ném `PropertyReferenceException` |
| 5 | Dựng Criteria query | SQL thật: `select ... from trade_orders to1_0 where to1_0.id>? order by to1_0.id fetch first ? rows only` |

> 📎 **Để tra mã nguồn (không cần thuộc):** bộ phân tích tên là `PartTree` (mẫu tiền tố: hằng `PREFIX_TEMPLATE`; mỗi điều kiện là một `Part`, toán tử `GREATER_THAN`); Criteria query dựng bởi `JpaQueryCreator`.

Bước 4 là chìa khoá của hiện tượng đầu tiên ở 10.1. Vì mọi bước này chạy lúc khởi động, một tên thuộc tính sai khiến ứng dụng **dừng ngay khi start** (fail fast) với thông điệp dạng `No property 'stauts' found for type 'TradeOrder'`, kèm gợi ý `Did you mean ...` nếu tìm được tên gần giống. Đổi tên field `status` mà quên đổi `findByStatus` thì ứng dụng không chạy lên được, thay vì lỗi lúc người dùng bấm nút.

**Projection cũng đi qua đúng cơ chế này.** "Projection" là khi bạn chỉ lấy một phần các cột thay vì cả entity. Khai báo một interface `OrderView` chỉ có ba getter `getId()`, `getSymbol()`, `getQuantity()`, rồi dùng nó làm kiểu trả về của `findBySymbol`. Lúc phân tích, Spring Data thấy đúng ba thuộc tính cần dùng, nên sinh câu `select to1_0.id,to1_0.symbol,to1_0.quantity from trade_orders to1_0 where to1_0.symbol=?`. Kết quả trả về không phải entity mà là các JDK proxy implement `OrderView` (log thật: *"interface projection: 15 dòng, entity dựng = 0, class thật = jdk.proxy2.$Proxy153"*). Kiểu này gọi là **closed projection**. Ngược lại, nếu interface có getter dùng biểu thức SpEL như `@Value("#{target.symbol + ...}")` (gọi là **open projection**), Spring Data không biết trước biểu thức cần những cột nào, nên đành load cả entity.

### 10.3. Vì sao thiết kế như vậy — trade-off

- **Vì sao dùng proxy và interceptor thay vì sinh code lúc build?** Vì cùng một cơ chế phục vụ được mọi module Spring Data (JPA, MongoDB, JDBC...); mỗi module chỉ cần thay target và cách tạo query. Cái giá thứ nhất là việc phân tích dồn vào lúc khởi động, nên hàng trăm repository làm thời gian start tăng rõ; có thể đặt `spring.data.jpa.repositories.bootstrap-mode=deferred` để khởi tạo repository muộn hơn và song song với phần còn lại. Cái giá thứ hai là stack trace dài thêm nhiều tầng proxy.
- **Vì sao phân tích lúc khởi động?** Để fail fast: tên thuộc tính sai, hay JPQL sai cú pháp trong `@Query`, đều lộ ra ngay khi deploy chứ không đợi tới lúc người dùng bấm nút. Riêng native query (`nativeQuery = true`) thì Spring Data không kiểm tra được ngữ nghĩa SQL lúc khởi động.
- **Derived query hay `@Query`?** Derived query tiện cho điều kiện đơn giản, và đổi tên field là bị phát hiện ngay. Nhưng khi tên method dài như một câu văn (`findByStatusAndAccountIdAndCreatedAtBetweenOrderByCreatedAtDesc`), đó là dấu hiệu nên chuyển sang `@Query` (JPQL vẫn được kiểm tra lúc khởi động), hoặc dùng Specification/Querydsl nếu bộ lọc thay đổi theo đầu vào.
- **Vì sao repository mặc định `@Transactional(readOnly = true)`?** Để mỗi lời gọi CRUD lẻ tự có transaction (và hưởng tối ưu readOnly ở [mục 1](#1-persistence-context-trạng-thái-entity-dirty-checking-và-flush)) mà bạn không phải khai báo gì. Cái giá là dễ gây hiểu lầm: người ta tưởng gọi nhiều repository liên tiếp là "một transaction", trong khi nếu service không có `@Transactional` thì mỗi lời gọi là một transaction riêng.

### 10.4. Khi chạy thật (production): lỗi hay gặp, triệu chứng, cách phát hiện, cách sửa

**Sự cố 1: `deleteBy...` dạng derived chậm và ngốn bộ nhớ (hiện tượng thứ hai ở 10.1).**
- *Nguyên nhân.* Spring Data hiện thực `deleteByCreatedAtBefore(cutoff)` bằng cách **SELECT mọi entity khớp điều kiện, rồi gọi `em.remove()` cho từng cái một**. Nó làm vậy có chủ đích, để cascade và callback `@PreRemove` của từng entity chạy đúng. Nhưng với 2 triệu dòng, đó là 2 triệu entity nằm trong persistence context và 2 triệu câu DELETE riêng lẻ.
- *Cách sửa.* Viết thẳng một câu bulk delete: `@Modifying @Query("delete from TradeOrder o where o.createdAt < :cutoff")`. Đây chỉ là một câu SQL, đổi lại nó bỏ qua cascade, callback và persistence context. Nên chia theo lô (ví dụ mỗi lần xoá một khoảng thời gian), để mỗi câu không giữ khoá quá lâu.

**Sự cố 2: method `@Modifying` chạy mà không có transaction.**
- *Triệu chứng.* Gọi `bulkUpdateStatus(...)`, một method `@Modifying @Query` tự khai báo, từ chỗ không có transaction. Thí nghiệm thật ném `org.springframework.dao.InvalidDataAccessApiUsageException: Executing an update/delete query`, bọc bên ngoài `TransactionRequiredException` của JPA.
- *Nguyên nhân.* Như đã giải thích ở 10.2, query method tự khai báo không thừa hưởng `@Transactional` của `SimpleJpaRepository`, nên nó chạy ngoài transaction, mà JPA không cho chạy UPDATE/DELETE ngoài transaction.
- *Cách sửa.* Đặt `@Transactional` lên chính method repository, hoặc tốt hơn là lên method service bao quanh nó.

**Sự cố 3: SQL injection qua tham số sắp xếp.** Tham số bind (`:param`) chống được injection cho **giá trị**, nhưng tên cột trong `ORDER BY` thì không bind được. Nếu bạn nhận tham số `sort` từ client rồi nối chuỗi thẳng vào native query, đó là một lỗ hổng. Cách sửa: chỉ chấp nhận tên thuộc tính nằm trong một danh sách cho phép (whitelist), rồi truyền qua `Sort.by(...)` hoặc `Pageable`.

### 10.5. Chuỗi follow-up interviewer hay hỏi tiếp

**Hỏi: Repository là JDK proxy hay CGLIB proxy?**
JDK dynamic proxy, vì proxy được dựng theo **interface** của bạn (bước 2 của dây chuyền ở 10.2), còn target bên trong là `SimpleJpaRepository`. Các object trả về từ interface projection cũng là JDK proxy, như `jdk.proxy2.$Proxy153` trong log.

**Hỏi: Muốn thêm method tự viết (custom implementation) vào repository thì làm thế nào?**
Khai báo một interface phụ, gọi là **fragment**, ví dụ `OrderRepositoryCustom`. Viết class `OrderRepositoryCustomImpl` implement nó; hậu tố `Impl` là quy ước mặc định để Spring Data tự tìm ra class này. Rồi cho repository chính kế thừa thêm fragment. Lúc tạo proxy, Spring Data gộp fragment vào cùng `SimpleJpaRepository`, và trạm chuyển tiếp sẽ chuyển lời gọi tới đúng class của bạn. Bên trong class đó, bạn inject `EntityManager` hay `JdbcTemplate` như bean bình thường.

> 📎 **Để tra mã nguồn (không cần thuộc):** chỗ gộp fragment là `RepositoryComposition`; trạm chuyển tiếp là `ImplementationMethodExecutionInterceptor`.

**Hỏi: `PagingAndSortingRepository` có `save()` không?**
Từ Spring Data 3.0 thì **không**, vì nó không còn kế thừa `CrudRepository` nữa. Repository nào chỉ extend `PagingAndSortingRepository` sẽ mất `save` và `findById`. Hãy dùng `JpaRepository`, interface gộp sẵn `ListCrudRepository` và `ListPagingAndSortingRepository`, lại thêm `flush`, `saveAndFlush`, `getReferenceById`...; hoặc kế thừa cả hai interface.

**Hỏi: `Page` và `Slice` khác nhau thế nào ở tầng SQL?**
`Page` cần biết tổng số trang, nên chạy thêm một câu COUNT. Log thật cho thấy 2 câu: `select ... where to1_0.status=? order by to1_0.id fetch first ? rows only`, rồi `select count(to1_0.id) from trade_orders to1_0 where to1_0.status=?`. `Slice` thì chỉ cần biết còn trang sau hay không, nên nó lấy `size + 1` dòng: nếu nhận đủ dòng thừa thì còn trang sau. Không cần COUNT, chỉ 1 câu. Trên bảng lớn, câu COUNT có thể chậm hơn cả câu lấy dữ liệu, nên với API kiểu "xem thêm" hãy dùng `Slice` hoặc keyset.

**Hỏi: `@Modifying(clearAutomatically = true, flushAutomatically = true)` để làm gì?**
`flushAutomatically` flush những thay đổi đang chờ **trước** khi chạy bulk update, để câu UPDATE làm việc trên dữ liệu đã gồm cả những gì bạn vừa sửa. `clearAutomatically` xoá persistence context **sau** đó, để lần đọc tiếp theo không nhận lại object cũ từ first-level cache. Thiếu chúng, entity đã load sẽ giữ giá trị cũ ([mục 1](#1-persistence-context-trạng-thái-entity-dirty-checking-và-flush)).

**Hỏi: Khi nào nên bỏ Spring Data JPA để dùng `JdbcTemplate`/`JdbcClient`?**
Khi viết báo cáo phức tạp (window function, CTE), khi ghi hàng loạt lớn, hoặc khi cần kiểm soát câu SQL tuyệt đối. Một lưu ý nếu trộn hai cách trong cùng transaction: `JdbcTemplate` dùng chung connection với Hibernate, nhưng không thấy những thay đổi Hibernate chưa flush, vì SQL của chúng còn nằm trong hàng đợi, chưa được gửi xuống DB. Hãy gọi `flush()` trước khi chạy `JdbcTemplate`.

### 10.6. Trả lời mẫu

**Bản 30 giây.** *"Lúc khởi động, Spring Data tạo cho mỗi interface một JDK dynamic proxy, bên trong là một SimpleJpaRepository. Mỗi lời gọi đi qua một chuỗi interceptor: dịch exception, rồi TransactionInterceptor, rồi một interceptor chạy những method có @Query hoặc query suy ra từ tên, và cuối cùng các method CRUD được chuyển sang SimpleJpaRepository. Query suy ra từ tên được phân tích ngay lúc khởi động, nên sai tên thuộc tính thì ứng dụng không start được. SimpleJpaRepository mặc định @Transactional(readOnly = true), các method ghi có @Transactional riêng; nhưng query method tự khai báo thì không thừa hưởng, nên method @Modifying phải nhận transaction từ service."*

**Bản 2 phút.** *"Lúc khởi động, factory của Spring Data tạo một SimpleJpaRepository làm target, dựng ProxyFactory theo interface của tôi, cho post-processor thêm interceptor dịch exception và TransactionInterceptor, rồi thêm interceptor cho query method và interceptor chuyển tiếp sang implementation.*

*Khi tôi gọi findByStatus, interceptor query thấy method này đã có sẵn một query chuẩn bị từ lúc khởi động, và chạy luôn. Khi tôi gọi save, lời gọi đi xuống SimpleJpaRepository.save, nơi chọn persist hay merge dựa vào isNew.*

*Query được chuẩn bị lúc khởi động theo thứ tự: dùng @Query nếu có, rồi tới named query, cuối cùng suy ra từ tên method. Khi suy ra từ tên, bộ phân tích tên nhận tiền tố kiểu find, count, exists hay delete kết thúc bằng By, tách phần sau theo Or và And, rồi kiểm tra từng thuộc tính có tồn tại trên entity không. Vì vậy đổi tên field mà quên sửa method là ứng dụng không start được. Projection interface cũng đi qua đây: closed projection chỉ select đúng các cột cần và trả về JDK proxy, còn open projection dùng SpEL thì phải load cả entity.*

*Có ba bẫy tôi luôn chú ý. deleteBy dạng derived load từng entity rồi remove từng cái, nên với dữ liệu lớn tôi dùng @Modifying delete. @Modifying bỏ qua persistence context, nên tôi bật clearAutomatically. Và mỗi lời gọi repository nằm ngoài một service @Transactional là một transaction riêng."*

▶ Chạy thử: `mvn -q -f 07-data-access/examples/pom.xml test -Dtest=ProjectionAndPagingTest` — interface projection (0 entity, class `jdk.proxy2.$Proxy...`), record DTO bằng `select new`, `Page` (có COUNT) vs `Slice`, và keyset pagination bằng `findTop5ByIdGreaterThanOrderByIdAsc`.

📖 Bản full: [Phần 1](../07-data-access/02-spring-data-sql-database.md#phần-1-repository-hierarchy), [Phần 2](../07-data-access/02-spring-data-sql-database.md#phần-2-derived-query-query-modifying), [Phần 3](../07-data-access/02-spring-data-sql-database.md#phần-3-projections) và [Phần 5](../07-data-access/02-spring-data-sql-database.md#phần-5-pageable-page-slice-keyset-scrolling)

---

## Các câu hỏi nhanh

**JPA, Hibernate và Spring Data JPA khác nhau thế nào?**
Ba cái tên này hay bị dùng lẫn, nhưng chúng là ba tầng khác nhau. **JPA** (Jakarta Persistence, từ Spring Boot 3 nằm trong package `jakarta.persistence`) chỉ là **bản đặc tả**: một bộ interface, annotation và ngôn ngữ truy vấn JPQL, không có dòng code nào thực sự chạy. **Hibernate** là **implementation** làm việc thật: sinh SQL, quản lý persistence context, dirty checking, proxy lazy, batch, cache. **Spring Data JPA** là lớp **repository** nằm phía trên, tự sinh implementation cho interface repository lúc khởi động ([mục 10](#10-spring-data-repository-được-tạo-ra-thế-nào)). Hệ quả thực tế: N+1, lazy loading hay batch đều là chuyện của tầng Hibernate, nên đổi cách gọi repository không sửa được chúng.

**Viết `equals/hashCode` cho entity thế nào?**
Có hai cách sai phổ biến. Thứ nhất là để mặc định của `Object` (so theo địa chỉ object), sẽ sai nếu entity được cho vào cùng một `Set` qua nhiều persistence context khác nhau, vì cùng một row có thể là hai object. Thứ hai là dùng **mọi field**, như Lombok `@Data` vẫn sinh: field thay đổi thì `hashCode` đổi theo, và phần tử "biến mất" khỏi `HashSet` dù vẫn nằm trong đó; tệ hơn, `hashCode` còn chạm vào quan hệ lazy và kích hoạt SQL.

Có hai cách đúng:
- Dùng một **business key bất biến**, như mã tài khoản hay ISBN.
- Dùng id, với `equals` so `id != null && id.equals(other.id)`, và `hashCode` trả về một **hằng số** theo class (`getClass().hashCode()`). Hash là hằng số để nó không đổi khi id được gán lúc persist, nhờ đó object không "lạc" trong `HashSet`.

Khi so kiểu, dùng `instanceof` hoặc `Hibernate.getClass()` thay vì `getClass()`, vì proxy là class con của entity.

**Owning side và `mappedBy` là gì?**
Một quan hệ hai chiều giữa `TradeOrder` và `Execution` có hai field trong Java, nhưng trong DB chỉ có **một** cột khoá ngoại (`executions.order_id`). Phía giữ cột đó, thường là phía `@ManyToOne` như `Execution.order`, gọi là **owning side**: Hibernate chỉ nhìn vào phía này khi quyết định ghi gì xuống cột FK. Phía `@OneToMany(mappedBy = "order")` là **inverse side**, chỉ dùng để điều hướng trong Java. Nếu bạn chỉ thêm vào `order.getExecutions()` mà không gọi `execution.setOrder(order)`, cột `order_id` sẽ không được ghi. Vì vậy người ta viết helper như `TradeOrder.addExecution()` để cập nhật cả hai phía cùng lúc.

**Vì sao `@OneToMany` một chiều và `@ManyToMany` kiểu `List` là bẫy hiệu năng?**
Với `@OneToMany` một chiều (không có `@ManyToOne` ngược lại):
- Nếu không có `@JoinColumn`, Hibernate tạo một **bảng trung gian** giống hệt quan hệ many-to-many, dù về nghiệp vụ không cần.
- Nếu có `@JoinColumn`, Hibernate INSERT con trước (chưa có FK), rồi chạy thêm một câu UPDATE để điền cột khoá ngoại, tức thêm một câu SQL cho mỗi con.

Với `@ManyToMany` dùng `List` (tức bag): xoá một phần tử khiến Hibernate xoá **toàn bộ** các dòng của chủ sở hữu trong bảng nối, rồi chèn lại những dòng còn lại, vì bag không cho nó xác định chính xác dòng nào cần xoá.

Cách đúng: dùng `@ManyToOne` ở phía con kèm `mappedBy` ở phía cha; dùng `Set` cho `@ManyToMany`; và nếu bảng nối còn chứa thêm dữ liệu (ngày thêm, vai trò) thì tách nó thành một entity riêng.

**`cascade = REMOVE` khác `orphanRemoval = true` thế nào?**
Cascade lan một **thao tác** của cha sang con: xoá cha thì con bị xoá theo. `orphanRemoval` thì xoá con khi con **bị gỡ khỏi collection** của cha, dù cha vẫn còn: `order.getExecutions().remove(e)` sẽ sinh ra một câu DELETE cho `e`. Chỉ dùng cả hai cho quan hệ **composition**, tức con không có ý nghĩa khi đứng một mình, như các dòng hàng của một đơn. Không bao giờ đặt `CascadeType.REMOVE` hay `ALL` trên `@ManyToOne` hoặc `@ManyToMany`: xoá một đơn hàng có thể kéo theo xoá luôn khách hàng.

**Second-level cache dùng khi nào?**
First-level cache gắn với một persistence context, tức chỉ sống trong một transaction. **Second-level cache** thì dùng chung cho cả `SessionFactory` (cả ứng dụng), lưu dữ liệu entity theo id. Trong Hibernate 6, bạn cắm một thư viện cache (JCache/Ehcache/Infinispan) và bật bằng `@Cache` trên entity. Nó hợp với dữ liệu **đọc nhiều, ít đổi**, như danh mục mã chứng khoán hay cấu hình. Nó không hợp với dữ liệu đổi liên tục, và có ba điểm cần nhớ:
- Nó **không thấy** những thay đổi đi ngoài Hibernate, như SQL viết tay hay ứng dụng khác ghi vào cùng DB.
- Một câu bulk update làm vô hiệu cả vùng cache (region) của entity đó.
- Nhiều instance ứng dụng thì cần cache phân tán, nếu không mỗi instance thấy một phiên bản khác nhau.

Còn query cache (cache kết quả của query) chỉ lưu danh sách id, và bị vô hiệu mỗi khi bảng liên quan thay đổi, nên hiếm khi đáng dùng.

**`spring.jpa.hibernate.ddl-auto` nên để gì ở production?**
Để `none`, hoặc `validate` nếu muốn Hibernate kiểm tra mapping khớp với schema lúc khởi động. Mặc định Spring Boot đặt `create-drop` cho DB nhúng như H2 (khi không có Flyway/Liquibase), và `none` cho DB thật. Schema nên do **Flyway hoặc Liquibase** quản lý: mỗi thay đổi là một file migration có đánh số phiên bản (`V1__init.sql`, `V2__...`), và file đã chạy thì không bao giờ sửa lại. Muốn đổi schema mà không downtime, làm theo kiểu **expand–contract**: thêm cột mới trước (expand), triển khai code ghi vào cả hai cột, chạy backfill dữ liệu cũ, chuyển phần đọc sang cột mới, rồi tới lần deploy sau mới xoá cột cũ (contract).

**`@Enumerated(EnumType.ORDINAL)` có vấn đề gì?**
ORDINAL, cũng là mặc định, lưu **vị trí** của hằng enum (0, 1, 2...). Nếu ai đó chèn `PARTIALLY_FILLED` vào giữa enum, mọi giá trị đứng sau bị dịch số, và toàn bộ dữ liệu cũ đổi nghĩa mà không có lỗi nào. Hãy luôn dùng `EnumType.STRING`, như `TradeOrder.status` trong module. Muốn lưu gọn hơn thì dùng `AttributeConverter` để ánh xạ mỗi giá trị enum sang một mã cố định.

**Màn hình tìm kiếm có 10 điều kiện tuỳ chọn thì viết thế nào?**
Đừng viết 2^10 derived method, cũng đừng nối chuỗi JPQL. Hãy dùng **Specification**, một lớp của Spring Data xây trên Criteria API. Mỗi điều kiện là một `Specification<T>`, trả về `null` khi tham số tương ứng để trống (và `null` thì bị bỏ qua khi ghép). Ghép chúng lại bằng `where(...).and(...)`, và cho repository kế thừa `JpaSpecificationExecutor<T>` để chạy. Querydsl hay jOOQ là những lựa chọn khác, cũng type-safe. Đừng quên đặt index cho những tổ hợp điều kiện hay dùng nhất ([mục 8](#8-index-và-explain)).

**Auditing (`@CreatedDate`, `@LastModifiedBy`) hoạt động thế nào?**
Bật `@EnableJpaAuditing`, rồi gắn `@EntityListeners(AuditingEntityListener.class)` lên entity. Listener này điền giá trị trong các callback `@PrePersist` và `@PreUpdate`; thông tin người dùng lấy từ một bean `AuditorAware<T>` do bạn cung cấp, thường đọc từ `SecurityContextHolder`. Vì nó dựa trên callback của entity, **bulk update/delete và SQL viết tay sẽ không được audit**. Nếu cần lịch sử đầy đủ của từng phiên bản dữ liệu, dùng Hibernate Envers, hoặc CDC (Change Data Capture, đọc thay đổi từ log của DB) như Debezium.

**Đọc từ read replica thì cần lưu ý gì?**
Thường người ta định tuyến bằng `AbstractRoutingDataSource`, bọc trong `LazyConnectionDataSourceProxy` để việc chọn DataSource được hoãn tới khi biết transaction có readOnly hay không: transaction `readOnly = true` đi sang replica, còn lại đi primary. Rủi ro chính là **replication lag**, độ trễ để replica bắt kịp primary. Người dùng vừa đặt lệnh xong, trang danh sách đọc từ replica lại chưa thấy lệnh mới; tức là mất đảm bảo "đọc được thứ mình vừa ghi" (read-your-writes). Cách xử lý: cho các luồng đọc ngay sau khi ghi đi primary, hoặc định tuyến theo phiên, mọi lần đọc trong vài giây sau khi ghi đều đi primary.

**JPQL có bị SQL injection không?**
Có, nếu bạn nối chuỗi đầu vào vào câu JPQL hay native, kiểu `"... where name = '" + name + "'"`. Luôn dùng tham số bind (`:name`, `?1`), kể cả với `LIKE`: bind cả chuỗi `%x%` như một giá trị. Tên cột trong `ORDER BY` và tên bảng thì không bind được, nên phải kiểm tra theo danh sách cho phép rồi dùng `Sort.by(...)`.

**Offset pagination có vấn đề gì, keyset khác ra sao?**
`LIMIT 20 OFFSET 100000` buộc DB đọc 100.000 dòng rồi vứt đi, nên trang càng sâu càng chậm. Ngoài ra, nếu có dữ liệu chèn thêm giữa hai lần gọi, các dòng bị dịch vị trí, gây trùng hoặc sót giữa các trang. **Keyset** (còn gọi là seek method) không đếm vị trí mà dùng giá trị của dòng cuối trang trước: `WHERE (created_at, id) < (:c, :id) ORDER BY created_at DESC, id DESC LIMIT 20`. Với index `(created_at, id)`, đó chỉ là một lần seek. Luôn thêm `id` vào để thứ tự là duy nhất, vì nhiều dòng có thể trùng `created_at`. Cái giá là không nhảy được tới trang bất kỳ. Spring Data 3.1+ hỗ trợ kiểu này qua `Window` và `ScrollPosition`. Log thật trong module: 25 lệnh, mỗi trang 5 phần tử, chạy 6 câu `where to1_0.id>? order by to1_0.id fetch first ? rows only`; câu cuối trả về rỗng, và đó là cách biết đã hết dữ liệu.

---

## Tự kiểm tra

Trả lời thành tiếng từng câu, trong khoảng 1–2 phút, rồi mở link để đối chiếu.

1. Persistence context về bản chất là gì, và vì sao sửa entity không gọi `save()` vẫn sinh UPDATE? → [mục 1.2](#12-bên-trong-hoạt-động-thế-nào--đi-từng-bước)
2. Flush xảy ra vào những lúc nào ở `FlushMode.AUTO`? Vì sao native query lại flush mọi thứ? → [mục 1.2](#12-bên-trong-hoạt-động-thế-nào--đi-từng-bước)
3. Vì sao xoá rồi thêm lại cùng unique key trong một transaction lại lỗi? → [mục 1.5](#15-chuỗi-follow-up-interviewer-hay-hỏi-tiếp)
4. `@Transactional(readOnly = true)` làm gì bên trong Spring và Hibernate? Nó có chặn ghi không? → [mục 1.5](#15-chuỗi-follow-up-interviewer-hay-hỏi-tiếp)
5. `save()` của Spring Data chọn persist hay merge dựa vào đâu? Vì sao id tự gán tốn thêm một SELECT? → [mục 2](#2-save-persist-hay-merge)
6. Proxy lazy hoạt động thế nào? `getId()` có chạy SQL không? → [mục 3.2](#32-bên-trong-hoạt-động-thế-nào--đi-từng-bước)
7. Open Session In View là gì, vì sao Boot bật mặc định và vì sao nên tắt? → [mục 3](#3-lazy-loading-lazyinitializationexception-và-open-session-in-view)
8. Kể bốn cách sửa N+1 và khi nào dùng cách nào. → [mục 4.3](#43-vì-sao-thiết-kế-như-vậy--trade-off)
9. `HHH90003004` nghĩa là gì, sửa thế nào? `MultipleBagFetchException` từ đâu ra? → [mục 4.2](#42-bên-trong-hoạt-động-thế-nào--đi-từng-bước)
10. Vì sao IDENTITY làm mất batch insert? Pooled optimizer cấp 100 id với `allocationSize = 50` mất mấy lần gọi sequence? → [mục 5.2](#52-bên-trong-hoạt-động-thế-nào--đi-từng-bước)
11. Vẽ timeline lost update, rồi cho thấy `@Version` chặn nó bằng câu SQL nào. → [mục 6.2](#62-bên-trong-hoạt-động-thế-nào--đi-từng-bước)
12. Retry khi gặp `ObjectOptimisticLockingFailureException` phải đặt ở đâu, vì sao? → [mục 6.2](#62-bên-trong-hoạt-động-thế-nào--đi-từng-bước)
13. Pessimistic lock: timeout mặc định trên PostgreSQL và MySQL là bao nhiêu? Phòng deadlock thế nào? → [mục 6](#6-optimistic-vs-pessimistic-locking)
14. Vẽ timeline write skew. Vì sao row lock và `@Version` không chặn được? → [mục 7.2](#72-bên-trong-hoạt-động-thế-nào--đi-từng-bước)
15. Vì sao vẫn bị lost update ở REPEATABLE READ của MySQL, còn PostgreSQL thì báo lỗi 40001? → [mục 7.2](#72-bên-trong-hoạt-động-thế-nào--đi-từng-bước)
16. Composite index `(customer_id, status, created_at)` phục vụ được những điều kiện nào? Vì sao cột khoảng phải đặt cuối? → [mục 8.2](#82-bên-trong-hoạt-động-thế-nào--đi-từng-bước)
17. Đọc một plan `EXPLAIN ANALYZE`: tìm những dấu hiệu gì? → [mục 8.2](#82-bên-trong-hoạt-động-thế-nào--đi-từng-bước)
18. Gặp `Connection is not available, request timed out after 30000ms`, bạn chẩn đoán theo thứ tự nào? Vì sao `REQUIRES_NEW` có thể làm pool deadlock? → [mục 9](#9-connection-pool-hikaricp)
19. Interface repository thành object chạy được bằng cách nào? Derived query được phân tích lúc nào? → [mục 10.2](#102-bên-trong-hoạt-động-thế-nào--đi-từng-bước)
20. Vì sao `deleteBy...` derived chậm với dữ liệu lớn, và `@Modifying` khác gì? → [mục 10.4](#104-khi-chạy-thật-production-lỗi-hay-gặp-triệu-chứng-cách-phát-hiện-cách-sửa)
21. Kể bốn trạng thái entity và method nào chuyển giữa chúng; kể bốn flush mode. → [mục 1.2](#12-bên-trong-hoạt-động-thế-nào--đi-từng-bước)
22. Kể sáu `CascadeType`; `orphanRemoval` khác `REMOVE` ở đâu; vì sao không cascade qua `@ManyToOne`? → [mục 2](#2-save-persist-hay-merge)
23. Kể sáu `LockModeType`; khi nào dùng `OPTIMISTIC` cho entity bạn chỉ đọc? → [mục 6.2](#62-bên-trong-hoạt-động-thế-nào--đi-từng-bước)
24. Kể các loại index theo cấu trúc dữ liệu và theo cách định nghĩa. → [mục 8.2](#82-bên-trong-hoạt-động-thế-nào--đi-từng-bước)
25. Kể các tầng interface repository và bảy cách viết query trong Spring Data JPA. → [mục 10.2](#102-bên-trong-hoạt-động-thế-nào--đi-từng-bước)
