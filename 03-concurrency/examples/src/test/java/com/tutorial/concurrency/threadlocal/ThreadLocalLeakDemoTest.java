package com.tutorial.concurrency.threadlocal;

import org.junit.jupiter.api.Test;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.assertThat;

class ThreadLocalLeakDemoTest {

    @Test
    void quenRemove_requestSauTrenCungThread_thayTaiKhoanCuaRequestTruoc() throws Exception {
        try (ExecutorService pool = Executors.newSingleThreadExecutor()) {
            pool.submit(() -> ThreadLocalLeakDemo.handleLoggedInLeaky("ACC-A")).get();
            String seen = pool.submit(ThreadLocalLeakDemo.UserContext::get).get();
            assertThat(seen).isEqualTo("ACC-A");   // hành vi SAI được assert có chủ đích
        }
    }

    @Test
    void removeTrongFinally_requestSauKhongThayGi() throws Exception {
        try (ExecutorService pool = Executors.newSingleThreadExecutor()) {
            pool.submit(() -> ThreadLocalLeakDemo.handleLoggedInSafe("ACC-A")).get();
            String seen = pool.submit(ThreadLocalLeakDemo.UserContext::get).get();
            assertThat(seen).isNull();
        }
    }
}
