import { useState, useEffect } from 'react';
import { authService } from './services/authService';
import { AuthModal } from './components/AuthModal';
import { CalculatorWidget } from './components/CalculatorWidget';
import { MarksheetUploader } from './components/marksheet/MarksheetUploader';
import { ReviewCorrection } from './components/marksheet/ReviewCorrection';
import { AcademicDashboard } from './components/dashboard/AcademicDashboard';
import { GraduationCap, LogOut, FileText, Calculator, LayoutDashboard } from 'lucide-react';

export function App() {
  const [currentUser, setCurrentUser] = useState<any>(null);
  const [showAuthModal, setShowAuthModal] = useState(false);
  const [activeTab, setActiveTab] = useState<'calculator' | 'upload' | 'dashboard'>('calculator');
  const [extractedData, setExtractedData] = useState<any | null>(null);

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

  return (
    <div className="min-h-screen bg-slate-50 flex flex-col font-sans">
      {/* Top Navbar */}
      <header className="bg-white border-b border-slate-200 sticky top-0 z-30">
        <div className="max-w-7xl mx-auto px-4 sm:px-6 lg:px-8 h-16 flex items-center justify-between">
          <div className="flex items-center space-x-3">
            <div className="bg-indigo-600 text-white p-2 rounded-xl shadow-sm">
              <GraduationCap className="w-6 h-6" />
            </div>
            <div>
              <span className="text-xl font-bold tracking-tight text-slate-900">Smart CGPA</span>
              <span className="ml-2 text-xs font-semibold px-2 py-0.5 rounded bg-indigo-50 text-indigo-700 border border-indigo-200">
                Anna Univ R-2021 & R-2017
              </span>
            </div>
          </div>

          {/* Navigation Tabs */}
          <nav className="hidden md:flex items-center space-x-1 bg-slate-100 p-1 rounded-xl">
            <button
              onClick={() => { setActiveTab('calculator'); setExtractedData(null); }}
              className={`px-3 py-1.5 rounded-lg text-xs font-bold flex items-center gap-1.5 transition ${
                activeTab === 'calculator' ? 'bg-white text-indigo-600 shadow-sm' : 'text-slate-600 hover:text-slate-900'
              }`}
            >
              <Calculator className="w-3.5 h-3.5" /> Calculator
            </button>
            <button
              onClick={() => setActiveTab('upload')}
              className={`px-3 py-1.5 rounded-lg text-xs font-bold flex items-center gap-1.5 transition ${
                activeTab === 'upload' ? 'bg-white text-indigo-600 shadow-sm' : 'text-slate-600 hover:text-slate-900'
              }`}
            >
              <FileText className="w-3.5 h-3.5" /> Import Marksheet
            </button>
            <button
              onClick={() => { setActiveTab('dashboard'); setExtractedData(null); }}
              className={`px-3 py-1.5 rounded-lg text-xs font-bold flex items-center gap-1.5 transition ${
                activeTab === 'dashboard' ? 'bg-white text-indigo-600 shadow-sm' : 'text-slate-600 hover:text-slate-900'
              }`}
            >
              <LayoutDashboard className="w-3.5 h-3.5" /> Dashboard & History
            </button>
          </nav>

          <div className="flex items-center space-x-4">
            {currentUser ? (
              <div className="flex items-center space-x-3">
                <div className="text-right">
                  <p className="text-sm font-semibold text-slate-800">{currentUser.fullName}</p>
                  <p className="text-xs text-slate-500">{currentUser.email}</p>
                </div>
                <button
                  onClick={handleLogout}
                  className="p-2 text-slate-500 hover:text-red-600 rounded-lg hover:bg-slate-100 transition"
                  title="Sign Out"
                >
                  <LogOut className="w-5 h-5" />
                </button>
              </div>
            ) : (
              <div className="flex items-center space-x-3">
                <span className="text-xs font-medium text-emerald-700 bg-emerald-50 px-2.5 py-1 rounded-full border border-emerald-200 flex items-center gap-1">
                  <span className="w-1.5 h-1.5 rounded-full bg-emerald-500 animate-pulse"></span>
                  Guest Mode Ready
                </span>
                <button
                  onClick={() => setShowAuthModal(true)}
                  className="px-4 py-2 bg-indigo-600 hover:bg-indigo-700 text-white text-sm font-medium rounded-lg shadow-sm transition"
                >
                  Sign In / Register
                </button>
              </div>
            )}
          </div>
        </div>
      </header>

      {/* Main Content Area */}
      <main className="flex-1 max-w-7xl w-full mx-auto px-4 sm:px-6 lg:px-8 py-8 space-y-8">
        {/* Extracted Marksheet Review Mode */}
        {extractedData ? (
          <ReviewCorrection
            extractionData={extractedData}
            isGuest={!currentUser}
            onSaved={() => {
              setExtractedData(null);
              setActiveTab('dashboard');
            }}
            onCancel={() => setExtractedData(null)}
          />
        ) : (
          <>
            {activeTab === 'calculator' && (
              <section className="space-y-6">
                <CalculatorWidget />
              </section>
            )}

            {activeTab === 'upload' && (
              <section className="max-w-2xl mx-auto space-y-6">
                <MarksheetUploader
                  isGuest={!currentUser}
                  onExtractionComplete={(data) => setExtractedData(data)}
                />
              </section>
            )}

            {activeTab === 'dashboard' && (
              <section className="space-y-6">
                <AcademicDashboard isGuest={!currentUser} />
              </section>
            )}
          </>
        )}
      </main>

      <footer className="bg-white border-t border-slate-200 py-6 text-center text-xs text-slate-500">
        Smart CGPA Academic Platform • Verified for Anna University Regulations 2021 & 2017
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
