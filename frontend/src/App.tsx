import { useState, useEffect } from 'react';
import { authService } from './services/authService';
import { AuthModal } from './components/AuthModal';
import { CalculatorWidget } from './components/CalculatorWidget';
import { MarksheetUploader } from './components/marksheet/MarksheetUploader';
import { ReviewCorrection } from './components/marksheet/ReviewCorrection';
import { AcademicDashboard } from './components/dashboard/AcademicDashboard';
import { SplashScreen } from './components/common/SplashScreen';
import { RegulationGuideModal } from './components/common/RegulationGuideModal';
import {
  GraduationCap,
  LogOut,
  Calculator,
  LayoutDashboard,
  ShieldCheck,
  ChevronRight,
  BookOpen,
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
      setBatchQueue(results);
      setCurrentBatchIndex(0);
      setExtractedData(results[0]);
    }
  };

  const handleBatchSaved = () => {
    if (currentBatchIndex < batchQueue.length - 1) {
      const nextIndex = currentBatchIndex + 1;
      setCurrentBatchIndex(nextIndex);
      setExtractedData(batchQueue[nextIndex]);
    } else {
      setBatchQueue([]);
      setCurrentBatchIndex(0);
      setExtractedData(null);
      setActiveTab('dashboard');
    }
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

      <div className="min-h-screen bg-slate-50 text-slate-900 flex flex-col font-sans selection:bg-indigo-500 selection:text-white">
        {/* Top Navbar */}
        <header className="sticky top-0 z-40 bg-white/95 backdrop-blur-md border-b border-slate-200/90 shadow-2xs transition-all">
          <div className="max-w-7xl mx-auto px-4 sm:px-6 lg:px-8 h-16 sm:h-18 flex items-center justify-between gap-4">
            {/* Logo & Brand Title */}
            <div
              className="flex items-center space-x-3 cursor-pointer"
              onClick={() => {
                setActiveTab('calculator');
                setExtractedData(null);
              }}
            >
              <div className="w-10 h-10 sm:w-11 sm:h-11 rounded-2xl bg-indigo-600 text-white flex items-center justify-center shadow-md shadow-indigo-600/20 shrink-0">
                <GraduationCap className="w-5 h-5 sm:w-6 sm:h-6" />
              </div>
              <div>
                <div className="flex items-center gap-2">
                  <span className="text-xl sm:text-2xl font-black tracking-tight text-slate-900">
                    Smart <span className="text-indigo-600">CGPA</span>
                  </span>
                  <span className="hidden sm:inline-flex items-center gap-1 text-[10px] font-bold px-2 py-0.5 rounded-full bg-indigo-50 text-indigo-700 border border-indigo-200">
                    <ShieldCheck className="w-3 h-3 text-indigo-600" /> R-2021 & R-2017
                  </span>
                </div>
                <p className="hidden md:block text-[11px] font-medium text-slate-400">
                  Anna University Academic Intelligence & CGPA Engine
                </p>
              </div>
            </div>

            {/* Center Navigation Tabs (Phase 1 Simplified: Calculator, History & Analytics) */}
            <nav
              role="navigation"
              aria-label="Main Navigation"
              className="hidden md:flex items-center bg-slate-100 p-1 rounded-2xl border border-slate-200 shadow-inner"
            >
              <button
                type="button"
                onClick={() => {
                  setActiveTab('calculator');
                  setExtractedData(null);
                }}
                className={`px-4 py-2 rounded-xl text-xs font-bold flex items-center gap-2 transition-all ${
                  activeTab === 'calculator'
                    ? 'bg-white text-indigo-700 shadow-2xs font-extrabold'
                    : 'text-slate-600 hover:text-slate-900'
                }`}
              >
                <Calculator className="w-4 h-4 text-indigo-600" />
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
                    ? 'bg-white text-indigo-700 shadow-2xs font-extrabold'
                    : 'text-slate-600 hover:text-slate-900'
                }`}
              >
                <LayoutDashboard className="w-4 h-4 text-indigo-600" />
                <span>History & Analytics</span>
              </button>
            </nav>

            {/* Right User Actions & Guide */}
            <div className="flex items-center space-x-2 sm:space-x-3">
              {/* Quick Curriculum Regulations Reference Trigger */}
              <button
                type="button"
                onClick={() => setShowGuideModal(true)}
                className="hidden sm:inline-flex items-center gap-1.5 px-3 py-1.5 text-xs font-semibold text-slate-600 hover:text-indigo-600 bg-slate-100 hover:bg-slate-200/70 rounded-xl transition border border-slate-200/80"
                title="View Anna University Grading System and Regulations"
              >
                <BookOpen className="w-3.5 h-3.5" />
                <span>Grading Guide</span>
              </button>

              {currentUser ? (
                <div className="flex items-center space-x-2.5">
                  <div className="text-right hidden sm:block">
                    <p className="text-xs font-bold text-slate-800">{currentUser.fullName}</p>
                    <p className="text-[11px] text-slate-400 truncate max-w-xs">{currentUser.email}</p>
                  </div>
                  <button
                    type="button"
                    onClick={handleLogout}
                    aria-label="Sign out of account"
                    className="p-2 text-slate-400 hover:text-rose-600 rounded-xl hover:bg-rose-50 transition border border-transparent hover:border-rose-100"
                    title="Sign Out"
                  >
                    <LogOut className="w-4 h-4" />
                  </button>
                </div>
              ) : (
                <div className="flex items-center space-x-2">
                  <span className="hidden sm:inline-flex items-center gap-1.5 text-xs font-semibold text-emerald-700 bg-emerald-50 px-2.5 py-1 rounded-full border border-emerald-200">
                    <span className="w-2 h-2 rounded-full bg-emerald-500 animate-pulse" />
                    Guest Mode
                  </span>
                  <button
                    type="button"
                    onClick={() => setShowAuthModal(true)}
                    className="px-4 py-2 bg-indigo-600 hover:bg-indigo-700 text-white text-xs font-bold rounded-xl shadow-2xs transition-all"
                  >
                    Sign In
                  </button>
                </div>
              )}
            </div>
          </div>

          {/* Mobile Sub-Navigation Bar */}
          <div className="md:hidden flex items-center justify-around border-t border-slate-200/80 bg-white px-2 py-1.5 text-xs font-semibold">
            <button
              type="button"
              onClick={() => {
                setActiveTab('calculator');
                setExtractedData(null);
              }}
              className={`flex-1 py-1.5 text-center rounded-lg flex items-center justify-center gap-1.5 ${
                activeTab === 'calculator'
                  ? 'text-indigo-700 font-bold bg-indigo-50 border border-indigo-100'
                  : 'text-slate-600'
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
                  ? 'text-indigo-700 font-bold bg-indigo-50 border border-indigo-100'
                  : 'text-slate-600'
              }`}
            >
              <LayoutDashboard className="w-3.5 h-3.5" />
              <span>History</span>
            </button>
            <button
              type="button"
              onClick={() => setShowGuideModal(true)}
              aria-label="View Grading Guide"
              className="py-1.5 px-3 text-slate-500 hover:text-indigo-600"
            >
              <BookOpen className="w-4 h-4" />
            </button>
          </div>
        </header>

        {/* Main Content Area */}
        <main className="flex-1 max-w-7xl w-full mx-auto px-4 sm:px-6 lg:px-8 py-7 sm:py-9 space-y-7 z-10">
          {/* Extracted Marksheet Review Mode */}
          {extractedData ? (
            <div className="space-y-5 animate-fadeIn">
              {batchQueue.length > 1 && (
                <div className="bg-slate-50 border border-slate-200/90 rounded-3xl p-5 flex flex-col sm:flex-row items-center justify-between gap-4 shadow-2xs">
                  <div className="flex items-center gap-3.5">
                    <div className="w-10 h-10 rounded-2xl bg-indigo-600 text-white flex items-center justify-center font-bold text-sm shadow-md shadow-indigo-600/20 font-mono">
                      {currentBatchIndex + 1}/{batchQueue.length}
                    </div>
                    <div>
                      <h4 className="text-base font-bold text-slate-900 flex items-center gap-2">
                        Reviewing Marksheet {currentBatchIndex + 1} of {batchQueue.length}
                        <span className="text-xs font-semibold px-2 py-0.5 rounded-md bg-indigo-100 text-indigo-700">
                          Semester {extractedData?.semesterNumber || '?'}
                        </span>
                      </h4>
                      <p className="text-xs text-slate-500 mt-0.5">
                        {extractedData?.subjects?.length || 0} subjects extracted • {extractedData?.universityName || 'Anna University'}
                      </p>
                    </div>
                  </div>

                  <div className="flex items-center gap-2 self-stretch sm:self-auto justify-end">
                    {currentBatchIndex > 0 && (
                      <button
                        type="button"
                        onClick={() => {
                          const prevIndex = currentBatchIndex - 1;
                          setCurrentBatchIndex(prevIndex);
                          setExtractedData(batchQueue[prevIndex]);
                        }}
                        className="px-3.5 py-2 text-xs font-semibold text-slate-700 bg-white border border-slate-200 rounded-xl hover:bg-slate-50 transition shadow-2xs"
                      >
                        ← Previous
                      </button>
                    )}
                    {currentBatchIndex < batchQueue.length - 1 && (
                      <button
                        type="button"
                        onClick={() => {
                          const nextIndex = currentBatchIndex + 1;
                          setCurrentBatchIndex(nextIndex);
                          setExtractedData(batchQueue[nextIndex]);
                        }}
                        className="px-4 py-2 text-xs font-bold text-indigo-700 bg-indigo-100 hover:bg-indigo-200/70 rounded-xl transition flex items-center gap-1"
                      >
                        Skip to Next <ChevronRight className="w-3.5 h-3.5" />
                      </button>
                    )}
                  </div>
                </div>
              )}

              <ReviewCorrection
                extractionData={extractedData}
                isGuest={!currentUser}
                onSaved={handleBatchSaved}
                onCancel={handleBatchCancel}
              />
            </div>
          ) : (
            <>
              {/* Active Tab Views (Phase 1 layout: Calculator has Marksheet Upload on top, Manual entry directly below) */}
              {activeTab === 'calculator' && (
                <section className="space-y-7 animate-fadeIn">
                  {/* 1. Marksheet Upload Section */}
                  <MarksheetUploader
                    isGuest={!currentUser}
                    onExtractionComplete={(data) => setExtractedData(data)}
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
        <footer className="bg-white border-t border-slate-200/90 py-6 text-center text-xs text-slate-500 mt-auto z-10">
          <div className="max-w-7xl mx-auto px-4 space-y-1.5">
            <p className="font-semibold text-slate-700">
              Smart CGPA Academic Platform • Anna University Regulations 2021 & 2017
            </p>
            <p className="text-[11px] text-slate-400">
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
