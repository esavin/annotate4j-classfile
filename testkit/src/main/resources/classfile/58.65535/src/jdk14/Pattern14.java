package jdk14;

/** Pattern matching for instanceof (JEP 305, first preview in 14). */
public class Pattern14 {
    private Pattern14() {
    }

    public static String describe(Object o) {
        if (o instanceof String s) {
            return "string:" + s;
        }
        if (o instanceof Integer i && i > 0) {
            return "positive int";
        }
        return "other";
    }

    public static int len(Object o) {
        return o instanceof CharSequence cs ? cs.length() : -1;
    }
}
