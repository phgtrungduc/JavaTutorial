package com.tutorial.design.systemdesign;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

class ConsistentHashRingTest {

    private final List<String> keys = IntStream.range(0, 20_000).mapToObj(i -> "ACC-" + i).toList();

    @Test
    void cungKey_luonVeCungNode() {
        ConsistentHashRing ring = new ConsistentHashRing(List.of("A", "B", "C"), 150);
        assertThat(ring.nodeFor("ACC-42")).isEqualTo(ring.nodeFor("ACC-42"));
    }

    @Test
    void phanBoKhaDeu_voiVirtualNodes() {
        ConsistentHashRing ring = new ConsistentHashRing(List.of("A", "B", "C"), 150);
        Map<String, Integer> load = new HashMap<>();
        keys.forEach(k -> load.merge(ring.nodeFor(k), 1, Integer::sum));
        assertThat(load.values()).allSatisfy(n -> assertThat(n).isBetween(5_000, 8_500)); // lý tưởng ~6.667
    }

    @Test
    void themNode_chiDiChuyenKhoangMotPhanN_keyCuaNodeKhacKhongNhayLungTung() {
        ConsistentHashRing ring = new ConsistentHashRing(List.of("A", "B", "C"), 150);
        Map<String, String> before = new HashMap<>();
        keys.forEach(k -> before.put(k, ring.nodeFor(k)));
        ring.addNode("D");
        long moved = 0;
        for (String k : keys) {
            String now = ring.nodeFor(k);
            if (!now.equals(before.get(k))) {
                moved++;
                assertThat(now).isEqualTo("D");    // key chỉ có thể chuyển SANG node mới
            }
        }
        assertThat(moved * 1.0 / keys.size()).isBetween(0.15, 0.35);
    }

    @Test
    void xoaNode_chiKeyCuaNodeDoDiChuyen() {
        ConsistentHashRing ring = new ConsistentHashRing(List.of("A", "B", "C"), 150);
        Map<String, String> before = new HashMap<>();
        keys.forEach(k -> before.put(k, ring.nodeFor(k)));
        ring.removeNode("B");
        for (String k : keys) {
            if (!before.get(k).equals("B")) assertThat(ring.nodeFor(k)).isEqualTo(before.get(k));
            else assertThat(ring.nodeFor(k)).isNotEqualTo("B");
        }
    }
}
