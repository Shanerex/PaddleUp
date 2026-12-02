"use client";

import Link from "next/link";
import { getAuction, getPlayerMatches, type AuctionState, type PlayerMatches } from "../../../../../api/client";
import { formatPoints, matchName, signedPoints, dayText } from "../../../../../rooms/leaderboard";
import { formatMoney } from "../../../../../rooms/money";
import { useScoringRead } from "../../../../../rooms/use-scoring-read";
import { Icon } from "../../../../../ui/Icon";
import s from "../../leaderboard.module.css";
import { RoleTag } from "../../role-tag";
import { SeasonBack, SeasonFrame } from "../../season-frame";

/** What the owner paid for the player, read from the auction's squads; null when it is not known. */
function priceOf(auction: AuctionState | null, poolPlayerId: string): number | null {
  for (const st of auction?.standings ?? []) {
    const entry = st.squad.find((e) => e.playerId === poolPlayerId);
    if (entry) return entry.price ?? null;
  }
  return null;
}

/**
 * Player's matches (docs/design Room `playerMatches`, `playerMatchesEmpty`): the player's scored
 * matches newest first with points, a MANUAL tag only where a value was entered by hand, and the
 * season total they add up to (the number on the squad screen). Each row opens that match's
 * breakdown. A player with nothing scored shows the empty state under the same two tiles.
 */
export function PlayerMatchesView({ roomId, poolPlayerId }: { roomId: string; poolPlayerId: string }) {
  const read = useScoringRead<PlayerMatches>(`${roomId}:player:${poolPlayerId}`, () => getPlayerMatches(roomId, poolPlayerId));
  const auction = useScoringRead<AuctionState>(`${roomId}:auction`, () => getAuction(roomId));
  return (
    <SeasonFrame
      roomId={roomId}
      active="squads"
      read={read}
      what="that player"
      back={{ href: `/rooms/${roomId}/squads`, label: "Back to squads" }}
      sub={(d) => (d ? `${d.player.name} · season` : "Squad")}
    >
      {(ctx, v) => {
        const price = priceOf(auction.data, poolPlayerId);
        const squadHref = v.owner ? `/rooms/${roomId}/squads?franchise=${encodeURIComponent(v.owner.id)}` : `/rooms/${roomId}/squads`;
        return (
          <div className={s.narrow} style={{ display: "flex", flexDirection: "column", gap: 14 }}>
            <SeasonBack href={squadHref}>{v.owner ? v.owner.name : "Squads"}</SeasonBack>
            <div className={s.who2}>
              <RoleTag labels={ctx.room.packLabels} role={v.player.role} large />
              <div style={{ display: "flex", flexDirection: "column" }}>
                <h2 className={s.who2Name}>{v.player.name}</h2>
                <span className={s.sub} data-testid="owner-line">
                  {v.owner ? v.owner.name : "Not in any squad"}
                  {v.owner && price !== null ? ` · bought for ${formatMoney(price, ctx.room.config)}` : ""}
                </span>
              </div>
            </div>
            <div className={s.tiles}>
              <div className={s.tile}>
                <span className={s.tileLabel}>SEASON PTS</span>
                <span className={`${s.tileValue} num`} data-testid="season-total">
                  {formatPoints(v.seasonTotal)}
                </span>
              </div>
              <div className={s.tile}>
                <span className={s.tileLabel}>MATCHES SCORED</span>
                <span className={`${s.tileValue} num`} data-testid="matches-scored">
                  {v.rows.length}
                </span>
              </div>
            </div>
            {v.rows.length === 0 ? (
              <div className={s.empty} data-testid="player-matches-empty">
                <span className={s.emptyTile}>
                  <Icon name="scoreboard" size={28} />
                </span>
                <span className={s.emptyTitle}>No points recorded yet</span>
                <span className={s.emptyBody}>Each scored match this player has points in shows here.</span>
              </div>
            ) : (
              <div className={s.card} data-testid="player-matches">
                <div className={s.pmHead}>
                  <span style={{ width: 44, textAlign: "center" }}>MATCH</span>
                  <span style={{ flex: 1 }} />
                  <span style={{ width: 52, textAlign: "right" }}>PTS</span>
                  <span style={{ width: 20 }} />
                </div>
                {v.rows.map((r) => (
                  <Link
                    key={r.match.matchId}
                    href={`/rooms/${roomId}/matches/${encodeURIComponent(r.match.matchId)}/players/${encodeURIComponent(poolPlayerId)}`}
                    className={s.pmRow}
                    data-testid="player-match-row"
                    data-match={r.match.matchId}
                  >
                    <span className={`${s.pmN} num`}>{r.match.n}</span>
                    <span className={s.pmText}>
                      <span className={s.pmTitle}>{matchName(r.match)}</span>
                      <span className={s.sub}>{dayText(r.match.startsAt)}</span>
                    </span>
                    {(r.chip === "MANUAL" || r.chip === "PROVIDER_MANUAL") && <span className={`${s.chip} ${s.chipWarn}`}>MANUAL</span>}
                    <span className={`${s.pmPts} num`} data-testid="row-points">
                      {signedPoints(r.points)}
                    </span>
                    <Icon name="chevron_right" className={s.pmChevron} />
                  </Link>
                ))}
                <div className={s.pmTotal}>
                  <span>Season total</span>
                  <span className={`${s.totalValue} num`} data-testid="rows-total">
                    {formatPoints(v.seasonTotal)} pts
                  </span>
                </div>
              </div>
            )}
            <span className={s.note}>Only matches with points for this player are listed. Tap a match to see where the points came from.</span>
          </div>
        );
      }}
    </SeasonFrame>
  );
}
