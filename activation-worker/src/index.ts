export interface Env {
  DB: D1Database;
  ADMIN_SECRET: string;
}

const json = (data: unknown, status = 200) =>
  new Response(JSON.stringify(data), { status, headers: { "content-type": "application/json; charset=utf-8", "cache-control": "no-store" } });

async function hash(value: string): Promise<string> {
  const bytes = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(value.trim().toUpperCase()));
  return [...new Uint8Array(bytes)].map(x => x.toString(16).padStart(2, "0")).join("");
}
function cors(response: Response, origin: string | null): Response {
  const h = new Headers(response.headers);
  h.set("access-control-allow-origin", origin || "*");
  h.set("access-control-allow-methods", "GET, POST, OPTIONS");
  h.set("access-control-allow-headers", "content-type, x-admin-secret");
  h.set("vary", "Origin");
  return new Response(response.body, { status: response.status, headers: h });
}
function admin(request: Request, env: Env): boolean {
  const supplied = request.headers.get("x-admin-secret") || "";
  return supplied.length >= 32 && supplied === env.ADMIN_SECRET;
}
function makeCode(): string {
  const b = crypto.getRandomValues(new Uint8Array(12));
  const s = [...b].map(x => x.toString(16).padStart(2, "0")).join("").toUpperCase();
  return s.match(/.{1,4}/g)!.join("-");
}

export default {
  async fetch(request: Request, env: Env): Promise<Response> {
    const origin = request.headers.get("origin");
    if (request.method === "OPTIONS") return cors(new Response(null, { status: 204 }), origin);
    try {
      const url = new URL(request.url);
      const body = request.method === "POST" ? await request.json<any>() : {};
      if (url.pathname === "/v1/status" && request.method === "POST") {
        const device = String(body.device_id || "").slice(0, 128);
        if (device.length < 8) return cors(json({ error: "invalid_device" }, 400), origin);
        const now = Date.now();
        await env.DB.prepare("INSERT OR IGNORE INTO devices(device_id, trial_started_at, created_at) VALUES(?, ?, ?)")
          .bind(device, now, now).run();
        const row = await env.DB.prepare("SELECT trial_started_at, license_expires_at, revoked FROM devices WHERE device_id = ?")
          .bind(device).first<any>();
        const activeLicense = !!row && !row.revoked && (row.license_expires_at === null || Number(row.license_expires_at) > now);
        const trialActive = !!row && now - Number(row.trial_started_at) < 86400000;
        return cors(json({ allowed: activeLicense || trialActive, trial_active: trialActive, trial_ends_at: Number(row.trial_started_at) + 86400000, license_expires_at: row.license_expires_at }), origin);
      }
      if (url.pathname === "/v1/redeem" && request.method === "POST") {
        const device = String(body.device_id || "").slice(0, 128);
        const code = String(body.code || "").trim();
        if (device.length < 8 || code.length < 12 || code.length > 64) return cors(json({ error: "invalid_input" }, 400), origin);
        const codeHash = await hash(code);
        const now = Date.now();
        const result = await env.DB.prepare("UPDATE activation_codes SET redeemed_device = ?, redeemed_at = ? WHERE code_hash = ? AND redeemed_device IS NULL AND revoked = 0 AND (valid_until IS NULL OR valid_until > ?)")
          .bind(device, now, codeHash, now).run();
        if (!result.meta.changes) return cors(json({ error: "code_invalid_or_used" }, 400), origin);
        const codeRow = await env.DB.prepare("SELECT duration_days FROM activation_codes WHERE code_hash = ?").bind(codeHash).first<any>();
        const days = Number(codeRow?.duration_days || 30);
        const expiry = days === 0 ? null : now + days * 86400000;
        await env.DB.prepare("UPDATE devices SET license_expires_at = ?, revoked = 0 WHERE device_id = ?")
          .bind(expiry, device).run();
        return cors(json({ ok: true, license_expires_at: expiry }), origin);
      }
      if (url.pathname.startsWith("/v1/admin/")) {
        if (!admin(request, env)) return cors(json({ error: "unauthorized" }, 401), origin);
        if (url.pathname === "/v1/admin/issue" && request.method === "POST") {
          const days = Number(body.duration_days);
          const count = Math.max(1, Math.min(50, Number(body.count || 1)));
          if (![7, 30, 90, 365, 0].includes(days)) return cors(json({ error: "duration_must_be_7_30_90_365_or_0" }, 400), origin);
          const issued: string[] = [];
          for (let i = 0; i < count; i++) {
            const code = makeCode();
            await env.DB.prepare("INSERT INTO activation_codes(code_hash, duration_days, created_at) VALUES(?, ?, ?)")
              .bind(await hash(code), days, Date.now()).run();
            issued.push(code);
          }
          return cors(json({ codes: issued, duration_days: days }), origin);
        }
        if (url.pathname === "/v1/admin/list" && request.method === "GET") {
          const rows = await env.DB.prepare("SELECT substr(code_hash,1,10) AS code_ref, duration_days, created_at, redeemed_at, revoked FROM activation_codes ORDER BY created_at DESC LIMIT 200").all();
          return cors(json({ codes: rows.results || [] }), origin);
        }
        if (url.pathname === "/v1/admin/revoke" && request.method === "POST") {
          const ref = String(body.code_ref || "").slice(0, 10);
          if (!ref) return cors(json({ error: "missing_code_ref" }, 400), origin);
          const result = await env.DB.prepare("UPDATE activation_codes SET revoked = 1 WHERE substr(code_hash,1,10) = ?").bind(ref).run();
          return cors(json({ revoked: result.meta.changes || 0 }), origin);
        }
      }
      return cors(json({ error: "not_found" }, 404), origin);
    } catch {
      return cors(json({ error: "server_error" }, 500), origin);
    }
  }
};
