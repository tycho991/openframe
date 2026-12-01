<script lang="ts">
  import type { Client, Invite } from "../lib/api/client";
  import { i18n, t } from "../lib/i18n/i18n.svelte";
  import { acceptedInvite, originText } from "../lib/devices";
  import { inviteDeadline } from "../lib/pairingLink";
  import { poll } from "../lib/poll";
  import { api, session, tokens, unpaired } from "../lib/session.svelte";
  import { ViewErrors } from "../lib/viewErrors.svelte";
  import ConfirmDialog from "./ConfirmDialog.svelte";
  import InvitePanel from "./InvitePanel.svelte";
  import RenameForm from "./RenameForm.svelte";

  /** How often the list is reloaded while the view is visible, so that invited devices appear. */
  const RELOAD_MS = 5_000;

  let clients = $state<Client[] | null>(null);
  const view = new ViewErrors();
  let confirm = $state<Client | null>(null);
  let renaming = $state<string | null>(null);

  let invite = $state<Invite | null>(null);
  let deadline = $state(0);
  let now = $state(Date.now());
  /** The devices paired right after the invitation was created; `null` until that list has loaded. */
  let snapshot = $state.raw<Set<string> | null>(null);

  /** This device, from the loaded list; "Invite device" waits for it (spec web-admin, "Accepted invitation"). */
  const ownId = $derived(clients?.find((c) => c.current)?.id ?? null);
  const accepted = $derived(invite ? acceptedInvite(clients, ownId, snapshot) : null);

  // A failed load waits for the next poll; its error goes once a load succeeds, an action's error stays.
  const devicesPoll = poll({
    load: (signal) => api.clients(signal),
    apply: (list) => {
      clients = list;
      void view.background("clients", async () => {});
    },
    onError: (e) => void view.background("clients", () => Promise.reject(e)),
    intervalMs: RELOAD_MS,
  });

  $effect(() => {
    // Counts down the invitation's remaining time.
    const clock = setInterval(() => (now = Date.now()), 1000);
    return () => {
      devicesPoll.stop();
      clearInterval(clock);
    };
  });

  async function createInvite() {
    await view.guard(async () => {
      snapshot = null;
      invite = await api.createInvite();
      now = Date.now();
      deadline = inviteDeadline(invite.expiresAt, now);
      // Who was paired once the invitation exists: only a device added after this counts as accepted. If this load
      // fails, nothing counts, and the QR code stays until it expires or is closed.
      const list = await api.clients();
      snapshot = new Set(list.map((c) => c.id));
    });
  }

  function date(iso: string) {
    return new Date(iso).toLocaleString(i18n.lang, { dateStyle: "medium", timeStyle: "short" });
  }

  async function rename(client: Client, name: string) {
    const renamed = await api.renameClient(client.id, name);
    // A poll that started before the rename must not bring the old name back.
    devicesPoll.invalidate();
    clients = (clients ?? []).map((c) => (c.id === renamed.id ? renamed : c));
    if (session.pairedAs?.id === renamed.id) session.pairedAs = renamed;
    renaming = null;
  }

  async function remove(client: Client) {
    confirm = null;
    await view.guard(async () => {
      await api.deleteClient(client.id);
      if (client.current) {
        tokens.set(null);
        unpaired();
        return;
      }
      devicesPoll.invalidate();
      clients = (clients ?? []).filter((c) => c.id !== client.id);
      devicesPoll.refresh();
    });
  }
</script>

<div class="title">
  <h1>{t("devices.title")}</h1>
  {#if !invite && ownId !== null}
    <button type="button" class="primary" onclick={createInvite}>{t("devices.invite")}</button>
  {/if}
</div>
{#if view.text}<p class="error" role="alert">{view.text}</p>{/if}

{#if invite}
  <InvitePanel
    {invite}
    remainingMs={deadline - now}
    {accepted}
    onrenew={createInvite}
    onclose={() => (invite = null)}
  />
{/if}

{#if clients === null}
  <p class="muted">{t("common.loading")}</p>
{:else}
  <ul class="devices">
    {#each clients as client (client.id)}
      <li class="card">
        {#if renaming === client.id}
          <RenameForm
            name={client.name}
            onsave={(name) => rename(client, name)}
            oncancel={() => (renaming = null)}
          />
        {:else}
          <div class="info">
            <h2>
              {client.name}
              {#if client.current}<span class="badge">{t("devices.current")}</span>{/if}
            </h2>
            <p class="muted">{t("devices.paired", { date: date(client.pairedAt) })}</p>
            <p class="muted">{t("devices.lastSeen", { date: date(client.lastSeenAt) })}</p>
            <p class="muted origin">{originText(client, clients)}</p>
          </div>
          <div class="buttons">
            <button type="button" onclick={() => (renaming = client.id)}>{t("devices.rename")}</button>
            <button type="button" class="danger" onclick={() => (confirm = client)}>
              {t("devices.remove")}
            </button>
          </div>
        {/if}
      </li>
    {/each}
  </ul>
{/if}

{#if confirm}
  <ConfirmDialog
    message={confirm.current
      ? t("devices.confirmRemoveSelf")
      : t("devices.confirmRemove", { name: confirm.name })}
    confirmLabel={t("devices.remove")}
    oncancel={() => (confirm = null)}
    onconfirm={() => remove(confirm!)}
  />
{/if}

<style>
  .title {
    display: flex;
    gap: 12px;
    align-items: center;
    justify-content: space-between;
    flex-wrap: wrap;
    max-width: 720px;
    margin-bottom: 12px;
  }
  .title h1 {
    margin: 0;
  }
  .devices {
    list-style: none;
    padding: 0;
    margin: 0;
    display: grid;
    gap: 10px;
    max-width: 720px;
  }
  li {
    display: flex;
    gap: 12px;
    align-items: center;
    justify-content: space-between;
    flex-wrap: wrap;
  }
  .info {
    min-width: 0;
  }
  .buttons {
    display: flex;
    gap: 8px;
    flex-wrap: wrap;
  }
  h2 {
    font-size: var(--text-body);
    margin: 0 0 2px;
    overflow-wrap: anywhere;
  }
  .info p {
    margin: 0;
    font-size: var(--text-label);
  }
  .badge {
    font-size: var(--text-caption);
    font-weight: 600;
    padding: 2px 8px;
    border-radius: 999px;
    background: var(--accent);
    color: var(--on-accent);
    vertical-align: middle;
    margin-left: 6px;
  }
</style>
