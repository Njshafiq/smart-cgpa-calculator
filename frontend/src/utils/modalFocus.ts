/**
 * Pure keyboard logic for modal dialogs (Escape to close, Tab focus trap),
 * kept dependency-free so it is unit-testable without rendering.
 */
export type ModalKeyAction = 'close' | 'focus-first' | 'focus-last' | 'none';

export function modalKeyAction(
  key: string,
  shiftKey: boolean,
  activeIndex: number,
  focusableCount: number
): ModalKeyAction {
  if (key === 'Escape') return 'close';
  if (key !== 'Tab' || focusableCount <= 0) return 'none';
  if (activeIndex < 0) return 'focus-first'; // focus escaped the dialog
  if (shiftKey && activeIndex === 0) return 'focus-last';
  if (!shiftKey && activeIndex === focusableCount - 1) return 'focus-first';
  return 'none';
}
