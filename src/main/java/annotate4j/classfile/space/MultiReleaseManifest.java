package annotate4j.classfile.space;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.jar.Manifest;

/**
 * Whether the manifest of the entries of a {@link ClassSpace} makes the jar a
 * multi-release jar (JEP 238): the main attribute {@code Multi-Release} of its
 * {@code META-INF/MANIFEST.MF} is {@code true}. The jar writer reports versioned class
 * entries behind a manifest that does not say it, and so does the renaming mechanism
 * when it changes one; both ask here.
 *
 * @author Eugene Savin
 */
public final class MultiReleaseManifest {

    /** Where the manifest of a jar lives. */
    public static final String PATH = "META-INF/MANIFEST.MF";

    private MultiReleaseManifest() {
    }

    /**
     * Whether the manifest of the entries makes the jar a multi-release jar. A jar without
     * a manifest, or with one that cannot be read, does not.
     *
     * @param space the space
     * @return {@code true} when the manifest says {@code Multi-Release: true}
     */
    public static boolean isMultiRelease(ClassSpace space) {
        for (StoredEntry entry : space.entries()) {
            if (!entry.isClassFile() && PATH.equals(entry.outputPath()) && entry.bytes() != null) {
                try {
                    String value = new Manifest(new ByteArrayInputStream(entry.bytes())).getMainAttributes().getValue("Multi-Release");
                    return value != null && Boolean.parseBoolean(value.trim());
                } catch (IOException malformed) {
                    return false;
                }
            }
        }
        return false;
    }

    /**
     * The path of the manifest of the entries for the messages: {@code META-INF/MANIFEST.MF},
     * or {@code (no manifest)} when the entries hold none.
     *
     * @param space the space
     * @return the path of the manifest, or {@code (no manifest)}
     */
    public static String manifestPath(ClassSpace space) {
        for (StoredEntry entry : space.entries()) {
            if (PATH.equals(entry.outputPath())) {
                return PATH;
            }
        }
        return "(no manifest)";
    }
}
