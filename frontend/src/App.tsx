import { useState, useEffect } from 'react';
import { authService } from './services/authService';
import { AuthModal } from './components/AuthModal';
import { CalculatorWidget } from './components/CalculatorWidget';
import { MarksheetUploader } from './components/marksheet/MarksheetUploader';
import { ReviewCorrection } from './components/marksheet/ReviewCorrection';
import { AcademicDashboard } from './components/dashboard/AcademicDashboard';
import { SplashScreen } from './components/common/SplashScreen';
import { RegulationGuideModal } from './components/common/RegulationGuideModal';
import { ThemeToggle } from './components/common/ThemeToggle';
import {
  GraduationCap,
  LogOut,
  Calculator,
  LayoutDashboard,
  ShieldCheck,
  ChevronRight,
  BookOpen,
  CheckCircle2,
  FileText,
  Sparkles,
} from 'lucide-react';

export function App() {
  const [showSplash, setShowSplash] = useState(true);
  const [currentUser, setCurrentUser] = useState<any>(null);
  const [showAuthModal, setShowAuthModal] = useState(false);
  const [authInitialMode, setAuthInitialMode] = useState<'login' | 'register'>('login');
  const openAuth = (mode: 'login' | 'register') => {
    setAuthInitialMode(mode);
    setShowAuthModal(true);
  };
  const [showGuideModal, setShowGuideModal] = useState(false);
  const [activeTab, setActiveTab] = useState<'calculator' | 'dashboard'>('calculator');
  const [extractedData, setExtractedData] = useState<any | null>(null);
  const [batchQueue, setBatchQueue] = useState<any[]>([]);
  const [currentBatchIndex, setCurrentBatchIndex] = useState<number>(0);

  useEffect(() => {
    const user = authService.getUser();
    if (user) {
      setCurrentUser(user);
    }
  }, []);

  const handleLogout = () => {
    authService.clearSession();
    setCurrentUser(null);
  };

  const handleBatchComplete = (results: any[]) => {
    if (results.length > 0) {
      const normalized = results.map((r, idx) => ({
        ...r,
        id: r.id || r.uploadId || `doc-${Date.now()}-${idx}-${Math.random().toString(36).slice(2, 7)}`,
        isSaved: false,
      }));
      setBatchQueue(normalized);
      setCurrentBatchIndex(0);
      setExtractedData(normalized[0]);
    }
  };

  const handleDocumentUpdate = (updatedData: any) => {
    setBatchQueue((prevQueue) =>
      prevQueue.map((doc, idx) =>
        idx === currentBatchIndex ? { ...doc, ...updatedData } : doc
      )
    );
  };

  const handleNavigateDocument = (targetIndex: number) => {
    if (targetIndex >= 0 && targetIndex < batchQueue.length && targetIndex !== currentBatchIndex) {
      setCurrentBatchIndex(targetIndex);
      setExtractedData(batchQueue[targetIndex]);
    }
  };

  const handleBatchSaved = () => {
    setBatchQueue((prevQueue) => {
      const updatedQueue = prevQueue.map((doc, idx) =>
        idx === currentBatchIndex ? { ...doc, isSaved: true } : doc
      );

      const unsavedIndices = updatedQueue
        .map((doc, idx) => (!doc.isSaved ? idx : -1))
        .filter((idx) => idx !== -1);

      if (unsavedIndices.length === 0) {
        setTimeout(() => {
          setBatchQueue([]);
          setCurrentBatchIndex(0);
          setExtractedData(null);
          setActiveTab('dashboard');
        }, 300);
        return updatedQueue;
      }

      const nextUnsaved =
        unsavedIndices.find((idx) => idx > currentBatchIndex) ?? unsavedIndices[0];

      setCurrentBatchIndex(nextUnsaved);
      setExtractedData(updatedQueue[nextUnsaved]);
      return updatedQueue;
    });
  };

  const handleBatchCancel = () => {
    setBatchQueue([]);
    setCurrentBatchIndex(0);
    setExtractedData(null);
  };

  return (
    <>
      {/* Animated Splash Screen */}
      {showSplash && (
        <SplashScreen onComplete={() => setShowSplash(false)} />
      )}

      <div className="min-h-screen bg-transparent text-slate-900 dark:text-slate-100 flex flex-col font-sans selection:bg-amber-400 selection:text-slate-900 selection:text-white">
        {/* Top Navbar */}
        <header className="sticky top-3 z-40 glass-bar mx-3 sm:mx-6 rounded-[28px] shadow-xl shadow-black/20 transition-all">
          <div className="max-w-7xl mx-auto px-3 sm:px-6 lg:px-8 min-h-14 md:h-[4.5rem] py-2 md:py-0 flex flex-wrap md:flex-nowrap items-center gap-x-3 gap-y-2">
            {/* Logo & Brand Title */}
            <button
              type="button"
              aria-label="Smart CGPA home — go to Calculator"
              className="flex items-center gap-2 sm:gap-3 cursor-pointer min-w-0 flex-1 md:flex-none text-left rounded-2xl min-h-[44px]"
              onClick={() => {
                setActiveTab('calculator');
                setExtractedData(null);
              }}
            >
              <div className="w-10 h-10 sm:w-11 sm:h-11 rounded-2xl bg-gradient-to-br from-[#0f2a43] to-[#1d4e79] ring-1 ring-amber-400/60 text-white flex items-center justify-center shadow-lg shadow-amber-600/30 rotate-3 shrink-0">
                <GraduationCap className="w-5 h-5 sm:w-6 sm:h-6" />
              </div>
              <div>
                <div className="flex items-center gap-2">
                  <span className="text-base sm:text-xl lg:text-2xl font-black whitespace-nowrap tracking-tight text-slate-900 dark:text-slate-100">
                    Smart <span className="text-amber-600 dark:text-amber-400">CGPA</span>
                  </span>
                  <span className="hidden lg:inline-flex items-center gap-1 text-[10px] whitespace-nowrap font-bold px-2 py-0.5 rounded-full bg-amber-50 dark:bg-amber-950/50 text-amber-700 dark:text-amber-300 border border-amber-200 dark:border-amber-800">
                    <ShieldCheck className="w-3 h-3 text-amber-600 dark:text-amber-400" /> R-2025 · R-2021 · R-2017
                  </span>
                </div>
                <p className="hidden lg:block text-[11px] whitespace-nowrap font-medium text-slate-400 dark:text-slate-500">
                  Anna University Academic Intelligence & CGPA Engine
                </p>
              </div>
            </button>

            {/* Center Navigation Tabs (Phase 1 Simplified: Calculator, History & Analytics) */}
            <nav
              aria-label="Main Navigation" role="tablist"
              className="hidden md:flex items-center gap-1 overflow-x-auto bg-slate-100/80 dark:bg-slate-800/80 p-1 rounded-2xl border border-slate-200 dark:border-slate-700 shadow-inner"
            >
              <button
                type="button"
                onClick={() => {
                  setActiveTab('calculator');
                  setExtractedData(null);
                }}
                className={`flex-1 md:flex-none justify-center whitespace-nowrap px-3 sm:px-4 py-2.5 min-h-[40px] rounded-xl text-xs font-bold flex items-center gap-2 transition-all ${
                  activeTab === 'calculator'
                    ? 'bg-white dark:bg-slate-900 text-amber-700 dark:text-amber-300 shadow-2xs font-extrabold'
                    : 'text-slate-600 dark:text-slate-400 hover:text-slate-900 dark:hover:text-slate-100'
                }`}
              >
                <Calculator className="w-4 h-4 text-amber-600 dark:text-amber-400" />
                <span>Calculator</span>
              </button>

              <button
                type="button"
                onClick={() => {
                  setActiveTab('dashboard');
                  setExtractedData(null);
                }}
                className={`flex-1 md:flex-none justify-center whitespace-nowrap px-3 sm:px-4 py-2.5 min-h-[40px] rounded-xl text-xs font-bold flex items-center gap-2 transition-all ${
                  activeTab === 'dashboard'
                    ? 'bg-white dark:bg-slate-900 text-amber-700 dark:text-amber-300 shadow-2xs font-extrabold'
                    : 'text-slate-600 dark:text-slate-400 hover:text-slate-900 dark:hover:text-slate-100'
                }`}
              >
                <LayoutDashboard className="w-4 h-4 text-amber-600 dark:text-amber-400" />
                <span className="whitespace-nowrap">History<span className="hidden lg:inline"> &amp; Analytics</span></span>
              </button>
            </nav>

            {/* Right User Actions & Guide */}
            <div className="flex items-center gap-2 sm:gap-3 shrink-0 ml-auto md:ml-0">
              <ThemeToggle />
              {/* Quick Curriculum Regulations Reference Trigger */}
              <button
                type="button"
                onClick={() => setShowGuideModal(true)}
                className="hidden lg:inline-flex items-center gap-1.5 px-3 py-2.5 min-h-[40px] text-xs font-semibold whitespace-nowrap text-slate-600 dark:text-slate-400 hover:text-amber-600 dark:hover:text-amber-400 bg-slate-100 dark:bg-slate-800 hover:bg-slate-200/70 dark:hover:bg-slate-700/70 rounded-xl transition border border-slate-200/80 dark:border-slate-700"
                title="View Anna University Grading System and Regulations"
              >
                <BookOpen className="w-3.5 h-3.5" />
                <span>Grading Guide</span>
              </button>

              {currentUser ? (
                <div className="flex items-center space-x-2.5">
                  <div className="text-right hidden lg:block">
                    <p className="text-xs font-bold text-slate-800 dark:text-slate-200">{currentUser.fullName}</p>
                    <p className="text-[11px] text-slate-400 dark:text-slate-500 truncate max-w-xs">{currentUser.email}</p>
                  </div>
                  <button
                    type="button"
                    onClick={handleLogout}
                    aria-label="Sign out of account"
                    className="w-10 h-10 flex items-center justify-center text-slate-600 dark:text-slate-300 hover:text-rose-600 dark:hover:text-rose-400 rounded-xl hover:bg-rose-50 dark:hover:bg-rose-950/50 transition border border-transparent hover:border-rose-100 dark:hover:border-rose-900"
                    title="Sign Out"
                  >
                    <LogOut className="w-4 h-4" />
                  </button>
                </div>
              ) : (
                <div className="flex items-center space-x-2">
                  <span className="hidden lg:inline-flex items-center gap-1.5 text-xs font-semibold whitespace-nowrap text-emerald-700 dark:text-emerald-300 bg-emerald-50 dark:bg-emerald-950/50 px-2.5 py-1 rounded-full border border-emerald-200 dark:border-emerald-800">
                    <span className="w-2 h-2 rounded-full bg-emerald-500 animate-pulse" />
                    Guest Mode
                  </span>
                  <button
                    type="button"
                    onClick={() => openAuth('register')}
                    className="hidden sm:inline-flex items-center px-4 py-2.5 min-h-[40px] text-xs font-extrabold whitespace-nowrap shrink-0 rounded-full border border-slate-300 dark:border-slate-600 text-slate-700 dark:text-slate-200 hover:bg-slate-100 dark:hover:bg-slate-800 transition-all"
                  >
                    Register
                  </button>
                  <button
                    type="button"
                    onClick={() => openAuth('login')}
                    className="px-4 sm:px-5 py-2.5 min-h-[40px] bg-[#F2B544] hover:bg-amber-300 text-[#0f2a43] text-xs font-extrabold whitespace-nowrap shrink-0 rounded-full shadow-2xs transition-all"
                  >
                    Sign In
                  </button>
                </div>
              )}
            </div>
          </div>

        </header>

        {/* Mobile floating bottom nav: outside <header> so backdrop-filter on header cannot trap fixed positioning */}
          <div className="md:hidden fixed bottom-[max(0.75rem,env(safe-area-inset-bottom))] left-3 right-3 z-50 flex items-center justify-around rounded-full glass-bar border border-white/40 dark:border-white/15 px-2 py-2 text-xs font-semibold shadow-xl shadow-[#0f2a43]/25">
            <button
              type="button"
              onClick={() => {
                setActiveTab('calculator');
                setExtractedData(null);
              }}
              className={`flex-1 py-2.5 min-h-[44px] text-center rounded-full flex items-center justify-center gap-1.5 ${
                activeTab === 'calculator'
                  ? 'text-amber-700 dark:text-amber-300 font-bold bg-amber-50 dark:bg-amber-950/50 border border-amber-100 dark:border-amber-900'
                  : 'text-slate-600 dark:text-slate-400'
              }`}
            >
              <Calculator className="w-3.5 h-3.5" />
              <span>Calc</span>
            </button>
            <button
              type="button"
              onClick={() => {
                setActiveTab('dashboard');
                setExtractedData(null);
              }}
              className={`flex-1 py-2.5 min-h-[44px] text-center rounded-full flex items-center justify-center gap-1.5 ${
                activeTab === 'dashboard'
                  ? 'text-amber-700 dark:text-amber-300 font-bold bg-amber-50 dark:bg-amber-950/50 border border-amber-100 dark:border-amber-900'
                  : 'text-slate-600 dark:text-slate-400'
              }`}
            >
              <LayoutDashboard className="w-3.5 h-3.5" />
              <span>History</span>
            </button>
            <button
              type="button"
              onClick={() => setShowGuideModal(true)}
              aria-label="View Grading Guide"
              className="flex-1 py-2.5 min-h-[44px] text-center rounded-full flex items-center justify-center gap-1.5 text-slate-600 dark:text-slate-400 hover:text-amber-600 dark:hover:text-amber-400"
            >
              <BookOpen className="w-3.5 h-3.5" />
              <span>Guide</span>
            </button>
          </div>

        {/* Main Content Area */}
        <main className="flex-1 max-w-7xl w-full mx-auto px-3 sm:px-6 lg:px-8 py-5 sm:py-9 pb-32 md:pb-9 space-y-6 sm:space-y-7 z-10">
          <nav aria-label="Breadcrumb" className="text-xs font-semibold text-slate-500 dark:text-slate-400">
            <ol className="flex flex-wrap items-center gap-1.5">
              <li><button type="button" className="hover:text-amber-700 dark:hover:text-amber-300 min-h-[40px] px-2 -ml-2 rounded-lg" onClick={() => { setActiveTab('calculator'); setExtractedData(null); }}>Home</button></li>
              <li aria-hidden="true">/</li>
              <li aria-current={extractedData ? undefined : 'page'} className={!extractedData ? 'text-slate-900 dark:text-slate-100' : ''}>{activeTab === 'dashboard' ? 'History & Analytics' : 'Calculator'}</li>
              {extractedData && (<><li aria-hidden="true">/</li><li aria-current="page" className="text-slate-900 dark:text-slate-100">Review subjects</li></>)}
            </ol>
          </nav>
          {extractedData && (
            <ol aria-label="Progress" className="glass-card flex items-center gap-2 rounded-2xl px-4 py-3 text-[11px] font-bold">
              {['Upload', 'Review', 'Result'].map((label, i) => (
                <li key={label} className="flex items-center gap-2">
                  <span className={`w-6 h-6 rounded-full flex items-center justify-center ${i === 1 ? 'bg-amber-400 text-[#0f2a43]' : i === 0 ? 'bg-emerald-500 text-white' : 'bg-slate-200 dark:bg-slate-700 text-slate-600 dark:text-slate-300'}`}>{i === 0 ? '✓' : i + 1}</span>
                  <span>{label}</span>
                  {i < 2 && <span aria-hidden="true" className="w-6 sm:w-10 h-px bg-slate-300 dark:bg-slate-600" />}
                </li>
              ))}
            </ol>
          )}
          {/* Extracted Marksheet Review Mode */}
          {extractedData ? (
            <div className="space-y-5 animate-fadeIn">
              {batchQueue.length > 1 && (
                <div className="bg-slate-50 dark:bg-slate-800/70 border border-slate-200/90 dark:border-slate-700 rounded-3xl p-5 space-y-3.5 shadow-2xs">
                  <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-4">
                    <div className="flex items-center gap-3.5">
                      <div className="w-10 h-10 rounded-2xl bg-amber-600 text-white flex items-center justify-center font-bold text-sm shadow-md shadow-amber-600/20 font-mono">
                        {currentBatchIndex + 1}/{batchQueue.length}
                      </div>
                      <div>
                        <h4 className="text-base font-bold text-slate-900 dark:text-slate-100 flex items-center gap-2">
                          Reviewing Marksheet {currentBatchIndex + 1} of {batchQueue.length}
                          <span className="text-xs font-semibold px-2 py-0.5 rounded-md bg-amber-100 dark:bg-amber-900/50 text-amber-700 dark:text-amber-300">
                            Semester {batchQueue[currentBatchIndex]?.semesterNumber || '?'}
                          </span>
                          {batchQueue[currentBatchIndex]?.isSaved && (
                            <span className="inline-flex items-center gap-1 text-[11px] font-bold px-2 py-0.5 rounded-full bg-emerald-50 dark:bg-emerald-950/50 text-emerald-700 dark:text-emerald-300 border border-emerald-200 dark:border-emerald-800">
                              <CheckCircle2 className="w-3 h-3 text-emerald-600 dark:text-emerald-400" /> Saved
                            </span>
                          )}
                        </h4>
                        <p className="text-xs text-slate-500 dark:text-slate-400 mt-0.5">
                          {batchQueue[currentBatchIndex]?.fileName || `Document ${currentBatchIndex + 1}`} •{' '}
                          {batchQueue[currentBatchIndex]?.subjects?.length || 0} subjects extracted •{' '}
                          {batchQueue[currentBatchIndex]?.universityName || 'Anna University'}
                        </p>
                      </div>
                    </div>

                    <div className="flex items-center gap-2 self-stretch sm:self-auto justify-end">
                      <button
                        type="button"
                        disabled={currentBatchIndex === 0}
                        onClick={() => handleNavigateDocument(currentBatchIndex - 1)}
                        className="px-3.5 py-2 text-xs font-semibold text-slate-700 dark:text-slate-300 bg-white dark:bg-slate-900 border border-slate-200 dark:border-slate-700 rounded-xl hover:bg-slate-50 dark:hover:bg-slate-800/70 transition shadow-2xs disabled:opacity-40 disabled:cursor-not-allowed"
                      >
                        ← Previous
                      </button>
                      <button
                        type="button"
                        disabled={currentBatchIndex === batchQueue.length - 1}
                        onClick={() => handleNavigateDocument(currentBatchIndex + 1)}
                        className="px-4 py-2 text-xs font-bold text-amber-700 dark:text-amber-300 bg-amber-100 dark:bg-amber-900/50 hover:bg-amber-200/70 dark:hover:bg-amber-800/60 rounded-xl transition flex items-center gap-1 disabled:opacity-40 disabled:cursor-not-allowed"
                      >
                        Next <ChevronRight className="w-3.5 h-3.5" />
                      </button>
                    </div>
                  </div>

                  {/* Document Switcher Tabs / Pills */}
                  <div className="flex items-center gap-2 pt-1 border-t border-slate-200/70 dark:border-slate-700 overflow-x-auto pb-1">
                    <span className="text-[11px] font-semibold text-slate-400 dark:text-slate-500 uppercase tracking-wider shrink-0 mr-1">
                      Documents:
                    </span>
                    {batchQueue.map((doc, idx) => {
                      const isActive = idx === currentBatchIndex;
                      return (
                        <button
                          key={doc.id || idx}
                          type="button"
                          onClick={() => handleNavigateDocument(idx)}
                          className={`flex items-center gap-2 px-3 py-1.5 rounded-xl text-xs font-semibold transition shrink-0 border ${
                            isActive
                              ? 'bg-white dark:bg-slate-900 text-amber-700 dark:text-amber-300 border-amber-300 dark:border-amber-700 shadow-xs font-bold ring-2 ring-amber-500/10'
                              : 'bg-slate-100/80 dark:bg-slate-800/80 text-slate-600 dark:text-slate-400 border-transparent hover:bg-slate-200/70 dark:hover:bg-slate-700/70'
                          }`}
                        >
                          <FileText className={`w-3.5 h-3.5 ${isActive ? 'text-amber-600 dark:text-amber-400' : 'text-slate-400 dark:text-slate-500'}`} />
                          <span className="truncate max-w-[140px]">
                            {doc.fileName || `Doc ${idx + 1}`} (Sem {doc.semesterNumber || '?'})
                          </span>
                          {doc.isSaved ? (
                            <span className="w-2 h-2 rounded-full bg-emerald-500 shrink-0" title="Saved" />
                          ) : (
                            <span className="w-2 h-2 rounded-full bg-amber-400 shrink-0" title="Pending Review" />
                          )}
                        </button>
                      );
                    })}
                  </div>
                </div>
              )}

              <ReviewCorrection
                key={batchQueue[currentBatchIndex]?.id || extractedData?.id || `doc-${currentBatchIndex}`}
                extractionData={batchQueue[currentBatchIndex] || extractedData}
                isGuest={!currentUser}
                onSaved={handleBatchSaved}
                onCancel={handleBatchCancel}
                onDataChange={handleDocumentUpdate}
              />
            </div>
          ) : (
            <>
              {/* Active Tab Views (Phase 1 layout: Calculator has Marksheet Upload on top, Manual entry directly below) */}
              {activeTab === 'calculator' && (
                <section className="space-y-7 animate-fadeIn">
                  <div className="relative overflow-hidden rounded-[2rem] glass-hero text-[#0f2a43] dark:text-white p-6 sm:p-9 shadow-xl shadow-[#0f2a43]/30 border border-white/15">
                    <div className="absolute -right-10 -top-14 w-48 h-48 rounded-full bg-white/10" />
                    <div className="absolute right-24 -bottom-20 w-40 h-40 rounded-full bg-emerald-300/20" />
                    <div className="relative max-w-2xl space-y-2.5">
                      <span className="inline-flex items-center gap-1.5 text-[11px] font-bold uppercase tracking-widest bg-white/60 dark:bg-white/15 border border-slate-400/50 dark:border-white/25 rounded-full px-3 py-1">
                        <Sparkles className="w-3.5 h-3.5" /> Anna University • R-2025 · R-2021 · R-2017
                      </span>
                      <h1 className="text-2xl sm:text-4xl font-black tracking-tight leading-tight">
                        Your marksheet in.<br /><span className="text-[#b45309] dark:text-[#F2B544]">Your real CGPA out.</span>
                      </h1>
                      <p className="text-sm sm:text-base text-slate-700 dark:text-slate-100 max-w-xl">
                        Upload a photo or PDF, check every subject, and track arrears semester by semester. No sample data — only your records.
                      </p>
                      <ol aria-label="Progress" className="flex items-center gap-2 pt-2 text-[11px] font-bold">
                        {['Upload', 'Review', 'Result'].map((label, i) => (
                          <li key={label} className="flex items-center gap-2">
                            <span className={`w-6 h-6 rounded-full flex items-center justify-center ${i === 0 ? 'bg-amber-400 text-[#0f2a43]' : 'bg-white/70 border border-slate-400/60 text-[#0f2a43] dark:bg-white/15 dark:border-white/30 dark:text-white'}`}>{i + 1}</span>
                            <span>{label}</span>
                            {i < 2 && <span aria-hidden="true" className="w-6 sm:w-10 h-px bg-slate-500/70 dark:bg-white/40" />}
                          </li>
                        ))}
                      </ol>
                    </div>
                  </div>
                  {/* 1. Marksheet Upload Section */}
                  <MarksheetUploader
                    isGuest={!currentUser}
                    onExtractionComplete={(data) => handleBatchComplete([data])}
                    onBatchComplete={handleBatchComplete}
                  />

                  {/* 2. Manual SGPA Calculator Section directly below upload */}
                  <CalculatorWidget
                    onSemesterSaved={() => {
                      // Prompt or inform user
                    }}
                  />
                </section>
              )}

              {/* History & Analytics View */}
              {activeTab === 'dashboard' && (
                <section className="space-y-6 animate-fadeIn">
                  <AcademicDashboard
                    isGuest={!currentUser}
                    onNavigateToCalculator={() => setActiveTab('calculator')}
                  />
                </section>
              )}
            </>
          )}
        </main>

        {/* Modern Minimal Academic Footer */}
        <footer className="glass-bar border-t border-slate-200/90 dark:border-slate-700 py-6 text-center text-xs text-slate-500 dark:text-slate-400 mt-auto z-10">
          <div className="max-w-7xl mx-auto px-4 space-y-1.5">
            <p className="font-semibold text-slate-700 dark:text-slate-300">
              Smart CGPA Academic Platform • Anna University Regulations 2025, 2021 & 2017
            </p>
            <p className="text-[11px] text-slate-400 dark:text-slate-500">
              Deterministic Half-Up GPA Calculation Engine • Multimodal Document OCR
            </p>
          </div>
        </footer>

        {/* Authentication Modal */}
        <AuthModal
          initialMode={authInitialMode}
          isOpen={showAuthModal}
          onClose={() => setShowAuthModal(false)}
          onSuccess={() => {
            setCurrentUser(authService.getUser());
          }}
        />

        {/* Regulation Guide Modal */}
        <RegulationGuideModal
          isOpen={showGuideModal}
          onClose={() => setShowGuideModal(false)}
        />
      </div>
    </>
  );
}

export default App;
