import { describe, expect, it } from "vitest";
import { sealJson, sha256Hex } from "../src/crypto";
import worker, { stateEntry, type Env } from "../src/index";
import { memoryD1 } from "./d1";

const KEY = btoa(String.fromCharCode(...new Uint8Array(32).fill(7)));
const NOW = 1_800_000_000_000;

/** A small seeded generator (mulberry32), so a failing case repeats. */
function seeded(seed: number) {
  let a = seed >>> 0;
  return () => {
    a = (a + 0x6d2b79f5) >>> 0;
    let t = a;
    t = Math.imul(t ^ (t >>> 15), t | 1);
    t ^= t + Math.imul(t ^ (t >>> 7), t | 61);
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
  };
}

async function setup() {
  const env = { DB: memoryD1(), CONFIG_KEY: KEY, ADMIN_TOKEN: "admin" } as unknown as Env;
  await env.DB.prepare("INSERT INTO profiles (id, name, data_enc, created_at, updated_at) VALUES ('aa', 'aa', ?, 0, 0)").bind(await sealJson(KEY, { sources: [] })).run();
  await env.DB.prepare("INSERT INTO devices (id, token_hash, profile_id, created_at) VALUES ('lounge', ?, 'aa', 0)").bind(await sha256Hex("lounge-token")).run();
  return env;
}

const send = (env: Env, method: string, path: string, raw?: string) =>
  worker.fetch(new Request(`https://portal.test${path}`, { method, headers: { authorization: "Bearer lounge-token", "content-type": "application/json" }, body: raw }), env);
const push = (env: Env, entries: unknown) => send(env, "POST", "/api/device/state", JSON.stringify({ entries }));
const pull = async (env: Env, since = 0) =>
  (await (await send(env, "GET", `/api/device/state?since=${since}`)).json()) as { entries: { key: string; deleted: boolean; value: unknown; updatedAt: number }[]; seq: number };

describe("stateEntry under hostile input", () => {
  const hostileKeys = [
    "__proto__", "constructor", "v//channels", "v/a/b/channels", "v/a/channels/", "v/a/channels\n", "viewers\n", " viewers",
    "VIEWERS", "v/" + "a".repeat(41) + "/seen", "v/a b/seen", "v/é/favourites", "reminders\u0000", "../viewers", "v/a/../channels", "", "viewers|reminders",
  ];

  it("takes only the keys a TV may keep", () => {
    for (const key of hostileKeys) expect(stateEntry({ key, value: [], updatedAt: 1 }, NOW), JSON.stringify(key)).toBeNull();
    for (const key of ["viewers", "reminders", "v/a/favourites", "v/__proto__/channels", "v/a-b_c/channels", `v/${"a".repeat(40)}/seen`]) {
      expect(stateEntry({ key, value: [], updatedAt: 1 }, NOW)?.key).toBe(key);
    }
  });

  it("skips anything that is not an entry, whatever it is", () => {
    const junk: unknown[] = [null, undefined, 0, 1, "viewers", true, [], [1], {}, { key: 1 }, { key: ["viewers"], value: 1, updatedAt: 1 }, { key: "viewers" }, { key: "viewers", value: 1 }];
    for (const v of junk) expect(stateEntry(v, NOW), JSON.stringify(v)).toBeNull();
  });

  it("refuses times that are not whole numbers from zero up, and holds the future back to now plus the slack", () => {
    for (const updatedAt of [0, -1, NaN, Infinity, "5", null, [], {}, true, 0.4]) {
      expect(stateEntry({ key: "viewers", value: [], updatedAt }, NOW), String(updatedAt)).toBeNull();
    }
    expect(stateEntry({ key: "viewers", value: [], updatedAt: 1.9 }, NOW)?.updatedAt).toBe(1);
    expect(stateEntry({ key: "viewers", value: [], updatedAt: Number.MAX_SAFE_INTEGER }, NOW)!.updatedAt).toBeLessThanOrEqual(NOW + 5 * 60 * 1000);
    expect(stateEntry({ key: "viewers", deleted: true, updatedAt: 9e15 }, NOW)!.updatedAt).toBeLessThanOrEqual(NOW + 5 * 60 * 1000);
  });

  it("keeps a value under 64 KB and drops a bigger one, and a value JSON can't write", () => {
    expect(stateEntry({ key: "viewers", value: "x".repeat(64 * 1024 - 2), updatedAt: 1 }, NOW)).not.toBeNull();
    expect(stateEntry({ key: "viewers", value: "x".repeat(64 * 1024), updatedAt: 1 }, NOW)).toBeNull();
    expect(stateEntry({ key: "viewers", value: Array.from({ length: 40_000 }, () => 1), updatedAt: 1 }, NOW)).toBeNull();
    const cyclic: Record<string, unknown> = {};
    cyclic.me = cyclic;
    expect(() => stateEntry({ key: "viewers", value: cyclic, updatedAt: 1 }, NOW)).toThrow();
  });

  it("keeps a __proto__ key in a value as plain data, not as the object's prototype", () => {
    const parsed = JSON.parse('{"key":"reminders","value":{"__proto__":{"admin":true},"a":1},"updatedAt":7}');
    const e = stateEntry(parsed, NOW)!;
    expect(JSON.parse(e.value)).toEqual(JSON.parse('{"__proto__":{"admin":true},"a":1}'));
    expect(({} as { admin?: boolean }).admin).toBeUndefined();
  });

  it("treats a tombstone as a deletion whatever value it carries", () => {
    const e = stateEntry({ key: "v/a/seen", deleted: true, value: [1, 2], updatedAt: 5 }, NOW)!;
    expect(e).toMatchObject({ deleted: true, value: "null", updatedAt: 5 });
    expect(stateEntry({ key: "v/a/seen", deleted: "true", updatedAt: 5 }, NOW)).toBeNull();
  });
});

describe("pushing state under hostile input", () => {
  it("answers a body that is not an object, or entries that are not a short list, with 400 and saves nothing", async () => {
    const env = await setup();
    for (const raw of ["null", "[]", "1", '"x"', "{", "", '{"entries":null}', '{"entries":{}}', '{"entries":"viewers"}', `{"entries":${JSON.stringify(Array.from({ length: 51 }, () => ({})))}}`]) {
      expect((await send(env, "POST", "/api/device/state", raw)).status, raw.slice(0, 40)).toBe(400);
    }
    expect((await pull(env)).entries).toEqual([]);
  });

  it("saves the good entries of a mixed push and says how many it skipped", async () => {
    const env = await setup();
    const res = await push(env, [{ key: "viewers", value: [{ id: "a", name: "A" }], updatedAt: 10 }, null, { key: "__proto__", value: 1, updatedAt: 1 }, 7, { key: "reminders", value: [], updatedAt: -3 }]);
    expect(res.status).toBe(200);
    expect(await res.json()).toMatchObject({ saved: 1, skipped: 4, rejected: 0 });
    expect((await pull(env)).entries.map((e) => e.key)).toEqual(["viewers"]);
  });

  it("takes fifty entries a push at most, 200 live keys, and never loses the ones it has", async () => {
    const env = await setup();
    for (let batch = 0; batch < 5; batch++) {
      const entries = Array.from({ length: 50 }, (_, i) => ({ key: `v/k${batch * 50 + i}/seen`, value: [1], updatedAt: 100 }));
      expect((await push(env, entries)).status).toBe(200);
    }
    const page = await pull(env);
    expect(page.entries.length).toBe(200);
    expect(new Set(page.entries.map((e) => e.key)).size).toBe(200);
    expect(await (await push(env, [{ key: "v/more/seen", value: [1], updatedAt: 100 }])).json()).toMatchObject({ saved: 0, rejected: 1 });
    // A key already held can still change, and a deletion still goes through.
    expect(await (await push(env, [{ key: "v/k0/seen", value: [2], updatedAt: 200 }, { key: "v/k1/seen", deleted: true, updatedAt: 200 }])).json()).toMatchObject({ saved: 2, rejected: 0 });
  });

  it("holds a far-future time to the slack, so a TV with a wrong clock can't win forever", async () => {
    const env = await setup();
    await push(env, [{ key: "reminders", value: ["wrong clock"], updatedAt: 9e15 }]);
    const first = await pull(env);
    expect(first.entries[0].updatedAt).toBeLessThanOrEqual(Date.now() + 5 * 60 * 1000 + 1000);
    // The clamp follows the portal's clock, so a push in the same millisecond would tie with the first.
    await new Promise((resolve) => setTimeout(resolve, 5));
    await push(env, [{ key: "reminders", value: ["later"], updatedAt: Date.now() + 10 * 60 * 1000 }]);
    expect((await pull(env)).entries.find((e) => e.key === "reminders")!.value).toEqual(["later"]);
  });

  it("converges to the latest change whatever the order of arrival, and an older change never overwrites", async () => {
    for (let seed = 1; seed <= 20; seed++) {
      const rnd = seeded(seed);
      const env = await setup();
      const keys = ["viewers", "reminders", "v/a/favourites", "v/a/channels", "v/b/seen"];
      const writes = Array.from({ length: 40 }, (_, n) => ({ key: keys[Math.floor(rnd() * keys.length)], deleted: rnd() < 0.2, value: [n], updatedAt: Date.now() - 3_600_000 + Math.floor(rnd() * 500) * 2 + 1 }));
      for (const w of writes) await push(env, [w.deleted ? { key: w.key, deleted: true, updatedAt: w.updatedAt } : { key: w.key, value: w.value, updatedAt: w.updatedAt }]);
      const got = new Map((await pull(env)).entries.map((e) => [e.key, e]));
      for (const key of keys) {
        const mine = writes.filter((w) => w.key === key);
        if (!mine.length) continue;
        const top = Math.max(...mine.map((w) => w.updatedAt));
        // A tie keeps the first to arrive.
        const winner = mine.find((w) => w.updatedAt === top)!;
        expect(got.get(key)!.updatedAt, `seed ${seed} ${key}`).toBe(top);
        expect(got.get(key)!.deleted, `seed ${seed} ${key}`).toBe(winner.deleted);
        if (!winner.deleted) expect(got.get(key)!.value, `seed ${seed} ${key}`).toEqual(winner.value);
      }
    }
  });

  it("tells a TV whose clock ran behind what won, so it can drop its own copy, and keeps the winner as it was", async () => {
    const env = await setup();
    await push(env, [{ key: "reminders", value: ["later"], updatedAt: 9_000 }]);
    const first = await pull(env);
    await push(env, [{ key: "reminders", value: ["behind"], updatedAt: 8_000 }, { key: "reminders", deleted: true, updatedAt: 9_000 }]);
    const next = await pull(env, first.seq);
    expect(next.seq).toBeGreaterThan(first.seq);
    expect(next.entries).toEqual([{ key: "reminders", deleted: false, value: ["later"], updatedAt: 9_000 }]);
  });

  it("gives a pull's seq numbers that only go up, and a bad since reads as zero", async () => {
    const env = await setup();
    let last = 0;
    for (let i = 1; i <= 8; i++) {
      await push(env, [{ key: "reminders", value: [i], updatedAt: i * 10 }]);
      const page = await pull(env, last);
      expect(page.seq).toBeGreaterThanOrEqual(last);
      last = page.seq;
    }
    for (const since of ["-5", "abc", "1e999", "", "NaN", "0x10"]) {
      expect((await send(env, "GET", `/api/device/state?since=${since}`)).status, since).toBe(200);
    }
  });
});
