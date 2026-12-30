<script lang="ts">
  import type { FramePlace, PlaceResult } from "../lib/api/client";
  import { errorText } from "../lib/i18n/errors";
  import { t } from "../lib/i18n/i18n.svelte";
  import { moveActive, placeLabel, PlaceSearch, type SearchState } from "../lib/placeSearch";
  import { api } from "../lib/session.svelte";

  /**
   * The frame's place as an ARIA combobox (design decision 8 of sun-dimming): typing asks the frame's own place
   * search after a pause, and choosing a result hands it over with its coordinates. Nothing is loaded from elsewhere.
   */
  let {
    id,
    value,
    onpick,
    invalid = false,
    describedby,
  }: {
    id: string;
    value: FramePlace | null;
    onpick: (place: FramePlace) => void;
    invalid?: boolean;
    describedby: string;
  } = $props();

  /** The stored place as text, also after "Discard changes" or a save; typing overrides it. */
  let text = $derived(value ? placeLabel(value) : "");
  let found = $state<SearchState>({ kind: "idle" });
  let active = $state(-1);
  let open = $state(false);

  const search = new PlaceSearch(
    (q, signal) => api.places(q, signal),
    (next) => {
      found = next;
      active = -1;
      open = next.kind !== "idle";
    },
  );
  $effect(() => () => search.cancel());

  const places = $derived(found.kind === "results" ? found.places : []);
  const listId = $derived(`${id}-list`);

  function pick(place: PlaceResult) {
    search.cancel();
    open = false;
    found = { kind: "idle" };
    text = placeLabel(place);
    onpick({ ...place });
  }

  /**
   * Left without a choice: the field shows the form's place again (spec "Place field without a choice"). When only the
   * window loses the focus, the input stays the active element and keeps the text.
   */
  function blur(e: FocusEvent) {
    open = false;
    if (e.currentTarget === document.activeElement) return;
    search.cancel();
    found = { kind: "idle" };
    text = value ? placeLabel(value) : "";
  }

  function keydown(e: KeyboardEvent) {
    if (e.key === "ArrowDown" || e.key === "ArrowUp") {
      if (places.length === 0) return;
      e.preventDefault();
      open = true;
      active = moveActive(active, places.length, e.key);
    } else if (e.key === "Enter" && open && active >= 0 && places[active]) {
      e.preventDefault();
      pick(places[active]!);
    } else if (e.key === "Escape" && open) {
      e.preventDefault();
      open = false;
    }
  }
</script>

<div class="place-search">
  <input
    {id}
    type="text"
    role="combobox"
    autocomplete="off"
    spellcheck="false"
    aria-autocomplete="list"
    aria-expanded={open}
    aria-controls={listId}
    aria-activedescendant={open && active >= 0 ? `${listId}-${active}` : undefined}
    aria-invalid={invalid}
    aria-describedby={describedby}
    bind:value={text}
    oninput={() => search.input(text)}
    onkeydown={keydown}
    onblur={blur}
  />
  <ul id={listId} role="listbox" hidden={!open || places.length === 0}>
    {#each places as place, i (i)}
      <!-- mousedown, not click: the input's blur would close the list first. -->
      <li
        id="{listId}-{i}"
        role="option"
        aria-selected={i === active}
        class:active={i === active}
        onmousedown={(e) => {
          e.preventDefault();
          pick(place);
        }}
      >
        {placeLabel(place)}
      </li>
    {/each}
  </ul>
  {#if open && found.kind === "results" && places.length === 0}
    <p class="hint" role="status">{t("settings.placeNone")}</p>
  {:else if found.kind === "error"}
    <p class="error" role="alert">{errorText(found.error)}</p>
  {/if}
</div>

<style>
  .place-search {
    position: relative;
  }
  ul {
    list-style: none;
    margin: var(--space-1) 0 0;
    padding: var(--space-1) 0;
    border: 1px solid var(--outline);
    border-radius: var(--radius-s);
    background: var(--surface);
    max-height: 16rem;
    overflow-y: auto;
  }
  li {
    display: flex;
    align-items: center;
    /* A touch target of 44 px (spec web-admin, "Touch targets"). */
    min-height: 44px;
    padding: 0 var(--space-3);
    cursor: pointer;
  }
  li.active,
  li:hover {
    background: var(--surface-2);
  }
</style>
