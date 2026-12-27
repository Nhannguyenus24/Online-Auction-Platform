import axios from "axios";
import { decodeJwt } from "jose";
import { loginPathFor } from "./returnTo";

// ----------------------------------------------------------------------

const axiosInstance = axios.create({
  baseURL: import.meta.env.VITE_API_URL || "http://localhost:8080",
  withCredentials: true, // cookie
});

axiosInstance.interceptors.request.use(
  (config) => {
    // axios sets the content type: JSON for objects, multipart with its boundary for FormData.
    // Never replace config.headers here, a call may have put its own headers in it.
    const accessToken = localStorage.getItem("accessToken");
    if (accessToken) {
      config.headers.Authorization = `Bearer ${accessToken}`;
    }

    return config;
  },
  (error) => Promise.reject(error)
);

// The gateway answers { success, message, data: { products, ... } }. The app reads the
// fields at the top level, so lift them up and keep the overall success flag.
export const unwrapEnvelope = (body) => {
  const isEnvelope =
    body && typeof body.success === 'boolean' && 'statusCode' in body && body.data && !Array.isArray(body.data);
  return isEnvelope && typeof body.data === 'object' ? { ...body, ...body.data, success: body.success } : body;
};

let refreshing = null;

/** Get a new access token from the refresh cookie. Simultaneous callers share one request. */
export const refreshAccessToken = () => {
  if (!refreshing) {
    refreshing = axios
      .post(`${axiosInstance.defaults.baseURL}/api/auth/refresh`, {}, { withCredentials: true })
      .then((response) => {
        const { accessToken } = unwrapEnvelope(response.data);
        if (!accessToken) {
          throw new Error("No access token in the refresh response");
        }
        localStorage.setItem("accessToken", accessToken);
        return accessToken;
      })
      .finally(() => {
        refreshing = null;
      });
  }
  return refreshing;
};

/** The stored access token, renewed first if it expires within 30 seconds. */
export const getFreshAccessToken = async () => {
  const token = localStorage.getItem("accessToken");
  try {
    if (token && decodeJwt(token).exp * 1000 > Date.now() + 30_000) {
      return token;
    }
  } catch {
    // Not a readable token: get a new one
  }
  return refreshAccessToken();
};

const NO_REFRESH_URLS = ["/api/auth/refresh", "/api/auth/login", "/api/auth/google", "/api/auth/register"];

axiosInstance.interceptors.response.use(
  (response) => {
    response.data = unwrapEnvelope(response.data);
    return response;
  },
  async (error) => {
    const originalRequest = error.config;
    if (error.response?.status === 403 && error.response.data?.data?.mfaMissing) {
      // The account may not go on without two-step login: show where to turn it on
      window.location.assign("/security?required");
      return Promise.reject(error);
    }
    if (
      error.response?.status !== 401 ||
      originalRequest._retry ||
      // Visitors without a session have nothing to refresh. Let the page decide what to show.
      !localStorage.getItem("accessToken") ||
      NO_REFRESH_URLS.some((url) => originalRequest.url?.includes(url))
    ) {
      return Promise.reject(error);
    }

    originalRequest._retry = true;
    try {
      await refreshAccessToken();
    } catch (refreshError) {
      // Only 401 means that the session is over. Do not log people out because the
      // server restarts or their connection drops.
      if (refreshError.response?.status !== 401) {
        return Promise.reject(refreshError);
      }
      localStorage.removeItem("accessToken");
      if (!window.location.pathname.includes("/auth/login")) {
        window.location.href = loginPathFor(window.location);
      }
      return Promise.reject(refreshError);
    }
    // The request interceptor picks up the new token
    return axiosInstance(originalRequest);
  }
);

export default axiosInstance;
