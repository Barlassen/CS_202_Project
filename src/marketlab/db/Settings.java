package marketlab.db;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/** Where the database is. The password is kept separately and never written to disk. */
public record Settings(String host, int port, String database, String user) {

    private static final Settings DEFAULTS = new Settings("localhost", 5432, "marketlab", "postgres");

    public static Settings load(Path file) {
        Properties p = new Properties();
        if (Files.isRegularFile(file)) {
            try (Reader in = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                p.load(in);
            } catch (IOException e) {
                return DEFAULTS;
            }
        }
        int port;
        try {
            port = Integer.parseInt(p.getProperty("port", "").trim());
        } catch (NumberFormatException e) {
            port = DEFAULTS.port;
        }
        return new Settings(
                p.getProperty("host", DEFAULTS.host).trim(), port,
                p.getProperty("database", DEFAULTS.database).trim(),
                p.getProperty("user", DEFAULTS.user).trim());
    }

    public Settings withDatabase(String name) {
        return new Settings(host, port, name, user);
    }
}
