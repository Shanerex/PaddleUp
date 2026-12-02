import { PlayerMatchesView } from "./player-matches-view";

/** One player's scored matches, newest first (docs/design Room `playerMatches`, `playerMatchesEmpty`). */
export default async function PlayerMatchesPage({ params }: { params: Promise<{ roomId: string; poolPlayerId: string }> }) {
  const { roomId, poolPlayerId } = await params;
  return <PlayerMatchesView roomId={roomId} poolPlayerId={poolPlayerId} />;
}
