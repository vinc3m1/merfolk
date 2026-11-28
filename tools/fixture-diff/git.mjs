// The git side of fixture-diff: which conformance files changed between two revisions (or a revision
// and the working tree), their contents on each side, and their unified diffs.

import { spawnSync } from 'node:child_process';
import fs from 'node:fs';
import path from 'node:path';

export const FIXTURES = 'conformance/fixtures';

const MAX_BUFFER = 2 * 1024 * 1024 * 1024;

export function git(root, args, input) {
  const r = spawnSync('git', args, { cwd: root, input, maxBuffer: MAX_BUFFER });
  if (r.error) throw r.error;
  if (r.status !== 0) {
    throw new Error(`git ${args.join(' ')} failed (${r.status}): ${r.stderr.toString('utf8').trim()}`);
  }
  return r.stdout;
}

function gitText(root, args) {
  return git(root, args).toString('utf8');
}

function tryGitText(root, args) {
  try {
    return gitText(root, args).trim();
  } catch {
    return null;
  }
}

export function repoRoot(cwd) {
  return gitText(cwd, ['rev-parse', '--show-toplevel']).trim();
}

/** A revision's full commit SHA, or an error naming it. */
export function resolveRev(root, rev) {
  const sha = tryGitText(root, ['rev-parse', '--verify', '--quiet', `${rev}^{commit}`]);
  if (!sha) throw new Error(`unknown revision: ${rev}`);
  return sha;
}

/**
 * The default base: where HEAD left main (`git merge-base HEAD main`), trying `main`, then
 * `origin/main`. HEAD itself when neither exists (a lone checkout), so the working tree's changes show.
 */
export function defaultBase(root) {
  for (const main of ['main', 'origin/main']) {
    if (!tryGitText(root, ['rev-parse', '--verify', '--quiet', `${main}^{commit}`])) continue;
    const mb = tryGitText(root, ['merge-base', 'HEAD', main]);
    if (mb) return { rev: `merge-base(HEAD, ${main})`, sha: mb };
  }
  return { rev: 'HEAD', sha: resolveRev(root, 'HEAD') };
}

export function describe(root, sha) {
  const line = tryGitText(root, ['log', '-1', '--format=%h %s', sha]);
  if (!line) return sha.slice(0, 10);
  return line.length > 80 ? line.slice(0, 79) + '…' : line;
}

/**
 * Files under conformance/fixtures that differ: `[{path, status}]`, status A (added), D (deleted)
 * or M (modified), renames split into a delete and an add. `head` null is the working tree, untracked
 * files included (ignored ones not).
 */
export function changedFiles(root, base, head, scope = FIXTURES) {
  const args = ['-c', 'core.quotePath=false', 'diff', '--no-renames', '--no-ext-diff', '--name-status', '-z', base];
  if (head) args.push(head);
  args.push('--', scope);
  const parts = gitText(root, args).split('\0').filter((s) => s.length > 0);
  const out = [];
  for (let i = 0; i + 1 < parts.length; i += 2) {
    const status = parts[i][0];
    out.push({ path: parts[i + 1], status: status === 'A' || status === 'D' ? status : 'M' });
  }
  if (!head) {
    const untracked = gitText(root, ['-c', 'core.quotePath=false', 'ls-files', '--others', '--exclude-standard', '-z', '--', scope]);
    for (const p of untracked.split('\0').filter((s) => s.length > 0)) out.push({ path: p, status: 'A' });
  }
  out.sort((a, b) => (a.path < b.path ? -1 : a.path > b.path ? 1 : 0));
  return out;
}

/** The contents of `paths` at commit `sha` (`git cat-file --batch`), as a Map path -> string; missing paths are left out. */
export function readAtRev(root, sha, paths) {
  const result = new Map();
  if (paths.length === 0) return result;
  const input = paths.map((p) => `${sha}:${p}\n`).join('');
  const out = git(root, ['cat-file', '--batch'], input);
  let pos = 0;
  for (const p of paths) {
    const nl = out.indexOf(0x0a, pos);
    if (nl < 0) break;
    const header = out.subarray(pos, nl).toString('utf8');
    pos = nl + 1;
    if (header.endsWith(' missing') || header.endsWith(' ambiguous')) continue;
    const size = parseInt(header.split(' ')[2], 10);
    result.set(p, out.subarray(pos, pos + size).toString('utf8'));
    pos += size + 1; // the content, then a newline
  }
  return result;
}

/** As readAtRev, from the working tree. */
export function readWorkingTree(root, paths) {
  const result = new Map();
  for (const p of paths) {
    try {
      result.set(p, fs.readFileSync(path.join(root, p), 'utf8'));
    } catch {
      // deleted
    }
  }
  return result;
}

/**
 * Unified diffs (3 lines of context) of everything under `scope`, split per file: Map path -> the
 * hunks (from the first `@@`), or a one-line note for a binary file. Untracked files are not in it.
 */
export function unifiedDiffs(root, base, head, scope = FIXTURES) {
  const args = ['-c', 'core.quotePath=false', 'diff', '--no-renames', '--no-ext-diff', '--no-color', '-U3', base];
  if (head) args.push(head);
  args.push('--', scope);
  const text = gitText(root, args);
  const result = new Map();
  const re = /^diff --git a\/(.*) b\/(.*)$/gm;
  const starts = [];
  let m;
  while ((m = re.exec(text)) !== null) starts.push({ index: m.index, path: m[2] });
  for (let i = 0; i < starts.length; i++) {
    const chunk = text.slice(starts[i].index, i + 1 < starts.length ? starts[i + 1].index : text.length);
    const hunk = chunk.indexOf('\n@@');
    result.set(starts[i].path, hunk >= 0 ? chunk.slice(hunk + 1) : chunk.includes('Binary files') ? '(binary file changed)\n' : '');
  }
  return result;
}

/** A unified diff of `before` and `after` when git has none to give (an untracked file): all added or all removed. */
export function wholeFileDiff(before, after) {
  const lines = (s) => (s === '' ? [] : s.replace(/\n$/, '').split('\n'));
  const a = before == null ? [] : lines(before);
  const b = after == null ? [] : lines(after);
  if (a.length && b.length) return null; // both sides: not a whole-file change
  let out = `@@ -${a.length ? 1 : 0},${a.length} +${b.length ? 1 : 0},${b.length} @@\n`;
  for (const l of a) out += `-${l}\n`;
  for (const l of b) out += `+${l}\n`;
  return out;
}
