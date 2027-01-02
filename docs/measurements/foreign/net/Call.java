import java.lang.foreign.*;
import java.lang.invoke.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import static java.lang.foreign.ValueLayout.*;

public class Call {
    static final MemoryLayout BYTES = MemoryLayout.structLayout(ADDRESS, JAVA_LONG), ERROR = MemoryLayout.structLayout(ADDRESS, ADDRESS);
    public static void main(String[] a) throws Throwable {
        long start = System.nanoTime();
        try (Arena arena = Arena.ofConfined()) {
            var library = SymbolLookup.libraryLookup(Path.of("libnet.so").toAbsolutePath(), arena);
            var linker = Linker.nativeLinker();
            MethodHandle open = linker.downcallHandle(library.find("dev_example_net_open").get(), FunctionDescriptor.of(JAVA_LONG, BYTES, JAVA_LONG, ADDRESS));
            MethodHandle send = linker.downcallHandle(library.find("dev_example_net_send").get(), FunctionDescriptor.ofVoid(JAVA_LONG, BYTES, ADDRESS));
            MethodHandle receive = linker.downcallHandle(library.find("dev_example_net_receive").get(), FunctionDescriptor.of(BYTES, JAVA_LONG, ADDRESS));
            MethodHandle close = linker.downcallHandle(library.find("dev_example_net_close").get(), FunctionDescriptor.ofVoid(JAVA_LONG));
            System.out.println("connected to C in " + (System.nanoTime() - start) / 1_000_000 + " ms");
            for (long port : new long[] {8123, 1}) {
                MemorySegment error = arena.allocate(ERROR);
                long handle = (long) open.invoke(bytes(arena, "localhost"), port, error);
                if (!error.get(ADDRESS, 0).equals(MemorySegment.NULL)) {
                    System.out.println(text(error.get(ADDRESS, 0)) + ": " + text(error.get(ADDRESS, 8)));
                    continue;
                }
                send.invoke(handle, bytes(arena, "GET /hello.txt HTTP/1.0\r\n\r\n"), error);
                while (true) {
                    MemorySegment piece = (MemorySegment) receive.invoke((SegmentAllocator) arena, handle, error);
                    long length = piece.get(JAVA_LONG, 8);
                    if (length == 0) break;
                    System.out.print(new String(piece.get(ADDRESS, 0).reinterpret(length).toArray(JAVA_BYTE), StandardCharsets.UTF_8));
                }
                close.invoke(handle);
            }
        }
    }
    static MemorySegment bytes(Arena arena, String text) {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        MemorySegment content = arena.allocate(bytes.length); MemorySegment.copy(bytes, 0, content, JAVA_BYTE, 0, bytes.length);
        MemorySegment result = arena.allocate(BYTES); result.set(ADDRESS, 0, content); result.set(JAVA_LONG, 8, bytes.length); return result;
    }
    static String text(MemorySegment s) { byte[] b = s.reinterpret(1000).toArray(JAVA_BYTE); int n = 0; while (b[n] != 0) n++; return new String(b, 0, n); }
}
