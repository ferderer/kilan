import java.util.*; import java.util.concurrent.*;
/** Reading records through a handle, one function for each field and every byte array copied, against reading them directly. */
public class Cost {
    record R(String topic, int partition, long offset, long timestamp, byte[] key, byte[] value) {}
    static final Map<Long, Object> OBJECTS = new ConcurrentHashMap<>();
    static final class S { Iterator<R> all; R now; }
    static S s(long h) { return (S) OBJECTS.get(h); }
    static boolean next(long h) { S s = s(h); if (!s.all.hasNext()) return false; s.now = s.all.next(); return true; }
    static String topic(long h) { return s(h).now.topic; } static long partition(long h) { return s(h).now.partition; } static long offset(long h) { return s(h).now.offset; }
    static long timestamp(long h) { return s(h).now.timestamp; } static byte[] key(long h) { return s(h).now.key.clone(); } static byte[] value(long h) { return s(h).now.value.clone(); }
    public static void main(String[] a) {
        for (int size : new int[] {100, 10_000}) {
            int count = size == 100 ? 1_000_000 : 50_000; List<R> all = new ArrayList<>();
            for (int i = 0; i < count; i++) all.add(new R("topic", 1, i, i, new byte[16], new byte[size]));
            for (long i = 0; i < 100_000; i++) OBJECTS.put(i, "x");
            double direct = 1e9, border = 1e9; long sum = 0;
            for (int run = 0; run < 15; run++) {
                long t = System.nanoTime(); for (R r : all) sum += r.topic.length() + r.partition + r.offset + r.timestamp + r.key.length + r.value.length; direct = Math.min(direct, System.nanoTime() - t);
                S s = new S(); s.all = all.iterator(); OBJECTS.put(-1L, s); t = System.nanoTime();
                while (next(-1)) sum += topic(-1).length() + partition(-1) + offset(-1) + timestamp(-1) + key(-1).length + value(-1).length; border = Math.min(border, System.nanoTime() - t);
            }
            System.out.printf("%d bytes: direct %.0f ns, through the border %.0f ns for each record (%d)%n", size, direct / count, border / count, sum % 7);
        }
    }
}
