package jdk16;

/** Sealed classes and interfaces (JEP 397, second preview in 16), with a non-sealed subclass. */
public sealed interface Shape16 permits Circle16, Polygon16 {
    double area();
}
