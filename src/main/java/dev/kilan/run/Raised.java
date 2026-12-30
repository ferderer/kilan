package dev.kilan.run;

/** An error on its way to a 'catch'. */
public final class Raised extends RuntimeException {

    private final Object error;

    Raised(Object error) {
        this(error, null);
    }

    /** @param text what the user sees if nobody has handled the error */
    Raised(Object error, String text) {
        super(text, null, false, false);
        this.error = error;
    }

    Object error() {
        return error;
    }
}
