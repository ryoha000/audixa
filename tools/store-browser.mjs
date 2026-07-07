import { chromium } from "playwright";
import fs from "node:fs/promises";
import path from "node:path";
import process from "node:process";

const root = path.resolve(import.meta.dirname, "..");
const localRoot = process.env.AUDIXA_STORE_BROWSER_ROOT
  ? path.resolve(process.env.AUDIXA_STORE_BROWSER_ROOT)
  : path.join(root, "local", "store-browser");

const providers = {
  dlsite: {
    label: "DLsite",
    profile: path.join(localRoot, "dlsite", "profile"),
    downloadArtifacts: path.join(localRoot, "dlsite", "download-artifacts"),
    downloads: path.join(localRoot, "dlsite", "downloads"),
    snapshots: path.join(localRoot, "dlsite", "snapshots"),
    exports: path.join(localRoot, "dlsite", "exports"),
    startUrl: "https://www.dlsite.com/home/mypage"
  },
  dmm: {
    label: "DMM/FANZA",
    profile: path.join(localRoot, "dmm", "profile"),
    downloadArtifacts: path.join(localRoot, "dmm", "download-artifacts"),
    downloads: path.join(localRoot, "dmm", "downloads"),
    snapshots: path.join(localRoot, "dmm", "snapshots"),
    exports: path.join(localRoot, "dmm", "exports"),
    startUrl: "https://www.dmm.co.jp/dc/-/mylibrary/"
  }
};

const safeLabelPattern = /^(login|log in|sign in|download|search|next|previous|back|close|ログイン|サインイン|ダウンロード|再ダウンロード|検索|次へ|前へ|戻る|閉じる|購入済み|ライブラリ|マイページ|作品|商品|詳細|一覧)$/i;
const sensitiveAttributePattern = /(token|session|cookie|auth|login|password|passwd|mail|email|address|tel|phone|user|account|csrf|nonce|secret)/i;
const usefulAttributePattern = /^(id|class|href|src|download|role|aria-label|title|alt|name|type|value|data-.+)$/i;
const archiveConsumedFileName = "archive-consumed.json";

const command = process.argv[2];
const providerName = process.argv[3];
const provider = providers[providerName];
const options = parseOptions(process.argv.slice(4));

if (!command || command === "help" || command === "--help" || command === "-h") {
  printUsage();
  process.exit(0);
}

if (!provider) {
  console.error(`Unknown provider: ${providerName ?? "(missing)"}`);
  printUsage();
  process.exit(1);
}

await fs.mkdir(provider.profile, { recursive: true });
await fs.mkdir(provider.downloadArtifacts, { recursive: true });
await fs.mkdir(provider.downloads, { recursive: true });
await fs.mkdir(provider.snapshots, { recursive: true });
await fs.mkdir(provider.exports, { recursive: true });

switch (command) {
  case "login":
    await runLogin(provider);
    break;
  case "snapshot":
    await runSnapshot(provider, process.argv[4] ?? provider.startUrl);
    break;
  case "inspect-idb":
    await runInspectIndexedDb(provider, process.argv[4] ?? provider.startUrl);
    break;
  case "summarize-purchases":
    await runSummarizePurchases(provider, process.argv[4] ?? provider.startUrl);
    break;
  case "export-audio":
    await runExportAudio(provider, process.argv[4] ?? provider.startUrl);
    break;
  case "download-audio":
    await runDownloadAudio(provider, process.argv[4] ?? provider.startUrl);
    break;
  default:
    console.error(`Unknown command: ${command}`);
    printUsage();
    process.exit(1);
}

function printUsage() {
  console.log(`
Usage:
  npm run store:browser -- login dlsite
  npm run store:browser -- login dmm
  npm run store:browser -- snapshot dlsite <url>
  npm run store:browser -- snapshot dmm <url>
  npm run store:browser -- inspect-idb dlsite <url>
  npm run store:browser -- inspect-idb dmm <url>
  npm run store:browser -- summarize-purchases dlsite <url>
  npm run store:browser -- summarize-purchases dmm <url>
  npm run store:browser -- export-audio dlsite <url>
  npm run store:browser -- export-audio dmm <url>
  npm run store:browser -- download-audio dlsite <url> [--limit=1]
  npm run store:browser -- download-audio dmm <url> [--limit=1]

Notes:
  - Browser profiles and downloads are stored under local/store-browser/.
  - Images, video, audio, and fonts are blocked by default.
  - Snapshots redact long/free-form text and sensitive attributes.
`);
}

async function runLogin(selectedProvider) {
  const context = await launchContext(selectedProvider);
  if (!options.allowMedia) {
    await installRoutes(context);
  }

  const page = context.pages()[0] ?? await context.newPage();
  await page.goto(selectedProvider.startUrl, { waitUntil: "domcontentloaded" });
  console.log(`Opened ${selectedProvider.label} login browser.`);
  console.log(`Profile: ${selectedProvider.profile}`);
  console.log(options.allowMedia
    ? "Media blocking is disabled for this login session."
    : "Images, video, audio, and fonts are blocked. Re-run with --allow-media if login fails.");
  console.log("Log in manually, verify the purchased/download pages open, then close the browser window.");
  await waitForContextClose(context);
}

async function runSnapshot(selectedProvider, url) {
  const context = await launchContext(selectedProvider);
  await installRoutes(context);
  const page = context.pages()[0] ?? await context.newPage();
  await page.goto(url, { waitUntil: "domcontentloaded" });
  await page.waitForTimeout(options.minDelayMs);
  await ensureProviderSession(page, selectedProvider);
  await page.waitForLoadState("networkidle", { timeout: 20_000 }).catch(() => {});
  await page.waitForTimeout(options.minDelayMs);

  const snapshot = await page.evaluate(({ safeLabelSource, sensitiveAttributeSource, usefulAttributeSource }) => {
    const safeLabelRegex = new RegExp(safeLabelSource, "i");
    const sensitiveAttributeRegex = new RegExp(sensitiveAttributeSource, "i");
    const usefulAttributeRegex = new RegExp(usefulAttributeSource, "i");

    function trimText(value) {
      return (value ?? "").replace(/\s+/g, " ").trim();
    }

    function selectorFor(element) {
      const parts = [];
      let current = element;
      while (current && current.nodeType === Node.ELEMENT_NODE && parts.length < 6) {
        let part = current.localName;
        if (current.id && !sensitiveAttributeRegex.test(current.id)) {
          part += `#${CSS.escape(current.id)}`;
          parts.unshift(part);
          break;
        }

        const parent = current.parentElement;
        if (parent) {
          const sameTag = Array.from(parent.children).filter(child => child.localName === current.localName);
          if (sameTag.length > 1) {
            part += `:nth-of-type(${sameTag.indexOf(current) + 1})`;
          }
        }

        parts.unshift(part);
        current = parent;
      }

      return parts.join(" > ");
    }

    function sanitizeUrl(value) {
      try {
        const url = new URL(value, location.href);
        return `${url.origin}${url.pathname}`;
      } catch {
        return value.length <= 80 ? value : "[redacted-url]";
      }
    }

    function sanitizeAttribute(element, name, value) {
      if (!usefulAttributeRegex.test(name) || sensitiveAttributeRegex.test(name)) {
        return null;
      }

      const trimmed = trimText(value);
      if (!trimmed) {
        return null;
      }

      if (sensitiveAttributeRegex.test(trimmed)) {
        return "[redacted]";
      }

      if (name.startsWith("data-")) {
        return sanitizeDataAttribute(name, trimmed);
      }

      if (name === "href" || name === "src") {
        return sanitizeUrl(trimmed);
      }

      if (name === "class") {
        return trimmed
          .split(/\s+/)
          .filter(part => part.length <= 48 && !sensitiveAttributeRegex.test(part))
          .slice(0, 12)
          .join(" ");
      }

      if (name === "value") {
        return "[redacted]";
      }

      if ((name === "aria-label" || name === "title" || name === "alt") &&
        element.matches("input, textarea, select")) {
        return "[redacted]";
      }

      return trimmed.length <= 96 ? trimmed : "[redacted]";
    }

    function sanitizeDataAttribute(name, value) {
      const allowedNames = new Set([
        "data-id",
        "data-product-id",
        "data-work-id",
        "data-content-id",
        "data-cid",
        "data-download-id",
        "data-tracking-event-name",
        "data-tracking-link-text",
        "data-via-view-rank",
        "data-via-show-position"
      ]);
      if (!allowedNames.has(name)) {
        return null;
      }

      if (name.includes("tracking") || name.includes("via")) {
        return /^[a-z0-9_-]{1,48}$/i.test(value) ? value : "[redacted]";
      }

      return /^[a-z0-9_-]{1,64}$/i.test(value) ? value : "[redacted]";
    }

    function sanitizeText(element) {
      const directText = Array.from(element.childNodes)
        .filter(node => node.nodeType === Node.TEXT_NODE)
        .map(node => trimText(node.textContent))
        .filter(Boolean)
        .join(" ");
      const text = trimText(directText || element.getAttribute("aria-label") || element.getAttribute("title") || "");
      if (!text) {
        return null;
      }

      if (text.length <= 18 && safeLabelRegex.test(text)) {
        return text;
      }

      return `[redacted:${text.length}]`;
    }

    const elements = Array.from(document.querySelectorAll("a, button, input, select, textarea, form, table, dl, dt, dd, li, h1, h2, h3, [download], [data-product-id], [data-work-id], [data-id]"));
    return {
      capturedAt: new Date().toISOString(),
      url: `${location.origin}${location.pathname}`,
      title: "[redacted]",
      elementCount: document.querySelectorAll("*").length,
      elements: elements.slice(0, 1200).map(element => {
        const attributes = {};
        for (const attribute of Array.from(element.attributes)) {
          const sanitized = sanitizeAttribute(element, attribute.name, attribute.value);
          if (sanitized !== null) {
            attributes[attribute.name] = sanitized;
          }
        }

        return {
          tag: element.localName,
          selector: selectorFor(element),
          text: sanitizeText(element),
          attributes,
          childElementCount: element.childElementCount
        };
      })
    };
  }, {
    safeLabelSource: safeLabelPattern.source,
    sensitiveAttributeSource: sensitiveAttributePattern.source,
    usefulAttributeSource: usefulAttributePattern.source
  });

  const fileName = `${new Date().toISOString().replace(/[:.]/g, "-")}-${slugify(new URL(url).pathname || "page")}.json`;
  const outputPath = path.join(provider.snapshots, fileName);
  await fs.writeFile(outputPath, JSON.stringify(snapshot, null, 2), "utf8");
  console.log(`Saved sanitized DOM snapshot: ${outputPath}`);
  console.log(`Elements captured: ${snapshot.elements.length}/${snapshot.elementCount}`);
  await context.close();
}

async function runInspectIndexedDb(selectedProvider, url) {
  const context = await launchContext(selectedProvider);
  await installRoutes(context);
  const page = context.pages()[0] ?? await context.newPage();
  await page.goto(url, { waitUntil: "domcontentloaded" });
  await page.waitForTimeout(options.minDelayMs);
  await ensureProviderSession(page, selectedProvider);
  await page.waitForLoadState("networkidle", { timeout: 20_000 }).catch(() => {});
  await page.waitForTimeout(options.minDelayMs);

  const snapshot = await page.evaluate(async ({ sensitiveAttributeSource }) => {
    const sensitiveRegex = new RegExp(sensitiveAttributeSource, "i");
    const databases = typeof indexedDB.databases === "function"
      ? await indexedDB.databases()
      : [];

    function openDatabase(name) {
      return new Promise((resolve, reject) => {
        const request = indexedDB.open(name);
        request.onerror = () => reject(request.error ?? new Error(`Could not open IndexedDB ${name}`));
        request.onsuccess = () => resolve(request.result);
      });
    }

    function countStore(database, storeName) {
      return new Promise(resolve => {
        const tx = database.transaction(storeName, "readonly");
        const store = tx.objectStore(storeName);
        const request = store.count();
        request.onerror = () => resolve(null);
        request.onsuccess = () => resolve(request.result);
      });
    }

    function sampleStore(database, storeName, limit) {
      return new Promise(resolve => {
        const rows = [];
        const tx = database.transaction(storeName, "readonly");
        const store = tx.objectStore(storeName);
        const request = store.openCursor();
        request.onerror = () => resolve(rows);
        request.onsuccess = event => {
          const cursor = event.target.result;
          if (!cursor || rows.length >= limit) {
            resolve(rows);
            return;
          }

          rows.push({
            key: sanitizeValue(cursor.key, "key", 0),
            value: sanitizeValue(cursor.value, "value", 0)
          });
          cursor.continue();
        };
      });
    }

    function sanitizeValue(value, key, depth) {
      if (depth > 4) {
        return "[redacted:depth]";
      }

      if (value === null || value === undefined) {
        return value;
      }

      if (value instanceof Date) {
        return value.toISOString();
      }

      if (Array.isArray(value)) {
        return value.slice(0, 8).map((item, index) => sanitizeValue(item, `${key}.${index}`, depth + 1));
      }

      const type = typeof value;
      if (type === "number" || type === "boolean") {
        return value;
      }

      if (type === "string") {
        return sanitizeString(value, key);
      }

      if (type !== "object") {
        return `[redacted:${type}]`;
      }

      const result = {};
      for (const [property, propertyValue] of Object.entries(value).slice(0, 60)) {
        if (sensitiveRegex.test(property)) {
          result[property] = "[redacted:sensitive]";
          continue;
        }

        result[property] = sanitizeValue(propertyValue, property, depth + 1);
      }

      return result;
    }

    function sanitizeString(value, key) {
      const trimmed = value.replace(/\s+/g, " ").trim();
      if (!trimmed) {
        return "";
      }

      if (sensitiveRegex.test(key)) {
        return "[redacted:sensitive]";
      }

      if (/^https?:\/\//i.test(trimmed)) {
        try {
          const parsed = new URL(trimmed);
          return `${parsed.origin}${parsed.pathname}`;
        } catch {
          return "[redacted:url]";
        }
      }

      if (/^[A-Z]{1,3}\d{5,}$/i.test(trimmed) || /^[a-z0-9_-]{3,64}$/i.test(trimmed)) {
        return trimmed;
      }

      if (/^\d{4}-\d{2}-\d{2}/.test(trimmed) || /^\d+(\.\d+)?$/.test(trimmed)) {
        return trimmed;
      }

      return trimmed.length <= 16 ? trimmed : `[redacted:${trimmed.length}]`;
    }

    const inspected = [];
    for (const dbInfo of databases) {
      if (!dbInfo.name) {
        continue;
      }

      const database = await openDatabase(dbInfo.name);
      try {
        const stores = [];
        for (const storeName of Array.from(database.objectStoreNames)) {
          stores.push({
            name: storeName,
            count: await countStore(database, storeName),
            samples: await sampleStore(database, storeName, 3)
          });
        }

        inspected.push({
          name: dbInfo.name,
          version: dbInfo.version ?? null,
          stores
        });
      } finally {
        database.close();
      }
    }

    return {
      capturedAt: new Date().toISOString(),
      url: `${location.origin}${location.pathname}`,
      databaseCount: inspected.length,
      databases: inspected
    };
  }, {
    sensitiveAttributeSource: sensitiveAttributePattern.source
  });

  const fileName = `${new Date().toISOString().replace(/[:.]/g, "-")}-indexeddb-${slugify(new URL(url).pathname || "page")}.json`;
  const outputPath = path.join(provider.snapshots, fileName);
  await fs.writeFile(outputPath, JSON.stringify(snapshot, null, 2), "utf8");
  console.log(`Saved sanitized IndexedDB snapshot: ${outputPath}`);
  console.log(`Databases captured: ${snapshot.databaseCount}`);
  await context.close();
}

async function runSummarizePurchases(selectedProvider, url) {
  if (selectedProvider === providers.dmm) {
    return await runSummarizeDmmPurchases(selectedProvider, url);
  }

  const context = await launchContext(selectedProvider);
  await installRoutes(context);
  const page = context.pages()[0] ?? await context.newPage();
  await page.goto(url, { waitUntil: "domcontentloaded" });
  await page.waitForTimeout(options.minDelayMs);
  await ensureProviderSession(page, selectedProvider);
  await page.waitForLoadState("networkidle", { timeout: 20_000 }).catch(() => {});
  await page.waitForTimeout(options.minDelayMs);

  const summary = await page.evaluate(async () => {
    const databases = typeof indexedDB.databases === "function"
      ? await indexedDB.databases()
      : [];

    function openDatabase(name) {
      return new Promise((resolve, reject) => {
        const request = indexedDB.open(name);
        request.onerror = () => reject(request.error ?? new Error(`Could not open IndexedDB ${name}`));
        request.onsuccess = () => resolve(request.result);
      });
    }

    function readAllStore(database, storeName) {
      return new Promise(resolve => {
        if (!Array.from(database.objectStoreNames).includes(storeName)) {
          resolve([]);
          return;
        }

        const tx = database.transaction(storeName, "readonly");
        const store = tx.objectStore(storeName);
        const request = store.getAll();
        request.onerror = () => resolve([]);
        request.onsuccess = () => resolve(request.result ?? []);
      });
    }

    function increment(map, key) {
      const normalized = key === null || key === undefined || key === "" ? "(empty)" : String(key);
      map[normalized] = (map[normalized] ?? 0) + 1;
    }

    function topValues(values) {
      return Object.fromEntries(
        Object.entries(values)
          .sort((left, right) => right[1] - left[1] || left[0].localeCompare(right[0]))
          .slice(0, 100)
      );
    }

    const result = {
      capturedAt: new Date().toISOString(),
      url: `${location.origin}${location.pathname}`,
      total: 0,
      byWorkType: {},
      byFileType: {},
      bySiteId: {},
      byWorkCategory: {},
      byViewerType: {},
      byAppType: {},
      byDownloadable: {},
      workTypeMatrix: {},
      candidateWorkTypes: []
    };

    for (const dbInfo of databases) {
      if (!dbInfo.name) {
        continue;
      }

      const database = await openDatabase(dbInfo.name);
      try {
        const purchases = await readAllStore(database, "Purchase");
        result.total += purchases.length;
        for (const purchase of purchases) {
          const workType = purchase?.work_type ?? "(empty)";
          const fileType = purchase?.file_type ?? "(empty)";
          const siteId = purchase?.site_id ?? "(empty)";
          const workCategory = purchase?.work_category ?? "(empty)";
          const viewerType = purchase?.viewer_type ?? "(empty)";
          const appType = purchase?.app_type ?? "(empty)";

          increment(result.byWorkType, workType);
          increment(result.byFileType, fileType);
          increment(result.bySiteId, siteId);
          increment(result.byWorkCategory, workCategory);
          increment(result.byViewerType, viewerType);
          increment(result.byAppType, appType);
          increment(result.byDownloadable, purchase?.downloadable === true ? "true" : "false");

          const matrixKey = `${workType}|${fileType}|${siteId}|${workCategory}|${viewerType}|${appType}|${purchase?.downloadable === true ? "downloadable" : "not_downloadable"}`;
          increment(result.workTypeMatrix, matrixKey);
        }
      } finally {
        database.close();
      }
    }

    result.byWorkType = topValues(result.byWorkType);
    result.byFileType = topValues(result.byFileType);
    result.bySiteId = topValues(result.bySiteId);
    result.byWorkCategory = topValues(result.byWorkCategory);
    result.byViewerType = topValues(result.byViewerType);
    result.byAppType = topValues(result.byAppType);
    result.byDownloadable = topValues(result.byDownloadable);
    result.workTypeMatrix = topValues(result.workTypeMatrix);
    result.candidateWorkTypes = Object.keys(result.byWorkType)
      .filter(value => /^(SOU|AUDIO|VOICE|MUS|MUSIC|SND)$/i.test(value))
      .sort();
    return result;
  });

  const fileName = `${new Date().toISOString().replace(/[:.]/g, "-")}-purchase-summary-${slugify(new URL(url).pathname || "page")}.json`;
  const outputPath = path.join(provider.snapshots, fileName);
  await fs.writeFile(outputPath, JSON.stringify(summary, null, 2), "utf8");
  console.log(`Saved sanitized purchase summary: ${outputPath}`);
  console.log(`Purchases summarized: ${summary.total}`);
  await context.close();
}

async function runSummarizeDmmPurchases(selectedProvider, url) {
  const context = await launchContext(selectedProvider);
  await installRoutes(context);
  const page = context.pages()[0] ?? await context.newPage();
  await page.goto(url, { waitUntil: "domcontentloaded" });
  await page.waitForTimeout(options.minDelayMs);
  await ensureProviderSession(page, selectedProvider);
  await page.waitForLoadState("networkidle", { timeout: 20_000 }).catch(() => {});
  await page.waitForTimeout(options.minDelayMs);

  const summary = await page.evaluate(async minDelayMs => {
    function increment(map, key) {
      const normalized = key === null || key === undefined || key === "" ? "(empty)" : String(key);
      map[normalized] = (map[normalized] ?? 0) + 1;
    }

    function topValues(values) {
      return Object.fromEntries(
        Object.entries(values)
          .sort((left, right) => right[1] - left[1] || left[0].localeCompare(right[0]))
          .slice(0, 100)
      );
    }

    function delay(ms) {
      return new Promise(resolve => setTimeout(resolve, ms));
    }

    async function fetchPage(pageNumber) {
      const apiUrl = new URL("/dc/doujin/api/mylibraries/", location.origin);
      apiUrl.searchParams.set("page", String(pageNumber));
      apiUrl.searchParams.set("sort", "purchasedate_desc");
      apiUrl.searchParams.set("genre", "voice");
      apiUrl.searchParams.set("limit", "100");
      const response = await fetch(apiUrl, {
        credentials: "include",
        headers: {
          accept: "application/json"
        }
      });
      if (!response.ok) {
        throw new Error(`DMM mylibrary API returned ${response.status}`);
      }

      return await response.json();
    }

    const result = {
      capturedAt: new Date().toISOString(),
      url: `${location.origin}${location.pathname}`,
      api: "/dc/doujin/api/mylibraries/",
      genre: "voice",
      total: 0,
      available: 0,
      unavailable: 0,
      uniqueProductIds: 0,
      byGenre: {},
      byStreaming: {},
      byDownloadGame: {},
      byCloudGame: {},
      byAvailability: {}
    };

    const uniqueProductIds = new Set();
    let hasNext = true;
    let pageNumber = 1;
    const maxPages = 100;
    while (hasNext && pageNumber <= maxPages) {
      if (pageNumber > 1) {
        await delay(minDelayMs);
      }

      const data = await fetchPage(pageNumber);
      const payload = data?.data && typeof data.data === "object" ? data.data : {};
      result.total = typeof payload.total === "number" ? payload.total : result.total;
      hasNext = payload.hasNext === true;
      const groups = payload.items && typeof payload.items === "object" ? payload.items : {};
      for (const items of Object.values(groups)) {
        if (!Array.isArray(items)) {
          continue;
        }

        for (const item of items) {
          const productId = String(item?.productId || item?.contentId || "").trim().toLowerCase();
          if (productId) {
            uniqueProductIds.add(productId);
          }

          increment(result.byGenre, item?.genre ?? "");
          increment(result.byStreaming, item?.isStreaming === true ? "true" : "false");
          increment(result.byDownloadGame, item?.isDownloadGame === true ? "true" : "false");
          increment(result.byCloudGame, item?.isCloudGame === true ? "true" : "false");
          increment(result.byAvailability, item?.isUnavailable === true ? "unavailable" : "available");
          if (item?.isUnavailable === true) {
            result.unavailable++;
          } else {
            result.available++;
          }
        }
      }

      pageNumber++;
    }

    result.uniqueProductIds = uniqueProductIds.size;
    result.byGenre = topValues(result.byGenre);
    result.byStreaming = topValues(result.byStreaming);
    result.byDownloadGame = topValues(result.byDownloadGame);
    result.byCloudGame = topValues(result.byCloudGame);
    result.byAvailability = topValues(result.byAvailability);
    return result;
  }, options.minDelayMs);

  const fileName = `${new Date().toISOString().replace(/[:.]/g, "-")}-dmm-voice-summary.json`;
  const outputPath = path.join(provider.snapshots, fileName);
  await fs.writeFile(outputPath, JSON.stringify(summary, null, 2), "utf8");
  console.log(`Saved sanitized DMM voice summary: ${outputPath}`);
  console.log(`Voice purchases summarized: ${summary.total}`);
  console.log(`Unique product IDs: ${summary.uniqueProductIds}`);
  console.log(`Available: ${summary.available}`);
  await context.close();
}

async function runExportAudio(selectedProvider, url) {
  if (selectedProvider === providers.dmm) {
    return await runExportDmmAudio(selectedProvider, url);
  }

  return await runExportDlsiteAudio(selectedProvider, url);
}

async function runExportDlsiteAudio(selectedProvider, url) {
  const context = await launchContext(selectedProvider);
  await installRoutes(context);
  const page = context.pages()[0] ?? await context.newPage();
  await page.goto(url, { waitUntil: "domcontentloaded" });
  await page.waitForTimeout(options.minDelayMs);
  await page.waitForLoadState("networkidle", { timeout: 20_000 }).catch(() => {});
  await page.waitForTimeout(options.minDelayMs);

  const exportData = await page.evaluate(async () => {
    const databases = typeof indexedDB.databases === "function"
      ? await indexedDB.databases()
      : [];

    function openDatabase(name) {
      return new Promise((resolve, reject) => {
        const request = indexedDB.open(name);
        request.onerror = () => reject(request.error ?? new Error(`Could not open IndexedDB ${name}`));
        request.onsuccess = () => resolve(request.result);
      });
    }

    function readAllStore(database, storeName) {
      return new Promise(resolve => {
        if (!Array.from(database.objectStoreNames).includes(storeName)) {
          resolve([]);
          return;
        }

        const tx = database.transaction(storeName, "readonly");
        const store = tx.objectStore(storeName);
        const request = store.getAll();
        request.onerror = () => resolve([]);
        request.onsuccess = () => resolve(request.result ?? []);
      });
    }

    function localizedName(value) {
      if (!value || typeof value !== "object") {
        return "";
      }

      return value.ja_JP || value.en_US || value.en || Object.values(value).find(item => typeof item === "string") || "";
    }

    function normalizeUrl(value) {
      if (typeof value !== "string" || value.trim().length === 0) {
        return null;
      }

      try {
        return new URL(value, location.href).href;
      } catch {
        return null;
      }
    }

    function preferDlsiteLargeImageUrl(value) {
      const normalized = normalizeUrl(value);
      if (!normalized) {
        return null;
      }

      try {
        const url = new URL(normalized);
        if (url.hostname === "img.dlsite.jp") {
          url.pathname = url.pathname
            .replace(/^\/resize\//, "/")
            .replace(/_\d+x\d+(?=\.[^.]+$)/, "");
          return url.href;
        }
      } catch {
        return normalized;
      }

      return normalized;
    }

    function isAudioPurchase(purchase) {
      return purchase &&
        purchase.downloadable === true &&
        purchase.work_category === "music" &&
        purchase.app_type === "sound" &&
        (purchase.work_type === "SOU" || purchase.work_type === "MUS");
    }

    const works = [];
    for (const dbInfo of databases) {
      if (!dbInfo.name) {
        continue;
      }

      const database = await openDatabase(dbInfo.name);
      try {
        const purchases = await readAllStore(database, "Purchase");
        for (const purchase of purchases.filter(isAudioPurchase)) {
          const workno = String(purchase.workno ?? "").trim();
          if (!workno) {
            continue;
          }

          const maker = purchase.maker && typeof purchase.maker === "object" ? purchase.maker : null;
          const workFiles = purchase.work_files && typeof purchase.work_files === "object" ? purchase.work_files : {};
          works.push({
            sourceKind: "dlsite",
            externalWorkId: workno,
            workUrl: `https://www.dlsite.com/${purchase.site_id || "maniax"}/work/=/product_id/${workno}.html`,
            title: localizedName(purchase.name) || workno,
            creators: [
              {
                id: maker?.id ?? "",
                name: localizedName(maker?.name) || "",
                role: purchase.work_type === "MUS" ? "music_circle" : "circle"
              }
            ].filter(creator => creator.name),
            workKind: purchase.work_type === "MUS" ? "music" : "asmr",
            tags: [
              "dlsite",
              purchase.work_type === "MUS" ? "music" : "asmr",
              purchase.site_id,
              purchase.file_type
            ].filter(Boolean),
            releaseYear: typeof purchase.regist_date === "number"
              ? new Date(purchase.regist_date).getUTCFullYear()
              : null,
            purchasedAt: typeof purchase.sales_date === "number"
              ? new Date(purchase.sales_date).toISOString()
              : null,
            fileType: purchase.file_type ?? "",
            contentSize: purchase.content_size ?? purchase.content_length ?? null,
            contentCount: purchase.content_count ?? null,
            coverImageUri: preferDlsiteLargeImageUrl(workFiles.main || workFiles.mainThumb || workFiles.thumb || workFiles.sam),
            raw: {
              workType: purchase.work_type ?? "",
              fileType: purchase.file_type ?? "",
              siteId: purchase.site_id ?? "",
              workCategory: purchase.work_category ?? "",
              viewerType: purchase.viewer_type ?? "",
              appType: purchase.app_type ?? "",
              genreIds: Array.isArray(purchase.genre_ids) ? purchase.genre_ids : []
            }
          });
        }
      } finally {
        database.close();
      }
    }

    works.sort((left, right) => String(right.purchasedAt ?? "").localeCompare(String(left.purchasedAt ?? "")) ||
      left.externalWorkId.localeCompare(right.externalWorkId));

    return {
      exportedAt: new Date().toISOString(),
      sourceKind: "dlsite",
      sourceUrl: `${location.origin}${location.pathname}`,
      filter: {
        workCategory: "music",
        appType: "sound",
        workTypes: ["SOU", "MUS"],
        downloadable: true
      },
      count: works.length,
      works
    };
  });

  const outputPath = path.join(provider.exports, "audio-works.json");
  await fs.writeFile(outputPath, JSON.stringify(exportData, null, 2), "utf8");
  console.log(`Exported DLsite audio works: ${outputPath}`);
  console.log(`Works exported: ${exportData.count}`);
  await context.close();
}

async function runExportDmmAudio(selectedProvider, url) {
  const context = await launchContext(selectedProvider);
  await installRoutes(context);
  const page = context.pages()[0] ?? await context.newPage();
  await page.goto(url, { waitUntil: "domcontentloaded" });
  await page.waitForTimeout(options.minDelayMs);
  await ensureProviderSession(page, selectedProvider);
  await page.waitForLoadState("networkidle", { timeout: 20_000 }).catch(() => {});
  await page.waitForTimeout(options.minDelayMs);

  const exportData = await page.evaluate(async minDelayMs => {
    function normalizeUrl(value) {
      if (typeof value !== "string" || value.trim().length === 0) {
        return null;
      }

      try {
        const url = new URL(value, location.href);
        if (!url.pathname.includes("/proxy/=/")) {
          url.search = "";
        }
        url.hash = "";
        return url.href;
      } catch {
        return null;
      }
    }

    function preferDmmLargeImageUrl(value) {
      const normalized = normalizeUrl(value);
      if (!normalized) {
        return null;
      }

      try {
        const url = new URL(normalized);
        if (url.hostname.endsWith("dmm.co.jp")) {
          url.pathname = url.pathname.replace(/-\d+x\d+(?=\.[^.]+$)/, "");
          return url.href;
        }
      } catch {
        return normalized;
      }

      return normalized;
    }

    function normalizeWorkId(value) {
      return String(value ?? "").trim().toLowerCase();
    }

    function parsePurchaseDate(value) {
      const match = String(value ?? "").match(/^(\d{4})年(\d{1,2})月(\d{1,2})日$/);
      if (!match) {
        return null;
      }

      const year = Number.parseInt(match[1], 10);
      const month = Number.parseInt(match[2], 10);
      const day = Number.parseInt(match[3], 10);
      return new Date(Date.UTC(year, month - 1, day)).toISOString();
    }

    function delay(ms) {
      return new Promise(resolve => setTimeout(resolve, ms));
    }

    async function fetchPage(pageNumber) {
      const apiUrl = new URL("/dc/doujin/api/mylibraries/", location.origin);
      apiUrl.searchParams.set("page", String(pageNumber));
      apiUrl.searchParams.set("sort", "purchasedate_desc");
      apiUrl.searchParams.set("genre", "voice");
      apiUrl.searchParams.set("limit", "100");

      const response = await fetch(apiUrl, {
        credentials: "include",
        headers: {
          accept: "application/json"
        }
      });
      if (!response.ok) {
        throw new Error(`DMM mylibrary API returned ${response.status}`);
      }

      return await response.json();
    }

    const byId = new Map();
    let total = null;
    let hasNext = true;
    let pageNumber = 1;
    const maxPages = 100;
    while (hasNext && pageNumber <= maxPages) {
      if (pageNumber > 1) {
        await delay(minDelayMs);
      }

      const data = await fetchPage(pageNumber);
      const payload = data?.data && typeof data.data === "object" ? data.data : {};
      total = typeof payload.total === "number" ? payload.total : total;
      hasNext = payload.hasNext === true;
      const groups = payload.items && typeof payload.items === "object" ? payload.items : {};
      for (const [purchaseDate, items] of Object.entries(groups)) {
        if (!Array.isArray(items)) {
          continue;
        }

        for (const item of items) {
          if (!item || typeof item !== "object" || !String(item.genre ?? "").startsWith("ボイス") || item.isUnavailable === true) {
            continue;
          }

          const externalWorkId = normalizeWorkId(item.productId || item.contentId);
          if (!externalWorkId) {
            continue;
          }

          byId.set(externalWorkId, {
            sourceKind: "dmm",
            externalWorkId,
            workUrl: `https://www.dmm.co.jp/dc/doujin/-/detail/=/cid=${encodeURIComponent(externalWorkId)}/`,
            title: String(item.title || externalWorkId).trim() || externalWorkId,
            creators: String(item.makerName || "").trim()
              ? [{ name: String(item.makerName).trim(), role: "circle" }]
              : [],
            workKind: "asmr",
            tags: ["dmm", "voice", "asmr"],
            releaseYear: null,
            purchasedAt: parsePurchaseDate(purchaseDate),
            fileType: "",
            contentSize: null,
            contentCount: null,
            coverImageUri: preferDmmLargeImageUrl(item.imageSrc),
            downloadUrl: `https://www.dmm.co.jp/dc/-/proxy/=/transfer_type=download/shop=doujin/product_id=${encodeURIComponent(externalWorkId)}/`,
            raw: {
              contentId: item.contentId ?? "",
              productId: item.productId ?? "",
              genre: item.genre ?? "",
              isStreaming: item.isStreaming === true,
              isUnavailable: item.isUnavailable === true,
              isCloudGame: item.isCloudGame === true,
              isDownloadGame: item.isDownloadGame === true
            }
          });
        }
      }

      pageNumber++;
    }

    const works = Array.from(byId.values()).sort((left, right) => String(right.purchasedAt ?? "").localeCompare(String(left.purchasedAt ?? "")) ||
      left.externalWorkId.localeCompare(right.externalWorkId));
    return {
      exportedAt: new Date().toISOString(),
      sourceKind: "dmm",
      sourceUrl: `${location.origin}${location.pathname}`,
      filter: {
        api: "/dc/doujin/api/mylibraries/",
        genre: "voice",
        sort: "purchasedate_desc",
        limit: 100,
        total
      },
      count: works.length,
      works
    };
  }, options.minDelayMs);

  const outputPath = path.join(provider.exports, "audio-works.json");
  await fs.writeFile(outputPath, JSON.stringify(exportData, null, 2), "utf8");
  console.log(`Exported DMM voice works: ${outputPath}`);
  console.log(`Works exported: ${exportData.count}`);
  await context.close();
}

async function runDownloadAudio(selectedProvider, url) {
  const exportPath = path.join(selectedProvider.exports, "audio-works.json");
  const exportData = await readRequiredJsonFile(exportPath, "audio work export");
  const works = Array.isArray(exportData.works) ? exportData.works : [];
  const registeredWorkIds = await readRegisteredWorkIds(selectedProvider);
  const selectedWorks = [];
  const skippedBeforeLimit = [];
  const candidateChecks = await mapWithConcurrency(
    works,
    16,
    work => scanDownloadCandidate(selectedProvider, work, registeredWorkIds));
  for (const candidate of candidateChecks) {
    if (candidate.skip) {
      skippedBeforeLimit.push(candidate.skip);
      continue;
    }

    if (candidate.removeConsumedMarker) {
      await fs.rm(path.join(candidate.workDownloadDirectory, archiveConsumedFileName), { force: true }).catch(() => {});
    }

    selectedWorks.push(candidate.work);
    if (options.limit !== null && selectedWorks.length >= options.limit) {
      break;
    }
  }

  const manifest = {
    startedAt: new Date().toISOString(),
    sourceKind: selectedProvider === providers.dlsite ? "dlsite" : "dmm",
    minDelayMs: options.minDelayMs,
    redownloadExisting: options.force,
    registeredWorkIds: registeredWorkIds.size,
    totalCandidates: works.length,
    alreadyDownloaded: skippedBeforeLimit.filter(result => result.reason === "already_downloaded").length,
    skippedBeforeLimitByReason: countByReason(skippedBeforeLimit),
    skippedBeforeLimit,
    attempted: selectedWorks.length,
    results: []
  };

  const context = await launchContext(selectedProvider);
  await installRoutes(context);
  const page = context.pages()[0] ?? await context.newPage();
  if (selectedProvider === providers.dmm) {
    await page.goto(url, { waitUntil: "domcontentloaded" });
    await page.waitForTimeout(options.minDelayMs);
    await ensureProviderSession(page, selectedProvider);
    await page.waitForTimeout(options.minDelayMs);
  }

  try {
    for (const [index, work] of selectedWorks.entries()) {
      await page.waitForTimeout(options.minDelayMs);
      const externalWorkId = String(work.externalWorkId ?? "").trim();
      emitProgress({
        phase: "download",
        current: index + 1,
        total: selectedWorks.length,
        externalWorkId,
        status: "attempting"
      });
      const downloadUrl = selectedProvider === providers.dlsite
        ? buildDlsiteDownloadUrl(work, externalWorkId)
        : buildDmmDownloadUrl(work, externalWorkId);
      if (!downloadUrl) {
        manifest.results.push({ externalWorkId, status: "failed", reason: "missing_download_url" });
        continue;
      }

      const workDownloadDirectory = path.join(selectedProvider.downloads, externalWorkId);
      if (options.force) {
        await fs.rm(workDownloadDirectory, { recursive: true, force: true });
      }

      await fs.mkdir(workDownloadDirectory, { recursive: true });

      try {
        const download = await waitForDownloadNavigation(page, selectedProvider, downloadUrl);
        if (download?.skipped) {
          manifest.results.push({ externalWorkId, status: "skipped", reason: download.reason, partCount: download.partCount ?? null });
          emitProgress({
            phase: "download",
            current: index + 1,
            total: selectedWorks.length,
            externalWorkId,
            status: "skipped",
            reason: download.reason
          });
          continue;
        }

        const suggestedName = sanitizeFileName(download.suggestedFilename() || `${externalWorkId}.download`);
        const destinationPath = path.join(workDownloadDirectory, suggestedName);
        const saveStartedAt = Date.now();
        emitProgress({
          phase: "download",
          current: index + 1,
          total: selectedWorks.length,
          externalWorkId,
          status: "saving",
          file: suggestedName
        });
        const artifactPath = await moveDownloadArtifact(download, destinationPath);
        const saveMs = Date.now() - saveStartedAt;
        const failure = await download.failure();
        if (failure) {
          manifest.results.push({ externalWorkId, status: "failed", reason: failure });
          continue;
        }

        const stats = await fs.stat(destinationPath);
        manifest.results.push({
          externalWorkId,
          status: "downloaded",
          file: suggestedName,
          byteLength: stats.size,
          artifactPath,
          saveMs,
          index: index + 1
        });
        emitProgress({
          phase: "download",
          current: index + 1,
          total: selectedWorks.length,
          externalWorkId,
          status: "downloaded",
          byteLength: stats.size,
          saveMs
        });
      } catch (error) {
        manifest.results.push({
          externalWorkId,
          status: "failed",
          reason: String(error?.message ?? error).slice(0, 500)
        });
        emitProgress({
          phase: "download",
          current: index + 1,
          total: selectedWorks.length,
          externalWorkId,
          status: "failed"
        });
      }
    }
  } finally {
    manifest.finishedAt = new Date().toISOString();
    const manifestPath = path.join(selectedProvider.downloads, "download-manifest.json");
    await fs.writeFile(manifestPath, JSON.stringify(manifest, null, 2), "utf8");
    await context.close();
    console.log(`Saved download manifest: ${manifestPath}`);
    console.log(`Redownload existing: ${manifest.redownloadExisting ? "yes" : "no"}`);
    console.log(`Registered work IDs: ${manifest.registeredWorkIds}`);
    console.log(`Download attempts: ${manifest.attempted}`);
    console.log(`Downloaded: ${manifest.results.filter(result => result.status === "downloaded").length}`);
    console.log(`Skipped before limit: ${manifest.skippedBeforeLimit.length}`);
    console.log(`Skipped: ${manifest.results.filter(result => result.status === "skipped").length}`);
    console.log(`Failed: ${manifest.results.filter(result => result.status === "failed").length}`);
  }
}

function countByReason(results) {
  return results.reduce((counts, result) => {
    const reason = String(result.reason ?? "unknown");
    counts[reason] = (counts[reason] ?? 0) + 1;
    return counts;
  }, {});
}

function parseJsonText(text) {
  return JSON.parse(String(text ?? "").replace(/^\uFEFF/, ""));
}

async function scanDownloadCandidate(selectedProvider, work, registeredWorkIds) {
  const externalWorkId = String(work.externalWorkId ?? "").trim();
  if (!externalWorkId) {
    return {
      work,
      skip: { externalWorkId: "", status: "skipped", reason: "missing_external_work_id" }
    };
  }

  if (!options.force && registeredWorkIds.has(externalWorkId.toLowerCase())) {
    return {
      work,
      skip: {
        externalWorkId,
        status: "skipped",
        reason: "already_registered"
      }
    };
  }

  const workDownloadDirectory = path.join(selectedProvider.downloads, externalWorkId);
  const [consumedArchive, existingFiles] = await Promise.all([
    readArchiveConsumed(workDownloadDirectory),
    listCompletedFiles(workDownloadDirectory)
  ]);
  if (consumedArchive && !options.force) {
    return {
      work,
      workDownloadDirectory,
      skip: {
        externalWorkId,
        status: "skipped",
        reason: "already_imported",
        consumedAt: consumedArchive.consumedAt ?? consumedArchive.ConsumedAt ?? null
      }
    };
  }

  if (existingFiles.length > 0 && !options.force) {
    return {
      work,
      workDownloadDirectory,
      skip: {
        externalWorkId,
        status: "skipped",
        reason: "already_downloaded",
        files: existingFiles.map(file => path.basename(file))
      }
    };
  }

  return {
    work,
    workDownloadDirectory,
    removeConsumedMarker: Boolean(consumedArchive && options.force)
  };
}

async function waitForDownloadNavigation(page, selectedProvider, downloadUrl) {
  async function navigateAndWait(timeout) {
    const downloadPromise = page.waitForEvent("download", { timeout });
    await page.goto(downloadUrl, { waitUntil: "domcontentloaded", timeout: 120_000 }).catch(error => {
      if (!String(error?.message ?? error).includes("Download is starting")) {
        throw error;
      }
    });

    if (selectedProvider === providers.dlsite) {
      const quickResult = await Promise.race([
        downloadPromise.then(download => ({ download })),
        resolveWhenDlsiteSplitDownloadPage(page),
        resolveWhenDlsiteAgeGatePage(page),
        resolveWhenBlankPageStalls(page)
      ]);
      if (quickResult?.download) {
        return quickResult.download;
      }

      if (quickResult?.splitDownload?.isSplitDownloadPage) {
        downloadPromise.catch(() => {});
        return {
          skipped: true,
          reason: "split_download_page",
          partCount: quickResult.splitDownload.partCount
        };
      }

      if (quickResult?.ageGate) {
        downloadPromise.catch(() => {});
        return {
          ageGate: true
        };
      }

      if (quickResult?.blankPage) {
        downloadPromise.catch(() => {});
        return {
          skipped: true,
          reason: "blank_page_no_download"
        };
      }
    }

    return await downloadPromise;
  }

  try {
    const initialResult = await navigateAndWait(120_000);
    if (!initialResult?.ageGate) {
      return initialResult;
    }
  } catch (error) {
    if (!isPlaywrightTimeout(error)) {
      throw error;
    }
  }

  if (selectedProvider === providers.dlsite) {
    const afterAgeGateDownload = page.waitForEvent("download", { timeout: 60_000 }).catch(error => {
      if (isPlaywrightTimeout(error)) {
        return null;
      }

      throw error;
    });

    if (await tryPassDlsiteAgeGate(page)) {
      const quickResult = await Promise.race([
        afterAgeGateDownload.then(download => download ? { download } : null),
        resolveWhenDlsiteSplitDownloadPage(page),
        resolveWhenBlankPageStalls(page)
      ]);
      if (quickResult?.download) {
        return quickResult.download;
      }

      if (quickResult?.splitDownload?.isSplitDownloadPage) {
        afterAgeGateDownload.catch(() => {});
        return {
          skipped: true,
          reason: "split_download_page",
          partCount: quickResult.splitDownload.partCount
        };
      }

      if (quickResult?.blankPage) {
        afterAgeGateDownload.catch(() => {});
        return {
          skipped: true,
          reason: "blank_page_no_download"
        };
      }

      const download = await afterAgeGateDownload;
      if (download) {
        return download;
      }
    }
  }

  const splitDownload = selectedProvider === providers.dlsite
    ? await detectDlsiteSplitDownloadPage(page)
    : null;
  if (splitDownload?.isSplitDownloadPage) {
    return {
      skipped: true,
      reason: "split_download_page",
      partCount: splitDownload.partCount
    };
  }

  throw new Error(`No browser download was started at ${new URL(page.url()).origin}${new URL(page.url()).pathname}`);
}

function isPlaywrightTimeout(error) {
  return /Timeout .* exceeded/i.test(String(error?.message ?? error));
}

async function tryPassDlsiteAgeGate(page) {
  try {
    const clicked = await page.evaluate(() => {
      const candidates = Array.from(document.querySelectorAll("a[href], button, input[type='submit'], input[type='button']"));
      const target = candidates.find(element => {
        const href = element.getAttribute("href") || "";
        const text = `${element.textContent || ""} ${element.getAttribute("value") || ""} ${element.getAttribute("alt") || ""}`;
        return /age|adult|confirm|consent|enter|yes|18|はい|同意|入場|進む/i.test(`${href} ${text}`);
      });
      if (!target) {
        return false;
      }

      target.click();
      return true;
    });
    if (!clicked) {
      return false;
    }

    await page.waitForTimeout(options.minDelayMs);
    await page.waitForLoadState("domcontentloaded", { timeout: 15_000 }).catch(() => {});
    await page.waitForTimeout(options.minDelayMs);
    return true;
  } catch {
    return false;
  }
}

async function detectDlsiteAgeGatePage(page) {
  try {
    return await page.evaluate(() => {
      if (location.pathname.includes("/download/split/")) {
        return false;
      }

      const text = (document.body?.innerText || "").replace(/\s+/g, " ");
      if (!/(18|年齢|adult|age|確認|はい|同意|入場|進む)/i.test(text)) {
        return false;
      }

      return Array.from(document.querySelectorAll("a[href], button, input[type='submit'], input[type='button']"))
        .some(element => {
          const href = element.getAttribute("href") || "";
          const label = `${element.textContent || ""} ${element.getAttribute("value") || ""} ${element.getAttribute("alt") || ""}`;
          return /age|adult|confirm|consent|enter|yes|18|はい|同意|入場|進む/i.test(`${href} ${label}`);
        });
    });
  } catch {
    return false;
  }
}

async function waitForDlsiteAgeGatePage(page) {
  const deadline = Date.now() + 8_000;
  await page.waitForLoadState("domcontentloaded", { timeout: 3_000 }).catch(() => {});
  while (Date.now() < deadline) {
    if (await detectDlsiteAgeGatePage(page)) {
      return true;
    }

    await page.waitForTimeout(500);
  }

  return await detectDlsiteAgeGatePage(page);
}

function resolveWhenDlsiteAgeGatePage(page) {
  return new Promise(resolve => {
    waitForDlsiteAgeGatePage(page).then(ageGate => {
      if (ageGate) {
        resolve({ ageGate: true });
      }
    }).catch(() => {});
  });
}

async function detectDlsiteSplitDownloadPage(page) {
  try {
    return await page.evaluate(() => {
      const isSplitUrl = location.pathname.includes("/download/split/");
      const text = document.body?.innerText || "";
      const partNames = text.match(/\b[RVB]?J\d{5,}\.part\d{2}\.(?:exe|rar|zip|7z)\b/gi) || [];
      const downloadControls = Array.from(document.querySelectorAll("a, button, input[type='button'], input[type='submit']"))
        .filter(element => /download|ダウンロード/i.test(`${element.textContent || ""} ${element.getAttribute("value") || ""} ${element.getAttribute("href") || ""}`));
      return {
        isSplitDownloadPage: isSplitUrl || partNames.length >= 2 && downloadControls.length >= 2,
        partCount: new Set(partNames.map(value => value.toLowerCase())).size
      };
    });
  } catch {
    return null;
  }
}

async function waitForDlsiteSplitDownloadPage(page) {
  const deadline = Date.now() + 8_000;
  await page.waitForLoadState("domcontentloaded", { timeout: 3_000 }).catch(() => {});
  while (Date.now() < deadline) {
    const detected = await detectDlsiteSplitDownloadPage(page);
    if (detected?.isSplitDownloadPage) {
      return detected;
    }

    await page.waitForTimeout(500);
  }

  return await detectDlsiteSplitDownloadPage(page);
}

function resolveWhenDlsiteSplitDownloadPage(page) {
  return new Promise(resolve => {
    waitForDlsiteSplitDownloadPage(page).then(splitDownload => {
      if (splitDownload?.isSplitDownloadPage) {
        resolve({ splitDownload });
      }
    }).catch(() => {});
  });
}

function resolveWhenBlankPageStalls(page) {
  return new Promise(resolve => {
    setTimeout(() => {
      try {
        if (page.url() === "about:blank") {
          resolve({ blankPage: true });
        }
      } catch {
        resolve({ blankPage: true });
      }
    }, 8_000);
  });
}

function buildDlsiteDownloadUrl(work, externalWorkId) {
  const siteId = String(work.raw?.siteId || "maniax");
  return `https://www.dlsite.com/${encodeURIComponent(siteId)}/download/=/product_id/${encodeURIComponent(externalWorkId)}.html`;
}

function buildDmmDownloadUrl(work, externalWorkId) {
  if (typeof work.downloadUrl === "string" && work.downloadUrl.length > 0) {
    return work.downloadUrl;
  }

  return `https://www.dmm.co.jp/dc/-/proxy/=/transfer_type=download/shop=doujin/product_id=${encodeURIComponent(externalWorkId)}/`;
}

async function ensureProviderSession(page, selectedProvider) {
  if (selectedProvider !== providers.dmm) {
    return;
  }

  let currentUrl;
  try {
    currentUrl = new URL(page.url());
  } catch {
    return;
  }

  if (currentUrl.hostname !== "accounts.dmm.co.jp") {
    return;
  }

  const submit = page.locator('button[type="submit"]').first();
  if (await submit.count() === 0) {
    return;
  }

  await submit.click();
  await page.waitForTimeout(options.minDelayMs);
  await page.waitForLoadState("domcontentloaded", { timeout: 15_000 }).catch(() => {});
  await page.waitForTimeout(options.minDelayMs);
}

async function readArchiveConsumed(directory) {
  const markerPath = path.join(directory, archiveConsumedFileName);
  try {
    const raw = await fs.readFile(markerPath, "utf8");
    return parseJsonText(raw);
  } catch (error) {
    if (error?.code === "ENOENT") {
      return null;
    }

    throw new Error(`Failed to read archive consumed marker: ${markerPath}: ${formatErrorMessage(error)}`);
  }
}

async function readRequiredJsonFile(filePath, label) {
  try {
    return parseJsonText(await fs.readFile(filePath, "utf8"));
  } catch (error) {
    throw new Error(`Failed to read ${label}: ${filePath}: ${formatErrorMessage(error)}`);
  }
}

function formatErrorMessage(error) {
  return String(error?.message ?? error);
}

function validateStringArray(value, filePath, propertyName) {
  if (!Array.isArray(value)) {
    throw new Error(`Invalid ${propertyName} in ${filePath}: expected an array.`);
  }

  return value;
}

async function readRegisteredWorkIds(selectedProvider) {
  const registeredPath = path.join(selectedProvider.exports, "registered-work-ids.json");
  const parsed = await readRequiredJsonFile(registeredPath, "registered work IDs");
  const ids = validateStringArray(parsed.externalWorkIds, registeredPath, "externalWorkIds");
  return new Set(ids
    .map(id => String(id ?? "").trim().toLowerCase())
    .filter(Boolean));
}

async function moveDownloadArtifact(download, destinationPath) {
  const artifactPath = await download.path();
  if (!artifactPath) {
    throw new Error("Playwright did not expose a local download artifact path.");
  }

  await fs.mkdir(path.dirname(destinationPath), { recursive: true });
  await fs.rm(destinationPath, { force: true });
  try {
    await fs.rename(artifactPath, destinationPath);
  } catch (error) {
    if (error?.code === "EXDEV") {
      throw new Error(`Download artifact is on a different volume and would require a copy: ${artifactPath} -> ${destinationPath}`);
    }

    throw error;
  }

  return artifactPath;
}

async function listCompletedFiles(directory) {
  try {
    const entries = await fs.readdir(directory, { withFileTypes: true });
    return entries
      .filter(entry => entry.isFile())
      .map(entry => path.join(directory, entry.name))
      .filter(file => !file.toLowerCase().endsWith(".crdownload"))
      .filter(file => path.basename(file).toLowerCase() !== archiveConsumedFileName);
  } catch (error) {
    if (error?.code === "ENOENT") {
      return [];
    }

    throw new Error(`Failed to list downloaded files: ${directory}: ${formatErrorMessage(error)}`);
  }
}

function sanitizeFileName(value) {
  return value.replace(/[<>:"/\\|?*\u0000-\u001F]/g, "_").trim() || "download";
}

function emitProgress(progress) {
  console.log(`PROGRESS_JSON ${JSON.stringify(progress)}`);
}

async function mapWithConcurrency(items, concurrency, mapper) {
  const results = new Array(items.length);
  let nextIndex = 0;
  const workerCount = Math.min(Math.max(1, concurrency), items.length);
  await Promise.all(Array.from({ length: workerCount }, async () => {
    while (nextIndex < items.length) {
      const index = nextIndex++;
      results[index] = await mapper(items[index], index);
    }
  }));

  return results;
}

async function launchContext(selectedProvider) {
  try {
    return await chromium.launchPersistentContext(selectedProvider.profile, {
      acceptDownloads: true,
      downloadsPath: selectedProvider.downloadArtifacts,
      headless: false,
      viewport: { width: 1360, height: 900 },
      locale: "ja-JP",
      timezoneId: "Asia/Tokyo"
    });
  } catch (error) {
    if (String(error?.message ?? error).includes("Target page, context or browser has been closed")) {
      throw new Error(`Could not open the ${selectedProvider.label} browser profile. Close any existing store-browser window for this provider, then retry.`);
    }

    throw error;
  }
}

async function installRoutes(context) {
  await context.route("**/*", route => {
    const type = route.request().resourceType();
    if (type === "image" || type === "media" || type === "font") {
      return route.abort();
    }

    return route.continue();
  });
}

function waitForContextClose(context) {
  return new Promise(resolve => {
    context.on("close", resolve);
  });
}

function slugify(value) {
  return value
    .toLowerCase()
    .replace(/[^a-z0-9]+/g, "-")
    .replace(/^-+|-+$/g, "")
    .slice(0, 80) || "page";
}

function parseOptions(values) {
  const minDelayArg = values.find(value => value.startsWith("--min-delay-ms="));
  const minDelayMs = minDelayArg
    ? Number.parseInt(minDelayArg.slice("--min-delay-ms=".length), 10)
    : 1000;
  const limitArg = values.find(value => value.startsWith("--limit="));
  const parsedLimit = limitArg
    ? Number.parseInt(limitArg.slice("--limit=".length), 10)
    : null;

  return {
    allowMedia: values.includes("--allow-media"),
    force: values.includes("--force"),
    limit: Number.isFinite(parsedLimit) ? Math.max(0, parsedLimit) : null,
    minDelayMs: Number.isFinite(minDelayMs) ? Math.max(1000, minDelayMs) : 1000
  };
}
