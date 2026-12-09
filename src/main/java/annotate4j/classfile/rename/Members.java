package annotate4j.classfile.rename;

import annotate4j.classfile.link.AccessFlags;
import annotate4j.classfile.link.Declaration;
import annotate4j.classfile.link.ExternalClass;
import annotate4j.classfile.link.Linker;
import annotate4j.classfile.link.LogicalMember;
import annotate4j.classfile.link.MemberKey;
import annotate4j.classfile.link.ReferenceSite;
import annotate4j.classfile.link.RuntimeView;
import annotate4j.classfile.space.ClassFileEntry;
import annotate4j.classfile.space.ClassNode;
import annotate4j.classfile.structure.Field;
import annotate4j.classfile.structure.Method;
import annotate4j.classfile.structure.attribute.Attribute;
import annotate4j.classfile.structure.attribute.RecordAttribute;
import annotate4j.classfile.structure.attribute.RecordComponentInfo;
import annotate4j.classfile.validation.ValidationContext;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The resolution of the member requests of a set into the final names of the members
 * (plan task 6.1; the rules of sections 4.4.2 and 4.4.3 of the plan). Every name is read
 * against the space as it is when the requests are resolved:
 * <ul>
 * <li>a member the space does not hold — or that the views of its class declare
 *     differently — is {@code E-UNKNOWN-TARGET}, or the {@code E-MR-DIVERGES} of the
 *     member, and nothing of the set is applied;</li>
 * <li>a constructor, a class initializer, the {@code values()} and the
 *     {@code valueOf(String)} of an enumeration, a field with {@code ACC_ENUM} and the
 *     backing field or the accessor of a record component are {@code E-RESERVED-NAME}:
 *     something finds them by their name, or another request of the API renames
 *     them;</li>
 * <li>a new name that is not a simple name is {@code E-NAME-INVALID};</li>
 * <li>a new name with the descriptor of a member the class declares — or, for a method,
 *     that an ancestor or a descendant of its class declares — is {@code E-NAME-TAKEN}
 *     and {@code E-NAME-TAKEN-IN-HIERARCHY}: the renaming would make two members of one
 *     signature, or an override there was not;</li>
 * <li>a family that overrides or selects a method of a class outside the space is
 *     {@code E-EXTERNAL-OVERRIDE} when the provider knows the class and
 *     {@code W-EXTERNAL-UNKNOWN} when it does not — with {@code strictExternal(true)}
 *     the warning is an error;</li>
 * <li>two requests that give one member two names are {@code E-REQUEST-CONFLICT}.</li>
 * </ul>
 * The names come out in the order of the members, by their keys, whatever the order of
 * the requests.
 *
 * @author Eugene Savin
 */
final class Members {

    private Members() {
    }

    /**
     * Resolves the member requests into the final names.
     *
     * @param linker   the linker of the space at the stamp the requests were made against
     * @param options  the options of the set
     * @param requests the requests, in the order they were made
     * @param problems where the problems of the requests are collected
     * @return the final names of the members
     */
    static MemberRenames resolve(Linker linker, RenameOptions options, List<Request> requests,
                                 List<RenameProblem> problems) {
        List<Planned> planned = new ArrayList<Planned>();
        for (Request request : requests) {
            switch (request) {
                case MethodRequest method -> planMethod(linker, options, method, planned, problems);
                case FieldRequest field -> planField(linker, options, field, planned, problems);
                case RecordComponentRequest component -> planRecordComponent(linker, options, component, planned, problems);
                default -> {
                }
            }
        }
        conflicts(planned, problems);
        underOneName(planned, problems);
        // the names, in the order of the keys of the members
        Map<MemberKey, String> logical = new LinkedHashMap<MemberKey, String>();
        Map<MemberKey, String> physical = new LinkedHashMap<MemberKey, String>();
        for (Planned member : planned) {
            if (member.physical() != null) {
                physical.put(member.physical(), member.newName());
            } else {
                for (MemberKey key : member.family()) {
                    logical.put(key, member.newName());
                }
            }
        }
        return MemberRenames.of(logical, physical, componentRenames(planned), linker);
    }

    /**
     * The components of the records the set renames, by the key of the component: the row
     * of the {@code Record} attribute and the parameter of the canonical constructor are
     * named by the name the component takes.
     */
    private static Map<MemberKey, String> componentRenames(List<Planned> planned) {
        Map<MemberKey, String> components = new LinkedHashMap<MemberKey, String>();
        for (Planned member : planned) {
            // the backing field carries the name and the type of the component: its key is the key of the component
            if (member.kind().equals(RenameChange.RECORD_COMPONENT) && member.key.isField()) {
                components.put(member.key.logical(), member.newName());
            }
        }
        return components;
    }

    /** One member the set renames, with the family it brings and the name it takes. */
    private static final class Planned {

        /** The logical key of the member the request named, or the physical key of the declaration it named. */
        final MemberKey key;
        /** The physical key of the declaration, when the request addresses one file of a multi-release class. */
        final MemberKey physical;
        /** The family the member brings, by logical keys: the member itself, or every member the closure ties to it. */
        final Set<MemberKey> family;
        final String newName;
        final Request request;
        /** The declaration of the member in the space that the address of a problem names. */
        final Declaration declaration;

        Planned(MemberKey key, MemberKey physical, Set<MemberKey> family, String newName, Request request,
                Declaration declaration) {
            this(key, physical, family, newName, request, declaration,
                    request instanceof MethodRequest ? RenameChange.METHOD : RenameChange.FIELD);
        }

        Planned(MemberKey key, MemberKey physical, Set<MemberKey> family, String newName, Request request,
                Declaration declaration, String kind) {
            this.key = key;
            this.physical = physical;
            this.family = family;
            this.newName = newName;
            this.request = request;
            this.declaration = declaration;
            this.kind = kind;
        }

        /** The kind of the change the report lists: a method, a field, or the whole component of a record. */
        final String kind;

        String kind() {
            return kind;
        }

        MemberKey physical() {
            return physical;
        }

        Set<MemberKey> family() {
            return family;
        }

        String newName() {
            return newName;
        }

        Request request() {
            return request;
        }
    }

    // ---- methods ----

    private static void planMethod(Linker linker, RenameOptions options, MethodRequest request, List<Planned> planned,
                                   List<RenameProblem> problems) {
        planMethod(linker, options, request, planned, problems, RenameChange.METHOD);
    }

    private static void planMethod(Linker linker, RenameOptions options, MethodRequest request, List<Planned> planned,
                                   List<RenameProblem> problems, String kind) {
        if (request.name().equals("<init>") || request.name().equals("<clinit>")) {
            // the constructor and the class initializer: reserved whatever the file declares, even when it declares none
            annotate4j.classfile.space.ClassNode node = linker.space().node(request.owner());
            problems.add(new RenameProblem(RenameProblem.RESERVED_NAME, RenameProblem.Severity.ERROR,
                    "the method " + request.name() + " of " + request.owner() + " is the "
                            + (request.name().equals("<init>") ? "constructor" : "class initializer")
                            + ": its name is what the instructions of the file spell, and the mechanism does not give it"
                            + "; asked by " + request.described(),
                    node == null ? request.target() : ReferenceSite.where(node.files().get(0))));
            return;
        }
        LogicalMember member = null;
        if (request.version() != MemberKey.LOGICAL) {
            // the request for one file: the declaration of that file, whether or not the views of the class agree
            Declaration addressed = addressedDeclaration(linker, request.owner(), request.name(), request.descriptor(),
                    request.version(), "the method " + request.name() + ":" + request.descriptor(), request, problems);
            if (addressed == null) {
                return;
            }
            if (!addressed.has(AccessFlags.PRIVATE) && !addressed.has(AccessFlags.STATIC)) {
                problems.add(new RenameProblem(RenameProblem.UNKNOWN_TARGET, RenameProblem.Severity.ERROR,
                        "the method " + addressed.key() + " is not static and not private in the file the request"
                                + " addresses: a method a virtual machine looks up in a hierarchy is renamed by the"
                                + " request for the member, not by the request for one file; asked by "
                                + request.described(), at(addressed)));
                return;
            }
            if (reservedMethod(linker, request, addressed, problems, kind)) {
                return;
            }
            takenInFamily(linker, request.newName(), Set.of(addressed.key().logical()), true, request, problems);
            planned.add(new Planned(addressed.key(), addressed.key(), Set.of(addressed.key().logical()),
                    request.newName(), request, addressed, kind));
            return;
        }
        member = logicalMember(linker, request.owner(), request.name(), request.descriptor(), request, problems);
        if (member == null) {
            return;
        }
        Declaration declaration = member.declarations().get(0);
        if (reservedMethod(linker, request, declaration, problems, kind)) {
            return;
        }
        Set<MemberKey> family;
        Map<MemberKey, String> reasons = new LinkedHashMap<MemberKey, String>();
        if (declaration.has(AccessFlags.PRIVATE) || declaration.has(AccessFlags.STATIC)) {
            family = Set.of(member.key());
        } else {
            family = Families.family(linker, member.key(), Families.links(linker), reasons);
            outsideFamily(linker, request, family, reasons, problems);
        }
        takenInFamily(linker, request.newName(), family, true, request, problems);
        outside(linker, options, request, family, problems);
        sameNameLeft(linker, request, family, problems);
        lookedUpByName(linker, request, family, problems);
        planned.add(new Planned(member.key(), null, family, request.newName(), request, declaration, kind));
    }

    /**
     * A member of the family that is not of the space: the method of a class outside it
     * that the closure brought in — a method a virtual invocation of the space selects for
     * a member of the family, or a candidate of one of its sets. The renaming of the
     * family would break the relation, and the mechanism refuses the request: what
     * a selection brings is the override of the outside ({@code E-EXTERNAL-OVERRIDE}),
     * what a candidate set brings is the set it can not keep whole
     * ({@code E-AMBIGUOUS-RESOLUTION}).
     */
    private static void outsideFamily(Linker linker, Request request, Set<MemberKey> family,
                                      Map<MemberKey, String> reasons, List<RenameProblem> problems) {
        for (MemberKey key : family) {
            String reason = reasons.get(key);
            if (reason == null || reason.equals("request") || reason.equals("override")) {
                continue;           // the members the closure found in the space, and the member the request named
            }
            if (linker.space().node(key.owner()) != null) {
                continue;           // a class of the space: its members are renamed
            }
            if (reason.equals("candidate")) {
                problems.add(new RenameProblem(RenameProblem.AMBIGUOUS_RESOLUTION, RenameProblem.Severity.ERROR,
                        "the family of " + key + " holds the method that " + key.owner() + " declares, which is not of"
                        + " the space: the reference that has it as one of its candidates names the set the virtual"
                        + " machine chooses from arbitrarily, and renaming the family leaves the outside candidate"
                        + " under its name — the set is not kept whole (the JVM specification, sections 5.4.3.3 and"
                        + " 5.4.3.4); asked by " + request.described(), request.target()));
            } else {
                problems.add(new RenameProblem(RenameProblem.EXTERNAL_OVERRIDE, RenameProblem.Severity.ERROR,
                        "the family of " + key + " holds the method that " + key.owner() + " declares, which is not of"
                        + " the space: a virtual invocation of the space selects it for a member of the family, and"
                        + " the renaming of the family would break the selection (the JVM specification, section"
                        + " 5.4.6); asked by " + request.described(), request.target()));
            }
        }
    }

    /** The declaration the request for one file addresses: the file of that version of the class, whether or not the views agree. */
    private static Declaration addressedDeclaration(Linker linker, String owner, String name, String descriptor,
                                                    int version, String what, Request request,
                                                    List<RenameProblem> problems) {
        annotate4j.classfile.space.ClassNode node = linker.space().node(owner);
        if (node == null) {
            problems.add(new RenameProblem(RenameProblem.UNKNOWN_TARGET, RenameProblem.Severity.ERROR,
                    "the space holds no class named " + owner + ", asked by " + request.described(), request.target()));
            return null;
        }
        for (ClassFileEntry file : node.files()) {
            if (file.version() == version) {
                Declaration declared = linker.declaration(file, name, descriptor).orElse(null);
                if (declared == null) {
                    problems.add(new RenameProblem(RenameProblem.UNKNOWN_TARGET, RenameProblem.Severity.ERROR,
                            "the file of the version " + version + " of " + owner + " declares no " + what + ", asked by "
                                    + request.described(), request.target()));
                }
                return declared;
            }
        }
        problems.add(new RenameProblem(RenameProblem.UNKNOWN_TARGET, RenameProblem.Severity.ERROR,
                "no file of the version " + version + " of " + owner + ", asked by " + request.described(),
                request.target()));
        return null;
    }

    /**
     * What the mechanism does not give: a constructor, a class initializer, the
     * {@code values()} and the {@code valueOf(String)} of a class that extends
     * {@code java/lang/Enum}, which the class library finds by their names.
     */
    private static boolean reservedMethod(Linker linker, MethodRequest request, Declaration declaration,
                                          List<RenameProblem> problems, String kind) {
        if (RenameChange.RECORD_COMPONENT.equals(kind)) {
            return false;       // the accessor is renamed as the whole component: the reserved checks are the component's
        }
        if (request.name().equals("<init>") || request.name().equals("<clinit>")) {
            problems.add(new RenameProblem(RenameProblem.RESERVED_NAME, RenameProblem.Severity.ERROR,
                    "the method " + request.name() + " of " + request.owner() + " is the "
                            + (request.name().equals("<init>") ? "constructor" : "class initializer")
                            + ": its name is what the instructions of the file spell, and the mechanism does not give it"
                            + "; asked by " + request.described(), at(declaration)));
            return true;
        }
        if (recordComponent(declaration.entry(), request.name(), request.descriptor(), true) != null) {
            problems.add(new RenameProblem(RenameProblem.RESERVED_NAME, RenameProblem.Severity.ERROR,
                    "the method " + request.name() + " of " + request.owner() + " is the accessor of the component "
                    + request.name() + " of a record: the component is renamed as a whole, by renameRecordComponent"
                    + "; asked by " + request.described(), at(declaration)));
            return true;
        }
        if ((request.name().equals("values") || request.name().equals("valueOf")) && extendsEnum(linker, request.owner())) {
            problems.add(new RenameProblem(RenameProblem.RESERVED_NAME, RenameProblem.Severity.ERROR,
                    "the method " + request.name() + " of " + request.owner() + " is one of the methods the compiler"
                    + " gives every enumeration and the class library finds by its name: Enum.valueOf(Class, String)"
                    + " looks a constant up through valueOf, and values() is what an enumeration is read through"
                    + "; asked by " + request.described(), at(declaration)));
            return true;
        }
        return false;
    }

    /** Whether the class is an enumeration: it extends {@code java/lang/Enum}, in the space or outside it. */
    private static boolean extendsEnum(Linker linker, String binaryName) {
        if (binaryName.equals("java/lang/Enum")) {
            return true;
        }
        for (RuntimeView view : linker.views()) {
            for (String ancestor : Families.ancestors(linker, view, binaryName)) {
                if (ancestor.equals("java/lang/Enum")) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * What finds a method by its name outside the class files (decision D21 of the plan,
     * and the limits of the plan task 6.2): the {@code main} of an application, a native
     * method, whose function the loader binds by the binary name of its class and its
     * name, the methods of serialization that the stream reads and writes by their names,
     * the implementation method of a lambda — a serialized one spells it by its name — and
     * the name of the member spelled in a string constant of the space, which a lookup by
     * reflection may read.
     */
    private static void lookedUpByName(Linker linker, Request request, Set<MemberKey> family,
                                       List<RenameProblem> problems) {
        String newName = request instanceof MethodRequest method ? method.newName()
                : request instanceof FieldRequest field ? field.newName() : null;
        if (newName == null) {
            return;
        }
        Set<String> strings = stringConstants(linker);
        for (MemberKey key : family) {
            LogicalMember member = linker.member(key.owner(), key.name(), key.descriptor());
            if (member.status() != LogicalMember.Status.FOUND || member.declarations().isEmpty()) {
                continue;
            }
            Declaration declaration = member.declarations().get(0);
            String why = whyLookedUpByName(linker, key, declaration, strings);
            if (why != null) {
                problems.add(new RenameProblem(RenameProblem.LOOKED_UP_BY_NAME, RenameProblem.Severity.WARNING,
                        "the " + (key.isField() ? "field " : "method ") + key + " is renamed to " + shown(newName)
                                + ": " + why + "; the mechanism rewrites the class files alone", at(declaration)));
            }
        }
    }

    /**
     * What finds the member by its name outside the class files, or {@code null}: what the
     * launcher, the loader and the stream spell, and — whatever the member is — its name
     * spelled in a string constant of the space, which a lookup by reflection may read:
     * {@code Class.getMethod}, {@code getDeclaredField} and the loaders of the libraries
     * that copy their classes take the name from a string the mechanism can not tell from
     * any other.
     */
    private static String whyLookedUpByName(Linker linker, MemberKey key, Declaration declaration,
                                            Set<String> strings) {
        if (strings.contains(key.name())) {
            return "the name of the member is spelled in a string constant of the space: whether it is looked up"
                    + " by reflection — Class.getMethod or getDeclaredField for one — can not be told";
        }
        if (key.isField()) {
            // the stream of a serialized class stores the names of its fields: a field of a Serializable class
            // is named in every stream written before the renaming
            ClassNode node = linker.space().node(key.owner());
            if (node != null && !node.isModule()
                    && (LookedUpByName.serializable(linker, key.owner()) || isExternalSerializable(linker, key.owner()))) {
                return "the field belongs to a class that implements Serializable or Externalizable, and"
                        + " a serialized stream stores the names of the fields of the class";
            }
            return null;
        }
        if (key.name().equals("main") && key.descriptor().equals("([Ljava/lang/String;)V")) {
            return "an application is started by its main method, which the launcher finds by its name";
        }
        if (declaration.has(annotate4j.classfile.link.AccessFlags.NATIVE)) {
            return "a native method is bound to the function of its binary name, which the loader spells from"
                    + " the name of its class and of the method";
        }
        if (SERIALIZATION_METHODS.contains(key.name())) {
            return "the methods of serialization are called by the stream, which reads their names from the"
                    + " serialized form";
        }
        for (ClassFileEntry file : filesOf(linker, key.owner())) {
            if (Lambdas.isImplementationMethod(file, key.owner(), key.name(), key.descriptor())) {
                return "the method is what the lambda of the file is invoked through, and a serialized lambda"
                        + " spells its implementation method by its name";
            }
        }
        return null;
    }

    /**
     * The texts of the string constants of the space: what a lookup by reflection may
     * spell. Built once for the check of the set.
     */
    private static Set<String> stringConstants(Linker linker) {
        Set<String> strings = new LinkedHashSet<String>();
        for (ClassFileEntry file : linker.files()) {
            List<annotate4j.classfile.structure.constantpool.ConstantPoolItem> pool = file.classFile().getConstantPoolList();
            if (pool == null) {
                continue;
            }
            for (annotate4j.classfile.structure.constantpool.ConstantPoolItem item : pool) {
                if (item instanceof annotate4j.classfile.structure.constantpool.StringInfo string) {
                    String text = text(file, string.getStringIndex());
                    if (text != null) {
                        strings.add(text);
                    }
                }
            }
        }
        return strings;
    }

    /** Whether the class outside the space implements Serializable or Externalizable, by the provider. */
    private static boolean isExternalSerializable(Linker linker, String owner) {
        for (RuntimeView view : linker.views()) {
            for (String ancestor : Families.ancestors(linker, view, owner)) {
                if (view.effective(ancestor) != null) {
                    continue;
                }
                ExternalClass outside = linker.externals().externalClass(ancestor).orElse(null);
                if (outside != null && (ancestor.equals(LookedUpByName.SERIALIZABLE)
                        || ancestor.equals(LookedUpByName.EXTERNALIZABLE)
                        || outside.interfaces().contains(LookedUpByName.SERIALIZABLE)
                        || outside.interfaces().contains(LookedUpByName.EXTERNALIZABLE))) {
                    return true;
                }
            }
        }
        return false;
    }

    /** The methods of serialization the stream finds by their names. */
    private static final java.util.Set<String> SERIALIZATION_METHODS = java.util.Set.of(
            "writeObject", "readObject", "writeReplace", "readResolve", "readObjectNoData");

    /** The files of the class, in the order of the node. */
    private static List<ClassFileEntry> filesOf(Linker linker, String owner) {
        annotate4j.classfile.space.ClassNode node = linker.space().node(owner);
        return node == null ? List.of() : node.files();
    }

    /**
     * The families of the space: for every non-private instance method that a file of the
     * space declares and that no listed family holds already, the closure of the override
     * and of the selection — the family the request renames with one name. The families
     * come in the order of the classes of the space and of the members of a file; the
     * members of a family in the order the closure grew in.
     *
     * @param linker the linker of the space
     * @return the families, an immutable list
     */
    static List<List<MemberKey>> families(Linker linker) {
        Families.Links links = Families.links(linker);
        List<List<MemberKey>> families = new ArrayList<List<MemberKey>>();
        Set<MemberKey> seen = new java.util.HashSet<MemberKey>();
        for (ClassFileEntry file : linker.files()) {
            List<Method> methods = file.classFile().getMethodList();
            if (methods == null) {
                continue;
            }
            for (Method method : methods) {
                if (method == null) {
                    continue;
                }
                int flags = method.getAccessFlags() & 0xFFFF;
                if ((flags & (AccessFlags.PRIVATE | AccessFlags.STATIC)) != 0) {
                    continue;
                }
                String name = Members.text(file, method.getNameIndex());
                String descriptor = Members.text(file, method.getDescriptorIndex());
                if (name == null || descriptor == null || name.equals("<init>") || name.equals("<clinit>")) {
                    continue;
                }
                MemberKey key = MemberKey.of(file.binaryName(), name, descriptor);
                if (seen.contains(key)) {
                    continue;           // a member of a family that is listed already
                }
                Set<MemberKey> family = Families.family(linker, key, links);
                families.add(List.copyOf(family));
                seen.addAll(family);
            }
        }
        return List.copyOf(families);
    }

    // ---- fields ----

    private static void planField(Linker linker, RenameOptions options, FieldRequest request, List<Planned> planned,
                                  List<RenameProblem> problems) {
        planField(linker, options, request, planned, problems, RenameChange.FIELD);
    }

    private static void planField(Linker linker, RenameOptions options, FieldRequest request, List<Planned> planned,
                                  List<RenameProblem> problems, String kind) {
        LogicalMember member = null;
        if (request.version() != MemberKey.LOGICAL) {
            // the request for one file: the declaration of that file, whether or not the views of the class agree
            Declaration addressed = addressedDeclaration(linker, request.owner(), request.name(), request.descriptor(),
                    request.version(), "the field " + request.name() + ":" + request.descriptor(), request, problems);
            if (addressed == null) {
                return;
            }
            reservedField(request, addressed, problems, kind);
            takenInFamily(linker, request.newName(), Set.of(addressed.key().logical()), false, request, problems);
            lookedUpByName(linker, request, Set.of(addressed.key()), problems);
            planned.add(new Planned(addressed.key(), addressed.key(), Set.of(addressed.key().logical()),
                    request.newName(), request, addressed, kind));
            return;
        }
        member = logicalMember(linker, request.owner(), request.name(), request.descriptor(), request, problems);
        if (member == null) {
            return;
        }
        Declaration declaration = member.declarations().get(0);
        reservedField(request, declaration, problems, kind);
        Set<MemberKey> family = Set.of(member.key());
        takenInFamily(linker, request.newName(), family, false, request, problems);
        lookedUpByName(linker, request, family, problems);
        planned.add(new Planned(member.key(), null, family, request.newName(), request, declaration, kind));
    }

    /**
     * What the mechanism does not give: a field with {@code ACC_ENUM} — the constant of an
     * enumeration, whose name is what {@code Enum.name()} says and what the initializer of
     * the enumeration spells — and the backing field or the accessor of a component of
     * a record, which {@code renameRecordComponent} renames.
     */
    private static void reservedField(FieldRequest request, Declaration declaration, List<RenameProblem> problems,
                                      String kind) {
        if (RenameChange.RECORD_COMPONENT.equals(kind)) {
            return;             // the backing field is renamed as the whole component: the reserved checks are the component's
        }
        if (declaration.has(AccessFlags.ENUM)) {
            problems.add(new RenameProblem(RenameProblem.RESERVED_NAME, RenameProblem.Severity.ERROR,
                    "the field " + request.name() + " of " + request.owner() + " is the constant of an enumeration"
                            + " (ACC_ENUM): its name is what Enum.name() returns and what the initializer of the"
                            + " enumeration spells as a string, and the renaming of it is not of the first version"
                            + "; asked by " + request.described(), at(declaration)));
            return;
        }
        if (recordComponent(declaration.entry(), request.name(), request.descriptor(), false) != null) {
            problems.add(new RenameProblem(RenameProblem.RESERVED_NAME, RenameProblem.Severity.ERROR,
                    "the field " + request.name() + " of " + request.owner() + " is the backing field of the component "
                    + request.name() + " of a record: the component is renamed as a whole, by renameRecordComponent"
                    + "; asked by " + request.described(), at(declaration)));
        }
    }

    // ---- record components ----

    /**
     * The component of a record is renamed as a whole (decision D7 of the plan): the
     * backing field, the accessor, the row of the {@code Record} attribute, the parameter
     * of the canonical constructor, the method handles of the {@code ObjectMethods}
     * bootstrap and the list of the names it reads. The accessor of the component that
     * overrides, or that a virtual invocation of the space selects as, a method of the
     * space makes the family of the one and of the other, and the coordinated renaming of
     * a family is not of the first version: {@code E-RECORD-COMPONENT-FAMILY}.
     */
    private static void planRecordComponent(Linker linker, RenameOptions options, RecordComponentRequest request,
                                            List<Planned> planned, List<RenameProblem> problems) {
        String why = BinaryNames.memberProblem(request.newName());
        if (why != null) {
            problems.add(new RenameProblem(RenameProblem.NAME_INVALID, RenameProblem.Severity.ERROR,
                    "the component can not be renamed to " + shown(request.newName()) + ": " + why + "; asked by "
                            + request.described(), request.target()));
            return;
        }
        // the component in every file of the record
        List<RecordComponentInfo> inEveryFile = new ArrayList<RecordComponentInfo>();
        for (ClassFileEntry file : filesOf(linker, request.owner())) {
            RecordComponentInfo component = componentOf(file, request.name(), request.descriptor());
            if (component == null) {
                problems.add(new RenameProblem(RenameProblem.UNKNOWN_TARGET, RenameProblem.Severity.ERROR,
                        (filesOf(linker, request.owner()).size() > 1 && file.version() > 0
                                ? "the file of the version " + file.version() + " of " : "no file of ")
                        + request.owner() + " declares the component " + request.name() + ":" + request.descriptor()
                        + ", asked by " + request.described(), ReferenceSite.where(file)));
                return;
            }
            inEveryFile.add(component);
        }
        ClassFileEntry entry = filesOf(linker, request.owner()).get(0);
        // the name of another component, whatever descriptor, is taken
        for (RecordComponentInfo other : components(entry)) {
            String name = Members.text(entry, other.getNameIndex());
            if (name != null && name.equals(request.newName()) && !name.equals(request.name())) {
                problems.add(new RenameProblem(RenameProblem.NAME_TAKEN, RenameProblem.Severity.ERROR,
                        "the component " + request.name() + " of " + request.owner() + " is renamed to "
                        + shown(request.newName()) + " by " + request.described() + ", but the record declares the"
                        + " component " + name + " already: two components of one record can not have one name",
                        ReferenceSite.where(entry)));
                return;
            }
        }
        // the backing field, and the accessor with the family it brings
        planField(linker, options, new FieldRequest(request.owner(), request.name(), request.descriptor(),
                request.newName(), MemberKey.LOGICAL), planned, problems, RenameChange.RECORD_COMPONENT);
        planMethod(linker, options, new MethodRequest(request.owner(), request.name(), "()" + request.descriptor(),
                request.newName(), MemberKey.LOGICAL), planned, problems, RenameChange.RECORD_COMPONENT);
        // the family of the accessor: the accessor of the component that is tied to other members of the space
        for (Planned member : planned) {
            if (member.request() instanceof MethodRequest method && method.owner().equals(request.owner())
                    && method.name().equals(request.name()) && method.newName().equals(request.newName())
                    && member.family().size() > 1) {
                List<String> family = new ArrayList<String>();
                for (MemberKey tied : member.family()) {
                    family.add(tied.toString());
                }
                problems.add(new RenameProblem(RenameProblem.RECORD_COMPONENT_FAMILY, RenameProblem.Severity.ERROR,
                        "the accessor " + request.owner() + "#" + request.name() + ":()" + request.descriptor()
                        + " of the component is tied by the override or the selection to " + family + ": the component"
                        + " is renamed as a whole, and the coordinated renaming of the family it is tied to is not of"
                        + " the first version; asked by " + request.described(), ReferenceSite.where(entry)));
            }
        }
    }

    /** The component of the record the file declares that the name with the descriptor names, or {@code null}. */
    private static RecordComponentInfo componentOf(ClassFileEntry file, String name, String descriptor) {
        if (file.classFile().getAttributeList() == null) {
            return null;
        }
        for (Attribute attribute : file.classFile().getAttributeList()) {
            if (attribute instanceof RecordAttribute record && record.getComponents() != null) {
                for (RecordComponentInfo component : record.getComponents()) {
                    if (component == null) {
                        continue;
                    }
                    String componentName = Members.text(file, component.getNameIndex());
                    String componentType = Members.text(file, component.getDescriptorIndex());
                    if (name.equals(componentName) && descriptor.equals(componentType)) {
                        return component;
                    }
                }
            }
        }
        return null;
    }

    // ---- the checks the family brings ----

    /**
     * The name a member of the family may not take: the name with the descriptor of
     * a member its own class declares is taken — {@code E-NAME-TAKEN}; for a method, the
     * name with the descriptor that an ancestor or a descendant of its class declares
     * makes an override there was not — {@code E-NAME-TAKEN-IN-HIERARCHY}; for a field it
     * is the shadowing the plan models, and warns of.
     */
    private static void takenInFamily(Linker linker, String newName, Set<MemberKey> family, boolean method,
                                      Request request, List<RenameProblem> problems) {
        String why = BinaryNames.memberProblem(newName);
        if (why != null) {
            problems.add(new RenameProblem(RenameProblem.NAME_INVALID, RenameProblem.Severity.ERROR,
                    "the member can not be renamed to " + shown(newName) + ": " + why + "; asked by "
                            + request.described(), request.target()));
            return;
        }
        for (MemberKey key : family) {
            LogicalMember owner = linker.member(key.owner(), key.name(), key.descriptor());
            if (owner.status() == LogicalMember.Status.FOUND && !owner.declarations().isEmpty()) {
                Declaration declared = owner.declarations().get(0);
                LogicalMember taken = linker.member(key.owner(), newName, key.descriptor());
                if (taken.status() == LogicalMember.Status.FOUND) {
                    problems.add(new RenameProblem(RenameProblem.NAME_TAKEN, RenameProblem.Severity.ERROR,
                            "the " + (method ? "method " : "field ") + key.owner() + "#" + key.name() + ":"
                                    + key.descriptor() + " is renamed to " + shown(newName) + " by "
                                    + request.described() + ", but the class " + key.owner() + " declares " + taken.key()
                                    + " already: two members of one class can not have one name and one descriptor,"
                                    + " whatever becomes of the members the requests rename", at(declared)));
                }
                if (method) {
                    takenInHierarchy(linker, newName, key, declared, request, problems);
                } else {
                    shadowed(linker, newName, key, declared, request, problems);
                }
            }
        }
    }

    /**
     * The name with the descriptor that an ancestor or a descendant of the class declares:
     * the renaming would make the method override it, or be overridden by it —
     * a relation there was not, between methods of one signature.
     */
    private static void takenInHierarchy(Linker linker, String newName, MemberKey key, Declaration declared,
                                         Request request, List<RenameProblem> problems) {
        for (RuntimeView view : linker.views()) {
            for (String other : Families.ancestors(linker, view, key.owner())) {
                if (declares(linker, other, newName, key.descriptor())) {
                    problems.add(new RenameProblem(RenameProblem.NAME_TAKEN_IN_HIERARCHY, RenameProblem.Severity.ERROR,
                            "the method " + key.owner() + "#" + key.name() + ":" + key.descriptor() + " is renamed to "
                            + shown(newName) + " by " + request.described() + ", but " + other + " declares "
                            + other + "#" + newName + ":" + key.descriptor() + " already: the renamed method would"
                            + " override it, or be overridden by it, and the renaming makes no override there was"
                            + " not", at(declared)));
                    return;
                }
            }
            for (ClassNode node : linker.space().classes()) {
                if (node.isModule()) {
                    continue;
                }
                if (Families.isSubtype(linker, view, node.name(), key.owner())
                        && declares(linker, node.name(), newName, key.descriptor())) {
                    problems.add(new RenameProblem(RenameProblem.NAME_TAKEN_IN_HIERARCHY, RenameProblem.Severity.ERROR,
                            "the method " + key.owner() + "#" + key.name() + ":" + key.descriptor() + " is renamed to "
                            + shown(newName) + " by " + request.described() + ", but its descendant " + node.name()
                            + " declares " + node.name() + "#" + newName + ":" + key.descriptor() + " already: the"
                            + " renamed method would be overridden by it, and the renaming makes no override there"
                            + " was not", at(declared)));
                    return;
                }
            }
        }
    }

    /**
     * The name of a field that an ancestor or a descendant of its class declares: the
     * renamed field would shadow it, or be shadowed by it. The plan models the resolution
     * of every reference through the final names and refuses the one the renaming
     * retargets ({@code E-RESOLUTION-CHANGED}); a shadowing it proves safe is
     * {@code W-SHADOWED-FIELD}.
     */
    private static void shadowed(Linker linker, String newName, MemberKey key, Declaration declared,
                                 Request request, List<RenameProblem> problems) {
        for (RuntimeView view : linker.views()) {
            for (String other : Families.ancestors(linker, view, key.owner())) {
                if (declares(linker, other, newName, key.descriptor())) {
                    problems.add(new RenameProblem(RenameProblem.SHADOWED_FIELD, RenameProblem.Severity.WARNING,
                            "the field " + key + " is renamed to " + shown(newName) + ", which " + other
                            + " declares already: the renamed field shadows it, and a reference that resolved through "
                            + other + " to another field of that name and descriptor would change its target",
                            at(declared)));
                    return;
                }
            }
            for (ClassNode node : linker.space().classes()) {
                if (node.isModule()) {
                    continue;
                }
                if (Families.isSubtype(linker, view, node.name(), key.owner())
                        && declares(linker, node.name(), newName, key.descriptor())) {
                    problems.add(new RenameProblem(RenameProblem.SHADOWED_FIELD, RenameProblem.Severity.WARNING,
                            "the field " + key + " is renamed to " + shown(newName) + ", which its descendant "
                            + node.name() + " declares already: the renamed field is shadowed by it, and a reference"
                            + " that resolved to the field through the descendant would change its target",
                            at(declared)));
                    return;
                }
            }
        }
    }

    /** Whether the class of the space declares the member, whatever file of it. */
    private static boolean declares(Linker linker, String binaryName, String name, String descriptor) {
        return linker.member(binaryName, name, descriptor).status() == LogicalMember.Status.FOUND;
    }

    /**
     * The methods of the family that override, or that a virtual invocation of the space
     * selects as, a method of a class outside the space: the renaming of the family would
     * break the relation, and the mechanism refuses it. The first version refuses
     * conservatively: a class outside the space that declares a method of the name of the
     * family — the method the family overrides, or the method of the bridge that delegates
     * to it — is what the family is bound to, and the renaming of the name would leave the
     * contract of the outside spelling the old name. A class of the chain nobody knows can
     * declare anything: what the family would override there can not be told, and the
     * request is reported with {@code W-EXTERNAL-UNKNOWN} — an error with
     * {@code strictExternal(true)}.
     */
    private static void outside(Linker linker, RenameOptions options, Request request, Set<MemberKey> family,
                                List<RenameProblem> problems) {
        MemberKey seed = family.iterator().next();
        LogicalMember member = linker.member(seed.owner(), seed.name(), seed.descriptor());
        if (member.status() != LogicalMember.Status.FOUND || member.declarations().isEmpty()
                || member.declarations().get(0).has(AccessFlags.PRIVATE)
                || member.declarations().get(0).has(AccessFlags.STATIC) || member.key().isField()) {
            return;             // a static or a private method overrides nothing
        }
        Declaration declaration = member.declarations().get(0);
        List<RenameProblem> external = new ArrayList<RenameProblem>();
        List<RenameProblem> unknown = new ArrayList<RenameProblem>();
        for (RuntimeView view : linker.views()) {
            java.util.Set<String> unknownClasses = new LinkedHashSet<String>();
            for (String ancestor : Families.ancestors(linker, view, seed.owner(), unknownClasses)) {
                if (view.effective(ancestor) != null) {
                    continue;       // a class of the space: its relations are inside the closure
                }
                ExternalClass outside = linker.externals().externalClass(ancestor).orElse(null);
                if (outside == null) {
                    continue;       // named in the unknown classes below
                }
                for (annotate4j.classfile.link.ExternalMember declared : outside.members()) {
                    if (declared.isMethod() && declared.name().equals(seed.name())
                            && !declared.has(AccessFlags.PRIVATE) && !declared.has(AccessFlags.STATIC)) {
                        external.add(new RenameProblem(RenameProblem.EXTERNAL_OVERRIDE, RenameProblem.Severity.ERROR,
                                "the method " + seed.owner() + "#" + seed.name() + ":" + seed.descriptor() + " is of the"
                                + " name that " + ancestor + " declares: the family overrides its method, or is what the"
                                + " bridge of it delegates to, and the renaming of the family would leave the contract"
                                + " of " + ancestor + " spelling the old name (the JVM specification, sections 5.4.3.3"
                                + " and 5.4.5); asked by " + request.described(), at(declaration)));
                        break;
                    }
                }
            }
            for (String nobodyKnows : unknownClasses) {
                unknown.add(new RenameProblem(RenameProblem.EXTERNAL_UNKNOWN, RenameProblem.Severity.WARNING,
                        "the ancestor " + nobodyKnows + " of " + seed.owner() + " is not in the space and the provider"
                        + " of external declarations does not know it: whether it declares the method "
                        + seed.name() + ":" + seed.descriptor() + ", which the family overrides, can not be told"
                        + "; asked by " + request.described(), at(declaration)));
            }
        }
        problems.addAll(external);
        for (RenameProblem warning : unknown) {
            problems.add(options.strictExternal() ? new RenameProblem(RenameProblem.EXTERNAL_UNKNOWN,
                    RenameProblem.Severity.ERROR, warning.message(), warning.location()) : warning);
        }
    }

    /**
     * The methods of the classes of the family that declare the name with another
     * descriptor: they stay as they are — the family is the methods of one exact
     * descriptor — and the renaming leaves them behind, which the report says.
     */
    private static void sameNameLeft(Linker linker, Request request, Set<MemberKey> family, List<RenameProblem> problems) {
        Set<String> said = new LinkedHashSet<String>();
        for (MemberKey key : family) {
            LogicalMember owner = linker.member(key.owner(), key.name(), key.descriptor());
            if (owner.status() != LogicalMember.Status.FOUND || owner.declarations().isEmpty()) {
                continue;
            }
            ClassFileEntry entry = owner.declarations().get(0).entry();
            if (!said.add(entry.binaryName() + "@" + entry.version())) {
                continue;
            }
            List<Method> methods = entry.classFile().getMethodList();
            if (methods == null) {
                continue;
            }
            ValidationContext context = ValidationContext.of(entry.classFile());
            for (int i = 0; i < methods.size(); i++) {
                Method method = methods.get(i);
                String name = context.methodName(method);
                String descriptor = context.methodDescriptor(method);
                if (name != null && name.equals(key.name()) && descriptor != null && !descriptor.equals(key.descriptor())) {
                    problems.add(new RenameProblem(RenameProblem.SAME_NAME_LEFT, RenameProblem.Severity.WARNING,
                            "the method " + entry.binaryName() + "#" + name + descriptor + " declares the name "
                            + shown(name) + " with another descriptor: the family of " + key.name() + ":"
                            + key.descriptor() + " is the methods of one exact descriptor, and this one stays as it"
                            + " is", ReferenceSite.where(entry) + " / " + context.methodLocation(i + 1, method)));
                }
            }
        }
    }

    /** Two requests that give one member two names are a conflict; the same request again is no request. */
    private static void conflicts(List<Planned> planned, List<RenameProblem> problems) {
        Map<MemberKey, Planned> asked = new LinkedHashMap<MemberKey, Planned>();
        for (Planned member : planned) {
            MemberKey at = member.physical() == null ? member.key.logical() : member.physical();
            Planned first = asked.putIfAbsent(at, member);
            if (first != null && !first.newName().equals(member.newName())) {
                problems.add(new RenameProblem(RenameProblem.REQUEST_CONFLICT, RenameProblem.Severity.ERROR,
                        "two requests disagree on the new name of the member " + at + ": "
                        + first.request.described() + " asks " + first.newName() + " and "
                        + member.request.described() + " asks " + member.newName() + "; the report follows the"
                        + " first, and nothing is applied", member.request.target()));
            }
        }
        // a member of one family that another request renames to another name
        Map<MemberKey, Planned> families = new LinkedHashMap<MemberKey, Planned>();
        for (Planned member : planned) {
            if (member.physical() != null) {
                continue;
            }
            for (MemberKey key : member.family()) {
                Planned first = families.putIfAbsent(key, member);
                if (first != null && !first.newName().equals(member.newName())) {
                    problems.add(new RenameProblem(RenameProblem.REQUEST_CONFLICT, RenameProblem.Severity.ERROR,
                            "two requests disagree on the new name of the member " + key + ": "
                            + first.request.described() + " asks " + first.newName() + " and "
                            + member.request.described() + " asks " + member.newName() + "; the families of the one"
                            + " and of the other take one name, and the report follows the first, and nothing is"
                            + " applied", member.request.target()));
                }
            }
        }
    }

    /** Two members that would end under one name and descriptor in one class are taken. */
    private static void underOneName(List<Planned> planned, List<RenameProblem> problems) {
        Map<String, Planned> underOne = new HashMap<String, Planned>();
        for (Planned member : planned) {
            for (MemberKey key : member.family()) {
                Planned other = underOne.put(key.owner() + "#" + member.newName() + ":" + key.descriptor(), member);
                if (other != null && !other.key.equals(member.key)) {
                    problems.add(new RenameProblem(RenameProblem.NAME_TAKEN, RenameProblem.Severity.ERROR,
                            "the members " + other.key + " and " + member.key + " are both renamed to "
                            + member.newName() + ": two members of one class can not have one name and one descriptor",
                            at(member.declaration)));
                }
            }
        }
    }

    // ---- the lookups ----

    /**
     * The member of the space, when it exists and its declarations agree: what the
     * request names. A member the space does not hold is {@code E-UNKNOWN-TARGET}; one the
     * files of its class declare differently is the {@code E-MR-DIVERGES} of the member
     * (decision D15 of the plan).
     */
    private static LogicalMember logicalMember(Linker linker, String owner, String name, String descriptor,
                                               Request request, List<RenameProblem> problems) {
        ClassNode node = linker.space().node(owner);
        if (node == null) {
            problems.add(new RenameProblem(RenameProblem.UNKNOWN_TARGET, RenameProblem.Severity.ERROR,
                    "the space holds no class named " + owner + ", asked by " + request.described(), request.target()));
            return null;
        }
        if (node.isModule()) {
            problems.add(new RenameProblem(RenameProblem.RESERVED_NAME, RenameProblem.Severity.ERROR,
                    "the node " + owner + " is a module descriptor: a module has no member to rename; asked by "
                            + request.described(), ReferenceSite.where(node.files().get(0))));
            return null;
        }
        LogicalMember member = linker.member(owner, name, descriptor);
        if (member.status() == LogicalMember.Status.NOT_FOUND) {
            problems.add(new RenameProblem(RenameProblem.UNKNOWN_TARGET, RenameProblem.Severity.ERROR,
                    "no file of " + owner + " declares the member " + name + ":" + descriptor + ", asked by "
                            + request.described(), request.target()));
            return null;
        }
        if (member.status() == LogicalMember.Status.DIVERGES) {
            problems.addAll(member.problems());
            return null;
        }
        return member;
    }

    /** The address of the declaration: the file, the table and the position the member stands at. */
    private static String at(Declaration declaration) {
        ValidationContext context = ValidationContext.of(declaration.entry().classFile());
        String place = declaration.isField()
                ? context.fieldLocation(declaration.position(), fieldOf(declaration))
                : context.methodLocation(declaration.position(), methodOf(declaration));
        return ReferenceSite.where(declaration.entry()) + " / " + place;
    }

    private static Field fieldOf(Declaration declaration) {
        return declaration.entry().classFile().getFieldList().get(declaration.position() - 1);
    }

    private static Method methodOf(Declaration declaration) {
        return declaration.entry().classFile().getMethodList().get(declaration.position() - 1);
    }

    /**
     * The component of the record the file declares that the name names, as the backing
     * field or as the accessor of it.
     *
     * @param entry     the file of the record
     * @param name      the name of the component
     * @param descriptor the descriptor of the field, or of the accessor
     * @param accessor  whether the descriptor is the one of the accessor
     * @return the component, or {@code null} when the file declares no such record
     */
    static RecordComponentInfo recordComponent(ClassFileEntry entry, String name, String descriptor, boolean accessor) {
        List<RecordComponentInfo> components = components(entry);
        if (components == null) {
            return null;
        }
        for (RecordComponentInfo component : components) {
            String componentName = text(entry, component.getNameIndex());
            if (!name.equals(componentName)) {
                continue;
            }
            if (!accessor) {
                return component;       // the backing field carries the name of the component
            }
            String type = text(entry, component.getDescriptorIndex());
            if (descriptor.equals("()" + type)) {
                return component;       // the accessor reads the component and returns its type
            }
        }
        return null;
    }

    /** The components of the record the file declares, or {@code null} when the file declares no record. */
    private static List<RecordComponentInfo> components(ClassFileEntry entry) {
        if (entry.classFile().getAttributeList() == null) {
            return null;
        }
        for (Attribute attribute : entry.classFile().getAttributeList()) {
            if (attribute instanceof RecordAttribute record) {
                return record.getComponents();
            }
        }
        return null;
    }

    /** The text the {@code Utf8} entry at the index of the pool of the file spells, or {@code null}. */
    static String text(ClassFileEntry entry, short index) {
        int position = index & 0xFFFF;
        List<annotate4j.classfile.structure.constantpool.ConstantPoolItem> pool = entry.classFile().getConstantPoolList();
        if (position < 1 || pool == null || position > pool.size()
                || !(pool.get(position - 1) instanceof annotate4j.classfile.structure.constantpool.Utf8Info utf8)) {
            return null;
        }
        return utf8.getBytesStr();
    }

    private static String described(LogicalMember member) {
        return member.owner() + "#" + member.name() + ":" + member.descriptor();
    }

    /** An empty name is shown as the empty string, since it is what the request asked for. */
    private static String shown(String name) {
        return name.isEmpty() ? "\"\"" : name;
    }
}
