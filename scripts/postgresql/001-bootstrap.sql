\set ON_ERROR_STOP on
-- 仅由空白项目数据库的引导管理员执行，运行账号不持有此权限。
\getenv database POSTGRES_DB
\getenv migration_password COMMERCE_PG_MIGRATION_PASSWORD
\getenv app_password COMMERCE_DB_PASSWORD
\getenv query_password COMMERCE_QUERY_PASSWORD
\getenv reference_password COMMERCE_REFERENCE_PASSWORD
\getenv facts_password COMMERCE_FACTS_PASSWORD
\getenv eval_query_password COMMERCE_EVAL_QUERY_PASSWORD

CREATE ROLE commerce_migrator LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOINHERIT NOBYPASSRLS PASSWORD :'migration_password';
CREATE ROLE commerce_app LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOINHERIT NOBYPASSRLS PASSWORD :'app_password';
CREATE ROLE commerce_query LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOINHERIT NOBYPASSRLS PASSWORD :'query_password';
CREATE ROLE commerce_reference LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOINHERIT NOBYPASSRLS PASSWORD :'reference_password';
CREATE ROLE commerce_facts LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOINHERIT NOBYPASSRLS PASSWORD :'facts_password';
CREATE ROLE commerce_eval_query LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOINHERIT NOBYPASSRLS PASSWORD :'eval_query_password';
REVOKE ALL ON DATABASE :"database" FROM PUBLIC;
GRANT CONNECT ON DATABASE :"database" TO commerce_migrator, commerce_app, commerce_query, commerce_reference, commerce_facts, commerce_eval_query;
REVOKE ALL ON SCHEMA public FROM PUBLIC;
CREATE SCHEMA commerce AUTHORIZATION commerce_migrator;
CREATE SCHEMA knowledge AUTHORIZATION commerce_migrator;
CREATE SCHEMA analytics_query AUTHORIZATION commerce_migrator;
CREATE SCHEMA evaluation AUTHORIZATION commerce_migrator;
CREATE SCHEMA evaluation_facts AUTHORIZATION commerce_migrator;
CREATE SCHEMA evaluation_query AUTHORIZATION commerce_migrator;
CREATE EXTENSION vector WITH SCHEMA knowledge;
GRANT USAGE ON SCHEMA commerce, knowledge, evaluation, analytics_query TO commerce_app;
GRANT USAGE ON SCHEMA analytics_query TO commerce_query;
GRANT USAGE ON SCHEMA evaluation_query TO commerce_eval_query, commerce_reference;
GRANT USAGE ON SCHEMA evaluation_facts TO commerce_facts;
ALTER DEFAULT PRIVILEGES FOR ROLE commerce_migrator IN SCHEMA commerce, knowledge, evaluation GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO commerce_app;
ALTER DEFAULT PRIVILEGES FOR ROLE commerce_migrator IN SCHEMA commerce, knowledge, evaluation GRANT USAGE, SELECT ON SEQUENCES TO commerce_app;
ALTER DEFAULT PRIVILEGES FOR ROLE commerce_migrator IN SCHEMA analytics_query GRANT SELECT ON TABLES TO commerce_query, commerce_app;
ALTER DEFAULT PRIVILEGES FOR ROLE commerce_migrator IN SCHEMA evaluation_query GRANT SELECT ON TABLES TO commerce_eval_query, commerce_reference;
ALTER DEFAULT PRIVILEGES FOR ROLE commerce_migrator IN SCHEMA evaluation_facts GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO commerce_facts;
ALTER DEFAULT PRIVILEGES FOR ROLE commerce_migrator IN SCHEMA evaluation_facts GRANT USAGE, SELECT ON SEQUENCES TO commerce_facts;
ALTER DEFAULT PRIVILEGES FOR ROLE commerce_migrator REVOKE EXECUTE ON FUNCTIONS FROM PUBLIC;
ALTER ROLE commerce_migrator IN DATABASE :"database" SET search_path = pg_catalog, commerce, knowledge, evaluation;
ALTER ROLE commerce_app IN DATABASE :"database" SET search_path = pg_catalog, commerce, knowledge, evaluation;
ALTER ROLE commerce_query IN DATABASE :"database" SET search_path = pg_catalog, analytics_query;
ALTER ROLE commerce_reference IN DATABASE :"database" SET search_path = pg_catalog, evaluation_query;
ALTER ROLE commerce_eval_query IN DATABASE :"database" SET search_path = pg_catalog, evaluation_query;
ALTER ROLE commerce_facts IN DATABASE :"database" SET search_path = pg_catalog, evaluation_facts;
ALTER ROLE commerce_query SET default_transaction_read_only = on;
ALTER ROLE commerce_reference SET default_transaction_read_only = on;
ALTER ROLE commerce_eval_query SET default_transaction_read_only = on;
ALTER ROLE commerce_app SET timezone = 'UTC';
ALTER ROLE commerce_migrator SET timezone = 'UTC';
