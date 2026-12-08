package rename;

import java.util.Arrays;

/**
 * The program of the test of the renaming over a compiled program (plan task 5.7):
 * {@link #run()} builds one string out of everything a class file format spells —
 * inheritance and calls of the superclass, interfaces with a default method, a static
 * nested class, an inner class of a generic outer class, a local class and an anonymous
 * class, generics with a generic method and a wildcard, lambdas and a method reference,
 * annotations read at run time with class literals of a class, of an array and of
 * {@code void}, an enumeration, an exception, array constants, a class looked up by its
 * name from a string constant, a string constant that shares its entry of the constant
 * pool with the name of a class — and, when the release has records and the sources of
 * {@code rename.records} are compiled with it, a record looked up by its name.
 * <p>
 * The string says no binary name: a class is named by its simple name only, so that the
 * renaming of the package does not change what the program says.
 */
@Marker(value = "app", type = App.class, numbers = {4, 5})
public class App {

    public static abstract class Shape {
        protected final String name;

        protected Shape(String name) {
            this.name = name;
        }

        public abstract double area();

        public String describe() {
            return name + "(" + area() + ")";
        }
    }

    public static class Circle extends Shape implements Named {
        private final double radius;

        public Circle(double radius) {
            super("circle");
            this.radius = radius;
        }

        @Override
        public double area() {
            return Math.PI * radius * radius;
        }

        @Override
        public String name() {
            return describe();
        }
    }

    public static class Square extends Shape {
        private final double side;

        public Square(double side) {
            super("square");
            this.side = side;
        }

        @Override
        public double area() {
            return side * side;
        }

        public double area(double scale) {
            return area() * scale;
        }
    }

    public interface Named {
        String name();

        default String label() {
            return "[" + name() + "]";
        }
    }

    public static class Box<T> {
        public final T value;

        public Box(T value) {
            this.value = value;
        }

        public T get() {
            return value;
        }
    }

    public static class Outer<T> {
        public final T seed;

        public Outer(T seed) {
            this.seed = seed;
        }

        public class Inner {
            public T seed() {
                return seed;
            }
        }

        public static class Nested {
            public static final String N = "nested";
        }
    }

    public static class Sub extends Outer<String> {
        public final Outer<String>.Inner inner = new Inner();

        public Sub() {
            super("seed");
        }
    }

    public interface Calc {
        int apply(int a, int b);
    }

    public enum Color {
        RED("r"), GREEN("g");

        private final String letter;

        Color(String letter) {
            this.letter = letter;
        }

        public String letter() {
            return letter;
        }
    }

    public static class Boom extends Exception {
        public Boom(String message) {
            super(message);
        }
    }

    /** The name of this class as a string constant: a lookup of the class by it works only when the constant follows the renaming. */
    public static final String OWN_NAME = "rename.App";

    /**
     * The binary name of the annotation as a string constant. It is the same bytes as the
     * name of the class in the class entry of this file, so the compiler gives both one
     * entry of the constant pool: data that says what a type says.
     */
    public static final String MARKER_AS_BINARY_NAME = "rename/Marker";

    @Marker(value = "circle", type = Circle[].class)
    private final Circle circle = new Circle(2);

    public static double areaOf(@Marker(value = "param", type = Square.class) Shape shape) {
        return shape.area();
    }

    @Marker(value = "void", type = void.class)
    public static double staticArea(Shape shape) {
        return areaOf(shape);
    }

    public static <T> Box<T> of(T value) {
        return new Box<T>(value);
    }

    public static int square(int a, int ignored) {
        return a * a;
    }

    public static String run() {
        StringBuilder out = new StringBuilder();
        // inheritance: an overridden method and a call through the superclass
        Shape circle = new Circle(2);
        Shape square = new Square(3);
        out.append(circle.describe()).append(';');
        out.append(square.area()).append(';');
        out.append(((Square) square).area(2)).append(';');
        // interfaces: a default method and the method it calls
        out.append(((Named) circle).label()).append(';');
        // a static nested class, an inner class of a generic outer class, a local class, an anonymous class
        out.append(Outer.Nested.N).append(';');
        Sub sub = new Sub();
        out.append(sub.inner.seed()).append(';');
        class Local {
            @Override
            public String toString() {
                return "local";
            }
        }
        out.append(new Local()).append(';');
        Object anonymous = new Object() {
            @Override
            public String toString() {
                return "anonymous";
            }
        };
        out.append(anonymous).append(';');
        // generics: a generic class, a generic method, a wildcard
        Box<String> box = new Box<String>("boxed");
        out.append(box.get()).append(';');
        out.append(App.<Integer>of(41).get() + 1).append(';');
        Box<? extends Number> wildcard = new Box<Double>(2.5);
        out.append(wildcard.get().doubleValue()).append(';');
        // lambdas and a method reference
        Calc add = new Calc() {
            public int apply(int a, int b) {
                return a + b;
            }
        };
        Calc lambda = (a, b) -> a - b;
        Calc reference = App::square;
        out.append(add.apply(2, 3)).append(';');
        out.append(lambda.apply(5, 1)).append(';');
        out.append(reference.apply(4, 0)).append(';');
        Runnable nothing = () -> {
        };
        nothing.run();
        out.append("ran").append(';');
        // annotations read at run time, with the class literals of a class, of an array and of void
        try {
            Marker onClass = App.class.getAnnotation(Marker.class);
            out.append(onClass.value()).append(':').append(onClass.type().getSimpleName()).append(':')
                    .append(Arrays.toString(onClass.numbers())).append(';');
            Marker onField = App.class.getDeclaredField("circle").getAnnotation(Marker.class);
            out.append(onField.type().getComponentType().getSimpleName()).append(';');
            Marker onMethod = App.class.getDeclaredMethod("staticArea", Shape.class).getAnnotation(Marker.class);
            out.append(onMethod.type()).append(';');
            Marker onParameter = (Marker) App.class.getDeclaredMethod("areaOf", Shape.class).getParameterAnnotations()[0][0];
            out.append(onParameter.value()).append(':').append(onParameter.type().getSimpleName()).append(';');
            out.append(staticArea(new Circle(1)) > 3).append(';');
        } catch (NoSuchFieldException e) {
            out.append("no field").append(';');
        } catch (NoSuchMethodException e) {
            out.append("no method").append(';');
        }
        // an enumeration
        out.append(Color.RED.name()).append(':').append(Color.GREEN.letter()).append(':')
                .append(Color.valueOf("GREEN").ordinal()).append(':').append(Color.values().length).append(';');
        // an exception
        try {
            throw new Boom("boom");
        } catch (Boom boom) {
            out.append(boom.getMessage()).append(';');
        } finally {
            out.append("finally").append(';');
        }
        // array constants
        out.append(Circle[].class.getComponentType().getSimpleName()).append(';');
        out.append(Color[][].class.getComponentType().isArray()).append(';');
        out.append(int[][].class.getSimpleName()).append(';');
        out.append(new Circle[0].length).append(';');
        // a string constant that shares its entry with the name of a class: the program compares it with the class at run time
        out.append(Marker.class.getName().replace('.', '/').equals(MARKER_AS_BINARY_NAME)).append(';');
        // a class looked up by its name from a string constant that names the class
        try {
            out.append(Class.forName(OWN_NAME).getSimpleName()).append(';');
        } catch (ClassNotFoundException e) {
            out.append("no own class").append(';');
        }
        // the records of the release, when the sources of the records were compiled: looked up by name
        try {
            Class<?> records = Class.forName("rename.records.Records");
            out.append(records.getMethod("feature").invoke(null));
        } catch (ClassNotFoundException e) {
            out.append("no records");
        } catch (IllegalAccessException e) {
            out.append("no access to the records");
        } catch (java.lang.reflect.InvocationTargetException e) {
            out.append("the records threw ").append(e.getCause());
        } catch (NoSuchMethodException e) {
            out.append("no feature");
        }
        return out.toString();
    }
}
