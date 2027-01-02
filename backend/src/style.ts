// How the text of a dictation is written. The model cleans the words, with prompt/style-chat.md added for a chat style.
// What has to be the same every time is done here: the shortenings, the capitals of very short, the last full stop.
// prompt/run.ts uses this file too, so it must not import anything that only Wrangler can load.

import { isOrdinary } from "./plain-words.ts";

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

// The first word of a sentence or a list item, and the word after it.
const FIRST_WORD = /((?:^|\n)\s*(?:- |\d+\. )?|[.?!]\s+)([A-Z][a-z]*(?:['’][a-z]+)?)\b(?=(?:\s+([\w'’]+))?)/g;

/** The parts of a style that must not depend on the model. */
export function finishStyle(text: string, style: Style): string {
  if (style === "normal") return text;
  let out = text.replace(/\b(\d{1,2}) o['’]clock\b/gi, "$1");
  out = out.replace(/\bha(?:[ ,-]+ha)+\b/gi, (laugh) => laugh.replace(/[ ,-]+/g, "").replace(/(?<=.)H/g, "h"));
  out = out.replace(/\bN\.Y\.E\b(?:\.(?!\s+[A-Z]|$))?/g, "NYE");
  // No colons or semicolons, except inside something such as 7:30, a link or :)
  out = out.replace(/[:;](?=\s*(?:\n|$))/g, "").replace(/[:;](?=\s)/g, ",");
  if (style === "very_short") out = out.replace(/,(?= because\b)/gi, "");
  for (const { said, write, styles } of SHORTER) {
    if (styles.includes(style)) out = out.replace(said, (words) => (style === "short" && /^[A-Z]/.test(words) ? write[0].toUpperCase() + write.slice(1) : write));
  }
  out = out.replace(/(?<!\.)\.$/, "");
  if (style === "short") return out;
  return out
    .replace(FIRST_WORD, (match, before: string, word: string, next = "") =>
      isOrdinary(word, next) ? before + word.toLowerCase() : match)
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
