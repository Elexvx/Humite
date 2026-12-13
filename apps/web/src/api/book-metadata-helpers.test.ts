import { describe, expect, it } from "vitest";
import {
  normalizeBookIdentifiers,
  normalizeBookRating,
  syncIsbnInIdentifiers,
} from "./book-metadata-helpers";
import { ApiRequestError } from "./errors";

describe("book-metadata-helpers", () => {
  it("normalizes, deduplicates, and validates identifier pairs", () => {
    expect(normalizeBookIdentifiers([
      { type: " ISBN ", value: " 9780132350884 " },
      { type: "ISBN", value: "9780132350884" },
      { type: "", value: "" },
    ])).toEqual([{ type: "ISBN", value: "9780132350884" }]);

    expect(() => normalizeBookIdentifiers([{ type: "ISBN", value: "" }])).toThrow(ApiRequestError);
  });

  it("syncs ISBN updates inside existing identifier lists", () => {
    expect(syncIsbnInIdentifiers([{ type: "DOI", value: "10.1000/1" }], " 9780132350884 ")).toEqual([
      { type: "ISBN", value: "9780132350884" },
      { type: "DOI", value: "10.1000/1" },
    ]);
    expect(syncIsbnInIdentifiers([{ type: "ISBN", value: "old" }, { type: "DOI", value: "10.1000/1" }], "")).toEqual([
      { type: "DOI", value: "10.1000/1" },
    ]);
  });

  it("clamps or discards out-of-range ratings", () => {
    expect(normalizeBookRating(4.6)).toBe(5);
    expect(normalizeBookRating(0)).toBeUndefined();
    expect(normalizeBookRating(6)).toBeUndefined();
    expect(normalizeBookRating(Number.NaN)).toBeUndefined();
  });
});
