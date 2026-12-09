"use client";

import { useCallback, useEffect, useRef, useState } from "react";
import { ApiError } from "../api/client";
import { explainRoomError } from "./errors";

export interface ScoringRead<T> {
  data: T | null;
  /** The first read of this view is still running (nothing to show yet). */
  loading: boolean;
  /** The last read failed: the message to show. `data` may still hold the previous answer. */
  error: string | null;
  /** The server said 404: not a member, or no such match or player. */
  missing: boolean;
  /** Reads again now (the retry button). */
  retry: () => void;
}

interface Slot<T> {
  key: string;
  data: T | null;
  error: string | null;
  missing: boolean;
  done: boolean;
}

/**
 * Reads one season view and keeps it fresh: it refetches when the window gains focus and when the
 * tab becomes visible again, so a save in another tab shows with no reload. `key` names the view
 * (room, screen, ids); a new key starts from nothing. The latest request wins, a failed refetch
 * keeps the last answer on screen, and a retry clears the error.
 */
export function useScoringRead<T>(key: string, read: () => Promise<T>): ScoringRead<T> {
  const [slot, setSlot] = useState<Slot<T>>({ key, data: null, error: null, missing: false, done: false });
  const seq = useRef(0);
  const reader = useRef(read);
  useEffect(() => {
    reader.current = read;
  });

  const load = useCallback(() => {
    const mine = ++seq.current;
    reader.current().then(
      (next) => {
        if (mine === seq.current) setSlot({ key, data: next, error: null, missing: false, done: true });
      },
      (e: unknown) => {
        if (mine !== seq.current) return;
        const gone = e instanceof ApiError && e.status === 404;
        setSlot((old) => ({
          key,
          data: old.key === key ? old.data : null,
          error: gone ? null : explainRoomError(e).message,
          missing: gone,
          done: true,
        }));
      },
    );
  }, [key]);

  useEffect(() => {
    load();
    const onFocus = () => load();
    const onVisible = () => document.visibilityState === "visible" && load();
    window.addEventListener("focus", onFocus);
    // Back online: read again, so a page drawn from the saved copy goes live.
    window.addEventListener("online", onFocus);
    document.addEventListener("visibilitychange", onVisible);
    return () => {
      window.removeEventListener("focus", onFocus);
      window.removeEventListener("online", onFocus);
      document.removeEventListener("visibilitychange", onVisible);
    };
  }, [load]);

  const retry = useCallback(() => {
    setSlot((old) => (old.key === key ? { ...old, error: null, done: old.data !== null } : old));
    load();
  }, [key, load]);

  const current = slot.key === key ? slot : null;
  return {
    data: current?.data ?? null,
    loading: !current?.done,
    error: current?.error ?? null,
    missing: current?.missing ?? false,
    retry,
  };
}
