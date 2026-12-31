package dev.kilan.run;

import dev.kilan.syntax.Ast.DecimalLiteral;
import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.regex.Pattern;

/**
 * {@code Decimal} as the format Decimal128 of IEEE 754, {@code Float} as its format binary64, both without infinity and "not a number".
 */
final class Numbers {

    private static final MathContext PRECISION = new MathContext(DecimalLiteral.DIGITS, RoundingMode.HALF_EVEN);
    /** The largest number is just below 10 to the power of 6145. */
    private static final int LARGEST_EXPONENT = 6144;
    private static final int MOST_PLACES = 6176;
    private static final Pattern NUMBER = Pattern.compile("-?[0-9]+(\\.[0-9]+)?([eE][+-]?[0-9]+)?");

    private Numbers() {}

    static BigDecimal calculate(String operator, BigDecimal left, BigDecimal right) {
        return switch (operator) {
            case "+" -> rounded(left.add(right));
            case "-" -> rounded(left.subtract(right));
            case "*" -> rounded(left.multiply(right));
            default -> {
                if (right.signum() == 0) {
                    throw new Defect("division by zero");
                }
                BigDecimal result = left.divide(right, PRECISION);
                // Rounding a second time could give another result
                yield inRange(result.scale() > MOST_PLACES ? left.divide(right, MOST_PLACES, RoundingMode.HALF_EVEN) : result);
            }
        };
    }

    /** The exact result is rounded only once: to the number of digits or to the number of places. */
    private static BigDecimal rounded(BigDecimal exact) {
        boolean limitedByPlaces = (long) exact.scale() - Math.max(0, exact.precision() - DecimalLiteral.DIGITS) > MOST_PLACES;
        return inRange(limitedByPlaces ? exact.setScale(MOST_PLACES, RoundingMode.HALF_EVEN) : exact.round(PRECISION));
    }

    private static BigDecimal inRange(BigDecimal number) {
        if (exponent(number) > LARGEST_EXPONENT) {
            throw new Defect("the result is too large for a 'Decimal'");
        }
        return number;
    }

    /** Of the first digit. */
    private static long exponent(BigDecimal number) {
        return number.signum() == 0 ? 0 : (long) number.precision() - number.scale() - 1;
    }

    /** Null if the text is not a number or states one that is no {@code Decimal}. */
    static BigDecimal parse(String text) {
        if (!NUMBER.matcher(text).matches()) {
            return null;
        }
        try {
            BigDecimal number = new BigDecimal(text).stripTrailingZeros();
            return number.precision() <= DecimalLiteral.DIGITS && number.scale() <= MOST_PLACES && exponent(number) <= LARGEST_EXPONENT ? number : null;
        } catch (NumberFormatException e) {
            return null;  // the exponent is too large even for a BigDecimal
        }
    }

    static BigDecimal round(BigDecimal number, long places, String rounding) {
        if (places >= number.scale()) {
            return number;
        }
        RoundingMode mode = switch (rounding) {
            case "HalfUp" -> RoundingMode.HALF_UP;
            case "HalfEven" -> RoundingMode.HALF_EVEN;
            case "Up" -> RoundingMode.UP;
            default -> RoundingMode.DOWN;
        };
        // Before the first digit of the largest number, fewer places change nothing
        return inRange(number.setScale((int) Math.max(places, -LARGEST_EXPONENT - 2), mode));
    }

    /** With at least the given number of digits after the point. */
    static String text(BigDecimal number, long places) {
        if (places > MOST_PLACES) {
            throw new Defect("a 'Decimal' has at most " + MOST_PLACES + " places");
        }
        BigDecimal shortest = number.signum() == 0 ? BigDecimal.ZERO : number.stripTrailingZeros();
        return shortest.setScale((int) Math.max(places, Math.max(shortest.scale(), 0))).toPlainString();
    }

    static double calculate(String operator, double left, double right) {
        if (operator.equals("/") && right == 0) {
            throw new Defect("division by zero");
        }
        return finite(switch (operator) {
            case "+" -> left + right;
            case "-" -> left - right;
            case "*" -> left * right;
            default -> left / right;
        }, "the result is too large for a 'Float'");
    }

    static double finite(double number, String message) {
        if (!Double.isFinite(number)) {
            throw new Defect(message);
        }
        return number;
    }

    /** The shortest number that is closer to this one than to any other {@code Float}. */
    static BigDecimal toDecimal(double number) {
        return new BigDecimal(Double.toString(number)).stripTrailingZeros();
    }

    /** Very large and very small numbers with an exponent, because their zeros would only seem to be known. */
    static String text(double number) {
        BigDecimal shortest = toDecimal(number);
        long exponent = exponent(shortest);
        return exponent >= -6 && exponent <= 20 ? text(shortest, 1) : text(shortest.scaleByPowerOfTen((int) -exponent), 1) + "e" + exponent;
    }
}
