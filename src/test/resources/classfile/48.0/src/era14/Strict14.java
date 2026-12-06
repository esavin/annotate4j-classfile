package era14;

/**
 * Java 1.4 language level (assert, strictfp, no generics): real 48.0 bytes, see ORIGIN.md.
 */
public strictfp class Strict14 {
    private final double value;

    public Strict14(double value) {
        this.value = value;
    }

    public strictfp double scaled(double factor) {
        return value * factor / 3.0d;
    }

    static double mean(double a, double b) {
        return (a + b) / 2.0d;
    }

    public double checked(int n) {
        assert n >= 0 : "negative: " + n;
        assert value >= 0.0d;
        return n * value;
    }

    public static Class ownClass() {
        return Strict14.class;
    }

    public static Class stringClass() {
        return String.class;
    }

    public double apply(double v) {
        Scale s = new Scale() {
            public double apply(double x) {
                return x * 2.0d;
            }
        };
        return s.apply(v);
    }

    static strictfp interface Scale {
        double apply(double v);
    }

    static final class Half implements Scale {
        public double apply(double v) {
            return v * 0.5d;
        }
    }

    static Object local() {
        class Local {
            final int id = 1;
        }
        return new Local();
    }
}
