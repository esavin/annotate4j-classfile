package jdk15;

/** Pattern matching for instanceof (JEP 375, second preview in 15). */
public class Pattern15 {
    private Pattern15() {
    }

    public static String describe(Object o) {
        if (o instanceof String s) {
            return "string:" + s;
        }
        return "other";
    }
}
