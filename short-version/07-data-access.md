# Data Access (JPA, Hibernate, Spring Data, SQL) — bản rút gọn

> Đọc trong khoảng 70–80 phút. Bản đầy đủ: [JPA & Hibernate](../07-data-access/01-jpa-hibernate.md), [Spring Data, SQL & Database](../07-data-access/02-spring-data-sql-database.md). Code chạy thử: [07-data-access/examples](../07-data-access/examples/README.md).

Đây là mảng bị hỏi sâu nhất ở vòng senior, vì lỗi data access là lỗi production đắt nhất: N+1 làm trang chậm dần theo dữ liệu, lazy loading nổ exception, lost update làm mất tiền, pool cạn làm cả app treo. Gần như mọi câu hỏi JPA đều quy về **một khái niệm trung tâm là persistence context**, nên file này bắt đầu từ đó.

Mọi lệnh "Chạy thử" bên dưới chạy từ thư mục gốc repo, dạng `mvn -q -f 07-data-access/examples/pom.xml test -Dtest=<TênTest>`; test bật log SQL nên bạn thấy từng câu lệnh.

## Mục lục

- [1. JPA, Hibernate và Spring Data JPA](#1-jpa-hibernate-và-spring-data-jpa)
- [2. Persistence context và bốn trạng thái entity](#2-persistence-context-và-bốn-trạng-thái-entity)
- [3. Dirty checking và flush](#3-dirty-checking-và-flush)
- [4. save(): persist hay merge](#4-save-persist-hay-merge)
- [5. Lazy, Eager và LazyInitializationException](#5-lazy-eager-và-lazyinitializationexception)
- [6. Open Session In View](#6-open-session-in-view)
- [7. N+1 problem và cách sửa](#7-n1-problem-và-cách-sửa)
- [8. ID generation và batch insert](#8-id-generation-và-batch-insert)
- [9. Optimistic vs pessimistic locking](#9-optimistic-vs-pessimistic-locking)
- [10. Transaction isolation và các hiện tượng đọc](#10-transaction-isolation-và-các-hiện-tượng-đọc)
- [11. Spring Data repository, derived query, @Query](#11-spring-data-repository-derived-query-query)
- [12. Projection](#12-projection)
- [13. Pagination: Page, Slice và keyset](#13-pagination-page-slice-và-keyset)
- [14. Index](#14-index)
- [15. Connection pool (HikariCP)](#15-connection-pool-hikaricp)
- [Câu hỏi phỏng vấn hay gặp nhất](#câu-hỏi-phỏng-vấn-hay-gặp-nhất)
- [Bẫy kinh điển (tóm tắt)](#bẫy-kinh-điển-tóm-tắt)
- [Checklist trước buổi phỏng vấn](#checklist-trước-buổi-phỏng-vấn)

---

## 1. JPA, Hibernate và Spring Data JPA

Khi nói "dùng JPA", thực ra bạn đang dùng ba tầng chồng lên nhau, và interviewer hay hỏi để xem bạn có phân biệt được không:

- **JPA (Jakarta Persistence)** là một **bản đặc tả**: chỉ gồm interface và annotation (`@Entity`, `EntityManager`, ngôn ngữ truy vấn **JPQL** viết trên tên class/field thay vì tên bảng/cột). Bản thân nó không có code chạy. Từ Boot 3, package là `jakarta.persistence` thay vì `javax.persistence`.
- **Hibernate** là **implementation** phổ biến nhất của JPA, làm toàn bộ việc thật: sinh SQL, theo dõi thay đổi, cache, tạo proxy cho lazy loading, gom batch. Boot 3 dùng Hibernate 6.
- **Spring Data JPA** là lớp **repository** nằm trên JPA: bạn chỉ khai báo interface `OrderRepository extends JpaRepository<Order, Long>`, Spring tự tạo implementation lúc runtime.

Khi gặp N+1 hay lazy loading lỗi, đổi cách gọi repository không giúp gì; bạn phải hiểu tầng Hibernate.

Hai object cần phân biệt: **`EntityManagerFactory`** nặng, thread-safe, tạo một lần cho cả app; **`EntityManager`** nhẹ, **không thread-safe**, đại diện một đơn vị công việc (thường là một transaction). Vậy sao inject `EntityManager` vào singleton bean mà 100 request song song vẫn không lỗi? Vì thứ được inject là một **proxy dùng chung**: mỗi lời gọi, proxy tra `ThreadLocal` để tìm EntityManager thật gắn với transaction của thread hiện tại.

> 💡 Liên hệ .NET: `EntityManager` tương đương `DbContext` của EF Core: đều là Unit of Work kèm identity map và đều không thread-safe.

**Trả lời phỏng vấn:** *"JPA là bản đặc tả trong jakarta.persistence, chỉ gồm interface và annotation. Hibernate là implementation làm việc thật: sinh SQL, dirty checking, cache, proxy lazy. Spring Data JPA là lớp repository phía trên, sinh implementation cho interface lúc runtime. EntityManagerFactory nặng và thread-safe; EntityManager nhẹ, không thread-safe, gắn với một transaction, và cái inject trong Spring là proxy tìm EntityManager thật qua ThreadLocal."*

📖 Chi tiết: [Phần 1 của bản full](../07-data-access/01-jpa-hibernate.md#phần-1-jpa-vs-hibernate-vs-spring-data-jpa)

---

## 2. Persistence context và bốn trạng thái entity

Dev mới dùng JPA hay thấy hiện tượng "khó hiểu": cùng gọi `order.setStatus(PAID)`, có lúc tự lưu xuống DB dù không gọi `save()`, có lúc chẳng có gì xảy ra. Lời giải là **persistence context**.

**Persistence context** về bản chất là một `Map<(class, id), entity>` gắn với một `EntityManager`, gọi là **identity map**. Từ cái map đơn giản này có bốn tính năng:
1. **Identity guarantee**: trong một persistence context, một row DB chỉ ứng với **đúng một** object Java; `find` hai lần cùng id trả về cùng object.
2. **First-level cache**: `find` lần hai cùng id không bắn SQL. Luôn bật, không tắt được. Lưu ý chỉ `find` theo id mới hưởng cache này; một câu JPQL **luôn chạy SQL**.
3. **Change tracking**: khi load entity, Hibernate lưu thêm một **snapshot** (bản sao giá trị các field) để so sánh sau này.
4. **Write-behind**: thay đổi không ghi ngay mà được gom lại tới lúc **flush**.

Trong Spring, persistence context mặc định sống **theo transaction**: mở khi transaction bắt đầu, đóng khi commit/rollback.

Một entity luôn ở một trong **bốn trạng thái**, và hành vi khi bạn sửa nó phụ thuộc vào trạng thái:

| Trạng thái | Là gì | Sửa field có tự lưu? |
|---|---|---|
| **Transient** | Vừa `new`, chưa nằm trong persistence context | Không |
| **Managed** | Nằm trong persistence context (sau `persist()` hoặc load từ DB) | **Có**, nhờ dirty checking |
| **Detached** | Từng managed nhưng context đã đóng, bị `clear()` hoặc `detach()` | Không, phải `merge()` |
| **Removed** | Đã gọi `remove()`, sẽ DELETE khi flush | Không áp dụng |

> ⚠️ Bẫy: `merge(detached)` **không** biến chính object truyền vào thành managed. Nó copy state sang một bản managed **khác** và trả về bản đó. Sửa tiếp trên biến cũ là sửa object không ai theo dõi: luôn dùng `entity = em.merge(entity)`.

> 💡 Liên hệ .NET: persistence context chính là `ChangeTracker` của EF Core. Khác biệt lớn: EF chỉ ghi khi bạn gọi `SaveChanges()`, còn JPA **tự flush khi commit**.

**Trả lời phỏng vấn:** *"Persistence context là identity map gắn với EntityManager, sống theo transaction trong Spring. Nó cho first-level cache, đảm bảo mỗi row một object, và giữ snapshot để dirty checking. Entity có bốn trạng thái: transient chưa được quản lý; managed thì mọi thay đổi tự lưu khi flush; detached là context đã đóng, sửa không được lưu trừ khi merge; removed sẽ DELETE khi flush. Điểm hay nhầm là merge trả về một bản managed khác, object truyền vào vẫn detached."*

▶ Chạy thử: `mvn -q -f 07-data-access/examples/pom.xml test -Dtest=PersistenceContextTest` — thấy first-level cache không bắn SQL lần hai, và detached/merge.

📖 Chi tiết: [Phần 2](../07-data-access/01-jpa-hibernate.md#phần-2-entity-lifecycle) và [Phần 3 của bản full](../07-data-access/01-jpa-hibernate.md#phần-3-persistence-context-first-level-cache-dirty-checking-flush)

---

## 3. Dirty checking và flush

Đoạn code quen thuộc này lưu được xuống DB dù không gọi `save()`:

```java
@Transactional
public void markPaid(Long orderId) {
    Order o = orderRepository.findById(orderId).orElseThrow();
    o.setStatus(OrderStatus.PAID);
    // không gọi save() — commit vẫn sinh UPDATE
}
```

Cơ chế, gọi là **dirty checking**:
1. Transaction bắt đầu, persistence context rỗng được tạo.
2. `findById` chạy SELECT, đặt `Order` vào map **và lưu snapshot** `{status=NEW, ...}`.
3. `setStatus(PAID)` chỉ đổi field Java; snapshot vẫn là `NEW`.
4. Trước khi commit, Hibernate **flush**: duyệt **mọi** entity managed, so từng field với snapshot.
5. Thấy `status` khác, Hibernate sinh `UPDATE orders set ... where id=?` rồi commit.

**Flush** là đẩy các câu INSERT/UPDATE/DELETE đang chờ xuống DB, **nhưng chưa commit**: transaction vẫn mở và vẫn rollback được. Ở chế độ mặc định (`AUTO`), flush xảy ra **trước khi commit**, **trước một câu query có thể bị ảnh hưởng** bởi thay đổi chưa flush (để `count` không thiếu đơn vừa tạo), và khi bạn gọi `flush()` thủ công.

Hệ quả production cần biết:
- **Load nhiều entity thì flush chậm và tốn bộ nhớ**: 10.000 entity là 10.000 snapshot phải so. Job lớn phải `flush()` rồi `clear()` định kỳ (ví dụ mỗi 50 bản ghi) để persistence context không phình tới OOM.
- **Use case chỉ đọc dùng `@Transactional(readOnly = true)`**: Spring đặt Hibernate sang không tự flush và có thể bỏ lưu snapshot, nên tiết kiệm bộ nhớ và bỏ hẳn dirty checking. Nó là tối ưu hiệu năng, **không phải** cơ chế chặn ghi.
- **Thứ tự SQL khi flush không theo thứ tự bạn gọi method**: Hibernate chạy INSERT, rồi UPDATE, rồi mới DELETE. Vì thế "xoá coupon mã X rồi thêm coupon mới cũng mã X" trong cùng transaction sẽ lỗi unique constraint (INSERT chạy trước DELETE). Cách sửa: gọi `flush()` ngay sau khi xoá, hoặc tốt hơn là cập nhật row cũ.

> ⚠️ Bẫy: **bulk update** bằng `@Modifying @Query("update ...")` đi thẳng xuống DB, **bỏ qua persistence context**: entity đã load vẫn giữ giá trị cũ, `@Version` không tăng, `@PreUpdate` và auditing không chạy. Dùng `@Modifying(clearAutomatically = true)` để lần đọc sau phải load lại.

**Trả lời phỏng vấn:** *"Khi load entity, Hibernate lưu snapshot. Lúc flush, nó so từng entity managed với snapshot và sinh UPDATE cho cái bị đổi, nên với entity managed không cần gọi save. Flush chỉ đẩy SQL xuống, chưa commit; mặc định xảy ra trước commit và trước query liên quan. Use case chỉ đọc tôi dùng readOnly để bỏ dirty checking. Thứ tự SQL khi flush là INSERT, UPDATE rồi DELETE, nên xoá rồi thêm cùng unique key phải flush thủ công."*

▶ Chạy thử: `mvn -q -f 07-data-access/examples/pom.xml test -Dtest=PersistenceContextTest` — sửa field không gọi `save()` vẫn ra UPDATE; `readOnly` không flush; bulk update làm entity đã load bị "cũ".

📖 Chi tiết: [Phần 3 của bản full](../07-data-access/01-jpa-hibernate.md#phần-3-persistence-context-first-level-cache-dirty-checking-flush)

---

## 4. save(): persist hay merge

JPA có hai method lưu với hành vi rất khác nhau:
- **`persist(entity)`** cho entity **mới**: lấy chính object truyền vào đặt vào persistence context, trả `void`. Truyền entity detached vào sẽ lỗi "detached entity passed to persist".
- **`merge(entity)`** cho entity **detached** (ví dụ dựng từ JSON request): tìm bản managed cùng id, nếu chưa có thì **SELECT** từ DB, copy state sang bản đó, trả về bản managed.

Spring Data chỉ có `save()`, và nó tự chọn: nếu `isNew()` đúng thì `persist`, ngược lại thì `merge`. Mặc định, entity được coi là mới khi **field `@Version` là null**, hoặc (nếu không có version) khi **id là null**.

Hai hệ quả:
- `save()` có thể trả object khác, nên luôn dùng `order = repo.save(order)`. Với entity đang managed, gọi `save()` là thừa.
- **Bẫy ID tự gán** (UUID sinh ở Java, mã hoá đơn): entity mới đã có id, Spring Data tưởng là entity cũ nên gọi `merge`, tốn thêm một SELECT cho mỗi lần lưu. Import một triệu bản ghi là một triệu SELECT thừa. Sửa bằng cách thêm `@Version` hoặc implement `Persistable` để tự trả lời `isNew()`.

Cuối cùng, **`findById`** chạy SELECT ngay (hoặc lấy từ first-level cache), còn **`getReferenceById`** không query gì, chỉ trả **proxy** biết mỗi id. Dùng nó khi chỉ cần gán khoá ngoại: `new Comment(text, postRepository.getReferenceById(postId))` chỉ INSERT comment, không SELECT post.

**Trả lời phỏng vấn:** *"persist biến chính object mới thành managed; merge copy state của object detached vào một bản managed, có thể SELECT trước, và trả về bản đó. save() của Spring Data gọi persist nếu isNew, tức version hoặc id là null, ngược lại gọi merge. Vì vậy với ID tự gán, mỗi lần save entity mới tốn thêm một SELECT; tôi sửa bằng Persistable hoặc @Version."*

▶ Chạy thử: `mvn -q -f 07-data-access/examples/pom.xml test -Dtest=LazyLoadingTest` — thấy `getReferenceById` trả về class proxy `Account$HibernateProxy...` thay vì `Account`.

📖 Chi tiết: [Phần 4 của bản full](../07-data-access/01-jpa-hibernate.md#phần-4-persist-vs-merge-save-của-spring-data)

---

## 5. Lazy, Eager và LazyInitializationException

Khi load một `Order`, có nên load luôn `Customer` và 500 `OrderItem` không? **FetchType** quyết định: **EAGER** load quan hệ ngay cùng entity chính; **LAZY** chỉ load khi code thực sự truy cập.

Mặc định theo JPA (phải thuộc lòng): quan hệ kết thúc bằng **"One"** (`@ManyToOne`, `@OneToOne`) là **EAGER**; kết thúc bằng **"Many"** (`@OneToMany`, `@ManyToMany`) là **LAZY**.

**Best practice là đặt mọi quan hệ về LAZY** rồi chủ động fetch theo từng use case. Lý do: EAGER là quyết định ở mức mapping, áp dụng cho mọi nơi load entity và **không tắt được khi query**. Tệ hơn, chạy JPQL `select c from Comment c` với `@ManyToOne Post post` để EAGER sẽ bắn thêm một query cho mỗi post khác nhau: N+1 ngầm mà bạn không hề viết vòng lặp.

Lazy hoạt động bằng object "đứng thay": `@ManyToOne` lazy được gán một **proxy** (class con của entity sinh lúc runtime, chỉ biết id), collection được gán wrapper như `PersistentBag`. Gọi getter (trừ `getId()`) hoặc `size()` sẽ kích hoạt SELECT. Proxy là class con, nên **entity không được `final`**.

**`LazyInitializationException`** ("could not initialize proxy - no Session") xảy ra khi truy cập quan hệ lazy **sau khi persistence context đã đóng**:

```java
@Transactional(readOnly = true)
public Post getPost(Long id) { return postRepository.findById(id).orElseThrow(); } // tx đóng ở đây

// controller, ngoài transaction:
post.getComments().size();   // 💥 không còn Session để chạy SELECT
```

Chỗ hay gặp: trong controller, khi Jackson serialize entity, trong thread khác.

| Cách xử lý | Đúng hay sai | Vì sao |
|---|---|---|
| Fetch đủ trong transaction bằng JOIN FETCH / `@EntityGraph` | Đúng | Dữ liệu cần dùng có sẵn trước khi context đóng |
| Map sang DTO ngay trong service | Đúng, sạch nhất | Tầng web không còn phụ thuộc lazy loading |
| Đổi sang EAGER | Sai | Hết lỗi ở đây nhưng gây N+1 và load thừa ở mọi chỗ khác |
| `enable_lazy_load_no_trans=true` | Sai | Mỗi lần lazy mở session và connection tạm, N+1 tệ hơn, dữ liệu không nhất quán |
| Dựa vào Open Session In View | Sai | Che lỗi nhưng giữ connection suốt request ([mục 6](#6-open-session-in-view)) |

**Trả lời phỏng vấn:** *"Mặc định @ManyToOne và @OneToOne là EAGER, collection là LAZY. Tôi đặt hết về LAZY vì EAGER không tắt được ở mức query và gây N+1 ngầm. Lazy dùng proxy hoặc collection wrapper và cần Session còn mở; truy cập sau khi transaction đóng sẽ gặp LazyInitializationException. Cách đúng là fetch đủ bằng JOIN FETCH hoặc EntityGraph, hoặc map sang DTO trong service, không phải đổi sang EAGER."*

▶ Chạy thử: `mvn -q -f 07-data-access/examples/pom.xml test -Dtest=LazyLoadingTest` — tái hiện `LazyInitializationException` ngoài transaction; đổi sang method có `@EntityGraph` thì hết lỗi.

📖 Chi tiết: [Phần 6 của bản full](../07-data-access/01-jpa-hibernate.md#phần-6-fetchtype-lazyinitializationexception-open-session-in-view)

---

## 6. Open Session In View

**Open Session In View (OSIV)** là pattern giữ persistence context mở **suốt cả HTTP request**, không chỉ trong transaction, để tầng view truy cập được quan hệ lazy. Điều nhiều người không biết: **Spring Boot bật OSIV mặc định** (`spring.jpa.open-in-view=true`) và chỉ in một dòng cảnh báo lúc khởi động. Vì vậy ví dụ ở mục 5 trên project Boot mặc định **không** báo lỗi, và nhiều người tưởng code mình đúng.

Cơ chế: một interceptor mở `EntityManager` đầu request và đóng khi response xong. Transaction vẫn chỉ nằm trong service, nhưng khi Jackson chạm vào `post.getComments()`, SQL chạy ở chế độ auto-commit, **ngoài mọi transaction**.

Vì sao nên tắt (`spring.jpa.open-in-view=false`):
1. **Giữ connection DB quá lâu**: lần lazy load đầu tiên lấy một connection và giữ tới hết request, kể cả lúc gọi HTTP sang service khác. Dưới tải cao, pool cạn: `Connection is not available, request timed out after 30000ms`.
2. **N+1 ẩn**: query phát sinh lúc serialize, nằm ngoài code service, rất khó thấy khi review.
3. Query chạy ngoài transaction, dữ liệu có thể không nhất quán; tầng web phụ thuộc chi tiết persistence.

Tắt OSIV thì `LazyInitializationException` sẽ lộ ra ở những chỗ fetch chưa đúng. Đó là điều tốt: nó ép team fetch có chủ đích trong service.

**Trả lời phỏng vấn:** *"Spring Boot bật Open Session In View mặc định: EntityManager mở suốt request nên lazy loading ở controller hay lúc serialize vẫn chạy. Cái giá là connection bị giữ tới hết request, dễ cạn pool dưới tải, N+1 ẩn ở tầng view, và query chạy ngoài transaction. Tôi luôn tắt nó và fetch đủ dữ liệu trong service."*

📖 Chi tiết: [Phần 6 của bản full](../07-data-access/01-jpa-hibernate.md#phần-6-fetchtype-lazyinitializationexception-open-session-in-view) (mục 6.5)

---

## 7. N+1 problem và cách sửa

Đây là chủ đề JPA **hay bị hỏi nhất**. Code nhìn rất vô hại:

```java
List<Post> posts = postRepository.findAll();      // 1 query
for (Post p : posts) {
    p.getComments().size();                        // mỗi post thêm 1 query
}
```

100 post thì có 1 + 100 = 101 câu SQL: một câu lấy danh sách cha, N câu lấy con. Máy dev với 10 bản ghi không thấy gì; production với 1.000 bản ghi và ~1 ms mỗi round-trip là hơn 1 giây chỉ để chạy query. Biến thể ngầm là `@ManyToOne` để EAGER mặc định ([mục 5](#5-lazy-eager-và-lazyinitializationexception)).

**Phát hiện**: bật `spring.jpa.show-sql` hoặc log `org.hibernate.SQL`, bật `hibernate.generate_statistics`, viết test assert số câu SQL (thư viện `datasource-proxy`, `hypersistence-utils`), và trên production xem APM.

**Bốn cách sửa:**

1. **JOIN FETCH**: lấy cha và con trong một câu SQL.
   ```java
   @Query("select p from Post p left join fetch p.comments where p.id in :ids")
   List<Post> findWithComments(@Param("ids") List<Long> ids);
   ```
   Hai giới hạn hay bị hỏi: (a) **JOIN FETCH collection kèm phân trang** thì DB không `LIMIT` đúng được (10 row có thể chỉ là 2 post), nên Hibernate **load hết rồi cắt trong RAM** kèm cảnh báo `HHH90003004`; cách giải là query id theo trang trước, rồi JOIN FETCH theo danh sách id. (b) JOIN FETCH **hai collection kiểu `List`** cùng lúc ném `MultipleBagFetchException` do tích Descartes; fetch từng collection bằng query riêng.
2. **`@EntityGraph(attributePaths = {"author"})`**: khai báo cần fetch gì mà không viết JPQL, rất hợp với derived query. Bên dưới vẫn là JOIN nên chịu cùng giới hạn; fetch quan hệ `@ManyToOne` thì phân trang vẫn đúng vì JOIN không làm tăng số row.
3. **`default_batch_fetch_size`** (hoặc `@BatchSize`): không bỏ query phụ mà **gom** chúng: lazy load một collection thì Hibernate load luôn cho tối đa N entity cha khác bằng `where post_id in (...)`. 100 post với size 50 còn 1 + 2 = 3 câu. **Không phải sửa query và phân trang vẫn đúng**, nên nhiều dự án bật nó ngay từ đầu như lưới an toàn.
4. **DTO projection**: màn hình chỉ đọc thì query thẳng ra DTO (`select new ...PostSummary(p.id, p.title, count(c)) ... group by ...`). Không entity, không persistence context, không thể có lazy loading. **Entity để thay đổi dữ liệu, DTO để hiển thị.**

| Tình huống | Nên dùng |
|---|---|
| Cần entity để sửa, kèm một collection | JOIN FETCH hoặc `@EntityGraph` |
| Cần phân trang và cả collection | Query id theo trang rồi JOIN FETCH; hoặc batch fetch size |
| Màn hình chỉ đọc, báo cáo | DTO projection |
| Dự án legacy, không kiểm soát hết code | Bật `default_batch_fetch_size` |

**Trả lời phỏng vấn:** *"N+1 là một query lấy danh sách cha cộng N query lấy con khi truy cập quan hệ lazy của từng phần tử, hoặc do @ManyToOne EAGER. Tôi phát hiện bằng log SQL, Hibernate statistics và test assert số query. Cách giải: JOIN FETCH hoặc EntityGraph khi cần entity, nhưng fetch collection kèm phân trang sẽ cắt trong RAM và fetch hai bag gặp MultipleBagFetchException. default_batch_fetch_size là lưới an toàn, còn 1 + N/size query mà phân trang vẫn đúng. Màn hình chỉ đọc tôi dùng DTO projection."*

▶ Chạy thử: `mvn -q -f 07-data-access/examples/pom.xml test -Dtest=NPlusOneTest` — 11 câu SQL khi duyệt lazy, JOIN FETCH và `@EntityGraph` còn 1. Thêm `-Dtest=BatchFetchSizeTest` để thấy batch fetch size 5 còn 3 câu.

📖 Chi tiết: [Phần 7 của bản full](../07-data-access/01-jpa-hibernate.md#phần-7-n1-problem-và-cách-giải)

---

## 8. ID generation và batch insert

Bài toán quen thuộc: job import 100.000 dòng bằng `saveAll()`, đã đặt `hibernate.jdbc.batch_size=50`, nhưng log vẫn thấy từng INSERT chạy riêng lẻ. Thủ phạm thường là **cách sinh id**.

Các strategy chính:
- **`IDENTITY`**: cột tự tăng của DB (`AUTO_INCREMENT`), DB sinh id **trong lúc INSERT**.
- **`SEQUENCE`**: lấy id từ một sequence của DB (`nextval`) **trước khi INSERT**.
- **`UUID`**: sinh trong Java. (`TABLE` chậm, nên tránh; `AUTO` để Hibernate tự chọn, Hibernate 6 thường chọn SEQUENCE.)

**Vì sao IDENTITY làm mất batch insert**, từng bước: persistence context là map với key là (class, **id**), nên Hibernate **cần id ngay lúc `persist()`**. Với IDENTITY, id chỉ có **sau khi** INSERT chạy xong. Vậy Hibernate buộc phải INSERT ngay trong `persist()`, từng câu một, không thể đợi tới lúc flush để gom batch. (UPDATE và DELETE vẫn batch được vì entity đã có id.)

**SEQUENCE + pooled optimizer** giải quyết cả hai vấn đề:

```java
@Id
@GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "order_seq")
@SequenceGenerator(name = "order_seq", sequenceName = "order_seq", allocationSize = 50)
private Long id;   // DB: CREATE SEQUENCE order_seq INCREMENT BY 50  (phải khớp allocationSize)
```

Hibernate gọi `nextval` **một lần** và tự cấp phát dải 50 id trong bộ nhớ, nên 1.000 entity chỉ tốn khoảng 20 lần gọi sequence; INSERT được để dành tới flush nên gom batch được. Id có khoảng trống sau khi restart là bình thường; đừng dùng id làm số thứ tự liên tục cho nghiệp vụ.

Sau đó bật batching:

```properties
spring.jpa.properties.hibernate.jdbc.batch_size=50
spring.jpa.properties.hibernate.order_inserts=true   # gom INSERT cùng bảng đứng cạnh nhau để batch không bị cắt
spring.jpa.properties.hibernate.order_updates=true
```

Thêm `rewriteBatchedStatements=true` (MySQL) hoặc `reWriteBatchedInserts=true` (PostgreSQL) vào JDBC URL để driver gộp thành một câu multi-row, và `flush()`/`clear()` định kỳ để persistence context không phình. Lưu ý `saveAll()` **chỉ là vòng lặp gọi `save()`**, tự nó không batch. MySQL không có sequence: batch lớn thì dùng `JdbcTemplate.batchUpdate` hoặc id sinh ở ứng dụng (UUID v7, TSID).

**Trả lời phỏng vấn:** *"Với IDENTITY, id chỉ có sau khi INSERT, mà persistence context cần id ngay lúc persist, nên Hibernate phải INSERT tức thì từng câu và batch insert bị vô hiệu. Tôi dùng SEQUENCE với pooled optimizer, allocationSize khớp INCREMENT BY, rồi bật jdbc.batch_size, order_inserts, thêm tham số rewrite batch của driver và flush/clear định kỳ. saveAll tự nó không batch."*

▶ Chạy thử: `mvn -q -f 07-data-access/examples/pom.xml test -Dtest=BatchInsertTest` — `saveAll` 100 dòng: IDENTITY ra 100 statement, SEQUENCE pooled + batch size ra 4 statement.

📖 Chi tiết: [Phần 9 của bản full](../07-data-access/01-jpa-hibernate.md#phần-9-id-generation--batch-insertupdate)

---

## 9. Optimistic vs pessimistic locking

Bài toán **lost update**: tài khoản có 1.000. A đọc 1.000, B đọc 1.000; A ghi 1.000 + 500; B ghi 1.000 − 200. Kết quả 800, khoản nạp 500 của A biến mất mà không ai biết. Có hai trường phái giải quyết.

**Optimistic locking** (lạc quan): giả định xung đột hiếm, không khoá gì, nhưng khi ghi thì kiểm tra dữ liệu có bị sửa từ lúc mình đọc không. Chỉ cần thêm field `@Version Long version`, Hibernate sinh:

```sql
update account set balance=?, version=6 where id=? and version=5
```

A ghi trước, version thành 6. B ghi sau với điều kiện `version=5`, **0 row bị ảnh hưởng**; Hibernate hiểu đã có người sửa trước và ném `OptimisticLockException`, Spring dịch thành `ObjectOptimisticLockingFailureException`. Transaction của B rollback. Khi bắt được lỗi, hoặc **retry toàn bộ transaction** (load lại dữ liệu mới), hoặc trả **409** để người dùng tải lại.

> ⚠️ Bẫy: retry **trong cùng transaction** là vô nghĩa vì vẫn cầm entity version cũ và transaction đã bị đánh dấu rollback. Đặt `@Retryable` ở **bean bên ngoài**, gọi vào method `@Transactional`, để mỗi lần retry là một transaction mới.

Optimistic còn là cách duy nhất chống lost update **qua nhiều request**: người dùng mở form (GET), sửa 5 phút, rồi lưu (PUT). Gửi version cho client (trong DTO hoặc header `ETag`), client gửi lại khi PUT (hoặc `If-Match`), server so khớp và từ chối nếu đã đổi.

**Pessimistic locking** (bi quan): giả định xung đột sẽ xảy ra, khoá row ngay khi đọc bằng `SELECT ... FOR UPDATE`:

```java
@Lock(LockModeType.PESSIMISTIC_WRITE)                  // SELECT ... FOR UPDATE
@Query("select a from Account a where a.id = :id")
Optional<Account> findForUpdate(@Param("id") Long id);
```

B gọi `findForUpdate` cùng tài khoản sẽ **bị chặn chờ** tới khi A commit, rồi đọc được số dư mới nhất 1.500, kết quả đúng 1.300. Lock phải nằm trong transaction và giữ tới commit; rủi ro là giảm throughput và **deadlock**. Biến thể `SKIP LOCKED` (bỏ qua row đang bị khoá) rất hợp cho job queue nhiều worker.

**Deadlock** là khi hai transaction giữ khoá mà bên kia cần và chờ nhau thành vòng tròn (T1 khoá tài khoản 1 rồi cần 2, T2 khoá 2 rồi cần 1). DB phát hiện và rollback một bên làm "nạn nhân". Cách phòng tốt nhất là **khoá theo thứ tự nhất quán** (luôn khoá id nhỏ trước), giữ transaction ngắn, và retry nạn nhân ở tầng ngoài transaction.

| | Optimistic | Pessimistic |
|---|---|---|
| Hợp khi | Xung đột hiếm | Xung đột thường xuyên (hot row: số dư, tồn kho) |
| Khi xung đột | Retry hoặc báo 409 | Chờ lock |
| Scale | Tốt, không khoá DB | Kém hơn, có nguy cơ deadlock |
| Qua nhiều request | Được, nhờ version trong DTO/ETag | Không |

Với hot row chịu tải cực cao như trừ tồn kho flash sale, còn một lựa chọn tốt hơn cả hai: **atomic conditional update** `update stock set qty = qty - 1 where id = ? and qty > 0`, rồi kiểm tra số row bị ảnh hưởng (1 là thành công, 0 là hết hàng).

**Trả lời phỏng vấn:** *"Optimistic dùng @Version: UPDATE có thêm where version, 0 row thì ném OptimisticLockException, Spring dịch thành ObjectOptimisticLockingFailureException; tôi retry toàn bộ transaction ở bean bên ngoài hoặc trả 409. Nó không khoá DB, hợp xung đột hiếm, và chống được lost update qua nhiều request nhờ version trong DTO hoặc ETag. Pessimistic dùng SELECT FOR UPDATE cho hot row nhưng giảm throughput và có nguy cơ deadlock, phòng bằng khoá theo thứ tự nhất quán. Trừ tồn kho thì tôi thích atomic update có điều kiện."*

▶ Chạy thử: `mvn -q -f 07-data-access/examples/pom.xml test -Dtest=OptimisticLockingTest` — tái hiện lost update (800 thay vì 1300) rồi `@Version` chặn nó. Thêm `-Dtest=PessimisticLockingTest`: B bị chặn ~600 ms rồi đọc số dư mới nhất.

📖 Chi tiết: [Phần 10 của bản full](../07-data-access/01-jpa-hibernate.md#phần-10-optimistic-vs-pessimistic-locking) và [Deadlock](../07-data-access/02-spring-data-sql-database.md#phần-13-deadlock-trong-db)

---

## 10. Transaction isolation và các hiện tượng đọc

**Isolation** là mức độ các transaction chạy đồng thời "nhìn thấy" thay đổi của nhau. Chuẩn SQL định nghĩa ba hiện tượng:
1. **Dirty read**: T1 đọc dữ liệu T2 đã sửa nhưng **chưa commit**; T2 rollback thì T1 đã đọc giá trị chưa từng tồn tại.
2. **Non-repeatable read**: T1 đọc một dòng hai lần, giữa hai lần T2 sửa và commit, nên hai lần ra hai giá trị.
3. **Phantom read**: T1 chạy cùng câu query điều kiện hai lần, giữa hai lần T2 **chèn thêm** dòng thoả điều kiện.

| Isolation | Dirty read | Non-repeatable read | Phantom read |
|---|---|---|---|
| READ UNCOMMITTED | Có thể | Có thể | Có thể |
| READ COMMITTED | Không | Có thể | Có thể |
| REPEATABLE READ | Không | Không | Có thể (theo chuẩn) |
| SERIALIZABLE | Không | Không | Không |

Hai hiện tượng ngoài bảng cũng hay bị hỏi: **lost update** ([mục 9](#9-optimistic-vs-pessimistic-locking)), và **write skew**: hai transaction cùng đọc một điều kiện chung rồi mỗi bên ghi vào **một dòng khác nhau**. Ví dụ "luôn có ít nhất một bác sĩ trực", đang có 2 người; cả hai cùng xin nghỉ, mỗi người thấy "còn 2, mình nghỉ còn 1, OK" và sửa dòng của chính mình. Kết quả không ai trực. Không ai ghi đè ai nên row lock không chặn được.

**Mặc định khác nhau theo DB**: **MySQL InnoDB là REPEATABLE READ**; **PostgreSQL, Oracle, SQL Server là READ COMMITTED**. `@Transactional` mặc định dùng `Isolation.DEFAULT`, nghĩa là theo DB, nên **cùng code Spring có thể hành xử khác nhau trên hai DB**.

Các DB hiện đại hiện thực isolation bằng **MVCC** (Multi-Version Concurrency Control): mỗi dòng có nhiều phiên bản, mỗi transaction đọc phiên bản khớp với "ảnh chụp" (snapshot) của nó. Nhờ vậy **reader không chặn writer, writer không chặn reader**. READ COMMITTED lấy snapshot mới cho **mỗi câu lệnh**; REPEATABLE READ giữ một snapshot cho **cả transaction**. Transaction chạy rất lâu buộc DB giữ lại phiên bản cũ, làm bảng phình (PostgreSQL) hoặc undo log dài ra (InnoDB).

> ⚠️ Bẫy InnoDB REPEATABLE READ: SELECT thường đọc từ **snapshot**, nhưng UPDATE đọc **bản mới nhất đã commit**. Nếu ứng dụng đọc được 10, tính trong Java `10 - 1 = 9` rồi `UPDATE ... SET qty = 9`, thì thay đổi của transaction khác bị ghi đè: **lost update dù đang ở REPEATABLE READ**. Dùng atomic update `qty = qty - 1`, `SELECT ... FOR UPDATE`, hoặc optimistic lock. InnoDB còn có **gap lock** (khoá cả khoảng trống giữa các dòng để chống phantom) hay gây deadlock khó hiểu.

Đặt isolation trong Spring bằng `@Transactional(isolation = Isolation.SERIALIZABLE)`. SERIALIZABLE của PostgreSQL có thể ném lỗi serialization (SQLState `40001`) và ứng dụng **bắt buộc phải retry**.

**Trả lời phỏng vấn:** *"Bốn mức isolation chặn dần dirty read, non-repeatable read, phantom read. MySQL InnoDB mặc định REPEATABLE READ, còn PostgreSQL, Oracle, SQL Server mặc định READ COMMITTED; Isolation.DEFAULT của Spring dùng mặc định của DB. Các DB dùng MVCC nên reader không chặn writer. Bẫy của InnoDB là SELECT đọc snapshot nhưng UPDATE đọc bản mới nhất, nên đọc rồi tính trong Java rồi ghi vẫn mất cập nhật; phải dùng atomic update, FOR UPDATE hoặc optimistic lock. Write skew thì row lock không chặn được, cần SERIALIZABLE hoặc khoá điều kiện chung."*

▶ Chạy thử: `mvn -q -f 07-data-access/examples/pom.xml test -Dtest=IsolationLevelTest` — thấy non-repeatable read ở READ COMMITTED, REPEATABLE READ đọc snapshot, và first-level cache của JPA "che" thay đổi của transaction khác.

📖 Chi tiết: [Phần 12 của bản full](../07-data-access/02-spring-data-sql-database.md#phần-12-transaction-isolation-trong-db-thực-tế)

---

## 11. Spring Data repository, derived query, @Query

Bạn chỉ khai báo interface, Spring tạo implementation. Lúc khởi động, Spring tạo một **JDK dynamic proxy** cho mỗi interface: method CRUD chuẩn (`save`, `findById`...) được chuyển cho class có sẵn **`SimpleJpaRepository`** (đánh `@Transactional(readOnly = true)` ở mức class, method ghi có `@Transactional` riêng); method có `@Query` dùng câu query đó; còn lại được phân tích **từ tên method**.

Cây kế thừa: `Repository` (interface rỗng đánh dấu) → `CrudRepository` (CRUD) và `PagingAndSortingRepository` (`findAll(Sort/Pageable)`) → `JpaRepository` gộp tất cả và thêm `flush`, `saveAndFlush`, `getReferenceById`... Bẫy khi lên Spring Data 3: `PagingAndSortingRepository` **không còn kế thừa `CrudRepository`**, nên repository chỉ extend nó sẽ không có `save()`.

**Derived query** là query suy ra từ tên method:

```java
Optional<User> findByEmail(String email);                          // where u.email = ?1
List<User> findByStatusAndCreatedAtAfter(Status s, Instant from);   // where status = ?1 and createdAt > ?2
List<User> findTop10ByOrderByCreatedAtDesc();
boolean existsByEmailIgnoreCase(String email);
```

Việc phân tích diễn ra **lúc khởi động**, nên viết sai tên field (`findByStauts`) thì app fail ngay khi start: fail fast. Giới hạn và bẫy:
- Tên method dài như câu văn là dấu hiệu nên chuyển sang `@Query`.
- **`deleteBy...` derived load từng entity rồi `remove` từng cái** (để cascade và callback chạy). Xoá 100.000 dòng là 100.000 entity được load; không cần callback thì dùng `@Modifying @Query("delete ...")`.
- `Containing` sinh `LIKE '%x%'`, không dùng được index B-tree.

**`@Query`** có hai dạng: **JPQL** (viết trên entity, chạy được trên DB khác, được kiểm tra lúc khởi động) và **native SQL** (`nativeQuery = true`, dùng được tính năng riêng của DB như window function, đổi lại mất portability và phải tự viết `countQuery` khi phân trang). Câu UPDATE/DELETE viết bằng `@Query` **bắt buộc có `@Modifying`** và cần transaction ghi.

> ⚠️ Bẫy: luôn dùng tham số bind (`:param`), không nối chuỗi đầu vào. Riêng **sắp xếp động** theo yêu cầu client: tên cột trong `ORDER BY` không bind được, nên phải **whitelist** field được phép rồi dùng `Sort.by(...)`.

**Trả lời phỏng vấn:** *"Spring Data tạo JDK dynamic proxy cho mỗi interface: method CRUD chuyển cho SimpleJpaRepository, method có @Query dùng query đó, derived query được phân tích từ tên method lúc khởi động nên sai tên field là fail khi start. Query phức tạp tôi chuyển sang @Query; JPQL portable và được validate, native khi cần tính năng riêng của DB. UPDATE/DELETE cần @Modifying và transaction. Cần nhớ deleteBy derived load từng entity rồi xoá, và ORDER BY động phải whitelist."*

📖 Chi tiết: [Phần 1](../07-data-access/02-spring-data-sql-database.md#phần-1-repository-hierarchy) và [Phần 2 của bản full](../07-data-access/02-spring-data-sql-database.md#phần-2-derived-query-query-modifying)

---

## 12. Projection

Màn hình danh sách chỉ hiển thị id, email và tên phòng ban, nhưng `findByStatus(ACTIVE)` load cả entity 40 cột, đưa vào persistence context và tạo snapshot, chỉ để lấy 3 giá trị. **Projection** là cơ chế chỉ lấy phần dữ liệu cần.

- **Interface projection dạng closed**: khai báo interface chỉ gồm getter khớp field entity, dùng làm kiểu trả về. Spring Data biết chính xác cần cột nào nên **chỉ select đúng các cột đó**.
  ```java
  public interface UserSummary { Long getId(); String getEmail(); }
  List<UserSummary> findByStatus(Status status);
  ```
- **Interface projection dạng open**: getter dùng SpEL `@Value("#{target.firstName + ' ' + target.lastName}")`. Vì biểu thức có thể chạm bất kỳ field nào, Spring Data **phải load cả entity**, mất hết lợi ích. Thay bằng `default` method trong interface thì vẫn là closed.
- **DTO / record**: phổ biến và rõ ràng nhất là constructor expression trong JPQL:
  ```java
  @Query("select new com.example.dto.OrderRow(o.id, c.name, o.total) from Order o join o.customer c where o.status = :s")
  List<OrderRow> findRows(@Param("s") OrderStatus s);
  ```
- **Dynamic projection**: `<T> List<T> findByStatus(OrderStatus s, Class<T> type)`; màn hình danh sách truyền DTO, luồng nghiệp vụ truyền entity.

Projection **không vào persistence context**: không snapshot, không dirty checking, không lazy loading, nên là lựa chọn nhẹ nhất cho màn hình chỉ đọc.

**Trả lời phỏng vấn:** *"Projection là chỉ lấy phần dữ liệu cần thay vì entity đầy đủ. Interface closed cho phép Spring Data chỉ select đúng các cột; open projection dùng SpEL phải load cả entity, tôi thay bằng default method. Với DTO tôi dùng record kèm constructor expression trong JPQL. Projection không vào persistence context nên không có dirty checking hay lazy loading, rất hợp cho màn hình chỉ đọc."*

▶ Chạy thử: `mvn -q -f 07-data-access/examples/pom.xml test -Dtest=ProjectionAndPagingTest` — interface projection không tạo entity nào, record DTO bằng `select new`.

📖 Chi tiết: [Phần 3 của bản full](../07-data-access/02-spring-data-sql-database.md#phần-3-projections)

---

## 13. Pagination: Page, Slice và keyset

Spring Data nhận yêu cầu phân trang qua **`Pageable`** (`PageRequest.of(0, 20, Sort.by("createdAt").descending().and(Sort.by("id")))`) và trả về một trong ba dạng:

- **`Page<T>`** biết tổng số phần tử và số trang, nên chạy **hai query**: một lấy dữ liệu (`LIMIT/OFFSET`) và một `SELECT COUNT(*)`. Trên bảng lớn, câu COUNT có thể chậm hơn cả câu lấy dữ liệu.
- **`Slice<T>`** chỉ biết **còn trang sau hay không**: lấy `size + 1` dòng, nhận đủ thì còn trang. Một query, không COUNT. Hợp cho nút "Xem thêm".
- **`Window<T>`** (Spring Data 3.1+) hỗ trợ **keyset scrolling**.

**Offset vs keyset** là câu hỏi kinh điển. Offset (`LIMIT 20 OFFSET 100000`) buộc DB **đọc rồi bỏ đi** 100.000 dòng, nên trang càng sâu càng chậm; dữ liệu chèn thêm giữa hai lần gọi còn làm trùng hoặc sót phần tử. **Keyset** (seek method) thay "bỏ qua N dòng" bằng "lấy 20 dòng đứng sau dòng cuối tôi đã thấy":

```sql
SELECT * FROM orders
WHERE status = 'PAID' AND (created_at, id) < (:lastCreatedAt, :lastId)
ORDER BY created_at DESC, id DESC
LIMIT 20;
```

Với index `(status, created_at, id)`, DB **seek thẳng** tới vị trí đó, nên trang 1 hay trang 5.000 đều nhanh như nhau. `ORDER BY` phải xác định duy nhất, nên luôn thêm `id` làm tiêu chí phân xử khi `created_at` trùng. Nhược điểm: không nhảy tới trang N tùy ý. API thường trả về `nextCursor` cho client gửi lại.

Khi đưa ra API: luôn giới hạn page size (`spring.data.web.pageable.max-page-size`), và không serialize thẳng `PageImpl` ra JSON (Spring Data 3.3+ cảnh báo), hãy dùng DTO phân trang riêng.

**Trả lời phỏng vấn:** *"Page chạy thêm COUNT để biết tổng số trang, rất đắt trên bảng lớn; Slice lấy size cộng một để biết còn trang sau, chỉ một query. Offset pagination bắt DB đọc rồi bỏ N dòng nên càng sâu càng chậm, dữ liệu đổi giữa các trang gây trùng hoặc sót. Keyset dùng giá trị của dòng cuối trang trước làm điều kiện nên mỗi trang là một lần seek index; đổi lại không nhảy trang tùy ý và ORDER BY phải duy nhất nhờ thêm id. Spring Data 3.1 hỗ trợ qua Window và ScrollPosition."*

▶ Chạy thử: `mvn -q -f 07-data-access/examples/pom.xml test -Dtest=ProjectionAndPagingTest` — so `Page` (có câu COUNT) với `Slice`, và keyset pagination.

📖 Chi tiết: [Phần 5](../07-data-access/02-spring-data-sql-database.md#phần-5-pageable-page-slice-keyset-scrolling) và [Phần 14 của bản full](../07-data-access/02-spring-data-sql-database.md#phần-14-pagination-offset-vs-keyset)

---

## 14. Index

Không có index, `select * from orders where customer_id = 42` trên 50 triệu dòng phải đọc từng dòng (**full table scan**). Index giống **mục lục cuối sách**: tra là thấy ngay; cái giá là mỗi lần sách thêm nội dung, mục lục cũng phải cập nhật.

**B-tree** (chính xác là B+tree) là loại phổ biến nhất: cây cân bằng rất "lùn" (3–4 tầng đủ cho hàng tỷ dòng), leaf được **sắp xếp** và liên kết với nhau. Vì vậy nó phục vụ tốt `=`, `<`, `>`, `BETWEEN`, `ORDER BY` và `LIKE 'abc%'`, nhưng **không** phục vụ `LIKE '%abc'`.

**Composite index** `(customer_id, status, created_at)` được sắp theo cột đầu trước, rồi cột thứ hai trong cùng giá trị cột đầu... giống danh bạ sắp theo (họ, tên đệm, tên): tìm theo họ thì nhanh, **tìm chỉ theo tên** thì phải đọc cả cuốn. Đó là **quy tắc leftmost prefix**: index chỉ seek được khi điều kiện bắt đầu từ **cột trái nhất** và đi **liên tục**; gặp một cột so sánh khoảng (`>`, `<`) thì các cột sau không seek được nữa. Quy tắc thiết kế: cột so sánh bằng đặt trước, cột khoảng đặt **sau cùng**; có index `(a, b)` rồi thì đừng tạo thêm `(a)`.

**Covering index** là index chứa sẵn **mọi cột query cần**, nên DB trả kết quả chỉ từ index mà không đọc bảng (MySQL EXPLAIN hiện "Using index", PostgreSQL hiện "Index Only Scan"). Đây là một lý do cụ thể khiến `select *` hại hiệu năng: không index nào cover được.

Index **bị bỏ qua** khi:
- Bọc cột trong hàm: `WHERE DATE(created_at) = '2024-01-01'`. Viết lại thành khoảng `created_at >= '2024-01-01' AND created_at < '2024-01-02'` (điều kiện viết sao cho dùng được index gọi là **sargable**).
- Kiểu dữ liệu không khớp (cột `varchar` so với số), `LIKE '%x%'`, hoặc optimizer ước tính query trả phần lớn bảng.

Index có chi phí: **mỗi INSERT/UPDATE/DELETE phải cập nhật mọi index**, tốn đĩa và bộ nhớ; index trên cột ít giá trị (`is_deleted`) thường vô ích. Với InnoDB, bảng chính là B+tree theo primary key, nên **PK nên nhỏ và tăng dần**; UUID v4 ngẫu nhiên gây page split, dùng UUID v7/ULID/TSID thay thế.

Khi query chậm, đừng đoán: chạy `EXPLAIN` (PostgreSQL `EXPLAIN (ANALYZE, BUFFERS)`, nhớ nó **thực sự chạy query**) để xem có full scan (`Seq Scan`, MySQL `type = ALL`), sort tràn đĩa hay ước tính số dòng lệch xa thực tế.

**Trả lời phỏng vấn:** *"B-tree là cây cân bằng 3–4 tầng, leaf sắp xếp nên phục vụ so sánh bằng, khoảng, ORDER BY và LIKE có tiền tố. Composite index theo leftmost prefix: chỉ seek khi điều kiện bắt đầu từ cột trái nhất và liên tục, gặp cột khoảng thì các cột sau không seek được, nên tôi đặt cột bằng trước, cột khoảng sau cùng. Covering index chứa đủ cột nên không đọc bảng, lý do tránh select *. Index bị bỏ qua khi bọc cột trong hàm, ép kiểu, LIKE có wildcard đầu. Index có chi phí ghi nên không index mọi cột, và tôi luôn kiểm tra bằng EXPLAIN."*

📖 Chi tiết: [Phần 10 của bản full](../07-data-access/02-spring-data-sql-database.md#phần-10-index--b-tree-composite-covering)

---

## 15. Connection pool (HikariCP)

Mở một connection DB mới tốn vài chục mili giây (TCP, TLS, xác thực). **Connection pool** giữ sẵn một số connection đã mở; request mượn, dùng xong trả lại. **HikariCP** là pool mặc định của Spring Boot.

Tham số hay hỏi (`spring.datasource.hikari.*`):
- `maximum-pool-size`: mặc định **10**.
- `connection-timeout`: mặc định **30 giây** chờ mượn connection, hết thì ném lỗi.
- `max-lifetime`: mặc định 30 phút; phải đặt **ngắn hơn** timeout phía DB/firewall (ví dụ `wait_timeout` của MySQL), nếu không DB cắt connection trước và request mượn phải nó gặp "Communications link failure".
- `leak-detection-threshold`: connection bị giữ quá ngưỡng thì log stack trace chỗ đã mượn, rất hữu ích tìm leak.

**Pool to không làm hệ thống nhanh hơn.** DB 8 core chỉ chạy song song được khoảng 8 câu lệnh dùng CPU; thêm connection chỉ tăng tranh chấp. Công thức khởi điểm từ wiki HikariCP: `connections = (core_count × 2) + effective_spindle_count`, với core là của **DB server**, rồi đo và chỉnh. Nhớ tính tổng: `số instance × pool size` phải nhỏ hơn `max_connections` của DB (20 pod × 10 = 200). Hàng trăm pod thì đặt proxy pool phía DB như PgBouncer hoặc RDS Proxy. Với virtual threads, hàng nghìn thread vẫn chia nhau 10 connection; pool là "cái van" tự nhiên, **đừng tăng pool theo số thread**.

Khi gặp `Connection is not available, request timed out after 30000ms`, phản xạ tăng pool thường là chữa sai bệnh. Nguyên nhân hay gặp theo thứ tự: **transaction dài** (gọi HTTP bên trong `@Transactional`), **OSIV** giữ connection suốt request, **connection leak**, query chậm hoặc chờ lock; pool thật sự nhỏ thì ít gặp hơn. Chẩn đoán bằng metrics Hikari qua Micrometer (`hikaricp_connections_active`, `pending`, `usage`), `leak-detection-threshold` và thread dump.

**Trả lời phỏng vấn:** *"HikariCP là pool mặc định của Boot, mặc định 10 connection, chờ tối đa 30 giây. Pool to không nhanh hơn vì DB có số core giới hạn; tôi bắt đầu từ core nhân hai cộng số spindle của DB server, đảm bảo tổng pool mọi instance nhỏ hơn max_connections, rồi đo bằng metrics. max-lifetime phải ngắn hơn timeout phía DB. Gặp lỗi hết connection, tôi tìm transaction dài, OSIV và leak trước, không tăng pool ngay."*

📖 Chi tiết: [Phần 8 của bản full](../07-data-access/02-spring-data-sql-database.md#phần-8-hikaricp--connection-pool-tuning)

---

## Câu hỏi phỏng vấn hay gặp nhất

**Q1. JPA, Hibernate và Spring Data JPA khác nhau thế nào?**
<details><summary>Đáp án</summary>

JPA là bản đặc tả (interface, annotation), Hibernate là implementation làm việc thật, Spring Data JPA là lớp repository phía trên sinh implementation cho interface lúc runtime.

Lỗi N+1, lazy loading, batch đều thuộc tầng Hibernate; Spring Data chỉ giúp bớt code lặp. Điểm cộng: biết `EntityManager` inject trong Spring là proxy tìm EntityManager thật qua ThreadLocal.

</details>

**Q2. Tại sao update entity mà không gọi `save()` vẫn lưu vào DB?**
<details><summary>Đáp án</summary>

Vì entity load trong transaction đang managed, và Hibernate dirty checking khi flush trước commit.

Lúc load, Hibernate lưu snapshot; lúc flush nó so từng field với snapshot và sinh UPDATE cho entity bị đổi. Nếu entity đã detached (transaction đóng) thì thay đổi không được lưu. Điểm cộng: nói được flush khác commit và `readOnly = true` bỏ dirty checking.

</details>

**Q3. Các trạng thái của entity? `merge` khác `persist` thế nào?**
<details><summary>Đáp án</summary>

Transient, managed, detached, removed. `persist` biến chính object mới thành managed; `merge` copy state của object detached sang một bản managed khác và trả về bản đó.

`save()` của Spring Data gọi `persist` khi `isNew()` (id hoặc version null), ngược lại gọi `merge`. Bẫy: sau `merge` phải dùng giá trị trả về; ID tự gán làm `save` tốn thêm một SELECT.

</details>

**Q4. FetchType mặc định của các quan hệ? Vì sao nên để LAZY?**
<details><summary>Đáp án</summary>

`@ManyToOne` và `@OneToOne` là EAGER; `@OneToMany` và `@ManyToMany` là LAZY.

Nên đặt hết về LAZY vì EAGER áp dụng ở mức mapping, không tắt được khi query, và sinh N+1 ngầm khi chạy JPQL không JOIN tới quan hệ đó. Sau đó fetch chủ động theo use case.

</details>

**Q5. `LazyInitializationException` là gì và xử lý thế nào?**
<details><summary>Đáp án</summary>

Là lỗi khi truy cập quan hệ lazy sau khi persistence context đã đóng, nên proxy không còn Session để chạy SELECT.

Cách đúng: fetch đủ trong transaction bằng JOIN FETCH/`@EntityGraph`, hoặc map sang DTO trong service. Cách sai: đổi sang EAGER, bật `enable_lazy_load_no_trans`, dựa vào OSIV.

</details>

**Q6. Open Session In View là gì, có nên dùng?**
<details><summary>Đáp án</summary>

Là pattern giữ EntityManager mở suốt HTTP request; Spring Boot bật mặc định. Nên tắt.

Nó che `LazyInitializationException` nhưng giữ connection tới hết request (dễ cạn pool), tạo N+1 ẩn lúc serialize, và chạy query ngoài transaction. Điểm cộng: biết dòng cảnh báo lúc khởi động của Boot.

</details>

**Q7. N+1 problem là gì? Có những cách giải nào?**
<details><summary>Đáp án</summary>

Một query lấy danh sách cha cộng N query lấy con khi truy cập quan hệ lazy của từng phần tử (hoặc do `@ManyToOne` EAGER).

Giải bằng JOIN FETCH, `@EntityGraph`, `default_batch_fetch_size`/`@BatchSize`, hoặc DTO projection. Điểm cộng: biết JOIN FETCH collection kèm phân trang bị cắt trong RAM (HHH90003004), và `MultipleBagFetchException` khi fetch hai `List`.

</details>

**Q8. Màn hình danh sách đơn hàng phân trang, mỗi đơn có khách hàng và các item. Thiết kế query thế nào?**
<details><summary>Đáp án</summary>

Khách hàng (`@ManyToOne`) JOIN FETCH được vì không làm tăng số row, phân trang vẫn đúng; item là collection nên không JOIN FETCH cùng `Pageable`.

Cách làm: query 1 lấy trang đơn hàng (kèm customer); query 2 load item theo danh sách id của trang (JOIN FETCH `where o.id in :ids`), hoặc bật `default_batch_fetch_size`. Nếu chỉ hiển thị thì dùng DTO projection, và cân nhắc `Slice` để bỏ COUNT.

</details>

**Q9. Vì sao IDENTITY làm mất batch insert? Nên dùng gì?**
<details><summary>Đáp án</summary>

Vì persistence context cần id ngay lúc `persist()`, mà với IDENTITY id chỉ có sau khi INSERT; Hibernate buộc phải INSERT ngay từng câu, không gom batch được.

Dùng SEQUENCE với pooled optimizer (`allocationSize` khớp `INCREMENT BY`), bật `jdbc.batch_size`, `order_inserts`, tham số rewrite batch của driver, và flush/clear định kỳ. Trên MySQL dùng `JdbcTemplate.batchUpdate` hoặc id sinh ở ứng dụng.

</details>

**Q10. Import 1 triệu bản ghi bằng JPA bị chậm và OOM. Tối ưu thế nào?**
<details><summary>Đáp án</summary>

OOM do persistence context giữ cả triệu entity và snapshot; chậm do từng INSERT chạy riêng và có thể có SELECT thừa.

Sửa: `flush()` + `clear()` mỗi 50 bản ghi; SEQUENCE pooled thay IDENTITY; bật batch size và `order_inserts`; rewrite batch ở driver; với ID tự gán thì `Persistable` để tránh `merge`. Khối lượng rất lớn thì dùng JDBC batch trực tiếp.

</details>

**Q11. Optimistic locking hoạt động thế nào? Xử lý exception ra sao?**
<details><summary>Đáp án</summary>

Entity có `@Version`; UPDATE thêm `where version = ?`; 0 row bị ảnh hưởng thì ném `OptimisticLockException`, Spring dịch thành `ObjectOptimisticLockingFailureException`.

Xử lý bằng retry toàn bộ transaction ở bean bên ngoài (mỗi lần là transaction mới, load lại entity), hoặc trả 409 cho client. Retry trong cùng transaction là vô nghĩa.

</details>

**Q12. Hai user cùng sửa một sản phẩm, user B ghi đè thay đổi của A mà không biết. Giải quyết thế nào?**
<details><summary>Đáp án</summary>

Đây là lost update qua nhiều request; dùng optimistic locking với version gửi qua client.

GET trả version (trong DTO hoặc `ETag`), PUT gửi lại version (hoặc `If-Match`), server so khớp và trả 409/412 nếu đã đổi. Pessimistic lock không dùng được vì không giữ lock qua nhiều request.

</details>

**Q13. Làm sao đảm bảo không bán vượt tồn kho khi nhiều request đồng thời?**
<details><summary>Đáp án</summary>

Tốt nhất là atomic conditional update: `update stock set qty = qty - 1 where id = ? and qty > 0`, rồi kiểm tra số row bị ảnh hưởng.

Phương án khác: `SELECT ... FOR UPDATE` (đúng nhưng hàng đợi lock dài trên hot row), hoặc optimistic lock (xung đột nhiều nên retry liên tục). Tránh đọc rồi tính trong Java rồi ghi, vì vẫn mất cập nhật kể cả ở REPEATABLE READ.

</details>

**Q14. Isolation level mặc định của MySQL và PostgreSQL? Các hiện tượng đọc là gì?**
<details><summary>Đáp án</summary>

MySQL InnoDB là REPEATABLE READ; PostgreSQL (và Oracle, SQL Server) là READ COMMITTED. Ba hiện tượng là dirty read, non-repeatable read, phantom read.

`Isolation.DEFAULT` của Spring dùng mặc định của DB, nên cùng code có thể hành xử khác. Điểm cộng: nêu write skew và bẫy InnoDB "SELECT đọc snapshot, UPDATE đọc bản mới nhất".

</details>

**Q15. Deadlock DB là gì, phòng tránh thế nào?**
<details><summary>Đáp án</summary>

Hai transaction giữ khoá mà bên kia cần và chờ nhau thành vòng tròn; DB phát hiện và rollback một nạn nhân.

Phòng: khoá theo thứ tự nhất quán (id nhỏ trước), transaction ngắn, index đủ để không khoá thừa, giảm gap lock ở MySQL. Retry nạn nhân có backoff, ở tầng ngoài transaction.

</details>

**Q16. Derived query hoạt động thế nào? Có bẫy gì?**
<details><summary>Đáp án</summary>

Spring Data phân tích tên method thành JPQL lúc khởi động, nên sai tên field là app fail ngay khi start.

Bẫy: tên quá dài nên chuyển sang `@Query`; `deleteBy...` load từng entity rồi xoá từng cái; `Containing` sinh `LIKE '%x%'` không dùng được index. Từ Spring Data 3, `PagingAndSortingRepository` không còn có `save()`.

</details>

**Q17. Projection là gì? Có những loại nào?**
<details><summary>Đáp án</summary>

Là cách chỉ lấy phần dữ liệu cần thay vì entity đầy đủ: interface (closed/open), class/record DTO, dynamic projection.

Closed interface và DTO chỉ select đúng cột; open projection dùng SpEL phải load cả entity. Projection không vào persistence context nên nhẹ nhất cho màn hình chỉ đọc.

</details>

**Q18. Page khác Slice thế nào? Offset pagination có vấn đề gì?**
<details><summary>Đáp án</summary>

Page chạy thêm `COUNT(*)` để biết tổng số trang; Slice lấy size + 1 dòng để biết còn trang sau, chỉ một query.

Offset bắt DB đọc rồi bỏ N dòng nên trang sâu rất chậm, và dữ liệu đổi giữa hai lần gọi gây trùng/sót. Keyset dùng `(created_at, id) < (:c, :id)` để seek thẳng, thời gian ổn định.

</details>

**Q19. Giải thích composite index và quy tắc leftmost prefix. Covering index là gì?**
<details><summary>Đáp án</summary>

Composite index sắp theo cột đầu trước rồi tới cột sau; chỉ seek được khi điều kiện bắt đầu từ cột trái nhất và liên tục, gặp cột khoảng thì các cột sau không seek được.

Covering index chứa đủ cột query cần nên không phải đọc bảng. Thiết kế: cột so sánh bằng trước, cột khoảng sau cùng; tránh `select *`; viết điều kiện sargable.

</details>

**Q20. Cấu hình HikariCP thế nào? Gặp "Connection is not available" thì làm gì?**
<details><summary>Đáp án</summary>

Mặc định 10 connection, chờ 30 giây; pool to không nhanh hơn. Bắt đầu từ `core × 2 + spindle` của DB server, tổng pool mọi instance nhỏ hơn `max_connections`, `max-lifetime` ngắn hơn timeout phía DB.

Gặp lỗi hết connection thì tìm transaction dài, OSIV, leak (bật `leak-detection-threshold`, xem metrics Hikari) trước khi tăng pool.

</details>

---

## Bẫy kinh điển (tóm tắt)

1. **"Muốn update phải gọi `save()`."** Sai, entity managed được dirty checking tự sinh UPDATE khi commit. Nói đúng: "`save()` chỉ cần cho entity mới hoặc detached."
2. **"Đổi sang EAGER là hết `LazyInitializationException`."** Sai, EAGER áp dụng toàn cục và gây N+1. Nói đúng: "Giữ LAZY, fetch đủ bằng JOIN FETCH/EntityGraph hoặc map sang DTO trong service."
3. **"Spring Boot không bật gì đặc biệt, lazy ở controller chạy được là bình thường."** Sai, nó chạy được nhờ OSIV bật mặc định và giữ connection suốt request. Nói đúng: "Tôi tắt `open-in-view` để tránh cạn pool và N+1 ẩn."
4. **"Thêm `Pageable` vào JOIN FETCH là có `LIMIT` trong SQL."** Sai, với collection fetch Hibernate load hết rồi cắt trong RAM. Nói đúng: "Query id theo trang trước rồi JOIN FETCH, hoặc dùng batch fetch size."
5. **"Đã set `batch_size` thì `saveAll` sẽ batch."** Sai nếu dùng IDENTITY, và `saveAll` chỉ là vòng lặp `save()`. Nói đúng: "Dùng SEQUENCE pooled, bật `order_inserts` và rewrite batch ở driver."
6. **"Bắt `OptimisticLockException` rồi thử lại ngay trong method."** Sai vì vẫn cầm version cũ và transaction đã bị đánh dấu rollback. Nói đúng: "Retry ở bean bên ngoài, mỗi lần là transaction mới."
7. **"Spring mặc định READ COMMITTED" / "REPEATABLE READ thì không mất cập nhật."** Sai: `Isolation.DEFAULT` theo DB, và ở InnoDB đọc rồi tính trong Java rồi ghi vẫn lost update. Nói đúng: "Dùng atomic update, `FOR UPDATE` hoặc `@Version`."
8. **"Hết connection thì tăng pool lên 100."** Sai, nguyên nhân thường là transaction dài, OSIV hoặc leak, và 100 × 20 pod có thể vượt sức DB. Nói đúng: "Tìm nguyên nhân giữ connection bằng metrics và leak detection trước."

---

## Checklist trước buổi phỏng vấn

- [ ] Giải thích được JPA vs Hibernate vs Spring Data JPA, và vì sao `EntityManager` inject vào singleton vẫn an toàn.
- [ ] Giải thích được persistence context, bốn trạng thái entity, và vì sao `merge` trả về object khác.
- [ ] Giải thích được dirty checking từng bước, flush khác commit, thứ tự SQL khi flush, và tác dụng của `readOnly = true`.
- [ ] Giải thích được `save()` chọn persist hay merge, và bẫy ID tự gán.
- [ ] Thuộc FetchType mặc định, giải thích được `LazyInitializationException`, cách sửa đúng/sai, và vì sao tắt OSIV.
- [ ] Giải thích được N+1, cách phát hiện, bốn cách sửa và giới hạn của JOIN FETCH (phân trang, `MultipleBagFetchException`).
- [ ] Giải thích được vì sao IDENTITY mất batch insert và cấu hình batch đúng.
- [ ] So sánh được optimistic vs pessimistic lock, cách retry đúng chỗ, atomic update cho tồn kho, và cách phòng deadlock.
- [ ] Nêu được các hiện tượng đọc, mức isolation, mặc định của MySQL/PostgreSQL, MVCC và bẫy InnoDB.
- [ ] Giải thích được derived query, projection, Page/Slice, offset vs keyset, composite/covering index, và cấu hình HikariCP.
