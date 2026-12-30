// Splitting a long transcript for cleanup, and putting the cleaned pieces back together.
// prompt/run.ts uses this file too, so it must not import anything that only Wrangler can load.

/** Up to this length a transcript is cleaned whole. */
export const MAX_WHOLE_CHARS = 1800;
export const PIECE_CHARS = 1400;
// A Worker can wait on six requests at once. More would queue, with their time limits already running.
export const MAX_PIECES = 6;

/** Added to the prompt for every piece after the first. */
export const CONTINUED_NOTE = `

This transcript is a later part of a longer dictation and carries on from text you cannot see. Clean it the same way, but its first words are not the opener of the dictation: keep them, even "so" or "okay".`;

// These belong with the sentence before them: a correction needs the words it corrects, and a list item
// needs its list. A spoken line break at either edge of a piece would be lost when the pieces are joined.
const BELONGS_TO_PREVIOUS =
  /^(?:(?:um+|uh+|er+|oh|ah|well|and|but|or)\b[,.]?\s+)*(?:no|sorry|scratch that|actually|i mean|wait|or rather|make that|new line|new paragraph|bullet|next (?:item|bullet)|finally|lastly|(?:second|third|fourth|fifth|sixth|seventh|eighth|ninth|tenth)(?:ly)?|number (?:two|three|four|five|six|seven|eight|nine|ten|\d+))\b/i;
const ENDS_WITH_LINE_BREAK = /\bnew (?:line|paragraph)\W*$/i;

/** Splits text over [MAX_WHOLE_CHARS] into even pieces at sentence ends. Joined with spaces they are the same words. */
export function splitForCleanup(raw: string): string[] {
  if (raw.length <= MAX_WHOLE_CHARS) return [raw];
  const units = unitsOf(raw);
  const total = units.reduce((sum, u) => sum + u.length, 0);
  const count = Math.min(MAX_PIECES, Math.ceil(total / PIECE_CHARS));
  const pieces: string[][] = Array.from({ length: count }, () => []);
  let at = 0;
  for (const unit of units) {
    // A unit goes to the piece that its middle falls in.
    const middle = at + unit.length / 2;
    pieces[Math.min(count - 1, Math.floor((middle / total) * count))].push(unit);
    at += unit.length;
  }
  return pieces.filter((p) => p.length > 0).map((p) => p.join(" "));
}

/** The smallest parts that may be cleaned apart from each other. */
function unitsOf(raw: string): string[] {
  const units: string[] = [];
  for (const sentence of raw.trim().split(/(?<=[.!?])\s+/)) {
    const last = units.length - 1;
    if (last >= 0 && (BELONGS_TO_PREVIOUS.test(sentence) || ENDS_WITH_LINE_BREAK.test(units[last]))) {
      units[last] += ` ${sentence}`;
    } else {
      units.push(sentence);
    }
  }
  return units.flatMap((u) => (u.length > PIECE_CHARS && !/[.!?]\s/.test(u) ? chunksOfWords(u) : [u]));
}

/** For speech that was transcribed without any full stops. */
function chunksOfWords(text: string): string[] {
  const chunks: string[] = [];
  let chunk = "";
  for (const word of text.split(/\s+/)) {
    if (chunk && chunk.length + word.length >= 200) {
      chunks.push(chunk);
      chunk = word;
    } else {
      chunk = chunk ? `${chunk} ${word}` : word;
    }
  }
  return [...chunks, chunk];
}

const LIST_ITEM = /^(?:- |\d+\. )/;

export function joinPieces(pieces: string[]): string {
  return pieces.reduce((text, piece) => {
    const lastLine = text.slice(text.lastIndexOf("\n") + 1);
    return text + (LIST_ITEM.test(piece) || LIST_ITEM.test(lastLine) ? "\n" : " ") + piece;
  });
}
