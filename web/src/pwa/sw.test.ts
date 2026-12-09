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
}

function boot() {
  const stores = new Map<string, FakeCache>();
  const open = (name: string) => {
    if (!stores.has(name)) stores.set(name, new FakeCache());
    return stores.get(name)!;
  };
  const caches = {
    open: async (name: string) => open(name),
    keys: async () => [...stores.keys()],
    delete: async (name: string) => stores.delete(name),
    match: async (r: string) => {
      for (const c of stores.values()) {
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
  return { stores, net, clients, scope, fetchEvent, dispatch, flush: () => Promise.all(waits) };
}

const json = (body: unknown, init: ResponseInit = {}) => new Response(JSON.stringify(body), { status: 200, headers: { "Content-Type": "application/json" }, ...init });
const down = () => Promise.reject(new TypeError("Failed to fetch"));
const STANDINGS_API = "/api/rooms/r1/scoring/standings";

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
    ["a third party", "GET", "https://example.com/x.js"],
  ])("leaves %s to the browser", async (_name, method, url) => {
    expect(await sw.fetchEvent(url, { method })).toBe("ignored");
    expect(sw.net).not.toHaveBeenCalled();
    expect(sw.stores.size).toBe(0);
  });

  it("never stores a non-GET even to an allowed path, and never touches the cache for it", async () => {
    await sw.fetchEvent("/api/rooms/r1/pool", { method: "POST" });
    expect(sw.stores.size).toBe(0);
  });

  it("serves a read from the network when online and keeps a copy stamped with the time", async () => {
    sw.net.mockResolvedValueOnce(json({ rows: 1 }));
    const before = Date.now();
    const res = (await sw.fetchEvent(STANDINGS_API)) as Response;
    expect(await res.json()).toEqual({ rows: 1 });
    expect(res.headers.get("x-pu-saved-at")).toBeNull(); // a fresh answer carries no saved time
    await sw.flush();
    const saved = await sw.stores.get("pu-data-v1")!.match(STANDINGS_API);
    expect(Number(saved!.headers.get("x-pu-saved-at"))).toBeGreaterThanOrEqual(before);
    expect(await saved!.json()).toEqual({ rows: 1 });
  });

  it("is network first: with the network up it never returns the cached copy and refreshes it", async () => {
    sw.net.mockResolvedValueOnce(json({ v: 1 })).mockResolvedValueOnce(json({ v: 2 }));
    await sw.fetchEvent(STANDINGS_API);
    const second = (await sw.fetchEvent(STANDINGS_API)) as Response;
    expect(await second.json()).toEqual({ v: 2 });
    await sw.flush();
    expect(await (await sw.stores.get("pu-data-v1")!.match(STANDINGS_API))!.json()).toEqual({ v: 2 });
  });

  it("serves the saved copy, with its saved time, when the network fails", async () => {
    sw.net.mockResolvedValueOnce(json({ v: 1 }));
    await sw.fetchEvent(STANDINGS_API);
    sw.net.mockImplementationOnce(down);
    const res = (await sw.fetchEvent(STANDINGS_API)) as Response;
    expect(await res.json()).toEqual({ v: 1 });
    expect(res.headers.get("x-pu-saved-at")).not.toBeNull();
  });

  it("lets a read fail when offline with nothing saved", async () => {
    sw.net.mockImplementationOnce(down);
    await expect(sw.fetchEvent(STANDINGS_API)).rejects.toThrow("Failed to fetch");
  });

  it("does not store an error answer, and forgets the saved copy on a 401", async () => {
    sw.net.mockResolvedValueOnce(json({ v: 1 }));
    await sw.fetchEvent(STANDINGS_API);
    await sw.flush();
    sw.net.mockResolvedValueOnce(json({ error: "no" }, { status: 401 }));
    await sw.fetchEvent(STANDINGS_API);
    expect(await sw.stores.get("pu-data-v1")!.match(STANDINGS_API)).toBeUndefined();
    sw.net.mockResolvedValueOnce(json({ error: "boom" }, { status: 500 }));
    await sw.fetchEvent("/api/rooms/r1/members");
    expect(await sw.stores.get("pu-data-v1")!.match("/api/rooms/r1/members")).toBeUndefined();
  });

  it.each(["/api/rooms/r1", "/api/rooms/r1/members", "/api/rooms/r1/pool", "/api/rooms/r1/scoring/players", STANDINGS_API])("saves the page read %s", async (url) => {
    sw.net.mockResolvedValueOnce(json({}));
    await sw.fetchEvent(url);
    await sw.flush();
    expect(await sw.stores.get("pu-data-v1")!.match(url)).toBeDefined();
  });

  it("saves the standings and squads pages and serves them offline, a squads deep link by its path", async () => {
    const html = () => new Response("<html>page</html>", { status: 200, headers: { "Content-Type": "text/html" } });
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

  it("keeps the auction state for a squads page only", async () => {
    sw.clients.get.mockResolvedValue({ url: `${ORIGIN}/rooms/r1/squads` });
    sw.net.mockResolvedValueOnce(json({ lotOpen: false }));
    await sw.fetchEvent("/api/rooms/r1/auction", { clientId: "c1" });
    await sw.flush();
    expect(await sw.stores.get("pu-data-v1")!.match("/api/rooms/r1/auction")).toBeDefined();

    sw.net.mockImplementation(down);
    expect(await (((await sw.fetchEvent("/api/rooms/r1/auction", { clientId: "c1" })) as Response).json())).toEqual({ lotOpen: false });
    // The auction screen asking offline gets no saved lot: its own reconnecting state shows.
    sw.clients.get.mockResolvedValue({ url: `${ORIGIN}/rooms/r1/auction` });
    await expect(sw.fetchEvent("/api/rooms/r1/auction", { clientId: "c2" })).rejects.toThrow("Failed to fetch");
  });

  it("does not keep the auction state when the auction screen asks, or when the asker is unknown", async () => {
    sw.clients.get.mockResolvedValue({ url: `${ORIGIN}/rooms/r1/auction` });
    sw.net.mockResolvedValue(json({ lotOpen: true }));
    await sw.fetchEvent("/api/rooms/r1/auction", { clientId: "c1" });
    sw.clients.get.mockResolvedValue(undefined);
    await sw.fetchEvent("/api/rooms/r1/auction");
    await sw.flush();
    expect(sw.stores.size).toBe(0);
  });

  it("keeps the app's static files, icons and fonts", async () => {
    sw.net.mockImplementation(async () => new Response("x"));
    for (const url of ["/_next/static/chunks/a.js", "/icons/icon-192.png", "https://fonts.googleapis.com/css2?family=X", "https://fonts.gstatic.com/s/x.woff2"]) {
      await sw.fetchEvent(url);
    }
    await sw.flush();
    expect(sw.stores.get("pu-data-v1")!.entries.size).toBe(4);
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
    expect([...sw.stores.keys()].sort()).toEqual(["other-app", "pu-data-v1", "pu-static-v1"]);
    expect(sw.clients.claim).toHaveBeenCalled();
  });

  it("clears everything saved on a clear message but keeps the offline page", async () => {
    const sw = boot();
    sw.net.mockResolvedValueOnce(new Response("<html>offline</html>"));
    await sw.dispatch("install");
    sw.net.mockResolvedValueOnce(json({ v: 1 }));
    await sw.fetchEvent(STANDINGS_API);
    await sw.flush();
    await sw.dispatch("message", { data: { type: "pu-clear" } });
    expect(sw.stores.has("pu-data-v1")).toBe(false);
    expect(sw.stores.has("pu-static-v1")).toBe(true);
    sw.net.mockImplementation(down);
    await expect(sw.fetchEvent(STANDINGS_API)).rejects.toThrow();
  });

  it("ignores other messages, and a read that was in flight at sign-out is not saved afterwards", async () => {
    const sw = boot();
    await sw.dispatch("message", { data: { type: "other" } });
    let finish!: (r: Response) => void;
    sw.net.mockImplementationOnce(() => new Promise<Response>((r) => (finish = r)));
    const pending = sw.fetchEvent(STANDINGS_API) as Promise<Response>;
    await sw.dispatch("message", { data: { type: "pu-clear" } });
    finish(json({ v: "old user" }));
    await pending;
    await sw.flush();
    expect(sw.stores.has("pu-data-v1")).toBe(false);
  });
});
