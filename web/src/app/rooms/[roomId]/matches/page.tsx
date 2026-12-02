import { MatchesView } from "./matches-view";

/** The scored matches, newest first (docs/design Room `matches`, `matchesEmpty`). */
export default async function MatchesPage({ params }: { params: Promise<{ roomId: string }> }) {
  const { roomId } = await params;
  return <MatchesView roomId={roomId} />;
}
