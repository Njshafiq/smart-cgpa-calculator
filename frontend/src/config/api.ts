/**
 * Centralized API URL Configuration
 *
 * In local development: VITE_API_BASE_URL is typically empty, using the Vite dev server proxy.
 * In production (e.g. Vercel): VITE_API_BASE_URL is set to the deployed Render backend URL
 * (e.g. https://smart-cgpa-backend.onrender.com).
 */
export const API_BASE_URL: string = (import.meta.env.VITE_API_BASE_URL || '').replace(/\/+$/, '');

export function apiUrl(endpoint: string): string {
  const path = endpoint.startsWith('/') ? endpoint : `/${endpoint}`;
  return API_BASE_URL ? `${API_BASE_URL}${path}` : path;
}
