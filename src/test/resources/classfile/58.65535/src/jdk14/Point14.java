package jdk14;

/** Record (JEP 359, first preview in 14). */
public record Point14(int x, int y) {
    public Point14 {
        if (x < 0 || y < 0) {
            throw new IllegalArgumentException("negative coordinates");
        }
    }

    public Point14(int both) {
        this(both, both);
    }

    public int sum() {
        return x + y;
    }

    public static Point14 ORIGIN = new Point14(0, 0);
}
