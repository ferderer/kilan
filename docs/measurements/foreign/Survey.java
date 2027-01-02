import java.lang.reflect.*;
import java.util.*;
import java.util.stream.*;

/** Sorts the functions of an interface by what their types need to cross the border. */
public class Survey {
    static final Set<Class<?>> BASIC = Set.of(void.class, boolean.class, int.class, long.class, short.class, double.class, float.class, String.class, byte[].class, Integer.class, Long.class);
    public static void main(String[] names) throws Exception {
        for (String name : names) {
            Map<String, Set<String>> found = new TreeMap<>();
            Class<?> c = Class.forName(name);
            for (Method m : c.getMethods()) {
                if (m.getDeclaringClass() == Object.class || Modifier.isStatic(m.getModifiers())) continue;
                List<Class<?>> types = new ArrayList<>(List.of(m.getParameterTypes())); types.add(m.getReturnType());
                String kind = types.stream().anyMatch(t -> callback(t)) ? "4 callback" : types.stream().allMatch(BASIC::contains) ? "1 basic"
                    : types.stream().allMatch(t -> BASIC.contains(t) || data(t)) ? "2 data" : "3 other object";
                found.computeIfAbsent(kind, k -> new TreeSet<>()).add(m.getName() + Arrays.stream(m.getParameterTypes()).map(Class::getSimpleName).collect(Collectors.joining(",", "(", ")")) + ":" + m.getReturnType().getSimpleName());
            }
            System.out.println("== " + c.getSimpleName() + " " + found.entrySet().stream().map(e -> e.getKey() + " " + e.getValue().size()).collect(Collectors.joining(", ")));
            found.forEach((k, v) -> { if (!k.startsWith("1") && !(v.size() > 40)) System.out.println("  " + k + ": " + String.join("  ", v)); });
        }
    }
    static boolean callback(Class<?> t) { return t.getSimpleName().matches(".*(Callback|Listener|Interceptor|Partitioner)") || t.getName().startsWith("java.util.function"); }
    static boolean data(Class<?> t) { return Collection.class.isAssignableFrom(t) || Map.class.isAssignableFrom(t) || t.getSimpleName().matches("Duration|Instant|BigDecimal|Date|Time|Timestamp|OptionalLong|TopicPartition|.*Record|.*Records|.*Metadata|.*Offset.*|Uuid|Object|Calendar") || t.isArray() || t.isPrimitive() || t.isEnum(); }
}
