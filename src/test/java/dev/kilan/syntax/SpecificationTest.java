package dev.kilan.syntax;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/** Keeps docs/Kilan-Core.md and the parser in step: every example in the document must parse. */
class SpecificationTest {

    private static final Pattern EXAMPLE = Pattern.compile("```kl\n(.*?)```", Pattern.DOTALL);
    private static final Pattern DECLARATION = Pattern.compile("(//[^\n]*\n)*(pub|default|provide|opaque|pure|foreign|import|record|enum|trait|type|impl|fn|test|verify)\\b.*", Pattern.DOTALL);

    @Test
    void parsesAllExamples() throws IOException {
        List<String> examples = EXAMPLE.matcher(Files.readString(Path.of("docs/Kilan-Core.md"))).results().map((MatchResult m) -> m.group(1)).toList();
        assertTrue(examples.size() > 20);
        for (String example : examples) {
            String source = DECLARATION.matcher(example).matches() ? example : "fn example() {\n" + example + "}";
            assertEquals(List.of(), Parser.parse(source).diagnostics(), example);
        }
    }
}
