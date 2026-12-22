package dev.kilan;

import dev.kilan.syntax.Diagnostic;
import dev.kilan.syntax.Parser;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Command line: {@code kilan check <file>...}. So far it checks the syntax only. */
public final class Main {

    private Main() {}

    public static void main(String[] args) throws IOException {
        if (args.length < 2 || !args[0].equals("check")) {
            System.err.println("usage: kilan check <file>...");
            System.exit(2);
        }
        boolean failed = false;
        for (int i = 1; i < args.length; i++) {
            for (Diagnostic diagnostic : Parser.parse(Files.readString(Path.of(args[i]))).diagnostics()) {
                System.out.println(args[i] + ":" + diagnostic);
                failed = true;
            }
        }
        System.exit(failed ? 1 : 0);
    }
}
