import { describe, expect, it, vi } from "vitest";
import { ApiError, type UploadResult } from "./api/client";
import { LIMITS } from "./limits";
import { Uploads, type UploadFn } from "./uploads.svelte";

const texts = {
  describe: (e: unknown) => String((e as Error).message),
  cancelled: "cancelled",
  unclear: "unclear",
};
const file = (name: string) => new File(["x"], name);
const ok = (album: string | null = null): UploadResult =>
  ({ photos: [{ album }] }) as unknown as UploadResult;

// Spec web-admin: "Cancel and retry uploads".
describe("Uploads", () => {
  it("Retry after a network error: offers to try again and uploads the file once", async () => {
    const upload = vi
      .fn<UploadFn>()
      .mockRejectedValueOnce(new ApiError(0, "network", "Network error"))
      .mockResolvedValue(ok());
    const uploads = new Uploads(upload, texts);
    uploads.add([file("a.jpg")]);
    await uploads.start(null);
    const [item] = uploads.items;
    expect(item).toMatchObject({ status: "failed", retryable: true });
    uploads.retry(item!);
    expect(item!.status).toBe("waiting");
    await uploads.start(null);
    expect(item!.status).toBe("done");
    expect(upload).toHaveBeenCalledTimes(2);
  });

  it("Sent without an answer: says so and offers no retry", async () => {
    const upload = vi.fn<UploadFn>(async (_f, _a, _p, _s, onSent) => {
      onSent();
      throw new ApiError(0, "upload_unclear", "x");
    });
    const uploads = new Uploads(upload, texts);
    uploads.add([file("a.jpg")]);
    await uploads.start(null);
    const [item] = uploads.items;
    expect(item).toMatchObject({ status: "unclear", error: "unclear", retryable: false });
    uploads.retry(item!);
    expect(item!.status).toBe("unclear");
  });

  it("a file the frame refused for its content gets no retry", async () => {
    const upload = vi.fn<UploadFn>().mockRejectedValue(new ApiError(415, "unsupported_media_type", "x"));
    const uploads = new Uploads(upload, texts);
    uploads.add([file("a.txt")]);
    await uploads.start(null);
    expect(uploads.items[0]).toMatchObject({ status: "failed", retryable: false });
  });

  it("Cancel during an upload: sent files finish, the rest are cancelled and retryable", async () => {
    const pending: {
      signal: AbortSignal;
      resolve: () => void;
      reject: (e: unknown) => void;
      sent: () => void;
    }[] = [];
    const upload = vi.fn<UploadFn>(
      (_f, _a, _p, signal, onSent) =>
        new Promise<UploadResult>((resolve, reject) => {
          // As the API does: a cancel aborts only a file that is not fully sent.
          let sent = false;
          const entry = {
            signal,
            resolve: () => resolve(ok()),
            reject,
            sent: () => {
              sent = true;
              onSent();
            },
          };
          signal.addEventListener("abort", () => {
            if (!sent) reject(new ApiError(0, "upload_cancelled", "x"));
          });
          pending.push(entry);
        }),
    );
    const uploads = new Uploads(upload, texts);
    uploads.add(["1", "2", "3", "4", "5"].map((n) => file(`${n}.jpg`)));
    const run = uploads.start(null);
    // Two at a time: the first is fully sent, the second still sending.
    await Promise.resolve();
    pending[0]!.sent();
    uploads.cancel();
    pending[0]!.resolve();
    await run;
    expect(uploads.items.map((i) => i.status)).toEqual([
      "done",
      "cancelled",
      "cancelled",
      "cancelled",
      "cancelled",
    ]);
    expect(uploads.items.slice(1).every((i) => i.retryable)).toBe(true);
    expect(uploads.finished).toBe(true);
    expect(upload).toHaveBeenCalledTimes(2);
  });

  // Spec web-admin: "Oversized video refused before the upload".
  it("a video over the limit fails when added and is never sent; an image of that size is", async () => {
    const upload = vi.fn<UploadFn>().mockResolvedValue(ok());
    const uploads = new Uploads(upload, { ...texts, describe: (e) => (e as ApiError).code });
    const big = (name: string, type: string) => {
      const f = new File(["x"], name, { type });
      Object.defineProperty(f, "size", { value: LIMITS.maxVideoBytes + 1 });
      return f;
    };
    uploads.add([big("clip.mp4", "video/mp4"), big("clip.MOV", ""), big("photo.jpg", "image/jpeg")]);
    const [video, mov, image] = uploads.items;
    expect(video).toMatchObject({ status: "failed", retryable: false });
    expect(video!.error).toBe("video_too_large");
    expect(mov).toMatchObject({ status: "failed", retryable: false });
    expect(image!.status).toBe("waiting");
    await uploads.start(null);
    expect(upload).toHaveBeenCalledOnce();
    expect(upload.mock.calls[0]![0].name).toBe("photo.jpg");
    uploads.retry(video!);
    expect(video!.status).toBe("failed");
  });
});
