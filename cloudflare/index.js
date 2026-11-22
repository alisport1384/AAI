// index.js — IronPin & Qwen Master Scanner API on Cloudflare Edge

import ironpinBatch from "../app/src/main/assets/ironpin_batch_master.json" assert { type: "json" };
import qwenBatchBB9E from "../app/src/main/assets/qwen_batch_bb9e0626.json" assert { type: "json" };

const STEEL_FAMILIES = [
  "ورق", "میلگرد", "تیرآهن", "نبشی", "ناودانی", "سپری",
  "پروفیل", "لوله", "بولت", "تسمه", "چهارپهلو", "مفتول",
  "مش جوشی", "توری", "رابیتس", "شمش", "قراضه", "میلگرد بستر",
  "تیرچه", "مواد اولیه فولاد"
];

const KNOWLEDGE_FEEDS = {
  hushyar_knowledge: "https://qwen.alisport0.qzz.io/api/hushyar",
  qwen_knowledge: "https://qwen.alisport0.qzz.io/api/qwen",
  report_all: "https://qwen.alisport0.qzz.io/api/report/all?target=ironpin",
  ironpin_quotes: "https://qwen.alisport0.qzz.io/api/ironpin",
  ironpin_sources: "https://qwen.alisport0.qzz.io/api/sources",
  scanner_health: "https://qwen.alisport0.qzz.io/api/health",
  scanner_panel: "https://qwen.alisport0.qzz.io/"
};

function directoryHtml() {
  const feedRows = Object.entries(KNOWLEDGE_FEEDS)
    .map(([id, url]) => `<tr><td>${id}</td><td><a href="${url}">${url}</a></td></tr>`)
    .join("");
  return `<!doctype html>
<html lang="fa" dir="rtl"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>لینک‌های دانش — IronPin × Qwen</title>
<style>
 body{font-family:system-ui,Tahoma,sans-serif;margin:2rem auto;max-width:52rem;padding:0 1rem;line-height:1.9;color:#122}
 h1{font-size:1.4rem} table{width:100%;border-collapse:collapse;font-size:.95rem}
 td,th{border:1px solid #ccd;padding:.5rem .7rem;text-align:left;word-break:break-all}
 th{background:#eef2f7} a{color:#06c} .note{background:#fff8e6;border:1px solid #e7d9a0;padding:.7rem 1rem;border-radius:8px;font-size:.9rem}
</style></head><body>
<h1>لینک‌های دقیق دانش برای تغذیهٔ مدل</h1>
<p class="note">هر لینک مستقیم و بدون توکن است؛ JSON فشرده و بدون تورفتگی برمی‌گرداند. رجیستری ماشینی: <code>GET /</code> با هدر <code>Accept: application/json</code>.</p>
<table><tr><th>شناسه</th><th>لینک</th></tr>${feedRows}</table>
<h1 style="font-size:1.1rem;margin-top:2rem">مسیرهای داخلی این ورکر</h1>
<table><tr><th>مسیر</th><th>توضیح</th></tr>
<tr><td>/api/report/batch/ironpin-master</td><td>بچ ۲۰ خانوادهٔ IronPin (ironpin-batch-v1)</td></tr>
<tr><td>/api/report/batch/bb9e0626-ef04-4c81-a715-d494045b7a77</td><td>بچ Qwen (bb9e0626)</td></tr>
<tr><td>POST /api/scan</td><td>اسکن زندهٔ متن (ironpin-scan-results-v1)</td></tr>
</table></body></html>`;
}

const KNOWN_CITIES = [
  "مشهد", "اصفهان", "تهران", "تبریز", "شیراز", "اهواز",
  "کرمان", "یزد", "رشت", "ساری", "اراک", "قزوین", "بناب", "نیشابور"
];

function jsonResponse(data, status = 200) {
  return new Response(JSON.stringify(data, null, 2), {
    status,
    headers: {
      "Content-Type": "application/json; charset=utf-8",
      "Access-Control-Allow-Origin": "*",
      "Access-Control-Allow-Methods": "GET, POST, OPTIONS",
      "Access-Control-Allow-Headers": "Content-Type, Authorization",
      "Cache-Control": "public, max-age=300"
    }
  });
}

function scanText(text, url = "https://ironpin.ir/live-scan") {
  const lines = text.split("\n").map(s => s.trim()).filter(s => s.length >= 10);
  const candidates = [];

  for (let i = 0; i < lines.length; i++) {
    const line = lines[i];
    const family = STEEL_FAMILIES.find(f => line.includes(f));
    if (!family) continue;

    // Price extraction regex
    const match = line.match(/(?:[0-9]{1,3}(?:[,.٬][0-9]{3})+|[0-9]{4,8})\s*(?:تومان|تومن)?/);
    let amount = null;
    let amountRaw = "";
    if (match) {
      const numStr = match[0].replace(/[^0-9]/g, "");
      const num = parseInt(numStr, 10);
      if (num >= 1000 && num <= 50000000) {
        amount = num;
        amountRaw = `${num.toLocaleString("fa-IR")} تومان`;
      }
    }

    const city = KNOWN_CITIES.find(c => line.includes(c)) || "نامشخص";
    const status = amount ? "اعلام فروشنده؛ موجود" : "کاندید شناسایی‌شده؛ نیازمند استعلام";

    candidates.push({
      id: `ironpin:edge:${Date.now()}:${i}`,
      family,
      title: line.slice(0, 150),
      seller: "انبار عمومی",
      seller_city: city,
      material: line.includes("گالوانیزه") ? "گالوانیزه" : line.includes("استیل") ? "استیل" : "فولاد کربنی",
      kind: family,
      unit: line.includes("شاخه") ? "piece" : line.includes("برگ") ? "sheet" : "kg",
      amount,
      amount_raw: amountRaw,
      currency: amount ? "تومان" : "نامشخص",
      source_url: url,
      source_date_raw: "امروز",
      status,
      prices: amount ? { kg: amount, ton: amount * 1000 } : {}
    });
  }
  return candidates;
}

export default {
  async fetch(request, env, ctx) {
    if (request.method === "OPTIONS") {
      return new Response(null, {
        headers: {
          "Access-Control-Allow-Origin": "*",
          "Access-Control-Allow-Methods": "GET, POST, OPTIONS",
          "Access-Control-Allow-Headers": "Content-Type, Authorization"
        }
      });
    }

    const url = new URL(request.url);
    const pathname = url.pathname;

    // Route 1: IronPin Master Batch
    if (pathname === "/api/report/batch/ironpin-master" || pathname === "/ironpin-master") {
      return jsonResponse(ironpinBatch);
    }

    // Route 2: Qwen RAG Batch
    if (pathname === "/api/report/batch/bb9e0626-ef04-4c81-a715-d494045b7a77") {
      return jsonResponse(qwenBatchBB9E);
    }

    // Route 3: Live Scanner Endpoint
    if (pathname === "/api/scan" && request.method === "POST") {
      try {
        const body = await request.json();
        const text = body.text || body.content || "";
        const sourceUrl = body.url || "https://ironpin.ir/scanner";
        const candidates = scanText(text, sourceUrl);
        return jsonResponse({
          format: "ironpin-scan-results-v1",
          count: candidates.length,
          candidates
        });
      } catch (e) {
        return jsonResponse({ error: "Invalid JSON body" }, 400);
      }
    }

    // Route 4: Health Check & Directory — HTML for browsers, JSON for APIs.
    const accept = request.headers.get("accept") || "";
    if (accept.includes("text/html")) {
      return new Response(directoryHtml(), {
        status: 200,
        headers: {
          "Content-Type": "text/html; charset=utf-8",
          "Cache-Control": "public, max-age=300"
        }
      });
    }
    return jsonResponse({
      name: "IronPin & Qwen Master Scanner API (Cloudflare Worker)",
      status: "online",
      version: "1.1",
      routes: {
        ironpin_master_batch: "/api/report/batch/ironpin-master",
        qwen_batch: "/api/report/batch/bb9e0626-ef04-4c81-a715-d494045b7a77",
        live_scan: "POST /api/scan"
      },
      // Registered knowledge feeds (2026-11-21): precise items+links so the
      // Houshyar/model pipeline can pull data directly from the scanner.
      knowledge_feeds: KNOWLEDGE_FEEDS
    });
  }
};
