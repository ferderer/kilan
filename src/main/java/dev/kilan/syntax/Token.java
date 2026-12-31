package dev.kilan.syntax;

record Token(TokenType type, String text, Position at) {

    boolean is(String text) {
        return (type == TokenType.SYMBOL || type == TokenType.KEYWORD) && this.text.equals(text);
    }

    String describe() {
        return switch (type) {
            case NAME, TYPE_NAME, KEYWORD, SYMBOL, INTEGER, DECIMAL, FLOAT -> "'" + text + "'";
            default -> type.description;
        };
    }
}
