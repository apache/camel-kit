package org.apache.camel.kit.util;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Objects;

/**
 * Runs short-lived external commands with timeout-bound output capture.
 */
public final class ProcessRunner {

    private ProcessRunner() {
        // Utility class
    }

    public static Result run(Duration timeout, String... command) {
        return run(null, timeout, command);
    }

    public static Result run(Path directory, Duration timeout, String... command) {
        return run(directory, timeout, java.util.Map.of(), command);
    }

    public static Result run(
            Path directory, Duration timeout, java.util.Map<String, String> environment, String... command) {
        Objects.requireNonNull(timeout, "timeout");
        Objects.requireNonNull(command, "command");

        Process process = null;
        try {
            if (java.io.File.separatorChar == '\\' && Path.of(command[0]).getNameCount() == 1
                    && !Path.of(command[0]).isAbsolute()) {
                Path file = findOnPath(command[0]);
                if (file != null) {
                    command = command.clone();
                    command[0] = file.toString();
                }
            }
            ProcessBuilder pb = new ProcessBuilder(command);
            pb.environment().putAll(environment);
            if (directory != null) {
                pb.directory(directory.toFile());
            }
            pb.redirectErrorStream(true);

            process = pb.start();
            Process runningProcess = process;
            StringBuffer output = new StringBuffer();
            Thread drainer = new Thread(() -> drain(runningProcess, output));
            drainer.setDaemon(true);
            drainer.start();

            if (!process.waitFor(timeout.toMillis(), java.util.concurrent.TimeUnit.MILLISECONDS)) {
                process.destroyForcibly();
                return new Result(false, -1, output.toString().trim());
            }

            drainer.join(500);
            return new Result(true, process.exitValue(), output.toString().trim());
        } catch (Exception e) {
            if (process != null) {
                process.destroyForcibly();
            }
            return new Result(false, -1, "");
        }
    }

    public static Path findOnPath(String command) {
        boolean windows = java.io.File.separatorChar == '\\';
        var suffixes = windows && !command.contains(".")
                ? java.util.List.of(".exe", ".cmd", ".bat", ".com") : java.util.List.of("");
        for (String entry : System.getenv().getOrDefault("PATH", "").split(java.io.File.pathSeparator, -1)) {
            try {
                Path directory = Path.of(entry);
                for (String suffix : suffixes) {
                    Path candidate = directory.resolve(command + suffix);
                    if (java.nio.file.Files.isRegularFile(candidate)
                            && (windows || java.nio.file.Files.isExecutable(candidate)))
                        return candidate.toAbsolutePath();
                }
            } catch (java.nio.file.InvalidPathException ignored) {
                // An invalid PATH entry does not invalidate the remaining search locations.
            }
        }
        return null;
    }

    private static void drain(Process process, StringBuffer output) {
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
            reader.lines().forEach(line -> output.append(line).append('\n'));
        } catch (java.io.IOException ignored) {
        }
    }

    public record Result(boolean completed, int exitCode, String output) {

        public boolean succeeded() {
            return completed && exitCode == 0;
        }
    }
}
