package era14;

/** Java 1.4 language level without strictfp and assert: plain 48.0 bytes. */
public class Plain14 {
    private final String name;

    public Plain14(String name) {
        this.name = name;
    }

    public String repeat(int n) {
        StringBuffer sb = new StringBuffer();
        for (int i = 0; i < n; i++) {
            sb.append(name);
        }
        return sb.toString();
    }

    public int parse(String s) {
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException e) {
            return -1;
        }
    }
}
