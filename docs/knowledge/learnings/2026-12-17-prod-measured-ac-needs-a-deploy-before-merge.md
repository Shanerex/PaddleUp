tags: [rx, deploy, verify, latency, fly, vercel]
An AC measured on prod before and after (here AC-5, tap to "You're on top") cannot close inside the rx cycle: prod deploys only on merge, and the PR opens after close.
This feature deployed the branch by hand: commit, `flyctl deploy --remote-only --ha=false` from the repo root, push for a Vercel preview, then the owner promoted it in the dashboard (the Vercel CLI was logged out here).
When a spec has a prod-measured AC, state at G2 who deploys, how, and the rollback (previous Fly image, Vercel Instant Rollback), and take the "before" run before any deploy.
