import type { RetentionPlayer } from "../../../../api/client";

/**
 * The window's arithmetic for picks the manager has changed but not saved yet, so the tiles and costs
 * move with each tap as the approved mock shows. It mirrors the server's RetentionRules; the server
 * checks the saved picks again and its answer wins.
 */
export interface Rules {
  players: RetentionPlayer[];
  /** Slab prices per tag, in pick order. */
  slabs: { tag?: string; prices?: number[] }[];
  custom: boolean;
  max: number;
  limits: { tag: string; limit: number }[];
  purse: number;
}

export type Violation = "retention_limit" | "tag_limit" | "no_cost" | "purse";

const find = (r: Rules, id: string) => r.players.find((p) => p.playerId === id);
const slabOf = (r: Rules, p: RetentionPlayer) => r.slabs.find((s) => s.tag !== undefined && p.tags.includes(s.tag));

/** What pick `index` of `picks` costs: its custom cost, or the next price of its slab tag; null when none covers it. */
export function priceAt(r: Rules, picks: string[], index: number): number | null {
  const p = find(r, picks[index]);
  if (!p) return null;
  if (r.custom) return p.cost ?? null;
  const slab = slabOf(r, p);
  if (!slab) return null;
  const before = picks.slice(0, index).filter((id) => {
    const q = find(r, id);
    return q && slabOf(r, q)?.tag === slab.tag;
  }).length;
  return slab.prices?.[before] ?? null;
}

export function summarize(r: Rules, picks: string[]) {
  let cost = 0;
  for (let i = 0; i < picks.length; i++) cost += priceAt(r, picks, i) ?? 0;
  return {
    used: picks.length,
    cost,
    purseAfter: r.purse - cost,
    cards: Math.max(0, r.max - picks.length),
    tags: r.limits.map((l) => ({ tag: l.tag, limit: l.limit, used: picks.filter((id) => find(r, id)?.tags.includes(l.tag)).length })),
  };
}

/** The first rule these picks break, or null: too many, too many of a tag, a pick with no cost, or a total above the purse. */
export function violation(r: Rules, picks: string[]): Violation | null {
  if (picks.length > r.max) return "retention_limit";
  const sum = summarize(r, picks);
  if (sum.tags.some((t) => t.used > t.limit)) return "tag_limit";
  for (let i = 0; i < picks.length; i++) if (priceAt(r, picks, i) === null) return "no_cost";
  return sum.cost > r.purse ? "purse" : null;
}
