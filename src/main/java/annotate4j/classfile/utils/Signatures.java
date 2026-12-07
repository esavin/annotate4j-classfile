package annotate4j.classfile.utils;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.UnaryOperator;

/**
 * The class names inside a signature, found by the grammar of the JVM specification, SE 25,
 * section 4.7.9.1. A signature is read in the form its first characters give: a method
 * signature starts with {@code (}, or with its type parameters and then {@code (}; a class
 * signature with {@code L}, or with its type parameters and then {@code L}; the signature of
 * a field, of a formal parameter, of a local variable or of a record component is one
 * reference type signature, starting with {@code L}, {@code T} or {@code [}.
 * <p>
 * A class type signature is read as one binary name: every suffix after a dot is joined to
 * it with {@code $} and the type arguments are erased, the way section 4.7.9.1 maps a
 * signature to the binary name of the class it denotes. {@code Lpkg/Outer<TT;>.Inner;} names
 * {@code pkg/Outer$Inner} and {@code Lpkg/Outer$Entry.1;} names {@code pkg/Outer$Entry$1};
 * a type variable names nothing.
 * <p>
 * {@link #rewrite} changes the class types of a signature from the same grammar:
 * <ul>
 * <li>the operator receives the full binary name of every class type and then, for one
 *     written in the suffix form of a nested class, the binary name of every outer class
 *     the suffixes name; it gives the binary name to write instead;</li>
 * <li>a class type whose full name was renamed is printed in the binary form of its new
 *     name, with its own type arguments and without the ones of its outer classes:
 *     {@code Lpkg/Outer<Lo/x/D;>.Inner<Le/y/F;>;} with {@code pkg/Outer$Inner} renamed to
 *     {@code b/In} becomes {@code Lb/In<Le/y/F;>;};</li>
 * <li>a class type of which only an outer class was renamed keeps its full name — an inner
 *     class is not renamed with its outer class — but is printed in the binary form of that
 *     name, so that the text no longer names the old outer class:
 *     {@code Lpkg/Outer<TT;>.Inner;} with {@code pkg/Outer} renamed becomes
 *     {@code Lpkg/Outer$Inner;};</li>
 * <li>a class type that keeps its full name and its outer classes is left as it was
 *     written, and only the class types inside its type arguments are rewritten;</li>
 * <li>a text in which nothing changed is given back as it is.</li>
 * </ul>
 * An identifier of the grammar has at least one code point and none of {@code . ; [ / < > :}.
 * A text the grammar does not read is {@code Optional.empty()} from both methods, never an
 * empty list with the text back, so that a caller cannot take a broken signature for one
 * without classes. The utility reads positions and does not judge a signature against the
 * method or the class it belongs to.
 *
 * @author Eugene Savin
 */
public final class Signatures {

    /** The base types of section 4.3.2, repeated by section 4.7.9.1. */
    private static final String BASE_TYPES = "BCDFIJSZ";

    private Signatures() {
    }

    /**
     * The binary names of the classes the signature names, in the order in which their class
     * types start in the text — a class type before the class types of its type arguments —
     * a name repeated as often as it stands in the text.
     *
     * @param signature the text of a {@code CONSTANT_Utf8_info} structure that holds a signature
     * @return the names; an empty list for a signature without classes; {@code Optional.empty()}
     *         when the text is not read by the grammar of section 4.7.9.1
     * @throws NullPointerException when {@code signature} is {@code null}
     */
    public static Optional<List<String>> classNames(String signature) {
        Objects.requireNonNull(signature, "signature");
        Reading reading = new Reading(signature, null);
        Node root = reading.read();
        return root == null ? Optional.empty() : Optional.of(List.copyOf(reading.names));
    }

    /**
     * The signature with every class type changed by what the operator makes of its names.
     * The operator receives binary names, in the order {@link #classNames(String)} gives the
     * full ones and after each of them the outer classes of its suffix form, and gives the
     * binary name to write instead; a name equal to the one received changes nothing.
     *
     * @param signature the text of a {@code CONSTANT_Utf8_info} structure that holds a signature
     * @param classNames what every binary name of the signature becomes
     * @return the signature with the new names, or the very text given when nothing changed;
     *         {@code Optional.empty()} when the text is not read by the grammar of section 4.7.9.1
     * @throws NullPointerException when an argument is {@code null}, or when the operator gives
     *         {@code null} for a name
     * @throws IllegalArgumentException when the operator gives a name a signature cannot spell
     */
    public static Optional<String> rewrite(String signature, UnaryOperator<String> classNames) {
        Objects.requireNonNull(signature, "signature");
        Objects.requireNonNull(classNames, "classNames");
        Reading reading = new Reading(signature, classNames);
        Node root = reading.read();
        if (root == null) {
            return Optional.empty();
        }
        return Optional.of(root.changed ? root.text(reading) : signature);
    }

    // ---- the grammar ----

    /**
     * One reading of a signature: a recursive descent over the text that builds a node of the
     * grammar for every part of it, with the span the part occupies. With an operator every
     * class type is renamed as it is read; without one only the names are collected.
     */
    private static final class Reading {
        private final String source;
        private final UnaryOperator<String> rename;
        /** The binary names in the order of appearance; the slot of a class type is reserved at its {@code L}. */
        private final List<String> names = new ArrayList<String>();
        private int position;

        private Reading(String source, UnaryOperator<String> rename) {
            this.source = source;
            this.rename = rename;
        }

        /** Reads the whole text; {@code null} when the grammar does not read it to its end. */
        private Node read() {
            char first = source.isEmpty() ? 0 : source.charAt(0);
            Node root;
            if (first == '(') {
                root = methodSignature(null);
            } else if (first == '<') {
                TypeParameters typeParameters = typeParameters();
                if (typeParameters == null) {
                    return null;
                }
                root = at('(') ? methodSignature(typeParameters) : at('L') ? classSignature(typeParameters) : null;
            } else if (first == 'L') {
                root = classSignature(null);
            } else {
                root = referenceType();                 // FieldSignature: one reference type signature
            }
            return root != null && position == source.length() ? root : null;
        }

        /** MethodSignature: {@code [TypeParameters] ( {JavaTypeSignature} ) Result {ThrowsSignature}} */
        private Node methodSignature(TypeParameters typeParameters) {
            MethodSignature signature = new MethodSignature(position, typeParameters);
            signature.changed |= typeParameters != null && typeParameters.changed;
            position++;                                              // (
            while (!at(')')) {
                Node parameter = javaType();
                if (parameter == null) {
                    return null;
                }
                signature.parameters.add(parameter);
                signature.changed |= parameter.changed;
            }
            position++;                                              // )
            if (at('V')) {                                           // VoidDescriptor
                signature.result = baseType();
            } else {
                signature.result = javaType();
                if (signature.result == null) {
                    return null;                                     // no result
                }
            }
            signature.changed |= signature.result.changed;
            while (at('^')) {
                position++;
                // ThrowsSignature: ^ ClassTypeSignature | ^ TypeVariableSignature — an array is not thrown
                Node type = at('L') || at('T') ? referenceType() : null;
                if (type == null) {
                    return null;
                }
                signature.thrown.add(type);
                signature.changed |= type.changed;
            }
            return close(signature);
        }

        /** ClassSignature: {@code [TypeParameters] SuperclassSignature {SuperinterfaceSignature}} */
        private Node classSignature(TypeParameters typeParameters) {
            ClassSignature signature = new ClassSignature(position, typeParameters);
            signature.changed |= typeParameters != null && typeParameters.changed;
            ClassType superclass = classType();
            if (superclass == null) {
                return null;                                         // no superclass
            }
            signature.types.add(superclass);
            signature.changed |= superclass.changed;
            while (at('L')) {
                ClassType type = classType();
                if (type == null) {
                    return null;
                }
                signature.types.add(type);
                signature.changed |= type.changed;
            }
            return close(signature);
        }

        /**
         * ClassTypeSignature: {@code L [PackageSpecifier] SimpleClassTypeSignature {ClassTypeSignatureSuffix} ;}.
         * The simple class types are read from the package specifier to the last suffix; the
         * binary name of the class type joins them with {@code $}, and every one before the
         * last is an outer class the suffix form names.
         */
        private ClassType classType() {
            ClassType type = new ClassType(position);
            position++;                                              // L
            int slot = names.size();                                 // the class type comes before the classes of its arguments
            names.add(null);
            StringBuilder packagePart = new StringBuilder();
            String identifier = identifier();
            if (identifier == null) {
                return null;
            }
            while (at('/')) {                                        // PackageSpecifier
                packagePart.append(identifier).append('/');
                position++;
                identifier = identifier();
                if (identifier == null) {
                    return null;
                }
            }
            type.packagePart = packagePart.toString();
            String binaryName = type.packagePart + identifier;
            List<String> named = new ArrayList<String>();           // the outer classes, then the class itself
            while (true) {
                TypeArguments arguments = null;
                if (at('<')) {
                    arguments = typeArguments();
                    if (arguments == null) {
                        return null;
                    }
                    type.changed |= arguments.changed;
                }
                type.simples.add(new SimpleType(identifier, arguments));
                named.add(binaryName);
                if (!at('.')) {
                    break;
                }
                position++;                                         // ClassTypeSignatureSuffix
                identifier = identifier();
                if (identifier == null) {
                    return null;
                }
                binaryName = binaryName + "$" + identifier;
            }
            if (!at(';')) {
                return null;
            }
            position++;
            close(type);
            String newName = rename == null ? binaryName : renamed(binaryName);
            boolean nameChanged = !newName.equals(binaryName);
            for (int i = 0; i < named.size() - 1; i++) {           // the outer classes: everything but the last
                nameChanged |= rename != null && !renamed(named.get(i)).equals(named.get(i));
            }
            names.set(slot, newName);
            type.newName = newName;
            type.renamed = nameChanged;
            type.changed |= nameChanged;
            return type;
        }

        /** TypeArguments: {@code < TypeArgument {TypeArgument} >} — at least one argument. */
        private TypeArguments typeArguments() {
            TypeArguments arguments = new TypeArguments(position);
            position++;                                              // <
            do {
                TypeArgument argument = typeArgument();
                if (argument == null) {
                    return null;                                     // the end of the text, or no type argument
                }
                arguments.arguments.add(argument);
                arguments.changed |= argument.changed;
            } while (!at('>'));
            position++;                                              // >
            return close(arguments);
        }

        /** TypeArgument: {@code [WildcardIndicator] ReferenceTypeSignature} or {@code *} */
        private TypeArgument typeArgument() {
            TypeArgument argument = new TypeArgument(position);
            if (at('*')) {
                argument.wildcard = '*';
                position++;
                return close(argument);
            }
            if (at('+') || at('-')) {
                argument.wildcard = source.charAt(position);
                position++;
            }
            argument.type = referenceType();
            if (argument.type == null) {
                return null;
            }
            argument.changed |= argument.type.changed;
            return close(argument);
        }

        /** JavaTypeSignature: a reference type signature or a base type. */
        private Node javaType() {
            return !end() && BASE_TYPES.indexOf(source.charAt(position)) >= 0 ? baseType() : referenceType();
        }

        /** ReferenceTypeSignature: {@code L} a class type, {@code T} a type variable, {@code [} an array. */
        private Node referenceType() {
            if (end()) {
                return null;
            }
            char c = source.charAt(position);
            if (c == 'L') {
                return classType();
            }
            if (c == 'T') {
                TypeVariable variable = new TypeVariable(position);
                position++;
                if (identifier() == null || !at(';')) {
                    return null;
                }
                position++;
                return close(variable);
            }
            if (c != '[') {
                return null;
            }
            ArrayType array = new ArrayType(position);
            position++;
            array.component = javaType();
            if (array.component == null) {
                return null;
            }
            array.changed |= array.component.changed;
            return close(array);
        }

        private BaseType baseType() {
            BaseType type = new BaseType(position);
            position++;
            return close(type);
        }

        /** TypeParameters: {@code < TypeParameter {TypeParameter} >} — at least one parameter. */
        private TypeParameters typeParameters() {
            TypeParameters parameters = new TypeParameters(position);
            position++;                                              // <
            do {
                TypeParameter parameter = typeParameter();
                if (parameter == null) {
                    return null;                                     // the end of the text, or no type parameter
                }
                parameters.parameters.add(parameter);
                parameters.changed |= parameter.changed;
            } while (!at('>'));
            position++;                                              // >
            return close(parameters);
        }

        /** TypeParameter: {@code Identifier ClassBound {InterfaceBound}} */
        private TypeParameter typeParameter() {
            TypeParameter parameter = new TypeParameter(position);
            parameter.identifier = identifier();
            if (parameter.identifier == null || !at(':')) {
                return null;
            }
            position++;                                              // the colon of the class bound
            // ClassBound: : [ReferenceTypeSignature] — there is none when an interface bound or
            // the end of the type parameters follows
            if (at('L') || at('T') || at('[')) {
                parameter.classBound = referenceType();
                if (parameter.classBound == null) {
                    return null;
                }
                parameter.changed |= parameter.classBound.changed;
            }
            while (at(':')) {                                        // InterfaceBound: : ReferenceTypeSignature
                position++;
                Node bound = referenceType();
                if (bound == null) {
                    return null;
                }
                parameter.interfaceBounds.add(bound);
                parameter.changed |= bound.changed;
            }
            return close(parameter);
        }

        /** Identifier: at least one code point, none of {@code . ; [ / < > :}. */
        private String identifier() {
            int from = position;
            while (!end() && !isIdentifierEnd(source.charAt(position))) {
                position++;
            }
            return from == position ? null : source.substring(from, position);
        }

        private static boolean isIdentifierEnd(char c) {
            return c == '.' || c == ';' || c == '[' || c == '/' || c == '<' || c == '>' || c == ':';
        }

        /** What the operator makes of a name: the same name, or one a signature can spell. */
        private String renamed(String name) {
            String newName = rename.apply(name);
            if (newName == null) {
                throw new NullPointerException("the operator returned null for the class " + name);
            }
            if (!newName.equals(name) && !isClassName(newName)) {
                throw new IllegalArgumentException("the operator returned \"" + newName + "\" for the class \"" + name
                        + "\": not a binary name a signature can spell (the JVM specification, sections 4.2.1 and 4.7.9.1)");
            }
            return newName;
        }

        /**
         * A binary name a class type of a signature can be written with: identifiers separated
         * by {@code /}, each of at least one code point and without {@code . ; [ < > :}.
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
                        if (isIdentifierEnd(c)) {
                            return false;
                        }
                        continue;
                    }
                }
                if (i == identifierStart) {
                    return false;                                    // an empty identifier
                }
                identifierStart = i + 1;
            }
            return true;
        }

        private boolean at(char c) {
            return !end() && source.charAt(position) == c;
        }

        private boolean end() {
            return position == source.length();
        }

        private <N extends Node> N close(N node) {
            node.end = position;
            return node;
        }
    }

    // ---- the nodes of the grammar ----

    /** A part of a signature: the span it occupies in the text, and whether anything in it changed. */
    private abstract static class Node {
        final int start;
        int end;
        boolean changed;

        Node(int start) {
            this.start = start;
        }

        /** The node as text: its span of the source when nothing in it changed, its parts otherwise. */
        String text(Reading reading) {
            return changed ? rebuild(reading) : reading.source.substring(start, end);
        }

        abstract String rebuild(Reading reading);
    }

    /** A base type, or the void descriptor as the result of a method: never changed. */
    private static final class BaseType extends Node {
        BaseType(int start) {
            super(start);
        }

        @Override
        String rebuild(Reading reading) {
            return reading.source.substring(start, end);
        }
    }

    /** {@code T Identifier ;}: never changed. */
    private static final class TypeVariable extends Node {
        TypeVariable(int start) {
            super(start);
        }

        @Override
        String rebuild(Reading reading) {
            return reading.source.substring(start, end);
        }
    }

    /** ArrayTypeSignature: {@code [ JavaTypeSignature} */
    private static final class ArrayType extends Node {
        private Node component;

        ArrayType(int start) {
            super(start);
        }

        @Override
        String rebuild(Reading reading) {
            return "[" + component.text(reading);
        }
    }

    /** TypeArguments: {@code < TypeArgument {TypeArgument} >} */
    private static final class TypeArguments extends Node {
        private final List<TypeArgument> arguments = new ArrayList<TypeArgument>();

        TypeArguments(int start) {
            super(start);
        }

        @Override
        String rebuild(Reading reading) {
            StringBuilder text = new StringBuilder("<");
            for (TypeArgument argument : arguments) {
                text.append(argument.text(reading));
            }
            return text.append('>').toString();
        }
    }

    /** TypeArgument: a wildcard indicator and a reference type, or {@code *} without a type. */
    private static final class TypeArgument extends Node {
        private char wildcard;                 // 0 without an indicator
        private Node type;                     // null for *

        TypeArgument(int start) {
            super(start);
        }

        @Override
        String rebuild(Reading reading) {
            if (type == null) {
                return "*";
            }
            return (wildcard == 0 ? "" : String.valueOf(wildcard)) + type.text(reading);
        }
    }

    /** SimpleClassTypeSignature: an identifier with type arguments or without. */
    private static final class SimpleType {
        private final String identifier;
        private final TypeArguments arguments;      // null without type arguments

        SimpleType(String identifier, TypeArguments arguments) {
            this.identifier = identifier;
            this.arguments = arguments;
        }
    }

    /**
     * ClassTypeSignature. It is printed as it was written unless the class itself was renamed
     * — then in the binary form of its new name, with the type arguments of its last simple
     * class type only.
     */
    private static final class ClassType extends Node {
        private String packagePart;            // {@code pkg/}, or empty
        private final List<SimpleType> simples = new ArrayList<SimpleType>();
        private String newName;                // the full binary name after the operator
        private boolean renamed;               // the class or an outer class of the suffix form

        ClassType(int start) {
            super(start);
        }

        @Override
        String rebuild(Reading reading) {
            StringBuilder text = new StringBuilder("L");
            if (renamed) {
                text.append(newName);
                TypeArguments own = simples.get(simples.size() - 1).arguments;
                if (own != null) {
                    text.append(own.text(reading));
                }
                return text.append(';').toString();
            }
            // only a class inside the type arguments changed: the form of the class type stays
            text.append(packagePart);
            String dot = "";
            for (SimpleType simple : simples) {
                text.append(dot).append(simple.identifier);
                if (simple.arguments != null) {
                    text.append(simple.arguments.text(reading));
                }
                dot = ".";
            }
            return text.append(';').toString();
        }
    }

    /** TypeParameter: {@code Identifier ClassBound {InterfaceBound}} */
    private static final class TypeParameter extends Node {
        private String identifier;
        private Node classBound;                   // null without one
        private final List<Node> interfaceBounds = new ArrayList<Node>();

        TypeParameter(int start) {
            super(start);
        }

        @Override
        String rebuild(Reading reading) {
            // the colon of the class bound is written whether the bound is there or not
            StringBuilder text = new StringBuilder(identifier).append(':');
            if (classBound != null) {
                text.append(classBound.text(reading));
            }
            for (Node bound : interfaceBounds) {
                text.append(':').append(bound.text(reading));
            }
            return text.toString();
        }
    }

    /** TypeParameters: {@code < TypeParameter {TypeParameter} >} */
    private static final class TypeParameters extends Node {
        private final List<TypeParameter> parameters = new ArrayList<TypeParameter>();

        TypeParameters(int start) {
            super(start);
        }

        @Override
        String rebuild(Reading reading) {
            StringBuilder text = new StringBuilder("<");
            for (TypeParameter parameter : parameters) {
                text.append(parameter.text(reading));
            }
            return text.append('>').toString();
        }
    }

    /** MethodSignature: the type parameters, the parameters, the result and the throws clause. */
    private static final class MethodSignature extends Node {
        private final TypeParameters typeParameters;      // null without them
        private final List<Node> parameters = new ArrayList<Node>();
        private Node result;
        private final List<Node> thrown = new ArrayList<Node>();

        MethodSignature(int start, TypeParameters typeParameters) {
            super(start);
            this.typeParameters = typeParameters;
        }

        @Override
        String rebuild(Reading reading) {
            StringBuilder text = new StringBuilder();
            if (typeParameters != null) {
                text.append(typeParameters.text(reading));
            }
            text.append('(');
            for (Node parameter : parameters) {
                text.append(parameter.text(reading));
            }
            text.append(')').append(result.text(reading));
            for (Node type : thrown) {
                text.append('^').append(type.text(reading));
            }
            return text.toString();
        }
    }

    /** ClassSignature: the type parameters, the superclass and the superinterfaces. */
    private static final class ClassSignature extends Node {
        private final TypeParameters typeParameters;      // null without them
        private final List<ClassType> types = new ArrayList<ClassType>();   // the superclass first

        ClassSignature(int start, TypeParameters typeParameters) {
            super(start);
            this.typeParameters = typeParameters;
        }

        @Override
        String rebuild(Reading reading) {
            StringBuilder text = new StringBuilder();
            if (typeParameters != null) {
                text.append(typeParameters.text(reading));
            }
            for (ClassType type : types) {
                text.append(type.text(reading));
            }
            return text.toString();
        }
    }
}
