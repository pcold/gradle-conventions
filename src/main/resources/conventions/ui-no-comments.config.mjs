import { createRequire } from "node:module";
import { join } from "node:path";

const { parser } = createRequire(join(process.cwd(), "package.json"))("typescript-eslint");

const licenseMarker =
  /SPDX-License-Identifier|SPDX-FileCopyrightText|\bcopyright\b.*(?:\d{4}|\(c\)|©)|(?:\(c\)|©).*\bcopyright\b|(?:^|\n)[/*\s]*licensed\s+(?:to|under)\b/i;
const licenseLine = /^[\s*!]*(?:SPDX-|copyright\b|licensed\b|all rights reserved\b|permission is hereby\b)/i;
const starredLine = /\n\s*\*/;
const todo = /\b(?:TODO|FIXME)\b/i;
const blankLine = /\n\s*\n/;

const expectError = /^\s*@ts-expect-error\s*(?:--|—|:|because\b).*[\p{L}\p{N}].*$/u;
const directives = {
  Line: [expectError, /^\s*eslint-disable(?:-next)?-line\s(?:.*\s)?-{2,}\s.*[\p{L}\p{N}]/u],
  Block: [
    expectError,
    /^\s*eslint-(?:enable|disable(?:(?:-next)?-line)?)\s(?:[^]*\s)?-{2,}\s[^]*[\p{L}\p{N}]/u,
  ],
};

const hasLicenseMarker = ({ value }) => licenseMarker.test(value) && !todo.test(value);

function licenseComments({ ast, text }, comments) {
  const codeStart = ast.tokens[0]?.range[0] ?? Infinity;
  const blocks = [];
  for (const comment of comments) {
    if (comment.range[0] > codeStart) break;
    const previous = blocks.at(-1)?.at(-1);
    if (!previous || blankLine.test(text.slice(previous.range[1], comment.range[0]))) blocks.push([]);
    blocks.at(-1).push(comment);
  }
  const header = blocks.filter((block) => block.some(hasLicenseMarker)).flat();
  const lineHeader = header.some((comment) => comment.type === "Line" && hasLicenseMarker(comment));
  return header.filter(
    ({ type, value }) =>
      !todo.test(value) &&
      ([licenseMarker, licenseLine].some((license) => license.test(value)) ||
        starredLine.test(`${value}*/`) ||
        (lineHeader && type === "Line")),
  );
}

const noComments = {
  meta: {
    type: "problem",
    schema: [],
    messages: {
      forbidden:
        "Comment is not allowed. Only a license header, or eslint-disable, eslint-enable or @ts-expect-error with a reason after `--`, may stay.",
    },
  },
  create(context) {
    return {
      Program() {
        const { sourceCode } = context;
        const comments = sourceCode.getAllComments().filter(({ type }) => type !== "Shebang");
        const licenses = licenseComments(sourceCode, comments);
        for (const comment of comments) {
          const allowed =
            directives[comment.type].some((directive) => directive.test(comment.value)) || licenses.includes(comment);
          if (!allowed) context.report({ loc: comment.loc, messageId: "forbidden" });
        }
      },
    };
  },
};

export default [
  {
    files: ["**/*.{ts,tsx,mts,cts}"],
    languageOptions: { parser },
    plugins: { conventions: { rules: { "no-comments": noComments } } },
    rules: { "conventions/no-comments": "error" },
  },
];
