\set ON_ERROR_STOP on
--
-- 02-database.sql
--
-- Creates the application database, owned by the migrator role.
--
-- Required psql variables: app_db, migrator_role
-- Run connected to the 'postgres' database. Idempotent.
--

SELECT format('CREATE DATABASE %I OWNER %I', :'app_db', :'migrator_role')
WHERE NOT EXISTS (SELECT 1 FROM pg_database WHERE datname = :'app_db')
\gexec

SELECT format('ALTER DATABASE %I OWNER TO %I', :'app_db', :'migrator_role')
\gexec
