package dev.kilan.names;

import dev.kilan.syntax.Ast.Call;
import dev.kilan.syntax.Ast.Expression;
import dev.kilan.syntax.Ast.Index;
import dev.kilan.syntax.Ast.Member;
import dev.kilan.syntax.Ast.Name;
import java.util.ArrayList;
import java.util.List;

/** Compares the places that a call changes. */
public final class Places {

    private Places() {}

    /** Places are separate if they start at different variables or differ in a field. Two indexes may be equal. */
    public static boolean overlap(Expression first, Expression second) {
        List<String> a = steps(first);
        List<String> b = steps(second);
        for (int i = 0; i < Math.min(a.size(), b.size()); i++) {
            if (a.get(i).equals("()") || b.get(i).equals("()")) {
                return true;
            }
            if (!a.get(i).equals(b.get(i))) {
                return false;
            }
        }
        return true;
    }

    /** The names of the variable and its fields; '[]' stands for any element, '()' for any place that a function returns. */
    private static List<String> steps(Expression place) {
        List<String> steps = new ArrayList<>();
        switch (place) {
            case Name e -> steps.add(e.name());
            case Member e -> {
                steps.addAll(steps(e.target()));
                steps.add(e.name());
            }
            case Index e -> {
                steps.addAll(steps(e.target()));
                steps.add("[]");
            }
            case Call e when e.target() instanceof Member function -> {
                steps.addAll(steps(function.target()));
                steps.add("()");
            }
            default -> { }
        }
        return steps;
    }
}
