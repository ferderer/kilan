package kafka;

import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;
import org.apache.kafka.clients.consumer.*;
import org.apache.kafka.clients.producer.*;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.errors.*;
import org.apache.kafka.common.serialization.*;

final class Kafka {

    static final class TimedOut extends Exception { TimedOut(Throwable e) { super(e.getMessage()); } }
    static final class NotPermitted extends Exception { NotPermitted(Throwable e) { super(e.getMessage()); } }
    static final class Rejected extends Exception { Rejected(Throwable e) { super(e.getMessage()); } }

    private static final Map<Long, Object> OBJECTS = new ConcurrentHashMap<>();
    private static final AtomicLong NEXT = new AtomicLong();

    private static long keep(Object object) { long handle = NEXT.incrementAndGet(); OBJECTS.put(handle, object); return handle; }
    @SuppressWarnings("unchecked") private static <T> T get(long handle) { return (T) Objects.requireNonNull(OBJECTS.get(handle), "this handle is closed"); }

    // Settings

    static long settings() { return keep(new Properties()); }
    static void set(long settings, String name, String value) { Kafka.<Properties>get(settings).setProperty(name, value); }

    // Producer

    static long open_producer(long settings) throws Rejected {
        try { return keep(new KafkaProducer<>(Kafka.<Properties>take(settings), new ByteArraySerializer(), new ByteArraySerializer())); } catch (RuntimeException e) { throw new Rejected(e); }
    }
    static long new_record(String topic, long partition, long timestamp, byte[] key, byte[] value) {
        return keep(new ProducerRecord<>(topic, partition < 0 ? null : (int) partition, timestamp < 0 ? null : timestamp, key, value));
    }
    static void add_header(long record, String name, byte[] value) { Kafka.<ProducerRecord<byte[], byte[]>>get(record).headers().add(name, value); }
    static long new_batch() { return keep(new ArrayDeque<Future<RecordMetadata>>()); }
    static void start_sending(long producer, long batch, long record) { Kafka.<Queue<Future<RecordMetadata>>>get(batch).add(Kafka.<KafkaProducer<byte[], byte[]>>get(producer).send(take(record))); }
    @SuppressWarnings("unchecked") private static <T> T take(long handle) { return (T) OBJECTS.remove(handle); }
    static long next_offset(long batch) throws TimedOut, NotPermitted, Rejected {
        try { return Kafka.<Queue<Future<RecordMetadata>>>get(batch).remove().get().offset(); } catch (ExecutionException e) { throw translate(e.getCause()); } catch (InterruptedException e) { throw new TimedOut(e); }
    }
    static void close_batch(long batch) { OBJECTS.remove(batch); }
    static long open_handles() { return OBJECTS.size(); }
    static void close_producer(long producer) { Kafka.<KafkaProducer<?, ?>>get(producer).close(); OBJECTS.remove(producer); }

    /** Always throws; the result is for the compiler. */
    private static Rejected translate(Throwable e) throws TimedOut, NotPermitted, Rejected {
        if (e instanceof org.apache.kafka.common.errors.TimeoutException) throw new TimedOut(e);
        if (e instanceof AuthorizationException || e instanceof AuthenticationException) throw new NotPermitted(e);
        throw new Rejected(e);
    }

    // Consumer. Kafka calls back from inside of 'poll'. A thread of its own waits there until Kilan asks for the next event.

    private static final Runnable GO_ON = () -> {};

    private static final class Session implements ConsumerRebalanceListener {
        KafkaConsumer<byte[], byte[]> consumer;
        final BlockingQueue<Runnable> jobs = new LinkedBlockingQueue<>();
        final BlockingQueue<Object> events = new LinkedBlockingQueue<>();
        boolean called;
        Iterator<ConsumerRecord<byte[], byte[]>> records = Collections.emptyIterator();
        ConsumerRecord<byte[], byte[]> record;
        Iterator<org.apache.kafka.common.header.Header> headers;
        org.apache.kafka.common.header.Header header;
        Iterator<TopicPartition> partitions = Collections.emptyIterator();
        TopicPartition partition;
        final Map<TopicPartition, OffsetAndMetadata> offsets = new HashMap<>();

        void work() { try { while (true) { Runnable job = jobs.take(); if (job == GO_ON) return; job.run(); } } catch (InterruptedException e) { /* ends */ } }
        void callBack(String event, Collection<TopicPartition> those) { partitions = List.copyOf(those).iterator(); called = true; events.add(event); work(); }
        @Override public void onPartitionsRevoked(Collection<TopicPartition> those) { callBack("revoked", those); }
        @Override public void onPartitionsAssigned(Collection<TopicPartition> those) { callBack("assigned", those); }
        @Override public void onPartitionsLost(Collection<TopicPartition> those) { callBack("lost", those); }
        <T> T run(Callable<T> action) throws TimedOut, NotPermitted, Rejected {
            FutureTask<T> task = new FutureTask<>(action); jobs.add(task);
            try { return task.get(); } catch (ExecutionException e) { throw translate(e.getCause()); } catch (InterruptedException e) { throw new TimedOut(e); }
        }
    }

    static long open_consumer(long settings) throws TimedOut, NotPermitted, Rejected {
        Properties given = take(settings);
        Session session = new Session();
        Thread thread = new Thread(session::work, "kafka"); thread.setDaemon(true); thread.start();
        session.run(() -> session.consumer = new KafkaConsumer<>(given, new ByteArrayDeserializer(), new ByteArrayDeserializer()));
        return keep(session);
    }
    static void subscribe(long consumer, String topics) throws TimedOut, NotPermitted, Rejected {
        Session session = get(consumer);
        session.run(() -> { session.consumer.subscribe(List.of(topics.split("\n")), session); return null; });
    }
    static String next_event(long consumer, long milliseconds) throws TimedOut, NotPermitted, Rejected {
        Session session = get(consumer);
        if (session.called) { session.called = false; session.jobs.add(GO_ON); }
        else session.jobs.add(() -> {
            try {
                ConsumerRecords<byte[], byte[]> found = session.consumer.poll(Duration.ofMillis(milliseconds));
                session.records = found.iterator(); session.events.add(found.isEmpty() ? "nothing" : "records");
            } catch (RuntimeException e) { session.events.add(e); }
        });
        try { Object event = session.events.take(); if (event instanceof RuntimeException e) throw translate(e); return (String) event; } catch (InterruptedException e) { throw new TimedOut(e); }
    }
    static boolean next_partition(long consumer) { Session s = get(consumer); if (!s.partitions.hasNext()) return false; s.partition = s.partitions.next(); return true; }
    static String partition_topic(long consumer) { return Kafka.<Session>get(consumer).partition.topic(); }
    static long partition_number(long consumer) { return Kafka.<Session>get(consumer).partition.partition(); }
    static boolean next_record(long consumer) { Session s = get(consumer); if (!s.records.hasNext()) return false; s.record = s.records.next(); s.headers = s.record.headers().iterator(); return true; }
    static String record_topic(long consumer) { return Kafka.<Session>get(consumer).record.topic(); }
    static long record_partition(long consumer) { return Kafka.<Session>get(consumer).record.partition(); }
    static long record_offset(long consumer) { return Kafka.<Session>get(consumer).record.offset(); }
    static long record_timestamp(long consumer) { return Kafka.<Session>get(consumer).record.timestamp(); }
    static byte[] record_key(long consumer) { return Kafka.<Session>get(consumer).record.key(); }
    static byte[] record_value(long consumer) { return Kafka.<Session>get(consumer).record.value(); }
    static boolean next_header(long consumer) { Session s = get(consumer); if (!s.headers.hasNext()) return false; s.header = s.headers.next(); return true; }
    static String header_name(long consumer) { return Kafka.<Session>get(consumer).header.key(); }
    static byte[] header_value(long consumer) { return Kafka.<Session>get(consumer).header.value(); }
    static void mark(long consumer, String topic, long partition, long offset) { Kafka.<Session>get(consumer).offsets.put(new TopicPartition(topic, (int) partition), new OffsetAndMetadata(offset)); }
    static void commit_marked(long consumer) throws TimedOut, NotPermitted, Rejected {
        Session s = get(consumer); s.run(() -> { s.consumer.commitSync(Map.copyOf(s.offsets)); s.offsets.clear(); return null; });
    }
    static void close_consumer(long consumer) {
        Session s = get(consumer); if (s.called) { s.called = false; s.jobs.add(GO_ON); s.events.clear(); }
        s.jobs.add(() -> { s.consumer.unsubscribe(); s.consumer.close(Duration.ofSeconds(2)); Thread.currentThread().interrupt(); }); OBJECTS.remove(consumer);
    }
}
