# PriceIQ frontend redesign plan

Status: implemented. Contract: `docs/api-contract.md`. Build: `npm run build` passes.

## 1. Scope and constraints

- Keep React 18, Vite 6, Tailwind 3, React Router 6, axios, and the existing route map in `src/main.jsx`.
- Do not rewrite build tooling. Only theme tokens, styles, components, pages, and API helpers change.
- Every network read/write maps to an endpoint in `docs/api-contract.md`.
- No invented endpoints, no fabricated data inside components. Missing data is isolated in one mock module and labelled in the UI.

## 2. Design system

### Tokens (`tailwind.config.js` + `src/styles.css`)

| Token | Value | Use |
| --- | --- | --- |
| `page` | `#EDEFEC` | page background |
| `ink` | `#1D2B44` | text, borders, primary button |
| `tag` | `#F2CF3A` | price tag background only |
| `drop` | `#12775F` | price down only |
| `rise` | `#BE3B2D` | price up only |
| headings / prices | Familjen Grotesk | `font-display` |
| body | Public Sans | `font-sans` |

- Load both families in `index.html`; keep fallbacks.
- `font-variant-numeric: tabular-nums` on prices, deltas, counts, chart labels, and table numbers.
- Flat surfaces: no box shadows, gradients, hover lift, scroll-reveal, or entrance animations.
- Focus: 2px `ink` outline with 2px offset on every interactive element, plus `:focus-visible` styling.
- Motion: only the product-page sparkline stroke draw. Wrap in `@media (prefers-reduced-motion: reduce)` to render the final path immediately.
- Contrast: ink on page, ink on tag, white on ink, drop/rise on page all checked for AA at body sizes. Green/red are never used for success/error or decoration, only price direction.

### Component primitives (rewrite `src/components/UI.jsx`)

`Button` (names the action, no icon-only primary actions), `Field`, `Notice` (error/success/info with what failed + how to fix), `Empty`, `Loading`, `PageHeading` (left-aligned, sentence case), `Price` (tag yellow), `Delta` (green down / red up with arrow + text), `Breadcrumb` (plain links, no numbered markers), `Pagination`.

## 3. Screens and data sources

### Catalog (`/`) and search (`/search`)

- Dense rows, one per product: thumbnail, name + brand/category, price tag, 30-day sparkline, delta, stock note.
- Data: `GET /api/v1/products` and `GET /api/v1/products/search` (`Page<ProductResponse>`). Server pagination with page/size.
- Filters: category, brand, min/max price, sort. `sortBy` is a raw entity property + always descending; UI exposes a small labelled set (`createdAt`, `currentPrice`, `name`) and sends the property name.
- 401 (catalog is authenticated): show a notice with a "Sign in" link and keep the current filters. Never render "no products" for an auth failure.
- Wishlist quick action: `POST /api/v1/wishlist/add`.
- Feed (`/recommendations`): `GET /api/v1/recommendations/feed`, same dense row list, cold-start fallback is server-side.

### Product page (`/products/:id`)

Order is fixed:

1. **Price and price history.** `GET /api/v1/products/{id}` + `GET /api/v1/prices/{id}/history`. Current price, tag, delta from the latest real change, and a step chart built from real change events (oldPrice → newPrice over time). Empty history says "No price changes recorded yet" — no synthetic series. Add to cart (`POST /api/v1/cart/add`), wishlist (`POST /api/v1/wishlist/add`), review list (`GET /api/v1/reviews/product/{id}`) near the price block, not above it.
2. **Why this? panel.** Signals and weights are **not exposed** by any live endpoint. Use `src/api/mock/whyThis.js` (deterministic, `MOCK = true`) to render example rows: signal name, weight, contribution, plain-language reason. The panel has a persistent note: "Sample explanation. The backend does not expose recommendation scores yet." No fake confidence number presented as real.
3. **Related products.** `GET /api/v1/recommendations/similar/{id}?limit=8`; optionally a second block from `GET /api/v1/recommendations/fbt/{id}?limit=6`. Same dense rows.

Reviews can be shown as real data; "write a review" needs the session `userId` because `ReviewRequest` requires it. Hide the form when signed out.

### Cart, wishlist, checkout, orders, payments

- Cart: `GET /cart`, `POST /cart/add`, `PUT /cart/update-quantity/{id}?quantity=`, `DELETE /cart/remove/{id}`, `DELETE /cart/clear`.
- Wishlist: `GET /wishlist`, `POST /wishlist/add`, `DELETE /wishlist/remove/{productId}`.
- Checkout: `POST /orders` with idempotency key; on success route to `/orders/:id`.
- Order detail/history: `GET /orders/{id}`, `GET /orders`.
- Payment: `POST /payments`, `GET /payments/{id}`. Because the backend marks payments **not completed**, the UI labels payment as unavailable / demo and does not claim a charge succeeded beyond the response.
- Every failure notice names the failed action and the next step, e.g. "Could not add this item. Check that you are signed in, then try again."

### Auth (`/login`, `/register`)

- `POST /auth/login`, `POST /auth/register`, `POST /auth/refresh-token`, `POST /auth/logout`.
- Keep the existing localStorage session keys and AuthContext shape.
- Add a single 401 handler in the axios response interceptor: try refresh once with the stored refresh token, replay the request, otherwise clear session and prompt sign-in. Do not loop.
- Sign-out calls `POST /auth/logout` with the refresh token, then clears local storage even if the call fails.

### Account / admin

- Account: session profile only; no profile endpoint exists. Do not invent one.
- Admin: route stays. Show `GET /analytics/dashboard`, `GET /analytics/trending-products`, `GET /analytics/conversion-rate` (all authenticated, not role-gated by the backend). Any pricing-weight or ML-reload controls are shown as unavailable with the reason "No live endpoint" because `AdminController` is commented out. No fake admin actions.

## 4. API layer

- Extend `src/api/client.js`; keep all existing route wrappers.
- Add `priceHistory(id)` and `livePrice(id)` (both documented), plus order/payment calls already present.
- Add `normalizeApiError(error)` returning `{ status, title, message, action }` for consistent notices.
- Keep base URL logic exactly as-is (`VITE_API_BASE_URL`, default `http://localhost:8081`).
- Request interceptor unchanged for the access token. Add response interceptor for refresh-once, excluding auth routes.

## 5. Backend gaps and mock adapter

Create `src/api/mock/` with a single entry point `src/api/mock/index.js`. Every export carries `mock: true` and a `label`. Components must render that label; the mock module is never imported by `client.js`.

| Screen need | Endpoint? | Resolution |
| --- | --- | --- |
| Catalog 30-day sparkline | No daily series; history is per-product change events and would need N+1 calls | `mock/catalogTrend.js` — deterministic series per product id, row shows "Sample trend" |
| Catalog 30-day delta | Same as above | `mock/catalogTrend.js` — delta + percentage, labelled |
| Recommendation signal breakdown and weights ("Why this?") | No response fields; no GET weights endpoint; weight update admin route commented out | `mock/whyThis.js` — deterministic signals/weights, panel labelled "Sample explanation" |
| Current pricing weights | No live read endpoint | not shown as real; only referenced inside the mock panel |
| Price history on product page | **Yes**: `GET /api/v1/prices/{id}/history` | real data, step chart |
| Recommendation scores | No | omitted rather than invented; only the labelled mock panel |
| Product profile update / password change | No endpoints | not offered; account page says what is unavailable |
| Admin metrics / weight updates / ML reload | `AdminController` commented out | read-only analytics only; controls disabled with reason |

If the backend later adds a real signal/trend endpoint, only `src/api/mock/*` and the two consumers change.

## 6. Implementation order

1. Tokens, fonts, base styles, focus and reduced-motion rules (`tailwind.config.js`, `styles.css`, `index.html`).
2. Shared primitives (`UI.jsx`), `Sparkline`, `ProductRow`, `Layout`.
3. API helpers, error normalizer, refresh-once, mock adapter.
4. Catalog + search + feed.
5. Product page: price/history → Why this? → related.
6. Cart, wishlist, checkout, orders, payments, account.
7. Auth pages and admin read-only view.
8. Responsive and accessibility pass: 320px, 768px, desktop; keyboard tab order; labels; alt text; contrast; reduced motion.
9. Build check with the existing `npm run build`.

## 7. Acceptance checks

- `npm run build` passes; no new dependencies.
- Every request URL appears in `docs/api-contract.md`.
- No API base URL or token handling regressions.
- Catalog is rows, not cards, at all breakpoints.
- Product page order is price/chart, Why this?, related.
- Yellow appears only on price tags; green/red only on price direction.
- No gradients, shadows, hover lift, scroll reveal, ALL-CAPS labels, eyebrows, numbered markers.
- Sparkline animates only on product page, and not under `prefers-reduced-motion`.
- Errors state what failed and how to fix it.
- Mock data is visibly labelled and confined to `src/api/mock/`.
