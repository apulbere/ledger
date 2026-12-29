# web-demo

The ledger in a browser tab, with no backend: both services' Java code compiled to WebAssembly with
[GraalVM Web Image](https://www.graalvm.org/dev/reference-manual/web-image/), on a real Postgres
([PGlite](https://pglite.dev)). Change data capture and Kafka are simulated.

Requires Docker with about 8 GB of memory. Run from this folder:

```sh
docker compose run --rm build   # writes the static site to dist/
docker compose up serve         # http://localhost:8095
docker compose run --rm test    # browser tests against dist/: Chrome, and a basic check in Firefox and WebKit (Safari)
```

`dist/` needs only a static web server, at any path. Data is saved in the browser (IndexedDB) over https or on localhost.

## How it works

```mermaid
flowchart LR
    user([User])
    subgraph browser[Browser]
        page[Page]
        subgraph java[Java as WebAssembly]
            journal[journal<br/>validates, records]
            query[query<br/>ingests, searches]
        end
        subgraph postgres[Postgres as WebAssembly]
            journaldb[(journal tables)]
            events[[events table<br/>stands in for Kafka]]
            querydb[(query tables)]
        end
    end
    user --> page
    page -- "post" --> journal --> journaldb
    page -- "search" --> query --> querydb
    journaldb -- "trigger" --> events
    query -- "consumes" --> events
```

## Update by hand when the services change

- a component that needs something else from Spring Boot than a `JsonMapper`, `JdbcTemplate` or `JdbcClient`: `Database`
- a new topic, or else the demo lacks it: `demo.sql`, `EventConsumer` and `consumer.js`
- a JDK API newer than GraalVM's JDK 25: the demo does not compile with it, so the service needs another way
