"use client";

import Link from "next/link";
import { useMemo, useState } from "react";
import { ApiError, scheduleAuction, type AuctionState, type IntentResult } from "../api/client";
import { useTicker } from "../auction/useLive";
import { Button } from "../ui/Button";
import { Icon } from "../ui/Icon";
import { Sheet, sheetStyles } from "../ui/Sheet";
import { explainRoomError } from "./errors";
import s from "./schedule-sheet.module.css";

const DEFAULT_HOUR = "20:00";
const DAY_MS = 24 * 60 * 60 * 1000;

const pad = (n: number) => String(n).padStart(2, "0");

/** A date and time as the native inputs hold them, read in the viewer's zone. */
function fields(at: Date): { date: string; time: string } {
  return { date: `${at.getFullYear()}-${pad(at.getMonth() + 1)}-${pad(at.getDate())}`, time: `${pad(at.getHours())}:${pad(at.getMinutes())}` };
}

/** The picked local date and time as one instant, or null while either field is empty or invalid. */
export function pickedInstant(date: string, time: string): Date | null {
  const d = /^(\d{4})-(\d{2})-(\d{2})$/.exec(date);
  const t = /^(\d{2}):(\d{2})$/.exec(time);
  if (!d || !t) return null;
  const at = new Date(Number(d[1]), Number(d[2]) - 1, Number(d[3]), Number(t[1]), Number(t[2]));
  return Number.isNaN(at.getTime()) ? null : at;
}

/**
 * Where the retention close starts: a day before the start, else halfway between now and the start,
 * so it is after now and before the start whenever the start is ahead. Blank without a start.
 */
function defaultClose(start: number | null, now: number | null): { date: string; time: string } {
  if (start === null) return { date: "", time: "" };
  let at = start - DAY_MS;
  if (now !== null && at <= now) at = now + Math.floor((start - now) / 2);
  return fields(new Date(at));
}

/** What is wrong with the retention close, or null: gone already, or not before the start. */
function closeProblem(close: Date | null, start: Date, now: number | null): Problem | null {
  if (!close) return { kind: "late", message: "Pick a date and time for the retention close." };
  if (now !== null && close.getTime() <= now) return { kind: "late", message: PAST_CLOSE };
  if (close.getTime() >= start.getTime()) return { kind: "late", message: LATE_CLOSE };
  return null;
}

/** "in 5d 22h", "in 3h 14m", "in 12m". */
export function untilLabel(ms: number): string {
  const mins = Math.max(0, Math.floor(ms / 60_000));
  const days = Math.floor(mins / 1440);
  const hours = Math.floor(mins / 60) % 24;
  if (days > 0) return `in ${days}d ${hours}h`;
  if (hours > 0) return `in ${hours}h ${mins % 60}m`;
  return `in ${mins}m`;
}

function zoneLine(): string {
  let city = "";
  let offset = "";
  try {
    city = (Intl.DateTimeFormat().resolvedOptions().timeZone.split("/").pop() ?? "").replace(/_/g, " ");
    offset = new Intl.DateTimeFormat(undefined, { timeZoneName: "shortOffset" }).formatToParts(new Date()).find((p) => p.type === "timeZoneName")?.value ?? "";
  } catch {
    /* an odd runtime: say less */
  }
  const where = [city, offset && `(${offset})`].filter(Boolean).join(" ");
  return `Your time${where ? ` · ${where}` : ""}. Every manager sees it in their own time.`;
}

const PAST_CLOSE = "That retention close has already gone. Pick a later one.";
const EARLY_START = "Bidding has to open after the retention closes. Pick a later start.";
const LATE_CLOSE = "Retention has to close before bidding opens. Pick an earlier close or a later start.";

type Problem =
  | { kind: "past"; message: string }
  | { kind: "late"; message: string }
  | { kind: "early"; message: string }
  | { kind: "noprev"; message: string }
  | { kind: "refused"; message: string }
  | { kind: "other"; message: string };

const MODES = [
  { key: "fresh", label: "Fresh auction", sub: "Every player goes in the pool. No retention, no RTM cards." },
  { key: "continue", label: "Continue with previous squads", sub: "Managers keep players from last season's squad, then bid. Unused picks become RTM cards." },
] as const;

/**
 * The schedule sheet (Room `sheetSchedule`, `sheetScheduleError`, `sheetScheduleRefused` and
 * `lobbyReschedule`, auction-screen R-13). Native date and time inputs are read in the viewer's zone
 * and sent as one UTC instant. The preview line uses the server clock; every error shown is the
 * server's reply, and a failed call changes nothing.
 */
export function ScheduleSheet({
  roomId,
  mode,
  startsAt,
  serverNow,
  poolHref,
  previousHref,
  defaultMode = "fresh",
  continueNote,
  onClose,
  onDone,
  send,
  titleRow,
}: {
  roomId: string;
  /** `new` sets the first start from the room; `move` changes it from the lobby. */
  mode: "new" | "move" | "adjourn" | "retime";
  /** Auction sheets: the title and a close button in a title row, no tile or handle (Auction A Spotlight). */
  titleRow?: boolean;
  /** The current start (ISO) to prefill when moving it. */
  startsAt?: string;
  /** The estimated server time in epoch ms, or null before the first sample. */
  serverNow: () => number | null;
  poolHref: string;
  /** Where the Commissioner assigns previous squads; shown when Continue is refused for lack of them. */
  previousHref?: string;
  /** The mode the pack preset preselects for a first schedule (Fresh or Continue). */
  defaultMode?: "fresh" | "continue";
  /** Which franchises have a previous squad, shown under the retention close. */
  continueNote?: string;
  onClose: () => void;
  /** Called with the server's state after it accepted the time (nothing for a resume time). */
  onDone: (state?: AuctionState) => void;
  /**
   * `adjourn` and `retime` send the picked instant through this instead of scheduling: a Commissioner
   * control, answered `accepted` or `rejected` with a reason.
   */
  send?: (iso: string) => Promise<IntentResult>;
}) {
  const [initial] = useState(() => {
    if ((mode === "move" || mode === "retime") && startsAt) return fields(new Date(startsAt));
    const now = serverNow();
    if (now === null) return { date: "", time: "" };
    return { date: fields(new Date(now + DAY_MS)).date, time: DEFAULT_HOUR };
  });
  const [date, setDate] = useState(initial.date);
  const [time, setTime] = useState(initial.time);
  const [cont, setCont] = useState(mode === "new" && defaultMode === "continue");
  // Until the Commissioner moves it, the retention close follows the start: a day before it, or
  // halfway from now when the start is less than a day away, so it is always ahead of now.
  const [closeEdit, setCloseEdit] = useState<{ date: string; time: string } | null>(null);
  const [busy, setBusy] = useState(false);
  const [problem, setProblem] = useState<Problem | null>(null);
  const [zone] = useState(zoneLine);
  useTicker(10_000);

  const move = mode === "move";
  const resume = mode === "adjourn" || mode === "retime";
  const picked = pickedInstant(date, time);
  const now = serverNow();
  const pickedMs = picked ? picked.getTime() : null;
  const clockReady = now !== null;
  // eslint-disable-next-line react-hooks/exhaustive-deps -- worked out once per start (and once the clock is ready), so it does not drift with the clock
  const closeDefault = useMemo(() => defaultClose(pickedMs, serverNow()), [pickedMs, clockReady]);
  const closeDate = (closeEdit ?? closeDefault).date;
  const closeTime = (closeEdit ?? closeDefault).time;
  const setCloseDate = (date: string) => setCloseEdit({ date, time: closeTime });
  const setCloseTime = (time: string) => setCloseEdit({ date: closeDate, time });
  const ahead = picked !== null && now !== null ? picked.getTime() - now : null;
  const showUntil = ahead !== null && ahead > 0 && problem?.kind !== "past" && problem?.kind !== "early";
  const when =
    picked === null
      ? "Pick a date and time"
      : `${picked.toLocaleDateString(undefined, { weekday: "short", day: "numeric", month: "short" })} · ${picked.toLocaleTimeString(undefined, { hour: "numeric", minute: "2-digit" })} your time`;
  const past = problem?.kind === "past";
  const early = problem?.kind === "early";
  const late = problem?.kind === "late";
  const closePicked = pickedInstant(closeDate, closeTime);
  const showMode = mode === "new";

  function edit(set: (v: string) => void, v: string) {
    set(v);
    setProblem(null);
  }

  async function submit() {
    if (!picked || busy) return;
    setBusy(true);
    setProblem(null);
    try {
      if (resume && send) {
        const answer = await send(picked.toISOString());
        if (answer.outcome === "rejected") {
          setProblem(
            answer.reason === "time_invalid"
              ? { kind: "past", message: "That time has already gone. Pick a later one." }
              : { kind: "other", message: "The auction moved on before that landed. Nothing changed." },
          );
        } else {
          onDone();
        }
        return;
      }
      if (cont && showMode) {
        // Said here, with the right advice, before anything is sent.
        const bad = closeProblem(closePicked, picked, serverNow());
        if (bad) {
          setProblem(bad);
          return;
        }
      }
      if (!showMode) {
        onDone(await scheduleAuction(roomId, picked.toISOString()));
      } else {
        onDone(await scheduleAuction(roomId, picked.toISOString(), cont ? { mode: "continue", retentionCloseAt: closePicked!.toISOString() } : { mode: "fresh" }));
      }
    } catch (e) {
      const body = e instanceof ApiError ? (e.body as { error?: string; message?: string; field?: string } | null) : null;
      if (e instanceof ApiError && e.status === 400 && body?.field === "startsAt") {
        // A start ahead of the server clock was refused for the retention close, not for the clock.
        const clock = serverNow();
        setProblem(
          clock !== null && picked.getTime() > clock
            ? { kind: "early", message: EARLY_START }
            : { kind: "past", message: "That time has already gone. Pick a later one." },
        );
      } else if (e instanceof ApiError && e.status === 400 && body?.field === "retentionCloseAt") {
        setProblem(closeProblem(closePicked, picked, serverNow()) ?? { kind: "late", message: LATE_CLOSE });
      } else if (e instanceof ApiError && e.status === 409 && body?.error === "no_previous_squad") {
        setProblem({ kind: "noprev", message: "Continue needs at least one franchise with last season's players. Assign them, or pick Fresh auction. Nothing was saved." });
      } else if (e instanceof ApiError && e.status === 409 && body?.error === "not_ready" && body.message) {
        setProblem({ kind: "refused", message: `${body.message}. Nothing was saved.` });
      } else {
        setProblem({ kind: "other", message: explainRoomError(e).message });
      }
    } finally {
      setBusy(false);
    }
  }

  const title =
    mode === "adjourn" ? "Adjourn the auction" : mode === "retime" ? "Change the resume time?" : move ? "Change the start time?" : "Schedule the auction";
  return (
    <Sheet label={title} title={titleRow ? title : undefined} onClose={onClose}>
      {!titleRow && (
        <span className={sheetStyles.tile} style={{ background: "var(--team-tint)", color: "var(--team-ink)" }}>
          <Icon name={mode === "adjourn" ? "bedtime" : move || resume ? "edit_calendar" : "event"} size={28} />
        </span>
      )}
      <div className={sheetStyles.text}>
        {!titleRow && <h2 className={sheetStyles.title}>{title}</h2>}
        <p className={sheetStyles.body}>
          {cont
            ? "Pick when bidding opens and when retention closes. The retention window opens as soon as you schedule, and rooms only move forward."
            : mode === "adjourn"
            ? "Bidding stops now. The lot on the block keeps its bids and its remaining time, and squads and purses stay as they are until you resume."
            : mode === "retime"
              ? "Everyone sees the new resume time right away."
              : move
            ? "Everyone's countdown moves right away. Ready taps stay as they are."
            : "Pick when bidding opens. The room moves to the lobby, and rooms only move forward. Rules and the pool stay editable until it goes live."}
        </p>
      </div>
      {showMode && (
        <div role="radiogroup" aria-label="Auction type" className={s.modes}>
          {MODES.map((m) => {
            const on = (m.key === "continue") === cont;
            return (
              <button
                key={m.key}
                type="button"
                role="radio"
                aria-checked={on}
                className={`${s.mode} ${on ? s.modeOn : ""}`}
                onClick={() => {
                  setCont(m.key === "continue");
                  setProblem(null);
                }}
              >
                <span className={`${s.radio} ${on ? s.radioOn : ""}`}>
                  <span className={s.radioDot} />
                </span>
                <span className={s.modeText}>
                  <span className={s.modeLabel}>{m.label}</span>
                  <span className={s.modeSub}>{m.sub}</span>
                </span>
              </button>
            );
          })}
        </div>
      )}
      <div className={s.pickers}>
        <label className={s.pick}>
          <span className={s.pickLabel}>{resume ? "Resume date" : "Date"}</span>
          <span className={s.well}>
            <input type="date" className={s.input} value={date} onChange={(e) => edit(setDate, e.target.value)} aria-label="Date" />
            <Icon name="calendar_month" size={20} className={s.wellIcon} />
          </span>
        </label>
        <label className={s.pick}>
          <span className={s.pickLabel}>{resume ? "Resume time" : "Start time"}</span>
          <span className={`${s.well} ${past || early ? s.wellBad : ""}`}>
            <input type="time" className={`${s.input} ${s.mono}`} value={time} onChange={(e) => edit(setTime, e.target.value)} aria-label="Start time" />
            <Icon name="schedule" size={20} className={s.wellIcon} />
          </span>
        </label>
      </div>
      {(past || early) && (
        <span className={s.fieldError} role="alert" data-testid={early ? "schedule-early" : "schedule-past"}>
          {problem.message}
        </span>
      )}
      <span className={s.zone}>{zone}</span>
      <div className={s.preview}>
        <div className={s.previewText}>
          <span className={s.previewLabel}>{resume ? "BIDDING RESUMES" : "BIDDING OPENS"}</span>
          <span className={s.previewWhen} data-testid="schedule-when">
            {when}
          </span>
        </div>
        <span className={`${s.previewIn} ${showUntil ? "" : s.previewNone}`} data-testid="schedule-until">
          {showUntil ? untilLabel(ahead) : "—"}
        </span>
      </div>
      {cont && (
        <>
          <div className={s.closeBlock}>
            <span className={s.pickLabel}>Retention closes</span>
            <div className={s.pickers}>
              <span className={s.well}>
                <input type="date" className={s.input} value={closeDate} onChange={(e) => edit(setCloseDate, e.target.value)} aria-label="Retention close date" />
                <Icon name="calendar_month" size={20} className={s.wellIcon} />
              </span>
              <span className={`${s.well} ${late ? s.wellBad : ""}`}>
                <input type="time" className={`${s.input} ${s.mono}`} value={closeTime} onChange={(e) => edit(setCloseTime, e.target.value)} aria-label="Retention close time" />
                <Icon name="schedule" size={20} className={s.wellIcon} />
              </span>
            </div>
          </div>
          {late && (
            <span className={s.fieldError} role="alert" data-testid="schedule-late">
              {problem.message}
            </span>
          )}
          {continueNote && (
            <div className={s.note}>
              <Icon name="bookmark" size={20} style={{ color: "var(--ink-2)" }} />
              <span>{continueNote}</span>
            </div>
          )}
        </>
      )}
      {problem && (problem.kind === "refused" || problem.kind === "other" || problem.kind === "noprev") && (
        <div className={s.refused} role="alert" data-testid="schedule-refused">
          <Icon name="block" size={22} style={{ color: "var(--bad)" }} />
          <div className={s.refusedText}>
            <span className={s.refusedTitle}>
              {problem.kind === "noprev" ? "No previous squads yet" : problem.kind === "refused" ? "Can't schedule yet" : "Couldn't schedule"}
            </span>
            <span className={s.refusedBody}>{problem.message}</span>
            {problem.kind === "refused" && (
              <Link href={poolHref} className={s.refusedLink}>
                Open player pool
              </Link>
            )}
            {problem.kind === "noprev" && previousHref && (
              <Link href={previousHref} className={s.refusedLink}>
                Assign previous squads
              </Link>
            )}
          </div>
        </div>
      )}
      <div className={sheetStyles.actions}>
        <Button variant="outline" size="L" onClick={onClose}>
          Cancel
        </Button>
        <Button variant="primary" size="L" busy={busy} disabled={!picked || (cont && !closePicked)} onClick={() => void submit()}>
          {mode === "adjourn" ? "Adjourn" : mode === "retime" ? "Change resume time" : move ? "Change start time" : cont ? "Schedule and open retention" : "Schedule auction"}
        </Button>
      </div>
    </Sheet>
  );
}
