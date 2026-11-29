package uz.eduai.core;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import org.postgresql.util.PGobject;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Small helper over JdbcTemplate. Rows come back as ordered maps with the same
 * keys as the SQL column aliases, ready to be returned as JSON:
 * timestamps become ISO instants, jsonb becomes JSON, BIGSERIAL ids stay numbers.
 */
@Component
public class Db {

    public final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final ObjectMapper json;

    public Db(JdbcTemplate jdbc, TransactionTemplate tx, ObjectMapper json) {
        this.jdbc = jdbc;
        this.tx = tx;
        this.json = json;
    }

    public List<Map<String, Object>> rows(String sql, Object... args) {
        return jdbc.query(sql, (rs, i) -> toMap(rs), args);
    }

    /** First row, or null. */
    public Map<String, Object> row(String sql, Object... args) {
        List<Map<String, Object>> rows = rows(sql, args);
        return rows.isEmpty() ? null : rows.get(0);
    }

    public int update(String sql, Object... args) {
        return jdbc.update(sql, args);
    }

    /** Runs the work in one transaction (joins the current one if there is one). */
    public <T> T inTransaction(Supplier<T> work) {
        return tx.execute(status -> work.get());
    }

    /** Transaction-scoped advisory lock: parallel callers with the same key queue up. */
    public void lock(String key) {
        jdbc.query("SELECT pg_advisory_xact_lock(hashtext(?))", rs -> null, key);
    }

    private Map<String, Object> toMap(ResultSet rs) throws SQLException {
        ResultSetMetaData meta = rs.getMetaData();
        Map<String, Object> row = new LinkedHashMap<>();
        for (int i = 1; i <= meta.getColumnCount(); i++) {
            row.put(meta.getColumnLabel(i), convert(rs.getObject(i)));
        }
        return row;
    }

    private Object convert(Object value) {
        if (value instanceof Timestamp ts) return ts.toInstant();
        if (value instanceof BigDecimal bd) return bd.stripTrailingZeros().scale() <= 0 ? bd.longValue() : bd.doubleValue();
        if (value instanceof PGobject pg && pg.getValue() != null
                && ("json".equals(pg.getType()) || "jsonb".equals(pg.getType()))) {
            try {
                return json.readTree(pg.getValue());
            } catch (Exception e) {
                return pg.getValue();
            }
        }
        return value;
    }

    // ---------- small conversions used across the API ----------

    public static long toLong(Object value) {
        return value instanceof Number n ? n.longValue() : Long.parseLong(String.valueOf(value));
    }

    public static int toInt(Object value) {
        return value instanceof Number n ? n.intValue() : Integer.parseInt(String.valueOf(value));
    }

    public static Timestamp ts(java.time.Instant instant) {
        return Timestamp.from(instant);
    }
}
