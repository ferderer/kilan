package dev.kilan.types;

import dev.kilan.syntax.Ast.AllType;
import dev.kilan.syntax.Ast.Visibility;
import dev.kilan.types.Function.Argument;
import dev.kilan.types.Type.Named;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Decides which value a function receives through 'using'. Everything is decided while checking; nothing is searched at run time.
 *
 * <p>The levels of a function are its own 'using' and the 'with' blocks around a call, from the outside inwards.
 */
final class Services {

    /** What a function needs. The name decides only among several values of the same rank. */
    record Need(String name, Type type, boolean all) {

        @Override
        public String toString() {
            return all ? "all " + ((Named) type).arguments().getFirst() : type.toString();
        }

        /** The type of a single service. */
        Type service() {
            return all ? ((Named) type).arguments().getFirst() : type;
        }
    }

    /** @param name null for a value that is given only by its type */
    record Entry(String name, Type type, boolean all) {}

    /** The values that a 'with' block or a 'using' introduces. */
    static final class Level {

        final List<Entry> entries = new ArrayList<>();
    }

    /** @param plan null if there is a problem */
    record Answer(Service plan, int level, String problem, String hint) {}

    private record Visible(Entry entry, int level, int index) {

        String name() {
            return entry.name() == null ? "a '" + entry.type() + "'" : "'" + entry.name() + "'";
        }
    }

    private final Types types;
    private final List<Function> providers;
    private final Deque<Function> building = new ArrayDeque<>();

    Services(Types types, List<Function> functions) {
        this.types = types;
        this.providers = functions.stream().filter(f -> f.visibility().isProvided())
            .sorted(Comparator.comparing((Function f) -> f.names().moduleName()).thenComparing(Function::name)).toList();
    }

    static List<Need> needs(Function function) {
        List<Need> result = new ArrayList<>();
        for (int i = 0; i < function.using().size(); i++) {
            Argument argument = function.using().get(i);
            result.add(new Need(argument.name(), argument.type(), function.syntax().using().get(i).type().orElseThrow() instanceof AllType));
        }
        return result;
    }

    /** @param root whether everything can be built here, as in 'main' */
    Answer find(Need need, List<Level> levels, boolean root) {
        return need.all() ? collect(need, levels, root) : single(need, levels, root);
    }

    private Answer single(Need need, List<Level> levels, boolean root) {
        Map<Function, Answer> built = built(need.type(), levels, root);
        List<Visible> visible = new ArrayList<>();
        Hiding hiding = new Hiding();
        for (int level = levels.size() - 1; level >= 0; level--) {
            List<Entry> entries = levels.get(level).entries;
            for (int i = 0; i < entries.size(); i++) {
                Entry entry = entries.get(i);
                if (!entry.all() && fits(entry.type(), need.type()) && !hiding.hides(entry)) {
                    visible.add(new Visible(entry, level, i));
                }
            }
            hiding.add(entries);
            hiding.add(built, level);
        }
        if (!visible.isEmpty()) {
            List<Visible> chosen = visible.size() == 1 ? visible : visible.stream().filter(v -> need.name() != null && need.name().equals(v.entry().name())).toList();
            // An inner value with the right name goes before an outer one
            return chosen.isEmpty() ? ambiguous(need, visible.stream().map(Visible::name).toList())
                : new Answer(new Service.Given(chosen.getFirst().level(), chosen.getFirst().index()), chosen.getFirst().level(), null, null);
        }
        for (Visibility rank : List.of(Visibility.PROVIDED, Visibility.PROVIDED_BY_DEFAULT)) {
            List<Function> candidates = built.keySet().stream().filter(p -> p.visibility() == rank).sorted(Comparator.comparingInt(providers::indexOf)).toList();
            if (candidates.isEmpty()) {
                continue;
            }
            List<Function> chosen = candidates.size() == 1 ? candidates : candidates.stream().filter(p -> p.name().equals(need.name())).toList();
            return chosen.size() != 1 ? ambiguous(need, candidates.stream().map(p -> "'" + p.name() + "'").toList()) : built.get(chosen.getFirst());
        }
        return missing(need, root);
    }

    private Answer collect(Need need, List<Level> levels, boolean root) {
        Map<Function, Answer> built = built(need.service(), levels, root);
        List<Service> elements = new ArrayList<>();
        Hiding hiding = new Hiding();
        List<String> hidden = new ArrayList<>();
        int owner = 0;
        boolean declared = false;
        boolean closed = false;
        boolean introduced = built.values().stream().anyMatch(a -> a.level() > 0);
        for (int level = levels.size() - 1; level >= 0 && !closed; level--) {
            List<Entry> entries = levels.get(level).entries;
            for (int i = 0; i < entries.size(); i++) {
                Entry entry = entries.get(i);
                if (entry.all() && types.unifyOnce(entry.type(), need.type())) {
                    declared = true;
                    if (!introduced) {
                        elements.add(new Service.Spread(level, i, List.copyOf(hidden)));
                        owner = Math.max(owner, level);
                    }
                } else if (!entry.all() && fits(entry.type(), need.service()) && !hiding.hides(entry)) {
                    elements.add(new Service.Given(level, i));
                    owner = Math.max(owner, level);
                }
            }
            for (Entry entry : entries) {
                if (!entry.all() && fits(entry.type(), need.service())) {
                    closed |= entry.name() == null;
                    hidden.add(entry.name());
                }
            }
            hiding.add(entries);
        }
        boolean complete = closed || declared && !introduced;
        if (!complete) {
            if (!root && !introduced) {
                return missing(need, false);
            }
            for (Function provider : providers) {
                if (provider.visibility() != Visibility.PROVIDED || !fits(provider.result(), need.service()) || hidden.contains(provider.name())) {
                    continue;
                }
                Answer answer = built.containsKey(provider) ? built.get(provider) : building.contains(provider) ? circle(provider) : missingInput(provider, levels, root);
                if (answer.problem() != null) {
                    return answer;
                }
                elements.add(answer.plan());
                owner = Math.max(owner, answer.level());
            }
        }
        return new Answer(new Service.Collected(elements, need.service(), owner), owner, null, null);
    }

    /** The 'provide' functions that can be used here, with the result of trying each one. */
    private Map<Function, Answer> built(Type type, List<Level> levels, boolean root) {
        Map<Function, Answer> result = new IdentityHashMap<>();
        for (Function provider : providers) {
            if (building.contains(provider) || !fits(provider.result(), type)) {
                continue;
            }
            Answer answer = build(provider, levels, root);
            if (root || answer.level() > 0) {
                result.put(provider, answer);
            }
        }
        return result;
    }

    private Answer missingInput(Function provider, List<Level> levels, boolean root) {
        Answer answer = build(provider, levels, root);
        return answer.problem() != null ? answer : new Answer(null, 0, "'" + provider.name() + "', which depends on nothing that is introduced here", "declare it with 'using'");
    }

    private Answer build(Function provider, List<Level> levels, boolean root) {
        building.push(provider);
        try {
            List<Service> inputs = new ArrayList<>();
            int level = 0;
            Answer failed = null;
            for (Need need : needs(provider)) {
                Answer input = find(need, levels, root);
                level = Math.max(level, input.level());
                if (input.problem() == null) {
                    inputs.add(input.plan());
                } else if (failed == null) {
                    failed = input;
                }
            }
            return failed != null ? new Answer(null, level, "'" + provider.name() + "', which needs " + failed.problem(), failed.hint())
                : new Answer(new Service.Built(provider, inputs, level), level, null, null);
        } finally {
            building.pop();
        }
    }

    private Answer missing(Need need, boolean root) {
        for (Function provider : building) {
            if (fits(provider.result(), need.service())) {
                return circle(provider);
            }
        }
        String type = "'" + need + "'";
        return root ? new Answer(null, 0, type + ", which nothing provides", "write a 'provide' function for it, or give a value with 'with'")
            : new Answer(null, 0, type + ", which is not available here", "declare 'using (" + (need.name() == null ? "service" : need.name()) + ": " + need + ")'"
                + missingValues(need));
    }

    /** What 'with' would have to introduce so that the service can be built here. */
    private String missingValues(Need need) {
        Set<String> values = new LinkedHashSet<>();
        providers.stream().filter(p -> fits(p.result(), need.type())).findFirst().ifPresent(p -> collectValues(p, values, new HashSet<>()));
        return values.isEmpty() ? "" : ", or give the " + String.join(" and ", values) + " that it is built from with 'with'";
    }

    private void collectValues(Function provider, Set<String> values, Set<Function> seen) {
        if (!seen.add(provider)) {
            return;
        }
        for (Need input : needs(provider)) {
            List<Function> found = providers.stream().filter(p -> fits(p.result(), input.service())).toList();
            if (found.isEmpty() && !input.all()) {
                values.add("'" + input + "'");
            }
            found.forEach(p -> collectValues(p, values, seen));
        }
    }

    private Answer circle(Function provider) {
        List<String> names = new ArrayList<>();
        for (Function other : building) {
            names.addFirst(other.name());
            if (other == provider) {
                break;
            }
        }
        names.add(provider.name());
        return new Answer(null, 0, "itself: " + String.join(" -> ", names), "break the circle");
    }

    private static Answer ambiguous(Need need, List<String> candidates) {
        return new Answer(null, 0, "'" + need + "', and " + candidates.stream().collect(Collectors.joining(" and ")) + " fit",
            "give the parameter the name of one of them, or state the value in the call with 'using (" + (need.name() == null ? "name" : need.name()) + " = ...)'");
    }

    private boolean fits(Type from, Type to) {
        int mark = types.mark();
        boolean fits = types.fits(from, to);
        types.undo(mark);
        return fits;
    }

    /** What inner blocks have hidden. */
    private final class Hiding {

        private final List<Entry> given = new ArrayList<>();
        private final List<Function> built = new ArrayList<>();

        void add(List<Entry> entries) {
            entries.stream().filter(e -> !e.all()).forEach(given::add);
        }

        /** What is built for a block replaces outer values, which could depend on what the block has replaced. */
        void add(Map<Function, Answer> answers, int level) {
            answers.forEach((provider, answer) -> {
                if (level > 0 && answer.level() == level) {
                    built.add(provider);
                }
            });
        }

        boolean hides(Entry outer) {
            return given.stream().anyMatch(e -> e.name() == null ? fits(e.type(), outer.type())
                    : e.name().equals(outer.name()) && (fits(e.type(), outer.type()) || fits(outer.type(), e.type())))
                || built.stream().anyMatch(p -> (fits(p.result(), outer.type()) || fits(outer.type(), p.result()))
                    && providers.stream().noneMatch(q -> q != p && q.name().equals(outer.name())));
        }
    }
}
