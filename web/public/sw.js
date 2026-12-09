// Offline service worker (FR-111). A member who opened the standings or squads while online can
// reopen them offline: network first, the cache only when the network fails. Only an allow-list is
// ever stored (the two pages, the /api reads they make, the app's static files); everything else
// (non-GET, /api/me, sign-in, the auction socket and auction endpoints) is left to the browser.
// Cached API answers carry an x-pu-saved-at header (epoch ms) so the page can say when it was saved.

const VERSION = "v1";
const STATIC_CACHE = `pu-static-${VERSION}`; // the offline page: no user data, survives sign-out
const DATA_CACHE = `pu-data-${VERSION}`; // everything saved from a visit: cleared on sign-out
const OFFLINE_URL = "/offline.html";
const SAVED_HEADER = "x-pu-saved-at";

const PAGE = /^\/rooms\/[^/]+\/(standings|squads)\/?$/;
// The /api reads those two pages make. The room's auction state (the squads read it) is separate:
// it is stored only when a squads or standings page asked for it, never for the auction screen.
const API_READ = /^\/api\/rooms\/[^/]+(\/(members|pool|scoring\/standings|scoring\/players))?$/;
const AUCTION_READ = /^\/api\/rooms\/[^/]+\/auction$/;
const FONT_HOSTS = ["fonts.googleapis.com", "fonts.gstatic.com"];

/** What the worker does with a GET: "page", "api", "auction-read", "asset", "font", or null to leave it alone. */
function classify(method, url, mode, origin) {
  if (method !== "GET") return null;
  const u = new URL(url);
  if (u.origin !== origin) return FONT_HOSTS.includes(u.hostname) ? "font" : null;
  const path = u.pathname;
  if (path.startsWith("/api/")) {
    if (AUCTION_READ.test(path)) return "auction-read";
    return API_READ.test(path) ? "api" : null;
  }
  if (mode === "navigate") return PAGE.test(path) ? "page" : "navigate";
  if (path.startsWith("/_next/static/") || path.startsWith("/icons/") || path.startsWith("/avatars/")) return "asset";
  return null;
}

/** Whether the page that made a request is one allowed to keep the auction state. */
function allowedRequester(pageUrl, origin) {
  try {
    const u = new URL(pageUrl);
    return u.origin === origin && PAGE.test(u.pathname);
  } catch {
    return false;
  }
}

// Bumped by a sign-out: a fetch that started before it must not store its answer afterwards.
let generation = 0;

function storable(response) {
  return (response.ok && !response.redirected) || response.type === "opaque";
}

/** A copy of the response with the time it was saved, as the page reads it. */
async function stamped(response) {
  if (response.type === "opaque") return response;
  const headers = new Headers(response.headers);
  headers.set(SAVED_HEADER, String(Date.now()));
  return new Response(await response.blob(), { status: response.status, statusText: response.statusText, headers });
}

async function store(request, response, started) {
  try {
    const copy = await stamped(response);
    if (started !== generation) return;
    await (await caches.open(DATA_CACHE)).put(request, copy);
  } catch {
    // A response the cache refuses (Vary: *, quota) is simply not kept.
  }
}

async function precache() {
  try {
    const response = await fetch(OFFLINE_URL, { cache: "reload" });
    if (response.ok && !response.redirected) await (await caches.open(STATIC_CACHE)).put(OFFLINE_URL, response);
  } catch {
    // Offline while installing: the page is fetched on the next install.
  }
}

async function offlinePage() {
  const hit = await caches.match(OFFLINE_URL);
  return (
    hit ??
    new Response("You're offline.", { status: 503, headers: { "Content-Type": "text/plain; charset=utf-8" } })
  );
}

async function fromNetworkFirst(request, kind) {
  const started = generation;
  try {
    const response = await fetch(request);
    if (storable(response)) {
      await store(request, response.clone(), started);
    } else if (response.status === 401 || response.status === 403) {
      // The session ended: nothing saved for it may be shown again.
      await (await caches.open(DATA_CACHE)).delete(request);
    }
    return response;
  } catch (error) {
    const cache = await caches.open(DATA_CACHE);
    const hit =
      (await cache.match(request)) ?? (kind === "page" ? await cache.match(request, { ignoreSearch: true }) : undefined);
    if (hit) return hit;
    if (request.mode === "navigate") return offlinePage();
    throw error;
  }
}

async function auctionRead(event) {
  const request = event.request;
  const origin = self.location.origin;
  let from = request.referrer;
  if (event.clientId) {
    const client = await self.clients.get(event.clientId);
    if (client) from = client.url;
  }
  if (allowedRequester(from, origin)) return fromNetworkFirst(request, "auction-read");
  return fetch(request);
}

async function navigateOther(request) {
  try {
    return await fetch(request);
  } catch {
    return offlinePage();
  }
}

async function clearSaved() {
  generation++;
  const keys = await caches.keys();
  await Promise.all(keys.filter((k) => k.startsWith("pu-data-")).map((k) => caches.delete(k)));
}

self.addEventListener("install", (event) => {
  event.waitUntil(precache().then(() => self.skipWaiting()));
});

self.addEventListener("activate", (event) => {
  event.waitUntil(
    (async () => {
      const keep = [STATIC_CACHE, DATA_CACHE];
      const keys = await caches.keys();
      await Promise.all(keys.filter((k) => k.startsWith("pu-") && !keep.includes(k)).map((k) => caches.delete(k)));
      await self.clients.claim();
    })(),
  );
});

self.addEventListener("message", (event) => {
  if (event.data && event.data.type === "pu-clear") event.waitUntil(clearSaved());
});

self.addEventListener("fetch", (event) => {
  const request = event.request;
  const kind = classify(request.method, request.url, request.mode, self.location.origin);
  if (kind === null) return;
  if (kind === "auction-read") event.respondWith(auctionRead(event));
  else if (kind === "navigate") event.respondWith(navigateOther(request));
  else event.respondWith(fromNetworkFirst(request, kind));
});
