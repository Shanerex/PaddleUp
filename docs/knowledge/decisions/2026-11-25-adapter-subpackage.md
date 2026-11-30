tags: [layering, adapter, packs, agnostic]
Adapter zone exception: provider code lives in `com.paddleup.packs.adapter.<key>`, a sub-package outside the MVCS list (controller, service, repository, model, dto, exception, config, util). Approved at G2 of 2026-11-02-13-provider-ingestion.
Why: the provider name, its HTTP shape and its stat mapping must sit where check-agnostic.sh and CoreAgnosticTest can skip one path; a swap then touches only that package and the pack's `adapterKey`.
Rules: core calls only `packs.service.DataAdapter`; nothing outside the zone imports it; `<key>` classes stay module-private apart from the Spring bean. CLAUDE.md and architecture.md are unchanged.
