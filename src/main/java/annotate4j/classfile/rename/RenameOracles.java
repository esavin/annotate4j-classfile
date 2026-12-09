package annotate4j.classfile.rename;

import annotate4j.classfile.dump.EntrySizeDumpBuilder;
import annotate4j.classfile.loader.EntrySizeSupportLoader;
import annotate4j.classfile.link.LinkSnapshot;
import annotate4j.classfile.link.MemberKey;
import annotate4j.classfile.utils.Descriptors;
import annotate4j.classfile.link.ReferenceSite;
import annotate4j.classfile.space.ClassFileEntry;
import annotate4j.classfile.space.ClassSpace;
import annotate4j.classfile.space.StoredEntry;
import annotate4j.classfile.structure.ClassFile;
import annotate4j.classfile.structure.constantpool.ClassInfo;
import annotate4j.classfile.structure.constantpool.ConstantPoolItem;
import annotate4j.classfile.validation.RuleBasedClassFileValidator;
import annotate4j.classfile.validation.Violation;
import annotate4j.core.bin.dump.exceptions.FieldWriteException;
import annotate4j.core.bin.exceptions.FieldReadException;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * The oracles of a class renaming (plan task 5.7): independent checks of a result that
 * read the jar the renaming wrote — and, for the state of the references, the linker
 * built anew after the application — and nothing of the plan. They are shared by the
 * corpus tests of the renaming and by {@code RenameSweep classes}, so that the tool and
 * the tests ask the same questions:
 * <ul>
 * <li><b>The validator.</b> The violations of every class file before the renaming are
 * the baseline; after it a file must give the same violations, compared by
 * {@code (rule, severity, address, message)} with the new names written back to the old
 * ones. A violation on an entry the renaming added to the pool is a failure as every
 * violation the baseline has not; one that disappears is a difference too.</li>
 * <li><b>The stale types.</b> No parsed text that is read as a type — a class name, a
 * descriptor, a signature — names a class by its old name.</li>
 * <li><b>The references inside the jar.</b> Every class reference that names a class of
 * the jar by its old name is stale, and one that names it by its new name resolves to
 * a class of the jar.</li>
 * <li><b>The bytes.</b> Every class file of the written jar is read again and written
 * again, byte for byte.</li>
 * <li><b>The virtual machine.</b> Every class of the jar is loaded, verified and
 * initialized in a loader of its own over the platform; the classes that fail are
 * compared with the classes that failed before the renaming.</li>
 * <li><b>The state of the references.</b> The snapshot the linker finds after the
 * application is the snapshot the renaming expects.</li>
 * </ul>
 * Every oracle returns what it found; an empty list is a green oracle.
 *
 * @author Eugene Savin
 */
public final class RenameOracles {

    private RenameOracles() {
    }

    /**
     * The state of the validator over the files of a space.
     *
     * @param violations the normalized violations of every class file, by {@code binaryName@version}
     * @param poolSizes  the number of entries of the pool of every class file, by the same key
     */
    public record Baseline(Map<String, List<String>> violations, Map<String, Integer> poolSizes) {
    }

    /**
     * The baseline of a space: the violations of every class file as they are.
     *
     * @param space the space before the renaming
     * @return the baseline
     */
    public static Baseline baseline(ClassSpace space) {
        return state(space, Map.of());
    }

    /**
     * The state of the validator over the files of a space, with the new names of the
     * classes written back to the old ones, so that the state compares with the baseline.
     *
     * @param space    the space after the renaming, read from the jar the renaming wrote
     * @param newToOld the new binary name of every renamed class to its old one
     * @return the state
     */
    public static Baseline state(ClassSpace space, Map<String, String> newToOld) {
        Map<String, List<String>> violations = new TreeMap<String, List<String>>();
        Map<String, Integer> poolSizes = new TreeMap<String, Integer>();
        RuleBasedClassFileValidator validator = new RuleBasedClassFileValidator();
        for (StoredEntry stored : space.entries()) {
            if (!(stored instanceof ClassFileEntry file)) {
                continue;
            }
            String key = back(file.binaryName(), newToOld) + "@" + (file.version() == 0 ? "base" : Integer.toString(file.version()));
            List<String> lines = new ArrayList<String>();
            for (Violation violation : validator.validate(file.classFile())) {
                lines.add(violation.ruleId() + " " + violation.severity() + " " + back(violation.location(), newToOld)
                        + ": " + back(violation.message(), newToOld));
            }
            Collections.sort(lines);
            violations.put(key, lines);
            poolSizes.put(key, file.classFile().getConstantPoolList().size());
        }
        return new Baseline(Collections.unmodifiableMap(violations), Collections.unmodifiableMap(poolSizes));
    }

    /**
     * What the validator finds after the renaming that it did not find before, and what
     * it found before and finds no more.
     *
     * @param baseline the state before the renaming
     * @param state    the state after it, with the names written back
     * @return every difference, naming the file and the violation; empty when there is none
     */
    public static List<String> newViolations(Baseline baseline, Baseline state) {
        List<String> found = new ArrayList<String>();
        Set<String> keys = new HashSet<String>(baseline.violations().keySet());
        keys.addAll(state.violations().keySet());
        for (String key : new java.util.TreeSet<String>(keys)) {
            List<String> before = baseline.violations().getOrDefault(key, List.of());
            List<String> after = state.violations().getOrDefault(key, List.of());
            if (!baseline.violations().containsKey(key)) {
                found.add(key + ": a file the baseline does not hold");
                continue;
            }
            if (!state.violations().containsKey(key)) {
                found.add(key + ": a file of the baseline is gone after the renaming");
                continue;
            }
            for (String line : minus(after, before)) {
                found.add(key + " (a pool of " + baseline.poolSizes().get(key) + " entries before, "
                        + state.poolSizes().get(key) + " after): a new violation: " + line);
            }
            for (String line : minus(before, after)) {
                found.add(key + ": a violation the baseline held is gone: " + line);
            }
        }
        return found;
    }

    /** The lines of one list that the other holds fewer times. */
    private static List<String> minus(List<String> one, List<String> other) {
        Map<String, Integer> counts = new HashMap<String, Integer>();
        for (String line : other) {
            counts.merge(line, 1, Integer::sum);
        }
        List<String> rest = new ArrayList<String>();
        for (String line : one) {
            Integer count = counts.get(line);
            if (count == null || count == 0) {
                rest.add(line);
            } else {
                counts.put(line, count - 1);
            }
        }
        return rest;
    }

    /**
     * The old names that are read as a type after the renaming: a place that names a
     * class by the name it had, through a class entry, a descriptor or a signature.
     *
     * @param space   the space after the renaming
     * @param classes the old binary name of every renamed class to its new one
     * @return every place, naming the class and the site; empty when there is none
     */
    public static List<String> staleTypes(ClassSpace space, Map<String, String> classes) {
        List<String> found = new ArrayList<String>();
        for (String old : new java.util.TreeSet<String>(classes.keySet())) {
            for (ReferenceSite site : space.linker().mentions(old)) {
                found.add("the class " + old + " is still named at " + site.location());
            }
        }
        return found;
    }

    /**
     * The class references of the files of a space that name a class of the jar by its
     * old name, or by its new name without the class being in the space.
     *
     * @param space   the space after the renaming, read from the jar
     * @param classes the old binary name of every renamed class to its new one
     * @return every such reference; empty when every reference inside the jar resolves inside it
     */
    public static List<String> referencesOutside(ClassSpace space, Map<String, String> classes) {
        Map<String, String> newToOld = new HashMap<String, String>();
        for (Map.Entry<String, String> entry : classes.entrySet()) {
            newToOld.put(entry.getValue(), entry.getKey());
        }
        List<String> found = new ArrayList<String>();
        for (StoredEntry stored : space.entries()) {
            if (!(stored instanceof ClassFileEntry file)) {
                continue;
            }
            ClassFile model = file.classFile();
            int index = 0;
            for (ConstantPoolItem item : model.getConstantPoolList()) {
                index++;
                if (item instanceof ClassInfo named) {
                    String name = EditPlan.text(model.getConstantPoolList(), named.getNameIndex() & 0xFFFF);
                    if (name == null) {
                        continue;
                    }
                    String of = name.startsWith("[") ? null : name;
                    if (classes.containsKey(name)) {
                        found.add(key(file) + " / constant_pool #" + index + " names the class " + name + " by its old name");
                    } else if (of != null && newToOld.containsKey(name) && space.node(name) == null) {
                        found.add(key(file) + " / constant_pool #" + index + " names the class " + name + ", which is not in the"
                                + " jar: the class " + newToOld.get(name) + " does not resolve inside it");
                    }
                }
            }
        }
        return found;
    }

    /**
     * The class files of a space that are not written again as they were read.
     *
     * @param space the space after the renaming, read from the jar
     * @return every file that differs; empty when every file is written again as it was read
     */
    public static List<String> redumpDifferences(ClassSpace space) {
        List<String> found = new ArrayList<String>();
        for (StoredEntry stored : space.entries()) {
            if (!(stored instanceof ClassFileEntry file)) {
                continue;
            }
            byte[] read = dump(file.classFile());
            ClassFile again;
            try {
                again = (ClassFile) new EntrySizeSupportLoader(new ByteArrayInputStream(read)).load();
            } catch (FieldReadException e) {
                found.add(key(file) + " can not be read again: " + e.getMessage());
                continue;
            }
            byte[] written = dump(again);
            if (!java.util.Arrays.equals(read, written)) {
                found.add(key(file) + " is written differently when it is read again: " + written.length + " bytes instead of "
                        + read.length);
            }
        }
        return found;
    }

    /**
     * Loads, verifies and initializes every class of a jar in a loader of its own over
     * the platform, in the order given, and returns the classes that fail with the kind
     * of the failure. The platform is the parent, so that the test class path never
     * answers for a class of the jar.
     *
     * @param jar     the jar
     * @param classes the binary names of the classes, in the order to initialize them
     * @return the failures by binary name: the simple name of what was thrown; empty when
     *         every class initializes
     */
    public static Map<String, String> initializationFailures(Path jar, List<String> classes) {
        Map<String, String> failures = new LinkedHashMap<String, String>();
        URL[] urls = {toUrl(jar)};
        try (URLClassLoader loader = new URLClassLoader(urls, ClassLoader.getPlatformClassLoader())) {
            for (String name : classes) {
                try {
                    Class.forName(name.replace('/', '.'), true, loader);
                } catch (Throwable failure) {
                    // a class that does not load, verify or initialize: the kind of the failure is what is compared
                    failures.put(name, failure.getClass().getSimpleName());
                }
            }
        } catch (IOException cannotClose) {
            throw new IllegalStateException("the loader of " + jar + " can not be closed", cannotClose);
        }
        return failures;
    }

    private static URL toUrl(Path jar) {
        try {
            return jar.toUri().toURL();
        } catch (java.net.MalformedURLException e) {
            throw new IllegalArgumentException(jar + " is not a file a loader can read", e);
        }
    }

    /**
     * The differences between the state of the references a renaming expects and the
     * state a linker found.
     *
     * @param expected the snapshot mapped through the renaming
     * @param found    the snapshot of the linker built after the application
     * @return every difference; empty when the states are the same
     */
    public static List<String> postLinkDifferences(LinkSnapshot expected, LinkSnapshot found) {
        List<String> foundDifferences = new ArrayList<String>();
        List<String> expectedResolutions = sorted(expected.resolutions().stream().map(Object::toString).toList());
        List<String> foundResolutions = sorted(found.resolutions().stream().map(Object::toString).toList());
        differences("resolution", expectedResolutions, foundResolutions, foundDifferences);
        List<String> expectedSelections = sorted(expected.selections().stream().map(Object::toString).toList());
        List<String> foundSelections = sorted(found.selections().stream().map(Object::toString).toList());
        differences("selection", expectedSelections, foundSelections, foundDifferences);
        List<String> expectedUsages = sorted(expected.usages().stream().map(Object::toString).toList());
        List<String> foundUsages = sorted(found.usages().stream().map(Object::toString).toList());
        differences("use", expectedUsages, foundUsages, foundDifferences);
        return foundDifferences;
    }

    /**
     * The state of the references a renaming of whole classes expects: the snapshot
     * before the renaming with every class under the name it gets and every member under
     * its new owner — an owner that is an array type with the renamed classes written
     * into its descriptor — and its descriptor with them written into it. The members
     * keep their names.
     *
     * @param before  the snapshot of the space before the renaming
     * @param classes the old binary name of every renamed class to its new one
     * @return the expected state
     */
    public static LinkSnapshot expectedState(LinkSnapshot before, Map<String, String> classes) {
        java.util.function.UnaryOperator<String> classNames = old -> classes.getOrDefault(old, old);
        return before.renamed(classNames, key -> {
            String owner = key.owner().startsWith("[")
                    ? Descriptors.rewrite(key.owner(), classNames).orElse(key.owner()) : classNames.apply(key.owner());
            MemberKey renamed = MemberKey.of(owner, key.name(),
                    Descriptors.rewrite(key.descriptor(), classNames).orElse(key.descriptor()));
            return key.isPhysical() ? renamed.in(key.entryVersion()) : renamed;
        });
    }

    private static void differences(String kind, List<String> expected, List<String> found, List<String> differences) {
        for (String line : minus(found, expected)) {
            differences.add("a " + kind + " the renaming does not expect: " + line);
        }
        for (String line : minus(expected, found)) {
            differences.add("a " + kind + " the renaming expects and the final state has not: " + line);
        }
    }

    private static List<String> sorted(List<String> lines) {
        List<String> sorted = new ArrayList<String>(lines);
        Collections.sort(sorted);
        return sorted;
    }

    private static String key(ClassFileEntry file) {
        return file.binaryName() + "@" + (file.version() == 0 ? "base" : Integer.toString(file.version()));
    }

    /** The text with every new name replaced by the old one, the longest names first. */
    private static String back(String text, Map<String, String> newToOld) {
        if (newToOld.isEmpty()) {
            return text;
        }
        List<String> names = new ArrayList<String>(newToOld.keySet());
        names.sort((one, other) -> Integer.compare(other.length(), one.length()));
        for (String name : names) {
            text = text.replace(name, newToOld.get(name));
            String dotted = name.replace('/', '.');
            if (!dotted.equals(name)) {
                text = text.replace(dotted, newToOld.get(name).replace('/', '.'));
            }
        }
        return text;
    }

    private static byte[] dump(ClassFile model) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            new EntrySizeDumpBuilder(out).dump(model);
        } catch (FieldWriteException e) {
            throw new IllegalStateException("the model can not be written", e);
        }
        return out.toByteArray();
    }
}
