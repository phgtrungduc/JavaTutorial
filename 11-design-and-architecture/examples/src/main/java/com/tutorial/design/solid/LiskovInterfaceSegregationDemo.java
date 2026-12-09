package com.tutorial.design.solid;

import java.util.List;

/**
 * LISKOV SUBSTITUTION + INTERFACE SEGREGATION: TÀI KHOẢN KHÔNG ĐƯỢC RÚT TIỀN NHƯNG LẠI KẾ THỪA {@code Account}.
 *
 * <p><b>Minh họa điều gì</b>:
 * <ol>
 *   <li><b>Bản vi phạm</b>: {@code Account} có {@code withdraw}. Tài khoản ký quỹ bảo đảm ({@code PledgedAccount} — tiền
 *       đang bị phong tỏa làm tài sản đảm bảo) kế thừa {@code Account} rồi override {@code withdraw} để ném
 *       {@code UnsupportedOperationException}. Code "rút phí lưu ký hàng tháng" viết đúng theo hợp đồng của
 *       {@code Account} bỗng chết khi gặp object class con → class con KHÔNG thay thế được class cha (vi phạm LSP:
 *       ném exception mới mà caller không lường trước).</li>
 *   <li><b>Bản sửa</b>: tách interface theo VAI TRÒ (ISP): {@code BalanceHolder} (có số dư) và {@code Withdrawable}
 *       (rút được). Tài khoản phong tỏa chỉ implement cái nó thật sự làm được; job thu phí nhận {@code List<Withdrawable>}
 *       nên compiler không cho truyền tài khoản phong tỏa vào. Lỗi runtime biến thành lỗi compile.</li>
 * </ol>
 * Xem {@code 11-design-and-architecture/01-solid-design-patterns-clean-code.md}, Phần 1.3 (LSP — precondition,
 * postcondition, invariant) và 1.4 (ISP — role interface).
 *
 * <p><b>Cách chạy</b>:
 * {@code mvn -q -f 11-design-and-architecture/examples/pom.xml compile exec:java -Dexec.mainClass=com.tutorial.design.solid.LiskovInterfaceSegregationDemo}
 * hoặc {@code java .../solid/LiskovInterfaceSegregationDemo.java}.
 *
 * <p><b>Kết quả mong đợi</b>: bản vi phạm thu phí được tài khoản đầu rồi nổ UnsupportedOperationException ở tài khoản
 * phong tỏa; bản sửa thu phí đúng các tài khoản rút được.
 *
 * <p><b>Thử chọc ngoáy</b>:
 * <ol>
 *   <li>Trong bản sửa, thử thêm {@code new PledgedAccountV2(...)} vào {@code List<Withdrawable>}: không compile.</li>
 *   <li>Thay vì ném exception, cho {@code PledgedAccount.withdraw} "lặng lẽ không làm gì": vẫn vi phạm LSP — postcondition
 *       "số dư giảm đúng amount" bị phá, job báo đã thu phí nhưng thực ra không thu (lỗi còn tệ hơn vì không ai biết).</li>
 *   <li>Tìm vi phạm LSP có chủ đích trong JDK: {@code List.of(1,2).add(3)} ném UnsupportedOperationException ("optional operation").</li>
 * </ol>
 */
public class LiskovInterfaceSegregationDemo {

    // ===================== BẢN VI PHẠM =====================
    static class Account {
        protected final String id;
        protected long balance;
        Account(String id, long balance) { this.id = id; this.balance = balance; }

        /** Hợp đồng: nếu amount <= balance thì rút thành công, số dư giảm đúng amount. */
        void withdraw(long amount) {
            if (amount > balance) throw new IllegalArgumentException("Không đủ số dư");
            balance -= amount;
        }
    }

    static class PledgedAccount extends Account {
        PledgedAccount(String id, long balance) { super(id, balance); }
        @Override void withdraw(long amount) {
            throw new UnsupportedOperationException("Tài khoản " + id + " đang phong tỏa, không được rút"); // phá hợp đồng của cha
        }
    }

    static void chargeCustodyFeeV1(List<Account> accounts, long fee) {
        for (Account a : accounts) {
            a.withdraw(fee);                  // viết đúng theo hợp đồng của Account...
            System.out.println("   thu phí " + a.id + ", còn " + a.balance);
        }
    }

    // ===================== BẢN SỬA (ISP) =====================
    public interface BalanceHolder { String id(); long balance(); }
    public interface Withdrawable extends BalanceHolder { void withdraw(long amount); }

    public static final class CashAccount implements Withdrawable {
        private final String id;
        private long balance;
        public CashAccount(String id, long balance) { this.id = id; this.balance = balance; }
        public String id() { return id; }
        public long balance() { return balance; }
        public void withdraw(long amount) {
            if (amount > balance) throw new IllegalArgumentException("Không đủ số dư");
            balance -= amount;
        }
    }

    /** Chỉ có số dư, KHÔNG có withdraw — không ai có thể vô tình rút tiền từ nó. */
    public record PledgedAccountV2(String id, long balance) implements BalanceHolder { }

    public static void chargeCustodyFeeV2(List<? extends Withdrawable> accounts, long fee) {
        for (Withdrawable a : accounts) a.withdraw(fee);
    }

    public static void main(String[] args) {
        System.out.println("=== Bản vi phạm LSP ===");
        try {
            chargeCustodyFeeV1(List.of(new Account("ACC-1", 100_000), new PledgedAccount("ACC-2", 5_000_000)), 20_000);
        } catch (UnsupportedOperationException e) {
            System.out.println("[KẾT QUẢ] Job thu phí chết giữa chừng: " + e.getMessage());
        }

        System.out.println("\n=== Bản sửa bằng role interface ===");
        List<CashAccount> cash = List.of(new CashAccount("ACC-1", 100_000), new CashAccount("ACC-3", 300_000));
        chargeCustodyFeeV2(cash, 20_000);
        cash.forEach(a -> System.out.println("[KẾT QUẢ] thu phí " + a.id() + ", còn " + a.balance()));
        BalanceHolder pledged = new PledgedAccountV2("ACC-2", 5_000_000);
        System.out.println("[KẾT QUẢ] " + pledged.id() + " vẫn xem được số dư " + pledged.balance()
                + " nhưng không thể truyền vào job thu phí (lỗi compile, không phải lỗi runtime)");
    }
}
