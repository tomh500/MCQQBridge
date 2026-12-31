package top.luotiany1.mcqq;

import java.io.File;
import java.sql.*;
import java.util.UUID;
import java.util.concurrent.*;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;
import com.mongodb.client.*;
import com.mongodb.client.model.ReplaceOptions;
import org.bson.Document;

/** Asynchronous namespaced key/value repository. No database work on the tick thread. */
public final class Storage implements AutoCloseable {
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private Connection sql;
    private MongoClient mongo;
    private MongoCollection<Document> collection;
    private YamlConfiguration yaml;
    private File file;
    private String table;
    private String sqlUrl;
    private final java.util.Properties sqlCredentials = new java.util.Properties();
    public Storage(JavaPlugin plugin) throws Exception { this(plugin.getDataFolder(), plugin.getConfig()); }
    public Storage(File directory, org.bukkit.configuration.file.FileConfiguration config) throws Exception { this(directory, config, false); }
    static Storage mailQuota(JavaPlugin plugin) throws Exception { return new Storage(plugin.getDataFolder(), plugin.getConfig(), true); }
    private Storage(File directory, org.bukkit.configuration.file.FileConfiguration config, boolean quotaOnly) throws Exception {
        directory.mkdirs();
        String type = quotaOnly ? "sql" : config.getString("storage.type", "yaml");
        if (type.equals("yaml")) {
            file = new File(directory, "data.yml"); yaml = YamlConfiguration.loadConfiguration(file);
        } else if (type.equals("mongodb")) {
            mongo = MongoClients.create(config.getString("storage.mongodb.uri"));
            collection = mongo.getDatabase(config.getString("storage.mongodb.database", "mcqq")) .getCollection("settings");
        } else if (type.equals("sql")) {
            table = quotaOnly ? null : config.getString("storage.sql.table", "mcqq_settings");
            if (table != null && !table.matches("[A-Za-z_][A-Za-z0-9_]{0,62}")) throw new IllegalArgumentException("Invalid storage.sql.table");
            sqlUrl = config.getString("storage.sql.url", "");
            if (sqlUrl.isEmpty()) sqlUrl = "jdbc:sqlite:" + new File(directory, "data.db").getAbsolutePath();
            sqlCredentials.setProperty("user", config.getString("storage.sql.username", ""));
            sqlCredentials.setProperty("password", config.getString("storage.sql.password", ""));
            connect();
        } else throw new IllegalArgumentException("Unknown storage.type");
    }
    // Called on construction and subsequently only by the single storage worker.
    private void connect() throws SQLException {
        Connection fresh = sqlUrl.startsWith("jdbc:mysql:")
                ? new com.mysql.cj.jdbc.Driver().connect(sqlUrl, sqlCredentials)
                : DriverManager.getConnection(sqlUrl, sqlCredentials);
        if (fresh == null) throw new SQLException("SQL driver did not accept storage URL");
        try {
            if (table != null) {
                try (Statement statement = fresh.createStatement()) {
                    statement.executeUpdate("CREATE TABLE IF NOT EXISTS " + table + " (setting_key VARCHAR(190) PRIMARY KEY, setting_value TEXT NOT NULL)");
                }
                try (Statement statement = fresh.createStatement(); ResultSet ignored = statement.executeQuery(
                        "SELECT setting_key,setting_value FROM " + table + " WHERE 1=0")) { }
            }
        } catch (SQLException failure) {
            try { fresh.close(); } catch (SQLException close) { failure.addSuppressed(close); }
            throw failure;
        }
        sql = fresh;
    }

    @FunctionalInterface
    private interface SqlWork<T> { T run(Connection connection) throws SQLException; }

    private boolean disconnected(SQLException failure, Connection connection) {
        if (connection == null) return true;
        if (failure instanceof SQLRecoverableException || failure instanceof SQLTransientConnectionException
                || failure instanceof SQLNonTransientConnectionException) return true;
        for (SQLException cause = failure; cause != null; cause = cause.getNextException()) {
            if (cause.getSQLState() != null && cause.getSQLState().startsWith("08")) return true;
        }
        try { return connection.isClosed(); } catch (SQLException unavailable) { return true; }
    }

    private void discard() {
        if (sql != null) try { sql.close(); } catch (SQLException ignored) { }
        sql = null;
    }

    private <T> T sql(SqlWork<T> operation) throws SQLException {
        boolean closed = sql == null;
        if (!closed) try { closed = sql.isClosed(); } catch (SQLException unavailable) { closed = true; }
        if (closed) { discard(); connect(); }
        try { return operation.run(sql); }
        catch (SQLException failure) {
            if (!disconnected(failure, sql)) throw failure;
            discard();
            try { connect(); return operation.run(sql); }
            catch (SQLException retry) {
                discard();
                retry.addSuppressed(failure);
                throw retry;
            }
        }
    }

    private static void key(String key) { if (!key.matches("[a-zA-Z0-9_:/-]{1,190}")) throw new IllegalArgumentException("Invalid storage key"); }
    public CompletableFuture<String> get(String key) {
        key(key); return CompletableFuture.supplyAsync(() -> {
            try {
                if (yaml != null) return yaml.getString(key);
                if (collection != null) { Document value=collection.find(new Document("_id", key)).first(); return value == null ? null : value.getString("value"); }
                return sql(connection -> {
                    try (PreparedStatement statement=connection.prepareStatement("SELECT setting_value FROM " + table + " WHERE setting_key=?")) {
                        statement.setString(1,key); try (ResultSet result=statement.executeQuery()) { return result.next() ? result.getString(1) : null; }
                    }
                });
            } catch (Exception e) { throw new CompletionException(e); }
        }, worker);
    }
    public CompletableFuture<Void> put(String key, String value) {
        key(key); if (value != null && value.length() > 65536) throw new IllegalArgumentException("Value too large");
        return CompletableFuture.runAsync(() -> {
            try {
                if (yaml != null) { yaml.set(key,value); File temp=new File(file.getPath()+".new"); yaml.save(temp); java.nio.file.Files.move(temp.toPath(),file.toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING); return; }
                if (collection != null) { if(value==null) collection.deleteOne(new Document("_id",key)); else collection.replaceOne(new Document("_id",key),new Document("_id",key).append("value",value),new ReplaceOptions().upsert(true)); return; }
                // A key replacement/deletion is idempotent, including an uncertain commit response.
                sql(connection -> {
                    connection.setAutoCommit(false);
                    try {
                        try(PreparedStatement statement=connection.prepareStatement("DELETE FROM " + table + " WHERE setting_key=?")) { statement.setString(1,key); statement.executeUpdate(); }
                        if(value!=null) try(PreparedStatement statement=connection.prepareStatement("INSERT INTO " + table + "(setting_key,setting_value) VALUES(?,?)")) { statement.setString(1,key);statement.setString(2,value);statement.executeUpdate(); }
                        connection.commit();
                    } catch(SQLException failure) {
                        try { connection.rollback(); } catch(SQLException rollback) { failure.addSuppressed(rollback); }
                        throw failure;
                    } finally {
                        // Broken connections are discarded by sql(), without hiding the original failure.
                        try { connection.setAutoCommit(true); } catch(SQLException reset) { discard(); }
                    }
                    return null;
                });
            } catch(Exception e) { throw new CompletionException(e); }
        },worker);
    }

    CompletableFuture<Void> initializeMailQuota(String prefix) {
        if (sqlUrl == null || !sqlUrl.startsWith("jdbc:mysql:"))
            throw new IllegalStateException("Network mail quota requires MySQL storage");
        if (!prefix.matches("[A-Za-z_][A-Za-z0-9_]{0,39}"))
            throw new IllegalArgumentException("Invalid mail quota table prefix");
        return CompletableFuture.runAsync(() -> {
            try {
                // Only the fixed, validated quota transaction uses a SQL batch. Other storage
                // operations retain their prepared statements and never execute supplied SQL.
                sqlCredentials.setProperty("allowMultiQueries", "true");
                discard();
                sql(connection -> {
                    try (Statement statement = connection.createStatement()) {
                        statement.executeUpdate("CREATE TABLE IF NOT EXISTS " + prefix + "guard (id INT PRIMARY KEY) ENGINE=InnoDB");
                        statement.executeUpdate("INSERT IGNORE INTO " + prefix + "guard (id) VALUES (1)");
                        statement.executeUpdate("CREATE TABLE IF NOT EXISTS " + prefix + "entries (request_id CHAR(36) PRIMARY KEY, sent_ms BIGINT NOT NULL, INDEX (sent_ms)) ENGINE=InnoDB");
                    }
                    return null;
                });
            } catch (SQLException failure) { throw new CompletionException(failure); }
        }, worker);
    }

    CompletableFuture<Boolean> reserveMail(String prefix, UUID request, int limit) {
        if (!prefix.matches("[A-Za-z_][A-Za-z0-9_]{0,39}") || limit < 1)
            throw new IllegalArgumentException("Invalid mail quota configuration");
        // UUID is generated internally and has a fixed canonical representation. Sending the
        // transaction as one batch avoids holding a game tick through many network round trips.
        String transaction = "START TRANSACTION;\n"
            + "SELECT id FROM " + prefix + "guard WHERE id=1 FOR UPDATE;\n"
            + "SET @mcqq_mail_now=CAST(UNIX_TIMESTAMP(CURRENT_TIMESTAMP(3))*1000 AS UNSIGNED);\n"
            + "DELETE FROM " + prefix + "entries WHERE sent_ms<=@mcqq_mail_now-60000;\n"
            + "INSERT IGNORE INTO " + prefix + "entries(request_id,sent_ms) "
            + "SELECT '" + request + "',@mcqq_mail_now FROM " + prefix + "guard "
            + "WHERE id=1 AND (SELECT COUNT(*) FROM " + prefix + "entries)<" + limit + ";\n"
            + "SELECT EXISTS(SELECT 1 FROM " + prefix + "entries WHERE request_id='" + request + "') AS mail_allowed;\n"
            + "COMMIT;";
        return CompletableFuture.supplyAsync(() -> {
            try {
                return sql(connection -> {
                    try (Statement statement = connection.createStatement()) {
                        boolean result = statement.execute(transaction);
                        Boolean allowed = null;
                        while (result || statement.getUpdateCount() != -1) {
                            if (result) try (ResultSet rows = statement.getResultSet()) {
                                if (rows.getMetaData().getColumnLabel(1).equals("mail_allowed") && rows.next())
                                    allowed = rows.getBoolean(1);
                            }
                            result = statement.getMoreResults();
                        }
                        if (allowed == null) throw new SQLException("Mail quota result is missing");
                        return allowed;
                    } catch (SQLException failure) {
                        try (Statement rollback = connection.createStatement()) { rollback.execute("ROLLBACK"); }
                        catch (SQLException rollback) { failure.addSuppressed(rollback); }
                        throw failure;
                    }
                });
            } catch (SQLException failure) { throw new CompletionException(failure); }
        }, worker);
    }
    public void close() throws Exception {
        worker.shutdown(); if(!worker.awaitTermination(10,TimeUnit.SECONDS)) worker.shutdownNow();
        if(sql!=null) sql.close(); if(mongo!=null) mongo.close();
    }
}
