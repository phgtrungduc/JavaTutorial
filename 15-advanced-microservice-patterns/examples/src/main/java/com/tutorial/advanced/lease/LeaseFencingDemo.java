package com.tutorial.advanced.lease;

import java.util.ArrayList;
import java.util.List;

/**
 * LEASE HẾT HẠN GIỮA CHỪNG (GC pause) ⇒ ZOMBIE GHI ĐÈ; FENCING TOKEN chặn được zombie.
 *
 * <p>Xem {@code 15-advanced-microservice-patterns/05-dong-thoi-phan-tan-partitioning-lease.md}:
 * Phần 4 (4.2 lease bằng {@code SET NX PX} + heartbeat, 4.3 "Vì sao vẫn có split-brain: GC pause"),
 * Phần 5 (5.2 cơ chế fencing token, 5.3 cài đặt fencing ở storage).
 * Liên hệ dự án: {@code 14-du-an-oms/00-trinh-bay-du-an.md} mục 5.2 — registry {@code ors-N} bằng heartbeat
 * "không có fencing token", và mục 9 ý 2 "Lease có fencing token".
 *
 * <p>Đồng hồ là {@link ManualClock} (đếm giây thủ công) nên GC pause 20 giây "xảy ra" ngay lập tức và kết quả tất định.
 *
 * <pre>
 * t=0   P1 (ors-1 cũ) chiếm lease TTL 15s → token 33
 * t=2   P1 kiểm tra "tôi còn giữ lease" → true, chuẩn bị ghi vị thế 058C000001 = 100
 * t=2   ===== GC pause 20s =====
 * t=18  lease hết hạn; P2 (ors-1 mới) chiếm → token 34, ghi vị thế = 200
 * t=22  P1 tỉnh dậy, ghi tiếp "vị thế = 100" (nó đã kiểm tra lease rồi mà!)
 * </pre>
 *
 * <p><b>Cách chạy:</b> {@code mvn -q -f 15-advanced-microservice-patterns/examples/pom.xml compile exec:java
 * -Dexec.mainClass=com.tutorial.advanced.lease.LeaseFencingDemo} hoặc {@code java .../LeaseFencingDemo.java}
 *
 * <p><b>Kết quả mong đợi:</b> không fencing ⇒ giá trị cuối = 100 (dữ liệu của P2 bị zombie ghi đè, split-brain).
 * Có fencing ⇒ storage thấy token 33 &lt; 34 đã từng thấy ⇒ TỪ CHỐI, giá trị cuối = 200.
 *
 * <p><b>Thử chọc ngoáy:</b>
 * <ol>
 *   <li>Giảm GC pause xuống 10s (nhỏ hơn TTL 15s): P2 không chiếm được lease, không có xung đột — lease chỉ sai
 *       khi pause dài hơn TTL, nhưng KHÔNG có cách nào ở client đảm bảo điều đó.</li>
 *   <li>Cho P1 gọi {@code lease.isHolder} NGAY trước {@code write} (sau pause): lần này P1 tự phát hiện. Nhưng pause
 *       có thể rơi vào giữa {@code isHolder} và {@code write} — khe hở không bao giờ đóng được ở phía client (4.3).</li>
 *   <li>Trong {@code Storage.write}, đổi {@code <} thành {@code <=}: P2 ghi lần hai cùng token 34 sẽ bị từ chối oan.</li>
 * </ol>
 */
public class LeaseFencingDemo {

    static final class ManualClock {
        long nowSec;
        void advance(long sec) { nowSec += sec; }
    }

    /** Dịch vụ cấp lease (vai Redis/etcd). Token tăng nghiêm ngặt mỗi lần cấp mới. */
    static final class LeaseService {
        private final ManualClock clock;
        private String holder;
        private long expiresAt;
        private long nextToken = 33;
        LeaseService(ManualClock clock) { this.clock = clock; }

        /** Trả fencing token nếu chiếm được, -1 nếu người khác đang giữ và chưa hết hạn. */
        long tryAcquire(String who, long ttlSec) {
            if (holder != null && clock.nowSec < expiresAt) return -1;
            holder = who;
            expiresAt = clock.nowSec + ttlSec;
            return nextToken++;
        }
        boolean isHolder(String who) { return who.equals(holder) && clock.nowSec < expiresAt; }
    }

    /** Storage (DB/Sở). Có fencing thì nhớ token lớn nhất đã thấy, kiểm tra NGUYÊN TỬ cùng lần ghi. */
    static final class Storage {
        final boolean fencing;
        long value, maxTokenSeen = -1;
        final List<String> log = new ArrayList<>();
        Storage(boolean fencing) { this.fencing = fencing; }

        synchronized boolean write(String who, long token, long newValue) {
            if (fencing && token < maxTokenSeen) {
                log.add("TỪ CHỐI " + who + " (token " + token + " < " + maxTokenSeen + ")");
                return false;
            }
            maxTokenSeen = Math.max(maxTokenSeen, token);
            value = newValue;
            log.add(who + " ghi " + newValue + " (token " + token + ")");
            return true;
        }
    }

    /** Chạy timeline; trả Storage để xem giá trị cuối và log. */
    static Storage run(boolean fencing, long gcPauseSec) {
        ManualClock clock = new ManualClock();
        LeaseService lease = new LeaseService(clock);
        Storage db = new Storage(fencing);

        long t1 = lease.tryAcquire("P1", 15);
        clock.advance(2);
        boolean p1ThinksItOwns = lease.isHolder("P1");          // kiểm tra phía client: true
        clock.advance(gcPauseSec);                              // ===== stop-the-world =====

        long t2 = lease.tryAcquire("P2", 15);                   // lease của P1 đã hết hạn?
        if (t2 > 0) db.write("P2", t2, 200);

        if (p1ThinksItOwns) db.write("P1", t1, 100);            // zombie tỉnh dậy, ghi tiếp như chưa có gì
        return db;
    }

    public static void main(String[] args) {
        Storage noFence = run(false, 20);
        System.out.println("Không fencing: " + noFence.log);
        System.out.println("[KẾT QUẢ] Vị thế cuối = " + noFence.value + " (mong đợi 200) -> zombie P1 GHI ĐÈ, split-brain");
        Storage fenced = run(true, 20);
        System.out.println("Có fencing   : " + fenced.log);
        System.out.println("[KẾT QUẢ] Vị thế cuối = " + fenced.value + " -> storage chặn token cũ");
    }
}
