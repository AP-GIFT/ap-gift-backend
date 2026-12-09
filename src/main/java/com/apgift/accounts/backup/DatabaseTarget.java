package com.apgift.accounts.backup;

import java.net.URI;
import java.util.Arrays;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Connection details for pg_dump / pg_restore, derived from the JDBC URL. The password is
 * passed to the tools through the PGPASSWORD environment variable, never on the command line.
 */
record DatabaseTarget(String host, int port, String database, String sslMode, String username, String password) {

    static DatabaseTarget fromJdbc(String jdbcUrl, String username, String password) {
        if (jdbcUrl == null || !jdbcUrl.startsWith("jdbc:postgresql://")) {
            throw new IllegalStateException("Backups need a jdbc:postgresql:// database URL");
        }
        URI uri = URI.create(jdbcUrl.substring("jdbc:".length()));
        if (uri.getHost() == null) {
            throw new IllegalStateException("Backups support a single database host only");
        }
        String db = uri.getPath() == null ? "" : uri.getPath().replaceFirst("^/", "");
        Map<String, String> params = uri.getQuery() == null ? Map.of()
                : Arrays.stream(uri.getQuery().split("&")).map(p -> p.split("=", 2)).filter(p -> p.length == 2)
                        .collect(Collectors.toMap(p -> p[0], p -> p[1], (a, b) -> b));
        return new DatabaseTarget(uri.getHost(), uri.getPort() > 0 ? uri.getPort() : 5432, db,
                params.getOrDefault("sslmode", "prefer"), username, password);
    }

    /** libpq connection string without credentials, for --dbname. */
    String connectionUri() {
        return "postgresql://" + host + ":" + port + "/" + database + "?sslmode=" + sslMode;
    }

    @Override
    public String toString() {
        return "DatabaseTarget[" + host + ":" + port + "/" + database + "]";
    }
}
