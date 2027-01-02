package sql;

import java.math.BigDecimal;
import java.sql.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

final class Sql {

    static final class AlreadyExists extends Exception { final String state; AlreadyExists(SQLException e) { super(e.getMessage()); state = e.getSQLState(); } }
    static final class Failed extends Exception { final String state; Failed(SQLException e) { super(e.getMessage()); state = e.getSQLState(); } }

    private static final Map<Long, AutoCloseable> OBJECTS = new ConcurrentHashMap<>();
    private static final AtomicLong NEXT = new AtomicLong();

    private static long keep(AutoCloseable object) { long handle = NEXT.incrementAndGet(); OBJECTS.put(handle, object); return handle; }
    @SuppressWarnings("unchecked") private static <T> T get(long handle) { return (T) Objects.requireNonNull(OBJECTS.get(handle), "this handle is closed"); }
    private interface Action<T> { T run() throws SQLException; }

    private static <T> T run(Action<T> action) throws AlreadyExists, Failed {
        try { return action.run(); } catch (SQLException e) { if ("23505".equals(e.getSQLState())) throw new AlreadyExists(e); throw new Failed(e); }
    }

    static long open(String url) throws AlreadyExists, Failed { return run(() -> { Connection c = new org.h2.Driver().connect(url, new Properties()); c.setAutoCommit(false); return keep(c); }); }
    static long prepare(long connection, String text) throws AlreadyExists, Failed { return run(() -> keep(Sql.<Connection>get(connection).prepareStatement(text))); }
    static void commit_changes(long connection) throws AlreadyExists, Failed { run(() -> { Sql.<Connection>get(connection).commit(); return null; }); }
    static void rollback(long connection) throws AlreadyExists, Failed { run(() -> { Sql.<Connection>get(connection).rollback(); return null; }); }
    static void set_int(long s, long index, long value) throws AlreadyExists, Failed { run(() -> { Sql.<PreparedStatement>get(s).setLong((int) index, value); return null; }); }
    static void set_decimal(long s, long index, String value) throws AlreadyExists, Failed { run(() -> { Sql.<PreparedStatement>get(s).setBigDecimal((int) index, new BigDecimal(value)); return null; }); }
    static void set_text(long s, long index, String value) throws AlreadyExists, Failed { run(() -> { Sql.<PreparedStatement>get(s).setString((int) index, value); return null; }); }
    static void set_bytes(long s, long index, byte[] value) throws AlreadyExists, Failed { run(() -> { Sql.<PreparedStatement>get(s).setBytes((int) index, value); return null; }); }
    static void add_batch(long s) throws AlreadyExists, Failed { run(() -> { Sql.<PreparedStatement>get(s).addBatch(); return null; }); }
    static void run_batch(long s) throws AlreadyExists, Failed { run(() -> Sql.<PreparedStatement>get(s).executeBatch()); }
    static long change(long s) throws AlreadyExists, Failed { return run(() -> Sql.<PreparedStatement>get(s).executeLargeUpdate()); }
    static long query(long s) throws AlreadyExists, Failed { return run(() -> keep(Sql.<PreparedStatement>get(s).executeQuery())); }
    static boolean next_row(long rows) throws AlreadyExists, Failed { return run(() -> Sql.<ResultSet>get(rows).next()); }
    static boolean is_null(long rows, long index) throws AlreadyExists, Failed { return run(() -> Sql.<ResultSet>get(rows).getObject((int) index) == null); }
    static long int_at(long rows, long index) throws AlreadyExists, Failed { return run(() -> Sql.<ResultSet>get(rows).getLong((int) index)); }
    static String text_at(long rows, long index) throws AlreadyExists, Failed { return run(() -> Sql.<ResultSet>get(rows).getString((int) index)); }
    static byte[] bytes_at(long rows, long index) throws AlreadyExists, Failed { return run(() -> Sql.<ResultSet>get(rows).getBytes((int) index)); }
    static long open_handles() { return OBJECTS.size(); }
    static void close(long handle) { AutoCloseable object = OBJECTS.remove(handle); try { object.close(); } catch (Exception e) { } }
}
