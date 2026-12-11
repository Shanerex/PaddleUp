import { pageClock } from "../auction/clock";
import type { components } from "./generated";
import { clearSavedData, currentLoad, noteRead, readStarted, SAVED_HEADER } from "../pwa/saved";

export type Profile = components["schemas"]["ProfileDto"];
export type ProfileUpdate = components["schemas"]["UpdateProfileRequest"];
export type AvatarPresets = components["schemas"]["AvatarPresetsDto"];

export type Room = components["schemas"]["RoomDto"];
export type RoomSummary = components["schemas"]["RoomSummaryDto"];
export type RoomConfig = components["schemas"]["RoomConfigDto"];
export type RoomState = Room["state"];
export type DisplayUnit = components["schemas"]["DisplayUnit"];
export type PackRole = components["schemas"]["RoleDto"];
export type PackStat = components["schemas"]["StatDto"];
export type PackChoice = components["schemas"]["PackChoiceDto"];
export type CreateRoom = components["schemas"]["CreateRoomRequest"];
export type Invite = components["schemas"]["InviteDto"];
export type Member = components["schemas"]["MemberDto"];
export type Franchise = components["schemas"]["FranchiseDto"];
export type FranchiseInput = components["schemas"]["FranchiseRequest"];
export type Transition = components["schemas"]["TransitionDto"];
export type Handover = components["schemas"]["HandoverDto"];
export type JoinPreview = components["schemas"]["JoinPreviewDto"];
export type JoinResult = components["schemas"]["JoinResultDto"];
export type Pool = components["schemas"]["PoolDto"];
export type PoolPlayer = components["schemas"]["PoolPlayerDto"];
export type PoolSet = components["schemas"]["PoolSetDto"];
export type PoolPlayerInput = components["schemas"]["PoolPlayerRequest"];
export type DatasetPack = components["schemas"]["DatasetPackDto"];
export type DatasetSummary = components["schemas"]["DatasetSummaryDto"];
export type ImportReport = components["schemas"]["ImportReportDto"];
export type AuctionState = components["schemas"]["AuctionStateDto"];
export type Retention = components["schemas"]["RetentionDto"];
export type RetentionSummary = components["schemas"]["RetentionSummary"];
export type RetentionPlayer = components["schemas"]["RetentionPlayer"];
export type RtmOffer = components["schemas"]["RtmDto"];
export type PreviousSquads = components["schemas"]["PreviousSquadsDto"];
export type PreviousPlayer = components["schemas"]["PreviousPlayer"];
export type RtmAction = "invoke" | "pass" | "raise" | "hold" | "match" | "decline";
export type BidLock = components["schemas"]["BidLockDto"];
export type AuctionLot = components["schemas"]["LotDto"];
export type AuctionStanding = components["schemas"]["StandingDto"];
export type Presence = components["schemas"]["PresenceDto"];
export type IntentResult = components["schemas"]["IntentResultDto"];
export type BidInput = components["schemas"]["BidRequest"];
export type Ticket = components["schemas"]["TicketDto"];
export type AuditPage = components["schemas"]["AuditDto"];
export type AuditEntry = components["schemas"]["AuditEntryDto"];
export type PickCount = components["schemas"]["PickCountDto"];
export type AuctionSummary = components["schemas"]["SummaryDto"];
export type SummaryFranchise = components["schemas"]["SummaryFranchiseDto"];
export type RoleNeed = components["schemas"]["RoleNeedDto"];
export type FixOption = components["schemas"]["FixOptionDto"];
export type StatMatch = components["schemas"]["StatMatchDto"];
export type StatMatchPlayer = components["schemas"]["StatMatchPlayerDto"];
export type MatchPlayers = components["schemas"]["MatchPlayersDto"];
export type StatSheet = components["schemas"]["StatSheetViewDto"];
export type SheetField = components["schemas"]["SheetFieldDto"];
/** One refused field in a 422 `invalid_stat_sheet` body (error bodies are not in the OpenAPI schema). */
export type SheetFieldError = { stat: string; eventType: string; min?: number | null; max?: number | null; reason: string };
export type SheetResult = components["schemas"]["SheetResultDto"];
export type StatOwner = components["schemas"]["OwnerDto"];
export type Standings = components["schemas"]["StandingsDto"];
export type StandingRow = components["schemas"]["StandingRowDto"];
export type ScoredMatch = components["schemas"]["ScoredMatchDto"];
export type MatchRef = components["schemas"]["MatchRefDto"];
export type MatchView = components["schemas"]["MatchViewDto"];
export type MatchFranchise = components["schemas"]["MatchFranchiseDto"];
export type MatchPlayerPoints = components["schemas"]["MatchPlayerPointsDto"];
export type PlayerSeason = components["schemas"]["PlayerSeasonDto"];
export type PlayerRef = components["schemas"]["PlayerRefDto"];
export type PlayerMatches = components["schemas"]["PlayerMatchesDto"];
export type PlayerMatchRow = components["schemas"]["PlayerMatchRowDto"];
export type Breakdown = components["schemas"]["BreakdownDto"];
export type PointsLine = components["schemas"]["PointsLineDto"];
/** What a Commissioner control can be: the server's action names. */
export type ControlAction =
  | "pause"
  | "resume"
  | "skip"
  | "reopen"
  | "adjourn"
  | "change_time"
  | "resume_now"
  | "start_now"
  | "open_round"
  | "end_auction"
  | "end_round"
  | "close_retention"
  | "lot_timer";

/** One logged auction event as the socket and the log deliver it. */
export type AuctionEvent = {
  seq: number;
  at: string;
  kind: string;
  franchiseId?: string;
  lot?: number;
  payload: Record<string, unknown>;
  serverNow?: string;
};

/** One page of the event log. */
export type EventsPage = components["schemas"]["EventsDto"];

/** A non-2xx answer from the server. */
export class ApiError extends Error {
  constructor(
    readonly status: number,
    readonly body: unknown,
    /** Seconds from a Retry-After header (429), when the server sent one. */
    readonly retryAfter: number | null = null,
  ) {
    super(`Request failed with status ${status}`);
  }
}

/**
 * `live`: the answer must be the server's own. One the service worker served from what this device
 * saved is refused (a 503), so a live feed never installs a stale state or feeds a stale clock.
 */
async function request(
  path: string,
  init: RequestInit = {},
  opts: { live?: boolean; onRead?: (headers: Headers) => void } = {},
): Promise<Response> {
  const load = currentLoad();
  const isRead = !init.method || init.method === "GET";
  const order = isRead ? readStarted(path) : 0;
  // A FormData body sets its own multipart Content-Type (with the boundary).
  const headers = init.body && !(init.body instanceof FormData) ? { "Content-Type": "application/json" } : undefined;
  const sentAt = performance.now();
  const response = await fetch(path, { credentials: "same-origin", headers, ...init });
  // The Date header is the server's clock to the second: enough for a preview, never for a bid.
  // A copy the service worker saved has the Date of the day it was fetched and no round trip: it
  // says nothing about the server's clock now.
  const saved = !!response.headers?.get?.(SAVED_HEADER);
  if (opts.live && saved) throw new ApiError(503, null);
  const date = saved ? NaN : Date.parse(response.headers?.get?.("Date") ?? "");
  if (Number.isFinite(date)) pageClock.observe(date + 500, sentAt, performance.now());
  // A read the service worker answered from what this device saved says so in a header.
  // `onRead`: the caller notes it, once it knows the answer is what the page shows.
  if (isRead) {
    if (opts.onRead) opts.onRead(response.headers);
    else noteRead(response.headers, path, load, order);
  }
  if (!response.ok) {
    const retry = Number(response.headers?.get?.("Retry-After"));
    throw new ApiError(
      response.status,
      await response.json().catch(() => null),
      Number.isFinite(retry) && retry > 0 ? retry : null,
    );
  }
  return response;
}

function send(method: string, path: string, body?: unknown): Promise<Response> {
  return request(path, { method, body: body === undefined ? undefined : JSON.stringify(body) });
}

/** The signed-in profile, or null when there is no valid session. */
export async function getMe(): Promise<Profile | null> {
  try {
    return (await request("/api/me")).json();
  } catch (e) {
    if (e instanceof ApiError && e.status === 401) {
      // The session has ended, however it ended: nothing saved for it may be shown to the next one.
      await clearSavedData();
      return null;
    }
    throw e;
  }
}

export async function updateProfile(update: ProfileUpdate): Promise<Profile> {
  return (await send("PATCH", "/api/me", update)).json();
}

export async function getAvatars(): Promise<AvatarPresets> {
  return (await request("/api/avatars")).json();
}

export async function startEmail(email: string): Promise<void> {
  await send("POST", "/api/auth/email/start", { email });
}

export async function verifyCode(email: string, code: string): Promise<Profile> {
  const profile = await (await send("POST", "/api/auth/email/verify", { email, code })).json();
  // A new session starts clean: what an earlier one saved on this device is not shown to it.
  await clearSavedData();
  return profile;
}

export async function verifyLink(token: string): Promise<Profile> {
  const profile = await (await send("POST", "/api/auth/email/verify", { token })).json();
  await clearSavedData();
  return profile;
}

export async function signOut(): Promise<void> {
  // First, so the next person on this device never sees the saved standings and squads.
  await clearSavedData();
  try {
    await send("POST", "/api/auth/sign-out");
  } finally {
    // Again: a read that was in flight, or a page that saved itself, during the request is not kept.
    await clearSavedData();
  }
}

/** Where the Google button points; the server handles the whole OAuth flow. */
export const GOOGLE_SIGN_IN_URL = "/api/oauth2/authorization/google";

const room = (id: string) => `/api/rooms/${encodeURIComponent(id)}`;

/** The caller's rooms for the home hub, most recently changed first. */
export async function listMyRooms(): Promise<RoomSummary[]> {
  return (await request("/api/rooms")).json();
}

/** The packs a new room can start from, each with its presets. */
export async function listPacks(): Promise<PackChoice[]> {
  return (await request("/api/rooms/packs")).json();
}

export async function createRoom(input: CreateRoom): Promise<Room> {
  return (await send("POST", "/api/rooms", input)).json();
}

export async function getRoom(id: string): Promise<Room> {
  return (await request(room(id))).json();
}

/** Saves the whole config. `version` is the config version the editor started from. */
export async function saveConfig(id: string, version: number, config: RoomConfig): Promise<Room> {
  return (await send("PUT", `${room(id)}/config`, { version, config })).json();
}

/** The active invite, or null when there is none (never issued, revoked or expired). */
export async function getInvite(id: string): Promise<Invite | null> {
  try {
    return await (await request(`${room(id)}/invite`)).json();
  } catch (e) {
    if (e instanceof ApiError && e.status === 404) return null;
    throw e;
  }
}

/** Issues a new code; an active one is replaced. */
export async function issueInvite(id: string): Promise<Invite> {
  return (await send("POST", `${room(id)}/invite`, {})).json();
}

export async function revokeInvite(id: string): Promise<void> {
  await send("DELETE", `${room(id)}/invite`);
}

export async function getMembers(id: string): Promise<Member[]> {
  return (await request(`${room(id)}/members`)).json();
}

/** The Commissioner's own franchise. */
export async function createOwnFranchise(id: string, input: FranchiseInput): Promise<Franchise> {
  return (await send("POST", `${room(id)}/franchises`, input)).json();
}

export async function editFranchise(
  id: string,
  franchiseId: string,
  input: FranchiseInput,
): Promise<Franchise> {
  return (await send("PATCH", `${room(id)}/franchises/${encodeURIComponent(franchiseId)}`, input)).json();
}

/** Removes a manager; answers with the members who remain. */
export async function removeFranchise(id: string, franchiseId: string): Promise<Member[]> {
  return (await send("DELETE", `${room(id)}/franchises/${encodeURIComponent(franchiseId)}`)).json();
}

export async function handOver(id: string, franchiseId: string): Promise<Handover> {
  return (await send("POST", `${room(id)}/commissioner`, { franchiseId })).json();
}

export async function advanceRoom(id: string, to: RoomState): Promise<Transition> {
  return (await send("POST", `${room(id)}/transitions`, { to })).json();
}

export async function getTransitions(id: string): Promise<Transition[]> {
  return (await request(`${room(id)}/transitions`)).json();
}

export async function previewJoin(code: string): Promise<JoinPreview> {
  return (await send("POST", "/api/join/preview", { code })).json();
}

export async function joinRoom(code: string, franchise: FranchiseInput): Promise<JoinResult> {
  return (await send("POST", "/api/join", { code, franchise })).json();
}

/** A room's player pool. `hasPool` is false until the room has a copy of the season data. */
export async function getPool(id: string): Promise<Pool> {
  return (await request(`${room(id)}/pool`)).json();
}

export async function addPoolPlayer(id: string, input: PoolPlayerInput): Promise<Pool> {
  return (await send("POST", `${room(id)}/pool/players`, input)).json();
}

export async function editPoolPlayer(id: string, playerId: string, input: PoolPlayerInput): Promise<Pool> {
  return (await send("PUT", `${room(id)}/pool/players/${encodeURIComponent(playerId)}`, input)).json();
}

export async function removePoolPlayer(id: string, playerId: string, version: number): Promise<Pool> {
  return (await send("DELETE", `${room(id)}/pool/players/${encodeURIComponent(playerId)}?version=${version}`)).json();
}

/** Replaces the pool and set order with the latest season data. Version 0 when the room has no copy. */
export async function resetPool(id: string, version: number): Promise<Pool> {
  return (await send("POST", `${room(id)}/pool/reset`, { version })).json();
}

/** Saves the whole set order; `version` is the pool version the screen read. */
export async function saveSetOrder(id: string, version: number, order: string[]): Promise<Pool> {
  return (await send("PUT", `${room(id)}/pool/sets`, { version, order })).json();
}

/** Packs an app admin can import season data for (403 when the caller is not an admin). */
export async function listDatasetPacks(): Promise<DatasetPack[]> {
  return (await request("/api/admin/datasets/packs")).json();
}

/** Every season data version of a pack, newest first. */
export async function listDatasets(packId: string): Promise<DatasetSummary[]> {
  return (await request(`/api/admin/datasets?packId=${encodeURIComponent(packId)}`)).json();
}

/**
 * Imports a CSV or JSON file. Resolves with the report when a version was made; a file with no
 * valid row rejects with an ApiError (422) whose body carries `report`.
 */
export async function importDataset(packId: string, file: File): Promise<ImportReport> {
  const form = new FormData();
  form.append("packId", packId);
  form.append("file", file);
  return (await request("/api/admin/datasets", { method: "POST", body: form })).json();
}

/** The auction's full state; rejects with a 404 `no_auction` until one is scheduled. */
export async function getAuction(id: string, mode?: "live" | "poll", onHeaders?: (headers: Headers) => void): Promise<AuctionState> {
  // "poll": the answer's headers go to `onHeaders`, not the saved-at tracker, so the caller can
  // count the answer only while it is what the page shows.
  const opts = mode === "poll" ? { onRead: (h: Headers) => onHeaders?.(h) } : { live: mode === "live" };
  return (await request(auctionPath(id), {}, opts)).json();
}

/** The read key (and url) of a room's auction state. */
export function auctionPath(id: string): string {
  return `${room(id)}/auction`;
}

/**
 * Sets or moves the auction start. `startsAt` is one UTC instant (ISO 8601). The server answers a
 * past time with a 400 whose body names the field `startsAt`, a pool refusal with a 409
 * `not_ready` and a reason message, a live or ended auction with a 409, a non-Commissioner with a 403.
 * A Continue schedule (`mode: "continue"`) also sends the UTC `retentionCloseAt`: a close not before the
 * start is a 400 naming that field, and no previous squad is a 409 `no_previous_squad`.
 */
export async function scheduleAuction(
  id: string,
  startsAt: string,
  options: { mode?: "fresh" | "continue"; retentionCloseAt?: string } = {},
): Promise<AuctionState> {
  return (await send("PUT", `${room(id)}/auction/schedule`, { startsAt, ...options })).json();
}

/** A bid intent. The server decides: a rule rejection is a 200 with `outcome: "rejected"` and a reason. */
export async function bid(id: string, input: BidInput): Promise<IntentResult> {
  return (await send("POST", `${room(id)}/auction/bids`, input)).json();
}

/** Marks the caller's franchise ready (or not) in the lobby; answers with the lobby presence. */
export async function setReady(id: string, ready: boolean): Promise<Presence> {
  return (await send("PUT", `${room(id)}/auction/ready`, { ready })).json();
}

/**
 * A Commissioner control. The server answers 200 with `accepted` or a `rejected` reason (nothing
 * changed), 403 for a manager and 409 when the auction cannot take it. `intentId` makes a resend safe.
 */
export async function sendControl(
  id: string,
  action: ControlAction,
  extra: { lot?: number; reason?: string; resumeAt?: string; seconds?: number } = {},
  intentId: string = crypto.randomUUID(),
): Promise<IntentResult> {
  return (await send("POST", `${room(id)}/auction/controls`, { intentId, action, ...extra })).json();
}

/** Every franchise's previous squad (Commissioner only). */
export async function getPreviousSquads(id: string): Promise<PreviousSquads> {
  return (await request(`${room(id)}/previous-squads`)).json();
}

/**
 * Replaces one franchise's previous squad, in pick order. `customCost` is required per player when the
 * room prices retentions by hand. A locked room (the auction is scheduled) is a 409 `room_locked`, a
 * player already held by another franchise a 409 `duplicate`.
 */
export async function savePreviousSquad(
  id: string,
  franchiseId: string,
  players: { playerId: string; customCost?: number | null }[],
): Promise<PreviousSquads> {
  return (await send("PUT", `${room(id)}/previous-squads/${encodeURIComponent(franchiseId)}`, { players })).json();
}

/**
 * My retention picks (pool player ids, in pick order), replacing the ones I saved before. A refusal is a
 * 200 `rejected` with a reason: not_own_player, retention_limit, tag_limit, duplicate_pick, no_cost, purse,
 * no_previous_squad or retention_closed.
 */
export async function sendRetention(id: string, players: string[], intentId: string = crypto.randomUUID()): Promise<IntentResult> {
  return (await send("PUT", `${room(id)}/auction/retention`, { intentId, players })).json();
}

/** A right-to-match decision on the open lot. `amount` is the raise, and only a raise has one. */
export async function sendRtm(
  id: string,
  lot: number,
  action: RtmAction,
  amount?: number,
  intentId: string = crypto.randomUUID(),
): Promise<IntentResult> {
  return (await send("POST", `${room(id)}/auction/rtm`, { intentId, lot, action, ...(amount === undefined ? {} : { amount }) })).json();
}

/** My accelerated-round picks (unsold lot numbers), replacing the ones I sent before. */
export async function sendPicks(id: string, lots: number[], intentId: string = crypto.randomUUID()): Promise<IntentResult> {
  return (await send("PUT", `${room(id)}/auction/picks`, { intentId, lots })).json();
}

/** The summary of an ended auction (409 `not_ended` before it ends): every franchise's squad, spend, purse and flags. */
export async function getSummary(id: string): Promise<AuctionSummary> {
  return (await request(`${room(id)}/auction/summary`)).json();
}

/**
 * The Commissioner assigns an unsold lot to a flagged franchise at its base price. The answer is
 * `accepted` or `rejected` with a reason; 403 for a manager, 409 before the auction has ended.
 */
export async function assignFlag(id: string, franchiseId: string, lot: number, intentId: string = crypto.randomUUID()): Promise<IntentResult> {
  return (await send("POST", `${room(id)}/auction/summary/assignments`, { intentId, franchiseId, lot })).json();
}

/** The Commissioner waives a flagged franchise's minimum, with the reason every manager can read. */
export async function waiveFlag(id: string, franchiseId: string, reason: string, intentId: string = crypto.randomUUID()): Promise<IntentResult> {
  return (await send("POST", `${room(id)}/auction/summary/waivers`, { intentId, franchiseId, reason })).json();
}

/** One page of the audit log, oldest first; pass the previous page's `lastSeq` as `after`. */
export async function getAudit(id: string, kind: string = "all", after = 0, limit?: number): Promise<AuditPage> {
  const query = new URLSearchParams({ kind, after: String(after), ...(limit ? { limit: String(limit) } : {}) });
  return (await request(`${room(id)}/auction/audit?${query}`)).json();
}

/** One page of the event log, oldest first; pass the previous page's `lastSeq` as `after` while `more` is true. */
export async function getEvents(id: string, after = 0, limit?: number): Promise<EventsPage> {
  const query = new URLSearchParams({ after: String(after), ...(limit ? { limit: String(limit) } : {}) });
  return (await request(`${room(id)}/auction/events?${query}`)).json();
}

/** A single-use ticket for the auction socket. */
export async function getTicket(id: string): Promise<Ticket> {
  return (await send("POST", `${room(id)}/auction/ticket`)).json();
}

const statEntry = (id: string) => `${room(id)}/stat-entry`;
const statPlayer = (id: string, matchId: string, playerId: string) =>
  `${statEntry(id)}/matches/${encodeURIComponent(matchId)}/players/${encodeURIComponent(playerId)}`;

/** The room's dataset matches in play order with their source chip. Commissioner only. */
export async function getStatMatches(id: string): Promise<StatMatch[]> {
  return (await request(`${statEntry(id)}/matches`)).json();
}

/** The whole pool for one match, players with a value first. 409 `match_not_started` for an upcoming match. */
export async function getStatMatchPlayers(id: string, matchId: string): Promise<MatchPlayers> {
  return (await request(`${statEntry(id)}/matches/${encodeURIComponent(matchId)}/players`)).json();
}

/** One player's sheet with the provider and manual value of every field. */
export async function getStatSheet(id: string, matchId: string, playerId: string): Promise<StatSheet> {
  return (await request(statPlayer(id, matchId, playerId))).json();
}

/**
 * Saves the filled fields (blank fields are left out by the caller). A refused sheet is a 422
 * whose body names every bad field and writes nothing; points recompute in the same request.
 */
export async function saveStatSheet(
  id: string,
  matchId: string,
  playerId: string,
  fields: { stat: string; eventType: string; value: number }[],
): Promise<SheetResult> {
  return (await send("PUT", statPlayer(id, matchId, playerId), { fields })).json();
}

/** Removes the manual value of each named field and recomputes. */
export async function clearStatFields(
  id: string,
  matchId: string,
  playerId: string,
  fields: { stat: string; eventType: string }[],
): Promise<SheetResult> {
  return (await send("POST", `${statPlayer(id, matchId, playerId)}/clear`, { fields })).json();
}

const scoring = (id: string) => `${room(id)}/scoring`;

/** Every franchise ranked by season total, with last, trend and movement. Any member reads. */
export async function getStandings(id: string): Promise<Standings> {
  return (await request(`${scoring(id)}/standings`)).json();
}

/** The scored matches, newest first, with the caller's points and rank in each. */
export async function getResults(id: string): Promise<ScoredMatch[]> {
  return (await request(`${scoring(id)}/results`)).json();
}

/** One match: every franchise's points best first, and the caller's players. 404 `unknown_match`. */
export async function getResult(id: string, matchId: string): Promise<MatchView> {
  return (await request(`${scoring(id)}/results/${encodeURIComponent(matchId)}`)).json();
}

/** Season points of every player with a stored row (the squad screen's PTS). */
export async function getPlayerSeason(id: string): Promise<PlayerSeason[]> {
  return (await request(`${scoring(id)}/players`)).json();
}

/** One player's scored matches, newest first, with the season total. 404 `unknown_player`. */
export async function getPlayerMatches(id: string, playerId: string): Promise<PlayerMatches> {
  return (await request(`${scoring(id)}/players/${encodeURIComponent(playerId)}/matches`)).json();
}

/** One player in one match, rule line by rule line. `total` is null when no points are stored. */
export async function getBreakdown(id: string, matchId: string, playerId: string): Promise<Breakdown> {
  return (await request(`${scoring(id)}/results/${encodeURIComponent(matchId)}/players/${encodeURIComponent(playerId)}`)).json();
}
