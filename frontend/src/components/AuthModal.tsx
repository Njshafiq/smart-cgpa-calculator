import React, { useState, useEffect, useRef } from 'react';
import { authService } from '../services/authService';
import { useModalFocus } from './common/useModalFocus';
import { GraduationCap, ShieldCheck, Lock, Mail, User, KeyRound, ArrowLeft, CheckCircle2, AlertCircle, Clock, RotateCcw } from 'lucide-react';

interface AuthModalProps {
  isOpen: boolean;
  onClose: () => void;
  onSuccess: () => void;
  /** Tab to open on: whichever of Sign In / Register the student tapped. */
  initialMode?: 'login' | 'register';
}

export const MIN_PASSWORD_LENGTH = 8;

type AuthMode = 'login' | 'register' | 'forgot' | 'reset';

export const AuthModal: React.FC<AuthModalProps> = ({ isOpen, onClose, onSuccess, initialMode = 'login' }) => {
  const [mode, setMode] = useState<AuthMode>('login');
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [fullName, setFullName] = useState('');
  const [department, setDepartment] = useState('Computer Science and Engineering');
  const [regulation, setRegulation] = useState('2021');
  const [college, setCollege] = useState('');

  // Forgot / Reset states
  const [resetToken, setResetToken] = useState('');
  const [newPassword, setNewPassword] = useState('');
  const [confirmPassword, setConfirmPassword] = useState('');
  const [successMessage, setSuccessMessage] = useState<string | null>(null);
  const [resendCooldown, setResendCooldown] = useState(0);
  const [otpExpirySeconds, setOtpExpirySeconds] = useState(0);

  useEffect(() => {
    if (resendCooldown <= 0) return;
    const timer = setInterval(() => {
      setResendCooldown((prev) => Math.max(0, prev - 1));
    }, 1000);
    return () => clearInterval(timer);
  }, [resendCooldown]);

  useEffect(() => {
    if (otpExpirySeconds <= 0) return;
    const timer = setInterval(() => {
      setOtpExpirySeconds((prev) => Math.max(0, prev - 1));
    }, 1000);
    return () => clearInterval(timer);
  }, [otpExpirySeconds]);

  const startOtpTimers = () => {
    setResendCooldown(30);
    setOtpExpirySeconds(600);
  };

  const [error, setError] = useState<string | null>(null);
  const [loading, setLoading] = useState(false);

  // Escape closes, Tab is trapped, focus returns to the opener.
  const dialogRef = useModalFocus<HTMLDivElement>(isOpen, onClose);

  // Every opening starts on the tab that was tapped (Sign In vs Register),
  // not whichever tab was left open last time.
  useEffect(() => {
    if (!isOpen) return;
    setMode(initialMode);
    setError(null);
    setSuccessMessage(null);
    setPassword('');
    setNewPassword('');
    setConfirmPassword('');
  }, [isOpen, initialMode]);

  const [isGoogleRendered, setIsGoogleRendered] = useState(false);
  const googleButtonRef = useRef<HTMLDivElement>(null);
  const googleClientId = import.meta.env.VITE_GOOGLE_CLIENT_ID;

  const handleGoogleCredentialResponse = async (response: { credential: string }) => {
    if (!response.credential) {
      setError('Google Sign-In failed: No credential returned.');
      return;
    }

    setError(null);
    setLoading(true);
    try {
      await authService.loginWithGoogle(response.credential);
      onSuccess();
      onClose();
    } catch (err: any) {
      setError(err.message || 'Google authentication failed');
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    if (!isOpen || (mode !== 'login' && mode !== 'register')) {
      setIsGoogleRendered(false);
      return;
    }

    if (!googleClientId) {
      setIsGoogleRendered(false);
      return;
    }

    let checkInterval: NodeJS.Timeout | null = null;

    const setupGoogleButton = () => {
      if (typeof window !== 'undefined' && window.google?.accounts?.id) {
        try {
          window.google.accounts.id.initialize({
            client_id: googleClientId,
            callback: handleGoogleCredentialResponse,
          });

          if (googleButtonRef.current) {
            googleButtonRef.current.innerHTML = '';
            window.google.accounts.id.renderButton(googleButtonRef.current, {
              type: 'standard',
              theme: 'outline',
              size: 'large',
              text: mode === 'login' ? 'signin_with' : 'signup_with',
              shape: 'rectangular',
              width: 384,
              logo_alignment: 'left',
            });
            setIsGoogleRendered(true);
          }
          return true;
        } catch (e) {
          console.error('Failed to render Google Sign-In button', e);
        }
      }
      return false;
    };

    if (!setupGoogleButton()) {
      checkInterval = setInterval(() => {
        if (setupGoogleButton()) {
          if (checkInterval) clearInterval(checkInterval);
        }
      }, 300);
    }

    return () => {
      if (checkInterval) clearInterval(checkInterval);
    };
  }, [isOpen, mode, googleClientId]);

  const handleManualGoogleClick = () => {
    if (!googleClientId) {
      setError('Google Sign-In requires VITE_GOOGLE_CLIENT_ID to be set in frontend/.env. For local testing, you can sign in directly with email below.');
      return;
    }
    if (typeof window !== 'undefined' && window.google?.accounts?.id) {
      try {
        window.google.accounts.id.prompt();
      } catch (e) {
        console.error('Prompt error', e);
      }
    }
  };

  if (!isOpen) return null;

  const resetAllFields = () => {
    setError(null);
    setSuccessMessage(null);
  };

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    resetAllFields();
    setLoading(true);

    try {
      if (mode === 'login') {
        await authService.login({ email, password });
        onSuccess();
        onClose();
      } else if (mode === 'register') {
        if (password.length < MIN_PASSWORD_LENGTH) {
          throw new Error(`Password needs at least ${MIN_PASSWORD_LENGTH} characters — please make it a little longer.`);
        }
        await authService.register({
          email,
          password,
          fullName,
          university: 'Anna University',
          college,
          department,
          regulation,
        });
        onSuccess();
        onClose();
      } else if (mode === 'forgot') {
        if (!email || !email.includes('@')) {
          throw new Error('Please enter a valid email address');
        }
        const res = await authService.requestPasswordReset(email.trim());
        setSuccessMessage(res.message || 'If that email exists in our system, a 6-digit verification code has been dispatched.');
        startOtpTimers();
        setMode('reset');
      } else if (mode === 'reset') {
        if (!resetToken || resetToken.trim().length !== 6) {
          throw new Error('Please enter the complete 6-digit verification code');
        }
        if (newPassword.length < MIN_PASSWORD_LENGTH) {
          throw new Error(`New password needs at least ${MIN_PASSWORD_LENGTH} characters — please make it a little longer.`);
        }
        if (newPassword !== confirmPassword) {
          throw new Error('Passwords do not match');
        }
        const res = await authService.completePasswordReset(resetToken.trim(), newPassword, email.trim());
        setSuccessMessage(res.message || 'Password updated successfully! Please sign in with your new password.');
        setPassword('');
        setResetToken('');
        setNewPassword('');
        setConfirmPassword('');
        setMode('login');
      }
    } catch (err: any) {
      const msg = err.message === 'Failed to fetch'
        ? 'Backend service is currently unreachable. Please check your connection or try again later.'
        : (err.message || 'Operation failed');
      setError(msg);
    } finally {
      setLoading(false);
    }
  };

  const handleResendOtp = async () => {
    if (resendCooldown > 0 || !email) return;
    setError(null);
    setLoading(true);
    try {
      const res = await authService.requestPasswordReset(email.trim());
      setSuccessMessage(res.message || 'A new 6-digit verification code has been dispatched.');
      startOtpTimers();
      setResetToken('');
    } catch (err: any) {
      const msg = err.message === 'Failed to fetch'
        ? 'Backend service is currently unreachable. Please check your connection or try again later.'
        : (err.message || 'Failed to resend code');
      setError(msg);
    } finally {
      setLoading(false);
    }
  };

  return (
    <div
      ref={dialogRef}
      role="dialog"
      aria-modal="true"
      aria-labelledby="auth-modal-title"
      className="fixed inset-0 z-50 flex items-center justify-center bg-slate-900/60 backdrop-blur-sm p-4 animate-fadeIn"
    >
      <div className="modal-glass rounded-3xl shadow-2xl w-full max-w-md max-h-[92vh] overflow-y-auto border border-slate-200/90 dark:border-slate-700">
        {/* Header */}
        <div className="bg-gradient-to-r from-amber-600 to-amber-700 px-6 py-5 text-white flex items-center justify-between">
          <div className="flex items-center space-x-2.5">
            <div className="w-9 h-9 rounded-xl bg-white/10 flex items-center justify-center">
              <GraduationCap className="w-5 h-5" />
            </div>
            <div>
              <h2 id="auth-modal-title" className="text-lg font-bold tracking-tight">
                {mode === 'login' && 'Sign In to Smart CGPA'}
                {mode === 'register' && 'Student Registration'}
                {mode === 'forgot' && 'Reset Password'}
                {mode === 'reset' && 'Set New Password'}
              </h2>
              <p className="text-[11px] text-amber-100 font-medium">
                Anna University Academic Intelligence & CGPA Engine
              </p>
            </div>
          </div>
          <button
            onClick={onClose}
            aria-label="Close dialog"
            className="text-white hover:text-white w-10 h-10 shrink-0 flex items-center justify-center rounded-xl hover:bg-white/15 transition"
          >
            ✕
          </button>
        </div>

        <div className="p-6">
          {/* Top Segmented Tabs for Login / Register */}
          {(mode === 'login' || mode === 'register') && (
            <div className="flex bg-slate-100 dark:bg-slate-800 p-1 rounded-xl mb-5 border border-slate-200 dark:border-slate-700">
              <button
                type="button"
                onClick={() => { setMode('login'); resetAllFields(); }}
                className={`flex-1 py-2.5 min-h-[40px] font-bold text-xs rounded-lg transition-all ${
                  mode === 'login'
                    ? 'bg-white dark:bg-slate-900 text-amber-700 dark:text-amber-300 shadow-2xs'
                    : 'text-slate-600 dark:text-slate-400 hover:text-slate-900 dark:hover:text-slate-100'
                }`}
              >
                Sign In
              </button>
              <button
                type="button"
                onClick={() => { setMode('register'); resetAllFields(); }}
                className={`flex-1 py-2.5 min-h-[40px] font-bold text-xs rounded-lg transition-all ${
                  mode === 'register'
                    ? 'bg-white dark:bg-slate-900 text-amber-700 dark:text-amber-300 shadow-2xs'
                    : 'text-slate-600 dark:text-slate-400 hover:text-slate-900 dark:hover:text-slate-100'
                }`}
              >
                Register Account
              </button>
            </div>
          )}

          {/* Back Navigation for Forgot / Reset */}
          {(mode === 'forgot' || mode === 'reset') && (
            <div className="mb-4">
              <button
                type="button"
                onClick={() => { setMode('login'); resetAllFields(); }}
                className="text-xs font-semibold text-slate-600 dark:text-slate-300 hover:text-amber-700 dark:hover:text-amber-300 flex items-center gap-1 transition min-h-[40px] px-2 -ml-2 rounded-xl"
              >
                <ArrowLeft className="w-3.5 h-3.5" /> Back to Sign In
              </button>
            </div>
          )}

          {/* Success Message Banner */}
          {successMessage && (
            <div
              role="status"
              className="p-3.5 mb-4 text-xs text-emerald-800 dark:text-emerald-300 bg-emerald-50 dark:bg-emerald-950/50 rounded-xl border border-emerald-200 dark:border-emerald-800 flex items-start gap-2.5 animate-fadeIn"
            >
              <CheckCircle2 className="w-4 h-4 text-emerald-600 dark:text-emerald-400 shrink-0 mt-0.5" />
              <span>{successMessage}</span>
            </div>
          )}

          {/* Error Message Banner */}
          {error && (
            <div
              role="alert"
              className="p-3.5 mb-4 text-xs text-rose-800 dark:text-rose-300 bg-rose-50 dark:bg-rose-950/50 rounded-xl border border-rose-200 dark:border-rose-800 flex items-start gap-2.5 animate-fadeIn"
            >
              <AlertCircle className="w-4 h-4 text-rose-600 dark:text-rose-400 shrink-0 mt-0.5" />
              <span>
                {error}
                {mode === 'register' && /already|exists|registered/i.test(error) && (
                  <>
                    {' '}
                    <button type="button" onClick={() => { setMode('login'); resetAllFields(); }}
                      className="font-bold underline underline-offset-2 min-h-[40px] px-1 rounded-lg">
                      Go to Sign In
                    </button>
                  </>
                )}
              </span>
            </div>
          )}

          {/* Google Sign-In Section (for login and register) */}
          {(mode === 'login' || mode === 'register') && (
            <div className="mb-4 space-y-2">
              <div
                className={`flex justify-center ${isGoogleRendered ? 'min-h-[44px]' : 'hidden'}`}
                ref={googleButtonRef}
              />
              {!isGoogleRendered && (
                <button
                  type="button"
                  onClick={handleManualGoogleClick}
                  className="w-full py-2.5 px-4 bg-white dark:bg-slate-900 hover:bg-slate-50 dark:hover:bg-slate-800/70 text-slate-700 dark:text-slate-300 font-semibold text-xs sm:text-sm rounded-xl border border-slate-300 dark:border-slate-600 shadow-2xs flex items-center justify-center space-x-2 transition"
                >
                  <svg className="w-4 h-4 mr-1.5" viewBox="0 0 24 24">
                    <path
                      fill="#4285F4"
                      d="M22.56 12.25c0-.78-.07-1.53-.2-2.25H12v4.26h5.92c-.26 1.37-1.04 2.53-2.21 3.31v2.77h3.57c2.08-1.92 3.28-4.74 3.28-8.09z"
                    />
                    <path
                      fill="#34A853"
                      d="M12 23c2.97 0 5.46-.98 7.28-2.66l-3.57-2.77c-.98.66-2.23 1.06-3.71 1.06-2.86 0-5.29-1.93-6.16-4.53H2.18v2.84C3.99 20.53 7.7 23 12 23z"
                    />
                    <path
                      fill="#FBBC05"
                      d="M5.84 14.09c-.22-.66-.35-1.36-.35-2.09s.13-1.43.35-2.09V7.06H2.18C1.43 8.55 1 10.22 1 12s.43 3.45 1.18 4.94l2.85-2.22.81-.63z"
                    />
                    <path
                      fill="#EA4335"
                      d="M12 5.38c1.62 0 3.06.56 4.21 1.64l3.15-3.15C17.45 2.09 14.97 1 12 1 7.7 1 3.99 3.47 2.18 7.06l3.66 2.84c.87-2.6 3.3-4.52 6.16-4.52z"
                    />
                  </svg>
                  <span>{mode === 'login' ? 'Sign in with Google' : 'Sign up with Google'}</span>
                </button>
              )}
              <div className="relative my-3">
                <div className="absolute inset-0 flex items-center">
                  <div className="w-full border-t border-slate-200 dark:border-slate-700"></div>
                </div>
                <div className="relative flex justify-center text-[10px] uppercase font-bold tracking-wider">
                  <span className="px-2.5 text-slate-600 dark:text-slate-300">Or continue with email</span>
                </div>
              </div>
            </div>
          )}

          <form onSubmit={handleSubmit} className="space-y-3.5">
            {/* Registration Fields */}
            {mode === 'register' && (
              <>
                <div>
                  <label htmlFor="auth-full-name" className="block text-xs font-bold text-slate-700 dark:text-slate-300 mb-1">Full Student Name</label>
                  <div className="relative">
                    <User className="w-4 h-4 text-slate-400 dark:text-slate-500 absolute left-3 top-2.5" />
                    <input
                      id="auth-full-name"
                      type="text"
                      required
                      autoComplete="name"
                      placeholder="e.g. John Doe"
                      value={fullName}
                      onChange={(e) => setFullName(e.target.value)}
                      className="w-full pl-9 pr-3 py-2.5 min-h-[44px] text-xs sm:text-sm border border-slate-300 dark:border-slate-600 rounded-xl focus:outline-none focus:ring-2 focus:ring-amber-500 shadow-2xs"
                    />
                  </div>
                </div>

                <div className="grid grid-cols-2 gap-2.5">
                  <div>
                    <label htmlFor="auth-department" className="block text-xs font-bold text-slate-700 dark:text-slate-300 mb-1">Department</label>
                    <select
                      id="auth-department"
                      aria-label="Department"
                      value={department}
                      onChange={(e) => setDepartment(e.target.value)}
                      className="w-full text-xs font-medium border border-slate-200 dark:border-slate-700 rounded-xl px-2.5 py-2.5 min-h-[44px] bg-white dark:bg-slate-900 focus:outline-none focus:ring-2 focus:ring-amber-500 shadow-2xs"
                    >
                      <option value="Computer Science and Engineering">CSE</option>
                      <option value="Information Technology">IT</option>
                      <option value="Electronics and Communication Engineering">ECE</option>
                      <option value="Electrical and Electronics Engineering">EEE</option>
                      <option value="Mechanical Engineering">Mechanical</option>
                      <option value="Civil Engineering">Civil</option>
                    </select>
                  </div>

                  <div>
                    <label htmlFor="auth-regulation" className="block text-xs font-bold text-slate-700 dark:text-slate-300 mb-1">Regulation</label>
                    <select
                      id="auth-regulation"
                      aria-label="Regulation"
                      value={regulation}
                      onChange={(e) => setRegulation(e.target.value)}
                      className="w-full text-xs font-medium border border-slate-200 dark:border-slate-700 rounded-xl px-2.5 py-2.5 min-h-[44px] bg-white dark:bg-slate-900 focus:outline-none focus:ring-2 focus:ring-amber-500 shadow-2xs"
                    >
                      <option value="2025">R-2025</option>
                      <option value="2021">R-2021</option>
                      <option value="2017">R-2017</option>
                    </select>
                  </div>
                </div>

                <div>
                  <label htmlFor="auth-college" className="block text-xs font-bold text-slate-700 dark:text-slate-300 mb-1">College Name</label>
                  <input
                    id="auth-college"
                    type="text"
                    required
                    placeholder="Your college name"
                    value={college}
                    onChange={(e) => setCollege(e.target.value)}
                    className="w-full px-3 py-2.5 min-h-[44px] text-xs sm:text-sm border border-slate-300 dark:border-slate-600 rounded-xl focus:outline-none focus:ring-2 focus:ring-amber-500 shadow-2xs"
                  />
                </div>
              </>
            )}

            {/* Email field (for Login, Register, Forgot) */}
            {(mode === 'login' || mode === 'register' || mode === 'forgot') && (
              <div>
                <label htmlFor="auth-email" className="block text-xs font-bold text-slate-700 dark:text-slate-300 mb-1">Email Address</label>
                <div className="relative">
                  <Mail className="w-4 h-4 text-slate-400 dark:text-slate-500 absolute left-3 top-2.5" />
                  <input
                    id="auth-email"
                    type="email"
                    required
                    autoComplete="email"
                    placeholder="student@annauniv.edu"
                    value={email}
                    onChange={(e) => setEmail(e.target.value)}
                    className="w-full pl-9 pr-3 py-2.5 min-h-[44px] text-xs sm:text-sm border border-slate-300 dark:border-slate-600 rounded-xl focus:outline-none focus:ring-2 focus:ring-amber-500 shadow-2xs"
                  />
                </div>
              </div>
            )}

            {/* Password field (for Login, Register) */}
            {(mode === 'login' || mode === 'register') && (
              <div>
                <div className="flex items-center justify-between mb-1">
                  <label htmlFor="auth-password" className="block text-xs font-bold text-slate-700 dark:text-slate-300">Password</label>
                  {mode === 'login' && (
                    <button
                      type="button"
                      onClick={() => { setMode('forgot'); resetAllFields(); }}
                      className="text-[11px] font-semibold text-amber-700 dark:text-amber-300 hover:text-amber-800 dark:hover:text-amber-200 transition min-h-[40px] px-2 -mr-2 rounded-xl"
                    >
                      Forgot password?
                    </button>
                  )}
                </div>
                <div className="relative">
                  <Lock className="w-4 h-4 text-slate-400 dark:text-slate-500 absolute left-3 top-2.5" />
                  <input
                    id="auth-password"
                    type="password"
                    required
                    autoComplete={mode === 'register' ? 'new-password' : 'current-password'}
                    minLength={mode === 'register' ? MIN_PASSWORD_LENGTH : undefined}
                    aria-describedby={mode === 'register' ? 'auth-password-hint' : undefined}
                    placeholder="••••••••"
                    value={password}
                    onChange={(e) => setPassword(e.target.value)}
                    className="w-full pl-9 pr-3 py-2.5 min-h-[44px] text-xs sm:text-sm border border-slate-300 dark:border-slate-600 rounded-xl focus:outline-none focus:ring-2 focus:ring-amber-500 shadow-2xs"
                  />
                </div>
                {mode === 'register' && (
                  <p id="auth-password-hint" role="status"
                    className={`text-[11px] font-semibold mt-1.5 ${password.length >= MIN_PASSWORD_LENGTH ? 'text-emerald-700 dark:text-emerald-300' : 'text-slate-600 dark:text-slate-300'}`}>
                    {password.length >= MIN_PASSWORD_LENGTH ? '✓ Password length is good.' : `At least ${MIN_PASSWORD_LENGTH} characters${password.length > 0 ? ` (${password.length} so far)` : ''}.`}
                  </p>
                )}
              </div>
            )}

            {/* Reset Step Fields */}
            {mode === 'reset' && (
              <>
                <div className="bg-amber-50/70 dark:bg-amber-950/50 border border-amber-100 dark:border-amber-900 rounded-xl p-3 flex items-center justify-between text-xs text-amber-900 dark:text-amber-200">
                  <div className="flex items-center gap-2">
                    <Mail className="w-4 h-4 text-amber-600 dark:text-amber-400 shrink-0" />
                    <span>Code sent to <strong className="font-semibold">{email || 'your email'}</strong></span>
                  </div>
                  <button
                    type="button"
                    onClick={() => { setMode('forgot'); resetAllFields(); }}
                    className="text-[11px] font-bold text-amber-600 dark:text-amber-400 hover:text-amber-800 dark:hover:text-amber-300"
                  >
                    Change
                  </button>
                </div>

                <div>
                  <div className="flex items-center justify-between mb-1">
                    <label htmlFor="auth-otp" className="block text-xs font-bold text-slate-700 dark:text-slate-300">6-Digit Verification Code (OTP)</label>
                    <div className="flex items-center gap-1 text-[11px] font-medium">
                      <Clock className="w-3.5 h-3.5 text-slate-400 dark:text-slate-500" />
                      {otpExpirySeconds > 0 ? (
                        <span className="text-slate-600 dark:text-slate-400">
                          Expires in <strong className="font-mono text-amber-600 dark:text-amber-400 font-bold">{Math.floor(otpExpirySeconds / 60)}:{(otpExpirySeconds % 60).toString().padStart(2, '0')}</strong>
                        </span>
                      ) : (
                        <span className="text-rose-600 dark:text-rose-400 font-bold">Code expired</span>
                      )}
                    </div>
                  </div>
                  <div className="relative">
                    <KeyRound className="w-4 h-4 text-slate-400 dark:text-slate-500 absolute left-3 top-3" />
                    <input
                      id="auth-otp"
                      type="text"
                      required
                      autoComplete="one-time-code"
                      inputMode="numeric"
                      pattern="[0-9]*"
                      maxLength={6}
                      placeholder="••••••"
                      value={resetToken}
                      onChange={(e) => setResetToken(e.target.value.replace(/\D/g, '').slice(0, 6))}
                      className="w-full pl-9 pr-3 py-2.5 text-center text-lg font-mono tracking-[0.35em] font-bold border border-slate-200 dark:border-slate-700 rounded-xl focus:outline-none focus:ring-2 focus:ring-amber-500 shadow-2xs"
                    />
                  </div>
                  <div className="flex items-center justify-between mt-1 text-[11px]">
                    <span className="text-slate-400 dark:text-slate-500">Valid for 10 minutes (single-use)</span>
                    <button
                      type="button"
                      disabled={resendCooldown > 0 || loading}
                      onClick={handleResendOtp}
                      className="font-bold text-amber-600 dark:text-amber-400 hover:text-amber-800 dark:hover:text-amber-300 disabled:text-slate-400 disabled:cursor-not-allowed flex items-center gap-1"
                    >
                      <RotateCcw className="w-3 h-3" />
                      {resendCooldown > 0 ? `Resend in ${resendCooldown}s` : 'Resend Code'}
                    </button>
                  </div>
                </div>

                <div>
                  <label htmlFor="auth-new-password" className="block text-xs font-bold text-slate-700 dark:text-slate-300 mb-1">New Password</label>
                  <div className="relative">
                    <Lock className="w-4 h-4 text-slate-400 dark:text-slate-500 absolute left-3 top-2.5" />
                    <input
                      type="password"
                      required
                      id="auth-new-password"
                      autoComplete="new-password"
                      minLength={MIN_PASSWORD_LENGTH}
                      aria-describedby="auth-new-password-hint"
                      placeholder="New password"
                      value={newPassword}
                      onChange={(e) => setNewPassword(e.target.value)}
                      className="w-full pl-9 pr-3 py-2.5 min-h-[44px] text-xs sm:text-sm border border-slate-300 dark:border-slate-600 rounded-xl focus:outline-none focus:ring-2 focus:ring-amber-500 shadow-2xs"
                    />
                  </div>
                </div>

                <p id="auth-new-password-hint" role="status"
                  className={`text-[11px] font-semibold -mt-2 ${newPassword.length >= MIN_PASSWORD_LENGTH ? 'text-emerald-700 dark:text-emerald-300' : 'text-slate-600 dark:text-slate-300'}`}>
                  {newPassword.length >= MIN_PASSWORD_LENGTH ? '✓ Password length is good.' : `At least ${MIN_PASSWORD_LENGTH} characters${newPassword.length > 0 ? ` (${newPassword.length} so far)` : ''}.`}
                </p>

                <div>
                  <label htmlFor="auth-confirm-password" className="block text-xs font-bold text-slate-700 dark:text-slate-300 mb-1">Confirm New Password</label>
                  <div className="relative">
                    <Lock className="w-4 h-4 text-slate-400 dark:text-slate-500 absolute left-3 top-2.5" />
                    <input
                      type="password"
                      required
                      id="auth-confirm-password"
                      autoComplete="new-password"
                      minLength={MIN_PASSWORD_LENGTH}
                      placeholder="Repeat new password"
                      value={confirmPassword}
                      onChange={(e) => setConfirmPassword(e.target.value)}
                      className="w-full pl-9 pr-3 py-2.5 min-h-[44px] text-xs sm:text-sm border border-slate-300 dark:border-slate-600 rounded-xl focus:outline-none focus:ring-2 focus:ring-amber-500 shadow-2xs"
                    />
                  </div>
                </div>
              </>
            )}

            {mode === 'reset' && confirmPassword.length > 0 && (
              <p role="status" className={`text-[11px] font-semibold ${confirmPassword === newPassword ? 'text-emerald-700 dark:text-emerald-300' : 'text-rose-700 dark:text-rose-300'}`}>
                {confirmPassword === newPassword ? '✓ Passwords match.' : 'Passwords do not match yet.'}
              </p>
            )}

            {mode === 'forgot' && (
              <div className="flex items-center justify-between text-[11px] pt-1">
                <span className="text-slate-400 dark:text-slate-500">Have a verification code already?</span>
                <button
                  type="button"
                  onClick={() => { setMode('reset'); resetAllFields(); }}
                  className="font-bold text-amber-600 dark:text-amber-400 hover:text-amber-800 dark:hover:text-amber-300"
                >
                  Enter Code
                </button>
              </div>
            )}

            <div className="pt-2">
              <button
                type="submit"
                disabled={loading}
                aria-disabled={loading}
                className="w-full py-3 min-h-[48px] px-4 bg-amber-600 hover:bg-amber-700 text-white font-bold text-xs sm:text-sm rounded-xl transition shadow-xs flex items-center justify-center space-x-2 disabled:opacity-45 disabled:cursor-not-allowed"
              >
                {loading ? (
                  <span>Processing...</span>
                ) : (
                  <span>
                    {mode === 'login' && 'Sign In with Email'}
                    {mode === 'register' && 'Create Student Account'}
                    {mode === 'forgot' && 'Send Verification Code'}
                    {mode === 'reset' && 'Update Password'}
                  </span>
                )}
              </button>
            </div>

            <p className="text-[11px] text-slate-400 dark:text-slate-500 flex items-center gap-1 justify-center pt-1">
              <ShieldCheck className="w-3.5 h-3.5 text-emerald-600 dark:text-emerald-400 inline shrink-0" />
              <span>Zero phone number required. Strict tenant data isolation.</span>
            </p>
          </form>
        </div>
      </div>
    </div>
  );
};
