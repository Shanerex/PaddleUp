import { SquadsView } from "./squads-view";

/**
 * Every franchise's squad (docs/design Room `squadLive`, `squadEmpty`). `?franchise=<id>` opens on
 * that franchise, which is how a standings row leads here.
 */
export default async function SquadsPage({
  params,
  searchParams,
}: {
  params: Promise<{ roomId: string }>;
  searchParams: Promise<{ franchise?: string | string[] }>;
}) {
  const { roomId } = await params;
  const { franchise } = await searchParams;
  return <SquadsView roomId={roomId} initialFranchise={typeof franchise === "string" ? franchise : null} />;
}
