package dev.kilan.syntax;

enum TokenType {
    NAME("a name"),
    TYPE_NAME("a type or variant name"),
    KEYWORD("a keyword"),
    SYMBOL("a symbol"),
    INTEGER("a number"),
    DECIMAL("a number"),
    FLOAT("a number"),
    CHARACTER("a character"),  // or a byte
    STRING_START("a string"),
    STRING_END("the end of the string"),
    TEXT("text"),               // static part of a string
    STRING("a string"),         // plain string inside an interpolation
    EXPRESSION_START("'{'"),    // interpolation
    EXPRESSION_END("'}'"),
    NEWLINE("a new line"),
    END("the end of the file");

    final String description;

    TokenType(String description) {
        this.description = description;
    }
}
