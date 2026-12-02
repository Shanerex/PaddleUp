import type { Room } from "../../../api/client";
import { roleShort } from "../../../rooms/format";
import { roleSlot } from "../../../rooms/pool";
import s from "./leaderboard.module.css";

/** A player's role chip: the pack's short word in the colour slot the pack gives that role. */
export function RoleTag({ labels, role, large = false }: { labels: Room["packLabels"]; role: string; large?: boolean }) {
  const slot = roleSlot(labels, role);
  return (
    <span
      className={large ? s.who2Role : s.role}
      style={{ background: `var(--role${slot}-bg)`, color: `var(--role${slot}-ink)` }}
      title={labels.roles.find((r) => r.id === role)?.label}
    >
      {roleShort(labels.roles, role)}
    </span>
  );
}
