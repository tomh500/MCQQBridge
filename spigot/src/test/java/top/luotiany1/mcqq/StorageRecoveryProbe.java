package top.luotiany1.mcqq;

import java.io.File;
import java.lang.reflect.*;
import java.sql.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.bukkit.configuration.file.YamlConfiguration;

/** Uses only a caller-provided disposable SQLite directory, never live MySQL. */
public final class StorageRecoveryProbe {
    private static final Field SQL;
    static {
        try { SQL = Storage.class.getDeclaredField("sql"); SQL.setAccessible(true); }
        catch (ReflectiveOperationException failure) { throw new AssertionError(failure); }
    }
    private static Connection connection(Storage store) throws Exception { return (Connection)SQL.get(store); }
    private static void fail(Storage store, String method, String state, boolean after) throws Exception {
        Connection real = connection(store);
        AtomicInteger calls = new AtomicInteger();
        Connection wrapper = (Connection)Proxy.newProxyInstance(StorageRecoveryProbe.class.getClassLoader(),
                new Class[]{Connection.class}, (proxy, invoked, args) -> {
            if (invoked.getName().equals(method) && calls.getAndIncrement() == 0) {
                if (after) try { invoked.invoke(real,args); }
                catch (InvocationTargetException cause) { throw cause.getCause(); }
                throw new SQLException("Injected connection failure",state);
            }
            try { return invoked.invoke(real,args); }
            catch (InvocationTargetException cause) { throw cause.getCause(); }
        });
        SQL.set(store,wrapper);
    }
    private static void equal(String expected, String actual) {
        if (!java.util.Objects.equals(expected,actual)) throw new AssertionError(expected + " != " + actual);
    }
    public static void main(String[] args) throws Exception {
        File directory = new File(args[0]);
        if (directory.exists()) throw new IllegalArgumentException("Supply a new disposable directory");
        YamlConfiguration config = new YamlConfiguration();
        config.set("storage.type","sql");
        config.set("storage.sql.table","recovery_settings");
        try (Storage store = new Storage(directory,config)) {
            store.put("test/key","first").get(5,TimeUnit.SECONDS);
            connection(store).close();
            equal("first",store.get("test/key").get(5,TimeUnit.SECONDS));
            fail(store,"prepareStatement","08006",false);
            equal("first",store.get("test/key").get(5,TimeUnit.SECONDS));
            fail(store,"commit","08006",true);
            store.put("test/key","committed once or twice").get(5,TimeUnit.SECONDS);
            equal("committed once or twice",store.get("test/key").get(5,TimeUnit.SECONDS));
            connection(store).close();
            store.put("test/key",null).get(5,TimeUnit.SECONDS);
            equal(null,store.get("test/key").get(5,TimeUnit.SECONDS));
            fail(store,"prepareStatement","42000",false);
            Connection invalidOperation = connection(store);
            try { store.get("test/key").get(5,TimeUnit.SECONDS); throw new AssertionError("SQL error hidden"); }
            catch (ExecutionException expected) { }
            if (connection(store)!=invalidOperation) throw new AssertionError("Nonconnection SQL error retried");
            store.put("test/key","worker survives errors").get(5,TimeUnit.SECONDS);
            equal("worker survives errors",store.get("test/key").get(5,TimeUnit.SECONDS));
            Field url = Storage.class.getDeclaredField("sqlUrl"); url.setAccessible(true);
            String originalUrl = (String)url.get(store);
            fail(store,"prepareStatement","08006",false);
            url.set(store,"jdbc:missing-recovery-test-driver:");
            try { store.get("test/key").get(5,TimeUnit.SECONDS); throw new AssertionError("Reconnect failure hidden"); }
            catch (ExecutionException expected) { }
            url.set(store,originalUrl);
            equal("worker survives errors",store.get("test/key").get(5,TimeUnit.SECONDS));
        }
        System.out.println("PASS closed connection, stale socket, uncertain commit, delete, SQL error classification, later recovery");
    }
}
