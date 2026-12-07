import { createPortal } from "react-dom";
import { useEffect, useState } from "react";
import { ExternalLink, Image as ImageIcon, Info, Loader2, Star, X } from "lucide-react";

import { useI18n } from "@/lib/i18n";
import {
  cachedListingPreview,
  loadListingPreview,
  type ListingPreview,
} from "@/lib/listing-preview";
import type { ProductCardItem } from "@/lib/product-cards";

function formatWhen(at: number, locale: string): string {
  return new Date(at).toLocaleString(locale === "bg" ? "bg-BG" : undefined, {
    dateStyle: "medium",
    timeStyle: "short",
  });
}

function ImageLightbox({ src, alt, onClose }: { src: string; alt: string; onClose: () => void }) {
  const { t } = useI18n();
  useEffect(() => {
    const onKey = (event: KeyboardEvent) => {
      if (event.key === "Escape") onClose();
    };
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, [onClose]);
  return createPortal(
    <div
      className="fixed inset-0 z-[100] flex items-center justify-center bg-black/85 p-4"
      role="dialog"
      aria-modal="true"
      aria-label={alt}
      onClick={onClose}
    >
      <button
        onClick={onClose}
        aria-label={t("Close image")}
        className="absolute right-4 top-4 rounded-full bg-black/50 p-2 text-white hover:bg-black/70"
      >
        <X size={20} />
      </button>
      <img
        src={src}
        alt={alt}
        onClick={(event) => event.stopPropagation()}
        className="max-h-[92vh] max-w-[94vw] rounded-lg bg-white object-contain shadow-2xl"
      />
    </div>,
    document.body,
  );
}

function ListingPreviewModal({
  item,
  preview,
  loading,
  error,
  onClose,
  onOpenImage,
  onRetry,
}: {
  item: ProductCardItem;
  preview: ListingPreview | null;
  loading: boolean;
  error: string | null;
  onClose: () => void;
  onOpenImage: (src: string) => void;
  onRetry: () => void;
}) {
  const { t, locale } = useI18n();
  useEffect(() => {
    const onKey = (event: KeyboardEvent) => {
      if (event.key === "Escape") onClose();
    };
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, [onClose]);
  const image = preview?.image ?? item.image;
  return createPortal(
    <div className="fixed inset-0 z-[95] flex items-center justify-center bg-black/70 p-3 sm:p-6" onClick={onClose}>
      <div
        className="flex max-h-[92vh] w-full max-w-[720px] flex-col overflow-hidden rounded-2xl border border-hairline/50 bg-app shadow-2xl"
        onClick={(event) => event.stopPropagation()}
        role="dialog"
        aria-modal="true"
        aria-label={preview?.title ?? item.title}
      >
        <div className="flex items-start gap-3 border-b border-hairline/40 px-4 py-3">
          <div className="min-w-0 flex-1">
            <div className="text-[15px] font-semibold text-ink">{preview?.title ?? item.title}</div>
            <div className="mt-0.5 text-[11.5px] text-ink-secondary">
              {[preview?.store ?? item.store, preview?.price ?? item.price].filter(Boolean).join(" · ")}
            </div>
          </div>
          <button
            onClick={onClose}
            aria-label={t("Close")}
            className="rounded-md p-1.5 text-ink-secondary hover:bg-raised hover:text-ink"
          >
            <X size={18} />
          </button>
        </div>
        <div className="min-h-0 overflow-y-auto">
          {loading ? (
            <div className="flex items-center justify-center gap-2 px-6 py-16 text-[13px] text-ink-secondary">
              <Loader2 size={15} className="animate-spin" /> {t("Loading listing…")}
            </div>
          ) : (
            <>
              {image && (
                <button
                  onClick={() => onOpenImage(image)}
                  className="block w-full bg-white"
                  aria-label={t("Open image full screen")}
                >
                  <img
                    src={image}
                    alt=""
                    className="max-h-[360px] w-full object-contain p-3"
                    referrerPolicy="no-referrer"
                  />
                </button>
              )}
              <div className="flex flex-col gap-3 px-5 py-4">
                {item.note && (
                  <p className="text-[13px] leading-relaxed text-ink-secondary">{item.note}</p>
                )}
                {preview?.description && (
                  <p className="whitespace-pre-wrap text-[13px] leading-relaxed text-ink-secondary">
                    {preview.description}
                  </p>
                )}
                {error && (
                  <div className="flex items-center justify-between gap-2 rounded-lg border border-warning/30 bg-warning/10 px-3 py-2 text-[12px] text-warning">
                    <span className="min-w-0 break-words">{t("Couldn't load the listing details.")}</span>
                    <button
                      onClick={onRetry}
                      className="shrink-0 rounded-md border border-warning/40 px-2 py-0.5 font-medium hover:bg-warning/15"
                    >
                      {t("Retry")}
                    </button>
                  </div>
                )}
                <div className="flex flex-wrap items-center gap-2">
                  <a
                    href={item.url}
                    target="_blank"
                    rel="noreferrer"
                    className="flex items-center gap-1.5 rounded-lg bg-accent px-3 py-1.5 text-[12.5px] font-medium text-white hover:brightness-110"
                  >
                    {t("Open in browser")} <ExternalLink size={12} />
                  </a>
                  {preview && preview.fetchedAt > 0 && (
                    <span className="text-[10.5px] text-ink-secondary/70">
                      {t("Cached {when}", { when: formatWhen(preview.fetchedAt, locale) })}
                    </span>
                  )}
                </div>
              </div>
            </>
          )}
        </div>
      </div>
    </div>,
    document.body,
  );
}

function ProductCard({ item }: { item: ProductCardItem }) {
  const { t } = useI18n();
  const [preview, setPreview] = useState<ListingPreview | null>(() => cachedListingPreview(item.url) ?? null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [detailsOpen, setDetailsOpen] = useState(false);
  const [lightbox, setLightbox] = useState<string | null>(null);
  const [imageFailed, setImageFailed] = useState(false);

  const load = async () => {
    if (preview) return preview;
    setLoading(true);
    setError(null);
    try {
      const next = await loadListingPreview(item.url);
      setPreview(next);
      return next;
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : String(cause));
      return null;
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    if (!item.image && !preview) void load();
    // The item's URL is the cache key; re-running on every render would hammer
    // a merchant while a slow page is still being fetched.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [item.url]);

  const displayImage = imageFailed ? preview?.image : item.image ?? preview?.image;
  const openImage = (src: string) => setLightbox(src);
  const openImageOrDetails = () => {
    if (displayImage) openImage(displayImage);
    else {
      setDetailsOpen(true);
      void load();
    }
  };
  const openDetails = () => {
    setDetailsOpen(true);
    void load();
  };

  return (
    <>
      <article className="flex min-w-0 flex-col overflow-hidden rounded-xl border border-hairline/40 bg-card">
        {displayImage ? (
          <button onClick={openImageOrDetails} className="group relative block bg-white" aria-label={t("Open image full screen")}>
            <img
              src={displayImage}
              alt=""
              loading="lazy"
              referrerPolicy="no-referrer"
              onError={() => {
                setImageFailed(true);
                void load();
              }}
              className="h-36 w-full object-contain p-2 transition-transform group-hover:scale-[1.02]"
            />
            <span className="absolute bottom-1.5 right-1.5 rounded bg-black/55 p-1 text-white opacity-0 transition-opacity group-hover:opacity-100">
              <ImageIcon size={12} />
            </span>
          </button>
        ) : (
          <button
            onClick={openDetails}
            className="flex h-36 flex-col items-center justify-center gap-1.5 bg-inset px-3 text-center text-ink-secondary"
          >
            {loading ? <Loader2 size={18} className="animate-spin text-accent" /> : <ImageIcon size={20} />}
            <span className="text-[10.5px]">
              {loading ? t("Loading listing…") : t("Product image unavailable")}
            </span>
          </button>
        )}
        <div className="flex min-h-0 flex-1 flex-col gap-1.5 p-3">
          <div className="line-clamp-2 text-[13px] font-medium leading-snug text-ink">{item.title}</div>
          <div className="flex flex-wrap items-center gap-x-2 gap-y-1 text-[11.5px] text-ink-secondary">
            {item.price && <span className="font-semibold text-ink">{item.price}</span>}
            {item.store && <span className="truncate">{item.store}</span>}
            {item.rating !== undefined && (
              <span className="inline-flex items-center gap-0.5" title={`${item.rating} / 5`}>
                <Star size={11} className="fill-current" /> {item.rating.toFixed(1)}
                {item.reviews !== undefined && <span className="text-ink-secondary/70">({item.reviews})</span>}
              </span>
            )}
          </div>
          {item.note && <div className="line-clamp-2 text-[11.5px] leading-relaxed text-ink-secondary">{item.note}</div>}
          <div className="mt-auto flex flex-wrap items-center gap-1.5 pt-0.5">
            <button
              onClick={openDetails}
              className="inline-flex items-center gap-1 rounded-lg border border-hairline/40 px-2.5 py-1.5 text-[11.5px] font-medium text-ink hover:bg-raised"
            >
              <Info size={11} /> {t("View details")}
            </button>
            <a
              href={item.url}
              target="_blank"
              rel="noreferrer"
              className="inline-flex w-fit items-center gap-1 rounded-lg bg-raised px-2.5 py-1.5 text-[11.5px] font-medium text-ink hover:bg-raised-hover"
            >
              {t("Buy now")} <ExternalLink size={11} />
            </a>
          </div>
        </div>
      </article>
      {detailsOpen && (
        <ListingPreviewModal
          item={item}
          preview={preview}
          loading={loading}
          error={error}
          onClose={() => setDetailsOpen(false)}
          onOpenImage={openImage}
          onRetry={() => void load()}
        />
      )}
      {lightbox && <ImageLightbox src={lightbox} alt={item.title} onClose={() => setLightbox(null)} />}
    </>
  );
}

/** A compact comparison card. "Buy now" is an outbound link to the merchant,
 * not a payment flow. The image and details stay in the app; the cached
 * listing preview is the internal reader view. */
export function ProductCards({ items }: { items: ProductCardItem[] }) {
  return (
    <div className="my-2 grid min-w-0 grid-cols-1 gap-2 sm:grid-cols-2 lg:grid-cols-3">
      {items.map((item) => (
        <ProductCard key={`${item.url}:${item.title}`} item={item} />
      ))}
    </div>
  );
}
