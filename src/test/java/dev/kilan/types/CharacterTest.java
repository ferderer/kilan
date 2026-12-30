package dev.kilan.types;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.kilan.names.Program;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class CharacterTest {

    @ParameterizedTest
    @CsvSource(delimiter = '~', quoteCharacter = '`', value = {
        "const x = c >= '0' && c <= '9' && b > b'\\x0F'~ ``",
        "const x = '\\u{1F600}'~ ``",
        "const x = c == b~ 'Char' and 'Byte' are never equal",
        "const x = 'a' + 1~ '+' does not work with 'Char' and 'Int' ('code' returns the number of a character)",
        "const x = b + b~ '+' does not work with 'Byte' and 'Byte' ('to_int' returns the number of a byte)",
        "const x = t[0]~ 'String' has no elements to access with '[...]' ('chars' offers the characters of a text, 'bytes' its bytes in UTF-8)",
        "for x in t { print(\"{x}\") }~ 'for' cannot go through 'String' ('chars' offers the characters of a text, 'bytes' its bytes in UTF-8)",
        "const x = 'ab'~ a 'Char' contains exactly one character (a text is written in double quotes)",
        "const x = 'e\u0301'~ a 'Char' contains exactly one character (this one consists of a letter and a separate accent)",
        "const x = b'ä'~ a 'Byte' is one ASCII character or two hexadecimal digits (as in b'a' or b'\\xFF')",
        "const x: Char = \"a\"~ expected 'Char', found 'String' (a character is written like 'a')",
        "const x: Byte = 'a'~ expected 'Byte', found 'Char' (a byte is written like b'a' or b'\\xFF')",
        "const x = '\\u{D800}'~ this is not the number of a character (write it in hexadecimal digits, as in \\u{E4}; the largest is 10FFFF)",
        "const x: Map<Char, Int> = ['a': 1, 'a': 2]~ the key Char 'a' occurs twice",
    })
    void checksCharactersAndBytes(String statement, String message) {
        String source = "import skl { print }\nimport skl.collections { Map }\nfn f(t: String, c: Char, b: Byte) {\n" + statement + "\n}";
        assertEquals(message, Program.check(Map.of("main.kl", source)).stream().map(f -> f.toString().replaceFirst("^main\\.kl:\\d+:\\d+: ", ""))
            .collect(Collectors.joining("; ")));
    }
}
