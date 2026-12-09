package com.tutorial.concurrency.waitnotify;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class BoundedBufferDemoTest {

    @Test
    void waitNotifyAll_chuyenDuLenh_khongVuotCapacity() throws InterruptedException {
        BoundedBufferDemo.WaitNotifyBuffer buffer = new BoundedBufferDemo.WaitNotifyBuffer(5);
        assertThat(BoundedBufferDemo.run("wait/notifyAll", buffer)).isTrue();
        assertThat(buffer.maxObservedSize).isLessThanOrEqualTo(5);
    }

    @Test
    void lockHaiCondition_chuyenDuLenh_khongVuotCapacity() throws InterruptedException {
        BoundedBufferDemo.ConditionBuffer buffer = new BoundedBufferDemo.ConditionBuffer(5);
        assertThat(BoundedBufferDemo.run("Lock + 2 Condition", buffer)).isTrue();
        assertThat(buffer.maxObservedSize).isLessThanOrEqualTo(5);
    }
}
