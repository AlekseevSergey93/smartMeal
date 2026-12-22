-- Invoked by the official PostgreSQL entrypoint on an empty volume only.
\getenv app_password SMARTMEAL_DB_PASSWORD
CREATE ROLE smart_meal LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE PASSWORD :'app_password';
CREATE DATABASE smart_meal OWNER smart_meal;
