"use client";

import Link from "next/link";
import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { assignFlag, getSummary, waiveFlag, type AuctionSummary, type Member, type Room, type SummaryFranchise } from "../../../../api/client";
import { useIntentRetry } from "../../../../api/intent";
import { bannerView, fixSub, flagText, refusalText, resolveLead, summaryLine } from "../../../../auction/summary";
import { explainRoomError } from "../../../../rooms/errors";
import { formatMoney } from "../../../../rooms/money";
import { Button } from "../../../../ui/Button";
import { Icon } from "../../../../ui/Icon";
import { Monogram } from "../../../../ui/kit";
import { Sheet, Toast, sheetStyles } from "../../../../ui/Sheet";
import { RoomFrame } from "../room-frame";
import { frameOf } from "../use-pool-data";
import s from "./summary.module.css";

const REASON_MAX = 140;

type Who = { name: string; monogram: string; colour: string };

/**
 * The Auction tab once the auction has ended (Room `summary`, `summaryManager`, `summaryClear`;
 * App Screens 9k, 9m, 9n): "Hammer's down", every franchise's squad, spend and purse left, and the
 * validation flags. The Commissioner's Resolve opens the sheet (`summaryResolve`, 9l) until the
 * season starts; after that the server refuses fixes, so Resolve and the "before the first match"
 * line are left out. The summary is
 * read again whenever the auction's last seq moves, so a fix made in another tab shows here at once.
 * The Report Card link of the mock stays out until the Report Card spec ships (FR-126).
 */
export function EndedSummary({ roomId, room, members, lastSeq }: { roomId: string; room: Room; members: Member[]; lastSeq: number }) {
  const [summary, setSummary] = useState<AuctionSummary | null>(null);
  const [failed, setFailed] = useState<string | null>(null);
  const [resolving, setResolving] = useState<string | null>(null);
  const [toast, setToast] = useState<{ title: string; body?: string } | null>(null);
  const latest = useRef(0);

  // The latest read wins: a read made after a fix is never overwritten by an older one.
  const load = useCallback((): Promise<void> => {
    const mine = ++latest.current;
    return getSummary(roomId)
      .then((next) => {
        if (mine !== latest.current) return;
        setSummary(next);
        setFailed(null);
      })
      .catch((e) => {
        if (mine === latest.current) setFailed(explainRoomError(e).message);
      });
  }, [roomId]);

  useEffect(() => {
    void load();
  }, [load, lastSeq]);

  const whoOf = useMemo(() => {
    const byId = new Map<string, Who>();
    for (const m of members) if (m.franchise) byId.set(m.franchise.id, { name: m.franchise.name, monogram: m.franchise.monogram, colour: m.franchise.colour });
    return (id: string): Who => byId.get(id) ?? { name: "Franchise", monogram: "", colour: "" };
  }, [members]);

  const f = frameOf({ room, members });
  const money = useCallback((n: number) => formatMoney(n, room.config), [room.config]);
  const rows = summary?.franchises ?? [];
  const banner = summary ? bannerView(rows, (id) => whoOf(id).name, room.packLabels) : null;
  const firstOpen = rows.find((r) => r.flag === "open");
  const sheetRow = resolving && summary?.fixable ? rows.find((r) => r.franchiseId === resolving) : undefined;

  return (
    <RoomFrame
      roomId={roomId}
      hue={f.hue}
      roomName={room.config.name}
      state={room.state}
      subOverride="Auction summary"
      sub={f.sub}
      mine={f.mine}
      loaded
      commish={f.commish}
      pre={f.pre}
      active="auction"
      overlays={
        <>
          {sheetRow && (
            <div className="team" style={{ "--h": f.hue } as React.CSSProperties}>
              <ResolveSheet
                roomId={roomId}
                row={sheetRow}
                who={whoOf(sheetRow.franchiseId)}
                room={room}
                money={money}
                onStale={() => void load()}
                onClose={() => setResolving(null)}
                onDone={(title, body) => {
                  setResolving(null);
                  setToast({ title, body });
                  void load();
                }}
              />
            </div>
          )}
          {toast && <Toast title={toast.title} body={toast.body} onDone={() => setToast(null)} />}
        </>
      }
    >
      <div className={s.page} data-testid="summary">
        <div className={s.head}>
          <h2 className={s.title}>Hammer&apos;s down</h2>
          <span className={s.lede} data-testid="summary-line">
            {summary ? summaryLine(summary) : "Auction closed"}
          </span>
        </div>
        {failed && !summary ? (
          <div className={s.fail} role="alert">
            <b>Couldn&apos;t load the summary.</b>
            <span>{failed}</span>
            <Button variant="primary" onClick={() => void load()}>
              Try again
            </Button>
          </div>
        ) : !summary || !banner ? (
          <div className={s.skeleton} aria-busy="true" />
        ) : (
          <>
            <div className={`${s.banner} ${banner.kind === "open" ? s.bannerOpen : s.bannerClear}`} data-testid="summary-banner" data-kind={banner.kind}>
              <Icon name={banner.kind === "open" ? "group_off" : "verified"} size={22} />
              <div className={s.bannerText}>
                <span className={s.bannerTitle}>{banner.title}</span>
                <span className={s.bannerBody}>
                  {banner.body}
                  {banner.kind === "open" && summary.fixable && <> {f.commish ? "Fix them before the first match." : "The Commissioner sorts these out before the first match."}</>}
                </span>
              </div>
              {banner.kind === "open" && f.commish && summary.fixable && firstOpen && (
                <button type="button" className={s.resolve} data-testid="resolve-open" onClick={() => setResolving(firstOpen.franchiseId)}>
                  Resolve
                </button>
              )}
            </div>
            {failed && (
              <div className={s.fail} role="alert">
                <b>Couldn&apos;t refresh the summary.</b>
                <span>Showing what we had. {failed}</span>
                <Button variant="outline" onClick={() => void load()}>
                  Retry
                </Button>
              </div>
            )}
            <div className={s.table}>
              <div className={s.cols}>
                <span className={s.colName}>FRANCHISE</span>
                <span className={s.colSquad}>SQUAD</span>
                <span className={s.colSpent}>SPENT</span>
                <span className={s.colLeft}>LEFT</span>
              </div>
              {rows.map((r) => {
                const who = whoOf(r.franchiseId);
                const mine = r.franchiseId === room.myFranchiseId;
                const tone = r.flag === "open" ? s.rowOpen : r.flag === "waived" ? s.rowWaived : mine ? s.rowMine : "";
                return (
                  <Link key={r.franchiseId} href={`/rooms/${roomId}/squads?franchise=${r.franchiseId}`} className={`${s.row} ${tone}`} data-testid={`summary-row-${r.franchiseId}`} data-flag={r.flag}>
                    <Monogram text={who.monogram} colour={who.colour} size={36} />
                    <div className={s.who}>
                      <span className={s.name}>{who.name}</span>
                      <span className={`${s.flag} ${r.flag === "open" ? s.flagOpen : r.flag === "waived" ? s.flagWaived : ""}`}>{flagText(r, room.packLabels)}</span>
                    </div>
                    <span className={`${s.num} ${s.numSquad} ${r.flag === "open" ? s.numSquadShort : ""}`}>{r.squad}</span>
                    <span className={`${s.num} ${s.numSpent}`}>{money(r.spent)}</span>
                    <span className={`${s.num} ${s.numLeft}`}>{money(r.purse)}</span>
                  </Link>
                );
              })}
            </div>
          </>
        )}
      </div>
    </RoomFrame>
  );
}

/**
 * Fix one franchise's flag (Room `summaryResolve`, 9l): assign an unsold player at base, or waive the
 * minimum with a reason. Players beyond the franchise's purse, squad max or a category cap are shown but
 * cannot be picked. Only the server's answer changes anything; a refusal shows its words and reads the
 * summary again.
 */
function ResolveSheet({
  roomId,
  row,
  who,
  room,
  money,
  onStale,
  onClose,
  onDone,
}: {
  roomId: string;
  row: SummaryFranchise;
  who: Who;
  room: Room;
  money: (n: number) => string;
  onStale: () => void;
  onClose: () => void;
  onDone: (title: string, body?: string) => void;
}) {
  const labels = room.packLabels;
  const options = [...row.fixes].sort((a, b) => Number(!!a.blocked) - Number(!!b.blocked));
  const pickable = options.filter((o) => !o.blocked);
  const [mode, setMode] = useState<"assign" | "waive">(pickable.length > 0 ? "assign" : "waive");
  const [picked, setPicked] = useState<number | null>(pickable[0]?.player.no ?? null);
  const [reason, setReason] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const intents = useIntentRetry();

  // A pick the latest summary no longer offers (someone else took the player) is dropped, not sent.
  const chosen = pickable.find((o) => o.player.no === picked) ?? null;
  const resolved = row.flag !== "open";
  const name = who.name;
  const after = mode === "assign" && chosen ? { purse: row.purse - chosen.player.basePrice, squad: row.squad + 1 } : { purse: row.purse, squad: row.squad };
  const trimmed = reason.trim();
  const ready = !resolved && (mode === "assign" ? chosen !== null : trimmed.length > 0);

  async function submit() {
    if (!ready || busy) return;
    setBusy(true);
    setError(null);
    try {
      const answer =
        mode === "assign" && chosen
          ? await intents.submit(`assign:${row.franchiseId}:${chosen.player.no}`, (id) => assignFlag(roomId, row.franchiseId, chosen.player.no, id))
          : await intents.submit(`waive:${row.franchiseId}:${trimmed}`, (id) => waiveFlag(roomId, row.franchiseId, trimmed, id));
      if (answer.outcome === "rejected") {
        setError(refusalText(answer.reason));
        onStale();
        return;
      }
      if (mode === "assign" && chosen) onDone(`${chosen.player.name} assigned`, `${name} · ${money(chosen.player.basePrice)} at base`);
      else onDone("Minimum waived", `${name} · reason saved to the audit log`);
    } catch (e) {
      const explained = explainRoomError(e);
      setError(`${explained.message} Nothing changed.`);
      if (explained.refetch) onStale();
    } finally {
      setBusy(false);
    }
  }

  return (
    <Sheet label={`Fix ${name}'s squad`} onClose={onClose}>
      <div className={s.fix} data-testid="resolve-sheet">
        <span className={sheetStyles.tile} style={{ background: "var(--bad-tint)", color: "var(--bad)" }}>
          <Icon name="group_off" size={28} />
        </span>
        <div className={sheetStyles.text}>
          <h2 className={sheetStyles.title}>Fix {name}&apos;s squad</h2>
          <p className={sheetStyles.body}>{resolveLead(row, labels)} Pick one fix. Either way it lands in the audit log.</p>
        </div>
        {resolved && (
          <p className={s.stale} role="status" data-testid="resolve-stale">
            This flag has already been resolved. Close this to see where it stands.
          </p>
        )}
        <div className={s.fix} role="radiogroup" aria-label="Fix">
          <div className={`${s.group} ${mode === "assign" ? s.groupOn : ""}`}>
            <button type="button" role="radio" aria-checked={mode === "assign"} className={s.choice} data-testid="assign-option" onClick={() => setMode("assign")}>
              <span className={`${s.radio} ${mode === "assign" ? s.radioOn : ""}`} />
              <span className={s.choiceTitle}>Assign from the unsold pool at base</span>
            </button>
            {options.length === 0 && <p className={s.none}>No unsold player fills this gap.</p>}
            <div className={s.picks}>
            {options.map((o) => {
              const on = mode === "assign" && chosen?.player.no === o.player.no;
              return (
                <button
                  key={o.player.no}
                  type="button"
                  role="radio"
                  aria-checked={on}
                  disabled={!!o.blocked}
                  className={s.pick}
                  data-testid={`fix-option-${o.player.no}`}
                  data-blocked={o.blocked ?? undefined}
                  onClick={() => {
                    setMode("assign");
                    setPicked(o.player.no);
                  }}
                >
                  <span className={`${s.box} ${on ? s.boxOn : ""}`}>{on && <Icon name="check" size={16} />}</span>
                  <span className={s.choiceText}>
                    <span className={s.choiceTitle} data-testid="fix-name">
                      {o.player.name}
                    </span>
                    <span className={`${s.pickSub} ${o.blocked ? s.pickBlocked : ""}`}>{fixSub(o, labels, money, row.purse)}</span>
                  </span>
                  <span className={s.afterNum} style={{ fontSize: 14 }}>
                    {money(o.player.basePrice)}
                  </span>
                </button>
              );
            })}
            </div>
          </div>
          <div className={`${s.group} ${mode === "waive" ? s.groupOn : ""}`}>
            <button type="button" role="radio" aria-checked={mode === "waive"} className={s.choice} data-testid="waive-option" onClick={() => setMode("waive")}>
              <span className={`${s.radio} ${mode === "waive" ? s.radioOn : ""}`} />
              <span className={s.choiceText}>
                <span className={s.choiceTitle}>Waive the minimum this season</span>
                <span className={s.choiceSub}>They play as they are. Needs a reason.</span>
              </span>
            </button>
            {mode === "waive" && (
              <label className={s.reasonField}>
                <span className={s.fieldLabel}>
                  Reason <span className={s.fieldHint}>(every manager sees it)</span>
                </span>
                <textarea className={s.input} data-testid="waive-reason" rows={2} maxLength={REASON_MAX} value={reason} onChange={(e) => setReason(e.target.value)} aria-label="Reason" />
                <span className={s.count}>
                  {reason.length}/{REASON_MAX}
                </span>
              </label>
            )}
          </div>
        </div>
        <div className={s.after}>
          <div style={{ display: "flex", flexDirection: "column", gap: 2 }}>
            <span className={s.afterLabel}>{mode === "assign" ? "PURSE AFTER" : "PURSE"}</span>
            <span className={s.afterWho}>
              {name} · {after.squad} {after.squad === 1 ? "player" : "players"}
            </span>
          </div>
          <span className={s.afterNum} data-testid="purse-after">
            {money(after.purse)}
          </span>
        </div>
        {error && (
          <p className={s.error} role="alert" data-testid="resolve-error">
            {error}
          </p>
        )}
        <div className={sheetStyles.actions}>
          <Button variant="outline" size="L" onClick={onClose}>
            Cancel
          </Button>
          <Button variant="primary" size="L" busy={busy} disabled={!ready} data-testid="resolve-confirm" onClick={() => void submit()}>
            {mode === "assign" ? (chosen ? `Assign ${chosen.player.name}` : "Assign a player") : "Waive minimum"}
          </Button>
        </div>
      </div>
    </Sheet>
  );
}
