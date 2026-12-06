package jdk15;

public record Square15(double side) implements Shape15 {
    @Override
    public double area() {
        return side * side;
    }
}
