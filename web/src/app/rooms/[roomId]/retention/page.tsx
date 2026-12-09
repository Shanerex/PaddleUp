import { RetentionView } from "./retention-view";

/** The retention window: a manager's picks, the Commissioner's table (docs/design Room `retention*`, `poolShortWarning`). */
export default async function RetentionPage({ params }: { params: Promise<{ roomId: string }> }) {
  const { roomId } = await params;
  return <RetentionView roomId={roomId} />;
}
