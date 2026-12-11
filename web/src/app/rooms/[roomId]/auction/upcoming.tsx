"use client";

import type { AuctionState, RoomConfig } from "../../../../api/client";
import { upcomingGroups, upcomingInLastSet, upcomingTitle } from "../../../../auction/upcoming";
import { formatMoney } from "../../../../rooms/money";
import { roleLabel, roleSlot, tagLabel, type PackLabels } from "../../../../rooms/pool";
import { Icon } from "../../../../ui/Icon";
import { Sheet } from "../../../../ui/Sheet";
import a from "./auction.module.css";
import s from "./upcoming.module.css";

/** The Up next chip (Auction A Spotlight, chip row): every member, in the main round only. */
export function UpcomingChip({ onClick }: { onClick: () => void }) {
  return (
    <button type="button" className={a.squadChip} data-testid="upcoming-chip" onClick={onClick}>
      <Icon name="queue_play_next" size={18} />
      Up next
    </button>
  );
}

/**
 * The Up next sheet (Auction A Spotlight sheetUpcoming; Explorations 3aj, 3ak): the rest of the current
 * set, then the next set, in the order the server sent. Read-only. Role, tag and currency text come
 * from the room's pack and config. The Team Table advisor never sees this list (FR-123).
 */
export function UpcomingSheet({ state, labels, config, onClose }: { state: AuctionState; labels: PackLabels; config: RoomConfig; onClose: () => void }) {
  const title = upcomingTitle(state.upcoming.length);
  const groups = upcomingGroups(state);
  return (
    <Sheet label={title} title={title} onClose={onClose}>
      <div className={s.body} data-testid="upcoming-sheet">
        {groups.map((g, i) => (
          <div key={`${i}:${g.rows[0].no}`} className={s.group} data-testid="upcoming-group">
            <div className={s.groupHead}>
              <span className={s.groupTitle}>{g.title}</span>
              <span className={s.groupNote}>{g.note}</span>
            </div>
            {g.rows.map((p) => {
              const slot = roleSlot(labels, p.role);
              return (
                <div key={p.no} className={s.row} data-testid="upcoming-row">
                  <span className={s.no} data-testid="upcoming-no">
                    {p.no}
                  </span>
                  <span className={s.role} style={{ background: `var(--role${slot}-bg)`, color: `var(--role${slot}-ink)` }}>
                    {roleLabel(labels, p.role)}
                  </span>
                  <span className={s.who}>
                    <span className={s.name}>{p.name}</span>
                    <span className={s.tags}>{p.tags.map((t) => tagLabel(labels, t)).join(" · ")}</span>
                  </span>
                  <span className={s.base}>
                    <span className={s.baseLabel}>BASE</span>
                    <span className={s.baseValue} data-testid="upcoming-base">
                      {formatMoney(p.basePrice, config)}
                    </span>
                  </span>
                </div>
              );
            })}
          </div>
        ))}
        {upcomingInLastSet(state, groups) && (
          <div className={s.last} data-testid="upcoming-last-note">
            <Icon name="info" size={20} className={s.lastIcon} />
            <span>This is the last set of the main round. Anyone left unsold can come back in the accelerated round.</span>
          </div>
        )}
        <span className={s.foot}>Play order as it stands. A re-opened lot comes back next, ahead of this list.</span>
      </div>
    </Sheet>
  );
}
