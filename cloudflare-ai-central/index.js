/**
 * Shared AI Central Service — FastKeysWork first, other projects reserved.
 * No API token is embedded in the Android application.
 */
const MODEL = "@cf/zai-org/glm-4.7-flash";
const MAX_INPUT = 240;

const corsHeaders = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Methods": "POST, OPTIONS, GET",
  "Access-Control-Allow-Headers": "Content-Type",
  "Cache-Control": "no-store",
};

function json(data, status = 200) {
  return new Response(JSON.stringify(data), {
    status,
    headers: { ...corsHeaders, "Content-Type": "application/json; charset=utf-8" },
  });
}

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    if (request.method === "OPTIONS") return new Response(null, { headers: corsHeaders });
    if (request.method === "GET" && url.pathname === "/health") {
      return json({ ok: true, service: "AI Central Service", status: "ready", activeProject: "fastkeyswork" });
    }
    if (request.method !== "POST" || url.pathname !== "/v1/ai") {
      return json({ ok: false, error: "مسیر درخواست شناخته نشد." }, 404);
    }

    // Approximate per-IP throttling at the edge. Configure RATE_LIMITER in wrangler.toml.
    const ip = request.headers.get("CF-Connecting-IP") || "unknown";
    if (env.RATE_LIMITER) {
      const rate = await env.RATE_LIMITER.limit({ key: ip });
      if (!rate.success) return json({ ok: false, error: "تعداد درخواست‌ها زیاد است؛ کمی بعد دوباره تلاش کنید." }, 429);
    }

    const declaredLength = Number(request.headers.get("Content-Length") || 0);
    if (declaredLength > 4096) return json({ ok: false, error: "درخواست بیش از اندازه بزرگ است." }, 413);

    let body;
    try { body = await request.json(); }
    catch { return json({ ok: false, error: "بدنه JSON معتبر نیست." }, 400); }

    const project = String(body.project || "").toLowerCase();
    const task = String(body.task || "").toLowerCase();
    if (project !== "fastkeyswork" || task !== "keyboard_suggestions") {
      return json({ ok: false, error: "این پروژه یا قابلیت هنوز در سرویس فعال نشده است." }, 501);
    }
    const input = String(body.input || "").trim().slice(-MAX_INPUT);
    if (input.length < 2) return json({ ok: false, error: "متن ورودی کوتاه یا خالی است." }, 400);

    try {
      const result = await env.AI.run(MODEL, {
        messages: [
          {
            role: "system",
            content: "You are the live suggestion engine for a Persian and English Android keyboard. Continue the user's text with exactly three short, natural next-word or next-phrase suggestions. Preserve the input language and script; do not translate. Make suggestions context-aware and concise. Do not repeat the input. Return ONLY valid JSON in this exact shape: {\"suggestions\":[\"...\",\"...\",\"...\"]}. No markdown and no explanation."
          },
          { role: "user", content: input }
        ],
        max_tokens: 120,
        temperature: 0.35,
      });
      const raw = typeof result === "string" ? result : (result?.response || result?.output || "");
      let suggestions = [];
      try {
        const match = String(raw).match(/\{[\s\S]*\}/);
        if (match) {
          const parsed = JSON.parse(match[0]);
          if (Array.isArray(parsed.suggestions)) suggestions = parsed.suggestions;
        }
      } catch (_) {}
      if (!suggestions.length) {
        suggestions = String(raw).split(/\r?\n/).map(x => x.replace(/^\s*(?:[-*•]|\d+[.)])\s*/, "").trim()).filter(Boolean);
      }
      suggestions = [...new Set(suggestions.map(x => String(x).trim()).filter(Boolean))].slice(0, 3);
      if (!suggestions.length) return json({ ok: false, error: "مدل پاسخ قابل استفاده تولید نکرد." }, 502);
      return json({ ok: true, project, task, model: MODEL, suggestions });
    } catch (error) {
      // Do not return provider internals or user text in error messages.
      return json({ ok: false, error: "سرویس هوش مصنوعی موقتاً در دسترس نیست." }, 503);
    }
  },
};
