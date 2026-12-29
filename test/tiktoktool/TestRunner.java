package tiktoktool;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Zero-dependency Java 11+ test runner and assertion helpers.
 */
public final class TestRunner {

    @FunctionalInterface
    public interface ThrowingRunnable {
        void run() throws Exception;
    }

    public static final class TestCase {
        private final String name;
        private final ThrowingRunnable body;

        public TestCase(String name, ThrowingRunnable body) {
            this.name = name;
            this.body = body;
        }

        public String getName() {
            return name;
        }

        public ThrowingRunnable getBody() {
            return body;
        }
    }

    private TestRunner() {
    }

    public static TestCase test(String name, ThrowingRunnable body) {
        return new TestCase(name, body);
    }

    public static void fail(String message) {
        throw new AssertionError(message);
    }

    public static void assertTrue(boolean condition, String message) {
        if (!condition) {
            fail(message);
        }
    }

    public static void assertFalse(boolean condition, String message) {
        if (condition) {
            fail(message);
        }
    }

    public static void assertNull(Object actual, String message) {
        if (actual != null) {
            fail(message + " (expected null, got: " + actual + ")");
        }
    }

    public static void assertNotNull(Object actual, String message) {
        if (actual == null) {
            fail(message + " (expected non-null)");
        }
    }

    public static void assertEquals(Object expected, Object actual, String message) {
        if (!Objects.equals(expected, actual)) {
            fail(message + " (expected: <" + expected + ">, actual: <" + actual + ">)");
        }
    }

    public static void assertDoubleEquals(double expected, double actual, double delta, String message) {
        if (Double.isNaN(expected) && Double.isNaN(actual)) {
            return;
        }
        if (Double.isNaN(actual) || Math.abs(expected - actual) > delta) {
            fail(message + " (expected: <" + expected + ">, actual: <" + actual + ">, delta: " + delta + ")");
        }
    }

    public static <T extends Throwable> T assertThrows(Class<T> expectedType, ThrowingRunnable runnable, String message) {
        try {
            runnable.run();
        } catch (Throwable ex) {
            if (expectedType.isInstance(ex)) {
                return expectedType.cast(ex);
            }
            fail(message + " (expected " + expectedType.getName() + ", got " + ex.getClass().getName() + ": " + ex.getMessage() + ")");
        }
        fail(message + " (expected " + expectedType.getName() + " to be thrown, but nothing was thrown)");
        return null;
    }

    public static void main(String[] args) {
        List<TestCase> allSuites = new ArrayList<>();
        addSuite(allSuites, "MetadataAndJsonTest", MetadataAndJsonTest.tests());
        addSuite(allSuites, "CommandAndFilterTest", CommandAndFilterTest.tests());
        addSuite(allSuites, "ControllerAndUiTest", ControllerAndUiTest.tests());

        int passed = 0;
        int failed = 0;

        for (TestCase tc : allSuites) {
            try {
                tc.getBody().run();
                passed++;
                System.out.println("[PASS] " + tc.getName());
            } catch (Throwable ex) {
                failed++;
                System.err.println("[FAIL] " + tc.getName() + " -> " + ex.getMessage());
                ex.printStackTrace(System.err);
            }
        }

        int total = passed + failed;
        System.out.println();
        System.out.println("Test Summary: " + passed + "/" + total + " passed, " + failed + " failed.");
        System.exit(failed == 0 ? 0 : 1);
    }

    private static void addSuite(List<TestCase> target, String suiteName, List<TestCase> cases) {
        for (TestCase tc : cases) {
            target.add(new TestCase(suiteName + "." + tc.getName(), tc.getBody()));
        }
    }
}
