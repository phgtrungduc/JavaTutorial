# 10-testing: code mẫu JUnit 5, AssertJ, Mockito, Spring Boot Test, Testcontainers

Module này là một ứng dụng OMS tí hon (`TestingDemoApplication`: đặt lệnh, kiểm tra giờ giao dịch, gọi hệ thống rủi ro, lưu DB, publish event, REST API) cùng một bộ test phủ đủ các tầng của test pyramid. Code nghiệp vụ ở `src/main/java` cố ý đơn giản; phần đáng đọc nằm ở `src/test/java`. Mỗi test class có khối Javadoc đầu file: minh họa gì (kèm Phần tương ứng trong `01-testing-junit-mockito-spring.md`), kết quả mong đợi, và "thử chọc ngoáy".

Hai quyết định thiết kế giúp code dễ test, bạn sẽ thấy chúng được tận dụng khắp các test:

- **Thời gian lấy qua bean `java.time.Clock`**, không gọi `Instant.now()` trực tiếp. Unit test truyền `Clock.fixed(...)`, integration test thay bean bằng `@TestBean`. Kết quả: test cho cùng một kết quả dù chạy lúc 3 giờ sáng hay Chủ nhật.
- **Hệ thống ngoài nằm sau interface** (`RiskClient`, `OrderEventPublisher`), nên mock được ở mọi tầng.

## Cách chạy

```bash
# Toàn bộ test (65 test, khoảng 30 giây; test Testcontainers tự SKIP nếu Docker không chạy)
mvn -q -f 10-testing/examples/pom.xml test

# Một test class / một method
mvn -q -f 10-testing/examples/pom.xml test -Dtest=OrderServiceTest
mvn -q -f 10-testing/examples/pom.xml test -Dtest=OrderServiceTest#datLenhHopLe_luuVaPublish

# Chạy ứng dụng thật (cổng 8080, Ctrl+C để dừng)
mvn -q -f 10-testing/examples/pom.xml spring-boot:run
curl -X POST localhost:8080/api/orders -H "Content-Type: application/json" -d "{\"accountId\":\"A1\",\"symbol\":\"VNM\",\"side\":\"BUY\",\"qty\":100,\"price\":65000}"
```

Ngoài giờ giao dịch (sau 14:30, nghỉ trưa, cuối tuần), lệnh POST nhận 422 "Ngoài giờ giao dịch". Đó đúng là hành vi thiết kế, và cũng là lý do các test phải đóng băng thời gian.

Trong IntelliJ: mở `pom.xml` gốc của repo, bấm Run cạnh tên test class/method. Cây kết quả hiển thị theo `@DisplayName` và `@Nested`; mỗi bộ dữ liệu của `@ParameterizedTest` là một dòng riêng.

> Nếu console Windows hiện tiếng Việt thành `?`, chạy `chcp 65001` trước. Chỉ là vấn đề hiển thị.

## Test pyramid: module này đặt mỗi test ở tầng nào

```
                 /\
                /E2E\            (không có ở đây) Toàn hệ thống đã deploy: Playwright, REST Assured... chậm, giòn, ít
               /------\
              / Integ- \         OrderFlowIntegrationTest        @SpringBootTest + MockMvc + H2: mọi tầng thật
             /  ration  \        TradeOrderRepositoryPostgresTest Testcontainers: PostgreSQL thật trong Docker
            /------------\
           /    Slice     \      OrderControllerWebMvcTest       @WebMvcTest: chỉ tầng web, service là mock
          /                \     TradeOrderRepositoryDataJpaTest @DataJpaTest: chỉ tầng JPA, rollback mỗi test
         /------------------\
        /       Unit         \   FeeCalculatorTest, MarketSessionTest, OrderServiceTest, PriceAlertServiceTest...
       /______________________\  không có Spring context, chạy trong mili giây, nhiều nhất
```

Cách đọc từ dưới lên:

1. **Unit** (`junit/`, `assertj/`, `mockito/`, `clock/`, `async/`): một class, phụ thuộc là mock hoặc object đơn giản như `Clock.fixed`. Không khởi động Spring. Chạy trong mili giây, khi fail chỉ đúng chỗ lỗi. Đây là nơi kiểm tra logic nghiệp vụ: biểu phí, giờ giao dịch, thứ tự gọi rủi ro → lưu → publish.
2. **Slice** (`web/`, `jpa/`): một tầng Spring thật nhưng chỉ tầng đó. `@WebMvcTest` kiểm tra URL mapping, validation, JSON, exception handler mà không cần DB. `@DataJpaTest` kiểm tra mapping entity và query mà không cần web. Mất vài trăm mili giây tới vài giây để dựng context.
3. **Integration** (`integration/`, `testcontainers/`): toàn bộ ứng dụng, chỉ thay những gì nằm ngoài ranh giới hệ thống (hệ thống rủi ro, đồng hồ). Bắt được lỗi "dây nối" mà unit test với mock không bao giờ thấy: thiếu bean, sai transaction, sai cấu hình. Chậm nhất (context ~5–10 giây), nên ít nhất.

Cách nói kiểu senior (Phần 1.2): tỷ lệ phụ thuộc kiến trúc. Logic phức tạp như biểu phí thì unit test là chính. Còn với code mỏng kiểu CRUD (repository), mock repository gần như chỉ test lại cái mock, nên `@DataJpaTest` hoặc Testcontainers mang lại giá trị hơn nhiều.

## Danh sách ví dụ

| File / Class | Tầng | Minh họa gì | Liên kết Phần trong file .md | Lệnh chạy (`-Dtest=...`) |
|---|---|---|---|---|
| `junit/FeeCalculatorTest` | Unit | `@ParameterizedTest` (Csv/Method/Value/Enum/Null source), `@Nested`, `@DisplayName`, `assertThrows`, `assertAll`, test giá trị biên | Phần 2 (2.2, 2.4–2.6) | `FeeCalculatorTest` |
| `junit/JUnitLifecycleTest` | Unit | Mỗi test một instance mới; thứ tự `@BeforeAll`/`@BeforeEach`/`@AfterEach`/`@AfterAll` | Phần 2 (2.3) | `JUnitLifecycleTest` |
| `assertj/AssertJShowcaseTest` | Unit | `extracting` + `tuple`, `isEqualByComparingTo` cho BigDecimal, `usingRecursiveComparison`, soft assertions, Optional, exception | Phần 3 (3.1, 3.2) | `AssertJShowcaseTest` |
| `mockito/OrderServiceTest` | Unit | `@Mock`, stubbing, `thenAnswer`, `ArgumentCaptor`, `verify`/`never`/`verifyNoInteractions`, `InOrder`, BDD `given/then`, `Clock.fixed` | Phần 4 (4.3, 4.4, 4.6–4.8), Phần 1.4 | `OrderServiceTest` |
| `mockito/MockVsSpyTest` | Unit | Mock trả giá trị mặc định, spy gọi method thật, bẫy `when(spy.x())` và cách đúng `doReturn().when(spy)` | Phần 4 (4.2) | `MockVsSpyTest` |
| `mockito/StrictStubsTest` | Unit | `UnnecessaryStubbingException`, `PotentialStubbingProblem`, `lenient()` (qua `MockitoSession`) | Phần 4 (4.5) | `StrictStubsTest` |
| `clock/MarketSessionTest` | Unit | Logic phụ thuộc thời gian: test mọi mốc biên giờ giao dịch, `Clock.offset` | Phần 4.8, Phần 1.3 | `MarketSessionTest` |
| `async/PriceAlertServiceTest` | Unit | Code bất đồng bộ: Awaitility `await().untilAsserted`, `verify(mock, timeout())`, `after().never()` | Phần 3 (3.3), Phần 4.6 | `PriceAlertServiceTest` |
| `web/OrderControllerWebMvcTest` | Slice | `@WebMvcTest` + `@MockitoBean`; 201/400/422/404; `MockMvc` và `MockMvcTester`; slice không có bean JPA | Phần 5.3, Phần 6 (6.1, 6.2) | `OrderControllerWebMvcTest` |
| `jpa/TradeOrderRepositoryDataJpaTest` | Slice | `@DataJpaTest` + `TestEntityManager`, derived query, `@Query`, rollback sau mỗi test, `flush/clear` | Phần 7 (7.1, 7.2) | `TradeOrderRepositoryDataJpaTest` |
| `integration/OrderFlowIntegrationTest` | Integration | `@SpringBootTest` + MockMvc + H2; `@TestBean Clock`, `@MockitoBean RiskClient`, `@MockitoSpyBean` | Phần 5 (5.1, 5.2), Phần 6 (6.2, 6.3), Phần 7.2 | `OrderFlowIntegrationTest` |
| `testcontainers/TradeOrderRepositoryPostgresTest` | Integration (tùy chọn) | PostgreSQL thật qua Testcontainers + `@ServiceConnection`; tự skip khi không có Docker | Phần 8 (8.1, 8.3) | `TradeOrderRepositoryPostgresTest` |

## Thứ tự gợi ý và một thí nghiệm nổi bật cho mỗi ví dụ

1. **`JUnitLifecycleTest`**: thêm `@TestInstance(TestInstance.Lifecycle.PER_CLASS)` và xem test b fail vì field bị chia sẻ.
2. **`FeeCalculatorTest`**: đổi `< 0` thành `<= 0` ở bậc 100 triệu trong `FeeCalculator`, chỉ đúng dòng biên fail.
3. **`AssertJShowcaseTest`**: làm sai cả ba dòng trong `softAssertions` để thấy ba lỗi trong một lần chạy.
4. **`MockVsSpyTest`**: đọc kỹ `spy_whenThenReturn_goiMethodThatNenNemLoi`, đây là câu hỏi phỏng vấn kinh điển.
5. **`OrderServiceTest`**: đổi chỗ `save` và `publish` trong `OrderService`, test `InOrder` bắt được ngay.
6. **`StrictStubsTest`**: thêm một stub thừa vào `OrderServiceTest` và đọc thông báo "Unnecessary stubbings detected".
7. **`MarketSessionTest`**: sửa `MarketSession` dùng `Instant.now()` và hiểu vì sao test trở nên flaky.
8. **`PriceAlertServiceTest`**: thay `await()` bằng `Thread.sleep(100)` rồi chạy vài lần để thấy test fail ngẫu nhiên.
9. **`OrderControllerWebMvcTest`**: xóa `@MockitoBean OrderService` để thấy slice không quét `@Service`.
10. **`TradeOrderRepositoryDataJpaTest`**: bỏ `em.flush(); em.clear();`, câu SELECT biến mất khỏi log vì đọc từ cache cấp 1.
11. **`OrderFlowIntegrationTest`**: xóa `@TestBean Clock` rồi chạy ngoài giờ giao dịch để thấy integration test phụ thuộc giờ máy.
12. **`TradeOrderRepositoryPostgresTest`**: bật Docker Desktop rồi chạy, so thời gian với bản H2.

## Ghi chú kỹ thuật

- **`@MockitoBean` / `@MockitoSpyBean` / `@TestBean`** thuộc Spring Framework 6.2 (`org.springframework.test.context.bean.override...`). `@MockBean`/`@SpyBean` của Boot đã deprecated từ Boot 3.4, nên module này không dùng.
- **Awaitility**: version do Boot 3.5.16 quản lý (4.2.2), nên pom không ghi version. `spring-boot-starter-test` không kèm Awaitility, phải thêm dependency riêng.
- **Testcontainers**: version do Boot quản lý (1.21.4). Test dùng `@Testcontainers(disabledWithoutDocker = true)`; trên máy Docker không chạy, log có một dòng `ERROR ... Could not find a valid Docker environment` rồi test được đánh dấu Skipped. Dòng ERROR đó là bình thường. Test này chưa được chạy thật trong lúc viết (Docker daemon tắt), nên nếu bật Docker mà gặp lỗi, hãy kiểm tra trước tiên phiên bản Docker Engine có tương thích với Testcontainers 1.21.x hay không.
- **`StrictStubsTest`** dùng `MockitoSession` thay vì `MockitoExtension`, vì extension báo lỗi strict stubs lúc test kết thúc nên không viết được test "xanh" để minh họa. Một chi tiết phát hiện khi viết demo: Mockito chỉ báo `PotentialStubbingProblem` khi lời gọi lệch tham số đến từ file nguồn khác với chỗ stub (tức code đang test), nên test gọi qua `OrderService`.
- Module cần thư viện (Spring, Mockito...), nên không chạy được từng file bằng `java X.java`. Hãy chạy qua Maven hoặc IntelliJ.
