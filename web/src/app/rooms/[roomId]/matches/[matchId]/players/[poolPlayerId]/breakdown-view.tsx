"use client";

import { getAuction, getBreakdown, type AuctionState, type Breakdown } from "../../../../../../../api/client";
import { formatPoints, matchName, signedPoints, sourceChip } from "../../../../../../../rooms/leaderboard";
import { formatMoney } from "../../../../../../../rooms/money";
import { useScoringRead } from "../../../../../../../rooms/use-scoring-read";
import s from "../../../../leaderboard.module.css";
import { RoleTag } from "../../../../role-tag";
import { SeasonBack, SeasonFrame } from "../../../../season-frame";

const CHIP_CLASS = { info: s.chipInfo, warn: s.chipWarn, bad: s.chipBad, quiet: "", empty: "" } as const;

/** What the owner paid for the player, read from the auction's squads; null when it is not known. */
function priceOf(auction: AuctionState | null, poolPlayerId: string): number | null {
  for (const st of auction?.standings ?? []) {
    const entry = st.squad.find((e) => e.playerId === poolPlayerId);
    if (entry) return entry.price ?? null;
  }
  return null;
}

/**
 * Breakdown (docs/design Room `breakdown`): one player in one match, one line per rule that fired,
 * the total they add up to and where the stats came from. A player with no stored row reads "No
 * points recorded". The price is shown in the room's currency and unit when the auction knows it.
 * The "Something's off" and "Override stats" actions are not built yet (deferred).
 */
export function BreakdownView({ roomId, matchId, poolPlayerId }: { roomId: string; matchId: string; poolPlayerId: string }) {
  const read = useScoringRead<Breakdown>(`${roomId}:breakdown:${matchId}:${poolPlayerId}`, () => getBreakdown(roomId, matchId, poolPlayerId));
  const auction = useScoringRead<AuctionState>(`${roomId}:auction`, () => getAuction(roomId));
  return (
    <SeasonFrame
      roomId={roomId}
      active="matches"
      read={read}
      what="that player"
      back={{ href: `/rooms/${roomId}/matches/${encodeURIComponent(matchId)}`, label: "Back to the match" }}
      sub={(d) => (d ? `${d.player.name} · Match ${d.match.n}` : "Matches")}
    >
      {(ctx, b) => {
        const chip = sourceChip(b.chip);
        const price = priceOf(auction.data, poolPlayerId);
        return (
          <div className={s.narrow} style={{ display: "flex", flexDirection: "column", gap: 14 }}>
            <SeasonBack href={`/rooms/${roomId}/matches/${encodeURIComponent(matchId)}`}>{matchName(b.match)}</SeasonBack>
            <div className={s.who2}>
              <RoleTag labels={ctx.room.packLabels} role={b.player.role} large />
              <div style={{ display: "flex", flexDirection: "column" }}>
                <h2 className={s.who2Name}>{b.player.name}</h2>
                <span className={s.sub} data-testid="owner-line">
                  {b.owner ? b.owner.name : "Not in any squad"}
                  {b.owner && price !== null ? ` · bought for ${formatMoney(price, ctx.room.config)}` : ""}
                </span>
              </div>
            </div>
            <div className={s.lines} data-testid="breakdown">
              {b.total === null || b.total === undefined ? (
                <div className={s.none} data-testid="no-points">
                  No points recorded
                </div>
              ) : (
                <>
                  {chip && (
                    <div className={s.linesHead}>
                      <span />
                      <span className={`${s.chip} ${CHIP_CLASS[chip.tone]}`} data-testid="source-chip">
                        {chip.label}
                      </span>
                    </div>
                  )}
                  {b.lines.map((l) => (
                    <div key={l.ruleId} className={s.line} data-testid="line">
                      <span className={s.lineLabel}>{l.label}</span>
                      <span className="num">{signedPoints(l.points)}</span>
                    </div>
                  ))}
                  <div className={s.total}>
                    <span>Total</span>
                    <span className={`${s.totalValue} num`} data-testid="total">
                      {formatPoints(b.total)} pts
                    </span>
                  </div>
                </>
              )}
            </div>
            <span className={s.note}>Scored with this room&apos;s rules. Manual corrections always beat provider data and survive re-imports.</span>
          </div>
        );
      }}
    </SeasonFrame>
  );
}
