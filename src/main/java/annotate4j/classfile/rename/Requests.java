package annotate4j.classfile.rename;

import annotate4j.classfile.link.ReferenceSite;
import annotate4j.classfile.space.ClassFileEntry;
import annotate4j.classfile.space.ClassNode;
import annotate4j.classfile.space.ClassSpace;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The resolution of the requests of a set into the final names of the classes (section
 * 4.6 of the plan). Every name is read against the space as it is when the requests are
 * resolved — the state they were made against:
 * <ul>
 * <li>a request {@code old == new} is ignored, and the same request twice is one request;</li>
 * <li>a new name that is not a binary name a class file can spell ({@link BinaryNames})
 *     is {@code E-NAME-INVALID};</li>
 * <li>a class or a package the space does not hold is {@code E-UNKNOWN-TARGET}, and a
 *     module descriptor is {@code E-RESERVED-NAME} (decision D22 of the plan);</li>
 * <li>two requests that give one class two names are {@code E-REQUEST-CONFLICT}; a class
 *     request refines a package request only when it gives the same final name;</li>
 * <li>a new name that is the name of a class of the space is {@code E-NAME-TAKEN}, whether
 *     or not that class is renamed too — a chain or a cycle of names is refused this way,
 *     and a request is never applied to the result of another;</li>
 * <li>two classes that would end under one name are {@code E-NAME-TAKEN}.</li>
 * </ul>
 * The names come out in the order of the nodes of the space, whatever the order of the
 * requests.
 *
 * @author Eugene Savin
 */
final class Requests {

    private Requests() {
    }

    /**
     * Resolves the requests into the final names.
     *
     * @param space     the space the requests were made against
     * @param requests  the requests, in the order they were made
     * @param problems  where the problems of the requests are collected
     * @return the final names, in the order of the nodes of the space; what could be
     *         resolved even when there are problems, for the report
     */
    static ClassRenames resolve(ClassSpace space, List<Request> requests, List<RenameProblem> problems) {
        // the first request for a class is the one the report follows
        Map<String, String> planned = new LinkedHashMap<String, String>();
        Map<String, String> asked = new HashMap<String, String>();
        for (Request request : requests) {
            switch (request) {
                case MethodRequest method -> {
                }                   // a member request: resolved by Members
                case FieldRequest field -> {
                }
                case RecordComponentRequest component -> {
                }
                case ClassRequest classRequest -> {
                    String oldName = classRequest.oldName();
                    String newName = classRequest.newName();
                    if (oldName.equals(newName)) {
                        continue;         // a request that changes nothing is not a request
                    }
                    ClassNode node = space.node(oldName);
                    if (node == null) {
                        problems.add(unknown(request, "the space holds no class named " + oldName));
                        continue;
                    }
                    if (node.isModule()) {
                        // decision D22 of the plan: a module descriptor is never renamed, and never silently skipped
                        problems.add(new RenameProblem(RenameProblem.RESERVED_NAME, RenameProblem.Severity.ERROR,
                                "the node " + oldName + " is a module descriptor: a module is not renamed, whatever the name"
                                + " of the class its descriptor declares; asked by " + request.described(),
                                ReferenceSite.where(node.files().get(0))));
                        continue;
                    }
                    String why = BinaryNames.problem(newName);
                    if (why != null) {
                        problems.add(new RenameProblem(RenameProblem.NAME_INVALID, RenameProblem.Severity.ERROR,
                                "the class " + oldName + " can not be renamed to " + shown(newName) + ": " + why
                                + "; asked by " + request.described(), newName));
                        continue;
                    }
                    put(planned, asked, oldName, newName, request, problems);
                }
                case PackageRequest packageRequest -> {
                    String oldPackage = packageRequest.oldPackage();
                    String newPackage = packageRequest.newPackage();
                    if (oldPackage.equals(newPackage)) {
                        continue;
                    }
                    String why = BinaryNames.packageProblem(newPackage);
                    if (why != null) {
                        problems.add(new RenameProblem(RenameProblem.NAME_INVALID, RenameProblem.Severity.ERROR,
                                "the package " + shown(oldPackage) + " can not be renamed to " + shown(newPackage) + ": " + why
                                + "; asked by " + request.described(), newPackage));
                        continue;
                    }
                    boolean any = false;
                    for (ClassNode node : space.classes()) {
                        if (!node.isModule() && packageRequest.covers(node.name())) {
                            any = true;
                            put(planned, asked, node.name(), packageRequest.renamed(node.name()), request, problems);
                        }
                    }
                    if (!any) {
                        problems.add(unknown(request, oldPackage.isEmpty()
                                ? "the space holds no class of the default package"
                                : "the space holds no class of the package " + oldPackage));
                    }
                }
            }
        }
        taken(space, planned, asked, problems);
        // the names in the order of the nodes of the space
        Map<String, String> ordered = new LinkedHashMap<String, String>();
        for (ClassNode node : space.classes()) {
            if (planned.containsKey(node.name())) {
                ordered.put(node.name(), planned.get(node.name()));
            }
        }
        return ClassRenames.of(ordered);
    }

    /** Notes what a request asks for a class; a second request that asks another name is a conflict. */
    private static void put(Map<String, String> planned, Map<String, String> asked, String oldName, String newName,
                            Request request, List<RenameProblem> problems) {
        String first = planned.get(oldName);
        if (first != null) {
            if (!first.equals(newName)) {
                problems.add(new RenameProblem(RenameProblem.REQUEST_CONFLICT, RenameProblem.Severity.ERROR,
                        "two requests disagree on the new name of the class " + oldName + ": " + asked.get(oldName)
                        + " asks " + first + " and " + request.described() + " asks " + newName + "; the report follows"
                        + " the first, and nothing is applied", oldName));
            }
            return;             // the same request again is no request
        }
        planned.put(oldName, newName);
        asked.put(oldName, request.described());
    }

    /** A new name that is taken in the space stays taken; and two classes may not end under one name. */
    private static void taken(ClassSpace space, Map<String, String> planned, Map<String, String> asked,
                              List<RenameProblem> problems) {
        Map<String, List<String>> underOneName = new LinkedHashMap<String, List<String>>();
        for (Map.Entry<String, String> entry : planned.entrySet()) {
            String oldName = entry.getKey();
            String newName = entry.getValue();
            ClassNode there = space.node(newName);
            if (there != null) {
                problems.add(new RenameProblem(RenameProblem.NAME_TAKEN, RenameProblem.Severity.ERROR,
                        "the class " + oldName + " is renamed to " + newName + " by " + asked.get(oldName) + ", but the space"
                        + " holds a class " + newName + ": a name that is taken in the space stays taken for every request,"
                        + " whatever becomes of its owner", ReferenceSite.where(there.files().get(0))));
            }
            underOneName.computeIfAbsent(newName, key -> new ArrayList<String>()).add(oldName);
        }
        for (Map.Entry<String, List<String>> entry : underOneName.entrySet()) {
            List<String> oldNames = entry.getValue();
            if (oldNames.size() < 2) {
                continue;
            }
            StringBuilder classes = new StringBuilder();
            for (String oldName : oldNames) {
                classes.append(classes.length() == 0 ? "" : " and ").append(oldName);
            }
            ClassFileEntry first = space.node(oldNames.get(0)).files().get(0);
            problems.add(new RenameProblem(RenameProblem.NAME_TAKEN, RenameProblem.Severity.ERROR,
                    "the classes " + classes + " are both renamed to " + entry.getKey() + " by "
                    + asked.get(oldNames.get(0)) + " and " + asked.get(oldNames.get(1)) + ": two classes can not have one name",
                    ReferenceSite.where(first)));
        }
    }

    /** An empty name is shown as the empty string, since it is what the request asked for. */
    private static String shown(String name) {
        return name.isEmpty() ? "\"\"" : name;
    }

    private static RenameProblem unknown(Request request, String what) {
        return new RenameProblem(RenameProblem.UNKNOWN_TARGET, RenameProblem.Severity.ERROR,
                what + ", asked by " + request.described(), request.target());
    }
}
