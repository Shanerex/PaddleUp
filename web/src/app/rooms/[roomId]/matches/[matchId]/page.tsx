import { routeParam } from "../../../../../rooms/leaderboard";
import { MatchView } from "./match-view";

/** One scored match: who won the night and the caller's players (docs/design Room `match`). */
export default async function MatchPage({ params }: { params: Promise<{ roomId: string; matchId: string }> }) {
  const { roomId, matchId } = await params;
  return <MatchView roomId={roomId} matchId={routeParam(matchId)} />;
}
