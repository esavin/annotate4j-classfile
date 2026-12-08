package rename.records;

import java.util.List;

/**
 * The records of the program of the test of the renaming (plan task 5.7), compiled with
 * the releases that have records. {@link #feature()} says what the records give: the
 * accessors, the constructor, {@code equals}, {@code hashCode} and {@code toString} the
 * compiler derives, a generic record, and a signature that names a record inside a
 * type argument.
 */
public final class Records {

    public record Point(int x, String label) {
        public Point shifted(int by) {
            return new Point(x + by, label);
        }
    }

    public record Line(Point start, Point end) {
        public int length() {
            return end.x() - start.x();
        }
    }

    public record Holder<T>(T value) {
    }

    public static String feature() {
        Point point = new Point(1, "one");
        Line line = new Line(point, point.shifted(4));
        List<Point> points = List.of(point, line.end());
        Holder<String> holder = new Holder<String>("held");
        return "record " + point + " " + point.equals(new Point(1, "one")) + " " + (point.hashCode() == new Point(1, "one").hashCode())
                + " " + line.length() + " " + points.size() + " " + points.get(1).label() + " " + holder.value() + " "
                + holder.getClass().getSuperclass().getSimpleName();
    }
}
