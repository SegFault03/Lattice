package com.segfault03.ideadb.service;

import com.segfault03.ideadb.provider.DatabaseProviders;

import com.segfault03.ideadb.model.ConnectionConfig;
import com.segfault03.ideadb.model.QueryResult;
import com.segfault03.ideadb.model.RowDefaults;
import com.segfault03.ideadb.model.TruncatedValue;

import java.sql.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public class DataService {
    private static final DataService INSTANCE = new DataService();

    private DataService() {
    }

    public static DataService getInstance() {
        return INSTANCE;
    }

    public QueryResult fetchData(Connection conn,ConnectionConfig config,String db,String table,String where,String order,int limit,int offset) throws Exception {
        List<String> keys=order==null || order.isBlank() ? MetadataService.getInstance().getColumns(conn,config,db,table).stream().filter(com.segfault03.ideadb.model.ColumnMetadata::isPrimaryKey).map(com.segfault03.ideadb.model.ColumnMetadata::getName).toList() : List.of();
        return fetchData(conn,config,db,table,where,order,limit,offset,keys);
    }
    public QueryResult fetchData(Connection conn,ConnectionConfig config,String db,String table,String where,String order,int limit,int offset,List<String> keys) throws Exception {
        if(limit<0 || offset<0) throw new IllegalArgumentException("Page limit/offset must not be negative");
        StringBuilder sql=new StringBuilder("SELECT * FROM ").append(DdlService.formatTable(config,db,table));
        if(where!=null && !where.isBlank()) sql.append(" WHERE ").append(where.trim());
        if(order!=null && !order.isBlank()) sql.append(" ORDER BY ").append(order.trim());
        else if(!keys.isEmpty()) sql.append(" ORDER BY ").append(keys.stream().map(key -> DdlService.quoteIdentifier(config,key)).collect(java.util.stream.Collectors.joining(", ")));
        QueryResult result = executeQuery(conn,db,DatabaseProviders.get(config.getType()).dialect().paginate(sql.toString(),limit,offset));
        if (!result.isResultSet()) return result;
        var omitted = MetadataService.getInstance().getColumns(conn,config,db,table).stream().filter(com.segfault03.ideadb.model.ColumnMetadata::isGenerated).map(com.segfault03.ideadb.model.ColumnMetadata::getName).collect(java.util.stream.Collectors.toSet());
        return result.withInsertPolicy(omitted,DatabaseProviders.get(config.getType()).insertOverride(conn));
    }
    public long countRows(Connection conn,ConnectionConfig config,String db,String table,String where) throws Exception {
        String sql="SELECT COUNT(*) FROM " + DdlService.formatTable(config,db,table) + (where==null || where.isBlank() ? "" : " WHERE " + where.trim());
        synchronized(conn) {
            try(Statement statement=conn.createStatement()) {
                statement.setQueryTimeout(60);
                try(ResultSet result=statement.executeQuery(sql)) {
                    if(!result.next()) throw new SQLException("Row count unavailable");
                    return result.getLong(1);
                }
            }
        }
    }

    public void updateCell(Connection conn, ConnectionConfig config, String dbName, String tableName,
                           String colName, Object newVal, Map<String, Object> pkVals) throws Exception {
        Map<String, Object> changes = new java.util.LinkedHashMap<>();
        changes.put(colName, newVal);
        updateRow(conn, config, dbName, tableName, changes, pkVals);
    }

    public void updateRow(Connection conn, ConnectionConfig config, String dbName, String tableName,
                          Map<String, Object> changes, Map<String, Object> pkVals) throws Exception {
        requireKeys(pkVals);
        if (changes.isEmpty()) return;
        StringBuilder sb = new StringBuilder("UPDATE ");
        sb.append(DdlService.formatTable(config, dbName, tableName)).append(" SET ");
        List<String> columns = new ArrayList<>(changes.keySet());
        List<String> boundColumns = new ArrayList<>();
        boolean usesDefault = false;
        for (int i = 0; i < columns.size(); i++) {
            String column = columns.get(i);
            sb.append(DdlService.quoteIdentifier(config,column)).append(" = ");
            if (changes.get(column) == RowDefaults.Value.USE_DEFAULT) {
                sb.append("DEFAULT");
                usesDefault = true;
            } else {
                sb.append("?");
                boundColumns.add(column);
            }
            if (i < columns.size() - 1) sb.append(", ");
        }

        sb.append(" WHERE ");
        List<String> pkKeys = new ArrayList<>(pkVals.keySet());
        for (int i = 0; i < pkKeys.size(); i++) {
            String k = pkKeys.get(i);
            sb.append(DdlService.quoteIdentifier(config,k)).append(" = ?");
            if (i < pkKeys.size() - 1) sb.append(" AND ");
        }

        int affected;
        try (PreparedStatement ps = conn.prepareStatement(sb.toString())) {
            int parameter = 1;
            for (String column : boundColumns) bind(config, ps, parameter++, changes.get(column));
            for (String key : pkKeys) {
                bind(config, ps, parameter++, pkVals.get(key));
            }
            affected = ps.executeUpdate();
        }
        // Some drivers report changed rows rather than matched rows. DEFAULT may
        // legitimately leave a value unchanged, so distinguish that from a lost row.
        if (affected == 0 && usesDefault && rowExists(conn, config, dbName, tableName, pkVals)) return;
        requireOneRow(affected);
    }

    private boolean rowExists(Connection conn, ConnectionConfig config, String dbName, String tableName,
                              Map<String, Object> pkVals) throws SQLException {
        StringBuilder sql = new StringBuilder("SELECT 1 FROM ")
                .append(DdlService.formatTable(config, dbName, tableName)).append(" WHERE ");
        List<String> keys = new ArrayList<>(pkVals.keySet());
        for (int i = 0; i < keys.size(); i++) {
            if (i > 0) sql.append(" AND ");
            sql.append(DdlService.quoteIdentifier(config, keys.get(i))).append(" = ?");
        }
        try (PreparedStatement statement = conn.prepareStatement(sql.toString())) {
            for (int i = 0; i < keys.size(); i++) bind(config, statement, i + 1, pkVals.get(keys.get(i)));
            try (ResultSet result = statement.executeQuery()) { return result.next(); }
        }
    }

    public void insertRow(Connection conn, ConnectionConfig config, String dbName, String tableName,
                          Map<String, Object> values) throws Exception {
        if (values.isEmpty()) {
            String target=DdlService.formatTable(config,dbName,tableName);
            try(PreparedStatement statement=conn.prepareStatement(DatabaseProviders.get(config.getType()).dialect().defaultInsert(target))) { requireOneRow(statement.executeUpdate()); }
            return;
        }

        StringBuilder sb = new StringBuilder("INSERT INTO ");
        sb.append(DdlService.formatTable(config, dbName, tableName)).append(" (");

        List<String> cols = new ArrayList<>(values.keySet());
        for (int i = 0; i < cols.size(); i++) {
            String col = cols.get(i);
            sb.append(DdlService.quoteIdentifier(config,col));
            if (i < cols.size() - 1) sb.append(", ");
        }
        sb.append(")").append(DatabaseProviders.get(config.getType()).insertOverride(conn)).append(" VALUES (");
        for (int i = 0; i < cols.size(); i++) {
            sb.append("?");
            if (i < cols.size() - 1) sb.append(", ");
        }
        sb.append(")");

        try (PreparedStatement ps = conn.prepareStatement(sb.toString())) {
            for (int i = 0; i < cols.size(); i++) {
                bind(config,ps,i + 1, values.get(cols.get(i)));
            }
            ps.executeUpdate();
        }
    }

    public void deleteRow(Connection conn, ConnectionConfig config, String dbName, String tableName,
                          Map<String, Object> pkVals) throws Exception {
        requireKeys(pkVals);

        StringBuilder sb = new StringBuilder("DELETE FROM ");
        sb.append(DdlService.formatTable(config, dbName, tableName)).append(" WHERE ");

        List<String> pkKeys = new ArrayList<>(pkVals.keySet());
        for (int i = 0; i < pkKeys.size(); i++) {
            String k = pkKeys.get(i);
            sb.append(DdlService.quoteIdentifier(config,k)).append(" = ?");
            if (i < pkKeys.size() - 1) sb.append(" AND ");
        }

        try (PreparedStatement ps = conn.prepareStatement(sb.toString())) {
            for (int i = 0; i < pkKeys.size(); i++) {
                bind(config,ps,i + 1, pkVals.get(pkKeys.get(i)));
            }
            requireOneRow(ps.executeUpdate());
        }
    }

    /** Writes one saved value to a file in full, streamed past the display limits (binary as stored, text as UTF-8). Returns the bytes written. */
    public long writeValue(Connection conn, ConnectionConfig config, String dbName, String tableName, String column,
                           Map<String, Object> pkVals, java.nio.file.Path target) throws Exception {
        requireKeys(pkVals);
        StringBuilder sb = new StringBuilder("SELECT ").append(DdlService.quoteIdentifier(config, column)).append(" FROM ")
                .append(DdlService.formatTable(config, dbName, tableName)).append(" WHERE ");
        List<String> pkKeys = new ArrayList<>(pkVals.keySet());
        for (int i = 0; i < pkKeys.size(); i++) {
            sb.append(DdlService.quoteIdentifier(config, pkKeys.get(i))).append(" = ?");
            if (i < pkKeys.size() - 1) sb.append(" AND ");
        }
        try (PreparedStatement ps = conn.prepareStatement(sb.toString())) {
            for (int i = 0; i < pkKeys.size(); i++) bind(config, ps, i + 1, pkVals.get(pkKeys.get(i)));
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) throw new SQLException("The row is no longer in the table. Refresh and retry.");
                int type = rs.getMetaData().getColumnType(1);
                boolean binary = type == Types.BINARY || type == Types.VARBINARY || type == Types.LONGVARBINARY || type == Types.BLOB;
                try (var out = java.nio.file.Files.newOutputStream(target)) {
                    if (binary) {
                        try (java.io.InputStream in = rs.getBinaryStream(1)) {
                            if (in == null) throw new SQLException("The value is NULL now");
                            return in.transferTo(out);
                        }
                    }
                    try (java.io.Reader in = rs.getCharacterStream(1)) {
                        if (in == null) throw new SQLException("The value is NULL now");
                        var counting = new java.io.FilterOutputStream(out) {
                            long count;
                            @Override public void write(int b) throws java.io.IOException { out.write(b); count++; }
                            @Override public void write(byte[] b, int off, int len) throws java.io.IOException { out.write(b, off, len); count += len; }
                        };
                        try (var writer = new java.io.OutputStreamWriter(counting, java.nio.charset.StandardCharsets.UTF_8)) { in.transferTo(writer); }
                        return counting.count;
                    }
                }
            }
        }
    }

    private static void bind(ConnectionConfig config,PreparedStatement statement,int index,Object value) throws SQLException {
        // Connector/J maps BigInteger through signed BIGINT unless it is bound as DECIMAL.
        DatabaseProviders.get(config.getType()).bind(statement,index,value);
    }

    private static void requireKeys(Map<String, Object> keys) throws SQLException {
        if (keys.isEmpty() || keys.values().stream().anyMatch(java.util.Objects::isNull)) {
            throw new SQLException("Cannot modify a row without its complete original primary key");
        }
    }

    private static void requireOneRow(int affected) throws SQLException {
        if (affected != 1) throw new SQLException("Row conflict: expected one row, affected " + affected + ". Refresh and retry.");
    }

    public record RowUpdate(Map<String, Object> changes, Map<String, Object> originalKeys) {
        public RowUpdate {
            changes = java.util.Collections.unmodifiableMap(new java.util.LinkedHashMap<>(changes));
            originalKeys = java.util.Collections.unmodifiableMap(new java.util.LinkedHashMap<>(originalKeys));
        }
    }

    /** Takes ownership; cleanup errors must never turn an acknowledged mutation into a retry. */
    public <T> T withMutationConnection(Connection conn, DatabaseSession.Operation<T> operation) throws Exception {
        try { return operation.run(conn); }
        finally { discardConnection(conn); }
    }

    private static void discardConnection(Connection conn) {
        try { conn.close(); }
        catch (SQLException cleanup) { logCleanup(cleanup); }
    }

    private static void logCleanup(SQLException cleanup) {
        java.util.logging.Logger.getLogger(DataService.class.getName()).warning("JDBC cleanup failed; connection discarded: " + cleanup.getMessage());
    }

    public <T> T inTransaction(Connection conn, DatabaseSession.Operation<T> operation) throws Exception {
        synchronized (conn) {
            if (!conn.getAutoCommit()) throw new SQLException("A batch requires an exclusive connection without an existing transaction");
            conn.setAutoCommit(false);
            Throwable failure = null;
            boolean restoreAutoCommit = true;
            try {
                T result = operation.run(conn);
                conn.commit();
                return result;
            } catch (Exception | Error e) {
                failure = e;
                try { conn.rollback(); } catch (SQLException rollback) {
                    restoreAutoCommit = false; // enabling auto-commit could commit the unrolled-back writes
                    e.addSuppressed(rollback);
                    try { conn.close(); } catch (SQLException close) { e.addSuppressed(close); }
                }
                throw e;
            } finally {
                try { if (restoreAutoCommit && !conn.isClosed()) conn.setAutoCommit(true); }
                catch (SQLException cleanup) {
                    if (failure != null) failure.addSuppressed(cleanup);
                    else logCleanup(cleanup); // commit returned successfully; preserve that outcome
                    discardConnection(conn);
                }
            }
        }
    }

    public void commitChanges(Connection conn, ConnectionConfig config, String db, String table,
                              List<Map<String, Object>> inserts, List<RowUpdate> updates) throws Exception {
        commitChanges(conn, config, db, table, inserts, updates, List.of());
    }

    /** Inserts, updates and deletes (by loaded primary key) in one transaction. */
    public void commitChanges(Connection conn, ConnectionConfig config, String db, String table,
                              List<Map<String, Object>> inserts, List<RowUpdate> updates, List<Map<String, Object>> deletes) throws Exception {
        requireTransactionalTable(conn, config, db, table);
        inTransaction(conn, connection -> {
            for (Map<String, Object> row : inserts) insertRow(connection, config, db, table, row);
            for (RowUpdate row : updates) updateRow(connection, config, db, table, row.changes(), row.originalKeys());
            for (Map<String, Object> keys : deletes) deleteRow(connection, config, db, table, keys);
            return null;
        });
    }

    public void deleteRows(Connection conn, ConnectionConfig config, String db, String table,
                           List<Map<String, Object>> originalKeys) throws Exception {
        requireTransactionalTable(conn, config, db, table);
        inTransaction(conn, connection -> {
            for (Map<String, Object> keys : originalKeys) deleteRow(connection, config, db, table, keys);
            return null;
        });
    }

    private void requireTransactionalTable(Connection conn, ConnectionConfig config, String db, String table) throws SQLException {
        DatabaseProviders.get(config.getType()).requireTransactionalTable(conn, config, db, table);
    }

    public record QueryOptions(int maxRows, int timeoutSeconds, int fetchSize) {
        public QueryOptions {
            if (maxRows < 1 || maxRows > 1_000_000 || timeoutSeconds < 1 || fetchSize < 1) throw new IllegalArgumentException("Invalid query limits");
        }
        public static QueryOptions defaults() { return new QueryOptions(10000,60,100); }
    }
    private static final java.util.regex.Pattern READ_ONLY_KEYWORD = java.util.regex.Pattern.compile(
            "(select|show|explain|describe|desc|values|table|with)\\b", java.util.regex.Pattern.CASE_INSENSITIVE);
    /** Index of the first character that is not whitespace, an opening parenthesis or a complete comment. */
    private static int skipLeadingNoise(String sql) {
        int i = 0, n = sql.length();
        while (i < n) {
            char c = sql.charAt(i);
            if (Character.isWhitespace(c) || c == '(') {
                i++;
            } else if (sql.startsWith("--", i)) {
                int end = sql.indexOf('\n', i);
                if (end < 0) return n;
                i = end + 1;
            } else if (sql.startsWith("/*", i)) {
                int end = sql.indexOf("*/", i + 2);
                if (end < 0) return i;
                i = end + 2;
            } else {
                break;
            }
        }
        return i;
    }
    private static final java.util.regex.Pattern WRITES = java.util.regex.Pattern.compile("\\b(insert|update|delete|merge)\\b", java.util.regex.Pattern.CASE_INSENSITIVE);
    /** Leading-keyword check only; a WITH that mentions DML is treated as a write. */
    static boolean isReadOnlyQuery(String sql) {
        var start = READ_ONLY_KEYWORD.matcher(sql).region(skipLeadingNoise(sql), sql.length());
        return start.lookingAt() && !(start.group(1).equalsIgnoreCase("with") && WRITES.matcher(sql).find());
    }
    public QueryResult executeQuery(Connection conn, String dbName, String sql) {
        return executeQuery(conn, dbName, sql, QueryOptions.defaults(), new QueryExecution());
    }
    public QueryResult executeQuery(Connection conn, String dbName, String sql, QueryOptions options, QueryExecution execution) {
        synchronized (conn) { return executeQueryLocked(conn, dbName, sql, options, execution); }
    }
    private QueryResult executeQueryLocked(Connection conn, String dbName, String sql, QueryOptions options, QueryExecution execution) {
        long start = System.nanoTime();
        try {
            execution.checkCancelled();
            var provider = DatabaseProviders.forConnection(conn);
            provider.beforeQuery(conn, dbName, sql);
            List<ResultColumn> origins = new ArrayList<>();
            QueryResult result;
            try (Statement stmt = conn.createStatement()) {
                stmt.setQueryTimeout(options.timeoutSeconds());
                stmt.setMaxRows(options.maxRows() + 1);
                // Connector/J's streaming sentinel prevents buffering the whole result client-side.
                stmt.setFetchSize(provider.fetchSize(options.fetchSize()));
                execution.attach(stmt,()->provider.cancelStatement(stmt));
                execution.checkCancelled();
                execution.markSqlStarted();
                boolean hasResultSet = stmt.execute(sql);
                execution.checkCancelled();
                if (!hasResultSet) return QueryResult.forUpdate(stmt.getUpdateCount(), elapsed(start));
                try (ResultSet rs = stmt.getResultSet()) {
                    ResultSetMetaData md = rs.getMetaData();
                    int colCount = md.getColumnCount();
                    List<String> cols = new ArrayList<>(), types = new ArrayList<>();
                    for (int i=1;i<=colCount;i++) {
                        cols.add(md.getColumnLabel(i)); types.add(md.getColumnTypeName(i));
                        try { origins.add(new ResultColumn(md.getCatalogName(i), provider.sourceSchemaName(md, i), md.getTableName(i), provider.sourceColumnName(md, i))); }
                        catch (SQLException unsupported) { origins.add(new ResultColumn(null, null, null, null)); }
                    }
                    List<List<Object>> rows = new ArrayList<>();
                    long bytes = 0;
                    boolean truncated = false;
                    while (rs.next()) {
                        execution.checkCancelled();
                        if (rows.size() >= options.maxRows()) { truncated=true; break; }
                        List<Object> row = new ArrayList<>();
                        for (int i=1;i<=colCount;i++) {
                            Object value = detachDisplayValue(provider.readValue(rs,md,i)); row.add(value);
                            bytes += value instanceof byte[] binary ? binary.length : value instanceof String text ? text.length()*2L
                                    : value instanceof TruncatedValue cut ? (cut.preview() instanceof byte[] b ? b.length : ((String) cut.preview()).length()*2L) + 32 : 32;
                        }
                        if (bytes > 16L * 1024 * 1024) { truncated=true; break; }
                        rows.add(row);
                    }
                    result = QueryResult.forResultSet(cols,types,rows,elapsed(start),truncated).withInsertPolicy(java.util.Set.of(),provider.insertOverride(conn));
                }
                // A lone result set from a plain query leaves data untouched; DML RETURNING, CALL and scripts stay ambiguous.
                if (isReadOnlyQuery(sql) && !stmt.getMoreResults() && stmt.getUpdateCount() == -1) execution.markQueryOnly();
            }
            // Close streaming result sets before metadata queries on the same connection.
            execution.checkCancelled();
            result = result.withPrimaryKeyColumns(primaryKeyColumns(conn, origins))
                    .withForeignKeyColumns(foreignKeyColumns(conn, origins));
            execution.checkCancelled();
            return result;
        } catch (Exception error) {
            if (execution.isCancellationRequested()) return QueryResult.forCancellation(elapsed(start));
            String message = error.getMessage();
            return QueryResult.forError(message == null || message.isEmpty() ? error.toString() : message, elapsed(start));
        } finally { execution.detach(); }
    }
    record ResultColumn(String catalog, String schema, String table, String name) {}
    private record ResultTable(String catalog, String schema, String name) {}

    static java.util.Set<Integer> primaryKeyColumns(Connection connection, List<ResultColumn> columns) {
        return keyColumns(connection, columns, false);
    }
    static java.util.Set<Integer> foreignKeyColumns(Connection connection, List<ResultColumn> columns) {
        return keyColumns(connection, columns, true);
    }
    private static java.util.Set<Integer> keyColumns(Connection connection, List<ResultColumn> columns, boolean foreign) {
        Map<ResultTable, java.util.Set<String>> keysByTable = new java.util.HashMap<>();
        java.util.Set<Integer> indices = new java.util.HashSet<>();
        for (int index = 0; index < columns.size(); index++) {
            ResultColumn column = columns.get(index);
            if (column.table() == null || column.table().isBlank() || column.name() == null) continue;
            // An empty source catalog means the driver did not report one; it must not filter
            // key metadata to a nonexistent empty database (notably with pgJDBC).
            String catalog = column.catalog() == null || column.catalog().isEmpty() ? null : column.catalog();
            ResultTable table = new ResultTable(catalog, column.schema(), column.table());
            java.util.Set<String> keys = keysByTable.get(table);
            if (keys == null) {
                keys = new java.util.HashSet<>();
                // Metadata is optional: permissions or unsupported drivers must not fail a successful query.
                try (ResultSet metadata = foreign
                        ? connection.getMetaData().getImportedKeys(table.catalog(), table.schema(), table.name())
                        : connection.getMetaData().getPrimaryKeys(table.catalog(), table.schema(), table.name())) {
                    if (metadata != null) while (metadata.next()) keys.add(metadata.getString(foreign ? "FKCOLUMN_NAME" : "COLUMN_NAME"));
                } catch (SQLException unavailable) { }
                keysByTable.put(table, keys);
            }
            if (keys.contains(column.name())) indices.add(index);
        }
        return java.util.Set.copyOf(indices);
    }

    private static long elapsed(long start) { return (System.nanoTime()-start)/1_000_000; }

    private static final long MAX_BLOB_BYTES = 2L * 1024 * 1024;
    private static final int MAX_CLOB_CHARS = 1024 * 1024;

    /** LOBs must remain usable after the ResultSet and Statement have been closed. Oversized values fail so callers such as export never truncate silently. */
    static Object detachValue(Object value) throws SQLException {
        if (value instanceof Blob blob) {
            try { if (blob.length()>MAX_BLOB_BYTES) throw new SQLException("Binary value exceeds the 2 MiB limit and cannot be exported without truncation"); return blob.getBytes(1, Math.toIntExact(blob.length())); } finally { blob.free(); }
        }
        if (value instanceof Clob clob) {
            try { if (clob.length()>MAX_CLOB_CHARS) throw new SQLException("Text value exceeds the 1 Mi-character limit and cannot be exported without truncation"); return clob.getSubString(1, Math.toIntExact(clob.length())); } finally { clob.free(); }
        }
        return value;
    }

    /** Display variant of {@link #detachValue}: oversized LOBs become a {@link TruncatedValue} instead of failing the page; smaller ones are returned in full. */
    static Object detachDisplayValue(Object value) throws SQLException {
        if (value instanceof Blob blob) {
            try {
                long length = blob.length();
                byte[] bytes = blob.getBytes(1, (int) Math.min(length, MAX_BLOB_BYTES));
                return length > MAX_BLOB_BYTES ? new TruncatedValue(bytes, length) : bytes;
            } finally { blob.free(); }
        }
        if (value instanceof Clob clob) {
            try {
                long length = clob.length();
                String text = clob.getSubString(1, (int) Math.min(length, MAX_CLOB_CHARS));
                return length > MAX_CLOB_CHARS ? new TruncatedValue(text, length) : text;
            } finally { clob.free(); }
        }
        return value;
    }

}
