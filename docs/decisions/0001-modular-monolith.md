# 0001. One Spring Boot app made of Gradle modules

- Status: Accepted
- Date: 2026-12-16

## Context

The handover asks for a modular monolith: modules that can later become services without a rewrite.

## Decision

- `backend/` is a Gradle multi-project build. Each business module is a Gradle project with package
  `com.microstock.<module>` and the layers `api`, `domain`, `application`, `infrastructure`, `web`.
- `backend/app` is the only Spring Boot application; it depends on every module and scans
  `com.microstock`, so adding a module to `app`'s dependencies is all it takes to wire it in.
- Modules talk only through another module's `api` package or through events. `ModuleBoundariesTest`
  (ArchUnit) fails the build if a module reaches into another module's internals, if a business module
  uses anything in `shared` other than `shared.api`, or if `shared` depends on a business module.
- No foreign keys across modules: a module stores another module's ID as a plain UUID column.

## Consequences

- One deployable, one database, simple local setup.
- Splitting a module out later means moving its Gradle project and replacing in-process calls with
  HTTP or events; its tables and migrations already stand alone (see 0008).
