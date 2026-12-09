import { readFileSync } from "node:fs";
import { describe, expect, it } from "vitest";

// The service worker stores the icon font stylesheet only when it is a CORS answer; a plain
// stylesheet link is no-CORS, so its opaque answer is never kept and offline icons show their names.
describe("root layout", () => {
  it("asks for the icon font stylesheet with crossorigin so the service worker can keep it", () => {
    const src = readFileSync(new URL("./layout.tsx", import.meta.url), "utf8");
    const link = src.match(/<link[^>]*fonts\.googleapis\.com[^>]*\/>/)?.[0] ?? "";
    expect(link).toContain('crossOrigin="anonymous"');
  });
});
