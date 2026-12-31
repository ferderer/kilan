package dev.kilan.run;

import dev.kilan.syntax.Ast.RecordDeclaration;
import dev.kilan.types.Definition;
import dev.kilan.types.Type;
import java.math.BigDecimal;
import java.util.Arrays;
import java.util.Objects;

/**
 * Values that consist of parts. The others are {@link Long}, {@link BigDecimal}, {@link Double}, {@link Boolean} and {@link String}.
 *
 * <p>Several variables can hold the same object, as long as nobody changes it. Whoever stores a value marks it with {@link #share},
 * and whoever changes one takes his own copy first if it is marked.
 */
abstract sealed class Value {

    private boolean shared;

    /** A copy of the outermost object. */
    abstract Value copy();

    static Object share(Object value) {
        if (value instanceof Value v) {
            v.shared = true;
        }
        return value;
    }

    static boolean isShared(Object value) {
        return value instanceof Value v && v.shared;
    }

    static final class Record extends Value {

        final Type.Named type;
        final Object[] fields;
        /** A resource is an object with an identity. Whoever copies it gets access to the same one. */
        final boolean resource;

        Record(Type.Named type, Object[] fields) {
            this(type, fields, false);
        }

        Record(Type.Named type, Object[] fields, boolean resource) {
            this.type = type;
            this.fields = fields;
            this.resource = resource;
        }

        @Override
        Value copy() {
            if (resource) {
                return this;
            }
            Arrays.stream(fields).forEach(Value::share);
            return new Record(type, fields.clone());
        }
    }

    /** @see dev.kilan.syntax.Ast.EnumDeclaration */
    static final class Variant extends Value {

        final Type.Named type;
        final String name;
        /** The value of the underlying type, or null if there is none. */
        final Object content;

        Variant(Type.Named type, String name, Object content) {
            this.type = type;
            this.name = name;
            this.content = content;
        }

        @Override
        Value copy() {
            return this;
        }
    }

    /** Only the object behind it can change, so that it is never copied. */
    static final class Reference extends Value {

        final Type.Named type;
        /** Volatile, because the content of a 'Shared' is read without its lock. */
        volatile Object content;
        /** Whether a function is changing the object. */
        boolean busy;

        Reference(Type.Named type, Object content) {
            this.type = type;
            this.content = content;
        }

        @Override
        Value copy() {
            return this;
        }
    }

    /** Something of the interpreter that a program only passes on, such as a lock. */
    static final class Handle extends Value {

        final Type.Named type;
        final Object content;

        Handle(Type.Named type, Object content) {
            this.type = type;
            this.content = content;
        }

        @Override
        Value copy() {
            return this;
        }
    }

    static final class Buffer extends Value {

        final Type.Named type;
        final Object[] items;
        int length;

        Buffer(Type.Named type, Object[] items, int length) {
            this.type = type;
            this.items = items;
            this.length = length;
        }

        @Override
        Value copy() {
            for (int i = 0; i < length; i++) {
                share(items[i]);
            }
            return new Buffer(type, items.clone(), length);
        }

        int check(long index) {
            if (index < 0 || index >= length) {
                throw new Defect("index " + index + " is outside of a buffer with " + length + " elements");
            }
            return (int) index;
        }
    }

    static final class Function extends Value {

        interface Body {

            /** @param interpreter the one of the thread that calls the function, not of the one that has created it */
            Object call(Interpreter interpreter, Object[] arguments, Interpreter.Supplied supplied);
        }

        final Body body;

        Function(Body body) {
            this.body = body;
        }

        @Override
        Value copy() {
            return this;
        }
    }

    /** Compares two records in a way of their own, or returns null. */
    interface Equality {

        Boolean equal(Record a, Record b);
    }

    /** Compares contents. Two references are equal only if they are the same object. */
    static boolean same(Object a, Object b, Equality own) {
        if (a == b) {
            return true;
        }
        return switch (a) {
            case Record x -> {
                if (!(b instanceof Record y) || x.resource || x.type.definition() != y.type.definition()) {
                    yield false;
                }
                Boolean equal = own.equal(x, y);
                yield equal != null ? equal : allSame(x.fields, y.fields, x.fields.length, own);
            }
            case Variant x -> b instanceof Variant y && x.type.definition() == y.type.definition() && x.name.equals(y.name)
                && (x.content == null || same(x.content, y.content, own));
            case Buffer x -> b instanceof Buffer y && x.length == y.length && allSame(x.items, y.items, x.length, own);
            case BigDecimal x -> b instanceof BigDecimal y && x.compareTo(y) == 0;
            case Double x -> b instanceof Double y && (double) x == y;
            case Reference x -> false;
            default -> Objects.equals(a, b);
        };
    }

    private static boolean allSame(Object[] a, Object[] b, int length, Equality own) {
        for (int i = 0; i < length; i++) {
            if (!same(a[i], b[i], own)) {
                return false;
            }
        }
        return true;
    }

    interface OwnHash {
        /** The hash code that an opaque record defines for itself, or null. */
        Long of(Record value);
    }

    /** Equal values have equal hash codes. */
    static long hash(Object value, long seed, OwnHash own) {
        return switch (value) {
            case Record v when v.resource -> mix(seed, System.identityHashCode(v));
            case Record v -> {
                Long hash = own.of(v);
                if (hash != null) {
                    yield mix(seed, hash);
                }
                long result = hash(v.type.definition().name(), seed, own);
                for (Object field : v.fields) {
                    result = mix(result, hash(field, seed, own));
                }
                yield result;
            }
            case Variant v -> v.content == null ? hash(v.name, seed, own) : mix(hash(v.name, seed, own), hash(v.content, seed, own));
            case Buffer v -> {
                long result = mix(seed, v.length);
                for (int i = 0; i < v.length; i++) {
                    result = mix(result, hash(v.items[i], seed, own));
                }
                yield result;
            }
            case Reference v -> mix(seed, System.identityHashCode(v));
            case BigDecimal v -> hash(v.stripTrailingZeros().toString(), seed, own);
            // Adding zero turns -0.0 into 0.0, which is equal
            case Double v -> mix(seed, Double.doubleToLongBits(v + 0.0));
            case String v -> {
                long result = mix(seed, v.length());
                for (int i = 0; i < v.length(); i++) {
                    result = mix(result, v.charAt(i));
                }
                yield result;
            }
            case Long v -> mix(seed, v);
            default -> mix(seed, value.hashCode());
        };
    }

    /** Good enough for the interpreter. A server needs a function such as SipHash, which resists chosen keys. */
    private static long mix(long state, long value) {
        long result = (state ^ value) * 0x9E3779B97F4A7C15L;
        result = (result ^ result >>> 32) * 0xD6E8FEB86659FD93L;
        return result ^ result >>> 29;
    }

    /** What an interpolation shows. */
    interface OwnText {
        /** The text that an opaque record defines for itself, or null. */
        String of(Record value);
    }

    /** An opaque record that does not define its text shows only its name. */
    static String text(Object value, OwnText own) {
        return switch (value) {
            case BigDecimal v -> Numbers.text(v, 1);
            case Double v -> Numbers.text(v);
            case Integer v -> Character.toString(v);
            case Byte v -> String.valueOf(Byte.toUnsignedInt(v));
            case Record v when isOpaque(v) -> {
                String text = own.of(v);
                yield text != null ? text : v.type.definition().name();
            }
            case Record v -> v.type.definition().name() + (v.fields.length == 0 ? "" : v.fields.length == 1 ? "(" + text(v.fields[0], own) + ")" : fields(v, own));
            case Variant v -> v.content == null ? v.name : v.content instanceof Record r && !isOpaque(r) ? v.name + fields(r, own) : v.name + "(" + text(v.content, own) + ")";
            case Reference v -> "Ref<" + v.type.arguments().getFirst() + ">";
            case Buffer v -> {
                StringBuilder text = new StringBuilder("[");
                for (int i = 0; i < v.length; i++) {
                    text.append(i == 0 ? "" : ", ").append(text(v.items[i], own));
                }
                yield text.append("]").toString();
            }
            default -> String.valueOf(value);
        };
    }

    private static boolean isOpaque(Record value) {
        return ((RecordDeclaration) value.type.definition().syntax()).opaque();
    }

    private static String fields(Record value, OwnText own) {
        StringBuilder text = new StringBuilder(" { ");
        var names = ((RecordDeclaration) value.type.definition().syntax()).fields();
        for (int i = 0; i < value.fields.length; i++) {
            text.append(i == 0 ? "" : ", ").append(names.get(i).name()).append(": ").append(text(value.fields[i], own));
        }
        return text.append(" }").toString();
    }

    static int indexOf(Definition record, String field) {
        var fields = ((RecordDeclaration) record.syntax()).fields();
        for (int i = 0; i < fields.size(); i++) {
            if (fields.get(i).name().equals(field)) {
                return i;
            }
        }
        throw new IllegalStateException(record + "." + field);
    }
}
