package com.apgift.accounts.backup;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.springframework.stereotype.Component;

/** Runs pg_dump / pg_restore as child processes with a time limit; never through a shell. */
@Component
class PostgresTools {

    private final BackupProperties properties;
    private volatile String cachedVersion;

    PostgresTools(BackupProperties properties) {
        this.properties = properties;
    }

    /** "pg_dump (PostgreSQL) 16.4", or null when the tool cannot be run. */
    String dumpVersion() {
        String version = cachedVersion;
        if (version == null) {
            try {
                Result result = run(List.of(properties.pgDumpPath(), "--version"), Map.of(), Duration.ofSeconds(20));
                version = result.exitCode() == 0 ? result.output().trim() : "";
            } catch (IOException ex) {
                version = "";
            }
            cachedVersion = version;
        }
        return version.isEmpty() ? null : version;
    }

    Result dump(DatabaseTarget target, Path file) throws IOException {
        List<String> command = new ArrayList<>(List.of(properties.pgDumpPath(), "--format=custom", "--no-owner",
                "--no-privileges", "--exclude-table=public.backup_records", "--exclude-table=public.audit_events",
                "--file=" + file.toAbsolutePath(), "--dbname=" + target.connectionUri()));
        return run(command, env(target), properties.timeout());
    }

    Result restore(DatabaseTarget target, Path file) throws IOException {
        List<String> command = List.of(properties.pgRestorePath(), "--clean", "--if-exists", "--no-owner",
                "--no-privileges", "--single-transaction", "--exit-on-error", "--dbname=" + target.connectionUri(),
                file.toAbsolutePath().toString());
        return run(command, env(target), properties.timeout());
    }

    private static Map<String, String> env(DatabaseTarget target) {
        return Map.of("PGUSER", target.username() == null ? "" : target.username(),
                "PGPASSWORD", target.password() == null ? "" : target.password(),
                "PGCONNECT_TIMEOUT", "15");
    }

    private static Result run(List<String> command, Map<String, String> env, Duration timeout) throws IOException {
        ProcessBuilder builder = new ProcessBuilder(command).redirectErrorStream(true);
        builder.environment().putAll(env);
        Process process = builder.start();
        try (InputStream out = process.getInputStream()) {
            // Read in the background so a full pipe cannot block the child process.
            StringBuilder captured = new StringBuilder();
            Thread reader = Thread.ofVirtual().start(() -> {
                try {
                    byte[] bytes = out.readAllBytes();
                    synchronized (captured) {
                        captured.append(new String(bytes, StandardCharsets.UTF_8));
                    }
                } catch (IOException ignored) {
                    // process ended
                }
            });
            boolean finished = process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS);
            if (!finished) {
                process.destroyForcibly();
                return new Result(-1, "Timed out after " + timeout.toMinutes() + " minutes");
            }
            reader.join(5000);
            synchronized (captured) {
                return new Result(process.exitValue(), captured.toString());
            }
        } catch (InterruptedException ex) {
            process.destroyForcibly();
            Thread.currentThread().interrupt();
            return new Result(-1, "Interrupted");
        }
    }

    record Result(int exitCode, String output) {

        /** Last lines of the tool output, without anything that looks like a password. */
        String safeSummary() {
            String text = output == null ? "" : output.replaceAll("(?i)password[^\\n]*", "password ***");
            text = text.strip();
            return text.length() > 280 ? text.substring(text.length() - 280) : text;
        }
    }
}
