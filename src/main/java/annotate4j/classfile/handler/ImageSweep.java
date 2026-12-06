package annotate4j.classfile.handler;

import java.io.IOException;
import java.io.PrintStream;

/**
 * Round-trip sweep over every class file of a source — the acceptance run of the plan "all
 * class file versions". Each class file is read with {@link annotate4j.classfile.ClassFileDescriptor},
 * exactly as a user of the library reads it, written back and compared byte by byte; with
 * {@code --ops} the instruction representation of every {@code Code} attribute is checked as
 * well (plan task 0.2, {@link InstructionCheck}).
 * <pre>
 * java -Xss16m -cp target/classes:&lt;core.jar&gt; annotate4j.classfile.handler.ImageSweep [--ops] [--save-failures &lt;zip&gt;] &lt;source&gt;
 *   &lt;source&gt; :  jrt:/            the whole image of the running JDK
 *                 jrt:/&lt;module&gt;    one module
 *                 a directory      searched recursively for *.class
 *                 a .class file, a .jar or a .zip file
 *   --ops              also run the instruction representation check
 *   --save-failures F  write the class files that failed the round trip into the zip file F
 * </pre>
 * A failing class file never stops the sweep: the failure is caught and classified as a read
 * error, a write error or a written file that differs, with the exception and its message.
 * The summary on stdout ends with {@code RESULT: OK} or {@code RESULT: FAILURES=<n>}; the exit
 * code is 0 or 1, and 2 for a bad command line. The sweep is single threaded.
 *
 * @author Eugene Savin
 */
public class ImageSweep {

    public static void main(String[] args) {
        int exitCode;
        try {
            exitCode = new ImageSweep().run(args, System.out);
        } catch (IllegalArgumentException e) {
            System.err.println("ImageSweep: " + e.getMessage());
            exitCode = 2;
        } catch (IOException e) {
            System.err.println("ImageSweep: " + e);
            exitCode = 2;
        }
        System.exit(exitCode);
    }

    /**
     * Sweeps the source named on the command line and prints the summary.
     *
     * @param args the command line without the program name
     * @param out  where the summary goes
     * @return the exit code: 0 when everything is fine, 1 when there are failures
     * @throws IllegalArgumentException when the command line or the source is not usable
     */
    public int run(String[] args, PrintStream out) throws IOException {
        throw new UnsupportedOperationException("ImageSweep is not implemented yet");
    }

    /** The kind of a failure: the classes of its chain of causes and the message of its root cause, without its numbers. */
    static String kindOf(Throwable failure) {
        throw new UnsupportedOperationException("ImageSweep is not implemented yet");
    }

    /** The message on one line, cut to a fixed length. */
    static String normalize(String message) {
        throw new UnsupportedOperationException("ImageSweep is not implemented yet");
    }

    /** The lengths of the written and the read bytes and the offset where they part. */
    static String difference(byte[] written, byte[] bytes) {
        throw new UnsupportedOperationException("ImageSweep is not implemented yet");
    }

    static int firstDifference(byte[] first, byte[] second) {
        throw new UnsupportedOperationException("ImageSweep is not implemented yet");
    }
}
