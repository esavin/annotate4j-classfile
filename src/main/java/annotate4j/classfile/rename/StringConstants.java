package annotate4j.classfile.rename;

import annotate4j.classfile.link.AccessFlags;
import annotate4j.classfile.link.FileSites;
import annotate4j.classfile.link.Linker;
import annotate4j.classfile.link.ReferenceSite;
import annotate4j.classfile.link.SiteKind;
import annotate4j.classfile.link.Supertypes;
import annotate4j.classfile.space.ClassFileEntry;
import annotate4j.classfile.structure.Method;
import annotate4j.classfile.structure.attribute.BootstrapMethod;
import annotate4j.classfile.structure.attribute.BootstrapMethodsAttribute;
import annotate4j.classfile.structure.attribute.CodeAttribute;
import annotate4j.classfile.structure.constantpool.ClassInfo;
import annotate4j.classfile.structure.constantpool.CommonRefInfo;
import annotate4j.classfile.structure.constantpool.ConstantPoolItem;
import annotate4j.classfile.structure.constantpool.MethodHandleInfo;
import annotate4j.classfile.structure.constantpool.NameAndTypeInfo;
import annotate4j.classfile.structure.constantpool.StringInfo;
import annotate4j.classfile.validation.ValidationContext;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The string constants of a class file that spell the old name of a renamed class (plan
 * task 5.6; decision D12 of the plan). A string constant is not a reference the class
 * file format knows: it is data, and whether it names a class is a question of the code
 * that reads it. By default such a constant is left as it is and reported with
 * {@code W-STRING-OLD-NAME}; with {@code adaptClassStrings(true)} it is adapted in the
 * form it was written in — the binary form {@code com/x/Foo} or the form
 * {@code Class.getName()} spells, {@code com.x.Foo`} — by pointing the
 * {@code CONSTANT_String_info} entry at the entry of the new text.
 * <p>
 * Three kinds of string are never adapted, because the code that reads them does not
 * read a class name:
 * <ul>
 * <li>the name an enumeration gives one of its constants: javac writes it as a string
 * constant the initializer passes to the constructor of the enumeration, and
 * {@code Enum.name()} gives it back;</li>
 * <li>the list of the names of the components of a record, the first string after the
 * class of the record among the arguments of the bootstrap method
 * {@code java/lang/runtime/ObjectMethods.bootstrap}: the bootstrap method finds the
 * accessors of the components by it. When a literal of the file shares the entry with
 * that list, the bootstrap arguments are pointed at a copy that keeps the old text, and
 * the literal is adapted;</li>
 * <li>a string value of an annotation: it is reported and left.</li>
 * </ul>
 * When the initializer of an enumeration can not be decoded, no constant of that file is
 * adapted: whether a constant names a constant of the enumeration or a class can not be
 * told, and every constant that spells an old name is reported.
 *
 * @author Eugene Savin
 */
final class StringConstants {

    /** The bootstrap method that derives the methods of a record (the class library of the platform). */
    private static final String OBJECT_METHODS = "java/lang/runtime/ObjectMethods";

    private StringConstants() {
    }

    /**
     * Plans the string constants of one class file.
     *
     * @param linker   the linker of the space
     * @param entry    the class file
     * @param sites    what the linker found in the file
     * @param plan     the plan of the file: the sites to write are added to it
     * @param virtual  the pool of the file as the plan leaves it: the texts are interned through it
     * @param names    the final names of the classes
     * @param options  whether string constants are adapted
     * @param problems where the constants that are left are reported
     * @param changes  where the adaptations are listed
     */
    static void plan(Linker linker, ClassFileEntry entry, FileSites sites, FilePlan plan, VirtualPool virtual,
                     ClassRenames names, RenameOptions options, List<RenameProblem> problems, List<RenameChange> changes) {
        boolean adapt = options.adaptClassStrings();
        Supertypes declared = linker.supertypes(entry);
        boolean enumeration = declared.has(AccessFlags.ENUM) || "java/lang/Enum".equals(declared.superclass());
        boolean unreadableInitializer = enumeration && hasUnreadableInitializer(entry);
        Set<Integer> componentNames = componentNames(entry.classFile());
        List<ConstantPoolItem> pool = entry.classFile().getConstantPoolList();
        Set<Integer> reported = new HashSet<Integer>();
        List<ReferenceSite> all = sites.sites();
        for (int position = 0; position < all.size(); position++) {
            ReferenceSite site = all.get(position);
            if (site.kind() == SiteKind.ANNOTATION_STRING) {
                String old = oldClassNamed(EditPlan.text(pool, site.index()), names);
                if (old != null) {
                    problems.add(new RenameProblem(RenameProblem.STRING_OLD_NAME, RenameProblem.Severity.WARNING, "the string"
                            + " value «" + EditPlan.text(pool, site.index()) + "» of the element of the annotation names the class "
                            + old + ", which is renamed to " + names.of(old) + ": a string of an annotation is never adapted, and"
                            + " whether it names a class is for the one who reads it to tell", site.location()));
                }
                continue;
            }
            if (site.kind() != SiteKind.STRING || !(site.owner() instanceof StringInfo string)) {
                continue;
            }
            String text = EditPlan.text(pool, site.index());
            String old = oldClassNamed(text, names);
            if (old == null) {
                continue;
            }
            int stringIndex = pool.indexOf(string) + 1;
            List<ReferenceSite> uses = sites.stringUses(stringIndex);
            if (reported.add(stringIndex)) {
                if (enumeration && (uses.stream().anyMatch(use -> use.isInstruction() && inInitializer(entry, use))
                        || unreadableInitializer && !uses.isEmpty())) {
                    // the name a constant of the enumeration is given, or a constant of a file whose initializer can not
                    // be read: not a class, or not known to be one
                    if (unreadableInitializer) {
                        problems.add(new RenameProblem(RenameProblem.STRING_OLD_NAME, RenameProblem.Severity.WARNING, "the string"
                                + " constant «" + text + "» of the enumeration " + entry.binaryName() + " names the class " + old
                                + ", which is renamed to " + names.of(old) + ", and the initializer of the enumeration can not be"
                                + " read: whether the constant names a constant of the enumeration or a class can not be told,"
                                + " and it is left as it is", firstUse(entry, uses, stringIndex)));
                    }
                    continue;
                }
                if (componentNames.contains(stringIndex)) {
                    if (adapt && uses.stream().anyMatch(ReferenceSite::isInstruction)) {
                        // the literal of the file is adapted; the bootstrap method goes on reading the old text from a copy
                        String adapted = adapted(text, names.of(old));
                        for (ReferenceSite use : uses) {
                            if (!use.isInstruction() && use.owner() instanceof BootstrapMethod) {
                                virtual.need(text);
                                plan.stringCopy(all.indexOf(use), stringIndex, text);
                            }
                        }
                        virtual.need(adapted);
                        plan.string(position, adapted);
                        changes.add(new RenameChange(RenameChange.STRING, text, adapted));
                    }
                    continue;
                }
                if (!adapt) {
                    problems.add(new RenameProblem(RenameProblem.STRING_OLD_NAME, RenameProblem.Severity.WARNING, "the string"
                            + " constant «" + text + "» names the class " + old + ", which is renamed to " + names.of(old)
                            + ": the constant is left as it is, and a lookup of the class by that name — Class.forName for"
                            + " one — does not find it after the renaming; RenameOptions.adaptClassStrings(true) adapts such a"
                            + " constant", firstUse(entry, uses, stringIndex)));
                    continue;
                }
                String adapted = adapted(text, names.of(old));
                virtual.need(adapted);
                plan.string(position, adapted);
                changes.add(new RenameChange(RenameChange.STRING, text, adapted));
            }
        }
    }

    /** The class a text names by its old name — in the binary form or in the form Class.getName() spells —, or {@code null}. */
    static String oldClassNamed(String text, ClassRenames names) {
        if (names.renames(text)) {
            return text;
        }
        String undotted = text.replace('.', '/');
        return undotted.equals(text) || !names.renames(undotted) ? null : undotted;
    }

    /** The new text in the form of the old one: binary stays binary, the dotted form stays dotted. */
    static String adapted(String text, String newName) {
        return text.indexOf('/') >= 0 ? newName : newName.replace('/', '.');
    }

    /** Whether an enumeration has an initializer whose {@code code[]} the model could not decode. */
    private static boolean hasUnreadableInitializer(ClassFileEntry entry) {
        ValidationContext context = ValidationContext.of(entry.classFile());
        for (Method method : entry.classFile().getMethodList()) {
            if (method != null && "<clinit>".equals(context.methodName(method))) {
                for (Object attribute : method.getAttributeList()) {
                    if (attribute instanceof CodeAttribute code) {
                        return code.getOperationListError() != null;
                    }
                }
            }
        }
        return false;
    }

    /** Whether an instruction stands in the initializer of the class. */
    private static boolean inInitializer(ClassFileEntry entry, ReferenceSite site) {
        Method method = site.enclosing(Method.class);
        return method != null && "<clinit>".equals(ValidationContext.of(entry.classFile()).methodName(method));
    }

    private static String firstUse(ClassFileEntry entry, List<ReferenceSite> uses, int stringIndex) {
        for (ReferenceSite use : uses) {
            if (use.isInstruction()) {
                return use.location();
            }
        }
        for (ReferenceSite use : uses) {
            return use.location();
        }
        return ReferenceSite.where(entry) + " / constant_pool #" + stringIndex;
    }

    /**
     * The string entries that hold the list of the names of the components of a record:
     * the first string after the class of the record among the arguments of a bootstrap
     * method whose handle is {@code ObjectMethods.bootstrap} — javac writes the bootstrap
     * with six arguments, the lookup, the name and the type of the call site among them,
     * or with three, and the list stands in the same place in both.
     */
    static Set<Integer> componentNames(annotate4j.classfile.structure.ClassFile file) {
        Set<Integer> names = new HashSet<Integer>();
        List<ConstantPoolItem> pool = file.getConstantPoolList();
        for (Object attribute : file.getAttributeList()) {
            if (attribute instanceof BootstrapMethodsAttribute bootstraps && bootstraps.getBootstrapMethods() != null) {
                for (BootstrapMethod bootstrap : bootstraps.getBootstrapMethods()) {
                    int reference = bootstrap.getBootstrapMethodRef() & 0xFFFF;
                    if (reference >= 1 && reference <= pool.size() && pool.get(reference - 1) instanceof MethodHandleInfo handle
                            && isObjectMethods(pool, handle)) {
                        addNames(pool, bootstrap, names);
                    }
                }
            }
        }
        return names;
    }

    private static boolean isObjectMethods(List<ConstantPoolItem> pool, MethodHandleInfo handle) {
        int index = handle.getReferenceIndex() & 0xFFFF;
        if (index < 1 || index > pool.size() || !(pool.get(index - 1) instanceof CommonRefInfo reference)) {
            return false;
        }
        int classIndex = reference.getClassIndex() & 0xFFFF;
        if (classIndex < 1 || classIndex > pool.size() || !(pool.get(classIndex - 1) instanceof ClassInfo named)) {
            return false;
        }
        if (!OBJECT_METHODS.equals(EditPlan.text(pool, named.getNameIndex() & 0xFFFF))) {
            return false;
        }
        int pairIndex = reference.getNameAndTypeIndex() & 0xFFFF;
        return pairIndex >= 1 && pairIndex <= pool.size() && pool.get(pairIndex - 1) instanceof NameAndTypeInfo pair
                && "bootstrap".equals(EditPlan.text(pool, pair.getNameIndex() & 0xFFFF));
    }

    /** The first string after the first class among the arguments of a bootstrap method. */
    private static void addNames(List<ConstantPoolItem> pool, BootstrapMethod bootstrap, Set<Integer> names) {
        if (bootstrap.getBootstrapArguments() == null) {
            return;
        }
        boolean afterClass = false;
        for (Short argument : bootstrap.getBootstrapArguments()) {
            int index = argument & 0xFFFF;
            if (index < 1 || index > pool.size()) {
                continue;
            }
            if (pool.get(index - 1) instanceof ClassInfo) {
                afterClass = true;
            } else if (afterClass && pool.get(index - 1) instanceof StringInfo) {
                names.add(index);
                return;
            }
        }
    }

}
