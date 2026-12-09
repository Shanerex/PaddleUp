"use client";

import Link from "next/link";
import type { ReactNode } from "react";
import type { Franchise, Member, Room } from "../../../api/client";
import { HOME } from "../../../auth/redirect";
import type { ScoringRead } from "../../../rooms/use-scoring-read";
import { AppShell, shell } from "../../../ui/AppShell";
import { Button, ButtonLink } from "../../../ui/Button";
import { Icon } from "../../../ui/Icon";
import s from "./leaderboard.module.css";
import { useSavedPage } from "../../../pwa/saved";
import { OfflineBanner } from "./offline-banner";
import { RoomFrame, type RoomNav } from "./room-frame";
import r from "./room.module.css";
import { frameOf, usePoolData } from "./use-pool-data";

/** What a season view needs of the loaded room besides its own answer. */
export interface SeasonContext {
  room: Room;
  members: Member[];
  mine: Franchise | null;
  /** The franchise's manager name and whether it is the caller's, by franchise id. */
  who: (franchiseId: string) => { manager: string | null; mine: boolean };
}

/** The Room `loading` screen: pill placeholders and card blocks. */
export function SeasonSkeleton() {
  return (
    <div className={s.skeleton} aria-busy="true" data-testid="season-loading">
      <div style={{ display: "flex", gap: 8 }}>
        <span className={s.skeletonBar} style={{ width: 64 }} />
        <span className={s.skeletonBar} style={{ width: 84 }} />
        <span className={s.skeletonBar} style={{ width: 72 }} />
      </div>
      <div className={s.skeletonBlock} />
    </div>
  );
}

/**
 * The frame every season screen (standings, matches, match, breakdown) sits in: the room header
 * and rail, then the view's own read in one of its states. Loading shows Room `loading`; a read
 * that failed with nothing to show is a card with a retry, and one that failed after an earlier
 * answer is the Room `loadError` banner above what we had. A 404 says the thing is not there.
 */
export function SeasonFrame<T>({
  roomId,
  active,
  sub,
  read,
  what,
  back,
  saveable = false,
  children,
}: {
  roomId: string;
  active: RoomNav;
  /** The header's second line once the read has an answer; the room's own line until then. */
  sub?: (data: T | null) => string | undefined;
  read: ScoringRead<T>;
  /** What this view shows, for its error and not-found words: "standings", "that match". */
  what: string;
  /** Where the not-found card leads back to. */
  back: { href: string; label: string };
  /** The page is one the service worker keeps for offline (standings): it shows the offline banner. */
  saveable?: boolean;
  children: (ctx: SeasonContext, data: T) => ReactNode;
}) {
  useSavedPage(saveable);
  const { data, missing, loadFailed, load } = usePoolData(roomId);
  const f = frameOf(data);
  const room = data?.room;

  if (missing) {
    return (
      <AppShell>
        <div className={shell.centered}>
          <div className={shell.empty}>
            <h1 className={shell.emptyTitle}>Can&apos;t find that room</h1>
            <p className={shell.emptyBody}>It doesn&apos;t exist, or you&apos;re not in it.</p>
            <ButtonLink href={HOME} variant="brand" size="M48">
              Back to rooms
            </ButtonLink>
          </div>
        </div>
      </AppShell>
    );
  }

  const ctx: SeasonContext | null = data
    ? {
        room: data.room,
        members: data.members,
        mine: f.mine,
        who: (id) => {
          const m = data.members.find((x) => x.franchise?.id === id);
          return { manager: m?.displayName ?? null, mine: id === data.room.myFranchiseId };
        },
      }
    : null;

  const stale = read.error && read.data ? read.error : null;
  const body = (() => {
    if (read.missing) {
      return (
        <div className={r.card} role="alert">
          <b>Can&apos;t find {what}.</b>
          <span className={r.note}>It doesn&apos;t exist in this room.</span>
          <div>
            <ButtonLink href={back.href} variant="primary">
              {back.label}
            </ButtonLink>
          </div>
        </div>
      );
    }
    if (read.error && !read.data) {
      return (
        <div className={r.card} role="alert">
          <b>Couldn&apos;t load {what}.</b>
          <span className={r.note}>{read.error}</span>
          <div>
            <Button variant="primary" onClick={read.retry}>
              Try again
            </Button>
          </div>
        </div>
      );
    }
    if (!ctx || read.data === null) {
      return loadFailed && !ctx ? (
        <div className={r.card} role="alert">
          <b>Couldn&apos;t load the room.</b>
          <span className={r.note}>{loadFailed}</span>
          <div>
            <Button variant="primary" onClick={() => void load()}>
              Try again
            </Button>
          </div>
        </div>
      ) : (
        <SeasonSkeleton />
      );
    }
    return children(ctx, read.data);
  })();

  return (
    <RoomFrame
      roomId={roomId}
      hue={f.hue}
      roomName={room?.config.name ?? ""}
      state={room?.state}
      sub={f.sub}
      subOverride={sub?.(read.data)}
      mine={f.mine}
      loaded={!!room}
      commish={f.commish}
      pre={f.pre}
      active={active}
      banners={
        <>
          {/* "the standings" reads "standings" in the banner, as the mock words it. */}
          {saveable && <OfflineBanner what={what.replace(/^the /, "")} />}
          {stale ? (
          <div className={r.banner} role="alert" style={{ background: "var(--bad-tint)" }} data-testid="season-load-error">
            <Icon name="error" style={{ color: "var(--bad)" }} />
            <span className={r.bannerText}>
              <b>Couldn&apos;t refresh {what}.</b> <span className={r.bannerSub}>Showing what we had. {stale}</span>
            </span>
            <Button size="S" variant="outline" onClick={read.retry}>
              Retry
            </Button>
          </div>
          ) : null}
        </>
      }
    >
      <div className={s.page}>{body}</div>
    </RoomFrame>
  );
}

/** "← Room" style back link used at the top of the detail screens. */
export function SeasonBack({ href, children }: { href: string; children: ReactNode }) {
  return (
    <Link href={href} className={s.back}>
      <Icon name="arrow_back" size={20} />
      {children}
    </Link>
  );
}
