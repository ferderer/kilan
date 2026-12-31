package dev.kilan.syntax;

import dev.kilan.syntax.Parser.Role;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Derives indentation, spaces and blank lines from the tokens. The author decides where a line breaks, except before the '{' of a body:
 * it has its own line if the line before is indented deeper than the start, because nothing else would separate the head from the body.
 */
public final class Formatter {

    /** @param text the source itself if it cannot be parsed */
    public record Result(String text, List<Diagnostic> diagnostics) {}

    /** A token, or a whole string with everything in it. */
    private record Piece(Token token, String text) {

        boolean is(String text) {
            return token.is(text);
        }

        int end() {
            return token.at().column() - 1 + text.length();
        }
    }

    /** @param blank whether an empty line stands before it */
    private record Line(int indent, List<Piece> pieces, String comment, boolean blank) {}

    /** After these, '(' and '[' belong to what stands before. */
    private static final Set<TokenType> CALLABLE = Set.of(TokenType.NAME, TokenType.TYPE_NAME);

    private final Map<Position, Role> roles;
    private final Map<Position, Position> bodies;
    private final List<Line> lines = new ArrayList<>();
    /** The indentation of the line that contains each open bracket. */
    private final Deque<Integer> brackets = new ArrayDeque<>();
    /** The indentation by number of the line in the source. */
    private final Map<Integer, Integer> indents = new HashMap<>();
    /** Comments that wait for the next line, because they are indented like it. */
    private final List<Line> comments = new ArrayList<>();
    private Piece previous;
    private boolean blank = false;

    private Formatter(Parser parser) {
        roles = parser.roles;
        bodies = parser.bodies;
    }

    public static Result format(String source) {
        List<Diagnostic> diagnostics = new ArrayList<>();
        List<Token> tokens = Lexer.tokenize(source, diagnostics);
        Parser parser = new Parser(tokens, diagnostics);
        parser.file();
        return new Result(diagnostics.isEmpty() ? new Formatter(parser).run(Lexer.lines(source), tokens) : source, diagnostics);
    }

    private String run(String[] source, List<Token> tokens) {
        List<List<Piece>> pieces = pieces(source, tokens);
        for (int i = 0; i < source.length; i++) {
            List<Piece> line = pieces.get(i);
            String rest = line.isEmpty() ? source[i] : source[i].substring(line.getLast().end());
            if (!line.isEmpty()) {
                code(line, rest.isBlank() ? "" : rest.startsWith("/") ? " " + rest.stripTrailing() : rest.stripTrailing());
            } else if (rest.isBlank()) {
                blank = true;
            } else {
                comments.add(new Line(0, List.of(), rest.strip(), takeBlank()));
            }
        }
        placeComments(inside());
        StringBuilder text = new StringBuilder();
        for (Line line : lines) {
            text.append(line.blank() && !text.isEmpty() ? "\n" : "").append("    ".repeat(line.indent()));
            for (int i = 0; i < line.pieces().size(); i++) {
                Piece piece = line.pieces().get(i);
                text.append(i > 0 && isSpaced(line.pieces().get(i - 1), piece) ? " " : "").append(piece.text());
            }
            text.append(line.comment()).append('\n');
        }
        return text.toString();
    }

    private static List<List<Piece>> pieces(String[] source, List<Token> tokens) {
        List<List<Piece>> result = new ArrayList<>();
        for (String line : source) {
            result.add(new ArrayList<>());
        }
        for (int i = 0; tokens.get(i).type() != TokenType.END; i++) {
            Token token = tokens.get(i);
            if (token.type() == TokenType.NEWLINE) {
                continue;
            }
            int start = token.at().column() - 1;
            int end = start + token.text().length();
            if (token.type() == TokenType.STRING_START) {
                while (tokens.get(i).type() != TokenType.STRING_END) {
                    i++;
                }
                end = tokens.get(i).at().column();
            }
            int line = token.at().line() - 1;
            result.get(line).add(new Piece(token, source[line].substring(start, end)));
        }
        return result;
    }

    // Lines

    private void code(List<Piece> line, String comment) {
        Piece first = line.getFirst();
        Position head = bodies.get(first.token().at());
        if (head != null && comments.isEmpty() && lines.getLast().comment().isEmpty() && lines.getLast().indent() <= indents.get(head.line())) {
            // Nothing separates this '{' from the line before, so it goes to its end
            blank = false;
            Line before = lines.removeLast();
            List<Piece> joined = new ArrayList<>(before.pieces());
            joined.addAll(line);
            follow(line, before.indent());
            lines.add(new Line(before.indent(), joined, comment, before.blank()));
            indents.put(first.token().at().line(), before.indent());
            return;
        }
        int indent = head != null ? indents.get(head.line()) : indent(first);
        placeComments(head != null || isClosing(first) ? inside() : indent);
        indents.putIfAbsent(first.token().at().line(), indent);
        for (int i = 1; i < line.size(); i++) {
            Position start = bodies.get(line.get(i).token().at());
            if (start != null && indents.get(start.line()) < indent && !isClosed(line.subList(i, line.size()))) {
                add(indent, line.subList(0, i), "", head == null && takeBlank());
                code(line.subList(i, line.size()), comment);
                return;
            }
        }
        add(indent, line, comment, takeBlank() && head == null);
    }

    private void add(int indent, List<Piece> pieces, String comment, boolean blank) {
        lines.add(new Line(indent, pieces, comment, blank));
        follow(pieces, indent);
    }

    private void placeComments(int indent) {
        comments.forEach(c -> lines.add(new Line(indent, List.of(), c.comment(), c.blank())));
        comments.clear();
    }

    private boolean takeBlank() {
        boolean result = blank;
        blank = false;
        return result;
    }

    /** The indentation of a line that starts with this piece. */
    private int indent(Piece first) {
        if (isClosing(first)) {
            return brackets.peek();
        }
        boolean continues = previous != null && isContinued(previous)
            || Lexer.CONTINUES_BEFORE.contains(first.text()) && first.is(first.text()) && !first.is("else") && !first.is("{");
        return inside() + (continues ? 1 : 0);
    }

    private static boolean isSeparator(Piece piece) {
        return piece.is(",") || piece.is("(") || piece.is("[") || piece.is("{");
    }

    private boolean isContinued(Piece last) {
        return last.is(last.text()) && Lexer.CONTINUES_AFTER.contains(last.text()) && !isSeparator(last) && !isType(last);
    }

    private int inside() {
        return brackets.isEmpty() ? 0 : brackets.peek() + 1;
    }

    /** Several brackets that open in one line are one level. */
    private void follow(List<Piece> pieces, int indent) {
        for (Piece piece : pieces) {
            if (isOpening(piece)) {
                brackets.push(indent);
            } else if (isClosing(piece)) {
                brackets.pop();
            }
        }
        previous = pieces.getLast();
    }

    /** Whether the first bracket is closed within the pieces. */
    private boolean isClosed(List<Piece> pieces) {
        int depth = 0;
        for (Piece piece : pieces) {
            depth += isOpening(piece) ? 1 : isClosing(piece) ? -1 : 0;
            if (depth == 0) {
                return true;
            }
        }
        return false;
    }

    private boolean isOpening(Piece piece) {
        return piece.is("(") || piece.is("[") || piece.is("{") || piece.is("<") && isType(piece);
    }

    private boolean isClosing(Piece piece) {
        return piece.is(")") || piece.is("]") || piece.is("}") || piece.is(">") && isType(piece);
    }

    // Spaces

    private boolean isType(Piece piece) {
        return roles.get(piece.token().at()) == Role.TYPE_BRACKET;
    }

    private boolean isSpaced(Piece left, Piece right) {
        if (left.is("(") || left.is("[") || left.is(".") || left.is("..") || left.is("<") && isType(left) || roles.get(left.token().at()) == Role.SIGN
            || right.is(")") || right.is("]") || right.is(",") || right.is(".") || right.is("..") || isType(right)
            || left.is("{") && right.is("}")) {
            return false;
        }
        if (right.is(":")) {
            return roles.get(right.token().at()) == Role.CHOICE;
        }
        return !(right.is("(") || right.is("["))
            || !(CALLABLE.contains(left.token().type()) || left.is("self") || left.is("fn") || left.is(")") || left.is("]") || isType(left));
    }
}
