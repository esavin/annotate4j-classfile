package annotate4j.classfile.tests.corpus;

import annotate4j.classfile.link.Linker;
import annotate4j.classfile.link.Resolution;
import annotate4j.classfile.space.ClassFileEntry;
import annotate4j.classfile.space.ClassSpace;
import org.testng.Assert;
import org.testng.annotations.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/**
 * One {@link Linker} serves concurrent requests (plan
 * {@code core-loader-performance-plan.md}, task C.0): the test classes of the suite run in
 * parallel and share one linker per space through {@link LinkerSpaces}, and a tool may ask
 * one linker from several threads. The caches of the linker and of its {@code Resolver}
 * must be safe for concurrent writes, and every answer must equal the one of a
 * single-threaded run.
 * <p>
 * A fresh linker is created for every round — {@code Linker.resolutions} caches per entry,
 * so only a cold linker exercises the lookup caches while the requests run — and four
 * threads ask it for every file of the space in their own order (forward, reverse and two
 * coprime strides), released together by one barrier.
 *
 * @author Eugene Savin
 */
public class ResolverConcurrencyTest {

    private static final int THREADS = 4;
    private static final int ROUNDS = 12;
    private static final int TIMEOUT_SECONDS = 60;

    @Test(dependsOnGroups = "focused", ignoreMissingDependencies = true, timeOut = 180000)
    public void testFourThreadsResolveEveryFileOfASpaceLikeASequentialRun() throws Exception {
        // the injection warnings of core (plan task 5.2) would take longer than the lookups themselves
        try (LoaderWarnings ignored = LoaderWarnings.silence()) {
            ClassSpace space = LinkerSpaces.of("snakeyaml-2.3");
            Linker sequential = new Linker(space);
            List<ClassFileEntry> entries = sequential.files();
            Assert.assertFalse(entries.isEmpty(), "the space holds class files");

            // the reference: one thread, every file of a fresh linker once
            Map<ClassFileEntry, List<String>> expected = new LinkedHashMap<ClassFileEntry, List<String>>();
            for (ClassFileEntry entry : entries) {
                expected.put(entry, render(sequential.resolutions(entry)));
            }

            for (int round = 0; round < ROUNDS; round++) {
                checkRound(space, entries, expected, round);
            }
        }
    }

    private static void checkRound(ClassSpace space, List<ClassFileEntry> entries,
                                   Map<ClassFileEntry, List<String>> expected, int round) throws Exception {
        // ClassSpace.linker() keeps the linker of the stamp: a new Linker has empty caches
        Linker linker = new Linker(space);
        int size = entries.size();
        int[] strides = {1, 1, coprimeStride(size, 3), coprimeStride(size, 5)};
        ExecutorService pool = Executors.newFixedThreadPool(THREADS);
        CyclicBarrier start = new CyclicBarrier(THREADS);
        List<Future<List<String>>> futures = new ArrayList<Future<List<String>>>();
        try {
            for (int t = 0; t < THREADS; t++) {
                int thread = t;
                futures.add(pool.submit(() -> {
                    List<String> failures = new ArrayList<String>();
                    try {
                        start.await(TIMEOUT_SECONDS, TimeUnit.SECONDS);
                        for (int step = 0; step < size; step++) {
                            int index = thread == 1 ? size - 1 - step
                                    : (int) (((long) step * strides[thread] + (thread == 3 ? size / 2 : 0)) % size);
                            ClassFileEntry entry = entries.get(index);
                            List<String> actual = render(linker.resolutions(entry));
                            List<String> wanted = expected.get(entry);
                            if (!actual.equals(wanted)) {
                                failures.add("thread " + thread + " of round " + round + ": " + entry.location()
                                        + " resolved differently: " + firstDifference(wanted, actual));
                                break;
                            }
                        }
                    } catch (Throwable e) {
                        failures.add("thread " + thread + " of round " + round + " failed with " + describe(e));
                    }
                    return failures;
                }));
            }
            List<String> failures = new ArrayList<String>();
            for (Future<List<String>> future : futures) {
                failures.addAll(future.get(TIMEOUT_SECONDS, TimeUnit.SECONDS));
            }
            Assert.assertTrue(failures.isEmpty(), "concurrent resolution of round " + round + ":\n"
                    + String.join("\n", failures));
        } finally {
            pool.shutdownNow();
            pool.awaitTermination(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        }
    }

    /** An odd stride from {@code start} that visits every index of {@code [0, size)} exactly once. */
    private static int coprimeStride(int size, int start) {
        int stride = start;
        while (gcd(stride, size) != 1) {
            stride += 2;
        }
        return stride;
    }

    private static int gcd(int a, int b) {
        return b == 0 ? a : gcd(b, a % b);
    }

    /**
     * The resolutions as plain text: {@link Resolution#equals} compares the {@code RuntimeView}
     * by identity, and every linker builds its own views over the space.
     */
    private static List<String> render(List<Resolution> resolutions) {
        List<String> rendered = new ArrayList<String>(resolutions.size());
        for (Resolution r : resolutions) {
            rendered.add("view " + r.view().runtimeVersion() + " pool #" + r.poolIndex() + " " + r.kind() + " "
                    + r.member() + " origin=" + r.origin() + " status=" + r.status()
                    + " targets=" + r.targets() + " reason=" + r.reason());
        }
        return rendered;
    }

    /** The index of the first differing resolution, or of the different lengths. */
    private static String firstDifference(List<String> expected, List<String> actual) {
        int common = Math.min(expected.size(), actual.size());
        for (int i = 0; i < common; i++) {
            if (!expected.get(i).equals(actual.get(i))) {
                return "at resolution " + i + " expected <" + expected.get(i) + "> but got <" + actual.get(i) + ">";
            }
        }
        return "expected " + expected.size() + " resolutions, got " + actual.size();
    }

    /** The exception and its first frames, so the failure names the cache that threw. */
    private static String describe(Throwable e) {
        StringBuilder text = new StringBuilder(e.getClass().getName());
        if (e.getMessage() != null) {
            text.append(": ").append(e.getMessage());
        }
        StackTraceElement[] trace = e.getStackTrace();
        for (int i = 0; i < Math.min(4, trace.length); i++) {
            text.append("\n    at ").append(trace[i]);
        }
        return text.toString();
    }
}
