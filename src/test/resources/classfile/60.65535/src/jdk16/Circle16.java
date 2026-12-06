package jdk16;

public record Circle16(double radius) implements Shape16 {
    @Override
    public double area() {
        return Math.PI * radius * radius;
    }
}
