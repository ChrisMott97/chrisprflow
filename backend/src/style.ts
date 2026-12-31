// How the text of a dictation is written. The words that ask the model for a style are in prompt/style-*.md.
// prompt/run.ts uses this file too, so it must not import anything that only Wrangler can load.

export type Style = "normal" | "short" | "very_short";

export function parseStyle(value: string | null): Style {
  return value === "short" || value === "very_short" ? value : "normal";
}

/** The parts of a style that must not depend on the model. */
export function finishStyle(text: string, style: Style): string {
  if (style === "normal") return text;
  const open = text.replace(/(?<!\.)\.$/, "");
  return style === "very_short" ? open.toLowerCase() : open;
}

/** An answer shorter than this part of the transcript has probably lost something. A shortened text is meant to be shorter. */
export function minLengthRatio(style: Style): number {
  return style === "normal" ? 0.5 : 0.3;
}
