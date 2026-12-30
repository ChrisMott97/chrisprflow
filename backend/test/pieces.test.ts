import { describe, expect, it } from "vitest";
import { joinPieces, splitForCleanup } from "../src/pieces";

/** Sentences of 100 characters each, numbered so that a lost or moved one shows. */
const sentences = (n: number, from = 0) =>
  Array.from({ length: n }, (_, i) => `Item ${String(i + from).padStart(3, "0")} ${"word ".repeat(17)}end.`.padEnd(100, "x").slice(0, 99) + ".");
const words = (s: string) => s.split(/\s+/).filter(Boolean);

describe("splitForCleanup", () => {
  it("leaves a note of up to 1,800 characters whole", () => {
    const raw = "a".repeat(100).concat(" ", "b".repeat(1699));
    expect(raw.length).toBe(1800);
    expect(splitForCleanup(raw)).toEqual([raw]);
  });

  it("splits a longer note into even pieces at sentence ends", () => {
    const pieces = splitForCleanup(sentences(42).join(" "));
    expect(pieces).toHaveLength(3);
    for (const p of pieces) {
      expect(p.startsWith("Item ")).toBe(true);
      expect(p.endsWith(".")).toBe(true);
      expect(p.length).toBeGreaterThan(900);
      expect(p.length).toBeLessThan(1500);
    }
  });

  it("keeps every word, in order", () => {
    for (const n of [19, 30, 57, 100, 200]) {
      const raw = sentences(n).join(" ");
      expect(words(splitForCleanup(raw).join(" "))).toEqual(words(raw));
    }
  });

  it("never makes more than six pieces", () => {
    expect(splitForCleanup(sentences(300).join(" "))).toHaveLength(6);
  });

  // Each of these starts exactly where the even split would fall, in the middle of 20 sentences.
  it.each([
    "Scratch that, make it Thursday.",
    "No, sorry, the first of November.",
    "No wait, the other one.",
    "Actually no, a medium one.",
    "Sorry, I mean the big van.",
    "I mean the blue one.",
    "Wait, the fourth.",
    "Second, call the bank.",
    "Thirdly, buy paint.",
    "Bullet, milk.",
    "New line, then the address.",
    "New paragraph.",
    "Um, no, the blue one.",
    "Oh, wait, the fifth.",
    "And third, call Bob.",
    "Finally, lock the door.",
  ])("does not start a piece with %j", (line) => {
    const raw = [...sentences(10), line, ...sentences(10, 10)].join(" ");
    const pieces = splitForCleanup(raw);
    expect(pieces).toHaveLength(2);
    expect(pieces.some((p) => p.startsWith(line))).toBe(false);
    expect(words(pieces.join(" "))).toEqual(words(raw));
  });

  it("does not end a piece with a spoken line break", () => {
    for (const line of ["New paragraph.", "And that is that, new line."]) {
      // One sentence later than above, so the even split falls right after the command.
      const pieces = splitForCleanup([...sentences(10), line, ...sentences(10, 10)].join(" "));
      expect(pieces.some((p) => p.endsWith(line))).toBe(false);
    }
  });

  it("splits between words when there are no sentences", () => {
    const raw = "word ".repeat(600).trim();
    const pieces = splitForCleanup(raw);
    expect(pieces.length).toBeGreaterThan(1);
    expect(words(pieces.join(" "))).toEqual(words(raw));
    for (const p of pieces) expect(p.length).toBeLessThan(2000);
  });

  it("loses nothing from text without spaces", () => {
    const chinese = "今天我们去公园散步然后回家吃饭。".repeat(150);
    expect(splitForCleanup(chinese).join("")).toBe(chinese);
    const glitch = `${"word ".repeat(300)}${"a".repeat(900)}${" word".repeat(300)}`;
    expect(words(splitForCleanup(glitch).join(" "))).toEqual(words(glitch));
  });

  it("does not take a decimal point or an abbreviation dot inside a word for a sentence end", () => {
    const raw = "It is 3.5 metres and costs 1.20 at shop.example.com today ".repeat(40).trim();
    expect(splitForCleanup(raw).join(" ")).toBe(raw);
  });
});

describe("joinPieces", () => {
  it("joins sentences with a space", () => {
    expect(joinPieces(["One.", "Two."])).toBe("One. Two.");
  });
  it("keeps a list that crosses the join as a list", () => {
    expect(joinPieces(["To buy:\n- milk", "- eggs\n- tea"])).toBe("To buy:\n- milk\n- eggs\n- tea");
    expect(joinPieces(["1. Call Ann", "2. Call Bob"])).toBe("1. Call Ann\n2. Call Bob");
  });
  it("starts a new line after a list", () => {
    expect(joinPieces(["To buy:\n- milk", "Then go home."])).toBe("To buy:\n- milk\nThen go home.");
  });
});
