package dev.kilan.syntax;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** All lexical patterns. A pattern without a type is skipped. */
enum TokenPattern {
    WHITESPACE("[ \\t]+", null),
    COMMENT("//.*", null),
    FLOAT("[0-9][0-9_]*(?:\\.[0-9][0-9_]*)?[eE][+-]?[0-9]+", TokenType.FLOAT),
    DECIMAL("[0-9][0-9_]*\\.[0-9][0-9_]*", TokenType.DECIMAL),
    INTEGER("[0-9][0-9_]*", TokenType.INTEGER),
    CHARACTER("b?'(?:\\\\u\\{[^}']*\\}|\\\\.|[^'\\\\])*'", TokenType.CHARACTER),
    NAME("[\\p{L}_][\\p{L}\\p{N}_]*", TokenType.NAME),
    OPERATOR("=>|->|[-+*/%]=|==|!=|<=|>=|&&|\\|\\||\\.\\.|[-+*/%!<>=?:.,()\\[\\]|&]", TokenType.SYMBOL),
    BRACE("[{}]", TokenType.SYMBOL),
    STRING_START("\"", TokenType.STRING_START),
    STRING_END("\"", TokenType.STRING_END),
    TEXT("(?:[^\"{\\\\]|\\\\u\\{[^}\"]*\\}|\\\\.)+", TokenType.TEXT),
    STRING("\"(?:[^\"{\\\\]|\\\\u\\{[^}\"]*\\}|\\\\.)*\"", TokenType.STRING),
    EXPRESSION_START("\\{", TokenType.EXPRESSION_START),
    EXPRESSION_END("\\}", TokenType.EXPRESSION_END);

    final TokenType type;
    private final Pattern pattern;

    TokenPattern(String regex, TokenType type) {
        this.pattern = Pattern.compile(regex);
        this.type = type;
    }

    String match(String line, int position) {
        Matcher matcher = pattern.matcher(line).region(position, line.length());
        return matcher.lookingAt() ? matcher.group() : null;
    }
}
