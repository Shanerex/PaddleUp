tags: [pwa, playwright, next, e2e]
Offline e2e for the service worker must run against `next build` + `next start`: the Next dev client never hydrates a page served from cache with the network gone.
Test in-app arrival (next/link is an RSC fetch, not a navigate request) and a first visit before the worker controls the tab; a goto-then-reload test hides both.
Chromium's HTTP cache serves immutable `/_next/static` files offline, so worker static-file saving needs a unit test, not an e2e.
