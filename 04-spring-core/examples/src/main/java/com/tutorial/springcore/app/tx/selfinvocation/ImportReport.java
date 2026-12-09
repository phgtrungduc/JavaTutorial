package com.tutorial.springcore.app.tx.selfinvocation;

import java.util.ArrayList;
import java.util.List;

/**
 * Báo cáo một lần import: đơn nào bị bỏ qua, và lúc chạy {@code importOne} cho từng đơn thì có transaction
 * hay không (đo bằng {@link com.tutorial.springcore.app.tx.TxProbe}).
 */
public record ImportReport(List<String> skipped, List<Boolean> txActivePerOrder) {
    public ImportReport() { this(new ArrayList<>(), new ArrayList<>()); }
}
