package dev.kilan.syntax;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** Splits the source into tokens, line by line, and keeps only those line breaks that separate something. */
final class Lexer {

    private static final Set<String> KEYWORDS = Set.of(
        "import", "pub", "record", "enum", "trait", "impl", "type", "fn", "self", "raises",
        "provide", "using", "with", "opaque", "foreign",
        "const", "var", "if", "else", "while", "for", "in", "match", "return", "raise", "break", "continue",
        "catch", "true", "false");

    /** A line continues after these. '>' is missing because it also ends type arguments. */
    static final Set<String> CONTINUES_AFTER = Set.of(
        ",", "(", "[", "{", "=", "=>", "->", "+", "-", "*", "/", "%", "==", "!=", "<", "<=", ">=", "&&", "||", "..", "?", ":", "|", "&", "+=", "-=", "*=", "/=", "%=");

    /** A line continues if the next one starts with these. */
    static final Set<String> CONTINUES_BEFORE = Set.of(
        ")", "]", "}", "{", ".", "->", "?", ":", "using", "raises", "catch", "else");

    private final List<Token> tokens = new ArrayList<>();
    private final List<Diagnostic> diagnostics;
    private LexerContext context = LexerContext.CODE;
    private boolean lineEnded = false;

    private Lexer(List<Diagnostic> diagnostics) {
        this.diagnostics = diagnostics;
    }

    static List<Token> tokenize(String source, List<Diagnostic> diagnostics) {
        return new Lexer(diagnostics).run(source);
    }

    static String[] lines(String source) {
        return source.replace("\r\n", "\n").replace("\r", "\n").split("\n", -1);
    }

    private List<Token> run(String source) {
        String[] lines = lines(source);
        for (int i = 0; i < lines.length; i++) {
            int position = 0;
            while (position < lines[i].length()) {
                position += token(lines[i], position, new Position(i + 1, position + 1));
            }
            endLine(new Position(i + 1, position + 1));
        }
        tokens.add(new Token(TokenType.END, "", new Position(lines.length, lines[lines.length - 1].length() + 1)));
        return tokens;
    }

    /** Reads one token and returns its length. */
    private int token(String line, int position, Position at) {
        for (TokenPattern pattern : context.patterns) {
            String text = pattern.match(line, position);
            if (text != null) {
                if (pattern.type != null) {
                    add(pattern == TokenPattern.NAME ? name(text, at) : new Token(pattern.type, text, at));
                    context = context.after(pattern.type);
                }
                return text.length();
            }
        }
        String character = Character.toString(line.codePointAt(position));
        diagnostics.add(new Diagnostic(at, "unexpected character '" + character + "'", switch (character) {
            case ";" -> "a line break ends a statement";
            case "'" -> "a character is written like 'a', a text like \"a\"";
            case "{" -> "an interpolation cannot contain braces; assign the value to a 'const' first";
            default -> "";
        }));
        return character.length();
    }

    private Token name(String text, Position at) {
        if (KEYWORDS.contains(text)) {
            return new Token(TokenType.KEYWORD, text, at);
        }
        if (Character.isUpperCase(text.charAt(0))) {
            if (text.contains("_")) {
                diagnostics.add(new Diagnostic(at, "'" + text + "' is not in PascalCase", "types and variants are written like 'PolicyStatus'"));
            }
            return new Token(TokenType.TYPE_NAME, text, at);
        }
        if (text.chars().anyMatch(Character::isUpperCase)) {
            String snake = text.replaceAll("(\\p{Lu})", "_$1").toLowerCase();
            diagnostics.add(new Diagnostic(at, "'" + text + "' is not in snake_case", "write '" + snake + "'"));
        }
        return new Token(TokenType.NAME, text, at);
    }

    private void add(Token token) {
        if (lineEnded && !tokens.isEmpty() && !continues(tokens.getLast(), CONTINUES_AFTER) && !continues(token, CONTINUES_BEFORE)) {
            tokens.add(new Token(TokenType.NEWLINE, "", token.at()));
        }
        lineEnded = false;
        tokens.add(token);
    }

    private static boolean continues(Token token, Set<String> texts) {
        return (token.type() == TokenType.SYMBOL || token.type() == TokenType.KEYWORD) && texts.contains(token.text());
    }

    private void endLine(Position at) {
        if (context != LexerContext.CODE) {
            diagnostics.add(new Diagnostic(at, "the string is not closed", "a string ends on the line where it starts"));
            if (context == LexerContext.EXPRESSION) {
                add(new Token(TokenType.EXPRESSION_END, "", at));
            }
            add(new Token(TokenType.STRING_END, "", at));
            context = LexerContext.CODE;
        }
        lineEnded = true;
    }
}
