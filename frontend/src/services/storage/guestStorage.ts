export interface GuestSubject {
  subjectCode: string;
  subjectName: string;
  credits: number;
  grade: string;
  isAuditCourse?: boolean;
  status?: string;
  internalMarks?: number | null;
  externalMarks?: number | null;
  totalMarks?: number | null;
  creditSource?: string;
}

export interface GuestSemester {
  semesterNumber: number;
  regulation: string;
  sgpa: number | null;
  totalCreditsRegistered: number;
  totalCreditsEarned: number;
  subjects: GuestSubject[];
  createdAt: string;
  universityName?: string;
  institutionName?: string;
  departmentName?: string;
  studentName?: string;
  registerNumber?: string;
  degree?: string;
  academicYear?: string;
  examinationPeriod?: string;
}

const STORAGE_KEY = 'smartcgpa:guest:semesters';

export const guestStorage = {
  getSemesters(): GuestSemester[] {
    try {
      const data = localStorage.getItem(STORAGE_KEY);
      return data ? JSON.parse(data) : [];
    } catch {
      return [];
    }
  },

  saveSemester(semester: GuestSemester): void {
    const list = this.getSemesters();
    const index = list.findIndex(s => s.semesterNumber === semester.semesterNumber);
    if (index >= 0) {
      list[index] = semester;
    } else {
      list.push(semester);
    }
    list.sort((a, b) => a.semesterNumber - b.semesterNumber);
    localStorage.setItem(STORAGE_KEY, JSON.stringify(list));
  },

  deleteSemester(semesterNumber: number): void {
    const list = this.getSemesters().filter(s => s.semesterNumber !== semesterNumber);
    localStorage.setItem(STORAGE_KEY, JSON.stringify(list));
  },

  clearAll(): void {
    localStorage.removeItem(STORAGE_KEY);
  }
};

