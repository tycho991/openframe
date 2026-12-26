import { ApiError, type UploadResult } from "./api/client";
import { LIMITS } from "./limits";

export type UploadStatus = "waiting" | "uploading" | "sent" | "done" | "failed" | "cancelled" | "unclear";

export interface UploadItem {
  file: File;
  progress: number;
  status: UploadStatus;
  /** Why it did not upload, in the interface language. */
  error?: string;
  /** Whether "Try again" is offered: only for a file that never reached the frame in full. */
  retryable: boolean;
}

export type UploadFn = (
  file: File,
  album: string | null,
  onProgress: (fraction: number) => void,
  signal: AbortSignal,
  onSent: () => void,
) => Promise<UploadResult>;

const ENDED: readonly UploadStatus[] = ["done", "failed", "cancelled", "unclear"];

/** The extensions the frame takes as video, as `MediaType.VIDEO_EXTENSIONS` in `:core`. */
const VIDEO_EXTENSIONS = ["mp4", "m4v", "mov", "3gp", "webm"];

/** A video by its type or, when the browser names none, by its extension. */
function isVideoFile(file: File): boolean {
  if (file.type.startsWith("video/")) return true;
  const dot = file.name.lastIndexOf(".");
  return dot >= 0 && VIDEO_EXTENSIONS.includes(file.name.slice(dot + 1).toLowerCase());
}

/**
 * The files of the upload dialog and their uploads, two at a time (spec web-admin, "Upload in the interface", "Cancel
 * and retry uploads"; design decision 10 of `webadmin-robustness`). Cancel aborts what is not fully sent and lets what
 * is sent finish; a file that never reached the frame in full can be tried again, one that was sent without an answer
 * cannot, since the frame may have stored it.
 */
export class Uploads {
  items = $state<UploadItem[]>([]);
  running = $state(false);
  private controller: AbortController | null = null;
  private stopping = false;

  constructor(
    private readonly upload: UploadFn,
    private readonly texts: { describe: (e: unknown) => string; cancelled: string; unclear: string },
  ) {}

  /**
   * Adds files to the list. A video over the frame's limit fails here, with the text the frame's refusal would get, so
   * that none of it is sent (spec web-admin, "Oversized video refused before the upload").
   */
  add(files: Iterable<File>): void {
    for (const file of files) {
      if (isVideoFile(file) && file.size > LIMITS.maxVideoBytes) {
        const refusal = new ApiError(415, "video_too_large", "The video is larger than the frame takes");
        this.items.push({
          file,
          progress: 0,
          status: "failed",
          error: this.texts.describe(refusal),
          retryable: false,
        });
      } else {
        this.items.push({ file, progress: 0, status: "waiting", retryable: false });
      }
    }
  }

  get waiting(): boolean {
    return this.items.some((i) => i.status === "waiting");
  }

  /** Every file has its outcome and nothing runs: the dialog shows the summary. */
  get finished(): boolean {
    return !this.running && this.items.length > 0 && this.items.every((i) => ENDED.includes(i.status));
  }

  get okCount(): number {
    return this.items.filter((i) => i.status === "done").length;
  }

  get failedCount(): number {
    return this.items.filter((i) => i.status !== "done" && ENDED.includes(i.status)).length;
  }

  /** Uploads the waiting files into [album]; resolves with the albums the frame put them in, in order. */
  async start(album: string | null): Promise<(string | null)[]> {
    this.running = true;
    this.stopping = false;
    const controller = new AbortController();
    this.controller = controller;
    const queue = this.items.filter((i) => i.status === "waiting");
    // From the answers, not the typed path: the frame cleans every level of the name (design decision 8 of
    // album-groups-in-photos).
    const targets: (string | null)[] = [];
    // Two at a time: faster than one by one, without overloading the frame.
    const worker = async () => {
      for (let item = queue.shift(); item && !this.stopping; item = queue.shift()) {
        item.status = "uploading";
        item.error = undefined;
        item.retryable = false;
        try {
          const result = await this.upload(
            item.file,
            album,
            (p) => (item.progress = p),
            controller.signal,
            () => (item.status = "sent"),
          );
          for (const photo of result.photos) if (!targets.includes(photo.album)) targets.push(photo.album);
          item.status = "done";
        } catch (e) {
          this.settle(item, e);
        }
      }
    };
    await Promise.all([worker(), worker()]);
    this.running = false;
    this.controller = null;
    return targets;
  }

  private settle(item: UploadItem, e: unknown): void {
    const code = e instanceof ApiError ? e.code : null;
    if (code === "upload_cancelled") {
      item.status = "cancelled";
      item.error = this.texts.cancelled;
      item.retryable = true;
    } else if (code === "upload_unclear") {
      item.status = "unclear";
      item.error = this.texts.unclear;
      item.retryable = false;
    } else {
      item.status = "failed";
      item.error = this.texts.describe(e);
      // Only a file that never reached the frame in full: a refusal for its content stays refused.
      item.retryable = code === "network";
    }
    item.progress = 0;
  }

  /** Stops taking new files, aborts those not fully sent, and lets the sent ones finish. */
  cancel(): void {
    this.stopping = true;
    for (const item of this.items)
      if (item.status === "waiting") {
        item.status = "cancelled";
        item.error = this.texts.cancelled;
        item.retryable = true;
      }
    this.controller?.abort();
  }

  /** Offers [item] for the next start again, without choosing the file again. */
  retry(item: UploadItem): void {
    if (!item.retryable || this.running) return;
    item.status = "waiting";
    item.error = undefined;
    item.progress = 0;
    item.retryable = false;
  }
}
