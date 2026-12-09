package com.tutorial.design.solid;

import com.tutorial.design.solid.OpenClosedFeeDemo.FeePolicy;
import com.tutorial.design.solid.OpenClosedFeeDemo.FeeService;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OpenClosedFeeDemoTest {

    private final FeeService service = new FeeService(List.of(
            new OpenClosedFeeDemo.RetailFee(), new OpenClosedFeeDemo.VipFee(), new OpenClosedFeeDemo.ProTraderFee()));

    @Test
    void retail_015PhanTram_coPhiToiThieu() {
        assertThat(service.fee("RETAIL", new BigDecimal("1000000000"))).isEqualByComparingTo("1500000");
        assertThat(service.fee("RETAIL", new BigDecimal("2000000"))).isEqualByComparingTo("10000");
    }

    @Test
    void proTrader_biChanTran500k() {
        assertThat(service.fee("PRO_TRADER", new BigDecimal("2000000000"))).isEqualByComparingTo("500000");
    }

    @Test
    void themGoiMoi_khongSuaFeeService() {
        FeePolicy promo = new FeePolicy() {          // "mở để mở rộng": chỉ thêm code mới
            public String tier() { return "PROMO"; }
            public BigDecimal fee(BigDecimal v) { return BigDecimal.ZERO; }
        };
        FeeService extended = new FeeService(List.of(new OpenClosedFeeDemo.RetailFee(), promo));
        assertThat(extended.fee("PROMO", new BigDecimal("999999999"))).isEqualByComparingTo("0");
    }

    @Test
    void goiKhongTonTai_failRoRang_thayViAmThamTinhNhuRetail() {
        assertThatThrownBy(() -> service.fee("UNKNOWN", BigDecimal.TEN)).isInstanceOf(IllegalArgumentException.class);
        // Bản switch thì âm thầm rơi vào default:
        assertThat(new OpenClosedFeeDemo.FeeCalculatorSwitch().fee("UNKNOWN", new BigDecimal("2000000"))).isEqualByComparingTo("10000");
    }

    @Test
    void haiPolicyTrungTier_failNgayKhiKhoiTao() {
        assertThatThrownBy(() -> new FeeService(List.of(new OpenClosedFeeDemo.VipFee(), new OpenClosedFeeDemo.VipFee())))
                .isInstanceOf(IllegalStateException.class);
    }
}
