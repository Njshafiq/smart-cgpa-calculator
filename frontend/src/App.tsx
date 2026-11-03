import { useState, useEffect } from 'react';
import { authService } from './services/authService';
import { AuthModal } from './components/AuthModal';
import { CalculatorWidget } from './components/CalculatorWidget';
import { MarksheetUploader } from './components/marksheet/MarksheetUploader';
import { ReviewCorrection } from './components/marksheet/ReviewCorrection';
import { AcademicDashboard } from './components/dashboard/AcademicDashboard';
import {
  GraduationCap,
  LogOut,
  FileText,
  Calculator,
  LayoutDashboard,
  ShieldCheck,
  ChevronRight,
} from 'lucide-react';

export function App() {
  const [currentUser, setCurrentUser] = useState<any>(null);
  const [showAuthModal, setShowAuthModal] = useState(false);
  const [activeTab, setActiveTab] = useState<'calculator' | 'upload' | 'dashboard'>('calculator');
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
    <div className="min-h-screen bg-slate-50/70 text-slate-900 flex flex-col font-sans relative overflow-x-hidden selection:bg-indigo-500 selection:text-white">
      {/* Subtle Ambient Glows */}
      <div className="ambient-glow bg-indigo-200/50 -top-24 -right-24 w-96 h-96" />
      <div className="ambient-glow bg-blue-100/60 top-1/3 -left-20 w-80 h-80" />
      <div className="ambient-glow bg-violet-100/40 bottom-10 right-10 w-80 h-80" />

      {/* Top Navbar */}
      <header className="sticky top-0 z-40 bg-white/85 backdrop-blur-xl border-b border-slate-200/80 shadow-xs transition-all">
        <div className="max-w-7xl mx-auto px-4 sm:px-6 lg:px-8 h-18 flex items-center justify-between gap-4">
          {/* Logo & Brand Title */}
          <div className="flex items-center space-x-3.5">
            <div className="w-11 h-11 rounded-2xl bg-gradient-to-tr from-indigo-600 via-indigo-500 to-violet-600 text-white flex items-center justify-center shadow-md shadow-indigo-500/25 ring-4 ring-indigo-50 shrink-0">
              <GraduationCap className="w-6 h-6" />
            </div>
            <div>
              <div className="flex items-center gap-2">
                <span className="text-xl sm:text-2xl font-black tracking-tight text-slate-900">
                  Smart <span className="bg-gradient-to-r from-indigo-600 to-violet-600 bg-clip-text text-transparent">CGPA</span>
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

          {/* Center Navigation Tabs (Segmented Control) */}
          <nav className="hidden md:flex items-center bg-slate-100/90 p-1 rounded-2xl border border-slate-200/60 shadow-inner">
            <button
              onClick={() => {
                setActiveTab('calculator');
                setExtractedData(null);
              }}
              className={`px-4 py-2 rounded-xl text-xs font-bold flex items-center gap-2 transition-all ${
                activeTab === 'calculator'
                  ? 'bg-white text-indigo-700 shadow-xs'
                  : 'text-slate-600 hover:text-slate-900'
              }`}
            >
              <Calculator className="w-4 h-4 text-indigo-600" />
              <span>Calculator</span>
            </button>

            <button
              onClick={() => setActiveTab('upload')}
              className={`px-4 py-2 rounded-xl text-xs font-bold flex items-center gap-2 transition-all ${
                activeTab === 'upload'
                  ? 'bg-white text-indigo-700 shadow-xs'
                  : 'text-slate-600 hover:text-slate-900'
              }`}
            >
              <FileText className="w-4 h-4 text-indigo-600" />
              <span>Import Marksheets</span>
              <span className="text-[10px] bg-indigo-50 text-indigo-700 px-1.5 py-0.2 rounded-md font-extrabold border border-indigo-200/60">
                AI
              </span>
            </button>

            <button
              onClick={() => {
                setActiveTab('dashboard');
                setExtractedData(null);
              }}
              className={`px-4 py-2 rounded-xl text-xs font-bold flex items-center gap-2 transition-all ${
                activeTab === 'dashboard'
                  ? 'bg-white text-indigo-700 shadow-xs'
                  : 'text-slate-600 hover:text-slate-900'
              }`}
            >
              <LayoutDashboard className="w-4 h-4 text-indigo-600" />
              <span>History & Analytics</span>
            </button>
          </nav>

          {/* Right User Actions */}
          <div className="flex items-center space-x-3">
            {currentUser ? (
              <div className="flex items-center space-x-3">
                <div className="text-right hidden sm:block">
                  <p className="text-xs font-bold text-slate-800">{currentUser.fullName}</p>
                  <p className="text-[11px] text-slate-400 truncate max-w-xs">{currentUser.email}</p>
                </div>
                <button
                  onClick={handleLogout}
                  className="p-2 text-slate-400 hover:text-rose-600 rounded-xl hover:bg-rose-50 transition border border-transparent hover:border-rose-100"
                  title="Sign Out"
                >
                  <LogOut className="w-4 h-4" />
                </button>
              </div>
            ) : (
              <div className="flex items-center space-x-2.5">
                <span className="hidden sm:inline-flex items-center gap-1.5 text-xs font-semibold text-emerald-700 bg-emerald-50 px-3 py-1.5 rounded-full border border-emerald-200/80">
                  <span className="w-2 h-2 rounded-full bg-emerald-500 animate-pulse" />
                  Guest Ready
                </span>
                <button
                  onClick={() => setShowAuthModal(true)}
                  className="px-4 py-2 bg-gradient-to-r from-indigo-600 to-indigo-700 hover:from-indigo-700 hover:to-indigo-800 text-white text-xs font-bold rounded-xl shadow-xs hover:shadow-indigo-200 transition-all"
                >
                  Sign In
                </button>
              </div>
            )}
          </div>
        </div>

        {/* Mobile Sub-Navigation Bar */}
        <div className="md:hidden flex items-center justify-around border-t border-slate-100 bg-white px-2 py-2 text-xs font-semibold">
          <button
            onClick={() => {
              setActiveTab('calculator');
              setExtractedData(null);
            }}
            className={`flex-1 py-1.5 text-center rounded-lg ${
              activeTab === 'calculator' ? 'text-indigo-600 font-bold bg-indigo-50' : 'text-slate-500'
            }`}
          >
            Calculator
          </button>
          <button
            onClick={() => setActiveTab('upload')}
            className={`flex-1 py-1.5 text-center rounded-lg ${
              activeTab === 'upload' ? 'text-indigo-600 font-bold bg-indigo-50' : 'text-slate-500'
            }`}
          >
            Import
          </button>
          <button
            onClick={() => {
              setActiveTab('dashboard');
              setExtractedData(null);
            }}
            className={`flex-1 py-1.5 text-center rounded-lg ${
              activeTab === 'dashboard' ? 'text-indigo-600 font-bold bg-indigo-50' : 'text-slate-500'
            }`}
          >
            Dashboard
          </button>
        </div>
      </header>

      {/* Main Content Area */}
      <main className="flex-1 max-w-7xl w-full mx-auto px-4 sm:px-6 lg:px-8 py-8 sm:py-10 space-y-8 z-10">
        {/* Extracted Marksheet Review Mode */}
        {extractedData ? (
          <div className="space-y-6">
            {batchQueue.length > 1 && (
              <div className="bg-gradient-to-r from-indigo-50 via-white to-violet-50 border border-indigo-200/80 rounded-3xl p-5 flex flex-col sm:flex-row items-center justify-between gap-4 shadow-xs">
                <div className="flex items-center gap-3.5">
                  <div className="w-10 h-10 rounded-2xl bg-indigo-600 text-white flex items-center justify-center font-bold text-sm shadow-md shadow-indigo-500/20">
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
                      className="px-3.5 py-2 text-xs font-semibold text-slate-700 bg-white border border-slate-200 rounded-xl hover:bg-slate-50 transition shadow-xs"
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
                      className="px-4 py-2 text-xs font-bold text-indigo-700 bg-indigo-100/70 hover:bg-indigo-200/70 rounded-xl transition flex items-center gap-1"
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
            {/* Active Tab Views */}
            {activeTab === 'calculator' && (
              <section className="space-y-6 animate-fadeIn">
                <MarksheetUploader
                  isGuest={!currentUser}
                  onExtractionComplete={(data) => setExtractedData(data)}
                  onBatchComplete={handleBatchComplete}
                />
                <div className="pt-2">
                  <CalculatorWidget />
                </div>
              </section>
            )}

            {activeTab === 'upload' && (
              <section className="max-w-3xl mx-auto space-y-6 animate-fadeIn">
                <MarksheetUploader
                  isGuest={!currentUser}
                  onExtractionComplete={(data) => setExtractedData(data)}
                  onBatchComplete={handleBatchComplete}
                />
              </section>
            )}

            {activeTab === 'dashboard' && (
              <section className="space-y-6 animate-fadeIn">
                <AcademicDashboard isGuest={!currentUser} />
              </section>
            )}
          </>
        )}
      </main>

      {/* Modern Footer */}
      <footer className="bg-white/80 backdrop-blur-md border-t border-slate-200/80 py-8 text-center text-xs text-slate-400 mt-auto z-10">
        <div className="max-w-7xl mx-auto px-4 space-y-2">
          <p className="font-semibold text-slate-600">
            Smart CGPA Academic Platform • Verified for Anna University Regulations 2021 & 2017
          </p>
          <p className="text-[11px] text-slate-400">
            Engineered with Deterministic Java GPA Calculation • Multimodal AI Vision • Rule D-21 Verified
          </p>
        </div>
      </footer>

      <AuthModal
        isOpen={showAuthModal}
        onClose={() => setShowAuthModal(false)}
        onSuccess={() => {
          setCurrentUser(authService.getUser());
        }}
      />
    </div>
  );
}
export default App;
