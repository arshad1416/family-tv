import { describe, expect, it } from "vitest";
import { sealJson, sha256Hex } from "../src/crypto";
import worker, { type Env } from "../src/index";
import { memoryD1 } from "./d1";

const KEY = btoa(String.fromCharCode(...new Uint8Array(32).fill(7)));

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

async function setup(appVersion = "0.1.178") {
  const env = { DB: memoryD1(), CONFIG_KEY: KEY, ADMIN_TOKEN: "admin" } as unknown as Env;
  await env.DB.prepare("INSERT INTO profiles (id, name, data_enc, created_at, updated_at) VALUES ('aa', 'aa', ?, 0, 0)").bind(await sealJson(KEY, { sources: [] })).run();
  await env.DB.prepare("INSERT INTO devices (id, token_hash, profile_id, nickname, app_version, created_at) VALUES ('lounge', ?, 'aa', 'Lounge', ?, 0)")
    .bind(await sha256Hex("lounge-token"), appVersion)
    .run();
  return env;
}

const send = (env: Env, method: string, path: string, token: string | null, raw?: string, ip = "1.2.3.4") =>
  worker.fetch(
    new Request(`https://portal.test${path}`, {
      method,
      headers: { ...(token ? { authorization: `Bearer ${token}` } : {}), "content-type": "application/json", "cf-connecting-ip": ip },
      body: raw,
    }),
    env,
  );

const plusOf = async (env: Env) => ((await (await send(env, "GET", "/api/admin/profiles/aa/plus", "admin")).json()) as { plus: boolean }).plus;
const configPlus = async (env: Env) => ((await (await send(env, "GET", "/api/device/config", "lounge-token")).json()) as { plus: unknown }).plus;

describe("the Family TV+ switch under hostile input", () => {
  const notBooleans = [
    "null", "0", "1", "2", "-1", "1.5", '"true"', '"false"', '"TRUE"', '""', "[]", "[true]", "{}", '{"plus":true}', "[[true]]", "9e999",
    '{"__proto__":{"plus":true}}', '{"constructor":{"prototype":{"plus":true}}}', "true false", "tru", "{", "", "   ", "\u0000", '"\\u0074rue"',
  ];

  it("takes only a JSON true or false, whatever else is sent, and never changes on a refusal", async () => {
    const env = await setup();
    for (const raw of notBooleans) {
      const res = await send(env, "PUT", "/api/admin/profiles/aa/plus", "admin", `{"plus":${raw}}`);
      expect(res.status, `plus=${raw}`).toBe(400);
      expect(await plusOf(env), `plus=${raw}`).toBe(false);
    }
    for (const raw of ["", "{", "[]", "null", "1", '"plus"', '{"__proto__":{"plus":true}}', '{"constructor":{"prototype":{"plus":true}}}']) {
      const res = await send(env, "PUT", "/api/admin/profiles/aa/plus", "admin", raw);
      expect(res.status, `body=${raw}`).toBeGreaterThanOrEqual(400);
      expect(await plusOf(env), `body=${raw}`).toBe(false);
    }
    expect((await send(env, "PUT", "/api/admin/profiles/aa/plus", "admin", '{"plus":true}')).status).toBe(200);
    expect(await plusOf(env)).toBe(true);
    for (const raw of notBooleans) {
      await send(env, "PUT", "/api/admin/profiles/aa/plus", "admin", `{"plus":${raw}}`);
      expect(await plusOf(env), `plus=${raw} after on`).toBe(true);
    }
  });

  it("is never changed by a TV or a stranger, and an odd profile id finds nothing", async () => {
    const env = await setup();
    for (const token of [null, "lounge-token", "Admin", "", "adminadmin"]) {
      const res = await send(env, "PUT", "/api/admin/profiles/aa/plus", token, '{"plus":true}');
      expect([401, 403, 404], `token=${token}`).toContain(res.status);
    }
    expect(await plusOf(env)).toBe(false);
    for (const id of ["zz", "AA", "aa%20", "aa/../bb", "__proto__", "0", "a".repeat(5000)]) {
      const res = await send(env, "PUT", `/api/admin/profiles/${id}/plus`, "admin", '{"plus":true}');
      expect(res.status, id).toBeGreaterThanOrEqual(400);
    }
    expect(await plusOf(env)).toBe(false);
  });

  it("reaches a TV only as a real boolean, whatever is stored", async () => {
    const env = await setup();
    for (const stored of [0, 1, 2, -1, 100]) {
      await env.DB.prepare("UPDATE profiles SET plus = ?").bind(stored).run();
      const value = await configPlus(env);
      expect(typeof value, `stored ${String(stored)}`).toBe("boolean");
      expect(value, `stored ${String(stored)}`).toBe(stored === 1);
    }
  });
});

describe("a move's settings under hostile input", () => {
  const rand = seeded(42);
  const text = () => ["", "a", "\u0000", "'\"", "%_", "‮", "😀", "x".repeat(300), "__proto__", "constructor", "prototype", "toString"][Math.floor(rand() * 12)];
  const value = (depth: number): unknown => {
    const kind = Math.floor(rand() * (depth > 4 ? 4 : 7));
    if (kind === 0) return text();
    if (kind === 1) return Math.floor(rand() * 2000) - 1000;
    if (kind === 2) return rand() < 0.5;
    if (kind === 3) return null;
    if (kind === 4) return Array.from({ length: Math.floor(rand() * 6) }, () => value(depth + 1));
    const o: Record<string, unknown> = {};
    for (let i = 0; i < Math.floor(rand() * 6); i++) Object.defineProperty(o, text(), { value: value(depth + 1), enumerable: true, writable: true, configurable: true });
    return o;
  };
  const object = () => {
    const o: Record<string, unknown> = {};
    for (let i = 0; i < 1 + Math.floor(rand() * 8); i++) Object.defineProperty(o, text(), { value: value(0), enumerable: true, writable: true, configurable: true });
    return o;
  };

  it("hands back exactly the settings it was given, including odd keys, and nothing leaks onto other objects", async () => {
    for (let i = 0; i < 120; i++) {
      const env = await setup("0.2.101+");
      const local = object();
      const started = await send(env, "POST", "/api/device/transfer-start", "lounge-token", JSON.stringify({ local }));
      expect(started.status, `case ${i}`).toBe(200);
      const { code } = (await started.json()) as { code: string };
      const claimed = await send(env, "POST", "/api/device/transfer-claim", null, JSON.stringify({ code }));
      expect(claimed.status, `case ${i}`).toBe(200);
      const got = ((await claimed.json()) as { local: unknown }).local;
      expect(JSON.stringify(got), `case ${i}`).toBe(JSON.stringify(local));
      expect(({} as Record<string, unknown>).plus).toBeUndefined();
      expect(({} as Record<string, unknown>).constructor).toBe(Object);
    }
  });

  it("refuses what isn't a settings object and what is too large, and a refusal leaves no code behind", async () => {
    const env = await setup("0.2.101+");
    const rejected: Array<[string, number]> = [
      ['{"local":[1]}', 400], ['{"local":"x"}', 400], ['{"local":5}', 400], ['{"local":true}', 400],
      [JSON.stringify({ local: { v: "x".repeat(130 * 1024) } }), 413],
      [JSON.stringify({ local: { progress: Array.from({ length: 4000 }, (_, i) => ({ kind: "movie", sourceId: "s", itemId: String(i), updatedAt: i })) } }), 413],
    ];
    for (const [raw, status] of rejected) expect((await send(env, "POST", "/api/device/transfer-start", "lounge-token", raw)).status, raw.slice(0, 40)).toBe(status);
    expect((await env.DB.prepare("SELECT count(*) AS n FROM device_transfers").first<{ n: number }>())?.n).toBe(0);
    for (const raw of ["{", "[]", "null", "1", '"x"', "true"]) {
      const res = await send(env, "POST", "/api/device/transfer-start", "lounge-token", raw);
      expect(res.status, raw).toBe(400);
    }
    expect((await env.DB.prepare("SELECT count(*) AS n FROM device_transfers").first<{ n: number }>())?.n).toBe(0);
  });

  it("only lets the apps that move a TV start a move, whatever the version text", async () => {
    for (const [version, ok] of [["0.1.5", true], ["0.1.", true], ["0.2.101+", true], ["+", false], ["0.2.101", false], ["0.2.101 +", false], ["0.2.101++", false], ["0.2+", false], ["", false], ["+0.2.101", false], ["1.0.0", false], ["0.10.1", false]] as Array<[string, boolean]>) {
      const env = await setup(version);
      const res = await send(env, "POST", "/api/device/transfer-start", "lounge-token", "{}");
      expect(res.status, version).toBe(ok ? 200 : 409);
    }
  });
});
