-- Codes have one canonical, uppercase form since the domain types started normalizing them
-- (plans/code-review-fixes.md). Rows stored before that in any other case would no longer be
-- found by any lookup, so bring them to the same form.
--
-- COLLATE "C" makes upper() change ASCII letters only, exactly like the domain does.
--
-- If two rows differ only in case ('MAD' and 'mad'), the UNIQUE constraint makes this migration
-- fail and nothing changes: which row to keep, and what to do with the rows that reference the
-- other one, has to be decided by hand before starting the application again.
UPDATE countries SET code = upper(code COLLATE "C") WHERE code <> upper(code COLLATE "C");
UPDATE airports SET iata_code = upper(iata_code COLLATE "C") WHERE iata_code <> upper(iata_code COLLATE "C");
UPDATE airports SET icao_code = upper(icao_code COLLATE "C") WHERE icao_code <> upper(icao_code COLLATE "C");
UPDATE airlines SET icao_code = upper(icao_code COLLATE "C") WHERE icao_code <> upper(icao_code COLLATE "C");
UPDATE aircraft SET registration = upper(registration COLLATE "C") WHERE registration <> upper(registration COLLATE "C");
UPDATE flights SET code = upper(code COLLATE "C") WHERE code <> upper(code COLLATE "C");
