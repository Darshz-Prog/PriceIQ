import http from "k6/http";
import { check, sleep } from "k6";
import { Trend, Rate } from "k6/metrics";

const BASE_URL = __ENV.BASE_URL || "http://localhost:8081";
const VUS = Number(__ENV.VUS || 25);
const STEADY_DURATION = __ENV.DURATION || "2m";

// Custom per-flow metrics
const browseDuration = new Trend("browse_duration", true);
const searchDuration = new Trend("search_duration", true);
const feedDuration = new Trend("feed_duration", true);
const checkoutDuration = new Trend("checkout_duration", true);

const browseErrors = new Rate("browse_errors");
const searchErrors = new Rate("search_errors");
const feedErrors = new Rate("feed_errors");
const checkoutErrors = new Rate("checkout_errors");

const CATEGORIES = [
  "Electronics",
  "Fashion",
  "Home",
  "Books",
  "Sports",
  "Beauty",
  "Toys",
  "Automotive",
  "Grocery",
  "Health",
];

const KEYWORDS = [
  "Samsung",
  "Pro",
  "Headphones",
  "Laptop",
  "Sneakers",
  "Ultra",
  "Monitor",
  "Wireless",
  "Camera",
  "Watch",
];

export const options = {
  scenarios: {
    browse: {
      executor: "ramping-vus",
      exec: "browseFlow",
      startVUs: 1,
      stages: [
        { duration: "15s", target: Math.max(1, Math.round(VUS * 0.4)) },
        { duration: STEADY_DURATION, target: Math.max(1, Math.round(VUS * 0.4)) },
        { duration: "10s", target: 0 },
      ],
    },
    search: {
      executor: "ramping-vus",
      exec: "searchFlow",
      startVUs: 1,
      stages: [
        { duration: "15s", target: Math.max(1, Math.round(VUS * 0.25)) },
        { duration: STEADY_DURATION, target: Math.max(1, Math.round(VUS * 0.25)) },
        { duration: "10s", target: 0 },
      ],
    },
    feed: {
      executor: "ramping-vus",
      exec: "feedFlow",
      startVUs: 1,
      stages: [
        { duration: "15s", target: Math.max(1, Math.round(VUS * 0.25)) },
        { duration: STEADY_DURATION, target: Math.max(1, Math.round(VUS * 0.25)) },
        { duration: "10s", target: 0 },
      ],
    },
    checkout: {
      executor: "ramping-vus",
      exec: "checkoutFlow",
      startVUs: 1,
      stages: [
        { duration: "15s", target: Math.max(1, Math.round(VUS * 0.1)) },
        { duration: STEADY_DURATION, target: Math.max(1, Math.round(VUS * 0.1)) },
        { duration: "10s", target: 0 },
      ],
    },
  },
  thresholds: {
    http_req_failed: ["rate<0.05"],
  },
};

export function setup() {
  const users = [];
  const headers = { "Content-Type": "application/json" };

  // Authenticate 25 seeded load-test users
  for (let i = 1; i <= 25; i++) {
    const res = http.post(
      `${BASE_URL}/api/v1/auth/login`,
      JSON.stringify({
        email: `loaduser_${i}@priceiq.test`,
        password: "admin",
      }),
      { headers }
    );
    if (res.status === 200) {
      const body = res.json();
      users.push({ userId: body.userId, token: body.accessToken });
    }
  }

  if (users.length === 0) {
    throw new Error("Setup failed: no loaduser_*@priceiq.test could authenticate");
  }

  // Fetch a page of active products to get real in-stock product IDs for checkout
  const prodRes = http.get(`${BASE_URL}/api/v1/products?page=0&size=100`, {
    headers: { Authorization: `Bearer ${users[0].token}` },
  });
  let productIds = [];
  if (prodRes.status === 200) {
    const content = prodRes.json("content") || [];
    productIds = content
      .filter((p) => p.active !== false && p.stockQuantity > 10)
      .map((p) => p.id);
  }
  if (productIds.length === 0) {
    throw new Error("Setup failed: no in-stock products returned from /api/v1/products");
  }

  return { users, productIds };
}

function pickUser(data) {
  return data.users[(__VU + __ITER) % data.users.length];
}

export function browseFlow(data) {
  const u = pickUser(data);
  const category = CATEGORIES[(__VU + __ITER) % CATEGORIES.length];
  const page = __ITER % 25;
  const res = http.get(
    `${BASE_URL}/api/v1/products?page=${page}&size=20&category=${category}&sortBy=currentPrice`,
    {
      headers: { Authorization: `Bearer ${u.token}` },
      tags: { flow: "browse" },
    }
  );
  browseDuration.add(res.timings.duration);
  const ok = check(res, { "browse status 200": (r) => r.status === 200 });
  browseErrors.add(!ok);
  sleep(0.2);
}

export function searchFlow(data) {
  const u = pickUser(data);
  const keyword = KEYWORDS[(__VU + __ITER) % KEYWORDS.length];
  const res = http.get(
    `${BASE_URL}/api/v1/products/search?keyword=${encodeURIComponent(keyword)}&page=0&size=20`,
    {
      headers: { Authorization: `Bearer ${u.token}` },
      tags: { flow: "search" },
    }
  );
  searchDuration.add(res.timings.duration);
  const ok = check(res, { "search status 200": (r) => r.status === 200 });
  searchErrors.add(!ok);
  sleep(0.2);
}

export function feedFlow(data) {
  const u = pickUser(data);
  const res = http.get(`${BASE_URL}/api/v1/recommendations/feed`, {
    headers: { Authorization: `Bearer ${u.token}` },
    tags: { flow: "feed" },
  });
  feedDuration.add(res.timings.duration);
  const ok = check(res, { "feed status 200": (r) => r.status === 200 });
  feedErrors.add(!ok);
  sleep(0.2);
}

export function checkoutFlow(data) {
  // Give each checkout VU a dedicated user to avoid concurrent cart collisions on the same user
  const u = data.users[__VU % data.users.length];
  const productId = data.productIds[(__VU + __ITER) % data.productIds.length];
  const headers = {
    "Content-Type": "application/json",
    Authorization: `Bearer ${u.token}`,
  };

  const t0 = Date.now();
  const cartRes = http.post(
    `${BASE_URL}/api/v1/cart/add`,
    JSON.stringify({ productId, quantity: 1 }),
    { headers, tags: { flow: "checkout_cart" } }
  );

  let ok = cartRes.status === 200;
  if (ok) {
    const orderRes = http.post(
      `${BASE_URL}/api/v1/orders`,
      JSON.stringify({
        items: [{ productId, quantity: 1 }],
        shippingAddress: "123 Benchmark St",
        city: "Bengaluru",
        state: "KA",
        country: "India",
        postalCode: "560001",
      }),
      { headers, tags: { flow: "checkout_order" } }
    );
    ok = check(orderRes, { "order created (201)": (r) => r.status === 201 });
  } else {
    check(cartRes, { "cart add status 200": () => false });
  }

  checkoutDuration.add(Date.now() - t0);
  checkoutErrors.add(!ok);
  sleep(0.3);
}
