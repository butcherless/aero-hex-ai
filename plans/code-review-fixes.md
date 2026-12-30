# Code review fixes (December 2026)

> **Status:** Implemented. One section per finding that changed a contract, a business rule or stored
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

## Name searches are paginated

Airport, airline and country searches stopped at 100 rows (`QuillSearch.MaxResults`) with no sign that
anything was missing, while the contract promised "all" matches. Country accepted `page`, but applied it
in memory to those 100 rows.

- **Decision:** `searchByName(query, pagination)` in the three ports; `GET /airports/search` and
  `GET /airlines/search` take the shared `page`/`pageSize` parameters. The cap is gone.
- **Order:** by name, then natural key. Names repeat, and pages need a total order.
- **Effect on clients:** without `pageSize` a search returns 20 rows, as every other list, instead of up
  to 100.
- **Rejected:** only documenting the cap (the rest stays unreachable); a larger default for searches
  (one more rule to remember).

## Every error has the same JSON body

Errors answered by Tapir itself (failed validators, malformed JSON, missing token, wrong method,
unexpected failures) were plain text, while the rest were `HttpErrorResponse`.

- **Decision:** `ZioHttpServerOptions.customiseInterceptors.defaultHandlers` renders them as
  `HttpErrorResponse(message, List(message))`. Status codes and `WWW-Authenticate` don't change.
- **Tested** on the real zio-http routes (`HttpServer.toRoutes`): the stub interpreter used by the
  endpoint specs has its own options and wouldn't notice.
- **Unknown paths (404):** zio-http discards them before Tapir sees them, so `HttpServer` ends with a
  catch-all route that answers the same body. Rejected: Tapir's `notFoundWhenRejected`, which never
  gets those requests.
