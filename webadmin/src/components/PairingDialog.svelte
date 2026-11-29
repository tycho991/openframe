<script lang="ts">
  import { LIMITS } from "../lib/limits";
  import { t } from "../lib/i18n/i18n.svelte";
  import { pairingErrorText } from "../lib/pairingError";
  import { api, session } from "../lib/session.svelte";

  let code = $state("");
  let deviceName = $state("");
  let busy = $state(false);
  let message = $state<string | null>(null);
  let error = $state<string | null>(null);

  const valid = $derived(/^[0-9]{6}$/.test(code));

  const linkErrors = {
    expired: "pair.linkExpired",
    invalid: "pair.linkInvalid",
    network: "pair.network",
  } as const;

  async function submit(event: SubmitEvent) {
    event.preventDefault();
    if (!valid || busy) return;
    busy = true;
    error = null;
    session.linkError = null;
    try {
      await api.pair(code, deviceName.trim() || undefined);
      session.paired = true;
    } catch (e) {
      error = pairingErrorText(e);
      code = "";
    } finally {
      busy = false;
    }
  }

  async function showCode() {
    error = null;
    message = null;
    session.linkError = null;
    try {
      await api.showCodeOnFrame();
      message = t("pair.codeShown");
    } catch (e) {
      error = pairingErrorText(e);
    }
  }
</script>

<main class="pairing">
  <form class="card" onsubmit={submit} aria-labelledby="pair-title">
    <h1 id="pair-title">{t("pair.title")}</h1>
    {#if session.info}<p class="frame-name">{session.info.name}</p>{/if}
    <p class="muted">{t("pair.hint")}</p>

    <div class="field">
      <label for="pair-code">{t("pair.code")}</label>
      <input
        id="pair-code"
        type="text"
        inputmode="numeric"
        autocomplete="one-time-code"
        maxlength={LIMITS.pairingCode}
        class="code"
        bind:value={code}
        oninput={() => (code = code.replace(/\D/g, "").slice(0, 6))}
      />
    </div>

    <div class="field">
      <label for="pair-name">{t("pair.deviceName")}</label>
      <input
        id="pair-name"
        type="text"
        maxlength={LIMITS.deviceName}
        placeholder={t("pair.deviceNamePlaceholder")}
        bind:value={deviceName}
      />
    </div>

    {#if session.linkError}<p class="error" role="alert">{t(linkErrors[session.linkError])}</p>{/if}
    {#if error}<p class="error" role="alert">{error}</p>{/if}
    {#if message}<p class="muted" role="status">{message}</p>{/if}

    <div class="actions">
      <button type="button" onclick={showCode}>{t("pair.showCode")}</button>
      <button type="submit" class="primary" disabled={!valid || busy}>{t("pair.submit")}</button>
    </div>
  </form>
</main>

<style>
  .pairing {
    min-height: 100dvh;
    display: grid;
    place-items: center;
    padding: 16px;
  }
  form {
    width: min(420px, 100%);
    display: grid;
    gap: 14px;
  }
  .frame-name {
    margin: -6px 0 0;
    font-weight: 600;
  }
  .code {
    font-size: 1.8rem;
    letter-spacing: 0.35em;
    text-align: center;
    font-variant-numeric: tabular-nums;
  }
  .actions {
    display: flex;
    gap: 8px;
    justify-content: space-between;
    flex-wrap: wrap;
  }
</style>
