package com.tutorial.javacore.oop;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * Khóa lại các hành vi "sai mà đúng như mong đợi" của {@link EqualsHashCodeDemo}.
 * Thử: thêm hashCode() vào BrokenTicker rồi chạy lại — test đầu tiên sẽ FAIL, chứng tỏ bug đã được sửa.
 */
class EqualsHashCodeDemoTest {

    @Test
    void thieuHashCode_hashSetKhongTimThayObjectBangNhau() {
        assertThat(new EqualsHashCodeDemo.BrokenTicker("VNM")).isEqualTo(new EqualsHashCodeDemo.BrokenTicker("VNM"));
        assertThat(EqualsHashCodeDemo.brokenSetContains()).isFalse();
    }

    @Test
    void duEqualsVaHashCode_hashSetTimThay() {
        assertThat(EqualsHashCodeDemo.goodSetContains()).isTrue();
    }

    @Test
    void keyMutableBiDoi_getTraNullNhungEntryVanNamTrongMap() {
        var key = new EqualsHashCodeDemo.MutableOrderKey("ACC001", "VNM");
        Map<EqualsHashCodeDemo.MutableOrderKey, Long> map = EqualsHashCodeDemo.mapWithMutatedKey(key);

        assertThat(map.get(key)).isNull();
        assertThat(map).hasSize(1);
        assertThat(map.keySet().iterator().next()).isSameAs(key);
    }
}
