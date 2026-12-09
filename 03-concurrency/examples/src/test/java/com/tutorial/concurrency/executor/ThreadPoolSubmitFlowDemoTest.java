package com.tutorial.concurrency.executor;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Khớp bảng 7 task trong 03-executor-completablefuture.md, Phần 2.2. */
class ThreadPoolSubmitFlowDemoTest {

    @Test
    void submit7Task_core2Max4Queue2_dungThuTuCore_Queue_VuotCore_Reject() throws InterruptedException {
        List<String> startOrder = new ArrayList<>();
        List<ThreadPoolSubmitFlowDemo.Outcome> outcomes = ThreadPoolSubmitFlowDemo.simulate(7, startOrder);

        assertThat(outcomes).extracting(ThreadPoolSubmitFlowDemo.Outcome::decision).containsExactly(
                "RUN (thread mới, core)", "RUN (thread mới, core)",
                "QUEUE", "QUEUE",
                "RUN (thread mới, vượt core)", "RUN (thread mới, vượt core)",
                "REJECT");
        assertThat(outcomes).extracting(ThreadPoolSubmitFlowDemo.Outcome::poolSize).containsExactly(1, 2, 2, 2, 3, 4, 4);
        assertThat(outcomes.get(6).queue()).containsExactly("T3", "T4");   // T7 bị reject dù T3, T4 vẫn đang chờ

        // T5, T6 (đến sau) bắt đầu chạy TRƯỚC T3, T4 (đến trước nhưng nằm trong queue)
        List<String> names = startOrder.stream().map(s -> s.substring(0, s.indexOf('@'))).toList();
        assertThat(names.subList(0, 4)).containsExactlyInAnyOrder("T1", "T2", "T5", "T6");
        assertThat(names.subList(4, 6)).containsExactly("T3", "T4");
    }
}
