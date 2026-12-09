import { readFileSync } from "node:fs";
import { describe, expect, it } from "vitest";

// The static offline page cannot import the app's tokens, so it repeats the ones it uses
// (docs/design/README.md): this keeps the copy from drifting from the dark theme.
const HTML = readFileSync(new URL("../../public/offline.html", import.meta.url), "utf8");
const dark = HTML.slice(HTML.indexOf("prefers-color-scheme: dark"));

describe("offline.html tokens", () => {
  it("has the brand colour for both themes", () => {
    expect(HTML).toContain("--brand: oklch(0.62 0.19 38)");
    expect(dark).toContain("--brand: oklch(0.66 0.18 38)");
  });

  it("takes the button text colour from a token, not a literal in the rule", () => {
    const button = HTML.match(/button \{[^}]*\}/)?.[0] ?? "";
    expect(button).toContain("color: var(--on-brand)");
    expect(button).not.toMatch(/#[0-9a-f]{3,8}/i);
  });
});
