package com.tutorial.design.systemdesign;

import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SnowflakeIdGeneratorTest {

    private final long t0 = SnowflakeIdGenerator.CUSTOM_EPOCH + 1_000_000;

    @Test
    void giaiMaNguocDungThoiDiemWorkerSequence() {
        AtomicLong clock = new AtomicLong(t0);
        SnowflakeIdGenerator gen = new SnowflakeIdGenerator(42, clock::get);
        gen.nextId();
        long id = gen.nextId();                       // cùng ms → sequence = 1
        SnowflakeIdGenerator.Parts p = SnowflakeIdGenerator.decode(id);
        assertThat(p.time().toEpochMilli()).isEqualTo(t0);
        assertThat(p.workerId()).isEqualTo(42);
        assertThat(p.sequence()).isEqualTo(1);
    }

    @Test
    void idTangDanTheoThoiGian() {
        AtomicLong clock = new AtomicLong(t0);
        SnowflakeIdGenerator gen = new SnowflakeIdGenerator(1, clock::get);
        long a = gen.nextId();
        clock.incrementAndGet();
        long b = gen.nextId();
        assertThat(b).isGreaterThan(a);
    }

    @Test
    void hetSequenceTrongMotMs_choSangMsKeTiep() {
        AtomicLong clock = new AtomicLong(t0);
        AtomicLong calls = new AtomicLong();
        // Đồng hồ giả: sau 5000 lần đọc thì nhích sang ms kế tiếp
        SnowflakeIdGenerator gen = new SnowflakeIdGenerator(1, () -> calls.incrementAndGet() > 5_000 ? t0 + 1 : t0);
        long last = 0;
        for (int i = 0; i < 4_097; i++) last = gen.nextId();   // ID thứ 4097 không còn sequence trong ms t0
        assertThat(SnowflakeIdGenerator.decode(last).time().toEpochMilli()).isEqualTo(t0 + 1);
        assertThat(SnowflakeIdGenerator.decode(last).sequence()).isZero();
    }

    @Test
    void dongHoChayLui_tuChoiSinhId() {
        AtomicLong clock = new AtomicLong(t0);
        SnowflakeIdGenerator gen = new SnowflakeIdGenerator(1, clock::get);
        gen.nextId();
        clock.addAndGet(-5);
        assertThatThrownBy(gen::nextId).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void nhieuThread_khongTrung() {
        SnowflakeIdGenerator gen = new SnowflakeIdGenerator(3);
        Set<Long> ids = ConcurrentHashMap.newKeySet();
        try (ExecutorService pool = Executors.newFixedThreadPool(8)) {
            for (int t = 0; t < 8; t++) pool.submit(() -> { for (int i = 0; i < 20_000; i++) ids.add(gen.nextId()); });
        }
        assertThat(ids).hasSize(160_000);
    }
}
