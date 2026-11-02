export interface UserProfile {
  id: string;
  email: string;
  fullName: string;
  university?: string;
  college?: string;
  department?: string;
  regulation?: string;
  admissionYear?: number;
  registerNumber?: string;
}

export interface AuthResponse {
  token: string;
  userId: string;
  email: string;
  fullName: string;
  profile?: UserProfile;
}

export interface RegisterRequest {
  fullName: string;
  email: string;
  password: string;
  university?: string;
  college?: string;
  department?: string;
  regulation?: string;
  admissionYear?: number;
  registerNumber?: string;
}

export interface LoginRequest {
  email: string;
  password: string;
}

