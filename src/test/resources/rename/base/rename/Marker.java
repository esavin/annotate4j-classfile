package rename;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * An annotation the program of the test of the renaming reads at run time (plan task
 * 5.7): a string, a class literal — of a class, of an array or of {@code void} — and an
 * array of numbers, on the class, on a field, on a method and on a parameter.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.TYPE, ElementType.FIELD, ElementType.METHOD, ElementType.PARAMETER})
public @interface Marker {

    String value();

    Class<?> type() default Object.class;

    int[] numbers() default {1, 2, 3};
}
