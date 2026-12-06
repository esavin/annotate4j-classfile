package jdk16;

/** Records, instanceof patterns and text blocks are final in 16: expect 60.0 even with --enable-preview. */
public class Plain16 {
    record Pair(int a, int b) {
    }

    static final String DOC = """
            plain
            """;

    private Plain16() {
    }

    public static String show(Object o) {
        if (o instanceof Pair p) {
            return DOC + p.a() + p.b();
        }
        return DOC;
    }
}
