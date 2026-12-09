package com.tutorial.microservices.outbox;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Broker giả lập trong bộ nhớ, mô phỏng đúng các điểm của Kafka cần cho bài học (02-messaging..., Phần 2–3):
 * <ul>
 *   <li>Mỗi topic là một log chỉ ghi thêm (append-only); message có offset tăng dần.</li>
 *   <li>Mỗi consumer group có một committed offset riêng. {@link #poll} trả về message TỪ offset đã commit;
 *       consumer chưa commit mà chết thì lần poll sau nhận lại → at-least-once.</li>
 *   <li>Broker không chống trùng: relay gửi một event hai lần thì log có hai bản (hai offset khác nhau).</li>
 * </ul>
 * Thay bằng KafkaTemplate / @KafkaListener khi có Kafka thật (xem docker-compose.yml tuỳ chọn trong README).
 */
@Component
public class InMemoryBroker {

    private final Map<String, List<BrokerMessage>> topics = new HashMap<>();
    private final Map<String, Integer> committedOffsets = new HashMap<>(); // key: group|topic

    public synchronized void send(String topic, String key, String eventId, String eventType, String payload) {
        List<BrokerMessage> log = topics.computeIfAbsent(topic, t -> new ArrayList<>());
        log.add(new BrokerMessage(topic, key, eventId, eventType, payload, log.size()));
    }

    public synchronized List<BrokerMessage> poll(String group, String topic, int maxRecords) {
        List<BrokerMessage> log = topics.getOrDefault(topic, List.of());
        int from = committedOffsets.getOrDefault(group + "|" + topic, 0);
        return List.copyOf(log.subList(from, Math.min(log.size(), from + maxRecords)));
    }

    /** Commit offset = "đã xử lý xong tới message này", lần poll sau bắt đầu từ offset + 1. */
    public synchronized void commit(String group, BrokerMessage message) {
        committedOffsets.put(group + "|" + message.topic(), message.offset() + 1);
    }

    public synchronized List<BrokerMessage> messages(String topic) {
        return List.copyOf(topics.getOrDefault(topic, List.of()));
    }

    public synchronized void clear() {
        topics.clear();
        committedOffsets.clear();
    }
}
