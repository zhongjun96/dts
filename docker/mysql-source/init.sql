SET NAMES utf8mb4;
SET SESSION cte_max_recursion_depth = 200000;

CREATE DATABASE IF NOT EXISTS demo DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci;
USE demo;

CREATE TABLE IF NOT EXISTS customers (
  id BIGINT NOT NULL,
  tenant_id BIGINT NOT NULL,
  name VARCHAR(64) NOT NULL,
  phone VARCHAR(32) DEFAULT NULL,
  level INT NOT NULL DEFAULT 0,
  created_at DATETIME(3) NOT NULL,
  updated_at DATETIME(3) NOT NULL,
  PRIMARY KEY (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS orders (
  id BIGINT NOT NULL,
  tenant_id BIGINT NOT NULL,
  customer_id BIGINT NOT NULL,
  order_no VARCHAR(40) NOT NULL,
  amount DECIMAL(14,2) NOT NULL,
  status TINYINT NOT NULL,
  remark JSON DEFAULT NULL,
  created_at DATETIME(3) NOT NULL,
  updated_at DATETIME(3) NOT NULL,
  PRIMARY KEY (id),
  KEY idx_tenant_updated (tenant_id, updated_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS order_items (
  id BIGINT NOT NULL,
  order_id BIGINT NOT NULL,
  sku VARCHAR(40) NOT NULL,
  qty INT NOT NULL,
  price DECIMAL(12,2) NOT NULL,
  created_at DATETIME(3) NOT NULL,
  updated_at DATETIME(3) NOT NULL,
  PRIMARY KEY (id),
  KEY idx_order (order_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS products (
  id BIGINT NOT NULL,
  tenant_id BIGINT NOT NULL,
  sku VARCHAR(40) NOT NULL,
  name VARCHAR(120) NOT NULL,
  price DECIMAL(12,2) NOT NULL,
  enabled TINYINT NOT NULL DEFAULT 1,
  created_at DATETIME(3) NOT NULL,
  updated_at DATETIME(3) NOT NULL,
  PRIMARY KEY (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS ddl_test (
  id BIGINT NOT NULL,
  tenant_id BIGINT NOT NULL,
  name VARCHAR(64) NOT NULL,
  amount DECIMAL(12,2) NOT NULL DEFAULT 0.00,
  created_at DATETIME(3) NOT NULL,
  updated_at DATETIME(3) NOT NULL,
  PRIMARY KEY (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

INSERT INTO customers (id, tenant_id, name, phone, level, created_at, updated_at)
WITH RECURSIVE seq(n) AS (
  SELECT 1 UNION ALL SELECT n + 1 FROM seq WHERE n < 10000
)
SELECT n,
       IF(n % 3 = 0, 1001, IF(n % 3 = 1, 1002, 1003)),
       CONCAT('customer-', n),
       CONCAT('138', LPAD(n, 8, '0')),
       n % 5,
       NOW(3) - INTERVAL (n % 30) DAY,
       NOW(3) - INTERVAL (n % 30) DAY
FROM seq;

INSERT INTO products (id, tenant_id, sku, name, price, enabled, created_at, updated_at)
WITH RECURSIVE seq(n) AS (
  SELECT 1 UNION ALL SELECT n + 1 FROM seq WHERE n < 5000
)
SELECT n,
       IF(n % 2 = 0, 1001, 1002),
       CONCAT('SKU-', LPAD(n, 6, '0')),
       CONCAT('product-', n),
       ROUND(10 + (n % 900) * 1.25, 2),
       1,
       NOW(3) - INTERVAL (n % 20) DAY,
       NOW(3) - INTERVAL (n % 20) DAY
FROM seq;

INSERT INTO orders (id, tenant_id, customer_id, order_no, amount, status, remark, created_at, updated_at)
WITH RECURSIVE seq(n) AS (
  SELECT 1 UNION ALL SELECT n + 1 FROM seq WHERE n < 50000
)
SELECT n,
       IF(n % 3 = 0, 1001, IF(n % 3 = 1, 1002, 1003)),
       (n % 10000) + 1,
       CONCAT('ORD', LPAD(n, 10, '0')),
       ROUND(20 + (n % 5000) * 0.37, 2),
       n % 6,
       JSON_OBJECT('source', 'seed', 'n', n),
       NOW(3) - INTERVAL (n % 60) DAY,
       NOW(3) - INTERVAL (n % 60) DAY
FROM seq;

INSERT INTO order_items (id, order_id, sku, qty, price, created_at, updated_at)
WITH RECURSIVE seq(n) AS (
  SELECT 1 UNION ALL SELECT n + 1 FROM seq WHERE n < 100000
)
SELECT n,
       (n % 50000) + 1,
       CONCAT('SKU-', LPAD((n % 5000) + 1, 6, '0')),
       (n % 5) + 1,
       ROUND(10 + (n % 900) * 1.25, 2),
       NOW(3) - INTERVAL (n % 60) DAY,
       NOW(3) - INTERVAL (n % 60) DAY
FROM seq;

INSERT INTO ddl_test (id, tenant_id, name, amount, created_at, updated_at) VALUES
  (1, 1001, 'alpha', 10.00, NOW(3), NOW(3)),
  (2, 1002, 'beta', 20.00, NOW(3), NOW(3)),
  (3, 1001, 'gamma', 30.00, NOW(3), NOW(3));

-- 100 张小表，用于验证批量映射和元数据浏览
DROP PROCEDURE IF EXISTS create_small_tables;
DELIMITER //
CREATE PROCEDURE create_small_tables()
BEGIN
  DECLARE i INT DEFAULT 1;
  DECLARE tname VARCHAR(64);
  WHILE i <= 100 DO
    SET tname = CONCAT('t_', LPAD(i, 3, '0'));
    SET @ddl = CONCAT('CREATE TABLE IF NOT EXISTS `', tname, '` (',
      'id BIGINT NOT NULL, tenant_id BIGINT NOT NULL, name VARCHAR(64), ',
      'amount DECIMAL(12,2), created_at DATETIME(3), updated_at DATETIME(3), PRIMARY KEY (id)) ',
      'ENGINE=InnoDB DEFAULT CHARSET=utf8mb4');
    PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
    SET @ins = CONCAT('INSERT INTO `', tname, '` VALUES ',
      '(1, 1001, ''a'', 1.00, NOW(3), NOW(3)),',
      '(2, 1002, ''b'', 2.00, NOW(3), NOW(3)),',
      '(3, 1001, ''c'', 3.00, NOW(3), NOW(3))');
    PREPARE stmt FROM @ins; EXECUTE stmt; DEALLOCATE PREPARE stmt;
    SET i = i + 1;
  END WHILE;
END//
DELIMITER ;
CALL create_small_tables();
DROP PROCEDURE create_small_tables;

CREATE USER IF NOT EXISTS 'dts'@'%' IDENTIFIED BY 'dts123456';
GRANT SELECT, RELOAD, SHOW DATABASES, REPLICATION SLAVE, REPLICATION CLIENT ON *.* TO 'dts'@'%';
GRANT ALL PRIVILEGES ON demo.* TO 'dts'@'%';
FLUSH PRIVILEGES;
