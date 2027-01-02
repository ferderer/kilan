package dev.kilan.syntax;

import dev.kilan.syntax.Ast.*;
import java.math.BigDecimal;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Supplier;

/**
 * Recursive descent parser with one method per grammar rule. Binary operators are parsed by binding strength.
 * After an error the parser continues with the next statement, arm or declaration, so one run reports several errors.
 */
public final class Parser {

    /** The tree lacks everything that could not be parsed. */
    public record Result(File file, SourceText text, List<Diagnostic> diagnostics) {}

    private static final Map<String, Integer> BINDING_STRENGTH = Map.ofEntries(
        Map.entry("||", 1),
        Map.entry("&&", 2),
        Map.entry("==", 3), Map.entry("!=", 3), Map.entry("<", 3), Map.entry("<=", 3), Map.entry(">", 3), Map.entry(">=", 3),
        Map.entry("..", 4),
        Map.entry("+", 5), Map.entry("-", 5),
        Map.entry("*", 6), Map.entry("/", 6), Map.entry("%", 6));

    private static final Set<String> COMBINED = Set.of("+=", "-=", "*=", "/=", "%=");
    private static final int COMPARISON = 3;
    private static final int RANGE = 4;

    /** Words of other languages, with what Kilan uses instead. */
    private static final Map<String, String> FOREIGN_WORDS = Map.ofEntries(
        Map.entry("let", "use 'const' or 'var'"),
        Map.entry("val", "use 'const'"),
        Map.entry("struct", "use 'record'"),
        Map.entry("class", "use 'record' and functions with 'self'"),
        Map.entry("interface", "use 'trait'"),
        Map.entry("func", "use 'fn'"),
        Map.entry("function", "use 'fn'"),
        Map.entry("def", "use 'fn'"),
        Map.entry("switch", "use 'match'"),
        Map.entry("do", "use 'while'"),
        Map.entry("try", "put the statements into a function and use 'catch' on its call"),
        Map.entry("throw", "use 'raise'"));

    private static final class SyntaxError extends RuntimeException {
        final transient Diagnostic diagnostic;

        SyntaxError(Diagnostic diagnostic) {
            super(diagnostic.message(), null, false, false);
            this.diagnostic = diagnostic;
        }
    }

    private final List<Token> tokens;
    private final List<Diagnostic> diagnostics;
    private int index = 0;

    /** Set in the head of if, while, for and match, where '{' after a type name starts the block. */
    private boolean inHead = false;

    /** What the {@link Formatter} cannot see in a token: '<' and '>' of types, the sign of a number, ':' after '?'. */
    enum Role { TYPE_BRACKET, SIGN, CHOICE }

    final Map<Position, Role> roles = new HashMap<>();
    /** The '{' of functions, statements and types, each with the start of what it belongs to. */
    final Map<Position, Position> bodies = new HashMap<>();
    /** What stands on lines of its own, such as a declaration with its 'pub': where it starts and where it ends. */
    final NavigableMap<Position, Position> ends = new TreeMap<>();

    Parser(List<Token> tokens, List<Diagnostic> diagnostics) {
        this.tokens = tokens;
        this.diagnostics = diagnostics;
    }

    public static Result parse(String source) {
        List<Diagnostic> diagnostics = new ArrayList<>();
        Parser parser = new Parser(Lexer.tokenize(source, diagnostics), diagnostics);
        File file = parser.file();
        diagnostics.sort((a, b) -> a.at().line() != b.at().line()
            ? Integer.compare(a.at().line(), b.at().line())
            : Integer.compare(a.at().column(), b.at().column()));
        return new Result(file, new SourceText(Lexer.lines(source), parser.ends, parser.bodies), List.copyOf(diagnostics));
    }

    // Declarations

    File file() {
        Position at = here();
        List<Import> imports = new ArrayList<>();
        List<Declaration> declarations = new ArrayList<>();
        sequence(null, () -> {
            boolean exported = accept("pub");
            if (at("import")) {
                if (!declarations.isEmpty()) {
                    throw error("imports must come before all declarations", "");
                }
                if (exported) {
                    throw error("an import cannot be 'pub'", "declare the name where it has to be visible");
                }
                return imports.add(importNames());
            }
            return declarations.add(declaration(exported));
        });
        return new File(at, List.copyOf(imports), List.copyOf(declarations));
    }

    private Import importNames() {
        Position at = expect("import");
        List<String> module = new ArrayList<>();
        do {
            module.add(name());
        } while (accept("."));
        expect("{");
        return new Import(at, List.copyOf(module), list("}", this::importedName));
    }

    private ImportedName importedName() {
        Position at = current().at();
        boolean isType = at(TokenType.TYPE_NAME);
        String name = isType ? typeName() : name();
        return new ImportedName(at, name, acceptName("as") ? Optional.of(isType ? typeName() : name()) : Optional.empty());
    }

    private Declaration declaration(boolean exported) {
        rejectForeignWord();
        Position at = here();
        if (acceptName("default")) {
            if (!at("provide")) {
                throw error("expected 'provide' after 'default', found " + current().describe(), "only a 'provide' function can be a default");
            }
            return provided(exported, Visibility.PROVIDED_BY_DEFAULT);
        }
        if (acceptName("pure")) {
            if (!at("foreign")) {
                throw error("only a foreign function states 'pure'", "the compiler finds it out for all others");
            }
            return foreign(at, exported, true);
        }
        if (at(TokenType.NAME) && (current().text().equals("test") || current().text().equals("verify"))) {
            if (exported) {
                throw error("a test cannot be 'pub'", "nothing can call it");
            }
            return test(at, next().text().equals("verify"));
        }
        return switch (current().type() == TokenType.KEYWORD ? current().text() : "") {
            case "record", "opaque" -> {
                if (at("opaque") && !exported) {
                    throw error("only a 'pub' record can be opaque", "without 'pub' it is visible only in this file anyway");
                }
                boolean opaque = accept("opaque");
                expect("record");
                yield new RecordDeclaration(at, exported, opaque, typeName(), typeParameters(), at("{") ? braced(at, this::field) : List.of());
            }
            case "enum" -> {
                next();
                String name = typeName();
                if (at("<")) {
                    throw error("an enum has no type parameters", "for cases with different data use 'type A = B | C' with records");
                }
                Optional<Type> underlying = accept(":") ? Optional.of(type()) : Optional.empty();
                yield new EnumDeclaration(at, exported, name, underlying, braced(at, this::variant));
            }
            case "type" -> {
                next();
                String name = typeName();
                List<TypeParameter> typeParameters = typeParameters();
                expect("=");
                yield new TypeDeclaration(at, exported, name, typeParameters, type());
            }
            case "trait" -> {
                next();
                yield new TraitDeclaration(at, exported, typeName(), typeParameters(), bounds(), body(at, this::traitItem));
            }
            case "impl" -> {
                if (exported) {
                    throw error("'impl' cannot be 'pub'", "it is visible wherever its trait and type are");
                }
                next();
                List<TypeParameter> typeParameters = typeParameters();
                Type trait = simpleType();
                expect("for");
                yield new ImplDeclaration(at, typeParameters, trait, simpleType(), body(at, this::implItem));
            }
            case "fn" -> function(exported ? Visibility.EXPORTED : Visibility.PRIVATE);
            case "foreign" -> foreign(at, exported, false);
            case "provide" -> provided(exported, Visibility.PROVIDED);
            case "const" -> new ValueDeclaration(at, exported, binding());
            case "var" -> throw error("a module has no variables", "use 'const', or pass the value to the functions that need it");
            default -> throw error("expected a declaration, found " + current().describe(), "");
        };
    }

    private FunctionDeclaration foreign(Position at, boolean exported, boolean pure) {
        expect("foreign");
        Signature signature = signature();
        if (at("{")) {
            throw error("a foreign function has no body", "");
        }
        return new FunctionDeclaration(at, exported ? Visibility.EXPORTED : Visibility.PRIVATE, pure, signature, Optional.empty());
    }

    private TestDeclaration test(Position at, boolean outside) {
        String name = name();
        if (!at("{")) {
            throw error("expected '{' after the name of the test, found " + current().describe(), "a test has only a name and a body");
        }
        Signature signature = new Signature(at, name, List.of(), List.of(), List.of(), Optional.empty(), false, Optional.empty());
        return new TestDeclaration(at, outside, new FunctionDeclaration(at, Visibility.PRIVATE, false, signature, Optional.of(block(at))));
    }

    private FunctionDeclaration provided(boolean exported, Visibility visibility) {
        if (exported) {
            throw error("'provide' and 'pub' cannot be combined", "only the compiler calls these functions");
        }
        expect("provide");
        if (at(TokenType.NAME) && current().text().equals("default")) {
            throw error("'default' stands before 'provide'", "write 'default provide fn'");
        }
        return function(visibility);
    }

    private Field field() {
        Position at = here();
        String name = name();
        expect(":");
        return new Field(at, name, type(), accept("=") ? Optional.of(expression()) : Optional.empty());
    }

    private Variant variant() {
        return new Variant(here(), typeName(), accept("(") ? list(")", this::expression) : List.of());
    }

    private TraitItem traitItem() {
        Position at = here();
        if (accept("type")) {
            return new AssociatedType(at, typeName(), bounds());
        }
        boolean replaceable = acceptName("default");
        Signature signature = signature();
        if (replaceable && !at("{")) {
            throw error("a function with 'default' needs a body", "without 'default' every 'impl' must implement it");
        }
        return replaceable || at("{") ? new TraitFunction(at, replaceable, signature, block(at)) : signature;
    }

    private ImplItem implItem() {
        Position at = here();
        if (!accept("type")) {
            return function(Visibility.PRIVATE);
        }
        String name = typeName();
        expect("=");
        return new TypeDefinition(at, name, type());
    }

    private FunctionDeclaration function(Visibility visibility) {
        Position at = here();
        return new FunctionDeclaration(at, visibility, false, signature(), Optional.of(block(at)));
    }

    private Signature signature() {
        Position at = expect("fn");
        String name = name();
        List<TypeParameter> typeParameters = typeParameters();
        expect("(");
        List<Parameter> parameters = list(")", this::parameter);
        boolean returnsPlace = at("->") && tokens.get(index + 1).is("var");
        if (returnsPlace) {
            index += 2;
        }
        Optional<Type> result = returnsPlace ? Optional.of(type()) : result();
        return new Signature(at, name, typeParameters, parameters, requirements(this::usingParameter), result, returnsPlace, raises());
    }

    /** The 'using' of a signature. It stands after the result. */
    private <T> List<T> requirements(Supplier<T> item) {
        List<T> required = using(item);
        if (!required.isEmpty() && at("->")) {
            throw error("the result must come before 'using'", "write '-> Policy using (db: Database)'");
        }
        return required;
    }

    private <T> List<T> using(Supplier<T> item) {
        if (!accept("using")) {
            return List.of();
        }
        expect("(");
        return list(")", item);
    }

    private Parameter usingParameter() {
        if (at("self")) {
            throw error("'self' cannot stand in 'using'", "");
        }
        if (at("var")) {
            throw error("a service cannot be 'var'", "it keeps its state behind a 'Ref'");
        }
        return service();
    }

    /** What the compiler supplies: {@code db: Database} or {@code routes: all Route}. */
    private Parameter service() {
        Position at = here();
        String name = name();
        expect(":");
        Position start = here();
        return new Parameter(at, false, name, Optional.of(acceptName("all") ? new AllType(start, type()) : type()));
    }

    private Parameter parameter() {
        Position at = here();
        if (at(TokenType.NAME) && current().text().equals("mut") && !tokens.get(index + 1).is(":")) {
            throw error("'mut' does not exist in Kilan", "write 'var' before a parameter that the function changes");
        }
        boolean mutable = accept("var");
        if (accept("self")) {
            return new Parameter(at, mutable, "self", accept(":") ? Optional.of(type()) : Optional.empty());
        }
        String name = name();
        expect(":");
        return new Parameter(at, mutable, name, Optional.of(type()));
    }

    private List<TypeParameter> typeParameters() {
        return typeList(() -> new TypeParameter(here(), typeName(), bounds()));
    }

    private List<Type> bounds() {
        return accept(":") ? separated("&", this::simpleType) : List.of();
    }

    // Types

    private Type type() {
        Position at = here();
        List<Type> members = separated("|", this::simpleType);
        return members.size() == 1 ? members.getFirst() : new UnionType(at, members);
    }

    private Type simpleType() {
        Position at = here();
        if (accept("(")) {
            Type type = type();
            expect(")");
            return type;
        }
        boolean task = at(TokenType.NAME) && tokens.get(index + 1).is("fn") && acceptName("task");
        if (accept("fn")) {
            expect("(");
            List<Type> parameters = list(")", this::type);
            Optional<Type> result = result();
            return new FunctionType(at, task, parameters, requirements(this::type), result, raises());
        }
        if (at(TokenType.NAME)) {
            if (current().text().equals("all") && tokens.get(index + 1).type() == TokenType.TYPE_NAME) {
                throw error("'all' is possible only for services", "write 'using (routes: all Route)', or 'Vector<Route>' for a given collection");
            }
            throw error("expected a type, found " + current().describe(), "type names start with an uppercase letter");
        }
        return new NamedType(at, typeName(), typeArguments(), accept(".") ? Optional.of(typeName()) : Optional.empty());
    }

    private Optional<Type> result() {
        return accept("->") ? Optional.of(type()) : Optional.empty();
    }

    private Optional<Type> raises() {
        return accept("raises") ? Optional.of(type()) : Optional.empty();
    }

    private List<Type> typeArguments() {
        return typeList(this::typeArgument);
    }

    private <T> List<T> typeList(Supplier<T> item) {
        Position start = here();
        if (!accept("<")) {
            return List.of();
        }
        List<T> items = list(">", item);
        roles.put(start, Role.TYPE_BRACKET);
        roles.put(tokens.get(index - 1).at(), Role.TYPE_BRACKET);
        return items;
    }

    private Type typeArgument() {
        Position at = here();
        return acceptName("none") ? new UnionType(at, List.of()) : type();
    }

    private List<Type> separated(String separator, Supplier<Type> type) {
        List<Type> types = new ArrayList<>();
        do {
            types.add(type.get());
        } while (accept(separator));
        return List.copyOf(types);
    }

    // Statements

    /** @param head the start of the function or statement */
    private Block block(Position head) {
        return new Block(here(), body(head, this::statement));
    }

    private Statement statement() {
        rejectForeignWord();
        Position at = here();
        return switch (current().type() == TokenType.KEYWORD ? current().text() : "") {
            case "const", "var" -> binding();
            case "if" -> ifElse();
            case "while" -> {
                next();
                yield new While(at, head(), block(at));
            }
            case "with" -> {
                next();
                expect("(");
                yield new With(at, list(")", this::withItem), block(at));
            }
            case "for" -> {
                next();
                String name = name();
                expect("in");
                yield new For(at, name, head(), block(at));
            }
            case "return" -> {
                next();
                yield new Return(at, at(TokenType.NEWLINE) || at("}") ? Optional.empty() : Optional.of(expression()));
            }
            case "raise" -> {
                next();
                yield new Raise(at, expression());
            }
            case "break" -> {
                next();
                yield new Break(at);
            }
            case "continue" -> {
                next();
                yield new Continue(at);
            }
            default -> {
                Expression expression = expression();
                boolean combined = current().type() == TokenType.SYMBOL && COMBINED.contains(current().text());
                if (!combined && !at("=")) {
                    yield new ExpressionStatement(at, expression);
                }
                requirePlace(expression);
                Token operator = next();
                yield new Assignment(at, expression, combined
                    ? new Binary(operator.at(), operator.text().substring(0, 1), expression, expression()) : expression(), combined);
            }
        };
    }

    private WithItem withItem() {
        if (at(TokenType.NAME) && tokens.get(index + 1).is("=")) {
            return provision();
        }
        return at(TokenType.NAME) && tokens.get(index + 1).is(":") ? service() : new Provision(here(), Optional.empty(), expression());
    }

    private Provision provision() {
        Position at = here();
        String name = name();
        expect("=");
        return new Provision(at, Optional.of(name), expression());
    }

    private Binding binding() {
        Position at = here();
        boolean mutable = next().text().equals("var");
        String name = name();
        Optional<Type> type = accept(":") ? Optional.of(type()) : Optional.empty();
        expect("=");
        return new Binding(at, mutable, name, type, expression());
    }

    private If ifElse() {
        Position at = expect("if");
        Expression condition = head();
        Block then = block(at);
        Position otherwise = here();
        return new If(at, condition, then, accept("else") ? Optional.of(at("if") ? ifElse() : block(otherwise)) : Optional.empty());
    }

    private static void requirePlace(Expression target) {
        if (target.root().isEmpty()) {
            throw new SyntaxError(new Diagnostic(target.at(), "only variables, their fields and elements can be changed", ""));
        }
    }

    /** What follows '=>': a block, an exit or an expression. */
    private Statement arrowBody() {
        expect("=>");
        if (at("{")) {
            return new Block(here(), body(this::statement));
        }
        if (at("return") || at("raise") || at("break") || at("continue")) {
            return statement();
        }
        return new ExpressionStatement(here(), expression());
    }

    // Expressions

    private Expression head() {
        boolean outer = inHead;
        inHead = true;
        Expression expression = expression();
        inHead = outer;
        if (at("=")) {
            throw error("an assignment is not a condition", "use '==' to compare");
        }
        return expression;
    }

    private Expression expression() {
        Position at = here();
        if (atLambda()) {
            List<String> parameters = accept("(") ? list(")", this::name) : List.of(name());
            return new Lambda(at, parameters, arrowBody());
        }
        if (accept("match")) {
            return new Match(at, head(), body(this::arm));
        }
        Expression expression = choice();
        if (!accept("catch")) {
            return expression;
        }
        if (at("{")) {
            return new Catch(at, expression, body(this::arm));
        }
        Position armAt = here();
        return new Catch(at, expression, List.of(new Arm(armAt, new VariablePattern(armAt, name(), Optional.empty()), arrowBody())));
    }

    private Expression choice() {
        Expression condition = binary(1);
        if (!accept("?")) {
            return condition;
        }
        Expression then = choicePart();
        roles.put(expect(":"), Role.CHOICE);
        return new Choice(condition.at(), condition, then, choicePart());
    }

    private Expression choicePart() {
        Expression expression = binary(1);
        if (at("?")) {
            throw error("a nested '? :' needs parentheses", "or use 'match'");
        }
        return expression;
    }

    private Expression binary(int minimum) {
        Expression left = unary();
        String previous = "";
        while (true) {
            int strength = current().type() == TokenType.SYMBOL ? BINDING_STRENGTH.getOrDefault(current().text(), 0) : 0;
            if (strength < minimum) {
                return left;
            }
            if ((strength == COMPARISON || strength == RANGE) && BINDING_STRENGTH.getOrDefault(previous, 0) == strength) {
                throw error("'" + previous + "' and '" + current().text() + "' cannot be chained", strength == COMPARISON ? "join comparisons with '&&'" : "");
            }
            rejectIncrement();
            previous = next().text();
            left = new Binary(left.at(), previous, left, binary(strength + 1));
        }
    }

    /** {@code a++} and {@code a--}, but not {@code a - -b}. */
    private void rejectIncrement() {
        String operator = current().text();
        Token second = tokens.get(index + 1);
        if ((at("+") || at("-")) && second.is(operator) && second.at().line() == here().line() && second.at().column() == here().column() + 1
            && (at("+") || tokens.get(index + 2).at().line() != here().line() || tokens.get(index + 2).is("}"))) {
            throw error("there is no '" + operator.repeat(2) + "'", "write '" + operator + "= 1'");
        }
    }

    private Expression unary() {
        Position at = here();
        if (at("!") || at("-")) {
            roles.put(at, Role.SIGN);
            return new Unary(at, next().text(), unary());
        }
        return postfix();
    }

    private Expression postfix() {
        Expression expression = primary();
        while (true) {
            Position at = expression.at();
            if (accept(".")) {
                expression = new Member(at, expression, at(TokenType.TYPE_NAME) ? typeName() : name());
            } else if (accept("[")) {
                Expression position = bracketed(this::expression);
                expect("]");
                expression = new Index(at, expression, position);
            } else if (at("(") || atTypeArguments("(")) {
                List<Type> typeArguments = typeArguments();
                expect("(");
                expression = new Call(at, expression, typeArguments, list(")", this::argument), using(this::provision));
            } else {
                return expression;
            }
        }
    }

    private Expression argument() {
        Position at = here();
        if (!accept("var")) {
            return expression();
        }
        Expression place = expression();
        requirePlace(place);
        return new Changed(at, place);
    }

    private Expression primary() {
        Token token = current();
        Position at = token.at();
        return switch (token.type()) {
            case INTEGER, DECIMAL, FLOAT, CHARACTER, STRING, STRING_START -> literal();
            case NAME -> new Name(at, next().text());
            case TYPE_NAME -> {
                String name = next().text();
                List<Type> arguments = atTypeArguments("(", "{", ".") ? typeArguments() : List.of();
                Optional<String> member = Optional.empty();
                if (!inHead && at(".") && tokens.get(index + 1).type() == TokenType.TYPE_NAME && tokens.get(index + 2).is("{")) {
                    next();
                    member = Optional.of(typeName());
                }
                yield at("{") && !inHead
                    ? new RecordLiteral(at, Optional.of(new NamedType(at, name, arguments, member)), fieldValues())
                    : new TypeName(at, name, arguments);
            }
            case KEYWORD, SYMBOL -> switch (token.text()) {
                case "true", "false" -> literal();
                case "self" -> new Name(at, next().text());
                case "(" -> {
                    next();
                    Expression expression = bracketed(this::expression);
                    expect(")");
                    yield expression;
                }
                case "[" -> {
                    next();
                    yield new ListLiteral(at, list("]", this::item));
                }
                case "if" -> throw error("'if' has no value", "use 'a ? b : c' or 'match'");
                case "{" -> throw error("a record literal needs its type here", "write 'Customer { ... }'");
                default -> throw error("expected an expression, found " + token.describe(), "");
            };
            default -> throw error("expected an expression, found " + token.describe(), "");
        };
    }

    private Expression literal() {
        Token token = next();
        Position at = token.at();
        return switch (token.type()) {
            case INTEGER -> {
                try {
                    yield new IntegerLiteral(at, Long.parseLong(token.text().replace("_", "")));
                } catch (NumberFormatException e) {
                    throw new SyntaxError(new Diagnostic(at, "the number is too large for 'Int'", ""));
                }
            }
            case DECIMAL -> {
                BigDecimal value = new BigDecimal(token.text().replace("_", "")).stripTrailingZeros();
                if (value.precision() > DecimalLiteral.DIGITS) {
                    throw new SyntaxError(new Diagnostic(at, "a 'Decimal' has at most " + DecimalLiteral.DIGITS + " digits", ""));
                }
                yield new DecimalLiteral(at, value);
            }
            case FLOAT -> {
                String text = token.text().replace("_", "");
                if (text.contains("E")) {
                    throw new SyntaxError(new Diagnostic(at, "the exponent of a number is written with a small 'e'", "write '" + token.text().replace('E', 'e') + "'"));
                }
                double value = Double.parseDouble(text);
                if (Double.isInfinite(value) || value == 0 && new BigDecimal(text.substring(0, text.indexOf('e'))).signum() != 0) {
                    throw new SyntaxError(new Diagnostic(at, "the number is too " + (value == 0 ? "small" : "large") + " for a 'Float'", ""));
                }
                yield new FloatLiteral(at, value);
            }
            case CHARACTER -> token.text().startsWith("b") ? byteLiteral(token) : characterLiteral(token);
            case STRING -> new StringLiteral(at, unescape(token.text().substring(1, token.text().length() - 1), at, "\"\\{}"));
            case STRING_START -> string(at);
            default -> new BooleanLiteral(at, token.text().equals("true"));
        };
    }

    private Expression string(Position at) {
        List<Expression> parts = new ArrayList<>();
        while (!at(TokenType.STRING_END)) {
            Token token = next();
            if (token.type() == TokenType.TEXT) {
                parts.add(new StringLiteral(token.at(), unescape(token.text(), token.at(), "\"\\{}")));
            } else {
                parts.add(bracketed(this::expression));
                if (!at(TokenType.EXPRESSION_END)) {
                    throw error("expected '}' after the expression in the string, found " + current().describe(), "");
                }
                next();
            }
        }
        next();
        if (parts.isEmpty()) {
            return new StringLiteral(at, "");
        }
        return parts.size() == 1 && parts.getFirst() instanceof StringLiteral text ? new StringLiteral(at, text.value()) : new Interpolation(at, List.copyOf(parts));
    }

    /** @param quoted what may stand after a backslash for itself, besides the escapes of invisible characters */
    private String unescape(String text, Position at, String quoted) {
        StringBuilder result = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char character = text.charAt(i);
            if (character != '\\') {
                result.append(character);
                continue;
            }
            char escaped = text.charAt(++i);
            if (escaped == 'n') {
                result.append('\n');
            } else if (escaped == 't') {
                result.append('\t');
            } else if (escaped == 'r') {
                result.append('\r');
            } else if (escaped == 'u') {
                int end = text.indexOf('}', i);
                result.append(codePoint(text.startsWith("{", i + 1) && end > 0 ? text.substring(i + 2, end) : "", at));
                i = Math.max(i, end);
            } else if (quoted.indexOf(escaped) >= 0) {
                result.append(escaped);
            } else {
                String allowed = String.join(" ", quoted.chars().mapToObj(c -> "\\" + (char) c).toList());
                diagnostics.add(new Diagnostic(at, "unknown escape '\\" + escaped + "'", "allowed are \\n \\t \\r \\u{...} " + allowed));
            }
        }
        return result.toString();
    }

    private String codePoint(String digits, Position at) {
        int code = digits.matches("[0-9A-Fa-f]{1,6}") ? Integer.parseInt(digits, 16) : -1;
        if (!Character.isValidCodePoint(code) || code >= Character.MIN_SURROGATE && code <= Character.MAX_SURROGATE) {
            diagnostics.add(new Diagnostic(at, "this is not the number of a character", "write it in hexadecimal digits, as in \\u{E4}; the largest is 10FFFF"));
            return "?";
        }
        return Character.toString(code);
    }

    private Expression characterLiteral(Token token) {
        int errors = diagnostics.size();
        String text = unescape(token.text().substring(1, token.text().length() - 1), token.at(), "'\\");
        if (text.codePointCount(0, text.length()) != 1 && diagnostics.size() == errors) {
            boolean combined = text.length() > 1 && Normalizer.normalize(text, Normalizer.Form.NFC).codePoints().count() == 1;
            diagnostics.add(new Diagnostic(token.at(), text.isEmpty() ? "a character is missing between the quotes" : "a 'Char' contains exactly one character",
                combined ? "this one consists of a letter and a separate accent" : "a text is written in double quotes"));
        }
        return new CharLiteral(token.at(), text.isEmpty() ? '?' : text.codePointAt(0));
    }

    private Expression byteLiteral(Token token) {
        String content = token.text().substring(2, token.text().length() - 1);
        if (content.matches("\\\\x[0-9A-Fa-f]{2}")) {
            return new ByteLiteral(token.at(), (byte) Integer.parseInt(content.substring(2), 16));
        }
        int errors = diagnostics.size();
        String text = content.startsWith("\\x") ? "" : unescape(content, token.at(), "'\\");
        if ((text.length() != 1 || text.charAt(0) > 127) && diagnostics.size() == errors) {
            diagnostics.add(new Diagnostic(token.at(), "a 'Byte' is one ASCII character or two hexadecimal digits", "as in b'a' or b'\\xFF'"));
        }
        return new ByteLiteral(token.at(), (byte) (text.isEmpty() ? 0 : text.charAt(0)));
    }

    private List<FieldValue> fieldValues() {
        return braced(() -> {
            Position at = here();
            String name = name();
            expect(":");
            return new FieldValue(at, name, value());
        });
    }

    private Item item() {
        Position at = here();
        Expression first = value();
        return accept(":") ? new Item(at, Optional.of(first), value()) : new Item(at, Optional.empty(), first);
    }

    /** A value inside a literal: here a record literal may omit its type. */
    private Expression value() {
        Position at = here();
        return at("{") ? new RecordLiteral(at, Optional.empty(), fieldValues()) : expression();
    }

    private Arm arm() {
        return new Arm(here(), pattern(), arrowBody());
    }

    private Pattern pattern() {
        Position at = here();
        if (at(TokenType.NAME)) {
            return new VariablePattern(at, name(), accept(":") ? Optional.of(type()) : Optional.empty());
        }
        if (at(TokenType.TYPE_NAME)) {
            String first = typeName();
            Optional<String> qualifier = accept(".") ? Optional.of(first) : Optional.empty();
            String name = qualifier.isPresent() ? typeName() : first;
            if (!accept("(")) {
                return new CasePattern(at, qualifier, name, Optional.empty());
            }
            Pattern content = pattern();
            if (at(",")) {
                throw error("only the value of a record with one field can stand in parentheses", "match with 'name: Type' and read the fields");
            }
            expect(")");
            return new CasePattern(at, qualifier, name, Optional.of(content));
        }
        if (at(TokenType.INTEGER) || at(TokenType.DECIMAL) || at(TokenType.FLOAT) || at(TokenType.CHARACTER) || at(TokenType.STRING_START) || at("true") || at("false")) {
            Expression literal = literal();
            if (literal instanceof Interpolation) {
                throw new SyntaxError(new Diagnostic(at, "a pattern cannot contain expressions", ""));
            }
            return new LiteralPattern(at, literal);
        }
        throw error("expected a pattern, found " + current().describe(), "");
    }

    // Lookahead

    /** {@code x =>} or {@code (a, b) =>} */
    private boolean atLambda() {
        if (at(TokenType.NAME)) {
            return tokens.get(index + 1).is("=>");
        }
        if (!at("(")) {
            return false;
        }
        int i = index + 1;
        while (tokens.get(i).type() == TokenType.NAME || tokens.get(i).is(",")) {
            i++;
        }
        return tokens.get(i).is(")") && tokens.get(i + 1).is("=>");
    }

    /** '<' starts type arguments if only types follow up to the matching '>' and then '('. */
    /** @param followers what can stand behind the closing '>'. Without it, '<' compares. */
    private boolean atTypeArguments(String... followers) {
        if (!at("<")) {
            return false;
        }
        int depth = 0;
        for (int i = index; ; i++) {
            Token token = tokens.get(i);
            if (token.is("<")) {
                depth++;
            } else if (token.is(">")) {
                if (--depth == 0) {
                    return Arrays.stream(followers).anyMatch(tokens.get(i + 1)::is);
                }
            } else if (token.type() != TokenType.TYPE_NAME && !token.is(",") && !token.is("|") && !token.is(".") && !token.is("(") && !token.is(")")
                    && !token.is("fn") && !token.is("->") && !token.is("raises") && !token.is("using") && !(token.type() == TokenType.NAME && (token.text().equals("none") || token.text().equals("task")))) {
                return false;
            }
        }
    }

    // Lists and recovery

    /** Items in braces, separated by commas. */
    private <T> List<T> braced(Position head, Supplier<T> item) {
        bodies.put(here(), head);
        return braced(item);
    }

    private <T> List<T> braced(Supplier<T> item) {
        expect("{");
        return list("}", item);
    }

    /** Items separated by commas, up to and including the closing bracket. */
    private <T> List<T> list(String end, Supplier<T> item) {
        return bracketed(() -> {
            List<T> items = new ArrayList<>();
            while (!at(end)) {
                items.add(item.get());
                if (!accept(",") && !at(end)) {
                    throw error("expected ',' or '" + end + "', found " + current().describe(), "");
                }
            }
            next();
            return List.copyOf(items);
        });
    }

    /** Inside brackets the restriction for heads does not apply. */
    private <T> T bracketed(Supplier<T> content) {
        boolean outer = inHead;
        inHead = false;
        T result = content.get();
        inHead = outer;
        return result;
    }

    private <T> List<T> body(Position head, Supplier<T> item) {
        bodies.put(here(), head);
        return body(item);
    }

    /** Items in braces, separated by line breaks. */
    private <T> List<T> body(Supplier<T> item) {
        expect("{");
        List<T> items = bracketed(() -> sequence("}", item));
        expect("}");
        return items;
    }

    /** Items separated by line breaks, up to the end. An error skips only the item that contains it. */
    private <T> List<T> sequence(String end, Supplier<T> item) {
        List<T> items = new ArrayList<>();
        while (!at(TokenType.END) && !(end != null && at(end))) {
            int start = index;
            try {
                items.add(item.get());
                Token last = tokens.get(index - 1);
                ends.put(tokens.get(start).at(), new Position(last.at().line(), last.at().column() + last.text().length()));
                if (at(TokenType.NEWLINE)) {
                    next();
                } else if (!at(TokenType.END) && !(end != null && at(end))) {
                    throw error("expected a new line, found " + current().describe(), "");
                }
            } catch (SyntaxError e) {
                report(e.diagnostic);
                inHead = false;
                skip(start, end);
            }
        }
        return List.copyOf(items);
    }

    /** One message per place: an error at the end of the file would otherwise be repeated on every level. */
    private void report(Diagnostic diagnostic) {
        if (diagnostics.stream().noneMatch(d -> d.at().equals(diagnostic.at()))) {
            diagnostics.add(diagnostic);
        }
    }

    /** Goes to the end of the item that began at start: the next line break outside of its braces. */
    private void skip(int start, String end) {
        int failed = index;
        int depth = 0;
        for (index = start; !at(TokenType.END); index++) {
            if (at("{")) {
                depth++;
            } else if (at("}")) {
                if (depth == 0 && end != null) {
                    return;
                }
                depth = Math.max(0, depth - 1);
            } else if (at(TokenType.NEWLINE) && depth == 0 && index >= failed) {
                index++;
                return;
            }
        }
    }

    private void rejectForeignWord() {
        TokenType following = at(TokenType.END) ? TokenType.END : tokens.get(index + 1).type();
        if (at(TokenType.NAME) && FOREIGN_WORDS.containsKey(current().text())
                && (following == TokenType.NAME || following == TokenType.TYPE_NAME || tokens.get(index + 1).is("{"))) {
            throw error("'" + current().text() + "' does not exist in Kilan", FOREIGN_WORDS.get(current().text()));
        }
    }

    // Tokens

    private Token current() {
        return tokens.get(index);
    }

    private Position here() {
        return current().at();
    }

    private Token next() {
        return tokens.get(index++);
    }

    private boolean at(String text) {
        return current().is(text);
    }

    private boolean at(TokenType type) {
        return current().type() == type;
    }

    private boolean accept(String text) {
        if (!at(text)) {
            return false;
        }
        index++;
        return true;
    }

    /** Words that have a meaning only in one place, such as {@code none}. */
    private boolean acceptName(String text) {
        if (!at(TokenType.NAME) || !current().text().equals(text)) {
            return false;
        }
        index++;
        return true;
    }

    private Position expect(String text) {
        if (!at(text)) {
            throw error("expected '" + text + "', found " + current().describe(), "");
        }
        return next().at();
    }

    private String name() {
        if (!at(TokenType.NAME)) {
            throw error("expected a name, found " + current().describe(), at(TokenType.TYPE_NAME) ? "names start with a lowercase letter" : "");
        }
        return next().text();
    }

    private String typeName() {
        if (!at(TokenType.TYPE_NAME)) {
            throw error("expected a type or variant name, found " + current().describe(), at(TokenType.NAME) ? "it starts with an uppercase letter" : "");
        }
        return next().text();
    }

    private SyntaxError error(String message, String hint) {
        return new SyntaxError(new Diagnostic(here(), message, hint));
    }
}
