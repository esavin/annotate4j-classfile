package annotate4j.classfile.rename;

/**
 * The simple name a row of the {@code InnerClasses} attribute gives a renamed class
 * (plan task 5.2): the last segment of the new binary name after {@code /}, then the
 * suffix after its last {@code $}. When the own part of the name did not change — only
 * the package or the outer class did —, the row keeps what it said. The leading number
 * of a local class is dropped the way the original row dropped it: javac writes
 * {@code Outer$1Local} as the binary name of a local class and {@code Local} in its row.
 * An anonymous class has no inner name and keeps the index 0; the caller decides that.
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
        String oldLast = lastSegment(oldBinaryName);
        String newLast = lastSegment(newBinaryName);
        if (newLast.equals(oldLast)) {
            return oldInnerName;            // only what stands before the class's own name changed
        }
        String suffix = suffixOf(newLast);
        if (numbered(suffixOf(oldLast), oldInnerName)) {
            int digits = 0;
            while (digits < suffix.length() && suffix.charAt(digits) >= '0' && suffix.charAt(digits) <= '9') {
                digits++;
            }
            if (digits > 0 && digits < suffix.length()) {
                suffix = suffix.substring(digits);
            }
        }
        return suffix;
    }

    /** The last identifier of a binary name: what stands after the last slash. */
    private static String lastSegment(String binaryName) {
        return binaryName.substring(binaryName.lastIndexOf('/') + 1);
    }

    /** What stands after the last dollar of a name, or the whole name. */
    private static String suffixOf(String name) {
        int dollar = name.lastIndexOf('$');
        return dollar < 0 ? name : name.substring(dollar + 1);
    }

    /** Whether the own part of the old binary name is digits before the inner name the row gave — a local class. */
    private static boolean numbered(String oldLast, String oldInnerName) {
        int digits = oldLast.length() - oldInnerName.length();
        if (digits <= 0 || !oldLast.endsWith(oldInnerName)) {
            return false;
        }
        for (int i = 0; i < digits; i++) {
            char c = oldLast.charAt(i);
            if (c < '0' || c > '9') {
                return false;
            }
        }
        return true;
    }
}
