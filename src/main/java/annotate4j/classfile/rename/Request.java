package annotate4j.classfile.rename;

/**
 * One request of a set made to a {@link Renamer}: a class that is to be renamed, or a
 * package whose classes are. Every name is spelled as the original space spells it —
 * the requests are resolved against the state of the space when they are made.
 *
 * @author Eugene Savin
 */
sealed interface Request permits ClassRequest, PackageRequest {

    /**
     * The request in the words of the API, for the messages of the report.
     *
     * @return for example {@code renameClass(com/x/Foo → a)}
     */
    String described();

    /**
     * The location a problem of the request names.
     *
     * @return the name the request is about
     */
    String target();
}

/**
 * A request to rename one class of the space.
 *
 * @param oldName the binary name of the class
 * @param newName the new binary name
 * @author Eugene Savin
 */
record ClassRequest(String oldName, String newName) implements Request {

    @Override
    public String described() {
        return "renameClass(" + oldName + " → " + newName + ")";
    }

    @Override
    public String target() {
        return oldName;
    }
}

/**
 * A request to rename a package: every class of the package, and of every package below
 * it, gets the new package in the place of the old one. An empty package is the package
 * of the classes without one.
 *
 * @param oldPackage the package
 * @param newPackage the new package
 * @author Eugene Savin
 */
record PackageRequest(String oldPackage, String newPackage) implements Request {

    @Override
    public String described() {
        return "renamePackage(" + shown(oldPackage) + " → " + shown(newPackage) + ")";
    }

    @Override
    public String target() {
        return oldPackage;
    }

    /**
     * Whether a class is of the package: its binary name is the package followed by a
     * slash and the name of the class, or — for the empty package — has no slash.
     *
     * @param binaryName the binary name of a class
     * @return {@code true} when the class is of the package or of a package below it
     */
    boolean covers(String binaryName) {
        if (oldPackage.isEmpty()) {
            return !binaryName.contains("/");
        }
        return binaryName.startsWith(oldPackage + "/");
    }

    /**
     * The new binary name of a class the request covers.
     *
     * @param binaryName the binary name of a class the request covers
     * @return the name with the new package
     */
    String renamed(String binaryName) {
        String rest = oldPackage.isEmpty() ? binaryName : binaryName.substring(oldPackage.length() + 1);
        return newPackage.isEmpty() ? rest : newPackage + "/" + rest;
    }

    /** The empty package is written as the default package. */
    private static String shown(String aPackage) {
        return aPackage.isEmpty() ? "\"\"" : aPackage;
    }
}
