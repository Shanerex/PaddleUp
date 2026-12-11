tags: [e2e, playwright, verify, seed, rx]
Playwright specs in web/e2e are outside `make test`, so a change to a seed or config contract (here openSeconds/bidSeconds to lotSeconds) left every spec passing args the seed ignored, with green unit and IT suites.
When a feature changes seedRoom args, room config or timers, grep web/e2e for the old names and run the affected specs before verify; "deferred" is not an option for a regression the feature caused.
Also: plans can name the wrong screen file (Room settings Squad rules lives in app/rooms/room-wizard.tsx, not room-view.tsx); check the path before tasking.
