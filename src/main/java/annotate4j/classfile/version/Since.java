package annotate4j.classfile.version;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import static java.lang.annotation.ElementType.TYPE;

/**
 * The version of the class file format that first defined a structure of the model: the
 * version the tables of the JVM specification give for every constant (table 4.4-B),
 * attribute (table 4.7-B) and instruction that appeared after the first format, 45.3. The
 * classes of the model carry it, for example {@code @Since(major = 60)} on the {@code Record}
 * attribute; the validator reads it from the class of each loaded object and compares it
 * with the version of the file ({@link ClassFileVersion#defines}). Nothing that exists since
 * 45.3 is marked, and neither is a nested structure — {@code Requires},
 * {@code RecordComponentInfo}, {@code Path} and the others never occur without their
 * parent, whose version is theirs.
 * <p>
 * {@code SinceTablesTest} pins the placement to the tables of the specification.
 *
 * @author Eugene Savin
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(TYPE)
public @interface Since {

    /**
     * The major version that first defined the structure.
     *
     * @return the {@code major_version} of that version
     */
    int major();

    /**
     * The minor version that first defined the structure.
     *
     * @return the {@code minor_version} of that version
     */
    int minor() default 0;
}
