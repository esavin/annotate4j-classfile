package jdk21;

import static java.util.FormatProcessor.FMT;

/** String templates (JEP 430, first preview in 21).
 *
 * <p>javac 21 compiles a {@code STR} template to the ordinary
 * {@code StringConcatFactory.makeConcatWithConstants} bootstrap; only a processor other than STR,
 * here {@code FMT}, goes through the preview-only bootstrap
 * {@code java/lang/runtime/TemplateRuntime.processStringTemplate}.
 */
public class Templates21 {
    private Templates21() {
    }

    public static String greet(String name, int times) {
        return STR."Hello \{name}, \{times} times";
    }

    public static String padded(int times, String name) {
        return FMT."%04d\{times} \{name}\n";
    }
}
