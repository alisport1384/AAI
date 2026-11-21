// index.js — IronPin & Qwen Master Scanner API on Cloudflare Edge

import ironpinBatch from "../app/src/main/assets/ironpin_batch_master.json" assert { type: "json" };
import qwenBatchBB9E from "../app/src/main/assets/qwen_batch_bb9e0626.json" assert { type: "json" };

const STEEL_FAMILIES = [
  "ورق", "میلگرد", "تیرآهن", "نبشی", "ناودانی", "سپری",
  "پروفیل", "لوله", "بولت", "تسمه", "چهارپهلو", "مفتول",
  "مش جوشی", "توری", "رابیتس", "شمش", "قراضه", "میلگرد بستر"
];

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

    // Route 4: Health Check & Directory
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
      knowledge_feeds: {
        hushyar_knowledge: "https://qwen.alisport0.qzz.io/api/hushyar",
        qwen_knowledge: "https://qwen.alisport0.qzz.io/api/qwen",
        report_all: "https://qwen.alisport0.qzz.io/api/report/all?target=ironpin",
        ironpin_quotes: "https://qwen.alisport0.qzz.io/api/ironpin",
        ironpin_sources: "https://qwen.alisport0.qzz.io/api/sources",
        scanner_health: "https://qwen.alisport0.qzz.io/api/health",
        scanner_panel: "https://qwen.alisport0.qzz.io/"
      }
    });
  }
};
