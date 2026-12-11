# Catalog revision plan

Status: implemented. Contract: `docs/api-contract.md`. Builds: backend `mvn -DskipTests compile`, frontend `npm run build`.

## Goal

Keep the palette, fonts, tabular numbers, yellow price tag, and price-delta text. Replace the custom catalog composition with familiar e-commerce navigation: sticky header, left filter sidebar, result grid/list, sort in the results header, and a product page built around image, price, history, FBT, and similar items.

## Revision, not restart

Kept:

- React 18, Vite, Tailwind, React Router, axios, existing routes, `AuthContext`, and `VITE_API_BASE_URL`.
- `docs/api-contract.md` as the only endpoint source.
- Existing `apiRoutes` wrappers, extended only with the documented `facets` call.
- Existing `ProductResponse`, `CartResponse`, `WishlistResponse`, and `Page` shapes.

Revised:

- `src/components/Layout.jsx` — sticky header, nav, derived cart count.
- `src/components/CatalogFilters.jsx` — new sidebar and mobile-sheet content.
- `src/components/ProductRow.jsx` — `ProductCard`, `ProductListRow`, `ProductMini`.
- `src/pages/StorePages.jsx` — catalog state, URL sync, toolbar, pagination, product page.
- `src/api/client.js` — `facets()` and `notifyCartChanged()`.
- `src/styles.css` — catalog grid, sidebar, sheet, bundle, rail, responsive rules.
- `src/lib/products.js` — image and category-tint helpers.

## Backend surface added (per the earlier decision)

- `GET /api/v1/products/facets` returns categories, brands, counts, min/max price, total products.
- `GET /api/v1/products` accepts repeatable/comma-separated `brand`, `inStock`, `sortBy`, `sortDirection`.
- `GET /api/v1/products/search` accepts the same filters and sort, and matches name/brand/category instead of descriptions.
- `sortBy` is whitelisted; unknown values fall back to `createdAt`.
- Page size is clamped to `1..100`.

## Header

- Sticky, one bottom border, page background.
- Left: PriceIQ logo.
- Center: search; submits `/search?keyword=...&page=0&view=grid`.
- Right: Catalog, For you, Cart, Saved, account/sign-out; Admin for admins.
- Cart count comes from `GET /api/v1/cart` (sum of quantities) and refreshes on the `priceiq:cart-changed` event and window focus.
- Mobile: logo, menu button, search, and the same links in the drawer.

## Catalog page

### Layout

- Desktop: 260px sidebar plus results.
- Results header: result count, sort select, grid/list toggle.
- Mobile: results full width; a “Filters” button opens a bottom sheet.
- The sheet uses `role="dialog"`, `aria-modal`, labelled heading, Escape to close, focus moves in and returns to the trigger; body scroll is locked.

### Sidebar

- Category: single-select clickable list with counts.
- Brand: checkboxes with counts. Multiple brands are sent as one comma-separated `brand` value.
- Price: min and max range sliders plus two number fields.
- In-stock-only checkbox.
- No free-text category or brand inputs and no category chip row.
- Checkboxes and category clicks apply immediately. Price fields and sliders debounce 300ms.
- Active filters appear as removable chips with “Clear all”.

### URL state

`page`, `category`, repeated `brand`, `minPrice`, `maxPrice`, `inStock`, `sortBy`, `sortDirection`, `view`, and `keyword` live in the query string. Back, refresh, and shared links restore the list.

### Results

- Grid by default; list toggle uses the same data.
- Tile: image or a category-tinted initials placeholder, two-line name, brand, yellow price tag, strike-through base price when discounted, delta line, tiny static sparkline, Add to cart, heart Save.
- The tile is a stretched link; the buttons sit above it and keep their own focus stops.
- Missing image placeholder is tinted by category with the product initials, not a “No image” box.
- Add to cart changes to “Added to cart” for two seconds. Save changes to “Saved”.
- Sort options match the backend: newest, price high/low, name A–Z, rating high to low.
- Pagination uses Previous, page numbers, and Next; filters stay in the URL.
- One note under the page title: “Price trends are sample data until price history is live.” No per-row sample badge.

### Search

- `/search` uses the extended search endpoint, so the sidebar filters and sorting apply.
- The “Headsets” relevance problem is fixed in the backend by excluding descriptions and trying the singular form.

## Product page

1. Breadcrumb: Catalog / category / product. Category links back to the filtered catalog.
2. Image gallery left; name, brand, rating, price tag, real price-history chart, stock status, quantity, Add to cart, Save on the right.
3. Price history uses `GET /prices/{id}/history`. Empty history says no changes are recorded. Failure shows a short message and Retry.
4. Frequently bought together directly under the main block:
   - current product plus up to three FBT items, “+” between them;
   - a checkbox on each, current product locked on;
   - live total;
   - one “Add selected to cart” button that calls `POST /cart/add` per selected item.
   - Empty response hides the section. Failure shows a short message and Retry.
5. Similar products below FBT:
   - horizontally scrollable compact tiles: image, name, price tag, delta;
   - empty response hides the section; failure shows a short message and Retry;
   - no “Why this?” line because the endpoint returns no reason or score.
6. Events rely on the server: `GET /products/{id}` fires PRODUCT_VIEW, cart writes fire ADD_TO_CART, wishlist writes fire ADD_TO_WISHLIST. No duplicate client event is posted.
7. About and reviews follow the recommendation sections.

## Motion and accessibility

- Only motion: the product-page price-history draw-in. Catalog and similar sparklines are static.
- `prefers-reduced-motion: reduce` renders the final path immediately.
- No gradients, card shadows, scroll reveals, hover lift, ALL-CAPS labels, or numbered markers.
- Visible focus on links, tiles, buttons, checkboxes, sliders, selects, and sheet controls.
- Contrast checked: ink on page 12.26:1, ink on tag 9.29:1, drop 4.74:1, rise 4.71:1, ink-soft 6.43:1.
- Touch targets and two-column mobile grid at 760px; single-column list behavior on narrow screens.

## Verification

- `mvn -DskipTests compile` and `mvn -DskipTests test-compile` pass.
- `npm run build` passes; the Docker images for backend and frontend build and start.
- Endpoint checks against the running backend: facets totals/range, multi-brand OR, `inStock`, price bands, search filters/sort, unknown `sortBy` fallback, and stable page boundaries.
- Browser checks on the built app: signed-in catalog, mobile filter sheet (focus, Escape, scroll lock), category and brand filters, chips and Clear all, grid/list toggle, sort, pagination with preserved query, back navigation, search, add to cart and cart count, Save, product breadcrumb, real history chart, FBT selection and live total, bundle add, and similar rail.
- Lighthouse on the catalog and product pages: Accessibility 100, Best Practices 100, SEO 100.

### Fixes found during verification

- Pagination used the requested sort alone. Seeded products share `createdAt`, so rows could repeat across pages. `buildPageable` now appends `id` as a tiebreaker.
- `CustomUserDetailsService` cached the mutable `UserDetails` instance. Spring Security erases credentials after a successful login, so later logins from the cache saw an empty password. The cache now stores the email, hash, and authorities, and rebuilds the details for each call.
- Placeholder initials at 55% opacity failed contrast; raised to 80% so decorative placeholders meet AA on every tint.
- The chart caption no longer prints the endpoint path; it says “From recorded price changes”.
- The product and catalog cards use `h2` so the heading order below the page `h1` is valid.
