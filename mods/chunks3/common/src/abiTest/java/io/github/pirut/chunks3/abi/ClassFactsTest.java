package io.github.pirut.chunks3.abi;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import org.junit.jupiter.api.Test;

/** The class-file reader the rest of the ABI tests stand on, checked on classes whose contents are known. */
class ClassFactsTest {
    private static ClassFacts read(Class<?> type) throws IOException {
        try (InputStream in = type.getResourceAsStream("/" + type.getName().replace('.', '/') + ".class")) {
            assertNotNull(in, type.getName());
            return ClassFacts.read(in.readAllBytes());
        }
    }

    @Test
    void readsMembersAndModifiers() throws IOException {
        ClassFacts sample = read(Sample.class);
        assertEquals("io/github/pirut/chunks3/abi/ClassFactsTest$Sample", sample.name);
        assertEquals("java/lang/Object", sample.superName);
        ClassFacts.Member hidden = sample.field("hidden");
        assertEquals("Ljava/util/List;", hidden.desc());
        assertEquals(ClassFacts.PRIVATE | ClassFacts.STATIC | ClassFacts.FINAL, hidden.access());
        assertEquals(List.of("(IJ)J"), sample.methodsNamed("mixed").stream().map(ClassFacts.Member::desc).toList());
        assertEquals(1000, sample.intConstants.get("LIMIT"));
        // A private nested class is package-private in its own header and private in the table of the class nested in.
        assertEquals(ClassFacts.PRIVATE | ClassFacts.STATIC | ClassFacts.FINAL, read(Sample.class).declaredAccess() & (ClassFacts.PRIVATE | ClassFacts.STATIC | ClassFacts.FINAL));
    }

    /** Calls after switches, long and double constants are found only if every instruction before them was measured right. */
    @Test
    void findsEveryCallThroughAwkwardInstructions() throws IOException {
        ClassFacts sample = read(Sample.class);
        for (String method : List.of("dense", "sparse", "strings", "mixed")) {
            List<ClassFacts.Call> calls = sample.calls.entrySet().stream().filter(e -> e.getKey().startsWith(method + "(")).findFirst().orElseThrow().getValue();
            assertTrue(calls.stream().allMatch(c -> c.owner().startsWith("java/")), method + " read a call that is not there: " + calls);
            assertTrue(calls.contains(new ClassFacts.Call("java/lang/Integer", "reverse", "(I)I"))
                    || calls.contains(new ClassFacts.Call("java/util/Objects", "toString", "(Ljava/lang/Object;)Ljava/lang/String;"))
                    || calls.contains(new ClassFacts.Call("java/lang/Long", "reverse", "(J)J")), method + " lost its last call: " + calls);
        }
        List<ClassFacts.Call> dense = sample.calls.get("dense(I)I");
        assertTrue(dense.contains(new ClassFacts.Call("java/lang/Math", "abs", "(I)I")), dense.toString());
        assertTrue(dense.contains(new ClassFacts.Call("java/lang/Math", "max", "(II)I")), dense.toString());
        assertEquals(new ClassFacts.Call("java/lang/Integer", "reverse", "(I)I"), dense.get(dense.size() - 1));
        List<ClassFacts.Call> sparse = sample.calls.get("sparse(I)I");
        assertEquals(new ClassFacts.Call("java/lang/Integer", "reverse", "(I)I"), sparse.get(sparse.size() - 1));
        List<ClassFacts.Call> strings = sample.calls.get("strings(Ljava/lang/String;)Ljava/lang/String;");
        assertEquals(new ClassFacts.Call("java/util/Objects", "toString", "(Ljava/lang/Object;)Ljava/lang/String;"), strings.get(strings.size() - 1));
        List<ClassFacts.Call> mixed = sample.calls.get("mixed(IJ)J");
        assertEquals(new ClassFacts.Call("java/lang/Long", "reverse", "(J)J"), mixed.get(mixed.size() - 1));
        assertTrue(mixed.contains(new ClassFacts.Call("java/util/List", "get", "(I)Ljava/lang/Object;")), mixed.toString());
    }

    @Test
    void readsTheJdkToo() throws IOException {
        try (InputStream in = Object.class.getResourceAsStream("/java/util/concurrent/CompletableFuture.class")) {
            assertNotNull(in);
            ClassFacts future = ClassFacts.read(in.readAllBytes());
            assertEquals(List.of("(JLjava/util/concurrent/TimeUnit;)Ljava/lang/Object;"), future.methodsNamed("get").stream()
                    .map(ClassFacts.Member::desc).filter(d -> d.startsWith("(J")).toList());
        }
    }

    /** What the reader is run on. Not production code: only its bytes matter. */
    @SuppressWarnings({"unused", "StatementWithEmptyBody"})
    private static final class Sample {
        static final int LIMIT = 1000;
        private static final List<String> hidden = List.of();

        static int dense(int k) {
            switch (k) {
                case 1: return Math.abs(k);
                case 2: return Math.max(k, 3);
                case 3: k += 4;
                case 4: k += Integer.signum(k); break;
                default: k = (int) Long.numberOfTrailingZeros(5L);
            }
            return Integer.reverse(k);
        }

        static int sparse(int k) {
            switch (k) {
                case 1: return Math.abs(k);
                case 1000: return Math.min(k, 2);
                case 99999: return Integer.bitCount(k);
                default: break;
            }
            return Integer.reverse(k);
        }

        static String strings(String s) {
            switch (s) {
                case "a": return String.valueOf(1.5d);
                case "bb": return String.valueOf(2L);
                default: break;
            }
            return java.util.Objects.toString(s);
        }

        static long mixed(int a, long b) {
            double d = 3.25d;
            long wide = b + 4_000_000_000L;
            for (int i = 0; i < 300; i++) a += (int) d;
            List<Object> list = List.of(a);
            Object got = list.get(0);
            return Long.reverse(wide + (got == null ? 0 : 1));
        }
    }
}
