import java.util.*; import org.apache.kafka.clients.consumer.*; import org.apache.kafka.common.*; import org.apache.kafka.common.serialization.*;
public class Committed { public static void main(String[] a) { Properties p = new Properties(); p.put("bootstrap.servers", "localhost:9092"); p.put("group.id", a[0]);
    try (var c = new KafkaConsumer<>(p, new StringDeserializer(), new StringDeserializer())) { System.out.println("committed: " + c.committed(Set.of(new TopicPartition(a[1], 0)))); } } }
