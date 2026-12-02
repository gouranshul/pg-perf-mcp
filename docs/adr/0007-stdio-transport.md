# 0007. stdio transport alongside HTTP

- Status: accepted
- Date: 2026-12-02

## Context

[ADR 0002](0002-streamable-http-transport.md) chose streamable HTTP for a shared server that holds
the database credentials. Two things showed that HTTP alone is not enough:

- **Directories need a process they can start.** Anthropic's plugin directory refuses an MCP server
  whose `url` it cannot read for certain, and a `${user_config...}` variable counts. pg-perf-mcp has
  no fixed public address: every user runs their own copy next to their own database, usually on
  `localhost`. The Docker MCP Catalog starts catalog servers over stdio too.
- **For one person on one machine, HTTP is ceremony.** Starting a container, publishing a port,
  generating an API key and pasting it into the client protects an endpoint that only that person's
  client ever talks to. Claude Desktop also needed the `mcp-remote` bridge.

## Decision

Add **stdio** as a second transport in the same image, selected by the `stdio` Spring profile
(`--spring.profiles.active=stdio` after the image name). HTTP stays the default and is unchanged.

- `application-stdio.yml` turns off the web server and the banner and sets
  `spring.ai.mcp.server.stdio=true`, which makes Spring AI register its `StdioServerTransportProvider`
  instead of the web transports. The tools, resources and prompts are the same beans.
- stdout carries JSON-RPC only. `logback-spring.xml` sends every log line, the JSON audit lines
  included, to stderr under the `stdio` profile.
- The API key is required only when the HTTP server starts (`SecurityConfig` is conditional on a
  servlet web application and calls `Security.requireApiKey()`). Over stdio nothing listens: the
  client starts the process and owns both ends of the pipe.
- The Claude Code plugin starts the published image with `docker run -i --rm`, pinned to an exact
  version. The database URL, user and password come from the plugin's `userConfig` (the password
  marked sensitive) and reach the container as environment variables named with `-e VAR`, so no
  value appears in the `docker` arguments or the process list.
- `server.json` lists the image twice for the MCP Registry: a stdio package first, then the
  streamable HTTP package.

## Consequences

- One image, two ways to run it. A shared staging instance keeps using HTTP with an API key; a
  single developer, Claude Desktop and plugin directories use stdio with no port and no key.
- Over stdio, a stray `System.out` write corrupts the protocol stream. `StdioTransportIT` starts the
  packaged jar as a child process and fails if any stdout line is not a JSON-RPC message.
- The container's health check probes HTTP, so it reports healthy without probing under the `stdio`
  profile; the client already notices when the process dies.
- Each stdio session is its own JVM with its own connection pool, which costs a few seconds of
  startup per client session. That is the usual trade for stdio servers and fine for one person.
- Users need Docker. A native binary would avoid that but is not planned.
