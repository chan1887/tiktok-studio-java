package tiktoktool;

import java.io.IOException;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * Abstraction over external process execution to support both real OS processes
 * and deterministic offline unit tests.
 */
public interface ProcessExecutor {

    /**
     * Result of checking whether a required CLI tool is installed and runnable.
     */
    final class ToolStatus {
        private final boolean available;
        private final String versionText;
        private final String errorMessage;

        public ToolStatus(boolean available, String versionText, String errorMessage) {
            this.available = available;
            this.versionText = versionText == null ? "" : versionText.trim();
            this.errorMessage = errorMessage == null ? "" : errorMessage.trim();
        }

        public boolean isAvailable() {
            return available;
        }

        public String getVersionText() {
            return versionText;
        }

        public String getErrorMessage() {
            return errorMessage;
        }

        @Override
        public String toString() {
            return "ToolStatus{"
                    + "available=" + available
                    + ", versionText='" + versionText + '\''
                    + ", errorMessage='" + errorMessage + '\''
                    + '}';
        }
    }

    /**
     * Result of executing an external process.
     */
    final class ProcessResult {
        private final int exitCode;
        private final boolean cancelled;

        public ProcessResult(int exitCode, boolean cancelled) {
            this.exitCode = exitCode;
            this.cancelled = cancelled;
        }

        public int getExitCode() {
            return exitCode;
        }

        public boolean isCancelled() {
            return cancelled;
        }

        @Override
        public String toString() {
            return "ProcessResult{"
                    + "exitCode=" + exitCode
                    + ", cancelled=" + cancelled
                    + '}';
        }
    }

    /**
     * Checks whether the specified executable (e.g., "yt-dlp", "ffmpeg") is available in PATH.
     */
    ToolStatus checkExecutable(String executable);

    /**
     * Executes a command while draining stdout and stderr concurrently on separate threads using UTF-8.
     */
    ProcessResult executeSplit(
            List<String> command,
            Consumer<String> stdoutLineConsumer,
            Consumer<String> stderrLineConsumer,
            BooleanSupplier cancelled) throws IOException, InterruptedException;

    /**
     * Executes a command with stderr merged into stdout and read using UTF-8.
     */
    ProcessResult executeMerged(
            List<String> command,
            Consumer<String> outputLineConsumer,
            BooleanSupplier cancelled) throws IOException, InterruptedException;

    /**
     * Immediately terminates any currently active processes started by this executor.
     */
    default void cancelActiveProcesses() {
    }
}
