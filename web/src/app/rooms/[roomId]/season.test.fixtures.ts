import type { Member, Pool, Room } from "../../../api/client";

/** The stub football pack's room, for the season view tests: nothing here is a cricket term. */
export const room = {
  id: "room-1",
  state: "season_live",
  myRole: "manager",
  commissioner: { id: "u-ann", displayName: "Ann" },
  configVersion: 1,
  franchiseCount: 2,
  myFranchiseId: "fa",
  advanceTo: [],
  createdAt: "2031-01-01T00:00:00Z",
  packLabels: {
    packId: "stub-football",
    packVersion: "1",
    packName: "Stub Football",
    roles: [
      { id: "gk", label: "Goalkeeper", short: "GK" },
      { id: "def", label: "Defender", short: "DEF" },
    ],
    tags: [{ id: "foreign", label: "Foreign" }],
    restrictedCategories: [],
    stats: [],
    terminology: {},
  },
  config: {
    name: "Friends",
    purse: 100_000_000,
    currencyCode: "EUR",
    displayUnit: { label: "M", divisor: 1_000_000 },
    squadMin: 3,
    squadMax: 6,
    roleMinimums: {},
    categoryQuotas: {},
  },
} as unknown as Room;

export const members = [
  { userId: "u-ann", displayName: "Ann", avatar: "p", role: "manager", franchise: { id: "fa", ownerUserId: "u-ann", name: "Ann United", colour: "crimson", monogram: "AU" } },
  { userId: "u-bea", displayName: "Bea", avatar: "p", role: "manager", franchise: { id: "fb", ownerUserId: "u-bea", name: "Bea Rovers", colour: "sky", monogram: "BR" } },
] as unknown as Member[];

export const pool = {
  hasPool: true,
  version: 1,
  editCount: 0,
  canEdit: false,
  sets: [],
  players: [
    { id: "p1", name: "Fake 1", role: "gk", tags: [], basePrice: 1, set: "S", country: "X", origin: "source" },
    { id: "p2", name: "Fake 2", role: "def", tags: ["foreign"], basePrice: 1, set: "S", country: "X", origin: "source" },
  ],
} as unknown as Pool;

/** A room as a Commissioner without a franchise sees it. */
export const commissionerRoom = { ...room, myRole: "commissioner", myFranchiseId: null } as unknown as Room;
