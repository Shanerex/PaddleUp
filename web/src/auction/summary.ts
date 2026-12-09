import type { AuctionSummary, FixOption, Room, SummaryFranchise } from "../api/client";

/** The pack words the summary needs: role, tag and restricted-category labels. Nothing here names a sport. */
export type SummaryLabels = Pick<Room["packLabels"], "roles" | "tags" | "restrictedCategories">;

const plural = (n: number, one: string, many: string) => (n === 1 ? one : many);

/** A role's short name ("WK"), else its label, else the id the server sent. */
function roleShort(id: string, labels: SummaryLabels): string {
  const role = labels.roles.find((r) => r.id === id);
  return role?.short || role?.label || id;
}

/** What a franchise is short of, in words: role minimums first, then the players beyond them. */
function lacks(f: SummaryFranchise, labels: SummaryLabels): string {
  const parts = f.roleNeeds.map((n) => `${n.min - n.have} ${roleShort(n.role, labels)}`);
  // A missing role is also a missing player: only the players beyond those are "more players".
  const extra = f.squadShort - f.roleNeeds.reduce((sum, n) => sum + (n.min - n.have), 0);
  if (extra > 0) parts.push(`${extra} more ${plural(extra, "player", "players")}`);
  return parts.join(" and ");
}

/** The line under a franchise's name on the summary. */
export function flagText(f: SummaryFranchise, labels: SummaryLabels): string {
  if (f.flag === "open") return `Needs ${lacks(f, labels)}`;
  if (f.flag === "waived") return `Waived: ${f.waivedReason ?? "no reason given"}`;
  return "All minimums met";
}

export type Banner = { kind: "open" | "clear"; title: string; body: string };

/** The banner above the table (Room `summary`, `summaryManager`, `summaryClear`). */
export function bannerView(rows: SummaryFranchise[], nameOf: (franchiseId: string) => string, labels: SummaryLabels): Banner {
  const open = rows.filter((r) => r.flag === "open");
  if (open.length > 0) {
    return {
      kind: "open",
      title: `${open.length} ${plural(open.length, "squad", "squads")} below minimum`,
      body: open.map((r) => `${nameOf(r.franchiseId)} need ${lacks(r, labels)}.`).join(" "),
    };
  }
  const waived = rows.filter((r) => r.flag === "waived").length;
  if (waived > 0) {
    return { kind: "clear", title: "No open flags", body: `${waived} ${plural(waived, "minimum", "minimums")} waived by the Commissioner. The audit log has the reason.` };
  }
  return { kind: "clear", title: "Every squad is legal", body: `All ${rows.length} franchises meet the squad and role minimums. Nothing for the Commissioner to fix.` };
}

/** The sheet's second line: what the franchise holds against what the room needs. */
export function resolveLead(f: SummaryFranchise, labels: SummaryLabels): string {
  const parts = f.roleNeeds.map((n) => `They have ${n.have} ${roleShort(n.role, labels)} and the room needs ${n.min}.`);
  if (f.squadShort > 0) parts.push(`They have ${f.squad} ${plural(f.squad, "player", "players")} and the room needs ${f.squad + f.squadShort}.`);
  return parts.join(" ");
}

/** Why a franchise cannot take a player at base price, by the server's code. */
export function fixBlockedText(code: string, player: FixOption["player"], labels: SummaryLabels, money: (n: number) => string, purse: number): string {
  if (code === "purse") return `more than their purse (${money(purse)} left)`;
  if (code === "squad_full") return "their squad is full";
  if (code === "quota") {
    const category = labels.restrictedCategories.find((c) => c.tag && player.tags.includes(c.tag));
    return category?.label ? `past the ${category.label}` : "past a category cap";
  }
  return code.replace(/_/g, " ");
}

/** A candidate's second line: role, tags, and the reason it cannot be picked. */
export function fixSub(option: Pick<FixOption, "player" | "blocked">, labels: SummaryLabels, money: (n: number) => string, purse: number): string {
  const { player, blocked } = option;
  const tags = player.tags.map((t) => labels.tags.find((x) => x.id === t)?.label || t);
  return [roleShort(player.role, labels), ...tags, ...(blocked ? [fixBlockedText(blocked, player, labels, money, purse)] : [])].join(" · ");
}

/** What a refused assign or waive says, by the server's reason. Nothing changed in any case. */
export function refusalText(reason: string | undefined): string {
  switch (reason) {
    case "not_flagged":
      return "This flag was already resolved, so nothing changed. The page now shows where it stands.";
    case "not_unsold":
      return "That player is no longer unsold, so nothing changed. Pick another.";
    case "not_fit":
      return "That player does not fill the gap. Nothing changed.";
    case "purse":
      return "That player costs more than the franchise's purse. Nothing changed.";
    case "squad_full":
      return "That franchise's squad is already full. Nothing changed.";
    case "quota":
      return "That player is past the franchise's category cap. Nothing changed.";
    case "reason_required":
      return "A reason is required. Nothing changed.";
    case "reason_too_long":
      return "That reason is too long. Nothing changed.";
    case "season_started":
      return "The season has started, so flags can no longer be fixed. Nothing changed.";
    case "not_a_franchise":
      return "That franchise is not in this room. Nothing changed.";
    default:
      return `The server turned that down${reason ? ` (${reason})` : ""}. Nothing changed.`;
  }
}

/** "Auction closed Sat 2 Nov, 11:48 PM · 142 lots · 131 sold", the close time in the viewer's own zone. */
export function summaryLine(summary: AuctionSummary, locale?: string, timeZone?: string): string {
  const at = new Date(summary.closedAt);
  const day = at.toLocaleDateString(locale, { weekday: "short", day: "numeric", month: "short", timeZone }).replace(",", "");
  const time = at.toLocaleTimeString(locale, { hour: "numeric", minute: "2-digit", timeZone });
  return `Auction closed ${day}, ${time} · ${summary.lots} lots · ${summary.sold} sold`;
}
