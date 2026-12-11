import axios from "axios";

const API_BASE_URL =
  import.meta.env.VITE_API_BASE_URL || "http://localhost:8081";

export const api = axios.create({
  baseURL: API_BASE_URL,
  headers: { "Content-Type": "application/json" },
});

export function getAccessToken() {
  return localStorage.getItem("priceiq_access_token");
}

export function getRefreshToken() {
  return localStorage.getItem("priceiq_refresh_token");
}

api.interceptors.request.use((config) => {
  const token = getAccessToken();
  const hasExplicitAuth =
    config.headers?.Authorization || config.headers?.authorization;
  if (token && !hasExplicitAuth) {
    config.headers.Authorization = `Bearer ${token}`;
  }
  return config;
});

let refreshPromise = null;

function expireSession() {
  clearSession();
  window.dispatchEvent(new Event("priceiq:session-expired"));
}

api.interceptors.response.use(
  (response) => response,
  async (error) => {
    const config = error.config || {};
    const status = error.response?.status;
    const isAuthRoute = (config.url || "").includes("/api/v1/auth/");

    if (status !== 401 || config._retry || isAuthRoute) {
      return Promise.reject(error);
    }

    config._retry = true;
    const refreshToken = getRefreshToken();
    if (!refreshToken) {
      expireSession();
      return Promise.reject(error);
    }

    try {
      if (!refreshPromise) {
        refreshPromise = api
          .post("/api/v1/auth/refresh-token", null, {
            _retry: true,
            headers: { Authorization: `Bearer ${refreshToken}` },
          })
          .finally(() => {
            refreshPromise = null;
          });
      }
      const { data } = await refreshPromise;
      saveSession(data);
      config.headers = config.headers || {};
      config.headers.Authorization = `Bearer ${data.accessToken}`;
      return api(config);
    } catch (refreshError) {
      expireSession();
      return Promise.reject(refreshError);
    }
  },
);

export function saveSession(auth) {
  if (auth?.accessToken)
    localStorage.setItem("priceiq_access_token", auth.accessToken);
  if (auth?.refreshToken)
    localStorage.setItem("priceiq_refresh_token", auth.refreshToken);
  if (auth)
    localStorage.setItem(
      "priceiq_user",
      JSON.stringify({
        userId: auth.userId,
        firstName: auth.firstName,
        lastName: auth.lastName,
        email: auth.email,
        role: auth.role,
      }),
    );
}

export function clearSession() {
  ["priceiq_access_token", "priceiq_refresh_token", "priceiq_user"].forEach(
    (key) => localStorage.removeItem(key),
  );
}

export function notifyCartChanged() {
  window.dispatchEvent(new Event("priceiq:cart-changed"));
}

export function getSession() {
  try {
    return JSON.parse(localStorage.getItem("priceiq_user") || "null");
  } catch {
    return null;
  }
}

export function normalizeApiError(error, action = "This request") {
  const status = error?.response?.status;
  const serverMessage = error?.response?.data?.message;

  if (!error?.response) {
    return {
      status: 0,
      title: `${action} did not reach the server`,
      message: `Check that the PriceIQ backend is running at ${API_BASE_URL}, then try again.`,
    };
  }
  if (status === 401) {
    return {
      status,
      title: "You need to sign in",
      message: `${action} needs an account session. Sign in, then try again.`,
    };
  }
  if (status === 403) {
    return {
      status,
      title: "Your account cannot do that",
      message: serverMessage || "This action needs a different account role.",
    };
  }
  if (status === 404) {
    return {
      status,
      title: "Not found",
      message: serverMessage || "The item may have been removed. Go back and refresh the list.",
    };
  }
  return {
    status,
    title: `${action} failed`,
    message: serverMessage || "The server rejected the request. Check the fields and try again.",
  };
}

// Every wrapper maps to a live endpoint in docs/api-contract.md.
export const apiRoutes = {
  login: (body) => api.post("/api/v1/auth/login", body),
  register: (body) => api.post("/api/v1/auth/register", body),
  refreshToken: (token) =>
    api.post("/api/v1/auth/refresh-token", null, {
      headers: {
        Authorization: token.startsWith("Bearer ") ? token : `Bearer ${token}`,
      },
    }),
  logout: (token) =>
    api.post("/api/v1/auth/logout", null, {
      headers: token ? { Authorization: `Bearer ${token}` } : {},
    }),
  products: (params = {}) => api.get("/api/v1/products", { params }),
  facets: () => api.get("/api/v1/products/facets"),
  product: (id) => api.get(`/api/v1/products/${id}`),
  searchProducts: (params) => api.get("/api/v1/products/search", { params }),
  createProduct: (body) => api.post("/api/v1/products", body),
  updateProduct: (id, body) => api.put(`/api/v1/products/${id}`, body),
  deleteProduct: (id) => api.delete(`/api/v1/products/${id}`),
  feed: () => api.get("/api/v1/recommendations/feed"),
  similarProducts: (productId, limit = 8) =>
    api.get(`/api/v1/recommendations/similar/${productId}`, { params: { limit } }),
  fbt: (productId, limit = 6) =>
    api.get(`/api/v1/recommendations/fbt/${productId}`, { params: { limit } }),
  trendingRecommendations: (limit = 12) =>
    api.get("/api/v1/recommendations/trending", { params: { limit } }),
  priceHistory: (productId) =>
    api.get(`/api/v1/prices/${productId}/history`),
  livePrice: (productId, userId) =>
    api.get(`/api/v1/prices/${productId}`, {
      params: userId ? { userId } : {},
    }),
  cart: () => api.get("/api/v1/cart"),
  addToCart: (body) => api.post("/api/v1/cart/add", body),
  updateCartQuantity: (id, quantity) =>
    api.put(`/api/v1/cart/update-quantity/${id}`, null, {
      params: { quantity },
    }),
  removeCartItem: (id) => api.delete(`/api/v1/cart/remove/${id}`),
  clearCart: () => api.delete("/api/v1/cart/clear"),
  wishlist: () => api.get("/api/v1/wishlist"),
  addWishlist: (body) => api.post("/api/v1/wishlist/add", body),
  removeWishlist: (productId) =>
    api.delete(`/api/v1/wishlist/remove/${productId}`),
  reviews: (productId) => api.get(`/api/v1/reviews/product/${productId}`),
  createReview: (body) => api.post("/api/v1/reviews", body),
  createOrder: (body) => api.post("/api/v1/orders", body),
  order: (id) => api.get(`/api/v1/orders/${id}`),
  orderHistory: () => api.get("/api/v1/orders"),
  processPayment: (body) => api.post("/api/v1/payments", body),
  payment: (id) => api.get(`/api/v1/payments/${id}`),
  trackEvent: (body) => api.post("/api/v1/events", body),
  uploadImage: (file) => {
    const body = new FormData();
    body.append("file", file);
    return api.post("/api/images/upload", body, {
      headers: { "Content-Type": "multipart/form-data" },
    });
  },
  analytics: () => api.get("/api/v1/analytics/dashboard"),
  trending: () => api.get("/api/v1/analytics/trending-products"),
  conversionRate: () => api.get("/api/v1/analytics/conversion-rate"),
};
