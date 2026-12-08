import { describe, expect, it } from "vitest";
import { sealJson, sha256Hex } from "../src/crypto";
import worker, { type Env } from "../src/index";
import { torontoDay } from "../src/usage";
import { memoryD1 } from "./d1";

const KEY = btoa(String.fromCharCode(...new Uint8Array(32).fill(7)));

/** lounge is on a profile with usage stats on, cottage on one without. */
async function setup() {
  const env = { DB: memoryD1(), CONFIG_KEY: KEY, ADMIN_TOKEN: "admin" } as unknown as Env;
  for (const [id, data] of [["home", { sources: [], usageStats: true }], ["away", { sources: [] }]] as const) {
    await env.DB.prepare("INSERT INTO profiles (id, name, data_enc, created_at, updated_at) VALUES (?, ?, ?, 0, 0)").bind(id, id, await sealJson(KEY, data)).run();
  }
  for (const [id, profile] of [["lounge", "home"], ["cottage", "away"]]) {
    await env.DB.prepare("INSERT INTO devices (id, token_hash, nickname, profile_id, app_version, created_at) VALUES (?, ?, ?, ?, '0.2.45', 0)").bind(id, await sha256Hex(`${id}-token`), id, profile).run();
  }
  return env;
}

const post = (env: Env, device: string, path: string, payload: unknown) =>
  worker.fetch(new Request(`https://portal.test/api/device/${path}`, {
    method: "POST", headers: { authorization: `Bearer ${device}-token`, "content-type": "application/json" }, body: JSON.stringify(payload),
  }), env);
const admin = (env: Env, path: string, token = "admin") => worker.fetch(new Request(`https://portal.test${path}`, { headers: { authorization: `Bearer ${token}` } }), env);
const daily = async (env: Env) => (await env.DB.prepare("SELECT day, device_id, screen, action, value, n FROM usage_daily ORDER BY screen, action, value").all()).results;
const crashes = async (env: Env) => (await env.DB.prepare("SELECT device_id, at, app_version, trace FROM crashes ORDER BY at").all()).results;

describe("usage history", () => {
  it("rolls events up per day across pushes, and a stats-off profile writes nothing", async () => {
    const env = await setup();
    const now = Date.now(), day = torontoDay(now);
    const ev = (action: string, value?: string) => ({ at: now, screen: "player", action, value });
    await post(env, "lounge", "usage", { app: "kotlin", events: [ev("play_start", "live"), ev("play_start", "live"), ev("play_fail", "network"), { at: now, screen: "home", action: "open" }] });
    await post(env, "lounge", "usage", { app: "kotlin", events: [ev("play_start", "live")] });
    await post(env, "cottage", "usage", { app: "kotlin", events: [ev("play_start", "live")] });
    expect(await daily(env)).toEqual([
      { day, device_id: "lounge", screen: "home", action: "open", value: "", n: 1 },
      { day, device_id: "lounge", screen: "player", action: "play_fail", value: "network", n: 1 },
      { day, device_id: "lounge", screen: "player", action: "play_start", value: "live", n: 3 },
    ]);
  });

  it("stores each crash once however many heartbeats repeat it", async () => {
    const env = await setup();
    const beat = (at: number, trace: string) => post(env, "lounge", "heartbeat", { appVersion: "0.2.46", status: { lastCrash: { at, trace } } });
    await beat(1000, "0.2.45 on Shield\njava.lang.Boom");
    await beat(1000, "0.2.45 on Shield\njava.lang.Boom");
    expect(await crashes(env)).toHaveLength(1);
    await beat(2000, "weird trace");
    expect(await crashes(env)).toEqual([
      { device_id: "lounge", at: 1000, app_version: "0.2.45", trace: "0.2.45 on Shield\njava.lang.Boom" },
      { device_id: "lounge", at: 2000, app_version: "0.2.46", trace: "weird trace" },
    ]);
    expect((await post(env, "lounge", "heartbeat", { status: { lastCrash: { at: "x", trace: 5 } } })).status).toBe(200);
  });

  it("serves /api/admin/usage to the admin only", async () => {
    const env = await setup();
    const now = Date.now();
    await post(env, "lounge", "usage", { app: "kotlin", events: [{ at: now, screen: "player", action: "play_start", value: "live" }, { at: now, screen: "player", action: "play_fail", value: "decoder" }] });
    await post(env, "lounge", "heartbeat", { status: { lastCrash: { at: now - 1000, trace: "0.2.45 on Shield\nboom" } } });
    expect((await admin(env, "/api/admin/usage", "nope")).status).toBe(401);
    const u: any = await admin(env, "/api/admin/usage?days=7").then((r) => r.json());
    expect(u.days).toBe(7);
    expect(u.daily).toEqual([{ day: torontoDay(now), events: 2, plays: 1, fails: 1, errors: 0, devices: 1 }]);
    expect(u.top).toHaveLength(2);
    expect(u.perDevice).toEqual([{ deviceId: "lounge", nickname: "lounge", profileName: "home", app: "kotlin", events: 2, plays: 1, fails: 1, lastDay: torontoDay(now) }]);
    expect(u.failures).toEqual([{ action: "play_fail", value: "decoder", n: 1, devices: 1 }]);
    expect(u.crashes).toEqual([{ deviceId: "lounge", nickname: "lounge", at: now - 1000, appVersion: "0.2.45", trace: "0.2.45 on Shield\nboom" }]);
    expect(u.statsOff).toEqual(["away"]);
    expect(((await admin(env, "/api/admin/usage?days=9999").then((r) => r.json())) as any).days).toBe(30);
  });
});
