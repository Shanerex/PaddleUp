"use client";

import { useEffect, useLayoutEffect, useSyncExternalStore } from "react";

/** Set by the service worker on an answer it served from its cache: when it was saved (epoch ms). */
export const SAVED_HEADER = "x-pu-saved-at";
/** The message that makes the service worker forget everything it saved (sign-out). */
export const CLEAR_MESSAGE = "pu-clear";
/** The message that makes the service worker fetch and keep the page at a url (a standings or squads page). */
export const SAVE_PAGE_MESSAGE = "pu-save-page";
const DATA_PREFIX = "pu-data-";

let savedAt: number | null = null;
// Which page load the reads belong to: bumped when a saveable page mounts and when it goes, so an
// answer to a read the previous page started cannot light the next page's banner.
let load = 0;
// The latest answer of each read this load made: when it was saved, or null when it came live.
const reads = new Map<string, number | null>();
// A start order for the reads: an answer that started before the one already recorded for the same
// url is ignored (answers can arrive out of order). `started` holds the urls this load has read.
let sequence = 0;
const recorded = new Map<string, number>();
const started = new Set<string>();
const subscribers = new Set<() => void>();

function publish() {
  const times = [...reads.values()].filter((t): t is number => t !== null);
  const next = times.length ? Math.min(...times) : null;
  if (next === savedAt) return;
  savedAt = next;
  subscribers.forEach((fn) => fn());
}

/** Nothing saved on screen: the start of a load. */
function reset() {
  load++;
  reads.clear();
  recorded.clear();
  started.clear();
  publish();
}

/**
 * Called with the headers of every GET answer and the read it answers (`from` is the load it
 * started in; an answer from an earlier load is ignored). The page is in its offline
 * state while any read of this load shows a saved copy, with the oldest save it drew on: a live
 * answer for one read does not end it while another is still from the copy. Reading the same url
 * again replaces its earlier answer, so when every read goes live again the state ends. `seq`
 * (from `readStarted`) orders the answers: one that started before the recorded one is ignored.
 */
export function noteRead(
  headers: Pick<Headers, "get"> | undefined,
  key: string = "",
  from: number = load,
  seq: number = ++sequence,
): void {
  if (from !== load) return; // a late answer for an earlier page
  if ((recorded.get(key) ?? -1) > seq) return; // a late answer to an older read of the same url
  recorded.set(key, seq);
  const saved = Number(headers?.get?.(SAVED_HEADER));
  reads.set(key, Number.isFinite(saved) && saved > 0 ? saved : null);
  publish();
}

/** A read of `key` starts now: its place in the order of answers (hand it back to `noteRead`). */
export function readStarted(key: string): number {
  if (key) started.add(key);
  return ++sequence;
}

/**
 * The worker has just taken control of this page (a first visit, a Shift+Reload): the reads it made
 * before that went to the network unseen, so they are asked for again, and the worker keeps them.
 */
function rereadForWorker(): void {
  for (const key of started) {
    if (key.startsWith("/api/")) void fetch(key, { credentials: "same-origin" }).catch(() => {});
  }
}

/** The page load a read starts in; hand it back to `noteRead` when the read ends. */
export function currentLoad(): number {
  return load;
}

/** True when the browser loaded this url itself (a reload, a new tab): the worker saw that request. */
function loadedByBrowser(): boolean {
  try {
    const entry = performance.getEntriesByType("navigation")[0];
    return !!entry && entry.name === window.location.href;
  } catch {
    return false;
  }
}

/** Sends the worker a message: through the controller, or, when the page is not controlled yet, the active worker. */
function tellWorker(message: { type: string; url?: string }): void {
  try {
    if (typeof navigator === "undefined" || !("serviceWorker" in navigator)) return;
    const sw = navigator.serviceWorker;
    if (sw.controller) sw.controller.postMessage(message);
    else void sw.ready.then((registration) => registration.active?.postMessage(message)).catch(() => {});
  } catch {
    // No worker, no saved copy: nothing to tell.
  }
}

/**
 * For a page the worker may keep (standings, squads): it starts with nothing saved on screen, asks
 * the worker to keep this page's own address when it was reached by a link (never fetched as a
 * document, so the worker has not seen it), and hands nothing on to the next page when it goes.
 */
export function useSavedPage(on: boolean = true): void {
  // A layout effect: it fires before any read of this page starts (those start in passive effects).
  useLayoutEffect(() => {
    if (!on) return;
    reset();
    return () => reset();
  }, [on]);
  useEffect(() => {
    if (!on) return;
    // A page the browser loaded under a controlling worker was saved by that worker itself. With no
    // controller (a first visit, a Shift+Reload) nothing saw the request, so the worker is asked.
    const seen = typeof navigator !== "undefined" && !!navigator.serviceWorker?.controller && loadedByBrowser();
    if (!seen) tellWorker({ type: SAVE_PAGE_MESSAGE, url: window.location.pathname + window.location.search });
    const sw = typeof navigator !== "undefined" ? navigator.serviceWorker : undefined;
    if (!sw || sw.controller || typeof sw.addEventListener !== "function") return;
    const onControl = () => rereadForWorker();
    sw.addEventListener("controllerchange", onControl, { once: true });
    return () => sw.removeEventListener("controllerchange", onControl);
  }, [on]);
}

/** Epoch ms of the oldest saved answer on screen, or null when everything is live. */
export function useSavedAt(): number | null {
  return useSyncExternalStore(
    (fn) => {
      subscribers.add(fn);
      return () => void subscribers.delete(fn);
    },
    () => savedAt,
    () => null,
  );
}

/** "9:41 AM" in the viewer's zone; with the weekday when saved earlier this week, the date when older. */
export function savedTimeText(ms: number, now: number = Date.now()): string {
  const at = new Date(ms);
  const sameDay = at.toDateString() === new Date(now).toDateString();
  const withinWeek = now - ms < 6 * 24 * 60 * 60 * 1000;
  const time = { hour: "numeric", minute: "2-digit" } as const;
  return at.toLocaleString(
    undefined,
    sameDay ? time : withinWeek ? { weekday: "short", ...time } : { month: "short", day: "numeric", ...time },
  );
}

/** Test hook: back to nothing saved on screen. */
export function resetSaved(): void {
  reset();
}

/**
 * Sign-out: what this device saved for the signed-in user goes, so the next person never sees it.
 * The worker is told too, so a read that is still in flight is not saved after this.
 */
export async function clearSavedData(): Promise<void> {
  reset();
  try {
    tellWorker({ type: CLEAR_MESSAGE });
    if (typeof caches !== "undefined") {
      const keys = await caches.keys();
      await Promise.all(keys.filter((k) => k.startsWith(DATA_PREFIX)).map((k) => caches.delete(k)));
    }
  } catch {
    // Signing out never fails because a cache could not be cleared.
  }
}
