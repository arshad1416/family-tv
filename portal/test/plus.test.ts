import { describe, expect, it } from "vitest";
import { ADMIN_PAGE } from "../src/admin-page";
import { sealJson, sha256Hex } from "../src/crypto";
import worker, { type Env } from "../src/index";
import { memoryD1 } from "./d1";

const KEY = btoa(String.fromCharCode(...new Uint8Array(32).fill(7)));

/** Two profiles with a TV each (lounge on aa, cottage on bb) and an unpaired TV. */
async function setup() {
  const env = { DB: memoryD1(), CONFIG_KEY: KEY, ADMIN_TOKEN: "admin" } as unknown as Env;
  for (const id of ["aa", "bb"]) {
    await env.DB.prepare("INSERT INTO profiles (id, name, data_enc, created_at, updated_at) VALUES (?, ?, ?, 0, 0)").bind(id, id, await sealJson(KEY, { sources: [] })).run();
  }
  for (const [id, profile] of [["lounge", "aa"], ["cottage", "bb"], ["new", null]]) {
    await env.DB.prepare("INSERT INTO devices (id, token_hash, profile_id, created_at) VALUES (?, ?, ?, 0)").bind(id, await sha256Hex(`${id}-token`), profile).run();
  }
  return env;
}

const admin = (env: Env, method: string, path: string, payload?: unknown) =>
  worker.fetch(
    new Request(`https://portal.test${path}`, {
      method,
      headers: { authorization: "Bearer admin", "content-type": "application/json" },
      body: payload === undefined ? undefined : JSON.stringify(payload),
    }),
    env,
  );

const device = async (env: Env, id: string, method: "GET" | "POST", path: string) =>
  (await (await worker.fetch(new Request(`https://portal.test${path}`, { method, headers: { authorization: `Bearer ${id}-token`, "content-type": "application/json" }, body: method === "POST" ? "{}" : undefined }), env)).json()) as Record<string, unknown>;
const config = (env: Env, id: string) => device(env, id, "GET", "/api/device/config");
const heartbeat = (env: Env, id: string) => device(env, id, "POST", "/api/device/heartbeat");

describe("Family TV+ switch", () => {
  it("is off for every profile until an admin turns it on", async () => {
    const env = await setup();
    expect((await config(env, "lounge")).plus).toBe(false);
    expect((await heartbeat(env, "lounge")).plus).toBe(false);
    expect(await (await admin(env, "GET", "/api/admin/profiles/aa/plus")).json()).toEqual({ plus: false });
  });

  it("reaches that profile's TVs in config and heartbeat, and no other profile", async () => {
    const env = await setup();
    expect(await (await admin(env, "PUT", "/api/admin/profiles/aa/plus", { plus: true })).json()).toEqual({ plus: true });
    expect((await config(env, "lounge")).plus).toBe(true);
    expect((await heartbeat(env, "lounge")).plus).toBe(true);
    expect((await config(env, "cottage")).plus).toBe(false);
    expect((await heartbeat(env, "cottage")).plus).toBe(false);
    expect(await (await admin(env, "GET", "/api/admin/profiles/aa/plus")).json()).toEqual({ plus: true });
  });

  it("turns off again, for config and heartbeat", async () => {
    const env = await setup();
    await admin(env, "PUT", "/api/admin/profiles/aa/plus", { plus: true });
    expect(await (await admin(env, "PUT", "/api/admin/profiles/aa/plus", { plus: false })).json()).toEqual({ plus: false });
    expect((await config(env, "lounge")).plus).toBe(false);
    expect((await heartbeat(env, "lounge")).plus).toBe(false);
  });

  it("is never on for a TV that isn't paired", async () => {
    const env = await setup();
    await admin(env, "PUT", "/api/admin/profiles/aa/plus", { plus: true });
    expect((await config(env, "new")).plus).toBeUndefined();
    expect((await heartbeat(env, "new")).plus).toBe(false);
  });

  it("takes only true or false for a profile that exists, and only from an admin", async () => {
    const env = await setup();
    for (const plus of ["yes", 1, null, undefined]) expect((await admin(env, "PUT", "/api/admin/profiles/aa/plus", { plus })).status).toBe(400);
    expect((await admin(env, "PUT", "/api/admin/profiles/zz/plus", { plus: true })).status).toBe(404);
    expect((await admin(env, "GET", "/api/admin/profiles/zz/plus")).status).toBe(404);
    const anonymous = await worker.fetch(new Request("https://portal.test/api/admin/profiles/aa/plus", { method: "PUT", body: JSON.stringify({ plus: true }) }), env);
    expect(anonymous.status).toBe(401);
    expect(await (await admin(env, "GET", "/api/admin/profiles/aa/plus")).json()).toEqual({ plus: false });
  });

  it("is a checkbox on the profile page", () => {
    expect(ADMIN_PAGE).toContain("function mountPlus");
    expect(ADMIN_PAGE).toContain("Family TV+ is on for this profile");
    expect(ADMIN_PAGE).toContain('id="plus-card"');
  });
});
