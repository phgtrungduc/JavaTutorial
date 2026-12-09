package com.tutorial.devops;

import org.springframework.boot.availability.AvailabilityChangeEvent;
import org.springframework.boot.availability.ReadinessState;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * App tự đổi readiness của mình (Phần 5.4): ví dụ trước khi chạy job nặng hoặc warm-up cache, báo REFUSING_TRAFFIC
 * để K8s gỡ pod khỏi Service (KHÔNG restart), xong việc thì ACCEPTING_TRAFFIC trở lại.
 *
 * <p>Chỉ là demo: endpoint vận hành kiểu này ngoài đời phải được bảo vệ (port management riêng, chỉ mở nội bộ, có xác thực).
 */
@RestController
@RequestMapping("/ops/readiness")
public class MaintenanceController {

    private final ApplicationEventPublisher publisher;

    public MaintenanceController(ApplicationEventPublisher publisher) {
        this.publisher = publisher;
    }

    @PostMapping("/refuse")
    public String refuse() {
        AvailabilityChangeEvent.publish(publisher, this, ReadinessState.REFUSING_TRAFFIC);
        return "REFUSING_TRAFFIC: /actuator/health/readiness sẽ trả 503, liveness vẫn 200";
    }

    @PostMapping("/accept")
    public String accept() {
        AvailabilityChangeEvent.publish(publisher, this, ReadinessState.ACCEPTING_TRAFFIC);
        return "ACCEPTING_TRAFFIC";
    }
}
