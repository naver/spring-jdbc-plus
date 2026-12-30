# AGENTS

## sync-data-relational
- Skill doc: @.claude/skills/sync-data-relational/SKILL.md
- Role: Analyze spring-data-relational version changes and outline any required actions for this project.
- When to use: Whenever a spring-data-relational upgrade/sync is requested or we need to assess related impact.
- Procedure:
  1. Check BOM version (`gradle.properties`) and confirm target Spring Boot/Data alignment.
  2. Fetch GitHub compare diff via `curl -L https://github.com/spring-projects/spring-data-relational/compare/{old}...{new}.diff` (Agent Mode + network perm).
  3. Parse diff to list critical API changes (e.g., deprecations in `JdbcAggregateOperations`, repository adjustments) and dependency upgrades.
  4. Search local code for affected symbols (e.g., deprecated template APIs, specific driver versions) and note required actions.
  5. Draft report + TODOs covering impact, doc updates, and test guidance.

## Upstream (spring-data-relational) Code Rules

- Code that originates from the library (classes/methods marked COPY, files ported from upstream) must stay identical to the upstream code
  - Match logic, method order, variable names, assertions, blank lines and exception messages
  - This keeps diff comparison easy for the next version upgrade
- Our own code (marked DIFF, custom features) may differ from upstream, but do not change its existing format
- Deviate from upstream only where checkstyle requires it, and keep the change minimal
  - Lines longer than 120 characters → wrap (`@SuppressWarnings("checkstyle:linelength")` has no effect)
  - No single-character variable names (`c` → `ch`)
  - No upper-case names for non-constant fields (`CACHE` → `cache`)
  - Continuation indent is one tab (upstream uses two)
- When modifying existing code, do not rewrite its structure or format. Change only what is needed

## Files Originating from Upstream

- support: `SqlGenerator`, `SqlContext`, `SqlGeneratorSource`, `Association`, `SqlIdentifierParameterSource`, `BindParameterNameSanitizer`
- sql: `JdbcPropertyValueProvider`, `ResultSetAccessor`
- Partial COPY: `SoftDeleteSqlParametersFactory` (SqlParametersFactory), `EntitySqlParameterSourceApplier` (NoValuePropertyAccessor), `JdbcPlusDataAccessStrategy` (DefaultDataAccessStrategy), `AggregateResultJdbcConverter` (ConvertingParameterValueProvider)

## When Applying Upstream Changes

- The DIFF methods `selectColumns()`, `selectFrom()` and `selectAggregateFrom()` in `SqlGenerator` do not exist upstream (used by `SqlProvider.columns/tables/aggregateColumns`)
  - When upstream changes how SELECT columns are generated, apply the change to these methods manually
- The reading logic in `AggregateResultJdbcConverter` (`SingleTableMapReadingContext`, `MapReadingContext`) is our own code, forked from the old `BasicJdbcConverter.ReadingContext`
  - Changes to the reading behavior of upstream `MappingJdbcConverter`/`MappingRelationalConverter` are not picked up automatically and must be applied manually
  - `JdbcRepositorySupport.find()/findOne()` use this path (`AggregateResultSetExtractor`)
- Commits porting upstream changes use the same message as the upstream commit; follow-up fixes are folded into that commit as fixups

## Testing

- Feature verification tests are usually added to `guide-projects` together with an example
  - sql module: `guide-projects/plus-sql-java-kotlin-guide` (schema: `src/test/resources/data/schema.sql`)
  - repository module: `guide-projects/plus-repository-guide`
- Verification command: `./gradlew test checkstyleMain checkstyleTest --continue`

## Misc

- The remote repository is `https://github.com/naver/spring-jdbc-plus` (github.com)
