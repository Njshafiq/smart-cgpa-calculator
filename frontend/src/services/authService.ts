import { AuthResponse, LoginRequest, RegisterRequest } from '../types/auth';
import { apiUrl, rateLimitMessageFromResponse } from '../config/api';

const TOKEN_KEY = 'smart_cgpa_auth_token';
const USER_KEY = 'smart_cgpa_user_data';

export const authService = {
  getToken(): string | null {
    const token = localStorage.getItem(TOKEN_KEY);
    if (!token) return null;
    try {
      const parts = token.split('.');
      if (parts.length === 3) {
        const payloadJson = atob(parts[1].replace(/-/g, '+').replace(/_/g, '/'));
        const payload = JSON.parse(payloadJson);
        if (payload.exp && payload.exp * 1000 < Date.now()) {
          this.clearSession();
          return null;
        }
      } else {
        this.clearSession();
        return null;
      }
    } catch {
      // If parsing fails, clear malformed token
      this.clearSession();
      return null;
    }
    return token;
  },

  getUser(): any | null {
    if (!this.getToken()) {
      return null;
    }
    const raw = localStorage.getItem(USER_KEY);
    return raw ? JSON.parse(raw) : null;
  },

  setSession(auth: AuthResponse): void {
    localStorage.setItem(TOKEN_KEY, auth.token);
    localStorage.setItem(USER_KEY, JSON.stringify(auth));
  },

  clearSession(): void {
    localStorage.removeItem(TOKEN_KEY);
    localStorage.removeItem(USER_KEY);
  },

  async register(req: RegisterRequest): Promise<AuthResponse> {
    const res = await fetch(apiUrl('/api/auth/register'), {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(req),
    });
    if (!res.ok) {
      if (res.status === 429) throw new Error(await rateLimitMessageFromResponse(res));
      const err = await res.json().catch(() => ({}));
      // Show the server's message as returned (e.g. duplicate email).
      throw new Error(err.detail || err.message || 'Registration failed');
    }
    const data: AuthResponse = await res.json();
    this.setSession(data);
    return data;
  },

  async login(req: LoginRequest): Promise<AuthResponse> {
    const res = await fetch(apiUrl('/api/auth/login'), {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(req),
    });
    if (!res.ok) {
      if (res.status === 429) throw new Error(await rateLimitMessageFromResponse(res));
      const err = await res.json().catch(() => ({}));
      throw new Error(err.detail || err.message || 'Invalid email or password');
    }
    const data: AuthResponse = await res.json();
    this.setSession(data);
    return data;
  },

  async loginWithGoogle(idToken: string): Promise<AuthResponse> {
    const res = await fetch(apiUrl('/api/auth/google'), {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ idToken }),
    });
    if (!res.ok) {
      if (res.status === 429) throw new Error(await rateLimitMessageFromResponse(res));
      const err = await res.json().catch(() => ({}));
      throw new Error(err.detail || err.message || 'Google authentication failed');
    }
    const data: AuthResponse = await res.json();
    this.setSession(data);
    return data;
  },

  async requestPasswordReset(email: string): Promise<{ message: string; resetToken?: string }> {
    const res = await fetch(apiUrl('/api/auth/forgot-password'), {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ email }),
    });
    if (res.status === 429) throw new Error(await rateLimitMessageFromResponse(res));
    const text = await res.text();
    if (!res.ok) {
      let errMsg = text;
      try {
        const parsed = JSON.parse(text);
        errMsg = parsed.detail || parsed.message || text;
      } catch {
        // use raw text
      }
      throw new Error(errMsg || 'Password reset request failed');
    }
    try {
      return JSON.parse(text);
    } catch {
      return { message: text };
    }
  },

  async completePasswordReset(token: string, newPassword: string, email?: string): Promise<{ message: string }> {
    const res = await fetch(apiUrl('/api/auth/reset-password'), {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ token, newPassword, email }),
    });
    if (res.status === 429) throw new Error(await rateLimitMessageFromResponse(res));
    const text = await res.text();
    if (!res.ok) {
      let errMsg = text;
      try {
        const parsed = JSON.parse(text);
        errMsg = parsed.detail || parsed.message || text;
      } catch {
        // use raw text
      }
      throw new Error(errMsg || 'Password reset failed');
    }
    try {
      return JSON.parse(text);
    } catch {
      return { message: text };
    }
  },
};

