# Prompt log: Person 3 (Joudy Moamen), Biller Integration

Dates of the 15 and 16 December work come from the author and the project file dates.

| Date | Author | Stage | Tool and model | Prompt | Summary of answer | Verdict (accepted, fixed, rejected) and why |
|---|---|---|---|---|---|---|
| 2026-12-15 | Joudy Moamen | ElectroCo v1 mock | Claude | *Exact prompt not saved (another account). Task:* mock ElectroCo REST/JSON API v1 | Code in the project: bill inquiry, payment, status query, error and slow-response scenarios, tests | Accepted: used in the project |
| 2026-12-15 | Joudy Moamen | AquaCo mock | Claude | *Exact prompt not saved (another account). Task:* mock AquaCo SOAP/XML biller | Code in the project: inquiry and payment, SOAP faults, 2 to 4 s delay, protection against XML external entities, tests | Accepted: used in the project |
| 2026-12-15 | Joudy Moamen | TopUpNet mock and callback | Claude | *Exact prompt not saved (another account). Task:* TopUpNet REST/JSON with async callback and duplicate handling, built like the ElectroCo mock | Code in the project: ACCEPTED then callback, duplicates ignored, conflicts rejected, tests | Accepted: used in the project |
| 2026-12-16 | Joudy Moamen | ElectroCo API v2 | Claude | *Exact prompt not saved (another account). Task:* v2 with new field names, piasters and signed requests, leaving v1 unchanged, tests without Docker or a database | Code in the project: v2 client, signer, piaster conversion, v2 mock, tests | Accepted: used in the project |
| 2026-12-17 | Joudy Moamen | Java version | AI upgrade tool in the code editor | *Exact prompt not saved (another account). Task:* Java version upgrade | Moved to Java 25 and reported 163 of 164 tests passing (the failure needed MySQL) | Rejected in the final code: the project targets Java 21 |
| 2026-12-17 | Joudy Moamen | Code review before push | Claude | "i have downloaded the repo and made my work (person3) can you check it and tell me if i can push it now tp the repo before person 2" | Advised not to push until the adapter defects were fixed | Accepted: asked for the fixes |
| 2026-12-17 | Joudy Moamen | TopUpNet adapter | Claude | "so if the problem is in the adapters can you solve it and send me zip file contining the correct adapters so i can replace it with the wrong adapter folder" | Registers the pending callback after ACCEPTED | Fixed: the first AI code never registered it, so callbacks would get 404 |
| 2026-12-17 | Joudy Moamen | AquaCo adapter | Claude | Same fix request | Reads the SOAP fault from the HTTP 500 body | Fixed: the first AI code lost the AquaCo error code |
| 2026-12-17 | Joudy Moamen | ElectroCo v2 adapter | Claude | Same fix request | Converts errors to BillerIntegrationException with a timeout flag | Fixed: the first AI code let ElectroCo errors and timeouts through unconverted |
| 2026-12-17 | Joudy Moamen | Adapter selection | Claude | Same fix request | Added BillerAdapterFactory and tests | Fixed: the first AI code had no way to select an adapter |
| 2026-12-17 | Joudy Moamen | Adapter notes | Claude | Same fix request | Moved the adapter notes to docs | Fixed: removed a leftover instruction to copy the package into the project |
| 2026-12-17 | Joudy Moamen | Documentation | Claude | *Exact prompt not saved (another account). Task:* documentation the brief requires for Person 3 | Pattern notes, ADR, change report, testing notes, report section, this log | Accepted: added to the repository |
