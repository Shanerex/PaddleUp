import type { AuctionLot, Room } from "../../../../api/client";
import { Icon } from "../../../../ui/Icon";
import s from "./auction.module.css";

type Block = NonNullable<Room["packLabels"]["careerStats"]>;

/**
 * The career-stats panel of the lot card (Auction A Spotlight, `lot-stats`; Explorations 3ab-3ae).
 * The server has already chosen the one format to show and dropped empty groups; every label, the
 * heading, the games-played line and the empty-state line come from the room's pack, so this file
 * names no format, group, stat or word for a game. A pack
 * without a career-stats block shows no panel.
 */
/** Fills a pack template's placeholder, such as `{format} career` or `{n} matches`. */
function fill(template: string, placeholder: string, value: string): string {
  return template.split(placeholder).join(value);
}

export function LotStats({ lot, block }: { lot: AuctionLot; block: Block | null | undefined }) {
  if (!block) return null;
  const stats = lot.stats;
  const format = stats ? block.formats.find((f) => f.id === stats.format) : undefined;
  return (
    <div className={s.statsPanel} data-testid="lot-stats">
      <div className={s.statsHead}>
        {stats ? (
          <span className={s.statsTitle} data-testid="stats-title">
            {fill(block.heading, "{format}", format?.label ?? stats.format)}
            {stats.played != null && (
              <>
                {" · "}
                <span className={s.statsPlayed}>
                  {fill(
                    stats.played === 1 ? block.played.one : block.played.other,
                    "{n}",
                    String(stats.played),
                  )}
                </span>
              </>
            )}
          </span>
        ) : (
          <span />
        )}
        <span className={s.lotBadge}>LOT {lot.no}</span>
      </div>
      {stats ? (
        stats.groups.map((g) => {
          const group = block.groups.find((x) => x.id === g.id);
          return (
            <div key={g.id} className={s.statGroup} data-testid={`stat-group-${g.id}`}>
              <span className={s.statGroupLabel}>{group?.label ?? g.id}</span>
              <div className={s.statCells}>
                {g.values.map((v) => (
                  <div key={v.id} className={s.statCell}>
                    <span className={s.statKey}>{group?.fields.find((f) => f.id === v.id)?.label ?? v.id}</span>
                    <span className={s.statVal}>{v.value}</span>
                  </div>
                ))}
              </div>
            </div>
          );
        })
      ) : (
        <div className={s.statsEmpty} data-testid="stats-empty">
          <Icon name="query_stats" size={24} className={s.statsEmptyIcon} />
          <span className={s.statsEmptyText}>{block.emptyState}</span>
        </div>
      )}
    </div>
  );
}
