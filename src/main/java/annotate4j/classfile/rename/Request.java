package annotate4j.classfile.rename;

/**
 * One request of a set made to a {@link Renamer}: a class that is to be renamed, or a
 * package whose classes are. Every name is spelled as the original space spells it —
 * the requests are resolved against the state of the space when they are made.
 *
 * @author Eugene Savin
 */
sealed interface Request permits ClassRequest, PackageRequest, MethodRequest, FieldRequest, RecordComponentRequest {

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

/**
 * A request to rename a method: the whole family the override and the selection of the
 * specification tie it to, when the method is a non-private instance method — or the one
 * declaration, when it is static or private and the request addresses a file of a
 * multi-release class.
 *
 * @param owner      the binary name of the class or the interface
 * @param name       the name of the method
 * @param descriptor the descriptor of the method
 * @param newName    the new name
 * @param version    the multi-release version of the file the request addresses: {@link MemberKey#LOGICAL}
 *                   for every file of the class, 0 for the base file, {@code N} for the file of the version {@code N}
 * @author Eugene Savin
 */
record MethodRequest(String owner, String name, String descriptor, String newName, int version) implements Request {

    @Override
    public String described() {
        return "renameMethod(" + owner + ", " + name + ", " + descriptor + " → " + newName + ")";
    }

    @Override
    public String target() {
        return owner;
    }
}

/**
 * A request to rename a field: one version-aware declaration, and every reference that
 * resolves to it.
 *
 * @param owner      the binary name of the class
 * @param name       the name of the field
 * @param descriptor the descriptor of the field
 * @param newName    the new name
 * @param version    the multi-release version of the file the request addresses: {@link MemberKey#LOGICAL}
 *                   for every file of the class, 0 for the base file, {@code N} for the file of the version {@code N}
 * @author Eugene Savin
 */
record FieldRequest(String owner, String name, String descriptor, String newName, int version) implements Request {

    @Override
    public String described() {
        return "renameField(" + owner + ", " + name + ", " + descriptor + " → " + newName + ")";
    }

    @Override
    public String target() {
        return owner;
    }
}

/**
 * A request to rename a component of a record: the backing field, the accessor, the row
 * of the {@code Record} attribute, the parameter of the canonical constructor, the method
 * handles of the {@code ObjectMethods} bootstrap and the list of the names it reads.
 *
 * @param owner      the binary name of the record
 * @param name       the name of the component
 * @param descriptor the type of the component, as a field descriptor
 * @param newName    the new name
 * @author Eugene Savin
 */
record RecordComponentRequest(String owner, String name, String descriptor, String newName) implements Request {

    @Override
    public String described() {
        return "renameRecordComponent(" + owner + ", " + name + ", " + descriptor + " → " + newName + ")";
    }

    @Override
    public String target() {
        return owner;
    }
}
