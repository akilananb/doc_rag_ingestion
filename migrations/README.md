# Database Migrations

This directory contains SQL migration files for the CreditIQ Platform application database.

## Tool

Migrations are managed using [golang-migrate](https://github.com/golang-migrate/migrate) CLI.

### Install

```bash
# macOS
brew install golang-migrate

# Or with mise
mise use golang-migrate@latest
```

### File Naming Convention

```
V<NNN>__<description>.sql
```

Where `NNN` is a zero-padded 3-digit sequence number and `description` uses snake_case.

Example: `V001__initial_schema.sql`, `V002__connector_state.sql`.

> **Note:** golang-migrate uses a different naming convention by default (`NNN_description.up.sql`).
> This project uses Flyway-style `V<NNN>__` names for clarity. When using golang-migrate,
> pass `-source file://./migrations` and ensure the file naming matches your go-migrate config.

## Running Migrations

### Via Makefile (recommended)

```bash
make migrate
```

This applies all pending migrations against the dev database (requires the `compose` stack to be running).

### Manually

```bash
migrate \
  -path ./migrations \
  -database "postgres://${DB_USER}:${DB_PASSWORD}@${DB_HOST}:${DB_PORT}/${DB_NAME}?sslmode=disable" \
  up
```

### Rollback last migration

```bash
migrate \
  -path ./migrations \
  -database "postgres://..." \
  down 1
```

## Migrations Index

| File | Description |
|------|-------------|
| `V001__initial_schema.sql` | Placeholder for existing app tables |
| `V002__connector_state.sql` | Poll cursor / watermark tracking table |

## Environment Variables

| Variable | Description |
|----------|-------------|
| `DB_HOST` | PostgreSQL host (default: `localhost`) |
| `DB_PORT` | PostgreSQL port (default: `5432`) |
| `DB_NAME` | Database name |
| `DB_USER` | Database user |
| `DB_PASSWORD` | Database password |

See `.env.example` at the repo root for local dev values.
