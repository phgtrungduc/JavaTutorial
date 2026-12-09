package com.tutorial.testing.junit;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Lifecycle JUnit 5: mỗi test method chạy trên MỘT INSTANCE MỚI của class test (mặc định {@code PER_METHOD}).
 *
 * <p>Xem {@code 10-testing/01-testing-junit-mockito-spring.md}, Phần 2 (mục 2.3).
 *
 * <p><b>Cách chạy:</b> {@code mvn -q -f 10-testing/examples/pom.xml test -Dtest=JUnitLifecycleTest}
 *
 * <p><b>Kết quả mong đợi</b> (console):
 * <pre>
 * [LIFECYCLE] @BeforeAll (static, chưa có instance nào)
 * [LIFECYCLE] constructor -> instance #1
 * [LIFECYCLE] @BeforeEach trên instance #1
 * [LIFECYCLE] test a: field counter = 1
 * [LIFECYCLE] @AfterEach
 * [LIFECYCLE] constructor -> instance #2
 * ...
 * [LIFECYCLE] @AfterAll: đã tạo 2 instance cho 2 test
 * </pre>
 * Field {@code counter} luôn bằng 1 trong mỗi test: không có trạng thái nào rò rỉ giữa các test (chữ I trong FIRST).
 *
 * <p><b>Thử chọc ngoáy:</b>
 * <ol>
 *   <li>Thêm {@code @TestInstance(TestInstance.Lifecycle.PER_CLASS)} lên class: chỉ còn 1 instance, test b thấy
 *       {@code counter = 2} và fail. {@code @BeforeAll} khi đó cũng không cần {@code static} nữa.</li>
 *   <li>Bỏ {@code static} ở {@code beforeAll()} (khi không có PER_CLASS): JUnit báo lỗi cấu hình ngay.</li>
 *   <li>Bỏ {@code @TestMethodOrder}: thứ tự a/b vẫn xác định nhưng không đảm bảo theo thứ tự trong file. Test phụ thuộc
 *       thứ tự là mùi xấu.</li>
 * </ol>
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)   // chỉ để log in ra dễ đọc; test KHÔNG nên phụ thuộc thứ tự
class JUnitLifecycleTest {

    private static final List<Integer> instances = new ArrayList<>();
    private final int instanceNo;
    private int counter = 0;

    JUnitLifecycleTest() {
        instances.add(System.identityHashCode(this));
        instanceNo = instances.size();
        System.out.println("[LIFECYCLE] constructor -> instance #" + instanceNo);
    }

    @BeforeAll
    static void beforeAll() { System.out.println("[LIFECYCLE] @BeforeAll (static, chưa có instance nào)"); }

    @BeforeEach
    void beforeEach() {
        counter++;
        System.out.println("[LIFECYCLE] @BeforeEach trên instance #" + instanceNo);
    }

    @Test @Order(1)
    void a() {
        System.out.println("[LIFECYCLE] test a: field counter = " + counter);
        assertThat(counter).isEqualTo(1);
    }

    @Test @Order(2)
    void b() {
        System.out.println("[LIFECYCLE] test b: field counter = " + counter);
        assertThat(counter).isEqualTo(1);   // vẫn 1: instance mới, field mới
    }

    @AfterEach
    void afterEach() { System.out.println("[LIFECYCLE] @AfterEach"); }

    @AfterAll
    static void afterAll() {
        System.out.println("[LIFECYCLE] @AfterAll: đã tạo " + instances.size() + " instance cho 2 test");
        assertThat(instances).hasSize(2).doesNotHaveDuplicates();
    }
}
