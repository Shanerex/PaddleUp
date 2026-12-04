"use client";

import Link from "next/link";
import { getResult, type MatchView as Match } from "../../../../../api/client";
import { formatPoints, matchName, signedPoints, sourceText, whenText } from "../../../../../rooms/leaderboard";
import { useScoringRead } from "../../../../../rooms/use-scoring-read";
import { Icon } from "../../../../../ui/Icon";
import { Monogram } from "../../../../../ui/kit";
import s from "../../leaderboard.module.css";
import { RoleTag } from "../../role-tag";
import { SeasonBack, SeasonFrame } from "../../season-frame";

/**
 * One scored match (docs/design Room `match`): every franchise's points best first with how many
 * of its players scored, and, for a caller with a franchise, their own players with points, each
 * leading to the line-by-line breakdown. A match with no stored points shows a note instead.
 */
export function MatchView({ roomId, matchId }: { roomId: string; matchId: string }) {
  const read = useScoringRead<Match>(`${roomId}:match:${matchId}`, () => getResult(roomId, matchId));
  return (
    <SeasonFrame
      roomId={roomId}
      active="matches"
      read={read}
      what="that match"
      back={{ href: `/rooms/${roomId}/matches`, label: "Back to matches" }}
      sub={(d) => (d ? `Match ${d.match.n}` : "Matches")}
    >
      {(ctx, view) => {
        const mineTotal = view.mine.reduce((sum, p) => sum + p.points, 0);
        return (
          <>
            <SeasonBack href={`/rooms/${roomId}/matches`}>Matches</SeasonBack>
            <div style={{ display: "flex", flexDirection: "column", gap: 4 }}>
              <h2 className={s.title}>{matchName(view.match)}</h2>
              <span className={s.sub}>
                {view.match.label ? `Match ${view.match.n} · ` : ""}
                {whenText(view.match.startsAt)} · {sourceText(view.match.chip)}
              </span>
            </div>
            {view.franchises.length === 0 ? (
              <div className={s.card}>
                <div className={s.cardLabel} data-testid="match-none">
                  No points recorded for this match.
                </div>
              </div>
            ) : (
              <div className={s.cols}>
                <div className={`${s.card} ${s.col}`} data-testid="match-franchises">
                  <div className={s.cardLabel}>WHO WON THE NIGHT</div>
                  {view.franchises.map((f) => (
                    <div
                      key={f.franchiseId}
                      className={s.winRow}
                      style={f.mine ? { background: "var(--team-tint)" } : undefined}
                      data-testid="match-franchise"
                      data-franchise={f.franchiseId}
                      data-rank={f.rank}
                    >
                      <Monogram text={f.shortName} colour={f.colour} size={28} />
                      <span className={s.winName}>{f.name}</span>
                      <span className={s.winCount} data-testid="scorers">
                        {f.scorers} scored
                      </span>
                      <span className={`${s.winPts} num`} data-testid="points">
                        {formatPoints(f.points)}
                      </span>
                    </div>
                  ))}
                </div>
                {ctx.room.myFranchiseId && (
                  <div className={`${s.card} ${s.col}`} data-testid="match-mine">
                    <div className={s.cardLabel}>
                      YOUR PLAYERS · <span className="num">{signedPoints(mineTotal)}</span>
                    </div>
                    {view.mine.length === 0 && <div className={s.none}>None of your players have points in this match.</div>}
                    {view.mine.map((p) => (
                      <Link
                        key={p.poolPlayerId}
                        href={`/rooms/${roomId}/matches/${encodeURIComponent(matchId)}/players/${encodeURIComponent(p.poolPlayerId)}`}
                        className={s.playerRow}
                        data-testid="mine-player"
                      >
                        <RoleTag labels={ctx.room.packLabels} role={p.role} />
                        <span className={s.playerText}>
                          <span className={s.playerName}>{p.name}</span>
                        </span>
                        <span className={`${s.playerPts} num`}>{signedPoints(p.points)}</span>
                        <Icon name="chevron_right" size={20} className={s.chevron} />
                      </Link>
                    ))}
                  </div>
                )}
              </div>
            )}
          </>
        );
      }}
    </SeasonFrame>
  );
}
