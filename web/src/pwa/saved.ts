"use client";

import { useSyncExternalStore } from "react";

/** Set by the service worker on an answer it served from its cache: when it was saved (epoch ms). */
export const SAVED_HEADER = "x-pu-saved-at";
/** The message that makes the service worker forget everything it saved (sign-out). */
export const CLEAR_MESSAGE = "pu-clear";
const DATA_PREFIX = "pu-data-";

let savedAt: number | null = null;
const subscribers = new Set<() => void>();

function set(next: number | null) {
  if (next === savedAt) return;
  savedAt = next;
  subscribers.forEach((fn) => fn());
}

/**
 * Called with the headers of every GET answer. One from the saved copy puts the page in its
 * offline state, showing the oldest save it drew on; one from the network (no header) ends it.
 */
export function noteRead(headers: Pick<Headers, "get"> | undefined): void {
  const saved = Number(headers?.get?.(SAVED_HEADER));
  if (Number.isFinite(saved) && saved > 0) set(savedAt === null ? saved : Math.min(savedAt, saved));
  else set(null);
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

/** "9:41 AM" in the viewer's zone; with the weekday when it was not saved today. */
export function savedTimeText(ms: number, now: number = Date.now()): string {
  const at = new Date(ms);
  const sameDay = at.toDateString() === new Date(now).toDateString();
  return at.toLocaleString(undefined, sameDay ? { hour: "numeric", minute: "2-digit" } : { weekday: "short", hour: "numeric", minute: "2-digit" });
}

/** Test hook: back to nothing saved on screen. */
export function resetSaved(): void {
  set(null);
}

/**
 * Sign-out: what this device saved for the signed-in user goes, so the next person never sees it.
 * The worker is told too, so a read that is still in flight is not saved after this.
 */
export async function clearSavedData(): Promise<void> {
  set(null);
  try {
    if (typeof navigator !== "undefined" && "serviceWorker" in navigator) {
      navigator.serviceWorker.controller?.postMessage({ type: CLEAR_MESSAGE });
    }
    if (typeof caches !== "undefined") {
      const keys = await caches.keys();
      await Promise.all(keys.filter((k) => k.startsWith(DATA_PREFIX)).map((k) => caches.delete(k)));
    }
  } catch {
    // Signing out never fails because a cache could not be cleared.
  }
}
