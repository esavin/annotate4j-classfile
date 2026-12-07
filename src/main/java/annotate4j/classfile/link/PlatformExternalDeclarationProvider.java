package annotate4j.classfile.link;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.lang.invoke.VarHandle;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * The provider of the external declarations by default (decision D20 of the plan): the
 * classes and interfaces of the platform of the running virtual machine, read with
 * reflection through {@code ClassLoader.getPlatformClassLoader()} — without initializing
 * a class — never through the system class path. An array type is known whatever its
 * component type is. A class the loader does not load, or one whose declared members can
 * not be read — a method whose signature names a type that is not there makes
 * {@code getDeclaredMethods} fail with a {@code NoClassDefFoundError} — is unknown, and
 * the provider throws nothing. Every answer is kept: a class is read once.
 * <p>
 * The constructors are members too, under the name {@code <init>}: a reference to a
 * constructor resolves like any other method, and {@code getDeclaredMethods} alone does
 * not give them.
 *
 * @author Eugene Savin
 */
public final class PlatformExternalDeclarationProvider implements ExternalDeclarationProvider {

    /** The interfaces every array type implements (the JVM specification, section 2.4.7: the direct superclass of an array type is Object, and it implements Cloneable and Serializable). */
    private static final List<String> ARRAY_INTERFACES = List.of("java/lang/Cloneable", "java/io/Serializable");
    /** The flags of an array type: public, final and abstract. */
    private static final int ARRAY_FLAGS = AccessFlags.PUBLIC | AccessFlags.FINAL | AccessFlags.ABSTRACT;

    private final ClassLoader loader;
    private final ConcurrentMap<String, Optional<ExternalClass>> cache = new ConcurrentHashMap<String, Optional<ExternalClass>>();

    /**
     * The provider of the platform classes of the running virtual machine.
     */
    public PlatformExternalDeclarationProvider() {
        this(ClassLoader.getPlatformClassLoader());
    }

    /**
     * The provider of the classes a class loader loads; for the tests, which need a loader
     * of their own to show what the provider does with a class it can not read.
     *
     * @param loader the class loader the classes are read through
     */
    public PlatformExternalDeclarationProvider(ClassLoader loader) {
        this.loader = Objects.requireNonNull(loader, "loader");
    }

    @Override
    public Optional<ExternalClass> externalClass(String binaryName) {
        return cache.computeIfAbsent(binaryName, this::read);
    }

    /**
     * Reads a class or interface once. A class the loader does not load, one whose format
     * is wrong, or one whose declared members can not be read is unknown; the failures of
     * reflection are {@code LinkageError}s — {@code NoClassDefFoundError} — and runtime
     * exceptions, and none of them escapes.
     */
    private Optional<ExternalClass> read(String binaryName) {
        if (binaryName.startsWith("[")) {
            return Optional.of(ExternalClass.builder(binaryName).flags(ARRAY_FLAGS).array()
                    .superclass("java/lang/Object").interfaces(ARRAY_INTERFACES.toArray(new String[0])).build());
        }
        Class<?> type;
        try {
            type = Class.forName(binaryName.replace('/', '.'), false, loader);
        } catch (ClassNotFoundException | LinkageError e) {
            return Optional.empty();
        }
        try {
            return Optional.of(read(type));
        } catch (LinkageError | RuntimeException e) {
            return Optional.empty();
        }
    }

    /** The class or interface as the model of an external class: its flags, its supertypes and every member it declares. */
    private static ExternalClass read(Class<?> type) {
        ExternalClass.Builder builder = ExternalClass.builder(binary(type)).flags(type.getModifiers());
        if (type.isInterface()) {
            builder.interfaceType();
        }
        Class<?> superclass = type.getSuperclass();
        if (superclass != null) {
            builder.superclass(binary(superclass));
        }
        for (Class<?> implemented : type.getInterfaces()) {
            builder.interfaces(binary(implemented));
        }
        for (Field field : type.getDeclaredFields()) {
            builder.field(field.getName(), descriptor(field.getType()), field.getModifiers());
        }
        boolean polymorphicOwner = type == MethodHandle.class || type == VarHandle.class;
        for (Method method : type.getDeclaredMethods()) {
            boolean polymorphic = polymorphicOwner && method.getParameterCount() == 1
                    && method.getParameterTypes()[0] == Object[].class && Modifier.isNative(method.getModifiers())
                    && method.isVarArgs();
            String descriptor = MethodType.methodType(method.getReturnType(), method.getParameterTypes()).toMethodDescriptorString();
            if (polymorphic) {
                builder.polymorphic(method.getName(), descriptor, method.getModifiers());
            } else {
                builder.method(method.getName(), descriptor, method.getModifiers());
            }
        }
        for (Constructor<?> constructor : type.getDeclaredConstructors()) {
            builder.method("<init>", MethodType.methodType(void.class, constructor.getParameterTypes()).toMethodDescriptorString(),
                    constructor.getModifiers());
        }
        return builder.build();
    }

    /** The binary name of a class the reflection API names with dots. */
    private static String binary(Class<?> type) {
        return type.getName().replace('.', '/');
    }

    /** The field descriptor of a type (the JVM specification, section 4.3.2). */
    private static String descriptor(Class<?> type) {
        if (type.isArray()) {
            return "[" + descriptor(type.getComponentType());
        }
        if (type == boolean.class) {
            return "Z";
        }
        if (type == byte.class) {
            return "B";
        }
        if (type == char.class) {
            return "C";
        }
        if (type == short.class) {
            return "S";
        }
        if (type == int.class) {
            return "I";
        }
        if (type == long.class) {
            return "J";
        }
        if (type == float.class) {
            return "F";
        }
        if (type == double.class) {
            return "D";
        }
        return "L" + binary(type) + ";";
    }
}
