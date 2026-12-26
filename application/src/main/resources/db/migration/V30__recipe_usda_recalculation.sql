-- Historical portions retain their original basis until REPARSE or RECALCULATE runs.
ALTER TABLE recipe ADD COLUMN usda_recalculated BOOLEAN NOT NULL DEFAULT FALSE;
