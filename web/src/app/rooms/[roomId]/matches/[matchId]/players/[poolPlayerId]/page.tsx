import { routeParam } from "../../../../../../../rooms/leaderboard";
import { BreakdownView } from "./breakdown-view";

/** One player's points in one match, rule by rule (docs/design Room `breakdown`). */
export default async function BreakdownPage({ params }: { params: Promise<{ roomId: string; matchId: string; poolPlayerId: string }> }) {
  const { roomId, matchId, poolPlayerId } = await params;
  return <BreakdownView roomId={roomId} matchId={routeParam(matchId)} poolPlayerId={poolPlayerId} />;
}
