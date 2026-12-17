-- Only for installations of V8 from before d8ea6cc. Run offline, after a backup.
-- Bring the type constraint in line with V8 while retaining the retired source and all of its data.
DO $$
BEGIN
    IF NOT EXISTS (SELECT FROM flyway_schema_history WHERE version = '8'
                   AND script = 'V8__pricing_schema.sql' AND checksum = -761494409 AND success) THEN
        RAISE EXCEPTION 'Expected the original V8 with EKALATHI';
    END IF;

    UPDATE store SET enabled = false, type = 'OFFLINE'
    WHERE code = 'EKALATHI' AND type = 'REFERENCE' AND id = '5c0d6f3e-8f3a-4c41-9a51-6d1b8e0a0002';
    IF NOT FOUND THEN
        RAISE EXCEPTION 'Expected the original EKALATHI store';
    END IF;

    ALTER TABLE store DROP CONSTRAINT store_type_check;
    ALTER TABLE store ADD CONSTRAINT store_type_check CHECK (type IN ('ONLINE', 'OFFLINE'));

    -- Target only the known revision. Leave every other Flyway validation intact.
    UPDATE flyway_schema_history SET checksum = 649527457
    WHERE version = '8' AND checksum = -761494409 AND success;
END $$;
