"use client";

import type { AuctionState, RtmAction } from "../../../../api/client";
import { formatLotTime } from "../../../../auction/clock";
import { Icon } from "../../../../ui/Icon";
import { Monogram } from "../../../../ui/kit";
import s from "./rtm-panel.module.css";

type Party = { name: string; monogram: string; colour: string } | null;

/** The next amount up or down from `amount` on the increment ladder, never below `floor`. */
export function stepOnLadder(ladder: { from?: number; step?: number }[], amount: number, dir: 1 | -1, floor: number): number {
  const rungs = [...ladder].sort((a, b) => (a.from ?? 0) - (b.from ?? 0));
  const at = (n: number) => rungs.filter((r) => (r.from ?? 0) <= n).pop()?.step ?? rungs[0]?.step ?? 1;
  const next = dir === 1 ? amount + at(amount) : amount - at(amount - 1);
  return Math.max(floor, next);
}

/**
 * The right-to-match card (AuctionRtm.dc.html): the previous franchise's offer and match prompts, the
 * winner's final raise, a waiting line for everyone else and the settled line. Amounts are in the
 * pack's display unit with no currency symbol; the clock is the step's deadline. The server decides
 * every step: a tap only sends the intent, and a repeat or a late tap is refused there.
 */
export function RtmPanel({
  state,
  me,
  money,
  timeLeftMs,
  who,
  raise,
  onRaise,
  busy,
  onAct,
}: {
  state: AuctionState;
  me: string | null;
  money: (n: number) => string;
  timeLeftMs: number | null;
  who: (id: string | null | undefined) => Party;
  /** The raise the winner has set with the stepper. */
  raise: number;
  onRaise: (amount: number) => void;
  busy: boolean;
  onAct: (action: RtmAction, amount?: number) => void;
}) {
  const rtm = state.rtm;
  const lot = state.lot;
  if (!rtm || !lot) return null;
  const prev = who(rtm.rtmFranchiseId);
  const winner = who(rtm.winnerFranchiseId);
  const iAmPrev = me !== null && me === rtm.rtmFranchiseId;
  const iAmWinner = me !== null && me === rtm.winnerFranchiseId;
  const cards = me ? (state.cards?.find((c) => c.franchiseId === me)?.cards ?? 0) : 0;
  const ladder = state.config?.ladder ?? [];
  const time = timeLeftMs === null ? "–:––" : formatLotTime(timeLeftMs);
  const standing = money(rtm.standing);

  // The words of Auction A Spotlight's RTM view: the previous franchise sees who won and at what, everyone
  // else sees that the card was played.
  const head = iAmPrev
    ? rtm.step === "match" && rtm.standing > rtm.offered
      ? `${winner?.name ?? "The winner"} raised to ${standing}`
      : `${winner?.name ?? "The winner"} won at ${standing}`
    : rtm.step === "offer"
      ? `${prev?.name ?? "A franchise"} may match`
      : `${prev?.name ?? "A franchise"} played their RTM card`;
  const sub = `on ${lot.name}, ${iAmPrev ? "your" : "their"} player last season`;
  const tile = iAmPrev ? winner : prev;

  return (
    <div className={s.overlay}>
    <div className={s.inPlay} role="status">
      <Icon name="sync_alt" size={22} />
      <div className={s.inPlayText}>
        <span className={s.inPlayTitle}>RTM in play</span>
        <span className={s.inPlayBody}>Lot held while the Right to Match plays out.</span>
      </div>
    </div>
    <section className={s.card} role="dialog" aria-label="Right to match" data-testid="rtm-panel" data-step={rtm.step}>
      <div className={s.head}>
        <span className={s.pill}>RIGHT TO MATCH</span>
        <span className={s.time} data-testid="rtm-time">
          {time}
        </span>
      </div>
      <div className={s.who}>
        {tile ? <Monogram text={tile.monogram} colour={tile.colour} size={48} /> : <Monogram size={48} />}
        <div className={s.whoText}>
          <span className={s.whoHead}>{head}</span>
          <span className={s.whoSub}>{sub}</span>
        </div>
      </div>

      {rtm.step === "offer" && iAmPrev && (
        <div className={s.body}>
          <div className={s.text}>
            Play an RTM card to take the player back at <b className={s.num}>{standing}</b>. {winner?.name ?? "They"} get <b className={s.strong}>one final raise</b> first, then you decide whether to match it.
          </div>
          <div className={s.cardsRow}>
            <span className={s.cardsLabel}>RTM cards</span>
            <span className={s.cardsNum}>{cards}</span>
          </div>
          <div className={s.actions}>
            <button type="button" className={s.primary} disabled={busy} onClick={() => onAct("invoke")}>
              Play RTM card
            </button>
            <button type="button" className={s.secondary} disabled={busy} onClick={() => onAct("pass")}>
              Pass
            </button>
          </div>
          <div className={s.note}>One decision. No reply by the timer counts as a pass. Passing keeps your card.</div>
        </div>
      )}

      {rtm.step === "raise" && iAmWinner && (
        <div className={s.body}>
          <div className={s.text}>
            {prev?.name ?? "They"} will match your <b className={s.num}>{standing}</b>. You get <b className={s.strong}>one final raise</b>. If they match that too, they keep the player and pay it.
          </div>
          <div style={{ display: "flex", flexDirection: "column", gap: 6 }}>
            <span className={s.label}>YOUR FINAL RAISE</span>
            <div className={s.stepper}>
              <button type="button" className={s.stepBtn} aria-label="Lower the raise" disabled={raise <= rtm.nextRaise} onClick={() => onRaise(stepOnLadder(ladder, raise, -1, rtm.nextRaise))}>
                <Icon name="remove" size={22} />
              </button>
              <span className={s.stepNum} data-testid="rtm-raise">
                {money(raise)}
              </span>
              <button type="button" className={s.stepBtn} aria-label="Raise more" onClick={() => onRaise(stepOnLadder(ladder, raise, 1, rtm.nextRaise))}>
                <Icon name="add" size={22} />
              </button>
            </div>
          </div>
          <div className={s.actions}>
            <button type="button" className={s.primary} disabled={busy} onClick={() => onAct("raise", raise)}>
              Raise to {money(raise)}
            </button>
            <button type="button" className={s.secondary} disabled={busy} onClick={() => onAct("hold")}>
              Hold at {standing}
            </button>
          </div>
          <div className={s.note}>One decision. No take-backs. Your guard still applies.</div>
        </div>
      )}

      {rtm.step === "match" && iAmPrev && (
        <div className={s.body}>
          <div className={s.text}>
            {rtm.standing > rtm.offered ? (
              <>
                Their final raise took it from <span className={s.num}>{money(rtm.offered)}</span> to <b className={s.num}>{standing}</b>.{" "}
              </>
            ) : (
              <>
                They held at <b className={s.num}>{standing}</b>.{" "}
              </>
            )}
            Match it and the player is yours; that uses one card. Decline and they go to {winner?.name ?? "the winner"}, and you keep the card.
          </div>
          <div className={`${s.cardsRow} ${s.cardsRowPlain}`}>
            <span className={s.cardsLabel}>RTM cards after a match</span>
            <span className={s.cardsNum}>{Math.max(0, cards - 1)}</span>
          </div>
          <div className={s.actions}>
            <button type="button" className={s.primary} disabled={busy} onClick={() => onAct("match")}>
              Match {standing}
            </button>
            <button type="button" className={s.secondary} disabled={busy} onClick={() => onAct("decline")}>
              Decline
            </button>
          </div>
          <div className={s.note}>One decision. No reply by the timer counts as a decline. Your guard still applies.</div>
        </div>
      )}

      {!(rtm.step === "offer" && iAmPrev) && !(rtm.step === "raise" && iAmWinner) && !(rtm.step === "match" && iAmPrev) && (
        <div className={s.waiting} data-testid="rtm-waiting">
          <Icon name="progress_activity" size={22} />
          {rtm.step === "offer"
            ? `${prev?.name ?? "The previous franchise"} is deciding whether to play their RTM card…`
            : rtm.step === "raise"
              ? `${winner?.name ?? "The winner"} is making their one final raise…`
              : `${prev?.name ?? "The previous franchise"} is deciding whether to match ${standing}…`}
        </div>
      )}
    </section>
    </div>
  );
}

/** The dock while the offer is open (Auction A Spotlight: the bid button is blocked). */
export function RtmDock() {
  return (
    <div className={s.dock} data-testid="rtm-dock">
      <Icon name="block" size={22} />
      RTM decision in progress
    </div>
  );
}

/** The settled line, shown for a few seconds after the hammer falls on a right-to-match lot. */
export function RtmDone({ text }: { text: string }) {
  return (
    <section className={s.card} aria-label="Right to match settled" data-testid="rtm-done">
      <div className={s.done}>
        <Icon name="gavel" size={22} style={{ color: "var(--ok)" }} />
        {text}
      </div>
    </section>
  );
}
