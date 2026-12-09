package com.tutorial.design.solid;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LiskovInterfaceSegregationDemoTest {

    @Test
    void viPhamLsp_classConNemExceptionMaCallerKhongLuongTruoc() {
        List<LiskovInterfaceSegregationDemo.Account> accounts = List.of(
                new LiskovInterfaceSegregationDemo.Account("A", 100_000),
                new LiskovInterfaceSegregationDemo.PledgedAccount("B", 5_000_000));
        assertThatThrownBy(() -> LiskovInterfaceSegregationDemo.chargeCustodyFeeV1(accounts, 20_000))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void roleInterface_chiThuPhiTaiKhoanRutDuoc() {
        var a = new LiskovInterfaceSegregationDemo.CashAccount("A", 100_000);
        LiskovInterfaceSegregationDemo.chargeCustodyFeeV2(List.of(a), 20_000);
        assertThat(a.balance()).isEqualTo(80_000);
    }
}
