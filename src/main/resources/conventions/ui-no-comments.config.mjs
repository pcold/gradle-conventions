import { createRequire } from "node:module";
import { join } from "node:path";

const { parser } = createRequire(join(process.cwd(), "package.json"))("typescript-eslint");

const licenseMarker =
  /SPDX-License-Identifier|SPDX-FileCopyrightText|\bcopyright\b.*(?:\d{4}|\(c\)|©)|(?:\(c\)|©).*\bcopyright\b/i;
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

function headerComments(sourceCode, comments) {
  const codeStart = sourceCode.ast.tokens[0]?.range[0] ?? Infinity;
  const header = [];
  for (const comment of comments) {
    if (comment.range[0] > codeStart) break;
    const previous = header.at(-1);
    if (previous && blankLine.test(sourceCode.text.slice(previous.range[1], comment.range[0]))) break;
    header.push(comment);
  }
  return header.some(({ value }) => licenseMarker.test(value)) ? header : [];
}

function isLicense({ value }) {
  if (todo.test(value)) return false;
  return licenseLine.test(value) || (starredLine.test(`${value}*/`) && licenseMarker.test(value));
}

const noComments = {
  meta: {
    type: "problem",
    schema: [],
    messages: {
      forbidden:
        "Comment is not allowed. Only a license header, or eslint-disable or @ts-expect-error with a reason after `--`, may stay.",
    },
  },
  create(context) {
    return {
      Program() {
        const { sourceCode } = context;
        const comments = sourceCode.getAllComments().filter(({ type }) => type !== "Shebang");
        const header = headerComments(sourceCode, comments);
        for (const comment of comments) {
          const allowed =
            directives[comment.type].some((directive) => directive.test(comment.value)) ||
            (header.includes(comment) && isLicense(comment));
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
