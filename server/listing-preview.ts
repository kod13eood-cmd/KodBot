// Product-listing previews for shopping cards. The bot can cite a merchant
// URL without handing KodBot an image; this module fetches the public page
// once, extracts the useful listing metadata, and caches a small image and
// reader view. It is deliberately not a web proxy: only the cached image is
// served back, and every network hop is checked against private addresses.
import { createHash } from "node:crypto";
import { lookup } from "node:dns/promises";
import { mkdirSync, readFileSync, renameSync, statSync, writeFileSync } from "node:fs";
import { basename, join } from "node:path";

import { DATA_DIR } from "./config.ts";

export interface ListingPreview {
  id: string;
  url: string;
  title: string;
  description?: string;
  price?: string;
  store?: string;
  image?: string;
  fetchedAt: number;
  cached: boolean;
}

interface StoredListing extends Omit<ListingPreview, "image" | "cached"> {
  version: number;
  imageMime?: string;
  imageFile?: string;
}

const CACHE_DIR = join(DATA_DIR, "listings");
/** Bump when the extractor changes in a way that makes old metadata wrong;
 * entries written by an older version are fetched again instead of shown. */
const CACHE_VERSION = 3;
const CACHE_TTL_MS = 7 * 24 * 60 * 60 * 1000;
const NEGATIVE_TTL_MS = 2 * 60 * 1000;
const HTML_LIMIT = 2 * 1024 * 1024;
const IMAGE_LIMIT = 8 * 1024 * 1024;
const FETCH_TIMEOUT_MS = 9_000;
const USER_AGENT = "KodBot/1.0 (+https://kodbot.kod13.com; listing preview)";
const memory = new Map<string, ListingPreview>();
const negative = new Map<string, { at: number; message: string }>();

function text(value: unknown, max: number): string | undefined {
  if (typeof value !== "string") return undefined;
  const clean = value.replace(/\s+/g, " ").trim();
  return clean ? clean.slice(0, max) : undefined;
}

function decodeEntities(value: string): string {
  return value
    .replace(/&amp;/gi, "&")
    .replace(/&lt;/gi, "<")
    .replace(/&gt;/gi, ">")
    .replace(/&quot;/gi, '"')
    .replace(/&#39;|&apos;/gi, "'")
    .replace(/&#x([0-9a-f]+);/gi, (_, hex: string) => String.fromCodePoint(parseInt(hex, 16)))
    .replace(/&#(\d+);/g, (_, number: string) => String.fromCodePoint(Number(number)));
}

export function extractListingMetadata(html: string, pageUrl: string) {
  return extract(html, pageUrl);
}

function stripTags(value: string): string {
  return decodeEntities(value.replace(/<[^>]*>/g, " "));
}

function attr(tag: string, name: string): string | undefined {
  const match = tag.match(new RegExp(`${name}\\s*=\\s*(?:"([^"]*)"|'([^']*)'|([^\\s>]+))`, "i"));
  return match?.[1] ?? match?.[2] ?? match?.[3];
}

function metaMap(html: string): Map<string, string> {
  const out = new Map<string, string>();
  for (const match of html.matchAll(/<meta\b[^>]*>/gi)) {
    const tag = match[0];
    const key = (attr(tag, "property") ?? attr(tag, "name") ?? "").toLowerCase();
    const content = attr(tag, "content");
    if (key && content && !out.has(key)) out.set(key, decodeEntities(content));
  }
  return out;
}

function scriptBlocks(html: string): unknown[] {
  const values: unknown[] = [];
  for (const match of html.matchAll(
    /<script\b[^>]*type\s*=\s*(?:"application\/ld\+json"|'application\/ld\+json'|application\/ld\+json)[^>]*>([\s\S]*?)<\/script>/gi,
  )) {
    try {
      values.push(JSON.parse(match[1]!.trim()));
    } catch {
      /* a broken JSON-LD block is common; ignore it and keep the meta tags */
    }
  }
  return values;
}

function findProduct(value: unknown, depth = 0): Record<string, unknown> | null {
  if (depth > 8 || !value) return null;
  if (Array.isArray(value)) {
    for (const entry of value) {
      const found = findProduct(entry, depth + 1);
      if (found) return found;
    }
    return null;
  }
  if (typeof value !== "object") return null;
  const record = value as Record<string, unknown>;
  const type = record["@type"];
  if (type === "Product" || (Array.isArray(type) && type.includes("Product"))) return record;
  for (const entry of Object.values(record)) {
    const found = findProduct(entry, depth + 1);
    if (found) return found;
  }
  return null;
}

function productImage(record: Record<string, unknown>): string | undefined {
  const raw = record.image;
  if (typeof raw === "string") return raw;
  if (Array.isArray(raw)) {
    for (const entry of raw) {
      if (typeof entry === "string") return entry;
      if (entry && typeof entry === "object" && typeof (entry as { url?: unknown }).url === "string") {
        return (entry as { url: string }).url;
      }
    }
  }
  if (raw && typeof raw === "object" && typeof (raw as { url?: unknown }).url === "string") {
    return (raw as { url: string }).url;
  }
  return undefined;
}

function productPrice(record: Record<string, unknown>): { amount?: string; currency?: string } {
  const offers = Array.isArray(record.offers) ? record.offers[0] : record.offers;
  if (!offers || typeof offers !== "object") return {};
  const offer = offers as Record<string, unknown>;
  const amount = typeof offer.price === "number" ? String(offer.price) : text(offer.price, 80);
  const currency = text(offer.priceCurrency, 12);
  return { amount, currency };
}

function resolveHttpUrl(raw: string | undefined, base: string): string | undefined {
  if (!raw) return undefined;
  try {
    const url = new URL(raw, base);
    if (url.protocol !== "http:" && url.protocol !== "https:") return undefined;
    url.hash = "";
    return url.toString();
  } catch {
    return undefined;
  }
}

function firstImage(html: string, base: string): string | undefined {
  let fallback: string | undefined;
  for (const match of html.matchAll(/<img\b[^>]*>/gi)) {
    const tag = match[0];
    const src = resolveHttpUrl(attr(tag, "src") ?? attr(tag, "data-src") ?? attr(tag, "data-lazy-src"), base);
    if (!src) continue;
    const width = Number(attr(tag, "width") ?? 0);
    const height = Number(attr(tag, "height") ?? 0);
    if ((width >= 200 && height >= 120) || /product|listing|item/i.test(attr(tag, "class") ?? "")) return src;
    fallback ??= src;
  }
  return fallback;
}

/** The shop's own name, without a TLD: `www.amazon.com.be` -> `amazon`. */
function brandName(siteName: string): string {
  const first = siteName.toLowerCase().replace(/^www\./, "").split(/[.\s/]/)[0] ?? "";
  return first.replace(/[^a-z0-9]/g, "");
}

const BRAND_SUFFIXES = [
  "com", "net", "org", "shop", "store", "bg", "de", "be", "uk", "fr", "it",
  "es", "nl", "pl", "ro", "gr", "eu", "co",
];

/** True when the value says nothing more than the shop's name, e.g. the
 * `og:title` of an Amazon product page. Such a title is not a listing. */
function isBrandOnly(value: string, brand: string): boolean {
  if (!brand) return false;
  // Keep letters from every script. Stripping non-ASCII would turn a
  // Bulgarian title such as "eMAG.bg - Широка гама продукти" into "emagbg"
  // and make it look like the shop's own name.
  const clean = stripTags(value).toLowerCase().replace(/[^\p{L}\p{N}]/gu, "");
  if (!clean) return false;
  return clean === brand || BRAND_SUFFIXES.some((suffix) => clean === `${brand}${suffix}`);
}

function extract(html: string, pageUrl: string): Omit<StoredListing, "id" | "url" | "fetchedAt" | "version"> {
  const meta = metaMap(html);
  const products = scriptBlocks(html)
    .map((value) => findProduct(value))
    .filter((value): value is Record<string, unknown> => Boolean(value));
  const product = products[0];
  const siteName = meta.get("og:site_name") ?? new URL(pageUrl).hostname.replace(/^www\./i, "");
  const brand = brandName(siteName);
  const ogTitle = meta.get("og:title") ?? meta.get("twitter:title");
  // Amazon and some other shops put a generic brand name and a share icon in
  // Open Graph while the real product name and image live in JSON-LD. Prefer
  // the specific data when the Open Graph title is just the shop's own name.
  const genericOpenGraph = ogTitle ? isBrandOnly(ogTitle, brand) : false;
  const titleTag = html.match(/<title\b[^>]*>([\s\S]*?)<\/title>/i)?.[1];
  const productName = typeof product?.name === "string" ? product.name : undefined;
  const chosenTitle =
    (!genericOpenGraph ? ogTitle : undefined) ??
    productName ??
    titleTag ??
    (genericOpenGraph ? ogTitle : undefined);
  const title = text(stripTags(chosenTitle ?? ""), 300);
  if (!title || isBrandOnly(title, brand)) return { title: "" };
  const productDescription = typeof product?.description === "string" ? product.description : undefined;
  const metaDescription = meta.get("description");
  const ogDescription = meta.get("og:description") ?? meta.get("twitter:description");
  const chosenDescription = genericOpenGraph
    ? productDescription ?? metaDescription ?? ogDescription
    : productDescription ?? ogDescription ?? metaDescription;
  const description = text(chosenDescription, 1_200);
  const parsedPrice = product ? productPrice(product) : {};
  const amount = text(
    meta.get("product:price:amount") ?? meta.get("og:price:amount") ?? parsedPrice.amount,
    40,
  );
  const currency = text(meta.get("product:price:currency") ?? meta.get("og:price:currency") ?? parsedPrice.currency, 12);
  const price =
    amount && currency && !amount.includes(currency) ? `${amount} ${currency}` : amount;
  const metaImage =
    meta.get("og:image") ??
    meta.get("og:image:secure_url") ??
    meta.get("twitter:image");
  const structuredImage = product ? productImage(product) : undefined;
  const imageRaw = genericOpenGraph
    ? structuredImage
    : metaImage ?? structuredImage ?? firstImage(html, pageUrl);
  const store = text(siteName, 120);
  return {
    title,
    ...(description ? { description } : {}),
    ...(price ? { price } : {}),
    ...(store ? { store } : {}),
    ...(resolveHttpUrl(imageRaw, pageUrl) ? { imageFile: resolveHttpUrl(imageRaw, pageUrl) } : {}),
  };
}

function ipv4Public(ip: string): boolean {
  const parts = ip.split(".").map(Number);
  if (parts.length !== 4 || parts.some((part) => !Number.isInteger(part) || part < 0 || part > 255)) return false;
  const [a, b] = parts;
  if (a === 0 || a === 10 || a === 127) return false;
  if (a === 100 && b >= 64 && b <= 127) return false;
  if (a === 169 && b === 254) return false;
  if (a === 172 && b >= 16 && b <= 31) return false;
  if (a === 192 && b === 168) return false;
  if (a === 192 && b === 0) return false;
  if (a === 198 && (b === 18 || b === 19)) return false;
  if (a >= 224) return false;
  return true;
}

function ipv6Public(ip: string): boolean {
  const value = ip.toLowerCase().replace(/^\[|\]$/g, "");
  if (value === "::" || value === "::1") return false;
  if (value.startsWith("fc") || value.startsWith("fd") || value.startsWith("fe8") || value.startsWith("fe9") || value.startsWith("fea") || value.startsWith("feb")) return false;
  if (value.startsWith("::ffff:")) return ipv4Public(value.slice(7));
  return true;
}

export function isPublicAddress(ip: string): boolean {
  return ip.includes(":") ? ipv6Public(ip) : ipv4Public(ip);
}

/** Accept only public http(s) URLs on the standard ports and with no
 * credentials. DNS is resolved once here; redirects are checked again. */
export async function publicHttpUrl(raw: string): Promise<URL | null> {
  let url: URL;
  try {
    url = new URL(raw.trim());
  } catch {
    return null;
  }
  if (url.protocol !== "http:" && url.protocol !== "https:") return null;
  if (url.username || url.password) return null;
  if (url.port && url.port !== "80" && url.port !== "443") return null;
  const host = url.hostname.replace(/^\[|\]$/g, "").toLowerCase();
  if (!host || host === "localhost" || host.endsWith(".local") || host.endsWith(".internal")) return null;
  if (host.includes(":") && !isPublicAddress(host)) return null;
  if (/^\d+\.\d+\.\d+\.\d+$/.test(host)) return isPublicAddress(host) ? url : null;
  try {
    const addresses = await lookup(host, { all: true, verbatim: true });
    if (!addresses.length || addresses.some((entry) => !isPublicAddress(entry.address))) return null;
  } catch {
    return null;
  }
  return url;
}

async function readLimited(response: Response, limit: number): Promise<Buffer> {
  const reader = response.body?.getReader();
  if (!reader) return Buffer.alloc(0);
  const chunks: Buffer[] = [];
  let total = 0;
  for (;;) {
    const { done, value } = await reader.read();
    if (done) break;
    total += value.byteLength;
    if (total > limit) {
      await reader.cancel().catch(() => undefined);
      throw new Error("the listing is too large to preview");
    }
    chunks.push(Buffer.from(value));
  }
  return Buffer.concat(chunks);
}

async function fetchPage(url: URL): Promise<{ html: string; finalUrl: URL }> {
  let current = url;
  for (let hop = 0; hop < 4; hop += 1) {
    const response = await fetch(current, {
      redirect: "manual",
      headers: { "user-agent": USER_AGENT, accept: "text/html,application/xhtml+xml" },
      signal: AbortSignal.timeout(FETCH_TIMEOUT_MS),
    });
    if (response.status >= 300 && response.status < 400) {
      const location = response.headers.get("location");
      if (!location) throw new Error("the listing redirected without a location");
      const next = await publicHttpUrl(new URL(location, current).toString());
      if (!next) throw new Error("the listing redirected to a private address");
      current = next;
      continue;
    }
    if (!response.ok) throw new Error(`the listing answered HTTP ${response.status}`);
    const contentType = response.headers.get("content-type") ?? "";
    if (!contentType.includes("text/html") && !contentType.includes("application/xhtml")) {
      throw new Error("that link is not an HTML listing");
    }
    return { html: (await readLimited(response, HTML_LIMIT)).toString("utf8"), finalUrl: current };
  }
  throw new Error("the listing redirected too many times");
}

async function fetchImage(url: URL, hop = 0): Promise<{ bytes: Buffer; mime: string } | null> {
  if (hop > 3) return null;
  try {
    const response = await fetch(url, {
      redirect: "manual",
      headers: { "user-agent": USER_AGENT, accept: "image/*" },
      signal: AbortSignal.timeout(FETCH_TIMEOUT_MS),
    });
    if (response.status >= 300 && response.status < 400) {
      const location = response.headers.get("location");
      if (!location) return null;
      const next = await publicHttpUrl(new URL(location, url).toString());
      if (!next) return null;
      return fetchImage(next, hop + 1);
    }
    if (!response.ok) return null;
    const mime = (response.headers.get("content-type") ?? "").split(";")[0]!.trim().toLowerCase();
    if (!mime.startsWith("image/") || mime === "image/svg+xml") return null;
    return { bytes: await readLimited(response, IMAGE_LIMIT), mime };
  } catch {
    return null;
  }
}

function extensionFor(mime: string): string {
  if (mime === "image/png") return "png";
  if (mime === "image/webp") return "webp";
  if (mime === "image/gif") return "gif";
  if (mime === "image/avif") return "avif";
  return "jpg";
}

function listingId(url: string): string {
  return createHash("sha256").update(url).digest("hex").slice(0, 32);
}

function readStored(id: string): StoredListing | null {
  try {
    const parsed = JSON.parse(readFileSync(join(CACHE_DIR, `${id}.json`), "utf8")) as StoredListing;
    if (parsed.version !== CACHE_VERSION || !parsed.title || typeof parsed.fetchedAt !== "number") return null;
    return parsed;
  } catch {
    return null;
  }
}

function toPreview(stored: StoredListing, cached: boolean): ListingPreview {
  return {
    id: stored.id,
    url: stored.url,
    title: stored.title,
    ...(stored.description ? { description: stored.description } : {}),
    ...(stored.price ? { price: stored.price } : {}),
    ...(stored.store ? { store: stored.store } : {}),
    ...(stored.imageFile ? { image: `/api/listings/${stored.id}/image` } : {}),
    fetchedAt: stored.fetchedAt,
    cached,
  };
}

/** Fetch and cache a public listing. A cached result is returned for seven
 * days; failures are remembered briefly so a card cannot hammer a dead host. */
export async function previewListing(rawUrl: string): Promise<ListingPreview> {
  const normalized = await publicHttpUrl(rawUrl);
  if (!normalized) throw Object.assign(new Error("Enter a public http(s) listing link."), { status: 400 });
  normalized.hash = "";
  const url = normalized.toString();
  const id = listingId(url);
  const hit = memory.get(id);
  if (hit && Date.now() - hit.fetchedAt < CACHE_TTL_MS) return { ...hit, cached: true };
  const stored = readStored(id);
  if (stored && Date.now() - stored.fetchedAt < CACHE_TTL_MS) {
    const preview = toPreview(stored, true);
    memory.set(id, preview);
    return preview;
  }
  const failure = negative.get(id);
  if (failure && Date.now() - failure.at < NEGATIVE_TTL_MS) {
    throw Object.assign(new Error(failure.message), { status: 502 });
  }

  try {
    const page = await fetchPage(normalized);
    const extracted = extract(page.html, page.finalUrl.toString());
    if (!extracted.title) throw new Error("the page has no readable listing title");
    let imageFile: string | undefined;
    let imageMime: string | undefined;
    const imageUrl = extracted.imageFile ? await publicHttpUrl(extracted.imageFile) : null;
    if (imageUrl) {
      const image = await fetchImage(imageUrl);
      if (image) {
        mkdirSync(CACHE_DIR, { recursive: true, mode: 0o700 });
        imageFile = `${id}.${extensionFor(image.mime)}`;
        writeFileSync(join(CACHE_DIR, imageFile), image.bytes, { mode: 0o600 });
        imageMime = image.mime;
      }
    }
    const record: StoredListing = {
      version: CACHE_VERSION,
      id,
      url: page.finalUrl.toString(),
      title: extracted.title,
      ...(extracted.description ? { description: extracted.description } : {}),
      ...(extracted.price ? { price: extracted.price } : {}),
      ...(extracted.store ? { store: extracted.store } : {}),
      ...(imageFile ? { imageFile, imageMime } : {}),
      fetchedAt: Date.now(),
    };
    mkdirSync(CACHE_DIR, { recursive: true, mode: 0o700 });
    const temporary = join(CACHE_DIR, `.${id}.${process.pid}.tmp`);
    writeFileSync(temporary, JSON.stringify(record), { mode: 0o600 });
    renameSync(temporary, join(CACHE_DIR, `${id}.json`));
    const preview = toPreview(record, false);
    memory.set(id, preview);
    return preview;
  } catch (error) {
    const message = error instanceof Error ? error.message : String(error);
    negative.set(id, { at: Date.now(), message });
    throw Object.assign(new Error(message), { status: 502 });
  }
}

/** Serve only the cached image for a listing id; never proxy arbitrary URLs. */
export function cachedListingImage(id: string): { bytes: Buffer; mime: string } | null {
  if (!/^[a-f0-9]{32}$/.test(id)) return null;
  const stored = readStored(id);
  if (!stored?.imageFile) return null;
  const name = basename(stored.imageFile);
  if (name !== stored.imageFile) return null;
  try {
    const path = join(CACHE_DIR, name);
    if (!statSync(path).isFile()) return null;
    return { bytes: readFileSync(path), mime: stored.imageMime ?? "image/jpeg" };
  } catch {
    return null;
  }
}
