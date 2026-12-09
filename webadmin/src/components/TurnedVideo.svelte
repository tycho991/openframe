<script lang="ts">
  import type { Presentation } from "../lib/api/client";
  import { t } from "../lib/i18n/i18n.svelte";
  import { turnWindow } from "../lib/presentation";
  import { videoObjectPosition } from "../lib/video";
  import Icon from "./Icon.svelte";

  /**
   * A video with its own rotation in the detail view (openspec change rotate-photos, decision 11). The element holds the
   * unturned picture and is turned by CSS, so the browser's controls would turn with it: it has none, and upright
   * buttons for playing and sound replace them. The display image, rendered turned by the frame, stands in as the
   * poster until the video plays.
   */
  interface Props {
    src: string;
    poster: string;
    label: string;
    rotation: number;
    /** The frame's part, in the turned picture. */
    presentation: Presentation;
  }

  let { src, poster, label, rotation, presentation }: Props = $props();
  let boxWidth = $state(0);
  let boxHeight = $state(0);
  let paused = $state(true);
  let muted = $state(true);
  let started = $state(false);
  let video: HTMLVideoElement;

  const quarter = $derived(rotation % 180 === 90);
  /** The element's size before the turn: the box's, swapped for a quarter, so it covers the box once turned. */
  const width = $derived(quarter ? boxHeight : boxWidth);
  const height = $derived(quarter ? boxWidth : boxHeight);
  /** The frame's part in the unturned video, which the element shows. */
  const position = $derived(
    videoObjectPosition({ ...turnWindow(presentation, rotation, 0), zoom: presentation.zoom }),
  );

  function toggle() {
    if (video.paused) {
      started = true;
      void video.play().catch(() => {});
    } else {
      video.pause();
    }
  }
</script>

<div class="box" bind:clientWidth={boxWidth} bind:clientHeight={boxHeight}>
  <img class="poster" src={poster} alt="" hidden={started} />
  <!-- Muted at the start like the detail view's other video, whose static `muted` keeps this check quiet; `bind:muted`
       hides it from the check. The frame's videos carry no captions to offer. -->
  <!-- svelte-ignore a11y_media_has_caption -->
  <video
    bind:this={video}
    bind:paused
    bind:muted
    {src}
    aria-label={label}
    playsinline
    preload="metadata"
    class:hidden={!started}
    style:width="{width}px"
    style:height="{height}px"
    style:left="{(boxWidth - width) / 2}px"
    style:top="{(boxHeight - height) / 2}px"
    style:transform="rotate({rotation}deg)"
    style:object-position={position}
    data-rotation={rotation}
  ></video>
  <div class="controls">
    <button
      type="button"
      aria-label={paused ? t("photos.videoPlay") : t("photos.videoPause")}
      onclick={toggle}
    >
      <Icon name={paused ? "playArrow" : "pause"} />
    </button>
    <button
      type="button"
      aria-label={muted ? t("photos.videoSoundOn") : t("photos.videoSoundOff")}
      onclick={() => (muted = !muted)}
    >
      <Icon name={muted ? "volumeOff" : "volumeUp"} />
    </button>
  </div>
</div>

<style>
  .box {
    position: absolute;
    inset: 0;
    overflow: hidden;
  }
  .poster {
    position: absolute;
    inset: 0;
    width: 100%;
    height: 100%;
    display: block;
  }
  video {
    position: absolute;
    object-fit: cover;
    transform-origin: center;
    max-width: none;
  }
  video.hidden {
    visibility: hidden;
  }
  .controls {
    position: absolute;
    left: 8px;
    bottom: 8px;
    display: flex;
    gap: 8px;
  }
  button {
    display: grid;
    place-items: center;
    width: var(--target);
    min-height: var(--target);
    padding: 0;
    border-radius: 50%;
    border: 0;
    background: var(--scrim);
    color: #fff;
  }
</style>
