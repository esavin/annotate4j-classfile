package annotate4j.classfile.rename;

/**
 * The simple name a row of the {@code InnerClasses} attribute gives a renamed class
 * (plan task 5.2): the last segment of the new binary name after {@code /}, then the
 * suffix after its last {@code $}; the leading number of a local class is dropped the
 * way the original row dropped it.
 *
 * @author Eugene Savin
 */
final class InnerNames {

    private InnerNames() {
    }

    /**
     * The inner name of a renamed class.
     *
     * @param oldBinaryName the binary name of the class before the renaming
     * @param oldInnerName  the inner name the row gave the class before the renaming
     * @param newBinaryName the binary name of the class after the renaming
     * @return the inner name after the renaming
     */
    static String simpleName(String oldBinaryName, String oldInnerName, String newBinaryName) {
        throw new UnsupportedOperationException("InnerNames comes with plan task 5.2");
    }
}
