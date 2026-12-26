const JSON_HEADERS = { "content-type": "application/json; charset=utf-8", "cache-control": "no-store" };

function json(data, status = 200) {
  return new Response(JSON.stringify(data), { status, headers: JSON_HEADERS });
}

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    if (request.method === "OPTIONS") {
      return new Response(null, { status: 204, headers: {
        "access-control-allow-origin": "*",
        "access-control-allow-methods": "POST, GET, OPTIONS",
        "access-control-allow-headers": "authorization, content-type",
        "access-control-max-age": "86400"
      }});
    }
    if (request.method === "GET" && url.pathname === "/health") {
      return json({ ok: true, service: "AI Amir Gemini gateway", configured: Boolean(env.GEMINI_API_KEY && env.APP_ACCESS_TOKEN) });
    }
    if (request.method !== "POST" || url.pathname !== "/v1/chat") return json({ error: "Not found" }, 404);
    if (!env.GEMINI_API_KEY || !env.APP_ACCESS_TOKEN) return json({ error: "Server is not configured" }, 503);

    const auth = request.headers.get("authorization") || "";
    const supplied = auth.startsWith("Bearer ") ? auth.slice(7) : "";
    if (!supplied || supplied !== env.APP_ACCESS_TOKEN) return json({ error: "Unauthorized" }, 401);

    let body;
    try { body = await request.json(); } catch { return json({ error: "Invalid JSON" }, 400); }
    if (!Array.isArray(body.messages) || body.messages.length < 1 || body.messages.length > 12) {
      return json({ error: "messages must contain 1 to 12 items" }, 400);
    }
    const contents = [];
    let total = 0;
    for (const item of body.messages) {
      if (!item || !["user", "model"].includes(item.role) || typeof item.text !== "string") {
        return json({ error: "Each message needs role=user|model and text" }, 400);
      }
      const text = item.text.trim();
      total += text.length;
      if (!text || text.length > 6000 || total > 16000) return json({ error: "Message is too long" }, 413);
      contents.push({ role: item.role, parts: [{ text }] });
    }

    const model = env.GEMINI_MODEL || "gemini-2.5-flash";
    const endpoint = `https://generativelanguage.googleapis.com/v1beta/models/${encodeURIComponent(model)}:generateContent`;
    let upstream;
    try {
      upstream = await fetch(endpoint, {
        method: "POST",
        headers: { "content-type": "application/json", "x-goog-api-key": env.GEMINI_API_KEY },
        body: JSON.stringify({
          systemInstruction: body.systemInstruction ? { parts: [{ text: String(body.systemInstruction).slice(0, 2000) }] } : undefined,
          contents,
          generationConfig: { maxOutputTokens: 700, temperature: 0.7 }
        })
      });
    } catch {
      return json({ error: "Gemini service is temporarily unreachable" }, 502);
    }
    const payload = await upstream.json().catch(() => ({}));
    if (!upstream.ok) {
      return json({ error: "Gemini request failed", upstreamStatus: upstream.status }, 502);
    }
    const answer = (payload.candidates?.[0]?.content?.parts || [])
      .map(part => typeof part.text === "string" ? part.text : "")
      .join("").trim();
    if (!answer) return json({ error: "Gemini returned no text" }, 502);
    return json({ answer, model });
  }
};
