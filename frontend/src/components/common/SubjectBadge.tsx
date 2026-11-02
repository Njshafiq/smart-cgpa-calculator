import React from 'react';

interface SubjectBadgeProps {
  subjectCode: string;
  subjectName: string;
  className?: string;
}

export const SubjectBadge: React.FC<SubjectBadgeProps> = ({ subjectCode, subjectName, className = '' }) => {
  const code = (subjectCode || 'CODE').trim().toUpperCase();
  const name = (subjectName || 'Subject Name').trim();

  return (
    <span className={`inline-flex items-center gap-1.5 px-2.5 py-1 rounded-md text-xs font-medium bg-slate-100 text-slate-800 border border-slate-200/70 shadow-sm ${className}`}>
      <span className="font-mono font-bold text-indigo-700">{code}</span>
      <span className="text-slate-400">—</span>
      <span className="truncate max-w-[220px]" title={name}>{name}</span>
    </span>
  );
};

