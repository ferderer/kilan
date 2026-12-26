package dev.kilan.types;

import java.util.List;
import java.util.stream.Stream;

/** Where a value for 'using' comes from. Levels count from the 'using' of the function inwards. */
public sealed interface Service {

    /** A value that a 'with' block or the function has received. */
    record Given(int level, int index) implements Service {}

    /** A collection that the function has received, without the elements that inner blocks hide. */
    record Spread(int level, int index, List<String> hidden) implements Service {}

    /** The result of a 'provide' function. Each scope contains it once. */
    record Built(Function provider, List<Service> inputs, int level) implements Service {}

    /** {@code all T} */
    record Collected(List<Service> elements, Type element, int level) implements Service {}

    /** All 'provide' functions that can be called for it. */
    default Stream<Function> providers() {
        return switch (this) {
            case Given s -> Stream.of();
            case Spread s -> Stream.of();
            case Built s -> Stream.concat(Stream.of(s.provider()), s.inputs().stream().flatMap(Service::providers));
            case Collected s -> s.elements().stream().flatMap(Service::providers);
        };
    }
}
