package com.tutorial.design.patterns.behavioral;

import com.tutorial.design.patterns.behavioral.PreTradeCheckChainDemo.CheckResult;
import com.tutorial.design.patterns.behavioral.PreTradeCheckChainDemo.OrderRequest;
import com.tutorial.design.patterns.behavioral.PreTradeCheckChainDemo.Side;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PreTradeCheckChainDemoTest {

    private final PreTradeCheckChainDemo.PreTradeValidator validator = PreTradeCheckChainDemo.defaultValidator();

    @Test
    void lenhHopLe_quaDuBonMatXich() {
        CheckResult r = validator.validate(new OrderRequest("ACC-9", "FPT", Side.BUY, 1_000, 121_000));
        assertThat(r.accepted()).isTrue();
        assertThat(r.trace()).containsExactly("HaltedSymbolCheck", "LotSizeCheck", "PriceBandCheck", "BuyingPowerCheck");
    }

    @Test
    void maBiHalt_dungNgayBuocDau_khongChayKiemTraDat() {
        CheckResult r = validator.validate(new OrderRequest("ACC-9", "ROS", Side.BUY, 1_000, 3_000));
        assertThat(r.rejectedBy()).isEqualTo("HaltedSymbolCheck");
        assertThat(r.trace()).containsExactly("HaltedSymbolCheck");
    }

    @Test
    void vuotTran_biPriceBandTuChoi() {
        CheckResult r = validator.validate(new OrderRequest("ACC-9", "VNM", Side.SELL, 100, 80_000));
        assertThat(r.rejectedBy()).isEqualTo("PriceBandCheck");
    }

    @Test
    void vuotSucMua_biTuChoi_nhungLenhBanKhongCanSucMua() {
        assertThat(validator.validate(new OrderRequest("ACC-9", "FPT", Side.BUY, 2_000, 125_000)).rejectedBy())
                .isEqualTo("BuyingPowerCheck");
        assertThat(validator.validate(new OrderRequest("ACC-9", "FPT", Side.SELL, 2_000, 125_000)).accepted()).isTrue();
    }
}
