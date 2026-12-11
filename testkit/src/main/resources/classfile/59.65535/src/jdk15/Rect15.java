package jdk15;

/** A sealed class whose permitted subclasses are ordinary final classes. */
public sealed abstract class Rect15 implements Shape15 {
    private final String name;

    protected Rect15(String name) {
        this.name = name;
    }

    @Override
    public String toString() {
        return name;
    }

    public static final class Unit extends Rect15 {
        public Unit() {
            super("unit");
        }

        @Override
        public double area() {
            return 1.0;
        }
    }

    public static final class Half extends Rect15 {
        public Half() {
            super("half");
        }

        @Override
        public double area() {
            return 0.5;
        }
    }
}
