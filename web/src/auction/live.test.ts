import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { ApiError, type AuctionEvent, type AuctionState } from "../api/client";
import { ServerClock } from "./clock";
import { createLive, topicOf, type Connect, type Environment, type Socket } from "./live";

const ROOM = "room-1";
const A = "fr-a";
const B = "fr-b";

function state(over: Partial<AuctionState> = {}): AuctionState {
  return {
    phase: "live",
    startsAt: "2030-03-01T10:00:00Z",
    serverNow: "2030-03-01T10:00:03Z",
    lastSeq: 3,
    lotCount: 6,
    lot: { no: 1, playerId: "p1", name: "Player 1", country: "Chile", role: "BAT", tags: [], set: "S", position: 0, basePrice: 20 },
    lotOpen: true,
    currentBid: 0,
    passedBy: [],
    standings: [],
    unsold: [],
    connected: [],
    ready: [],
    bidLimits: [{ reason: "purse", above: 1000 }],
    heldMs: 0,
    round: "main",
    unsoldPool: [],
    pickCounts: [],
    myPicks: [],
    waiting: [],
    resumeLobbySeconds: 120,
    lotsClosed: 0,
    upcoming: [],
    upcomingLastSet: false,
    nextBid: 20,
    deadline: "2030-03-01T10:00:20Z",
    ...over,
  };
}

function bidEvent(seq: number, amount: number, franchiseId = B): AuctionEvent {
  return { seq, at: "x", kind: "bid_accepted", franchiseId, lot: 1, payload: { amount, deadline: "2030-03-01T10:00:30Z", nextBid: amount + 5 } };
}

/** A fake STOMP socket the test drives. */
class FakeSocket implements Socket {
  subs = new Map<string, (body: string) => void>();
  closed = false;
  constructor(readonly ticket: string) {}
  subscribe(destination: string, onBody: (body: string) => void) {
    this.subs.set(destination, onBody);
  }
  close() {
    this.closed = true;
  }
  send(destination: string, body: unknown) {
    this.subs.get(destination)?.(JSON.stringify(body));
  }
}

function setup(first: AuctionState = state()) {
  const sockets: { socket: FakeSocket; handlers: Parameters<Connect>[1] }[] = [];
  const connect: Connect = (ticket, handlers) => {
    const socket = new FakeSocket(ticket);
    sockets.push({ socket, handlers });
    return { close: () => socket.close() };
  };
  const listeners: Record<string, Set<() => void>> = { online: new Set(), offline: new Set(), visible: new Set() };
  const env: Environment = {
    on(event, cb) {
      listeners[event].add(cb);
      return () => listeners[event].delete(cb);
    },
  };
  let tickets = 0;
  let fetches: AuctionState[] = [first];
  const getAuction = vi.fn(async () => {
    const next = fetches.length > 1 ? fetches.shift()! : fetches[0];
    return next;
  });
  const getTicket = vi.fn(async () => ({ ticket: `t${++tickets}` }));
  const clock = new ServerClock(() => Date.now());
  const live = createLive({ roomId: ROOM, getAuction, getTicket, connect, clock, env, mono: () => Date.now() });
  return {
    live,
    sockets,
    getAuction,
    getTicket,
    setFetches: (...s: AuctionState[]) => (fetches = s),
    fire: (e: "online" | "offline" | "visible") => listeners[e].forEach((cb) => cb()),
    /** Opens the socket of the latest attempt, as the server would, and waits for the first fetch. */
    async connectLatest() {
      await vi.advanceTimersByTimeAsync(0);
      const last = sockets[sockets.length - 1];
      last.handlers.onConnect(last.socket);
      await vi.advanceTimersByTimeAsync(0);
      return last;
    },
  };
}

beforeEach(() => {
  vi.useFakeTimers();
  vi.setSystemTime(Date.parse("2030-03-01T10:00:03Z"));
});
afterEach(() => vi.useRealTimers());

describe("createLive", () => {
  it("connects with a ticket, subscribes to the topic and presence, and is synced only after a fetch", async () => {
    const t = setup();
    t.live.start();
    await vi.advanceTimersByTimeAsync(0);
    expect(t.sockets[0].socket.ticket).toBe("t1");
    expect(t.live.snapshot().synced).toBe(false);

    t.sockets[0].handlers.onConnect(t.sockets[0].socket);
    expect([...t.sockets[0].socket.subs.keys()]).toEqual([topicOf(ROOM), `${topicOf(ROOM)}/presence`]);
    expect(t.live.snapshot().synced).toBe(false); // subscribed, fetch not applied yet
    await vi.advanceTimersByTimeAsync(0);

    expect(t.live.snapshot()).toMatchObject({ connection: "live", synced: true });
    expect(t.live.snapshot().state?.lastSeq).toBe(3);
  });

  it("patches a bid into the state and drops a seq it already has", async () => {
    const t = setup();
    t.live.start();
    const { socket } = await t.connectLatest();

    socket.send(topicOf(ROOM), bidEvent(4, 20));
    expect(t.live.snapshot().state).toMatchObject({ currentBid: 20, leaderFranchiseId: B, nextBid: 25, lastSeq: 4, deadline: "2030-03-01T10:00:30Z" });
    // The bid limits hold for the whole lot, so the patch keeps them as read.
    expect(t.live.snapshot().state?.bidLimits).toEqual(state().bidLimits);

    socket.send(topicOf(ROOM), bidEvent(4, 99, A));
    socket.send(topicOf(ROOM), bidEvent(3, 99, A));
    expect(t.live.snapshot().state).toMatchObject({ currentBid: 20, leaderFranchiseId: B, lastSeq: 4 });
    expect(t.getAuction).toHaveBeenCalledTimes(1);
  });

  it("keeps the bids and passes it applies, for the Bids feed, once each and in order", async () => {
    const t = setup();
    t.live.start();
    const { socket } = await t.connectLatest();
    expect(t.live.snapshot().bids).toEqual([]);

    socket.send(topicOf(ROOM), bidEvent(4, 20));
    socket.send(topicOf(ROOM), { seq: 5, at: "x", kind: "passed", franchiseId: A, lot: 1, payload: {} });
    socket.send(topicOf(ROOM), bidEvent(5, 99, A)); // a seq it has: not kept twice
    expect(t.live.snapshot().bids.map((e) => [e.seq, e.kind])).toEqual([
      [4, "bid_accepted"],
      [5, "passed"],
    ]);
  });

  it("never trims the open lot's bids when earlier lots' events overflow the cap", async () => {
    const t = setup(state({ lastSeq: 0, lot: { no: 2, playerId: "p2", name: "Player 2", country: "Chile", role: "BAT", tags: [], set: "S", position: 1, basePrice: 20 } }));
    t.live.start();
    const { socket } = await t.connectLatest();
    const on = (seq: number, lot: number): AuctionEvent => ({ ...bidEvent(seq, 20 + seq), lot });
    for (let seq = 1; seq <= 150; seq++) socket.send(topicOf(ROOM), on(seq, 1)); // lot 1: earlier
    for (let seq = 151; seq <= 400; seq++) socket.send(topicOf(ROOM), on(seq, 2)); // lot 2: the open lot
    const kept = t.live.snapshot().bids;
    expect(kept.filter((e) => e.lot === 2)).toHaveLength(250);
    expect(kept.some((e) => e.seq === 151)).toBe(true);
    expect(kept.filter((e) => e.lot === 1).length).toBeLessThanOrEqual(0);
  });

  it("trims by what is not the open lot, never by lot number: a re-opened lot's higher number came first (AC-2)", async () => {
    const t = setup(state({ lastSeq: 0, lot: { no: 4, playerId: "p4", name: "Player 4", country: "Chile", role: "BAT", tags: [], set: "S", position: 1, basePrice: 20 } }));
    t.live.start();
    const { socket } = await t.connectLatest();
    const on = (seq: number, lot: number): AuctionEvent => ({ ...bidEvent(seq, 20 + seq), lot });
    for (let seq = 1; seq <= 150; seq++) socket.send(topicOf(ROOM), on(seq, 12)); // lot 3 re-opened as 12: played first
    for (let seq = 151; seq <= 400; seq++) socket.send(topicOf(ROOM), on(seq, 4)); // lot 4: the open lot, a lower number
    const kept = t.live.snapshot().bids;
    expect(kept.filter((e) => e.lot === 4)).toHaveLength(250);
    expect(kept.filter((e) => e.lot === 12)).toHaveLength(0);
  });

  it("keeps the events it applied from the buffer after the first fetch, and not a gap it refetched over", async () => {
    const t = setup();
    let release: (s: AuctionState) => void = () => {};
    t.getAuction.mockImplementationOnce(() => new Promise<AuctionState>((r) => (release = r)));
    t.live.start();
    await vi.advanceTimersByTimeAsync(0);
    const { socket, handlers } = t.sockets[0];
    handlers.onConnect(socket);
    socket.send(topicOf(ROOM), bidEvent(4, 25, B));
    socket.send(topicOf(ROOM), bidEvent(5, 30, A));
    release(state({ lastSeq: 3 }));
    await vi.advanceTimersByTimeAsync(0);
    expect(t.live.snapshot().bids.map((e) => e.seq)).toEqual([4, 5]);

    t.setFetches(state({ lastSeq: 8, currentBid: 50 }));
    socket.send(topicOf(ROOM), bidEvent(8, 50, A)); // 6 and 7 missed: the events page covers them
    await vi.advanceTimersByTimeAsync(0);
    expect(t.live.snapshot().bids.map((e) => e.seq)).toEqual([4, 5]);
  });

  it("refetches on a seq gap and stays unsynced until the fetch lands", async () => {
    const t = setup();
    t.live.start();
    const { socket } = await t.connectLatest();
    t.setFetches(state({ lastSeq: 6, currentBid: 30, leaderFranchiseId: A, nextBid: 35 }));

    socket.send(topicOf(ROOM), bidEvent(6, 30, A)); // 4 and 5 were missed
    expect(t.live.snapshot().synced).toBe(false);
    await vi.advanceTimersByTimeAsync(0);

    expect(t.getAuction).toHaveBeenCalledTimes(2);
    expect(t.live.snapshot()).toMatchObject({ synced: true });
    expect(t.live.snapshot().state).toMatchObject({ lastSeq: 6, currentBid: 30 });
  });

  it.each(["lot_sold", "lot_unsold", "lot_opened", "lot_resumed", "auction_started", "auction_ended"])(
    "refetches on %s",
    async (kind) => {
      const t = setup();
      t.live.start();
      const { socket } = await t.connectLatest();
      t.setFetches(state({ lastSeq: 4 }));

      socket.send(topicOf(ROOM), { seq: 4, at: "x", kind, lot: 1, payload: {} });
      expect(t.live.snapshot().synced).toBe(false);
      await vi.advanceTimersByTimeAsync(0);

      expect(t.getAuction).toHaveBeenCalledTimes(2);
      expect(t.live.snapshot()).toMatchObject({ synced: true });
      expect(t.live.snapshot().state?.lastSeq).toBe(4);
    },
  );

  it("applies events that arrived while the first fetch was in flight, in order", async () => {
    const t = setup();
    let release: (s: AuctionState) => void = () => {};
    t.getAuction.mockImplementationOnce(() => new Promise<AuctionState>((r) => (release = r)));
    t.live.start();
    await vi.advanceTimersByTimeAsync(0);
    const { socket, handlers } = t.sockets[0];
    handlers.onConnect(socket);

    socket.send(topicOf(ROOM), bidEvent(5, 30, A)); // arrives before 4
    socket.send(topicOf(ROOM), bidEvent(4, 25, B));
    socket.send(topicOf(ROOM), bidEvent(3, 1, B)); // already in the fetched state
    release(state({ lastSeq: 3 }));
    await vi.advanceTimersByTimeAsync(0);

    expect(t.live.snapshot().synced).toBe(true);
    expect(t.live.snapshot().state).toMatchObject({ lastSeq: 5, currentBid: 30, leaderFranchiseId: A });
  });

  it("reports reconnecting within 3 s of going offline, freezes the clock and locks until a fetch", async () => {
    const t = setup();
    t.live.start();
    await t.connectLatest();
    expect(t.live.snapshot().frozenLeft).toBeNull();

    t.fire("offline");

    expect(t.live.snapshot()).toMatchObject({ connection: "reconnecting", synced: false });
    expect(t.live.snapshot().frozenLeft).toBe(17_000); // deadline 10:00:20, server now 10:00:03
    await vi.advanceTimersByTimeAsync(5000);
    expect(t.live.snapshot().frozenLeft).toBe(17_000); // still frozen while time passes

    t.setFetches(state({ lastSeq: 9, currentBid: 55 }));
    t.fire("online");
    await t.connectLatest();

    expect(t.live.snapshot()).toMatchObject({ connection: "live", synced: true, frozenLeft: null });
    expect(t.live.snapshot().state?.lastSeq).toBe(9);
  });

  it("reports reconnecting when the socket closes (a missed heartbeat) and reconnects with a new ticket", async () => {
    const t = setup();
    t.live.start();
    const first = await t.connectLatest();

    first.handlers.onClose();
    expect(t.live.snapshot()).toMatchObject({ connection: "reconnecting", synced: false });

    await vi.advanceTimersByTimeAsync(600);
    expect(t.getTicket).toHaveBeenCalledTimes(2);
    const second = await t.connectLatest();
    expect(second.socket.ticket).toBe("t2");
    expect(t.live.snapshot()).toMatchObject({ connection: "live", synced: true });
  });

  it("ignores a late message from a socket it has already replaced", async () => {
    const t = setup();
    t.live.start();
    const first = await t.connectLatest();
    first.handlers.onClose();
    await vi.advanceTimersByTimeAsync(600);
    await t.connectLatest();

    first.socket.send(topicOf(ROOM), bidEvent(4, 77, A));

    expect(t.live.snapshot().state?.currentBid).toBe(0);
  });

  it("backs off between failed attempts and Retry tries at once", async () => {
    const t = setup();
    t.getTicket.mockRejectedValue(new Error("down"));
    t.live.start();
    await vi.advanceTimersByTimeAsync(0);
    expect(t.getTicket).toHaveBeenCalledTimes(1);
    expect(t.live.snapshot().connection).toBe("reconnecting");

    await vi.advanceTimersByTimeAsync(499);
    expect(t.getTicket).toHaveBeenCalledTimes(1);
    await vi.advanceTimersByTimeAsync(2);
    expect(t.getTicket).toHaveBeenCalledTimes(2);

    t.getTicket.mockResolvedValue({ ticket: "ok" });
    t.live.retry();
    await t.connectLatest();
    expect(t.live.snapshot()).toMatchObject({ connection: "live", synced: true });
  });

  it("locks when a hidden tab comes back and unlocks only after a fresh fetch", async () => {
    const t = setup();
    t.live.start();
    await t.connectLatest();
    let release: (s: AuctionState) => void = () => {};
    t.getAuction.mockImplementationOnce(() => new Promise<AuctionState>((r) => (release = r)));

    t.fire("visible");
    expect(t.live.snapshot().synced).toBe(false);
    expect(t.live.snapshot().state?.lastSeq).toBe(3);

    release(state({ lastSeq: 8, currentBid: 70 }));
    await vi.advanceTimersByTimeAsync(0);
    expect(t.live.snapshot()).toMatchObject({ synced: true });
    expect(t.live.snapshot().state).toMatchObject({ lastSeq: 8, currentBid: 70 });
  });

  it("applies presence from the topic while the auction is scheduled", async () => {
    const t = setup(state({ phase: "scheduled", lotOpen: false, lot: undefined, nextBid: undefined, lastSeq: 1 }));
    t.live.start();
    const { socket } = await t.connectLatest();

    socket.send(`${topicOf(ROOM)}/presence`, { connected: [A, B], ready: [A] });

    expect(t.live.snapshot()).toMatchObject({ connected: [A, B], ready: [A] });
  });

  it("marks a room with no auction as missing instead of retrying", async () => {
    const t = setup();
    t.getAuction.mockRejectedValue(new ApiError(404, { error: "no_auction" }));
    t.live.start();
    await t.connectLatest();

    expect(t.live.snapshot()).toMatchObject({ missing: true, state: null });
  });

  it("stop closes the socket and ignores everything after", async () => {
    const t = setup();
    t.live.start();
    const { socket } = await t.connectLatest();

    t.live.stop();
    socket.send(topicOf(ROOM), bidEvent(4, 20));
    t.fire("offline");

    expect(socket.closed).toBe(true);
    expect(t.live.snapshot().state?.currentBid).toBe(0);
  });

  it("takes the server's answer to a ready toggle as presence", async () => {
    const t = setup(state({ phase: "scheduled", lotOpen: false, lot: undefined, nextBid: undefined, lastSeq: 1 }));
    t.live.start();
    await t.connectLatest();

    t.live.applyPresence({ connected: [A], ready: [A] });

    expect(t.live.snapshot()).toMatchObject({ connected: [A], ready: [A] });
  });

  it("freezes the lobby countdown when it drops, including once past the start", async () => {
    const t = setup(state({ phase: "scheduled", lotOpen: false, lot: undefined, nextBid: undefined, deadline: undefined, startsAt: "2030-03-01T10:00:13Z", lastSeq: 1 }));
    t.live.start();
    await t.connectLatest();

    t.fire("offline");
    expect(t.live.snapshot().frozenLeft).toBe(10_000);

    t.fire("online");
    t.setFetches(state({ phase: "scheduled", lotOpen: false, lot: undefined, nextBid: undefined, deadline: undefined, startsAt: "2030-03-01T10:00:13Z", lastSeq: 1 }));
    await t.connectLatest();
    await vi.advanceTimersByTimeAsync(20_000);
    t.fire("offline");
    expect(t.live.snapshot().frozenLeft).toBeLessThan(0);
  });

  it("a fetch with no open socket never marks the feed live (review 1)", async () => {
    const t = setup();
    t.live.start();
    const { socket, handlers } = await t.connectLatest();
    socket.close();
    handlers.onClose(); // dropped: backing off
    expect(t.live.snapshot()).toMatchObject({ connection: "reconnecting", synced: false });

    t.fire("visible"); // a fetch during the backoff
    await vi.advanceTimersByTimeAsync(0);
    expect(t.live.snapshot()).toMatchObject({ connection: "reconnecting", synced: false });
    t.live.resync();
    await vi.advanceTimersByTimeAsync(0);
    expect(t.live.snapshot()).toMatchObject({ connection: "reconnecting", synced: false });
  });

  it("a fetch that finishes after the socket dropped does not unlock bidding (review 1)", async () => {
    const t = setup();
    t.live.start();
    const first = await t.connectLatest();
    let release: (s: AuctionState) => void = () => {};
    t.getAuction.mockImplementationOnce(() => new Promise<AuctionState>((r) => (release = r)));
    t.live.resync();
    first.handlers.onClose();
    release(state({ lastSeq: 9 }));
    await vi.advanceTimersByTimeAsync(0);

    expect(t.live.snapshot()).toMatchObject({ connection: "reconnecting", synced: false });
  });

  it("refetches when an event arrives while the room has no auction (review 2)", async () => {
    const t = setup();
    t.getAuction.mockRejectedValueOnce(new ApiError(404, { error: "no_auction" }));
    t.live.start();
    const { socket } = await t.connectLatest();
    expect(t.live.snapshot()).toMatchObject({ missing: true, state: null });

    socket.send(topicOf(ROOM), { seq: 1, at: "x", kind: "auction_scheduled", franchiseId: null, lot: null, payload: {} });
    await vi.advanceTimersByTimeAsync(0);

    expect(t.live.snapshot()).toMatchObject({ missing: false, synced: true });
    expect(t.live.snapshot().state?.phase).toBe("live");
  });

  it("reads again when an event arrived during a fetch that answered 404 (review 2)", async () => {
    const t = setup();
    let reject: (e: unknown) => void = () => {};
    t.getAuction.mockImplementationOnce(() => new Promise<AuctionState>((_, r) => (reject = r)));
    t.live.start();
    const { socket } = await t.connectLatest(); // first fetch is in flight
    socket.send(topicOf(ROOM), { seq: 1, at: "x", kind: "auction_scheduled", franchiseId: null, lot: null, payload: {} });
    reject(new ApiError(404, { error: "no_auction" }));
    await vi.advanceTimersByTimeAsync(0);

    expect(t.getAuction).toHaveBeenCalledTimes(2);
    expect(t.live.snapshot()).toMatchObject({ missing: false, synced: true });
  });

  it("does not loop when the second read is a 404 with nothing new buffered (review 2)", async () => {
    const t = setup();
    t.getAuction.mockRejectedValue(new ApiError(404, { error: "no_auction" }));
    t.live.start();
    const { socket } = await t.connectLatest();
    socket.send(topicOf(ROOM), { seq: 1, at: "x", kind: "auction_scheduled", franchiseId: null, lot: null, payload: {} });
    await vi.advanceTimersByTimeAsync(0);

    expect(t.getAuction).toHaveBeenCalledTimes(2); // first read, then the one the event asked for
    expect(t.live.snapshot()).toMatchObject({ missing: true });
  });

  it("keeps presence that arrived while a fetch was in flight (review 3)", async () => {
    const t = setup(state({ phase: "scheduled", lotOpen: false, lot: undefined, nextBid: undefined, lastSeq: 1 }));
    t.live.start();
    const { socket } = await t.connectLatest();
    let release: (s: AuctionState) => void = () => {};
    t.getAuction.mockImplementationOnce(() => new Promise<AuctionState>((r) => (release = r)));
    t.live.resync();

    socket.send(`${topicOf(ROOM)}/presence`, { connected: [A, B], ready: [A] });
    release(state({ phase: "scheduled", lotOpen: false, lot: undefined, nextBid: undefined, lastSeq: 1, connected: [A], ready: [] }));
    await vi.advanceTimersByTimeAsync(0);

    expect(t.live.snapshot()).toMatchObject({ connected: [A, B], ready: [A] });
  });

  it("a REST fetch does not reset the backoff while the socket never connected (review 4)", async () => {
    const t = setup();
    t.live.start();
    await vi.advanceTimersByTimeAsync(0);
    t.sockets[0].handlers.onClose(); // never connected: attempt 1 waits 500 ms
    t.live.resync();
    await vi.advanceTimersByTimeAsync(0);
    await vi.advanceTimersByTimeAsync(500); // retry 2 opens
    t.sockets[1].handlers.onClose(); // closes again: must wait 1000 ms, not 500
    const tickets = t.getTicket.mock.calls.length;
    await vi.advanceTimersByTimeAsync(600);
    expect(t.getTicket.mock.calls.length).toBe(tickets);
    await vi.advanceTimersByTimeAsync(500);
    expect(t.getTicket.mock.calls.length).toBe(tickets + 1);
  });

  it("carries the new lot number of a re-opened lot to the notice (CR3-4)", async () => {
    const t = setup();
    t.live.start();
    const { socket } = await t.connectLatest();
    socket.send(topicOf(ROOM), {
      seq: 4,
      at: "x",
      kind: "lot_reopened",
      franchiseId: A,
      lot: 3,
      payload: { newLot: 12, reason: "Wrong paddle", amount: 400 },
    });
    expect(t.live.snapshot().adminEvent).toMatchObject({ kind: "lot_reopened", lot: 3, newLot: 12, reason: "Wrong paddle" });
  });

  it("raises a lot timer notice for a change that arrives live and reads the state again (bid-timer AC-9)", async () => {
    const t = setup();
    t.live.start();
    const { socket } = await t.connectLatest();
    expect(t.live.snapshot().adminEvent).toBeNull();
    const fetched = t.getAuction.mock.calls.length;
    t.setFetches(state({ lastSeq: 4, config: { lotSeconds: 20, openLotSeconds: 10, gapSeconds: 5, ladder: [], nextLotNo: 2 } }));

    socket.send(topicOf(ROOM), { seq: 4, at: "x", kind: "lot_timer_changed", payload: { from: 10, to: 20 } });

    expect(t.live.snapshot().adminEvent).toMatchObject({ seq: 4, kind: "lot_timer_changed", timer: { from: 10, to: 20 }, lot: null });
    await vi.advanceTimersByTimeAsync(0);
    expect(t.getAuction.mock.calls.length).toBeGreaterThan(fetched);
    expect(t.live.snapshot().state?.config?.lotSeconds).toBe(20);
    expect(t.live.snapshot().state?.config?.openLotSeconds).toBe(10);
  });

  it("raises no timer notice for a change the state already holds: a replay or a late duplicate", async () => {
    const t = setup(state({ lastSeq: 7 }));
    t.live.start();
    const { socket } = await t.connectLatest();

    socket.send(topicOf(ROOM), { seq: 5, at: "x", kind: "lot_timer_changed", payload: { from: 10, to: 20 } });
    socket.send(topicOf(ROOM), { seq: 7, at: "x", kind: "lot_timer_changed", payload: { from: 20, to: 12 } });

    expect(t.live.snapshot().adminEvent).toBeNull();
  });

  it("ignores a timer event with no usable values", async () => {
    const t = setup();
    t.live.start();
    const { socket } = await t.connectLatest();

    socket.send(topicOf(ROOM), { seq: 4, at: "x", kind: "lot_timer_changed", payload: {} });

    expect(t.live.snapshot().adminEvent).toBeNull();
  });

  describe("ownBid (my answer as an early copy of my broadcast)", () => {
    const mine = (seq: number, amount: number): AuctionEvent => ({
      ...bidEvent(seq, amount, A),
      at: "answer",
    });

    it("patches the price, leader, timer and next bid when its seq is the next one", async () => {
      const t = setup();
      t.live.start();
      await t.connectLatest();
      const before = t.getAuction.mock.calls.length;

      t.live.ownBid(mine(4, 20));

      expect(t.live.snapshot().state).toMatchObject({ currentBid: 20, leaderFranchiseId: A, nextBid: 25, lastSeq: 4, deadline: "2030-03-01T10:00:30Z" });
      expect(t.live.snapshot().bids.map((e) => e.seq)).toEqual([4]);
      expect(t.getAuction.mock.calls.length).toBe(before);
    });

    it("lets the broadcast that follows only replace the feed copy: one entry, state untouched", async () => {
      const t = setup();
      t.live.start();
      const { socket } = await t.connectLatest();
      t.live.ownBid(mine(4, 20));
      const state4 = t.live.snapshot().state;

      socket.send(topicOf(ROOM), bidEvent(4, 20, A));

      const { bids, state: after } = t.live.snapshot();
      expect(bids).toHaveLength(1);
      expect(bids[0].at).toBe("x"); // the broadcast's copy
      expect(after).toBe(state4);
      expect(t.getAuction).toHaveBeenCalledTimes(1);
    });

    it("keeps one feed entry when the broadcast came first", async () => {
      const t = setup();
      t.live.start();
      const { socket } = await t.connectLatest();
      socket.send(topicOf(ROOM), bidEvent(4, 20, A));

      t.live.ownBid(mine(4, 20));

      expect(t.live.snapshot().bids).toHaveLength(1);
      expect(t.live.snapshot().bids[0].at).toBe("x");
      expect(t.live.snapshot().state?.lastSeq).toBe(4);
    });

    it("stashes an answer that is ahead of earlier events and applies it right after them, with no re-read", async () => {
      const t = setup();
      t.live.start();
      const { socket } = await t.connectLatest();

      t.live.ownBid(mine(5, 25));
      expect(t.live.snapshot().state).toMatchObject({ lastSeq: 3, currentBid: 0 });
      expect(t.live.snapshot().bids).toEqual([]);

      socket.send(topicOf(ROOM), bidEvent(4, 20, B));
      expect(t.live.snapshot().state).toMatchObject({ lastSeq: 5, currentBid: 25, leaderFranchiseId: A, nextBid: 30 });
      expect(t.live.snapshot().bids.map((e) => e.seq)).toEqual([4, 5]);
      expect(t.getAuction).toHaveBeenCalledTimes(1);

      socket.send(topicOf(ROOM), bidEvent(5, 25, A));
      expect(t.live.snapshot().bids.map((e) => e.seq)).toEqual([4, 5]);
      expect(t.live.snapshot().bids[1].at).toBe("x");
    });

    it("drains the stash across several events, in seq order", async () => {
      const t = setup();
      t.live.start();
      const { socket } = await t.connectLatest();

      t.live.ownBid(mine(6, 30));
      socket.send(topicOf(ROOM), bidEvent(4, 20, B));
      expect(t.live.snapshot().state?.lastSeq).toBe(4);
      socket.send(topicOf(ROOM), bidEvent(5, 25, B));

      expect(t.live.snapshot().state).toMatchObject({ lastSeq: 6, currentBid: 30, leaderFranchiseId: A });
    });

    it("buffers an answer while unsynced and applies it after the fetch, once", async () => {
      const t = setup();
      let release: (s: AuctionState) => void = () => {};
      t.getAuction.mockImplementationOnce(() => new Promise<AuctionState>((r) => (release = r)));
      t.live.start();
      await vi.advanceTimersByTimeAsync(0);
      const { socket, handlers } = t.sockets[0];
      handlers.onConnect(socket);

      t.live.ownBid(mine(4, 20));
      socket.send(topicOf(ROOM), bidEvent(4, 20, A)); // the broadcast replaces the buffered copy
      release(state({ lastSeq: 3 }));
      await vi.advanceTimersByTimeAsync(0);

      expect(t.live.snapshot()).toMatchObject({ synced: true });
      expect(t.live.snapshot().state).toMatchObject({ lastSeq: 4, currentBid: 20, leaderFranchiseId: A });
      expect(t.live.snapshot().bids).toHaveLength(1);
      expect(t.getAuction).toHaveBeenCalledTimes(1);
    });

    it("drops an answer the state already has", async () => {
      const t = setup(state({ lastSeq: 7, currentBid: 40 }));
      t.live.start();
      await t.connectLatest();

      t.live.ownBid(mine(6, 35));

      expect(t.live.snapshot().state).toMatchObject({ lastSeq: 7, currentBid: 40 });
      expect(t.live.snapshot().bids).toEqual([]);
    });

    it("lets a refetch drop the stash at or below the state's seq, then applies nothing late", async () => {
      const t = setup();
      t.live.start();
      const { socket } = await t.connectLatest();
      t.live.ownBid(mine(5, 25));

      t.setFetches(state({ lastSeq: 6, currentBid: 30, leaderFranchiseId: B }));
      socket.send(topicOf(ROOM), bidEvent(7, 35, B)); // a gap: refetch
      await vi.advanceTimersByTimeAsync(0);
      expect(t.live.snapshot().state).toMatchObject({ lastSeq: 6, currentBid: 30, leaderFranchiseId: B });

      socket.send(topicOf(ROOM), bidEvent(7, 35, B));
      expect(t.live.snapshot().state).toMatchObject({ lastSeq: 7, currentBid: 35, leaderFranchiseId: B });
      expect(t.live.snapshot().bids.some((e) => e.at === "answer")).toBe(false);
    });

    it("does not apply an answer for a lot that is not the open one", async () => {
      const t = setup();
      t.live.start();
      await t.connectLatest();

      t.live.ownBid({ ...mine(4, 20), lot: 2 });

      expect(t.live.snapshot().state).toMatchObject({ lastSeq: 3, currentBid: 0 });
    });
  });
});
