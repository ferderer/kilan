import java.nio.FloatBuffer; import java.util.*; import java.util.concurrent.ConcurrentHashMap;
/** Reading numbers of 32 bits one by one through a handle, against reading them from an array and copying them as a whole. */
public class Access {
    static final Map<Long, Object> OBJECTS = new ConcurrentHashMap<>();
    static double valueAt(long handle, long index) { return ((FloatBuffer) OBJECTS.get(handle)).get((int) index); }
    public static void main(String[] a) {
        int n = 5_000_000; float[] all = new float[n]; for (int i = 0; i < n; i++) all[i] = i % 13; OBJECTS.put(1L, FloatBuffer.wrap(all));
        double direct = 1e18, handle = 1e18, copy = 1e18, sum = 0;
        for (int run = 0; run < 15; run++) {
            long t = System.nanoTime(); double s = 0; for (int i = 0; i < n; i++) s += all[i]; direct = Math.min(direct, System.nanoTime() - t); sum += s;
            t = System.nanoTime(); s = 0; for (int i = 0; i < n; i++) s += valueAt(1, i); handle = Math.min(handle, System.nanoTime() - t); sum += s;
            t = System.nanoTime(); double[] copied = new double[n]; for (int i = 0; i < n; i++) copied[i] = all[i]; s = 0; for (int i = 0; i < n; i++) s += copied[i]; copy = Math.min(copy, System.nanoTime() - t); sum += s;
        }
        System.out.printf("for each number: array %.2f ns, through the handle %.2f ns, copied first %.2f ns (%.0f)%n", direct / n, handle / n, copy / n, sum);
    }
}
