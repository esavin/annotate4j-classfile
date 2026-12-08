package annotate4j.classfile.rename;

import annotate4j.classfile.link.ReferenceSite;
import annotate4j.classfile.link.SiteKind;
import annotate4j.classfile.pool.PoolEditor;
import annotate4j.classfile.space.ClassFileEntry;
import annotate4j.classfile.structure.constantpool.ConstantPoolItem;
import annotate4j.classfile.utils.Descriptors;
import annotate4j.classfile.utils.ModifiedUtf8;
import annotate4j.classfile.utils.Signatures;

import java.util.List;
import java.util.Optional;

/**
 * What a site that reads a text as a type is to say after the renaming (appendix A.1 of
 * the plan): the name of a class entry, the descriptor of a field or a method, the return
 * descriptor of the class literal of an annotation, a signature — each with the renamed
 * classes written into it by the grammar of its kind. A site whose text names no renamed
 * class keeps its text; a text a grammar does not read can not be rewritten, and the
 * entry it is read from must be copied for the sites that can.
 *
 * @author Eugene Savin
 */
final class Texts {

    /** The most bytes a {@code CONSTANT_Utf8_info} structure holds: its {@code length} is a {@code u2}. */
    private static final int MAX_BYTES = 0xFFFF;

    private Texts() {
    }

    /**
     * One site with the text it is to hold.
     *
     * @param site     the site
     * @param position the position of the site among the sites of its file, from 0
     * @param text     the text the site is to hold, or {@code null} when the text it holds can not be read
     */
    record Wish(ReferenceSite site, int position, String text) {
    }

    /**
     * What the site is to hold.
     *
     * @param site     a site that reads its entry as a type
     * @param position the position of the site among the sites of its file, from 0
     * @param text     the text the site holds
     * @param names    the final names of the classes
     * @param problems where a text that can not be held is reported
     * @return the wish, or {@code null} when the site keeps its text
     */
    static Wish wish(ReferenceSite site, int position, String text, ClassRenames names, List<RenameProblem> problems) {
        return switch (site.kind()) {
            case CLASS_NAME -> names.renames(text) ? wanted(site, position, names.of(text), problems)
                    : text.startsWith("[") ? descriptor(site, position, text, names, problems) : null;
            case DESCRIPTOR -> descriptor(site, position, text, names, problems);
            case SIGNATURE -> signature(site, position, text, names, problems);
            default -> throw new IllegalArgumentException("the site " + site.location() + " reads its entry as " + site.kind()
                    + ", which is not a type");
        };
    }

    /** A descriptor — or the descriptor of an array a class entry is named by. */
    private static Wish descriptor(ReferenceSite site, int position, String text, ClassRenames names,
                                   List<RenameProblem> problems) {
        Optional<List<String>> read = Descriptors.classNames(text);
        if (read.isEmpty()) {
            return new Wish(site, position, null);
        }
        for (String name : read.get()) {
            if (names.renames(name)) {
                return wanted(site, position, Descriptors.rewrite(text, names.function()).orElseThrow(), problems);
            }
        }
        return null;
    }

    /**
     * A signature, by the grammar of section 4.7.9.1. A class type written in the suffix
     * form of a nested class names its outer classes to the operator of the rewriting
     * after its full name, so the signature is rewritten when any of them is renamed.
     */
    private static Wish signature(ReferenceSite site, int position, String text, ClassRenames names,
                                  List<RenameProblem> problems) {
        boolean[] renamed = {false};
        Optional<String> rewritten = Signatures.rewrite(text, name -> {
            if (names.renames(name)) {
                renamed[0] = true;
            }
            return names.after(name);
        });
        if (rewritten.isEmpty()) {
            return new Wish(site, position, null);
        }
        return renamed[0] ? wanted(site, position, rewritten.get(), problems) : null;
    }

    /**
     * The text the site is to hold, unless no structure can hold it: a derived text that
     * needs more than 65 535 bytes is {@code E-UTF8-TOO-LONG} at the site, and is left
     * out of the plan — the error blocks the set anyway.
     */
    private static Wish wanted(ReferenceSite site, int position, String text, List<RenameProblem> problems) {
        int bytes = ModifiedUtf8.byteLength(text);
        if (bytes <= MAX_BYTES) {
            return new Wish(site, position, text);
        }
        String kind = site.kind() == SiteKind.SIGNATURE ? "signature" : site.kind() == SiteKind.CLASS_NAME ? "class name" : "descriptor";
        problems.add(new RenameProblem(RenameProblem.UTF8_TOO_LONG, RenameProblem.Severity.ERROR,
                "the " + kind + " the site holds needs " + grouped(bytes) + " bytes in modified UTF-8 after the renaming,"
                + " more than the " + grouped(MAX_BYTES) + " a CONSTANT_Utf8_info structure can hold (the JVM"
                + " specification, section 4.4.7): a shorter name fits", site.location()));
        return null;
    }

    /** A number with a space between its groups of three digits, the way the specification writes its counts. */
    static String grouped(int number) {
        String digits = Integer.toString(number);
        StringBuilder grouped = new StringBuilder();
        for (int i = 0; i < digits.length(); i++) {
            if (i > 0 && (digits.length() - i) % 3 == 0) {
                grouped.append(' ');
            }
            grouped.append(digits.charAt(i));
        }
        return grouped.toString();
    }
}
