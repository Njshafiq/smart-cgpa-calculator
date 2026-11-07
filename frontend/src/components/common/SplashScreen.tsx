import React, { useState, useEffect } from 'react';
import { GraduationCap, ShieldCheck } from 'lucide-react';

interface SplashScreenProps {
  onComplete: () => void;
  brandName?: string;
  tagline?: string;
}

export const SplashScreen: React.FC<SplashScreenProps> = ({
  onComplete,
  brandName = 'Smart CGPA',
  tagline = 'Your Academic Journey, Simplified.',
}) => {
  const [fadingOut, setFadingOut] = useState(false);
  const [progress, setProgress] = useState(0);

  useEffect(() => {
    // Respect user's reduced-motion preference
    const prefersReducedMotion = window.matchMedia('(prefers-reduced-motion: reduce)').matches;
    if (prefersReducedMotion) {
      onComplete();
      return;
    }

    // Animate progress smoothly over ~1.8 seconds
    const startTime = performance.now();
    const duration = 1800; // 1.8s

    const updateProgress = (currentTime: number) => {
      const elapsed = currentTime - startTime;
      const currentProgress = Math.min(100, Math.round((elapsed / duration) * 100));
      setProgress(currentProgress);

      if (elapsed < duration) {
        requestAnimationFrame(updateProgress);
      } else {
        setFadingOut(true);
        setTimeout(() => {
          onComplete();
        }, 300); // 300ms fade transition
      }
    };

    const animId = requestAnimationFrame(updateProgress);

    return () => cancelAnimationFrame(animId);
  }, [onComplete]);

  return (
    <div
      role="status"
      aria-label="Loading Smart CGPA application"
      className={`fixed inset-0 z-50 flex flex-col items-center justify-center bg-slate-950 text-white transition-opacity duration-300 ease-in-out ${
        fadingOut ? 'opacity-0 pointer-events-none' : 'opacity-100'
      }`}
    >
      <div className="flex flex-col items-center px-6 max-w-sm w-full text-center space-y-6">
        {/* Academic Logo & Shield Emblem */}
        <div className="relative flex items-center justify-center">
          {/* Subtle Outer Ring */}
          <div className="w-20 h-20 rounded-3xl bg-indigo-500/10 border border-indigo-500/20 flex items-center justify-center shadow-2xl backdrop-blur-sm animate-pulse">
            <div className="w-14 h-14 rounded-2xl bg-gradient-to-tr from-indigo-600 to-violet-600 flex items-center justify-center shadow-lg shadow-indigo-600/30">
              <GraduationCap className="w-8 h-8 text-white" />
            </div>
          </div>
          <div className="absolute -bottom-1 -right-1 bg-slate-900 rounded-full p-1 border border-indigo-500/30">
            <ShieldCheck className="w-4 h-4 text-emerald-400" />
          </div>
        </div>

        {/* Brand Name & Tagline */}
        <div className="space-y-1.5">
          <h1 className="text-3xl font-extrabold tracking-tight text-white font-sans">
            {brandName.split(' ')[0]}{' '}
            <span className="text-transparent bg-clip-text bg-gradient-to-r from-indigo-400 to-violet-400">
              {brandName.split(' ').slice(1).join(' ')}
            </span>
          </h1>
          <p className="text-xs font-medium text-slate-400 tracking-wide">
            {tagline}
          </p>
        </div>

        {/* Minimal Progress Bar */}
        <div className="w-48 space-y-2">
          <div className="w-full h-1 bg-slate-800 rounded-full overflow-hidden">
            <div
              className="h-full bg-gradient-to-r from-indigo-500 to-violet-500 rounded-full transition-all duration-100 ease-out"
              style={{ width: `${progress}%` }}
            />
          </div>
          <div className="flex items-center justify-between text-[10px] text-slate-500 font-mono">
            <span>Anna University Verified</span>
            <span>{progress}%</span>
          </div>
        </div>
      </div>
    </div>
  );
};

