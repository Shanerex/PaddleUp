import { PreviousSquadsView } from "./previous-squads-view";

/** The Commissioner's previous squads and cost mode (docs/design Room `prevSquads`, `prevSquadsCustomCost`). */
export default async function PreviousSquadsPage({ params }: { params: Promise<{ roomId: string }> }) {
  const { roomId } = await params;
  return <PreviousSquadsView roomId={roomId} />;
}
