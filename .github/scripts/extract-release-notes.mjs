#!/usr/bin/env node
import fs from "node:fs";

const rawTag = process.argv[2];
const changelogPath = process.argv[3] || "CHANGELOG.md";
const outputPath = process.argv[4];

if (!rawTag) {
  console.error("Usage: node .github/scripts/extract-release-notes.mjs <tag> [changelogPath] [outputPath]");
  process.exit(1);
}

const normalizedTag = rawTag.trim().replace(/^[vV]/, "");
const content = fs.readFileSync(changelogPath, "utf8");
const lines = content.split(/\r?\n/);

const headingPattern = new RegExp(`^##\\s+v?${normalizedTag.replace(/[.*+?^${}()|[\]\\]/g, "\\$&")}(?:\\b|\\s|\\(|$)`, "i");
let startIdx = -1;
for (let i = 0; i < lines.length; i++) {
  if (headingPattern.test(lines[i].trim())) {
    startIdx = i + 1;
    break;
  }
}

if (startIdx < 0) {
  console.error(`No changelog section found for v${normalizedTag} in ${changelogPath}`);
  process.exit(2);
}

let endIdx = lines.length;
for (let i = startIdx; i < lines.length; i++) {
  if (/^##\s+/.test(lines[i].trim())) {
    endIdx = i;
    break;
  }
}

const section = lines.slice(startIdx, endIdx).join("\n").trim();
if (!section) {
  console.error(`Changelog section for v${normalizedTag} is empty`);
  process.exit(2);
}

if (outputPath) {
  fs.writeFileSync(outputPath, `${section}\n`, "utf8");
} else {
  process.stdout.write(`${section}\n`);
}
