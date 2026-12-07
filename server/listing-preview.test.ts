import { describe, expect, it } from "vitest";

import { extractListingMetadata, isPublicAddress, publicHttpUrl } from "./listing-preview.ts";

describe("listing preview", () => {
  it("extracts Open Graph listing data and resolves a relative image", () => {
    const html = `<!doctype html><html><head>
      <meta property="og:title" content="Безжични слушалки">
      <meta property="og:description" content="Шумопотискане и 30 часа батерия.">
      <meta property="og:image" content="/media/headphones.jpg">
      <meta property="og:site_name" content="Example Shop">
      <meta property="product:price:amount" content="199.90">
      <meta property="product:price:currency" content="BGN">
      </head><body></body></html>`;
    const data = extractListingMetadata(html, "https://shop.example/item/1");
    expect(data).toMatchObject({
      title: "Безжични слушалки",
      description: "Шумопотискане и 30 часа батерия.",
      price: "199.90 BGN",
      store: "Example Shop",
      imageFile: "https://shop.example/media/headphones.jpg",
    });
  });

  it("falls back to JSON-LD Product and the page title", () => {
    const html = `<!doctype html><html><head><title>Fallback title</title>
      <script type="application/ld+json">{"@context":"https://schema.org","@type":"Product","name":"JSON Product","description":"JSON description","image":["https://cdn.example/p.png"],"offers":{"@type":"Offer","price":42,"priceCurrency":"EUR"}}</script>
      </head></html>`;
    const data = extractListingMetadata(html, "https://shop.example/p");
    expect(data).toMatchObject({
      title: "JSON Product",
      description: "JSON description",
      price: "42 EUR",
      imageFile: "https://cdn.example/p.png",
    });
  });

  it("prefers JSON-LD when Open Graph only repeats the shop name", () => {
    const html = `<!doctype html><html><head>
      <meta property="og:site_name" content="Amazon.com.be">
      <meta property="og:title" content="Amazon">
      <meta property="og:description" content="Amazon">
      <meta property="og:image" content="https://m.media-amazon.com/images/G/01/share-icons/previewdoh/amazon.png">
      <title>Worm Gear Motor 24V, 500rpm</title>
      <script type="application/ld+json">{"@context":"https://schema.org","@type":"Product","name":"Worm Gear Motor 24V, 500rpm","description":"Metal gearbox, 8mm shaft.","image":"https://m.media-amazon.com/images/I/real.jpg","offers":{"@type":"Offer","price":"24.39","priceCurrency":"EUR"}}</script>
      </head></html>`;
    const data = extractListingMetadata(html, "https://www.amazon.com.be/-/en/dp/B08CC7Z1L4");
    expect(data).toMatchObject({
      title: "Worm Gear Motor 24V, 500rpm",
      description: "Metal gearbox, 8mm shaft.",
      price: "24.39 EUR",
      imageFile: "https://m.media-amazon.com/images/I/real.jpg",
    });
  });

  it("rejects a page whose only title is the shop's own name", () => {
    const html = `<!doctype html><html><head>
      <meta property="og:site_name" content="Amazon.de">
      <meta property="og:title" content="Amazon">
      <meta property="og:image" content="https://m.media-amazon.com/images/G/01/share-icons/previewdoh/amazon.png">
      </head></html>`;
    expect(extractListingMetadata(html, "https://www.amazon.de/dp/B08P3MKRF5").title).toBe("");
  });

  it("does not use a share icon as the product image", () => {
    const html = `<!doctype html><html><head>
      <meta property="og:site_name" content="Amazon.de">
      <meta property="og:title" content="Amazon">
      <meta property="og:image" content="https://m.media-amazon.com/images/G/01/share-icons/previewdoh/amazon.png">
      <title>DC 24V Mini Getriebemotor</title>
      </head></html>`;
    const data = extractListingMetadata(html, "https://www.amazon.de/dp/B07GJC6L1L");
    expect(data.title).toBe("DC 24V Mini Getriebemotor");
    expect(data.imageFile).toBeUndefined();
  });

  it("keeps a descriptive title in a non-Latin script", () => {
    const html = `<!doctype html><html><head>
      <meta property="og:site_name" content="eMAG.bg">
      <meta property="og:title" content="eMAG.bg - Широка гама продукти">
      <meta property="og:description" content="Поръчай онлайн и с доставка до врата!">
      </head></html>`;
    const data = extractListingMetadata(html, "https://www.emag.bg/");
    expect(data.title).toBe("eMAG.bg - Широка гама продукти");
  });

  it("rejects loopback, private, link-local and credential URLs", async () => {
    for (const url of [
      "http://127.0.0.1/",
      "http://localhost/",
      "http://10.1.2.3/",
      "http://192.168.1.1/",
      "http://169.254.1.1/",
      "http://[::1]/",
      "https://user:pass@example.com/",
      "file:///etc/passwd",
    ]) {
      await expect(publicHttpUrl(url)).resolves.toBeNull();
    }
    await expect(publicHttpUrl("https://93.184.216.34/product")).resolves.toBeTruthy();
  });

  it("classifies public and private IPs", () => {
    expect(isPublicAddress("93.184.216.34")).toBe(true);
    expect(isPublicAddress("10.0.0.1")).toBe(false);
    expect(isPublicAddress("172.16.5.4")).toBe(false);
    expect(isPublicAddress("2001:4860:4860::8888")).toBe(true);
    expect(isPublicAddress("fd00::1")).toBe(false);
  });
});
