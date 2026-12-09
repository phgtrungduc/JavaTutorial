# 07-data-access – Code mẫu JPA/Hibernate, Spring Data, SQL

Module này biến các phần "phải chạy lên mới thấy" trong `01-jpa-hibernate.md` và `02-spring-data-sql-database.md` thành **test JUnit** dùng `@DataJpaTest` + H2 in-memory. Mỗi test class là một chủ đề. Test in ra mọi câu SQL (`Hibernate: select ...`) và dùng **Hibernate Statistics** để *đếm* số câu SQL rồi assert, nên bạn thấy tận mắt N+1, batch insert, `for update`... và test sẽ đỏ ngay khi bạn "chọc" làm hỏng.

Nghiệp vụ dùng chung (package `com.tutorial.dataaccess.domain`): `TradeOrder` (lệnh) có nhiều `Execution` (lần khớp), thuộc một `Account` (tài khoản tiền, có `@Version`). Thêm vài entity phụ cho từng demo: `CashWallet` (không `@Version`, để tái hiện lost update), `AuditEvent` (id IDENTITY) và `MarketTick` (id SEQUENCE) để so sánh batch insert.

## Cách chạy

```bash
# Toàn bộ module (chạy từ thư mục gốc repo)
mvn -q -f 07-data-access/examples/pom.xml test

# Một chủ đề
mvn -f 07-data-access/examples/pom.xml test -Dtest=NPlusOneTest
```

- **IntelliJ**: mở `pom.xml` ở thư mục gốc repo (Open as Project), mở test class, bấm nút Run cạnh tên class hoặc tên method. Console hiện SQL và các dòng `[KẾT QUẢ] ...`.
- **Windows terminal bị lỗi dấu tiếng Việt** (hiện `K?T QU?`): đó là Maven in ra theo code page của console. Chạy `set MAVEN_OPTS=-Dstdout.encoding=UTF-8` (cmd) hoặc `$env:MAVEN_OPTS="-Dstdout.encoding=UTF-8"` (PowerShell) trước lệnh `mvn`.
- Có `-q` hay không thì output của test (SQL, `[KẾT QUẢ]`) vẫn hiện; bỏ `-q` để thấy thêm dòng tổng kết `Tests run: ...` của từng class.

Cấu hình chung ở `src/main/resources/application.properties`: `show-sql=true`, `generate_statistics=true`, `open-in-view=false`, `ddl-auto=create-drop`, Flyway tắt (chỉ bật trong `FlywayMigrationTest`).

## Các ví dụ

| File/Class (`src/test/java/com/tutorial/dataaccess/`) | Minh họa gì | Phần trong file .md | Lệnh chạy |
|---|---|---|---|
| `NPlusOneTest` | N+1 khi duyệt lazy `executions`: 11 câu SQL; JOIN FETCH và `@EntityGraph` còn 1 câu | 01, Phần 7.1–7.4 | `-Dtest=NPlusOneTest` |
| `BatchFetchSizeTest` | `default_batch_fetch_size=5`: còn 1 + 10/5 = 3 câu, không sửa query, phân trang vẫn đúng | 01, Phần 7.5 | `-Dtest=BatchFetchSizeTest` |
| `PersistenceContextTest` | First-level cache; dirty checking (sửa field không `save()` vẫn UPDATE); `readOnly` không flush; detached/merge; bulk update làm entity "cũ" | 01, Phần 2, 3, 4, 9.6 | `-Dtest=PersistenceContextTest` |
| `LazyLoadingTest` | `LazyInitializationException` ngoài transaction; proxy của `getReferenceById` (class `Account$HibernateProxy`) | 01, Phần 4.5, 6.3–6.5 | `-Dtest=LazyLoadingTest` |
| `OptimisticLockingTest` | Lost update (số dư 800 thay vì 1300); `@Version` → `ObjectOptimisticLockingFailureException`; retry đúng cách | 01, Phần 10.1–10.2 | `-Dtest=OptimisticLockingTest` |
| `PessimisticLockingTest` | Hai thread, `SELECT ... FOR UPDATE`: B bị chặn ~600 ms rồi đọc số dư mới nhất | 01, Phần 10.3–10.4 | `-Dtest=PessimisticLockingTest` |
| `IsolationLevelTest` | Non-repeatable read ở READ COMMITTED, REPEATABLE READ đọc snapshot; first-level cache của JPA "che" thay đổi | 02, Phần 12 | `-Dtest=IsolationLevelTest` |
| `ProjectionAndPagingTest` | Interface projection (0 entity), record DTO `select new`; `Page` (có COUNT) vs `Slice`; keyset pagination | 02, Phần 3, 5, 14; 01, Phần 7.6 | `-Dtest=ProjectionAndPagingTest` |
| `BatchInsertTest` | `saveAll` 100 dòng: IDENTITY = 100 statement, SEQUENCE pooled + `jdbc.batch_size` = 4 statement | 01, Phần 9.2–9.5 | `-Dtest=BatchInsertTest` |
| `JdbcClientTest` | `JdbcTemplate.batchUpdate`, `JdbcClient` map vào record; JdbcTemplate không thấy entity chưa flush | 02, Phần 7 | `-Dtest=JdbcClientTest` |
| `FlywayMigrationTest` | Flyway chạy `V1__`, `V2__` rồi Hibernate `ddl-auto=validate` | 02, Phần 9; 01, Phần 12.1 | `-Dtest=FlywayMigrationTest` |

Mã nguồn chính: entity trong `src/main/java/.../domain`, repository (JOIN FETCH, `@EntityGraph`, projection, `@Lock`, `@Modifying`) trong `src/main/java/.../repository`, migration trong `src/main/resources/db/migration`. `SqlStats` (trong test) là lớp nhỏ bọc Hibernate Statistics để đếm câu SQL.

## Thứ tự gợi ý và một thí nghiệm "chọc ngoáy" cho mỗi bài

1. **NPlusOneTest**: tăng số lệnh seed từ 10 lên 50, test báo 51 câu SQL. Số câu tăng theo dữ liệu, nên máy dev không thấy chậm.
2. **BatchFetchSizeTest**: đổi `default_batch_fetch_size=5` thành `3`, thấy 1 + 4 = 5 câu.
3. **PersistenceContextTest**: thêm `em.detach(acc)` ngay sau `find` trong test dirty checking. UPDATE biến mất vì entity không còn được theo dõi.
4. **LazyLoadingTest**: thay `findById` bằng `findByStatus(NEW).get(0)` (có `@EntityGraph`). Hết exception, đây là cách sửa đúng thay vì bật OSIV.
5. **OptimisticLockingTest**: comment `@Version` trong `Account`, khoản nạp 500 lại biến mất.
6. **PessimisticLockingTest**: đổi `findForUpdate` thành `findById`. B không chờ nữa, và giao dịch commit sau sẽ nổ optimistic lock.
7. **IsolationLevelTest**: thêm `em.refresh(acc)` trước lần đọc thứ hai trong test JPA, thấy 2000.
8. **ProjectionAndPagingTest**: thêm getter dùng `@Value("#{target...}")` vào `OrderView` (open projection). Spring Data quay lại load nguyên entity.
9. **BatchInsertTest**: đổi `allocationSize = 50` của `MarketTick` thành `1`, thấy ~102 statement vì mỗi id một lần gọi sequence.
10. **JdbcClientTest**: đổi alias cột trong SQL (`symbol as sym`), record nhận `symbol = null` vì map theo tên cột.
11. **FlywayMigrationTest**: thêm field `currency` vào `Account` mà không viết `V3__...sql`, test đỏ với "Schema-validation: missing column".

Mỗi test class có khối Javadoc đầu file ghi rõ: minh họa gì, kết quả mong đợi và vì sao, và 2–4 thí nghiệm khác.

## Ghi chú kỹ thuật

- `@DataJpaTest` tự thay DataSource bằng một H2 in-memory riêng cho mỗi cấu hình context, và mặc định bọc mỗi test trong transaction rồi rollback. Những test cần thấy ranh giới commit thật (dirty checking, lock, isolation, lazy) tắt việc này bằng `@Transactional(propagation = NOT_SUPPORTED)`, tự mở transaction bằng `TransactionTemplate` và dọn dữ liệu ở `@AfterEach`.
- H2 không phải PostgreSQL. Hành vi lock và isolation ở đây là của H2 2.x (MVCC). Lock timeout mặc định của H2 chỉ khoảng 2 giây, và hint `jakarta.persistence.lock.timeout` dương bị H2 bỏ qua. Muốn kiểm chứng trên DB thật thì dùng Testcontainers (xem module 10-testing).
