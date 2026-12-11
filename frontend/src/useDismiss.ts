import { useEffect } from 'react';

/**
 * Đóng hộp thoại bằng phím Esc. Dùng chung cho mọi modal để thao tác nhất quán.
 * Truyền enabled=false khi hộp thoại đang bận (vd: đang lưu) để tránh đóng giữa chừng.
 */
export function useEscapeKey(onClose: () => void, enabled = true) {
  useEffect(() => {
    if (!enabled) return;
    const handler = (e: KeyboardEvent) => {
      if (e.key === 'Escape') onClose();
    };
    window.addEventListener('keydown', handler);
    return () => window.removeEventListener('keydown', handler);
  }, [onClose, enabled]);
}

/** Props cho lớp nền mờ: chỉ đóng khi bấm đúng vào nền, không phải vào nội dung bên trong. */
export const backdropDismiss = (onClose: () => void) => ({
  onMouseDown: (e: React.MouseEvent) => {
    if (e.target === e.currentTarget) onClose();
  },
});
