import axios from "axios";
import { loginPathFor } from "./returnTo";

// ----------------------------------------------------------------------

const axiosInstance = axios.create({
  baseURL: import.meta.env.VITE_API_URL || "http://localhost:8080",
  withCredentials: true, // cookie
});

axiosInstance.interceptors.request.use(
  (config) => {
    // For FormData, let browser set Content-Type with boundary
    // Otherwise, set to application/json
    if (!(config.data instanceof FormData)) {
      config.headers = {
        "Content-Type": "application/json",
      };
    } else {
      // For FormData, don't set Content-Type - browser will set it with boundary
      config.headers = config.headers || {};
    }

    const accessToken = localStorage.getItem("accessToken");
    if (accessToken) {
      config.headers.Authorization = `Bearer ${accessToken}`;
    }

    return config;
  },
  (error) => Promise.reject(error)
);

// Response interceptor to handle token refresh
let isRefreshing = false;
let failedQueue = [];

const processQueue = (error, token = null) => {
  failedQueue.forEach((prom) => {
    if (error) {
      prom.reject(error);
    } else {
      prom.resolve(token);
    }
  });

  failedQueue = [];
};

// The gateway answers { success, message, data: { products, ... } }. The app reads the
// fields at the top level, so lift them up and keep the overall success flag.
export const unwrapEnvelope = (body) => {
  const isEnvelope =
    body && typeof body.success === 'boolean' && 'statusCode' in body && body.data && !Array.isArray(body.data);
  return isEnvelope && typeof body.data === 'object' ? { ...body, ...body.data, success: body.success } : body;
};

axiosInstance.interceptors.response.use(
  (response) => {
    response.data = unwrapEnvelope(response.data);
    return response;
  },
  async (error) => {
    const originalRequest = error.config;

    // If error is 401 and we haven't tried to refresh yet
    if (error.response?.status === 401 && !originalRequest._retry) {
      // Visitors without a session have nothing to refresh. Let the page decide what to show.
      if (!localStorage.getItem("accessToken")) {
        return Promise.reject(error);
      }

      // Skip refresh for auth endpoints to avoid infinite loop
      if (originalRequest.url?.includes('/api/auth/refresh') || 
          originalRequest.url?.includes('/api/auth/login') ||
          originalRequest.url?.includes('/api/auth/register')) {
        return Promise.reject(error);
      }

      if (isRefreshing) {
        // If already refreshing, queue this request
        return new Promise((resolve, reject) => {
          failedQueue.push({ resolve, reject });
        })
          .then((token) => {
            originalRequest.headers.Authorization = `Bearer ${token}`;
            return axiosInstance(originalRequest);
          })
          .catch((err) => Promise.reject(err));
      }

      originalRequest._retry = true;
      isRefreshing = true;

      try {
        // Try to refresh token
        const response = await axios.post(
          `${import.meta.env.VITE_API_URL || "http://localhost:8080"}/api/auth/refresh`,
          {},
          { withCredentials: true }
        );

        const refreshed = unwrapEnvelope(response.data);
        if (refreshed.accessToken) {
          const newToken = refreshed.accessToken;
          localStorage.setItem("accessToken", newToken);
          
          // Update authorization header
          axiosInstance.defaults.headers.common.Authorization = `Bearer ${newToken}`;
          originalRequest.headers.Authorization = `Bearer ${newToken}`;

          // Process queued requests
          processQueue(null, newToken);

          // Retry original request
          return axiosInstance(originalRequest);
        }
      } catch (refreshError) {
        // Refresh failed - clear auth and redirect to login
        processQueue(refreshError, null);
        localStorage.removeItem("accessToken");
        
        // Only redirect if we're not already on login page
        if (!window.location.pathname.includes('/auth/login')) {
          window.location.href = loginPathFor(window.location);
        }
        
        return Promise.reject(refreshError);
      } finally {
        isRefreshing = false;
      }
    }

    return Promise.reject(error);
  }
);

export default axiosInstance;
