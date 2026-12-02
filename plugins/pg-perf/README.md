# pg-perf: read-only PostgreSQL performance diagnostics

Runs a [pg-perf-mcp](https://github.com/gouranshul/pg-perf-mcp) server for Claude Code, so Claude
can work out why a PostgreSQL database is slow using real numbers instead of guesses: the most
expensive statements from `pg_stat_statements`, summarized `EXPLAIN` plans, index suggestions
validated with hypothetical indexes, table health, lock contention, and what runs inside slow
database functions.

Everything is read-only by design. The server runs each query in a read-only transaction that is
rolled back, behind a SQL guard that accepts only a single `SELECT`. Index suggestions are returned
as text for a person to review and are never executed.

## What you need

- **Docker.** The plugin contains no server code. It starts the published image
  `ghcr.io/gouranshul/pg-perf-mcp`, pinned to an exact version, with `docker run -i --rm` and talks
  to it over stdio. Nothing listens on a port, so there is no API key to manage.
- **A PostgreSQL role with read-only access** and `pg_stat_statements` enabled. The
  [project README](https://github.com/gouranshul/pg-perf-mcp#use-it-on-your-database) shows the
  setup, and `docker compose up` in the repository gives you a demo database to try it on.

Install it in Claude Code (2.1.275 or later):

```text
/plugin install pg-perf --marketplace gouranshul/pg-perf-mcp
```

On older versions, run `/plugin marketplace add gouranshul/pg-perf-mcp`, then
`/plugin install pg-perf@pg-perf-mcp`.

When you enable the plugin, Claude Code asks for three values:

- **Database JDBC URL**, for example `jdbc:postgresql://host.docker.internal:5432/mydb`. The server
  runs in a container, so a database on your own machine is reached as `host.docker.internal`.
- **Database user**, `mcp_readonly` by default.
- **Database password**. Claude Code keeps it in secure storage.

## What it runs, connects to and sends

The plugin declares one MCP server and nothing else: no hooks, scripts, skills, or commands.
Claude Code runs `docker run -i --rm` with the pinned image and passes your three values to the
container as environment variables, never on the command line. The server connects only to the
database you entered, and Claude Code sends it the tool calls Claude makes (for example the SQL to
explain). Nothing is sent anywhere else, and the plugin does not read credentials from your
environment. The
[privacy policy](https://github.com/gouranshul/pg-perf-mcp/blob/main/PRIVACY.md) covers the
plugin and the server, including what reaches Anthropic as part of your conversation.

The server runs on your machine, so the plugin works in Claude Code. Chat and Cowork on claude.ai
skip it, because they cannot start a process on your machine.

## Tools

`top_slow_queries`, `explain_query`, `suggest_indexes`, `unused_indexes`, `table_health`,
`blocking_sessions`, `slow_functions` and `explain_function`, plus the `diagnose_slow_database`
prompt. The [project README](https://github.com/gouranshul/pg-perf-mcp#tools) describes each one
and the security model.

## License

MIT, see [LICENSE](https://github.com/gouranshul/pg-perf-mcp/blob/main/LICENSE).
