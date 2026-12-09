<script lang="ts">
  import { SvelteMap } from "svelte/reactivity";
  import type { Crop, FillMode, Photo } from "../lib/api/client";
  import { errorText } from "../lib/i18n/errors";
  import { t } from "../lib/i18n/i18n.svelte";
  import {
    enlargedPercent,
    enlargement,
    presentationOf,
    sectionKey,
    sharpZoom,
    shownArea,
    turnedSize,
    zoomRange,
    zoomStep,
    ZOOM_STEP,
    type Size,
  } from "../lib/presentation";
  import { rotateDraft, sectionChange, type SectionChange } from "../lib/sectionEdit";
  import Icon from "./Icon.svelte";

  interface Props {
    photo: Photo;
    /** The frame's screen in its orientation. */
    screen: Size;
    fillMode: FillMode;
    /**
     * Stores the section (`null`: automatic), with the rotation when it changed. Throws to keep the editor open with the
     * error.
     */
    onsave: (change: SectionChange) => Promise<void>;
    oncancel: () => void;
    /** Gets the focus when the editor closes and the control that opened it is gone (spec "Keyboard operation"). */
    returnFocus?: HTMLElement;
  }

  let { photo, screen, fillMode, onsave, oncancel, returnFocus }: Props = $props();
  let dialog: HTMLDialogElement;
  let viewport: HTMLDivElement;
  let viewportWidth = $state(0);

  /** The section being edited, `null` for automatic, in the picture turned by [turn]. Nothing is stored before "Save". */
  // svelte-ignore state_referenced_locally
  let crop = $state<Crop | null>(photo.crop);
  /** The rotation being edited (openspec change rotate-photos, decision 10). */
  // svelte-ignore state_referenced_locally
  let turn = $state(photo.rotation);
  let saving = $state(false);
  let error = $state<string | null>(null);

  /** The full size comes turned by the saved rotation; the preview turns it on by the difference. */
  const delta = $derived((((turn - photo.rotation) % 360) + 360) % 360);
  const size = $derived(turnedSize({ width: photo.width, height: photo.height }, photo.rotation, turn));
  const range = $derived(zoomRange(size, screen));
  const shown = $derived(presentationOf(size, screen, crop, fillMode));
  const area = $derived(shownArea(size, screen, shown));
  /** Pixels of the photo to pixels of the viewport. */
  const scale = $derived(
    (Math.max(screen.width / size.width, screen.height / size.height) * shown.zoom * viewportWidth) /
      screen.width,
  );
  const viewportHeight = $derived((viewportWidth * screen.height) / screen.width);
  const left = $derived(((1 - area.width) / 2) * viewportWidth - shown.x * size.width * scale);
  const top = $derived(((1 - area.height) / 2) * viewportHeight - shown.y * size.height * scale);
  const atMin = $derived(shown.zoom <= range.min + 1e-6);
  const atMax = $derived(shown.zoom >= range.max - 1e-6);
  /** The zoom at which one original pixel covers one screen pixel; the buttons stop there once (design decision 4). */
  const sharp = $derived(sharpZoom(size, screen));
  /** Screen pixels per original pixel; above 1 the frame enlarges the part (design decision 2). */
  const upscale = $derived(enlargement(size, screen, shown));
  /** The share of the screen's resolution while the part is enlarged, else `null`. */
  const percent = $derived(enlargedPercent(upscale));

  // Back to the control that opened the editor once it closes, saved or cancelled.
  $effect(() => {
    const active = document.activeElement;
    const opener = active instanceof HTMLElement && active !== document.body ? active : null;
    dialog.showModal();
    return () => {
      const target = opener?.isConnected ? opener : returnFocus;
      target?.focus();
    };
  });

  /** The arrow keys move the part, `+` and `-` zoom like the buttons; other keys keep their meaning. */
  function onkeydown(e: KeyboardEvent) {
    const action = sectionKey(e.key, e.shiftKey, viewportWidth);
    if (!action || e.altKey || e.ctrlKey || e.metaKey) return;
    e.preventDefault();
    change(action.dx, action.dy, action.factor, action.stopAtSharp);
  }

  $effect(() => {
    const observer = new ResizeObserver(() => (viewportWidth = viewport.clientWidth));
    observer.observe(viewport);
    viewportWidth = viewport.clientWidth;
    return () => observer.disconnect();
  });

  /**
   * The section after moving the shown part by [dx], [dy] viewport pixels and zooming by [factor]. It is stored as
   * what is shown, so a focus point beyond the edge does not pile up and the photo follows the finger back at once.
   * With [stopAtSharp] (the buttons) the zoom stops at the sharp zoom when it would cross it.
   */
  function change(dx: number, dy: number, factor: number, stopAtSharp = false) {
    const current = shown;
    const zoom = zoomStep(current.zoom, factor, range, sharp, stopAtSharp);
    const next = presentationOf(
      size,
      screen,
      {
        x: current.x + current.width / 2 - (scale > 0 ? dx / (size.width * scale) : 0),
        y: current.y + current.height / 2 - (scale > 0 ? dy / (size.height * scale) : 0),
        zoom,
      },
      fillMode,
    );
    // The zoom stays exact, so its limits (the whole photo) are reached exactly.
    crop = { x: round(next.x + next.width / 2), y: round(next.y + next.height / 2), zoom: next.zoom };
  }

  function round(v: number) {
    return Math.round(v * 10_000) / 10_000;
  }

  // Pointer Events: one pointer drags, two pinch. Positions per pointer since the last event.
  const pointers = new SvelteMap<number, { x: number; y: number }>();

  function onpointerdown(e: PointerEvent) {
    try {
      // Keeps the drag when the finger leaves the viewport.
      viewport.setPointerCapture(e.pointerId);
    } catch {
      // A pointer the browser no longer knows as active: the drag works within the viewport.
    }
    pointers.set(e.pointerId, { x: e.clientX, y: e.clientY });
  }

  function onpointermove(e: PointerEvent) {
    const last = pointers.get(e.pointerId);
    if (!last) return;
    const others = [...pointers.entries()].filter(([id]) => id !== e.pointerId).map(([, p]) => p);
    const now = { x: e.clientX, y: e.clientY };
    if (others.length === 0) {
      change(now.x - last.x, now.y - last.y, 1);
    } else {
      const other = others[0]!;
      const before = Math.hypot(last.x - other.x, last.y - other.y);
      const after = Math.hypot(now.x - other.x, now.y - other.y);
      // The midpoint of the two fingers moves by half of this finger's movement.
      change((now.x - last.x) / 2, (now.y - last.y) / 2, before > 0 ? after / before : 1);
    }
    pointers.set(e.pointerId, now);
  }

  function onpointerup(e: PointerEvent) {
    pointers.delete(e.pointerId);
  }

  // Not passive, so the page does not scroll while the wheel zooms.
  $effect(() => {
    const onwheel = (e: WheelEvent) => {
      e.preventDefault();
      change(0, 0, Math.exp(-e.deltaY * 0.002));
    };
    viewport.addEventListener("wheel", onwheel, { passive: false });
    return () => viewport.removeEventListener("wheel", onwheel);
  });

  /** A quarter turn: the section turns with the picture, so the part stays on the same spot. */
  function rotate(clockwise: boolean) {
    ({ crop, turn } = rotateDraft({ crop, turn }, clockwise));
  }

  async function save() {
    saving = true;
    error = null;
    try {
      await onsave(sectionChange(photo.rotation, { crop, turn }));
    } catch (e) {
      error = errorText(e);
    } finally {
      saving = false;
    }
  }
</script>

<dialog bind:this={dialog} {oncancel} aria-label={t("section.title")}>
  <h2>{t("section.title")}</h2>
  <p class="muted hint">{t("section.hint")}</p>
  <p class="muted hint" id="section-keys">{t("section.keysHint")}</p>
  <!-- An application region on purpose: it takes the arrow and zoom keys, which a screen reader passes through
       there (design decision 8 of webadmin-robustness). -->
  <!-- svelte-ignore a11y_no_noninteractive_tabindex, a11y_no_noninteractive_element_interactions -->
  <div
    class="viewport"
    bind:this={viewport}
    style:aspect-ratio="{screen.width} / {screen.height}"
    style:max-width="calc(60dvh * {screen.width} / {screen.height})"
    role="application"
    tabindex="0"
    aria-label={t("section.viewport")}
    aria-describedby="section-keys"
    {onkeydown}
    data-zoom={shown.zoom}
    data-rotation={turn}
    data-x={shown.x}
    data-y={shown.y}
    data-width={shown.width}
    data-height={shown.height}
    {onpointerdown}
    {onpointermove}
    {onpointerup}
    onpointercancel={onpointerup}
  >
    <!-- The box of the turned picture; the image in it is the full size as saved, turned on by the difference. -->
    <div
      class="picture"
      style:width="{size.width * scale}px"
      style:height="{size.height * scale}px"
      style:transform="translate({left}px, {top}px)"
    >
      <img
        src={photo.urls.full}
        alt={photo.path}
        draggable="false"
        style:width="{photo.width * scale}px"
        style:height="{photo.height * scale}px"
        style:left="{((size.width - photo.width) * scale) / 2}px"
        style:top="{((size.height - photo.height) * scale) / 2}px"
        style:transform={delta ? `rotate(${delta}deg)` : undefined}
      />
    </div>
  </div>
  <div class="zoom" role="group" aria-label={t("section.zoom")}>
    <button
      type="button"
      aria-label={t("section.zoomOut")}
      disabled={atMin}
      onclick={() => change(0, 0, 1 / ZOOM_STEP, true)}
    >
      <Icon name="remove" />
    </button>
    <button
      type="button"
      aria-label={t("section.zoomIn")}
      disabled={atMax}
      onclick={() => change(0, 0, ZOOM_STEP, true)}
    >
      <Icon name="add" />
    </button>
    <button type="button" aria-pressed={crop === null} onclick={() => (crop = null)}>
      {t("section.automatic")}
    </button>
  </div>
  <div class="zoom rotate" role="group" aria-label={t("section.rotate")}>
    <button
      type="button"
      aria-label={t("section.rotateLeft")}
      title={t("section.rotateLeft")}
      onclick={() => rotate(false)}
    >
      <Icon name="rotateLeft" />
    </button>
    <button
      type="button"
      aria-label={t("section.rotateRight")}
      title={t("section.rotateRight")}
      onclick={() => rotate(true)}
    >
      <Icon name="rotateRight" />
    </button>
  </div>
  <!-- Always in the page, so a screen reader announces the warning when it appears. -->
  <p class="enlarged" role="status" data-enlargement={upscale}>
    {#if percent !== null}<Icon name="warning" size={20} /><span>
        {t("section.enlarged", { percent })}
      </span>{/if}
  </p>
  {#if error}<p class="error" role="alert">{error}</p>{/if}
  <div class="actions">
    <button type="button" onclick={oncancel}>{t("common.cancel")}</button>
    <button type="button" class="primary" disabled={saving} onclick={save}>{t("common.save")}</button>
  </div>
</dialog>

<style>
  dialog {
    border: 0;
    border-radius: var(--radius-m);
    background: var(--surface);
    color: var(--text);
    padding: 16px;
    width: min(1100px, calc(100vw - 16px));
    max-width: calc(100vw - 16px);
    max-height: calc(100dvh - 16px);
    box-sizing: border-box;
  }
  /* On a phone the viewport takes nearly the whole width. */
  @media (max-width: 600px) {
    dialog {
      padding: 8px;
      width: calc(100vw - 8px);
      max-width: calc(100vw - 8px);
    }
  }
  dialog::backdrop {
    background: var(--scrim);
  }
  h2 {
    margin: 0 0 4px;
  }
  .hint {
    margin: 0 0 12px;
    font-size: var(--text-label);
  }
  .viewport {
    position: relative;
    width: 100%;
    margin: 0 auto;
    overflow: hidden;
    background: var(--photo-backdrop);
    touch-action: none;
    cursor: grab;
    user-select: none;
  }
  .viewport:active {
    cursor: grabbing;
  }
  .picture {
    position: absolute;
    left: 0;
    top: 0;
    transform-origin: 0 0;
    pointer-events: none;
  }
  img {
    position: absolute;
    max-width: none;
    transform-origin: center;
    pointer-events: none;
  }
  .zoom,
  .actions {
    display: flex;
    flex-wrap: wrap;
    gap: 8px;
    margin-top: 12px;
  }
  .actions {
    justify-content: flex-end;
  }
  button {
    min-width: 44px;
    min-height: var(--target);
  }
  .zoom button:not(:last-child),
  .rotate button {
    display: grid;
    place-items: center;
    width: var(--target);
    padding: 0;
  }
  .enlarged {
    display: flex;
    align-items: flex-start;
    gap: 8px;
    min-height: 1lh;
    margin: 12px 0 0;
    font-size: var(--text-label);
    color: var(--warning);
  }
  .enlarged :global(svg) {
    flex: none;
  }
  button[aria-pressed="true"] {
    border-color: var(--accent);
    color: var(--accent);
  }
</style>
