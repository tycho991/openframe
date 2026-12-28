<script lang="ts">
  import { untrack } from "svelte";
  import { albumOptions } from "../lib/albums";
  import { ApiError, type Album } from "../lib/api/client";
  import { t } from "../lib/i18n/i18n.svelte";
  import { errorMessage } from "../lib/i18n/errors";
  import { LIMITS } from "../lib/limits";
  import { api } from "../lib/session.svelte";
  import { Uploads } from "../lib/uploads.svelte";

  interface Props {
    albums: Album[];
    initialFiles?: File[];
    /** Gets the focus when the dialog closes and no control opened it, as after a drop (spec "Keyboard operation"). */
    returnFocus?: HTMLElement;
    onclose: () => void;
    /** After the uploads, with the albums the photos and videos went to as the frame answered (`null`: no album). */
    onuploaded: (albums: (string | null)[]) => void;
  }

  let { albums, initialFiles = [], returnFocus, onclose, onuploaded }: Props = $props();

  function describe(e: unknown): string {
    if (e instanceof ApiError) {
      if (e.code === "network") return t("upload.network");
      if (e.code === "image_too_large") return t("upload.tooLarge");
      if (e.code === "unsupported_video") return t("upload.unsupportedVideo");
      if (e.code === "video_too_large") return t("upload.videoTooLarge");
      if (e.status === 415) return t("upload.unsupported");
      if (e.status === 507) return t("upload.storage");
      return t("upload.failed", { message: errorMessage(e) });
    }
    return t("upload.failed", { message: errorMessage(e) });
  }

  const uploads = new Uploads(api.upload, {
    describe,
    get cancelled() {
      return t("upload.cancelled");
    },
    get unclear() {
      return t("upload.unclear");
    },
  });

  let albumChoice = $state("");
  let newAlbum = $state("");
  let newAlbumParent = $state("");
  let dialog: HTMLDialogElement;
  let input: HTMLInputElement;
  let dragging = $state(false);

  const NEW = "__new__";
  const choices = $derived(albumOptions(albums));
  const newAlbumPath = $derived(
    newAlbum.trim() ? (newAlbumParent ? `${newAlbumParent}/${newAlbum.trim()}` : newAlbum.trim()) : null,
  );
  const album = $derived(albumChoice === NEW ? newAlbumPath : albumChoice || null);
  /** "New album" without a name would upload to the top level: Start waits for the name. */
  const nameMissing = $derived(albumChoice === NEW && newAlbum.trim() === "");
  const running = $derived(uploads.running);

  // Back to the control that opened the dialog once it closes; after a drop, which no control opened, to Upload.
  $effect(() => {
    const active = document.activeElement;
    const opener =
      active instanceof HTMLElement && active !== document.body && active.matches("button, a, input, select")
        ? active
        : null;
    dialog.showModal();
    return () => {
      const target = opener?.isConnected ? opener : returnFocus;
      target?.focus();
    };
  });

  // Depends on initialFiles only: add() reads and writes items, and tracking that would run this effect again for
  // every file it adds, thousands of times for one drop.
  $effect(() => {
    const files = initialFiles;
    if (files.length > 0) untrack(() => uploads.add(files));
  });

  async function start() {
    if (nameMissing) return;
    const targets = await uploads.start(album);
    onuploaded(targets);
  }

  /** Cancel and Escape: while files are sent they stop; otherwise the dialog closes. */
  function cancelOrClose() {
    if (running) uploads.cancel();
    else onclose();
  }

  /**
   * The dialog closed. A browser may do that by itself, after several Escapes also against `preventDefault()`: while
   * files are sent it opens again (spec "Upload dialog and the browser's close"), otherwise the app closes it too.
   */
  function closed() {
    if (running) {
      uploads.cancel();
      dialog.showModal();
    } else onclose();
  }

  function onDrop(event: DragEvent) {
    event.preventDefault();
    dragging = false;
    if (event.dataTransfer?.files) uploads.add(event.dataTransfer.files);
  }
</script>

<dialog
  bind:this={dialog}
  oncancel={(e) => {
    e.preventDefault();
    cancelOrClose();
  }}
  onclose={closed}
  aria-labelledby="upload-title"
>
  <h2 id="upload-title">{t("upload.title")}</h2>

  <div
    class="drop"
    class:dragging
    role="region"
    aria-label={t("upload.drop")}
    ondragover={(e) => {
      e.preventDefault();
      dragging = true;
    }}
    ondragleave={() => (dragging = false)}
    ondrop={onDrop}
  >
    <p>{t("upload.drop")}</p>
    <button type="button" onclick={() => input.click()} disabled={running}>{t("upload.choose")}</button>
    <input
      bind:this={input}
      type="file"
      multiple
      accept="image/jpeg,image/png,image/webp,image/gif,image/heic,image/heif,.heic,.heif,video/mp4,video/quicktime,video/3gpp,video/webm,.mov,.m4v,.3gp"
      class="sr-only"
      data-testid="upload-input"
      onchange={() => {
        if (input.files) uploads.add(input.files);
        input.value = "";
      }}
    />
  </div>

  <div class="field">
    <label for="upload-album">{t("upload.album")}</label>
    <select id="upload-album" bind:value={albumChoice} disabled={running}>
      <option value="">{t("upload.noAlbum")}</option>
      {#each choices as a (a.value)}<option value={a.value}>{a.label}</option>{/each}
      <option value={NEW}>{t("upload.newAlbum")}</option>
    </select>
  </div>
  {#if albumChoice === NEW}
    {#if choices.length > 0}
      <div class="field">
        <label for="upload-new-album-parent">{t("upload.parentAlbum")}</label>
        <select id="upload-new-album-parent" bind:value={newAlbumParent} disabled={running}>
          <option value="">{t("upload.noParent")}</option>
          {#each choices as a (a.value)}<option value={a.value}>{a.label}</option>{/each}
        </select>
      </div>
    {/if}
    <div class="field">
      <label for="upload-new-album">{t("upload.newAlbumName")}</label>
      <input
        id="upload-new-album"
        type="text"
        maxlength={LIMITS.albumLevel}
        bind:value={newAlbum}
        disabled={running}
        aria-describedby={nameMissing ? "upload-new-album-hint" : undefined}
        aria-invalid={nameMissing && uploads.items.length > 0}
      />
      {#if nameMissing}<span class="hint" id="upload-new-album-hint">{t("upload.nameRequired")}</span>{/if}
    </div>
  {/if}

  {#if uploads.items.length > 0}
    <ul class="files">
      {#each uploads.items as item, i (i)}
        <li class={item.status}>
          <span class="name">{item.file.name}</span>
          {#if item.error}
            <span class="error" role="alert">{item.error}</span>
            {#if item.retryable}
              <button type="button" class="retry" disabled={running} onclick={() => uploads.retry(item)}>
                {t("upload.retry")}
              </button>
            {/if}
          {:else}
            <progress max="1" value={item.progress} aria-label={item.file.name}></progress>
          {/if}
        </li>
      {/each}
    </ul>
  {/if}

  {#if uploads.finished}<p role="status">
      {t("upload.summary", { ok: uploads.okCount, failed: uploads.failedCount })}
    </p>{/if}

  <div class="actions">
    <button type="button" onclick={cancelOrClose}>
      {uploads.finished && !uploads.waiting ? t("upload.done") : t("common.cancel")}
    </button>
    <button
      type="button"
      class="primary"
      onclick={start}
      disabled={running || nameMissing || !uploads.waiting}
    >
      {t("upload.start")}
    </button>
  </div>
</dialog>

<style>
  dialog {
    border: 1px solid var(--divider);
    border-radius: var(--radius-m);
    background: var(--surface);
    color: var(--text);
    width: min(560px, calc(100vw - 32px));
    padding: 20px;
  }
  dialog::backdrop {
    background: var(--scrim);
  }
  dialog > * + * {
    margin-top: 14px;
  }
  .drop {
    border: 2px dashed var(--outline);
    border-radius: var(--radius-m);
    padding: 20px;
    text-align: center;
  }
  .drop.dragging {
    border-color: var(--accent);
    background: color-mix(in srgb, var(--accent) 8%, transparent);
  }
  .drop p {
    margin: 0 0 10px;
  }
  .files {
    list-style: none;
    padding: 0;
    margin: 0;
    max-height: 40dvh;
    overflow: auto;
    display: grid;
    gap: 6px;
  }
  .files li {
    display: grid;
    gap: 2px;
  }
  .name {
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
    font-size: var(--text-label);
  }
  progress {
    width: 100%;
  }
  .actions {
    display: flex;
    justify-content: flex-end;
    gap: 8px;
    flex-wrap: wrap;
  }
</style>
