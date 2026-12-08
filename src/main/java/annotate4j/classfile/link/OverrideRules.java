package annotate4j.classfile.link;

/**
 * The rule of section 5.4.5 of the JVM specification: whether an instance method can
 * override another. One rule for the resolver and for the renaming mechanism — the two
 * ask it of different {@link OverrideContext}s, so that what the resolver selects and
 * what the renaming preserves are the same relation.
 * <p>
 * An instance method mC can override another instance method mA iff mC has the same name
 * and descriptor as mA, mC is not {@code ACC_PRIVATE}, and one of the following is true:
 * mA is {@code ACC_PUBLIC}; mA is {@code ACC_PROTECTED}; mA has default access and its
 * declaration stands in the same run-time package as the declaration of mC, or — the
 * transitive case — a method mB declared in a class B strictly between the two classes,
 * in the package of mA, with {@code ACC_PUBLIC} or {@code ACC_PROTECTED}, overrides mA.
 *
 * @author Eugene Savin
 */
public final class OverrideRules {

    /** A guard against a cyclic hierarchy, which no virtual machine would load. */
    private static final int MAX_CHAIN = 1024;

    private OverrideRules() {
    }

    /**
     * Whether the method of the overriding class can override the method of the
     * overridden class.
     *
     * @param overridingClass  the class that declares the overriding method
     * @param overridingFlags  the flags of the overriding method
     * @param overriddenClass  the class that declares the overridden method
     * @param overriddenFlags  the flags of the overridden method
     * @param name             the name of the two methods
     * @param descriptor       the descriptor of the two methods
     * @param context          where the rule reads the classes
     * @return {@code true} when the one can override the other
     */
    public static boolean canOverride(String overridingClass, int overridingFlags, String overriddenClass, int overriddenFlags,
                                      String name, String descriptor, OverrideContext context) {
        if (AccessFlags.has(overridingFlags, AccessFlags.PRIVATE) || AccessFlags.has(overridingFlags, AccessFlags.STATIC)
                || AccessFlags.has(overriddenFlags, AccessFlags.STATIC) || AccessFlags.has(overriddenFlags, AccessFlags.PRIVATE)) {
            return false;
        }
        int level = AccessFlags.level(overriddenFlags);
        if (level == AccessFlags.PUBLIC || level == AccessFlags.PROTECTED) {
            return true;
        }
        if (level == AccessFlags.PRIVATE) {
            return false;
        }
        String overriddenPackage = context.runtimePackage(overriddenClass);
        if (context.runtimePackage(overridingClass).equals(overriddenPackage)) {
            return true;
        }
        // the transitive case: a public or protected method mB of a class B strictly between the declaring classes,
        // in the package of the overridden method — mB overrides it there, and the overriding method overrides mB
        String between = overridingClass;
        for (int depth = 0; depth < MAX_CHAIN; depth++) {
            between = context.superclass(between);
            if (between == null || between.equals(overriddenClass)) {
                break;          // beyond what the context knows, or the overridden class itself
            }
            int flags = context.declared(between, name, descriptor);
            if (flags >= 0 && !AccessFlags.has(flags, AccessFlags.PRIVATE) && !AccessFlags.has(flags, AccessFlags.STATIC)
                    && AccessFlags.level(flags) != 0 && AccessFlags.level(flags) != AccessFlags.PRIVATE
                    && context.runtimePackage(between).equals(overriddenPackage)) {
                return true;
            }
        }
        return false;
    }

    /**
     * The run-time package of a class: its package, the classes of one loader being assumed.
     *
     * @param binaryName the binary name of a class
     * @return the package, the empty string for the default package
     */
    public static String runtimePackage(String binaryName) {
        int slash = binaryName.lastIndexOf('/');
        return slash < 0 ? "" : binaryName.substring(0, slash);
    }
}
