package jdk14;

/** No preview feature at all: must give 58.0 with and without --enable-preview. */
public class Plain14 {
    private final int value;

    public Plain14(int value) {
        this.value = value;
    }

    public int square() {
        return value * value;
    }
}
