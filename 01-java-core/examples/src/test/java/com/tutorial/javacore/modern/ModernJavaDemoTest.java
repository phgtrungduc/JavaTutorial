package com.tutorial.javacore.modern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.tutorial.javacore.modern.SealedPatternMatchingDemo.LimitOrder;
import com.tutorial.javacore.modern.SealedPatternMatchingDemo.MarketOrder;
import com.tutorial.javacore.modern.SealedPatternMatchingDemo.Session;
import com.tutorial.javacore.modern.SealedPatternMatchingDemo.SessionOrder;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Test cho Collectors, Optional và sealed + pattern matching. */
class ModernJavaDemoTest {

    @Test
    void groupingBy_tongKhoiLuongTheoMa() {
        assertThat(CollectorsDemo.totalQtyBySymbol(CollectorsDemo.FILLS))
                .containsEntry("VNM", 600L).containsEntry("FPT", 300L).containsEntry("HPG", 1000L);
    }

    @Test
    void groupingByVoiTreeMap_keyDuocSapXep() {
        assertThat(CollectorsDemo.idsBySymbol(CollectorsDemo.FILLS).keySet()).containsExactly("FPT", "HPG", "VNM");
    }

    @Test
    void toMapKhongMerge_nemKhiTrungKey() {
        assertThatThrownBy(() -> CollectorsDemo.lastPriceNoMerge(CollectorsDemo.FILLS))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("Duplicate key VNM");
        assertThat(CollectorsDemo.lastPriceBySymbol(CollectorsDemo.FILLS).get("VNM")).isEqualByComparingTo("70100");
    }

    @Test
    void orElse_luonTinhDoiSo_orElseGet_thiKhong() {
        assertThat(OptionalDemo.coreCallsWithOrElse("ACC001")).isEqualTo(1);
        assertThat(OptionalDemo.coreCallsWithOrElseGet("ACC001")).isZero();
        assertThat(OptionalDemo.coreCallsWithOrElseGet("ACC999")).isEqualTo(1);
    }

    @Test
    void patternMatchingSwitch_chonDungNhanhKeCaGuard() {
        List<String> described = List.of(
                        new LimitOrder("VNM", 100, new BigDecimal("70000")),
                        new LimitOrder("HPG", 20_000, new BigDecimal("27000")),
                        new MarketOrder("FPT", 200),
                        new SessionOrder("SSI", 500, Session.ATO))
                .stream().map(SealedPatternMatchingDemo::describe).toList();

        assertThat(described).containsExactly(
                "LO VNM 100@70000", "LO LỚN HPG 20000@27000 (cần duyệt tay)", "MP FPT 200", "ATO SSI 500");
    }

    @Test
    void compactConstructor_chanKhoiLuongKhongHopLe() {
        assertThatThrownBy(() -> new LimitOrder("VNM", 0, BigDecimal.ONE)).isInstanceOf(IllegalArgumentException.class);
    }
}
