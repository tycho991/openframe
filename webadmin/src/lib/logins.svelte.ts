import { SvelteMap } from "svelte/reactivity";
import type { SourceLoginState, SourceSettings } from "./api/client";
import { pollLogin, type LoginOutcome } from "./sources";

/** How a login ended, also with an error of the frame's answer. */
export type LoginEnd = LoginOutcome | { state: "error"; error: unknown };

/** A change of a source that the frame refused with `account_login_required`: the widening fields and the change. */
export interface RefusedChange {
  fields: string[];
  patch: Partial<SourceSettings>;
}

type Ask = (flowId: string) => Promise<SourceLoginState>;
type Started = { flowId: string; loginUrl: string };

/** A login that waits for the user's approval; [end] is set once, when the frame reports how it ended. */
class Login {
  end = $state.raw<LoginEnd | null>(null);
  readonly loginUrl: string;
  readonly stop: () => void;

  constructor(ask: Ask, started: Started) {
    this.loginUrl = started.loginUrl;
    this.stop = pollLogin(
      ask,
      started.flowId,
      (outcome) => (this.end = outcome),
      (error) => (this.end = { state: "error", error }),
    );
  }
}

/** The login of a new account, with the address as typed. */
class AccountLogin extends Login {
  constructor(
    ask: Ask,
    started: Started,
    readonly serverUrl: string,
  ) {
    super(ask, started);
  }
}

/** The confirmation login of a source, with the change it is for. */
class ConfirmationLogin extends Login {
  refused = $state.raw<RefusedChange | null>(null);

  constructor(ask: Ask, started: Started, refused: RefusedChange | null) {
    super(ask, started);
    this.refused = refused;
  }
}

/**
 * The account logins that run (spec web-admin, "Account login goes on"; design decision 2 of `webadmin-review-fixes-2`).
 * They live here and not in the sources' components, so that they go on while another section is open: the frame gives
 * the result of a login once, so no answer may be lost. The component takes the result and ends the login here.
 */
class Logins {
  account = $state.raw<AccountLogin | null>(null);
  /** By the source's ID. */
  readonly confirmations = new SvelteMap<string, ConfirmationLogin>();

  startAccount(ask: Ask, started: Started, serverUrl: string): void {
    this.endAccount();
    this.account = new AccountLogin(ask, started, serverUrl);
  }

  endAccount(): void {
    this.account?.stop();
    this.account = null;
  }

  startConfirmation(sourceId: string, ask: Ask, started: Started, refused: RefusedChange | null): void {
    this.endConfirmation(sourceId);
    this.confirmations.set(sourceId, new ConfirmationLogin(ask, started, refused));
  }

  endConfirmation(sourceId: string): void {
    this.confirmations.get(sourceId)?.stop();
    this.confirmations.delete(sourceId);
  }

  /** All logins end, for example when the pairing is lost. */
  clear(): void {
    this.endAccount();
    for (const id of [...this.confirmations.keys()]) this.endConfirmation(id);
  }
}

export const logins = new Logins();
