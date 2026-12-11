"use client";

import Link from "next/link";
import { useState, type ReactNode } from "react";
import { useIntentRetry } from "../../../../api/intent";
import { sendControl, type AuctionState, type ControlAction, type IntentResult } from "../../../../api/client";
import { controlRefusal, type Notice } from "../../../../auction/copy";
import { formatLotTime } from "../../../../auction/clock";
import { LOT_SECONDS_DEFAULT, LOT_SECONDS_MAX, LOT_SECONDS_MIN } from "../../../../rooms/lot-timer";
import { explainRoomError } from "../../../../rooms/errors";
import { roleLabel, roleSlot, type PackLabels } from "../../../../rooms/pool";
import { ScheduleSheet } from "../../../../rooms/schedule-sheet";
import { Button } from "../../../../ui/Button";
import { Icon } from "../../../../ui/Icon";
import { Monogram } from "../../../../ui/kit";
import { Sheet } from "../../../../ui/Sheet";
import s from "./controls.module.css";

/** What the Commissioner's controls need from the auction screen. */
export type ControlsContext = {
  roomId: string;
  state: AuctionState;
  /** Formats a price in the room's currency. */
  money: (n: number) => string;
  /** The pack's role labels, for the role chip on a lot (Explorations 3p). */
  labels: PackLabels;
  /** Name of a franchise by id, for the refusal text. */
  nameOf: (id: string | null | undefined) => string | null;
  /** A franchise's monogram and colour, for the buyer on the re-open sheet (Explorations 3r). */
  buyerOf?: (id: string | null | undefined) => { monogram: string; colour: string } | null;
  /** Lot clock left, in ms, for the sheet's header; null when no lot is open. */
  timeLeftMs: number | null;
  serverNow: () => number | null;
  /** A refusal or failure to show as a notice; null clears it. */
  onNotice: (n: Notice | null) => void;
  /** Read the state again after a control (the broadcast also refreshes it). */
  onResync: () => void;
};

type Mode = "list" | "skip" | "reopen" | "adjourn" | "timer" | null;

/**
 * The Controls chip and its sheets (Explorations 3n skip-locked list, 3p skip, 3r re-open, 3u
 * adjourn, 3ah lot timer). Shown to the Commissioner only, with or without a franchise. Each button only asks: the
 * server decides, and what shows afterwards is the server's reply.
 */
export function Controls({ ctx, children }: { ctx: ControlsContext; children?: ReactNode }) {
  const [mode, setMode] = useState<Mode>(null);
  const [busy, setBusy] = useState(false);
  const [reason, setReason] = useState("");
  const { state } = ctx;
  // The lot timer: the value in force (the next lot to open uses it) and the stepper's pick.
  const inForce = state.config?.lotSeconds ?? LOT_SECONDS_DEFAULT;
  const onBlock = state.config?.openLotSeconds ?? inForce;
  const [picked, setPicked] = useState(inForce);
  const live = state.phase === "live";
  const paused = state.phase === "paused";
  const lot = state.lot ?? null;
  const open = live && state.lotOpen;
  const hasBid = state.currentBid > 0;
  const last = state.lastResult ?? null;
  // A re-opened lot goes to the head of the queue: after the lot on the block, or in a gap ahead of
  // the lot that was due next.
  const placement = open && lot ? `, after Lot ${lot.no}` : state.nextLot ? `, before Lot ${state.nextLot.no}` : "";
  const closeAll = () => {
    setMode(null);
    setReason("");
  };

  // One intent id per tap, kept if the answer is lost so a retry is not read as a new action.
  const intents = useIntentRetry();

  async function ask(action: ControlAction, extra: { lot?: number; reason?: string; seconds?: number } = {}) {
    if (busy) return;
    setBusy(true);
    ctx.onNotice(null);
    try {
      const answer = await intents.submit(`${action}:${JSON.stringify(extra)}`, (id) => sendControl(ctx.roomId, action, extra, id));
      if (answer.outcome === "rejected") {
        ctx.onNotice(controlRefusal(action, answer.reason, extra.lot ?? lot?.no ?? null, ctx.nameOf(state.leaderFranchiseId)));
      }
      closeAll();
      ctx.onResync();
    } catch (e) {
      ctx.onNotice({ title: "Couldn't do that", body: `${explainRoomError(e).message} Nothing changed.` });
      closeAll();
    } finally {
      setBusy(false);
    }
  }

  const rows: { key: string; icon: string; label: string; sub: string; on: boolean; onClick?: () => void }[] = [
    {
      key: "pause",
      icon: paused ? "play_arrow" : "pause",
      label: paused ? "Resume" : "Pause",
      sub: paused ? "The timer restarts where it froze." : "Freezes the timer for everyone.",
      on: live || paused,
      onClick: () => void ask(paused ? "resume" : "pause"),
    },
    {
      key: "timer",
      icon: "timer",
      label: "Lot timer",
      sub: `${inForce}s now. A change starts with the next lot.`,
      // The server takes it in every phase with a live auction; the lobby edits Room settings instead.
      on: ["live", "paused", "adjourned", "resume_lobby", "main_done", "nominating"].includes(state.phase),
      onClick: () => {
        setPicked(inForce);
        setMode("timer");
      },
    },
    {
      key: "skip",
      icon: "skip_next",
      label: "Skip lot",
      sub: !open ? "Only a lot on the block can be skipped." : hasBid ? "This lot has bids, and bids stand. Let it close." : "No bids yet. The player goes to the unsold pool.",
      on: open && !hasBid,
      onClick: () => setMode("skip"),
    },
    {
      key: "reopen",
      icon: "undo",
      label: last ? `Re-open Lot ${last.lot}` : "Re-open a lot",
      sub: last
        ? last.sold
          ? `Sold to ${ctx.nameOf(last.franchiseId) ?? "a franchise"} · ${ctx.money(last.amount ?? 0)}. Needs a reason.`
          : "Closed with no bid. Needs a reason."
        : "Nothing has closed yet.",
      on: live && !!last,
      onClick: () => setMode("reopen"),
    },
    {
      key: "adjourn",
      icon: "bedtime",
      label: "Adjourn",
      sub: "Stops bidding now. You pick when it resumes.",
      on: live || paused,
      onClick: () => setMode("adjourn"),
    },
    {
      key: "accel",
      icon: "replay",
      label: "Accelerated round",
      sub: `Opens when the main pool is done · ${state.unsold.length} unsold so far.`,
      on: false,
    },
  ];

  return (
    <>
      <div className={s.chips}>
        <button type="button" className={s.chip} data-testid="controls-chip" onClick={() => setMode("list")}>
          <Icon name="shield_person" size={18} />
          Controls
        </button>
        {children}
      </div>
      {mode === "list" && (
        <Sheet label="Commissioner controls" title="Commissioner controls" onClose={closeAll}>
          <div className={s.body} data-testid="controls-sheet">
            <div className={s.block}>
              <div className={s.blockText}>
                <span className={s.eyebrow}>{open ? "ON THE BLOCK" : "BETWEEN LOTS"}</span>
                <span className={s.blockName}>{lot ? `Lot ${lot.no} · ${lot.name}` : "No lot open"}</span>
              </div>
              {open && (
                <span className={s.blockNum}>
                  {ctx.money(hasBid ? state.currentBid : (lot?.basePrice ?? 0))}
                  {ctx.timeLeftMs !== null ? ` · ${formatLotTime(ctx.timeLeftMs)}` : ""}
                </span>
              )}
            </div>
            <div className={s.list}>
              {rows.map((r) => (
                <button key={r.key} type="button" className={s.row} data-testid={`control-${r.key}`} disabled={!r.on || busy} onClick={r.onClick}>
                  <span className={s.tile}>
                    <Icon name={r.icon} size={22} />
                  </span>
                  <span className={s.rowText}>
                    <span className={s.rowLabel}>{r.label}</span>
                    <span className={s.rowSub}>{r.sub}</span>
                  </span>
                  <Icon name={r.on ? "chevron_right" : "lock"} size={20} className={s.end} />
                </button>
              ))}
            </div>
            <Link href={`/rooms/${ctx.roomId}/audit`} className={s.link}>
              <Icon name="receipt_long" size={22} />
              <span style={{ flex: 1 }}>Audit log</span>
              <Icon name="open_in_new" size={20} />
            </Link>
            <span className={s.note}>Every control lands in the audit log, and every manager can read it.</span>
          </div>
        </Sheet>
      )}
      {mode === "timer" && (
        <Sheet label="Lot timer" title="Lot timer" onClose={closeAll}>
          <div className={s.body} data-testid="timer-sheet">
            <p className={s.lede}>How long a lot waits for its first bid, and how long each new bid keeps it open.</p>
            <div className={s.field}>
              <span className={s.fieldLabel}>Lot timer</span>
              <div className={s.timerStepper} role="group" aria-label="Lot timer">
                <button type="button" className={s.timerBtn} aria-label="Decrease Lot timer" disabled={picked <= LOT_SECONDS_MIN} onClick={() => setPicked((v) => Math.max(LOT_SECONDS_MIN, v - 1))}>
                  <Icon name="remove" size={22} />
                </button>
                <span className={s.timerNum} data-testid="timer-picked" aria-live="polite">
                  {picked}s
                </span>
                <button type="button" className={s.timerBtn} aria-label="Increase Lot timer" disabled={picked >= LOT_SECONDS_MAX} onClick={() => setPicked((v) => Math.min(LOT_SECONDS_MAX, v + 1))}>
                  <Icon name="add" size={22} />
                </button>
              </div>
              <span className={s.fieldNote}>
                {LOT_SECONDS_MIN} to {LOT_SECONDS_MAX} seconds, in steps of 1. Now <span className={s.mono}>{inForce}s</span>.
              </span>
            </div>
            <div className={s.block}>
              <div className={s.blockText}>
                <span className={s.eyebrow}>STARTS WITH</span>
                <span className={s.blockName} data-testid="timer-starts-with">
                  {state.config?.nextLotNo ? `Lot ${state.config.nextLotNo}` : "The next lot"}
                </span>
              </div>
              {open && lot && (
                <span className={s.keeps} data-testid="timer-keeps">
                  Lot {lot.no} keeps its
                  <br />
                  <span className={s.mono}>{onBlock}s</span> clock
                </span>
              )}
            </div>
            <div className={s.actions}>
              <Button variant="outline" size="L" onClick={() => setMode("list")}>
                Cancel
              </Button>
              <Button variant="primary" size="L" busy={busy} disabled={picked === inForce} onClick={() => void ask("lot_timer", { seconds: picked })}>
                Set to {picked}s
              </Button>
            </div>
            <span className={s.note}>Every manager gets a notice, and the change lands in the audit log.</span>
          </div>
        </Sheet>
      )}
      {mode === "skip" && lot && (
        <Sheet label={`Skip Lot ${lot.no}?`} title={`Skip Lot ${lot.no}?`} onClose={closeAll}>
          <div className={s.body} data-testid="skip-sheet">
            <p className={s.lede}>{lot.name} leaves the block with no hammer and goes to the unsold pool. Managers can pick them for the accelerated round.</p>
            <div className={s.lotRow}>
              <span className={s.role} style={{ background: `var(--role${roleSlot(ctx.labels, lot.role)}-bg)`, color: `var(--role${roleSlot(ctx.labels, lot.role)}-ink)` }} data-testid="skip-role">
                {roleLabel(ctx.labels, lot.role)}
              </span>
              <span className={s.lotRowName}>{lot.name}</span>
              <span className={s.note}>No bids</span>
            </div>
            <div className={s.actions}>
              <Button variant="outline" size="L" onClick={() => setMode("list")}>
                Keep it
              </Button>
              <Button variant="primary" size="L" busy={busy} onClick={() => void ask("skip", { lot: lot.no })}>
                Skip Lot {lot.no}
              </Button>
            </div>
          </div>
        </Sheet>
      )}
      {mode === "reopen" && last && (
        <Sheet label={`Re-open Lot ${last.lot}?`} title={`Re-open Lot ${last.lot}?`} onClose={closeAll}>
          <div className={s.body} data-testid="reopen-sheet">
            <p className={s.lede}>Closed by mistake? Re-opening undoes the sale and puts the lot back up. Use it for real mistakes only.</p>
            <div className={s.lotRow}>
              {last.sold && ctx.buyerOf?.(last.franchiseId) && <Monogram text={ctx.buyerOf(last.franchiseId)?.monogram} colour={ctx.buyerOf(last.franchiseId)?.colour} size={36} />}
              <span className={s.lotRowText}>
                <span className={s.lotRowName}>
                  Lot {last.lot} · {last.card?.name ?? "Player"}
                </span>
                {last.sold && <span className={s.note}>Sold to {ctx.nameOf(last.franchiseId) ?? "a franchise"}</span>}
              </span>
              <span className={s.blockNum}>{last.sold ? ctx.money(last.amount ?? 0) : "No bids"}</span>
            </div>
            <div className={s.facts}>
              {last.sold && (
                <>
                  <div className={s.fact}>
                    <Icon name="person_remove" size={20} />
                    <span>
                      {last.card?.name ?? "The player"} leaves {ctx.nameOf(last.franchiseId) ?? "the franchise"}.
                    </span>
                  </div>
                  <div className={s.fact}>
                    <Icon name="account_balance_wallet" size={20} />
                    <span>{ctx.money(last.amount ?? 0)} goes back to their purse.</span>
                  </div>
                </>
              )}
              <div className={s.fact}>
                <Icon name="replay" size={20} />
                <span>
                  It comes back next{placement}, from base {last.card ? ctx.money(last.card.basePrice) : "price"}.
                </span>
              </div>
            </div>
            <label className={s.field}>
              <span className={s.fieldLabel}>
                Reason <span className={s.fieldHint}>(every manager sees it)</span>
              </span>
              <textarea
                className={s.input}
                data-testid="reopen-reason"
                rows={2}
                maxLength={140}
                value={reason}
                onChange={(e) => setReason(e.target.value)}
                aria-label="Reason"
              />
              <span className={s.count}>{reason.length}/140</span>
            </label>
            <div className={s.actions}>
              <Button variant="outline" size="L" onClick={() => setMode("list")}>
                Cancel
              </Button>
              <Button variant="primary" size="L" busy={busy} disabled={reason.trim().length === 0} onClick={() => void ask("reopen", { lot: last.lot, reason: reason.trim() })}>
                Re-open Lot {last.lot}
              </Button>
            </div>
          </div>
        </Sheet>
      )}
      {mode === "adjourn" && (
        <div className="team">
          <ScheduleSheet
            roomId={ctx.roomId}
            mode="adjourn"
            titleRow
            serverNow={ctx.serverNow}
            poolHref={`/rooms/${ctx.roomId}/pool`}
            send={(iso): Promise<IntentResult> => intents.submit(`adjourn:${iso}`, (id) => sendControl(ctx.roomId, "adjourn", { resumeAt: iso }, id))}
            onClose={() => setMode("list")}
            onDone={() => {
              closeAll();
              ctx.onResync();
            }}
          />
        </div>
      )}
    </>
  );
}
