# 10.1. Testing – JUnit 5, Mockito, Spring Boot Test, Testcontainers

> Mức độ ưu tiên: ⭐⭐⭐ (rất hay hỏi) — Thời gian ôn đề xuất: 6–8 giờ

## Mục lục

- [Checklist kiến thức cần nắm](#checklist-kiến-thức-cần-nắm)
- [Phần 1: Test pyramid và chiến lược test](#phần-1-test-pyramid-và-chiến-lược-test)
- [Phần 2: JUnit 5](#phần-2-junit-5)
- [Phần 3: AssertJ](#phần-3-assertj)
- [Phần 4: Mockito](#phần-4-mockito)
- [Phần 5: Spring Boot Test – @SpringBootTest và test slices](#phần-5-spring-boot-test--springboottest-và-test-slices)
- [Phần 6: MockMvc, @MockitoBean, context caching](#phần-6-mockmvc-mockitobean-context-caching)
- [Phần 7: @DataJpaTest và @Transactional trong test](#phần-7-datajpatest-và-transactional-trong-test)
- [Phần 8: Testcontainers và @ServiceConnection](#phần-8-testcontainers-và-serviceconnection)
- [Phần 9: WireMock và contract testing](#phần-9-wiremock-và-contract-testing)
- [Phần 10: TDD, coverage (JaCoCo), mutation testing](#phần-10-tdd-coverage-jacoco-mutation-testing)
- [Góc nhìn từ .NET](#góc-nhìn-từ-net)
- [Câu hỏi phỏng vấn thường gặp](#câu-hỏi-phỏng-vấn-thường-gặp)
- [Bẫy thường gặp & câu hỏi follow-up](#bẫy-thường-gặp--câu-hỏi-follow-up)
- [Bài tập thực hành](#bài-tập-thực-hành)
- [Tài liệu tham khảo](#tài-liệu-tham-khảo)

## Checklist kiến thức cần nắm

- [ ] Giải thích được test pyramid, testing trophy; phân biệt unit, integration, E2E; nêu được các đặc tính FIRST của một test tốt.
- [ ] Mô tả được kiến trúc JUnit 5 (Platform, Jupiter, Vintage) và dùng đúng các annotation chính.
- [ ] Giải thích được lifecycle của test: `@BeforeAll`/`@BeforeEach`, vì sao mỗi test có instance mới, và khi nào dùng `@TestInstance(PER_CLASS)`.
- [ ] Viết được `@ParameterizedTest` với `@ValueSource`, `@CsvSource`, `@MethodSource`, `@EnumSource`.
- [ ] Dùng được `@Nested`, `@DisplayName`, `@Tag`, `@Disabled`, và hiểu extension model (`@ExtendWith`) thay thế `@RunWith`/`@Rule` của JUnit 4 thế nào.
- [ ] So sánh được assertion của JUnit với AssertJ fluent, và biết vì sao AssertJ thường được ưa dùng hơn.
- [ ] Phân biệt được mock và spy trong Mockito; dùng đúng `@Mock`, `@InjectMocks`, `@Spy`, `@Captor`.
- [ ] Viết được stubbing với `when/thenReturn`, `doReturn/when`, `thenThrow`, `thenAnswer`; hiểu strict stubs và các lỗi nó báo.
- [ ] Dùng được `verify`, `times`, `never`, `inOrder`, `ArgumentCaptor`, và biết khi nào nên verify, khi nào nên assert kết quả.
- [ ] Biết `mockStatic` và inline mock maker (mặc định từ Mockito 5), và vì sao mock static là mùi thiết kế.
- [ ] Phân biệt được `@SpringBootTest` (các `webEnvironment`) với các test slice `@WebMvcTest`, `@DataJpaTest`, `@JsonTest`, `@RestClientTest`.
- [ ] Viết được test controller bằng MockMvc (và biết `MockMvcTester` từ Spring Framework 6.2).
- [ ] Biết `@MockBean` bị deprecated từ Boot 3.4 và được thay bằng `@MockitoBean`/`@MockitoSpyBean`.
- [ ] Giải thích được context caching của Spring TestContext, và những gì làm vỡ cache khiến test suite chậm.
- [ ] Giải thích được `@Transactional` trong test (rollback mặc định) và các bẫy false positive nó gây ra.
- [ ] Dùng được Testcontainers với `@ServiceConnection` (Boot 3.1+) hoặc `@DynamicPropertySource`.
- [ ] Biết dùng WireMock để giả lập HTTP dependency, và hiểu consumer-driven contract (Spring Cloud Contract, Pact).
- [ ] Giải thích được TDD red-green-refactor, line/branch coverage với JaCoCo, và mutation testing với PIT.

---

## Phần 1: Test pyramid và chiến lược test

### 1.1. Bài toán: viết test kiểu gì, bao nhiêu là đủ?

Một team mới bắt đầu viết test thường rơi vào một trong hai cực:
- **Cực 1**: chỉ viết test end-to-end, mở trình duyệt bấm qua giao diện. Mỗi lần chạy mất 40 phút, hay fail vì lý do vớ vẩn (mạng chậm, nút chưa hiện), và khi fail thì không biết lỗi nằm ở đâu.
- **Cực 2**: mock mọi thứ và viết hàng nghìn unit test. Coverage 95%, nhưng lên production vẫn lỗi vì câu SQL sai cú pháp PostgreSQL, hoặc JSON serialize sai định dạng ngày.

Test pyramid là mô hình giúp phân bổ công sức giữa các loại test sao cho cân bằng.

### 1.2. Test pyramid

```
            /\
           /E2E\          ít, chậm, giòn, đắt — kiểm tra luồng nghiệp vụ quan trọng end-to-end
          /──────\
         /Integra-\       vừa — Spring context, DB thật (Testcontainers), HTTP, message broker
        /  tion    \
       /────────────\
      /    Unit      \    nhiều, nhanh (ms), cô lập — logic thuần, service với mock
     /────────────────\
```

Đọc từ dưới lên:
1. **Unit test** (tầng đáy, nhiều nhất): kiểm tra một class hoặc một method, các phụ thuộc được thay bằng mock. Chạy trong vài mili giây, nên có thể chạy hàng nghìn test sau mỗi lần sửa code. Khi fail, nó chỉ đúng vào chỗ lỗi.
2. **Integration test** (tầng giữa): kiểm tra nhiều thành phần chạy cùng nhau, với hạ tầng thật như database, HTTP, message broker. Chậm hơn (vài giây), nhưng bắt được những lỗi mà unit test với mock không bao giờ thấy: SQL sai, mapping sai, cấu hình sai.
3. **E2E test** (đỉnh, ít nhất): kiểm tra toàn bộ hệ thống đã deploy, như người dùng thật. Chậm (phút), **giòn** (dễ fail vì lý do không liên quan tới code, ví dụ mạng hay thời gian chờ), và đắt để bảo trì. Chỉ dùng cho vài luồng nghiệp vụ quan trọng nhất.

| Loại | Phạm vi | Tốc độ | Công cụ Java |
|---|---|---|---|
| Unit | Một class/method, phụ thuộc được mock | Mili giây | JUnit 5, Mockito, AssertJ |
| Slice / component | Một tầng Spring (web, JPA) | Trăm mili giây tới vài giây | `@WebMvcTest`, `@DataJpaTest` |
| Integration | Nhiều tầng cùng hạ tầng thật | Vài giây | `@SpringBootTest`, Testcontainers, WireMock |
| Contract | Giao kèo API giữa consumer và provider | Nhanh | Spring Cloud Contract, Pact |
| E2E | Toàn hệ thống đã deploy | Vài phút | Selenium/Playwright, REST Assured, Karate |

**Các biến thể của pyramid.** **Testing Trophy** (của Kent C. Dodds) nhấn mạnh integration test nhiều hơn unit test. Với microservices, nhiều team dùng mô hình "**honeycomb**" (tổ ong): phần lớn là integration test ở mức một service.

**Câu trả lời kiểu senior**: tỷ lệ phụ thuộc vào kiến trúc. Một service CRUD mỏng, chủ yếu đọc ghi DB, thì integration test với DB thật mang lại nhiều giá trị hơn unit test mock repository (vì mock repository thì gần như chỉ đang test lại chính cái mock). Ngược lại, domain logic phức tạp (tính giá, quy tắc khuyến mãi) thì unit test là chính.

### 1.3. Đặc tính của một test tốt (FIRST)

- **Fast** (nhanh): test chạy nhanh thì người ta mới chạy thường xuyên.
- **Independent / Isolated** (độc lập): không phụ thuộc thứ tự chạy, không chia sẻ trạng thái với test khác. Test A không được để lại dữ liệu làm test B pass hay fail.
- **Repeatable** (lặp lại được): chạy ở máy nào, lúc nào cũng cho cùng kết quả. Không phụ thuộc giờ hệ thống, mạng, hay dữ liệu ngẫu nhiên không có seed.
- **Self-validating** (tự kiểm chứng): kết quả pass/fail rõ ràng, không cần người đọc log bằng mắt để đánh giá.
- **Timely** (kịp thời): viết cùng lúc với code (hoặc trước code, nếu làm TDD).

**Cấu trúc một test**: **Arrange – Act – Assert** (hoặc Given – When – Then):
1. *Arrange*: chuẩn bị dữ liệu và các mock.
2. *Act*: gọi đúng một hành động cần kiểm tra.
3. *Assert*: kiểm tra kết quả.

Mỗi test chỉ kiểm tra **một hành vi**, và tên test mô tả hành vi đó, ví dụ `shouldRejectOrder_whenStockIsInsufficient`. Khi test fail, chỉ đọc tên là biết hành vi nào bị vỡ.

### 1.4. Test double: các loại "diễn viên đóng thế"

**Test double** là thuật ngữ chung cho mọi object giả đứng thay object thật trong test (giống diễn viên đóng thế trong phim). Có năm loại, phân biệt theo việc chúng làm:

- **Dummy**: chỉ được truyền vào cho đủ tham số, không bao giờ được dùng. Ví dụ một `Logger` mà method đang test không gọi tới.
- **Stub**: trả về kết quả cố định đã được chuẩn bị sẵn. Bạn kiểm tra **trạng thái/kết quả** của object đang test (state verification). Ví dụ stub `PaymentClient.charge()` luôn trả "thành công".
- **Spy**: bọc một object thật và ghi lại các tương tác với nó.
- **Mock**: object được đặt **kỳ vọng về tương tác**, và test kiểm tra xem tương tác đó có xảy ra không (behavior verification). Ví dụ kiểm tra `emailSender.send()` được gọi đúng một lần.
- **Fake**: một cài đặt đơn giản nhưng chạy được thật, ví dụ repository lưu trong `HashMap`, hay database H2 trong bộ nhớ.

| Loại | Ý nghĩa |
|---|---|
| Dummy | Truyền vào cho đủ tham số, không được dùng |
| Stub | Trả kết quả cố định; test kiểm tra trạng thái/kết quả |
| Spy | Bọc object thật và ghi lại tương tác |
| Mock | Có kỳ vọng về tương tác; test kiểm tra hành vi |
| Fake | Cài đặt đơn giản nhưng chạy được (in-memory repository, H2) |

Trong Mockito, một object tạo bằng `mock()` vừa đóng vai stub (khi bạn `when(...).thenReturn(...)`) vừa đóng vai mock (khi bạn `verify(...)`).

**Khi phỏng vấn, trả lời gọn như sau:** *"Test pyramid khuyên có nhiều unit test vì nhanh và chỉ đúng chỗ lỗi, ít integration test hơn, và ít E2E nhất vì chậm và giòn. Nhưng tỷ lệ phụ thuộc kiến trúc: với service CRUD mỏng, tôi ưu tiên integration test với DB thật bằng Testcontainers, vì mock repository gần như chỉ test lại cái mock; với domain logic phức tạp thì unit test là chính. Test tốt phải nhanh, độc lập, lặp lại được, tự kiểm chứng, theo cấu trúc Arrange-Act-Assert và mỗi test một hành vi."*

---

## Phần 2: JUnit 5

### 2.1. Kiến trúc

Khác với JUnit 4 là một khối, **JUnit 5** được chia thành ba phần:

```
JUnit 5 = JUnit Platform + JUnit Jupiter + JUnit Vintage
          (launcher, chạy     (API & engine     (engine chạy test
           trên IDE/Maven/     cho test viết     JUnit 3/4 cũ)
           Gradle)             kiểu mới)
```

- **JUnit Platform**: nền tảng để khởi chạy test. IDE, Maven Surefire, Gradle đều nói chuyện với Platform. Platform không biết cách viết test; nó chỉ tìm và chạy các **test engine**.
- **JUnit Jupiter**: API mới (`@Test`, `@BeforeEach`...) và engine chạy test viết theo API đó. Khi nói "viết test JUnit 5" là nói tới Jupiter.
- **JUnit Vintage**: một engine để chạy test JUnit 3/4 cũ trên Platform mới, giúp dự án chuyển đổi dần.

Những điểm thực tế cần nhớ:
- Package của Jupiter là `org.junit.jupiter.api`, còn JUnit 4 là `org.junit`. Import lẫn `org.junit.Test` (của JUnit 4) với `@BeforeEach` (của Jupiter) là **lỗi kinh điển**: test không chạy, hoặc các annotation của bên kia bị bỏ qua mà không báo lỗi.
- `spring-boot-starter-test` đã kèm sẵn JUnit Jupiter, Spring Test, Mockito, AssertJ, Hamcrest, JSONassert, JsonPath (các bản Boot 3.x gần đây kèm thêm Awaitility). Từ **Boot 2.4**, starter **không còn kèm Vintage engine**, nên test JUnit 4 cũ sẽ không chạy nếu bạn không tự thêm.
- **JUnit 6.0** (phát hành 9/2025, yêu cầu tối thiểu Java 17) là phiên bản kế tiếp, giữ nguyên mô hình Jupiter. API trong tài liệu này áp dụng cho cả JUnit 5.x lẫn 6.x.

### 2.2. Annotation chính

| JUnit 5 | JUnit 4 | Ý nghĩa |
|---|---|---|
| `@Test` | `@Test` | Đánh dấu một method là test |
| `@BeforeEach` / `@AfterEach` | `@Before` / `@After` | Chạy trước/sau **mỗi** test |
| `@BeforeAll` / `@AfterAll` | `@BeforeClass` / `@AfterClass` | Chạy một lần cho cả class; method phải `static` (trừ khi `PER_CLASS`) |
| `@Disabled` | `@Ignore` | Bỏ qua test |
| `@Tag("slow")` | `@Category` | Gắn nhãn để lọc test khi chạy |
| `@DisplayName` | Không có | Đặt tên hiển thị dễ đọc |
| `@Nested` | Không có | Nhóm test lồng nhau bằng inner class |
| `@ParameterizedTest` | `@RunWith(Parameterized.class)` | Test chạy với nhiều bộ tham số |
| `@RepeatedTest(n)` | Không có | Lặp lại test n lần |
| `@ExtendWith` | `@RunWith`, `@Rule` | Gắn extension |
| `@TempDir` | Rule `TemporaryFolder` | Cấp thư mục tạm, tự xóa sau test |
| `@Timeout` | `@Test(timeout=)` | Giới hạn thời gian chạy |
| `assertThrows` | `@Test(expected=)` | Kiểm tra exception |

Một chi tiết nhỏ: class và method test trong Jupiter **không cần `public`**.

### 2.3. Lifecycle: test chạy theo thứ tự nào, trên instance nào?

```java
class LifecycleTest {

    @BeforeAll
    static void initAll() { System.out.println("1 lần trước tất cả test"); }

    @BeforeEach
    void init() { System.out.println("trước mỗi test"); }

    @Test void a() { }
    @Test void b() { }

    @AfterEach
    void tearDown() { System.out.println("sau mỗi test"); }

    @AfterAll
    static void tearDownAll() { System.out.println("1 lần sau tất cả test"); }
}
```

Kết quả in ra khi chạy class này:

```
1 lần trước tất cả test
trước mỗi test
sau mỗi test
trước mỗi test
sau mỗi test
1 lần sau tất cả test
```

Giải thích các quy tắc quan trọng:

1. **Mặc định `@TestInstance(Lifecycle.PER_METHOD)`**: JUnit tạo **một instance mới của class test cho mỗi test method**. Nghĩa là `a()` và `b()` chạy trên hai object khác nhau, nên field không bị chia sẻ giữa các test. Thiết kế này giúp test độc lập với nhau.
2. Vì `@BeforeAll` chạy **trước khi có bất kỳ instance nào**, nó không thể là method của instance, nên **phải `static`**.
3. **`@TestInstance(Lifecycle.PER_CLASS)`**: chỉ một instance cho cả class. Khi đó `@BeforeAll` không cần static (tiện khi viết bằng Kotlin, hoặc khi muốn `@BeforeAll` trong `@Nested`). Đổi lại, phải cẩn thận vì field giờ được chia sẻ giữa các test.
4. **Thứ tự chạy các test method không được đảm bảo** (nó xác định nhưng không hiển nhiên, không phải theo thứ tự trong file). Có thể ép bằng `@TestMethodOrder(OrderAnnotation.class)` kèm `@Order`, nhưng test phụ thuộc thứ tự là một mùi xấu.

> 💡 **Liên hệ .NET**: quy tắc "mỗi test một instance mới" giống hệt xUnit. Trong xUnit, constructor đóng vai `@BeforeEach`, `Dispose()` đóng vai `@AfterEach`, còn `IClassFixture<T>` đóng vai `@BeforeAll`.

### 2.4. Assertions

```java
import static org.junit.jupiter.api.Assertions.*;

@Test
void assertionsDemo() {
    Order order = new Order(1L, OrderStatus.NEW, new BigDecimal("100"));

    assertEquals(OrderStatus.NEW, order.status(), "trạng thái ban đầu phải là NEW"); // expected trước, actual sau
    assertNotNull(order.id());

    // Gom nhiều assertion: báo cáo TẤT CẢ cái fail thay vì dừng ở cái đầu tiên
    assertAll("order",
        () -> assertEquals(1L, order.id()),
        () -> assertEquals(0, new BigDecimal("100").compareTo(order.total())));

    // Kiểm tra exception và lấy exception ra để assert tiếp
    IllegalStateException ex = assertThrows(IllegalStateException.class, () -> order.ship());
    assertTrue(ex.getMessage().contains("chưa thanh toán"));

    assertTimeout(Duration.ofMillis(200), () -> order.calculateTax());
}
```

Những điểm cần chú ý trong đoạn code:
- `assertEquals(expected, actual)`: **giá trị mong đợi đứng trước**. Đảo ngược thì test vẫn chạy, nhưng khi fail, thông báo "expected X but was Y" sẽ gây hiểu nhầm.
- `assertAll` gom nhiều assertion: nếu cả hai fail, bạn thấy cả hai lỗi trong một lần chạy, thay vì sửa xong lỗi đầu mới thấy lỗi sau.
- `assertThrows` trả về exception để bạn kiểm tra tiếp message.

> ⚠️ So sánh `BigDecimal` bằng `assertEquals` sẽ so cả **scale**: `new BigDecimal("100")` khác `new BigDecimal("100.00")`. Dùng `compareTo` như trên, hoặc AssertJ `isEqualByComparingTo`.

### 2.5. `@ParameterizedTest`: một test, nhiều bộ dữ liệu

**Bài toán**: bạn cần kiểm tra hàm tính tổng tiền với 10 bộ (số lượng, đơn giá, kết quả). Viết 10 method test gần như giống hệt nhau thì dài và khó bảo trì. `@ParameterizedTest` cho phép viết một method và cấp nhiều bộ dữ liệu.

```java
class PriceCalculatorTest {

    private final PriceCalculator calc = new PriceCalculator();

    // Mỗi chuỗi trong mảng là một lần chạy test
    @ParameterizedTest
    @ValueSource(strings = { "", "  ", "\t" })
    void blankCouponIsIgnored(String coupon) {
        assertThat(calc.discount(coupon)).isZero();
    }

    // Mỗi dòng CSV là một lần chạy; name quy định tên hiển thị của từng case
    @ParameterizedTest(name = "{index}: qty={0}, unit={1} → total={2}")
    @CsvSource({
        "1,  100, 100",
        "10, 100, 950",   // giảm 5% khi mua từ 10
        "0,  100, 0"
    })
    void totalWithBulkDiscount(int qty, int unitPrice, int expected) {
        assertThat(calc.total(qty, unitPrice)).isEqualTo(expected);
    }

    // Dữ liệu phức tạp (object) lấy từ một factory method
    @ParameterizedTest
    @MethodSource("invalidOrders")
    void rejectInvalid(OrderRequest req, String expectedError) {
        assertThatThrownBy(() -> calc.validate(req)).hasMessageContaining(expectedError);
    }

    static Stream<Arguments> invalidOrders() { // factory method phải static (trừ khi PER_CLASS)
        return Stream.of(
            Arguments.of(new OrderRequest(-1, "A"), "quantity"),
            Arguments.of(new OrderRequest(1, null), "sku"));
    }

    // Chạy với các giá trị enum được chọn
    @ParameterizedTest
    @EnumSource(value = OrderStatus.class, names = { "SHIPPED", "DELIVERED" })
    void cannotCancelAfterShipping(OrderStatus status) {
        assertThat(calc.canCancel(status)).isFalse();
    }

    // Kết hợp: null, chuỗi rỗng, và chuỗi " "
    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = " ")
    void invalidSku(String sku) { assertThat(calc.isValidSku(sku)).isFalse(); }
}
```

Khi chạy `totalWithBulkDiscount`, IDE hiển thị ba dòng riêng biệt: `1: qty=1, unit=100 → total=100`, `2: qty=10, unit=100 → total=950`, `3: qty=0, unit=100 → total=0`. Nếu case thứ hai fail, bạn biết ngay là quy tắc giảm 5% bị sai.

Cần dependency `junit-jupiter-params`; nó đã có sẵn trong artifact gộp `junit-jupiter` và trong `spring-boot-starter-test`.

> 💡 **Liên hệ .NET**: `@ParameterizedTest` + `@CsvSource` tương đương `[Theory]` + `[InlineData]` của xUnit; `@MethodSource` tương đương `[MemberData]`.

### 2.6. `@Nested`: tổ chức test theo ngữ cảnh

```java
@DisplayName("ShoppingCart")
class ShoppingCartTest {

    ShoppingCart cart;

    @BeforeEach
    void setUp() { cart = new ShoppingCart(); }

    @Nested
    @DisplayName("khi giỏ hàng rỗng")
    class WhenEmpty {
        @Test void totalIsZero() { assertThat(cart.total()).isZero(); }
        @Test void checkoutFails() { assertThatThrownBy(cart::checkout).isInstanceOf(IllegalStateException.class); }
    }

    @Nested
    @DisplayName("khi có sản phẩm")
    class WhenHasItems {
        @BeforeEach
        void addItem() { cart.add("SKU-1", 2, 50); } // chạy SAU setUp() của class ngoài

        @Test void totalIsCalculated() { assertThat(cart.total()).isEqualTo(100); }
    }
}
```

Kết quả hiển thị trong IDE là một cây dễ đọc như tài liệu đặc tả:

```
ShoppingCart
├── khi giỏ hàng rỗng
│   ├── totalIsZero
│   └── checkoutFails
└── khi có sản phẩm
    └── totalIsCalculated
```

Quy tắc: `@Nested` phải là **inner class không static** (để truy cập được field `cart` của class ngoài). Khi chạy `totalIsCalculated`, `setUp()` của class ngoài chạy trước, rồi tới `addItem()` của class trong.

### 2.7. Extension model

JUnit 4 có hai cơ chế mở rộng là `@RunWith` (mỗi class chỉ được **một** runner) và `@Rule`. Điều này gây khó khi bạn muốn dùng cả Spring runner lẫn Mockito runner. JUnit 5 thay cả hai bằng **một cơ chế duy nhất**: **Extension**. Extension là class cài đặt các interface callback như `BeforeEachCallback`, `ParameterResolver` (cấp giá trị cho tham số của method test), `TestExecutionExceptionHandler`... Một class test có thể dùng **nhiều** extension cùng lúc.

```java
@ExtendWith(MockitoExtension.class)   // Mockito
@ExtendWith(SpringExtension.class)    // Spring TestContext (đã nằm sẵn trong @SpringBootTest, @WebMvcTest...)
class SomeTest { }
```

Ví dụ tự viết extension đo thời gian chạy của mỗi test:

```java
public class TimingExtension implements BeforeTestExecutionCallback, AfterTestExecutionCallback {
    private static final ExtensionContext.Namespace NS = ExtensionContext.Namespace.create(TimingExtension.class);

    @Override
    public void beforeTestExecution(ExtensionContext ctx) {
        ctx.getStore(NS).put("start", System.nanoTime());   // lưu thời điểm bắt đầu vào store của test
    }

    @Override
    public void afterTestExecution(ExtensionContext ctx) {
        long start = ctx.getStore(NS).remove("start", long.class);
        System.out.printf("%s: %d ms%n", ctx.getDisplayName(), (System.nanoTime() - start) / 1_000_000);
    }
}
```

Gắn `@ExtendWith(TimingExtension.class)` lên một class test, mỗi test sẽ in ra dạng `totalIsZero(): 3 ms`. `ExtensionContext.Store` là nơi extension lưu trạng thái riêng cho từng test, thay vì dùng field (vì extension có thể được dùng chung).

### 2.8. Chạy song song

Tạo file `src/test/resources/junit-platform.properties`:

```properties
junit.jupiter.execution.parallel.enabled=true
junit.jupiter.execution.parallel.mode.default=concurrent
```

Với những test dùng chung tài nguyên, đánh dấu `@Execution(SAME_THREAD)` để chạy tuần tự, hoặc `@ResourceLock("db")` để các test cùng khóa không chạy đồng thời. Test Spring dùng chung context cache vẫn chạy song song được, nhưng phải cẩn thận với trạng thái dùng chung như dữ liệu DB và mock bean.

**Khi phỏng vấn, trả lời gọn như sau:** *"JUnit 5 gồm Platform để chạy, Jupiter là API mới, và Vintage để chạy test JUnit 4 cũ. Mặc định mỗi test method chạy trên một instance mới của class test, nên field không bị chia sẻ, và `@BeforeAll` phải static trừ khi dùng `PER_CLASS`. Tôi dùng `@ParameterizedTest` cho các bộ dữ liệu, `@Nested` để nhóm theo ngữ cảnh, và extension model thay cho `@RunWith`, cho phép dùng nhiều extension cùng lúc như Mockito và Spring. Lỗi kinh điển là import lẫn `org.junit.Test` của JUnit 4 với annotation của Jupiter."*

---

## Phần 3: AssertJ

### 3.1. Vì sao không chỉ dùng assertion của JUnit?

Assertion của JUnit hoạt động được, nhưng có vài điểm khó chịu: dễ đảo nhầm thứ tự expected/actual, không có gợi ý gì khi gõ, và kiểm tra collection hay object phức tạp thì phải viết nhiều dòng. **AssertJ** là thư viện assertion kiểu **fluent** (viết nối chuỗi): bắt đầu bằng `assertThat(giá trị thực tế)`, rồi IDE gợi ý những phép kiểm tra phù hợp với kiểu dữ liệu đó. Code đọc như câu văn, và thông báo lỗi rất rõ.

### 3.2. Các phép kiểm tra hay dùng

```java
import static org.assertj.core.api.Assertions.*;

@Test
void assertjDemo() {
    List<User> users = List.of(new User("an", 30), new User("binh", 25));

    assertThat(users)
        .hasSize(2)
        .extracting(User::name)                 // trích một field của mỗi phần tử
        .containsExactly("an", "binh");         // đúng thứ tự; containsExactlyInAnyOrder nếu không quan tâm thứ tự

    assertThat(users)
        .filteredOn(u -> u.age() > 26)          // lọc
        .singleElement()                        // khẳng định còn đúng một phần tử
        .satisfies(u -> assertThat(u.name()).isEqualTo("an"));

    assertThat(new BigDecimal("100.00")).isEqualByComparingTo("100");  // so sánh bỏ qua scale

    assertThat("Hello World").startsWith("Hello").containsIgnoringCase("world");

    assertThat(Optional.of("x")).contains("x");

    // So sánh đệ quy từng field, bỏ qua các field sinh tự động
    assertThat(actualOrder).usingRecursiveComparison()
        .ignoringFields("id", "createdAt")
        .isEqualTo(expectedOrder);

    assertThatThrownBy(() -> { throw new IllegalArgumentException("sai sku"); })
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessage("sai sku");

    assertThatNoException().isThrownBy(() -> Integer.parseInt("42"));

    // Soft assertions: thu thập tất cả lỗi rồi báo một lần
    SoftAssertions.assertSoftly(soft -> {
        soft.assertThat(1 + 1).isEqualTo(2);
        soft.assertThat("abc").hasSize(3);
    });
}
```

Một vài điểm đáng chú ý:
- `extracting(User::name).containsExactly(...)`: thay cho vòng lặp lấy tên rồi so sánh từng phần tử. Nếu sai, thông báo lỗi in ra cả danh sách thực tế lẫn mong đợi.
- `usingRecursiveComparison()`: so sánh hai object theo từng field, kể cả field lồng nhau, mà **không cần `equals()`**. Rất hợp khi so entity vừa lưu với object mong đợi, bỏ qua `id` và `createdAt` do DB sinh.
- `SoftAssertions`: giống `assertAll` của JUnit, chạy hết mọi assertion rồi mới báo tất cả lỗi.

> ⚠️ **Bẫy**: viết `assertThat(x);` mà không gọi thêm phép kiểm tra nào, test **luôn pass** vì thực ra chẳng kiểm tra gì. Bật static analysis (SpotBugs, Error Prone, Sonar) để phát hiện lỗi này.

> 💡 **Liên hệ .NET**: AssertJ tương đương FluentAssertions (`result.Should().Be(...)`) hoặc Shouldly. Lưu ý FluentAssertions từ bản 8 chuyển sang license thương mại.

### 3.3. Test code bất đồng bộ: Awaitility thay cho `Thread.sleep`

**Bài toán**: bạn gửi một message Kafka, và listener sẽ cập nhật đơn hàng thành `PAID` "một lúc sau". Viết `Thread.sleep(3000)` rồi kiểm tra thì: máy nhanh thì phí 3 giây, máy CI chậm thì 3 giây chưa đủ và test fail ngẫu nhiên (flaky).

**Awaitility** giải quyết bằng cách kiểm tra lặp lại cho tới khi điều kiện đúng, hoặc hết thời gian tối đa:

```java
await().atMost(Duration.ofSeconds(5))
       .untilAsserted(() -> assertThat(repo.findById(id)).get().extracting(Order::status).isEqualTo(PAID));
```

Kết quả: nếu listener xử lý xong sau 200 ms, test kết thúc sau khoảng 200 ms. Nếu sau 5 giây vẫn chưa đúng, test fail với thông báo rõ ràng.

**Khi phỏng vấn, trả lời gọn như sau:** *"Tôi dùng AssertJ vì cú pháp fluent đọc như câu văn, IDE gợi ý theo kiểu dữ liệu, và thông báo lỗi rõ. Những thứ hay dùng là `extracting` cho collection, `usingRecursiveComparison` để so object theo field mà không cần `equals`, `isEqualByComparingTo` cho BigDecimal, và soft assertions để thấy mọi lỗi một lần. Với code bất đồng bộ tôi dùng Awaitility chứ không dùng `Thread.sleep`, vì sleep vừa chậm vừa gây flaky."*

---

## Phần 4: Mockito

### 4.1. Bài toán: test một class có nhiều phụ thuộc

Xét `OrderService.placeOrder()`: nó gọi `PaymentClient` (gọi API thanh toán thật, tốn tiền), `OrderRepository` (cần DB), và `ApplicationEventPublisher`. Để unit test logic của `placeOrder` một cách nhanh và cô lập, bạn cần thay các phụ thuộc đó bằng object giả mà bạn điều khiển được: "khi gọi `charge` thì trả về thành công", rồi kiểm tra "đã gọi `save` với đơn có trạng thái `PAID`". **Mockito** là thư viện tạo những object giả như vậy.

### 4.2. Mock vs Spy

- **Mock** (`mock(Foo.class)` hoặc `@Mock`): một object hoàn toàn giả. Mọi method chưa được stub trả về **giá trị mặc định**: `null`, `0`, `false`, collection rỗng, `Optional.empty()`. Dùng để thay thế một dependency.
- **Spy** (`spy(realObject)` hoặc `@Spy`): bọc một **object thật**. Mọi method chưa được stub sẽ **gọi method thật**. Dùng khi cần phần lớn logic thật và chỉ muốn thay một vài method.

Điểm bẫy khi stub spy: phải viết `doReturn(...).when(spy).method()`, **không** viết `when(spy.method()).thenReturn(...)`. Lý do: trong `when(spy.method())`, Java phải **gọi `spy.method()` trước** để lấy giá trị truyền vào `when`, và vì đây là spy nên method thật được chạy, có thể gây side effect hoặc exception. Cú pháp `doReturn().when(spy)` không gọi method thật.

| | `mock(Foo.class)` / `@Mock` | `spy(realObject)` / `@Spy` |
|---|---|---|
| Hành vi mặc định | Mọi method trả giá trị mặc định (`null`, `0`, `false`, collection rỗng, `Optional.empty()`) | Gọi **method thật** |
| Dùng khi | Thay thế dependency | Cần phần lớn logic thật, chỉ stub vài method (thường là dấu hiệu thiết kế cần xem lại) |
| Cách stub | `when(mock.x()).thenReturn(...)` | **`doReturn(...).when(spy).x()`**, vì `when(spy.x())` gọi method thật trước |

> 💡 Cần spy thường là dấu hiệu class đang làm quá nhiều việc: bạn muốn giữ một nửa và thay một nửa. Tách class ra thường là giải pháp tốt hơn.

### 4.3. Unit test service với `MockitoExtension`

```java
@ExtendWith(MockitoExtension.class)
class OrderServiceTest {

    @Mock OrderRepository orderRepository;
    @Mock PaymentClient paymentClient;
    @Mock ApplicationEventPublisher events;

    @InjectMocks OrderService orderService; // Mockito tạo instance, inject mock qua constructor (ưu tiên) / setter / field

    @Captor ArgumentCaptor<Order> orderCaptor;

    @Test
    void placeOrder_chargesPaymentAndSavesPaidOrder() {
        // Arrange
        var req = new PlaceOrderRequest("u1", List.of(new Item("SKU-1", 2, new BigDecimal("50"))));
        when(paymentClient.charge(eq("u1"), any(BigDecimal.class)))
            .thenReturn(new PaymentResult("tx-1", true));
        when(orderRepository.save(any(Order.class)))
            .thenAnswer(inv -> inv.getArgument(0)); // trả lại chính đối tượng được save

        // Act
        Order result = orderService.placeOrder(req);

        // Assert
        assertThat(result.getStatus()).isEqualTo(OrderStatus.PAID);

        verify(paymentClient).charge("u1", new BigDecimal("100"));   // mặc định times(1)
        verify(orderRepository).save(orderCaptor.capture());
        Order saved = orderCaptor.getValue();
        assertThat(saved.getPaymentTxId()).isEqualTo("tx-1");

        verify(events).publishEvent(any(OrderPlacedEvent.class));
        verifyNoMoreInteractions(paymentClient);                      // dùng tiết chế
    }

    @Test
    void placeOrder_paymentFails_throwsAndDoesNotSave() {
        when(paymentClient.charge(anyString(), any())).thenThrow(new PaymentException("declined"));

        assertThatThrownBy(() -> orderService.placeOrder(sampleRequest()))
            .isInstanceOf(PaymentException.class);

        verify(orderRepository, never()).save(any());   // thanh toán lỗi thì không được lưu đơn
    }

    private PlaceOrderRequest sampleRequest() {
        return new PlaceOrderRequest("u1", List.of(new Item("SKU-1", 1, BigDecimal.TEN)));
    }
}
```

Giải thích từng thành phần:
1. **`@ExtendWith(MockitoExtension.class)`**: kích hoạt Mockito, tạo các field `@Mock`, `@Captor` trước mỗi test, và bật strict stubs (mục 4.5).
2. **`@InjectMocks`**: Mockito tạo instance `OrderService` và inject các mock vào, theo thứ tự ưu tiên: constructor có nhiều tham số nhất, rồi setter, rồi field.
3. **`thenAnswer(inv -> inv.getArgument(0))`**: thay vì trả một giá trị cố định, chạy một hàm tính kết quả từ tham số. Ở đây trả lại đúng object được truyền vào `save`, mô phỏng repository thật.
4. **`ArgumentCaptor`**: `Order` được tạo **bên trong** `placeOrder`, test không có tham chiếu tới nó. Captor "bắt" lại object được truyền vào `save` để kiểm tra chi tiết (`paymentTxId` phải là `tx-1`).
5. **`verify(orderRepository, never()).save(any())`**: kiểm tra một điều **không** được xảy ra.

> ⚠️ Nếu `@InjectMocks` không inject được (ví dụ không có constructor phù hợp), Mockito **không báo lỗi rõ ràng**, field phụ thuộc sẽ là `null` và test ném `NullPointerException` khó hiểu. Dùng constructor injection trong code chính giúp bạn có thể tự viết `new OrderService(repoMock, paymentMock, eventsMock)` mà không cần `@InjectMocks`.

### 4.4. Stubbing chi tiết

```java
when(repo.findById(1L)).thenReturn(Optional.of(user));
when(repo.findById(2L)).thenReturn(Optional.empty());

when(clock.instant()).thenReturn(t1, t2, t3);          // gọi lần lượt trả t1, t2, t3 (sau đó lặp lại t3)

when(service.call()).thenThrow(new TimeoutException()) // lần 1 ném lỗi
                    .thenReturn("ok");                  // lần 2 thành công → dùng để test retry

doThrow(new IllegalStateException()).when(mailer).send(any()); // method void phải dùng cú pháp do...
doNothing().when(mailer).send(any());
doAnswer(inv -> { Runnable r = inv.getArgument(0); r.run(); return null; }).when(executor).execute(any());
```

Vài giải thích:
- Stub theo tham số: `findById(1L)` và `findById(2L)` có thể trả khác nhau.
- Stub liên tiếp: `thenThrow(...).thenReturn("ok")` rất hợp để test logic retry: lần đầu lỗi, lần sau thành công.
- **Method `void`** không thể đặt trong `when(...)` (vì không có giá trị trả về để truyền vào), nên phải dùng họ `doThrow`/`doNothing`/`doAnswer`.
- `doAnswer` với executor: khiến mock executor chạy ngay `Runnable` trên thread hiện tại, biến code bất đồng bộ thành đồng bộ trong unit test.

**Argument matcher** (bộ so khớp tham số): `any()`, `any(Foo.class)`, `anyString()`, `eq(x)`, `argThat(u -> u.age() > 18)`, `isNull()`.

> ⚠️ Quy tắc: nếu một tham số dùng matcher thì **tất cả** tham số phải dùng matcher. Viết `eq("u1"), any()`, không viết `"u1", any()`. Vi phạm sẽ ném `InvalidUseOfMatchersException`. Lý do: Mockito ghi nhận matcher theo một ngăn xếp nội bộ và cần biết matcher ứng với tham số nào; trộn giá trị thô làm nó không ghép được.

### 4.5. Strict stubs

`MockitoExtension` mặc định chạy ở chế độ **strict stubs** (stub nghiêm ngặt):
- Có stub mà test **không dùng tới** thì ném `UnnecessaryStubbingException`. Điều này giúp dọn dẹp các stub thừa, thường xuất hiện do copy-paste test.
- Có stub với tham số **khác** tham số của lời gọi thực tế thì báo `PotentialStubbingProblem`. Ví dụ bạn stub `findById(1L)` nhưng code gọi `findById(2L)`: thay vì lặng lẽ trả `Optional.empty()` và để test fail ở chỗ khó hiểu, Mockito báo ngay chỗ lệch.
- Khi thật sự cần (ví dụ stub dùng chung đặt trong `@BeforeEach` mà không phải test nào cũng dùng): `lenient().when(...)` hoặc `@MockitoSettings(strictness = Strictness.LENIENT)`. Dùng tiết chế.

### 4.6. verify: kiểm tra tương tác

```java
verify(mock).method();                     // đúng 1 lần
verify(mock, times(3)).method();
verify(mock, never()).method();
verify(mock, atLeastOnce()).method();
verify(mock, atMost(2)).method();
verify(mock, timeout(1000)).method();      // chờ tối đa 1s, dùng cho code async

InOrder inOrder = inOrder(paymentClient, orderRepository);
inOrder.verify(paymentClient).charge(any(), any());   // kiểm tra charge xảy ra TRƯỚC save
inOrder.verify(orderRepository).save(any());
```

**Nguyên tắc quan trọng**: **ưu tiên kiểm tra trạng thái và kết quả** hơn kiểm tra tương tác. Nếu bạn verify quá nhiều (`verifyNoMoreInteractions` ở khắp nơi), test sẽ bị gắn chặt vào cách cài đặt bên trong: đổi cách gọi repository một chút mà kết quả vẫn đúng, test vẫn vỡ. Verify chỉ có ý nghĩa khi **chính tương tác là hành vi cần kiểm tra**: gửi email, gọi thanh toán, publish event.

### 4.7. BDD style

Mockito có bộ API đặt tên theo phong cách Given–When–Then, đọc tự nhiên hơn khi test viết theo cấu trúc đó:

```java
import static org.mockito.BDDMockito.*;

given(repo.findById(1L)).willReturn(Optional.of(user));
// when
service.deactivate(1L);
// then
then(repo).should().save(argThat(u -> !u.isActive()));
```

`given` tương đương `when`, `then(...).should()` tương đương `verify(...)`.

### 4.8. Mock static, final, constructor

Mockito 5 dùng **inline mock maker làm mặc định** (trước đây phải thêm `mockito-inline`). Inline mock maker sửa bytecode của class lúc runtime, nên mock được cả class/method `final` và method `static`.

```java
@Test
void mockStaticDemo() {
    try (MockedStatic<UUID> mocked = mockStatic(UUID.class)) {   // phạm vi trong try, PHẢI đóng
        UUID fixed = new UUID(0L, 1L);
        mocked.when(UUID::randomUUID).thenReturn(fixed);

        assertThat(idGenerator.next()).isEqualTo(fixed.toString());
    } // ra khỏi khối, UUID.randomUUID() hoạt động bình thường trở lại
}

try (MockedConstruction<HttpClientWrapper> mc = mockConstruction(HttpClientWrapper.class,
        (mock, ctx) -> when(mock.get(any())).thenReturn("ok"))) {
    // mọi `new HttpClientWrapper()` trong khối này trả về mock
}
```

Những điều cần biết:
- Mock static phải nằm trong **try-with-resources**. Nếu quên đóng, mock tiếp tục có hiệu lực và làm hỏng các test khác.
- Mock static chỉ có hiệu lực trên **thread hiện tại**.
- **Mock static là mùi thiết kế**. Tốt hơn là inject phụ thuộc: inject `java.time.Clock` thay vì mock `LocalDateTime.now()`, inject `Supplier<UUID>` thay vì mock `UUID.randomUUID()`.
- Từ Java 21, JVM cảnh báo khi một agent được nạp động lúc runtime (JEP 451). Mockito khuyến nghị cấu hình nó như một `-javaagent` trong Surefire/Gradle để tránh cảnh báo, và để chuẩn bị cho các JDK tương lai sẽ chặn việc nạp động theo mặc định.

Ví dụ thiết kế dễ test bằng cách inject `Clock`:

```java
// Thiết kế dễ test: inject Clock
@Service
class SubscriptionService {
    private final Clock clock;
    SubscriptionService(Clock clock) { this.clock = clock; }
    boolean isExpired(Subscription s) { return s.expiresAt().isBefore(Instant.now(clock)); }
}

// Test: cố định thời gian, không cần mock static
var fixed = Clock.fixed(Instant.parse("2025-01-01T00:00:00Z"), ZoneOffset.UTC);
var svc = new SubscriptionService(fixed);
```

Trong production, bạn khai báo một bean `Clock.systemUTC()`; trong test, truyền `Clock.fixed(...)`. Test luôn cho cùng kết quả bất kể chạy lúc nào.

> 💡 **Liên hệ .NET**: Moq không mock được static. Trong .NET 8+, cách tương đương với `Clock` là `TimeProvider`.

### 4.9. Những gì không nên mock

1. **Value object, DTO, record, collection**: tạo object thật. Mock một `List` hay một `Money` chỉ làm test khó đọc.
2. **Kiểu bạn không sở hữu**, nhất là thư viện bên thứ ba phức tạp như `RestTemplate`, `JdbcTemplate`, `EntityManager`. Khi mock chúng, bạn đang đoán cách thư viện hoạt động, và đoán sai thì test xanh mà production đỏ. Cách đúng: bọc chúng trong một adapter của bạn rồi mock adapter, hoặc viết integration test (WireMock, Testcontainers). Nguyên tắc này gọi là **"Don't mock what you don't own"**.
3. **Mock trả về mock trả về mock** (Mockito gọi là deep stubs): là dấu hiệu code vi phạm **Law of Demeter** (một object chỉ nên nói chuyện với "hàng xóm" trực tiếp, không đi `a.getB().getC().doX()`).

**Khi phỏng vấn, trả lời gọn như sau:** *"Mock là object giả, method chưa stub trả giá trị mặc định; spy bọc object thật và gọi method thật, nên phải stub bằng `doReturn().when(spy)`. Tôi dùng `MockitoExtension` với `@Mock`, `@InjectMocks`, và `ArgumentCaptor` khi cần kiểm tra object được tạo bên trong method. Strict stubs báo lỗi khi có stub thừa hoặc lệch tham số. Tôi ưu tiên assert kết quả, chỉ verify khi tương tác chính là hành vi như gửi email hay gọi thanh toán, và không mock những kiểu mình không sở hữu như `EntityManager`; thay vì mock static, tôi inject `Clock` hay `Supplier<UUID>`."*

---

## Phần 5: Spring Boot Test – @SpringBootTest và test slices

### 5.1. Bài toán: unit test không bắt được lỗi "dây nối"

Unit test với Mockito kiểm tra logic của từng class rất tốt. Nhưng nó không bắt được những lỗi nằm ở "dây nối" giữa các thành phần: URL của controller bị map sai, `@Valid` không được kích hoạt, JSON trả về sai định dạng ngày, cấu hình security chặn nhầm endpoint, câu query JPQL sai. Để bắt những lỗi này, test phải chạy cùng Spring. Spring Boot cung cấp hai mức: nạp **toàn bộ** ứng dụng (`@SpringBootTest`), hoặc chỉ nạp **một lát** (test slice).

### 5.2. `@SpringBootTest`: nạp toàn bộ ứng dụng

`@SpringBootTest` khởi động **toàn bộ ApplicationContext**, gần như giống hệt khi chạy ứng dụng thật. Nó tìm class `@SpringBootConfiguration` (thường là class `@SpringBootApplication`) bằng cách đi ngược lên các package cha từ package của class test.

Thuộc tính `webEnvironment` quyết định có khởi động server web hay không:
- **`MOCK`** (mặc định): tạo context web với servlet giả, **không mở port**. Dùng kèm `@AutoConfigureMockMvc` để gửi request qua MockMvc.
- **`RANDOM_PORT`**: khởi động **server thật** (Tomcat) trên một port ngẫu nhiên. Gọi bằng `TestRestTemplate` hoặc `WebTestClient`; lấy port bằng `@LocalServerPort`.
- **`DEFINED_PORT`**: server thật trên port cấu hình (`server.port`).
- **`NONE`**: context không có web, dùng cho ứng dụng batch hoặc test tầng service.

| `webEnvironment` | Ý nghĩa |
|---|---|
| `MOCK` (mặc định) | Context web với servlet mock, không mở port; dùng kèm `@AutoConfigureMockMvc` |
| `RANDOM_PORT` | Khởi động server thật trên port ngẫu nhiên; dùng `TestRestTemplate`/`WebTestClient`; lấy port bằng `@LocalServerPort` |
| `DEFINED_PORT` | Server thật trên port cấu hình (`server.port`) |
| `NONE` | Context không có tầng web |

```java
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class OrderApiIT {

    @Autowired TestRestTemplate rest;   // tự trỏ vào đúng port ngẫu nhiên

    @Test
    void createOrder_returns201() {
        var res = rest.postForEntity("/api/orders", new CreateOrderRequest("SKU-1", 2), OrderResponse.class);
        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(res.getBody()).isNotNull();
    }
}
```

Test này gửi một HTTP request thật qua mạng loopback tới Tomcat, đi qua mọi filter, controller, service, repository. Nó kiểm tra được gần như mọi thứ, nhưng chậm hơn nhiều so với slice.

Tùy chỉnh cấu hình cho test: `@SpringBootTest(properties = "feature.x.enabled=true")`, `@ActiveProfiles("test")`, `@TestPropertySource`.

### 5.3. Test slices: chỉ nạp một tầng

**Ý tưởng**: nếu chỉ muốn test controller, không cần khởi động DB, Kafka, scheduler. **Test slice** chỉ nạp một phần auto-configuration và các bean liên quan tới một tầng. Kết quả là test nhanh hơn và cô lập hơn: lỗi ở tầng repository không làm test controller fail.

- **`@WebMvcTest(OrderController.class)`**: nạp controller được chỉ định, `@ControllerAdvice`, `Filter`, `WebMvcConfigurer`, `Converter`, Jackson, filter chain của Spring Security, và MockMvc. **Không** nạp `@Service`, `@Repository`, `@Component` thông thường.
- **`@WebFluxTest`**: tương tự cho WebFlux, đi kèm `WebTestClient`.
- **`@DataJpaTest`**: nạp entity, repository Spring Data, `EntityManager`, `TestEntityManager`, DataSource (mặc định **thay bằng embedded DB**), Flyway/Liquibase. Mỗi test được bọc trong `@Transactional` và rollback sau khi chạy (Phần 7).
- **`@DataJdbcTest`, `@JdbcTest`**: cho Spring Data JDBC và `JdbcTemplate`.
- **`@DataMongoTest`, `@DataRedisTest`**: cho Mongo và Redis.
- **`@JsonTest`**: nạp `ObjectMapper` của Jackson, `@JsonComponent`, `JacksonTester`. Dùng để kiểm tra định dạng JSON.
- **`@RestClientTest`**: nạp `RestTemplateBuilder`/`RestClient.Builder` và `MockRestServiceServer` để test HTTP client.

| Annotation | Nạp gì | Không nạp |
|---|---|---|
| `@WebMvcTest(Controller.class)` | Controller, `@ControllerAdvice`, `Filter`, `WebMvcConfigurer`, `Converter`, Jackson, Spring Security (filter chain), MockMvc | `@Service`, `@Repository`, `@Component` thường |
| `@WebFluxTest` | Tương tự cho WebFlux, kèm `WebTestClient` | Như trên |
| `@DataJpaTest` | Entity, repository Spring Data, `EntityManager`, `TestEntityManager`, DataSource (mặc định thay bằng embedded DB), Flyway/Liquibase; mỗi test `@Transactional` + rollback | Web, service |
| `@DataJdbcTest`, `@JdbcTest` | Spring Data JDBC / `JdbcTemplate` | Web, service |
| `@DataMongoTest`, `@DataRedisTest` | Mongo / Redis | Web, service |
| `@JsonTest` | `ObjectMapper` của Jackson, `@JsonComponent`, `JacksonTester` | Mọi thứ khác |
| `@RestClientTest` | `RestTemplateBuilder`/`RestClient.Builder`, `MockRestServiceServer` | Mọi thứ khác |

Nếu controller cần một bean nằm ngoài slice (ví dụ `OrderService`), bạn cung cấp nó dưới dạng mock bằng `@MockitoBean` (Phần 6.2).

> ⚠️ **Bẫy với slice**: nếu bạn đặt `@EnableJpaRepositories`, `@EnableScheduling`, `@ComponentScan` tùy biến... ngay trên class `@SpringBootApplication`, thì mọi slice cũng nạp chúng, vì class chính luôn được dùng làm cấu hình gốc. Kết quả: `@WebMvcTest` đòi repository hoặc DataSource và không khởi động được. Cách sửa: chuyển các `@EnableXxx` sang một class `@Configuration` riêng.

> 💡 **Liên hệ .NET**: .NET không có khái niệm slice. `WebApplicationFactory<TProgram>` nạp cả pipeline trong bộ nhớ, rồi bạn thay service bằng `ConfigureTestServices`. Gần nhất với `@SpringBootTest`.

### 5.4. `@JsonTest`: kiểm tra định dạng JSON

**Bài toán**: frontend mong đợi `createdAt` dạng chuỗi ISO `"2025-01-01T00:00:00Z"`, nhưng một thay đổi cấu hình Jackson khiến nó thành số `1735689600.000000000`. Unit test không bắt được, vì nó không chạy qua Jackson với cấu hình thật của ứng dụng.

```java
@JsonTest
class OrderResponseJsonTest {

    @Autowired JacksonTester<OrderResponse> json;

    @Test
    void serialize() throws Exception {
        var dto = new OrderResponse(1L, "PAID", new BigDecimal("99.50"), Instant.parse("2025-01-01T00:00:00Z"));
        assertThat(json.write(dto))
            .extractingJsonPathStringValue("$.status").isEqualTo("PAID");
        assertThat(json.write(dto))
            .hasJsonPathStringValue("$.createdAt"); // kiểm tra Instant được serialize dạng chuỗi ISO, không phải số
    }

    @Test
    void deserialize() throws Exception {
        String content = """
            {"id":1,"status":"PAID","total":99.50,"createdAt":"2025-01-01T00:00:00Z"}
            """;
        assertThat(json.parseObject(content).status()).isEqualTo("PAID");
    }
}
```

`@JsonTest` dùng chính `ObjectMapper` mà Spring Boot cấu hình cho ứng dụng (kèm các module và property `spring.jackson.*`), nên phản ánh đúng JSON mà API thật trả về.

**Khi phỏng vấn, trả lời gọn như sau:** *"`@SpringBootTest` nạp toàn bộ context, có thể khởi động server thật với `RANDOM_PORT`; nó kiểm tra được nhiều nhất nhưng chậm. Test slice như `@WebMvcTest`, `@DataJpaTest`, `@JsonTest` chỉ nạp một tầng nên nhanh và cô lập; bean ngoài slice thì cung cấp bằng `@MockitoBean`. Tôi dùng `@WebMvcTest` cho mapping, validation, serialization, security của controller, `@DataJpaTest` cho query và mapping. Một bẫy hay gặp là đặt `@EnableJpaRepositories` trên class main làm slice web không khởi động được."*

---

## Phần 6: MockMvc, @MockitoBean, context caching

### 6.1. `@WebMvcTest` + MockMvc

**MockMvc** cho phép gửi request vào ứng dụng Spring MVC **mà không cần server thật**. Request được đưa thẳng vào `DispatcherServlet`, đi qua filter, controller, validation, exception handler, message converter, rồi trả về response để bạn kiểm tra.

```java
@WebMvcTest(OrderController.class)
@Import(SecurityConfig.class) // nạp cấu hình security của bạn thay vì cấu hình mặc định
class OrderControllerTest {

    @Autowired MockMvc mockMvc;

    @MockitoBean OrderService orderService; // Spring Framework 6.2+ / Boot 3.4+

    @Test
    @WithMockUser(roles = "USER") // spring-security-test: giả lập user đã đăng nhập
    void getOrder_returns200() throws Exception {
        when(orderService.findById(1L))
            .thenReturn(new OrderResponse(1L, "PAID", new BigDecimal("100"), Instant.EPOCH));

        mockMvc.perform(get("/api/orders/{id}", 1L).accept(MediaType.APPLICATION_JSON))
               .andExpect(status().isOk())
               .andExpect(jsonPath("$.id").value(1))
               .andExpect(jsonPath("$.status").value("PAID"));
    }

    @Test
    @WithMockUser
    void createOrder_invalidBody_returns400() throws Exception {
        mockMvc.perform(post("/api/orders")
                    .with(csrf())                                  // cần nếu CSRF đang bật
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""
                        {"sku": "", "quantity": 0}
                        """))
               .andExpect(status().isBadRequest())
               .andExpect(jsonPath("$.errors").isArray());

        verifyNoInteractions(orderService); // validation chặn trước khi tới service
    }

    @Test
    void getOrder_withoutAuth_returns401() throws Exception {
        mockMvc.perform(get("/api/orders/1")).andExpect(status().isUnauthorized());
    }

    @Test
    void getOrder_withJwt() throws Exception {
        mockMvc.perform(get("/api/orders/1")
                    .with(jwt().authorities(new SimpleGrantedAuthority("SCOPE_orders.read")))) // giả lập JWT, không cần auth server
               .andExpect(status().isOk());
    }
}
```

Đi qua từng test:
1. **`getOrder_returns200`**: stub service trả về một đơn, gửi `GET /api/orders/1`, kiểm tra status 200 và nội dung JSON. Test này xác nhận URL mapping, serialization và security cho user có role `USER`.
2. **`createOrder_invalidBody_returns400`**: gửi body không hợp lệ, kiểm tra 400 và có mảng `errors` (do `@ControllerAdvice` của bạn tạo ra). `verifyNoInteractions(orderService)` khẳng định validation đã chặn request **trước khi** tới service.
3. **`getOrder_withoutAuth_returns401`**: không có user, kiểm tra security trả 401. Test trường hợp âm cũng quan trọng như trường hợp dương.
4. **`getOrder_withJwt`**: giả lập một JWT có scope `orders.read`, không cần Authorization Server thật.

Những điểm cần nhớ về MockMvc:
- MockMvc **không** khởi động server thật: request được xử lý qua `DispatcherServlet` **trên cùng thread** với test. Vì vậy nó nhanh, và nếu test có `@Transactional` thì transaction đó bao trùm cả việc xử lý request (khác với `RANDOM_PORT`, xem Phần 7).
- MockMvc kiểm tra được: URL mapping, validation (`@Valid`), serialization, exception handler, security.
- **MockMvc có đi qua filter của Spring Security**: `@WebMvcTest` và `@AutoConfigureMockMvc` thêm security filter chain vào MockMvc (trừ khi đặt `addFilters = false`).

Spring Framework 6.2 thêm **`MockMvcTester`**, một API dựa trên AssertJ:

```java
@Autowired MockMvcTester mvc;

@Test
void withTester() {
    assertThat(mvc.get().uri("/api/orders/1"))
        .hasStatusOk()
        .bodyJson().extractingPath("$.status").isEqualTo("PAID");
}
```

Ưu điểm: không cần `throws Exception`, cú pháp đồng nhất với AssertJ ở các test khác.

### 6.2. `@MockBean` → `@MockitoBean`

**Bài toán**: trong `@WebMvcTest`, controller cần `OrderService`, nhưng slice không nạp service. Bạn cần đặt **một mock vào trong ApplicationContext** để Spring inject vào controller. `@Mock` của Mockito thuần không làm được việc này, vì nó không biết gì về Spring.

- **`@Mock`** (Mockito thuần): tạo mock trong unit test, không liên quan tới Spring context.
- **`@MockitoBean`**: tạo mock và **thay thế bean** cùng kiểu trong ApplicationContext (hoặc thêm mới nếu chưa có). Mock được reset sau mỗi test (mặc định `MockReset.AFTER`).

**Thay đổi phiên bản cần biết**: từ **Spring Boot 3.4**, `@MockBean` và `@SpyBean` (của Spring Boot) bị **deprecated**, và bị loại bỏ ở Boot 4. Chúng được thay bằng **`@MockitoBean`** và **`@MockitoSpyBean`** của **Spring Framework 6.2**, thuộc cơ chế "Bean Override" chung của spring-test (cơ chế này còn có `@TestBean` để thay bean bằng một object do bạn tự tạo).

| | `@MockBean` / `@SpyBean` | `@MockitoBean` / `@MockitoSpyBean` |
|---|---|---|
| Thuộc | Spring Boot (`org.springframework.boot.test.mock.mockito`) | Spring Framework 6.2 (`org.springframework.test.context.bean.override.mockito`) |
| Trạng thái | **Deprecated từ Boot 3.4**, bị loại bỏ ở Boot 4 | Thay thế chính thức |
| Đặt ở đâu | Field, class test, **class `@Configuration`** | Field trong class test (từ 6.2.x hỗ trợ cả ở mức type trên class test); **không** hỗ trợ trong `@Configuration` |

> 💡 **Liên hệ .NET**: `@MockitoBean` tương đương việc gọi `WithWebHostBuilder(b => b.ConfigureTestServices(s => s.Replace(...)))` trên `WebApplicationFactory` để thay một service đã đăng ký bằng mock.

### 6.3. Context caching: vì sao test suite có thể rất chậm

**Bài toán**: khởi động một ApplicationContext Spring Boot mất 5–15 giây. Nếu có 200 class test và mỗi class tạo một context mới, riêng phần khởi động đã mất 30 phút.

**Ý tưởng**: Spring TestContext Framework **cache ApplicationContext** giữa các class test trong cùng một JVM. Class test sau có cấu hình giống hệt class trước sẽ **dùng lại** context đã tạo, không phải khởi động lại.

**Cơ chế**: mỗi context được lưu trong cache theo một **key**. Key được tính từ toàn bộ cấu hình của test:
- Các class cấu hình (`@SpringBootTest(classes=...)`, `@ContextConfiguration`), `@Import`.
- Active profiles.
- Property sources (`properties=`, `@TestPropertySource`).
- Context customizer, **bao gồm danh sách `@MockitoBean`/`@MockBean`**.
- `@DynamicPropertySource`.

Chỉ cần một thành phần khác đi, key khác, và Spring phải tạo context mới:

```
Test class A: @SpringBootTest                         ─┐
Test class B: @SpringBootTest                         ─┴─► cùng key → dùng lại context (nhanh)
Test class C: @SpringBootTest + @MockitoBean PaymentClient ─► key khác → context mới
Test class D: @SpringBootTest + @ActiveProfiles("x")       ─► context mới
Test class E: @DirtiesContext                              ─► đóng context, lần sau tạo lại
```

Đọc sơ đồ: A và B có cấu hình giống nhau nên B dùng lại context của A. C thêm một mock bean, nên key khác và phải tạo context mới. D đổi profile, cũng tạo mới. E đánh dấu `@DirtiesContext`, báo Spring rằng context đã bị "bẩn", nên sau test Spring đóng nó và lần sau phải tạo lại.

Chi tiết thêm:
- Kích thước cache mặc định là **32 context** (thuộc tính `spring.test.context.cache.maxSize`), đẩy ra theo **LRU** (ít dùng gần đây nhất bị bỏ trước). Lưu ý: context nằm trong cache **vẫn đang sống**, giữ thread pool, connection pool, container... cho tới khi bị đẩy ra. Nhiều context khác nhau vừa chậm vừa tốn bộ nhớ.
- Bật log `logging.level.org.springframework.test.context.cache=DEBUG` để xem số lần hit/miss của cache.

**Chiến lược tăng tốc test suite:**
1. **Chuẩn hóa cấu hình**: tạo một **abstract base class** gắn `@SpringBootTest` + `@ActiveProfiles("test")` + một tập `@MockitoBean` chung; các class test kế thừa từ đó.
2. Tránh rải các `@MockitoBean` khác nhau ở mỗi class.
3. Hạn chế `@DirtiesContext`; reset trạng thái bằng cách khác (xóa dữ liệu, reset mock).
4. Ưu tiên slice test cho controller và repository.
5. Testcontainers dùng singleton container (static) để mọi context dùng chung (Phần 8.4).

### 6.4. Các tiện ích khác

- **`@TestConfiguration`**: khai báo bean bổ sung cho test. Nếu là nested static class trong class test thì được dùng tự động; nếu là class top-level thì cần `@Import` (để không bị component scan nhặt nhầm vào mọi test).
- **`@Sql("/data/orders.sql")`**: chạy script SQL trước test (đặt `executionPhase` để chạy sau test, ví dụ để dọn dữ liệu).
- **`@DynamicPropertySource`**: đặt property có giá trị chỉ biết lúc runtime, như URL của container hay port của WireMock.
- **`OutputCaptureExtension`** (`@ExtendWith(OutputCaptureExtension.class)` + tham số `CapturedOutput`): bắt output console để kiểm tra log.
- **`ApplicationContextRunner`**: test auto-configuration và các điều kiện `@ConditionalOnXxx` cực nhanh, không cần khởi động cả ứng dụng.

**Khi phỏng vấn, trả lời gọn như sau:** *"MockMvc gửi request thẳng vào DispatcherServlet trên cùng thread, không cần server, nên test được mapping, validation, serialization, exception handler và cả security filter chain. Từ Boot 3.4, `@MockBean` bị deprecated, thay bằng `@MockitoBean` của Spring Framework 6.2 để đặt mock vào context. Spring cache ApplicationContext theo key gồm class cấu hình, profile, property và danh sách mock bean, mặc định tối đa 32 context; mỗi tập mock bean khác nhau tạo context mới. Để test suite nhanh, tôi dùng base class chung, hạn chế `@MockitoBean` rải rác và `@DirtiesContext`, ưu tiên slice."*

---

## Phần 7: @DataJpaTest và @Transactional trong test

### 7.1. `@DataJpaTest`

```java
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE) // dùng DB thật (Testcontainers) thay vì H2
@Import(TestcontainersConfig.class)
class OrderRepositoryTest {

    @Autowired OrderRepository repo;
    @Autowired TestEntityManager em;

    @Test
    void findByStatus_returnsOnlyPaid() {
        em.persist(new Order(OrderStatus.PAID, new BigDecimal("10")));
        em.persist(new Order(OrderStatus.NEW, new BigDecimal("20")));
        em.flush();   // ép INSERT xuống DB ngay
        em.clear();   // xóa first-level cache → query sau thực sự đọc từ DB (tránh false positive)

        List<Order> paid = repo.findByStatus(OrderStatus.PAID);

        assertThat(paid).hasSize(1).first().extracting(Order::getStatus).isEqualTo(OrderStatus.PAID);
    }
}
```

Giải thích hai dòng quan trọng nhất:
- **`em.flush()`**: Hibernate thường hoãn các câu INSERT tới lúc commit. Trong test sẽ rollback, nếu không flush thì có thể câu INSERT **không bao giờ được gửi xuống DB**, và các ràng buộc (NOT NULL, unique) không bao giờ được kiểm tra.
- **`em.clear()`**: xóa **first-level cache** (persistence context, nơi Hibernate giữ các entity đã tải trong transaction hiện tại). Nếu không xóa, `findByStatus` có thể trả về đúng các object Java vừa `persist` mà không thật sự đọc từ DB, nên lỗi mapping cột không bị phát hiện.

> ⚠️ Mặc định `@DataJpaTest` **thay DataSource bằng embedded DB** (H2, HSQL hoặc Derby nếu có trên classpath). Nhưng production thường là PostgreSQL hoặc MySQL, với dialect khác: native query, kiểu JSON, sequence, các hàm riêng có thể pass trên H2 nhưng fail trên production, hoặc ngược lại. Khuyến nghị: dùng Testcontainers với đúng loại và phiên bản DB của production, kèm `@AutoConfigureTestDatabase(replace = NONE)` như ví dụ.

Mẹo: bật `spring.jpa.show-sql` hoặc log SQL trong test để phát hiện vấn đề N+1 query.

### 7.2. `@Transactional` trong test

**Cơ chế**: khi test method (hoặc class test) có `@Transactional`, Spring TestContext mở một transaction trước khi test chạy và **rollback sau khi test xong** (đây là mặc định, khác với `@Transactional` trong code chính vốn commit). `@DataJpaTest` đã có sẵn `@Transactional`. Muốn commit thật thì dùng `@Commit` hoặc `@Rollback(false)`.

Ưu điểm: dữ liệu tự sạch sau mỗi test, các test độc lập với nhau mà không phải viết code dọn dẹp.

**Nhưng đây là nguồn của rất nhiều false positive** (test pass trong khi code thật có lỗi). Câu này rất hay được hỏi ở vòng senior:

1. **Không flush, constraint không được kiểm tra**: transaction bị rollback trước khi Hibernate flush, nên các ràng buộc NOT NULL, unique, foreign key chưa từng được DB kiểm tra. Test pass, production fail ngay lần đầu insert. Cách sửa: gọi `flush()` hoặc `saveAndFlush()`.
2. **First-level cache che lỗi**: save rồi find trong cùng transaction thì nhận lại object từ persistence context, không đọc từ DB, không kiểm tra mapping. Cách sửa: `clear()` sau `flush()`.
3. **Che `LazyInitializationException`**: vì toàn bộ test nằm trong một transaction, lazy loading luôn thành công. Nhưng ở production (với OSIV tắt), truy cập quan hệ lazy ở controller sau khi transaction của service đã đóng sẽ ném `LazyInitializationException`.
4. **Hành vi transaction khác production**: code dùng `Propagation.REQUIRES_NEW`, `@TransactionalEventListener(phase = AFTER_COMMIT)`, hoặc `TransactionSynchronization.afterCommit` sẽ không chạy như thật, vì transaction của test **không bao giờ commit**. Listener after-commit không bao giờ được gọi.
5. **`@SpringBootTest(webEnvironment = RANDOM_PORT)` + `@Transactional`**: request HTTP thật được xử lý trên **một thread khác** của Tomcat, nên không tham gia transaction của test. Hệ quả kép: dữ liệu do request tạo ra **không bị rollback** (rác tích lũy giữa các test), và dữ liệu test đã insert nhưng chưa commit thì request **không nhìn thấy**. Phải dọn dữ liệu thủ công (`@Sql` cleanup, truncate trong `@AfterEach`).
6. **Code bất đồng bộ** (`@Async`, message listener) chạy trên thread khác, nên gặp vấn đề tương tự mục 5.

```
MockMvc:       [Thread test] ── transaction của test ──▶ DispatcherServlet ──▶ service ──▶ DB   (cùng transaction)
RANDOM_PORT:   [Thread test] ── transaction của test ──X
               [Thread Tomcat] ── request HTTP thật ──▶ controller ──▶ service ──▶ DB (transaction riêng, tự commit)
```

Đọc sơ đồ: với MockMvc, mọi thứ chạy trên thread của test nên nằm trong transaction của test và được rollback. Với `RANDOM_PORT`, request đi qua mạng tới Tomcat và được xử lý trên thread khác, với transaction riêng, commit thật.

**Chiến lược thay thế**: với integration test, **không dùng `@Transactional`**. Mỗi test tự tạo dữ liệu với id hoặc khóa duy nhất, và dọn bằng truncate trong `@BeforeEach`/`@AfterEach`.

> 💡 **Liên hệ .NET**: trong .NET, cách tương tự là bọc test trong một `TransactionScope` không `Complete()`, hoặc dùng thư viện như Respawn để dọn DB giữa các test. Các bẫy về flush và cache cũng xuất hiện với EF Core (change tracker đóng vai first-level cache).

**Khi phỏng vấn, trả lời gọn như sau:** *"`@Transactional` trên test làm mỗi test chạy trong transaction và rollback sau đó, `@DataJpaTest` có sẵn điều này. Nhưng nó gây false positive: không flush thì constraint không được kiểm tra, first-level cache che lỗi mapping, lazy loading luôn thành công, và logic after-commit hay `REQUIRES_NEW` không chạy như production. Với `RANDOM_PORT`, request chạy trên thread khác nên không tham gia transaction của test và không được rollback. Tôi dùng `saveAndFlush` kèm `clear`, và với integration test thì bỏ `@Transactional`, tự dọn dữ liệu bằng truncate."*

---

## Phần 8: Testcontainers và @ServiceConnection

### 8.1. Bài toán: test với hạ tầng thật mà không cần môi trường dùng chung

Bạn muốn integration test chạy với PostgreSQL 16 thật (không phải H2), Kafka thật, Redis thật. Các lựa chọn truyền thống đều có vấn đề: cài sẵn trên máy dev thì mỗi người một phiên bản; dùng một DB test chung thì các dev và các lần chạy CI dẫm lên dữ liệu của nhau.

**Testcontainers** là thư viện Java khởi động container Docker (PostgreSQL, MySQL, Kafka, Redis, Keycloak, LocalStack...) ngay trong lúc chạy test, và **tự dọn** sau khi chạy xong (nhờ một container phụ tên là **Ryuk** chuyên xóa các container mồ côi). Mỗi lần chạy test có hạ tầng **thật**, **đúng phiên bản** production, và **riêng biệt**.

Yêu cầu: máy dev và CI phải có Docker (hoặc một runtime tương thích).

> ⚠️ Ghi chú phiên bản: Testcontainers 2.x có thay đổi tên artifact/package so với 1.x (và bỏ hỗ trợ JUnit 4). Các ví dụ dưới đây theo phong cách 1.x phổ biến cùng Spring Boot 3; kiểm tra tài liệu nếu bạn dùng 2.x.

### 8.2. Cách cũ: `@DynamicPropertySource`

```java
@SpringBootTest
@Testcontainers
class OrderIntegrationTest {

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine"); // static → một container cho cả class

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
    }

    @Autowired OrderRepository repo;

    @Test
    void saveAndLoad() {
        Order saved = repo.save(new Order(OrderStatus.NEW, BigDecimal.TEN));
        assertThat(repo.findById(saved.getId())).isPresent();
    }
}
```

Luồng chạy:
1. `@Testcontainers` (một JUnit extension) thấy field `@Container` static, khởi động container PostgreSQL **một lần** trước mọi test của class.
2. Container lắng nghe trên một port ngẫu nhiên của máy host. Vì port chỉ biết lúc runtime, không thể ghi cứng vào `application.yml`.
3. `@DynamicPropertySource` đặt các property `spring.datasource.*` trỏ vào container, **trước khi** Spring tạo context.
4. Spring Boot khởi động với DataSource trỏ vào PostgreSQL thật; test chạy.
5. Hết class, container bị dừng.

### 8.3. Cách mới: `@ServiceConnection` (Spring Boot 3.1+)

Viết `@DynamicPropertySource` cho từng loại hạ tầng thì lặp lại và dễ sai tên property. Từ **Spring Boot 3.1**, đánh dấu container bằng **`@ServiceConnection`**: Spring Boot tự nhận diện loại container và tạo một bean **`ConnectionDetails`** tương ứng (ví dụ `JdbcConnectionDetails` cho PostgreSQL). Auto-configuration của DataSource đọc thông tin kết nối từ bean đó, nên bạn không cần viết property nào.

```java
@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfig {

    @Bean
    @ServiceConnection // Boot tự cấu hình DataSource từ container này
    PostgreSQLContainer<?> postgres() {
        return new PostgreSQLContainer<>("postgres:16-alpine");
    }

    @Bean
    @ServiceConnection(name = "redis") // GenericContainer cần chỉ rõ name để Boot biết đây là Redis
    GenericContainer<?> redis() {
        return new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);
    }

    @Bean
    @ServiceConnection
    KafkaContainer kafka() {
        return new KafkaContainer(DockerImageName.parse("apache/kafka:3.8.0"));
        // org.testcontainers.kafka.KafkaContainer (Testcontainers 1.20+, @ServiceConnection hỗ trợ từ Boot 3.4);
        // bản cũ dùng org.testcontainers.containers.KafkaContainer + image confluentinc/cp-kafka
    }
}

@SpringBootTest
@Import(TestcontainersConfig.class)
class CheckoutFlowIT { /* ... */ }
```

Điểm hay của cách này:
- Container được khai báo là **bean**, nên vòng đời của nó gắn với ApplicationContext. Khi context được cache và dùng lại (Phần 6.3), container cũng được dùng lại giữa các class test.
- Hỗ trợ sẵn rất nhiều loại: JDBC (PostgreSQL, MySQL, MariaDB, Oracle, SQL Server...), Redis, Kafka, RabbitMQ, MongoDB, Elasticsearch, Cassandra, Neo4j, Zipkin...

**Dùng cho local dev.** Cùng cấu hình đó có thể dùng để chạy ứng dụng trên máy dev mà không cần cài gì. Tạo `src/test/java/.../TestApplication.java`:

```java
public class TestApplication {
    public static void main(String[] args) {
        SpringApplication.from(Application::main)        // chạy app thật
                         .with(TestcontainersConfig.class) // cộng thêm các container
                         .run(args);
    }
}
```

Chạy `TestApplication` (hoặc `./mvnw spring-boot:test-run`, `./gradlew bootTestRun`): ứng dụng khởi động cùng PostgreSQL, Redis, Kafka trong Docker, không cần docker-compose. Ngoài ra Boot 3.1+ còn có `spring-boot-docker-compose` để tự khởi động các service khai báo trong `compose.yaml`.

> 💡 **Liên hệ .NET**: Testcontainers for .NET có API rất giống. Về trải nghiệm local dev, `SpringApplication.from(...).with(...)` phục vụ mục đích gần giống .NET Aspire ở phần khởi động hạ tầng phụ thuộc.

### 8.4. Tối ưu tốc độ

Khởi động một container mất vài giây. Với hàng trăm class test, cần tối ưu:
1. **Singleton container pattern**: khai báo container `static` trong một base class và khởi động nó **một lần** (gọi `start()` trong khối static, **không** dùng `@Container` vì `@Container` sẽ dừng container sau mỗi class). Mọi class test kế thừa dùng chung một container.
2. **Kết hợp với context caching**: cùng cấu hình thì cùng context, cùng context thì cùng container.
3. **Reusable containers** (`.withReuse(true)` kèm `testcontainers.reuse.enable=true` trong `~/.testcontainers.properties`): giữ container sống giữa các lần chạy test. Chỉ dùng cho local dev.
4. Dùng image nhỏ (`-alpine`) và pre-pull image trên CI.
5. **Dọn dữ liệu bằng truncate** thay vì khởi động container mới cho mỗi test.

**Khi phỏng vấn, trả lời gọn như sau:** *"Testcontainers khởi động container Docker thật như PostgreSQL, Kafka, Redis trong lúc test và tự dọn sau đó, nên test chạy đúng loại và phiên bản hạ tầng production. Cách cũ là dùng `@DynamicPropertySource` để đặt URL của container; từ Boot 3.1 dùng `@ServiceConnection` để Boot tự tạo `ConnectionDetails`. Khai báo container là bean thì nó được dùng lại cùng với context được cache. Để nhanh, tôi dùng singleton container, image nhỏ và dọn dữ liệu bằng truncate. Cùng cấu hình đó còn chạy được app ở local qua `SpringApplication.from(...).with(...)`."*

---

## Phần 9: WireMock và contract testing

### 9.1. WireMock: giả lập HTTP dependency

**Bài toán**: `PaymentClient` gọi API thanh toán bên ngoài. Bạn có thể mock interface `PaymentClient` bằng Mockito, nhưng như vậy không test được chính `PaymentClient`: JSON có được serialize đúng không, header có đúng không, xử lý HTTP 503 thế nào, timeout có được cấu hình không, retry và circuit breaker có hoạt động không.

**WireMock** chạy một **HTTP server thật** (trên port ngẫu nhiên) mà bạn lập trình được phản hồi. Client của bạn gọi HTTP thật tới WireMock, nên toàn bộ đường đi HTTP được kiểm tra.

```java
@SpringBootTest
class PaymentClientIT {

    @RegisterExtension
    static WireMockExtension wm = WireMockExtension.newInstance()
            .options(WireMockConfiguration.wireMockConfig().dynamicPort())
            .build();

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry r) {
        r.add("payment.base-url", wm::baseUrl); // client trỏ vào WireMock
    }

    @Autowired PaymentClient client;

    @Test
    void charge_success() {
        wm.stubFor(post(urlEqualTo("/v1/charges"))
                .withHeader("Content-Type", containing("application/json"))
                .willReturn(okJson("""
                    {"transactionId":"tx-1","status":"SUCCEEDED"}
                    """)));

        PaymentResult r = client.charge("u1", new BigDecimal("100"));

        assertThat(r.transactionId()).isEqualTo("tx-1");
        wm.verify(postRequestedFor(urlEqualTo("/v1/charges"))
                .withRequestBody(matchingJsonPath("$.amount", equalTo("100"))));   // kiểm tra body client gửi đi
    }

    @Test
    void charge_timeout_triggersFallback() {
        wm.stubFor(post(urlEqualTo("/v1/charges"))
                .willReturn(aResponse().withStatus(200).withFixedDelay(5_000))); // giả lập phản hồi chậm 5 giây
        assertThatThrownBy(() -> client.charge("u1", BigDecimal.ONE))
                .isInstanceOf(PaymentTimeoutException.class);
    }

    @Test
    void charge_503_isRetried() {
        // Scenario: lần gọi đầu trả 503, lần sau trả 200
        wm.stubFor(post(urlEqualTo("/v1/charges")).inScenario("retry")
                .whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withStatus(503))
                .willSetStateTo("second"));
        wm.stubFor(post(urlEqualTo("/v1/charges")).inScenario("retry")
                .whenScenarioStateIs("second")
                .willReturn(okJson("{\"transactionId\":\"tx-2\",\"status\":\"SUCCEEDED\"}")));

        assertThat(client.charge("u1", BigDecimal.ONE).transactionId()).isEqualTo("tx-2");
    }
}
```

Giải thích ba test:
1. **`charge_success`**: kiểm tra cả hai chiều: client parse response đúng (`transactionId = tx-1`), và client gửi request đúng (body có `amount = 100`).
2. **`charge_timeout_triggersFallback`**: WireMock chờ 5 giây mới trả lời. Nếu client cấu hình timeout đúng (ví dụ 2 giây), nó phải ném `PaymentTimeoutException`. Nếu ai đó vô tình xóa cấu hình timeout, test này sẽ bắt được.
3. **`charge_503_isRetried`**: dùng **scenario** (máy trạng thái của WireMock) để lần gọi đầu trả 503 rồi chuyển trạng thái, lần sau trả 200. Nếu logic retry hoạt động, client nhận được `tx-2`.

WireMock giúp kiểm thử những thứ rất khó tái hiện với service thật: timeout, retry, circuit breaker (Resilience4j), lỗi 4xx/5xx, response sai định dạng, độ trễ. Artifact hiện tại là `org.wiremock:wiremock` (bản 3.x, yêu cầu Java 11+). Lựa chọn nhẹ hơn cho client của Spring: `MockRestServiceServer` kèm `@RestClientTest`.

### 9.2. Contract testing

**Bài toán**: team Order viết stub WireMock cho API của team Payment theo **hiểu biết của mình**. Một ngày team Payment đổi tên field `transactionId` thành `txId`. Test của team Order vẫn xanh (vì stub vẫn trả `transactionId`), test của team Payment cũng xanh. Lên production thì vỡ. Test E2E có thể bắt được, nhưng chậm và giòn.

**Consumer-Driven Contract (CDC)**: consumer và provider thống nhất một **contract** (giao kèo) mô tả request và response, và **cả hai bên đều test theo cùng contract đó**.

```
Consumer (Order service)                         Provider (Payment service)
  viết contract: "POST /charges với body X         chạy contract như test:
  thì trả 200 body Y"                     ──────►  gọi API thật của mình, kiểm tra
  dùng stub sinh từ contract để test client         response khớp contract → nếu đổi API
                                                    làm vỡ contract thì build provider fail
```

Đọc sơ đồ:
1. Consumer (Order) mô tả: "khi tôi gửi `POST /charges` với body X, tôi cần nhận 200 với body Y".
2. Phía consumer dùng stub được **sinh ra từ contract** để test client của mình.
3. Phía provider (Payment) chạy contract như một test: gọi API thật của mình với request X và kiểm tra response có khớp Y không.
4. Nếu team Payment đổi `transactionId` thành `txId`, **build của Payment fail** ngay, trước khi tới production.

Hai công cụ phổ biến:

| | Spring Cloud Contract | Pact |
|---|---|---|
| Ai viết contract | Thường phía provider (DSL Groovy/YAML) trong repo của provider | Consumer viết bằng code test, sinh ra file pact JSON |
| Sinh ra gì | Test tự động cho provider + **stub jar** (WireMock) cho consumer | File pact; provider verify; Pact Broker quản lý version |
| Đa ngôn ngữ | Chủ yếu JVM (có hỗ trợ Docker cho ngôn ngữ khác) | Rất đa ngôn ngữ (Java, JS, .NET, Go...) |
| Phù hợp | Hệ sinh thái Spring thuần | Đa ngôn ngữ, nhiều team |

> ⚠️ Contract test kiểm tra **hình dạng của giao kèo** (cấu trúc, status, field), **không** thay thế test nghiệp vụ của provider.

**Khi phỏng vấn, trả lời gọn như sau:** *"Mock interface client bằng Mockito không test được serialization, status, header, timeout hay retry. WireMock chạy HTTP server thật, nên tôi kiểm tra được toàn bộ đường đi HTTP của client, kể cả độ trễ, lỗi 503 và kịch bản retry bằng scenario. Nhưng stub WireMock do consumer tự viết có thể lệch với API thật, nên giữa các team tôi dùng consumer-driven contract với Spring Cloud Contract hoặc Pact: provider chạy contract như test, đổi API làm vỡ contract thì build provider fail."*

---

## Phần 10: TDD, coverage (JaCoCo), mutation testing

### 10.1. TDD

**TDD** (Test-Driven Development) là cách viết code bắt đầu bằng test, theo chu trình **Red – Green – Refactor**:
1. **Red**: viết test cho hành vi nhỏ tiếp theo, chạy và thấy nó **fail đúng lý do** (ví dụ fail vì chưa có logic, chứ không phải vì lỗi compile do gõ sai).
2. **Green**: viết **code tối thiểu** để test pass. Chưa cần đẹp.
3. **Refactor**: dọn dẹp code (và cả test) trong khi các test vẫn xanh, có test làm lưới an toàn.

Ví dụ ngắn, TDD một quy tắc "miễn phí vận chuyển cho đơn từ 500.000":

```java
// 1. RED: test này fail vì chưa có ShippingPolicy
@Test
void freeShipping_whenTotalAtLeast500k() {
    assertThat(new ShippingPolicy().fee(new BigDecimal("500000"))).isEqualByComparingTo("0");
}

// 2. GREEN: code tối thiểu để pass
class ShippingPolicy {
    private static final BigDecimal THRESHOLD = new BigDecimal("500000");
    private static final BigDecimal STANDARD_FEE = new BigDecimal("30000");

    BigDecimal fee(BigDecimal orderTotal) {
        return orderTotal.compareTo(THRESHOLD) >= 0 ? BigDecimal.ZERO : STANDARD_FEE;
    }
}
// 3. Thêm test biên (499999 → 30000), refactor nếu cần
```

**Lợi ích**: code được thiết kế hướng interface và dễ test ngay từ đầu, phản hồi nhanh, và có sẵn bộ test hồi quy đầy đủ. **Hạn chế**: chậm lúc đầu; khó áp dụng với code mang tính khám phá, UI, hoặc code tích hợp hạ tầng; và nếu test gắn quá chặt vào cách cài đặt (mock nặng) thì refactor lại khó.

**Hai trường phái**:
- **Classicist** (còn gọi Detroit/Chicago): ưu tiên dùng object thật, chỉ mock ở biên hệ thống (I/O: DB, HTTP, broker).
- **Mockist** (London): mock mọi collaborator, thiết kế từ ngoài vào trong (outside-in).

Một senior nên biết cả hai và trade-off: classicist cho test bền hơn khi refactor, mockist giúp thiết kế interface rõ ràng nhưng test dễ gắn chặt vào implementation.

### 10.2. Code coverage với JaCoCo

**Code coverage** đo phần trăm code được **thực thi** khi chạy test. **JaCoCo** là công cụ đo coverage phổ biến nhất cho Java; nó gắn một Java agent vào JVM chạy test để ghi lại dòng nào, nhánh nào đã chạy qua.

```xml
<plugin>
  <groupId>org.jacoco</groupId>
  <artifactId>jacoco-maven-plugin</artifactId>
  <version>0.8.12</version>
  <executions>
    <execution><goals><goal>prepare-agent</goal></goals></execution>   <!-- gắn agent vào surefire -->
    <execution>
      <id>report</id><phase>verify</phase><goals><goal>report</goal></goals>
    </execution>
    <execution>
      <id>check</id><goals><goal>check</goal></goals>
      <configuration>
        <rules>
          <rule>
            <element>BUNDLE</element>
            <limits>
              <!-- build fail nếu branch coverage dưới 70% -->
              <limit><counter>BRANCH</counter><value>COVEREDRATIO</value><minimum>0.70</minimum></limit>
            </limits>
          </rule>
        </rules>
      </configuration>
    </execution>
  </executions>
</plugin>
```

(Dùng phiên bản JaCoCo hỗ trợ JDK bạn đang chạy; với Java 21+ cần bản mới.)

Những điều cần hiểu đúng:
- JaCoCo có các counter: instruction, **line**, **branch**, method, class, complexity.
- **Line coverage 100% không có nghĩa là test tốt.** Một test có thể chạy qua mọi dòng mà **không assert** gì cả, và coverage vẫn tăng. Coverage chỉ cho biết code đã được **chạy**, không cho biết nó đã được **kiểm tra**.
- **Branch coverage có ý nghĩa hơn line coverage**. Ví dụ `if (total >= threshold)` chỉ là một dòng; test với một giá trị lớn hơn ngưỡng cho 100% line coverage nhưng chỉ 50% branch coverage, vì nhánh "nhỏ hơn" chưa được chạy.
- Coverage là **công cụ phát hiện code chưa được test**, không phải mục tiêu. Đặt ngưỡng cứng quá cao (ví dụ 90% cho toàn bộ) dễ dẫn tới viết test vô nghĩa cho getter/setter để đạt số. Cách hợp lý: ngưỡng vừa phải, kèm yêu cầu coverage cho **code mới** (như tính năng "new code" của SonarQube).
- Loại trừ code sinh tự động, DTO, class cấu hình khỏi báo cáo.

### 10.3. Mutation testing (PIT)

**Bài toán**: làm sao đo được test có thật sự **kiểm tra** code hay chỉ **chạy qua** code?

**Ý tưởng của mutation testing**: cố tình làm hỏng code một chút, rồi xem test có phát hiện ra không. Nếu bạn đổi `>=` thành `>` mà test vẫn xanh, nghĩa là không test nào kiểm tra giá trị biên.

**PIT** (pitest) làm việc này tự động:
1. PIT sửa bytecode đã compile để tạo ra các **mutant** (bản đột biến): đổi `>` thành `>=`, `+` thành `-`, bỏ lời gọi một method `void`, trả `null` hoặc `0` thay cho giá trị thật...
2. Với mỗi mutant, PIT chạy các test liên quan.
3. Nếu có test **fail**, mutant bị **killed** (tốt: test phát hiện được thay đổi).
4. Nếu mọi test vẫn **pass**, mutant **survived** (xấu: test yếu, thiếu assert hoặc thiếu case biên).

Áp dụng vào `ShippingPolicy` ở 10.1: PIT đổi `>= 0` thành `> 0`. Nếu bạn chỉ có test với đơn 600.000, mutant sống sót (600.000 vẫn được miễn phí). Test biên với đúng 500.000 sẽ giết được mutant này.

```xml
<plugin>
  <groupId>org.pitest</groupId>
  <artifactId>pitest-maven</artifactId>
  <version><!-- bản mới nhất --></version>
  <dependencies>
    <dependency>
      <groupId>org.pitest</groupId>
      <artifactId>pitest-junit5-plugin</artifactId>
      <version><!-- bản tương thích --></version>
    </dependency>
  </dependencies>
  <configuration>
    <targetClasses><param>com.example.domain.*</param></targetClasses>
  </configuration>
</plugin>
```

Chạy bằng `mvn org.pitest:pitest-maven:mutationCoverage`. Vì PIT chạy test rất nhiều lần nên **chậm**: chỉ áp dụng cho domain/core logic, chạy định kỳ hoặc chỉ cho phần code thay đổi, thay vì mỗi lần build. **Mutation score** (tỉ lệ mutant bị giết) là thước đo chất lượng test tốt hơn coverage.

### 10.4. Một số công cụ khác đáng biết

- **ArchUnit**: viết test kiến trúc, ví dụ `noClasses().that().resideInAPackage("..domain..").should().dependOnClassesThat().resideInAPackage("..infrastructure..")`.
- **REST Assured**: test API HTTP theo phong cách fluent.
- **Instancio / EasyRandom**: sinh dữ liệu test tự động.
- **jqwik**: property-based testing trên JUnit Platform (sinh hàng trăm đầu vào ngẫu nhiên để kiểm tra một tính chất luôn đúng).
- **Gatling / JMeter / k6**: performance test.
- **Selenium / Playwright for Java**: E2E cho giao diện.

**Khi phỏng vấn, trả lời gọn như sau:** *"TDD đi theo vòng red, green, refactor, giá trị lớn nhất là thiết kế dễ test và vòng phản hồi nhanh; tôi áp dụng mạnh cho rule nghiệp vụ và bug fix. Coverage của JaCoCo chỉ cho biết code đã được chạy chứ không biết đã được kiểm tra, branch coverage có ý nghĩa hơn line coverage, và tôi đặt ngưỡng vừa phải cho code mới thay vì đuổi theo 100%. Để đo chất lượng test, tôi dùng mutation testing với PIT: mutant sống sót chỉ ra chỗ thiếu assert hoặc thiếu case biên; vì chậm nên chỉ chạy cho domain logic, định kỳ hoặc theo diff."*

---

## Góc nhìn từ .NET

| Java | .NET | Ghi chú |
|---|---|---|
| JUnit 5 | xUnit / NUnit / MSTest | xUnit gần với triết lý JUnit 5 nhất |
| `@Test` | `[Fact]` | |
| `@ParameterizedTest` + `@CsvSource` / `@MethodSource` | `[Theory]` + `[InlineData]` / `[MemberData]` / `[ClassData]` | |
| Instance mới mỗi test (PER_METHOD mặc định) | xUnit tạo instance mới mỗi test | Giống nhau |
| `@BeforeEach` / `@AfterEach` | Constructor / `Dispose()` (xUnit) | xUnit không có attribute setup |
| `@BeforeAll` / `@AfterAll` | `IClassFixture<T>` | |
| Context dùng chung nhiều class | `ICollectionFixture<T>` + `[Collection]` | |
| `@Nested` | Nested class (NUnit) / không có tương đương trực tiếp ở xUnit | |
| `@Tag` | `[Trait]` | |
| `@Disabled` | `[Fact(Skip = "...")]` | |
| AssertJ | FluentAssertions / Shouldly | FluentAssertions 8 đổi sang license thương mại |
| Mockito `mock()` + `when().thenReturn()` | Moq `new Mock<T>()` + `Setup().Returns()` / NSubstitute | |
| `verify(mock, times(1))` | `mock.Verify(x => ..., Times.Once)` | |
| `ArgumentCaptor` | `Callback<T>(x => captured = x)` / `It.Is<T>(...)` | |
| `any()` | `It.IsAny<T>()` | |
| `mockStatic` | Không có (Moq không mock static); dùng wrapper / `TimeProvider` (.NET 8) | Java mock được static/final nhờ inline mock maker |
| `@SpringBootTest` + `TestRestTemplate` | `WebApplicationFactory<TProgram>` + `HttpClient` | |
| `@MockitoBean` | `WithWebHostBuilder(b => b.ConfigureTestServices(s => s.Replace(...)))` | |
| `@WebMvcTest` + MockMvc | Không có slice tương đương; TestServer + thay service | Spring có slice, .NET thường test cả pipeline trong bộ nhớ |
| `@DataJpaTest` | EF Core InMemory / SQLite in-memory / Testcontainers | Microsoft khuyến cáo không dùng InMemory provider để test truy vấn |
| Testcontainers (Java) | Testcontainers for .NET | |
| WireMock | WireMock.Net | |
| JaCoCo | Coverlet + ReportGenerator | |
| PIT | Stryker.NET | |
| `java.time.Clock` | `TimeProvider` (.NET 8+) | |

Những khác biệt dễ nhầm nhất:

**Strict stubs.** Mockito mặc định trả giá trị rỗng cho method chưa stub, giống Moq ở `MockBehavior.Loose`. Nhưng khi chạy với `MockitoExtension`, chế độ **strict stubs** sẽ báo lỗi nếu bạn stub mà không dùng tới (`UnnecessaryStubbingException`). Moq Loose không bao giờ báo điều này, nên dev .NET thường bất ngờ khi test fail chỉ vì một dòng `when(...)` thừa.

**Mock static.** Moq không mock được static hay sealed, nên dev .NET quen bọc mọi thứ sau interface. Mockito 5 mock được static và final nhờ inline mock maker. Khả năng này tiện cho code legacy, nhưng đừng để nó thay thế thiết kế tốt: inject `Clock` giống như inject `TimeProvider` trong .NET.

**Slice test.** .NET không có khái niệm slice; `WebApplicationFactory` nạp cả pipeline rồi bạn thay service. Spring cho phép chỉ nạp tầng web (`@WebMvcTest`) hoặc tầng JPA (`@DataJpaTest`), nhanh hơn và cô lập hơn. Đổi lại, bạn phải hiểu context caching, nếu không mỗi cấu hình slice hay mock bean khác nhau sẽ tạo một context mới và test suite chậm đi nhiều.

---

## Câu hỏi phỏng vấn thường gặp

### Cơ bản

**Q1. Test pyramid là gì? Vì sao unit test nên nhiều nhất?**
<details><summary>Đáp án</summary>

Test pyramid là mô hình phân bổ: nhiều unit test (nhanh, rẻ, cô lập), ít integration test hơn, và ít E2E nhất (chậm, giòn, đắt); unit test nhiều nhất vì nó cho phản hồi nhanh và chỉ đúng chỗ lỗi.

Unit test chạy trong mili giây nên có thể chạy hàng nghìn lần mỗi ngày; khi fail, phạm vi lỗi chỉ là một class. E2E thì chậm, hay fail vì lý do không liên quan, và khó xác định lỗi nằm ở đâu. Xem Phần 1.2.

Điểm cộng: biết các mô hình thay thế (testing trophy, honeycomb cho microservices) và nói rằng tỷ lệ phụ thuộc kiến trúc; với service CRUD, integration test với DB thật (Testcontainers) có giá trị cao hơn unit test mock repository.

</details>

**Q2. Khác nhau giữa JUnit 4 và JUnit 5?**
<details><summary>Đáp án</summary>

JUnit 5 được chia thành Platform, Jupiter và Vintage, dùng package `org.junit.jupiter`, có bộ annotation mới và extension model thay cho `@RunWith`/`@Rule`.

Annotation mới: `@BeforeEach`, `@BeforeAll`, `@Disabled`, `@Tag`, `@Nested`, `@DisplayName`, `@ParameterizedTest`. Extension model cho phép dùng nhiều extension cùng lúc (JUnit 4 chỉ một runner). Có thêm `assertThrows`, `assertAll`. Class và method test không cần `public`. JUnit 5 yêu cầu Java 8+, còn JUnit 6 yêu cầu Java 17. Xem Phần 2.1 và 2.2.

Điểm cộng: nhắc lỗi kinh điển import lẫn `org.junit.Test` với annotation của Jupiter, và việc `spring-boot-starter-test` không còn kèm Vintage từ Boot 2.4.

</details>

**Q3. `@BeforeAll` khác `@BeforeEach` thế nào? Vì sao `@BeforeAll` phải static?**
<details><summary>Đáp án</summary>

`@BeforeEach` chạy trước mỗi test, `@BeforeAll` chạy một lần cho cả class; `@BeforeAll` phải static vì nó chạy trước khi có instance nào của class test.

Mặc định JUnit tạo một instance mới cho mỗi test method (`PER_METHOD`), nên tại thời điểm `@BeforeAll` chạy chưa có instance để gọi method. Với `@TestInstance(PER_CLASS)`, chỉ có một instance cho cả class nên `@BeforeAll` không cần static. Xem Phần 2.3.

Điểm cộng: nói rõ hệ quả của `PER_CLASS` là field được chia sẻ giữa các test, cần cẩn thận về trạng thái.

</details>

**Q4. Mock và Spy khác nhau thế nào?**
<details><summary>Đáp án</summary>

Mock là object giả hoàn toàn, method chưa stub trả giá trị mặc định; spy bọc object thật, method chưa stub gọi method thật.

Khi stub spy phải dùng `doReturn(...).when(spy).method()`, vì `when(spy.method())` buộc Java gọi method thật trước để lấy giá trị truyền vào `when`, có thể gây side effect. Xem Phần 4.2.

Điểm cộng: nói rằng cần dùng spy thường là dấu hiệu class làm quá nhiều việc và nên được tách.

</details>

**Q5. `@Mock` và `@InjectMocks` hoạt động thế nào?**
<details><summary>Đáp án</summary>

`@Mock` tạo mock; `@InjectMocks` tạo instance của class cần test và inject các mock vào theo thứ tự constructor lớn nhất, rồi setter, rồi field.

Cần `@ExtendWith(MockitoExtension.class)` (hoặc gọi `MockitoAnnotations.openMocks`). Nếu inject thất bại, Mockito không báo lỗi rõ ràng mà để field là `null`, dẫn tới `NullPointerException` khó hiểu. Xem Phần 4.3.

Điểm cộng: khuyến nghị constructor injection trong code chính, để test có thể tự `new Service(mockA, mockB)` mà không phụ thuộc phép màu của `@InjectMocks`.

</details>

**Q6. `ArgumentCaptor` dùng khi nào?**
<details><summary>Đáp án</summary>

Khi cần kiểm tra chi tiết object được truyền vào mock, mà object đó được tạo bên trong method đang test nên test không có tham chiếu tới nó.

Ví dụ entity được `save` hay event được publish. Cách dùng: `verify(mock).save(captor.capture())` rồi `captor.getValue()` (hoặc `getAllValues()` nếu gọi nhiều lần). Với kiểm tra đơn giản, `argThat(...)` gọn hơn. Xem Phần 4.3.

Điểm cộng: biết khi nào captor tốt hơn `argThat`: khi cần nhiều assertion trên object, thông báo lỗi của AssertJ rõ hơn nhiều so với một lambda trả `false`.

</details>

**Q7. `@ParameterizedTest` có các nguồn dữ liệu nào?**
<details><summary>Đáp án</summary>

`@ValueSource`, `@CsvSource`, `@CsvFileSource`, `@MethodSource`, `@EnumSource`, `@NullSource`, `@EmptySource`, `@NullAndEmptySource` và `@ArgumentsSource` (với `ArgumentsProvider` tự viết).

`@ValueSource` cho giá trị đơn, `@CsvSource` cho nhiều tham số dạng bảng, `@MethodSource` cho object phức tạp từ một factory method static. Đặt thuộc tính `name` để mỗi case hiển thị rõ trong báo cáo. Xem Phần 2.5.

Điểm cộng: nhắc `@MethodSource` phải static trừ khi dùng `PER_CLASS`.

</details>

**Q8. `@SpringBootTest` khác `@WebMvcTest` thế nào?**
<details><summary>Đáp án</summary>

`@SpringBootTest` nạp toàn bộ context (có thể khởi động server thật), còn `@WebMvcTest` chỉ nạp tầng web MVC kèm MockMvc.

`@WebMvcTest` nạp controller, advice, filter, converter, security, Jackson; service và repository phải được mock bằng `@MockitoBean`. Nó nhanh và cô lập hơn, dùng để test mapping, validation, serialization, xử lý lỗi và security của controller. `@SpringBootTest` dùng cho integration test toàn luồng. Xem Phần 5.

Điểm cộng: nhắc bẫy đặt `@EnableJpaRepositories` trên class main khiến `@WebMvcTest` đòi DataSource.

</details>

### Trung cấp

**Q9. `@MockBean` khác `@Mock`? Vì sao `@MockBean` bị deprecated?**
<details><summary>Đáp án</summary>

`@Mock` là Mockito thuần, không liên quan Spring; `@MockBean` thay một bean trong ApplicationContext bằng mock. Từ Spring Boot 3.4, `@MockBean`/`@SpyBean` bị deprecated và được thay bằng `@MockitoBean`/`@MockitoSpyBean` của Spring Framework 6.2.

Lý do là Spring Framework đưa vào cơ chế "Bean Override" chung trong spring-test (cũng có `@TestBean`), nên chức năng này chuyển từ Spring Boot về Framework. Khác biệt cần biết: `@MockitoBean` không dùng được trong class `@Configuration`. Xem Phần 6.2.

Điểm cộng: mỗi tập mock bean khác nhau tạo một cache key khác, dẫn tới context mới và test suite chậm.

</details>

**Q10. Spring cache ApplicationContext trong test thế nào? Làm sao test suite nhanh hơn?**
<details><summary>Đáp án</summary>

Spring TestContext Framework cache context theo một key tính từ cấu hình (class cấu hình, profile, property, mock bean, context customizer...), mặc định tối đa 32 context theo LRU; test có cấu hình giống nhau dùng lại context.

Tăng tốc: base class chung, hạn chế `@MockitoBean` rải rác và `@DirtiesContext`, dùng slice, singleton Testcontainers, chạy song song có kiểm soát, bật log DEBUG cho cache để đo hit/miss. Xem Phần 6.3.

Điểm cộng: biết context trong cache vẫn đang sống, giữ connection pool và thread, nên nhiều context khác nhau còn tốn bộ nhớ chứ không chỉ chậm.

</details>

**Q11. `@Transactional` trên test có tác dụng gì? Có bẫy gì?**
<details><summary>Đáp án</summary>

Mỗi test chạy trong một transaction và bị rollback sau đó, nên dữ liệu tự sạch; nhưng nó gây nhiều false positive.

Các bẫy: không flush nên constraint không được kiểm tra; first-level cache che lỗi mapping; lazy loading luôn thành công nên che `LazyInitializationException`; logic after-commit và `REQUIRES_NEW` không chạy như production; với `RANDOM_PORT`, request chạy trên thread khác nên không tham gia transaction của test và không được rollback. Xem Phần 7.2.

Điểm cộng: đề xuất `saveAndFlush` + `em.clear()`, hoặc bỏ `@Transactional` ở integration test và chủ động dọn dữ liệu.

</details>

**Q12. Vì sao nên dùng Testcontainers thay vì H2 cho test repository?**
<details><summary>Đáp án</summary>

Vì H2 khác production về dialect, kiểu dữ liệu, hàm, hành vi lock/isolation, sequence/identity, JSON, nên test pass trên H2 không đảm bảo chạy được trên production.

Native query, migration Flyway viết cho PostgreSQL có thể fail trên H2, hoặc ngược lại, query chạy được trên H2 lại sai trên PostgreSQL. Testcontainers chạy đúng loại và phiên bản DB production; chi phí là vài giây khởi động, giảm được bằng singleton container và context caching. Xem Phần 7.1 và 8.

Điểm cộng: nhắc phải đặt `@AutoConfigureTestDatabase(replace = NONE)` khi dùng `@DataJpaTest` với Testcontainers.

</details>

**Q13. `@ServiceConnection` là gì?**
<details><summary>Đáp án</summary>

Từ Spring Boot 3.1, `@ServiceConnection` đánh dấu một container Testcontainers để Boot tự tạo bean `ConnectionDetails` (JDBC, Redis, Kafka, Mongo...) từ container đó, thay vì phải viết `@DynamicPropertySource`.

Khai báo container là bean trong `@TestConfiguration` thì vòng đời container gắn với context và được dùng lại khi context được cache. Kết hợp `SpringApplication.from(...).with(...)` để chạy ứng dụng ở local với container. Xem Phần 8.3.

Điểm cộng: biết `GenericContainer` cần chỉ rõ `name` (ví dụ `"redis"`) để Boot biết loại dịch vụ.

</details>

**Q14. Strict stubs trong Mockito là gì? Gặp `UnnecessaryStubbingException` thì làm gì?**
<details><summary>Đáp án</summary>

Strict stubs là chế độ mặc định của `MockitoExtension`: báo lỗi khi có stub không được dùng tới, hoặc stub với tham số không khớp lời gọi thực tế.

Gặp `UnnecessaryStubbingException` thì: xóa stub thừa (thường do copy-paste test), chuyển stub dùng chung từ `@BeforeEach` vào đúng test cần nó, hoặc dùng `lenient()` khi có lý do chính đáng. Xem Phần 4.5.

Điểm cộng: giải thích lợi ích của `PotentialStubbingProblem`: báo ngay chỗ tham số lệch thay vì để test fail ở một chỗ khó hiểu.

</details>

**Q15. Làm sao test code dùng `LocalDateTime.now()` hoặc `UUID.randomUUID()`?**
<details><summary>Đáp án</summary>

Tốt nhất là inject `Clock` (gọi `LocalDateTime.now(clock)`) và `Supplier<UUID>` hoặc một `IdGenerator`; test truyền `Clock.fixed(...)` và một supplier cố định.

Nếu không sửa được code (legacy), dùng `mockStatic` trong try-with-resources (Mockito 5 có inline mock maker mặc định). Trong Spring, khai báo một bean `Clock` để code production và test dùng chung cơ chế. Xem Phần 4.8.

Điểm cộng: nói rõ mock static là mùi thiết kế và chỉ có hiệu lực trên thread hiện tại.

</details>

**Q16. WireMock khác Mockito mock client thế nào? Khi nào dùng?**
<details><summary>Đáp án</summary>

Mockito mock interface của client nên không test được chính client; WireMock chạy HTTP server thật nên kiểm tra được toàn bộ đường đi HTTP.

Với WireMock, bạn kiểm tra được mapping JSON hai chiều, xử lý 4xx/5xx, header, timeout, retry, circuit breaker. Dùng WireMock cho integration test của tầng adapter gọi API bên ngoài; dùng Mockito mock client khi unit test tầng service phía trên. Xem Phần 9.1.

Điểm cộng: nhắc scenario của WireMock để mô phỏng "lần đầu 503, lần sau 200" khi test retry.

</details>

**Q17. Code coverage 90% có nghĩa là test tốt không?**
<details><summary>Đáp án</summary>

Không. Coverage chỉ cho biết dòng hoặc nhánh đã được **thực thi**, không cho biết nó đã được **kiểm tra**; test không có assert vẫn làm tăng coverage.

Branch coverage có ý nghĩa hơn line coverage. Mutation testing (PIT) đo chất lượng test chính xác hơn. Dùng coverage để tìm vùng chưa được test và đặt ngưỡng cho code mới, không theo đuổi 100%. Xem Phần 10.2 và 10.3.

Điểm cộng: đưa ví dụ một `if` chỉ một dòng nhưng có hai nhánh, line coverage 100% mà branch coverage 50%.

</details>

### Senior

**Q18. Test suite mất 25 phút trên CI. Bạn tối ưu thế nào?**
<details><summary>Đáp án</summary>

Đo trước để tìm thủ phạm (thường là hàng chục ApplicationContext khác nhau), rồi chuẩn hóa cấu hình để tái dùng context, chuyển test sang tầng rẻ hơn, và chạy song song.

Các bước:
1. Đo: thời gian theo class (báo cáo Surefire, Gradle build scan), log context cache hit/miss. Thủ phạm thường là nhiều context khác nhau.
2. Chuẩn hóa cấu hình test để context được tái dùng: base class, giảm `@MockitoBean` lẻ tẻ, bỏ `@DirtiesContext`.
3. Chuyển test controller/repository sang slice; logic thuần sang unit test.
4. Testcontainers singleton, image nhỏ, pre-pull; dọn bằng truncate.
5. Thay `Thread.sleep` bằng Awaitility.
6. Chạy song song: Surefire `forkCount`, JUnit parallel, chia shard trên CI; tách test chậm bằng `@Tag` (chạy unit test ở PR, chạy đầy đủ khi merge hoặc nightly).
7. Build cache và chọn test thông minh (Gradle build cache, Develocity predictive test selection nếu có).

Điểm cộng: nhấn mạnh "đo trước khi tối ưu", vì đoán mò thường sai.

</details>

**Q19. Chiến lược test cho một microservice Spring Boot gọi DB, Kafka và một REST API bên ngoài?**
<details><summary>Đáp án</summary>

Phân tầng: unit test cho domain, slice cho web và persistence, integration test với Testcontainers và WireMock cho luồng đầy đủ, contract test giữa các service, và vài E2E smoke test.

Chi tiết:
- **Unit**: domain logic, service với mock port (repository, publisher, client).
- **Slice**: `@WebMvcTest` (validation, lỗi, security), `@DataJpaTest` + Testcontainers (query, mapping, migration), `@JsonTest` (định dạng JSON).
- **Integration**: `@SpringBootTest` + Testcontainers (PostgreSQL, Kafka) + WireMock cho REST bên ngoài; kiểm tra luồng nhận request, ghi DB, publish event (consumer test với Awaitility), outbox, idempotency, retry/DLQ.
- **Contract**: Spring Cloud Contract hoặc Pact với API bên ngoài và với consumer của event.
- **Resilience**: WireMock trả timeout/5xx để kiểm tra circuit breaker, retry.
- Vài E2E smoke test trên môi trường staging.
- Phi chức năng: performance test bằng Gatling cho endpoint quan trọng; ArchUnit cho quy tắc kiến trúc.

Điểm cộng: giải thích lý do chọn tầng cho từng loại rủi ro, thay vì chỉ liệt kê công cụ.

</details>

**Q20. Test flaky (lúc pass lúc fail) — nguyên nhân thường gặp và cách xử lý?**
<details><summary>Đáp án</summary>

Nguyên nhân thường gặp là phụ thuộc thời gian, chờ bất đồng bộ bằng sleep cố định, trạng thái chia sẻ giữa các test, và phụ thuộc dịch vụ bên ngoài; cách xử lý là loại bỏ từng nguồn bất định đó.

Nguyên nhân chi tiết: `now()`, timezone, DST; `sleep` cố định cho code async; thứ tự test và trạng thái chia sẻ (static, DB không dọn, mock bean dùng chung khi chạy song song); dữ liệu ngẫu nhiên không seed; phụ thuộc mạng hoặc dịch vụ ngoài; thứ tự phần tử trong `HashMap`/`Set` hoặc query không có `ORDER BY`; port cố định; context cache giữ trạng thái.

Xử lý: inject `Clock`, dùng Awaitility, mỗi test có dữ liệu riêng, thay dịch vụ thật bằng Testcontainers/WireMock, assert không phụ thuộc thứ tự (`containsExactlyInAnyOrder`), cách ly test flaky (quarantine) và sửa gốc chứ không retry mãi.

Điểm cộng: nói rằng "retry test flaky cho xanh" là che giấu vấn đề, có khi che cả bug thật về concurrency.

</details>

**Q21. Có nên mock repository khi test service không? Hay dùng DB thật?**
<details><summary>Đáp án</summary>

Tùy service: nếu service có logic nghiệp vụ đáng kể thì unit test với mock hoặc fake repository; nếu service chủ yếu điều phối CRUD và query thì nên integration test với DB thật.

Với service chủ yếu CRUD, mock repository gần như chỉ test lại chính cái mock, giá trị thấp. Mock repository cũng không phát hiện được lỗi transaction, lazy loading, constraint. Câu trả lời tốt là kết hợp: fake in-memory cho domain, Testcontainers cho tầng persistence, và không mock những thứ không sở hữu như `EntityManager`, `JdbcTemplate`.

Điểm cộng: nhắc nguyên tắc "Don't mock what you don't own".

</details>

**Q22. Bạn test Spring Security thế nào?**
<details><summary>Đáp án</summary>

Dùng `@WebMvcTest` kèm cấu hình security thật, các công cụ của `spring-security-test` để giả lập user và token, và luôn test cả các trường hợp bị từ chối.

Chi tiết:
- `@WebMvcTest` + `@Import(SecurityConfig.class)` để dùng cấu hình thật.
- `spring-security-test`: `@WithMockUser(roles=...)`, `@WithUserDetails`, `@WithSecurityContext` tự viết; request post processor `jwt()`, `oauth2Login()`, `csrf()`, `httpBasic()`.
- Trường hợp âm: không token trả 401, sai role trả 403, truy cập tài nguyên của user khác trả 403 hoặc 404 (lỗi IDOR).
- Method security: test service với `@WithMockUser` trong `@SpringBootTest` hoặc slice có bật method security.
- Integration: dùng Keycloak Testcontainer (thư viện `dasniko/testcontainers-keycloak`) nếu cần token thật.

Điểm cộng: nhấn mạnh test IDOR, vì đây là lỗ hổng phổ biến mà test chỉ kiểm tra role thường bỏ sót.

</details>

**Q23. Test một `@KafkaListener` hoặc code `@Async` thế nào?**
<details><summary>Đáp án</summary>

Dùng Kafka thật qua Testcontainers, gửi message bằng `KafkaTemplate`, rồi chờ hiệu ứng bằng Awaitility; không dùng `Thread.sleep` và không bọc test trong `@Transactional`.

Chi tiết: Testcontainers Kafka + `@ServiceConnection`; chờ bản ghi DB hoặc lời gọi mock bằng `await().atMost(...).untilAsserted(...)`. Không dùng `@Transactional` vì listener chạy trên thread khác. Với `@Async`, unit test có thể cấu hình executor đồng bộ (`SyncTaskExecutor`), nhưng integration test nên giữ async thật và dùng Awaitility. Kiểm tra cả trường hợp lỗi: retry, DLT, idempotency khi message bị gửi lại.

Điểm cộng: chủ động test kịch bản message trùng để kiểm chứng consumer idempotent.

</details>

**Q24. TDD có thực sự đáng không? Bạn áp dụng thế nào?**
<details><summary>Đáp án</summary>

Câu trả lời cân bằng: TDD rất hiệu quả cho domain logic, bug fix và thuật toán có quy tắc rõ, nhưng ít hiệu quả cho code khám phá, UI và glue code với framework.

Cách tôi áp dụng: viết test trước cho rule nghiệp vụ và cho bug (test tái hiện bug trước khi sửa); với phần tích hợp thì viết integration test sớm theo kiểu outside-in; luôn refactor khi test đang xanh. Giá trị lớn nhất của TDD là thiết kế (phụ thuộc rõ ràng, class nhỏ) và vòng phản hồi nhanh. Xem Phần 10.1.

Điểm cộng: nhắc hai trường phái classicist và mockist cùng trade-off của chúng.

</details>

**Q25. Mutation testing là gì? Bạn đưa vào pipeline thế nào?**
<details><summary>Đáp án</summary>

Mutation testing tự động tạo các đột biến nhỏ trong code rồi chạy test xem có bắt được không; mutant sống sót chỉ ra chỗ test yếu. Công cụ cho Java là PIT.

Vì chậm, tôi đưa vào pipeline theo cách: giới hạn ở package domain, chạy incremental hoặc theo diff (PIT có tính năng history/incremental analysis và plugin cho PR), hoặc chạy nightly; dùng mutation score làm chỉ số tham khảo cho code quan trọng, không làm gate cứng cho toàn bộ dự án. Xem Phần 10.3.

Điểm cộng: đưa ví dụ cụ thể như đổi `>=` thành `>` mà test vẫn xanh, cho thấy thiếu test biên.

</details>

---

## Bẫy thường gặp & câu hỏi follow-up

1. **Trộn import JUnit 4 và Jupiter.**
   - (a) Sai: dùng `org.junit.Test` cùng `@BeforeEach` của Jupiter.
   - (b) Vì sao sai: engine Jupiter không chạy `org.junit.Test`, hoặc `@BeforeEach` bị bỏ qua, test lặng lẽ không chạy hoặc chạy sai.
   - (c) Đúng: chỉ dùng `org.junit.jupiter.api.*`; nếu còn test JUnit 4 thì thêm Vintage engine có chủ đích.

2. **`when(spy.method())`.**
   - (a) Sai: stub spy bằng `when(...)` như mock.
   - (b) Vì sao sai: method thật bị gọi trước, gây side effect hoặc exception.
   - (c) Đúng: `doReturn(...).when(spy).method()`.

3. **Trộn matcher và giá trị thô.**
   - (a) Sai: `when(client.charge("u1", any()))`.
   - (b) Vì sao sai: Mockito không ghép được matcher với tham số, ném `InvalidUseOfMatchersException`.
   - (c) Đúng: `when(client.charge(eq("u1"), any()))`.

4. **`@InjectMocks` inject thất bại im lặng.**
   - (a) Sai: tin rằng `@InjectMocks` luôn inject được.
   - (b) Vì sao sai: không có constructor phù hợp thì field là `null`, test ném `NullPointerException` khó hiểu.
   - (c) Đúng: dùng constructor injection và tự `new` class cần test với các mock.

5. **Mock kiểu mình không sở hữu.**
   - (a) Sai: mock `RestTemplate`, `EntityManager` để test.
   - (b) Vì sao sai: bạn đang đoán hành vi của thư viện; đoán sai thì test xanh mà production đỏ.
   - (c) Đúng: bọc trong adapter rồi mock adapter, hoặc integration test bằng WireMock/Testcontainers.

6. **Chỉ verify mà không assert kết quả, hoặc verify quá chi tiết.**
   - (a) Sai: mọi test kết thúc bằng một loạt `verify` và `verifyNoMoreInteractions`.
   - (b) Vì sao sai: test gắn chặt vào cách cài đặt, refactor là vỡ dù hành vi không đổi.
   - (c) Đúng: ưu tiên assert kết quả; chỉ verify khi tương tác chính là hành vi (gửi email, gọi thanh toán, publish event).

7. **`@Transactional` trên test che lỗi.**
   - (a) Sai: "Test repository pass, chắc chắn đúng."
   - (b) Vì sao sai: không flush, cache L1, lazy loading luôn thành công, after-commit không chạy.
   - (c) Đúng: `saveAndFlush` + `clear`, và hiểu rõ những gì `@Transactional` của test che đi.

8. **`@SpringBootTest` cho mọi thứ.**
   - (a) Sai: mọi test đều dùng `@SpringBootTest` "cho chắc".
   - (b) Vì sao sai: chậm, và mỗi biến thể cấu hình tạo context mới. Follow-up thường là về context caching.
   - (c) Đúng: unit test cho logic, slice cho từng tầng, `@SpringBootTest` cho vài luồng tích hợp, với cấu hình chuẩn hóa để tái dùng context.

9. **Đặt `@EnableJpaRepositories` trên class main.**
   - (a) Sai: gom mọi `@EnableXxx` lên class `@SpringBootApplication`.
   - (b) Vì sao sai: slice luôn nạp class main, nên `@WebMvcTest` đòi repository và DataSource.
   - (c) Đúng: tách các `@EnableXxx` sang class `@Configuration` riêng.

10. **Vẫn dùng `@MockBean` ở Boot 3.4+.**
    - (a) Sai: tiếp tục dùng `@MockBean` cho code mới.
    - (b) Vì sao sai: vẫn chạy nhưng đã deprecated và bị loại bỏ ở Boot 4.
    - (c) Đúng: chuyển sang `@MockitoBean`/`@MockitoSpyBean`, lưu ý không dùng được trong `@Configuration`.

11. **`Thread.sleep` trong test async.**
    - (a) Sai: `Thread.sleep(3000)` rồi kiểm tra.
    - (b) Vì sao sai: máy nhanh thì phí thời gian, máy CI chậm thì không đủ, test flaky.
    - (c) Đúng: Awaitility `await().atMost(...).untilAsserted(...)`.

12. **Dùng H2 "cho nhanh" thay vì DB thật.**
    - (a) Sai: "H2 nhanh hơn, test repository bằng H2 là đủ."
    - (b) Vì sao sai: khác dialect, kiểu dữ liệu, hàm; test pass trên H2 không đảm bảo production.
    - (c) Đúng: Testcontainers với đúng DB và phiên bản production.

13. **Theo đuổi 100% coverage.**
    - (a) Sai: đặt gate 100% coverage.
    - (b) Vì sao sai: dẫn tới test vô nghĩa cho getter/setter, và coverage không đo được chất lượng assert.
    - (c) Đúng: ngưỡng vừa phải cho code mới, kết hợp mutation testing cho phần quan trọng.

14. **`assertEquals(actual, expected)` đảo tham số.**
    - (a) Sai: đặt giá trị thực tế trước.
    - (b) Vì sao sai: khi fail, thông báo "expected X but was Y" bị ngược, gây hiểu nhầm.
    - (c) Đúng: expected trước, actual sau; hoặc dùng AssertJ `assertThat(actual).isEqualTo(expected)` để tránh nhầm.

15. **`assertThat(x)` không gọi phép kiểm tra.**
    - (a) Sai: viết `assertThat(result);`.
    - (b) Vì sao sai: không kiểm tra gì, test luôn pass.
    - (c) Đúng: luôn nối một phép kiểm tra; bật static analysis để bắt lỗi này.

16. **Follow-up: "MockMvc có đi qua Spring Security filter không?"**
    - (a) Sai: "Không, MockMvc chỉ gọi controller."
    - (b) Vì sao sai: `@WebMvcTest` và `@AutoConfigureMockMvc` thêm security filter chain vào MockMvc.
    - (c) Đúng: có đi qua, trừ khi đặt `addFilters = false`.

17. **Follow-up: "Test với RANDOM_PORT và MockMvc khác nhau thế nào về transaction và thread?"**
    - (a) Sai: "Như nhau, đều rollback sau test."
    - (b) Vì sao sai: với `RANDOM_PORT`, request chạy trên thread của Tomcat, có transaction riêng và commit thật.
    - (c) Đúng: MockMvc chạy trên thread của test nên nằm trong transaction của test và được rollback; `RANDOM_PORT` thì không, phải tự dọn dữ liệu (xem Phần 7.2).

---

## Bài tập thực hành

1. **JUnit 5 cơ bản**: viết `PriceCalculator` với giảm giá theo số lượng và coupon; viết test dùng `@ParameterizedTest` (`@CsvSource`, `@MethodSource`), `@Nested`, `assertAll`, AssertJ `usingRecursiveComparison`.
2. **Mockito**: viết `OrderService` phụ thuộc `OrderRepository`, `PaymentClient`, `EventPublisher`, `Clock`. Viết unit test: happy path, payment fail, captor kiểm tra entity được lưu, `inOrder`, `Clock.fixed`. Cố ý để một stub thừa và đọc `UnnecessaryStubbingException`.
3. **Slice tests**: `@WebMvcTest` cho controller với validation + `@ControllerAdvice` + security (`@WithMockUser`, `jwt()`); thử cả `MockMvc` và `MockMvcTester`. `@JsonTest` kiểm tra định dạng `Instant`, `BigDecimal`.
4. **Testcontainers + @ServiceConnection**: `@DataJpaTest` với PostgreSQL container và Flyway migration; viết một test cố ý thiếu `flush()` để thấy constraint không bị kiểm tra, sau đó sửa. Tạo `TestApplication` để chạy app ở local với container.
5. **WireMock**: test `PaymentClient` (dùng `RestClient`) với các kịch bản 200, 400, 503 rồi 200 (retry), và timeout (Resilience4j).
6. **Coverage & mutation**: thêm JaCoCo với ngưỡng branch 70% và PIT cho package domain; tìm một mutant sống sót và viết test để giết nó.

---

## Tài liệu tham khảo

- JUnit User Guide – https://junit.org/
- Mockito – https://site.mockito.org/ và Javadoc `org.mockito.Mockito`
- AssertJ – https://assertj.github.io/doc/
- Spring Framework Reference – Testing – https://docs.spring.io/spring-framework/reference/testing.html
- Spring Boot Reference – Testing – https://docs.spring.io/spring-boot/reference/testing/
- Spring Security Reference – Testing – https://docs.spring.io/spring-security/reference/
- Testcontainers – https://testcontainers.com/ và https://java.testcontainers.org/
- WireMock – https://wiremock.org/
- Spring Cloud Contract – https://spring.io/projects/spring-cloud-contract ; Pact – https://docs.pact.io/
- JaCoCo – https://www.jacoco.org/ ; PIT – https://pitest.org/
- Awaitility – https://github.com/awaitility/awaitility ; ArchUnit – https://www.archunit.org/
- Kent Beck, *Test-Driven Development: By Example*; Gerard Meszaros, *xUnit Test Patterns*; Vladimir Khorikov, *Unit Testing Principles, Practices, and Patterns*
- xUnit/Moq (đối chiếu) – https://xunit.net/ , https://github.com/devlooped/moq
