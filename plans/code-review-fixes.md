# Code review fixes (December 2026)

> **Status:** In progress. One section per finding that changed a contract, a business rule or stored
> data. The sync's delete rule is recorded in `plans/masterdata/entity-sync.md`; plain bug fixes are
> only in git history.

## Goal

Fix the findings of a full review against `CLAUDE.md`, the constitution and the domain model. Each one
is reproduced by a failing test first and lands in its own commit.

## Codes have one canonical, uppercase form

`'MAD'` and `'mad'` could be stored as two airports, defeating BR-05 (same for airline ICAO codes,
registrations and flight codes), and `GET /airports/mad` didn't find `MAD`.

- **Decision:** `unsafeMake` and `validateAll` uppercase the ASCII letters of every code Newtype, so
  creation, path parameters and references all agree. `assertion` now only accepts the canonical form.
- **Stored rows:** `V21__uppercase_natural_keys.sql` uppercases them. If two rows differ only in case it
  fails and changes nothing (the app doesn't start): choosing which one survives needs a person.
- **Effect on clients:** codes come back uppercase, whatever the case they were sent in.
- **Rejected:** case-insensitive columns or indexes (`citext`, `UNIQUE (upper(...))`): the rule would
  live in the database only, and every in-memory comparison would still be wrong. Rejecting lowercase
  with a 400: breaks clients that work today.
