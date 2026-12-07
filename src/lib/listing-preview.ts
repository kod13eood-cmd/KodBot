// Cached merchant-listing metadata for shopping cards. The server fetches and
// stores the page once; this client only dedupes requests and limits how many
// cards hit the network at the same time.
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

const cache = new Map<string, ListingPreview>();
const pending = new Map<string, Promise<ListingPreview>>();
const queue: Array<() => void> = [];
let active = 0;
const MAX_ACTIVE = 3;

function runNext() {
  if (active >= MAX_ACTIVE) return;
  const next = queue.shift();
  if (!next) return;
  active += 1;
  next();
}

export function cachedListingPreview(url: string): ListingPreview | undefined {
  return cache.get(url);
}

/** Load one listing preview. Concurrent callers share the same request, and
 * only three merchant pages are fetched at a time. */
export function loadListingPreview(url: string): Promise<ListingPreview> {
  const hit = cache.get(url);
  if (hit) return Promise.resolve(hit);
  const inFlight = pending.get(url);
  if (inFlight) return inFlight;
  const promise = new Promise<ListingPreview>((resolve, reject) => {
    const start = () => {
      fetch(`/api/listings/preview?url=${encodeURIComponent(url)}`, {
        headers: { accept: "application/json" },
      })
        .then(async (response) => {
          const body = await response.json().catch(() => ({}));
          if (!response.ok) throw new Error(body.error || `Listing preview failed (${response.status})`);
          return body as ListingPreview;
        })
        .then((preview) => {
          cache.set(url, preview);
          resolve(preview);
        })
        .catch(reject)
        .finally(() => {
          pending.delete(url);
          active -= 1;
          runNext();
        });
    };
    queue.push(start);
    runNext();
  });
  pending.set(url, promise);
  return promise;
}
