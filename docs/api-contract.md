# PriceIQ API contract — catalog revision

Source of truth: the Spring Boot code under `priceiq-backend/src/main/java/com/PriceIQ/PriceIQ`, plus `src/main/resources/db/migration`. Every endpoint and field below exists in the code. Anything the UI needs that is not in the code appears under **Backend gaps** and is not used.

- Backend: `http://localhost:8081` (`server.port: ${SERVER_PORT:8081}`)
- Auth: `Authorization: Bearer <accessToken>`
- JSON unless noted.
- Error shape: `{ "error": "string", "message": "string" }`; the catch-all may add `details`.
- CORS origins: `http://localhost:5173`, `http://127.0.0.1:5173`, `https://price-iq-one.vercel.app/` (trailing slash is in the config). Credentials allowed, all headers, GET/POST/PUT/DELETE/PATCH/OPTIONS.

## Auth rules (`SecurityConfig`)

| Rule | Effect |
| --- | --- |
| `POST /api/v1/auth/**` | public |
| `GET /api/v1/recommendations/similar/**` | public |
| `GET /api/v1/recommendations/fbt/**` | public |
| `GET /api/v1/recommendations/trending` | public |
| `/swagger-ui/**`, `/v3/api-docs/**`, `/actuator/**`, `/api/health/**`, `/oauth2/**` | public |
| `POST/PUT/DELETE /api/v1/products/**` | `ADMIN` |
| everything else | authenticated |

Consequence: `GET /api/v1/products`, `GET /api/v1/products/facets`, `GET /api/v1/products/search`, `GET /api/v1/products/{id}`, `/api/v1/prices/**`, `/api/v1/reviews/**`, and `/api/v1/analytics/**` all require a signed-in user.

## Frontend API usage

File: `priceiq-frontend/src/api/client.js`.

- Base URL: `import.meta.env.VITE_API_BASE_URL || "http://localhost:8081"`.
- Access token: `localStorage["priceiq_access_token"]`, sent as `Bearer`.
- Refresh token: `localStorage["priceiq_refresh_token"]`; one refresh retry on `401`.
- User session: `localStorage["priceiq_user"]` (`userId`, names, email, role).
- Axios instance is exported as `api`; wrappers live in `apiRoutes`.
- Routing stays: `/`, `/search`, `/recommendations`, `/products/:id`, `/cart`, `/wishlist`, `/account`, `/checkout`, `/orders/:id`, `/payments/:id`, `/admin`, `/login`, `/register`.

---

## 1. Product list / browse

`GET /api/v1/products` — authenticated

| Name | Type | Default | Notes |
| --- | --- | --- | --- |
| `page` | int | `0` | zero-based, clamped to `>= 0` |
| `size` | int | `10` | clamped to `1..100` |
| `category` | string | — | case-insensitive **exact** match |
| `brand` | string, repeatable | — | case-insensitive **exact** match; send repeated `brand=Sony&brand=Bose` or comma-separated `brand=Sony,Bose` for OR |
| `minPrice` | double | — | `currentPrice >= minPrice` |
| `maxPrice` | double | — | `currentPrice <= maxPrice` |
| `inStock` | boolean | — | `true` keeps `stockQuantity > 0`; omit for all |
| `sortBy` | string | `createdAt` | one of `createdAt`, `currentPrice`, `basePrice`, `name`, `averageRating`, `stockQuantity`, `id`; unknown values fall back to `createdAt` |
| `sortDirection` | string | `desc` | `asc` for ascending, otherwise descending |

Response: `200 Page<ProductResponse>`.

Inactive products are still included; use `inStock=true` to hide out-of-stock items.

Pages are ordered by the requested field and then by `id` as a tiebreaker, so rows that share a value (common with seeded `createdAt` timestamps) do not repeat or jump between pages.

### Facets

`GET /api/v1/products/facets` — authenticated

Response: `200 ProductFacetsResponse`

```json
{
  "categories": [{ "value": "Audio", "count": 12 }],
  "brands": [{ "value": "Sony", "count": 8 }],
  "minPrice": 499,
  "maxPrice": 249999,
  "totalProducts": 120
}
```

- `categories` and `brands` are grouped over **all** products, ordered case-insensitively by value.
- `minPrice`/`maxPrice` are over all products; null when the catalog is empty.
- Counts are global, not recalculated for the current filter selection.

### Search

`GET /api/v1/products/search` — authenticated

| Name | Type | Required | Default |
| --- | --- | --- | --- |
| `keyword` | string | yes | — |
| `page` | int | no | `0` |
| `size` | int | no | `10` |
| `category` | string | no | — |
| `brand` | string, repeatable | no | — |
| `minPrice` | double | no | — |
| `maxPrice` | double | no | — |
| `inStock` | boolean | no | — |
| `sortBy` | string | no | `createdAt` |
| `sortDirection` | string | no | `desc` |

Response: `200 Page<ProductResponse>`.

- `keyword` empty/whitespace returns the filtered catalog (same as `GET /products`).
- Matching uses case-insensitive `LIKE` on **name, brand, and category only**. Description is deliberately excluded. Every whitespace-separated term must match at least one of those fields, and a simple trailing plural is also tried without its final `s`.
- This fixes the “Headsets” issue: a product that only mentions “headset” in its description no longer matches, and “Headsets” also matches “Wireless Headset”.
- It fires a `SEARCH` event server-side for the authenticated user.

---

## 2. Product detail

`GET /api/v1/products/{productId}` — authenticated

Response: `200 ProductResponse`; `404` if not found.

Side effect: for an authenticated caller, the service fires a `PRODUCT_VIEW` event asynchronously.

`ProductResponse`
```json
{
  "id": 1,
  "name": "string",
  "description": "string",
  "sku": "string",
  "brand": "string",
  "category": "string",
  "basePrice": 0,
  "currentPrice": 0,
  "stockQuantity": 0,
  "averageRating": 0.0,
  "totalReviews": 0,
  "active": true,
  "images": [
    {
      "id": 1,
      "imageUrl": "string",
      "primaryImage": true,
      "displayOrder": 0,
      "altText": "string"
    }
  ],
  "attributes": { "key": "value" }
}
```

No price history, delta, recommendation score, or recommendation reason is present in `ProductResponse`.

### Price history (for the product chart)

`GET /api/v1/prices/{productId}/history` — authenticated

Response: `200 PriceHistoryResponse[]`, newest first.

```json
{
  "id": 1,
  "productId": 1,
  "oldPrice": 0,
  "newPrice": 0,
  "reason": "string",
  "changedBy": "string",
  "strategyName": "string",
  "createdAt": "ISO-8601"
}
```

This is a list of **price-change events**, not a daily series. There is no date range, limit, or pagination parameter.

---

## 3. Similar products

`GET /api/v1/recommendations/similar/{productId}?limit=12` — public

- `limit` default `8`, clamped to `1..20`.
- Response: `200 ProductResponse[]`.
- Same category, active, in stock, excluding the source. Fallback: active/in-stock products by rating.
- No score, reason, or weight fields are returned.

## 4. Frequently bought together

`GET /api/v1/recommendations/fbt/{productId}?limit=3` — public

- `limit` default `6`, clamped to `1..20`.
- Response: `200 ProductResponse[]`.
- Co-purchase from `order_items`; fallback: same-category active/in-stock products ordered by purchase count.
- No score, reason, or weight fields are returned.

Both recommendation endpoints throw `404` if the source product does not exist.

---

## 5. Cart

All authenticated.

| Method | Path | Request | Response |
| --- | --- | --- | --- |
| GET | `/api/v1/cart` | none | `200 CartResponse` |
| POST | `/api/v1/cart/add` | `{ "productId": 1, "quantity": 1 }` | `200 CartResponse` |
| DELETE | `/api/v1/cart/remove/{cartItemId}` | path id | `200 CartResponse` |
| PUT | `/api/v1/cart/update-quantity/{cartItemId}?quantity=N` | path + query | `200 CartResponse` |
| DELETE | `/api/v1/cart/clear` | none | `204` |

`CartResponse`
```json
{
  "cartId": 1,
  "userId": 1,
  "items": [
    {
      "cartItemId": 1,
      "productId": 1,
      "productName": "string",
      "productImage": "string",
      "quantity": 1,
      "priceAtAddition": 0,
      "totalPrice": 0
    }
  ],
  "totalAmount": 0
}
```

There is no dedicated cart-count endpoint. The header count is derived from `GET /api/v1/cart` (`sum(quantity)`).

Side effect: `POST /cart/add` fires an `ADD_TO_CART` event server-side. `remove` fires `REMOVE_FROM_CART`.

---

## 6. Wishlist

All authenticated.

| Method | Path | Request | Response |
| --- | --- | --- | --- |
| GET | `/api/v1/wishlist` | none | `200 WishlistResponse[]` |
| POST | `/api/v1/wishlist/add` | `{ "productId": 1 }` | `200 WishlistResponse` |
| DELETE | `/api/v1/wishlist/remove/{productId}` | path id | `200 WishlistResponse` |

`WishlistResponse`
```json
{
  "wishlistId": 1,
  "userId": 1,
  "productId": 1,
  "productName": "string",
  "productImage": "string",
  "brand": "string",
  "category": "string"
}
```

No price or stock field. No pagination.

Side effect: `POST /wishlist/add` fires `ADD_TO_WISHLIST` only when the row is newly created.

---

## 7. Event tracking

`POST /api/v1/events` — authenticated

`ClientEventRequest`
```json
{
  "eventType": "PRODUCT_VIEW",
  "productId": 1,
  "searchKeyword": "string?",
  "sessionId": "string?",
  "metadata": "string?",
  "idempotencyKey": "string?"
}
```

Response: `200 { "success": true, "message": "Event tracked successfully" }`

**Only `PRODUCT_VIEW` is accepted from clients.** Any other `EventType` returns `400`.

The UI therefore relies on server-side events:

- `ADD_TO_CART` — fired by `POST /api/v1/cart/add`.
- `ADD_TO_WISHLIST` — fired by `POST /api/v1/wishlist/add` (new row only).
- `PRODUCT_VIEW` — fired by `GET /api/v1/products/{id}`.
- `SEARCH` — fired by `GET /api/v1/products/search`.

A client-side `PRODUCT_VIEW` POST would duplicate the automatic event, so the frontend does not send one.

---

## 8. Pagination shape

Both `/products` and `/products/search` return Spring Data `Page`:

```json
{
  "content": [ProductResponse],
  "totalElements": 100000,
  "totalPages": 10000,
  "number": 0,
  "size": 10,
  "numberOfElements": 10,
  "first": true,
  "last": false,
  "empty": false
}
```

Use `totalElements` for “12 of 1,00,000 products”. Use `totalPages`, `number`, `first`, and `last` for pagination.

---

## Backend gaps

These are still missing from the backend. The UI either hides the feature or clearly labels the sample data.

### 1. No daily 30-day price series

Price history is per-product change events. There is no batch endpoint, no date range, and no daily series for catalog tiles. The catalog sparkline and delta therefore use `src/api/mock/catalogTrend.js` and are labelled once under the catalog title: “Price trends are sample data until price history is live.”

### 2. Recommendation sections have no reasons or scores

`similar` and `fbt` return `ProductResponse[]` with no reason, score, or weight. The product page does not show a per-item “Why this?” line.

### 3. Facet counts are global, not filtered

`GET /products/facets` returns counts over all products. Counts do not narrow when a category or brand is selected. The sidebar shows the global counts.

### 4. No dedicated cart-count endpoint

The header count is derived from `GET /cart`. This is one extra full-cart request per refresh.

### 5. Event recording is server-side only

The client cannot submit `ADD_TO_CART` or `ADD_TO_WISHLIST`; the backend rejects them. Those events depend on the cart and wishlist write endpoints succeeding.

### 6. Profile update and password change have no endpoint

The account page states this rather than faking it.
