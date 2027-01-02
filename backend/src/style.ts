// How the text of a dictation is written. The model cleans the words, with prompt/style-chat.md added for a chat style.
// What has to be the same every time is done here: the shortenings, the lowercase, the last full stop.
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
];

// Not "we're", "we'll", "he'll" and "she'll": without the apostrophe those are other words.
const NO_APOSTROPHE =
  /\b(?:(?:i|you|they|we)['’]ve|i['’](?:m|ll|d)|(?:you|they)['’]re|(?:it|that|what|he|she|let)['’]s|(?:do|ca|wo|did|does|is|was|are|have|has|could|would|should)n['’]t)\b/gi;

/** The parts of a style that must not depend on the model. */
export function finishStyle(text: string, style: Style): string {
  if (style === "normal") return text;
  let out = text.replace(/\b(\d{1,2}) o['’]clock\b/gi, "$1");
  // No colons or semicolons, except inside something such as 7:30, a link or :)
  out = out.replace(/[:;](?=\s*(?:\n|$))/g, "").replace(/[:;](?=\s)/g, ",");
  if (style === "very_short") out = out.replace(/,(?= because\b)/gi, "");
  for (const { said, write, styles } of SHORTER) {
    if (styles.includes(style)) out = out.replace(said, (words) => (/^[A-Z]/.test(words) ? write[0].toUpperCase() + write.slice(1) : write));
  }
  out = out.replace(/(?<!\.)\.$/, "");
  if (style === "short") return out;
  // Everything lowercase but the word I, also in I'm and I'll. Not the "i" of "i.e.".
  return out.toLowerCase().replace(/\bi\b(?!\.\w)/g, "I").replace(NO_APOSTROPHE, (word) => word.replace(/['’]/, ""));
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
