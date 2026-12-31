// Single department list used by register, review and manual entry.
// Codes match curriculumData.json / backend normalizeDepartment.
export interface DepartmentOption {
  code: string;
  fullName: string;
  label: string;
}

export const DEPARTMENTS: DepartmentOption[] = [
  { code: 'CSE', fullName: 'Computer Science and Engineering', label: 'CSE' },
  { code: 'IT', fullName: 'Information Technology', label: 'IT' },
  { code: 'ECE', fullName: 'Electronics and Communication Engineering', label: 'ECE' },
  { code: 'EEE', fullName: 'Electrical and Electronics Engineering', label: 'EEE' },
  { code: 'MECH', fullName: 'Mechanical Engineering', label: 'Mechanical' },
  { code: 'CIVIL', fullName: 'Civil Engineering', label: 'Civil' },
  {
    code: 'AIML',
    fullName: 'Computer Science and Engineering (Artificial Intelligence and Machine Learning)',
    label: 'CSE (AI & ML)',
  },
];

/** Normalizes a department name/code to its code, or '' when unknown. */
export function normalizeDepartmentCode(department?: string | null): string {
  if (!department) return '';
  const d = department.toUpperCase().replace(/[^A-Z]/g, '');
  if (!d) return '';
  if (d === 'AIML' || d.includes('ARTIFICIALINTELLIGENCEANDMACHINELEARNING') || d.endsWith('AIML')) return 'AIML';
  if (d === 'ECE' || d.includes('ELECTRONICSANDCOMMUNICATION')) return 'ECE';
  if (d === 'EEE' || d.includes('ELECTRICALANDELECTRONICS')) return 'EEE';
  if (d === 'IT' || d.includes('INFORMATIONTECHNOLOGY')) return 'IT';
  if (d === 'MECH' || d.includes('MECHANICAL')) return 'MECH';
  if (d === 'CIVIL' || d.includes('CIVILENGINEERING')) return 'CIVIL';
  if (d === 'CSE' || d.includes('COMPUTERSCIENCE')) return 'CSE';
  return '';
}

export function departmentFullName(code: string): string {
  return DEPARTMENTS.find((d) => d.code === code)?.fullName ?? code;
}
