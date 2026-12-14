package com.zj.dts.service;

import com.zj.dts.common.ApiException;
import com.zj.dts.domain.DataSourceEntity;
import com.zj.dts.domain.DbType;
import com.zj.dts.repository.DataSourceRepository;
import com.zj.dts.web.dto.ColumnInfo;
import com.zj.dts.web.dto.DataSourceRequest;
import com.zj.dts.web.dto.DataSourceResponse;
import com.zj.dts.web.dto.TableInfo;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.*;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class DataSourceService {

    private static final Set<String> SYSTEM_DATABASES = Set.of(
            "information_schema", "mysql", "performance_schema", "sys",
            "__internal_schema", "_statistics_", "starrocks_audit_db__");

    private final DataSourceRepository repository;
    private final CryptoService cryptoService;

    public DataSourceService(DataSourceRepository repository, CryptoService cryptoService) {
        this.repository = repository;
        this.cryptoService = cryptoService;
    }

    public List<DataSourceResponse> list() {
        return repository.findAll().stream().map(this::toResponse).toList();
    }

    public DataSourceResponse get(Long id) {
        return toResponse(find(id));
    }

    public DataSourceEntity find(Long id) {
        return repository.findById(id)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "数据源不存在: " + id));
    }

    @Transactional
    public DataSourceResponse create(DataSourceRequest request) {
        if (repository.existsByName(request.name())) {
            throw new ApiException("数据源名称已存在: " + request.name());
        }
        DataSourceEntity entity = new DataSourceEntity();
        apply(entity, request, true);
        return toResponse(repository.save(entity));
    }

    @Transactional
    public DataSourceResponse update(Long id, DataSourceRequest request) {
        DataSourceEntity entity = find(id);
        apply(entity, request, false);
        return toResponse(repository.save(entity));
    }

    @Transactional
    public void delete(Long id) {
        repository.delete(find(id));
    }

    private void apply(DataSourceEntity entity, DataSourceRequest request, boolean create) {
        entity.setName(request.name().trim());
        entity.setType(request.type());
        entity.setHost(request.host().trim());
        entity.setPort(request.port());
        entity.setHttpPort(request.httpPort() != null ? request.httpPort() : defaultHttpPort(request.type()));
        entity.setDatabaseName(blankToNull(request.databaseName()));
        entity.setUsername(blankToNull(request.username()));
        entity.setJdbcParams(blankToNull(request.jdbcParams()));
        if (create || (request.password() != null && !request.password().isBlank())) {
            entity.setPasswordCipher(cryptoService.encrypt(request.password() == null ? "" : request.password()));
        }
    }

    private Integer defaultHttpPort(DbType type) {
        return type.isOlap() ? 8030 : null;
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    public DataSourceResponse toResponse(DataSourceEntity entity) {
        boolean hasPassword = entity.getPasswordCipher() != null && !entity.getPasswordCipher().isBlank();
        return new DataSourceResponse(
                entity.getId(), entity.getName(), entity.getType(), entity.getHost(), entity.getPort(),
                entity.getHttpPort(), entity.getDatabaseName(), entity.getUsername(),
                entity.getJdbcParams(), hasPassword, entity.getCreatedAt(), entity.getUpdatedAt());
    }

    public String jdbcUrl(DataSourceEntity ds) {
        return jdbcUrl(ds, ds.getDatabaseName());
    }

    public String jdbcUrl(DataSourceEntity ds, String databaseName) {
        String database = databaseName == null ? "" : databaseName;
        String base;
        if (ds.getType() == DbType.SQLSERVER) {
            base = "jdbc:sqlserver://" + ds.getHost() + ":" + ds.getPort()
                    + ";databaseName=" + database
                    + ";encrypt=false;trustServerCertificate=true;loginTimeout=8";
            if (ds.getJdbcParams() != null && !ds.getJdbcParams().isBlank()) {
                String params = ds.getJdbcParams().trim();
                base += params.startsWith(";") ? params : ";" + params;
            }
            return base;
        }
        if (ds.getType() == DbType.MYSQL) {
            base = "jdbc:mysql://" + ds.getHost() + ":" + ds.getPort() + "/" + database
                    + "?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Shanghai"
                    + "&characterEncoding=utf8&useUnicode=true&zeroDateTimeBehavior=convertToNull"
                    + "&connectTimeout=5000&socketTimeout=30000";
        } else {
            base = "jdbc:mysql://" + ds.getHost() + ":" + ds.getPort() + "/" + database
                    + "?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Shanghai"
                    + "&connectTimeout=5000&socketTimeout=30000";
        }
        if (ds.getJdbcParams() != null && !ds.getJdbcParams().isBlank()) {
            String params = ds.getJdbcParams().trim();
            base += params.startsWith("&") ? params : "&" + params;
        }
        return base;
    }

    public Connection openConnection(DataSourceEntity ds) throws SQLException {
        return openConnection(ds, ds.getDatabaseName());
    }

    public Connection openConnection(DataSourceEntity ds, String databaseName) throws SQLException {
        DriverManager.setLoginTimeout(8);
        try {
            if (ds.getType() == DbType.SQLSERVER) {
                Class.forName("com.microsoft.sqlserver.jdbc.SQLServerDriver");
            } else {
                Class.forName("com.mysql.cj.jdbc.Driver");
            }
        } catch (ClassNotFoundException e) {
            throw new SQLException("JDBC driver not found", e);
        }
        return DriverManager.getConnection(jdbcUrl(ds, databaseName), ds.getUsername(), password(ds));
    }

    public String password(DataSourceEntity ds) {
        return cryptoService.decrypt(ds.getPasswordCipher());
    }

    public void test(DataSourceRequest request) {
        DataSourceEntity temp = new DataSourceEntity();
        temp.setType(request.type());
        temp.setHost(request.host());
        temp.setPort(request.port());
        temp.setDatabaseName(request.databaseName());
        temp.setUsername(request.username());
        temp.setJdbcParams(request.jdbcParams());
        temp.setPasswordCipher(cryptoService.encrypt(request.password() == null ? "" : request.password()));
        test(temp);
    }

    public void test(DataSourceEntity ds) {
        try (Connection connection = openConnection(ds)) {
            if (!connection.isValid(5)) {
                throw new ApiException("连接无效");
            }
        } catch (Exception e) {
            throw new ApiException("连接失败: " + e.getMessage());
        }
    }

    public List<String> listDatabases(Long id) {
        DataSourceEntity ds = find(id);
        if (ds.getType() == DbType.SQLSERVER) {
            return listSqlServerDatabases(ds);
        }
        try (Connection connection = openConnection(ds);
             Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery("SHOW DATABASES")) {
            List<String> result = new ArrayList<>();
            while (rs.next()) {
                String name = rs.getString(1);
                if (!SYSTEM_DATABASES.contains(name.toLowerCase())) {
                    result.add(name);
                }
            }
            return result;
        } catch (Exception e) {
            throw new ApiException("读取数据库列表失败: " + e.getMessage());
        }
    }

    public List<TableInfo> listTables(Long id, String database) {
        DataSourceEntity ds = find(id);
        String db = (database == null || database.isBlank()) ? ds.getDatabaseName() : database;
        if (db == null || db.isBlank()) {
            throw new ApiException("请指定数据库");
        }
        if (ds.getType() == DbType.SQLSERVER) {
            return listSqlServerTables(ds, db);
        }
        String sql = "SELECT TABLE_NAME, TABLE_ROWS, ENGINE, TABLE_COMMENT FROM information_schema.TABLES "
                + "WHERE TABLE_SCHEMA = ? ORDER BY TABLE_NAME";
        try (Connection connection = openConnection(ds);
             PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, db);
            try (ResultSet rs = ps.executeQuery()) {
                List<TableInfo> result = new ArrayList<>();
                while (rs.next()) {
                    long rows = rs.getLong(2);
                    result.add(new TableInfo(rs.getString(1), rs.wasNull() ? null : rows,
                            rs.getString(3), rs.getString(4), null, null));
                }
                return result;
            }
        } catch (Exception e) {
            return listTablesFallback(ds, db);
        }
    }

    private List<TableInfo> listTablesFallback(DataSourceEntity ds, String db) {
        try (Connection connection = openConnection(ds);
             Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery("SHOW TABLES FROM `" + db.replace("`", "``") + "`")) {
            List<TableInfo> result = new ArrayList<>();
            while (rs.next()) {
                result.add(new TableInfo(rs.getString(1), null, null, null, null, null));
            }
            return result;
        } catch (Exception e) {
            throw new ApiException("读取表列表失败: " + e.getMessage());
        }
    }

    public List<ColumnInfo> listColumns(Long id, String database, String table) {
        DataSourceEntity ds = find(id);
        if (ds.getType() == DbType.SQLSERVER) {
            return listSqlServerColumns(ds, database, table);
        }
        String sql = "SELECT COLUMN_NAME, DATA_TYPE, COLUMN_TYPE, IS_NULLABLE, COLUMN_KEY, "
                + "COLUMN_DEFAULT, ORDINAL_POSITION FROM information_schema.COLUMNS "
                + "WHERE TABLE_SCHEMA = ? AND TABLE_NAME = ? ORDER BY ORDINAL_POSITION";
        try (Connection connection = openConnection(ds);
             PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, database);
            ps.setString(2, table);
            try (ResultSet rs = ps.executeQuery()) {
                List<ColumnInfo> result = new ArrayList<>();
                while (rs.next()) {
                    String key = rs.getString(5);
                    boolean pk = key != null && ("PRI".equalsIgnoreCase(key) || "UNI".equalsIgnoreCase(key)
                            || "YES".equalsIgnoreCase(key) || "TRUE".equalsIgnoreCase(key));
                    result.add(new ColumnInfo(
                            rs.getString(1), rs.getString(2), rs.getString(3),
                            "YES".equalsIgnoreCase(rs.getString(4)), pk,
                            rs.getString(6), rs.getInt(7)));
                }
                return result;
            }
        } catch (Exception e) {
            throw new ApiException("读取字段列表失败: " + e.getMessage());
        }
    }

    private List<String> listSqlServerDatabases(DataSourceEntity ds) {
        String sql = "SELECT name FROM sys.databases WHERE database_id > 4 ORDER BY name";
        try (Connection connection = openConnection(ds);
             Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(sql)) {
            List<String> result = new ArrayList<>();
            while (rs.next()) result.add(rs.getString(1));
            return result;
        } catch (Exception e) {
            throw new ApiException("读取数据库列表失败: " + e.getMessage());
        }
    }

    private List<TableInfo> listSqlServerTables(DataSourceEntity ds, String database) {
        String sql = "SELECT TABLE_SCHEMA + '.' + TABLE_NAME AS TABLE_NAME "
                + "FROM INFORMATION_SCHEMA.TABLES WHERE TABLE_CATALOG = ? AND TABLE_TYPE = 'BASE TABLE' "
                + "AND TABLE_SCHEMA NOT IN ('cdc','sys','INFORMATION_SCHEMA') "
                + "AND TABLE_NAME <> 'systranschemas' ORDER BY TABLE_SCHEMA, TABLE_NAME";
        try (Connection connection = openConnection(ds)) {
            // SQL Server 的 INFORMATION_SCHEMA 只包含当前库；连接串里的库不一定是用户选中的库，
            // 必须切到目标库，否则 TABLE_CATALOG 过滤永远查不到表。
            useDatabase(connection, database);
            Map<String, String[]> keyColumns = sqlServerKeyColumns(connection, database);
            try (PreparedStatement ps = connection.prepareStatement(sql)) {
                ps.setString(1, database);
                try (ResultSet rs = ps.executeQuery()) {
                    List<TableInfo> result = new ArrayList<>();
                    while (rs.next()) {
                        String name = rs.getString(1);
                        String[] keys = keyColumns.getOrDefault(name, new String[2]);
                        result.add(new TableInfo(name, null, "TABLE", null, keys[0], keys[1]));
                    }
                    return result;
                }
            }
        } catch (Exception e) {
            throw new ApiException("读取表列表失败: " + e.getMessage());
        }
    }

    /** 每张表实际存在的 uGUID / id 列名（保留原始大小写），用于界面按业务主键筛选。 */
    private Map<String, String[]> sqlServerKeyColumns(Connection connection, String database) throws SQLException {
        String sql = "SELECT TABLE_SCHEMA + '.' + TABLE_NAME, COLUMN_NAME "
                + "FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_CATALOG = ? "
                + "AND LOWER(COLUMN_NAME) IN ('uguid','id')";
        Map<String, String[]> result = new HashMap<>();
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, database);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String table = rs.getString(1);
                    String column = rs.getString(2);
                    String[] keys = result.computeIfAbsent(table, k -> new String[2]);
                    if (column.equalsIgnoreCase("uguid")) {
                        keys[0] = column;
                    } else if (column.equalsIgnoreCase("id")) {
                        keys[1] = column;
                    }
                }
            }
        }
        return result;
    }

    private void useDatabase(Connection connection, String database) throws SQLException {
        if (database == null || database.isBlank()) {
            return;
        }
        String current = connection.getCatalog();
        if (current == null || !current.equalsIgnoreCase(database)) {
            connection.setCatalog(database);
        }
    }

    private List<ColumnInfo> listSqlServerColumns(DataSourceEntity ds, String database, String table) {
        String schema = "dbo";
        String tableName = table;
        int dot = table.indexOf('.');
        if (dot > 0) {
            schema = table.substring(0, dot);
            tableName = table.substring(dot + 1);
        }
        String pkSql = "SELECT k.COLUMN_NAME FROM INFORMATION_SCHEMA.TABLE_CONSTRAINTS t "
                + "JOIN INFORMATION_SCHEMA.KEY_COLUMN_USAGE k "
                + "ON t.CONSTRAINT_NAME = k.CONSTRAINT_NAME AND t.TABLE_SCHEMA = k.TABLE_SCHEMA "
                + "WHERE t.CONSTRAINT_TYPE = 'PRIMARY KEY' AND k.TABLE_CATALOG = ? "
                + "AND k.TABLE_SCHEMA = ? AND k.TABLE_NAME = ?";
        String colSql = "SELECT COLUMN_NAME, DATA_TYPE, DATA_TYPE, IS_NULLABLE, COLUMN_DEFAULT, ORDINAL_POSITION "
                + "FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_CATALOG = ? AND TABLE_SCHEMA = ? AND TABLE_NAME = ? "
                + "ORDER BY ORDINAL_POSITION";
        try (Connection connection = openConnection(ds)) {
            useDatabase(connection, database);
            try (PreparedStatement pk = connection.prepareStatement(pkSql);
                 PreparedStatement cols = connection.prepareStatement(colSql)) {
                pk.setString(1, database);
                pk.setString(2, schema);
                pk.setString(3, tableName);
                java.util.Set<String> primaryKeys = new java.util.HashSet<>();
                try (ResultSet rs = pk.executeQuery()) {
                    while (rs.next()) primaryKeys.add(rs.getString(1).toUpperCase());
                }
                cols.setString(1, database);
                cols.setString(2, schema);
                cols.setString(3, tableName);
                try (ResultSet rs = cols.executeQuery()) {
                    List<ColumnInfo> result = new ArrayList<>();
                    while (rs.next()) {
                        String name = rs.getString(1);
                        result.add(new ColumnInfo(name, rs.getString(2), rs.getString(3),
                                "YES".equalsIgnoreCase(rs.getString(4)),
                                primaryKeys.contains(name.toUpperCase()),
                                rs.getString(5), rs.getInt(6)));
                    }
                    return result;
                }
            }
        } catch (Exception e) {
            throw new ApiException("读取字段列表失败: " + e.getMessage());
        }
    }

    public String httpEndpoint(DataSourceEntity ds) {
        int port = ds.getHttpPort() == null ? 8030 : ds.getHttpPort();
        return ds.getHost() + ":" + port;
    }
}
