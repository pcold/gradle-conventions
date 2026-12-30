#!/usr/bin/env node
import { cpSync, mkdirSync, readFileSync } from "node:fs";

const [command, output = "dist"] = process.argv.slice(2);
const source = readFileSync("src/greeting.js", "utf8");

function requireClean(clean, message) {
  if (clean) return;
  console.error(message);
  process.exit(1);
}

const commands = {
  build() {
    mkdirSync(output, { recursive: true });
    cpSync("index.html", `${output}/index.html`);
    cpSync("src/greeting.js", `${output}/greeting.js`);
  },
  lint() {
    requireClean(!source.includes("debugger"), "debugger is not allowed");
    const { compilerOptions } = JSON.parse(readFileSync("tsconfig.json", "utf8"));
    requireClean(compilerOptions.strict, "strict is required");
  },
  format() {
    requireClean(!/ $/m.test(source), "trailing space");
  },
};

commands[command]();
