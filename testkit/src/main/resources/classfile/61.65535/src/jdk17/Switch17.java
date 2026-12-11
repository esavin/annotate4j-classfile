package jdk17;

/** Pattern matching for switch (JEP 406, first preview in 17). */
public class Switch17 {
    private Switch17() {
    }

    public static String format(Object o) {
        return switch (o) {
            case null -> "null";
            case Integer i && i > 0 -> "positive " + i;
            case Integer i -> "int " + i;
            case String s -> "string " + s;
            default -> "unknown";
        };
    }
}
