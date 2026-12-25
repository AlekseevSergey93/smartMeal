-- Run using the bootstrap postgres account. The application owns the tables and the views.
BEGIN;
SELECT 'CREATE ROLE smartmeal_cover LOGIN' WHERE NOT EXISTS (
   SELECT FROM pg_roles WHERE rolname='smartmeal_cover'
) \gexec
ALTER ROLE smartmeal_cover LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS PASSWORD :'cover_pw';
ALTER ROLE smartmeal_cover SET statement_timeout='45s';
GRANT CONNECT ON DATABASE smart_meal TO smartmeal_cover;
GRANT USAGE ON SCHEMA public TO smartmeal_cover;
GRANT SELECT ON catalog_cover_input,catalog_cover_recipe TO smartmeal_cover;
GRANT SELECT,INSERT,UPDATE ON catalog_cover_search,catalog_cover_limit TO smartmeal_cover;
GRANT USAGE ON SCHEMA monitoring TO smartmeal_grafana;
GRANT SELECT ON monitoring.cover_search,monitoring.cover_limits TO smartmeal_grafana;
DO $$
BEGIN
    IF has_table_privilege('smartmeal_cover','recipe','SELECT,INSERT,UPDATE,DELETE')
       OR has_table_privilege('smartmeal_cover','catalog_image_job','INSERT,UPDATE,DELETE') THEN
        RAISE EXCEPTION 'Unexpected permissions for cover worker';
    END IF;
END $$;
COMMIT;
