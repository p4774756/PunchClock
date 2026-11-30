import assert from 'node:assert/strict';
import test from 'node:test';
import { loadPublicModule } from './load-public-module.mjs';

const {
  wrapBubbleLines,
  layoutSpeechBubble,
  BUBBLE_MAX_TEXT_PX
} = await loadPublicModule('private-team-bubble-fit.js');

const measure = (s) => Array.from(s).length * 14;

test('短文字單行、不截斷', () => {
  assert.deepEqual(wrapBubbleLines('待命中', measure, BUBBLE_MAX_TEXT_PX), ['待命中']);
  const layout = layoutSpeechBubble('待命中', measure);
  assert.equal(layout.lines.length, 1);
  assert.ok(layout.boxW > 0 && layout.worldW > 0);
});

test('長文字最多兩行，超出在第二行加省略號', () => {
  const text = '經絡模特抹胸泳裝與任脈修補還有一段比較長的說明文字會換行';
  const lines = wrapBubbleLines(text, measure, 14 * 10, 2);
  assert.equal(lines.length, 2);
  assert.ok(lines[1].endsWith('…'));
  assert.ok(!lines[0].includes('…'));
  // 每一行都量得進最大寬
  assert.ok(measure(lines[0]) <= 14 * 10);
  assert.ok(measure(lines[1]) <= 14 * 10);
  const full = lines.join('').replace(/…$/, '');
  assert.ok(text.startsWith(full));
});

test('空字會畫省略號，避免空泡泡', () => {
  assert.deepEqual(wrapBubbleLines('  ', measure, 200), ['…']);
});

test('量字失敗時不會把長句壓成看不清的短線', () => {
  const zero = () => 0;
  const lines = wrapBubbleLines('#1055 秘書工作桌修正', zero, 200, 2);
  assert.ok(lines.length >= 1);
  const joined = lines.join('');
  assert.ok(joined.includes('#1055') || joined.includes('秘書'));
  const layout = layoutSpeechBubble('#1055 秘書工作桌修正', zero);
  assert.ok(layout.textW >= 64);
  assert.ok(layout.lines.some((line) => line.includes('#') || line.includes('秘')));
});
