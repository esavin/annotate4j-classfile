package jdk14;

/** Text block (JEP 368, second preview in 14). */
public class TextBlock14 {
    public static final String TABLE = """
            id | name
            1  | one
            2  | two
            """;

    private TextBlock14() {
    }

    public static int rows() {
        return TABLE.lines().toArray().length;
    }
}
