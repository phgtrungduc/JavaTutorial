# 07.2. Spring Data, SQL & Database cho Senior

> Mức độ ưu tiên: ⭐⭐⭐ (rất hay hỏi) — Thời gian ôn đề xuất: 8–10 giờ

## Mục lục

- [Checklist kiến thức cần nắm](#checklist-kiến-thức-cần-nắm)
- [Phần 1: Repository hierarchy](#phần-1-repository-hierarchy)
- [Phần 2: Derived query, @Query, @Modifying](#phần-2-derived-query-query-modifying)
- [Phần 3: Projections](#phần-3-projections)
- [Phần 4: Specification & Criteria API](#phần-4-specification--criteria-api)
- [Phần 5: Pageable, Page, Slice, keyset scrolling](#phần-5-pageable-page-slice-keyset-scrolling)
- [Phần 6: Auditing](#phần-6-auditing)
- [Phần 7: JdbcTemplate, NamedParameterJdbcTemplate, JdbcClient](#phần-7-jdbctemplate-namedparameterjdbctemplate-jdbcclient)
- [Phần 8: HikariCP – connection pool tuning](#phần-8-hikaricp--connection-pool-tuning)
- [Phần 9: Database migration – Flyway & Liquibase](#phần-9-database-migration--flyway--liquibase)
- [Phần 10: Index – B-tree, composite, covering](#phần-10-index--b-tree-composite-covering)
- [Phần 11: EXPLAIN và tối ưu query](#phần-11-explain-và-tối-ưu-query)
- [Phần 12: Transaction isolation trong DB thực tế](#phần-12-transaction-isolation-trong-db-thực-tế)
- [Phần 13: Deadlock trong DB](#phần-13-deadlock-trong-db)
- [Phần 14: Pagination offset vs keyset](#phần-14-pagination-offset-vs-keyset)
- [Phần 15: Replication, partitioning, sharding](#phần-15-replication-partitioning-sharding)
- [Phần 16: SQL vs NoSQL, Redis cơ bản](#phần-16-sql-vs-nosql-redis-cơ-bản)
- [Góc nhìn từ .NET](#góc-nhìn-từ-net)
- [Câu hỏi phỏng vấn thường gặp](#câu-hỏi-phỏng-vấn-thường-gặp)
- [Bẫy thường gặp & câu hỏi follow-up](#bẫy-thường-gặp--câu-hỏi-follow-up)
- [Bài tập thực hành](#bài-tập-thực-hành)
- [Tài liệu tham khảo](#tài-liệu-tham-khảo)

## Checklist kiến thức cần nắm

- [ ] Vẽ được cây kế thừa repository trong Spring Data 3.x, và biết từ 3.0 `PagingAndSortingRepository` không còn kế thừa `CrudRepository`.
- [ ] Giải thích được Spring Data tạo implementation cho một interface repository thế nào (proxy kết hợp `SimpleJpaRepository`).
- [ ] Viết được derived query method, biết giới hạn của nó và khi nào nên chuyển sang `@Query`.
- [ ] Phân biệt được `@Query` dạng JPQL với native SQL, và giải thích được vì sao câu UPDATE/DELETE cần `@Modifying` kèm `clearAutomatically`.
- [ ] Phân biệt được các loại projection: interface (closed và open), class/record DTO, dynamic projection, và biết loại nào thực sự giảm số cột được select.
- [ ] Dùng được `Specification` (bọc Criteria API) để làm màn hình tìm kiếm có nhiều điều kiện tuỳ chọn.
- [ ] Giải thích được `Page`, `Slice` và `Window` (keyset scrolling) khác nhau ra sao, và vì sao COUNT trên bảng lớn rất đắt.
- [ ] Cấu hình được auditing: `@EnableJpaAuditing`, `@CreatedDate`, `@LastModifiedBy`, `AuditorAware`, và biết khi nào auditing không chạy.
- [ ] Dùng được `JdbcTemplate`, `NamedParameterJdbcTemplate`, `JdbcClient` (Spring 6.1) và biết khi nào nên dùng chúng thay cho JPA.
- [ ] Giải thích được các tham số chính của HikariCP, cách ước lượng pool size, và cách chẩn đoán lỗi hết connection.
- [ ] Giải thích được Flyway/Liquibase, migration versioned và repeatable, và chiến lược migration không downtime (expand–contract).
- [ ] Giải thích được B-tree index, composite index, quy tắc leftmost prefix, covering index, và các trường hợp index không được dùng.
- [ ] Đọc được `EXPLAIN` / `EXPLAIN ANALYZE` của PostgreSQL và `EXPLAIN` của MySQL để tìm điểm nghẽn.
- [ ] Nhớ isolation mặc định: MySQL InnoDB là REPEATABLE READ, PostgreSQL/Oracle/SQL Server là READ COMMITTED, và giải thích được hệ quả.
- [ ] Giải thích được MVCC, và gap lock / next-key lock của InnoDB.
- [ ] Giải thích được nguyên nhân deadlock, cách DB phát hiện, cách phòng tránh và retry đúng chỗ.
- [ ] So sánh được offset pagination với keyset (seek) pagination.
- [ ] Giải thích được replication (read replica, replication lag), partitioning và sharding, và thứ tự nên áp dụng chúng.
- [ ] Biết khi nào chọn SQL, khi nào chọn NoSQL; nắm Redis cơ bản: kiểu dữ liệu, use case, eviction, persistence, các cache pattern.

---

## Phần 1: Repository hierarchy

### 1.1. Bài toán: viết DAO cho từng entity thì lặp lại

Trước Spring Data, mỗi entity cần một class DAO (Data Access Object) với các method gần như y hệt nhau: `save`, `findById`, `findAll`, `delete`, `count`... Mười entity là mười class gần giống nhau, chỉ khác tên kiểu dữ liệu.

**Spring Data** giải quyết bằng cách để bạn chỉ khai báo **interface**, còn class hiện thực thì Spring tự tạo lúc runtime:

```java
public interface OrderRepository extends JpaRepository<Order, Long> {
    List<Order> findByStatus(OrderStatus status);   // không cần viết code hiện thực
}
```

Chỉ hai dòng, bạn đã có hơn chục method CRUD, phân trang, sắp xếp, và một query theo status.

### 1.2. Cây kế thừa (Spring Data 3.x – Spring Boot 3)

```
                    Repository<T, ID>            (marker interface)
                   /                 \
     CrudRepository<T, ID>     PagingAndSortingRepository<T, ID>   ← từ 3.0 KHÔNG còn extends CrudRepository
            |                              |
     ListCrudRepository<T, ID>   ListPagingAndSortingRepository<T, ID>   (3.0+: trả List thay vì Iterable)
            \                              /
             \                            /    + QueryByExampleExecutor<T>
                    JpaRepository<T, ID>
```

Đọc từ trên xuống:

1. **`Repository<T, ID>`** là **marker interface**, tức interface rỗng chỉ dùng để "đánh dấu". Nó không có method nào. Extend nó nghĩa là "đây là repository, Spring hãy tạo implementation", và bạn chỉ có những method bạn tự khai báo.
2. **`CrudRepository`** thêm các thao tác CRUD cơ bản: `save`, `saveAll`, `findById`, `existsById`, `findAll`, `count`, `deleteById`, `delete`... Các method trả nhiều phần tử dùng kiểu `Iterable`.
3. **`ListCrudRepository`** (từ 3.0) giống hệt nhưng trả `List` thay vì `Iterable`, cho tiện dùng.
4. **`PagingAndSortingRepository`** thêm `findAll(Sort)` và `findAll(Pageable)`.
5. **`JpaRepository`** gộp tất cả và thêm các method đặc thù của JPA: `flush`, `saveAndFlush`, `saveAllAndFlush`, `deleteAllInBatch`, `deleteAllByIdInBatch`, `getReferenceById`, và `findAll(Example)` (Query by Example).

| Interface | Cung cấp |
|---|---|
| `Repository` | Interface đánh dấu, không có method; chỉ có các derived query bạn tự khai báo |
| `CrudRepository` | `save`, `saveAll`, `findById`, `existsById`, `findAll` (trả `Iterable`), `count`, `deleteById`, `delete`... |
| `ListCrudRepository` | Giống `CrudRepository` nhưng trả `List` |
| `PagingAndSortingRepository` | `findAll(Sort)`, `findAll(Pageable)` |
| `JpaRepository` | Thêm `flush`, `saveAndFlush`, `saveAllAndFlush`, `deleteAllInBatch`, `deleteAllByIdInBatch`, `getReferenceById`, `findAll(Example)` |

> ⚠️ **Khác biệt Boot 2 → Boot 3 hay bị hỏi**: trong Spring Data 2.x, `PagingAndSortingRepository` kế thừa `CrudRepository`. Từ 3.0 hai interface tách rời. Một repository chỉ extend `PagingAndSortingRepository` sẽ **không có** `save()`, và code cũ sẽ lỗi biên dịch khi nâng cấp. `JpaRepository` vẫn có đủ mọi thứ.

**Best practice**: nếu muốn kiểm soát chặt API của repository (ví dụ theo DDD, không cho phép xoá aggregate), hãy extend `Repository` và chỉ khai báo những method thật sự cần, hoặc dùng annotation `@RepositoryDefinition`. Extend `JpaRepository` là "mở cửa" cho mọi người gọi `deleteAll()`.

> 💡 **Liên hệ .NET**: trong EF Core, `DbSet<T>` bản thân đã đóng vai trò repository, và nhiều team tự viết thêm lớp `IRepository<T>` generic. Spring Data đi xa hơn: bạn không viết class nào, chỉ khai báo interface.

### 1.3. Spring Data tạo implementation thế nào

Interface không thể chạy được, vậy khi bạn gọi `orderRepository.findByStatus(PAID)`, code nào thực sự chạy? Từng bước:

1. Lúc khởi động, `@EnableJpaRepositories` (Spring Boot tự bật) quét tìm mọi interface extend `Repository`.
2. Với mỗi interface, `JpaRepositoryFactoryBean` tạo một **JDK dynamic proxy**, tức một object được sinh lúc runtime và implement interface đó. Mọi lời gọi method trên interface đều đi vào proxy này.
3. Với các method CRUD chuẩn (`save`, `findById`...), proxy chuyển lời gọi tới **`SimpleJpaRepository`**, một class có sẵn của Spring Data. Class này được đánh `@Transactional(readOnly = true)` ở mức class, còn các method ghi được đánh `@Transactional` riêng.
4. Với các method bạn tự khai báo, Spring dùng `QueryLookupStrategy`: nếu method có `@Query` thì dùng câu query đó; nếu không, nó **phân tích tên method** thành query (dùng class `PartTree`). Việc phân tích này diễn ra **lúc khởi động**, nên nếu bạn viết sai tên field (`findByStauts`), ứng dụng sẽ **fail ngay khi start**. Đây là cơ chế "fail fast", tốt hơn nhiều so với lỗi lúc chạy.
5. Nếu bạn cần logic tuỳ chỉnh phức tạp, Spring Data cho phép **custom implementation**: tạo interface `XxxRepositoryCustom` và class `XxxRepositoryCustomImpl` (bắt buộc hậu tố `Impl`). Spring tìm class này và ghép nó vào proxy.

```java
public interface OrderRepositoryCustom {
    List<Order> searchComplex(OrderFilter filter);
}

// Spring Data tìm class có hậu tố "Impl" và ghép vào proxy
class OrderRepositoryCustomImpl implements OrderRepositoryCustom {
    @PersistenceContext
    private EntityManager em;

    @Override
    public List<Order> searchComplex(OrderFilter filter) {
        // dùng Criteria API, Querydsl, native SQL...
        return em.createQuery("select o from Order o", Order.class).getResultList();
    }
}

public interface OrderRepository extends JpaRepository<Order, Long>, OrderRepositoryCustom { }
```

Khi bạn gọi `orderRepository.searchComplex(filter)`, proxy nhận ra method thuộc `OrderRepositoryCustom` và chuyển sang `OrderRepositoryCustomImpl`. Gọi `orderRepository.save(o)` thì chuyển sang `SimpleJpaRepository`.

```
orderRepository (proxy)
   ├── save(), findById(), ...      ──▶ SimpleJpaRepository
   ├── findByStatus() (derived)     ──▶ query sinh từ tên method lúc khởi động
   ├── method có @Query             ──▶ query bạn viết
   └── searchComplex() (custom)     ──▶ OrderRepositoryCustomImpl
```

**Khi phỏng vấn, trả lời gọn như sau:** *"Spring Data cho phép chỉ khai báo interface repository; lúc khởi động nó tạo JDK dynamic proxy cho mỗi interface. Method CRUD chuẩn được chuyển cho `SimpleJpaRepository`, method có `@Query` dùng query đó, còn derived query được phân tích từ tên method ngay lúc khởi động nên sai tên field là app fail khi start. Logic phức tạp thì viết custom implementation với hậu tố `Impl`. Từ Spring Data 3, `PagingAndSortingRepository` không còn kế thừa `CrudRepository`, và có thêm `ListCrudRepository` trả `List`."*

---

## Phần 2: Derived query, @Query, @Modifying

### 2.1. Derived query methods

**Derived query** là query được Spring Data "suy ra" từ tên method. Bạn đặt tên theo quy ước, Spring sinh JPQL tương ứng:

```java
public interface UserRepository extends JpaRepository<User, Long> {

    Optional<User> findByEmail(String email);
    // → select u from User u where u.email = ?1

    List<User> findByStatusAndCreatedAtAfter(Status status, Instant from);
    // → ... where u.status = ?1 and u.createdAt > ?2

    List<User> findTop10ByOrderByCreatedAtDesc();
    // → ... order by u.createdAt desc, chỉ lấy 10 dòng

    boolean existsByEmailIgnoreCase(String email);

    long countByStatus(Status status);

    List<User> findByNameContainingIgnoreCase(String keyword); // LIKE %keyword% → không dùng được index B-tree

    List<User> findByDepartmentNameIn(Collection<String> names); // đi qua quan hệ: department.name

    @Transactional
    long deleteByStatus(Status status); // load từng entity rồi remove từng cái!
}
```

Cấu trúc tên: một tiền tố (`find...By`, `exists...By`, `count...By`, `delete...By`), tiếp theo là điều kiện ghép từ tên property và từ khoá. Các từ khoá hay dùng: `And`, `Or`, `Between`, `LessThan`, `GreaterThanEqual`, `IsNull`, `IsNotNull`, `Like`, `StartingWith`, `EndingWith`, `Containing`, `In`, `NotIn`, `True`, `False`, `IgnoreCase`, `OrderBy...Asc/Desc`, `First`/`Top`, `Distinct`.

Kiểu trả về được hỗ trợ: `T`, `Optional<T>`, `List<T>`, `Stream<T>` (phải đóng stream và phải chạy trong transaction), `Page<T>`, `Slice<T>`, `Window<T>`, hoặc một projection (Phần 3).

**Giới hạn và bẫy:**

- **Tên method dài như câu văn** thì khó đọc. Ví dụ `findByStatusAndCustomerRegionAndCreatedAtBetweenOrderByTotalDesc` đã là dấu hiệu nên chuyển sang `@Query`.
- **`deleteBy...` dạng derived chậm hơn bạn nghĩ.** Spring Data **load từng entity lên rồi gọi `remove` từng cái** (để cascade và lifecycle callback được chạy). Xoá 100.000 dòng là 100.000 entity được load. Nếu không cần cascade hay callback, hãy dùng `@Modifying @Query("delete ...")`.
- **Method trả về một `T` nhưng query ra nhiều dòng** sẽ ném `IncorrectResultSizeDataAccessException`.
- **`Containing`** sinh ra `LIKE '%x%'`, mà B-tree index không phục vụ được (Phần 10.5).

### 2.2. `@Query` – JPQL vs native

Khi derived query không đủ, bạn tự viết query bằng `@Query`. Có hai lựa chọn: **JPQL** (viết trên tên entity và field Java) hoặc **native SQL** (SQL thật của DB).

```java
public interface OrderRepository extends JpaRepository<Order, Long> {

    // JPQL: dùng tên entity/field Java, portable giữa DB, được Hibernate validate lúc khởi động
    @Query("select o from Order o join fetch o.customer c where c.email = :email and o.status = :status")
    List<Order> findByCustomerEmail(@Param("email") String email, @Param("status") OrderStatus status);

    // Native: SQL thật của DB, dùng được tính năng riêng (window function, JSON, CTE, hint)
    @Query(value = """
            select * from orders o
            where o.created_at >= :from
            order by o.created_at desc
            limit :limit
            """, nativeQuery = true)
    List<Order> findRecentNative(@Param("from") Instant from, @Param("limit") int limit);

    // Native + phân trang: cần countQuery
    @Query(value = "select * from orders where status = :status",
           countQuery = "select count(*) from orders where status = :status",
           nativeQuery = true)
    Page<Order> findByStatusNative(@Param("status") String status, Pageable pageable);

    // SpEL: #{#entityName} hữu ích cho repository generic
    @Query("select e from #{#entityName} e where e.deleted = false")
    List<Order> findActive();
}
```

Vài điểm trong ví dụ:
- Với native query trả về `Page`, bạn nên tự cung cấp `countQuery`, vì Spring Data không phải lúc nào cũng tự sinh đúng câu đếm từ một câu SQL tuỳ ý.
- `#{#entityName}` là biểu thức **SpEL** (Spring Expression Language), được thay bằng tên entity của repository. Hữu ích khi viết một repository cha generic dùng chung cho nhiều entity.

So sánh:

| | JPQL / HQL | Native SQL |
|---|---|---|
| Ngôn ngữ | Viết theo tên entity và field Java | SQL của một DB cụ thể |
| Kiểm tra cú pháp | Lúc khởi động (sai tên field là app fail khi start) | Chỉ khi chạy tới |
| Chạy được trên DB khác | Có | Không |
| Tính năng riêng của DB | Hạn chế (HQL của Hibernate 6 đã hỗ trợ CTE, window function, set operation...) | Đầy đủ |
| Kết quả | Entity managed hoặc DTO | Entity, `Object[]`, `Tuple`, interface projection |
| Flush trước khi chạy | Chỉ khi các bảng liên quan có thay đổi (query space) | Hibernate có thể flush toàn bộ vì không biết câu SQL đụng bảng nào |

> ⚠️ **SQL injection**: luôn dùng tham số bind (`:param` hoặc `?1`). Không bao giờ nối chuỗi đầu vào vào `@Query` hay `em.createQuery("... " + input)`. Riêng **sắp xếp động** theo yêu cầu client thì phải cẩn thận đặc biệt, vì tên cột trong `ORDER BY` **không bind được** bằng tham số. Cách đúng là whitelist: chỉ chấp nhận những tên field đã được kiểm tra, rồi dùng `Sort.by(...)`.

### 2.3. `@Modifying`

Mặc định Spring Data coi mọi `@Query` là câu SELECT. Muốn chạy UPDATE hay DELETE, bạn phải đánh dấu bằng `@Modifying`:

```java
@Modifying(clearAutomatically = true, flushAutomatically = true)
@Transactional
@Query("update User u set u.status = :status where u.lastLoginAt < :before")
int deactivateInactive(@Param("status") Status status, @Param("before") Instant before);
```

Giá trị trả về `int` là số dòng bị ảnh hưởng.

Những điều cần nhớ:

1. **Bắt buộc** cho UPDATE, DELETE và INSERT (native) viết bằng `@Query`. Thiếu nó, Spring Data cố chạy như một câu SELECT và báo lỗi.
2. **Phải có transaction ghi.** `SimpleJpaRepository` chỉ đánh `@Transactional(readOnly = true)` ở mức class, và điều đó không đủ cho custom query ghi dữ liệu. Hãy đặt `@Transactional` trên method này, hoặc ở tầng service gọi nó.
3. **`flushAutomatically = true`**: flush các thay đổi đang chờ trong persistence context **trước khi** chạy câu bulk, để câu bulk thấy dữ liệu mới nhất.
4. **`clearAutomatically = true`**: clear persistence context **sau khi** chạy, để các lần đọc sau không lấy phải entity cũ đã nằm sẵn trong bộ nhớ.
5. Bulk update **bỏ qua** `@Version`, lifecycle callback, auditing và cascade (chi tiết trong file `07-data-access/01-jpa-hibernate.md`, Phần 9.6).

**Khi phỏng vấn, trả lời gọn như sau:** *"Derived query được Spring Data phân tích từ tên method lúc khởi động, hợp cho query đơn giản; khi tên quá dài hoặc cần join, tôi chuyển sang `@Query`. JPQL viết trên entity, portable và được kiểm tra lúc khởi động; native SQL dùng khi cần tính năng riêng của DB, đổi lại mất portability và phải tự viết countQuery cho phân trang. Câu UPDATE/DELETE phải có `@Modifying` và transaction; tôi bật `clearAutomatically` để không đọc dữ liệu cũ trong persistence context. Cần nhớ `deleteBy` derived load từng entity rồi xoá từng cái, và `ORDER BY` động phải whitelist vì không bind được."*

---

## Phần 3: Projections

### 3.1. Bài toán: chỉ cần 3 cột mà phải load cả entity 40 cột

Màn hình danh sách người dùng chỉ hiển thị id, email và tên phòng ban. Nhưng `userRepository.findByStatus(ACTIVE)` load cả entity `User` với 40 cột, đưa vào persistence context, tạo snapshot cho dirty checking. Tất cả chỉ để lấy 3 giá trị.

**Projection** là cơ chế chỉ lấy một phần dữ liệu thay vì entity đầy đủ. Spring Data hỗ trợ nhiều loại.

### 3.2. Interface-based projection (closed)

Bạn khai báo một interface chỉ gồm các getter cần thiết, và dùng nó làm kiểu trả về:

```java
public interface UserSummary {
    Long getId();
    String getEmail();
    DepartmentInfo getDepartment(); // nested projection

    interface DepartmentInfo {
        String getName();
    }
}

List<UserSummary> findByStatus(Status status);
```

Spring Data tạo proxy implement `UserSummary` cho mỗi dòng kết quả.

- **Closed projection** là projection mà mọi getter đều khớp trực tiếp với một field của entity. Vì Spring Data biết chính xác cần những field nào, nó **chỉ select đúng các cột đó**. Đây là loại tối ưu.
- **Nested projection** cho quan hệ (như `getDepartment()` ở trên): tuỳ phiên bản và loại quan hệ, Spring Data có thể vẫn select toàn bộ entity con. Hãy bật log SQL để kiểm tra.

### 3.3. Open projection (SpEL) – cẩn thận

**Open projection** là projection có getter tính toán bằng biểu thức SpEL:

```java
public interface UserView {
    @Value("#{target.firstName + ' ' + target.lastName}")
    String getFullName();
}
```

Nhìn có vẻ tiện, nhưng có cái bẫy: vì biểu thức SpEL có thể truy cập **bất kỳ** field nào qua `target`, Spring Data không biết trước cần cột nào, nên nó phải **load toàn bộ entity** rồi mới tính biểu thức. Mọi lợi ích tối ưu select đều mất.

Nếu chỉ cần ghép từ các getter khác, hãy dùng **default method** của interface. Projection vẫn là closed:

```java
public interface UserName {
    String getFirstName();
    String getLastName();
    default String getFullName() { return getFirstName() + " " + getLastName(); } // vẫn là closed projection
}
```

Ở đây Spring Data thấy chỉ có `firstName` và `lastName` là getter trừu tượng, nên chỉ select hai cột đó. `getFullName()` là code Java chạy sau khi đã có dữ liệu.

### 3.4. Class-based (DTO / record) projection

Thay vì interface, bạn dùng một class hoặc record:

```java
public record OrderRow(Long id, String customerName, BigDecimal total) {}

// Derived query: Spring Data tự map theo tên tham số constructor (record) với field entity
List<OrderRow> findByStatus(OrderStatus status); // chỉ khi thuộc tính khớp trực tiếp entity

// JPQL constructor expression – phổ biến và rõ ràng nhất
@Query("select new com.example.dto.OrderRow(o.id, c.name, o.total) from Order o join o.customer c where o.status = :s")
List<OrderRow> findRows(@Param("s") OrderStatus s);
```

Cách thứ nhất chỉ hoạt động khi tên tham số constructor khớp trực tiếp với field của entity. Trong ví dụ, `customerName` không phải field của `Order`, nên trường hợp này phải dùng cách thứ hai: **constructor expression** `select new <tên class đầy đủ>(...)` trong JPQL, cách rõ ràng và phổ biến nhất.

DTO **không được persistence context quản lý**: không dirty checking, không lazy loading, không snapshot. Đây là loại nhẹ nhất.

### 3.5. Dynamic projection

Khi cùng một query cần trả về nhiều dạng khác nhau tuỳ chỗ gọi, bạn có thể truyền kiểu mong muốn làm tham số:

```java
<T> List<T> findByStatus(OrderStatus status, Class<T> type);

// gọi
List<OrderRow> rows = repo.findByStatus(OrderStatus.PAID, OrderRow.class);
List<Order> entities = repo.findByStatus(OrderStatus.PAID, Order.class);
```

Màn hình danh sách gọi với `OrderRow.class` để lấy dữ liệu nhẹ; luồng xử lý nghiệp vụ gọi với `Order.class` để lấy entity có thể sửa.

### 3.6. Tuple / native projection

Native query cũng dùng được với interface projection. Điều kiện: **alias của cột phải khớp tên getter** (bỏ tiền tố `get`):

```java
@Query(value = "select c.name as name, sum(o.total) as revenue from orders o join customer c on c.id = o.customer_id group by c.name",
       nativeQuery = true)
List<RevenueByCustomer> revenue();

interface RevenueByCustomer { String getName(); BigDecimal getRevenue(); }
```

Alias `name` khớp `getName()`, alias `revenue` khớp `getRevenue()`.

Bảng tóm tắt:

| Loại projection | Select ít cột? | Ghi chú |
|---|---|---|
| Interface closed | Có | Getter khớp field; có thể thêm default method |
| Interface open (`@Value` SpEL) | Không, load cả entity | Tránh dùng nếu mục tiêu là tối ưu |
| Class / record DTO | Có | Constructor expression trong JPQL là cách rõ ràng nhất |
| Dynamic (`Class<T>`) | Tuỳ kiểu truyền vào | Một method phục vụ nhiều dạng kết quả |
| Native + interface | Có | Alias cột phải khớp tên getter |

**Khi phỏng vấn, trả lời gọn như sau:** *"Projection là chỉ lấy phần dữ liệu cần thay vì entity đầy đủ. Interface projection dạng closed cho phép Spring Data chỉ select đúng các cột; dạng open dùng `@Value` SpEL thì phải load cả entity nên mất lợi ích, tôi thay bằng default method. Với DTO tôi hay dùng record kèm constructor expression trong JPQL. Projection không vào persistence context nên không có dirty checking hay lazy loading, rất hợp cho màn hình chỉ đọc."*

---

## Phần 4: Specification & Criteria API

### 4.1. Bài toán: màn hình tìm kiếm có 10 điều kiện tuỳ chọn

Màn hình tìm sản phẩm có các ô: danh mục, khoảng giá, từ khoá, thương hiệu, còn hàng hay không... Người dùng có thể điền bất kỳ tổ hợp nào. Các cách "ngây thơ" đều có vấn đề:

- **Derived query**: với 10 điều kiện tuỳ chọn, số tổ hợp là 2^10 = 1.024 method. Không khả thi.
- **Nối chuỗi JPQL**: `if (category != null) jpql += " and p.category = '" + category + "'"`. Dễ sai cú pháp, và nếu nối thẳng giá trị thì mở cửa cho SQL injection.

**Criteria API** là API của JPA cho phép dựng query bằng code Java (thay vì chuỗi). **`Specification`** của Spring Data bọc Criteria API thành các "mảnh điều kiện" nhỏ, ghép lại được với nhau bằng `and`, `or`, `not`.

### 4.2. Ví dụ đầy đủ

```java
public interface ProductRepository extends JpaRepository<Product, Long>,
                                           JpaSpecificationExecutor<Product> { }

public final class ProductSpecs {
    private ProductSpecs() {}

    public static Specification<Product> hasCategory(String category) {
        return (root, query, cb) -> category == null ? null           // null = bỏ qua điều kiện
                : cb.equal(root.get("category"), category);
    }

    public static Specification<Product> priceBetween(BigDecimal min, BigDecimal max) {
        return (root, query, cb) -> {
            if (min == null && max == null) return null;
            if (min == null) return cb.lessThanOrEqualTo(root.get("price"), max);
            if (max == null) return cb.greaterThanOrEqualTo(root.get("price"), min);
            return cb.between(root.get("price"), min, max);
        };
    }

    public static Specification<Product> nameContains(String kw) {
        return (root, query, cb) -> kw == null ? null
                : cb.like(cb.lower(root.get("name")), "%" + kw.toLowerCase() + "%"); // bind param, an toàn injection
    }
}

@Service
@RequiredArgsConstructor
public class ProductSearchService {
    private final ProductRepository repo;

    @Transactional(readOnly = true)
    public Page<Product> search(ProductFilter f, Pageable pageable) {
        Specification<Product> spec = ProductSpecs.hasCategory(f.category())
                .and(ProductSpecs.priceBetween(f.min(), f.max()))
                .and(ProductSpecs.nameContains(f.keyword()));
        return repo.findAll(spec, pageable);
    }
}
```

Cách đọc một Specification: nó là một lambda nhận ba tham số.
- `root`: đại diện cho entity gốc của query (`Product`). `root.get("price")` nghĩa là "field price của product".
- `query`: chính câu query đang dựng, dùng khi cần thêm `distinct`, `orderBy`, hoặc fetch.
- `cb` (`CriteriaBuilder`): "nhà máy" tạo ra các điều kiện như `equal`, `between`, `like`.

Lambda trả về một `Predicate`, tức một điều kiện WHERE. Khi người dùng chỉ điền danh mục và từ khoá, `priceBetween` trả `null`, và câu SQL sinh ra chỉ có hai điều kiện.

Các điểm cần lưu ý:

- **Predicate trả `null` được Spring Data bỏ qua** khi ghép bằng `and`/`or`. Đây là cách tự nhiên để biểu diễn "điều kiện tuỳ chọn".
- **Giá trị được bind làm tham số**, không nối chuỗi, nên an toàn với SQL injection (kể cả `"%" + kw + "%"` ở trên: chuỗi đó được truyền làm tham số của `LIKE`).
- **Tên field dạng String không type-safe**: gõ sai `"prcie"` chỉ phát hiện khi chạy. Có thể sinh **JPA Static Metamodel** (các class như `Product_` với field `Product_.price`) bằng annotation processor `hibernate-jpamodelgen`, để trình biên dịch bắt lỗi.
- **Fetch join trong Specification kết hợp phân trang** cần xử lý đặc biệt. Khi dùng `findAll(spec, pageable)`, Spring Data chạy **hai** query: một lấy dữ liệu, một đếm tổng. Specification được áp dụng cho **cả hai**. Nhưng fetch join trong câu COUNT là vô nghĩa và gây lỗi. Vì vậy phải kiểm tra loại kết quả của query để chỉ fetch ở query lấy dữ liệu:

```java
(root, query, cb) -> {
    if (Long.class != query.getResultType() && long.class != query.getResultType()) {
        root.fetch("category", JoinType.LEFT); // chỉ fetch cho query lấy dữ liệu
    }
    return null;
};
```

### 4.3. Các lựa chọn khác

| Công cụ | Ưu điểm | Nhược điểm |
|---|---|---|
| Specification / Criteria | Có sẵn, theo chuẩn JPA | Dài dòng; tên field là chuỗi nếu không dùng metamodel |
| Querydsl (`QuerydslPredicateExecutor`) | Type-safe, cú pháp fluent dễ đọc | Cần sinh code; dự án gốc cập nhật chậm (có bản fork của OpenFeign) |
| Query by Example | Rất đơn giản: truyền một object mẫu | Hạn chế: không hỗ trợ khoảng giá trị, không OR phức tạp |
| jOOQ | SQL type-safe đầy đủ, sinh code từ schema DB | Là thư viện riêng; cần bản thương mại khi dùng với DB thương mại |

> 💡 **Liên hệ .NET**: đây là chỗ dev .NET sẽ thấy nhớ LINQ nhất. Với `IQueryable`, bạn chỉ cần `if (x != null) query = query.Where(p => p.Category == x);` là xong, type-safe sẵn. Specification làm được việc tương tự nhưng dài dòng hơn nhiều.

**Khi phỏng vấn, trả lời gọn như sau:** *"Với filter động nhiều điều kiện tuỳ chọn, tôi dùng Specification bọc Criteria API. Mỗi điều kiện là một Specification nhỏ, trả null khi không có giá trị để được bỏ qua, rồi ghép bằng `and`/`or`; giá trị luôn được bind nên an toàn injection. Nhược điểm là dài dòng và tên field dạng chuỗi, khắc phục bằng static metamodel. Khi kết hợp với phân trang thì count query cũng chạy Specification, nên fetch join phải kiểm tra `getResultType()`. Nếu muốn type-safe hơn có thể dùng Querydsl hoặc jOOQ."*

---

## Phần 5: Pageable, Page, Slice, keyset scrolling

### 5.1. Bài toán: không thể trả về 2 triệu dòng một lúc

Bảng `orders` có 2 triệu dòng. API danh sách đơn hàng phải trả về từng "trang" nhỏ. Spring Data biểu diễn yêu cầu phân trang bằng **`Pageable`** (gồm số trang, kích thước trang và cách sắp xếp), và trả kết quả dưới ba dạng: `Page`, `Slice`, `Window`.

```java
Pageable pageable = PageRequest.of(0, 20, Sort.by("createdAt").descending().and(Sort.by("id")));

Page<Order> page = repo.findByStatus(OrderStatus.PAID, pageable);   // data query + COUNT query
Slice<Order> slice = repo.findSliceByStatus(OrderStatus.PAID, pageable); // lấy size+1 để biết hasNext, không COUNT
```

`PageRequest.of(0, 20, ...)` nghĩa là trang đầu tiên (đánh số từ 0), mỗi trang 20 dòng, sắp xếp theo `createdAt` giảm dần, rồi theo `id` để thứ tự luôn xác định.

### 5.2. `Page` vs `Slice` vs `Window`

**`Page<T>`** biết **tổng số phần tử và tổng số trang**. Để có con số đó, Spring Data chạy **hai query**: một query lấy dữ liệu (`LIMIT 20 OFFSET ...`) và một query `SELECT COUNT(*)` với cùng điều kiện. Trên bảng lớn với điều kiện phức tạp, câu COUNT có thể còn chậm hơn cả câu lấy dữ liệu.

**`Slice<T>`** chỉ biết **có trang tiếp theo hay không**. Mẹo của nó: thay vì lấy 20 dòng, nó lấy **21 dòng**. Nếu nhận được đủ 21 dòng thì chắc chắn còn trang sau; nó trả về 20 dòng đầu và `hasNext() = true`. Chỉ một query, không COUNT.

**`Window<T>`** (Spring Data 3.1+) hỗ trợ **keyset scrolling**: thay vì "bỏ qua N dòng", nó nhớ vị trí dòng cuối cùng và lấy tiếp từ đó (chi tiết ở Phần 14).

| | `Page<T>` | `Slice<T>` | `Window<T>` (Spring Data 3.1+) |
|---|---|---|---|
| Biết tổng số phần tử / số trang | Có, nhờ câu COUNT | Không | Không |
| Chi phí | Hai query; COUNT trên bảng lớn rất đắt | Một query (lấy size + 1 dòng) | Một query |
| Kỹ thuật | OFFSET | OFFSET | OFFSET hoặc **keyset** |
| Giao diện phù hợp | Bảng có thanh số trang 1, 2, 3... | Cuộn vô hạn, nút "Xem thêm" | Cuộn vô hạn, export dữ liệu, bảng rất lớn |

### 5.3. Keyset scrolling với Spring Data 3.1+

```java
public interface OrderRepository extends JpaRepository<Order, Long> {
    Window<Order> findFirst20ByStatusOrderByCreatedAtDescIdDesc(OrderStatus status, ScrollPosition position);
}

// Lần đầu
Window<Order> w = repo.findFirst20ByStatusOrderByCreatedAtDescIdDesc(PAID, ScrollPosition.keyset());
// Trang tiếp theo
if (w.hasNext()) {
    Window<Order> next = repo.findFirst20ByStatusOrderByCreatedAtDescIdDesc(PAID, w.positionAt(w.size() - 1));
}
```

Lần đầu truyền `ScrollPosition.keyset()` (vị trí bắt đầu). Các lần sau truyền vị trí của phần tử cuối cùng trong window trước, `w.positionAt(w.size() - 1)`. Spring Data dùng giá trị `createdAt` và `id` của phần tử đó để sinh điều kiện "lấy những dòng đứng sau nó".

### 5.4. Các lưu ý khi đưa ra API

- **Luôn giới hạn kích thước trang.** Khi Spring bind `Pageable` từ tham số request (`?page=0&size=20`), kích thước bị giới hạn bởi `spring.data.web.pageable.max-page-size` (mặc định 2000). Đừng để client xin một trang 1 triệu dòng.
- **Không trả `PageImpl` thẳng ra JSON.** Từ Spring Data 3.3, serialize trực tiếp `PageImpl` bị cảnh báo vì cấu trúc JSON của nó không được đảm bảo ổn định giữa các phiên bản. Khuyến nghị dùng `@EnableSpringDataWebSupport(pageSerializationMode = VIA_DTO)`, hoặc tự định nghĩa DTO phân trang của riêng bạn.

**Khi phỏng vấn, trả lời gọn như sau:** *"`Page` chạy thêm câu COUNT để biết tổng số trang, rất đắt trên bảng lớn. `Slice` lấy size cộng một dòng để biết còn trang sau không, chỉ một query, hợp với cuộn vô hạn. `Window` từ Spring Data 3.1 hỗ trợ keyset scrolling, thời gian ổn định dù đi sâu bao nhiêu trang. Khi đưa ra API, tôi luôn giới hạn page size và trả DTO phân trang riêng thay vì serialize `PageImpl`."*

---

## Phần 6: Auditing

### 6.1. Bài toán: ai tạo, ai sửa, lúc nào?

Gần như bảng nghiệp vụ nào cũng cần bốn cột: `created_at`, `created_by`, `updated_at`, `updated_by`. Gán tay trong từng service thì chắc chắn có chỗ quên. **Spring Data Auditing** tự điền các giá trị này mỗi khi entity được persist hoặc update.

### 6.2. Cấu hình

```java
@Configuration
@EnableJpaAuditing(auditorAwareRef = "auditorAware")
public class JpaAuditConfig {

    @Bean
    AuditorAware<String> auditorAware() {
        // Lấy user hiện tại từ Spring Security
        return () -> Optional.ofNullable(SecurityContextHolder.getContext().getAuthentication())
                .filter(Authentication::isAuthenticated)
                .map(Authentication::getName);
    }
}

@MappedSuperclass
@EntityListeners(AuditingEntityListener.class)
public abstract class Auditable {

    @CreatedDate
    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @LastModifiedDate
    private Instant updatedAt;

    @CreatedBy
    @Column(updatable = false)
    private String createdBy;

    @LastModifiedBy
    private String updatedBy;
}
```

Giải thích từng phần:
1. `@EnableJpaAuditing` bật tính năng auditing.
2. **`AuditorAware`** là interface bạn implement để trả lời câu hỏi "user hiện tại là ai?". Ở đây ta lấy từ `SecurityContextHolder` của Spring Security. Giá trị này được điền vào `@CreatedBy` và `@LastModifiedBy`.
3. `@MappedSuperclass` nghĩa là class cha này không phải entity riêng, các field của nó được "gộp" vào bảng của entity con. Mọi entity chỉ cần `extends Auditable`.
4. `@EntityListeners(AuditingEntityListener.class)` gắn listener của Spring Data. Listener này dùng các callback `@PrePersist` và `@PreUpdate` của JPA để điền giá trị.
5. `updatable = false` trên `createdAt`/`createdBy` đảm bảo Hibernate không bao giờ đưa hai cột này vào câu UPDATE.

### 6.3. Giới hạn và lựa chọn khác

- Vì hoạt động qua callback `@PrePersist`/`@PreUpdate`, auditing **không chạy** với bulk update bằng `@Modifying` hay native SQL. Câu `update User u set u.status = ...` sẽ không cập nhật `updatedAt`.
- Hibernate có sẵn `@CreationTimestamp` và `@UpdateTimestamp` (không cần Spring), nhưng chỉ cho thời gian, không có "ai tạo".
- Nếu cần **lịch sử thay đổi đầy đủ** (ai đổi field nào, giá trị cũ và mới, lúc nào), auditing cơ bản không đủ. Hãy dùng **Hibernate Envers** (đánh `@Audited` lên entity, Envers tự ghi mỗi phiên bản vào bảng `_AUD`), hoặc **CDC** (Change Data Capture, ví dụ Debezium đọc log của DB).

> 💡 **Liên hệ .NET**: bên EF Core, bạn thường override `SaveChanges` hoặc viết một `SaveChangesInterceptor`, duyệt `ChangeTracker.Entries()` để điền các cột audit. Spring Data Auditing là phiên bản "khai báo" của cùng ý tưởng.

**Khi phỏng vấn, trả lời gọn như sau:** *"Tôi bật `@EnableJpaAuditing`, cung cấp một `AuditorAware` lấy user từ SecurityContext, và để các entity kế thừa một `@MappedSuperclass` có `@CreatedDate`, `@LastModifiedDate`, `@CreatedBy`, `@LastModifiedBy` cùng `AuditingEntityListener`. Nó chạy qua callback `@PrePersist`/`@PreUpdate` nên bulk update và native SQL không được audit. Nếu cần lịch sử thay đổi đầy đủ thì dùng Hibernate Envers hoặc CDC."*

---

## Phần 7: JdbcTemplate, NamedParameterJdbcTemplate, JdbcClient

### 7.1. Bài toán: JPA không phải lúc nào cũng hợp

Báo cáo doanh thu theo ngày cần `GROUP BY`, window function, kết quả không ứng với entity nào. Job import cần ghi 1 triệu dòng thật nhanh. Trong những trường hợp này, persistence context, dirty checking, lazy loading của JPA chỉ là gánh nặng. Bạn muốn viết SQL thẳng nhưng không muốn quay về JDBC "trần" với đủ thứ `try/finally` và `SQLException`.

Spring cung cấp ba công cụ JDBC "mỏng":
- **`JdbcTemplate`**: lớp cơ bản, tham số dùng `?` theo vị trí.
- **`NamedParameterJdbcTemplate`**: giống trên nhưng dùng tham số có tên `:name`, và tự mở rộng danh sách cho `IN (...)`.
- **`JdbcClient`** (Spring Framework 6.1+, Spring Boot 3.2+ tự cấu hình): API fluent hiện đại, gộp ưu điểm của cả hai.

### 7.2. Ví dụ

```java
@Repository
@RequiredArgsConstructor
public class ReportDao {

    private final JdbcTemplate jdbc;
    private final NamedParameterJdbcTemplate named;
    private final JdbcClient jdbcClient; // Spring Framework 6.1+, Boot 3.2+ auto-config

    public record DailyRevenue(LocalDate day, BigDecimal revenue) {}

    public List<DailyRevenue> dailyRevenue(LocalDate from) {
        return jdbc.query(
            "select date(created_at) as d, sum(total) as r from orders where created_at >= ? group by date(created_at)",
            (rs, rowNum) -> new DailyRevenue(rs.getObject("d", LocalDate.class), rs.getBigDecimal("r")),
            from);
    }

    public int countByStatuses(List<String> statuses) {
        // NamedParameterJdbcTemplate tự mở rộng List thành (?, ?, ?)
        return named.queryForObject(
            "select count(*) from orders where status in (:statuses)",
            Map.of("statuses", statuses), Integer.class);
    }

    public Optional<DailyRevenue> fluent(LocalDate day) {
        // API fluent, gọn hơn
        return jdbcClient.sql("select date(created_at) as day, sum(total) as revenue from orders where date(created_at) = :day group by date(created_at)")
                .param("day", day)
                .query(DailyRevenue.class)   // map theo tên cột → record component
                .optional();
    }

    public void batchInsert(List<DailyRevenue> rows) {
        jdbc.batchUpdate("insert into daily_revenue(day, revenue) values (?, ?)",
            rows, 500,                                         // chia batch 500 dòng
            (ps, r) -> { ps.setObject(1, r.day()); ps.setBigDecimal(2, r.revenue()); });
    }
}
```

Đọc từng method:
- `dailyRevenue`: tham số thứ hai là một **`RowMapper`**, tức hàm biến mỗi dòng của `ResultSet` thành một object. Spring tự mở và đóng connection, statement, result set.
- `countByStatuses`: truyền một `List` vào `:statuses`, Spring tự mở rộng thành `in (?, ?, ?)` với đúng số phần tử.
- `fluent`: `JdbcClient` map tự động theo tên cột (`day`, `revenue`) sang các thành phần của record, không cần viết RowMapper.
- `batchInsert`: chia danh sách thành từng lô 500 dòng, mỗi lô gửi xuống DB trong một round-trip.

> ⚠️ Câu `where date(created_at) = :day` ở method `fluent` bọc cột trong hàm, nên index trên `created_at` không được dùng (Phần 10.5). Trong code thật, nên viết thành điều kiện khoảng `created_at >= :day and created_at < :nextDay`.

### 7.3. Những điểm quan trọng

- **Dịch exception**: `JdbcTemplate` dịch `SQLException` (vốn chỉ có mã lỗi riêng của từng DB) thành cây exception thống nhất của Spring, gốc là `DataAccessException`: `DuplicateKeyException`, `DataIntegrityViolationException`, `CannotAcquireLockException`... Code của bạn bắt lỗi theo ý nghĩa, không phụ thuộc DB cụ thể.

- **Tham gia transaction của Spring**: `JdbcTemplate` lấy connection qua `DataSourceUtils`, nên nếu đang có transaction Spring thì nó dùng chính connection của transaction đó. Vì vậy bạn **trộn được JPA và JdbcTemplate trong cùng một `@Transactional`** (với `JpaTransactionManager`).
  > ⚠️ Khi trộn, nhớ gọi `flush()` của JPA trước khi JdbcTemplate đọc dữ liệu vừa sửa qua JPA. Nếu không, thay đổi vẫn còn nằm trong persistence context, chưa xuống DB, và JdbcTemplate sẽ không thấy.

- **Spring Data JDBC** là một dự án khác hẳn Spring Data JPA, dễ nhầm tên. Nó là ORM đơn giản: không lazy loading, không persistence context, không dirty checking. Mỗi lần `save()` sẽ ghi toàn bộ aggregate. Hợp với thiết kế DDD có aggregate nhỏ và muốn hành vi dễ đoán.

> 💡 **Liên hệ .NET**: `JdbcClient` cùng `RowMapper` rất giống **Dapper**: viết SQL, truyền tham số, nhận về object. `JdbcTemplate` gần với ADO.NET có "trợ lý".

**Khi phỏng vấn, trả lời gọn như sau:** *"Tôi dùng JdbcTemplate hoặc JdbcClient cho báo cáo phức tạp, batch lớn và các query cần tối ưu tay, vì không cần persistence context hay dirty checking. Spring lo mở đóng tài nguyên và dịch `SQLException` thành cây `DataAccessException` không phụ thuộc DB. Nó dùng chung connection của transaction Spring nên trộn được với JPA, chỉ cần flush JPA trước khi đọc bằng JDBC. JdbcClient từ Spring 6.1 là API fluent gọn nhất."*

---

## Phần 8: HikariCP – connection pool tuning

### 8.1. Bài toán: mở connection rất đắt

Mở một connection DB mới tốn vài chục mili giây: bắt tay TCP, có thể thêm TLS, xác thực, khởi tạo session phía DB. Nếu mỗi request mở rồi đóng connection, phần lớn thời gian sẽ bị lãng phí. **Connection pool** giữ sẵn một số connection đã mở; request mượn một cái, dùng xong trả lại để request khác dùng.

**HikariCP** là connection pool mặc định của Spring Boot từ phiên bản 2.

> 💡 **Hình dung đời thường**: connection pool giống **quầy giao dịch ngân hàng có N nhân viên**. Khách (request) đến, nếu có nhân viên rảnh thì được phục vụ ngay; nếu không thì xếp hàng chờ. Chờ quá lâu (`connection-timeout`) thì khách bỏ về với lỗi. Thêm nhân viên không phải lúc nào cũng nhanh hơn, vì phía sau chỉ có **một kho tiền** (DB) với số người vào được giới hạn.

### 8.2. Các tham số chính

| Thuộc tính (`spring.datasource.hikari.*`) | Mặc định | Ý nghĩa |
|---|---|---|
| `maximum-pool-size` | 10 | Số connection tối đa, gồm cả connection đang rảnh và đang được dùng |
| `minimum-idle` | Bằng `maximum-pool-size` | Số connection rảnh tối thiểu. Tài liệu HikariCP khuyến nghị để mặc định, tức pool có kích thước cố định |
| `connection-timeout` | 30000 ms | Thời gian tối đa chờ mượn connection; hết thời gian thì ném `SQLTransientConnectionException` |
| `idle-timeout` | 600000 ms (10 phút) | Thời gian một connection rảnh được giữ trước khi bị đóng; chỉ có tác dụng khi `minimum-idle` nhỏ hơn `maximum-pool-size` |
| `max-lifetime` | 1800000 ms (30 phút) | Tuổi thọ tối đa của một connection. Nên đặt **ngắn hơn vài giây đến vài phút** so với timeout phía DB, firewall hoặc proxy (ví dụ `wait_timeout` của MySQL) |
| `keepalive-time` | 0 (tắt) ở các bản cũ; các bản HikariCP mới hơn đổi mặc định thành 2 phút, hãy kiểm tra đúng phiên bản bạn đang dùng | Định kỳ "ping" connection rảnh để hạ tầng mạng không cắt nó |
| `leak-detection-threshold` | 0 (tắt) | Nếu một connection bị giữ lâu hơn ngưỡng này, Hikari log stack trace của chỗ đã mượn nó. Rất hữu ích để tìm leak |
| `auto-commit` | true | Có thể đặt false nếu luôn dùng transaction (kết hợp với `provider_disables_autocommit` của Hibernate) |

Vì sao `max-lifetime` phải ngắn hơn timeout của DB? Nếu MySQL tự đóng connection rảnh sau 8 giờ (`wait_timeout`), mà Hikari vẫn nghĩ connection đó còn sống, request tiếp theo mượn phải nó sẽ gặp lỗi kiểu "Communications link failure". Đặt `max-lifetime` ngắn hơn giúp Hikari chủ động thay connection trước khi DB cắt.

### 8.3. Pool size bao nhiêu là đủ?

Đây là câu hỏi có câu trả lời ngược trực giác: **pool to không làm hệ thống nhanh hơn.**

1. **DB có tài nguyên giới hạn.** Một DB server 8 core chỉ thực sự chạy song song được khoảng 8 câu lệnh dùng CPU. Thêm connection đồng thời chỉ làm tăng context switch, tranh chấp lock và hàng đợi I/O.
2. **Công thức khởi điểm** từ wiki HikariCP (bài "About Pool Sizing"): `connections = (core_count * 2) + effective_spindle_count`, trong đó `core_count` là số core của **DB server** (không phải app server), `effective_spindle_count` gần như số ổ đĩa có thể phục vụ I/O song song. Đây chỉ là điểm bắt đầu; sau đó phải đo và điều chỉnh.
3. **Tính tổng trên toàn hệ thống**: `số instance ứng dụng × maximum-pool-size` phải nhỏ hơn `max_connections` của DB, trừ đi phần dự phòng cho admin, migration và các job. Ví dụ 20 pod × 10 = 200 connection.
4. **Hàng trăm pod hoặc serverless**: tổng số connection vượt quá khả năng của DB. Giải pháp là đặt một **proxy pool phía DB**: PgBouncer (PostgreSQL), ProxySQL (MySQL), hoặc RDS Proxy.
5. **Virtual threads (Java 21)**: hàng nghìn virtual thread vẫn phải chia nhau 10 connection, nên pool trở thành một "cái van" tự nhiên giới hạn số truy cập DB đồng thời. Điều đó là tốt. **Đừng tăng pool theo số thread.**

### 8.4. Chẩn đoán "Connection is not available, request timed out after 30000ms"

Khi gặp lỗi này, phản xạ đầu tiên của nhiều người là tăng pool size. Thường đó là chữa sai bệnh. Các nguyên nhân phổ biến, theo thứ tự hay gặp:

1. **Transaction dài**: gọi HTTP/RPC sang hệ thống khác bên trong `@Transactional`, nên connection bị giữ suốt thời gian chờ mạng.
2. **OSIV bật cộng lazy load sớm**: connection bị giữ suốt cả request (file `07-data-access/01-jpa-hibernate.md`, Phần 6.5).
3. **Connection leak**: tự gọi `DataSource.getConnection()` mà không đóng.
4. **Query chậm hoặc chờ lock lâu**: connection bận lâu hơn bình thường.
5. **Pool thực sự quá nhỏ** so với mức đồng thời cần thiết. Trường hợp này ít gặp hơn người ta nghĩ.

Công cụ chẩn đoán:
- Bật metrics Hikari qua Micrometer: `hikaricp_connections_active` (đang dùng), `hikaricp_connections_pending` (đang chờ), `hikaricp_connections_usage_seconds` (thời gian giữ), `hikaricp_connections_acquire_seconds` (thời gian chờ mượn).
- Bật `leak-detection-threshold` để thấy stack trace của chỗ giữ connection quá lâu.
- Lấy thread dump để xem các thread đang chờ gì.

**Khi phỏng vấn, trả lời gọn như sau:** *"HikariCP là pool mặc định của Spring Boot, mặc định 10 connection, chờ tối đa 30 giây. Pool to không nhanh hơn vì DB có số core giới hạn; tôi bắt đầu từ công thức core nhân hai cộng số spindle của DB server, đảm bảo tổng pool của mọi instance nhỏ hơn `max_connections`, rồi đo bằng metrics. `max-lifetime` phải ngắn hơn timeout phía DB. Khi gặp lỗi hết connection, tôi tìm transaction dài, OSIV và leak trước, chứ không tăng pool ngay; nhiều pod thì dùng PgBouncer hoặc RDS Proxy."*

---

## Phần 9: Database migration – Flyway & Liquibase

### 9.1. Bài toán: schema DB thay đổi theo code

Release tuần này thêm cột `status` vào bảng `orders`. Dev A sửa DB trên máy mình bằng tay, dev B quên, môi trường staging có cột nhưng production chưa có. Sau vài tháng, không ai biết chính xác schema production đang ở trạng thái nào.

**Database migration** giải quyết bằng cách coi thay đổi schema như code: mỗi thay đổi là một file script có **version**, được commit vào git, và được chạy tự động theo thứ tự. Công cụ ghi lại những script nào đã chạy trên mỗi DB.

### 9.2. Flyway

```
src/main/resources/db/migration/
  V1__init_schema.sql
  V2__add_order_status.sql
  V2_1__backfill_status.sql
  R__refresh_report_view.sql     (repeatable: chạy lại khi checksum đổi)
```

Quy ước tên file:
- **`V<version>__<mô tả>.sql`**: migration **versioned**, chạy đúng một lần, theo thứ tự version (1, 2, 2.1...).
- **`R__<mô tả>.sql`**: migration **repeatable**, chạy lại mỗi khi nội dung file thay đổi. Hợp cho view, stored procedure, những thứ có thể "tạo lại" toàn bộ.

Cơ chế:
1. Flyway tạo bảng `flyway_schema_history`, lưu version và **checksum** (giá trị băm nội dung) của mỗi file đã chạy.
2. Khi ứng dụng khởi động, Flyway so danh sách file với bảng lịch sử, rồi chạy những file mới theo thứ tự.
3. Nếu bạn **sửa một file đã chạy**, checksum không khớp, và ứng dụng **fail khi khởi động**. Đây là thiết kế có chủ ý: migration đã chạy là bất biến. Muốn thay đổi thì viết migration mới.

Tích hợp với Spring Boot:
- Spring Boot tự chạy Flyway khi có dependency `flyway-core` (và từ Flyway 10, thêm module cho DB cụ thể như `flyway-database-postgresql` hoặc `flyway-mysql`). Flyway chạy **trước khi** `EntityManagerFactory` được khởi tạo.
- Kết hợp với `spring.jpa.hibernate.ddl-auto=validate`: Flyway tạo schema, Hibernate chỉ kiểm tra schema có khớp mapping không.
- Undo migration (file `U1__...`) chỉ có ở bản thương mại. Thực tế các team "roll forward": sửa sai bằng một migration mới.

### 9.3. Liquibase

- Changelog viết bằng YAML, XML, JSON hoặc SQL. Ở dạng YAML/XML, mỗi **changeSet** mô tả thay đổi một cách trừu tượng ("thêm cột tên X kiểu Y"), Liquibase tự sinh SQL cho từng DB. Có rollback khai báo, precondition (điều kiện trước khi chạy), context/label (chạy theo môi trường).
- Dùng bảng `DATABASECHANGELOG` (lịch sử) và `DATABASECHANGELOGLOCK` (khoá để hai instance không cùng chạy migration).
- **Lỗi kinh điển**: ứng dụng bị kill giữa chừng khi đang migrate, lock không được nhả. Lần khởi động sau treo ở "Waiting for changelog lock...". Phải chạy lệnh `releaseLocks` (hoặc sửa tay bảng lock).

| | Flyway | Liquibase |
|---|---|---|
| Định dạng | SQL thuần (hoặc Java) | XML / YAML / JSON / SQL |
| Độ khó học | Rất đơn giản | Phức tạp hơn |
| Rollback | Chỉ bản trả phí | Có, khai báo trong changeSet |
| Hỗ trợ nhiều DB | Phải viết SQL riêng cho mỗi DB | changeSet trừu tượng, tự sinh SQL |

> 💡 **Liên hệ .NET**: EF Core Migrations sinh migration từ thay đổi model C#. Flyway thì bạn viết SQL tay. Công cụ .NET gần Flyway nhất là **DbUp**.

### 9.4. Migration zero-downtime (expand–contract)

Khi **rolling deploy** (thay từng instance một, không tắt toàn bộ hệ thống), sẽ có một khoảng thời gian **phiên bản cũ và mới của ứng dụng cùng chạy trên cùng một schema**. Vì vậy migration phải **tương thích ngược**: phiên bản cũ vẫn phải chạy được trên schema mới.

Ví dụ: đổi tên cột `phone` thành `phone_number`. Nếu đổi thẳng, các instance cũ đang chạy sẽ lỗi ngay vì không tìm thấy cột `phone`. Cách làm đúng là **expand–contract** (mở rộng rồi thu hẹp):

1. **Expand**: thêm cột mới `phone_number`, nullable. Không đổi tên, không xoá cột cũ. App v2 ghi vào **cả hai cột**, đọc từ cột mới (nếu null thì đọc cột cũ).
2. **Migrate**: backfill dữ liệu từ cột cũ sang cột mới **theo từng batch nhỏ**, để tránh lock bảng lớn và tránh một transaction khổng lồ.
3. **Contract**: khi chắc chắn không còn instance v1 nào, deploy v3 chỉ dùng cột mới. Sau đó một migration xoá cột cũ.

```
Release v2:  [phone] [phone_number]   ← v1 và v2 cùng chạy được
                 ▲          ▲
          v1 dùng ─┘          └─ v2 ghi cả hai, đọc cột mới
Backfill:    copy phone → phone_number theo batch
Release v3:  chỉ dùng phone_number
Migration:   DROP COLUMN phone
```

**Cẩn thận với DDL khoá bảng:**
- Thêm index trên bảng lớn ở PostgreSQL: dùng `CREATE INDEX CONCURRENTLY` để không chặn ghi. Lệnh này **không chạy được bên trong transaction**, mà Flyway mặc định chạy mỗi migration trong transaction, nên cần tách file riêng và cấu hình không dùng transaction cho file đó.
- MySQL 8 InnoDB hỗ trợ **online DDL** (`ALGORITHM=INPLACE` hoặc `INSTANT`) cho nhiều thao tác. Với thay đổi lớn, có công cụ như gh-ost hoặc pt-online-schema-change.

**Khi phỏng vấn, trả lời gọn như sau:** *"Tôi quản lý schema bằng Flyway: mỗi thay đổi là một file SQL có version, Flyway lưu checksum trong `flyway_schema_history` nên sửa file đã chạy sẽ làm app fail, và sửa sai bằng migration mới. Hibernate để `ddl-auto=validate`. Liquibase mạnh hơn ở rollback và hỗ trợ nhiều DB nhưng phức tạp hơn. Để không downtime khi rolling deploy, migration phải tương thích ngược theo kiểu expand–contract: thêm cột mới, ghi cả hai, backfill theo batch, rồi mới xoá cột cũ ở release sau; và tránh DDL khoá bảng lâu bằng `CREATE INDEX CONCURRENTLY` hoặc online DDL."*

---

## Phần 10: Index – B-tree, composite, covering

### 10.1. Bài toán: tìm một đơn hàng trong 50 triệu dòng

Câu `select * from orders where customer_id = 42` trên bảng 50 triệu dòng. Không có index, DB phải đọc **từng dòng một** để kiểm tra điều kiện, gọi là **full table scan**. Có index trên `customer_id`, DB nhảy thẳng tới những dòng cần tìm sau vài bước.

> 💡 **Hình dung đời thường**: index giống **mục lục ở cuối sách**. Muốn tìm mọi trang nói về "transaction", không có mục lục thì phải lật từng trang; có mục lục thì tra chữ "T", thấy ngay "transaction: trang 45, 112, 230". Cái giá: mỗi khi sách thêm nội dung, mục lục cũng phải cập nhật.

### 10.2. B-tree (B+tree)

Loại index phổ biến nhất là **B-tree** (chính xác hơn là biến thể **B+tree**). Đó là một cây cân bằng:

```
                     [ 50 | 100 ]                    ← root
           /              |             \
   [10|20|30]        [60|70|80]       [120|150]      ← internal nodes
    /  |  |  \        ...               ...
 leaf ↔ leaf ↔ leaf ↔ leaf ↔ ...                      ← leaf nodes liên kết đôi, đã sắp xếp
```

Cách tìm `customer_id = 70`:
1. Bắt đầu ở root: 70 nằm giữa 50 và 100, đi xuống nhánh giữa.
2. Ở internal node `[60|70|80]`: đi tới nhánh ứng với 70.
3. Tới leaf: tìm được các entry có giá trị 70, mỗi entry trỏ tới vị trí của row thật.

Các đặc điểm:
- **Cây cân bằng và rất "lùn"**: mỗi node chứa hàng trăm key, nên chỉ 3–4 tầng đã đủ cho hàng triệu đến hàng tỷ dòng. Độ phức tạp tìm kiếm là O(log n).
- **Leaf được sắp xếp và liên kết với nhau**. Nhờ vậy B-tree phục vụ tốt: `=`, `<`, `>`, `BETWEEN`, `ORDER BY` (đọc leaf theo thứ tự là đã sắp xếp sẵn), và `LIKE 'abc%'` (tiền tố cố định).
- **Không phục vụ tốt**: `LIKE '%abc'` (không biết bắt đầu từ đâu trong cây), hàm trên cột như `WHERE LOWER(email) = ?` (trừ khi bạn tạo **function index / expression index** trên chính biểu thức `LOWER(email)`), và so sánh khác kiểu dữ liệu (DB phải ép kiểu từng dòng).

#### InnoDB (MySQL): clustered index

Trong InnoDB, **bảng chính là một B+tree theo primary key**, gọi là **clustered index**: leaf của cây PK chứa **toàn bộ dữ liệu của row**. Các index khác gọi là **secondary index**, và leaf của chúng **chứa giá trị PK** (không phải vị trí vật lý).

Hệ quả:
1. Tìm qua secondary index tốn hai lần tra cây: tra secondary index để lấy PK, rồi tra clustered index bằng PK để lấy row.
2. **PK nên nhỏ và tăng dần.** PK lớn làm mọi secondary index phình to (vì mỗi entry đều chứa PK). PK ngẫu nhiên như **UUID v4** khiến row mới chèn vào giữa cây, gây **page split** (trang dữ liệu bị tách đôi) và phân mảnh. UUID v7, ULID, TSID tăng theo thời gian nên chèn vào cuối cây, tốt hơn nhiều.

#### PostgreSQL: heap

PostgreSQL lưu bảng dưới dạng **heap** (các dòng không sắp theo thứ tự nào). Mọi index đều là secondary, trỏ tới vị trí vật lý của tuple (gọi là TID). Ngoài B-tree, PostgreSQL còn có:
- **Hash**: chỉ cho so sánh bằng.
- **GIN**: cho full-text search, JSONB, array.
- **GiST**: cho dữ liệu hình học, khoảng, full-text.
- **BRIN**: cho bảng rất lớn mà thứ tự vật lý tương quan với giá trị (ví dụ time-series chèn theo thời gian). Index cực nhỏ.

### 10.3. Composite index và leftmost prefix

**Composite index** là index trên nhiều cột:

```sql
CREATE INDEX idx_orders_cust_status_created ON orders (customer_id, status, created_at);
```

Index này được sắp theo `customer_id` trước, trong cùng `customer_id` thì sắp theo `status`, trong cùng `status` thì sắp theo `created_at`. Hãy hình dung **danh bạ điện thoại** sắp theo (họ, tên đệm, tên): tìm theo họ thì nhanh, tìm theo họ và tên đệm thì nhanh, nhưng **tìm chỉ theo tên** thì phải đọc cả cuốn, vì những người tên "An" nằm rải rác khắp danh bạ.

Đó chính là **quy tắc leftmost prefix**: index chỉ dùng được để tìm (seek) khi điều kiện bắt đầu từ **cột trái nhất** và đi **liên tục** sang phải.

| Điều kiện | Dùng được index không? |
|---|---|
| `customer_id = ?` | Có |
| `customer_id = ? AND status = ?` | Có |
| `customer_id = ? AND status = ? AND created_at > ?` | Có, dùng đầy đủ cả ba cột |
| `customer_id = ? ORDER BY status` | Có, và tránh được bước sort |
| `status = ?` | **Không** (thiếu cột đầu). MySQL 8.0.13+ và PostgreSQL 18+ có "skip scan" trong một số trường hợp hạn chế |
| `customer_id = ? AND created_at > ?` | Một phần: chỉ seek bằng `customer_id`, còn `created_at` được lọc sau |
| `customer_id > ? AND status = ?` | Cột đầu là điều kiện khoảng, nên các cột sau không dùng để seek được |

Vì sao dòng cuối lại như vậy? Với `customer_id > 10`, các dòng thoả mãn trải dài qua nhiều `customer_id` khác nhau, và trong mỗi `customer_id` lại có đủ loại `status`. Các dòng có `status = 'PAID'` không nằm liền nhau, nên DB phải duyệt hết khoảng rồi lọc.

**Quy tắc thiết kế composite index:**
1. Cột so sánh bằng (`=`) đặt trước, cột so sánh khoảng (`>`, `<`, `BETWEEN`) đặt **sau cùng**.
2. Cột hay được dùng một mình đặt đầu.
3. Cột có **selectivity** cao (nhiều giá trị khác nhau, lọc được nhiều) thường nên đứng trước. Nhưng quy tắc 1 quan trọng hơn quy tắc này.
4. Index `(a, b)` đã phục vụ được truy vấn chỉ theo `a`, nên **đừng tạo thêm index `(a)`**: index thừa tốn chi phí ghi và bộ nhớ.

### 10.4. Covering index

Thông thường, sau khi tìm được entry trong index, DB phải đọc thêm bảng để lấy các cột khác. Nếu index **chứa sẵn tất cả cột mà query cần**, DB trả kết quả chỉ từ index, không cần đọc bảng. Index như vậy gọi là **covering index**. Trong EXPLAIN, MySQL hiện "Using index", PostgreSQL hiện "Index Only Scan".

```sql
-- Query: select status, created_at from orders where customer_id = ?
CREATE INDEX idx_cover ON orders (customer_id, status, created_at);

-- PostgreSQL 11+: INCLUDE thêm cột không dùng để seek, chỉ để cover
CREATE INDEX idx_cover2 ON orders (customer_id) INCLUDE (total);
```

Với InnoDB, mọi secondary index đã ngầm chứa PK, nên query chỉ cần các cột index cộng với PK cũng được cover.

Đây là một lý do cụ thể khiến `select *` hại hiệu năng: nó cần mọi cột, nên không index nào cover được, và còn kéo theo dữ liệu thừa qua mạng.

### 10.5. Chi phí của index

- **Mỗi INSERT, UPDATE, DELETE phải cập nhật mọi index liên quan.** Bảng ghi nhiều không nên có quá nhiều index.
- Index tốn dung lượng đĩa và chiếm chỗ trong bộ nhớ đệm (buffer pool).
- Index trên cột **low-cardinality** (ít giá trị khác nhau như `gender`, `is_deleted`) thường vô ích, vì mỗi giá trị khớp với phần lớn bảng. Ngoại lệ là **partial index** của PostgreSQL, chỉ index một phần dữ liệu: `CREATE INDEX ... WHERE deleted = false`.

### 10.6. Khi nào index không được dùng

Các trường hợp khiến DB bỏ qua index, kể cả khi index tồn tại:

- **Hàm hoặc biểu thức trên cột**: `WHERE DATE(created_at) = '2024-01-01'`. DB phải tính `DATE()` cho từng dòng. Viết lại thành điều kiện khoảng: `created_at >= '2024-01-01' AND created_at < '2024-01-02'`. Điều kiện viết sao cho dùng được index gọi là **sargable**.
- **Kiểu dữ liệu không khớp**: cột `varchar` so sánh với số, DB ép kiểu ngầm từng dòng.
- **`LIKE '%x%'`**: cần full-text index, Elasticsearch, hoặc extension `pg_trgm` của PostgreSQL.
- **`OR` giữa các cột thuộc index khác nhau**: đôi khi DB dùng index merge hoặc bitmap OR, nhưng không phải lúc nào cũng vậy.
- **Optimizer ước tính query trả về phần lớn bảng**: lúc đó full scan thực sự rẻ hơn. Nếu ước tính sai do thống kê cũ, chạy `ANALYZE` để cập nhật.
- **Collation khác nhau khi JOIN**: hai cột cùng là chuỗi nhưng khác collation thì không so sánh trực tiếp trên index được.

**Khi phỏng vấn, trả lời gọn như sau:** *"B-tree index là cây cân bằng 3–4 tầng, leaf được sắp xếp nên phục vụ so sánh bằng, khoảng, ORDER BY và LIKE có tiền tố. Composite index tuân theo leftmost prefix: chỉ seek được khi điều kiện bắt đầu từ cột trái nhất và liên tục, gặp cột khoảng thì các cột sau không seek được; nên tôi đặt cột so sánh bằng trước, cột khoảng sau cùng. Covering index chứa đủ cột cần nên không phải đọc bảng, đó là lý do tránh `select *`. Index bị bỏ qua khi bọc cột trong hàm, ép kiểu, LIKE có wildcard đầu. Và index có chi phí ghi, nên không index mọi cột."*

---

## Phần 11: EXPLAIN và tối ưu query

### 11.1. Bài toán: query chậm, nhưng chậm ở đâu?

Bạn có một query mất 3 giây. Thêm index nào? Viết lại thế nào? Đoán mò thường sai. **`EXPLAIN`** cho bạn xem **execution plan** (kế hoạch thực thi): DB định đọc bảng nào trước, dùng index nào, join bằng thuật toán gì, sort ở đâu.

### 11.2. PostgreSQL

```sql
EXPLAIN (ANALYZE, BUFFERS)
SELECT * FROM orders WHERE customer_id = 42 AND status = 'PAID' ORDER BY created_at DESC LIMIT 20;
```

```
Limit  (cost=0.43..25.10 rows=20 width=64) (actual time=0.031..0.090 rows=20 loops=1)
  ->  Index Scan Backward using idx_orders_cust_status_created on orders  (...)
        Index Cond: ((customer_id = 42) AND (status = 'PAID'))
        Buffers: shared hit=24
Planning Time: 0.150 ms
Execution Time: 0.110 ms
```

Cách đọc plan này: plan là một cây, đọc từ trong ra ngoài (dòng thụt vào sâu nhất chạy trước).
1. `Index Scan Backward using idx_orders_cust_status_created`: DB dùng composite index ở Phần 10, seek bằng `customer_id = 42 AND status = 'PAID'`, rồi đọc **ngược** theo `created_at` để có thứ tự giảm dần mà không cần sort.
2. `Limit`: lấy 20 dòng đầu rồi dừng.
3. `Buffers: shared hit=24`: chỉ đọc 24 trang, và tất cả đều có sẵn trong bộ nhớ đệm.
4. Tổng thời gian 0.11 ms. Đây là một plan tốt.

Những điều cần biết khi đọc:
- **Các loại node**: `Seq Scan` (đọc toàn bảng), `Index Scan`, `Index Only Scan` (covering), `Bitmap Heap Scan` (dùng index để đánh dấu các trang cần đọc rồi đọc gom), `Nested Loop`, `Hash Join`, `Merge Join` (ba thuật toán join), `Sort`, `HashAggregate`.
- **`cost=startup..total`** là chi phí **ước tính** theo đơn vị tương đối của PostgreSQL, không phải mili giây. **`actual time`** là thời gian **thật**, chỉ có khi dùng `ANALYZE`.
  > ⚠️ `EXPLAIN ANALYZE` **thực sự chạy query**. Với UPDATE hay DELETE, hãy bọc trong transaction rồi rollback.
- **So sánh `rows` ước tính với `actual rows`**: nếu lệch nhiều (ước 10 dòng, thực tế 1 triệu), optimizer đang dựa trên thống kê cũ và có thể chọn sai plan. Chạy `ANALYZE <tên bảng>`.
- **`Sort Method: external merge Disk`**: sort tràn ra đĩa, do thiếu `work_mem` hoặc thiếu index phục vụ ORDER BY.

### 11.3. MySQL

```sql
EXPLAIN SELECT * FROM orders WHERE customer_id = 42 AND status = 'PAID';
EXPLAIN ANALYZE SELECT ...;      -- MySQL 8.0.18+
EXPLAIN FORMAT=TREE SELECT ...;
```

Các cột quan trọng của `EXPLAIN` dạng bảng:
- **`type`**: cách truy cập bảng, từ tốt tới tệ: `system`, `const` (tìm theo PK/unique ra đúng một dòng), `eq_ref`, `ref`, `range`, `index` (quét **toàn bộ index**), `ALL` (**full table scan**). Thấy `ALL` trên bảng lớn là dấu hiệu đỏ.
- **`key`**: index thực sự được dùng. **`possible_keys`**: các index optimizer đã cân nhắc.
- **`rows`**: ước tính số dòng phải đọc.
- **`Extra`**: `Using index` (covering, tốt), `Using where` (lọc sau khi đọc), `Using filesort` (phải sort, không tận dụng được index), `Using temporary` (dùng bảng tạm, thường là dấu hiệu xấu với GROUP BY hoặc DISTINCT).

### 11.4. Quy trình tối ưu một query chậm

1. **Xác định query cần tối ưu**: dùng slow query log (MySQL, cấu hình `long_query_time`), `pg_stat_statements` (PostgreSQL), hoặc APM. Ưu tiên theo **tổng thời gian** (thời gian mỗi lần × số lần chạy), không chỉ query chậm nhất: một query 5 ms chạy một triệu lần mỗi ngày đáng tối ưu hơn một query 10 giây chạy một lần.
2. **Lấy query với tham số thật** rồi chạy `EXPLAIN (ANALYZE)`. Plan có thể khác nhau tuỳ giá trị tham số.
3. **Tìm node tốn nhất**: full scan trên bảng lớn, sort trên đĩa, nested loop với số dòng lớn.
4. **Thử các cách sửa**: thêm hoặc sửa index (composite, covering), viết lại điều kiện cho sargable, bỏ `select *`, chia nhỏ query, denormalize, thêm cache.
5. **Đo lại**, và kiểm tra ảnh hưởng lên hiệu năng ghi (index mới làm chậm INSERT).
6. **Kiểm tra cả tầng ứng dụng**: N+1 (nhiều query nhanh cộng lại cũng thành chậm), batch, projection.

**Khi phỏng vấn, trả lời gọn như sau:** *"Tôi tìm query cần tối ưu bằng `pg_stat_statements` hoặc slow log, ưu tiên theo tổng thời gian. Với PostgreSQL tôi chạy `EXPLAIN (ANALYZE, BUFFERS)` với tham số thật, tìm node tốn nhất, xem loại scan và join, và so số dòng ước tính với thực tế; lệch nhiều thì chạy `ANALYZE`. Với MySQL tôi xem `type` để tránh `ALL`, `key`, `rows`, và `Extra` có `Using filesort` hay `Using temporary` không. Nhớ `EXPLAIN ANALYZE` thực sự chạy query. Cuối cùng kiểm tra N+1 ở tầng ứng dụng."*

---

## Phần 12: Transaction isolation trong DB thực tế

### 12.1. Bài toán: cùng code Spring, hai DB cho kết quả khác nhau

`@Transactional` mặc định dùng `Isolation.DEFAULT`, nghĩa là "dùng mức isolation mặc định của DB". Mà mỗi DB có mặc định khác nhau. Một đoạn code chạy đúng trên PostgreSQL có thể sinh lỗi trên MySQL và ngược lại. Phần này giải thích các mức isolation và cách DB thực sự hiện thực chúng. (Phần lý thuyết về các hiện tượng đọc cũng có trong file `04-spring-core/02-aop-proxy-transaction.md`, Phần 7.)

### 12.2. Các hiện tượng đọc và mức isolation (chuẩn SQL)

**Isolation** (tính cô lập) là mức độ mà các transaction chạy đồng thời "nhìn thấy" thay đổi của nhau. Chuẩn SQL định nghĩa ba hiện tượng cần tránh:

1. **Dirty read** (đọc bẩn): T1 đọc dữ liệu T2 **đã sửa nhưng chưa commit**. Nếu T2 rollback, T1 đã đọc một giá trị chưa từng tồn tại.
2. **Non-repeatable read** (đọc không lặp lại được): T1 đọc một dòng hai lần, giữa hai lần T2 sửa và commit dòng đó, nên hai lần đọc ra hai giá trị khác nhau.
3. **Phantom read** (đọc bóng ma): T1 chạy cùng một câu query điều kiện hai lần, giữa hai lần T2 **chèn thêm** dòng thoả điều kiện, nên lần sau xuất hiện dòng "bóng ma".

| Isolation | Dirty read | Non-repeatable read | Phantom read |
|---|---|---|---|
| READ UNCOMMITTED | Có thể xảy ra | Có thể xảy ra | Có thể xảy ra |
| READ COMMITTED | Không | Có thể xảy ra | Có thể xảy ra |
| REPEATABLE READ | Không | Không | Có thể xảy ra (theo chuẩn) |
| SERIALIZABLE | Không | Không | Không |

Hai hiện tượng nữa hay bị hỏi, không có trong bảng chuẩn:
- **Lost update**: hai transaction cùng đọc, cùng sửa, transaction sau ghi đè transaction trước (ví dụ chi tiết trong file `07-data-access/01-jpa-hibernate.md`, Phần 10.1).
- **Write skew**: hai transaction cùng đọc một điều kiện chung, rồi mỗi bên ghi vào **một dòng khác nhau**, và kết quả gộp lại vi phạm ràng buộc. Ví dụ kinh điển: quy định "luôn có ít nhất một bác sĩ trực". Hiện có đúng 2 bác sĩ trực. Cả hai cùng lúc xin nghỉ: mỗi người kiểm tra "còn 2 người, mình nghỉ thì còn 1, OK", rồi mỗi người cập nhật dòng của chính mình. Kết quả: không còn ai trực. Không ai ghi đè ai, nên row lock không chặn được.

### 12.3. Mặc định từng DB

| DB | Mặc định | Ghi chú |
|---|---|---|
| **MySQL InnoDB** | **REPEATABLE READ** | Câu đọc thường dùng snapshot MVCC lấy từ lần đọc đầu tiên; câu đọc có khoá (`FOR UPDATE`, UPDATE, DELETE) dùng **next-key lock** (khoá record cộng khoá khoảng trống), nhờ vậy chặn được phantom cho locking read |
| **PostgreSQL** | **READ COMMITTED** | Dùng MVCC. REPEATABLE READ của PostgreSQL thực chất là Snapshot Isolation: không có phantom, và lost update bị phát hiện thành lỗi serialization. SERIALIZABLE dùng SSI (Serializable Snapshot Isolation) |
| **Oracle** | READ COMMITTED | Chỉ hỗ trợ READ COMMITTED, SERIALIZABLE (thực chất là snapshot) và READ ONLY |
| **SQL Server** | READ COMMITTED (dùng lock) | Có thể bật `READ_COMMITTED_SNAPSHOT` (RCSI) để câu đọc không bị chặn bởi câu ghi; Azure SQL Database bật RCSI mặc định |

### 12.4. MVCC ngắn gọn

Cách "ngây thơ" để cô lập transaction là dùng khoá: đang có người ghi thì người đọc phải chờ. Rất chậm. Hầu hết DB hiện đại dùng **MVCC (Multi-Version Concurrency Control)**: mỗi dòng có **nhiều phiên bản**, mỗi transaction đọc phiên bản phù hợp với "ảnh chụp" (snapshot) của nó.

> 💡 **Hình dung đời thường**: MVCC giống **Google Docs có lịch sử phiên bản**. Người đang đọc bản lúc 9h vẫn đọc tiếp bình thường dù có người khác đang sửa và lưu bản 9h05. Người đọc không chặn người sửa, người sửa không chặn người đọc. Chỉ khi **hai người cùng sửa một đoạn** thì mới phải chờ nhau.

Cách lưu các phiên bản khác nhau theo DB:
- **PostgreSQL**: phiên bản mới và cũ đều nằm trong bảng (heap), mỗi tuple có `xmin`/`xmax` cho biết transaction nào tạo và xoá nó. Phiên bản cũ không ai cần nữa gọi là **dead tuple**, và được tiến trình **VACUUM** dọn dẹp.
- **InnoDB**: chỉ giữ phiên bản mới nhất trong trang dữ liệu; phiên bản cũ được dựng lại khi cần từ **undo log**.

Kết quả: **reader không chặn writer, writer không chặn reader**. Writer vẫn chặn writer khác trên cùng một dòng.

Thời điểm lấy snapshot quyết định mức isolation:
- **READ COMMITTED**: mỗi **câu lệnh** lấy một snapshot mới, nên thấy được dữ liệu vừa commit bởi transaction khác giữa hai câu lệnh.
- **REPEATABLE READ**: snapshot được lấy ở câu đọc đầu tiên (InnoDB) hoặc đầu transaction (PostgreSQL) và giữ nguyên cho cả transaction.

**Hệ quả vận hành**: một transaction chạy rất lâu buộc DB phải giữ lại mọi phiên bản cũ mà transaction đó có thể cần. Với PostgreSQL, VACUUM không dọn được dead tuple, bảng phình to (**bloat**). Với InnoDB, undo log và "history list" dài ra, query chậm dần.

### 12.5. Bẫy của InnoDB REPEATABLE READ

InnoDB có hai kiểu đọc khác nhau trong cùng một transaction, và đây là nguồn gốc của nhiều bug:

```sql
-- T1                                        -- T2
START TRANSACTION;
SELECT qty FROM stock WHERE id=1;  -- 10
                                             UPDATE stock SET qty=5 WHERE id=1; COMMIT;
SELECT qty FROM stock WHERE id=1;  -- vẫn 10 (snapshot)
UPDATE stock SET qty = qty - 1 WHERE id=1;   -- UPDATE đọc bản MỚI NHẤT (current read): 5 - 1 = 4
SELECT qty FROM stock WHERE id=1;  -- 4
```

Đi từng bước:
1. T1 đọc lần đầu, thấy 10. Snapshot được lấy lúc này.
2. T2 đổi thành 5 và commit.
3. T1 đọc lại bằng SELECT thường, vẫn thấy 10. Đây là **consistent read**: đọc từ snapshot, đúng tinh thần REPEATABLE READ.
4. T1 chạy UPDATE. UPDATE dùng **current read**: luôn đọc phiên bản **mới nhất đã commit** (là 5), rồi trừ 1, ra 4.
5. T1 SELECT lại, thấy 4 (dòng do chính T1 vừa sửa).

Vấn đề nằm ở đâu? Nếu ứng dụng làm phép tính trong Java: đọc được 10, tính `10 - 1 = 9`, rồi `UPDATE stock SET qty = 9`, thì thay đổi của T2 bị ghi đè hoàn toàn. Đó là **lost update**, dù đang ở REPEATABLE READ.

Cách giải: dùng atomic update `qty = qty - 1` (để DB tính trên giá trị mới nhất), dùng `SELECT ... FOR UPDATE` (để khoá và đọc giá trị mới nhất), hoặc dùng optimistic locking.

**Gap lock**: với câu `SELECT ... FOR UPDATE WHERE age BETWEEN 10 AND 20`, InnoDB không chỉ khoá các dòng tồn tại mà khoá luôn **khoảng trống** giữa chúng, để không ai chèn thêm dòng vào khoảng đó (chống phantom). Transaction khác INSERT một dòng `age = 15` sẽ bị chặn. Điều này hay gây ra deadlock rất khó hiểu. Nhiều hệ thống chuyển MySQL sang READ COMMITTED (yêu cầu binlog format ROW) để giảm gap lock.

### 12.6. Đặt isolation trong Spring

```java
@Transactional(isolation = Isolation.SERIALIZABLE)
public void transfer(...) { ... }
```

- **`Isolation.DEFAULT`** nghĩa là dùng mặc định của DB. Đây là điều cần nhớ: cùng một đoạn code Spring chạy trên MySQL và PostgreSQL sẽ có hành vi khác nhau.
- Với `JpaTransactionManager` và Hibernate, các mức isolation khác `DEFAULT` được hỗ trợ thông qua `HibernateJpaDialect`: Spring đặt isolation trên connection JDBC khi bắt đầu transaction, và đặt lại giá trị cũ trước khi trả connection về pool.
- **SERIALIZABLE trong PostgreSQL** có thể ném lỗi `could not serialize access` (SQLState `40001`) khi phát hiện xung đột. Ứng dụng **bắt buộc phải retry** transaction trong trường hợp này.

**Khi phỏng vấn, trả lời gọn như sau:** *"MySQL InnoDB mặc định REPEATABLE READ, còn PostgreSQL, Oracle, SQL Server mặc định READ COMMITTED; `Isolation.DEFAULT` của Spring dùng mặc định của DB nên cùng code có thể hành xử khác. Các DB này dùng MVCC: mỗi dòng có nhiều phiên bản, reader không chặn writer. Bẫy của InnoDB là SELECT thường đọc từ snapshot nhưng UPDATE đọc bản mới nhất, nên đọc rồi tính trong Java rồi ghi lại vẫn bị lost update; phải dùng atomic update, `FOR UPDATE` hoặc optimistic lock. InnoDB còn có gap lock dễ gây deadlock. PostgreSQL REPEATABLE READ và SERIALIZABLE có thể ném lỗi serialization và ứng dụng phải retry."*

---

## Phần 13: Deadlock trong DB

### 13.1. Ví dụ kinh điển

Hai giao dịch chuyển tiền chạy cùng lúc: T1 chuyển 100 từ tài khoản 1 sang tài khoản 2; T2 chuyển 50 từ tài khoản 2 sang tài khoản 1.

```
T1: UPDATE account SET balance = balance - 100 WHERE id = 1;   -- lock row 1
T2: UPDATE account SET balance = balance - 50  WHERE id = 2;   -- lock row 2
T1: UPDATE account SET balance = balance + 100 WHERE id = 2;   -- chờ T2
T2: UPDATE account SET balance = balance + 50  WHERE id = 1;   -- chờ T1 → DEADLOCK
```

Đi từng bước:
1. T1 khoá dòng 1.
2. T2 khoá dòng 2.
3. T1 cần dòng 2, nhưng T2 đang giữ, nên T1 chờ.
4. T2 cần dòng 1, nhưng T1 đang giữ, nên T2 chờ.
5. Hai bên chờ nhau mãi mãi. Đây là **deadlock** (khoá chết).

> 💡 **Hình dung đời thường**: hai xe đi vào một cây cầu hẹp từ hai đầu, gặp nhau ở giữa. Xe nào cũng chờ xe kia lùi. Nếu không có người điều phối bắt một xe lùi lại, cả hai đứng đó mãi.

### 13.2. DB xử lý deadlock thế nào

DB theo dõi một **wait-for graph**: đồ thị "transaction nào đang chờ transaction nào". Khi phát hiện một **chu trình** (T1 chờ T2, T2 chờ T1), DB biết đã có deadlock.
- InnoDB phát hiện ngay lập tức khi `innodb_deadlock_detect=ON` (mặc định).
- PostgreSQL kiểm tra sau khi một transaction đã chờ quá `deadlock_timeout` (mặc định 1 giây).

DB chọn một transaction làm **nạn nhân** (victim), rollback nó để transaction còn lại chạy tiếp. Nạn nhân nhận lỗi:
- MySQL: `ERROR 1213 (40001): Deadlock found when trying to get lock`
- PostgreSQL: `ERROR: deadlock detected` (SQLState `40P01`)
- Spring dịch thành `CannotAcquireLockException` hoặc `DeadlockLoserDataAccessException`, đều thuộc nhánh `PessimisticLockingFailureException`.

### 13.3. Phòng tránh

1. **Khoá theo thứ tự nhất quán.** Đây là cách hiệu quả nhất. Trong ví dụ chuyển tiền, luôn khoá tài khoản có **id nhỏ hơn trước**, bất kể chiều chuyển. Khi đó cả T1 và T2 đều cố khoá dòng 1 trước; một bên được, bên kia chờ, không còn chu trình.
2. **Transaction ngắn**, không gọi I/O bên ngoài trong transaction. Giữ khoá càng ngắn, xác suất va chạm càng thấp.
3. **Index đúng cho điều kiện của UPDATE/DELETE.** Không có index, InnoDB phải quét và khoá rất nhiều dòng (và khoảng trống) không liên quan.
4. **Giảm isolation** nếu nghiệp vụ cho phép (chuyển MySQL từ REPEATABLE READ sang READ COMMITTED để giảm gap lock).
5. **Batch update theo thứ tự PK**, cùng lý do với cách 1.
6. **Retry transaction bị chọn làm nạn nhân.** Việc này an toàn, vì nạn nhân đã bị rollback hoàn toàn. Retry phải có backoff (chờ tăng dần) và giới hạn số lần.

```java
@Retryable(retryFor = { CannotAcquireLockException.class, ObjectOptimisticLockingFailureException.class },
           maxAttempts = 3, backoff = @Backoff(delay = 50, multiplier = 2))
public void transfer(long from, long to, BigDecimal amount) {
    txService.doTransfer(from, to, amount); // bean khác có @Transactional → mỗi lần retry là transaction mới
}
```

Chú ý cách tổ chức: `@Retryable` đặt ở method **không** có `@Transactional`, và nó gọi sang một **bean khác** có `@Transactional`. Như vậy mỗi lần retry là một transaction hoàn toàn mới. Nếu đặt retry bên trong cùng transaction, lần retry sẽ chạy trên một transaction đã bị rollback và thất bại tiếp.

**Chẩn đoán:**
- MySQL: `SHOW ENGINE INNODB STATUS` (mục LATEST DETECTED DEADLOCK cho biết hai transaction, câu lệnh và khoá liên quan), hoặc bật `innodb_print_all_deadlocks=ON` để ghi mọi deadlock vào log.
- PostgreSQL: log của server, cùng hai view `pg_locks` và `pg_stat_activity`.

**Khi phỏng vấn, trả lời gọn như sau:** *"Deadlock là khi hai transaction giữ khoá mà mỗi bên cần, và chờ nhau thành vòng tròn. DB phát hiện chu trình trong wait-for graph, rollback một nạn nhân; Spring dịch thành `CannotAcquireLockException`. Cách phòng tốt nhất là khoá theo thứ tự nhất quán, ví dụ luôn khoá tài khoản id nhỏ trước; kèm transaction ngắn và index đủ để không khoá thừa. Với MySQL, gap lock của REPEATABLE READ hay gây deadlock. Cuối cùng là retry có backoff, đặt ở tầng bên ngoài transaction để mỗi lần retry là một transaction mới."*

---

## Phần 14: Pagination offset vs keyset

### 14.1. Bài toán: trang 5.000 chậm hơn trang 1 gấp trăm lần

Người dùng lật trang đầu của danh sách đơn hàng: 5 ms. Lật đến trang 5.000: 2 giây. Cùng một câu query, chỉ khác số trang. Nguyên nhân nằm ở cách phân trang bằng `OFFSET`.

### 14.2. Offset

```sql
SELECT * FROM orders ORDER BY created_at DESC, id DESC LIMIT 20 OFFSET 100000;
```

`OFFSET 100000` nghĩa là "bỏ qua 100.000 dòng đầu". Nhưng DB không thể nhảy thẳng tới dòng thứ 100.001; nó phải **đọc 100.020 dòng rồi vứt đi 100.000 dòng**. Càng về các trang sau càng chậm, độ phức tạp tỉ lệ với offset.

Ngoài ra còn vấn đề đúng đắn: nếu giữa lúc xem trang 1 và trang 2 có đơn hàng mới được chèn vào đầu danh sách, mọi dòng bị đẩy xuống một vị trí, nên dòng cuối của trang 1 lại xuất hiện ở đầu trang 2 (trùng). Ngược lại, khi có dòng bị xoá thì có dòng bị sót.

Ưu điểm duy nhất nhưng quan trọng: **nhảy tới trang bất kỳ** được, và rất dễ làm.

### 14.3. Keyset (seek method)

Ý tưởng: thay vì nói "bỏ qua 100.000 dòng", ta nói "**lấy 20 dòng đứng ngay sau dòng cuối cùng tôi đã thấy**".

```sql
-- Trang đầu
SELECT * FROM orders WHERE status = 'PAID' ORDER BY created_at DESC, id DESC LIMIT 20;

-- Trang sau: dùng giá trị của dòng cuối trang trước
SELECT * FROM orders
WHERE status = 'PAID'
  AND (created_at, id) < (:lastCreatedAt, :lastId)     -- row value comparison (PostgreSQL, MySQL 8 hỗ trợ cú pháp)
ORDER BY created_at DESC, id DESC
LIMIT 20;
```

Cơ chế từng bước:
1. Trang đầu trả về 20 dòng. Ứng dụng ghi nhớ `created_at` và `id` của dòng thứ 20.
2. Trang sau thêm điều kiện "nhỏ hơn cặp giá trị đó" (vì đang sắp giảm dần).
3. Với index `(status, created_at, id)`, DB **seek thẳng** tới vị trí đó trong index rồi đọc tiếp 20 dòng. Không đọc thừa dòng nào.

> 💡 **Hình dung đời thường**: offset giống đọc sách mà lần nào cũng **đếm từ trang 1** để tìm trang 500. Keyset giống **kẹp bookmark**: lần sau mở thẳng chỗ đã kẹp.

Các điểm cần nắm:
- **Thời gian ổn định**: trang 1 hay trang 5.000 đều là một lần seek index.
- **ORDER BY phải xác định duy nhất.** Nếu chỉ sắp theo `created_at` và có hai đơn cùng thời điểm, điều kiện `<` có thể bỏ sót. Luôn thêm `id` làm **tie-breaker** (tiêu chí phân xử khi bằng nhau).
- **Lưu ý MySQL**: cú pháp so sánh cặp giá trị `(a, b) < (x, y)` được hỗ trợ, nhưng ở một số phiên bản optimizer không tận dụng index tối ưu. Dạng tương đương an toàn: `created_at < :c OR (created_at = :c AND id < :id)`.
- **Nhược điểm**: không nhảy được tới trang N bất kỳ; khó hỗ trợ sắp xếp theo nhiều cột tuỳ ý (mỗi kiểu sắp xếp cần index riêng).
- **API** thường trả về một `nextCursor` (ví dụ base64 của cặp giá trị cuối cùng), client gửi lại cursor này để lấy trang tiếp. Đây là mô hình **cursor-based pagination** mà GraphQL, Facebook, Stripe dùng.

### 14.4. Chi phí của COUNT

`SELECT COUNT(*)` trên bảng hàng chục triệu dòng với điều kiện phức tạp rất đắt. Trong PostgreSQL còn đắt hơn vì MVCC: DB không lưu sẵn số dòng chính xác, phải kiểm tra "phiên bản này có hiển thị với transaction của tôi không" cho từng tuple.

Các cách giải:
- Dùng `Slice` hoặc `Window` (không cần count).
- Dùng count ước tính, ví dụ `pg_class.reltuples` trong PostgreSQL.
- Cache kết quả count.
- Giới hạn hiển thị, ví dụ "10.000+ kết quả" thay vì con số chính xác.

**Khi phỏng vấn, trả lời gọn như sau:** *"Offset pagination bắt DB đọc rồi bỏ đi N dòng, nên càng về sau càng chậm, và dữ liệu thay đổi giữa các trang gây trùng hoặc sót. Keyset pagination dùng giá trị của dòng cuối trang trước làm điều kiện, như `(created_at, id) < (:c, :id)`, nên mỗi trang chỉ là một lần seek index, thời gian ổn định. Đánh đổi là không nhảy được tới trang bất kỳ và ORDER BY phải duy nhất nhờ thêm id. Tôi cũng tránh COUNT trên bảng lớn bằng Slice, count ước tính hoặc cache."*

---

## Phần 15: Replication, partitioning, sharding

### 15.1. Bài toán: một DB không còn đủ sức

Hệ thống lớn dần. Đầu tiên là đọc quá tải: màn hình báo cáo làm chậm cả luồng đặt hàng. Sau đó bảng `orders` lên tới hàng tỷ dòng, xoá dữ liệu cũ mất hàng giờ. Cuối cùng, ngay cả lượng **ghi** cũng vượt khả năng một server. Ba kỹ thuật dưới đây giải quyết ba vấn đề này, theo mức độ phức tạp tăng dần.

### 15.2. Replication

**Replication** (nhân bản) là giữ nhiều bản sao của cùng một DB. Một server **primary** nhận mọi câu ghi; các server **replica** nhận bản sao thay đổi từ primary và phục vụ câu đọc.

```
            writes                     async/semi-sync replication
  App ───────────────► [Primary] ────────────────────────────► [Replica 1]
   │                                                       └──► [Replica 2]
   └──── reads (read-only) ──────────────────────────────────────┘
```

Mục đích:
- **Scale đọc**: chia tải đọc ra nhiều replica.
- **High availability**: primary hỏng thì nâng một replica lên thay (failover).
- Chạy backup và analytics trên replica mà không ảnh hưởng primary.

**Replication lag** là vấn đề chính. Với replication bất đồng bộ (async), primary commit xong là trả kết quả cho client ngay, rồi mới gửi thay đổi sang replica. Có một khoảng trễ, thường vài mili giây nhưng có lúc lên tới vài giây. Hệ quả: user vừa cập nhật profile, refresh trang, request đọc đi vào replica chưa nhận thay đổi, và user thấy dữ liệu cũ. Yêu cầu "đọc được cái mình vừa ghi" (**read-your-writes**) bị vi phạm.

Cách giải:
- Đọc từ primary trong một khoảng thời gian sau khi user vừa ghi.
- Định tuyến theo session: các request của user vừa ghi đi vào primary.
- Dùng replication semi-sync hoặc synchronous (primary chờ replica xác nhận), đổi lại latency ghi tăng.

**Trong Spring**: dùng `AbstractRoutingDataSource` để chọn DataSource dựa trên cờ `readOnly` của transaction.

```java
public class ReadWriteRoutingDataSource extends AbstractRoutingDataSource {
    @Override
    protected Object determineCurrentLookupKey() {
        // Spring đặt cờ readOnly cho transaction hiện tại
        return TransactionSynchronizationManager.isCurrentTransactionReadOnly() ? "replica" : "primary";
    }
}
```

> ⚠️ Phải bọc routing DataSource bằng **`LazyConnectionDataSourceProxy`**. Lý do: mặc định transaction manager lấy connection **ngay khi transaction bắt đầu**, có khi trước cả lúc cờ `readOnly` được đặt, nên `determineCurrentLookupKey()` đọc sai cờ và luôn trả về primary. `LazyConnectionDataSourceProxy` trì hoãn việc lấy connection thật tới khi câu SQL đầu tiên chạy, lúc đó cờ `readOnly` đã chắc chắn được đặt.

### 15.3. Partitioning (trong một DB)

**Partitioning** chia một bảng logic thành nhiều **partition** vật lý, nhưng vẫn nằm trên **cùng một server**. Ứng dụng vẫn query bảng `orders` như bình thường.

Các kiểu chia:
- **Range**: theo khoảng giá trị, ví dụ mỗi tháng của `created_at` là một partition. Phổ biến cho log, đơn hàng, time-series. Điểm cộng lớn: xoá dữ liệu cũ chỉ là `DROP PARTITION`, chạy gần như tức thì, thay vì DELETE hàng triệu dòng.
- **List**: theo danh sách giá trị, ví dụ theo region.
- **Hash**: theo giá trị băm, để phân bố đều.

**Partition pruning**: khi query có điều kiện trên partition key (ví dụ `created_at >= '2024-06-01'`), DB chỉ quét những partition liên quan, bỏ qua phần còn lại.

> ⚠️ Unique key và primary key thường phải **chứa partition key** (cả MySQL và PostgreSQL), vì DB chỉ đảm bảo tính duy nhất bên trong từng partition.

### 15.4. Sharding (nhiều DB)

**Sharding** chia dữ liệu ra **nhiều DB server độc lập** theo một **shard key**. Ví dụ dữ liệu của user 1 đến 1 triệu nằm ở server A, user 1 triệu đến 2 triệu nằm ở server B. Khác partitioning ở chỗ mỗi shard là một server riêng, nên scale được cả **ghi** lẫn dung lượng.

| Chiến lược | Ưu điểm | Nhược điểm |
|---|---|---|
| Theo khoảng (user_id 1–1M vào shard 1) | Đơn giản, query theo khoảng hiệu quả | Hotspot: user mới đều dồn vào shard cuối |
| Theo hash (`hash(user_id) % N`) | Phân bố đều | Thêm shard thì phải di chuyển rất nhiều dữ liệu; khắc phục bằng **consistent hashing** |
| Theo bảng tra cứu (directory) | Linh hoạt, chuyển dữ liệu dễ | Bảng tra cứu trở thành điểm nghẽn và điểm lỗi duy nhất |

**Consistent hashing** là kỹ thuật băm sao cho khi thêm hoặc bớt một shard, chỉ một phần nhỏ dữ liệu phải di chuyển, thay vì gần như toàn bộ như với `% N`.

Những vấn đề phát sinh khi shard:
- **Query xuyên shard** (JOIN, tổng hợp, sắp xếp toàn cục) trở nên phức tạp và chậm, vì phải gom kết quả từ nhiều server.
- **Transaction xuyên shard** không còn ACID đơn giản. Phải dùng Saga hoặc 2PC (two-phase commit).
- **ID toàn cục**: không dùng auto-increment được nữa (mỗi shard tự tăng sẽ trùng nhau). Dùng Snowflake, TSID, UUIDv7.
- **Rebalancing** khó, và **chọn sai shard key** thì rất khó sửa về sau.
- Công cụ: Vitess (MySQL), Citus (PostgreSQL), Apache ShardingSphere (Java, chạy ở tầng JDBC hoặc proxy).

**Nguyên tắc senior**: sharding là **phương án cuối cùng**. Trước đó hãy đi lần lượt:

```
Tối ưu query/index → Cache → Read replica → Partitioning
   → Tách DB theo domain (vertical split) → Sharding
```

**Khi phỏng vấn, trả lời gọn như sau:** *"Replication giữ các replica để scale đọc và failover; vấn đề chính là replication lag làm vi phạm read-your-writes, nên luồng vừa ghi xong sẽ đọc từ primary. Trong Spring tôi dùng `AbstractRoutingDataSource` theo cờ readOnly, bọc `LazyConnectionDataSourceProxy` để quyết định route sau khi cờ đã được đặt. Partitioning chia một bảng thành nhiều partition trên cùng server, hợp cho dữ liệu theo thời gian vì xoá cũ chỉ là drop partition. Sharding chia dữ liệu ra nhiều server theo shard key, scale được ghi nhưng mất JOIN và transaction xuyên shard, cần ID toàn cục; nên tôi coi nó là phương án cuối."*

---

## Phần 16: SQL vs NoSQL, Redis cơ bản

### 16.1. Khi nào chọn gì

Câu hỏi "SQL hay NoSQL" không có đáp án chung; nó phụ thuộc vào mô hình dữ liệu, yêu cầu nhất quán và cách truy cập.

| Tiêu chí | SQL (PostgreSQL, MySQL) | NoSQL |
|---|---|---|
| Mô hình dữ liệu | Quan hệ, schema chặt chẽ | Document (MongoDB), key-value (Redis, DynamoDB), wide-column (Cassandra), graph (Neo4j) |
| Transaction | ACID đầy đủ, nhiều dòng, nhiều bảng | Thường bị giới hạn (MongoDB có transaction nhiều document từ 4.0; Cassandra chỉ có lightweight transaction) |
| Truy vấn | JOIN, truy vấn tuỳ ý rất linh hoạt | Phải thiết kế theo access pattern từ trước, JOIN hạn chế |
| Scale | Scale dọc cộng replica; scale ngang khó hơn | Thiết kế để scale ngang (theo partition key) |
| Nhất quán | Mạnh | Thường điều chỉnh được hoặc eventual (consistency level của Cassandra; DynamoDB mặc định đọc eventual) |
| Phù hợp | Tài chính, đơn hàng, dữ liệu quan hệ phức tạp | Cache, session, catalog có schema linh hoạt, event/log/time-series khối lượng cực lớn, quan hệ đồ thị |

**Câu trả lời senior**: **mặc định chọn PostgreSQL hoặc MySQL**, trừ khi có yêu cầu cụ thể như throughput ghi cực lớn, schema thay đổi liên tục, latency dưới mili giây, hoặc dữ liệu dạng đồ thị. PostgreSQL có kiểu JSONB nên phủ được nhiều use case dạng document. Một kiến trúc **polyglot persistence** (dùng nhiều loại DB, mỗi loại cho đúng việc) hợp lý thường là: SQL làm nguồn sự thật, Redis làm cache, Elasticsearch phục vụ tìm kiếm.

**CAP**: khi có **network partition** (mạng giữa các node bị đứt), một hệ phân tán phải chọn giữa **Consistency** (mọi node trả cùng dữ liệu, có thể phải từ chối request) và **Availability** (luôn trả lời, có thể trả dữ liệu cũ). **PACELC** mở rộng thêm: khi **không** có partition, hệ thống vẫn phải đánh đổi giữa **Latency** và **Consistency**.

### 16.2. Redis cơ bản

**Redis** là kho key-value lưu **trong bộ nhớ**, nên cực nhanh (thường dưới mili giây).

- Redis xử lý lệnh trên **một luồng chính** (từ Redis 6 có thêm I/O threads cho phần mạng). Vì các lệnh chạy lần lượt, **mỗi lệnh là atomic**: hai client cùng `INCR` một key không bao giờ bị mất lượt tăng.
- Kiểu dữ liệu: String, Hash, List, Set, Sorted Set (ZSET), Bitmap, HyperLogLog, Stream, Geo; JSON qua module hoặc Redis Stack.

| Use case | Cấu trúc / lệnh |
|---|---|
| Cache | String hoặc Hash, kèm `EXPIRE` (TTL) |
| Lưu session | Spring Session Data Redis |
| Rate limiting | `INCR` kèm `EXPIRE`; hoặc Lua script sliding window với ZSET |
| Bảng xếp hạng | Sorted Set (`ZADD`, `ZREVRANGE`) |
| Distributed lock | `SET key value NX PX 30000`, giải phóng bằng Lua script kiểm tra đúng value; hoặc `RLock` của Redisson |
| Queue / pub-sub | List (`LPUSH`/`BRPOP`); Pub/Sub (không bền, mất tin nếu không có ai nghe); Stream (có consumer group, bền) |
| Đếm số phần tử duy nhất | HyperLogLog (ước lượng, tốn rất ít bộ nhớ) |
| Idempotency key | `SET NX` kèm TTL |

Vì sao distributed lock phải giải phóng bằng Lua kiểm tra value? Giả sử client A giữ lock, bị treo quá 30 giây, lock tự hết hạn và client B lấy được. Khi A tỉnh lại và gọi `DEL`, nó sẽ xoá nhầm lock của B. Lưu một giá trị ngẫu nhiên riêng cho mỗi client và chỉ xoá khi value khớp (trong một Lua script để đảm bảo nguyên tử) sẽ tránh được lỗi này.

Vận hành:
- **Persistence** (lưu xuống đĩa): **RDB** là snapshot định kỳ; **AOF** là log ghi nối mọi lệnh (thường cấu hình `appendfsync everysec`, chấp nhận mất tối đa khoảng 1 giây dữ liệu); có thể kết hợp cả hai. Dù vậy, đừng coi Redis là nơi lưu dữ liệu quan trọng **duy nhất**, trừ khi chấp nhận rủi ro.
- **Eviction** (đẩy bớt dữ liệu khi đầy `maxmemory`): `noeviction` (mặc định: từ chối ghi khi đầy), `allkeys-lru`, `volatile-lru`, `allkeys-lfu`, `volatile-ttl`... Với cache, thường dùng `allkeys-lru` hoặc `allkeys-lfu`.
- **High availability**: **Redis Sentinel** theo dõi và tự failover cho mô hình master–replica; **Redis Cluster** chia dữ liệu ra nhiều node theo 16.384 hash slot.
- **Lệnh nguy hiểm ở production**: `KEYS *` duyệt toàn bộ key với độ phức tạp O(n) và **chặn cả server** (vì đơn luồng); dùng `SCAN` thay thế. Xoá một key rất lớn bằng `DEL` cũng chặn server; dùng `UNLINK` để xoá bất đồng bộ.

### 16.3. Cache patterns và các vấn đề

**Cache-aside** (phổ biến nhất):
1. Đọc: tìm trong cache trước. Có thì trả về. Không có (cache miss) thì đọc DB, ghi vào cache, rồi trả về.
2. Ghi: ghi vào DB, rồi **xoá** key trong cache. **Không cập nhật** cache với giá trị mới, vì hai request ghi đồng thời có thể cập nhật cache theo thứ tự ngược với thứ tự ghi DB, để lại giá trị sai trong cache.

Các pattern khác: **write-through** (ghi cache và DB cùng lúc), **write-behind** (ghi cache trước, ghi DB bất đồng bộ sau, có rủi ro mất dữ liệu nếu cache sập).

Ba "tai nạn" kinh điển của cache:
- **Cache penetration** (xuyên thủng): liên tục query một key **không tồn tại** (thường do tấn công), cache không bao giờ có, nên mọi request đâm thẳng vào DB. Giải: cache luôn cả giá trị "không tồn tại" với TTL ngắn, hoặc dùng Bloom filter để chặn key chắc chắn không có.
- **Cache breakdown** (hot key hết hạn): một key cực "nóng" hết hạn, hàng nghìn request cùng miss một lúc và cùng lao vào DB. Giải: khoá hoặc "single-flight" để chỉ một request đi load DB, các request khác chờ kết quả.
- **Cache avalanche** (lở tuyết): rất nhiều key hết hạn **cùng lúc** (ví dụ được nạp cùng lúc với cùng TTL), DB bị dội tải. Giải: thêm độ lệch ngẫu nhiên vào TTL (jitter), làm nóng cache trước (warm-up).

Không nhất quán giữa DB và cache: thường chấp nhận eventual consistency trong phạm vi TTL; hoặc dùng CDC (Debezium đọc log của DB) để invalidate cache khi dữ liệu thay đổi.

```java
@Service
@RequiredArgsConstructor
public class ProductQueryService {
    private final ProductRepository repo;

    // Spring Cache abstraction + Redis (spring-boot-starter-data-redis + @EnableCaching)
    @Cacheable(cacheNames = "product", key = "#id", unless = "#result == null")
    @Transactional(readOnly = true)
    public ProductDto get(Long id) {
        return repo.findById(id).map(ProductDto::from).orElse(null);
    }

    @CacheEvict(cacheNames = "product", key = "#id")
    @Transactional
    public void updatePrice(Long id, BigDecimal price) {
        repo.findById(id).orElseThrow().setPrice(price);
    }
}
```

`@Cacheable` thực hiện bước đọc của cache-aside; `unless = "#result == null"` nghĩa là không cache kết quả null. `@CacheEvict` thực hiện bước xoá cache khi ghi.

> ⚠️ **Bẫy thời điểm evict**: `@CacheEvict` mặc định chạy sau khi method trả về, nhưng **có thể trước khi transaction commit** (tuỳ thứ tự giữa advice cache và advice transaction). Trong khoảng hở đó, một request khác có thể cache miss, đọc DB (vẫn là giá trị cũ vì chưa commit), rồi ghi lại giá trị cũ vào cache, và giá trị sai này sống đến hết TTL. Giải pháp chặt chẽ: evict **sau khi commit** bằng `TransactionSynchronization.afterCommit` hoặc `@TransactionalEventListener(phase = AFTER_COMMIT)`; hoặc dùng kỹ thuật "delayed double delete" (xoá, rồi xoá thêm lần nữa sau một khoảng ngắn).

**Khi phỏng vấn, trả lời gọn như sau:** *"Tôi mặc định chọn PostgreSQL hoặc MySQL vì ACID và JOIN linh hoạt, chỉ chọn NoSQL khi có yêu cầu rõ như ghi cực lớn, latency dưới mili giây hay dữ liệu đồ thị; thường kết hợp SQL làm nguồn sự thật, Redis làm cache, Elasticsearch cho tìm kiếm. Redis đơn luồng nên mỗi lệnh là atomic, dùng cho cache, session, rate limit, leaderboard, distributed lock. Với cache-aside, khi ghi tôi xoá cache chứ không cập nhật, và xoá sau khi commit. Tôi phòng penetration bằng cache giá trị null, breakdown bằng single-flight, avalanche bằng TTL có jitter, và không bao giờ dùng `KEYS *` ở production."*

---

## Góc nhìn từ .NET

| Java / Spring | .NET | Ghi chú |
|---|---|---|
| `JpaRepository<T, ID>` | Repository generic tự viết / `DbSet<T>` | Trong EF Core, `DbSet` đã là repository; Spring Data sinh implementation từ interface |
| Derived query `findByEmail` | LINQ `Where(u => u.Email == email)` | LINQ type-safe lúc biên dịch; derived query được kiểm tra lúc khởi động |
| `@Query` JPQL | LINQ / `FromSql` | |
| Native query | `FromSqlRaw` / `FromSqlInterpolated` / Dapper | `FromSqlInterpolated` tự tham số hoá |
| Projection DTO | `.Select(x => new Dto(...))` | |
| `Specification` | Expression tree động / ghép `IQueryable` | Ghép `IQueryable` tự nhiên hơn nhiều |
| `Pageable` / `Page` | `Skip().Take()` + `Count()` | |
| Auditing `@CreatedDate` | Override `SaveChanges` / `SaveChangesInterceptor` | |
| `JdbcTemplate` / `JdbcClient` | Dapper / ADO.NET | Dapper tương đương JdbcClient kèm RowMapper |
| HikariCP | Connection pooling có sẵn trong ADO.NET provider (SqlClient mặc định `Max Pool Size=100`) | Pool của .NET nằm trong provider; pool của Java là thư viện riêng |
| Flyway / Liquibase | EF Core Migrations / DbUp / FluentMigrator | DbUp gần Flyway nhất |
| `Isolation.DEFAULT` | `IsolationLevel` trong `TransactionScope` (mặc định **Serializable**!) / `BeginTransaction()` | `TransactionScope` mặc định Serializable là bẫy nổi tiếng bên .NET |
| Cây `DataAccessException` | `DbException`, `DbUpdateException` | Spring trừu tượng hoá lỗi DB tốt hơn |
| Spring Cache + Redis | `IDistributedCache` / `HybridCache` (.NET 9) + StackExchange.Redis | |
| `AbstractRoutingDataSource` | Tự viết factory tạo `DbContext` theo đọc/ghi | |

Những khác biệt quan trọng nhất cần lưu ý khi chuyển từ .NET:

**Truy vấn động.** Đây là chỗ Java "thua" rõ nhất. Với `IQueryable`, bạn ghép điều kiện bằng `if` và `Where` một cách tự nhiên, type-safe sẵn. Spring Data buộc bạn chọn giữa derived query (cứng nhắc), Specification (dài dòng, tên field là chuỗi), hoặc thêm thư viện như Querydsl/jOOQ. Khi phỏng vấn, nói được sự khác biệt này và biết dùng static metamodel để bù lại sẽ là điểm cộng.

**Connection pool là thư viện riêng.** Bên .NET, pool nằm sẵn trong provider (`SqlClient`, `Npgsql`), cấu hình qua connection string, mặc định tới 100 connection. Bên Java, pool là một thành phần độc lập (HikariCP) với mặc định chỉ 10 connection. Dev .NET hay bất ngờ khi ứng dụng Java "hết connection" ở mức tải mà bên .NET không hề hấn gì; thường nguyên nhân là transaction dài hoặc OSIV chứ không phải pool quá nhỏ.

**Isolation mặc định.** Bên .NET, `TransactionScope` mặc định là Serializable, một bẫy nổi tiếng gây deadlock. Bên Spring, `Isolation.DEFAULT` lấy mặc định của DB, nên hành vi phụ thuộc vào việc bạn dùng MySQL hay PostgreSQL. Cả hai đều cần đặt isolation một cách có ý thức.

---

## Câu hỏi phỏng vấn thường gặp

### Cơ bản

**Q1. `CrudRepository`, `PagingAndSortingRepository` và `JpaRepository` khác nhau thế nào?**
<details><summary>Đáp án</summary>

`CrudRepository` cung cấp CRUD cơ bản; `PagingAndSortingRepository` thêm `findAll(Sort)` và `findAll(Pageable)`; `JpaRepository` gộp cả hai (qua các bản `List...`) và thêm tính năng riêng của JPA.

Các method JPA thêm vào gồm `flush`, `saveAndFlush`, `deleteAllInBatch`, `getReferenceById` và Query by Example. Xem Phần 1.2.

**Điểm cộng:** nói rõ từ Spring Data 3.0, `PagingAndSortingRepository` không còn kế thừa `CrudRepository` và có thêm `ListCrudRepository` trả `List`; nêu nguyên tắc chỉ mở những method cần thiết bằng cách extend `Repository`.

</details>

**Q2. Derived query method hoạt động thế nào?**
<details><summary>Đáp án</summary>

Spring Data phân tích tên method (bằng `PartTree`) ngay lúc khởi động và sinh JPQL tương ứng; sai tên property thì ứng dụng fail khi start.

Nó hỗ trợ các từ khoá như `And`, `Or`, `Between`, `In`, `Like`, `OrderBy`, `Top`... Phù hợp cho query đơn giản; query phức tạp nên chuyển sang `@Query` hoặc Specification. Xem Phần 2.1.

**Điểm cộng:** cảnh báo `deleteBy` derived load từng entity rồi xoá từng cái; `Containing` sinh `LIKE '%x%'` không dùng được index.

</details>

**Q3. Khi nào dùng native query thay vì JPQL?**
<details><summary>Đáp án</summary>

Khi cần tính năng riêng của DB hoặc muốn tự tối ưu SQL, chấp nhận mất tính portable.

Ví dụ: window function phức tạp, toán tử JSON, full-text search, query hint, các dạng đặc thù như `FOR UPDATE SKIP LOCKED`, upsert `ON CONFLICT`. Đánh đổi: không chạy được trên DB khác, không được kiểm tra lúc khởi động, phải tự viết `countQuery` khi phân trang, và Hibernate có thể flush toàn bộ persistence context trước native query. Xem Phần 2.2.

**Điểm cộng:** nhắc HQL của Hibernate 6 đã hỗ trợ CTE và window function, nên nhiều trường hợp không còn cần native.

</details>

**Q4. `@Modifying` dùng để làm gì? `clearAutomatically` để làm gì?**
<details><summary>Đáp án</summary>

`@Modifying` đánh dấu một `@Query` là câu lệnh ghi (UPDATE/DELETE); `clearAutomatically = true` clear persistence context sau khi chạy để không đọc phải entity cũ.

Bulk operation chạy thẳng xuống DB, bỏ qua persistence context, nên entity đã load có thể giữ giá trị cũ. `flushAutomatically = true` flush thay đổi đang chờ trước khi chạy. Cần có transaction ghi. Bulk update bỏ qua `@Version`, callback và auditing. Xem Phần 2.3.

**Điểm cộng:** giải thích vì sao `SimpleJpaRepository` chỉ có `readOnly = true` ở mức class nên custom query ghi cần `@Transactional` riêng.

</details>

**Q5. Projection là gì? Có những loại nào?**
<details><summary>Đáp án</summary>

Projection là chỉ lấy một phần dữ liệu thay vì entity đầy đủ.

Các loại: interface projection dạng closed (chỉ select đúng cột cần) và open (dùng `@Value` SpEL, phải load cả entity); class hoặc record DTO (thường dùng constructor expression); dynamic projection (truyền `Class<T>` làm tham số). Lợi ích: ít cột hơn, không vào persistence context, không dirty checking. Xem Phần 3.

**Điểm cộng:** biết thay open projection bằng default method để giữ dạng closed.

</details>

**Q6. Page khác Slice thế nào?**
<details><summary>Đáp án</summary>

`Page` chạy thêm câu COUNT để biết tổng số phần tử; `Slice` lấy `size + 1` dòng để biết có trang sau không, không cần COUNT.

Với bảng lớn, nên dùng `Slice` hoặc keyset scrolling (`Window`, Spring Data 3.1+). Xem Phần 5.

**Điểm cộng:** nói về chi phí COUNT trên PostgreSQL do MVCC, và gợi ý count ước tính hoặc hiển thị "10.000+".

</details>

**Q7. Index là gì? Vì sao không index mọi cột?**
<details><summary>Đáp án</summary>

Index là cấu trúc dữ liệu (thường là B+tree) giúp tìm dòng trong O(log n) thay vì quét toàn bảng; không index mọi cột vì index có chi phí.

Mỗi lệnh ghi phải cập nhật tất cả index liên quan; index tốn đĩa và bộ nhớ đệm; optimizer có thêm lựa chọn để cân nhắc; và index trên cột ít giá trị khác nhau hầu như không giúp gì. Xem Phần 10.

**Điểm cộng:** nhắc partial index của PostgreSQL cho cột low-cardinality, và index `(a, b)` đã thay được index `(a)`.

</details>

**Q8. Isolation level mặc định của MySQL và PostgreSQL?**
<details><summary>Đáp án</summary>

MySQL InnoDB mặc định REPEATABLE READ; PostgreSQL mặc định READ COMMITTED (Oracle và SQL Server cũng READ COMMITTED).

`Isolation.DEFAULT` của Spring dùng mặc định của DB, nên cùng một đoạn code chạy trên hai DB có thể hành xử khác nhau. Xem Phần 12.3.

**Điểm cộng:** giải thích InnoDB REPEATABLE READ dùng MVCC cho câu đọc thường và next-key lock cho câu đọc có khoá; REPEATABLE READ của PostgreSQL là snapshot isolation, gặp lỗi serialization thì phải retry.

</details>

### Trung cấp

**Q9. Giải thích composite index và quy tắc leftmost prefix.**
<details><summary>Đáp án</summary>

Composite index được sắp theo thứ tự các cột khai báo, nên chỉ dùng để seek được khi điều kiện bắt đầu từ cột trái nhất và liên tục; gặp cột so sánh khoảng thì các cột sau không seek được nữa.

Index `(a, b, c)` phục vụ được `a`, `a, b`, `a, b, c`, nhưng không phục vụ `b` hay `c` đứng một mình (trừ skip scan trong một số trường hợp hạn chế). Giống danh bạ sắp theo họ rồi tên: không thể tìm nhanh chỉ theo tên. Xem Phần 10.3.

**Điểm cộng:** nêu nguyên tắc đặt cột so sánh bằng trước, cột khoảng sau; `(a, b)` thay được `(a)`; dùng index để tránh `filesort` cho ORDER BY.

</details>

**Q10. Covering index là gì?**
<details><summary>Đáp án</summary>

Covering index là index chứa đủ mọi cột mà query cần, nên DB trả kết quả chỉ từ index mà không đọc bảng.

Trong EXPLAIN, MySQL hiện "Using index", PostgreSQL hiện "Index Only Scan". PostgreSQL có mệnh đề `INCLUDE` để thêm cột chỉ nhằm cover. Với InnoDB, secondary index đã ngầm chứa PK. Đây là lý do nên tránh `select *`. Xem Phần 10.4.

**Điểm cộng:** giải thích vì sao với InnoDB, covering index tránh được lần tra thứ hai vào clustered index.

</details>

**Q11. Bạn đọc EXPLAIN thế nào?**
<details><summary>Đáp án</summary>

Tôi tìm node tốn nhất và xem DB truy cập bảng bằng cách nào: full scan hay index, join bằng thuật toán gì, có sort trên đĩa không.

Với MySQL: xem `type` (tránh `ALL`), `key`, `rows`, và `Extra` (`Using filesort`, `Using temporary` là dấu hiệu xấu; `Using index` là tốt). Với PostgreSQL: dùng `EXPLAIN (ANALYZE, BUFFERS)`, so số dòng ước tính với thực tế (lệch nhiều thì chạy `ANALYZE`), xem loại scan và join (Nested Loop hay Hash Join), sort có tràn ra đĩa không. Xem Phần 11.

**Điểm cộng:** nhắc `EXPLAIN ANALYZE` thực sự chạy query; dùng `pg_stat_statements` hoặc slow log để chọn query cần tối ưu theo tổng thời gian, không chỉ query chậm nhất.

</details>

**Q12. Cấu hình HikariCP thế nào? Pool size bao nhiêu?**
<details><summary>Đáp án</summary>

Các tham số chính là `maximum-pool-size` (mặc định 10), `minimum-idle` (mặc định bằng max), `connection-timeout` (30 giây), `max-lifetime` (30 phút, phải ngắn hơn timeout phía DB và mạng) và `leak-detection-threshold`. Pool size bắt đầu từ `core_count * 2 + spindle` của DB server rồi đo.

Tổng pool của mọi instance phải nhỏ hơn `max_connections` của DB. Theo dõi bằng metrics `pending` và `usage`. Pool lớn không làm hệ thống nhanh hơn. Xem Phần 8.

**Điểm cộng:** khi gặp lỗi hết connection, chẩn đoán transaction dài, OSIV, leak thay vì tăng pool; nhắc PgBouncer khi có nhiều pod; virtual threads không có nghĩa là phải tăng pool.

</details>

**Q13. Flyway và Liquibase, chọn cái nào? Làm migration không downtime thế nào?**
<details><summary>Đáp án</summary>

Flyway đơn giản với SQL thuần; Liquibase có changelog trừu tượng, rollback khai báo và hỗ trợ nhiều DB. Migration không downtime dùng mô hình expand–contract.

Expand–contract: thêm cột mới nullable, ghi vào cả hai cột, backfill theo batch, rồi bỏ cột cũ ở release sau. Tránh DDL khoá bảng lâu (`CREATE INDEX CONCURRENTLY`, online DDL). Migration phải tương thích với phiên bản ứng dụng trước, vì khi rolling deploy hai phiên bản cùng chạy. Xem Phần 9.

**Điểm cộng:** biết `CREATE INDEX CONCURRENTLY` không chạy được trong transaction nên cần cấu hình riêng với Flyway; biết lỗi lock treo của Liquibase.

</details>

**Q14. Offset pagination có vấn đề gì? Keyset pagination giải quyết ra sao?**
<details><summary>Đáp án</summary>

Offset lớn bắt DB đọc rồi bỏ qua N dòng nên chậm dần tuyến tính, và dữ liệu thay đổi giữa các trang gây trùng hoặc sót. Keyset dùng giá trị dòng cuối làm điều kiện để seek index, thời gian ổn định.

Câu keyset điển hình: `WHERE (created_at, id) < (:c, :id) ORDER BY created_at DESC, id DESC LIMIT n`. Đánh đổi: không nhảy trang được, ORDER BY phải duy nhất, phải mã hoá cursor trả cho client. Xem Phần 14.

**Điểm cộng:** nhắc dạng điều kiện tương đương an toàn cho MySQL, và `Window`/`ScrollPosition` của Spring Data.

</details>

**Q15. Deadlock DB là gì, làm sao phòng tránh?**
<details><summary>Đáp án</summary>

Deadlock là khi hai (hoặc nhiều) transaction giữ khoá và chờ khoá của nhau thành vòng tròn; DB phát hiện và rollback một nạn nhân.

Phòng tránh: khoá theo thứ tự nhất quán, transaction ngắn, index đủ để không khoá thừa, giảm gap lock (READ COMMITTED trên MySQL), và retry nạn nhân có backoff. Xem Phần 13.

**Điểm cộng:** biết đọc `SHOW ENGINE INNODB STATUS`; biết Spring dịch lỗi thành `CannotAcquireLockException`; đặt retry ở tầng bên ngoài transaction.

</details>

**Q16. Specification dùng khi nào? Có nhược điểm gì?**
<details><summary>Đáp án</summary>

Specification dùng cho filter động với nhiều điều kiện tuỳ chọn, ghép được bằng `and`/`or`/`not`, và an toàn với SQL injection.

Nhược điểm: dài dòng; tên field dạng chuỗi (khắc phục bằng static metamodel); fetch join kèm phân trang phải xử lý riêng cho count query. Thay thế: Querydsl, jOOQ. Xem Phần 4.

**Điểm cộng:** biết trả `null` từ Specification để bỏ qua điều kiện, và kiểm tra `query.getResultType()` để không fetch trong count query.

</details>

**Q17. JdbcTemplate khác JPA thế nào, khi nào dùng?**
<details><summary>Đáp án</summary>

JdbcTemplate chạy SQL trực tiếp, không có persistence context, không lazy loading, không dirty checking; kết quả được map bằng RowMapper. Dùng cho báo cáo, batch và query cần tối ưu tay.

Nó dịch `SQLException` sang cây `DataAccessException`, và dùng chung connection với transaction Spring nên trộn được với JPA trong một transaction (nhớ flush JPA trước). Spring 6.1 có `JdbcClient` với API fluent. Xem Phần 7.

**Điểm cộng:** phân biệt Spring Data JDBC (một ORM đơn giản) với JdbcTemplate và Spring Data JPA.

</details>

### Senior

**Q18. API danh sách đơn hàng chậm dần khi bảng lên 50 triệu dòng. Bạn điều tra và xử lý thế nào?**
<details><summary>Đáp án</summary>

Đo trước để biết chậm ở đâu, rồi xử lý theo thứ tự: index và cách phân trang, bỏ COUNT, projection, sau đó mới tới partition, search engine, replica.

1. **Đo**: dùng APM hoặc trace xem thời gian nằm ở DB hay ứng dụng, và số query mỗi request (có N+1 không?).
2. **Lấy SQL thật, chạy EXPLAIN ANALYZE**: có COUNT cho `Page` không? OFFSET có lớn không? Sort có dùng index không? Có full scan không?
3. **Xử lý**: composite index khớp WHERE và ORDER BY; bỏ count (dùng `Slice`) hoặc dùng count ước tính; keyset pagination; projection thay vì entity; giới hạn page size.
4. **Dữ liệu cũ**: partition theo thời gian, archive.
5. **Filter tự do hoặc full-text**: đẩy sang Elasticsearch/OpenSearch qua CDC.
6. **Tải đọc nặng**: read replica (chấp nhận lag) và cache.

**Điểm cộng:** nói rõ bạn sẽ đo lại sau mỗi thay đổi, và cân nhắc ảnh hưởng của index mới lên hiệu năng ghi.

</details>

**Q19. Ứng dụng chạy tốt trên PostgreSQL nhưng chuyển sang MySQL thì xuất hiện deadlock nhiều. Vì sao?**
<details><summary>Đáp án</summary>

Vì isolation mặc định và cơ chế khoá khác nhau: MySQL InnoDB REPEATABLE READ dùng next-key lock và gap lock cho UPDATE/DELETE/`FOR UPDATE`, trong khi PostgreSQL READ COMMITTED không có gap lock.

InnoDB khoá cả khoảng trống giữa các dòng, đặc biệt khi điều kiện không có index phù hợp thì khoá nhiều dòng hơn cần thiết, và INSERT vào khoảng bị khoá sẽ bị chặn. Cách giải: thêm index cho điều kiện của câu ghi, chuyển MySQL sang READ COMMITTED (binlog format ROW), khoá theo thứ tự, giữ transaction ngắn, và retry. Xem Phần 12.5 và 13.

**Điểm cộng:** nêu cách xác nhận giả thuyết bằng mục LATEST DETECTED DEADLOCK trong `SHOW ENGINE INNODB STATUS`.

</details>

**Q20. Làm sao đảm bảo không bán vượt tồn kho khi nhiều request đồng thời?**
<details><summary>Đáp án</summary>

Cách đơn giản và hiệu quả nhất là atomic conditional update `UPDATE ... SET qty = qty - ? WHERE id = ? AND qty >= ?` rồi kiểm tra số dòng bị ảnh hưởng.

Các lựa chọn khác: `SELECT ... FOR UPDATE` rồi kiểm tra; optimistic `@Version` kèm retry (kém khi xung đột cao); Redis `DECRBY` hoặc Lua script làm lớp chặn phía trước, DB vẫn là nguồn sự thật và có đối soát sau; constraint `CHECK (qty >= 0)` làm lưới an toàn cuối cùng.

**Điểm cộng:** chỉ ra lỗi đọc–tính–ghi trong Java dưới InnoDB REPEATABLE READ (snapshot read khác current read), xem Phần 12.5.

</details>

**Q21. Thiết kế read/write splitting trong Spring Boot.**
<details><summary>Đáp án</summary>

Dùng hai DataSource (primary, replica) với `AbstractRoutingDataSource` chọn theo `TransactionSynchronizationManager.isCurrentTransactionReadOnly()`, bọc trong `LazyConnectionDataSourceProxy`.

`LazyConnectionDataSourceProxy` đảm bảo connection chỉ được lấy khi chạy câu SQL đầu tiên, tức sau khi cờ readOnly đã được đặt. Service đọc dùng `@Transactional(readOnly = true)`. Xử lý replication lag: các luồng "vừa ghi xong đọc lại" dùng primary; theo dõi lag; chuyển về primary khi replica lỗi. Xem Phần 15.2.

**Điểm cộng:** giải thích được vì sao thiếu `LazyConnectionDataSourceProxy` thì mọi thứ đều đi vào primary.

</details>

**Q22. Khi nào bạn chọn NoSQL thay vì SQL? Cho ví dụ cụ thể.**
<details><summary>Đáp án</summary>

Mặc định là SQL; tôi chọn NoSQL khi access pattern rõ ràng và có yêu cầu đặc thù mà SQL đáp ứng kém.

Ví dụ: Redis cho cache, session, rate limit, leaderboard (latency dưới mili giây); Cassandra/ScyllaDB cho ghi time-series hoặc event khối lượng cực lớn, phân tán nhiều vùng; MongoDB cho catalog sản phẩm có thuộc tính thay đổi theo loại (dù JSONB của PostgreSQL cũng làm được); Elasticsearch cho full-text search; Neo4j cho quan hệ đồ thị nhiều bước. Luôn nêu đánh đổi: transaction, nhất quán, JOIN, và chi phí vận hành thêm một hệ thống. Xem Phần 16.1.

**Điểm cộng:** nhắc CAP/PACELC và khái niệm polyglot persistence.

</details>

**Q23. Khi nào cần sharding? Những vấn đề gì phát sinh?**
<details><summary>Đáp án</summary>

Khi một primary không còn chịu nổi lượng ghi hoặc dung lượng, sau khi đã tối ưu query, cache, replica, partition và tách DB theo domain.

Vấn đề phát sinh: chọn shard key (tránh hotspot, phần lớn query nằm gọn trong một shard), query và transaction xuyên shard (cần Saga), ID toàn cục, rebalancing (consistent hashing), vận hành và backup nhất quán. Công cụ: Vitess, Citus, ShardingSphere. Xem Phần 15.4.

**Điểm cộng:** trình bày được thứ tự "leo thang" từ tối ưu query tới sharding.

</details>

**Q24. Cache và DB không nhất quán — bạn xử lý thế nào?**
<details><summary>Đáp án</summary>

Với cache-aside, ghi DB rồi xoá cache (không set), và xoá sau khi commit; phần race còn lại xử lý bằng TTL ngắn, delayed double delete hoặc CDC.

Race còn lại: một reader đọc DB (giá trị cũ) trước khi writer commit, rồi set giá trị cũ vào cache sau khi writer đã xoá. Với dữ liệu yêu cầu nhất quán mạnh như số dư, không cache, hoặc cache kèm version. Kèm theo chống stampede: single-flight hoặc lock, TTL có jitter, cache giá trị null. Xem Phần 16.3.

**Điểm cộng:** chỉ ra bẫy `@CacheEvict` có thể chạy trước commit, và cách dùng `@TransactionalEventListener(phase = AFTER_COMMIT)`.

</details>

**Q25. MVCC hoạt động thế nào và ảnh hưởng gì tới vận hành?**
<details><summary>Đáp án</summary>

Mỗi dòng có nhiều phiên bản và mỗi transaction đọc theo snapshot của nó, nên reader không chặn writer; cái giá là phải giữ và dọn các phiên bản cũ.

PostgreSQL lưu phiên bản cũ ngay trong heap nên cần autovacuum; transaction dài (hoặc session ở trạng thái `idle in transaction`) ngăn vacuum, gây bloat, và nếu bỏ mặc lâu có thể dẫn tới transaction ID wraparound. InnoDB giữ phiên bản cũ trong undo log; transaction dài làm history list dài và query chậm. Vì vậy: giữ transaction ngắn, giám sát `idle in transaction`, đặt `idle_in_transaction_session_timeout` (PostgreSQL). Xem Phần 12.4.

**Điểm cộng:** liên hệ với ứng dụng Spring: OSIV hoặc gọi HTTP trong transaction chính là nguồn tạo ra transaction dài.

</details>

**Q26. Mất bao nhiêu query khi gọi `repo.findAll(spec, pageable)` với spec có fetch join? Có vấn đề gì?**
<details><summary>Đáp án</summary>

Hai query: một lấy dữ liệu và một COUNT; vấn đề là count query cũng áp dụng spec, nên fetch join trong đó gây lỗi.

Lỗi điển hình: "query specified join fetching, but the owner of the fetched association was not present in the select list". Phải kiểm tra `query.getResultType()` để chỉ fetch ở query lấy dữ liệu. Ngoài ra, nếu fetch một collection thì phân trang bị thực hiện trong RAM (cảnh báo HHH90003004). Xem Phần 4.2.

**Điểm cộng:** đề xuất tách thành query lấy id theo trang rồi fetch theo id, hoặc dùng `@BatchSize` thay cho fetch collection.

</details>

---

## Bẫy thường gặp & câu hỏi follow-up

**1. Nghĩ `PagingAndSortingRepository` có `save()` ở Spring Data 3.**
- (a) Sai: "Extend `PagingAndSortingRepository` là có đủ CRUD."
- (b) Vì sao sai: từ 3.0 nó không còn kế thừa `CrudRepository`.
- (c) Đúng: "Extend thêm `CrudRepository`/`ListCrudRepository`, hoặc dùng `JpaRepository`."

**2. Dùng `findByNameContaining` trên bảng lớn.**
- (a) Sai: "Derived query này đủ cho tính năng tìm kiếm."
- (b) Vì sao sai: nó sinh `LIKE '%x%'`, không dùng được B-tree index, dẫn tới full scan. Follow-up: "Làm sao tìm kiếm nhanh?"
- (c) Đúng: "Dùng full-text index, `pg_trgm`, hoặc Elasticsearch."

**3. Bulk `@Modifying` rồi đọc lại entity.**
- (a) Sai: "Sau câu update, entity đã load sẽ có giá trị mới; `updatedAt` và version cũng được cập nhật."
- (b) Vì sao sai: bulk update bỏ qua persistence context, auditing và `@Version`.
- (c) Đúng: "Dùng `clearAutomatically = true`, và tự cập nhật cột audit/version trong câu SQL nếu cần."

**4. Tưởng open projection SpEL là tối ưu.**
- (a) Sai: "Dùng projection là chỉ select vài cột."
- (b) Vì sao sai: open projection phải load cả entity.
- (c) Đúng: "Dùng closed projection, có thể kèm default method."

**5. Nói "thêm index là nhanh".**
- (a) Sai: "Query chậm thì thêm index."
- (b) Vì sao sai: bỏ qua chi phí ghi, quy tắc leftmost prefix và điều kiện sargable; index có thể không được dùng.
- (c) Đúng: "Xem EXPLAIN, thiết kế composite index theo thứ tự đúng, viết điều kiện sargable, và cân nhắc chi phí ghi."

**6. `WHERE YEAR(created_at) = 2024`.**
- (a) Sai: "Có index trên `created_at` nên nhanh."
- (b) Vì sao sai: bọc cột trong hàm làm index không dùng được.
- (c) Đúng: "Viết lại thành `created_at >= '2024-01-01' AND created_at < '2025-01-01'`."

**7. Nghĩ isolation mặc định của mọi DB là như nhau.**
- (a) Sai: "Spring mặc định READ COMMITTED."
- (b) Vì sao sai: `Isolation.DEFAULT` lấy mặc định của DB; MySQL InnoDB là REPEATABLE READ.
- (c) Đúng: "Mặc định phụ thuộc DB; cần biết DB mình dùng và đặt isolation có ý thức khi cần."

**8. Tăng pool size để sửa lỗi timeout.**
- (a) Sai: "Hết connection thì tăng `maximum-pool-size` lên 100."
- (b) Vì sao sai: thường nguyên nhân là transaction dài, OSIV hoặc leak; pool lớn còn làm DB quá tải. Follow-up: "Pool 100 nhân 20 pod thì DB chịu nổi không?"
- (c) Đúng: "Tìm nguyên nhân giữ connection bằng metrics và leak detection trước; chỉnh pool dựa trên đo đạc."

**9. `max-lifetime` dài hơn `wait_timeout` của MySQL.**
- (a) Sai: "Để mặc định là được."
- (b) Vì sao sai: DB cắt connection trước khi Hikari thay, gây lỗi "communications link failure" ngẫu nhiên.
- (c) Đúng: "Đặt `max-lifetime` ngắn hơn timeout phía DB và hạ tầng mạng."

**10. Retry deadlock trong cùng transaction.**
- (a) Sai: "Bắt exception deadlock rồi thử lại câu lệnh ngay."
- (b) Vì sao sai: transaction đã bị rollback, thử lại trong nó không có tác dụng.
- (c) Đúng: "Retry ở tầng ngoài, mỗi lần là một transaction mới."

**11. Sửa file migration Flyway đã chạy.**
- (a) Sai: "Sửa lại file V3 cho đúng."
- (b) Vì sao sai: checksum không khớp, ứng dụng fail khi khởi động ở các môi trường đã chạy file đó.
- (c) Đúng: "Viết migration mới để sửa (roll forward)."

**12. Dùng UUID v4 làm PK trong InnoDB.**
- (a) Sai: "UUID là PK tốt cho hệ phân tán."
- (b) Vì sao sai: giá trị ngẫu nhiên gây page split, phân mảnh, và làm mọi secondary index phình to.
- (c) Đúng: "Dùng UUID v7, ULID hoặc TSID tăng theo thời gian."

**13. Chạy `KEYS *` trên Redis production.**
- (a) Sai: "Dùng `KEYS` để tìm key cần xoá."
- (b) Vì sao sai: O(n) và chặn toàn bộ server vì Redis đơn luồng.
- (c) Đúng: "Dùng `SCAN`; xoá key lớn bằng `UNLINK`."

**14. Evict cache trước khi transaction commit.**
- (a) Sai: "Có `@CacheEvict` trên method là an toàn."
- (b) Vì sao sai: request khác có thể đọc DB cũ và cache lại giá trị cũ trong khoảng hở.
- (c) Đúng: "Evict sau commit bằng `@TransactionalEventListener(phase = AFTER_COMMIT)` hoặc `afterCommit`."

**Các follow-up hay gặp:**

- *"Read replica bị lag 5 giây, user cập nhật profile rồi refresh không thấy thay đổi, xử lý sao?"* Trả lời: đọc từ primary trong một khoảng sau khi user ghi, hoặc định tuyến theo session; theo dõi lag và chuyển về primary khi lag vượt ngưỡng.
- *"COUNT(*) trong PostgreSQL vì sao chậm hơn MySQL MyISAM?"* Trả lời: vì MVCC, PostgreSQL phải kiểm tra từng tuple có hiển thị với transaction hiện tại không, và không lưu sẵn số dòng chính xác; MyISAM không có transaction nên lưu sẵn được.

---

## Bài tập thực hành

1. **Repository đủ loại query**: tạo entity `Order`/`Customer`, viết derived query, `@Query` JPQL, native query trả `Page`, interface projection, record projection, dynamic projection. Bật log SQL và so sánh các cột được select trong từng trường hợp.
2. **Specification**: xây API tìm kiếm sản phẩm với 5 filter tuỳ chọn, phân trang và sort có whitelist. Viết test với Testcontainers PostgreSQL.
3. **Index & EXPLAIN**: sinh 5 triệu dòng `orders` (dùng `generate_series` của PostgreSQL). Đo query theo `customer_id + status + ORDER BY created_at` trước và sau khi tạo composite index; thử các thứ tự cột khác nhau; thử covering index với `INCLUDE`; ghi lại kết quả EXPLAIN của từng lần.
4. **Offset vs keyset**: so sánh thời gian lấy trang 1, 1.000, 10.000 bằng OFFSET và bằng keyset; thử `Window`/`ScrollPosition` của Spring Data.
5. **Isolation & deadlock**: mở hai session `psql`/`mysql`, tái hiện non-repeatable read ở READ COMMITTED, lost update ở InnoDB REPEATABLE READ với kiểu đọc–tính–ghi, và deadlock chuyển tiền. Sau đó viết code Spring xử lý bằng `@Retryable`.
6. **HikariCP**: đặt `maximum-pool-size=3`, `leak-detection-threshold=2000`, viết endpoint gọi `Thread.sleep(5000)` trong `@Transactional`, bắn 10 request đồng thời, quan sát log timeout và metrics `/actuator/metrics/hikaricp.connections.pending`.

---

## Tài liệu tham khảo

- Spring Data JPA Reference – https://docs.spring.io/spring-data/jpa/reference/
- Spring Framework Reference (Data Access: JDBC, Transactions) – https://docs.spring.io/spring-framework/reference/
- Spring Boot Reference – https://docs.spring.io/spring-boot/
- HikariCP – https://github.com/brettwooldridge/HikariCP (wiki "About Pool Sizing")
- Flyway – https://documentation.red-gate.com/flyway ; Liquibase – https://docs.liquibase.com/
- PostgreSQL Documentation – https://www.postgresql.org/docs/ (chương Indexes, Concurrency Control, Using EXPLAIN)
- MySQL Reference Manual – https://dev.mysql.com/doc/ (InnoDB Locking and Transaction Model)
- Markus Winand, *SQL Performance Explained* và https://use-the-index-luke.com/
- Martin Kleppmann, *Designing Data-Intensive Applications*
- Redis Documentation – https://redis.io/docs/
