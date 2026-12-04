IF DB_ID('demo_mssql') IS NULL CREATE DATABASE demo_mssql;
GO
USE demo_mssql;
GO
IF NOT EXISTS (SELECT 1 FROM sys.tables WHERE name='orders')
BEGIN
  CREATE TABLE dbo.orders (
    id BIGINT NOT NULL PRIMARY KEY,
    tenant_id BIGINT NOT NULL,
    customer_id BIGINT NOT NULL,
    amount DECIMAL(14,2) NOT NULL,
    status INT NOT NULL,
    created_at DATETIME2(3) NOT NULL,
    updated_at DATETIME2(3) NOT NULL
  );
  CREATE TABLE dbo.customers (
    id BIGINT NOT NULL PRIMARY KEY,
    tenant_id BIGINT NOT NULL,
    name NVARCHAR(64) NOT NULL,
    created_at DATETIME2(3) NOT NULL
  );
  CREATE TABLE dbo.ddl_test (
    id BIGINT NOT NULL PRIMARY KEY,
    tenant_id BIGINT NOT NULL,
    name NVARCHAR(64) NULL,
    amount DECIMAL(12,2) NULL,
    created_at DATETIME2(3) NOT NULL
  );
END
GO
IF NOT EXISTS (SELECT 1 FROM dbo.orders)
BEGIN
  INSERT INTO dbo.orders (id,tenant_id,customer_id,amount,status,created_at,updated_at)
  SELECT TOP (5000) n,
         CASE WHEN n % 3 = 0 THEN 1001 WHEN n % 3 = 1 THEN 1002 ELSE 1003 END,
         (n % 1000) + 1,
         CAST(20 + (n % 5000) * 0.37 AS DECIMAL(14,2)),
         n % 6,
         DATEADD(second, -n, SYSUTCDATETIME()),
         DATEADD(second, -n, SYSUTCDATETIME())
  FROM (SELECT ROW_NUMBER() OVER (ORDER BY (SELECT NULL)) AS n
        FROM sys.all_objects a CROSS JOIN sys.all_objects b) x;

  INSERT INTO dbo.customers (id,tenant_id,name,created_at)
  SELECT TOP (1000) n,
         CASE WHEN n % 3 = 0 THEN 1001 WHEN n % 3 = 1 THEN 1002 ELSE 1003 END,
         CONCAT('customer-', n),
         DATEADD(second, -n, SYSUTCDATETIME())
  FROM (SELECT ROW_NUMBER() OVER (ORDER BY (SELECT NULL)) AS n
        FROM sys.all_objects a) x;

  INSERT INTO dbo.ddl_test (id,tenant_id,name,amount,created_at) VALUES
    (1,1001,N'alpha',10.00,SYSUTCDATETIME()),
    (2,1002,N'beta',20.00,SYSUTCDATETIME()),
    (3,1001,N'gamma',30.00,SYSUTCDATETIME());
END
GO
IF NOT EXISTS (SELECT 1 FROM sys.databases WHERE name='demo_mssql' AND is_cdc_enabled=1)
  EXEC sys.sp_cdc_enable_db;
GO
IF NOT EXISTS (SELECT 1 FROM cdc.change_tables WHERE source_object_id = OBJECT_ID('dbo.orders'))
  EXEC sys.sp_cdc_enable_table @source_schema=N'dbo', @source_name=N'orders', @role_name=NULL, @supports_net_changes=0;
IF NOT EXISTS (SELECT 1 FROM cdc.change_tables WHERE source_object_id = OBJECT_ID('dbo.customers'))
  EXEC sys.sp_cdc_enable_table @source_schema=N'dbo', @source_name=N'customers', @role_name=NULL, @supports_net_changes=0;
IF NOT EXISTS (SELECT 1 FROM cdc.change_tables WHERE source_object_id = OBJECT_ID('dbo.ddl_test'))
  EXEC sys.sp_cdc_enable_table @source_schema=N'dbo', @source_name=N'ddl_test', @role_name=NULL, @supports_net_changes=0;
GO
SELECT COUNT(*) AS orders FROM dbo.orders;
SELECT COUNT(*) AS customers FROM dbo.customers;
EXEC sys.sp_cdc_help_change_data_capture;
GO
