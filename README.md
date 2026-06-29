# Totem Mobile Database

A mobile database system built on the **Object Deputy Model (ODM)**, written in Java and running on the **Android** platform.

## Overview

Unlike pure relational databases, Totem introduces **deputy classes** — classes derived from source classes through rules. Deputy classes maintain bidirectional pointers (BiPointerTable) and attribute mappings (SwitchingTable) with their source classes. When source data changes via INSERT/UPDATE/DELETE, the system automatically synchronizes all dependent deputy classes through an **update migration** mechanism.

## Supported Deputy Types

| Type | Syntax | Description |
|------|--------|-------------|
| SelectDeputy | `CREATE SELECTDEPUTY ... AS SELECT ... WHERE ...` | Select rows and columns from source, like a view |
| JoinDeputy | `CREATE JOINDEPUTY ... AS SELECT ... FROM A, B WHERE ...` | Multi-table join derivation |
| UnionDeputy | `CREATE UNIONDEPUTY ... AS SELECT ... UNION SELECT ...` | Merge multiple source classes |
| GroupDeputy | `CREATE GROUPDEPUTY ... AS SELECT ... GROUP BY ...` | Grouped aggregation derivation |

## SQL Support

- **DDL:** `CREATE CLASS`, `DROP CLASS`, `CREATE SELECTDEPUTY` (strict & non-strict), `CREATE JOINDEPUTY`, `CREATE UNIONDEPUTY`, `CREATE GROUPDEPUTY`
- **DML:** `INSERT`, `DELETE`, `UPDATE`, `SELECT` with explicit `INTO deputyClass` for non-strict deputies
- **Query:** WHERE filtering, JOIN (INNER/LEFT/RIGHT/FULL/NATURAL), GROUP BY, ORDER BY, LIMIT
- **Set Operations:** UNION, INTERSECT, EXCEPT
- **Aggregates:** AVG, MIN, MAX, COUNT, SUM
- **Cross-class Queries:** Path expressions like `SELECT Singer -> singer_song -> Song.name FROM Singer`

## Storage Engine

- **LSM-Tree** based layered storage (7 levels)
- SSTable files with Zone Map, Bloom Filter, and B-Tree index
- LRU-based multi-level cache (DataCache / MetaCache)
- Write-Ahead Log (WAL) for crash recovery

## Getting Started

### Prerequisites

- Android Studio (latest stable)
- Android SDK API 35+
- An Android virtual device (AVD) or physical device

### Build & Run

```bash
git clone https://github.com/Nicky0411/totem_mobile
```

Open the project in Android Studio, wait for Gradle sync, then click **Run** (Shift+F10).

### CLI Testing

```bash
./gradlew runMain          # Interactive SQL shell
./gradlew runRegressionTest # Run all regression tests
```

## Project Structure

```
totem_mobile/
  app/src/main/java/edu/whu/tmdb/
       ├── query/                  # Query execution layer
       │   └── operations/impl/    # SQL statement implementations
       ├── storage/                 # Storage engine (LSM-Tree)
       │   ├── memory/SystemTable/  # System catalog tables
       │   ├── level/               # SSTable / Compaction
       │   └── cache/               # Multi-level cache
       ├── Log/                     # Write-Ahead Log
       └── MainActivity.java        # Android UI
  app/libs/                         # Third-party JARs (JSqlParser, etc.)
```

## System Tables

The ODM dependency relationships are maintained through seven system tables:

| Table | Purpose |
|-------|---------|
| ClassTable | Class registry (id, name, attribute count, type) |
| AttributeTable | Attribute definitions per class |
| ObjectTable | Object-to-tuple mapping |
| DeputyTable | Source → deputy class relationships |
| DeputyRuleTable | Deputy creation rules (SQL, type, join columns) |
| BiPointerTable | Bidirectional pointers between source and deputy tuples |
| SwitchingTable | Attribute-level mapping between source and deputy classes |
