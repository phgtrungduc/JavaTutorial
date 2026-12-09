package com.tutorial.springboot.app;

import com.tutorial.springboot.audit.AuditAutoConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionEvaluationReport;
import org.springframework.boot.autoconfigure.condition.ConditionEvaluationReport.ConditionAndOutcomes;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Đọc "condition evaluation report" bằng code: chính là dữ liệu mà {@code --debug} in ra và
 * {@code /actuator/conditions} trả về.
 *
 * <p>Xem {@code 05-spring-boot/01-spring-boot-auto-config.md}, Phần 3 (3.2 từng bước nạp auto-config, 3.5 debug).
 *
 * <p><b>Cách chạy:</b> {@code mvn -q -f 05-spring-boot/examples/pom.xml test -Dtest=AutoConfigReportTest}.
 * Để xem bản đầy đủ: {@code mvn -q -f 05-spring-boot/examples/pom.xml spring-boot:run -Dspring-boot.run.arguments=--debug}
 * rồi tìm "CONDITIONS EVALUATION REPORT".
 *
 * <p><b>Kết quả mong đợi:</b> console in các condition của {@code AuditAutoConfiguration}, đại loại:
 * <pre>
 * OnClassCondition    : @ConditionalOnClass found required class 'com.tutorial.springboot.audit.AuditClient'
 * OnPropertyCondition : @ConditionalOnProperty (tutorial.audit.enabled=true) matched
 * </pre>
 * và tổng số auto-config khớp / không khớp (hàng trăm cái: Boot đánh giá mọi auto-config có trên classpath).
 *
 * <p><b>Thử chọc ngoáy:</b> thêm {@code @SpringBootTest(properties = "tutorial.audit.enabled=false")}: test fail,
 * và dòng in ra cho biết chính xác lý do "found different value in property 'enabled'".
 */
@SpringBootTest
class AutoConfigReportTest {

    @Autowired ConfigurableApplicationContext context;

    @Test
    void auditAutoConfiguration_khopDayDuDieuKien() {
        ConditionEvaluationReport report = ConditionEvaluationReport.get(context.getBeanFactory());
        Map<String, ConditionAndOutcomes> bySource = report.getConditionAndOutcomesBySource();

        ConditionAndOutcomes audit = bySource.get(AuditAutoConfiguration.class.getName());
        audit.forEach(co -> System.out.println("[CONDITION] " + co.getCondition().getClass().getSimpleName()
                + " : " + co.getOutcome().getMessage()));

        long matched = bySource.values().stream().filter(ConditionAndOutcomes::isFullMatch).count();
        System.out.println("[KẾT QUẢ] số class có condition được đánh giá: " + bySource.size()
                + ", khớp đầy đủ: " + matched);

        assertThat(audit.isFullMatch()).isTrue();
    }
}
