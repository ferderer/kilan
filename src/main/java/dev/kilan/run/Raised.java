package dev.kilan.run;

/** An error on its way to a 'catch'. */
public final class Raised extends RuntimeException {

    private final Object error;

    Raised(Object error) {
        super(Value.text(error), null, false, false);
        this.error = error;
    }

    Object error() {
        return error;
    }
}
