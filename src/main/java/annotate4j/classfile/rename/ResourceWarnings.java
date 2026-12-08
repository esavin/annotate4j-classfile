package annotate4j.classfile.rename;

import annotate4j.classfile.link.Linker;
import annotate4j.classfile.link.OverrideRules;
import annotate4j.classfile.link.ReferenceSite;
import annotate4j.classfile.link.SiteKind;
import annotate4j.classfile.space.ClassFileEntry;
import annotate4j.classfile.space.ClassNode;
import annotate4j.classfile.space.ClassSpace;
import annotate4j.classfile.space.MultiReleaseManifest;
import annotate4j.classfile.space.StoredEntry;
import annotate4j.classfile.structure.attribute.ModuleAttribute;
import annotate4j.classfile.structure.attribute.ModulePackagesAttribute;
import annotate4j.classfile.structure.attribute.module.Exports;
import annotate4j.classfile.structure.attribute.module.Opens;
import annotate4j.classfile.structure.constantpool.ConstantPoolItem;
import annotate4j.classfile.structure.constantpool.PackageInfo;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.jar.Attributes;
import java.util.jar.Manifest;

/**
 * What a renaming leaves outside the class files and reports (plan task 5.6; section
 * 4.7 of the plan). The mechanism rewrites class files only: a service file, the
 * manifest, a resource or a module descriptor that names a renamed class goes on naming
 * it, and every such place is reported with a warning at its place.
 * <ul>
 * <li>{@code W-SERVICE-FILE}: a file of {@code META-INF/services} names a renamed class
 * in its name (the service) or in a line of its content (a provider).</li>
 * <li>{@code W-MANIFEST-MAIN-CLASS}: the {@code Main-Class} of the manifest names a
 * renamed class. {@code W-MANIFEST-REFERENCE}: any other attribute of the manifest, of
 * its main section or of an entry, names one — {@code Premain-Class},
 * {@code Agent-Class}, the headers of OSGi among them. The manifest is read with
 * {@code java.util.jar.Manifest}, which joins a header folded over several lines.</li>
 * <li>{@code W-RESOURCE-OLD-NAME}: any other resource names a renamed class, in the
 * binary form, in the dotted form or behind the {@code L} of a descriptor; a resource
 * that names none is not reported, whatever its bytes.</li>
 * <li>{@code W-MODULE-DESCRIPTOR}: a package directive of a module descriptor —
 * {@code exports}, {@code opens} or {@code ModulePackages} — names a package a class
 * leaves or enters. The class references of a descriptor — {@code uses},
 * {@code provides}, {@code ModuleMainClass} — are rewritten like any other.</li>
 * <li>{@code W-MR-MANIFEST}: the renaming changes a versioned class file, and the
 * manifest does not say {@code Multi-Release: true}.</li>
 * <li>{@code W-UNPARSABLE-TEXT}: the manifest can not be read; it is scanned like any
 * resource then.</li>
 * </ul>
 * A resource that was reported by its own rule is not reported again by the generic one.
 *
 * @author Eugene Savin
 */
final class ResourceWarnings {

    private static final String SERVICES = "META-INF/services/";
    /** The suffix of the module files of Kotlin, which list the classes of every package of a jar. */
    private static final String KOTLIN_MODULE = ".kotlin_module";
    private static final String MAIN_CLASS = "Main-Class";

    private ResourceWarnings() {
    }

    /**
     * Reports what the renaming leaves outside the class files.
     *
     * @param linker          the linker of the space: for the sites of the module descriptors
     * @param names           the final names of the classes
     * @param versionedChange whether the renaming changes a versioned class file
     * @param problems        where the problems are collected
     */
    static void check(Linker linker, ClassRenames names, boolean versionedChange, List<RenameProblem> problems) {
        ClassSpace space = linker.space();
        for (StoredEntry stored : space.entries()) {
            if (stored.isClassFile() || stored.isDirectory() || stored.originalBytes() == null) {
                continue;
            }
            byte[] bytes = stored.originalBytes();
            String path = stored.outputPath();
            if (MultiReleaseManifest.PATH.equals(path)) {
                manifest(names, problems, bytes, path);
            } else if (path.startsWith(SERVICES) && path.length() > SERVICES.length()) {
                services(names, problems, path, bytes);
            } else {
                resource(names, problems, path, bytes, path.endsWith(KOTLIN_MODULE));
            }
        }
        for (ClassNode node : space.classes()) {
            for (ClassFileEntry descriptor : node.files()) {
                if (descriptor.isModule()) {
                    moduleDescriptor(linker, descriptor, names, problems);
                }
            }
        }
        if (versionedChange && !MultiReleaseManifest.isMultiRelease(space)) {
            problems.add(new RenameProblem(RenameProblem.MR_MANIFEST, RenameProblem.Severity.WARNING, "the renaming changes a"
                    + " class file under " + annotate4j.classfile.space.MultiReleasePaths.PREFIX + ", but the manifest of the output"
                    + " does not say Multi-Release: true: a virtual machine reads the base files only, and the run-time guarantee"
                    + " is not made for the versioned files; the manifest is not rewritten",
                    MultiReleaseManifest.manifestPath(space)));
        }
    }

    // ---- service files ----

    private static void services(ClassRenames names, List<RenameProblem> problems, String path, byte[] bytes) {
        String service = path.substring(SERVICES.length());
        String old = StringConstants.oldClassNamed(service, names);
        if (old != null) {
            problems.add(new RenameProblem(RenameProblem.SERVICE_FILE, RenameProblem.Severity.WARNING, "the name of the file names"
                    + " the service " + old + ", which is renamed to " + names.of(old) + ": the file is written under its name as"
                    + " it is, and a loader of services looks for the providers under the new name", path));
        }
        Map<String, String> providers = new LinkedHashMap<String, String>();
        for (String line : new String(bytes, StandardCharsets.UTF_8).split("\\R")) {
            String provider = line.trim();
            if (provider.isEmpty() || provider.startsWith("#")) {
                continue;
            }
            String named = StringConstants.oldClassNamed(provider, names);
            if (named != null) {
                // the provider as the file spells it, and as the renaming renames it
                providers.putIfAbsent(provider, provider.indexOf('/') >= 0 ? names.of(named) : names.of(named).replace('/', '.'));
            }
        }
        if (!providers.isEmpty()) {
            StringBuilder pairs = new StringBuilder();
            for (Map.Entry<String, String> provider : providers.entrySet()) {
                pairs.append(pairs.length() == 0 ? "" : ", ").append(provider.getKey()).append(" (renamed to ")
                        .append(provider.getValue()).append(')');
            }
            problems.add(new RenameProblem(RenameProblem.SERVICE_FILE, RenameProblem.Severity.WARNING, "the service file names"
                    + " the provider " + pairs + ": the content of the file is written as it is", path));
        }
    }

    // ---- the manifest ----

    private static void manifest(ClassRenames names, List<RenameProblem> problems, byte[] bytes, String path) {
        Manifest manifest;
        try {
            manifest = new Manifest(new ByteArrayInputStream(bytes));
        } catch (IOException unreadable) {
            problems.add(new RenameProblem(RenameProblem.UNPARSABLE_RESOURCE, RenameProblem.Severity.WARNING, "the manifest can"
                    + " not be read (" + unreadable.getMessage() + "): its attributes are not told apart, and the file is scanned"
                    + " for the old names like any other resource", path));
            resource(names, problems, path, bytes, false);
            return;
        }
        attributes(names, problems, path, "the main section", manifest.getMainAttributes());
        for (Map.Entry<String, Attributes> section : manifest.getEntries().entrySet()) {
            attributes(names, problems, path, "the section «" + section.getKey() + "»", section.getValue());
        }
    }

    private static void attributes(ClassRenames names, List<RenameProblem> problems, String path, String section, Attributes attributes) {
        for (Map.Entry<Object, Object> attribute : attributes.entrySet()) {
            String name = String.valueOf(attribute.getKey());
            String value = String.valueOf(attribute.getValue());
            for (String old : namedClasses(value, names, false)) {
                // the class as the attribute spells it, and as the renaming renames it: dotted stays dotted
                boolean binary = value.contains(old);
                String written = binary ? old : old.replace('/', '.');
                String newName = binary ? names.of(old) : names.of(old).replace('/', '.');
                if (MAIN_CLASS.equals(name)) {
                    problems.add(new RenameProblem(RenameProblem.MANIFEST_MAIN_CLASS, RenameProblem.Severity.WARNING, "the "
                            + MAIN_CLASS + " of the manifest names the class " + written + ", which is renamed to " + newName
                            + ": the jar started with its manifest does not find its main class; the manifest is not rewritten",
                            path));
                } else {
                    problems.add(new RenameProblem(RenameProblem.MANIFEST_REFERENCE, RenameProblem.Severity.WARNING, "the attribute "
                            + name + " of " + section + " of the manifest names the class " + written + ", which is renamed to "
                            + newName + "; the manifest is not rewritten", path));
                }
            }
        }
    }

    // ---- any other resource ----

    /**
     * @param kotlinModule whether the resource is a module file of Kotlin, which lists the
     *                      classes of a package as the package and their simple names
     */
    private static void resource(ClassRenames names, List<RenameProblem> problems, String path, byte[] bytes, boolean kotlinModule) {
        // every byte is a character of ISO-8859-1, so a name written in ASCII is found in any resource; a text in UTF-8
        // with characters outside ASCII is scanned as what it is too
        String latin = new String(bytes, StandardCharsets.ISO_8859_1);
        Set<String> named = namedClasses(latin, names, kotlinModule);
        try {
            StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes));
            named.addAll(namedClasses(new String(bytes, StandardCharsets.UTF_8), names, kotlinModule));
        } catch (java.nio.charset.CharacterCodingException notUtf8) {
            // the resource is not text in UTF-8: its bytes are read as ISO-8859-1 only
        }
        if (named.isEmpty()) {
            return;
        }
        List<String> messages = new ArrayList<String>();
        for (String old : named) {
            messages.add(old + " (renamed to " + names.of(old) + ")");
        }
        problems.add(new RenameProblem(RenameProblem.RESOURCE_OLD_NAME, RenameProblem.Severity.WARNING, "the resource names the"
                + " class" + (named.size() == 1 ? " " : "es ") + String.join(", ", messages) + " in its bytes; the resource is"
                + " not rewritten", path));
    }

    /**
     * The classes an inspection of a text names, by their old names: a whole token that is
     * a binary name or a dotted one; the binary name behind the {@code L} of a
     * descriptor; or a class named in two tokens, the package and the simple name one
     * after the other — the way a Kotlin module file lists the classes of a package. A
     * name that is only part of a longer name is not a class: {@code a/B} is not named
     * by {@code a/BC}.
     */
    static Set<String> namedClasses(String text, ClassRenames names, boolean packagesAndSimpleNames) {
        Set<String> named = new LinkedHashSet<String>();
        // the classes of the renaming by their package, and by the simple name they have in it
        Map<String, Map<String, String>> byPackage = new LinkedHashMap<String, Map<String, String>>();
        for (String old : names.olds()) {
            String aPackage = OverrideRules.runtimePackage(old);
            String simple = old.substring(aPackage.length() + 1);
            byPackage.computeIfAbsent(aPackage, key -> new LinkedHashMap<String, String>()).put(simple, old);
            byPackage.computeIfAbsent(aPackage.replace('/', '.'), key -> new LinkedHashMap<String, String>()).put(simple, old);
        }
        String inPackage = null;
        int start = -1;
        for (int i = 0; i <= text.length(); i++) {
            char c = i < text.length() ? text.charAt(i) : ' ';
            boolean inToken = Character.isLetterOrDigit(c) || c == '_' || c == '$' || c == '.' || c == '/' || c == '\\';
            if (inToken) {
                if (start < 0) {
                    start = i;
                }
                continue;
            }
            if (start < 0) {
                continue;
            }
            String token = text.substring(start, i);
            start = -1;
            String old = StringConstants.oldClassNamed(token, names);
            if (old == null && token.length() > 1 && token.charAt(0) == 'L') {
                old = StringConstants.oldClassNamed(token.substring(1), names);
            }
            if (old != null) {
                named.add(old);
                continue;
            }
            Map<String, String> classes = packagesAndSimpleNames ? byPackage.get(token) : null;
            if (classes != null) {
                inPackage = token;      // a package of the renaming: the classes of it may follow by their simple names
            } else if (inPackage != null && classes(inPackage, byPackage).containsKey(token)) {
                named.add(classes(inPackage, byPackage).get(token));
            }
        }
        return named;
    }

    private static Map<String, String> classes(String aPackage, Map<String, Map<String, String>> byPackage) {
        return byPackage.getOrDefault(aPackage, Map.of());
    }

    // ---- module descriptors ----

    /** The package directives of a module descriptor that name a package a class leaves or enters. */
    private static void moduleDescriptor(Linker linker, ClassFileEntry descriptor, ClassRenames names, List<RenameProblem> problems) {
        Set<String> reported = new LinkedHashSet<String>();
        List<ConstantPoolItem> pool = descriptor.classFile().getConstantPoolList();
        for (ReferenceSite site : linker.file(descriptor).sites()) {
            if (site.isInstruction() || site.index() == 0 || site.kind() != SiteKind.PACKAGE_INDEX
                    || !(site.owner() instanceof ModuleAttribute || site.owner() instanceof Exports
                    || site.owner() instanceof Opens || site.owner() instanceof ModulePackagesAttribute)) {
                continue;
            }
            int index = site.index();
            if (!(pool.get(index - 1) instanceof PackageInfo named)) {
                continue;
            }
            String aPackage = EditPlan.text(pool, named.getNameIndex() & 0xFFFF);
            if (aPackage == null || !reported.add(aPackage)) {
                continue;
            }
            String left = left(names, aPackage);
            String entered = entered(names, aPackage);
            if (left == null && entered == null) {
                continue;
            }
            StringBuilder what = new StringBuilder();
            if (left != null) {
                what.append("the class ").append(left).append(" leaves it for the package ")
                        .append(OverrideRules.runtimePackage(names.of(left)));
            }
            if (entered != null) {
                what.append(what.length() == 0 ? "" : ", and ").append("the class ").append(entered).append(" enters it from the package ")
                        .append(OverrideRules.runtimePackage(entered));
            }
            problems.add(new RenameProblem(RenameProblem.MODULE_DESCRIPTOR, RenameProblem.Severity.WARNING, "the package directive"
                    + " of the module names the package " + aPackage + ", and " + what + ": the directive is not rewritten, and a"
                    + " module path would go on reading the package as it was (the JVM specification, section 4.7.25; decision"
                    + " D11 of the plan)", site.location()));
        }
    }

    /** A class of the space that was of the package and is not after the renaming. */
    private static String left(ClassRenames names, String aPackage) {
        String binary = aPackage.replace('.', '/');
        for (String old : names.olds()) {
            if (binary.equals(OverrideRules.runtimePackage(old)) && !binary.equals(OverrideRules.runtimePackage(names.of(old)))) {
                return old;
            }
        }
        return null;
    }

    /** A class of the space that was not of the package and is after the renaming. */
    private static String entered(ClassRenames names, String aPackage) {
        String binary = aPackage.replace('.', '/');
        for (String old : names.olds()) {
            if (!binary.equals(OverrideRules.runtimePackage(old)) && binary.equals(OverrideRules.runtimePackage(names.of(old)))) {
                return old;
            }
        }
        return null;
    }
}
