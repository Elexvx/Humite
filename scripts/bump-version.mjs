#!/usr/bin/env node
import fs from "node:fs";
import path from "node:path";

const rawVersion = process.argv[2];
if (!rawVersion) {
  console.error("Usage: node scripts/bump-version.mjs <version>");
  process.exit(1);
}

const version = rawVersion.trim().replace(/^[vV]/, "");
if (!/^\d+\.\d+\.\d+(?:-[0-9A-Za-z.-]+)?$/.test(version)) {
  console.error(`Invalid SemVer version: "${rawVersion}"`);
  process.exit(1);
}

const rootDir = path.resolve(import.meta.dirname, "..");

function updateJsonVersion(relPath) {
  const fullPath = path.join(rootDir, relPath);
  const raw = fs.readFileSync(fullPath, "utf8");
  const parsed = JSON.parse(raw);
  parsed.version = version;
  fs.writeFileSync(fullPath, `${JSON.stringify(parsed, null, 2)}\n`, "utf8");
  console.log(`Updated ${relPath} -> ${version}`);
}

function updateFile(relPath, replacer) {
  const fullPath = path.join(rootDir, relPath);
  const before = fs.readFileSync(fullPath, "utf8");
  const after = replacer(before);
  if (before === after) {
    throw new Error(`No version pattern matched in ${relPath}`);
  }
  fs.writeFileSync(fullPath, after, "utf8");
  console.log(`Updated ${relPath} -> ${version}`);
}

updateJsonVersion("package.json");
updateJsonVersion("apps/web/package.json");

updateFile("apps/server/pom.xml", (text) =>
  text.replace(
    /(<artifactId>humite<\/artifactId>\s*<version>)([^<]+)(<\/version>)/,
    `$1${version}$3`,
  ),
);

updateFile("fnos/manifest", (text) =>
  text.replace(/^version=.*$/m, `version=${version}`),
);

updateFile("README.md", (text) =>
  text.replace(
    /https:\/\/img\.shields\.io\/badge\/Version-v[^-\s]+-D97706/,
    `https://img.shields.io/badge/Version-v${version}-D97706`,
  ),
);

updateFile("tests/e2e-2fa/lib/config.mjs", (text) =>
  text.replace(
    /apps\/server\/target\/humite-[^']+\.jar/g,
    `apps/server/target/humite-${version}.jar`,
  ),
);
