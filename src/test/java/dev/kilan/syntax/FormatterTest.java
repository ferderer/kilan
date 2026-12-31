package dev.kilan.syntax;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class FormatterTest {

    /** Also checks that the meaning stays, and that a second run changes nothing. */
    private static String format(String source) {
        Formatter.Result result = Formatter.format(source);
        assertEquals(List.of(), result.diagnostics());
        assertEquals(tokens(source), tokens(result.text()));
        assertEquals(result.text(), Formatter.format(result.text()).text());
        return result.text();
    }

    private static List<String> tokens(String source) {
        return Lexer.tokenize(source, new ArrayList<>()).stream().map(t -> t.type() + " " + t.text()).toList();
    }

    private static List<Path> sources() throws IOException {
        List<Path> result = new ArrayList<>();
        for (String root : List.of("src/main/resources", "src/test/resources", "example")) {
            try (Stream<Path> files = Files.walk(Path.of(root))) {
                files.filter(f -> f.toString().endsWith(".kl")).forEach(result::add);
            }
        }
        return result;
    }

    @Test
    void allSourcesHaveTheForm() throws IOException {
        for (Path file : sources()) {
            assertEquals(Files.readString(file), format(Files.readString(file)), file.toString());
        }
    }

    @Test
    void restoresADestroyedLayout() throws IOException {
        Random random = new Random(7);
        for (Path file : sources()) {
            String source = Files.readString(file);
            StringBuilder destroyed = new StringBuilder("\n".repeat(random.nextInt(3)));
            for (String line : source.split("\n")) {
                String text = line.strip();
                // Spaces in texts, and those before a comment, belong to the author
                if (!text.contains("\"") && !text.contains("'") && !text.contains("//")) {
                    text = text.replace(" ", " ".repeat(1 + random.nextInt(3)));
                }
                destroyed.append(" ".repeat(random.nextInt(9))).append(text).append(" ".repeat(random.nextInt(2))).append(line.isEmpty() ? "\n".repeat(1 + random.nextInt(2)) : "\n");
            }
            assertEquals(source, format(destroyed.toString()), file.toString());
        }
    }

    @Test
    void separatesTheBodyFromAContinuedHead() {
        assertEquals("""
            fn f(a: Int)
                using (b: B)
                raises E
            {
                if a == 1 &&
                    b.c
                {
                    return
                }
            }
            """, format("""
            fn f(a: Int)
              using (b: B)
              raises E {
              if a == 1 &&
                b.c {
                return
              }
            }
            """));
    }

    @Test
    void joinsTheBodyWithAnyOtherHead() {
        assertEquals("""
            fn f(
                a: Int,
            ) -> Int {
                while a > 1 {
                    g()
                }
            }
            """, format("fn f(\na: Int,\n) -> Int\n\n{\nwhile a > 1\n{\ng()\n}\n}"));
        assertEquals("fn f() // why\n{\n    g()\n}\n", format("fn f() // why\n{\ng()\n}"));
        assertEquals("fn f()\n    raises E { g() }\n", format("fn f()\nraises E { g() }"));
    }

    @Test
    void distinguishesTypesSignsAndChoices() {
        assertEquals("const a: Map<A, B<C>> = f<Int>(-1 - -b) < c ? d : [1, -2][0]\n",
            format("const a:Map < A,B<C> > =f< Int >( - 1- -b )<c?d:[ 1,-2 ] [ 0 ]"));
        assertEquals("const a = x => !x.b && (c..d) == e\n", format("const a=x=>! x . b&&( c .. d )==e"));
    }

    @Test
    void indentsWhatContinuesAndSeveralBracketsOnce() {
        assertEquals("""
            fn f() {
                items
                    .map(x => {
                        g(x)
                    })
                    // before the next
                    .filter(y)
                // last
            }
            """, format("fn f() {\nitems\n.map(x => {\ng(x)\n})\n// before the next\n.filter(y)\n// last\n}"));
    }

    @Test
    void indentsRecordsInAListLikeAnyItem() {
        assertEquals("const a: Vector<B> = [\n    { c: 1 },\n    { c: 2 },\n]\n", format("const a: Vector<B> = [\n{ c: 1 },\n{ c: 2 },\n]"));
    }

    @Test
    void keepsTextsAndTheDistanceOfComments() {
        assertEquals("const a = \"{ b+1 }  // c\"   // d\nconst e = 'f' // g\n", format("const a=\"{ b+1 }  // c\"   // d  \nconst e='f'// g"));
    }

    @Test
    void leavesAloneWhatCannotBeParsed() {
        Formatter.Result result = Formatter.format("fn  f( {");
        assertEquals("fn  f( {", result.text());
        assertEquals(1, result.diagnostics().size());
    }

    @Test
    void acceptsAnEmptyFile() {
        assertEquals("", format(""));
        assertEquals("// only\n", format("\n\n// only\n\n"));
    }
}
