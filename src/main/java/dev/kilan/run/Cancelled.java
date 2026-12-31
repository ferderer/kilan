package dev.kilan.run;

/** The end of a task whose result nobody needs any more. No program can stop it. */
final class Cancelled extends RuntimeException {

    Cancelled() {
        super(null, null, false, false);
    }
}
