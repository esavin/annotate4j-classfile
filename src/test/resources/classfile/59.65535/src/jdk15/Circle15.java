package jdk15;

public record Circle15(double radius) implements Shape15 {
    @Override
    public double area() {
        return Math.PI * radius * radius;
    }
}
