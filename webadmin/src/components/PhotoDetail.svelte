<script lang="ts">
  import { onDestroy, untrack } from "svelte";
  import { displayPath } from "../lib/albums";
  import { ApiError, type Photo, type Settings } from "../lib/api/client";
  import type { SectionChange } from "../lib/sectionEdit";
  import { commentLength, commentPatch, coordinates, MAX_COMMENT_LENGTH } from "../lib/comments";
  import { formatFrameTime } from "../lib/frameTime";
  import { errorText } from "../lib/i18n/errors";
  import { i18n, t, tOr } from "../lib/i18n/i18n.svelte";
  import { drafts } from "../lib/drafts.svelte";
  import { screenFor, shownArea } from "../lib/presentation";
  import { session } from "../lib/session.svelte";
  import { formatDuration, videoObjectPosition } from "../lib/video";
  import { viewport } from "../lib/viewport.svelte";
  import Icon from "./Icon.svelte";
  import QuarantinedPlaceholder from "./QuarantinedPlaceholder.svelte";
  import SectionEditor from "./SectionEditor.svelte";
  import TurnedVideo from "./TurnedVideo.svelte";

  interface Props {
    photo: Photo;
    /** For the frame's orientation and fill mode; `null` until loaded. */
    settings: Settings | null;
    onclose: () => void;
    ontogglehidden: (photo: Photo) => void;
    ondelete: (photo: Photo) => void;
    /** Saves the section editor's change: the section, with the rotation when it changed. */
    onsavecrop: (photo: Photo, change: SectionChange) => Promise<void>;
    /** Saves the comment, `null` removes it; an error is thrown back to the field. */
    onsavecomment: (photo: Photo, comment: string | null) => Promise<Photo>;
    /** Tries a quarantined photo again. */
    onretry: (photo: Photo) => void;
  }

  let { photo, settings, onclose, ontogglehidden, ondelete, onsavecrop, onsavecomment, onretry }: Props =
    $props();
  let dialog = $state<HTMLDialogElement>();
  let panel = $state<HTMLElement>();
  let editing = $state(false);
  /** "Choose section", which gets the focus back when the editor closes. */
  let chooseButton = $state<HTMLButtonElement>();

  // Spec web-admin, "Detail views by width" (design-system, design.md, decision 8): a modal dialog below 1200 px, as
  // a full-screen layer or a sheet; from 1200 px a panel next to the grid, which stays usable. The photo is state of
  // PhotosView, so a change of width class only switches the form; what is typed here stays in this component.
  const asPanel = $derived(viewport.widthClass === "expanded");

  /** The text in the comment field; it starts from the photo's draft or comment and is kept while the list reloads. */
  let comment = $state("");
  /** The comment the field started from; the draft holds what differs from it (spec web-admin, "Drafts until reload"). */
  let commentBase = $state("");
  let commentError = $state<string | null>(null);
  let commentStatus = $state<"idle" | "saving" | "saved">("idle");
  // Another photo opened: its draft or its comment. The same photo refreshed by the list or by a save keeps what is
  // being typed, so the effect depends on the ID alone, which a new object of the same photo does not change.
  const photoId = $derived(photo.id);
  $effect(() => {
    void photoId;
    untrack(() => {
      const draft = drafts.comments.get(photo.id);
      commentBase = draft?.base ?? photo.comment ?? "";
      comment = draft?.text ?? photo.comment ?? "";
      commentError = null;
      commentStatus = "idle";
    });
  });
  // Changed on another device: a field without unsaved input takes it over (spec web-admin, "Comment changed elsewhere").
  $effect(() => {
    const next = photo.comment ?? "";
    untrack(() => {
      if (comment !== commentBase || next === commentBase) return;
      commentBase = next;
      comment = next;
      commentStatus = "idle";
    });
  });
  const commentUsed = $derived(commentLength(comment));
  const commentChanged = $derived(comment !== commentBase);

  // What is typed and not saved is this photo's draft: it stays when the detail closes or another photo opens.
  $effect(() => {
    const id = photoId;
    const text = comment;
    const base = commentBase;
    untrack(() => drafts.putComment(id, base, text));
  });

  /** Drops the comment's draft and shows the photo's comment (spec web-admin, "Discard a draft"). */
  function discardComment() {
    commentError = null;
    commentStatus = "idle";
    commentBase = photo.comment ?? "";
    comment = commentBase;
  }

  // Set when the detail closes: a save that answers later must not read the photo of a closed detail.
  let closed = false;
  onDestroy(() => (closed = true));

  /** Whether the detail still shows the photo with [id]. */
  const shows = (id: string) => !closed && photo.id === id;

  async function saveComment(event: SubmitEvent) {
    event.preventDefault();
    commentStatus = "saving";
    commentError = null;
    const sent = comment;
    const sentFor = photo.id;
    try {
      const updated = await onsavecomment(photo, commentPatch(sent));
      if (!shows(sentFor)) {
        // Another photo is open now, or none: the saved one's draft goes if it still holds what was sent.
        if (drafts.comments.get(sentFor)?.text === sent) drafts.comments.delete(sentFor);
        return;
      }
      // The frame's form of it (trimmed, line breaks as spaces), unless the user went on typing meanwhile.
      commentBase = updated.comment ?? "";
      if (comment === sent) comment = commentBase;
      commentStatus = "saved";
    } catch (e) {
      // Another photo is open now, or none: the error is not its own, and the saved one's draft stays (spec web-admin,
      // "Comment error stays with its photo").
      if (!shows(sentFor)) return;
      commentStatus = "idle";
      commentError =
        e instanceof ApiError && e.fields["comment"]
          ? t("photos.commentTooLong", { max: MAX_COMMENT_LENGTH })
          : errorText(e);
    }
  }

  $effect(() => {
    if (dialog && !dialog.open) dialog.showModal();
  });

  // Into the panel when it appears, so that the keyboard follows; choosing another photo keeps the focus in the grid.
  $effect(() => {
    if (panel) untrack(() => panel?.querySelector<HTMLElement>(".close")?.focus());
  });

  // Escape closes the panel like the dialog, from anywhere inside it.
  $effect(() => {
    if (!panel) return;
    const onKey = (event: KeyboardEvent) => {
      if (event.key !== "Escape" || editing) return;
      event.preventDefault();
      onclose();
    };
    panel.addEventListener("keydown", onKey);
    return () => panel?.removeEventListener("keydown", onKey);
  });

  // In the frame's zone: it placed the camera's wall time there.
  const taken = $derived(
    formatFrameTime(photo.takenAt, session.timeZone, i18n.lang, { dateStyle: "long", timeStyle: "short" }),
  );
  const megabytes = $derived(
    (photo.fileSize / 1024 / 1024).toLocaleString(i18n.lang, {
      minimumFractionDigits: 1,
      maximumFractionDigits: 1,
    }),
  );
  /** The frame's screen in its orientation: the photo is shown as the frame shows it, borders included. */
  const screen = $derived(
    session.info && settings ? screenFor(session.info.screen, settings.orientation) : null,
  );
  const area = $derived(screen ? shownArea(photo, screen, photo.presentation) : null);
  /** The file of a video, `null` for a photo: played muted in the frame's part (design decision 11 of video-support). */
  const videoUrl = $derived(photo.mediaType === "video" ? photo.urls.video : null);
  const position = $derived(photo.location ? coordinates(photo.location, i18n.lang) : null);
</script>

{#snippet content()}
  <header class="bar">
    <button type="button" class="close" aria-label={t("common.close")} onclick={onclose}>
      <Icon name={viewport.widthClass === "compact" ? "arrowBack" : "close"} />
    </button>
    <h2>{photo.path.split("/").at(-1)}</h2>
  </header>
  <div class="layout">
    {#if photo.quarantined}
      <QuarantinedPlaceholder name={photo.path} detailed />
    {:else if screen && area}
      <div
        class="frame"
        style:aspect-ratio="{screen.width} / {screen.height}"
        style:max-width="calc(70dvh * {screen.width} / {screen.height})"
      >
        {#if videoUrl && photo.rotation !== 0}
          <!-- Turned by its own rotation: turned by CSS, with upright controls of its own (rotate-photos, decision 11). -->
          <div
            class="shown"
            style:left="{((1 - area.width) / 2) * 100}%"
            style:top="{((1 - area.height) / 2) * 100}%"
            style:width="{area.width * 100}%"
            style:height="{area.height * 100}%"
          >
            <TurnedVideo
              src={videoUrl}
              poster={photo.urls.display}
              label={photo.path}
              rotation={photo.rotation}
              presentation={photo.presentation}
            />
          </div>
        {:else if videoUrl}
          <!-- Placed like the display image, which is its poster: the controls stay inside the visible box, and the
               object position shows the frame's part. -->
          <video
            class="shown"
            src={videoUrl}
            poster={photo.urls.display}
            aria-label={photo.path}
            muted
            controls
            playsinline
            preload="metadata"
            style:left="{((1 - area.width) / 2) * 100}%"
            style:top="{((1 - area.height) / 2) * 100}%"
            style:width="{area.width * 100}%"
            style:height="{area.height * 100}%"
            style:object-position={videoObjectPosition(photo.presentation)}
          ></video>
        {:else}
          <img
            class="shown"
            src={photo.urls.display}
            alt={photo.path}
            style:left="{((1 - area.width) / 2) * 100}%"
            style:top="{((1 - area.height) / 2) * 100}%"
            style:width="{area.width * 100}%"
            style:height="{area.height * 100}%"
          />
        {/if}
      </div>
    {:else if videoUrl && photo.rotation === 0}
      <video
        class="plain"
        src={videoUrl}
        poster={photo.urls.display}
        aria-label={photo.path}
        muted
        controls
        playsinline
        preload="metadata"
      ></video>
    {:else}
      <img class="plain" src={photo.urls.display} alt={photo.path} />
    {/if}
    <div class="meta">
      <dl>
        <dt>{t("photos.detailAlbum")}</dt>
        <dd>{photo.album ? displayPath(photo.album) : t("photos.detailNoAlbum")}</dd>
        <dt>{t("photos.detailTaken")}</dt>
        <dd>{taken}</dd>
        {#if photo.mediaType === "video" && photo.durationMs !== null}
          <dt>{t("photos.detailLength")}</dt>
          <dd>{formatDuration(photo.durationMs)}</dd>
        {/if}
        <dt>{t("photos.detailSize")}</dt>
        <dd>{photo.width} × {photo.height}</dd>
        <dt>{t("photos.detailFile")}</dt>
        <dd>{megabytes} MB</dd>
        {#if photo.location && position}
          <dt>{t("photos.detailPlace")}</dt>
          <dd>{photo.location.place ?? t("photos.noPlace")}</dd>
          <dt>{t("photos.detailCoordinates")}</dt>
          <dd>{t("photos.coordinates", position)}</dd>
        {/if}
        <dt>{t("section.label")}</dt>
        <dd>
          {photo.crop
            ? t("section.own")
            : t("section.automaticFrom", {
                mode: tOr(`settings.fillMode.${settings?.fillMode ?? "auto"}`, settings?.fillMode ?? "auto"),
              })}
        </dd>
      </dl>
      <form class="comment" onsubmit={saveComment} novalidate>
        <label for="p-comment">{t("photos.comment")}</label>
        <textarea
          id="p-comment"
          rows="3"
          bind:value={comment}
          oninput={() => (commentStatus = "idle")}
          aria-invalid={!!commentError}
          aria-describedby="p-comment-count p-comment-hint"></textarea>
        <div class="comment-row">
          <span id="p-comment-count" class="hint" class:over={commentUsed > MAX_COMMENT_LENGTH}>
            {t("photos.commentCount", { count: commentUsed, max: MAX_COMMENT_LENGTH })}
          </span>
          {#if commentStatus === "saved"}<span role="status" class="saved">{t("common.saved")}</span>{/if}
          {#if commentChanged}
            <button type="button" onclick={discardComment} disabled={commentStatus === "saving"}>
              {t("common.discard")}
            </button>
          {/if}
          <button type="submit" disabled={!commentChanged || commentStatus === "saving"}>
            {t("photos.commentSave")}
          </button>
        </div>
        <span id="p-comment-hint" class="hint">{t("photos.commentHint")}</span>
        {#if commentError}<span class="error" role="alert">{commentError}</span>{/if}
      </form>
      <div class="actions">
        {#if photo.quarantined}
          <button type="button" onclick={() => onretry(photo)}>{t("photos.retry")}</button>
        {:else}
          <button
            type="button"
            bind:this={chooseButton}
            disabled={!screen || !settings}
            onclick={() => (editing = true)}
          >
            {t("section.choose")}
          </button>
        {/if}
        <button type="button" onclick={() => ontogglehidden(photo)}>
          {photo.hidden ? t("photos.show") : t("photos.hide")}
        </button>
        {#if photo.source !== "local"}
          <span class="muted">{t("photos.noDeleteRemote")}</span>
        {:else}
          <button type="button" class="danger" onclick={() => ondelete(photo)}>{t("common.delete")}</button>
        {/if}
      </div>
    </div>
  </div>
{/snippet}

{#if asPanel}
  <aside class="panel" bind:this={panel} aria-label={photo.path}>
    {@render content()}
  </aside>
{:else}
  <dialog
    class={viewport.widthClass === "compact" ? "layer" : "sheet"}
    bind:this={dialog}
    oncancel={onclose}
    aria-label={photo.path}
  >
    {@render content()}
  </dialog>
{/if}

{#if editing && screen && settings}
  <SectionEditor
    {photo}
    {screen}
    fillMode={settings.fillMode}
    returnFocus={chooseButton}
    oncancel={() => (editing = false)}
    onsave={async (change) => {
      await onsavecrop(photo, change);
      editing = false;
    }}
  />
{/if}

<style>
  dialog,
  .panel {
    border: 0;
    padding: 0;
    background: var(--surface);
    color: var(--text);
    overflow-y: auto;
    overscroll-behavior: contain;
    transition:
      transform var(--motion-medium) var(--ease),
      opacity var(--motion-medium) var(--ease);
  }
  dialog::backdrop {
    background: var(--scrim);
  }
  /* Below 600 px: a layer over the whole screen. */
  dialog.layer {
    width: 100vw;
    max-width: none;
    height: 100dvh;
    max-height: none;
    margin: 0;
    padding: env(safe-area-inset-top) env(safe-area-inset-right) env(safe-area-inset-bottom)
      env(safe-area-inset-left);
  }
  /* From 600 px: a sheet from the bottom over the list. */
  dialog.sheet {
    width: min(1100px, 100vw);
    max-width: none;
    max-height: 90dvh;
    margin: auto auto 0;
    padding-bottom: env(safe-area-inset-bottom);
    border-radius: var(--radius-l) var(--radius-l) 0 0;
  }
  /* From 1200 px: a panel next to the grid, which stays usable. */
  .panel {
    position: fixed;
    top: 0;
    right: 0;
    bottom: 0;
    z-index: 15;
    width: var(--detail-width);
    border-left: 1px solid var(--divider);
    box-shadow: var(--shadow-1);
  }
  @starting-style {
    dialog[open].layer {
      opacity: 0;
    }
    dialog[open].sheet {
      transform: translateY(32px);
      opacity: 0;
    }
    .panel {
      transform: translateX(32px);
      opacity: 0;
    }
  }
  .bar {
    position: sticky;
    top: 0;
    z-index: 1;
    display: flex;
    align-items: center;
    gap: var(--space-1);
    padding: var(--space-1) var(--space-4) var(--space-1) var(--space-1);
    background: var(--surface);
    border-bottom: 1px solid var(--divider);
  }
  .close {
    display: grid;
    place-items: center;
    flex: none;
    width: var(--target);
    height: var(--target);
    padding: 0;
    border: 0;
    border-radius: var(--radius-full);
    background: none;
  }
  .close:hover {
    background: var(--surface-2);
  }
  h2 {
    margin: 0;
    min-width: 0;
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }
  .layout {
    display: grid;
    grid-template-columns: 1fr;
  }
  .frame {
    position: relative;
    width: 100%;
    margin: 0 auto;
    background: var(--photo-backdrop);
    overflow: hidden;
  }
  .shown {
    position: absolute;
    display: block;
  }
  video.shown {
    object-fit: cover;
  }
  .plain {
    width: 100%;
    max-height: 70dvh;
    object-fit: contain;
    background: var(--photo-backdrop);
    display: block;
  }
  .layout > :first-child {
    align-self: center;
  }
  .meta {
    padding: var(--space-4);
    min-width: 0;
  }
  dl {
    display: grid;
    grid-template-columns: auto 1fr;
    gap: var(--space-1) var(--space-3);
    margin: 0 0 var(--space-4);
  }
  dt {
    color: var(--muted);
  }
  dd {
    margin: 0;
    overflow-wrap: anywhere;
  }
  .actions {
    display: flex;
    gap: var(--space-2);
    flex-wrap: wrap;
  }
  .comment {
    display: grid;
    gap: 6px;
    margin: 0 0 var(--space-4);
  }
  .comment label {
    font-weight: 600;
  }
  .comment textarea {
    resize: vertical;
  }
  .comment-row {
    display: flex;
    gap: var(--space-2);
    align-items: center;
    flex-wrap: wrap;
  }
  .comment-row button {
    margin-left: auto;
  }
  .hint {
    font-size: var(--text-small);
    color: var(--muted);
  }
  .over {
    color: var(--danger);
    font-weight: 600;
  }
  .saved {
    color: var(--accent);
    font-weight: 600;
  }
  /* A wide sheet puts the photo and its details side by side. */
  @media (min-width: 900px) {
    .sheet .layout {
      grid-template-columns: 1fr 320px;
    }
    .sheet .plain {
      max-height: calc(90dvh - var(--bar-height));
    }
  }
</style>
