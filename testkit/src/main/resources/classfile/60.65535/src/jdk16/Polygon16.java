package jdk16;

/** non-sealed: open for extension again. */
public non-sealed abstract class Polygon16 implements Shape16 {
    private final int corners;

    protected Polygon16(int corners) {
        this.corners = corners;
    }

    public int corners() {
        return corners;
    }
}
