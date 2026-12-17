# ADR 0001: One port and one adapter per biller

Status: **Proposed** (the team has not confirmed it). Renumber to fit the team's ADRs.

## Context
The brief requires three billers with different formats, a biller to be added by changing only Biller Integration and configuration, and the ElectroCo v2 change to stay inside the ElectroCo integration.

## Options
| Option | For | Against |
|---|---|---|
| A. Payment processing calls each biller directly | Least code | Protocol details and branches spread into payment logic |
| B. Common BillerAdapter port, one adapter each, lookup by code (chosen) | Changes stay local; easy to fake in tests | More types; some operations unsupported for some billers |
| C. Separate integration service per biller | Independent deployment and fault isolation | Network hops and more operations work for a 4-person team |

## Consequences
- Payment processing depends only on the port and BillerIntegrationException.
- Adapters run inside the application, so a slow biller still occupies request threads for up to the 10 s timeout. The resilience target has not been measured.
- TopUpNet pending state is kept in memory and is lost on restart.
