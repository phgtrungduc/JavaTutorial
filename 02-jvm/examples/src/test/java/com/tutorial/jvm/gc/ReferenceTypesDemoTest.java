package com.tutorial.jvm.gc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.lang.management.ManagementFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Weak reference / WeakHashMap bị dọn sau GC.
 * System.gc() chỉ là gợi ý; với HotSpot mặc định nó chạy full GC nên test ổn định. Nếu JVM chạy với
 * -XX:+DisableExplicitGC thì test tự bỏ qua thay vì fail.
 */
class ReferenceTypesDemoTest {

    @BeforeEach
    void skipIfExplicitGcDisabled() {
        assumeFalse(ManagementFactory.getRuntimeMXBean().getInputArguments().contains("-XX:+DisableExplicitGC"));
    }

    @Test
    void weakReference_biDonSauGc() {
        assertThat(ReferenceTypesDemo.weakReferenceClearedAfterGc()).isTrue();
    }

    @Test
    void weakHashMap_tuXoaEntryKhiKeyKhongConStrongReference() {
        assertThat(ReferenceTypesDemo.weakHashMapEntryRemovedAfterGc()).isTrue();
    }
}
