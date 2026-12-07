package annotate4j.classfile.utils;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.UnaryOperator;

/**
 * The class names inside a descriptor, found by the grammar of the JVM specification, SE 25,
 * section 4.3: a class type is what stands between {@code L} and {@code ;} where the grammar
 * puts a class type — behind {@code [} as often as the array has dimensions, in a parameter
 * list, as a return type — and never a letter {@code L} met anywhere in the text.
 * {@code Lx/La/B;} names {@code x/La/B} and nothing else, whether or not another class of the
 * set is called {@code a/B}.
 * <p>
 * A descriptor is read in one of three forms:
 * <ul>
 * <li>a method descriptor, section 4.3.3: {@code ( FieldType* ) ( FieldType | V )};</li>
 * <li>the void descriptor {@code V}, the return descriptor of the class literal of
 *     {@code void.class} in an annotation;</li>
 * <li>a sequence of one or more field types, section 4.3.2 — a field descriptor and a return
 *     descriptor are such a sequence of one type.</li>
 * </ul>
 * The utility reads positions and does not judge a text: which of the forms a site may hold
 * is for the site to say, and whether a text is what the specification asks for there is for
 * the validator to report. A binary name inside a descriptor follows sections 4.2.1 and 4.2.2:
 * identifiers separated by {@code /}, each of at least one code point and without {@code .},
 * {@code ;} and {@code [}.
 * <p>
 * A text the grammar does not read is {@code Optional.empty()} from both methods — never an
 * empty list with the text back — so that a caller cannot take a broken descriptor for a
 * descriptor without classes.
 *
 * @author Eugene Savin
 */
public final class Descriptors {

    /** The base types of section 4.3.2. */
    private static final String BASE_TYPES = "BCDFIJSZ";

    private Descriptors() {
    }

    /**
     * The binary names of the classes the descriptor names, in the order in which they appear
     * in the text, a name repeated as often as it stands in it.
     *
     * @param descriptor the text of a {@code CONSTANT_Utf8_info} structure that holds a descriptor
     * @return the names; an empty list for a descriptor without classes; {@code Optional.empty()}
     *         when the text is not read by the grammar of section 4.3
     * @throws NullPointerException when {@code descriptor} is {@code null}
     */
    public static Optional<List<String>> classNames(String descriptor) {
        Objects.requireNonNull(descriptor, "descriptor");
        Reading reading = new Reading(descriptor);
        return reading.read(null) ? Optional.of(List.copyOf(reading.names)) : Optional.empty();
    }

    /**
     * The descriptor with every class name replaced by what the operator makes of it. The
     * operator receives each binary name the descriptor names, in the order of
     * {@link #classNames(String)}, and gives the binary name to write instead; a name equal to
     * the one received changes nothing.
     *
     * @param descriptor the text of a {@code CONSTANT_Utf8_info} structure that holds a descriptor
     * @param classNames what every binary name of the descriptor becomes
     * @return the descriptor with the new names, or the very text given when no name changed;
     *         {@code Optional.empty()} when the text is not read by the grammar of section 4.3
     * @throws NullPointerException when an argument is {@code null}, or when the operator gives
     *         {@code null} for a name
     * @throws IllegalArgumentException when the operator gives a name a descriptor cannot spell
     */
    public static Optional<String> rewrite(String descriptor, UnaryOperator<String> classNames) {
        Objects.requireNonNull(descriptor, "descriptor");
        Objects.requireNonNull(classNames, "classNames");
        Reading reading = new Reading(descriptor);
        if (!reading.read(classNames)) {
            return Optional.empty();
        }
        return Optional.of(reading.changed ? reading.text.toString() : descriptor);
    }

    /**
     * One reading of a descriptor: the names in their order and the text with the new names,
     * built in one pass. With no operator only the names are collected.
     */
    private static final class Reading {
        private final String source;
        private final List<String> names = new ArrayList<String>();
        private final StringBuilder text = new StringBuilder();
        private int position;
        private boolean changed;

        private Reading(String source) {
            this.source = source;
        }

        /** Reads the whole text; false when the grammar does not read it to its end. */
        private boolean read(UnaryOperator<String> rename) {
            boolean read = source.startsWith("(") ? methodDescriptor(rename) : voidOrFieldTypes(rename);
            return read && position == source.length();
        }

        /** {@code ( FieldType* ) ( FieldType | V )} */
        private boolean methodDescriptor(UnaryOperator<String> rename) {
            copy();                                               // (
            while (!at(')')) {
                if (!fieldType(rename)) {
                    return false;                                 // the end of the text, or no field type
                }
            }
            copy();                                               // )
            return at('V') ? copy() : fieldType(rename);
        }

        /** {@code V}, or one or more field types. */
        private boolean voidOrFieldTypes(UnaryOperator<String> rename) {
            if (source.equals("V")) {
                return copy();
            }
            boolean any = false;
            while (!end()) {
                if (!fieldType(rename)) {
                    return false;
                }
                any = true;
            }
            return any;
        }

        /** A field type of section 4.3.2: a base type, {@code L ClassName ;}, or an array of one. */
        private boolean fieldType(UnaryOperator<String> rename) {
            if (end()) {
                return false;
            }
            char c = source.charAt(position);
            if (c == '[') {
                return copy() && fieldType(rename);
            }
            if (c != 'L') {
                return BASE_TYPES.indexOf(c) >= 0 && copy();
            }
            int end = source.indexOf(';', position + 1);
            if (end < 0) {
                return false;                                     // L without ;
            }
            String name = source.substring(position + 1, end);
            if (!isClassName(name)) {
                return false;
            }
            String newName = rename == null ? name : renamed(rename, name);
            names.add(newName);
            changed |= !newName.equals(name);
            text.append('L').append(newName).append(';');
            position = end + 1;
            return true;
        }

        private boolean at(char c) {
            return !end() && source.charAt(position) == c;
        }

        private boolean end() {
            return position == source.length();
        }

        /** Takes the current character as it is. */
        private boolean copy() {
            text.append(source.charAt(position++));
            return true;
        }
    }

    /**
     * What the operator makes of a name: the same name, or one a descriptor can spell between
     * {@code L} and {@code ;}.
     */
    private static String renamed(UnaryOperator<String> rename, String name) {
        String newName = rename.apply(name);
        if (newName == null) {
            throw new NullPointerException("the operator returned null for the class " + name);
        }
        if (!newName.equals(name) && !isClassName(newName)) {
            throw new IllegalArgumentException("the operator returned \"" + newName + "\" for the class \"" + name
                    + "\": not a binary name a descriptor can spell (the JVM specification, sections 4.2.1 and 4.2.2)");
        }
        return newName;
    }

    /**
     * A binary name as sections 4.2.1 and 4.2.2 spell it: identifiers separated by {@code /},
     * each of at least one code point and without {@code .}, {@code ;} and {@code [}.
     */
    private static boolean isClassName(String name) {
        if (name.isEmpty()) {
            return false;
        }
        int identifierStart = 0;
        for (int i = 0; i <= name.length(); i++) {
            if (i < name.length()) {
                char c = name.charAt(i);
                if (c != '/') {
                    if (c == '.' || c == ';' || c == '[') {
                        return false;
                    }
                    continue;
                }
            }
            if (i == identifierStart) {
                return false;                                     // an empty identifier
            }
            identifierStart = i + 1;
        }
        return true;
    }
}
