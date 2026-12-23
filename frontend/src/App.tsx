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

      <div className="min-h-screen bg-[radial-gradient(ellipse_at_top,#ccfbf1_0%,#f0fdfa_38%,#f8fafc_72%)] dark:bg-[radial-gradient(ellipse_at_top,#042f2e_0%,#020617_55%)] text-slate-900 dark:text-slate-100 flex flex-col font-sans selection:bg-teal-500 selection:text-white">
        {/* Top Navbar */}
        <header className="sticky top-0 z-40 bg-white/95 dark:bg-slate-900/95 backdrop-blur-md border-b border-slate-200/90 dark:border-slate-700 shadow-2xs transition-all">
          <div className="max-w-7xl mx-auto px-4 sm:px-6 lg:px-8 h-16 sm:h-18 flex items-center justify-between gap-4">
            {/* Logo & Brand Title */}
            <div
              className="flex items-center space-x-3 cursor-pointer"
              onClick={() => {
                setActiveTab('calculator');
                setExtractedData(null);
              }}
            >
              <div className="w-10 h-10 sm:w-11 sm:h-11 rounded-2xl bg-gradient-to-br from-teal-500 to-emerald-600 text-white flex items-center justify-center shadow-lg shadow-teal-600/30 rotate-3 shrink-0">
                <GraduationCap className="w-5 h-5 sm:w-6 sm:h-6" />
              </div>
              <div>
                <div className="flex items-center gap-2">
                  <span className="text-xl sm:text-2xl font-black tracking-tight text-slate-900 dark:text-slate-100">
                    Smart <span className="text-teal-600 dark:text-teal-400">CGPA</span>
                  </span>
                  <span className="hidden sm:inline-flex items-center gap-1 text-[10px] font-bold px-2 py-0.5 rounded-full bg-teal-50 dark:bg-teal-950/50 text-teal-700 dark:text-teal-300 border border-teal-200 dark:border-teal-800">
                    <ShieldCheck className="w-3 h-3 text-teal-600 dark:text-teal-400" /> R-2021 & R-2017
                  </span>
                </div>
                <p className="hidden md:block text-[11px] font-medium text-slate-400 dark:text-slate-500">
                  Anna University Academic Intelligence & CGPA Engine
                </p>
              </div>
            </div>

            {/* Center Navigation Tabs (Phase 1 Simplified: Calculator, History & Analytics) */}
            <nav
              role="navigation"
              aria-label="Main Navigation"
              className="hidden md:flex items-center bg-slate-100 dark:bg-slate-800 p-1 rounded-2xl border border-slate-200 dark:border-slate-700 shadow-inner"
            >
              <button
                type="button"
                onClick={() => {
                  setActiveTab('calculator');
                  setExtractedData(null);
                }}
                className={`px-4 py-2 rounded-xl text-xs font-bold flex items-center gap-2 transition-all ${
                  activeTab === 'calculator'
                    ? 'bg-white dark:bg-slate-900 text-teal-700 dark:text-teal-300 shadow-2xs font-extrabold'
                    : 'text-slate-600 dark:text-slate-400 hover:text-slate-900 dark:hover:text-slate-100'
                }`}
              >
                <Calculator className="w-4 h-4 text-teal-600 dark:text-teal-400" />
                <span>Calculator</span>
              </button>

              <button
                type="button"
                onClick={() => {
                  setActiveTab('dashboard');
                  setExtractedData(null);
                }}
                className={`px-4 py-2 rounded-xl text-xs font-bold flex items-center gap-2 transition-all ${
                  activeTab === 'dashboard'
                    ? 'bg-white dark:bg-slate-900 text-teal-700 dark:text-teal-300 shadow-2xs font-extrabold'
                    : 'text-slate-600 dark:text-slate-400 hover:text-slate-900 dark:hover:text-slate-100'
                }`}
              >
                <LayoutDashboard className="w-4 h-4 text-teal-600 dark:text-teal-400" />
                <span>History & Analytics</span>
              </button>
            </nav>

            {/* Right User Actions & Guide */}
            <div className="flex items-center space-x-2 sm:space-x-3">
              <ThemeToggle />
              {/* Quick Curriculum Regulations Reference Trigger */}
              <button
                type="button"
                onClick={() => setShowGuideModal(true)}
                className="hidden sm:inline-flex items-center gap-1.5 px-3 py-1.5 text-xs font-semibold text-slate-600 dark:text-slate-400 hover:text-teal-600 dark:hover:text-teal-400 bg-slate-100 dark:bg-slate-800 hover:bg-slate-200/70 dark:hover:bg-slate-700/70 rounded-xl transition border border-slate-200/80 dark:border-slate-700"
                title="View Anna University Grading System and Regulations"
              >
                <BookOpen className="w-3.5 h-3.5" />
                <span>Grading Guide</span>
              </button>

              {currentUser ? (
                <div className="flex items-center space-x-2.5">
                  <div className="text-right hidden sm:block">
                    <p className="text-xs font-bold text-slate-800 dark:text-slate-200">{currentUser.fullName}</p>
                    <p className="text-[11px] text-slate-400 dark:text-slate-500 truncate max-w-xs">{currentUser.email}</p>
                  </div>
                  <button
                    type="button"
                    onClick={handleLogout}
                    aria-label="Sign out of account"
                    className="p-2 text-slate-400 dark:text-slate-500 hover:text-rose-600 dark:hover:text-rose-400 rounded-xl hover:bg-rose-50 dark:hover:bg-rose-950/50 transition border border-transparent hover:border-rose-100 dark:hover:border-rose-900"
                    title="Sign Out"
                  >
                    <LogOut className="w-4 h-4" />
                  </button>
                </div>
              ) : (
                <div className="flex items-center space-x-2">
                  <span className="hidden sm:inline-flex items-center gap-1.5 text-xs font-semibold text-emerald-700 dark:text-emerald-300 bg-emerald-50 dark:bg-emerald-950/50 px-2.5 py-1 rounded-full border border-emerald-200 dark:border-emerald-800">
                    <span className="w-2 h-2 rounded-full bg-emerald-500 animate-pulse" />
                    Guest Mode
                  </span>
                  <button
                    type="button"
                    onClick={() => setShowAuthModal(true)}
                    className="px-4 py-2 bg-teal-600 hover:bg-teal-700 text-white text-xs font-bold rounded-xl shadow-2xs transition-all"
                  >
                    Sign In
                  </button>
                </div>
              )}
            </div>
          </div>

          {/* Mobile Sub-Navigation Bar */}
          <div className="md:hidden fixed bottom-3 left-3 right-3 z-50 flex items-center justify-around rounded-3xl border border-teal-200/80 dark:border-teal-900 bg-white/95 dark:bg-slate-900/95 backdrop-blur px-2 py-2 text-xs font-semibold shadow-xl shadow-teal-900/10">
            <button
              type="button"
              onClick={() => {
                setActiveTab('calculator');
                setExtractedData(null);
              }}
              className={`flex-1 py-1.5 text-center rounded-lg flex items-center justify-center gap-1.5 ${
                activeTab === 'calculator'
                  ? 'text-teal-700 dark:text-teal-300 font-bold bg-teal-50 dark:bg-teal-950/50 border border-teal-100 dark:border-teal-900'
                  : 'text-slate-600 dark:text-slate-400'
              }`}
            >
              <Calculator className="w-3.5 h-3.5" />
              <span>Calculator</span>
            </button>
            <button
              type="button"
              onClick={() => {
                setActiveTab('dashboard');
                setExtractedData(null);
              }}
              className={`flex-1 py-1.5 text-center rounded-lg flex items-center justify-center gap-1.5 ${
                activeTab === 'dashboard'
                  ? 'text-teal-700 dark:text-teal-300 font-bold bg-teal-50 dark:bg-teal-950/50 border border-teal-100 dark:border-teal-900'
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
              className="py-1.5 px-3 text-slate-500 dark:text-slate-400 hover:text-teal-600 dark:hover:text-teal-400"
            >
              <BookOpen className="w-4 h-4" />
            </button>
          </div>
        </header>

        {/* Main Content Area */}
        <main className="flex-1 max-w-7xl w-full mx-auto px-4 sm:px-6 lg:px-8 py-6 sm:py-9 pb-24 md:pb-9 space-y-7 z-10">
          {/* Extracted Marksheet Review Mode */}
          {extractedData ? (
            <div className="space-y-5 animate-fadeIn">
              {batchQueue.length > 1 && (
                <div className="bg-slate-50 dark:bg-slate-800/70 border border-slate-200/90 dark:border-slate-700 rounded-3xl p-5 space-y-3.5 shadow-2xs">
                  <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-4">
                    <div className="flex items-center gap-3.5">
                      <div className="w-10 h-10 rounded-2xl bg-teal-600 text-white flex items-center justify-center font-bold text-sm shadow-md shadow-teal-600/20 font-mono">
                        {currentBatchIndex + 1}/{batchQueue.length}
                      </div>
                      <div>
                        <h4 className="text-base font-bold text-slate-900 dark:text-slate-100 flex items-center gap-2">
                          Reviewing Marksheet {currentBatchIndex + 1} of {batchQueue.length}
                          <span className="text-xs font-semibold px-2 py-0.5 rounded-md bg-teal-100 dark:bg-teal-900/50 text-teal-700 dark:text-teal-300">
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
                        className="px-4 py-2 text-xs font-bold text-teal-700 dark:text-teal-300 bg-teal-100 dark:bg-teal-900/50 hover:bg-teal-200/70 dark:hover:bg-teal-800/60 rounded-xl transition flex items-center gap-1 disabled:opacity-40 disabled:cursor-not-allowed"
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
                              ? 'bg-white dark:bg-slate-900 text-teal-700 dark:text-teal-300 border-teal-300 dark:border-teal-700 shadow-xs font-bold ring-2 ring-teal-500/10'
                              : 'bg-slate-100/80 dark:bg-slate-800/80 text-slate-600 dark:text-slate-400 border-transparent hover:bg-slate-200/70 dark:hover:bg-slate-700/70'
                          }`}
                        >
                          <FileText className={`w-3.5 h-3.5 ${isActive ? 'text-teal-600 dark:text-teal-400' : 'text-slate-400 dark:text-slate-500'}`} />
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
                  <div className="relative overflow-hidden rounded-[2rem] bg-gradient-to-br from-teal-700 via-teal-600 to-emerald-500 text-white p-6 sm:p-9 shadow-xl shadow-teal-700/20">
                    <div className="absolute -right-10 -top-14 w-48 h-48 rounded-full bg-white/10" />
                    <div className="absolute right-24 -bottom-20 w-40 h-40 rounded-full bg-emerald-300/20" />
                    <div className="relative max-w-2xl space-y-2.5">
                      <span className="inline-flex items-center gap-1.5 text-[11px] font-bold uppercase tracking-widest bg-white/15 border border-white/25 rounded-full px-3 py-1">
                        <Sparkles className="w-3.5 h-3.5" /> Anna University • R-2021 & R-2017
                      </span>
                      <h1 className="text-2xl sm:text-4xl font-black tracking-tight leading-tight">
                        Your marksheet in.<br />Your real CGPA out.
                      </h1>
                      <p className="text-sm sm:text-base text-teal-50/90 max-w-xl">
                        Upload a photo or PDF, check every subject, and track arrears semester by semester. No sample data — only your records.
                      </p>
                      <div className="flex flex-wrap gap-2 pt-1 text-[11px] font-bold">
                        <span className="bg-white text-teal-800 rounded-full px-3 py-1.5">1 · Upload</span>
                        <span className="bg-white/15 border border-white/25 rounded-full px-3 py-1.5">2 · Review subjects</span>
                        <span className="bg-white/15 border border-white/25 rounded-full px-3 py-1.5">3 · Save & track</span>
                      </div>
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
        <footer className="bg-white dark:bg-slate-900 border-t border-slate-200/90 dark:border-slate-700 py-6 text-center text-xs text-slate-500 dark:text-slate-400 mt-auto z-10">
          <div className="max-w-7xl mx-auto px-4 space-y-1.5">
            <p className="font-semibold text-slate-700 dark:text-slate-300">
              Smart CGPA Academic Platform • Anna University Regulations 2021 & 2017
            </p>
            <p className="text-[11px] text-slate-400 dark:text-slate-500">
              Deterministic Half-Up GPA Calculation Engine • Multimodal Document OCR • Rule D-21 Verified
            </p>
          </div>
        </footer>

        {/* Authentication Modal */}
        <AuthModal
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
