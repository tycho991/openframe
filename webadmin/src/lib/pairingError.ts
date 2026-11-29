import { ApiError } from "./api/client";
import { t } from "./i18n/i18n.svelte";
import { errorText } from "./i18n/errors";
import { formatRemaining } from "./pairingLink";

/**
 * The text of the pairing dialog for a failed pairing by code. Only `locked` names a waiting time, from the frame's
 * `Retry-After` as minutes and seconds (spec web-admin, "Pairing in the interface" › Locked for longer). `code_paused` lasts up to a day and names the QR code instead.
 */
export function pairingErrorText(e: unknown): string {
  if (!(e instanceof ApiError)) return t("pair.network");
  switch (e.code) {
    case "invalid_code":
      return t("pair.invalid");
    case "expired_code":
      return t("pair.expired");
    case "locked":
      // The lockout grows up to an hour; the frame's Retry-After says how long, its message is not read.
      return t("pair.locked", { time: formatRemaining((e.retryAfter ?? 60) * 1000) });
    case "code_paused":
      return t("error.code_paused");
    case "network":
      return t("pair.network");
    default:
      return errorText(e);
  }
}
