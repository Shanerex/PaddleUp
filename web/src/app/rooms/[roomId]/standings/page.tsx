import { StandingsView } from "./standings-view";

/** The franchise standings (docs/design Room `standings`). */
export default async function StandingsPage({ params }: { params: Promise<{ roomId: string }> }) {
  const { roomId } = await params;
  return <StandingsView roomId={roomId} />;
}
