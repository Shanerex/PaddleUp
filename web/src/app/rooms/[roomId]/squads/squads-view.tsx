"use client";

import Link from "next/link";
import { useEffect, useMemo, useRef, useState, useSyncExternalStore } from "react";
import { auctionPath, getAuction, getPlayerSeason, type AuctionState, type Member, type PlayerSeason } from "../../../../api/client";
import { squadView } from "../../../../auction/squads";
import { useLive } from "../../../../auction/useLive";
import { HOME } from "../../../../auth/redirect";
import { noteRead, SAVED_HEADER, useSavedAt, useSavedPage } from "../../../../pwa/saved";
import { useScoringRead } from "../../../../rooms/use-scoring-read";
import { AppShell, shell } from "../../../../ui/AppShell";
import { Button, ButtonLink } from "../../../../ui/Button";
import { Icon } from "../../../../ui/Icon";
import { OfflineBanner } from "../offline-banner";
import { RoomFrame } from "../room-frame";
import r from "../room.module.css";
import { frameOf, usePoolData } from "../use-pool-data";
import { pillText, SquadChips, SquadPanel, type SquadPhase, type SquadWho } from "./squad-panel";
import s from "./squads.module.css";

/** The state the squad view reads for a room with no auction yet: no standings, no lot. */
const NO_AUCTION: Parameters<typeof squadView>[0] = { standings: [], lotOpen: false, unsoldPool: [] };

/** The address does not change under a mounted page; it is read when the page renders. */
const noSubscription = () => () => {};

/** How often the page asks for the state itself while the live feed is down. */
export const FALLBACK_MS = 5000;

/** A state the fallback poll fetched, with the headers of the answer (they say when it was a saved copy). */
export type Fetched = { state: AuctionState; headers: Headers | undefined };

/**
 * The state fetched directly while the live feed is down or stale, so the squads still move on a
 * lost connection. Nothing is fetched while the feed is live; the answer is dropped once it is, and
 * again when the feed goes down the next time (an old outage's answer is never shown as new).
 * The poll's answers are not counted as reads here: the page counts one once it is what it shows.
 */
export function useFallbackState(roomId: string, active: boolean): Fetched | null {
  const [fetched, setFetched] = useState<Fetched | null>(null);
  useEffect(() => {
    if (!active) return;
    let stopped = false;
    const pull = () => {
      let headers: Headers | undefined;
      return getAuction(roomId, "poll", (h) => (headers = h))
        .then((state) => !stopped && setFetched((prev) => (prev && prev.state.lastSeq === state.lastSeq && prev.headers?.get(SAVED_HEADER) === headers?.get(SAVED_HEADER) ? prev : { state, headers })))
        .catch(() => {});
    };
    void pull();
    const id = setInterval(() => void pull(), FALLBACK_MS);
    return () => {
      stopped = true;
      clearInterval(id);
      setFetched(null);
    };
  }, [roomId, active]);
  return active ? fetched : null;
}

/**
 * Squads (docs/design Room `squadLive`, `squadEmpty`): one chip per franchise and the picked
 * franchise's squad. The auction state's `standings` carry every franchise's squad and purse; the
 * live feed refreshes them on each hammer. Every room member sees every squad.
 */
export function SquadsView({ roomId, initialFranchise = null }: { roomId: string; initialFranchise?: string | null }) {
  useSavedPage();
  const { data, missing, loadFailed, load } = usePoolData(roomId);
  const { live, snapshot } = useLive(roomId);
  // A lost or stale connection falls back to fetching the state until the feed is back.
  const offline = snapshot.connection === "reconnecting";
  // The offline banner already says it all when the page is drawn from the saved copy.
  const savedAt = useSavedAt();
  const fetched = useFallbackState(roomId, offline);
  const showsFetched = !!fetched && (!snapshot.state || fetched.state.lastSeq >= snapshot.state.lastSeq);
  const state = showsFetched ? fetched.state : snapshot.state;
  // The poll's answer may be the saved copy. It counts as a read only while it is what is on
  // screen; when the live snapshot is newer the read counts as live (and the poll's own answer,
  // not being noted, cannot bring the banner back on every poll).
  // Once the feed is live again the auction state on screen is the server's own: the read counts
  // as live even if the live re-read's answer lost the ordering race to a saved poll answer.
  const feedLive = snapshot.connection === "live";
  useEffect(() => {
    if (fetched) noteRead(showsFetched ? fetched.headers : undefined, auctionPath(roomId));
    else if (feedLive) noteRead(undefined, auctionPath(roomId));
  }, [fetched, showsFetched, feedLive, roomId]);
  // A copy saved for another ?franchise= can open for this address (the worker falls back to the
  // page without its query): once hydrated, the address in the bar is the one that counts.
  const addressed = useSyncExternalStore(
    noSubscription,
    () => new URLSearchParams(window.location.search).get("franchise"),
    () => initialFranchise,
  );
  const [chosen, setPicked] = useState<string | null>(null);
  const picked = chosen ?? addressed;
  // Season points follow the server on focus, like the standings they add up to.
  const season = useScoringRead<PlayerSeason[]>(`${roomId}:players`, () => getPlayerSeason(roomId));
  const seasonPoints = useMemo(() => (season.data ? new Map(season.data.map((p) => [p.poolPlayerId, p.total])) : null), [season.data]);

  // The room's own state (the header chip) changes when the auction goes live or ends: read it again.
  const phase0 = state?.phase ?? null;
  const lastPhase = useRef(phase0);
  useEffect(() => {
    if (lastPhase.current !== null && phase0 !== null && lastPhase.current !== phase0) void load();
    lastPhase.current = phase0;
  }, [phase0, load]);

  const f = frameOf(data);
  const room = data?.room;
  const pool = data?.pool;
  const members = data?.members;

  const whoOf = useMemo(() => {
    const byId = new Map<string, SquadWho>();
    for (const m of (members ?? []) as Member[]) {
      if (m.franchise) byId.set(m.franchise.id, { name: m.franchise.name, monogram: m.franchise.monogram, colour: m.franchise.colour, manager: m.franchise.id === room?.myFranchiseId ? "You" : m.displayName, mine: m.franchise.id === room?.myFranchiseId });
    }
    return byId;
  }, [members, room?.myFranchiseId]);

  // No auction yet (the state read is a 404): every franchise still shows its empty squad and full purse.
  const noAuction = !state && snapshot.missing;
  const squads = useMemo(
    () => (room && pool && (state || noAuction) ? squadView(state ?? NO_AUCTION, pool, room, [...whoOf.keys()]) : null),
    [state, noAuction, room, pool, whoOf],
  );

  if (missing) {
    return (
      <AppShell>
        <div className={shell.centered}>
          <div className={shell.empty}>
            <h1 className={shell.emptyTitle}>Can&apos;t find that room</h1>
            <p className={shell.emptyBody}>It doesn&apos;t exist, or you&apos;re not in it.</p>
            <ButtonLink href={HOME} variant="brand" size="M48">
              Back to rooms
            </ButtonLink>
          </div>
        </div>
      </AppShell>
    );
  }

  // Franchises in the auction's order; before the auction exists, the room's own.
  const franchiseIds = squads ? squads.map((x) => x.franchiseId) : [...whoOf.keys()];
  const shownId = picked && franchiseIds.includes(picked) ? picked : room?.myFranchiseId && franchiseIds.includes(room.myFranchiseId) ? room.myFranchiseId : (franchiseIds[0] ?? null);
  const unknown: SquadWho = { name: "Franchise", monogram: "", colour: "", manager: null, mine: false };
  const firstWords = franchiseIds.map((id) => (whoOf.get(id) ?? unknown).name.split(" ")[0]);
  const chips = franchiseIds.map((id, i) => {
    const who = whoOf.get(id) ?? unknown;
    // The first word of the name, as the mock draws it, unless another franchise starts the same way.
    const short = firstWords.filter((w) => w === firstWords[i]).length > 1 ? who.name : firstWords[i];
    return { id, label: who.mine ? "You" : short, monogram: who.monogram, colour: who.colour };
  });
  const phase: SquadPhase = !state ? "none" : state.phase === "scheduled" ? "scheduled" : state.phase === "ended" ? "ended" : "live";
  const firstHammer = !!state && state.lotsClosed === 0 && !!squads && squads.every((x) => x.empty);
  const shown = squads?.find((x) => x.franchiseId === shownId) ?? null;

  return (
    <RoomFrame
      roomId={roomId}
      hue={f.hue}
      roomName={room?.config.name ?? ""}
      state={room?.state}
      chip={phase === "scheduled" && state?.startsAt ? pillText(phase, state.startsAt) : undefined}
      sub={f.sub}
      mine={f.mine}
      loaded={!!room}
      commish={f.commish}
      pre={f.pre}
      active="squads"
      banners={
        <>
          <OfflineBanner what="squads" />
          {offline && savedAt === null && (
            <div className={r.banner} role="status" style={{ background: "var(--warn-tint)" }} data-testid="squads-offline">
              <Icon name="sync_problem" style={{ color: "var(--warn-ink)" }} />
              <span className={r.bannerText}>
                <b>Live updates paused.</b> <span className={r.bannerSub}>Checking for new buys every few seconds.</span>
              </span>
              <Button size="S" variant="outline" onClick={live.retry}>
                Retry
              </Button>
            </div>
          )}
          {loadFailed && data && (
            <div className={r.banner} role="alert" style={{ background: "var(--bad-tint)" }}>
              <Icon name="error" style={{ color: "var(--bad)" }} />
              <span className={r.bannerText}>
                <b>Couldn&apos;t refresh the room.</b> <span className={r.bannerSub}>Showing what we had. {loadFailed}</span>
              </span>
              <Button size="S" variant="outline" onClick={() => void load()}>
                Retry
              </Button>
            </div>
          )}
        </>
      }
    >
      <div className={s.page}>
        <Link href={`/rooms/${roomId}`} className={s.back}>
          <Icon name="arrow_back" size={20} />
          Room
        </Link>
        {!room || !pool ? (
          loadFailed ? (
            <div className={r.card} role="alert">
              <b>Couldn&apos;t load the squads.</b>
              <span className={r.note}>{loadFailed}</span>
              <div>
                <Button variant="primary" onClick={() => void load()}>
                  Try again
                </Button>
              </div>
            </div>
          ) : (
            <div aria-busy="true" className={s.skeleton} />
          )
        ) : (
          <>
            {chips.length > 0 && <SquadChips items={chips} pickedId={shownId} onPick={setPicked} />}
            {shown && (
              <SquadPanel
                squad={shown}
                who={whoOf.get(shown.franchiseId) ?? unknown}
                config={room.config}
                phase={phase}
                startsAt={state?.startsAt ?? null}
                firstHammer={firstHammer}
                rtmCards={state?.cards?.find((c) => c.franchiseId === shown.franchiseId)?.cards ?? 0}
                season={seasonPoints ? { roomId, points: seasonPoints } : undefined}
              />
            )}
          </>
        )}
      </div>
    </RoomFrame>
  );
}
