"use client";

import Link from "next/link";
import { useCallback, useEffect, useMemo, useState } from "react";
import { ApiError, getMembers, getRoom, sendControl, sendRetention, type Member, type Retention, type RetentionPlayer, type RetentionSummary, type Room } from "../../../../api/client";
import { useIntentRetry } from "../../../../api/intent";
import { useLive, useTicker } from "../../../../auction/useLive";
import { explainRoomError } from "../../../../rooms/errors";
import { roleShort } from "../../../../rooms/format";
import { formatUnit } from "../../../../rooms/money";
import { roleSlot, tagLabel, type PackLabels } from "../../../../rooms/pool";
import { Button } from "../../../../ui/Button";
import { Icon } from "../../../../ui/Icon";
import { Monogram } from "../../../../ui/kit";
import { RoomFrame } from "../room-frame";
import r from "../room.module.css";
import { frameOf } from "../use-pool-data";
import s from "./retention.module.css";
import { priceAt, summarize, violation, type Rules } from "./retention-math";

interface Data {
  room: Room;
  members: Member[];
}

/** "1d 04:12", or "04:12:09" under a day: how long the window has left. */
export function closesIn(ms: number): string {
  const total = Math.max(0, Math.floor(ms / 1000));
  const d = Math.floor(total / 86400);
  const h = Math.floor(total / 3600) % 24;
  const m = Math.floor(total / 60) % 60;
  const sec = total % 60;
  const pad = (n: number) => String(n).padStart(2, "0");
  return d > 0 ? `${d}d ${pad(h)}:${pad(m)}` : `${pad(h)}:${pad(m)}:${pad(sec)}`;
}

/** "Fri 14 Nov, 8:00 PM" in the viewer's own time. */
function dateTime(iso: string): string {
  const d = new Date(iso);
  return `${d.toLocaleDateString(undefined, { weekday: "short", day: "numeric", month: "short" })}, ${d.toLocaleTimeString(undefined, { hour: "numeric", minute: "2-digit" })}`;
}

type Banner = { tone: "bad" | "ok" | "plain"; icon: string; title: string; body: string } | null;

/**
 * The retention window as the viewer sees it (docs/design Room `retention`, `retentionEditing`,
 * `retentionOverLimit`, `retentionSaved`, `retentionClosed`, `retentionNewFranchise`,
 * `retentionCommissioner`, `poolShortWarning`). A tap changes the picks on this page only; "Save N
 * picks" sends the whole set, the server checks it against the limits and its answer wins. Picks stay
 * editable until the window closes.
 */
export function RetentionView({ roomId }: { roomId: string }) {
  const [data, setData] = useState<Data | null>(null);
  const [loadFailed, setLoadFailed] = useState<string | null>(null);
  const { live, clock, snapshot } = useLive(roomId);
  useTicker(1000);

  const load = useCallback(
    (): Promise<void> =>
      Promise.all([getRoom(roomId), getMembers(roomId)])
        .then(([room, members]) => {
          setData({ room, members });
          setLoadFailed(null);
        })
        .catch((e) => setLoadFailed(e instanceof ApiError && e.status === 404 ? "That room can't be found." : explainRoomError(e).message)),
    [roomId],
  );
  useEffect(() => {
    void load();
  }, [load]);

  const room = data?.room;
  const labels = room?.packLabels as PackLabels | undefined;
  const state = snapshot.state;
  const retention = state?.retention ?? null;
  const frame = frameOf(data);
  const me = room?.myFranchiseId ?? null;
  const now = clock.ready ? clock.now() : null;

  return (
    <RoomFrame
      roomId={roomId}
      hue={frame.hue}
      roomName={room?.config.name ?? ""}
      state={room?.state}
      chip={retention ? (retention.status === "open" ? "RETENTION" : "RETENTION CLOSED") : undefined}
      sub={frame.sub}
      subOverride={frame.commish ? "Retention · Commissioner" : "Retention"}
      mine={frame.mine}
      loaded={!!room}
      commish={frame.commish}
      pre={frame.pre}
      active="room"
      banners={
        loadFailed && (
          <div className={r.banner} role="alert" style={{ background: "var(--bad-tint)" }}>
            <Icon name="error" style={{ color: "var(--bad)" }} />
            <span className={r.bannerText}>
              <b>Couldn&apos;t load retention.</b> <span className={r.bannerSub}>{loadFailed}</span>
            </span>
            <Button size="S" variant="outline" onClick={() => void load()}>
              Retry
            </Button>
          </div>
        )
      }
    >
      {!room || !labels || (!state && !snapshot.missing) ? (
        <div aria-busy="true" data-testid="retention-loading" />
      ) : snapshot.missing || !state || !retention ? (
        <div className={s.empty}>
          <span className={s.emptyTile}>
            <Icon name="bookmark" size={28} />
          </span>
          <span className={s.emptyTitle}>No retention window</span>
          <span className={s.emptyBody}>
            {snapshot.missing || !state
              ? "The auction isn't scheduled yet. Retention opens when the Commissioner schedules a Continue auction."
              : "This auction is Fresh: every player is in the pool and there are no RTM cards."}
          </span>
          <Link href={`/rooms/${roomId}`} className={s.link}>
            Back to the room
          </Link>
        </div>
      ) : (
        <div className={s.stack}>
          {frame.commish && <CommissionerTable roomId={roomId} room={room} members={data!.members} retention={retention} startsAt={state.startsAt} now={now} onChanged={() => live.resync()} />}
          {me && <ManagerPicks roomId={roomId} room={room} labels={labels} retention={retention} me={me} now={now} onChanged={() => live.resync()} startsAt={state.startsAt} />}
          {!frame.commish && !me && <span className={s.note}>You are not a franchise in this room.</span>}
        </div>
      )}
    </RoomFrame>
  );
}

/** The Commissioner's view of every franchise (Room `retentionCommissioner`, `poolShortWarning`). */
function CommissionerTable({
  roomId,
  room,
  members,
  retention,
  startsAt,
  now,
  onChanged,
}: {
  roomId: string;
  room: Room;
  members: Member[];
  retention: Retention;
  startsAt: string;
  now: number | null;
  onChanged: () => void;
}) {
  const intents = useIntentRetry();
  const [busy, setBusy] = useState(false);
  const [problem, setProblem] = useState<string | null>(null);
  const open = retention.status === "open";
  const short = retention.poolShort;
  const franchises = members.flatMap((m) => (m.franchise ? [m.franchise] : []));
  const summaries = new Map((retention.franchises ?? []).map((f) => [f.franchiseId, f]));
  const unit = { displayUnit: room.config.displayUnit };

  async function closeNow() {
    if (busy) return;
    setBusy(true);
    setProblem(null);
    try {
      const answer = await intents.submit("close_retention", (id) => sendControl(roomId, "close_retention", {}, id));
      if (answer.outcome === "rejected") setProblem("The window had already closed. Nothing changed.");
      onChanged();
    } catch (e) {
      setProblem(`${explainRoomError(e).message} Nothing changed.`);
    } finally {
      setBusy(false);
    }
  }

  const rows = franchises.map((f) => {
    const sum = summaries.get(f.id);
    const isNew = !sum || !sum.hasPrevious;
    const status = isNew
      ? { label: "NEW", bg: "var(--surface-2)", ink: "var(--ink-3)" }
      : !open
        ? { label: "KEPT", bg: "var(--team-tint)", ink: "var(--team-ink)" }
        : sum.used > 0
          ? { label: "SAVED", bg: "var(--ok-tint)", ink: "var(--ok)" }
          : { label: "NO PICKS YET", bg: "var(--surface-2)", ink: "var(--ink-2)" };
    return { f, sum, isNew, status };
  });

  return (
    <div className={s.stack}>
      <div className={s.head}>
        <div className={s.headText}>
          <h2 className={s.title}>{open ? "Retention window" : "Retention closed"}</h2>
          <span className={s.intro}>
            {open
              ? "Managers pick who to keep. Saved picks apply when the window closes, or when you close it now."
              : `Closed ${retention.closeAt ? dateTime(retention.closeAt) : ""}. Kept players are on their squads and out of the pool.`}
          </span>
        </div>
        {open && retention.closeAt && (
          <div className={s.closes}>
            <div className={s.closesIn}>
              <span className={s.label}>CLOSES IN</span>
              <span className={s.closesTime} data-testid="closes-in">
                {now === null ? "–" : closesIn(Date.parse(retention.closeAt) - now)}
              </span>
            </div>
            <button type="button" className={s.closeNow} disabled={busy} onClick={() => void closeNow()}>
              <Icon name="lock_clock" size={20} />
              Close now
            </button>
          </div>
        )}
      </div>
      {problem && (
        <div className={s.banner} role="alert" style={{ background: "var(--bad-tint)" }}>
          <Icon name="block" style={{ color: "var(--bad)" }} />
          <span className={s.bannerBody}>{problem}</span>
        </div>
      )}
      {short && (
        <div className={s.banner} role="alert" style={{ background: "var(--warn-tint)" }} data-testid="pool-short">
          <Icon name="warning" style={{ color: "var(--warn-ink)" }} />
          <div className={s.bannerText}>
            <span className={s.bannerTitle} style={{ color: "var(--warn-ink)" }}>
              The pool is short for this auction
            </span>
            <span className={s.bannerBody}>
              {short} Add players before {dateTime(startsAt)} or the start will be refused.
            </span>
            <Link href={`/rooms/${roomId}/pool`} className={s.link}>
              Open player pool
            </Link>
          </div>
        </div>
      )}
      <div className={s.table}>
        <div className={s.headRow}>
          <span>FRANCHISE</span>
          <span>KEPT</span>
          <span>COST</span>
          <span>PURSE AFTER</span>
          <span>RTM</span>
          <span style={{ textAlign: "right" }}>STATUS</span>
        </div>
        {rows.map(({ f, sum, isNew, status }) => (
          <div key={f.id} className={s.cols} style={{ background: f.id === room.myFranchiseId ? "var(--team-tint)" : "transparent" }}>
            <div className={s.who2}>
              <Monogram text={f.monogram} colour={f.colour} size={32} />
              <div className={s.who2Text}>
                <span className={s.who2Name}>{f.name}</span>
                <span className={s.who2Sub}>
                  {isNew || !sum ? "New this season" : `${sum.used} kept · ${formatUnit(sum.cost, unit)} · ${sum.cards} RTM`}
                </span>
              </div>
            </div>
            <span className={s.cell}>{isNew || !sum ? "—" : sum.used}</span>
            <span className={s.cell}>{isNew || !sum ? "—" : formatUnit(sum.cost, unit)}</span>
            <span className={s.cell}>{isNew || !sum ? formatUnit(room.config.purse, unit) : formatUnit(sum.purseAfter, unit)}</span>
            <span className={s.cell}>{isNew || !sum ? 0 : sum.cards}</span>
            <span className={s.status} style={{ background: status.bg, color: status.ink }}>
              {status.label}
            </span>
          </div>
        ))}
      </div>
      <span className={s.note}>
        {open
          ? `New franchises have no previous squad: no retention, no RTM cards. Bidding opens ${dateTime(startsAt)}. Close now applies every saved pick and cannot be undone.`
          : `Bidding opens ${dateTime(startsAt)}.${short ? " The warning is in the audit log." : ""}`}
      </span>
    </div>
  );
}

/** The reason a save was refused, in the words of the mock's `retentionOverLimit`. */
function refusal(reason: string | undefined, name: string | null, mine: RetentionSummary | undefined, labels: PackLabels): Banner {
  const full = mine?.tags.find((t) => t.used >= t.limit);
  switch (reason) {
    case "tag_limit":
      return {
        tone: "bad",
        icon: "block",
        title: full ? `${tagLabel(labels, full.tag)} is full: ${full.used} of ${full.limit}` : "A tag limit is full",
        body: `${name ?? "That player"} wasn't added. Drop a pick of that kind first, or keep another player instead.`,
      };
    case "retention_limit":
      return { tone: "bad", icon: "block", title: `You're at your limit: ${mine?.used ?? 0} of ${mine?.maxRetentions ?? 0}`, body: `${name ?? "That player"} wasn't added. Drop a pick first.` };
    case "purse":
      return { tone: "bad", icon: "block", title: "That costs more than your purse", body: `${name ?? "That player"} wasn't added.` };
    case "no_cost":
      return { tone: "bad", icon: "block", title: "That player has no retention cost", body: `${name ?? "That player"} wasn't added. Ask the Commissioner to set a cost.` };
    case "retention_closed":
      return { tone: "plain", icon: "lock", title: "The window has closed", body: "Your picks are final. Nothing changed." };
    default:
      return { tone: "bad", icon: "block", title: "That wasn't saved", body: `${name ?? "The change"} wasn't saved. Nothing changed.` };
  }
}

/** A manager's picks (Room `retention*`). */
function ManagerPicks({
  roomId,
  room,
  labels,
  retention,
  me,
  now,
  startsAt,
  onChanged,
}: {
  roomId: string;
  room: Room;
  labels: PackLabels;
  retention: Retention;
  me: string;
  now: number | null;
  startsAt: string;
  onChanged: () => void;
}) {
  const intents = useIntentRetry();
  const [busy, setBusy] = useState(false);
  const [banner, setBanner] = useState<Banner>(null);
  const [badId, setBadId] = useState<string | null>(null);
  // The picks as changed on this page, until they are saved; null while they are the saved ones.
  const [draft, setDraft] = useState<string[] | null>(null);
  const [savedNow, setSavedNow] = useState(false);
  const mine = retention.mine ?? undefined;
  const closed = retention.status === "closed";
  const isNew = !mine?.hasPrevious;
  const savedPicks = useMemo(() => mine?.picks ?? [], [mine]);
  const picks = draft ?? savedPicks;
  const dirty = draft !== null && (draft.length !== savedPicks.length || draft.some((id, i) => id !== savedPicks[i]));
  const players = retention.players.filter((p) => p.franchiseId === me);
  const unit = { displayUnit: room.config.displayUnit };
  const slabs = room.config.retention?.slabs ?? [];
  const custom = retention.costMode === "custom";
  const rules: Rules | null = mine
    ? { players, slabs, custom, max: mine.maxRetentions, limits: mine.tags.map((t) => ({ tag: t.tag, limit: t.limit })), purse: mine.purseAfter + mine.cost }
    : null;
  // The saved numbers are the server's; while the picks differ from them the page works them out.
  const sum = mine && rules ? (dirty ? summarize(rules, picks) : { used: mine.used, cost: mine.cost, purseAfter: mine.purseAfter, cards: mine.cards, tags: mine.tags }) : null;
  const saved = !closed && (savedNow || (!dirty && picks.length > 0));

  /** What a row costs: its price as a pick, or as the next pick; "full" when no price covers it. */
  function rowCost(p: RetentionPlayer, on: boolean): string {
    if (on) return formatUnit(priceAt(rules!, picks, picks.indexOf(p.playerId)) ?? p.cost ?? 0, unit);
    if (closed) return "to pool";
    const next = dirty && rules ? priceAt(rules, [...picks, p.playerId], picks.length) : p.cost;
    return next != null ? formatUnit(next, unit) : "full";
  }

  function toggle(p: RetentionPlayer) {
    if (busy || closed || !mine || !rules) return;
    const next = picks.includes(p.playerId) ? picks.filter((x) => x !== p.playerId) : [...picks, p.playerId];
    setSavedNow(false);
    setBadId(null);
    const broken = next.length > picks.length ? violation(rules, next) : null;
    if (broken) {
      setBadId(p.playerId);
      setBanner(refusal(broken, p.name, { ...mine, ...(sum ?? {}) }, labels));
      return;
    }
    setBanner(null);
    setDraft(next);
  }

  async function save() {
    if (busy || closed || !mine) return;
    const sending = picks;
    setBusy(true);
    setBadId(null);
    try {
      const answer = await intents.submit(`retain:${sending.join(",")}`, (id) => sendRetention(roomId, sending, id));
      if (answer.outcome === "rejected") {
        setBanner(refusal(answer.reason, null, mine, labels));
      } else {
        setSavedNow(true);
        setBanner({
          tone: "ok",
          icon: "check_circle",
          title: "Picks saved",
          body: `Saved ${sending.length} ${sending.length === 1 ? "pick" : "picks"}. You can still change them until the window closes; what you have then is what you keep.`,
        });
      }
      onChanged();
    } catch (e) {
      setBanner({ tone: "bad", icon: "block", title: "Couldn't save your picks", body: `${explainRoomError(e).message} Nothing changed.` });
    } finally {
      setBusy(false);
    }
  }

  const bannerNow: Banner = closed
    ? {
        tone: "plain",
        icon: "lock",
        title: retention.closeAt ? `Window closed ${dateTime(retention.closeAt)}` : "Window closed",
        body: `You kept ${mine?.used ?? 0} ${mine?.used === 1 ? "player" : "players"} for ${formatUnit(mine?.cost ?? 0, unit)}. The rest went into the auction pool. You have ${mine?.cards ?? 0} RTM ${mine?.cards === 1 ? "card" : "cards"} for the auction.`,
      }
    : banner;
  const tone = bannerNow?.tone === "bad" ? ["var(--bad-tint)", "var(--bad)"] : bannerNow?.tone === "ok" ? ["var(--ok-tint)", "var(--ok)"] : ["var(--surface-2)", "var(--ink)"];

  return (
    <div className={s.page}>
      <div className={s.main}>
        <div>
          <h2 className={s.title}>{isNew ? "Retention window" : closed ? "Your kept players" : "Keep your core"}</h2>
          <span className={s.intro}>
            {isNew
              ? "Returning franchises are picking who to keep from last season."
              : closed
                ? "These players are on your squad at their retention cost."
                : `Keep up to ${mine?.maxRetentions ?? 0} from last season's squad${mine && mine.tags.length > 0 ? `: ${mine.tags.map((t) => `max ${t.limit} ${tagLabel(labels, t.tag)}`).join(", ")}` : ""}. Every unused pick becomes an RTM card.`}{" "}
            {!closed && retention.closeAt && now !== null && (
              <>
                Window closes in <b className={s.mono}>{closesIn(Date.parse(retention.closeAt) - now)}</b>.
              </>
            )}
          </span>
        </div>
        {bannerNow && (
          <div className={s.banner} role="status" style={{ background: tone[0] }}>
            <Icon name={bannerNow.icon} style={{ color: tone[1] }} />
            <div className={s.bannerText}>
              <span className={s.bannerTitle} style={{ color: tone[1] }}>
                {bannerNow.title}
              </span>
              <span className={s.bannerBody}>{bannerNow.body}</span>
            </div>
          </div>
        )}
        {!isNew && (
          <div className={s.list}>
            {players.map((p) => {
              const on = picks.includes(p.playerId);
              const bad = badId === p.playerId;
              const locked = closed && !on;
              const slot = roleSlot(labels, p.role);
              return (
                <button
                  key={p.playerId}
                  type="button"
                  className={`${s.pick} ${bad ? s.pickBad : on ? s.pickOn : ""}`}
                  aria-pressed={on}
                  disabled={closed}
                  onClick={() => toggle(p)}
                >
                  <span className={`${s.box} ${bad ? s.boxBad : closed && on ? s.boxLocked : on ? s.boxOn : ""}`}>
                    {on ? <Icon name={closed ? "lock" : "check"} size={18} /> : bad ? <Icon name="block" size={18} /> : null}
                  </span>
                  <span className={s.role} style={{ background: `var(--role${slot}-bg)`, color: `var(--role${slot}-ink)` }}>
                    {roleShort(labels.roles, p.role)}
                  </span>
                  <span className={s.who}>
                    <span className={`${s.whoName} ${locked ? s.whoOut : ""}`}>{p.name}</span>
                    <span className={s.whoTag}>{p.tags.map((t) => tagLabel(labels, t)).join(", ") || p.country}</span>
                  </span>
                  <span className={`${s.cost} ${on ? s.costOn : bad ? s.costBad : ""}`}>
                    {rowCost(p, on)}
                  </span>
                </button>
              );
            })}
          </div>
        )}
        {isNew && (
          <div className={s.empty}>
            <span className={s.emptyTile}>
              <Icon name="waving_hand" size={28} />
            </span>
            <span className={s.emptyTitle}>New this season</span>
            <span className={s.emptyBody}>You didn&apos;t have a squad last season, so there&apos;s nobody to keep and no RTM cards. Your whole purse goes into the auction.</span>
          </div>
        )}
      </div>
      <div className={s.side}>
        <div className={s.card}>
          <div className={s.cardHead}>
            <span className={s.label}>{closed || isNew ? "PURSE FOR THE AUCTION" : "PURSE AFTER RETENTION"}</span>
            <span className={s.of}>of {formatUnit(room.config.purse, unit)}</span>
          </div>
          <span className={s.purse} data-testid="retention-purse">
            {formatUnit(sum?.purseAfter ?? room.config.purse, unit)}
          </span>
          <div className={s.tiles}>
            {!isNew &&
              sum?.tags.map((t) => (
                <div key={t.tag} className={`${s.tile} ${t.used >= t.limit && badId !== null ? s.tileBad : ""}`}>
                  <span className={s.tileLabel}>{tagLabel(labels, t.tag).toUpperCase()}</span>
                  <span className={s.tileValue}>
                    {t.used}/{t.limit}
                  </span>
                </div>
              ))}
            <div className={`${s.tile} ${s.tileTeam}`}>
              <span className={s.tileLabel} style={{ color: "var(--team-ink)" }}>
                RTM CARDS
              </span>
              <span className={s.tileValue} style={{ color: "var(--team-ink)" }} data-testid="retention-cards">
                {sum?.cards ?? 0}
              </span>
            </div>
          </div>
          {!closed && !isNew && !custom && slabs.length > 0 && (
            <div className={s.slabs}>
              <span className={s.slabsTitle}>Slab costs</span>
              {slabs.map((slab) => (
                <span key={slab.tag}>
                  {tagLabel(labels, slab.tag ?? "")} picks {(slab.prices ?? []).map((_, i) => i + 1).join(" · ")}:{" "}
                  <span style={{ fontFamily: "var(--font-num)" }}>{(slab.prices ?? []).map((p) => formatUnit(p, unit)).join(" · ")}</span>
                </span>
              ))}
            </div>
          )}
          {!closed && !isNew && (
            <button
              type="button"
              className={`${s.save} ${saved ? s.saved : ""}`}
              disabled={busy || saved}
              aria-live="polite"
              data-testid="retention-save"
              onClick={() => void save()}
            >
              <Icon name={busy ? "progress_activity" : saved ? "check" : "bookmark"} size={20} />
              {busy ? "Saving…" : saved ? "Saved" : `Save ${picks.length} ${picks.length === 1 ? "pick" : "picks"}`}
            </button>
          )}
          <span className={s.note}>
            {closed
              ? "Kept players are final. RTM cards are used at the hammer."
              : isNew
                ? `Bidding opens ${dateTime(startsAt)}.`
                : `Saved picks stay editable until the window closes${retention.closeAt ? ` on ${dateTime(retention.closeAt)}` : ""}. The server applies them then.`}
          </span>
        </div>
      </div>
    </div>
  );
}
