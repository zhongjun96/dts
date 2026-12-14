package com.zj.dts.service;

import com.zj.dts.config.DtsProperties;
import com.zj.dts.domain.DataSourceEntity;
import com.zj.dts.domain.DbType;
import com.zj.dts.domain.StartupMode;
import com.zj.dts.domain.SyncTaskEntity;
import com.zj.dts.domain.TableMappingEntity;
import com.zj.dts.web.dto.ColumnInfo;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class MysqlSqlBuilderTest {

    @Test
    void buildsMysqlToMysqlScript() throws Exception {
        DataSourceService dataSourceService = mock(DataSourceService.class);
        when(dataSourceService.listColumns(1L, "shop", "orders")).thenReturn(List.of(
                new ColumnInfo("id", "bigint", "bigint", false, true, null, 1),
                new ColumnInfo("name", "varchar", "varchar(64)", true, false, null, 2),
                new ColumnInfo("amount", "decimal", "decimal(10,2)", true, false, null, 3),
                new ColumnInfo("created_at", "datetime", "datetime(3)", true, false, null, 4),
                new ColumnInfo("updated_at", "timestamp", "timestamp", true, false, null, 5),
                new ColumnInfo("note", "text", "text", true, false, null, 6),
                new ColumnInfo("flag", "tinyint", "tinyint(1)", true, false, null, 7),
                new ColumnInfo("code", "enum", "enum('a','b')", true, false, null, 8)
        ));
        when(dataSourceService.password(any())).thenReturn("p'w");
        when(dataSourceService.jdbcUrl(any(), any())).thenReturn("jdbc:mysql://target:3306/shop");

        Connection connection = mock(Connection.class);
        PreparedStatement statement = mock(PreparedStatement.class);
        ResultSet resultSet = mock(ResultSet.class);
        when(dataSourceService.openConnection(any(DataSourceEntity.class))).thenReturn(connection);
        when(connection.prepareStatement(anyString())).thenReturn(statement);
        when(statement.executeQuery()).thenReturn(resultSet);
        when(resultSet.next()).thenReturn(true, false);
        when(resultSet.getString(1)).thenReturn("id");

        DtsProperties properties = new DtsProperties();
        properties.setSqlLibDir("/nonexistent/dts-sql-lib");
        MysqlSqlBuilder builder = new MysqlSqlBuilder(dataSourceService, properties);
        String sql = builder.build(task(), source(), target());

        assertTrue(sql.contains("SET 'pipeline.name' = 'dts-task-7';"), sql);
        assertTrue(sql.contains("'connector' = 'mysql-cdc'"), sql);
        assertTrue(sql.contains("'connector' = 'jdbc'"), sql);
        assertTrue(sql.contains("'database-name' = 'shop'"), sql);
        assertTrue(sql.contains("'table-name' = 'orders'"), sql);
        assertTrue(sql.contains("'url' = 'jdbc:mysql://target:3306/shop'"), sql);
        assertTrue(sql.contains("'password' = 'p''w'"), sql);
        assertTrue(sql.contains("`amount` DECIMAL(10, 2)"), sql);
        assertTrue(sql.contains("`created_at` TIMESTAMP(3)"), sql);
        assertTrue(sql.contains("`updated_at` TIMESTAMP_LTZ(0)"), sql);
        assertTrue(sql.contains("`flag` BOOLEAN"), sql);
        assertTrue(sql.contains("`code` STRING"), sql);
        assertTrue(sql.contains("PRIMARY KEY (`id`) NOT ENFORCED"), sql);
        // JDBC sink 不支持 TIMESTAMP_LTZ，写入前按会话时区转成 TIMESTAMP
        assertTrue(sql.contains("CAST(`updated_at` AS TIMESTAMP(0))"), sql);
        assertTrue(sql.contains("EXECUTE STATEMENT SET"), sql);
        assertTrue(sql.contains("INSERT INTO `dts_dst_0`"), sql);
        // 没有配置 sql-lib 目录时不写 pipeline.jars
        assertFalse(sql.contains("pipeline.jars"));
    }

    private SyncTaskEntity task() {
        SyncTaskEntity task = new SyncTaskEntity();
        task.setId(7L);
        task.setName("shop -> shop");
        task.setSourceId(1L);
        task.setTargetId(2L);
        task.setStartupMode(StartupMode.INITIAL);
        task.setParallelism(1);
        task.setCheckpointIntervalMs(5000);
        TableMappingEntity mapping = new TableMappingEntity();
        mapping.setSourceDatabase("shop");
        mapping.setSourceTable("orders");
        mapping.setTargetDatabase("shop");
        mapping.setTargetTable("orders");
        mapping.setEnabled(true);
        task.getTableMappings().add(mapping);
        return task;
    }

    private DataSourceEntity source() {
        DataSourceEntity source = new DataSourceEntity();
        source.setId(1L);
        source.setType(DbType.MYSQL);
        source.setHost("source");
        source.setPort(3306);
        source.setUsername("reader");
        return source;
    }

    private DataSourceEntity target() {
        DataSourceEntity target = new DataSourceEntity();
        target.setId(2L);
        target.setType(DbType.MYSQL);
        target.setHost("target");
        target.setPort(3306);
        target.setUsername("writer");
        return target;
    }
}
