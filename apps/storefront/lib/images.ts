/**
 * Image addresses. Backend image paths (`/api/v1/catalogue/images/...`) are served through this
 * app's `/img/...` route so pages need no second origin. Module: apps/storefront.
 */
const BACKEND_IMAGE_PREFIX = "/api/v1/catalogue/images/";

/** The Storefront address of a backend image path, or undefined when there is none. */
export function imageSrc(path: string | null | undefined): string | undefined {
  if (!path) return undefined;
  return path.startsWith(BACKEND_IMAGE_PREFIX) ? `/img/${path.slice(BACKEND_IMAGE_PREFIX.length)}` : path;
}
