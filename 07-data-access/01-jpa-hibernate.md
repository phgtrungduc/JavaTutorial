# 07.1. JPA & Hibernate – Cơ chế bên trong và các vấn đề production

> Mức độ ưu tiên: ⭐⭐⭐ (rất hay hỏi) — Thời gian ôn đề xuất: 8–10 giờ

## Mục lục

- [Checklist kiến thức cần nắm](#checklist-kiến-thức-cần-nắm)
- [Phần 1: JPA vs Hibernate vs Spring Data JPA](#phần-1-jpa-vs-hibernate-vs-spring-data-jpa)
- [Phần 2: Entity lifecycle](#phần-2-entity-lifecycle)
- [Phần 3: Persistence Context, first-level cache, dirty checking, flush](#phần-3-persistence-context-first-level-cache-dirty-checking-flush)
- [Phần 4: persist vs merge, save() của Spring Data](#phần-4-persist-vs-merge-save-của-spring-data)
- [Phần 5: Mapping quan hệ](#phần-5-mapping-quan-hệ)
- [Phần 6: FetchType, LazyInitializationException, Open Session In View](#phần-6-fetchtype-lazyinitializationexception-open-session-in-view)
- [Phần 7: N+1 problem và cách giải](#phần-7-n1-problem-và-cách-giải)
- [Phần 8: Second-level cache & query cache](#phần-8-second-level-cache--query-cache)
- [Phần 9: ID generation & batch insert/update](#phần-9-id-generation--batch-insertupdate)
- [Phần 10: Optimistic vs Pessimistic locking](#phần-10-optimistic-vs-pessimistic-locking)
- [Phần 11: equals/hashCode cho entity](#phần-11-equalshashcode-cho-entity)
- [Phần 12: Các vấn đề production khác](#phần-12-các-vấn-đề-production-khác)
- [Góc nhìn từ .NET](#góc-nhìn-từ-net)
- [Câu hỏi phỏng vấn thường gặp](#câu-hỏi-phỏng-vấn-thường-gặp)
- [Bẫy thường gặp & câu hỏi follow-up](#bẫy-thường-gặp--câu-hỏi-follow-up)
- [Bài tập thực hành](#bài-tập-thực-hành)
- [Tài liệu tham khảo](#tài-liệu-tham-khảo)

## Checklist kiến thức cần nắm

- [ ] Phân biệt được JPA (bản đặc tả), Hibernate (thư viện hiện thực đặc tả đó) và Spring Data JPA (lớp repository chạy phía trên), và biết lỗi nào thuộc tầng nào.
- [ ] Kể được 4 trạng thái của entity (transient, managed, detached, removed) và method nào chuyển entity từ trạng thái này sang trạng thái khác.
- [ ] Giải thích được persistence context là gì, sống trong bao lâu khi dùng Spring, và vì sao nó đóng vai trò first-level cache.
- [ ] Giải thích được vì sao sửa field của entity mà không gọi `save()` vẫn lưu xuống DB (dirty checking), và khi nào Hibernate flush.
- [ ] Phân biệt `persist()` với `merge()`, và nói được `SimpleJpaRepository.save()` chọn gọi cái nào dựa trên `isNew()`.
- [ ] Giải thích được owning side và inverse side, vai trò của `mappedBy`, `@JoinColumn`, `@JoinTable`, và vì sao phải đồng bộ hai phía.
- [ ] Phân biệt được `CascadeType.REMOVE` với `orphanRemoval`, và biết vì sao không đặt cascade trên `@ManyToOne` hay `@ManyToMany`.
- [ ] Thuộc FetchType mặc định: `@ManyToOne`/`@OneToOne` là EAGER, `@OneToMany`/`@ManyToMany` là LAZY, và giải thích được vì sao nên chuyển hết sang LAZY.
- [ ] Giải thích được nguyên nhân của `LazyInitializationException` và các cách xử lý đúng lẫn sai.
- [ ] Giải thích được Open Session In View là gì, vì sao Spring Boot bật mặc định, và vì sao nên tắt.
- [ ] Nhận diện được N+1 và chọn đúng cách giải cho từng tình huống: JOIN FETCH, `@EntityGraph`, `@BatchSize`, DTO projection.
- [ ] Giải thích được `MultipleBagFetchException` và vì sao JOIN FETCH collection cùng phân trang lại phân trang trong RAM.
- [ ] Nói được second-level cache và query cache khác first-level cache thế nào, khi nào nên và không nên dùng.
- [ ] Giải thích được vì sao `IDENTITY` làm mất JDBC batch insert, và vì sao `SEQUENCE` kèm pooled optimizer giải quyết được.
- [ ] Cấu hình được batch: `hibernate.jdbc.batch_size`, `order_inserts`, `order_updates`, và tham số rewrite batch của driver.
- [ ] Giải thích được optimistic locking với `@Version` và pessimistic locking với `LockModeType`, và chọn cái nào cho tình huống nào.
- [ ] Viết được equals/hashCode an toàn cho entity, và giải thích được vì sao không dùng `@Data` của Lombok trên entity.
- [ ] So sánh được với EF Core: `DbContext`, change tracking, `Include`, `AsNoTracking`.

---

## Phần 1: JPA vs Hibernate vs Spring Data JPA

### 1.1. Bài toán: viết JDBC tay thì mệt thế nào?

Trước khi có ORM, muốn lưu một đơn hàng xuống DB bằng Java, bạn phải viết JDBC "trần":

```java
public void saveOrder(Order order) throws SQLException {
    String sql = "insert into orders(id, customer_id, total, status) values (?, ?, ?, ?)";
    try (Connection conn = dataSource.getConnection();
         PreparedStatement ps = conn.prepareStatement(sql)) {
        ps.setLong(1, order.getId());
        ps.setLong(2, order.getCustomerId());
        ps.setBigDecimal(3, order.getTotal());
        ps.setString(4, order.getStatus().name());
        ps.executeUpdate();
    }
}

public Order findOrder(long id) throws SQLException {
    // ... lại mở connection, viết SQL, rồi đọc từng cột từ ResultSet
    // và tự gán vào từng field của object Order
}
```

Có ba vấn đề lớn:
- **Lặp lại và dễ sai**: mỗi bảng phải viết tay câu INSERT, UPDATE, SELECT và đoạn map cột sang field. Thêm một cột là phải sửa vài chỗ.
- **Không biết cái gì đã thay đổi**: nếu bạn load một đơn hàng rồi sửa `status`, bạn phải tự nhớ để gọi câu UPDATE. Quên gọi là mất dữ liệu.
- **Quan hệ giữa các bảng**: đơn hàng có nhiều dòng hàng (order item). Muốn lấy đơn kèm dòng hàng, bạn phải tự JOIN rồi tự gom kết quả lại thành object lồng nhau.

**ORM (Object-Relational Mapping)** sinh ra để giải quyết đúng ba việc này: bạn khai báo "class `Order` ứng với bảng `orders`, field `total` ứng với cột `total`", rồi thư viện ORM tự sinh SQL, tự map kết quả, tự theo dõi thay đổi.

### 1.2. Ba tầng khác nhau

Trong thế giới Java, khi nói "dùng JPA", thực chất bạn đang dùng ba tầng chồng lên nhau. Nhiều người gọi lẫn lộn, nhưng interviewer rất hay hỏi để xem bạn có phân biệt được không.

```
┌─────────────────────────────────────────────┐
│ Spring Data JPA                             │  Repository interface, derived query,
│  (JpaRepository, SimpleJpaRepository)       │  paging, auditing... sinh code lúc runtime
├─────────────────────────────────────────────┤
│ JPA / Jakarta Persistence (SPEC)            │  jakarta.persistence.*: EntityManager,
│  @Entity, EntityManager, JPQL, Criteria     │  @Entity, JPQL — chỉ là API + đặc tả
├─────────────────────────────────────────────┤
│ Hibernate ORM (IMPLEMENTATION)              │  Session, HQL, dirty checking, cache,
│  (hoặc EclipseLink, OpenJPA)                │  batch, proxy... làm việc thực sự
├─────────────────────────────────────────────┤
│ JDBC + Driver + Connection Pool (HikariCP)  │
└─────────────────────────────────────────────┘
```

Đọc sơ đồ từ dưới lên:

1. **JDBC** là API cấp thấp nhất của Java để nói chuyện với DB: mở connection, gửi câu SQL, đọc kết quả. Mọi tầng phía trên cuối cùng đều gọi xuống JDBC. **HikariCP** là connection pool, tức "kho" giữ sẵn một số connection để dùng lại, vì mở connection mới rất tốn thời gian.

2. **JPA (Jakarta Persistence)** là một **bản đặc tả (specification)**: một tập interface và annotation, kèm tài liệu mô tả "một ORM chuẩn phải hành xử thế nào". Bản thân JPA **không có code chạy được**. Nó chỉ định nghĩa `@Entity`, `EntityManager`, ngôn ngữ truy vấn **JPQL** (giống SQL nhưng viết trên tên class và field thay vì tên bảng và cột)... Từ Jakarta EE 9, package đổi từ `javax.persistence` sang `jakarta.persistence`.

3. **Hibernate** là thư viện **hiện thực (implementation)** bản đặc tả đó, và là implementation phổ biến nhất. Nó làm toàn bộ việc thật: sinh SQL, theo dõi thay đổi, cache, tạo proxy cho lazy loading, gom batch. Ngoài phần chuẩn JPA, Hibernate còn có nhiều tính năng riêng như `@BatchSize`, `@Formula`, `@NaturalId`, ngôn ngữ HQL. Các implementation khác ít gặp hơn là EclipseLink và OpenJPA.

4. **Spring Data JPA** là lớp **trừu tượng hoá repository** nằm trên JPA. Bạn chỉ viết interface `OrderRepository extends JpaRepository<Order, Long>`, Spring tự tạo class hiện thực lúc runtime (dựa trên `SimpleJpaRepository`), kèm các tính năng như sinh query từ tên method (`findByStatus`), phân trang, auditing.

> 💡 **Hình dung đời thường**: JPA giống **bộ luật giao thông**: quy định đèn đỏ thì dừng, nhưng tự nó không chở ai đi đâu. Hibernate là **chiếc xe** chế tạo theo đúng luật đó, có động cơ thật. Spring Data JPA là **tài xế riêng**: bạn chỉ cần nói "đưa tôi tới chỗ X", tài xế tự lái chiếc xe. Khi xe hỏng (N+1, lazy loading lỗi), đổi tài xế cũng không giúp gì, bạn phải hiểu chiếc xe.

Bảng tóm tắt:

| Tầng | Vai trò | Ví dụ API |
|---|---|---|
| **JPA (Jakarta Persistence)** | Bản đặc tả, chỉ gồm interface và annotation. Từ Jakarta EE 9 package đổi từ `javax.persistence` sang `jakarta.persistence` | `EntityManager`, `@Entity`, `@OneToMany`, JPQL |
| **Hibernate** | Implementation phổ biến nhất của JPA, làm việc thật và có thêm nhiều tính năng riêng | `Session`, `@BatchSize`, `@Formula`, `@NaturalId`, HQL |
| **Spring Data JPA** | Lớp trừu tượng trên JPA, giúp bớt code lặp ở tầng repository | `JpaRepository`, `@Query`, `Specification` |

### 1.3. Các điểm phiên bản và đối tượng cần nhớ

- **Spring Boot 3 dùng Hibernate 6.x** và package `jakarta.*`. Khi nâng cấp từ Boot 2 lên Boot 3, bạn phải đổi toàn bộ import `javax.persistence` thành `jakarta.persistence`.
- **`Session` của Hibernate chính là implementation của `EntityManager`**. Khi cần dùng tính năng riêng của Hibernate, bạn lấy nó ra bằng `entityManager.unwrap(Session.class)`.
- **`EntityManagerFactory` (tên Hibernate là `SessionFactory`)** là object nặng: nó đọc toàn bộ mapping, dựng metadata, giữ L2 cache. Nó **thread-safe** và chỉ tạo **một lần** cho cả ứng dụng.
- **`EntityManager` (tên Hibernate là `Session`)** là object nhẹ, đại diện cho **một đơn vị công việc (unit of work)**, thường là một transaction. Nó **không thread-safe**: không được dùng chung một `EntityManager` cho nhiều thread.

> 💡 **Liên hệ .NET**: `EntityManager` tương đương `DbContext` của EF Core: cả hai đều là Unit of Work kèm Identity Map, và đều không thread-safe. `EntityManagerFactory` gần giống phần "model đã build + `DbContextOptions`" mà EF cache lại cho cả ứng dụng.

### 1.4. EntityManager trong Spring là proxy

Có một điều nghe có vẻ mâu thuẫn: `EntityManager` không thread-safe, vậy mà bạn lại inject nó vào một singleton bean (dùng chung cho mọi request):

```java
@Repository
public class OrderDao {

    @PersistenceContext // hoặc @Autowired / constructor injection trong Spring Boot
    private EntityManager em;

    public Order find(long id) {
        return em.find(Order.class, id);
    }
}
```

Vì sao không bị lỗi khi 100 request chạy song song? Vì thứ được inject **không phải EntityManager thật**, mà là một **shared EntityManager proxy** (proxy là object đứng thay, nhận lời gọi rồi chuyển tiếp cho object thật). Cơ chế từng bước:

1. Khi request A gọi `em.find(...)`, lời gọi đi vào proxy.
2. Proxy hỏi `TransactionSynchronizationManager`: "thread hiện tại đang có transaction nào, và EntityManager thật nào gắn với transaction đó?". Thông tin này được lưu trong `ThreadLocal`, tức một biến mà mỗi thread có bản riêng.
3. Proxy chuyển lời gọi sang EntityManager thật của thread A.
4. Request B chạy trên thread khác, nên nhận EntityManager thật khác. Hai request không bao giờ đụng nhau.

Nhờ vậy một singleton bean vẫn dùng EntityManager an toàn. Đây cũng là lý do transaction trong Spring **không tự lan sang thread khác** (xem file `04-spring-core/02-aop-proxy-transaction.md`).

**Khi phỏng vấn, trả lời gọn như sau:** *"JPA là bản đặc tả trong `jakarta.persistence`, chỉ gồm interface và annotation. Hibernate là implementation làm việc thật: sinh SQL, dirty checking, cache, proxy lazy. Spring Data JPA là lớp repository phía trên, sinh implementation cho interface lúc runtime. `EntityManagerFactory` nặng, thread-safe, tạo một lần; `EntityManager` nhẹ, không thread-safe, gắn với một transaction. EntityManager inject trong Spring là shared proxy, nó tìm EntityManager thật của transaction hiện tại qua ThreadLocal."*

---

## Phần 2: Entity lifecycle

### 2.1. Bài toán: cùng một object, lúc thì tự lưu, lúc thì không

Dev mới dùng JPA hay gặp hiện tượng "khó hiểu": cùng là gọi `order.setStatus(PAID)`, có lúc giá trị được lưu xuống DB dù không gọi `save()`, có lúc gọi xong chẳng có gì xảy ra. Lý do là một object entity trong JPA luôn ở **một trong bốn trạng thái**, và hành vi khi bạn sửa nó phụ thuộc hoàn toàn vào trạng thái đó.

Để hiểu bốn trạng thái, bạn cần một khái niệm trước: **persistence context** là "sổ theo dõi" mà EntityManager giữ, ghi lại những entity nào nó đang quản lý (chi tiết ở Phần 3). Một entity có nằm trong sổ này hay không chính là yếu tố quyết định trạng thái.

### 2.2. Bốn trạng thái

1. **Transient** (tạm thời): bạn vừa `new Order()`. Object chỉ tồn tại trong bộ nhớ Java, chưa có trong sổ theo dõi, chưa có trong DB. Sửa nó thoải mái, JPA không biết gì.

2. **Managed** (đang được quản lý): object nằm trong persistence context. Có hai cách để vào trạng thái này: gọi `persist()` cho object mới, hoặc load từ DB bằng `find()` hay query. Đây là trạng thái "thần kỳ": **mọi thay đổi trên object sẽ được tự động lưu** xuống DB khi flush.

3. **Detached** (đã tách ra): object từng được quản lý, có id, có row trong DB, nhưng persistence context đã đóng (transaction kết thúc), bị `clear()`, hoặc bạn gọi `detach()`. Sửa object lúc này **không được lưu**. Muốn lưu, phải `merge()`.

4. **Removed** (đã đánh dấu xoá): bạn gọi `remove()` trên một entity managed. Nó vẫn còn trong sổ nhưng bị đánh dấu xoá, và câu `DELETE` sẽ chạy khi flush.

```
             new Entity()
                 │
                 ▼
           ┌───────────┐
           │ TRANSIENT │  (chưa có trong persistence context, chưa có trong DB)
           └─────┬─────┘
                 │ persist()
                 ▼
           ┌───────────┐   remove()    ┌─────────┐
  find()──►│  MANAGED  │──────────────►│ REMOVED │──flush/commit──► DELETE
  query    │           │◄──────────────│         │
           └─────┬─────┘   persist()   └─────────┘
                 │ ▲
  detach()/clear()│ │ merge() (trả về bản managed MỚI)
  close()/hết tx  ▼ │
           ┌───────────┐
           │ DETACHED  │  (có id, có trong DB, nhưng không được track)
           └───────────┘
```

Cách đọc sơ đồ: mũi tên là các method chuyển trạng thái. Lưu ý hai chi tiết hay bị hỏi. Thứ nhất, từ REMOVED có thể quay lại MANAGED bằng `persist()` (huỷ việc xoá trước khi flush). Thứ hai, mũi tên `merge()` từ DETACHED lên MANAGED **không biến chính object detached thành managed**, mà trả về một object managed **khác** (Phần 4 giải thích kỹ).

> 💡 **Hình dung đời thường**: persistence context giống **danh sách nhân viên đang trong ca** của một cửa hàng. Nhân viên trong ca (managed) làm gì cũng được quản lý ca ghi nhận và báo cáo cuối ngày. Ứng viên mới chưa ký hợp đồng (transient) thì không ai ghi nhận. Nhân viên đã hết ca về nhà (detached) vẫn là nhân viên, có mã số, nhưng làm gì ở nhà thì không vào báo cáo. Muốn được ghi nhận lại, phải check-in vào ca mới (merge).

Bảng tóm tắt:

| Trạng thái | Có trong persistence context? | Có id / row trong DB? | Sửa field có được tự lưu? |
|---|---|---|---|
| Transient | Không | Thường là chưa | Không |
| Managed | Có | Có (hoặc sẽ có khi flush) | **Có**, nhờ dirty checking |
| Detached | Không | Có | Không, phải gọi `merge()` |
| Removed | Có, nhưng bị đánh dấu xoá | Có, sẽ bị DELETE khi flush | Không áp dụng |

### 2.3. Ví dụ chạy qua cả bốn trạng thái

```java
@Service
public class LifecycleDemo {

    @PersistenceContext
    private EntityManager em;

    @Transactional
    public void demo() {
        Product p = new Product("Laptop", new BigDecimal("1500")); // TRANSIENT
        em.persist(p);                 // MANAGED — chưa chắc đã INSERT ngay (tuỳ ID strategy)

        p.setPrice(new BigDecimal("1400")); // không cần gọi save/update: dirty checking lo

        em.detach(p);                  // DETACHED
        p.setName("Gaming Laptop");    // thay đổi này sẽ KHÔNG được lưu

        Product managed = em.merge(p); // copy state của p vào bản managed; p vẫn detached!
        managed.setName("Pro Laptop"); // được lưu

        em.remove(managed);            // REMOVED — DELETE khi flush
    } // commit → flush → SQL thực thi
}
```

Đi từng dòng:
1. `new Product(...)`: object transient, Hibernate chưa biết đến nó.
2. `em.persist(p)`: `p` thành managed. Câu INSERT **chưa chắc chạy ngay**: với ID strategy `SEQUENCE`, Hibernate chỉ lấy id rồi để INSERT đến lúc flush; với `IDENTITY` thì INSERT chạy ngay vì cần DB sinh id (xem Phần 9).
3. `p.setPrice(...)`: chỉ sửa field Java. Không cần gọi gì thêm vì `p` đang managed.
4. `em.detach(p)`: gỡ `p` khỏi sổ theo dõi. Theo đặc tả JPA, những thay đổi chưa được flush trên `p` sẽ không được đồng bộ xuống DB nữa.
5. `p.setName("Gaming Laptop")`: sửa trên object detached, Hibernate không ghi nhận.
6. `em.merge(p)`: Hibernate tìm (hoặc load từ DB) bản managed có cùng id, **copy toàn bộ state của `p` sang bản đó**, rồi trả về bản managed. Biến `p` vẫn detached.
7. `managed.setName("Pro Laptop")`: sửa trên bản managed nên được ghi nhận.
8. `em.remove(managed)`: đánh dấu xoá; DELETE chạy khi commit.

> ⚠️ `em.remove()` chỉ nhận entity **managed**. Truyền vào entity detached sẽ bị `IllegalArgumentException`. Spring Data `delete(entity)` tránh lỗi này bằng cách kiểm tra và `merge` trước nếu entity chưa được quản lý.

### 2.4. Lifecycle callbacks

JPA cho phép bạn "móc" code vào các thời điểm trong vòng đời entity bằng các annotation: `@PrePersist`, `@PostPersist`, `@PreUpdate`, `@PostUpdate`, `@PreRemove`, `@PostRemove`, `@PostLoad`. Tên đã nói lên thời điểm: `@PrePersist` chạy ngay trước khi entity được persist, `@PostLoad` chạy ngay sau khi entity được load từ DB...

Bạn có thể đặt các method này trực tiếp trong entity, hoặc tách ra một class riêng rồi gắn bằng `@EntityListeners`. **Spring Data Auditing** (tự điền `createdDate`, `lastModifiedBy`...) dùng chính cơ chế này qua class `AuditingEntityListener`.

```java
@Entity
public class Order {
    @Id @GeneratedValue(strategy = GenerationType.SEQUENCE)
    private Long id;
    private Instant createdAt;

    @PrePersist
    void onCreate() {           // gọi trước khi INSERT được lên lịch
        createdAt = Instant.now();
    }
}
```

Khi bạn `persist` một `Order` mới, Hibernate gọi `onCreate()` trước, nên câu INSERT sinh ra đã có sẵn giá trị `created_at`.

> ⚠️ Callback chỉ chạy khi thao tác đi qua persistence context. Bulk update bằng JPQL (`update Order o set ...`) hay native SQL **không** kích hoạt `@PreUpdate` (Phần 9.5).

**Khi phỏng vấn, trả lời gọn như sau:** *"Entity có bốn trạng thái: transient là object mới chưa được quản lý; managed là đang nằm trong persistence context, mọi thay đổi tự được lưu khi flush; detached là từng được quản lý nhưng context đã đóng, sửa không được lưu trừ khi merge; removed là đã gọi remove, sẽ DELETE khi flush. Điểm hay nhầm là `merge()` không biến object truyền vào thành managed, mà trả về một bản managed khác."*

---

## Phần 3: Persistence Context, first-level cache, dirty checking, flush

### 3.1. Bài toán: Hibernate làm sao biết bạn đã sửa gì?

Xem đoạn code quen thuộc:

```java
@Transactional
public void markPaid(Long orderId) {
    Order o = orderRepository.findById(orderId).orElseThrow();
    o.setStatus(OrderStatus.PAID);
    // Không gọi save() — vậy mà sau khi method kết thúc, DB vẫn có status = PAID
}
```

`setStatus` chỉ là một setter Java bình thường, không gọi DB. Vậy ai sinh ra câu `UPDATE`? Câu trả lời nằm ở **persistence context**, khái niệm trung tâm của JPA. Hiểu nó là hiểu được first-level cache, dirty checking, flush, lazy loading và phần lớn các lỗi production.

### 3.2. Persistence context là gì

Về bản chất, persistence context là một **Map<EntityKey, Object>** gắn với một `EntityManager`. Key là cặp (tên class entity, id), value là object entity. Người ta gọi kiểu cấu trúc này là **identity map**. Từ cái map đơn giản này, ta có bốn tính năng:

1. **Identity guarantee** (đảm bảo định danh): trong cùng một persistence context, một row DB chỉ ứng với **đúng một** object Java. Gọi `em.find(User.class, 1L)` hai lần sẽ nhận lại cùng một object, nên `em.find(User.class, 1L) == em.find(User.class, 1L)` trả về `true`.

2. **First-level cache**: vì đã có object trong map, lần `find()` thứ hai cùng id **không bắn SQL**. Cache này luôn bật, không tắt được.
   > ⚠️ Chỉ `find()` (tra theo id) mới dùng được cache này. Một câu query JPQL **luôn chạy SQL** xuống DB. Tuy nhiên, với mỗi row trả về, nếu entity đó đã có trong map thì Hibernate dùng lại object cũ (và không ghi đè những gì bạn đang sửa dở trong bộ nhớ).

3. **Change tracking** (theo dõi thay đổi): khi load entity, Hibernate lưu thêm một **snapshot**, tức bản sao giá trị các field tại thời điểm load. Snapshot dùng để so sánh khi flush.

4. **Write-behind** (ghi trễ): Hibernate không chạy SQL ngay mỗi lần bạn thay đổi gì đó. Nó gom các thay đổi lại và chỉ sinh SQL tại thời điểm **flush**.

Trong Spring, phạm vi mặc định là **transaction-scoped**: persistence context được tạo khi transaction bắt đầu và đóng khi transaction commit hoặc rollback. Ngoại lệ là khi Open Session In View đang bật (Phần 6.4). Còn một loại nữa là **extended persistence context**, sống qua nhiều transaction, nhưng chủ yếu gặp trong Jakarta EE với stateful EJB, rất hiếm dùng trong Spring.

> 💡 **Liên hệ .NET**: đây chính là `ChangeTracker` của EF Core. EF cũng giữ identity map và snapshot giá trị gốc, rồi so sánh trong `DetectChanges()`. Khác biệt lớn nhất nằm ở bước tiếp theo: EF chỉ ghi khi bạn gọi `SaveChanges()`, còn JPA **tự flush khi commit transaction**.

### 3.3. Dirty checking: từng bước

Quay lại ví dụ `markPaid`. Đây là những gì xảy ra:

1. Transaction bắt đầu, persistence context rỗng được tạo.
2. `findById(orderId)` chạy `SELECT`. Hibernate tạo object `Order`, đặt vào map, **đồng thời lưu snapshot** `{status=NEW, total=..., ...}`.
3. `o.setStatus(PAID)` chỉ đổi field trong object. Snapshot vẫn giữ `NEW`.
4. Method kết thúc, Spring chuẩn bị commit. Trước khi commit, Hibernate **flush**.
5. Khi flush, Hibernate duyệt **tất cả** entity managed, so sánh từng field với snapshot. Nó thấy `status` khác (`PAID` so với `NEW`), nên entity này "bẩn" (dirty).
6. Hibernate sinh `UPDATE orders set ... where id=?` cho entity bẩn đó, rồi commit.

```java
@Transactional
public void rename(Long id, String newName) {
    User u = userRepository.findById(id).orElseThrow();
    u.setName(newName);
    // KHÔNG cần userRepository.save(u) — commit sẽ flush và UPDATE
}
```

Quá trình so sánh ở bước 5 gọi là **dirty checking** (kiểm tra "bẩn").

> 💡 **Hình dung đời thường**: giống như bạn chụp ảnh căn phòng lúc nhận phòng khách sạn. Lúc trả phòng, nhân viên cầm ảnh đi so từng món đồ. Món nào khác ảnh thì ghi vào hoá đơn. Bạn không cần báo "tôi đã dời cái ghế", họ tự phát hiện. Cái giá là nhân viên phải so **toàn bộ** phòng, kể cả những món bạn không động vào.

**Hệ quả production cần biết:**

- **Load nhiều entity thì flush chậm và tốn bộ nhớ.** Nếu bạn load 10.000 entity trong một transaction, mỗi lần flush Hibernate phải so 10.000 snapshot. Bộ nhớ cũng gần như gấp đôi, vì vừa giữ entity vừa giữ snapshot.

- **Use case chỉ đọc nên dùng `@Transactional(readOnly = true)`.** Với Spring + Hibernate, `readOnly` đặt Session sang `FlushMode.MANUAL` (không tự flush) và Hibernate có thể load entity ở chế độ read-only, bỏ việc lưu snapshot. Kết quả là giảm bộ nhớ và bỏ hẳn dirty checking.

- **Mặc định câu UPDATE cập nhật tất cả cột**, kể cả cột không đổi. Lý do là Hibernate có thể dùng lại một câu SQL đã chuẩn bị sẵn cho mọi lần update entity đó. Annotation `@DynamicUpdate` (của Hibernate) đổi sang chỉ update cột thay đổi. Nó hữu ích với bảng rất rộng, nhưng mất khả năng dùng lại câu lệnh đã cache.

- Hibernate còn hỗ trợ **bytecode enhancement**: sửa bytecode của entity để entity tự ghi nhận field nào bị đổi, không cần so snapshot. Cách này ít dùng trong thực tế.

### 3.4. Flush: đẩy SQL xuống, nhưng chưa commit

**Flush** là đồng bộ trạng thái trong persistence context xuống DB, tức là thực thi các câu SQL INSERT, UPDATE, DELETE đang chờ. Flush **không phải commit**: sau khi flush, transaction vẫn còn mở, và nếu có lỗi thì vẫn rollback được hết. Các transaction khác (ở mức isolation thông thường) cũng chưa nhìn thấy dữ liệu đã flush.

Với chế độ mặc định `FlushModeType.AUTO`, flush xảy ra trong bốn trường hợp:

1. **Trước khi commit transaction.** Đây là trường hợp phổ biến nhất.
2. **Trước khi chạy một câu JPQL/HQL có thể bị ảnh hưởng** bởi thay đổi chưa flush. Ví dụ bạn vừa `persist` một `Order` mới rồi chạy `select count(o) from Order o`. Nếu không flush trước, kết quả đếm sẽ thiếu đơn vừa tạo. Hibernate kiểm tra câu query đụng tới bảng nào (gọi là "query space"), và chỉ flush nếu có thay đổi trên các bảng đó.
3. **Trước native query.** Khi dùng qua JPA, Hibernate thường flush trước native query vì nó không phân tích được câu SQL tự viết đụng bảng nào. Hành vi chi tiết phụ thuộc phiên bản, đừng dựa dẫm vào nó.
4. **Khi bạn gọi `em.flush()` thủ công.**

Bảng các flush mode:

| Flush mode | Ý nghĩa |
|---|---|
| `FlushModeType.AUTO` (JPA, mặc định) | Flush trước commit và trước các query có liên quan tới bảng đã sửa |
| `FlushModeType.COMMIT` (JPA) | Chỉ flush khi commit, nên query giữa chừng có thể đọc dữ liệu cũ |
| `FlushMode.MANUAL` (Hibernate) | Chỉ flush khi gọi `flush()`; Spring dùng chế độ này cho `readOnly = true` |
| `FlushMode.ALWAYS` (Hibernate) | Flush trước mọi query, kể cả query không liên quan |

#### Thứ tự SQL khi flush: một cái bẫy kinh điển

Khi flush, Hibernate **không chạy SQL theo thứ tự bạn gọi method**. Nó xếp các thao tác vào hàng đợi `ActionQueue` theo thứ tự cố định:

```
INSERT  →  UPDATE  →  xoá phần tử collection  →  thêm phần tử collection  →  DELETE
```

Hãy xem lỗi này:

```java
@Transactional
public void replaceCoupon(String code) {
    Coupon old = couponRepository.findByCode(code).orElseThrow();
    couponRepository.delete(old);                 // gọi trước
    couponRepository.save(new Coupon(code, ...)); // gọi sau, cùng code (cột unique)
}
```

Bạn nghĩ SQL sẽ là DELETE rồi INSERT. Thực tế, khi flush, Hibernate chạy **INSERT trước**, lúc đó row cũ vẫn còn nên DB báo vi phạm unique constraint. Cách xử lý: gọi `em.flush()` (hoặc `couponRepository.flush()`) ngay sau khi xoá để ép DELETE chạy trước; hoặc tốt hơn, cập nhật row cũ thay vì xoá rồi thêm.

### 3.5. `clear()` và xử lý batch lớn

Persistence context giữ mọi entity đến khi transaction kết thúc. Nếu bạn import 1 triệu bản ghi trong một transaction, map này phình to tới 1 triệu entity (và 1 triệu snapshot), và chương trình sẽ chết vì hết bộ nhớ (OOM). Cách xử lý là định kỳ flush rồi clear:

```java
@Transactional
public void importUsers(List<UserDto> dtos) {
    int batchSize = 50;
    for (int i = 0; i < dtos.size(); i++) {
        em.persist(toEntity(dtos.get(i)));
        if (i > 0 && i % batchSize == 0) {
            em.flush();  // đẩy SQL xuống DB (JDBC batch)
            em.clear();  // giải phóng persistence context → tránh OOM và dirty checking chậm
        }
    }
}
```

`flush()` đẩy 50 câu INSERT xuống DB, `clear()` xoá sạch map. Bộ nhớ luôn chỉ giữ tối đa khoảng 50 entity.

> ⚠️ Sau `clear()`, mọi entity trước đó trở thành **detached**. Nếu tiếp tục sửa chúng, thay đổi sẽ không được lưu. Nếu một entity mới tham chiếu tới entity đã bị clear, hãy dùng `getReference()` hoặc load lại.

**Khi phỏng vấn, trả lời gọn như sau:** *"Persistence context là identity map gắn với EntityManager, sống theo transaction trong Spring. Nó cho ta first-level cache, đảm bảo mỗi row chỉ có một object, và lưu snapshot để dirty checking. Khi flush, Hibernate so từng entity managed với snapshot và sinh UPDATE cho cái bị đổi, nên không cần gọi `save()`. Flush chỉ đẩy SQL xuống, chưa commit; mặc định nó xảy ra trước commit và trước query liên quan. Thứ tự SQL khi flush là INSERT, UPDATE rồi mới DELETE, nên xoá rồi thêm cùng unique key sẽ lỗi nếu không flush thủ công."*

---

## Phần 4: persist vs merge, save() của Spring Data

### 4.1. Bài toán: nhận dữ liệu từ request rồi lưu thế nào?

Trong một REST API, object `User` thường được tạo ra từ JSON của request, không phải load từ DB. Nó có id (vì client gửi lên), nhưng không nằm trong persistence context nào cả, tức là **detached**. Làm sao lưu nó? JPA có hai method với hành vi rất khác nhau: `persist()` và `merge()`.

### 4.2. persist vs merge

**`persist(entity)`** dành cho entity **mới** (transient). Nó lấy **chính object bạn truyền vào** và đặt vào persistence context. Từ giờ object đó là managed. Method trả về `void`. Câu INSERT sẽ chạy khi flush (hoặc chạy ngay nếu ID strategy là `IDENTITY`). Nếu bạn truyền vào một entity detached, Hibernate báo lỗi `EntityExistsException` hoặc `PersistentObjectException: detached entity passed to persist`.

**`merge(entity)`** dành cho entity **detached** (cũng nhận được entity transient). Cơ chế từng bước:

1. Hibernate lấy id của object bạn truyền vào.
2. Nó tìm trong persistence context xem đã có bản managed cùng id chưa. Nếu chưa, nó chạy `SELECT` để load bản hiện tại từ DB. Nếu DB cũng không có, nó tạo một instance mới (sẽ INSERT).
3. Nó **copy toàn bộ state** của object bạn truyền vào sang bản managed đó.
4. Nó **trả về bản managed**. Object bạn truyền vào **vẫn detached**, không thay đổi gì.
5. Khi flush, dirty checking sinh UPDATE (hoặc INSERT) cho bản managed.

Lỗi kinh điển xuất phát từ bước 4:

```java
User detached = ...;            // ví dụ nhận từ request
User managed = em.merge(detached);
detached.setEmail("x@y.com");   // SAI: thay đổi không được lưu — phải sửa trên `managed`
```

Sau `merge`, bạn phải làm việc với biến `managed`. Sửa `detached` là sửa một object không ai theo dõi.

> 💡 **Hình dung đời thường**: `persist` giống **nhận một nhân viên mới vào làm**: chính người đó vào công ty. `merge` giống **nộp bản photo hồ sơ**: phòng nhân sự lấy hồ sơ gốc trong tủ ra, chép thông tin từ bản photo vào hồ sơ gốc, rồi cất hồ sơ gốc. Bạn viết thêm vào bản photo sau đó thì hồ sơ gốc không đổi.

Bảng tóm tắt:

| | `persist(entity)` | `merge(entity)` |
|---|---|---|
| Đầu vào | Entity mới (transient) | Entity detached hoặc transient |
| Kết quả | Trả `void`; chính object truyền vào trở thành managed | **Trả về một object managed khác**; object truyền vào giữ nguyên trạng thái |
| SQL | INSERT khi flush (hoặc ngay lập tức nếu dùng IDENTITY) | Có thể SELECT trước để load bản hiện tại, copy state, rồi UPDATE hoặc INSERT |
| Truyền vào entity detached | Lỗi `EntityExistsException` hoặc `PersistentObjectException` ("detached entity passed to persist") | Hoạt động bình thường |

### 4.3. `SimpleJpaRepository.save()` chọn persist hay merge?

Spring Data không có method `persist` hay `merge`, chỉ có `save()`. Bên dưới, nó tự chọn:

```java
// Rút gọn từ source Spring Data JPA
@Transactional
public <S extends T> S save(S entity) {
    if (entityInformation.isNew(entity)) {
        em.persist(entity);
        return entity;
    } else {
        return em.merge(entity);
    }
}
```

Mọi thứ phụ thuộc vào `isNew()`. Quy tắc mặc định:

1. Nếu entity implement interface `Persistable<ID>`, Spring dùng method `isNew()` do bạn viết.
2. Nếu không, và entity có field `@Version` kiểu wrapper (`Long`, `Integer`), entity được coi là mới khi version là `null`.
3. Nếu không có version, entity được coi là mới khi id là `null` (hoặc bằng 0 nếu id kiểu primitive).

Hai hệ quả đáng nhớ:
- Vì `save()` có thể trả về một object khác (khi đi nhánh `merge`), hãy luôn dùng giá trị trả về: `order = orderRepository.save(order);`.
- Với entity đang managed, gọi `save()` là **thừa**. Nó không gây hại, nhưng cho thấy người viết chưa hiểu dirty checking. Interviewer hay hỏi: *"Sao không gọi save mà vẫn update?"*

### 4.4. Bẫy production: ID tự gán làm số query tăng gấp đôi

Giả sử bạn dùng id tự gán: UUID sinh ở Java, hoặc mã nghiệp vụ như mã hoá đơn `INV-2024-0001`. Khi tạo entity mới, id **đã có giá trị** ngay từ đầu. Theo quy tắc 3 ở trên, Spring Data nghĩ đây là entity cũ, nên gọi `merge()`. Và `merge()` chạy thêm một câu `SELECT` để tìm bản hiện tại trong DB trước khi INSERT.

Với một lần lưu thì không đáng kể. Nhưng khi import một triệu hoá đơn, bạn có một triệu câu SELECT thừa, tức số query gấp đôi.

Có hai cách sửa:
- Thêm field `@Version Long version`. Khi entity mới, version là `null`, nên Spring Data nhận ra là entity mới (quy tắc 2).
- Implement `Persistable` để tự quyết định thế nào là "mới":

```java
@Entity
public class Invoice implements Persistable<String> {
    @Id
    private String code;          // mã nghiệp vụ, tự gán

    @Transient
    private boolean isNew = true; // không lưu xuống DB, chỉ dùng trong bộ nhớ

    @Override public String getId() { return code; }
    @Override public boolean isNew() { return isNew; }

    @PostLoad @PostPersist
    void markNotNew() { this.isNew = false; } // sau khi load/persist thì không còn mới
}
```

Object vừa `new Invoice(...)` có `isNew = true`, nên `save()` gọi `persist()`, không có SELECT thừa. Object load từ DB thì `@PostLoad` đặt cờ về `false`, nên `save()` sẽ đi nhánh `merge()` như bình thường.

### 4.5. `findById` vs `getReferenceById`

Hai method này đều nhận id, nhưng hành vi khác nhau:

- **`findById(id)`** gọi `em.find()`. Nó lấy entity từ first-level cache nếu có, nếu không thì chạy `SELECT` ngay. Kết quả trả về là `Optional`, rỗng nếu không tìm thấy.
- **`getReferenceById(id)`** gọi `em.getReference()`. Nó **không query gì cả**, chỉ trả về một **proxy**: một object giả, chỉ biết id, các field khác chưa được load. Trước đây method này tên là `getOne()` rồi `getById()`, cả hai đều đã deprecated.

`getReferenceById` hữu ích khi bạn chỉ cần object để **gán làm khoá ngoại**:

```java
@Transactional
public void addComment(Long postId, String text) {
    Post postRef = postRepository.getReferenceById(postId); // không SELECT post
    commentRepository.save(new Comment(text, postRef));      // chỉ INSERT comment với post_id
}
```

Ở đây ta không cần biết tiêu đề hay nội dung bài viết, chỉ cần `post_id`. Dùng `findById` sẽ tốn một câu SELECT vô ích.

> ⚠️ Nếu id không tồn tại, `getReferenceById` không báo lỗi ngay. Lỗi `EntityNotFoundException` chỉ xuất hiện khi bạn truy cập một field (ngoài id) của proxy, hoặc khi flush thì DB báo vi phạm khoá ngoại. Truy cập proxy sau khi persistence context đóng thì gặp `LazyInitializationException`.

**Khi phỏng vấn, trả lời gọn như sau:** *"`persist` biến chính object transient thành managed và trả về void. `merge` copy state của object detached vào một bản managed, có thể phải SELECT trước để load, và trả về bản managed đó; object truyền vào vẫn detached. `save()` của Spring Data gọi `persist` nếu `isNew()` đúng, tức id hoặc version là null, ngược lại gọi `merge`. Vì vậy với ID tự gán, mỗi lần save entity mới tốn thêm một SELECT; cách sửa là implement `Persistable` hoặc thêm `@Version`."*

---

## Phần 5: Mapping quan hệ

### 5.1. Bài toán: hai object trỏ nhau, nhưng DB chỉ có một cột khoá ngoại

Trong Java, quan hệ giữa `Post` và `Comment` có thể biểu diễn ở **hai phía**: `post.getComments()` là danh sách comment, và `comment.getPost()` là bài viết. Nhưng trong DB chỉ có **một** cột: `comment.post_id`.

Vậy nếu hai phía trong Java mâu thuẫn nhau (ví dụ comment nằm trong `post.comments` nhưng `comment.post` lại là `null`), Hibernate phải ghi gì vào cột `post_id`? JPA giải quyết bằng quy ước **owning side**.

### 5.2. Owning side và mappedBy

Trong quan hệ hai chiều, **chỉ một phía được quyền quyết định giá trị khoá ngoại**. Phía đó gọi là **owning side** (phía sở hữu). Khi sinh SQL cho quan hệ, Hibernate **chỉ nhìn owning side**. Phía còn lại gọi là **inverse side** (phía nghịch đảo), được đánh dấu bằng `mappedBy`, và thay đổi chỉ ở phía này **bị bỏ qua**.

Quy tắc xác định:
- `@ManyToOne` luôn là owning side, vì bảng của nó giữ cột khoá ngoại.
- Phía có `mappedBy = "tênField"` là inverse side. Giá trị `mappedBy` là tên field ở phía owning (không phải tên cột).
- Với `@OneToOne` và `@ManyToMany`, phía có `@JoinColumn` hoặc `@JoinTable` là owning side.

```java
@Entity
public class Post {
    @Id @GeneratedValue(strategy = GenerationType.SEQUENCE)
    private Long id;

    private String title;

    // Inverse side: "post" là tên field ở Comment
    @OneToMany(mappedBy = "post", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<Comment> comments = new ArrayList<>();

    // Helper method giữ hai phía đồng bộ — BẮT BUỘC với quan hệ hai chiều
    public void addComment(Comment c) {
        comments.add(c);
        c.setPost(this);
    }

    public void removeComment(Comment c) {
        comments.remove(c);
        c.setPost(null);
    }
}

@Entity
public class Comment {
    @Id @GeneratedValue(strategy = GenerationType.SEQUENCE)
    private Long id;

    private String text;

    // Owning side: giữ cột post_id
    @ManyToOne(fetch = FetchType.LAZY) // ghi đè EAGER mặc định
    @JoinColumn(name = "post_id", nullable = false)
    private Post post;

    // getters/setters
    public void setPost(Post post) { this.post = post; }
}
```

Điều gì xảy ra nếu bạn chỉ làm một nửa?

```java
post.getComments().add(c);   // chỉ sửa inverse side
// quên c.setPost(post);
```

Nhờ `cascade = ALL`, comment vẫn được INSERT. Nhưng Hibernate nhìn owning side là `c.post`, thấy `null`, nên ghi `post_id = NULL`. Nếu cột có `nullable = false` như trên, bạn nhận lỗi constraint; nếu không, bạn có một comment "mồ côi" mà không hề có cảnh báo.

Vì vậy với quan hệ hai chiều, **luôn viết helper method** như `addComment`/`removeComment` để đồng bộ cả hai phía cùng lúc, và chỉ thay đổi quan hệ thông qua chúng.

> 💡 **Hình dung đời thường**: giống sổ hộ khẩu. Một người có thể nói "tôi là con của ông A", và ông A cũng có thể nói "tôi có con là B". Nhưng giấy tờ có giá trị pháp lý chỉ là **một cuốn sổ** do công an quản lý. Owning side chính là cuốn sổ đó; inverse side chỉ là lời nói, đúng hay sai cũng không đổi được sổ.

### 5.3. `@OneToMany` một chiều: bẫy hiệu năng

Nhiều người nghĩ: "tôi chỉ cần đi từ Post sang Comment, nên chỉ khai báo một chiều cho gọn":

```java
@OneToMany
private List<Comment> comments; // không mappedBy, không @JoinColumn
```

Kết quả bất ngờ: Hibernate tạo ra **một bảng trung gian** `post_comments` (giống quan hệ many-to-many), vì không có thông tin nào nói rằng cột khoá ngoại nằm ở bảng `comment`. Mỗi thao tác thêm comment giờ phải ghi vào hai bảng.

Nếu thêm `@JoinColumn(name = "post_id")` thì hết bảng trung gian, nhưng Hibernate có thể INSERT comment trước (chưa có `post_id`) rồi chạy thêm một câu UPDATE để gán `post_id`. Số câu SQL vẫn nhiều hơn cần thiết.

Khuyến nghị: dùng `@ManyToOne` một chiều từ phía `Comment` (cách hiệu quả nhất), hoặc dùng quan hệ hai chiều với `mappedBy` như ví dụ 5.2.

### 5.4. `@ManyToMany`

Ví dụ sinh viên đăng ký môn học: một sinh viên học nhiều môn, một môn có nhiều sinh viên. DB cần một bảng nối `student_course`.

```java
@Entity
public class Student {
    @Id @GeneratedValue private Long id;

    @ManyToMany
    @JoinTable(name = "student_course",
        joinColumns = @JoinColumn(name = "student_id"),
        inverseJoinColumns = @JoinColumn(name = "course_id"))
    private Set<Course> courses = new HashSet<>(); // dùng Set, không dùng List
}

@Entity
public class Course {
    @Id @GeneratedValue private Long id;

    @ManyToMany(mappedBy = "courses")
    private Set<Student> students = new HashSet<>();
}
```

`Student` có `@JoinTable` nên là owning side. `joinColumns` là cột trỏ về chính owner (`student_id`), `inverseJoinColumns` là cột trỏ về phía bên kia (`course_id`).

Ba lưu ý ở mức senior:

1. **Dùng `Set`, không dùng `List`.** Trong Hibernate, một `List` không có cột thứ tự được gọi là **bag** (túi: cho phép trùng, không có thứ tự). Với bag, khi bạn xoá một môn khỏi danh sách, Hibernate không biết chính xác row nào trong bảng nối cần xoá, nên nó **xoá toàn bộ** row của sinh viên đó trong `student_course` rồi INSERT lại phần còn lại. Sinh viên có 10 môn, bỏ 1 môn sẽ sinh ra 1 DELETE và 9 INSERT. Với `Set`, Hibernate chỉ DELETE đúng một row.

2. **Không đặt `CascadeType.REMOVE` hay `ALL` trên `@ManyToMany`.** Nếu có, xoá một sinh viên sẽ xoá luôn các môn học mà sinh viên đó đăng ký, kể cả khi sinh viên khác vẫn đang học.

3. **Bảng nối cần thêm cột** (ngày đăng ký, điểm số...) thì `@ManyToMany` không biểu diễn được nữa. Hãy tách thành một entity riêng, ví dụ `Enrollment`, với hai `@ManyToOne` trỏ về `Student` và `Course`.

### 5.5. `@OneToOne`

`@OneToOne` mặc định là EAGER. Phần khó là phía inverse (phía có `mappedBy`) **không thể lazy một cách đáng tin cậy**. Lý do: với một field lazy, Hibernate phải gán vào đó *hoặc* `null` *hoặc* một proxy. Muốn biết nên gán cái nào, nó phải biết có row liên quan hay không, mà muốn biết thì phải query. Thế là "lazy" mà vẫn query.

Giải pháp chuẩn: dùng `@MapsId` để bảng con dùng chung khoá chính với bảng cha, và chỉ map một chiều từ phía con:

```java
@Entity
public class UserProfile {
    @Id
    private Long id;               // cùng giá trị với user.id

    @OneToOne(fetch = FetchType.LAZY)
    @MapsId                        // PK đồng thời là FK tới user
    private User user;
}
```

Vì `UserProfile.id` chính bằng `User.id`, khi cần profile của user có id 5, bạn chỉ việc `em.find(UserProfile.class, 5L)`. Không cần field `profile` trong `User`, nên không còn phía inverse gây rắc rối.

### 5.6. Cascade và orphanRemoval

**Cascade** nghĩa là "lan truyền thao tác": khi bạn thực hiện một thao tác trên entity cha, JPA tự thực hiện thao tác tương ứng trên entity con. Ví dụ với `cascade = PERSIST` trên `Post.comments`, gọi `em.persist(post)` sẽ tự persist tất cả comment trong danh sách.

| CascadeType | Lan truyền thao tác |
|---|---|
| `PERSIST` | `persist(parent)` thì các child cũng được persist |
| `MERGE` | `merge(parent)` thì các child cũng được merge |
| `REMOVE` | `remove(parent)` thì các child cũng bị remove |
| `REFRESH`, `DETACH` | Tương tự cho `refresh()` và `detach()` |
| `ALL` | Gồm tất cả các loại ở trên |

**`orphanRemoval = true`** là một khái niệm riêng: khi một child bị **gỡ khỏi** collection của parent (hoặc bị gán `null` với `@OneToOne`), child đó trở thành "mồ côi" (orphan) và bị DELETE, dù parent vẫn còn sống.

Sự khác biệt:
- `CascadeType.REMOVE`: chỉ xoá child **khi xoá parent**.
- `orphanRemoval = true`: xoá child **khi child rời khỏi parent**. Nó bao hàm luôn trường hợp xoá parent, nên có thể coi là mạnh hơn REMOVE.

```java
Post post = postRepository.findById(1L).orElseThrow();
Comment c = post.getComments().get(0);
post.removeComment(c);   // với orphanRemoval = true → commit sẽ DELETE comment c
                         // chỉ có cascade REMOVE → comment c vẫn còn (post_id = null)
```

Các lưu ý quan trọng:

- **Cascade chỉ nên đi từ cha xuống con**, tức đặt trên `@OneToMany` của aggregate root (entity gốc quản lý vòng đời của các entity con). Đặt cascade trên `@ManyToOne` (từ con lên cha) gần như luôn sai: với `CascadeType.ALL` trên `Comment.post`, xoá một comment sẽ xoá luôn bài viết.

- **Không thay collection bằng instance mới khi có `orphanRemoval`.** Gọi `post.setComments(new ArrayList<>())` sẽ bị lỗi `HibernateException: A collection with cascade="all-delete-orphan" was no longer referenced by the owning entity instance`. Lý do: Hibernate đang theo dõi object collection cũ (một `PersistentBag`), và khi bạn thay bằng object mới, nó mất dấu những phần tử cũ. Cách đúng là `post.getComments().clear()` rồi `addAll(...)`.

- **Xoá hàng loạt bằng cascade rất chậm.** Cascade REMOVE phải load từng child lên rồi DELETE từng câu một. Với dữ liệu lớn, hãy dùng bulk delete bằng JPQL, hoặc để DB tự xoá bằng `ON DELETE CASCADE` trên khoá ngoại (Hibernate hỗ trợ khai báo bằng `@OnDelete(action = OnDeleteAction.CASCADE)`).

**Khi phỏng vấn, trả lời gọn như sau:** *"Trong quan hệ hai chiều, chỉ owning side quyết định khoá ngoại; `@ManyToOne` luôn là owning side, phía có `mappedBy` là inverse và bị Hibernate bỏ qua khi ghi. Nên phải dùng helper method đồng bộ cả hai phía, nếu không FK sẽ null. Với `@ManyToMany` tôi dùng `Set` để tránh xoá rồi chèn lại cả bảng nối, không đặt cascade remove, và tách entity riêng khi bảng nối có thêm cột. Cascade chỉ đi từ cha xuống con; `orphanRemoval` xoá child khi nó bị gỡ khỏi collection, còn `CascadeType.REMOVE` chỉ xoá child khi xoá cha."*

---

## Phần 6: FetchType, LazyInitializationException, Open Session In View

### 6.1. Bài toán: load một đơn hàng, có nên load luôn khách hàng và 500 dòng hàng?

Khi bạn load một `Order`, Hibernate phải quyết định: có load luôn `Customer` liên quan không? Có load luôn danh sách `OrderItem` không? Load hết thì có thể kéo theo cả nửa database. Không load thì lúc cần lại phải query thêm.

JPA cho bạn chọn bằng **FetchType**:
- **EAGER** (háo hức): load entity liên quan ngay cùng lúc với entity chính.
- **LAZY** (lười): chưa load, chỉ load khi code thực sự truy cập tới.

### 6.2. Mặc định của từng loại quan hệ (phải thuộc lòng)

| Annotation | FetchType mặc định (theo JPA spec) |
|---|---|
| `@ManyToOne` | **EAGER** |
| `@OneToOne` | **EAGER** |
| `@OneToMany` | LAZY |
| `@ManyToMany` | LAZY |
| `@ElementCollection` | LAZY |
| `@Basic` (field thường) | EAGER |

Mẹo nhớ: quan hệ kết thúc bằng **"One"** (trỏ tới một object) mặc định EAGER; quan hệ kết thúc bằng **"Many"** (trỏ tới một collection) mặc định LAZY.

**Best practice: đặt mọi quan hệ là LAZY**, rồi chủ động fetch theo từng use case bằng JOIN FETCH hoặc EntityGraph (Phần 7). Lý do: EAGER là quyết định ở mức **mapping**, tức áp dụng toàn cục cho mọi nơi load entity đó, và **không thể "tắt" khi query**. Tệ hơn, khi bạn viết JPQL mà không JOIN tới quan hệ EAGER, Hibernate vẫn phải load nó, bằng cách bắn thêm **một query riêng cho mỗi entity cha khác nhau**. Đó là N+1 ngầm.

```java
@ManyToOne  // mặc định EAGER
private Post post;

// JPQL: select c from Comment c   (100 comment thuộc 30 post khác nhau)
// → 1 query lấy comment + tối đa 30 query lấy từng post. Bạn không hề viết JOIN nào.
```

### 6.3. Lazy loading hoạt động thế nào

Khi một quan hệ là LAZY, Hibernate không để field đó là `null`. Nó gán vào một object "đứng thay":

- **Với `@ManyToOne` / `@OneToOne` LAZY**: Hibernate gán một **proxy**, là một class con của entity được sinh ra lúc runtime bằng thư viện ByteBuddy. Proxy chỉ chứa id. Gọi `getId()` không query; gọi getter bất kỳ khác sẽ khiến proxy chạy SELECT để tự nạp dữ liệu.

- **Với collection**: Hibernate gán một wrapper như `PersistentBag` hoặc `PersistentSet`, ở trạng thái "chưa khởi tạo". Gọi `size()`, `iterator()`, `get()`... sẽ kích hoạt query.

Ba hệ quả kỹ thuật:

1. **Proxy cần Session còn mở để query.** Nếu persistence context đã đóng, proxy không có cách nào chạy SQL. Đây là gốc của `LazyInitializationException`.
2. **Entity không được là `final`.** Proxy là class con, nên class hoặc method `final` sẽ làm hỏng cơ chế. Với Kotlin (class mặc định final), bạn cần plugin `allopen` hoặc `jpa`.
3. **`getClass()` trên proxy trả về class proxy** (dạng `Post$HibernateProxy$...`), không phải `Post`. Điều này phá vỡ `equals()` nếu bạn so sánh bằng `getClass()` (Phần 11). Muốn lấy class thật, dùng `Hibernate.getClass(obj)`; muốn lấy object thật, dùng `Hibernate.unproxy(obj)`.

### 6.4. LazyInitializationException

Đây là exception mà gần như ai làm JPA cũng gặp:

```
org.hibernate.LazyInitializationException: could not initialize proxy [com.x.Post#1] - no Session
failed to lazily initialize a collection of role: com.x.Post.comments: could not initialize proxy - no Session
```

**Nguyên nhân**: code truy cập một quan hệ lazy **sau khi** persistence context đã đóng. Các chỗ hay xảy ra: trong controller (ngoài `@Transactional`), khi Jackson serialize entity thành JSON, hoặc trong một thread khác.

```java
@Service
public class PostService {
    @Transactional(readOnly = true)
    public Post getPost(Long id) {
        return postRepository.findById(id).orElseThrow();
    } // transaction kết thúc → session đóng
}

@RestController
class PostController {
    @GetMapping("/posts/{id}")
    public Post get(@PathVariable Long id) {
        Post p = postService.getPost(id);
        p.getComments().size(); // 💥 LazyInitializationException (nếu OSIV tắt)
        return p;
    }
}
```

Đi từng bước:
1. Controller gọi `postService.getPost(1)`. Transaction mở, persistence context mở.
2. `findById` load `Post`. Field `comments` là một `PersistentBag` chưa khởi tạo.
3. Method service kết thúc, transaction commit, **persistence context đóng**. Object `Post` trả về giờ là detached.
4. Controller gọi `p.getComments().size()`. Wrapper cố chạy SELECT, nhưng không còn Session nào, nên ném exception.

**Cách xử lý đúng:**
1. **Fetch đủ dữ liệu cần dùng ngay trong transaction**, bằng JOIN FETCH hoặc `@EntityGraph` (Phần 7).
2. **Trả về DTO từ tầng service**: map entity sang DTO ngay trong transaction, không trả entity ra controller. Đây là cách sạch nhất, vì tầng web không còn phụ thuộc vào chi tiết lazy loading.
3. Gọi `Hibernate.initialize(post.getComments())` trong transaction. Chấp nhận được, nhưng dễ dẫn tới N+1 nếu gọi trong vòng lặp.

**Cách xử lý SAI (anti-pattern):**
- **Đổi sang `FetchType.EAGER`.** Hết lỗi ở chỗ này nhưng sinh N+1 và load thừa ở mọi chỗ khác.
- **Bật `hibernate.enable_lazy_load_no_trans=true`.** Mỗi lần truy cập lazy, Hibernate mở một session và connection tạm, ngoài transaction. Kết quả là N+1 tệ hơn, và dữ liệu không nhất quán vì mỗi lần load là một "ảnh chụp" khác nhau.
- **Dựa vào Open Session In View** (ngay dưới đây).

### 6.5. Open Session In View (OSIV)

**Open Session In View** là một pattern giữ persistence context mở **suốt cả HTTP request**, chứ không chỉ trong transaction. Ý tưởng ban đầu là để tầng view (JSP, Thymeleaf) truy cập được quan hệ lazy khi render.

Điều nhiều người không biết: **Spring Boot bật OSIV mặc định** (`spring.jpa.open-in-view=true`), và in cảnh báo lúc khởi động nếu bạn không cấu hình rõ: *"spring.jpa.open-in-view is enabled by default. Therefore, database queries may be performed during view rendering. Explicitly configure spring.jpa.open-in-view to disable this warning"*. Vì vậy ví dụ ở 6.4 trên một project Spring Boot mặc định sẽ **không** báo lỗi, và nhiều người tưởng code mình đúng.

Cơ chế: một interceptor tên `OpenEntityManagerInViewInterceptor` tạo `EntityManager` ngay đầu request và gắn vào thread, rồi đóng nó khi response đã xong. Transaction vẫn chỉ mở trong service, nhưng **Session sống suốt request**, nên lazy loading ở controller hay lúc Jackson serialize vẫn chạy được.

```
Request ──► [OSIV mở EntityManager] ──► Controller ──► @Transactional Service (commit)
                                         │
                                         └─► Jackson serialize → lazy load → SQL (auto-commit, ngoài tx!)
        ◄── [OSIV đóng EntityManager] ◄──
```

Đọc sơ đồ: transaction service đã commit xong, nhưng EntityManager vẫn mở. Khi Jackson chạm vào `post.getComments()`, SQL được chạy ở chế độ auto-commit, nằm ngoài mọi transaction.

**Vì sao nên tắt (`spring.jpa.open-in-view=false`):**

1. **Giữ connection DB quá lâu.** Khi lazy load lần đầu xảy ra ngoài transaction, một connection được lấy ra và giữ đến hết request, bao gồm cả thời gian gọi HTTP sang hệ thống khác, render view... Dưới tải cao, connection pool cạn kiệt và bạn gặp lỗi HikariCP: `Connection is not available, request timed out after 30000ms`.
2. **N+1 ẩn.** Query phát sinh ở tầng view hoặc lúc serialize, nằm ngoài code service, rất khó phát hiện khi review.
3. **Query chạy ở auto-commit, ngoài transaction**, nên dữ liệu có thể không nhất quán với những gì service vừa đọc.
4. **Phá vỡ phân tầng**: tầng web phụ thuộc vào chi tiết persistence.

> 💡 **Hình dung đời thường**: OSIV giống việc bạn **giữ máy ATM suốt thời gian đi mua sắm** chỉ vì "biết đâu lát nữa cần rút thêm tiền". Một người thì không sao, nhưng xếp hàng 100 người thì cả hàng phải đứng chờ. Connection pool chính là dãy máy ATM có số lượng giới hạn.

Khi tắt OSIV, `LazyInitializationException` sẽ xuất hiện ở những chỗ fetch chưa đúng. Đó là điều tốt: nó "ép" team phải fetch đủ dữ liệu trong service một cách có chủ đích.

**Khi phỏng vấn, trả lời gọn như sau:** *"Mặc định `@ManyToOne` và `@OneToOne` là EAGER, còn collection là LAZY. Tôi đặt hết về LAZY vì EAGER không tắt được ở mức query và gây N+1 ngầm. Lazy hoạt động bằng proxy hoặc collection wrapper, cần Session còn mở; truy cập sau khi transaction đóng sẽ gặp `LazyInitializationException`. Cách đúng là fetch đủ bằng JOIN FETCH hoặc EntityGraph, hoặc map sang DTO trong service. Spring Boot bật Open Session In View mặc định, nó che lỗi này nhưng giữ connection suốt request, nên tôi luôn tắt."*

---

## Phần 7: N+1 problem và cách giải

> Đây là chủ đề JPA **hay bị hỏi nhất** ở mọi vòng phỏng vấn. Bạn cần nói được: N+1 là gì, phát hiện thế nào, có những cách giải nào, và mỗi cách có giới hạn gì.

### 7.1. Hiện tượng

Màn hình cần hiển thị danh sách bài viết kèm số comment của mỗi bài. Code nhìn rất vô hại:

```java
List<Post> posts = postRepository.findAll();           // 1 query
for (Post p : posts) {
    System.out.println(p.getComments().size());       // N query, mỗi post một câu
}
```

Bật log SQL lên, bạn thấy:

```sql
select p.* from post p
select c.* from comment c where c.post_id=?   -- lặp N lần
```

Giải thích: câu đầu lấy 100 post. `comments` là LAZY, nên mỗi lần bạn gọi `getComments().size()` trên một post, Hibernate chạy một câu SELECT riêng cho post đó. Tổng cộng 1 + 100 = 101 câu. Đó là lý do có tên **N+1**: một câu lấy danh sách cha, cộng N câu lấy dữ liệu con.

Với 100 bài trên máy dev, bạn không cảm thấy gì. Lên production, mỗi câu tốn khoảng 1 ms round-trip mạng, trang danh sách 1.000 bài sẽ tốn hơn 1 giây chỉ để chạy query.

**Biến thể ngầm**: quan hệ `@ManyToOne` để EAGER mặc định, kết hợp với `findAll()` hoặc JPQL. Bạn không viết vòng lặp nào, nhưng Hibernate vẫn bắn một query cho mỗi entity cha khác nhau (Phần 6.2).

> 💡 **Hình dung đời thường**: N+1 giống việc đi chợ mua 10 món mà **mỗi món đi một chuyến**: về nhà, xem danh sách, lại ra chợ mua món tiếp theo. Mỗi món mua rất nhanh, nhưng thời gian đi lại mới là thứ giết bạn. Giải pháp nào cũng là gom lại, đi ít chuyến hơn.

### 7.2. Phát hiện N+1

- **Khi dev**: bật `spring.jpa.show-sql=true` hoặc `logging.level.org.hibernate.SQL=DEBUG` để thấy từng câu SQL.
- **Thống kê**: `spring.jpa.properties.hibernate.generate_statistics=true` khiến Hibernate log số câu query của mỗi session.
- **Viết test kiểm tra số query**: dùng thư viện `datasource-proxy` hoặc `hypersistence-utils` (có `SQLStatementCountValidator`) để assert "endpoint này chỉ được chạy tối đa 3 câu SQL". Test sẽ fail ngay khi ai đó vô tình thêm N+1.
- **Production**: các công cụ APM (New Relic, Datadog, Glowroot) hiển thị số câu SQL của mỗi request.

### 7.3. Giải pháp 1: JOIN FETCH

Ý tưởng: bảo Hibernate lấy cả cha lẫn con trong **một câu SQL** bằng JOIN.

```java
public interface PostRepository extends JpaRepository<Post, Long> {

    @Query("select p from Post p left join fetch p.comments where p.id in :ids")
    List<Post> findWithComments(@Param("ids") List<Long> ids);
}
```

Từ khoá `fetch` sau `join` là điểm mấu chốt. `join` thường chỉ để lọc điều kiện; `join fetch` bảo Hibernate dùng luôn dữ liệu join được để khởi tạo collection `comments`. Kết quả: một câu SQL duy nhất.

Ba điều cần biết:

1. **Loại trùng kết quả.** JOIN một post với 5 comment trả về 5 row trong SQL. Hibernate 6 tự loại trùng entity gốc, nên bạn nhận đúng 1 object `Post`. Với Hibernate 5, bạn phải viết `select distinct p` trong JPQL.

2. **Không phân trang được trong DB khi fetch collection.** Nếu bạn kết hợp JOIN FETCH một collection với `Pageable`, DB không thể dùng `LIMIT` đúng được: `LIMIT 10` sẽ cắt 10 *row*, mà 10 row có thể chỉ là 2 post. Hibernate xử lý bằng cách **load toàn bộ kết quả rồi cắt trong RAM**, kèm cảnh báo `HHH90003004: firstResult/maxResults specified with collection fetch; applying in memory`. Với bảng lớn, đây là thảm hoạ bộ nhớ. Bạn có thể bật `hibernate.query.fail_on_pagination_over_collection_fetch=true` để Hibernate báo lỗi luôn thay vì âm thầm làm vậy.
   - Cách giải: chia làm hai query. Query 1 chỉ lấy danh sách id theo trang (`select p.id from Post p ...` với `Pageable`). Query 2 dùng JOIN FETCH theo danh sách id đó.

3. **`MultipleBagFetchException`.** Nếu bạn JOIN FETCH đồng thời **hai collection kiểu `List`** (bag) trong một query, Hibernate từ chối và ném exception này. Lý do: hai JOIN tạo ra **tích Descartes**, ví dụ một post có 10 comment và 5 tag sẽ thành 50 row, và với bag (cho phép trùng) Hibernate không phân biệt được row nào là trùng thật, row nào là do nhân bản.
   - Cách giải: fetch từng collection trong **các query riêng** trong cùng persistence context. Hibernate sẽ tự ghép vào cùng object `Post` nhờ identity map. Đổi sang `Set` cũng hết exception, nhưng tích Descartes vẫn còn và tốn băng thông, nên cẩn thận.

### 7.4. Giải pháp 2: `@EntityGraph`

**Entity graph** là cách khai báo "fetch plan" (kế hoạch load những quan hệ nào) mà không cần viết JPQL. Rất tiện khi kết hợp với derived query của Spring Data:

```java
public interface PostRepository extends JpaRepository<Post, Long> {

    @EntityGraph(attributePaths = {"comments", "author"})
    List<Post> findByTitleContaining(String keyword);

    @Override
    @EntityGraph(attributePaths = "author")
    Page<Post> findAll(Pageable pageable); // author là @ManyToOne → phân trang OK
}
```

Bên dưới, Hibernate sinh câu SQL có JOIN tương tự JOIN FETCH, nên mọi giới hạn ở 7.3 vẫn áp dụng. Ví dụ thứ hai phân trang được vì `author` là `@ManyToOne`: mỗi post chỉ có một author, JOIN không làm tăng số row.

Có hai kiểu entity graph:
- `EntityGraphType.FETCH` (mặc định): các attribute trong graph được load EAGER, các attribute còn lại coi như LAZY.
- `EntityGraphType.LOAD`: các attribute trong graph được load EAGER, các attribute còn lại giữ nguyên fetch type khai báo trong mapping.

### 7.5. Giải pháp 3: `@BatchSize` / `default_batch_fetch_size`

Cách này không loại bỏ hẳn các query phụ, mà **gom chúng lại**. Khai báo trên từng quan hệ:

```java
@OneToMany(mappedBy = "post")
@org.hibernate.annotations.BatchSize(size = 50)
private List<Comment> comments;
```

hoặc bật cho toàn bộ ứng dụng:

```properties
spring.jpa.properties.hibernate.default_batch_fetch_size=50
```

Cơ chế: khi bạn truy cập `comments` của post đầu tiên, thay vì chỉ load comment của post đó, Hibernate nhìn vào persistence context, gom tối đa 50 post khác cũng đang có `comments` chưa khởi tạo, rồi load tất cả trong một câu `where post_id in (?, ?, ...)`. Với 100 post, số query giảm từ 1 + 100 xuống còn 1 + ⌈100/50⌉ = 3.

Ưu điểm lớn: **không phải sửa câu query nào**, và **phân trang vẫn đúng** (vì query chính không JOIN collection). Nhiều dự án bật `default_batch_fetch_size` ngay từ đầu như một "lưới an toàn" chống N+1.

### 7.6. Giải pháp 4: DTO projection

Với use case **chỉ đọc** (màn hình danh sách, báo cáo), câu hỏi đúng là: *bạn có thực sự cần entity không?* Nếu chỉ hiển thị, hãy query thẳng ra DTO:

```java
public record PostSummary(Long id, String title, long commentCount) {}

@Query("""
       select new com.example.dto.PostSummary(p.id, p.title, count(c))
       from Post p left join p.comments c
       group by p.id, p.title
       """)
List<PostSummary> findSummaries();
```

Cú pháp `select new <tên class đầy đủ>(...)` trong JPQL gọi thẳng constructor của DTO. Kết quả: một câu SQL có `COUNT` và `GROUP BY`, chỉ select đúng cột cần, không tạo entity, không đưa gì vào persistence context, không có snapshot, không dirty checking, không thể có lazy loading.

Đây thường là câu trả lời "senior" nhất cho màn hình đọc: **entity dùng để thay đổi dữ liệu, DTO dùng để hiển thị.**

### 7.7. Bảng chọn giải pháp

| Tình huống | Nên dùng |
|---|---|
| Cần entity để sửa, kèm một collection | JOIN FETCH hoặc `@EntityGraph` |
| Cần phân trang và cần cả collection | Query lấy id theo trang, rồi JOIN FETCH theo danh sách id; hoặc dùng `@BatchSize` |
| Cần nhiều collection cùng lúc | Query riêng cho từng collection, hoặc `@BatchSize` |
| Màn hình chỉ đọc, báo cáo | DTO projection |
| Không kiểm soát hết code (dự án legacy) | Bật `default_batch_fetch_size` làm lưới an toàn |

Ngoài ra, Hibernate còn có `@Fetch(FetchMode.SUBSELECT)`: khi khởi tạo collection của một entity, nó load collection cho tất cả entity cha bằng một subquery lặp lại câu query gốc.

**Khi phỏng vấn, trả lời gọn như sau:** *"N+1 là một query lấy danh sách cha cộng N query lấy con khi truy cập quan hệ lazy của từng phần tử, hoặc do `@ManyToOne` EAGER. Tôi phát hiện bằng log SQL, Hibernate statistics và test assert số query. Cách giải: JOIN FETCH hoặc EntityGraph khi cần entity; nhưng fetch collection cùng phân trang sẽ bị cắt trong RAM, và fetch hai bag cùng lúc sẽ gặp `MultipleBagFetchException`. `default_batch_fetch_size` là lưới an toàn, giảm còn 1 + N/size query mà vẫn phân trang đúng. Với màn hình chỉ đọc, tôi dùng DTO projection."*

---

## Phần 8: Second-level cache & query cache

### 8.1. Bài toán: dữ liệu ít đổi nhưng bị đọc liên tục

Bảng `country` có 250 dòng và gần như không bao giờ thay đổi, nhưng mọi request tạo đơn hàng đều cần đọc nó. First-level cache không giúp được, vì nó chỉ sống trong một transaction: request sau lại phải query lại từ đầu. Hibernate có thêm hai tầng cache sống lâu hơn để giải quyết việc này.

### 8.2. So sánh các tầng cache

- **First-level cache** chính là persistence context (Phần 3). Phạm vi là một `EntityManager`, luôn bật, không tắt được, lưu chính object entity.

- **Second-level cache (L2)** có phạm vi là `SessionFactory`, tức **dùng chung cho toàn ứng dụng**, sống qua nhiều transaction. Nếu dùng provider phân tán, nó có thể dùng chung giữa nhiều instance. L2 phải bật và cấu hình provider. Điểm hay bị hỏi: L2 **không lưu object**, mà lưu dữ liệu ở dạng **"dehydrated"**, tức một mảng các giá trị field. Khi cần, Hibernate dựng lại object mới từ mảng đó. Nhờ vậy hai transaction không bao giờ dùng chung một object (vốn không thread-safe).

- **Query cache** lưu **danh sách id** kết quả của một câu query cụ thể (kèm tham số). Nó phải bật riêng, và thường đi cùng L2: query cache trả về danh sách id, rồi Hibernate lấy từng entity theo id từ L2.

| | First-level cache | Second-level cache (L2) | Query cache |
|---|---|---|---|
| Phạm vi | Một `EntityManager` / Session | Toàn bộ `SessionFactory` (cả ứng dụng, có thể phân tán) | Toàn bộ `SessionFactory` |
| Bật / tắt | Luôn bật, không tắt được | Phải bật và cấu hình provider | Phải bật riêng |
| Lưu gì | Chính object entity | Dữ liệu dehydrated (mảng giá trị field), không phải object | Danh sách id kết quả của một câu query |

### 8.3. Cấu hình (Hibernate 6 + JCache/Ehcache 3)

```properties
spring.jpa.properties.hibernate.cache.use_second_level_cache=true
spring.jpa.properties.hibernate.cache.region.factory_class=jcache
spring.jpa.properties.hibernate.javax.cache.provider=org.ehcache.jsr107.EhcacheCachingProvider
```

Sau đó đánh dấu entity nào được cache:

```java
@Entity
@Cacheable // jakarta.persistence.Cacheable
@org.hibernate.annotations.Cache(usage = CacheConcurrencyStrategy.READ_WRITE)
public class Country { ... }
```

`CacheConcurrencyStrategy` quy định cách cache xử lý khi dữ liệu thay đổi:
- `READ_ONLY`: cho dữ liệu không bao giờ đổi. Nhanh nhất; sửa entity sẽ bị lỗi.
- `NONSTRICT_READ_WRITE`: cho phép đọc dữ liệu cũ trong một khoảng ngắn sau khi cập nhật.
- `READ_WRITE`: dùng "soft lock" để tránh đọc dữ liệu cũ trong lúc đang cập nhật. Lựa chọn phổ biến.
- `TRANSACTIONAL`: cache tham gia vào transaction, cần JTA (transaction phân tán).

### 8.4. Khi nào dùng, khi nào không

- **Phù hợp**: dữ liệu đọc nhiều, ít đổi (danh mục quốc gia, cấu hình, danh mục sản phẩm), và thường được truy cập theo id.

- **Không phù hợp**:
  - Dữ liệu thay đổi liên tục: cache liên tục bị invalidate, tốn công vô ích.
  - Ứng dụng chạy **nhiều instance** nhưng dùng cache local: node A cập nhật, node B vẫn trả dữ liệu cũ từ cache của nó.
  - Dữ liệu bị hệ thống khác sửa thẳng vào DB: Hibernate không biết, cache không được invalidate.

- **Bulk update bằng JPQL hoặc native query** khiến Hibernate invalidate **cả vùng cache (region)** liên quan, vì nó không biết chính xác row nào đã đổi.

- **Query cache** bị invalidate mỗi khi **bất kỳ row nào** trong các bảng liên quan thay đổi, nên hiệu quả rất thấp với bảng hay ghi.

Thực tế nhiều team chọn cách khác: dùng **Spring Cache** (`@Cacheable` ở tầng service) với Redis, và cache DTO thay vì entity. Cách này dễ kiểm soát hơn: bạn tự quyết định key, TTL, và lúc nào xoá cache.

**Khi phỏng vấn, trả lời gọn như sau:** *"First-level cache là persistence context, phạm vi một transaction, luôn bật. Second-level cache phạm vi SessionFactory, dùng chung cả ứng dụng, lưu dữ liệu dạng mảng giá trị chứ không lưu object, phải bật và chọn concurrency strategy. Query cache lưu danh sách id kết quả và bị invalidate mỗi khi bảng liên quan thay đổi. Tôi chỉ dùng L2 cho dữ liệu đọc nhiều ít đổi; với hệ thống nhiều instance phải dùng provider phân tán, nếu không sẽ trả dữ liệu cũ. Nhiều khi cache DTO ở tầng service bằng Spring Cache và Redis dễ kiểm soát hơn."*

---

## Phần 9: ID generation & batch insert/update

### 9.1. Bài toán: insert 100.000 dòng mất cả phút

Bạn viết job import 100.000 sản phẩm bằng `saveAll()`, cấu hình `hibernate.jdbc.batch_size=50` theo một bài blog, nhưng log vẫn cho thấy từng câu INSERT chạy riêng lẻ, và job mất cả phút. Thủ phạm thường là **cách sinh id**. Để hiểu vì sao, cần biết các strategy sinh id trước.

### 9.2. Các strategy sinh id

1. **`IDENTITY`**: dùng cột tự tăng của DB (`AUTO_INCREMENT` trong MySQL, `IDENTITY`/`SERIAL` trong PostgreSQL). DB sinh id **trong lúc INSERT**.

2. **`SEQUENCE`**: dùng một **sequence** của DB, là một object độc lập trong DB chuyên trả về số tăng dần qua lệnh `nextval`. Hibernate lấy id từ sequence **trước khi INSERT**.

3. **`TABLE`**: dùng một bảng thường để giả lập sequence. Chậm, phải lock bảng, nên tránh dùng.

4. **`AUTO`**: để Hibernate tự chọn. Hibernate 6 thường chọn SEQUENCE nếu DB hỗ trợ, và mỗi entity có một sequence riêng tên `<entity>_SEQ`. Hibernate 5 dùng chung một sequence `hibernate_sequence` cho mọi entity. Đây là điểm cần chú ý khi nâng cấp.

5. **`UUID`** (`GenerationType.UUID`, có từ JPA 3.1): sinh UUID ngay trong Java, kiểu field là `java.util.UUID`.

Bảng tóm tắt:

| Strategy | Cơ chế | Batch insert được không? | Ghi chú |
|---|---|---|---|
| `IDENTITY` | Cột tự tăng của DB (MySQL `AUTO_INCREMENT`, PostgreSQL `IDENTITY`/`SERIAL`) | **Không** | Hibernate phải INSERT ngay khi `persist()` để biết id, nên không gom batch được |
| `SEQUENCE` | Lấy id từ sequence của DB trước khi INSERT | **Có** | Kết hợp pooled optimizer để giảm số lần gọi sequence |
| `TABLE` | Bảng thường giả lập sequence | Có, nhưng chậm | Phải lock bảng; nên tránh |
| `AUTO` | Hibernate tự chọn | Tuỳ strategy được chọn | Hibernate 6 thường chọn SEQUENCE, mỗi entity một sequence `<entity>_SEQ`; Hibernate 5 dùng chung `hibernate_sequence` |
| `UUID` (`GenerationType.UUID`, JPA 3.1) | Sinh UUID trong Java | Có | Kiểu field là `java.util.UUID` |

### 9.3. Vì sao IDENTITY làm mất batch insert

Đi từng bước:

1. Khi bạn gọi `persist(product)`, entity phải được đặt vào persistence context **ngay lập tức**.
2. Persistence context là một map với key là (class, **id**). Vậy Hibernate **cần id ngay tại thời điểm `persist()`**.
3. Với `IDENTITY`, id chỉ có **sau khi** câu INSERT thực thi xong (DB sinh ra rồi trả về).
4. Hệ quả: Hibernate buộc phải **chạy INSERT ngay trong `persist()`**, từng câu một, không chờ được đến lúc flush để gom batch.
5. Vì vậy `hibernate.jdbc.batch_size` không có tác dụng với INSERT. (UPDATE và DELETE vẫn batch được, vì lúc đó entity đã có id.)

Với `SEQUENCE`, Hibernate gọi `nextval` để lấy id trước, đặt entity vào map, và để dành INSERT tới lúc flush, nên gom batch được.

MySQL không có sequence. Nếu cần batch insert lớn trên MySQL, bạn có hai lựa chọn: dùng JDBC batch trực tiếp (`JdbcTemplate.batchUpdate`), hoặc sinh id ở ứng dụng (UUID v7, TSID, Snowflake).

### 9.4. SEQUENCE + pooled optimizer

Nếu mỗi entity phải gọi `nextval` một lần, thì insert 1.000 entity tốn thêm 1.000 round-trip lấy id. **Pooled optimizer** giải quyết việc này:

```java
@Id
@GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "order_seq")
@SequenceGenerator(name = "order_seq", sequenceName = "order_seq", allocationSize = 50)
private Long id;
```

```sql
CREATE SEQUENCE order_seq START WITH 1 INCREMENT BY 50; -- INCREMENT BY phải khớp allocationSize
```

Cơ chế: sequence trong DB tăng mỗi lần 50. Hibernate gọi `nextval` **một lần**, nhận về một giá trị, và hiểu rằng mình được "giữ chỗ" một dải 50 id. Nó tự cấp phát 50 id đó trong bộ nhớ, hết dải mới gọi `nextval` lần tiếp theo. Kết quả: 1.000 entity chỉ cần khoảng 20 lần gọi sequence thay vì 1.000.

> 💡 **Hình dung đời thường**: giống quầy bán vé gửi xe. Thay vì mỗi lần có xe vào lại chạy lên văn phòng xin một số vé, nhân viên xin hẳn **một xấp 50 vé** rồi phát dần. Hết xấp mới lên xin xấp mới.

Các lưu ý:
- `allocationSize` mặc định là **50**.
- `INCREMENT BY` trong DB **phải khớp** với `allocationSize`. Hibernate 6 kiểm tra điều này lúc khởi động và có thể báo lỗi hoặc cảnh báo. Nếu lệch, id có thể bị trùng hoặc nhảy cóc.
- Id có "khoảng trống" sau khi restart ứng dụng là bình thường (dải id đang giữ dở bị bỏ). Đừng dùng id làm số thứ tự liên tục cho nghiệp vụ, ví dụ số hoá đơn bắt buộc liên tiếp.

### 9.5. Bật JDBC batching

**JDBC batching** là gom nhiều câu SQL cùng dạng lại, gửi xuống DB trong **một round-trip** thay vì từng câu một. Cấu hình:

```properties
spring.jpa.properties.hibernate.jdbc.batch_size=50
spring.jpa.properties.hibernate.order_inserts=true     # gom INSERT cùng bảng lại để batch được
spring.jpa.properties.hibernate.order_updates=true
spring.jpa.properties.hibernate.batch_versioned_data=true  # batch cả entity có @Version (mặc định true từ Hibernate 5+ với hầu hết dialect)
```

Vì sao cần `order_inserts`? JDBC chỉ batch được các câu **giống hệt nhau về cấu trúc** liên tiếp. Nếu bạn persist xen kẽ `Order`, `OrderItem`, `Order`, `OrderItem`..., mỗi lần đổi bảng là một batch bị cắt. `order_inserts=true` sắp xếp lại để các INSERT cùng bảng đứng cạnh nhau.

Các điểm cần nhớ thêm:
- **MySQL Connector/J**: thêm `rewriteBatchedStatements=true` vào JDBC URL. Driver sẽ gộp batch thành một câu `INSERT ... VALUES (...),(...),(...)`, tăng tốc rất đáng kể.
- **PostgreSQL JDBC**: tham số tương ứng là `reWriteBatchedInserts=true`.
- Kết hợp với `flush()` và `clear()` định kỳ (Phần 3.5) để persistence context không phình to.
- `saveAll()` của Spring Data **chỉ là vòng lặp gọi `save()`**. Bản thân nó không làm batching; có batch hay không phụ thuộc hoàn toàn vào cấu hình Hibernate ở trên và ID strategy.

### 9.6. Bulk update/delete

Khi cần tăng giá 10% cho mọi sản phẩm của một danh mục, load hàng nghìn entity lên rồi sửa từng cái là lãng phí. Dùng một câu UPDATE duy nhất:

```java
@Modifying(clearAutomatically = true, flushAutomatically = true)
@Query("update Product p set p.price = p.price * 1.1 where p.category = :cat")
int increasePrice(@Param("cat") String category);
```

Câu lệnh này đi **thẳng xuống DB, bỏ qua persistence context**. Điều đó kéo theo:

- Entity đã load trong persistence context **không thấy giá trị mới**. Nếu sau câu update bạn đọc lại `product.getPrice()` từ object đã load, bạn vẫn thấy giá cũ. `clearAutomatically = true` xoá persistence context sau khi chạy để lần đọc sau phải load lại từ DB.
- `flushAutomatically = true` flush các thay đổi đang chờ **trước** khi chạy câu update, để không bị mất hoặc ghi đè lẫn nhau.
- Bulk update **bỏ qua** `@Version` (không tăng version), lifecycle callback (`@PreUpdate`), cascade, và cache L2 của từng entity cụ thể (Hibernate invalidate cả region thay vào đó).

**Khi phỏng vấn, trả lời gọn như sau:** *"Với IDENTITY, id chỉ có sau khi INSERT, mà persistence context cần id ngay lúc persist, nên Hibernate phải INSERT tức thì từng câu và batch insert bị vô hiệu. Tôi dùng SEQUENCE với pooled optimizer, `allocationSize` khớp `INCREMENT BY`, ví dụ 50, để vừa batch được vừa giảm round-trip lấy id. Sau đó bật `jdbc.batch_size`, `order_inserts`, `order_updates`, thêm `rewriteBatchedStatements` cho MySQL hoặc `reWriteBatchedInserts` cho PostgreSQL, và flush rồi clear định kỳ. Trên MySQL không có sequence thì dùng JDBC batch trực tiếp hoặc id sinh ở ứng dụng."*

---

## Phần 10: Optimistic vs Pessimistic locking

### 10.1. Bài toán: lost update

Hai nhân viên ngân hàng cùng xử lý tài khoản có số dư 1.000:

```
Thời điểm   Nhân viên A                    Nhân viên B
   t1       đọc balance = 1000
   t2                                      đọc balance = 1000
   t3       ghi balance = 1000 + 500
   t4                                      ghi balance = 1000 - 200   ← ghi đè!
Kết quả: 800. Khoản nạp 500 của A biến mất.
```

Hiện tượng này gọi là **lost update** (mất cập nhật): một thay đổi bị thay đổi khác ghi đè mà không ai biết. Có hai trường phái giải quyết:

- **Optimistic locking** (khoá lạc quan): giả định xung đột hiếm khi xảy ra. Không khoá gì cả, nhưng khi ghi thì kiểm tra xem dữ liệu có bị ai sửa từ lúc mình đọc không. Nếu có, báo lỗi.
- **Pessimistic locking** (khoá bi quan): giả định xung đột sẽ xảy ra. Khoá row ngay khi đọc, ai đến sau phải chờ.

### 10.2. Optimistic locking với `@Version`

Bạn chỉ cần thêm một field có `@Version`:

```java
@Entity
public class Account {
    @Id @GeneratedValue(strategy = GenerationType.SEQUENCE)
    private Long id;
    private BigDecimal balance;

    @Version
    private Long version; // Hibernate tự tăng; dùng wrapper để Spring Data nhận biết entity mới
}
```

Khi update, Hibernate sinh câu SQL có thêm điều kiện version:

```sql
update account set balance=?, version=6 where id=? and version=5
```

Cơ chế từng bước, áp vào ví dụ 10.1:
1. A và B cùng đọc tài khoản, cả hai thấy `version = 5`.
2. A ghi trước: `update ... set version=6 where id=? and version=5`. DB tìm thấy row, cập nhật thành công 1 row. Version giờ là 6.
3. B ghi sau: `update ... set version=6 where id=? and version=5`. Nhưng version trong DB đã là 6, điều kiện `version=5` không khớp, **0 row bị ảnh hưởng**.
4. Hibernate thấy 0 row, hiểu rằng có người đã sửa trước, và ném `OptimisticLockException` (tên JPA) hoặc `StaleObjectStateException` (tên Hibernate). Spring dịch nó thành `ObjectOptimisticLockingFailureException`, là class con của `OptimisticLockingFailureException`.
5. Transaction của B bị rollback. Khoản nạp của A được bảo toàn.

Ưu điểm: không khoá gì ở DB, nên throughput cao. Phù hợp khi xung đột hiếm.

Khi bắt được exception, bạn có hai lựa chọn:
- **Retry**: chạy lại toàn bộ thao tác (đọc lại dữ liệu mới nhất rồi tính lại), ví dụ dùng `@Retryable` của Spring Retry.
- **Báo cho client**: trả HTTP 409 Conflict, để người dùng tải lại dữ liệu và quyết định.

> ⚠️ **Phải retry toàn bộ transaction**, tức load lại entity từ đầu. Retry bên trong cùng transaction là vô nghĩa: bạn vẫn cầm entity với version cũ, và transaction đã bị đánh dấu rollback. Đặt `@Retryable` ở một bean **bên ngoài**, gọi vào method `@Transactional` (nhớ vấn đề self-invocation trong file `04-spring-core/02-aop-proxy-transaction.md`).

#### Long conversation: chống lost update giữa nhiều request

Đây là điểm optimistic locking vượt trội. Trong ứng dụng web, "đọc" và "ghi" thường nằm ở **hai request khác nhau**: người dùng mở form sửa (GET), ngồi sửa 5 phút, rồi bấm lưu (PUT). Mỗi request là một transaction riêng, nên transaction DB không thể chống lost update giữa chúng.

Giải pháp: gửi version cho client khi GET (trong DTO, hoặc qua header `ETag`), client gửi lại version đó khi PUT (trong DTO, hoặc header `If-Match`). Server so sánh:

```java
@Transactional
public void update(Long id, AccountUpdateDto dto) {
    Account acc = repo.findById(id).orElseThrow();
    if (!acc.getVersion().equals(dto.version())) {
        throw new ConflictException("Dữ liệu đã bị người khác sửa");
    }
    acc.setBalance(dto.balance());
}
```

Nếu trong 5 phút người dùng ngồi sửa, có người khác đã lưu trước, version trong DB đã tăng, và request này bị từ chối thay vì âm thầm ghi đè.

### 10.3. Pessimistic locking

Khi xung đột xảy ra thường xuyên, retry liên tục còn tệ hơn chờ. Pessimistic locking khoá row ngay khi đọc bằng `SELECT ... FOR UPDATE`:

```java
public interface AccountRepository extends JpaRepository<Account, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)  // SELECT ... FOR UPDATE
    @QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "3000"))
    @Query("select a from Account a where a.id = :id")
    Optional<Account> findForUpdate(@Param("id") Long id);
}
```

Áp vào ví dụ 10.1: A gọi `findForUpdate` và khoá row. B gọi `findForUpdate` cùng tài khoản thì **bị chặn lại chờ** cho tới khi A commit. Khi B được chạy tiếp, nó đọc được số dư 1.500 mới nhất, và kết quả cuối cùng đúng là 1.300.

Các `LockModeType`:

| LockModeType | SQL điển hình / ý nghĩa |
|---|---|
| `PESSIMISTIC_READ` | `SELECT ... FOR SHARE` (PostgreSQL) hoặc `LOCK IN SHARE MODE` (MySQL): khoá chia sẻ, người khác vẫn đọc được nhưng không sửa được |
| `PESSIMISTIC_WRITE` | `SELECT ... FOR UPDATE`: khoá độc quyền |
| `PESSIMISTIC_FORCE_INCREMENT` | `FOR UPDATE` kèm tăng version |
| `OPTIMISTIC` | Kiểm tra version khi commit, kể cả với entity chỉ đọc mà không sửa |
| `OPTIMISTIC_FORCE_INCREMENT` | Tăng version kể cả khi entity không bị sửa |

Lưu ý:
- Pessimistic lock **phải chạy trong transaction**; lock được giữ tới khi commit hoặc rollback.
- Rủi ro: **deadlock** (hai transaction khoá theo thứ tự ngược nhau và chờ nhau mãi), throughput giảm, connection bị giữ lâu.
- Lock timeout hint được hỗ trợ khác nhau tuỳ DB. Giá trị `jakarta.persistence.lock.timeout = 0` được Hibernate dịch thành `NOWAIT` (báo lỗi ngay nếu row đang bị khoá) hoặc tương đương ở DB hỗ trợ. Giá trị `-2` (hằng số `LockOptions.SKIP_LOCKED` của Hibernate) được dịch thành `SKIP LOCKED`: bỏ qua các row đang bị khoá và lấy row khác. Cách này rất hợp để làm **job queue với nhiều worker**: mỗi worker lấy một job chưa ai giữ mà không phải chờ nhau.

### 10.4. Chọn cái nào

| Tiêu chí | Optimistic | Pessimistic |
|---|---|---|
| Mức độ xung đột | Hiếm | Thường xuyên (hot row: tồn kho flash sale, số dư) |
| Chi phí khi có xung đột | Phải retry hoặc báo lỗi cho người dùng | Phải chờ lock |
| Khả năng scale | Tốt | Kém hơn, có nguy cơ deadlock |
| Dùng được qua nhiều request (long conversation) | Có, nhờ version trong DTO | Không, vì không giữ lock qua nhiều request |

Với "hot row" chịu tải cực cao (điển hình là trừ tồn kho), còn một lựa chọn tốt hơn cả hai: **atomic conditional update**.

```sql
update stock set qty = qty - 1 where id = ? and qty > 0
```

DB tự đảm bảo câu lệnh này nguyên tử. Bạn chỉ cần kiểm tra số row bị ảnh hưởng: 1 nghĩa là trừ thành công, 0 nghĩa là hết hàng. Không cần lock thủ công, và thời gian giữ lock ngắn nhất có thể.

**Khi phỏng vấn, trả lời gọn như sau:** *"Optimistic locking dùng `@Version`: câu UPDATE có thêm `where version = ?`, nếu 0 row bị ảnh hưởng thì ném `OptimisticLockException`, Spring dịch thành `ObjectOptimisticLockingFailureException`; khi đó retry toàn bộ transaction ở bean bên ngoài hoặc trả 409. Nó không khoá DB, hợp với xung đột hiếm, và là cách duy nhất chống lost update qua nhiều request nhờ gửi version qua DTO hoặc ETag. Pessimistic dùng `SELECT FOR UPDATE`, hợp với hot row nhưng giảm throughput và có nguy cơ deadlock. Với trừ tồn kho, tôi thích atomic update có điều kiện hơn."*

---

## Phần 11: equals/hashCode cho entity

### 11.1. Bài toán: phần tử "biến mất" khỏi HashSet

Xem đoạn code sau, với entity có `hashCode()` dựa trên id:

```java
Set<Comment> set = new HashSet<>();
Comment c = new Comment("hay quá");   // id = null, hashCode tính từ null
set.add(c);                           // c nằm trong bucket ứng với hash(null)

em.persist(c);                        // id được gán = 42
em.flush();

set.contains(c);                      // false!  hash(42) trỏ tới bucket khác
set.remove(c);                        // không xoá được
```

`HashSet` đặt phần tử vào "ngăn" (bucket) dựa trên `hashCode()` **tại lúc thêm vào**. Khi id thay đổi, hashCode đổi theo, và `HashSet` đi tìm ở ngăn sai. Phần tử vẫn nằm trong set, nhưng không tìm thấy, không xoá được.

Với entity, vấn đề này đặc biệt nghiêm trọng vì có ba nguồn gây rối:

1. **Id thay đổi theo lifecycle**: khi transient, id là `null`; sau persist, id có giá trị. Nếu `hashCode` dựa trên id, hash **thay đổi** sau khi entity đã nằm trong `HashSet`, như ví dụ trên.
2. **Proxy**: `getClass()` của proxy khác class thật (Phần 6.3), nên `equals` dùng `getClass() != o.getClass()` sẽ cho rằng proxy và entity thật là khác nhau.
3. **Dùng mọi field** (như `@Data` hay `@EqualsAndHashCode` của Lombok): equals/hashCode sẽ so sánh cả collection lazy, dẫn tới trigger lazy load, hoặc `LazyInitializationException`. Với quan hệ hai chiều, `Post.hashCode()` gọi `Comment.hashCode()`, cái này lại gọi `Post.hashCode()`... thành vòng lặp vô hạn và `StackOverflowError`. `toString()` do Lombok sinh ra cũng bị y hệt.

### 11.2. Các cách làm đúng

**Cách 1: dùng natural key / business key bất biến** (email, ISBN, mã SKU). Đây là cách tốt nhất nếu entity có một khoá nghiệp vụ không bao giờ đổi và có ngay từ lúc tạo:

```java
@Entity
public class Book {
    @Id @GeneratedValue private Long id;

    @org.hibernate.annotations.NaturalId
    @Column(nullable = false, unique = true, updatable = false)
    private String isbn;

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof Book other)) return false; // instanceof để hoạt động với proxy (subclass)
        return isbn != null && isbn.equals(other.getIsbn()); // dùng getter: proxy chưa init có field null
    }

    @Override
    public int hashCode() {
        return Objects.hashCode(isbn);
    }

    public String getIsbn() { return isbn; }
}
```

Hai chi tiết tinh tế:
- Dùng `instanceof` thay vì `getClass()`, vì proxy là class con của `Book`, nên `proxy instanceof Book` vẫn đúng.
- Dùng `other.getIsbn()` thay vì `other.isbn`. Field của một proxy chưa khởi tạo đều là `null`; chỉ khi gọi getter, proxy mới nạp dữ liệu thật.

**Cách 2: dùng id do DB sinh, và hashCode trả về hằng số** (cách được Vlad Mihalcea phổ biến):

```java
@Override
public boolean equals(Object o) {
    if (this == o) return true;
    if (!(o instanceof Post other)) return false;
    return id != null && id.equals(other.getId()); // hai entity transient không bao giờ bằng nhau
}

@Override
public int hashCode() {
    return getClass().hashCode(); // hằng số theo class → không đổi khi id được gán
}
```

Vì hashCode không phụ thuộc id, nó không đổi khi id được gán, nên ví dụ 11.1 hoạt động đúng. Điều kiện `id != null` đảm bảo hai entity transient khác nhau không bị coi là bằng nhau. Đánh đổi: mọi entity cùng class rơi vào cùng một bucket, nên `HashSet` rất lớn sẽ chậm. Nhưng collection entity trong một persistence context thường nhỏ, nên chấp nhận được.

**Cách 3: id sinh ở ứng dụng (UUID) và gán ngay khi tạo object.** Id có từ đầu và không bao giờ đổi, nên equals/hashCode theo id hoạt động bình thường.

**Với Lombok**: trên entity, dùng `@Getter @Setter`, tránh `@Data`, `@EqualsAndHashCode`, `@ToString` (hoặc nếu dùng thì phải exclude các field quan hệ).

**Khi phỏng vấn, trả lời gọn như sau:** *"Entity khó viết equals/hashCode vì id thay đổi từ null sang có giá trị sau persist, vì proxy có class khác class thật, và vì so mọi field sẽ chạm vào collection lazy. Tôi ưu tiên business key bất biến như ISBN, đánh dấu `@NaturalId`. Nếu không có, equals so id khi id khác null, hashCode trả hằng số theo class để không đổi khi id được gán. Luôn dùng `instanceof` và getter để làm việc với proxy, và không dùng `@Data` của Lombok trên entity."*

---

## Phần 12: Các vấn đề production khác

### 12.1. `spring.jpa.hibernate.ddl-auto`

Thuộc tính này quyết định Hibernate có tự động tạo hoặc sửa schema DB dựa trên mapping entity hay không.

| Giá trị | Ý nghĩa | Dùng ở đâu |
|---|---|---|
| `none` | Không làm gì với schema | Production |
| `validate` | Kiểm tra schema có khớp với mapping không; không khớp thì ứng dụng fail khi khởi động | Production, kết hợp với Flyway/Liquibase |
| `update` | Tự ALTER để thêm bảng, thêm cột (không bao giờ xoá) | Chỉ ở môi trường dev, **không** dùng production |
| `create`, `create-drop` | Xoá rồi tạo lại toàn bộ schema (`create-drop` xoá thêm lần nữa khi tắt ứng dụng) | Test |

Giá trị mặc định của Spring Boot: `create-drop` nếu bạn dùng DB nhúng (H2, HSQL, Derby) và không có công cụ quản lý schema (Flyway/Liquibase); các trường hợp còn lại là `none`.

Vì sao `update` nguy hiểm ở production: nó không xoá cột cũ, không đổi tên cột (đổi tên field sẽ thành thêm cột mới và bỏ dữ liệu ở cột cũ), không có lịch sử, không review được. Schema production nên được quản lý bằng migration có version (Flyway/Liquibase), xem file `07-data-access/02-spring-data-sql-database.md`.

### 12.2. Transaction và connection

- **Thời điểm lấy connection.** Với resource-local transaction qua `JpaTransactionManager`, Hibernate mặc định lấy connection từ pool ngay khi transaction bắt đầu (một phần vì phải tắt auto-commit trên connection). Nếu bạn bật `spring.datasource.hikari.auto-commit=false` cùng `hibernate.connection.provider_disables_autocommit=true`, Hibernate biết connection từ pool đã tắt auto-commit sẵn, nên có thể **trì hoãn lấy connection tới câu SQL đầu tiên**. Điều này giúp giữ connection ngắn hơn khi đầu transaction có xử lý không cần DB.
- **Không gọi HTTP/RPC chậm bên trong `@Transactional`.** Cả connection lẫn lock DB sẽ bị giữ suốt thời gian chờ mạng.

### 12.3. Một số annotation Hibernate hữu ích

- `@Formula("(select count(*) from comment c where c.post_id = id)")`: tạo một field tính toán bằng biểu thức SQL, đọc ra cùng entity nhưng không có cột thật.
- `@Where` / `@SQLRestriction`: thêm điều kiện SQL tự động vào mọi câu query của entity, thường dùng để lọc soft delete (`deleted = false`). Từ Hibernate 6.3, `@SQLRestriction` thay thế `@Where`.
- `@SQLDelete(sql = "update post set deleted = true where id = ?")`: thay câu DELETE bằng câu SQL tuỳ chỉnh, dùng cho soft delete (đánh dấu xoá thay vì xoá thật).
- `@Immutable`: đánh dấu entity chỉ đọc; Hibernate bỏ qua dirty checking cho nó.
- `@NaturalId`: đánh dấu business key; Hibernate có API và cache riêng để tra theo khoá này.
- `@JdbcTypeCode(SqlTypes.JSON)` (Hibernate 6): map một field Java (Map, record...) vào cột JSON của DB.

### 12.4. Records và JPA

Java `record` **không thể** làm entity, vì record là `final` (không tạo proxy được), không có constructor không tham số, và mọi field đều `final` (Hibernate không gán lại được khi load hay dirty checking). Tuy nhiên record **rất phù hợp** để làm DTO projection (Phần 7.6), và từ Hibernate 6.2 có thể dùng record làm `@Embeddable` (một nhóm field nhúng vào entity, ví dụ `Address`).

---

## Góc nhìn từ .NET

Nếu bạn đã làm EF Core, phần lớn khái niệm JPA đều có tương đương. Bảng dưới giúp ánh xạ nhanh:

| Java / JPA / Hibernate | .NET / EF Core | Ghi chú khác biệt |
|---|---|---|
| `EntityManagerFactory` / `SessionFactory` | `DbContextOptions` + model được cache | Cả hai tạo một lần cho cả ứng dụng |
| `EntityManager` / Session (persistence context) | `DbContext` | Cả hai là Unit of Work kèm Identity Map, không thread-safe |
| Persistence context theo transaction | `DbContext` scoped theo request (`AddDbContext` đăng ký Scoped) | Spring gắn theo transaction, EF gắn theo DI scope |
| Dirty checking tự động khi flush | `ChangeTracker` + `DetectChanges()` khi `SaveChanges()` | Khác biệt lớn: JPA **tự flush khi commit**, EF phải gọi `SaveChanges()` thủ công |
| `flush()` | `SaveChanges()` (nhưng `SaveChanges` tự mở transaction nếu chưa có) | Trong JPA, flush không phải commit |
| `@Transactional(readOnly = true)` / `@Immutable` | `AsNoTracking()` | EF chọn theo từng query, JPA thường chọn theo transaction |
| `persist()` | `Add()` | |
| `merge()` | `Update()` / `Attach()` | EF `Update()` đánh dấu toàn bộ entity là Modified và không SELECT trước |
| `remove()` | `Remove()` | |
| JOIN FETCH / `@EntityGraph` | `Include()` / `ThenInclude()` | |
| `MultipleBagFetchException` / tích Descartes | Cartesian explosion, giải bằng `AsSplitQuery()` | EF có sẵn split query; Hibernate dùng nhiều query hoặc `@BatchSize` |
| `FetchType.LAZY` (mặc định cho collection) | Lazy loading **tắt mặc định**, cần `UseLazyLoadingProxies()` và navigation `virtual` | JPA lazy mặc định với collection, EF thì không |
| `@Version` | `[Timestamp]` / `rowversion`, `[ConcurrencyCheck]` | Exception: `OptimisticLockException` tương ứng `DbUpdateConcurrencyException` |
| `@Lock(PESSIMISTIC_WRITE)` | Không có API sẵn, phải dùng raw SQL với `FOR UPDATE` / hint `UPDLOCK` | |
| JPQL / Criteria API | LINQ to Entities | LINQ type-safe hơn nhiều; phía Java có Querydsl, jOOQ |
| `@Modifying @Query("update ...")` | `ExecuteUpdate()` / `ExecuteDelete()` (EF Core 7+) | Cả hai bỏ qua change tracker |
| Flyway / Liquibase | EF Migrations | EF sinh migration từ model; Flyway thường viết SQL tay |
| `ddl-auto=update` | `EnsureCreated()` | Đều không dùng ở production |
| Second-level cache của Hibernate | Không có sẵn (phải dùng thư viện ngoài) | |

Ba khác biệt dễ nhầm nhất với dev .NET:

**1. Không cần gọi `save()` để update.** Ở EF, bạn quen với việc sửa entity xong phải gọi `SaveChanges()`, không gọi là không có gì xảy ra. Ở Spring, entity managed được tự flush khi transaction commit. Điều ngược lại cũng đúng và nguy hiểm hơn: bạn lỡ sửa một entity "chỉ để tính toán tạm" trong method `@Transactional`, và thay đổi đó **sẽ bị ghi xuống DB** dù bạn không hề muốn.

**2. Lazy loading là mặc định với collection và ném exception ngoài transaction.** EF Core mặc định không bật lazy loading: không `Include` thì navigation là `null` hoặc collection rỗng, im lặng. JPA ngược lại: collection luôn lazy, và truy cập sau khi transaction đóng thì ném `LazyInitializationException`. Thêm nữa, Spring Boot bật OSIV mặc định nên lỗi này bị che đi lúc dev.

**3. `merge()` trả về object khác.** EF `Update(entity)` attach chính object bạn truyền vào, nên sửa tiếp trên object đó vẫn được ghi. JPA `merge()` copy state sang một bản managed rồi trả về bản đó; object ban đầu vẫn detached.

---

## Câu hỏi phỏng vấn thường gặp

### Cơ bản

**Q1. JPA, Hibernate và Spring Data JPA khác nhau thế nào?**
<details><summary>Đáp án</summary>

JPA là bản đặc tả (interface và annotation trong `jakarta.persistence`), Hibernate là implementation của đặc tả đó, còn Spring Data JPA là lớp repository chạy phía trên JPA.

Code bạn viết với `EntityManager`, `@Entity`, JPQL là code JPA. Nhưng JPA không có code chạy được; Hibernate mới là thứ làm việc thật: sinh SQL, dirty checking, cache, proxy lazy. Spring Data JPA sinh implementation cho interface repository lúc runtime (dựa trên `SimpleJpaRepository` và proxy), hỗ trợ derived query như `findByStatus`, phân trang, auditing. Xem Phần 1.

**Điểm cộng:** nói Spring Boot 3 dùng Hibernate 6 với package `jakarta.*`; biết dùng `em.unwrap(Session.class)` để gọi API riêng của Hibernate; và nhấn mạnh Spring Data không thay thế việc hiểu JPA: mọi vấn đề như N+1 hay lazy loading vẫn nằm ở tầng Hibernate.

</details>

**Q2. Các trạng thái của entity?**
<details><summary>Đáp án</summary>

Có bốn trạng thái: transient, managed, detached và removed.

- **Transient**: object vừa `new`, chưa được persistence context quản lý.
- **Managed**: đang được persistence context theo dõi; mọi thay đổi tự được lưu khi flush. Vào trạng thái này bằng `persist()`, `find()` hoặc query.
- **Detached**: từng được quản lý nhưng context đã đóng, bị `clear()` hoặc `detach()`. Sửa không được lưu.
- **Removed**: đã gọi `remove()` trên entity managed, sẽ bị DELETE khi flush.

Chuyển trạng thái: `persist()` đưa transient thành managed; kết thúc transaction, `detach()`, `clear()`, `close()` đưa managed thành detached; `merge()` nhận detached và trả về một bản managed; `remove()` đưa managed thành removed. Xem Phần 2.

**Điểm cộng:** nhấn mạnh `merge()` không làm object truyền vào trở thành managed, mà trả về một object khác.

</details>

**Q3. First-level cache là gì? Có tắt được không?**
<details><summary>Đáp án</summary>

First-level cache chính là persistence context, một identity map gắn với EntityManager. Nó luôn bật và không tắt được.

Gọi `find()` cùng id hai lần trong cùng một persistence context chỉ chạy SQL một lần và trả về cùng một object. Tuy nhiên câu query JPQL vẫn luôn chạy SQL; chỉ là với mỗi row trả về, nếu entity đã có trong context thì Hibernate dùng lại object cũ, không ghi đè những thay đổi đang có trong bộ nhớ. Xem Phần 3.2.

**Điểm cộng:** nói rõ trong Spring nó có phạm vi một transaction, và phân biệt với second-level cache (phạm vi SessionFactory, phải bật và cấu hình riêng).

</details>

**Q4. FetchType mặc định của các quan hệ?**
<details><summary>Đáp án</summary>

`@ManyToOne` và `@OneToOne` mặc định EAGER; `@OneToMany`, `@ManyToMany` và `@ElementCollection` mặc định LAZY.

Best practice là chuyển hết sang LAZY và fetch theo từng use case bằng JOIN FETCH, EntityGraph hoặc DTO. Lý do: EAGER là quyết định ở mức mapping, không tắt được khi query, nên gây N+1 ngầm và load thừa dữ liệu ở những chỗ không cần. Xem Phần 6.2.

**Điểm cộng:** giải thích cụ thể: với `@ManyToOne` EAGER, câu JPQL `select c from Comment c` không JOIN tới post, nên Hibernate phải bắn thêm một query cho mỗi post khác nhau.

</details>

**Q5. Tại sao update entity mà không gọi `save()` vẫn lưu vào DB?**
<details><summary>Đáp án</summary>

Vì entity đang ở trạng thái managed trong transaction, và khi commit Hibernate flush, dùng dirty checking để sinh UPDATE.

Khi load entity, Hibernate lưu một snapshot giá trị các field. Trước khi commit, nó so từng entity managed với snapshot, field nào khác thì sinh câu UPDATE. Bạn không cần gọi `save()`. Xem Phần 3.3.

**Điểm cộng:** nêu chi phí của dirty checking khi có nhiều entity và cách giảm (`readOnly = true`, DTO projection, `clear()` định kỳ); và nói rõ nếu entity đã detached (ngoài transaction) thì thay đổi không được lưu.

</details>

**Q6. `mappedBy` dùng để làm gì? Owning side là gì?**
<details><summary>Đáp án</summary>

Owning side là phía quản lý khoá ngoại trong quan hệ hai chiều; `mappedBy` đánh dấu phía còn lại là inverse side, mà Hibernate bỏ qua khi sinh SQL cho quan hệ.

Owning side là phía `@ManyToOne`, hoặc phía có `@JoinColumn`/`@JoinTable`. Phía kia khai báo `mappedBy = "<tên field ở owning side>"`. Hệ quả thực tế: nếu chỉ thêm comment vào `post.getComments()` mà không gọi `comment.setPost(post)`, cột `post_id` sẽ là NULL. Vì vậy luôn viết helper `addX`/`removeX` để đồng bộ hai phía. Xem Phần 5.2.

**Điểm cộng:** nhắc `@OneToMany` một chiều không có `mappedBy` sẽ sinh bảng trung gian hoặc thêm câu UPDATE.

</details>

**Q7. Cascade REMOVE khác orphanRemoval thế nào?**
<details><summary>Đáp án</summary>

`CascadeType.REMOVE` xoá children khi xoá parent; `orphanRemoval = true` xoá child khi nó bị gỡ khỏi parent, dù parent vẫn còn.

`orphanRemoval` áp dụng khi bạn remove child khỏi collection hoặc gán `null` cho quan hệ `@OneToOne`. Nó bao hàm luôn hành vi của REMOVE. Xem Phần 5.6.

**Điểm cộng:** cảnh báo không được thay collection bằng instance mới khi có `orphanRemoval` (lỗi "collection was no longer referenced"); không cascade REMOVE trên `@ManyToMany`; và xoá lượng lớn nên dùng bulk delete hoặc `ON DELETE CASCADE` thay vì cascade.

</details>

**Q8. `findById` khác `getReferenceById` thế nào?**
<details><summary>Đáp án</summary>

`findById` query ngay (hoặc lấy từ cache) và trả `Optional`; `getReferenceById` trả về một proxy chưa khởi tạo, không chạy query nào.

`getReferenceById` dùng khi bạn chỉ cần object để gán làm khoá ngoại, ví dụ tạo comment cho một post mà không cần đọc post. Nếu id không tồn tại, lỗi `EntityNotFoundException` chỉ xuất hiện khi truy cập field của proxy; truy cập ngoài session thì gặp `LazyInitializationException`. Xem Phần 4.5.

**Điểm cộng:** biết tên cũ `getOne()` và `getById()` đã deprecated.

</details>

### Trung cấp

**Q9. `LazyInitializationException` là gì và xử lý thế nào?**
<details><summary>Đáp án</summary>

Đó là lỗi khi truy cập proxy hoặc collection lazy sau khi persistence context đã đóng.

Cách xử lý đúng: fetch đủ dữ liệu trong transaction bằng JOIN FETCH hoặc EntityGraph, map sang DTO ngay trong service, hoặc gọi `Hibernate.initialize()`. Cách xử lý sai: chuyển sang EAGER, bật `enable_lazy_load_no_trans`, hoặc dựa vào OSIV. Xem Phần 6.4.

**Điểm cộng:** chỉ ra lỗi này rất hay gặp khi Jackson serialize entity trả thẳng từ controller, nên khuyến nghị không expose entity ra API; nhắc thêm vòng lặp vô hạn khi serialize quan hệ hai chiều.

</details>

**Q10. Open Session In View là gì, có nên dùng?**
<details><summary>Đáp án</summary>

OSIV giữ EntityManager mở suốt HTTP request để lazy loading chạy được ở controller hay view; Spring Boot bật mặc định, và nên tắt.

Lý do nên tắt: connection DB bị giữ suốt request, gây cạn pool khi tải cao; N+1 ẩn trong tầng view; query chạy ngoài transaction ở chế độ auto-commit; và trộn lẫn các tầng. Xem Phần 6.5.

**Điểm cộng:** kể một tình huống production: endpoint gọi API bên thứ ba mất 2 giây sau khi đã lazy load, nên mỗi request giữ connection 2 giây; pool 10 connection chỉ phục vụ được khoảng 5 request mỗi giây. Nhắc Spring Boot in WARN lúc khởi động nếu không cấu hình rõ `spring.jpa.open-in-view`.

</details>

**Q11. N+1 problem là gì? Có những cách giải nào?**
<details><summary>Đáp án</summary>

N+1 là một query lấy danh sách cha cộng N query lấy dữ liệu con, khi truy cập quan hệ lazy của từng phần tử (hoặc do `@ManyToOne` EAGER với JPQL).

Các cách giải: JOIN FETCH, `@EntityGraph`, `@BatchSize` hoặc `default_batch_fetch_size`, DTO projection, và `FetchMode.SUBSELECT` của Hibernate. Xem Phần 7.

**Điểm cộng:** phân tích trade-off: JOIN FETCH collection không phân trang được trong DB (cảnh báo HHH90003004), fetch nhiều bag gây `MultipleBagFetchException`, BatchSize vẫn còn 1 + N/size query nhưng an toàn với phân trang. Nêu được cách phát hiện: Hibernate statistics, datasource-proxy, test assert số query.

</details>

**Q12. `persist()` khác `merge()`? `save()` của Spring Data làm gì?**
<details><summary>Đáp án</summary>

`persist` biến chính object transient thành managed; `merge` copy state vào một object managed (load từ DB nếu cần) rồi trả về object đó. `save()` gọi `persist` nếu `isNew()` đúng, ngược lại gọi `merge`.

`isNew()` mặc định đúng khi id là null, hoặc version (kiểu wrapper) là null, hoặc theo logic của bạn nếu entity implement `Persistable`. Xem Phần 4.

**Điểm cộng:** chỉ ra bẫy ID tự gán: id đã có giá trị nên `save()` đi nhánh `merge`, sinh thêm SELECT trước mỗi INSERT; giải bằng `Persistable` hoặc `@Version`.

</details>

**Q13. Vì sao IDENTITY làm mất batch insert? Nên dùng gì?**
<details><summary>Đáp án</summary>

Vì persistence context cần id ngay khi entity thành managed, mà với IDENTITY id chỉ có sau khi INSERT, nên Hibernate phải INSERT ngay lập tức từng câu một.

Nên dùng SEQUENCE với pooled optimizer (`allocationSize` bằng `INCREMENT BY`, ví dụ 50) để vừa batch được vừa giảm số lần lấy id. Trên MySQL (không có sequence), dùng JDBC batch trực tiếp hoặc id sinh ở ứng dụng như UUIDv7, TSID. Xem Phần 9.3–9.4.

**Điểm cộng:** nêu đủ cấu hình `hibernate.jdbc.batch_size`, `order_inserts`, `rewriteBatchedStatements=true` (MySQL) hoặc `reWriteBatchedInserts=true` (PostgreSQL), và flush/clear định kỳ.

</details>

**Q14. Flush là gì? Khác commit thế nào? Khi nào flush tự động?**
<details><summary>Đáp án</summary>

Flush là đẩy các câu SQL tương ứng với thay đổi trong persistence context xuống DB; nó vẫn nằm trong transaction nên vẫn rollback được. Commit mới là kết thúc transaction.

Với `FlushModeType.AUTO`, flush xảy ra trước commit, trước câu JPQL có liên quan tới bảng đã sửa, và khi gọi `flush()` thủ công. Xem Phần 3.4.

**Điểm cộng:** nói về thứ tự ActionQueue (INSERT chạy trước DELETE), gây lỗi unique constraint khi xoá rồi thêm lại cùng key, nên cần flush thủ công.

</details>

**Q15. Optimistic locking hoạt động thế nào? Xử lý exception ra sao?**
<details><summary>Đáp án</summary>

Với `@Version`, câu UPDATE có thêm `where version = ?` và tăng version; nếu 0 row bị ảnh hưởng thì ném `OptimisticLockException`, Spring dịch thành `ObjectOptimisticLockingFailureException`.

Cách xử lý: retry toàn bộ transaction (đặt retry ở bean bên ngoài) hoặc trả 409 Conflict cho client. Với REST, version được gửi qua DTO hoặc ETag (`If-Match`) để chống lost update giữa các request. Xem Phần 10.2.

**Điểm cộng:** giải thích vì sao retry trong cùng transaction là vô nghĩa (vẫn cầm entity version cũ, transaction đã bị đánh dấu rollback).

</details>

**Q16. Tại sao không nên dùng Lombok `@Data` cho entity?**
<details><summary>Đáp án</summary>

Vì `@Data` sinh equals, hashCode và toString dùng mọi field, kể cả quan hệ, gây ra nhiều lỗi khó chịu.

Cụ thể: chạm vào collection lazy nên trigger lazy load hoặc `LazyInitializationException`; quan hệ hai chiều gây `StackOverflowError`; hashCode thay đổi khi id được gán làm hỏng `HashSet`. Nên dùng `@Getter`/`@Setter` và tự viết equals/hashCode theo business key, hoặc theo id kèm hashCode hằng số. Xem Phần 11.

**Điểm cộng:** nhắc thêm `toString()` cũng gây vòng lặp tương tự và có thể vô tình load dữ liệu khi log.

</details>

**Q17. `@Transactional(readOnly = true)` có tác dụng gì với Hibernate?**
<details><summary>Đáp án</summary>

Spring đặt Session sang flush mode MANUAL và đánh dấu read-only, nên Hibernate không dirty checking và có thể không giữ snapshot, giảm bộ nhớ và CPU.

Ngoài ra, connection JDBC có thể được gọi `setReadOnly(true)`, một số DB hoặc driver tận dụng để tối ưu, và có thể dùng để định tuyến sang replica khi dùng `AbstractRoutingDataSource`. Xem Phần 3.3.

**Điểm cộng:** nói rõ `readOnly` là gợi ý tối ưu, không phải cơ chế bảo mật: nó không đảm bảo chặn được câu UPDATE viết tay ở mức DB với mọi DB.

</details>

### Senior

**Q18. Màn hình danh sách đơn hàng phân trang, mỗi đơn hiển thị khách hàng và các item. Thiết kế query thế nào?**
<details><summary>Đáp án</summary>

Khách hàng (`@ManyToOne`) có thể JOIN FETCH cùng phân trang bình thường; còn items (collection) thì không được JOIN FETCH cùng `Pageable`, phải tách thành hai bước.

- **Khách hàng**: JOIN FETCH hoặc EntityGraph, vì mỗi đơn chỉ có một khách hàng nên số row không tăng, phân trang vẫn đúng.
- **Items**: (1) query lấy id theo trang: `select o.id from Order o where ... order by ...` với `Pageable`; (2) `select o from Order o join fetch o.customer left join fetch o.items where o.id in :ids`, rồi sắp xếp lại theo thứ tự id. Hoặc đơn giản hơn: dùng `@BatchSize` trên items.
- **Nếu chỉ để hiển thị**: dùng DTO projection, query 1 lấy order kèm thông tin khách hàng, query 2 lấy items theo danh sách order id, rồi ghép trong Java.
- **Count**: query đếm riêng để tính tổng số trang, hoặc dùng `Slice`/keyset pagination nếu bảng lớn.

**Điểm cộng:** nhắc cảnh báo HHH90003004 (phân trang trong RAM) và tuỳ chọn `fail_on_pagination_over_collection_fetch`.

</details>

**Q19. Import 1 triệu bản ghi bằng JPA bị chậm và OOM. Bạn tối ưu thế nào?**
<details><summary>Đáp án</summary>

Chậm thường do không batch được; OOM do persistence context phình to. Cần sửa cả hai, và nếu vẫn chưa đủ thì bỏ JPA cho đường này.

1. **ID**: chuyển từ IDENTITY sang SEQUENCE pooled (hoặc id sinh ở ứng dụng) để batch được.
2. **Batch**: bật `jdbc.batch_size`, `order_inserts`, và tham số rewrite batch của driver.
3. **Bộ nhớ**: `flush()` rồi `clear()` mỗi N bản ghi, để persistence context không phình và dirty checking không chậm dần.
4. **Transaction**: chia thành nhiều transaction nhỏ (chunk) để không giữ một transaction và undo log khổng lồ; có cơ chế chạy tiếp từ chỗ dừng nếu lỗi.
5. **ID tự gán**: implement `Persistable` để tránh `merge` sinh SELECT thừa.
6. **Nếu vẫn chậm**: dùng `JdbcTemplate.batchUpdate`, `COPY` (PostgreSQL), `LOAD DATA` (MySQL), hoặc Spring Batch.
7. **Khác**: tắt L2 cache cho luồng batch; cân nhắc tạm bỏ index phụ khi load khối lượng rất lớn.

**Điểm cộng:** đo bằng Hibernate statistics trước và sau khi tối ưu; biết `StatelessSession` của Hibernate (không persistence context, không cascade, không dirty checking) dành riêng cho batch.

</details>

**Q20. Hai user cùng sửa một sản phẩm, user B ghi đè thay đổi của user A mà không biết. Giải quyết thế nào?**
<details><summary>Đáp án</summary>

Đây là lost update qua hai request khác nhau; transaction DB không chống được vì mỗi request là một transaction riêng. Giải bằng optimistic locking với version đi theo request.

Thêm `@Version`, trả version cho client khi GET (trong DTO hoặc header `ETag`), client gửi lại khi PUT (trong DTO hoặc header `If-Match`), server so sánh. Nếu lệch thì trả 409 Conflict hoặc 412 Precondition Failed, và UI hiển thị "dữ liệu đã thay đổi, vui lòng tải lại". Pessimistic lock không dùng được ở đây vì không thể giữ lock qua nhiều request. Xem Phần 10.2.

**Điểm cộng:** liên hệ chuẩn HTTP: `ETag` với `If-Match` và mã 412 chính là cơ chế conditional request được thiết kế cho việc này.

</details>

**Q21. Giảm tồn kho trong flash sale với hàng nghìn request/giây vào cùng một sản phẩm. JPA xử lý thế nào?**
<details><summary>Đáp án</summary>

Optimistic và pessimistic locking đều không phù hợp ở mức tải này; nên dùng atomic conditional update, và ở quy mô lớn hơn thì chuyển tồn kho sang Redis.

- **Optimistic lock**: xung đột liên tục, gây "bão retry" và tỉ lệ thất bại cao.
- **Pessimistic `FOR UPDATE`**: đúng, nhưng tuần tự hoá mọi request, connection phải chờ lock nên pool cạn.
- **Tốt hơn**: `update product set stock = stock - :q where id = :id and stock >= :q`, rồi kiểm tra số row bị ảnh hưởng bằng 1. Chỉ một câu SQL, thời gian giữ lock ngắn nhất.
- **Quy mô lớn hơn**: giữ tồn kho trong Redis (`DECRBY` hoặc Lua script) rồi đồng bộ về DB bất đồng bộ qua queue; hoặc chia tồn kho thành nhiều "bucket" (sharded counter) để giảm tranh chấp trên một row.

**Điểm cộng:** nói rõ trade-off giữa tính nhất quán và throughput, và sự cần thiết của cơ chế đối soát (reconcile) giữa Redis và DB.

</details>

**Q22. Khi nào bạn *không* dùng JPA?**
<details><summary>Đáp án</summary>

Khi cần kiểm soát SQL hoàn toàn hoặc xử lý khối lượng lớn, thay vì cần change tracking cho domain phức tạp.

- Báo cáo, analytics với query phức tạp (window function, CTE): dùng native SQL, jOOQ, `JdbcTemplate`.
- Batch ETL khối lượng lớn: dùng JDBC batch hoặc công cụ bulk load của DB.
- Domain đơn giản dạng CRUD bảng phẳng, cần kiểm soát SQL: Spring Data JDBC hoặc MyBatis.
- Hệ thống cần hiệu năng dễ dự đoán mà team chưa có kinh nghiệm Hibernate.

JPA mạnh ở domain có aggregate phức tạp, cần change tracking, optimistic locking, cascade. Thực tế hay kết hợp: JPA cho phía ghi (command), DTO hoặc SQL cho phía đọc (query), giống một dạng CQRS nhẹ.

**Điểm cộng:** cho thấy bạn chọn công cụ theo use case chứ không theo thói quen, và biết các công cụ này có thể dùng chung trong một ứng dụng.

</details>

**Q23. Thiết kế equals/hashCode cho entity như thế nào để an toàn với Set, proxy và lifecycle?**
<details><summary>Đáp án</summary>

Ưu tiên business key bất biến (`@NaturalId`); nếu không có thì equals so id khi id khác null, còn hashCode trả hằng số theo class.

Dùng `instanceof` (không dùng `getClass() !=`) và getter để làm việc đúng với proxy. Một lựa chọn khác là gán UUID ngay khi tạo object để id bất biến từ đầu. Không dùng field có thể thay đổi hoặc collection trong equals/hashCode. Xem Phần 11.

**Điểm cộng:** giải thích được vì sao hashCode dựa trên id auto-generated làm "mất" phần tử trong `HashSet` sau khi persist.

</details>

**Q24. Bạn gặp lỗi `could not execute statement; constraint [uk_xxx]` khi xoá rồi thêm lại item cùng mã trong một transaction. Vì sao?**
<details><summary>Đáp án</summary>

Vì Hibernate flush theo thứ tự cố định của ActionQueue: INSERT chạy trước DELETE, bất kể bạn gọi method theo thứ tự nào.

Row mới được INSERT khi row cũ chưa bị xoá, nên vi phạm unique constraint. Cách sửa: gọi `em.flush()` ngay sau khi remove để ép DELETE chạy trước, hoặc cập nhật row cũ thay vì xoá rồi thêm. Xem Phần 3.4.

**Điểm cộng:** biết thứ tự đầy đủ: INSERT, UPDATE, xoá phần tử collection, thêm phần tử collection, rồi mới DELETE.

</details>

**Q25. Second-level cache trong hệ thống nhiều instance có vấn đề gì?**
<details><summary>Đáp án</summary>

Nếu dùng cache local ở mỗi node, node này cập nhật thì node kia vẫn trả dữ liệu cũ.

Cần provider phân tán hoặc có cơ chế invalidation giữa các node (Hazelcast, Infinispan, Redis qua Redisson), đổi lại là phức tạp hơn và thêm độ trễ mạng. Ngoài ra, dữ liệu bị hệ thống khác sửa thẳng vào DB sẽ không được invalidate. Vì vậy chỉ dùng L2 cho dữ liệu đọc nhiều ít đổi; phần còn lại cache ở tầng service với TTL rõ ràng. Xem Phần 8.4.

**Điểm cộng:** nhắc query cache bị invalidate mỗi khi bảng liên quan thay đổi, nên gần như vô dụng với bảng hay ghi.

</details>

**Q26. Hibernate 6 có gì khác Hibernate 5 đáng chú ý?**
<details><summary>Đáp án</summary>

Thay đổi lớn nhất là package `jakarta.persistence` (JPA 3.x) và engine truy vấn mới; ngoài ra có vài thay đổi mặc định cần chú ý khi migrate.

- Package `jakarta.persistence` (JPA 3.x).
- Engine SQM mới cho HQL và Criteria; tự loại trùng entity gốc khi join fetch, không cần `distinct`.
- `GenerationType.AUTO` dùng sequence riêng cho mỗi entity (`<entity>_SEQ`) thay vì `hibernate_sequence` chung. Cần chú ý khi migrate DB đang chạy.
- Type system mới: `@JdbcTypeCode`, `@JavaType` thay cho `@Type`/`@TypeDef` cũ; hỗ trợ JSON native.
- `@Where` được thay bằng `@SQLRestriction` (từ 6.3).
- Hỗ trợ record làm `@Embeddable` (từ 6.2).

**Điểm cộng:** kể được một vấn đề thực tế khi nâng cấp, ví dụ thay đổi naming của sequence làm id sinh ra bị trùng nếu không cấu hình lại.

</details>

---

## Bẫy thường gặp & câu hỏi follow-up

**1. "Tôi gọi `save()` để update entity."**
- (a) Câu trả lời sai hay gặp: "Muốn cập nhật thì phải gọi `repository.save(entity)`."
- (b) Vì sao sai: entity load trong transaction đang managed, dirty checking tự sinh UPDATE khi commit. Interviewer sẽ hỏi tiếp: "Nếu entity đang managed thì sao?"
- (c) Trả lời đúng: "Với entity managed thì không cần `save()`, commit sẽ flush và UPDATE. `save()` chỉ cần cho entity mới hoặc detached."

**2. Nói EAGER giải quyết `LazyInitializationException`.**
- (a) Sai: "Chuyển sang `FetchType.EAGER` là hết lỗi."
- (b) Vì sao sai: EAGER áp dụng toàn cục, không tắt được khi query, gây N+1 và load thừa. Interviewer sẽ hỏi ngay về N+1.
- (c) Đúng: "Giữ LAZY, fetch đủ trong transaction bằng JOIN FETCH/EntityGraph, hoặc map sang DTO trong service."

**3. Không biết Spring Boot bật OSIV mặc định.**
- (a) Sai: "Spring Boot không bật gì đặc biệt, lazy loading ở controller chạy được là bình thường."
- (b) Vì sao sai: nó chạy được chính nhờ OSIV bật mặc định. Câu hỏi tiếp theo sẽ là "connection được giữ bao lâu?"
- (c) Đúng: "`spring.jpa.open-in-view` mặc định true; nó giữ EntityManager và connection suốt request. Tôi tắt nó để tránh cạn pool và N+1 ẩn."

**4. Nghĩ `@Transactional` trên private method hoặc khi gọi nội bộ vẫn có tác dụng.**
- (a) Sai: "Đánh `@Transactional` là method chạy trong transaction."
- (b) Vì sao sai: `@Transactional` hoạt động qua proxy; private method hoặc lời gọi `this.method()` không đi qua proxy, nên không có transaction, entity bị detached và lazy loading thất bại.
- (c) Đúng: "Chỉ có tác dụng khi lời gọi đi từ bên ngoài qua proxy; gọi nội bộ thì tách bean hoặc dùng `TransactionTemplate`." Xem `04-spring-core/02-aop-proxy-transaction.md`.

**5. Nghĩ JOIN FETCH kèm `Pageable` phân trang trong DB.**
- (a) Sai: "Thêm `Pageable` là có `LIMIT` trong SQL."
- (b) Vì sao sai: với collection fetch, Hibernate load toàn bộ rồi cắt trong RAM (HHH90003004).
- (c) Đúng: "Query id theo trang trước, rồi JOIN FETCH theo danh sách id; hoặc dùng `@BatchSize`."

**6. Dùng `List` cho `@ManyToMany`.**
- (a) Sai: "List hay Set như nhau."
- (b) Vì sao sai: `List` là bag; xoá một phần tử khiến Hibernate xoá rồi chèn lại toàn bộ row của owner trong bảng nối.
- (c) Đúng: "Dùng `Set` để Hibernate chỉ DELETE đúng row cần xoá."

**7. Chỉ thêm vào collection ở inverse side.**
- (a) Sai: "`post.getComments().add(c)` là đủ."
- (b) Vì sao sai: Hibernate chỉ nhìn owning side (`comment.post`), nên FK bị NULL.
- (c) Đúng: "Dùng helper method đồng bộ cả hai phía."

**8. Bulk update rồi đọc entity trong cùng transaction.**
- (a) Sai: "Sau câu `update` thì đọc lại entity sẽ thấy giá trị mới."
- (b) Vì sao sai: bulk update bỏ qua persistence context; entity đã load vẫn giữ giá trị cũ.
- (c) Đúng: "Dùng `@Modifying(clearAutomatically = true)` hoặc clear/refresh trước khi đọc lại."

**9. `hashCode` dựa trên id auto-generated.**
- (a) Sai: "hashCode theo id là chuẩn nhất."
- (b) Vì sao sai: id đổi từ null sang có giá trị sau persist, phần tử bị "mất" trong `HashSet`.
- (c) Đúng: "Dùng business key bất biến, hoặc equals theo id kèm hashCode hằng số."

**10. Đặt `CascadeType.ALL` trên `@ManyToOne`.**
- (a) Sai: "Cascade ALL cho tiện."
- (b) Vì sao sai: xoá một comment sẽ cascade xoá luôn post cha.
- (c) Đúng: "Cascade chỉ đặt trên phía cha (`@OneToMany` của aggregate root)."

**11. Gọi `em.merge(detached)` rồi tiếp tục sửa `detached`.**
- (a) Sai: "Sau merge, object đó được quản lý rồi."
- (b) Vì sao sai: `merge` trả về một object managed khác; object truyền vào vẫn detached.
- (c) Đúng: "Luôn dùng giá trị trả về: `entity = em.merge(entity)`."

**12. Tin rằng `readOnly = true` chặn được mọi thao tác ghi.**
- (a) Sai: "Đánh `readOnly` thì không ai ghi được."
- (b) Vì sao sai: nó chỉ là gợi ý tối ưu (tắt flush, bỏ snapshot), không phải cơ chế bảo mật.
- (c) Đúng: "`readOnly` để tối ưu hiệu năng; muốn chặn ghi thì dùng quyền DB hoặc user DB chỉ đọc."

**13. Retry optimistic lock trong cùng transaction.**
- (a) Sai: "Bắt `OptimisticLockException` rồi thử lại ngay trong method."
- (b) Vì sao sai: vẫn cầm entity version cũ, và transaction đã bị đánh dấu rollback, nên luôn fail.
- (c) Đúng: "Retry ở bean bên ngoài, mỗi lần retry là một transaction mới, load lại entity."

**Các follow-up hay gặp:**

- *"Làm sao biết một endpoint đang bị N+1 trên production?"* Trả lời: dùng APM xem số câu SQL mỗi request, log slow query, metrics số statement, Hibernate statistics.
- *"Proxy của Hibernate được tạo bằng gì? Vì sao entity không được `final`?"* Trả lời: Hibernate dùng ByteBuddy tạo class con lúc runtime; class hoặc method `final` không override được nên proxy không hoạt động.

---

## Bài tập thực hành

1. **Quan sát lifecycle**: viết một `@DataJpaTest` persist entity, detach, sửa, rồi merge. Bật `logging.level.org.hibernate.SQL=DEBUG` và `logging.level.org.hibernate.orm.jdbc.bind=TRACE` để xem SQL kèm tham số. Kiểm chứng `merge()` trả về instance khác bằng `assertNotSame`.
2. **Tái hiện N+1**: tạo `Post`–`Comment` với 20 post. Gọi `findAll()` rồi truy cập comments, đếm số câu SQL (bật `hibernate.generate_statistics`). Sửa lần lượt bằng JOIN FETCH, `@EntityGraph`, `default_batch_fetch_size=10`, DTO projection, và so sánh số query của từng cách.
3. **OSIV**: bật rồi tắt `spring.jpa.open-in-view`, viết controller trả entity có collection lazy, quan sát `LazyInitializationException`. Đặt `spring.datasource.hikari.maximum-pool-size=2`, thêm `Thread.sleep` trong controller sau khi lazy load, bắn 10 request song song và quan sát lỗi pool timeout.
4. **Batch insert**: insert 10.000 entity với IDENTITY, rồi với SEQUENCE (`allocationSize` 50) kèm `jdbc.batch_size=50`; đo thời gian trên PostgreSQL chạy bằng Testcontainers.
5. **Optimistic locking**: cho hai thread cùng load một `Account` có `@Version`, cùng sửa và commit; bắt `ObjectOptimisticLockingFailureException`, rồi thêm retry bằng Spring Retry.
6. **Unique constraint và ActionQueue**: tạo bảng có cột `code` unique; trong một transaction remove item có code "A" rồi persist item mới cũng code "A"; quan sát lỗi, sau đó sửa bằng `flush()`.

---

## Tài liệu tham khảo

- Hibernate ORM Documentation (User Guide) – https://hibernate.org/orm/documentation/
- Jakarta Persistence Specification – https://jakarta.ee/specifications/persistence/
- Spring Data JPA Reference – https://docs.spring.io/spring-data/jpa/reference/
- Spring Boot Reference (Data/SQL) – https://docs.spring.io/spring-boot/
- Vlad Mihalcea, *High-Performance Java Persistence* (sách) và blog https://vladmihalcea.com/
- Christian Bauer, Gavin King, Gary Gregory, *Java Persistence with Hibernate* (2nd ed.)
- Thorben Janssen – https://thorben-janssen.com/
- EF Core docs (để đối chiếu) – https://learn.microsoft.com/ef/core/
