package dev.kilan.syntax;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

/** The syntax tree. Names and structure follow the grammar in docs/Kilan-Core.md. */
public sealed interface Ast {

    Position at();

    record File(Position at, List<Import> imports, List<Declaration> declarations) implements Ast {}

    record Import(Position at, List<String> module, List<ImportedName> names) implements Ast {}

    /** @param alias what the declaration is called in this file, if its own name is taken */
    record ImportedName(Position at, String name, Optional<String> alias) implements Ast {

        public String known() {
            return alias.orElse(name);
        }
    }

    // Declarations

    sealed interface Declaration extends Ast {}

    /** Only the module of an opaque record sees its fields and can create it. */
    record RecordDeclaration(Position at, boolean exported, boolean opaque, String name, List<TypeParameter> typeParameters, List<Field> fields) implements Declaration {}

    record Field(Position at, String name, Type type, Optional<Expression> defaultValue) implements Ast {}

    /** Without an underlying type the variants consist of their names only. */
    record EnumDeclaration(Position at, boolean exported, String name, Optional<Type> underlying, List<Variant> variants) implements Declaration {}

    /** The values predefine the first fields of the underlying type. */
    record Variant(Position at, String name, List<Expression> values) implements Ast {}

    /** {@code type Option<T> = Some<T> | None} */
    record TypeDeclaration(Position at, boolean exported, String name, List<TypeParameter> typeParameters, Type type) implements Declaration {}

    record TraitDeclaration(Position at, boolean exported, String name, List<TypeParameter> typeParameters, List<Type> bases,
        List<TraitItem> items) implements Declaration {}

    sealed interface TraitItem extends Ast {}

    /** A function with a body in a trait. Only one with 'default' can be replaced by an impl. */
    record TraitFunction(Position at, boolean replaceable, Signature signature, Block body) implements TraitItem {}

    record AssociatedType(Position at, String name, List<Type> bounds) implements TraitItem {}

    record ImplDeclaration(Position at, List<TypeParameter> typeParameters, Type trait, Type target, List<ImplItem> items) implements Declaration {}

    sealed interface ImplItem extends Ast {}

    record TypeDefinition(Position at, String name, Type type) implements ImplItem {}

    /** Only the compiler calls provided functions. It takes one with 'default' if there is no other for the type. */
    enum Visibility {
        PRIVATE, EXPORTED, PROVIDED, PROVIDED_BY_DEFAULT;

        public boolean isProvided() {
            return this == PROVIDED || this == PROVIDED_BY_DEFAULT;
        }
    }

    /**
     * Only foreign functions have no body.
     *
     * @param pure whether a foreign function promises to depend on nothing but its arguments, and to change nothing else. For others the compiler finds it out
     */
    record FunctionDeclaration(Position at, Visibility visibility, boolean pure, Signature signature, Optional<Block> body) implements Declaration, ImplItem {}

    /**
     * {@code test} or {@code verify}. The function has neither parameters nor a result, and any error can leave it.
     *
     * @param outside whether it may reach the outside world, as only 'verify' does
     */
    record TestDeclaration(Position at, boolean outside, FunctionDeclaration function) implements Declaration {

        public String name() {
            return function.signature().name();
        }
    }

    record ValueDeclaration(Position at, boolean exported, Binding binding) implements Declaration {}

    /**
     * {@code raises} names every error that can reach the caller.
     *
     * @param returnsPlace whether the result is a place that the caller can change, as in {@code -> var T}
     */
    record Signature(Position at, String name, List<TypeParameter> typeParameters, List<Parameter> parameters, List<Parameter> using, Optional<Type> result,
        boolean returnsPlace, Optional<Type> raises) implements TraitItem {}

    /** The receiver is called {@code self}; only its type may be missing. A mutable parameter changes the place that the caller passes. */
    record Parameter(Position at, boolean mutable, String name, Optional<Type> type) implements WithItem {}

    record TypeParameter(Position at, String name, List<Type> bounds) implements Ast {}

    // Types

    sealed interface Type extends Ast {}

    /** {@code R.Position} has the member {@code Position}. */
    record NamedType(Position at, String name, List<Type> arguments, Optional<String> member) implements Type {}

    /** @param task whether it can be called in another task, because it has captured only what is {@code ThreadSafe} */
    record FunctionType(Position at, boolean task, List<Type> parameters, List<Type> using, Optional<Type> result, Optional<Type> raises) implements Type {}

    /** {@code A | B}; without members it stands for {@code none}. */
    record UnionType(Position at, List<Type> members) implements Type {}

    /** {@code all Route}: every service of the type, as a {@code Vector<Route>}. Only for what the compiler supplies. */
    record AllType(Position at, Type service) implements Type {}

    // Statements

    sealed interface Statement extends Ast {}

    record Block(Position at, List<Statement> statements) implements Statement {}

    record Binding(Position at, boolean mutable, String name, Optional<Type> type, Expression value) implements Statement {}

    /**
     * The target is a place: a variable followed by fields, indexes and calls, as in {@code order.lines[0].quantity}.
     *
     * @param combined whether this was written like {@code a += b}. The value is then {@code a + b}, but the place is found only once
     */
    record Assignment(Position at, Expression target, Expression value, boolean combined) implements Statement {}

    /** {@code otherwise} is a block or another {@code if}. */
    record If(Position at, Expression condition, Block then, Optional<Statement> otherwise) implements Statement {}

    record While(Position at, Expression condition, Block body) implements Statement {}

    record With(Position at, List<WithItem> items, Block body) implements Statement {}

    /** A value for {@code using}; in a call the name of the parameter is required. */
    record Provision(Position at, Optional<String> name, Expression value) implements WithItem {}

    /** {@code tx = db.begin()} gives a value, {@code writer: Writer} requires a service. */
    sealed interface WithItem extends Ast {}

    record For(Position at, String name, Expression items, Block body) implements Statement {}

    record Return(Position at, Optional<Expression> value) implements Statement {}

    record Raise(Position at, Expression error) implements Statement {}

    record Break(Position at) implements Statement {}

    record Continue(Position at) implements Statement {}

    record ExpressionStatement(Position at, Expression expression) implements Statement {}

    // Expressions

    sealed interface Expression extends Ast {

        /** The variable at which a place starts: {@code order} in {@code order.lines[0].quantity}. Empty if this is no place. */
        default Optional<Name> root() {
            return switch (this) {
                case Name name -> Optional.of(name);
                case Member member -> member.target().root();
                case Index index -> index.target().root();
                case Call call when call.target() instanceof Member function -> function.target().root();
                default -> Optional.empty();
            };
        }
    }

    record IntegerLiteral(Position at, long value) implements Expression {}

    record DecimalLiteral(Position at, BigDecimal value) implements Expression {

        /** The most digits of a {@code Decimal}. */
        public static final int DIGITS = 34;
    }

    record FloatLiteral(Position at, double value) implements Expression {}

    record BooleanLiteral(Position at, boolean value) implements Expression {}

    /** @param value the code point, which is never a surrogate */
    record CharLiteral(Position at, int value) implements Expression {}

    record ByteLiteral(Position at, byte value) implements Expression {}

    record StringLiteral(Position at, String value) implements Expression {}

    /** A string with expressions; static parts are string literals. */
    record Interpolation(Position at, List<Expression> parts) implements Expression {}

    /** {@code type} is missing in a nested literal. For a variant such as {@code PaymentError.LimitExceeded} it may have a member. */
    record RecordLiteral(Position at, Optional<NamedType> type, List<FieldValue> fields) implements Expression {}

    record FieldValue(Position at, String name, Expression value) implements Ast {}

    record ListLiteral(Position at, List<Item> items) implements Expression {}

    record Item(Position at, Optional<Expression> key, Expression value) implements Ast {}

    /** A variable, a function or {@code self}. */
    record Name(Position at, String name) implements Expression {}

    /** A variant, a record without fields or a type, as in {@code Draft}, {@code None} or {@code Set<Int>}. */
    record TypeName(Position at, String name, List<Type> arguments) implements Expression {}

    record Member(Position at, Expression target, String name) implements Expression {}

    /** {@code var items} as an argument: the function changes this place. */
    record Changed(Position at, Expression place) implements Expression {}

    record Index(Position at, Expression target, Expression index) implements Expression {}

    record Call(Position at, Expression target, List<Type> typeArguments, List<Expression> arguments, List<Provision> using) implements Expression {}

    record Unary(Position at, String operator, Expression operand) implements Expression {}

    record Binary(Position at, String operator, Expression left, Expression right) implements Expression {}

    record Choice(Position at, Expression condition, Expression then, Expression otherwise) implements Expression {}

    record Lambda(Position at, List<String> parameters, Statement body) implements Expression {}

    record Match(Position at, Expression subject, List<Arm> arms) implements Expression {}

    record Catch(Position at, Expression expression, List<Arm> arms) implements Expression {}


    /** The body is a block, an exit such as {@code return}, or an expression statement that yields the value. */
    record Arm(Position at, Pattern pattern, Statement body) implements Ast {}

    // Patterns

    sealed interface Pattern extends Ast {}

    record LiteralPattern(Position at, Expression literal) implements Pattern {}

    /** Matches everything, or with a type only the values of that type. */
    record VariablePattern(Position at, String name, Optional<Type> type) implements Pattern {}

    /** A variant of an enum or a record. The qualifier names the enum or union, the content matches the only field of a record. */
    record CasePattern(Position at, Optional<String> qualifier, String name, Optional<Pattern> content) implements Pattern {}
}
