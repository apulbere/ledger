# Account totals

Behaviour: [account-totals](../../../openspec/specs/query/account-totals/spec.md). Contract: [OpenAPI](../query-app/src/main/openapi/openapi.yaml). Tables: [data model](data-model.md).

```mermaid
sequenceDiagram
    autonumber
    participant C as Client
    participant Q as query
    participant DB as Postgres
    C->>Q: totals of one account or one account type, optional period
    Q->>Q: check each parameter, exactly one selection
    alt invalid
        Q-->>C: 400 problem naming the parameter
    end
    Q->>DB: sum the selected movements in the period by currency and type
    Note over Q,DB: summed on request, not kept: any period works and a late posting needs no recalculation
    Note over Q,DB: one statement, so all items see the same postings
    Note over Q,DB: a sum beyond 64 bits fails instead of returning a wrong total
    Q-->>C: 200 items
```
