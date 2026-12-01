# Database

Runtime schema is versioned by Flyway in `backend/src/main/resources/db/migration/`.
Fresh databases are initialized automatically, without seed accounts or customer data.
The old migration_*.sql files are historical upgrade references; do not replay them or schema.sql on a live database.
See ../docs/deploy-free-demo.md for existing database adoption and deployment.
