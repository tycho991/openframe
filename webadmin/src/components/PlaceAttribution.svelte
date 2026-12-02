<script lang="ts">
  import { t } from "../lib/i18n/i18n.svelte";

  /** The id that a place field names in its `aria-describedby`. */
  let { id }: { id: string } = $props();
</script>

<!-- Shipped with the frame's place data; plain links, nothing is loaded from there. The full source note is in the
     licence menu (spec web-admin, "Attribution of the place data"). -->
<span class="hint" {id}>
  {t("settings.placeAttribution")} (<a href="https://www.geonames.org/" target="_blank" rel="noreferrer">
    geonames.org
  </a>),
  <a href="https://creativecommons.org/licenses/by/4.0/" target="_blank" rel="noreferrer"> CC BY 4.0 </a>;
  {t("settings.placeChanges")}
</span>

<style>
  .hint {
    margin: 0;
    font-size: var(--text-small);
  }
  /* A link in running text: taller hit area without changing the line (spec web-admin, "Touch targets"). */
  .hint a {
    padding-block: 14px;
  }
</style>
