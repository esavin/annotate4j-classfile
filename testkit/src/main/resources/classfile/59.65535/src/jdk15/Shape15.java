package jdk15;

/** Sealed classes and interfaces (JEP 360, first preview in 15). */
public sealed interface Shape15 permits Circle15, Square15, Rect15 {
    double area();

    static String describe(Shape15 s) {
        if (s instanceof Circle15 c) {
            return "circle r=" + c.radius() + " area=" + c.area();
        }
        if (s instanceof Rect15.Unit u) {
            return "unit " + u.area();
        }
        return "other";
    }
}
