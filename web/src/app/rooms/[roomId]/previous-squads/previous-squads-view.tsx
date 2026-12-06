"use client";

import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import {
  ApiError,
  getMembers,
  getPool,
  getPreviousSquads,
  getRoom,
  saveConfig,
  savePreviousSquad,
  type Member,
  type Pool,
  type PoolPlayer,
  type PreviousSquads,
  type Room,
} from "../../../../api/client";
import { HOME } from "../../../../auth/redirect";
import { explainRoomError } from "../../../../rooms/errors";
import { formatUnit } from "../../../../rooms/money";
import { roleShort } from "../../../../rooms/format";
import { roleSlot, tagLabel, tagText, type PackLabels } from "../../../../rooms/pool";
import { AppShell, shell } from "../../../../ui/AppShell";
import { Button, ButtonLink } from "../../../../ui/Button";
import { Icon } from "../../../../ui/Icon";
import { Monogram } from "../../../../ui/kit";
import { Sheet, sheetStyles } from "../../../../ui/Sheet";
import { RoomFrame } from "../room-frame";
import r from "../room.module.css";
import { frameOf } from "../use-pool-data";
import s from "./previous-squads.module.css";

interface Data {
  room: Room;
  members: Member[];
  pool: Pool;
  squads: PreviousSquads | null;
}

/**
 * The Commissioner's previous squads (docs/design Room `prevSquads`, `prevSquadsCustomCost`): give
 * each franchise the players it had last season, pick slab or custom retention costs, and set the
 * retentions per franchise. Every change is saved at once and the server's reply is what shows;
 * everything locks when the auction is scheduled. A franchise with no players is new this season.
 */
export function PreviousSquadsView({ roomId }: { roomId: string }) {
  const [data, setData] = useState<Data | null>(null);
  const [missing, setMissing] = useState(false);
  const [loadFailed, setLoadFailed] = useState<string | null>(null);
  const [selected, setSelected] = useState<string | null>(null);
  const [adding, setAdding] = useState(false);
  const [query, setQuery] = useState("");
  const [busy, setBusy] = useState(false);
  const [problem, setProblem] = useState<string | null>(null);
  const seq = useRef(0);

  const load = useCallback((): Promise<void> => {
    const mine = ++seq.current;
    return Promise.all([getRoom(roomId), getMembers(roomId), getPool(roomId)])
      .then(async ([room, members, pool]) => {
        const squads = room.myRole === "commissioner" ? await getPreviousSquads(roomId) : null;
        if (mine !== seq.current) return;
        setData({ room, members, pool, squads });
        setLoadFailed(null);
        setMissing(false);
      })
      .catch((e) => {
        if (mine !== seq.current) return;
        if (e instanceof ApiError && e.status === 404) setMissing(true);
        else setLoadFailed(explainRoomError(e).message);
      });
  }, [roomId]);

  useEffect(() => {
    void load();
    const onVisible = () => document.visibilityState === "visible" && void load();
    document.addEventListener("visibilitychange", onVisible);
    return () => document.removeEventListener("visibilitychange", onVisible);
  }, [load]);

  const room = data?.room;
  const labels = room?.packLabels as PackLabels | undefined;
  const squads = data?.squads ?? null;
  const frame = frameOf(data);
  const franchises = useMemo(() => (data?.members ?? []).flatMap((m) => (m.franchise ? [m.franchise] : [])), [data]);
  const poolById = useMemo(() => new Map((data?.pool.players ?? []).map((p) => [p.id, p])), [data]);
  const held = useMemo(() => new Set((squads?.franchises ?? []).flatMap((f) => f.players.map((p) => p.playerId))), [squads]);
  const current = selected ?? franchises[0]?.id ?? null;
  const currentFranchise = franchises.find((f) => f.id === current) ?? null;
  const players = squads?.franchises.find((f) => f.franchiseId === current)?.players ?? [];
  const editable = !!squads?.editable;
  const custom = squads?.costMode === "custom";
  const retention = room?.config.retention;
  const unit = room?.config.displayUnit;
  const maxRetentions = retention?.maxRetentions ?? 0;
  const divisor = unit?.divisor && unit.divisor > 0 ? unit.divisor : 1;

  async function save(next: { playerId: string; customCost?: number | null }[]) {
    if (!current || busy) return;
    setBusy(true);
    setProblem(null);
    try {
      const updated = await savePreviousSquad(roomId, current, next);
      setData((d) => (d ? { ...d, squads: updated } : d));
    } catch (e) {
      setProblem(explainRoomError(e).message);
      await load();
    } finally {
      setBusy(false);
    }
  }

  const asInput = (list: typeof players) => list.map((p) => ({ playerId: p.playerId, customCost: p.customCost ?? null }));

  /** The rules card writes the room config; a stale version reloads and says so. */
  async function saveRules(patch: { costMode?: "slab" | "custom"; maxRetentions?: number }) {
    if (!room || !retention || busy) return;
    setBusy(true);
    setProblem(null);
    try {
      await saveConfig(room.id, room.configVersion, { ...room.config, retention: { ...retention, ...patch } });
      await load();
    } catch (e) {
      setProblem(explainRoomError(e).message);
      await load();
    } finally {
      setBusy(false);
    }
  }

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

  const candidates = (data?.pool.players ?? []).filter((p) => !held.has(p.id)).filter((p) => {
    const q = query.trim().toLowerCase();
    return q === "" || p.name.toLowerCase().includes(q) || p.country.toLowerCase().includes(q);
  });

  return (
    <RoomFrame
      roomId={roomId}
      hue={frame.hue}
      roomName={room?.config.name ?? ""}
      state={room?.state}
      sub={frame.sub}
      subOverride="Previous squads"
      mine={frame.mine}
      loaded={!!room}
      commish={frame.commish}
      pre={frame.pre}
      active="previous"
      banners={
        <>
          {loadFailed && (
            <div className={r.banner} role="alert" style={{ background: "var(--bad-tint)" }}>
              <Icon name="error" style={{ color: "var(--bad)" }} />
              <span className={r.bannerText}>
                <b>Couldn&apos;t load the previous squads.</b> <span className={r.bannerSub}>{loadFailed}</span>
              </span>
              <Button size="S" variant="outline" onClick={() => void load()}>
                Retry
              </Button>
            </div>
          )}
          {problem && (
            <div className={r.banner} role="alert" style={{ background: "var(--bad-tint)" }}>
              <Icon name="block" style={{ color: "var(--bad)" }} />
              <span className={r.bannerText}>
                <b>Not saved.</b> <span className={r.bannerSub}>{problem}</span>
              </span>
            </div>
          )}
          {squads && !squads.editable && (
            <div className={r.banner} role="status" style={{ background: "var(--info-tint)" }}>
              <Icon name="lock" style={{ color: "var(--info)" }} />
              <span className={r.bannerText}>
                <b>Locked.</b> <span className={r.bannerSub}>The auction is scheduled, so previous squads and retention costs can no longer change.</span>
              </span>
            </div>
          )}
        </>
      }
      overlays={
        adding && labels && (
          <Sheet label="Add a player from the pool" onClose={() => setAdding(false)}>
            <div className={sheetStyles.text}>
              <h2 className={sheetStyles.title}>Add a player from the pool</h2>
              <p className={sheetStyles.body}>Players already in another franchise&apos;s previous squad are not listed.</p>
            </div>
            <input className={s.search} type="search" placeholder="Search by name" aria-label="Search players" value={query} onChange={(e) => setQuery(e.target.value)} />
            <div className={s.picker}>
              {candidates.slice(0, 60).map((p: PoolPlayer) => (
                <button
                  key={p.id}
                  type="button"
                  className={s.pickRow}
                  onClick={() => {
                    setAdding(false);
                    setQuery("");
                    void save([...asInput(players), { playerId: p.id, customCost: null }]);
                  }}
                >
                  <PlayerRole labels={labels} role={p.role} />
                  <span className={s.who}>
                    <span className={s.whoName}>{p.name}</span>
                    <span className={s.whoTag}>{tagText(labels, p.tags) || p.country}</span>
                  </span>
                </button>
              ))}
              {candidates.length === 0 && <span className={s.whoTag}>Nobody is left to add.</span>}
            </div>
          </Sheet>
        )
      }
    >
      {!frame.commish && room ? (
        <div className={s.page}>
          <h2 className={s.title}>Previous squads</h2>
          <p className={s.intro}>Only the Commissioner sets previous squads. Your own picks are on the retention page once the auction is scheduled for Continue.</p>
        </div>
      ) : (
        <div className={s.page}>
          <div>
            <h2 className={s.title}>Previous squads</h2>
            <p className={s.intro}>
              Mirror last season: give each franchise the players it had. A franchise with nobody is new this season, so it skips retention and gets no RTM cards. You can change this until you schedule the auction.
            </p>
          </div>
          <div className={s.chips}>
            {franchises.map((f) => {
              const n = squads?.franchises.find((x) => x.franchiseId === f.id)?.players.length ?? 0;
              return (
                <button
                  key={f.id}
                  type="button"
                  className={`${s.chip} ${f.id === current ? s.chipOn : ""}`}
                  onClick={() => setSelected(f.id)}
                  aria-pressed={f.id === current}
                  aria-label={`${f.name}, ${n === 0 ? "new this season" : `${n} ${n === 1 ? "player" : "players"}`}`}
                >
                  <Monogram text={f.monogram} colour={f.colour} size={26} />
                  <span className={`${s.count} ${n === 0 ? s.countNew : ""}`}>{n === 0 ? "NEW" : n}</span>
                </button>
              );
            })}
          </div>
          <div className={s.cols}>
            <div className={s.squad}>
              {currentFranchise && labels && (
                <div className={s.squadHead}>
                  <Monogram text={currentFranchise.monogram} colour={currentFranchise.colour} size={40} />
                  <span className={s.squadName}>
                    <span className={s.squadTitle}>{currentFranchise.name}</span>
                    <span className={s.squadSub}>
                      {players.length > 0 ? `${players.length} ${players.length === 1 ? "player" : "players"} from last season` : "New this season: no retention, no RTM cards"}
                    </span>
                  </span>
                </div>
              )}
              {labels &&
                players.map((p) => (
                  <div key={p.playerId} className={s.row}>
                    <PlayerRole labels={labels} role={p.role} />
                    <span className={s.who}>
                      <span className={s.whoName}>{p.name}</span>
                      <span className={s.whoTag}>{tagText(labels, p.tags) || p.country}</span>
                    </span>
                    {custom && unit && (
                      <CostInput
                        key={`${p.playerId}:${p.customCost ?? "none"}`}
                        name={p.name}
                        value={p.customCost == null ? null : p.customCost / divisor}
                        disabled={!editable || busy}
                        unit={unit.short ?? unit.label ?? ""}
                        onCommit={(v) => void save(asInput(players).map((x) => (x.playerId === p.playerId ? { ...x, customCost: Math.round(v * divisor) } : x)))}
                      />
                    )}
                    <button
                      type="button"
                      className={s.remove}
                      aria-label={`Remove ${p.name}`}
                      disabled={!editable || busy}
                      onClick={() => void save(asInput(players).filter((x) => x.playerId !== p.playerId))}
                    >
                      <Icon name="close" size={20} />
                    </button>
                  </div>
                ))}
              <button type="button" className={s.add} disabled={!editable || busy || !currentFranchise} onClick={() => setAdding(true)}>
                <Icon name="person_add" size={20} />
                Add a player from the pool
              </button>
            </div>
            <div className={s.rules}>
              <span className={s.label}>RETENTION RULES</span>
              <div role="radiogroup" aria-label="Cost mode" className={s.modes}>
                {(["slab", "custom"] as const).map((m) => (
                  <button
                    key={m}
                    type="button"
                    role="radio"
                    aria-checked={(custom ? "custom" : "slab") === m}
                    className={`${s.mode} ${(custom ? "custom" : "slab") === m ? s.modeOn : ""}`}
                    disabled={!editable || busy}
                    onClick={() => void saveRules({ costMode: m })}
                  >
                    {m === "slab" ? "Slab" : "Custom"}
                  </button>
                ))}
              </div>
              {retention && (
                <div className={s.line}>
                  <span className={s.lineText}>
                    <span className={s.lineTitle}>Retentions per franchise</span>
                    <span className={s.lineSub}>Unused picks become RTM cards</span>
                  </span>
                  <span className={s.stepper}>
                    <button type="button" className={s.step} aria-label="Fewer" disabled={!editable || busy || maxRetentions <= 0} onClick={() => void saveRules({ maxRetentions: maxRetentions - 1 })}>
                      <Icon name="remove" size={18} />
                    </button>
                    <span className={s.stepNum} data-testid="max-retentions">
                      {maxRetentions}
                    </span>
                    <button type="button" className={s.step} aria-label="More" disabled={!editable || busy} onClick={() => void saveRules({ maxRetentions: maxRetentions + 1 })}>
                      <Icon name="add" size={18} />
                    </button>
                  </span>
                </div>
              )}
              {retention && labels && Object.keys(retention.tagLimits ?? {}).length > 0 && (
                <div className={s.slabs}>
                  <span className={s.lineTitle}>Limits by tag</span>
                  <div className={s.tagChips}>
                    {Object.entries(retention.tagLimits ?? {}).map(([tag, max]) => (
                      <span key={tag} className={s.tagChip}>
                        {tagLabel(labels, tag)} <span className={s.mono}>max {max}</span>
                      </span>
                    ))}
                  </div>
                </div>
              )}
              {!custom && retention && labels && unit && (retention.slabs ?? []).length > 0 && (
                <div className={s.slabs}>
                  <span className={s.slabTitle}>
                    Slab costs <span className={s.lineSub}>from the pack</span>
                  </span>
                  {(retention.slabs ?? []).map((slab) => (
                    <span key={slab.tag}>
                      {tagLabel(labels, slab.tag ?? "")} picks {(slab.prices ?? []).map((_, i) => i + 1).join(" · ")}:{" "}
                      <span className={s.mono}>{(slab.prices ?? []).map((p) => formatUnit(p, { displayUnit: unit }).replace(` ${unit.short ?? unit.label ?? ""}`, "")).join(" · ")} {unit.short ?? unit.label}</span>
                    </span>
                  ))}
                </div>
              )}
              <span className={s.lineSub} data-testid="prev-roles">
                {poolById.size} players in the pool
              </span>
            </div>
          </div>
        </div>
      )}
    </RoomFrame>
  );
}

function PlayerRole({ labels, role }: { labels: PackLabels; role: string }) {
  const slot = roleSlot(labels, role);
  return (
    <span className={s.role} style={{ background: `var(--role${slot}-bg)`, color: `var(--role${slot}-ink)` }}>
      {roleShort(labels.roles, role)}
    </span>
  );
}

/** A cost in the display unit; saved when it loses focus or Enter is pressed. An empty box is missing. */
function CostInput({ name, value, unit, disabled, onCommit }: { name: string; value: number | null; unit: string; disabled: boolean; onCommit: (v: number) => void }) {
  const [text, setText] = useState(value === null ? "" : String(value));
  const commit = () => {
    const n = Number(text);
    if (text.trim() !== "" && Number.isFinite(n) && n >= 0 && n !== value) onCommit(n);
  };
  return (
    <label className={s.costWrap}>
      <input
        aria-label={`Retention cost for ${name}`}
        className={`${s.cost} ${text.trim() === "" ? s.costMissing : ""}`}
        inputMode="decimal"
        value={text}
        placeholder="—"
        disabled={disabled}
        onChange={(e) => setText(e.target.value)}
        onBlur={commit}
        onKeyDown={(e) => e.key === "Enter" && commit()}
      />
      <span className={s.unit}>{unit}</span>
    </label>
  );
}
