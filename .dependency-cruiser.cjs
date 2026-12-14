/** @type {import('dependency-cruiser').IConfiguration} */
module.exports = {
  forbidden: [
    {
      name: "no-circular",
      severity: "error",
      comment: "[CA-ADP] Disallow circular dependencies across frontend runtime modules.",
      from: { pathNot: "\\.(test|spec)\\.(ts|tsx)$|^apps/web/src/test/" },
      to: { circular: true },
    },
    {
      name: "no-cross-app-server-import",
      severity: "error",
      comment: "[CA-CRP/DR-04] Frontend modules must use apps/web/src/shared/contracts instead of reaching into apps/server.",
      from: { path: "^apps/web/src/" },
      to: { path: "^apps/server/" },
    },
    {
      name: "no-upward-import-into-pages",
      severity: "error",
      comment: "[DR-04] Lower FSD layers must never import from pages/*.",
      from: {
        path: "^apps/web/src/(shared|utils|theme|data|i18n|domain|api|ui|auth|components|site|features)/",
        pathNot: "\\.(test|spec)\\.(ts|tsx)$",
      },
      to: { path: "^apps/web/src/pages/" },
    },
    {
      name: "no-api-upward-imports",
      severity: "error",
      comment: "[CA-SDP/DR-04] API transport/client layer must not import UI, auth, components, features, or pages.",
      from: {
        path: "^apps/web/src/api/",
        pathNot: "\\.(test|spec)\\.(ts|tsx)$",
      },
      to: { path: "^apps/web/src/(ui|auth|components|site|features|pages)/" },
    },
    {
      name: "no-domain-upward-imports",
      severity: "error",
      comment: "[CA-SDP/DR-01] Pure domain models and rules must not import api, auth, UI, features, or pages.",
      from: {
        path: "^apps/web/src/domain/",
        pathNot: "\\.(test|spec)\\.(ts|tsx)$",
      },
      to: { path: "^apps/web/src/(api|ui|auth|components|site|features|pages)/" },
    },
  ],
  options: {
    doNotFollow: { path: "node_modules" },
    tsPreCompilationDeps: true,
    tsConfig: { fileName: "apps/web/tsconfig.json" },
  },
};
