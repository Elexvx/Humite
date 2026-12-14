import crypto from "node:crypto";
import fs from "node:fs";
import path from "node:path";
import { createRequire } from "node:module";
import { fileURLToPath } from "node:url";

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const repoRoot = path.resolve(__dirname, "..");
const webRoot = path.join(repoRoot, "apps", "web");
const srcRoot = path.join(webRoot, "src");

const requireFromWeb = createRequire(path.join(webRoot, "package.json"));
const ts = requireFromWeb("typescript");

const CONTRACT_PAIRS = [
  {
    name: "role-permissions.json",
    serverPath: path.join(repoRoot, "apps/server/src/main/resources/role-permissions.json"),
    webPath: path.join(srcRoot, "shared/contracts/role-permissions.json"),
  },
  {
    name: "thema-1.6.json",
    serverPath: path.join(repoRoot, "apps/server/src/main/resources/catalog/thema-1.6.json"),
    webPath: path.join(srcRoot, "shared/contracts/thema-1.6.json"),
  },
];

function sha256File(filePath) {
  return crypto.createHash("sha256").update(fs.readFileSync(filePath)).digest("hex");
}

function collectSourceFiles(dir, out = []) {
  for (const entry of fs.readdirSync(dir, { withFileTypes: true })) {
    const fullPath = path.join(dir, entry.name);
    if (entry.isDirectory()) {
      if (fullPath === path.join(srcRoot, "test")) continue;
      collectSourceFiles(fullPath, out);
    } else if (/\.(ts|tsx)$/.test(entry.name) && !/\.(test|spec)\.(ts|tsx)$/.test(entry.name)) {
      out.push(fullPath);
    }
  }
  return out;
}

const EXTENSIONS = [".ts", ".tsx", ".json", ".css"];

function resolveImport(fromFile, specifier) {
  let candidateBase;
  if (specifier.startsWith("@/")) {
    candidateBase = path.join(srcRoot, specifier.slice(2));
  } else if (specifier.startsWith(".")) {
    candidateBase = path.resolve(path.dirname(fromFile), specifier);
  } else {
    return null;
  }

  if (fs.existsSync(candidateBase) && fs.statSync(candidateBase).isFile()) {
    return candidateBase;
  }
  for (const ext of EXTENSIONS) {
    if (fs.existsSync(candidateBase + ext) && fs.statSync(candidateBase + ext).isFile()) {
      return candidateBase + ext;
    }
  }
  for (const ext of EXTENSIONS) {
    const indexCandidate = path.join(candidateBase, `index${ext}`);
    if (fs.existsSync(indexCandidate) && fs.statSync(indexCandidate).isFile()) {
      return indexCandidate;
    }
  }
  return candidateBase;
}

function extractModuleSpecifiers(filePath) {
  const sourceText = fs.readFileSync(filePath, "utf8");
  const info = ts.preProcessFile(sourceText, true, true);
  const specifiers = new Set();
  for (const ref of info.importedFiles) {
    if (ref.fileName) specifiers.add(ref.fileName);
  }
  return [...specifiers];
}

function relSrc(filePath) {
  return path.relative(srcRoot, filePath).replaceAll(path.sep, "/");
}

function topLayer(relPath) {
  const parts = relPath.split("/");
  return parts.length > 1 ? parts[0] : "app";
}

function featureSlice(relPath) {
  const parts = relPath.split("/");
  return parts[0] === "features" && parts.length >= 3 ? parts[1] : null;
}

function findStronglyConnectedComponents(graph) {
  let index = 0;
  const indices = new Map();
  const lowlink = new Map();
  const onStack = new Set();
  const stack = [];
  const cycles = [];

  function strongConnect(node) {
    indices.set(node, index);
    lowlink.set(node, index);
    index += 1;
    stack.push(node);
    onStack.add(node);

    for (const neighbor of graph.get(node) ?? []) {
      if (!graph.has(neighbor)) continue;
      if (!indices.has(neighbor)) {
        strongConnect(neighbor);
        lowlink.set(node, Math.min(lowlink.get(node), lowlink.get(neighbor)));
      } else if (onStack.has(neighbor)) {
        lowlink.set(node, Math.min(lowlink.get(node), indices.get(neighbor)));
      }
    }

    if (lowlink.get(node) === indices.get(node)) {
      const component = [];
      let current;
      do {
        current = stack.pop();
        onStack.delete(current);
        component.push(current);
      } while (current !== node);

      if (component.length > 1) {
        cycles.push(component.reverse());
      } else if ((graph.get(node) ?? []).includes(node)) {
        cycles.push([node]);
      }
    }
  }

  for (const node of graph.keys()) {
    if (!indices.has(node)) strongConnect(node);
  }
  return cycles;
}

const violations = [];

// 1. Contract SSOT SHA-256 verification
for (const contract of CONTRACT_PAIRS) {
  if (!fs.existsSync(contract.webPath)) {
    violations.push(`[CONTRACT-MISSING] Missing frontend contract mirror: ${path.relative(repoRoot, contract.webPath)}`);
    continue;
  }
  const serverHash = sha256File(contract.serverPath);
  const webHash = sha256File(contract.webPath);
  if (serverHash !== webHash) {
    violations.push(
      `[CONTRACT-DRIFT] ${contract.name} out of sync between apps/server (${serverHash.slice(0, 12)}) and apps/web/src/shared/contracts (${webHash.slice(0, 12)})`,
    );
  }
}

const files = collectSourceFiles(srcRoot);
const fileSet = new Set(files);
const fileGraph = new Map();
const sliceGraph = new Map();

for (const file of files) {
  const fromRel = relSrc(file);
  const fromLayer = topLayer(fromRel);
  const fromSlice = featureSlice(fromRel);
  if (fromSlice && !sliceGraph.has(fromSlice)) sliceGraph.set(fromSlice, new Set());

  const neighbors = [];
  for (const specifier of extractModuleSpecifiers(file)) {
    const resolved = resolveImport(file, specifier);
    if (!resolved) continue;

    // 2. Cross-app isolation check (must stay inside apps/web)
    if (!resolved.startsWith(webRoot + path.sep) && resolved !== webRoot) {
      violations.push(
        `[DR-04 CROSS-APP] ${fromRel} imports outside apps/web: "${specifier}" -> ${path.relative(repoRoot, resolved)}`,
      );
      continue;
    }
    if (!resolved.startsWith(srcRoot + path.sep)) {
      continue;
    }

    const toRel = relSrc(resolved);
    const toLayer = topLayer(toRel);

    // 3. Unidirectional FSD layering checks
    if (fromLayer !== "app" && fromLayer !== "pages" && toLayer === "pages") {
      violations.push(`[DR-04 LAYER-INVERSION] ${fromRel} (${fromLayer}) must not import upward into pages: ${toRel}`);
    }
    if (fromLayer === "api" && ["ui", "auth", "components", "site", "features", "pages"].includes(toLayer)) {
      violations.push(`[CA-SDP LAYER-INVERSION] ${fromRel} (api) must not import higher layer (${toLayer}): ${toRel}`);
    }
    if (fromLayer === "domain" && ["api", "ui", "auth", "components", "site", "features", "pages"].includes(toLayer)) {
      violations.push(`[DR-01 DOMAIN-PURITY] ${fromRel} (domain) must not import outer layer (${toLayer}): ${toRel}`);
    }
    const isProviderShell =
      fromRel === "i18n/I18nContext.tsx" ||
      fromRel === "theme/HumiteThemeProvider.tsx" ||
      fromRel === "theme/theme.ts";
    if (isProviderShell && ["components", "site", "features", "pages"].includes(toLayer)) {
      violations.push(`[CA-SDP PROVIDER-PURITY] ${fromRel} must not import widget/feature/page layer (${toLayer}): ${toRel}`);
    }
    if (
      !isProviderShell &&
      ["shared", "utils", "theme", "data", "i18n"].includes(fromLayer) &&
      ["api", "ui", "auth", "components", "site", "features", "pages"].includes(toLayer)
    ) {
      violations.push(`[CA-SDP FOUNDATION-PURITY] ${fromRel} (${fromLayer}) must not import higher layer (${toLayer}): ${toRel}`);
    }

    if (fileSet.has(resolved)) {
      neighbors.push(fromRel === toRel ? toRel : toRel);
      const toSlice = featureSlice(toRel);
      if (fromSlice && toSlice && fromSlice !== toSlice) {
        sliceGraph.get(fromSlice).add(toSlice);
      }
    }
  }
  fileGraph.set(fromRel, neighbors);
}

// 4. File-level cycle detection
const fileCycles = findStronglyConnectedComponents(fileGraph);
for (const cycle of fileCycles) {
  violations.push(`[CA-ADP FILE-CYCLE] Circular dependency (${cycle.length} files): ${cycle.join(" -> ")} -> ${cycle[0]}`);
}

// 5. Feature-slice cycle detection
const normalizedSliceGraph = new Map(
  [...sliceGraph.entries()].map(([slice, set]) => [slice, [...set]]),
);
const sliceCycles = findStronglyConnectedComponents(normalizedSliceGraph);
for (const cycle of sliceCycles) {
  violations.push(`[CA-ADP/DR-05 SLICE-CYCLE] Cross-feature-slice cycle: ${cycle.map((s) => `features/${s}`).join(" <-> ")}`);
}

if (violations.length > 0) {
  console.error(`Frontend architecture fitness check FAILED with ${violations.length} violation(s):`);
  for (const violation of violations) {
    console.error(`  - ${violation}`);
  }
  process.exit(1);
}

console.log(
  `Frontend architecture fitness check PASSED: ${files.length} runtime modules scanned, ` +
    `${CONTRACT_PAIRS.length} shared contracts verified, 0 file cycles, 0 feature-slice cycles, 0 layer inversions.`,
);
