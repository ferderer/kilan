package dev.kilan.run;

/** Something that holds a value and can receive another one: a variable, a field, an element or the object behind a reference. */
interface Place {

    Object read();

    void write(Object value);

    /** The reference through which the place is reached, or null. */
    Value.Reference reference();

    /** The value, ready to be changed. Nobody else sees the change. */
    default Object own() {
        Object value = read();
        if (Value.isShared(value)) {
            Value copy = ((Value) value).copy();
            if (copy != value) {
                write(copy);
            }
            return copy;
        }
        return value;
    }

    /** A local variable. */
    final class Variable implements Place {

        private Object value;
        /** Whether nobody else can hold the value when the function ends. False for parameters and names in patterns. */
        final boolean owned;

        Variable(Object value, boolean owned) {
            this.value = value;
            this.owned = owned;
        }

        @Override
        public Object read() {
            return value;
        }

        @Override
        public void write(Object value) {
            this.value = value;
        }

        @Override
        public Value.Reference reference() {
            return null;
        }
    }

    record Field(Place object, int index) implements Place {

        @Override
        public Object read() {
            return ((Value.Record) object.read()).fields[index];
        }

        @Override
        public void write(Object value) {
            ((Value.Record) object.own()).fields[index] = value;
        }

        @Override
        public Object own() {
            object.own();
            return Place.super.own();
        }

        @Override
        public Value.Reference reference() {
            return object.reference();
        }
    }

    record Element(Place buffer, int index) implements Place {

        @Override
        public Object read() {
            return ((Value.Buffer) buffer.read()).items[index];
        }

        @Override
        public void write(Object value) {
            ((Value.Buffer) buffer.own()).items[index] = value;
        }

        @Override
        public Object own() {
            buffer.own();
            return Place.super.own();
        }

        @Override
        public Value.Reference reference() {
            return buffer.reference();
        }
    }

    record Content(Value.Reference reference) implements Place {

        @Override
        public Object read() {
            return reference.content;
        }

        @Override
        public void write(Object value) {
            reference.content = value;
        }
    }
}
