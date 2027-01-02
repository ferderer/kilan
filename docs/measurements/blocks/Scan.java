import java.nio.file.*; import java.util.*;
/** What it costs to follow the context of HTML while a page is written, in comparison with writing the text. */
public class Scan {
    static final int N = 20000;
    public static void main(String[] a) throws Exception {
        String page = Files.readString(Path.of(a[0]));
        while (page.length() < 20000) page += page;
        String[] parts = page.split("(?<=>)");
        StringBuilder out = new StringBuilder(64000);
        for (int round = 0; round < 5; round++) {
            long t = System.nanoTime(); int sum = 0;
            for (int i = 0; i < N; i++) { out.setLength(0); for (String p : parts) out.append(p); sum += out.length(); }
            long write = System.nanoTime() - t; t = System.nanoTime(); int state = 0;
            for (int i = 0; i < N; i++) for (String p : parts) state = scan(state, p);
            long scan = System.nanoTime() - t;
            System.out.printf("%d characters in %d parts: writing %.1f us, following the context %.1f us (%d)%n", page.length(), parts.length, write / 1e3 / N, scan / 1e3 / N, sum + state);
        }
    }
    static int scan(int state, String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (state) {
                case 0 -> { if (c == '<') state = 1; }
                case 1 -> { if (c == '>') state = 0; else if (c == '=') state = 2; }
                case 2 -> { if (c == '"') state = 3; else if (c == '\'') state = 4; else if (c == '>') state = 0; else if (c == ' ') state = 1; }
                case 3 -> { if (c == '"') state = 1; }
                default -> { if (c == '\'') state = 1; }
            }
        }
        return state;
    }
}
