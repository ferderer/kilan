package dev.kilan.syntax;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class LexerTest {

    private final List<Diagnostic> diagnostics = new ArrayList<>();

    /** Token texts separated by blanks; a line break that counts is shown as '/'. */
    private String lex(String source) {
        return Lexer.tokenize(source, diagnostics).stream()
            .filter(t -> t.type() != TokenType.END)
            .map(t -> t.type() == TokenType.NEWLINE ? "/" : t.text())
            .collect(Collectors.joining(" "));
    }

    @Test
    void separatesStatementsByLineBreaks() {
        assertEquals("a / b", lex("a\n\n// comment\n\nb\n"));
        assertEquals("a / b", lex("a\r\nb"));
    }

    @Test
    void continuesALineAfterAnOperatorOrBeforeADot() {
        assertEquals("a + b", lex("a +\n b"));
        assertEquals("a . b ( )", lex("a\n    .b()"));
        assertEquals("fn f ( ) raises E {", lex("fn f()\n    raises E {"));
        assertEquals("fn f ( ) {", lex("fn f()\n{"));
        assertEquals("[ 1 , ]", lex("[\n  1,\n]"));
        assertEquals("fn f ( ) -> Vector < Int > / fn", lex("fn f() -> Vector<Int>\nfn"));
    }

    @Test
    void distinguishesNumbersAndRanges() {
        assertEquals("0 .. 10", lex("0..10"));
        assertEquals("1_000.50", lex("1_000.50"));
    }

    @Test
    void splitsStringsAtInterpolations() {
        assertEquals("\" Hi  { name . join ( \", \" ) } ! \"", lex("\"Hi {name.join(\", \")}!\""));
        assertEquals("\" \\{x} // no comment \"", lex("\"\\{x} // no comment\""));
    }

    @Test
    void reportsTheSpellingOfNames() {
        lex("customerName\nIO_ERROR\nprämie_brutto");
        assertEquals("[1:1: 'customerName' is not in snake_case (write 'customer_name'), "
            + "2:1: 'IO_ERROR' is not in PascalCase (types and variants are written like 'PolicyStatus')]", diagnostics.toString());
    }

    @Test
    void continuesAfterUnknownCharactersAndOpenStrings() {
        assertEquals("a / \" b  / \" { c   / d", lex("a;\n\"b\n\"{c\nd"));
        assertEquals(List.of(new Position(1, 2), new Position(2, 3), new Position(3, 4)), diagnostics.stream().map(Diagnostic::at).toList());
    }
}
