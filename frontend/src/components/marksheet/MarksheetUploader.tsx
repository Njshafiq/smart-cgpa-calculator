import React, { useState } from 'react';
import { UploadCloud, AlertCircle, Loader2 } from 'lucide-react';
import { authService } from '../../services/authService';

interface MarksheetUploaderProps {
  onExtractionComplete: (data: any) => void;
  isGuest?: boolean;
}

export const MarksheetUploader: React.FC<MarksheetUploaderProps> = ({ onExtractionComplete, isGuest = false }) => {
  const [isDragging, setIsDragging] = useState(false);
  const [, setFile] = useState<File | null>(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const handleDrag = (e: React.DragEvent) => {
    e.preventDefault();
    e.stopPropagation();
    if (e.type === 'dragenter' || e.type === 'dragover') {
      setIsDragging(true);
    } else if (e.type === 'dragleave') {
      setIsDragging(false);
    }
  };

  const handleDrop = (e: React.DragEvent) => {
    e.preventDefault();
    e.stopPropagation();
    setIsDragging(false);
    if (e.dataTransfer.files && e.dataTransfer.files[0]) {
      validateAndProcess(e.dataTransfer.files[0]);
    }
  };

  const handleFileInput = (e: React.ChangeEvent<HTMLInputElement>) => {
    if (e.target.files && e.target.files[0]) {
      validateAndProcess(e.target.files[0]);
    }
  };

  const validateAndProcess = async (selected: File) => {
    setError(null);
    if (selected.size > 10 * 1024 * 1024) {
      setError('File exceeds 10MB limit. Please upload a smaller marksheet.');
      return;
    }
    const validTypes = ['application/pdf', 'image/png', 'image/jpeg', 'image/jpg'];
    if (!validTypes.includes(selected.type)) {
      setError('Unsupported format. Please upload PDF, PNG, or JPEG marksheets.');
      return;
    }

    setFile(selected);
    setLoading(true);

    try {
      const formData = new FormData();
      formData.append('file', selected);

      const token = authService.getToken();
      const isActuallyGuest = isGuest || !token;
      let endpoint = isActuallyGuest ? '/api/marksheet/parse-guest' : '/api/marksheet/upload';
      const headers: Record<string, string> = {};
      if (token && !isActuallyGuest) {
        headers['Authorization'] = `Bearer ${token}`;
      }

      let res = await fetch(endpoint, {
        method: 'POST',
        headers,
        body: formData,
      });

      // If authenticated upload returned 401 or 403 (token expired or unauthorized),
      // seamlessly retry via guest parsing so extraction is never blocked!
      if (!res.ok && (res.status === 401 || res.status === 403) && !isActuallyGuest) {
        authService.clearSession();
        res = await fetch('/api/marksheet/parse-guest', {
          method: 'POST',
          body: formData,
        });
      }

      if (!res.ok) {
        const err = await res.json().catch(() => ({}));
        throw new Error(err.message || 'Failed to extract marksheet');
      }

      const data = await res.json();
      if (!data.isAcademicDocument && (!data.subjects || data.subjects.length === 0)) {
        setError(
          'Uploaded document does not appear to be an academic marksheet or grade sheet. No subject courses or grades were found (Detected: Register No: ' +
            (data.registerNumber || 'None') +
            '). Please upload a valid semester marksheet, grade card, or examination record from any university.'
        );
        return;
      }
      onExtractionComplete({
        ...data,
        subjects: data.subjects || [],
        uploadedFile: selected,
        fileUrl: URL.createObjectURL(selected),
        fileType: selected.type,
      });
    } catch (err: any) {
      setError(err.message || 'Error uploading file');
    } finally {
      setLoading(false);
    }
  };

  return (
    <div className="bg-white rounded-2xl border border-slate-200 p-6 shadow-sm space-y-4">
      <div className="flex items-center justify-between">
        <div>
          <h3 className="font-bold text-slate-800 text-lg">Upload Semester Marksheet</h3>
          <p className="text-xs text-slate-500">
            Accepts PDF marksheets, scanned images, and phone camera photos up to 10MB.
          </p>
        </div>
        <span className="text-xs font-semibold px-2.5 py-1 rounded bg-indigo-50 text-indigo-700 border border-indigo-200">
          Rule D-21 Verified
        </span>
      </div>

      {error && (
        <div className="p-3 text-sm text-red-700 bg-red-50 rounded-xl border border-red-200 flex items-center gap-2">
          <AlertCircle className="w-4 h-4 shrink-0 text-red-600" />
          <span>{error}</span>
        </div>
      )}

      <div
        onDragEnter={handleDrag}
        onDragLeave={handleDrag}
        onDragOver={handleDrag}
        onDrop={handleDrop}
        className={`border-2 border-dashed rounded-xl p-8 text-center transition-all cursor-pointer ${
          isDragging
            ? 'border-indigo-600 bg-indigo-50/50'
            : 'border-slate-300 hover:border-indigo-400 bg-slate-50/50'
        }`}
      >
        <input
          type="file"
          id="marksheet-input"
          accept=".pdf,image/png,image/jpeg"
          onChange={handleFileInput}
          className="hidden"
          disabled={loading}
        />
        <label htmlFor="marksheet-input" className="cursor-pointer space-y-3 block">
          <div className="w-12 h-12 rounded-full bg-indigo-100 text-indigo-600 flex items-center justify-center mx-auto">
            {loading ? (
              <Loader2 className="w-6 h-6 animate-spin" />
            ) : (
              <UploadCloud className="w-6 h-6" />
            )}
          </div>
          <div>
            <span className="text-sm font-semibold text-indigo-600 hover:underline">
              {loading ? 'Analyzing document...' : 'Click to browse'}
            </span>
            <span className="text-sm text-slate-500"> or drag and drop marksheet here</span>
          </div>
          <p className="text-xs text-slate-400">PDF, PNG, JPG up to 10MB</p>
        </label>
      </div>
    </div>
  );
};
