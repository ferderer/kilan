package dev.kilan.syntax;

import static dev.kilan.syntax.TokenPattern.*;

import java.util.List;

/**
 * The patterns that apply at a point of the source, in order of precedence.
 * The contexts are flat: an interpolation contains neither braces nor another interpolation.
 */
enum LexerContext {
    CODE(WHITESPACE, COMMENT, FLOAT, DECIMAL, INTEGER, CHARACTER, NAME, OPERATOR, BRACE, STRING_START),
    TEXT(TokenPattern.TEXT, STRING_END, EXPRESSION_START),
    EXPRESSION(WHITESPACE, FLOAT, DECIMAL, INTEGER, CHARACTER, NAME, OPERATOR, STRING, EXPRESSION_END);

    final List<TokenPattern> patterns;

    LexerContext(TokenPattern... patterns) {
        this.patterns = List.of(patterns);
    }

    LexerContext after(TokenType type) {
        return switch (type) {
            case STRING_START, EXPRESSION_END -> TEXT;
            case EXPRESSION_START -> EXPRESSION;
            case STRING_END -> CODE;
            default -> this;
        };
    }
}
