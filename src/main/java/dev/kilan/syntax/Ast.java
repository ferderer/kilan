package dev.kilan.syntax;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

/** The syntax tree. Names and structure follow the grammar in docs/Kilan-Core.md. */
public sealed interface Ast {

    Position at();

    record File(Position at, List<Import> imports, List<Declaration> declarations) implements Ast {}

    record Import(Position at, boolean exported, List<String> module, List<String> names) implements Ast {}

    // Declarations

    sealed interface Declaration extends Ast {}

    record RecordDeclaration(Position at, boolean exported, String name, List<TypeParameter> typeParameters, List<Field> fields) implements Declaration {}

    record Field(Position at, boolean hidden, String name, Type type, Optional<Expression> defaultValue) implements Ast {}

    /** Of the {@code fields}, those without a default value are fixed for each variant. */
    record EnumDeclaration(Position at, boolean exported, String name, List<TypeParameter> typeParameters, List<EnumField> fields,
        List<Variant> variants) implements Declaration {}

    record EnumField(Position at, String name, Type type, Optional<Expression> defaultValue) implements Ast {}

    /** A variant has values if its enum declares fields, otherwise it may have a payload. */
    record Variant(Position at, String name, List<Type> payload, List<Expression> values) implements Ast {}

    record TraitDeclaration(Position at, boolean exported, String name, List<TypeParameter> typeParameters, List<Type> bases,
        List<TraitItem> items) implements Declaration {}

    sealed interface TraitItem extends Ast {}

    record AssociatedType(Position at, String name, List<Type> bounds) implements TraitItem {}

    record ImplDeclaration(Position at, List<TypeParameter> typeParameters, Type trait, Type target, List<ImplItem> items) implements Declaration {}

    sealed interface ImplItem extends Ast {}

    record TypeDefinition(Position at, String name, Type type) implements ImplItem {}

    enum Visibility { PRIVATE, EXPORTED, PROVIDED }

    record FunctionDeclaration(Position at, Visibility visibility, Signature signature, Block body) implements Declaration, ImplItem {}

    record ValueDeclaration(Position at, boolean exported, Binding binding) implements Declaration {}

    /** {@code raises} names every error that can reach the caller. */
    record Signature(Position at, String name, List<TypeParameter> typeParameters, List<Parameter> parameters, List<Parameter> using, Optional<Type> result,
        Optional<Type> raises) implements TraitItem {}

    /** The receiver is called {@code self}; only its type may be missing. */
    record Parameter(Position at, boolean mutable, String name, Optional<Type> type) implements Ast {}

    record TypeParameter(Position at, String name, List<Type> bounds) implements Ast {}

    // Types

    sealed interface Type extends Ast {}

    /** {@code R.Position} has the member {@code Position}. */
    record NamedType(Position at, String name, List<Type> arguments, Optional<String> member) implements Type {}

    record FunctionType(Position at, List<Type> parameters, List<Type> using, Optional<Type> result, Optional<Type> raises) implements Type {}

    /** {@code A | B}; without members it stands for {@code none}. */
    record UnionType(Position at, List<Type> members) implements Type {}

    // Statements

    sealed interface Statement extends Ast {}

    record Block(Position at, List<Statement> statements) implements Statement {}

    record Binding(Position at, boolean mutable, String name, Optional<Type> type, Expression value) implements Statement {}

    /** The target {@code order.customer.name} is a path of names. */
    record Assignment(Position at, List<String> target, Expression value) implements Statement {}

    /** {@code otherwise} is a block or another {@code if}. */
    record If(Position at, Expression condition, Block then, Optional<Statement> otherwise) implements Statement {}

    record While(Position at, Expression condition, Block body) implements Statement {}

    record With(Position at, List<Provision> values, Block body) implements Statement {}

    /** A value for {@code using}; in a call the name of the parameter is required. */
    record Provision(Position at, Optional<String> name, Expression value) implements Ast {}

    record For(Position at, String name, Expression items, Block body) implements Statement {}

    record Return(Position at, Optional<Expression> value) implements Statement {}

    record Raise(Position at, Expression error) implements Statement {}

    record Break(Position at) implements Statement {}

    record Continue(Position at) implements Statement {}

    record ExpressionStatement(Position at, Expression expression) implements Statement {}

    // Expressions

    sealed interface Expression extends Ast {}

    record IntegerLiteral(Position at, long value) implements Expression {}

    record DecimalLiteral(Position at, BigDecimal value) implements Expression {}

    record BooleanLiteral(Position at, boolean value) implements Expression {}

    record StringLiteral(Position at, String value) implements Expression {}

    /** A string with expressions; static parts are string literals. */
    record Interpolation(Position at, List<Expression> parts) implements Expression {}

    /** {@code type} is missing in a nested literal. */
    record RecordLiteral(Position at, Optional<NamedType> type, List<FieldValue> fields) implements Expression {}

    record FieldValue(Position at, String name, Expression value) implements Ast {}

    record ListLiteral(Position at, List<Item> items) implements Expression {}

    record Item(Position at, Optional<Expression> key, Expression value) implements Ast {}

    /** A variable, a function or {@code self}. */
    record Name(Position at, String name) implements Expression {}

    /** A variant or a type, as in {@code Draft} or {@code PaymentError.CardExpired}. */
    record TypeName(Position at, String name, List<Type> arguments) implements Expression {}

    record Member(Position at, Expression target, String name) implements Expression {}

    record Call(Position at, Expression target, List<Type> typeArguments, List<Expression> arguments, List<Provision> using) implements Expression {}

    record Unary(Position at, String operator, Expression operand) implements Expression {}

    record Binary(Position at, String operator, Expression left, Expression right) implements Expression {}

    record Choice(Position at, Expression condition, Expression then, Expression otherwise) implements Expression {}

    record Lambda(Position at, List<String> parameters, Statement body) implements Expression {}

    record Match(Position at, Expression subject, List<Arm> arms) implements Expression {}

    record Catch(Position at, Expression expression, List<Arm> arms) implements Expression {}

    record Capture(Position at, Expression expression) implements Expression {}

    /** The body is a block, an exit such as {@code return}, or an expression statement that yields the value. */
    record Arm(Position at, Pattern pattern, Statement body) implements Ast {}

    // Patterns

    sealed interface Pattern extends Ast {}

    record LiteralPattern(Position at, Expression literal) implements Pattern {}

    /** Matches everything, or with a type only the values of that type. */
    record VariablePattern(Position at, String name, Optional<Type> type) implements Pattern {}

    record VariantPattern(Position at, Optional<String> enumName, String name, List<Pattern> payload) implements Pattern {}
}
