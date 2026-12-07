\set ON_ERROR_STOP on
--
-- 01-roles.sql
--
-- Creates (or re-sets) the two login roles used by the application.
--
--   :migrator_role  Owns the database and schemas and runs Flyway DDL. Not used at runtime.
--   :runtime_role   The application's runtime login. Not a superuser, cannot bypass RLS,
--                   cannot create objects. Receives DML rights in 03-grants.sql.
--
-- Required psql variables: migrator_role, migrator_password, runtime_role, runtime_password
-- Run as a superuser (or a role with CREATEROLE), connected to the 'postgres' database.
-- Idempotent: passwords are reset to the supplied values on every run.
--

-- Local development superuser 'postgres' (password 'postgres'). Created on a fresh volume only.
-- Change the password before any shared use.
SELECT format('CREATE ROLE %I LOGIN SUPERUSER PASSWORD %L', 'postgres', 'postgres')
WHERE NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'postgres')
\gexec

ALTER ROLE postgres LOGIN SUPERUSER PASSWORD 'postgres';

SELECT format('CREATE ROLE %I LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOBYPASSRLS PASSWORD %L',
              :'migrator_role', :'migrator_password')
WHERE NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = :'migrator_role')
\gexec

SELECT format('ALTER ROLE %I LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOBYPASSRLS PASSWORD %L',
              :'migrator_role', :'migrator_password')
\gexec

SELECT format('CREATE ROLE %I LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOBYPASSRLS PASSWORD %L',
              :'runtime_role', :'runtime_password')
WHERE NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = :'runtime_role')
\gexec

SELECT format('ALTER ROLE %I LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOBYPASSRLS PASSWORD %L',
              :'runtime_role', :'runtime_password')
\gexec