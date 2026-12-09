package com.tutorial.advanced.cache;

import com.tutorial.advanced.cache.CqrsReadModelDemo.NaiveProjector;
import com.tutorial.advanced.cache.CqrsReadModelDemo.OrderView;
import com.tutorial.advanced.cache.CqrsReadModelDemo.VersionedProjector;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Xem 07-du-lieu-phan-tan-cache-cqrs.md, Phần 1.4, 2, 3.4, 4.2, 4.5, 5.2. */
class CacheAndCqrsTest {

    @Test
    void cacheAside_readerChamSetSauKhiWriterXoa_cacheGiuGiaCu() throws Exception {
        assertThat(CacheAsideRaceDemo.run(false).price()).isEqualTo(100);   // DB đã là 80 — cache STALE
    }

    @Test
    void putIfNewerTheoVersion_readerChamBiTuChoi_cacheDung() throws Exception {
        var v = CacheAsideRaceDemo.run(true);
        assertThat(v.price()).isEqualTo(80);
        assertThat(v.version()).isEqualTo(2);
    }

    @Test
    void cacheAsideNgayTho_100RequestCungMiss_100LanTruyVanDb() throws Exception {
        assertThat(CacheStampedeSingleFlightDemo.run(false, 100)).isEqualTo(100);
    }

    @Test
    void singleFlight_100RequestCungMiss_chiMotLanTruyVanDb() throws Exception {
        assertThat(CacheStampedeSingleFlightDemo.run(true, 100)).isEqualTo(1);
    }

    @Test
    void projectorNgayTho_eventTrungVaDenMuon_readModelSai() {
        NaiveProjector p = new NaiveProjector();
        CqrsReadModelDemo.badlyOrderedStream().forEach(p::apply);
        OrderView v = p.views.get("ORD-1");
        assertThat(v.status()).isEqualTo("PARTIALLY_FILLED");
        assertThat(v.filledQty()).isEqualTo(500);
    }

    @Test
    void projectorTheoVersion_boQuaEventTrungVaDenMuon() {
        VersionedProjector p = new VersionedProjector();
        CqrsReadModelDemo.badlyOrderedStream().forEach(p::apply);
        assertThat(p.views.get("ORD-1")).isEqualTo(new OrderView("ORD-1", 3, "FILLED", 300));
        assertThat(p.skipped).isEqualTo(2);
    }

    @Test
    void readYourWrites_readModelTre_coVersionTokenThiFallbackWriteSide() {
        Map<String, OrderView> write = Map.of("ORD-2", new OrderView("ORD-2", 1, "PENDING", 0));
        Map<String, OrderView> lagging = new HashMap<>();
        assertThat(CqrsReadModelDemo.query(lagging, write, "ORD-2", null)).isNull();
        assertThat(CqrsReadModelDemo.query(lagging, write, "ORD-2", 1L)).isNotNull();
    }
}
