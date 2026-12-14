import { ALL_BOOK_FORMATS } from "./types";

const BOOK_FORMAT_EXTENSION_PATTERN = new RegExp(
  `\\.(${ALL_BOOK_FORMATS.map((format) => format.toLowerCase()).join("|")})$`,
  "iu",
);

export function stripBookFormatExtension(filename: string): string {
  return filename.replace(BOOK_FORMAT_EXTENSION_PATTERN, "");
}
