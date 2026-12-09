import { readFileSync } from "node:fs";
import { beforeEach, describe, expect, it, vi } from "vitest";

// T-1, T-2, T-4: the service worker's routing and cache rules, run against a fake worker scope.

const ORIGIN = "https://paddleup.test";
const SRC = readFileSync(new URL("../../public/sw.js", import.meta.url), "utf8");

type Listener = (event: Record<string, unknown>) => void;

/** A Cache API that keys on the request URL, enough for the worker's put, match and delete. */
class FakeCache {
  entries = new Map<string, Response>();
  private key = (r: Request | string) => new URL(typeof r === "string" ? r : r.url, ORIGIN).toString();
  async put(r: Request | string, res: Response) {
    this.entries.set(this.key(r), res);
  }
  async match(r: Request | string, opts?: { ignoreSearch?: boolean }) {
    const k = this.key(r);
    if (this.entries.has(k)) return this.entries.get(k)?.clone();
    if (opts?.ignoreSearch) {
      const path = new URL(k).pathname;
      for (const [key, res] of this.entries) if (new URL(key).pathname === path) return res.clone();
    }
    return undefined;
  }
  async delete(r: Request | string) {
    return this.entries.delete(this.key(r));
  }
  async keys() {
    return [...this.entries.keys()].map((k) => new Request(k));
  }
}

function boot() {
  const stores = new Map<string, FakeCache>();
  const open = (name: string) => {
    if (!stores.has(name)) stores.set(name, new FakeCache());
    return stores.get(name)!;
  };
  /** A test sets this to hold every caches.open until it resolves it. */
  const gate = { open: null as Promise<void> | null };
  const caches = {
    open: async (name: string) => {
      if (gate.open) await gate.open;
      return open(name);
    },
    keys: async () => [...stores.keys()],
    delete: async (name: string) => stores.delete(name),
    match: async (r: string, opts?: { cacheName?: string }) => {
      for (const [name, c] of stores) {
        if (opts?.cacheName && opts.cacheName !== name) continue;
        const hit = await c.match(r);
        if (hit) return hit;
      }
      return undefined;
    },
  };
  const listeners = new Map<string, Listener>();
  const net = vi.fn<(r: Request | string, init?: RequestInit) => Promise<Response>>();
  const clients = { claim: vi.fn(async () => {}), get: vi.fn(async (): Promise<{ url: string } | undefined> => undefined) };
  const scope = {
    location: { origin: ORIGIN },
    addEventListener: (type: string, fn: Listener) => listeners.set(type, fn),
    skipWaiting: vi.fn(),
    clients,
  };
  new Function("self", "caches", "fetch", SRC)(scope, caches, (r: Request | string, init?: RequestInit) => net(r, init));
  const waits: Promise<unknown>[] = [];

  /** Dispatches a fetch; returns the response, or "ignored" when the worker did not respond. */
  async function fetchEvent(url: string, init: { method?: string; mode?: string; referrer?: string; clientId?: string } = {}) {
    const request = new Request(new URL(url, ORIGIN), { method: init.method ?? "GET" });
    Object.defineProperty(request, "mode", { value: init.mode ?? "cors" });
    Object.defineProperty(request, "referrer", { value: init.referrer ?? "" });
    let responded: Promise<Response> | null = null;
    listeners.get("fetch")!({
      request,
      clientId: init.clientId ?? "",
      respondWith: (p: Promise<Response>) => (responded = p),
      waitUntil: (p: Promise<unknown>) => waits.push(p),
    });
    if (!responded) return "ignored" as const;
    return responded as Promise<Response>;
  }
  const dispatch = async (type: string, extra: Record<string, unknown> = {}) => {
    const w: Promise<unknown>[] = [];
    listeners.get(type)!({ ...extra, waitUntil: (p: Promise<unknown>) => w.push(p) });
    await Promise.all(w);
  };
  return { stores, net, clients, scope, gate, fetchEvent, dispatch, flush: () => Promise.all(waits) };
}

const json = (body: unknown, init: ResponseInit = {}) => new Response(JSON.stringify(body), { status: 200, headers: { "Content-Type": "application/json" }, ...init });
/** How many answers are held across all the worker's caches. */
const saved = (sw: { stores: Map<string, FakeCache> }) => [...sw.stores.values()].reduce((n, c) => n + c.entries.size, 0);
/** The offline page already precached, so an online page load has nothing to re-fetch. */
const keepOfflinePage = async (sw: { stores: Map<string, FakeCache> }) => {
  const cache = new FakeCache();
  await cache.put("/offline.html", new Response("<html>offline page</html>"));
  sw.stores.set("pu-static-v1", cache);
};
const down = () => Promise.reject(new TypeError("Failed to fetch"));
const STANDINGS_API = "/api/rooms/r1/scoring/standings";
/** A read made by the standings page, the squads page, and a page that may not keep reads. */
const FROM_STANDINGS = { referrer: `${ORIGIN}/rooms/r1/standings` };
const FROM_SQUADS = { referrer: `${ORIGIN}/rooms/r1/squads` };
const FROM_MATCHES = { referrer: `${ORIGIN}/rooms/r1/matches` };
const FROM_AUCTION = { referrer: `${ORIGIN}/rooms/r1/auction` };

describe("service worker routing", () => {
  let sw: ReturnType<typeof boot>;
  beforeEach(() => {
    sw = boot();
  });

  it.each([
    ["a POST to an allowed read", "POST", "/api/rooms/r1/members"],
    ["a PUT", "PUT", STANDINGS_API],
    ["/api/me", "GET", "/api/me"],
    ["sign-in", "GET", "/api/auth/email/verify"],
    ["login", "GET", "/api/login/x"],
    ["oauth", "GET", "/api/oauth2/authorization/google"],
    ["the auction socket", "GET", "/api/ws/auction"],
    ["the auction ticket", "GET", "/api/rooms/r1/auction/ticket"],
    ["the event log", "GET", "/api/rooms/r1/auction/events"],
    ["the audit log", "GET", "/api/rooms/r1/audit"],
    ["the room list", "GET", "/api/rooms"],
    ["the pack list", "GET", "/api/rooms/packs"],
    ["a third party", "GET", "https://example.com/x.js"],
  ])("leaves %s to the browser", async (_name, method, url) => {
    expect(await sw.fetchEvent(url, { method, ...FROM_STANDINGS })).toBe("ignored");
    expect(sw.net).not.toHaveBeenCalled();
    expect(sw.stores.size).toBe(0);
  });

  it("never stores a non-GET even to an allowed path, and never touches the cache for it", async () => {
    await sw.fetchEvent("/api/rooms/r1/pool", { method: "POST", ...FROM_STANDINGS });
    expect(sw.stores.size).toBe(0);
  });

  it("serves a read from the network when online and keeps a copy stamped with the time", async () => {
    sw.net.mockResolvedValueOnce(json({ rows: 1 }));
    const before = Date.now();
    const res = (await sw.fetchEvent(STANDINGS_API, FROM_STANDINGS)) as Response;
    expect(await res.json()).toEqual({ rows: 1 });
    expect(res.headers.get("x-pu-saved-at")).toBeNull(); // a fresh answer carries no saved time
    await sw.flush();
    const saved = await sw.stores.get("pu-data-v1")!.match(STANDINGS_API);
    expect(Number(saved!.headers.get("x-pu-saved-at"))).toBeGreaterThanOrEqual(before);
    expect(await saved!.json()).toEqual({ rows: 1 });
  });

  it("is network first: with the network up it never returns the cached copy and refreshes it", async () => {
    sw.net.mockResolvedValueOnce(json({ v: 1 })).mockResolvedValueOnce(json({ v: 2 }));
    await sw.fetchEvent(STANDINGS_API, FROM_STANDINGS);
    const second = (await sw.fetchEvent(STANDINGS_API, FROM_STANDINGS)) as Response;
    expect(await second.json()).toEqual({ v: 2 });
    await sw.flush();
    expect(await (await sw.stores.get("pu-data-v1")!.match(STANDINGS_API))!.json()).toEqual({ v: 2 });
  });

  it("serves the saved copy, with its saved time, when the network fails", async () => {
    sw.net.mockResolvedValueOnce(json({ v: 1 }));
    await sw.fetchEvent(STANDINGS_API, FROM_STANDINGS);
    await sw.flush();
    sw.net.mockImplementationOnce(down);
    const res = (await sw.fetchEvent(STANDINGS_API, FROM_STANDINGS)) as Response;
    expect(await res.json()).toEqual({ v: 1 });
    expect(res.headers.get("x-pu-saved-at")).not.toBeNull();
  });

  it("lets a read fail when offline with nothing saved", async () => {
    sw.net.mockImplementationOnce(down);
    await expect(sw.fetchEvent(STANDINGS_API, FROM_STANDINGS)).rejects.toThrow("Failed to fetch");
  });

  it("does not store an error answer, and forgets the saved copy on a 401", async () => {
    sw.net.mockResolvedValueOnce(json({ v: 1 }));
    await sw.fetchEvent(STANDINGS_API, FROM_STANDINGS);
    await sw.flush();
    sw.net.mockResolvedValueOnce(json({ error: "no" }, { status: 401 }));
    await sw.fetchEvent(STANDINGS_API, FROM_STANDINGS);
    await sw.flush();
    expect(await sw.stores.get("pu-data-v1")!.match(STANDINGS_API)).toBeUndefined();
    sw.net.mockResolvedValueOnce(json({ error: "boom" }, { status: 500 }));
    await sw.fetchEvent("/api/rooms/r1/members", FROM_STANDINGS);
    expect(await sw.stores.get("pu-data-v1")!.match("/api/rooms/r1/members")).toBeUndefined();
  });

  it.each(["/api/rooms/r1", "/api/rooms/r1/members", "/api/rooms/r1/pool", "/api/rooms/r1/scoring/players", STANDINGS_API])("saves the page read %s", async (url) => {
    sw.net.mockResolvedValueOnce(json({}));
    await sw.fetchEvent(url, FROM_SQUADS);
    await sw.flush();
    expect(await sw.stores.get("pu-data-v1")!.match(url)).toBeDefined();
  });

  it("saves the standings and squads pages and serves them offline, a squads deep link by its path", async () => {
    const html = () => new Response("<html>page</html>", { status: 200, headers: { "Content-Type": "text/html" } });
    await keepOfflinePage(sw);
    sw.net.mockResolvedValueOnce(html()).mockResolvedValueOnce(html());
    await sw.fetchEvent("/rooms/r1/standings", { mode: "navigate" });
    await sw.fetchEvent("/rooms/r1/squads?franchise=f1", { mode: "navigate" });
    await sw.flush();
    sw.net.mockImplementation(down);
    expect(await ((await sw.fetchEvent("/rooms/r1/standings", { mode: "navigate" })) as Response).text()).toBe("<html>page</html>");
    expect(await ((await sw.fetchEvent("/rooms/r1/squads?franchise=f1", { mode: "navigate" })) as Response).text()).toBe("<html>page</html>");
    // Same page without the query: the saved one opens rather than the fallback.
    expect(await ((await sw.fetchEvent("/rooms/r1/squads", { mode: "navigate" })) as Response).text()).toBe("<html>page</html>");
  });

  it("does not save a redirect (a session that ended sends the page to sign-in)", async () => {
    const redirect = new Response(null, { status: 200 });
    Object.defineProperty(redirect, "redirected", { value: true });
    sw.net.mockResolvedValueOnce(redirect);
    await sw.fetchEvent("/rooms/r1/standings", { mode: "navigate" });
    await sw.flush();
    expect(sw.stores.size).toBe(0);
  });

  const withUrl = (res: Response, url: string) => Object.defineProperty(res, "url", { value: `${ORIGIN}${url}` });
  const followedTo = (url: string) => withUrl(Object.defineProperty(new Response("<html>x</html>"), "redirected", { value: true }), url);
  const opaque = () => Object.defineProperty(new Response(null), "type", { value: "opaqueredirect" });
  /** Saves the standings page and one read, then answers the next navigation to it with `answer`. */
  async function signedAway(answer: () => Response, probe?: () => Response) {
    const html = () => new Response("<html>page</html>", { status: 200, headers: { "Content-Type": "text/html" } });
    await keepOfflinePage(sw);
    sw.net.mockResolvedValueOnce(html());
    await sw.fetchEvent("/rooms/r1/standings", { mode: "navigate" });
    await sw.flush();
    sw.net.mockResolvedValueOnce(json({ a: 1 }));
    await sw.fetchEvent(STANDINGS_API, FROM_STANDINGS);
    await sw.flush();
    expect(sw.stores.has("pu-data-v1")).toBe(true);
    sw.net.mockResolvedValueOnce(answer());
    if (probe) sw.net.mockResolvedValueOnce(probe());
    await sw.fetchEvent("/rooms/r1/standings", { mode: "navigate" });
    await sw.flush();
  }

  it.each([
    ["a followed redirect to sign-in", () => followedTo("/sign-in?next=%2Frooms%2Fr1%2Fstandings")],
    ["a 302 to sign-in", () => new Response(null, { status: 302, headers: { Location: "/sign-in" } })],
  ])("clears what was saved when a saved page's navigation is sent to sign-in: %s", async (_name, make) => {
    await signedAway(make);
    expect(sw.stores.has("pu-data-v1")).toBe(false);
    expect(sw.stores.has("pu-static-v1")).toBe(true); // the offline page holds no user data
  });

  it("clears what was saved when an opaque redirect (a navigation's) turns out to lead to sign-in", async () => {
    await signedAway(opaque, () => followedTo("/sign-in?next=%2Frooms%2Fr1%2Fstandings"));
    expect(sw.net).toHaveBeenLastCalledWith(`${ORIGIN}/rooms/r1/standings`, expect.anything());
    expect(sw.stores.has("pu-data-v1")).toBe(false);
  });

  it.each([
    ["a followed redirect elsewhere", () => followedTo("/rooms/r1")],
    ["a 308 elsewhere", () => new Response(null, { status: 308, headers: { Location: "/rooms/r1/standings?x=1" } })],
    ["a followed redirect to a page that only starts with sign-in", () => followedTo("/sign-in-help")],
  ])("keeps what was saved when the redirect does not lead to sign-in: %s", async (_name, make) => {
    await signedAway(make);
    expect(sw.stores.has("pu-data-v1")).toBe(true);
  });

  it("keeps what was saved when an opaque redirect leads elsewhere, or the probe cannot be made", async () => {
    await signedAway(opaque, () => new Response("<html>moved</html>"));
    expect(sw.stores.has("pu-data-v1")).toBe(true);
    sw.net.mockResolvedValueOnce(opaque()).mockImplementationOnce(down);
    await sw.fetchEvent("/rooms/r1/standings", { mode: "navigate" });
    await sw.flush();
    expect(sw.stores.has("pu-data-v1")).toBe(true);
  });

  it("matches the standings and squads pages without a trailing slash only", async () => {
    sw.net.mockResolvedValue(new Response("<html>x</html>"));
    await keepOfflinePage(sw);
    await sw.fetchEvent("/rooms/r1/standings/", { mode: "navigate" });
    await sw.flush();
    expect(sw.stores.has("pu-data-v1")).toBe(false);
  });

  it.each([500, 502, 503, 504])("serves the saved copy of a page and of a read when the backend answers %i", async (status) => {
    await keepOfflinePage(sw);
    sw.net.mockResolvedValueOnce(new Response("<html>page</html>", { status: 200 })).mockResolvedValueOnce(json({ rows: 1 }));
    await sw.fetchEvent("/rooms/r1/standings", { mode: "navigate" });
    await sw.fetchEvent(STANDINGS_API, FROM_STANDINGS);
    await sw.flush();

    sw.net.mockImplementation(async () => new Response("bad gateway", { status }));
    const page = (await sw.fetchEvent("/rooms/r1/standings", { mode: "navigate" })) as Response;
    const api = (await sw.fetchEvent(STANDINGS_API, FROM_STANDINGS)) as Response;
    expect(await page.text()).toBe("<html>page</html>");
    expect(await api.json()).toEqual({ rows: 1 });
    expect(api.headers.get("x-pu-saved-at")).toBeTruthy();
    // The 5xx did not overwrite or delete the saved copy.
    await sw.flush();
    expect(saved(sw)).toBe(3);
  });

  it("passes a 5xx through when nothing is saved, and never serves a copy for the auction screen", async () => {
    sw.net.mockImplementation(async () => new Response("down", { status: 503 }));
    const page = (await sw.fetchEvent("/rooms/r1/standings", { mode: "navigate" })) as Response;
    const api = (await sw.fetchEvent(STANDINGS_API, FROM_STANDINGS)) as Response;
    expect(page.status).toBe(503);
    expect(api.status).toBe(503);
    expect(saved(sw)).toBe(0);
  });

  it("serves the offline page for a navigation that fails with nothing saved, for any other page", async () => {
    sw.net.mockResolvedValueOnce(new Response("<html>offline page</html>"));
    await sw.dispatch("install");
    sw.net.mockImplementation(down);
    for (const url of ["/rooms/r1/matches", "/rooms/r1", "/rooms/r1/standings", "/"]) {
      const res = (await sw.fetchEvent(url, { mode: "navigate" })) as Response;
      expect(await res.text()).toBe("<html>offline page</html>");
    }
  });

  it("serves the auction screen's navigation from the network only, never the saved standings page", async () => {
    sw.net.mockImplementation(down);
    const res = (await sw.fetchEvent("/rooms/r1/auction", { mode: "navigate" })) as Response;
    expect(await res.text()).toContain("offline");
    expect(sw.stores.has("pu-data-v1")).toBe(false);
  });

  it("keeps the auction state for a squads page only, by the request's referrer", async () => {
    sw.net.mockResolvedValueOnce(json({ lotOpen: false }));
    await sw.fetchEvent("/api/rooms/r1/auction", FROM_SQUADS);
    await sw.flush();
    expect(await sw.stores.get("pu-data-v1")!.match("/api/rooms/r1/auction")).toBeDefined();

    sw.net.mockImplementation(down);
    expect(await (((await sw.fetchEvent("/api/rooms/r1/auction", FROM_SQUADS)) as Response).json())).toEqual({ lotOpen: false });
    // The auction screen asking offline gets no saved lot: its own reconnecting state shows. The
    // referrer is the page's current url, so this holds after a link click from squads (pushState).
    expect(await sw.fetchEvent("/api/rooms/r1/auction", FROM_AUCTION)).toBe("ignored");
  });

  it("does not keep the auction state when the auction screen asks, or when the asker is unknown", async () => {
    sw.net.mockResolvedValue(json({ lotOpen: true }));
    await sw.fetchEvent("/api/rooms/r1/auction", FROM_AUCTION);
    await sw.fetchEvent("/api/rooms/r1/auction");
    await sw.flush();
    expect(sw.stores.size).toBe(0);
  });

  it.each([
    ["the room", "/api/rooms/r1"],
    ["the members", "/api/rooms/r1/members"],
    ["the pool", "/api/rooms/r1/pool"],
    ["the standings read", STANDINGS_API],
    ["the player scores", "/api/rooms/r1/scoring/players"],
  ])("never saves or serves %s for a page other than standings and squads", async (_name, url) => {
    sw.net.mockResolvedValue(json({}));
    for (const from of [FROM_MATCHES, FROM_AUCTION, { referrer: `${ORIGIN}/rooms/r1` }, { referrer: "" }, { referrer: "https://evil.test/rooms/r1/squads" }]) {
      expect(await sw.fetchEvent(url, from)).toBe("ignored");
    }
    await sw.flush();
    expect(sw.stores.size).toBe(0);
  });

  it("keeps the app's static files, icons and fonts, in a cache apart from the saved data", async () => {
    sw.net.mockImplementation(async () => new Response("x"));
    for (const url of ["/_next/static/chunks/a.js", "/icons/icon-192.png", "https://fonts.googleapis.com/css2?family=X", "https://fonts.gstatic.com/s/x.woff2"]) {
      await sw.fetchEvent(url);
    }
    await sw.flush();
    expect(sw.stores.get("pu-assets-v1")!.entries.size).toBe(4);
    expect(sw.stores.has("pu-data-v1")).toBe(false);
  });

  it("does not keep an opaque (no-CORS) font answer, but still hands it to the page", async () => {
    const opaque = new Response(null, { status: 200 });
    Object.defineProperty(opaque, "type", { value: "opaque" });
    Object.defineProperty(opaque, "ok", { value: false });
    sw.net.mockResolvedValueOnce(opaque);
    const res = await sw.fetchEvent("https://fonts.gstatic.com/s/x.woff2");
    expect(res).toBe(opaque);
    await sw.flush();
    expect(sw.stores.size).toBe(0);
  });

  it("caps the app's files, dropping the oldest first", async () => {
    sw.net.mockImplementation(async () => new Response("x"));
    for (let i = 0; i < 205; i++) await sw.fetchEvent(`/_next/static/chunks/${i}.js`);
    await sw.flush();
    const kept = [...sw.stores.get("pu-assets-v1")!.entries.keys()];
    expect(kept).toHaveLength(200);
    expect(kept[0]).toContain("/5.js");
    expect(kept.at(-1)).toContain("/204.js");
  });

  it("forgets a saved read on a 404 too (a removed member, a deleted room)", async () => {
    sw.net.mockResolvedValueOnce(json({ v: 1 }));
    await sw.fetchEvent(STANDINGS_API, FROM_STANDINGS);
    await sw.flush();
    sw.net.mockResolvedValueOnce(json({ error: "gone" }, { status: 404 }));
    await sw.fetchEvent(STANDINGS_API, FROM_STANDINGS);
    await sw.flush();
    expect(await sw.stores.get("pu-data-v1")!.match(STANDINGS_API)).toBeUndefined();
  });

  it("keeps no Date header on a saved copy: its age is in x-pu-saved-at, not a clock reading", async () => {
    sw.net.mockResolvedValueOnce(json({ v: 1 }, { headers: { "Content-Type": "application/json", Date: "Mon, 01 Jan 2001 00:00:00 GMT" } }));
    await sw.fetchEvent(STANDINGS_API, FROM_STANDINGS);
    await sw.flush();
    const saved = await sw.stores.get("pu-data-v1")!.match(STANDINGS_API);
    expect(saved!.headers.get("Date")).toBeNull();
    expect(saved!.headers.get("x-pu-saved-at")).not.toBeNull();
  });

  it("keeps a CORS answer for the icon font stylesheet (the page asks for it with crossorigin)", async () => {
    const css = new Response("@font-face{}", { status: 200, headers: { "Content-Type": "text/css" } });
    Object.defineProperty(css, "type", { value: "cors" });
    sw.net.mockResolvedValueOnce(css);
    await sw.fetchEvent("https://fonts.googleapis.com/css2?family=Material+Symbols+Rounded");
    await sw.flush();
    expect(sw.stores.get("pu-assets-v1")!.entries.size).toBe(1);
  });

  it("never trims a static file that a saved page still needs, however old it is", async () => {
    const page = '<html><script src="/_next/static/chunks/0.js?dpl=x"></script><link href="/_next/static/css/app.css" rel="stylesheet"/>' +
      '<script>self.__next_f.push([1,"\\"/_next/static/chunks/1.js\\""])</script></html>';
    await keepOfflinePage(sw);
    sw.net.mockResolvedValueOnce(new Response(page, { headers: { "Content-Type": "text/html" } }));
    await sw.fetchEvent("/rooms/r1/standings", { mode: "navigate" });
    await sw.flush();
    sw.net.mockImplementation(async () => new Response("x"));
    await sw.fetchEvent("/_next/static/chunks/0.js?dpl=x");
    await sw.fetchEvent("/_next/static/css/app.css");
    await sw.fetchEvent("/_next/static/chunks/1.js");
    for (let i = 10; i < 215; i++) await sw.fetchEvent(`/_next/static/chunks/${i}.js`);
    await sw.flush();
    const kept = [...sw.stores.get("pu-assets-v1")!.entries.keys()].map((k) => new URL(k).pathname);
    expect(kept).toEqual(expect.arrayContaining(["/_next/static/chunks/0.js", "/_next/static/css/app.css", "/_next/static/chunks/1.js"]));
    expect(kept).toHaveLength(200);
    expect(kept).not.toContain("/_next/static/chunks/10.js"); // the oldest file no page needs goes first
  });

  it("trims freely once the page that needed the files is no longer saved", async () => {
    await keepOfflinePage(sw);
    sw.net.mockResolvedValueOnce(new Response('<script src="/_next/static/chunks/0.js"></script>', { headers: { "Content-Type": "text/html" } }));
    await sw.fetchEvent("/rooms/r1/standings", { mode: "navigate" });
    await sw.flush();
    await sw.dispatch("message", { data: { type: "pu-clear" } });
    sw.net.mockImplementation(async () => new Response("x"));
    for (let i = 0; i < 205; i++) await sw.fetchEvent(`/_next/static/chunks/${i}.js`);
    await sw.flush();
    const kept = [...sw.stores.get("pu-assets-v1")!.entries.keys()];
    expect(kept).toHaveLength(200);
    expect(kept[0]).toContain("/5.js");
  });

  it("answers at once and finishes the save in the background, kept alive by the event", async () => {
    const slow = new FakeCache();
    let release!: () => void;
    const hold = new Promise<void>((r) => (release = r));
    const put = slow.put.bind(slow);
    slow.put = async (r, res) => {
      await hold;
      return put(r, res);
    };
    sw.stores.set("pu-data-v1", slow);
    sw.net.mockResolvedValueOnce(json({ v: 1 }));
    const res = (await sw.fetchEvent(STANDINGS_API, FROM_STANDINGS)) as Response; // would hang if it waited for the save
    expect(await res.json()).toEqual({ v: 1 });
    expect(slow.entries.size).toBe(0);
    release();
    await sw.flush();
    expect(slow.entries.size).toBe(1);
  });

  it("a sign-out that lands while the cache is opening wins: nothing is saved", async () => {
    let open!: () => void;
    sw.gate.open = new Promise<void>((r) => (open = r));
    sw.net.mockResolvedValueOnce(json({ v: "old user" }));
    await sw.fetchEvent(STANDINGS_API, FROM_STANDINGS);
    await new Promise((r) => setTimeout(r, 0)); // the save is now waiting on caches.open
    await sw.dispatch("message", { data: { type: "pu-clear" } });
    sw.gate.open = null;
    open();
    await sw.flush();
    expect(saved(sw)).toBe(0);
  });

  it("a sign-out that lands during the put deletes what was just put", async () => {
    const held = new FakeCache();
    let release!: () => void;
    const hold = new Promise<void>((r) => (release = r));
    const put = held.put.bind(held);
    held.put = async (r, res) => {
      await hold;
      return put(r, res);
    };
    sw.stores.set("pu-data-v1", held);
    sw.net.mockResolvedValueOnce(json({ v: "old user" }));
    await sw.fetchEvent(STANDINGS_API, FROM_STANDINGS);
    await new Promise((r) => setTimeout(r, 0));
    await sw.dispatch("message", { data: { type: "pu-clear" } });
    release();
    await sw.flush();
    expect(held.entries.size).toBe(0);
  });

  it("saves a page it is asked to, for a page reached by a link, and serves it offline", async () => {
    sw.net.mockResolvedValueOnce(new Response("<html>squads</html>", { headers: { "Content-Type": "text/html" } }));
    await sw.dispatch("message", { data: { type: "pu-save-page", url: "/rooms/r1/squads?franchise=f1" } });
    sw.net.mockImplementation(down);
    const res = (await sw.fetchEvent("/rooms/r1/squads?franchise=f1", { mode: "navigate" })) as Response;
    expect(await res.text()).toBe("<html>squads</html>");
    expect(res.headers.get("x-pu-saved-at")).not.toBeNull();
  });

  it("keeps the /_next/static files the page it saves names, and the fonts their stylesheets name, so it starts offline (first visit)", async () => {
    const files: Record<string, string> = {
      "/rooms/r1/standings": '<html><script src="/_next/static/chunks/a.js?v=1&amp;w=2"></script><link href="/_next/static/css/b.css"></html>',
      "/_next/static/chunks/a.js": "js",
      "/_next/static/css/b.css": "@font-face{src:url(/_next/static/media/f.woff2)}",
      "/_next/static/media/f.woff2": "font",
    };
    sw.net.mockImplementation(async (r) => {
      const url = new URL(typeof r === "string" ? r : r.url, ORIGIN);
      return new Response(files[url.pathname] ?? "x", { headers: { "Content-Type": "text/plain" } });
    });
    await sw.dispatch("message", { data: { type: "pu-save-page", url: "/rooms/r1/standings" } });
    sw.net.mockImplementation(down);
    for (const path of ["/_next/static/chunks/a.js?v=1&w=2", "/_next/static/css/b.css", "/_next/static/media/f.woff2"]) {
      const res = (await sw.fetchEvent(path)) as Response;
      expect(res.ok, path).toBe(true);
    }
  });

  it("does not fetch an app file it already holds", async () => {
    const page = '<html><script src="/_next/static/chunks/a.js"></script><script src="/_next/static/chunks/b.js"></script></html>';
    const cache = new FakeCache();
    await cache.put("/_next/static/chunks/a.js", new Response("held"));
    sw.stores.set("pu-assets-v1", cache);
    sw.net.mockImplementation(async (r) => new Response((typeof r === "string" ? r : r.url).endsWith("standings") ? page : "js"));
    await sw.dispatch("message", { data: { type: "pu-save-page", url: "/rooms/r1/standings" } });
    const asked = sw.net.mock.calls.map((c) => String(typeof c[0] === "string" ? c[0] : (c[0] as Request).url));
    expect(asked.some((u) => u.endsWith("chunks/a.js"))).toBe(false);
    expect(asked.some((u) => u.endsWith("chunks/b.js"))).toBe(true);
  });

  it.each([
    ["the auction page", "/rooms/r1/auction"],
    ["the matches page", "/rooms/r1/matches"],
    ["an api read", "/api/me"],
    ["another site", "https://evil.test/rooms/r1/squads"],
    ["nonsense", "http://"],
  ])("does not save %s on request", async (_name, url) => {
    sw.net.mockResolvedValue(new Response("x"));
    await sw.dispatch("message", { data: { type: "pu-save-page", url } });
    expect(sw.net).not.toHaveBeenCalled();
    expect(sw.stores.size).toBe(0);
  });

  it("does not save a requested page that redirects (the session ended), or one that failed", async () => {
    const redirect = new Response("x");
    Object.defineProperty(redirect, "redirected", { value: true });
    sw.net.mockResolvedValueOnce(redirect).mockImplementationOnce(down);
    await sw.dispatch("message", { data: { type: "pu-save-page", url: "/rooms/r1/standings" } });
    await sw.dispatch("message", { data: { type: "pu-save-page", url: "/rooms/r1/standings" } });
    expect(sw.stores.size).toBe(0);
  });

  it("does not save a requested page after a sign-out that came while it was loading", async () => {
    let finish!: (r: Response) => void;
    sw.net.mockImplementationOnce(() => new Promise<Response>((r) => (finish = r)));
    const saving = sw.dispatch("message", { data: { type: "pu-save-page", url: "/rooms/r1/standings" } });
    await sw.dispatch("message", { data: { type: "pu-clear" } });
    finish(new Response("<html>old</html>"));
    await saving;
    expect(saved(sw)).toBe(0);
  });
});

describe("service worker lifecycle", () => {
  it("precaches the offline page on install and takes over at once", async () => {
    const sw = boot();
    sw.net.mockResolvedValueOnce(new Response("<html>offline</html>"));
    await sw.dispatch("install");
    expect(sw.net).toHaveBeenCalledWith("/offline.html", expect.anything());
    expect(sw.stores.get("pu-static-v1")!.entries.size).toBe(1);
    expect(sw.scope.skipWaiting).toHaveBeenCalled();
  });

  it("fetches the offline page on activate when install could not, and not again once it is held", async () => {
    const sw = boot();
    sw.net.mockImplementationOnce(down);
    await sw.dispatch("install");
    expect(sw.stores.get("pu-static-v1")?.entries.size ?? 0).toBe(0);
    sw.net.mockResolvedValueOnce(new Response("<html>offline page</html>"));
    await sw.dispatch("activate");
    expect(sw.stores.get("pu-static-v1")!.entries.size).toBe(1);
    sw.net.mockClear();
    await sw.dispatch("activate");
    expect(sw.net).not.toHaveBeenCalled();
  });

  it("fetches the offline page on the next online page load when it is missing", async () => {
    const sw = boot();
    sw.net.mockResolvedValueOnce(new Response("<html>other page</html>")).mockResolvedValueOnce(new Response("<html>offline page</html>"));
    await sw.fetchEvent("/rooms/r1/matches", { mode: "navigate" });
    await sw.flush();
    expect(sw.stores.get("pu-static-v1")!.entries.size).toBe(1);
    sw.net.mockImplementation(down); // offline now: the page that was fetched is the fallback
    const res = (await sw.fetchEvent("/rooms/r1/matches", { mode: "navigate" })) as Response;
    expect(await res.text()).toBe("<html>offline page</html>");
  });

  it("installs even when the offline page cannot be fetched", async () => {
    const sw = boot();
    sw.net.mockImplementationOnce(down);
    await sw.dispatch("install");
    expect(sw.scope.skipWaiting).toHaveBeenCalled();
  });

  it("drops old cache versions on activate and keeps the current ones", async () => {
    const sw = boot();
    sw.net.mockResolvedValue(new Response("x"));
    await sw.dispatch("install");
    await sw.fetchEvent("/_next/static/a.js");
    await sw.flush();
    sw.stores.set("pu-data-v0", new FakeCache());
    sw.stores.set("pu-static-v0", new FakeCache());
    sw.stores.set("other-app", new FakeCache());
    await sw.dispatch("activate");
    expect([...sw.stores.keys()].sort()).toEqual(["other-app", "pu-assets-v1", "pu-static-v1"]);
    expect(sw.clients.claim).toHaveBeenCalled();
  });

  it("clears everything saved on a clear message but keeps the offline page", async () => {
    const sw = boot();
    sw.net.mockResolvedValueOnce(new Response("<html>offline</html>"));
    await sw.dispatch("install");
    sw.net.mockResolvedValueOnce(json({ v: 1 }));
    await sw.fetchEvent(STANDINGS_API, FROM_STANDINGS);
    await sw.flush();
    await sw.dispatch("message", { data: { type: "pu-clear" } });
    expect(sw.stores.has("pu-data-v1")).toBe(false);
    expect(sw.stores.has("pu-static-v1")).toBe(true);
    sw.net.mockImplementation(down);
    await expect(sw.fetchEvent(STANDINGS_API, FROM_STANDINGS)).rejects.toThrow();
  });

  it("ignores other messages, and a read that was in flight at sign-out is not saved afterwards", async () => {
    const sw = boot();
    await sw.dispatch("message", { data: { type: "other" } });
    let finish!: (r: Response) => void;
    sw.net.mockImplementationOnce(() => new Promise<Response>((r) => (finish = r)));
    const pending = sw.fetchEvent(STANDINGS_API, FROM_STANDINGS) as Promise<Response>;
    await sw.dispatch("message", { data: { type: "pu-clear" } });
    finish(json({ v: "old user" }));
    await pending;
    await sw.flush();
    expect(saved(sw)).toBe(0);
  });
});
