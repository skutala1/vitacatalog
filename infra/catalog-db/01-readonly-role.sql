-- SELECT-only role for tools that inspect the local catalog database (catalog-db-mcp).
-- Local environment setup, not application schema, so it is not a Flyway migration.
--
-- PostgreSQL runs this only when the data volume is empty. For an existing volume, run it
-- by hand (see infra/README.md). It is safe to run again.
\set ON_ERROR_STOP on
\getenv readonly_password CATALOG_READONLY_PASSWORD

BEGIN;

SELECT 'CREATE ROLE catalog_readonly'
WHERE NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'catalog_readonly') \gexec

ALTER ROLE catalog_readonly WITH LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS
    CONNECTION LIMIT 10 PASSWORD :'readonly_password';

-- The grants below are the boundary. These settings are only defaults: a session can change them.
ALTER ROLE catalog_readonly SET default_transaction_read_only = on;
ALTER ROLE catalog_readonly SET statement_timeout = '15s';

-- PUBLIC can create temporary tables by default, and every role inherits that.
REVOKE TEMPORARY ON DATABASE catalog FROM PUBLIC;

GRANT CONNECT ON DATABASE catalog TO catalog_readonly;
GRANT USAGE ON SCHEMA public TO catalog_readonly;
GRANT SELECT ON ALL TABLES IN SCHEMA public TO catalog_readonly;
-- Tables that Flyway creates later (it connects as catalog).
ALTER DEFAULT PRIVILEGES FOR ROLE catalog IN SCHEMA public GRANT SELECT ON TABLES TO catalog_readonly;

COMMIT;
