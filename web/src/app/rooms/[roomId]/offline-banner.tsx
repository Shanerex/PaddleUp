"use client";

import { Icon } from "../../../ui/Icon";
import { savedTimeText, useSavedAt } from "../../../pwa/saved";
import r from "./room.module.css";

/**
 * The Room `offline` banner: shown while the page is drawn from what this device saved, with the
 * time of that save in the viewer's zone. `what` is what the page shows ("standings", "squads").
 */
export function OfflineBanner({ what }: { what: string }) {
  const savedAt = useSavedAt();
  if (savedAt === null) return null;
  return (
    <div className={r.banner} role="status" style={{ background: "var(--info-tint)" }} data-testid="offline-banner">
      <Icon name="cloud_off" style={{ color: "var(--info)" }} />
      <span className={r.bannerText}>
        <b>You&apos;re offline.</b>{" "}
        <span className={r.bannerSub}>
          Showing {what} saved at <span data-testid="saved-at">{savedTimeText(savedAt)}</span>.
        </span>
      </span>
    </div>
  );
}
