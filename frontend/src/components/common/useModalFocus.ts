import { useEffect, useRef } from 'react';
import { modalKeyAction } from '../../utils/modalFocus';

/**
 * Modal focus behaviour shared by AuthModal, RegulationGuideModal and the
 * report modal: move focus into the dialog on open, trap Tab / Shift+Tab
 * inside it, close on Escape, and return focus to the opener on close.
 * Attach the returned ref to the dialog's outermost element.
 */
export function useModalFocus<T extends HTMLElement>(isOpen: boolean, onClose: () => void) {
  const dialogRef = useRef<T>(null);
  const previouslyFocusedRef = useRef<HTMLElement | null>(null);
  const onCloseRef = useRef(onClose);
  onCloseRef.current = onClose;

  useEffect(() => {
    if (!isOpen) return;
    previouslyFocusedRef.current = document.activeElement as HTMLElement | null;
    const dialog = dialogRef.current;
    const focusables = () =>
      dialog
        ? Array.from(
            dialog.querySelectorAll<HTMLElement>(
              'button:not([disabled]), input:not([disabled]), select:not([disabled]), a[href], [tabindex]:not([tabindex="-1"])'
            )
          ).filter((el) => el.offsetParent !== null)
        : [];
    // Land on the first field when there is one (login/register), else the first control.
    const initial = focusables();
    (initial.find((el) => el.tagName === 'INPUT' || el.tagName === 'SELECT') ?? initial[0])?.focus();
    const onKeyDown = (e: KeyboardEvent) => {
      const items = focusables();
      const activeIndex = items.indexOf(document.activeElement as HTMLElement);
      const action = modalKeyAction(e.key, e.shiftKey, activeIndex, items.length);
      if (action === 'close') {
        e.preventDefault();
        onCloseRef.current();
      } else if (action === 'focus-first' && items.length > 0) {
        e.preventDefault();
        items[0].focus();
      } else if (action === 'focus-last' && items.length > 0) {
        e.preventDefault();
        items[items.length - 1].focus();
      }
    };
    document.addEventListener('keydown', onKeyDown, true);
    return () => {
      document.removeEventListener('keydown', onKeyDown, true);
      previouslyFocusedRef.current?.focus?.();
    };
  }, [isOpen]);

  return dialogRef;
}
