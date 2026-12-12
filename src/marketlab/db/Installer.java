package marketlab.db;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

/** Creates the database, its tables and the sample data from the two SQL files. */
public final class Installer {

    public enum Status { NO_DATABASE, NO_TABLES, READY }

    private final Db db;
    private final Path home;

    public Installer(Db db, Path home) {
        this.db = db;
        this.home = home;
    }

    /** Also proves that the connection works: a wrong password or server is thrown as an error. */
    public Status status() throws SQLException {
        try {
            return db.read(c -> {
                try (Statement s = c.createStatement();
                     ResultSet r = s.executeQuery("SELECT to_regclass('accounts') IS NOT NULL")) {
                    r.next();
                    return r.getBoolean(1) ? Status.READY : Status.NO_TABLES;
                }
            });
        } catch (SQLException e) {
            if (DbErrors.isMissingDatabase(e)) {
                return Status.NO_DATABASE;
            }
            throw e;
        }
    }

    /** Replaces all MarketLab tables and their data. */
    public void install() throws SQLException, IOException {
        String tables = script("marketlab_postgres.sql");
        String sampleData = script("seed.sql");
        if (status() == Status.NO_DATABASE) {
            createDatabase();
        }
        try (Connection c = db.open(); Statement s = c.createStatement()) {
            // Both files contain their own BEGIN and COMMIT.
            s.execute(tables);
            s.execute(sampleData);
        }
    }

    private void createDatabase() throws SQLException {
        String name = db.settings().database();
        try (Connection c = db.withDatabase("postgres").open(); Statement s = c.createStatement()) {
            s.execute("CREATE DATABASE " + s.enquoteIdentifier(name, true));
        }
    }

    private String script(String name) throws IOException {
        Path file = home.resolve(name);
        if (!Files.isRegularFile(file)) {
            throw new UserException(name + " is missing. It should be in " + home.toAbsolutePath().normalize() + ".");
        }
        String text = Files.readString(file, StandardCharsets.UTF_8);
        return text.startsWith("﻿") ? text.substring(1) : text;
    }
}
