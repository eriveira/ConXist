/** Where the caret of a textarea is, in pixels from the textarea's top left corner, scroll taken off. */
export interface CaretPlace { left: number; top: number; height: number }

/** The styles a copy of the textarea needs so its text wraps exactly as the textarea's does. */
const COPIED = [
  'boxSizing', 'width', 'borderTopWidth', 'borderRightWidth', 'borderBottomWidth', 'borderLeftWidth', 'paddingTop',
  'paddingRight', 'paddingBottom', 'paddingLeft', 'fontFamily', 'fontSize', 'fontWeight', 'fontStyle', 'letterSpacing',
  'lineHeight', 'textTransform', 'wordSpacing', 'textIndent', 'tabSize', 'whiteSpace', 'overflowWrap', 'wordBreak',
] as const;

/**
 * Measures the caret by laying the text up to it into a hidden copy of the textarea that wraps the same way, then
 * reading where a marker after it lands. Browsers give no caret position for a textarea, so editors do the same.
 */
export function caretPlace(area: HTMLTextAreaElement, caret: number): CaretPlace {
  const style = window.getComputedStyle(area);
  const copy = document.createElement('div');
  for (const name of COPIED) copy.style[name] = style[name];
  copy.style.position = 'absolute';
  copy.style.visibility = 'hidden';
  copy.style.whiteSpace = 'pre-wrap';
  copy.style.overflowWrap = 'break-word';
  copy.style.top = '0';
  copy.style.left = '-9999px';
  copy.textContent = area.value.slice(0, caret);
  const marker = document.createElement('span');
  marker.textContent = '​';
  copy.appendChild(marker);
  document.body.appendChild(copy);
  const lineHeight = Number.parseFloat(style.lineHeight) || Number.parseFloat(style.fontSize) * 1.4 || 20;
  const place = { left: marker.offsetLeft - area.scrollLeft, top: marker.offsetTop - area.scrollTop, height: lineHeight };
  copy.remove();
  return place;
}
