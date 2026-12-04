---
name: coverage-report
description: Produces scoverage coverage reports for this project, per module or aggregated across all modules, and fixes the local missing-.coverage-data-dir failure (ExceptionInInitializerError). Use when the user asks for coverage, a coverage report, coverageAggregate, or scoverage numbers.
---

# Coverage report

`coverageEnabled` and `coverageDataDir` (`.coverage-data`) apply to every module. The data dir is
outside `target/` so `sbt clean` never deletes the statement catalog. **Never delete a `.coverage-data/`
that has files** (`sbt clean` keeps it for that reason). An empty one outside a module directory,
such as those an old version of the recipe left at the root, can be deleted.

```bash
sbt adapterHttp/test && sbt adapterHttp/coverageReport   # per module
sbt compile
sbt adapterHttp/test                                     # repeat per module with tests
sbt coverageAggregate                                    # → target/scala-<version>/scoverage-report/index.html
```

**Missing-dir gotcha (local only):** if a module's tests run without it recompiling, scoverage never
writes its `.coverage-data/` dir, and the run fails with `ExceptionInInitializerError`. Create the
dirs first:

```bash
# printCoverageProjects prints module directories, relative to the root
for d in $(sbt -batch -no-colors printCoverageProjects | grep -v '^\['); do mkdir -p "$d/.coverage-data/scoverage-data"; done
```
