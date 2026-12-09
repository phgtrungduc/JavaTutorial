package com.tutorial.jvm.classloading;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Khóa lại thứ tự khởi tạo class và hành vi của classloader.
 * Mỗi kịch bản trong {@link ClassInitOrderDemo} dùng bộ class riêng và chỉ được gọi MỘT lần trong JVM test
 * (static init chạy đúng một lần), nên mỗi test ứng với đúng một kịch bản.
 */
class ClassLoadingDemoTest {

    @Test
    void passiveUse_chiInitClassKhaiBaoField_khongInitChild() {
        List<String> events = ClassInitOrderDemo.passiveUse();

        assertThat(events).contains("Parent init").doesNotContain("Child init");
        assertThat(events.indexOf("Parent init")).isLessThan(events.indexOf("value=10"));
    }

    @Test
    void new_staticChayMotLan_chaTruocCon() {
        List<String> events = ClassInitOrderDemo.fullInitOrder();

        assertThat(events.subList(0, 7)).containsExactly(
                "Base: static block", "LimitOrder: static block",
                "Base: field", "Base: instance block", "Base: constructor",
                "LimitOrder: field", "LimitOrder: constructor");
        assertThat(events).filteredOn(e -> e.contains("static")).hasSize(2); // lần new thứ hai không chạy lại static
    }

    @Test
    void holderIdiom_instanceChiTaoKhiGetInstance() {
        assertThat(ClassInitOrderDemo.holderIdiom()).containsExactly(
                "PriceCache: class init",
                "PriceCache.warmUp() — chưa đụng Holder",
                "PriceCache: tạo INSTANCE",
                "cùng instance? true");
    }

    @Test
    void staticInitLoi_lanDauExceptionInInitializerError_lanSauNoClassDefFoundError() {
        List<String> events = ClassInitOrderDemo.brokenStaticInit();

        assertThat(events.get(0)).startsWith("lần 1: ExceptionInInitializerError").contains("NumberFormatException");
        assertThat(events.get(1)).startsWith("lần 2: NoClassDefFoundError").contains("Could not initialize class");
    }

    @Test
    void parentDelegation_loaderChuanTraVeDungClassCu() throws Exception {
        assertThat(ClassLoaderHierarchyDemo.loadViaStandard()).isSameAs(ClassLoaderHierarchyDemo.PricingPlugin.class);
    }

    @Test
    void childFirst_cungTenNhungKhacClass_castThatBai() throws Exception {
        Class<?> isolated = ClassLoaderHierarchyDemo.loadViaChildFirst();

        assertThat(isolated.getName()).isEqualTo(ClassLoaderHierarchyDemo.PricingPlugin.class.getName());
        assertThat(isolated).isNotSameAs(ClassLoaderHierarchyDemo.PricingPlugin.class);
        assertThat(ClassLoaderHierarchyDemo.PricingPlugin.class.isInstance(isolated.getDeclaredConstructor().newInstance()))
                .isFalse();
    }

    @Test
    void bootstrapLoader_laNull() {
        assertThat(String.class.getClassLoader()).isNull();
    }
}
