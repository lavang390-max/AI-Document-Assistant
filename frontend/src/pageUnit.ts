/** Đơn vị đếm phù hợp từng định dạng: slide cho PowerPoint, sheet cho Excel, còn lại là trang. */
export const pageUnitOf = (fileTypeOrName?: string): { title: string; unit: string; label: string } => {
  const raw = (fileTypeOrName || '').toLowerCase();
  const t = raw.includes('.') ? raw.substring(raw.lastIndexOf('.') + 1) : raw;
  if (t === 'pptx' || t === 'ppt') return { title: 'Số slide', unit: 'slide', label: 'Slide' };
  if (t === 'xlsx' || t === 'xls') return { title: 'Số sheet', unit: 'sheet', label: 'Sheet' };
  return { title: 'Số trang', unit: 'trang', label: 'Trang' };
};
