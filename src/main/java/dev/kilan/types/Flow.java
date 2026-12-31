package dev.kilan.types;

import dev.kilan.names.Names;
import dev.kilan.syntax.Ast.*;
import dev.kilan.syntax.Diagnostic;
import dev.kilan.syntax.Position;
import dev.kilan.types.Facts.Target;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Checks what depends on the further use of a variable: changes that nobody reads, and iterators that are used after they were passed on.
 *
 * <p>Goes through each function backwards and knows at every point what follows. Local names in scope are unique, so a name stands for its variable.
 * Runs after all types are known.
 */
final class Flow {

    private static final Comparator<Position> ORDER = Comparator.comparingInt(Position::line).thenComparingInt(Position::column);

    /**
     * A use of a variable or of a field in it.
     *
     * @param at null for the end of the function, where the caller continues
     */
    private record Use(String place, Position at, boolean iterator) {

        String variable() {
            return place.contains(".") ? place.substring(0, place.indexOf('.')) : place;
        }

        boolean concerns(String other) {
            return place.equals(other) || place.startsWith(other + ".") || other.startsWith(place + ".");
        }
    }

    /** What can follow. */
    private static final class Future {

        /** The variables whose content somebody reads. */
        final Set<String> reads = new HashSet<>();
        final Set<Use> uses = new HashSet<>();

        Future and(Future other) {
            Future both = copy();
            both.reads.addAll(other.reads);
            both.uses.addAll(other.uses);
            return both;
        }

        Future copy() {
            Future copy = new Future();
            copy.reads.addAll(reads);
            copy.uses.addAll(uses);
            return copy;
        }

        void forget(String variable) {
            reads.remove(variable);
            uses.removeIf(u -> u.variable().equals(variable));
        }

        boolean isSame(Future other) {
            return reads.equals(other.reads) && uses.equals(other.uses);
        }
    }

    private final Types types;
    private final Facts facts;
    private final Set<Diagnostic> found = new HashSet<>();
    /** @param whole whether the variable gets a new value, so that its origin does not matter */
    private record Change(Position at, boolean whole) {}

    /** The first change of each variable that nobody reads. */
    private final Map<String, Change> lost = new HashMap<>();
    private Future next = new Future();
    private Future exit = new Future();
    private Future afterLoop;
    private Future nextRound;
    /** False while it is not yet known what follows the end of a loop. */
    private boolean complete = true;

    private Flow(Types types, Facts facts) {
        this.types = types;
        this.facts = facts;
    }

    static List<Diagnostic> check(Types types, Facts facts, Names file) {
        Flow flow = new Flow(types, facts);
        for (Declaration declaration : file.file().syntax().declarations()) {
            switch (declaration) {
                case FunctionDeclaration d -> d.body().ifPresent(b -> flow.function(d.signature(), b));
                case TestDeclaration d -> flow.function(d.function().signature(), d.function().body().orElseThrow());
                case ImplDeclaration d -> d.items().forEach(i -> {
                    if (i instanceof FunctionDeclaration f) {
                        f.body().ifPresent(b -> flow.function(f.signature(), b));
                    }
                });
                case TraitDeclaration d -> d.items().forEach(i -> {
                    if (i instanceof TraitFunction f) {
                        flow.function(f.signature(), f.body());
                    }
                });
                default -> { }
            }
        }
        return flow.found.stream().sorted(Comparator.comparing(Diagnostic::at, ORDER)).toList();
    }

    private void function(Signature signature, Block body) {
        exit = new Future();
        // The caller sees what has become of its places
        signature.parameters().stream().filter(Parameter::mutable).forEach(p -> {
            exit.reads.add(p.name());
            exit.uses.add(new Use(p.name(), null, false));
        });
        next = exit.copy();
        lost.clear();
        statement(body);
    }

    // Statements

    private void statement(Statement statement) {
        switch (statement) {
            case Block s -> s.statements().reversed().forEach(this::statement);
            case Binding s -> {
                Change change = lost.remove(s.name());
                if (change != null) {
                    String original = !change.whole() && s.value().root().isPresent() ? text(s.value()) : null;
                    error(change.at(), "nobody reads '" + s.name() + "' after this change", original == null ? "use it afterwards, or leave out the change"
                        : "'" + s.name() + "' is a copy of '" + original + "'; change the original, or use the copy afterwards");
                }
                next.forget(s.name());
                value(s.value());
            }
            case Assignment s -> {
                String place = place(s.target());
                if (types.behindObject(s.target(), facts)) {
                    parts(s.target());
                    read(s.target());
                } else {
                    changed(s.target(), new Change(s.at(), s.target() instanceof Name), false);
                    if (place != null) {
                        next.uses.removeIf(u -> u.place().equals(place) || u.place().startsWith(place + "."));
                    }
                    parts(s.target());
                }
                value(s.value());
            }
            case If s -> {
                branches(List.of(() -> statement(s.then()), () -> s.otherwise().ifPresent(this::statement)));
                value(s.condition());
            }
            case While s -> {
                boolean endless = s.condition() instanceof BooleanLiteral l && l.value();
                loop(endless, () -> value(s.condition()), () -> statement(s.body()));
            }
            case For s -> {
                loop(false, () -> { }, () -> {
                    statement(s.body());
                    next.forget(s.name());
                });
                value(s.items());
            }
            case With s -> {
                statement(s.body());
                for (WithItem item : s.items().reversed()) {
                    switch (item) {
                        case Provision given -> {
                            given.name().ifPresent(next::forget);
                            value(given.value());
                        }
                        case Parameter required -> next.forget(required.name());
                    }
                }
            }
            case Return s -> {
                next = exit.copy();
                s.value().ifPresent(this::value);
            }
            case Raise s -> {
                next = exit.copy();
                value(s.error());
            }
            case Break s -> next = afterLoop.copy();
            case Continue s -> next = nextRound.copy();
            case ExpressionStatement s -> {
                if (s.expression() instanceof Call call) {
                    call(call, false);
                } else {
                    value(s.expression());
                }
            }
        }
    }

    private void branches(List<Runnable> branches) {
        Future after = next;
        Future all = new Future();
        for (Runnable branch : branches) {
            next = after.copy();
            branch.run();
            all = all.and(next);
        }
        next = all;
    }

    /** Repeats the body until it is known what can follow its end, and only then reports something. */
    private void loop(boolean endless, Runnable condition, Runnable body) {
        Future outerAfter = afterLoop;
        Future outerRound = nextRound;
        boolean outer = complete;
        Future after = next;
        Future round = endless ? new Future() : after;
        afterLoop = after;
        complete = false;
        while (true) {
            round(round, endless, condition, body);
            Future grown = round.and(next);
            if (grown.isSame(round)) {
                break;
            }
            round = grown;
        }
        complete = outer;
        if (complete) {
            round(round, endless, condition, body);
        }
        afterLoop = outerAfter;
        nextRound = outerRound;
    }

    private void round(Future following, boolean endless, Runnable condition, Runnable body) {
        nextRound = following;
        next = following.copy();
        body.run();
        if (!endless) {
            next = next.and(afterLoop);
        }
        condition.run();
    }

    // Expressions

    /** An expression whose value goes somewhere. An iterator is passed on by this. */
    private void value(Expression expression) {
        switch (expression) {
            case Name e -> passOn(e);
            case Member e -> {
                if (facts.caseOf(e) == null) {
                    passOn(e);
                }
            }
            case Index e -> {
                value(e.index());
                look(e.target());
            }
            case Interpolation e -> e.parts().reversed().forEach(this::look);
            case RecordLiteral e -> e.fields().reversed().forEach(f -> value(f.value()));
            case ListLiteral e -> e.items().reversed().forEach(i -> {
                value(i.value());
                i.key().ifPresent(this::value);
            });
            case Changed e -> look(e.place());
            case Call e -> call(e, true);
            case Unary e -> value(e.operand());
            case Binary e -> {
                if (e.operator().equals("&&") || e.operator().equals("||")) {
                    branches(List.of(() -> value(e.right()), () -> { }));
                } else {
                    look(e.right());
                }
                look(e.left());
            }
            case Choice e -> {
                branches(List.of(() -> value(e.then()), () -> value(e.otherwise())));
                value(e.condition());
            }
            case Lambda e -> lambda(e);
            case Match e -> {
                branches(arms(e.arms()));
                value(e.subject());
            }
            case Catch e -> {
                List<Runnable> branches = new ArrayList<>(arms(e.arms()));
                branches.add(() -> { });
                branches(branches);
                value(e.expression());
            }
            case TypeName e -> { }
            case IntegerLiteral e -> { }
            case DecimalLiteral e -> { }
            case FloatLiteral e -> { }
            case BooleanLiteral e -> { }
            case CharLiteral e -> { }
            case ByteLiteral e -> { }
            case StringLiteral e -> { }
        }
    }

    /** An expression that is only looked at, such as the object of a field. */
    private void look(Expression expression) {
        if (place(expression) != null) {
            read(expression);
        } else if (expression instanceof Member e && facts.caseOf(e) == null) {
            look(e.target());
        } else {
            value(expression);
        }
    }

    private List<Runnable> arms(List<Arm> arms) {
        return arms.stream().<Runnable>map(a -> () -> {
            if (a.body() instanceof ExpressionStatement s) {
                value(s.expression());
            } else {
                statement(a.body());
            }
            forget(a.pattern());
        }).toList();
    }

    private void forget(Pattern pattern) {
        switch (pattern) {
            case VariablePattern p -> next.forget(p.name());
            case CasePattern p -> p.content().ifPresent(this::forget);
            case LiteralPattern p -> { }
        }
    }

    /** A lambda receives copies of the variables that it uses, so an iterator among them is passed on. */
    private void lambda(Lambda expression) {
        Future after = next;
        Future outerExit = exit;
        exit = new Future();
        next = new Future();
        if (expression.body() instanceof ExpressionStatement s) {
            value(s.expression());
        } else {
            statement(expression.body());
        }
        expression.parameters().forEach(next::forget);
        Future inside = next;
        next = after;
        exit = outerExit;
        for (Use use : inside.uses) {
            if (use.iterator()) {
                usedUp(use.place(), use.at());
            }
        }
        next = next.and(inside);
    }

    private void call(Call call, boolean used) {
        Target target = facts.target(call);
        List<Provision> given = call.using().reversed();
        if (target == null) {
            given.forEach(p -> value(p.value()));
            call.arguments().reversed().forEach(this::value);
            if (facts.caseOf(call) == null) {
                look(call.target());
            }
            return;
        }
        Function function = target.function();
        Expression object = function.receiver() == null ? null : ((Member) call.target()).target();
        List<Expression> changed = new ArrayList<>();
        if (object != null && function.receiver().mutable()) {
            changed.add(object);
        }
        call.arguments().forEach(a -> {
            if (a instanceof Changed c) {
                changed.add(c.place());
            }
        });
        // The call has a purpose if anything that it can achieve is used
        boolean useful = used || !function.using().isEmpty() || function.syntax().raises().isPresent()
            || changed.stream().anyMatch(p -> isVisible(p) || p.root().map(r -> next.reads.contains(r.name())).orElse(true))
            || call.arguments().stream().anyMatch(a -> !(a instanceof Changed) && canReach(type(a)));
        changed.forEach(p -> changed(p, new Change(call.at(), false), useful));
        given.forEach(p -> value(p.value()));
        call.arguments().reversed().forEach(a -> {
            if (a instanceof Changed c) {
                parts(c.place());
            } else {
                value(a);
            }
        });
        if (object != null) {
            if (function.receiver().mutable()) {
                parts(object);
            } else {
                value(object);
            }
        }
    }

    // Places

    /** Whether others see a change of the place at once, because it is in an object that they can know. */
    private boolean isVisible(Expression place) {
        return types.behindObject(place, facts) || canReach(type(place));
    }

    private boolean canReach(Type type) {
        return !types.isValue(type);
    }

    private void changed(Expression place, Change change, boolean useful) {
        Name root = place.root().orElse(null);
        if (root == null) {
            return;
        }
        if (useful) {
            next.reads.add(root.name());
        } else if (complete && !next.reads.contains(root.name())) {
            lost.merge(root.name(), change, (a, b) -> ORDER.compare(a.at(), b.at()) <= 0 ? a : b);
        }
        String text = place(place);
        next.uses.add(new Use(text != null ? text : root.name(), root.at(), text != null && types.isIterator(type(place))));
    }

    /** What is evaluated to find a place, without the variable itself. */
    private void parts(Expression place) {
        switch (place) {
            case Name e -> { }
            case Member e -> parts(e.target());
            case Index e -> {
                value(e.index());
                parts(e.target());
            }
            case Call e when e.target() instanceof Member m && e.root().isPresent() -> {
                e.arguments().reversed().forEach(this::value);
                parts(m.target());
            }
            default -> value(place);
        }
    }

    private void passOn(Expression expression) {
        String place = place(expression);
        if (place == null) {
            look(expression);
            return;
        }
        if (types.isIterator(type(expression))) {
            usedUp(place, expression.root().orElseThrow().at());
        }
        read(expression);
    }

    private void read(Expression place) {
        place.root().ifPresent(root -> {
            next.reads.add(root.name());
            String text = place(place);
            next.uses.add(new Use(text != null ? text : root.name(), root.at(), text != null && types.isIterator(type(place))));
        });
    }

    private void usedUp(String place, Position at) {
        if (!complete) {
            return;
        }
        List<Use> later = next.uses.stream().filter(u -> u.concerns(place)).toList();
        Optional<Position> first = later.stream().map(Use::at).filter(p -> p != null && ORDER.compare(p, at) > 0).min(ORDER);
        String hint = "an iterator allows only one pass; collect it first, or create another one";
        if (first.isPresent()) {
            error(first.get(), "'" + place + "' was used up in line " + at.line(), hint);
        } else if (later.stream().anyMatch(u -> u.at() != null)) {
            error(at, "the next round of the loop uses '" + place + "' again", hint);
        } else if (!later.isEmpty()) {
            error(at, "this uses up '" + place + "', which belongs to the caller", "take it without 'var', or give the caller another one");
        }
    }

    /** A variable followed by fields, or null. */
    private static String place(Expression expression) {
        return switch (expression) {
            case Name e -> e.name();
            case Member e when place(e.target()) != null -> place(e.target()) + "." + e.name();
            default -> null;
        };
    }

    /** A place as the program writes it, or null if it is too long for a message. */
    private static String text(Expression expression) {
        return switch (expression) {
            case Name e -> e.name();
            case IntegerLiteral e -> String.valueOf(e.value());
            case Member e when text(e.target()) != null -> text(e.target()) + "." + e.name();
            case Index e when text(e.target()) != null && text(e.index()) != null -> text(e.target()) + "[" + text(e.index()) + "]";
            default -> null;
        };
    }

    private Type type(Expression expression) {
        Type type = facts.type(expression);
        return type == null ? Type.Special.UNKNOWN : types.complete(type);
    }

    private void error(Position at, String message, String hint) {
        if (complete) {
            found.add(new Diagnostic(at, message, hint));
        }
    }
}
