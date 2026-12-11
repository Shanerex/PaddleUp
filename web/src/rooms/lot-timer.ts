/**
 * The one lot timer's range, in whole seconds (FR-43): the opening clock and the reset after every
 * bid. The server decides; these only bound the steppers and name the default a config without one
 * reads as.
 */
export const LOT_SECONDS_MIN = 5;
export const LOT_SECONDS_MAX = 30;
export const LOT_SECONDS_DEFAULT = 10;

/** `n` clamped into the allowed range. */
export function clampLotSeconds(n: number): number {
  return Math.max(LOT_SECONDS_MIN, Math.min(LOT_SECONDS_MAX, Math.round(n)));
}
