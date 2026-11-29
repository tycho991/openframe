import { afterEach, describe, expect, it } from "vitest";
import { i18n, t, tn } from "./i18n.svelte";

// Spec web-admin: "Language" › German numbers.
describe("numbers in texts", () => {
  afterEach(() => {
    i18n.lang = "en";
  });

  it("writes number params with the separators of the interface language", () => {
    i18n.lang = "de";
    expect(t("settings.range", { min: 5, max: 86400 })).toBe("Erlaubt: 5 bis 86.400");
    expect(tn("photos.countOne", "photos.count", 10234)).toBe("10.234 Fotos");
    i18n.lang = "en";
    expect(t("settings.range", { min: 5, max: 86400 })).toContain("86,400");
  });

  it("leaves a string param as it is", () => {
    i18n.lang = "de";
    expect(t("settings.range", { min: "5", max: "86400" })).toBe("Erlaubt: 5 bis 86400");
  });
});
