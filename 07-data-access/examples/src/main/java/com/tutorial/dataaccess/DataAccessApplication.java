package com.tutorial.dataaccess;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Lớp khởi động của module 07. Bản thân nó không làm gì: toàn bộ ví dụ nằm trong các test
 * {@code src/test/java/com/tutorial/dataaccess/*Test.java}, mỗi test class một chủ đề.
 *
 * <p>Vì sao cần lớp này? {@code @DataJpaTest} tìm ngược lên package cha để lấy
 * {@code @SpringBootConfiguration}; nhờ đó nó biết quét entity/repository ở package nào.
 *
 * <p>Chạy toàn bộ: {@code mvn -q -f 07-data-access/examples/pom.xml test}.
 * Một chủ đề: {@code mvn -q -f 07-data-access/examples/pom.xml test -Dtest=NPlusOneTest}.
 */
@SpringBootApplication
public class DataAccessApplication {

    public static void main(String[] args) {
        SpringApplication.run(DataAccessApplication.class, args);
    }
}
