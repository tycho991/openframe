import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { createApi, UPLOAD_ANSWER_MS, UPLOAD_STALL_MS } from "./client";

/** An XMLHttpRequest whose events the test fires; the last one created is [FakeXhr.last]. */
class FakeXhr {
  static last: FakeXhr;
  upload: { onprogress?: (e: ProgressEvent) => void; onload?: () => void } = {};
  onload?: () => void;
  onerror?: () => void;
  status = 0;
  responseText = "";
  aborted = false;
  constructor() {
    FakeXhr.last = this;
  }
  open() {}
  setRequestHeader() {}
  send() {}
  abort() {
    this.aborted = true;
  }
  progress(loaded: number, total: number) {
    this.upload.onprogress?.({ lengthComputable: true, loaded, total } as ProgressEvent);
  }
  sent() {
    this.upload.onload?.();
  }
  answer(status: number, body: unknown) {
    this.status = status;
    this.responseText = JSON.stringify(body);
    this.onload?.();
  }
}

let token: string | null = "t";
const onUnauthorized = vi.fn();
const api = createApi({ tokens: { get: () => token, set: (v) => (token = v) }, onUnauthorized });
const file = new File(["x"], "a.jpg", { type: "image/jpeg" });

beforeEach(() => {
  token = "t";
  onUnauthorized.mockClear();
  vi.useFakeTimers();
  vi.stubGlobal("XMLHttpRequest", FakeXhr);
});
afterEach(() => {
  vi.unstubAllGlobals();
  vi.useRealTimers();
});

function upload(signal?: AbortSignal) {
  const result = api.upload(file, null, () => {}, signal);
  result.catch(() => {});
  return result;
}

// Spec web-admin: "Cancel and retry uploads".
describe("upload", () => {
  it("a cancel before the file is sent aborts it", async () => {
    const controller = new AbortController();
    const result = upload(controller.signal);
    FakeXhr.last.progress(10, 100);
    controller.abort();
    await expect(result).rejects.toMatchObject({ code: "upload_cancelled" });
    expect(FakeXhr.last.aborted).toBe(true);
  });

  it("a connection error before the file is sent is network", async () => {
    const result = upload();
    FakeXhr.last.onerror?.();
    await expect(result).rejects.toMatchObject({ code: "network" });
  });

  it("60 s without progress before the file is sent is network", async () => {
    const result = upload();
    await vi.advanceTimersByTimeAsync(UPLOAD_STALL_MS - 1_000);
    FakeXhr.last.progress(50, 100);
    await vi.advanceTimersByTimeAsync(UPLOAD_STALL_MS - 1_000);
    FakeXhr.last.progress(90, 100);
    await vi.advanceTimersByTimeAsync(UPLOAD_STALL_MS);
    await expect(result).rejects.toMatchObject({ code: "network" });
    expect(FakeXhr.last.aborted).toBe(true);
  });

  it("an error or no answer after the file was sent is unclear", async () => {
    const lost = upload();
    FakeXhr.last.sent();
    FakeXhr.last.onerror?.();
    await expect(lost).rejects.toMatchObject({ code: "upload_unclear" });

    const silent = upload();
    FakeXhr.last.sent();
    await vi.advanceTimersByTimeAsync(UPLOAD_ANSWER_MS - 1);
    FakeXhr.last.progress(100, 100);
    await vi.advanceTimersByTimeAsync(1);
    await expect(silent).rejects.toMatchObject({ code: "upload_unclear" });
  });

  it("a cancel after the file was sent is ignored, and the answer counts", async () => {
    const controller = new AbortController();
    const result = upload(controller.signal);
    FakeXhr.last.sent();
    controller.abort();
    expect(FakeXhr.last.aborted).toBe(false);
    FakeXhr.last.answer(201, { photos: [{ album: null }] });
    await expect(result).resolves.toMatchObject({ photos: [{ album: null }] });
  });

  // Spec web-admin: "Stale unauthorized answer".
  it("a 401 for the token it was sent with ends the pairing, one for a replaced token does not", async () => {
    const first = upload();
    FakeXhr.last.answer(401, { error: { code: "unauthorized", message: "x" } });
    await expect(first).rejects.toMatchObject({ status: 401 });
    expect(token).toBeNull();
    expect(onUnauthorized).toHaveBeenCalledOnce();
    token = "old";
    onUnauthorized.mockClear();
    const second = upload();
    token = "new";
    FakeXhr.last.answer(401, { error: { code: "unauthorized", message: "x" } });
    await expect(second).rejects.toMatchObject({ status: 401 });
    expect(token).toBe("new");
    expect(onUnauthorized).not.toHaveBeenCalled();
  });
});
