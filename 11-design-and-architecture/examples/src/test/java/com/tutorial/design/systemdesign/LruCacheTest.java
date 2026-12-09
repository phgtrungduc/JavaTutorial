package com.tutorial.design.systemdesign;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class LruCacheTest {

    @Test
    void loaiPhanTuLauNhatChuaDung_khongPhaiPhanTuChenDauTien() {
        LruCache<String, Integer> cache = new LruCache<>(3);
        cache.put("FPT", 1);
        cache.put("VNM", 2);
        cache.put("HPG", 3);
        cache.get("FPT");
        cache.put("MWG", 4);
        assertThat(cache.keySet()).containsExactly("HPG", "FPT", "MWG");
        assertThat(cache).doesNotContainKey("VNM");
    }

    @Test
    void khongVuotKichThuoc() {
        LruCache<Integer, Integer> cache = new LruCache<>(100);
        for (int i = 0; i < 1_000; i++) cache.put(i, i);
        assertThat(cache).hasSize(100).containsKey(999).doesNotContainKey(0);
    }
}
