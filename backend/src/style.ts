// How the text of a dictation is written. The model cleans the words, with prompt/style-chat.md added for a chat style
// and prompt/style-very-short.md for the very short one. What has to be the same every time is done here: the
// shortenings, the word I, the last full stop.
// prompt/run.ts uses this file too, so it must not import anything that only Wrangler can load.

export type Style = "normal" | "short" | "very_short";

export function parseStyle(value: string | null): Style {
  return value === "short" || value === "very_short" ? value : "normal";
}

/** What Chris writes shorter. A new shortening goes here. */
const SHORTER: { said: RegExp; write: string; styles: Style[] }[] = [
  { said: /\bby the way\b,?/gi, write: "btw", styles: ["short", "very_short"] },
  { said: /\bokay\b,?/gi, write: "ok", styles: ["short", "very_short"] },
  { said: /\bwhat do you mean\b/gi, write: "wdym", styles: ["very_short"] },
  { said: /\bI (?:don['’]?t|do not) know\b/gi, write: "idk", styles: ["very_short"] },
  { said: /\bbecause\b/gi, write: "bc", styles: ["very_short"] },
  { said: /\bnew year['’]?s eve\b/gi, write: "NYE", styles: ["very_short"] },
];

// A very short sentence starts with a small letter, unless its first word is a name. Only the model can tell a name, but
// these never are one, so they do not depend on it. Not "will", "may" and the like, which can be.
const NEVER_A_NAME = new Set(
  ("a about actually after all also an and any anyway are as at be been before both btw but by can could did do does even every for from " +
    "get go good got great had has have he hello her here hey hi his how if in is it its just last let like long look maybe me my " +
    "next nice no nope not now of oh ok on once one only or our out please probably really right see she should so some sorry still " +
    "sure thank thanks that the their then there these they think this those though to too two up was we well were what when where " +
    "which while who why with would wow yeah yep yes yesterday you your").split(" "),
);
const FIRST_WORD = /((?:^|\n)\s*(?:- |\d+\. )?|[.?!]\s+)([A-Z][a-z]*(?:['’][a-z]+)?)\b/g;

function smallFirstLetter(match: string, before: string, word: string): string {
  const plain = word.toLowerCase().replace(/['’]\w+$/, "");
  // "don't", "can't": a name never ends like that.
  return NEVER_A_NAME.has(plain) || /n['’]t$/.test(word) ? before + word.toLowerCase() : match;
}

/** The parts of a style that must not depend on the model. */
export function finishStyle(text: string, style: Style): string {
  if (style === "normal") return text;
  let out = text.replace(/\b(\d{1,2}) o['’]clock\b/gi, "$1");
  // No colons or semicolons, except inside something such as 7:30, a link or :)
  out = out.replace(/[:;](?=\s*(?:\n|$))/g, "").replace(/[:;](?=\s)/g, ",");
  if (style === "very_short") out = out.replace(/,(?= because\b)/gi, "");
  for (const { said, write, styles } of SHORTER) {
    if (styles.includes(style)) out = out.replace(said, (words) => (style === "short" && /^[A-Z]/.test(words) ? write[0].toUpperCase() + write.slice(1) : write));
  }
  out = out.replace(/(?<!\.)\.$/, "");
  if (style === "short") return out;
  return out
    .replace(FIRST_WORD, smallFirstLetter)
    .replace(/\b(?:lol|(?:ha){2,})\b/gi, (laugh) => laugh.toLowerCase())
    .replace(/\bi\b(?!\.\w)/g, "I"); // Also in I'm and I'll. Not the "i" of "i.e.".
}

// Below this many characters an answer may be any amount shorter: a short dictation with a
// self-correction or heavy filler legitimately shrinks by more than half.
const MIN_LENGTH_CHECK_CHARS = 100;

/**
 * Whether the model's answer to [raw], before [finishStyle], has a believable length. Much shorter: something was lost.
 * Much longer: something was added. In a chat style the model was seen to add remarks about the rules, and such a text
 * has little reason to grow, so there the limit is tighter.
 */
export function lengthIsRight(raw: string, text: string, style: Style): boolean {
  if (raw.length >= MIN_LENGTH_CHECK_CHARS && text.length < raw.length * 0.5) return false;
  return text.length <= (style === "normal" ? raw.length * 1.5 : raw.length * 1.1 + 10);
}
