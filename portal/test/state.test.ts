import { describe, expect, it } from "vitest";
import { sealJson, sha256Hex } from "../src/crypto";
import worker, { stateEntry, type Env } from "../src/index";
import { memoryD1 } from "./d1";

const KEY = btoa(String.fromCharCode(...new Uint8Array(32).fill(7)));

async function setup() {
  const env = { DB: memoryD1(), CONFIG_KEY: KEY, ADMIN_TOKEN: "admin" } as unknown as Env;
  for (const id of ["home", "cottage"]) {
    await env.DB.prepare("INSERT INTO profiles (id, name, data_enc, created_at, updated_at) VALUES (?, ?, ?, 0, 0)").bind(id, id, await sealJson(KEY, { sources: [] })).run();
  }
  for (const [id, profile] of [["lounge", "home"], ["bedroom", "home"], ["away", "cottage"]]) {
    await env.DB.prepare("INSERT INTO devices (id, token_hash, profile_id, created_at) VALUES (?, ?, ?, 0)").bind(id, await sha256Hex(`${id}-token`), profile).run();
  }
  return env;
}

const call = (env: Env, device: string, method: string, path: string, payload?: unknown) =>
  worker.fetch(
    new Request(`https://portal.test${path}`, {
      method,
      headers: { authorization: `Bearer ${device}-token`, "content-type": "application/json" },
      body: payload === undefined ? undefined : JSON.stringify(payload),
    }),
    env,
  );

interface Page { profile: string; entries: { key: string; deleted: boolean; value: unknown; updatedAt: number }[]; seq: number; more: boolean }
const pull = async (env: Env, device: string, since = 0) => (await call(env, device, "GET", `/api/device/state?since=${since}`)).json<Page>();
const push = (env: Env, device: string, entries: unknown[]) => call(env, device, "POST", "/api/device/state", { entries });
const doc = (key: string, value: unknown, updatedAt = 1_000, extra: Record<string, unknown> = {}) => ({ key, value, updatedAt, ...extra });

describe("viewers, favourites and channel setup shared by a profile", () => {
  it("gives a TV what another TV in the profile saved, and nothing to other profiles", async () => {
    const env = await setup();
    expect((await push(env, "lounge", [doc("viewers", [{ id: "dad", name: "Dad" }]), doc("v/dad/channels", { hidden: [], groups: [] })])).status).toBe(200);
    const page = await pull(env, "bedroom");
    expect(page.profile).toBe("home");
    expect(page.entries.map((e) => e.key)).toEqual(["viewers", "v/dad/channels"]);
    expect(page.entries[0].value).toEqual([{ id: "dad", name: "Dad" }]);
    expect((await pull(env, "bedroom", page.seq)).entries).toEqual([]);
    expect((await pull(env, "away")).entries).toEqual([]);
  });

  it("keeps the later change and ignores an older one from a TV that was offline", async () => {
    const env = await setup();
    await push(env, "lounge", [doc("reminders", ["a"], 5_000)]);
    const first = await pull(env, "bedroom");
    await push(env, "bedroom", [doc("reminders", ["old"], 4_000)]);
    // The older change is not kept; the TV that sent it hears what won, so a clock that ran behind can't leave it with its own copy for good.
    const heard = await pull(env, "lounge", first.seq);
    expect(heard.entries).toHaveLength(1);
    expect(heard.entries[0]).toMatchObject({ key: "reminders", value: ["a"], updatedAt: 5_000 });
    await push(env, "bedroom", [doc("reminders", ["b"], 6_000)]);
    const next = await pull(env, "lounge", first.seq);
    expect(next.entries).toHaveLength(1);
    expect(next.entries[0]).toMatchObject({ key: "reminders", value: ["b"], updatedAt: 6_000 });
  });

  it("carries a deletion as a tombstone, and a newer save brings the key back", async () => {
    const env = await setup();
    await push(env, "lounge", [doc("v/kid/seen", { a: 1 }, 1_000)]);
    const first = await pull(env, "bedroom");
    await push(env, "lounge", [{ key: "v/kid/seen", deleted: true, updatedAt: 2_000 }]);
    const gone = await pull(env, "bedroom", first.seq);
    expect(gone.entries).toEqual([{ key: "v/kid/seen", deleted: true, value: null, updatedAt: 2_000 }]);
    await push(env, "bedroom", [doc("v/kid/seen", { b: 2 }, 3_000)]);
    expect((await pull(env, "lounge", gone.seq)).entries[0]).toMatchObject({ deleted: false, value: { b: 2 } });
  });

  it("drops tombstones older than 180 days but never the row holding the highest seq", async () => {
    const env = await setup();
    const old = Date.now() - 200 * 24 * 3600 * 1000;
    await push(env, "lounge", [{ key: "v/a/seen", deleted: true, updatedAt: old }, { key: "v/b/seen", deleted: true, updatedAt: old }, doc("reminders", [], Date.now())]);
    // Old tombstones at seq 1 and 2, a live document at seq 3: the next push drops the two tombstones.
    await push(env, "lounge", [doc("viewers", [], Date.now())]);
    const keys = (await pull(env, "bedroom")).entries.map((e) => e.key);
    expect(keys).toEqual(["reminders", "viewers"]);
    // When the old tombstone holds the highest seq it stays, so the profile's seq does not go back.
    const env2 = await setup();
    await push(env2, "lounge", [{ key: "v/a/seen", deleted: true, updatedAt: old }]);
    await push(env2, "lounge", []);
    const page = await pull(env2, "bedroom");
    expect(page.entries.map((e) => e.key)).toEqual(["v/a/seen"]);
    expect(page.seq).toBe(1);
  });

  it("tells heartbeats when there is something new to pull", async () => {
    const env = await setup();
    const seq = async () => (await (await call(env, "bedroom", "POST", "/api/device/heartbeat", {})).json<{ stateSeq: number }>()).stateSeq;
    expect(await seq()).toBe(0);
    await push(env, "lounge", [doc("viewers", [])]);
    expect(await seq()).toBe(1);
  });

  it("skips keys and values it does not accept, and refuses an oversized push", async () => {
    const env = await setup();
    const big = "x".repeat(70_000);
    const res = await push(env, "lounge", [doc("viewers", [], 1_000), doc("v/../etc/seen", 1), doc("other", 1), doc("reminders", big), { key: "reminders" }]);
    expect(await res.json()).toMatchObject({ saved: 1 });
    expect((await pull(env, "bedroom")).entries.map((e) => e.key)).toEqual(["viewers"]);
    expect((await push(env, "lounge", Array.from({ length: 51 }, () => doc("viewers", [])))).status).toBe(400);
  });

  it("stops at 200 keys but still updates the ones it has", async () => {
    const env = await setup();
    for (let i = 0; i < 4; i++) await push(env, "lounge", Array.from({ length: 50 }, (_, n) => doc(`v/k${i * 50 + n}/seen`, [], 1_000)));
    const res = await (await push(env, "lounge", [doc("v/extra/seen", []), doc("v/k0/seen", ["new"], 2_000)])).json();
    expect(res).toMatchObject({ saved: 1, rejected: 1 });
    expect((await pull(env, "bedroom")).entries.find((e) => e.key === "v/k0/seen")?.value).toEqual(["new"]);
  });

  it("refuses unpaired TVs and caps a TV clock that runs ahead", async () => {
    const env = await setup();
    await env.DB.prepare("INSERT INTO devices (id, token_hash, created_at) VALUES ('new', ?, 0)").bind(await sha256Hex("new-token")).run();
    expect((await pull(env, "new")).entries).toBeUndefined();
    const now = 1_000_000;
    expect(stateEntry(doc("viewers", [], now + 86_400_000), now)!.updatedAt).toBe(now + 5 * 60 * 1000);
    expect(stateEntry({ key: "viewers", updatedAt: 0, value: [] }, now)).toBeNull();
  });
});
