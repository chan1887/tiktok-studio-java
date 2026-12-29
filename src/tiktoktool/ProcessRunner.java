package tiktoktool;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.CodeSource;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * ProcessBuilder-backed ProcessExecutor with UTF-8 decoding, concurrent stdout/stderr draining,
 * and immediate process termination on cancellation.
 */
public class ProcessRunner implements ProcessExecutor {

    private static final long TOOL_CHECK_TIMEOUT_SECONDS = 5L;
    private static final long CANCEL_POLL_INTERVAL_MS = 80L;

    private final Map<Process, AtomicBoolean> activeProcesses = new ConcurrentHashMap<>();

    /**
     * Resolves a bare executable name (e.g. "ffmpeg", "yt-dlp") against bundled local bin folders
     * next to the JAR or current working directory before falling back to system PATH.
     */
    public static String resolveExecutable(String executable) {
        return resolveExecutable(executable, findLocalSearchDirectories());
    }

    static String resolveExecutable(String executable, List<Path> searchDirs) {
        if (executable == null) {
            return "";
        }
        String exe = executable.trim();
        if (exe.isEmpty() || exe.contains("/") || exe.contains("\\")) {
            return exe;
        }
        boolean isWindows = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
        List<String> candidateNames = new ArrayList<>();
        if (isWindows && !exe.toLowerCase(Locale.ROOT).endsWith(".exe")) {
            candidateNames.add(exe + ".exe");
        }
        candidateNames.add(exe);

        if (searchDirs != null) {
            for (Path dir : searchDirs) {
                if (dir == null || !Files.isDirectory(dir)) {
                    continue;
                }
                for (String name : candidateNames) {
                    Path candidate = dir.resolve(name);
                    if (Files.isRegularFile(candidate)) {
                        return candidate.toAbsolutePath().normalize().toString();
                    }
                }
            }
        }
        return exe;
    }

    static List<Path> findLocalSearchDirectories() {
        Set<Path> dirs = new LinkedHashSet<>();
        Path appDir = detectAppDirectory();
        if (appDir != null) {
            dirs.add(appDir.resolve("bin"));
            dirs.add(appDir);
        }
        Path cwd = Paths.get("").toAbsolutePath().normalize();
        dirs.add(cwd.resolve("bin"));
        dirs.add(cwd);
        return new ArrayList<>(dirs);
    }

    private static Path detectAppDirectory() {
        try {
            CodeSource cs = ProcessRunner.class.getProtectionDomain().getCodeSource();
            if (cs != null && cs.getLocation() != null) {
                URI uri = cs.getLocation().toURI();
                Path loc = Paths.get(uri).toAbsolutePath().normalize();
                if (Files.isRegularFile(loc)) {
                    return loc.getParent();
                }
                return loc;
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    static void prependLocalBinToPath(ProcessBuilder pb) {
        List<String> existingDirs = new ArrayList<>();
        for (Path dir : findLocalSearchDirectories()) {
            if (dir != null && Files.isDirectory(dir)) {
                String name = dir.getFileName() != null ? dir.getFileName().toString() : "";
                if ("bin".equalsIgnoreCase(name)) {
                    existingDirs.add(dir.toAbsolutePath().normalize().toString());
                }
            }
        }
        if (existingDirs.isEmpty()) {
            return;
        }
        Map<String, String> env = pb.environment();
        String pathKey = "PATH";
        for (String key : env.keySet()) {
            if ("PATH".equalsIgnoreCase(key)) {
                pathKey = key;
                break;
            }
        }
        String prefix = String.join(File.pathSeparator, existingDirs);
        String current = env.get(pathKey);
        if (current == null || current.isEmpty()) {
            env.put(pathKey, prefix);
        } else {
            env.put(pathKey, prefix + File.pathSeparator + current);
        }
    }

    @Override
    public ToolStatus checkExecutable(String executable) {
        if (executable == null || executable.trim().isEmpty()) {
            return new ToolStatus(false, "", "Executable name must not be blank.");
        }
        String exe = resolveExecutable(executable.trim());
        String lower = exe.toLowerCase(Locale.ROOT);
        String versionFlag = (lower.equals("ffmpeg") || lower.equals("ffprobe")
                || lower.endsWith("\\ffmpeg.exe") || lower.endsWith("/ffmpeg")
                || lower.endsWith("\\ffprobe.exe") || lower.endsWith("/ffprobe"))
                ? "-version"
                : "--version";

        Process process = null;
        try {
            ProcessBuilder pb = new ProcessBuilder(exe, versionFlag);
            prependLocalBinToPath(pb);
            pb.redirectErrorStream(true);
            process = pb.start();
            activeProcesses.put(process, new AtomicBoolean(false));

            final List<String> lines = new ArrayList<>();
            final Process procRef = process;
            Thread readerThread = new Thread(new Runnable() {
                @Override
                public void run() {
                    drainStream(procRef.getInputStream(), new Consumer<String>() {
                        @Override
                        public void accept(String line) {
                            synchronized (lines) {
                                if (lines.size() < 20) {
                                    lines.add(line);
                                }
                            }
                        }
                    });
                }
            }, "tool-check-" + exe);
            readerThread.setDaemon(true);
            readerThread.start();

            boolean finished = process.waitFor(TOOL_CHECK_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            if (!finished) {
                terminateProcess(process);
                readerThread.join(500L);
                return new ToolStatus(false, "", exe + " version check timed out.");
            }

            readerThread.join(1000L);
            int exitCode = process.exitValue();
            String firstLine = "";
            synchronized (lines) {
                for (String line : lines) {
                    if (line != null && !line.trim().isEmpty()) {
                        firstLine = line.trim();
                        break;
                    }
                }
            }

            if (exitCode == 0) {
                return new ToolStatus(true, firstLine.isEmpty() ? "Available" : firstLine, "");
            }
            return new ToolStatus(false, "",
                    firstLine.isEmpty()
                            ? exe + " exited with code " + exitCode
                            : firstLine);
        } catch (IOException ex) {
            return new ToolStatus(false, "",
                    exe + " was not found in PATH (" + ex.getMessage() + ")");
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            if (process != null) {
                terminateProcess(process);
            }
            return new ToolStatus(false, "", exe + " check interrupted.");
        } finally {
            if (process != null) {
                activeProcesses.remove(process);
            }
        }
    }

    @Override
    public ProcessResult executeSplit(
            List<String> command,
            Consumer<String> stdoutLineConsumer,
            Consumer<String> stderrLineConsumer,
            BooleanSupplier cancelled) throws IOException, InterruptedException {
        return executeInternal(command, false, stdoutLineConsumer, stderrLineConsumer, cancelled);
    }

    @Override
    public ProcessResult executeMerged(
            List<String> command,
            Consumer<String> outputLineConsumer,
            BooleanSupplier cancelled) throws IOException, InterruptedException {
        return executeInternal(command, true, outputLineConsumer, null, cancelled);
    }

    @Override
    public void cancelActiveProcesses() {
        for (Map.Entry<Process, AtomicBoolean> entry : activeProcesses.entrySet()) {
            entry.getValue().set(true);
            terminateProcess(entry.getKey());
        }
    }

    private ProcessResult executeInternal(
            List<String> command,
            boolean mergeErrorStream,
            Consumer<String> stdoutLineConsumer,
            Consumer<String> stderrLineConsumer,
            BooleanSupplier cancelled) throws IOException, InterruptedException {
        if (command == null || command.isEmpty()) {
            throw new IllegalArgumentException("command must not be null or empty.");
        }
        if (isCancelled(cancelled)) {
            return new ProcessResult(-1, true);
        }

        List<String> resolvedCommand = new ArrayList<>(command);
        resolvedCommand.set(0, resolveExecutable(resolvedCommand.get(0)));

        ProcessBuilder pb = new ProcessBuilder(resolvedCommand);
        prependLocalBinToPath(pb);
        pb.redirectErrorStream(mergeErrorStream);

        final Process process = pb.start();
        final AtomicBoolean cancelFlag = new AtomicBoolean(false);
        activeProcesses.put(process, cancelFlag);
        Thread stdoutThread = startReaderThread(
                process.getInputStream(),
                stdoutLineConsumer,
                "proc-stdout-" + command.get(0));
        Thread stderrThread = mergeErrorStream
                ? null
                : startReaderThread(
                        process.getErrorStream(),
                        stderrLineConsumer,
                        "proc-stderr-" + command.get(0));

        try {
            while (true) {
                if (isCancelled(cancelled)) {
                    cancelFlag.set(true);
                    terminateProcess(process);
                    break;
                }
                if (process.waitFor(CANCEL_POLL_INTERVAL_MS, TimeUnit.MILLISECONDS)) {
                    break;
                }
            }

            if (cancelFlag.get() || isCancelled(cancelled)) {
                cancelFlag.set(true);
                terminateProcess(process);
                joinQuietly(stdoutThread, 1000L);
                if (stderrThread != null) {
                    joinQuietly(stderrThread, 1000L);
                }
                int exitCode = safeExitValue(process);
                return new ProcessResult(exitCode, true);
            }

            stdoutThread.join(2000L);
            if (stderrThread != null) {
                stderrThread.join(2000L);
            }
            int exitCode = process.exitValue();
            return new ProcessResult(exitCode, false);
        } catch (InterruptedException ex) {
            cancelFlag.set(true);
            terminateProcess(process);
            Thread.currentThread().interrupt();
            throw ex;
        } finally {
            activeProcesses.remove(process);
        }
    }

    private static Thread startReaderThread(
            final InputStream stream,
            final Consumer<String> consumer,
            String threadName) {
        Thread thread = new Thread(new Runnable() {
            @Override
            public void run() {
                drainStream(stream, consumer);
            }
        }, threadName);
        thread.setDaemon(true);
        thread.start();
        return thread;
    }

    private static void drainStream(InputStream stream, Consumer<String> consumer) {
        if (stream == null) {
            return;
        }
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (consumer != null) {
                    consumer.accept(line);
                }
            }
        } catch (IOException ignored) {
            // Stream closed due to process termination or completion.
        }
    }

    private static boolean isCancelled(BooleanSupplier cancelled) {
        return cancelled != null && cancelled.getAsBoolean();
    }

    private static void terminateProcess(Process process) {
        if (process == null) {
            return;
        }
        try {
            process.destroy();
        } catch (Exception ignored) {
        }
        try {
            process.destroyForcibly();
        } catch (Exception ignored) {
        }
        closeQuietly(process.getInputStream());
        closeQuietly(process.getErrorStream());
        closeQuietly(process.getOutputStream());
    }

    private static void closeQuietly(java.io.Closeable closeable) {
        if (closeable != null) {
            try {
                closeable.close();
            } catch (IOException ignored) {
            }
        }
    }

    private static void joinQuietly(Thread thread, long timeoutMs) {
        if (thread == null) {
            return;
        }
        try {
            thread.join(timeoutMs);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }

    private static int safeExitValue(Process process) {
        try {
            return process.exitValue();
        } catch (IllegalThreadStateException ex) {
            return -1;
        }
    }
}
