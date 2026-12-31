package dev.kilan.run;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.math.BigDecimal;

/** Calculates what decimal128.py sends: one line for each calculation. */
public final class Decimal128 {

    public static void main(String[] arguments) throws Exception {
        BufferedReader input = new BufferedReader(new InputStreamReader(System.in));
        StringBuilder output = new StringBuilder();
        for (String line = input.readLine(); line != null; line = input.readLine()) {
            try {
                output.append(calculate(line.split(" "))).append('\n');
            } catch (Defect e) {
                output.append("defect\n");
            }
        }
        System.out.print(output);
    }

    private static String calculate(String[] parts) {
        if (parts[0].equals("f")) {
            return Numbers.text(Double.parseDouble(parts[1]));
        }
        BigDecimal number = Numbers.parse(parts[1]);
        BigDecimal result = parts[0].length() > 1 ? Numbers.round(number, Long.parseLong(parts[2]), parts[0]) : Numbers.calculate(parts[0], number, Numbers.parse(parts[2]));
        return result.stripTrailingZeros().toString();
    }
}
