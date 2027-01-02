import dev.kilan.names.Program;
import java.util.Arrays;
import java.util.Map;

/** How long the prototype needs to check the SKL from its source: java -cp target/classes docs/measurements/packages/CheckTime.java */
public class CheckTime {

    public static void main(String[] args) {
        long[] times = new long[60];
        for (int i = 0; i < times.length; i++) {
            long begin = System.nanoTime();
            if (!Program.check(Map.of("main.kl", "fn main() {}")).isEmpty()) {
                throw new IllegalStateException();
            }
            times[i] = System.nanoTime() - begin;
        }
        long first = times[0];
        long[] warm = Arrays.copyOfRange(times, 40, 60);
        Arrays.sort(warm);
        System.out.printf("first %d ms, warm %d ms%n", first / 1_000_000, warm[10] / 1_000_000);
    }
}
