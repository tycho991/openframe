import { describe, expect, it, vi } from "vitest";
import { ApiError, createApi, type TokenStore } from "./client";

function memoryTokens(initial: string | null = null): TokenStore {
  let t = initial;
  return { get: () => t, set: (v) => (t = v) };
}

function respond(status: number, body?: unknown): Response {
  return new Response(body === undefined ? null : JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json" },
  });
}

describe("API client", () => {
  it("sends the token as Bearer", async () => {
    const fetch = vi.fn(async () =>
      respond(200, { libraryVersion: 1, settingsVersion: 2, transitionFallback: false }),
    );
    const api = createApi({ tokens: memoryTokens("abc"), onUnauthorized: () => {}, fetch });
    await api.state();
    expect(fetch).toHaveBeenCalledWith(
      "/api/v1/state",
      expect.objectContaining({ headers: expect.objectContaining({ Authorization: "Bearer abc" }) }),
    );
  });

  it("discards the token on 401 and opens the pairing dialog", async () => {
    const tokens = memoryTokens("old");
    const onUnauthorized = vi.fn();
    const api = createApi({
      tokens,
      onUnauthorized,
      fetch: async () => respond(401, { error: { code: "unauthorized", message: "x" } }),
    });
    await expect(api.settings()).rejects.toMatchObject({ status: 401 });
    expect(tokens.get()).toBeNull();
    expect(onUnauthorized).toHaveBeenCalledOnce();
  });

  // Spec web-admin: "Stale unauthorized answer".
  it("a 401 for a token replaced meanwhile keeps the new token and the pairing", async () => {
    const tokens = memoryTokens("old");
    const onUnauthorized = vi.fn();
    let answer!: (r: Response) => void;
    const api = createApi({
      tokens,
      onUnauthorized,
      fetch: () => new Promise<Response>((resolve) => (answer = resolve)),
    });
    const pending = api.settings();
    tokens.set("new");
    answer(respond(401, { error: { code: "unauthorized", message: "x" } }));
    await expect(pending).rejects.toMatchObject({ status: 401 });
    expect(tokens.get()).toBe("new");
    expect(onUnauthorized).not.toHaveBeenCalled();
  });

  it("pairs with a secret from a pairing link and keeps the token", async () => {
    const tokens = memoryTokens();
    let body: unknown;
    const fetch = vi.fn(async (_: RequestInfo | URL, init?: RequestInit) => {
      body = init?.body;
      return respond(201, { token: "t1", client: { id: "c", name: "Firefox on Android" } });
    });
    const api = createApi({ tokens, onUnauthorized: () => {}, fetch });
    await api.pairWithSecret("AbCdEfGhIjKlMnOpQrSt_-");
    expect(body).toBe('{"secret":"AbCdEfGhIjKlMnOpQrSt_-"}');
    expect(tokens.get()).toBe("t1");
  });

  it("does not open the dialog again on a wrong code", async () => {
    const onUnauthorized = vi.fn();
    const api = createApi({
      tokens: memoryTokens(),
      onUnauthorized,
      fetch: async () => respond(401, { error: { code: "invalid_code", message: "falsch" } }),
    });
    const error = await api.pair("123456").catch((e: unknown) => e);
    expect(error).toBeInstanceOf(ApiError);
    expect((error as ApiError).code).toBe("invalid_code");
    expect(onUnauthorized).not.toHaveBeenCalled();
  });

  it("stores the token after successful pairing", async () => {
    const tokens = memoryTokens();
    const fetch = vi.fn(async () =>
      respond(201, {
        token: "neu",
        client: { id: "c", name: "Firefox", pairedAt: "", lastSeenAt: "", current: true },
      }),
    );
    const api = createApi({ tokens, onUnauthorized: () => {}, fetch });
    await api.pair("123456", "Laptop");
    expect(tokens.get()).toBe("neu");
    expect(JSON.parse((fetch.mock.calls[0] as unknown as [string, RequestInit])[1].body as string)).toEqual({
      code: "123456",
      deviceName: "Laptop",
    });
  });

  it("returns errors per field", async () => {
    const api = createApi({
      tokens: memoryTokens("t"),
      onUnauthorized: () => {},
      fetch: async () =>
        respond(400, {
          error: { code: "validation_failed", message: "x", fields: { intervalSeconds: "5 bis 86400" } },
        }),
    });
    const error = (await api.patchSettings({ intervalSeconds: 1 }).catch((e: unknown) => e)) as ApiError;
    expect(error.fields).toEqual({ intervalSeconds: "5 bis 86400" });
  });

  it("builds the photo list query", async () => {
    const fetch = vi.fn(async () => respond(200, { items: [], total: 0, nextCursor: null }));
    const api = createApi({ tokens: memoryTokens("t"), onUnauthorized: () => {}, fetch });
    await api.photos({ album: "holiday & co", visible: false, cursor: null, limit: 50 });
    expect((fetch.mock.calls[0] as unknown as [string])[0]).toBe(
      "/api/v1/photos?album=holiday+%26+co&visible=false&limit=50",
    );
    await api.photos({ album: "holiday/2024", subalbums: false });
    expect((fetch.mock.calls[1] as unknown as [string])[0]).toBe(
      "/api/v1/photos?album=holiday%2F2024&subalbums=false",
    );
  });

  it("asks for the photos without an album with an explicit flag", async () => {
    const fetch = vi.fn(async () => respond(200, { items: [], total: 0, nextCursor: null }));
    const api = createApi({ tokens: memoryTokens("t"), onUnauthorized: () => {}, fetch });
    await api.photos({ noalbum: true, visible: false });
    expect((fetch.mock.calls[0] as unknown as [string])[0]).toBe("/api/v1/photos?noalbum=true&visible=false");
  });

  it("hands the signal of a photo list request to fetch, so that it can be aborted", async () => {
    const fetch = vi.fn(async (_: RequestInfo | URL, init?: RequestInit) => {
      expect(init?.signal).toBe(controller.signal);
      return respond(200, { items: [], total: 0, nextCursor: null });
    });
    const controller = new AbortController();
    const api = createApi({ tokens: memoryTokens("t"), onUnauthorized: () => {}, fetch });
    await api.photos({ album: "holiday" }, controller.signal);
    expect(fetch).toHaveBeenCalledOnce();
  });

  it("returns the whole album list with the counts without an album", async () => {
    const list = {
      albums: [
        { name: "holiday", count: 3, visibleCount: 2, hidden: false, overridesParent: false, cover: null },
      ],
      noAlbum: { count: 4, visibleCount: 1 },
    };
    const fetch = vi.fn(async () => respond(200, list));
    const api = createApi({ tokens: memoryTokens("t"), onUnauthorized: () => {}, fetch });
    expect(await api.albums()).toEqual(list);
  });

  it("switches an album by its path in the body and returns the whole list", async () => {
    const list = {
      albums: [
        {
          name: "holiday/2024",
          count: 1,
          visibleCount: 1,
          hidden: false,
          overridesParent: true,
          cover: null,
        },
      ],
      noAlbum: { count: 2, visibleCount: 2 },
    };
    const fetch = vi.fn(async () => respond(200, list));
    const api = createApi({ tokens: memoryTokens("t"), onUnauthorized: () => {}, fetch });
    expect(await api.setAlbumHidden("holiday/2024", false)).toEqual(list);
    const [url, init] = fetch.mock.calls[0] as unknown as [string, RequestInit];
    expect(url).toBe("/api/v1/albums");
    expect(init.method).toBe("PATCH");
    expect(JSON.parse(init.body as string)).toEqual({ name: "holiday/2024", hidden: false });
  });

  it("switches the display with PUT", async () => {
    const fetch = vi.fn(async () =>
      respond(200, { available: true, on: false, cause: "manual", nextChange: null }),
    );
    const api = createApi({ tokens: memoryTokens("t"), onUnauthorized: () => {}, fetch });
    expect((await api.setDisplay(false)).cause).toBe("manual");
    expect(fetch).toHaveBeenCalledWith(
      "/api/v1/display",
      expect.objectContaining({ method: "PUT", body: JSON.stringify({ on: false }) }),
    );
  });
});

// Spec web-admin: "Unreachable frame in the interface language".
describe("call() when the frame cannot be reached or read", () => {
  const api = (fetch: typeof globalThis.fetch) =>
    createApi({ tokens: memoryTokens("abc"), onUnauthorized: () => {}, fetch });

  it("a fetch that rejects is the error network, not the browser's text", async () => {
    const failing = api(async () => {
      throw new TypeError("Failed to fetch");
    });
    const e: unknown = await failing.settings().catch((x: unknown) => x);
    expect(e).toBeInstanceOf(ApiError);
    expect(e).toMatchObject({ status: 0, code: "network" });
  });

  it("an HTML page instead of JSON is the error network, also with 200", async () => {
    const proxy = api(async () => new Response("<html>Login</html>", { status: 200 }));
    await expect(proxy.settings()).rejects.toMatchObject({ status: 0, code: "network" });
  });

  it("a body that breaks off is the error network", async () => {
    const broken = api(
      async () =>
        new Response(
          new ReadableStream({
            start(controller) {
              controller.error(new TypeError("network error"));
            },
          }),
          { status: 200 },
        ),
    );
    await expect(broken.settings()).rejects.toMatchObject({ status: 0, code: "network" });
  });

  it("takes the waiting time from Retry-After", async () => {
    const locked = (headers: Record<string, string>) =>
      api(
        async () =>
          new Response(JSON.stringify({ error: { code: "locked", message: "Try again in 5 s" } }), {
            status: 429,
            headers: { "Content-Type": "application/json", ...headers },
          }),
      );
    await expect(locked({ "Retry-After": "1200" }).pair("123456")).rejects.toMatchObject({
      code: "locked",
      retryAfter: 1200,
    });
    await expect(locked({}).pair("123456")).rejects.toMatchObject({ code: "locked", retryAfter: null });
  });
});
