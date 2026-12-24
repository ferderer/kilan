package dev.kilan.names;

import java.util.List;
import java.util.Map;
import java.util.Set;

/** What the names of a file stand for, as found by the {@link Resolver}. */
public final class Names {

    private final SourceFile file;
    private final Module module;
    private final Map<String, List<Symbol>> symbols;
    private final Map<String, Set<String>> variants;

    Names(SourceFile file, Module module, Map<String, List<Symbol>> symbols, Map<String, Set<String>> variants) {
        this.file = file;
        this.module = module;
        this.symbols = symbols;
        this.variants = variants;
    }

    public SourceFile file() {
        return file;
    }

    /** The declaration with this name, or null. */
    public Symbol find(String name) {
        List<Symbol> found = symbols.getOrDefault(name, List.of());
        return found.isEmpty() ? null : found.getFirst();
    }

    /** The enum that has this variant, or null. */
    public Symbol enumWith(String variant) {
        Set<String> found = variants.getOrDefault(variant, Set.of());
        return found.isEmpty() ? null : find(found.iterator().next());
    }

    public String moduleName() {
        return module.name();
    }

    public boolean isSameModule(Names other) {
        return module == other.module;
    }

    /** Whether the 'pub' declarations of this file are visible in the other one. */
    public boolean isVisibleIn(Names other) {
        return module.isVisibleIn(other.module);
    }
}
