/**
 * 二樓黃帝內經資料與純函式（#1046）。
 * 原文取自公有領域《黃帝內經》（Wikisource／明趙府居敬堂系），不得杜撰。
 * 只提供繁中與注音，絕不用拼音。
 * 本檔由第一次上二樓時動態 import，不要從首屏模組靜態引入。
 */

export const NEIJING_SOURCE_NOTE = '原文據公有領域《黃帝內經》，對照 Wikisource 與明趙府居敬堂系文本。';

const PINYIN_RE = /[āáǎàēéěèīíǐìōóǒòūúǔùǖǘǚǜüĀÁǍÀĒÉĚÈĪÍǏÌŌÓǑÒŪÚǓÙǕǗǙǛ]|pinyin|Pinyin|拼音/;

export function esc(s) {
  return String(s == null ? '' : s).replace(/[&<>"']/g, (c) => ({
    '&': '&amp;',
    '<': '&lt;',
    '>': '&gt;',
    '"': '&quot;',
    "'": '&#39;'
  }[c]));
}

/** 將「字+注音」編成 <ruby>。無注音的字直接跳脫。 */
export function rubyHtml(parts) {
  let out = '';
  for (const part of parts) {
    const ch = typeof part === 'string' ? part : part.ch;
    const zy = typeof part === 'string' ? '' : (part.zy || '');
    if (!ch) continue;
    if (!zy) {
      out += esc(ch);
      continue;
    }
    out += '<ruby>' + esc(ch) + '<rt>' + esc(zy) + '</rt></ruby>';
  }
  return out;
}

/** 方便寫法：字串與「字:注音」物件交錯，標點直接當字串。 */
export function zy(ch, tone) {
  return { ch, zy: tone };
}

export const NEIJING_QUOTES = [
  {
    id: 'shang-gong',
    title: '上工治未病',
    source: '《靈樞・逆順》',
    text: '上工治未病，不治已病。',
    parts: [
      zy('上', 'ㄕㄤˋ'), zy('工', 'ㄍㄨㄥ'), zy('治', 'ㄓˋ'), zy('未', 'ㄨㄟˋ'), zy('病', 'ㄅㄧㄥˋ'),
      '，',
      zy('不', 'ㄅㄨˋ'), zy('治', 'ㄓˋ'), zy('已', 'ㄧˇ'), zy('病', 'ㄅㄧㄥˋ'), '。'
    ],
    plain: '最高明的醫者，在病還沒成形時就調理，而不是等病已經發作才動手。'
  },
  {
    id: 'sheng-ren-wei-bing',
    title: '聖人不治已病治未病',
    source: '《素問・四氣調神大論》',
    text: '聖人不治已病治未病，不治已亂治未亂。',
    parts: [
      zy('聖', 'ㄕㄥˋ'), zy('人', 'ㄖㄣˊ'), zy('不', 'ㄅㄨˋ'), zy('治', 'ㄓˋ'), zy('已', 'ㄧˇ'), zy('病', 'ㄅㄧㄥˋ'),
      zy('治', 'ㄓˋ'), zy('未', 'ㄨㄟˋ'), zy('病', 'ㄅㄧㄥˋ'), '，',
      zy('不', 'ㄅㄨˋ'), zy('治', 'ㄓˋ'), zy('已', 'ㄧˇ'), zy('亂', 'ㄌㄨㄢˋ'),
      zy('治', 'ㄓˋ'), zy('未', 'ㄨㄟˋ'), zy('亂', 'ㄌㄨㄢˋ'), '。'
    ],
    plain: '懂得養生的人，重在預防：病還沒發生、亂還沒起來，就先順著四時把身體顧好。後文以「渴而穿井」比喻事後再治往往太晚。'
  },
  {
    id: 'tian-dan',
    title: '恬淡虛無，真氣從之',
    source: '《素問・上古天真論》',
    text: '虛邪賊風，避之有時；恬淡虛無，真氣從之；精神內守，病安從來？',
    parts: [
      zy('虛', 'ㄒㄩ'), zy('邪', 'ㄒㄧㄝˊ'), zy('賊', 'ㄗㄟˊ'), zy('風', 'ㄈㄥ'), '，',
      zy('避', 'ㄅㄧˋ'), zy('之', 'ㄓ'), zy('有', 'ㄧㄡˇ'), zy('時', 'ㄕˊ'), '；',
      zy('恬', 'ㄊㄧㄢˊ'), zy('淡', 'ㄉㄢˋ'), zy('虛', 'ㄒㄩ'), zy('無', 'ㄨˊ'), '，',
      zy('真', 'ㄓㄣ'), zy('氣', 'ㄑㄧˋ'), zy('從', 'ㄘㄨㄥˊ'), zy('之', 'ㄓ'), '；',
      zy('精', 'ㄐㄧㄥ'), zy('神', 'ㄕㄣˊ'), zy('內', 'ㄋㄟˋ'), zy('守', 'ㄕㄡˇ'), '，',
      zy('病', 'ㄅㄧㄥˋ'), zy('安', 'ㄢ'), zy('從', 'ㄘㄨㄥˊ'), zy('來', 'ㄌㄞˊ'), '？'
    ],
    plain: '該避的風邪按時候避開；內心恬淡清靜，真氣就會跟從；精神守在裡面，病從哪裡來呢？底本用「恬淡」，不是後世俗寫的「恬惔」。'
  },
  {
    id: 'zheng-qi',
    title: '正氣存內，邪不可干',
    source: '《素問・刺法論》（遺篇）',
    text: '正氣存內，邪不可干。',
    parts: [
      zy('正', 'ㄓㄥˋ'), zy('氣', 'ㄑㄧˋ'), zy('存', 'ㄘㄨㄣˊ'), zy('內', 'ㄋㄟˋ'), '，',
      zy('邪', 'ㄒㄧㄝˊ'), zy('不', 'ㄅㄨˋ'), zy('可', 'ㄎㄜˇ'), zy('干', 'ㄍㄢ'), '。'
    ],
    plain: '體內正氣充足，外邪就侵擾不了。此句出於《素問》後世補入的「遺篇」，不是王冰注本原有的七十二篇正文，但仍是歷來常引的內經文句。'
  },
  {
    id: 'xie-cou',
    title: '邪之所湊，其氣必虛',
    source: '《素問・評熱病論》',
    text: '邪之所湊，其氣必虛。',
    parts: [
      zy('邪', 'ㄒㄧㄝˊ'), zy('之', 'ㄓ'), zy('所', 'ㄙㄨㄛˇ'), zy('湊', 'ㄘㄡˋ'), '，',
      zy('其', 'ㄑㄧˊ'), zy('氣', 'ㄑㄧˋ'), zy('必', 'ㄅㄧˋ'), zy('虛', 'ㄒㄩ'), '。'
    ],
    plain: '邪氣會聚到某一處，一定是那裡的正氣先虛了。和「正氣存內，邪不可干」是一體兩面。'
  },
  {
    id: 'jing-mai',
    title: '經脈者，所以能決死生',
    source: '《靈樞・經脈》',
    text: '經脈者，所以能決死生，處百病，調虛實，不可不通。',
    parts: [
      zy('經', 'ㄐㄧㄥ'), zy('脈', 'ㄇㄞˋ'), zy('者', 'ㄓㄜˇ'), '，',
      zy('所', 'ㄙㄨㄛˇ'), zy('以', 'ㄧˇ'), zy('能', 'ㄋㄥˊ'), zy('決', 'ㄐㄩㄝˊ'), zy('死', 'ㄙˇ'), zy('生', 'ㄕㄥ'), '，',
      zy('處', 'ㄔㄨˇ'), zy('百', 'ㄅㄞˇ'), zy('病', 'ㄅㄧㄥˋ'), '，',
      zy('調', 'ㄊㄧㄠˊ'), zy('虛', 'ㄒㄩ'), zy('實', 'ㄕˊ'), '，',
      zy('不', 'ㄅㄨˋ'), zy('可', 'ㄎㄜˇ'), zy('不', 'ㄅㄨˋ'), zy('通', 'ㄊㄨㄥ'), '。'
    ],
    plain: '經脈是用來判斷生死、處理各種病、調和虛實的，所以不能不弄懂它的循行。'
  },
  {
    id: 'shi-yin',
    title: '食飲有節，起居有常',
    source: '《素問・上古天真論》',
    text: '食飲有節，起居有常，不妄作勞。',
    parts: [
      zy('食', 'ㄕˊ'), zy('飲', 'ㄧㄣˇ'), zy('有', 'ㄧㄡˇ'), zy('節', 'ㄐㄧㄝˊ'), '，',
      zy('起', 'ㄑㄧˇ'), zy('居', 'ㄐㄩ'), zy('有', 'ㄧㄡˇ'), zy('常', 'ㄔㄤˊ'), '，',
      zy('不', 'ㄅㄨˋ'), zy('妄', 'ㄨㄤˋ'), zy('作', 'ㄗㄨㄛˋ'), zy('勞', 'ㄌㄠˊ'), '。'
    ],
    plain: '飲食有節制，作息有規律，不要胡亂勞累，形神才能一起活到天年。底本是「食飲有節」，不是後來常寫的「飲食」。'
  },
  {
    id: 'si-shi',
    title: '春夏養陽，秋冬養陰',
    source: '《素問・四氣調神大論》',
    text: '聖人春夏養陽，秋冬養陰，以從其根。',
    parts: [
      zy('聖', 'ㄕㄥˋ'), zy('人', 'ㄖㄣˊ'),
      zy('春', 'ㄔㄨㄣ'), zy('夏', 'ㄒㄧㄚˋ'), zy('養', 'ㄧㄤˇ'), zy('陽', 'ㄧㄤˊ'), '，',
      zy('秋', 'ㄑㄧㄡ'), zy('冬', 'ㄉㄨㄥ'), zy('養', 'ㄧㄤˇ'), zy('陰', 'ㄧㄣ'), '，',
      zy('以', 'ㄧˇ'), zy('從', 'ㄘㄨㄥˊ'), zy('其', 'ㄑㄧˊ'), zy('根', 'ㄍㄣ'), '。'
    ],
    plain: '春夏保養陽氣、秋冬保養陰氣，是順著四時這個根本。逆著來就等於砍掉自己的根。'
  },
  {
    id: 'yin-yang-ben',
    title: '治病必求於本',
    source: '《素問・陰陽應象大論》',
    text: '陰陽者，天地之道也。治病必求於本。',
    parts: [
      zy('陰', 'ㄧㄣ'), zy('陽', 'ㄧㄤˊ'), zy('者', 'ㄓㄜˇ'), '，',
      zy('天', 'ㄊㄧㄢ'), zy('地', 'ㄉㄧˋ'), zy('之', 'ㄓ'), zy('道', 'ㄉㄠˋ'), zy('也', 'ㄧㄝˇ'), '。',
      zy('治', 'ㄓˋ'), zy('病', 'ㄅㄧㄥˋ'), zy('必', 'ㄅㄧˋ'), zy('求', 'ㄑㄧㄡˊ'), zy('於', 'ㄩˊ'), zy('本', 'ㄅㄣˇ'), '。'
    ],
    plain: '陰陽是天地運行的道理。治病一定要求這個根本：病在陰還是在陽、在氣還是在血，先辨清楚再下手。'
  },
  {
    id: 'yin-ping',
    title: '陰平陽祕，精神乃治',
    source: '《素問・生氣通天論》',
    text: '陰平陽祕，精神乃治。',
    parts: [
      zy('陰', 'ㄧㄣ'), zy('平', 'ㄆㄧㄥˊ'), zy('陽', 'ㄧㄤˊ'), zy('祕', 'ㄇㄧˋ'), '，',
      zy('精', 'ㄐㄧㄥ'), zy('神', 'ㄕㄣˊ'), zy('乃', 'ㄋㄞˇ'), zy('治', 'ㄓˋ'), '。'
    ],
    plain: '陰氣平和、陽氣密固，精神才能安定。後面接著說「陰陽離決，精氣乃絕」，強調兩邊要互相守住。'
  },
  {
    id: 'xi-nu',
    title: '喜怒不節，寒暑過度',
    source: '《素問・陰陽應象大論》',
    text: '喜怒不節，寒暑過度，生乃不固。',
    parts: [
      zy('喜', 'ㄒㄧˇ'), zy('怒', 'ㄋㄨˋ'), zy('不', 'ㄅㄨˋ'), zy('節', 'ㄐㄧㄝˊ'), '，',
      zy('寒', 'ㄏㄢˊ'), zy('暑', 'ㄕㄨˇ'), zy('過', 'ㄍㄨㄛˋ'), zy('度', 'ㄉㄨˋ'), '，',
      zy('生', 'ㄕㄥ'), zy('乃', 'ㄋㄞˇ'), zy('不', 'ㄅㄨˋ'), zy('固', 'ㄍㄨˋ'), '。'
    ],
    plain: '情緒沒有節制、寒熱變化太大，生命就穩不住。養生要讓情志與四時都不要走極端。'
  },
  {
    id: 'wu-shang',
    title: '怒傷肝，悲勝怒',
    source: '《素問・陰陽應象大論》',
    text: '怒傷肝，悲勝怒；喜傷心，恐勝喜；思傷脾，怒勝思；憂傷肺，喜勝憂；恐傷腎，思勝恐。',
    parts: [
      zy('怒', 'ㄋㄨˋ'), zy('傷', 'ㄕㄤ'), zy('肝', 'ㄍㄢ'), '，',
      zy('悲', 'ㄅㄟ'), zy('勝', 'ㄕㄥˋ'), zy('怒', 'ㄋㄨˋ'), '；',
      zy('喜', 'ㄒㄧˇ'), zy('傷', 'ㄕㄤ'), zy('心', 'ㄒㄧㄣ'), '，',
      zy('恐', 'ㄎㄨㄥˇ'), zy('勝', 'ㄕㄥˋ'), zy('喜', 'ㄒㄧˇ'), '；',
      zy('思', 'ㄙ'), zy('傷', 'ㄕㄤ'), zy('脾', 'ㄆㄧˊ'), '，',
      zy('怒', 'ㄋㄨˋ'), zy('勝', 'ㄕㄥˋ'), zy('思', 'ㄙ'), '；',
      zy('憂', 'ㄧㄡ'), zy('傷', 'ㄕㄤ'), zy('肺', 'ㄈㄟˋ'), '，',
      zy('喜', 'ㄒㄧˇ'), zy('勝', 'ㄕㄥˋ'), zy('憂', 'ㄧㄡ'), '；',
      zy('恐', 'ㄎㄨㄥˇ'), zy('傷', 'ㄕㄤ'), zy('腎', 'ㄕㄣˋ'), '，',
      zy('思', 'ㄙ'), zy('勝', 'ㄕㄥˋ'), zy('恐', 'ㄎㄨㄥˇ'), '。'
    ],
    plain: '五志太過會傷對應的藏：怒傷肝、喜傷心、思傷脾、憂傷肺、恐傷腎。後面的「勝」是用相剋的情志來制約，不是叫人再生氣，而是提醒不要讓一種情緒一直佔上風。'
  },
  {
    id: 'ren-tian-di',
    title: '人以天地之氣生',
    source: '《素問・寶命全形論》',
    text: '人以天地之氣生，四時之法成。',
    parts: [
      zy('人', 'ㄖㄣˊ'), zy('以', 'ㄧˇ'), zy('天', 'ㄊㄧㄢ'), zy('地', 'ㄉㄧˋ'), zy('之', 'ㄓ'), zy('氣', 'ㄑㄧˋ'), zy('生', 'ㄕㄥ'), '，',
      zy('四', 'ㄙˋ'), zy('時', 'ㄕˊ'), zy('之', 'ㄓ'), zy('法', 'ㄈㄚˇ'), zy('成', 'ㄔㄥˊ'), '。'
    ],
    plain: '人是靠天地之氣活下來的，也是順著春夏秋冬的法則長成的。人的生命不能離開自然界的節奏。'
  },
  {
    id: 'mo-gui-yu-ren',
    title: '天覆地載，莫貴於人',
    source: '《素問・寶命全形論》',
    text: '天覆地載，萬物悉備，莫貴於人。',
    parts: [
      zy('天', 'ㄊㄧㄢ'), zy('覆', 'ㄈㄨˋ'), zy('地', 'ㄉㄧˋ'), zy('載', 'ㄗㄞˋ'), '，',
      zy('萬', 'ㄨㄢˋ'), zy('物', 'ㄨˋ'), zy('悉', 'ㄒㄧ'), zy('備', 'ㄅㄟˋ'), '，',
      zy('莫', 'ㄇㄛˋ'), zy('貴', 'ㄍㄨㄟˋ'), zy('於', 'ㄩˊ'), zy('人', 'ㄖㄣˊ'), '。'
    ],
    plain: '天蓋著、地托著，萬物都齊備了，其中沒有比人更貴重的。所以治病、養生都要把人本身放在第一位。'
  },
  {
    id: 'zhi-zhe-yang-sheng',
    title: '智者之養生',
    source: '《靈樞・本神》',
    text: '故智者之養生也，必順四時而適寒暑，和喜怒而安居處，節陰陽而調剛柔。',
    parts: [
      zy('故', 'ㄍㄨˋ'), zy('智', 'ㄓˋ'), zy('者', 'ㄓㄜˇ'), zy('之', 'ㄓ'), zy('養', 'ㄧㄤˇ'), zy('生', 'ㄕㄥ'), zy('也', 'ㄧㄝˇ'), '，',
      zy('必', 'ㄅㄧˋ'), zy('順', 'ㄕㄨㄣˋ'), zy('四', 'ㄙˋ'), zy('時', 'ㄕˊ'), zy('而', 'ㄦˊ'), zy('適', 'ㄕˋ'), zy('寒', 'ㄏㄢˊ'), zy('暑', 'ㄕㄨˇ'), '，',
      zy('和', 'ㄏㄜˊ'), zy('喜', 'ㄒㄧˇ'), zy('怒', 'ㄋㄨˋ'), zy('而', 'ㄦˊ'), zy('安', 'ㄢ'), zy('居', 'ㄐㄩ'), zy('處', 'ㄔㄨˋ'), '，',
      zy('節', 'ㄐㄧㄝˊ'), zy('陰', 'ㄧㄣ'), zy('陽', 'ㄧㄤˊ'), zy('而', 'ㄦˊ'), zy('調', 'ㄊㄧㄠˊ'), zy('剛', 'ㄍㄤ'), zy('柔', 'ㄖㄡˊ'), '。'
    ],
    plain: '懂得養生的人，一定順著四時來適應寒熱，把喜怒調平和、把起居安頓好，並調節陰陽與剛柔，不讓一邊太過。'
  },
  {
    id: 'ben-yu-shen',
    title: '凡刺之法，必先本於神',
    source: '《靈樞・本神》',
    text: '凡刺之法，必先本於神。',
    parts: [
      zy('凡', 'ㄈㄢˊ'), zy('刺', 'ㄘˋ'), zy('之', 'ㄓ'), zy('法', 'ㄈㄚˇ'), '，',
      zy('必', 'ㄅㄧˋ'), zy('先', 'ㄒㄧㄢ'), zy('本', 'ㄅㄣˇ'), zy('於', 'ㄩˊ'), zy('神', 'ㄕㄣˊ'), '。'
    ],
    plain: '凡是用針，都要先把「神」當根本：病人的神氣、神志在不在，比只看局部穴位更優先。'
  },
  {
    id: 'bai-bing-qi',
    title: '百病生於氣也',
    source: '《素問・舉痛論》',
    text: '百病生於氣也，怒則氣上，喜則氣緩，悲則氣消，恐則氣下，寒則氣收，炅則氣泄，驚則氣亂，勞則氣耗，思則氣結。',
    parts: [
      zy('百', 'ㄅㄞˇ'), zy('病', 'ㄅㄧㄥˋ'), zy('生', 'ㄕㄥ'), zy('於', 'ㄩˊ'), zy('氣', 'ㄑㄧˋ'), zy('也', 'ㄧㄝˇ'), '，',
      zy('怒', 'ㄋㄨˋ'), zy('則', 'ㄗㄜˊ'), zy('氣', 'ㄑㄧˋ'), zy('上', 'ㄕㄤˋ'), '，',
      zy('喜', 'ㄒㄧˇ'), zy('則', 'ㄗㄜˊ'), zy('氣', 'ㄑㄧˋ'), zy('緩', 'ㄏㄨㄢˇ'), '，',
      zy('悲', 'ㄅㄟ'), zy('則', 'ㄗㄜˊ'), zy('氣', 'ㄑㄧˋ'), zy('消', 'ㄒㄧㄠ'), '，',
      zy('恐', 'ㄎㄨㄥˇ'), zy('則', 'ㄗㄜˊ'), zy('氣', 'ㄑㄧˋ'), zy('下', 'ㄒㄧㄚˋ'), '，',
      zy('寒', 'ㄏㄢˊ'), zy('則', 'ㄗㄜˊ'), zy('氣', 'ㄑㄧˋ'), zy('收', 'ㄕㄡ'), '，',
      zy('炅', 'ㄐㄩㄥˇ'), zy('則', 'ㄗㄜˊ'), zy('氣', 'ㄑㄧˋ'), zy('泄', 'ㄒㄧㄝˋ'), '，',
      zy('驚', 'ㄐㄧㄥ'), zy('則', 'ㄗㄜˊ'), zy('氣', 'ㄑㄧˋ'), zy('亂', 'ㄌㄨㄢˋ'), '，',
      zy('勞', 'ㄌㄠˊ'), zy('則', 'ㄗㄜˊ'), zy('氣', 'ㄑㄧˋ'), zy('耗', 'ㄏㄠˋ'), '，',
      zy('思', 'ㄙ'), zy('則', 'ㄗㄜˊ'), zy('氣', 'ㄑㄧˋ'), zy('結', 'ㄐㄧㄝˊ'), '。'
    ],
    plain: '很多病是從氣的升降出入失常開始的。怒讓氣往上衝，喜讓氣鬆散，悲讓氣消耗，恐讓氣下陷，冷讓氣收斂，熱（原文作「炅」）讓氣外泄，驚讓氣亂，勞累耗氣，思慮讓氣鬱結。'
  },
  {
    id: 'xie-shi-jing-xu',
    title: '邪氣盛則實，精氣奪則虛',
    source: '《素問・通評虛實論》',
    text: '邪氣盛則實，精氣奪則虛。',
    parts: [
      zy('邪', 'ㄒㄧㄝˊ'), zy('氣', 'ㄑㄧˋ'), zy('盛', 'ㄕㄥˋ'), zy('則', 'ㄗㄜˊ'), zy('實', 'ㄕˊ'), '，',
      zy('精', 'ㄐㄧㄥ'), zy('氣', 'ㄑㄧˋ'), zy('奪', 'ㄉㄨㄛˊ'), zy('則', 'ㄗㄜˊ'), zy('虛', 'ㄒㄩ'), '。'
    ],
    plain: '判斷虛實的總綱：邪氣盛是實，精氣被奪走、不夠用是虛。後文再分別談各種脈證，都從這兩句出發。'
  },
  {
    id: 'shan-zhen-zhe',
    title: '善診者，察色按脈',
    source: '《素問・陰陽應象大論》',
    text: '善診者，察色按脈，先別陰陽。',
    parts: [
      zy('善', 'ㄕㄢˋ'), zy('診', 'ㄓㄣˇ'), zy('者', 'ㄓㄜˇ'), '，',
      zy('察', 'ㄔㄚˊ'), zy('色', 'ㄙㄜˋ'), zy('按', 'ㄢˋ'), zy('脈', 'ㄇㄞˋ'), '，',
      zy('先', 'ㄒㄧㄢ'), zy('別', 'ㄅㄧㄝˊ'), zy('陰', 'ㄧㄣ'), zy('陽', 'ㄧㄤˊ'), '。'
    ],
    plain: '會看病的人，看氣色、按脈象，第一步先分辨屬陰還是屬陽，再談部位與具體證候。'
  },
  {
    id: 'qi-gao-zhe',
    title: '其高者，因而越之',
    source: '《素問・陰陽應象大論》',
    text: '其高者，因而越之；其下者，引而竭之。',
    parts: [
      zy('其', 'ㄑㄧˊ'), zy('高', 'ㄍㄠ'), zy('者', 'ㄓㄜˇ'), '，',
      zy('因', 'ㄧㄣ'), zy('而', 'ㄦˊ'), zy('越', 'ㄩㄝˋ'), zy('之', 'ㄓ'), '；',
      zy('其', 'ㄑㄧˊ'), zy('下', 'ㄒㄧㄚˋ'), zy('者', 'ㄓㄜˇ'), '，',
      zy('引', 'ㄧㄣˇ'), zy('而', 'ㄦˊ'), zy('竭', 'ㄐㄧㄝˊ'), zy('之', 'ㄓ'), '。'
    ],
    plain: '病勢在上的，就順著往上宣發、越出（例如吐法）；病勢在下的，就引導往下排盡。這是「因勢利導」，不是固定只補或只瀉。'
  },
  {
    id: 'cong-yin-yin-yang',
    title: '從陰引陽，從陽引陰',
    source: '《素問・陰陽應象大論》',
    text: '故善用針者，從陰引陽，從陽引陰，以右治左，以左治右。',
    parts: [
      zy('故', 'ㄍㄨˋ'), zy('善', 'ㄕㄢˋ'), zy('用', 'ㄩㄥˋ'), zy('針', 'ㄓㄣ'), zy('者', 'ㄓㄜˇ'), '，',
      zy('從', 'ㄘㄨㄥˊ'), zy('陰', 'ㄧㄣ'), zy('引', 'ㄧㄣˇ'), zy('陽', 'ㄧㄤˊ'), '，',
      zy('從', 'ㄘㄨㄥˊ'), zy('陽', 'ㄧㄤˊ'), zy('引', 'ㄧㄣˇ'), zy('陰', 'ㄧㄣ'), '，',
      zy('以', 'ㄧˇ'), zy('右', 'ㄧㄡˋ'), zy('治', 'ㄓˋ'), zy('左', 'ㄗㄨㄛˇ'), '，',
      zy('以', 'ㄧˇ'), zy('左', 'ㄗㄨㄛˇ'), zy('治', 'ㄓˋ'), zy('右', 'ㄧㄡˋ'), '。'
    ],
    plain: '會用針的人，能從陰引出陽、從陽引出陰，也能用右邊來治左邊、用左邊來治右邊。經脈左右交會、陰陽互根，取穴不必只盯著病的那一側。'
  },
  {
    id: 'yang-xu-wai-han',
    title: '陽虛則外寒，陰虛則內熱',
    source: '《素問・調經論》',
    text: '陽虛則外寒，陰虛則內熱，陽盛則外熱，陰盛則內寒。',
    parts: [
      zy('陽', 'ㄧㄤˊ'), zy('虛', 'ㄒㄩ'), zy('則', 'ㄗㄜˊ'), zy('外', 'ㄨㄞˋ'), zy('寒', 'ㄏㄢˊ'), '，',
      zy('陰', 'ㄧㄣ'), zy('虛', 'ㄒㄩ'), zy('則', 'ㄗㄜˊ'), zy('內', 'ㄋㄟˋ'), zy('熱', 'ㄖㄜˋ'), '，',
      zy('陽', 'ㄧㄤˊ'), zy('盛', 'ㄕㄥˋ'), zy('則', 'ㄗㄜˊ'), zy('外', 'ㄨㄞˋ'), zy('熱', 'ㄖㄜˋ'), '，',
      zy('陰', 'ㄧㄣ'), zy('盛', 'ㄕㄥˋ'), zy('則', 'ㄗㄜˊ'), zy('內', 'ㄋㄟˋ'), zy('寒', 'ㄏㄢˊ'), '。'
    ],
    plain: '這是陰陽虛實的四種外在表現：陽虛會怕冷，陰虛會內熱，陽盛會外熱，陰盛會內寒。後文再解釋它們是怎麼形成的。'
  },
  {
    id: 'wei-shui-gu',
    title: '胃者，水穀之海',
    source: '《素問・五藏別論》',
    text: '胃者，水穀之海，六府之大源也。',
    parts: [
      zy('胃', 'ㄨㄟˋ'), zy('者', 'ㄓㄜˇ'), '，',
      zy('水', 'ㄕㄨㄟˇ'), zy('穀', 'ㄍㄨˇ'), zy('之', 'ㄓ'), zy('海', 'ㄏㄞˇ'), '，',
      zy('六', 'ㄌㄧㄡˋ'), zy('府', 'ㄈㄨˇ'), zy('之', 'ㄓ'), zy('大', 'ㄉㄚˋ'), zy('源', 'ㄩㄢˊ'), zy('也', 'ㄧㄝˇ'), '。'
    ],
    plain: '胃是水穀匯聚的海，也是六府（後世常寫作「腑」）的源頭。飲食物先入胃，才能化成氣血供養全身。底本用「府」，不是後來的「腑」。'
  },
  {
    id: 'xin-jun-zhu',
    title: '心者，君主之官',
    source: '《素問・靈蘭祕典論》',
    text: '心者，君主之官也，神明出焉。',
    parts: [
      zy('心', 'ㄒㄧㄣ'), zy('者', 'ㄓㄜˇ'), '，',
      zy('君', 'ㄐㄩㄣ'), zy('主', 'ㄓㄨˇ'), zy('之', 'ㄓ'), zy('官', 'ㄍㄨㄢ'), zy('也', 'ㄧㄝˇ'), '，',
      zy('神', 'ㄕㄣˊ'), zy('明', 'ㄇㄧㄥˊ'), zy('出', 'ㄔㄨ'), zy('焉', 'ㄧㄢ'), '。'
    ],
    plain: '心像一國的君主，神明（神志、主宰）從這裡出來。心安，整個人的神氣才安。篇名底本是「祕典」，不是後來常寫的「秘典」。'
  },
  {
    id: 'fei-xiang-fu',
    title: '肺者，相傅之官',
    source: '《素問・靈蘭祕典論》',
    text: '肺者，相傅之官，治節出焉。',
    parts: [
      zy('肺', 'ㄈㄟˋ'), zy('者', 'ㄓㄜˇ'), '，',
      zy('相', 'ㄒㄧㄤ'), zy('傅', 'ㄈㄨˋ'), zy('之', 'ㄓ'), zy('官', 'ㄍㄨㄢ'), '，',
      zy('治', 'ㄓˋ'), zy('節', 'ㄐㄧㄝˊ'), zy('出', 'ㄔㄨ'), zy('焉', 'ㄧㄢ'), '。'
    ],
    plain: '肺像輔佐君主的宰相，治理與節度從這裡出來。呼吸、宣降與氣的調節，都和肺有關。「傅」是輔佐，不是師傅的「師」。'
  },
  {
    id: 'jin-he-wu-wei',
    title: '謹和五味',
    source: '《素問・生氣通天論》',
    text: '是故謹和五味，骨正筋柔，氣血以流，腠理以密。',
    parts: [
      zy('是', 'ㄕˋ'), zy('故', 'ㄍㄨˋ'), zy('謹', 'ㄐㄧㄣˇ'), zy('和', 'ㄏㄜˊ'), zy('五', 'ㄨˇ'), zy('味', 'ㄨㄟˋ'), '，',
      zy('骨', 'ㄍㄨˇ'), zy('正', 'ㄓㄥˋ'), zy('筋', 'ㄐㄧㄣ'), zy('柔', 'ㄖㄡˊ'), '，',
      zy('氣', 'ㄑㄧˋ'), zy('血', 'ㄒㄧㄝˇ'), zy('以', 'ㄧˇ'), zy('流', 'ㄌㄧㄡˊ'), '，',
      zy('腠', 'ㄘㄡˋ'), zy('理', 'ㄌㄧˇ'), zy('以', 'ㄧˇ'), zy('密', 'ㄇㄧˋ'), '。'
    ],
    plain: '小心地調和酸苦甘辛鹹，骨頭才能正直、筋才能柔韌，氣血才能流通，皮膚腠理才能密固。五味偏頗太久，形體就會跟著偏。'
  },
  {
    id: 'yang-qi-yi-ri',
    title: '陽氣者，一日而主外',
    source: '《素問・生氣通天論》',
    text: '故陽氣者，一日而主外，平旦人氣生，日中而陽氣隆，日西而陽氣已虛，氣門乃閉。',
    parts: [
      zy('故', 'ㄍㄨˋ'), zy('陽', 'ㄧㄤˊ'), zy('氣', 'ㄑㄧˋ'), zy('者', 'ㄓㄜˇ'), '，',
      zy('一', 'ㄧ'), zy('日', 'ㄖˋ'), zy('而', 'ㄦˊ'), zy('主', 'ㄓㄨˇ'), zy('外', 'ㄨㄞˋ'), '，',
      zy('平', 'ㄆㄧㄥˊ'), zy('旦', 'ㄉㄢˋ'), zy('人', 'ㄖㄣˊ'), zy('氣', 'ㄑㄧˋ'), zy('生', 'ㄕㄥ'), '，',
      zy('日', 'ㄖˋ'), zy('中', 'ㄓㄨㄥ'), zy('而', 'ㄦˊ'), zy('陽', 'ㄧㄤˊ'), zy('氣', 'ㄑㄧˋ'), zy('隆', 'ㄌㄨㄥˊ'), '，',
      zy('日', 'ㄖˋ'), zy('西', 'ㄒㄧ'), zy('而', 'ㄦˊ'), zy('陽', 'ㄧㄤˊ'), zy('氣', 'ㄑㄧˋ'), zy('已', 'ㄧˇ'), zy('虛', 'ㄒㄩ'), '，',
      zy('氣', 'ㄑㄧˋ'), zy('門', 'ㄇㄣˊ'), zy('乃', 'ㄋㄞˇ'), zy('閉', 'ㄅㄧˋ'), '。'
    ],
    plain: '陽氣在白天主持體表：天亮時人氣升起，正午最盛，太陽偏西就轉虛，氣門也跟著關閉。所以晚上不宜再大汗、大勞，打擾已經該收斂的陽氣。'
  },
  {
    id: 'yin-cang-jing',
    title: '陰者，藏精而起亟',
    source: '《素問・生氣通天論》',
    text: '陰者，藏精而起亟也；陽者，衛外而為固也。',
    parts: [
      zy('陰', 'ㄧㄣ'), zy('者', 'ㄓㄜˇ'), '，',
      zy('藏', 'ㄘㄤˊ'), zy('精', 'ㄐㄧㄥ'), zy('而', 'ㄦˊ'), zy('起', 'ㄑㄧˇ'), zy('亟', 'ㄑㄧˋ'), zy('也', 'ㄧㄝˇ'), '；',
      zy('陽', 'ㄧㄤˊ'), zy('者', 'ㄓㄜˇ'), '，',
      zy('衛', 'ㄨㄟˋ'), zy('外', 'ㄨㄞˋ'), zy('而', 'ㄦˊ'), zy('為', 'ㄨㄟˊ'), zy('固', 'ㄍㄨˋ'), zy('也', 'ㄧㄝˇ'), '。'
    ],
    plain: '陰的作用是把精收藏好，並隨時供應；陽的作用是護衛在外，讓體表固密。陰陽要分工合作，不能只補一邊。'
  },
  {
    id: 'han-ji-sheng-re',
    title: '寒極生熱，熱極生寒',
    source: '《素問・陰陽應象大論》',
    text: '寒極生熱，熱極生寒。',
    parts: [
      zy('寒', 'ㄏㄢˊ'), zy('極', 'ㄐㄧˊ'), zy('生', 'ㄕㄥ'), zy('熱', 'ㄖㄜˋ'), '，',
      zy('熱', 'ㄖㄜˋ'), zy('極', 'ㄐㄧˊ'), zy('生', 'ㄕㄥ'), zy('寒', 'ㄏㄢˊ'), '。'
    ],
    plain: '寒到極點會轉出熱象，熱到極點會轉出寒象。陰陽會在極端處互相轉化，所以不能只看一時的表面寒熱。'
  },
  {
    id: 'yang-mi-nai-gu',
    title: '凡陰陽之要，陽密乃固',
    source: '《素問・生氣通天論》',
    text: '凡陰陽之要，陽密乃固。',
    parts: [
      zy('凡', 'ㄈㄢˊ'), zy('陰', 'ㄧㄣ'), zy('陽', 'ㄧㄤˊ'), zy('之', 'ㄓ'), zy('要', 'ㄧㄠˋ'), '，',
      zy('陽', 'ㄧㄤˊ'), zy('密', 'ㄇㄧˋ'), zy('乃', 'ㄋㄞˇ'), zy('固', 'ㄍㄨˋ'), '。'
    ],
    plain: '陰陽關係的要點，在於陽氣能夠密固。後面就接到「陰平陽祕，精神乃治」：陰要平和，陽要守得住。'
  },
  {
    id: 'feng-bai-bing-zhang',
    title: '風者，百病之長也',
    source: '《素問・風論》',
    text: '風者，百病之長也，至其變化乃為他病也。',
    parts: [
      zy('風', 'ㄈㄥ'), zy('者', 'ㄓㄜˇ'), '，',
      zy('百', 'ㄅㄞˇ'), zy('病', 'ㄅㄧㄥˋ'), zy('之', 'ㄓ'), zy('長', 'ㄓㄤˇ'), zy('也', 'ㄧㄝˇ'), '，',
      zy('至', 'ㄓˋ'), zy('其', 'ㄑㄧˊ'), zy('變', 'ㄅㄧㄢˋ'), zy('化', 'ㄏㄨㄚˋ'), zy('乃', 'ㄋㄞˇ'), zy('為', 'ㄨㄟˊ'), zy('他', 'ㄊㄚ'), zy('病', 'ㄅㄧㄥˋ'), zy('也', 'ㄧㄝˇ'), '。'
    ],
    plain: '風是百病的先導，等它再變化，就轉成其他各種病。所以外感常從風邪說起，但不能把所有後續的病都只當成「風」來治。'
  }
];

/** 難字注音（循行文只用這些，其餘本字不加 ruby，以免手機太密）。 */
export const PASSAGE_ZHUYIN = {
  '臑': 'ㄋㄠˋ',
  '缺': 'ㄑㄩㄝ',
  '盆': 'ㄆㄣˊ',
  '髃': 'ㄩˊ',
  '頰': 'ㄐㄧㄚˊ',
  '挾': 'ㄒㄧㄝˊ',
  '頞': 'ㄜˋ',
  '頤': 'ㄧˊ',
  '髀': 'ㄅㄧˋ',
  '臏': 'ㄅㄧㄣˋ',
  '脛': 'ㄐㄧㄥˋ',
  '跗': 'ㄈㄨ',
  '腨': 'ㄕㄨㄢˋ',
  '踹': 'ㄕㄨㄢˋ',
  '膕': 'ㄍㄨㄛˊ',
  '膂': 'ㄌㄩˇ',
  '眥': 'ㄗˋ',
  '䪼': 'ㄓㄨㄛˊ',
  '膻': 'ㄉㄢˋ',
  '頷': 'ㄏㄢˋ',
  '焞': 'ㄊㄨㄣ',
  '頏': 'ㄏㄤˊ',
  '顙': 'ㄙㄤˇ',
  '俛': 'ㄈㄨˇ',
  '癃': 'ㄌㄨㄥˊ',
  '飧': 'ㄙㄨㄣ',
  '絡': 'ㄌㄨㄛˋ',
  '屬': 'ㄕㄨˇ',
  '循': 'ㄒㄩㄣˊ',
  '膈': 'ㄍㄜˊ',
  '腋': 'ㄧㄝˋ',
  '廉': 'ㄌㄧㄢˊ',
  '魚': 'ㄩˊ',
  '際': 'ㄐㄧˋ',
  '巔': 'ㄉㄧㄢ',
  '髆': 'ㄅㄛˊ',
  '胛': 'ㄐㄧㄚˇ',
  '踝': 'ㄏㄨㄞˊ',
  '跟': 'ㄍㄣ',
  '臍': 'ㄑㄧˊ',
  '嚨': 'ㄌㄨㄥˊ',
  '腕': 'ㄨㄢˋ',
  '肘': 'ㄓㄡˇ',
  '項': 'ㄒㄧㄤˋ',
  '額': 'ㄜˊ',
  '顱': 'ㄌㄨˊ',
  '歧': 'ㄑㄧˊ',
  '厭': 'ㄧㄢˋ',
  '季': 'ㄐㄧˋ',
  '脇': 'ㄒㄧㄝˊ',
  '輔': 'ㄈㄨˇ',
  '叢': 'ㄘㄨㄥˊ',
  '器': 'ㄑㄧˋ',
  '注': 'ㄓㄨˋ'
};

function passageRuby(text) {
  const parts = [];
  for (const ch of text) {
    const tone = PASSAGE_ZHUYIN[ch];
    if (tone) parts.push(zy(ch, tone));
    else parts.push(ch);
  }
  return rubyHtml(parts);
}

/**
 * 十二經《靈樞・經脈》循行原文（至「是動則病」之前）。
 * 任、督不在本篇十二經條目中，見 REN_DU_NOTE。
 */
export const JINGMAI_PASSAGES = {
  LU: {
    id: 'LU',
    name: '手太陰肺經',
    short: '肺經',
    source: '《靈樞・經脈》',
    text: '肺手太陰之脈，起於中焦，下絡大腸，還循胃口，上膈，屬肺，從肺系橫出腋下，下循臑內，行少陰、心主之前，下肘中，循臂內上骨下廉，入寸口，上魚，循魚際，出大指之端。其支者，從腕後直出次指內廉，出其端。',
    plain: '肺經從中焦出發，向下聯絡大腸，再繞回胃口，上膈歸於肺；沿喉嚨橫出腋下，走手臂內側前方，經肘、寸口、魚際，到拇指端。支脈從腕後走到食指內側，交接手陽明大腸經。'
  },
  LI: {
    id: 'LI',
    name: '手陽明大腸經',
    short: '大腸經',
    source: '《靈樞・經脈》',
    text: '大腸手陽明之脈，起於大指次指之端，循指上廉，出合谷兩骨之間，上入兩筋之中，循臂上廉，入肘外廉，上臑外前廉，上肩，出髃骨之前廉，上出於柱骨之會上，下入缺盆，絡肺，下膈，屬大腸。其支者，從缺盆上頸，貫頰，入下齒中，還出挾口，交人中，左之右，右之左，上挾鼻孔。',
    plain: '大腸經從食指端起，經合谷、臂外側、肩、髃骨，入缺盆，絡肺、下膈，歸於大腸。支脈從缺盆上頸穿頰入下齒，繞出口旁，在人中左右交叉，夾著鼻孔上行。'
  },
  ST: {
    id: 'ST',
    name: '足陽明胃經',
    short: '胃經',
    source: '《靈樞・經脈》',
    text: '胃足陽明之脈，起於鼻，交頞中，旁納太陽之脈，下循鼻外，入上齒中，還出挾口，環唇，下交承漿，卻循頤後下廉，出大迎，循頰車，上耳前，過客主人，循髮際，至額顱。其支者，從大迎前下人迎，循喉嚨，入缺盆，下膈，屬胃，絡脾。其直者，從缺盆下乳內廉，下挾臍，入氣街中。其支者，起於胃口，下循腹裏，下至氣街中而合，以下髀關，抵伏兔，下膝臏中，下循脛外廉，下足跗，入中指內間。其支者，下廉三寸而別，下入中指外間。其支者，別跗上，入大指間，出其端。',
    plain: '胃經從鼻旁交會於鼻根，夾口環唇，經頰車上到額顱。一條支脈入缺盆，下膈屬胃絡脾；直行的從缺盆下乳、夾臍到氣街，再沿大腿前、膝、小腿外側走到足背、中趾。另有分支到中趾外側，以及足背到大趾，交接脾經。'
  },
  SP: {
    id: 'SP',
    name: '足太陰脾經',
    short: '脾經',
    source: '《靈樞・經脈》',
    text: '脾足太陰之脈，起於大指之端，循指內側白肉際，過核骨後，上內踝前廉，上踹內，循脛骨後，交出厥陰之前，上膝股內前廉，入腹，屬脾，絡胃，上膈，挾咽，連舌本，散舌下。其支者，復從胃別上膈，注心中。',
    plain: '脾經從大趾端內側上行，過內踝、小腿內側，在內踝上八寸處交到肝經前方，入腹屬脾絡胃，上膈夾咽，連到舌根、散於舌下。支脈再從胃上膈，注入心中，交接心經。「踹」與「腨」通，指小腿肚。'
  },
  HT: {
    id: 'HT',
    name: '手少陰心經',
    short: '心經',
    source: '《靈樞・經脈》',
    text: '心手少陰之脈，起於心中，出屬心系，下膈，絡小腸。其支者，從心系上挾咽，繫目系。其直者，復從心系卻上肺，下出腋下，下循臑內後廉，行手太陰、心主之後，下肘內，循臂內後廉，抵掌後銳骨之端，入掌內後廉，循小指之內出其端。',
    plain: '心經從心中出發，沿心系下膈聯絡小腸。一條支脈夾咽連到目系；直行的再上肺、出腋下，走手臂內側後方（在肺經、心包經之後），經肘內到小指內側端。'
  },
  SI: {
    id: 'SI',
    name: '手太陽小腸經',
    short: '小腸經',
    source: '《靈樞・經脈》',
    text: '小腸手太陽之脈，起於小指之端，循手外側，上腕，出踝中，直上循臂骨下廉，出肘內側兩筋之間，上循臑外後廉，出肩解，繞肩胛，交肩上，入缺盆，絡心，循咽下膈，抵胃，屬小腸。其支者，從缺盆循頸，上頰，至目銳眥，卻入耳中。其支者，別頰，上䪼，抵鼻，至目內眥，斜絡於顴。',
    plain: '小腸經從小指端沿手背外側上行，經腕、肘後、肩胛，入缺盆絡心，下膈抵胃，歸於小腸。一支從缺盆上頸到外眼角、入耳；另一支到顴、鼻，抵達內眼角，交接膀胱經。'
  },
  BL: {
    id: 'BL',
    name: '足太陽膀胱經',
    short: '膀胱經',
    source: '《靈樞・經脈》',
    text: '膀胱足太陽之脈，起於目內眥，上額，交巔。其支者，從巔至耳上角。其直者，從巔入絡腦，還出別下項，循肩髆內，挾脊，抵腰中，入循膂，絡腎，屬膀胱。其支者，從腰中下挾脊，貫臀，入膕中。其支者，從髆內左右別下貫胛，挾脊內，過髀樞，循髀外，從後廉下合膕中，以下貫腨內，出外踝之後，循京骨，至小指外側。',
    plain: '膀胱經從內眼角上額交會於巔頂，入絡腦後下項，夾脊到腰，絡腎、屬膀胱。腰部分支貫臀到膝膕；另一支從肩胛夾脊下行，在膕窩會合，再經小腿肚、外踝後、京骨，走到小趾外側。'
  },
  KI: {
    id: 'KI',
    name: '足少陰腎經',
    short: '腎經',
    source: '《靈樞・經脈》',
    text: '腎足少陰之脈，起於小指之下，斜走足心，出於然谷之下，循內踝之後，別入跟中，以上腨內，出膕內廉，上股內後廉，貫脊，屬腎，絡膀胱。其直者，從腎上貫肝膈，入肺中，循喉嚨，挾舌本。其支者，從肺出絡心，注胸中。',
    plain: '腎經從小趾下斜走足心，出然谷，經內踝後入跟，上小腿內側、股內後側，貫脊屬腎絡膀胱。直行的從腎上貫肝膈入肺，沿喉嚨夾舌本；支脈從肺絡心，注入胸中，交接心包經。'
  },
  PC: {
    id: 'PC',
    name: '手厥陰心包經',
    short: '心包經',
    source: '《靈樞・經脈》',
    text: '心主手厥陰心包絡之脈，起於胸中，出屬心包絡，下膈，歷絡三焦。其支者，循胸出脇，下腋三寸，上抵腋下，循臑內，行太陰、少陰之間，入肘中，下臂行兩筋之間，入掌中，循中指出其端。其支者，別掌中，循小指次指出其端。',
    plain: '心包經從胸中出發，屬心包絡，下膈依次聯絡上中下三焦。支脈從胸出脇、到腋下，走手臂內側（在肺經與心經中間），經肘、兩筋之間入掌，到中指端；另有分支從掌到無名指端，交接三焦經。'
  },
  TE: {
    id: 'TE',
    name: '手少陽三焦經',
    short: '三焦經',
    source: '《靈樞・經脈》',
    text: '三焦手少陽之脈，起於小指次指之端，上出兩指之間，循手表腕，出臂外兩骨之間，上貫肘，循臑外，上肩而交出足少陽之後，入缺盆，布膻中，散絡心包，下膈，循屬三焦。其支者，從膻中上出缺盆，上項，繫耳後，直上出耳上角，以屈下頰至䪼。其支者，從耳後入耳中，出走耳前，過客主人前，交頰，至目銳眥。',
    plain: '三焦經從無名指端沿手背（「手表」指手的外側，不是現代的手錶）上行，經臂外側、肩，入缺盆，散布膻中，絡心包、下膈，歸於三焦。一支從膻中上項繞耳到頰；另一支從耳後入耳、出耳前，到外眼角，交接膽經。'
  },
  GB: {
    id: 'GB',
    name: '足少陽膽經',
    short: '膽經',
    source: '《靈樞・經脈》',
    text: '膽足少陽之脈，起於目銳眥，上抵頭角，下耳後，循頸，行手少陽之前，至肩上，卻交出手少陽之後，入缺盆。其支者，從耳後入耳中，出走耳前，至目銳眥後。其支者，別銳眥，下大迎，合於手少陽，抵於䪼，下加頰車，下頸，合缺盆，以下胸中，貫膈，絡肝，屬膽，循脇裏，出氣街，繞毛際，橫入髀厭中。其直者，從缺盆下腋，循胸，過季脇，下合髀厭中，以下循髀陽，出膝外廉，下外輔骨之前，直下抵絕骨之端，下出外踝之前，循足跗上，入小指次指之間。其支者，別跗上，入大指之間，循大指歧骨內出其端，還貫爪甲，出三毛。',
    plain: '膽經從外眼角上到頭角，繞耳後、頸、肩，入缺盆。有分支入耳、到外眼角；另一支下面合入缺盆，貫膈絡肝屬膽，沿脇到髀厭。直行的從缺盆下腋、過季脇，沿大腿外側、膝外、外踝前走到足背、第四趾；再有分支到大趾端，交接肝經。'
  },
  LR: {
    id: 'LR',
    name: '足厥陰肝經',
    short: '肝經',
    source: '《靈樞・經脈》',
    text: '肝足厥陰之脈，起於大指叢毛之際，上循足跗上廉，去內踝一寸，上踝八寸，交出太陰之後，上膕內廉，循股陰，入毛中，過陰器，抵小腹，挾胃，屬肝，絡膽，上貫膈，布脇肋，循喉嚨之後，上入頏顙，連目系，上出額，與督脈會於巔。其支者，從目系下頰裏，環唇內。其支者，復從肝別，貫膈，上注肺。',
    plain: '肝經從大趾叢毛處沿足背上行，內踝上八寸交到脾經後方，經膝內、股內，過陰器到小腹，夾胃屬肝絡膽，貫膈布於脇肋，沿喉嚨後上行到頏顙（鼻咽處）、連目系，出額與督脈會於巔頂。一支從目系下頰環繞唇內；另一支從肝別出貫膈，上注於肺，循環再交肺經。'
  }
};

export const REN_DU_NOTE = {
  GV: {
    id: 'GV',
    name: '督脈',
    short: '督脈',
    source: '《靈樞・經脈》未載十二經以外的循行',
    text: '',
    plain: '《靈樞・經脈》所載是十二經脈循行。督脈的路線見於《素問・骨空論》等篇，這裡不另行撰寫，以免混進經脈篇。'
  },
  CV: {
    id: 'CV',
    name: '任脈',
    short: '任脈',
    source: '《靈樞・經脈》未載十二經以外的循行',
    text: '',
    plain: '《靈樞・經脈》所載是十二經脈循行。任脈的路線見於《素問・骨空論》等篇，這裡不另行撰寫，以免混進經脈篇。'
  }
};

export function passageFor(meridianId) {
  if (!meridianId) return null;
  if (JINGMAI_PASSAGES[meridianId]) return JINGMAI_PASSAGES[meridianId];
  if (REN_DU_NOTE[meridianId]) return REN_DU_NOTE[meridianId];
  return null;
}

export function shouldShowPassageCard(filter) {
  if (!filter || filter.mode !== 'meridian') return false;
  return !!filter.meridian;
}

export function passageCardHtml(filter) {
  if (!shouldShowPassageCard(filter)) return '';
  const row = passageFor(filter.meridian);
  if (!row) return '';
  const hasText = !!row.text;
  return (
    '<div class="pt-2f-neijing-card-head">' +
    '<div class="pt-2f-neijing-card-title">' + esc(row.short || row.name) +
    '<span class="pt-2f-neijing-card-sub">' + esc(row.name) + '</span></div>' +
    '<button type="button" class="pt-2f-card-close" data-pt-2f-neijing-close aria-label="關閉經絡原文">×</button></div>' +
    '<div class="pt-2f-neijing-card-body">' +
    '<p class="pt-2f-neijing-source">' + esc(row.source) + '</p>' +
    (hasText ? '<p class="pt-2f-neijing-passage">' + passageRuby(row.text) + '</p>' : '') +
    '<p class="pt-2f-neijing-plain"><b>白話</b>' + esc(row.plain) + '</p></div>'
  );
}

export function taipeiYmd(date) {
  const d = date instanceof Date ? date : new Date(date || Date.now());
  const parts = new Intl.DateTimeFormat('en-US', {
    timeZone: ZIWU_TZ,
    year: 'numeric',
    month: 'numeric',
    day: 'numeric'
  }).formatToParts(d);
  const map = {};
  for (const p of parts) {
    if (p.type === 'year' || p.type === 'month' || p.type === 'day') map[p.type] = Number(p.value);
  }
  return { year: map.year, month: map.month, day: map.day };
}

/** 臺北曆日對應的 UTC 日序，只用來穩定取模，不代表天文儒略日。 */
export function taipeiDayNumber(date) {
  const { year, month, day } = taipeiYmd(date);
  return Math.floor(Date.UTC(year, month - 1, day) / 86400000);
}

export function dailyQuoteIndex(date, quotes) {
  const list = quotes || NEIJING_QUOTES;
  const n = list.length;
  if (!n) return 0;
  const num = taipeiDayNumber(date);
  return ((num % n) + n) % n;
}

export function dailyQuoteAt(date, quotes) {
  const list = quotes || NEIJING_QUOTES;
  return list[dailyQuoteIndex(date, list)] || null;
}

/** 去掉標點後，標題若整段出現在引文裡，就視為重複。 */
export function quoteTitleDuplicatesText(title, text) {
  const t = String(title || '').replace(/[，。；？、,.!?;:\s「」『』《》]+/g, '');
  const q = String(text || '').replace(/[，。；？、,.!?;:\s「」『』《》]+/g, '');
  return t.length > 0 && q.indexOf(t) !== -1;
}

function quoteArticleHtml(q, opts) {
  const featured = typeof opts === 'object' && opts ? !!opts.featured : !!opts;
  const label = typeof opts === 'object' && opts && 'label' in opts
    ? opts.label
    : (featured ? '今日一句' : '');
  const hideTitle = featured || quoteTitleDuplicatesText(q.title, q.text);
  return (
    '<article class="pt-2f-neijing-quote' + (featured ? ' is-daily' : '') + '" data-quote-id="' +
    esc(q.id) + '"' + (featured ? ' data-pt-2f-daily-quote' : '') + '>' +
    (label ? '<p class="pt-2f-neijing-daily-label">' + esc(label) + '</p>' : '') +
    (hideTitle ? '' : '<h3 class="pt-2f-neijing-quote-title">' + esc(q.title) + '</h3>') +
    '<p class="pt-2f-neijing-quote-text"' +
    (label ? ' aria-label="' + esc(q.text) + '"' : '') + '>' +
    rubyHtml(q.parts) + '</p>' +
    '<p class="pt-2f-neijing-source">' + esc(q.source) + '</p>' +
    '<p class="pt-2f-neijing-plain"><b>白話</b>' + esc(q.plain) + '</p>' +
    '</article>'
  );
}

export function quoteListHtml(date, index) {
  const list = NEIJING_QUOTES;
  const n = list.length;
  const dailyIdx = dailyQuoteIndex(date, list);
  const idx = Number.isInteger(index) && n ? ((index % n) + n) % n : dailyIdx;
  const q = n ? list[idx] : null;
  const featured = !!q && idx === dailyIdx;
  const label = featured ? '今日一句' : '內經一句';
  const pos = n ? (idx + 1) + ' / ' + n : '0 / 0';
  return (
    '<div class="pt-2f-neijing-shelf-head">' +
    '<div class="pt-2f-neijing-shelf-title">黃帝內經・竹簡</div>' +
    '<button type="button" class="pt-2f-card-close" data-pt-2f-shelf-close aria-label="關閉竹簡">×</button></div>' +
    '<div class="pt-2f-neijing-shelf-body">' +
    '<p class="pt-2f-neijing-note">' + esc(NEIJING_SOURCE_NOTE) + '</p>' +
    (q ? '<div class="pt-2f-neijing-daily">' + quoteArticleHtml(q, { featured: featured, label: label }) + '</div>' : '') +
    '</div>' +
    '<div class="pt-2f-neijing-quote-actions">' +
    '<p class="pt-2f-neijing-quote-pos" aria-live="polite">' + esc(pos) + '</p>' +
    '<button type="button" class="pt-2f-neijing-next" data-pt-2f-quote-next>換一句</button>' +
    '</div>'
  );
}

/** 下一句索引，依序前進並繞回開頭；句子多於一句時不會停在同一句。 */
export function nextQuoteIndex(currentIndex, date, quotes) {
  const list = quotes || NEIJING_QUOTES;
  const n = list.length;
  if (n <= 1) return 0;
  const fallback = dailyQuoteIndex(date, list);
  const cur = Number.isInteger(currentIndex) ? ((currentIndex % n) + n) % n : fallback;
  return (cur + 1) % n;
}

/** 子午流注納子法：十二經納支。這是後世針灸時辰對應，不是內經原文。 */
export const ZIWU_PERIODS = [
  { branch: '子', branchZy: 'ㄗˇ', startHour: 23, endHour: 1, meridianId: 'GB', short: '膽經', name: '足少陽膽經' },
  { branch: '丑', branchZy: 'ㄔㄡˇ', startHour: 1, endHour: 3, meridianId: 'LR', short: '肝經', name: '足厥陰肝經' },
  { branch: '寅', branchZy: 'ㄧㄣˊ', startHour: 3, endHour: 5, meridianId: 'LU', short: '肺經', name: '手太陰肺經' },
  { branch: '卯', branchZy: 'ㄇㄠˇ', startHour: 5, endHour: 7, meridianId: 'LI', short: '大腸經', name: '手陽明大腸經' },
  { branch: '辰', branchZy: 'ㄔㄣˊ', startHour: 7, endHour: 9, meridianId: 'ST', short: '胃經', name: '足陽明胃經' },
  { branch: '巳', branchZy: 'ㄙˋ', startHour: 9, endHour: 11, meridianId: 'SP', short: '脾經', name: '足太陰脾經' },
  { branch: '午', branchZy: 'ㄨˇ', startHour: 11, endHour: 13, meridianId: 'HT', short: '心經', name: '手少陰心經' },
  { branch: '未', branchZy: 'ㄨㄟˋ', startHour: 13, endHour: 15, meridianId: 'SI', short: '小腸經', name: '手太陽小腸經' },
  { branch: '申', branchZy: 'ㄕㄣ', startHour: 15, endHour: 17, meridianId: 'BL', short: '膀胱經', name: '足太陽膀胱經' },
  { branch: '酉', branchZy: 'ㄧㄡˇ', startHour: 17, endHour: 19, meridianId: 'KI', short: '腎經', name: '足少陰腎經' },
  { branch: '戌', branchZy: 'ㄒㄩ', startHour: 19, endHour: 21, meridianId: 'PC', short: '心包經', name: '手厥陰心包經' },
  { branch: '亥', branchZy: 'ㄏㄞˋ', startHour: 21, endHour: 23, meridianId: 'TE', short: '三焦經', name: '手少陽三焦經' }
];

export const ZIWU_TZ = 'Asia/Taipei';

export function taipeiHourMinute(date) {
  const d = date instanceof Date ? date : new Date(date);
  const parts = new Intl.DateTimeFormat('en-US', {
    timeZone: ZIWU_TZ,
    hour: 'numeric',
    minute: 'numeric',
    hourCycle: 'h23'
  }).formatToParts(d);
  const map = {};
  for (const p of parts) {
    if (p.type === 'hour' || p.type === 'minute') map[p.type] = Number(p.value);
  }
  return { hour: map.hour, minute: map.minute };
}

/** 子時 23:00–01:00 跨日：hour 23 與 0 都是子。 */
export function ziwuIndexForHour(hour) {
  const h = ((Number(hour) % 24) + 24) % 24;
  return Math.floor(((h + 1) % 24) / 2);
}

export function ziwuPeriodAt(date) {
  const { hour, minute } = taipeiHourMinute(date || new Date());
  const index = ziwuIndexForHour(hour);
  const period = ZIWU_PERIODS[index];
  return { ...period, index, hour, minute };
}

export function formatZiwuRange(period) {
  const pad = (n) => String(n).padStart(2, '0');
  if (period.branch === '子') return '23:00–01:00';
  return pad(period.startHour) + ':00–' + pad(period.endHour) + ':00';
}

/**
 * 牆上時鐘指針角度（canvas／直角座標，0 在 3 點鐘、順時針為正）。
 * 23:00（子時起）在子格前緣，00:00 正指子；順時針一圈為一晝夜。
 */
export function ziwuHandAngle(dateOrPeriod) {
  let hour;
  let minute;
  if (dateOrPeriod && Number.isFinite(dateOrPeriod.hour) && Number.isFinite(dateOrPeriod.minute)) {
    hour = dateOrPeriod.hour;
    minute = dateOrPeriod.minute;
  } else {
    const hm = taipeiHourMinute(dateOrPeriod || new Date());
    hour = hm.hour;
    minute = hm.minute;
  }
  const minutes = (((hour * 60 + minute) - 23 * 60) + 24 * 60) % (24 * 60);
  return (minutes / 1440) * Math.PI * 2 - Math.PI / 2 - Math.PI / 12;
}

export function hasPinyin(s) {
  return PINYIN_RE.test(String(s || ''));
}

export function neijingCorpusHasPinyin() {
  const blobs = [NEIJING_SOURCE_NOTE, REN_DU_NOTE.GV.plain, REN_DU_NOTE.CV.plain];
  for (const q of NEIJING_QUOTES) blobs.push(q.title, q.source, q.text, q.plain, ...q.parts.map((p) => (typeof p === 'string' ? p : p.ch + p.zy)));
  for (const row of Object.values(JINGMAI_PASSAGES)) blobs.push(row.name, row.text, row.plain, row.source);
  for (const p of ZIWU_PERIODS) blobs.push(p.branch, p.branchZy, p.short, p.name);
  for (const [ch, zy] of Object.entries(PASSAGE_ZHUYIN)) blobs.push(ch, zy);
  return blobs.some(hasPinyin);
}
