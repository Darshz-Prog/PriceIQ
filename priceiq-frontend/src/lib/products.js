export function primaryImage(product) {
  return (
    product?.images?.find((image) => image.primaryImage)?.imageUrl ||
    product?.images?.[0]?.imageUrl ||
    ""
  );
}

export function imageAlt(product, url) {
  const found = product?.images?.find((image) => image.imageUrl === url);
  return found?.altText || product?.name || "Product image";
}

export function initials(name) {
  const parts = String(name || "")
    .trim()
    .split(/\s+/)
    .filter(Boolean);
  if (parts.length === 0) return "?";
  if (parts.length === 1) return parts[0].slice(0, 2).toUpperCase();
  return `${parts[0][0]}${parts[parts.length - 1][0]}`.toUpperCase();
}

const TINTS = ["tint-0", "tint-1", "tint-2", "tint-3", "tint-4", "tint-5"];

export function categoryTint(category) {
  const text = String(category || "product");
  let hash = 0;
  for (let index = 0; index < text.length; index += 1) {
    hash = (hash * 31 + text.charCodeAt(index)) >>> 0;
  }
  return TINTS[hash % TINTS.length];
}

export function isSoldOut(product) {
  return product?.active === false || Number(product?.stockQuantity) === 0;
}

export function plateNumber(id) {
  const value = Number(id);
  return Number.isFinite(value) && value > 0
    ? `No. ${String(value).padStart(3, "0")}`
    : "No. —";
}
