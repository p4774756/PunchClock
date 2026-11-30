/** 3D 對話泡泡排版：寬度跟著文字、最多兩行，超出在泡泡內加省略號。不依賴 three.js，方便單測與截圖。 */

export const BUBBLE_MAX_LINES = 2;
export const BUBBLE_MAX_TEXT_PX = 280;
export const BUBBLE_MIN_TEXT_PX = 64;
export const BUBBLE_PAD_LEFT = 50;
export const BUBBLE_PAD_RIGHT = 18;
export const BUBBLE_PAD_Y = 12;
export const BUBBLE_TAIL = 12;
export const BUBBLE_MARGIN = 16;
/** 畫布像素對世界單位，讓泡泡在場景裡大約維持原本大小。 */
export const BUBBLE_PX_PER_WORLD = 360;

export function bubbleFontSizeFor(text) {
  const n = Array.from(String(text == null ? '' : text).trim()).length;
  if (n <= 4) return 34;
  if (n <= 8) return 30;
  return 26;
}

function safeMeasure(measure, fallbackEm) {
  const em = Number(fallbackEm) > 0 ? Number(fallbackEm) : 14;
  return (s) => {
    let w = 0;
    try {
      w = measure(s);
    } catch (_e) {
      w = 0;
    }
    if (!Number.isFinite(w) || w <= 0) {
      return Array.from(String(s == null ? '' : s)).length * em;
    }
    return w;
  };
}

export function wrapBubbleLines(text, measure, maxWidth, maxLines = BUBBLE_MAX_LINES) {
  const raw = String(text == null ? '' : text).trim() || '…';
  const measureFn = safeMeasure(
    typeof measure === 'function' ? measure : (s) => Array.from(s).length * 14,
    14
  );
  const width = Number(maxWidth);
  const maxW = Number.isFinite(width) && width > 8 ? width : BUBBLE_MAX_TEXT_PX;
  const limit = Number(maxLines) >= 1 ? Number(maxLines) : BUBBLE_MAX_LINES;
  const chars = Array.from(raw);
  const lines = [];
  let i = 0;
  while (i < chars.length && lines.length < limit) {
    const isLast = lines.length === limit - 1;
    let line = '';
    while (i < chars.length) {
      const trial = line + chars[i];
      const w = measureFn(trial);
      if (line && w > maxW) break;
      line = trial;
      i += 1;
      if (measureFn(line) > maxW) break;
    }
    if (isLast && i < chars.length) {
      let cut = line;
      const cutChars = () => Array.from(cut);
      while (cutChars().length > 1 && measureFn(cut + '…') > maxW) {
        cut = cutChars().slice(0, -1).join('');
      }
      line = (cut || '…') + (cut.endsWith('…') ? '' : '…');
    }
    if (!line) break;
    lines.push(line);
  }
  return lines.length ? lines : ['…'];
}

export function layoutSpeechBubble(text, measure, fontSize) {
  const label = String(text == null ? '' : text).trim() || '…';
  const size = Number(fontSize) > 0 ? Number(fontSize) : bubbleFontSizeFor(label);
  const lineHeight = Math.round(size * 1.18);
  const measureFn = safeMeasure(
    typeof measure === 'function' ? measure : (s) => Array.from(s).length * (size * 0.92),
    size * 0.92
  );
  const lines = wrapBubbleLines(label, measureFn, BUBBLE_MAX_TEXT_PX, BUBBLE_MAX_LINES);
  let textW = 0;
  for (let i = 0; i < lines.length; i++) {
    textW = Math.max(textW, measureFn(lines[i]));
  }
  textW = Math.min(BUBBLE_MAX_TEXT_PX, Math.max(BUBBLE_MIN_TEXT_PX, Math.ceil(textW)));
  const boxW = BUBBLE_PAD_LEFT + textW + BUBBLE_PAD_RIGHT;
  const boxH = BUBBLE_PAD_Y * 2 + lines.length * lineHeight;
  const pixelW = boxW + BUBBLE_MARGIN * 2;
  const pixelH = boxH + BUBBLE_TAIL + BUBBLE_MARGIN * 2;
  return {
    lines,
    fontSize: size,
    lineHeight,
    textW,
    boxW,
    boxH,
    pixelW,
    pixelH,
    worldW: pixelW / BUBBLE_PX_PER_WORLD,
    worldH: pixelH / BUBBLE_PX_PER_WORLD
  };
}

/** 在 2D canvas 上畫出泡泡；回傳 layout（含世界尺寸）。 */
export function paintSpeechBubble(ctx, text) {
  if (!ctx) return layoutSpeechBubble(text, null);
  const fontSize = bubbleFontSizeFor(text);
  const font = '700 ' + fontSize + 'px sans-serif';
  ctx.font = font;
  const measure = (s) => ctx.measureText(s).width;
  const layout = layoutSpeechBubble(text, measure, fontSize);
  const x = BUBBLE_MARGIN;
  const y = BUBBLE_MARGIN;
  const w = layout.boxW;
  const h = layout.boxH;
  const r = Math.min(22, h / 2);
  const midX = x + w / 2;
  ctx.beginPath();
  ctx.moveTo(x + r, y);
  ctx.lineTo(x + w - r, y);
  ctx.arc(x + w - r, y + r, r, -Math.PI / 2, 0);
  ctx.lineTo(x + w, y + h - r);
  ctx.arc(x + w - r, y + h - r, r, 0, Math.PI / 2);
  ctx.lineTo(midX + 10, y + h);
  ctx.lineTo(midX, y + h + BUBBLE_TAIL);
  ctx.lineTo(midX - 10, y + h);
  ctx.lineTo(x + r, y + h);
  ctx.arc(x + r, y + h - r, r, Math.PI / 2, Math.PI);
  ctx.lineTo(x, y + r);
  ctx.arc(x + r, y + r, r, Math.PI, -Math.PI / 2);
  ctx.closePath();
  ctx.fillStyle = 'rgba(18,32,58,0.82)';
  ctx.fill();
  ctx.strokeStyle = '#c9a850';
  ctx.lineWidth = 2.2;
  ctx.stroke();
  const dotX = x + 22;
  const dotY = y + h / 2;
  ctx.fillStyle = '#52d86e';
  ctx.beginPath();
  ctx.arc(dotX, dotY, 5, 0, Math.PI * 2);
  ctx.fill();
  ctx.fillStyle = '#e6f0ff';
  ctx.font = font;
  ctx.textAlign = 'left';
  ctx.textBaseline = 'middle';
  const textX = x + BUBBLE_PAD_LEFT;
  const textTop = y + BUBBLE_PAD_Y + layout.lineHeight / 2;
  for (let i = 0; i < layout.lines.length; i++) {
    // 不要傳 maxWidth，避免量字偏小時把整行壓成「- - -」。
    ctx.fillText(layout.lines[i], textX, textTop + i * layout.lineHeight);
  }
  return layout;
}
