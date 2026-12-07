-- Fixture for the table editor test guide (docs/testing/TABLE_EDITOR_TESTING.md).
-- Written for H2 2.x (an embedded file database needs no server). Synthetic demo data only.
-- Connect with DATABASE_TO_LOWER=TRUE in the JDBC URL so names stay lower case, as the guide spells them.
-- Run it with Lattice's Run SQL script… on a disposable H2 connection; it drops and recreates the shop schema.

DROP SCHEMA IF EXISTS shop CASCADE;
CREATE SCHEMA shop;

CREATE TABLE shop.statuses (
    code VARCHAR(20) PRIMARY KEY
);
INSERT INTO shop.statuses (code) VALUES ('active'), ('inactive'), ('paused');

-- 15 columns: a generated key, a foreign key, nullable and NOT NULL columns, defaults, a generated column,
-- long text, JSON-shaped text and binary, so every grid state and the record view have something to show.
CREATE TABLE shop.customers (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    name VARCHAR(120) NOT NULL,
    email VARCHAR(180),
    phone VARCHAR(40),
    status VARCHAR(20) DEFAULT 'active' NOT NULL REFERENCES shop.statuses (code),
    balance DECIMAL(10, 2) DEFAULT 0 NOT NULL,
    balance_cents DECIMAL(12, 0) GENERATED ALWAYS AS (balance * 100),
    country CHAR(2) NOT NULL,
    city VARCHAR(80),
    postcode VARCHAR(20),
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP NOT NULL,
    updated_at TIMESTAMP,
    notes CLOB,
    preferences VARCHAR(400),
    avatar VARBINARY(64)
);

INSERT INTO shop.customers (id, name, email, phone, status, balance, country, city, postcode, created_at, updated_at, notes, preferences, avatar) VALUES
(1001, 'Amelia Brooks',    'amelia@example.com',    '+44 20 7946 0100', 'active',   240.50, 'GB', 'London',      'EC1A 1BB', TIMESTAMP '2026-01-10 09:30:00', NULL, NULL, '{"newsletter": true, "locale": "en-GB", "theme": "dark"}', X'89504E470D0A1A0A0000000D'),
(1002, 'Liam Chen',        'liam@example.com',      NULL,               'active',     0.00, 'SG', 'Singapore',   '018956',   TIMESTAMP '2026-02-11 09:31:00', TIMESTAMP '2026-11-21 16:05:00', NULL, '{"newsletter": false, "locale": "en-GB", "theme": "light"}', NULL),
(1003, 'Sofia Patel',      'sofia@example.com',     '+44 20 7946 0114', 'active',     0.00, 'IN', 'Pune',        '411001',   TIMESTAMP '2026-03-12 09:32:00', NULL, NULL, '{"newsletter": true, "locale": "en-GB", "theme": "light"}', NULL),
(1004, 'Noah Williams',    NULL,                    '+44 20 7946 0121', 'active',   240.50, 'US', 'Austin',      '78701',    TIMESTAMP '2026-04-13 09:33:00', TIMESTAMP '2026-11-23 16:05:00', NULL, '{"newsletter": false, "locale": "en-GB", "theme": "dark"}', X'89504E470D0A1A0A0000000D'),
(1005, 'Olivia Reyes',     'olivia@example.com',    '+44 20 7946 0128', 'inactive',   0.00, 'MX', 'Guadalajara', '44100',    TIMESTAMP '2026-05-14 09:34:00', NULL,
       'Asked to pause the subscription while travelling; reopen in March. Prefers email over phone. Second account under olivia.r@example.org was merged into this one.',
       '{"newsletter": true, "locale": "es-MX", "theme": "light"}', NULL),
(1006, 'Ethan Kim',        'ethan@example.com',     NULL,               'active',     0.00, 'KR', 'Seoul',       '04524',    TIMESTAMP '2026-06-15 09:35:00', TIMESTAMP '2026-11-25 16:05:00', NULL, '{"newsletter": false, "locale": "en-GB", "theme": "dark"}', NULL),
(1007, 'Isabella Rossi',   'isabella@example.com',  '+44 20 7946 0142', 'active',   240.50, 'IT', 'Bologna',     '40121',    TIMESTAMP '2026-07-16 09:30:00', NULL, NULL, '{"newsletter": true, "locale": "en-GB", "theme": "light"}', X'89504E470D0A1A0A0000000D'),
(1008, 'Lucas Martin',     'lucas@example.com',     '+44 20 7946 0149', 'active',     0.00, 'FR', 'Lyon',        '69002',    TIMESTAMP '2026-08-17 09:31:00', TIMESTAMP '2026-11-27 16:05:00', NULL, '{"newsletter": false, "locale": "en-GB", "theme": "light"}', NULL),
(1009, 'Mia Thompson',     'mia@example.com',       '+44 20 7946 0156', 'active',     0.00, 'AU', 'Perth',       '6000',     TIMESTAMP '2026-09-18 09:32:00', NULL, NULL, '{"newsletter": true, "locale": "en-GB", "theme": "dark"}', NULL),
(1010, 'Aiden Davis',      'aiden@example.com',     NULL,               'active',   240.50, 'CA', 'Toronto',     'M5V 2T6',  TIMESTAMP '2026-01-10 09:33:00', TIMESTAMP '2026-11-20 16:05:00', NULL, '{"newsletter": false, "locale": "en-GB", "theme": "light"}', X'89504E470D0A1A0A0000000D'),
(1011, 'Charlotte Wilson', 'charlotte@example.com', '+44 20 7946 0170', 'active',     0.00, 'NZ', 'Wellington',  '6011',     TIMESTAMP '2026-02-11 09:34:00', NULL, NULL, '{"newsletter": true, "locale": "en-GB", "theme": "light"}', NULL),
(1012, 'Leo Garcia',       'leo@example.com',       '+44 20 7946 0177', 'active',     0.00, 'ES', 'Valencia',    '46001',    TIMESTAMP '2026-03-12 09:35:00', TIMESTAMP '2026-11-22 16:05:00', NULL, '{"newsletter": false, "locale": "en-GB", "theme": "dark"}', NULL);
ALTER TABLE shop.customers ALTER COLUMN id RESTART WITH 2000;

-- 250 rows, more than one page at the default page size of 100, for paging, paste past the page and find scope.
CREATE TABLE shop.orders (
    id BIGINT PRIMARY KEY,
    customer_id BIGINT NOT NULL REFERENCES shop.customers (id),
    total DECIMAL(10, 2) NOT NULL,
    note VARCHAR(80)
);
INSERT INTO shop.orders (id, customer_id, total, note)
SELECT "X", 1001 + MOD("X", 12), CAST(MOD("X" * 37, 10000) AS DECIMAL(10, 2)) / 100, CASE WHEN MOD("X", 5) = 0 THEN NULL ELSE 'order ' || "X" END
FROM SYSTEM_RANGE(1, 250);

-- No primary key: rows can be read but not updated by key (SQL UPDATE copy is refused, edits cannot be committed).
CREATE TABLE shop.event_log (
    happened_at TIMESTAMP NOT NULL,
    message VARCHAR(200)
);
INSERT INTO shop.event_log (happened_at, message) VALUES
(TIMESTAMP '2026-11-01 08:00:00', 'import started'),
(TIMESTAMP '2026-11-01 08:05:00', 'import finished');

-- A view is read-only in the table editor.
CREATE VIEW shop.active_customers AS SELECT id, name, email FROM shop.customers WHERE status = 'active';
