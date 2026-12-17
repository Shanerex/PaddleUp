tags: [web, next, e2e, toolchain, agents]
Running `next dev` (for the e2e stack) rewrites web/AGENTS.md, so the working tree shows a change no task made.
Restore it with `git checkout web/AGENTS.md` after e2e runs and before committing; never commit the rewrite.
