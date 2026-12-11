package jdk16;

public final class Square16 extends Polygon16 {
    private final double side;

    public Square16(double side) {
        super(4);
        this.side = side;
    }

    @Override
    public double area() {
        return side * side;
    }
}
