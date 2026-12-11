package jdk15;

/** No preview feature at all: must give 59.0 with and without --enable-preview. */
public class Plain15 {
    private Plain15() {
    }

    public static long fib(int n) {
        long a = 0;
        long b = 1;
        for (int i = 0; i < n; i++) {
            long t = a + b;
            a = b;
            b = t;
        }
        return a;
    }
}
