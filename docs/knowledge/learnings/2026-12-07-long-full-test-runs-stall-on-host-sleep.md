tags: [testing, toolchain, macos]
Full make test (server about 1400 tests plus web) stalled at about 950 s per run when the Mac slept; the failures disappeared when the tests ran alone.
Run long full suites under `caffeinate -i` before calling a failure a flake.
