import React from 'react';

interface SubjectBadgeProps {
  subjectCode: string;
  subjectName: string;
  className?: string;
}

export const SubjectBadge: React.FC<SubjectBadgeProps> = ({
  subjectCode,
  subjectName,
  className = '',
}) => {
  const code = (subjectCode || 'CODE').trim().toUpperCase();
  const name = (subjectName || 'Subject Name').trim();

  return (
    <div className={`inline-flex items-center gap-2 text-xs ${className}`}>
      <span className="font-mono font-bold text-indigo-700 dark:text-indigo-300 bg-indigo-50/90 dark:bg-indigo-950/50 px-2.5 py-1 rounded-lg border border-indigo-200/70 dark:border-indigo-800 shadow-2xs tracking-tight shrink-0">
        {code}
      </span>
      <span className="text-slate-300 dark:text-slate-600 font-bold">•</span>
      <span className="font-medium text-slate-800 dark:text-slate-200 truncate max-w-[240px] sm:max-w-md" title={name}>
        {name}
      </span>
    </div>
  );
};
