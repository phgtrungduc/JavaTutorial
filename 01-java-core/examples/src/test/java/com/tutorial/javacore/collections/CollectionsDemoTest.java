package com.tutorial.javacore.collections;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.tutorial.javacore.collections.FailFastIteratorDemo.Order;
import java.util.ConcurrentModificationException;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Test cho các demo collections: fail-fast iterator, LRU cache, cách HashMap tính bucket. */
class CollectionsDemoTest {

    private static final List<Order> ORDERS = List.of(
            new Order("O1", "NEW"), new Order("O2", "CANCELLED"), new Order("O3", "NEW"), new Order("O4", "FILLED"));

    @Test
    void removeTrongForEach_nemConcurrentModificationException() {
        assertThatThrownBy(() -> FailFastIteratorDemo.removeInForEach(ORDERS))
                .isInstanceOf(ConcurrentModificationException.class);
    }

    @Test
    void xoaPhanTuApChot_khongNemCmeNhungBoSotPhanTuCuoi() {
        List<Order> tricky = List.of(new Order("O1", "NEW"), new Order("O3", "CANCELLED"), new Order("O4", "CANCELLED"));

        List<Order> result = FailFastIteratorDemo.removeInForEach(tricky);

        // fail-fast chỉ là best-effort: không có exception, nhưng O4 (CANCELLED) lọt lưới
        assertThat(result).extracting(Order::id).containsExactly("O1", "O4");
    }

    @Test
    void iteratorRemoveVaRemoveIf_xoaDung() {
        assertThat(FailFastIteratorDemo.removeWithIterator(ORDERS)).extracting(Order::id).containsExactly("O1", "O3", "O4");
        assertThat(FailFastIteratorDemo.removeWithRemoveIf(ORDERS)).extracting(Order::id).containsExactly("O1", "O3", "O4");
    }

    @Test
    void lruCache_loaiEntryLauNhatKhongDung() {
        var cache = new LruCacheDemo.LruCache<String, Long>(3);
        cache.put("VNM", 1L);
        cache.put("FPT", 2L);
        cache.put("HPG", 3L);
        cache.get("VNM");
        cache.put("SSI", 4L);

        assertThat(cache.keySet()).containsExactly("HPG", "VNM", "SSI");
    }

    @Test
    void haiChuoiCungHashCode_roiVaoCungBucket() {
        assertThat("Aa".hashCode()).isEqualTo("BB".hashCode());
        assertThat(HashMapInternalsDemo.bucketIndex("Aa", 16)).isEqualTo(HashMapInternalsDemo.bucketIndex("BB", 16));
    }
}
