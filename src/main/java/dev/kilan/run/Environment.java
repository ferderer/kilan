package dev.kilan.run;

import dev.kilan.types.Type;
import java.util.Map;

/** The type arguments of a running function. There is one object for each combination, so that results can be remembered. */
final class Environment {

    final Map<Type.Parameter, Type> arguments;

    Environment(Map<Type.Parameter, Type> arguments) {
        this.arguments = arguments;
    }

    Type get(Type.Parameter parameter) {
        return arguments.get(parameter);
    }
}
