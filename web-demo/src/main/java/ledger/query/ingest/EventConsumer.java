package ledger.query.ingest;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.function.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.beans.factory.BeanFactory;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Stands in for Spring Kafka: feeds query's own listeners from demo.event, one record at a time, at least once. */
public final class EventConsumer {

    private final JdbcClient jdbc;
    private final Map<String, Consumer<ConsumerRecord<byte[], byte[]>>> listeners;

    public EventConsumer(BeanFactory query) {
        jdbc = query.getBean(JdbcClient.class);
        listeners = Map.of(
                "ledger.journal.transaction", query.getBean(PostingIngestion.class)::onTransactionPosted,
                "ledger.journal.balance", query.getBean(BalanceIngestion.class)::onBalanceChanged);
    }

    /**
     * Handles the topic's next record and returns whether there was one. The listener commits its writes before the
     * offset is saved, on its own: a crash in between, or a failing listener, means the same record is read again.
     */
    public boolean poll(String topic, boolean crash) {
        var next = jdbc.sql("""
                SELECT e."offset", e.key, e.value
                FROM demo.event e JOIN demo.consumer_offset c ON c.topic = e.topic AND c.next_offset = e."offset"
                WHERE e.topic = :topic
                """)
                .param("topic", topic)
                .query((rs, i) -> new ConsumerRecord<>(topic, 0, rs.getLong("offset"),
                        rs.getString("key").getBytes(StandardCharsets.UTF_8),
                        rs.getString("value").getBytes(StandardCharsets.UTF_8)))
                .optional();
        if (next.isEmpty()) {
            return false;
        }
        listeners.get(topic).accept(next.get());
        if (!crash) {
            jdbc.sql("UPDATE demo.consumer_offset SET next_offset = :next WHERE topic = :topic")
                    .param("next", next.get().offset() + 1)
                    .param("topic", topic)
                    .update();
        }
        return true;
    }
}
