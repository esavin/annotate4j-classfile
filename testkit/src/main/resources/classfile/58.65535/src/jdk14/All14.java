package jdk14;

import java.util.List;
import java.util.function.IntFunction;

/** Record + instanceof pattern + text block + nested classes in one compilation unit. */
public class All14 {
    // JDK-14 quirk: the first-preview javac demands a public canonical constructor for a nested
    // record ("invalid canonical constructor in record Range" otherwise); fixed in 15.
    record Range(int lo, int hi) {
        public Range(int lo, int hi) {
            this.lo = lo;
            this.hi = hi;
            if (lo > hi) {
                throw new IllegalArgumentException(lo + " > " + hi);
            }
        }
    }

    static final String TABLE = """
            id | name
            1  | one
            """;

    static final ThreadLocal<Range> LAST = new ThreadLocal<>();

    static String pick(Object o) {
        if (o instanceof String s && !s.isEmpty()) {
            return s;
        }
        if (o instanceof List<?> l) {
            return l.toString();
        }
        return "none";
    }

    static IntFunction<String> lambda(int base) {
        return n -> TABLE + base + n;
    }

    static class Inner {
        final Range range = new Range(1, 2);
    }

    static Number anon() {
        return new Number() {
            @Override
            public int intValue() {
                return 1;
            }

            @Override
            public long longValue() {
                return 1L;
            }

            @Override
            public float floatValue() {
                return 1f;
            }

            @Override
            public double doubleValue() {
                return 1d;
            }
        };
    }

    static Object local() {
        class Local {
            final int id = 7;
        }
        return new Local();
    }
}
