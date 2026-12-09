// Offline service worker (FR-111). A member who opened the standings or squads while online can
// reopen them offline: network first, the cache only when the network fails. Only an allow-list is
// ever stored (the two pages, the /api reads they make, the app's static files); everything else
// (non-GET, /api/me, sign-in, the auction socket and auction endpoints) is left to the browser.
// Cached API answers carry an x-pu-saved-at header (epoch ms) so the page can say when it was saved.

const VERSION = "v1";
const STATIC_CACHE = `pu-static-${VERSION}`; // the offline page: no user data, survives sign-out
const DATA_CACHE = `pu-data-${VERSION}`; // what a visit saved (pages, reads): cleared on sign-out
// The app's own files (hashed /_next/static, icons, fonts): no user data, survives sign-out. Every
// deploy hashes new files, so it is capped, oldest first, instead of growing without end.
const ASSET_CACHE = `pu-assets-${VERSION}`;
const MAX_ASSETS = 200;
const OFFLINE_URL = "/offline.html";
const SAVED_HEADER = "x-pu-saved-at";

const PAGE = /^\/rooms\/[^/]+\/(standings|squads)$/;
const SIGN_IN = /^\/sign-in(\/|$)/;
// The /api reads those two pages make (the room's auction state included: squads reads it). They
// are saved and served only for a request made by one of those two pages (see allowedRequester),
// so the auction screen and every other page never get a saved answer. /api/rooms/packs is the
// pack list, not a room.
const API_READ = /^\/api\/rooms\/(?!packs$)[^/]+(\/(members|pool|auction|scoring\/standings|scoring\/players))?$/;
const FONT_HOSTS = ["fonts.googleapis.com", "fonts.gstatic.com"];

/** What the worker does with a GET: "page", "api", "asset", "font", "navigate", or null to leave it alone. */
function classify(method, url, mode, origin) {
  if (method !== "GET") return null;
  const u = new URL(url);
  if (u.origin !== origin) return FONT_HOSTS.includes(u.hostname) ? "font" : null;
  const path = u.pathname;
  if (path.startsWith("/api/")) return API_READ.test(path) ? "api" : null;
  if (mode === "navigate") return PAGE.test(path) ? "page" : "navigate";
  if (path.startsWith("/_next/static/") || path.startsWith("/icons/") || path.startsWith("/avatars/")) return "asset";
  return null;
}

/**
 * Whether the page that made an /api read is one allowed to keep it: the standings or squads page.
 * Decided from the request's referrer, which is the page's current url, history.pushState included
 * (a link click between room pages is a client-side navigation the worker never sees as one).
 */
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

/** A fresh, same-origin answer worth keeping. An opaque (no-CORS) answer is not: it cannot be checked. */
function storable(response) {
  return response.ok && !response.redirected;
}

/** A copy of the response with the time it was saved, as the page reads it. */
async function stamped(response) {
  const headers = new Headers(response.headers);
  headers.set(SAVED_HEADER, String(Date.now()));
  headers.delete("Date"); // the age is x-pu-saved-at; a stale Date would skew the page's server clock
  return new Response(await response.blob(), { status: response.status, statusText: response.statusText, headers });
}

const STATIC_REF = /\/_next\/static\/[^"'\\\s<>?)]+/g;

/** The /_next/static paths that the saved pages reference: the files they need to render offline. */
async function neededByPages() {
  const needed = new Set();
  if (!(await caches.keys()).includes(DATA_CACHE)) return needed;
  const data = await caches.open(DATA_CACHE);
  for (const request of await data.keys()) {
    if (!PAGE.test(new URL(request.url).pathname)) continue;
    const page = await data.match(request);
    if (!page) continue;
    for (const path of (await page.text()).match(STATIC_REF) ?? []) needed.add(path);
  }
  return needed;
}

/**
 * Drops the oldest files beyond the cap (a cache lists its keys oldest first), except those a
 * saved page references: evicting one would leave the saved page unable to start offline.
 */
async function trim(cache) {
  const keys = await cache.keys();
  const excess = keys.length - MAX_ASSETS;
  if (excess <= 0) return;
  const needed = await neededByPages();
  const droppable = keys.filter((k) => !needed.has(new URL(k.url).pathname));
  await Promise.all(droppable.slice(0, excess).map((k) => cache.delete(k)));
}

async function store(cacheName, request, response, started) {
  const data = cacheName === DATA_CACHE;
  try {
    const copy = data ? await stamped(response) : response;
    // Open first, then check right before the put: a sign-out in between must win.
    const cache = await caches.open(cacheName);
    if (data && started !== generation) return;
    await cache.put(request, copy);
    if (data && started !== generation) await cache.delete(request);
    else if (!data) await trim(cache);
  } catch {
    // A response the cache refuses (Vary: *, quota) is simply not kept.
  }
}

/** The session ended for this read: nothing saved for it may be shown again. */
async function forget(request) {
  try {
    await (await caches.open(DATA_CACHE)).delete(request);
  } catch {
    // Nothing to forget.
  }
}

/** Keeps the offline page in its cache; with `force`, fetches a fresh copy even if one is there. */
async function precache(force) {
  try {
    if (!force && (await caches.match(OFFLINE_URL, { cacheName: STATIC_CACHE }))) return;
    const response = await fetch(OFFLINE_URL, { cache: "reload" });
    if (response.ok && !response.redirected) await (await caches.open(STATIC_CACHE)).put(OFFLINE_URL, response);
  } catch {
    // Offline: it is fetched on the next activate or online page load.
  }
}

async function offlinePage() {
  const hit = await caches.match(OFFLINE_URL);
  return (
    hit ??
    new Response("You're offline.", { status: 503, headers: { "Content-Type": "text/plain; charset=utf-8" } })
  );
}

/** A page navigation the server answered with a redirect. */
function sentAway(response) {
  return response.type === "opaqueredirect" || response.redirected || (response.status >= 300 && response.status < 400);
}

/** Where a redirect leads when the worker can see it (a followed one, or a 3xx with its Location); else null. */
function destination(response, requestUrl) {
  try {
    if (response.redirected) return new URL(response.url);
    const location = response.headers.get("Location");
    if (response.status >= 300 && response.status < 400 && location) return new URL(location, requestUrl);
  } catch {
    // Not a url worth reading.
  }
  return null;
}

/**
 * The middleware sends an ended session to sign-in: that, and only that, wipes what was saved (a
 * redirect anywhere else says nothing about the session). A navigation's redirect is opaque, so
 * its destination is found by asking again and following it.
 */
async function clearIfSignedOut(response, request) {
  let to = destination(response, request.url);
  if (!to && response.type === "opaqueredirect") {
    try {
      const probe = await fetch(request.url, { credentials: "same-origin" });
      to = probe.redirected ? new URL(probe.url) : null;
      await probe.body?.cancel?.();
    } catch {
      return; // offline or refused: nothing says the session ended
    }
  }
  if (to && to.origin === self.location.origin && SIGN_IN.test(to.pathname)) await clearSaved();
}

/** The backend is restarting or cold: a gateway or server error is no answer for a page or a read. */
const UNAVAILABLE = [500, 502, 503, 504];

async function fromNetworkFirst(event, kind) {
  const request = event.request;
  const cacheName = kind === "asset" || kind === "font" ? ASSET_CACHE : DATA_CACHE;
  const started = generation;
  let response;
  try {
    response = await fetch(request);
  } catch (error) {
    const cache = await caches.open(cacheName);
    const hit =
      (await cache.match(request)) ?? (kind === "page" ? await cache.match(request, { ignoreSearch: true }) : undefined);
    if (hit) return hit;
    if (request.mode === "navigate") return offlinePage();
    throw error;
  }
  // A page sent away: to sign-in means the session ended, and what was saved for that user goes.
  if (kind === "page" && sentAway(response)) {
    event.waitUntil(clearIfSignedOut(response, request));
    return response;
  }
  // Online but the backend is down (a restart, a cold start): the saved copy, when there is one.
  if ((kind === "page" || kind === "api") && UNAVAILABLE.includes(response.status)) {
    const cache = await caches.open(DATA_CACHE);
    const hit =
      (await cache.match(request)) ?? (kind === "page" ? await cache.match(request, { ignoreSearch: true }) : undefined);
    return hit ?? response;
  }
  // The answer goes back at once; the save finishes in the background, kept alive by the event.
  if (storable(response)) event.waitUntil(store(cacheName, request, response.clone(), started));
  else if (cacheName === DATA_CACHE && [401, 403, 404].includes(response.status)) event.waitUntil(forget(request));
  if (request.mode === "navigate" && response.ok) event.waitUntil(precache(false));
  return response;
}

async function navigateOther(event) {
  try {
    const response = await fetch(event.request);
    if (response.ok) event.waitUntil(precache(false));
    return response;
  } catch {
    return offlinePage();
  }
}

const ASSET_REF = /\/_next\/static\/[^"'\\\s<>)]+/g;
const MAX_REFERENCED = 80;

/**
 * The app files a saved page needs to start offline. A page saved on request (a first visit, a
 * link) was loaded before the worker could see its files, so they are fetched and kept now: those
 * its HTML names, then the files its stylesheets name (the fonts).
 */
async function keepFilesOf(html, started) {
  const done = new Set();
  const queue = [html];
  const cache = await caches.open(ASSET_CACHE);
  while (queue.length && done.size < MAX_REFERENCED) {
    const text = queue.shift();
    for (const ref of text.match(ASSET_REF) ?? []) {
      const url = new URL(ref.replace(/&amp;/g, "&"), self.location.origin);
      if (done.has(url.href) || done.size >= MAX_REFERENCED) continue;
      done.add(url.href);
      if (started !== generation) return; // signed out meanwhile
      if (await cache.match(url.href)) continue;
      try {
        const file = await fetch(url.href);
        if (!storable(file)) continue;
        if (url.pathname.endsWith(".css")) queue.push(await file.clone().text());
        await store(ASSET_CACHE, new Request(url.href), file, started);
      } catch {
        // A file that cannot be had now is kept the next time the page is opened online.
      }
    }
  }
}

/** Fetches and keeps the standings or squads page the visitor is on, for pages reached by a link. */
async function savePage(raw) {
  let u;
  try {
    u = new URL(raw, self.location.origin);
  } catch {
    return;
  }
  if (u.origin !== self.location.origin || !PAGE.test(u.pathname)) return;
  const started = generation;
  try {
    const request = new Request(u.href, { headers: { Accept: "text/html" }, credentials: "same-origin" });
    const response = await fetch(request);
    if (!storable(response)) return;
    const html = await response.clone().text();
    await store(DATA_CACHE, request, response, started);
    await keepFilesOf(html, started);
  } catch {
    // Offline or refused: the page is saved the next time it is opened online.
  }
}

async function clearSaved() {
  generation++;
  const keys = await caches.keys();
  await Promise.all(keys.filter((k) => k.startsWith("pu-data-")).map((k) => caches.delete(k)));
}

self.addEventListener("install", (event) => {
  event.waitUntil(precache(true).then(() => self.skipWaiting()));
});

self.addEventListener("activate", (event) => {
  event.waitUntil(
    (async () => {
      const keep = [STATIC_CACHE, DATA_CACHE, ASSET_CACHE];
      const keys = await caches.keys();
      await Promise.all(keys.filter((k) => k.startsWith("pu-") && !keep.includes(k)).map((k) => caches.delete(k)));
      await precache(false);
      await self.clients.claim();
    })(),
  );
});

self.addEventListener("message", (event) => {
  const data = event.data;
  if (!data) return;
  if (data.type === "pu-clear") event.waitUntil(clearSaved());
  else if (data.type === "pu-save-page") event.waitUntil(savePage(data.url));
});

self.addEventListener("fetch", (event) => {
  const request = event.request;
  const kind = classify(request.method, request.url, request.mode, self.location.origin);
  if (kind === null) return;
  if (kind === "api" && !allowedRequester(request.referrer, self.location.origin)) return;
  if (kind === "navigate") event.respondWith(navigateOther(event));
  else event.respondWith(fromNetworkFirst(event, kind));
});
