import java.util.*; import java.time.Duration; import org.apache.kafka.clients.producer.*; import org.apache.kafka.clients.consumer.*; import org.apache.kafka.common.serialization.*;
/** How long the client itself needs for a record of 100 bytes from the local broker. */
public class Load { public static void main(String[] a) throws Exception {
    Properties p = new Properties(); p.put("bootstrap.servers", "localhost:9092"); p.put("group.id", "load" + System.nanoTime()); p.put("auto.offset.reset", "earliest"); String topic = "load" + System.nanoTime(); int n = 1_000_000;
    try (var out = new KafkaProducer<>(p, new ByteArraySerializer(), new ByteArraySerializer())) { for (int i = 0; i < n; i++) out.send(new ProducerRecord<>(topic, new byte[16], new byte[100])); }
    try (var in = new KafkaConsumer<>(p, new ByteArrayDeserializer(), new ByteArrayDeserializer())) { in.subscribe(List.of(topic)); int got = 0; while (got == 0) got += in.poll(Duration.ofMillis(100)).count(); long t = System.nanoTime(); int first = got; while (got < n) got += in.poll(Duration.ofMillis(100)).count(); System.out.printf("client: %.0f ns for each record%n", (System.nanoTime() - t) / (double) (n - first)); }
} }
