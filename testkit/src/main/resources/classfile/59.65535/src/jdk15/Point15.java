package jdk15;

/** Record (JEP 384, second preview in 15). */
public record Point15(int x, int y) implements Comparable<Point15> {
    public Point15 {
        if (x < 0 || y < 0) {
            throw new IllegalArgumentException("negative coordinates");
        }
    }

    public Point15(int both) {
        this(both, both);
    }

    @Override
    public int compareTo(Point15 other) {
        return Integer.compare(sum(), other.sum());
    }

    public int sum() {
        return x + y;
    }
}
